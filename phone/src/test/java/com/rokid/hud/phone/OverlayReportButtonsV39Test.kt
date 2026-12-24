package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.9 **제보 버튼 전면 지도(`navOverlay`) 노출** + 내 차종 설정 UI 레이아웃 검증.
 *
 * - `btnOverlayReportCamera`("📷 카메라 제보") · `btnOverlayReportSpeedLimit`("🚦 속도 제보")가
 *   `navOverlay` 안에 있어야 한다(기존 `ScrollView` 안의 버튼만 있어 v3.8 전면 지도에서 가려지던 문제).
 * - 기존 다이얼로그·저장 로직(`showReportMobileCameraDialog` / `showReportSpeedLimitDialog`)에 그대로 연결돼야 한다.
 * - 내 차종 Spinner(`spinnerVehicleClass`)가 설정 화면에 있어야 한다.
 */
class OverlayReportButtonsV39Test {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private fun parseXml(relative: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(repoFile(relative).readText())))
        return doc.documentElement
    }

    private fun allById(root: Element, id: String): List<Element> {
        val list = root.getElementsByTagName("*")
        val out = ArrayList<Element>()
        for (i in 0 until list.length) {
            val el = list.item(i) as Element
            if (el.getAttribute("android:id") == "@+id/$id") out.add(el)
        }
        return out
    }

    private fun allByTag(root: Element, tag: String): List<Element> {
        val list = root.getElementsByTagName(tag)
        return (0 until list.length).map { list.item(it) as Element }
    }

    @Test
    fun `전면 지도 navOverlay 안에 카메라 제보 - 속도 제보 버튼이 있어야 한다`() {
        val root = parseXml("phone/src/main/res/layout/activity_main.xml")
        val overlays = allById(root, "navOverlay")
        assertEquals(1, overlays.size)
        val overlay = overlays[0]

        val cam = allById(overlay, "btnOverlayReportCamera")
        val spd = allById(overlay, "btnOverlayReportSpeedLimit")
        assertEquals("navOverlay 안 카메라 제보 버튼", 1, cam.size)
        assertEquals("navOverlay 안 속도 제보 버튼", 1, spd.size)
        assertEquals("📷 카메라 제보", cam[0].getAttribute("android:text"))
        assertEquals("🚦 속도 제보", spd[0].getAttribute("android:text"))

        // navTopBar 안(상단 배너 바로 아래 우측)에 있어 지도·하단 바와 겹치지 않는다
        val topBar = allById(overlay, "navTopBar")[0]
        assertTrue("카메라 제보 버튼은 navTopBar 안", isDescendant(topBar, cam[0]))
        assertTrue("속도 제보 버튼은 navTopBar 안", isDescendant(topBar, spd[0]))
        // 상단 배너도 navTopBar 안에 있어야 한다
        assertTrue(isDescendant(topBar, allById(overlay, "navGuidanceBanner")[0]))
    }

    @Test
    fun `기존 ScrollView 안 보고용 버튼은 그대로 유지된다`() {
        val root = parseXml("phone/src/main/res/layout/activity_main.xml")
        val overlay = allById(root, "navOverlay")[0]
        val scrollButtons = allById(root, "btnReportCamera") + allById(root, "btnReportSpeedLimit")
        assertEquals(2, scrollButtons.size)
        // 기존 버튼은 navOverlay 바깥(ScrollView 쪽)에 남아 있다
        for (b in scrollButtons) assertTrue(!isDescendant(overlay, b))
    }

    @Test
    fun `MainActivity 는 새 버튼을 기존 제보 다이얼로그 로직에 연결한다`() {
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        // v0.72 (V072-REPORT-UI-01): 리스너는 햅틱·pending 버튼 기록 뒤 같은 다이얼로그를 연다
        val m = Regex("""btnOverlayReportCamera\.setOnClickListener\s*\{\s*v\s*->[^}]*showReportMobileCameraDialog\(\)""")
        assertTrue("카메라 제보 버튼 → showReportMobileCameraDialog 연결", m.containsMatchIn(src))
        val s = Regex("""btnOverlayReportSpeedLimit\.setOnClickListener\s*\{\s*v\s*->[^}]*showReportSpeedLimitDialog\(\)""")
        assertTrue("속도 제보 버튼 → showReportSpeedLimitDialog 연결", s.containsMatchIn(src))
        assertTrue("두 버튼 findViewById", src.contains("findViewById(R.id.btnOverlayReportCamera)"))
        assertTrue(src.contains("findViewById(R.id.btnOverlayReportSpeedLimit)"))
        assertTrue("상단 배너 findViewById", src.contains("findViewById(R.id.navGuidanceBanner)"))
    }

    @Test
    fun `설정 화면에 내 차종 선택 spinner 와 차종 라벨 안내가 있다`() {
        val root = parseXml("phone/src/main/res/layout/settings_panel_detail.xml")
        val spinners = allById(root, "spinnerVehicleClass")
        assertEquals("내 차종 Spinner", 1, spinners.size)
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(src.contains("findViewById(R.id.spinnerVehicleClass)"))
        assertTrue(src.contains("optionLabel"))
        assertTrue(src.contains("VehicleClassStore.load"))
        assertTrue(src.contains("VehicleClassStore.save"))
        // 차종 라벨이 설정 UI 코드에 그대로 들어간다
        assertEquals("친환경차 (전기·수소차 · 모델 Y)", VehicleClass.DEFAULT.optionLabel)
    }

    @Test
    fun `전면 지도 상단 배너는 서비스의 v3_9 상태를 우선순위대로 보여 준다`() {
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(src.contains("updateNavGuidanceBanner()"))
        assertTrue(src.contains("svc.indoorParkingActiveNow()"))
        assertTrue(src.contains("svc.sectionSpeedBannerText()"))
        assertTrue(src.contains("svc.tollBannerText()"))
        assertTrue(src.contains("svc.roadSignBannerText()"))
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue("진입 음성 연결", svc.contains("SectionSpeedGuide.entrySpeech("))
        assertTrue("띠링띠링 경고음", svc.contains("playOverspeedWarningChime()"))
        assertTrue("남은 거리 음성", svc.contains("sectionAnnouncer.onRemaining("))
        // v6.7 (5): 통행료 출처를 구분하는 speechWithSource 로 바뀜(기존 speech 도 유지)
        assertTrue("톨게이트 음성", svc.contains("TollFarePolicy.speechWithSource("))
        assertTrue("주차장 가드 음성 차단", svc.contains("indoorParkingGuard.shouldBlockSpeech("))
        assertTrue("turn-by-turn 콜백 전달", svc.contains("uiCallback?.onStepVoiceAnnouncement(text)"))
    }

    private fun isDescendant(ancestor: Element, node: Element): Boolean {
        var p = node.parentNode
        while (p != null) {
            if (p === ancestor) return true
            p = p.parentNode
        }
        return false
    }
}
