package com.rokid.hud.phone

import com.rokid.hud.shared.guide.MapPoiIconPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.84 phone 회귀 테스트 — 대기 1~30번 중 phone/shared 정책·배선·동작 검증.
 */
class V084FixesTest {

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
    private val overpass by lazy { repoFile("$phoneSrc/OverpassSpeedLimitClient.kt").readText() }
    private val roadFeature by lazy { repoFile("$phoneSrc/RoadFeatureClient.kt").readText() }
    private val signal by lazy { repoFile("$phoneSrc/TrafficSignalClient.kt").readText() }
    private val resolverSrc by lazy { repoFile("$phoneSrc/SpeedLimitResolver.kt").readText() }
    private val confusFork by lazy { repoFile("shared/src/main/java/com/rokid/hud/shared/guide/ConfusingForkPolicy.kt").readText() }

    private val lat0 = 37.5306
    private val lng0 = 126.7110
    private val mPerLat = 111_320.0
    private val mPerLng = 111_320.0 * kotlin.math.cos(Math.toRadians(lat0))
    private fun cam(northM: Double, eastM: Double, drc: Int = 0, mobile: Boolean = false) =
        SpeedCamera(lat0 + northM / mPerLat, lng0 + eastM / mPerLng, 60, directionCode = drc, isMobile = mobile)

    // ── #1 DEMO-LANDMARK-VIRTUAL-COORD-01 ───────────────────────────────────
    @Test
    fun `V084_1 모의주행 랜드마크는 가상 이동 좌표 기준으로 조회한다`() {
        val fn = svc.substringAfter("private fun refreshLandmarks()").substringBefore("private fun landmarkCellKey")
        assertTrue(fn.contains("val demo = demoPlayer"))
        assertTrue(fn.contains("demo.positionAt(elapsed)"))
        assertTrue(fn.contains("if (demo != null)"))
        // 클라이언트 없이 폰 단독 모의주행도 조회 — clients.isEmpty 는 실주행 분기 안에만
        assertEquals(1, fn.split("clients.isEmpty()").size - 1)
        assertTrue(fn.indexOf("clients.isEmpty()") > fn.indexOf("} else {"))
        // 시작/종료 시 캐시 초기화
        assertTrue(svc.contains("lastLandmarkLat = 0.0\n            lastLandmarkLng = 0.0"))
        assertTrue(svc.contains("lastLandmarkLat = 0.0; lastLandmarkLng = 0.0; lastLandmarkAtMs = 0L"))
        assertTrue(svc.contains("fun landmarkPoisNow()"))
        assertTrue(main.contains("private fun updateLandmarkPoiMarkers()"))
    }

    // ── #2 LONG-SECTION-NAME-PERSIST-01 ─────────────────────────────────────
    @Test
    fun `V084_2 긴 구간 이름은 진출(도로명 변경-새 구조물)까지 유지하고 우선순위-말줄임이 있다`() {
        val p = LongSectionNamePolicy
        val t0 = 1_000_000L
        // 진입
        var a = p.update(LongSectionNamePolicy.Active(), "bridge", "서해대교", "서해안고속도로", t0, active = true)
        assertTrue(a.active)
        assertEquals("서해대교", a.name)
        // v0.87: 감지가 짧게 끊겨도 EXIT_GRACE_MS 동안은 유지, 넘으면 같은 도로명이어도 진출 해제
        a = p.update(a, null, null, "서해안고속도로", t0 + 1_000L, active = true)
        assertTrue(a.active)
        assertEquals("서해대교", a.name)
        val graceExit = p.update(a, null, null, "서해안고속도로", t0 + 1_000L + p.EXIT_GRACE_MS + 1L, active = true)
        assertFalse("같은 도로명이어도 감지 끊김 유예를 넘으면 해제", graceExit.active)
        // 도로명이 바뀌면(진출) 해제 — 단 진입 직후 MIN_HOLD_MS 유예
        val fresh = p.update(LongSectionNamePolicy.Active(), "bridge", "서해대교", "서해안고속도로", t0, active = true)
        val early = p.update(fresh, null, null, "국도34호선", t0 + 500L, active = true)
        assertTrue(early.active)
        val exited = p.update(fresh, null, null, "국도34호선", t0 + 60_000L, active = true)
        assertFalse(exited.active)
        a = fresh
        // 새 구조물이면 전환
        val switched = p.update(a, "tunnel", "문학터널", "서해안고속도로", t0 + 10_000L, active = true)
        assertEquals("tunnel", switched.kind)
        // 길안내 종료 → 즉시 해제
        assertFalse(p.update(a, null, null, "서해안고속도로", t0 + 10_000L, active = false).active)
        // 최대 유지 상한
        assertFalse(p.update(a, null, null, "서해안고속도로", t0 + p.MAX_HOLD_MS + 1L, active = true).active)
        // 우선순위: 교량 > 고가 > 터널 > 고속도로
        assertTrue(p.priority("bridge") > p.priority("overpass"))
        assertTrue(p.priority("overpass") > p.priority("underpass"))
        // 말줄임
        assertEquals("서해대교", p.displayName("bridge", "서해대교"))
        assertTrue(p.displayName("bridge", "아주아주아주아주긴다리이름입니다", 8).length <= 8)
        assertTrue(p.displayName("bridge", "아주아주아주아주긴다리이름입니다", 8).endsWith("…"))
        assertEquals("교량", p.displayName("bridge", ""))
        // 실주행·모의주행 공통 배선
        assertTrue(svc.contains("liveSection = LongSectionNamePolicy.update("))
        assertEquals(2, svc.split("liveSection = LongSectionNamePolicy.update(").size - 1)
        assertTrue(svc.contains("demoSection = LongSectionNamePolicy.update("))
        assertTrue(svc.contains("liveSection = LongSectionNamePolicy.Active()"))
    }

