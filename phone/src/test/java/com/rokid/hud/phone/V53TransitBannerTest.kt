package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v5.3 (#1) 단위 테스트 — 대중교통 승차 배너(몇 번 버스/몇 호선 탑승) + 정거장 남음 표시.
 */
class V53TransitBannerTest {

    private val bus = NavigationStep(
        instruction = "버스 72 승차", maneuver = "straight", distance = 3000.0, duration = 900.0,
        locationLat = 37.4563, locationLng = 126.7052,
        transitType = "BUS", transitLine = "72", boardStop = "시청앞", alightStop = "구월사거리", stopCount = 5
    )

    private val subway = NavigationStep(
        instruction = "지하철 1호선 승차", maneuver = "straight", distance = 8000.0, duration = 1200.0,
        locationLat = 37.4750, locationLng = 126.6200,
        transitType = "SUBWAY", transitLine = "1호선", boardStop = "인천역", alightStop = "동암",
        stopCount = 4, transitDirection = "인천"
    )

    @Test
    fun `정류장에 도착하면 몇 번 버스 몇 호선 탑승을 배너로 보여 준다`() {
        assertEquals("시청앞 정류장", V53TransitBannerPolicy.stopLabel(bus))
        assertEquals("72번 버스", V53TransitBannerPolicy.vehicleName(bus))
        assertEquals("🚏 시청앞 정류장 · 72번 버스 탑승", V53TransitBannerPolicy.atStopBanner(bus))
        assertEquals("인천역", V53TransitBannerPolicy.stopLabel(subway))
        assertEquals("1호선 인천 방면 열차", V53TransitBannerPolicy.vehicleName(subway))
        assertEquals("🚇 인천역 · 1호선 인천 방면 열차 탑승", V53TransitBannerPolicy.atStopBanner(subway))
    }

    @Test
    fun `도보 중에는 정류장까지 거리와 탑승 노선을 함께 보여 준다`() {
        assertEquals("🚶 시청앞 정류장까지 240m · 72번 버스 탑승", V53TransitBannerPolicy.walkingBanner(bus, 240.0))
        assertEquals("🚶 시청앞 정류장까지 1.2km · 72번 버스 탑승", V53TransitBannerPolicy.walkingBanner(bus, 1200.0))
        assertEquals("240m", V53TransitBannerPolicy.walkDistance(240.0))
        assertEquals("45m", V53TransitBannerPolicy.walkDistance(45.0))
        assertEquals("120m", V53TransitBannerPolicy.walkDistance(118.0))
        assertEquals("1.5km", V53TransitBannerPolicy.walkDistance(1500.0))
    }

    @Test
    fun `bannerFor 는 45m 안이나 승차 대기면 도착 배너를 쓴다`() {
        assertEquals(V53TransitBannerPolicy.atStopBanner(bus), V53TransitBannerPolicy.bannerFor(bus, 30.0, false))
        assertEquals(V53TransitBannerPolicy.atStopBanner(bus), V53TransitBannerPolicy.bannerFor(bus, 800.0, true))
        assertEquals(V53TransitBannerPolicy.walkingBanner(bus, 300.0), V53TransitBannerPolicy.bannerFor(bus, 300.0, false))
        assertEquals("", V53TransitBannerPolicy.bannerFor(null, 100.0, false))
        assertEquals("", V53TransitBannerPolicy.bannerFor(bus, Double.NaN, false))
    }

    @Test
    fun `탑승 중에는 현재 정류장과 남은 정거장 수를 정거장 남음으로 보여 준다`() {
        assertEquals("3정거장 남음", V53TransitBannerPolicy.remainText(3))
        assertEquals("현재 남동구청 정류장 · 3정거장 남음", V53TransitBannerPolicy.rideRemainLine("남동구청 정류장", 3))
        assertEquals("현재 만수동 정류장 · 1정거장 남음", V53TransitBannerPolicy.rideRemainLine("만수동 정류장", 1))
        assertEquals("현재 구월사거리 정류장 · 곧 하차", V53TransitBannerPolicy.rideRemainLine("구월사거리 정류장", 0))
        assertEquals("하차할 구월사거리 정류장까지 3정거장 남음", V53TransitBannerPolicy.untilAlightText("구월사거리 정류장", 3))
        assertEquals("하차할 인천역까지 2정거장 남음", V53TransitBannerPolicy.untilAlightText("인천역", 2))
    }
}
