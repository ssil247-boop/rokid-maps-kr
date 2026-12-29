package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.82 phone 회귀 테스트 —
 *  #1 모의주행 카메라 승계 · #3 모의주행 State 필드 전수 · #5 지하철만 ODsay searchPathType ·
 *  #6 방향 가드 · #8 cameraPlausible · #11 신호 카운트다운 · #17 SCO 소유권 ·
 *  #18 START_STICKY 동기화 · #19 휴게소 방향 · #20 피드백 업로드 재시도 · #23 차임 타이머 취소.
 */
class V082FixesTest {

    private fun repoFile(path: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("repo file not found: $path")
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val feedback by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText() }
    private val worker by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/FeedbackUploadWorker.kt").readText() }
    private val odsay by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/OdsayTransitClient.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val signal by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/TrafficSignalClient.kt").readText() }
    private val reporter by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText() }
    private val router by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText() }
    private val chime by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/SpeedAlertChime.kt").readText() }
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }

    @Test
    fun `V082_1 모의주행 카메라 승계·방향 필터·State 필드 전수`() {
        // #1: roadAlertStore 카메라를 하단 카메라 칩으로 승계
        assertTrue(svc.contains("val alertCamera = if (demoDriving) roadAlertStore.nearestCameraAhead("))
        assertTrue(svc.contains("val demoAlertIsCamera = demoAlert?.first?.kind in RoadAlertStore.CAMERA_KINDS"))
        assertTrue(svc.contains("cameraDistM = demoCamDist"))
        assertTrue(svc.contains("cameraKind = demoCamKind"))
        assertTrue(svc.contains("cameraIsMobile = demoCamMobile"))
        assertTrue(svc.contains("roadAlertKind = if (demoDriving && !demoAlertIsCamera)"))
        // #6: 방향 필터를 두 빌더 모두에 전달
        assertTrue(svc.contains("roadAlertStore.ahead(lat, lng, headingDeg = bearing)"))
        assertTrue(svc.contains("roadAlertStore.ahead(outLat, outLng, headingDeg = displayBearing)"))
        assertTrue(svc.contains("roadAlertStore.ahead(pos.latitude, pos.longitude, headingDeg = demoHeading)"))
        // #3: 모의주행 빌더에 실제 길안내와 같은 필드가 전부 실린다
        for (f in listOf(
            "sectionRemainingM = -1", "sectionAvgKmh = -1f", "roadClass = demoRoadClass", "underpass = if (demoDriving) demoUnderpass",
            "underpassName = if (demoDriving) demoUnderpassName", "highwayEntry = if (demoDriving) frame.highwayEntry",
            "structureKind = demoStructureKind", "structureName = demoStructureName",
            "nextTurnManeuver = nextTurnManeuver", "nextTurnDistM = nextTurnDistM", "nextTurnCaution = confusingDemo != null ||",
            // v0.83 (DEMO-SIGNBOARD-HWY-ADMIN-01): 행정동 locationLabel·이정표·signBoard 를 계산해서 싣는다
            "locationLabel = if (demoDriving) computeLocationLabel(pos.latitude, pos.longitude, demoRoadClass, frame.roadName,", "tollName = demoTollName", "tollFareWon = demoTollFare", "tollDistM = demoTollDist",
            "roadSignKind = \"\"", "roadSignText = \"\"", "roadSignDistM = -1", "indoorParking = false",
            "junctionZoom = junctionZoomNow", "phoneBatteryPct = phoneBatteryPct()", "signalEstimated = false",
            "signalSource = if (demoSignalOn", "transitBoardText = frame.transitBoardText", "highwayGuide = if (demoDriving) frame.highwayGuide",
            "highwayGuideKind = if (demoDriving) frame.highwayGuideKind", "highwayGuideSide = if (demoDriving) frame.highwayGuideSide",
            "mobileCameraNotice = false", "tollFareSource = demoTollSource", "highwayAheads = if (demoDriving) demoHighwayAheads(player, frame) else \"\"", "signBoard = if (demoDriving) demoSignBoard(frame, nextTurnManeuver, nextTurnDistM) else \"\"",
            "eyeMode = eyeModeNow()", "eyeBadge = eyeBadgeNow()", "turnAheadManeuver = if (demoDriving) frame.turnAheadManeuver else \"\"",
            "turnAheadDistM = if (demoDriving) frame.turnAheadDistM else -1",
            "turnAheadInstruction = if (demoDriving) frame.turnAheadInstruction else \"\"", "doubleJct = doubleJctEncoded"
        )) {
            assertTrue("모의주행 필드 누락: $f", svc.contains(f))
        }
        // 하드코딩 빈 cameraKind·doubleJct 제거 (v0.83: viaPoints 는 DEMO-VIAPOINTS-CLEAN-01 로 빈 문자열 통일)
        assertFalse(svc.contains("cameraKind = \"\",\n            mapOnRight"))
        // #2: 모의주행 ETA 는 경로 예상 시간 × 남은 비율
        assertTrue(demo.contains("val totalSec = try { routeResult().totalDuration }"))
        assertTrue(demo.contains("return kotlin.math.ceil(remainSec / 60.0).toInt().coerceAtLeast(1)"))
        // 모의주행 세그먼트에 실제 안내 필드(구조물·고속 진입·차선·고속도로 안내)를 싣는다
        // v0.83 (DEMO-LANE-SOURCE-PARITY-01): 차선은 demoLaneTurns(스텝 lanes → OSM 캐시)로 싣는다
        // v0.84 #25: 차선 절단 offset 포함(demoLaneWindow)
        assertTrue(demo.contains("laneTurns = LaneGuidePolicy.encode(laneWin.cells),"))
        assertTrue(demo.contains("highwayEntry = if (mode == TravelMode.DRIVING)"))
        assertTrue(demo.contains("fun nextTurnPreview(elapsedMs: Int): Pair<String, Int>"))
    }

    @Test
    fun `V082_2 방향 가드와 신호 카운트다운 배선`() {
        // #6: 방위 미상(NaN) 폴백 + 후보별 가드
        assertTrue(nav.contains("val fixBearing = lastFix?.bearingDeg?.takeIf { it.isFinite() && it >= 0f }?.toDouble() ?: Double.NaN"))
        assertTrue(nav.contains("UnderpassDirectionGuardPolicy.chooseGuideable(candidates, lat, lng, bearing)"))
        assertTrue(nav.contains("rampAheadM = rampAheadM, rampOnewayOpposite = rampOnewayOpposite, suppressed = justLeftHighway"))
        // #11: 로컬 카운트다운 + 교차로 앞/뒤 판정
        assertTrue(signal.contains("SignalDirectionCountdownPolicy.isReadingExpired(reading.remainSec, elapsed)"))
        assertTrue(signal.contains("SignalDirectionCountdownPolicy.countdownRemainSec(reading.remainSec, elapsed)"))
        assertTrue(signal.contains("fun clearOnLeave()"))
        assertTrue(svc.contains("SignalDirectionCountdownPolicy.isIntersectionAhead("))
        assertTrue(svc.contains("TrafficSignalClient.clearOnLeave()"))
        // #4: 헷갈리는 분기 주의 표시
        assertTrue(svc.contains("nextTurnCaution = nextTurn?.caution == true || confusingForkNow != null"))
        assertTrue(svc.contains("nextTurnCaution = nextTurn?.caution == true || conflictingForkNow != null"))
    }

    @Test
    fun `V082_3 지하철만 필터는 ODsay searchPathType 1 로 서버 검색한다`() {
        assertTrue(odsay.contains("fun pathTypeForFilter(filter: TransitFilter): Int"))
        assertTrue(odsay.contains("TransitFilter.SUBWAY_ONLY -> 1"))
        assertTrue(odsay.contains("TransitFilter.BUS_ONLY -> 2"))
        val base = OdsayTransitClient.buildRequestUrl(37.5, 126.6, 37.6, 126.7, "K")
        assertEquals(base + "&searchPathType=1", OdsayTransitClient.buildRequestUrl(37.5, 126.6, 37.6, 126.7, "K", 1))
        assertFalse(base.contains("searchPathType"))
        assertTrue(odsay.contains("val url = if (searchPathType in 1..2) {"))
        assertTrue(main.contains("private fun reloadTransitOptionsForFilter(pathType: Int)"))
        assertTrue(main.contains("val pathType = OdsayTransitClient.pathTypeForFilter(f)"))
        assertTrue(main.contains("OdsayTransitClient.pathTypeForFilter(transitFilter)"))
    }

    @Test
    fun `V082_4 SCO 소유권·START_STICKY 동기화·휴게소 방향·업로드 재시도 상한·차임 타이머 취소`() {
        // #17
        assertTrue(reporter.contains("fun yieldAudio() { if (ownSco) stopSco() }"))
        assertTrue(reporter.contains("fun ownsAudio(): Boolean = ownSco"))
        assertTrue(reporter.contains("private fun stopSco() {\n        // v0.82 (#17): 소유자(ownSco) 확인 — 남의 SCO·통화모드는 절대 건드리지 않는다.\n        if (!ownSco) return"))
        assertTrue(svc.contains("if (voiceFieldReporter?.ownsAudio() == true) {"))
        assertTrue(router.contains("if (externalVoipMode) {"))
        // #18
        assertTrue(svc.contains("private fun syncStickyState()"))
        assertTrue(svc.contains("return if (navigationManager?.isNavigating == true || isDemoRunning()) android.app.Service.START_STICKY else START_NOT_STICKY"))
        assertTrue(Regex("syncStickyState\\(\\)").findAll(svc).count() >= 5)
        // #19
        assertTrue(svc.contains("directionLabel = com.rokid.hud.shared.guide.RestAreaPolicy.travelDirectionLabel(lat, lng, headingDeg, roadName, areas)"))
        // #20
        assertTrue(worker.contains("if (runAttemptCount >= MAX_ATTEMPTS)"))
        assertTrue(worker.contains("result.permanent -> Result.failure()"))
        assertTrue(worker.contains("runAttemptCount + 1 >= MAX_ATTEMPTS"))
        assertTrue(feedback.contains("private enum class PutResult"))
        assertTrue(feedback.contains("private fun putContentsIdempotent("))
        assertTrue(feedback.contains("PutResult.ALREADY"))
        assertTrue(feedback.contains("RepoCheck.AUTH_FAIL"))
        assertTrue(feedback.contains("if (first == 422 || first == 409) {"))
        // 오디오 먼저 → JSON (JSON 만 올라간 뒤 422 고착 방지)
        val batch = feedback.substringAfter("fun uploadPendingBatch(repo: String, token: String)")
        assertTrue(batch.indexOf("FeedbackBatchPolicy.audioNameFor") < batch.indexOf("json.toByteArray(Charsets.UTF_8)"))
        // #23
        assertTrue(chime.contains("private val finishRunnable = Runnable {"))
        assertTrue(chime.contains("handler.removeCallbacks(finishRunnable)"))
        assertTrue(chime.contains("handler.postDelayed(finishRunnable, 2_600L)"))
    }
}
