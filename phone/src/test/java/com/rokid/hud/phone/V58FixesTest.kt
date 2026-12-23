package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.StateMessage
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * v5.8 단위·계약 테스트 — 9개 항목.
 *  1. ON/OFF 색상 구분(스위치 썸/트랙·선택 버튼 셀렉터)
 *  2. 하위 설정 뒤로가기 → 직전 단계(⚙️ 설정) 복귀
 *  3. 세부 설정 3소분류(안경 설정 · 지도/안내 · 기타)
 *  4. 도보 모의주행 차량 전용 안내 차단(WalkGuidanceFilter)
 *  5. AR 화살표 60m 임박 전환 + 미니맵 화살표 방식과의 비교
 *  6. 안경 원터치 + 음성 AR 방향 수정(파서·정책·서비스 배선)
 *  7. 순정 내비 연동 삭제 + backup/v5.7-mirror-nav 백업 문서
 *  8. AR 차선 가이드 삭제
 *  9. 제한속도 정정 익명 적재(방향 포함)·정직한 상태 표출·승인 DB 자동 반영 파이프라인
 */
class V58FixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val listener by lazy { repoFile("$phoneSrc/HudNotificationListenerService.kt").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val mainXml by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }
    private val manifest by lazy { repoFile("phone/src/main/AndroidManifest.xml").readText() }
    private val glassesView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    // ── 1. ON/OFF 색상 구분 ──────────────────────────────────────────────────

    @Test
    fun `1 스위치와 선택 버튼이 ON 은 녹색 OFF 는 다른 색으로 즉시 구분된다`() {
        val thumb = repoFile("phone/src/main/res/color/switch_thumb_tint.xml").readText()
        val track = repoFile("phone/src/main/res/color/switch_track_tint.xml").readText()
        val chipText = repoFile("phone/src/main/res/color/choice_chip_text.xml").readText()
        val chipBg = repoFile("phone/src/main/res/drawable/bg_choice_chip.xml").readText()
        // 스위치: ON(checked) 녹색 #00E676 / OFF 회색 #757575
        assertTrue(thumb.contains("android:state_checked=\"true\""))
        assertTrue(thumb.contains("#00E676"))
        assertTrue(thumb.contains("#757575"))
        assertTrue(track.contains("#1B5E20"))
        assertTrue(track.contains("#424242"))
        // 선택 버튼: checked → 녹색 배경, 기본 → 어두운 중립색
        assertTrue(chipBg.contains("state_checked=\"true\""))
        assertTrue(chipBg.contains("#00E676"))
        assertTrue(chipBg.contains("#22272D"))
        assertTrue(chipText.contains("state_checked=\"true\""))
        // ON(녹색)과 OFF(회색)가 서로 다른 색이다
        val onColor = Regex("""state_checked="true"[^>]*android:color="([^"]+)"|android:color="([^"]+)"[^>]*state_checked="true"""").find(thumb)!!
        assertTrue(onColor.groupValues.any { it == "#00E676" })
        assertTrue(thumb.contains("#757575"))
        // 레이아웃의 모든 스위치가 선택자 색을 쓴다(고정 #00E676 thumbTint 제거)
        assertFalse(detailXml.contains("android:thumbTint=\"#00E676\""))
        assertFalse(mainXml.contains("android:thumbTint=\"#00E676\"") || mainXml.contains("android:thumbTint=\"#66BB6A\""))
        assertTrue("세부 설정 스위치 선택자", detailXml.contains("android:thumbTint=\"@color/switch_thumb_tint\""))
        assertTrue("메인 스위치 선택자", mainXml.contains("android:thumbTint=\"@color/switch_thumb_tint\""))
        // 이동수단 선택 칩(차량·도보·대중교통·자전거) + 세부 설정 라디오가 선택 버튼 셀렉터를 쓴다
        for (id in listOf("radioModeDriving", "radioModeWalking", "radioModeTransit", "radioModeBicycle")) {
            val i = mainXml.indexOf("@+id/$id")
            val blk = mainXml.substring(i, i + 420)
            assertTrue("$id 배경 셀렉터", blk.contains("android:background=\"@drawable/bg_choice_chip\""))
            assertTrue("$id 글자색 셀렉터", blk.contains("android:textColor=\"@color/choice_chip_text\""))
        }
        assertTrue(detailXml.contains("android:background=\"@drawable/bg_choice_chip\""))
        // 설정 탭: 선택 = bg_tab_on(#00E676) / 비선택 = bg_tab_off(#22272D)
        assertTrue(repoFile("phone/src/main/res/drawable/bg_tab_on.xml").readText().contains("#00E676"))
        assertTrue(repoFile("phone/src/main/res/drawable/bg_tab_off.xml").readText().contains("#22272D"))
    }

    // ── 2. 하위 설정 뒤로가기 → 직전 단계(설정) 복귀 ─────────────────────────

    @Test
    fun `2 설정 뒤로가기 스택이 하위 패널에서 직전 단계 설정으로 돌아간다`() {
        assertEquals(SettingsBackAction.REOPEN_SETTINGS_POPUP, SettingsBackNavigator.onBack(overlayVisible = true, popupShowing = false))
        assertEquals(SettingsBackAction.REOPEN_SETTINGS_POPUP, SettingsBackNavigator.onBack(overlayVisible = true, popupShowing = true))
        assertEquals(SettingsBackAction.DISMISS_POPUP, SettingsBackNavigator.onBack(overlayVisible = false, popupShowing = true))
        assertEquals(SettingsBackAction.EXIT, SettingsBackNavigator.onBack(overlayVisible = false, popupShowing = false))
        // 배선: 시스템 Back 과 상단 ← 모두 같은 규칙을 쓴다
        assertTrue(main.contains("btnSettingsBack.setOnClickListener { settingsBackPressed() }"))
        assertTrue(main.contains("SettingsBackNavigator.onBack(overlayVisible, settingsPopup?.isShowing == true)"))
        assertTrue(main.contains("override fun onBackPressed() {\n        // v5.8 (2): 시스템 Back 도 같은 규칙 — 하위 설정이면 직전 단계(설정)로 복귀\n        settingsBackPressed()\n    }"))
        val fn = main.substring(main.indexOf("private fun settingsBackPressed()"), main.indexOf("override fun onBackPressed()"))
        val idxClose = fn.indexOf("closeSettings()")
        val idxPopup = fn.indexOf("showSettingsPopup()")
        assertTrue("하위 패널 닫고 설정 드롭다운 재열기", idxClose >= 0 && idxPopup > idxClose)
    }

    // ── 3. 세부 설정 소분류 재정리 ────────────────────────────────────────────

    @Test
    fun `3 세부 설정이 안경 설정 지도안내 기타 3개 소분류로 정리되고 기존 항목은 유지된다`() {
        val iGlasses = detailXml.indexOf("android:text=\"안경 설정\"")
        val iMap = detailXml.indexOf("android:text=\"지도/안내\"")
        val iEtc = detailXml.indexOf("android:text=\"기타\"")
        assertTrue("안경 설정", iGlasses > 0)
        assertTrue("지도/안내", iMap > iGlasses)
        assertTrue("기타", iEtc > iMap)
        // v6.5: 순정 내비 알림 연동 카드가 맨 위에 복원됐고(v5.8 삭제 이전 항목), 기존 설정 항목도 그대로다
        assertTrue(detailXml.contains("순정 내비 알림 연동"))
        assertTrue(detailXml.contains("switchMirrorNav"))
        // 기존 유효 설정 항목(저장 키)이 하나도 빠지지 않는다
        val mustKeep = listOf(
            "switchAutoConnectGlasses", "switchAutoExitOnArrival", "switchGlassesStandby", "switchTts",
            "switchWalkArArrow", "switchDriveArArrow", "switchCameraArAssist", "switchArTurnOnly", "switchArAnimation",
            "switchSignalDisplay", "switchV5Extras", "switchMiniMap", "miniMapStyleGroup", "radioStrip", "radioSplit", "radioTriple",
            "mapStyleGroup", "radioMapRoad", "radioMapRouteHud",
            "switchWifiShare", "wifiInfoCard", "hotspotCard", "hotspotSsidInput", "hotspotPassInput", "btnSendHotspotToGlasses",
            "notifStatusText", "btnNotifAccess", "switchStreamNotifications", "switchTurnAlert",
            "switchShowSpeed", "switchShowSpeedLimit", "switchOverspeedAlert", "switchOverspeedChimeOnly",
            "spinnerVehicleClass", "spinnerOverspeedTolerance", "seekHudOffset", "hudOffsetText",
            "spinnerFuelKind", "etOpinetKey", "switchShowFuelPrices", "btnSaveFuelSettings", "fuelStatusText",
            "spinnerCacheSize", "cacheSizeText", "btnClearCache",
            "btnEditHomeWork", "btnSaveHome", "btnSaveWork", "btnPrefRecommended", "btnPrefFrequent",
            "btnReportHistory", "btnCrashLog", "crashSummaryText",
            "switchRoadReportShare", "etRoadReportRelayUrl", "btnSaveRoadReportSettings", "roadReportQueueText"
        )
        for (id in mustKeep) assertTrue("설정 항목 유지 $id", detailXml.contains("android:id=\"@+id/$id\""))
        // 각 항목이 맞는 소분류 카드 안에 들어간다(대표 검증)
        fun cardOf(id: String): Int {
            val idx = detailXml.indexOf("@+id/$id")
            return when {
                idx in iGlasses until iMap -> 0
                idx in iMap until iEtc -> 1
                idx > iEtc -> 2
                else -> -1
            }
        }
        assertEquals(0, cardOf("switchDriveArArrow"))
        assertEquals(0, cardOf("switchGlassesStandby"))
        assertEquals(1, cardOf("mapStyleGroup"))
        assertEquals(1, cardOf("btnEditHomeWork"))
        assertEquals(2, cardOf("switchRoadReportShare"))
        assertEquals(2, cardOf("btnCrashLog"))
        // XML 이 정상 파싱된다
        val f = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        f.newDocumentBuilder().parse(detailXml.byteInputStream())
    }

    // ── 4. 도보 모의주행 차량 전용 안내 차단 ─────────────────────────────────

    @Test
    fun `4 도보 모드 StateMessage 에서 차량 전용 안내가 모두 차단되고 도보 안내는 남는다`() {
        val walk = StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 90f, speed = 1.2f, accuracy = 5f,
            speedLimitKmh = 50, distToNextStep = 45.0, travelMode = "walking", iconMode = "walking",
            cameraDistM = 120, cameraLimitKmh = 50, cameraIsMobile = true, sectionRemainingM = 300, sectionAvgKmh = 66f,
            schoolZoneDistM = 60, schoolZoneName = "효제초등학교", inSchoolZone = true,
            laneTurns = "L,L,-,-", stateManeuver = "right", driveArActive = true, driveArMode = "turn_right", driveArLaneDir = 1,
            driveArRelativeBearing = 12f, arDirectionOverride = "right",
            underpass = "enter", underpassName = "문학지하차도", highwayEntry = "enter", structureKind = "tunnel", structureName = "터널",
            highwayGuide = "경인고속도로 진입", highwayGuideKind = "enter", nextTurnManeuver = "left", nextTurnDistM = 150,
            tollName = "인천TG", tollFareWon = 1200, tollDistM = 400, roadSignKind = "pedestrian", roadSignText = "보행자 주의", roadSignDistM = 100,
            signalState = "green", signalRemainSec = 12, signalLabel = "직진", signalEstimated = true, signalSource = "seoul", dynamicZoom = 0.5f,
            cautionKind = "accident", cautionText = "사고다발", cautionDistM = 200, roadAlertKind = "construction", roadAlertText = "공사중", roadAlertDistM = 120,
            roadClass = "highway", roadName = "만수로",
            walkArActive = true, walkArRelativeBearing = -18f, destName = "스타벅스", remainingDestDistM = 210
        )
        assertTrue(WalkGuidanceFilter.isWalkState(walk))
        val out = WalkGuidanceFilter.suppressVehicleOnly(walk)
        // 차단
        assertEquals(-1, out.cameraDistM); assertEquals(-1, out.cameraLimitKmh); assertFalse(out.cameraIsMobile)
        assertEquals(-1, out.sectionRemainingM); assertEquals(-1f, out.sectionAvgKmh)
        assertEquals(-1, out.schoolZoneDistM); assertEquals("", out.schoolZoneName); assertFalse(out.inSchoolZone)
        assertEquals("", out.laneTurns); assertEquals("", out.stateManeuver)
        assertFalse(out.driveArActive); assertEquals("", out.driveArMode); assertEquals(0, out.driveArLaneDir); assertEquals("", out.arDirectionOverride)
        assertEquals("", out.underpass); assertEquals("", out.highwayEntry); assertEquals("", out.structureKind); assertEquals("", out.highwayGuide)
        assertEquals("", out.nextTurnManeuver); assertEquals(-1, out.nextTurnDistM)
        assertEquals("", out.tollName); assertEquals(-1, out.tollDistM); assertEquals("", out.roadSignKind); assertEquals("", out.signalState)
        assertEquals(0f, out.dynamicZoom); assertEquals("", out.cautionKind); assertEquals("", out.roadAlertKind); assertEquals("", out.roadClass)
        // 도보 안내는 유지(안내 문구·회전 방향은 StepMessage 로 따로 가므로 StateMessage 의 도보 AR·목적지가 남는다)
        assertTrue(out.walkArActive)
        assertEquals(-18f, out.walkArRelativeBearing, 0.001f)
        assertEquals("스타벅스", out.destName)
        assertEquals(210, out.remainingDestDistM)
        assertEquals("walking", out.travelMode)
        assertEquals(45.0, out.distToNextStep, 0.001)
        // 차량 모드는 그대로
        val drive = walk.copy(travelMode = "driving", iconMode = "driving")
        assertFalse(WalkGuidanceFilter.isWalkState(drive))
        assertEquals(drive, WalkGuidanceFilter.suppressVehicleOnly(drive))
        // 서비스의 실제 길안내·모의주행 두 경로 모두 필터를 거친다
        assertTrue(svc.contains(".let { WalkGuidanceFilter.suppressVehicleOnly(applyArDirectionOverride(applyMirrorOverlay(it))) }"))
        assertTrue(svc.contains("return WalkGuidanceFilter.suppressVehicleOnly(applyArDirectionOverride(StateMessage("))
        assertTrue(svc.contains("WalkGuidanceFilter.suppressVehicleOnly(applyArDirectionOverride(applyMirrorOverlay(\n            StateMessage(outLat"))
    }

    // ── 5. AR 화살표 60m 임박 전환 + 방식 비교 ───────────────────────────────

    private fun northOf(lat: Double, lng: Double, northM: Double, eastM: Double = 0.0): Pair<Double, Double> =
        Pair(lat + northM / 110_540.0, lng + eastM / (111_320.0 * cos(Math.toRadians(lat))))

    @Test
    fun `5 AR 화살표는 속도별 탄력 거리(40km 와 50m)에서만 좌회전으로 전환한다`() {
        // v6.2: 40km/h 최소 80m + 0.5초 전방 예측
        val range = com.rokid.hud.shared.guide.ElasticDisplayPolicy.turnRangeM(40.0)
        assertEquals(80.0, range, 1e-9)
        val pred40 = 40.0 / 3.6 * com.rokid.hud.shared.guide.ElasticDisplayPolicy.FORWARD_PREDICT_SEC
        val r100 = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "left", distToTurnM = 100.0, targetBearingDeg = 270f, headingDeg = 0f, speedKmh = 40f
        )
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, r100.mode)
        val rNear = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "left", distToTurnM = range, targetBearingDeg = 270f, headingDeg = 0f, speedKmh = 40f
        )
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, rNear.mode)
        val rOver = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "left", distToTurnM = range + pred40 + 0.1, targetBearingDeg = 270f, headingDeg = 0f, speedKmh = 40f
        )
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, rOver.mode)
        // 직진 구간(maneuver straight)은 늘 직진 화살표
        val straight = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "straight", distToTurnM = 20.0, targetBearingDeg = 270f, headingDeg = 0f, speedKmh = 40f
        )
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, straight.mode)
    }

    @Test
    fun `5 비교 - 미니맵 방향 화살표 방식은 70m 부근에서만 켜지고 경로 점이 성기면 놓친다`() {
        // 300m 직진 후 좌회전(서쪽) 경로
        val lat0 = 37.5000; val lng0 = 126.7000
        val (cLat, cLng) = northOf(lat0, lng0, 300.0)
        val west = 120.0 / (111_320.0 * cos(Math.toRadians(cLat)))
        val end = Pair(cLat, cLng - west)
        val route = listOf(Waypoint(lat0, lng0), Waypoint(cLat, cLng), Waypoint(end.first, end.second))

        // (A) 하단 3분할 우측 미니맵 진행 방향 화살표 기준 — 70m 앞 경로가 꺾였는지로 판정
        fun miniMapMode(distToCorner: Double): String {
            val (pLat, pLng) = northOf(lat0, lng0, 300.0 - distToCorner)
            val bend = DriveArArrowPolicy.routeBendAheadDeg(route, pLat, pLng, headingDeg = 0f)
            return DriveArArrowPolicy.modeForByMiniMapArrow("left", bend)
        }
        assertEquals("코너 80m 전 — 아직 직진", DriveArArrowPolicy.MODE_STRAIGHT, miniMapMode(80.0))
        assertEquals("코너 65m 전 — 앞 70m 안에 꺾임이 들어와 회전으로 전환", DriveArArrowPolicy.MODE_TURN_LEFT, miniMapMode(65.0))
        // (B) 교차로 임박 거리 기준 — 60m
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, DriveArArrowPolicy.modeFor("left", 80.0))
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, DriveArArrowPolicy.modeFor("left", 65.0))
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, DriveArArrowPolicy.modeFor("left", 60.0))
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, DriveArArrowPolicy.modeFor("left", 25.0))
        // (A) 의 한계: 경로 웨이포인트가 듬성듬성해 코너 점이 없으면(직선 하나로만 표현) 꺾임을 전혀 못 본다.
        val sparse = listOf(Waypoint(lat0, lng0), Waypoint(end.first, end.second))
        val (pLat, pLng) = northOf(lat0, lng0, 300.0 - 20.0)
        // 실제로는 20m 앞이 좌회전이지만, 듬성 경로선의 방위가 진행 방향과 크게 다르지 않으면 0에 가깝게 나올 수 있다
        val sparseBend = DriveArArrowPolicy.routeBendAheadDeg(sparse, pLat, pLng, headingDeg = 0f)
        assertTrue("듬성 경로는 꺾임 각도가 90도로 잡히지 않는다(실제 ${sparseBend})", kotlin.math.abs(sparseBend) < 30f)
        // 반대로 곡선이 많은 경로선은 코너 전에 미리 꺾임이 잡혀 70m 보다 더 일찍 켜질 수 있다 → 오표시 위험
        val curved = listOf(
            Waypoint(lat0, lng0),
            Waypoint(northOf(lat0, lng0, 230.0).first, lng0),
            Waypoint(northOf(lat0, lng0, 260.0).first, lng0 - west * 0.45),
            Waypoint(cLat, cLng - west * 0.5),
            Waypoint(end.first, end.second)
        )
        val (cLat2, cLng2) = northOf(lat0, lng0, 300.0 - 120.0)
        val curvedBend = DriveArArrowPolicy.routeBendAheadDeg(curved, cLat2, cLng2, headingDeg = 0f)
        assertEquals("곡선 경로는 코너 120m 전에도 미니맵 방식이 회전으로 판정(오표시)", DriveArArrowPolicy.MODE_TURN_LEFT,
            DriveArArrowPolicy.modeForByMiniMapArrow("left", curvedBend))
        // 결론: 오표시 0건·결정적인 (B) 교차로 임박 거리 60m 방식을 채택 (modeFor / compute / 안경 정렬 모두 60m)
        assertEquals(60.0, DriveArArrowPolicy.TURN_ENTRY_RANGE_M, 1e-9)
        assertTrue(svc.contains("distToTurnM = dist"))
        val glassesPolicy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(glassesPolicy.contains("const val TURN_IMMINENT_RANGE_M = 60.0"))
        // v5.9 (1): 안경도 속도별 탄력 거리로 전환한다.
        assertTrue(glassesPolicy.contains("ElasticDisplayPolicy.turnRangeM(speedKmh.toDouble())"))
        assertTrue(glassesPolicy.contains("return if (distToTurnM <= rangeM) dirMode else DriveArMode.STRAIGHT"))
    }

    // ── 6. 안경 원터치 + 음성 AR 방향 수정 ────────────────────────────────────

    @Test
    fun `6 음성 문장으로 AR 방향을 즉시 수정한다`() {
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("좌회전 방향으로 바꿔"))
        assertEquals(FieldReportCommand.CorrectArDirection("right"), VoiceFieldReportParser.parse("우회전으로 수정"))
        assertEquals(FieldReportCommand.CorrectArDirection("straight"), VoiceFieldReportParser.parse("직진으로 정정"))
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("왼쪽 방향으로 바꿔줘"))
        assertEquals(FieldReportCommand.CorrectArDirection("right"), VoiceFieldReportParser.parse("AR 화살표 우회전으로 고쳐"))
        assertEquals(FieldReportCommand.CorrectArDirection("straight"), VoiceFieldReportParser.parse("화살표 직진으로 변경"))
        // v5.9 (2): 현위치 방향 화살표·안내 화살표 + 바꿀것/정정해 등 표현 확대
        assertEquals(FieldReportCommand.CorrectArDirection("right"), VoiceFieldReportParser.parse("현위치 방향 화살표 우회전으로 바꿀것"))
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("안내 화살표 좌회전으로 정정해"))
        assertEquals(FieldReportCommand.CorrectArDirection("straight"), VoiceFieldReportParser.parse("화살표 직진으로 수정해"))
        // 차선 보정·제한속도·안내취소 같은 다른 명령은 그대로
        assertTrue(VoiceFieldReportParser.parse("4차선 마지막 차선 직좌 표시로 변경해") is FieldReportCommand.CorrectLane)
        assertTrue(VoiceFieldReportParser.parse("현재 제한속도 50킬로로 수정") is FieldReportCommand.SetSpeedLimit)
        assertTrue(VoiceFieldReportParser.parse("안내취소") is FieldReportCommand.CancelNavigation)
        assertTrue(VoiceFieldReportParser.parse("좌회전 방향으로 수정") is FieldReportCommand.CorrectArDirection)
        assertTrue(VoiceFieldReportParser.parse("오늘 날씨 좋네") is FieldReportCommand.Unknown)
    }

    @Test
    fun `6 AR 방향 수정값이 상태 메시지에 적용되고 만료·스텝 전환 시 해제된다`() {
        val base = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 10f, accuracy = 5f,
            distToNextStep = 250.0, travelMode = "driving", stateManeuver = "left",
            driveArActive = true, driveArMode = "turn_left", driveArLaneDir = -1
        )
        val right = ArDirectionCorrection.apply(base, "right")
        assertEquals("right", right.stateManeuver)
        assertEquals("turn_right", right.driveArMode)
        assertEquals(1, right.driveArLaneDir)
        assertEquals("right", right.arDirectionOverride)
        assertTrue(right.driveArActive)
        val straight = ArDirectionCorrection.apply(base, "직진")
        assertEquals("straight", straight.stateManeuver)
        assertEquals("straight", straight.driveArMode)
        assertEquals(0, straight.driveArLaneDir)
        assertEquals("straight", straight.arDirectionOverride)
        // 도보에는 차량 AR 수정값을 싣지 않는다
        val walk = base.copy(travelMode = "walking")
        assertEquals(walk, ArDirectionCorrection.apply(walk, "right"))
        // 유효기간 120초 · 스텝이 바뀌면 해제
        assertTrue(ArDirectionCorrection.isActive("right", 1_000L, 1_000L + 119_999L, "A|left", "A|left"))
        assertFalse(ArDirectionCorrection.isActive("right", 1_000L, 1_000L + 120_001L, "A|left", "A|left"))
        assertFalse(ArDirectionCorrection.isActive("right", 1_000L, 2_000L, "A|left", "B|straight"))
        assertFalse(ArDirectionCorrection.isActive("", 1_000L, 2_000L, "", ""))
        // 서비스 배선
        assertTrue(svc.contains("is FieldReportCommand.CorrectArDirection -> {"))
        assertTrue(svc.contains("arDirOverride = ArDirectionCorrection.normalize(cmd.direction)"))
        assertTrue(svc.contains("private fun applyArDirectionOverride(msg: StateMessage): StateMessage"))
        assertTrue(svc.contains("clearArDirectionOverride()"))
        assertTrue(svc.contains("AR 화살표 방향을 \${label}(으)로 수정했습니다."))
        assertTrue(svc.contains("arDirOverrideStepKey = arStepKey()"))
    }

    // ── 7. 순정 내비 연동 삭제 + 백업 보존 ────────────────────────────────────

    @Test
    fun `7 순정 내비 알림 연동은 v6_5 에서 알림 감지만 복원되고 원스톱 실행·백업 문서는 그대로다`() {
        // v6.5: 미복원(원스톱 자동 실행 · 메인 바로 열기 · 기본 앱 칩)
        assertFalse(main.contains("startMirrorOneStop"))
        assertFalse(main.contains("isMirrorNavOn()"))
        assertFalse(main.contains("btnOpenNativeNav"))
        assertFalse(mainXml.contains("btnOpenNativeNav"))
        // v6.5: 복원(알림 미러링 · 오디오 양보 · 패키지 가시성)
        assertTrue(main.contains("releaseAudioForMirrorNow"))
        assertTrue(detailXml.contains("switchMirrorNav"))
        assertTrue(manifest.contains("com.nhn.android.nmap"))
        assertTrue(manifest.contains("com.skt.tmap.ku"))
        assertFalse(manifest.contains("android:scheme=\"nmap\""))
        assertTrue(listener.contains("ExternalNavNotificationParser.parse("))
        // 공유 컴포넌트(일반 알림 미러링)는 유지
        assertTrue(listener.contains("streamingService?.sendNotification(title, text, sbn.packageName)"))
        assertTrue(manifest.contains("HudNotificationListenerService"))
        assertTrue(manifest.contains("android.speech.RecognitionService"))
        // 서비스: 연동 오버레이 호출 복원
        assertTrue(svc.contains("internal fun mirrorNavActive(nowMs: Long = System.currentTimeMillis()): Boolean {\n        if (!MirrorNavSetting.loadCached(applicationContext)) return false"))
        assertTrue(svc.contains("private fun mirrorVoiceMuted(): Boolean =\n        MirrorNavPolicy.muteSelfVoiceInMirrorMode(MirrorNavSetting.loadCached(applicationContext))"))
        assertTrue(svc.contains(".let { WalkGuidanceFilter.suppressVehicleOnly(applyArDirectionOverride(applyMirrorOverlay(it))) }"))
        assertTrue(svc.contains("WalkGuidanceFilter.suppressVehicleOnly(applyArDirectionOverride(applyMirrorOverlay("))
        // 예전 저장값 OFF 마이그레이션(최초 1회)
        assertTrue(main.contains("try { MirrorNavSetting.save(this, false) } catch (_: Exception) {}"))
        // 복원용 백업 안내 문서
        val doc = repoFile("docs/mirror-nav-backup.md").readText()
        assertTrue(doc.contains("backup/v5.7-mirror-nav"))
        assertTrue(doc.contains("a9dacb5"))
        assertTrue(doc.contains("git ls-remote"))
        assertTrue(doc.contains("복원 방법"))
    }

    // ── 8. AR 차선 가이드 삭제 ────────────────────────────────────────────────

    @Test
    fun `8 AR 차선 가이드 레일이 삭제되고 정책 함수는 복원용으로 남는다`() {
        assertFalse(glassesView.contains("drawDriveArRail"))
        assertTrue(glassesView.contains("v5.8 (8): AR 차선 가이드(사다리꼴 주행 레일·카메라 레일 정렬)를 삭제했다"))
        assertTrue(glassesView.contains("private fun drawDriveTurnChevrons("))
        assertTrue(glassesView.contains("private fun drawDriveLaneChangeArrow("))
        // 안경 480x640 겹침 0건 규칙은 그대로(렌더러 테스트 V58GlassesTest)
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("fun driveArClearOfTriple("))
        assertTrue(policy.contains("fun tripleHasNoOverlap("))
    }

    // ── 9. 제한속도 정정 → GitHub 자동 적재 & 펌업 반영 ───────────────────────

    @Test
    fun `9 방향이 포함된 익명 제보가 큐를 거쳐 중계 JSON 으로 올라간다`() {
        assertEquals("N", RoadReportPrivacyFilter.compassDirection(0f))
        assertEquals("NE", RoadReportPrivacyFilter.compassDirection(45f))
        assertEquals("E", RoadReportPrivacyFilter.compassDirection(90f))
        assertEquals("S", RoadReportPrivacyFilter.compassDirection(180f))
        assertEquals("W", RoadReportPrivacyFilter.compassDirection(270f))
        assertEquals("", RoadReportPrivacyFilter.compassDirection(-1f))
        assertEquals("NW", RoadReportPrivacyFilter.normalizeDirection("nw"))
        assertEquals("", RoadReportPrivacyFilter.normalizeDirection("north-ish"))

        val report = RoadReport(
            id = "", category = "speed_limit", value = "60", lat = 37.456312, lng = 126.705198,
            roadName = "만수로", appVersion = "5.8", createdAtMs = 1_766_200_000_000L, direction = "NE"
        )
        val safe = RoadReportPrivacyFilter.sanitize(report, emptyList())
        assertNotNull(safe)
        assertEquals("NE", safe!!.direction)
        assertEquals(37.4563, safe.lat, 1e-9)
        assertEquals(126.7052, safe.lng, 1e-9)

        // 큐 왕복(방향 9번째 필드 포함)
        val store = MemoryRoadReportStore()
        val queue = RoadReportQueue(store)
        assertTrue(queue.enqueue(safe, 1_766_200_000_000L))
        val back = queue.pending().single()
        assertEquals("speed_limit", back.category)
        assertEquals("60", back.value)
        assertEquals("NE", back.direction)
        assertEquals("만수로", back.roadName)

        // 중계 JSON·이슈 본문에 방향이 들어가고 개인정보 문구는 없다
        val json = RoadReportIssueFormatter.toJson(back)
        assertTrue(json.contains("\"direction\":\"NE\""))
        assertTrue(json.contains("\"value\":\"60\""))
        assertFalse(json.contains("봉오대로"))
        val draft = RoadReportIssueFormatter.format(back)
        assertTrue(draft.body.contains("- 방향: NE"))
        assertTrue(draft.labels.contains("type:speed_limit"))
        assertTrue(draft.body.contains("개인정보 없음"))

        // 업로더: 중계 미설정이면 로컬 큐 유지, 설정되면 전송 후 큐 비움
        var posted = 0
        val uploader = RoadReportUploader(queue, RoadReportTransport { _, _ -> posted++; 200 })
        assertEquals("no_relay", uploader.uploadPending(true, "").skippedReason)
        assertEquals(1, queue.size())
        val res = uploader.uploadPending(true, "https://relay.example.workers.dev/report")
        assertEquals(1, res.succeeded)
        assertEquals(0, queue.size())
        assertEquals(1, posted)
        // http 거부
        val insecure = uploader.uploadPending(true, "http://relay.example.com/report")
        assertEquals("insecure_url", insecure.skippedReason)
    }

    @Test
    fun `9 승인 DB 자산을 읽어 공용 제한속도로 적용하고 파이프라인 스크립트가 있다`() {
        // 자산 파일이 유효한 JSON 이고 entries 배열을 가진다
        val asset = repoFile("phone/src/main/assets/approved_speed_limits.json").readText()
        val parsed = ApprovedSpeedLimitDb.parse(asset)
        assertNotNull(parsed)
        // 샘플 자산 파싱·조회
        val sample = """
            {"version":1,"entries":[
              {"lat":37.4563,"lng":126.7052,"kmh":60,"radius":150,"road":"만수로","direction":"NE","issue":12,"approvedAt":"2026-12-20"},
              {"lat":37.4563,"lng":126.7052,"kmh":999,"road":"잘못된값"},
              {"lat":37.5500,"lng":126.9800,"kmh":50,"road":"세종대로","direction":"S"}
            ]}
        """.trimIndent()
        val list = ApprovedSpeedLimitDb.parse(sample)
        assertEquals("잘못된 kmh 는 버린다", 2, list.size)
        val hit = ApprovedSpeedLimitDb.find(list, 37.45635, 126.70525, "만수로")
        assertNotNull(hit)
        assertEquals(60, hit!!.limitKmh)
        assertEquals("NE", hit.direction)
        assertEquals(12, hit.issue)
        // 도로명이 다르면 옆 도로로 보고 적용하지 않는다
        assertNull(ApprovedSpeedLimitDb.find(list, 37.45635, 126.70525, "아나지로"))
        // 반경 150m 밖이면 적용하지 않는다
        assertNull(ApprovedSpeedLimitDb.find(list, 37.45635 + 0.002, 126.70525, "만수로"))

        // 서비스: 내 기기 제보가 없을 때 승인 DB 우선 적용
        assertTrue(svc.contains("ApprovedSpeedLimitDb.find(applicationContext, lat, lng, roadName)"))
        assertTrue(svc.contains("userOverrideKmh = override?.limitKmh ?: approved?.limitKmh ?: -1"))
        // 제보 시 방향 기록 + 정직한 상태 표출
        assertTrue(svc.contains("RoadReportPrivacyFilter.compassDirection(headingDeg)"))
        assertTrue(svc.contains("submitRoadReport(\"speed_limit\", limitKmh.toString(), lat, lng, direction)"))
        assertTrue(svc.contains("RoadReportSettings.statusSummary(applicationContext)"))

        // 빌드/펌업 파이프라인
        val script = repoFile("tools/sync_approved_road_reports.py").readText()
        assertTrue(script.contains("gh\", \"issue\", \"list\""))
        assertTrue(script.contains("\"--label\", \"road-report\", \"--label\", \"type:speed_limit\", \"--label\", \"approved\""))
        assertTrue(script.contains("approved_speed_limits.json"))
        assertFalse(Regex("""github_pat_[A-Za-z0-9_]{20,}|ghp_[A-Za-z0-9]{20,}""").containsMatchIn(script))
        val prep = repoFile("tools/prepare_release_data.sh").readText()
        assertTrue(prep.contains("tools/sync_approved_road_reports.py --best-effort"))
        val gradle = repoFile("phone/build.gradle.kts").readText()
        assertTrue(gradle.contains("ROAD_REPORT_RELAY_URL"))
        assertTrue(gradle.contains("balni.relay.url"))
        assertFalse(Regex("""https://[a-z0-9-]+\.workers\.dev""").containsMatchIn(gradle))
        // 워커도 방향 필드를 허용 목록으로만 받는다
        val worker = repoFile("workers/road-report-relay/index.js").readText()
        assertTrue(worker.contains("direction"))
        assertTrue(worker.contains("report.direction ? `- 방향: \${report.direction}` : null"))
        // 문서
        val doc = repoFile("docs/road-report-sync.md").readText()
        assertTrue(doc.contains("approved_speed_limits.json"))
        assertTrue(doc.contains("wrangler secret put GITHUB_TOKEN"))
    }

    @Test
    fun `9 개인 위치 좌표 하드코딩과 평문 비밀번호가 새 코드에 없다`() {
        val sources = listOf(
            "$phoneSrc/WalkGuidanceFilter.kt", "$phoneSrc/ArDirectionCorrection.kt",
            "$phoneSrc/ApprovedSpeedLimitDb.kt", "$phoneSrc/SettingsBackNavigator.kt", "$phoneSrc/RoadReport.kt",
            "$phoneSrc/HudStreamingService.kt", "$phoneSrc/MainActivity.kt",
            "tools/sync_approved_road_reports.py", "docs/road-report-sync.md"
        )
        for (rel in sources) {
            val t = repoFile(rel).readText()
            assertFalse("$rel 봉오대로", t.contains("봉오대로"))
            assertFalse("$rel 아나지로", t.contains("아나지로"))
        }
        assertFalse(mainXml.contains("Balni 모든 앱 공통"))
        assertFalse(detailXml.contains("Balni 모든 앱 공통"))
    }
}
