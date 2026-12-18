package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.9 프로토콜 — 전방 톨게이트(차종별 예상 통행료)·도로표지판/위험구간·주차장/건물 내 상태 왕복 검증.
 */
class ProtocolV39Test {

    @Test
    fun `톨게이트 - 도로표지판 - 주차장 상태 왕복`() {
        val msg = StateMessage(
            latitude = 37.456, longitude = 126.705, bearing = 90f, speed = 20f, accuracy = 8f,
            tollName = "인천톨게이트", tollFareWon = 2100, tollDistM = 420,
            roadSignKind = "pedestrian", roadSignText = "보행자 주의구간", roadSignDistM = 180,
            indoorParking = true, destName = "수산물회센타", remainingDestDistM = 120
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"tllNm\":\"인천톨게이트\""))
        assertTrue(json.contains("\"tllFare\":2100"))
        assertTrue(json.contains("\"tllD\":420"))
        assertTrue(json.contains("\"rsK\":\"pedestrian\""))
        assertTrue(json.contains("\"rsT\":\"보행자 주의구간\""))
        assertTrue(json.contains("\"rsD\":180"))
        assertTrue(json.contains("\"inPk\":true"))
        assertTrue(json.contains("\"dstNm\":\"수산물회센타\""))
        assertTrue(json.contains("\"dstRem\":120"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("인천톨게이트", s.tollName)
        assertEquals(2100, s.tollFareWon)
        assertEquals(420, s.tollDistM)
        assertEquals("pedestrian", s.roadSignKind)
        assertEquals("보행자 주의구간", s.roadSignText)
        assertEquals(180, s.roadSignDistM)
        assertTrue(s.indoorParking)
        assertEquals("수산물회센타", s.destName)
        assertEquals(120, s.remainingDestDistM)
    }

    @Test
    fun `값이 없으면 필드를 싣지 않고 구버전 state 도 기본값으로 해석한다`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse("tllNm 생략", json.contains("\"tllNm\""))
        assertFalse("tllFare 생략", json.contains("\"tllFare\""))
        assertFalse("tllD 생략", json.contains("\"tllD\""))
        assertFalse("rsK 생략", json.contains("\"rsK\""))
        assertFalse("rsT 생략", json.contains("\"rsT\""))
        assertFalse("rsD 생략", json.contains("\"rsD\""))
        assertFalse("inPk 생략", json.contains("\"inPk\""))
        assertFalse("dstNm 생략", json.contains("\"dstNm\""))
        assertFalse("dstRem 생략", json.contains("\"dstRem\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("", s.tollName)
        assertEquals(-1, s.tollFareWon)
        assertEquals(-1, s.tollDistM)
        assertEquals("", s.roadSignKind)
        assertEquals("", s.roadSignText)
        assertEquals(-1, s.roadSignDistM)
        assertFalse(s.indoorParking)
        assertEquals("", s.destName)
        assertEquals(-1, s.remainingDestDistM)

        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5}"""
        val l = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertEquals("", l.tollName)
        assertEquals(-1, l.tollFareWon)
        assertEquals("", l.roadSignKind)
        assertFalse(l.indoorParking)
    }
}
