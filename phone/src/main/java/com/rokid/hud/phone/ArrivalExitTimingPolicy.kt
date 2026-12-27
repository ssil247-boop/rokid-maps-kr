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
}
