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
        // v0.75: 순정 내비 연동·AR 설정 항목은 전부 삭제됐다
        assertFalse(detailXml.contains("switchMirrorNav"))
        assertFalse(detailXml.contains("switchDriveArArrow"))
        // 기존 유효 설정 항목(저장 키)이 하나도 빠지지 않는다
        val mustKeep = listOf(
            "switchAutoConnectGlasses", "switchAutoExitOnArrival", "switchGlassesStandby", "switchTts",
            "switchSignalDisplay", "switchV5Extras", "switchMiniMap", "miniMapStyleGroup", "radioStrip", "radioSplit", "radioTriple",
            "mapStyleGroup", "radioMapRoad", "radioMapRouteHud",
            "switchWifiShare", "wifiInfoCard", "hotspotCard", "hotspotSsidInput", "hotspotPassInput", "btnSendHotspotToGlasses",
            "switchTurnAlert",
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
            laneTurns = "L,L,-,-", stateManeuver = "right",
            underpass = "enter", underpassName = "문학지하차도", highwayEntry = "enter", structureKind = "tunnel", structureName = "터널",
            highwayGuide = "경인고속도로 진입", highwayGuideKind = "enter", nextTurnManeuver = "left", nextTurnDistM = 150,
            tollName = "인천TG", tollFareWon = 1200, tollDistM = 400, roadSignKind = "pedestrian", roadSignText = "보행자 주의", roadSignDistM = 100,
            signalState = "green", signalRemainSec = 12, signalLabel = "직진", signalEstimated = true, signalSource = "seoul", dynamicZoom = 0.5f,
            cautionKind = "accident", cautionText = "사고다발", cautionDistM = 200, roadAlertKind = "construction", roadAlertText = "공사중", roadAlertDistM = 120,
            roadClass = "highway", roadName = "만수로",
            destName = "스타벅스", remainingDestDistM = 210
        )
        assertTrue(WalkGuidanceFilter.isWalkState(walk))
        val out = WalkGuidanceFilter.suppressVehicleOnly(walk)
        // 차단
        assertEquals(-1, out.cameraDistM); assertEquals(-1, out.cameraLimitKmh); assertFalse(out.cameraIsMobile)
        assertEquals(-1, out.sectionRemainingM); assertEquals(-1f, out.sectionAvgKmh)
        assertEquals(-1, out.schoolZoneDistM); assertEquals("", out.schoolZoneName); assertFalse(out.inSchoolZone)
        assertEquals("", out.laneTurns); assertEquals("", out.stateManeuver)
        assertEquals("", out.underpass); assertEquals("", out.highwayEntry); assertEquals("", out.structureKind); assertEquals("", out.highwayGuide)
        assertEquals("", out.nextTurnManeuver); assertEquals(-1, out.nextTurnDistM)
        assertEquals("", out.tollName); assertEquals(-1, out.tollDistM); assertEquals("", out.roadSignKind); assertEquals("", out.signalState)
        assertEquals(0f, out.dynamicZoom); assertEquals("", out.cautionKind); assertEquals("", out.roadAlertKind); assertEquals("", out.roadClass)
        // 도보 안내는 유지(안내 문구·회전 방향은 StepMessage 로 따로 가므로 StateMessage 의 목적지가 남는다)
        assertEquals("스타벅스", out.destName)
        assertEquals(210, out.remainingDestDistM)
        assertEquals("walking", out.travelMode)
        assertEquals(45.0, out.distToNextStep, 0.001)
        // 차량 모드는 그대로
        val drive = walk.copy(travelMode = "driving", iconMode = "driving")
        assertFalse(WalkGuidanceFilter.isWalkState(drive))
        assertEquals(drive, WalkGuidanceFilter.suppressVehicleOnly(drive))
        // 서비스의 실제 길안내·모의주행 두 경로 모두 필터를 거친다
        assertTrue(svc.contains(".let { WalkGuidanceFilter.suppressVehicleOnly(it) }"))
        assertTrue(svc.contains("return WalkGuidanceFilter.suppressVehicleOnly(StateMessage("))
        assertTrue(svc.contains("WalkGuidanceFilter.suppressVehicleOnly(\n            StateMessage(outLat"))
    }

    // ── 5. AR 화살표 60m 임박 전환 + 방식 비교 ───────────────────────────────

    private fun northOf(lat: Double, lng: Double, northM: Double, eastM: Double = 0.0): Pair<Double, Double> =
        Pair(lat + northM / 110_540.0, lng + eastM / (111_320.0 * cos(Math.toRadians(lat))))

    @Test
    fun `7 v0_75 순정 내비 연동은 흔적 없이 삭제됐다`() {
        // 순정 내비 연동 잔여물 0
        for (forbidden in listOf("MirrorNav", "mirrorMode", "HudNotificationListenerService", "NotificationListenerService",
            "btnOpenNativeNav", "releaseAudioForMirror", "ExternalNavNotificationParser", "PreferredMirrorApp")) {
            assertFalse("MainActivity 잔여물 $forbidden", main.contains(forbidden))
            assertFalse("HudStreamingService 잔여물 $forbidden", svc.contains(forbidden))
        }
        assertFalse("Manifest 리스너 서비스 삭제", manifest.contains("HudNotificationListenerService"))
        assertFalse("Manifest 알림 리스너 인텐트 삭제", manifest.contains("android.service.notification.NotificationListenerService"))
        assertFalse("Manifest 순정 앱 package 가시성 삭제", manifest.contains("com.nhn.android.nmap"))
        assertFalse("설정 XML 미러 스위치 삭제", detailXml.contains("switchMirrorNav"))
        // 유지: 공개 자료 기반 차선·공공 API 는 그대로
        assertTrue("ODsay 유지", repoFile("$phoneSrc/OdsayTransitClient.kt").exists())
        assertTrue("lanePublic 유지", svc.contains("lanePublic"))
    }

    // ── 8. AR 차선 가이드 삭제 ────────────────────────────────────────────────

    @Test
    fun `8 v0_75 AR 안내 전체 삭제 — 정책·렌더러·설정 잔여물이 없다`() {
        assertFalse(glassesView.contains("drawDriveArOverlay"))
        assertFalse(glassesView.contains("drawWalkArOverlay"))
        assertFalse(glassesView.contains("drawDriveTurnChevrons"))
        assertFalse(glassesView.contains("drawDriveArRail"))
        assertFalse(main.contains("switchDriveArArrow"))
        assertFalse(main.contains("DriveArArrowPolicy"))
        assertFalse(svc.contains("DriveArArrowPolicy"))
        assertFalse(svc.contains("WalkArArrowPolicy"))
        assertFalse(svc.contains("applyArDirectionOverride"))
        assertFalse(svc.contains("walkArActive ="))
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
            "$phoneSrc/WalkGuidanceFilter.kt",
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
