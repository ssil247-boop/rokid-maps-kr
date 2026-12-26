package com.rokid.hud.phone

import com.rokid.hud.shared.guide.DemoKeyPointPolicy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * v0.77 phone 회귀 테스트 —
 *  VOICE-CAMERA-CRUD-01 · FEEDBACK-LOCAL-SYNC-01 · SPEED-ALERT-CAM-ONLY-01 ·
 *  CLEAR-DEPART-TEXT-01 · WALK-TRANSIT-DEMO-ICON-01 · TURN-SPEED-LOOKAHEAD-01 ·
 *  BATTERY-VISIBILITY-01 · ARRIVAL-EXIT-01.
 */
class V077FixesTest {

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
    private val parser by lazy { repoFile("$phoneSrc/VoiceFieldReportParser.kt").readText() }
    private val demo by lazy { repoFile("$phoneSrc/NavigationDemoPlayer.kt").readText() }
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val worker by lazy { repoFile("$phoneSrc/FeedbackUploadWorker.kt").readText() }
    private val app by lazy { repoFile("$phoneSrc/HudApplication.kt").readText() }

    private fun tempDir(): File = Files.createTempDirectory("v077").toFile().apply { deleteOnExit() }

    // ── 1. VOICE-CAMERA-CRUD-01: 음성 카메라 등록·삭제 4명령 ────────────────

