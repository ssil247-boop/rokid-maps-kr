package com.rokid.hud.phone

import com.rokid.hud.shared.guide.DemoTimingPolicy
import com.rokid.hud.shared.guide.DriveRecording
import com.rokid.hud.shared.guide.DriveReplayPolicy
import com.rokid.hud.shared.guide.DriveSample
import com.rokid.hud.shared.guide.RerouteRoadPolicy
import com.rokid.hud.shared.guide.RoadObservation
import com.rokid.hud.shared.guide.VoiceDuckPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.75 폰 회귀 테스트 —
 *  TRANSIT-PICK-01 · REROUTE-HWY-01 · VOICE-DUCK-01 · DEMO-REPLAY-01 · ROUTE-LEARN-01 · DEMO-REALSPEED-01
 */
class V075FixesTest {

    private fun repoFile(rel: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val demo by lazy { repoFile("$phoneSrc/NavigationDemoPlayer.kt").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val mainXml by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }

    // ── 1. TRANSIT-PICK-01: 대중교통 필터별 경로 선택 ──────────────────────────

    private fun opt(id: String, durSec: Double, transfers: Int, cat: String): TransitRouteOption {
        // TransitRouteOption 은 result(경로 결과)를 가진다 — 필터 분류에 필요한 필드만 채운다
        val result = RouteResult(
            waypoints = listOf(Waypoint(37.5, 126.7), Waypoint(37.51, 126.7)),
            steps = emptyList(), totalDistance = 1000.0, totalDuration = durSec, mode = "transit"
        )
        return TransitRouteOption(
            result = result, modeCategory = cat, modeLabel = cat, badges = emptyList(),
            fareWon = 1500, transferCount = transfers, durationSec = durSec,
            chainSummary = id, firstRide = null
        )
    }

    @Test
    fun `V075_TRANSIT1 모든 필터에서 고른 경로는 전체 목록의 올바른 인덱스로 이어진다`() {
        val options = listOf(
            opt("bus1", 2400.0, 1, "BUS"),
            opt("fast", 1800.0, 2, "SUBWAY"),
            opt("sub1", 2000.0, 0, "SUBWAY"),
            opt("bus2", 2700.0, 0, "BUS"),
            opt("mix", 1900.0, 1, "OTHER")
        )
        // 필터마다 첫 후보가 실제로 그 필터에 맞는 후보여야 하고, 전체 목록 인덱스가 유효해야 한다
        for (f in TransitFilter.entries) {
            val filtered = V53TransitOptionPolicy.apply(options, f)
            assertTrue("$f 후보 있음", filtered.isNotEmpty())
            val first = filtered.first()
            val fullIdx = options.indexOfFirst { it === first }
            assertTrue("$f 첫 후보가 전체 목록 인덱스로 연결돼야 한다", fullIdx in options.indices)
            // 필터별로 고른 그 후보가 필터 조건을 만족한다
            when (f) {
                TransitFilter.BUS_ONLY -> assertTrue(V53TransitOptionPolicy.isBusOnly(first))
                TransitFilter.SUBWAY_ONLY -> assertTrue(V53TransitOptionPolicy.isSubwayOnly(first))
                TransitFilter.FEWEST_TRANSFERS -> assertEquals(0, first.transferCount)
                TransitFilter.FASTEST -> assertTrue(first.durationSec <= 1800.0 + V53TransitOptionPolicy.FASTEST_TIE_SEC)
                TransitFilter.ALL -> assertEquals(options.minOf { it.durationSec }, first.durationSec, 0.001)
            }
            // 모든 카드가 전체 목록의 인덱스로 변환된다(필터된 인덱스 혼용 0건)
            for (card in V53TransitOptionPolicy.cards(options, f)) {
                assertTrue(options.any { it === card.option || it == card.option })
            }
        }
        // 서로 다른 필터는 서로 다른 부분집합을 만든다
        assertTrue(V53TransitOptionPolicy.countFor(options, TransitFilter.ALL) > V53TransitOptionPolicy.countFor(options, TransitFilter.BUS_ONLY))
        assertEquals(2, V53TransitOptionPolicy.countFor(options, TransitFilter.SUBWAY_ONLY))
    }

    @Test
    fun `V075_TRANSIT2 펼친 대중교통 목록이 스크롤 안에 있어 카드 탭과 길안내 버튼이 잘리지 않는다`() {
        // v0.75: mainRoot 를 ScrollView(mainScroll)로 감싸 긴 경로 목록에서도 길안내 버튼·하단 카드에 닿는다
        assertTrue("ScrollView 래퍼", mainXml.contains("android:id=\"@+id/mainScroll\""))
        val scrollIdx = mainXml.indexOf("@+id/mainScroll")
        val rootIdx = mainXml.indexOf("@+id/mainRoot")
        assertTrue("mainScroll 이 mainRoot 보다 먼저 시작", scrollIdx in 0 until rootIdx)
        assertTrue("mainRoot 높이는 wrap_content", mainXml.substring(rootIdx, rootIdx + 400).contains("android:layout_height=\"wrap_content\""))
        // 대중교통 목록 컨테이너는 mainRoot 안에 있다(닫기 위치 확인 — mainScroll 닫힘 전)
        val listIdx = mainXml.indexOf("@+id/transitOptionsList")
        val btnIdx = mainXml.indexOf("@+id/btnNavigate")
        val scrollClose = mainXml.indexOf("</ScrollView>")
        assertTrue(listIdx in rootIdx until scrollClose)
        assertTrue(btnIdx in rootIdx until scrollClose)
        // MainActivity: mainScroll 표시/숨김을 mainRoot 와 함께 맞춘다
        assertTrue(main.contains("mainScroll = findViewById(R.id.mainScroll)"))
        assertTrue(main.contains("mainScroll?.visibility = View.VISIBLE"))
        assertTrue(main.contains("mainScroll?.visibility = View.GONE"))
        // 카드 행은 클릭 리스너를 갖고 선택 인덱스는 전체 목록 기준이다
        assertTrue(main.contains("row.setOnClickListener { onTransitOptionTapped(optIdx) }"))
        assertTrue(main.contains("val optIdx = transitOptions.indexOfFirst { it === card.option }"))
        assertTrue(main.contains("selectedTransitIndex = index"))
        assertTrue(main.contains("val opt = transitOptions.getOrNull(selectedTransitIndex) ?: return"))
        // 필터 칩 클릭은 선택을 필터 첫 후보로 옮기고 목록·상단 소요시간을 맞춘다
        assertTrue(main.contains("val first = V53TransitOptionPolicy.apply(transitOptions, f).firstOrNull()"))
        assertTrue(main.contains("transitFilterRow.post {"))
        assertTrue(main.contains("applySelectedTransitOption()"))
    }

    // ── 2. REROUTE-HWY-01: 모든 도로 경로이탈 즉시 재탐색 ──────────────────────

    @Test
    fun `V075_REROUTE 국도 안내 중 고속도로 진입 회귀 - 관측 즉시 재탐색 배선이 있다`() {
        // 정책
        val hw = RoadObservation(
            actualHighway = true, actualRoadName = "경인고속도로", routeHighway = false, routeRoadName = "경인로",
            speedKmh = 82f, speedAvgKmh = 78f, accuracyM = 12f, rampRecent = true, crossTrackM = 30.0
        )
        assertTrue(RerouteRoadPolicy.isHighwayEntryMismatch(hw))
        assertTrue(RerouteRoadPolicy.shouldReroute(hw, 1, 60_000L))
        // 서비스: 실제 도로 관측을 내비에 넘긴다
        assertTrue(svc.contains("navigationManager?.updateRoadObservation("))
        assertTrue(svc.contains("actualHighway = roadClass.isHighway"))
        assertTrue(svc.contains("instructionSaysHighwayEntry("))
        // 내비: 관측으로 불일치를 판정하고 GPS 현위치에서 재탐색한다
        assertTrue(nav.contains("fun updateRoadObservation("))
        assertTrue(nav.contains("val pol = com.rokid.hud.shared.guide.RerouteRoadPolicy"))
        assertTrue(nav.contains("val mismatch = pol.isMismatch(obs)"))
        assertTrue(nav.contains("pol.shouldReroute(obs, roadMismatchConsecutive"))
        assertTrue(nav.contains("pol.nudgeStartPoint(startLat, startLng, headingDeg)"))
        assertTrue(nav.contains("calculateRoute(startLat, startLng, destLat, destLng)"))
        // 속도 추세(10초 평균) · 램프 이력 · 방위 불일치를 관측에 싣는다
        assertTrue(nav.contains("roadSpeedSamples"))
        assertTrue(nav.contains("rampRecentAtMs"))
        assertTrue(nav.contains("headingDelta = if (tangentDeg.isFinite()"))
        // 기존 경로선 이탈 재탐색(ReroutePolicy)도 그대로 남아 있다
        assertTrue(nav.contains("ReroutePolicy.shouldReroute("))
    }

    // ── 3. VOICE-DUCK-01: TTS 출력 중 원터치 음성 제보 ─────────────────────────

    @Test
    fun `V075_VOICE TTS·경고음 덕킹 뒤 듣기를 시작하고 ERROR_AUDIO·RECOGNIZER_BUSY 도 재시도 대상이다`() {
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_AUDIO))
        assertTrue(VoiceRetryPolicy.isRetryable(VoiceRetryPolicy.ERR_RECOGNIZER_BUSY))
        assertTrue(VoiceRetryPolicy.shouldRetry(VoiceDuckPolicy.ERR_AUDIO, 1, 1_000L))
        assertTrue(VoiceRetryPolicy.shouldRetry(VoiceDuckPolicy.ERR_RECOGNIZER_BUSY, 2, 1_000L))
        // 서비스: 원터치 → 덕킹 → 정착 대기 후 듣기 시작
        val startFn = svc.substring(svc.indexOf("fun startVoiceFieldReport()"), svc.indexOf("fun isVoiceFieldReportListening()"))
        val iDuck = startFn.indexOf("duckAudioForVoiceReport()")
        val iStart = startFn.indexOf("reporter.start(")
        assertTrue("덕킹이 듣기 시작보다 먼저", iDuck in 0 until iStart)
        assertTrue(startFn.contains("VoiceDuckPolicy.settleDelayMs(ducked)"))
        assertTrue(svc.contains("private fun duckAudioForVoiceReport(): Boolean"))
        assertTrue(svc.contains("uiCallback?.onVoiceReportDuck()"))
        assertTrue(svc.contains("warningChime.stopNow()"))
        assertTrue(svc.contains("speedAlertChime.stopNow()"))
        assertTrue(svc.contains("voiceNavigator?.stopSpeechNow()"))
        // MainActivity 콜백: btAudioRouter.stopSpeech() 로 진행 중 TTS 를 끊는다
        assertTrue(main.contains("override fun onVoiceReportDuck()"))
        assertTrue(main.contains("btAudioRouter.stopSpeech()"))
        // 주의 경고음 정지 API · TTS 재생 상태 조회
        val chime = repoFile("$phoneSrc/TmapWarningChime.kt").readText()
        assertTrue(chime.contains("fun stopNow()"))
        val router = repoFile("$phoneSrc/BluetoothAudioRouter.kt").readText()
        assertTrue(router.contains("fun isSpeakingNow()"))
        val speedChime = repoFile("$phoneSrc/SpeedAlertChime.kt").readText()
        assertTrue(speedChime.contains("fun isPlayingNow()"))
        // VoiceFieldReporter.start 는 정착 대기(settleMs)를 받는다
        val reporter = repoFile("$phoneSrc/VoiceFieldReporter.kt").readText()
        assertTrue(reporter.contains("fun start(settleMs: Long = 0L): Boolean"))
        assertTrue(reporter.contains("maxOf(START_DELAY_MS, settleMs)"))
    }

    // ── 4. DEMO-REPLAY-01: 실주행 기록 저장·재생 ────────────────────────────────

    @Test
    fun `V075_REPLAY 실주행 표본이 파일에 저장되고 같은 경로 모의주행에서 그대로 재생된다`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "balni_v075_replay_${System.nanoTime()}")
        var now = 1_000_000L
        val store = DriveRecordingStore(dir) { now }
        // 기록 없음 → 재생 없음
        val route = listOf(Waypoint(37.50, 126.70), Waypoint(37.505, 126.70), Waypoint(37.51, 126.70))
        assertNull(store.findReplayFor(route))
        // 실제 주행 세션 — 1초 간격 표본
        store.startSession("driving", "계양경찰서 → 루원시티 대성베르힐 2차", nowMs = now)
        val speeds = listOf(0f, 25f, 40f, 45f, 45f, 30f, 10f, 0f)
        speeds.forEachIndexed { i, v ->
            val lat = 37.50 + (i * 1.0 * (v / 3.6)) / 111_320.0
            store.addSample(lat, 126.70, v, 0f, "경명대로", nowMs = now)
            now += 1_000L
        }
        assertTrue(store.isRecording)
        val saved = store.finishSession("계양경찰서 → 루원시티 대성베르힐 2차", nowMs = now)
        assertNotNull("기록 저장", saved)
        assertEquals(8, saved!!.samples.size)
        assertEquals(7_000L, saved.durationMs)
        assertFalse(store.isRecording)
        // 파일에서 다시 읽힌다
        val reloaded = DriveRecordingStore(dir).loadAll()
        assertEquals(1, reloaded.size)
        assertEquals("계양경찰서 → 루원시티 대성베르힐 2차", reloaded[0].label)
        assertEquals(8, reloaded[0].samples.size)
        // 같은 경로 → 기록 선택 + 타임라인의 속도가 기록과 같다
        val rec = store.findReplayFor(route)
        assertNotNull(rec)
        val tl = store.timelineFor(rec!!, route)
        assertNotNull(tl)
        assertEquals(7_000L, tl!!.durationMs)
        assertEquals(45f, tl.speedAt(3_000L), 0.01f)
        assertEquals(0f, tl.speedAt(0L), 0.01f)
        // 다른 경로 → 기록 없음(기존 적정 속도 모의주행으로 폴백)
        val other = listOf(Waypoint(35.10, 129.00), Waypoint(35.11, 129.00), Waypoint(35.12, 129.00))
        assertNull(store.findReplayFor(other))
        // 너무 짧은 세션(2표본)은 저장하지 않는다
        store.startSession("driving", "짧음", nowMs = now)
        store.addSample(37.50, 126.70, 30f, 0f, "", nowMs = now)
        store.addSample(37.5005, 126.70, 30f, 0f, "", nowMs = now + 1_000L)
        store.cancelSession()
        assertEquals(1, store.loadAll().size)
        // 지우기
        store.clear()
        assertEquals(0, store.count())
        dir.deleteRecursively()

        // 서비스 배선: 주행 중 표본 누적 → 도착 시 저장 → 모의주행에서 기록 재생 주입
        assertTrue(svc.contains("driveRecordingStore.startSession(\"driving\", destinationName)"))
        assertTrue(svc.contains("driveRecordingStore.addSample("))
        assertTrue(svc.contains("driveRecordingStore.finishSession(destinationName, lastLat, lastLng)"))
        assertTrue(svc.contains("driveRecordingStore.cancelSession()"))
        assertTrue(svc.contains("val rec = driveRecordingStore.findReplayFor(route.waypoints)"))
        assertTrue(svc.contains("driveRecordingStore.timelineFor(rec, route.waypoints)"))
        assertTrue(svc.contains("NavigationDemoPlayer.fromRoute(route, mode, fromLat, fromLng, destName, hazards, replay = replay)"))
        // 재생기: 기록 타임라인의 시각·속도를 그대로 쓴다
        assertTrue(demo.contains("private val replay: ReplayTimeline? = null"))
        assertTrue(demo.contains("replay.elapsedAtProgress(leg.startM)"))
        assertTrue(demo.contains("replay.speedAt(t.toLong())"))
        assertTrue(demo.contains("val isReplay: Boolean get() = replay != null"))
        // 기록이 없으면 null → 기존 DemoSpeedPolicy 타임라인으로 폴백(코드에 남아 있다)
        assertTrue(demo.contains("DemoSpeedPolicy.legSpeeds("))
    }

    // ── 5. ROUTE-LEARN-01: 자주 가는 길 학습·우선순위 ───────────────────────────

    private fun routeCandidate(roads: List<String>, latOffset: Double): RouteCandidate {
        val wps = (0..10).map { i -> Waypoint(37.45 + latOffset + i * 0.001, 126.70) }
        val steps = roads.mapIndexed { i, r ->
            NavigationStep(r, "straight", 100.0, 0.0, 37.45 + latOffset + i * 0.001, 126.70, roadName = r)
        }
        val res = RouteResult(wps, steps, 1200.0, 900.0, "driving")
        return FrequentRoutePolicy.candidate(roads.first(), res)
    }

    @Test
    fun `V075_LEARN 최근·자주 달린 길이 우선 선택되고 학습은 도착 시 누적되며 ON-OFF·초기화가 있다`() {
        val day = 86_400_000L
        val now = 1_000L * day
        val candA = routeCandidate(listOf("계양대로", "경명대로"), 0.0)
        val candB = routeCandidate(listOf("벌말로", "아나지로"), 0.05)
        // 오래전(90일) 1번 vs 최근(1일) 3번 → 최근 길의 가중치가 더 커야 한다
        val history = listOf(
            FrequentRouteEntry("37.500,126.700", candB.roadNames, candB.cells, now - 90 * day),
            FrequentRouteEntry("37.500,126.700", candA.roadNames, candA.cells, now - 1 * day),
            FrequentRouteEntry("37.500,126.700", candA.roadNames, candA.cells, now - 2 * day),
            FrequentRouteEntry("37.500,126.700", candA.roadNames, candA.cells, now - 3 * day)
        )
        assertTrue(FrequentRoutePolicy.entryWeight(history[1], now) > FrequentRoutePolicy.entryWeight(history[0], now))
        val choice = FrequentRoutePolicy.choose(listOf(candB, candA), history, nowMs = now)
        assertNotNull(choice)
        assertTrue("자주·최근 달린 길 선택", choice!!.usedFrequent)
        assertEquals(FrequentRoutePolicy.NOTICE_USED_FREQUENT, choice.notice)
        assertEquals("계양대로", choice.candidateLabel)
        // 최근성 가중 점수는 0보다 크고, 이력이 없으면 폴백
        assertTrue(FrequentRoutePolicy.score(candA, history, now) > FrequentRoutePolicy.score(candB, history, now))
        val none = FrequentRoutePolicy.choose(listOf(candB, candA), emptyList(), nowMs = now)
        assertEquals(FrequentRoutePolicy.NOTICE_NO_HISTORY, none!!.notice)
        assertFalse(none.usedFrequent)

        // 학습 기록은 "경로 계산 시"가 아니라 "주행 완료(도착)" 시 누적한다
        val arrivalBlock = nav.substring(nav.indexOf("if (arrivalConfirmed) {"), nav.indexOf("if (arrivalConfirmed) {") + 2_500)
        assertTrue("도착 시 학습 기록", arrivalBlock.contains("FrequentRoutePrefs.get(context).record("))
        assertTrue(arrivalBlock.contains("FrequentRouteStore.destKey(destLat, destLng)"))
        assertTrue(arrivalBlock.contains("FrequentRoutePolicy.roadNamesOf(done)"))
        // 경로 계산 시 자동 기록은 제거됐다(같은 세션 1회 기록 블록 없음)
        val calcBlock = nav.substring(nav.indexOf("private fun applyRouteCalculationResult"), nav.indexOf("private fun applyRouteCalculationResult") + 4_000)
        assertFalse(calcBlock.contains("FrequentRoutePrefs.get(context).record("))
        // 후보 선택은 최근성 가중 nowMs 를 넘긴다
        val routing = repoFile("$phoneSrc/RoutingEngine.kt").readText()
        assertTrue(routing.contains("FrequentRoutePolicy.choose(distinct, history, nowMs = System.currentTimeMillis())"))
        // 설정 ON/OFF(기본 ON) · 초기화 · 학습 ON 이면 같은 목적지에서 학습 경로를 최우선으로 안내
        val setting = repoFile("$phoneSrc/FrequentRouteSetting.kt").readText()
        assertTrue(setting.contains("const val DEFAULT_ON = true"))
        assertTrue(setting.contains("fun isEnabled("))
        assertTrue(setting.contains("fun setEnabled("))
        assertTrue(setting.contains("fun clearAll("))
        assertTrue(detailXml.contains("android:id=\"@+id/switchRouteLearn\""))
        assertTrue(detailXml.contains("android:id=\"@+id/btnClearRouteLearn\""))
        assertTrue(detailXml.contains("자주 가는 길 학습"))
        assertTrue(main.contains("switchRouteLearn = findViewById(R.id.switchRouteLearn)"))
        assertTrue(main.contains("FrequentRouteSetting.setEnabled(this, on)"))
        assertTrue(main.contains("FrequentRouteSetting.clearAll(this)"))
        assertTrue(main.contains("routePreference == ROUTE_PREF_FREQUENT || FrequentRouteSetting.isEnabled(this)"))
    }

    // ── 6. DEMO-REALSPEED-01: 도보·자전거·대중교통 현실 속도 모의주행 ───────────

    @Test
    fun `V075_DEMO 도보·자전거·대중교통은 1× 현실 속도 타임라인을 쓰고 차량은 기존 압축을 유지한다`() {
        // 정책 수치
        assertEquals(4.5f, DemoTimingPolicy.WALK_KMH, 0.001f)
        assertEquals(18f, DemoTimingPolicy.BICYCLE_KMH, 0.001f)
        // v0.78 (WALK-DEMO-SIMPLE-TURN-01): 도보는 빠른 이벤트 진행(1.5~2.5초), 자전거·대중교통 승차는 1× 현실 속도
        assertFalse(DemoTimingPolicy.usesRealTime("walking"))
        assertTrue(DemoTimingPolicy.usesBriskWalk("walking"))
        assertTrue(DemoTimingPolicy.usesRealTime("bicycle"))
        assertTrue(DemoTimingPolicy.usesRealTime("transit"))
        assertFalse(DemoTimingPolicy.usesRealTime("driving"))
        assertEquals(1f, DemoTimingPolicy.DEFAULT_SPEED_MULTIPLIER, 0.001f)
        // 도보 900m → 12분(720초) — 현실 속도 계산 자체는 유지(모의주행은 briskWalkEventMs 사용)
        assertEquals(720_000L, DemoTimingPolicy.legDurationMs(DemoTimingPolicy.Leg(900.0, "walking")))
        // 재생기 배선: 현실 시간 분기 · 정류장/역 정차 · 배속 옵션 · 도보 빠른 이벤트
        assertTrue(demo.contains("DemoTimingPolicy.usesRealTime(mode.key)") || demo.contains("usesRealTime(mode.key) || mode == TravelMode.WALKING"))
        assertTrue(demo.contains("DemoTimingPolicy.demoLegDurationMs("))
        // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 승차 하위 구간 정차 수는 1곳만 센다
        assertTrue(demo.contains("if (leg.riding && (leg.transitInfo.isNotBlank() || leg.voice != null)) 1"))
        assertTrue(demo.contains("val isRealTime: Boolean get() = replay == null && DemoTimingPolicy.usesRealTime(mode.key)"))
        // 차량 압축 타임라인(30초)은 그대로 남아 있다
        assertTrue(demo.contains("const val ROUTE_TOTAL_MS = 30_000"))
        // 실주행 기록 재생은 현실 시간 분기보다 먼저다(기록이 있으면 기록이 우선)
        val iReplay = demo.indexOf("if (replay != null) {")
        val iReal = demo.indexOf("if (DemoTimingPolicy.usesRealTime(mode.key) || mode == TravelMode.WALKING) {")
        assertTrue(iReplay in 0 until iReal)
    }
}
