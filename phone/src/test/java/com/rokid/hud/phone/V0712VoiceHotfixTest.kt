package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.71.2 (VOICE-01) 회귀 테스트 — **안경 원터치 직후 말하기 전에 `"음성을 듣지 못했습니다"`(error=7) 즉시 발생**.
 *
 * 확정 원인과 재발 방지 계약:
 *  1. 첫 시도부터 `DirectPcmRecorder`(AudioRecord)를 켜면 SpeechRecognizer 의 마이크를 빼앗아
 *     말하기 전에 `ERROR_NO_MATCH(7)` 이 난다 → **첫 시도부터 SpeechRecognizer 단독**(동시 마이크 점유 금지).
 *  2. 이전 세션·이전 recognizer 의 늦은 `onError` 가 공유 리스너로 들어오면 새 세션을 즉시 끝낸다
 *     → **세션 토큰**이 붙은 리스너로 교체하고 토큰이 다른 콜백은 전부 버린다.
 *  3. 발화 전 조기 NO_MATCH/SPEECH_TIMEOUT 은 오류를 띄우지 않고 **조용히 새 토큰·새 recognizer 로 재시도**.
 *  4. 안경 원터치 중복 전송(키 반복·연타)이 방금 시작한 듣기를 취소하지 않도록 **디바운스**.
 */
class V0712VoiceHotfixTest {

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

    // ── 1. 동시 마이크 점유 제거 ───────────────────────────────────────────
    @Test
    fun `V0712_VOICE01 첫 시도부터 SpeechRecognizer 단독 - beginListening 은 직접 녹음을 예약하지 않는다`() {
        val begin = reporter.substringAfter("private fun beginListening(sr: SpeechRecognizer)").substringBefore("private fun startAttempt(")
        assertTrue("첫 시도부터 직접 녹음 금지", begin.contains("directRecordDisabled = true"))
        assertFalse("beginListening 에서 AudioRecord 를 예약하면 안 된다", begin.contains("postDelayed(directRecordRunnable"))
        // startAttempt 의 직접 녹음 예약은 directRecordDisabled 가 false 일 때만(기본 꺼짐) — 첫 시도엔 절대 켜지지 않는다
        val attempt = reporter.substringAfter("private fun startAttempt(").substringBefore("private fun finishSession(")
        assertTrue(attempt.contains("if (!directRecordDisabled) mainHandler.postDelayed(directRecordRunnable, DIRECT_RECORD_START_DELAY_MS)"))
        assertTrue(attempt.contains("sr.setRecognitionListener(listenerFor(token))"))
        // 진단 꼬리에 STT 단독 표시
        assertTrue(reporter.contains("mic=stt_only"))
        assertTrue(reporter.contains("direct_audio=none"))
    }

    // ── 2. 세션 토큰 ──────────────────────────────────────────────────────
    @Test
    fun `V0712_VOICE01 리스너는 세션 토큰으로 구 세션 콜백을 전부 버린다`() {
        assertTrue(reporter.contains("private var sessionToken: Int = 0"))
        assertTrue(reporter.contains("private var activeToken: Int = 0"))
        assertTrue(reporter.contains("private fun listenerFor(token: Int): RecognitionListener"))
        assertTrue(reporter.contains("private fun isActiveToken(token: Int): Boolean = listening && token == activeToken"))
        // recognizer 를 만들 때마다 토큰 리스너로 교체한다(공유 listener 하나를 재사용하지 않는다)
        assertTrue(reporter.contains("created.setRecognitionListener(listenerFor(0))"))
        assertTrue(reporter.contains("sr.setRecognitionListener(listenerFor(token))"))
        val listener = reporter.substringAfter("private fun listenerFor(token: Int): RecognitionListener").substringBefore("private fun handleError(")
        // onBufferReceived · onPartialResults · onError · onResults 최소 4곳에서 토큰 검사
        assertTrue("리스너 토큰 검사 ${Regex("isActiveToken\\(token\\)").findAll(listener).count()}곳",
            Regex("isActiveToken\\(token\\)").findAll(listener).count() >= 5)
        assertTrue(listener.contains("if (!isActiveToken(token)) return@post"))
        // 모든 세션 종료(취소·결과·오류·타임아웃)에서 토큰을 올려 늦은 콜백을 무효화한다
        val finish = reporter.substringAfter("private fun finishSession()").substringBefore("private fun isActiveToken(")
        assertTrue(finish.contains("listening = false"))
        assertTrue(finish.contains("activeToken = 0"))
        assertTrue(finish.contains("sessionToken++"))
    }

