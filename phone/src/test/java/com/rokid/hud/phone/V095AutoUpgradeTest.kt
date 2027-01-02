package com.rokid.hud.phone

import com.rokid.hud.shared.guide.RightPovPolicy
import com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.95 (versionCode 101) 전국 감사 14건 테스트 — 폰 배선 + 순수 정책 + 전국 회귀 시나리오 N01~N18.
 *  #1/#7 지난 IC·경유지 필터 · #2/#11 도착 종료 · #3 출구/방면 명칭 · #4/#8/#9/#10 지하차도 옆길·고가 아래길
 *  #5/#14 차선 강조·노면 목적지 · #6 개인 API 키 안내·ODsay 우선 · #12 도시고속 명단 · #13 표지판 약칭
 */
class V095AutoUpgradeTest {

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
    private val btAudio by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText() }
    private val v53 by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/V53HighwayGuidancePolicy.kt").readText() }
    private val engine by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/RoutingEngine.kt").readText() }
    private val view by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val apiXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText() }

    private fun step(
        instruction: String,
        roadName: String = "",
        guideName: String = "",
        guideText: String = "",
        turnType: Int = 0,
        facilityKind: String = "",
        facilityName: String = ""
    ) = NavigationStep(
        instruction = instruction, maneuver = "straight", distance = 300.0, duration = 20.0,
        locationLat = 37.53, locationLng = 126.73, roadName = roadName, guideName = guideName,
        guideText = guideText, turnType = turnType, facilityKind = facilityKind, facilityName = facilityName
    )

    // ── #1 · #7 : 지난 IC·경유지 필터 배선 ────────────────────────────────────

    @Test
    fun `V095_1 N01 N06 N10 N14 N15 highwayAheads 는 부호 있는 거리로 지난 IC 를 즉시 제외한다`() {
        val fn = nav.substringAfter("fun highwayAheads(lat: Double, lng: Double): List<HighwayAheadItem>")
            .substringBefore("fun updateTransitBoardText")
        assertTrue(fn.contains("val signed = alongRouteSignedDistanceTo(s.locationLat, s.locationLng, straight)"))
        assertTrue(fn.contains("val ahead = aheadOfTravel(lat, lng, s)"))
        assertTrue(fn.contains("AheadDistancePolicy.aheadDistance(signed, straight, ahead) ?: continue"))
        assertFalse("죽은 d<0 필터 제거", fn.contains("if (d < 0.0 || d > HighwaySignboardPolicy.MAX_DIST_M)"))
        // alongRouteDistanceTo 는 이제 부호를 보존(음수 → 0)하고, 지난 판정은 GuidanceTurn.passed 가 가진다
        assertTrue(nav.contains("val signed = alongRouteSignedDistanceTo(turnLat, turnLng, straightM)"))
        assertTrue(nav.contains("return if (signed.isFinite()) signed.coerceAtLeast(0.0) else straightM"))
        assertTrue(nav.contains("data class GuidanceTurn(val index: Int, val step: NavigationStep, val distanceM: Double, val passed: Boolean = false)"))
        assertTrue(nav.contains("passed = signed.isFinite() && signed < -1.5"))
        // 지난 회전이면 고속 안내·구조물·진입 안내·차선 게이트가 꺼진다
        val guide = nav.substringAfter("fun highwayGuideAt(lat: Double, lng: Double): HighwayGuide?")
            .substringBefore("fun upcomingStepTexts")
        assertTrue(guide.contains("if (turn.passed) return null"))
        val entry = nav.substringAfter("fun entryGuidance(lat: Double, lng: Double): EntryGuidance {")
            .substringBefore("fun entryGuidanceFor(")
        assertTrue(entry.contains("if (turn.passed) return EntryGuidance()"))
        val struct = nav.substringAfter("fun structureAt(lat: Double, lng: Double): Pair<StructureKind, String> {")
            .substringBefore("private fun osmStructureAt")
        assertTrue(struct.contains("if (turn.passed) return Pair(StructureKind.NONE, \"\")"))
        // 3경로: 기본 모의주행 demoHighwayAheads 는 앞쪽 세그먼트만 누적한다(지난 항목 되살아남 없음)
        val demoFn = svc.substringAfter("private fun demoHighwayAheads(player: NavigationDemoPlayer?, frame: DemoFrame): String")
            .substringBefore("private fun demoSignBoard")
        assertTrue(demoFn.contains("var acc = frame.distToNextStep.coerceAtLeast(0.0)"))
        assertTrue(demoFn.contains("if (i > idx) acc += s.distStartM.coerceAtLeast(0.0)"))
    }

    @Test
    fun `V095_7 N17 viaPointsLabel 도 같은 부호 보존 필터를 쓴다`() {
        val fn = nav.substringAfter("fun viaPointsLabel(lat: Double, lng: Double): String")
            .substringBefore("fun isCurrentTurnPassed")
        assertTrue(fn.contains("val signed = alongRouteSignedDistanceTo(s.locationLat, s.locationLng, straight)"))
        assertTrue(fn.contains("AheadDistancePolicy.aheadDistance(signed, straight, ahead) ?: continue"))
        assertFalse(fn.contains("if (d < 0.0 || d > com.rokid.hud.shared.guide.IntermediatePointsPolicy.MAX_DIST_M)"))
    }

    // ── #3 : 출구 명칭 현행화 · prev 상속 가드 ─────────────────────────────────

    @Test
    fun `V095_3 N02 N03 N08 V53 prev 방면 상속은 다른 IC 방면일 때 차단된다`() {
        // 다른 IC 를 방면으로 단 직전 문구 — 상속하지 않는다(서인천IC 방면이 부평IC 출구에 섞이지 않는다)
        val prevOther = step(
            instruction = "부평IC 방면으로 왼쪽 방향 — 서인천IC", guideText = "부평IC 방면으로 왼쪽 방향",
            guideName = "서인천IC", roadName = "경인고속도로"
        )
        val cur = step(instruction = "고속도로 출구 — 부평IC", guideText = "고속도로 출구", guideName = "부평IC", roadName = "경인고속도로")
        val g = V53HighwayGuidancePolicy.guideFor(cur, null, prevOther)!!
        assertEquals(HighwayGuideKind.EXIT, g.kind)
        assertEquals("부평IC", g.icName)
        assertEquals("", g.direction)
        // 같은 고속도로의 방면 전환(IC 이름이 방면에 붙지 않음)은 그대로 상속한다
        val prevDir = step(
            instruction = "경인고속도로 서울 방면으로 왼쪽 방향 — 가좌IC", guideText = "경인고속도로 서울 방면으로 왼쪽 방향",
            guideName = "가좌IC", roadName = "인천대로"
        )
        val entry = step(instruction = "고속도로 입구 — 서인천IC", guideText = "고속도로 입구", guideName = "서인천IC", roadName = "경인고속도로")
        val eg = V53HighwayGuidancePolicy.guideFor(entry, null, prevDir)!!
        assertEquals("서울", eg.direction)
        assertEquals("왼쪽", eg.side)
        assertTrue(v53.contains("val dirIc = Regex("))
        assertTrue(v53.contains("val sameIc = dirIc.isBlank() || ic.isBlank() || dirIc.equals(ic.replace(\" \", \"\"), ignoreCase = true)"))
    }

    // ── #8 : OSM 지하차도 옆길 ENTER 오분류 · 비-TMAP 문구 ─────────────────

    @Test
    fun `V095_8 N13 지하차도 축 위에 있을 때만 ENTER 이고 옆길은 좌우로 나뉜다`() {
        // 남→북 지하차도 (37.5369 → 37.5390, 경도 126.7342)
        val cand = UnderpassDirectionGuardPolicy.Candidate(
            name = "계양지하차도", nearLat = 37.5372, nearLng = 126.7342, distM = 20.0,
            bearingDeg = 0.0, p1Lat = 37.5369, p1Lng = 126.7342, p2Lat = 37.5390, p2Lng = 126.7342,
            oneway = false
        )
        // 차로 위(측방 0m)에서 북쪽 진행 → ENTER
        assertEquals(UnderpassState.ENTER, UnderpassApproachPolicy.classify(37.5372, 126.7342, 0.0, cand))
        // 동쪽 12m 옆 지상도로를 북쪽 진행 → 지하차도는 왼쪽 → SIDE_LEFT (예전엔 정면 근접이라 ENTER 오분류)
        val lng12m = 126.7342 + 12.0 / (111_320.0 * kotlin.math.cos(Math.toRadians(37.5372)))
        assertEquals(UnderpassState.SIDE_LEFT, UnderpassApproachPolicy.classify(37.5372, lng12m, 0.0, cand))
        // 서쪽 12m 옆 지상도로를 북쪽 진행 → 지하차도는 오른쪽 → SIDE
        val lngWest = 126.7342 - 12.0 / (111_320.0 * kotlin.math.cos(Math.toRadians(37.5372)))
        assertEquals(UnderpassState.SIDE, UnderpassApproachPolicy.classify(37.5372, lngWest, 0.0, cand))
        // 축과 직각(동쪽 진행)으로 접근 → ENTER 로 단정하지 않는다
        assertNotEquals(UnderpassState.ENTER, UnderpassApproachPolicy.classify(37.5372, lngWest, 90.0, cand))
        // 진행 방위를 모르면 옆길로만 폴백
        assertNotEquals(UnderpassState.ENTER, UnderpassApproachPolicy.classify(37.5372, lngWest, Double.NaN, cand))
    }

    @Test
    fun `V095_8 N13 비-TMAP 문구는 지하차도 낱말만으로 진입을 단정하지 않는다`() {
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.fromText("지하차도 — 문학지하차도"))
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.fromText("지하차도 진입 — 서인천"))
        assertEquals(UnderpassState.SIDE, UnderpassClassifier.fromText("지하차도옆 — 문학지하차도"))
        assertEquals(UnderpassState.SIDE, UnderpassClassifier.fromText("우회전 — 장제로 지하차도 옆"))
        // v0.95: 지하차도라는 낱말이 스친 일반 안내문은 NONE
        assertEquals(UnderpassState.NONE, UnderpassClassifier.fromText("좌회전 — 문학지하차도"))
        assertEquals(UnderpassState.NONE, UnderpassClassifier.fromText("직진 — 장제로"))
        // 시설물이 실제 지하 구간이면 classifyStep 이 ENTER
        val facility = step(instruction = "직진 — 장제로", facilityKind = "underpass")
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.classifyStep(facility))
        // OSM 분류기는 NavigationManager 배선에 연결돼 있다
        assertTrue(nav.contains("underpass = UnderpassApproachPolicy.classify(lat, lng, bearing, pick)"))
    }

    // ── #9 : 안경 옆길·아래길 POV 렌더 ────────────────────────────────────────

    @Test
    fun `V095_9 N12 N13 HudView 가 지하차도 옆길과 고가 아래길 POV 를 그린다`() {
        assertTrue(view.contains("private fun drawPovUnderpassSide(canvas: Canvas, r: FloatArray, side: Int)"))
        assertTrue(view.contains("private fun drawPovOverpassBelow(canvas: Canvas, r: FloatArray)"))
        assertTrue(view.contains("com.rokid.hud.shared.guide.RightPovPolicy.KIND_UNDERPASS_SIDE -> drawPovUnderpassSide(canvas, r, pov.side)"))
        assertTrue(view.contains("com.rokid.hud.shared.guide.RightPovPolicy.KIND_OVERPASS_BELOW -> drawPovOverpassBelow(canvas, r)"))
        // 옆길 POV: 아치·진입 화살표는 흐리게(dim), 옆길 화살표만 밝게(hudBrightGreen)
        val fn = view.substringAfter("private fun drawPovUnderpassSide(").substringBefore("private fun drawPovOverpassBelow(")
        assertTrue(fn.contains("povPaint(hudGreen, 120, b.sz(2.4f))"))
        // v0.99 (#11): 아치 안 진행 화살표 제거 — 중앙에서 수직 상승해 곡선으로 옆길로 빠지는 단일 베지어
        assertFalse(fn.contains("povFilledArrow(canvas, listOf(b.p(68f, 80f), b.p(68f, 40f))"))
        assertTrue(fn.contains("underpassSideArrowPts(side = 1, lw = 172f, lh = 89f"))
        // v0.99 (#11): 지하차도 아치 안 진행 화살표는 완전히 제거됐다(비진행은 흐린 아치 실루엣만)
        assertFalse(fn.contains("b.p(68f, 80f), b.p(68f, 40f)"))
        // 우측 칸 POV 는 지난 회전(turnCleared)이면 출구 연속 회전을 띄우지 않는다
        assertTrue(view.contains("exitStepPassed = state.turnCleared"))
    }

    // ── #10 : fromRoute 구조 분류 parity ─────────────────────────────────────

    @Test
    fun `V095_10 N12 N13 fromRoute 고가 옆길 124 는 overpass_side 로 유지된다`() {
        // turnType 124(고가도로옆) — 예전처럼 지하차도 분류기로 판정하지 않는다
        val overpassSide = DemoStructureParityPolicy.fields(step("고가 옆길", turnType = 124, facilityKind = "overpass"))
        assertEquals("overpass_side", overpassSide.structureKind)
        val overpass = DemoStructureParityPolicy.fields(step("고가도로 진입", turnType = 120, facilityKind = "overpass"))
        assertEquals("overpass", overpass.structureKind)
        val tunnel = DemoStructureParityPolicy.fields(step("원이시루 터널", facilityKind = "tunnel", facilityName = "원이시루 터널"))
        assertEquals("tunnel", tunnel.structureKind)
        assertEquals("원이시루 터널", tunnel.structureName)
        // 지하차도 옆길(turnType 123)은 기본 우측, OSM 지하차도가 왼쪽에 있으면 side_left 로 보정된다
        val side = DemoStructureParityPolicy.fields(step("지하차도옆", turnType = 123))
        assertEquals("side", side.underpass)
        val featureLeft = RoadFeature(underpassBearingDeg = 270.0)
        val corrected = DemoStructureParityPolicy.fields(step("지하차도옆", turnType = 123), travelBearingDeg = 0.0, feature = featureLeft)
        assertEquals("side_left", corrected.underpass)
        // 실주행과 같은 StructureAdvancePolicy SSOT 를 쓴다
        assertTrue(demo.contains("DemoStructureParityPolicy.fields(leg.next, landingBearing, landingFeature)"))
    }

    // ── #2 · #11 : 도착 종료 정책 ─────────────────────────────────────────────

    @Test
    fun `V095_2 V095_11 N18 자동종료 ON 일 때만 실주행 도착에서 폰·안경을 종료한다`() {
        // ① 모의주행 도착은 앱을 닫지 않는다(v0.87 의도 유지)
        val finishedBlock = svc.substringAfter("if (frame.finished) {").substringBefore("demoHandler.postDelayed(this, DEMO_TICK_MS)")
        assertFalse(finishedBlock.contains("startArrivalExitSequence"))
        assertFalse(finishedBlock.contains("scheduleDemoArrivalExit"))
        assertTrue(finishedBlock.contains("announceGuidance(GuidanceVoice.ARRIVAL_END_TEXT)"))
        // ② 자동종료 스위치 OFF 면 종료하지 않고 안내만 조용히 멈춘다
        val exec = svc.substringAfter("private fun executeArrivalImmediateExit(session: Int) {")
            .substringBefore("// ── v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착 후")
        assertTrue(exec.contains("if (!autoExitSettingOn()) {"))
        assertTrue(exec.contains("stopNavigation(announce = false)"))
        assertTrue(exec.contains("return"))
        // ③ ON 이면 ack/유예를 shouldCloseSocket 으로 게이트해 소켓을 닫는다
        assertTrue(svc.contains("ArrivalExitTimingPolicy.shouldCloseSocket(arrivalExitAckReceived, elapsed)"))
        assertTrue(svc.contains("mainHandler.postDelayed(arrivalExitCloseCheckRunnable, ArrivalExitTimingPolicy.stopGraceMs())"))
        // ④ 어떤 콜백도 오지 않을 때의 강제 타임아웃 폴백
        assertTrue(svc.contains("mainHandler.postDelayed(arrivalExitHardTimeoutRunnable, ArrivalExitTimingPolicy.HARD_TIMEOUT_MS)"))
        assertTrue(ArrivalExitTimingPolicy.shouldForceFinish(pending = true, elapsedSinceStartMs = ArrivalExitTimingPolicy.HARD_TIMEOUT_MS))
        assertFalse(ArrivalExitTimingPolicy.shouldForceFinish(pending = false, elapsedSinceStartMs = ArrivalExitTimingPolicy.HARD_TIMEOUT_MS))
        assertTrue(ArrivalExitTimingPolicy.shouldCloseSocket(ackReceived = true, elapsedSinceFlushMs = 0L))
        assertFalse(ArrivalExitTimingPolicy.shouldCloseSocket(ackReceived = false, elapsedSinceFlushMs = 399L))
        assertTrue(ArrivalExitTimingPolicy.shouldCloseSocket(ackReceived = false, elapsedSinceFlushMs = 400L))
        // ⑤ TTS `guidance_notice_` 접두사만으로 종료 문구 완료 오판하지 않는다
        assertTrue(btAudio.contains("fun speakArrivalEndNotice(text: String, appendAfterCurrent: Boolean = true)"))
        assertTrue(btAudio.contains("ArrivalExitTimingPolicy.ARRIVAL_END_UTTERANCE_PREFIX + System.currentTimeMillis()"))
        assertTrue(main.contains("btAudioRouter.speakArrivalEndNotice(text, appendAfterCurrent = true)"))
        assertTrue(ArrivalExitTimingPolicy.isArrivalEndUtterance("guidance_notice_arrival_end_1"))
        assertFalse(ArrivalExitTimingPolicy.isArrivalEndUtterance("guidance_notice_1"))
        assertFalse(ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(true, false, "guidance_notice_1"))
        assertTrue(ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(true, false, "guidance_notice_arrival_end_1"))
        // ⑥ 도착 확정 즉시 재탐색·스텝 진행을 잠근다
        assertTrue(nav.contains("arrivalLocked = true"))
        assertTrue(nav.contains("if (arrivalLocked) return"))
    }

    @Test
    fun `V095_11 N18 정밀 1m 반경은 핀이 도로 위일 때만, 도로 밖 핀은 8~15m 입구 반경으로 폴백한다`() {
        // 정확도 2m·일반 목적지·핀 도로 위 → 종전 1m 정밀 반경 유지
        assertEquals(1.0, ArrivalEntrancePolicy.effectiveEntranceRadiusM(2.0, isHomeWork = false, pinOffRoadM = 0.0), 1e-9)
        assertEquals(1.0, ArrivalEntrancePolicy.entranceRadiusM(2.0, false), 1e-9)
        // 정확도 2m 라도 핀이 도로에서 12m 떨어져 있으면 입구 반경 8m 폴백(도착 미확정 방지)
        assertEquals(8.0, ArrivalEntrancePolicy.effectiveEntranceRadiusM(2.0, isHomeWork = false, pinOffRoadM = 12.0), 1e-9)
        // 도로 밖 핀은 경로 끝 반경도 12m → 8m 폴백으로 넓어진다
        assertEquals(ArrivalGatePolicy.ROUTE_END_DEFAULT_M, ArrivalEntrancePolicy.effectiveRouteEndRadiusM(2.0, false, 0.0), 1e-9)
        assertEquals(8.0, ArrivalEntrancePolicy.effectiveRouteEndRadiusM(2.0, false, 12.0), 1e-9)
        assertTrue(ArrivalEntrancePolicy.remainingRouteOk(6.0, 2.0, false, pinOffRoadM = 12.0))
        assertTrue(ArrivalEntrancePolicy.remainingRouteOk(6.0, 2.0, false, pinOffRoadM = 0.0))
        // 집·회사는 기존 30m 유지
        assertEquals(30.0, ArrivalEntrancePolicy.effectiveEntranceRadiusM(2.0, isHomeWork = true, pinOffRoadM = 12.0), 1e-9)
    }

    // ── #12 : 도시고속도로 명단 전국화 ────────────────────────────────────────

    @Test
    fun `V095_12 N12 부산 번영로 등 전국 도시고속을 HIGHWAY 로 분류한다`() {
        for (n in listOf("부산 번영로", "관문대로", "동서고가로", "대구 신천대로", "앞산순환로", "강남순환로", "분당수서로", "갑천도시고속도로")) {
            assertTrue("$n 도시고속 명단", CityExpresswayNames.contains(n))
        }
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("번영로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("신천대로"))
        assertTrue(V53HighwayGuidancePolicy.isHighwayName("부산 번영로"))
        // 기존 수도권 명단 유지
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("올림픽대로"))
    }

    // ── #14 : laneDestinations 3경로 배선 ────────────────────────────────────

    @Test
    fun `V095_14 laneDestinations 는 3경로 모두 실제 OSM 캐시에서 채운다`() {
        assertTrue(nav.contains("fun laneDestinationsAt(lat: Double, lng: Double): String"))
        assertTrue(nav.contains("com.rokid.hud.shared.guide.LaneDestinationPolicy.encode(info.destinationLanesRaw, offset)"))
        // 실주행·리싱크 빌더
        assertTrue(svc.contains("laneDestinations = if (driving && hasFix) nav?.laneDestinationsAt(lat, lng).orEmpty() else \"\""))
        assertTrue(svc.contains("laneDestinations = if (driving) navigationManager?.laneDestinationsAt(outLat, outLng).orEmpty() else \"\""))
        // 모의주행(기본·fromRoute) 빌더
        assertTrue(svc.contains("laneDestinations = if (demoDriving) com.rokid.hud.shared.guide.LaneDestinationPolicy.encode("))
        assertTrue(svc.contains("turn?.let { TurnLandmarkClient.cached(it.latitude, it.longitude)?.destinationLanesRaw }, frame.laneOffset"))
        // 하드코딩 `laneDestinations = ""` 3곳 제거
        assertFalse("laneDestinations 하드코딩 잔존", svc.contains("laneDestinations = \"\","))
    }

    // ── #6 : 개인 API 키 안내 · ODsay 우선 · 무키 검증 ─────────────────────────

    @Test
    fun `V095_6 공유 앱 개인 API 키 안내와 ODsay 우선 순서`() {
        assertEquals("공유 앱에는 제작자 키가 포함되지 않으며, 본인 무료 API 키를 입력해야 동작합니다.", PersonalApiKeyNoticePolicy.NOTICE_TEXT)
        assertTrue(PersonalApiKeyNoticePolicy.shouldShowNotice(hasAnyKey = false))
        assertFalse(PersonalApiKeyNoticePolicy.shouldShowNotice(hasAnyKey = true))
        assertTrue(PersonalApiKeyNoticePolicy.shouldShowFirstRun(hasAnyKey = false, alreadyShown = false))
        assertFalse(PersonalApiKeyNoticePolicy.shouldShowFirstRun(hasAnyKey = false, alreadyShown = true))
        // 키가 없으면 크래시 없이 안내 — RouteApiKeys 기본값
        assertFalse(RouteApiKeys().hasAnyRouteKey)
        assertTrue(RouteApiKeys(odsayKey = "k").hasAnyRouteKey)
        // 설정 화면 배너 + 첫 실행 안내 배선
        assertTrue(apiXml.contains("android:id=\"@+id/tvPersonalKeyNotice\""))
        assertTrue(apiXml.contains(PersonalApiKeyNoticePolicy.NOTICE_TEXT))
        assertTrue(main.contains("PersonalApiKeyNoticePolicy.shouldShowNotice(RouteApiSettings.load(this).hasAnyRouteKey)"))
        assertTrue(main.contains("maybeShowPersonalApiKeyNoticeOnce()"))
        assertTrue(main.contains("PersonalApiKeyNoticePolicy.shouldShowFirstRun(hasKey, already)"))
        // ODsay(일 1,000건)를 SK TMAP 대중교통(일 10건)보다 먼저 부른다
        assertEquals(
            listOf(RoutingProvider.ODSAY, RoutingProvider.TMAP, RoutingProvider.GOOGLE),
            TransitRouteSearchPolicy.engineOrder(RoutingProvider.AUTO, hasTmap = true, hasOdsay = true, hasGoogle = true, searchPathType = 0)
        )
        val transitBlock = engine.substringAfter("TravelMode.TRANSIT -> {").substringBefore("var lastError")
        assertTrue(transitBlock.indexOf("if (keys.hasOdsay) addOdsay()") in 0 until transitBlock.indexOf("if (keys.hasTmap) addTmap()"))
        assertTrue(engine.contains("일 10건 한도"))
        // 무키 검증 스크립트 준비
        val script = repoFile("tools/verify_shared_no_keys.sh")
        assertTrue(script.readText().contains("RESULT: 무키 검증 통과"))
    }
}
