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

    /** 지금 살아 있는 AudioTrack 이 있는지(테스트·디버그용). */
    val hasActiveTrack: Boolean get() = audioTrack != null

    /** `띵동~` 2음 차임 재생 — 제한속도 초과 시(쿨다운은 [SpeedAlertGate] 가 관리). */
    fun playDdingDong() {
        play(
            SpeedAlertChimeSynth.ddingDongPcm(),
            SpeedAlertChimeSynth.durationMs(SpeedAlertChimeSynth.ddingDongNotes())
        )
    }

    private fun play(pcm: ShortArray, durationMs: Int) {
        if (pcm.isEmpty()) return
        try {
            releaseTrack()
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
            val runnable = Runnable { releaseTrack() }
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
        try {
            toneGenerator?.release()
        } catch (_: Exception) {}
        toneGenerator = null
    }
}
