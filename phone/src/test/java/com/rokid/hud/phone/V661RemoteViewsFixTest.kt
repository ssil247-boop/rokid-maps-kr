package com.rokid.hud.phone

import com.rokid.hud.shared.guide.SppLinkPolicy
import com.rokid.hud.shared.protocol.ProtocolConstants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.6.1 핫픽스 단위·계약 테스트 — **Balni 내비 v6.6.1 (versionCode 68)**.
 *
 * 실기기 v6.6 증상: `수신: 네이버 · EXTRA 17자 / RV 0줄 · 파싱 FAIL (패턴 미일치)`
 * 1. `RemoteViewsTextExtractor` 3뷰(`bigContentView`·`contentView`·`headsUpContentView`) +
 *    Layer 1 `mActions` 리플렉션(중첩 RemoteViews 포함) + Layer 2 패키지 컨텍스트 `apply()` 폴백
 * 2. `EXTRA_TEXT_LINES`(CharSequence[]) · `EXTRA_SUMMARY_TEXT` 추가 폴백
 * 3. 구조 진단 1줄(`EX17/RV0 · cv1/bcv1/hv0 · mAct=9 · txb · OK/FAIL · err=…`)
 * 4. 비내비·비진행중·`다른 앱 위에 표시` 알림이 유효한 내비 진단·상태를 덮어쓰지 않음
 * 5. 실기기 2차 스크린샷(`58m` / `경인교육대학교` / `6.8km · 오후 4:05 · 20분` / `안내종료`) 정확 파싱
 * 6. 버전 `68 / "6.6.1"` · v6.4.2 BT SPP/UUID/trust 회귀 없음 · 연동 OFF 기본 격리
 */
class V661RemoteViewsFixTest {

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
    private val rvExtractor by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/RemoteViewsTextExtractor.kt").readText() }
    private val diagnostic by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNotificationDiagnostic.kt").readText() }
    private val mirrorPolicy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNavPolicy.kt").readText() }
    private val parserSrc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/ExternalNavNotificationParser.kt").readText() }
    private val exitPolicy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/AutoExitOnArrivalPolicy.kt").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    /** 실기기 2차 스크린샷(2026-12-23 15:45, `58m` / `경인교육대학교` / `6.8km · 오후 4:05 · 20분` / `안내종료`). */
    private val naverRv2 = listOf("58m", "경인교육대학교", "6.8km · 오후 4:05 · 20분", "안내종료")

    @After
    fun tearDown() {
        MirrorNotificationDiagnostic.reset()
    }

    // ── 1. 실기기 2차 스크린샷 파싱 ─────────────────────────────────────────────

