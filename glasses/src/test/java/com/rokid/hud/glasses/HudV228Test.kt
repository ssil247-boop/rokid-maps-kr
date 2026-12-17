package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.28 **안경 HUD** 단위 테스트 — 하단 모드 유지 · 차선 박스 · 원형 제한속도 표지 · 진입 배지.
 *
 * 사용자 요청(2026-12-18):
 *  - *"내비하단 모드시 내비안내종료되었다고 전체모드로 화면 변경하지마"*
 *  - *"좌우회전시 하단 모드시 좌우회전 표시 옆에 차선 안내박스 표시"*
 *  - *"제한속도는 상자안에 동그라미로 표시하고 그 옆에 현재속도를 표시 — 과속시 진했다 보통으로 점멸"*
 *  - *"고속도로 진입 주의"*
 */
class HudV228Test {

    private val w = 480f
    private val h = 640f

    // ── 1. 안내 종료 후에도 하단 모드 유지 ─────────────────────────────────

    @Test
    fun `안내가 끝나도 사용자가 고른 하단 모드를 유지한다`() {
        for (mode in MapLayoutMode.values()) {
            assertEquals(
                "mode=$mode",
                mode,
                HudRenderPolicy.layoutModeWhileIdle(mode)
            )
        }
        // 특히 하단 모드(스트립·스플릿)는 전체 화면으로 바뀌지 않는다
        assertEquals(MapLayoutMode.MINI_BOTTOM, HudRenderPolicy.layoutModeWhileIdle(MapLayoutMode.MINI_BOTTOM))
        assertEquals(MapLayoutMode.MINI_SPLIT, HudRenderPolicy.layoutModeWhileIdle(MapLayoutMode.MINI_SPLIT))
        assertTrue(HudRenderPolicy.isBottomMode(MapLayoutMode.MINI_BOTTOM))
        assertTrue(HudRenderPolicy.isBottomMode(MapLayoutMode.MINI_SPLIT))
        assertFalse(HudRenderPolicy.isBottomMode(MapLayoutMode.FULL_SCREEN))
    }

    @Test
    fun `안내 상태와 무관하게 표시 모드는 폰이 정한 값 그대로다`() {
        // 안내 중이든 끝난 뒤든 같은 모드가 돌아온다 — 전체 모드 강제 전환 없음
        val chosen = MapLayoutMode.MINI_BOTTOM
        assertEquals(chosen, HudRenderPolicy.layoutModeWhileIdle(chosen))
        // 안경 터치로 모드를 바꾸는 순환은 하단 모드에서 전체 모드로 갈 수 있지만,
        // 안내 종료가 모드를 바꾸지는 않는다(서로 다른 동작).
        assertEquals(MapLayoutMode.FULL_SCREEN, HudState(layoutMode = chosen).toggleLayout().layoutMode)
        assertEquals(chosen, HudRenderPolicy.layoutModeWhileIdle(chosen))
    }

    // ── 2. 차선 박스 ─────────────────────────────────────────────────────

    @Test
    fun `차선 칸은 회전 화살표 박스 바로 옆에 나란히 선다`() {
        val arrowSize = 44f
        val row = HudRenderPolicy.laneRowRect(w, h, 4, arrowSize, 8f)
        // 화살표 박스 오른쪽 끝(w/2 + 22)보다 오른쪽에서 시작한다
        assertTrue("차선 줄 시작 ${row[0]}", row[0] > w / 2f + arrowSize / 2f)
        // 화면 안에 들어온다
        assertTrue(HudRenderPolicy.laneRowOnScreen(w, h, 4))
        assertTrue(HudRenderPolicy.laneRowOnScreen(w, h, 5))
        // 세로 중심은 화살표 박스 중심과 같다
        val boxCenter = h - 8f - arrowSize / 2f
        assertEquals(boxCenter, (row[1] + row[3]) / 2f, 0.01f)
        // 하단 가장자리(70%) 안쪽
        assertTrue(row[3] <= h)
        assertTrue(row[1] >= HudRenderPolicy.bottomElementsTop(h))
    }

