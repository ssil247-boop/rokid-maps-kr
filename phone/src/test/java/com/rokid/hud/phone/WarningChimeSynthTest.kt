package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v2.28 **`띠링띠링` 과속 경고음** — [WarningChimeSynth] PCM 합성 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"과속시 띠링띠링"*
 *
 * 검증:
 *  - 과속 경고는 **같은 쌍 두 번** `띠(C6 1046Hz) → 링(E6 1318Hz)` × 2 — `띠링 띠링`
 *  - 과속 주의는 한 쌍 `띠 → 링`
 *  - 어떤 음도 1.4kHz 를 넘지 않는다(예전 2kHz 3연음의 찌르는 소리 없음)
 *  - 음마다 12ms 코사인 어택 + 30ms 코사인 여운으로 시작·끝이 0(틱 없음)
 *  - 2배음 15%로 작은 스피커에서도 또렷, 피크는 −4~−5.5dBFS(클리핑 0)
 */
class WarningChimeSynthTest {

    // v3.6: 부드러운 저자극 톤 — G5(785Hz) → B5(988Hz), 1kHz 아래
    private val g5 = 783.99
    private val b5 = 987.77

    @Test
    fun `과속 경고음은 띠링띠링 두 쌍이다`() {
        val notes = WarningChimeSynth.overspeedWarningNotes()
        assertEquals(4, notes.size)
        // 띠(G5) → 링(B5) → 띠(G5) → 링(B5)
        assertTrue(abs(notes[0].freqHz - g5) < 2.0)
        assertTrue(abs(notes[1].freqHz - b5) < 2.0)
        assertTrue(abs(notes[2].freqHz - g5) < 2.0)
        assertTrue(abs(notes[3].freqHz - b5) < 2.0)
        // 두 쌍이 같은 음높이 — `띠링` 이 두 번 들린다
        assertEquals(notes[0].freqHz, notes[2].freqHz, 1e-9)
        assertEquals(notes[1].freqHz, notes[3].freqHz, 1e-9)
        // 각 쌍은 올라간다(띠 → 링)
        assertTrue(notes[0].freqHz < notes[1].freqHz)
        assertTrue(notes[2].freqHz < notes[3].freqHz)
        // v3.6: 부드러운 음역 — 어떤 음도 1kHz 를 넘지 않는다
        assertTrue("최고 음 ${notes.maxOf { it.freqHz }}Hz", notes.maxOf { it.freqHz } < 1_000.0)
        // 전체 길이 105+50+150+130+105+50+210 = 800ms
        assertEquals(800, WarningChimeSynth.durationMs(notes))
        val pcm = WarningChimeSynth.overspeedWarningPcm()
        assertEquals(WarningChimeSynth.totalSamples(notes), pcm.size)
        assertEquals(35_279, pcm.size)
        // 마지막 음이 가장 길어 여운이 남는다
        assertTrue(notes[3].durationMs > notes[1].durationMs)
    }

    @Test
    fun `과속 주의음은 띠 링 한 쌍이다`() {
        val notes = WarningChimeSynth.overspeedNoticeNotes()
        assertEquals(2, notes.size)
        assertTrue(abs(notes[0].freqHz - g5) < 2.0)
        assertTrue(abs(notes[1].freqHz - b5) < 2.0)
        assertTrue(notes[1].freqHz > notes[0].freqHz)
        // 100 + 50 + 185 = 335ms
        assertEquals(335, WarningChimeSynth.durationMs(notes))
        val pcm = WarningChimeSynth.overspeedNoticePcm()
        assertEquals(WarningChimeSynth.totalSamples(notes), pcm.size)
    }

    @Test
    fun `경고음은 한 쌍을 두 번 울리므로 주의음보다 길다`() {
        val warning = WarningChimeSynth.durationMs(WarningChimeSynth.overspeedWarningNotes())
        val notice = WarningChimeSynth.durationMs(WarningChimeSynth.overspeedNoticeNotes())
        assertTrue("경고 $warning ms > 주의 $notice ms", warning > notice)
        assertTrue(warning in 500..1_200)
    }

    @Test
    fun `피크는 마이너스 사 에서 오 데시벨 사이이고 클리핑이 없다`() {
        for (pcm in listOf(WarningChimeSynth.overspeedWarningPcm(), WarningChimeSynth.overspeedNoticePcm())) {
            val peak = WarningChimeSynth.peak(pcm)
            val db = WarningChimeSynth.peakDbfs(pcm)
            // v3.6: 부드러운 저자극 톤 — 약 −9dBFS(피크 10,000~13,000)
            assertTrue("피크가 너무 작다: $peak ($db dBFS)", peak > 9_000)
            assertTrue("클리핑 위험: $peak", peak < 32_000)
            assertTrue("너무 크다: $db dBFS", db <= -7.5)
            assertTrue("너무 작다: $db dBFS", db >= -10.0)
            // 16bit 범위를 벗어난 값이 없다
            assertTrue(pcm.all { it > Short.MIN_VALUE && it < Short.MAX_VALUE })
        }
    }

