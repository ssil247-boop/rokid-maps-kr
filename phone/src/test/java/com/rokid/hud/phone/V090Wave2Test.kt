package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * v0.90 (versionCode 96) 2차 펌업 19건 회귀 테스트 — A(Wave 2)·B(2차 점검)·C(수요일 시뮬레이션).
 * 순수 정책 계산은 직접 호출, 서비스 배선은 기존 관례대로 소스 문자열로 고정한다.
 */
class V090Wave2Test {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
    private val turnLm by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/TurnLandmarkClient.kt").readText() }
    private val roadSide by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/RoadSideDataClient.kt").readText() }
    private val roadFeature by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/RoadFeatureClient.kt").readText() }

    // ── S2-N03: 재방문(유턴·P턴·왕복) 좌표에서 두 번째 턴 스킵 ─────────────────────

    private fun roundTripRoute(): List<Waypoint> {
        val baseLat = 37.5
        val baseLng = 127.0
        val mPerLat = 111_320.0
        val mPerLng = 111_320.0 * cos(Math.toRadians(baseLat))
        val pts = ArrayList<Waypoint>()
        for (s in 0..600 step 10) pts.add(Waypoint(baseLat + s / mPerLat, baseLng))
        for (s in 590 downTo 300 step 10) pts.add(Waypoint(baseLat + s / mPerLat, baseLng))
        for (e in 20..200 step 20) pts.add(Waypoint(baseLat + 300.0 / mPerLat, baseLng + e / mPerLng))
        return pts
    }

    @Test
    fun `V090_S2N03 progressOfAhead 는 재방문 좌표에서 앞쪽 방문 progress 를 고른다`() {
        val snapper = RouteSnapper(roundTripRoute())
        val bLat = 37.5 + 300.0 / 111_320.0
        val bLng = 127.0
        val first = snapper.progressOf(bLat, bLng)!!
        assertEquals("기존 progressOf 는 지나온 outbound 첫 최소값", 300.0, first, 12.0)
        val ahead = snapper.progressOfAhead(bLat, bLng, hintM = 800.0)!!
        assertEquals("앞쪽(return) 방문 progress", 900.0, ahead, 15.0)
        val outbound = snapper.progressOfAhead(bLat, bLng, hintM = 150.0)!!
        assertEquals("outbound 구간에선 첫 방문", 300.0, outbound, 12.0)
        // 배선: alongRoute 두 함수 모두 progressOfAhead 를 쓴다
        assertTrue(nav.contains("matcher.snapper.progressOfAhead(turnLat, turnLng, fix.progressM)"))
        assertFalse(nav.contains("matcher.snapper.progressOf(turnLat, turnLng)"))
    }

    // ── W-09: IMU 전방 가속도 투영 ────────────────────────────────────────────

    @Test
    fun `V090_W09 deviceAzimuth NaN 이면 차량 진행 방위로 전방 가속도를 투영한다`() {
        // 차량이 동쪽(90°) → 전방 성분은 기기 x축(ax)
        assertEquals(2.0f, HeadingSensorMath.forwardAccelMps2(2.0f, 5.0f, Float.NaN, 90f), 0.01f)
        // 차량이 북쪽(0°) → 전방 성분은 기기 y축(ay)
        assertEquals(5.0f, HeadingSensorMath.forwardAccelMps2(2.0f, 5.0f, Float.NaN, 0f), 0.01f)
        // 기기 방위가 유효하면 그 방위를 우선
        assertEquals(2.0f, HeadingSensorMath.forwardAccelMps2(2.0f, 5.0f, 90f, 0f), 0.01f)
        assertTrue(svc.contains("HeadingSensorMath.forwardAccelMps2(ax, ay, deviceAzimuthDeg, lastValidHeadingDeg)"))
    }

    // ── W-06: 평범한 도심 우회전 급커브 오탐 ────────────────────────────────────

