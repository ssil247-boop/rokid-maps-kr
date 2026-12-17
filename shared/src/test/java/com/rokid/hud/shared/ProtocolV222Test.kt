package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.FuelPricesMessage
import com.rokid.hud.shared.protocol.FuelStationItem
import com.rokid.hud.shared.protocol.GlassesStatusMessage
import com.rokid.hud.shared.protocol.HudActionMessage
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.SettingsMessage
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.22 프로토콜 — 구간단속 평균 속도·어린이보호구역·과속 허용속도·HUD 오프셋·
 * 주유소 가격·안경 동작·배터리 왕복 검증.
 */
class ProtocolV222Test {

    @Test
    fun `state 왕복 - 구간단속 평균과 어린이보호구역`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 127.0, bearing = 90f, speed = 15f, accuracy = 5f,
            speedLimitKmh = 50, distToNextStep = 120.0, overSpeed = false,
            sectionRemainingM = 640, sectionAvgKmh = 72.5f,
            schoolZoneDistM = 210, schoolZoneName = "효제초등학교 어린이보호구역", inSchoolZone = false
        )
        val decoded = ProtocolCodec.decode(ProtocolCodec.encodeState(msg))
        assertTrue(decoded is ParsedMessage.State)
        val s = (decoded as ParsedMessage.State).msg
        assertEquals(640, s.sectionRemainingM)
        assertEquals(72.5f, s.sectionAvgKmh, 0.01f)
        assertEquals(210, s.schoolZoneDistM)
        assertEquals("효제초등학교 어린이보호구역", s.schoolZoneName)
        assertFalse(s.inSchoolZone)
    }

    @Test
    fun `state 는 기본값을 싣지 않는다 - 구버전 호환`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse("secAvg", json.contains("secAvg"))
        assertFalse("szDist", json.contains("szDist"))
        assertFalse("szIn", json.contains("szIn"))
        // 구버전 폰이 보낸 state 도 새 필드 기본값으로 해석된다
        val decoded = ProtocolCodec.decode(json) as ParsedMessage.State
        assertEquals(-1f, decoded.msg.sectionAvgKmh, 0.001f)
        assertEquals(-1, decoded.msg.schoolZoneDistM)
        assertEquals("", decoded.msg.schoolZoneName)
        assertFalse(decoded.msg.inSchoolZone)
    }

    @Test
    fun `state 안에 있음 표시`() {
        val msg = StateMessage(37.5, 127.0, 0f, 5f, 5f, inSchoolZone = true, schoolZoneName = "효제초등학교 어린이보호구역")
        val s = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertTrue(s.inSchoolZone)
    }

    @Test
    fun `v2_27 고속도로 구분 왕복 highway 실림과 일반도로 생략`() {
        val msg = StateMessage(37.5, 127.0, 0f, 28f, 6f, roadClass = "highway", roadName = "경부고속도로")
        val s = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals("highway", s.roadClass)
        assertEquals("경부고속도로", s.roadName)
        // 일반도로는 필드를 싣지 않는다(안경 기본값 = 일반도로)
        val plain = StateMessage(37.5, 127.0, 0f, 5f, 5f)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse("rdCls", json.contains("rdCls"))
        assertFalse("rdNm", json.contains("rdNm"))
        val decoded = ProtocolCodec.decode(json) as ParsedMessage.State
        assertEquals("", decoded.msg.roadClass)
        assertEquals("", decoded.msg.roadName)
    }

    @Test
    fun `settings 왕복 - 과속 허용속도와 HUD 오프셋`() {
        val msg = SettingsMessage(
            ttsEnabled = true, overspeedToleranceKmh = 15, hudOffsetX = -40
        )
        val decoded = ProtocolCodec.decode(ProtocolCodec.encodeSettings(msg))
        val s = (decoded as ParsedMessage.Settings).msg
        assertEquals(15, s.overspeedToleranceKmh)
        assertEquals(-40, s.hudOffsetX)
    }

    @Test
    fun `주유소 가격 목록 왕복`() {
        val msg = FuelPricesMessage(
            items = listOf(
                FuelStationItem(37.5, 127.0, "행복주유소", "gasoline", 1589, isCheapest = true, distanceM = 420),
                FuelStationItem(37.51, 127.001, "LPG충전소", "lpg", 1100, isCheapest = false, distanceM = 900)
            ),
            fuelKind = "gasoline"
        )
        val decoded = ProtocolCodec.decode(ProtocolCodec.encodeFuelPrices(msg))
        val f = (decoded as ParsedMessage.FuelPrices).msg
        assertEquals("gasoline", f.fuelKind)
        assertEquals(2, f.items.size)
        assertEquals("행복주유소", f.items[0].name)
        assertTrue(f.items[0].isCheapest)
        assertEquals(1589, f.items[0].priceWon)
        assertEquals("lpg", f.items[1].kind)
    }

    @Test
    fun `안경 동작 메시지 왕복`() {
        val actions = listOf("cancel_route", "camera_report", "voice_command", "result_next", "result_prev", "voice_cancel")
        for (a in actions) {
            val decoded = ProtocolCodec.decode(ProtocolCodec.encodeHudAction(HudActionMessage(a, 2)))
            val m = (decoded as ParsedMessage.HudAction).msg
            assertEquals(a, m.action)
            assertEquals(2, m.value)
        }
    }

    @Test
    fun `안경 배터리 보고 왕복`() {
        val decoded = ProtocolCodec.decode(ProtocolCodec.encodeGlassesStatus(GlassesStatusMessage(17)))
        assertEquals(17, (decoded as ParsedMessage.GlassesStatus).msg.batteryPct)
    }
}
