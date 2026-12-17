package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.0 도착 예정 시각(`etaMinutes`) 계산 — 안경 하단 3분할 HUD 왼쪽 `🚗 HH:MM`.
 *  - [EtaEstimator] 순수 계산: 지금 스텝 남은 비율 + 뒤 스텝 소요 시간 합
 *  - 가상 체험([NavigationDemoPlayer.remainingEtaMinutes]) 타임라인 남은 시간
 */
class EtaEstimatorV30Test {

    private fun span(d: Double, s: Double) = EtaEstimator.StepSpan(d, s)

    @Test
    fun `지금 스텝 남은 비율과 뒤 스텝 소요 시간을 더해 분으로 올림한다`() {
        // 스텝0: 1000m/60s, 스텝1: 2000m/120s, 스텝2: 도착 0/0
        val steps = listOf(span(1000.0, 60.0), span(2000.0, 120.0), span(0.0, 0.0))
        // 스텝0을 절반(500m) 지났다 → 30s + 120s = 150s → 2.5분 → 3분
        assertEquals(3, EtaEstimator.remainingEtaMinutes(steps, 0, 500.0, 11.1))
        // 스텝0 시작 → 60 + 120 = 180s = 3분
        assertEquals(3, EtaEstimator.remainingEtaMinutes(steps, 0, 1000.0, 11.1))
        // 스텝1 시작(2000m 남음) → 120s = 2분
        assertEquals(2, EtaEstimator.remainingEtaMinutes(steps, 1, 2000.0, 11.1))
    }

    @Test
    fun `소요 시간이 없으면 남은 거리와 평균 속도로 어림한다`() {
        // 차량 40km/h ≈ 11.1m/s — 2500m 남음 → 225s → 3.75분 → 4분
        val steps = listOf(span(1000.0, 0.0), span(2000.0, 0.0), span(0.0, 0.0))
        assertEquals(4, EtaEstimator.remainingEtaMinutes(steps, 0, 500.0, 11.1))
        // 도보 1.3m/s — 100m → 76.9s → 2분
        assertEquals(2, EtaEstimator.remainingEtaMinutes(listOf(span(100.0, 0.0), span(0.0, 0.0)), 0, 100.0, 1.3))
    }

    @Test
    fun `경로가 없으면 -1 이고 도착 상태면 0 이다`() {
        assertEquals(-1, EtaEstimator.remainingEtaMinutes(emptyList(), 0, 0.0, 11.1))
        // 마지막(도착) 스텝 — 남은 거리·시간 0 → 0
        val arrived = listOf(span(1000.0, 60.0), span(0.0, 0.0))
        assertEquals(0, EtaEstimator.remainingEtaMinutes(arrived, 1, 0.0, 11.1))
        // 아주 조금 남았으면 최소 1분
        assertEquals(1, EtaEstimator.remainingEtaMinutes(listOf(span(500.0, 30.0), span(0.0, 0.0)), 0, 5.0, 11.1))
    }

    @Test
    fun `스텝 번호가 범위를 벗어나도 안전하다`() {
        val steps = listOf(span(1000.0, 60.0), span(0.0, 0.0))
        assertEquals(1, EtaEstimator.remainingEtaMinutes(steps, -5, 1000.0, 11.1))
        assertEquals(0, EtaEstimator.remainingEtaMinutes(steps, 99, 0.0, 11.1))
    }

    @Test
    fun `가상 체험은 타임라인 끝까지 남은 시간을 분으로 준다`() {
        val demo = NavigationDemoPlayer(TravelMode.DRIVING)
        val endMs = demo.segments.last().endMs
        val start = demo.remainingEtaMinutes(0)
        assertEquals(((endMs + 59_999) / 60_000), start)
        assertTrue("처음이 중간보다 길다", start >= demo.remainingEtaMinutes(endMs / 2))
        assertEquals("끝나면 0", 0, demo.remainingEtaMinutes(endMs))
        assertEquals("끝난 뒤에도 음수 없음", 0, demo.remainingEtaMinutes(endMs + 5_000))
        // 줄어든다
        assertTrue(demo.remainingEtaMinutes(endMs - 60_000) >= 1)
    }
}