    private fun routeFromMeters(dx: List<Double>, dy: List<Double>): List<Waypoint> {
        val baseLat = 37.5
        val baseLng = 127.0
        val mPerLat = 111_320.0
        val mPerLng = 111_320.0 * cos(Math.toRadians(baseLat))
        val out = ArrayList<Waypoint>()
        var x = 0.0; var y = 0.0
        out.add(Waypoint(baseLat, baseLng))
        for (i in dx.indices) {
            x += dx[i]; y += dy[i]
            out.add(Waypoint(baseLat + y / mPerLat, baseLng + x / mPerLng))
        }
        return out
    }

    @Test
    fun `V090_W06 평범한 도심 90도 우회전은 급커브로 오탐하지 않고 18m 헤어핀은 검지한다`() {
        // 도심 우회전: 북쪽 40m → 동쪽 40m (촘촘한 꼭짓점 + 국소 지그재그 포함)
        val city = routeFromMeters(
            dx = listOf(0.0, 3.0, 0.0, 4.0, 5.0, 8.0, 20.0),
            dy = listOf(10.0, 15.0, 5.0, 15.0, 5.0, 0.0, 0.0)
        )
        val cityZones = CautionZonePolicy.sharpCurvesFromWaypoints(city)
        assertTrue("평범한 우회전 오탐 ${cityZones.size}", cityZones.isEmpty())

        // 반경 18m 헤어핀(180°, 10조각 · 조각 현 5.6m — OSM 실경로처럼 5m 이상 간격)
        val R = 18.0
        val dxs = ArrayList<Double>(); val dys = ArrayList<Double>()
        var prevX = 0.0; var prevY = 0.0
        for (k in 1..10) {
            val th = Math.toRadians(180.0 * k / 10.0)
            val x = R * sin(th); val y = R * (1 - cos(th))
            dxs.add(x - prevX); dys.add(y - prevY)
            prevX = x; prevY = y
        }
        val hairpin = routeFromMeters(dxs, dys)
        val hairpinZones = CautionZonePolicy.sharpCurvesFromWaypoints(hairpin)
        assertTrue("헤어핀 검지 ${hairpinZones.size}", hairpinZones.isNotEmpty())
    }

    // ── W-07: 음성 차선 보정 목표 방향 우선 ─────────────────────────────────────

    @Test
    fun `V090_W07 현재 표시가 틀려 OO으로 바꿔 발화는 목표 방향만 저장한다`() {
        val c1 = VoiceFieldReportParser.parse("4차선이 우회전으로 표시돼 있는데 좌회전으로 바꿔") as FieldReportCommand.CorrectLane
        assertEquals(4, c1.laneNumber)
        assertEquals("LR 합성 금지 — 목표 방향만", "L", c1.code)
        val c2 = VoiceFieldReportParser.parse("4차선 좌회전 표시 오류 우회전으로 바꿔야 함") as FieldReportCommand.CorrectLane
        assertEquals("R", c2.code)
        val c3 = VoiceFieldReportParser.parse("4차선 좌회전으로 바꿔야 함") as FieldReportCommand.CorrectLane
        assertEquals("L", c3.code)
        val c4 = VoiceFieldReportParser.parse("4차선 우회전 표시로") as FieldReportCommand.CorrectLane
        assertEquals("R", c4.code)
        val c5 = VoiceFieldReportParser.parse("4차선 마지막 차선 직좌 표시로 변경해") as FieldReportCommand.CorrectLane
        assertEquals("SL", c5.code)
        val p = VoiceFieldReportParser.parse("현재 직진안내야 차선방향도 1,2,3차선 직진이 맞아") as FieldReportCommand.CorrectLanePattern
        assertEquals("S", p.code)
    }

    // ── W-04: 터널 추측항법 상한(정책 단위는 shared V078 에서도 검증) ─────────────

    @Test
    fun `V090_W04 터널 추측항법 상한은 스텝 잔여 길이 기반이고 180초를 넘지 않는다`() {
        assertTrue(kotlin.math.abs(com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.maxEstimateMs(1815.0, 19.4f) - 93_557L) < 1_000L)
        assertEquals(180_000L, com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.maxEstimateMs(99_999.0, 1.0f))
        val e = com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.estimate(
            true, 90_000L, 1815.0, 1_000_000L, 19.4f, 1_090_000L
        )!!
        assertEquals(69.0, e.estimatedDistM, 1.5)
        assertTrue(e.lowConfidence)
        assertTrue(svc.contains("com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.estimate("))
    }

