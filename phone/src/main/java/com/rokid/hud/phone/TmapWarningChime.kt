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
 * v2.24: 티맵 스타일 과속 경고음 재생기 — [WarningChimeSynth] 가 만든 PCM 을 [AudioTrack] 으로 울린다.
 *
 * - [playOverspeedWarning] : 과속 카메라 접근 + 과속 중 → 상승 3연음 `"삐-비-빅!"`
 * - [playOverspeedNotice]  : 일반 과속 주의 1회 → 2음 `"띠-링!"`
 * - AudioTrack 생성·재생이 실패하면(기기·오디오 정책 문제) v2.23까지 쓰던
 *   [ToneGenerator.TONE_PROP_BEEP2] 두 번 울리기로 되돌아간다(fallback).
 *
 * 경고음은 음악·TTS 위에 겹쳐 들리도록 `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` 로 재생한다
 * (TTS 안내와 같은 오디오 정책·볼륨).
 */
class TmapWarningChime(private val context: Context) {

    companion object {
        private const val TAG = "TmapWarningChime"
        /** PCM 재생이 끝난 뒤 AudioTrack 을 정리하기까지의 여유(ms) */
        private const val RELEASE_MARGIN_MS = 250L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var audioTrack: AudioTrack? = null
    private var toneGenerator: ToneGenerator? = null
    private var releaseRunnable: Runnable? = null

    /** 과속 카메라 접근 + 과속 중 — 상승 3연음. */
    fun playOverspeedWarning() {
        play(WarningChimeSynth.overspeedWarningPcm(), WarningChimeSynth.durationMs(WarningChimeSynth.overspeedWarningNotes()))
    }

    /** 일반 과속 주의 1회 — 2음. */
    fun playOverspeedNotice() {
        play(WarningChimeSynth.overspeedNoticePcm(), WarningChimeSynth.durationMs(WarningChimeSynth.overspeedNoticeNotes()))
    }

    /** v5.5: 순정 내비 알림 연동 ON 이면 경고음을 울리지 않는다(오디오 완전 양보). */
    private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror(
        try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false }
    )

    private fun play(pcm: ShortArray, durationMs: Int) {
        if (pcm.isEmpty()) return
        if (mirrorAudioYielded()) return
        try {
            releaseTrack()
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(WarningChimeSynth.SAMPLE_RATE)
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
            Log.d(TAG, "경고음 재생 ${durationMs}ms (${pcm.size} samples)")
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack 경고음 실패 — ToneGenerator 대체: ${e.message}")
            playFallback()
        }
    }

    /** v2.23까지 쓰던 단조 벨 — AudioTrack 을 못 쓸 때만. */
    private fun playFallback() {
        if (mirrorAudioYielded()) return
        try {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 100).also { toneGenerator = it }
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 160)
            handler.postDelayed({
                try { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 160) } catch (_: Exception) {}
            }, 200L)
        } catch (e: Exception) {
            Log.w(TAG, "대체 경고음도 재생 실패: ${e.message}")
        }
    }

    private fun releaseTrack() {
        releaseRunnable?.let { handler.removeCallbacks(it) }
        releaseRunnable = null
        val track = audioTrack ?: return
        audioTrack = null
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        } catch (_: Exception) {}
        try { track.release() } catch (_: Exception) {}
    }

    /** 서비스가 끝날 때 정리한다. */
    fun release() {
        releaseTrack()
        try { toneGenerator?.release() } catch (_: Exception) {}
        toneGenerator = null
    }
}
