package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.TrafficInfoPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.9 안경 HUD 테스트 — ① 속도별 탄력 화살표·차선 게이트 ·
 * ⑤ 3분할 맨 우측 미니맵 위치 대칭·오프셋 안전 범위 · ⑦ 회전교차로 표시 · ⑧ 교통 혼잡 구간 · 480×640 겹침 0.
 */
class V59GlassesTest {

    private val w = 480f
    private val h = 640f

    // ── ⑤ 하단 3분할 맨 우측 미니맵 위치 ───────────────────────────────────

    @Test
    fun `3분할 미니맵은 오른쪽 구역 안에 좌우 대칭으로 놓이고 중심이 구역 중심과 같다`() {
        val right = HudRenderPolicy.tripleRightZone(w, h)
        val map = HudRenderPolicy.tripleMapRect(w, h)
        assertEquals("왼쪽 여백", HudRenderPolicy.TRIPLE_MAP_SIDE_MARGIN, map[0] - right[0], 1e-4f)
        assertEquals("오른쪽 여백", HudRenderPolicy.TRIPLE_MAP_SIDE_MARGIN, right[2] - map[2], 1e-4f)
        val rightCenter = (right[0] + right[2]) / 2f
        val mapCenter = (map[0] + map[2]) / 2f
        assertEquals("미니맵 중심 = 오른쪽 구역 중심", rightCenter, mapCenter, 1e-4f)
        // v0.71 (WALK-01) 도보 미니맵 2배 확대(줌 19·배율 0.6) — 반경 22~29m
        val r = HudRenderPolicy.tripleMapRadiusM(w, h, 37.5, walking = true)
        assertTrue("도보 반경 $r", r in 22.0..29.0)
        // 화면 안에 완전히 들어온다
        assertTrue(map[0] >= 0f && map[1] >= 0f && map[2] <= w && map[3] <= h)
    }

    @Test
    fun `3분할 좌우 이동값은 미니맵이 화면 밖으로 잘리지 않는 범위로 제한된다`() {
        // +100 으로 밀어도 오른쪽 미니맵이 화면 안에 남는다(최대 +2px)
        val pos = HudRenderPolicy.safeHudOffsetX(w, h, MapLayoutMode.BOTTOM_TRIPLE, 100f)
        assertTrue("+100 → $pos", pos <= HudRenderPolicy.TRIPLE_MAP_SIDE_MARGIN)
        val mapPos = HudRenderPolicy.tripleMapRect(w, h)
        assertTrue(mapPos[2] + pos <= w + 1e-4f)
        // -100 으로 밀어도 왼쪽 게이지가 화면 밖으로 나가지 않는다
        val neg = HudRenderPolicy.safeHudOffsetX(w, h, MapLayoutMode.BOTTOM_TRIPLE, -100f)
        val gaugeLeft = HudRenderPolicy.TRIPLE_GAUGE_CX - HudRenderPolicy.TRIPLE_GAUGE_DIAMETER / 2f
        assertTrue("$neg → 게이지 왼쪽 ${gaugeLeft + neg}", gaugeLeft + neg >= 0f)
        // 3분할이 아닌 모드는 사용자가 고른 값을 그대로 쓴다
        assertEquals(40f, HudRenderPolicy.safeHudOffsetX(w, h, MapLayoutMode.FULL_SCREEN, 40f), 0f)
        assertEquals(-30f, HudRenderPolicy.safeHudOffsetX(w, h, MapLayoutMode.SMALL_CORNER, -30f), 0f)
    }

    // ── ① 속도별 탄력 화살표·차선 ─────────────────────────────────────────

    @Test
    fun `안경 AR 화살표도 속도별 탄력 거리로 전환한다`() {
        val mode = HudRenderPolicy.DriveArMode.TURN_LEFT
        // 100km/h → 4.5초 리드 = 125m : 110m 앞에서도 좌회전 전환
        assertEquals(
            HudRenderPolicy.DriveArMode.TURN_LEFT,
            HudRenderPolicy.driveArModeAlignedToManeuver(HudRenderPolicy.DriveArMode.STRAIGHT, "left", 110.0, "", speedKmh = 100f)
        )
        // 50km/h → 62.5m : 110m 앞에서는 직진, 60m 앞에서 좌회전
        assertEquals(
            HudRenderPolicy.DriveArMode.STRAIGHT,
            HudRenderPolicy.driveArModeAlignedToManeuver(HudRenderPolicy.DriveArMode.STRAIGHT, "left", 110.0, "", speedKmh = 50f)
        )
        assertEquals(
            HudRenderPolicy.DriveArMode.TURN_LEFT,
            HudRenderPolicy.driveArModeAlignedToManeuver(HudRenderPolicy.DriveArMode.STRAIGHT, "left", 60.0, "", speedKmh = 50f)
        )
        // 속도를 모르면(구버전 호환) 기존 60m
        assertEquals(
            HudRenderPolicy.DriveArMode.TURN_LEFT,
            HudRenderPolicy.driveArModeAlignedToManeuver(HudRenderPolicy.DriveArMode.STRAIGHT, "left", 60.0)
        )
        assertEquals(
            HudRenderPolicy.DriveArMode.STRAIGHT,
            HudRenderPolicy.driveArModeAlignedToManeuver(HudRenderPolicy.DriveArMode.STRAIGHT, "left", 61.0)
        )
        // 음성·원터치 수정(override)은 거리·속도와 무관하게 즉시
        assertEquals(
            HudRenderPolicy.DriveArMode.TURN_RIGHT,
            HudRenderPolicy.driveArModeAlignedToManeuver(HudRenderPolicy.DriveArMode.STRAIGHT, "left", 300.0, "right", speedKmh = 30f)
        )
        // mode 가 OFF 면 그대로 OFF
        assertEquals(
            HudRenderPolicy.DriveArMode.OFF,
            HudRenderPolicy.driveArModeAlignedToManeuver(HudRenderPolicy.DriveArMode.OFF, "left", 10.0, "right", speedKmh = 100f)
        )
        // 안 쓰는 변수 경고 방지용
        assertTrue(mode == HudRenderPolicy.DriveArMode.TURN_LEFT)
    }

