package com.rokid.hud.phone

import com.rokid.hud.shared.guide.TtsInitQueuePolicy
import com.rokid.hud.shared.guide.TurnInfoIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.99 (versionCode 105) 폰 배선·정책 테스트.
 *  - #10 `v0.99-VOICE-TTS-SILENT-DEBUG-01`: 초기화 전 큐·재시도·speak 결과 확인·3경로 비어있지 않은 음성·ttsStatus 진단
 *  - #11 `v0.99-UNDERPASS-SIDE-ARROW-CURVE-01`: 지하차도 옆길 화살표 3곳 + POV 곡선·아치 내 화살표 0
 *  - #9 `v0.99-HWY-EXIT-FIRST-AND-AREA-OVER-POI-01`: 고속도로 출구 어순·공식 방면 우선
 *  - #4 `v0.99-TRAFFIC-CALMING-3PATH-01`: traffic_calming 3경로 배선
 *  - #7 `v0.99-NODELINK-TURNINFO-BUNDLE-01`: 회전제한 공식 보조 경고
 *  - #5 `v0.99-NODELINK-HYBRID-INDEX-01`: assets 폴백·filesDir 우선·적응 반경 실매칭
 *  - #6/#2: 번들 영업소·통행료 출처 구분
 */
class V099FixesTest {

    private fun repoFile(rel: String): File {
        var dir = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private fun asset(name: String): String = repoFile("phone/src/main/assets/$name").readText(Charsets.UTF_8)

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val bt by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText() }
    private val view by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val roadSignClient by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/RoadSideDataClient.kt").readText() }
    private val hybridPolicy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HybridMapPolicy.kt").readText() }

    // ── #10 TTS 무음 감사·복구 ───────────────────────────────────────────────

    @Test
    fun `V099_10 초기화 중 발화는 버리지 않고 대기열에 넣어 onInit 뒤 재생한다`() {
        // init 요청 후 12초 유예 안 — 초기화 중으로 본다
        assertTrue(TtsInitQueuePolicy.isInitializing(false, 1_000L, 5_000L))
        assertFalse(TtsInitQueuePolicy.isInitializing(true, 1_000L, 5_000L))
        assertFalse("유예 지나면 초기화 중 아님", TtsInitQueuePolicy.isInitializing(false, 1_000L, 20_000L))
        // 초기화 중에는 절대 재생성하지 않는다
        assertFalse(TtsInitQueuePolicy.shouldReinit(false, true, 0, Long.MAX_VALUE))
        // 초기화 실패(유예 지남) 뒤에는 다음 발화에서 즉시 재시도(60초 쿨다운에 갇히지 않음)
        assertTrue(TtsInitQueuePolicy.shouldReinit(false, false, 0, Long.MAX_VALUE))
        // 쿨다운 안에는 재생성하지 않지만, onInit 실패 시 lastTtsReinitMs=0 → ensureTtsAlive 가 즉시 재시도 대상으로 본다
        assertFalse(TtsInitQueuePolicy.shouldReinit(false, false, 0, 1_000L))
        assertTrue(bt.contains("lastTtsReinitMs = 0L"))
        // 대기열 — 용량 초과 시 오래된 것부터, TTL 지난 것은 drain 에서 버림
        val q = com.rokid.hud.shared.guide.PendingSpeechQueue(capacity = 2, ttlMs = 1_000L)
        q.add(TtsInitQueuePolicy.PendingUtterance("첫 안내", "nav_step", 0, notice = false, queuedAtMs = 1_000L))
        q.add(TtsInitQueuePolicy.PendingUtterance("길안내를 시작하겠습니다.", "guidance_notice_1", 0, notice = true, queuedAtMs = 1_000L))
        assertEquals(2, q.size)
        assertTrue(q.hasPendingNotice())
        q.add(TtsInitQueuePolicy.PendingUtterance("세 번째", "nav_step", 0, notice = false, queuedAtMs = 1_100L))
        assertEquals(2, q.size)
        val drained = q.drainFresh(1_500L)
        assertEquals(listOf("길안내를 시작하겠습니다.", "세 번째"), drained.map { it.text })
        assertEquals(0, q.size)
        // 오래된 대기 항목은 버린다
        q.add(TtsInitQueuePolicy.PendingUtterance("늦은 안내", "nav_step", 0, queuedAtMs = 1_000L))
        assertTrue(q.drainFresh(9_000L).isEmpty())
        // 배선: deferIfInitializing 이 TTS_INITIALIZING·TTS_NOT_READY 둘 다 대기열에 넣는다
        assertTrue(bt.contains("lastGateReason != \"TTS_INITIALIZING\" && lastGateReason != \"TTS_NOT_READY\""))
        // stopSpeech 는 초기화 중 대기열을 비우지 않는다
        assertTrue(bt.contains("if (!com.rokid.hud.shared.guide.TtsInitQueuePolicy.isInitializing("))
        // onInit 실패 뒤 즉시 재시도 가능 + 대기 발화 재시도
        assertTrue(bt.contains("lastTtsReinitMs = 0L"))
        assertTrue(bt.contains("v0.99 (#10): 실패 뒤 60초 쿨다운에 갇혀 모든 안내가 무음이 되던 문제"))
    }

