package com.rokid.hud.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * v4.6: TMAP 벤치마킹 **`띵동~` 과속 경고음 재생기** — [SpeedAlertChimeSynth] 가 만든 순수 합성 PCM 을
 * [AudioTrack] 으로 울린다.
 *
 * - [playDdingDong] : 제한속도 초과(허용 마진 반영) 시 2음 `띵(E5) → 동~(C5)`.
 * - **오디오 세션 안전**: 재생이 끝나면([durationMs] + 250ms) 곧바로 `AudioTrack` 을 stop·release 하고,
 *   새 재생 전에도 이전 트랙을 먼저 정리한다. 서비스 `onDestroy`·`disconnectAndStop`·안내 종료에서 [release].
 * - AudioTrack 생성·재생이 실패하면(기기·오디오 정책 문제) [ToneGenerator.TONE_PROP_BEEP2] 한 번으로 대체한다.
 * - 경고음은 음악·TTS 위에 겹쳐 들리도록 `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` 로 재생한다
 *   (TTS 안내와 같은 오디오 정책·볼륨).
 */
class SpeedAlertChime(private val context: Context) {

    companion object {
        private const val TAG = "SpeedAlertChime"

        /** PCM 재생이 끝난 뒤 AudioTrack 을 정리하기까지의 여유(ms) */
        private const val RELEASE_MARGIN_MS = 250L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var audioTrack: AudioTrack? = null
    private var toneGenerator: ToneGenerator? = null
    private var releaseRunnable: Runnable? = null
    private var focusRequest: android.media.AudioFocusRequest? = null
    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** 지금 살아 있는 AudioTrack 이 있는지(테스트·디버그용). */
    val hasActiveTrack: Boolean get() = audioTrack != null

    /** 오디오 포커스를 잡고 있는지(테스트·디버그용). */
    val hasAudioFocus: Boolean get() = focusRequest != null

    /** v5.5: 순정 내비 알림 연동 ON 이면 경고음·오디오 포커스를 모두 양보한다. */
    private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror(
        try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false }
    )

    /** `띵동~` 2음 차임 재생 — 제한속도 초과 시(쿨다운은 [SpeedAlertGate] 가 관리). */
    fun playDdingDong() {
        play(
            SpeedAlertChimeSynth.ddingDongPcm(),
            SpeedAlertChimeSynth.durationMs(SpeedAlertChimeSynth.ddingDongNotes())
        )
    }

    /** v5.2 (#10): 제한속도 초과 시 긴박감 있는 반복 `띵동~` (두 번 연속). */
    fun playUrgentDdingDong() {
        play(
            SpeedAlertChimeSynth.urgentDdingDongPcm(),
            SpeedAlertChimeSynth.durationMs(SpeedAlertChimeSynth.urgentDdingDongNotes())
        )
    }

    /** v5.2 (#10): 600m 단속구간 사전 예고음 — 올라가는 `띠링~` (과속 `띵동~` 과 구분). */
    fun playAdvanceChime() {
        play(
            SpeedAlertChimeSynth.advancePcm(),
            SpeedAlertChimeSynth.durationMs(SpeedAlertChimeSynth.advanceNotes())
        )
    }

    /** v5.2 (#10): 감속·초과 해제 시 **즉시 정지** — 재생 중이던 차임을 바로 끊고 포커스를 반납한다. */
    fun stopNow() {
        releaseTrack()
        abandonAudioFocus()
    }

    /** 오디오 포커스(TRANS가 아닌 짧은 duck) 요청 — 실패해도 재생은 계속한다. */
    private fun requestAudioFocus() {
        // v5.5: 연동 ON 이면 오디오 포커스를 절대 잡지 않는다 — 순정 내비 음성 100% 양보
        if (mirrorAudioYielded()) return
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
                    // 레거시 API — 해제 플래그 대신 null 이 아닌 더미 요청 대신 별도 표시 없이 재생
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

    private fun play(pcm: ShortArray, durationMs: Int) {
        if (pcm.isEmpty()) return
        // v5.5: 연동 ON 이면 합성 경고음도 울리지 않는다(소리 중복 0건 · 오디오 완전 양보)
        if (mirrorAudioYielded()) return
        try {
            releaseTrack()
            requestAudioFocus()
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SpeedAlertChimeSynth.SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val track = AudioTrack(
                attributes,
                format,
                pcm.size * 2,
                AudioTrack.MODE_STATIC,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                throw IllegalStateException("AudioTrack 초기화 실패(state=${track.state})")
            }
            track.write(pcm, 0, pcm.size)
            track.play()
            audioTrack = track
            val runnable = Runnable { releaseTrack(); abandonAudioFocus() }
            releaseRunnable = runnable
            handler.postDelayed(runnable, durationMs + RELEASE_MARGIN_MS)
            Log.d(TAG, "띵동~ 경고음 재생 ${durationMs}ms (${pcm.size} samples)")
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack 띵동~ 실패 — ToneGenerator 대체: ${e.message}")
            playFallback()
        }
    }

    /** AudioTrack 을 못 쓸 때만 — 짧은 단조 벨 한 번. */
    private fun playFallback() {
        if (mirrorAudioYielded()) return
        try {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 100).also { toneGenerator = it }
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
        } catch (e: Exception) {
            Log.w(TAG, "대체 경고음도 재생 실패: ${e.message}")
        }
    }

    /** 재생 중인 AudioTrack 을 바로 정리한다(재생 종료 시각·안내 종료·서비스 종료 공용). */
    fun releaseTrack() {
        releaseRunnable?.let { handler.removeCallbacks(it) }
        releaseRunnable = null
        val track = audioTrack ?: return
        audioTrack = null
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        } catch (_: Exception) {}
        try {
            track.release()
        } catch (_: Exception) {}
    }

    /** 서비스가 끝날 때·안내가 끝날 때 정리한다. */
    fun release() {
        releaseTrack()
        abandonAudioFocus()
        try {
            toneGenerator?.release()
        } catch (_: Exception) {}
        toneGenerator = null
    }
}
