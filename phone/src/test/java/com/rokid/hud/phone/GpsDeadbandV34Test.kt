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
 * v3.4 **실내·정지 GPS 데드밴드 · 출발 직후 임박 회전 음성 차단 · 도보 GPS 정밀화** 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"지금 사무실에서 테스트차 가동했는데, 제자리에 있는데 벌써 좌회전하라구해?
 * ... 도보시에도 이용하니, gps 최대한 정확히 위치하는법도 찾아보구"*
 *
 * 검증:
 *  - 실내(정확도 20m 이상)에서 제자리 흔들림은 데드밴드 안에서 무시된다(위치·진행 거리 그대로)
 *  - 출발 직후 정지 상태에서는 스텝이 넘어가지 않고 임박 회전(`좌회전입니다.`) 음성이 나가지 않는다
 *  - 실제로 이동을 시작하면 그때 한 번 읽는다
 *  - 도보 저속에서 실내 정확도 큰 점프는 버린다
 *  - 회전 방위는 저속에서 천천히 바뀐다
 */
class GpsDeadbandV34Test {

    private val lat0 = 37.5
    private val lng0 = 127.0
    private val mPerDegLat = 111_320.0
    private val mPerDegLng = 111_320.0 * cos(Math.toRadians(37.5))

    private fun north(meters: Double, east: Double = 0.0): Waypoint =
        Waypoint(lat0 + meters / mPerDegLat, lng0 + east / mPerDegLng)

    private fun straightRoute(): List<Waypoint> = (0..20).map { north(it * 50.0) }

    private fun distM(a: Waypoint, lat: Double, lng: Double): Double {
        val dLat = (a.latitude - lat) * mPerDegLat
        val dLng = (a.longitude - lng) * mPerDegLng
        return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
    }

    // ── 데드밴드 ──────────────────────────────────────────────────────────

