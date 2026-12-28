package com.rokid.hud.phone

import com.rokid.hud.shared.guide.SignBoardPolicy
import com.rokid.hud.shared.guide.TransitTimelinePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.87 (Wave 2) phone 회귀 테스트.
 *  - -1 ARRIVAL-EXIT-REAL-ONLY-01: 모의주행 도착은 앱 유지 / 실주행 전 모드는 종료 시퀀스
 *  - 0 TUNNEL-PERSIST-EXIT-FIX-01: 같은 도로명 안에서 터널 진출 즉시 해제
 *  - 0b DEMO-STRUCTURE-ROUTE-ONLY-01: 모의주행 주변 60m OSM 구조물 폴백 제거
 *  - 8 DEMO-SIGNBOARD-OSM-PARITY-01: 모의주행 이정표 OSM 캐시 배선(추가 네트워크 0)
 *  - -2 REROUTE-OFFROUTE-HEADING-UP-01: 경로이탈 시 실제 이동방위 Heading-Up
 *  - -4 INTERSECTION-LANE-GUIDANCE-01: 헷갈리는 차선 간편 음성 cue 배선
 *  - 0c TRANSIT-RIGHT-PANEL-STOPS-01: 대중교통 슬라이딩 타임라인 자료 배선(실주행·모의주행)
 */
