package com.rokid.hud.phone

import com.rokid.hud.shared.guide.TollgateCuePolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.78 phone 회귀 테스트 —
 *  WALK-DEMO-SIMPLE-TURN-01(빠른 도보 모의주행) · ROUNDABOUT-DIAGRAM-01 ·
 *  DOUBLE-JCT-DIAGRAM-01 · TUNNEL-DR-01 · JUNCTION-COMPARE-01(안경) · TOLLGATE-LANE-01.
 */
class V078FixesTest {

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
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val demo by lazy { repoFile("$phoneSrc/NavigationDemoPlayer.kt").readText() }

    private val mPerDegLat = 111_320.0
    private val startLat = 37.4563
    private val startLng = 126.7052

    private fun offset(northM: Double, eastM: Double): Waypoint =
        Waypoint(startLat + northM / mPerDegLat, startLng + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(startLat))))

    private fun step(
        instruction: String, maneuver: String, distance: Double, lat: Double = 0.0, lng: Double = 0.0,
        transitType: String = "", transitLine: String = "", boardStop: String = "", alightStop: String = "", stopCount: Int = 0
    ) = NavigationStep(
        instruction, maneuver, distance, 0.0, lat, lng,
        transitType = transitType, transitLine = transitLine, boardStop = boardStop,
        alightStop = alightStop, stopCount = stopCount
    )

    // ── 1. WALK-DEMO-SIMPLE-TURN-01: 도보 모의주행 빠른 진행 ────────────────

    @Test
    fun `V078_1 도보 모의주행은 1_5~2_5초 이벤트로 빠르게 진행되고 현실 속도 대기가 없다`() {
        val p0 = offset(0.0, 0.0)
        val p1 = offset(120.0, 0.0)
        val p2 = offset(240.0, 0.0)
        val p3 = offset(240.0, 130.0)
        val p4 = offset(370.0, 130.0)
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2, p3, p4),
            steps = listOf(
                step("출발 — 가정공원", "depart", 120.0, p0.latitude, p0.longitude),
                step("직진 — 횡단보도 건너기", "straight", 120.0, p1.latitude, p1.longitude),
                step("스타벅스 앞에서 우회전", "right", 130.0, p2.latitude, p2.longitude),
                step("직진 — 골목", "straight", 130.0, p3.latitude, p3.longitude),
                step("목적지 도착", "arrive", 0.0, p4.latitude, p4.longitude)
            ),
            totalDistance = 370.0, totalDuration = 300.0, mode = TravelMode.WALKING.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.WALKING, startLat, startLng, "목적지")
        // 1× 현실 속도(4.5km/h) 모드가 아니다
        assertFalse("도보는 현실 속도 대기가 아니다", demo.isRealTime)
        // 도착 대기(4초)를 뺀 모든 구간이 이벤트당 1.5~2.5초
        val travel = demo.segments.filter { !it.arrived }
        assertTrue("구간 ${travel.size}", travel.isNotEmpty())
        for (seg in travel) {
            val dur = seg.endMs - seg.startMs
            assertTrue("${seg.key} 구간 ${dur}ms", dur in 1_500..2_500)
        }
        // 전체 길이가 현실 속도(370m ≈ 5분)보다 훨씬 짧다
        assertTrue("전체 ${demo.finishMs}ms", demo.finishMs < 30_000)
        assertEquals(GuidanceVoice.ARRIVAL_TEXT, demo.segments.last().voice)
    }

    @Test
    fun `V078_2 대중교통 모의주행은 도보 구간만 빠르고 승차 구간은 현실 속도를 유지한다`() {
        val p0 = offset(0.0, 0.0)
        val p1 = offset(0.0, 200.0)
        val p2 = offset(0.0, 2200.0)
        val p3 = offset(0.0, 2300.0)
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                step("시청앞 정류장까지 도보", "straight", 200.0, p0.latitude, p0.longitude),
                step("72번 버스 승차", "depart", 0.0, p1.latitude, p1.longitude,
                    transitType = "bus", transitLine = "72", boardStop = "시청앞", alightStop = "남동구청", stopCount = 5),
                step("72번 버스 이동", "straight", 2000.0, p1.latitude, p1.longitude,
                    transitType = "bus", transitLine = "72", boardStop = "시청앞", alightStop = "남동구청", stopCount = 5),
                step("남동구청 하차 후 도보", "straight", 100.0, p2.latitude, p2.longitude),
                step("목적지 도착", "arrive", 0.0, p3.latitude, p3.longitude)
            ),
            totalDistance = 2300.0, totalDuration = 900.0, mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, startLat, startLng, "남동구청")
        val walkSegs = demo.segments.filter { it.iconMode == "walking" && !it.arrived && it.transitStopInfo.isBlank() }
        val rideSegs = demo.segments.filter { it.transitType.isNotBlank() || it.transitStopInfo.contains("이동 중") }
        assertTrue("도보 구간 ${walkSegs.size}", walkSegs.isNotEmpty())
        assertTrue("승차 구간 ${rideSegs.size}", rideSegs.isNotEmpty())
        // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 승차 구간은 정류장 단위로 시원하게 진행(하위 구간 최대 4.5초 + 정차)
        assertTrue("승차 구간 길이 ${rideSegs.map { it.endMs - it.startMs }}", rideSegs.all { it.endMs - it.startMs <= 6_000 })
        assertTrue("승차 구간 합", rideSegs.sumOf { it.endMs - it.startMs } < 20_000)
        // 첫 도보 구간(200m)은 빠른 이벤트 진행(2.5초 이하)
        val firstWalk = demo.segments.first()
        assertTrue("첫 도보 ${firstWalk.endMs - firstWalk.startMs}ms", firstWalk.endMs - firstWalk.startMs in 1_500..2_500)
    }

    @Test
    fun `V078_3 재생기는 도보·대중교통 도보 구간에 demoLegDurationMs 를 쓴다`() {
        assertTrue(demo.contains("DemoTimingPolicy.demoLegDurationMs("))
        assertTrue(demo.contains("DemoTimingPolicy.usesRealTime(mode.key) || mode == TravelMode.WALKING"))
        // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 쪼개진 승차 하위 구간은 정차 1곳만 센다
        assertTrue(demo.contains("if (leg.riding && (leg.transitInfo.isNotBlank() || leg.voice != null)) 1"))
    }

    // ── 2. 회전교차로·2연속 분기·터널·요금소 폰 배선 ────────────────────────

    @Test
    fun `V078_4 회전교차로 출구 번호와 고속 2연속 분기를 폰이 파싱해 안경에 싣는다`() {
        // 회전교차로: RoundaboutPolicy.exitNumber 로 출구 번호를 파싱
        assertTrue(svc.contains("com.rokid.hud.shared.guide.RoundaboutPolicy.exitNumber(nav?.currentInstruction) ?: -1"))
        assertTrue(svc.contains("roundaboutExit = roundaboutExitNow"))
        assertTrue(svc.contains("roundaboutExit = roundaboutExitNow,"))
        // 2연속 분기: DoubleJctPolicy.build + encode, NavigationManager.nextTurnStep
        assertTrue(nav.contains("fun nextTurnStep(lat: Double, lng: Double): NavigationStep?"))
        assertTrue(svc.contains("com.rokid.hud.shared.guide.DoubleJctPolicy.build("))
        assertTrue(svc.contains("val nextStep = nav?.nextTurnStep(lat, lng)"))
        assertTrue(svc.contains("val nextStep = navigationManager?.nextTurnStep(outLat, outLng)"))
        assertTrue(svc.contains("secondManeuver = nextTurn?.maneuver"))
        assertTrue(svc.contains("secondInstruction = nextStep?.instruction.orEmpty()"))
        assertTrue(svc.contains("doubleJct = doubleJctEncoded"))
        // 두 빌더 모두 — currentStateMessage · GPS fix 인라인
        assertTrue(Regex("doubleJct = doubleJctEncoded").findAll(svc).count() >= 2)
    }

    @Test
    fun `V078_5 터널 데드레커닝은 두 빌더에서 남은 거리와 GPS 상태를 추정값으로 바꾼다`() {
        assertTrue(svc.contains("com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.isInTunnel("))
        assertTrue(svc.contains("com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.estimate("))
        assertTrue(Regex("val tunnelEst = if \\(inTunnelNow\\)").findAll(svc).count() >= 2)
        assertTrue(svc.contains("val distToNextForState = if (tunnelEst != null) tunnelEst.estimatedDistM else distToNext"))
        assertTrue(svc.contains("val gpsQualityForState = if (tunnelEstActive) \"poor\" else gpsQualityKey()"))
        assertTrue(svc.contains("distToNextStep = distToNextForState"))
        assertTrue(svc.contains("gpsQuality = gpsQualityForState"))
        assertTrue(svc.contains("gpsEstimate = tunnelEstActive"))
        assertTrue(svc.contains("tunnelDrAnchorDistM = distToNext"))
    }

    @Test
    fun `V078_6 요금소 음성과 폰 배너에 하이패스 차로 확인과 30km_h 를 붙인다`() {
        assertEquals("하이패스 차로 확인 · 30km/h", TollgateCuePolicy.cueLine())
        assertTrue(svc.contains("com.rokid.hud.shared.guide.TollgateCuePolicy.speechCue()"))
        assertTrue(svc.contains("com.rokid.hud.shared.guide.TollgateCuePolicy.bannerSuffix()"))
        val iSpeech = svc.indexOf("TollgateCuePolicy.speechCue()")
        assertTrue(iSpeech > 0)
        assertTrue(svc.substring(iSpeech - 400, iSpeech).contains("TollFarePolicy.speechWithSource("))
        val iBanner = svc.indexOf("TollgateCuePolicy.bannerSuffix()")
        assertTrue(iBanner > 0)
        assertTrue(svc.substring(iBanner - 300, iBanner).contains("TollFarePolicy.displayTextWithSource("))
    }
}
