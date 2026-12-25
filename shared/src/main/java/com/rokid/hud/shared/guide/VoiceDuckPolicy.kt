package com.rokid.hud.shared.guide

/**
 * v0.75 (v0.75-VOICE-DUCK-01): **내비 안내 음성(TTS)·경고음 출력 중 원터치 음성 제보 수신 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 사용자 실기기 제보(2026-12-25 09:16): *"안경원터치 제보시 - 내비안내음성시 나온다고 작동않는 오류 있음.
 * 내비안내음성시에도 정상적으로 음성제보받을것"*
 *
 * - 원터치 입력 즉시 진행 중인 **TTS·경고음을 중단(덕킹)** 하고 오디오 포커스·SCO 를 정리한 뒤
 *   곧바로 `SpeechRecognizer` 수신을 시작한다.
 * - TTS·경고음이 마이크·오디오 포커스를 쥐고 있어 생기는 `ERROR_AUDIO(3)`·`ERROR_RECOGNIZER_BUSY(8)`도
 *   조용히 재시도 대상에 넣는다.
 * - 순서: ① TTS 중지 → ② 경고음 중지 → ③ 오디오 포커스 반납 → ④ SCO/통화모드 해제 → ⑤ 정착 대기 → ⑥ 듣기 시작
 */
object VoiceDuckPolicy {

    /** TTS·경고음을 끊은 뒤 SpeechRecognizer 를 시작하기까지의 정착 대기(ms). */
    const val SETTLE_DELAY_MS = 320L
    /** 원터치 직후 들리는 확인음 길이(ms) — 정착 대기와 겹쳐도 된다. */
    const val DUCK_MAX_WAIT_MS = 600L

    /** SpeechRecognizer 오류 코드(Android 프레임워크와 동일). */
    const val ERR_AUDIO = 3
    const val ERR_RECOGNIZER_BUSY = 8

    /** 덕킹이 필요한 상태인가 — TTS 또는 경고음이 재생 중. */
    fun shouldDuck(ttsSpeaking: Boolean, chimePlaying: Boolean): Boolean = ttsSpeaking || chimePlaying

    /** 정착 대기 — 덕킹한 경우에만 [SETTLE_DELAY_MS], 아니면 0. */
    fun settleDelayMs(ducked: Boolean): Long = if (ducked) SETTLE_DELAY_MS else 0L

    /** 덕킹 중 추가로 조용히 재시도할 만한 오류인가(오디오 포커스·인식기 점유). */
    fun isDuckRetryable(error: Int): Boolean =
        error == ERR_AUDIO || error == ERR_RECOGNIZER_BUSY

    /** 오류가 "음성이 아직 출력 중이라" 생긴 것인지 — 재시도로 회복 가능. */
    fun isTransientAudioError(error: Int): Boolean =
        isDuckRetryable(error) || error == 6 || error == 7 || error == 11 || error == 2 || error == 3

    /** 덕킹 동작 순서(진단·테스트·문서용). */
    val DUCK_ACTIONS: List<String> = listOf(
        "STOP_TTS",
        "STOP_CHIMES",
        "ABANDON_AUDIO_FOCUS",
        "RELEASE_SCO",
        "WAIT_SETTLE",
        "START_LISTENING"
    )

    /** 안경·폰에 보여 줄 대기 문구. */
    const val LISTENING_PROMPT = "🎤 음성 제보 대기 중..."
}
