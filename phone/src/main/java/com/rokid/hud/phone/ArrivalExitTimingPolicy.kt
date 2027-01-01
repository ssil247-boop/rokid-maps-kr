package com.rokid.hud.phone

/**
 * v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): **도착 후 안내종료 문구를 다 표출·발화한 뒤 양쪽 앱을 종료**하는 순서·대기 시간 정책 — 순수 Kotlin.
 *
 * 발니님 실주행 제보(2026-12-28 07:16): 도착은 했는데 안내종료 문구/음성이 나오기 전에 앱이 꺼지고,
 * 도착 전에 미리 안내가 끝나기도 함.
 *
 * 기존 `executeArrivalImmediateExit` 는 도착 확정 즉시 `autoExitNow` 를 보내 **안경 앱을 바로 종료**하고
 * 400ms 뒤 서비스를 정리해 **도착·안내종료 음성(약 4~6초)을 중간에 끊었다**.
 *
 * 새 순서(실주행·모의주행 공통):
 *  1. 도착 확정 → 도착 화면 표시·도착 안내 발화(기존) + `안내를 종료합니다.` 이어 읽기(기존)
 *  2. [speechGraceMs] 만큼 기다림 — 도착·안내종료 문구를 다 읽을 시간
 *  3. 안경에 `안내를 종료합니다.` 배너(autoExitText) 전송 → [BANNER_GRACE_MS] 동안 문구 표출
 *  4. `autoExitNow` 전송 → 안경 앱 `finishFromAutoExit()`
 *  5. [STOP_GRACE_MS] 뒤 스트림·서비스 정리 → 폰 앱 종료
 */
object ArrivalExitTimingPolicy {

    /** 음성 기본 여유(ms) */
    const val TTS_BASE_MS = 900L
    /** 한국어 TTS 대략 글자당 시간(ms) — BluetoothAudioRouter notice 안전장치와 같은 값 */
    const val TTS_PER_CHAR_MS = 190L
    /** TTS 가 꺼져 있어도 도착 화면을 잠깐 보여 주는 최소 유예 */
    const val MIN_SPEECH_GRACE_MS = 2_500L
    /** 너무 오래 끌지 않는 상한 */
    const val MAX_SPEECH_GRACE_MS = 10_000L
    /** TTS OFF 일 때 유예(ms) */
    const val TTS_OFF_GRACE_MS = 1_500L
    /** 안내종료 배너(`안내를 종료합니다.`)를 안경에 보여 주는 시간(ms) */
    const val BANNER_GRACE_MS = 900L
    /** 안경 종료 신호 뒤 스트림 정리까지의 틈(ms) — 기존 END_AUTO_EXIT_GRACE_MS 와 같은 값 */
    const val STOP_GRACE_MS = 400L

    /** 도착·안내종료 문구를 다 읽을 때까지 기다릴 시간(ms). */
    fun speechGraceMs(arrivalText: String?, endText: String?, ttsEnabled: Boolean): Long {
        if (!ttsEnabled) return TTS_OFF_GRACE_MS
        val chars = (arrivalText?.length ?: 0) + (endText?.length ?: 0)
        if (chars <= 0) return MIN_SPEECH_GRACE_MS
        val est = TTS_BASE_MS + chars.toLong() * TTS_PER_CHAR_MS
        return est.coerceIn(MIN_SPEECH_GRACE_MS, MAX_SPEECH_GRACE_MS)
    }

    /** 배너를 보여 준 뒤 안경 종료 신호까지의 시간(ms). */
    fun bannerShownBeforeExitMs(): Long = BANNER_GRACE_MS

    /** 안경 종료 신호 뒤 서비스 정리까지의 시간(ms). */
    fun stopGraceMs(): Long = STOP_GRACE_MS

    // ── v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): onDone 기반 종료 유예 + axX 전송 완료(flush/ack) 후 소켓 종료 ──