    @Test
    fun `V077_1 과속-이동식 카메라 등록과 삭제를 네 명령으로 구분한다`() {
        // ① 과속 카메라 등록
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("과속 카메라 등록"))
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("과속카메라 추가"))
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("고정 단속 카메라 있어"))
        // ② 과속 카메라 삭제 — 삭제·지워·없음·오탐 모두 해제로
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("과속 카메라 삭제"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("과속카메라 지워"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("과속 카메라 없음"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("과속 카메라 오탐"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("단속 카메라 저장한 거 삭제할 것"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("고정 단속 카메라 5기임 삭제할 것"))
        // ③ 이동식 카메라 등록
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 등록"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 있음"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 있어"))
        // ④ 이동식 카메라 삭제 — 없어짐·지워·삭제
        assertEquals(FieldReportCommand.SetRoadAlert("mobile_camera", false), VoiceFieldReportParser.parse("이동식 카메라 삭제"))
        assertEquals(FieldReportCommand.SetRoadAlert("mobile_camera", false), VoiceFieldReportParser.parse("이동식 카메라 없어짐"))
        assertEquals(FieldReportCommand.SetRoadAlert("mobile_camera", false), VoiceFieldReportParser.parse("이동식 카메라 지워"))
        assertEquals(FieldReportCommand.SetRoadAlert("mobile_camera", false), VoiceFieldReportParser.parse("이동식 카메라 없어졌어"))
        // v0.76 에서 삭제 발화가 등록으로 오적용되던 피드백 회귀 방지
        assertTrue(VoiceFieldReportParser.parse("단속 카메라 저장한 거 삭제할 것") is FieldReportCommand.ReportFixedCamera)
        assertFalse((VoiceFieldReportParser.parse("과속 카메라 삭제") as FieldReportCommand.ReportFixedCamera).add)
    }

    @Test
    fun `V077_1b 삭제하면 내 카메라 제거와 공공 DB 억제 블랙리스트 등록이 배선돼 있다`() {
        // 서비스: 삭제 헬퍼 + 억제 필터 + 피드백 적재
        assertTrue(svc.contains("private fun deleteCameraAt(lat: Double, lng: Double, mobile: Boolean): Pair<Int, Int>"))
        assertTrue(svc.contains("suppressedCameraStore.add("))
        assertTrue(svc.contains("key = cam.key"))
        assertTrue(svc.contains("private fun queueCameraCrudFeedback("))
        assertTrue(svc.contains("reportType = \"camera_crud\""))
        assertTrue(svc.contains("source = \"voice_camera_crud\""))
        // 공공 DB 카메라 목록에서 억제분을 거른다
        assertTrue(svc.contains("!suppressedCameraStore.isSuppressed(cam)"))
        // 음성 등록 과속 카메라를 실제 카메라 목록에 넣어 경고가 동작한다
        // v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 과속·신호위반·신호과속 카메라를 제 종류 비트로 카메라 목록에 넣는다
        assertTrue(svc.contains("\"fixed_camera\" -> SpeedCamera.TYPE_SPEED"))
        assertTrue(svc.contains("add(SpeedCamera(lat = a.lat, lng = a.lng, maxspeedKmh = 0, typeMask = mask))"))
        // 삭제 시 없으면 조용히 실패하지 않고 알린다
        assertTrue(svc.contains("근처에 삭제할 과속 카메라가 없습니다."))
        assertTrue(svc.contains("근처에 삭제할 이동식 카메라가 없습니다."))
        // 등록·삭제 네 갈래 모두 피드백 적재 호출
        assertTrue(svc.contains("queueCameraCrudFeedback(\"fixed\", \"add\""))
        assertTrue(svc.contains("queueCameraCrudFeedback(\"fixed\", \"remove\""))
        assertTrue(svc.contains("queueCameraCrudFeedback(\"mobile\", \"add\""))
        assertTrue(svc.contains("queueCameraCrudFeedback(\"mobile\", \"remove\""))
    }

    @Test
    fun `V077_1c 억제 블랙리스트는 키 또는 45m 좌표로 카메라를 차단하고 파일에 영구 저장한다`() {
        val f = File(tempDir(), SuppressedCameraStore.FILE_NAME)
        val store = SuppressedCameraStore(f) { 1_000_000L }
        val cam = SpeedCamera(lat = 37.5300, lng = 126.7150, maxspeedKmh = 50)
        assertFalse(store.isSuppressed(cam))
        store.add(37.5300, 126.7150, key = cam.key, note = "voice fixed camera delete")
        assertTrue(store.isSuppressed(cam))
        // 키가 달라도 45m 안이면 같은 카메라로 본다
        val sameSpot = SpeedCamera(lat = 37.5301, lng = 126.7151, maxspeedKmh = 60, directionCode = 1)
        assertTrue(store.isSuppressed(sameSpot))
        // 60m 밖 카메라는 아직 유효
        val far = SpeedCamera(lat = 37.5306, lng = 126.7150, maxspeedKmh = 50)
        assertFalse(store.isSuppressed(far))
        // 파일에 남아 앱을 다시 만들어도 유지(영구)
        val reopened = SuppressedCameraStore(f) { 2_000_000L }
        assertTrue(reopened.isSuppressed(cam))
        assertEquals(1, reopened.count(2_000_000L))
        // 같은 자리를 또 삭제해도 중복으로 쌓이지 않는다
        reopened.add(37.5300, 126.7150, note = "again", nowMs = 2_000_000L)
        assertEquals(1, reopened.count(2_000_000L))
        // 1년 지나면 만료
        assertFalse(reopened.isSuppressed(cam, 2_000_000L + SuppressedCameraStore.TTL_MS + 1L))
    }

    // ── 2. FEEDBACK-LOCAL-SYNC-01: 종료 시 로컬 스냅샷 업로드 ────────────────

    @Test
    fun `V077_2 내비 종료 시 제한속도-사용자카메라-억제-과속진단을 한 장의 스냅샷으로 올린다`() {
        val now = 1_700_000_000_000L
        val overrides = listOf(SpeedLimitOverride(37.53, 126.71, 30, roadName = "봉오대로", createdAtMs = now))
        val alerts = listOf(
            RoadAlert("fixed_camera_1", "fixed_camera", "고정 단속 카메라", 37.531, 126.712, createdAtMs = now),
            RoadAlert("construction_1", "construction", "", 37.532, 126.713, createdAtMs = now)
        )
        val mobile = listOf(MobileCameraStore.Report(37.533, 126.714, now, headingDeg = 90f, limitKmh = 50))
        val suppressed = listOf(SuppressedCameraStore.Entry(37.534, 126.715, key = "k", atMs = now, note = "delete"))
        val diag = listOf(
            SpeedAlertDiagStore.Entry(now, "silent_no_camera", 37.53, 126.71, 70, 50, -1, detail = "no_camera"),
            SpeedAlertDiagStore.Entry(now + 1, "chime", 37.53, 126.71, 62, 50, 240, "camkey")
        )
        val json = LocalStateSnapshotPolicy.buildJson(now, "0.77", overrides, alerts, mobile, suppressed, diag)
        val o = JSONObject(json)
        assertEquals("local_state_snapshot", o.getString("source"))
        assertEquals("local_state", o.getString("reportType"))
        assertEquals("0.77", o.getString("appVersion"))
        assertEquals(1, o.getJSONArray("speedLimitOverrides").length())
        assertEquals(30, o.getJSONArray("speedLimitOverrides").getJSONObject(0).getInt("kmh"))
        assertEquals(2, o.getJSONArray("roadAlerts").length())
        assertEquals(1, o.getJSONArray("userFixedCameras").length())
        assertEquals(1, o.getJSONArray("mobileCameras").length())
        assertEquals(1, o.getJSONArray("suppressedCameras").length())
        assertEquals(2, o.getJSONArray("speedAlertDiag").length())
        assertEquals(1, o.getJSONObject("counts").getInt("suppressedCameras"))
        // 토큰 같은 비밀값 없음
        assertFalse(json.contains("ghp_"))
        // 큐에 들어가면 기존 업로드 일괄 대상으로 잡힌다(hasAudio=false)
        val name = VoiceFeedbackPolicy.fileNameOf(now, "json")
        assertEquals(listOf(name), FeedbackBatchPolicy.pendingJsonNames(listOf(name, "other.json")))
        assertEquals(null, FeedbackBatchPolicy.audioNameFor(name, o.getBoolean("hasAudio")))

        // 서비스: 종료 경로(도착·중지·자동 종료)가 스냅샷 적재 후 업로드 예약
        assertTrue(svc.contains("private fun scheduleFeedbackUploadOnExit()"))
        // v0.79 (SNAPSHOT-DEDUPE-01): 세션 ID 를 함께 넘겨 같은 세션·같은 내용 스냅샷 중복 적재를 막는다
        assertTrue(svc.contains("LocalStateSnapshotPolicy.writeNow(applicationContext, BuildConfig.VERSION_NAME, navSession)"))
        assertTrue(svc.contains("try { FeedbackUploadScheduler.enqueue(applicationContext) } catch (_: Exception) {}"))
        assertTrue(svc.contains("scheduleFeedbackUploadOnExit()"))
        // 실패분은 남아 다음 실행 때 재시도
        assertTrue(worker.contains("fun enqueueIfPending(context: Context): Boolean"))
        assertTrue(worker.contains("FeedbackBatchPolicy.pendingJsonNames(names).isEmpty()"))
        assertTrue(app.contains("FeedbackUploadScheduler.enqueueIfPending(this)"))
        // 공개 저장소 금지 검사 유지
        assertTrue(repoFile("$phoneSrc/VoiceFeedback.kt").readText().contains("optBoolean(\"private\", false)"))
    }

    @Test
    fun `V077_2b 과속 경고 진단 저장소는 최근 200건만 남긴다`() {
        val f = File(tempDir(), SpeedAlertDiagStore.FILE_NAME)
        var t = 1_000L
        val store = SpeedAlertDiagStore(f) { t }
        for (i in 0 until 210) {
            t += 1000L
            store.add("chime", lat = 37.5, lng = 126.7, speedKmh = 60 + i % 10, limitKmh = 50, cameraDistM = 100 + i, cameraKey = "k$i")
        }
        assertEquals(SpeedAlertDiagStore.MAX_ENTRIES, store.count())
        val reopen = SpeedAlertDiagStore(f)
        assertEquals(SpeedAlertDiagStore.MAX_ENTRIES, reopen.count())
        assertEquals("k209", reopen.all().last().cameraKey)
        assertEquals("k10", reopen.all().first().cameraKey)
    }

    // ── 3. SPEED-ALERT-CAM-ONLY-01: 카메라 없으면 경고음 무음 ─────────────────

    @Test
    fun `V077_3 과속 경고음 게이트가 전방 유효 카메라 존재를 요구한다`() {
        assertTrue(svc.contains("SpeedAlertCameraPolicy.shouldWarn("))
        assertTrue(svc.contains("val camAheadNow = cameraAheadActive"))
        assertTrue(svc.contains("isOverspeedChimeEnabled() && speedAlertGate.onTick(overNowMs, warnNow)"))
        assertTrue(svc.contains("if (overSpeed && warnNow) {"))
        // 카메라 상태 플래그 — 카메라 없을 때 리셋
        assertTrue(svc.contains("@Volatile private var cameraAheadActive: Boolean = false"))
        assertTrue(svc.contains("cameraAheadActive = true"))
        assertTrue(svc.contains("cameraAheadActive = false"))
        // 진단 기록 이벤트 3종
        assertTrue(svc.contains("event = \"chime\""))
        assertTrue(svc.contains("event = \"silent_no_camera\""))
        assertTrue(svc.contains("event = \"camera_alert\""))
        // 삭제·억제된 카메라는 목록에서 빠지고(cameraAheadActive=false) → 무음
        assertEquals("no_camera", com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.silentReason(true, false, false, -1.0))
    }

    @Test
    fun `V077_3b 과속 진단 스토어는 카메라 없음 무음도 기록한다`() {
        val f = File(tempDir(), SpeedAlertDiagStore.FILE_NAME)
        val store = SpeedAlertDiagStore(f) { 5_000L }
        store.add("silent_no_camera", lat = 37.53, lng = 126.71, speedKmh = 70, limitKmh = 50, detail = "no_camera")
        val e = store.all().single()
        assertEquals("silent_no_camera", e.event)
        assertEquals(70, e.speedKmh)
        assertEquals("no_camera", e.detail)
    }

    // ── 4. CLEAR-DEPART-TEXT-01 + TURN-SPEED-LOOKAHEAD-01 (폰 배선) ───────────

    @Test
    fun `V077_4 출발 스텝을 벗어나면 turnCleared 로 출발 글자를 지우고 다가오는 회전을 싣는다`() {
        assertTrue(nav.contains("fun isDepartStepCleared(): Boolean"))
        assertTrue(nav.contains("TurnLookaheadPolicy.isDepartStep(cur.instruction, cur.maneuver)"))
        assertTrue(nav.contains("return movementGate.hasMoved"))
        assertTrue(nav.contains("fun turnAhead(lat: Double, lng: Double): GuidanceTurn?"))
        assertTrue(nav.contains("if (cur.index == currentStepIndex) return null"))
        // 두 State 빌더 모두: 출발 완료 + turnCleared + turnAhead 3필드
        assertEquals(2, Regex("val departClearedNow = driving && nav\\?\\.isDepartStepCleared\\(\\) == true|val departClearedNow = driving && navigationManager\\?\\.isDepartStepCleared\\(\\) == true").findAll(svc).count())
        assertEquals(2, Regex("turnCleared = if \\(driving\\) turnClearedNow else false").findAll(svc).count())
        assertEquals(2, Regex("turnAheadManeuver = turnAhead\\?\\.step\\?\\.maneuver\\.orEmpty\\(\\)").findAll(svc).count())
        assertEquals(2, Regex("turnAheadInstruction = turnAhead\\?\\.step\\?\\.instruction\\.orEmpty\\(\\)").findAll(svc).count())
        // v0.76 회전 통과 판정은 그대로 유지(문자열 회귀 게이트)
        assertTrue(svc.contains("val turnPassedNow = driving && nav?.isCurrentTurnPassed() == true"))
        assertTrue(svc.contains("val turnPassedNow = driving && navigationManager?.isCurrentTurnPassed() == true"))
    }

    @Test
    fun `V077_4b 회전 통과 판정은 민감도를 높이고 경로 진행거리가 음수면 즉시 통과한다`() {
        assertEquals(8.0, GuidanceTurnTracker.PASSED_MARGIN_M, 0.001)
        assertEquals(1.5, GuidanceTurnTracker.PASSED_SIGN_M, 0.001)
        val t = GuidanceTurnTracker()
        val dist = { i: Int -> if (i == 1) 6.0 else 100.0 }
        assertEquals(1, t.select(1, 4, { true }, dist, signedDistanceAt = { i -> if (i == 1) 6.0 else 100.0 }))
        // 부호 있는 남은 거리가 -2m(회전점을 막 지남) → 최소거리+8m 를 기다리지 않고 즉시 통과
        assertEquals(2, t.select(1, 4, { true }, { i -> if (i == 1) 2.0 else 100.0 }, signedDistanceAt = { i -> if (i == 1) -2.0 else 100.0 }))
        assertEquals(1, t.lastPassedIndex())
        // v0.76 처럼 부호 거리를 모르면 기존 최소거리+여유(8m) 판정 — 5m 더 멀어짐은 아직 유지
        val t2 = GuidanceTurnTracker()
        assertEquals(1, t2.select(1, 4, { true }, { i -> if (i == 1) 20.0 else 100.0 }))
        assertEquals(1, t2.select(1, 4, { true }, { i -> if (i == 1) 5.0 else 100.0 }))
        assertEquals(1, t2.select(1, 4, { true }, { i -> if (i == 1) 11.0 else 100.0 })) // 5 + 8 = 13 이내 → 아직 회전 유지
        assertEquals(2, t2.select(1, 4, { true }, { i -> if (i == 1) 30.0 else 100.0 }))
    }

    // ── 5. WALK-TRANSIT-DEMO-ICON-01: 도보 모의주행 핵심 지점 + 폰 지도 ───────

    @Test
    fun `V077_5 도보-대중교통 도보 구간 모의주행은 핵심 지점만 남기고 폰 지도에 이름-승차그림을 그린다`() {
        assertTrue(demo.contains("private fun pruneWalkKeyLegs(legs: List<RouteLeg>): List<RouteLeg>"))
        assertTrue(demo.contains("private fun pruneTransitWalkLegs(legs: List<RouteLeg>): List<RouteLeg>"))
        assertTrue(demo.contains("if (mode == TravelMode.WALKING) {"))
        assertTrue(demo.contains("DemoKeyPointPolicy.prune("))
        assertTrue(demo.contains("DemoKeyPointPolicy.isWalkingKeyStep("))
        assertTrue(demo.contains("legs = ArrayList(pruneTransitWalkLegs(legs))"))
        // 공용 정책 자체 확인
        assertTrue(DemoKeyPointPolicy.isWalkingKeyStep("횡단보도 건너기", "straight"))
        assertFalse(DemoKeyPointPolicy.isWalkingKeyStep("직진 — 만수로", "straight"))

        // 폰 지도: 정류장·역 마커에 이름 라벨 + 내 위치 마커가 승차 수단 그림
        assertTrue(main.contains("private fun buildTransitPoiMarkerIcon(kind: String, name: String = \"\"): BitmapDrawable"))
        assertTrue(main.contains("TransitMapIconPolicy.labelOf(name)"))
        assertTrue(main.contains("icon = buildTransitPoiMarkerIcon(p.kind, p.name)"))
        assertTrue(main.contains("private fun buildTransitUserMarkerIcon(kind: String): BitmapDrawable"))
        assertTrue(main.contains("service?.transitVehicleNow().orEmpty()"))
        assertTrue(main.contains("m.icon = if (rideKind.isNotBlank()) buildTransitUserMarkerIcon(rideKind) else buildUserMarkerIcon()"))
    }

    // ── 6. ARRIVAL-EXIT-01: 도착 판정 보강 ─────────────────────────────────

    @Test
    fun `V077_6 실기기 제보(GPS 10m-5_5kmh)처럼 정확도가 나쁜 도심에서도 도착이 확정된다`() {
        // 정확도 10m → 반경 12.5m · 경로끝 12.5m · 서행 3.0m/s
        assertEquals(12.5, ArrivalStopPolicy.effectiveRadiusM(false, 0.0, 10.0), 0.001)
        assertEquals(12.5, ArrivalStopPolicy.effectiveRouteEndRadiusM(false, 10.0), 0.001)
        assertEquals(3.0, ArrivalStopPolicy.slowSpeedLimitMps(10.0, false), 0.001)
        // 정확도 ≤3m 정밀 모드는 v0.74 그대로(1m 반경 · 1.2m/s)
        assertEquals(1.0, ArrivalStopPolicy.effectiveRadiusM(false, 0.0, 2.5), 0.001)
        assertEquals(1.2, ArrivalStopPolicy.slowSpeedLimitMps(2.5, false), 0.001)
        // 경로 끝을 조금 지나쳐도(음수 ~ -40m) 도착으로 본다
        assertTrue(ArrivalStopPolicy.remainingRouteOk(-15.0, 10.0, false))
        assertFalse(ArrivalStopPolicy.remainingRouteOk(-60.0, 10.0, false))
        assertFalse(ArrivalStopPolicy.remainingRouteOk(40.0, 10.0, false))

        // 제보 상황 재현: arrive 스텝, 정확도 10m, 5.5km/h(1.53m/s), 목적지 8m 안, 1.5초 유지 → 도착
        val tr = ArrivalGatePolicy.Tracker()
        assertFalse(tr.onFix(distToPinM = 8.0, remainingRouteM = 8.0, speedMps = 1.53, isHomeWork = false,
            stepNearEnd = true, accuracyM = 10.76, timeMs = 1_000L))
        assertFalse(tr.onFix(distToPinM = 8.0, remainingRouteM = 8.0, speedMps = 1.53, isHomeWork = false,
            stepNearEnd = true, accuracyM = 10.76, timeMs = 2_000L))
        assertTrue(tr.onFix(distToPinM = 8.0, remainingRouteM = 8.0, speedMps = 1.53, isHomeWork = false,
            stepNearEnd = true, accuracyM = 10.76, timeMs = 3_000L))
        // v0.74 처럼 정확도 10m-반경 8m 밖(20m)에서는 아직 도착이 아니다(조기 도착 방지 유지)
        val far = ArrivalGatePolicy.Tracker()
        assertFalse(far.onFix(20.0, 20.0, 1.53, false, true, accuracyM = 10.0, timeMs = 1_000L))
        assertFalse(far.onFix(20.0, 20.0, 1.53, false, true, accuracyM = 10.0, timeMs = 3_000L))
        // 빠르게 통과(15m/s)하는 차량은 여전히 도착이 아니다
        val fast = ArrivalGatePolicy.Tracker()
        assertFalse(fast.onFix(8.0, 8.0, 15.0, false, true, accuracyM = 10.0, timeMs = 1_000L))
        assertFalse(fast.onFix(8.0, 8.0, 15.0, false, true, accuracyM = 10.0, timeMs = 3_000L))
    }

    @Test
    fun `V077_6b v0_79 도착하면 즉시 안내 종료·피드백 업로드·자동 종료가 이어진다`() {
        // v0.79 (ARRIVAL-IMMEDIATE-EXIT-01): 도착 확정 즉시 executeArrivalImmediateExit 로 직행한다
        assertTrue(svc.contains("override fun onArrived() {"))
        assertTrue(svc.contains("executeArrivalImmediateExit(navSession)"))
        assertTrue(svc.contains("private fun executeArrivalImmediateExit(session: Int)"))
        assertTrue(svc.contains("if (!autoExitSettingOn()) {"))
        // 자동 종료 실행: autoExitNow 전송 → 종료
        assertTrue(svc.contains("autoExitNowFlag = true"))
        assertTrue(svc.contains("broadcastState(force = true)"))
        // 자동 종료 설정 기본값 ON
        assertTrue(repoFile("$phoneSrc/AutoExitOnArrivalSetting.kt").readText().contains("const val DEFAULT_ON = true"))
        // 도착 즉시 종료 직전에 피드백 업로드 예약이 먼저 걸린다(스냅샷 포함)
        val body = svc.substringAfter("private fun executeArrivalImmediateExit(session: Int) {").substringBefore("    }\n")
        assertTrue(body.contains("scheduleFeedbackUploadOnExit()"))
        assertTrue(svc.contains("private fun scheduleEndAutoExit(reason: String, graceMs: Long)"))
        val handleBody = svc.substringAfter("private fun scheduleEndAutoExit(reason: String, graceMs: Long) {").substringBefore("    }\n")
        assertTrue(handleBody.contains("scheduleFeedbackUploadOnExit()"))
    }

    // ── 7. BATTERY-VISIBILITY-01: 폰 배터리 전송 ─────────────────────────────

    @Test
    fun `V077_7 폰 배터리는 연결 직후 캐시 재전송과 주기 State 두 빌더 모두에서 실린다`() {
        // 두 State 빌더 모두 phoneBatteryPct 를 싣는다
        assertEquals(2, Regex("phoneBatteryPct = phoneBatteryPct\\(\\)").findAll(svc).count())
        // 연결 직후 캐시 재전송이 최신 상태(폰 배터리 포함)를 보낸다
        assertTrue(svc.contains("\"state\" to { currentStateMessage()?.let { ProtocolCodec.encodeState(it) } }"))
        assertTrue(svc.contains("private fun phoneBatteryPct(): Int"))
        assertTrue(svc.contains("BATTERY_PROPERTY_CAPACITY"))
    }
}
