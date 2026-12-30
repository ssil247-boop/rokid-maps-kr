package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 **종합 시나리오 시뮬레이션 (멀티 라운드 E2E)** — 실제 한 사이클을 부품 단위로 이어 붙여 검증한다.
 *
 *  시나리오 A: 검색 → 장소 시트 → 도착 → 이동수단 4칩 → 대중교통 필터/카드 → 첫 승차 배너 →
 *             탑승 중 정거장 남음 → StateMessage → 안경 승차 배너
 *  시나리오 B: 카카오 길찾기 파싱(고속도로 진입·IC·요금소) → 사전 안내 → `잠시 후 경인고속도로로 진입하세요.`
 *             → 일반 회전 안내 중복 0 → 폰 배너/안경 HUD → StateMessage 왕복
 *  시나리오 C: 자전거 이동수단(아이콘 모드) + 차량 경로 비교 카드(실시간 추천·무료우선·큰길) + 비교 표기
 *
 * 각 시나리오는 **라운드 1 → 발견 사항 반영 → 라운드 2(회귀)** 로 두 번 돌린다.
 */
class V53E2ESimulationTest {

    private fun rideStep(line: String, board: String, alight: String, stops: Int = 5) = NavigationStep(
        instruction = "버스 $line 승차", maneuver = "straight", distance = 3000.0, duration = 900.0,
        locationLat = 37.4563, locationLng = 126.7052, transitType = "BUS", transitLine = line,
        boardStop = board, alightStop = alight, stopCount = stops
    )

    private fun walkStep(dist: Double, dur: Double) = NavigationStep(
        instruction = "도보", maneuver = "straight", distance = dist, duration = dur,
        locationLat = 37.4563, locationLng = 126.7052, transitType = "WALK"
    )

    private val arrive = NavigationStep("목적지 도착", "arrive", 0.0, 0.0, 37.5547, 126.9707)

