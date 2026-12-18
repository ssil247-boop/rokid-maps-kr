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
 * v4.2 프로토콜 — AR 애니메이션(스르륵) 스위치 `arAnimationEnabled`(짧은 키 `arAnim`, 기본 true) 왕복 검증.
 */
class ProtocolV42Test {

    @Test
    fun `AR 애니메이션 OFF 는 arAnim false 로 싣고 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.456, longitude = 126.705, bearing = 90f, speed = 12f, accuracy = 6f,
            walkArActive = true, walkArRelativeBearing = 5f,
            arAnimationEnabled = false
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"${ProtocolConstants.FIELD_AR_ANIMATION}\":false"))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertFalse(s.arAnimationEnabled)
    }

    @Test
    fun `AR 애니메이션 기본값 true 는 생략하고 구버전 state 는 true 로 해석한다`() {
        val plain = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        assertTrue(plain.arAnimationEnabled)
        val json = ProtocolCodec.encodeState(plain)
        assertFalse(json.contains("\"arAnim\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertTrue(s.arAnimationEnabled)

        // 구버전 폰(필드 없음) → 기본 ON
        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5}"""
        val l = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertTrue(l.arAnimationEnabled)
        assertEquals("arAnim", ProtocolConstants.FIELD_AR_ANIMATION)
    }

    @Test
    fun `AR 애니메이션 ON 은 명시적으로 true 로도 왕복한다`() {
        val msg = StateMessage(37.5, 127.0, 0f, 5f, 5f, arAnimationEnabled = true)
        val json = ProtocolCodec.encodeState(msg)
        assertFalse(json.contains("\"arAnim\""))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertTrue(s.arAnimationEnabled)

        val explicit = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5,"arAnim":true}"""
        val e = (ProtocolCodec.decode(explicit) as ParsedMessage.State).msg
        assertTrue(e.arAnimationEnabled)
    }
}
