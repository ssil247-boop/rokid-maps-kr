package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.EyeComfortPolicy
import com.rokid.hud.shared.guide.SignBoardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.71 glasses 회귀 테스트 —
 * HUD-01(중앙 화살표 ↔ 원본 길안내 SSOT) · SIGN-01(방면 이정표지판 박스) ·
 * EYE-01(배터리 절약+눈 피로 방지: 테두리 디밍·직선 최소 표시·20분 휴식 배지) ·
 * WALK-01(도보 지도 2배 확대) · APT-01(아파트 레이어 외곽선).
 */
class V071GlassesTest {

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
    private val hudState: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }
    private val btClient: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    // ── HUD-01 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_g1 중앙 화살표는 원본 길안내 SSOT 로 정렬한다`() {
        val fn = hudView.substringAfter("private fun tripleCenterManeuver(): String").substringBefore("private fun activeInstruction")
        assertTrue(fn.contains("CenterManeuverPolicy.resolveCenter(gated, delta)"))
        assertTrue(fn.contains("CenterManeuverPolicy.alignWithGuidance("))
        assertTrue(fn.contains("state.maneuver"))
        assertTrue(fn.contains("state.instruction"))
    }

    // ── SIGN-01 ────────────────────────────────────────────────────────
    @Test
    fun `V071_g2 방면 이정표지판을 3분할 상단에 그리고 내 방향만 강조한다`() {
        assertTrue(hudView.contains("private fun drawTripleSignBoard(canvas: Canvas, w: Float, h: Float)"))
        val layout = hudView.substringAfter("private fun drawTripleLayout(canvas: Canvas, w: Float, h: Float)")
            .substringBefore("private fun drawMirrorLayout")
        assertTrue(layout.contains("drawTripleSignBoard(canvas, w, h)"))
        val fn = hudView.substringAfter("private fun drawTripleSignBoard(").substringBefore("private fun withAlpha")
        assertTrue(fn.contains("SignBoardPolicy.decode(state.signBoard)"))
        assertTrue(fn.contains("SignBoardPolicy.BADGE_TEXT"))
        assertTrue(fn.contains("val mine = i == board.activeIndex"))
        assertTrue(fn.contains("strokeWidth = if (mine) 2.4f else 1.0f"))
        // 내 방향 100% · 나머지는 흐리게
        assertTrue(fn.contains("if (mine) hudBrightGreen else hudDimGreen"))
        // 안경은 폰이 보낸 짧은 문자열만 받아 표시한다(추가 조회 없음)
        assertFalse(fn.contains("Overpass"))
    }

    @Test
    fun `V071_g3 이정표지판 박스는 480x640 에서 상단 배터리·칩·AR·3분할과 겹치지 않는다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            val r = HudRenderPolicy.tripleSignBoardRect(w, h, 3)
            assertTrue("박스 $r", r[0] >= 0f && r[1] >= 0f && r[2] <= w && r[3] <= h)
            assertTrue("3분할 띠 위", r[3] <= HudRenderPolicy.tripleBandTop(h))
            assertTrue("겹침 0", HudRenderPolicy.tripleSignBoardNoOverlap(w, h))
            val slot = HudRenderPolicy.tripleSignBoardSlotRect(r, 0, 3)
            assertEquals("첫 칸 왼쪽 = 박스 왼쪽", r[0], slot[0], 0.01f)
        }
        // 디코드한 표지판이 실제로 슬롯을 만든다
        val b = SignBoardPolicy.build("left", "좌회전 — 청라·인천공항 방면", turnLanesRaw = "left|through|right", destinationLanesRaw = "청라|검단|계양", distM = 250.0, speedKmh = 48.0)
        val dec = SignBoardPolicy.decode(SignBoardPolicy.encode(b!!))
        assertEquals(3, dec!!.slots.size)
        assertEquals(0, dec.activeIndex)
    }

    // ── EYE-01 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_g4 배터리 절약 모드 — 디밍·테두리·최소 표시·휴식 배지가 배선돼 있다`() {
        assertTrue(hudState.contains("val eyeMode: Int = 0"))
        assertTrue(hudState.contains("val eyeBadge: String = \"\""))
        assertTrue(btClient.contains("eyeMode = parsed.msg.eyeMode"))
        assertTrue(btClient.contains("eyeBadge = parsed.msg.eyeBadge"))
        assertTrue(btClient.contains("signBoard = parsed.msg.signBoard"))
        // 밝기 전역 배율
        assertTrue(hudView.contains("EyeComfortPolicy.DIM_ALPHA_SCALE"))
        assertTrue(hudView.contains("private val eyeDimFactor: Float"))
        // 채움 박스 → 얇은 테두리
        val lanes = hudView.substringAfter("private fun drawTripleLaneArrows(").substringBefore("private fun drawTripleLaneShape(")
        assertTrue(lanes.contains("if (active && eyeDim)"))
        assertTrue(lanes.contains("Paint.Style.STROKE; strokeWidth = 1.4f; color = tripleLaneActiveColor"))
        // 직선 최소 표시
        assertTrue(hudView.contains("EyeComfortPolicy.minimalStraight("))
        assertTrue(hudView.contains("if (eyeMinimal) badges.clear()"))
        // 20분 휴식 배지
        assertTrue(hudView.contains("private fun drawEyeBreakBadge(canvas: Canvas, w: Float, h: Float)"))
        assertTrue(hudView.contains("drawEyeBreakBadge(canvas, w, h)"))
        // 정책 상수 확인
        assertTrue(EyeComfortPolicy.isDim(EyeComfortPolicy.MODE_BORDER_DIM))
        assertFalse(EyeComfortPolicy.isDim(EyeComfortPolicy.MODE_MINIMAL))
    }

    // ── WALK-01 ────────────────────────────────────────────────────────
    @Test
    fun `V071_g5 도보 지도만 2배 확대하고 차량·자전거는 기존 축척을 유지한다`() {
        // 전체화면 도보 배율 1.6 → 3.2 (정확히 2배)
        assertEquals(3.2f, HudRenderPolicy.WALK_MAP_SCALE, 0.0001f)
        assertEquals(HudRenderPolicy.WALK_MAP_SCALE, HudRenderPolicy.mapScale(walking = true, autoZoomed = false), 0.0001f)
        assertEquals(1f, HudRenderPolicy.mapScale(walking = false, autoZoomed = false), 0.0001f)
        assertEquals(16, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false))
        // 3분할 도보 미니맵 — 줌 18 → 19 (같은 배율 0.6 에서 2배), 차량은 16·0.7 그대로
        assertEquals(19, HudRenderPolicy.tripleMapZoom(true))
        // 차량 줌·배율은 기존(16단계·0.7) 그대로 — 도보만 2배 확대
        assertEquals(16, HudRenderPolicy.tripleMapZoom(false))
        assertEquals(0.6f, HudRenderPolicy.tripleMapScale(true), 0.0001f)
        assertEquals(0.7f, HudRenderPolicy.tripleMapScale(false), 0.0001f)
        // 480x640 서울 위도 도보 반경은 약 22~29m (2배 확대 전 45~58m 의 절반)
        val r = HudRenderPolicy.tripleMapRadiusM(480f, 640f, 37.5, walking = true)
        assertTrue("도보 반경 $r", r >= HudRenderPolicy.TRIPLE_WALK_RADIUS_MIN_M && r <= HudRenderPolicy.TRIPLE_WALK_RADIUS_MAX_M)
        assertTrue("반경 $r", r in 33.0..41.0)
        val driveR = HudRenderPolicy.tripleMapRadiusM(480f, 640f, 37.5, walking = false)
        assertTrue("차량 반경 유지 $driveR", driveR in 230.0..275.0)
    }

    // ── APT-01 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_g6 아파트 외곽선은 밝기 레이어로 그린다`() {
        val fn = hudView.substringAfter("private fun drawTriplePlaceOutline(").substringBefore("private fun drawTripleRouteArrow")
        assertTrue(fn.contains("PlaceOutlineCodec.decodeLayered(encoded)"))
        assertTrue(fn.contains("1 -> 1f; 2 -> 0.40f; else -> 0.22f"))
        assertTrue(fn.contains("outlineCacheLayers"))
    }
}
