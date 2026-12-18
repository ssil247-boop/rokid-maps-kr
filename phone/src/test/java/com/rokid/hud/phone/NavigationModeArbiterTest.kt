package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.6 실제 길안내 ↔ 가상 테스트 **엄격한 상호 배제**([NavigationModeArbiter])와
 * **경로 요약 출발 1회**(`RouteSummaryGate`) 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"내비안내와 가상운전 겹치지않도록 - 둘중하나만"* · *"경로요약 - 출발시 한번만"*
 */
class NavigationModeArbiterTest {

    @Test
    fun `처음에는 아무 모드도 돌지 않는다`() {
        val a = NavigationModeArbiter()
        assertEquals(GuidanceMode.NONE, a.mode)
        assertTrue(a.canStartReal)
        assertTrue(a.canStartDemo)
        val plan = a.planReal()
        assertFalse(plan.stopReal)
        assertFalse(plan.stopDemo)
        assertEquals(GuidanceMode.REAL, plan.target)
    }

    @Test
    fun `실제 길안내 중 가상 테스트를 시작하려면 실제 안내를 먼저 멈춰야 한다`() {
        val a = NavigationModeArbiter()
        a.markRealStarted()
        assertEquals(GuidanceMode.REAL, a.mode)
        assertFalse("실제 안내 중 가상 테스트 시작 불가", a.canStartDemo)
        assertTrue(a.canStartReal)

        val plan = a.planDemo()
        assertTrue(plan.stopReal)
        assertFalse(plan.stopDemo)
        assertEquals(GuidanceMode.DEMO, plan.target)

        // 실제 안내가 멈춰도(모드가 DEMO 가 아니면) 아직 NONE
        a.onRealStopped()
        assertEquals(GuidanceMode.NONE, a.mode)
        a.markDemoStarted()
        assertFalse("가상 테스트 중 실제 안내 시작 불가", a.canStartReal)
        assertTrue(a.canStartDemo)
    }

    @Test
    fun `가상 테스트 중 실제 길안내를 시작하려면 가상 테스트를 먼저 멈춰야 한다`() {
        val a = NavigationModeArbiter()
        a.markDemoStarted()
        val plan = a.planReal()
        assertTrue(plan.stopDemo)
        assertFalse(plan.stopReal)
        assertEquals(GuidanceMode.REAL, plan.target)

        // 늦게 도착한 데모 중지 콜백이 실제 안내 상태를 지우지 않는다
        a.markRealStarted()
        a.onDemoStopped()
        assertEquals("실제 안내 유지", GuidanceMode.REAL, a.mode)
    }

    @Test
    fun `실제 안내 중 실제 안내를 다시 시작하면 기존 안내를 먼저 멈춘다`() {
        val a = NavigationModeArbiter()
        a.markRealStarted()
        val plan = a.planReal()
        assertTrue(plan.stopReal)
        assertFalse(plan.stopDemo)
    }

    @Test
    fun `reset 은 모든 상태를 비운다`() {
        val a = NavigationModeArbiter()
        a.markDemoStarted()
        a.reset()
        assertEquals(GuidanceMode.NONE, a.mode)
        assertTrue(a.canStartReal)
        assertTrue(a.canStartDemo)
    }

    // ── 경로 요약 1회 ────────────────────────────────────────────────────

    @Test
    fun `경로 요약은 출발 세션의 첫 경로에서만 한 번 읽는다`() {
        val gate = RouteSummaryGate()
        assertFalse("출발 전에는 요약 없음", gate.consume())

        gate.onNavigationStarted()
        // 경로 계산 전에는 아직 아님
        assertFalse(gate.consume())

        gate.onRouteCalculated() // 첫 경로
        assertTrue(gate.isDue())
        assertTrue("첫 경로에서 1회", gate.consume())
        assertFalse("같은 경로에서 두 번 읽지 않는다", gate.consume())

        // 재탐색·경유지 재계산·모드 전환 콜백 — 다시 읽지 않는다
        gate.onRouteCalculated()
        assertFalse("재탐색 요약 없음", gate.consume())
        gate.onRouteCalculated()
        assertFalse(gate.consume())

        // 새 출발(새 세션)이면 다시 한 번
        gate.onNavigationStarted()
        gate.onRouteCalculated()
        assertTrue(gate.consume())
        assertFalse(gate.consume())
    }

    @Test
    fun `첫 경로 전에 여러 번 계산돼도 가장 먼저 적용된 경로에서만 요약한다`() {
        val gate = RouteSummaryGate()
        gate.onNavigationStarted()
        gate.onRouteCalculated()
        assertTrue(gate.consume())
        gate.onRouteCalculated()
        assertFalse(gate.consume())
    }

    @Test
    fun `안내를 중지하면 대기 중인 요약을 버린다`() {
        val gate = RouteSummaryGate()
        gate.onNavigationStarted()
        gate.onRouteCalculated()
        gate.reset()
        assertFalse(gate.isDue())
        assertFalse(gate.consume())
    }
}
