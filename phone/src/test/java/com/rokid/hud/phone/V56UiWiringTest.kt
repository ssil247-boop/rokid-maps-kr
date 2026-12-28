package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.6 UI·배선 계약 테스트 (레이아웃 XML + 소스 계약 + 프로토콜).
 *
 *  - 세부 설정: `연동 모드 미니맵 ON/OFF` · `연동 모드 분기 박스 ON/OFF` · `도착 시 자동 종료 ON/OFF` (모두 기본 ON)
 *  - 연동 HUD: Heading-Up 미니맵 · 교차로/고속도로 분기 상세 박스 · 자동 종료 5초 카운트다운 배너/종료 신호
 *  - 트리거: 자체 내비 도착 이벤트 · 순정 알림 도착 문구 · 도착 문구 뒤 알림 제거
 *  - **절대 금지**: AccessibilityService · 비공식 화면 크롤링 · 타사 앱 강제 종료(force-stop/killBackgroundProcesses) 없음
 *  - 기존 v5.5 기능·원칙 보존 (버전 54 / "5.6")
 */
class V56UiWiringTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private fun repoFileOrNull(rel: String): java.io.File? {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        return null
    }

    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val exitPolicy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/AutoExitOnArrivalPolicy.kt").readText() }
    private val manifest by lazy { repoFile("phone/src/main/AndroidManifest.xml").readText() }
    private val glassesManifest by lazy { repoFile("glasses/src/main/AndroidManifest.xml").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }
    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val hudPolicy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val hudActivity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }

    // ── 1. 세부 설정 스위치 3개 (모두 기본 ON) ──────────────────────────────

    @Test
    fun `v0_75 연동 미니맵·분기 박스 스위치는 삭제되고 도착 시 자동 종료 스위치는 남는다`() {
        assertFalse(detailXml.contains("switchMirrorMiniMap"))
        assertFalse(detailXml.contains("switchMirrorJunctionBox"))
        assertFalse(detailXml.contains("연동 모드 미니맵 ON/OFF"))
        assertFalse(detailXml.contains("연동 모드 분기 박스 ON/OFF"))
        assertTrue(detailXml.contains("android:id=\"@+id/switchAutoExitOnArrival\""))
        // v6.4: 라벨을 `도착/종료 시 자동 종료 ON/OFF` 로 확장(도착 요약 뒤 + 취소·중지 시 자동 종료)
        assertTrue(detailXml.contains("도착/종료 시 자동 종료 ON/OFF"))
        val idx = detailXml.indexOf("@+id/switchAutoExitOnArrival")
        assertTrue("도착 시 자동 종료 기본 checked=true", detailXml.substring(idx, idx + 400).contains("android:checked=\"true\""))
        // 자동 종료 스위치는 안경 설정 카드 안
        val glassesCard = detailXml.indexOf("android:text=\"안경 설정\"")
        val mapCard = detailXml.indexOf("android:text=\"지도/안내\"")
        assertTrue(glassesCard in 0 until idx && idx < mapCard)
    }

    @Test
    fun `v0_75 연동 미니맵·분기 박스 배선은 삭제되고 도착 시 자동 종료 배선은 남는다`() {
        for (gone in listOf("switchMirrorMiniMap", "switchMirrorJunctionBox", "MirrorMiniMapSetting", "MirrorJunctionBoxSetting")) {
            assertFalse("삭제된 배선 $gone", main.contains(gone))
        }
        assertTrue(main.contains("findViewById(R.id.switchAutoExitOnArrival)"))
        assertTrue(main.contains("AutoExitOnArrivalSetting.load(this)"))
        assertTrue(main.contains("AutoExitOnArrivalSetting.save(this, checked)"))
    }

    // ── 2. 서비스 배선 ────────────────────────────────────────────────────────

    @Test
    fun `v0_75 스트리밍 서비스에 미러 미니맵·분기 박스 배선이 없다`() {
        for (gone in listOf("MirrorMiniMapSetting", "MirrorJunctionBoxSetting", "mirrorMiniMap =", "mirrorBoxKind =", "mirrorBoxDistM =")) {
            assertFalse("삭제된 배선 $gone", svc.contains(gone))
        }
        assertFalse(repoFileOrNull("phone/src/main/java/com/rokid/hud/phone/MirrorJunctionBoxPolicy.kt") != null)
    }

    @Test
    fun `v6_0 도착 시 자동 종료는 자체 내비에서 폐지되고 5초 강제 종료를 막는다`() {
        // v6.0 P0-1: 자체 내비 도착은 강제 5초 자동 종료를 더 이상 트리거하지 않는다(도착 화면 유지)
        assertFalse(svc.contains("maybeStartAutoExit(AutoExitOnArrivalPolicy.REASON_SELF_NAV)"))
        assertTrue(svc.contains("if (reason == AutoExitOnArrivalPolicy.REASON_SELF_NAV) return"))
        // v0.75: 순정 알림(미러) 도착 트리거는 삭제됐다
        assertFalse(svc.contains("onMirrorArrivalText"))
        assertFalse(svc.contains("REASON_MIRROR_ARRIVAL_TEXT"))
        // 5초 유예 · 취소 · 1회만
        assertTrue(exitPolicy.contains("AUTO_EXIT_DELAY_MS = 5000L"))
        assertTrue(exitPolicy.contains("도착했습니다 — 5초 후 자동 종료 (취소 가능)"))
        assertTrue(exitPolicy.contains("class AutoExitSequencer"))
        assertTrue(svc.contains("fun cancelAutoExit()"))
        assertTrue(svc.contains("autoExitSequencer.onArrival("))
        // 5초 뒤 폰·안경 종료 — 안경 종료 신호(axX) → 스트리밍·GPS·오디오·WakeLock 정리 → Activity 종료
        assertTrue(svc.contains("autoExitNow = autoExitNowFlag"))
        assertTrue(svc.contains("disconnectAndStop()"))
        assertTrue(svc.contains("uiCallback?.onAutoExitFinished()"))
        assertTrue(svc.contains("uiCallback?.onAutoExitCountdown("))
        assertTrue(main.contains("finishAndRemoveTask()"))
        assertTrue(main.contains("showAutoExitCountdownDialog("))
        assertTrue(main.contains("service?.cancelAutoExit()"))
        // 안경 앱 — 종료 신호 수신 시 finishAndRemoveTask
        assertTrue(hudActivity.contains("newState.autoExitNow"))
        assertTrue(hudActivity.contains("finishFromAutoExit()"))
        assertTrue(hudActivity.contains("finishAndRemoveTask()"))
        assertTrue(hudView.contains("drawAutoExitBanner("))
    }

    @Test
    fun `v0_75 순정 내비 연동 HUD 와 분기 박스는 삭제되고 하단 3분할 미니맵은 남는다`() {
        assertFalse(hudView.contains("drawMirrorMiniMap"))
        assertFalse(hudView.contains("drawMirrorJunctionBoxIfNeeded"))
        assertFalse(hudView.contains("drawMirrorBoxJunctionDiagram"))
        assertFalse(hudPolicy.contains("fun mirrorMiniMapVisible"))
        assertFalse(hudPolicy.contains("MIRROR_TURN_BOX_RANGE_M = 300"))
        assertTrue(hudView.contains("private fun drawTripleMiniMap("))
        // v0.76 (MYCAR-ARROW-HEADING-01): 내 차 화살표가 길안내 방향·차선 위치에 맞춰 회전·이동한다
        // v0.80 (MAP-CENTER-ON-CAR-01): 내 차 화살표는 미니맵 정중앙(carCx)에 고정한다
        assertTrue(hudView.contains("drawTripleCarArrow(canvas, carCx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, arrowAngle.toFloat())"))
    }

    // ── 3. 프로토콜 왕복 ────────────────────────────────────────────────────

    @Test
    fun `v0_75 도착 자동 종료 프로토콜 필드는 왕복하고 미러 필드는 사라졌다`() {
        val msg = com.rokid.hud.shared.protocol.StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 12f, speed = 10f, accuracy = 5f,
            autoExitText = "도착했습니다 — 5초 후 자동 종료 (취소 가능)", autoExitNow = false
        )
        val json = com.rokid.hud.shared.protocol.ProtocolCodec.encodeState(msg)
        val back = (com.rokid.hud.shared.protocol.ProtocolCodec.decode(json)
            as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertEquals("도착했습니다 — 5초 후 자동 종료 (취소 가능)", back.autoExitText)
        assertFalse(back.autoExitNow)
        assertFalse("미러 필드 제거", json.contains("mjK"))
        assertFalse("미러 필드 제거", json.contains("mmap"))
        // 종료 신호 true
        val exitJson = com.rokid.hud.shared.protocol.ProtocolCodec.encodeState(msg.copy(autoExitNow = true))
        assertTrue(exitJson.contains("\"axX\":true"))
        assertTrue((com.rokid.hud.shared.protocol.ProtocolCodec.decode(exitJson)
            as com.rokid.hud.shared.protocol.ParsedMessage.State).msg.autoExitNow)
        // 구버전 JSON(미러 필드 포함)도 크래시 없이 디코드된다
        val old = com.rokid.hud.shared.protocol.ProtocolCodec.decode(
            """{"t":"state","lat":37.4563,"lng":126.7052,"bearing":0.0,"speed":10.0,"accuracy":5.0,"mirrorMode":true}"""
        ) as com.rokid.hud.shared.protocol.ParsedMessage.State
        assertEquals("", old.msg.autoExitText)
        assertFalse(old.msg.autoExitNow)
    }

    // ── 4. 금지 사항·보존 ────────────────────────────────────────────────────

    @Test
    fun `접근성 서비스·강제 종료는 쓰지 않고 개인정보 하드코딩이 없다`() {
        assertFalse(manifest.contains("AccessibilityService"))
        assertFalse(manifest.contains("accessibilityservice"))
        for (src in listOf(svc, exitPolicy)) {
            assertFalse(src.contains("AccessibilityService"))
            assertFalse(src.contains("killBackgroundProcesses"))
            assertFalse(src.contains("force-stop"))
            assertFalse(src.contains("am force-stop"))
        }
    }

    @Test
    fun `버전이 6_0_1 versionCode 59 이고 v5_7 보존 항목이 남아 있다`() {
        assertTrue(phoneGradle.contains("versionCode = 92"))
        assertTrue(phoneGradle.contains("versionName = \"0.86.1\""))
        assertTrue(glassesGradle.contains("versionCode = 92"))
        assertTrue(glassesGradle.contains("versionName = \"0.86.1\""))
        // v5.7 안경 상시 대기·v5.5 자동 연결·Wake-on-Connect 그대로
        assertTrue(main.contains("maybeAutoConnectGlassesOnStart("))
        assertTrue(svc.contains("onTimeout("))
        assertTrue(glassesManifest.contains("HudWakeService"))
        assertTrue(glassesManifest.contains("BtStandbyService"))
        assertTrue(glassesGradle.contains("targetSdk = 36"))
        // v0.75: 안경 미러 HUD 렌더링은 삭제됐다
        assertFalse(hudView.contains("drawMirrorLaneHintIfNeeded("))
        assertFalse(hudView.contains("drawMirrorTopArea("))
    }
}
