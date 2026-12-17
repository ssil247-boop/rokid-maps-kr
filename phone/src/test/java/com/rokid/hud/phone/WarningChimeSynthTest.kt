package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v2.24 티맵식 과속 경고음 — [WarningChimeSynth] PCM 합성 단위 테스트.
 *
 * 사용자 요구: *"과속경고음 티맵처럼 바꿔죠"* — `"삐-비-빅!"` 3연속 상승음 / `"띠-링!"` 2음.
 */
class WarningChimeSynthTest {

    @Test
    fun `과속 경고음은 세 음 300ms 다`() {
        val notes = WarningChimeSynth.overspeedWarningNotes()
        assertEquals(3, notes.size)
        assertEquals(70 + 45 + 70 + 45 + 70, WarningChimeSynth.durationMs(notes))
        val pcm = WarningChimeSynth.overspeedWarningPcm()
        // 44100Hz × 300ms ≈ 13,230 샘플(음마다 샘플 수를 반올림해 몇 개 차이날 수 있다)
        assertTrue(abs(pcm.size - 13_230) <= 10)
        assertEquals(pcm.size, WarningChimeSynth.totalSamples(notes))
    }

    @Test
    fun `과속 주의음은 두 음이다`() {
        val notes = WarningChimeSynth.overspeedNoticeNotes()
        assertEquals(2, notes.size)
        val pcm = WarningChimeSynth.overspeedNoticePcm()
        assertEquals(WarningChimeSynth.totalSamples(notes), pcm.size)
        // 44100Hz × 280ms ≈ 12,348 샘플
        assertTrue(abs(pcm.size - 12_348) <= 10)
        // 두 번째 음이 첫 음보다 높다(띠-링!)
        assertTrue(notes[1].freqHz > notes[0].freqHz)
    }

    @Test
    fun `경고음이 세 음으로 올라간다`() {
        val notes = WarningChimeSynth.overspeedWarningNotes()
        assertTrue(notes[0].freqHz < notes[1].freqHz)
        assertTrue(notes[1].freqHz < notes[2].freqHz)
        // E6(1318) → G6(1568) → B6(1976) 근처
        assertTrue(abs(notes[0].freqHz - 1318.51) < 2.0)
        assertTrue(abs(notes[1].freqHz - 1567.98) < 2.0)
        assertTrue(abs(notes[2].freqHz - 1975.53) < 2.0)
    }

    @Test
    fun `클리핑이 없고 피크가 충분히 크다`() {
        for (pcm in listOf(WarningChimeSynth.overspeedWarningPcm(), WarningChimeSynth.overspeedNoticePcm())) {
            val peak = WarningChimeSynth.peak(pcm)
            assertTrue("피크가 너무 작다: $peak", peak > 10_000)
            assertTrue("클리핑 위험: $peak", peak < 32_000)
            // 16bit 범위를 벗어난 값이 없다
            assertTrue(pcm.all { it > Short.MIN_VALUE && it < Short.MAX_VALUE })
        }
    }

    @Test
    fun `음마다 페이드 인아웃으로 시작과 끝이 0이다`() {
        val pcm = WarningChimeSynth.overspeedWarningPcm()
        // 전체 시작·끝
        assertEquals(0, pcm.first().toInt())
        assertEquals(0, pcm.last().toInt())
        // 6ms 페이드 = 264 샘플 — 첫 샘플 근처는 진폭이 작다
        val fadeSamples = WarningChimeSynth.SAMPLE_RATE * WarningChimeSynth.FADE_MS / 1000
        assertTrue(abs(pcm[1].toInt()) < 1_000)
        assertTrue(abs(pcm[fadeSamples - 1].toInt()) > abs(pcm[1].toInt()))

        // 각 음이 끝나는 지점(무음 간격 직전)도 0에 가깝다 — "틱" 잡음 없음
        var offset = 0
        for (note in WarningChimeSynth.overspeedWarningNotes()) {
            val n = WarningChimeSynth.SAMPLE_RATE * note.durationMs / 1000
            val endSample = pcm[offset + n - 1].toInt()
            assertTrue("음 끝이 0이 아니다: $endSample", abs(endSample) < 200)
            // 무음 간격은 정확히 0
            if (note.gapMs > 0) assertEquals(0, pcm[offset + n].toInt())
            offset += n + WarningChimeSynth.SAMPLE_RATE * note.gapMs / 1000
        }
    }

    @Test
    fun `빈 음 목록은 빈 PCM`() {
        assertEquals(0, WarningChimeSynth.pcm(emptyList()).size)
        assertEquals(0, WarningChimeSynth.durationMs(emptyList()))
    }
}
