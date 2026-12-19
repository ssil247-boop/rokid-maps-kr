package com.rokid.hud.shared

import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.protocol.LaneInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.2 **권장 차선 판별 유틸** 단위 테스트 — 안경 밑줄 바·1줄 요약 라벨의 근거.
 *
 *  - 권장 차선 판별(`L`·`R`·`U`·`S` 만 권장, `-`·빈 값은 아님)
 *  - 이어진 권장 차선 구간(`recommendedRuns`) — 밑줄 바를 구간마다 하나씩 그린다
 *  - 1줄 요약 라벨 — `오른쪽 1개 차로` / `왼쪽 2개 차로` / `오른쪽 2개 차로` / `1·4차로` …
 */
class LaneGuidePolicyV32Test {

    @Test
    fun `권장 차선은 L R U S 만이고 쓰지 않는 칸과 빈 값은 아니다`() {
        for (c in listOf("L", "R", "U", "S", "l", " r ")) assertTrue(c, LaneGuidePolicy.isRecommended(c))
        for (c in listOf("-", "", " ", "X", null)) assertFalse("$c", LaneGuidePolicy.isRecommended(c))
    }

    @Test
    fun `권장 차선 번호는 왼쪽부터 1번이다`() {
        assertEquals(listOf(3), LaneGuidePolicy.recommendedLaneNumbers(listOf("-", "-", "R")))
        assertEquals(listOf(1, 2), LaneGuidePolicy.recommendedLaneNumbers(listOf("L", "L", "-", "-")))
        assertEquals(listOf(1, 4), LaneGuidePolicy.recommendedLaneNumbers(listOf("L", "-", "-", "R")))
        assertEquals(emptyList<Int>(), LaneGuidePolicy.recommendedLaneNumbers(listOf("-", "-", "-", "-")))
        assertEquals(emptyList<Int>(), LaneGuidePolicy.recommendedLaneNumbers(emptyList()))
    }

    @Test
    fun `이어진 권장 차선은 하나의 구간으로 묶는다 - 밑줄 바 하나`() {
        // 좌회전 1·2차로 — 한 구간
        assertEquals(listOf(0..1), LaneGuidePolicy.recommendedRuns(listOf("L", "L", "-", "-")))
        // 우회전 끝차로 — 한 칸
        assertEquals(listOf(2..2), LaneGuidePolicy.recommendedRuns(listOf("-", "-", "R")))
        // 우회전 2개 차로
        assertEquals(listOf(2..3), LaneGuidePolicy.recommendedRuns(listOf("-", "-", "R", "R")))
        // 띄엄띄엄 — 구간 두 개(밑줄 바 두 개)
        assertEquals(
            listOf(0..0, 3..3),
            LaneGuidePolicy.recommendedRuns(listOf("L", "-", "-", "R"))
        )
        // 권장 차선 없음
        assertEquals(emptyList<IntRange>(), LaneGuidePolicy.recommendedRuns(listOf("-", "-", "-")))
        assertEquals(emptyList<IntRange>(), LaneGuidePolicy.recommendedRuns(emptyList()))
    }

    @Test
    fun `요약 라벨 - 오른쪽 1개 차로와 왼쪽 2개 차로`() {
        // 사진의 `↑ ↑ ↱` — 오른쪽 끝 한 칸
        assertEquals("오른쪽 1개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("-", "-", "R")))
        // 우회전 2개 차로 — 오른쪽 2개 차로
        assertEquals("오른쪽 2개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("-", "-", "R", "R")))
        // 좌회전 2개 차로 — 왼쪽 2개 차로
        assertEquals("왼쪽 2개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "L", "-", "-")))
        // 좌회전 1개 차로
        assertEquals("왼쪽 1개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "-", "-", "-")))
        // 유턴 — 왼쪽 1개 차로(기본값)
        assertEquals("왼쪽 1개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("U", "-", "-", "-")))
    }

    @Test
    fun `요약 라벨 - 모든 차로 가운데 구간 띄엄띄엄`() {
        // 모든 차로가 권장 — 전체 N개 차로
        assertEquals("전체 2개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "L")))
        assertEquals("전체 4개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "L", "L", "L")))
        // 한 칸뿐인 도로
        assertEquals("1개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("R")))
        // 가운데 구간 — 차선 번호로
        assertEquals("2·3차로", LaneGuidePolicy.laneSummaryLabel(listOf("-", "L", "L", "-")))
        assertEquals("2차로", LaneGuidePolicy.laneSummaryLabel(listOf("-", "L", "-", "-")))
        // 띄엄띄엄 — 쓸 수 있는 차선 번호를 모두
        assertEquals("1·4차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "-", "-", "R")))
        assertEquals("1·3·5차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "-", "S", "-", "R")))
        // 권장 차선 없음 — 라벨 없음
        assertEquals("", LaneGuidePolicy.laneSummaryLabel(listOf("-", "-", "-", "-")))
        assertEquals("", LaneGuidePolicy.laneSummaryLabel(emptyList()))
    }

    @Test
    fun `laneCells 가 만든 기본값 차선은 라벨과 구간이 자연스럽다`() {
        val right = LaneGuidePolicy.laneCells("right", emptyList())
        assertEquals(listOf("-", "-", "-", "R"), right)
        assertEquals("오른쪽 1개 차로", LaneGuidePolicy.laneSummaryLabel(right))
        assertEquals(listOf(3..3), LaneGuidePolicy.recommendedRuns(right))

        // v5.7: 차선 자료가 없으면 좌회전을 1칸(L,-,-,-)만 강조한다
        val left = LaneGuidePolicy.laneCells("left", emptyList())
        assertEquals(listOf("L", "-", "-", "-"), left)
        assertEquals("왼쪽 1개 차로", LaneGuidePolicy.laneSummaryLabel(left))
        assertEquals(listOf(0..0), LaneGuidePolicy.recommendedRuns(left))

        // OSM 차선 자료 — 오른쪽 끝 두 칸이 우회전
        val lanes = listOf(
            LaneInfo(listOf("straight"), true),
            LaneInfo(listOf("straight"), true),
            LaneInfo(listOf("right"), true),
            LaneInfo(listOf("right"), true)
        )
        val cells = LaneGuidePolicy.laneCells("right", lanes)
        assertEquals("오른쪽 2개 차로", LaneGuidePolicy.laneSummaryLabel(cells))
        assertEquals(listOf(2..3), LaneGuidePolicy.recommendedRuns(cells))
    }
}
