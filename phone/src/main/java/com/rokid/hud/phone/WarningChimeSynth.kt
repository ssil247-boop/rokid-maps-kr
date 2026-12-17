package com.rokid.hud.phone

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * v2.24: 티맵식 과속 경고음 합성 — 순수 PCM 생성이라 JVM 단위 테스트로 검증한다(`WarningChimeSynthTest`).
 *
 * 사용자 피드백(2026-12-17): *"과속경고음 티맵처럼 바꿔죠"*
 *
 * v2.23까지는 `ToneGenerator.TONE_PROP_BEEP2`(단조로운 "삑삑")를 두 번 울렸다. v2.24부터는
 * [AudioTrack] 으로 재생할 **짧은 상승 차임**을 직접 합성한다.
 *
 *  - [overspeedWarningPcm] — 과속 카메라에 접근하면서 **과속 중**일 때: `"삐-비-빅!"`
 *    3연속 상승음(E6 1318Hz → G6 1568Hz → B6 1976Hz), 각 70ms·45ms 간격.
 *  - [overspeedNoticePcm] — 일반 과속 주의 1회 알림: 2음 `"띠-링!"`(C6 1046Hz → G6 1568Hz).
 *
 * 모든 음은 6ms 페이드 인/아웃으로 시작·끝을 0에 붙여 "틱" 잡음을 없앤다. 진폭은 최대 0.55
 * (−5dBFS)라 클리핑이 생기지 않는다.
 */
object WarningChimeSynth {

    /** 샘플레이트(Hz) — AudioTrack 과 같은 값이어야 한다. */
    const val SAMPLE_RATE = 44_100

    /** 기본 진폭(0~1) — 피크 약 18,000 (16bit 기준). */
    const val AMPLITUDE = 0.55

    /** 페이드 인/아웃 길이(ms) */
    const val FADE_MS = 6

    /** 한 음 — [gapMs] 는 이 음이 끝난 뒤 무음 길이. */
    data class Note(val freqHz: Double, val durationMs: Int, val gapMs: Int = 0)

    // 음이름 → 주파수(12평균율, A4=440Hz 기준)
    private const val C6 = 1046.50
    private const val E6 = 1318.51
    private const val G6 = 1567.98
    private const val B6 = 1975.53

    /** 과속 카메라 접근 + 과속 중 — 상승 3연음 `"삐-비-빅!"` */
    fun overspeedWarningNotes(): List<Note> = listOf(
        Note(E6, durationMs = 70, gapMs = 45),
        Note(G6, durationMs = 70, gapMs = 45),
        Note(B6, durationMs = 70, gapMs = 0)
    )

    /** 일반 과속 주의 — 2음 `"띠-링!"` */
    fun overspeedNoticeNotes(): List<Note> = listOf(
        Note(C6, durationMs = 90, gapMs = 60),
        Note(G6, durationMs = 130, gapMs = 0)
    )

    /** 과속 경고음 PCM(모노·16bit). */
    fun overspeedWarningPcm(): ShortArray = pcm(overspeedWarningNotes())

    /** 일반 과속 주의음 PCM(모노·16bit). */
    fun overspeedNoticePcm(): ShortArray = pcm(overspeedNoticeNotes())

    /** 음 목록 → PCM(모노·16bit). 페이드 인/아웃은 음마다 [FADE_MS]. */
    fun pcm(
        notes: List<Note>,
        amplitude: Double = AMPLITUDE,
        fadeMs: Int = FADE_MS,
        sampleRate: Int = SAMPLE_RATE
    ): ShortArray {
        val out = ShortArray(totalSamples(notes, sampleRate))
        val peak = (32767.0 * amplitude.coerceIn(0.0, 1.0))
        var offset = 0
        for (note in notes) {
            val n = msToSamples(note.durationMs, sampleRate)
            val fade = min(msToSamples(fadeMs, sampleRate), max(1, n / 2))
            val step = 2.0 * PI * note.freqHz / sampleRate
            for (i in 0 until n) {
                // 시작·끝을 0으로 붙이는 선형 페이드(틱 잡음 방지)
                val env = when {
                    fade <= 0 -> 1.0
                    i < fade -> i.toDouble() / fade
                    i >= n - fade -> (n - 1 - i).toDouble() / fade
                    else -> 1.0
                }
                val sample = sin(step * i) * peak * env
                out[offset + i] = sample.roundToInt().coerceIn(-32767, 32767).toShort()
            }
            offset += n + msToSamples(note.gapMs, sampleRate)
        }
        return out
    }

    /** 음 목록 전체 샘플 수(무음 간격 포함). */
    fun totalSamples(notes: List<Note>, sampleRate: Int = SAMPLE_RATE): Int =
        notes.sumOf { msToSamples(it.durationMs, sampleRate) + msToSamples(it.gapMs, sampleRate) }

    /** 재생 시간(ms) — AudioTrack 해제 시점을 잡는 데 쓴다. */
    fun durationMs(notes: List<Note>): Int = notes.sumOf { it.durationMs + it.gapMs }

    /** PCM 피크(절댓값 최대). */
    fun peak(pcm: ShortArray): Int = pcm.maxOfOrNull { abs(it.toInt()) } ?: 0

    private fun msToSamples(ms: Int, sampleRate: Int): Int =
        if (ms <= 0) 0 else (ms.toLong() * sampleRate / 1000L).toInt()
}
