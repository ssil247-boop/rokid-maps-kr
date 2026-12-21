package com.rokid.hud.phone

/**
 * v6.1 N-18: **통화·벨소리·VoIP 통화 중 TTS 억제 판정** — 순수 Kotlin(JVM 단위 테스트 대상).
 *
 * `MODE_IN_COMMUNICATION` 은 외부 VoIP 통화(카카오톡·텔레그램 등)와 우리 자체 SCO/TTS 라우팅이 함께 쓰므로,
 * 자체 라우팅으로 잡은 통화 모드인지(`ownCommunicationRoute`)와 외부 VoIP 통화가 감지됐는지
 * (`externalVoipSeen`)를 구분해야 우리 TTS 가 스스로 차단되지 않는다.
 */
object ExternalCallAudioPolicy {
    // AudioManager 상수와 같은 값(안드로이드 의존 없이 JVM 테스트)
    const val MODE_NORMAL = 0
    const val MODE_RINGTONE = 1
    const val MODE_IN_CALL = 2
    const val MODE_IN_COMMUNICATION = 3

    fun isBlocked(
        mode: Int,
        ownCommunicationRoute: Boolean,
        externalVoipSeen: Boolean,
        /** v6.2: 우리가 잡지 않은 MODE_IN_COMMUNICATION(이전 프로세스 잔류·스테일)을 통화로 보지 않는다 */
        treatUnownedCommunicationAsStale: Boolean = false
    ): Boolean = when (mode) {
        MODE_IN_CALL, MODE_RINGTONE -> true
        // 외부 VoIP 통화이거나, 우리가 잡은 SCO/TTS 라우팅이 아닌 통화 모드면 통화로 본다
        // v6.2: 스테일 모드 가능성이 있으면 외부 VoIP 래치가 있을 때만 차단한다.
        MODE_IN_COMMUNICATION -> externalVoipSeen || (!ownCommunicationRoute && !treatUnownedCommunicationAsStale)
        else -> false
    }
}
