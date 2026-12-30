package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v3.7 **대중교통 자동 승차 인식** 정책 테스트.
 *
 * 사용자 요청(2026-12-18): *"대중교통선택시 위치값이 버스정류장이나 지하철역이구 이동방법을 버스,지하철
 * 선택시 실시간 버스,지하철 비교 GPS 값 같으면 그리고 도보속도보다 과하게 빠르면 버스등속도시
 * 대중교통 승차한것으로 인식"*
 *
 * 검증:
 *  - 도보 속도는 절대 승차로 보지 않는다
 *  - 1회 GPS 튐(연속 2회 미만)은 무시한다
 *  - 실시간 도착 임박 + 도보 초과 속도(연속 2회) → 승차 확인
 *  - 정류장/역에서 노선 방향 50m 이탈 + 차량 속도 → 실시간 없이도 승차 확인
 *  - 승차 기회(키)당 확인은 한 번만(중복 발화 방지)
 *  - 확인 TTS 문장, 실시간 임박·차량 일치 판정, 방향 계산, TTS 큐 정책
 */
class TransitAutoBoardingPolicyTest {

    private val k = "ride:1:72:시청앞"

    private fun sample(
        speed: Double = 1.4,
        accuracy: Float = 5f,
        progress: Double = 0.0,
        imminent: Boolean = false,
        vehicleMatches: Boolean = false,
        atBoarding: Boolean = true
    ) = AutoBoardingSample(
        atBoardingPoint = atBoarding,
        speedMps = speed,
        accuracyM = accuracy,
        routeProgressM = progress,
        realtimeImminent = imminent,
        realtimeVehicleMatches = vehicleMatches
    )

    // ── 1. 승차 판정 ─────────────────────────────────────────────────────

    @Test
    fun `도보 속도는 실시간이 임박해도 승차로 보지 않는다`() {
        val p = TransitAutoBoardingPolicy()
        repeat(5) { i ->
            assertFalse("도보 ${i + 1}회", p.onFix(k, sample(speed = 1.4, imminent = true)))
        }
        assertFalse(p.confirmed)
        // 3.3 m/s 문턱 바로 아래(3.2)도 도보 수준으로 본다
        assertFalse(p.onFix(k, sample(speed = 3.2, imminent = true)))
        assertFalse(p.onFix(k, sample(speed = 3.2, imminent = true)))
        assertFalse(p.confirmed)
    }

    @Test
    fun `1회 GPS 튐은 연속 2회가 아니면 무시한다`() {
        val p = TransitAutoBoardingPolicy()
        // 첫 fix 만 15 m/s 로 튐 → 아직 확인하지 않는다
        assertFalse(p.onFix(k, sample(speed = 15.0, imminent = true)))
        // 다음 fix 가 도보 속도면 연속 카운트가 끊긴다
        assertFalse(p.onFix(k, sample(speed = 1.4, imminent = true)))
        assertEquals(0, p.consecutiveFastFixes)
        assertFalse(p.confirmed)
        // 다시 1회만 튀어도 확인하지 않는다
        assertFalse(p.onFix(k, sample(speed = 20.0, imminent = true)))
        assertFalse(p.confirmed)
    }

    @Test
    fun `실시간 도착이 임박하고 도보 초과 속도가 연속 2회면 승차로 확인한다`() {
        val p = TransitAutoBoardingPolicy()
        assertFalse(p.onFix(k, sample(speed = 4.0, imminent = true)))
        assertTrue(p.onFix(k, sample(speed = 4.0, imminent = true)))
        assertTrue(p.confirmed)
    }

    @Test
    fun `실시간 임박 없이도 정류장을 노선 방향으로 50미터 벗어나 차량 속도면 승차로 확인한다`() {
        val p = TransitAutoBoardingPolicy()
        // 49m 는 아직 아니다
        assertFalse(p.onFix(k, sample(speed = 8.0, progress = 49.0)))
        assertFalse(p.onFix(k, sample(speed = 8.0, progress = 49.0)))
        assertFalse(p.onFix(k, sample(speed = 8.0, progress = 49.5)))
        assertFalse(p.confirmed)
        // 50m 이상 이탈 + 차량 속도
        assertTrue(p.onFix(k, sample(speed = 8.0, progress = 50.0)))
        assertTrue(p.confirmed)
    }

    @Test
    fun `노선 반대 방향이나 실시간만으로는 승차로 보지 않는다`() {
        val p = TransitAutoBoardingPolicy()
        // 노선 반대쪽(음수 진행)으로 60m 벗어나도 승차가 아니다
        assertFalse(p.onFix(k, sample(speed = 8.0, progress = -60.0)))
        assertFalse(p.onFix(k, sample(speed = 8.0, progress = -60.0)))
        assertFalse(p.confirmed)
        // 차량 속도 없이 실시간 임박·차량 일치만으로는 승차가 아니다(정차 중)
        val stopped = TransitAutoBoardingPolicy()
        repeat(3) { assertFalse(stopped.onFix(k, sample(speed = 0.0, imminent = true, vehicleMatches = true))) }
        assertFalse(stopped.confirmed)
    }