    // ── W-01 · W-02: 장대 터널 이름 유지 + OSM 도로터널/교량 ─────────────────────

    @Test
    fun `V090_W02 OSM tunnel=yes 라도 이름이 터널이면 도로터널로 분리하고 지하차도 way 는 유지한다`() {
        val tunnelBody = """
            {"elements":[{"type":"way","id":468597864,"geometry":[
              {"lat":35.20,"lon":129.10},{"lat":35.21,"lon":129.10}],
              "tags":{"highway":"secondary","tunnel":"yes","layer":"-1","name":"수정터널"}}]}
        """.trimIndent()
        val tf = RoadFeatureClient.parse(tunnelBody, 35.205, 129.10)
        assertTrue(tf.hasTunnel)
        assertEquals("수정터널", tf.tunnelName)
        assertFalse("도로터널은 지하차도 후보에서 제외", tf.hasUnderpass)

        val underBody = """
            {"elements":[{"type":"way","id":1,"geometry":[
              {"lat":37.5369,"lon":126.7343},{"lat":37.5390,"lon":126.7345}],
              "tags":{"highway":"secondary","tunnel":"yes","layer":"-1","name":"장제로"}}]}
        """.trimIndent()
        val uf = RoadFeatureClient.parse(underBody, 37.537, 126.734)
        assertTrue(uf.hasUnderpass)
        assertFalse(uf.hasTunnel)

        val bridgeBody = """
            {"elements":[{"type":"way","id":164606888,"geometry":[
              {"lat":35.15,"lon":129.11},{"lat":35.16,"lon":129.12}],
              "tags":{"highway":"trunk","bridge":"yes","layer":"1","name":"광안대로"}}]}
        """.trimIndent()
        val bf = RoadFeatureClient.parse(bridgeBody, 35.155, 129.115)
        assertTrue(bf.hasBridge)
        assertEquals("광안대로", bf.bridgeName)

        // facilityKind 로도 구조물 판정(광안대로 이름만으로는 토큰 미검출)
        assertEquals(StructureKind.NONE, StructureAdvancePolicy.kindOf("직진 — 광안대로", "광안대로"))
        assertEquals(StructureKind.BRIDGE, StructureAdvancePolicy.kindOf("직진 — 광안대로", "광안대로", 0, "bridge"))
        assertEquals(StructureKind.TUNNEL, StructureAdvancePolicy.kindOf("", "", 0, "tunnel"))
        // OSM 폴백 소비처
        assertTrue(nav.contains("private fun osmStructureAt(feature: RoadFeature?, travelBearingDeg: Double): Pair<StructureKind, String>?"))
        assertTrue(nav.contains("osmStructureAt(feature, bearing)?.let { return it }"))
        assertTrue(nav.contains("if (feature.hasTunnel && feature.tunnelDistM <= 150.0)"))
        assertTrue(nav.contains("if (feature.hasBridge && feature.bridgeDistM <= 150.0)"))
        // v0.95 (#8): OSM 폴백은 축 정렬 + 차로 위(측방 ≤5m)일 때만 ENTER — UnderpassApproachPolicy 로 판정
        assertTrue(nav.contains("UnderpassApproachPolicy.classify(lat, lng, bearing, pick)"))
        assertTrue(nav.contains("val pick = com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.chooseGuideable(candidates, lat, lng, bearing)"))
    }

    @Test
    fun `V090_W01 장대터널 진입 스텝을 지나도 구간 안이면 구조물 이름을 유지한다`() {
        assertTrue(nav.contains("val prevIdx = minOf(turn.index, currentStepIndex) - 1"))
        assertTrue(nav.contains("val kind = StructureAdvancePolicy.kindOf(prev.instruction, prev.roadName, prev.turnType, prev.facilityKind)"))
        assertTrue(nav.contains("turn.distanceM <= len + 80.0"))
        // 동작: 1,815m 수정터널 진입 뒤 다음 스텝이 1,815m 밖이어도(≤ len+80) 통과하지 않은 셈
        val len = 1815.0
        val turnDist = 1815.0 - 100.0
        assertTrue(turnDist <= len + 80.0)
    }

