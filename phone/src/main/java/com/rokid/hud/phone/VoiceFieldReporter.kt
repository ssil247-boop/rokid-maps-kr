package com.rokid.hud.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * v3.9: **안경테 1회 터치 → 음성 제보·보정** 듣기 담당.
 *
 * - 짧은 비프([ToneGenerator]) 뒤 Android `SpeechRecognizer`(ko-KR)로 한 문장을 듣는다.
 * - 인식 결과 문장을 [Listener.onResult] 로 넘기면 서비스가 [VoiceFieldReportParser] 로 해석한다(즉시 반영).
 * - v6.2 (사용자 지시 3): 즉시 반영 여부와 무관하게 **모든 음성 시도**를 피드백으로 보관한다.
 *   · STT 텍스트 + 메타 JSON(좌표·속도·제한속도·도로·상태·로그) → `filesDir/fieldreports/feedback_{ts}.json`
 *   · SpeechRecognizer 가 원시 PCM(`onBufferReceived`)을 주면 `.m4a` 로 인코딩해 함께 저장
 *   · ⚙️ 설정에 비공개 GitHub 저장소(`owner/repo`)·토큰이 있으면 `feedback/` 폴더로 자동 업로드
 * - v0.71.2 (VOICE-01): **SpeechRecognizer 단독 마이크** + **세션 토큰** —
 *   동시 AudioRecord(직접 녹음)가 인식기 마이크를 빼앗아 말하기 전에 `error=7`(NO_MATCH)이 나오던 문제와,
 *   이전 세션·이전 recognizer 의 늦은 `onError` 가 새 세션을 즉시 끝내던 문제를 막는다.
 */
