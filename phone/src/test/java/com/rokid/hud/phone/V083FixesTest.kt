package com.rokid.hud.phone

import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.MapPoiIconPolicy
import com.rokid.hud.shared.guide.SpeedAlertCameraPolicy
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.83 phone 회귀 테스트 — 대기 46건 중 phone/shared 정책·배선 검증.
 */
class V083FixesTest {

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
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val demo by lazy { repoFile("$phoneSrc/NavigationDemoPlayer.kt").readText() }
    private val voiceNav by lazy { repoFile("$phoneSrc/VoiceNavigator.kt").readText() }
    private val voiceReporter by lazy { repoFile("$phoneSrc/VoiceFieldReporter.kt").readText() }
    private val roadFeature by lazy { repoFile("$phoneSrc/RoadFeatureClient.kt").readText() }
    private val overpass by lazy { repoFile("$phoneSrc/OverpassSpeedLimitClient.kt").readText() }
    private val turnLm by lazy { repoFile("$phoneSrc/TurnLandmarkClient.kt").readText() }

    // ── #1 HIGHWAY-UNDER70-OVERWRITE-FIX-01 ─────────────────────────────────
    @Test
    fun `V083_1 도시고속 50 60 실측 제한을 100 으로 덮지 않는다`() {
        assertEquals(60, HighwayClassifier.effectiveSpeedLimitKmh(60, RoadClass.HIGHWAY))
        assertEquals(50, HighwayClassifier.effectiveSpeedLimitKmh(50, RoadClass.HIGHWAY))
        assertEquals(100, HighwayClassifier.effectiveSpeedLimitKmh(30, RoadClass.HIGHWAY))
        assertEquals(50, HighwayClassifier.HIGHWAY_MIN_TRUSTED_LIMIT_KMH)
    }