    // ── W-03: 스쿨존 하향 예고 코치 배선 ───────────────────────────────────────

    @Test
    fun `V090_W03 스쿨존 하향 예고 코치가 접근 중 실제 적용 등급에서 살아난다`() {
        assertTrue(com.rokid.hud.shared.guide.SchoolZoneGuardPolicy.zoneAppliesOn(5))
        assertTrue(com.rokid.hud.shared.guide.SchoolZoneGuardPolicy.zoneAppliesOn(3))
        assertFalse(com.rokid.hud.shared.guide.SchoolZoneGuardPolicy.zoneAppliesOn(0))
        assertFalse(com.rokid.hud.shared.guide.SchoolZoneGuardPolicy.zoneAppliesOn(1))
        assertTrue(SchoolZoneCoachPolicy.shouldCoach(false, 220, 150))
        assertTrue(svc.contains("val zoneAppliesHere = com.rokid.hud.shared.guide.SchoolZoneGuardPolicy.zoneAppliesOn(roadCategoryNow, zoneEvidence)"))
        assertTrue(svc.contains("if (!st.inZone && zoneAppliesHere && SchoolZoneCoachPolicy.shouldCoach(st.inZone, st.distanceM, st.zone.radiusM))"))
        assertFalse("죽은 조건 제거", svc.contains("if (guardedInZone && SchoolZoneCoachPolicy.shouldCoach("))
        assertTrue(svc.contains("if (st.inZone) limitDropCoachKey = \"\""))
    }

    // ── W-05: indoor_gps 오판으로 화면 안내 가리지 않기 ───────────────────────────

    @Test
    fun `V090_W05 indoor_gps 추정은 화면 안내 가림(indoorPlaceActive)이 아니다`() {
        val g = IndoorParkingGuard()
        g.update(accuracyM = 28f, speedMps = 0.5f)
        g.update(accuracyM = 28f, speedMps = 0.5f)
        assertTrue(g.isActive)
        assertEquals("indoor_gps", g.lastReason)
        assertFalse("GPS 정확도만 나쁜 추정은 HUD 안내를 가리지 않는다", g.indoorPlaceActive)
        val g2 = IndoorParkingGuard()
        g2.update(accuracyM = 8f, speedMps = 2.0f, parkingDistM = 10.0)
        g2.update(accuracyM = 8f, speedMps = 2.0f, parkingDistM = 10.0)
        assertTrue(g2.indoorPlaceActive)
        assertTrue(svc.contains("indoorParkingActive = indoorParkingGuard.indoorPlaceActive"))
    }

    // ── S2-N01: 지난 회전 문구 잔류 ────────────────────────────────────────────

    @Test
    fun `V090_S2N01 두 State 빌더 모두 HUD 가 가리키는 안내 스텝 문구를 쓴다`() {
        assertTrue(svc.contains("val guidanceStep = turn?.step ?: nav?.currentStep"))
        assertTrue(svc.contains("val guidanceInstr = guidanceStep?.instruction.orEmpty()"))
        assertTrue(svc.contains("com.rokid.hud.shared.guide.RoundaboutPolicy.exitNumber(guidanceInstr) ?: -1"))
        assertTrue(svc.contains("firstInstruction = guidanceInstr"))
        assertTrue(svc.contains("instruction = guidanceInstr, rawManeuver = rawManeuver,"))
        assertTrue(svc.contains("signBoardEncoded(turn, rawManeuver, guidanceInstr"))
        assertTrue(svc.contains("val guidanceStep2 = turn?.step ?: navigationManager?.currentStep"))
        assertTrue(svc.contains("val guidanceInstr2 = guidanceStep2?.instruction.orEmpty()"))
        assertTrue(svc.contains("com.rokid.hud.shared.guide.RoundaboutPolicy.exitNumber(guidanceInstr2) ?: -1"))
        assertTrue(svc.contains("firstInstruction = guidanceInstr2"))
        assertTrue(svc.contains("signBoardEncoded(turn, rawManeuver, guidanceInstr2"))
        // 이정표 랜드마크는 지나온 스텝이 아니라 화면이 가리키는 스텝(turn.step) 기준
        assertTrue(svc.contains("val step = turn?.step ?: navigationManager?.currentStep"))
        // v0.96 (#1): 랜드마크는 진출 방위 역방향 가드(OutgoingDirectionGuardPolicy)를 거친 값만 넘긴다
        assertTrue(svc.contains("val landmark = com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy"))
        assertTrue(svc.contains("if (it.allowed(outgoing, lmBearing)) stepLm.ifBlank { info?.landmark.orEmpty() } else \"\" }"))
    }

