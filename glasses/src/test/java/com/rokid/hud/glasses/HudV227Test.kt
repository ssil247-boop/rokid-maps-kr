package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v2.27 **안경 HUD** 단위 테스트 — 고속도로 구분 · 화살표-안내 방향 일치 · 미니멀 지도.
 *
 * 사용자 요청(2026-12-18):
 *  - *"차량화살표 내비안내방향과 일치시키고"*
 *  - *"고속도로 구분"*
 *  - *"모든 안경 내비 건물표시 평이 좋은 것 벤치마킹 — 단순하면서 눈이 어지럽지 않게"*
 */
class HudV227Test {

    private val mPerDegLat = 111_320.0

    private fun offset(lat: Double, lng: Double, northM: Double, eastM: Double): Waypoint =
        Waypoint(
            lat + northM / mPerDegLat,
            lng + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(lat)))
        )

    private val baseLat = 37.4563
    private val baseLng = 126.7052

    /** 북쪽 200m → 동쪽 200m 로 꺾이는 우회전 경로 */
    private fun rightTurnRoute(): List<Waypoint> = listOf(
        offset(baseLat, baseLng, 0.0, 0.0),
        offset(baseLat, baseLng, 100.0, 0.0),
        offset(baseLat, baseLng, 200.0, 0.0),
        offset(baseLat, baseLng, 200.0, 100.0),
        offset(baseLat, baseLng, 200.0, 200.0)
    )

    /** 북쪽 200m → 서쪽 200m 로 꺾이는 좌회전 경로 */
    private fun leftTurnRoute(): List<Waypoint> = listOf(
        offset(baseLat, baseLng, 0.0, 0.0),
        offset(baseLat, baseLng, 100.0, 0.0),
        offset(baseLat, baseLng, 200.0, 0.0),
        offset(baseLat, baseLng, 200.0, -100.0),
        offset(baseLat, baseLng, 200.0, -200.0)
    )

    // ── 화살표 = 내비 안내 방향 ────────────────────────────────────────────

    @Test
    fun `heading-up 직진 - 화살표는 경로선 위 정면 0도`() {
        // 폰이 경로 접선 방위를 그대로 보낸다(맵 매칭) → 지도도 그 방위로 돌아가 있다.
        for (bearing in listOf(0.0, 37.0, 128.0, 250.0, 359.0)) {
            val angle = HudRenderPolicy.playerArrowAngleDeg(
                mapBearingDeg = bearing,
                travelHeadingDeg = bearing,
                turnExitHeadingDeg = null,
                distToTurnM = 500.0,
                maneuver = "straight"
            )
            assertEquals("bearing=$bearing", 0.0, angle, 0.001)
        }
    }

    @Test
    fun `회전이 멀면 화살표는 직진 방향 그대로`() {
        for (m in listOf("left", "right", "uturn", "slight_left", "slight_right")) {
            val angle = HudRenderPolicy.playerArrowAngleDeg(
                mapBearingDeg = 90.0,
                travelHeadingDeg = 90.0,
                turnExitHeadingDeg = 180.0,
                distToTurnM = 400.0,
                maneuver = m
            )
            assertEquals("maneuver=$m", 0.0, angle, 0.001)
        }
    }

    @Test
    fun `좌회전 안내 - 화살표가 왼쪽(음수)으로 꺾인다`() {
        val route = leftTurnRoute()
        val exit = HudRenderPolicy.turnExitHeadingDeg(route, route[2].latitude, route[2].longitude)
        assertTrue("경로에서 좌회전 진출 방위를 읽는다", exit != null)
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = exit,
            distToTurnM = 30.0,
            maneuver = "left"
        )
        assertTrue("좌회전이면 왼쪽($angle)", angle < -5.0)
        assertTrue("안내 아이콘과 같은 쪽", HudRenderPolicy.maneuverSign("left") < 0)
    }

    @Test
    fun `우회전 안내 - 화살표가 오른쪽(양수)으로 꺾인다`() {
        val route = rightTurnRoute()
        val exit = HudRenderPolicy.turnExitHeadingDeg(route, route[2].latitude, route[2].longitude)
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = exit,
            distToTurnM = 30.0,
            maneuver = "right"
        )
        assertTrue("우회전이면 오른쪽($angle)", angle > 5.0)
    }

    @Test
    fun `경로선과 안내 방향이 어긋나도 안내 아이콘 쪽으로 꺾인다`() {
        // 유턴 지점에서 경로선은 오른쪽으로 빠지지만 안내는 좌회전인 경우 —
        // 화살표가 안내(좌회전)를 따라야 아이콘과 반대로 꺾이지 않는다.
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 90.0,
            distToTurnM = 20.0,
            maneuver = "left"
        )
        assertTrue("안내 방향(좌회전)을 따른다($angle)", angle < 0.0)
    }

    @Test
    fun `지도 방위와 진행 방위가 다르면 그 차이만큼 보정한다`() {
        // 지도는 북쪽 고정, 경로는 동쪽 — 화살표는 오른쪽 90°
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 90.0,
            distToTurnM = 600.0,
            maneuver = "straight"
        )
        assertEquals(90.0, angle, 0.001)
    }

    @Test
    fun `좌우 부호 매핑이 안내 아이콘과 같다`() {
        assertTrue(HudRenderPolicy.maneuverSign("left") < 0)
        assertTrue(HudRenderPolicy.maneuverSign("sharp_left") < 0)
        assertTrue(HudRenderPolicy.maneuverSign("slight_left") < 0)
        assertTrue(HudRenderPolicy.maneuverSign("right") > 0)
        assertTrue(HudRenderPolicy.maneuverSign("sharp_right") > 0)
        assertTrue(HudRenderPolicy.maneuverSign("slight_right") > 0)
        assertEquals(0, HudRenderPolicy.maneuverSign("straight"))
        assertEquals(0, HudRenderPolicy.maneuverSign("arrive"))
        assertEquals(0, HudRenderPolicy.maneuverSign("ramp"))
    }

    @Test
    fun `정차 중 방위가 같으면 화살표가 흔들리지 않는다`() {
        val a = HudRenderPolicy.playerArrowAngleDeg(120.0, 120.0, 200.0, 40.0, maneuver = "straight")
        val b = HudRenderPolicy.playerArrowAngleDeg(120.0, 120.0, 200.0, 38.0, maneuver = "straight")
        assertEquals(0.0, a, 0.001)
        assertEquals(0.0, b, 0.001)
    }

    // ── 고속도로 구분 ────────────────────────────────────────────────────

    @Test
    fun `고속도로 배지 문구`() {
        assertEquals("고속도로", HudRenderPolicy.highwayBadgeText("highway", ""))
        assertEquals("고속도로 경부", HudRenderPolicy.highwayBadgeText("highway", "경부고속도로"))
        assertEquals("고속도로 서울외곽순환", HudRenderPolicy.highwayBadgeText("highway", "서울외곽순환고속도로"))
        // 일반도로에서는 배지를 그리지 않는다
        assertEquals("", HudRenderPolicy.highwayBadgeText("general", "인주대로"))
        assertEquals("", HudRenderPolicy.highwayBadgeText("", "인주대로"))
        assertEquals("", HudRenderPolicy.highwayBadgeText(null, ""))
    }

    @Test
    fun `고속도로 IC 분기는 과하게 당기지 않는다`() {
        // 일반도로 교차로: 타일 2단계(4배) + 화면 1.25배 = 5배
        assertEquals(18, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false, focused = true, roadClass = "general"))
        assertEquals(1.25f, HudRenderPolicy.mapScale(walking = false, autoZoomed = false, focused = true, roadClass = "general"), 0.001f)
        // 고속도로 분기: 타일 1단계(2배), 화면 배율 그대로 = 2배
        assertEquals(17, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false, focused = true, roadClass = "highway"))
        assertEquals(1.0f, HudRenderPolicy.mapScale(walking = false, autoZoomed = false, focused = true, roadClass = "highway"), 0.001f)
        assertEquals(1, HudRenderPolicy.focusZoomStep("highway"))
        assertEquals(2, HudRenderPolicy.focusZoomStep("general"))
        // 고속도로 집중 확대는 일반도로의 절반 이하로 유지된다
        val hi = (1 shl HudRenderPolicy.effectiveZoom(false, false, true, "highway")).toDouble() /
            (1 shl HudRenderPolicy.DRIVE_ZOOM) * HudRenderPolicy.mapScale(false, false, true, "highway")
        val gen = (1 shl HudRenderPolicy.effectiveZoom(false, false, true, "general")).toDouble() /
            (1 shl HudRenderPolicy.DRIVE_ZOOM) * HudRenderPolicy.mapScale(false, false, true, "general")
        assertTrue("고속도로 확대 배율은 2배($hi)", hi in 1.9..2.1)
        assertTrue("일반도로 교차로는 5배($gen)", gen in 4.9..5.1)
    }

    // ── 미니멀 지도 배치·밀도 ────────────────────────────────────────────

    @Test
    fun `고속도로 배지는 상단 띠 안에서 거리 글자와 겹치지 않는다`() {
        val w = 480f
        val h = 640f
        val badge = HudRenderPolicy.roadBadgeRect(8f, HudRenderPolicy.guidanceBandLimit(h) - 40f, "고속도로", 13f)
        // 상단 띠(30%) 안
        assertTrue("배지 아래끝이 상단 띠 안", badge[3] <= HudRenderPolicy.guidanceBandLimit(h))
        // 화면 오른쪽(거리 글자 자리)을 침범하지 않는다
        assertTrue("배지는 왼쪽 절반 안", badge[2] < w / 2)
        // 정중앙 보호 구간과 겹치지 않는다
        assertFalse(HudRenderPolicy.rectsIntersect(badge, HudRenderPolicy.centerFreeRect(w, h)))
        // 경고 밴드·하단 안내와도 겹치지 않는다
        assertFalse(HudRenderPolicy.rectsIntersect(badge, HudRenderPolicy.warningBandRect(w, h, false, true)))
        assertFalse(HudRenderPolicy.rectsIntersect(badge, HudRenderPolicy.bottomNavRect(w, h, false, true)))
    }

    @Test
    fun `주행 중 라벨·건물 밀도 - 지도층은 은은하고 경로선만 고대비`() {
        // 기본 지도(건물·보조도로) 밝기는 경로선(255)보다 확실히 어둡다
        assertTrue(
            "건물 윤곽 최대 밝기 ${OutlineFilter.EDGE_FULL_VALUE} < 경로선 255",
            OutlineFilter.EDGE_FULL_VALUE <= 170
        )
        assertTrue(
            "건물 윤곽 최소 밝기 ${OutlineFilter.EDGE_MIN_VALUE} 는 은은해야 한다",
            OutlineFilter.EDGE_MIN_VALUE <= 120
        )
        // 한 타일에서 그리는 윤곽선 덩어리는 10개 이하(건물을 모두 그리지 않는다)
        assertTrue("윤곽선 덩어리 최대 ${OutlineFilter.MAX_OUTLINE_COMPONENTS}개", OutlineFilter.MAX_OUTLINE_COMPONENTS <= 10)
        // 주요 지점 이름표도 4개까지만
        assertTrue(HudRenderPolicy.maxLandmarkLabels() <= 4)
    }

    @Test
    fun `경로선은 화살표가 지나는 자리에서 화면 위로 곧게 뻗는다`() {
        // 경로 접선 방위로 지도를 돌리면 화면에서 경로선 방향 = 위(0°)
        val tangent = HudRenderPolicy.routeTangentHeadingDeg(rightTurnRoute(), baseLat, baseLng)
        assertTrue(tangent != null)
        val onScreen = HudRenderPolicy.signedDeltaDeg(tangent!!, tangent)
        assertEquals(0.0, onScreen, 0.001)
        // 화살표 각도도 0 → 경로선과 화살표가 같은 방향
        val arrow = HudRenderPolicy.playerArrowAngleDeg(tangent, tangent, null, 500.0, maneuver = "straight")
        assertEquals(0.0, arrow, 0.001)
        assertTrue(abs(arrow - onScreen) < 0.001)
    }
}