    @Test
    fun `V099_10 발화 결과를 확인하고 실패하면 대기열에 넣어 재시도한다`() {
        // 엔진 null·speak ERROR 를 조용히 버리지 않는다
        assertTrue(bt.contains("private fun speakChecked(text: String, queueMode: Int, utteranceId: String, notice: Boolean = false): Boolean"))
        assertTrue(bt.contains("val r = tts?.speak(u.text, queue, null, u.utteranceId) ?: TextToSpeech.ERROR"))
        assertTrue(bt.contains("TTS speak ERROR(\$result) id=\$utteranceId streak=\$ttsErrorStreak"))
        assertTrue(bt.contains("TTS engine null — re-init for \$utteranceId"))
        // 모든 발화 경로(speakDrivingAnnouncement·speakAlert·speakCameraAlert·notice·walk·transit)가 speakChecked 를 쓴다
        for (id in listOf("nav_step", "overspeed_alert", "arrival_voice", "walk_step", "route_summary", "transit_stop", "transit_arrival")) {
            assertTrue("speakChecked $id", bt.contains("\"$id\")"))
        }
        assertTrue(bt.contains("if (!speakChecked(text, queue, CAMERA_ALERT_ID)) cameraAlertSpeaking = false"))
        // speakDrivingAnnouncement 뒤에도 tts?.speak 직접 호출이 남아있지 않다
        val stepFn = bt.substringAfter("fun speakDrivingAnnouncement(text: String) {").substringBefore("/**\n     * Speaks an alert")
        assertTrue(stepFn.contains("speakChecked(text, queue, \"nav_step\")"))
        assertFalse(stepFn.contains("tts?.speak("))
        // TTS 진단 한 줄이 피드백 JSON ttsStatus + 로컬 스냅샷에 실린다
        assertTrue(bt.contains("fun ttsDiagnosticsLine(): String"))
        val feedback = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText()
        assertTrue(feedback.contains("val ttsStatus: String = \"\""))
        assertTrue(feedback.contains("o.put(\"ttsStatus\", meta.ttsStatus.take(600))"))
        val snap = repoFile("phone/src/main/java/com/rokid/hud/phone/LocalStateSnapshotPolicy.kt").readText()
        assertTrue(snap.contains("ttsStatus: String = \"\""))
        assertTrue(snap.contains("if (ttsStatus.isNotBlank()) o.put(\"ttsStatus\", ttsStatus.take(600))"))
        assertTrue(svc.contains("ttsStatus = BluetoothAudioRouter.lastDiagnosticsLine.ifBlank { BluetoothAudioRouter.lastHealthLine }"))
    }

