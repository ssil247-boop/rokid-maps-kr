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
 * - v6.2: 자체 SCO 는 [OwnAudioModeGuard] 로 공유해 라우터가 외부 VoIP 통화로 오인하지 않게 한다.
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

    /** 비프 후 듣기 시작. 사용할 수 없으면 false. */
    fun start(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { start() }
            return true
        }
        if (listening) return true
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
        val sr = ensureRecognizer() ?: run {
            listener.onError("음성 인식을 준비하지 못했습니다")
            return false
        }
        // 안내음 — 짧은 비프 뒤에 듣기 시작
        try {
            if (tone == null) tone = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 120)
        } catch (_: Exception) {
        }
        mainHandler.postDelayed({ beginListening(sr) }, 260L)
        return true
    }
    private fun buildRecognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        // v6.8: 부분 인식 결과를 받아 최종 결과가 NO_MATCH 여도 문장을 건진다
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
    }

    private fun beginListening(sr: SpeechRecognizer) {
        if (listening) return
        listening = true
        pcmBuffer = ByteArrayOutputStream()
        partialText = ""
        retryUsed = false
        directRecordDisabled = false
        retainedPcm = null
        // v6.8 (A-05): SCO(블루투스 통화 오디오)를 잡으면 폰 마이크 입력이 안경/블루투스로 넘어가
        //   SpeechRecognizer 가 무음(NO_MATCH, error=7)을 받는 실기기 피드백이 있었다.
        //   음성 제보 STT 는 **폰 마이크를 직접** 쓴다(startSco 호출 제거). 안경 마이크는 안경 앱 로컬 STT 가 맡는다.
        try {
            sr.startListening(buildRecognizerIntent())
        } catch (e: Exception) {
            listening = false
            stopSco()
            Log.w(TAG, "음성 제보 인식 시작 실패: ${e.message}")
            listener.onError("음성 인식을 시작하지 못했습니다")
        }
        mainHandler.postDelayed(timeoutRunnable, MAX_LISTEN_MS)
        // v6.4: onBufferReceived 가 오지 않는 엔진이면 직접 녹음으로 .m4a 를 확보한다
        // v0.71 (FB-04): 재시도(directRecordDisabled) 때는 직접 녹음하지 않는다 — STT 마이크 단독 확보
        mainHandler.removeCallbacks(directRecordRunnable)
        if (!directRecordDisabled) mainHandler.postDelayed(directRecordRunnable, DIRECT_RECORD_START_DELAY_MS)
    }

    /** v0.71 (FB-04): 직접 녹음을 멈추고 PCM 을 돌려준다 — 없으면 재시도 전에 보관해 둔 PCM. */
    private fun finishDirectPcm(): ByteArray? {
        val fresh = stopDirectRecorder()
        if (fresh != null) return fresh
        val kept = retainedPcm
        retainedPcm = null
        return kept
    }

    /** v0.71 (FB-04): SpeechRecognizer 를 새 인스턴스로 다시 만든다(엔진 상태 꼬임·NO_MATCH 반복 대비). */
    private fun recreateRecognizer() {
        try { recognizer?.cancel() } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        ensureRecognizer()
    }

    /** v0.71 (FB-04): 피드백 note 에 붙이는 오디오 입력 진단 한 줄(소스·샘플레이트·권한·RMS·무음). */
    private fun audioNote(pcm: ByteArray?): String =
        VoiceAudioCheck.describe(pcm, source = "VOICE_RECOGNITION+MIC", permissionGranted = permissionGranted)

    /** `direct_audio=…B audio_src=…` 꼬리 한 벌. */
    private fun audioSuffix(pcm: ByteArray?): String =
        (if (pcm != null) " direct_audio=${pcm.size}B" else "") + " " + audioNote(pcm)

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
                note = "blank result" + audioSuffix(directPcm),
                directPcm = directPcm
            )
            listener.onError("음성을 듣지 못했습니다")
        } else {
            Log.i(TAG, "음성 제보 인식: $best")
            val cmd = VoiceFieldReportParser.parse(best)
            // v0.71 (FB-03): 미지원 전환 발화("일어로 바꿔")는 Unknown 과 구분해 기록만 한다(applied=false)
            val unsupportedSwitch = cmd as? FieldReportCommand.UnsupportedSwitch
            val unknown = cmd is FieldReportCommand.Unknown
            saveFeedback(
                sttText = best,
                command = if (unknown) "Unknown" else cmd.javaClass.simpleName,
                applied = !unknown && unsupportedSwitch == null,
                note = when {
                    unsupportedSwitch != null -> "unsupported_switch:${unsupportedSwitch.kind}"
                    unknown -> "recorded_only"
                    else -> ""
                },
                directPcm = directPcm
            )
            listener.onResult(best)
        }
    }

    private val timeoutRunnable = Runnable {
        if (!listening) return@Runnable
        listening = false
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
            note = "timeout" + audioSuffix(directPcm),
            directPcm = directPcm
        )
        listener.onError("음성을 듣지 못했습니다")
    }

    /** 안경 재터치·중지 — 듣기를 취소한다. */
    fun cancel() {
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(directRecordRunnable)
        stopListening()
    }

    private fun stopListening() {
        if (!listening) return
        listening = false
        try { recognizer?.cancel() } catch (_: Exception) {}
        stopDirectRecorder()
        stopSco()
    }

    fun release() {
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(directRecordRunnable)
        stopListening()
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        try { tone?.release() } catch (_: Exception) {}
        tone = null
        try { uploader.shutdown() } catch (_: Exception) {}
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return null
        if (recognizer == null) {
            recognizer = try {
                SpeechRecognizer.createSpeechRecognizer(context.applicationContext).also {
                    it.setRecognitionListener(recognitionListener)
                }
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer 생성 실패: ${e.message}")
                null
            }
        }
        return recognizer
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}

        /** v6.2: 엔진이 원시 오디오 버퍼를 넘겨 주면 모아 둔다(안 되면 오디오 없이 텍스트·메타만 저장). */
        override fun onBufferReceived(buffer: ByteArray?) {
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
            // v6.8: 부분 인식 문장 보관 — 최종 결과(NO_MATCH) 실패 시에도 이 문장으로 제보를 반영한다
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
            if (t.isNotBlank()) partialText = t}

        override fun onError(error: Int) {
            mainHandler.post {
                if (!listening) return@post
                // v0.71 (FB-04): NO_MATCH·SPEECH_TIMEOUT 이면 한 번 더 듣는다.
                //   재시도는 직접 녹음을 멈추고(보관) SpeechRecognizer 를 새로 만들어 마이크를 STT 단독으로 쓴다.
                if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && !retryUsed) {
                    retryUsed = true
                    Log.i(TAG, "음성 제보 재시도 — error=$error (직접 녹음 중지·STT 단독)")
                    retainedPcm = stopDirectRecorder() ?: retainedPcm
                    directRecordDisabled = true
                    mainHandler.removeCallbacks(directRecordRunnable)
                    recreateRecognizer()
                    try { recognizer?.startListening(buildRecognizerIntent()) } catch (_: Exception) {}
                    mainHandler.removeCallbacks(timeoutRunnable)
                    mainHandler.postDelayed(timeoutRunnable, MAX_LISTEN_MS)
                    return@post
                }
                listening = false
                mainHandler.removeCallbacks(timeoutRunnable)
                mainHandler.removeCallbacks(directRecordRunnable)
                stopSco()
                val directPcm = finishDirectPcm()
                Log.w(TAG, "음성 제보 인식 오류: $error")
                if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && partialText.isNotBlank()) {
                    completeWithCandidates(listOf(partialText), directPcm)
                    return@post
                }
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "음성을 듣지 못했습니다"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한이 필요합니다"
                    else -> "음성 인식을 하지 못했습니다"
                }
                saveFeedback(
                    sttText = "", command = "Unknown", applied = false,
                    note = "error=$error $msg" + audioSuffix(directPcm),
                    directPcm = directPcm
                )
                listener.onError(msg)
            }
        }

        override fun onResults(results: Bundle?) {
            mainHandler.post {
                if (!listening) return@post
                listening = false
                mainHandler.removeCallbacks(timeoutRunnable)
                mainHandler.removeCallbacks(directRecordRunnable)
                stopSco()
                val directPcm = finishDirectPcm()
                val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
                // v6.7 (2): STT 후보가 여러 개면 해석 가능한(제한속도·이동식 카메라·차선·도로알림…) 후보를 먼저 고른다.
                // v6.8: 최종 결과가 비면 부분 인식 문장으로 폴백한다.
                if (texts.none { it.isNotBlank() } && partialText.isNotBlank()) {
                    completeWithCandidates(listOf(partialText), directPcm)
                    return@post
                }
                completeWithCandidates(texts, directPcm)
            }
        }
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

    /** v6.4: 직접 녹음 폴백 — AudioRecord 16kHz mono 16-bit PCM. */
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

    private fun startSco() {
        // v6.3 N-P1-02: 이미 자체 SCO 를 잡고 있으면 중복 acquire 하지 않는다
        if (ownSco) return
        // v6.5: 순정 내비 알림 연동 ON 이면 MODE_IN_COMMUNICATION·SCO 를 잡지 않는다 — 오디오 완전 양보
        if (MirrorNavPolicy.shouldReleaseAudioForMirror(
                try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false })) {
            stopSco()
            return
        }
        //       자체 SCO 는 OwnAudioModeGuard 로 공유하고 실제 통화·벨소리 모드는 덮지 않는다.
        val am = audioManager ?: return
        try {
            if (am.isBluetoothScoAvailableOffCall) {
                if (!OwnAudioModeGuard.canTakeCommunicationMode(am.mode)) {
                    Log.i(TAG, "SCO skipped — call/ringtone mode (mode=${am.mode})")
                    return
                }
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                OwnAudioModeGuard.acquire(SystemClock.elapsedRealtime())
                ownSco = true
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
            }
        } catch (_: Exception) {
        }
    }

    /** v5.5: 오디오 완전 양호 — 잡혀 있던 SCO·통화 모드를 즉시 `MODE_NORMAL` 로 해제한다. */
    fun yieldAudio() = stopSco()

    private fun stopSco() {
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
            if (ownSco) {
                ownSco = false
                OwnAudioModeGuard.release(SystemClock.elapsedRealtime())
            }
        }
    }
}