    // ── #3 DEMO-WAKELOCK-SENSOR-FIX-01 ──────────────────────────────────────
    @Test
    fun `V084_3 모의주행에서도 5초 틱이 WakeLock-센서를 갱신한다`() {
        val ticker = svc.substringAfter("private val stateTicker = object : Runnable").substringBefore("private fun startStateTicker")
        val wake = ticker.indexOf("refreshWakeLockIfGuidanceActive()")
        val sensor = ticker.indexOf("refreshSensorsOnDemand()")
        val demoReturn = ticker.indexOf("if (isDemoRunning())")
        assertTrue(wake in 1 until demoReturn)
        assertTrue(sensor in 1 until demoReturn)
    }

    // ── #4·#28 OVERPASS-GATE-REWORK-01 ──────────────────────────────────────
    @Test
    fun `V084_4 Overpass 게이트는 성공 후 mark-실패 철회-ConcurrentHashMap 이다`() {
        OverpassSharedGate.clearForTests()
        val now = 2_000_000L
        OverpassSharedGate.mark("speed", lat0, lng0, now)
        assertTrue(OverpassSharedGate.recentlyQueriedByOther("road", lat0, lng0, now + 1_000L))
        // 실패 철회 → 상대가 다시 시도할 수 있다
        OverpassSharedGate.revoke("speed", lat0, lng0)
        assertFalse(OverpassSharedGate.recentlyQueriedByOther("road", lat0, lng0, now + 1_000L))
        OverpassSharedGate.clearForTests()
        // 소스 계약
        val gateSrc = repoFile("$phoneSrc/OverpassSharedGate.kt").readText()
        assertTrue(gateSrc.contains("ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()"))
        assertTrue(gateSrc.contains("fun revoke(caller: String, lat: Double, lng: Double)"))
        // 스킵 시 lastQueryTime 미갱신(재시도 간격 소모 방지)
        val qfn = overpass.substringAfter("private fun querySpeedLimit(").substringBefore("fun prefetchSync(")
        assertTrue(qfn.contains("lastQueryTime = 0L"))
        assertTrue(qfn.indexOf("OverpassSharedGate.mark(\"speed\"") > qfn.indexOf("if (body != null)"))
        assertTrue(qfn.contains("OverpassSharedGate.revoke(\"speed\""))
        // prefetchAlong 게이트 통과
        val pf = roadFeature.substringAfter("fun prefetchAlong(").substringBefore("fun cached(")
        assertTrue(pf.contains("OverpassSharedGate.recentlyQueriedByOther(\"road\", la, ln)"))
        assertTrue(pf.indexOf("OverpassSharedGate.mark(\"road\"") > pf.indexOf("if (feature != null)"))
        val rf = roadFeature.substringAfter("fun refresh(lat: Double, lng: Double)").substringBefore("fun clearCache()")
        assertTrue(rf.indexOf("OverpassSharedGate.mark(\"road\"") > rf.indexOf("if (feature != null)"))
        assertTrue(rf.contains("OverpassSharedGate.revoke(\"road\""))
    }

