package com.rokid.hud.phone

/**
 * v0.72 (V072-VOICE-02): **원터치 음성 제보 재시도 정책** — 순수 규칙(JVM 단위 테스트 대상).
 *
 * 실측 증거(`Balni-navi-feedback-`, 2026-12-24 20:24~20:32 `v0.71.2` 8건): 8건 전부
 * `error=11`(`ERROR_SERVER_DISCONNECTED`) 으로 실패, 그중 7건은 `attempt=1 speechStarted=false` 로
 * 재시도조차 없이 끝났다. `v0.71.2` 는 NO_MATCH(7)·SPEECH_TIMEOUT(6) 만 조용히 재시도했다.
 *
 * 규칙:
 *  - `error=11`(서버 연결 끊김)·일시 `ERROR_NETWORK(2)`·`ERROR_NETWORK_TIMEOUT(3)`·발화 전
 *    NO_MATCH(7)·SPEECH_TIMEOUT(6) 은 **오류 안내 전에 조용히** 새 recognizer·새 세션 토큰으로 재시도.
 *  - 최대 [MAX_ATTEMPTS]회(첫 시도 포함 3회), 시도 사이 [RETRY_BACKOFF_MS] 대기.
 *  - 한 제보 세션 전체가 [MAX_SESSION_TOTAL_MS] 를 넘기면 더 시도하지 않고 오류를 알린다(무한 대기 방지).
 *  - `error=11` 이 마지막 시도까지 이어지면 그 시도는 온디바이스 인식(API 31+ · 지원 기기만)을 시도한다.
 */
object VoiceRetryPolicy {

    /** SpeechRecognizer 상수 값(Android 프레임워크와 동일) */
    const val ERR_SPEECH_TIMEOUT = 6
    const val ERR_NO_MATCH = 7
    const val ERR_NETWORK = 2
    const val ERR_NETWORK_TIMEOUT = 3
    const val ERR_SERVER_DISCONNECTED = 11
    /** v0.75 (VOICE-DUCK-01): TTS·경고음이 오디오를 쥐고 있을 때 나는 오류 — 덕킹 후 재시도 */
    const val ERR_AUDIO = 3
    const val ERR_RECOGNIZER_BUSY = 8

    /** 첫 시도 포함 최대 시도 횟수 */
    const val MAX_ATTEMPTS = 3
    /** 재시도 전 대기(ms) — 250~400ms */
    const val RETRY_BACKOFF_MS = 300L
    /** 한 제보 세션 전체 시간 상한(ms) */
    const val MAX_SESSION_TOTAL_MS = 20_000L

    fun isRetryable(error: Int): Boolean = when (error) {
        ERR_NO_MATCH, ERR_SPEECH_TIMEOUT, ERR_SERVER_DISCONNECTED, ERR_NETWORK, ERR_NETWORK_TIMEOUT,
        ERR_AUDIO, ERR_RECOGNIZER_BUSY -> true
        else -> false
    }

    /**
     * @param error 이번 시도에서 받은 SpeechRecognizer 오류 코드
     * @param attempt 지금까지 시도한 횟수(1부터)
     * @param totalElapsedMs 이번 제보 세션 시작 뒤 경과(ms)
     */
    fun shouldRetry(error: Int, attempt: Int, totalElapsedMs: Long): Boolean =
        isRetryable(error) && attempt < MAX_ATTEMPTS && totalElapsedMs < MAX_SESSION_TOTAL_MS

    /** 다음 시도(attempt+1)에서 온디바이스 인식을 시도할지 — 연속 error=11 의 마지막 시도. */
    fun preferOnDevice(error: Int, nextAttempt: Int): Boolean =
        error == ERR_SERVER_DISCONNECTED && nextAttempt >= MAX_ATTEMPTS
}
