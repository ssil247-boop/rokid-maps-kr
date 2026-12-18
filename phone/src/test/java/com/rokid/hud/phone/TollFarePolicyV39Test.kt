package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.9 **톨게이트 요금 안내 — 차종 구분(친환경차 ↔ 내연기관차)** 정책 테스트.
 *
 * - 기본값은 친환경차(전기·수소차 · 모델 Y), 2026년 30% 감면.
 * - 경차 50% 감면, 내연기관차(일반 1종) 0%, 화물·승합 2~3종은 차종 계수 1.25배.
 * - TTS 문구에 차종(`전기차 기준` / `내연기관차 기준` …)이 들어간다.
 */
class TollFarePolicyV39Test {

    @Test
    fun `차종 선택지는 친환경차와 내연기관차를 구분해 보여 준다`() {
        assertEquals(VehicleClass.ECO_EV, VehicleClass.DEFAULT)
        assertEquals(
            listOf(
                "친환경차 (전기·수소차 · 모델 Y)",
                "내연기관차 (일반 1종 승용)",
                "경차 (1,000cc 미만)",
                "화물·승합 (2~3종)"
            ),
            VehicleClass.optionLabels
        )
        assertEquals(VehicleClass.ECO_EV, VehicleClass.fromKey("eco_ev"))
        assertEquals(VehicleClass.DEFAULT, VehicleClass.fromKey("알수없는값"))
        assertEquals(VehicleClass.DEFAULT, VehicleClass.fromKey(null))
    }

    @Test
    fun `2026년 감면율 - 친환경차 30퍼센트, 경차 50퍼센트, 내연기관 0퍼센트`() {
        assertEquals(0.30, VehicleClass.ECO_EV.discountRate, 1e-9)
        assertEquals(0.50, VehicleClass.COMPACT.discountRate, 1e-9)
        assertEquals(0.0, VehicleClass.GENERAL_1.discountRate, 1e-9)
        assertEquals(TollFarePolicy.ECO_DISCOUNT_RATE_2026, VehicleClass.ECO_EV.discountRate, 1e-9)
        assertEquals(TollFarePolicy.COMPACT_DISCOUNT_RATE, VehicleClass.COMPACT.discountRate, 1e-9)
    }

    @Test
    fun `기준 요금 3000원 - 전기차 2100원, 내연기관 3000원, 경차 1500원, 화물승합 3800원`() {
        assertEquals(2100, TollFarePolicy.discountedWon(3000, VehicleClass.ECO_EV))
        assertEquals(3000, TollFarePolicy.discountedWon(3000, VehicleClass.GENERAL_1))
        assertEquals(1500, TollFarePolicy.discountedWon(3000, VehicleClass.COMPACT))
        assertEquals(3800, TollFarePolicy.discountedWon(3000, VehicleClass.HEAVY_2_3))
        // 100원 단위로 맞춘다
        assertEquals(0, TollFarePolicy.discountedWon(3000, VehicleClass.ECO_EV) % 100)
        assertEquals(0, TollFarePolicy.discountedWon(0, VehicleClass.ECO_EV))
    }

    @Test
    fun `TTS 문구에는 선택한 차종 이름이 들어간다`() {
        assertEquals(
            "전방 인천톨게이트입니다. 전기차 기준 통행료는 약 2,100원입니다.",
            TollFarePolicy.speech("인천요금소", VehicleClass.ECO_EV, 2100)
        )
        assertEquals(
            "전방 서울TG입니다. 내연기관차 기준 통행료는 약 3,000원입니다.",
            TollFarePolicy.speech("서울TG", VehicleClass.GENERAL_1, 3000)
        )
        assertTrue(TollFarePolicy.speech("판교요금소", VehicleClass.COMPACT, 1500).contains("경차 기준"))
        assertTrue(TollFarePolicy.speech("판교요금소", VehicleClass.HEAVY_2_3, 3800).contains("화물·승합차 기준"))
        // 요금을 모르면 게이트 이름만
        assertEquals("전방 인천톨게이트입니다.", TollFarePolicy.speech("인천요금소", VehicleClass.ECO_EV, 0))
    }

    @Test
    fun `HUD 표시 문구에는 게이트 이름 - 차종별 요금 - 거리가 들어간다`() {
        val text = TollFarePolicy.displayText("인천톨게이트", VehicleClass.ECO_EV, 2100, distM = 420)
        assertTrue(text.contains("인천톨게이트"))
        assertTrue(text.contains("전기차 약 2,100원"))
        assertTrue(text.contains("420m"))
    }

    @Test
    fun `게이트 이름을 톨게이트 형식으로 통일한다`() {
        assertEquals("인천톨게이트", TollFarePolicy.normalizeGateName("인천요금소"))
        assertEquals("서울톨게이트", TollFarePolicy.normalizeGateName("서울영업소"))
        assertEquals("판교톨게이트", TollFarePolicy.normalizeGateName("판교"))
        assertEquals("인천톨게이트", TollFarePolicy.normalizeGateName("인천톨게이트"))
        assertEquals("인천TG", TollFarePolicy.normalizeGateName("인천TG"))
        assertEquals("톨게이트", TollFarePolicy.normalizeGateName("  "))
    }