    @Test
    fun `V099_10 세 경로 모두 음성 문장이 비어있지 않다`() {
        // 실주행 — 일반 회전·유턴·고속 출구·지하차도 사전/시점 문장
        val cases = listOf(
            Triple("좌회전 — 계산사거리", "left", "계양"),
            Triple("우회전 — 가정역", "right", "계양"),
            Triple("유턴 — 루원교차로", "uturn", "계양"),
            Triple("직진 — 봉오대로", "straight", "계양"),
            Triple("부평IC 출구 우회전", "ramp", "계양"),
            Triple("지하차도 진입 — 계산지하차도", "straight", "계양")
        )
        for ((instr, man, dir) in cases) {
            val adv = StepVoiceRules.advanceText(instr, man, 300.0, RoadClass.GENERAL, direction = dir, speedKmh = 40.0)
            val at = StepVoiceRules.atTurnText(instr, man, direction = dir)
            assertTrue("사전 비어있음: $instr => '$adv'", adv.isNotBlank())
            assertTrue("시점 비어있음: $instr => '$at'", at.isNotBlank())
        }
        // StepVoiceTracker 실제 announce — 초기화(스텝0) 사전·시점 모두 문장이 나온다
        val tracker = StepVoiceTracker()
        val a = tracker.announce(0, "좌회전 — 계산사거리", "left", 280.0, RoadClass.GENERAL, landmark = "계산국민체육센터", atTurnAllowed = true, speedKmh = 40.0)
        assertNotNull(a)
        assertTrue(a!!.isNotBlank())
        val b = tracker.announce(0, "좌회전 — 계산사거리", "left", 40.0, RoadClass.GENERAL, landmark = "계산국민체육센터", atTurnAllowed = true, speedKmh = 40.0)
        assertNotNull(b)
        assertTrue(b!!.isNotBlank())
        // 기본 모의주행 — 차량·대중교통·도보 모든 구간 voice 가 비어있지 않다
        for (mode in listOf(TravelMode.DRIVING, TravelMode.TRANSIT, TravelMode.WALKING)) {
            val player = NavigationDemoPlayer(mode)
            val voices = player.segments.mapNotNull { it.voice }
            assertTrue("$mode 모의주행 음성 없음", voices.isNotEmpty())
            assertTrue("$mode 빈 음성", voices.all { it.isNotBlank() })
        }
        // fromRoute 모의주행 — 같은 규칙
        val p0 = com.rokid.hud.shared.protocol.Waypoint(37.4563, 126.7052)
        val p1 = com.rokid.hud.shared.protocol.Waypoint(37.4570, 126.7060)
        val p2 = com.rokid.hud.shared.protocol.Waypoint(37.4580, 126.7075)
        val steps = listOf(
            NavigationStep("직진", "straight", 300.0, 30.0, p0.latitude, p0.longitude),
            NavigationStep("좌회전 — 계산사거리", "left", 250.0, 25.0, p1.latitude, p1.longitude),
            NavigationStep("목적지 도착", "arrive", 0.0, 0.0, p2.latitude, p2.longitude)
        )
        val route = RouteResult(listOf(p0, p1, p2), steps, 550.0, 80.0, TravelMode.DRIVING.key)
        val fromRoute = NavigationDemoPlayer.fromRoute(route, TravelMode.DRIVING, 37.4563, 126.7052, "목적지")
        val voices = fromRoute.segments.mapNotNull { it.voice }
        assertTrue(voices.isNotEmpty())
        assertTrue("fromRoute 빈 음성", voices.all { it.isNotBlank() })
    }

    // ── #11 지하차도 옆길 — 3곳 그리기 + POV ────────────────────────────────

