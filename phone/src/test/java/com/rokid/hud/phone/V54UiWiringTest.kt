package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.4 UI·배선 계약 테스트 (레이아웃 XML + 매니페스트 + 소스 계약).
 *
 *  - 순정 내비 알림 연동 ON/OFF 스위치 · 보조 차선 힌트 ON/OFF 스위치 · 알림 접근 권한 안내/설정 이동
 *  - 지원 패키지 4종(네이버지도·티맵·카카오내비·카카오맵) · NotificationListenerService 계약
 *  - **절대 금지**: AccessibilityService · 비공식 화면 크롤링 없음
 *  - 기존 v5.3 기능·원칙(자동 펌업 ON/OFF·펌업 비밀번호 게이트·onTimeout·CrashRecorder·targetSdk 36) 보존
 */
class V54UiWiringTest {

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
    private val parser by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/ExternalNavNotificationParser.kt").readText() }
    private val policy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNavPolicy.kt").readText() }
    private val laneClient by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorLaneHintClient.kt").readText() }
    private val manifest by lazy { repoFile("phone/src/main/AndroidManifest.xml").readText() }
    private val codec by lazy { repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolCodec.kt").readText() }
    private val messages by lazy { repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/Messages.kt").readText() }
    private val constants by lazy { repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolConstants.kt").readText() }
    private val hudState by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }
    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val hudPolicy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val glassesManifest by lazy { repoFile("glasses/src/main/AndroidManifest.xml").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    // ── 1. 설정 스위치·권한 안내 ───────────────────────────────────────────

    @Test
    fun `v5_8 순정 내비 연동 카드와 스위치가 세부 설정에서 삭제됐다`() {
        for (id in listOf("switchMirrorNav", "switchMirrorLaneHint", "mirrorNavStatusText", "btnMirrorNotifAccess", "mirrorNavAppsText", "mirrorAppGroup")) {
            assertFalse("v5.8 삭제된 레이아웃 id $id", detailXml.contains("android:id=\"@+id/$id\""))
        }
        for (txt in listOf("순정 내비 알림 연동 ON/OFF", "보조 차선 힌트 ON/OFF", "순정 내비 알림 연동")) {
            assertFalse("v5.8 삭제된 문구 $txt", detailXml.contains(txt))
        }
        // 세부 설정은 안경 설정 · 지도/안내 · 기타 3개 소분류로 재정리(v5.8 3번)
        assertTrue(detailXml.contains("android:text=\"안경 설정\""))
        assertTrue(detailXml.contains("android:text=\"지도/안내\""))
        assertTrue(detailXml.contains("android:text=\"기타\""))
        // 백업(복원용) 정책 객체의 기본값은 그대로 보존된다
        assertEquals(false, MirrorNavSetting.DEFAULT_ON)
        assertEquals(true, MirrorLaneHintSetting.DEFAULT_ON)
    }

    @Test
    fun `v5_8 MainActivity 에 순정 내비 연동 배선이 남아 있지 않고 저장값을 꺼 둔다`() {
        for (gone in listOf("switchMirrorNav", "switchMirrorLaneHint", "mirrorNavStatusText", "btnMirrorNotifAccess",
            "showMirrorNavPermissionDialog", "maybeCompleteMirrorNavEnable", "refreshMirrorNavStatus",
            "updateMirrorMainUi", "releaseAudioForMirrorNow", "startMirrorOneStop", "openNativeNavApp",
            "maybePromptMirrorRelay", "isMirrorNavOn()", "preferredMirrorApp()", "onExternalNavSettingChanged()")) {
            assertFalse("v5.8 제거된 배선 $gone", main.contains(gone))
        }
        // 예전 버전에서 ON 으로 저장된 연동 설정은 앱 시작 시 꺼 둔다
        assertTrue(main.contains("try { MirrorNavSetting.save(this, false) } catch (_: Exception) {}"))
        // 연동 삭제로 자체 TTS 음소거는 항상 해제 상태
        assertTrue(main.contains("private fun mirrorMuted(): Boolean = false"))
        // 알림 전달(일반 알림 미러링) 설정 화면 바로가기는 남아 있다
        assertTrue(main.contains("private fun openNotificationListenerSettings()"))
        assertTrue(main.contains("Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
    }

    // ── 2. NotificationListenerService 계약 (접근성·크롤링 금지) ───────────

    @Test
    fun `매니페스트에는 알림 리스너 서비스 하나만 있고 접근성 서비스는 없다`() {
        assertTrue(manifest.contains("HudNotificationListenerService"))
        assertTrue(manifest.contains("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertTrue(manifest.contains("android.service.notification.NotificationListenerService"))
        // NotificationListenerService 선언은 정확히 하나 (중복 서비스 등록 금지)
        assertEquals(1, Regex("BIND_NOTIFICATION_LISTENER_SERVICE").findAll(manifest).count())
        assertEquals(1, Regex("android\\.service\\.notification\\.NotificationListenerService").findAll(manifest).count())
        // 접근성 서비스·화면 크롤링 금지
        assertFalse(manifest.contains("AccessibilityService"))
        assertFalse(manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertFalse(manifest.contains("accessibilityservice"))
        assertFalse(listener.contains("AccessibilityService"))
        assertFalse(svc.contains("AccessibilityService"))
        assertFalse(parser.contains("AccessibilityService"))
        assertFalse(glassesManifest.contains("AccessibilityService"))
        // 순수 NotificationListenerService 만 사용 — 일반 알림 미러링은 그대로(알림 텍스트만 읽는다)
        assertTrue(listener.contains(": NotificationListenerService()"))
        assertTrue(listener.contains("onNotificationPosted"))
        assertTrue(listener.contains("onNotificationRemoved"))
        assertTrue(listener.contains("streamingService?.sendNotification("))
        // v5.8 (7): 순정 내비 알림 해석 분기는 삭제됐다
        assertFalse(listener.contains("ExternalNavNotificationParser.parse("))
        assertFalse(listener.contains("streamingService?.onExternalNavNotification(parsed)"))
        assertFalse(listener.contains("streamingService?.onExternalNavNotificationRemoved("))
        assertFalse(listener.contains("onMirrorArrivalText"))
    }

    @Test
    fun `지원 패키지 네 개와 파서·정책은 복원용으로 보존되고 활성 흐름에서는 빠졌다`() {
        for (pkg in listOf("com.nhn.android.nmap", "com.skt.tmap.ku", "com.locnall.KimGiSa", "net.daum.android.map")) {
            assertTrue("패키지 $pkg", parser.contains(pkg))
        }
        assertTrue(parser.contains("object ExternalNavNotificationParser"))
        assertTrue(parser.contains("fun parse("))
        assertTrue(listener.contains("Notification.EXTRA_TITLE"))
        assertTrue(listener.contains("Notification.EXTRA_TEXT"))
        assertTrue(listener.contains("Notification.EXTRA_SUB_TEXT"))
        assertTrue(listener.contains("Notification.EXTRA_BIG_TEXT"))
        // 서비스: 연동 정책·오버레이 코드는 복원 대비로 남아 있으나 활성 호출은 없다
        assertTrue(svc.contains("fun onExternalNavNotification(state: MirrorNavState)"))
        assertTrue(svc.contains("internal fun applyMirrorOverlay(msg: StateMessage): StateMessage"))
        assertTrue(svc.contains("MirrorNavPolicy.overlay("))
        assertFalse("StateMessage 경로에서 연동 오버레이 호출 제거", svc.contains(".let { applyMirrorOverlay(it) }"))
        assertFalse(svc.contains("ProtocolCodec.encodeState(applyMirrorOverlay("))
        // v5.8: mirrorNavActive 는 항상 false, 음소거 함수는 항상 false
        assertTrue(svc.contains("// v5.8 (7): 순정 내비 연동을 삭제했다"))
        assertTrue(svc.contains("private fun mirrorVoiceMuted(): Boolean = false"))
        assertTrue(svc.contains("if (mirrorVoiceMuted()) return"))
        assertTrue(main.contains("private fun mirrorMuted(): Boolean = false"))
        assertTrue(svc.contains("announceGuidance("))
        assertTrue(policy.contains("fun muteSelfVoiceInMirrorMode(mirrorModeOn: Boolean): Boolean = mirrorModeOn"))
    }

    // ── 3. 프로토콜·안경 배선 ────────────────────────────────────────────────

    @Test
    fun `프로토콜에 연동 필드가 추가돼 StateMessage 를 왕복한다`() {
        for (f in listOf("mirrorMode", "mirrorSource", "mirrorEtaText", "mirrorRemainText", "mirrorLaneHint", "mirrorLaneCodes", "mirrorChipText", "mirrorChipKind")) {
            assertTrue("Messages.kt $f", messages.contains("val $f: "))
            assertTrue("ProtocolCodec.kt decode $f", codec.contains("$f = json.opt"))
            assertTrue("ProtocolConstants.kt $f", constants.contains("\"$f\""))
        }
        assertTrue(codec.contains("if (msg.mirrorMode) put(ProtocolConstants.FIELD_MIRROR_MODE, true)"))
        assertTrue(codec.contains("mirrorMode = json.optBoolean(ProtocolConstants.FIELD_MIRROR_MODE, false)"))
    }

    @Test
    fun `안경 HudState_BluetoothClient_HudView 가 연동 필드를 그린다`() {
        for (f in listOf("mirrorMode", "mirrorSource", "mirrorEtaText", "mirrorRemainText", "mirrorLaneHint", "mirrorLaneCodes", "mirrorChipText", "mirrorChipKind")) {
            assertTrue("HudState $f", hudState.contains("val $f: "))
            assertTrue("BluetoothClient $f", btClient.contains("$f = parsed.msg.$f"))
        }
        assertTrue(hudView.contains("HudRenderPolicy.mirrorHudActive(state.mirrorMode)"))
        assertTrue(hudView.contains("drawMirrorLayout(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorTopArea(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorLaneHintIfNeeded(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorLeftZone(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorCenterZone(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorRightZone(canvas, w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorCenterLaneVisible("))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorLaneCells("))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorSourceLabel(state.mirrorSource)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorChipSourceLabel(kind)"))
        assertTrue(hudView.contains("순정 연동 ON"))
        assertTrue(hudView.contains("! 과속"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorEtaRect"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorRemainRect"))
        assertTrue(hudView.contains("drawCompass("))
        // 안경 정책: 연동 HUD 함수들
        assertTrue(hudPolicy.contains("fun mirrorHudActive("))
        assertTrue(hudPolicy.contains("fun mirrorSourceLabel("))
        assertTrue(hudPolicy.contains("fun mirrorCenterLaneVisible("))
        assertTrue(hudPolicy.contains("fun mirrorCenterBlank("))
        assertTrue(hudPolicy.contains("fun mirrorLaneCells("))
        assertTrue(hudPolicy.contains("const val MIRROR_LANE_HINT_RANGE_M = 300"))
    }

    // ── 4. 기존 v5.3 기능·원칙 100% 보존 ─────────────────────────────────────

    @Test
    fun `v5_3 기능과 원칙이 그대로 남아 있다`() {
        // 자동 펌업 ON/OFF · 펌업 비밀번호 게이트(평문 비노출)
        assertTrue(main.contains("switchAutoGlassesUpdate"))
        assertTrue(main.contains("UpdatePasswordGate.prompt("))
        assertFalse(main.contains("모든 Balni 앱 공통"))
        // onTimeout 안전 종료 · CrashRecorder · targetSdk 36
        assertTrue(svc.contains("override fun onTimeout(startId: Int, fgsType: Int)"))
        assertTrue(phoneGradle.contains("targetSdk = 36"))
        assertTrue(glassesGradle.contains("targetSdk = 36"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/CrashRecorder.kt").exists())
        // 오디오/블루투스 세션 즉시 해제
        assertTrue(svc.contains("speedAlertChime.stopNow()"))
        assertTrue(svc.contains("warningChime.release()"))
        assertTrue(svc.contains("speedAlertChime.release()"))
        // v5.3 기능 회귀 (일부 대표 배선)
        assertTrue(main.contains("V53PlaceFlowPolicy"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/RoutingEngine.kt").readText().contains("KakaoDirectionsClient"))
        assertTrue(hudView.contains("drawTripleLaneArrows"))
        // 버전 (v5.8 로 상향 — v5.3 기능은 그대로)
        assertTrue(phoneGradle.contains("versionCode = 65"))
        assertTrue(phoneGradle.contains("versionName = \"6.4.2\""))
        assertTrue(glassesGradle.contains("versionCode = 65"))
        assertTrue(glassesGradle.contains("versionName = \"6.4.2\""))
    }

    @Test
    fun `보조 차선 조회는 공식 카카오 API 만 쓰고 키를 하드코딩하지 않는다`() {
        assertTrue(laneClient.contains("https://apis-navi.kakaomobility.com/v1/directions"))
        assertTrue(laneClient.contains("Authorization"))
        assertTrue(laneClient.contains("KakaoAK"))
        assertFalse(laneClient.contains("http://"))
        assertFalse(laneClient.contains("place.map.kakao.com"))
        assertFalse(laneClient.contains("map.kakao.com/main"))
        // 사용자가 입력한 키만 쓴다 — RouteApiSettings(EncryptedSharedPreferences)
        assertTrue(svc.contains("RouteApiSettings.load(applicationContext)"))
        assertTrue(svc.contains("keys.kakaoRestKey"))
        // 호출 제한 상수
        assertTrue(laneClient.contains("const val CACHE_TTL_MS = 60_000L"))
        assertTrue(laneClient.contains("const val MIN_INTERVAL_MS = 20_000L"))
    }
}
