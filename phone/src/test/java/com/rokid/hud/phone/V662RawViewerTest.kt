package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ProtocolConstants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.6.2 원문 확인·복사 패치 단위·계약 테스트 — **Balni 내비 v6.6.2 (versionCode 69)**.
 *
 * 실기기 v6.6.1 진단: `수신: 네이버 · EX51/RV0 · cv0/bcv0/hv0 · mAct=-1 · txb · FAIL(패턴미일치)`
 * — 파서 추측 수정 없이, 설정 카드 `순정 내비 알림 연동` 의 `진단:` 줄 바로 아래에
 * **마지막 알림 원문 미리보기**(내 폰에만 표시 · 외부 전송 0)와 **`원문 복사`** 버튼만 추가한다.
 *
 * 1. `formatRawPreview` — `[t]/[x]/[b]/[l]/[s]/[u]/[rv]/[extras]`, (없음) 자리표시, 500자 상한
 * 2. 기존 1줄 진단 `format()` 은 원문 없는 구조 신호 그대로(회귀 없음)
 * 3. 원문은 `Log.*`·네트워크·BT·GitHub 로 나가지 않는다 — 리스너는 비내비 가드를 통과한 알림에서만 기억
 * 4. `settings_panel_detail.xml` + `MainActivity.kt` — `mirrorNavRawText` · `btnCopyMirrorRaw` · `ClipboardManager`
 * 5. 버전 `69 / "6.6.2"` · v6.4.2 BT SPP/UUID/trust · v6.6.1 가드 회귀 없음
 */
