package com.rokid.hud.shared

import com.rokid.hud.shared.guide.BtHandshakePolicy
import com.rokid.hud.shared.guide.HudLinkStatusPolicy
import com.rokid.hud.shared.protocol.GlassesVersionMessage
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.4.1 BT 핸드셰이크 정책 테스트(공유 순수 Kotlin).
 *  - hello_ack 메시지 왕복, 핸드셰이크 수락/거절 규칙(Unknown·안경→폰 방향 거절), 3초 타임아웃
 *  - 안경 4상태(`서버 미응답` 추가)·BT 배지 `BT 미응답`
 */
class V641PoliciesTest {

    @Test
    fun `V641_1 hello_ack 는 JSON 으로 왕복하고 핸드셰이크 응답으로 인정된다`() {
        val json = ProtocolCodec.encodeHelloAck()
        assertTrue(json.contains("\"t\":\"hello_ack\""))
        assertTrue(json.contains("protocolVersion"))
        val decoded = ProtocolCodec.decode(json)
        assertTrue(decoded is ParsedMessage.HelloAck)
        assertEquals(1, (decoded as ParsedMessage.HelloAck).protocolVersion)
        assertTrue(BtHandshakePolicy.accepts(decoded))
        assertTrue(BtHandshakePolicy.acceptsLine(json))
    }

    @Test
    fun `V641_2 핸드셰이크는 폰에서 안경으로 가는 유효 JSON 만 인정하고 Unknown·안경발 메시지는 거절한다`() {
        // 폰이 연결 직후 보내는 state·settings 등은 인정
        val state = ProtocolCodec.encodeState(StateMessage(37.5, 126.7, 0f, 0f, 5f))
        assertTrue(BtHandshakePolicy.acceptsLine(state))
        assertEquals(ParsedMessage.State::class, ProtocolCodec.decode(state)::class)
        // 모르는 type·깨진 JSON 은 거절
        assertFalse(BtHandshakePolicy.acceptsLine("{\"type\":\"who_knows\"}"))
        assertFalse(BtHandshakePolicy.acceptsLine("not json at all"))
        assertFalse(BtHandshakePolicy.acceptsLine(""))
        assertFalse(BtHandshakePolicy.acceptsLine("   "))
        // 안경 → 폰 방향 메시지를 폰이 보낼 일은 없다 — 엉뚱한 상대의 줄은 거절
        val versionInfo = ProtocolCodec.encodeVersionInfo(GlassesVersionMessage(64, "6.4.1"))
        assertFalse(BtHandshakePolicy.acceptsLine(versionInfo))
        assertFalse(BtHandshakePolicy.acceptsLine(ProtocolCodec.encodeResync()))
    }

    @Test
    fun `V641_3 핸드셰이크 타임아웃은 3초이고 경과 시간 경계에서 판정한다`() {
        assertEquals(3_000L, BtHandshakePolicy.TIMEOUT_MS)
        assertFalse(BtHandshakePolicy.isTimedOut(0L))
        assertFalse(BtHandshakePolicy.isTimedOut(2_999L))
        assertTrue(BtHandshakePolicy.isTimedOut(3_000L))
        assertTrue(BtHandshakePolicy.isTimedOut(3_001L))
    }

    @Test
    fun `V641_4 핸드셰이크 미응답은 안경 4번째 상태 서버 미응답과 BT 미응답 배지로 구분된다`() {
        assertEquals(
            "서버 미응답",
            HudLinkStatusPolicy.idleLabel(btConnected = false, guideActive = false, waypoints = 0, instructionBlank = true, handshakeFailed = true)
        )
        assertEquals(
            "연결 안 됨",
            HudLinkStatusPolicy.idleLabel(btConnected = false, guideActive = false, waypoints = 0, instructionBlank = true, handshakeFailed = false)
        )
        assertEquals("BT 미응답", HudLinkStatusPolicy.btBadge(btConnected = false, handshakeFailed = true))
        assertEquals("BT 연결", HudLinkStatusPolicy.btBadge(btConnected = true, handshakeFailed = true))
        assertEquals("BT 끊김", HudLinkStatusPolicy.btBadge(btConnected = false, handshakeFailed = false))
        // 소켓이 실제로 붙은 경우(btConnected=true)에는 handshakeFailed 와 무관하게 연결 상태 라벨
        assertEquals(
            "폰 대기 중",
            HudLinkStatusPolicy.idleLabel(btConnected = true, guideActive = false, waypoints = 0, instructionBlank = true, handshakeFailed = true)
        )
        val hints = listOf(
            HudLinkStatusPolicy.idleHint(false, false, 0, true, false),
            HudLinkStatusPolicy.idleHint(false, false, 0, true, true),
            HudLinkStatusPolicy.idleHint(true, false, 0, true, false),
            HudLinkStatusPolicy.idleHint(true, true, 0, true, false)
        )
        assertTrue(hints.all { it.isNotBlank() })
        assertEquals(4, hints.toSet().size)
    }
}