    @Test
    fun `정확도가 나쁜 fix 는 속도 판정에 쓰지 않는다`() {
        val p = TransitAutoBoardingPolicy()
        repeat(3) {
            assertFalse(p.onFix(k, sample(speed = 12.0, accuracy = 120f, imminent = true)))
        }
        assertEquals(0, p.consecutiveFastFixes)
        assertFalse(p.confirmed)
    }

    @Test
    fun `승차 정류장 부근이 아니면 판정하지 않는다`() {
        val p = TransitAutoBoardingPolicy()
        repeat(3) {
            assertFalse(p.onFix(k, sample(speed = 12.0, progress = 100.0, imminent = true, atBoarding = false)))
        }
        assertFalse(p.confirmed)
    }

    @Test
    fun `승차 확인은 승차 기회당 한 번만 나가고 다음 승차 기회는 다시 확인한다`() {
        val p = TransitAutoBoardingPolicy()
        assertFalse(p.onFix(k, sample(speed = 5.0, imminent = true)))
        assertTrue("첫 확인", p.onFix(k, sample(speed = 5.0, imminent = true)))
        assertFalse("같은 기회 두 번째 확인 없음", p.onFix(k, sample(speed = 5.0, imminent = true)))
        assertFalse(p.onFix(k, sample(speed = 5.0, imminent = true)))
        // 환승 등 다음 승차 기회(새 키)는 다시 확인할 수 있다
        val k2 = "ride:3:1호선:부평"
        assertFalse(p.onFix(k2, sample(speed = 5.0, imminent = true)))
        assertTrue("다음 승차 기회", p.onFix(k2, sample(speed = 5.0, imminent = true)))
        // reset 후 같은 키도 다시 확인한다
        p.reset()
        assertFalse(p.onFix(k, sample(speed = 5.0, imminent = true)))
        assertTrue(p.onFix(k, sample(speed = 5.0, imminent = true)))
    }

    @Test
    fun `대기 지점을 벗어나면 연속 카운트가 초기화된다`() {
        val p = TransitAutoBoardingPolicy()
        assertFalse(p.onFix(k, sample(speed = 6.0, imminent = true)))
        assertEquals(1, p.consecutiveFastFixes)
        assertFalse(p.onFix(k, sample(speed = 6.0, imminent = true, atBoarding = false)))
        assertEquals(0, p.consecutiveFastFixes)
        assertFalse(p.onFix(k, sample(speed = 6.0, imminent = true)))
        assertFalse(p.confirmed)
        // 대기 지점에서 다시 연속 2회가 되어야 확인한다
        assertTrue(p.onFix(k, sample(speed = 6.0, imminent = true)))
    }

    // ── 2. 문장·실시간·방향 규칙 ─────────────────────────────────────────

    private fun rideStep(type: String, line: String) = NavigationStep(
        "승차", "depart", 0.0, 0.0, 37.456, 126.705,
        transitType = type, transitLine = line, boardStop = "시청앞", alightStop = "구월사거리"
    )

