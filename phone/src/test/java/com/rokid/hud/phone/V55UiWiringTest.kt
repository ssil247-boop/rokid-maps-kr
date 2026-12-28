package com.rokid.hud.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.5 UI·배선 계약 테스트.
 * v0.75 에서 순정 내비 알림 연동(미러)을 전부 삭제했다 — 자동 연결 스위치·보존 원칙만 남긴다.
 */
class V55UiWiringTest {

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
    private val mainXml by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val manifest by lazy { repoFile("phone/src/main/AndroidManifest.xml").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    @Test
    fun `v0_75 순정 내비 연동 잔여물이 없다`() {
        assertFalse(detailXml.contains("switchMirrorNav"))
        assertFalse(main.contains("MirrorNavPolicy"))
        assertFalse(main.contains("PreferredMirrorAppSetting"))
        assertFalse(main.contains("startMirrorOneStop"))
        assertFalse(manifest.contains("ExternalNavAppLauncher"))
        assertFalse(manifest.contains("com.nhn.android.nmap"))
        assertFalse(mainXml.contains("@+id/btnOpenNativeNav"))
        for (gone in listOf("ExternalNavLauncher.kt", "ExternalNavAppLauncher.kt", "PreferredMirrorAppSetting.kt",
            "MirrorNavPolicy.kt", "MirrorNavSetting.kt", "HudNotificationListenerService.kt")) {
            assertFalse("삭제된 파일 $gone", repoFileOrNull("phone/src/main/java/com/rokid/hud/phone/$gone") != null)
        }
    }

    @Test
    fun `세부 설정에 앱 시작 시 안경 자동 연결 스위치가 있고 기본 ON 이다`() {
        assertTrue(detailXml.contains("android:id=\"@+id/switchAutoConnectGlasses\""))
        assertTrue(detailXml.contains("앱 시작 시 안경 자동 연결 ON/OFF"))
        val idx = detailXml.indexOf("@+id/switchAutoConnectGlasses")
        assertTrue(detailXml.substring(idx, idx + 400).contains("android:checked=\"true\""))
    }

    @Test
    fun `MainActivity 는 onCreate 와 onResume 에서 세션당 1회만 자동 연결을 시도한다`() {
        assertTrue(main.contains("private fun maybeAutoConnectGlassesOnStart()"))
        assertTrue(main.contains("AutoConnectPolicy.decide("))
        assertTrue(main.contains("alreadyAttemptedThisSession = autoConnectAttemptedThisSession"))
    }

    @Test
    fun `v5_4 기능과 원칙이 그대로 남아 있다`() {
        // 자동 펌업 ON/OFF · 펌업 비밀번호 게이트(평문 비노출)
        assertTrue(main.contains("switchAutoGlassesUpdate"))
        assertTrue(main.contains("UpdatePasswordGate.prompt("))
        assertFalse(main.contains("모든 Balni 앱 공통"))
        // onTimeout 안전 종료 · CrashRecorder · targetSdk 36 · edge-to-edge
        assertTrue(svc.contains("override fun onTimeout(startId: Int, fgsType: Int)"))
        assertTrue(phoneGradle.contains("targetSdk = 36"))
        assertTrue(glassesGradle.contains("targetSdk = 36"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/CrashRecorder.kt").exists())
        assertTrue(main.contains("WindowCompat.setDecorFitsSystemWindows"))
        // 버전
        assertTrue(phoneGradle.contains("versionCode = 92"))
        assertTrue(phoneGradle.contains("versionName = \"0.86.1\""))
        assertTrue(glassesGradle.contains("versionCode = 92"))
        assertTrue(glassesGradle.contains("versionName = \"0.86.1\""))
    }
}
