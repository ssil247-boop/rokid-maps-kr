package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.5 프로토콜 — **하단 3분할 왼쪽 아이콘 모드**(`iconMode`/`icM`)와
 * **대중교통 실시간 도착 HUD 한 줄**(`transitArrivalText`/`trArv`) 왕복 검증.
 */
class ProtocolV35Test {

    @Test
    fun `아이콘 모드와 실시간 도착 글 왕복`() {
        for (icon in listOf("driving", "walking", "bus", "subway")) {
            val msg = StateMessage(
                latitude = 37.456, longitude = 126.705, bearing = 0f, speed = 0f, accuracy = 5f,
                iconMode = icon, transitArrivalText = "72번 · 3분 후 도착"
            )
            val json = ProtocolCodec.encodeState(msg)
            assertTrue("icM 필드", json.contains("\"icM\":\"$icon\""))
            assertTrue("trArv 필드", json.contains("\"trArv\":\"72번 · 3분 후 도착\""))
            val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
            assertEquals(icon, s.iconMode)
            assertEquals("72번 · 3분 후 도착", s.transitArrivalText)
        }
    }

    @Test
    fun `지하철 도착 한 줄과 mode 필드가 함께 간다`() {
        val msg = StateMessage(
            37.45, 126.7, 0f, 0f, 5f,
            travelMode = "transit", iconMode = "subway",
            transitArrivalText = "1호선 인천행 · 2분 후"
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"travelMode\":\"transit\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("transit", s.travelMode)
        assertEquals("subway", s.iconMode)
        assertEquals("1호선 인천행 · 2분 후", s.transitArrivalText)
    }

    @Test
    fun `값이 비면 싣지 않고 구버전 state 도 빈 문자열로 해석한다`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        assertEquals("", plain.iconMode)
        assertEquals("", plain.transitArrivalText)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse("icM 생략", json.contains("\"icM\""))
        assertFalse("trArv 생략", json.contains("\"trArv\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("", s.iconMode)
        assertEquals("", s.transitArrivalText)
        // v3.4 이하 폰이 보낸 state(필드 없음)
        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5,"travelMode":"walking"}"""
        val d = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertEquals("", d.iconMode)
        assertEquals("", d.transitArrivalText)
        assertEquals("walking", d.travelMode)
    }
}
