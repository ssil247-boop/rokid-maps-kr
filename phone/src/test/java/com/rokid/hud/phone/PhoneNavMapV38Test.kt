package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v3.8 **폰 내비 지도 정책** 테스트 — 도보 근접 줌·주행 줌 복귀·내 위치 오프셋·방향 화살표·
 * 경로선 도보/실선 분류(안경 전송용 walkRanges 포함).
 */
class PhoneNavMapV38Test {

    private fun step(
        instruction: String = "",
        maneuver: String = "straight",
        distance: Double = 100.0,
        lat: Double = 37.5,
        lng: Double = 127.0,
        transitType: String = "",
        boardStop: String = "",
        transitLine: String = ""
    ) = NavigationStep(
        instruction = instruction, maneuver = maneuver, distance = distance, duration = 60.0,
        locationLat = lat, locationLng = lng,
        transitType = transitType, transitLine = transitLine, boardStop = boardStop
    )

    // ── 1. 줌 정책 ──────────────────────────────────────────────────────

    @Test
    fun `도보 목표 줌은 18_5에서 19_0 사이이고 주행은 16_0에서 17_0 사이이다`() {
        val walk = PhoneNavMapPolicy.targetZoom(walking = true)
        val drive = PhoneNavMapPolicy.targetZoom(walking = false)
        assertTrue("walk zoom $walk >= 18.5", walk >= 18.5)
        assertTrue("walk zoom $walk <= 19.0", walk <= 19.0)
        assertTrue("drive zoom $drive >= 16.0", drive >= 16.0)
        assertTrue("drive zoom $drive <= 17.0", drive <= 17.0)
        assertTrue("도보 줌이 주행보다 훨씬 가깝다", walk - drive >= 1.5)
    }

    @Test
    fun `줌은 한 틱에 최대 step 만큼만 부드럽게 옮겨 간다`() {
        var z = PhoneNavMapPolicy.DRIVE_ZOOM
        val walk = PhoneNavMapPolicy.targetZoom(true)
        z = PhoneNavMapPolicy.stepZoom(z, walk)
        assertEquals(PhoneNavMapPolicy.DRIVE_ZOOM + PhoneNavMapPolicy.ZOOM_STEP_PER_TICK, z, 1e-9)
        // 충분히 반복하면 도보 줌에 도달한다
        repeat(20) { z = PhoneNavMapPolicy.stepZoom(z, walk) }
        assertEquals(walk, z, 1e-9)
        // 다시 주행 줌으로 복귀
        repeat(20) { z = PhoneNavMapPolicy.stepZoom(z, PhoneNavMapPolicy.DRIVE_ZOOM) }
        assertEquals(PhoneNavMapPolicy.DRIVE_ZOOM, z, 1e-9)
        // 목표에 가까우면 한 번에 도달
        assertEquals(walk, PhoneNavMapPolicy.stepZoom(walk - 0.1, walk), 1e-9)
        // 비정상 현재값은 목표로
        assertEquals(walk, PhoneNavMapPolicy.stepZoom(Double.NaN, walk), 1e-9)
    }

    // ── 2. 내 위치 오프셋 ────────────────────────────────────────────────

    @Test
    fun `내 위치 오프셋은 화면 높이의 30에서 35퍼센트이다`() {
        assertEquals(PhoneNavMapPolicy.USER_OFFSET_FRACTION, 0.32f, 0.0001f)
        assertTrue(PhoneNavMapPolicy.USER_OFFSET_FRACTION >= 0.30f)
        assertTrue(PhoneNavMapPolicy.USER_OFFSET_FRACTION <= 0.35f)
        val h = 2000
        val px = PhoneNavMapPolicy.userOffsetPx(h)
        assertTrue("offset $px", px >= h * 0.30 && px <= h * 0.35)
        assertEquals(0, PhoneNavMapPolicy.userOffsetPx(0))
        assertEquals(0, PhoneNavMapPolicy.userOffsetPx(-10))
    }

    @Test
    fun `줌이 클수록 1픽셀이 나타내는 거리가 작다`() {
        val d16 = PhoneNavMapPolicy.metersPerPixel(16.0, 37.5)
        val d185 = PhoneNavMapPolicy.metersPerPixel(18.8, 37.5)
        assertTrue(d16 > d185 * 5)
        assertTrue("18.8 zoom mpp $d185", d185 in 0.2..0.4)
        // 위도가 높을수록 같은 줌에서 1px 거리가 짧다
        assertTrue(PhoneNavMapPolicy.metersPerPixel(17.0, 37.5) > PhoneNavMapPolicy.metersPerPixel(17.0, 40.0))
    }

    // ── 3. 경로선 분류·walkRanges ─────────────────────────────────────────

    private val wps = listOf(
        Waypoint(37.5660, 126.9770),
        Waypoint(37.5665, 126.9770),
        Waypoint(37.5670, 126.9770),
        Waypoint(37.5680, 126.9770),
        Waypoint(37.5690, 126.9770),
        Waypoint(37.5700, 126.9770),
        Waypoint(37.5705, 126.9770),
        Waypoint(37.5710, 126.9770)
    )

