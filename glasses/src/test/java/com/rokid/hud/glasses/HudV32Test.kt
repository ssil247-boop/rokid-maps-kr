package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.2 **차선 밑줄·요약 라벨 · 다다음 회전 예고** 단위 테스트 — 하단 3분할 AR HUD 확장.
 *
 * 사용자 요청(2026-12-18):
 *  - "권장 차선 아래 굵은 밑줄 바 + 짧은 요약 라벨 (`오른쪽 2개 차로` / `왼쪽 1개 차로` …)"
 *  - "가까운 다다음 회전 예고 (`이어서 110m ↰`)"
 *
 *  - 상단 2/3 완전 비움·겹침 0건은 v3.0 과 같은 규칙으로 유지된다(요소 목록에 라벨·예고 줄이 추가됨)
 */
class HudV32Test {

    private val w = 480f
    private val h = 640f

    // ── 1. 차선 요약 라벨 ────────────────────────────────────────────────

    @Test
    fun `차선 요약 라벨은 차선 화살표 바로 위에서 가운데 정렬된다`() {
        val cz = HudRenderPolicy.tripleGuideZone(w, h)
        val label = HudRenderPolicy.tripleLaneLabelRect(w, h)
        // v0.83 (HUD-TRIPLE-BATTERY-POS-01): 우측 구역 상단 배터리 자리를 피해 라벨 오른쪽을 당긴다 — 남은 폭의 가운데
        //   (오른쪽 끝에 배터리 사각형이 들어갈 수 있게 label[2] <= 배터리[0]-2)
        val cx = (label[0] + label[2]) / 2f
        val bat = HudRenderPolicy.tripleBatteryRect(w, h)
        assertTrue("배터리와 겹침 없음", label[2] <= bat[0] - 1.9f)
        val row = HudRenderPolicy.tripleLaneRowRect(w, h, 4)
        assertEquals("가로 가운데", cx, (label[0] + label[2]) / 2f, 0.01f)
        assertTrue("구역 안", label[0] >= cz[0] - 0.01f && label[2] <= cz[2] + 0.01f)
        assertTrue("위 2/3 아래", label[1] >= HudRenderPolicy.tripleBandTop(h) - 0.01f)
        assertTrue("라벨은 차선 화살표 바로 위", label[3] <= row[1] + 0.01f)
        assertTrue("라벨 높이", label[3] - label[1] >= HudRenderPolicy.TRIPLE_LANE_LABEL_TEXT_SIZE)
        assertFalse("라벨과 차선 줄", HudRenderPolicy.rectsIntersect(label, row))
        // 라벨이 차선 줄을 밀어내도 회전 줄과 겹치지 않는다
        assertTrue(row[3] <= HudRenderPolicy.tripleManeuverRect(w, h)[1] + 0.01f)
    }

    @Test
    fun `차선 요약 라벨 - 권장 차선 위치에 따라 왼쪽 오른쪽 개수로 말한다`() {
        assertEquals("오른쪽 1개 차로", HudRenderPolicy.tripleLaneSummaryLabel("-,-,R"))
        assertEquals("오른쪽 2개 차로", HudRenderPolicy.tripleLaneSummaryLabel("-,-,R,R"))
        assertEquals("왼쪽 1개 차로", HudRenderPolicy.tripleLaneSummaryLabel("L,-,-"))
        assertEquals("왼쪽 2개 차로", HudRenderPolicy.tripleLaneSummaryLabel("L,L,-,-"))
        assertEquals("전체 3개 차로", HudRenderPolicy.tripleLaneSummaryLabel("L,L,L"))
        assertEquals("2·3차로", HudRenderPolicy.tripleLaneSummaryLabel("-,L,L,-"))
        assertEquals("1·4차로", HudRenderPolicy.tripleLaneSummaryLabel("L,-,-,R"))
        // 차선 코드가 없으면 라벨도 없다
        assertEquals("", HudRenderPolicy.tripleLaneSummaryLabel(""))
        assertEquals("", HudRenderPolicy.tripleLaneSummaryLabel(null))
        assertEquals("", HudRenderPolicy.tripleLaneSummaryLabel("-,-,-"))
    }

    // ── 2. 권장 차선 아래 밑줄 바 ─────────────────────────────────────────

