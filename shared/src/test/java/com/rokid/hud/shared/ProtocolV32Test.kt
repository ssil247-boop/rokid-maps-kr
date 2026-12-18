package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.2 프로토콜 — **다다음 회전 예고**(`nextTurnManeuver`/`ntMv`, `nextTurnDistM`/`ntD`) 왕복 검증.
 * 안경 하단 3분할 HUD 가운데 아래의 `이어서 110m ↰` 예고가 이 값으로 그려진다.
 */
class ProtocolV32Test {

    @Test
    fun `다다음 회전 예고 왕복 - 방향과 거리`() {
        val msg = StateMessage(
            latitude = 37.545, longitude = 126.676, bearing = 15f, speed = 12f, accuracy = 5f,
            distToNextStep = 280.0, laneTurns = "-,-,R",
            nextTurnManeuver = "left", nextTurnDistM = 110
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue("ntMv 필드", json.contains("\"ntMv\":\"left\""))
        assertTrue("ntD 필드", json.contains("\"ntD\":110"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("left", s.nextTurnManeuver)
        assertEquals(110, s.nextTurnDistM)
        assertEquals("-,-,R", s.laneTurns)
    }

    @Test
    fun `다다음 회전 예고가 없으면 기본값 - 구버전 호환`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        assertEquals("", plain.nextTurnManeuver)
        assertEquals(-1, plain.nextTurnDistM)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse("ntMv", json.contains("\"ntMv\""))
        assertFalse("ntD", json.contains("\"ntD\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("", s.nextTurnManeuver)
        assertEquals(-1, s.nextTurnDistM)
        // 구버전 폰이 보낸 state(필드 없음)도 빈 값·-1 로 해석된다
        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5,"lnT":"L,L,-,-"}"""
        val d = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertEquals("", d.nextTurnManeuver)
        assertEquals(-1, d.nextTurnDistM)
        assertEquals("L,L,-,-", d.laneTurns)
    }

    @Test
    fun `거리 0 도 실어 보낸다 - 400m 이하 판정은 폰이 한다`() {
        val msg = StateMessage(37.5, 127.0, 0f, 0f, 5f, nextTurnManeuver = "right", nextTurnDistM = 0)
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"ntD\":0"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("right", s.nextTurnManeuver)
        assertEquals(0, s.nextTurnDistM)
    }
}