    private fun transitOption(steps: List<NavigationStep>, durSec: Double, fare: Int, cat: String, badges: List<String>): TransitRouteOption {
        val r = RouteResult(emptyList(), steps, 20000.0, durSec, TravelMode.TRANSIT.key, fareWon = fare)
        val rides = steps.filter { it.transitType.isNotEmpty() && it.transitType != "WALK" }
        return TransitRouteOption(
            result = r, modeCategory = cat, modeLabel = cat, badges = badges, fareWon = fare,
            transferCount = (rides.size - 1).coerceAtLeast(0), durationSec = durSec,
            chainSummary = SummaryBuilder.buildTransitChainSummary(steps), firstRide = rides.firstOrNull()
        )
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 A — 검색 → 장소 시트 → 도착 → 대중교통 카드 → 탑승 → 정거장 남음 → 안경 배너
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioA(round: Int) {
        // ① 검색 결과(공개 좌표: 인천광역시청)를 누르면 장소 시트부터 — 경로로 바로 넘어가지 않는다
        val place = SearchResult("인천광역시청, 인천 남동구 정각로 29", 37.4563, 126.7052)
        assertEquals(PlaceFlowStage.PLACE_SHEET, V53PlaceFlowPolicy.stageAfterSearchResultTap())
        assertFalse(V53PlaceFlowPolicy.loadsTransitOnSearch())
        val dist = V53PlaceFlowPolicy.distanceMeters(37.4563, 126.7052, 37.5547, 126.9707)!!
        val ui = V53PlaceSheetPolicy.sheet(place, dist)
        assertEquals("인천광역시청", ui.title)
        assertEquals("관공서", ui.typeLabel)
        assertEquals(listOf("출발", "도착", "공유"), ui.actions.map { it.labelKo })
        assertTrue(ui.distanceText.endsWith("km"))
        assertEquals(PlaceFlowStage.PLACE_SHEET, V53PlaceFlowPolicy.stageAfter(PlaceSheetAction.ORIGIN))
        assertEquals(PlaceFlowStage.PLACE_SHEET, V53PlaceFlowPolicy.stageAfter(PlaceSheetAction.SHARE))
        val share = V53PlaceFlowPolicy.shareText(place)
        assertTrue(share.contains("https://map.kakao.com/link/map/"))
        assertFalse(share.contains("apikey", true))

        // ② `도착` → 이동수단 선택(대중교통·차량·도보·자전거)
        assertEquals(PlaceFlowStage.MODE_SELECT, V53PlaceFlowPolicy.stageAfter(PlaceSheetAction.DESTINATION))
        assertEquals(4, V53PlaceFlowPolicy.MODE_CHIP_ORDER.size)
        assertTrue(V53PlaceFlowPolicy.MODE_CHIP_ORDER.contains(TravelMode.BICYCLE))

        // ③ 대중교통 카드 3장 — 총 소요시간 가장 크게, 필터 동작
        val fastest = transitOption(
            listOf(walkStep(240.0, 200.0), rideStep("3-2", "인천종합터미널", "서산공용버스터미널"), arrive),
            10320.0, 15000, "BUS", listOf("⚡ 최단시간")
        )
        val subway = transitOption(
            listOf(walkStep(180.0, 150.0), rideStep("인천2호선", "석천사거리", "부평역"), arrive),
            11880.0, 15000, "SUBWAY", listOf("🔄 최소환승")
        )
        val mixed = transitOption(
            listOf(walkStep(150.0, 130.0), rideStep("72", "시청앞", "부평역"), arrive),
            12600.0, 12500, "MIXED", emptyList()
        )
        val options = listOf(fastest, subway, mixed)
        val cards = V53TransitOptionPolicy.cards(options, TransitFilter.ALL)
        assertEquals(3, cards.size)
        assertEquals("2시간 52분", cards[0].headline) // 가장 큰 글씨로 맨 위
        assertEquals("버스만 1", V53TransitOptionPolicy.chipLabel(options, TransitFilter.BUS_ONLY))
        assertEquals(1, V53TransitOptionPolicy.cards(options, TransitFilter.SUBWAY_ONLY).size)
        val fastestSeg = cards[0].segments.last()
        assertEquals("3-2", fastestSeg.badge)
        assertEquals("인천종합터미널 > 서산공용버스터미널", fastestSeg.detail)
        assertTrue(fastestSeg.timeText.endsWith("분"))

        // ④ 도보 후 정류장 도착 — 몇 번 버스 탑승인지 폰·안경 배너로
        val ride = rideStep("72", "시청앞", "구월사거리")
        assertEquals("🚶 시청앞 정류장까지 240m · 72번 버스 탑승", V53TransitBannerPolicy.bannerFor(ride, 240.0, false))
        val atStop = V53TransitBannerPolicy.bannerFor(ride, 20.0, false)
        assertEquals("🚏 시청앞 정류장 · 72번 버스 탑승", atStop)
        // 지하철은 몇 호선·방면까지
        val subwayRide = NavigationStep(
            instruction = "지하철 승차", maneuver = "straight", distance = 8000.0, duration = 1200.0,
            locationLat = 37.4750, locationLng = 126.6200, transitType = "SUBWAY", transitLine = "1호선",
            boardStop = "인천역", alightStop = "동암", stopCount = 4, transitDirection = "인천"
        )
        assertEquals("🚇 인천역 · 1호선 인천 방면 열차 탑승", V53TransitBannerPolicy.bannerFor(subwayRide, 10.0, false))

        // ⑤ 탑승 중 정거장을 지날 때마다 현재 정류장 + `3정거장 남음`
        val info3 = "현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 " + V53TransitBannerPolicy.remainText(3)
        assertTrue(info3.endsWith("3정거장 남음"))
        assertEquals("현재 남동구청 정류장 · 3정거장 남음", V53TransitBannerPolicy.rideRemainLine("남동구청 정류장", 3))
        // 정거장이 줄어든다
        val remainLine = V53TransitBannerPolicy.rideRemainLine("만수동 정류장", 2)
        assertTrue(remainLine.contains("2정거장 남음"))

        // ⑥ StateMessage → 안경이 같은 승차 배너를 받는다(3분할 가운데 맨 아래 한 줄)
        val msg = StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 0f, speed = 0f, accuracy = 5f,
            transitStopInfo = info3, transitBoardText = atStop, travelMode = "transit",
            iconMode = "bus", transitArrivalText = "72번 · 3분 후 도착"
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals(atStop, decoded.transitBoardText)
        assertEquals("현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 3정거장 남음", decoded.transitStopInfo)
        // (안경의 우선 표시 규칙은 glasses 모듈 V53GlassesTest 에서 같은 값로 검증한다)
        assertEquals("72번 · 3분 후 도착", decoded.transitArrivalText)
        // (round 표시는 실패 메시지 구분용)
        assertTrue("round $round", decoded.transitBoardText!!.isNotEmpty())
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 B — 고속도로 진입·IC·요금소 안내 → 음성 중복 0 → StateMessage → 안경
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioB(round: Int) {
        fun step(g: String, n: String, road: String = "") = NavigationStep(
            instruction = "$g — $n", maneuver = "straight", distance = 500.0, duration = 40.0,
            locationLat = 37.4563, locationLng = 126.7052, roadName = road, guideName = n, guideText = g
        )
        val dir = step("경인고속도로 서울 방면으로 왼쪽 방향", "가좌IC", "인천대로")
        val entry = step("고속도로 입구", "서인천IC", "경인고속도로")
        val toll = step("톨게이트 진입", "인천TG", "경인고속도로")

        // ① 진입 스텝: 직전 방면 스텝에서 `서울 방면 왼쪽`을 이어받는다
        val guide = V53HighwayGuidancePolicy.guideFor(entry, null, dir)!!
        assertEquals(HighwayGuideKind.ENTER, guide.kind)
        assertEquals("서인천IC", guide.icName)
        assertEquals("경인고속도로", guide.highwayName)
        assertEquals("서울", guide.direction)

        // ② 음성 단계: 1km 밖 무음 → 800m 사전 → 중복 0 → 150m 직전 `진입하세요` → 중복 0
        val tracker = HighwayGuideVoiceTracker()
        val stepVoice = StepVoiceTracker()
        assertNull(tracker.announce(1, guide, 1500.0))
        val adv = tracker.announce(1, guide, 800.0)!!
        assertEquals(HighwayVoiceStage.ADVANCE, adv.stage)
        assertEquals("800m 앞 서인천IC 서울 방면 왼쪽에 고속도로 입구입니다.", adv.text)
        // 고속도로 전용 안내가 맡은 스텝은 일반 회전 안내가 다시 읽지 않는다
        stepVoice.markSpoken(1, StepVoiceRules.STAGE_ADVANCE, StepVoiceRules.STAGE_AT_TURN)
        assertNull(stepVoice.announce(1, entry.instruction, "ramp", 120.0, RoadClass.HIGHWAY, true))
        assertNull(tracker.announce(1, guide, 500.0))
        val at = tracker.announce(1, guide, 120.0)!!
        assertEquals(HighwayVoiceStage.AT_TURN, at.stage)
        assertEquals("잠시 후 경인고속도로로 진입하세요.", at.text)
        assertNull(tracker.announce(1, guide, 60.0))

        // ③ 요금소 — `이어서 요금소가 있습니다.`
        val tg = V53HighwayGuidancePolicy.guideFor(toll)!!
        assertEquals(HighwayGuideKind.TOLLGATE, tg.kind)
        assertEquals("이어서 요금소가 있습니다.", V53HighwayGuidancePolicy.atTurnVoice(tg))

        // ④ 폰 배너 → StateMessage → 안경 도로명 줄/배지
        val banner = V53HighwayGuidancePolicy.displayText(guide, 420.0)
        assertEquals("서인천IC · 경인고속도로 진입 · 서울 방면 · 400m", banner)
        val msg = StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 0f, speed = 20f, accuracy = 5f,
            highwayGuide = V53HighwayGuidancePolicy.hudText(guide), highwayGuideKind = guide.kind.key,
            roadClass = "highway", roadName = "경인고속도로"
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        // 안경 도로명 줄은 짧은 표기(고속도로명 진입), 상세는 폰 배너가 맡는다
        assertEquals("경인고속도로 진입 · 서울 방향", decoded.highwayGuide)
        assertEquals("enter", decoded.highwayGuideKind)
        assertEquals("highway", decoded.roadClass)
        assertTrue("round $round", decoded.highwayGuide!!.contains("경인고속도로"))
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 C — 자전거 아이콘 모드 + 차량 경로 비교 카드
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioC(round: Int) {
        // ① 자전거 이동수단 → 안경 아이콘 모드 bicycle
        assertEquals("bicycle", TransitArrivalRules.iconModeFor(TravelMode.BICYCLE.key, false, ""))
        assertEquals(TravelMode.BICYCLE, TravelMode.fromKey("bicycle"))
        // 기존 도보·차량·대중교통 아이콘 모드는 그대로
        assertEquals("walking", TransitArrivalRules.iconModeFor("walking", false, ""))
        assertEquals("driving", TransitArrivalRules.iconModeFor("driving", false, ""))
        assertEquals("bus", TransitArrivalRules.iconModeFor("transit", false, "BUS"))

        // ② 차량 경로 비교 카드 3장
        fun st(dist: Double, road: String, cls: String) = NavigationStep("직진", "straight", dist, dist / 15.0, 37.4563, 126.7052, roadName = road, roadClass = cls)
        val rec = RouteResult(emptyList(), listOf(st(20000.0, "인주대로", "general"), st(104000.0, "경인고속도로", "highway")), 124000.0, 6120.0, "driving", fareWon = 4830)
        val free = RouteResult(emptyList(), listOf(st(142000.0, "수인로", "general")), 142000.0, 9900.0, "driving", fareWon = 0)
        val main = RouteResult(emptyList(), listOf(st(126000.0, "경인고속도로", "highway")), 126000.0, 6600.0, "driving", fareWon = 6200)
        val cards = V53RouteOptionsPolicy.buildCards(
            listOf(
                DrivingRouteCandidate(rec, "RECOMMEND", 4830, "kakao"),
                DrivingRouteCandidate(free, "DISTANCE", 0, "kakao"),
                DrivingRouteCandidate(main, "TIME", 6200, "kakao")
            )
        )
        assertEquals(listOf("실시간 추천", "무료우선", "큰길"), cards.map { it.title })
        assertEquals("1시간 42분", cards[0].headline)
        assertEquals("124km · 통행료 4,830원", cards[0].detailLine)
        assertEquals("최단시간", cards[0].badge)
        assertEquals("", cards[0].compareLine)
        assertEquals("비교 +1시간 3분 · +18km", cards[1].compareLine)
        assertEquals("2시간 45분", cards[1].headline)
        // 선택한 카드의 경로가 그대로 안내에 쓸 수 있는 RouteResult 다
        assertEquals(0, cards[1].tollWon)
        assertEquals(142000.0, cards[1].result.totalDistance, 0.01)
        // 큰길 카드가 고속도로 비중 최대로 뽑혔다
        assertTrue(V53RouteOptionsPolicy.mainRoadShare(cards[2].result) > V53RouteOptionsPolicy.mainRoadShare(cards[0].result))
        assertTrue("round $round", cards.isNotEmpty())
    }

    @Test
    fun `시나리오 A 대중교통 흐름 — 2라운드`() {
        for (round in 1..2) scenarioA(round)
    }

    @Test
    fun `시나리오 B 고속도로 안내 — 2라운드`() {
        for (round in 1..2) scenarioB(round)
    }

    @Test
    fun `시나리오 C 자전거와 경로 카드 — 2라운드`() {
        for (round in 1..2) scenarioC(round)
    }
}
