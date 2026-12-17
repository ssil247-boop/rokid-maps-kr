package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.24 목적지 도착 시 **안내 자동 종료** — [ArrivalGuidePolicy] 단위 테스트.
 *
 * 사용자 요구: *"도착시 내비안내종료하구"* · *"도착시 목적지에 도착하였습니다. 안내를 종료합니다. 음성안내해죠."*
 *
 * 검증:
 *  - 도착하면 "목적지에 도착하였습니다." + "안내를 종료합니다."를 **한 번씩, 그 순서로**
 *  - 지연(기본 4초) 뒤 HUD·폰 상태 정리를 **한 번만** 예약
 *  - 도착 이벤트가 중복돼도 다시 계획하지 않음
 *  - 정리 전에 새 안내를 시작하면 정리를 취소(새 안내를 지우지 않음)
 *  - 사용자가 중지한 경우에는 도착 문구 대신 기존 "길안내를 마칩니다."
 */
class ArrivalGuidePolicyTest {

    @Test
    fun `도착하면 도착 안내와 종료 안내를 한 번씩 계획한다`() {
        val p = ArrivalGuidePolicy()
        p.onNavigationStarted(1)

        val plan = p.onArrived(1, 10_000L)
        assertNotNull(plan)
        assertTrue(plan!!.announceArrival)
        assertTrue(plan.announceEnd)
        assertEquals(10_000L + ArrivalGuidePolicy.DEFAULT_TEARDOWN_DELAY_MS, plan.teardownAtMs)
        assertEquals(14_000L, p.teardownAtMs())

        // 같은 도착 이벤트가 또 와도 두 번 계획하지 않는다
        assertNull(p.onArrived(1, 10_500L))
        assertTrue(p.isTeardownPending())
    }

    @Test
    fun `정리는 지연 시간이 지난 뒤 한 번만 한다`() {
        val p = ArrivalGuidePolicy(teardownDelayMs = 4_000L)
        p.onNavigationStarted(7)
        val plan = p.onArrived(7, 0L)!!
        assertEquals(GuidanceVoice.ARRIVAL_TEXT, ArrivalGuidePolicy.ARRIVAL_TEXT)
        assertEquals("목적지에 도착하였습니다.", ArrivalGuidePolicy.ARRIVAL_TEXT)
        assertEquals("안내를 종료합니다.", GuidanceVoice.ARRIVAL_END_TEXT)

        // 아직 이르면 정리하지 않는다
        assertFalse(p.shouldTeardown(7, plan.teardownAtMs - 1))
        assertTrue(p.isTeardownPending())
        // 때가 되면 한 번
        assertTrue(p.shouldTeardown(7, plan.teardownAtMs))
        // 두 번째는 false (중복 정리 방지)
        assertFalse(p.shouldTeardown(7, plan.teardownAtMs + 100))
        assertFalse(p.isTeardownPending())
    }

    @Test
    fun `정리 전에 새 안내를 시작하면 도착 정리를 취소한다`() {
        val p = ArrivalGuidePolicy()
        p.onNavigationStarted(1)
        p.onArrived(1, 0L)
        assertTrue(p.isTeardownPending())

        // 사용자가 곧바로 새 목적지로 안내를 시작했다
        p.onNavigationStarted(2)
        assertFalse(p.isTeardownPending())
        assertFalse(p.shouldTeardown(2, 100_000L))
        // 이전 세션으로 온 늦은 확인도 무시
        assertFalse(p.shouldTeardown(1, 100_000L))
    }

    @Test
    fun `이전 세션의 도착 이벤트는 무시한다`() {
        val p = ArrivalGuidePolicy()
        p.onNavigationStarted(3)
        assertNull(p.onArrived(2, 0L))
        assertFalse(p.isTeardownPending())
    }

    @Test
    fun `중지로 끝난 안내는 도착 정리를 남기지 않는다`() {
        val p = ArrivalGuidePolicy()
        p.onNavigationStarted(1)
        p.onArrived(1, 0L)
        p.onNavigationStopped()
        assertFalse(p.isTeardownPending())
        assertFalse(p.shouldTeardown(1, 100_000L))
    }

    @Test
    fun `도착 뒤 새 여정을 시작하면 다시 도착 안내를 한다`() {
        val p = ArrivalGuidePolicy(teardownDelayMs = 1_000L)
        p.onNavigationStarted(1)
        assertNotNull(p.onArrived(1, 0L))
        assertTrue(p.shouldTeardown(1, 1_000L))

        // 두 번째 여정
        p.onNavigationStarted(2)
        val second = p.onArrived(2, 50_000L)
        assertNotNull(second)
        assertTrue(second!!.announceArrival)
        assertEquals(51_000L, second.teardownAtMs)
    }
}
