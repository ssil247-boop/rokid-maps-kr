package com.rokid.hud.phone

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * v4.6: TMAP 벤치마킹 **과속 경고음 `띵동~`** — 순수 PCM 합성(JVM 단위 테스트 대상, `SpeedAlertChimeSynthTest`).
 *
 * 사용자 요청(2026-12-19): *"T맵의 과속 경고음 음성을 벤치마킹해서 수정해 줘"*
 * (참고 유튜브: `T-MAP내비게이션 경고음 뜻 알고 계신가요?` — 제한속도 초과 시 즉시 띵동~ 경고음)
 *
 * TMAP의 실제 음원은 복제하지 않고, **낮아지는 두 음(`띵(E5) → 동~(C5)`)을 순수 사인파 + 배음 +
 * 부드러운 어택/여운으로 직접 합성한 오리지널 차임**이다.
 *
 *  - **띵** — E5(659.26Hz), 150ms. 맑고 또렷하게 짧게.
 *  - **동~** — C5(523.25Hz), 380ms. 한참 낮은 종소리처럼 길게 여운을 남긴다.
 *  - **코사인 어택 10ms · 여운 90ms** — 시작·끝이 0에 붙어 "틱" 잡음이 없다.
 *  - **종소리 감쇠** — 몸통에서 1 → 0.45 로 자연스럽게 잦아든다.
 *  - **배음(2배음 18% · 3배음 5%)** — 작은 스피커에서도 음색이 또렷하고, 어떤 배음도 2kHz를 넘지 않는다
 *    (E5 3배음 1,978Hz).
 *  - 피크 진폭 0.40(−8dBFS) — 클리핑 0.
 *
 * 기존 `WarningChimeSynth`(`띠링띠링`, 올라가는 G5→B5)는 구간단속·이동식 제보 알림으로 남겨 두고,
 * 이 차임은 **어디서나 익숙한 TMAP식 `띵동~`** 과속 경고에 쓴다.
 */
object SpeedAlertChimeSynth {

    /** 샘플레이트(Hz) — AudioTrack 과 같은 값이어야 한다. */
    const val SAMPLE_RATE = 44_100

    /** 피크 진폭(0~1) — 약 −8dBFS, 은은하지만 또렷하다. */
    const val AMPLITUDE = 0.40

    /** 음 시작의 코사인 어택 길이(ms) — 0에서 부드럽게 올라간다. */
    const val ATTACK_MS = 10

    /** 음 끝의 코사인 여운 길이(ms) — 종소리처럼 잦아든다. */
    const val RELEASE_MS = 90

    /** 2배음 가중치 — 작은 스피커에서 맑게 들리도록. */
    const val HARMONIC2_GAIN = 0.18

    /** 3배음 가중치 — "띵"의 또렷한 타격감. */
    const val HARMONIC3_GAIN = 0.05

    /** 몸통 감쇠의 끝값(1 → 이 값) — 종소리 여운. */
    const val DECAY_FLOOR = 0.45

    /** 한 음 — [gapMs] 는 이 음이 끝난 뒤 무음 길이. */
    data class Note(val freqHz: Double, val durationMs: Int, val gapMs: Int = 0)

    /** E5 — `띵` */
    const val E5 = 659.26
    /** C5 — `동~` */
    const val C5 = 523.25

    /** `띵동~` 두 음 — E5(150ms) → C5(380ms), 사이 25ms 무음. */
    fun ddingDongNotes(): List<Note> = listOf(
        Note(E5, durationMs = 150, gapMs = 25),
        Note(C5, durationMs = 380, gapMs = 0)
    )

    /** `띵동~` PCM(모노·16bit). */
    fun ddingDongPcm(): ShortArray = pcm(ddingDongNotes())

    // ── v5.2 (#10): TMAP 스타일 강화 — 600m 예고음 vs 과속 긴박 반복음 ──────────

    /** 예고음 음높이 — 맑고 경쾌한 올라가는 2음 `띠링~` (G5 → D6). */
    const val G5 = 783.99
    const val D6 = 1174.66

    /** 초과 유지 시 더 긴박하게 느껴지도록 약간 높인 시작음(E5 유지 + 몸통 감쇠 강화). */
    const val URGENT_AMPLITUDE = 0.46
    const val ADVANCE_AMPLITUDE = 0.32

    /**
     * v5.2: **600m 단속구간 사전 예고음** — 선명·경쾌한 올라가는 2음 `띠링~`
     * (G5 110ms → D6 280ms, 15ms 간격). 과속 경고 `띵동~`(내려가는 E5→C5)과 확실히 구분된다.
     */
    fun advanceNotes(): List<Note> = listOf(
        Note(G5, durationMs = 110, gapMs = 15),
        Note(D6, durationMs = 280, gapMs = 0)
    )

