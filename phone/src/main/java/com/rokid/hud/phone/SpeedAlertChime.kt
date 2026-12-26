package com.rokid.hud.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.media.ToneGenerator
import android.util.Log

/**
 * v4.6 → v6.2: **과속 경고음 재생기**.
 *
 * v6.2 (사용자 확정 2026-12-21 11:25): 실시간 합성음(`AudioTrack`)을 폐기하고
 * 앱 `res/raw/speed_alert_silk.wav` 에 내장한 **`1-A 실크 딩동` 자체 제작 오리지널 음원**을
 * [SoundPool] 로 재생한다.
 *
 * - 경고음은 **음성 안내 설정과 분리된 별도 채널** — `voiceGuidanceEnabled` 가 OFF 여도 울린다.
 *   (서비스의 차임 게이트가 `driving` 만 보고 동작한다)
 * - `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` · `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` 로 짧게 재생하고 끝나면 정리한다.
 * - SoundPool 로딩 실패·재생 실패 시에만 [ToneGenerator] 단조 벨로 안전하게 대체한다.
 * - v5.8 부터 순정 내비 연동이 삭제됐으므로 `MirrorNavSetting` 잔류값은 보지 않는다(항상 재생).
 */
class SpeedAlertChime(private val context: Context) {

    companion object {
        private const val TAG = "SpeedAlertChime"
        /** v6.2: SoundPool 로딩이 늦을 때 기다리는 최대 시간(ms) */
        private const val LOAD_WAIT_MS = 1_500L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var toneGenerator: ToneGenerator? = null
    private var focusRequest: android.media.AudioFocusRequest? = null
    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    @Volatile private var silkSampleId: Int = 0
    @Volatile private var silkLoaded: Boolean = false
    @Volatile private var silkFailed: Boolean = false
    @Volatile private var playing: Boolean = false
    private var activeStreamId: Int = 0

    /** v0.82 (#23 SPEED-CHIME-TIMER-CANCEL-01): 재생 종료(2.6s) 예약 — 연속 차임 시 이전 예약을 취소해 끊김·조기 포커스 반납을 막는다 */
    private val finishRunnable = Runnable {
        playing = false
        abandonAudioFocus()
    }

    /** 지금 재생 중인 차임이 있는지(테스트·디버그용). */
    val hasActiveTrack: Boolean get() = playing

    /** 오디오 포커스를 잡고 있는지(테스트·디버그용). */
    val hasAudioFocus: Boolean get() = focusRequest != null

    init {
        try {
            silkSampleId = soundPool.load(context.applicationContext, R.raw.speed_alert_silk, 1)
            soundPool.setOnLoadCompleteListener { _, sampleId, status ->
                if (sampleId == silkSampleId) {
                    silkLoaded = status == 0
                    silkFailed = status != 0
                    if (status != 0) Log.w(TAG, "실크 딩동 로딩 실패 status=$status — 대체음 사용")
                }
            }
        } catch (e: Exception) {
            silkFailed = true
            Log.w(TAG, "SoundPool 준비 실패: ${e.message}")
        }
    }

    /** 과속 `1-A 실크 딩동` 재생 — 제한속도 초과 시(쿨다운은 SpeedAlertGate 가 관리). */
    fun playDdingDong() = playSilk()

    /** v5.2 (#10): 과속 유지 반복 — 실크 딩동을 조금 빠르게(rate 1.12) 울린다. */
    fun playUrgentDdingDong() = playSilk(rate = 1.12f)

    /** v5.2 (#10): 600m 단속구간 사전 예고음 — 같은 음원을 낮게(rate 0.9·volume 0.7) 울려 구분한다. */
    fun playAdvanceChime() = playSilk(rate = 0.9f, volume = 0.7f)

    /** 감속·초과 해제 시 **즉시 정지** — 재생 중인 차임을 바로 끊고 포커스를 반납한다. */
    fun stopNow() {
        // v0.82 (#23): 무음 종료 예약도 함께 취소 — 예약이 남아 다음 차임 도중 playing=false 로 되돌리지 않게
        try { handler.removeCallbacks(finishRunnable) } catch (_: Exception) {}
        try {
            if (activeStreamId != 0) soundPool.stop(activeStreamId)
        } catch (_: Exception) {}
        activeStreamId = 0
        playing = false
        abandonAudioFocus()
    }

    /** v0.75 (VOICE-DUCK-01): 지금 차임이 울리는 중인지 — 원터치 음성 제보 덕킹 판단용. */
    fun isPlayingNow(): Boolean = playing

    /** 오디오 포커스(짧은 duck) 요청 — 실패해도 재생은 계속한다. */
    private fun requestAudioFocus() {
        val am = audioManager ?: return
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                if (focusRequest != null) return
                val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { /* 짧은 차임 — 포커스 변화는 무시 */ }
                    .build()
                if (am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    focusRequest = req
                }
            } else {
                @Suppress("DEPRECATION")
                if (am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) ==
                    AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                ) {
                    focusRequest = null
                }
            }
        } catch (_: Exception) {
        }
    }

    /** 오디오 포커스 안전 해제 — 재생이 끝나거나 중지될 때 반드시 부른다. */
    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
        focusRequest = null
    }

    private fun playSilk(rate: Float = 1f, volume: Float = 1f) {
        if (silkFailed) { playFallback(); return }
        if (silkLoaded && silkSampleId != 0) {
            try {
                requestAudioFocus()
                activeStreamId = soundPool.play(silkSampleId, volume, volume, 1, 0, rate)
                if (activeStreamId != 0) {
                    playing = true
                    playRetryCount = 0
                    Log.d(TAG, "실크 딩동 재생 stream=$activeStreamId rate=$rate")
                    // v0.82 (#23): 연속 차임 시 이전 2.6s 종료 예약을 먼저 취소한다(두 번째 차임 도중 playing=false 방지)
                    handler.removeCallbacks(finishRunnable)
                    handler.postDelayed(finishRunnable, 2_600L)
                    return
                }
            } catch (e: Exception) {
                Log.w(TAG, "SoundPool 재생 실패 — 대체음: ${e.message}")
            }
            playFallback()
        } else {
            // v6.3 N-P2-01: 로딩이 250ms 를 넘기면 한 번 재시도로는 놓치던 것을 250→500→1000ms 3회 재시도로 보강
            playRetryCount++
            val delay = when (playRetryCount) {
                1 -> 250L
                2 -> 500L
                3 -> 1_000L
                else -> 0L
            }
            if (delay > 0L) {
                handler.postDelayed({
                    if (silkLoaded && silkSampleId != 0) { playRetryCount = 0; playSilk(rate, volume) }
                    else if (silkFailed) playFallback()
                    else playSilk(rate, volume)
                }, delay)
            } else {
                playRetryCount = 0
                if (!silkLoaded) silkFailed = true
                playFallback()
            }
        }
    }

    @Volatile private var playRetryCount: Int = 0

    /** SoundPool 을 못 쓸 때만 — 짧은 단조 벨 한 번. */
    private fun playFallback() {
        try {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 100).also { toneGenerator = it }
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
        } catch (e: Exception) {
            Log.w(TAG, "대체 경고음도 재생 실패: ${e.message}")
        }
    }

    /** 재생 중인 차임을 바로 정리한다. */
    fun releaseTrack() = stopNow()

    /** 서비스가 끝날 때·안내가 끝날 때 정리한다. */
    fun release() {
        stopNow()
        abandonAudioFocus()
        try { soundPool.release() } catch (_: Exception) {}
        try {
            toneGenerator?.release()
        } catch (_: Exception) {}
        toneGenerator = null
    }
}