    @Test
    fun `V099_11 지하차도 옆길 세 곳 모두 곡선 화살표를 쓰고 아치 안 화살표는 없다`() {
        // 중앙 확장(KIND_UNDERPASS_SIDE)
        val midFn = view.substringAfter("K.KIND_UNDERPASS_SIDE, K.KIND_OVERPASS_BELOW -> {").substringBefore("} else {")
        // v1.00 (#4): 이중 반전 수정 — PovBox(mirror) 가 대칭하고 로컬 기하는 항상 side = 1 (하단 3분할·POV 와 동일)
        assertTrue(midFn.contains("underpassSideArrowPts(side = 1, lw = 220f, lh = 100f, topInset = 12f)"))
        assertFalse(midFn.contains("floatArrayOf(120f, 100f)"))
        // 하단 3분할 그래픽
        val sideFn = view.substringAfter("private fun drawTripleUnderpassSideGraphic(").substringBefore("private fun drawTripleJunctionCompare(")
        assertTrue(sideFn.contains("UnderpassSideArrowPolicy.sample(side, 32)"))
        assertFalse(sideFn.contains("drawSolidGreenArrow"))
        // 비교 도식 — 몸통 안 drawSolidCutoutArrow 제거, X 컷아웃만
        val cmpFn = view.substringAfter("private fun drawTripleUnderpassCompare(").substringBefore("private fun drawTripleOverpassCompare(")
        assertFalse(cmpFn.contains("drawSolidCutoutArrow("))
        assertTrue(cmpFn.contains("drawSolidCutoutX("))
        assertTrue(cmpFn.contains("UnderpassSideArrowPolicy.sample(sideSign, 32)"))
        // POV — 아치 안 진행 화살표 제거, 중앙 수직 출발 곡선 화살표
        val povFn = view.substringAfter("private fun drawPovUnderpassSide(").substringBefore("private fun drawPovOverpassBelow(")
        assertFalse(povFn.contains("b.p(68f, 80f), b.p(68f, 40f)"))
        assertTrue(povFn.contains("underpassSideArrowPts(side = 1, lw = 172f, lh = 89f, topInset = 3f, n = 36)"))
        assertTrue(povFn.contains("povFilledArrow(canvas, arrow, bright, b.sz(12f), b.sz(26f), b.sz(20f), halo = true)"))
    }

    @Test
    fun `V099_11 지하차도 옆길 분류가 enter 로 오판정되지 않는다`() {
        // 옆 차선(측방 8m)에서 구간 축과 평행 주행 → SIDE (ENTER 금지)
        val cand = com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.Candidate(
            name = "계양지하차도", nearLat = 37.5410, nearLng = 126.7300, distM = 15.0, bearingDeg = 0.0,
            p1Lat = 37.5400, p1Lng = 126.7300, p2Lat = 37.5420, p2Lng = 126.7300, oneway = false
        )
        // 서쪽 옆길(측방 ~10.6m)을 북쪽 진행 → 지하차도는 오른쪽 → SIDE
        val side = UnderpassApproachPolicy.classify(37.5410, 126.7300 - 0.00012, 0.0, cand)
        assertEquals(UnderpassState.SIDE, side)
        // 동쪽 옆길 → 지하차도는 왼쪽 → SIDE_LEFT
        val sideLeft = UnderpassApproachPolicy.classify(37.5410, 126.7300 + 0.00012, 0.0, cand)
        assertEquals(UnderpassState.SIDE_LEFT, sideLeft)
        // 중심선 위(측방 0m)·축 정렬이면 ENTER
        val enter = UnderpassApproachPolicy.classify(37.5410, 126.7300, 0.0, cand)
        assertEquals(UnderpassState.ENTER, enter)
    }

    // ── #9 고속도로 출구 — 출구명+거리 먼저 → 방면 뒤 ────────────────────────

