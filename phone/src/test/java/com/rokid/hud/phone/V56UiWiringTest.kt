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

    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val listener by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudNotificationListenerService.kt").readText() }
    private val policy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNavPolicy.kt").readText() }
    private val boxPolicy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorJunctionBoxPolicy.kt").readText() }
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
    fun `세부 설정에 미니맵·분기 박스·도착 시 자동 종료 스위치가 기본 ON 으로 있다`() {
        assertTrue(detailXml.contains("android:id=\"@+id/switchMirrorMiniMap\""))
        assertTrue(detailXml.contains("android:id=\"@+id/switchMirrorJunctionBox\""))
        assertTrue(detailXml.contains("android:id=\"@+id/switchAutoExitOnArrival\""))
        assertTrue(detailXml.contains("연동 모드 미니맵 ON/OFF"))
        assertTrue(detailXml.contains("연동 모드 분기 박스 ON/OFF"))
        assertTrue(detailXml.contains("도착 시 자동 종료 ON/OFF"))
        for (id in listOf("switchMirrorMiniMap", "switchMirrorJunctionBox", "switchAutoExitOnArrival")) {
            val idx = detailXml.indexOf("@+id/$id")
            assertTrue("$id 기본 checked=true", detailXml.substring(idx, idx + 400).contains("android:checked=\"true\""))
        }
        // 두 연동 스위치는 순정 내비 알림 연동 카드 안
        val cardStart = detailXml.indexOf("android:text=\"순정 내비 알림 연동\"")
        val cardEnd = detailXml.indexOf("android:text=\"안경 설정\"")
        val miniIdx = detailXml.indexOf("@+id/switchMirrorMiniMap")
        val boxIdx = detailXml.indexOf("@+id/switchMirrorJunctionBox")
        assertTrue(cardStart in 0 until miniIdx && miniIdx < cardEnd)
        assertTrue(cardStart in 0 until boxIdx && boxIdx < cardEnd)
        // 자동 종료 스위치는 안경 설정 카드 안
        assertTrue(cardEnd in 0 until detailXml.indexOf("@+id/switchAutoExitOnArrival"))
    }

    @Test
    fun `MainActivity 가 세 스위치를 저장·복원하고 서비스에 알린다`() {
        for (id in listOf("switchMirrorMiniMap", "switchMirrorJunctionBox", "switchAutoExitOnArrival")) {
            assertTrue("findViewById $id", main.contains("findViewById(R.id.$id)"))
        }
        assertTrue(main.contains("MirrorMiniMapSetting.load(this)"))
        assertTrue(main.contains("MirrorMiniMapSetting.save(this, checked)"))
        assertTrue(main.contains("MirrorJunctionBoxSetting.load(this)"))
        assertTrue(main.contains("MirrorJunctionBoxSetting.save(this, checked)"))
        assertTrue(main.contains("AutoExitOnArrivalSetting.load(this)"))
        assertTrue(main.contains("AutoExitOnArrivalSetting.save(this, checked)"))
        // 미니맵·박스 스위치 변경 시 안경 상태 즉시 갱신
        val miniBlock = main.substring(main.indexOf("switchMirrorMiniMap.setOnCheckedChangeListener"))
        assertTrue(miniBlock.take(400).contains("service?.onExternalNavSettingChanged()"))
    }

    // ── 2. 서비스 배선 ────────────────────────────────────────────────────────

    @Test
    fun `스트리밍 서비스가 미니맵·분기 박스 설정을 overlay 에 싣고 안경으로 보낸다`() {
        assertTrue(svc.contains("MirrorMiniMapSetting.loadCached(applicationContext)"))
        assertTrue(svc.contains("MirrorJunctionBoxSetting.loadCached(applicationContext)"))
        assertTrue(svc.contains("mirrorMiniMap = overlay.mirrorMiniMap"))
        assertTrue(svc.contains("mirrorBoxKind = overlay.mirrorBoxKind"))
        assertTrue(svc.contains("mirrorBoxVariant = overlay.mirrorBoxVariant"))
        assertTrue(svc.contains("mirrorBoxTitle = overlay.mirrorBoxTitle"))
        assertTrue(svc.contains("mirrorBoxSubtitle = overlay.mirrorBoxSubtitle"))
        assertTrue(svc.contains("mirrorBoxLaneHint = overlay.mirrorBoxLaneHint"))
        assertTrue(svc.contains("mirrorBoxLaneCodes = overlay.mirrorBoxLaneCodes"))
        assertTrue(svc.contains("mirrorBoxDistM = overlay.mirrorBoxDistM"))
        assertTrue(policy.contains("MirrorJunctionBoxPolicy.build("))
        assertTrue(boxPolicy.contains("object MirrorJunctionBoxPolicy"))
        assertTrue(boxPolicy.contains("TURN_RANGE_M = 300"))
        assertTrue(boxPolicy.contains("HIGHWAY_RANGE_M = 1000"))
    }

    @Test
    fun `도착 시 자동 종료가 자체 내비·순정 알림·알림 제거에서 트리거된다`() {
        // 자체 내비 도착 이벤트
        assertTrue(svc.contains("maybeStartAutoExit(AutoExitOnArrivalPolicy.REASON_SELF_NAV)"))
        // 순정 알림 도착 문구
        assertTrue(listener.contains("AutoExitOnArrivalPolicy.isArrivalText("))
        assertTrue(listener.contains("streamingService?.onMirrorArrivalText("))
        assertTrue(svc.contains("fun onMirrorArrivalText("))
        assertTrue(svc.contains("AutoExitOnArrivalPolicy.REASON_MIRROR_ARRIVAL_TEXT"))
        // 도착 문구 뒤 알림 제거
        assertTrue(svc.contains("AutoExitOnArrivalPolicy.mirrorRemovedAfterArrival(mirrorArrivalTextSeen)"))
        assertTrue(svc.contains("AutoExitOnArrivalPolicy.REASON_MIRROR_NOTI_REMOVED"))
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
    fun `안경 HUD 가 Heading-Up 미니맵과 분기 박스를 그린다`() {
        assertTrue(hudView.contains("drawMirrorMiniMap("))
        assertTrue(hudView.contains("drawTripleCarArrow(canvas, cx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, 0f)"))
        assertTrue(hudView.contains("drawMirrorJunctionBoxIfNeeded("))
        assertTrue(hudView.contains("drawMirrorBoxJunctionDiagram("))
        assertTrue(hudView.contains("drawMirrorBoxHighwayDiagram("))
        assertTrue(hudPolicy.contains("fun mirrorMiniMapVisible("))
        assertTrue(hudPolicy.contains("fun mirrorJunctionBoxVisible("))
        assertTrue(hudPolicy.contains("fun mirrorCenterEtaLine("))
        assertTrue(hudPolicy.contains("MIRROR_TURN_BOX_RANGE_M = 300"))
        assertTrue(hudPolicy.contains("MIRROR_HIGHWAY_BOX_RANGE_M = 1000"))
    }

    // ── 3. 프로토콜 왕복 ────────────────────────────────────────────────────

    @Test
    fun `v5_6 프로토콜 필드가 왕복하고 기본값은 하위 호환이다`() {
        val msg = com.rokid.hud.shared.protocol.StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 12f, speed = 10f, accuracy = 5f,
            mirrorMode = true, mirrorSource = "naver",
            mirrorMiniMap = false,
            mirrorBoxKind = "highway", mirrorBoxVariant = "highway_enter",
            mirrorBoxTitle = "경인고속도로 진입", mirrorBoxSubtitle = "서인천IC · 서울 방면",
            mirrorBoxLaneHint = "우측 진입로 합류", mirrorBoxLaneCodes = "S,S,S,R", mirrorBoxDistM = 600,
            autoExitText = "도착했습니다 — 5초 후 자동 종료 (취소 가능)", autoExitNow = false
        )
        val json = com.rokid.hud.shared.protocol.ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"mmap\":false"))
        assertTrue(json.contains("\"mjK\":\"highway\""))
        val back = (com.rokid.hud.shared.protocol.ProtocolCodec.decode(json)
            as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertFalse(back.mirrorMiniMap)
        assertEquals("highway", back.mirrorBoxKind)
        assertEquals("highway_enter", back.mirrorBoxVariant)
        assertEquals("경인고속도로 진입", back.mirrorBoxTitle)
        assertEquals("서인천IC · 서울 방면", back.mirrorBoxSubtitle)
        assertEquals("우측 진입로 합류", back.mirrorBoxLaneHint)
        assertEquals("S,S,S,R", back.mirrorBoxLaneCodes)
        assertEquals(600, back.mirrorBoxDistM)
        assertEquals("도착했습니다 — 5초 후 자동 종료 (취소 가능)", back.autoExitText)
        assertFalse(back.autoExitNow)
        // 종료 신호 true
        val exitJson = com.rokid.hud.shared.protocol.ProtocolCodec.encodeState(msg.copy(autoExitNow = true))
        assertTrue(exitJson.contains("\"axX\":true"))
        assertTrue((com.rokid.hud.shared.protocol.ProtocolCodec.decode(exitJson)
            as com.rokid.hud.shared.protocol.ParsedMessage.State).msg.autoExitNow)
        // 기본값(구버전 JSON) 하위 호환
        val old = com.rokid.hud.shared.protocol.ProtocolCodec.decode(
            """{"t":"state","lat":37.4563,"lng":126.7052,"bearing":0.0,"speed":10.0,"accuracy":5.0,"mirrorMode":true}"""
        ) as com.rokid.hud.shared.protocol.ParsedMessage.State
        assertTrue(old.msg.mirrorMiniMap)
        assertEquals("", old.msg.mirrorBoxKind)
        assertEquals(-1, old.msg.mirrorBoxDistM)
        assertEquals("", old.msg.autoExitText)
        assertFalse(old.msg.autoExitNow)
    }

    // ── 4. 금지 사항·보존 ────────────────────────────────────────────────────

    @Test
    fun `접근성 서비스·강제 종료는 쓰지 않고 개인정보 하드코딩이 없다`() {
        assertFalse(manifest.contains("AccessibilityService"))
        assertFalse(manifest.contains("accessibilityservice"))
        for (src in listOf(svc, listener, boxPolicy, exitPolicy)) {
            assertFalse(src.contains("AccessibilityService"))
            assertFalse(src.contains("killBackgroundProcesses"))
            assertFalse(src.contains("force-stop"))
            assertFalse(src.contains("am force-stop"))
        }
        // 공개 예시 지명만 사용 (실제 사용자 주소·차량 번호 하드코딩 없음)
        assertFalse(boxPolicy.contains("우리집"))
        assertFalse(boxPolicy.contains("@gmail.com"))
        assertTrue(boxPolicy.contains("만수사거리"))
    }

    @Test
    fun `버전이 5_7 versionCode 55 이고 v5_6 보존 항목이 남아 있다`() {
        assertTrue(phoneGradle.contains("versionCode = 55"))
        assertTrue(phoneGradle.contains("versionName = \"5.7\""))
        assertTrue(glassesGradle.contains("versionCode = 55"))
        assertTrue(glassesGradle.contains("versionName = \"5.7\""))
        // v5.5 회귀 0건 — 원스톱·오디오 양보·자동 연결·Wake-on-Connect 그대로
        assertTrue(svc.contains("shouldReleaseAudioForMirror"))
        assertTrue(main.contains("startMirrorOneStop("))
        assertTrue(main.contains("maybeAutoConnectGlassesOnStart("))
        assertTrue(svc.contains("onTimeout("))
        assertTrue(glassesManifest.contains("HudWakeService"))
        assertTrue(glassesGradle.contains("targetSdk = 36"))
        // v5.4 보조 차선·단속 칩 그대로
        assertTrue(hudView.contains("drawMirrorLaneHintIfNeeded("))
        assertTrue(hudView.contains("drawMirrorTopArea("))
        assertTrue(policy.contains("fun topChip("))
    }
}