    @Test
    fun `정지 중 실내 흔들림은 데드밴드 안에서 무시된다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        val start = north(200.0)
        val first = matcher.onFix(GpsSample(start.latitude, start.longitude, accuracyM = 25f, speedMps = 0.2f, timeMs = t))
        assertNotNull(first)
        assertTrue("첫 fix 는 데드밴드가 아니다", !first!!.deadbandHeld)
        t += 1000
        // 사무실·실내: 속도 0.2m/s, 정확도 25m, 제자리에서 ±4m 안팎으로 흔들린다
        for (i in 0 until 25) {
            val east = if (i % 2 == 0) 4.0 else -4.0
            val n = 200.0 + ((i % 3) - 1) * 2.0
            val p = north(n, east)
            val fix = matcher.onFix(GpsSample(p.latitude, p.longitude, accuracyM = 25f, speedMps = 0.2f, timeMs = t))
            assertNotNull("tick=$i 흔들림은 버리지 않고 데드밴드로 잡는다", fix)
            assertTrue("tick=$i 데드밴드 유지", fix!!.deadbandHeld)
            assertEquals("tick=$i 위치 고정", first.lat, fix.lat, 1e-9)
            assertEquals("tick=$i 위치 고정", first.lng, fix.lng, 1e-9)
            assertEquals("tick=$i 진행 거리 고정", first.progressM, fix.progressM, 1e-9)
            assertFalse("tick=$i 경로 이탈 아님", fix.offRoute)
            t += 1000
        }
        // 그보다 큰 실내 점프(정확도 25m 에서 20m)는 GpsFixFilter 가 먼저 버린다 → 직전 위치 유지
        val jump = north(200.0, 20.0)
        assertNull(
            "큰 실내 점프는 버린다",
            matcher.onFix(GpsSample(jump.latitude, jump.longitude, accuracyM = 25f, speedMps = 0.2f, timeMs = t))
        )
        assertEquals("버린 뒤에도 직전 위치", first.lat, matcher.lastMatched!!.lat, 1e-9)
    }

    @Test
    fun `실제 이동을 시작하면 데드밴드가 풀리고 위치가 따라간다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        assertNotNull(matcher.onFix(GpsSample(north(100.0).latitude, north(100.0).longitude, 10f, 0.2f, timeMs = t)))
        t += 1000
        val held = matcher.onFix(GpsSample(north(102.0, 3.0).latitude, north(102.0, 3.0).longitude, 10f, 0.2f, timeMs = t))!!
        assertTrue(held.deadbandHeld)
        t += 1000
        // 차량 출발 — 1초에 10m 이동
        val moved = matcher.onFix(GpsSample(north(112.0).latitude, north(112.0).longitude, 8f, 10f, timeMs = t))!!
        assertFalse("이동 중에는 데드밴드를 적용하지 않는다", moved.deadbandHeld)
        assertTrue("위치가 따라간다", moved.progressM > 110.0)
        assertEquals("속도", 10f, moved.speedMps, 0.01f)
    }

    @Test
    fun `도보 저속에서 실내 정확도 큰 점프는 버린다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(straightRoute())
        var t = 1_000L
        // 걷는 중(1.2m/s), 정확도 10m — 정상 fix
        assertNotNull(matcher.onFix(GpsSample(north(100.0).latitude, north(100.0).longitude, 10f, 1.2f, timeMs = t)))
        t += 1000
        // 1초 뒤 정확도 25m 인데 22m 를 건너뛴다 → 실내 튐으로 버림
        assertNull(matcher.onFix(GpsSample(north(122.0).latitude, north(122.0).longitude, 25f, 1.2f, timeMs = t)))
        t += 1000
        // 다음 1초에 1.2m 만큼은 정상으로 받는다
        val ok = matcher.onFix(GpsSample(north(101.2).latitude, north(101.2).longitude, 12f, 1.2f, timeMs = t))
        assertNotNull(ok)
    }

    @Test
    fun `도보 저속에서는 방위가 천천히 바뀐다`() {
        val matcher = GpsMapMatcher()
        // 경로 없이 GPS 방위만 — 1초에 8m씩 북쪽으로 이동(도보 1.2m/s 가 아닌 8m/s 로 속도만 저속으로 지정)
        var t = 1_000L
        val first = matcher.onFix(GpsSample(north(0.0).latitude, north(0.0).longitude, 8f, 1.4f, bearingDeg = 0f, hasBearing = true, timeMs = t))!!
        t += 1000
        val second = matcher.onFix(GpsSample(north(1.4).latitude, north(1.4).longitude, 8f, 1.4f, bearingDeg = 90f, hasBearing = true, timeMs = t))!!
        // 저속 평활 계수 0.2 → 90° 가 아니라 18° 만 움직인다
        val delta = abs(angleDeltaDeg(first.bearingDeg, second.bearingDeg))
        assertTrue("저속에서 방위 변화 ${delta}°", delta in 5.0..30.0)
    }

    // ── 이동 게이트 ───────────────────────────────────────────────────────

    @Test
    fun `이동 게이트는 속도와 거리가 모두 충분할 때만 열린다`() {
        val gate = GpsMovementGate()
        val base = north(0.0)
        assertFalse("첫 fix — 기준점만 잡는다", gate.onFix(base.latitude, base.longitude, 0.2f))
        assertFalse("정지 중 흔들림", gate.onFix(north(2.0, 3.0).latitude, north(2.0, 3.0).longitude, 0.3f))
        // v3.6: 속도가 없어도 누적 25m 이상 움직였으면 이동으로 본다(기존 12m → 25m 강화)
        val short = north(15.0)
        assertFalse("거리 15m 는 아직", gate.onFix(short.latitude, short.longitude, -1f))
        val far = north(26.0)
        assertTrue("누적 26m · 속도 모름", gate.onFix(far.latitude, far.longitude, -1f))
        assertTrue("한 번 열리면 유지", gate.onFix(base.latitude, base.longitude, 0f))
    }

    @Test
    fun `이동 게이트는 느린 속도로 조금 움직인 것은 열지 않는다`() {
        val gate = GpsMovementGate()
        gate.onFix(north(0.0).latitude, north(0.0).longitude, 0f)
        val near = north(10.0)
        assertFalse("25m 미만", gate.onFix(near.latitude, near.longitude, 5f))
        val far = north(20.0)
        assertFalse("속도 0.5m/s 는 정지로 본다", gate.onFix(far.latitude, far.longitude, 0.5f))
        val walk = north(20.0)
        assertFalse("v3.6: 1.3m/s 는 기준(1.5m/s) 미만", gate.onFix(walk.latitude, walk.longitude, 1.3f))
        val drive = north(30.0)
        assertTrue("누적 30m · 1.6m/s", gate.onFix(drive.latitude, drive.longitude, 1.6f))
    }

    // ── 임박 회전 음성 차단 ───────────────────────────────────────────────

    private val steps = listOf(
        NavigationStep("출발 — 사무실", "depart", 0.0, 0.0, north(0.0).latitude, north(0.0).longitude),
        NavigationStep("좌회전 — 하나은행", "left", 40.0, 5.0, north(40.0).latitude, north(40.0).longitude),
        NavigationStep("목적지 도착", "arrive", 0.0, 0.0, north(1000.0).latitude, north(1000.0).longitude)
    )

    /** 실제 [NavigationManager.onLocationUpdate] 와 같은 순서 — 매칭 → 이동 게이트 → 스텝 전진(게이트) → 회전 선택 → 음성. */
    private inner class Sim {
        val matcher = GpsMapMatcher()
        val gate = GpsMovementGate()
        val turnTracker = GuidanceTurnTracker()
        val voice = StepVoiceTracker()
        val heard = ArrayList<String>()
        var index = 0
        var t = 1_000L

        fun tick(lat: Double, lng: Double, speed: Float, acc: Float) {
            val fix = matcher.onFix(GpsSample(lat, lng, acc, speed, 0f, false, t)) ?: return
            t += 1000
            val moving = gate.onFix(fix.lat, fix.lng, fix.speedMps)
            if (index < steps.size - 1 && moving) {
                val next = steps[index + 1]
                if (dist(next.locationLat, next.locationLng, fix.lat, fix.lng) < 150.0) index++
            }
            val sel = turnTracker.select(
                currentStepIndex = index,
                stepCount = steps.size,
                hasPoint = { true },
                distanceAt = { i ->
                    val s = steps[i]
                    val tp = matcher.snapper.progressOf(s.locationLat, s.locationLng)
                    if (tp != null && fix.progressM >= 0.0 && tp - fix.progressM >= 0.0) tp - fix.progressM
                    else dist(s.locationLat, s.locationLng, fix.lat, fix.lng)
                }
            ) ?: return
            val s = steps[sel]
            val tp = matcher.snapper.progressOf(s.locationLat, s.locationLng)
            val d = if (tp != null && fix.progressM >= 0.0 && tp - fix.progressM >= 0.0) tp - fix.progressM
            else dist(s.locationLat, s.locationLng, fix.lat, fix.lng)
            voice.announce(
                index = sel,
                instruction = s.instruction,
                maneuver = s.maneuver,
                distM = d,
                roadClass = RoadClass.GENERAL,
                atTurnAllowed = moving
            )?.let { heard.add(it) }
        }

        private fun dist(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val dLat = (lat2 - lat1) * 111_320.0
            val dLng = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians(lat1))
            return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
        }
    }

    @Test
    fun `사무실에서 내비를 켜면 제자리에서는 좌회전 음성이 나가지 않는다`() {
        val sim = Sim()
        sim.matcher.setRoute(straightRoute())
        val start = north(0.0)
        // 첫 fix(실내 정확도 25m) — 경로 출발점 근처
        sim.tick(start.latitude, start.longitude, 0.2f, 25f)
        // 25초 동안 제자리 흔들림
        for (i in 0 until 25) {
            val p = north(((i % 3) - 1) * 2.0, if (i % 2 == 0) 4.0 else -4.0)
            sim.tick(p.latitude, p.longitude, 0.2f, 25f)
        }
        assertTrue("출발 직후 정지 중에는 아무 음성도 없다: ${sim.heard}", sim.heard.isEmpty())
        assertEquals("스텝이 넘어가지 않는다", 0, sim.index)
    }

    @Test
    fun `실제로 이동을 시작하면 임박 회전을 한 번만 읽는다`() {
        val sim = Sim()
        sim.matcher.setRoute(straightRoute())
        sim.tick(north(0.0).latitude, north(0.0).longitude, 0.2f, 25f)
        for (i in 0 until 5) {
            val p = north(((i % 3) - 1) * 2.0, 4.0)
            sim.tick(p.latitude, p.longitude, 0.2f, 25f)
        }
        assertTrue(sim.heard.isEmpty())
        // 이제 차를 출발한다 — 1초에 10m 씩 북쪽으로
        var pos = 0.0
        repeat(8) {
            pos += 10.0
            sim.tick(north(pos).latitude, north(pos).longitude, 10f, 8f)
        }
        assertEquals("음성: ${sim.heard}", listOf("잠시 후 하나은행 방면으로 좌회전입니다."), sim.heard)
    }

    @Test
    fun `스텝 음성기는 정지 상태에서 임박 회전을 보류하고 이동을 시작하면 읽는다`() {
        val voice = StepVoiceTracker()
        // 출발 직후 정지(이동 전): 좌회전이 30m 앞이어도 읽지 않는다
        assertNull(voice.announce(1, "좌회전 — 하나은행", "left", 30.0, atTurnAllowed = false))
        assertTrue("발화 이력이 비어 있다", voice.spokenKeys().isEmpty())
        // 사전 안내(300m)는 이동 전에도 읽어도 된다
        assertEquals("약 300미터 앞 하나은행 방면으로 좌회전입니다.", voice.announce(1, "좌회전 — 하나은행", "left", 290.0))
        // 이동 시작 → 이제 임박 회전을 한 번 읽는다
        assertEquals("잠시 후 하나은행 방면으로 좌회전입니다.", voice.announce(1, "좌회전 — 하나은행", "left", 30.0, atTurnAllowed = true))
        assertNull("같은 회전은 두 번 읽지 않는다", voice.announce(1, "좌회전 — 하나은행", "left", 20.0))
    }

    @Test
    fun `도보 음성도 제자리에서는 보류하고 걷기 시작하면 읽는다`() {
        val walk = WalkVoiceAnnouncer()
        assertNull(walk.announce(0, "right", 15.0, moving = false))
        assertTrue("발화 이력 없음", walk.spokenKeys().isEmpty())
        assertEquals("지금 우회전하세요", walk.announce(0, "right", 15.0, moving = true))
        // 같은 이동을 다시 요청해도 한 번만
        assertNull(walk.announce(0, "right", 14.0, moving = true))
    }
}
