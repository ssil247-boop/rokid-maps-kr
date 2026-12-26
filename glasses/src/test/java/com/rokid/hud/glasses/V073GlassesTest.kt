package com.rokid.hud.glasses

import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.73 glasses 회귀 테스트 —
 *  - MINIMAP-01: 하단 3분할 `28 : 32 : 40` 비율 · 좁아진 가운데에서도 겹침 0 · 미니맵 접근 +20% ·
 *                도로 위계 3단(본선 굵은 실선 #00FF66 · 진입로/보조 실선 #00AA44 · 측도 얋은 점선 #006629)
 *  - CENTER-01: 우측 미니맵 진출 방향 SSOT 중앙 화살표 정렬 · 가운데 보조 줄 경유 지점 문구
 *  - LANE-01: 검증된 공개 차선 자료(lanePublic)일 때만 차선 화살표를 그린다
 */
class V073GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val hudView: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val policy: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val outline: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/OutlineFilter.kt").readText() }

    private class TestContext : ContextWrapper(null)

    // ── MINIMAP-01: 28 : 32 : 40 → v0.79 위치 교환: 좌28(속도) | 중앙40(지도) | 우32(안내) ──
    @Test
    fun `V073_g1 v0_79 위치 교환 뒤 하단 3분할 비율은 좌 28 중앙 40 지도 우 32 안내다`() {
        assertEquals(0.28f, HudRenderPolicy.TRIPLE_LEFT_FRACTION, 1e-4f)
        assertEquals(0.40f, HudRenderPolicy.TRIPLE_CENTER_FRACTION, 1e-4f)
        assertEquals(0.32f, HudRenderPolicy.TRIPLE_RIGHT_FRACTION, 1e-4f)
        assertEquals(
            1f,
            HudRenderPolicy.TRIPLE_LEFT_FRACTION + HudRenderPolicy.TRIPLE_CENTER_FRACTION + HudRenderPolicy.TRIPLE_RIGHT_FRACTION,
            1e-4f
        )
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            val l = HudRenderPolicy.tripleLeftZone(w, h)
            val c = HudRenderPolicy.tripleCenterZone(w, h)
            val r = HudRenderPolicy.tripleRightZone(w, h)
            assertEquals("왼쪽 폭", w * 0.28f, l[2] - l[0], 0.01f)
            assertEquals("가운데(지도) 폭", w * 0.40f, c[2] - c[0], 0.01f)
            assertEquals("오른쪽(안내) 폭", w * 0.32f, r[2] - r[0], 0.01f)
            assertEquals("경계 맞닫", l[2], c[0], 0.001f)
            assertEquals("경계 맞닫", c[2], r[0], 0.001f)
        }
        // 480px: 134.4 / 192(지도) / 153.6(안내) px — 지도·안내 칸 폭은 위치 교환 전과 같다
        val c480 = HudRenderPolicy.tripleCenterZone(480f, 640f)
        val r480 = HudRenderPolicy.tripleRightZone(480f, 640f)
        assertEquals(192f, c480[2] - c480[0], 0.05f)
        assertEquals(153.6f, r480[2] - r480[0], 0.05f)
        assertEquals(c480[2] - c480[0], HudRenderPolicy.tripleMapRect(480f, 640f)[2] - HudRenderPolicy.tripleMapRect(480f, 640f)[0] + 4f, 0.1f)
    }

    @Test
    fun `V073_g2 480x640 과 320x480 에서 차선 5칸·모든 요소가 겹치지 않는다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            assertTrue("${w}x$h 겹침 0", HudRenderPolicy.tripleHasNoOverlap(w, h, 5))
            assertTrue("${w}x$h 상단 2/3 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h, 5))
            val c = HudRenderPolicy.tripleGuideZone(w, h)
            val row = HudRenderPolicy.tripleLaneRowRect(w, h, 5)
            assertTrue("차선 줄이 우측 안내 구역 안: $row vs $c", row[0] >= c[0] - 0.01f && row[2] <= c[2] + 0.01f)
            for (i in 0 until 5) {
                val cell = HudRenderPolicy.tripleLaneCellRect(row, i, 5)
                assertTrue("칸 $i 구역 안", cell[0] >= c[0] - 0.01f && cell[2] <= c[2] + 0.01f)
                if (i > 0) {
                    val prev = HudRenderPolicy.tripleLaneCellRect(row, i - 1, 5)
                    assertTrue("칸 $i 겹침 0", cell[0] >= prev[2] - 0.01f)
                }
            }
            // 미니맵·가운데·왼쪽 구역은 서로 겹치지 않는다
            val zones = HudRenderPolicy.tripleZones(w, h)
            assertEquals(false, HudRenderPolicy.rectsIntersect(zones[0], zones[1]))
            assertEquals(false, HudRenderPolicy.rectsIntersect(zones[1], zones[2]))
            assertTrue(HudRenderPolicy.tripleMapRect(w, h)[0] >= zones[1][0] - 0.01f)
        }
        // 480px 칸 폭은 26px 유지, 320px 은 좁아진 가운데에 맞춰 줄어든다
        assertEquals(26f, HudRenderPolicy.tripleLaneCellWidth(480f), 0.01f)
        assertTrue(HudRenderPolicy.tripleLaneCellWidth(320f) < 26f)
        assertTrue(HudRenderPolicy.tripleLaneCellWidth(320f) >= 8f)
        assertTrue(HudRenderPolicy.tripleCenterWidthScale(480f) == 1f)
        assertTrue(HudRenderPolicy.tripleCenterWidthScale(320f) < 0.8f)
    }

    @Test
    fun `V073_g3 지상·램프·지하차도 접근에서 미니맵이 20퍼센트 더 확대된다`() {
        assertEquals(0.7f, HudRenderPolicy.tripleMapScale(false), 1e-4f)
        assertEquals(0.7f * 1.20f, HudRenderPolicy.tripleMapScale(false, 0f, approach = true), 1e-4f)
        // 도보는 접근 배율을 적용하지 않는다
        assertEquals(0.6f, HudRenderPolicy.tripleMapScale(true, 0f, approach = true), 1e-4f)
        // 다이내믹 줌 + 접근 배율
        assertEquals(0.7f * 1.45f * 1.20f, HudRenderPolicy.tripleMapScale(false, 1f, approach = true), 1e-3f)

        assertTrue(HudRenderPolicy.tripleApproachZoomActive(dynamicZoom = 0.5f))
        assertTrue(HudRenderPolicy.tripleApproachZoomActive(underpass = "enter"))
        assertTrue(HudRenderPolicy.tripleApproachZoomActive(structureKind = "tunnel"))
        assertTrue(HudRenderPolicy.tripleApproachZoomActive(structureKind = "overpass"))
        assertTrue(HudRenderPolicy.tripleApproachZoomActive(highwayGuideKind = "exit"))
        assertFalse(HudRenderPolicy.tripleApproachZoomActive())
        assertFalse(HudRenderPolicy.tripleApproachZoomActive(structureKind = ""))

        // 접근 확대로 반경이 1/1.2 로 좁아진다
        val normal = HudRenderPolicy.tripleMapRadiusM(480f, 640f, 37.5, walking = false)
        val zoomed = HudRenderPolicy.tripleMapRadiusM(480f, 640f, 37.5, walking = false, approach = true)
        assertEquals(normal / 1.20, zoomed, 0.01)
    }

    @Test
    fun `V073_g4 HudView 는 접근 확대·경유 지점·차선 검증 게이트를 배선했다`() {
        val map = hudView.substringAfter("private fun drawTripleMiniMap(").substringBefore("private fun drawTriplePlaceOutline")
        assertTrue(map.contains("HudRenderPolicy.tripleApproachZoomActive("))
        assertTrue(map.contains("HudRenderPolicy.tripleMapScale(pedestrian, if (state.v5ExtrasEnabled) state.dynamicZoom else 0f, approach, state.junctionZoom, speedZoomFactorNow)"))
        val via = hudView.substringAfter("private fun drawTripleViaPoints(").substringBefore("private fun drawTripleTransitArrival(")
        assertTrue(via.contains("HudRenderPolicy.tripleViaLabel(state.viaPoints)"))
        assertTrue(via.contains("HudRenderPolicy.tripleTransitArrivalRect(w, h, state.mapOnRight)"))
        assertTrue(via.contains("fitTextToWidth(text, p, r[2] - r[0]"))
        assertTrue(hudView.contains("else if (!eyeMinimal && !HudRenderPolicy.tripleShowsSignalBadge(state.signalState)) drawTripleViaPoints(canvas, w, h)"))
        // 차선 화살표는 검증된 공개 자료(lanePublic)일 때만 그린다
        val lanes = hudView.substringAfter("private fun drawTripleLaneArrows(").substringBefore("private fun drawTripleLaneShape(")
        assertTrue(lanes.contains("if (!state.lanePublic) return"))
        // 가운데 32% 폭에서도 거리 글자가 넘치지 않게 가로 배율 적용
        assertTrue(hudView.contains("HudRenderPolicy.tripleCenterWidthScale(w, state.mapOnRight)"))
        assertEquals("", HudRenderPolicy.tripleViaLabel("  "))
        assertEquals("가정교차로 · 계산역", HudRenderPolicy.tripleViaLabel(" 가정교차로 · 계산역 "))
    }

    // ── CENTER-01: 우측 미니맵 방향 SSOT ─────────────────────────────────
    @Test
    fun `V073_g5 중앙 화살표는 우측 미니맵 진출 방위로 정렬하고 v0_72 정책도 유지한다`() {
        val fn = hudView.substringAfter("private fun tripleCenterManeuver(): String").substringBefore("private fun activeInstruction")
        assertTrue(fn.contains("CenterManeuverPolicy.alignWithMapGeometry(aligned, bend)"))
        assertTrue(fn.contains("CenterManeuverPolicy.alignWithMapDirection(geomAligned, mapExitDelta)"))
        assertTrue(fn.contains("turnExitHeadingDeg(state.waypoints, state.turnLat, state.turnLng)"))
        assertTrue(fn.contains("displayBearingDeg"))
    }

    // ── HudView 안전 초기화 ───────────────────────────────────────────────
    @Test
    fun `V073_g6 HudView 는 state 없이 생성돼도 안전하다`() {
        val view = HudView(TestContext())
        assertNotNull(view)
        view.state = HudState(viaPoints = "가정교차로 · 계산역", laneTurns = "L,S,R", lanePublic = true)
        assertEquals("가정교차로 · 계산역", view.state.viaPoints)
        assertTrue(view.state.lanePublic)
        // 생성자·정책 소스의 null 방어 유지
        assertTrue(hudView.contains("val s: HudState? = state"))
    }

    // ── MINIMAP-01: 도로 위계 3단 (OutlineFilter) ─────────────────────────
    private fun fillBand(px: IntArray, w: Int, y0: Int, y1: Int, color: Int) {
        for (y in y0..y1) for (x in 0 until w) px[y * w + x] = color
    }

    @Test
    fun `V073_g7 주행 타일은 본선 굵은 실선·보조 실선·측도 얋은 점선 3단으로 그린다`() {
        val w = 160; val h = 80
        val bg = 0xFFF2EFE9.toInt()
        val px = IntArray(w * h) { bg }
        fillBand(px, w, 8, 15, 0xFFE892A2.toInt())   // 고속도로(본선, 8px)
        fillBand(px, w, 30, 33, 0xFFF7FABF.toInt())  // 보조간선(보조, 4px)
        fillBand(px, w, 50, 53, 0xFFFFFFFF.toInt())  // 흰 측도(4px)

        // 위계 판정
        assertEquals(OutlineFilter.TIER_MAIN, OutlineFilter.roadTierOf(0xFFE892A2.toInt(), 4))
        assertEquals(OutlineFilter.TIER_MEDIUM, OutlineFilter.roadTierOf(0xFFE892A2.toInt(), 1)) // 얇은 램프·진입로
        assertEquals(OutlineFilter.TIER_MEDIUM, OutlineFilter.roadTierOf(0xFFF7FABF.toInt(), 4))
        assertEquals(OutlineFilter.TIER_MINOR, OutlineFilter.roadTierOf(0xFFFFFFFF.toInt(), 4))
        assertEquals(-1, OutlineFilter.roadTierOf(bg, 4))

        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = true)
        var mainPx = 0; var mediumPx = 0; var minorPx = 0
        for (c in out) {
            when (c) {
                OutlineFilter.ROAD_LINE_COLOR_MAIN -> mainPx++
                OutlineFilter.ROAD_LINE_COLOR_MEDIUM -> mediumPx++
                OutlineFilter.ROAD_LINE_COLOR_MINOR -> minorPx++
            }
        }
        assertEquals(0x00FF66, OutlineFilter.ROAD_LINE_COLOR_MAIN and 0xFFFFFF)
        assertEquals(0x00AA44, OutlineFilter.ROAD_LINE_COLOR_MEDIUM and 0xFFFFFF)
        assertEquals(0x006629, OutlineFilter.ROAD_LINE_COLOR_MINOR and 0xFFFFFF)
        assertTrue("본선 선 $mainPx", mainPx > 150)
        assertTrue("보조 선 $mediumPx", mediumPx > 60)
        assertTrue("측도 선 $minorPx", minorPx in 30..150)

        // 본선은 2px 두께(굵은 실선) — 가운데 열에서 2칸
        fun litInColumn(x: Int, y0: Int, y1: Int, color: Int) =
            (y0..y1).count { y -> out[y * w + x] == color }
        assertEquals("본선 2px", 2, litInColumn(80, 0, 25, OutlineFilter.ROAD_LINE_COLOR_MAIN))
        assertEquals("보조 1px 실선", 1, litInColumn(80, 25, 45, OutlineFilter.ROAD_LINE_COLOR_MEDIUM))
        // 측도는 1px 선을 4px 마다 1px 비운 점선 — 전체 열 길이보다 적다
        assertTrue("측도는 점선: $minorPx < ${w}", minorPx < 128)
        assertTrue("점선이 너무 성기지 않음: $minorPx", minorPx > 60)
        assertTrue(policy.contains("TRIPLE_APPROACH_ZOOM = 1.20f"))
        assertTrue(outline.contains("ROAD_LINE_COLOR_MAIN"))
    }
}
