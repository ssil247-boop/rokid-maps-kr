package com.rokid.hud.phone

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * v2.28: **`띠링띠링`** 과속 경고음 합성 — 순수 PCM 생성이라 JVM 단위 테스트로 검증한다
 * (`WarningChimeSynthTest`).
 *
 * 사용자 요청(2026-12-18): *"과속시 띠링띠링"*
 *
 * v2.26~v2.27 은 `A5(880) → C#6(1109) → E6(1318)` 상승 3연음(`띠-리-링~`) 한 번이었다.
 * 사용자는 티맵처럼 **`띠링띠링`** 하게 두 번 울리기를 원했고, 안경의 작은 스피커에서도
 * 첫 음으로 과속을 바로 알 수 있게 **같은 두 쌍**을 붙였다.
 *
 *  - **과속 경고**([overspeedWarningNotes]) — `띠(C6 1046Hz) → 링(E6 1318Hz)` 두 쌍(`"띠링 띠링"`)
 *  - **과속 주의**([overspeedNoticeNotes]) — 한 쌍 `"띠-링!"`
 *  - **부드러운 엔벨로프** — 음마다 12ms **코사인 어택**, 끝에는 30ms **코사인 여운**을 준다.
 *    시작·끝이 0에 붙어 "틱" 잡음이 없다.
 *  - **배음(2배음 15%)** — 작은 스피커에서도 배음이 살아 있어 기본음이 또렷하다.
 *    합계는 파형 최대치로 정규화해 진폭 0.58(−4.7dBFS) — **클리핑 0**.
 *  - 어떤 음도 1.4kHz 를 넘지 않아 예전 2kHz 3연음처럼 귀를 찌르지 않는다.
 */
object WarningChimeSynth {

    /** 샘플레이트(Hz) — AudioTrack 과 같은 값이어야 한다. */
    const val SAMPLE_RATE = 44_100

    /**
     * 기본 진폭(0~1) — v3.6: 티맵·카카오내비처럼 부드럽고 듣기 편한 저자극 톤으로 낮췄다.
     * 피크 약 11,800 (16bit) — `20·log10(0.36) ≈ −8.9dBFS` 로 은은하다.
     */
    const val AMPLITUDE = 0.36

    /** 음 시작의 완만한 코사인 어택 길이(ms) — 0에서 부드럽게 올라간다(15~25ms). */
    const val ATTACK_MS = 18

    /** 음 끝의 자연스러운 여운 길이(ms) — 55~70ms 범위의 부드러운 감쇄. */
    const val RELEASE_MS = 60

    /** 2배음(따뜻한 배음) 가중치 — 날카로운 고주파 없이 부드럽게 10%. */
    const val HARMONIC_GAIN = 0.10

    /** 한 음 — [gapMs] 는 이 음이 끝난 뒤 무음 길이. */
    data class Note(val freqHz: Double, val durationMs: Int, val gapMs: Int = 0)

    // 음이름 → 주파수(12평균율, A4=440Hz 기준) — v3.6: 1kHz 아래의 부드럽고 따뜻한 종소리 음역
    private const val G5 = 783.99
    private const val B5 = 987.77

    /** 과속 중 — `띠링 띠링` 두 쌍 (G5 → B5 · G5 → B5). */
    fun overspeedWarningNotes(): List<Note> = listOf(
        Note(G5, durationMs = 105, gapMs = 50),
        Note(B5, durationMs = 150, gapMs = 130),
        Note(G5, durationMs = 105, gapMs = 50),
        Note(B5, durationMs = 210, gapMs = 0)
    )

    /** 일반 과속 주의 — 한 쌍 `"띠-링!"` (G5 → B5). */
    fun overspeedNoticeNotes(): List<Note> = listOf(
        Note(G5, durationMs = 100, gapMs = 50),
        Note(B5, durationMs = 185, gapMs = 0)
    )

    /** 과속 경고음 PCM(모노·16bit). */
    fun overspeedWarningPcm(): ShortArray = pcm(overspeedWarningNotes())

    /** 일반 과속 주의음 PCM(모노·16bit). */
    fun overspeedNoticePcm(): ShortArray = pcm(overspeedNoticeNotes())

