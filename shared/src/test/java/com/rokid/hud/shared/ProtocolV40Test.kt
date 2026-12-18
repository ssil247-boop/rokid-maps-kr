package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.SettingsMessage
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v4.0 프로토콜 — 차량 중앙 AR 안내(모드·차선변경 방향·상대 각도)·코너 카메라 보조 보정·차량 AR 스위치 왕복 검증.
 */
class ProtocolV40Test {

    @Test
    fun `차량 중앙 AR 상태와 카메라 보조 보정 각도가 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.456, longitude = 126.705, bearing = 90f, speed = 12f, accuracy = 6f,
            driveArActive = true,
            driveArMode = "lane_right",
            driveArLaneDir = 1,
            driveArRelativeBearing = 23.5f,
            cameraAssistOffsetDeg = -7.25f
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"drArA\":true"))
        assertTrue(json.contains("\"drArM\":\"lane_right\""))
        assertTrue(json.contains("\"drArL\":1"))
        assertTrue(json.contains("\"drArB\":23.5"))
        assertTrue(json.contains("\"camArC\":-7.25"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertTrue(s.driveArActive)
        assertEquals("lane_right", s.driveArMode)
        assertEquals(1, s.driveArLaneDir)
        assertEquals(23.5f, s.driveArRelativeBearing, 0.001f)
        assertEquals(-7.25f, s.cameraAssistOffsetDeg, 0.001f)
    }

    @Test
    fun `직진 모드와 왼쪽 차선변경 방향도 왕복한다`() {
        val straight = StateMessage(
            37.5, 127.0, 0f, 10f, 5f,
            driveArActive = true, driveArMode = "straight", driveArLaneDir = 0, driveArRelativeBearing = 0f
        )
        val sj = ProtocolCodec.encodeState(straight)
        assertTrue(sj.contains("\"drArM\":\"straight\""))
        assertFalse("방향 0 은 싣지 않는다", sj.contains("\"drArL\""))
        val sd = (ProtocolCodec.decode(sj) as ParsedMessage.State).msg
        assertEquals("straight", sd.driveArMode)
        assertEquals(0, sd.driveArLaneDir)

        val left = StateMessage(
            37.5, 127.0, 0f, 10f, 5f,
            driveArActive = true, driveArMode = "lane_left", driveArLaneDir = -1, driveArRelativeBearing = -18f
        )
        val lj = ProtocolCodec.encodeState(left)
        assertTrue(lj.contains("\"drArL\":-1"))
        val ld = (ProtocolCodec.decode(lj) as ParsedMessage.State).msg
        assertEquals(-1, ld.driveArLaneDir)
        assertEquals("lane_left", ld.driveArMode)
        assertEquals(-18f, ld.driveArRelativeBearing, 0.001f)
    }

    @Test
    fun `값이 없으면 v4_0 필드를 싣지 않고 구버전 state 도 기본값으로 해석한다`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse(json.contains("\"drArA\""))
        assertFalse(json.contains("\"drArM\""))
        assertFalse(json.contains("\"drArL\""))
        assertFalse(json.contains("\"drArB\""))
        assertFalse(json.contains("\"camArC\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertFalse(s.driveArActive)
        assertEquals("", s.driveArMode)
        assertEquals(0, s.driveArLaneDir)
        assertEquals(0f, s.driveArRelativeBearing, 0.001f)
        assertEquals(0f, s.cameraAssistOffsetDeg, 0.001f)

        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5}"""
        val l = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertFalse(l.driveArActive)
        assertEquals("", l.driveArMode)
        assertEquals(0, l.driveArLaneDir)
    }

    @Test
    fun `차량 중앙 AR 안내 스위치는 기본 ON 이고 설정 왕복이 된다`() {
        val on = SettingsMessage(ttsEnabled = true)
        assertTrue("기본값은 ON", on.driveArArrow)

        val off = SettingsMessage(ttsEnabled = true, driveArArrow = false)
        val json = ProtocolCodec.encodeSettings(off)
        assertTrue(json.contains("\"driveAr\":false"))
        val d = (ProtocolCodec.decode(json) as ParsedMessage.Settings).msg
        assertFalse(d.driveArArrow)

        // 스위치 필드가 없는 v3.9 이하 설정은 기본 ON 으로 해석한다
        val legacy = """{"t":"settings","ttsEnabled":true,"walkAr":true}"""
        val l = (ProtocolCodec.decode(legacy) as ParsedMessage.Settings).msg
        assertTrue(l.driveArArrow)
        assertTrue(l.walkArArrow)
    }
}
