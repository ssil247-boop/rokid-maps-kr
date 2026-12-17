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
    fun walkingAutoZoomGoes18to19AndNeverExceedsMaxZoom() {
        assertEquals(18, HudRenderPolicy.baseZoom(walking = true))
        assertEquals(18, HudRenderPolicy.effectiveZoom(walking = true, autoZoomed = false))
        assertEquals(19, HudRenderPolicy.effectiveZoom(walking = true, autoZoomed = true))
        assertEquals(HudRenderPolicy.MAX_ZOOM, HudRenderPolicy.effectiveZoom(walking = true, autoZoomed = true))
        // 안내가 없으면(안전운전 모드) 자동 줌인하지 않는다
        assertFalse(HudRenderPolicy.shouldAutoZoom("turn-left", 100.0, false, hasGuidance = false))
        // 거리 미확정(-1)이면 켜지 않는다
        assertFalse(HudRenderPolicy.shouldAutoZoom("turn-left", -1.0, false))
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
