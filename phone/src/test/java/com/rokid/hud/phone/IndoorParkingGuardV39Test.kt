package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.9 **주차장·건물 내 판정 시 내비 안내 차단** (`IndoorParkingGuard`) 테스트.
 */
class IndoorParkingGuardV39Test {

    @Test
    fun `OSM 주차장 안 저속이면 두 번 연속 확인 후 차단하고 세 번 실외 확인 후 재개한다`() {
        val g = IndoorParkingGuard()
        // 주차장 10m 안 + 10km/h(2.8m/s→저속 아님)지만 건물 내 최대 속도(8m/s) 미만
        assertFalse(g.update(accuracyM = 8f, speedMps = 2.0f, parkingDistM = 10.0))
        assertEquals(2, IndoorParkingGuard.ENTER_HITS)
        // 2회 연속이면 주차장·건물 내로 판정
        assertTrue(g.update(accuracyM = 8f, speedMps = 2.0f, parkingDistM = 10.0))
        assertTrue(g.isActive)
        assertEquals("parking", g.lastReason)

        // 실외로 한 번 나가도 바로 풀지 않는다(히스테리시스)
        assertTrue(g.update(accuracyM = 8f, speedMps = 15.0f))
        assertTrue(g.update(accuracyM = 8f, speedMps = 15.0f))
        // 3회 연속 실외면 해제 — 즉시 정상 안내 재개
        assertFalse(g.update(accuracyM = 8f, speedMps = 15.0f))
        assertEquals("outdoor", g.lastReason)
    }

    @Test
    fun `도로에서 건물 옆을 빠르게 지나갈 때는 차단하지 않는다`() {
        // v6.0 P0-10: 덮인 주차장은 속도 무관 차단 대상이므로, 이 테스트는 건물만 있는 경우로 확인한다
        val g = IndoorParkingGuard()
        repeat(5) {
            assertFalse(
                g.update(accuracyM = 6f, speedMps = 12.0f, parkingDistM = -1.0, buildingDistM = 8.0)
            )
        }
        assertFalse(g.isActive)
        // 건물이 너무 멀면(20m) 저속이어도 차단하지 않는다
        repeat(5) {
            assertFalse(g.update(accuracyM = 6f, speedMps = 1.5f, buildingDistM = 20.0))
        }
    }

    @Test
    fun `v6_2 GPS 정확도가 나쁘고 사실상 정지(1m_s 미만)면 실내 GPS 로 지침만 보여 준다`() {
        val g = IndoorParkingGuard()
        // v6.2 P1-01: 주행 중(7.2km/h=2m/s)에는 실내로 보지 않고, 정지(0.5m/s)일 때만 indoor_gps 지침
        repeat(3) { assertFalse("주행 중 오판 방지", g.update(accuracyM = 28f, speedMps = 2.0f)) }
        assertFalse(g.update(accuracyM = 40f, speedMps = 0.5f))
        assertTrue(g.update(accuracyM = 40f, speedMps = 0.5f))
        assertEquals("indoor_gps", g.lastReason)
        // v6.2: indoor_gps 추정만으로 턴 안내 음성을 차단하지 않는다
        assertFalse(g.shouldBlockSpeech("좌회전입니다"))
        // 정확도가 25m 이하로 회복되고 도로를 달리면 실외로
        assertTrue(g.update(accuracyM = 10f, speedMps = 12.0f))
        assertTrue(g.update(accuracyM = 10f, speedMps = 12.0f))
        assertFalse(g.update(accuracyM = 10f, speedMps = 12.0f))
    }

    @Test
    fun `정확도는 나쁘지만 빠르게 달리면 실내 GPS 로 보지 않는다`() {
        val g = IndoorParkingGuard()
        repeat(5) { assertFalse(g.update(accuracyM = 60f, speedMps = 15.0f)) }
    }