class VoiceFieldReporter(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onResult(text: String)
        fun onError(message: String)
    }

    companion object {
        private const val TAG = "VoiceFieldReporter"
        private const val MAX_LISTEN_MS = 12_000L
        /** v6.2: 저장할 원시 PCM 상한(16kHz mono 16-bit × 10초) */
        private const val MAX_PCM_BYTES = 16_000 * 2 * 10
        /** v6.4: SpeechRecognizer 가 PCM 을 안 준 기기를 감지한 뒤 직접 녹음을 시작할 때까지의 지연(ms) */
        private const val DIRECT_RECORD_START_DELAY_MS = 700L
        /** v6.4: 이 시간 안에 onBufferReceived 가 이만큼도 안 주면 직접 녹음 폴백을 켠다 */
        private const val DIRECT_RECORD_MIN_PCM_BYTES = 3_200
        /** v0.71.2 (VOICE-01): 비프 뒤 듣기 시작까지의 지연(ms) */
        private const val START_DELAY_MS = 260L
        /** v0.71.2 (VOICE-01) → v0.72 (VOICE-02): 오류 없이 조용히 다시 듣는 최대 시도 횟수(첫 시도 포함 3회) */
        private const val MAX_LISTEN_ATTEMPTS = VoiceRetryPolicy.MAX_ATTEMPTS
        /** v0.71.2 (VOICE-01): 발화가 끝난 뒤 인식 종료까지의 여유(ms) — 1.4초 → 1.8초 */
        private const val COMPLETE_SILENCE_MS = 1_800L
        private const val POSSIBLY_COMPLETE_SILENCE_MS = 1_800L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var tone: ToneGenerator? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var ownSco = false

    /** v6.2: 서비스가 채워 주는 피드백 메타(좌표·속도·제한속도·도로·모드 등). */
    var metaProvider: (() -> VoiceFeedbackMeta)? = null
    /** v6.2: 최근 로그 꼬리(CrashRecorder/주행 로그) 제공자. */
    var logTailProvider: (() -> String)? = null
    val uploader = VoiceFeedbackUploader(context)
    /** v6.2: 마지막으로 저장한 피드백 JSON 파일(테스트·진단용). */
    @Volatile var lastFeedbackFile: File? = null
        private set

    private var pcmBuffer: ByteArrayOutputStream? = null
    /** v6.4 지시 3: SpeechRecognizer 가 원시 PCM 을 주지 않는 기기용 직접 녹음 폴백 */
    private var directRecorder: DirectPcmRecorder? = null
    /** v6.8: 부분 인식 결과 — 최종 결과가 NO_MATCH 로 끝나도 부분 결과가 있으면 그걸 쓴다 */
    private var partialText: String = ""
    /** v6.8: NO_MATCH 시 한 번 더 듣는다 */
    private var retryUsed: Boolean = false
    /** v0.71 (FB-04): 재시도 중에는 직접 녹음을 멈춘다 — AudioRecord 와 SpeechRecognizer 동시 캡처가
     *  STT 를 무음(NO_MATCH, error=7)으로 만들 수 있어 재시도는 마이크를 STT 단독으로 쓴다. */
    private var directRecordDisabled: Boolean = false
    /** v0.71 (FB-04): 재시도 때 멈춘 직접 녹음 PCM 보관 — 재시도도 실패하면 이 오디오를 저장한다 */
    private var retainedPcm: ByteArray? = null
    /** v0.71 (FB-04): 마이크 권한 상태(진단용) */
    private var permissionGranted: Boolean = true

    // ── v0.71.2 (VOICE-01): 세션 토큰 ─────────────────────────────────────────
    /** 시도(recognizer 세션)마다 하나씩 증가한다. 이 값과 다른 토큰이 붙은 콜백은 전부 버린다. */
    private var sessionToken: Int = 0
    /** 지금 듣고 있는 세션 토큰 (0 = 없음) */
    private var activeToken: Int = 0
    /** 비프 뒤 beginListening 예약 상태(디바운스) */
    private var pendingStart: Boolean = false
    /** 이번 제보에서 시도한 횟수 (1..MAX_LISTEN_ATTEMPTS) */
    private var attemptCount: Int = 0
    /** 이번 시도에서 발화가 시작됐는지 (진단용) */
    private var speechStarted: Boolean = false
    /** 이번 시도 시작 시각 (elapsedRealtime, 진단용) */
    private var attemptStartedAtMs: Long = 0L
    /** v0.72 (VOICE-02): 이번 제보 세션 시작 시각(elapsedRealtime) — 전체 재시도 시간 상한 판정 */
    private var sessionStartedAtMs: Long = 0L
    /** v0.72 (VOICE-02): 시도마다 받은 오류 코드 이력 — 피드백 note `errs=7,11` 진단용 */
    private val errorHistory = ArrayList<Int>()
    /** v0.72 (VOICE-02): 오류 뒤 백오프 대기 중인 재시도 상태 */
    private var retryPending: Boolean = false
    private var retryToken: Int = 0
    private var retryAttempt: Int = 0
    /** v0.72 (VOICE-02): 지금 recognizer 가 온디바이스 인식기인지 */
    private var recognizerOnDevice: Boolean = false

    private val directRecordRunnable = Runnable {
        if (!listening) return@Runnable
        if (directRecordDisabled) return@Runnable
        if ((pcmBuffer?.size() ?: 0) >= DIRECT_RECORD_MIN_PCM_BYTES) return@Runnable
        try {
            val rec = DirectPcmRecorder()
            if (rec.start()) {
                directRecorder = rec
                Log.i(TAG, "onBufferReceived PCM 없음 — AudioRecord 직접 녹음 폴백 시작")
            }
        } catch (e: Exception) {
            Log.w(TAG, "직접 녹음 폴백 시작 실패: ${e.message}")
        }
    }

    /** v6.4: 직접 녹음을 멈추고 얻은 PCM(16kHz mono 16-bit)을 돌려준다. 없으면 null. */
    private fun stopDirectRecorder(): ByteArray? {
        val rec = directRecorder ?: return null
        directRecorder = null
        return try {
            val pcm = rec.stop()
            if (pcm != null && pcm.size >= DIRECT_RECORD_MIN_PCM_BYTES) pcm else null
        } catch (_: Exception) { null }
    }

    val isListening: Boolean get() = listening

    /**
     * 비프 후 듣기 시작. 사용할 수 없으면 false.
     * @param settleMs v0.75 (VOICE-DUCK-01): TTS·경고음을 덕킹한 뒤 정착 대기(ms) — 기본 [START_DELAY_MS] 와 큰 값 사용
     */
    fun start(settleMs: Long = 0L): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { start(settleMs) }
            return true
        }
        // v0.71.2 (VOICE-01): 이미 듣는 중이거나 비프 뒤 시작 예약이 있으면 중복 시작하지 않는다(디바운스)
        if (listening || pendingStart) return true
        // v0.71 (FB-04): 마이크 권한 사전 점검 — 권한이 없으면 error=7(무음) 대신 원인을 바로 알린다
        permissionGranted = try {
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) { true }
        if (!permissionGranted) {
            listener.onError("마이크 권한이 필요합니다")
            return false
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onError("음성 인식을 사용할 수 없습니다")
            return false
        }
        // v0.72 (VOICE-02): 새 제보 세션 — 오류 이력·시간 상한 초기화, 지난 세션이 온디바이스 인식기였다면 기본 인식기로 복귀
        sessionStartedAtMs = SystemClock.elapsedRealtime()
        errorHistory.clear()
        retryPending = false
        mainHandler.removeCallbacks(retryRunnable)
        if (recognizerOnDevice) {
            try { recognizer?.cancel() } catch (_: Exception) {}
            try { recognizer?.destroy() } catch (_: Exception) {}
            recognizer = null
            recognizerOnDevice = false
        }
        ensureRecognizer() ?: run {
            listener.onError("음성 인식을 준비하지 못했습니다")
            return false
        }
        // 안내음 — 짧은 비프 뒤에 듣기 시작
        try {
            if (tone == null) tone = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 120)
        } catch (_: Exception) {
        }
        // v0.71.2 (VOICE-01): 새 세션 토큰 — 이전 세션·이전 recognizer 의 늦은 콜백을 여기서 무효화한다
        sessionToken++
        pendingStart = true
        mainHandler.removeCallbacks(pendingStartRunnable)
        mainHandler.postDelayed(pendingStartRunnable, maxOf(START_DELAY_MS, settleMs))
        return true
    }

    private val pendingStartRunnable = Runnable {
        if (!pendingStart) return@Runnable
        val sr = recognizer ?: ensureRecognizer()
        if (sr == null) {
            pendingStart = false
            listener.onError("음성 인식을 준비하지 못했습니다")
            return@Runnable
        }
        beginListening(sr)
    }

    private fun buildRecognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        // v6.8: 부분 인식 결과를 받아 최종 결과가 NO_MATCH 여도 문장을 건진다
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        // v0.71.2 (VOICE-01): 말이 끝난 뒤 인식 종료까지 1.8초 여유 — 짧은 침묵에 말 중간에 끊기지 않게
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, COMPLETE_SILENCE_MS)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, POSSIBLY_COMPLETE_SILENCE_MS)
    }

    /** v0.71.2 (VOICE-01): 비프 뒤 첫 시도 — SpeechRecognizer 단독으로 마이크를 쓴다. */
    private fun beginListening(sr: SpeechRecognizer) {
        if (listening) return
        if (!pendingStart) return
        pendingStart = false
        partialText = ""
        retryUsed = false
        retainedPcm = null
        // v0.71.2 (VOICE-01): **동시 마이크 점유 제거** — 첫 시도부터 직접 녹음(DirectPcmRecorder)을 켜지 않는다.
        //   v6.4~v0.71 은 onBufferReceived 가 없는 기기(대부분)에서 +0.7초 뒤 AudioRecord 를 켰는데,
        //   그 AudioRecord 가 SpeechRecognizer 의 마이크를 빼앗아(또는 서로 무음이 되어) 사용자가 말하기도 전에
        //   error=7(NO_MATCH) 이 났다(실기기 피드백: direct_audio 에 음성이 잡힌 그 시도가 error=7).
        directRecordDisabled = true
        startAttempt(sr, sessionToken, attempt = 1)
    }

    /** v0.71.2 (VOICE-01): 한 번의 듣기 시도 — 토큰이 붙은 새 리스너로 교체하고 startListening. */
    private fun startAttempt(sr: SpeechRecognizer, token: Int, attempt: Int) {
        listening = true
        activeToken = token
        attemptCount = attempt
        speechStarted = false
        attemptStartedAtMs = SystemClock.elapsedRealtime()
        pcmBuffer = ByteArrayOutputStream()
        // 새 리스너 객체에 토큰을 붙인다 — 이전 recognizer·이전 세션의 늦은 콜백은 토큰이 달라 전부 버린다
        sr.setRecognitionListener(listenerFor(token))
        try {
            sr.startListening(buildRecognizerIntent())
        } catch (e: Exception) {
            finishSession()
            stopSco()
            Log.w(TAG, "음성 제보 인식 시작 실패: ${e.message}")
            listener.onError("음성 인식을 시작하지 못했습니다")
            return
        }
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, MAX_LISTEN_MS)
        // v6.4: onBufferReceived 가 오지 않는 엔진이면 직접 녹음으로 .m4a 를 확보한다
        // v0.71.2 (VOICE-01): 동시 마이크 점유 금지 — directRecordDisabled=true 라 아래 예약은 켜지지 않는다
        mainHandler.removeCallbacks(directRecordRunnable)
        if (!directRecordDisabled) mainHandler.postDelayed(directRecordRunnable, DIRECT_RECORD_START_DELAY_MS)
    }

    /** v0.71.2 (VOICE-01): 듣기 상태를 끝내고 토큰을 올려 지금까지의 콜백을 모두 무효화한다. */
    private fun finishSession() {
        listening = false
        activeToken = 0
        pendingStart = false
        sessionToken++
    }

    private fun isActiveToken(token: Int): Boolean = listening && token == activeToken

    /** v0.71 (FB-04): 직접 녹음을 멈추고 PCM 을 돌려준다 — 없으면 재시도 전에 보관해 둔 PCM. */
    private fun finishDirectPcm(): ByteArray? {
        val fresh = stopDirectRecorder()
        if (fresh != null) return fresh
        val kept = retainedPcm
        retainedPcm = null
        return kept
    }

    /** v0.71 (FB-04) → v0.72 (VOICE-02): SpeechRecognizer 를 새 인스턴스로 다시 만든다.
     *  옛 인스턴스의 늦은 콜백은 옛 토큰 리스너로 오므로 새 세션에 닿지 못한다.
     *  [preferOnDevice] 가 참이고 API 31+ · 온디바이스 인식이 가능한 기기면 온디바이스 인식기를 만든다
     *  (연속 error=11 서버 연결 끊김의 마지막 시도 — 서버를 거치지 않는 안전한 폴백). */
    private fun recreateRecognizer(preferOnDevice: Boolean = false): SpeechRecognizer? {
        val old = recognizer
        recognizer = null
        try { old?.cancel() } catch (_: Exception) {}
        try { old?.destroy() } catch (_: Exception) {}
        return createRecognizer(preferOnDevice)
    }

    /** 새 recognizer 생성 — 기본 인식기 또는(가능하면) 온디바이스 인식기. */
    private fun createRecognizer(preferOnDevice: Boolean): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return null
        var created: SpeechRecognizer? = null
        var onDevice = false
        if (preferOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                    created = SpeechRecognizer.createOnDeviceSpeechRecognizer(context.applicationContext)
                    onDevice = created != null
                }
            } catch (e: Exception) {
                Log.w(TAG, "온디바이스 recognizer 생성 실패: ${e.message}")
                created = null
                onDevice = false
            }
        }
        if (created == null) {
            created = try {
                SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer 생성 실패: ${e.message}")
                null
            }
            onDevice = false
        }
        if (created != null) {
            recognizerOnDevice = onDevice
            try { created.setRecognitionListener(listenerFor(0)) } catch (_: Exception) {}
        }
        return created
    }

    /** v0.72 (VOICE-02): 오류 코드 이력 → `7,11` (없으면 `-`) */
    private fun errsText(): String =
        if (errorHistory.isEmpty()) "-" else errorHistory.joinToString(",")

    /** v0.72 (VOICE-02): 백오프 뒤 새 토큰으로 다음 시도 시작(재시도 예약). */
    private val retryRunnable = Runnable {
        if (!retryPending) return@Runnable
        retryPending = false
        if (!listening || retryToken != activeToken) return@Runnable
        val sr = recognizer ?: ensureRecognizer()
        if (sr == null) {
            finishTerminalError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, 0L, noSpeechError = false)
            return@Runnable
        }
        startAttempt(sr, retryToken, retryAttempt)
    }

    /** v0.71 (FB-04): 피드백 note 에 붙이는 오디오 입력 진단 한 줄(소스·샘플레이트·권한·RMS·무음). */
    private fun audioNote(pcm: ByteArray?): String =
        VoiceAudioCheck.describe(
            pcm,
            source = if (pcm == null) "STT_ONLY" else "VOICE_RECOGNITION+MIC",
            permissionGranted = permissionGranted
        )

    /** `direct_audio=…B audio_src=…` 꼬리 한 벌. */
    private fun audioSuffix(pcm: ByteArray?): String =
        (if (pcm != null) " direct_audio=${pcm.size}B" else " direct_audio=none") + " " + audioNote(pcm) + " mic=stt_only"

    /** v6.8: 인식 후보 목록을 최종 처리 — 명령으로 읽히는 후보 우선, 없으면 첫 후보를 기록·전달. */
    private fun completeWithCandidates(texts: List<String>, directPcm: ByteArray?) {
        val candidates = texts.map { it.trim() }.filter { it.isNotBlank() }
        val parsedKnown = candidates.firstOrNull {
            VoiceFieldReportParser.parse(it) !is FieldReportCommand.Unknown
        }
        val best = parsedKnown ?: candidates.firstOrNull().orEmpty()
        if (best.isBlank()) {
            saveFeedback(
                sttText = "", command = "Unknown", applied = false,
                note = "blank result attempts=$attemptCount errs=${errsText()}" + audioSuffix(directPcm),
                directPcm = directPcm
            )
            listener.onError("음성을 듣지 못했습니다")
        } else {
            Log.i(TAG, "음성 제보 인식: $best")
            val cmd = VoiceFieldReportParser.parse(best)
            // v0.71 (FB-03): 미지원 전환 발화("일어로 바꿔")는 Unknown 과 구분해 기록만 한다(applied=false)
            val unsupportedSwitch = cmd as? FieldReportCommand.UnsupportedSwitch
            val unknown = cmd is FieldReportCommand.Unknown
            val commandName = if (unknown) "Unknown" else cmd.javaClass.simpleName
            // v0.96 (#5 `v0.96-CANCEL-COMMAND-NOT-FEEDBACK-01`): "안내 종료"·"내비 종료" 같은 **길안내 종료 명령**은
            //   버그·개선 음성제보가 아니므로 GitHub feedback/ 업로드(로컬 저장) 대상에서 뺀다 — 실행만 한다.
            val appliedNow = !unknown && unsupportedSwitch == null
            // v0.96 (#5): 길안내 종료·제한속도 변경·카메라 등록/삭제처럼 **명령으로 정상 파싱·적용된 발화**는
            //   음성제보가 아니다 — 기기 안에서 즉시 실행만 하고 GitHub feedback/ 업로드 대상에서 뺀다.
            if (VoiceCancelFeedbackPolicy.shouldRecord(commandName, applied = appliedNow)) {
                saveFeedback(
                    sttText = best,
                    command = commandName,
                    applied = appliedNow,
                    note = when {
                        unsupportedSwitch != null -> "unsupported_switch:${unsupportedSwitch.kind}"
                        unknown -> "recorded_only"
                        else -> ""
                    },
                    directPcm = directPcm
                )
            } else {
                Log.i(TAG, "길안내 종료 명령($commandName) — 음성제보 저장·업로드 제외: $best")
            }
            listener.onResult(best)
        }
    }

    private val timeoutRunnable = Runnable {
        if (!listening) return@Runnable
        val attempts = attemptCount
        finishSession()
        mainHandler.removeCallbacks(directRecordRunnable)
        try { recognizer?.cancel() } catch (_: Exception) {}
        stopSco()
        val directPcm = finishDirectPcm()
        if (partialText.isNotBlank()) {
            // v6.8: 최종 결과가 오기 전 타임아웃이어도 부분 인식 문장이 있으면 그걸 처리한다
            completeWithCandidates(listOf(partialText), directPcm)
            return@Runnable
        }
        saveFeedback(
            sttText = "", command = "Unknown", applied = false,
            note = "timeout attempts=$attempts errs=${errsText()}" + audioSuffix(directPcm),
            directPcm = directPcm
        )
        listener.onError("음성을 듣지 못했습니다")
    }

    /** 안경 재터치·중지 — 듣기를 취소한다(비프 뒤 시작 예약·재시도 백오프까지 함께 취소). */
    fun cancel() {
        mainHandler.removeCallbacks(pendingStartRunnable)
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(directRecordRunnable)
        mainHandler.removeCallbacks(retryRunnable)
        retryPending = false
        stopListening()   // 듣는 중이면 recognizer.cancel()·SCO 해제까지
        finishSession()   // 예약된 시작(비프 260ms 창)과 늦은 콜백을 무효화
    }

    private fun stopListening() {
        if (!listening) return
        retryPending = false
        mainHandler.removeCallbacks(retryRunnable)
        finishSession()
        try { recognizer?.cancel() } catch (_: Exception) {}
        stopDirectRecorder()
        stopSco()
    }

    fun release() {
        mainHandler.removeCallbacks(pendingStartRunnable)
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(directRecordRunnable)
        mainHandler.removeCallbacks(retryRunnable)
        retryPending = false
        stopListening()
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        try { tone?.release() } catch (_: Exception) {}
        tone = null
        try { uploader.shutdown() } catch (_: Exception) {}
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return null
        if (recognizer == null) recognizer = createRecognizer(preferOnDevice = false)
        return recognizer
    }

    /** v0.71.2 (VOICE-01): 세션 토큰이 붙은 리스너 — 토큰이 현재 세션이 아니면 어떤 콜백도 처리하지 않는다. */
    private fun listenerFor(token: Int): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {
            if (isActiveToken(token)) speechStarted = true
        }
        override fun onRmsChanged(rmsdB: Float) {
            if (rmsdB > 1f && isActiveToken(token)) speechStarted = true
        }

        /** v6.2: 엔진이 원시 오디오 버퍼를 넘겨 주면 모아 둔다(안 되면 오디오 없이 텍스트·메타만 저장). */
        override fun onBufferReceived(buffer: ByteArray?) {
            if (!isActiveToken(token)) return
            val b = buffer ?: return
            val out = pcmBuffer ?: return
            val remain = MAX_PCM_BYTES - out.size()
            if (remain <= 0) return
            try {
                out.write(b, 0, minOf(remain, b.size))
            } catch (_: Exception) {}
        }

        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) {
            if (!isActiveToken(token)) return
            // v6.8: 부분 인식 문장 보관 — 최종 결과(NO_MATCH) 실패 시에도 이 문장으로 제보를 반영한다
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
            if (t.isNotBlank()) partialText = t
        }

        override fun onError(error: Int) {
            mainHandler.post {
                if (!isActiveToken(token)) return@post
                handleError(token, error)
            }
        }

        override fun onResults(results: Bundle?) {
            mainHandler.post {
                if (!isActiveToken(token)) return@post
                handleResults(results)
            }
        }
    }

    /**
     * v0.71.2 (VOICE-01) → v0.72 (VOICE-02): 인식 오류.
     * 발화 전 조기 NO_MATCH/SPEECH_TIMEOUT 뿐 아니라 **`error=11`(서버 연결 끊김)·일시 네트워크 오류**도
     * 오류를 띄우지 않고 새 토큰·새 recognizer 로 [VoiceRetryPolicy.RETRY_BACKOFF_MS] 뒤 조용히 재시도한다.
     */
    private fun handleError(token: Int, error: Int) {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - attemptStartedAtMs
        errorHistory.add(error)
        val noSpeechError = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        // v0.72 (VOICE-02): error=11(ERROR_SERVER_DISCONNECTED) 포함 일시 오류는 오류 안내 전에 조용히 재시도
        //   — 새 토큰 + 새 recognizer(연속 error=11 마지막 시도는 온디바이스 인식) + 마이크 STT 단독.
        //   첫 시도의 늦은 콜백(옛 토큰)은 isActiveToken 에서 이미 걸러진다.
        if (VoiceRetryPolicy.shouldRetry(error, attemptCount, now - sessionStartedAtMs)) {
            retryUsed = true
            Log.i(TAG, "음성 제보 재시도 — error=$error elapsed=${elapsed}ms attempt=$attemptCount speechStarted=$speechStarted errs=${errsText()}")
            // 사용자가 아직 말하기 전에 끊긴 것이므로 오류 안내(onError) 없이 조용히 다시 듣는다
            retainedPcm = stopDirectRecorder() ?: retainedPcm
            directRecordDisabled = true
            mainHandler.removeCallbacks(directRecordRunnable)
            mainHandler.removeCallbacks(timeoutRunnable)
            val nextToken = ++sessionToken
            activeToken = nextToken
            val nextAttempt = attemptCount + 1
            val sr = recreateRecognizer(VoiceRetryPolicy.preferOnDevice(error, nextAttempt))
            if (sr != null) {
                retryPending = true
                retryToken = nextToken
                retryAttempt = nextAttempt
                mainHandler.removeCallbacks(retryRunnable)
                mainHandler.postDelayed(retryRunnable, VoiceRetryPolicy.RETRY_BACKOFF_MS)
                return
            }
            Log.w(TAG, "음성 제보 재시도 실패 — recognizer 재생성 불가")
        }
        finishTerminalError(error, elapsed, noSpeechError)
    }

    /** v0.72 (VOICE-02): 재시도를 모두 쓰거나 재시도 불가한 오류일 때의 최종 실패 처리. */
    private fun finishTerminalError(error: Int, elapsed: Long, noSpeechError: Boolean) {
        finishSession()
        retryPending = false
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(directRecordRunnable)
        mainHandler.removeCallbacks(retryRunnable)
        stopSco()
        val directPcm = finishDirectPcm()
        Log.w(TAG, "음성 제보 인식 오류: $error elapsed=${elapsed}ms attempts=$attemptCount speechStarted=$speechStarted errs=${errsText()}")
        if (noSpeechError && partialText.isNotBlank()) {
            completeWithCandidates(listOf(partialText), directPcm)
            return
        }
        val msg = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "음성을 듣지 못했습니다"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한이 필요합니다"
            else -> "음성 인식을 하지 못했습니다"
        }
        saveFeedback(
            sttText = "", command = "Unknown", applied = false,
            note = "error=$error $msg attempts=$attemptCount errs=${errsText()} speechStarted=$speechStarted" + audioSuffix(directPcm),
            directPcm = directPcm
        )
        listener.onError(msg)
    }

    /** v0.71.2 (VOICE-01): 최종 결과 처리 — 세션을 끝내고 후보 문장을 반영한다. */
    private fun handleResults(results: Bundle?) {
        finishSession()
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(directRecordRunnable)
        stopSco()
        val directPcm = finishDirectPcm()
        val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
        // v6.7 (2): STT 후보가 여러 개면 해석 가능한(제한속도·이동식 카메라·차선·도로알림…) 후보를 먼저 고른다.
        // v6.8: 최종 결과가 비면 부분 인식 문장으로 폴백한다.
        if (texts.none { it.isNotBlank() } && partialText.isNotBlank()) {
            completeWithCandidates(listOf(partialText), directPcm)
            return
        }
        completeWithCandidates(texts, directPcm)
    }

    /**
     * v6.2 → v6.4: 피드백 패키지(.m4a + JSON)를 배경 스레드에서 인코딩·로컬 저장한다(메인 스레드 ANR 방지).
     * v6.4 지시 3: 올리는 건 여기서 하지 않는다 — 주행 중에는 로컬에만 쌓아 두고
     *   내비가 끝났을 때 [FeedbackUploadScheduler] WorkManager 가 한 번에 올린다.
     */
    fun saveFeedback(
        sttText: String,
        command: String,
        applied: Boolean,
        note: String,
        directPcm: ByteArray? = null
    ) {
        val base = try {
            metaProvider?.invoke() ?: VoiceFeedbackMeta(System.currentTimeMillis())
        } catch (_: Exception) {
            VoiceFeedbackMeta(System.currentTimeMillis())
        }
        // v6.4: SpeechRecognizer 원시 PCM 이 없으면 직접 녹음(AudioRecord) PCM 을 쓴다
        val recognizerPcm = pcmBuffer?.toByteArray()
        pcmBuffer = null
        val pcm = when {
            recognizerPcm != null && recognizerPcm.size >= 3_200 -> recognizerPcm
            directPcm != null && directPcm.size >= 3_200 -> directPcm
            else -> null
        }
        val logTail = try { logTailProvider?.invoke().orEmpty() } catch (_: Exception) { "" }
        try {
            saveExecutor.execute {
                try {
                    val meta = base.copy(sttText = sttText, command = command, applied = applied, note = note)
                    val dir = File(context.filesDir, VoiceFeedbackPolicy.DIR_NAME).apply { mkdirs() }
                    val epoch = meta.epochMs.takeIf { it > 0 } ?: System.currentTimeMillis()

                    var audioFile: File? = null
                    if (pcm != null) {
                        val out = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "m4a"))
                        if (M4aAudioEncoder.encodePcmToM4a(pcm, out)) audioFile = out
                    }
                    val json = VoiceFeedbackPolicy.buildJson(meta, audioFile != null, logTail)
                    val jf = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "json"))
                    jf.writeText(json, Charsets.UTF_8)
                    VoiceFeedbackPolicy.pruneLocal(dir)
                    lastFeedbackFile = jf
                    // v6.4: 여기서는 업로드하지 않는다 — 내비 종료 시 WorkManager 일괄 업로드
                } catch (e: Exception) {
                    Log.w(TAG, "피드백 저장 실패: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "피드백 작업 예약 실패: ${e.message}")
        }
    }

    private val saveExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "voice-feedback-save").apply { isDaemon = true }
    }

    /** v6.4: 직접 녹음 폴백 — AudioRecord 16kHz mono 16-bit PCM.
     *  v0.71.2 (VOICE-01): 동시 마이크 점유 금지로 자동 시작하지 않는다(directRecordDisabled=true). */
    private class DirectPcmRecorder {
        private var record: AudioRecord? = null
        private var thread: Thread? = null
        @Volatile private var active = false
        private val out = ByteArrayOutputStream()

        fun start(): Boolean {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return false
            // v0.71 (FB-04): 입력 소스 폴백 — VOICE_RECOGNITION(16kHz 권장) → MIC → DEFAULT
            var rec: AudioRecord? = null
            for (src in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.DEFAULT)) {
                val r = try {
                    AudioRecord(
                        src,
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        maxOf(minBuf * 2, 6400)
                    )
                } catch (_: Exception) { null } ?: continue
                if (r.state == AudioRecord.STATE_INITIALIZED) { rec = r; break }
                try { r.release() } catch (_: Exception) {}
            }
            if (rec == null) return false
            try {
                rec.startRecording()
            } catch (_: Exception) {
                try { rec.release() } catch (_: Exception) {}
                return false
            }
            record = rec
            active = true
            thread = Thread {
                val buf = ByteArray(3200)
                while (active) {
                    val n = try { rec.read(buf, 0, buf.size) } catch (_: Exception) { -1 }
                    if (n <= 0) break
                    if (out.size() + n <= MAX_PCM_BYTES) out.write(buf, 0, n)
                }
            }.apply { isDaemon = true; start() }
            return true
        }

        fun stop(): ByteArray? {
            active = false
            try { thread?.join(300L) } catch (_: Exception) {}
            try { record?.stop() } catch (_: Exception) {}
            try { record?.release() } catch (_: Exception) {}
            record = null
            thread = null
            return try { out.toByteArray() } catch (_: Exception) { null }
        }

        companion object {
            const val SAMPLE_RATE = 16_000
        }
    }

    // v0.83 (VOICE-REPORTER-DEAD-SCO-CLEAN-01): 미사용 startSco() dead code 삭제.
    //   v0.71.2 부터 마이크 경쟁 방지를 위해 자동 녹음·SCO 를 잡지 않는다 — 소유권 가드(ownSco)만 유지.

    /** v5.5: 오디오 완전 양보 — 잡혀 있던 SCO·통화 모드를 즉시 `MODE_NORMAL` 로 해제한다. */
    // v0.82 (#17 VOICE-REPORT-SCO-OWNERSHIP-01): 우리가 잡은 SCO(ownSco)일 때만 해제한다 —
    //   BluetoothAudioRouter·TTS 라우터가 잡은 SCO/통화모드를 제보 1회에 날려 안내 음성이 폰 스피커로 새던 버그 수정.
    fun yieldAudio() { if (ownSco) stopSco() }

    /** v0.82 (#17): 지금 이 제보기가 SCO·통화모드를 소유하고 있는지(진단·테스트용). */
    fun ownsAudio(): Boolean = ownSco

    private fun stopSco() {
        // v0.82 (#17): 소유자(ownSco) 확인 — 남의 SCO·통화모드는 절대 건드리지 않는다.
        if (!ownSco) return
        val am = audioManager ?: return
        try {
            if (am.isBluetoothScoOn) {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
            }
            // v6.0 A6-01: 통화(MODE_IN_CALL)·벨소리 모드 파괴 방지 — MODE_IN_COMMUNICATION 만 되돌린다
            if (am.mode == AudioManager.MODE_IN_COMMUNICATION) am.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        } finally {
            ownSco = false
            OwnAudioModeGuard.release(SystemClock.elapsedRealtime())
        }
    }
}
