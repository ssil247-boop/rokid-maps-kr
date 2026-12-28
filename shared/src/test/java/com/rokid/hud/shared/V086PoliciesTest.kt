package com.rokid.hud.shared

import com.rokid.hud.shared.guide.RoundaboutDiagramPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.StateMessage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.86 (Wave 1) 공용 정책 회귀 테스트.
 *  - 1번 `PROTOCOL-RA-KEY-COLLISION-01`: 휴게소 `rsaT`/`rsaD` 분리 + 구 키(`raT`/`raD`) 하위호환 읽기
 *  - 5번 `ROUNDABOUT-ROUTE-SHIELD-OSM-01`: 노선번호 `rdRef` State 필드 왕복(미보유 시 생략)
 *  - FIELD_* 상수 값 전체 중복 0 검사
 */
class V086PoliciesTest {

    private fun decodeState(json: String): StateMessage =
        (ProtocolCodec.decode(json) as ParsedMessage.State).msg

    @Test
    fun `V086_1 휴게소와 도로알림이 동시에 있어도 서로 덮어쓰지 않는다`() {
        // P0: 예전에는 둘 다 raT/raD 라 JSON 에서 뒤에 쓴 휴게소가 도로알림을 덮어쓰고, 디코드에서 한 값을 두 필드가 받았다
        assertEquals("rsaT", ProtocolConstants.FIELD_REST_AREA_TEXT)
        assertEquals("rsaD", ProtocolConstants.FIELD_REST_AREA_DIST)
        assertEquals("raT", ProtocolConstants.FIELD_ROAD_ALERT_TEXT)
        assertEquals("raD", ProtocolConstants.FIELD_ROAD_ALERT_DIST)

        val msg = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 90f, speed = 25f, accuracy = 5f,
            roadAlertKind = "construction", roadAlertText = "공사중 우회", roadAlertDistM = 120,
            restAreaName = "행담도휴게소", restAreaDistM = 1800, restAreaText = "행담도휴게소 1.8km"
        )
        val json = ProtocolCodec.encodeState(msg)
        val obj = JSONObject(json)
        assertEquals("공사중 우회", obj.optString("raT"))
        assertEquals(120, obj.optInt("raD"))
        assertEquals("행담도휴게소 1.8km", obj.optString("rsaT"))
        assertEquals(1800, obj.optInt("rsaD"))