    @Test
    fun `차선 안내는 속도별 탄력 거리 안에서만 보인다`() {
        val lanes = "L,L,-,-"
        assertFalse(HudRenderPolicy.tripleLaneVisible("", 50.0, 50f))
        assertFalse(HudRenderPolicy.tripleLaneVisible(lanes, 120.0, 50f)) // 50km/h → 111m 밖
        assertTrue(HudRenderPolicy.tripleLaneVisible(lanes, 100.0, 50f))
        assertTrue(HudRenderPolicy.tripleLaneVisible(lanes, 200.0, 100f)) // 100km/h → 222m 안
        assertFalse(HudRenderPolicy.tripleLaneVisible(lanes, 250.0, 100f))
        // 거리를 모르면 기존처럼 표시
        assertTrue(HudRenderPolicy.tripleLaneVisible(lanes, -1.0, 50f))
    }

    // ── ⑦ 회전교차로 ────────────────────────────────────────────────────

    @Test
    fun `회전교차로 방향 표기를 알아본다`() {
        assertTrue(HudRenderPolicy.isRoundaboutManeuver("roundabout"))
        assertTrue(HudRenderPolicy.isRoundaboutManeuver("roundabout_left"))
        assertTrue(HudRenderPolicy.isRoundaboutManeuver("rotary"))
        assertTrue(HudRenderPolicy.isRoundaboutManeuver("회전교차로"))
        assertFalse(HudRenderPolicy.isRoundaboutManeuver("left"))
        assertFalse(HudRenderPolicy.isRoundaboutManeuver(""))
        assertFalse(HudRenderPolicy.isRoundaboutManeuver(null))
    }

    // ── ⑧ 교통 혼잡 구간 + ⑤ 480×640 겹침 0 시뮬레이션 ────────────────────

    @Test
    fun `480x640 3분할 레이아웃은 겹침 0건이고 상단 2분의 1 이상이 비어 있다`() {
        val zones = HudRenderPolicy.tripleZones(w, h)
        assertEquals(3, zones.size)
        val map = HudRenderPolicy.tripleMapRect(w, h)
        val status = HudRenderPolicy.tripleStatusRect(w, h)
        val bandTop = HudRenderPolicy.tripleBandTop(h)
        val bandBottom = HudRenderPolicy.tripleBandBottom(h)
        // 상단 2/3(≈426.67px) 위에는 아무 구역도 없다
        for (z in zones + listOf(map, status)) assertTrue("상단 2/3 침범: ${z[1]}", z[1] >= bandTop - 1e-4f)
        // 상태줄은 맨 아래 16px
        assertEquals(HudRenderPolicy.TRIPLE_STATUS_LINE_H, status[3] - status[1], 1e-4f)
        // 모든 하단 요소는 상태줄 위에서 끝난다
        for (z in zones + listOf(map)) assertTrue("상태줄 침범: ${z[3]} > ${status[1]}", z[3] <= status[1] + 1e-4f)
        // 미니맵은 가운데 구역·상태줄과 겹치지 않는다
        val center = HudRenderPolicy.tripleCenterZone(w, h)
        assertFalse(HudRenderPolicy.rectsIntersect(map, center))
        assertFalse(HudRenderPolicy.rectsIntersect(map, status))
        assertFalse(HudRenderPolicy.rectsIntersect(zones[0], zones[1]))
        assertFalse(HudRenderPolicy.rectsIntersect(zones[1], zones[2]))
        // 차선 행·요약 라벨·다음 회전 미리보기와 미니맵이 겹치지 않는다
        val laneLabel = HudRenderPolicy.tripleLaneLabelRect(w, h)
        val laneRow = HudRenderPolicy.tripleLaneRowRect(w, h, 4)
        assertFalse(HudRenderPolicy.rectsIntersect(laneLabel, map))
        assertFalse(HudRenderPolicy.rectsIntersect(laneRow, map))
        assertFalse(HudRenderPolicy.rectsIntersect(laneLabel, laneRow))
        // 교통 혼잡 구간 문자열이 있어도 미니맵은 같은 사각형 안에서만 그린다(설정 그대로)
        val levels = TrafficInfoPolicy.decodeRanges("0-3:4,4-6:3", 8)
        assertEquals(4, levels[0]); assertEquals(0, levels[7])
    }
}
