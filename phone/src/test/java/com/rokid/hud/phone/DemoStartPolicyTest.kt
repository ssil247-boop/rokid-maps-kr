package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v3.4 **가상 테스트 즉시 시작** 단위 테스트 — [DemoStartPolicy] 와 [DemoStartLocation].
 *
 * 사용자 요청(2026-12-18): *"장소 검색후, 가상테스트 바로 안되고 길안내후 경로취소해야 테스트버튼 작동하는것 같은데, 원인확인해봐."*
 *
 * 원인: 장소를 새로 검색해 고르면 화면만 경로 카드로 바꾸고 켜져 있던 길안내를 끝내지 않아
 * `isNavigating` 이 true 로 남았고, 가상 테스트가 "길안내 중"이라며 거부됐다. 경로 취소 버튼은 숨겨진
 * 카드 안에 있어서 다시 길안내를 시작해 취소해야만 풀렸다.
 *
 * 검증: 어떤 상태에서 눌러도 바로 시작한다(길안내 중이면 먼저 조용히 끝내고 시작).
 */
class DemoStartPolicyTest {

    @Test
    fun `장소 검색 직후 서비스가 준비돼 있으면 바로 가상 테스트를 시작한다`() {
        val plan = DemoStartPolicy.plan(
            serviceReady = true, demoRunning = false, serviceDemoRunning = false, isNavigating = false
        )
        assertTrue(plan.startDemo)
        assertFalse("길안내가 없으니 끌 것도 없다", plan.stopNavigation)
        assertFalse(plan.stopDemo)
        assertFalse(plan.pendingService)
    }

    @Test
    fun `예전 길안내가 켜져 있어도 거부하지 않고 먼저 끝낸 뒤 시작한다`() {
        val plan = DemoStartPolicy.plan(
            serviceReady = true, demoRunning = false, serviceDemoRunning = false, isNavigating = true
        )
        assertTrue("가상 테스트를 바로 시작", plan.startDemo)
        assertTrue("켜져 있던 실제 길안내는 먼저 끝낸다", plan.stopNavigation)
        assertFalse(plan.stopDemo)
    }

    @Test
    fun `서비스가 아직 없으면 먼저 띄우고 연결되면 다시 결정한다`() {
        val plan = DemoStartPolicy.plan(
            serviceReady = false, demoRunning = false, serviceDemoRunning = false, isNavigating = false
        )
        assertTrue(plan.pendingService)
        assertFalse(plan.startDemo)
        assertFalse(plan.stopNavigation)
    }

    @Test
    fun `가상 체험이 돌고 있으면 누를 때 멈춘다`() {
        for (running in listOf(true to false, false to true, true to true)) {
            val plan = DemoStartPolicy.plan(
                serviceReady = true, demoRunning = running.first, serviceDemoRunning = running.second, isNavigating = false
            )
            assertTrue("$running → 중지", plan.stopDemo)
            assertFalse("$running → 새로 시작하지 않는다", plan.startDemo)
        }
    }

    @Test
    fun `가상 체험 출발지는 서비스 위치를 먼저 쓰고 없으면 마지막 알려진 위치를 쓴다`() {
        val fromService = DemoStartLocation.resolve(37.45, 126.70, 37.50, 126.90)
        assertEquals(37.45, fromService.first, 1e-9)
        assertEquals(126.70, fromService.second, 1e-9)

        val fromLastKnown = DemoStartLocation.resolve(0.0, 0.0, 37.50, 126.90)
        assertEquals(37.50, fromLastKnown.first, 1e-9)
        assertEquals(126.90, fromLastKnown.second, 1e-9)
    }

    @Test
    fun `위치가 전혀 없어도 0,0 으로 경로를 계산하지 않고 기본 인천 좌표를 쓴다`() {
        val base = DemoStartLocation.resolve(0.0, 0.0, 0.0, 0.0)
        assertTrue(abs(base.first - NavigationDemoPlayer.DEFAULT_BASE_LAT) < 1e-9)
        assertTrue(abs(base.second - NavigationDemoPlayer.DEFAULT_BASE_LNG) < 1e-9)
        // 범위를 벗어난 값도 버린다
        val invalid = DemoStartLocation.resolve(200.0, 0.0, Double.NaN, 126.7)
        assertEquals(NavigationDemoPlayer.DEFAULT_BASE_LAT, invalid.first, 1e-9)
    }
}
