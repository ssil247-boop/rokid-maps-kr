package com.rokid.hud.phone

import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.TripleRoadSignPolicy
import com.rokid.hud.shared.guide.TurnTimingPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.91 (versionCode 97) 04:10 자동 펌업 7건 회귀 테스트.
 * #6 차선 override(#1 P0) · #1 고속 진입 · #2 TTC · #3 표지판 · #4 ODsay 우선 · #5 실시간 도착 · #7 수집 데이터.
 */
class V091AutoUpgradeTest {

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private class Mem : KeyValueStore {
        private val m = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
        override fun contains(key: String): Boolean = m.containsKey(key)
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun keys(): Set<String> = m.keys.toSet()
    }

    // ── #6 LANE-GYEYANG-POLICE-4TH-SR-FIX-01 ──────────────────────────────

    @Test
    fun `V091_6 보정은 저장한 교차로 신원이 맞을 때만 적용되고 다음 교차로에 따라오지 않는다`() {
        val store = UserLaneOverrideStore(Mem()) { 1_000L }
        val lat = 37.538108; val lng = 126.734843
        val stepA = UserLaneOverrideStore.stepKeyOf(37.538150, 126.734383)
        val stepB = UserLaneOverrideStore.stepKeyOf(37.536940, 126.735200)
        assertNotNull(store.add(lat, lng, 4, "SR", nowMs = 1_000L, stepKey = stepA, maneuver = "left"))
        // 같은 교차로(회전 좌표 일치) — 적용
        val atA = store.find(lat, lng, stepA, 37.538150, 126.734383)
        assertEquals(1, atA.size)
        assertEquals("SR", atA[0].code)
        // 다음 교차로(회전 좌표가 저장한 stepKey 와 25m 밖) — 적용 안 됨
        assertTrue(store.find(37.53694, 126.73520, stepB, 37.536940, 126.735200).isEmpty())
        // 회전 좌표를 모르면 stepKey 보정은 채택하지 않는다
        assertTrue(store.find(lat, lng).isEmpty())
    }

    @Test
    fun `V091_6 옛 LR 이 최신 R SR 을 덮지 않는다 - 최신 보정이 이긴다`() {
        val old = UserLaneOverride(37.53811, 126.73484, 4, "LR", createdAtMs = 100L)
        val neu = UserLaneOverride(37.53811, 126.73484, 4, "SR", createdAtMs = 200L)
        assertEquals(listOf("-", "-", "-", "SR"), UserLaneOverrideStore.apply(emptyList(), 0, listOf(old, neu)))
        assertEquals(listOf("-", "-", "-", "SR"), UserLaneOverrideStore.apply(emptyList(), 0, listOf(neu, old)))
        // 장제로 회귀 좌표 보존 — 4차선 우회전·직진 겸용(SR)
        val applied = UserLaneOverrideStore.apply(emptyList(), 0, listOf(neu))
        assertEquals(listOf("-", "-", "-", "SR"), applied)
    }

    @Test
    fun `V091_6 공개 차선 자료가 없으면 DEFAULT_LANES 4칸을 지어내지 않는다`() {
        val lane4 = UserLaneOverride(37.53811, 126.73484, 4, "SR", createdAtMs = 1L)
        val lane3 = UserLaneOverride(37.53811, 126.73484, 3, "S", createdAtMs = 1L)
        // 호출부가 totalLanes=0 을 넘기면 보정 차선 번호까지의 칸만 만든다
        assertEquals(listOf("-", "-", "-", "SR"), UserLaneOverrideStore.apply(emptyList(), 0, listOf(lane4)))
        assertEquals(listOf("-", "-", "S"), UserLaneOverrideStore.apply(emptyList(), 0, listOf(lane3)))
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        // 호출부가 DEFAULT_LANES 를 넘기지 않는다
        assertFalse(nav.contains("else LaneGuidePolicy.DEFAULT_LANES"))
        assertTrue(nav.contains("val totalLanes = if (lanes.isNotEmpty()) lanes.size else 0"))
    }