    // ── 3. 발화 전 조기 error 유예 + 새 토큰 재시도 ─────────────────────────
    @Test
    fun `V0712_VOICE01 발화 전 조기 NO_MATCH 는 오류 없이 새 토큰 새 recognizer 로 조용히 재시도한다`() {
        val handle = reporter.substringAfter("private fun handleError(token: Int, error: Int)").substringBefore("private fun handleResults(")
        // v0.72 (VOICE-02): 재시도 조건은 VoiceRetryPolicy.shouldRetry — error=11·NO_MATCH·SPEECH_TIMEOUT 포함
        val retryAt = handle.indexOf("if (VoiceRetryPolicy.shouldRetry(error, attemptCount, now - sessionStartedAtMs))")
        val finalErrorAt = handle.indexOf("listener.onError(msg)")
        val returnAt = handle.indexOf("retryPending = true")
        assertTrue("재시도 분기가 존재", retryAt >= 0)
        assertTrue("재시도는 최종 오류 안내보다 먼저", retryAt < finalErrorAt)
        assertTrue("재시도는 최종 오류 안내 전에 return", returnAt in (retryAt + 1) until finalErrorAt)
        assertTrue("재시도는 새 토큰", handle.contains("val nextToken = ++sessionToken"))
        assertTrue("재시도는 새 recognizer", handle.contains("recreateRecognizer("))
        assertTrue("재시도는 시도 횟수 증가", handle.contains("val nextAttempt = attemptCount + 1"))
        // 첫 시도·재시도 최대 3회(VoiceRetryPolicy.MAX_ATTEMPTS), 오류 안내는 그 뒤 한 번
        assertTrue(reporter.contains("private const val MAX_LISTEN_ATTEMPTS = VoiceRetryPolicy.MAX_ATTEMPTS"))
        assertEquals(1, Regex("listener\\.onError\\(msg\\)").findAll(handle).count())
        // recreateRecognizer 는 새 인스턴스를 돌려준다
        assertTrue(reporter.contains("private fun recreateRecognizer(preferOnDevice: Boolean = false): SpeechRecognizer?"))
        // 말이 끝난 뒤 인식 종료 여유 1.4초 → 1.8초
        assertTrue(reporter.contains("EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, COMPLETE_SILENCE_MS"))
        assertTrue(reporter.contains("private const val COMPLETE_SILENCE_MS = 1_800L"))
    }

    @Test
    fun `V0712_VOICE01 취소는 비프 뒤 시작 예약까지 취소하고 중복 start 는 하나만 시작한다`() {
        // start(): 듣는 중·예약 중이면 중복 시작 금지, 예약은 260ms 뒤 pendingStartRunnable 하나만
        val startFn = reporter.substringAfter("fun start(settleMs: Long = 0L): Boolean {").substringBefore("private val pendingStartRunnable")
        assertTrue(startFn.contains("if (listening || pendingStart) return true"))
        assertTrue(startFn.contains("sessionToken++"))
        assertTrue(startFn.contains("pendingStart = true"))
        // v0.75 (VOICE-DUCK-01): 덕킹 정착 대기를 반영해 maxOf(START_DELAY_MS, settleMs) 뒤 start — 기본은 START_DELAY_MS
        assertTrue(startFn.contains("mainHandler.postDelayed(pendingStartRunnable, maxOf(START_DELAY_MS, settleMs))"))
        // cancel(): 예약 취소 + 토큰 무효화
        val cancelFn = reporter.substringAfter("fun cancel() {").substringBefore("private fun stopListening()")
        assertTrue(cancelFn.contains("mainHandler.removeCallbacks(pendingStartRunnable)"))
        assertTrue(cancelFn.contains("finishSession()"))
        // beginListening 은 예약 상태가 아니면 시작하지 않는다
        assertTrue(reporter.substringAfter("private fun beginListening(sr: SpeechRecognizer)").substringBefore("private fun startAttempt(").contains("if (!pendingStart) return"))
    }

