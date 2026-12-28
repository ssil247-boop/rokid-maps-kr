package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.HudBrightnessTokens
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.RestAreaPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.70 glasses 회귀 테스트 — 화살표 그래픽(07/08/11/12/14/16) · LA-01/06/10 · 렌더 최적화(P1-5) ·
 * 이동식 카메라 전 레이아웃 표시(MC-02) · 유도선 4단 밝기 토큰(D-2) · 휴게소 배지.
 */
class V070GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val hudView: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val policy: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }

    @Test
    fun `V070_g1 LA01 하단 화살표 박스와 오버레이가 activeManeuver 를 쓴다`() {
        val box = hudView.substring(hudView.indexOf("private fun drawBottomIntersectionArrowBox("))
            .substringBefore("private fun drawBottomIntersectionArrowIfNeeded")
        assertTrue(box.contains("drawManeuverArrow(canvas, cx, cy, size * 0.62f, activeManeuver())"))
        assertFalse(box.contains("state.maneuver"))
        val show = hudView.substring(hudView.indexOf("private fun shouldShowBottomIntersectionArrow("))
            .substringBefore("private fun drawBottomIntersectionArrowBox")
        assertTrue(show.contains("val m = activeManeuver()"))
        assertTrue(show.contains("isIntersectionTurn(m)"))
        assertFalse(show.contains("isIntersectionTurn(state.maneuver)"))
        assertTrue(hudView.contains("drawManeuverArrow(canvas, arrowCx, cy, arrowSize, activeManeuver())"))
    }

    @Test
    fun `V070_g2 화살표01 LA06 중앙 화살표 게이트는 rawManeuver 와 분기 키를 쓴다`() {
        val fn = hudView.substringAfter("private fun tripleCenterManeuver(): String").substringBefore("private fun activeInstruction")
        assertTrue(fn.contains("state.rawManeuver.ifBlank { state.effectiveManeuver() }"))
        assertTrue(fn.contains("CenterManeuverPolicy.key(preGate.ifEmpty { raw }) != \"straight\""))
        // 분기 키는 게이트 밖에서 기하 보완하지 않는다
        assertEquals("straight", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("merge", 1500.0, 50.0))
        assertEquals("merge", CenterManeuverPolicy.key("merge"))
        assertEquals("straight", CenterManeuverPolicy.resolveCenter("straight", 40.0))
        assertEquals("right", CenterManeuverPolicy.resolveCenter("merge", 40.0))
    }

    @Test
    fun `V070_g3 화살표07 08 11 12 14 그래픽 수정`() {
        // 07 지하차도 옆길 좌우: 지하차도 입구 = cx + side*gap, 내 경로 = cx - side*gap
        val under = hudView.substring(hudView.indexOf("private fun drawTripleUnderpassSideGraphic("))
            .substringBefore("private fun drawTripleHighwaySignboard")
        // v0.87 (CONFUSING-TWO-LAYER-ICON-01): C · 솔리드 실루엣 — 반대편 지하차도 실루엣과 지상 옆길 화살표 좌우가 엇갈린다
        assertTrue(under.contains("val ux = cx - side * 24f"))
        assertTrue(under.contains("val gx = cx + side * 22f"))
        // 옆길 화살표는 위(▲) 방향 솔리드 화살표
        assertTrue(under.contains("drawSolidGreenArrow(canvas, gx"))
        // 08 출구 도형 화살촉 ▲ — v0.82 (#7): 본선 가장자리 아래에서 위 바깥으로 발산(진입/합류 모양 반전 수정)
        val exit = hudView.substring(hudView.indexOf("private fun drawTripleHighwayExitGraphic("))
            .substringBefore("private fun drawTripleMergeGraphic")
        assertTrue(exit.contains("forkArrowHead(canvas, ex, top + 2f, side * 0.25f, -1f"))
        assertTrue(exit.contains("moveTo(edgeX, bottom)"))
        // 11 U턴 왼쪽 다리
        val uturn = hudView.substring(hudView.indexOf("private fun drawUturnArrow("))
            .substringBefore("private fun drawRoundaboutArrow")
        assertTrue(uturn.contains("arrowPath.lineTo(cx - r, tipY - size * 0.18f)"))
        // 14 진입 기본 side 오른쪽(+1)
        val entry = hudView.substring(hudView.indexOf("private fun drawTripleHighwayEntryGraphic("))
            .substringBefore("private fun drawTripleHighwayExitGraphic")
        assertTrue(entry.contains("if (it == 0) 1 else it"))
    }

    @Test
    fun `V070_g4 화살표16 미니맵 꺾쇠는 고속도로 진출도 본다`() {
        assertTrue(policy.contains("highwayGuideKind == \"exit\""))
        assertTrue(HudRenderPolicy.tripleShowsEntryChevrons("", "", "", "exit"))
        assertTrue(HudRenderPolicy.tripleShowsEntryChevrons("", "", "overpass", null))
        assertFalse(HudRenderPolicy.tripleShowsEntryChevrons("", "", "", "enter"))
        assertTrue(hudView.contains("tripleShowsEntryChevrons(state.underpass, state.highwayEntry, state.structureKind, state.highwayGuideKind)"))
    }

    @Test
    fun `V070_g5 LA10 차선 칸 사용 판정은 정규화 글자로 한다`() {
        val fn = hudView.substring(hudView.indexOf("private fun drawLaneCells("))
            .substringBefore("private fun drawLaneArrow(")
        assertTrue(fn.contains("LaneGuidePolicy.cellChars(code).isNotEmpty()"))
        assertFalse(fn.contains("val usable = code != \"-\""))
        assertTrue(LaneGuidePolicy.cellChars("C").isEmpty())
        assertTrue(LaneGuidePolicy.cellChars("SR").isNotEmpty())
    }

    @Test
    fun `V070_g6 렌더 최적화 상태 동일값 invalidate 생략과 재사용 필드`() {
        val setter = hudView.substring(hudView.indexOf("var state: HudState = HudState()"))
            .substringBefore("private var lastStateChangeAtMs")
        assertTrue(setter.contains("if (value == field) return"))
        assertTrue(hudView.contains("private val mapLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG)"))
        assertTrue(hudView.contains("private val routeArrowPath = Path()"))
        assertTrue(hudView.contains("private val entryChevronPath = Path()"))
        assertTrue(hudView.contains("if (encoded != outlineCacheKey)"))
        assertTrue(hudView.contains("private val forkDimPaint = Paint(Paint.ANTI_ALIAS_FLAG)"))
    }

    @Test
    fun `V070_g7 이동식 카메라 20초 표시는 3분할 외 레이아웃에도 배너로 나온다`() {
        assertTrue(hudView.contains("private fun drawMobileCameraNoticeBanner("))
        assertTrue(hudView.contains("if (mode != MapLayoutMode.BOTTOM_TRIPLE && isDriving() && state.mobileCameraNotice)"))
    }

    @Test
    fun `V070_g8 유도선 단색 4단 밝기 토큰을 갈림길 그림에 적용한다`() {
        assertTrue(hudView.contains("HudBrightnessTokens.GREEN_HEX") || HudBrightnessTokens.GREEN_HEX == "#00FF66")
        val fs = hudView.substring(hudView.indexOf("private fun forkStroke("))
            .substringBefore("private fun forkFill(")
        assertTrue(fs.contains("HudBrightnessTokens.OTHER_BRANCH"))
        assertTrue(hudView.contains("HudBrightnessTokens.DIVIDER"))
        assertEquals(102, HudBrightnessTokens.alphaOf(HudBrightnessTokens.OTHER_BRANCH))
        assertEquals(153, HudBrightnessTokens.alphaOf(HudBrightnessTokens.INTERSECTION_INSIDE))
        assertEquals(20, HudBrightnessTokens.alphaOf(HudBrightnessTokens.DIVIDER))
    }

    @Test
    fun `V070_g9 휴게소 배지는 restAreaText 를 쓴다`() {
        assertTrue(hudView.contains("if (state.restAreaText.isNotBlank()) badges.add(state.restAreaText)"))
        assertEquals("횡성휴게소 1.2km", RestAreaPolicy.displayText("횡성휴게소", 1200.0))
    }

    @Test
    fun `V070_g10 U턴 글리프와 밝기 토큰 상수`() {
        assertEquals("#00FF66", HudBrightnessTokens.GREEN_HEX)
        assertEquals(1.0f, HudBrightnessTokens.MY_BRANCH, 0.0001f)
        assertEquals(0.6f, HudBrightnessTokens.INTERSECTION_INSIDE, 0.0001f)
        assertEquals(0.4f, HudBrightnessTokens.OTHER_BRANCH, 0.0001f)
        assertEquals(0.08f, HudBrightnessTokens.DIVIDER, 0.0001f)
    }
}
