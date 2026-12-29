package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * v2.27 주행 시뮬레이션 — **GPS 오차·고속도로 → 일반도로 전환·방향전환 2단계 음성·화살표**를
 * 처음부터 끝까지 돌려 본다.
 *
 * 실제 폰·안경 없이 서비스가 쓰는 것과 같은 판단 로직을 쓴다:
 *  - [GpsMapMatcher]   : GPS 필터 + 경로선 스냅(오차 15~30m 흡수)
 *  - [GuidanceTurnTracker] : 회전 지점 유지
 *  - [HighwayClassifier]   : 고속도로 구분·음성 안내 거리·제한속도 보정
 *  - [StepVoiceTracker]    : 방향전환마다 두 번만
 *
 * 궤적: 경부고속도로 북쪽 2km(100km/h) → 판교IC 진출(우회전) → 낙생로 동쪽 1km(60km/h)
 *       → 인주대로 좌회전 → 북쪽 1km → 도착.
 * GPS 오차는 진행 방향 좌우로 15~30m 를 번갈아 넣는다(일반 내비 환경).
 */
class DrivingSimulationV227Test {

    private val lat0 = 37.5
    private val lng0 = 127.0
    private val mPerDegLat = 111_320.0
    private val mPerDegLng = 111_320.0 * cos(Math.toRadians(37.5))

    private fun wp(northM: Double, eastM: Double) =
        Waypoint(lat0 + northM / mPerDegLat, lng0 + eastM / mPerDegLng)

    private val route: List<Waypoint> = buildList {
        // 고속도로 북쪽 2km
        for (i in 0..20) add(wp(i * 100.0, 0.0))
        // 동쪽 1km
        for (i in 1..10) add(wp(2000.0, i * 100.0))
        // 북쪽 1km
        for (i in 1..10) add(wp(2000.0 + i * 100.0, 1000.0))
    }

    private val steps = listOf(
        NavigationStep(
            instruction = "출발 — 판교", maneuver = "depart",
            distance = 2000.0, duration = 72.0,
            locationLat = wp(0.0, 0.0).latitude, locationLng = wp(0.0, 0.0).longitude,
            roadName = "경부고속도로", roadClass = "highway"
        ),
        NavigationStep(
            instruction = "고속도로 출구 — 판교IC", maneuver = "ramp",
            distance = 1000.0, duration = 60.0,
            locationLat = wp(2000.0, 0.0).latitude, locationLng = wp(2000.0, 0.0).longitude,
            roadName = "낙생로", roadClass = "general"
        ),
        NavigationStep(
            instruction = "좌회전 — 만수사거리", maneuver = "left",
            distance = 1000.0, duration = 60.0,
            locationLat = wp(2000.0, 1000.0).latitude, locationLng = wp(2000.0, 1000.0).longitude,
            roadName = "인주대로", roadClass = "general"
        ),
        NavigationStep(
            instruction = "목적지 도착", maneuver = "arrive",
            distance = 0.0, duration = 0.0,
            locationLat = wp(3000.0, 1000.0).latitude, locationLng = wp(3000.0, 1000.0).longitude
        )
    )

    private data class Tick(
        val posM: Double,
        val index: Int,
        val roadClass: RoadClass,
        val turnIndex: Int?,
        val turnDist: Double,
        val voice: String?,
        val lat: Double,
        val lng: Double,
        val bearing: Double
    )

