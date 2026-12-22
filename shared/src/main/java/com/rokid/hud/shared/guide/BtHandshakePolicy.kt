package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec

/**
 * v6.4.1: **안경 ↔ 폰 BT SPP 핸드셰이크 정책** (순수 Kotlin, JVM 테스트 대상).
 *
 * 배경(2026-12-23 실기기 제보):
 *  - 안경 `BluetoothClient` 의 `channel 1 fallback`(`createRfcommSocket(1)`)은 **핸드셰이크 없이**
 *    `connect()` 성공만으로 `btConnected = true` 를 세팅했다. 엉뚱한 RFCOMM 채널(다른 서비스)에 붙어도
 *    HUD 에 `BT 연결 / 폰 대기 중` 이 뜨고 0바이트만 받는 상태가 됐다.
 *  - 그래서 **소켓이 붙은 것**(transport)과 **폰이 우리 프로토콜로 답한 것**(handshake)을 분리한다.
 *    연결 직후 [TIMEOUT_MS] 안에 폰이 보낸 **유효한 JSON 1줄**(ProtocolCodec.decode 성공 + 폰→안경 방향)
 *    을 받아야만 `btConnected = true` 로 확정한다.
 */
object BtHandshakePolicy {

    /** 소켓 연결 뒤 폰의 첫 유효 JSON 을 기다리는 시간(ms) */
    const val TIMEOUT_MS = 3_000L

    /**
     * 폰이 보낸 줄 1개가 핸드셰이크 응답으로 인정되는지.
     * - JSON 이 아니거나 모르는 type(`Unknown`) → 거절
     * - 안경 → 폰 방향 메시지(`version_info`·`apk_result`·`hud_action`·`glasses_status`·`resync`·
     *   `voice_start`·`voice_action`)를 폰이 보내는 일은 없으므로 거절(엉뚱한 상대 차단)
     * - 나머지 폰 → 안경 메시지(`hello_ack`·`state`·`settings`·`route`·`step`·…) → 인정
     */
    fun accepts(parsed: ParsedMessage): Boolean = when (parsed) {
        is ParsedMessage.Unknown -> false
        is ParsedMessage.VersionInfo,
        is ParsedMessage.ApkResult,
        is ParsedMessage.HudAction,
        is ParsedMessage.GlassesStatus,
        is ParsedMessage.Resync,
        is ParsedMessage.VoiceStart,
        is ParsedMessage.VoiceAction -> false
        else -> true
    }

    /** 줄 1개를 디코드해 핸드셰이크 응답으로 인정되는지 (디코드 예외는 Unknown 취급) */
    fun acceptsLine(line: String): Boolean {
        if (line.isBlank()) return false
        val parsed = try {
            ProtocolCodec.decode(line)
        } catch (_: Exception) {
            ParsedMessage.Unknown(line)
        }
        return accepts(parsed)
    }

    /** 경과 시간(ms)이 핸드셰이크 대기 시간을 넘겼는지 */
    fun isTimedOut(elapsedMs: Long, timeoutMs: Long = TIMEOUT_MS): Boolean = elapsedMs >= timeoutMs
}
