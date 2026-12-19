package com.rokid.hud.shared

import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.protocol.LaneInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.6 차선 안내 버그 수정 — [LaneGuidePolicy] 단위 테스트.
 *
 * 사용자 신고(2026-12-18): *"4차선중 4차선 직진과우회전인데 우회전만표시됨.
 * 그리고 직진안내인데, 왜 4차선을 진하게표시해 마치 4차선타라는듯"*
 *
 *  - 겸용 차선(직진+우회전/직진+좌회전)은 `SR`/`SL` 복합 코드로 파싱·전송·렌더링(`↑↱`)
 *  - 직진 안내 중에는 직진 가능한 차로를 균형 있게 권장하고 `모든 차로 직진` / `직진 가능 차로` 로 안내
 *  - 우회전 안내에서 직진 전용 차로(1~3차선)는 강조하지 않는다
 */
class LaneGuidePolicyV36Test {

    private fun lane(vararg dirs: String, valid: Boolean = true) = LaneInfo(dirs.toList(), valid)

    @Test
    fun `직진과 우회전 겸용 차선은 SR 복합 코드와 복합 글리프다`() {
        assertEquals("SR", LaneGuidePolicy.codeFromDirections(listOf("straight", "right")))
        assertEquals("SL", LaneGuidePolicy.codeFromDirections(listOf("left", "straight")))
        // 표시 순서는 직진 → 좌 → 우 → 유턴 (↑↱)
        assertEquals("SR", LaneGuidePolicy.normalizeCell("rs"))
        assertEquals("↑↱", LaneGuidePolicy.glyph("SR"))
        assertEquals("↑↰", LaneGuidePolicy.glyph("SL"))
        assertEquals("↑", LaneGuidePolicy.glyph("S"))
        assertEquals(listOf("S", "R"), LaneGuidePolicy.cellChars("SR"))
        assertTrue(LaneGuidePolicy.isRecommended("SR"))
        assertFalse(LaneGuidePolicy.isRecommended("-"))
    }

    @Test
    fun `복합 코드는 프로토콜 문자열로 오간다`() {
        val cells = listOf("-", "-", "-", "SR")
        val text = LaneGuidePolicy.encode(cells)
        assertEquals("-,-,-,SR", text)
        assertEquals(cells, LaneGuidePolicy.parse(text))
        assertEquals(cells, LaneGuidePolicy.parse(" - , - , - , rs "))
        // 모르는 글자는 빈 칸으로
        assertEquals(listOf("-", "SR", "-"), LaneGuidePolicy.parse("- , SR , ZZ"))
        assertEquals(5, LaneGuidePolicy.parse("SR,SR,SR,SR,SR,SR").size)
    }

    @Test
    fun `우회전 안내 - 4차선이 직진과 우회전 겸용이면 SR 로 보이고 끝차로만 권장한다`() {
        // 4차선: 1~3 직진 전용, 4 직진+우회전 (OSM turn:lanes)
        val lanes = listOf(
            lane("straight", valid = false),
            lane("straight", valid = false),
            lane("straight", valid = false),
            lane("straight", "right", valid = true)
        )
        val cells = LaneGuidePolicy.laneCells("right", lanes)
        assertEquals(listOf("-", "-", "-", "SR"), cells)
        // 우회전 차선은 4차선 하나
        assertEquals(listOf(3..3), LaneGuidePolicy.recommendedRuns(cells))
        assertEquals("오른쪽 1개 차로", LaneGuidePolicy.laneSummaryLabel(cells))
        assertEquals(listOf(4), LaneGuidePolicy.recommendedLaneNumbers(cells))
    }

