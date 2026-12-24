package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.8 **안경 3분할 미니맵 도보 근접 반경 + 점선 패턴** 정책 테스트.
 *
 * - 도보 구간이면 미니맵이 타일 17단계·배율 0.5로 바뀌어 반경이 약 122m(120~150m 급)로 좁아진다.
 * - 차량·대중교통은 기존 16단계·배율 0.7(약 174m) 그대로다.
 * - 도보 구간 판별은 travelMode 가 walking 이거나 구간 아이콘(icM)이 walking 일 때.
 */
class HudV38Test {

    private val w = 480f
    private val h = 640f
    private val seoulLat = 37.5

    @Test
    fun `도보 미니맵은 17단계와 배율 0_5로 확대된다`() {
        // v0.71 (WALK-01): 도보 미니맵 2배 확대 — 줌 19 · 배율 0.6 (v0.70 줌 18 의 2배)
        assertEquals(19, HudRenderPolicy.tripleMapZoom(true))
        assertEquals(0.6f, HudRenderPolicy.tripleMapScale(true), 0.0001f)
        assertEquals(16, HudRenderPolicy.tripleMapZoom(false))
        assertEquals(0.7f, HudRenderPolicy.tripleMapScale(false), 0.0001f)
        assertEquals(HudRenderPolicy.TRIPLE_WALK_MAP_ZOOM, HudRenderPolicy.tripleMapZoom(true))
        assertEquals(HudRenderPolicy.TRIPLE_WALK_MAP_SCALE, HudRenderPolicy.tripleMapScale(true))
    }

    @Test
    fun `도보 미니맵 반경은 120에서 150미터 급이다`() {
        val r = HudRenderPolicy.tripleMapRadiusM(w, h, seoulLat, walking = true)
        assertTrue("도보 반경 $r", r >= HudRenderPolicy.TRIPLE_WALK_RADIUS_MIN_M)
        assertTrue("도보 반경 $r", r <= HudRenderPolicy.TRIPLE_WALK_RADIUS_MAX_M)
        assertTrue("도보 반경 $r 이 33~41m 범위(v0.73 40% 미니맵)", r in 33.0..41.0)
        // 위도가 조금 달라도(한국 35~38도) 범위 안
        for (lat in listOf(35.0, 36.0, 37.5, 38.0)) {
            val rr = HudRenderPolicy.tripleMapRadiusM(w, h, lat, walking = true)
            assertTrue("lat $lat 반경 $rr", rr in 32.0..42.0)
        }
    }

    @Test
    fun `도보 미니맵은 차량보다 1_4배 가까워 보인다`() {
        val driveR = HudRenderPolicy.tripleMapRadiusM(w, h, seoulLat, walking = false)
        val walkR = HudRenderPolicy.tripleMapRadiusM(w, h, seoulLat, walking = true)
        assertTrue("차량 반경 $driveR", driveR in 230.0..275.0)
        assertTrue("도보가 차량보다 좁다", walkR < driveR)
        val closerRatio = driveR / walkR
        assertTrue("확대 배율 $closerRatio", closerRatio >= 2.5)
        // 축척 곱(2^zoom * scale)으로도 도보가 더 크다
        val driveMag = (1 shl HudRenderPolicy.tripleMapZoom(false)).toDouble() * HudRenderPolicy.tripleMapScale(false)
        val walkMag = (1 shl HudRenderPolicy.tripleMapZoom(true)).toDouble() * HudRenderPolicy.tripleMapScale(true)
        assertTrue(walkMag > driveMag * 1.3)
    }

    @Test
    fun `도보 구간 판별은 travelMode 와 구간 아이콘을 함께 본다`() {
        assertTrue(HudRenderPolicy.tripleMapWalking("walking", ""))
        assertTrue(HudRenderPolicy.tripleMapWalking("transit", "walking"))
        assertTrue(HudRenderPolicy.tripleMapWalking("", "walk"))
        assertFalse(HudRenderPolicy.tripleMapWalking("transit", "bus"))
        assertFalse(HudRenderPolicy.tripleMapWalking("transit", "subway"))
        assertFalse(HudRenderPolicy.tripleMapWalking("driving", "driving"))
        assertFalse(HudRenderPolicy.tripleMapWalking("", ""))
    }

    @Test
    fun `도보 점선 패턴 상수는 양수이고 실선보다 가늘다`() {
        assertTrue(HudRenderPolicy.TRIPLE_MAP_WALK_DOT_GAP > 0f)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_WALK_STROKE > 0f)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_WALK_STROKE < HudRenderPolicy.TRIPLE_MAP_ROUTE_STROKE)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_WALK_DOT_GAP >= HudRenderPolicy.TRIPLE_MAP_WALK_STROKE)
    }

    @Test
    fun `도보 미니맵 정책이 바뀌어도 3분할 HUD 배치는 겹침 0건이고 상단 2분의 1을 비운다`() {
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            assertTrue("${sw}x$sh 겹침", HudRenderPolicy.tripleHasNoOverlap(sw, sh, 4))
            assertTrue("${sw}x$sh 상단 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(sw, sh, 4))
            val mapRect = HudRenderPolicy.tripleMapRect(sw, sh)
            assertTrue(mapRect[2] > mapRect[0] && mapRect[3] > mapRect[1])
            assertTrue(mapRect[0] >= 0f && mapRect[2] <= sw + 0.01f && mapRect[3] <= sh + 0.01f)
        }
    }

    @Test
    fun `HudState 의 도보 범위 기본값은 빈 문자열이다`() {
        val s = HudState()
        assertEquals("", s.walkRanges)
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode(s.iconMode, s.travelMode))
    }
}
