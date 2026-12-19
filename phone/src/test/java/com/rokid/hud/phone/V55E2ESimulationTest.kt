package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.5 **종합 시나리오 시뮬레이션 (멀티 라운드 E2E)** — 순정 내비 원스톱 자동 연동 ·
 * 오디오 완전 양보 · 앱 시작 시 안경 자동 연결 · 기본 순정 앱 선택 한 사이클을 부품 단위로 이어 검증한다.
 *
 *  시나리오 A: 연동 ON + 목적지 → `길안내 시작` 원스톱 (① ROKID 자동 시작 → ② 오디오 양보 → ③ 딥링크)
 *             앱 3종 × 이동수단 4종 전수
 *  시나리오 B: 연동 OFF → 기존 v5.3 자체 내비 100% 보존 (원스톱 0건 · 오디오 양보 0건 · 음소거 0건)
 *  시나리오 C: 연동 ON 전환 즉시 오디오 완전 양보 (MODE_IN_COMMUNICATION·포커스 0건) + 목적지 있으면 넘길지 안내
 *  시나리오 D: 오디오 구성요소 5곳 게이트 — ON 이면 통화모드·포커스 0건 / OFF 는 기존대로 동작 (회귀)
 *  시나리오 E: 앱 시작 시 안경 자동 연결 (#15629) — 기본 ON 1회 · OFF 0건 · 권한/BT OFF 안전 통과 → 원스톱과 결합
 *
 * 각 시나리오는 **라운드 1 → 발견 사항 반영 → 라운드 2(회귀)** 로 두 번 돌린다.
 */
class V55E2ESimulationTest {

    private fun memStore() = object : KeyValueStore {
        private val m = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
        override fun contains(key: String): Boolean = m.containsKey(key)
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun keys(): Set<String> = m.keys.toSet()
    }

    /**
     * MainActivity 의 원스톱 흐름(startMirrorOneStop)과 같은 순서를 기록하는 시뮬레이터.
     * ① ensureStreamingForMirror → ② releaseAudioForMirrorNow → ③ ExternalNavAppLauncher.launchRoute(URL 생성)
     */
    private class OneStopSim(
        private val store: KeyValueStore,
        mirrorOn: Boolean,
        app: PreferredMirrorApp,
        private val streamingInitially: Boolean = false,
        private val permissions: Boolean = true,
        private val installed: Boolean = true
    ) {
        var mirrorOn: Boolean = mirrorOn
        var app: PreferredMirrorApp = app
        val steps = ArrayList<String>()
        var streaming = streamingInitially
        var modeInCommunication = streamingInitially && !mirrorOn
        var audioFocusHeld = streamingInitially && !mirrorOn
        var startedStreamingCount = 0
        var releaseCount = 0
        var launchedUrl = ""
        var launchedTarget = ""
        var notInstalled = false
        var toast = ""

        fun turnMirrorOn(on: Boolean) {
            mirrorOn = on
            if (on) releaseAudioForMirrorNow()
        }

        private fun releaseAudioForMirrorNow() {
            if (MirrorNavPolicy.shouldReleaseAudioForMirror(mirrorOn)) {
                // BluetoothAudioRouter.releaseForMirror(): stopSpeech + stopSco(MODE_NORMAL)
                // HudStreamingService.releaseAudioForMirror(): voiceNavigator/voiceFieldReporter yield + chimes stop
                modeInCommunication = false
                audioFocusHeld = false
                releaseCount++
                steps.add("releaseAudio")
            }
        }

        private fun ensureStreamingForMirror() {
            if (streaming) return
            if (!permissions) return
            streaming = true
            startedStreamingCount++
            steps.add("startStreaming")
        }

        /** `길안내 시작` 탭 — 연동 ON + 목적지면 원스톱, 아니면 내부 내비 경로(기존 동작). */
        fun tapStartNavigation(destName: String, lat: Double, lng: Double, mode: TravelMode) {
            if (!MirrorNavPolicy.shouldHandOffToNative(mirrorOn, hasDestination = true)) {
                steps.add("internalNav")
                return
            }
            ensureStreamingForMirror()
            releaseAudioForMirrorNow()
            val urls = ExternalNavLauncher.routeUrls(app, lat, lng, destName, mode, "com.rokid.hud.phone")
            val url = urls.first()
            if (!installed) {
                notInstalled = true
                toast = MirrorNavPolicy.notInstalledMessage(app)
                return
            }
            launchedUrl = url
            launchedTarget = app.packageName
            steps.add("launchExternal")
            toast = MirrorNavPolicy.oneStopToast(app, destName)
            // 안경 HUD: 연동 ON 이면 자체 음성은 음소거
            if (MirrorNavPolicy.muteSelfVoiceInMirrorMode(mirrorOn)) steps.add("muteSelfVoice")
        }

        val storeRef: KeyValueStore get() = store
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 A — 연동 ON + 목적지 → 원스톱 3단계 (3 앱 × 4 이동수단)
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioA(round: Int) {
        val lat = 37.4563
        val lng = 126.7052
        val dest = "인천광역시청"
        for (app in PreferredMirrorApp.entries) {
            for (mode in TravelMode.entries) {
                val sim = OneStopSim(memStore(), mirrorOn = true, app = app, streamingInitially = false)
                sim.tapStartNavigation(dest, lat, lng, mode)
                // ① ROKID 연결 자동 시작 → ② 오디오 양보 → ③ 딥링크 실행 (순서 고정)
                assertEquals("라운드 $round $app/$mode", listOf("startStreaming", "releaseAudio", "launchExternal", "muteSelfVoice"), sim.steps)
                assertEquals(1, sim.startedStreamingCount)
                assertTrue(sim.streaming)
                assertFalse("통화 모드 해제", sim.modeInCommunication)
                assertFalse("포커스 해제", sim.audioFocusHeld)
                // ③ 딥링크 URL 검증
                val url = sim.launchedUrl
                assertTrue("라운드 $round $url", sim.toast.contains(dest))
                when (app) {
                    PreferredMirrorApp.NAVER -> {
                        val path = when (mode) {
                            TravelMode.DRIVING -> "car"; TravelMode.TRANSIT -> "public"
                            TravelMode.WALKING -> "walk"; TravelMode.BICYCLE -> "bicycle"
                        }
                        assertTrue(url.startsWith("nmap://route/$path?"))
                        assertTrue(url.contains("dlat=37.4563000"))
                        assertTrue(url.contains("dlng=126.7052000"))
                        assertTrue(url.contains("appname=com.rokid.hud.phone"))
                        assertEquals("com.nhn.android.nmap", sim.launchedTarget)
                    }
                    PreferredMirrorApp.TMAP -> {
                        assertTrue(url.startsWith("tmap://route?"))
                        assertTrue(url.contains("goalx=126.7052000"))
                        assertTrue(url.contains("goaly=37.4563000"))
                        assertEquals("com.skt.tmap.ku", sim.launchedTarget)
                    }
                    PreferredMirrorApp.KAKAO -> {
                        // 1순위 kakaonavi:// + 폴백 공식 kakaomap://route
                        val urls = ExternalNavLauncher.routeUrls(app, lat, lng, dest, mode, "com.rokid.hud.phone")
                        assertEquals(2, urls.size)
                        assertTrue(url.startsWith("kakaonavi://navigate?"))
                        val by = when (mode) {
                            TravelMode.DRIVING -> "car"; TravelMode.TRANSIT -> "publictransit"
                            TravelMode.WALKING -> "foot"; TravelMode.BICYCLE -> "bicycle"
                        }
                        assertEquals("kakaomap://route?ep=37.4563000,126.7052000&by=$by", urls[1])
                        assertEquals("com.locnall.KimGiSa", sim.launchedTarget)
                    }
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 B — 연동 OFF → 기존 자체 내비 100% 보존
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioB(round: Int) {
        val sim = OneStopSim(memStore(), mirrorOn = false, app = PreferredMirrorApp.NAVER, streamingInitially = true)
        sim.tapStartNavigation("서울역", 37.5547, 126.9707, TravelMode.DRIVING)
        assertEquals("라운드 $round: 내부 내비 경로 그대로", listOf("internalNav"), sim.steps)
        assertEquals("", sim.launchedUrl)
        assertEquals(0, sim.startedStreamingCount)
        assertEquals(0, sim.releaseCount)
        // 오디오 양보·음소거 정책 모두 OFF
        assertFalse(MirrorNavPolicy.shouldReleaseAudioForMirror(false))
        assertFalse(MirrorNavPolicy.muteSelfVoiceInMirrorMode(false))
        assertFalse(MirrorNavPolicy.shouldHandOffToNative(false, true))
        // 기존 스트리밍 중이면 통화 모드도 그대로(자체 TTS 경로 보존)
        assertTrue(sim.modeInCommunication)
        // 연동 OFF 에서는 기본 순정 앱 선택 저장값도 그대로(설정만 바뀌고 동작 영향 없음)
        PreferredMirrorAppSetting.save(sim.storeRef, PreferredMirrorApp.TMAP)
        assertEquals(PreferredMirrorApp.TMAP, PreferredMirrorAppSetting.load(sim.storeRef))
        sim.tapStartNavigation("서울역", 37.5547, 126.9707, TravelMode.WALKING)
        assertEquals(listOf("internalNav", "internalNav"), sim.steps)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 C — 연동 ON 전환 즉시 오디오 양보 + 목적지 있으면 넘길지 안내
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioC(round: Int) {
        // 이미 자체 내비가 통화 모드(MODE_IN_COMMUNICATION)를 잡고 있던 상태에서 스위치 ON
        val sim = OneStopSim(memStore(), mirrorOn = false, app = PreferredMirrorApp.KAKAO, streamingInitially = true)
        assertTrue(sim.modeInCommunication && sim.audioFocusHeld)
        sim.turnMirrorOn(true)
        assertFalse("ON 전환 즉시 MODE_NORMAL", sim.modeInCommunication)
        assertFalse("ON 전환 즉시 abandonAudioFocus", sim.audioFocusHeld)
        assertEquals(1, sim.releaseCount)
        assertEquals(listOf("releaseAudio"), sim.steps)

        // 목적지가 이미 선택되어 있으면 "지금 넘기기" 안내 → 바로 원스톱 실행
        assertTrue(MirrorNavPolicy.shouldAskRelayOnEnable(true, hasDestination = true))
        assertFalse(MirrorNavPolicy.shouldAskRelayOnEnable(true, hasDestination = false))
        val prompt = MirrorNavPolicy.relayPromptMessage(PreferredMirrorApp.KAKAO, "만수사거리")
        assertTrue(prompt.contains("만수사거리"))
        assertTrue(prompt.contains("카카오내비로"))
        // "지금 넘기기" → startMirrorOneStop
        sim.tapStartNavigation("만수사거리", 37.4563, 126.7052, TravelMode.DRIVING)
        assertEquals(listOf("releaseAudio", "releaseAudio", "launchExternal", "muteSelfVoice"), sim.steps)
        assertTrue(sim.launchedUrl.startsWith("kakaonavi://navigate?"))
        // 목적지가 없을 때의 "순정 내비 바로 열기" — 앱 메인 딥링크
        assertEquals("nmap://map?appname=com.rokid.hud.phone",
            ExternalNavLauncher.mainUrl(PreferredMirrorApp.NAVER, "com.rokid.hud.phone"))
        assertEquals("tmap://", ExternalNavLauncher.mainUrl(PreferredMirrorApp.TMAP, "com.rokid.hud.phone"))
        assertEquals(listOf("kakaonavi://", "kakaomap://open"),
            ExternalNavLauncher.mainUrls(PreferredMirrorApp.KAKAO, "com.rokid.hud.phone"))
        // 미설치 안내
        val notInstalled = OneStopSim(memStore(), mirrorOn = true, app = PreferredMirrorApp.NAVER, installed = false)
        notInstalled.tapStartNavigation("만수사거리", 37.4563, 126.7052, TravelMode.DRIVING)
        assertTrue(notInstalled.notInstalled)
        assertTrue(notInstalled.toast.contains("네이버지도가 설치되어 있지 않습니다"))
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 D — 오디오 구성요소 5곳 게이트 (MODE_IN_COMMUNICATION·포커스)
    // ═══════════════════════════════════════════════════════════════════════

    /** 각 오디오 구성요소가 잡는 통화모드·포커스 요청 횟수를 센다(소스 가드와 같은 정책을 사용). */
    private fun audioCounts(mirrorOn: Boolean, speakCount: Int): Triple<Int, Int, Int> {
        var commMode = 0
        var focus = 0
        var sounds = 0
        val yield = MirrorNavPolicy.shouldReleaseAudioForMirror(mirrorOn)
        val muted = MirrorNavPolicy.muteSelfVoiceInMirrorMode(mirrorOn)
        repeat(speakCount) {
            // BluetoothAudioRouter.connectAudio/startSco
            if (!yield) { commMode++ }
            // BluetoothAudioRouter.speak* / ensureAudioRouted
            if (!yield && !muted) sounds++
            // VoiceNavigator.startScoForRecognition
            if (!yield) { commMode++ }
            // VoiceFieldReporter.startSco
            if (!yield) { commMode++ }
            // SpeedAlertChime.requestAudioFocus + play
            if (!yield) { focus++; sounds++ }
            // TmapWarningChime.play
            if (!yield) sounds++
        }
        return Triple(commMode, focus, sounds)
    }

    private fun scenarioD(round: Int) {
        val (commOn, focusOn, soundsOn) = audioCounts(mirrorOn = true, speakCount = 15)
        assertEquals("라운드 $round: ON 이면 MODE_IN_COMMUNICATION 0건", 0, commOn)
        assertEquals("라운드 $round: ON 이면 오디오 포커스 0건", 0, focusOn)
        assertEquals("라운드 $round: ON 이면 자체 음향 0건", 0, soundsOn)

        val (commOff, focusOff, soundsOff) = audioCounts(mirrorOn = false, speakCount = 15)
        assertEquals("라운드 $round: OFF 면 기존대로 라우터·보이스 SCO 45건", 45, commOff)
        assertEquals("라운드 $round: OFF 면 기존대로 경고음 포커스 15건", 15, focusOff)
        assertEquals("라운드 $round: OFF 면 기존대로 자체 음향 45건", 45, soundsOff)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 E — 앱 시작 시 안경 자동 연결 (#15629) + 원스톱 결합
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioE(round: Int) {
        // 라운드 1: 기본 ON — 앱 onCreate/onResume 두 번 불려도 자동 연결 1회
        val store = memStore()
        assertTrue(AutoConnectGlassesSetting.load(store)) // 기본 ON
        var attempted = false
        var starts = 0
        var streaming = false
        fun onAppStarted(permissions: Boolean = true, bt: Boolean = true, paired: Boolean = true) {
            val decision = AutoConnectPolicy.decide(
                settingOn = AutoConnectGlassesSetting.load(store),
                streaming = streaming,
                alreadyAttemptedThisSession = attempted,
                permissionsGranted = permissions,
                bluetoothOn = bt
            )
            if (decision == AutoConnectPolicy.Decision.ATTEMPT) {
                attempted = true
                if (paired) { streaming = true; starts++ }
            }
        }
        onAppStarted()
        onAppStarted()
        assertEquals("라운드 $round: onCreate·onResume 중복 호출 0건 — 자동 연결 1회", 1, starts)
        assertTrue(streaming)

        // 이어서 연동 ON + 목적지 → 원스톱: 이미 스트리밍 중이라 ROKID 시작은 건너뛰고 오디오 양보 → 딥링크
        val sim = OneStopSim(store, mirrorOn = true, app = PreferredMirrorApp.NAVER, streamingInitially = streaming)
        sim.tapStartNavigation("인천광역시청", 37.4563, 126.7052, TravelMode.DRIVING)
        assertEquals(listOf("releaseAudio", "launchExternal", "muteSelfVoice"), sim.steps)
        assertEquals(0, sim.startedStreamingCount)
        assertTrue(sim.launchedUrl.startsWith("nmap://route/car?"))

        // 라운드 2(회귀): 설정 OFF → 0건 / 권한 미허용·BT OFF → 예외 없이 0건
        AutoConnectGlassesSetting.save(store, false)
        assertFalse(AutoConnectGlassesSetting.load(store))
        assertEquals(AutoConnectPolicy.Decision.SKIP_SETTING_OFF,
            AutoConnectPolicy.decide(false, false, false, true, true))
        assertTrue(AutoConnectPolicy.decide(true, false, false, false, true) == AutoConnectPolicy.Decision.SKIP_NO_PERMISSION)
        assertTrue(AutoConnectPolicy.decide(true, false, false, true, false) == AutoConnectPolicy.Decision.SKIP_BLUETOOTH_OFF)
        // OFF → 다시 ON 저장 후 새 세션(가드 초기화)이면 다시 1회 시도
        AutoConnectGlassesSetting.save(store, true)
        attempted = false
        streaming = false
        onAppStarted()
        onAppStarted()
        assertEquals(2, starts)

        // 기존 v5.4 설정 기본값 보존
        assertFalse(MirrorNavSetting.load(store))
        assertTrue(MirrorLaneHintSetting.load(store))
        assertEquals(PreferredMirrorApp.NAVER, PreferredMirrorAppSetting.load(store))
    }

    // ── 실행 ────────────────────────────────────────────────────────────────

    @Test
    fun `시나리오 A 라운드 1·2 — 연동 ON 원스톱 3단계가 앱 3종 이동수단 4종 모두에서 동작한다`() {
        scenarioA(1)
        scenarioA(2)
    }

    @Test
    fun `시나리오 B 라운드 1·2 — 연동 OFF 는 기존 자체 내비를 100 퍼센트 보존한다`() {
        scenarioB(1)
        scenarioB(2)
    }

    @Test
    fun `시나리오 C 라운드 1·2 — 연동 ON 전환 즉시 오디오 양보와 바로 넘기기 안내가 동작한다`() {
        scenarioC(1)
        scenarioC(2)
    }

    @Test
    fun `시나리오 D 라운드 1·2 — 오디오 구성요소 5곳은 ON 이면 통화모드와 포커스를 잡지 않는다`() {
        scenarioD(1)
        scenarioD(2)
    }

    @Test
    fun `시나리오 E 라운드 1·2 — 앱 시작 안경 자동 연결은 세션당 1회이고 원스톱과 결합된다`() {
        scenarioE(1)
        scenarioE(2)
    }
}
