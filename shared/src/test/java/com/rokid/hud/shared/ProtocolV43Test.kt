package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.SettingsMessage
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v4.3 프로토콜 — `arTurnOnlyEnabled`(짧은 키 `arTurnOnly`, 기본 false) ·
 * `cameraAssistEnabled`(짧은 키 `camArOn`, 기본 false) 왕복 검증.
 */
class ProtocolV43Test {

    @Test
    fun `필요할 때만 차량 AR - StateMessage 는 true 일 때만 arTurnOnly 를 싣고 왕복한다`() {
        assertEquals("arTurnOnly", ProtocolConstants.FIELD_AR_TURN_ONLY)
        val on = StateMessage(
            latitude = 37.456, longitude = 126.705, bearing = 90f, speed = 12f, accuracy = 6f,
            driveArActive = true, driveArMode = "straight",
            arTurnOnlyEnabled = true
        )
        val json = ProtocolCodec.encodeState(on)
        assertTrue(json.contains("\"arTurnOnly\":true"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertTrue(s.arTurnOnlyEnabled)

        // 기본 false 는 생략
        val off = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        assertFalse(off.arTurnOnlyEnabled)
        val offJson = ProtocolCodec.encodeState(off)
        assertFalse(offJson.contains("\"arTurnOnly\""))
        val o = (ProtocolCodec.decode(offJson) as ParsedMessage.State).msg
        assertFalse(o.arTurnOnlyEnabled)

        // 구버전 폰(필드 없음) → 기본 OFF
        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5}"""
        val l = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertFalse(l.arTurnOnlyEnabled)
        assertFalse(l.cameraAssistEnabled)
    }

    @Test
    fun `카메라 보조 AR 스위치 - StateMessage 는 true 일 때만 camArOn 을 싣고 왕복한다`() {
        assertEquals("camArOn", ProtocolConstants.FIELD_CAMERA_ASSIST_ENABLED)
        val on = StateMessage(37.456, 126.705, 0f, 10f, 5f, cameraAssistEnabled = true)
        val json = ProtocolCodec.encodeState(on)
        assertTrue(json.contains("\"camArOn\":true"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertTrue(s.cameraAssistEnabled)

        val offJson = ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 0f, 5f))
        assertFalse(offJson.contains("\"camArOn\""))
        assertFalse((ProtocolCodec.decode(offJson) as ParsedMessage.State).msg.cameraAssistEnabled)
    }

    @Test
    fun `SettingsMessage 도 arTurnOnly 와 camArOn 을 항상 싣고 왕복한다`() {
        val msg = SettingsMessage(
            ttsEnabled = true,
            arTurnOnlyEnabled = true,
            cameraAssistEnabled = true
        )
        val json = ProtocolCodec.encodeSettings(msg)
        assertTrue(json.contains("\"arTurnOnly\":true"))
        assertTrue(json.contains("\"camArOn\":true"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.Settings).msg
        assertTrue(s.arTurnOnlyEnabled)
        assertTrue(s.cameraAssistEnabled)

        val defaults = SettingsMessage(ttsEnabled = false)
        val dJson = ProtocolCodec.encodeSettings(defaults)
        assertTrue(dJson.contains("\"arTurnOnly\":false"))
        assertTrue(dJson.contains("\"camArOn\":false"))
        val d = (ProtocolCodec.decode(dJson) as ParsedMessage.Settings).msg
        assertFalse(d.arTurnOnlyEnabled)
        assertFalse(d.cameraAssistEnabled)

        // 구버전 settings(필드 없음) → 기본 OFF
        val legacy = """{"t":"settings","ttsEnabled":true,"useMiniMap":true,"miniMapStyle":"triple"}"""
        val l = (ProtocolCodec.decode(legacy) as ParsedMessage.Settings).msg
        assertFalse(l.arTurnOnlyEnabled)
        assertFalse(l.cameraAssistEnabled)
    }
}