    @Test
    fun `V099_9 고속도로 출구는 출구명 먼저 방면 나중 어순으로 읽는다`() {
        val adv = StepVoiceRules.advanceText(
            "부평IC 출구 우회전", "ramp", 1200.0, RoadClass.HIGHWAY, fork = true,
            direction = "계양", speedKmh = 90.0
        )
        assertTrue("어순: $adv", adv.startsWith("약 1킬로미터 앞 부평IC 출구입니다. 계양 방면으로 나가세요."))
        val adv300 = StepVoiceRules.advanceText(
            "부평IC 출구 우회전", "ramp", 300.0, RoadClass.HIGHWAY, fork = true, direction = "계양", speedKmh = 40.0
        )
        assertTrue("어순: $adv300", adv300.startsWith("약 300미터 앞 부평IC 출구입니다. 계양 방면으로 나가세요."))
        val at = StepVoiceRules.atTurnText("부평IC 출구 우회전", "ramp", direction = "계양")
        assertEquals("부평IC 출구로 나가세요. 계양 방면입니다.", at)
        // VoicePhraseDedupPolicy — 방면 중복 없음
        assertFalse(at.contains("방면으로 방면"))
        // 출구명과 방면이 같으면 반복하지 않는다
        assertEquals("부평IC 출구로 나가세요.", StepVoiceRules.atTurnText("부평IC 출구 우회전", "ramp", direction = "부평IC"))
        // 일반 교차로는 기존 어순 유지
        val normal = StepVoiceRules.advanceText("좌회전 — 계산사거리", "left", 300.0, RoadClass.GENERAL, direction = "계양", speedKmh = 40.0)
        assertTrue("일반 문형 유지: $normal", normal.contains("계양 방면으로 좌회전입니다."))
        // directionName — 고속도로 출구에서 계양경찰서(시설)보다 공식 계양 방면
        assertEquals("계양", StepVoiceRules.directionName("부평IC 출구 — 계양 방면", "ramp", "계양경찰서"))
        // 3경로 공통 SSOT: 실주행 StepVoiceRules·안경 HudView·문형 SignBoard 모두 chooseDirectionName 에 isHighwayExit 를 넘긴다
        assertTrue(bt.contains("speakDrivingAnnouncement") || bt.contains("fun speakDrivingAnnouncement"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/StepVoiceTracker.kt").readText().contains("isHighwayExit = isHighwayExitTurn(instruction, maneuver)"))
        assertTrue(view.contains("isHighwayExit = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.isHighwayExitContext("))
        assertTrue(repoFile("shared/src/main/java/com/rokid/hud/shared/guide/SignBoardPolicy.kt").readText().contains("isHighwayExit = TurnDirectionLabelPolicy.isHighwayExitContext(instruction, maneuver, null, null)"))
        // 안경 우측 표지판 상자 — 출구명 먼저, 공식 지역 방면(`계양`)을 둘째 줄에 병기(계양경찰서 미사용)
        val spec = com.rokid.hud.shared.guide.TripleRoadSignPolicy.build(
            maneuver = "ramp", distanceText = "480m", dirLabel = "계양 방향", roadName = "경인고속도로",
            fallbackText = "부평IC 출구", icLabel = "부평IC", areaLabel = "계양 방향"
        )
        assertTrue("출구명+지역 방면: ${spec.nameLines}", spec.nameLines.contains("부평IC") && spec.nameLines.contains("계양"))
        assertTrue(spec.nameLines.none { it.contains("계양경찰서") })
        // 고속도로 출구 문맥이 아니면 areaLabel 을 넘기지 않는다
        assertTrue(view.contains("areaLabel = if (hwyExitCtx) dirLabel else \"\""))
    }

    // ── #4 traffic_calming 3경로 ─────────────────────────────────────────────

    @Test
    fun `V099_4 과속방지턱을 파싱하고 실주행과 모의주행이 같은 빌더를 쓴다`() {
        assertEquals(RoadSignKind.TRAFFIC_CALMING, RoadSignAlertPolicy.classify(mapOf("traffic_calming" to "table")))
        assertEquals(RoadSignKind.TRAFFIC_CALMING, RoadSignAlertPolicy.classify(mapOf("traffic_calming" to "yes")))
        assertEquals(null, RoadSignAlertPolicy.classify(mapOf("traffic_calming" to "no")))
        assertEquals("과속방지턱", RoadSignKind.TRAFFIC_CALMING.labelKo)
        assertEquals("전방 과속방지턱입니다. 서행하세요.", RoadSignKind.TRAFFIC_CALMING.speech)
        // Overpass 쿼리에 traffic_calming 추가
        assertTrue(roadSignClient.contains("[\\\"traffic_calming\\\"]"))
        // RoadSignClient.parse 가 traffic_calming 요소를 TRAFFIC_CALMING 으로 읽는다
        val body = """{"elements":[{"type":"node","id":77,"lat":37.5229,"lon":126.6785,"tags":{"traffic_calming":"table"}}]}"""
        val parsed = RoadSignClient.parse(body, 37.5228, 126.6784)
        assertEquals(1, parsed.size)
        assertEquals(RoadSignKind.TRAFFIC_CALMING, parsed[0].kind)
        // 3경로 공통: 실주행(updateRoadSignState)과 모의주행(demoStateMessage)이 같은 buildRoadSignFeatures·roadSignDisplay 를 쓴다
        assertTrue(svc.contains("private fun buildRoadSignFeatures("))
        assertTrue(svc.contains("private fun roadSignDisplay("))
        assertTrue("실주행 빌더 호출", svc.contains("val features = buildRoadSignFeatures(lat, lng, highwayZoneSuppressed, nextManeuver, refresh = true)"))
        assertTrue("모의주행 빌더 호출", svc.contains("val demoFeatures = buildRoadSignFeatures("))
        assertTrue(svc.contains("val disp = roadSignDisplay(demoFeatures, pos.latitude, pos.longitude, demoHeading)"))
        assertTrue(svc.contains("roadSignKind = demoRoadSignKind,"))
        assertTrue("기존 실주행 표지 상태도 roadSignDisplay 사용", svc.contains("val display = roadSignDisplay(features, lat, lng, heading)"))
    }

    // ── #7 회전제한 공식 보조 경고 ───────────────────────────────────────────

    @Test
    fun `V099_7 회전제한은 다음 회전 방향과 일치할 때만 표지 경고로 합류한다`() {
        assertTrue(svc.contains("TurnInfoIndex.warningsNear(lat, lng, nextManeuver,"))
        assertTrue(svc.contains("kind = RoadSignKind.TURN_RESTRICTED"))
        assertTrue(svc.contains("speech = w.speech"))
        assertTrue(svc.contains("roadSignText = display.second"))
        // RoadSignAlertPolicy — TURN_RESTRICTED 종류와 표지별 speech 우선 사용
        assertEquals("회전 제한", RoadSignKind.TURN_RESTRICTED.labelKo)
        val policy = repoFile("phone/src/main/java/com/rokid/hud/phone/RoadSignAlertPolicy.kt").readText()
        assertTrue(policy.contains("b.speech.ifBlank { b.kind.speech }"))
        // Tracker 가 표지별 전용 문장을 읽는다
        val tracker = RoadSignAlertPolicy.Tracker()
        val feat = RoadSignFeature("turninfo:1730288000:101", RoadSignKind.TURN_RESTRICTED, 37.522273, 126.677071, "좌회전 금지", "전방 교차로 좌회전 금지입니다.")
        val alert = tracker.onLocation(37.5220, 126.6770, 0f, listOf(feat), 1_000L, speedMps = 10f)
        assertNotNull(alert)
        assertEquals("전방 교차로 좌회전 금지입니다.", alert!!.speech)
        // 미수록 교차로는 아무 변화 없음
        val t2 = RoadSignAlertPolicy.Tracker()
        assertEquals(null, t2.onLocation(37.50, 126.75, 0f, emptyList(), 1_000L, speedMps = 10f))
        // 레지스트리 등록
        assertNotNull(com.rokid.hud.shared.guide.PublicMapDataRegistry.byKey(com.rokid.hud.shared.guide.PublicMapDataRegistry.SRC_NODELINK_TURNINFO))
    }

    // ── #6 번들 영업소 · #5 하이브리드 인덱스 ────────────────────────────────

    @Test
    fun `V099_6_5 번들 인덱스 로더와 3경로 배선이 있다`() {
        // #6 공식 영업소 인덱스가 실주행·모의주행 톨게이트 목록에 합류
        assertTrue(svc.contains("HighwayTollgateIndex.nearby(lat, lng, com.rokid.hud.shared.guide.HighwayTollgateIndex.NEARBY_RADIUS_M)"))
        assertTrue(svc.contains("HighwayTollgateIndex.nearby(pos.latitude, pos.longitude, 500.0)"))
        assertTrue(svc.contains("ensureBundledIndexes()"))
        assertTrue(svc.contains("HighwayIcJcIndex.install(it)"))
        assertTrue(svc.contains("HighwayTollgateIndex.install(it)"))
        assertTrue(svc.contains("TurnInfoIndex.install(it)"))
        // 중앙 확장 톨게이트(3경로 공통 — HudView 가 state.tollName/tollDistM 으로 판정)
        assertTrue(view.contains("tollgateName = if (state.tollName.isNotBlank() && state.tollDistM in 1..500) state.tollName else \"\""))
        assertTrue(view.contains("K.KIND_TOLLGATE -> {"))
        // #5 assets 폴백 로더 + filesDir 우선(사용자 덮어쓰기 보존)
        assertTrue(hybridPolicy.contains("fun load(filesDir: File, assetText: (() -> String?)? = null): FileHybridRoadIndex?"))
        assertTrue(hybridPolicy.contains("if (f.exists()) {"))
        assertTrue(hybridPolicy.contains("fromText(txt, \"assets\")"))
        assertTrue(svc.contains("FileHybridRoadIndex.load(filesDir) { assetTextOrNull(HybridMapPolicy.INDEX_FILE_NAME) }"))
        assertTrue(svc.contains("idx.limitNearAdaptive(lat, lng)"))
        assertTrue(svc.contains("idx?.edgesNearAdaptive(lat, lng)"))
    }

    @Test
    fun `V099_5 병합 하이브리드 인덱스 113439행이 40MiB와 20만줄 안이고 주요 IC가 적응 반경으로 매칭된다`() {
        val text = asset(HybridMapPolicy.INDEX_FILE_NAME)
        assertTrue("40MiB 한도", text.toByteArray(Charsets.UTF_8).size < 40 * 1024 * 1024)
        assertTrue("20만줄 한도", text.count { it == '\n' } < 200_000)
        val idx = FileHybridRoadIndex.fromText(text, "assets")
        assertNotNull(idx)
        assertEquals(113_439, idx!!.edgeCount())
        assertEquals("assets", idx.source)
        // 부평IC 40 km/h · 서인천IC 40 km/h + 높이 4.7m · 계양IC 40 + 4.2m · 판교JCT 100 · 가정동 40(일반국도 103)
        assertEquals(40, idx.limitNearAdaptive(37.524311, 126.722754))
        assertEquals(40, idx.limitNearAdaptive(37.520968, 126.680302))
        assertEquals(4.7, idx.heightLimitNearAdaptive(37.520968, 126.680302), 0.05)
        assertEquals(40, idx.limitNearAdaptive(37.544596, 126.747792))
        assertEquals(4.2, idx.heightLimitNearAdaptive(37.544596, 126.747792), 0.05)
        assertEquals(100, idx.limitNearAdaptive(37.405190, 127.093009))
        assertEquals(40, idx.limitNearAdaptive(37.5234, 126.6779))
        // 기존 25m 고정 반경으로는 계양IC·판교JCT 가 미매칭 — 적응 반경이 이를 해결한다
        assertTrue(idx.edgesNear(37.544596, 126.747792, HybridMapPolicy.MATCH_RADIUS_M).isEmpty())
        assertFalse(idx.edgesNearAdaptive(37.544596, 126.747792).isEmpty())
        // 등급별 적응 반경 — 고속 150m · 일반 60m
        assertEquals(150.0, HybridMapPolicy.adaptiveMatchRadiusM(101), 0.001)
        assertEquals(150.0, HybridMapPolicy.adaptiveMatchRadiusM(102), 0.001)
        assertEquals(60.0, HybridMapPolicy.adaptiveMatchRadiusM(103), 0.001)
        assertTrue(PublicMapDataRegistryByKey())
        // filesDir 우선(사용자 덮어쓰기 보존): 작은 사용자 파일이 있으면 assets 대신 그것을 읽는다
        val tmp = File(System.getProperty("java.io.tmpdir"), "v099_hybrid_" + System.nanoTime()).apply { mkdirs() }
        File(tmp, HybridMapPolicy.INDEX_FILE_NAME).writeText("9990000001,37.524311,126.722754,40,101,0,0,0\n")
        val fromDir = FileHybridRoadIndex.load(tmp) { text }
        assertNotNull(fromDir)
        assertEquals("filesDir", fromDir!!.source)
        assertEquals(1, fromDir.edgeCount())
        // 파일이 없으면 assets 폴백
        val emptyDir = File(tmp, "empty").apply { mkdirs() }
        val fromAssets = FileHybridRoadIndex.load(emptyDir) { text }
        assertNotNull(fromAssets)
        assertEquals("assets", fromAssets!!.source)
        assertEquals(113_439, fromAssets.edgeCount())
        tmp.deleteRecursively()
    }

    private fun PublicMapDataRegistryByKey(): Boolean =
        com.rokid.hud.shared.guide.PublicMapDataRegistry.byKey(com.rokid.hud.shared.guide.PublicMapDataRegistry.SRC_NODELINK_HYBRID)?.bundled == true

    // ── #2 통행료 출처 구분 ──────────────────────────────────────────────────

    @Test
    fun `V099_2 통행료는 경로 요금과 예상(출처 미확인)을 폰 카드와 안경 HUD 에서 구분한다`() {
        val step = NavigationStep("고속도로", "straight", 10_000.0, 300.0, 37.4, 126.7, roadClass = RoadClass.HIGHWAY.key)
        val rec = RouteResult(
            waypoints = listOf(com.rokid.hud.shared.protocol.Waypoint(37.4, 126.7), com.rokid.hud.shared.protocol.Waypoint(37.5, 126.8)),
            steps = listOf(step), totalDistance = 10_000.0, totalDuration = 600.0, mode = "driving", fareWon = 4700
        )
        val tmap = V53RouteOptionsPolicy.routeTollSummary(rec, "tmap", VehicleClass.GENERAL_1)
        val est = V53RouteOptionsPolicy.routeTollSummary(rec, "kakao", VehicleClass.GENERAL_1)
        assertEquals("통행료 4,700원 (경로 요금)", tmap.text)
        assertTrue("추정은 출처 미확인까지 표시: ${est.text}", est.text.contains("(예상 · 출처 미확인)"))
        // 안경 HUD 도 같은 구분 — 경로 요금 vs 예상 요금·출처 미확인 (HudRenderPolicy.tripleTollLine)
        val hud = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        val tollFn = hud.substringAfter("fun tripleTollLine(").substringBefore("fun highwaySignboardLines(")
        assertTrue(tollFn.contains("\"tmap\" -> parts.add(\"경로 요금\")"))
        assertTrue(tollFn.contains("\"estimate\" -> if (tollFareWon > 0) parts.add(\"예상 요금·출처 미확인\")"))
        // 안경 nbOl 표시 수·ON/OFF 설정 API
        val nb = repoFile("phone/src/main/java/com/rokid/hud/phone/NearbyBuildingClient.kt").readText()
        assertTrue(nb.contains("fun loadHudSettings(context: android.content.Context)"))
        assertTrue(nb.contains("fun setHudSettings(context: android.content.Context, enabled: Boolean, maxCount: Int)"))
        assertTrue(nb.contains("if (!hudEnabled) return \"\""))
        assertTrue(nb.contains("NearbyBuildingPolicy.clampHudMax(hudMax)"))
        val svcOnCreate = svc
        assertTrue(svcOnCreate.contains("NearbyBuildingClient.loadHudSettings(applicationContext)"))
    }
}