    /** 1초 간격 주행 — 실제 [NavigationManager] 와 같은 순서로 판단한다. */
    private fun drive(): List<Tick> {
        val matcher = GpsMapMatcher()
        matcher.setRoute(route)
        val turnTracker = GuidanceTurnTracker()
        val voice = StepVoiceTracker()
        val out = ArrayList<Tick>()
        var index = 0
        var pos = 0.0            // 출발점에서 진행 거리(m)
        var t = 1_000L
        var tick = 0
        while (pos <= 3000.0) {
            val (n, e) = positionAt(pos)
            // 스텝 전진: 다음 회전 150m 전
            if (index < steps.size - 1) {
                val next = steps[index + 1]
                val dNext = dist(n, e, next.locationLat, next.locationLng)
                if (dNext < 150.0) index++
            }
            // GPS 오차: 좌우 22m / 28m 번갈아
            val off = if (tick % 2 == 0) 22.0 else -28.0
            val (offN, offE) = offset(pos, off)
            val fix = matcher.onFix(
                GpsSample(offN, offE, 8f, 20f, 0f, true, t)
            )
            t += 1000
            tick++
            if (fix == null) {
                pos += 20.0
                continue
            }
            val roadClass = HighwayClassifier.roadClassAt(steps, index)
            // 회전 지점 선택 — 매칭 위치·경로 진행 거리로 잰다
            val sel = turnTracker.select(
                currentStepIndex = index,
                stepCount = steps.size,
                hasPoint = { i -> steps[i].locationLat != 0.0 },
                distanceAt = { i ->
                    val s = steps[i]
                    val straight = dist(fix.lat, fix.lng, s.locationLat, s.locationLng)
                    val tp = matcher.snapper.progressOf(s.locationLat, s.locationLng)
                    if (tp != null && fix.progressM >= 0 && tp - fix.progressM >= 0) tp - fix.progressM else straight
                }
            )
            var text: String? = null
            var turnDist = -1.0
            if (sel != null) {
                val s = steps[sel]
                val straight = dist(fix.lat, fix.lng, s.locationLat, s.locationLng)
                val tp = matcher.snapper.progressOf(s.locationLat, s.locationLng)
                val d = if (tp != null && fix.progressM >= 0 && tp - fix.progressM >= 0) tp - fix.progressM else straight
                turnDist = d
                text = voice.announce(
                    index = sel, instruction = s.instruction, maneuver = s.maneuver,
                    distM = d, roadClass = roadClass,
                    fork = StepVoiceRules.isHighwayFork(s.maneuver, s.instruction)
                )
            }
            out.add(
                Tick(
                    posM = pos, index = index, roadClass = roadClass,
                    turnIndex = sel, turnDist = turnDist,
                    voice = text,
                    lat = fix.lat, lng = fix.lng, bearing = fix.bearingDeg
                )
            )
            pos += 20.0
        }
        return out
    }

    /** 출발점에서 [pos] m 진행한 실제 좌표 */
    private fun positionAt(pos: Double): Pair<Double, Double> {
        val (lat, lng) = when {
            pos <= 2000.0 -> Pair(lat0 + pos / mPerDegLat, lng0)
            pos <= 3000.0 -> Pair(lat0 + 2000.0 / mPerDegLat, lng0 + (pos - 2000.0) / mPerDegLng)
            else -> Pair(lat0 + (2000.0 + (pos - 3000.0)) / mPerDegLat, lng0 + 1000.0 / mPerDegLng)
        }
        return Pair(lat, lng)
    }

    /** 진행 방향 **좌우(수직)** 로 [offM] 만큼 떨어진 GPS 좌표 — 실제 GPS 오차를 흉내낸다. */
    private fun offset(pos: Double, offM: Double): Pair<Double, Double> {
        val (lat, lng) = positionAt(pos)
        return when {
            pos <= 2000.0 -> Pair(lat, lng + offM / mPerDegLng)        // 북쪽 진행 → 좌우는 동/서
            pos <= 3000.0 -> Pair(lat + offM / mPerDegLat, lng)        // 동쪽 진행 → 좌우는 북/남
            else -> Pair(lat, lng + offM / mPerDegLng)
        }
    }

    private fun dist(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * mPerDegLat
        val dLng = (lng2 - lng1) * mPerDegLng
        return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
    }

    // ── 검증 ────────────────────────────────────────────────────────────

