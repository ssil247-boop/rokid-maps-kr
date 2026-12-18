package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.8 **폰 하단 콤팩트 진행 바**(`🚶 —— 🚌 —— ▶`) 상태 계산 테스트.
 *
 * - 도보·대중교통에서만 보이고 차량에서는 숨는다.
 * - 연속 도보 스텝은 하나의 🚶 구간으로 묶고, 승차 스텝은 🚌/🚇, 끝에 ▶(도착)를 붙인다.
 * - 문구(`수산물회센타까지 걷기`), 현재 구간, 진행률(0~1), 상세 줄(남은 거리 / 정류장 안내)을 검증한다.
 */
class NavProgressBarV38Test {

    private fun step(
        instruction: String = "",
        maneuver: String = "straight",
        distance: Double = 100.0,
        transitType: String = "",
        transitLine: String = "",
        boardStop: String = ""
    ) = NavigationStep(
        instruction = instruction, maneuver = maneuver, distance = distance, duration = 60.0,
        locationLat = 37.5, locationLng = 127.0,
        transitType = transitType, transitLine = transitLine, boardStop = boardStop
    )

    // ── 1. 도보 경로 ────────────────────────────────────────────────────

    @Test
    fun `도보 경로는 걷기 하나와 도착으로 표시되고 목적지 이름까지 걷기 문구를 쓴다`() {
        val steps = listOf(
            step("직진 100m", distance = 100.0),
            step("우회전 50m", distance = 50.0),
            step("목적지 도착", maneuver = "arrive", distance = 0.0)
        )
        val st = NavProgressBarPolicy.compute(
            mode = TravelMode.WALKING, steps = steps, currentIndex = 0,
            remainingToNextStepM = 50.0, destinationName = "수산물회센타"
        )
        assertTrue(st.visible)
        assertEquals(2, st.segments.size)
        assertEquals(NavProgressBarPolicy.Icon.WALK, st.segments[0].icon)
        assertEquals("수산물회센타까지 걷기", st.segments[0].label)
        assertEquals(NavProgressBarPolicy.Icon.ARRIVE, st.segments[1].icon)
        assertEquals(0, st.activeIndex)
        assertEquals("수산물회센타까지 걷기", st.label)
        // 100m 중 50m 지남 → 50/150
        assertEquals(50.0 / 150.0, st.fraction.toDouble(), 0.001)
        assertEquals("남은 거리 100m", st.detail)

        // 두 번째 도보 스텝 중간 — 첫 스텝 100m + 두 번째 25m = 125/150
        val st2 = NavProgressBarPolicy.compute(
            mode = TravelMode.WALKING, steps = steps, currentIndex = 1,
            remainingToNextStepM = 25.0, destinationName = "수산물회센타"
        )
        // 연속 도보 스텝은 하나의 걷기 구간으로 묶이므로 활성 구간은 그대로 0
        assertEquals(0, st2.activeIndex)
        assertEquals(125.0 / 150.0, st2.fraction.toDouble(), 0.001)
    }

    @Test
    fun `도착 스텝이면 진행률 100퍼센트이고 도착 구간이 활성이다`() {
        val steps = listOf(
            step("직진", distance = 100.0),
            step("목적지 도착", maneuver = "arrive", distance = 0.0)
        )
        val st = NavProgressBarPolicy.compute(
            mode = TravelMode.WALKING, steps = steps, currentIndex = 1,
            remainingToNextStepM = 0.0, destinationName = ""
        )
        assertEquals(1, st.activeIndex)
        assertEquals(1f, st.fraction, 0.0001f)
        assertEquals("목적지까지 걷기", st.segments[0].label) // 목적지 이름이 없으면 '목적지'
    }

    // ── 2. 대중교통 경로 ──────────────────────────────────────────────────

    private val transitSteps = listOf(
        step("도보", distance = 120.0, transitType = "WALK"),
        step("도보", distance = 30.0, transitType = "WALK"),
        step("72번 버스 승차", distance = 2000.0, transitType = "BUS", transitLine = "72", boardStop = "시청앞 정류장"),
        step("도보", distance = 200.0, transitType = "WALK"),
        step("1호선 승차", distance = 1500.0, transitType = "SUBWAY", transitLine = "1호선", boardStop = "인천역"),
        step("도보", distance = 150.0, transitType = "WALK"),
        step("목적지 도착", maneuver = "arrive", distance = 0.0)
    )

    @Test
    fun `대중교통은 걷기 버스 걷기 지하철 걷기 도착 순서로 구간을 만든다`() {
        val st = NavProgressBarPolicy.compute(
            mode = TravelMode.TRANSIT, steps = transitSteps, currentIndex = 0,
            remainingToNextStepM = 60.0, destinationName = "수산물회센타"
        )
        assertTrue(st.visible)
        assertEquals(
            listOf(
                NavProgressBarPolicy.Icon.WALK,
                NavProgressBarPolicy.Icon.BUS,
                NavProgressBarPolicy.Icon.WALK,
                NavProgressBarPolicy.Icon.SUBWAY,
                NavProgressBarPolicy.Icon.WALK,
                NavProgressBarPolicy.Icon.ARRIVE
            ),
            st.segments.map { it.icon }
        )
        assertEquals("시청앞 정류장까지 걷기", st.segments[0].label) // 연속 도보 2스텝은 하나로 묶임
        assertEquals("72번 버스 이동 중", st.segments[1].label)
        assertEquals("인천역까지 걷기", st.segments[2].label)
        assertEquals("1호선 이동 중", st.segments[3].label)
        assertEquals("수산물회센타까지 걷기", st.segments[4].label)
        assertEquals("목적지 도착", st.segments[5].label)
    }