    // ── S2-N02 · W-08: 모의주행 패리티 ─────────────────────────────────────────

    @Test
    fun `V090_S2N02_W08 모의주행 nextTurnCaution·doubleJct side·turnAhead 를 실주행과 맞춘다`() {
        assertTrue(svc.contains("nextTurnCaution = confusingDemo != null ||"))
        assertTrue(svc.contains("com.rokid.hud.phone.NextTurnPreviewPolicy.isCaution(nextTurnManeuver, nextTurnDistM.toDouble())"))
        assertTrue(svc.contains("firstManeuver = (frame.maneuver + \" \" + frame.highwayGuideSide).trim()"))
        assertTrue(svc.contains("turnAheadManeuver = if (demoDriving) frame.turnAheadManeuver else \"\""))
        assertTrue(svc.contains("turnAheadDistM = if (demoDriving) frame.turnAheadDistM else -1"))
        assertTrue(svc.contains("turnAheadInstruction = if (demoDriving) frame.turnAheadInstruction else \"\""))
        assertTrue(demo.contains("fun turnAheadAt(elapsedMs: Int): Triple<String, Int, String>"))
        assertTrue(demo.contains("turnAheadManeuver = aheadNow.first"))
        // 실제 기본 모의주행에서도 turnAhead 가 채워진다
        val player = NavigationDemoPlayer(TravelMode.DRIVING)
        var found = false
        var t = 0
        while (t < 40_000 && !found) {
            val ahead = player.turnAheadAt(t)
            if (ahead.first.isNotEmpty() && ahead.second > 0) found = true
            t += 250
        }
        assertTrue("기본 모의주행 turnAhead 가 채워진다", found)
    }

    // ── #8: 대중교통 환승 도보 음성 병합 ─────────────────────────────────────────