class V087FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
    private val hw by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }

    // ── -1. ARRIVAL-EXIT-REAL-ONLY-01 ──
    @Test
    fun `V087_-1 모의주행 도착은 앱 유지·실주행만 자동 종료`() {
        val finished = svc.substringAfter("if (frame.finished) {")
            .substringBefore("demoHandler.postDelayed(this, DEMO_TICK_MS)")
        assertFalse("모의주행 도착은 종료 예약 금지", finished.contains("scheduleDemoArrivalExit"))
        assertFalse("모의주행 도착은 종료 시퀀스 금지", finished.contains("startArrivalExitSequence"))
        assertFalse("모의주행 도착은 autoExitNow 금지", finished.contains("autoExitNowFlag = true"))
        assertTrue("모의주행 도착은 안내 종료 후 화면 유지", finished.contains("stopNavigationDemo(announce = false)"))
        // 빈 껍데기 함수로 남긴 scheduleDemoArrivalExit 는 종료 시퀀스를 시작하지 않는다
        val body = svc.substringAfter("private fun scheduleDemoArrivalExit() {")
        val fnEnd = body.indexOf("\n    }")
        val fnBody = body.substring(0, fnEnd)
        assertFalse("모의주행 종료 함수는 startArrivalExitSequence 를 호출하지 않는다", fnBody.contains("startArrivalExitSequence("))
        // 실주행 도착(전 모드 공통)은 종료 시퀀스를 실행한다
        assertTrue(svc.contains("private fun executeArrivalImmediateExit(session: Int)"))
        assertTrue(svc.contains("startArrivalExitSequence(grace)"))
        assertTrue(svc.contains("arrivalExitSignalRunnable"))
        assertTrue(svc.contains("autoExitNowFlag = true"))
        assertTrue(svc.contains("autoExitNow"))
        // 실주행 도착 트리거(executeArrivalImmediateExit)는 자동 종료 설정·모드와 무관하게 호출되는 곳이 있다
        assertTrue(svc.contains("executeArrivalImmediateExit("))
    }

    // ── 0. TUNNEL-PERSIST-EXIT-FIX-01 ──
    @Test
    fun `V087_0 같은 도로명 안에서 터널 진출 유예-즉시 해제`() {
        val p = LongSectionNamePolicy
        val t0 = 2_000_000L
        // 원이시루 터널 진입 (만수로)
        var a = p.update(LongSectionNamePolicy.Active(), "tunnel", "원이시루 터널", "만수로", t0, active = true)
        assertTrue(a.active)
        assertEquals("tunnel", a.kind)
        assertEquals("원이시루 터널", a.name)
        // 터널 안 주행 중 계속 감지 → 유지
        a = p.update(a, "tunnel", "원이시루 터널", "만수로", t0 + 5_000L, active = true)
        assertTrue(a.active)
        assertEquals(t0 + 5_000L, a.seenAtMs)
        // 진출 직후 1프레임 누락 — 유예 안이면 유지
        assertTrue(p.update(a, null, null, "만수로", t0 + 5_500L, active = true).active)
        // 같은 도로명(만수로)이라도 유예(EXIT_GRACE_MS)를 넘기면 해제 — 도착까지 남지 않는다
        val exited = p.update(a, null, null, "만수로", t0 + 5_000L + LongSectionNamePolicy.EXIT_GRACE_MS + 1L, active = true)
        assertFalse("같은 도로명이어도 터널 진출", exited.active)
        // 명시적 진출 신호(모의주행 구간 전환)는 즉시 해제
        assertFalse(p.update(a, null, null, "만수로", t0 + 5_100L, active = true, exitNow = true).active)
        // 다른 구조물 종류가 감지되면 전환
        val sw = p.update(a, "bridge", "만수대교", "만수로", t0 + 5_200L, active = true)
        assertEquals("bridge", sw.kind)
        // 모의주행 배선: 구간에서 구조물이 사라진 즉시 exitNow
        val demoFn = svc.substringAfter("private fun demoStateMessage(frame: DemoFrame): StateMessage {")
            .substringBefore("private fun demoRemainingDestDistM")
        assertTrue(demoFn.contains("val exitNow = demoSection.active && detKind.isBlank()"))
        assertTrue(demoFn.contains("true, exitNow)"))
        // 실주행 배선: 유예 상수 사용
        assertEquals(2_000L, LongSectionNamePolicy.EXIT_GRACE_MS)
    }

    // ── 0b. DEMO-STRUCTURE-ROUTE-ONLY-01 ──
    @Test
    fun `V087_0b 모의주행 구조물은 경로 스텝만 — 주변 OSM 폴백 제거`() {
        val demoFn = svc.substringAfter("private fun demoStateMessage(frame: DemoFrame): StateMessage {")
            .substringBefore("private fun demoRemainingDestDistM")
        assertFalse("demoStateMessage 안 RoadFeatureClient 폴백 0", demoFn.contains("RoadFeatureClient.refresh(pos.latitude"))
        assertFalse("반경 60m 구조물 폴백 0", demoFn.contains("feat.hasUnderpass && feat.underpassDistM <= 60.0"))
        assertFalse("고가 폴백 0", demoFn.contains("feat.hasOverpass && feat.overpassDistM <= 40.0"))
        assertFalse("교량 폴백 0", demoFn.contains("feat.hasBridge && feat.bridgeDistM <= 40.0"))
        // 경로 스텝 구조물만 사용
        assertTrue(demoFn.contains("var demoStructureKind = frame.structureKind"))
        assertTrue(demoFn.contains("var demoUnderpass = if (demoDriving) frame.underpass else \"\""))
        assertTrue(demoFn.contains("var demoStructureName = frame.structureName"))
    }

    // ── 8. DEMO-SIGNBOARD-OSM-PARITY-01 ──
    @Test
    fun `V087_8 모의주행 이정표도 실주행과 같은 OSM 캐시·좌우 안내 배선`() {
        val fn = svc.substringAfter("private fun demoSignBoard(")
            .substringBefore("private fun demoStateMessage(")
        assertTrue("캐시된 OSM 회전 정보 사용", fn.contains("TurnLandmarkClient.cached("))
        assertTrue("turn:lanes 전달", fn.contains("turnLanesRaw = info?.turnLanesRaw.orEmpty()"))
        assertTrue("destination:lanes 전달", fn.contains("destinationLanesRaw = info?.destinationLanesRaw.orEmpty()"))
        assertTrue("destinationTag 전달", fn.contains("destinationTag = info?.destinationTag.orEmpty()"))
        assertTrue("highwayGuideSide 전달", fn.contains("highwayGuideSide = side"))
        assertFalse("모의주행 이정표에 추가 네트워크 조회 금지", fn.contains("TurnLandmarkClient.fetch"))
        assertFalse("모의주행 이정표에 Overpass 금지", fn.contains("Overpass"))
        // 실주행도 highwayGuideSide 를 넘긴다
        assertTrue(svc.contains("signBoardEncoded(turn, rawManeuver, nav?.currentInstruction.orEmpty(), distToNext, speedKmh.toDouble(), highwaySideKey(highwayGuide))"))
        assertTrue(svc.contains("signBoardEncoded(turn, rawManeuver, navigationManager?.currentInstruction.orEmpty(), distToNext, speedKmh.toDouble(), highwaySideKey(highwayGuide))"))
        // 분기·직진 문맥 — SignBoardPolicy 자체 검증
        val exitBoard = SignBoardPolicy.build("exit", "우측 출구 — 부평IC 방면", highwayGuideSide = "right", distM = 100.0, speedKmh = 80.0)
        assertTrue(exitBoard != null && exitBoard.slots[exitBoard.activeIndex].dir == "R")
    }

    // ── -2. REROUTE-OFFROUTE-HEADING-UP-01 ──
    @Test
    fun `V087_-2 경로이탈 시 실제 이동방위 Heading-Up 배선`() {
        val fn = svc.substringAfter("private fun resolveDisplayBearing(")
            .substringBefore("/** v3.6: 폰 지도가 Heading-Up")
        assertTrue(fn.contains("OffRouteHeadingPolicy.selectBearing("))
        assertTrue(fn.contains("pos?.offRoute == true"))
        assertTrue(fn.contains("navigationManager?.isRerouting == true"))
        assertTrue(fn.contains("offRoute = offRoute"))
        assertTrue(fn.contains("rerouting = rerouting"))
        // 재경로 중 플래그
        assertTrue(nav.contains("var isRerouting: Boolean = false"))
        assertTrue(nav.contains("if (isNavigating) isRerouting = true"))
        assertTrue(nav.contains("isRerouting = false"))
        // 안경은 상태의 bearing(폰이 고른 실제 이동 방위)으로 Heading-Up 회전
        val hv = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(hv.contains("OffRouteHeadingPolicy.stepDisplayBearing("))
    }

    // ── -4. INTERSECTION-LANE-GUIDANCE-01 ──
    @Test
    fun `V087_-4 헷갈리는 차선 간결 음성 cue 실주행 배선`() {
        assertTrue(nav.contains("private val confusingLaneAnnounced = HashSet<Int>()"))
        assertTrue(nav.contains("LaneVoiceGuidancePolicy.confusingLaneCue(laneTurnsForCue, target.maneuver)"))
        assertTrue(nav.contains("confusingLaneAnnounced.add(index)"))
        assertTrue(nav.contains("confusingLaneAnnounced.clear()"))
        // 자료가 없으면 발화하지 않는다(공개 차선 lanesForVoice 있을 때만 블록 진입)
        val block = nav.substringAfter("val lanesForVoice = target.lanes")
            .substringBefore("// v4.6: 터널·고가도로")
        assertTrue(block.contains("if (lanesForVoice.isNotEmpty())"))
        assertTrue(block.contains("confusingLaneCue"))
    }

    // ── 0c. TRANSIT-RIGHT-PANEL-STOPS-01 ──
    @Test
    fun `V087_0c 대중교통 슬라이딩 타임라인 자료 — 실주행·모의주행 공통 배선`() {
        // 실주행 NavigationManager
        assertTrue(nav.contains("var transitStopsInfo: String = \"\""))
        assertTrue(nav.contains("fun updateTransitStopsInfo(stops: List<TransitStop>, cursor: Int, alightIndex: Int)"))
        assertTrue(nav.contains("TransitTimelinePolicy.encode(stops.map { it.name }, cursor, alightIndex)"))
        // GPS 기반 진행 + 시간 기반 추정 둘 다 갱신
        val gpsBlock = nav.substringAfter("private fun updateTransitProgress(").substringBefore("private fun updateTransitProgressApprox(")
        assertTrue(gpsBlock.contains("updateTransitStopsInfo(stops, transitCursor, alightIndex)"))
        val timeBlock = nav.substringAfter("private fun updateTimeBasedStops(").substringBefore("private fun updateTimeBasedApprox(")
        assertTrue(timeBlock.contains("updateTransitStopsInfo(stops, cursor, alightIndex)"))
        assertTrue(nav.contains("transitStopsInfo = \"\""))
        // HudStreamingService — 실주행 두 빌더 + 모의주행 빌더 모두 transitStops
        assertTrue(svc.contains("transitStops = nav?.transitStopsInfo.orEmpty(),"))
        assertTrue(svc.contains("transitStops = navigationManager?.transitStopsInfo.orEmpty(),"))
        assertTrue(svc.contains("transitStops = frame.transitStops"))
        // DemoPlayer — 버스·지하철 승차/하차/대기 구간에 정류장 목록 인코딩
        assertTrue(demo.contains("val transitStops: String = \"\""))
        assertTrue(demo.contains("TransitTimelinePolicy.encode(stops, 0, alightIndex)"))
        assertTrue(demo.contains("TransitTimelinePolicy.encode(stops, j, alightIndex)"))
        assertTrue(demo.contains("TransitTimelinePolicy.encode(stops, alightIndex, alightIndex)"))
        assertTrue(demo.contains("TransitTimelinePolicy.encode(subwayStops, j, subwayAlight)"))
        assertTrue(demo.contains("transitStops = if (finished) \"\" else seg.transitStops"))
        // 정책 왕복: 버스 정류장 타임라인
        val enc = TransitTimelinePolicy.encode(listOf("시청앞", "인천시청", "예술회관", "문학경기장"), 1, 3)
        val dec = TransitTimelinePolicy.decode(enc)!!
        assertEquals(1, dec.current)
        assertEquals(3, dec.alight)
        assertTrue(TransitTimelinePolicy.rows(dec).any { it.kind == TransitTimelinePolicy.RowKind.ALIGHT && it.emphasized })
    }
}