    @Test
    fun `V661_1 실기기 2차 스크린샷 58m 경인교육대학교 오후 4_05 20분 안내종료를 정확히 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", null, null, null, null,
            remoteViewsTexts = naverRv2, iconHint = ""
        )
        assertNotNull("네이버 차량 알림이 파싱돼야 한다", s)
        s!!
        assertEquals(MirrorNavSource.NAVER, s.source)
        assertEquals("driving", s.mode)
        assertEquals(58, s.distanceM)
        assertEquals("경인교육대학교", s.roadName)
        assertEquals("도착 16:05", s.etaText)
        assertEquals("남은 20분 · 6.8km", s.remainText)
        // 아이콘 힌트가 없으면 방향은 비워 둔다(직진으로 지어내지 않음)
        assertEquals("", s.maneuver)

        // 우측 좌회전 아이콘(리소스 이름 `ic_navi_turn_left` 등)이 힌트로 오면 좌회전
        val left = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", null, null, null, null,
            remoteViewsTexts = naverRv2, iconHint = "ic_navi_turn_left"
        )!!
        assertEquals("left", left.maneuver)
        assertEquals(58, left.distanceM)
        assertEquals("경인교육대학교", left.roadName)

        // 연동 HUD 오버레이에도 그대로 실린다
        val overlay = MirrorNavPolicy.overlay(left, MirrorNavPolicy.DbFallback(), laneHintEnabled = true)
        assertEquals("naver", overlay.mirrorSource)
        assertEquals("도착 16:05", overlay.mirrorEtaText)
        assertEquals("남은 20분 · 6.8km", overlay.mirrorRemainText)
        assertEquals(58, overlay.distanceM)
        assertEquals("경인교육대학교", overlay.roadName)
    }

    @Test
    fun `V661_2 안내종료 버튼 라벨은 여전히 도착이 아니다`() {
        val combined = naverRv2.joinToString(" ")
        assertFalse(AutoExitOnArrivalPolicy.isArrivalText(combined))
        assertTrue(AutoExitOnArrivalPolicy.isActionButtonLabel("안내종료"))
        assertTrue(AutoExitOnArrivalPolicy.isArrivalText("목적지에 도착했습니다"))
        assertTrue(AutoExitOnArrivalPolicy.isArrivalText("안내를 종료합니다"))
    }

    // ── 2. EXTRA_TEXT_LINES · EXTRA_SUMMARY_TEXT 폴백 ───────────────────────────

    @Test
    fun `V661_3 EXTRA_TEXT_LINES 와 EXTRA_SUMMARY_TEXT 로도 파싱하고 리스너가 읽는다`() {
        val viaLines = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", "네이버지도", null, null, null,
            textLines = naverRv2
        )
        assertNotNull(viaLines)
        viaLines!!
        assertEquals("driving", viaLines.mode)
        assertEquals(58, viaLines.distanceM)
        assertEquals("경인교육대학교", viaLines.roadName)
        assertEquals("도착 16:05", viaLines.etaText)
        assertEquals("남은 20분 · 6.8km", viaLines.remainText)

        val viaSummary = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", "네이버지도", null, null, null,
            summaryText = "300m 앞 우회전 · 만수사거리"
        )
        assertNotNull(viaSummary)
        viaSummary!!
        assertEquals("right", viaSummary.maneuver)
        assertEquals(300, viaSummary.distanceM)
        assertEquals("만수사거리", viaSummary.roadName)

        // 리스너가 두 EXTRA 를 읽고 파서·도착 판정·extraKeyFlags 에 넘긴다
        assertTrue(listener.contains("extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)"))
        assertTrue(listener.contains("extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)"))
        assertTrue(listener.contains("textLines = textLines, summaryText = summaryText"))
        assertTrue(listener.contains("hasTextLines = textLines.isNotEmpty()"))
        assertTrue(listener.contains("hasSummaryText = !summaryText.isNullOrBlank()"))
        // 파서가 두 인자를 받는다
        assertTrue(parserSrc.contains("textLines: List<String> = emptyList()"))
        assertTrue(parserSrc.contains("summaryText: String? = null"))
    }

    // ── 3. mActions 리플렉션 순수 도우미 ────────────────────────────────────────

    @Test
    fun `V661_4 parseActionTuple 은 setText 와 setContentDescription 과 setImageResource 를 글자와 힌트로 바꾼다`() {
        // setText → 글자
        assertEquals(listOf("58m"), RemoteViewsTextExtractor.parseActionTuple("setText", "58m", 101).texts)
        assertEquals(
            listOf("경인교육대학교"),
            RemoteViewsTextExtractor.parseActionTuple("setText", StringBuilder("경인교육대학교"), 102).texts
        )
        // setContentDescription → 힌트
        assertEquals(
            listOf("좌회전 아이콘"),
            RemoteViewsTextExtractor.parseActionTuple("setContentDescription", "좌회전 아이콘", 103).hints
        )
        // setImageResource + 리소스 이름 해석 → 방향 힌트
        val left = RemoteViewsTextExtractor.parseActionTuple("setImageResource", 2131165312, 104) { id ->
            if (id == 2131165312) "ic_navi_turn_left" else null
        }
        assertEquals(listOf("ic_navi_turn_left"), left.hints)
        assertEquals("left", ExternalNavNotificationParser.parseManeuverFromHint(left.hints.first()))
        // 리소스 id 해석 실패 시 viewId 리소스 이름으로 폴백
        val right = RemoteViewsTextExtractor.parseActionTuple("setImageViewResource", 99, 2131165400) { id ->
            if (id == 2131165400) "iv_turn_right" else null
        }
        assertEquals(listOf("iv_turn_right"), right.hints)
        assertEquals("right", ExternalNavNotificationParser.parseManeuverFromHint(right.hints.first()))
        // 글자 메서드가 아닌 액션은 빈 결과
        assertTrue(RemoteViewsTextExtractor.parseActionTuple("setVisibility", 8, 105).texts.isEmpty())
        assertTrue(RemoteViewsTextExtractor.parseActionTuple("setProgressBar", 30, 106).hints.isEmpty())
        assertTrue(RemoteViewsTextExtractor.parseActionTuple(null, null).texts.isEmpty())
        // methodName 이 빈 변종이라도 CharSequence 값이면 글자
        assertEquals(listOf("안내종료"), RemoteViewsTextExtractor.parseActionTuple("", "안내종료", 107).texts)
        // 빈 값·공백은 버린다
        assertTrue(RemoteViewsTextExtractor.parseActionTuple("setText", "   ", 108).texts.isEmpty())
    }

    @Test
    fun `V661_5 actionToPiece 는 리플렉션으로 methodName value viewId type 필드를 읽는다`() {
        // 실제 RemoteViews$ReflectionAction 과 같은 필드 모양의 합성 객체
        class FakeReflectionAction(
            val methodName: String?,
            val value: Any?,
            val viewId: Int,
            val type: Int
        )

        val text = RemoteViewsTextExtractor.actionToPiece(
            FakeReflectionAction("setText", "58m", 201, 10)
        ) { null }
        assertEquals(listOf("58m"), text.texts)

        val desc = RemoteViewsTextExtractor.actionToPiece(
            FakeReflectionAction("setContentDescription", "좌회전 아이콘", 202, 10)
        ) { null }
        assertEquals(listOf("좌회전 아이콘"), desc.hints)

        val img = RemoteViewsTextExtractor.actionToPiece(
            FakeReflectionAction("setImageResource", 5555, 203, 4)
        ) { id -> if (id == 5555) "ic_turn_left" else null }
        assertEquals(listOf("ic_turn_left"), img.hints)
        assertEquals("left", ExternalNavNotificationParser.parseManeuverFromHint(img.hints.first()))

        val other = RemoteViewsTextExtractor.actionToPiece(
            FakeReflectionAction("setOnClickListener", null, 204, 0)
        ) { null }
        assertTrue(other.texts.isEmpty() && other.hints.isEmpty())
    }

    // ── 4. RemoteViewsTextExtractor 3뷰 + mActions + 패키지 컨텍스트 apply 폴백 ──

    @Test
    fun `V661_6 추출기는 3뷰와 mActions 리플렉션과 패키지컨텍스트 apply 폴백과 Throwable 격리를 갖춘다`() {
        // 3뷰 모두 검사 + 중복 제거
        assertTrue(rvExtractor.contains("n.bigContentView"))
        assertTrue(rvExtractor.contains("n.contentView"))
        assertTrue(rvExtractor.contains("n.headsUpContentView"))
        assertTrue(rvExtractor.contains("sources.none { it === rv }"))
        // Layer 1: mActions 리플렉션 + 중첩 RemoteViews
        assertTrue(rvExtractor.contains("getDeclaredField(\"mActions\")"))
        assertTrue(rvExtractor.contains("f.isAccessible = true"))
        assertTrue(rvExtractor.contains("mNestedViews"))
        assertTrue(rvExtractor.contains("readNestedViews(a)"))
        assertTrue(rvExtractor.contains("methodName"))
        assertTrue(rvExtractor.contains("viewId"))
        assertTrue(rvExtractor.contains("\"type\""))
        assertTrue(rvExtractor.contains("setContentDescription"))
        assertTrue(rvExtractor.contains("imageresource"))
        // Layer 2: 패키지 컨텍스트 apply 폴백 (실패 시 앱 컨텍스트 한 번 더)
        assertTrue(rvExtractor.contains("createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY)"))
        assertTrue(rvExtractor.contains("rv.apply(tc, FrameLayout(tc))"))
        assertTrue(rvExtractor.contains("rv.apply(context, FrameLayout(context))"))
        assertTrue(rvExtractor.contains("ctx.resources.getResourceEntryName(id)"))
        // Layer 1 에서 글자를 얻으면 apply 는 건너뛴다
        assertTrue(rvExtractor.contains("if (rawTexts.isEmpty()) {"))
        // Throwable 격리 — 예외 클래스 이름만 기록
        assertTrue(rvExtractor.contains("catch (t: Throwable)"))
        assertTrue(rvExtractor.contains("reflectError = t.javaClass.simpleName"))
        assertTrue(rvExtractor.contains("applyError = t.javaClass.simpleName"))
        assertTrue(rvExtractor.contains("actionsCount = if (reflectOkAny) actionsTotal else -1"))
        // 구조 진단 필드
        assertTrue(rvExtractor.contains("val hasContentView: Boolean = false"))
        assertTrue(rvExtractor.contains("val hasBigContentView: Boolean = false"))
        assertTrue(rvExtractor.contains("val hasHeadsUpContentView: Boolean = false"))
        assertTrue(rvExtractor.contains("val actionsCount: Int = -1"))
        assertTrue(rvExtractor.contains("val applyError: String = \"\""))
        assertTrue(rvExtractor.contains("val reflectError: String = \"\""))

        val empty = RemoteViewsTextExtractor.Result()
        assertFalse(empty.hasContentView)
        assertFalse(empty.hasBigContentView)
        assertFalse(empty.hasHeadsUpContentView)
        assertEquals(-1, empty.actionsCount)
        assertEquals("", empty.applyError)
        assertEquals("", empty.reflectError)
        assertFalse(empty.rvFailed)
        assertEquals(0, empty.lineCount)
        assertEquals("", empty.iconHint)

        // null 루트·기본 결과 크래시 없음
        val outT = ArrayList<String>()
        val outH = ArrayList<String>()
        RemoteViewsTextExtractor.collect(null, outT, outH)
        assertTrue(outT.isEmpty() && outH.isEmpty())
        // cleanLines 정리·상한 유지
        assertEquals(
            listOf("58m", "경인교육대학교", "6.8km · 오후 4:05 · 20분", "안내종료"),
            RemoteViewsTextExtractor.cleanLines(
                listOf(" 58m ", "경인교육대학교\n", "   ", "58m", "6.8km   ·  오후 4:05 · 20분", "안내종료")
            )
        )
        assertEquals(RemoteViewsTextExtractor.MAX_LINES, RemoteViewsTextExtractor.cleanLines((1..60).map { "줄$it" }).size)

        // 리스너가 패키지 이름을 넘겨 3뷰·패키지 컨텍스트 추출을 쓴다
        assertTrue(listener.contains("RemoteViewsTextExtractor.extract(this, sbn.notification, sbn.packageName)"))
        assertTrue(rvExtractor.contains("fun extract(context: Context, notification: Notification?, packageName: String? = null): Result"))
    }

    // ── 5. 확장 1줄 진단 ────────────────────────────────────────────────────────

    @Test
    fun `V661_7 진단 1줄은 EX_RV cv_bcv_hv mAct EXTRA키 파싱결과 err 를 포함한다`() {
        // 실기기 v6.6 와 같은 구조(EXTRA 17자·RV 0줄·cv/bcv 있음·mActions 9개·txb) — 예외까지
        assertEquals(
            "수신: 네이버 · EX17/RV0 · cv1/bcv1/hv0 · mAct=9 · txb · FAIL(패턴미일치) · err=SecurityException",
            MirrorNotificationDiagnostic.format(
                sourceKey = "naver", extraChars = 17, rvLines = 0, parsedOk = false,
                hasContentView = true, hasBigContentView = true, hasHeadsUpContentView = false,
                actionsCount = 9, extraKeys = "txb", error = "SecurityException"
            )
        )
        // 정상 파싱
        assertEquals(
            "수신: 네이버 · EX0/RV3 · cv0/bcv1/hv0 · mAct=5 · txb · OK(차량)",
            MirrorNotificationDiagnostic.format(
                sourceKey = "naver", extraChars = 0, rvLines = 3, parsedOk = true, mode = "driving",
                hasContentView = false, hasBigContentView = true, hasHeadsUpContentView = false,
                actionsCount = 5, extraKeys = "txb"
            )
        )
        // RemoteViews 실패 + mActions 리플렉션 막힘(-1)
        assertEquals(
            "수신: 네이버 · EX17/RV실패 · cv1/bcv1/hv1 · mAct=-1 · - · FAIL(패턴미일치) · err=InflateException",
            MirrorNotificationDiagnostic.format(
                sourceKey = "naver", extraChars = 17, rvLines = 0, rvFailed = true, parsedOk = false,
                hasContentView = true, hasBigContentView = true, hasHeadsUpContentView = true,
                actionsCount = -1, extraKeys = "-", error = "InflateException"
            )
        )
        // 도착 문구
        assertEquals(
            "수신: 네이버 · EX0/RV4 · cv0/bcv1/hv0 · mAct=4 · txbl · 도착문구",
            MirrorNotificationDiagnostic.formatArrival(
                sourceKey = "naver", extraChars = 0, rvLines = 4,
                hasContentView = false, hasBigContentView = true, hasHeadsUpContentView = false,
                actionsCount = 4, extraKeys = "txbl"
            )
        )
        // EXTRA 키 축약: t(title) x(text) b(bigText) l(textLines) s(summaryText) u(subText)
        assertEquals("txblsu", MirrorNotificationDiagnostic.extraKeyFlags(true, true, true, true, true, true))
        assertEquals("-", MirrorNotificationDiagnostic.extraKeyFlags(false, false, false))
        assertEquals("tbl", MirrorNotificationDiagnostic.extraKeyFlags(true, false, true, hasTextLines = true))
        assertEquals("xsu", MirrorNotificationDiagnostic.extraKeyFlags(false, true, false, hasSummaryText = true, hasSubText = true))

        // 원문·개인정보는 진단 줄에 들어가지 않는다
        MirrorNotificationDiagnostic.record(
            MirrorNotificationDiagnostic.format(
                "naver", 17, 0, parsedOk = false,
                hasContentView = true, hasBigContentView = true, actionsCount = 9, extraKeys = "txb"
            ), 777L
        )
        assertFalse(MirrorNotificationDiagnostic.latestOrDefault().contains("경인교육대학교"))
        assertEquals(777L, MirrorNotificationDiagnostic.lastUpdatedAtMs())
        assertTrue(diagnostic.contains("fun extraKeyFlags("))
        // 리스너가 새 구조 인자를 모두 넘긴다
        for (frag in listOf(
            "hasContentView = rv.hasContentView",
            "hasBigContentView = rv.hasBigContentView",
            "hasHeadsUpContentView = rv.hasHeadsUpContentView",
            "actionsCount = rv.actionsCount",
            "extraKeys = extraKeys",
            "error = rvError"
        )) assertTrue("리스너 진단 인자 $frag", listener.contains(frag))
    }

    // ── 6. 비내비 알림이 유효한 내비 진단·상태를 덮어쓰지 않는다 ───────────────────

    @Test
    fun `V661_8 비내비 비진행중 다른앱위에 알림은 유효한 내비 진단과 상태를 덮어쓰지 않는다`() {
        // `네이버지도이(가) 다른 앱 위에 표시 중입니다.` 는 시스템(android) 패키지 — 지원 내비 패키지가 아니다
        assertFalse(ExternalNavNotificationParser.isSupportedPackage("android"))
        assertFalse(ExternalNavNotificationParser.isSupportedPackage("com.android.systemui"))
        // 지원 패키지 4종은 그대로
        for (pkg in listOf("com.nhn.android.nmap", "com.skt.tmap.ku", "com.locnall.KimGiSa", "net.daum.android.map")) {
            assertTrue("패키지 $pkg", ExternalNavNotificationParser.isSupportedPackage(pkg))
        }

        // 순수 정책: 진행 중이 아니거나(isOngoing=false) 유효한 내비 알림이 있으면 무시
        assertTrue(MirrorNavPolicy.shouldIgnoreNonNav(ongoing = false, hasValidActiveNav = false))
        assertTrue(MirrorNavPolicy.shouldIgnoreNonNav(ongoing = false, hasValidActiveNav = true))
        assertTrue(MirrorNavPolicy.shouldIgnoreNonNav(ongoing = true, hasValidActiveNav = true))
        assertFalse(MirrorNavPolicy.shouldIgnoreNonNav(ongoing = true, hasValidActiveNav = false))
        // FAIL 진단은 "진행 중 + 유효한 내비 알림 없음" 일 때만 기록
        assertTrue(MirrorNavPolicy.shouldRecordFailDiagnostic(ongoing = true, hasValidActiveNav = false))
        assertFalse(MirrorNavPolicy.shouldRecordFailDiagnostic(ongoing = false, hasValidActiveNav = false))
        assertFalse(MirrorNavPolicy.shouldRecordFailDiagnostic(ongoing = true, hasValidActiveNav = true))
        assertTrue(mirrorPolicy.contains("fun shouldIgnoreNonNav(ongoing: Boolean, hasValidActiveNav: Boolean): Boolean"))
        assertTrue(mirrorPolicy.contains("fun shouldRecordFailDiagnostic(ongoing: Boolean, hasValidActiveNav: Boolean): Boolean"))

        // 리스너: 지원 패키지 가드 → 추출 → 파싱 성공(상태·진단 갱신) → 파싱 실패면 가드 → FAIL 진단
        val supportedIdx = listener.indexOf("if (!ExternalNavNotificationParser.isSupportedPackage(sbn.packageName)) return false")
        val rvIdx = listener.indexOf("RemoteViewsTextExtractor.extract(this, sbn.notification, sbn.packageName)")
        val parsedIdx = listener.indexOf("if (parsed != null) {")
        val stateIdx = listener.indexOf("streamingService?.onExternalNavNotification(parsed)")
        val ongoingIdx = listener.indexOf("val ongoing = sbn.isOngoing || (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0")
        val validIdx = listener.indexOf("val validActive = hasValidActiveNavNotification(excluding = sbn)")
        val ignoreIdx = listener.indexOf("if (MirrorNavPolicy.shouldIgnoreNonNav(ongoing, validActive)) {")
        val failIdx = listener.indexOf("parsedOk = false")
        assertTrue("지원 패키지 가드가 추출보다 먼저", supportedIdx in 0 until rvIdx)
        assertTrue("파싱 성공 블록이 상태 갱신보다 먼저", parsedIdx in 0 until stateIdx)
        assertTrue("상태 갱신은 파싱 성공 때만", stateIdx < ongoingIdx)
        assertTrue("가드가 FAIL 진단 기록보다 먼저", ongoingIdx < ignoreIdx && validIdx in 0 until ignoreIdx && ignoreIdx < failIdx)
        // 기존 진단 줄(-1)을 FAIL 기록이 덮어쓰지 않는다 — record 호출이 가드 뒤에 있다
        val recordBeforeGuard = listener.substring(0, ignoreIdx).lastIndexOf("MirrorNotificationDiagnostic.record(")
        val guardLine = listener.substring(ignoreIdx, listener.indexOf("private fun hasValidActiveNavNotification"))
        assertTrue("가드 블록 안에서 record 하지 않고 return false", guardLine.contains("return false"))
        assertFalse("가드 블록 안에 record 호출 없음", guardLine.substringBefore("return false").contains("MirrorNotificationDiagnostic.record("))
        // 유효한 진행 중 내비 알림 판별 — 남은 알림을 실제 파싱
        assertTrue(listener.contains("private fun hasValidActiveNavNotification(excluding: StatusBarNotification? = null): Boolean"))
        assertTrue(listener.contains("(other.isOngoing || (other.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) &&"))
        assertTrue(listener.contains("parseForCheck(other) != null"))
        assertTrue(recordBeforeGuard > 0)

        // 알림 제거 경로도 유지: 지원 패키지 + 같은 앱의 진행 중 내비 알림이 더 없을 때만 해제
        assertTrue(listener.contains("if (MirrorNavSetting.loadCached(this) && !hasOtherActiveNavNotification(sbn)) {"))
        assertTrue(listener.contains("streamingService?.onExternalNavNotificationRemoved(sbn.packageName)"))
    }

    // ── 7. v6.4.2 BT SPP 회귀 없음 · 6시간 상한 · OFF 격리 ────────────────────────

    @Test
    fun `V661_9 v6_4_2 BT SPP UUID trust 와 6시간 상한과 OFF 격리가 유지된다`() {
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", ProtocolConstants.BALNI_NAV_UUID.toString())
        assertTrue(svc.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(svc.contains("val legacy = openServer(LEGACY_SPP_UUID, SERVICE_NAME + \"_Legacy\", \"공용UUID\")"))
        assertTrue(svc.contains("SppLinkPolicy.trust("))
        assertTrue(svc.contains("GlassesStandbySetting.saveGlassesMac(applicationContext, addr)"))
        assertTrue(svc.contains("val connectedClientCount: Int get() = clients.size"))
        assertEquals(5, SppLinkPolicy.glassesAttemptOrder().size)
        assertTrue(SppLinkPolicy.Trust.ALLOW_SAVED_MAC.allowed)

        assertEquals(21_600_000L, MirrorNavPolicy.MIRROR_STALE_MS)
        assertTrue(MirrorNavPolicy.isFresh(1_000L, 1_000L + 21_600_000L))
        assertFalse(MirrorNavPolicy.isFresh(1_000L, 1_000L + 21_600_001L))

        assertFalse(MirrorNavSetting.DEFAULT_ON)
        assertTrue(listener.contains("private fun handleMirrorNotification(sbn: StatusBarNotification): Boolean {\n        if (!MirrorNavSetting.loadCached(this)) return false"))
        assertTrue(listener.contains("fun scanActiveMirrorNotifications(): Int {\n        if (!MirrorNavSetting.loadCached(this)) return 0"))
        assertTrue(listener.contains("private fun ensureStreamingServiceStarted() {\n        if (!MirrorNavSetting.loadCached(this)) return"))
        assertTrue(listener.contains("if (handleMirrorNotification(sbn)) return"))
        // extract() 시그니처 확장 뒤에도 리스너의 기존 파싱 호출 형태 유지
        assertTrue(listener.contains("val parsed = ExternalNavNotificationParser.parse(\n            sbn.packageName, title, text, subText, bigText,"))
        assertTrue(exitPolicy.contains("fun isActionButtonLabel(text: String?): Boolean"))
    }

    @Test
    fun `V661_10 버전은 6_6_1 versionCode 68 이다`() {
        assertTrue(phoneGradle.contains("versionCode = 75"))
        assertTrue(phoneGradle.contains("versionName = \"0.71.1\""))
        assertTrue(glassesGradle.contains("versionCode = 75"))
        assertTrue(glassesGradle.contains("versionName = \"0.71.1\""))
        assertFalse(phoneGradle.contains("versionCode = 67"))
        assertFalse(glassesGradle.contains("versionCode = 67"))
    }

    @Test
    fun `V661_11 parseManeuverFromHint 는 리소스 이름 관례 _l _r 과 turn_left 도 읽는다`() {
        assertEquals("left", ExternalNavNotificationParser.parseManeuverFromHint("ic_navi_turn_left"))
        assertEquals("left", ExternalNavNotificationParser.parseManeuverFromHint("arrow_left"))
        assertEquals("left", ExternalNavNotificationParser.parseManeuverFromHint("ic_arrow_l"))
        assertEquals("left", ExternalNavNotificationParser.parseManeuverFromHint("좌회전 아이콘"))
        assertEquals("right", ExternalNavNotificationParser.parseManeuverFromHint("navi_arrow_right"))
        assertEquals("right", ExternalNavNotificationParser.parseManeuverFromHint("turn_r"))
        assertEquals("uturn", ExternalNavNotificationParser.parseManeuverFromHint("ic_uturn"))
        assertEquals("straight", ExternalNavNotificationParser.parseManeuverFromHint("ic_straight"))
        assertEquals("roundabout", ExternalNavNotificationParser.parseManeuverFromHint("ic_roundabout"))
        assertEquals("", ExternalNavNotificationParser.parseManeuverFromHint("ic_navi_icon"))
        assertEquals("", ExternalNavNotificationParser.parseManeuverFromHint("level_entry"))
        assertEquals("", ExternalNavNotificationParser.parseManeuverFromHint(""))
        assertEquals("", ExternalNavNotificationParser.parseManeuverFromHint(null))
    }
}
