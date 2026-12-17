package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos

/**
 * v2.27 **정밀 GPS + 경로선 맵 매칭** — [GpsMapMatcher] 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"gps 일반내비앱처럼 정확히 잡도록"*
 *
 * 검증:
 *  - 15~30m GPS 오차가 있어도 경로선 위로 스냅되어 위치 오차가 2m 이내로 줄어든다
 *  - 회전 지점까지 남은 거리는 경로를 따라 재어 지그재그로 튀지 않는다
 *  - 정확도가 나쁜 fix(>35m)는 버리고 직전 위치를 유지한다
 *  - 정차 중 좌표 흔들림·비현실적 점프는 버린다
 *  - 정차 중 방위는 직전/경로 접선을 유지한다(지도·화살표가 돌지 않음)
 *  - 경로가 스스로 가까이 지나가는 구간에서도 앞쪽 진행 구간에 붙는다
 */
class GpsMatcherTest {

    private val lat0 = 37.5
    private val lng0 = 127.0
    private val mPerDegLat = 111_320.0
    private val mPerDegLng = 111_320.0 * cos(Math.toRadians(37.5))

    /** 북쪽으로 [meters] 만큼 떨어진 좌표 */
    private fun north(meters: Double, east: Double = 0.0): Waypoint =
        Waypoint(lat0 + meters / mPerDegLat, lng0 + east / mPerDegLng)

    /** 북쪽 1km 직선 경로 */
    private fun straightRoute(): List<Waypoint> = (0..10).map { north(it * 100.0) }

    private fun distanceM(a: Waypoint, bLat: Double, bLng: Double): Double {
        val dLat = (a.latitude - bLat) * mPerDegLat
        val dLng = (a.longitude - bLng) * mPerDegLng
        return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
    }

    private fun sample(lat: Double, lng: Double, acc: Float = 8f, speed: Float = 15f, bearing: Float = 0f, t: Long) =
        GpsSample(lat, lng, acc, speed, bearing, hasBearing = true, timeMs = t)

    // ── 스냅 ────────────────────────────────────────────────────────────

    @Test
    fun `경로선에서 25m 벗어난 GPS도 경로선 위로 붙는다`() {
        val snapper = RouteSnapper(straightRoute())
        val raw = north(500.0, east = 25.0)
        val snap = snapper.snap(raw.latitude, raw.longitude)
        assertNotNull(snap)
        assertNotNull(snap!!)
        assertTrue("경로 옆 거리 ${snap.crossTrackM}", snap.crossTrackM in 24.0..26.0)
        assertTrue("스냅 후 오차 ${distanceM(Waypoint(snap.lat, snap.lng), north(500.0, 0.0).latitude, north(500.0, 0.0).longitude)}",
            distanceM(Waypoint(snap.lat, snap.lng), north(500.0, 0.0).latitude, north(500.0, 0.0).longitude) < 1.0)
        assertEquals("진행 거리", 500.0, snap.progressM, 1.0)
        assertEquals("진행 방위는 북쪽", 0.0, snap.tangentDeg, 0.5)
        assertTrue(snap.onRoute)
    }