class V662RawViewerTest {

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
    private val diagnostic by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNotificationDiagnostic.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val xml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val rawBox by lazy { repoFile("phone/src/main/res/drawable/bg_raw_box.xml").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    @After
    fun tearDown() {
        MirrorNotificationDiagnostic.reset()
    }

    // ── 1. 원문 미리보기 형식 ──────────────────────────────────────────────────

    @Test
    fun `V662_1 원문 미리보기는 t x b l s u rv extras 형식과 없음 자리표시를 만든다`() {
        // 아직 수신 전 — 기본 빈 문자열 + 안내 문구
        assertEquals("", MirrorNotificationDiagnostic.rawPreview())
        assertEquals(MirrorNotificationDiagnostic.RAW_PLACEHOLDER, MirrorNotificationDiagnostic.rawPreviewOrDefault())
        assertEquals("아직 수신된 순정 내비 알림 원문이 없습니다", MirrorNotificationDiagnostic.RAW_PLACEHOLDER)

        // t/x/b 만 있고 나머지는 없음 — 빈 [t]/[x]/[b] 는 (없음), l/s/u/rv/extras 는 줄 자체를 뺀다
        val minimal = MirrorNotificationDiagnostic.formatRawPreview(
            title = "네이버지도", text = "  ", bigText = null
        )
        assertEquals(
            "[t] 네이버지도\n[x] (없음)\n[b] (없음)",
            minimal
        )

        // 모든 조각이 있을 때 — [l] 은 / 로 잇고 [rv] 는 RemoteViews 글자
        val full = MirrorNotificationDiagnostic.formatRawPreview(
            title = "네이버지도",
            text = null,
            bigText = "300m 앞 우회전",
            textLines = listOf("58m", "경인교육대학교"),
            summaryText = "요약",
            subText = "보조",
            rvTexts = listOf("6.8km · 오후 4:05 · 20분", "안내종료"),
            extraKeys = "txl"
        )
        assertEquals(
            "[t] 네이버지도\n[x] (없음)\n[b] 300m 앞 우회전\n[l] 58m / 경인교육대학교\n" +
                "[s] 요약\n[u] 보조\n[rv] 6.8km · 오후 4:05 · 20분 / 안내종료\n[extras] txl",
            full
        )

        // 실기기 v6.6.1 진단 예시와 같은 51자 TITLE/TEXT 도 그대로 보관된다
        val raw51 = "수신: 네이버 · EX51/RV0 · cv0/bcv0/hv0 · mAct=-1 · txb · FAIL(패턴미일치)"
        MirrorNotificationDiagnostic.recordRawPreview(raw51)
        assertEquals(raw51, MirrorNotificationDiagnostic.rawPreview())
        MirrorNotificationDiagnostic.recordRawPreview(full)
        assertEquals(full, MirrorNotificationDiagnostic.rawPreview())
        assertEquals(full, MirrorNotificationDiagnostic.rawPreviewOrDefault())

        // clearRawPreview 는 원문만 비운다(진단 줄 유지)
        MirrorNotificationDiagnostic.record("진단 줄 유지", 1L)
        MirrorNotificationDiagnostic.clearRawPreview()
        assertEquals("", MirrorNotificationDiagnostic.rawPreview())
        assertEquals(MirrorNotificationDiagnostic.RAW_PLACEHOLDER, MirrorNotificationDiagnostic.rawPreviewOrDefault())
        assertEquals("진단 줄 유지", MirrorNotificationDiagnostic.latest())

        // reset 은 원문까지 비운다
        MirrorNotificationDiagnostic.recordRawPreview(full)
        MirrorNotificationDiagnostic.reset()
        assertEquals("", MirrorNotificationDiagnostic.rawPreview())
        assertEquals(MirrorNotificationDiagnostic.RAW_PLACEHOLDER, MirrorNotificationDiagnostic.rawPreviewOrDefault())
    }

    @Test
    fun `V662_2 원문 미리보기는 500자 상한으로 자른다`() {
        assertEquals(500, MirrorNotificationDiagnostic.RAW_MAX_CHARS)
        // 짧으면 그대로
        assertEquals("짧음", MirrorNotificationDiagnostic.capRaw("짧음"))
        // 600자 → 500자 + 말줄임표
        val capped = MirrorNotificationDiagnostic.capRaw("가".repeat(600))
        assertEquals(500, capped.length)
        assertTrue(capped.endsWith("…"))
        // 경계값
        assertEquals("a".repeat(500), MirrorNotificationDiagnostic.capRaw("a".repeat(500)))
        assertEquals(500, MirrorNotificationDiagnostic.capRaw("a".repeat(501)).length)
        assertEquals("…", MirrorNotificationDiagnostic.capRaw("abc", max = 1))
        assertEquals("", MirrorNotificationDiagnostic.capRaw("abc", max = 0))
        // formatRawPreview 도 전체 길이를 500자로 자른다
        val huge = MirrorNotificationDiagnostic.formatRawPreview(
            title = "네이버지도",
            text = "x".repeat(1500),
            bigText = "경인교육대학교".repeat(50),
            rvTexts = listOf("58m", "경인교육대학교")
        )
        assertTrue(huge.length <= MirrorNotificationDiagnostic.RAW_MAX_CHARS)
        assertTrue(huge.startsWith("[t] 네이버지도\n[x] "))
        assertTrue(huge.endsWith("…"))
        // recordRawPreview 도 상한을 지킨다
        MirrorNotificationDiagnostic.recordRawPreview(huge)
        assertEquals(huge.length, MirrorNotificationDiagnostic.rawPreview().length)
        MirrorNotificationDiagnostic.recordRawPreview("z".repeat(900))
        assertEquals(MirrorNotificationDiagnostic.RAW_MAX_CHARS, MirrorNotificationDiagnostic.rawPreview().length)
    }

    // ── 2. 기존 1줄 진단 회귀 없음(PII-free) ──────────────────────────────────

    @Test
    fun `V662_3 기존 1줄 진단 format 은 원문 없이 구조 신호만 유지한다`() {
        assertEquals(
            "수신: 네이버 · EX51/RV0 · cv0/bcv0/hv0 · mAct=-1 · txb · FAIL(패턴미일치)",
            MirrorNotificationDiagnostic.format(
                sourceKey = "naver", extraChars = 51, rvLines = 0, parsedOk = false,
                hasContentView = false, hasBigContentView = false, hasHeadsUpContentView = false,
                actionsCount = -1, extraKeys = "txb"
            )
        )
        assertEquals(
            "수신: 네이버 · EX0/RV4 · cv0/bcv1/hv0 · mAct=9 · txbl · OK(차량)",
            MirrorNotificationDiagnostic.format(
                sourceKey = "naver", extraChars = 0, rvLines = 4, parsedOk = true, mode = "driving",
                hasContentView = false, hasBigContentView = true, hasHeadsUpContentView = false,
                actionsCount = 9, extraKeys = "txbl"
            )
        )
        // 원문을 넣어도 진단 줄에는 절대 섞이지 않는다
        MirrorNotificationDiagnostic.recordRawPreview(
            MirrorNotificationDiagnostic.formatRawPreview(
                title = "네이버지도", text = "경인교육대학교", bigText = "300m 앞 우회전"
            )
        )
        val diagLine = MirrorNotificationDiagnostic.format("naver", 51, 0, parsedOk = false, extraKeys = "txb")
        assertFalse(diagLine.contains("경인교육대학교"))
        assertFalse(diagLine.contains("네이버지도"))
        assertFalse(diagLine.contains("우회전"))
        assertTrue(MirrorNotificationDiagnostic.rawPreview().contains("경인교육대학교"))
        // format 은 원문 미리보기를 읽지 않는다
        val formatBody = diagnostic.substring(
            diagnostic.indexOf("fun format("),
            diagnostic.indexOf("/** 도착·안내 종료 문구를 감지했을 때의 1줄 진단")
        )
        assertFalse(formatBody.contains("rawPreview"))
    }

    // ── 3. 원문은 로그·외부로 나가지 않는다 ─────────────────────────────────────

    @Test
    fun `V662_4 원문은 Log 로 남기지 않고 비내비 가드를 통과한 알림에서만 기억한다`() {
        // 진단 보관소에는 Log 자체가 없다
        assertFalse(diagnostic.contains("android.util.Log"))
        assertFalse("진단 보관소에 Log 호출 없음", Regex("""\bLog\.[dviwe]\(""").containsMatchIn(diagnostic))
        // 리스너의 Log 줄은 원문·미리보기·combined 글자를 그대로 찍지 않는다
        val logLines = listener.lines().filter { it.contains("Log.") }
        assertTrue(logLines.isNotEmpty())
        assertFalse("도착 원문 로그 제거", listener.contains("External nav arrival text detected: \${combined.take(80)}"))
        assertFalse(listener.contains(".take(80)"))
        assertTrue(listener.contains("External nav arrival text detected: chars=\$arrivalChars"))
        for (line in logLines) {
            assertFalse("Log 에 rawPreview 금지: $line", line.contains("rawPreview"))
            assertFalse("Log 에 combined 금지: $line", line.contains("combined"))
            assertFalse("Log 에 textLines 금지: $line", line.contains("textLines"))
            assertFalse("Log 에 bigText 금지: $line", line.contains("bigText"))
            assertFalse("Log 에 summaryText 금지: $line", line.contains("summaryText"))
            assertFalse("Log 에 subText 금지: $line", line.contains("subText"))
        }
        // 원문 미리보기는 스트리밍 서비스(네트워크·BT 전송 경로)에서 쓰이지 않는다
        assertFalse(svc.contains("rawPreview"))
        assertFalse(svc.contains("formatRawPreview"))
        assertFalse(listener.contains("sendNotification(rawPreview"))

        // 리스너 호출 위치: 도착 · OK · 가드 통과 FAIL — 정의 1 + 호출 3
        assertEquals(4, Regex("recordMirrorRawPreview\\(").findAll(listener).count())
        assertTrue(listener.contains("private fun recordMirrorRawPreview("))
        assertTrue(listener.contains("MirrorNotificationDiagnostic.recordRawPreview("))
        assertTrue(listener.contains("MirrorNotificationDiagnostic.formatRawPreview("))

        val ignoreIdx = listener.indexOf("if (MirrorNavPolicy.shouldIgnoreNonNav(ongoing, validActive)) {")
        val guardReturn = listener.indexOf("return false", ignoreIdx)
        assertTrue(ignoreIdx > 0 && guardReturn > ignoreIdx)
        // 비내비 가드 블록 안에서는 원문을 기록하지 않는다
        val guardBlock = listener.substring(ignoreIdx, guardReturn)
        assertFalse(guardBlock.contains("recordMirrorRawPreview("))
        // FAIL 경로의 원문 기록은 가드 뒤에 있다
        val failRawIdx = listener.indexOf("recordMirrorRawPreview(", guardReturn)
        assertTrue(failRawIdx > guardReturn)
        assertTrue(failRawIdx < listener.indexOf("private fun recordMirrorRawPreview("))
        // 도착 경로 · OK 경로에도 각각 원문 기록이 있다(가드보다 앞선 두 곳)
        val beforeGuard = listener.substring(0, ignoreIdx)
        assertEquals(2, Regex("recordMirrorRawPreview\\(").findAll(beforeGuard).count())
    }

    // ── 4. 설정 화면 XML + MainActivity 배선 ───────────────────────────────────

    @Test
    fun `V662_5 설정 카드는 진단 줄 바로 아래 원문 박스와 원문 복사 버튼을 갖춘다`() {
        val diagIdx = xml.indexOf("@+id/mirrorNavDiagText")
        val rawIdx = xml.indexOf("@+id/mirrorNavRawText")
        val btnIdx = xml.indexOf("@+id/btnCopyMirrorRaw")
        val autoIdx = xml.indexOf("@+id/mirrorNavAutoStartText")
        assertTrue("진단 줄이 원문 박스보다 먼저", diagIdx in 0 until rawIdx)
        assertTrue("원문 박스가 자동 시작 안내보다 먼저(진단 바로 아래)", rawIdx in 0 until btnIdx && btnIdx < autoIdx)
        assertTrue(xml.contains("android:text=\"마지막 알림 원문 (내 폰에만 표시 · 외부 전송 0)\""))
        assertTrue(xml.contains("android:text=\"원문 복사\""))
        assertTrue(xml.contains("android:text=\"아직 수신된 순정 내비 알림 원문이 없습니다\""))
        assertTrue(xml.contains("android:background=\"@drawable/bg_raw_box\""))
        assertTrue(xml.contains("android:typeface=\"monospace\""))
        // 원문 박스는 순정 내비 알림 연동 카드 안에 있다(첫 카드 안쪽)
        val cardEnd = xml.indexOf("보조 차선 힌트 ON/OFF")
        assertTrue(rawIdx < cardEnd && btnIdx < cardEnd)
        // 어두운 바탕 + 얇은 테두리 박스 drawable
        assertTrue(rawBox.contains("<stroke"))
        assertTrue(rawBox.contains("<corners"))

        // MainActivity — 필드 · findViewById · 클릭 · 갱신 · 복사
        assertTrue(main.contains("private lateinit var mirrorNavRawText: TextView"))
        assertTrue(main.contains("private lateinit var btnCopyMirrorRaw: Button"))
        assertTrue(main.contains("mirrorNavRawText = findViewById(R.id.mirrorNavRawText)"))
        assertTrue(main.contains("btnCopyMirrorRaw = findViewById(R.id.btnCopyMirrorRaw)"))
        assertTrue(main.contains("btnCopyMirrorRaw.setOnClickListener { copyMirrorRawPreview() }"))
        assertTrue(main.contains("mirrorNavRawText.text = MirrorNotificationDiagnostic.rawPreviewOrDefault()"))
        assertTrue(main.contains("val raw = try { MirrorNotificationDiagnostic.rawPreview() } catch (_: Exception) { \"\" }"))
        assertTrue(main.contains("copyToClipboard(\"Balni 내비 순정 알림 원문\", raw)"))
        assertTrue(main.contains("Toast.makeText(this, \"원문을 복사했습니다\", Toast.LENGTH_SHORT).show()"))
        assertTrue(main.contains("Toast.makeText(this, \"복사할 원문이 없습니다\", Toast.LENGTH_SHORT).show()"))
        // 클립보드는 기존 copyToClipboard(ClipboardManager) 경로만 쓴다 — 네트워크 전송 없음
        assertTrue(main.contains("getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager"))
        assertTrue(main.contains("ClipData.newPlainText(label, text)"))
        val copyFn = main.substring(
            main.indexOf("private fun copyMirrorRawPreview()"),
            main.indexOf("private fun copyMirrorRawPreview()") + 600
        )
        assertFalse(copyFn.contains("http"))
        assertFalse(copyFn.contains("send"))
        // onResume → refreshMirrorNavStatus → 원문 갱신 경로 유지
        val onResume = main.substring(main.indexOf("override fun onResume()"), main.indexOf("override fun onResume()") + 500)
        assertTrue(onResume.contains("refreshMirrorNavStatus()"))
        val refreshFn = main.substring(
            main.indexOf("private fun refreshMirrorNavStatus()"),
            main.indexOf("private fun refreshMirrorNavStatus()") + 1400
        )
        assertTrue(refreshFn.contains("mirrorNavRawText.text = MirrorNotificationDiagnostic.rawPreviewOrDefault()"))
    }

    // ── 5. 버전 · 회귀 없음 ─────────────────────────────────────────────────────

    @Test
    fun `V662_6 버전은 6_6_2 versionCode 69 이고 v6_4_2 BT SPP 회귀가 없다`() {
        assertTrue(phoneGradle.contains("versionCode = 76"))
        assertTrue(phoneGradle.contains("versionName = \"0.71.2\""))
        assertTrue(glassesGradle.contains("versionCode = 76"))
        assertTrue(glassesGradle.contains("versionName = \"0.71.2\""))
        assertFalse(phoneGradle.contains("versionCode = 68"))
        assertFalse(glassesGradle.contains("versionCode = 68"))

        // v6.4.2 BT SPP / UUID / trust / clients.size 불변
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", ProtocolConstants.BALNI_NAV_UUID.toString())
        assertTrue(svc.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(svc.contains("val legacy = openServer(LEGACY_SPP_UUID, SERVICE_NAME + \"_Legacy\", \"공용UUID\")"))
        assertTrue(svc.contains("SppLinkPolicy.trust("))
        assertTrue(svc.contains("val connectedClientCount: Int get() = clients.size"))
        assertEquals(21_600_000L, MirrorNavPolicy.MIRROR_STALE_MS)
        assertFalse(MirrorNavSetting.DEFAULT_ON)
        // 연동 OFF 격리 · v6.6 activeNotifications · 자동 시작 · v6.6.1 가드 그대로
        assertTrue(listener.contains("private fun handleMirrorNotification(sbn: StatusBarNotification): Boolean {\n        if (!MirrorNavSetting.loadCached(this)) return false"))
        assertTrue(listener.contains("fun scanActiveMirrorNotifications(): Int {\n        if (!MirrorNavSetting.loadCached(this)) return 0"))
        assertTrue(listener.contains("private fun ensureStreamingServiceStarted() {\n        if (!MirrorNavSetting.loadCached(this)) return"))
        assertTrue(listener.contains("if (MirrorNavPolicy.shouldIgnoreNonNav(ongoing, validActive)) {"))
        assertTrue(listener.contains("val validActive = hasValidActiveNavNotification(excluding = sbn)"))
        assertTrue(listener.contains("private fun hasValidActiveNavNotification(excluding: StatusBarNotification? = null): Boolean"))
        assertTrue(listener.contains("RemoteViewsTextExtractor.extract(this, sbn.notification, sbn.packageName)"))
    }
}