    // ── #5 CAMERA-FWD-DCODE3-CURVE-01 ───────────────────────────────────────
    @Test
    fun `V084_5 dcode3 인접 쌍은 latSide 음수를 제외하고 곡선 측방 캡을 완화한다`() {
        // 인접(≤15m) 다른 방향코드 쌍: 왼쪽 dcode3 카메라 제외, 오른쪽 dcode3 통과
        val left3 = cam(200.0, -6.0, drc = 3)
        val right2 = cam(200.0, 6.0, drc = 2)
        assertFalse(CameraForwardDirPolicy.isForward(left3, lat0, lng0, 0f, listOf(left3, right2)))
        val right3 = cam(200.0, 6.0, drc = 3)
        val left1 = cam(200.0, -6.0, drc = 1)
        assertTrue(CameraForwardDirPolicy.isForward(right3, lat0, lng0, 0f, listOf(right3, left1)))
        // 인접 쌍이 없으면 기존 왼쪽 −4m 규칙(중앙 밴드 안은 허용)
        val lone = cam(200.0, -2.0, drc = 3)
        assertTrue(CameraForwardDirPolicy.isForward(lone, lat0, lng0, 0f, listOf(lone)))
        // 곡선 완화: 250m 전방·측방 30m(각도 약 6.8°) → 캡 30m (max(18, 250*0.12)) 허용
        val curve = cam(250.0, 30.0)
        assertEquals(0.12, CameraForwardDirPolicy.CURVE_LATERAL_SLOPE, 0.0)
        assertTrue(CameraForwardDirPolicy.isForward(curve, lat0, lng0, 0f, listOf(curve)))
        // 100m 전방·측방 25m → 캡 18m (거리비례 12m < 18) → 여전히 제외
        val near = cam(100.0, 25.0)
        assertFalse(CameraForwardDirPolicy.isForward(near, lat0, lng0, 0f, listOf(near)))
        assertTrue(cameraDcode3CommentFixed())
    }

    private fun cameraDcode3CommentFixed(): Boolean =
        repoFile("$phoneSrc/CameraForwardDirPolicy.kt").readText().contains("79.5%") &&
            repoFile("$phoneSrc/CameraForwardDirPolicy.kt").readText().contains("양방향'이 아니라")

    // ── #6 CAMERA-AHEAD-LIMIT-POLICY-01 ─────────────────────────────────────
    @Test
    fun `V084_6 전방 카메라 제한속도도 CameraForwardDirPolicy 를 쓴다`() {
        val resolver = SpeedLimitResolver()
        // 왼쪽 8m dcode3 카메라 — 예전에는 사인 없는 lateral 검사로 통과했다
        val left = SpeedCamera(lat0 + 200.0 / mPerLat, lng0 - 8.0 / mPerLng, 60, directionCode = 3)
        assertEquals(-1, resolver.cameraAheadLimit(listOf(left), lat0, lng0, 0f))
        // 오른쪽 8m 같은 카메라는 인정
        val right = SpeedCamera(lat0 + 200.0 / mPerLat, lng0 + 8.0 / mPerLng, 60, directionCode = 3)
        assertEquals(60, resolver.cameraAheadLimit(listOf(right), lat0, lng0, 0f))
        // 방위 미상이면 기존처럼 거리만
        assertEquals(60, resolver.cameraAheadLimit(listOf(left), lat0, lng0, null))
        assertTrue(resolverSrc.contains("CameraForwardDirPolicy.isForward(cam, lat, lng, headingDeg, cameras)"))
    }

    // ── #7 DEMO-SIGNAL-CAM-PARITY-01 ────────────────────────────────────────
    @Test
    fun `V084_7 모의주행도 신호전용 카메라를 SIGNAL_ONLY 로 포함하고 과속 제한-차임에서 제외한다`() {
        assertFalse(svc.contains("if (!c.hasSpeedEnforcement) continue"))
        assertTrue(svc.contains("limitKmh = if (c.hasSpeedEnforcement) c.maxspeedKmh else -1"))
        val hf = demo.substringAfter("private fun hazardFor(").substringBefore("/** 경로 위에 들어 있는지")
        assertTrue(hf.contains("fun isSpeedCam(h: RouteHazard)"))
        assertTrue(hf.contains("CameraKindPolicy.hasSpeedEnforcement("))
        assertTrue(hf.contains("val speedCamera = camerasAll.filter { isSpeedCam(it) }"))
        assertTrue(hf.contains("speedCamera != null"))
    }