    @Test
    fun `차단 중에는 회전 - 유턴 음성만 막고 시작 - 도착 - 구간단속 - 톨게이트 안내는 통과시킨다`() {
        val g = IndoorParkingGuard()
        g.update(accuracyM = 8f, speedMps = 1.0f, parkingDistM = 5.0)
        g.update(accuracyM = 8f, speedMps = 1.0f, parkingDistM = 5.0)
        assertTrue(g.isActive)

        assertTrue(g.shouldBlockSpeech("좌회전입니다."))
        assertTrue(g.shouldBlockSpeech("약 300미터 앞 우회전입니다."))
        assertTrue(g.shouldBlockSpeech("유턴입니다."))
        assertTrue(g.shouldBlockSpeech("고속도로로 진입하세요."))

        assertFalse(g.shouldBlockSpeech("길안내를 시작하겠습니다."))
        assertFalse(g.shouldBlockSpeech("안내를 마칩니다."))
        assertFalse(g.shouldBlockSpeech("목적지에 도착하였습니다."))
        assertFalse(g.shouldBlockSpeech("지금부터 80킬로 속도 구간단속 1.2킬로미터 구간입니다."))
        assertFalse(g.shouldBlockSpeech("전방 인천톨게이트입니다. 전기차 기준 통행료는 약 2,100원입니다."))
        assertFalse(g.shouldBlockSpeech("전방 보행자 주의구간입니다."))
    }

    @Test
    fun `가드가 꺼져 있으면 아무 음성도 막지 않는다`() {
        val g = IndoorParkingGuard()
        assertFalse(g.shouldBlockSpeech("좌회전입니다."))
        assertEquals("🅿️ 주차장/건물 내 — 도로 진입 시 안내 시작", IndoorParkingGuard.LABEL)
        assertEquals("주차장·건물 내 — 도로 진입 시 안내 시작", IndoorParkingGuard.HUD_LABEL)
    }

    @Test
    fun `OSM 주차장 - 건물 파싱과 가까운 거리 계산`() {
        val body = """
            {"elements":[
              {"type":"way","id":11,"center":{"lat":37.50009,"lon":127.0},"tags":{"amenity":"parking","name":"주차장"}},
              {"type":"way","id":12,"center":{"lat":37.50027,"lon":127.0},"tags":{"building":"yes"}},
              {"type":"node","id":13,"lat":37.50050,"lon":127.0,"tags":{"highway":"crossing"}}
            ]}
        """.trimIndent()
        val features = IndoorPlaceClient.parseFeatures(body, 37.5, 127.0)
        assertEquals(2, features.size)
        val place = IndoorPlaceClient.placeFromFeatures(features, 37.5, 127.0)!!
        assertEquals(10.0, place.parkingDistM, 1.0)
        assertEquals(30.0, place.buildingDistM, 1.0)
        assertEquals("주차장", place.parkingName)
        assertTrue(features.any { it.isParking })
        assertTrue(features.any { it.isBuilding })
    }

    @Test
    fun `도로표지판 Overpass 파싱은 태그가 맞는 요소만 남긴다`() {
        val body = """
            {"elements":[
              {"type":"node","id":21,"lat":37.5005,"lon":127.0,"tags":{"highway":"crossing","crossing":"zebra"}},
              {"type":"node","id":22,"lat":37.5006,"lon":127.0,"tags":{"sharp_curve":"yes"}},
              {"type":"node","id":23,"lat":37.5007,"lon":127.0,"tags":{"highway":"traffic_signals"}}
            ]}
        """.trimIndent()
        val list = RoadSignClient.parse(body, 37.5, 127.0)
        assertEquals(2, list.size)
        assertTrue(list.any { it.kind == RoadSignKind.PEDESTRIAN })
        assertTrue(list.any { it.kind == RoadSignKind.SHARP_CURVE })
    }

    @Test
    fun `톨게이트 Overpass 파싱은 이름을 톨게이트 형식으로 정리한다`() {
        val body = """
            {"elements":[
              {"type":"node","id":31,"lat":37.501,"lon":127.0,"tags":{"barrier":"toll_booth","name":"인천요금소"}}
            ]}
        """.trimIndent()
        val gates = TollgateClient.parse(body, 37.5, 127.0)
        assertEquals(1, gates.size)
        assertEquals("인천톨게이트", gates[0].name)
        assertTrue(gates[0].key.startsWith("osm/"))
    }
}
