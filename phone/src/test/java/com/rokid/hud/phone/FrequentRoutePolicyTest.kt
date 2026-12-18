package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * v3.6 경로 방식 선택 — `[추천 도로]` vs `[자주 가는 경로]` 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"길안내 자주가는 경로할지, 추천도로선택하게 버튼 만들것"*
 */
class FrequentRoutePolicyTest {

    private fun tempFile(): File = Files.createTempFile("freq-route", ".json").toFile().apply { delete() }

    private fun step(road: String, lat: Double, lng: Double) =
        NavigationStep(
            instruction = "직진 — $road",
            maneuver = "straight",
            distance = 500.0,
            duration = 40.0,
            locationLat = lat,
            locationLng = lng,
            roadName = road
        )

    private fun route(vararg roads: String, latOffset: Double = 0.0): RouteResult {
        val lng = 126.70
        val lat = 37.45 + latOffset
        val wps = (0..10).map { i -> Waypoint(lat + i * 0.001, lng) }
        val steps = roads.mapIndexed { i, r -> step(r, lat + i * 0.001, lng) }
        return RouteResult(wps, steps, totalDistance = 1200.0, totalDuration = 900.0, mode = "driving")
    }

    @Test
    fun `주행 이력은 목적지별로 저장되고 다시 읽힌다`() {
        val store = FrequentRouteStore(tempFile()) { 5_000L }
        store.record("37.450,126.700", listOf("인주대로", "경인로"), listOf("37.450,126.700", "37.451,126.700"))
        store.record("37.500,127.000", listOf("남동대로"), listOf("37.500,127.000"), nowMs = 6_000L)

        assertEquals(2, store.count())
        val entries = store.entriesFor("37.450,126.700")
        assertEquals(1, entries.size)
        assertEquals(listOf("인주대로", "경인로"), entries[0].roadNames)
        assertEquals(listOf("37.450,126.700", "37.451,126.700"), entries[0].cells)
        assertEquals(5_000L, entries[0].atMs)
        // 다른 목적지 이력은 섞이지 않는다
        assertEquals(1, store.entriesFor("37.500,127.000").size)
        assertTrue(store.entriesFor("없는 목적지").isEmpty())
    }

    @Test
    fun `목적지 키는 약 100m 격자로 묶는다`() {
        assertEquals(FrequentRouteStore.destKey(37.4501, 126.7002), FrequentRouteStore.destKey(37.4502, 126.7003))
        assertEquals("37.450,126.700", FrequentRouteStore.destKey(37.4501, 126.7002))
    }

    @Test
    fun `경로의 대표 도로명과 좌표 셀을 뽑는다`() {
        val r = route("인주대로", "인주대로", "경인로", "")
        assertEquals(listOf("인주대로", "경인로"), FrequentRoutePolicy.roadNamesOf(r))
        val cells = FrequentRoutePolicy.cellsOf(r.waypoints)
        assertTrue(cells.isNotEmpty())
        assertTrue(cells.all { it.matches(Regex("^-?\\d+\\.\\d{3},-?\\d+\\.\\d{3}$")) })
        // 격자 간격(0.002°)보다 촘촘한 점들은 같은 셀로 묶인다
        assertTrue(cells.size < r.waypoints.size)
    }

    @Test
    fun `이력이 있으면 자주 간 도로와 겹치는 후보를 고른다`() {
        val recommended = route("인주대로", "경인로")
        val frequent = route("남동대로", "백범로", latOffset = 0.01)

        val store = FrequentRouteStore(tempFile())
        // 과거에 '남동대로·백범로' 경로로 자주 달렸다
        val histRoute = route("남동대로", "백범로", latOffset = 0.01)
        store.record(
            "37.450,126.700",
            FrequentRoutePolicy.roadNamesOf(histRoute),
            FrequentRoutePolicy.cellsOf(histRoute.waypoints),
            nowMs = 1_000L
        )
        store.record(
            "37.450,126.700",
            FrequentRoutePolicy.roadNamesOf(histRoute),
            FrequentRoutePolicy.cellsOf(histRoute.waypoints),
            nowMs = 2_000L
        )

        val candidates = listOf(
            FrequentRoutePolicy.candidate("추천", recommended),
            FrequentRoutePolicy.candidate("대안 1", frequent)
        )
        val history = store.entriesFor("37.450,126.700")
        assertEquals(2, history.size)

        // 점수: 자주 간 경로가 더 높다
        val scoreRec = FrequentRoutePolicy.score(candidates[0], history)
        val scoreFreq = FrequentRoutePolicy.score(candidates[1], history)
        assertTrue("rec=$scoreRec freq=$scoreFreq", scoreFreq > scoreRec)

        val choice = FrequentRoutePolicy.choose(candidates, history)!!
        assertTrue(choice.usedFrequent)
        assertEquals("대안 1", choice.candidateLabel)
        assertEquals(frequent.totalDistance, choice.result.totalDistance, 1e-9)
        assertEquals(FrequentRoutePolicy.NOTICE_USED_FREQUENT, choice.notice)
    }

    @Test
    fun `이력이 없으면 추천 도로로 폴백하고 안내 문구를 돌려준다`() {
        val rec = route("인주대로")
        val alt = route("남동대로", latOffset = 0.01)
        val candidates = listOf(
            FrequentRoutePolicy.candidate("추천", rec),
            FrequentRoutePolicy.candidate("대안 1", alt)
        )
        val choice = FrequentRoutePolicy.choose(candidates, emptyList())!!
        assertFalse(choice.usedFrequent)
        assertEquals("추천", choice.candidateLabel)
        assertEquals(rec.totalDistance, choice.result.totalDistance, 1e-9)
        assertEquals("자주 가는 경로 이력이 없어 추천 도로로 안내합니다", choice.notice)
    }

    @Test
    fun `이력이 있어도 맞는 후보가 없으면 추천 도로로 폴백한다`() {
        val rec = route("인주대로")
        val alt = route("남동대로", latOffset = 0.01)
        val candidates = listOf(
            FrequentRoutePolicy.candidate("추천", rec),
            FrequentRoutePolicy.candidate("대안 1", alt)
        )
        val history = listOf(
            FrequentRouteEntry("37.450,126.700", listOf("전혀다른로"), listOf("0.000,0.000"), 1_000L)
        )
        val choice = FrequentRoutePolicy.choose(candidates, history)!!
        assertFalse(choice.usedFrequent)
        assertEquals("추천", choice.candidateLabel)
        assertEquals(FrequentRoutePolicy.NOTICE_NO_MATCH, choice.notice)
    }

    @Test
    fun `후보가 비면 null`() {
        assertNull(FrequentRoutePolicy.choose(emptyList(), emptyList()))
    }

    @Test
    fun `저장소는 오래된 이력부터 버리고 최대 개수를 지킨다`() {
        val store = FrequentRouteStore(tempFile())
        for (i in 0 until FrequentRouteStore.MAX_ENTRIES + 10) {
            store.record("37.450,126.700", listOf("인주대로$i"), emptyList(), nowMs = i.toLong())
        }
        assertEquals(FrequentRouteStore.MAX_ENTRIES, store.count())
        // 가장 최신(마지막)이 남아 있다
        assertTrue(store.entriesFor("37.450,126.700").any { it.roadNames == listOf("인주대로${FrequentRouteStore.MAX_ENTRIES + 9}") })
        assertFalse(store.entriesFor("37.450,126.700").any { it.roadNames == listOf("인주대로0") })
    }
}
