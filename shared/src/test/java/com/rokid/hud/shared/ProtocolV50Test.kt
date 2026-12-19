package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.0 프로토콜 — 신호등(`sgS/sgR/sgL`), 자동 확대(`dz`), 급커브·사고다발(`czK/czT/czD`),
 * 확장 안내 스위치(`v5x`) 왕복 및 구버전 호환(기본값 생략).
 */
class ProtocolV50Test {

    @Test
    fun `v5_0 필드 이름이 짧은 키로 고정되어 있다`() {
        assertEquals("sgS", ProtocolConstants.FIELD_SIGNAL_STATE)
        assertEquals("sgR", ProtocolConstants.FIELD_SIGNAL_REMAIN)
        assertEquals("sgL", ProtocolConstants.FIELD_SIGNAL_LABEL)
        assertEquals("dz", ProtocolConstants.FIELD_DYNAMIC_ZOOM)
        assertEquals("czK", ProtocolConstants.FIELD_CAUTION_KIND)
        assertEquals("czT", ProtocolConstants.FIELD_CAUTION_TEXT)
        assertEquals("czD", ProtocolConstants.FIELD_CAUTION_DIST)
        assertEquals("v5x", ProtocolConstants.FIELD_V5_EXTRAS)
    }

    @Test
    fun `신호등·자동확대·주의 배지가 값 있을 때만 실리고 그대로 읽힌다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 127.0, bearing = 0f, speed = 10f, accuracy = 5f,
            signalState = "green", signalRemainSec = 12, signalLabel = "직진",
            dynamicZoom = 0.5f,
            cautionKind = "sharp_curve", cautionText = "급커브 주의구간", cautionDistM = 300
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"sgS\":\"green\""))
        assertTrue(json.contains("\"sgR\":12"))
        assertTrue(json.contains("\"sgL\":\"직진\""))
        assertTrue(json.contains("\"dz\":0.5"))
        assertTrue(json.contains("\"czK\":\"sharp_curve\""))
        assertTrue(json.contains("\"czT\":\"급커브 주의구간\""))
        assertTrue(json.contains("\"czD\":300"))
        val decoded = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("green", decoded.signalState)
        assertEquals(12, decoded.signalRemainSec)
        assertEquals("직진", decoded.signalLabel)
        assertEquals(0.5f, decoded.dynamicZoom, 0.001f)
        assertEquals("sharp_curve", decoded.cautionKind)
        assertEquals("급커브 주의구간", decoded.cautionText)
        assertEquals(300, decoded.cautionDistM)
    }

    @Test
    fun `기본값이면 v5_0 필드를 싣지 않고 구버전 메시지도 기본값으로 읽는다`() {
        val plain = ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 0f, 5f))
        for (key in listOf("sgS", "sgR", "sgL", "dz", "czK", "czT", "czD", "v5x")) {
            assertFalse("기본값이면 생략: $key", plain.contains("\"$key\""))
        }
        val decoded = (ProtocolCodec.decode(plain) as ParsedMessage.State).msg
        assertEquals("", decoded.signalState)
        assertEquals(-1, decoded.signalRemainSec)
        assertEquals(0f, decoded.dynamicZoom, 0.0f)
        assertEquals("", decoded.cautionKind)
        assertEquals(-1, decoded.cautionDistM)
        assertTrue("확장 안내 스위치 기본 ON", decoded.v5ExtrasEnabled)
    }

    @Test
    fun `확장 안내 스위치 OFF 는 false 로 실리고 읽힌다`() {
        val msg = StateMessage(37.5, 127.0, 0f, 0f, 5f, v5ExtrasEnabled = false)
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"v5x\":false"))
        val decoded = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertFalse(decoded.v5ExtrasEnabled)
    }
}