    @Test
    fun `버스 승차 중에는 현재 정류장 안내를 상세 줄에 보여 준다`() {
        val info = "현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 2정류장 남음"
        val st = NavProgressBarPolicy.compute(
            mode = TravelMode.TRANSIT, steps = transitSteps, currentIndex = 2,
            remainingToNextStepM = 1000.0, destinationName = "수산물회센타", transitInfo = info
        )
        assertEquals(1, st.activeIndex)
        assertEquals("72번 버스 이동 중", st.label)
        assertEquals(info, st.detail)
        // 전체 4000m 중 도보 150m + 버스 1000m = 1150/4000
        assertEquals(1150.0 / 4000.0, st.fraction.toDouble(), 0.001)
    }

    @Test
    fun `환승 도보 중에는 다음 정류장까지 걷기 구간이 활성이다`() {
        val st = NavProgressBarPolicy.compute(
            mode = TravelMode.TRANSIT, steps = transitSteps, currentIndex = 3,
            remainingToNextStepM = 100.0, destinationName = "수산물회센타",
            transitInfo = "이전 승차 정보" // 도보 구간에서는 정류장 안내를 쓰지 않는다
        )
        assertEquals(2, st.activeIndex)
        assertEquals("인천역까지 걷기", st.label)
        assertTrue(st.detail.startsWith("남은 거리"))
        // 지난 거리 = 150 + 2000 + 100 = 2250 / 4000
        assertEquals(2250.0 / 4000.0, st.fraction.toDouble(), 0.001)
    }

    @Test
    fun `지하철 구간 아이콘은 지하철이고 마지막 도보는 목적지 이름이다`() {
        val st = NavProgressBarPolicy.compute(
            mode = TravelMode.TRANSIT, steps = transitSteps, currentIndex = 5,
            remainingToNextStepM = 150.0, destinationName = "수산물회센타"
        )
        assertEquals(4, st.activeIndex)
        assertEquals("수산물회센타까지 걷기", st.label)
    }

    // ── 3. 표시 조건과 아이콘 분류 ────────────────────────────────────────

    @Test
    fun `차량이거나 스텝이 없으면 숨긴다`() {
        assertFalse(NavProgressBarPolicy.compute(TravelMode.DRIVING, transitSteps, 0, 100.0).visible)
        assertFalse(NavProgressBarPolicy.compute(TravelMode.WALKING, emptyList(), 0, 100.0).visible)
        assertFalse(NavProgressBarPolicy.compute(null, transitSteps, 0, 100.0).visible)
        assertEquals(NavProgressBarPolicy.State.HIDDEN, NavProgressBarPolicy.compute(TravelMode.DRIVING, transitSteps, 0, 100.0))
    }

    @Test
    fun `승차 수단별 아이콘을 고른다`() {
        assertEquals(NavProgressBarPolicy.Icon.BUS, NavProgressBarPolicy.rideIcon(step(transitType = "BUS")))
        assertEquals(NavProgressBarPolicy.Icon.BUS, NavProgressBarPolicy.rideIcon(step(transitType = "EXPRESSBUS")))
        assertEquals(NavProgressBarPolicy.Icon.SUBWAY, NavProgressBarPolicy.rideIcon(step(transitType = "SUBWAY")))
        assertEquals(NavProgressBarPolicy.Icon.SUBWAY, NavProgressBarPolicy.rideIcon(step(transitType = "TRAIN")))
        assertEquals(NavProgressBarPolicy.Icon.CAR, NavProgressBarPolicy.rideIcon(step(transitType = "")))
    }

    @Test
    fun `거리 문구는 10m 반올림과 km 단위를 쓴다`() {
        assertEquals("0m", NavProgressBarPolicy.formatDistanceM(2.0))
        assertEquals("120m", NavProgressBarPolicy.formatDistanceM(123.0))
        assertEquals("1.0km", NavProgressBarPolicy.formatDistanceM(999.0))
        assertEquals("1.2km", NavProgressBarPolicy.formatDistanceM(1234.0))
    }

    @Test
    fun `남은 거리를 모르면 현재 스텝 진행률은 0이고 범위를 벗어나지 않는다`() {
        val st = NavProgressBarPolicy.compute(
            mode = TravelMode.TRANSIT, steps = transitSteps, currentIndex = 2,
            remainingToNextStepM = -1.0, destinationName = "수산물회센타"
        )
        assertEquals(150.0 / 4000.0, st.fraction.toDouble(), 0.001)
        assertTrue(st.fraction in 0f..1f)
        // 남은 거리가 스텝 거리보다 커도 0..1 범위
        val st2 = NavProgressBarPolicy.compute(
            mode = TravelMode.TRANSIT, steps = transitSteps, currentIndex = 2,
            remainingToNextStepM = 99999.0
        )
        assertTrue(st2.fraction in 0f..1f)
    }
}