    @Test
    fun `밑줄 바는 권장 차선 아래 3px 굵은 밝은 초록으로 그린다`() {
        // 색은 활성 차선과 같은 밝은 초록 #00FF66
        assertEquals(0xFF00FF66.toInt(), HudRenderPolicy.TRIPLE_LANE_ACTIVE_COLOR)
        assertTrue(
            "2~3px 굵기",
            HudRenderPolicy.TRIPLE_LANE_UNDERLINE_H >= 2f && HudRenderPolicy.TRIPLE_LANE_UNDERLINE_H <= 3f
        )
        val codes = listOf("-", "-", "R")
        val rects = HudRenderPolicy.tripleLaneUnderlineRects(w, h, codes)
        assertEquals(1, rects.size)
        val bar = rects[0]
        assertEquals(HudRenderPolicy.TRIPLE_LANE_UNDERLINE_H, bar[3] - bar[1], 0.01f)
        val row = HudRenderPolicy.tripleLaneRowRect(w, h, codes.size)
        assertTrue("차선 줄 안", bar[1] >= row[1] - 0.01f && bar[3] <= row[3] + 0.01f)
        // 화살표 칸(마지막 칸) 아래 가로 범위
        val cell = HudRenderPolicy.tripleLaneCellRect(row, 2)
        assertTrue(bar[0] >= cell[0] - 0.01f && bar[2] <= cell[2] + 0.01f)
        assertEquals(cell[0] + HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, bar[0], 0.01f)
        assertEquals(cell[2] - HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, bar[2], 0.01f)
        // 밑줄 바는 다음 회전(아이콘+거리) 줄 위에 머문다
        assertTrue(bar[3] <= HudRenderPolicy.tripleManeuverRect(w, h)[1] + 0.01f)
    }

    @Test
    fun `이어진 권장 차선은 하나로 이은 밑줄 바 띄엄띄엄이면 따로 그린다`() {
        // 왼쪽 2개 — 칸 0~1 을 잇는 바 하나
        val left2 = HudRenderPolicy.tripleLaneUnderlineRects(w, h, listOf("L", "L", "-", "-"))
        assertEquals(1, left2.size)
        val row4 = HudRenderPolicy.tripleLaneRowRect(w, h, 4)
        val c0 = HudRenderPolicy.tripleLaneCellRect(row4, 0)
        val c1 = HudRenderPolicy.tripleLaneCellRect(row4, 1)
        assertEquals(c0[0] + HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, left2[0][0], 0.01f)
        assertEquals(c1[2] - HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, left2[0][2], 0.01f)

        // 오른쪽 2개 — 칸 2~3 을 잇는 바 하나
        val right2 = HudRenderPolicy.tripleLaneUnderlineRects(w, h, listOf("-", "-", "R", "R"))
        assertEquals(1, right2.size)
        val c2 = HudRenderPolicy.tripleLaneCellRect(row4, 2)
        val c3 = HudRenderPolicy.tripleLaneCellRect(row4, 3)
        assertEquals(c2[0] + HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, right2[0][0], 0.01f)
        assertEquals(c3[2] - HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, right2[0][2], 0.01f)

        // 띄엄띄엄(L,-,-,R) — 바 두 개, 서로 겹치지 않는다
        val split = HudRenderPolicy.tripleLaneUnderlineRects(w, h, listOf("L", "-", "-", "R"))
        assertEquals(2, split.size)
        assertFalse(HudRenderPolicy.rectsIntersect(split[0], split[1]))
        assertEquals(c0[0] + HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, split[0][0], 0.01f)
        assertEquals(c0[2] - HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, split[0][2], 0.01f)
        assertEquals(c3[0] + HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, split[1][0], 0.01f)
        assertEquals(c3[2] - HudRenderPolicy.TRIPLE_LANE_UNDERLINE_INSET, split[1][2], 0.01f)

        // 권장 차선이 없으면 밑줄 바도 없다
        assertTrue(HudRenderPolicy.tripleLaneUnderlineRects(w, h, listOf("-", "-", "-", "-")).isEmpty())
        assertTrue(HudRenderPolicy.tripleLaneUnderlineRects(w, h, emptyList()).isEmpty())
    }

