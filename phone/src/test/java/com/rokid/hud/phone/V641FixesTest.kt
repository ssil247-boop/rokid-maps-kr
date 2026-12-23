package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.4.1 핫픽스 단위 테스트(JVM).
 *  1) 거짓 `ROKID 연결됨` 수정 — 안경 소켓 0대 `⏳ 안경 대기 (0대)` vs 1대 이상만 초록 `🔗 안경 연결됨 (N대)`
 *  2) 출발 전 NETWORK_PROVIDER 1회 폴백 정책(정확도·나이·국내·GPS fix 후 금지)
 *  3) 소스 배선(폰 hello_ack·모의주행 캐시/guideSeq·하단 안경전송 줄·타이틀 배지·이동수단 1줄 칩)
 *  4) 피드백 기본 비공개 저장소 `ssil247-boop/Balni-navi-feedback-`(토큰 하드코딩 0)
 */
class V641FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    @Test
    fun `V641_1 폰 서버만 켜지고 안경 소켓이 0대면 연결됨이 아니라 안경 대기 0대이고 1대 이상만 초록 연결됨이다`() {
        val on = StreamingControlPolicy.State.ON
        val off = StreamingControlPolicy.State.OFF
        assertEquals("⏳ 안경 대기 (0대)", StreamingControlPolicy.chipLabel(on, 0))
        assertEquals("🔗 안경 연결됨 (1대)", StreamingControlPolicy.chipLabel(on, 1))
        assertEquals("🔗 안경 연결됨 (2대)", StreamingControlPolicy.chipLabel(on, 2))
        // 0대가 초록이 아니다 — 주황, 1대 이상만 초록
        assertEquals(0xFFFFB74D.toInt(), StreamingControlPolicy.chipBackgroundColor(on, 0))
        assertEquals(0xFF00E676.toInt(), StreamingControlPolicy.chipBackgroundColor(on, 1))
        assertTrue(StreamingControlPolicy.chipBackgroundColor(on, 0) != StreamingControlPolicy.chipBackgroundColor(on, 1))
        assertEquals(0xFF252A2E.toInt(), StreamingControlPolicy.chipBackgroundColor(off, 0))
        assertTrue(StreamingControlPolicy.statusLine(on, 0).contains("안경 대기 (0대)"))
        assertTrue(StreamingControlPolicy.statusLine(on, 1).contains("안경 연결됨 (1대)"))
        assertTrue(StreamingControlPolicy.settingsStatusLabel(on, 0).contains("안경 대기 (0대)"))
        assertTrue(StreamingControlPolicy.settingsStatusLabel(on, 1).contains("안경 연결됨 (1대)"))
        assertTrue(StreamingControlPolicy.glassesStatusText("Rokid", -1, on, 0).startsWith("안경 대기 (0대"))
        assertEquals("연결됨: Rokid", StreamingControlPolicy.glassesStatusText("Rokid", -1, on, 1))
        // 하단 상태줄: `안경전송 N대 · 연결 단계`
        assertEquals("안경전송 0대 · 안경 미연결", StreamingControlPolicy.linkStageLine(0, ""))
        assertEquals("안경전송 1대 · 연결됨·대기", StreamingControlPolicy.linkStageLine(1, ""))
        assertEquals("안경전송 1대 · 경로 전송 완료 80pt", StreamingControlPolicy.linkStageLine(1, "경로 전송 완료 80pt"))
        assertEquals("안경전송 0대 · 안경 미연결", StreamingControlPolicy.linkStageLine(-3, ""))
    }

    @Test
    fun `V641_2 출발 전 기지국_WiFi 초기 위치는 GPS fix 전무·정확도 3km 이내·10분 이내·국내일 때만 허용하고 GPS fix 가 오면 금지한다`() {
        // 정상: GPS fix 없음, network, 정확도 800m, 1분 전, 국내
        assertTrue(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", 800f, 60_000L, true))
        assertTrue(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "NETWORK", 3_000f, 0L, true))
        // GPS fix 가 한 번이라도 있으면 절대 금지(v5.9 원칙)
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(true, "network", 50f, 1_000L, true))
        // network provider 만
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "gps", 50f, 1_000L, true))
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "fused", 50f, 1_000L, true))
        // 정확도 모름/너무 나쁨
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", 0f, 1_000L, true))
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", -1f, 1_000L, true))
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", Float.NaN, 1_000L, true))
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", 3_001f, 1_000L, true))
        // 오래된 위치
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", 500f, 10 * 60_000L + 1, true))
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", 500f, Long.MAX_VALUE, true))
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", 500f, -1L, true))
        // 국내만
        assertFalse(NetworkDepartureFallbackPolicy.canUseForDeparture(false, "network", 500f, 1_000L, false))
        // 전환·문구
        assertTrue(NetworkDepartureFallbackPolicy.shouldSwitchToGps(true))
        assertFalse(NetworkDepartureFallbackPolicy.shouldSwitchToGps(false))
        assertTrue(NetworkDepartureFallbackPolicy.label(1200f).contains("실내/기지국"))
        assertTrue(NetworkDepartureFallbackPolicy.label(1200f).contains("1200m"))
    }

    @Test
    fun `V641_3 폰 핸드셰이크 응답·모의주행 캐시와 guideSeq·네트워크 폴백·하단 상태줄이 소스에 배선됐다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        // 핸드셰이크: 연결 직후 hello_ack 1줄 + version_info 수신 시 즉시 응답
        // (v6.6: acceptLoop 가 아니라 안경별 전용 스레드 runClientReader 안에서 보낸다)
        assertTrue(svc.contains("sendToClient(session.writer, ProtocolCodec.encodeHelloAck())"))
        assertEquals(2, Regex("ProtocolCodec\\.encodeHelloAck\\(\\)").findAll(svc).count())
        // 모의주행 동기화
        val demoStep = svc.substringAfter("private fun sendDemoStep(").substringBefore("private fun sendDemoStepsList(")
        assertTrue(demoStep.contains("cachedStepMsg = msg"))
        assertTrue(demoStep.contains("guideSeq++"))
        assertTrue(demoStep.contains("lastStepSentAtMs = System.currentTimeMillis()"))
        assertTrue(demoStep.contains("lastStepInstrLen = msg.instruction.length"))
        val demoList = svc.substringAfter("private fun sendDemoStepsList(").substringBefore("fun getLastLocation(")
        assertTrue(demoList.contains("cachedStepsListMsg = listMsg"))
        assertTrue(demoList.contains("guideSeq++"))
        val demoState = svc.substringAfter("private fun demoStateMessage(").substringBefore("private fun sendDemoStep(")
        assertTrue(demoState.contains("guideSeq = guideSeq"))
        assertTrue(demoState.contains("guideActive = true"))
        val startDemo = svc.substringAfter("private fun startDemoPlayer(").substringBefore("private fun collectRouteHazards(")
        assertTrue(startDemo.contains("broadcastState(force = true)"))
        val stopDemo = svc.substringAfter("fun stopNavigationDemo(").substringBefore("private val demoTicker")
        assertTrue(stopDemo.contains("guideActive = false"))
        // 네트워크 출발 폴백 배선
        assertTrue(svc.contains("private fun applyNetworkDepartureFallback()"))
        assertTrue(svc.contains("NetworkDepartureFallbackPolicy.canUseForDeparture("))
        assertTrue(svc.contains("everHadGpsFix = true"))
        assertTrue(svc.contains("networkDepartureActive = false"))
        assertTrue(svc.contains("if (networkDepartureActive) return \"network\""))
        // startNavigation·startNavigationWithRoute·음성 출발 3곳에서 호출
        assertTrue(Regex("applyNetworkDepartureFallback\\(\\)").findAll(svc).count() >= 5)

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("private var glassesClients = 0"))
        assertTrue(main.contains("glassesClients = connectedCount.coerceAtLeast(0)"))
        assertTrue(main.contains("StreamingControlPolicy.chipLabel(state, glassesClients)"))
        assertTrue(main.contains("StreamingControlPolicy.chipBackgroundColor(state, glassesClients)"))
        assertTrue(main.contains("StreamingControlPolicy.statusLine(state, glassesClients)"))
        assertTrue(main.contains("StreamingControlPolicy.glassesStatusText(savedName, glassesBatteryPct, state, glassesClients)"))
        assertTrue(main.contains("private fun updateLinkStageUi()"))
        assertTrue(main.contains("linkStageText.text = when {"))
        assertTrue(main.contains("linkStageText = findViewById(R.id.linkStageText)"))
        assertTrue(main.contains("updateLinkStageUi()"))
    }

    @Test
    fun `V641_4 스크린샷 UI 결함 — 타이틀 배지와 이동수단 1줄 칩, 하단 안경전송 줄이 레이아웃에 있다`() {
        val xml = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        val badge = repoFile("phone/src/main/res/drawable/bg_header_title.xml").readText()
        assertTrue(badge.contains("#B3000000"))
        assertTrue(badge.contains("corners android:radius"))
        assertTrue(xml.contains("android:background=\"@drawable/bg_header_title\""))
        assertTrue(xml.contains("android:id=\"@+id/linkStageText\""))
        for (id in listOf("radioModeDriving", "radioModeWalking", "radioModeTransit", "radioModeBicycle")) {
            val blk = xml.substringAfter("android:id=\"@+id/$id\"").substringBefore("/>")
            // v0.69 (2): 칩 문구가 `도보 2...` 로 잘리던 문제 — 2줄(이동수단 / 예상 시간) 허용·11sp
            assertTrue("$id maxLines 2", blk.contains("android:maxLines=\"2\""))
            assertTrue("$id singleLine 없음", !blk.contains("android:singleLine=\"true\""))
            assertTrue("$id ellipsize", blk.contains("android:ellipsize=\"end\""))
            assertTrue("$id 11sp", blk.contains("android:textSize=\"11sp\""))
            // 라디오 원형 버튼을 없애 텍스트가 칩 안에 들어가게 한다(선택 상태는 bg_choice_chip 녹색으로 표시)
            assertTrue("$id button null", blk.contains("android:button=\"@null\""))
            assertTrue("$id bg", blk.contains("android:background=\"@drawable/bg_choice_chip\""))
        }
    }

    private class FakeStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys
    }

    @Test
    fun `V641_5 피드백 저장소가 비어 있으면 기본 비공개 저장소 이름을 쓰고 토큰은 하드코딩하지 않는다`() {
        assertEquals("ssil247-boop/Balni-navi-feedback-", FeedbackSettings.DEFAULT_FEEDBACK_REPO)
        assertTrue(VoiceFeedbackPolicy.isValidRepoSlug(FeedbackSettings.DEFAULT_FEEDBACK_REPO))
        val store = FakeStore()
        // 저장 전: 저장소 칸은 비어 있고(힌트로 보임) 실제 업로드 계산용은 기본 저장소
        assertEquals("", FeedbackSettings.loadRepo(store))
        assertEquals(FeedbackSettings.DEFAULT_FEEDBACK_REPO, FeedbackSettings.effectiveRepo(store))
        assertEquals("", FeedbackSettings.loadToken(store))
        // 저장소만 비우고 토큰만 입력한 경우에도 기본 저장소를 쓴다
        FeedbackSettings.save(store, "", "tok-only")
        assertEquals(FeedbackSettings.DEFAULT_FEEDBACK_REPO, FeedbackSettings.effectiveRepo(store))
        assertEquals("tok-only", FeedbackSettings.loadToken(store))
        // 저장소를 직접 넣으면 그 값을 우선한다
        FeedbackSettings.save(store, "me/other", "tok")
        assertEquals("me/other", FeedbackSettings.effectiveRepo(store))

        val worker = repoFile("phone/src/main/java/com/rokid/hud/phone/FeedbackUploadWorker.kt").readText()
        assertTrue(worker.contains("FeedbackSettings.effectiveRepo(applicationContext)"))
        val feedback = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText()
        assertTrue(feedback.contains("fun effectiveRepo("))
        // 토큰 기본값·하드코딩 없음 — effectiveRepo 는 저장소 이름만 다룬다
        assertFalse(feedback.contains("DEFAULT_FEEDBACK_TOKEN"))
        val api = repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText()
        assertTrue(api.contains("android:hint=\"ssil247-boop/Balni-navi-feedback-\""))
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("etFeedbackRepo.hint = FeedbackSettings.DEFAULT_FEEDBACK_REPO"))
    }
}
