package com.rokid.hud.shared.guide

/**
 * v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): **내비 음성안내 무음 자가진단·복구 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 발니님 요청(2026-12-26 09:18): *"내비 안내시 음성안내 없음 / 볼륨 0 되는 오류인지? 음성안내를 안하는지 오류수정"*,
 * 11:03 단서: *"내비 재작동시 음성안내 정상적 되는 경우도 있음"*
 *
 * 간헐 무음의 대표 원인 네 가지를 같은 규칙으로 판정한다.
 *  1. **TTS 엔진 미준비·멈춤** — `TextToSpeech` 초기화 실패·오류 누적 후 복구되지 않음 → [needsReinit] 로 재초기화
 *  2. **외부 VoIP 통화 래치 잔류** — 이전 세션의 `MODE_IN_COMMUNICATION` 이 `externalVoipMode=true` 로 굳어 모든 TTS 차단
 *     → [shouldClearVoipLatch] 로 스테일 래치 해제
 *  3. **볼륨 0** — 미디어(안내) 스트림 볼륨이 0 → [needsVolumeFix]·[boostedVolume] 로 올리고 [summary] 에 남김
 *  4. **발화 멈춤** — `speaking=true` 가 오래 안 풀림 → [speakingStuck] 으로 엔진 재시작
 */
object VoiceGuidanceHealthPolicy {

    const val OK = "OK"
    const val TTS_NOT_READY = "TTS_NOT_READY"
    const val IN_CALL = "CALL"
    const val VOLUME_ZERO = "VOLUME_ZERO"

    /** Android AudioManager 모드 상수(안드로이드 의존 없이 비교하기 위해 같은 값). */
    const val MODE_NORMAL = 0
    const val MODE_RINGTONE = 1
    const val MODE_IN_CALL = 2
    const val MODE_IN_COMMUNICATION = 3

    /** 연속 TTS 오류가 이 횟수에 닿으면 엔진을 다시 초기화한다. */
    const val ERROR_REINIT_THRESHOLD = 3
    /** TTS 재초기화 최소 간격(ms) — 무한 재시도 방지 */
    const val REINIT_COOLDOWN_MS = 60_000L
    /** speaking=true 상태가 이 시간(ms) 넘게 안 풀리면 엔진이 멈춘 것으로 본다 */
    const val SPEAKING_STUCK_MS = 25_000L

    /** 지금 발화가 막히는 이유 — `OK` 면 발화 가능. */
    fun silentReason(ttsReady: Boolean, inCall: Boolean, mediaVolume: Int, maxVolume: Int): String = when {
        !ttsReady -> TTS_NOT_READY
        inCall -> IN_CALL
        maxVolume > 0 && mediaVolume <= 0 -> VOLUME_ZERO
        else -> OK
    }

    /** 미디어(안내) 볼륨이 0인가 — 0 이면 어떤 TTS 도 들리지 않는다. */
    fun needsVolumeFix(mediaVolume: Int, maxVolume: Int): Boolean = maxVolume > 0 && mediaVolume <= 0

    /** 볼륨 0 → 들리게 올릴 값 — 최대 볼륨의 40%(최소 1). 이미 1 이상이면 그대로. */
    fun boostedVolume(original: Int, maxVolume: Int): Int {
        if (maxVolume <= 0) return original
        if (original > 0) return original
        return kotlin.math.max(1, (maxVolume * 0.4f + 0.5f).toInt()).coerceAtMost(maxVolume)
    }

    /** TTS 엔진을 다시 초기화해야 하는가 — 오류 누적 + 재시도 간격 경과. */
    fun needsReinit(consecutiveErrors: Int, msSinceLastReinit: Long): Boolean =
        consecutiveErrors >= ERROR_REINIT_THRESHOLD && msSinceLastReinit >= REINIT_COOLDOWN_MS

    /** speaking=true 가 비정상적으로 오래 유지되는가(엔진 멈춤). */
    fun speakingStuck(speaking: Boolean, speakingSinceMs: Long, nowMs: Long): Boolean =
        speaking && speakingSinceMs > 0L && nowMs - speakingSinceMs >= SPEAKING_STUCK_MS

    /**
     * 굳은 외부 VoIP 래치를 풀어야 하는가.
     *  - 이미 NORMAL 모드인데 래치만 남았거나
     *  - 우리가 잡은 것이 아닌(`ownCommunication=false`) SCO 도 꺼진(`scoOn=false`) `MODE_IN_COMMUNICATION` 이 잔류
     *    (이전 세션·음성제보 뒤 스테일)한 경우.
     */
    fun shouldClearVoipLatch(externalVoipSeen: Boolean, mode: Int, ownCommunication: Boolean, scoOn: Boolean): Boolean {
        if (!externalVoipSeen) return false
        if (mode == MODE_NORMAL) return true
        if (mode == MODE_IN_COMMUNICATION && !ownCommunication && !scoOn) return true
        return false
    }

    /** 진단 한 줄(좌표·개인정보 없음) — 로그·`[state]` 진단에 남긴다. */
    fun summary(
        reason: String,
        mediaVolume: Int,
        maxVolume: Int,
        ttsReady: Boolean,
        speaking: Boolean,
        noticePlaying: Boolean,
        errorStreak: Int,
        voipLatched: Boolean
    ): String = "voice=$reason vol=$mediaVolume/$maxVolume tts=$ttsReady speaking=$speaking notice=$noticePlaying " +
        "ttsErr=$errorStreak voipLatch=$voipLatched"
}