    @Test
    fun `직진 안내 - 4차선 겸용 도로에서 4차선만 강조하지 않고 직진 가능 차로를 모두 권장한다`() {
        val lanes = listOf(
            lane("straight"),
            lane("straight"),
            lane("straight"),
            lane("straight", "right")
        )
        val cells = LaneGuidePolicy.laneCells("straight", lanes)
        // v5.2 (#12): 직진 안내에서는 겸용 차선(SR)도 S 만 남긴다 — 우회전 화살표 오강조 방지
        assertEquals(listOf("S", "S", "S", "S"), cells)
        // 1·2·3·4 모두 직진 가능 → 어느 한 차선만 진하게 강조하지 않는다
        assertEquals(listOf(1, 2, 3, 4), LaneGuidePolicy.recommendedLaneNumbers(cells))
        assertEquals("모든 차로 직진", LaneGuidePolicy.laneSummaryLabel(cells, "straight"))
        // 겸용 차선의 우회전은 직진 안내에서 강조하지 않는다(강조 코드는 S 하나)
        assertEquals("↑", LaneGuidePolicy.glyph(cells[3]))
        // 겸용 차선 SR 은 직진 안내에서 S 만 남는다
        assertEquals("S", LaneGuidePolicy.emphasizedCell("SR", "straight"))
    }

    @Test
    fun `직진 안내 - 우회전 전용 끝차선은 권장하지 않고 직진 가능 차로만 표시한다`() {
        // 2차로: 1 직진, 2 우회전 전용
        val lanes = listOf(
            lane("straight"),
            lane("right")
        )
        val cells = LaneGuidePolicy.laneCells("straight", lanes)
        assertEquals(listOf("S", "-"), cells)
        assertEquals("직진 가능 차로", LaneGuidePolicy.laneSummaryLabel(cells, "straight"))
        // 1차로: 좌회전 전용, 2~3 직진, 4 직진+우회전 → 2·3·4차선 권장
        val lanes4 = listOf(
            lane("left"),
            lane("straight"),
            lane("straight"),
            lane("straight", "right")
        )
        val cells4 = LaneGuidePolicy.laneCells("straight", lanes4)
        // v5.2 (#12): 겸용 4차선도 직진(S)만 강조 — 우회전 화살표는 굵게 그리지 않는다
        assertEquals(listOf("-", "S", "S", "S"), cells4)
        assertEquals(listOf(2, 3, 4), LaneGuidePolicy.recommendedLaneNumbers(cells4))
        assertEquals("직진 가능 차로", LaneGuidePolicy.laneSummaryLabel(cells4, "straight"))
        // 우회전 안내일 때는 겸용 차선이 SR 그대로(우회전 강조)
        assertEquals("SR", LaneGuidePolicy.emphasizedCell("SR", "right"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("S", "right"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("SR", "left"))
    }

    @Test
    fun `직진 안내 - 차선 자료가 없으면 차선 박스를 띄우지 않는다`() {
        assertTrue(LaneGuidePolicy.laneCells("straight", emptyList()).isEmpty())
        assertEquals("모든 차로 직진", LaneGuidePolicy.laneSummaryLabel(listOf("S", "S"), "straight"))
        // 직진이 아닌 일반 라벨은 기존 규칙 유지
        assertEquals("전체 2개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "L")))
    }

    @Test
    fun `좌회전 안내 - 직진과 좌회전 겸용 차선도 SL 로 보존한다`() {
        val lanes = listOf(
            lane("left"),
            lane("straight", "left"),
            lane("straight", valid = false),
            lane("straight", valid = false)
        )
        val cells = LaneGuidePolicy.laneCells("left", lanes)
        assertEquals(listOf("L", "SL", "-", "-"), cells)
        assertEquals("왼쪽 2개 차로", LaneGuidePolicy.laneSummaryLabel(cells))
    }

    @Test
    fun `직진 판정은 명시적 straight 만이고 계속 직진과 차선 유지는 제외한다`() {
        assertTrue(LaneGuidePolicy.isStraightManeuver("straight"))
        assertFalse(LaneGuidePolicy.isStraightManeuver("continue"))
        assertFalse(LaneGuidePolicy.isStraightManeuver("keep_left"))
        assertFalse(LaneGuidePolicy.isStraightManeuver("depart"))
        assertFalse(LaneGuidePolicy.isStraightManeuver("arrive"))
        // 회전 표시(showsForManeuver)는 기존대로 회전만 — 다음 회전 예고가 직진을 회전으로 보지 않게
        assertFalse(LaneGuidePolicy.showsForManeuver("straight"))
        assertTrue(LaneGuidePolicy.showsForManeuver("right"))
    }
}
