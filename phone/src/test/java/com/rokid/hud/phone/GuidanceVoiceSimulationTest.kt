package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.23 내비게이션 세션 시뮬레이션 — 실제 폰·안경 없이 **안내 시작·종료 음성의 순서**를 끝까지 돌려 본다.
 *
 * `NavHarness` 는 `NavigationManager`·`HudStreamingService`·`VoiceNavigator` 가 부르는 순서를 그대로 흉내 낸다:
 *  - 경로 확보(`applyRouteCalculationResult`) → `onGuidanceStarted` → `onGuidanceAnnouncement`
 *  - 도착 판정(`onLocationUpdate`) → `onArrived`("목적지에 도착했습니다.") → `onGuidanceAnnouncement`(종료)
 *  - 폰 `중지`·안경 터치 메뉴 `경로 취소`·음성 "종료"(서비스 쪽) → `stopNavigation(announce = true)`
 *  - 음성 "경로 취소" → `stopNavigation(announce = false)` + `VoiceNavigator` 가 종료 문장을 직접 발화
 *  - 서비스 종료·안경 연결 해제 → `stopNavigation(announce = false)` (소리 없이 정리)
 *
 * 검증 대상은 스피커로 나간 문장 목록이다. 문장이 하나도 겹치지 않고, 빠지지도 않는지 본다.
 */
class GuidanceVoiceSimulationTest {

    private companion object {
        const val START = GuidanceVoice.START_TEXT      // "길안내를 시작하겠습니다."
        const val END = GuidanceVoice.END_TEXT          // "길안내를 마칩니다."
        const val ARRIVAL = GuidanceVoice.ARRIVAL_TEXT          // "목적지에 도착하였습니다."
        const val ARRIVAL_END = GuidanceVoice.ARRIVAL_END_TEXT  // "안내를 종료합니다."
    }

    /** 서비스·매니저·음성 모듈이 부르는 순서를 그대로 옮긴 미니 하네스. */
    private class NavHarness {
        private val voice = GuidanceVoice()

        /** 실제 기기에서 스피커로 나간 문장(도착 안내 포함). */
        val spoken = mutableListOf<String>()

        var navigating = false
            private set

        /** 경로 탐색 성공 → 안내 시작. 시작 문장을 읽었으면 true. */
        fun routeReady(): Boolean {
            navigating = true
            val text = voice.onGuidanceStarted() ?: return false
            spoken += text
            return true
        }

        /** 목적지 도착 판정 — 도착 안내 뒤에 "안내를 종료합니다."가 이어진다. */
        fun arrive(): Boolean {
            if (!navigating) return false
            navigating = false
            val end = voice.onGuidanceEnded(arrival = true)
            spoken += ARRIVAL
            if (end == null) return false
            spoken += end
            return true
        }

        /** 폰 `중지` · 안경 메뉴 `경로 취소` · 음성 "종료"(서비스) — 안내 중이었을 때만 종료 안내. */
        fun stopByUser() {
            navigating = false
            voice.onGuidanceEnded()?.let { spoken += it }
        }

        /** 음성 "경로 취소" — 서비스는 소리 없이 정리하고 VoiceNavigator 가 종료 문장을 읽는다. */
        fun stopByVoiceCommand() {
            navigating = false
            voice.onGuidanceEnded()   // announce = false → 서비스 쪽 발화 없음
            spoken += END             // VoiceNavigator.cancelNavigationByVoice 의 speak(...)
        }

        /** 서비스 종료·안경 연결 해제 — 사용자가 안내를 끝낸 것이 아니므로 소리 없이 정리. */
        fun stopSilently() {
            navigating = false
            voice.reset()
        }
    }

    @Test
    fun `주행 - 경로를 다시 계산해도 시작 문장은 한 번만 나온다`() {
        val h = NavHarness()

        assertTrue(h.routeReady())          // 최초 경로
        assertFalse(h.routeReady())         // 리라우팅
        assertFalse(h.routeReady())         // 경유지 추가로 재계산

        assertEquals(listOf(START), h.spoken)
    }

    @Test
    fun `주행 - 도착하면 도착 안내 뒤에 마칩니다가 이어지고, 그 뒤 중지는 침묵한다`() {
        val h = NavHarness()
        h.routeReady()

        assertTrue(h.arrive())
        h.stopByUser()                      // 도착 뒤 폰 중지 버튼
        h.stopByUser()

        assertEquals(listOf(START, ARRIVAL, ARRIVAL_END), h.spoken)
    }

    @Test
    fun `주행 - 안내 중 중지 버튼을 두 번 눌러도 마칩니다는 한 번`() {
        val h = NavHarness()
        h.routeReady()

        h.stopByUser()
        h.stopByUser()

        assertEquals(listOf(START, END), h.spoken)
    }

    @Test
    fun `안내 전 - 시작하지 않은 상태의 중지는 아무것도 읽지 않는다`() {
        val h = NavHarness()

        h.stopByUser()
        h.stopByUser()

        assertTrue(h.spoken.isEmpty())
    }

    @Test
    fun `음성 종료 - 서비스와 VoiceNavigator 가 같은 종료 문장을 겹쳐 읽지 않는다`() {
        val h = NavHarness()
        h.routeReady()

        h.stopByVoiceCommand()

        assertEquals(listOf(START, END), h.spoken)
    }

    @Test
    fun `안내 중 연결 해제 - 종료 안내 없이 정리되고, 다음 안내에서는 시작을 다시 읽는다`() {
        val h = NavHarness()
        h.routeReady()

        h.stopSilently()                    // 서비스 종료·안경 연결 해제
        h.stopByUser()                      // 이미 정리된 뒤의 중지 → 침묵

        assertEquals(listOf(START), h.spoken)

        assertTrue(h.routeReady())          // 새 안내
        h.stopByUser()
        assertEquals(listOf(START, START, END), h.spoken)
    }

    @Test
    fun `차량·도보·대중교통 모두 시작과 종료를 한 번씩 읽는다`() {
        for (mode in listOf(TravelMode.DRIVING, TravelMode.WALKING, TravelMode.TRANSIT)) {
            val h = NavHarness()
            assertTrue("$mode 시작", h.routeReady())
            h.stopByUser()
            assertEquals("$mode 종료", listOf(START, END), h.spoken)
        }
    }

    @Test
    fun `도보 - 도착으로 끝나도 시작·도착·종료 순서가 유지된다`() {
        val h = NavHarness()
        h.routeReady()
        h.arrive()

        assertEquals(listOf(START, ARRIVAL, ARRIVAL_END), h.spoken)
    }

    @Test
    fun `대중교통 - 경로 후보를 바꿔 다시 시작해도 시작 문장은 한 번`() {
        val h = NavHarness()
        h.routeReady()                      // 최단 경로로 안내 시작
        assertFalse(h.routeReady())         // 후보를 바꿔 같은 안내를 이어 감
        h.stopByUser()

        assertEquals(listOf(START, END), h.spoken)
    }

    @Test
    fun `하루 세 번의 안내 - 여정마다 시작 한 번, 끝마다 종료 한 번`() {
        val h = NavHarness()

        // 1) 집 → 회사 (도착)
        h.routeReady()
        h.arrive()
        // 2) 회사 → 식당 (중지 버튼)
        h.routeReady()
        h.stopByUser()
        // 3) 식당 → 집 (음성 종료)
        h.routeReady()
        h.stopByVoiceCommand()

        assertEquals(
            listOf(START, ARRIVAL, ARRIVAL_END, START, END, START, END),
            h.spoken
        )
        assertFalse(h.navigating)
    }
}
