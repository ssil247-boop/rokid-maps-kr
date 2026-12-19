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
    fun `세부 설정 순정 내비 카드 안에 기본 순정 앱 선택 칩 3개가 있다`() {
        for (id in listOf("mirrorAppGroup", "radioMirrorNaver", "radioMirrorTmap", "radioMirrorKakao", "mirrorAppTitleText")) {
            assertTrue("레이아웃에 $id", detailXml.contains("android:id=\"@+id/$id\""))
        }
        // 카드 제목·설명
        assertTrue(detailXml.contains("기본 연동 순정 앱"))
        assertTrue(detailXml.contains("네이버지도"))
        assertTrue(detailXml.contains("티맵"))
        assertTrue(detailXml.contains("카카오내비"))
        // 네이버지도가 기본 선택
        val idx = detailXml.indexOf("@+id/radioMirrorNaver")
        assertTrue(detailXml.substring(idx, idx + 400).contains("android:checked=\"true\""))
        val tmapIdx = detailXml.indexOf("@+id/radioMirrorTmap")
        assertFalse(detailXml.substring(tmapIdx, tmapIdx + 400).contains("android:checked=\"true\""))
        // 선택 칩은 순정 내비 알림 연동 카드(첫 카드) 안에 들어간다
        val cardStart = detailXml.indexOf("android:text=\"순정 내비 알림 연동\"")
        val groupIdx = detailXml.indexOf("@+id/mirrorAppGroup")
        val firstCardEnd = detailXml.indexOf("android:text=\"안경 설정\"")
        assertTrue("카드 제목 위치", cardStart in 0 until groupIdx)
        assertTrue("첫 카드 안", groupIdx < firstCardEnd)
        assertEquals("naver", PreferredMirrorApp.DEFAULT.key)
        assertEquals("네이버지도", PreferredMirrorAppSetting.DEFAULT.labelKo)
        assertTrue(prefApp.contains("EncryptedSharedPreferences") || prefApp.contains("SecurePrefsFactory"))
    }

    @Test
    fun `MainActivity 가 순정 앱 선택 칩을 저장·복원하고 스위치와 연동한다`() {
        assertTrue(main.contains("mirrorAppGroup = findViewById(R.id.mirrorAppGroup)"))
        assertTrue(main.contains("radioMirrorNaver = findViewById(R.id.radioMirrorNaver)"))
        assertTrue(main.contains("radioMirrorTmap = findViewById(R.id.radioMirrorTmap)"))
        assertTrue(main.contains("radioMirrorKakao = findViewById(R.id.radioMirrorKakao)"))
        assertTrue(main.contains("preferredMirrorApp()"))
        assertTrue(main.contains("R.id.radioMirrorTmap -> PreferredMirrorApp.TMAP"))
        assertTrue(main.contains("R.id.radioMirrorKakao -> PreferredMirrorApp.KAKAO"))
        assertTrue(main.contains("PreferredMirrorAppSetting.save(this, app)"))
        assertTrue(main.contains("PreferredMirrorAppSetting.loadCached(this)"))
    }

    // ── 2. 메인 — 순정 내비 바로 열기 · 원스톱 길안내 시작 ────────────────────

    @Test
    fun `메인에 순정 내비 바로 열기 버튼이 있고 연동 ON 일 때만 보인다`() {
        assertTrue(mainXml.contains("android:id=\"@+id/btnOpenNativeNav\""))
        assertTrue(mainXml.contains("순정 내비 바로 열기"))
        val idx = mainXml.indexOf("@+id/btnOpenNativeNav")
        assertTrue("기본 숨김", mainXml.substring(idx, idx + 700).contains("android:visibility=\"gone\""))
        assertTrue(main.contains("btnOpenNativeNav = findViewById(R.id.btnOpenNativeNav)"))
        assertTrue(main.contains("btnOpenNativeNav.setOnClickListener { openNativeNavApp() }"))
        assertTrue(main.contains("private fun openNativeNavApp()"))
        assertTrue(main.contains("ExternalNavAppLauncher.openApp(this, app)"))
        // 연동 ON 일 때만 VISIBLE
        assertTrue(main.contains("btnOpenNativeNav.visibility = if (on) View.VISIBLE else View.GONE"))
    }

    @Test
    fun `길안내 시작 은 연동 ON 이면 원스톱 자동 연동으로 분기하고 OFF 면 기존 자체 내비 그대로다`() {
        assertTrue(main.contains("MirrorNavPolicy.shouldHandOffToNative(isMirrorNavOn(), hasDestination = true)"))
        assertTrue(main.contains("private fun startMirrorOneStop(dest: SearchResult)"))
        // 원스톱 3단계 순서 — 호출 위치가 순서대로다
        val fn = main.substring(main.indexOf("private fun startMirrorOneStop"), main.indexOf("private fun openNativeNavApp"))
        val ensureIdx = fn.indexOf("ensureStreamingForMirror()")
        val releaseIdx = fn.indexOf("releaseAudioForMirrorNow()")
        val launchIdx = fn.indexOf("ExternalNavAppLauncher.launchRoute(")
        assertTrue("ROKID 자동 시작", ensureIdx >= 0)
        assertTrue("오디오 양보", releaseIdx > ensureIdx)
        assertTrue("딥링크 실행", launchIdx > releaseIdx)
        assertTrue(fn.contains("travelMode"))
        assertTrue(fn.contains("preferredMirrorApp()"))
        assertTrue(fn.contains("MirrorNavPolicy.oneStopToast("))
        assertTrue(fn.contains("MirrorNavPolicy.notInstalledMessage("))
        // startNavigation 진입부에서 연동 ON 분기
        val startNavIdx = main.indexOf("private fun startNavigation()")
        val branchIdx = main.indexOf("startMirrorOneStop(mirrorDest)", startNavIdx)
        val decideIdx = main.indexOf("NavStartPolicy.decide(", startNavIdx)
        assertTrue("분기가 decide 앞", branchIdx in startNavIdx until decideIdx)
        // 스트리밍 꺼져 있어도 원스톱: startNavigationTo 의 bound 체크 전에 분기
        val startToIdx = main.indexOf("private fun startNavigationTo(dest: SearchResult)")
        val branchToIdx = main.indexOf("startMirrorOneStop(dest)", startToIdx)
        val boundCheckIdx = main.indexOf("if (!bound || service == null)", startToIdx)
        assertTrue(branchToIdx in startToIdx until boundCheckIdx)
        // ROKID 연결 자동 시작 시도 + 실패 토스트
        assertTrue(main.contains("private fun ensureStreamingForMirror()"))
        assertTrue(main.contains("ROKID 연결을 자동으로 시작합니다"))
        assertTrue(main.contains("ROKID 연결을 자동으로 시작하지 못했습니다"))
        assertTrue(main.contains("checkPermissionsAndStart()"))
    }

    @Test
    fun `연동 ON 스위치를 켜면 즉시 오디오를 양보하고 목적지가 있으면 바로 넘길지 묻는다`() {
        assertTrue(main.contains("if (checked) releaseAudioForMirrorNow()"))
        assertTrue(main.contains("private fun releaseAudioForMirrorNow()"))
        assertTrue(main.contains("btAudioRouter.releaseForMirror()"))
        assertTrue(main.contains("service?.releaseAudioForMirror()"))
        assertTrue(main.contains("private fun maybePromptMirrorRelay()"))
        assertTrue(main.contains("MirrorNavPolicy.shouldAskRelayOnEnable(true, hasDestination = true)"))
        assertTrue(main.contains("MirrorNavPolicy.relayPromptMessage(app, name)"))
        assertTrue(main.contains("setPositiveButton(\"지금 넘기기\")"))
        assertTrue(main.contains("setNegativeButton(\"나중에\""))
        // 설정에서 권한 허용 후 자동 ON 경로에서도 오디오 양보·안내
        val autoOn = main.substring(main.indexOf("private fun maybeCompleteMirrorNavEnable()"), main.indexOf("private fun mirrorMuted()"))
        assertTrue(autoOn.contains("releaseAudioForMirrorNow()"))
        assertTrue(autoOn.contains("maybePromptMirrorRelay()"))
        assertTrue(autoOn.contains("updateMirrorMainUi()"))
        // 앱 시작 시(ON 상태)에도 오디오 양보
        assertTrue(main.contains("if (isMirrorNavOn()) releaseAudioForMirrorNow()"))
        assertTrue(main.contains("private fun updateMirrorMainUi()"))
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
    fun `매니페스트 queries 에 순정 앱 패키지 4종과 스킴 4종이 등록돼 있다`() {
        val queries = manifest.substring(manifest.indexOf("<queries>"), manifest.indexOf("</queries>"))
        for (pkg in listOf("com.nhn.android.nmap", "com.skt.tmap.ku", "com.locnall.KimGiSa", "net.daum.android.map")) {
            assertTrue("package $pkg", queries.contains("<package android:name=\"$pkg\" />"))
        }
        for (scheme in listOf("nmap", "tmap", "kakaonavi", "kakaomap")) {
            assertTrue("scheme $scheme", queries.contains("android:scheme=\"$scheme\""))
        }
        // 음성 인식 쿼리는 그대로
        assertTrue(queries.contains("android.speech.RecognitionService"))
        // 패키지 가시성은 queries 안에만 — 추가 권한 없음
        assertFalse(manifest.contains("QUERY_ALL_PACKAGES"))
        // 접근성 서비스·화면 크롤링 금지
        assertFalse(manifest.contains("AccessibilityService"))
        assertFalse(manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertEquals(1, Regex("BIND_NOTIFICATION_LISTENER_SERVICE").findAll(manifest).count())
        // 공식 딥링크만 — 비공식 크롤링 흔적 없음
        assertFalse(launcher.contains("AccessibilityService"))
        assertFalse(appLauncher.contains("AccessibilityService"))
        assertTrue(launcher.contains("object ExternalNavLauncher"))
        assertTrue(appLauncher.contains("object ExternalNavAppLauncher"))
        assertTrue(appLauncher.contains("queryIntentActivities"))
        assertTrue(appLauncher.contains("Intent.ACTION_VIEW"))
        assertTrue(appLauncher.contains("Intent.FLAG_ACTIVITY_NEW_TASK"))
        assertTrue(appLauncher.contains("CATEGORY_BROWSABLE"))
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
        // 순정 내비 알림 연동 ON/OFF · 보조 차선 · 음소거
        assertTrue(detailXml.contains("@+id/switchMirrorNav"))
        assertTrue(detailXml.contains("@+id/switchMirrorLaneHint"))
        assertTrue(policy.contains("fun muteSelfVoiceInMirrorMode(mirrorModeOn: Boolean): Boolean = mirrorModeOn"))
        assertTrue(svc.contains("MirrorNavPolicy.muteSelfVoiceInMirrorMode(MirrorNavSetting.loadCached(applicationContext))"))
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
        // v5.4 보조 차선 게이트·카카오 보조 조회 그대로
        assertTrue(svc.contains("MirrorLaneHintClient.fetchHint("))
        assertTrue(svc.contains("applyMirrorOverlay("))
        // 버전
        assertTrue(phoneGradle.contains("versionCode = 54"))
        assertTrue(phoneGradle.contains("versionName = \"5.6\""))
        assertTrue(glassesGradle.contains("versionCode = 54"))
        assertTrue(glassesGradle.contains("versionName = \"5.6\""))
    }
}
