package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.LandmarkItem
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.98 (versionCode 104) 폰 배선·정책 테스트.
 *  - #1/A2 아파트 전용 경량 쿼리·동 번호 제외·목적지 가점·도착 선조회
 *  - #2 모의주행 하차 후 환승·도보 후속 안내 SSOT(실주행 = 기본 = fromRoute)
 *  - #3 차량 옵션 5종·출처/차종 감면 통행료·목적지까지 거리
 *  - #5 A1 Overpass 엔드포인트·UA·Retry-After 백오프 / A3 주변 대형 건물 / A4 동 이름 폴백 / A5 Carto 삭제 / A6 레지스트리
 */
class V098FixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val policy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/V53RouteOptionsPolicy.kt").readText() }

    private fun step(dist: Double, road: String = "", cls: String = "general") =
        NavigationStep("직진", "straight", dist, dist / 15.0, 37.4563, 126.7052, roadName = road, roadClass = cls)

    private fun route(distM: Double, durSec: Double, steps: List<NavigationStep>, toll: Int = 0) =
        RouteResult(emptyList(), steps, distM, durSec, "driving", fareWon = toll)

    // ── #5 A1: Overpass 공용 엔드포인트·백오프 ────────────────────────────────

    @Test
    fun `V098_A1 Overpass 엔드포인트는 private coffee 1순위 후 overpass api de 폴백이다`() {
        assertEquals("https://overpass.private.coffee/api/interpreter", OverpassEndpoints.ENDPOINTS[0])
        assertEquals("https://overpass-api.de/api/interpreter", OverpassEndpoints.ENDPOINTS[1])
        assertEquals(2, OverpassEndpoints.ENDPOINTS.size)
        assertTrue(OverpassEndpoints.USER_AGENT.contains("BalniNavi/0.98"))
        assertTrue(OverpassEndpoints.READ_TIMEOUT_MS >= 15_000)
        // 429/504 Retry-After(초) 우선, 없으면 60초
        assertEquals(10_000L, OverpassEndpoints.backoffMs("10", 429))
        assertEquals(60_000L, OverpassEndpoints.backoffMs(null, 504))
        assertEquals(0L, OverpassEndpoints.backoffMs("10", 200))
        // 런타임 오류·HTML 은 실패로 본다
        assertFalse(OverpassEndpoints.isUsableBody("<html>502</html>"))
        assertFalse(OverpassEndpoints.isUsableBody("{\"remark\":\"runtime error: Query timed out\"}"))
        assertTrue(OverpassEndpoints.isUsableBody("{\"elements\": []}"))
        // 회로차단: 실패 기록 후 백오프 중, 성공 시 해제
        OverpassEndpoints.clearForTests()
        val ep = OverpassEndpoints.ENDPOINTS[0]
        val now = 1_000_000L
        OverpassEndpoints.recordFailure(ep, 504, "5", now)
        assertTrue(OverpassEndpoints.isBackedOff(ep, now + 4_000))
        assertFalse(OverpassEndpoints.isBackedOff(ep, now + 6_000))
        OverpassEndpoints.recordFailure(ep, 429, null, now)
        assertTrue(OverpassEndpoints.isBackedOff(ep, now + 59_000))
        OverpassEndpoints.recordSuccess(ep)
        assertFalse(OverpassEndpoints.isBackedOff(ep, now + 1_000))
        OverpassEndpoints.clearForTests()
    }

    @Test
    fun `V098_A1 모든 Overpass 클라이언트가 공용 엔드포인트와 UA 를 쓴다`() {
        for (f in listOf(
            "RoadFeatureClient.kt", "RoadSideDataClient.kt", "OverpassSpeedLimitClient.kt",
            "TurnLandmarkClient.kt", "PlaceDetailClient.kt", "MajorLandmarkClient.kt"
        )) {
            val src = repoFile("phone/src/main/java/com/rokid/hud/phone/$f").readText()
            assertTrue("$f OverpassEndpoints", src.contains("OverpassEndpoints"))
            assertFalse("$f kumi 잔류", src.contains("kumi.systems"))
        }
        val speed = repoFile("phone/src/main/java/com/rokid/hud/phone/OverpassSpeedLimitClient.kt").readText()
        assertTrue(speed.contains("OverpassEndpoints.recordFailure"))
        assertTrue(speed.contains("OverpassEndpoints.isBackedOff"))
    }

    // ── #1 / A2: 아파트 전용 쿼리·동 번호 제외·목적지 가점·선조회 ─────────────

    @Test
    fun `V098_A2 아파트는 전용 경량 쿼리로 relation 포함 조회하고 동 번호를 거른다`() {
        val client = repoFile("phone/src/main/java/com/rokid/hud/phone/MajorLandmarkClient.kt").readText()
        assertTrue(client.contains("internal fun fetchApartments("))
        assertTrue(client.contains("relation(\$around)") && client.contains("out center tags 80"))
        assertTrue(client.contains("ApartmentPoiPolicy.isNumericDongName(name)"))
        // 주요 지점 150건 쿼리에서는 아파트를 분리했다
        val mainQuery = client.substring(client.indexOf("private fun fetchOverpass("), client.indexOf("internal fun fetchApartments("))
        assertFalse("주요 쿼리에 아파트 혼입", mainQuery.contains("building=apartments"))
        // 목적지 주변 가점·단지명 병합
        val ranker = repoFile("phone/src/main/java/com/rokid/hud/phone/MajorLandmarkRanker.kt").readText()
        assertTrue(ranker.contains("ApartmentPoiPolicy.rankDistanceM("))
        assertTrue(ranker.contains("sameComplex("))
        val cands = listOf(
            LandmarkCandidate("삼산타운7단지 주공아파트", 37.5075, 126.7382, "apartment", 30.0),
            LandmarkCandidate("712", 37.5076, 126.7383, "apartment", 10.0),
            LandmarkCandidate("가정동한신휴플러스", 37.5313, 126.7337, "apartment", 3000.0),
            LandmarkCandidate("가정동 한신휴플러스아파트", 37.5314, 126.7338, "apartment", 3010.0),
            LandmarkCandidate("인천서부경찰서", 37.530, 126.730, "police", 100.0)
        )
        val ranked = MajorLandmarkRanker.rank(cands, destLat = 37.5313, destLng = 126.7337)
        val apts = ranked.filter { it.kind == "apartment" }
        assertTrue("동 번호 제외: $apts", apts.none { it.name == "712" })
        assertTrue("목적지 주변 단지 우선: $apts", apts.first().name.contains("한신휴플러스"))
        assertTrue("같은 단지 병합: $apts", apts.count { it.name.contains("한신휴플러스") } == 1)
    }

    @Test
    fun `V098_A2 모의주행 도착 구간 진입 시 캐시와 틱을 기다리지 않고 즉시 선조회한다`() {
        assertTrue(svc.contains("demoArrivalPrefetched"))
        assertTrue(svc.contains("arrivalZone"))
        assertTrue(svc.contains("<= 1200.0"))
        assertTrue(svc.contains("val prefetch = arrivalZone && !demoArrivalPrefetched"))
        assertTrue(svc.contains("if (!prefetch && cached != null && now - cached.first < LANDMARK_CACHE_TTL_MS)"))
        assertTrue(svc.contains("if (prefetch) landmarkPrefetchPending = true"))
        // 목적지 좌표·3경로 공통 인자
        assertTrue(svc.contains("MajorLandmarkClient.fetch(lat, lng, radiusM = radiusM, tmapKey = tmapKey, destLat = destLat, destLng = destLng)"))
        // 폰 지도도 목적지 주변 우선 가점
        assertTrue(main.contains("ApartmentPoiPolicy.selectForMap(items, navMapZoom, lat, lng, destLat = destLat, destLng = destLng)"))
    }

    // ── #2: 모의주행 하차 후 환승·도보 후속 안내 SSOT ─────────────────────────

    @Test
    fun `V098_2 하차 후 환승 문구와 TTS 는 실주행과 모의주행이 같은 공용 정책에서 나온다`() {
        val subway = NavigationStep("승차", "depart", 2000.0, 0.0, 37.5, 126.7, transitType = "SUBWAY", transitLine = "1호선")
        val walk = NavigationStep("도보", "straight", 240.0, 0.0, 37.5, 126.7, transitType = "WALK")
        val bus = NavigationStep("승차", "depart", 5000.0, 0.0, 37.5, 126.7, transitType = "BUS", transitLine = "72")
        val steps = listOf(subway, walk, bus)
        val next = TransitAfterRidePolicy.nextAfterRide(steps, 0)
        assertNotNull(next)
        assertTrue(next!!.isTransfer)
        assertEquals(240.0, next.walkDistanceM, 0.001)
        assertEquals("72번 버스", next.label)
        assertEquals("하차 후 환승 · 도보 240m → 72번 버스", TransitAfterRidePolicy.alightGuide(next))
        assertEquals("도보 240미터 이동해 72번 버스 승차입니다.", TransitAfterRidePolicy.spokenNextAfterRide(next))

        val finalNext = TransitAfterRidePolicy.nextAfterRide(listOf(subway, NavigationStep("도보", "straight", 320.0, 0.0, 37.5, 126.7, transitType = "WALK")), 0)!!
        assertFalse(finalNext.isTransfer)
        assertEquals("하차 후 도보 320m → 목적지", TransitAfterRidePolicy.alightGuide(finalNext))
        assertEquals("도보 320미터 이동하면 목적지입니다.", TransitAfterRidePolicy.spokenNextAfterRide(finalNext))

        // 실주행은 공용 정책에 위임하고, 모의주행도 같은 정책을 부른다
        assertTrue(nav.contains("TransitAfterRidePolicy.nextAfterRide(steps, rideIdx)"))
        assertTrue(nav.contains("TransitAfterRidePolicy.alightGuide(n, includeAlightPrefix)"))
        assertTrue(demo.contains("TransitAfterRidePolicy.nextAfterLeg("))
        assertTrue(demo.contains("TransitStopVoiceRules.alightText(unit, stops[j].name, afterSpoken)"))
        assertTrue(demo.contains("TransitStopVoiceRules.alightText(TRANSIT_UNIT, stops[alightIndex], busAfterSpoken)"))
        assertTrue(demo.contains("TransitStopVoiceRules.alightText(subwayUnit, subwayStops[subwayAlight], subwayAfterSpoken)"))
    }

    @Test
    fun `V098_2 기본 대중교통 모의주행 하차 1정거장 전과 하차 시점에 환승 도보 안내가 나온다`() {
        val demo = NavigationDemoPlayer(TravelMode.TRANSIT)
        val busAfter = demo.segments.first { it.key == "bus_ride_after_2" }
        assertTrue("1정거장 전 음성: ${busAfter.voice}", busAfter.voice!!.contains("도보 120미터 이동해 1호선 승차입니다."))
        assertTrue("1정거장 전 화면: ${busAfter.transitStopInfo}", busAfter.transitStopInfo.contains("하차 후 환승 · 도보 120m → 1호선"))
        val busAlight = demo.segments.first { it.key == "bus_alight" }
        assertTrue(busAlight.voice!!.contains("이번 정류장 구월사거리에서 하차하세요. 도보 120미터 이동해 1호선 승차입니다."))
        assertTrue(busAlight.transitStopInfo.contains("하차 후 환승 · 도보 120m → 1호선"))
        val subwayAfter = demo.segments.first { it.key == "subway_ride_after_1" }
        assertTrue(subwayAfter.voice!!.contains("도보 100미터 이동하면 목적지입니다."))
        assertTrue(subwayAfter.transitStopInfo.contains("하차 후 도보 100m → 목적지"))
        val subwayAlight = demo.segments.first { it.key == "subway_alight" }
        assertTrue(subwayAlight.voice!!.contains("이번 역 인천에서 하차하세요. 도보 100미터 이동하면 목적지입니다."))
        assertTrue(subwayAlight.transitStopInfo.contains("하차 후 도보 100m → 목적지"))
    }

    @Test
    fun `V098_2 fromRoute 대중교통 모의주행도 하차 후 환승 안내를 같은 문구로 붙인다`() {
        val p0 = com.rokid.hud.shared.protocol.Waypoint(37.4563, 126.7052)
        val p1 = com.rokid.hud.shared.protocol.Waypoint(37.4563, 126.7075)
        val p2 = com.rokid.hud.shared.protocol.Waypoint(37.4583, 126.7075)
        val p3 = com.rokid.hud.shared.protocol.Waypoint(37.4603, 126.7075)
        val p4 = com.rokid.hud.shared.protocol.Waypoint(37.4623, 126.7075)
        val stops = listOf("시청앞", "남동구청", "만수동", "인천대공원입구", "송내역", "구월사거리").mapIndexed { i, name ->
            TransitStop(name, p1.latitude, p1.longitude + i * 0.004, i)
        }
        val busRide = NavigationStep(
            "72번 버스 승차", "depart", 2000.0, 0.0, p1.latitude, p1.longitude,
            transitType = "bus", transitLine = "72", boardStop = "시청앞",
            alightStop = "구월사거리", stopCount = 5, transitStops = stops
        )
        val subwayStops = listOf("부평", "동암", "인천").mapIndexed { i, name ->
            TransitStop(name, p2.latitude, p2.longitude + i * 0.003, i)
        }
        val subwayRide = NavigationStep(
            "1호선 승차", "depart", 1800.0, 0.0, p2.latitude, p2.longitude,
            transitType = "subway", transitLine = "1호선", boardStop = "부평",
            alightStop = "인천", stopCount = 2, transitStops = subwayStops
        )
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2, p3, p4),
            steps = listOf(
                step(200.0).copy(transitType = "WALK"),
                busRide,
                step(120.0).copy(transitType = "WALK"),
                subwayRide,
                step(100.0).copy(transitType = "WALK"),
                step(0.0, cls = "general").copy(instruction = "목적지 도착", maneuver = "arrive")
            ),
            totalDistance = 4000.0, totalDuration = 900.0, mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, 37.4563, 126.7052, "목적지")
        val voices = demo.segments.mapNotNull { it.voice }
        // fromRoute 는 구간 거리를 경로 길이에 맞춰 재배분하므로 문구 구조(환승·도보·노선)로 확인한다
        assertTrue("버스 하차 후 환승 도보 안내: $voices", voices.any { it.contains("이동해 1호선 승차입니다.") })
        assertTrue("버스 하차 화면: $voices", demo.segments.any { it.transitStopInfo.contains("하차 후 환승 · 도보") && it.transitStopInfo.contains("→ 1호선") })
        assertTrue("최종 하차 후 목적지 안내: $voices", voices.any { it.contains("이번 역 인천에서 하차하세요. ") && (it.contains("목적지입니다.")) })
        assertTrue("최종 하차 화면 " + demo.segments.map { it.transitStopInfo }.filter { it.isNotBlank() }, demo.segments.any { it.transitStopInfo.contains("하차 후") && it.transitStopInfo.contains("목적지") })
    }

    // ── #3: 차량 옵션 5종 · 통행료 · 목적지 거리 ─────────────────────────────

    @Test
    fun `V098_3 차량 옵션은 5종까지 실제 후보가 있을 때만 만들고 중복을 제거한다`() {
        val rec = route(10000.0, 1000.0, listOf(step(5000.0, "경인고속도로", "highway"), step(5000.0, "인주대로", "general")), toll = 5000)
        val fastest = route(11000.0, 800.0, listOf(step(11000.0, "경인고속도로", "highway")), toll = 2200)
        val free = route(12000.0, 1200.0, listOf(step(6000.0, "수인로", "general"), step(6000.0, "남동로", "general")), toll = 0)
        val national = route(13000.0, 1300.0, listOf(step(13000.0, "국도42호선", "general")), toll = 0)
        val main = route(10500.0, 900.0, listOf(step(8400.0, "경부고속도로", "highway"), step(2100.0, "인주대로", "general")), toll = 4000)
        val list = listOf(
            DrivingRouteCandidate(rec, "RECOMMEND", 5000, "kakao"),
            DrivingRouteCandidate(fastest, "TIME", 2200, "tmap"),
            DrivingRouteCandidate(free, "DISTANCE", 0, "kakao"),
            DrivingRouteCandidate(national, "ALT", 0, "osrm"),
            DrivingRouteCandidate(main, "RECOMMEND_ALT", 4000, "kakao"),
            DrivingRouteCandidate(rec.copy(), "DUP", 5000, "kakao")
        )
        val cards = V53RouteOptionsPolicy.buildCards(list, 0L, VehicleClass.ECO_EV)
        assertEquals(5, cards.size)
        assertEquals(
            listOf("실시간 추천", "최단시간", "무료우선", "국도(일반도로)", "큰길"),
            cards.map { it.title }
        )
        // 중복 제거
        assertEquals(5, cards.map { it.kind }.toSet().size)
        // 최단시간 배지는 가장 빠른 카드(최단시간)에만
        assertEquals("최단시간", cards[1].badge)
        // 목적지까지 거리 상시 표시(`○.○km`)
        for (c in cards) assertTrue("목적지 거리: ${c.destLine}", c.destLine.startsWith("목적지까지 ") && c.destLine.contains("km"))
        // 실제 후보가 없으면 옵션을 지어내지 않는다
        val single = V53RouteOptionsPolicy.buildCards(listOf(DrivingRouteCandidate(rec, "RECOMMEND", 5000, "kakao")))
        assertEquals(1, single.size)
        // 무료만 있으면 통행료 0 → `무료`
        val freeOnly = V53RouteOptionsPolicy.buildCards(listOf(DrivingRouteCandidate(free, "RECOMMEND", 0, "kakao")), vehicle = VehicleClass.ECO_EV)
        assertEquals("무료", freeOnly[0].tollText)
        // 정책 파일에 5종 enum 이 있다
        assertTrue(policy.contains("FASTEST(\"fastest\", \"최단시간\")"))
        assertTrue(policy.contains("NATIONAL_ROAD(\"national\", \"국도(일반도로)\")"))
    }

    @Test
    fun `V098_3 통행료는 출처와 차종 감면을 반영하고 목적지 거리는 3경로 공통 표시된다`() {
        val rec = route(124000.0, 6120.0, listOf(step(90000.0, "경인고속도로", "highway")), toll = 4830)
        // TMAP 실제 요금 + 전기차 30% 감면 → 4,830 × 0.7 = 3,381 → 100원 단위 3,400원
        val tmap = V53RouteOptionsPolicy.routeTollSummary(rec, "tmap", VehicleClass.ECO_EV)
        assertEquals(3400, tmap.tollWon)
        assertEquals("통행료 3,400원 (경로 요금)", tmap.text)
        assertEquals("tmap", tmap.source)
        // 내연기관 1종은 감면 없음
        assertEquals("통행료 4,800원 (경로 요금)", V53RouteOptionsPolicy.routeTollSummary(rec, "tmap", VehicleClass.GENERAL_1).text)
        // 카카오 등 실제 요금 출처가 모호하면 `예상` 으로 정직하게 구분
        assertEquals("통행료 3,400원 (예상 · 출처 미확인)", V53RouteOptionsPolicy.routeTollSummary(rec, "kakao", VehicleClass.ECO_EV).text)
        // 요금 없음 + 고속 없음 → 무료
        val noToll = route(8000.0, 900.0, listOf(step(8000.0, "수인로", "general")), toll = 0)
        assertEquals("무료", V53RouteOptionsPolicy.routeTollSummary(noToll, "", VehicleClass.ECO_EV).text)
        assertEquals("목적지까지 124.0km", V53RouteOptionsPolicy.destDistanceLine(124000.0))
        assertEquals("목적지까지 850m", V53RouteOptionsPolicy.destDistanceLine(850.0))
        // 폰 요약·카드·모의주행 배선
        assertTrue(main.contains("card.tollText"))
        assertTrue(main.contains("card.destLine"))
        assertTrue(main.contains("V53RouteOptionsPolicy.routeTollSummary(result, \"\", veh)"))
        assertTrue(svc.contains("demoTollFare"))
    }

    // ── #5 A3·A4·A5·A6 ────────────────────────────────────────────────────────

    @Test
    fun `V098_A3 주변 대형 건물 파서는 5층 이상 건물만 외곽선으로 남긴다`() {
        val json = """
        {"elements":[
          {"type":"way","tags":{"building":"yes","height":"45 m","name":"대형빌딩"},"geometry":[
            {"lat":37.53130,"lon":126.73370},{"lat":37.53140,"lon":126.73370},{"lat":37.53140,"lon":126.73380},{"lat":37.53130,"lon":126.73370}]},
          {"type":"way","tags":{"building":"yes","building:levels":"4"},"geometry":[
            {"lat":37.53130,"lon":126.73370},{"lat":37.53140,"lon":126.73370},{"lat":37.53140,"lon":126.73380},{"lat":37.53130,"lon":126.73370}]},
          {"type":"way","tags":{"building":"yes","building:levels":"12","name":"층수빌딩"},"geometry":[
            {"lat":37.53150,"lon":126.73370},{"lat":37.53160,"lon":126.73370},{"lat":37.53160,"lon":126.73380},{"lat":37.53150,"lon":126.73370}]}
        ]}
        """.trimIndent()
        NearbyBuildingClient.clearForTests()
        val parsed = NearbyBuildingClient.parse(json, 37.5313, 126.7337)
        assertEquals(2, parsed.size)
        assertTrue(parsed.any { it.name == "대형빌딩" && it.heightM == 45.0 })
        assertTrue(parsed.any { it.name == "층수빌딩" && it.heightM == 36.0 })
        // 프로토콜 왕복 — nbOl 필드
        val msg = StateMessage(37.5, 126.6, 0f, 0f, 5f, nearbyOutline = "3:37.500000,126.600000;37.500100,126.600000;37.500100,126.600100;37.500000,126.600000")
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertTrue(decoded.nearbyOutline.startsWith("3:"))
        // 배선: 두 State 빌더 + 모의주행 + 안경 미니맵
        assertTrue(svc.contains("private fun nearbyOutlineFor(lat: Double, lng: Double, active: Boolean): String"))
        assertTrue(svc.contains("NearbyBuildingClient.outlineForHud(lat, lng)"))
        assertTrue(svc.contains("NearbyBuildingClient.refresh(lat, lng)"))
        assertTrue(svc.contains("nearbyOutline = nearbyOutlineFor(pos.latitude, pos.longitude, true)"))
        assertTrue(main.contains("private fun updateNearbyBuildingOutlines()"))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("drawTriplePlaceOutline(canvas, state.nearbyOutline"))
        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val nearbyOutline: String = \"\""))
    }

    @Test
    fun `V098_A4 역지오코딩 공란이면 OSM place 동 이름으로 폴백한다`() {
        val json = """{"elements":[
            {"type":"node","lat":37.5310,"lon":126.7330,"tags":{"place":"neighbourhood","name":"가정동"}},
            {"type":"node","lat":37.5350,"lon":126.7400,"tags":{"place":"suburb","name":"계산동"}}
        ]}"""
        PlaceNeighborhoodClient.clearForTests()
        assertEquals("가정동", PlaceNeighborhoodClient.parseNearest(json, 37.5313, 126.7337))
        assertEquals("", PlaceNeighborhoodClient.parseNearest("{\"elements\":[]}", 37.5313, 126.7337))
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/PlaceNeighborhoodClient.kt").readText()
        assertTrue(src.contains("quarter|neighbourhood|town|village"))
        assertTrue(svc.contains("PlaceNeighborhoodClient.cached(lat, lng)"))
        assertTrue(svc.contains("PlaceNeighborhoodClient.refresh(lat, lng)"))
    }

    @Test
    fun `V098_A5 깨진 Carto 폴백을 제거하고 A6 레지스트리를 갱신했다`() {
        assertFalse("폰 타일 Carto 제거", svc.contains("cartocdn"))
        val tile = repoFile("glasses/src/main/java/com/rokid/hud/glasses/TileManager.kt").readText()
        assertFalse("안경 타일 Carto 제거", tile.contains("cartocdn"))
        assertTrue(tile.contains("https://tile.openstreetmap.org/%d/%d/%d.png"))
        assertTrue(svc.contains("https://tile.openstreetmap.org/%d/%d/%d.png"))
        val reg = repoFile("shared/src/main/java/com/rokid/hud/shared/guide/PublicMapDataRegistry.kt").readText()
        assertTrue(reg.contains("주변 대형 건물 높이"))
        assertTrue(reg.contains("동 지명(place="))
        // 키 미포함(정적)
        assertFalse(svc.contains("ITS_API_KEY"))
    }
}
