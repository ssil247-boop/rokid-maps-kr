package com.rokid.hud.phone

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * v3.9: **안경테 1회 터치 → 음성 제보·보정** 듣기 담당.
 *
 * - 짧은 비프([ToneGenerator]) 뒤 Android `SpeechRecognizer`(ko-KR)로 한 문장을 듣는다.
 * - 인식 결과 문장을 [Listener.onResult] 로 넘기면 서비스가 [VoiceFieldReportParser] 로 해석한다.
 * - 안경 HUD 에는 `🎤 음성 제보 대기 중...` 이 뜨도록 서비스가 `voice_prompt` 를 보낸다.
 */
class VoiceFieldReporter(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onResult(text: String)
        fun onError(message: String)
    }

    companion object {
        private const val TAG = "VoiceFieldReporter"
        private const val MAX_LISTEN_MS = 12_000L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var tone: ToneGenerator? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    val isListening: Boolean get() = listening

    /** 비프 후 듣기 시작. 사용할 수 없으면 false. */
    fun start(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { start() }
            return true
        }
        if (listening) return true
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

    private fun beginListening(sr: SpeechRecognizer) {
        if (listening) return
        listening = true
        startSco()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
        }
        try {
            sr.startListening(intent)
        } catch (e: Exception) {
            listening = false
            stopSco()
            Log.w(TAG, "음성 제보 인식 시작 실패: ${e.message}")
            listener.onError("음성 인식을 시작하지 못했습니다")
        }
        mainHandler.postDelayed(timeoutRunnable, MAX_LISTEN_MS)
    }

    private val timeoutRunnable = Runnable {
        if (!listening) return@Runnable
        stopListening()
        listener.onError("음성을 듣지 못했습니다")
    }

    /** 안경 재터치·중지 — 듣기를 취소한다. */
    fun cancel() {
        mainHandler.removeCallbacks(timeoutRunnable)
        stopListening()
    }

    private fun stopListening() {
        if (!listening) return
        listening = false
        try { recognizer?.cancel() } catch (_: Exception) {}
        stopSco()
    }

    fun release() {
        mainHandler.removeCallbacks(timeoutRunnable)
        stopListening()
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        try { tone?.release() } catch (_: Exception) {}
        tone = null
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
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) {}

        override fun onError(error: Int) {
            mainHandler.post {
                if (!listening) return@post
                listening = false
                mainHandler.removeCallbacks(timeoutRunnable)
                stopSco()
                Log.w(TAG, "음성 제보 인식 오류: $error")
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "음성을 듣지 못했습니다"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한이 필요합니다"
                    else -> "음성 인식을 하지 못했습니다"
                }
                listener.onError(msg)
            }
        }

        override fun onResults(results: Bundle?) {
            mainHandler.post {
                if (!listening) return@post
                listening = false
                mainHandler.removeCallbacks(timeoutRunnable)
                stopSco()
                val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
                val best = texts.firstOrNull().orEmpty().trim()
                if (best.isBlank()) {
                    listener.onError("음성을 듣지 못했습니다")
                } else {
                    Log.i(TAG, "음성 제보 인식: $best")
                    listener.onResult(best)
                }
            }
        }
    }

    private fun startSco() {
        // v5.5: 순정 내비 알림 연동 ON 이면 MODE_IN_COMMUNICATION·SCO 를 잡지 않는다 — 오디오 완전 양보
        if (MirrorNavPolicy.shouldReleaseAudioForMirror(
                try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false })) {
            stopSco()
            return
        }
        val am = audioManager ?: return
        try {
            if (am.isBluetoothScoAvailableOffCall) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
            }
        } catch (_: Exception) {
        }
    }

    /** v5.5: 오디오 완전 양보 — 잡혀 있던 SCO·통화 모드를 즉시 `MODE_NORMAL` 로 해제한다. */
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
        }
    }
}