    /** 600m 예고음 PCM. */
    fun advancePcm(): ShortArray = pcm(
        advanceNotes(), amplitude = ADVANCE_AMPLITUDE, attackMs = 8, releaseMs = 70, decayFloor = 0.55
    )

    /**
     * v5.2: **제한속도 초과 시 긴박감 있는 반복 `띵동~`** — 같은 2음(E5→C5)을
     * 더 짧고 촘촘하게 **두 번 연속**(110ms·240ms + 70ms 간격) 울린다.
     * 초과가 이어지면 [SpeedAlertPolicy.COOLDOWN_MS] 간격으로 다시 반복한다.
     */
    fun urgentDdingDongNotes(): List<Note> = listOf(
        Note(E5, durationMs = 110, gapMs = 15),
        Note(C5, durationMs = 240, gapMs = 65),
        Note(E5, durationMs = 110, gapMs = 15),
        Note(C5, durationMs = 260, gapMs = 0)
    )

    /** 과속 긴박 반복음 PCM. */
    fun urgentDdingDongPcm(): ShortArray = pcm(
        urgentDdingDongNotes(), amplitude = URGENT_AMPLITUDE, attackMs = 6, releaseMs = 70, decayFloor = 0.40
    )

    /**
     * 음 목록 → PCM(모노·16bit).
     *
     * @param amplitude 피크 진폭(0~1)
     * @param attackMs 코사인 어택 길이(ms)
     * @param releaseMs 코사인 여운 길이(ms)
     * @param h2 2배음 가중치
     * @param h3 3배음 가중치
     * @param decayFloor 몸통 감쇠 끝값(0~1)
     */
    fun pcm(
        notes: List<Note>,
        amplitude: Double = AMPLITUDE,
        attackMs: Int = ATTACK_MS,
        releaseMs: Int = RELEASE_MS,
        h2: Double = HARMONIC2_GAIN,
        h3: Double = HARMONIC3_GAIN,
        decayFloor: Double = DECAY_FLOOR,
        sampleRate: Int = SAMPLE_RATE
    ): ShortArray {
        val out = ShortArray(totalSamples(notes, sampleRate))
        val peak = 32767.0 * amplitude.coerceIn(0.0, 1.0)
        val g2 = h2.coerceIn(0.0, 1.0)
        val g3 = h3.coerceIn(0.0, 1.0)
        val floor = decayFloor.coerceIn(0.0, 1.0)
        val norm = waveformPeak(g2, g3)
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
                val env = envelope(i, n, attack, release, floor)
                val wave = sin(step * i) + g2 * sin(2.0 * step * i) + g3 * sin(3.0 * step * i)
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
     *  - 몸통은 1 → [decayFloor] 로 자연스럽게 잦아든다
     * 첫·마지막 샘플이 정확히 0이라 "틱" 잡음이 없다.
     */
    fun envelope(i: Int, n: Int, attack: Int, release: Int, decayFloor: Double = DECAY_FLOOR): Double {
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
        val sustain = 1.0 - (1.0 - decayFloor.coerceIn(0.0, 1.0)) * t
        return a * r * sustain
    }

    /**
     * `sin(x) + h2·sin(2x) + h3·sin(3x)` 의 최대 절댓값 — 진폭 1에 꽉 맞추는 정규화 상수.
     */
    fun waveformPeak(h2: Double, h3: Double): Double {
        if (h2 <= 0.0 && h3 <= 0.0) return 1.0
        var maxV = 0.0
        var x = 0.0
        while (x < 2.0 * PI) {
            val v = abs(sin(x) + h2 * sin(2.0 * x) + h3 * sin(3.0 * x))
            if (v > maxV) maxV = v
            x += 0.0005
        }
        return if (maxV <= 0.0) 1.0 else maxV
    }

    /** 음 목록 전체 샘플 수(무음 간격 포함). */
    fun totalSamples(notes: List<Note>, sampleRate: Int = SAMPLE_RATE): Int =
        notes.sumOf { msToSamples(it.durationMs, sampleRate) + msToSamples(it.gapMs, sampleRate) }

    /** 재생 시간(ms) — AudioTrack 해제 시점을 잡는 데 쓴다. */
    fun durationMs(notes: List<Note> = ddingDongNotes()): Int = notes.sumOf { it.durationMs + it.gapMs }

    /** PCM 피크(절댓값 최대). */
    fun peak(pcm: ShortArray): Int = pcm.maxOfOrNull { abs(it.toInt()) } ?: 0

    /** 피크를 dBFS 로 — `20·log10(peak/32767)`. 조용한 PCM 이면 -120. */
    fun peakDbfs(pcm: ShortArray): Double {
        val p = peak(pcm)
        return if (p <= 0) -120.0 else 20.0 * log10(p / 32767.0)
    }

    private fun msToSamples(ms: Int, sampleRate: Int): Int =
        if (ms <= 0) 0 else (ms.toLong() * sampleRate / 1000L).toInt()
}
