package com.rokid.hud.phone

import com.rokid.hud.shared.guide.SppLinkPolicy
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.6 단위·계약 테스트 — **순정 내비 알림 연동 실기기 4건 수정**.
 *
 * 1. 리스너 연결·서비스 바인딩·연동 ON·안경 재연결 때 `activeNotifications` 즉시 스캔
 * 2. 90초 stale 해제 제거 — 정차 중에는 유지(제거/OFF 전까지), 6시간 안전 상한만
 * 3. 네이버지도 차량 알림(`69m` / `경인교육대학교` / `6.8km · 오후 3:10 · 19분` / `안내종료` 버튼)
 *    RemoteViews 추출·파싱(도착 오탐 0) + 설정 카드 1줄 진단
 * 4. 지원 내비 알림 수신 시 HudStreamingService 자동 시작(→ 순정 내비 + 안경 앱 2개만) +
 *    acceptLoop → 안경별 전용 데몬 스레드 분리(좀비 소켓이 다음 재연결을 막지 않음)
 * 5. OFF(기본) 는 v6.4.2 자체 내비와 100% 격리 · v6.4.2 BT SPP 불변
 */
class V66MirrorFixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val listener by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudNotificationListenerService.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val rvExtractor by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/RemoteViewsTextExtractor.kt").readText() }
    private val diagnostic by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNotificationDiagnostic.kt").readText() }
    private val exitPolicy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/AutoExitOnArrivalPolicy.kt").readText() }
    private val mirrorPolicy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNavPolicy.kt").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    private val naverRvTexts = listOf("69m", "경인교육대학교", "6.8km · 오후 3:10 · 19분", "안내종료")

    @After
    fun tearDown() {
        MirrorNotificationDiagnostic.reset()
    }

    // ── 1. 네이버지도 차량 알림(실기기 스크린샷 페이로드) ─────────────────────────

    @Test
    fun `V66_1 네이버지도 차량 알림 RemoteViews 값을 거리_지명_도착시각_남은시간으로 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", null, null, null, null,
            remoteViewsTexts = naverRvTexts, iconHint = ""
        )
        assertNotNull("네이버 차량 알림이 파싱돼야 한다", s)
        s!!
        assertEquals(MirrorNavSource.NAVER, s.source)
        assertEquals("driving", s.mode)
        assertEquals(69, s.distanceM)
        assertEquals("경인교육대학교", s.roadName)
        assertEquals("도착 15:10", s.etaText)
        assertEquals("남은 19분 · 6.8km", s.remainText)
        // 아이콘 힌트가 없으면 방향은 비워 둔다(직진으로 지어내지 않음 → 안경은 텍스트 폴백)
        assertEquals("", s.maneuver)

        // 아이콘 힌트(contentDescription·리소스 이름)가 있으면 방향을 읽는다
        val left = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", null, null, null, null,
            remoteViewsTexts = naverRvTexts, iconHint = "좌회전 아이콘"
        )!!
        assertEquals("left", left.maneuver)
        assertEquals("left", ExternalNavNotificationParser.parseManeuverFromHint("ic_navi_turn_left"))
        assertEquals("right", ExternalNavNotificationParser.parseManeuverFromHint("navi_arrow_right"))
        assertEquals("uturn", ExternalNavNotificationParser.parseManeuverFromHint("turn_uturn"))
        assertEquals("", ExternalNavNotificationParser.parseManeuverFromHint("ic_navi_icon"))

        // 오전/오후 24시간 변환
        val morning = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", null, null, null, null,
            remoteViewsTexts = listOf("120m", "인천광역시청", "3.2km · 오전 9:05 · 8분")
        )!!
        assertEquals("도착 09:05", morning.etaText)
        assertEquals("남은 8분 · 3.2km", morning.remainText)
        assertEquals("인천광역시청", morning.roadName)
        assertEquals(120, morning.distanceM)

        // 연동 HUD 오버레이에 그대로 실린다
        val overlay = MirrorNavPolicy.overlay(s, MirrorNavPolicy.DbFallback(), laneHintEnabled = true)
        assertEquals("naver", overlay.mirrorSource)
        assertEquals("도착 15:10", overlay.mirrorEtaText)
        assertEquals("남은 19분 · 6.8km", overlay.mirrorRemainText)
        assertEquals(69, overlay.distanceM)
        assertEquals("경인교육대학교", overlay.roadName)
    }

    @Test
    fun `V66_2 안내종료 버튼 라벨은 도착으로 오탐하지 않는다`() {
        val combined = naverRvTexts.joinToString(" ")
        assertFalse(AutoExitOnArrivalPolicy.isArrivalText(combined))
        assertFalse(AutoExitOnArrivalPolicy.isArrivalText("안내종료"))
        assertFalse(AutoExitOnArrivalPolicy.isArrivalText("안내 종료"))
        assertTrue(AutoExitOnArrivalPolicy.isActionButtonLabel("안내종료"))
        assertTrue(AutoExitOnArrivalPolicy.isActionButtonLabel("안내 종료"))
        assertFalse(AutoExitOnArrivalPolicy.isActionButtonLabel("69m"))
        // 실제 종료·도착 문장은 그대로 도착이다
        assertTrue(AutoExitOnArrivalPolicy.isArrivalText("안내를 종료합니다"))
        assertTrue(AutoExitOnArrivalPolicy.isArrivalText("안내 종료합니다"))
        assertTrue(AutoExitOnArrivalPolicy.isArrivalText("목적지 도착"))
        // 일반 광고·안내 알림은 지명 하나만으로 내비 상태가 되지 않는다(거리·시각·방향 신호 없음)
        assertNull(
            ExternalNavNotificationParser.parse(
                "com.nhn.android.nmap", "네이버지도", "주변 맛집 추천", null, "주변 맛집 추천"
            )
        )
    }

    // ── 2. 90초 stale 해제 제거 — 정차 중 유지 ──────────────────────────────────

    @Test
    fun `V66_3 정차 90초_5분이 지나도 해제되지 않고 6시간 안전 상한에서만 만료된다`() {
        val t = 1_000_000L
        assertEquals(21_600_000L, MirrorNavPolicy.MIRROR_STALE_MS)
        assertTrue("90초", MirrorNavPolicy.isFresh(t, t + 90_000L))
        assertTrue("5분", MirrorNavPolicy.isFresh(t, t + 300_000L))
        assertTrue("1시간", MirrorNavPolicy.isFresh(t, t + 3_600_000L))
        assertTrue("6시간 경계", MirrorNavPolicy.isFresh(t, t + 21_600_000L))
        assertFalse("6시간 + 1ms", MirrorNavPolicy.isFresh(t, t + 21_600_001L))
        assertFalse("알림 시각 없음", MirrorNavPolicy.isFresh(0L, t))
        // 정책 소스에 90초 상수가 사라지고 6시간 상한이 들어갔다
        assertEquals(90_000L, MirrorNavPolicy.LEGACY_MIRROR_STALE_MS)
        assertTrue(mirrorPolicy.contains("const val MIRROR_STALE_MS = 6L * 60L * 60L * 1000L"))
        // 서비스는 isFresh(6시간 상한) 를 그대로 쓰고, 해제는 알림 제거(onExternalNavNotificationRemoved)에서만 한다
        assertTrue(svc.contains("return MirrorNavPolicy.isFresh(mirrorNavAtMs, nowMs)"))
        assertTrue(svc.contains("fun onExternalNavNotificationRemoved(packageName: String)"))
        assertTrue(listener.contains("streamingService?.onExternalNavNotificationRemoved(sbn.packageName)"))
    }

    // ── 3. activeNotifications 즉시 스캔 배선 ──────────────────────────────────

    @Test
    fun `V66_4 리스너 연결_서비스 바인딩_연동 ON_안경 재연결 때 activeNotifications 를 즉시 스캔한다`() {
        // 리스너: 연결·바인딩에서 스캔
        assertTrue(listener.contains("activeRequester = { scanActiveMirrorNotifications() }"))
        assertTrue(listener.contains("fun requestActiveScan(): Boolean"))
        assertTrue(listener.contains("override fun onListenerConnected()"))
        assertTrue(listener.contains("override fun onServiceConnected("))
        assertTrue(listener.contains("fun scanActiveMirrorNotifications(): Int"))
        assertTrue(listener.contains("val active = activeNotifications ?: return 0"))
        assertTrue(listener.contains(".sortedBy { it.postTime }"))
        // onListenerConnected 와 onServiceConnected 본문 모두에서 호출한다
        val connIdx = listener.indexOf("override fun onListenerConnected()")
        val connBody = listener.substring(connIdx, listener.indexOf("override fun onListenerDisconnected()", connIdx))
        assertTrue(connBody.contains("scanActiveMirrorNotifications()"))
        val bindIdx = listener.indexOf("override fun onServiceConnected(")
        val bindBody = listener.substring(bindIdx, listener.indexOf("override fun onServiceDisconnected(", bindIdx))
        assertTrue(bindBody.contains("scanActiveMirrorNotifications()"))

        // 서비스: 연동 ON 전환 · 안경 재연결에서 재스캔 요청
        assertTrue(svc.contains("private fun requestMirrorNotificationScan()"))
        assertTrue(svc.contains("HudNotificationListenerService.requestActiveScan()"))
        val settingIdx = svc.indexOf("fun onExternalNavSettingChanged()")
        val settingBody = svc.substring(settingIdx, settingIdx + 700)
        assertTrue("연동 ON 시 재스캔", settingBody.contains("requestMirrorNotificationScan()"))
        val acceptIdx = svc.indexOf("runClientReader(session)\n                        // v6.6: 안경이 다시 붙으면")
        assertTrue("안경 재연결 시 재스캔", acceptIdx > 0)
        assertTrue(svc.substring(acceptIdx, acceptIdx + 260).contains("requestMirrorNotificationScan()"))

        // Activity: 스위치 ON · 권한 허용 후 자동 ON 에서 즉시 스캔 요청
        assertTrue(main.contains("if (checked) try { HudNotificationListenerService.requestActiveScan() } catch (_: Exception) {}"))
        val completeIdx = main.indexOf("private fun maybeCompleteMirrorNavEnable()")
        val completeBody = main.substring(completeIdx, completeIdx + 700)
        assertTrue(completeBody.contains("HudNotificationListenerService.requestActiveScan()"))
        // 세부 설정을 열 때 진단 줄을 최신으로 갱신
        assertTrue(main.contains("if (panel == PANEL_DETAIL) refreshMirrorNavStatus()"))
    }

    // ── 4. RemoteViews 추출 + 1줄 진단 ─────────────────────────────────────────

    @Test
    fun `V66_5 RemoteViews 추출기는 안전하게 실패하고 글자 조각을 정리한다`() {
        // 소스: bigContentView/contentView apply + try/catch + contentDescription/리소스 이름
        assertTrue(rvExtractor.contains("n.bigContentView"))
        assertTrue(rvExtractor.contains("n.contentView"))
        assertTrue(rvExtractor.contains("rv.apply("))
        assertTrue(rvExtractor.contains("catch (t: Throwable)"))
        assertTrue(rvExtractor.contains("root.contentDescription"))
        assertTrue(rvExtractor.contains("getResourceEntryName(id)"))
        assertTrue(rvExtractor.contains("is TextView"))
        assertTrue(rvExtractor.contains("is ImageView"))
        // null 루트·기본 결과는 크래시 없음
        val outT = ArrayList<String>(); val outH = ArrayList<String>()
        RemoteViewsTextExtractor.collect(null, outT, outH)
        assertTrue(outT.isEmpty() && outH.isEmpty())
        val empty = RemoteViewsTextExtractor.Result()
        assertEquals(0, empty.lineCount)
        assertEquals("", empty.iconHint)
        assertFalse(empty.attempted)
        // 순수 정리 함수 — 줄바꿈·공백 접기, 빈 값·중복 제거
        val cleaned = RemoteViewsTextExtractor.cleanLines(
            listOf("  69m ", "경인교육대학교\n", "   ", "69m", "6.8km   ·  오후 3:10 · 19분", "안내종료")
        )
        assertEquals(listOf("69m", "경인교육대학교", "6.8km · 오후 3:10 · 19분", "안내종료"), cleaned)
        // 상한 적용
        val many = (1..60).map { "줄$it" }
        assertEquals(RemoteViewsTextExtractor.MAX_LINES, RemoteViewsTextExtractor.cleanLines(many).size)
    }

    @Test
    fun `V66_6 1줄 진단 문구는 원문 없이 구조 신호와 파싱결과만 보여준다`() {
        // v6.6.1: 형식 확장(EX/RV · cv/bcv/hv · mAct · EXTRA키 · OK/FAIL · err) — 기본값은 아래처럼 채워진다
        assertEquals(
            "수신: 네이버 · EX0/RV3 · cv0/bcv0/hv0 · mAct=-1 · - · OK(차량)",
            MirrorNotificationDiagnostic.format("naver", 0, 3, parsedOk = true, mode = "driving")
        )
        assertEquals(
            "수신: 네이버 · EX0/RV2 · cv0/bcv0/hv0 · mAct=-1 · - · FAIL(패턴미일치)",
            MirrorNotificationDiagnostic.format("naver", 0, 2, parsedOk = false)
        )
        assertEquals(
            "수신: 티맵 · EX12/RV실패 · cv0/bcv0/hv0 · mAct=-1 · - · FAIL(패턴미일치)",
            MirrorNotificationDiagnostic.format("tmap", 12, 0, rvFailed = true, parsedOk = false)
        )
        assertEquals(
            "수신: 카카오 · EX0/RV3 · cv0/bcv0/hv0 · mAct=-1 · - · OK(대중교통)",
            MirrorNotificationDiagnostic.format("kakao", 0, 3, parsedOk = true, mode = "transit")
        )
        assertEquals(
            "수신: 네이버 · EX0/RV4 · cv0/bcv0/hv0 · mAct=-1 · - · 도착문구",
            MirrorNotificationDiagnostic.formatArrival("naver", 0, 4)
        )
        assertEquals(MirrorNotificationDiagnostic.PLACEHOLDER, MirrorNotificationDiagnostic.latestOrDefault())
        MirrorNotificationDiagnostic.record("수신: 네이버 · EX0/RV3 · cv1/bcv1/hv0 · mAct=4 · txb · OK(차량)", 123L)
        assertEquals("수신: 네이버 · EX0/RV3 · cv1/bcv1/hv0 · mAct=4 · txb · OK(차량)", MirrorNotificationDiagnostic.latestOrDefault())
        assertEquals(123L, MirrorNotificationDiagnostic.lastUpdatedAtMs())
        assertFalse("원문 글자가 진단 줄에 들어가지 않는다", MirrorNotificationDiagnostic.latest().contains("경인교육대학교"))

        assertEquals(MirrorNotificationDiagnostic.AUTO_START_DEFAULT, MirrorNotificationDiagnostic.autoStartMessage())
        MirrorNotificationDiagnostic.noteAutoStart(true)
        assertTrue(MirrorNotificationDiagnostic.autoStartMessage().contains("자동 시작: 켜짐"))
        MirrorNotificationDiagnostic.noteAutoStart(false, "ForegroundServiceStartNotAllowedException")
        assertTrue(MirrorNotificationDiagnostic.autoStartMessage().contains("자동 시작: 차단됨"))
        assertTrue(MirrorNotificationDiagnostic.autoStartMessage().contains("배터리 최적화 예외"))
        MirrorNotificationDiagnostic.reset()
        assertEquals("", MirrorNotificationDiagnostic.latest())

        // 리스너가 진단을 기록하고, 설정 카드·Activity 가 그 줄을 표시한다
        assertTrue(listener.contains("MirrorNotificationDiagnostic.record("))
        assertTrue(listener.contains("MirrorNotificationDiagnostic.format("))
        assertTrue(diagnostic.contains("object MirrorNotificationDiagnostic"))
        for (id in listOf("mirrorNavDiagText", "mirrorNavAutoStartText")) {
            assertTrue("layout id $id", detailXml.contains("android:id=\"@+id/$id\""))
        }
        assertTrue(main.contains("mirrorNavDiagText.text = MirrorNotificationDiagnostic.latestOrDefault()"))
        assertTrue(main.contains("mirrorNavAutoStartText.text = MirrorNotificationDiagnostic.autoStartMessage()"))
    }

    // ── 5. 자동 시작 + acceptLoop 스레드 분리 ───────────────────────────────────

    @Test
    fun `V66_7 지원 내비 알림이 오면 스트리밍 서버를 자동 시작하고 차단 예외를 삼킨다`() {
        assertTrue(svc.contains("const val ACTION_START_MIRROR_SERVER = \"com.rokid.hud.phone.action.START_MIRROR_SERVER\""))
        assertTrue(svc.contains("if (intent?.action == ACTION_START_MIRROR_SERVER) {"))
        assertTrue(listener.contains("private fun ensureStreamingServiceStarted()"))
        assertTrue(listener.contains("if (HudStreamingService.isServiceRunning()) return"))
        assertTrue(listener.contains("action = HudStreamingService.ACTION_START_MIRROR_SERVER"))
        assertTrue(listener.contains("ContextCompat.startForegroundService(this, intent)"))
        assertTrue(listener.contains("MirrorNotificationDiagnostic.noteAutoStart(true)"))
        assertTrue(listener.contains("MirrorNotificationDiagnostic.noteAutoStart(false, name)"))
        assertTrue(listener.contains("catch (t: Throwable)"))
        // 진입점 handleMirrorNotification 이 자동 시작을 부른다
        val hIdx = listener.indexOf("private fun handleMirrorNotification(")
        val hBody = listener.substring(hIdx, hIdx + 700)
        assertTrue(hBody.contains("ensureStreamingServiceStarted()"))
        // 설정 카드에 자동 시작 안내(순정 내비 + 안경 앱만) 문구
        assertTrue(detailXml.contains("순정 내비 + 안경 앱만 켜 두면 됨"))
        assertTrue(detailXml.contains("배터리 최적화 예외"))
    }

    @Test
    fun `V66_8 acceptLoop 는 안경별 전용 데몬 스레드로 분리되고 죽은 소켓을 정리한다`() {
        // runClientReader: 전용 데몬 스레드 + 인사/재전송을 스레드 안에서
        assertTrue(svc.contains("}, \"client-reader-\${session.writer.hashCode()}\").apply { isDaemon = true }.start()"))
        val rIdx = svc.indexOf("private fun runClientReader(session: ClientSession) {")
        val rBody = svc.substring(rIdx, svc.indexOf("private fun startBluetoothServer()", rIdx))
        assertTrue(rBody.contains("sendToClient(session.writer, ProtocolCodec.encodeHelloAck())"))
        assertTrue(rBody.contains("resendCachedState(session.writer)"))
        assertTrue(rBody.indexOf("encodeHelloAck") < rBody.indexOf("val reader = BufferedReader"))

        // acceptLoop 등록 구간은 runClientReader 호출 뒤 즉시 빠져나온다 — 인사·재전송이 없다
        val aIdx = svc.indexOf("val writer = BufferedWriter(OutputStreamWriter(client.outputStream, Charsets.UTF_8))")
        assertTrue(aIdx > 0)
        val reg = svc.substring(aIdx, svc.indexOf("requestMirrorNotificationScan()", aIdx) + 50)
        assertFalse("acceptLoop 에서 hello_ack 를 직접 보내지 않는다", reg.contains("encodeHelloAck"))
        assertFalse("acceptLoop 에서 resendCachedState 를 직접 부르지 않는다", reg.contains("resendCachedState"))
        assertTrue("등록 후 전용 스레드로 넘긴다", reg.contains("runClientReader(session)"))

        // sendToClient 실패 → 죽은 writer 정리
        assertTrue(svc.contains("private fun sendToClient(writer: BufferedWriter, json: String): Boolean {"))
        assertTrue(svc.contains("dropDeadWriter(writer)"))
        assertTrue(svc.contains("private fun dropDeadWriter(writer: BufferedWriter) {"))
        assertTrue(svc.contains("clientSessions.removeAll(deadSessions.toSet())"))
        // v6.4.2 실기기 검증 BT SPP 회귀 없음
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", ProtocolConstants.BALNI_NAV_UUID.toString())
        assertTrue(svc.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(svc.contains("val legacy = openServer(LEGACY_SPP_UUID, SERVICE_NAME + \"_Legacy\", \"공용UUID\")"))
        assertTrue(svc.contains("SppLinkPolicy.trust("))
        assertTrue(svc.contains("GlassesStandbySetting.saveGlassesMac(applicationContext, addr)"))
        assertTrue(svc.contains("val connectedClientCount: Int get() = clients.size"))
        assertEquals(5, SppLinkPolicy.glassesAttemptOrder().size)
        assertTrue(SppLinkPolicy.Trust.ALLOW_SAVED_MAC.allowed)
    }

    // ── 6. OFF 100% 격리 + 버전 ────────────────────────────────────────────────

    @Test
    fun `V66_9 연동 OFF 기본이면 스캔_자동시작_오버레이가 모두 잠겨 v6_4_2 자체 내비와 격리된다`() {
        assertFalse(MirrorNavSetting.DEFAULT_ON)
        val store = object : KeyValueStore {
            private val m = HashMap<String, String>()
            override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
            override fun contains(key: String): Boolean = m.containsKey(key)
            override fun putString(key: String, value: String) { m[key] = value }
            override fun remove(key: String) { m.remove(key) }
            override fun keys(): Set<String> = m.keys.toSet()
        }
        assertFalse(MirrorNavSetting.load(store))
        // 리스너: 설정 OFF → handleMirrorNotification·스캔·자동 시작 모두 즉시 return
        assertTrue(listener.contains("private fun handleMirrorNotification(sbn: StatusBarNotification): Boolean {\n        if (!MirrorNavSetting.loadCached(this)) return false"))
        assertTrue(listener.contains("fun scanActiveMirrorNotifications(): Int {\n        if (!MirrorNavSetting.loadCached(this)) return 0"))
        assertTrue(listener.contains("private fun ensureStreamingServiceStarted() {\n        if (!MirrorNavSetting.loadCached(this)) return"))
        assertTrue(listener.contains("if (MirrorNavSetting.loadCached(this) && !hasOtherActiveNavNotification(sbn)) {"))
        assertTrue(listener.contains("if (handleMirrorNotification(sbn)) return"))
        // 서비스: 설정 OFF → mirrorNavActive false → applyMirrorOverlay 원본 반환
        assertTrue(svc.contains("internal fun mirrorNavActive(nowMs: Long = System.currentTimeMillis()): Boolean {\n        if (!MirrorNavSetting.loadCached(applicationContext)) return false"))
        assertTrue(svc.contains("internal fun applyMirrorOverlay(msg: StateMessage): StateMessage {\n        if (!mirrorNavActive()) return msg"))
        assertTrue(svc.contains("private fun requestMirrorNotificationScan() {\n        try {\n            if (!MirrorNavSetting.loadCached(applicationContext)) return"))
        // StateMessage 기본값 그대로(mirrorMode=false)
        val plain = StateMessage(latitude = 37.5375, longitude = 126.7348, bearing = 0f, speed = 0f, accuracy = 5f)
        assertFalse(plain.mirrorMode)
        assertEquals("", plain.mirrorSource)
        // 진입 가드 첫 줄이 설정 확인이다
        assertTrue(exitPolicy.contains("fun isArrivalText(text: String?): Boolean"))
        assertTrue(exitPolicy.contains("fun isActionButtonLabel(text: String?): Boolean"))
    }

    @Test
    fun `V66_10 버전은 6_6 versionCode 67 이다`() {
        assertTrue(phoneGradle.contains("versionCode = 75"))
        assertTrue(phoneGradle.contains("versionName = \"0.71.1\""))
        assertTrue(glassesGradle.contains("versionCode = 75"))
        assertTrue(glassesGradle.contains("versionName = \"0.71.1\""))
    }
}