        val d = decodeState(json)
        assertEquals("construction", d.roadAlertKind)
        assertEquals("공사중 우회", d.roadAlertText)
        assertEquals(120, d.roadAlertDistM)
        assertEquals("행담도휴게소", d.restAreaName)
        assertEquals("행담도휴게소 1.8km", d.restAreaText)
        assertEquals(1800, d.restAreaDistM)
        assertFalse("휴게소 문구가 도로알림에 붙지 않는다", d.roadAlertText.contains("휴게소"))
        assertFalse("도로알림 문구가 휴게소에 붙지 않는다", d.restAreaText.contains("공사"))
    }

    @Test
    fun `V086_1b 구버전 폰 키 raT raD 도 하위호환으로 읽는다`() {
        // 구버전(v0.85 이하) 폰: 도로 알림만 있으면 raK + raT/raD
        val alertOnly = JSONObject()
            .put("t", "state").put("lat", 37.5).put("lng", 126.7)
            .put("bearing", 0.0).put("speed", 0.0).put("accuracy", 5.0)
            .put("raK", "accident").put("raT", "사고 처리중").put("raD", 300)
            .toString()
        val a = decodeState(alertOnly)
        assertEquals("사고 처리중", a.roadAlertText)
        assertEquals(300, a.roadAlertDistM)
        assertEquals("", a.restAreaText)
        assertEquals(-1, a.restAreaDistM)

        // 구버전 폰: 휴게소만 있으면 raN + raT/raD (raK 없음) → 휴게소로 읽는다
        val restOnly = JSONObject()
            .put("t", "state").put("lat", 37.5).put("lng", 126.7)
            .put("bearing", 0.0).put("speed", 0.0).put("accuracy", 5.0)
            .put("raN", "안성휴게소").put("raT", "안성휴게소 2.1km").put("raD", 2100)
            .toString()
        val b = decodeState(restOnly)
        assertEquals("안성휴게소", b.restAreaName)
        assertEquals("안성휴게소 2.1km", b.restAreaText)
        assertEquals(2100, b.restAreaDistM)
        assertEquals("", b.roadAlertText)
        assertEquals(-1, b.roadAlertDistM)

        // 새 키가 있으면 새 키가 우선한다(도로 알림 raK 가 있어도 rsaT/rsaD 는 휴게소)
        val both = JSONObject()
            .put("t", "state").put("lat", 37.5).put("lng", 126.7)
            .put("bearing", 0.0).put("speed", 0.0).put("accuracy", 5.0)
            .put("raK", "hazard").put("raT", "낙석").put("raD", 80)
            .put("rsaT", "천안휴게소 900m").put("rsaD", 900)
            .toString()
        val c = decodeState(both)
        assertEquals("낙석", c.roadAlertText)
        assertEquals(80, c.roadAlertDistM)
        assertEquals("천안휴게소 900m", c.restAreaText)
        assertEquals(900, c.restAreaDistM)
    }

    @Test
    fun `V086_1c FIELD 상수 값은 서로 중복되지 않는다`() {
        val seen = HashMap<String, String>()
        val dup = ArrayList<String>()
        for (f in ProtocolConstants::class.java.declaredFields) {
            if (!f.name.startsWith("FIELD_")) continue
            if (f.type != String::class.java) continue
            f.isAccessible = true
            val v = f.get(ProtocolConstants) as? String ?: continue
            val prev = seen.put(v, f.name)
            if (prev != null) dup.add("$v: $prev ↔ ${f.name}")
        }
        assertTrue("FIELD_* 값 중복: $dup", dup.isEmpty())
        assertTrue(seen.size > 150)
    }

    @Test
    fun `V086_5 노선번호 rdRef 는 별도 필드로 왕복하고 없으면 생략한다`() {
        assertEquals("rdRef", ProtocolConstants.FIELD_ROAD_REF)
        val withRef = ProtocolCodec.encodeState(StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 20f, accuracy = 5f,
            roadRef = "120", roundaboutExit = 2
        ))
        assertTrue(withRef.contains("\"rdRef\":\"120\""))
        assertTrue(withRef.contains("\"rndEx\":2"))
        val d = decodeState(withRef)
        assertEquals("120", d.roadRef)
        assertEquals(2, d.roundaboutExit)

        val noRef = ProtocolCodec.encodeState(StateMessage(37.5, 126.7, 0f, 20f, 5f))
        assertFalse("미보유 시 방패 생략(필드 없음)", noRef.contains("rdRef"))
        assertEquals("", decodeState(noRef).roadRef)
    }

    @Test
    fun `V086_5b 회전교차로 출구 번호를 모르면 지어내지 않는다`() {
        assertEquals(0, RoundaboutDiagramPolicy.exitCount(0))
        assertEquals(0, RoundaboutDiagramPolicy.exitCount(-1))
        assertEquals("", RoundaboutDiagramPolicy.label(0))
        assertEquals("", RoundaboutDiagramPolicy.label(-1))
        assertEquals(0f, RoundaboutDiagramPolicy.routeSweepDeg(0, 0), 0f)
        // 번호가 있어도 기존 도식 규칙은 그대로
        assertEquals(3, RoundaboutDiagramPolicy.exitCount(2))
        assertEquals("2번째 출구", RoundaboutDiagramPolicy.label(2))
    }

    @Test
    fun `V086_1 전송 크기에 영향 없이 기존 state 필드가 유지된다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 10f, speed = 10f, accuracy = 4f,
            roadName = "경인고속도로", roadRef = "120"
        )
        val d = decodeState(ProtocolCodec.encodeState(msg))
        assertEquals("경인고속도로", d.roadName)
        assertEquals("120", d.roadRef)
    }
}