    // ── #8 DEMO-SPEED-RESOLVER-2PASS-01 ─────────────────────────────────────
    @Test
    fun `V084_8 모의주행 제한속도는 사전 조회 pass 와 데모 방위각-차로수를 넘긴다`() {
        assertTrue(svc.contains("private fun prefetchDemoSpeedLimits(route: RouteResult)"))
        assertTrue(svc.contains("prefetchDemoSpeedLimits(it)"))
        assertTrue(overpass.contains("fun prefetchSync(lat: Double, lng: Double, timeoutMs: Int = 1800): Boolean"))
        assertTrue(svc.contains("private fun demoResolvedSpeedLimit(\n        lat: Double, lng: Double, roadName: String,\n        headingDeg: Double = Double.NaN, lanesPerDirection: Int = -1\n    ): Int"))
        assertTrue(svc.contains("lanesPerDirection = lanesPerDirection"))
        assertTrue(svc.contains("limitResolver = { lat, lng, roadName, headingDeg, lanes -> demoResolvedSpeedLimit(lat, lng, roadName, headingDeg, lanes) }"))
        assertTrue(demo.contains("private val limitResolver: ((Double, Double, String, Double, Int) -> Int)? = null"))
        val rl = demo.substringAfter("private fun resolvedLimitFor(leg: RouteLeg): Int").substringBefore("private fun hazardFor(")
        assertTrue(rl.contains("val headingDeg = routeBearingAtLeg(leg)"))
        assertTrue(rl.contains("val lanesPerDir = leg.next.lanes.size.takeIf { it > 0 } ?: -1"))
        assertTrue(rl.contains("resolver(mid.latitude, mid.longitude, leg.roadName, headingDeg, lanesPerDir)"))
    }