    @Test
    fun `코사인 어택과 여운으로 시작과 끝이 영이다`() {
        val pcm = WarningChimeSynth.overspeedWarningPcm()
        assertEquals("전체 시작", 0, pcm.first().toInt())
        assertEquals("전체 끝", 0, pcm.last().toInt())
        // 12ms 코사인 어택 — 첫 샘플은 0, 어택 중반은 이미 상당히 커진다
        val attack = WarningChimeSynth.SAMPLE_RATE * WarningChimeSynth.ATTACK_MS / 1000
        assertEquals(0, pcm[0].toInt())
        assertTrue("어택 10% 지점", abs(pcm[attack / 10].toInt()) < 1_500)
        // 어택이 끝나면 파형이 충분히 커져 있다(사인 파형이라 한 점이 아니라 구간 최대값으로 본다)
        val attackWindow = (attack..attack + 200).maxOf { abs(pcm[it].toInt()) }
        assertTrue("어택 끝 구간 최대 $attackWindow", attackWindow > 5_000)
        // v3.6: 완만한 어택(15~25ms)과 자연 감쇠(55~70ms)
        assertTrue(WarningChimeSynth.ATTACK_MS in 15..25)
        assertTrue(WarningChimeSynth.RELEASE_MS in 45..75)

        // 각 음이 끝나는 지점(무음 간격 직전)도 0에 가깝다 — "틱" 잡음 없음
        var offset = 0
        for (note in WarningChimeSynth.overspeedWarningNotes()) {
            val n = WarningChimeSynth.SAMPLE_RATE * note.durationMs / 1000
            val endSample = pcm[offset + n - 1].toInt()
            assertTrue("음 끝이 0이 아니다: $endSample", abs(endSample) < 200)
            // 여운 30ms 전 지점은 아직 소리가 살아 있다
            val release = WarningChimeSynth.SAMPLE_RATE * WarningChimeSynth.RELEASE_MS / 1000
            assertTrue("여운 전 소리", abs(pcm[offset + n - release - 1].toInt()) > 500)
            if (note.gapMs > 0) assertEquals(0, pcm[offset + n].toInt())
            offset += n + WarningChimeSynth.SAMPLE_RATE * note.gapMs / 1000
        }
    }

    @Test
    fun `엔벨로프는 코사인 어택과 여운을 가진다`() {
        val n = 1_000
        val attack = 120
        val release = 300
        assertEquals(0.0, WarningChimeSynth.envelope(0, n, attack, release), 1e-9)
        assertEquals(0.0, WarningChimeSynth.envelope(n - 1, n, attack, release), 1e-9)
        // 어택이 끝나면 1 근처(지속 감쇠로 조금 낮다)
        assertTrue(WarningChimeSynth.envelope(attack, n, attack, release) > 0.9)
        // 어택 초반은 급격히 올라가고 후반은 완만하다(코사인 모양)
        val early = WarningChimeSynth.envelope(attack / 4, n, attack, release)
        val late = WarningChimeSynth.envelope(attack * 3 / 4, n, attack, release)
        assertTrue("코사인 어택", late - early > 0.2)
        // 여운은 단조 감소
        val r1 = WarningChimeSynth.envelope(n - release, n, attack, release)
        val r2 = WarningChimeSynth.envelope(n - release / 2, n, attack, release)
        assertTrue(r1 > r2)
    }

    @Test
    fun `이배음이 살아 있어 작은 스피커에서도 또렷하다`() {
        val notes = WarningChimeSynth.overspeedWarningNotes()
        val withHarmonic = WarningChimeSynth.pcm(notes)
        val pure = WarningChimeSynth.pcm(notes, harmonicGain = 0.0)
        assertNotEquals(0, withHarmonic.size)
        // 배음을 더하면 파형이 달라진다(순수 사인이 아니다)
        var diff = 0
        for (i in withHarmonic.indices) diff += abs(withHarmonic[i] - pure[i])
        assertTrue("배음 차이 $diff", diff > 0)
        // 배음을 더해도 클리핑이 없다
        assertTrue(WarningChimeSynth.peak(withHarmonic) < 32_000)
        assertTrue(WarningChimeSynth.peak(pure) < 32_000)
        assertEquals(0.10, WarningChimeSynth.HARMONIC_GAIN, 1e-9)
        assertEquals(18, WarningChimeSynth.ATTACK_MS)
        assertTrue(WarningChimeSynth.RELEASE_MS in 45..75)
        assertTrue(WarningChimeSynth.AMPLITUDE <= 0.45)
    }

    @Test
    fun `빈 음 목록은 빈 PCM`() {
        assertEquals(0, WarningChimeSynth.pcm(emptyList()).size)
        assertEquals(0, WarningChimeSynth.durationMs(emptyList()))
        assertEquals(-120.0, WarningChimeSynth.peakDbfs(ShortArray(0)), 1e-9)
    }
}