    @Test
    fun `밑줄 바는 다른 요소와 겹치지 않고 화면 안에 있다`() {
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val codes = listOf("L", "-", "R", "R", "R")
            val bars = HudRenderPolicy.tripleLaneUnderlineRects(sw, sh, codes)
            assertEquals(2, bars.size)
            val cz = HudRenderPolicy.tripleGuideZone(sw, sh)
            for (bar in bars) {
                assertTrue("구역 안", bar[0] >= cz[0] - 0.01f && bar[2] <= cz[2] + 0.01f)
                assertTrue("화면 안", bar[1] >= 0f && bar[3] <= sh + 0.01f)
                for ((name, other) in listOf(
                    "label" to HudRenderPolicy.tripleLaneLabelRect(sw, sh),
                    "maneuver" to HudRenderPolicy.tripleManeuverRect(sw, sh),
                    "road" to HudRenderPolicy.tripleRoadRect(sw, sh),
                    "badge" to HudRenderPolicy.tripleBadgeRect(sw, sh),
                    "nextTurn" to HudRenderPolicy.tripleNextTurnRect(sw, sh)
                )) {
                    assertFalse("$sw x $sh 밑줄 vs $name", HudRenderPolicy.rectsIntersect(bar, other))
                }
            }
        }
    }

    // ── 3. 다다음 회전 예고 ───────────────────────────────────────────────

    @Test
    fun `다다음 회전 예고 문구 - 이어서 110m 와 방향 화살표`() {
        assertEquals("이어서 110m \u21B0", HudRenderPolicy.tripleNextTurnLabel(110, "left"))
        assertEquals("이어서 90m \u21B1", HudRenderPolicy.tripleNextTurnLabel(90, "right"))
        assertEquals("이어서 60m \u21B6", HudRenderPolicy.tripleNextTurnLabel(60, "uturn"))
        // 방향 표기가 조금 달라도 같은 화살표
        assertEquals("이어서 80m \u21B0", HudRenderPolicy.tripleNextTurnLabel(80, "slight_left"))
        assertEquals("이어서 80m \u21B1", HudRenderPolicy.tripleNextTurnLabel(80, "sharp_right"))
        // 화살표 글자를 뺀 본문 — 안경은 화살표를 도형으로 그린다
        assertEquals("이어서 110m", HudRenderPolicy.tripleNextTurnText(110))
        assertEquals("이어서 25m", HudRenderPolicy.tripleNextTurnText(25))
        assertEquals("", HudRenderPolicy.tripleNextTurnText(-1))
    }

    @Test
    fun `다다음 회전 예고는 400m 이하이고 방향이 있을 때만 띄운다`() {
        assertTrue(HudRenderPolicy.tripleShowsNextTurn("left", 0))
        assertTrue(HudRenderPolicy.tripleShowsNextTurn("left", 400))
        assertTrue(HudRenderPolicy.tripleShowsNextTurn("right", 110))
        assertFalse("401m", HudRenderPolicy.tripleShowsNextTurn("left", 401))
        assertFalse("거리 모름", HudRenderPolicy.tripleShowsNextTurn("left", -1))
        assertFalse("방향 없음", HudRenderPolicy.tripleShowsNextTurn("", 110))
        assertFalse(HudRenderPolicy.tripleShowsNextTurn(null, 110))
        assertEquals("", HudRenderPolicy.tripleNextTurnLabel(110, ""))
        assertEquals("", HudRenderPolicy.tripleNextTurnLabel(-1, "left"))
        assertEquals("", HudRenderPolicy.tripleNextTurnLabel(401, "left"))
        assertEquals(400, HudRenderPolicy.TRIPLE_NEXT_TURN_MAX_M)
    }

    @Test
    fun `예고 줄은 배지 줄 아래 상태줄 위에 있고 다른 요소와 겹치지 않는다`() {
        val cz = HudRenderPolicy.tripleGuideZone(w, h)
        val next = HudRenderPolicy.tripleNextTurnRect(w, h)
        val badge = HudRenderPolicy.tripleBadgeRect(w, h)
        val status = HudRenderPolicy.tripleStatusRect(w, h)
        val cx = (cz[0] + cz[2]) / 2f
        assertEquals("가로 가운데", cx, (next[0] + next[2]) / 2f, 0.01f)
        assertTrue("구역 안", next[0] >= cz[0] - 0.01f && next[2] <= cz[2] + 0.01f)
        assertTrue("배지 아래", next[1] >= badge[3] - 0.01f)
        assertTrue("상태줄 위", next[3] <= status[1] + 0.01f)
        assertTrue("예고 줄 높이", next[3] - next[1] >= HudRenderPolicy.TRIPLE_NEXT_TURN_TEXT_SIZE)
        assertFalse(HudRenderPolicy.rectsIntersect(next, badge))
        assertFalse(HudRenderPolicy.rectsIntersect(next, HudRenderPolicy.tripleMapRect(w, h)))
    }

    @Test
    fun `v3_2 요소를 포함해도 하단 3분할은 겹침 0건이고 상단 2분의 1을 비운다`() {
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
        }
        // 요소 목록에 새 라벨·예고 줄이 포함된다
        val names = HudRenderPolicy.tripleElementRects(w, h, 4).map { it.first }
        assertTrue(names.contains("laneLabel"))
        assertTrue(names.contains("nextTurn"))
    }

    @Test
    fun `HudState 의 다다음 회전 예고 기본값은 없음이다`() {
        val s = HudState()
        assertEquals("", s.nextTurnManeuver)
        assertEquals(-1, s.nextTurnDistM)
    }
}