    @Test
    fun `승차 확인 문장 - 버스는 몇번 버스, 지하철은 몇호선 열차로 읽는다`() {
        assertEquals(
            "72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.",
            TransitAutoBoardingRules.confirmedText(rideStep("BUS", "72"))
        )
        assertEquals(
            "1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.",
            TransitAutoBoardingRules.confirmedText(rideStep("SUBWAY", "1호선"))
        )
        assertEquals(
            "1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.",
            TransitAutoBoardingRules.confirmedText(rideStep("SUBWAY", "수도권 1호선"))
        )
        // 확인 문장은 자동 승차 음성으로 분류되고 TTS 큐는 항상 ADD(앞 안내 유지)
        val text = TransitAutoBoardingRules.confirmedText(rideStep("BUS", "72"))
        assertTrue(GuidanceAudioPolicy.isAutoBoardingVoice(text))
        assertFalse(GuidanceAudioPolicy.isTransitArrivalVoice(text))
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.autoBoardingQueue())
    }

    @Test
    fun `가상 대중교통 테스트의 대기 후 속도 상승과 도착 임박은 정책상 승차 확인된다`() {
        val demo = NavigationDemoPlayer(TravelMode.TRANSIT)
        for (key in listOf("bus_board", "subway_board")) {
            val seg = demo.segments.first { it.key == key }
            // 도보 초과 속도(11.9km/h) 이상으로 가속하고 실시간 도착은 임박(`잠시 후`) 상태
            assertTrue("${key} 속도 ${seg.speedEndKmh}", seg.speedEndKmh >= TransitAutoBoardingPolicy.FAST_SPEED_MPS.toFloat() * 3.6f - 0.01f)
            // v0.91 (#5): 승차 구간(bus_board·subway_board)에서는 실시간 도착 글을 즉시 숨긴다
            assertEquals("${key} 승차 시 도착 글 숨김", "", seg.transitArrivalText)
            val policy = TransitAutoBoardingPolicy()
            val first = AutoBoardingSample(
                atBoardingPoint = true,
                speedMps = seg.speedStartKmh / 3.6,
                accuracyM = 5f,
                routeProgressM = 0.0,
                realtimeImminent = true
            )
            assertFalse("${key} 정지 상태", policy.onFix(key, first))
            val fast = first.copy(speedMps = seg.speedEndKmh / 3.6)
            // 연속 2회 도보 초과 속도 fix 가 들어와야 확인된다(1회째는 아직)
            assertFalse("${key} 가속 1회째", policy.onFix(key, fast))
            assertTrue("${key} 가속 후 승차 확인", policy.onFix(key, fast))
            assertTrue("${key} 확인 음성", seg.voice!!.contains(TransitAutoBoardingRules.CONFIRM_MARK))
        }
    }

    @Test
    fun `실시간 도착 임박 - 90초 이하 또는 전 정류장이고 2분이 지나면 무시한다`() {
        val bus = TransitArrivalInfo(kind = "bus", line = "72", etaSec = 90, stopsLeft = 3)
        assertTrue(TransitAutoBoardingRules.isRealtimeImminent(bus, ageMs = 1_000L))
        assertFalse(TransitAutoBoardingRules.isRealtimeImminent(bus.copy(etaSec = 91, stopsLeft = 3), ageMs = 1_000L))
        // 남은 정거장 1(전 정류장)·0(곧 도착)은 시간이 더 남아도 임박
        assertTrue(TransitAutoBoardingRules.isRealtimeImminent(bus.copy(etaSec = 300, stopsLeft = 1), ageMs = 1_000L))
        assertTrue(TransitAutoBoardingRules.isRealtimeImminent(bus.copy(etaSec = 300, stopsLeft = 0), ageMs = 1_000L))
        // 오래된 정보·없는 정보는 쓰지 않는다
        assertFalse(TransitAutoBoardingRules.isRealtimeImminent(bus, ageMs = TransitAutoBoardingPolicy.REALTIME_FRESH_MS + 1))
        assertFalse(TransitAutoBoardingRules.isRealtimeImminent(null, ageMs = 0L))
    }

    @Test
    fun `실시간 차량 위치 일치 - 차량이 정류장에 근접하고 내 위치가 노선 방향이면 일치한다`() {
        val bus = TransitArrivalInfo(kind = "bus", line = "72", etaSec = 120, stopsLeft = 1)
        assertTrue(TransitAutoBoardingRules.vehiclePositionMatches(bus, 40.0, 10.0))
        // 정류장에서 300m 넘게 멀면 일치하지 않는다
        assertFalse(TransitAutoBoardingRules.vehiclePositionMatches(bus, 400.0, 10.0))
        // 노선 반대 방향이면 일치하지 않는다
        assertFalse(TransitAutoBoardingRules.vehiclePositionMatches(bus, 40.0, -20.0))
        // 차량이 아직 멀면(정거장 3곳 전, 2분 이상) 일치하지 않는다
        assertFalse(TransitAutoBoardingRules.vehiclePositionMatches(bus.copy(stopsLeft = 3, etaSec = 120), 40.0, 10.0))
    }

    @Test
    fun `방향 계산 - 승차 정류장에서 노선 방향 진행 거리는 앞쪽이 양수 뒤쪽이 음수다`() {
        val lat = 37.456
        val lng = 126.705
        val east = TransitAutoBoardingRules.bearingDeg(lat, lng, lat, lng + 0.001)
        assertTrue("동쪽 방위 $east", abs(east - 90.0) < 1.0)
        // 동쪽으로 100m 떨어진 점 → 진행 거리 +100m 안팎
        val dLng100 = 100.0 / (111_320.0 * Math.cos(Math.toRadians(lat)))
        val along = TransitAutoBoardingRules.alongRouteM(lat, lng, east, lat, lng + dLng100)
        assertEquals(100.0, along, 1.5)
        // 반대(서쪽)면 음수
        val back = TransitAutoBoardingRules.alongRouteM(lat, lng, east, lat, lng - dLng100)
        assertEquals(-100.0, back, 1.5)
        // 같은 점은 방위 NaN, 방위를 모르면 진행 거리 NaN
        assertTrue(TransitAutoBoardingRules.bearingDeg(lat, lng, lat, lng).isNaN())
        assertTrue(TransitAutoBoardingRules.alongRouteM(lat, lng, Double.NaN, lat, lng).isNaN())
    }
}
