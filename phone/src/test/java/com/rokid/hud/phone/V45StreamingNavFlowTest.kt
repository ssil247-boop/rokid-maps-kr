package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * v4.5 **스트리밍 버튼 메인 이동 · 자동 해제 수정 · `길안내 시작` 버튼 흐름** 검증.
 *
 * 사용자 피드백(2026-12-19):
 * - "스트리밍 버튼을 지도 바깥쪽으로 빼. 지금 설정 창에 스트리밍 버튼이 있으니 스트리밍 버튼을 누르고 지도로 나오니까
 *    자동으로 스트리밍 버튼이 해제가 돼."
 * - "그런 문제점이 있어서 스트리밍 후에 내비 시작 버튼을 못 눌러."
 */
class V45StreamingNavFlowTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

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

    // ── 1. 스트리밍 상태 기계 ─────────────────────────────────────────────

    @Test
    fun `스트리밍 상태 - OFF 에서 연결 중을 거쳐 ON, 버튼 하나로 켜고 끈다`() {
        val off = StreamingControlPolicy.state(requested = false, bound = false, serviceReady = false)
        assertEquals(StreamingControlPolicy.State.OFF, off)
        assertEquals(StreamingControlPolicy.Action.START, StreamingControlPolicy.actionFor(off))
        assertFalse(StreamingControlPolicy.isOn(off))
        // v5.2 (#4): 스트리밍 ON/OFF 문구를 ROKID 연결 로 통일
        assertTrue(StreamingControlPolicy.chipLabel(off).contains("ROKID 연결"))
        assertFalse(StreamingControlPolicy.chipLabel(off).contains("스트리밍"))

        // 버튼을 누른 직후(서비스 시작·바인드 대기) — 이미 ON(X) 이 아니라 "연결 중"
        val connecting = StreamingControlPolicy.state(requested = true, bound = false, serviceReady = false)
        assertEquals(StreamingControlPolicy.State.CONNECTING, connecting)
        assertEquals(StreamingControlPolicy.Action.STOP, StreamingControlPolicy.actionFor(connecting))
        assertFalse(StreamingControlPolicy.isOn(connecting))
        assertTrue(StreamingControlPolicy.chipLabel(connecting).contains("연결 중"))

        // 바인드 전에는 서비스가 있어도 아직 연결 중
        assertEquals(
            StreamingControlPolicy.State.CONNECTING,
            StreamingControlPolicy.state(requested = true, bound = true, serviceReady = false)
        )

        // 바인드 + 서비스 준비 완료 → ON
        val on = StreamingControlPolicy.state(requested = true, bound = true, serviceReady = true)
        assertEquals(StreamingControlPolicy.State.ON, on)
        assertEquals(StreamingControlPolicy.Action.STOP, StreamingControlPolicy.actionFor(on))
        assertTrue(StreamingControlPolicy.isOn(on))
        // v6.4.1: 서버만 켜졌고 안경 소켓이 0대면 초록 `연결됨` 을 보이지 않는다 — `⏳ 안경 대기 (0대)`
        assertTrue(StreamingControlPolicy.chipLabel(on).contains("안경 대기"))
        assertTrue(StreamingControlPolicy.chipLabel(on, glassesClients = 1).contains("안경 연결됨 (1대)"))
        assertTrue(StreamingControlPolicy.statusLine(on, glassesClients = 1).contains("안경 연결됨"))
        assertTrue(StreamingControlPolicy.statusLine(on).contains("안경 대기"))
        assertTrue(StreamingControlPolicy.settingsStatusLabel(on).contains("메인 화면 위쪽"))

        // 상태별 색·문구가 구분된다
        assertTrue(StreamingControlPolicy.chipBackgroundColor(on) != StreamingControlPolicy.chipBackgroundColor(off))
        assertTrue(StreamingControlPolicy.chipBackgroundColor(connecting) != StreamingControlPolicy.chipBackgroundColor(off))
        assertTrue(StreamingControlPolicy.chipTextColor(on) != StreamingControlPolicy.chipTextColor(off))
        assertTrue(StreamingControlPolicy.settingsStatusLabel(off).contains("켤 수 있습니다"))
        assertTrue(StreamingControlPolicy.settingsStatusLabel(connecting).contains("연결 중"))

        // 연결이 끊기면(요청 false) ON 이었더라도 OFF
        assertEquals(
            StreamingControlPolicy.State.OFF,
            StreamingControlPolicy.state(requested = false, bound = true, serviceReady = true)
        )
    }

    @Test
    fun `안경 상태 줄 - ON · 연결 중 · OFF 를 구분하고 배터리 잔량을 유지한다`() {
        assertTrue(StreamingControlPolicy.glassesStatusText("Rokid", 80, StreamingControlPolicy.State.ON, 1) == "연결됨: Rokid · 배터리 80%")
        assertTrue(StreamingControlPolicy.glassesStatusText("Rokid", -1, StreamingControlPolicy.State.ON, 1) == "연결됨: Rokid")
        assertTrue(StreamingControlPolicy.glassesStatusText("Rokid", -1, StreamingControlPolicy.State.CONNECTING).startsWith("안경 연결 중…"))
        assertTrue(StreamingControlPolicy.glassesStatusText("Rokid", -1, StreamingControlPolicy.State.OFF) == "안경 미연결 (페어링: Rokid)")
        assertTrue(StreamingControlPolicy.glassesStatusText(null, -1, StreamingControlPolicy.State.OFF) == "안경 미연결")
        assertTrue(StreamingControlPolicy.glassesStatusText(null, -1, StreamingControlPolicy.State.ON, 1) == "안경 연결됨")
        // v6.4.1: 서버만 켜지고 안경 0대면 연결됨이 아니라 대기
        assertTrue(StreamingControlPolicy.glassesStatusText("Rokid", -1, StreamingControlPolicy.State.ON, 0).contains("안경 대기 (0대"))
    }

    // ── 2. 스트리밍 자동 해제(상태 복원) ──────────────────────────────────

    @Test
    fun `설정 창을 닫고 지도로 나와도 스트리밍 상태가 유지되고, 화면이 재생성돼도 서비스에 다시 붙어 ON 으로 복원한다`() {
        // ① 메인 헤더 스트리밍 버튼 ON → 서비스 시작·바인드
        var requested = true
        var bound = true
        var serviceReady = true
        var serviceRunning = true
        assertEquals(
            StreamingControlPolicy.State.ON,
            StreamingControlPolicy.state(requested, bound, serviceReady)
        )

        // ② 설정 창을 닫고 지도로 나옴 — 상태를 건드리지 않는다(닫기는 끄기가 아니다)
        assertEquals(
            StreamingControlPolicy.State.ON,
            StreamingControlPolicy.state(requested, bound, serviceReady)
        )

        // ③ 화면 재생성(Activity 재생성) — Activity 쪽은 requested=false, bound=false 로 새로 시작하지만
        //    서비스는 살아 있다. onResume 에서 서비스 생존을 보고 다시 바인드해 ON 으로 복원한다.
        requested = false
        bound = false
        serviceReady = false
        serviceRunning = true
        assertTrue(StreamingControlPolicy.shouldRestoreOnResume(bound, bindingRequested = false, serviceRunning))
        requested = true                       // syncStreamingStateOnResume(): 서비스 생존 → 요청 복원
        assertTrue(StreamingControlPolicy.shouldRestoreOnResume(bound, bindingRequested = false, serviceRunning))
        bound = true
        serviceReady = true                    // bindStreamingService → onServiceConnected
        assertEquals(
            StreamingControlPolicy.State.ON,
            StreamingControlPolicy.state(requested, bound, serviceReady)
        )

        // 이미 바인드했거나 바인드 요청 중이면 중복 복원하지 않는다
        assertFalse(StreamingControlPolicy.shouldRestoreOnResume(true, false, true))
        assertFalse(StreamingControlPolicy.shouldRestoreOnResume(false, true, true))
        assertFalse(StreamingControlPolicy.shouldRestoreOnResume(false, false, false))

        // 서비스는 살아 있는데 요청만 남아 바인드가 끊긴 경우에도 다시 붙는다
        assertTrue(StreamingControlPolicy.shouldRestoreOnResume(false, false, true))
    }

    @Test
    fun `서비스가 끝났는데 요청만 남은 경우 - 연결 타임아웃 뒤에는 OFF 로 정리하고 그 전에는 연결 중을 유지한다`() {
        // 방금 눌렀는데 아직 onStartCommand 전 — 아직 기다린다
        assertFalse(
            StreamingControlPolicy.shouldResetOnResume(
                requested = true, bound = false, bindingRequested = true,
                serviceRunning = false, elapsedMs = 1_000L
            )
        )
        assertFalse(
            StreamingControlPolicy.shouldResetOnResume(
                requested = true, bound = false, bindingRequested = false,
                serviceRunning = false, elapsedMs = 1_000L
            )
        )
        // 타임아웃 경과 + 서비스 없음 + 바인드 요청 없음 → OFF 로 정리
        assertTrue(
            StreamingControlPolicy.shouldResetOnResume(
                requested = true, bound = false, bindingRequested = false,
                serviceRunning = false, elapsedMs = StreamingControlPolicy.CONNECT_TIMEOUT_MS
            )
        )
        // 서비스가 살아 있으면 리셋하지 않는다
        assertFalse(
            StreamingControlPolicy.shouldResetOnResume(
                requested = true, bound = false, bindingRequested = false,
                serviceRunning = true, elapsedMs = 99_999L
            )
        )
        // 바인드 중일 때는 타임아웃 뒤에도 리셋하지 않는다(연결 타임아웃 러너가 따로 처리)
        assertFalse(
            StreamingControlPolicy.shouldResetOnResume(
                requested = true, bound = false, bindingRequested = true,
                serviceRunning = false, elapsedMs = 99_999L
            )
        )
        // 요청이 없으면 리셋할 것도 없다
        assertFalse(
            StreamingControlPolicy.shouldResetOnResume(
                requested = false, bound = false, bindingRequested = false,
                serviceRunning = false, elapsedMs = 99_999L
            )
        )

        // 연결 타임아웃 러너
        assertFalse(StreamingControlPolicy.shouldGiveUpConnecting(true, false, 4_999L))
        assertTrue(StreamingControlPolicy.shouldGiveUpConnecting(true, false, 5_000L))
        assertFalse(StreamingControlPolicy.shouldGiveUpConnecting(true, true, 9_999L))
        assertFalse(StreamingControlPolicy.shouldGiveUpConnecting(false, false, 9_999L))
    }

    // ── 3. 스트림 ON → 검색 → 길안내 시작 → 스트림 유지 ───────────────────

    @Test
    fun `스트림 ON 상태에서 목적지를 고르면 길안내 시작 버튼이 활성화되고, 시작 후에도 스트림은 계속 ON 이다`() {
        // ① 메인 스트리밍 버튼 ON
        val streamOn = StreamingControlPolicy.state(requested = true, bound = true, serviceReady = true)
        assertEquals(StreamingControlPolicy.State.ON, streamOn)

        // ② 목적지 선택 — 버튼 활성
        assertTrue(NavStartPolicy.isButtonEnabled(hasDestination = true, pending = false))
        assertFalse(NavStartPolicy.isButtonEnabled(hasDestination = false, pending = false))

        // ③ 길안내 시작 클릭 — 서비스·내비 매니저까지 준비돼 있으면 START
        val decision = NavStartPolicy.decide(
            hasDestination = true,
            streamingRequested = true,
            bound = true,
            serviceReady = true,
            navigationManagerReady = true,
            pending = false
        )
        assertEquals(NavStartPolicy.Decision.START, decision)
        assertNull(NavStartPolicy.guardMessage(decision, streamingRequested = true))

        // ④ 출발을 접수한 뒤(경로 계산 대기)에만 버튼이 잠긴다
        assertFalse(NavStartPolicy.isButtonEnabled(hasDestination = true, pending = true))
        assertEquals(
            NavStartPolicy.Decision.ALREADY_PENDING,
            NavStartPolicy.decide(true, true, true, true, true, pending = true)
        )

        // ⑤ 경로 계산 결과가 오면(showNavStatus → clearNavStartPending) 다시 눌릴 수 있고, 스트림 상태는 그대로 ON
        assertTrue(NavStartPolicy.isButtonEnabled(hasDestination = true, pending = false))
        assertEquals(
            StreamingControlPolicy.State.ON,
            StreamingControlPolicy.state(requested = true, bound = true, serviceReady = true)
        )

        // ⑥ 경로 오류가 나도 버튼은 다시 눌릴 수 있고 스트림은 그대로 ON
        assertTrue(NavStartPolicy.isButtonEnabled(hasDestination = true, pending = false))
        assertEquals(
            StreamingControlPolicy.State.ON,
            StreamingControlPolicy.state(requested = true, bound = true, serviceReady = true)
        )
    }

    @Test
    fun `길안내 시작 클릭 가드 - 스트림 꺼짐·연결 준비 전에는 버튼을 잠그지 않고 안내만 띄운다`() {
        // 스트림이 꺼져 있으면: 버튼은 계속 활성, 누르면 안내 문구
        assertEquals(
            NavStartPolicy.Decision.NEEDS_STREAMING,
            NavStartPolicy.decide(true, streamingRequested = false, bound = false, serviceReady = false, navigationManagerReady = false, pending = false)
        )
        assertTrue(NavStartPolicy.isButtonEnabled(hasDestination = true, pending = false))
        assertNotNull(NavStartPolicy.guardMessage(NavStartPolicy.Decision.NEEDS_STREAMING, streamingRequested = false))
        assertTrue(NavStartPolicy.guardMessage(NavStartPolicy.Decision.NEEDS_STREAMING, false)!!.contains("ROKID 연결"))

        // 스트림은 켰는데 아직 바인드 전
        assertEquals(
            NavStartPolicy.Decision.SERVICE_NOT_READY,
            NavStartPolicy.decide(true, streamingRequested = true, bound = false, serviceReady = false, navigationManagerReady = false, pending = false)
        )
        assertTrue(NavStartPolicy.isButtonEnabled(hasDestination = true, pending = false))
        assertTrue(NavStartPolicy.guardMessage(NavStartPolicy.Decision.SERVICE_NOT_READY, true)!!.contains("준비 중"))

        // 바인드는 됐는데 서비스 내비게이션 매니저가 아직 null (onStartCommand 초기화 전)
        assertEquals(
            NavStartPolicy.Decision.SERVICE_NOT_READY,
            NavStartPolicy.decide(true, streamingRequested = true, bound = true, serviceReady = true, navigationManagerReady = false, pending = false)
        )
        // 서비스 인스턴스는 있는데 준비 전
        assertEquals(
            NavStartPolicy.Decision.SERVICE_NOT_READY,
            NavStartPolicy.decide(true, streamingRequested = true, bound = true, serviceReady = false, navigationManagerReady = false, pending = false)
        )

        // 목적지가 없으면 비활성
        assertEquals(
            NavStartPolicy.Decision.NO_DESTINATION,
            NavStartPolicy.decide(false, true, true, true, true, pending = false)
        )
        assertFalse(NavStartPolicy.isButtonEnabled(hasDestination = false, pending = false))
        assertNull(NavStartPolicy.guardMessage(NavStartPolicy.Decision.NO_DESTINATION, true))
        assertNull(NavStartPolicy.guardMessage(NavStartPolicy.Decision.START, true))
    }

    @Test
    fun `길안내 시작 타임아웃 - 경로 계산 응답이 없으면 12초 뒤 대기 상태를 풀고 다시 누를 수 있게 한다`() {
        val t0 = 1_000_000L
        assertFalse(NavStartPolicy.isStale(0L, t0 + 99_999L))
        assertFalse(NavStartPolicy.isStale(t0, t0 + 11_999L))
        assertTrue(NavStartPolicy.isStale(t0, t0 + 12_000L))
        assertTrue(NavStartPolicy.isStale(t0, t0 + 30_000L))
        assertTrue(NavStartPolicy.ROUTE_START_TIMEOUT_MS == 12_000L)
        assertTrue(NavStartPolicy.timeoutNotice().contains("길안내 시작"))
        // 타임아웃이 지나도 스트림 상태는 ON 그대로
        assertEquals(
            StreamingControlPolicy.State.ON,
            StreamingControlPolicy.state(requested = true, bound = true, serviceReady = true)
        )
    }

    // ── 4. 레이아웃 배치 ─────────────────────────────────────────────────

    @Test
    fun `스트리밍 버튼은 메인 헤더 ⚙️ 왼쪽에 하나만 있고, 설정 창에는 읽기 전용 상태만 남긴다`() {
        val mainXml = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        val updateXml = repoFile("phone/src/main/res/layout/settings_panel_update.xml").readText()
        val main = parseXml("phone/src/main/res/layout/activity_main.xml")
        val update = parseXml("phone/src/main/res/layout/settings_panel_update.xml")

        val mainIds = idsIn(main)
        val updateIds = idsIn(update)

        // 메인 헤더에 btnStart · btnSettings 가 있고 btnStart 가 ⚙️ 왼쪽(앞)에 위치
        assertTrue("메인 헤더 스트리밍 버튼 btnStart", "btnStart" in mainIds)
        assertTrue("메인 헤더 설정 버튼 btnSettings", "btnSettings" in mainIds)
        val idxStream = mainXml.indexOf("@+id/btnStart")
        val idxGear = mainXml.indexOf("@+id/btnSettings")
        val idxHeader = mainXml.indexOf("android:paddingStart=\"16dp\"")
        assertTrue("btnStart 가 btnSettings 보다 앞", idxStream in 0 until idxGear)
        assertTrue("헤더 안에 위치", idxHeader in 0 until idxStream)
        assertTrue("메인 activity_main 에 btnStart", "btnStart" in mainIds)

        // 헤더 제목·버튼이 모두 mainRoot 안에 있고, 설정 오버레이 안에는 btnStart 가 없다
        val mainRootStart = mainXml.indexOf("@+id/mainRoot")
        val settingsStart = mainXml.indexOf("@+id/settingsOverlay")
        assertTrue(mainRootStart in 0 until idxStream && idxGear < settingsStart)

        // btnStart 문구·배경은 메인 칩 스타일 (v5.2 #4: 문구는 🔗 ROKID 연결)
        assertTrue(mainXml.contains("@drawable/bg_stream_chip"))
        assertTrue(mainXml.contains("🔗 ROKID 연결"))
        assertFalse(mainXml.contains("📡 스트리밍 OFF"))

        // 설정 패널에서는 버튼을 제거하고 상태 표시만 남긴다
        assertFalse("설정 펌업 탭에 btnStart 중복 버튼이 있으면 안 된다", "btnStart" in updateIds)
        assertTrue("설정 펌업 탭에 스트리밍 상태 표시", "streamingStatusText" in updateIds)
        assertTrue(updateXml.contains("streamingStatusText"))
        assertTrue(repoFile("phone/src/main/res/layout/settings_panel_update.xml").readText().contains("스트리밍 OFF"))

        // 전체 레이아웃에서 @+id/btnStart 는 딱 한 곳(메인 헤더)
        val layoutDir = repoFile("phone/src/main/res/layout")
        val occurrences = layoutDir.listFiles()
            ?.filter { it.extension == "xml" }
            ?.sumOf { f -> Regex("@\\+id/btnStart\\b").findAll(f.readText()).count() } ?: 0
        assertEquals("btnStart 레이아웃 선언은 메인 하나뿐", 1, occurrences)

        // ⚙️ 드롭다운 4줄·길안내 시작 버튼은 그대로
        val popup = parseXml("phone/src/main/res/layout/popup_settings_menu.xml")
        val menuIds = idsIn(popup)
        assertEquals(setOf("menuDetail", "menuApi", "menuUpdate", "menuSupport"), menuIds)
        assertTrue("btnNavigate" in mainIds)
        assertTrue("routeCard" in mainIds)
    }

    // ── 5. 코드 배선 ─────────────────────────────────────────────────────

    @Test
    fun `배선 - 설정 닫기·복귀 때 스트리밍 상태를 다시 맞추고 길안내 시작 버튼은 모든 종료 경로에서 풀린다`() {
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()

        // 스트리밍 상태 정책을 실제로 사용한다
        assertTrue(src.contains("StreamingControlPolicy.state(streaming, bound, service != null)"))
        assertTrue(src.contains("StreamingControlPolicy.actionFor(state)"))
        assertTrue(src.contains("StreamingControlPolicy.chipLabel(state, glassesClients)"))
        assertTrue(src.contains("streamingStatusText.text = StreamingControlPolicy.settingsStatusLabel(state, glassesClients)"))

        // 설정 닫기(지도 복귀)는 스트리밍을 끄지 않고, 상태를 실제 서비스와 다시 맞춘다
        val closeSettings = Regex("""private fun closeSettings\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue("closeSettings 본문", closeSettings.contains("settingsOverlay.visibility = View.GONE"))
        assertTrue("closeSettings → 상태 동기화", closeSettings.contains("syncStreamingStateOnResume()"))
        assertFalse("closeSettings 는 스트리밍을 끄지 않는다", closeSettings.contains("stopStreamingAndDisconnect"))
        assertFalse("closeSettings 는 streaming=false 하지 않는다", closeSettings.contains("streaming = false"))

        // v5.8 (2): onBackPressed 는 설정 뒤로가기 규칙(직전 단계 복귀)을 따르고 스트리밍은 끄지 않는다
        val onBack = Regex("""override fun onBackPressed\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(onBack.contains("settingsBackPressed()"))
        assertFalse(onBack.contains("stopStreamingAndDisconnect"))
        val backFn = Regex("""private fun settingsBackPressed\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue("뒤로가기 → 직전 단계(⚙️ 설정 드롭다운) 복귀", backFn.contains("showSettingsPopup()"))
        assertTrue("뒤로가기 → 패널 닫기", backFn.contains("closeSettings()"))
        assertFalse(backFn.contains("stopStreamingAndDisconnect"))

        // onResume · onCreate 이후 실제 서비스와 동기화
        val onResume = Regex("""override fun onResume\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue("onResume → syncStreamingStateOnResume", onResume.contains("syncStreamingStateOnResume()"))
        assertTrue("onResume → refreshNavStartButtonEnabled", onResume.contains("refreshNavStartButtonEnabled()"))

        // 서비스 생존 플래그로 화면 재생성 뒤 복원
        assertTrue(svc.contains("fun isServiceRunning(): Boolean"))
        assertTrue(svc.contains("processRunning = true"))
        assertTrue(svc.contains("processRunning = false"))
        assertTrue(src.contains("HudStreamingService.isServiceRunning()"))
        assertTrue(src.contains("StreamingControlPolicy.shouldRestoreOnResume(bound, bindingRequested, serviceAlive)"))

        // 시작·연결 타임아웃·끊기
        val startStreaming = Regex("""private fun startStreaming\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(startStreaming.contains("bindStreamingService()"))
        assertTrue(startStreaming.contains("streamingConnectTimeoutRunnable"))
        assertTrue(startStreaming.contains("StreamingControlPolicy.CONNECT_TIMEOUT_MS"))
        assertTrue(src.contains("private fun bindStreamingService(): Boolean"))

        val stopStreaming = Regex("""private fun stopStreamingAndDisconnect\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(stopStreaming.contains("clearNavStartPending()"))
        assertTrue(stopStreaming.contains("bindingRequested = false"))
        assertTrue(stopStreaming.contains("streaming = false"))

        // 서비스가 스스로 끝나면(시간 초과) 화면도 OFF 로 복귀
        assertTrue(svc.contains("uiCallback?.onStreamingServiceStopped()"))
        assertTrue(src.contains("override fun onStreamingServiceStopped()"))

        // ── 길안내 시작 버튼: 직접 비활성화하지 않고 정책으로만 잠근다 ──
        assertTrue(src.contains("NavStartPolicy.decide("))
        assertTrue(src.contains("NavStartPolicy.isButtonEnabled(selectedDest != null, navStartPending)"))
        assertFalse("btnNavigate.isEnabled = false 직접 호출이 남아 있으면 안 된다", src.contains("btnNavigate.isEnabled = false"))
        assertTrue("타임아웃 러너", src.contains("navStartTimeoutRunnable"))
        assertTrue("타임아웃 상수", src.contains("NavStartPolicy.ROUTE_START_TIMEOUT_MS"))

        val startNav = Regex("""private fun startNavigation\(\) \{([\s\S]*?)\n    \}\n""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(startNav.contains("syncStreamingStateOnResume()"))
        assertTrue(startNav.contains("NavStartPolicy.decide("))
        assertTrue(startNav.contains("NavStartPolicy.guardMessage(decision, streaming)"))
        assertTrue(startNav.contains("refreshNavStartButtonEnabled()"))
        assertTrue(startNav.contains("uiStateHandler.postDelayed(navStartTimeoutRunnable"))
        assertTrue(startNav.contains("clearNavStartPending()"))

        // 종료·오류·초기화 경로 모두에서 pending 을 풀고 버튼을 되살린다
        val hideNav = Regex("""private fun hideNavUi\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(hideNav.contains("clearNavStartPending()"))
        val showNav = Regex("""private fun showNavStatus\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(showNav.contains("clearNavStartPending()"))
        val resetNav = Regex("""private fun resetNavUi\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(resetNav.contains("clearNavStartPending()"))
        val clearPending = Regex("""private fun clearNavStartPending\(\) \{([\s\S]*?)\n    \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(clearPending.contains("navStartPending = false"))
        assertTrue(clearPending.contains("uiStateHandler.removeCallbacks(navStartTimeoutRunnable)"))
        assertTrue(clearPending.contains("refreshNavStartButtonEnabled()"))

        // onNavigationError 도 대기 해제
        val navError = Regex("""override fun onNavigationError\(message: String\) \{([\s\S]*?)\n        \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(navError.contains("clearNavStartPending()"))

        // onServiceDisconnected 도 해제
        val disconnected = Regex("""override fun onServiceDisconnected\(name: ComponentName\?\) \{([\s\S]*?)\n        \}""").find(src)?.groupValues?.get(1) ?: ""
        assertTrue(disconnected.contains("clearNavStartPending()"))
        assertTrue(disconnected.contains("streaming = false"))
    }
}
