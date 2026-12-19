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
 * v4.6 프로토콜 — `structureKind`(짧은 키 `stK`) · `structureName`(짧은 키 `stN`) 왕복 검증.
 *
 * 폰이 고가·터널·진출·합류 구조물 예고를 보내면 안경 오른쪽 미니맵이 강조 꺾쇠를 그린다.
 * 기본값(빈 문자열)은 생략되어 구버전과 호환된다.
 */
class ProtocolV46Test {

    @Test
    fun `구조물 종류와 이름은 값이 있을 때만 실리고 왕복한다`() {
        assertEquals("stK", ProtocolConstants.FIELD_STRUCTURE_KIND)
        assertEquals("stN", ProtocolConstants.FIELD_STRUCTURE_NAME)
        val msg = StateMessage(
            latitude = 37.456, longitude = 126.705, bearing = 0f, speed = 10f, accuracy = 5f,
            structureKind = "tunnel", structureName = "원이시루 터널"
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"stK\":\"tunnel\""))
        assertTrue(json.contains("\"stN\":\"원이시루 터널\""))
        val decoded = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("tunnel", decoded.structureKind)
        assertEquals("원이시루 터널", decoded.structureName)
    }

    @Test
    fun `구조물 필드가 없는 구버전 메시지는 빈 문자열로 읽는다`() {
        val plain = ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 0f, 5f))
        assertFalse(plain.contains("\"stK\""))
        assertFalse(plain.contains("\"stN\""))
        val legacy = """{"t":"state","lat":37.5,"lng":127.0,"bearing":0,"speed":0,"accuracy":5}"""
        val decoded = (ProtocolCodec.decode(legacy) as ParsedMessage.State).msg
        assertEquals("", decoded.structureKind)
        assertEquals("", decoded.structureName)
    }

    @Test
    fun `지하차도·고속도로 필드는 v4_6 변경 뒤에도 그대로 왕복한다`() {
        val msg = StateMessage(
            37.5, 127.0, 0f, 0f, 5f,
            underpass = "enter", underpassName = "문학지하차도", highwayEntry = "caution"
        )
        val json = ProtocolCodec.encodeState(msg)
        val decoded = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("enter", decoded.underpass)
        assertEquals("문학지하차도", decoded.underpassName)
        assertEquals("caution", decoded.highwayEntry)
    }
}
