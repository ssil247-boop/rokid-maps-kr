package com.rokid.hud.phone

import com.rokid.hud.shared.guide.CameraKindPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.80 phone 회귀 테스트 —
 *  TRANSIT-DEMO-RIDE-FLOW-01(대중교통 승차 모의주행) · TRIPLE-MAP-POS-TOGGLE-01(설정·State 배선) ·
 *  VOICE-GUIDANCE-SILENT-FIX-01(음성 무음 자가진단·복구) · ARRIVAL-NO-REROUTE-EXIT-01(도착 뒤 재탐색 차단) ·
 *  SIGNAL-SPEED-CAM-ICON-01 · VOICE-SIGNAL-CAM-CRUD-01 · REMAINING-KM-DISPLAY-01 · GPS-MAP-PRECISION-01.
 */
class V080FixesTest {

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
    private val parser by lazy { repoFile("$phoneSrc/VoiceFieldReportParser.kt").readText() }
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val btAudio by lazy { repoFile("$phoneSrc/BluetoothAudioRouter.kt").readText() }
    private val layout by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }

    private val mPerDegLat = 111_320.0
    private val startLat = 37.4563
    private val startLng = 126.7052

    private fun offset(northM: Double, eastM: Double): Waypoint =
        Waypoint(startLat + northM / mPerDegLat, startLng + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(startLat))))

    private fun step(
        instruction: String, maneuver: String, distance: Double, lat: Double = 0.0, lng: Double = 0.0,
        transitType: String = "", transitLine: String = "", boardStop: String = "", alightStop: String = "",
        stopCount: Int = 0, transitStops: List<TransitStop> = emptyList()
    ) = NavigationStep(
        instruction, maneuver, distance, 0.0, lat, lng,
        transitType = transitType, transitLine = transitLine, boardStop = boardStop,
        alightStop = alightStop, stopCount = stopCount, transitStops = transitStops
    )

    // ── 1. TRANSIT-DEMO-RIDE-FLOW-01 ─────────────────────────────────────────

    @Test
    fun `V080_1 버스 승차 모의주행은 정류장 단위로 짧게 진행하고 하차 후 도보로 도착한다`() {
        val p0 = offset(0.0, 0.0)
        val p1 = offset(0.0, 200.0)
        val p2 = offset(0.0, 2400.0)   // 5정류장 버스 2.2km
        val p3 = offset(0.0, 2600.0)
        val stops = listOf(
            TransitStop("시청앞", p1.latitude, p1.longitude, 0),
            TransitStop("남동구청", p1.latitude, p1.longitude + 0.004, 1),
            TransitStop("만수동", p1.latitude, p1.longitude + 0.008, 2),
            TransitStop("구월사거리", p2.latitude, p2.longitude, 3)
        )
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                step("시청앞 정류장까지 도보", "straight", 200.0, p0.latitude, p0.longitude, transitType = "WALK"),
                step("버스 72 승차 — 시청앞 → 구월사거리", "straight", 2200.0, p1.latitude, p1.longitude,
                    transitType = "BUS", transitLine = "72", boardStop = "시청앞", alightStop = "구월사거리",
                    stopCount = 3, transitStops = stops),
                step("구월사거리 하차 후 도보", "straight", 200.0, p2.latitude, p2.longitude, transitType = "WALK"),
                step("목적지 도착", "arrive", 0.0, p3.latitude, p3.longitude)
            ),
            totalDistance = 2600.0, totalDuration = 900.0, mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, startLat, startLng, "남동구청")
        val ride = demo.segments.filter { !it.arrived && (it.transitType.isNotBlank() || it.transitStopInfo.contains("이동 중")) }
        assertTrue("승차 구간 ${ride.size}", ride.size >= 2)
        // 하위 구간마다 4.5초 상한 + 정차 0.9초 — 예전처럼 수십 분 걸리지 않는다
        for (seg in ride) {
            val dur = seg.endMs - seg.startMs
            assertTrue("승차 구간 ${seg.key} ${dur}ms", dur in 1_000..5_500)
        }
        val rideTotal = ride.sumOf { it.endMs - it.startMs }
        assertTrue("승차 전체 ${rideTotal}ms", rideTotal < 40_000)
        // 정류장 단위 안내가 들어 있다
        assertTrue(ride.any { it.transitStopInfo.contains("정류장") || it.instruction.contains("구월사거리") || it.instruction.contains("남동구청") })
        // 하차 뒤 도보 구간이 있고 마지막은 도착
        val lastWalk = demo.segments.lastOrNull { !it.arrived && it.iconMode == "walking" && it.transitType.isBlank() }
        assertTrue("하차 후 도보 구간이 있어야 한다", lastWalk != null)
        assertTrue(demo.segments.last().arrived)
        assertTrue("도착이 승차보다 뒤", demo.segments.last().startMs > ride.last().endMs)
    }

    @Test
    fun `V080_1b 하차 후 도보 구간이 빠진 대중교통 경로에도 도보 구간을 만들어 준다`() {
        val p0 = offset(0.0, 0.0)
        val p1 = offset(0.0, 1200.0)
        val stops = listOf(
            TransitStop("A역", p0.latitude, p0.longitude, 0),
            TransitStop("B역", p1.latitude, p1.longitude, 1)
        )
        val route = RouteResult(
            waypoints = listOf(p0, p1),
            steps = listOf(
                step("지하철 승차 — A역 → B역", "straight", 1200.0, p0.latitude, p0.longitude,
                    transitType = "SUBWAY", transitLine = "1호선", boardStop = "A역", alightStop = "B역",
                    stopCount = 1, transitStops = stops),
                step("목적지 도착", "arrive", 0.0, p1.latitude, p1.longitude)
            ),
            totalDistance = 1200.0, totalDuration = 300.0, mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, startLat, startLng, "B역")
        val walkingAfterRide = demo.segments.lastOrNull { !it.arrived && it.iconMode == "walking" }
        assertTrue("하차 후 도보 구간", walkingAfterRide != null)
        assertTrue(walkingAfterRide!!.startMs > 0)
        assertTrue(demo.segments.last().arrived)
    }

    // ── 2. TRIPLE-MAP-POS-TOGGLE-01 ──────────────────────────────────────────

    @Test
    fun `V080_2 3분할 지도 위치 토글 설정과 State 배선이 있다`() {
        // 상태 기본값 가운데 지도 · 설정 저장소
        val setting = TripleMapPosSetting
        assertEquals(false, setting.DEFAULT_ON_RIGHT)
        assertTrue(repoFile("$phoneSrc/TripleMapPosSetting.kt").readText().contains("KEY_MAP_ON_RIGHT"))
        // 레이아웃 스위치 + MainActivity 배선
        assertTrue(layout.contains("android:id=\"@+id/switchTripleMapRight\""))
        assertTrue(main.contains("switchTripleMapRight = findViewById(R.id.switchTripleMapRight)"))
        assertTrue(main.contains("TripleMapPosSetting.save(this, checked)"))
        assertTrue(main.contains("service?.pushStateNow()"))
        // State 빌더 세 곳 모두 mapOnRight 를 싣는다
        assertTrue(svc.contains("private fun mapOnRightNow()"))
        assertTrue(svc.contains("TripleMapPosSetting.loadCached(applicationContext)"))
        assertTrue(Regex("mapOnRight = mapOnRightNow\\(\\)").findAll(svc).count() >= 3)
        // 설정을 바꾸면 안경에 즉시 밀어 보낸다
        assertTrue(svc.contains("fun pushStateNow() = broadcastStateNow()"))
    }

    // ── 3. VOICE-GUIDANCE-SILENT-FIX-01 ──────────────────────────────────────

    @Test
    fun `V080_3 음성 무음 자가진단 - VoIP 래치 해제_볼륨 0 복구_TTS 재초기화_세션 시작 점검`() {
        // 발화 전 공통 관문
        assertTrue(btAudio.contains("private fun prepareSpeech(where: String): Boolean"))
        assertTrue(btAudio.contains("clearStaleVoipLatch()"))
        assertTrue(btAudio.contains("ensureTtsAlive()"))
        assertTrue(btAudio.contains("ensureAudibleVolume()"))
        // 모든 speak 경로가 관문을 거친다
        // v0.85: 초기화 중 발화 대기열 — prepareSpeech 실패 시 deferIfInitializing 로 쌓는 블록 형태(또는 기존 즉시 return)
        val gateCount = Regex("if \\(!prepareSpeech\\(\"speak\"\\)\\)").findAll(btAudio).count()
        assertTrue("발화 관문을 거치는 speak 경로 $gateCount", gateCount >= 6)
        assertTrue(btAudio.contains("deferIfInitializing("))
        // 볼륨 0 복구와 원복
        assertTrue(btAudio.contains("VoiceGuidanceHealthPolicy.needsVolumeFix(cur, max)"))
        assertTrue(btAudio.contains("fun restoreGuidanceVolume()"))
        // TTS 오류 누적 → 엔진 재초기화
        assertTrue(btAudio.contains("ttsErrorStreak++"))
        assertTrue(btAudio.contains("VoiceGuidanceHealthPolicy.needsReinit(ttsErrorStreak, Long.MAX_VALUE)"))
        // 발화 멈춤(25초) 감지
        assertTrue(btAudio.contains("VoiceGuidanceHealthPolicy.speakingStuck(speaking, speakingSinceMs, nowEl)"))
        // 새 안내 세션 시작 때 자가 회복
        assertTrue(btAudio.contains("fun onNavigationSessionStart()"))
        assertTrue(main.contains("btAudioRouter.onNavigationSessionStart()"))
        // 진단 한 줄이 스냅샷·로그에 남는다
        assertTrue(btAudio.contains("fun voiceHealthLine(): String"))
        assertTrue(svc.contains("sb.append(\"\\n[voice] \").append(BluetoothAudioRouter.lastHealthLine)"))
        assertTrue(main.contains("Log.i(TAG, \"voice step -> \${btAudioRouter.voiceHealthLine()}\")"))
    }

    // ── 4. ARRIVAL-NO-REROUTE-EXIT-01 ────────────────────────────────────────

    @Test
    fun `V080_4 도착 확정 뒤에는 재탐색_경로 계산_경로 결과를 막고 즉시 종료를 확실히 실행한다`() {
        // NavigationManager: 도착 잠금
        assertTrue(nav.contains("@Volatile var arrivalLocked: Boolean = false"))
        assertTrue(nav.contains("fun lockArrivalForExit()"))
        assertTrue(nav.contains("ArrivalNoReroutePolicy.allowReroute(arrivalLocked, isNavigating)"))
        assertTrue(nav.contains("ArrivalNoReroutePolicy.allowRouteResult(arrivalLocked, isNavigating)"))
        assertTrue(nav.contains("if (arrivalLocked) return\n        if (!isNavigating || steps.isEmpty()) return"))
        // 도착 확정 즉시 잠금
        assertTrue(nav.contains("arrivalLocked = true\n            isNavigating = false"))
        // 새 안내·종료 시 해제
        assertTrue(Regex("arrivalLocked = false").findAll(nav).count() >= 3)

        // HudStreamingService: 도착 화면 표출 → 잠금·타이머 취소·즉시 종료 1회
        assertTrue(svc.contains("@Volatile private var arrivalExitInProgress = false"))
        assertTrue(svc.contains("ArrivalNoReroutePolicy.shouldRunImmediateExit(arrivalExitDoneSession, session)"))
        assertTrue(svc.contains("try { navigationManager?.lockArrivalForExit() } catch (_: Exception) {}"))
        assertTrue(svc.contains("ArrivalNoReroutePolicy.shouldSkipLocationTick(arrivalExitInProgress)"))
        assertTrue(svc.contains("ArrivalNoReroutePolicy.shouldIgnoreCallback("))
        assertTrue(svc.contains("if (plan != null || arrivalShownSession == navSession) executeArrivalImmediateExit(navSession)"))
        // 즉시 종료는 업로드 예약을 먼저 걸고 안경·폰 종료
        assertTrue(svc.contains("scheduleFeedbackUploadOnExit()"))
        assertTrue(svc.contains("autoExitNowFlag = true"))
    }

    // ── 5. SIGNAL-SPEED-CAM-ICON-01 · VOICE-SIGNAL-CAM-CRUD-01 ───────────────

    @Test
    fun `V080_5 음성제보 - 신호과속카메라와 신호위반카메라를 구분 등록_삭제한다`() {
        val both = VoiceFieldReportParser.parse("신호과속카메라") as FieldReportCommand.ReportSignalCamera
        assertEquals(CameraKindPolicy.SIGNAL_SPEED, both.kind)
        assertTrue(both.add)
        val bothSpaced = VoiceFieldReportParser.parse("신호 과속 카메라 등록해") as FieldReportCommand.ReportSignalCamera
        assertEquals(CameraKindPolicy.SIGNAL_SPEED, bothSpaced.kind)
        assertTrue(bothSpaced.add)
        val bothDel = VoiceFieldReportParser.parse("신호과속카메라 삭제") as FieldReportCommand.ReportSignalCamera
        assertEquals(CameraKindPolicy.SIGNAL_SPEED, bothDel.kind)
        assertFalse(bothDel.add)

        for (phrase in listOf("신호위반카메라", "신호", "신호카메라", "신호 위반 카메라", "여기 신호 있어", "신호 지워")) {
            val c = VoiceFieldReportParser.parse(phrase) as FieldReportCommand.ReportSignalCamera
            assertEquals("'$phrase'", CameraKindPolicy.SIGNAL_ONLY, c.kind)
        }
        assertFalse((VoiceFieldReportParser.parse("신호위반카메라 지워") as FieldReportCommand.ReportSignalCamera).add)
        assertFalse((VoiceFieldReportParser.parse("신호 카메라 없어졌어") as FieldReportCommand.ReportSignalCamera).add)

        // 기존 과속·이동식 카메라 명령은 그대로
        assertTrue(VoiceFieldReportParser.parse("과속 카메라 등록") is FieldReportCommand.ReportFixedCamera)
        assertTrue(VoiceFieldReportParser.parse("이동식 카메라 있어") is FieldReportCommand.ReportMobileCamera)
        // 신호등 일반 언급은 카메라로 보지 않는다
        assertFalse(VoiceFieldReportParser.parse("신호등") is FieldReportCommand.ReportSignalCamera)

        // RoadAlertStore 신호 카메라 종류
        val store = RoadAlertStore(MemoryRoadAlertStorage())
        assertEquals("signal_camera", RoadAlertStore.normalizeKind("signal_camera"))
        assertEquals("signal_speed_camera", RoadAlertStore.normalizeKind("signal_speed_camera"))
        assertEquals("신호위반 단속카메라", RoadAlertStore.kindLabel("signal_camera"))
        assertEquals("신호·과속 동시단속카메라", RoadAlertStore.kindLabel("signal_speed_camera"))
        val saved = store.add("signal_camera", 37.5, 126.7, text = "신호위반 단속카메라")
        assertTrue(saved != null)
        assertEquals(1, store.removeNear("signal_camera", 37.5, 126.7))

        // 서비스 배선: 등록·삭제·피드백·카메라 종류
        assertTrue(svc.contains("is FieldReportCommand.ReportSignalCamera ->"))
        assertTrue(svc.contains("private fun deleteSignalCameraAt(lat: Double, lng: Double, kind: String): Pair<Int, Int>"))
        assertTrue(svc.contains("\"signal_speed_camera\" -> SpeedCamera.TYPE_SPEED or SpeedCamera.TYPE_SIGNAL"))
        assertTrue(svc.contains("\"signal_camera\" -> SpeedCamera.TYPE_SIGNAL"))
        assertTrue(svc.contains("CameraKindPolicy.of(best.typeMask, best.sectionPos, best.isMobile)"))
        assertTrue(Regex("cameraKind = if \\(driving\\) cameraKindAhead else \"\"").findAll(svc).count() >= 2)
        assertTrue(svc.contains("\"signal_speed\" -> \"신호·과속 동시단속\""))
        assertTrue(svc.contains("\"signal_only\" -> \"신호위반\""))
    }

    // ── 6. REMAINING-KM-DISPLAY-01 · GPS-MAP-PRECISION-01 ────────────────────

    @Test
    fun `V080_6 남은 킬로수 질의는 제한속도 질의로 오분류되지 않는다`() {
        for (phrase in listOf("남은 킬로수 표시할 것", "남은 킬로수", "남은 거리", "남은거리 얼마야", "목적지까지 남은 거리 알려줘", "얼마나 남았어 거리")) {
            assertTrue("'$phrase'", VoiceFieldReportParser.parse(phrase) is FieldReportCommand.QueryRemainingDistance)
        }
        // 제한속도 질의는 그대로
        assertTrue(VoiceFieldReportParser.parse("제한속도 얼마야") is FieldReportCommand.QuerySpeedLimit)
        assertTrue(VoiceFieldReportParser.parse("여기 몇키로야") is FieldReportCommand.QuerySpeedLimit)
        // 서비스 처리: 남은 거리 음성 안내 + 모의주행 남은 거리
        assertTrue(svc.contains("is FieldReportCommand.QueryRemainingDistance ->"))
        assertTrue(svc.contains("목적지까지 남은 거리는 \$spoken 입니다."))
        assertTrue(svc.contains("remainingDestDistM = demoRemainingDestDistM(frame)"))
        // GPS 정밀: 주행 500ms 요청 · 교차로 직전 보정
        assertTrue(svc.contains("GpsPrecisionPolicy.updateIntervalMs(walking)"))
        assertTrue(svc.contains("GpsPrecisionPolicy.updateIntervalMs(isWalkingGuidance)"))
        // 데이터 출처 로그
        assertTrue(svc.contains("PublicMapDataRegistry.provenanceLine()"))
    }
}