    // ── #9 STRAIGHT-FORK-DIAGRAM-01 ─────────────────────────────────────────
    @Test
    fun `V084_9 직진 분기 도식 분기와 문구가 있다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        val fn = view.substringAfter("private fun drawTripleConfusingForkDiagram(").substringBefore("private fun drawTripleJunctionCompare(")
        assertTrue(fn.contains("if (f.secondSide.isEmpty()) {"))
        assertTrue(fn.contains("// 본선 직진 — 굵고 밝은 화살표"))
        // 문구: 둘째 직진
        assertEquals("첫째 통과 → 둘째 직진 진입", com.rokid.hud.shared.guide.ConfusingForkPolicy.label("", ""))
        assertTrue(confusFork.contains("val straightFork = second.isEmpty() && straightSecond"))
    }

    // ── #10 NATIONAL-BYPASS-TOKEN-01 ────────────────────────────────────────
    @Test
    fun `V084_10 우회전은 우회로 오인식하지 않고 우회로 예고는 StepVoice 와 융합한다`() {
        assertEquals(NationalBypassPolicy.NONE, NationalBypassPolicy.kindOf("우회전하세요", "봉오대로"))
        assertEquals(NationalBypassPolicy.NONE, NationalBypassPolicy.kindOf("우회전", ""))
        assertEquals(NationalBypassPolicy.KIND_BYPASS, NationalBypassPolicy.kindOf("국도 우회로 진입", "34번 국도"))
        assertEquals(NationalBypassPolicy.KIND_BYPASS, NationalBypassPolicy.kindOf("우회도로로 진입", ""))
        assertEquals(NationalBypassPolicy.KIND_SIDE, NationalBypassPolicy.kindOf("국도 측도", "국도"))
        assertTrue(nav.contains("val fusedText = if (bypassKind == NationalBypassPolicy.KIND_BYPASS || bypassKind == NationalBypassPolicy.KIND_SIDE)"))
        assertTrue(nav.contains("if (bt != null) \"\$text \$bt\" else text"))
    }

    // ── #11·#16·#29 glasses 정책(phone 테스트에서 정책만 확인) ─────────────────
    @Test
    fun `V084_11_16_29 안경 정책 소스와 배터리 설정-프로토콜 왕복`() {
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        // #11: 배터리 상단(기본)이면 차선 라벨이 우측 구역 전체 폭(145.6px) — batteryBottom=true 일 때만 피한다
        assertTrue(policy.contains("fun tripleLaneLabelRect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = true): FloatArray"))
        assertTrue(policy.contains("val right = if (!mapOnRight && batteryBottom) minOf(z[2] - 4f, tripleBatteryRect(w, h)[0] - 2f) else z[2] - 4f"))
        // #16: 교량 이름
        assertTrue(policy.contains("\"bridge\" -> \"${'$'}{name.ifBlank { \"교량\" }} 진입\""))
        // #29: 배터리 상단 기본
        assertFalse(HudBatteryPosSetting.DEFAULT_BOTTOM)
        assertEquals("배터리 위치: 상단", HudBatteryPosSetting.label(false))
        assertEquals("배터리 위치: 하단", HudBatteryPosSetting.label(true))
        assertTrue(policy.contains("fun topBatteryRect(w: Float, h: Float): FloatArray"))
        assertTrue(policy.contains("fun tripleBatteryArrivalRect(w: Float, h: Float): FloatArray = topBatteryRect(w, h)"))
        // 프로토콜 왕복
        val base = StateMessage(latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 0f, accuracy = 5f)
        assertEquals(false, (ProtocolCodec.decode(ProtocolCodec.encodeState(base)) as ParsedMessage.State).msg.batteryBottom)
        assertFalse(ProtocolCodec.encodeState(base).contains("\"batBot\""))
        val bottom = base.copy(batteryBottom = true)
        val enc = ProtocolCodec.encodeState(bottom)
        assertTrue(enc.contains("\"batBot\":true"))
        assertEquals(true, (ProtocolCodec.decode(enc) as ParsedMessage.State).msg.batteryBottom)
        // 배선
        assertTrue(main.contains("switchBatteryBottom"))
        assertTrue(main.contains("HudBatteryPosSetting.save(this, checked)"))
        assertTrue(svc.contains("batteryBottom = batteryBottomNow(),"))
        assertEquals(3, svc.split("batteryBottom = batteryBottomNow(),").size - 1)
        val xml = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        assertTrue(xml.contains("android:id=\"@+id/switchBatteryBottom\""))
        assertTrue(xml.contains("배터리 위치: 상단 / 하단"))
    }

    // ── #12 HEADING-UP-OFF-ARROW-FIX-01 ─────────────────────────────────────
    @Test
    fun `V084_12 지도고정일 때 화살표는 실제 mapBearingDeg 를 따로 쓴다`() {
        assertTrue(svc.contains("fun selfArrowHeadingDeg(mapBearingDeg: Float, prevHoldDeg: Double, gpsBearingDeg: Float = mapBearingDeg): Double"))
        val fn = svc.substringAfter("fun selfArrowHeadingDeg(").substringBefore("/** v0.76 (TRANSIT-BOARD-ICON-01")
        assertTrue(fn.contains("tangent, gpsBearingDeg.toDouble(), speed, prevHoldDeg"))
        assertTrue(fn.contains("tangent, gpsBearingDeg.toDouble(), lastSpeed, prevHoldDeg"))
        assertTrue(main.contains("service?.selfArrowHeadingDeg(targetBearing.toFloat(), prev, realMapBearing)"))
        assertTrue(main.contains("val realMapBearing = service?.mapBearingDeg() ?: 0f"))
    }

    // ── #13 SEOUL-SIGNAL-BEARING-01 ─────────────────────────────────────────
    @Test
    fun `V084_13 서울 신호 후보는 방위 +-60도 전방 0~150m 로 고른다`() {
        assertTrue(signal.contains("private fun autoSeoulItstId(apiKey: String, lat: Double, lng: Double, headingDeg: Float? = null): String"))
        assertTrue(signal.contains("if (diff > 60.0 || forward < 0.0) continue"))
        assertTrue(signal.contains("val forward = dNorth * kotlin.math.cos(Math.toRadians(h.toDouble())) +"))
        assertTrue(signal.contains("autoSeoulItstId(keys.seoulTDataKey, lat, lng, headingDeg)"))
        // 명시 itstId 교차로가 없으면 자동 매칭 좌표로 폴백
        assertTrue(signal.contains("?: seoulCrossroads.firstOrNull { it.itstId == autoSeoulItstId(keys.seoulTDataKey, lat, lng, headingDeg) }"))
    }

    // ── #14 VOICE-GUIDE-ONLY-TOKEN-01 ───────────────────────────────────────
    @Test
    fun `V084_14 안내만-알림만-표시만-음성만 요청은 카메라 등록으로 오인식하지 않는다`() {
        for (t in listOf(
            "단속카메라 안내만 해줘",
            "과속카메라 알림만 해줘",
            "카메라 표시만 해줘",
            "단속 카메라 음성만 해줘",
            "카메라 안내는 해줘"
        )) {
            val cmd = VoiceFieldReportParser.parse(t)
            assertTrue("'$t' → $cmd", cmd is FieldReportCommand.Unknown)
        }
        // 기존 등록·삭제는 유지
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("과속 카메라 추가"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("과속 카메라 삭제"))
    }

    // ── #15 TRIPLE-ROAD-LABEL-FIT-01 ────────────────────────────────────────
    @Test
    fun `V084_15 3분할 회전 라벨은 폭에 안 들어가면 짧은 방면 라벨을 우선한다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        val fn = view.substringAfter("private fun drawTripleCenterZone(").substringBefore("private fun drawTripleLaneArrows(")
        assertTrue(fn.contains("val maxChars = ((rr[2] - rr[0]) / (HudRenderPolicy.TRIPLE_ROAD_TEXT_SIZE * 0.62f)).toInt().coerceAtLeast(1)"))
        assertTrue(fn.contains("if (combined.length <= maxChars) combined else dirLabel"))
        // 480×640 3분할 도로 줄 폭 145.6px(가운데 32% - 좌우 4px) → 최소 배율 11자 (24자 병기는 넘침)
        val roadWidth = 480f * 0.32f - 8f
        assertEquals(145.6f, roadWidth, 0.01f)
        val maxChars = (roadWidth / (20f * 0.62f)).toInt()
        assertEquals(11, maxChars)
        val combined = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.combinedLabel("좌회전 — 봉오대로", "가정역 사거리 방면", "가정역")
        assertTrue(combined.length > maxChars)
    }

    // ── #17 CSV-NEXT-STEP-TEXT-01 ───────────────────────────────────────────
    @Test
    fun `V084_17 고속 CSV 문맥은 스텝 단위로 앞 4개 스텝을 쓴다`() {
        assertTrue(nav.contains("fun upcomingStepTextsByStep(stepsLimit: Int = 4): List<String>"))
        assertTrue(svc.contains("navigationManager?.upcomingStepTextsByStep(4) ?: emptyList()"))
    }

    // ── #18 OVERPASS-MULTI-CONDITIONAL-01 ───────────────────────────────────
    @Test
    fun `V084_18 conditional 다중 절과 요일 조건을 해석한다`() {
        val multi = "50 @ (22:00-06:00); 60 @ (06:00-22:00)"
        assertEquals(50, parseMaxspeedAt(multi, 23))
        assertEquals(60, parseMaxspeedAt(multi, 10))
        assertEquals(60, parseMaxspeedAt(multi, 6))
        assertEquals(50, parseMaxspeedAt(multi, 5))
        // 요일(ISO 1=월 .. 7=일)
        val weekday = "30 @ (Mo-Fr 07:00-19:00); 50 @ (Sa-Su 00:00-24:00)"
        assertEquals(30, parseMaxspeedAt(weekday, 10, 1))
        assertEquals(30, parseMaxspeedAt(weekday, 10, 5))
        assertEquals(50, parseMaxspeedAt(weekday, 10, 6))
        assertEquals(50, parseMaxspeedAt(weekday, 10, 7))
        assertEquals(-1, parseMaxspeedAt(weekday, 10, null))
        // 기존 단일 절 동작 유지
        assertEquals(60, parseMaxspeedAt("60 @ (09:00-18:00)", 10))
        assertEquals(-1, parseMaxspeedAt("60 @ (09:00-18:00)", 20))
        assertEquals(50, parseMaxspeed("50;60"))
    }

    // ── #19 OVERPASS-LANES-FORWARD-01 ───────────────────────────────────────
    @Test
    fun `V084_19 lanes-forward 와 turn-lanes 를 양방향에서 절반으로 또 나누지 않는다`() {
        val client = OverpassSpeedLimitClient()
        fun cand(tags: String): WaySpeedCandidate {
            val body = """{"elements":[{"type":"way","tags":$tags,"geometry":[
                {"lat":${lat0 + 0.00001},"lon":$lng0},{"lat":${lat0 + 0.001},"lon":$lng0}]}]}"""
            return client.parseOverpassCandidates(body, lat0, lng0).first()
        }
        // lanes:forward=3 (편도 3차로) → lanesPerDirectionOf 결과 3
        val c1 = cand("""{"highway":"primary","maxspeed":"60","lanes:forward":"3"}""")
        assertEquals(3, client.lanesPerDirectionOf(c1.lanesTotal, c1.oneway))
        // turn:lanes 3칸 (편도) → 3
        val c2 = cand("""{"highway":"primary","maxspeed":"60","turn:lanes":"left|through|through;right"}""")
        assertEquals(3, client.lanesPerDirectionOf(c2.lanesTotal, c2.oneway))
        // lanes 총수는 기존대로 절반
        val c3 = cand("""{"highway":"primary","maxspeed":"60","lanes":"6"}""")
        assertEquals(3, client.lanesPerDirectionOf(c3.lanesTotal, c3.oneway))
        // 일방통행 lanes:forward=3 → 그대로 3
        val c4 = cand("""{"highway":"primary","maxspeed":"60","oneway":"yes","lanes:forward":"3"}""")
        assertEquals(3, client.lanesPerDirectionOf(c4.lanesTotal, c4.oneway))
    }

    // ── #20 HIGHWAY-GRADE-NEG1-GUARD-01 ─────────────────────────────────────
    @Test
    fun `V084_20 등급 미상 고속도로에서 OSM 50-60 램프 제한을 본선으로 신뢰하지 않는다`() {
        assertTrue(RoadCategory.ungradedHighwayRampLimit(50, -1, true))
        assertTrue(RoadCategory.ungradedHighwayRampLimit(60, -1, true))
        assertFalse(RoadCategory.ungradedHighwayRampLimit(80, -1, true))
        assertFalse(RoadCategory.ungradedHighwayRampLimit(50, -1, false))
        val r = SpeedLimitResolver()
        // 등급 -1 + 고속 도로명 + OSM/TMAP 50 → 50 채택 안 함
        assertNotEquals(50, r.resolve(SpeedLimitInputs(tmapRoadCategory = -1, highwayRoadClass = true, osmLimitKmh = 50, tmapLimitKmh = 60)).limitKmh)
        // 공식 CSV 값이 있으면 공식 우선
        assertEquals(110, r.resolve(SpeedLimitInputs(tmapRoadCategory = -1, highwayRoadClass = true, osmLimitKmh = 50, officialHighwayLimitKmh = 110)).limitKmh)
        // 일반도로(고속 문맥 아님)는 그대로
        assertEquals(50, r.resolve(SpeedLimitInputs(tmapRoadCategory = -1, highwayRoadClass = false, osmLimitKmh = 50)).limitKmh)
    }

    // ── #21 MAP-POI-TOKEN-PRECISION-01 ──────────────────────────────────────
    @Test
    fun `V084_21 POI 광범위 토큰 오분류와 hospital 교정-미사용 thin 정리`() {
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("", "대교사거리"))
        assertEquals(MapPoiIconPolicy.LANDMARK, MapPoiIconPolicy.category("", "인천대교"))
        assertEquals(MapPoiIconPolicy.LANDMARK, MapPoiIconPolicy.category("", "경복궁"))
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("", "별빛마을"))
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("", "타운하우스"))
        // v0.87 (MAP-SCHOOL-ICONS-LABELS-01): 병원=십자가, 경찰서=경찰모로 분리
        assertEquals(MapPoiIconPolicy.HOSPITAL, MapPoiIconPolicy.category("hospital", "가천대길병원"))
        assertEquals(MapPoiIconPolicy.POLICE, MapPoiIconPolicy.category("police", "서부경찰서"))
        assertEquals(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.category("station", "부평역"))
        assertEquals(MapPoiIconPolicy.LANDMARK, MapPoiIconPolicy.category("famous", "인천타워"))
        assertTrue(MapPoiIconPolicy::class.java.declaredMethods.none { it.name == "thin" })
    }

    // ── #22 IMU-FUSION-DRIVING-01 ───────────────────────────────────────────
    @Test
    fun `V084_22 주행 중에도 가속도-자이로 융합을 유지하고 reset 하지 않는다`() {
        val fn = svc.substringAfter("private fun refreshSensorsOnDemand()").substringBefore("/**\n     * v3.4: 도보 방위")
        assertTrue(fn.contains("stopRotationVectorOnly()"))
        assertTrue(fn.contains("private fun stopRotationVectorOnly()"))
        assertTrue(fn.contains("val guidanceActive = navigationManager?.isNavigating == true || isDemoRunning()"))
        assertTrue(fn.contains("if (walking || slow || guidanceActive)"))
        assertTrue(fn.contains("startFusionSensors(sm)"))
        // 회전벡터만 해지하는 함수는 sensorFusion.reset() 을 부르지 않는다
        val only = svc.substringAfter("private fun stopRotationVectorOnly()").substringBefore("/**\n     * v3.4: 도보 방위")
        assertFalse(only.contains("sensorFusion.reset()"))
    }

    // ── #23 TILE-LRU-KEY-SIZE-01 ────────────────────────────────────────────
    @Test
    fun `V084_23 타일 LRU 는 공급자 키-바이트 상한-키 변경 무효화를 쓴다`() {
        assertTrue(svc.contains("private val TILE_LRU_MAX_BYTES = 8 * 1024 * 1024"))
        assertTrue(svc.contains("override fun sizeOf(key: String, value: String): Int = value.length"))
        assertTrue(svc.contains("private fun tileCacheKey(provider: String, z: Int, x: Int, y: Int): String = \"\$provider|\$z/\$x/\$y\""))
        assertTrue(svc.contains("tileBase64Cache.evictAll()"))
        assertTrue(svc.contains("val naverKey = tileCacheKey(\"naver\", z, x, y)"))
        assertTrue(svc.contains("val freeKey = tileCacheKey(\"free\", z, x, y)"))
        assertTrue(svc.contains("val sig = if (it.hasNaver) \"naver:\${it.naverClientId.hashCode()}\" else \"free\""))
    }

    // ── #25 DEMO-LANE-OFFSET-01 ─────────────────────────────────────────────
    @Test
    fun `V084_25 모의주행도 차선 절단 offset 을 싣는다`() {
        assertTrue(demo.contains("private fun demoLaneWindow(leg: RouteLeg): LaneGuidePolicy.CellWindow"))
        // v0.89 (#1): 원본 차선 방향 유지 함수로 교체
        assertTrue(demo.contains("else LaneGuidePolicy.laneCellsExactWithOffset(step.maneuver, lanes)"))
        // v0.91 (#6): 모의주행에도 사용자 차선 보정 적용
        assertTrue(demo.contains("applyDemoLaneOverride(leg, step, lanes.size, base)"))
        assertTrue(demo.contains("val laneWin = if (mode == TravelMode.DRIVING) demoLaneWindow(leg) else LaneGuidePolicy.CellWindow(emptyList(), 0)"))
        assertTrue(demo.contains("laneTurns = LaneGuidePolicy.encode(laneWin.cells),\n                    laneOffset = laneWin.offset,"))
        assertTrue(demo.contains("val laneOffset: Int = 0,"))
        assertTrue(svc.contains("laneOffset = frame.laneOffset,"))
    }

    // ── #26 DEMO-REVGEOCODE-THROTTLE-01 ─────────────────────────────────────
    @Test
    fun `V084_26 모의주행 역지오코딩은 8초-400m 로 제한한다`() {
        assertTrue(svc.contains("private fun updateAdminLabelAsync(lat: Double, lng: Double, demo: Boolean = false)"))
        val fn = svc.substringAfter("private fun updateAdminLabelAsync(").substringBefore("private fun loadPlaceDetailsAsync")
        assertTrue(fn.contains("if (demo) {\n            if (now - adminLabelAtMs < 8_000L || !moved) return"))
        assertTrue(fn.contains("haversineM(lat, lng, adminLabelLat, adminLabelLng) > (if (demo) 400.0 else 150.0)"))
        assertTrue(svc.contains("player?.highwayGuideAt(frame.elapsedMs), demo = true) else \"\","))
    }

    // ── #27 SPEED-OVERPASS-MIRROR-01 ────────────────────────────────────────
    @Test
    fun `V084_27 속도 조회 Overpass 는 다중 미러를 로테이션한다`() {
        assertTrue(overpass.contains("private val ENDPOINTS = listOf(\n            \"https://overpass-api.de/api/interpreter\",\n            \"https://overpass.kumi.systems/api/interpreter\"\n        )"))
        assertTrue(overpass.contains("val start = ((endpointCursor % n) + n) % n"))
        assertTrue(overpass.contains("endpointCursor = idx"))
        assertTrue(overpass.contains("private fun postOverpassTo(endpoint: String, query: String, timeoutMs: Int): String?"))
    }

    // ── #30 HUD-LANDMARK-BRIDGE-SUBWAY-ICONS-01 ─────────────────────────────
    @Test
    fun `V084_30 지도 POI 아이콘은 지하철-관공서-랜드마크 우선 정렬과 선명한 크기다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("fun poiPriority(lm: com.rokid.hud.shared.protocol.LandmarkItem): Int"))
        assertTrue(view.contains("val ordered = items.sortedBy { poiPriority(it) }"))
        assertTrue(view.contains("for (lm in ordered.take(MAX_LANDMARK_LABELS))"))
        // v0.87: 선 굵기는 눈피로·야간·터널 하한 정책을 거친다(최소 1.5px 유지)
        assertTrue(view.contains("HudReadabilityFloorPolicy.strokePx(1.5f"))
        // 교량 그림·지하철 아이콘은 실제 좌표 기준(투영 좌표)
        assertTrue(view.contains("private fun drawTripleBridgeGraphic(canvas: Canvas, w: Float, h: Float)"))
        assertTrue(view.contains("drawPoiGlyphSmall(canvas, sx, sy, poiCat)"))
    }
}
