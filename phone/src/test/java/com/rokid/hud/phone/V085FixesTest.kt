package com.rokid.hud.phone

import com.rokid.hud.shared.guide.ArrowFlipGuardPolicy
import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.MyCarArrowPolicy
import com.rokid.hud.shared.guide.PendingSpeechQueue
import com.rokid.hud.shared.guide.RouteTangentPolicy
import com.rokid.hud.shared.guide.TripleRoadSignPolicy
import com.rokid.hud.shared.guide.TtsInitQueuePolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos

/**
 * v0.85 phone 회귀 테스트 — 펌업 6건(시작 멘트 · 첫 실행 무음 · IC 화살표 뒤집힘 · 도로표지판 상자 ·
 * 입구 도착·양쪽 앱 종료 · 음성 제한속도 오인식)의 정책·배선·동작 검증.
 */
class V085FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val glassesSrc = "glasses/src/main/java/com/rokid/hud/glasses"
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val btAudio by lazy { repoFile("$phoneSrc/BluetoothAudioRouter.kt").readText() }
    private val matcherSrc by lazy { repoFile("$phoneSrc/GpsMapMatcher.kt").readText() }
    private val hudView by lazy { repoFile("$glassesSrc/HudView.kt").readText() }

    // ── 1. GUIDANCE-START-TTS-01 ─────────────────────────────────────────────
    @Test
    fun `V085_1 길안내 시작 멘트는 길안내를 시작합니다 로 실주행-모의주행 동일하고 재경로-재시작 중복 발화가 없다`() {
        assertEquals("길안내를 시작합니다.", GuidanceVoice.START_TEXT)
        val v = GuidanceVoice()
        assertEquals("길안내를 시작합니다.", v.onGuidanceStarted())
        // 재연결·재경로·경유지 추가로 경로가 다시 계산돼도 시작 멘트를 또 읽지 않는다
        assertNull(v.onGuidanceStarted())
        assertNull(v.onGuidanceStarted())
        assertEquals(GuidanceVoice.END_TEXT, v.onGuidanceEnded())
        // 새 여정은 다시 한 번
        assertEquals("길안내를 시작합니다.", v.onGuidanceStarted())
        // 모의주행(대중교통 3모드 공통)도 같은 상수로 시작한다 — 실주행=모의주행 동일 문구
        val demo = NavigationDemoPlayer(TravelMode.TRANSIT)
        val first = demo.segments.mapNotNull { it.voice }.first()
        assertTrue("모의주행 첫 음성: $first", first.startsWith(GuidanceVoice.START_TEXT))
        // 실주행 길안내 시작 경로가 같은 상수를 쓴다
        assertTrue(nav.contains("guidanceVoice.onGuidanceStarted()"))
        assertTrue(nav.contains("callback.onGuidanceAnnouncement(start + suffix)"))
        assertTrue(main.contains("GuidanceAudioPolicy.demoVoiceAsNotice(text)"))
        assertTrue(GuidanceAudioPolicy.demoVoiceAsNotice("길안내를 시작합니다. 도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요."))
        // 옛 문구가 코드에 남아 있지 않다(테스트 문서 주석 제외)
        assertFalse(GuidanceVoice.START_TEXT.contains("시작하겠습니다"))
    }

    // ── 2. FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01 ──────────────────────────
    @Test
    fun `V085_2 펌업 직후 첫 실행 TTS 초기화 중에는 엔진을 재생성하지 않고 발화를 대기열에 쌓아 onInit 뒤 순서대로 읽는다`() {
        // ① 초기화 중 판정·재생성 금지 — init 직후 ttsReady=false 라도 유예 안이면 재생성하지 않는다
        assertTrue(TtsInitQueuePolicy.isInitializing(ttsReady = false, initRequestedAtMs = 1_000L, nowMs = 1_500L))
        assertTrue(TtsInitQueuePolicy.isInitializing(ttsReady = false, initRequestedAtMs = 1_000L, nowMs = 1_000L + TtsInitQueuePolicy.INIT_GRACE_MS))
        assertFalse(TtsInitQueuePolicy.isInitializing(ttsReady = false, initRequestedAtMs = 1_000L, nowMs = 1_000L + TtsInitQueuePolicy.INIT_GRACE_MS + 1))
        assertFalse(TtsInitQueuePolicy.isInitializing(ttsReady = true, initRequestedAtMs = 1_000L, nowMs = 1_500L))
        assertFalse(TtsInitQueuePolicy.isInitializing(ttsReady = false, initRequestedAtMs = 0L, nowMs = 1_500L))
        assertFalse(
            "초기화 중에는 엔진 재-init 금지",
            TtsInitQueuePolicy.shouldReinit(ttsReady = false, initializing = true, errorStreak = 5, msSinceLastReinit = Long.MAX_VALUE)
        )
        assertTrue(
            "초기화 실패 후 간격이 지나면 재시도",
            TtsInitQueuePolicy.shouldReinit(ttsReady = false, initializing = false, errorStreak = 0, msSinceLastReinit = Long.MAX_VALUE)
        )
        assertFalse(TtsInitQueuePolicy.shouldReinit(ttsReady = false, initializing = false, errorStreak = 0, msSinceLastReinit = 1_000L))

        // ② 대기열 — 순서 유지, notice 표시, TTL 만료 제거, 용량 초과 시 오래된 것부터 버림
        val q = PendingSpeechQueue(capacity = 3, ttlMs = 10_000L)
        assertTrue(q.add(TtsInitQueuePolicy.PendingUtterance("길안내를 시작합니다.", "guidance_notice_1", TtsInitQueuePolicy.QUEUE_FLUSH, notice = true, queuedAtMs = 1_000L)))
        assertTrue(q.add(TtsInitQueuePolicy.PendingUtterance("300미터 앞 우회전입니다.", "nav_step", TtsInitQueuePolicy.QUEUE_ADD, queuedAtMs = 1_100L)))
        assertFalse("같은 문장·id 중복은 무시", q.add(TtsInitQueuePolicy.PendingUtterance("300미터 앞 우회전입니다.", "nav_step", TtsInitQueuePolicy.QUEUE_ADD, queuedAtMs = 1_200L)))
        assertTrue(q.hasPendingNotice())
        assertTrue(q.add(TtsInitQueuePolicy.PendingUtterance("a", "x", TtsInitQueuePolicy.QUEUE_ADD, queuedAtMs = 1_300L)))
        assertTrue(q.add(TtsInitQueuePolicy.PendingUtterance("b", "y", TtsInitQueuePolicy.QUEUE_ADD, queuedAtMs = 1_400L)))
        assertEquals(3, q.size)
        assertTrue("가장 오래된 항목이 밀려남", q.snapshot().none { it.text == "길안내를 시작합니다." })
        assertFalse("notice 가 밀려나면 더 이상 대기 notice 없음", q.hasPendingNotice())
        val fresh = q.drainFresh(2_000L)
        assertEquals("넣은 순서 유지", listOf("300미터 앞 우회전입니다.", "a", "b"), fresh.map { it.text })
        assertEquals(0, q.size)

        val q2 = PendingSpeechQueue(capacity = 4, ttlMs = 10_000L)
        q2.add(TtsInitQueuePolicy.PendingUtterance("old", "1", TtsInitQueuePolicy.QUEUE_FLUSH, queuedAtMs = 1_000L))
        q2.add(TtsInitQueuePolicy.PendingUtterance("new", "2", TtsInitQueuePolicy.QUEUE_FLUSH, queuedAtMs = 20_000L))
        assertEquals("TTL 지난 늦은 안내는 버림", listOf("new"), q2.drainFresh(25_000L).map { it.text })
        assertFalse(TtsInitQueuePolicy.isFresh(1_000L, 1_000L + TtsInitQueuePolicy.PENDING_TTL_MS + 1))

        // ③ 배선 — 초기화 중 발화는 버리지 않고 대기→onInit 성공 뒤 flush, 초기화 중 재-init 금지
        assertTrue(btAudio.contains("private val pendingSpeech = com.rokid.hud.shared.guide.PendingSpeechQueue()"))
        assertTrue(btAudio.contains("private fun deferIfInitializing("))
        assertTrue(btAudio.contains("private fun flushPendingSpeech()"))
        assertTrue(btAudio.contains("TtsInitQueuePolicy.isInitializing("))
        assertTrue(btAudio.contains("TtsInitQueuePolicy.shouldReinit("))
        assertTrue("init 요청 시각 기록", btAudio.contains("ttsInitRequestedAtMs = android.os.SystemClock.elapsedRealtime()"))
        assertTrue("onInit 성공에서 대기열 발화", btAudio.contains("flushPendingSpeech()"))
        // 첫 실행 길안내 시작 멘트 · 첫 회전 안내 · 알림 · 도보 · 대중교통 모두 초기화 중이면 대기
        for (id in listOf("\"nav_step\"", "\"walk_step\"", "\"transit_stop\"", "\"transit_arrival\"", "NOTICE_ID_PREFIX"))
            assertTrue("$id 대기", btAudio.contains(id))
        assertTrue(btAudio.contains("if (deferIfInitializing(text, utteranceId, queue, notice = true)) return"))
        assertTrue("stopSpeech 는 대기열도 비운다", btAudio.contains("pendingSpeech.clear()"))
        // 부팅 후 첫 기동 음성 설정 복원 — onInit 에서 목소리·속도·볼륨·라우팅 재적용(기존 유지 + flush)
        assertTrue(btAudio.contains("applyVoiceSettings()"))
        assertTrue(btAudio.contains("ensureAudibleVolume()\n                flushPendingSpeech()"))
        // TTS 설정 기본값 ON 복원(덮어쓰기 업데이트 뒤에도 true)
        assertTrue(main.contains("getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)"))
    }

    // ── 3. IC-EXIT-ARROW-FLIP-FIX-01 ─────────────────────────────────────────
    @Test
    fun `V085_3 IC 출구 화살표 180도 뒤집힘 방지 - 접선 히스테리시스-불가능 반전 차단-방향 일관 구간 선택-지도 기하 180 가드`() {
        // ① 접선 vs GPS 불일치는 연속 3틱 이상일 때만 갈아탄다
        assertFalse(ArrowFlipGuardPolicy.sustainedDisagreement(1))
        assertFalse(ArrowFlipGuardPolicy.sustainedDisagreement(2))
        assertTrue(ArrowFlipGuardPolicy.sustainedDisagreement(3))
        // ② 한 fix 만의 150° 넘는 반전은 차량이 만들 수 없다
        assertTrue(ArrowFlipGuardPolicy.isImpossibleReversal(10.0, 190.0, 12.0))
        assertFalse(ArrowFlipGuardPolicy.isImpossibleReversal(10.0, 100.0, 12.0))
        assertFalse("정차 중엔 기존 유지 로직", ArrowFlipGuardPolicy.isImpossibleReversal(10.0, 190.0, 0.2))
        assertFalse(ArrowFlipGuardPolicy.acceptSustainedReversal(2))
        assertTrue(ArrowFlipGuardPolicy.acceptSustainedReversal(3))
        // 33 지도 기하로 좌우를 뒤집어도 되는 각도 범위 (25° 초과 ~ 150° 이하)
        assertFalse("±180° 근처는 반대 방향 오류", ArrowFlipGuardPolicy.mapDirectionTrustworthy(178.0))
        assertFalse(ArrowFlipGuardPolicy.mapDirectionTrustworthy(-170.0))
        assertTrue(ArrowFlipGuardPolicy.mapDirectionTrustworthy(70.0))
        assertFalse(ArrowFlipGuardPolicy.mapDirectionTrustworthy(10.0))
        // ±180° 에서는 안내 표기를 뒤집지 않는다
        assertEquals("left", CenterManeuverPolicy.alignWithMapDirection("left", -178.0))
        assertEquals("right", CenterManeuverPolicy.alignWithMapDirection("right", 176.0))
        // 히스테리시스 — 경계(35° < 20+30)에서 직전 표시가 안내 표기 쪽이면 한 프레임에 뒤집지 않는다
        assertEquals("left", CenterManeuverPolicy.applyFlipHysteresis("right", "left", 35.0, prevShown = "left"))
        assertEquals("right", CenterManeuverPolicy.applyFlipHysteresis("right", "left", 70.0, prevShown = "left"))
        // ④ 방향 일관 경로 구간 선택 — 왕복·램프 귀로(반대 방향) 구간을 후보에서 뺀다
        val segs = listOf(5.0 to 90.0, 8.0 to 270.0)
        assertEquals(90.0, ArrowFlipGuardPolicy.chooseConsistentTangent(segs, prevHeadingDeg = 85.0)!!, 0.001)
        assertEquals(270.0, ArrowFlipGuardPolicy.chooseConsistentTangent(segs, prevHeadingDeg = 265.0)!!, 0.001)
        assertEquals(90.0, ArrowFlipGuardPolicy.chooseConsistentTangent(segs, prevHeadingDeg = null)!!, 0.001)

        // ⑤ 부평IC 출구 램프 좌표 시뮬레이션 — 램프가 짧은 점 지그재그여도 접선이 180° 튀지 않는다
        val lat0 = 37.5256
        val lng0 = 126.7224
        val mLat = 111_320.0
        val mLng = 111_320.0 * cos(Math.toRadians(lat0))
        fun wp(n: Double, e: Double) = Waypoint(lat0 + n / mLat, lng0 + e / mLng)
        // 본선 북상 → 출구 램프 동쪽으로 빠져나가며 남동쪽으로 꺾이는 램프 (짧은 구간에 지그재그 spike 1개 포함)
        val ramp = listOf(
            wp(0.0, 0.0), wp(20.0, 0.0), wp(40.0, 2.0), wp(42.0, 1.2), wp(46.0, 6.0),
            wp(52.0, 14.0), wp(60.0, 24.0), wp(70.0, 34.0), wp(82.0, 42.0)
        )
        val snapper = RouteSnapper(ramp)
        // 첫 구간(북쪽) 접선은 북쪽(0°) 근처
        val t0 = snapper.tangentAt(0)
        assertTrue("본선 접선 북쪽: $t0", t0 < 20.0 || t0 > 340.0)
        // 지그재그 spike 구간(2→3)에서도 앞쪽 12m 를 본 부드러운 접선이라 180° 반전이 없다
        for (i in 0 until ramp.size - 1) {
            val t = snapper.tangentAt(i)
            assertTrue("램프 구간 $i 접선이 반대(180°)로 튀지 않는다: $t", t < 140.0 || t > 220.0)
        }
        assertEquals(t0, RouteTangentPolicy.smoothTangentDeg(ramp, 0), 0.001)

        // GpsMapMatcher: GPS 방위가 한 틱 180° 뒤집혀 들어와도 접선(북쪽)을 유지한다
        val straight = (0..10).map { wp(it * 100.0, 0.0) }
        val m = GpsMapMatcher()
        m.setRoute(straight)
        var t = 1_000L
        var prevBearing = 0.0
        var fixed: MatchedFix? = null
        for (i in 0 until 12) {
            val north = i * 12.0
            // 짝수 틱은 정상 GPS 방위 0°, 홀수 틱은 180° 노이즈(램프 곡선·GPS 방위 뒤집힘)
            val gpsBearing = if (i % 2 == 1) 180f else 0f
            fixed = m.onFix(GpsSample(lat0 + north / mLat, lng0, accuracyM = 5f, speedMps = 11f, bearingDeg = gpsBearing, hasBearing = true, timeMs = t))
            t += 1_000L
            val b = fixed?.bearingDeg ?: 0.0
            if (i > 0) {
                val d = kotlin.math.abs(((b - prevBearing) % 360.0 + 540.0) % 360.0 - 180.0)
                assertTrue("fix $i 에서 방위가 180° 뒤집히지 않는다: prev=$prevBearing now=$b", d < 90.0)
            }
            prevBearing = b
        }
        assertNotNull(fixed)
        // 배선 확인 — 폰·안경 모두 방향 일관 접선 + 반전 가드 사용
        assertTrue(matcherSrc.contains("ArrowFlipGuardPolicy.sustainedDisagreement("))
        assertTrue(matcherSrc.contains("ArrowFlipGuardPolicy.isImpossibleReversal("))
        assertTrue(matcherSrc.contains("RouteTangentPolicy.smoothTangentDeg("))
        assertTrue(svc.contains("MyCarArrowPolicy.routeTangentHeadingDeg(nav.routePoints, lat, lng, prevHoldDeg)"))
        assertTrue(hudView.contains("MyCarArrowPolicy.routeTangentHeadingDeg(\n            state.waypoints, state.latitude, state.longitude, playerHeadingHoldDeg\n        )"))
        assertTrue(hudView.contains("CenterManeuverPolicy.applyFlipHysteresis("))
        assertTrue(hudView.contains("lastTripleCenterManeuver"))
        assertFalse("안경 HudView 는 옛 전역 최근접 접선을 쓰지 않는다", hudView.contains("HudRenderPolicy.routeTangentHeadingDeg("))
    }

    // ── 4. TRIPLE-ROAD-SIGN-BOX-01 ───────────────────────────────────────────
    @Test
    fun `V085_4 도로표지판 상자 정책 - 짧은 방면명 1~2줄-거리-화살표-빈 테두리`() {
        // 방향 화살표는 중앙 화살표와 같은 SSOT
        assertEquals("left", TripleRoadSignPolicy.arrowManeuver("left"))
        assertEquals("right", TripleRoadSignPolicy.arrowManeuver("sharp_right"))
        assertEquals("slight_left", TripleRoadSignPolicy.arrowManeuver("slight_left"))
        assertEquals("straight", TripleRoadSignPolicy.arrowManeuver("straight"))
        assertEquals("uturn", TripleRoadSignPolicy.arrowManeuver("uturn"))
        // 방면명 다듬기
        assertEquals("봉오대로", TripleRoadSignPolicy.cleanName("좌회전 — 봉오대로"))
        assertEquals("부평IC 출구", TripleRoadSignPolicy.cleanName("부평IC 출구 방면"))
        assertEquals("", TripleRoadSignPolicy.cleanName("우회전"))
        assertEquals("", TripleRoadSignPolicy.cleanName("약 300m 앞 우회전"))
        assertEquals("김포공항", TripleRoadSignPolicy.cleanName("김포공항까지"))
        // 1~2줄 — 8자 초과는 공백 우선으로 나누고 둘째 줄은 말줄임
        assertEquals(listOf("봉오대로"), TripleRoadSignPolicy.nameLines("봉오대로"))
        assertEquals(listOf("부평IC 출구"), TripleRoadSignPolicy.nameLines("부평IC 출구"))
        // v0.91 (#3): 고아 단어 `출구`(2자) 금지 — 어절 균형 분할
        assertEquals(listOf("부평IC", "나들목 출구"), TripleRoadSignPolicy.nameLines("부평IC 나들목 출구"))
        val longName = "인천국제공항고속도로영종대교북인천방면"
        assertEquals(2, TripleRoadSignPolicy.nameLines(longName).size)
        assertTrue(TripleRoadSignPolicy.nameLines(longName)[1].endsWith("…"))
        assertTrue(TripleRoadSignPolicy.nameLines(longName).all { it.length <= TripleRoadSignPolicy.NAME_LINE_MAX_CHARS })

        val spec = TripleRoadSignPolicy.build(
            maneuver = "right", distanceText = "180m",
            dirLabel = "봉오대로", roadName = "경인고속도로", fallbackText = "우회전 — 봉오대로"
        )
        assertEquals("right", spec.arrowManeuver)
        assertEquals("180m", spec.distance)
        assertEquals(listOf("봉오대로"), spec.nameLines)
        assertTrue(spec.hasContent())
        // 2줄 모드(480×640 boxH=24) — 거리+방면명1 / 방면명2
        val two = TripleRoadSignPolicy.build("left", "1.2km", "부평IC 나들목 출구", "경인고속도로", "")
        assertEquals(listOf("1.2km 부평IC", "나들목 출구"), TripleRoadSignPolicy.textRows(two, 24f))
        // 1줄 모드(480×480 boxH≈16.8) — 한 줄
        assertEquals(1, TripleRoadSignPolicy.textRows(two, 16.8f).size)
        assertFalse(TripleRoadSignPolicy.twoLineMode(16.8f))
        assertTrue(TripleRoadSignPolicy.twoLineMode(24f))
        // 빈 내용이면 상자를 그리지 않는다
        assertFalse(TripleRoadSignPolicy.build("straight", "", "", "", "").hasContent())
        // 속이 빈 얇은 테두리 상수 — 채우기 없음(STROKE)으로 그린다
        assertTrue(TripleRoadSignPolicy.BORDER_STROKE_PX <= 1.5f)
        val boxFn = hudView.substringAfter("private fun drawTripleRoadSignBox(").substringBefore("    /**\n     * v0.76 (TRANSIT-MAP-ICON-01)")
        assertTrue(boxFn.contains("Paint.Style.STROKE"))
        assertFalse("채우기 없음", boxFn.contains("Paint.Style.FILL"))
        assertTrue(boxFn.contains("drawManeuverArrow("))
        assertTrue(boxFn.contains("TripleRoadSignPolicy.textRows("))
        // 우측 안내 글자 자리에서 상자를 부르고, 도보·대중교통은 기존 글자 유지
        assertTrue(hudView.contains("drawTripleRoadSignBox(canvas, roadRect, roadSignSpec)"))
        assertTrue(hudView.contains("TripleRoadSignPolicy.build("))
    }

    // ── 5. ARRIVAL-EXIT-BOTH-APPS-01 ─────────────────────────────────────────
    @Test
    fun `V085_5 목적지 입구 도착 판정 정교화 - 안내종료 문구 표출-발화 완료 뒤 폰-안경 종료`() {
        // ① 입구 반경 — 정확도와 무관하게 최대 15m, 정확도 10m → 8m, 정밀 2m → 1m, 집·회사 30m, 역 30m
        assertEquals(15.0, ArrivalEntrancePolicy.entranceRadiusM(20.0, false), 0.001)
        assertEquals(15.0, ArrivalEntrancePolicy.entranceRadiusM(30.0, false), 0.001)
        assertEquals(8.0, ArrivalEntrancePolicy.entranceRadiusM(10.0, false), 0.001)
        assertEquals(1.0, ArrivalEntrancePolicy.entranceRadiusM(2.0, false), 0.001)
        assertEquals(30.0, ArrivalEntrancePolicy.entranceRadiusM(10.0, true), 0.001)
        assertEquals(30.0, ArrivalEntrancePolicy.entranceRadiusM(10.0, false, isStation = true), 0.001)
        assertEquals(15.0, ArrivalEntrancePolicy.routeEndRadiusM(20.0, false), 0.001)
        assertTrue(ArrivalEntrancePolicy.remainingRouteOk(10.0, 20.0, false))
        assertFalse("경로 끝 20m 전은 아직 도착 아니다(정확도 20m)", ArrivalEntrancePolicy.remainingRouteOk(20.0, 20.0, false))

        // ② 입구(경로 끝) 기준 판정 — 정확도 20m 에서 목적지 20m 전 서행 정차는 도착이 아니다(예전엔 반경 25m 로 조기 도착)
        fun fix(tr: ArrivalGatePolicy.Tracker, entranceM: Double, tMs: Long) = tr.onFix(
            distToPinM = entranceM, remainingRouteM = entranceM, speedMps = 2.0, isHomeWork = false,
            stepNearEnd = true, accuracyM = 20.0, timeMs = tMs, distToEntranceM = entranceM
        )
        val early = ArrivalGatePolicy.Tracker()
        assertFalse(fix(early, 22.0, 1_000L))
        assertFalse(fix(early, 22.0, 2_000L))
        assertFalse(fix(early, 22.0, 5_000L))
        // 입구 14m(≤15m) 안에서 2틱+유지(오차 큼 → 4틱·3초) → 도착
        val near = ArrivalGatePolicy.Tracker()
        assertFalse(fix(near, 14.0, 1_000L))
        assertFalse(fix(near, 14.0, 2_000L))
        assertFalse(fix(near, 14.0, 3_000L))
        assertTrue("정확도 20m → 4틱+3초 유지에서 도착", fix(near, 14.0, 4_000L))

        // ③ 종료 순서 — 도착 즉시 autoExitNow 가 아니라 음성 유예 → 배너 → 안경 종료 → 폰 종료
        val grace = ArrivalExitTimingPolicy.speechGraceMs("도착하였습니다.", "안내를 종료합니다.", ttsEnabled = true)
        assertEquals(900L + ("도착하였습니다.".length + "안내를 종료합니다.".length) * 190L, grace)
        assertTrue(grace in ArrivalExitTimingPolicy.MIN_SPEECH_GRACE_MS..ArrivalExitTimingPolicy.MAX_SPEECH_GRACE_MS)
        assertEquals(1_500L, ArrivalExitTimingPolicy.speechGraceMs("x", "y", ttsEnabled = false))
        assertEquals(900L, ArrivalExitTimingPolicy.bannerShownBeforeExitMs())
        assertEquals(400L, ArrivalExitTimingPolicy.stopGraceMs())
        // 소스 배선
        val execBody = svc.substringAfter("private fun executeArrivalImmediateExit(session: Int) {").substringBefore("    // ── v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착 후")
        assertFalse("도착 즉시 autoExitNow 를 보내지 않는다", execBody.contains("autoExitNowFlag = true"))
        assertTrue(execBody.contains("startArrivalExitSequence(grace)"))
        assertTrue(execBody.contains("ArrivalExitTimingPolicy.speechGraceMs("))
        assertTrue(execBody.contains("scheduleFeedbackUploadOnExit()"))
        assertTrue(svc.contains("arrivalEndBannerText = GuidanceVoice.ARRIVAL_END_TEXT"))
        assertTrue(svc.contains("if (arrivalEndBannerText.isNotBlank()) return arrivalEndBannerText"))
        assertTrue(svc.contains("private fun finishArrivalExitSequence()"))
        assertTrue(svc.contains("mainHandler.postDelayed(arrivalExitSignalRunnable, ArrivalExitTimingPolicy.bannerShownBeforeExitMs())"))
        // v0.95 (#11): flush 뒤에는 ack/유예를 shouldCloseSocket 으로 확인하는 폴링 러너가 소켓을 닫는다
        assertTrue(svc.contains("mainHandler.postDelayed(arrivalExitCloseCheckRunnable, ArrivalExitTimingPolicy.stopGraceMs())"))
        assertTrue(svc.contains("ArrivalExitTimingPolicy.shouldCloseSocket(arrivalExitAckReceived, elapsed)"))
        // v0.87 (ARRIVAL-EXIT-REAL-ONLY-01): 모의주행 도착은 앱을 닫지 않는다 — 종료 시퀀스는 실주행 전용
        val finishedBlock = svc.substringAfter("if (frame.finished) {").substringBefore("demoHandler.postDelayed(this, DEMO_TICK_MS)")
        assertFalse("모의주행 도착은 자동 종료 예약을 호출하지 않는다", finishedBlock.contains("scheduleDemoArrivalExit"))
        assertFalse("모의주행 도착은 자동 종료 시퀀스를 시작하지 않는다", finishedBlock.contains("startArrivalExitSequence"))
        assertTrue(svc.contains("startArrivalExitSequence(grace)"))
        // 종료 시퀀스 정리(좀비 서비스·중복 종료 방지) — 시작·연결 해제 때 취소
        assertTrue(svc.contains("arrivalExitPending = false"))
        assertTrue(svc.contains("mainHandler.removeCallbacks(arrivalExitBannerRunnable)"))
        assertTrue(svc.contains("mainHandler.removeCallbacks(arrivalExitSignalRunnable)"))
        // TTS 설정을 콜백으로 받아 음성 유예 계산
        assertTrue(nav.contains("fun isTtsEnabledForExit(): Boolean = true"))
        assertTrue(main.contains("override fun isTtsEnabledForExit(): Boolean"))
        // 도착 판정은 입구(경로 끝)까지 거리를 넘긴다
        assertTrue(nav.contains("val distToEntranceM = if (routeEndWp != null)"))
        assertTrue(nav.contains("distToEntranceM = distToEntranceM,"))
        assertTrue(nav.contains("val routeEndWp = routeWaypoints.lastOrNull()"))
        // 안경 종료 신호는 기존 finishFromAutoExit 그대로
        val hudActivity = repoFile("$glassesSrc/HudActivity.kt").readText()
        assertTrue(hudActivity.contains("if (newState.autoExitNow) {"))
        assertTrue(hudActivity.contains("finishFromAutoExit()"))
    }

    // ── 6. VOICE-QUERY-SPEEDLIMIT-MISPARSE-FIX-01 ──────────────────────────
    @Test
    fun `V085_6 현 위치에서 고속도로 안내 방향 표시 는 제한속도 질의로 오인식되지 않는다`() {
        // GitHub 음성제보 feedback_1798405437132.json (v0.84, 경명대로) 재현
        val bug = VoiceFieldReportParser.parse("현 위치에서 고속도로 안내 방향 표시")
        assertTrue("$bug", bug is FieldReportCommand.Unknown)
        assertFalse(VoiceFieldReportParser.parse("고속도로 방향 표시해줘") is FieldReportCommand.QuerySpeedLimit)
        assertFalse(VoiceFieldReportParser.parse("고속도로 안내 방향 표시") is FieldReportCommand.QuerySpeedLimit)
        assertFalse(VoiceFieldReportParser.parse("안내 방향 표시") is FieldReportCommand.QuerySpeedLimit)
        assertEquals("현위치에서안내방향표시", VoiceFieldReportParser.stripHighwayWords("현위치에서고속도로안내방향표시"))
        // 기존 제한속도 질의는 그대로
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("제한속도 얼마야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("여기 몇키로야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("지금 속도 제한 알려줘"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("고속도로 제한속도 얼마야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("고속도로 속도 얼마야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("여기 제한속도"))
        assertEquals(FieldReportCommand.SetSpeedLimit(80), VoiceFieldReportParser.parse("제한속도 80으로 수정"))
    }
}