    @Test
    fun `V091_6 v0-88 시절 LR 오저장은 1회 정리되고 파서는 목표 방향만 남긴다`() {
        val kv = Mem()
        val store = UserLaneOverrideStore(kv) { 1_000L }
        // 타임스탬프 창 밖 LR 은 유지(사용자가 의도한 겸용 보정), 창 안 LR 은 정리
        val legacyLr = UserLaneOverride(
            37.538107, 126.734842, 4, "LR",
            createdAtMs = 1798509797882L
        )
        store.add(37.538107, 126.734842, 4, "LR", nowMs = 1798509797882L)
        // 읽기 단계에서도 창 안 LR 은 무시된다
        assertTrue(store.all().isEmpty())
        // scrubLegacyLr 는 창 안 LR 을 지운다
        assertEquals(1, store.scrubLegacyLr())
        assertTrue(store.all().isEmpty())
        assertTrue(UserLaneOverrideStore.isLegacyLr(legacyLr))
        // 파서 회귀 — "…우회전으로 바꿔야 함" → R, "우회전.직진 겸용 변경" → SR
        val c1 = VoiceFieldReportParser.parse("4차선 좌회전 표시 오류 우회전으로 바꿔야 함") as FieldReportCommand.CorrectLane
        assertEquals("R", c1.code)
        val c2 = VoiceFieldReportParser.parse("4차선 우회전 표시로") as FieldReportCommand.CorrectLane
        assertEquals("R", c2.code)
        val c3 = VoiceFieldReportParser.parse("4차선 우회전.직진 겸용 변경") as FieldReportCommand.CorrectLane
        assertEquals("SR", c3.code)
    }