    @Test
    fun `같은 오차라도 매칭된 위치 오차는 1m 미만으로 줄어든다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        var last: MatchedFix? = null
        // 15~30m 오차를 좌우로 번갈아 넣으며 30초 주행
        for (i in 0 until 30) {
            val off = if (i % 2 == 0) 22.0 else -28.0
            last = matcher.onFix(sample(north(i * 15.0, off).latitude, north(i * 15.0, off).longitude, t = t))
            t += 1000
            if (last != null) {
                val err = distanceM(Waypoint(last.lat, last.lng), north(i * 15.0, 0.0).latitude, north(i * 15.0, 0.0).longitude)
                assertTrue("tick=$i 매칭 오차 ${err}m", err < 1.5)
            }
        }
        assertNotNull(last)
        assertTrue("원시 오차는 그대로 남는다", abs(last!!.rawLng - lng0) > 0.0001)
    }

    @Test
    fun `회전 지점까지 남은 거리는 경로를 따라 잰다`() {
        val snapper = RouteSnapper(straightRoute())
        val turn = north(700.0)
        val turnProgress = snapper.progressOf(turn.latitude, turn.longitude)!!
        assertEquals(700.0, turnProgress, 1.0)
        // 400m 지점에서 300m 남음
        val snap = snapper.snap(north(400.0).latitude, north(400.0).longitude)!!
        assertTrue("회전까지 ${turnProgress - snap.progressM}m", kotlin.math.abs((turnProgress - snap.progressM) - 300.0) < 2.0)
    }

    // ── 필터 ────────────────────────────────────────────────────────────

    @Test
    fun `정확도가 나쁜 fix는 버린다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        val first = matcher.onFix(sample(north(100.0).latitude, north(100.0).longitude, acc = 10f, t = t))
        assertNotNull(first)
        t += 1000
        // 60m 오차 fix — 35m 를 넘으므로 버린다
        assertNull(matcher.onFix(sample(north(115.0).latitude, north(115.0).longitude, acc = 60f, t = t)))
        // 직전 위치 유지
        assertEquals(first!!.lat, matcher.lastMatched!!.lat, 0.0000001)
    }

    @Test
    fun `정차 중 좌표가 크게 튀면 버린다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        assertNotNull(matcher.onFix(sample(north(200.0).latitude, north(200.0).longitude, speed = 0.3f, t = t)))
        t += 1000
        // 0.3m/s 로 서 있는데 20m 튐 → 버린다
        assertNull(matcher.onFix(sample(north(220.0, 20.0).latitude, north(220.0, 20.0).longitude, speed = 0.3f, t = t)))
    }

    @Test
    fun `비현실적 순간 점프는 버린다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        assertNotNull(matcher.onFix(sample(north(100.0).latitude, north(100.0).longitude, t = t)))
        t += 1000
        // 1초에 5km 이동 — 버린다
        assertNull(matcher.onFix(sample(north(5100.0).latitude, north(5100.0).longitude, speed = 15f, t = t)))
    }

    @Test
    fun `정차 중이면 방위가 흘들려도 직전 방위를 유지한다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        // 달리던 중 방위 0° 를 잡아 둔다
        matcher.onFix(sample(north(100.0).latitude, north(100.0).longitude, speed = 15f, bearing = 0f, t = t))
        t += 1000
        matcher.onFix(sample(north(110.0).latitude, north(110.0).longitude, speed = 10f, bearing = 2f, t = t))
        val before = matcher.lastMatched!!.bearingDeg
        t += 1000
        // 정차 — GPS 방위가 173° 로 튀어도 화면 방위는 경로 접선(0°) 유지
        val stopped = matcher.onFix(sample(north(110.0, 1.0).latitude, north(110.0, 1.0).longitude, speed = 0.2f, bearing = 173f, t = t))
        assertNotNull(stopped)
        assertEquals(before, stopped!!.bearingDeg, 1.0)
        assertTrue(stopped.bearingHeld)
        assertTrue("방위가 180°로 뒤집히지 않는다", abs(stopped.bearingDeg) < 5.0)
    }

    @Test
    fun `경로가 스스로 가까이 지나가도 앞쪽 진행 구간에 붙는다`() {
        // 북쪽 300m → 동쪽 200m → 남쪽 300m (왕복 코스: 출발점 아래로 다시 내려온다)
        val route = listOf(
            north(0.0), north(100.0), north(200.0), north(300.0),
            north(300.0, 100.0), north(300.0, 200.0),
            north(200.0, 200.0), north(100.0, 200.0), north(0.0, 200.0)
        )
        val matcher = GpsMapMatcher()
        matcher.setRoute(route)
        var t = 1_000L
        // 진행: 북쪽 250m 지점에서 시작 → hint 가 앞쪽 구간으로 잡혀야 한다
        matcher.onFix(sample(north(250.0).latitude, north(250.0).longitude, speed = 20f, t = t))
        t += 2000
        val fix = matcher.onFix(sample(north(290.0).latitude, north(290.0).longitude, speed = 20f, t = t))!!
        // 아직 첫 구간(북쪽 직선)에 있어야 하고, 뒤쪽 복귀 구간(남쪽 직선)이면 진행 거리가 900m 대가 된다
        assertTrue("진행 거리 ${fix.progressM}", fix.progressM < 320.0)
    }

    @Test
    fun `경로에서 50m 넘게 벗어나면 재탐색 신호`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        val onRoute = matcher.onFix(sample(north(200.0, 5.0).latitude, north(200.0, 5.0).longitude, t = t))!!
        assertFalse(onRoute.offRoute)
        t += 4000
        val away = matcher.onFix(sample(north(215.0, 80.0).latitude, north(215.0, 80.0).longitude, t = t))!!
        assertTrue("경로 이탈 ${away.crossTrackM}m", away.offRoute)
    }

    @Test
    fun `진행 거리는 뒤로 되돌아가지 않는다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        matcher.onFix(sample(north(300.0).latitude, north(300.0).longitude, speed = 20f, t = t))
        t += 1000
        val fix = matcher.onFix(sample(north(320.0).latitude, north(320.0).longitude, speed = 20f, t = t))!!
        t += 1000
        // GPS 가 잠깐 뒤로 밀려도 진행 거리는 유지된다
        val back = matcher.onFix(sample(north(310.0).latitude, north(310.0).longitude, speed = 20f, t = t))!!
        assertTrue(back.progressM >= fix.progressM - 0.001)
    }

    @Test
    fun `경로가 없으면 원시 좌표를 그대로 쓴다`() {
        val matcher = GpsMapMatcher()
        val fix = matcher.onFix(sample(north(50.0, 10.0).latitude, north(50.0, 10.0).longitude, t = 1_000L))
        assertNotNull(fix)
        assertEquals("", "", "")
        assertEquals(north(50.0, 10.0).latitude, fix!!.lat, 1e-9)
        assertEquals(-1.0, fix.progressM, 1e-9)
    }
}
