package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.FileInputStream
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v4.4 **심플 메인 UI · ⚙️ 드롭다운 설정 · DB 보호구역 코드 수정 · 안전장치** 검증.
 */
class V44SimpleUiAndDbTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private fun layout(name: String): String = repoFile("phone/src/main/res/layout/$name").readText()

    private fun parseXml(relative: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(repoFile(relative).readText())))
        return doc.documentElement
    }

    private fun idsIn(root: Element): Set<String> {
        val out = HashSet<String>()
        val list = root.getElementsByTagName("*")
        for (i in 0 until list.length) {
            val el = list.item(i) as Element
            val id = el.getAttribute("android:id")
            if (id.startsWith("@+id/")) out.add(id.removePrefix("@+id/"))
        }
        return out
    }

    @Test
    fun `메인 화면은 검색창 · 집-회사 · 이동수단 · 지도 · 길안내만 남기고 설정을 설정 패널로 옮겼다`() {
        val mainIds = idsIn(parseXml("phone/src/main/res/layout/activity_main.xml"))
        // 메인에 남는 것
        for (id in listOf("searchInput", "btnSearch", "cardHomeShortcut", "cardWorkShortcut", "travelModeGroup",
            "radioModeDriving", "radioModeWalking", "radioModeTransit", "routeCard", "btnNavigate", "btnDemoTest",
            "btnShowSaved", "btnShowRecent", "searchResults", "navMapView", "navOverlay", "btnSettings", "mainRoot")) {
            assertTrue("메인의 $id", id in mainIds)
        }
        // 메인에서 설정 패널로 옮긴 것 — 메인에는 없어야 한다
        // v4.5: 스트리밍 버튼(btnStart)은 설정 창 밖 메인 헤더로 되돌아왔다(V45StreamingNavFlowTest 에서 별도 검증).
        for (id in listOf("etTmapKey", "spinnerRoutingProvider", "btnSaveApiKeys", "switchTts", "switchArAnimation",
            "switchArTurnOnly", "switchCameraArAssist", "switchDriveArArrow", "switchWalkArArrow", "spinnerVehicleClass",
            "spinnerOverspeedTolerance", "btnScanGlasses", "btnUpdateGlassesApp", "btnUpdateCheck",
            "btnGlassesFirmware", "switchAutoGlassesUpdate", "btnBuyMeACoffee", "btnPrefRecommended", "btnSaveHome")) {
            assertFalse("$id 는 메인이 아니라 설정 패널에 있어야 한다", id in mainIds)
        }
        // 전면 지도는 메인 루트의 배경 — 내비 전용 오버레이 안에 갇혀 있지 않다
        val main = layout("activity_main.xml")
        val firstMap = main.indexOf("@+id/navMapView")
        val mainRoot = main.indexOf("@+id/mainRoot")
        val navOverlay = main.indexOf("@+id/navOverlay")
        assertTrue(firstMap in 0 until mainRoot && mainRoot < navOverlay)
        assertTrue("메인 위에 겹쳐 뜨는 시트", main.contains("@+id/mainSheet"))
    }

    @Test
    fun `설정 패널 4개 - API 입력 · 세부 설정 · 펌업 · 후원하기로 나누고 ID 를 모두 보존한다`() {
        val detail = idsIn(parseXml("phone/src/main/res/layout/settings_panel_detail.xml"))
        val api = idsIn(parseXml("phone/src/main/res/layout/settings_panel_api.xml"))
        val update = idsIn(parseXml("phone/src/main/res/layout/settings_panel_update.xml"))
        val support = idsIn(parseXml("phone/src/main/res/layout/settings_panel_support.xml"))

        for (id in listOf("switchTts", "switchWalkArArrow", "switchDriveArArrow", "switchCameraArAssist", "switchArTurnOnly",
            "switchArAnimation", "spinnerVehicleClass", "spinnerOverspeedTolerance", "seekHudOffset", "spinnerFuelKind",
            "btnEditHomeWork", "btnReportHistory", "btnCrashLog", "crashSummaryText", "btnPrefRecommended",
            "btnPrefFrequent", "btnSaveHome", "btnSaveWork", "spinnerCacheSize", "btnClearCache")) {
            assertTrue("세부 설정의 $id", id in detail)
        }
        for (id in listOf("etTmapKey", "etOdsayKey", "etGoogleKey", "etNaverId", "etNaverSecret", "etDataGoKrKey",
            "etSeoulSubwayKey", "etSponsorUrl", "btnSaveApiKeys", "spinnerRoutingProvider")) {
            assertTrue("API 입력의 $id", id in api)
        }
        for (id in listOf("streamingStatusText", "btnScanGlasses", "btnUpdateGlassesApp", "glassesStatusBar", "locationStatusBar",
            "updateStatusText", "glassesVersionText", "btnUpdateCheck", "btnGlassesFirmware", "switchAutoGlassesUpdate")) {
            assertTrue("펌업의 $id", id in update)
        }
        assertTrue("후원하기의 btnBuyMeACoffee", "btnBuyMeACoffee" in support)

        // 메인 + 설정 패널 + 팝업의 모든 ID — v4.3 까지 쓰던 모든 ID 가 보존됐다
        val all = HashSet<String>()
        for (name in listOf("activity_main.xml", "settings_panel_detail.xml", "settings_panel_api.xml",
            "settings_panel_update.xml", "settings_panel_support.xml", "popup_settings_menu.xml")) {
            all.addAll(idsIn(parseXml("phone/src/main/res/layout/$name")))
        }
        for (id in listOf("menuDetail", "menuApi", "menuUpdate", "menuSupport", "panelDetail", "panelApi",
            "panelUpdate", "panelSupport", "settingsOverlay", "settingsScroll", "btnSettingsBack",
            "tabDetail", "tabApi", "tabUpdate", "tabSupport")) {
            assertTrue("v4.4 새 ID $id", id in all)
        }
    }

    @Test
    fun `⚙️ 드롭다운 - 카카오톡 스타일 둥근 흰색 4줄 팝업을 부동산 v1_17 과 같은 방식으로 띄운다`() {
        val popup = parseXml("phone/src/main/res/layout/popup_settings_menu.xml")
        val items = ArrayList<String>()
        val list = popup.getElementsByTagName("TextView")
        for (i in 0 until list.length) {
            val el = list.item(i) as Element
            items.add(el.getAttribute("android:id").removePrefix("@+id/"))
            assertEquals("@style/PopupMenuItem", el.getAttribute("style"))
        }
        assertEquals(listOf("menuDetail", "menuApi", "menuUpdate", "menuSupport"), items)
        assertTrue(popup.getAttribute("android:background") == "@drawable/bg_popup_menu")

        val bg = repoFile("phone/src/main/res/drawable/bg_popup_menu.xml").readText()
        assertTrue("둥근 흰색", bg.contains("#FFFFFFFF") && bg.contains("16dp"))
        val styles = repoFile("phone/src/main/res/values/themes.xml").readText()
        assertTrue("50dp 항목", styles.contains("PopupMenuItem") && styles.contains("50dp"))
        val strings = repoFile("phone/src/main/res/values/strings.xml").readText()
        for (label in listOf("⚙️ 세부 설정", "🔑 API 입력", "🔄 펌업 (업데이트)", "☕ 후원하기")) {
            assertTrue("팝업 문구 $label", strings.contains(label))
        }

        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        // 부동산 v1.17 과 같은 카카오톡 스타일: PopupWindow(220dp·투명 바탕·elevation 12dp·showAsDropDown 6dp)
        assertTrue(src.contains("R.layout.popup_settings_menu"))
        assertTrue(src.contains("val popupWidth = (220 * density).toInt()"))
        assertTrue(src.contains("popup.elevation = 12f * density"))
        assertTrue(src.contains("popup.showAsDropDown(btnSettings, xOffset, (6 * density).toInt())"))
        assertTrue(src.contains("ColorDrawable(Color.TRANSPARENT)"))
        for (menu in listOf("menuDetail", "menuApi", "menuUpdate", "menuSupport")) {
            assertTrue("$menu 클릭 연결", src.contains("R.id.$menu"))
        }
        for (panel in listOf("PANEL_DETAIL", "PANEL_API", "PANEL_UPDATE", "PANEL_SUPPORT")) {
            assertTrue("$panel 상수", src.contains("const val $panel"))
        }
        assertTrue(src.contains("override fun onBackPressed()"))
        assertTrue(src.contains("closeSettings()"))
        // 설정을 열 때 위치 줄·충전소 등 기존 로직은 그대로 findViewById 로 찾는다
        assertTrue(src.contains("findViewById(R.id.switchTts)"))
        assertTrue(src.contains("findViewById(R.id.etTmapKey)"))
    }

    @Test
    fun `기존 데이터 보존 - API 키 암호화 저장소 · 집-회사 · 제보 저장소 이름을 바꾸지 않는다`() {
        val prefs = repoFile("phone/src/main/java/com/rokid/hud/phone/RouteApiSettings.kt").readText()
        assertTrue(prefs.contains("rokid_route_api_prefs_secure"))
        assertTrue(prefs.contains("rokid_route_api_prefs\""))
        val app = repoFile("phone/src/main/java/com/rokid/hud/phone/HudApplication.kt").readText()
        assertTrue("자체 크래시 기록기 설치", app.contains("CrashRecorder.install(this)"))
        val store = repoFile("phone/src/main/java/com/rokid/hud/phone/MobileCameraStore.kt").readText()
        assertTrue(store.contains("\"mobile_camera_reports.json\""))
    }

    @Test
    fun `안정성 - onTimeout 안전 종료 · START_NOT_STICKY · 백그라운드 시작 예외 방어 · 오디오 모드 복원`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue("onTimeout 재정의", svc.contains("override fun onTimeout(startId: Int, fgsType: Int)"))
        assertTrue(svc.contains("disconnectAndStop()"))
        assertTrue("START_NOT_STICKY", svc.contains("return START_NOT_STICKY"))
        assertFalse("START_STICKY 로 되돌아가지 않는다", svc.contains("return START_STICKY"))
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue("서비스 시작 예외 방어", src.contains("try {\n            ContextCompat.startForegroundService(this, intent)"))
        val audio = repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText()
        // v6.0 A6-01: 통화(MODE_IN_CALL)·벨소리 모드를 덮지 않고 MODE_IN_COMMUNICATION 만 복원한다
        assertTrue("남아 있는 통화 모드 복원", audio.contains("if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION)"))
    }

    @Test
    fun `보호구역 코드 수정 - 원천 2=어린이 · 1=노인, 내장 DB 도 어린이 보호구역이 훨씬 많다`() {
        assertEquals(SpeedCamera.PROTECTED_CHILD, KoreaSpeedCameraDb.protectedZoneFromSourceCode(2))
        assertEquals(SpeedCamera.PROTECTED_ELDERLY, KoreaSpeedCameraDb.protectedZoneFromSourceCode(1))
        assertEquals(SpeedCamera.PROTECTED_NONE, KoreaSpeedCameraDb.protectedZoneFromSourceCode(99))
        assertEquals(SpeedCamera.PROTECTED_NONE, KoreaSpeedCameraDb.protectedZoneFromSourceCode(0))

        val f = listOf(File("src/main/assets/kr_speed_cameras.bin.gz"),
            File("phone/src/main/assets/kr_speed_cameras.bin.gz")).first { it.exists() }
        val db = FileInputStream(f).use { KoreaSpeedCameraDb.parse(it) }
        val nearIncheon = db.getCamerasNear(37.4563, 126.7052, 1500.0)
        val child = nearIncheon.count { it.protectedZone == SpeedCamera.PROTECTED_CHILD }
        val elderly = nearIncheon.count { it.protectedZone == SpeedCamera.PROTECTED_ELDERLY }
        assertTrue("인천시청 주변 어린이보호구역 카메라 $child", child > elderly)
        assertTrue("어린이보호구역 카메라가 있어야 한다", child >= 10)
        // 원천에서 '어린이보호구역' 문구가 있던 37.4522201, 126.6958667 은 어린이보호구역이어야 한다
        val sample = db.getCamerasNear(37.4522201, 126.6958667, 30.0)
            .firstOrNull { kotlin.math.abs(it.lat - 37.4522201) < 1e-5 && kotlin.math.abs(it.lng - 126.6958667) < 1e-5 }
        assertTrue("샘플 카메라 존재", sample != null)
        assertEquals(SpeedCamera.PROTECTED_CHILD, sample!!.protectedZone)
        // API 클라이언트도 같은 매핑을 쓴다
        val api = repoFile("phone/src/main/java/com/rokid/hud/phone/KoreaTrafficCameraApiClient.kt").readText()
        assertTrue(api.contains("KoreaSpeedCameraDb.protectedZoneFromSourceCode(prt)"))
    }

    @Test
    fun `CrashRecorder - 예외를 시각·스레드·스택 한 건으로 남기고 오래된 기록부터 잘라낸다`() {
        val t = IllegalStateException("테스트 오류").apply {
            stackTrace = arrayOf(StackTraceElement("TestMain", "run", "TestMain.kt", 42))
        }
        val entry = CrashRecorder.formatEntry(1_700_000_000_000L, "main", t)
        assertTrue(entry.startsWith("═══ "))
        assertTrue(entry.contains("thread=main"))
        assertTrue(entry.contains("IllegalStateException: 테스트 오류"))
        assertTrue(entry.contains("TestMain"))
        assertTrue(entry.contains("\tat "))

        val many = (1..20).joinToString("") { CrashRecorder.formatEntry(1_700_000_000_000L + it * 1000L, "main", t) }
        val trimmed = CrashRecorder.trimToMax(many, 1200)
        assertTrue("크기 제한 ${trimmed.toByteArray().size}", trimmed.toByteArray().size <= 1200)
        assertTrue("기록 경계에서 자른다", trimmed.startsWith("═══ "))
        assertTrue("최신 기록이 남는다", trimmed.contains("thread=main"))
        assertTrue(CrashRecorder.trimToMax("짧은 글", 1200) == "짧은 글")

        assertEquals("최근 오류 기록 없음", CrashRecorder.summaryOf(""))
        val sum = CrashRecorder.summaryOf(many)
        assertTrue(sum, sum.startsWith("최근 오류 20건"))
        assertTrue(sum.contains("IllegalStateException"))
    }
}
