package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 (#1·#2) 단위 테스트 — 대중교통 카드(큰 총 소요시간·필터·구간 줄) 와 승차 배너·정거장 남음.
 */
class V53TransitOptionTest {

    private fun ride(
        type: String, line: String, board: String, alight: String, durSec: Double,
        stops: Int = 5, depart: String = "", arrive: String = "", fare: Int = 0
    ) = NavigationStep(
        instruction = "$type $line 승차",
        maneuver = "straight",
        distance = 3000.0,
        duration = durSec,
        locationLat = 37.4563,
        locationLng = 126.7052,
        transitType = type,
        transitLine = line,
        boardStop = board,
        alightStop = alight,
        stopCount = stops,
        departTime = depart,
        arriveTime = arrive,
        fareWon = fare
    )

    private fun walk(dist: Double, durSec: Double) = NavigationStep(
        instruction = "도보", maneuver = "straight", distance = dist, duration = durSec,
        locationLat = 37.4563, locationLng = 126.7052, transitType = "WALK"
    )

    private val arrive = NavigationStep("목적지 도착", "arrive", 0.0, 0.0, 37.5665, 126.9780)

    private fun result(steps: List<NavigationStep>, durSec: Double, fare: Int) =
        RouteResult(emptyList(), steps, 20000.0, durSec, TravelMode.TRANSIT.key, fareWon = fare)

    private fun option(
        steps: List<NavigationStep>, durSec: Double, fare: Int, category: String, badges: List<String>
    ): TransitRouteOption {
        val r = result(steps, durSec, fare)
        val rides = steps.filter { it.transitType.isNotEmpty() && it.transitType != "WALK" && it.transitType != "CAR" }
        return TransitRouteOption(
            result = r, modeCategory = category, modeLabel = category, badges = badges,
            fareWon = fare, transferCount = (rides.size - 1).coerceAtLeast(0), durationSec = durSec,
            chainSummary = SummaryBuilder.buildTransitChainSummary(steps), firstRide = rides.firstOrNull()
        )
    }

    // 공개 좌표 기반 예시 데이터(개인 주소 없음): 인천광역시청 → 서울역
    private val busOnly = option(
        listOf(
            walk(240.0, 200.0),
            ride("BUS", "3-2", "인천종합터미널", "서산공용버스터미널", 5580.0, depart = "18:10", arrive = "19:25", fare = 1500),
            arrive
        ),
        10320.0, 15000, "BUS", listOf("⚡ 최단시간")
    )
    private val subwayOnly = option(
        listOf(
            walk(180.0, 150.0),
            ride("SUBWAY", "인천2호선", "석천사거리", "부평역", 1800.0, depart = "18:12", arrive = "18:42", fare = 1250),
            walk(120.0, 100.0),
            ride("SUBWAY", "7호선", "부평역", "서울역", 2400.0, depart = "18:45", arrive = "19:25", fare = 1550),
            arrive
        ),
        11880.0, 15000, "SUBWAY", listOf("🔄 최소환승")
    )
    private val mixed = option(
        listOf(
            walk(150.0, 130.0),
            ride("BUS", "72", "시청앞", "부평역", 1200.0, depart = "18:15", arrive = "18:35"),
            ride("SUBWAY", "1호선", "부평역", "인천역", 900.0, depart = "18:40", arrive = "18:55"),
            arrive
        ),
        12600.0, 12500, "MIXED", emptyList()
    )
    private val all = listOf(busOnly, subwayOnly, mixed)

    @Test
    fun `필터 다섯 가지가 거르고 정렬한다`() {
        assertEquals(5, TransitFilter.entries.size)
        assertEquals(listOf("all", "fastest", "fewest", "bus", "subway"), TransitFilter.entries.map { it.key })
        assertEquals(listOf("전체", "최단시간", "최소환승", "버스만", "지하철만"), TransitFilter.entries.map { it.labelKo })
        // 전체: 시간 오름차순
        assertEquals(listOf(10320.0, 11880.0, 12600.0), V53TransitOptionPolicy.apply(all, TransitFilter.ALL).map { it.durationSec })
        // v0.74 (TRANSIT-FILTER-01): 최단시간은 가장 빠른 후보(1분 이내)만 — 전체와 다른 부분집합
        assertEquals(listOf(10320.0), V53TransitOptionPolicy.apply(all, TransitFilter.FASTEST).map { it.durationSec })
        // 최소환승: 환승 수가 가장 적은 후보만(버스만 0회)
        val fewest = V53TransitOptionPolicy.apply(all, TransitFilter.FEWEST_TRANSFERS)
        assertEquals(0, fewest.first().transferCount)
        assertEquals(listOf(busOnly), fewest)
        // 버스만: BUS 만
        assertEquals(listOf(busOnly), V53TransitOptionPolicy.apply(all, TransitFilter.BUS_ONLY))
        // 지하철만: SUBWAY 만 (MIXED 제외)
        assertEquals(listOf(subwayOnly), V53TransitOptionPolicy.apply(all, TransitFilter.SUBWAY_ONLY))
        // 개수
        assertEquals(3, V53TransitOptionPolicy.countFor(all, TransitFilter.ALL))
        assertEquals(1, V53TransitOptionPolicy.countFor(all, TransitFilter.BUS_ONLY))
        assertEquals(1, V53TransitOptionPolicy.countFor(all, TransitFilter.SUBWAY_ONLY))
        assertEquals(1, V53TransitOptionPolicy.countFor(all, TransitFilter.FASTEST))
        assertEquals(1, V53TransitOptionPolicy.countFor(all, TransitFilter.FEWEST_TRANSFERS))
        assertEquals("버스만 1", V53TransitOptionPolicy.chipLabel(all, TransitFilter.BUS_ONLY))
        // 필터 결과가 없으면 빈 목록 + 안내 문구
        assertTrue(V53TransitOptionPolicy.apply(listOf(busOnly), TransitFilter.SUBWAY_ONLY).isEmpty())
        assertTrue(V53TransitOptionPolicy.emptyMessage(TransitFilter.SUBWAY_ONLY).contains("지하철만"))
    }

    @Test
    fun `총 소요시간 헤드라인은 시간 분으로 가장 크게 보여 준다`() {
        assertEquals("2시간 52분", V53TransitOptionPolicy.headline(10320.0))
        assertEquals("42분", V53TransitOptionPolicy.headline(2520.0))
        assertEquals("1시간", V53TransitOptionPolicy.headline(3600.0))
        assertEquals("1시간 5분", V53TransitOptionPolicy.headline(3900.0))
        assertEquals("1분", V53TransitOptionPolicy.headline(10.0))
    }

    @Test
    fun `출발 도착 시각은 오전 오후로 바꾸고 요금과 잇는다`() {
        assertEquals("오후 6:37", V53TransitOptionPolicy.clock12("18:37"))
        assertEquals("오전 9:05", V53TransitOptionPolicy.clock12("09:05"))
        assertEquals("오전 0:10", V53TransitOptionPolicy.clock12("00:10"))
        assertEquals("오후 12:30", V53TransitOptionPolicy.clock12("12:30"))
        // 버스만 카드: 18:10 출발 - 19:25 도착 · 15,000원
        assertEquals("오후 6:10 - 오후 7:25 · 15,000원", V53TransitOptionPolicy.scheduleLine(busOnly))
        // 시각·요금 모르면 빈 문자열
        val none = option(listOf(ride("BUS", "72", "A", "B", 600.0)), 600.0, 0, "BUS", emptyList())
        assertEquals("", V53TransitOptionPolicy.scheduleLine(none))
    }

    @Test
    fun `카드 뱃지 줄과 노선 배지`() {
        assertEquals("최단시간", V53TransitOptionPolicy.badgeLine(busOnly))
        assertEquals("최소환승", V53TransitOptionPolicy.badgeLine(subwayOnly))
        assertEquals("최적", V53TransitOptionPolicy.badgeLine(mixed))
        val busStep = (busOnly.result.steps[1])
        assertEquals("3-2", V53TransitOptionPolicy.lineBadge(busStep))
        val subStep = subwayOnly.result.steps[1]
        assertEquals("인천2호선", V53TransitOptionPolicy.lineBadge(subStep))
        assertEquals("72번", V53TransitOptionPolicy.lineBadge(ride("BUS", "72", "a", "b", 100.0)))
    }

    @Test
    fun `구간별 줄은 도보와 승차를 배지 시간 요금으로 그린다`() {
        val segs = V53TransitOptionPolicy.segmentLines(busOnly.result)
        assertEquals(2, segs.size)
        assertEquals("walk", segs[0].kind)
        assertEquals("🚶", segs[0].icon)
        assertTrue(segs[0].detail.startsWith("도보 240m"))
        assertEquals("ride", segs[1].kind)
        assertEquals("🚌", segs[1].icon)
        assertEquals("3-2", segs[1].badge)
        assertEquals("인천종합터미널 > 서산공용버스터미널", segs[1].detail)
        assertEquals("1시간 33분", segs[1].timeText)
        assertEquals("1,500원", segs[1].fareText)
        assertTrue(segs[1].line().contains("🚌 3-2 · 인천종합터미널 > 서산공용버스터미널 · 1시간 33분 · 1,500원"))
        // 지하철은 🚇
        val sub = V53TransitOptionPolicy.segmentLines(subwayOnly.result).filter { it.kind == "ride" }
        assertEquals(2, sub.size)
        assertEquals("🚇", sub[0].icon)
        assertEquals("인천2호선", sub[0].badge)
        // 요금 모르면 요금 표시 생략
        val noFare = V53TransitOptionPolicy.segmentLines(mixed.result).first { it.kind == "ride" }
        assertEquals("", noFare.fareText)
        assertFalse(noFare.line().contains("원"))
    }

    @Test
    fun `카드 한 장은 헤드라인 일정 뱃지 구간을 묶는다`() {
        val card = V53TransitOptionPolicy.card(busOnly)
        assertEquals("2시간 52분", card.headline)
        assertEquals("오후 6:10 - 오후 7:25 · 15,000원", card.scheduleLine)
        assertEquals("최단시간", card.badgeLine)
        assertEquals(2, card.segments.size)
        // 필터별 카드 목록
        val cards = V53TransitOptionPolicy.cards(all, TransitFilter.SUBWAY_ONLY)
        assertEquals(1, cards.size)
        assertEquals(subwayOnly, cards[0].option)
    }
}
