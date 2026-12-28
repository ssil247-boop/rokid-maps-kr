package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.4 UI·배선 계약 테스트 (레이아웃 XML + 매니페스트 + 소스 계약).
 * v0.75 에서 순정 내비 알림 연동(미러)을 전부 삭제했다 — 기존 v5.3 기능·원칙 보존과 삭제 확인만 남긴다.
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
    private val manifest by lazy { repoFile("phone/src/main/AndroidManifest.xml").readText() }
    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val glassesManifest by lazy { repoFile("glasses/src/main/AndroidManifest.xml").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    @Test
    fun `v0_75 순정 내비 알림 연동은 알림 리스너·스위치·프로토콜까지 흔적 없이 삭제됐다`() {
        for (id in listOf("switchMirrorNav", "switchMirrorLaneHint", "mirrorNavStatusText", "btnMirrorNotifAccess",
            "mirrorNavAppsText", "switchMirrorMiniMap", "switchMirrorJunctionBox")) {
            assertFalse("삭제된 레이아웃 id $id", detailXml.contains("@+id/$id"))
        }
        assertFalse(detailXml.contains("순정 내비 알림 연동"))
        assertFalse(manifest.contains("HudNotificationListenerService"))
        assertFalse(manifest.contains("BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertFalse(manifest.contains("NotificationListenerService"))
        assertFalse(manifest.contains("com.nhn.android.nmap"))
        for (gone in listOf("switchMirrorNav", "MirrorNavPolicy", "MirrorNavSetting", "showMirrorNavPermissionDialog",
            "refreshMirrorNavStatus", "releaseAudioForMirrorNow", "onExternalNavSettingChanged", "mirrorMuted")) {
            assertFalse("MainActivity 잔여물 $gone", main.contains(gone))
        }
        assertFalse(svc.contains("MirrorNavPolicy"))
        assertFalse(svc.contains("applyMirrorOverlay"))
        assertFalse(svc.contains("mirrorMode"))
        // 접근성 서비스·화면 크롤링 금지
        assertFalse(manifest.contains("AccessibilityService"))
        assertFalse(manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertFalse(glassesManifest.contains("AccessibilityService"))
        // 안경 미러 HUD 삭제
        assertFalse(hudView.contains("drawMirrorLayout"))
        assertFalse(hudView.contains("drawMirrorTopArea"))
    }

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
        // 버전 (v0.75 로 상향)
        assertTrue(phoneGradle.contains("versionCode = 92"))
        assertTrue(phoneGradle.contains("versionName = \"0.86.1\""))
        assertTrue(glassesGradle.contains("versionCode = 92"))
        assertTrue(glassesGradle.contains("versionName = \"0.86.1\""))
    }
}