    @Test
    fun `고속도로 거리로 기준 요금을 추정한다`() {
        // 43원/km — 10km ≈ 430원 → 100원 단위 400원
        assertEquals(400, TollFarePolicy.estimateBaseFareWon(10_000.0))
        assertEquals(2200, TollFarePolicy.estimateBaseFareWon(50_000.0))
        assertEquals(0, TollFarePolicy.estimateBaseFareWon(0.0))
        assertEquals(0, TollFarePolicy.estimateBaseFareWon(-10.0))
    }

    @Test
    fun `차종 선택은 암호화 설정 저장소에 저장되고 복원된다`() {
        val store = MemoryKeyValueStore()
        // 저장 전 기본값은 친환경차(모델 Y 전기차)
        assertEquals(VehicleClass.ECO_EV, VehicleClassStore.load(store))
        VehicleClassStore.save(store, VehicleClass.GENERAL_1)
        assertEquals(VehicleClass.GENERAL_1, VehicleClassStore.load(store))
        VehicleClassStore.save(store, VehicleClass.COMPACT)
        assertEquals(VehicleClass.COMPACT, VehicleClassStore.load(store))
        VehicleClassStore.save(store, VehicleClass.HEAVY_2_3)
        assertEquals(VehicleClass.HEAVY_2_3, VehicleClassStore.load(store))
        assertTrue(store.keys().contains(VehicleClassStore.KEY_VEHICLE_CLASS))
    }

    @Test
    fun `경로에서 톨게이트 - 고속도로 거리 - 기준 요금을 뽑는다`() {
        fun step(instr: String, dist: Double, lat: Double = 37.4, lng: Double = 126.7, road: String = "") =
            NavigationStep(
                instruction = instr, maneuver = "straight", distance = dist, duration = dist / 20,
                locationLat = lat, locationLng = lng,
                roadName = road, roadClass = if (road.isNotBlank()) RoadClass.HIGHWAY.key else RoadClass.GENERAL.key
            )
        val result = RouteResult(
            waypoints = emptyList(),
            steps = listOf(
                step("직진", 2000.0, road = "경인고속도로"),
                step("직진 — 인천요금소", 300.0, lat = 37.41, lng = 126.69, road = "경인고속도로"),
                step("직진", 8000.0, road = "경인고속도로"),
                step("직진", 1000.0)
            ),
            totalDistance = 11300.0, totalDuration = 600.0, mode = "driving", fareWon = 0
        )
        assertEquals(10_300.0, TollgateRouteSupport.highwayMeters(result), 1e-6)
        // TMAP totalFare 가 없으면 고속도로 거리로 추정: 10.3km × 43원 ≈ 443 → 400원
        assertEquals(400, TollgateRouteSupport.baseFareWon(result))
        // TMAP totalFare(1종 기준)가 있으면 그것을 우선한다
        assertEquals(1800, TollgateRouteSupport.baseFareWon(result.copy(fareWon = 1800)))

        val gates = TollgateRouteSupport.gatesFromRoute(result)
        assertEquals(1, gates.size)
        assertEquals("인천톨게이트", gates[0].name)
        assertEquals(37.41, gates[0].lat, 1e-6)
        assertTrue(gates[0].fromRoute)

        assertEquals("인천요금소", TollgateRouteSupport.extractGateName("직진 — 인천요금소"))
        assertEquals("", TollgateRouteSupport.extractGateName("직진"))
        assertEquals(900, TollgateRouteSupport.perGateBaseFare(1800, 2))
    }

    @Test
    fun `전방 500m 톨게이트는 한 번만 안내하고 벗어나면 다시 무장한다`() {
        val t = TollgateTracker()
        val gate = TollGate("g1", "인천톨게이트", 37.5000, 127.0000)
        // 남쪽에서 북쪽(0°)으로 접근 — 420m 앞
        var res = t.update(37.4962, 127.0, 0f, listOf(gate))!!
        assertTrue("거리 ${res.first.distanceM}", res.first.distanceM in 415..425)
        assertTrue("처음 접근은 안내", res.second)
        // 가까워져도 다시 안내하지 않는다
        res = t.update(37.4975, 127.0, 0f, listOf(gate))!!
        assertFalse("두 번째는 안내하지 않음", res.second)
        // 게이트를 지나 북쪽(0°)으로 멀어지면 전방이 아니다
        assertTrue(t.update(37.5040, 127.0, 0f, listOf(gate)) == null)
        // 500m 밖으로 멀어졌다가 다시 접근하면 다시 안내
        t.update(37.4800, 127.0, 0f, listOf(gate))
        res = t.update(37.4965, 127.0, 0f, listOf(gate))!!
        assertTrue("재접근은 다시 안내", res.second)
        t.reset()
        assertTrue(t.announcedKeys().isEmpty())
    }
}

/** JVM 테스트용 메모리 [KeyValueStore]. */
private class MemoryKeyValueStore : KeyValueStore {
    private val map = HashMap<String, String>()
    override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun putString(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun keys(): Set<String> = map.keys.toSet()
}
