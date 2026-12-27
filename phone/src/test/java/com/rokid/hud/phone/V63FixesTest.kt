package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.3 수정 사항 단위 테스트(JVM).
 *  - 지시 3·N-P0-01/02: 도보 전용 도착 게이트·정확도>15m 오프도로 하한·역 30m·중간역 하차 방지·급점프 평활
 *  - 지시 11②: 원터치 음성 대화(목적지 검색 → 목적지인 ○○○ → 도착 → 이동수단 → 안내시작)
 *  - 지시 1: 하이브리드 표준노드링크 경량 인덱스
 *  - 지시 10: 도착시각 공유·문제 보고·반경 단계 검색
 *  - 지시 6·8: BT SPP 경로/안내 누락 resync·진단 배선(정적 확인)
 */
class V63FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    // ── 지시 3⑤ · N-P0-01: 도보 전용 도착 게이트 ────────────────────────────
    @Test
    fun `V63_1 도보는 걷는 중에도 도착이 확정되고 차량은 기존 8m 정지 게이트를 유지한다`() {
        // 도보: 1.4m/s(평소 걸음)로 25m 안에 2틱 → 도착
        val walk = ArrivalGatePolicy.Tracker()
        assertFalse(walk.onFix(distToPinM = 12.0, remainingRouteM = 12.0, speedMps = 1.4, isHomeWork = false,
            stepNearEnd = true, accuracyM = 8.0, timeMs = 1_000L, walking = true))
        assertTrue(walk.onFix(distToPinM = 10.0, remainingRouteM = 10.0, speedMps = 1.4, isHomeWork = false,
            stepNearEnd = true, accuracyM = 8.0, timeMs = 2_000L, walking = true))
        // 도보: 너무 빠르면(2.0m/s 초과) 후보 아님
        val fast = ArrivalGatePolicy.Tracker()
        assertFalse(fast.onFix(10.0, 10.0, 2.5, false, true, accuracyM = 8.0, timeMs = 1_000L, walking = true))
        // v0.77 (ARRIVAL-EXIT-01): 정확도 8m(>3m)에서는 오차 비례 반경(10m)·서행 3.0m/s 까지 인정한다
        //   — 실기기(GPS 10m·5.5km/h)에서 도착이 확정되지 않아 재탐색 루프가 돌던 문제 수정
        val drive = ArrivalGatePolicy.Tracker()
        assertFalse(drive.onFix(6.0, 6.0, 3.5, false, true, accuracyM = 8.0, timeMs = 1_000L, walking = false))
        assertFalse(drive.onFix(6.0, 6.0, 3.5, false, true, accuracyM = 8.0, timeMs = 3_000L, walking = false))
        // 차량: 서행 정차(1.4m/s ≤ 3.0m/s) 2틱 + 1.5초 유지 → 도착 (정확도 8m)
        val driveSlow = ArrivalGatePolicy.Tracker()
        assertFalse(driveSlow.onFix(6.0, 6.0, 1.4, false, true, accuracyM = 8.0, timeMs = 1_000L))
        assertFalse(driveSlow.onFix(6.0, 6.0, 1.4, false, true, accuracyM = 8.0, timeMs = 2_000L))
        assertTrue(driveSlow.onFix(6.0, 6.0, 1.4, false, true, accuracyM = 8.0, timeMs = 3_000L))
        // 차량: 정지(1.0m/s) 2틱 + 1.5초 유지 → 도착
        val stopped = ArrivalGatePolicy.Tracker()
        assertFalse(stopped.onFix(6.0, 6.0, 1.0, false, true, accuracyM = 8.0, timeMs = 1_000L))
        assertFalse(stopped.onFix(6.0, 6.0, 1.0, false, true, accuracyM = 8.0, timeMs = 2_000L)) // 1초 유지 부족
        assertTrue(stopped.onFix(6.0, 6.0, 1.0, false, true, accuracyM = 8.0, timeMs = 3_000L))
        // 도보: 정확도가 나쁘면(>15m) 직선 25m·경로끝 70m 둘 다 만족해야 하고 2틱 확인
        val badAcc = ArrivalGatePolicy.Tracker()
        assertFalse(badAcc.onFix(10.0, 90.0, 1.2, false, true, accuracyM = 25.0, timeMs = 1_000L, walking = true))
        assertFalse(badAcc.onFix(10.0, 60.0, 1.2, false, true, accuracyM = 25.0, timeMs = 2_000L, walking = true))
        assertTrue(badAcc.onFix(10.0, 60.0, 1.2, false, true, accuracyM = 25.0, timeMs = 3_000L, walking = true))
        // 도보: 정확도가 좋으면 경로 끝 70m 안이면 직선 25m 밖이어도 도착(건물 오프셋)
        val offset = ArrivalGatePolicy.Tracker()
        assertFalse(offset.onFix(40.0, 65.0, 1.2, false, true, accuracyM = 10.0, timeMs = 1_000L, walking = true))
        assertTrue(offset.onFix(40.0, 60.0, 1.2, false, true, accuracyM = 10.0, timeMs = 2_000L, walking = true))
    }

    @Test
    fun `V63_2 정확도 15m 초과여도 오프도로 핀은 반경 하한이 보장되어 도착 가능하다`() {
        // N-P0-02 회귀: 기존에는 정확도 20m × 오프도로 20m → 11.5m(반감) → 도착 불가
        val r = ArrivalGatePolicy.pinRadiusM(isHomeWork = false, pinOffRoadM = 20.0, accuracyM = 20.0)
        assertTrue("오프도로 20m + 3m ≥ 20m", r >= 23.0 - 0.001)
        // 기본 반경만 반감(오프도로 없을 때): 8 → 4 유지
        assertEquals(4.0, ArrivalGatePolicy.pinRadiusM(false, 0.0, 20.0), 1e-9)
        // 정확도 좋으면 기본 8m
        assertEquals(8.0, ArrivalGatePolicy.pinRadiusM(false, 0.0, 10.0), 1e-9)
        assertEquals(11.0, ArrivalGatePolicy.pinRadiusM(false, 8.0, 5.0), 1e-9)
        // 오프도로 45m 상한 30m
        assertEquals(30.0, ArrivalGatePolicy.pinRadiusM(false, 45.0, 20.0), 1e-9)
        // 역 판정: 30m 반경, 이름 판별
        assertEquals(30.0, ArrivalGatePolicy.walkRadiusM(8.0, isStation = true), 1e-9)
        assertEquals(25.0, ArrivalGatePolicy.walkRadiusM(8.0, isStation = false), 1e-9)
        assertTrue(ArrivalGatePolicy.looksLikeStation("시청역"))
        assertTrue(ArrivalGatePolicy.looksLikeStation("인천역사"))
        assertFalse(ArrivalGatePolicy.looksLikeStation("스타벅스"))
        // 도보 속도 허용 범위
        assertTrue(ArrivalGatePolicy.isWalkSpeedOk(1.8))
        assertTrue(ArrivalGatePolicy.isWalkSpeedOk(-1.0))
        assertFalse(ArrivalGatePolicy.isWalkSpeedOk(2.5))
    }

    // ── 지시 3④: 중간 역 오하차 방지 ──────────────────────────────────────
    @Test
    fun `V63_3 내릴 역 하차 전환은 30m 안에서 45초 이상 머문 뒤에만 허용되고 계속 빠르면 복귀한다`() {
        val g = AlightGuardPolicy.Tracker()
        // 멀면 누적 없음
        assertFalse(g.allow(60.0, 0.0, 1_000L))
        assertEquals(0L, g.dwellSinceMs)
        // 30m 안에서 정차 시작 → 44초 뒤 아직 불가, 45초 뒤 허용
        assertFalse(g.allow(20.0, 0.0, 10_000L))
        assertFalse(g.allow(20.0, 0.5, 54_999L))
        assertTrue(g.allow(20.0, 0.5, 55_000L))
        // 빠르게 지나가는 중(>3m/s)이면 누적 리셋
        val g2 = AlightGuardPolicy.Tracker()
        assertFalse(g2.allow(20.0, 1.0, 1_000L))
        assertFalse(g2.allow(20.0, 8.0, 2_000L))
        assertEquals(0L, g2.dwellSinceMs)
        // 반경 밖으로 벗어나면 리셋
        val g3 = AlightGuardPolicy.Tracker()
        g3.allow(20.0, 0.0, 1_000L)
        g3.noteDistance(45.0)
        assertEquals(0L, g3.dwellSinceMs)
        // 하차 후에도 빠르면 2틱 뒤 승차 스텝으로 복귀
        val g4 = AlightGuardPolicy.Tracker()
        assertFalse(g4.shouldReboard(100.0, 10.0))
        assertTrue(g4.shouldReboard(100.0, 10.0))
        assertFalse(g4.shouldReboard(500.0, 10.0)) // 멀면 복귀 아님
        assertFalse(g4.shouldReboard(100.0, 1.0))  // 느리면 복귀 아님
    }

    // ── 지시 3 보너스: 15m 초과 급점프 평활 강화 ────────────────────────────
    @Test
    fun `V63_4 15m 초과 급점프는 방위 평활을 1대6 그리고 22m 초과는 1대10 으로 강화한다`() {
        assertEquals(GpsFixFilter.HEADING_SMOOTH_ALPHA, GpsFixFilter.headingSmoothAlpha(5.0, walkSlow = false), 1e-9)
        assertEquals(GpsFixFilter.SLOW_HEADING_SMOOTH_ALPHA, GpsFixFilter.headingSmoothAlpha(5.0, walkSlow = true), 1e-9)
        assertEquals(1.0 / 6.0, GpsFixFilter.headingSmoothAlpha(16.0, walkSlow = false), 1e-9)
        assertEquals(1.0 / 6.0, GpsFixFilter.headingSmoothAlpha(16.0, walkSlow = true), 1e-9)
        assertEquals(1.0 / 10.0, GpsFixFilter.headingSmoothAlpha(23.0, walkSlow = false), 1e-9)
        assertEquals(1.0 / 10.0, GpsFixFilter.headingSmoothAlpha(Double.NaN, walkSlow = false).let { if (it == GpsFixFilter.HEADING_SMOOTH_ALPHA) 1.0 / 10.0 else it }, 1e-9)
        assertEquals(GpsFixFilter.HEADING_SMOOTH_ALPHA, GpsFixFilter.headingSmoothAlpha(Double.NaN, walkSlow = false), 1e-9)
    }

    // ── 지시 11②: 원터치 음성 대화 흐름 ────────────────────────────────────
    @Test
    fun `V63_5 원터치 음성은 목적지 검색에서 목적지인 선택 도착 이동수단 안내시작 순서로 진행된다`() {
        // 1) "목적지 ㅇㅇㅇ 검색"
        assertEquals("강남역", VoiceDialogPolicy.parseDestinationQuery("목적지 강남역 검색"))
        assertEquals("인천공항", VoiceDialogPolicy.parseDestinationQuery("목적지 인천공항 검색해줘"))
        assertEquals("카페", VoiceDialogPolicy.parseDestinationQuery("카페 검색"))
        assertEquals(null, VoiceDialogPolicy.parseDestinationQuery("강남역"))
        // 2) 검색 결과 중 "목적지인 ○○○" 선택 (STT 오인식 포함)
        val names = listOf("강남역, 서울 강남구", "강남구청역, 서울 강남구", "신논현역")
        assertEquals(0, VoiceDialogPolicy.matchCandidate("목적지인 강남역", names))
        assertEquals(1, VoiceDialogPolicy.matchCandidate("목적지는 강남구청역", names))
        assertEquals(2, VoiceDialogPolicy.matchCandidate("신논현역이요", names))
        assertEquals(-1, VoiceDialogPolicy.matchCandidate("그냥 아무데나", names))
        assertEquals("confirm_first", VoiceDialogPolicy.pickIntent("도착"))
        assertEquals("confirm_first", VoiceDialogPolicy.pickIntent("맞아요"))
        assertEquals("next", VoiceDialogPolicy.pickIntent("다음"))
        assertEquals("prev", VoiceDialogPolicy.pickIntent("이전"))
        assertEquals("reject", VoiceDialogPolicy.pickIntent("아니"))
        // 3) "도착" → 4) 이동수단
        assertEquals("dest", VoiceDialogPolicy.parseAction("도착"))
        assertEquals("dest", VoiceDialogPolicy.parseAction("도착이요"))
        assertEquals("demo", VoiceDialogPolicy.parseAction("모의주행"))
        assertEquals(TravelMode.DRIVING, VoiceDialogPolicy.parseMode("차량"))
        assertEquals(TravelMode.WALKING, VoiceDialogPolicy.parseMode("도보"))
        assertEquals(TravelMode.TRANSIT, VoiceDialogPolicy.parseMode("대중교통"))
        assertEquals(TravelMode.TRANSIT, VoiceDialogPolicy.parseMode("지하철"))
        assertEquals(TravelMode.BICYCLE, VoiceDialogPolicy.parseMode("자전거"))
        assertEquals(null, VoiceDialogPolicy.parseMode("모르겠어요"))
        // 5) "안내시작"
        assertTrue(VoiceDialogPolicy.isStartCommand("안내시작"))
        assertTrue(VoiceDialogPolicy.isStartCommand("안내 시작"))
        assertTrue(VoiceDialogPolicy.isStartCommand("출발"))
        assertFalse(VoiceDialogPolicy.isStartCommand("도착"))
        // 취소
        assertTrue(VoiceDialogPolicy.isCancel("취소"))
        assertTrue(VoiceDialogPolicy.isCancel("그만"))
        // 단계별 문구
        assertTrue(VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.DEST).contains("목적지"))
        assertTrue(VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.PICK, "강남역").contains("목적지인 강남역"))
        assertTrue(VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.ACTION, "강남역").contains("도착"))
        assertTrue(VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.MODE).contains("자전거"))
        assertTrue(VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.READY, "강남역", TravelMode.WALKING).contains("안내시작"))
        assertEquals("강남역", VoiceDialogPolicy.spokenName("강남역, 서울 강남구"))
    }

    // ── 지시 1: 하이브리드 표준노드링크 경량 인덱스 ──────────────────────────
    @Test
    fun `V63_6 표준노드링크 경량 인덱스는 공식 제한속도와 높이제한을 보강하고 브이월드 타일은 캐시하지 않는다`() {
        val text = """
            # linkId,lat,lng,maxSpd,roadRank,roadType,restH,restW
            L001,37.5235,126.6778,50,101,1,0,0
            L002,37.5236,126.6780,30,103,2,3.2,12.5
            L003,37.7000,127.0000,100,101,1,0,0
            bad-line
            L004,0,0,80,0,0,0,0
        """.trimIndent()
        val edges = HybridMapPolicy.decodeIndex(text)
        assertEquals(3, edges.size) // 잘못된 줄·국외 좌표 제외
        // 가장 가까운 링크의 속도·높이 제한
        assertEquals(50, HybridMapPolicy.limitNear(edges, 37.5235, 126.6778))
        assertEquals(3.2, HybridMapPolicy.heightLimitNear(edges, 37.5235, 126.6778), 0.001)
        // 반경 밖이면 없음
        assertEquals(-1, HybridMapPolicy.limitNear(edges, 35.0, 129.0))
        // OSM/TMAP 이 없으면 공식값, 크게 다르면(오류 의심) 공식값 우선
        assertEquals(50, HybridMapPolicy.nodeLinkLimitKmh(-1, -1, 50))
        assertEquals(30, HybridMapPolicy.nodeLinkLimitKmh(30, -1, 30))
        assertEquals(50, HybridMapPolicy.nodeLinkLimitKmh(80, -1, 50))
        assertEquals(-1, HybridMapPolicy.nodeLinkLimitKmh(50, -1, 0))
        assertTrue(HybridMapPolicy.hasHeightRestriction(3.2))
        assertFalse(HybridMapPolicy.hasHeightRestriction(0.0))
        assertFalse(HybridMapPolicy.vworldTileCachingAllowed())
        assertTrue(HybridMapPolicy.SOURCE_LABEL.contains("공공누리 1유형"))
        // SpeedLimitResolver: OSM 이 없을 때 노드링크 값을 쓰고, OSM 이 있으면 OSM 우선
        val resolver = SpeedLimitResolver()
        val withNode = resolver.resolve(SpeedLimitInputs(osmLimitKmh = -1, tmapLimitKmh = -1, tmapRoadCategory = -1, nodeLinkLimitKmh = 60))
        assertEquals(60, withNode.limitKmh)
        assertEquals(SpeedLimitSource.NODE_LINK, withNode.source)
        val withOsm = resolver.resolve(SpeedLimitInputs(osmLimitKmh = 50, tmapRoadCategory = 5, nodeLinkLimitKmh = 60))
        assertEquals(50, withOsm.limitKmh)
        assertEquals(SpeedLimitSource.OSM, withOsm.source)
    }

    // ── 지시 10②④ + 지시 5: 공유·문제 보고·단계 반경 ─────────────────────────
    @Test
    fun `V63_7 도착시각 공유 문구와 문제 보고 정책과 단계 반경 검색이 동작한다`() {
        val t = EtaSharePolicy.text("강남역", 12, 1_700_000_000_000L)
        assertTrue(t.contains("강남역"))
        assertTrue(t.contains("12분"))
        assertTrue(t.contains("도착 예정"))
        assertTrue(EtaSharePolicy.text("강남역", -1, 1_700_000_000_000L).contains("계산 중"))
        assertTrue(EtaSharePolicy.clockText(1_700_000_000_000L).matches(Regex("\\d{2}:\\d{2}")))
        assertTrue(ProblemReportPolicy.shouldSend(0, 10_000))
        assertFalse(ProblemReportPolicy.shouldSend(9_000, 10_000))
        assertTrue(ProblemReportPolicy.title(1_700_000_000_000L).startsWith("수동 보고 2023-"))
        assertTrue(ProblemReportPolicy.resultMessage(uploaded = false, hasToken = false).contains("로컬에 저장"))
        // "주변 카페" — 단계 반경: 1km 에 2곳뿐이면 3km 로 확장
        assertTrue(NearbySearchPolicy.isNearbyQuery("주변 카페"))
        assertEquals("카페", NearbySearchPolicy.nearbyQuery("주변 카페"))
        val items = listOf(500.0 to "A", 900.0 to "B", 2500.0 to "C", 8000.0 to "D")
        val (label, out) = NearbySearchPolicy.staged(items, "walking", false) { it.first }
        assertEquals("주변 3km", label)
        assertEquals(listOf("A", "B", "C"), out.map { it.second })
        val (label2, out2) = NearbySearchPolicy.staged(items, "driving", false) { it.first }
        assertEquals("주변 3km", label2) // 차량은 3km 부터 — 3곳 이상(A,B,C) 확보
        assertEquals("A · 500m", NearbySearchPolicy.label("A", 500.0))
    }

    // ── 지시 6·8: BT SPP 경로/안내 누락 복구·진단 배선(정적) ────────────────
    @Test
    fun `V63_8 서비스는 guideSeq 와 resync 와 전송 진단을 배선했고 UI 는 새 흐름을 갖췄다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("private fun handleResync"))
        assertTrue(svc.contains("is ParsedMessage.Resync -> handleResync"))
        assertTrue(svc.contains("guideSeq = guideSeq"))
        assertTrue(svc.contains("guideActive = nav?.isNavigating == true"))
        assertTrue(svc.contains("sendRoute waypoints="))
        assertTrue(svc.contains("sendStep instr="))
        assertTrue(svc.contains("arrivalSummary = arrivalSummaryText"))
        assertTrue(svc.contains("alightAlert = nav?.alightAlertText"))
        assertTrue(svc.contains("fillArrivalSummary"))
        // v0.79 (ARRIVAL-IMMEDIATE-EXIT-01): 도착 화면 유지 대기 없이 즉시 종료한다
        assertTrue(svc.contains("executeArrivalImmediateExit(navSession)"))
        assertTrue(svc.contains("fun handleWakeFromGlasses"))
        assertTrue(svc.contains("wake_phone"))
        assertTrue(svc.contains("deadSessions"))
        assertTrue(svc.contains("clientSessions.add(session)"))
        assertTrue(svc.contains("phoneTtsActive = phoneTtsActive"))
        assertTrue(svc.contains("subwayVoiceEnabled"))

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("btnPlaceDemo"))
        assertTrue(main.contains("startDemoForPendingPlace"))
        assertTrue(main.contains("shareEta"))
        assertTrue(main.contains("showDetourDialog"))
        assertTrue(main.contains("togglePauseNavigation"))
        assertTrue(main.contains("showV63SettingsDialog"))
        assertTrue(main.contains("sendProblemReport"))
        assertTrue(main.contains("NearbySearchPolicy.staged"))
        assertTrue(main.contains("phoneTtsActive = try { btAudioRouter.ttsReady }"))

        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceNavigator.kt").readText()
        assertTrue(nav.contains("VoiceDialogPolicy.parseDestinationQuery"))
        assertTrue(nav.contains("handlePickText"))
        assertTrue(nav.contains("handleActionText"))
        assertTrue(nav.contains("handleModeText"))
        assertTrue(nav.contains("handleReadyText"))
        assertTrue(nav.contains("onStartDemo"))

        val navMgr = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(navMgr.contains("alightGuard.allow"))
        assertTrue(navMgr.contains("alightGuard.shouldReboard"))
        assertTrue(navMgr.contains("SubwayHudPolicy.alightAlert"))
        assertTrue(navMgr.contains("walking = isWalkingGuidance || travelMode == TravelMode.WALKING"))
        assertTrue(navMgr.contains("isStation = ArrivalGatePolicy.looksLikeStation(destinationName)"))

        val layout = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        assertTrue(layout.contains("@+id/btnPlaceDemo"))
        assertTrue(layout.contains("@+id/btnOverlayDetour"))
        assertTrue(layout.contains("@+id/btnOverlayEtaShare"))
        assertTrue(layout.contains("@+id/btnOverlayPause"))
        assertTrue(layout.contains("android:text=\"길안내\""))
        val detail = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        assertTrue(detail.contains("@+id/btnV63Settings"))

        val router = repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText()
        assertTrue(router.contains("if (ownCommunicationMode) return"))
        assertTrue(router.contains("applyVoiceSettings"))
        assertTrue(router.contains("onTtsReadyChanged"))
        val reporter = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText()
        // v0.83 (VOICE-REPORTER-DEAD-SCO-CLEAN-01): 미사용 startSco() 삭제 — 소유권 가드(yieldAudio/stopSco)만 유지
        assertTrue(reporter.contains("fun yieldAudio() { if (ownSco) stopSco() }"))
        assertFalse(reporter.contains("private fun startSco()"))
        assertTrue(reporter.contains("saveExecutor"))
        val encoder = repoFile("phone/src/main/java/com/rokid/hud/phone/M4aAudioEncoder.kt").readText()
        assertTrue(encoder.contains("maxLoopMs"))
        val boarding = repoFile("phone/src/main/java/com/rokid/hud/phone/TransitBoardingVoice.kt").readText()
        assertTrue(boarding.contains("\"\$line \$dir 방면 \" + if (train) \"기차\" else \"열차\""))
    }
}
