package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.20 순수 렌더링 정책 검증.
 *  - 순수 경로선 HUD 모드 플래그(배경 지도 타일 0장)
 *  - 교차로 접근 시 자동 줌인 계산(250m 이내 +1단계, 통과·이탈 시 복귀)
 *  - 시선 정중앙 비우기 배치(상단 30% 위 · 하단 70% 아래)
 */
class HudRenderPolicyTest {

    @Test
    fun routeHudModeSkipsAllBaseMapTiles() {
        assertTrue(HudRenderPolicy.isRouteHudMode("route_hud"))
        assertTrue(HudRenderPolicy.isRouteHudMode("ROUTE_HUD"))
        assertFalse(HudRenderPolicy.drawsBaseMapTiles("route_hud"))
        assertEquals(HudRenderPolicy.MAP_STYLE_ROUTE_HUD, HudRenderPolicy.normalizeMapStyle(" route_hud "))
    }

    @Test
    fun roadModeIsDefaultAndStillDrawsBaseMapTiles() {
        assertFalse(HudRenderPolicy.isRouteHudMode("road"))
        assertFalse(HudRenderPolicy.isRouteHudMode(""))
        assertFalse(HudRenderPolicy.isRouteHudMode(null))
        assertFalse(HudRenderPolicy.isRouteHudMode("unknown"))
        assertTrue(HudRenderPolicy.drawsBaseMapTiles("road"))
        assertEquals(HudRenderPolicy.MAP_STYLE_ROAD, HudRenderPolicy.normalizeMapStyle(null))
        assertEquals(HudRenderPolicy.MAP_STYLE_ROAD, HudRenderPolicy.normalizeMapStyle("unknown"))
    }