    @Test
    fun `대중교통 경로의 도보 구간을 walkRanges 로 만든다`() {
        val result = RouteResult(
            waypoints = wps,
            steps = listOf(
                step("도보", lat = 37.5660, transitType = "WALK"),
                step("72번 버스", lat = 37.5670, transitType = "BUS", transitLine = "72", boardStop = "시청앞"),
                step("도보", lat = 37.5700, transitType = "WALK"),
                step("목적지 도착", maneuver = "arrive", distance = 0.0, lat = 37.5710)
            ),
            totalDistance = 500.0,
            totalDuration = 300.0,
            mode = "transit"
        )
        assertEquals("0-1,5-6", PhoneNavMapPolicy.walkRangesOf(result))
        val mask = PhoneNavMapPolicy.walkingSegments(result)
        assertEquals(listOf(true, true, false, false, false, true, true), mask.toList())
    }

    @Test
    fun `도보 경로는 전체가 도보, 차량 경로는 도보 구간이 없다`() {
        val walk = RouteResult(wps, listOf(step("직진", lat = 37.5660)), 500.0, 300.0, "walking")
        assertEquals("0-6", PhoneNavMapPolicy.walkRangesOf(walk))
        assertTrue(PhoneNavMapPolicy.walkingSegments(walk).all { it })

        val drive = RouteResult(wps, listOf(step("직진", lat = 37.5660)), 500.0, 300.0, "driving")
        assertEquals("", PhoneNavMapPolicy.walkRangesOf(drive))
        assertFalse(PhoneNavMapPolicy.walkingSegments(drive).any { it })
    }

    // ── 4. 방향 화살표 ────────────────────────────────────────────────────

    @Test
    fun `실선 구간에 방향 화살표를 일정 간격으로 찍는다`() {
        // 위도 1도 ≈ 111.2km → 0.001도 ≈ 111m, 3구간 ≈ 333m
        val line = listOf(
            Waypoint(37.5000, 127.0),
            Waypoint(37.5010, 127.0),
            Waypoint(37.5020, 127.0),
            Waypoint(37.5030, 127.0)
        )
        val arrows = PhoneNavMapPolicy.arrowsAlong(line, intervalM = 55.0)
        assertTrue("arrows=${arrows.size}", arrows.size in 4..6)
        for (a in arrows) {
            assertTrue("북쪽 방위 ${a.bearingDeg}", abs(a.bearingDeg - 0.0) < 0.01 || abs(a.bearingDeg - 360.0) < 0.01)
            assertTrue(a.lat in 37.5000..37.5030)
            assertEquals(127.0, a.lng, 1e-9)
        }
        // 최대 개수 제한
        val capped = PhoneNavMapPolicy.arrowsAlong(line, intervalM = 1.0, maxArrows = 5)
        assertEquals(5, capped.size)
        // 점이 1개면 화살표 없음
        assertTrue(PhoneNavMapPolicy.arrowsAlong(listOf(Waypoint(37.5, 127.0))).isEmpty())
    }

    @Test
    fun `동쪽으로 가는 선의 화살표 방위는 90도이다`() {
        val line = listOf(Waypoint(37.5, 127.0), Waypoint(37.5, 127.01))
        val arrows = PhoneNavMapPolicy.arrowsAlong(line, intervalM = 50.0)
        assertTrue(arrows.isNotEmpty())
        for (a in arrows) assertEquals(90.0, a.bearingDeg, 0.5)
    }

    @Test
    fun `화살표 삼각형은 진행 방향 앞쪽에 꼭짓점이 있고 좌우 대칭이다`() {
        val arrow = PhoneNavMapPolicy.RouteArrow(37.5, 127.0, bearingDeg = 0.0) // 북쪽
        val tri = PhoneNavMapPolicy.arrowTriangle(arrow, lengthM = 10.0, halfWidthM = 4.0)
        assertEquals(3, tri.size)
        val tip = tri[0]
        val left = tri[1]
        val right = tri[2]
        assertTrue("꼭짓점이 중심보다 북쪽", tip.latitude > arrow.lat)
        assertTrue("밑변이 중심보다 남쪽", left.latitude < arrow.lat && right.latitude < arrow.lat)
        assertEquals(left.latitude, right.latitude, 1e-7)
        assertTrue("왼쪽이 서쪽", left.longitude < arrow.lng)
        assertTrue("오른쪽이 동쪽", right.longitude > arrow.lng)
        // 밑변 폭 ≈ 2 * halfWidth (8m) → 위도에 따른 경도 1도 거리로 환산
        val mPerLng = 111_320.0 * Math.cos(Math.toRadians(37.5))
        val widthM = (right.longitude - left.longitude) * mPerLng
        assertEquals(8.0, widthM, 0.3)
    }
}
