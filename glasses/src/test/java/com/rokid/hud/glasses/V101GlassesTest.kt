package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.BoldRoundedArrowPolicy
import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.guide.MidExpandVisualPolicy
import com.rokid.hud.shared.guide.SunkenUnderpassPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.01 (versionCode 107) 안경 HUD 소스·정책 결선 테스트 — #1~#6.
 */
class V101GlassesTest {

    private fun repoFile(rel: String): File {
        var dir = File("").absoluteFile
        while (true) {
            val f = File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile ?: error("파일 없음: $rel")
        }
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val midExpand by lazy {
        hudView.substringAfter("private fun drawConfusingMidExpand(").substringBefore("private fun drawMidExpandLabel(")
    }

    @Test
    fun `V101_1 테이퍼드 리본 화살표가 공용 헬퍼로 카펫·쉐브론 2개와 함께 쓰인다`() {
        val fn = hudView.substringAfter("private fun povFilledArrow(").substringBefore("private fun povPortalPoints(")
        assertTrue("테이퍼드 리본", fn.contains("taper: Float = 0.72f") && fn.contains("val ribbon = ringPath()"))
        assertTrue("쉐브론 화살촉", fn.contains("fun headPath(scaleW: Float, shift: Float)"))
        assertTrue("쉐브론 내부 2개 헬퍼", hudView.contains("private fun drawCarpetChevrons("))
        assertTrue("노면 카펫 헬퍼", hudView.contains("private fun drawRoadCarpet("))
        // 중앙 확장 세 도식(지하차도 옆길·IC 분기·출구 연속 회전) 모두 카펫 + 쉐브론 2개를 쓴다
        assertTrue(midExpand.contains("drawRoadCarpet("))
        assertEquals(3, Regex("drawCarpetChevrons\\(canvas, [a-z]+, count = 2").findAll(midExpand).count())
    }

    @Test
    fun `V101_2 중앙 확장 지하차도 옆길은 썬큰 포털이고 로컬 side=1 고정을 유지한다`() {
        // v1.00 이중 반전 수정 유지
        assertTrue("로컬 side=1 고정", midExpand.contains("underpassSideArrowPts(side = 1, lw = 220f, lh = 100f, topInset = 12f)"))
        assertFalse("이중 반전 제거", midExpand.contains("underpassSideArrowPts(side = if (mirror) -1 else 1"))
        assertTrue("PovBox 가 미러 담당", midExpand.contains("PovBox(floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f), 220f, 100f, mirror)"))
        // 옛 철사 돔 아치 제거 + 썬큰 포털
        assertFalse("옛 아치 제거", midExpand.contains("cubicTo(b.x(18f), b.y(12f), b.x(92f), b.y(12f), b.x(92f), b.y(52f))"))
        assertTrue("썬큰 포털 호출", midExpand.contains("drawSunkenUnderpassPortal(canvas, b, e.name)"))
        val portal = hudView.substringAfter("private fun drawSunkenUnderpassPortal(").substringBefore("private fun drawTripleMidExpandSummaryCard(")
        assertTrue("상판 슬래브", portal.contains("P.DECK_HALF"))
        assertTrue("난간", portal.contains("val railY = P.DECK_TOP - P.RAIL_H"))
        assertTrue("사선 옹벽", portal.contains("P.leftWallX(P.DECK_BOTTOM)") && portal.contains("P.rightWallX(P.DECK_BOTTOM)"))
        assertTrue("깊이 리브", portal.contains("P.DEPTH_BANDS"))
        assertTrue("원형 ×", portal.contains("drawCircle") && portal.contains("P.X_CX"))
        assertTrue("반투명 레이어로 최대 밝기 제한", portal.contains("canvas.saveLayer(null, layer)"))
        // POV 우측 칸 도식도 같은 썬큰 포털을 쓴다
        val povFn = hudView.substringAfter("private fun drawPovUnderpassSide(").substringBefore("private fun drawPovOverpassBelow(")
        assertTrue("POV 썬큰 포털", povFn.contains("drawSunkenUnderpassPortal(canvas, b, \"\", boxW = 172f, boxH = 89f)"))
        assertTrue("POV 화살표 기존 호출 유지", povFn.contains("povFilledArrow(canvas, arrow, bright, b.sz(12f), b.sz(26f), b.sz(20f), halo = true)"))
        assertTrue(SunkenUnderpassPolicy.sideArrowOutsideWalls())
    }

    @Test
    fun `V101_3 하단 3분할 지하차도 비교는 사선 옹벽과 원형 X이고 거리 옆 아이콘은 사선 화살표다`() {
        val body = hudView.substringAfter("private fun drawTripleUnderpassCompare(").substringBefore("private fun drawTripleOverpassCompare(")
        assertTrue("사선 옹벽 몸통", body.contains("halfW * 0.94f, bodyTop") && body.contains("halfW * 0.62f, bottom"))
        assertTrue("깊이 리브", body.contains("for (depth in listOf(0.30f, 0.54f))"))
        assertTrue("원형 ×", body.contains("canvas.drawCircle(ux, xCy, xR") && body.contains("drawSolidCutoutX("))
        assertFalse("직진 컷아웃 화살표 없음", body.contains("drawSolidCutoutArrow("))
        // 거리 옆 아이콘·표지판 화살표는 지하차도 옆길 문맥에서 ↗/↖ (↑ 제거)
        assertTrue(hudView.contains("\"side\" -> \"slight_right\""))
        assertTrue(hudView.contains("\"side_left\" -> \"slight_left\""))
        assertTrue(hudView.contains("val iconManeuver = underpassSideIcon.ifEmpty { centerManeuver }"))
        assertTrue(hudView.contains("drawManeuverArrow(canvas, startX + iconSize / 2f, rowCy, iconSize, iconManeuver"))
        assertTrue(hudView.contains("maneuver = if (schematic != null) schematic.arrowManeuver else iconManeuver"))
    }

    @Test
    fun `V101_4 고속 출구는 Y형 일체 카펫·거리 강조 배지이고 중앙 확장 중 하단 우측은 2줄 요약 카드만 남는다`() {
        assertTrue("Y형 램프 카펫", midExpand.contains("val rampLeftCtrl = listOf(") && midExpand.contains("val rampRightCtrl = listOf("))
        assertTrue("본선 내부 출발 화살표", midExpand.contains("floatArrayOf(82f, 97f)"))
        assertTrue("거리 강조 배지", midExpand.contains("drawMidExpandSignLabel(") && midExpand.contains("icForkSign("))
        val signFn = hudView.substringAfter("private fun drawMidExpandSignLabel(").substringBefore("private fun drawRoadCarpet(")
        assertTrue("거리 숫자 큰 글자", signFn.contains("mv.DIST_TEXT_SCALE"))
        assertTrue("가운데 점 구분자", signFn.contains("\"·\""))
        val layout = hudView.substringAfter("private fun drawTripleLayout(").substringBefore("private fun drawTripleSignBoard(")
        val branch = layout.substringAfter("if (midExpand != null && com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.canExpand(")
            .substringBefore("if (pov == null && perspectiveModeActive())")
        assertFalse("중앙 확장 중 우측 POV 도식 숨김", branch.contains("drawTripleRightPovZone("))
        assertFalse("중앙 확장 중 우측 안내 칸(대형 거리·표지판) 숨김", branch.contains("drawTripleCenterZone("))
        assertTrue("2줄 요약 카드", branch.contains("drawTripleMidExpandSummaryCard(canvas, w, h, midExpand)"))
        val card = hudView.substringAfter("private fun drawTripleMidExpandSummaryCard(").substringBefore("private fun drawTripleRightPovZone(")
        assertTrue("요약 카드 문구 정책", card.contains("MidExpandVisualPolicy") && card.contains("summaryLines("))
        assertTrue("TG 배지 유지", card.contains("HighwaySchematicPolicy.tgBadge(state.tollDistM)"))
    }

    @Test
    fun `V101_5 출구 연속 회전은 완만한 S 곡선과 1 2 순서 배지다`() {
        val chain = midExpand.substringAfter("K.KIND_EXIT_CHAIN -> {")
        // 옛 부메랑(짧은 반지름 되꺾임) 좌표 제거
        assertFalse("옛 부메랑 제거", chain.contains("floatArrayOf(194f, 50f)"))
        assertTrue("완만한 2단 C/S 곡선", chain.contains("floatArrayOf(189f, 53f)") && chain.contains("floatArrayOf(12f, 46f)"))
        assertTrue("①/② 배지 정책", chain.contains("mv.firstBadge(e.side)") && chain.contains("mv.secondBadge(e.turnSide)"))
        assertTrue("배지 겹침 0 레이아웃", chain.contains("mv.badgeRects(w, top, bottom, e.side, badge1, badge2)"))
        // 하단 우측 라벨 여백·축약 정리
        assertTrue(hudView.contains("(r1[2] - tx - 2f * s).coerceAtLeast(10f)"))
        assertTrue(hudView.contains("name2 = name2.removeSuffix(\"방면\").trimEnd()"))
        // 1·2 배지 문구
        assertEquals("① 우측 출구", MidExpandVisualPolicy.firstBadge(1))
        assertEquals("② 좌회전", MidExpandVisualPolicy.secondBadge(-1))
        // 실데이터 없으면 요약 카드 문구도 비운다
        val tunnel = ConfusingRoadExpandPolicy.Expand(ConfusingRoadExpandPolicy.KIND_TUNNEL, 0, 0, "", "", "", -1)
        assertEquals(listOf("터널 진입"), MidExpandVisualPolicy.summaryLines(tunnel))
    }

    @Test
    fun `V101_6 drawBoldRoundedTurnArrow 가 6방향 공용 헬퍼로 일반 회전에 쓰인다`() {
        assertTrue(hudView.contains("private fun drawBoldRoundedTurnArrow("))
        val arrow = hudView.substringAfter("private fun drawManeuverArrow(").substringBefore("private fun drawBoldRoundedTurnArrow(")
        assertTrue("일반 회전 → 굵은 라운드 화살표", arrow.contains("drawBoldRoundedTurnArrow("))
        assertTrue("방향 SSOT", arrow.contains("BoldRoundedArrowPolicy.directionFor("))
        // 역할 분리: 헷갈리는 지점(중앙 확장·고속 도식)은 TMAP형 도식이 담당 — 거기는 굵은 라운드 화살표를 부르지 않는다
        assertFalse(midExpand.contains("drawBoldRoundedTurnArrow("))
        assertFalse(midExpand.contains("drawManeuverArrow("))
        assertEquals(6, BoldRoundedArrowPolicy.ALL.size)
        for (d in BoldRoundedArrowPolicy.ALL) assertTrue("$d fits", BoldRoundedArrowPolicy.fitsBox(d))
    }
}
