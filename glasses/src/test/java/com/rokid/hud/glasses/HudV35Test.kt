package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.5 **하단 3분할 HUD 왼쪽 아이콘 모드(차량·도보·버스·지하철)와 대중교통 실시간 도착 줄** 규칙 테스트.
 *
 * - `iconMode`(driving/walking/bus/subway)가 구간에 맞게 아이콘 종류로 바뀌고, 빈 값이면 travelMode 로 추정.
 * - 가운데 구역 맨 아래 `transitArrival` 줄(`72번 · 3분 후 도착`)이 다른 요소와 겹치지 않고
 *   상단 2/3 비움을 유지한다.
 */
class HudV35Test {

    private val w = 480f
    private val h = 640f

    // ── 1. 아이콘 모드 판별 ──────────────────────────────────────────────

    @Test
    fun `구간 종류가 차량 도보 버스 지하철 아이콘으로 바뀐다`() {
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode("driving", "driving"))
        assertEquals(HudRenderPolicy.TripleIconMode.WALK, HudRenderPolicy.tripleIconMode("walking", "walking"))
        assertEquals(HudRenderPolicy.TripleIconMode.BUS, HudRenderPolicy.tripleIconMode("bus", "transit"))
        assertEquals(HudRenderPolicy.TripleIconMode.SUBWAY, HudRenderPolicy.tripleIconMode("subway", "transit"))
        // 대소문자·별칭
        // v6.2: 기차(TRAIN)는 별도 TRAIN 아이콘 모드
        assertEquals(HudRenderPolicy.TripleIconMode.TRAIN, HudRenderPolicy.tripleIconMode("TRAIN", "transit"))
        assertEquals(HudRenderPolicy.TripleIconMode.SUBWAY, HudRenderPolicy.tripleIconMode("rail", ""))
        assertEquals(HudRenderPolicy.TripleIconMode.WALK, HudRenderPolicy.tripleIconMode("walk", ""))
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode("car", ""))
    }

    @Test
    fun `아이콘 모드가 비어 있으면 travelMode 로 추정한다 - 구버전 폰 호환`() {
        assertEquals(HudRenderPolicy.TripleIconMode.WALK, HudRenderPolicy.tripleIconMode("", "walking"))
        assertEquals(HudRenderPolicy.TripleIconMode.BUS, HudRenderPolicy.tripleIconMode("", "transit"))
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode("", "driving"))
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode(null, null))
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode("", ""))
    }

    // ── 2. 대중교통 실시간 도착 줄 ────────────────────────────────────────

    @Test
    fun `실시간 도착 줄은 가운데 구역 맨 아래에 있고 상태줄 위다`() {
        val cz = HudRenderPolicy.tripleCenterZone(w, h)
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h)
        val nextTurn = HudRenderPolicy.tripleNextTurnRect(w, h)
        val status = HudRenderPolicy.tripleStatusRect(w, h)
        val cx = (cz[0] + cz[2]) / 2f
        assertEquals("가로 가운데", cx, (r[0] + r[2]) / 2f, 0.01f)
        assertTrue("구역 안", r[0] >= cz[0] - 0.01f && r[2] <= cz[2] + 0.01f)
        assertTrue("다다음 회전 예고 아래", r[1] >= nextTurn[3] - 0.01f)
        assertTrue("상태줄 위", r[3] <= status[1] + 0.01f)
        assertTrue("글자 크기보다 높다", r[3] - r[1] >= HudRenderPolicy.TRIPLE_TRANSIT_ARRIVAL_TEXT_SIZE * 0.9f)
        assertFalse(HudRenderPolicy.rectsIntersect(r, nextTurn))
        assertFalse(HudRenderPolicy.rectsIntersect(r, status))
        assertFalse(HudRenderPolicy.rectsIntersect(r, HudRenderPolicy.tripleMapRect(w, h)))
    }

    @Test
    fun `받은 글이 있을 때만 실시간 도착 줄을 띄운다`() {
        assertTrue(HudRenderPolicy.tripleShowsTransitArrival("72번 · 3분 후 도착"))
        assertTrue(HudRenderPolicy.tripleShowsTransitArrival("1호선 인천행 · 2분 후"))
        assertFalse(HudRenderPolicy.tripleShowsTransitArrival(""))
        assertFalse(HudRenderPolicy.tripleShowsTransitArrival("   "))
        assertFalse(HudRenderPolicy.tripleShowsTransitArrival(null))
    }

    @Test
    fun `v3_5 실시간 도착 줄을 포함해도 하단 3분할은 겹침 0건이고 상단 2분의 1을 비운다`() {
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            for (laneCount in listOf(0, 1, 4, 5)) {
                assertTrue(
                    "${sw}x$sh lane=$laneCount 겹침",
                    HudRenderPolicy.tripleHasNoOverlap(sw, sh, laneCount)
                )
                assertTrue(
                    "${sw}x$sh lane=$laneCount 상단 비움",
                    HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(sw, sh, laneCount)
                )
            }
            val r = HudRenderPolicy.tripleTransitArrivalRect(sw, sh)
            assertTrue("${sw}x$sh 화면 안", r[0] >= 0f && r[2] <= sw + 0.01f && r[1] >= 0f && r[3] <= sh + 0.01f)
        }
        val names = HudRenderPolicy.tripleElementRects(w, h, 4).map { it.first }
        assertTrue("transitArrival 요소", names.contains("transitArrival"))
        assertTrue("eta 요소(아이콘+도착 시각)", names.contains("eta"))
    }

    @Test
    fun `HudState 의 아이콘 모드와 실시간 도착 글 기본값은 없음이다`() {
        val s = HudState()
        assertEquals("", s.iconMode)
        assertEquals("", s.transitArrivalText)
        // 기본 travelMode 는 driving → 승용차 아이콘
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode(s.iconMode, s.travelMode))
    }
}