    @Test
    fun autoZoomKicksInWithin250mOfIntersection() {
        // 차량: 다음 좌회전이 240m 앞 → 16→17
        assertTrue(HudRenderPolicy.shouldAutoZoom("turn-left", 240.0, false))
        assertEquals(17, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = true))
        assertEquals(16, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false))

        // 경계값: 250m는 켜짐, 251m는 (아직 줌인 전이면) 꺼짐
        assertTrue(HudRenderPolicy.shouldAutoZoom("turn-left", 250.0, false))
        assertFalse(HudRenderPolicy.shouldAutoZoom("turn-left", 251.0, false))

        // 우회전·유턴·회전교차로·분기점·램프도 주요 교차로
        assertTrue(HudRenderPolicy.shouldAutoZoom("turn-right", 200.0, false))
        assertTrue(HudRenderPolicy.shouldAutoZoom("uturn-left", 200.0, false))
        assertTrue(HudRenderPolicy.shouldAutoZoom("roundabout-right", 200.0, false))
        assertTrue(HudRenderPolicy.shouldAutoZoom("fork-left", 200.0, false))
        assertTrue(HudRenderPolicy.shouldAutoZoom("ramp-right", 200.0, false))
    }

    @Test
    fun autoZoomReturnsToBaseOnStraightAndAfterPassing() {
        // 교차로를 지나 직진 안내로 돌아오면 원래 줌으로 복귀
        assertFalse(HudRenderPolicy.shouldAutoZoom("straight", 180.0, true))
        assertFalse(HudRenderPolicy.shouldAutoZoom("depart", 180.0, true))
        assertFalse(HudRenderPolicy.shouldAutoZoom("arrive", 20.0, true))
        assertFalse(HudRenderPolicy.shouldAutoZoom("slight-left", 120.0, true))
        // 다음 교차로가 아직 250m 밖이면 복귀
        assertFalse(HudRenderPolicy.shouldAutoZoom("turn-right", 300.0, true))
        // 280m까지는 유지(250m 경계 깜빡임 방지 히스테리시스)
        assertTrue(HudRenderPolicy.shouldAutoZoom("turn-right", 251.0, true))
        assertTrue(HudRenderPolicy.shouldAutoZoom("turn-right", 280.0, true))
        assertFalse(HudRenderPolicy.shouldAutoZoom("turn-right", 281.0, true))
        assertEquals(16, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false))
    }

    @Test
    fun walkingZoomIs19AndAutoZoomOnlyAddsRenderScale() {
        // v2.21: 도보 기본 타일 줌은 19(최대), 교차로 자동 줌인은 타일을 더 올릴 수 없어 화면 배율로 확대한다.
        assertEquals(19, HudRenderPolicy.baseZoom(walking = true))
        assertEquals(19, HudRenderPolicy.effectiveZoom(walking = true, autoZoomed = false))
        assertEquals(19, HudRenderPolicy.effectiveZoom(walking = true, autoZoomed = true))
        assertEquals(HudRenderPolicy.MAX_ZOOM, HudRenderPolicy.effectiveZoom(walking = true, autoZoomed = true))
        // 안내가 없으면(안전운전 모드) 자동 줌인하지 않는다
        assertFalse(HudRenderPolicy.shouldAutoZoom("turn-left", 100.0, false, hasGuidance = false))
        // 거리 미확정(-1)이면 켜지 않는다
        assertFalse(HudRenderPolicy.shouldAutoZoom("turn-left", -1.0, false))
    }

    @Test
    fun walkingMapIsMuchBiggerThanV220() {
        // v0.71 (WALK-01): 도보는 타일 줌 19 + 캔버스 3.2배(2배 확대) → v2.20(zoom 18)보다 건물이 6.4배 크게 보인다.
        assertEquals(3.2f, HudRenderPolicy.mapScale(walking = true, autoZoomed = false))
        assertTrue(HudRenderPolicy.mapScale(walking = true, autoZoomed = false) >= HudRenderPolicy.MIN_WALK_MAP_SCALE)
        // 교차로에서는 1.25배 더(19 + 2.0배 화면 확대 → v2.20 대비 4배)
        assertEquals(
            HudRenderPolicy.WALK_MAP_SCALE * HudRenderPolicy.AUTO_ZOOM_SCALE,
            HudRenderPolicy.mapScale(walking = true, autoZoomed = true), 0.001f
        )
        assertEquals(4.0f, HudRenderPolicy.mapScale(walking = true, autoZoomed = true), 0.001f)
        // 차량·대중교통은 v2.20 그대로(줌 16·배율 1.0)
        assertEquals(1f, HudRenderPolicy.mapScale(walking = false, autoZoomed = false))
        assertEquals(1f, HudRenderPolicy.mapScale(walking = false, autoZoomed = true))
        assertEquals(16, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false))
        assertEquals(17, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = true))
        // 배율 종합: 도보 25.6배(차량 대비) — v0.70 12.8배의 2배(v0.71 도보 2배 확대)
        assertEquals(25.6, HudRenderPolicy.magnificationVsDrive(walking = true, autoZoomed = false), 0.01)
        // 차량은 v2.20 그대로(1.0배 기준)
        assertEquals(1.0, HudRenderPolicy.magnificationVsDrive(walking = false, autoZoomed = false), 0.01)
        // v0.71 (WALK-01): v2.20(줌 18·1.0배) 대비 도보 6.4배(직전 3.2배의 2배), 자동 줌 시 차량 대비 32배
        assertEquals(6.4, HudRenderPolicy.magnificationVsV220Walking(), 0.01)
        assertEquals(32.0, HudRenderPolicy.magnificationVsDrive(walking = true, autoZoomed = true), 0.01)
    }

    @Test
    fun walkingArrowShowsNextManeuverNotThePassedOne() {
        // 폰이 다음 회전(우회전)을 보내면 그 방향을 쓴다 — 스텝의 maneuver(출발)는 이미 지나온 회전이다.
        assertEquals("right", HudRenderPolicy.walkingManeuver("depart", "right"))
        assertEquals("우회전 — 인천대로", HudRenderPolicy.walkingInstruction("출발", "우회전 — 인천대로"))
        // 구버전 폰처럼 다음 회전 정보가 비어 있으면 현재 스텝 값을 그대로 쓴다.
        assertEquals("depart", HudRenderPolicy.walkingManeuver("depart", ""))
        assertEquals("출발", HudRenderPolicy.walkingInstruction("출발", ""))
        // 도착 화면에서는 화살표 상자를 띄우지 않는다
        assertTrue(HudRenderPolicy.showsWalkArrow(walking = true, hasGuidance = true, arrived = false))
        assertFalse(HudRenderPolicy.showsWalkArrow(walking = true, hasGuidance = true, arrived = true))
        assertFalse(HudRenderPolicy.showsWalkArrow(walking = true, hasGuidance = false, arrived = false))
        assertFalse(HudRenderPolicy.showsWalkArrow(walking = false, hasGuidance = true, arrived = false))
    }

    @Test
    fun walkingArrowBoxFitsEveryGlassesViewportAndKeepsCenterClear() {
        // 로키드 안경 화면은 기기·회전에 따라 480x640·640x480·480x480 등으로 들어온다.
        val viewports = listOf(480f to 640f, 640f to 480f, 480f to 480f, 600f to 600f, 384f to 480f)
        for ((w, h) in viewports) {
            val box = HudRenderPolicy.walkArrowBoxRect(w, h)
            val label = HudRenderPolicy.walkArrowLabelRect(w, h)
            val name = "${w.toInt()}x${h.toInt()}"
            // 1) 화면 안에 들어온다
            assertTrue("$name box left", box[0] >= 0f)
            assertTrue("$name box right", box[2] <= w)
            assertTrue("$name box top", box[1] >= 0f)
            assertTrue("$name box bottom", box[3] <= h)
            assertTrue("$name label top", label[1] >= 0f)
            // 2) 정중앙 40% 걷는 길을 가리지 않는다 — 상자·거리 글자 모두 70% 아래에서 시작
            assertTrue("$name center", box[1] >= HudRenderPolicy.bottomElementsTop(h) - 0.5f)
            assertTrue("$name label center", label[1] >= HudRenderPolicy.bottomElementsTop(h) - 0.5f)
            assertTrue(
                "$name centerClear",
                HudRenderPolicy.centerKeptClear(HudRenderPolicy.guidanceBandLimit(h), label[1], h)
            )
            // 3) 가로 가운데 정렬
            assertEquals(name, w / 2f, (box[0] + box[2]) / 2f, 0.01f)
            // 4) 상자 크기·거리 글자 자리가 겹치지 않는다
            assertEquals(name, HudRenderPolicy.WALK_ARROW_BOX_SIZE, box[3] - box[1], 0.01f)
            assertEquals(name, box[1], label[3], 0.01f)
            assertEquals(name, w / 2f + HudRenderPolicy.WALK_ARROW_LABEL_HALF_WIDTH, label[2], 0.01f)
        }
    }

    @Test
    fun turnClassificationMatchesLegacyRules() {
        assertTrue(HudRenderPolicy.isIntersectionTurn("turn-left"))
        assertTrue(HudRenderPolicy.isIntersectionTurn("sharp_right"))
        assertTrue(HudRenderPolicy.isIntersectionTurn("uturn"))
        assertTrue(HudRenderPolicy.isIntersectionTurn("roundabout-left"))
        assertTrue(HudRenderPolicy.isIntersectionTurn("fork"))
        assertTrue(HudRenderPolicy.isIntersectionTurn("ramp-right"))
        assertFalse(HudRenderPolicy.isIntersectionTurn("straight"))
        assertFalse(HudRenderPolicy.isIntersectionTurn("depart"))
        assertFalse(HudRenderPolicy.isIntersectionTurn("arrive"))
        assertFalse(HudRenderPolicy.isIntersectionTurn("slight left"))
        assertFalse(HudRenderPolicy.isIntersectionTurn("keep-right"))
        assertFalse(HudRenderPolicy.isIntersectionTurn("merge"))
        assertFalse(HudRenderPolicy.isIntersectionTurn(""))
    }

    @Test
    fun peripheralLayoutKeepsCenterFortyPercentClear() {
        // 480x640 안경 화면
        val h = 640f
        assertEquals(192f, HudRenderPolicy.guidanceBandLimit(h), 0.01f)
        assertEquals(448f, HudRenderPolicy.bottomElementsTop(h), 0.01f)
        // 상단 띠(상태줄 y=60, 안내 띠 66~192)와 하단 요소(448~632)는 정중앙 192~448 을 비운다
        assertTrue(HudRenderPolicy.centerKeptClear(192f, 448f, h))
        assertTrue(HudRenderPolicy.guidanceBandLimit(h) < h / 2f)
        assertTrue(HudRenderPolicy.bottomElementsTop(h) > h / 2f)
        // 정중앙을 가리는 배치(예전처럼 상단 띠가 화면 중간까지 내려오면)는 실패한다
        assertFalse(HudRenderPolicy.centerKeptClear(320f, 448f, h))
        assertFalse(HudRenderPolicy.centerKeptClear(192f, 300f, h))
    }
}
