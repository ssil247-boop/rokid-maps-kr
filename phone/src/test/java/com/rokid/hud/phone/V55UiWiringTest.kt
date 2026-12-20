package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.5 UI·배선 계약 테스트 (레이아웃 XML + 매니페스트 + 소스 계약).
 *
 *  - 세부 설정: 기본 연동 순정 앱 선택 칩(네이버지도 기본 · 티맵 · 카카오내비)
 *  - 메인: 연동 ON 일 때만 보이는 `순정 내비 바로 열기` 버튼 · `길안내 시작` 원스톱 흐름
 *  - 오디오 완전 양보: BluetoothAudioRouter · VoiceNavigator · VoiceFieldReporter · SpeedAlertChime · TmapWarningChime
 *  - Manifest `<queries>`: 패키지 4종 + 스킴 nmap·tmap·kakaonavi·kakaomap
 *  - **절대 금지**: AccessibilityService · 비공식 화면 크롤링 없음
 *  - 기존 v5.4 기능·원칙(알림 연동 ON/OFF·보조 차선·펌업 비밀번호 게이트·onTimeout·CrashRecorder·targetSdk 36) 보존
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

    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val mainXml by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val manifest by lazy { repoFile("phone/src/main/AndroidManifest.xml").readText() }
    private val btRouter by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText() }
    private val voiceNav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceNavigator.kt").readText() }
    private val voiceReport by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText() }
    private val speedChime by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/SpeedAlertChime.kt").readText() }
    private val tmapChime by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/TmapWarningChime.kt").readText() }
    private val policy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNavPolicy.kt").readText() }
    private val launcher by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/ExternalNavLauncher.kt").readText() }
    private val appLauncher by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/ExternalNavAppLauncher.kt").readText() }
    private val prefApp by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/PreferredMirrorAppSetting.kt").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    // ── 1. 기본 연동 순정 앱 선택 칩 ─────────────────────────────────────────

    @Test
    fun `v5_8 세부 설정에서 순정 내비 선택 칩이 삭제되고 정책 기본값은 보존된다`() {
        for (id in listOf("mirrorAppGroup", "radioMirrorNaver", "radioMirrorTmap", "radioMirrorKakao", "mirrorAppTitleText")) {
            assertFalse("v5.8 삭제 레이아웃 id $id", detailXml.contains("android:id=\"@+id/$id\""))
        }
        assertFalse(detailXml.contains("기본 연동 순정 앱"))
        assertFalse(detailXml.contains("순정 내비 알림 연동"))
        // 백업용 정책 기본값은 보존
        assertEquals("naver", PreferredMirrorApp.DEFAULT.key)
        assertEquals("네이버지도", PreferredMirrorAppSetting.DEFAULT.labelKo)
        assertTrue(prefApp.contains("EncryptedSharedPreferences") || prefApp.contains("SecurePrefsFactory"))
    }

    @Test
    fun `v5_8 MainActivity 에 순정 앱 선택 칩 저장 복원 배선이 남아 있지 않다`() {
        for (gone in listOf("mirrorAppGroup", "radioMirrorNaver", "radioMirrorTmap", "radioMirrorKakao", "PreferredMirrorAppSetting.save(this")) {
            assertFalse("v5.8 제거 배선 $gone", main.contains(gone))
        }
        assertFalse(main.contains("preferredMirrorApp()"))
    }

    // ── 2. 메인 — 순정 내비 바로 열기 · 원스톱 길안내 시작 ────────────────────

    @Test
    fun `v5_8 메인에 순정 내비 바로 열기 버튼이 삭제됐다`() {
        assertFalse(mainXml.contains("@+id/btnOpenNativeNav"))
        assertFalse(mainXml.contains("android:text=\"🧭 순정 내비 바로 열기"))
        assertFalse(main.contains("btnOpenNativeNav"))
        assertFalse(main.contains("openNativeNavApp"))
        assertFalse(main.contains("ExternalNavAppLauncher.openApp(this, app)"))
    }

    @Test
    fun `v5_8 길안내 시작 은 항상 자체 Balni 내비로 시작한다`() {
        assertFalse(main.contains("MirrorNavPolicy.shouldHandOffToNative(isMirrorNavOn()"))
        assertFalse(main.contains("startMirrorOneStop"))
        assertFalse(main.contains("ensureStreamingForMirror"))
        // 자체 내비 시작 경로 그대로
        assertTrue(main.contains("NavStartPolicy.decide("))
        assertTrue(main.contains("checkPermissionsAndStart()"))
        val startNavIdx = main.indexOf("private fun startNavigation()")
        val decideIdx = main.indexOf("NavStartPolicy.decide(", startNavIdx)
        val startToIdx = main.indexOf("private fun startNavigationTo(dest: SearchResult)")
        val boundCheckIdx = main.indexOf("if (!bound || service == null)", startToIdx)
        assertTrue("startNavigation 은 decide 로 시작", decideIdx > startNavIdx && decideIdx - startNavIdx < 1200)
        assertTrue("startNavigationTo 는 bound 체크로 이어진다", boundCheckIdx > startToIdx)
    }

    @Test
    fun `v5_8 연동 ON 즉시 오디오 양보와 안내 배선이 삭제되고 복원용 정책 코드만 남는다`() {
        for (gone in listOf("releaseAudioForMirrorNow", "maybePromptMirrorRelay", "maybeCompleteMirrorNavEnable",
            "updateMirrorMainUi", "isMirrorNavOn", "if (checked) releaseAudioForMirrorNow()")) {
            assertFalse("v5.8 제거 배선 $gone", main.contains(gone))
        }
        // 복원용 정책·서비스 코드는 남아 있다
        assertTrue(policy.contains("fun shouldAskRelayOnEnable("))
        assertTrue(policy.contains("fun relayPromptMessage("))
        assertTrue(svc.contains("fun releaseAudioForMirror()"))
    }

    // ── 3. 오디오 완전 양보 ──────────────────────────────────────────────────

    @Test
    fun `오디오를 잡는 네 곳 모두 연동 ON 이면 MODE_IN_COMMUNICATION 과 포커스를 잡지 않는다`() {
        assertTrue(policy.contains("fun shouldReleaseAudioForMirror(mirrorOn: Boolean): Boolean = mirrorOn"))
        // BluetoothAudioRouter — 모든 speak·connectAudio·startSco 가드 + releaseForMirror
        assertTrue(btRouter.contains("private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(btRouter.contains("fun releaseForMirror()"))
        assertTrue(btRouter.contains("if (mirrorAudioYielded()) return"))
        val btConnect = btRouter.substring(btRouter.indexOf("fun connectAudio()"), btRouter.indexOf("fun speakDrivingAnnouncement"))
        assertTrue(btConnect.contains("if (mirrorAudioYielded())"))
        val btSco = btRouter.substring(btRouter.indexOf("private fun startSco()"), btRouter.indexOf("private fun stopSco()"))
        assertTrue(btSco.contains("if (mirrorAudioYielded()) return"))
        assertTrue(btSco.contains("AudioManager.MODE_IN_COMMUNICATION"))
        // 각 speak 함수 첫 줄 가드
        for (fn in listOf("speakDrivingAnnouncement", "speakAlert", "speakGuidanceNotice", "speakWalkAnnouncement",
            "speakSummary", "speakTransit", "speakTransitArrival")) {
            val idx = btRouter.indexOf("fun $fn(")
            assertTrue("$fn 위치", idx >= 0)
            val body = btRouter.substring(idx, idx + 220)
            assertTrue("$fn 가드", body.contains("if (mirrorAudioYielded()) return"))
        }
        // VoiceNavigator — SCO 시작 가드 + yieldAudio
        assertTrue(voiceNav.contains("fun yieldAudio() = stopScoForSpeech()"))
        val vnSco = voiceNav.substring(voiceNav.indexOf("private fun startScoForRecognition()"), voiceNav.indexOf("fun yieldAudio()"))
        assertTrue(vnSco.contains("MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(vnSco.contains("MirrorNavSetting.loadCached(context)"))
        assertTrue(vnSco.contains("stopScoForSpeech()"))
        assertTrue(vnSco.contains("AudioManager.MODE_IN_COMMUNICATION"))
        // VoiceFieldReporter — SCO 시작 가드 + yieldAudio
        assertTrue(voiceReport.contains("fun yieldAudio() = stopSco()"))
        val vrSco = voiceReport.substring(voiceReport.indexOf("private fun startSco()"), voiceReport.indexOf("fun yieldAudio()"))
        assertTrue(vrSco.contains("MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(vrSco.contains("AudioManager.MODE_IN_COMMUNICATION"))
        // SpeedAlertChime — requestAudioFocus·play 가드
        assertTrue(speedChime.contains("private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror("))
        val reqFocus = speedChime.substring(speedChime.indexOf("private fun requestAudioFocus()"), speedChime.indexOf("private fun abandonAudioFocus()"))
        assertTrue(reqFocus.contains("if (mirrorAudioYielded()) return"))
        val play = speedChime.substring(speedChime.indexOf("private fun play(pcm"), speedChime.indexOf("private fun playFallback()"))
        assertTrue(play.contains("if (mirrorAudioYielded()) return"))
        assertTrue(speedChime.contains("requestAudioFocus"))
        assertTrue(speedChime.contains("abandonAudioFocus"))
        // TmapWarningChime 도 방어
        assertTrue(tmapChime.contains("MirrorNavPolicy.shouldReleaseAudioForMirror("))
        // 서비스: 연동 설정 변경 시 즉시 해제
        assertTrue(svc.contains("fun releaseAudioForMirror()"))
        assertTrue(svc.contains("MirrorNavPolicy.shouldReleaseAudioForMirror(MirrorNavSetting.loadCached(applicationContext))"))
        val settingChanged = svc.substring(svc.indexOf("fun onExternalNavSettingChanged()"), svc.indexOf("fun releaseAudioForMirror()"))
        assertTrue(settingChanged.contains("releaseAudioForMirror()"))
        val releaseFn = svc.substring(svc.indexOf("fun releaseAudioForMirror()"), svc.indexOf("fun releaseAudioForMirror()") + 500)
        assertTrue(releaseFn.contains("voiceNavigator?.yieldAudio()"))
        assertTrue(releaseFn.contains("voiceFieldReporter?.yieldAudio()"))
        assertTrue(releaseFn.contains("speedAlertChime.stopNow()"))
        assertTrue(releaseFn.contains("warningChime.release()"))
    }

    // ── 4. Manifest `<queries>` 계약 ──────────────────────────────────────────

    @Test
    fun `v5_8 매니페스트 queries 에서 순정 앱 패키지와 스킴이 삭제됐다`() {
        val queries = manifest.substring(manifest.indexOf("<queries>"), manifest.indexOf("</queries>"))
        for (pkg in listOf("com.nhn.android.nmap", "com.skt.tmap.ku", "com.locnall.KimGiSa", "net.daum.android.map")) {
            assertFalse("package $pkg", queries.contains(pkg))
        }
        for (scheme in listOf("nmap", "tmap", "kakaonavi", "kakaomap")) {
            assertFalse("scheme $scheme", queries.contains("android:scheme=\"$scheme\""))
        }
        // 음성 인식 쿼리는 그대로
        assertTrue(queries.contains("android.speech.RecognitionService"))
        // 패키지 가시성은 queries 안에만 — 추가 권한 없음
        assertFalse(manifest.contains("QUERY_ALL_PACKAGES"))
        assertFalse(manifest.contains("AccessibilityService"))
        assertFalse(manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertEquals(1, Regex("BIND_NOTIFICATION_LISTENER_SERVICE").findAll(manifest).count())
        // 공식 딥링크 빌더는 복원용으로 보존(활성 호출 없음)
        assertTrue(launcher.contains("object ExternalNavLauncher"))
        assertTrue(appLauncher.contains("object ExternalNavAppLauncher"))
        assertFalse(main.contains("ExternalNavAppLauncher."))
    }

    @Test
    fun `딥링크 빌더는 공식 스킴만 쓰고 키를 하드코딩하지 않는다`() {
        for (scheme in listOf("nmap://route/", "nmap://navigation", "nmap://map", "tmap://route",
            "kakaonavi://navigate", "kakaomap://route", "kakaomap://open")) {
            assertTrue("스킴 $scheme", launcher.contains(scheme))
        }
        // 네이버 이동수단 4종 경로 매핑 (공식 문서: car · public · walk · bicycle)
        for (mapping in listOf("DRIVING -> \"car\"", "TRANSIT -> \"public\"", "WALKING -> \"walk\"", "BICYCLE -> \"bicycle\"")) {
            assertTrue("네이버 매핑 $mapping", launcher.contains(mapping))
        }
        assertFalse(launcher.contains("http://"))
        assertFalse(appLauncher.contains("http://"))
        // 앱 키 같은 비밀값 없음
        assertFalse(launcher.contains("appkey"))
        assertFalse(appLauncher.contains("appkey"))
    }

    // ── 5. v5.5 (#15629): 앱 시작 시 안경 자동 연결 ───────────────────────────

    @Test
    fun `세부 설정에 앱 시작 시 안경 자동 연결 스위치가 있고 기본 ON 이다`() {
        assertTrue(detailXml.contains("android:id=\"@+id/switchAutoConnectGlasses\""))
        assertTrue(detailXml.contains("앱 시작 시 안경 자동 연결 ON/OFF"))
        val idx = detailXml.indexOf("@+id/switchAutoConnectGlasses")
        assertTrue("기본 ON", detailXml.substring(idx, idx + 300).contains("android:checked=\"true\""))
        assertEquals(true, AutoConnectGlassesSetting.DEFAULT_ON)
        assertTrue(main.contains("switchAutoConnectGlasses = findViewById(R.id.switchAutoConnectGlasses)"))
        assertTrue(main.contains("AutoConnectGlassesSetting.load(this)"))
        assertTrue(main.contains("AutoConnectGlassesSetting.save(this, checked)"))
        assertTrue(main.contains("private lateinit var switchAutoConnectGlasses: Switch"))
    }

    @Test
    fun `MainActivity 는 onCreate 와 onResume 에서 세션당 1회만 자동 연결을 시도한다`() {
        assertTrue(main.contains("private fun maybeAutoConnectGlassesOnStart()"))
        assertTrue(main.contains("AutoConnectPolicy.decide("))
        assertTrue(main.contains("alreadyAttemptedThisSession = autoConnectAttemptedThisSession"))
        assertTrue(main.contains("permissionsGranted = hasStreamingPermissions()"))
        assertTrue(main.contains("bluetoothOn = isBluetoothOnForAutoConnect()"))
        assertTrue(main.contains("AutoConnectPolicy.noticeFor(decision, hasPaired, autoConnectNoticeShownThisSession)"))
        assertTrue(main.contains("checkPermissionsAndStart()"))
        assertTrue(main.contains("private fun isBluetoothOnForAutoConnect(): Boolean"))
        assertTrue(main.contains("Toast.makeText(this, notice, Toast.LENGTH_SHORT).show()"))
        assertTrue(main.contains("AutoConnectPolicy.TOAST_ATTEMPT_FAILED"))
        // 세션(프로세스)당 1회 중복 방지 가드
        assertTrue(main.contains("@Volatile private var autoConnectAttemptedThisSession = false"))
        assertTrue(main.contains("autoConnectAttemptedThisSession = true"))
        // onCreate · onResume 두 곳에서 호출
        val createIdx = main.indexOf("override fun onCreate(savedInstanceState: Bundle?)")
        assertTrue("onCreate 호출", main.substring(createIdx, createIdx + 3000).contains("maybeAutoConnectGlassesOnStart()"))
        val resumeIdx = main.indexOf("override fun onResume()")
        assertTrue("onResume 호출", main.substring(resumeIdx, resumeIdx + 1500).contains("maybeAutoConnectGlassesOnStart()"))
        // 안경 앱 Wake-on-Connect 배선
        val glassesActivity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(glassesActivity.contains("HudWakeController.applyWakeFlags(this)"))
        assertTrue(glassesActivity.contains("HudWakeController.wakeOnConnect("))
    }

    // ── 6. 기존 v5.4 기능·원칙 100% 보존 ─────────────────────────────────────

    @Test
    fun `v5_4 기능과 원칙이 그대로 남아 있다`() {
        // v5.8 (7): 순정 내비 연동 UI 는 삭제 — 정책·서비스 코드는 복원용으로 남는다
        assertFalse(detailXml.contains("@+id/switchMirrorNav"))
        assertFalse(detailXml.contains("@+id/switchMirrorLaneHint"))
        assertTrue(policy.contains("fun muteSelfVoiceInMirrorMode(mirrorModeOn: Boolean): Boolean = mirrorModeOn"))
        assertTrue(svc.contains("private fun mirrorVoiceMuted(): Boolean = false"))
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
        // v5.4 보조 차선 게이트·카카오 보조 조회 코드는 복원용으로 남고 활성 호출은 없다(mirrorNavActive=false)
        assertTrue(svc.contains("MirrorLaneHintClient.fetchHint("))
        assertTrue(svc.contains("internal fun applyMirrorOverlay("))
        assertTrue(svc.contains("internal fun mirrorNavActive(nowMs: Long = System.currentTimeMillis()): Boolean {\n        // v5.8 (7)"))
        // 버전
        assertTrue(phoneGradle.contains("versionCode = 59"))
        assertTrue(phoneGradle.contains("versionName = \"6.0.1\""))
        assertTrue(glassesGradle.contains("versionCode = 59"))
        assertTrue(glassesGradle.contains("versionName = \"6.0.1\""))
    }
}