    /** v0.86: 발화 완료(onDone) 콜백에서 배너로 넘어가기까지의 짧은 여유(ms) */
    const val UTTERANCE_DONE_DELAY_MS = 150L
    /** v0.86: 안경 종료 ack(`auto_exit_ack`) 를 받은 뒤 서비스 정리까지의 유예(ms) */
    const val ACK_FINISH_DELAY_MS = 150L
    /** v0.86: 안내 notice 발화 id 접두사 — `안내를 종료합니다.` 발화 완료 판별에 쓴다 */
    const val NOTICE_UTTERANCE_PREFIX = "guidance_notice_"

    /**
     * v0.95 (#11 V95-ARRIVAL-EXIT-SETTING-ACK-TTS-01): **도착 종료 문구 전용** 발화 id 접두사.
     * v0.86 까지는 모든 notice(도착 안내 포함)가 `guidance_notice_` 를 써서, 도착 안내가 끝나기만 해도
     * `안내를 종료합니다.` 발화 완료로 오판했다. 이제 도착 종료 문구만 이 접두사로 구분한다.
     */
    const val ARRIVAL_END_UTTERANCE_PREFIX = "guidance_notice_arrival_end_"

    /** v0.95: 도착 종료 문구 발화 id 인가 */
    fun isArrivalEndUtterance(utteranceId: String?): Boolean =
        utteranceId != null && utteranceId.startsWith(ARRIVAL_END_UTTERANCE_PREFIX)

    /** v0.86: 이 발화 id 가 안내 notice(시작·종료·도착 종료 문장)인가. */
    fun isGuidanceNoticeUtterance(utteranceId: String?): Boolean =
        utteranceId != null && utteranceId.startsWith(NOTICE_UTTERANCE_PREFIX)

    /**
     * v0.86: **onDone 기반 종료 유예** — 도착 종료 대기 중이고, 아직 완료 처리 전이며,
     * 끝난 발화가 **도착 종료 문구(`안내를 종료합니다.`)** 이면 추정 타이머를 기다리지 않고 배너로 넘어간다.
     * (추정 시간 [speechGraceMs] 는 상한 타임아웃으로만 남는다.)
     * v0.95 (#11): `guidance_notice_` 접두사만 보던 오판을 도착 종료 전용 접두사로 좁혔다.
     */
    fun shouldFinishSpeechWaitOnUtterance(pending: Boolean, speechDone: Boolean, utteranceId: String?): Boolean =
        pending && !speechDone && isArrivalEndUtterance(utteranceId)

    /** v0.95 (#11): 도착 종료 단계가 어떤 콜백도 받지 못해도 반드시 끝내는 강제 타임아웃(ms) */
    const val HARD_TIMEOUT_MS = 20_000L

    /**
     * v0.95 (#11): 종료 단계가 오래 머물면 강제 종료해야 하는가 — 음성·ack 콜백이 유실돼도
     * 도착 안내 뒤 내비가 계속 진행되는 일을 막는다.
     */
    fun shouldForceFinish(pending: Boolean, elapsedSinceStartMs: Long): Boolean =
        pending && elapsedSinceStartMs >= HARD_TIMEOUT_MS

    fun utteranceDoneDelayMs(): Long = UTTERANCE_DONE_DELAY_MS
    fun ackFinishDelayMs(): Long = ACK_FINISH_DELAY_MS

    /**
     * v0.86: `axX` 를 flush 한 뒤 소켓을 닫아도 되는가 — 안경 ack 를 받았거나 유예([stopGraceMs])가 지났을 때.
     * (flush 자체는 txExecutor 단일 큐에서 write+flush 완료 뒤 콜백이 오므로, 이 판정은 flush 이후에만 쓰인다.)
     */
    fun shouldCloseSocket(ackReceived: Boolean, elapsedSinceFlushMs: Long): Boolean =
        ackReceived || elapsedSinceFlushMs >= STOP_GRACE_MS
}