    // ── #46 VOICE-REQ-REMOVE-MISPARSE-FIX-01 ────────────────────────────────
    @Test
    fun `V083_46 카메라 안내 방식 음성 요청은 카메라 삭제 명령으로 오인식하지 않는다`() {
        for (t in listOf(
            "진행 방면 카메라만 안내할 것 음성 제거",
            "진행방향 카메라만 안내할 것 음성 제거",
            "카메라만 안내할 것 음성 제거",
            "카메라 안내할 것 음성 제거",
            "카메라 안내 음성 삭제"
        )) {
            val cmd = VoiceFieldReportParser.parse(t)
            assertTrue("'$t' → $cmd", cmd is FieldReportCommand.Unknown)
        }
        // 기존 카메라 등록·삭제 명령은 그대로
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("과속 카메라 삭제"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("단속 카메라 저장한 거 삭제할 것"))
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("과속 카메라 추가"))
    }

    @Test
    fun `V083_46b voice 로그 headingDeg 를 촍진 방위로 채운다`() {
        assertTrue(svc.contains("headingDeg = currentHeadingForFeedback().let { if (it >= 0f) it.toDouble() else -1.0 }"))
        assertTrue(svc.contains("private fun currentHeadingForFeedback(): Float"))
        assertTrue(svc.contains("demoHeadingDeg = demoHeading"))
    }

    // ── #43 CAMERA-FORWARD-DIR-ONLY-01 ──────────────────────────────────────
    private val lat0 = 37.5306
    private val lng0 = 126.7110
    private val mPerLat = 111_320.0
    private val mPerLng = 111_320.0 * kotlin.math.cos(Math.toRadians(lat0))
    private fun cam(northM: Double, eastM: Double, drc: Int = 0, mobile: Boolean = false) =
        SpeedCamera(lat0 + northM / mPerLat, lng0 + eastM / mPerLng, 60, directionCode = drc, isMobile = mobile)

    @Test
    fun `V083_43 진행방면 카메라만 인정하고 반대차로 측방 후방은 제외한다`() {
        val fwd = cam(200.0, 2.0)
        assertTrue(CameraForwardDirPolicy.isForward(fwd, lat0, lng0, 0f, listOf(fwd)))
        // 후방(뒤)
        val rear = cam(-200.0, 0.0)
        assertFalse(CameraForwardDirPolicy.isForward(rear, lat0, lng0, 0f, listOf(rear)))
        // 측방(옆 도로, 측방 30m)
        val side = cam(200.0, 30.0)
        assertFalse(CameraForwardDirPolicy.isForward(side, lat0, lng0, 0f, listOf(side)))
        // 방향 미기재 + 왼쪽(반대차로) 8m
        val opposite = cam(200.0, -8.0, drc = 0)
        val v = CameraForwardDirPolicy.evaluate(opposite, lat0, lng0, 0f, listOf(opposite))
        assertFalse(v.forward)
        assertEquals("unknown_dir_opposite_lane", v.reason)
        // 방향 코드가 다른 쌍(왼쪽 카메라 drc=1 vs 오른쪽 카메라 drc=2) → 왼쪽은 반대방향 제외
        val left = cam(200.0, -8.0, drc = 1)
        val right = cam(200.0, 8.0, drc = 2)
        assertFalse(CameraForwardDirPolicy.isForward(left, lat0, lng0, 0f, listOf(left, right)))
        assertTrue(CameraForwardDirPolicy.isForward(right, lat0, lng0, 0f, listOf(left, right)))
        // 방위 미상 → 경고하지 않는다
        assertFalse(CameraForwardDirPolicy.isForward(fwd, lat0, lng0, null, listOf(fwd)))
        assertFalse(CameraForwardDirPolicy.isForward(fwd, lat0, lng0, Float.NaN, listOf(fwd)))
        // 이동식은 측방 22m 까지
        val mobile = cam(200.0, 20.0, mobile = true)
        assertTrue(CameraForwardDirPolicy.isForward(mobile, lat0, lng0, 0f, listOf(mobile)))
        // 실주행 서비스 배선
        assertTrue(svc.contains("CameraForwardDirPolicy.evaluate(cam, lat, lng, heading, allCameras)"))
    }

    // ── #3 DEMO-SIGNAL-ONLY-CAM-FIX-01 ──────────────────────────────────────
    @Test
    fun `V083_3 모의주행 카메라는 과속단속 카메라만 방향 필터 후 cameraKind 를 싣는다`() {
        // v0.84 #7: 신호전용 카메라도 실주행처럼 포함(cameraKind=SIGNAL_ONLY)하되 과속 제한·차임에서 제외
        assertTrue(svc.contains("limitKmh = if (c.hasSpeedEnforcement) c.maxspeedKmh else -1"))
        assertTrue(svc.contains("CameraForwardDirPolicy.isForward(c, p.latitude, p.longitude, routeBearing, nearCams)"))
        assertTrue(svc.contains("cameraKind = com.rokid.hud.shared.guide.CameraKindPolicy.of(c.typeMask, c.sectionPos, c.isMobile)"))
        assertTrue(demo.contains("hazard.cameraKind.ifBlank { com.rokid.hud.shared.guide.CameraKindPolicy.SPEED }"))
    }

    // ── #15 HIGHWAY-RAMP-CAM-CHIME-01 ───────────────────────────────────────
    @Test
    fun `V083_15 고속 본선의 측방 램프 80 카메라는 카메라존 과속 차임에서 제외한다`() {
        assertTrue(SpeedAlertCameraPolicy.isHighwayMainlineRampCamera(true, 80, 110))
        assertTrue(SpeedAlertCameraPolicy.isHighwayMainlineRampCamera(true, 80, 100))
        assertFalse(SpeedAlertCameraPolicy.isHighwayMainlineRampCamera(false, 80, 110))
        assertFalse(SpeedAlertCameraPolicy.isHighwayMainlineRampCamera(true, 100, 100))
        assertFalse(SpeedAlertCameraPolicy.isHighwayMainlineRampCamera(true, 80, 80))
        assertTrue(svc.contains("isHighwayMainlineRampCamera("))
        assertTrue(svc.contains("val speeding = best.hasSpeedEnforcement && !rampCamGuard &&"))
    }

    // ── #16 CONFUSING-FORK-STRAIGHT-01 ──────────────────────────────────────
    @Test
    fun `V083_16 헷갈리는 분기는 두 번째가 직진(본선 vs 측도)이어도 별도 도식을 띄운다`() {
        val fork = com.rokid.hud.shared.guide.ConfusingForkPolicy.detect(
            highway = false, structureKind = null, underpass = null, highwayEntry = null,
            instruction = "측도 진입", firstManeuver = "right", secondManeuver = "straight", gapM = 60.0
        )
        assertNotNull(fork)
        assertEquals(com.rokid.hud.shared.guide.ConfusingForkPolicy.KIND_CONSECUTIVE, fork!!.kind)
        // 일반 교차로 직진은 여전히 제외
        assertNull(com.rokid.hud.shared.guide.ConfusingForkPolicy.detect(
            highway = false, structureKind = null, underpass = null, highwayEntry = null,
            instruction = "가정역 사거리", firstManeuver = "right", secondManeuver = "straight", gapM = 60.0
        ))
    }

    // ── #19·#37 LANE-DEFAULT-FALLBACK-GUARD / LANE-SUMMARY-TRIM-WORDING ─────
    @Test
    fun `V083_19 OSM 차선에 맞는 칸이 없으면 기본값을 지어내지 않는다`() {
        val lanes = listOf(LaneInfo(listOf("straight")), LaneInfo(listOf("straight")))
        assertTrue(LaneGuidePolicy.laneCells("turn_left", lanes).isEmpty())
        // 직진은 그대로
        assertEquals(listOf("S", "S"), LaneGuidePolicy.laneCells("straight", lanes))
    }

    @Test
    fun `V083_37 5칸 절단 상태에서는 전체 N개 차로 대신 오른쪽 N개 차로로 말한다`() {
        val cells = listOf("-", "-", "-", "-", "R")
        val label = LaneGuidePolicy.laneSummaryLabel(cells, "turn_right", offset = 2)
        assertEquals("오른쪽 1개 차로", label)
        assertTrue(!label.startsWith("전체"))
        // 절단 없으면 기존대로
        assertEquals("오른쪽 1개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("-", "-", "-", "-", "R"), "turn_right"))
        assertEquals("전체 5개 차로", LaneGuidePolicy.laneSummaryLabel(listOf("L", "L", "L", "L", "L"), "turn_left"))
    }

    // ── #5 TMAP-BRIDGE-KIND-01 ──────────────────────────────────────────────
    @Test
    fun `V083_5 교량 kind 와 예고 문장이 있다`() {
        assertEquals(StructureKind.BRIDGE, StructureAdvancePolicy.kindOf("직진", "", 122))
        assertEquals(StructureKind.BRIDGE, StructureAdvancePolicy.kindOf("서해대교 진입", ""))
        assertEquals(StructureKind.NONE, StructureAdvancePolicy.kindOf("대교사거리", ""))
        assertTrue(StructureAdvancePolicy.advanceText(StructureKind.BRIDGE, "서해대교", 300.0).contains("서해대교"))
        assertEquals(StructureKind.BRIDGE, StructureKind.fromKey("bridge"))
        val tmap = repoFile("$phoneSrc/TmapClient.kt").readText()
        assertTrue(tmap.contains("facilityKind = facilityKind.ifBlank { if (turnType == 122) \"bridge\" else \"\" }"))
    }

    // ── #6 NATIONAL-BYPASS-POLICY-01 ────────────────────────────────────────
    @Test
    fun `V083_6 국도 우회로와 측도를 구분해 예고한다`() {
        assertEquals(NationalBypassPolicy.KIND_BYPASS, NationalBypassPolicy.kindOf("국도 우회도로로 진입", "34번 국도 우회로"))
        assertEquals(NationalBypassPolicy.KIND_SIDE, NationalBypassPolicy.kindOf("국도 측도", "국도"))
        assertEquals(NationalBypassPolicy.NONE, NationalBypassPolicy.kindOf("직진", "봉오대로"))
        assertTrue(NationalBypassPolicy.advanceText(NationalBypassPolicy.KIND_BYPASS, "", 300.0).contains("우회로"))
    }

    // ── #7 TMAP-LANE-PARSE-CHECK-01 ─────────────────────────────────────────
    @Test
    fun `V083_7 TMAP 응답에 lanes 배열이 있으면 파싱한다`() {
        val props = JSONObject("{\"lanes\":[\"좌회전\",\"직진\",\"우회전|직진\"]}")
        val lanes = TmapClient.parseTmapLanes(props)
        assertEquals(3, lanes.size)
        assertEquals(listOf("left"), lanes[0].directions)
        assertEquals(listOf("straight"), lanes[1].directions)
        assertEquals(listOf("right", "straight"), lanes[2].directions)
        // 필드 없으면 빈 목록(OSM 보완)
        assertTrue(TmapClient.parseTmapLanes(JSONObject("{}")).isEmpty())
    }

    // ── #10 TRIPLE-TURN-TEXT-ENHANCE-01 ─────────────────────────────────────
    @Test
    fun `V083_10 회전 안내문과 방면 라벨을 병기하고 16자 제한을 넓혔다`() {
        val combined = TurnDirectionLabelPolicy.combinedLabel("좌회전 — 가정역 사거리", "가정역 사거리 방면", null)
        assertEquals("가정역 사거리 방면", combined)
        val merged = TurnDirectionLabelPolicy.combinedLabel("좌회전 — 봉오대로", "가정역 방면", "가정역")
        assertTrue(merged.contains("봉오대로"))
        assertTrue(merged.contains("가정역"))
        assertEquals(24, TurnDirectionLabelPolicy.MAX_LABEL_CHARS)
        val longName = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하"
        assertEquals(longName.take(24) + " 방면", TurnDirectionLabelPolicy.label(null, null, longName, null))
    }

    // ── #11 LANES-PER-DIR-PASS-01 / #12 OVERPASS-CONDITIONAL-TIME-01 ────────
    @Test
    fun `V083_11 차로수와 conditional 시각을 넘긴다`() {
        // v0.84 #18: 요일 인자 추가
        assertTrue(overpass.contains("parseOverpassCandidates(body, lat, lng, hour, dow)"))
        assertTrue(overpass.contains("getCachedLanesPerDirection"))
        assertTrue(svc.contains("lanesPerDirection ="))
        // lanes 4 양방향 → 편도 2
        val client = OverpassSpeedLimitClient()
        assertEquals(2, client.lanesPerDirectionOf(4, false))
        assertEquals(3, client.lanesPerDirectionOf(5, false))
        assertEquals(2, client.lanesPerDirectionOf(2, true))
        assertEquals(-1, client.lanesPerDirectionOf(-1, false))
    }

    // ── #13·#14 · #9 · #36 · #35 ────────────────────────────────────────────
    @Test
    fun `V083_13_14_9_35_36 문맥·보호구역·모의주행 필드가 정합하다`() {
        // v0.84 #17: 필드 수 take(4) → 스텝 단위 슬라이싱
        assertTrue(svc.contains("navigationManager?.upcomingStepTextsByStep(4) ?: emptyList()"))
        assertTrue(svc.contains("private fun schoolZoneEffectiveLimitKmh(): Int"))
        assertTrue(svc.contains("inSchoolZone = true,"))
        assertTrue(svc.contains("private fun demoHighwayAheads(player: NavigationDemoPlayer?, frame: DemoFrame): String"))
        assertTrue(svc.contains("private fun demoSignBoard(frame: DemoFrame): String"))
        assertTrue(svc.contains("locationLabel = if (demoDriving) computeLocationLabel(pos.latitude, pos.longitude, demoRoadClass, frame.roadName,"))
        assertTrue(svc.contains("viaPoints = \"\","))
        // #35: 모의주행 nextTurnPreview 누적 거리·같은 방향 스킵 제거
        assertTrue(demo.contains("for (k in (i + 1)..j) gap += segments[k].distStartM.coerceAtLeast(0.0)"))
        assertFalse(demo.contains("if (m == curM) return"))
    }

    // ── #17·#18 · #22·#26 · #8 · #39 · #42 ──────────────────────────────────
    @Test
    fun `V083_17_18_26 OSM 구조물·선조회·방향 가드·동시성·Overpass 게이트`() {
        // v0.87 (DEMO-STRUCTURE-ROUTE-ONLY-01): 모의주행 주변 OSM 구조물 폴백 제거 — 경로 스텝 구조물만
        assertFalse(svc.contains("demoStructureKind = \"overpass\""))
        assertFalse(svc.contains("demoStructureKind = \"bridge\""))
        val demoStateFn = svc.substringAfter("private fun demoStateMessage(frame: DemoFrame): StateMessage {")
            .substringBefore("private fun demoRemainingDestDistM")
        assertFalse("demoStateMessage 안 RoadFeatureClient 폴백 0", demoStateFn.contains("RoadFeatureClient.refresh(pos.latitude"))
        assertTrue(roadFeature.contains("fun prefetchAlong(points: List<Waypoint>, maxCells: Int = 6)"))
        assertTrue(roadFeature.contains("private const val MIN_INTERVAL_MS = 6_000L"))
        assertTrue(roadFeature.contains("private val cache = ConcurrentHashMap<String, RoadFeature>()"))
        assertTrue(roadFeature.contains("cache.entries.removeIf"))
        assertTrue(roadFeature.contains("OverpassSharedGate.recentlyQueriedByOther(\"road\""))
        assertTrue(overpass.contains("OverpassSharedGate.recentlyQueriedByOther(\"speed\""))
        // v0.96 (#1): pickBestName 이 이름+방위(NamePick)를 돌려주고 진출 방위 역방향 후보를 탈락시킨다
        assertTrue(turnLm.contains("outgoingBearingDeg: Double = Double.NaN\n    ): NamePick?"))
        assertTrue(turnLm.contains("OutgoingDirectionGuardPolicy.allowed(outgoingBearingDeg, bearing)"))
        assertTrue(turnLm.contains("it.behind"))
        // OverpassSharedGate 동작
        OverpassSharedGate.clearForTests()
        val now = 1_000_000L
        OverpassSharedGate.mark("speed", lat0, lng0, now)
        assertTrue(OverpassSharedGate.recentlyQueriedByOther("road", lat0, lng0, now + 1_000L))
        assertFalse(OverpassSharedGate.recentlyQueriedByOther("speed", lat0, lng0, now + 1_000L))
        assertFalse(OverpassSharedGate.recentlyQueriedByOther("road", lat0, lng0, now + 100_000L))
        OverpassSharedGate.clearForTests()
    }

    // ── #20 TRIPLE-LANE-LABEL-OFFSET-01 프로토콜 왕복 ───────────────────────
    @Test
    fun `V083_20 laneOffset 이 State 프로토콜을 왕복한다`() {
        val msg = StateMessage(latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 0f, accuracy = 5f,
            laneTurns = "-,-,-,-,R", lanePublic = true, laneOffset = 2)
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals(2, decoded.laneOffset)
        // 기본(0)은 생략되고 기본값 0 으로 돌아온다
        val plain = StateMessage(latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 0f, accuracy = 5f)
        assertEquals(0, (ProtocolCodec.decode(ProtocolCodec.encodeState(plain)) as ParsedMessage.State).msg.laneOffset)
        assertTrue(nav.contains("fun laneTurnsOffsetAt(lat: Double, lng: Double): Int"))
    }

    // ── #27 MAP-HEADING-UP-TOGGLE-01 ────────────────────────────────────────
    @Test
    fun `V083_27 안내방향 위쪽 지도회전 설정은 기본 ON 이고 State 로 안경에 전달된다`() {
        assertTrue(HeadingUpSetting.DEFAULT_ON)
        assertEquals("안내방향 위쪽 지도회전", HeadingUpSetting.label(true))
        assertEquals("지도고정", HeadingUpSetting.label(false))
        val on = StateMessage(latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 0f, accuracy = 5f)
        assertEquals(true, (ProtocolCodec.decode(ProtocolCodec.encodeState(on)) as ParsedMessage.State).msg.headingUpMap)
        val off = on.copy(headingUpMap = false)
        val enc = ProtocolCodec.encodeState(off)
        assertTrue(enc.contains("\"hdUp\":false"))
        assertEquals(false, (ProtocolCodec.decode(enc) as ParsedMessage.State).msg.headingUpMap)
        assertTrue(main.contains("switchHeadingUp"))
        assertTrue(main.contains("HeadingUpSetting.save(this, checked)"))
        assertTrue(svc.contains("headingUpMap = headingUpNow(),"))
    }

    // ── #28 SIGNAL-BADGE-INTERSECTION-ANCHOR-01 ─────────────────────────────
    @Test
    fun `V083_28 신호 배지 앞뒤 판정은 실제 교차로 좌표를 쓴다`() {
        val r = SignalReading(state = "green", remainSec = 10, source = "seoul").copy(interLat = 37.5, interLng = 126.7)
        assertEquals(37.5, r.interLat, 0.0)
        assertEquals(126.7, r.interLng, 0.0)
        val client = repoFile("$phoneSrc/TrafficSignalClient.kt").readText()
        assertTrue(client.contains("latest = reading.copy(interLat = cross?.lat ?: 0.0, interLng = cross?.lng ?: 0.0)"))
        assertTrue(client.contains("latest = reading.copy(interLat = nearest.yCoord, interLng = nearest.xCoord)"))
        assertTrue(svc.contains("val anchorLat = if (hasInterAnchor) reading!!.interLat else sigTurn?.step?.locationLat ?: 0.0"))
    }

    // ── #29·#38 SCO 소유권·dead code ────────────────────────────────────────
    @Test
    fun `V083_29_38 VoiceNavigator SCO 는 소유자일 때만 해제하고 reporter startSco 는 삭제했다`() {
        val fn = voiceNav.substringAfter("private fun stopScoForSpeech()").substringBefore("private fun stopSco()")
        assertTrue(fn.contains("if (!ownSco) return"))
        assertFalse(voiceReporter.contains("private fun startSco()"))
    }

    // ── #30 TRANSIT-FILTER-ARRIVAL-REQID-01 ─────────────────────────────────
    @Test
    fun `V083_30 필터 재검색에도 요청 번호와 도착 조회를 건다`() {
        val fn = main.substringAfter("private fun reloadTransitOptionsForFilter(pathType: Int)").substringBefore("private fun loadTransitOptions()")
        assertTrue(fn.contains("transitOptionsRequestId++"))
        assertTrue(fn.contains("val reqId = transitOptionsRequestId"))
        assertTrue(fn.contains("transitOptionsForDest = dest"))
        assertTrue(fn.contains("if (reqId != transitOptionsRequestId) return@runOnUiThread"))
        assertTrue(fn.contains("fetchTransitArrivals(reqId, options)"))
    }

    // ── #31·#32·#33·#34 최적화 ──────────────────────────────────────────────
    @Test
    fun `V083_31_32_33_34 모의주행 병합·WakeLock·센서·타일 최적화`() {
        assertTrue(svc.contains("if (lastStateBroadcastMs == 0L || demoNowMs - lastStateBroadcastMs >= 300L)"))
        assertTrue(svc.contains("if (demoJson != lastEncodedState && enqueueState(demoJson) > 0)"))
        assertTrue(svc.contains("private val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L"))
        assertTrue(svc.contains("acquire(WAKE_LOCK_TIMEOUT_MS)"))
        assertTrue(svc.contains("private fun refreshWakeLockIfGuidanceActive()"))
        assertTrue(svc.contains("private fun refreshSensorsOnDemand()"))
        assertTrue(svc.contains("SENSOR_DELAY_NORMAL"))
        // v0.84 #23: 개수(96) → 바이트 용량 상한 + 공급자 키
        assertTrue(svc.contains("private val tileBase64Cache = object : android.util.LruCache<String, String>(TILE_LRU_MAX_BYTES)"))
        assertTrue(svc.contains("private fun tileApiKeys(): RouteApiKeys?"))
        assertTrue(svc.contains("ByteArrayOutputStream(minOf(32 * 1024, maxBytes))"))
    }

    // ── #40 SPEED-DIAG-SESSION-MARKER-01 ────────────────────────────────────
    @Test
    fun `V083_40 과속 진단에 세션 시작 시각과 앱 버전을 남기고 10kmh 주행 등록을 막는다`() {
        val f = File.createTempFile("diag_v083", ".json")
        f.delete()
        try {
            val store = SpeedAlertDiagStore(f) { 5_000L }
            store.sessionStartTs = 1_234L
            store.add("chime", lat = 37.5, lng = 126.7, speedKmh = 60, limitKmh = 50)
            val e = store.all().single()
            assertEquals(1_234L, e.sessionStartTs)
            // 새 인스턴스로 다시 읽어도 남아 있다
            val again = SpeedAlertDiagStore(f) { 6_000L }.all().single()
            assertEquals(1_234L, again.sessionStartTs)
            val json = store.toJsonArray().toString()
            assertTrue(json.contains("sessionStartTs"))
        } finally { f.delete() }
        assertTrue(svc.contains("if (limitKmh <= SpeedLimitOverrideStore.MIN_KMH && lastSpeed * 3.6f >= 15f)"))
        assertTrue(svc.contains("speedAlertDiagStore.sessionStartTs = System.currentTimeMillis()"))
    }

    // ── #44 MAP-SUBWAY-GOV-ICON-01 (정책) ───────────────────────────────────
    @Test
    fun `V083_44 지하철역 관공서 랜드마크를 분류하고 겹침을 회피한다`() {
        assertEquals(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.category("station", "부평역"))
        assertEquals(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.category("", "인천지하철"))
        assertEquals(MapPoiIconPolicy.POLICE, MapPoiIconPolicy.category("police", "서부경찰서"))
        assertEquals(MapPoiIconPolicy.GOV, MapPoiIconPolicy.category("", "가정동행정복지센터"))
        assertEquals(MapPoiIconPolicy.LANDMARK, MapPoiIconPolicy.category("famous", "인천타워"))
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("junction", "가정역 사거리"))
        assertEquals("subway_m", MapPoiIconPolicy.glyph("station", "부평역"))
        assertEquals("police_cap", MapPoiIconPolicy.glyph("police", "서부경찰서"))
        assertEquals("gov_pillar", MapPoiIconPolicy.glyph("", "가정동행정복지센터"))
        assertEquals("landmark_star", MapPoiIconPolicy.glyph("famous", "인천타워"))
        // v0.84 #21: 미사용 thin() 정리(겹침 회피는 HudView/MainActivity 사각형 검사)
        assertTrue(MapPoiIconPolicy::class.java.declaredMethods.none { it.name == "thin" })
        assertTrue(svc.contains("fun landmarkPoisNow()"))
        assertTrue(main.contains("private fun updateLandmarkPoiMarkers()"))
        assertTrue(main.contains("private fun buildLandmarkPoiMarkerIcon(category: String, name: String): BitmapDrawable"))
    }

    // ── #41 HUD-PAINT-CACHE-OPT-01 ──────────────────────────────────────────
    @Test
    fun `V083_41 안경 HudView 그리기 Paint 는 링 버퍼로 재사용한다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("private val paintRing = Array(128) { Paint(Paint.ANTI_ALIAS_FLAG) }"))
        assertTrue(view.contains("private fun ringPaint(): Paint"))
        val inMethod = view.lines().count { it.trimStart().startsWith("val ") && it.contains("Paint(Paint.ANTI_ALIAS_FLAG)") && it.startsWith("        ") }
        // 필드(4칸 들여쓰기)를 뺀 그리기 메서드 안 할당은 남아 있지 않다
        assertEquals(0, inMethod)
        assertTrue(view.lines().count { it.contains("ringPaint()") } >= 150)
    }
}