    @Test
    fun `차선 칸은 겹치지 않고 칸 수만큼 그린다`() {
        val row = HudRenderPolicy.laneRowRect(w, h, 4)
        val cells = (0 until 4).map { HudRenderPolicy.laneCellRect(row, it) }
        for (i in cells.indices) {
            assertTrue("칸 폭", cells[i][2] - cells[i][0] > 10f)
            if (i > 0) {
                assertTrue("칸 $i 이전 칸과 겹친다", cells[i][0] >= cells[i - 1][2] - 0.01f)
            }
        }
        // 네 칸 전체 폭 = 4×16 + 3×2 = 70
        assertEquals(70f, HudRenderPolicy.laneRowWidthPx(4), 0.01f)
        assertEquals(88f, HudRenderPolicy.laneRowWidthPx(5), 0.01f)
        assertEquals(0f, HudRenderPolicy.laneRowWidthPx(0), 0.01f)
        assertFalse(HudRenderPolicy.laneRowOnScreen(w, h, 0))
    }

    @Test
    fun `차선 칸 화살표 글자`() {
        assertEquals("\u21B0", HudRenderPolicy.laneCellGlyph("L"))
        assertEquals("\u21B1", HudRenderPolicy.laneCellGlyph("R"))
        assertEquals("\u21B6", HudRenderPolicy.laneCellGlyph("U"))
        assertEquals("", HudRenderPolicy.laneCellGlyph("-"))
    }

    @Test
    fun `차선 코드 문자열을 칸 목록으로 읽는다`() {
        // 폰이 보낸 `L,L,-,-` 를 그대로 4칸으로 그린다
        val codes = "L,L,-,-".split(',').map { it.trim() }
        assertEquals(4, codes.size)
        assertEquals("\u21B0", HudRenderPolicy.laneCellGlyph(codes[0]))
        assertEquals("\u21B0", HudRenderPolicy.laneCellGlyph(codes[1]))
        assertEquals("", HudRenderPolicy.laneCellGlyph(codes[2]))
        assertEquals("", HudRenderPolicy.laneCellGlyph(codes[3]))
        // 우회전은 끝차로
        val right = "-,-,-,R".split(',')
        assertEquals("\u21B1", HudRenderPolicy.laneCellGlyph(right.last()))
    }

    // ── 3. 원형 제한속도 표지 + 현재 속도 ─────────────────────────────────

    @Test
    fun `속도 영역은 오른쪽 위 상단 띠 안에 들어온다`() {
        val rect = HudRenderPolicy.speedPanelRect(w)
        assertTrue("오른쪽 여백", rect[2] <= w - HudRenderPolicy.SPEED_PANEL_MARGIN_RIGHT + 0.01f)
        assertTrue("위쪽 여백", rect[1] >= HudRenderPolicy.SPEED_PANEL_TOP - 0.01f)
        assertEquals(HudRenderPolicy.speedPanelWidthPx(), rect[2] - rect[0], 0.01f)
        // 정중앙 40% 를 침범하지 않는다 — 상단 띠(30%) 안에서 끝난다
        assertTrue(HudRenderPolicy.speedPanelInTopBand(w, h))
        assertTrue(rect[3] <= HudRenderPolicy.guidanceBandLimit(h))
    }

    @Test
    fun `표지 원은 속도 영역 안에 있고 현재 속도는 그 왼쪽이다`() {
        val rect = HudRenderPolicy.speedPanelRect(w)
        val center = HudRenderPolicy.speedSignCenter(w)
        val r = HudRenderPolicy.SPEED_SIGN_DIAMETER / 2f
        assertTrue(center[0] - r >= rect[0] - 0.01f)
        assertTrue(center[0] + r <= rect[2] + 0.01f)
        assertTrue(center[1] - r >= rect[1] - 0.01f)
        assertTrue(center[1] + r <= rect[3] + 0.01f)
        // 현재 속도 글자 자리(왼쪽 48px)와 원이 겹치지 않는다
        assertTrue(rect[0] + HudRenderPolicy.SPEED_PANEL_TEXT_W <= center[0] - r + 0.01f)
    }