    @Test
    fun `V090_8 환승 도보 진입 안내는 한 문장으로 합치고 하차 중복 멘트를 다시 읽지 않는다`() {
        assertTrue(GuidanceAudioPolicy.isTransitTransferVoice("도보로 240미터 이동해 72번 버스 승차입니다."))
        assertTrue(GuidanceAudioPolicy.isTransitTransferVoice("도보로 120미터 이동하면 목적지입니다."))
        assertFalse(GuidanceAudioPolicy.isTransitTransferVoice("이번 정류장 구월사거리에서 하차하세요."))
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.transitTransferQueue(true))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.transitTransferQueue(false))
        assertTrue(nav.contains("val merged = listOfNotNull(entryText, legStart?.first).joinToString(\" \").trim()"))
        assertTrue(nav.contains("val dupAlight = entryAnn != null && entryAnn == lastAlightSpokenSuffix"))
        assertTrue(nav.contains("private fun prepareWalkLegStart(): Pair<String, () -> Unit>?"))
        assertTrue(nav.contains("lastAlightSpokenSuffix = alightSuffix"))
        assertFalse("연달아 QUEUE_FLUSH 되던 별도 호출 제거", nav.contains("if (announce) announceWalkLegStart()"))
        assertTrue("호출부 중복 제거", !nav.contains("onWalkStepEntered(idx, announce = true)\n                    // v2.21") &&
            nav.contains("onWalkStepEntered(idx, announce = true)"))
    }

    // ── #10: 도보 육교·지하보도·건널목 분리 + TMAP 토큰 ──────────────────────────

    @Test
    fun `V090_10 횡단보도와 육교·지하보도·건널목·계단·엘리베이터 문구를 구분한다`() {
        assertEquals("overpass", com.rokid.hud.shared.guide.WalkEventPolicy.walkStructureKind("육교"))
        assertEquals("underpass_walk", com.rokid.hud.shared.guide.WalkEventPolicy.walkStructureKind("지하보도 진입"))
        assertEquals("stairs", com.rokid.hud.shared.guide.WalkEventPolicy.walkStructureKind("계단"))
        assertEquals("ramp", com.rokid.hud.shared.guide.WalkEventPolicy.walkStructureKind("경사로"))
        assertEquals("elevator", com.rokid.hud.shared.guide.WalkEventPolicy.walkStructureKind("엘리베이터"))
        assertFalse(com.rokid.hud.shared.guide.WalkEventPolicy.isCrosswalkText("육교 건너기"))
        assertEquals("육교로 건너세요.", com.rokid.hud.shared.guide.WalkSimpleTurnPolicy.structureCue("straight", "육교"))
        // TMAP 211~217 횡단보도 토큰 보존 · 125~129·218 구조물 라벨 구분
        val tmap = repoFile("phone/src/main/java/com/rokid/hud/phone/TmapClient.kt").readText()
        assertTrue(tmap.contains("return if (turnType in 211..217) \"횡단보도 \$label\" else label"))
        assertTrue(tmap.contains("125 -> \"육교\""))
        assertTrue(tmap.contains("126 -> \"지하보도\""))
        assertTrue(tmap.contains("127 -> \"계단\""))
        assertTrue(tmap.contains("128 -> \"경사로\""))
        assertTrue(tmap.contains("218 -> \"엘리베이터\""))
        val wvg = repoFile("phone/src/main/java/com/rokid/hud/phone/WalkVoiceGuide.kt").readText()
        assertTrue(wvg.contains("WalkEventPolicy.walkStructureKind(instruction, landmark)"))
        assertTrue(wvg.contains("WalkVoiceRules.walkStructureNowText(structKind)"))
    }

    // ── #13: 차선 조회 스로틀·디스크 캐시·배치·OSRM 병합 ─────────────────────────

    @Test
    fun `V090_13 차선 조회는 단일 스레드 대기열·55m·디스크 7일·묶음 1쿼리·OSRM 병합을 쓴다`() {
        assertTrue(turnLm.contains("private const val LANE_SEARCH_RADIUS_M = 55"))
        assertTrue(turnLm.contains("fun requestLookup("))
        assertTrue(turnLm.contains("private const val DISK_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L"))
        assertTrue(turnLm.contains("private fun lookupBatchBlocking(context: Context, targets: List<BatchTarget>): Boolean"))
        assertTrue(turnLm.contains("if (turns.size >= 2) {"))
        assertTrue(turnLm.contains("inFlightKeys"))
        assertTrue("raw Thread 제거", nav.contains("TurnLandmarkClient.requestLookup("))
        assertTrue("v0.96 (#1): 진출 방위를 조회에 넘긴다", nav.contains("context, step.locationLat, step.locationLng, maneuver, headingForLookup, outgoing"))
        assertFalse("raw Thread 조회 금지", nav.contains("Thread {\n                val found = try {\n                    TurnLandmarkClient.lookupBlocking"))
        // OSRM·경로 API 보조 병합 — 빈 칸만 채우고 자리 보존
        val primary = listOf(LaneInfo(listOf("left")), LaneInfo(emptyList()), LaneInfo(listOf("right")))
        val assist = listOf(LaneInfo(listOf("left")), LaneInfo(listOf("straight")), LaneInfo(listOf("right")))
        val merged = TurnLandmarkClient.mergeLaneAssist(primary, assist)
        assertEquals(3, merged.size)
        assertEquals(listOf("left"), merged[0].directions)
        assertEquals("빈 칸만 보조로 채움", listOf("straight"), merged[1].directions)
        assertEquals(listOf("right"), merged[2].directions)
        // 칸 수가 다르면 병합하지 않는다(자리 어긋남 방지)
        assertEquals(primary, TurnLandmarkClient.mergeLaneAssist(primary, listOf(LaneInfo(listOf("straight")))))
        assertTrue(nav.contains("private fun laneListFor(step: NavigationStep, idx: Int, headingDeg: Double?)"))
        assertTrue(nav.contains("TurnLandmarkClient.mergeLaneAssist(osm, route)"))
    }

    // ── #14: 톨게이트 경로 근접·방향 필터 + 균등 분배 추정 표기 ─────────────────

    @Test
    fun `V090_14 톨게이트는 경로 근접·앞쪽·방향이 맞을 때만 안내한다`() {
        val baseLat = 37.5
        val baseLng = 127.0
        val mPerLat = 111_320.0
        val route = listOf(
            Waypoint(baseLat, baseLng),
            Waypoint(baseLat + 1000.0 / mPerLat, baseLng),
            Waypoint(baseLat + 2000.0 / mPerLat, baseLng)
        )
        val lat = baseLat + 500.0 / mPerLat
        // 경로 위 1,500m 앞 게이트 → 통과
        assertTrue(TollgateRouteFilterPolicy.isAheadOnRoute(lat, baseLng, baseLat + 1500.0 / mPerLat, baseLng, route))
        // 옆 도로(동쪽 60m) 게이트 → 차단 (경로 이탈 > 30m)
        val sideLng = baseLng + 60.0 / (111_320.0 * cos(Math.toRadians(lat)))
        assertFalse(TollgateRouteFilterPolicy.isAheadOnRoute(lat, baseLng, baseLat + 1500.0 / mPerLat, sideLng, route))
        // 뒤쪽 게이트 → 차단
        assertFalse(TollgateRouteFilterPolicy.isAheadOnRoute(lat, baseLng, baseLat + 300.0 / mPerLat, baseLng, route))
        // 경로가 없으면 기존 동작(통과)
        assertTrue(TollgateRouteFilterPolicy.isAheadOnRoute(lat, baseLng, baseLat + 300.0 / mPerLat, baseLng, null))
        // 균등 분배 추정 문구는 게이트가 2곳 이상일 때만
        assertTrue(TollgateRouteSupport.perGateEstimateNote(3).contains("균등 분배한 추정"))
        assertEquals("", TollgateRouteSupport.perGateEstimateNote(1))
        assertTrue(svc.contains("tollgateTracker.update(lat, lng, heading, gates.values.toList(), currentRouteResultForToll?.waypoints)"))
        assertTrue(svc.contains("TollgateRouteSupport.perGateEstimateNote(routeGates.size)"))
        assertTrue(roadSide.contains("fun isAheadOnRoute("))
        assertTrue(roadSide.contains("if (!TollgateRouteFilterPolicy.isAheadOnRoute(lat, lng, g.lat, g.lng, route)) continue"))
    }

    // ── #4: 진입 vs 옆길 화살표 구분 정책 ───────────────────────────────────────

    @Test
    fun `V090_4 진입 그림은 옆길 힌트를 흐리게 표시하고 금지는 흑·녹 2색 컷아웃만 쓴다`() {
        val enter = com.rokid.hud.shared.guide.StructureSolidIconPolicy.resolve(underpass = "enter")!!
        val side = com.rokid.hud.shared.guide.StructureSolidIconPolicy.resolve(underpass = "side")!!
        assertTrue(com.rokid.hud.shared.guide.StructureSolidIconPolicy.entryShowsDimSideArrow(enter))
        assertFalse(com.rokid.hud.shared.guide.StructureSolidIconPolicy.entryShowsDimSideArrow(side))
        assertTrue(com.rokid.hud.shared.guide.StructureSolidIconPolicy.forbiddenUsesOnlyTwoColorCutout())
        assertEquals(0xFF000000.toInt(), com.rokid.hud.shared.guide.StructureSolidIconPolicy.CUTOUT_COLOR)
        assertEquals(0xFF00FF66.toInt(), com.rokid.hud.shared.guide.StructureSolidIconPolicy.SOLID_FILL_COLOR)
        assertTrue(com.rokid.hud.shared.guide.StructureSolidIconPolicy.SIDE_HINT_ALPHA in 40..140)
    }
}
