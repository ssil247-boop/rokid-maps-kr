package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.72 (V072-VOICE-02) 회귀 테스트 — `error=11`(`ERROR_SERVER_DISCONNECTED`) 재시도.
 *
 * 실측(`Balni-navi-feedback-` 2026-12-24 20:24~20:32 `v0.71.2` 8건): 8건 전부 error=11,
 * 7건은 attempt=1 speechStarted=false 로 재시도 없이 종료 → error=11 도 조용한 재시도 대상으로 포함.
 */
class V072VoiceRetryTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val reporter by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText() }
    private val service by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val voiceNav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceNavigator.kt").readText() }
    private val hudActivity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }

    // ── 1. 재시도 정책(순수) ──────────────────────────────────────────────
    @Test
    fun `V072_VOICE02 error=11 은 재시도 대상 - NO_MATCH_TIMEOUT_NETWORK 포함`() {
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_SERVER_DISCONNECTED))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_NO_MATCH))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_SPEECH_TIMEOUT))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_NETWORK))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_NETWORK_TIMEOUT))
        assertFalse(VoiceRetryPolicy.isRetryable(9))   // ERROR_INSUFFICIENT_PERMISSIONS
        assertTrue(VoiceRetryPolicy.isRetryable(8))    // v0.75 (VOICE-DUCK-01): ERROR_RECOGNIZER_BUSY 도 덕킹 후 재시도
        assertFalse(VoiceRetryPolicy.isRetryable(1))   // ERROR_NETWORK? no — 1=ERROR_NETWORK 는 아님(2)
        assertEquals(11, VoiceRetryPolicy.ERR_SERVER_DISCONNECTED)
    }

    @Test
    fun `V072_VOICE02 attempt 1 error=11 는 재시도하고 마지막 시도(3회차)는 온디바이스로 보낸다`() {
        // v0.71.2 실측: attempt=1 speechStarted=false error=11 → 재시도해야 한다
        assertTrue(VoiceRetryPolicy.shouldRetry(VoiceRetryPolicy.ERR_SERVER_DISCONNECTED, 1, 500L))
        assertTrue(VoiceRetryPolicy.shouldRetry(VoiceRetryPolicy.ERR_SERVER_DISCONNECTED, 2, 1_500L))
        // 최대 3회(첫 시도 포함) — 3회차 뒤에는 재시도하지 않는다
        assertFalse(VoiceRetryPolicy.shouldRetry(VoiceRetryPolicy.ERR_SERVER_DISCONNECTED, 3, 2_000L))
        assertEquals(3, VoiceRetryPolicy.MAX_ATTEMPTS)
        // 세션 전체 상한을 넘기면 재시도하지 않는다
        assertFalse(VoiceRetryPolicy.shouldRetry(VoiceRetryPolicy.ERR_SERVER_DISCONNECTED, 1, VoiceRetryPolicy.MAX_SESSION_TOTAL_MS))
        // 백오프 250~400ms
        assertTrue(VoiceRetryPolicy.RETRY_BACKOFF_MS in 250L..400L)
        // error=11 이 마지막 시도까지 이어지면 온디바이스 인식 시도
        assertTrue(VoiceRetryPolicy.preferOnDevice(VoiceRetryPolicy.ERR_SERVER_DISCONNECTED, VoiceRetryPolicy.MAX_ATTEMPTS))
        assertFalse(VoiceRetryPolicy.preferOnDevice(VoiceRetryPolicy.ERR_SERVER_DISCONNECTED, 2))
        assertFalse(VoiceRetryPolicy.preferOnDevice(VoiceRetryPolicy.ERR_NO_MATCH, VoiceRetryPolicy.MAX_ATTEMPTS))
    }

    // ── 2. VoiceFieldReporter 재시도 배선 ─────────────────────────────────
    @Test
    fun `V072_VOICE02 VoiceFieldReporter 는 error=11 을 새 토큰 새 recognizer 백오프 재시도로 처리한다`() {
        assertTrue(reporter.contains("private const val MAX_LISTEN_ATTEMPTS = VoiceRetryPolicy.MAX_ATTEMPTS"))
        val handle = reporter.substringAfter("private fun handleError(token: Int, error: Int)").substringBefore("private fun finishTerminalError(")
        // 오류 코드 이력 + 정책 판정
        assertTrue(handle.contains("errorHistory.add(error)"))
        assertTrue(handle.contains("if (VoiceRetryPolicy.shouldRetry(error, attemptCount, now - sessionStartedAtMs))"))
        // 재시도: 새 토큰 → 새 recognizer(온디바이스 폴백 포함) → 백오프 뒤 재시도
        assertTrue(handle.contains("val nextToken = ++sessionToken"))
        assertTrue(handle.contains("val sr = recreateRecognizer(VoiceRetryPolicy.preferOnDevice(error, nextAttempt))"))
        assertTrue(handle.contains("mainHandler.postDelayed(retryRunnable, VoiceRetryPolicy.RETRY_BACKOFF_MS)"))
        // 최종 오류 안내는 재시도 분기 뒤에만 있다
        val retryAt = handle.indexOf("if (VoiceRetryPolicy.shouldRetry")
        val terminalAt = handle.indexOf("finishTerminalError(error, elapsed, noSpeechError)")
        assertTrue(retryAt in 0 until terminalAt)
        assertTrue(handle.contains("retryPending = true"))
        assertTrue(handle.contains("retryToken = nextToken"))
        assertTrue(handle.contains("retryAttempt = nextAttempt"))
        // 백오프 뒤 새 토큰으로 startAttempt — 늦은 옛 토큰 콜백은 isActiveToken 에서 버려진다
        val retryRun = reporter.substringAfter("private val retryRunnable = Runnable {").substringBefore("private fun audioNote(")
        assertTrue(retryRun.contains("if (!listening || retryToken != activeToken) return@Runnable"))
        assertTrue(retryRun.contains("startAttempt(sr, retryToken, retryAttempt)"))
        // 온디바이스 인식 폴백은 API 31+ · isOnDeviceRecognitionAvailable 가드
        assertTrue(reporter.contains("Build.VERSION.SDK_INT >= Build.VERSION_CODES.S"))
        assertTrue(reporter.contains("SpeechRecognizer.isOnDeviceRecognitionAvailable(context)"))
        assertTrue(reporter.contains("SpeechRecognizer.createOnDeviceSpeechRecognizer(context.applicationContext)"))
        // 피드백 note 진단: attempts=… errs=…
        assertTrue(reporter.contains("note = \"error=\$error \$msg attempts=\$attemptCount errs=\${errsText()} speechStarted=\$speechStarted\""))
        assertTrue(reporter.contains("note = \"timeout attempts=\$attempts errs=\${errsText()}\""))
        assertTrue(reporter.contains("private fun errsText(): String ="))
        // 취소·해제는 백오프 예약까지 취소
        val cancelFn = reporter.substringAfter("fun cancel() {").substringBefore("private fun stopListening()")
        assertTrue(cancelFn.contains("mainHandler.removeCallbacks(retryRunnable)"))
        assertTrue(cancelFn.contains("retryPending = false"))
    }

    @Test
    fun `V072_VOICE02 VoiceNavigator 와 안경 로컬 STT 도 error=11 에 recognizer 를 새로 만든다`() {
        assertTrue(voiceNav.contains("private fun recreateRecognizer()"))
        assertTrue(voiceNav.contains("error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED"))
        assertTrue(voiceNav.contains("recreateRecognizer()"))
        // 안경 로컬 STT: 1회 조용히 재시도(새 recognizer)
        assertTrue(hudActivity.contains("private var localVoiceRetries = 0"))
        assertTrue(hudActivity.contains("private val localVoiceRetryRunnable = Runnable"))
        assertTrue(hudActivity.contains("startLocalVoiceReport(isRetry = true)"))
        assertTrue(hudActivity.contains("error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED"))
        assertTrue(hudActivity.contains("mainHandler.postDelayed(localVoiceRetryRunnable, 300L)"))
    }

    @Test
    fun `V072_VOICE02 v0712 영구 규칙 유지 - STT 단독 마이크·토큰 리스너`() {
        assertTrue(reporter.contains("directRecordDisabled = true"))
        assertTrue(reporter.contains("private fun isActiveToken(token: Int): Boolean = listening && token == activeToken"))
        assertTrue(reporter.contains("private fun listenerFor(token: Int): RecognitionListener"))
        assertTrue(reporter.contains("mic=stt_only"))
        assertTrue(service.contains("private val voiceTriggerDebounceMs: Long = 800L"))
    }

    // ── v0.75 (VOICE-DUCK-01) 영구 회귀: TTS 출력 중 원터치 케이스 ──────────────
    @Test
    fun `V072_VOICE02 TTS·경고음 출력 중 원터치 - ERROR_AUDIO 와 ERROR_RECOGNIZER_BUSY 도 조용히 재시도한다`() {
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_AUDIO))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_RECOGNIZER_BUSY))
        assertTrue(VoiceRetryPolicy.shouldRetry(VoiceRetryPolicy.ERR_AUDIO, attempt = 1, totalElapsedMs = 500L))
        assertTrue(VoiceRetryPolicy.shouldRetry(VoiceRetryPolicy.ERR_RECOGNIZER_BUSY, attempt = 2, totalElapsedMs = 500L))
        // VoiceFieldReporter 는 덕킹 정착 대기(settleMs)를 받아 maxOf(START_DELAY_MS, settleMs) 뒤 듣는다
        assertTrue(reporter.contains("fun start(settleMs: Long = 0L): Boolean"))
        assertTrue(reporter.contains("maxOf(START_DELAY_MS, settleMs)"))
        // 서비스가 원터치 시 덕킹 → 정착 대기를 넘긴다
        assertTrue(service.contains("val ducked = duckAudioForVoiceReport()"))
        assertTrue(service.contains("VoiceDuckPolicy.settleDelayMs(ducked)"))
    }
}