    @Test
    fun `과속 강조는 진함과 보통을 번갈아 점멸한다`() {
        val period = HudRenderPolicy.SPEED_BLINK_PERIOD_MS
        assertTrue(HudRenderPolicy.speedEmphasisBright(0L))
        assertTrue(HudRenderPolicy.speedEmphasisBright(period / 2))
        assertFalse(HudRenderPolicy.speedEmphasisBright(period))
        assertTrue(HudRenderPolicy.speedEmphasisBright(period * 2))
        assertFalse(HudRenderPolicy.speedEmphasisBright(period * 3 + 10))
        // 강조 순간은 테두리가 더 굵다
        assertTrue(HudRenderPolicy.SPEED_SIGN_STROKE_BOLD > HudRenderPolicy.SPEED_SIGN_STROKE)
    }

    @Test
    fun `속도 영역은 여러 화면 크기에서 화면을 벗어나지 않는다`() {
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val rect = HudRenderPolicy.speedPanelRect(sw)
            assertTrue("$sw x $sh", rect[0] >= 0f && rect[2] <= sw)
            assertTrue("$sw x $sh 띠", HudRenderPolicy.speedPanelInTopBand(sw, sh))
        }
    }

    // ── 4. 지하차도·고속도로 진입 배지 / 경고 ──────────────────────────────

    @Test
    fun `지하차도 배지 문구`() {
        assertEquals("지하차도 진입", HudRenderPolicy.underpassBadgeText("enter", ""))
        assertEquals("지하차도 우측 옆길", HudRenderPolicy.underpassBadgeText("side", ""))
        assertEquals("지하차도 좌측 옆길", HudRenderPolicy.underpassBadgeText("side_left", ""))
        assertEquals("문학지하차도 진입", HudRenderPolicy.underpassBadgeText("enter", "문학지하차도"))
        assertEquals("", HudRenderPolicy.underpassBadgeText("", ""))
        assertEquals("", HudRenderPolicy.underpassBadgeText(null, ""))
    }

    @Test
    fun `고속도로 진입은 배지로 주의는 하단 경고로`() {
        assertEquals("고속도로 진입", HudRenderPolicy.highwayEntryBadgeText("enter"))
        assertEquals("", HudRenderPolicy.highwayEntryBadgeText("caution"))
        assertTrue(HudRenderPolicy.isHighwayCaution("caution"))
        assertFalse(HudRenderPolicy.isHighwayCaution("enter"))
        assertFalse(HudRenderPolicy.isHighwayCaution(""))

        val caution = HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(highwayEntryCaution = true))
        assertNotNull(caution)
        assertEquals("! 고속도로 진입 주의", caution!!.text)
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_HIGHWAY_CAUTION, caution.priority)
        assertFalse(caution.blinking)
    }

    @Test
    fun `진입 주의는 다른 경고보다 뒤에 한 줄만 띄운다`() {
        // 과속이 있으면 과속만
        val over = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(
                overSpeed = true, speedKmh = 88, speedLimitKmh = 50, highwayEntryCaution = true
            )
        )!!
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_OVERSPEED, over.priority)
        // 전방 카메라가 있으면 카메라만
        val camera = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(cameraDistM = 200, highwayEntryCaution = true)
        )!!
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_CAMERA, camera.priority)
        // 어린이보호구역 안이면 보호구역만
        val zone = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(inSchoolZone = true, highwayEntryCaution = true)
        )!!
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_SCHOOL_ZONE_IN, zone.priority)
        // 아무 경고도 없으면 null
        assertTrue(HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput()) == null)
    }

    @Test
    fun `배지는 안내 띠 안에 들어간다`() {
        // 배지 줄은 안내 문구 아래(top+22), 상단 띠(30%) 위에 머문다
        val top = HudRenderPolicy.SPEED_PANEL_TOP
        val badge = HudRenderPolicy.roadBadgeRect(8f, top + 22f, "지하차도 우측 옆길")
        assertTrue(badge[3] <= HudRenderPolicy.guidanceBandLimit(h))
        assertTrue(badge[2] <= w - 8f)
        // 긴 이름도 폭 계산이 글자 수에 비례한다
        assertTrue(HudRenderPolicy.roadBadgeWidthPx("지하차도 우측 옆길") >
            HudRenderPolicy.roadBadgeWidthPx("고속도로"))
    }
}
