package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v4.1 프로토콜 — 교차로 통과 후 카메라 차선폭 비율(`laneWidthScale`, `lnWSc`)·
 * 차로 중심 오프셋(`laneCenterOffset`, `lnCOff`)·교차로 회전 AR 모드(`turn_left`/`turn_right`) 왕복 검증.
 */
class ProtocolV41Test {

    @Test
    fun `차선폭 비율과 차로 중심 오프셋이 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.456, longitude = 126.705, bearing = 90f, speed = 12f, accuracy = 6f,
            driveArActive = true,
            driveArMode = "turn_right",
            driveArLaneDir = 1,
            driveArRelativeBearing = 18f,
            laneWidthScale = 1.12f,
            laneCenterOffset = -0.35f
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"lnWSc\":"))
        assertTrue(json.contains("\"lnCOff\":"))
        assertTrue(json.contains("\"drArM\":\"turn_right\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals(1.12f, s.laneWidthScale, 0.001f)
        assertEquals(-0.35f, s.laneCenterOffset, 0.001f)
        assertEquals("turn_right", s.driveArMode)
        assertEquals(1, s.driveArLaneDir)
    }

    @Test
    fun `기본값 1_0과 0_0은 싣지 않고 구버전 state 는 기본값으로 해석한다`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse(json.contains("\"lnWSc\""))
        assertFalse(json.contains("\"lnCOff\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals(1.0f, s.laneWidthScale, 0.001f)
        assertEquals(0.0f, s.laneCenterOffset, 0.001f)

        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5}"""
        val l = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertEquals(1.0f, l.laneWidthScale, 0.001f)
        assertEquals(0.0f, l.laneCenterOffset, 0.001f)
    }

    @Test
    fun `교차로 좌회전 모드 문자열도 그대로 왕복한다`() {
        val left = StateMessage(
            37.5, 127.0, 0f, 10f, 5f,
            driveArActive = true, driveArMode = "turn_left", driveArLaneDir = -1, driveArRelativeBearing = -22f
        )
        val json = ProtocolCodec.encodeState(left)
        assertTrue(json.contains("\"drArM\":\"turn_left\""))
        assertTrue(json.contains("\"drArL\":-1"))
        val d = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("turn_left", d.driveArMode)
        assertEquals(-1, d.driveArLaneDir)
        assertEquals(-22f, d.driveArRelativeBearing, 0.001f)
    }
}
