package com.rokid.hud.phone

import com.rokid.hud.shared.guide.HudAdaptivePolicy
import com.rokid.hud.shared.guide.LaneVoiceGuidancePolicy
import com.rokid.hud.shared.guide.TransitMapIconPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.76 phone 회귀 테스트 —
 *  WALK-VOICE-01(횡단보도·방향 전환 음성) · DEMO-EVENT-01(전 모드 핵심 전환 이벤트) ·
 *  CENTER-CLEAR-TURN-01(회전 완료 뒤 지난 안내 제거) · TRANSIT-MAP-ICON-01/BOARD-ICON-01(폰 데이터).
 */
class V076FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val walkFilter by lazy { repoFile("$phoneSrc/WalkGuidanceFilter.kt").readText() }
    private val walkVoice by lazy { repoFile("$phoneSrc/WalkVoiceGuide.kt").readText() }
    private val demo by lazy { repoFile("$phoneSrc/NavigationDemoPlayer.kt").readText() }

    // ── 1. WALK-VOICE-01: 도보 횡단보도·방향 전환 음성 ─────────────────────

    @Test
    fun `V076_1 횡단보도 사전 예고 1회와 직전 1회가 삼켜지지 않고 나온다`() {
        assertEquals(
            "30미터 앞 횡단보도입니다. 좌우를 확인하고 건너세요",
            WalkVoiceRules.crosswalkFarText(30.0)
        )
        assertEquals("지금 횡단보도를 건너세요", WalkVoiceRules.crosswalkNowText())
        assertTrue(WalkVoiceRules.isCrosswalk("횡단보도 건너기 — 만수로"))
        assertFalse(WalkVoiceRules.isCrosswalk("직진 — 목적지까지"))
        val a = WalkVoiceAnnouncer()
        // 30m 밖에서는 횡단보도 안내를 기다린다
        assertNull(a.announce(0, "straight", 60.0, instruction = "횡단보도 건너기"))
        // 사전 예고 1회
        assertEquals(
            "30미터 앞 횡단보도입니다. 좌우를 확인하고 건너세요",
            a.announce(0, "straight", 30.0, instruction = "횡단보도 건너기")
        )
        assertNull(a.announce(0, "straight", 20.0, instruction = "횡단보도 건너기"))
        assertNull(a.announce(0, "straight", 9.0, instruction = "횡단보도 건너기"))
        // 직전 1회
        assertEquals("지금 횡단보도를 건너세요", a.announce(0, "straight", 7.0, instruction = "횡단보도 건너기"))
        assertNull(a.announce(0, "straight", 3.0, instruction = "횡단보도 건너기"))
        // 직전 안내는 임박 안내로 우선 처리(1.5초 간격에 드롭되지 않음)
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement(WalkVoiceRules.crosswalkNowText()))
    }

    @Test
    fun `V076_1b 횡단보도와 회전이 겹친 스텝은 건너서 회전하세요로 합쳐 말한다`() {
        val a = WalkVoiceAnnouncer()
        assertEquals(
            "25미터 앞 횡단보도입니다. 건너서 우회전하세요",
            a.announce(1, "right", 25.0, instruction = "횡단보도 건너 우회전")
        )
        assertNull(a.announce(1, "right", 15.0, instruction = "횡단보도 건너 우회전"))
        assertEquals(
            "지금 횡단보도를 건너서 우회전하세요",
            a.announce(1, "right", 5.0, instruction = "횡단보도 건너 우회전")
        )
        // 회전 단계도 소진 처리되어 같은 회전을 또 말하지 않는다
        assertNull(a.announce(1, "right", 16.0, instruction = "횡단보도 건너 우회전"))
        // 횡단보도 없는 회전은 기존처럼 사전(120m) + 직전(18m) 두 번
        val b = WalkVoiceAnnouncer()
        assertEquals("직진 120미터 후 우회전입니다", b.announce(0, "right", 119.0))
        assertNull(b.announce(0, "right", 40.0))
        assertEquals("지금 우회전하세요", b.announce(0, "right", 17.0))
        // 시작 안내도 횡단보도면 횡단보도 문장으로 시작한다
        assertTrue(WalkVoiceRules.legStartText("straight", 25.0, instruction = "횡단보도 건너기").contains("횡단보도"))
    }

    @Test
    fun `V076_1c 도보 음성 필터와 호출부가 횡단보도 안내문을 지우거나 거르지 않는다`() {
        // WalkGuidanceFilter 는 차량 전용 항목만 비우고 instruction/nextInstruction/maneuver 는 건드리지 않는다
        assertFalse(walkFilter.contains("instruction ="))
        assertFalse(walkFilter.contains("nextInstruction ="))
        assertFalse(walkFilter.contains("maneuver ="))
        // 횡단보도 감지·안내문·우선순위 배선
        assertTrue(walkVoice.contains("WalkEventPolicy.isCrosswalkStep(instruction, maneuver, landmark)"))
        assertTrue(walkVoice.contains("crosswalkFarText"))
        assertTrue(walkVoice.contains("crosswalkNowText"))
        assertTrue(nav.contains("instruction = next.instruction"))
        assertTrue(walkVoice.contains("fun legStartText(") && walkVoice.contains("instruction: String = \"\""))
    }

    // ── 2. DEMO-EVENT-01: 모의주행 전 모드 핵심 전환 이벤트 ──────────────────

    @Test
    fun `V076_2 도보·자전거·차량·대중교통 모의주행이 핵심 전환 이벤트를 안내한다`() {
        // 도보 — 횡단보도 사전·직전 + 방향 전환(사전·가까움·지금)
        val walk = NavigationDemoPlayer(TravelMode.WALKING)
        assertTrue(walk.segments.any { it.key == "walk_cross_far" })
        assertTrue(walk.segments.any { it.key == "walk_cross_now" })
        val walkVoices = walk.segments.mapNotNull { it.voice }
        assertTrue(walkVoices.any { it.contains("횡단보도입니다") })
        assertTrue(walkVoices.any { it == "지금 횡단보도를 건너세요" })
        assertTrue(walkVoices.any { it.contains("우회전") })
        assertTrue("도보 길이 ${walk.finishMs}", walk.finishMs in 20_000..30_000)

        // 자전거 — 18km/h · 횡단보도 · 회전 · 자전거도로 전환
        val bike = NavigationDemoPlayer(TravelMode.BICYCLE)
        assertEquals(GuidanceVoice.START_TEXT, bike.segments.first().voice)
        assertTrue(bike.segments.any { it.key == "bike_cross_far" })
        assertTrue(bike.segments.any { it.key == "bike_turn_now" })
        val bikeVoices = bike.segments.mapNotNull { it.voice }
        assertTrue(bikeVoices.any { it.contains("횡단보도입니다") })
        assertTrue(bikeVoices.any { it.contains("자전거도로로 전환합니다") })
        assertTrue("자전거 길이 ${bike.finishMs}", bike.finishMs in 20_000..30_000)
        assertTrue("자전거 속도", bike.frameAt(1_000).speedKmh in 10f..25f)

        // 차량 — 회전(사전·시점) + 차선 전환 이벤트
        val drive = NavigationDemoPlayer(TravelMode.DRIVING)
        val laneSeg = drive.segments.first { it.key == "lane_guide" }
        assertEquals(LaneVoiceGuidancePolicy.textForLaneTurns("right", "S,S,R"), laneSeg.voice)
        assertTrue(laneSeg.voice!!.contains("3차선"))
        val turnVoices = drive.segments.filter { it.key.startsWith("turn_") }.mapNotNull { it.voice }
        assertEquals(2, turnVoices.size)

        // 대중교통 — 승차·하차·환승·도보 전환
        val transit = NavigationDemoPlayer(TravelMode.TRANSIT)
        val tVoices = transit.segments.mapNotNull { it.voice }
        assertTrue(tVoices.any { it.contains("탑승하세요") })
        assertTrue(tVoices.any { it.contains("하차하세요") || it.contains("내리세요") })
        assertTrue(transit.segments.any { it.key == "transfer_walk" })
        assertTrue(transit.segments.any { it.key == "walk_after_ride" })
    }

    @Test
    fun `V076_2b 실제 경로 도보·자전거 모의주행도 횡단보도·자전거도로 전환을 안내한다`() {
        fun step(instr: String, man: String, dist: Double, lat: Double, lng: Double) =
            NavigationStep(instr, man, dist, 0.0, lat, lng)
        val p0 = Pair(37.5000, 126.7000)
        val p1 = Pair(37.5009, 126.7000)
        val p2 = Pair(37.5009, 126.7010)
        val walkRoute = RouteResult(
            waypoints = listOf(
                com.rokid.hud.shared.protocol.Waypoint(p0.first, p0.second),
                com.rokid.hud.shared.protocol.Waypoint(p1.first, p1.second),
                com.rokid.hud.shared.protocol.Waypoint(p2.first, p2.second)
            ),
            steps = listOf(
                step("출발", "depart", 100.0, p0.first, p0.second),
                step("횡단보도 건너기", "straight", 40.0, p1.first, p1.second),
                step("목적지 도착", "arrive", 0.0, p2.first, p2.second)
            ),
            totalDistance = 140.0, totalDuration = 100.0, mode = TravelMode.WALKING.key
        )
        val walkDemo = NavigationDemoPlayer.fromRoute(walkRoute, TravelMode.WALKING, p0.first, p0.second, "목적지")
        assertTrue(
            "횡단보도 음성 ${walkDemo.segments.mapNotNull { it.voice }}",
            walkDemo.segments.mapNotNull { it.voice }.any { it.contains("횡단보도") }
        )
        val bikeRoute = RouteResult(
            waypoints = walkRoute.waypoints,
            steps = listOf(
                step("출발", "depart", 100.0, p0.first, p0.second),
                step("자전거도로 진입", "straight", 40.0, p1.first, p1.second),
                step("목적지 도착", "arrive", 0.0, p2.first, p2.second)
            ),
            totalDistance = 140.0, totalDuration = 100.0, mode = TravelMode.BICYCLE.key
        )
        val bikeDemo = NavigationDemoPlayer.fromRoute(bikeRoute, TravelMode.BICYCLE, p0.first, p0.second, "목적지")
        assertTrue(
            "자전거도로 전환 음성 ${bikeDemo.segments.mapNotNull { it.voice }}",
            bikeDemo.segments.mapNotNull { it.voice }.any { it.contains("자전거도로로 전환") }
        )
    }

    @Test
    fun `V076_2c 모의주행 회전 완료 뒤 지난 회전 표시가 지워지고 승차 수단·정류장 아이콘이 전달된다`() {
        // 차량 — 우회전 구간이 끝나고 직진(터널 진입) 구간에 들어서면 turnCleared
        val drive = NavigationDemoPlayer(TravelMode.DRIVING)
        assertFalse(drive.frameAt(1_000).turnCleared)
        assertTrue(drive.frameAt(13_000).turnCleared)
        assertFalse("회전 구간 안에서는 아직 지우지 않는다", drive.frameAt(11_500).turnCleared)

        // 대중교통 — 버스 승차 중 bus, 지하철 승차 중 subway, 도보 구간은 빈 값
        val transit = NavigationDemoPlayer(TravelMode.TRANSIT)
        fun atKey(key: String) = transit.segments.first { it.key == key }.startMs + 100
        assertEquals("bus", transit.frameAt(atKey("bus_board")).transitVehicle)
        assertEquals("bus", transit.frameAt(atKey("bus_ride_before_1")).transitVehicle)
        assertEquals("subway", transit.frameAt(atKey("subway_board")).transitVehicle)
        assertEquals("subway", transit.frameAt(atKey("subway_ride_before_1")).transitVehicle)
        assertEquals("", transit.frameAt(atKey("walk_to_stop")).transitVehicle)
        assertEquals("", transit.frameAt(atKey("transfer_walk")).transitVehicle)

        // 정류장·역 좌표 — 대중교통 모드에서만, 실제 이름 포함
        val pois = transit.transitPoisAt(atKey("bus_stop_arrive"))
        assertTrue("정류장 아이콘 $pois", pois.any { it.name == "시청앞" && it.kind == TransitMapIconPolicy.KIND_BUS })
        val subPois = transit.transitPoisAt(atKey("subway_stop_arrive"))
        assertTrue("역 아이콘 $subPois", subPois.any { it.kind == TransitMapIconPolicy.KIND_SUBWAY })
        assertTrue(NavigationDemoPlayer(TravelMode.DRIVING).transitPoisAt(1_000).isEmpty())

        // 안경 State 에 세 필드가 모두 실린다(모의주행 빌더)
        assertTrue(svc.contains("turnCleared = frame.turnCleared"))
        assertTrue(svc.contains("transitVehicle = frame.transitVehicle"))
        assertTrue(svc.contains("player?.transitPoisAt(frame.elapsedMs).orEmpty()"))
    }

    // ── 3. CENTER-CLEAR-TURN-01: 회전 완료 판정·폰 State 배선 ────────────────

    @Test
    fun `V076_3 회전 지점을 지나면 tracker 가 통과를 기록하고 폰이 turnCleared 를 싣는다`() {
        val tracker = GuidanceTurnTracker()
        // step1 회전점 거리: 20 → 5 → 30 (min 5 + 20 여유 초과 = 통과)
        assertEquals(1, tracker.select(1, 4, { true }, { i -> if (i == 1) 20.0 else 100.0 }))
        assertEquals(1, tracker.select(1, 4, { true }, { i -> if (i == 1) 5.0 else 100.0 }))
        val next = tracker.select(1, 4, { true }, { i -> if (i == 1) 30.0 else 100.0 })
        assertEquals(2, next)
        assertEquals(1, tracker.lastPassedIndex())
        assertEquals("passed == currentStepIndex(1)", 1, tracker.lastPassedIndex())
        // 다음 스텝으로 전진하면 통과 표시가 해제된다(currentStepIndex 2 ≠ passed 1)
        assertEquals(2, tracker.select(2, 4, { true }, { i -> if (i == 2) 100.0 else if (i == 1) 60.0 else 100.0 }))
        assertEquals(1, tracker.lastPassedIndex())
        tracker.reset()
        assertEquals(-1, tracker.lastPassedIndex())

        // 폰 배선: 두 State 빌더 + 모의주행 빌더, 다음 회전 방향으로 대체
        assertTrue(svc.contains("val turnPassedNow = driving && nav?.isCurrentTurnPassed() == true"))
        assertTrue(svc.contains("val turnPassedNow = driving && navigationManager?.isCurrentTurnPassed() == true"))
        assertTrue(svc.contains("CenterTurnClearPolicy.effectiveNextManeuver("))
        assertEquals(2, Regex("turnCleared = if \\(driving\\) turnClearedNow else false").findAll(svc).count())
        assertTrue(nav.contains("fun isCurrentTurnPassed(): Boolean"))
        assertTrue(nav.contains("return turnTracker.lastPassedIndex() == currentStepIndex"))
    }

    @Test
    fun `V076_3b 대중교통 State 필드 배선과 정류장·수단 접근자가 있다`() {
        assertTrue(nav.contains("val currentTransitVehicle: String"))
        assertTrue(nav.contains("fun transitMapPois(lat: Double, lng: Double)"))
        assertTrue(nav.contains("TransitVehiclePolicy.vehicleFor("))
        assertTrue(nav.contains("TransitMapIconPolicy.visible(out.values.toList(), lat, lng)"))
        assertTrue(svc.contains("transitPois = transitPoisEncoded(lat, lng)"))
        assertTrue(svc.contains("transitPois = transitPoisNow"))
        assertTrue(svc.contains("transitVehicle = nav?.currentTransitVehicle.orEmpty()"))
        assertTrue(svc.contains("transitVehicle = transitVehicleNow"))
        assertTrue(svc.contains("private fun transitPoisEncoded(lat: Double, lng: Double): String"))
        assertTrue(svc.contains("fun transitMapPoisNow()"))
        assertTrue(svc.contains("fun transitVehicleNow()"))
        // 도보 전환(랜드마크 반경) — 도보 안내 중에는 좁은 반경 250m
        assertTrue(svc.contains("val radiusM = if (walkingNow) 250 else MajorLandmarkClient.QUERY_RADIUS_M"))
    }

    @Test
    fun `V076_4 데모 차선 안내는 공개 차선 코드가 있을 때만 만든다`() {
        assertEquals("1·2차선 직진, 3차선 우회전입니다.", LaneVoiceGuidancePolicy.textForLaneTurns("right", "S,S,R"))
        assertNull(LaneVoiceGuidancePolicy.textForLaneTurns("right", ""))
        assertNull(LaneVoiceGuidancePolicy.textForLaneTurns("right", "-,-,-"))
        assertNotNull(LaneVoiceGuidancePolicy.textForLaneTurns("left", "L,L,S"))
        assertTrue(demo.contains("LaneVoiceGuidancePolicy.textForLaneTurns(\"right\", lanes)"))
    }
}
