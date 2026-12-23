package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.2 **다다음 회전 예고** 단위 테스트 (`이어서 110m ↰`).
 *
 * 사용자 요청(2026-12-18): "가까운 다다음 회전 예고 (`이어서 ○○m ↰`) — 다음 회전까지 거리가 400m 이하인 연속 회전 구간"
 *
 *  - 현재 안내 중인 회전 다음의 첫 회전 스텝을 찾는다(중간 직진·출발·도착 스텝은 건너뛴다)
 *  - 현재 회전 지점 → 다다음 회전 지점 거리가 5m..400m 일 때만 예고한다
 *  - 거리는 20m 미만 1m, 그 이상 10m 단위로 반올림한다
 */
class NextTurnPreviewTest {

    private fun step(
        maneuver: String,
        lat: Double = 37.5,
        lng: Double = 127.0,
        instruction: String = maneuver
    ) = NavigationStep(
        instruction = instruction,
        maneuver = maneuver,
        distance = 100.0,
        duration = 10.0,
        locationLat = lat,
        locationLng = lng
    )

    @Test
    fun `현재 회전 다음의 첫 회전 스텝을 찾는다 - 가까우면 방향과 거리를 돌려준다`() {
        val steps = listOf(
            step("depart", 37.5000, 127.0),
            step("right", 37.5010, 127.0),      // 지금 안내 중인 회전 (index 1)
            step("straight", 37.5015, 127.0),   // 건너뛴다
            step("left", 37.5020, 127.0),       // 다다음 회전 (index 3)
            step("arrive", 37.5030, 127.0)
        )
        val p = NextTurnPreviewPolicy.find(steps, 1) { 114.4 }
        assertEquals(NextTurnPreview("left", 110, caution = false), p)
    }

    @Test
    fun `400m 이하는 예고하고 400m 를 넘거나 너무 가까우면 예고하지 않는다`() {
        val steps = listOf(step("right"), step("left"))
        assertEquals(NextTurnPreview("left", 400, caution = false), NextTurnPreviewPolicy.find(steps, 0) { 400.0 })
        assertNull("401m", NextTurnPreviewPolicy.find(steps, 0) { 401.0 })
        assertNull("4m — 같은 교차로 안", NextTurnPreviewPolicy.find(steps, 0) { 4.0 })
        assertNull("NaN", NextTurnPreviewPolicy.find(steps, 0) { Double.NaN })
        assertNull("음수", NextTurnPreviewPolicy.find(steps, 0) { -10.0 })
        // 5m 는 유효
        assertEquals(NextTurnPreview("left", 5, caution = true), NextTurnPreviewPolicy.find(steps, 0) { 5.0 })
    }

    @Test
    fun `뒤에 회전이 없으면 예고하지 않는다 - 직진 출발 도착만 남은 경우`() {
        val steps = listOf(
            step("right"),
            step("straight"),
            step("straight"),
            step("arrive")
        )
        assertNull(NextTurnPreviewPolicy.find(steps, 0) { 50.0 })
    }

    @Test
    fun `다다음 회전 좌표를 모르거나 현재 회전이 마지막이면 예고하지 않는다`() {
        val noPoint = listOf(step("right"), step("left", lat = 0.0, lng = 0.0))
        assertNull(NextTurnPreviewPolicy.find(noPoint, 0) { 50.0 })
        val last = listOf(step("right"))
        assertNull(NextTurnPreviewPolicy.find(last, 0) { 50.0 })
        assertNull("범위 밖", NextTurnPreviewPolicy.find(last, 3) { 50.0 })
        assertNull("음수 인덱스", NextTurnPreviewPolicy.find(last, -1) { 50.0 })
        assertNull("빈 목록", NextTurnPreviewPolicy.find(emptyList(), 0) { 50.0 })
    }

    @Test
    fun `유턴과 회전교차로도 회전으로 보고 직진 분기는 회전이 아니다`() {
        assertTrue(NextTurnPreviewPolicy.isTurnStep(step("left")))
        assertTrue(NextTurnPreviewPolicy.isTurnStep(step("right")))
        assertTrue(NextTurnPreviewPolicy.isTurnStep(step("sharp_left")))
        assertTrue(NextTurnPreviewPolicy.isTurnStep(step("uturn")))
        assertTrue("회전교차로", NextTurnPreviewPolicy.isTurnStep(step("roundabout")))
        assertFalse(NextTurnPreviewPolicy.isTurnStep(step("straight")))
        assertFalse(NextTurnPreviewPolicy.isTurnStep(step("depart")))
        assertFalse(NextTurnPreviewPolicy.isTurnStep(step("arrive")))

        val steps = listOf(step("right"), step("uturn"))
        assertEquals(NextTurnPreview("uturn", 60, caution = true), NextTurnPreviewPolicy.find(steps, 0) { 58.0 })
    }

    @Test
    fun `거리는 20m 미만 1m 그대로 그 이상 10m 단위로 반올림한다`() {
        assertEquals(6, NextTurnPreviewPolicy.roundMeters(6.4))
        assertEquals(19, NextTurnPreviewPolicy.roundMeters(18.7))
        assertEquals(20, NextTurnPreviewPolicy.roundMeters(19.6))
        assertEquals(110, NextTurnPreviewPolicy.roundMeters(114.4))
        assertEquals(120, NextTurnPreviewPolicy.roundMeters(115.0))
        assertEquals(400, NextTurnPreviewPolicy.roundMeters(398.0))
    }

    @Test
    fun `연속 회전 주행 시뮬레이션 - 회전을 지날 때마다 예고가 다음 구간으로 바뀐다`() {
        // A(우회전, index 1) → B(좌회전, index 2) 110m → C(우회전, index 3) 600m → D(좌회전, index 4) 250m
        val steps = listOf(
            step("depart", instruction = "출발"),
            step("right", instruction = "A"),
            step("left", instruction = "B"),
            step("right", instruction = "C"),
            step("left", instruction = "D"),
            step("arrive", instruction = "도착")
        )
        // 현재 회전 지점부터 각 회전까지의 누적 거리(m)
        val positions = mapOf(1 to 0.0, 2 to 110.0, 3 to 710.0, 4 to 960.0, 5 to 1000.0)
        fun gapFrom(current: Int): (NavigationStep) -> Double = { target ->
            val idx = steps.indexOfFirst { it.instruction == target.instruction }
            positions[idx]!! - positions[current]!!
        }
        // A 를 안내 중: B 까지 110m → 예고
        assertEquals(NextTurnPreview("left", 110, caution = false), NextTurnPreviewPolicy.find(steps, 1, gapFrom(1)))
        // B 를 안내 중: 다음 C 까지 600m → 400m 초과라 예고 없음
        assertNull(NextTurnPreviewPolicy.find(steps, 2, gapFrom(2)))
        // C 를 안내 중: D 까지 250m → 예고
        assertEquals(NextTurnPreview("left", 250, caution = false), NextTurnPreviewPolicy.find(steps, 3, gapFrom(3)))
        // D 를 안내 중: 남은 건 도착뿐 → 예고 없음
        assertNull(NextTurnPreviewPolicy.find(steps, 4, gapFrom(4)))
    }
}