    /**
     * 음 목록 → PCM(모노·16bit).
     *
     * @param amplitude 피크 진폭(0~1)
     * @param attackMs 코사인 어택 길이(ms)
     * @param releaseMs 코사인 여운 길이(ms)
     * @param harmonicGain 2배음 가중치(0이면 순수 사인)
     */
    fun pcm(
        notes: List<Note>,
        amplitude: Double = AMPLITUDE,
        attackMs: Int = ATTACK_MS,
        releaseMs: Int = RELEASE_MS,
        harmonicGain: Double = HARMONIC_GAIN,
        sampleRate: Int = SAMPLE_RATE
    ): ShortArray {
        val out = ShortArray(totalSamples(notes, sampleRate))
        val peak = 32767.0 * amplitude.coerceIn(0.0, 1.0)
        val harmonic = harmonicGain.coerceIn(0.0, 1.0)
        // 기본음 + 2배음을 더한 파형의 **실제 최대치**로 나눠 클리핑 없이 진폭을 꽉 채운다.
        val norm = waveformPeak(harmonic)
        var offset = 0
        for (note in notes) {
            val n = msToSamples(note.durationMs, sampleRate)
            if (n <= 0) {
                offset += msToSamples(note.gapMs, sampleRate)
                continue
            }
            val attack = min(msToSamples(attackMs, sampleRate), max(1, n / 3))
            val release = min(msToSamples(releaseMs, sampleRate), max(1, n / 2))
            val step = 2.0 * PI * note.freqHz / sampleRate
            for (i in 0 until n) {
                val env = envelope(i, n, attack, release)
                val wave = sin(step * i) + harmonic * sin(2.0 * step * i)
                val sample = wave / norm * peak * env
                out[offset + i] = sample.roundToInt().coerceIn(-32767, 32767).toShort()
            }
            offset += n + msToSamples(note.gapMs, sampleRate)
        }
        return out
    }

    /**
     * 한 음의 엔벨로프(0~1).
     *  - 시작 [attack] 샘플은 코사인으로 0 → 1
     *  - 끝 [release] 샘플은 코사인으로 1 → 0 (여운)
     *  - 몸통은 완만한 지속 감쇠(1 → 0.75)로 종소리 느낌
     * 첫·마지막 샘플이 정확히 0이라 "틱" 잡음이 없다.
     */
    fun envelope(i: Int, n: Int, attack: Int, release: Int): Double {
        if (n <= 1) return 0.0
        val a = when {
            attack <= 1 -> 1.0
            i < attack -> 0.5 * (1.0 - cos(PI * i / (attack - 1).coerceAtLeast(1)))
            else -> 1.0
        }
        val start = n - release
        val r = when {
            release <= 1 -> if (i >= n - 1) 0.0 else 1.0
            i >= start -> 0.5 * (1.0 + cos(PI * (i - start) / (release - 1).coerceAtLeast(1)))
            else -> 1.0
        }
        val t = i.toDouble() / (n - 1)
        // v3.6: 완만한 자연 감쇠(1 → 0.72) — 종소리가 서서히 잦아드는 느낌
        val sustain = 1.0 - 0.28 * t
        return a * r * sustain
    }

    /**
     * `sin(x) + h·sin(2x)` 의 최대 절댓값 — 배음을 더한 파형을 진폭 1에 꽉 맞추는 정규화 상수.
     * (h=0 이면 1.0, h=0.15 이면 약 1.04)
     */
    fun waveformPeak(h: Double): Double {
        if (h <= 0.0) return 1.0
        var maxV = 0.0
        var x = 0.0
        while (x < 2.0 * PI) {
            val v = abs(sin(x) + h * sin(2.0 * x))
            if (v > maxV) maxV = v
            x += 0.0005
        }
        return if (maxV <= 0.0) 1.0 else maxV
    }

    /** 음 목록 전체 샘플 수(무음 간격 포함). */
    fun totalSamples(notes: List<Note>, sampleRate: Int = SAMPLE_RATE): Int =
        notes.sumOf { msToSamples(it.durationMs, sampleRate) + msToSamples(it.gapMs, sampleRate) }

    /** 재생 시간(ms) — AudioTrack 해제 시점을 잡는 데 쓴다. */
    fun durationMs(notes: List<Note>): Int = notes.sumOf { it.durationMs + it.gapMs }

    /** PCM 피크(절댓값 최대). */
    fun peak(pcm: ShortArray): Int = pcm.maxOfOrNull { abs(it.toInt()) } ?: 0

    /** 피크를 dBFS 로 — `20·log10(peak/32767)`. 조용한 PCM 이면 -∞ 대신 -120. */
    fun peakDbfs(pcm: ShortArray): Double {
        val p = peak(pcm)
        return if (p <= 0) -120.0 else 20.0 * kotlin.math.log10(p / 32767.0)
    }

    private fun msToSamples(ms: Int, sampleRate: Int): Int =
        if (ms <= 0) 0 else (ms.toLong() * sampleRate / 1000L).toInt()
}