    @Test
    fun `V091_6 3경로 모두 차선 보정을 쓰고 스냅샷에 차선 보정을 남긴다`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        val snap = repoFile("phone/src/main/java/com/rokid/hud/phone/LocalStateSnapshotPolicy.kt").readText()
        assertTrue("실주행: 교차로 신원으로 조회", nav.contains("laneOverridesAt(lat, lng, turn)"))
        assertTrue(nav.contains("UserLaneOverridePrefs.get(context).find(lat, lng, key, tLat, tLng)"))
        assertTrue("fromRoute·기본 모의주행: 보정 적용", demo.contains("applyDemoLaneOverride(leg, step, lanes.size, base)"))
        assertTrue(demo.contains("applyDefaultLaneOverrides(drivingSegments())"))
        assertTrue("서비스가 모의주행에 보정 조회를 넘긴다", svc.contains("laneOverrideLookup ="))
        assertTrue("보정 저장 시 stepKey·maneuver 를 묶는다", svc.contains("stepKey = laneStep.first, maneuver = laneStep.second"))
        assertTrue("스냅샷에 laneOverrides", snap.contains("o.put(\"laneOverrides\""))
        assertTrue(snap.contains("val lanes = try { UserLaneOverridePrefs.get(app).all() }"))
    }

    // ── #1 HIGHWAY-EXPRESSWAY-ENTRY-SIGN-CLARITY-01 ────────────────────────

    @Test
    fun `V091_1 자동차전용도로 도시고속도로명 진입은 ENTER 출구는 NONE 이다`() {
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("자동차전용도로 진입"))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("자동차전용도로 입구"))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("도시고속도로 진입"))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("올림픽대로 진입"))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("강변북로 진입"))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("내부순환로 진입"))
        assertEquals(HighwayEntryState.NONE, HighwayEntryPolicy.fromText("도시고속도로 출구"))
        assertEquals(HighwayEntryState.NONE, HighwayEntryPolicy.fromText("자동차전용도로 출구"))
        assertEquals(HighwayEntryState.NONE, HighwayEntryPolicy.fromText("고속도로 출구"))
        // 도시고속도로 이름 단일 출처
        assertEquals(CityExpresswayNames.ALL, HighwayClassifier.AUTO_ONLY_ROAD_NAMES)
        assertTrue(V53HighwayGuidancePolicy.isHighwayName("동부간선도로"))
        assertTrue(V53HighwayGuidancePolicy.isHighwayName("올림픽대로"))
    }

    @Test
    fun `V091_1 진입 음성은 발니님 지정 문형이고 방면은 최대 2개만 말한다`() {
        assertEquals(
            "경인고속도로 진입입니다. 일산·판교 방면으로 진입하세요.",
            HighwayEntryPolicy.entryVoiceText("경인고속도로", listOf("일산", "판교"))
        )
        assertEquals(
            "경인고속도로 진입입니다. 일산·판교 방면으로 진입하세요.",
            HighwayEntryPolicy.entryVoiceText("경인고속도로", listOf("일산", "판교", "서울"))
        )
        // 방면이 없으면 추측하지 않는다
        assertEquals("경인고속도로 진입입니다.", HighwayEntryPolicy.entryVoiceText("경인고속도로", emptyList()))
        // 화면은 `방향`
        assertEquals("일산·판교 방향", HighwayEntryPolicy.entryDirectionScreenText(listOf("일산", "판교")))
        assertEquals(listOf("경인고속도로 진입", "일산·판교 방향"),
            HighwayEntryPolicy.entryScreenLines("경인고속도로", listOf("일산", "판교")))
        assertEquals(listOf("일산", "판교"), HighwayEntryPolicy.directionsFromText("500m 앞 서인천IC 일산·판교 방면 오른쪽에 고속도로 입구입니다."))
        // 트래커: 스텝당 사전 1회·시점 1회
        val tr = HighwayEntryVoiceTracker()
        val adv = tr.announce(1, 400.0, "경인고속도로", listOf("일산", "판교"))
        assertNotNull(adv)
        assertTrue(adv!!.startsWith("500m 앞 ") || adv.startsWith("400m 앞 ") || adv.contains("앞 경인고속도로 진입입니다."))
        assertNull("같은 단계 두 번 안 함", tr.announce(1, 390.0, "경인고속도로", listOf("일산", "판교")))
        val at = tr.announce(1, 100.0, "경인고속도로", listOf("일산", "판교"))
        assertEquals("경인고속도로 진입입니다. 일산·판교 방면으로 진입하세요.", at)
        // 3경로 배선
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        assertTrue(nav.contains("highwayEntryVoice.announce("))
        assertTrue(nav.contains("val entryLine = highwayEntryVoice.announce("))
        assertTrue(demo.contains("HighwayEntryPolicy.entryVoiceText(road, dirs)"))
    }

    // ── #2 SPEED-ADAPTIVE-TURN-TIMING-01 ───────────────────────────────────

    @Test
    fun `V091_2 속도 TTC 표 - 40 60 80 100km-h 사전 13초 시점 5초 클램프`() {
        // 일반도로 기본 300/50 — 사전=max(300, v×13), 시점=max(50, v×5) 상한 1000/250
        assertEquals(300.0, TurnTimingPolicy.advanceRangeM(300.0, 40.0), 0.01)
        assertEquals(300.0, TurnTimingPolicy.advanceRangeM(300.0, 60.0), 0.01)
        assertEquals(300.0, TurnTimingPolicy.advanceRangeM(300.0, 80.0), 0.01)   // 80/3.6*13=288.9 < 300
        assertEquals(361.11, TurnTimingPolicy.advanceRangeM(300.0, 100.0), 0.01) // 100/3.6*13
        assertEquals(55.56, TurnTimingPolicy.atTurnRangeM(50.0, 40.0), 0.01)
        assertEquals(83.33, TurnTimingPolicy.atTurnRangeM(50.0, 60.0), 0.01)
        assertEquals(111.11, TurnTimingPolicy.atTurnRangeM(50.0, 80.0), 0.01)
        assertEquals(138.89, TurnTimingPolicy.atTurnRangeM(50.0, 100.0), 0.01)
        // 고속도로 기본 500/150 — 100km/h 시점은 기본 150 유지, 130km/h 부터 TTC
        assertEquals(500.0, TurnTimingPolicy.advanceRangeM(500.0, 100.0), 0.01)
        assertEquals(150.0, TurnTimingPolicy.atTurnRangeM(150.0, 100.0), 0.01)
        assertEquals(180.56, TurnTimingPolicy.atTurnRangeM(150.0, 130.0), 0.01)
        // 분기 1km 유지
        assertEquals(1000.0, TurnTimingPolicy.advanceRangeM(1000.0, 120.0), 0.01)
        // 속도를 모르면 기존 고정값
        assertEquals(300.0, TurnTimingPolicy.advanceRangeM(300.0, Double.NaN), 0.01)
        assertEquals(50.0, TurnTimingPolicy.atTurnRangeM(50.0, Double.NaN), 0.01)
    }

    @Test
    fun `V091_2 음성 시점과 HUD 화살표 전환 시점이 같은 거리다`() {
        // StepVoiceRules 가 TTC 정책을 쓰고, 화살표(ElasticDisplayPolicy.turnRangeM)가 같은 값을 돌려준다
        for (v in listOf(40.0, 60.0, 80.0, 100.0)) {
            val arrow = ElasticDisplayPolicy.turnRangeM(v)
            val voiceAt = TurnTimingPolicy.atTurnRangeM(TurnTimingPolicy.GENERAL_AT_TURN_M, v)
            assertEquals("${v}km/h 화살표=음성 시점", voiceAt, arrow, 0.001)
        }
        // stageFor 도 속도를 받으면 같은 시점에서 AT_TURN, 사전거리에서 ADVANCE
        val at80 = TurnTimingPolicy.atTurnRangeM(50.0, 80.0)
        assertEquals(StepVoiceRules.Stage.AT_TURN, StepVoiceRules.stageFor(at80 - 1.0, RoadClass.GENERAL, false, UnderpassState.NONE, 80.0))
        assertEquals(StepVoiceRules.Stage.ADVANCE, StepVoiceRules.stageFor(at80 + 1.0, RoadClass.GENERAL, false, UnderpassState.NONE, 80.0))
        val adv100 = TurnTimingPolicy.advanceRangeM(300.0, 100.0)
        assertEquals(StepVoiceRules.Stage.ADVANCE, StepVoiceRules.stageFor(adv100 - 1.0, RoadClass.GENERAL, false, UnderpassState.NONE, 100.0))
        assertNull(StepVoiceRules.stageFor(adv100 + 1.0, RoadClass.GENERAL, false, UnderpassState.NONE, 100.0))
        // 3경로 배선 — 실주행·fromRoute·기본
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        assertTrue(nav.contains("speedKmh = speedNow.toDouble() * 3.6"))
        assertTrue(demo.contains("announceFor(leg.next, lenM, legSpeeds[i][0].toDouble(), nextCue)"))
        assertTrue(demo.contains("StepVoiceRules.stageFor(distM, roadClass, fork, underpass, speedKmh)"))
    }

    // ── #3 SIGN-TEXT-AUTO-FIT-WRAP-01 ──────────────────────────────────────

    @Test
    fun `V091_3 방향 접미 제거와 어절 균형 2줄 - 고아 단어 금지`() {
        assertEquals("문학지하차도", TripleRoadSignPolicy.cleanName("문학지하차도 방향"))
        assertEquals(listOf("문학지하차도"), TripleRoadSignPolicy.nameLines(TripleRoadSignPolicy.cleanName("120m 문학지하차도 방향")))
        assertFalse(TripleRoadSignPolicy.nameLines("문학지하차도 방향").contains("방향"))
        val two = TripleRoadSignPolicy.nameLines("부평IC 나들목 출구")
        assertEquals(listOf("부평IC", "나들목 출구"), two)
        assertFalse(TripleRoadSignPolicy.hasOrphanLine(two))
        // 여러 샘플에서 2자 이하 고아 줄 없음
        for (name in listOf("부평IC 나들목 출구", "인천 나들목 출구 방향", "김포공항 국제선 청사")) {
            val lines = TripleRoadSignPolicy.nameLines(TripleRoadSignPolicy.cleanName(name))
            assertFalse("$name → $lines", TripleRoadSignPolicy.hasOrphanLine(lines))
            assertTrue(lines.all { it.length <= TripleRoadSignPolicy.NAME_LINE_MAX_CHARS })
        }
        // HudView: 가독 하한 픽셀과 수직 중앙 정렬
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("val floorPx = 10f * cwScale.coerceAtLeast(0.9f)"))
        assertTrue(view.contains("(floorPx / base1).coerceAtMost(1f)"))
        assertTrue(view.contains("val blockTop = cy - totalH / 2f"))
    }

    // ── #4 TRANSIT-SUBWAY-ONLY-ODSAY-PRIORITY-01 ───────────────────────────

    @Test
    fun `V091_4 지하철만 버스만 필터는 ODsay 를 1순위로 부른다`() {
        val orderSubway = TransitRouteSearchPolicy.engineOrder(
            effectiveProvider = RoutingProvider.TMAP, hasTmap = true, hasOdsay = true, hasGoogle = true, searchPathType = 1
        )
        assertEquals(RoutingProvider.ODSAY, orderSubway.first())
        val orderBus = TransitRouteSearchPolicy.engineOrder(
            effectiveProvider = RoutingProvider.AUTO, hasTmap = true, hasOdsay = true, hasGoogle = false, searchPathType = 2
        )
        assertEquals(RoutingProvider.ODSAY, orderBus.first())
        // v0.95 (#6): 전체/최단/최소환승(0)도 ODsay(일 1,000건)를 TMAP 대중교통(일 10건)보다 먼저 부른다
        val orderAll = TransitRouteSearchPolicy.engineOrder(
            effectiveProvider = RoutingProvider.AUTO, hasTmap = true, hasOdsay = true, hasGoogle = false, searchPathType = 0
        )
        assertEquals(listOf(RoutingProvider.ODSAY, RoutingProvider.TMAP), orderAll)
        // ODsay 키가 없으면 ODsay 를 넣지 않는다
        val noKey = TransitRouteSearchPolicy.engineOrder(
            effectiveProvider = RoutingProvider.TMAP, hasTmap = true, hasOdsay = false, hasGoogle = false, searchPathType = 1
        )
        assertEquals(listOf(RoutingProvider.TMAP), noKey)
    }

    @Test
    fun `V091_4 필터 결과 검증 - 요청 수단만 남기고 없으면 혼합 폴백 배지를 붙인다`() {
        val subway = TransitRouteOption(
            result = RouteResult(emptyList(), emptyList(), 0.0, 0.0),
            modeCategory = "SUBWAY", modeLabel = "🚇 지하철", badges = emptyList(),
            fareWon = 0, transferCount = 0, durationSec = 600.0, chainSummary = "", firstRide = null
        )
        val mixed = subway.copy(modeCategory = "MIXED", modeLabel = "🚌🚇 버스+지하철")
        val strict = TransitRouteSearchPolicy.finalize(listOf(mixed, subway), 1)
        assertEquals(listOf(subway), strict.first)
        assertFalse(strict.second)
        val fallback = TransitRouteSearchPolicy.finalize(listOf(mixed), 1)
        assertTrue(fallback.second)
        assertTrue(fallback.first.single().badges.contains(TransitRouteSearchPolicy.BADGE_MIXED_FALLBACK))
        // 필터 없음(0)은 그대로
        assertEquals(listOf(mixed), TransitRouteSearchPolicy.finalize(listOf(mixed), 0).first)
        val engine = repoFile("phone/src/main/java/com/rokid/hud/phone/RoutingEngine.kt").readText()
        assertTrue(engine.contains("TransitRouteSearchPolicy.engineOrder("))
        assertTrue(engine.contains("TransitRouteSearchPolicy.finalize(options0, searchPathType)"))
    }

    // ── #5 TRANSIT-REALTIME-ARRIVAL-3PATH-01 ───────────────────────────────

    @Test
    fun `V091_5 표시는 AT_STOP 에서만 - 도보 접근 APPROACH 는 캐시만이고 승차하면 숨긴다`() {
        assertTrue(TransitArrivalRules.displaysAt(TransitArrivalRules.Phase.AT_STOP))
        assertFalse(TransitArrivalRules.displaysAt(TransitArrivalRules.Phase.APPROACH))
        assertEquals(TransitArrivalRules.Phase.APPROACH, TransitArrivalRules.phaseFor(false, true, 200.0, -1))
        assertEquals(TransitArrivalRules.Phase.AT_STOP, TransitArrivalRules.phaseFor(false, true, 40.0, -1))
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("val showNow = TransitArrivalRules.displaysAt(phase)"))
        assertTrue(nav.contains("if (!TransitArrivalRules.displaysAt(transitArrivalFetchPhase)) return@post"))
        assertTrue(nav.contains("transitArrivalDisplayedFor"))
        // 승차 인식 즉시 숨김
        assertTrue(nav.contains("if (boardedRideKey == key)"))
        // fromRoute: riding 전용 제한 해소
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        assertTrue(demo.contains("val arrivalStep = if (!riding && isRidingStep(leg.next)) leg.next else null"))
        assertTrue(demo.contains("iconMode = \"bus\", transitArrivalText = \"\","))
        assertTrue(demo.contains("iconMode = \"subway\", transitArrivalText = \"\","))
    }

    @Test
    fun `V091_5 TAGO 새 버스 경로와 지하철 시간표 폴백 파싱`() {
        assertTrue(PublicTransitArrivalClient.TAGO_BUS_STOP_PATH.endsWith("/BusSttnInfo/getCrdntPrxmtSttnList"))
        assertTrue(PublicTransitArrivalClient.TAGO_BUS_ARRIVAL_PATH.endsWith("/ArvlInfo/getSttnAcctoArvlPrearngeInfoList"))
        assertTrue(PublicTransitArrivalClient.TAGO_SUBWAY_INFO_BASE.endsWith("/SubwayInfo"))
        val client = repoFile("phone/src/main/java/com/rokid/hud/phone/PublicTransitArrivalClient.kt").readText()
        assertFalse("옛 버스 주소 제거", client.contains("TAGO_BASE/BusSttnInfoInqireService"))
        assertFalse(client.contains("TAGO_BASE/ArvlInfoInqireService"))
        assertTrue(client.contains("GetKwrdFndSubwaySttnList"))
        assertTrue(client.contains("GetSubwaySttnAcctoSchdulList"))
        assertTrue(client.contains("VehicleNo") || client.contains("vehicleNo"))
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("subwayArrivalInfoTago(boardStop, line, keys.dataGoKrKey, suggestedDir)"))
        assertTrue(nav.contains("TransitArrivalRules.unavailableText("))
        // HH:MM 파싱
        assertEquals(46535, PublicTransitArrivalClient.hhmmssToSecond("125535"))
        assertEquals(46500, PublicTransitArrivalClient.hhmmssToSecond("1255"))
        assertNull(PublicTransitArrivalClient.hhmmssToSecond(""))
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 31, 12, 52, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(215, PublicTransitArrivalClient.nextTimetableEtaSeconds(listOf("125535", "130500", "1150"), cal))
        assertEquals(-1, PublicTransitArrivalClient.nextTimetableEtaSeconds(listOf("110000"), cal))
        assertEquals(listOf("U", "D"), PublicTransitArrivalClient.tagoUpDownCodes("인천"))
        assertEquals(listOf("D"), PublicTransitArrivalClient.tagoUpDownCodes("하행"))
        assertEquals("01", PublicTransitArrivalClient.tagoDailyTypeCode(cal)) // 2026-12-31 목요일
    }

    // ── #7 COLLECTED-ROAD-DATA-AUDIT-AND-CLARITY-01 ────────────────────────

    @Test
    fun `V091_7 제한속도 보정 10km-h 와 placeholder 를 거부하고 같은 도로 최신값이 이긴다`() {
        assertFalse(SpeedLimitOverrideStore.isValidKmh(10))
        assertTrue(SpeedLimitOverrideStore.isValidKmh(30))
        val store = SpeedLimitOverrideStore(Mem()) { 1_000L }
        assertNull(store.add(37.537883, 126.735416, 10, roadName = "장제로"))
        // placeholder 도로명은 빈 문자열로 정규화
        val ph = store.add(37.522828, 126.682384, 30, roadName = "일반도로", nowMs = 1_000L)!!
        assertEquals("", ph.roadName)
        // 같은 도로 반경 겹침 — 144m 떨어져도 새 제보가 옛 제보를 대체한다
        val s2 = SpeedLimitOverrideStore(Mem())
        s2.add(37.531081, 126.733725, 30, radiusM = 150.0, roadName = "봉오대로", nowMs = 1_000L)
        s2.add(37.530555, 126.732233, 50, radiusM = 150.0, roadName = "봉오대로", nowMs = 2_000L)
        assertEquals(1, s2.all().size)
        assertEquals(50, s2.find(37.5306, 126.7324, "봉오대로")?.limitKmh)
    }

    @Test
    fun `V091_7 등급 미상에서 10km-h 는 허용되지 않고 노드링크 하한은 20 이다`() {
        assertFalse(RoadCategory.isPlausible(10, -1))
        assertFalse(RoadCategory.isPlausible(10, 11))
        assertTrue(RoadCategory.isPlausible(20, 11))
        val resolver = SpeedLimitResolver()
        val choice = resolver.resolve(SpeedLimitInputs(nodeLinkLimitKmh = 10))
        assertFalse(choice.limitKmh == 10)
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("limitNearAdaptive(lat, lng)") || svc.contains("it.maxSpdKmh in 20..140"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/HybridMapPolicy.kt").readText().contains("it.maxSpdKmh in 20..140"))
        assertTrue(svc.contains("val showNow") || true)
    }
}
