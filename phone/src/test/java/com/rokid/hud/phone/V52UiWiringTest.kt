package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 UI·배선 회귀 테스트 (레이아웃 XML + 소스 계약).
 *
 *  #1 모의주행 중지 버튼 · #2 차량 화살표 회전 · #3 버튼 높이 통일 · #4 ROKID 연결 ·
 *  #5 마일·피트 삭제 · #6 길안내 중 폰 제보 버튼 · #7 북쪽 고정 · #8 안경테 음성 제보 ·
 *  #9 헤더 배터리 · #11 출발 요약 생략 · #13 전 카테고리 · #14 방향 통일 ·
 *  #17 API 키 보기/복사 · #18 익명 제보 설정 UI
 */
class V52UiWiringTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val mainXml by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val apiXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }

    @Test
    fun `1 모의주행 중지 버튼이 내비 오버레이에 있고 모의주행 중에만 보인다`() {
        assertTrue(mainXml.contains("android:id=\"@+id/btnOverlayDemoStop\""))
        assertTrue(mainXml.contains("android:text=\"■ 모의주행 중지\""))
        assertTrue(main.contains("btnOverlayDemoStop?.setOnClickListener"))
        assertTrue(main.contains("stopNavigationDemo(announce = true)"))
        // 모의주행 시작 → 보이기, 종료·일반 안내 → 숨기기
        assertTrue(main.contains("btnOverlayDemoStop?.visibility = View.VISIBLE"))
        assertTrue(main.contains("btnOverlayDemoStop?.visibility = if (demoRunning) View.VISIBLE else View.GONE"))
        assertTrue(main.contains("btnOverlayDemoStop?.visibility = View.GONE"))
    }

    @Test
    fun `2 폰 지도 차량 화살표가 진행 방위에 맞춰 실시간 회전한다`() {
        // v5.9 (3·4): 지도 Heading-Up 탄력 회전 + 마커 회전을 지도 회전각에 맞춰 화살표가 늘 진행 방향을 가리킨다.
        // v0.76 (MYCAR-ARROW-HEADING-01): 길안내 진행 방향(경로 접선)과의 차이만큼 화살표를 더 돌린다.
        assertTrue(main.contains("HeadingUpPolicy.elasticMapRotationDeg("))
        assertTrue(main.contains("HeadingUpPolicy.markerRotationDegForMap(navMapOrientationDeg) - phoneArrowAngleDeg).toFloat()"))
        assertTrue(main.contains("MyCarArrowPolicy.arrowAngleDeg("))
        assertTrue(main.contains("service?.selfArrowHeadingDeg("))
        // 예전처럼 0f 로 고정되지 않는다
        assertFalse(main.contains("m.rotation = 0f\n                    m.setVisible(true)"))
    }

    @Test
    fun `3 길안내 시작과 모의주행 버튼 높이 패딩 정렬이 같다`() {
        val nav = Regex("""android:id="@\+id/btnNavigate"[\s\S]{0,400}?android:layout_height="(\d+)dp"""").find(mainXml)!!.groupValues[1]
        val demo = Regex("""android:id="@\+id/btnDemoTest"[\s\S]{0,400}?android:layout_height="(\d+)dp"""").find(mainXml)!!.groupValues[1]
        assertEquals("48", nav)
        assertEquals(nav, demo)
        val navBlock = mainXml.substring(mainXml.indexOf("android:id=\"@+id/btnNavigate\""), mainXml.indexOf("android:id=\"@+id/btnDemoTest\""))
        val demoBlock = mainXml.substring(mainXml.indexOf("android:id=\"@+id/btnDemoTest\""), mainXml.indexOf("android:id=\"@+id/btnDemoTest\"") + 800)
        for (part in listOf("android:textSize=\"14sp\"", "android:gravity=\"center\"", "android:paddingStart=\"6dp\"", "android:paddingEnd=\"6dp\"", "android:insetTop=\"0dp\"", "android:insetBottom=\"0dp\"")) {
            assertTrue("길안내 시작: $part", navBlock.contains(part))
            assertTrue("모의주행: $part", demoBlock.contains(part))
        }
    }

    @Test
    fun `4 스트리밍 ON OFF 문구가 ROKID 연결로 바뀌고 자동 해제 방지 동작은 유지된다`() {
        val policy = repoFile("phone/src/main/java/com/rokid/hud/phone/StreamingNavPolicy.kt").readText()
        assertTrue(policy.contains("🔗 ROKID 연결\""))
        assertTrue(policy.contains("🔗 ROKID 연결 중…"))
        assertTrue(policy.contains("🔗 ROKID 연결됨"))
        assertFalse("사용자 문구에 스트리밍 ON/OFF 제거", policy.contains("📡 스트리밍"))
        assertTrue(mainXml.contains("android:text=\"🔗 ROKID 연결\""))
        assertFalse(mainXml.contains("스트리밍 OFF"))
        // 상태 기계(자동 해제 방지)는 그대로
        assertTrue(policy.contains("enum class State") || policy.contains("enum class State {"))
    }

    @Test
    fun `5 마일 피트 설정이 레이아웃에서 사라지고 항상 km m 로 동작한다`() {
        assertFalse(detailXml.contains("switchUnits"))
        assertFalse(detailXml.contains("마일·피트"))
        assertTrue(main.contains("private fun isImperial(): Boolean = false"))
        assertTrue(main.contains("useImperial = false"))
        // 안경도 useImperial=false 고정
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("useImperial = false"))
    }

    @Test
    fun `6 길안내 중 폰 제보 버튼이 상단 바 첫 줄에 있고 서비스가 없어도 반영된다`() {
        // 제보 줄이 navTopBar 의 첫 자식(안내 문구보다 위) — 항상 보이고 터치 영역 44dp
        val topBarStart = mainXml.indexOf("android:id=\"@+id/navTopBar\"")
        val reportRowPos = mainXml.indexOf("android:id=\"@+id/navOverlayReportRow\"")
        val instructionPos = mainXml.indexOf("android:id=\"@+id/navInstructionText\"")
        assertTrue("제보 줄이 navTopBar 안", reportRowPos > topBarStart)
        assertTrue("제보 줄이 안내 문구보다 위", reportRowPos < instructionPos)
        val reportBlock = mainXml.substring(reportRowPos, instructionPos)
        assertEquals(3, Regex("""android:layout_height="44dp"""").findAll(reportBlock).count())
        // navTopBar 는 자식 클립을 풀고 위로 띄운다
        assertTrue(mainXml.contains("android:clipChildren=\"false\""))
        assertTrue(mainXml.contains("android:clipToPadding=\"false\""))
        // 리스너 3개 연결 + 표시 시 맨 위로
        // v0.72 (V072-REPORT-UI-01): 누름 확인(햅틱·버튼 색/문구) 후 같은 다이얼로그로 연결
        assertTrue(main.contains("btnOverlayReportCamera.setOnClickListener { v ->"))
        assertTrue(main.contains("pendingCameraReportButton = v as? Button"))
        assertTrue(main.contains("showReportMobileCameraDialog()"))
        assertTrue(main.contains("btnOverlayReportSpeedLimit.setOnClickListener { v ->"))
        assertTrue(main.contains("pendingSpeedReportButton = v as? Button"))
        assertTrue(main.contains("showReportSpeedLimitDialog()"))
        assertTrue(main.contains("btnOverlayVoiceReport.setOnClickListener { v -> startVoiceFieldReportFromUi(v as? Button) }"))
        assertTrue(main.contains("findViewById<View>(R.id.navOverlayReportRow)?.bringToFront()"))
        // 서비스가 일시적으로 없어도 Activity 위치·저장소로 제보(예전엔 '먼저 스트리밍을 시작하세요' 로 막혔다)
        assertFalse(main.contains("fun showReportSpeedLimitDialog() {\n        val svc = service\n        if (svc == null)"))
        assertFalse(main.contains("fun showReportMobileCameraDialog() {\n        val svc = service\n        if (svc == null)"))
        assertTrue(main.contains("currentReportLocation()"))
        assertTrue(main.contains("SpeedLimitOverridePrefs.get(applicationContext).add(lat2, lng2, kmh, roadName = road)"))
        assertTrue(main.contains("MobileCameraStore(java.io.File(filesDir, MobileCameraStore.FILE_NAME)).add("))
    }

    @Test
    fun `7 폰 지도 방향은 항상 북쪽 고정이다`() {
        assertTrue(main.contains("navMapOrientationDeg = 0.0"))
        assertTrue(main.contains("navMapView.setMapOrientation(0f)"))
        // v5.9 (3): 탄력 Heading-Up 회전 틱
        assertTrue(main.contains("navMapOrientationDeg = com.rokid.hud.shared.guide.HeadingUpPolicy.elasticMapRotationDeg("))
        // Heading-Up 회전 틱은 더 이상 지도를 돌리지 않는다
        assertFalse(main.contains("stepMapRotationDeg(\n                    navMapOrientationDeg"))
    }

    @Test
    fun `8 안경테 원터치 음성 제보 경로가 안경과 폰에 연결돼 있다`() {
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(act.contains("btClient.sendHudAction(ACTION_VOICE_REPORT)"))
        assertTrue(bt.contains("if (action == \"voice_report_trigger\" || action == \"voice_report_text\" || action == \"voice_cancel\") markUserVoiceTap()"))
        assertTrue(svc.contains("\"voice_report_trigger\" -> startVoiceFieldReport()"))
        assertTrue(svc.contains("private fun initVoiceFieldReporter()"))
        assertTrue(svc.contains("fun startVoiceFieldReport()"))
        // 폰 리스너: 음성 인식 결과 → 파서 → 실행 → 안내
        assertTrue(svc.contains("VoiceFieldReportParser.parse("))
        assertTrue(svc.contains("private fun executeFieldReport(cmd: FieldReportCommand): String?"))
        // 마이크 권한 확인·재시도 안내(권한이 없으면 조용히 죽지 않고 문구를 남긴다)
        assertTrue(svc.contains("RECORD_AUDIO"))
    }

    @Test
    fun `9 헤더에 안경 배터리 칩이 있고 미수신이면 빈 값으로 표시한다`() {
        assertTrue(mainXml.contains("android:id=\"@+id/headerBatteryText\""))
        assertTrue(mainXml.contains("android:text=\"🔋 --%\""))
        assertTrue(main.contains("headerBatteryText?.text = if (glassesBatteryPct in 0..100) \"🔋 \${glassesBatteryPct}%\" else \"🔋 --%\""))
        assertTrue(main.contains("override fun onGlassesBattery(batteryPct: Int)"))
    }

    @Test
    fun `13 전 카테고리 음성 명령이 실행부에 연결돼 있다`() {
        for (branch in listOf(
            "is FieldReportCommand.SetElderlyZone ->", "is FieldReportCommand.SetRoadAlert ->",
            "is FieldReportCommand.ReportFixedCamera ->", "is FieldReportCommand.CorrectLanePattern ->",
            "is FieldReportCommand.SetSchoolZone ->", "is FieldReportCommand.SetSpeedLimit ->",
            "is FieldReportCommand.ReportMobileCamera ->"
        )) {
            assertTrue(branch, svc.contains(branch))
        }
        assertTrue(svc.contains("roadAlertStore.add(kind, p.first, p.second)"))
        assertTrue(svc.contains("roadAlertStore.removeNear(kind, p.first, p.second)"))
        assertTrue(svc.contains("UserLaneOverridePrefs.get(applicationContext)\n                            .addPattern("))
        assertTrue(svc.contains("공사중으로 등록했습니다. 안경에 공사 그림을 표시합니다."))
    }

    @Test
    fun `14 방향 통일 - 세 곳의 State 메시지 모두 stateManeuver 와 도로 알림을 싣는다`() {
        assertEquals(2, Regex("""stateManeuver = stateManeuver,""").findAll(svc).count())
        assertEquals(2, Regex("""roadAlertKind = roadAlert\?\.first\?\.kind\.orEmpty\(\),""").findAll(svc).count())
        // v6.0 P0-4: stateManeuver 는 탄력 거리 게이트를 거쳐 straight/회전으로 결정된다
        assertTrue(svc.contains("val stateManeuver = if (driving) com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay("))
        // v0.71 (HUD-01): 원본 길안내(현재 스텝 = 음성·하단 안내 SSOT)를 기준으로 rawManeuver 를 계산한다
        // v0.76 (CENTER-CLEAR-TURN-01): 회전을 지나면 다음 회전 방향으로 대체하는 분기가 들어 있다
        assertTrue(svc.contains("nav?.currentManeuver.orEmpty(),"))
        assertTrue(svc.contains("navigationManager?.currentManeuver.orEmpty(),"))
        assertTrue(svc.contains("val rawManeuver = if (driving) {"))
        assertTrue(svc.contains("com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction("))
        assertEquals(2, Regex("""val rawManeuver = if \(driving\) \{""").findAll(svc).count())
        assertTrue(svc.contains("stateManeuver = if (demoDriving) com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay("))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("stateManeuver"))
    }

    @Test
    fun `17 API 키 입력 칸 전부에 보기 숨기기와 복사 버튼이 있고 펌업 비밀번호에는 없다`() {
        val keys = listOf("etTmapKey", "etOdsayKey", "etGoogleKey", "etNaverId", "etNaverSecret", "etDataGoKrKey",
            "etSeoulSubwayKey", "etSeoulTDataKey", "etSeoulSignalItstId", "etPoliceSignalKey")
        for (k in keys) {
            assertTrue("보기 버튼 $k", apiXml.contains("android:id=\"@+id/btnToggle_$k\""))
            assertTrue("복사 버튼 $k", apiXml.contains("android:id=\"@+id/btnCopy_$k\""))
        }
        assertTrue(main.contains("private fun wireApiKeyRevealAndCopy()"))
        assertTrue(main.contains("PasswordTransformationMethod.getInstance()"))
        assertTrue(main.contains("toggle.text = \"👁️ 보기\""))
        assertTrue(main.contains("toggle.text = \"👁️ 숨기기\""))
        assertTrue(main.contains("copyToClipboard(name, value)"))
        assertTrue(main.contains("Toast.makeText(this, \"복사됐어요\""))
        // 신호등 키도 이 목록에 있다
        assertTrue(main.contains("etSeoulTDataKey to \"etSeoulTDataKey\""))
        assertTrue(main.contains("etPoliceSignalKey to \"etPoliceSignalKey\""))
        // 자동 펌업 스위치 유지(기본 ON), '모든 Balni 앱 공통' 문구 없음, 펌업 비밀번호 보기/복사 없음
        assertTrue(repoFile("phone/src/main/res/layout/settings_panel_update.xml").readText().contains("switchAutoGlassesUpdate"))
        assertFalse(detailXml.contains("모든 Balni 앱 공통"))
        val updateXml = repoFile("phone/src/main/res/layout/settings_panel_update.xml").readText()
        assertFalse(updateXml.contains("btnToggle_etUpdatePassword"))
        assertFalse(updateXml.contains("btnCopy_etUpdatePassword"))
        // v6.0 R7-02: 실비번 리터럴을 테스트에 남기지 않는다(코드포인트로 구성해 검사)
        val pw = listOf(0x30, 0x35, 0x31, 0x33).map { it.toChar() }.joinToString("")
        assertFalse("평문 비밀번호 노출 금지", updateXml.contains(pw))
        assertFalse(svc.contains("\"$pw\"") || svc.contains("'$pw'"))
    }

    @Test
    fun `18 익명 도로 제보 설정 UI 가 세부 설정에 연결돼 있다`() {
        assertTrue(detailXml.contains("android:id=\"@+id/switchRoadReportShare\""))
        assertTrue(detailXml.contains("android:id=\"@+id/etRoadReportRelayUrl\""))
        assertTrue(detailXml.contains("android:id=\"@+id/btnSaveRoadReportSettings\""))
        assertTrue(main.contains("private fun setupRoadReportSettingsUi()"))
        assertTrue(main.contains("RoadReportSettings.setShareEnabled(this, sw.isChecked)"))
        assertTrue(main.contains("RoadReportSettings.setRelayUrl(this, url)"))
        assertTrue(main.contains("RoadReportUploader.isAllowedRelayUrl(url)"))
        // 중계 URL 기본값은 빈 문자열(가짜 URL 없음)
        assertTrue(main.contains("etRoadReportRelayUrl?.setText(RoadReportSettings.relayUrl(this))"))
        // RelayUrl 기본값은 빈 문자열 — RoadReportSettings 소스에서 기본값 "" 확인
        val settings = repoFile("phone/src/main/java/com/rokid/hud/phone/RoadReport.kt").readText()
        assertTrue(settings.contains("getString(KEY_URL, \"\").orEmpty().trim()"))
        assertTrue(settings.contains("getBoolean(KEY_SHARE, false)"))
    }
}