    // ── 4. 원터치 디바운스(폰 서비스·안경) ─────────────────────────────────
    @Test
    fun `V0712_VOICE01 중복 원터치 트리거는 방금 시작한 듣기를 취소하지 않고 무시한다`() {
        assertTrue(service.contains("private var lastVoiceTriggerAtMs: Long = 0L"))
        assertTrue(service.contains("private val voiceTriggerDebounceMs: Long = 800L"))
        val fn = service.substringAfter("fun startVoiceFieldReport(): Boolean {").substringBefore("fun isVoiceFieldReportListening()")
        val debounceAt = fn.indexOf("if (nowMs - lastVoiceTriggerAtMs < voiceTriggerDebounceMs)")
        val cancelAt = fn.indexOf("cancelVoiceFieldReport()")
        assertTrue("디바운스 분기 존재", debounceAt >= 0)
        assertTrue("디바운스는 '듣는 중 취소' 보다 먼저", debounceAt < cancelAt)
        assertTrue("디바운스는 즉시 반환(취소 금지)", fn.substringAfter("voiceTriggerDebounceMs) {").substringBefore("lastVoiceTriggerAtMs = nowMs").contains("return true"))

        // 안경: 키 반복 무시 + 800ms 디바운스 + 로컬 STT 토큰
        assertTrue(hudActivity.contains("if (event.repeatCount > 0) return true"))
        assertTrue(hudActivity.contains("private const val VOICE_REPORT_TAP_DEBOUNCE_MS = 800L"))
        assertTrue(hudActivity.contains("if (nowMs - lastVoiceReportTapMs < VOICE_REPORT_TAP_DEBOUNCE_MS)"))
        assertTrue(hudActivity.contains("btClient.sendHudAction(ACTION_VOICE_REPORT)"))
        assertTrue(hudActivity.contains("private fun localRecognitionListenerFor(token: Int)"))
        assertTrue(hudActivity.contains("localVoiceRecognizer?.setRecognitionListener(localRecognitionListenerFor(token))"))
        assertTrue(hudActivity.contains("if (!localVoiceActive || token != localVoiceToken) return"))
    }

    // ── 5. 목적지 음성 대화(VoiceNavigator) 늦은 오류가 재청취를 걸지 않는다 ──
    @Test
    fun `V0712_VOICE01 VoiceNavigator 는 취소 뒤 늦은 onError 로 다시 듣지 않는다`() {
        assertTrue(voiceNav.contains("private var listeningToken = 0"))
        assertTrue(voiceNav.contains("private fun recognitionListenerFor(token: Int): RecognitionListener"))
        assertTrue(voiceNav.contains("sr.setRecognitionListener(recognitionListenerFor(token))"))
        val cnt = Regex("if \\(token != listeningToken \\|\\| !listening\\) return@post").findAll(voiceNav).count()
        assertEquals("onError·onResults 두 곳 모두 토큰 검사", 2, cnt)
        val stop = voiceNav.substringAfter("private fun stopListening()").substringBefore("private fun ensureRecognizer()")
        assertTrue(stop.contains("listeningToken++"))
    }

    // ── 6. 버전 ────────────────────────────────────────────────────────────
    @Test
    fun `V0712 버전 0_71_2 versionCode 77`() {
        val phone = repoFile("phone/build.gradle.kts").readText()
        val glasses = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(phone.contains("versionCode = 92"))
        assertTrue(phone.contains("versionName = \"0.86.1\""))
        assertTrue(glasses.contains("versionCode = 92"))
        assertTrue(glasses.contains("versionName = \"0.86.1\""))
    }

    // ── v0.75 (VOICE-DUCK-01) 영구 회귀: TTS 출력 중 원터치 음성 제보 ──────────
    @Test
    fun `V0712_VOICE01 TTS 출력 중 원터치 음성 제보 - 덕킹 후 재시도 대상 확장`() {
        val service = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        for (sym in listOf("duckAudioForVoiceReport()", "private fun duckAudioForVoiceReport(): Boolean",
            "uiCallback?.onVoiceReportDuck()", "warningChime.stopNow()", "speedAlertChime.stopNow()",
            "voiceNavigator?.stopSpeechNow()", "VoiceDuckPolicy.settleDelayMs(ducked)")) {
            assertTrue("TTS 중 원터치 덕킹 배선 $sym", service.contains(sym))
        }
        assertTrue("MainActivity TTS 중단 콜백", main.contains("override fun onVoiceReportDuck()"))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_AUDIO))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_RECOGNIZER_BUSY))
        // 덕킹이 듣기 시작보다 먼저
        val fn = service.substring(service.indexOf("fun startVoiceFieldReport()"), service.indexOf("fun isVoiceFieldReportListening()"))
        assertTrue(fn.indexOf("duckAudioForVoiceReport()") < fn.indexOf("reporter.start("))
    }
}