    @Test
    fun `주행 내내 매칭 위치 오차가 3m 미만이다`() {
        var maxErr = 0.0
        for (t in drive()) {
            // 교차로(1980~2030m, 2970~3040m)에서는 노이즈가 진행 방향으로 붙어 코너를 지나칠 수 있다 — 제외
            if (t.posM in 1970.0..2040.0 || t.posM in 2960.0..3040.0) continue
            val (n, e) = positionAt(t.posM)
            val err = dist(t.lat, t.lng, n, e)
            if (err > maxErr) maxErr = err
        }
        assertTrue("최대 오차 ${"%.2f".format(maxErr)}m", maxErr < 3.0)
    }

    @Test
    fun `고속도로 배지가 구간에 맞게 켜지고 꺼진다`() {
        val ticks = drive()
        assertTrue("고속도로 구간", ticks.filter { it.posM < 1800.0 }.all { it.roadClass == RoadClass.HIGHWAY })
        assertTrue("일반도로로 진출", ticks.filter { it.posM > 2200.0 }.all { it.roadClass == RoadClass.GENERAL })
        // 도로 구분이 바뀌는 지점은 한 번뿐(깜빡이지 않는다)
        val changes = ticks.zipWithNext().count { it.first.roadClass != it.second.roadClass }
        assertEquals("구간 전환 횟수", 1, changes)
    }

    @Test
    fun `방향전환마다 딱 두 번씩 음성 안내한다`() {
        val voices = drive().mapNotNull { it.voice }
        assertEquals("안내 문장 수: $voices", 4, voices.size)
        // 1) 고속도로 진출 — 1km 전 사전 안내 + 150m 시점 안내
        assertEquals("약 1킬로미터 앞 판교IC 방면 고속도로 출구입니다.", voices[0])
        assertEquals("잠시 후 판교IC 방면 고속도로 출구입니다.", voices[1])
        // 2) 일반도로 좌회전 — 300m 전 + 50m 시점
        assertEquals("약 300미터 앞 만수사거리 방면으로 좌회전입니다.", voices[2])
        assertEquals("잠시 후 만수사거리 방면으로 좌회전입니다.", voices[3])
    }

    @Test
    fun `직진 구간에서는 음성이 나오지 않는다`() {
        val ticks = drive()
        // 첫 음성은 진출 안내(1km 전)이고, 그 전까지는 조용하다
        assertTrue(ticks.takeWhile { it.voice == null }.isNotEmpty())
        assertEquals(4, ticks.mapNotNull { it.voice }.size)
    }

    @Test
    fun `정차 중 방위가 흘들리지 않는다`() {
        val matcher = GpsMapMatcher()
        matcher.setRoute(route)
        var t = 1_000L
        // 100m 지점까지 20m/s 로 주행
        for (i in 0..5) {
            matcher.onFix(GpsSample(lat0 + i * 20.0 / mPerDegLat, lng0, 8f, 20f, 0f, true, t))
            t += 1000
        }
        val moving = matcher.lastMatched!!.bearingDeg
        // 정차 — GPS 방위가 180° 를 가리켜도 화면 방위는 그대로
        repeat(10) {
            matcher.onFix(
                GpsSample(
                    lat0 + 100.0 / mPerDegLat, lng0 + 1.5 / mPerDegLng,
                    8f, 0.1f, 180f, true, t
                )
            )
            t += 1000
            val b = matcher.lastMatched!!.bearingDeg
            assertEquals("정차 중 방위", moving, b, 2.0)
        }
    }

    @Test
    fun `안내 지점이 지나면 다음 회전으로 넘어간다`() {
        val ticks = drive()
        val turnIndices = ticks.mapNotNull { it.turnIndex }.distinct()
        assertTrue("회전 지점 2곳 이상: $turnIndices", turnIndices.size >= 2)
        assertNotNull(ticks.last())
    }
}
