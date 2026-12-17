package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.0 프로토콜 — 도착까지 남은 예상 시간(`etaMinutes`, 필드 `eta`) 왕복 검증.
 * 안경 하단 3분할 AR HUD 왼쪽의 `🚗 HH:MM` 도착 예정 시각이 이 값으로 계산된다.
 */
class ProtocolV30Test {

    @Test
    fun `etaMinutes 왕복 - 남은 분`() {
        val msg = StateMessage(
            latitude = 37.545, longitude = 126.676, bearing = 15f, speed = 12f, accuracy = 5f,
            speedLimitKmh = 50, distToNextStep = 280.0, etaMinutes = 34
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue("eta 필드", json.contains("\"eta\":34"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals(34, s.etaMinutes)
    }

    @Test
    fun `etaMinutes 가 없으면 -1 - 구버전 호환`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        assertEquals(-1, plain.etaMinutes)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse("모르는 값(-1)은 싣지 않는다", json.contains("\"eta\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals(-1, s.etaMinutes)
        // 구버전 폰이 보낸 state(필드 없음)도 -1 로 해석된다
        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5}"""
        assertEquals(-1, (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg.etaMinutes)
    }

    @Test
    fun `etaMinutes 0 은 도착 시각 = 지금으로 싣는다`() {
        val msg = StateMessage(37.5, 127.0, 0f, 0f, 5f, etaMinutes = 0)
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"eta\":0"))
        assertEquals(0, (ProtocolCodec.decode(json) as ParsedMessage.State).msg.etaMinutes)
    }
}
