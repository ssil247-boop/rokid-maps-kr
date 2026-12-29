package com.rokid.hud.shared

import com.rokid.hud.shared.guide.DemoTimingPolicy
import com.rokid.hud.shared.guide.DoubleJctPolicy
import com.rokid.hud.shared.guide.JunctionComparePolicy
import com.rokid.hud.shared.guide.RoundaboutDiagramPolicy
import com.rokid.hud.shared.guide.TollgateCuePolicy
import com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy
import com.rokid.hud.shared.guide.WalkSimpleTurnPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.78 공용 정책 회귀 테스트 (shared) —
 *  WALK-DEMO-SIMPLE-TURN-01 · ROUNDABOUT-DIAGRAM-01 · DOUBLE-JCT-DIAGRAM-01 ·
 *  TUNNEL-DR-01 · JUNCTION-COMPARE-01 · TOLLGATE-LANE-01 · 프로토콜 신규 필드.
 */
class V078PoliciesTest {

    // ── 1. WALK-DEMO-SIMPLE-TURN-01: 도보 왼쪽·오른쪽·직진 + 횡단보도 ──────────

    @Test
    fun `V078_1 도보 방향은 왼쪽-오른쪽-직진 셋으로만 줄고 횡단보도는 건너세요로 안내한다`() {
        assertEquals("왼쪽", WalkSimpleTurnPolicy.turnWord("left", "우회전 후 30m 직진하여 횡단보도 건너기"))
        assertEquals("오른쪽", WalkSimpleTurnPolicy.turnWord("right", "좌회전 후 골목으로 우회전"))
        assertEquals("직진", WalkSimpleTurnPolicy.turnWord("straight", "직진 — 인천대로"))
        assertEquals("도착", WalkSimpleTurnPolicy.turnWord("arrive", "목적지 도착"))
        // 회전 문장이 복잡해도 왼쪽/오른쪽/직진만 남긴다
        assertEquals("오른쪽", WalkSimpleTurnPolicy.displayText("right", "스타벅스 앞에서 우회전 후 130미터 직진"))
        assertEquals("왼쪽", WalkSimpleTurnPolicy.displayText("left", "좌회전 — 시청"))
        assertEquals("직진", WalkSimpleTurnPolicy.displayText("straight", "직진 — 만수로"))
        // 횡단보도는 `횡단보도 건너세요.` — 방향이 함께 있으면 `건너고 오른쪽`
        assertTrue(WalkSimpleTurnPolicy.displayText("straight", "횡단보도 건너기").contains("횡단보도 건너세요"))
        assertEquals("횡단보도 건너고 오른쪽", WalkSimpleTurnPolicy.displayText("right", "횡단보도 후 우회전"))
        // v0.90 (#10): 건널목은 횡단보도가 아니라 건널목 전용 문구로 안내한다
        assertEquals("건널목 건너세요. · 왼쪽", WalkSimpleTurnPolicy.displayText("left", "건널목 건너고 좌회전"))
        assertEquals("육교로 건너세요.", WalkSimpleTurnPolicy.structureCue("straight", "육교"))
        assertEquals("지하보도로 지나가세요.", WalkSimpleTurnPolicy.structureCue("straight", "지하보도"))
        assertEquals("횡단보도 건너세요.", WalkSimpleTurnPolicy.crosswalkCue("straight", "횡단보도 건너기"))
        assertEquals("", WalkSimpleTurnPolicy.crosswalkCue("straight", "직진 — 만수로"))
        // 화살표 방향도 3종 + arrive 로만
        assertEquals("left", WalkSimpleTurnPolicy.arrowManeuver("left", "좌회전"))
        assertEquals("right", WalkSimpleTurnPolicy.arrowManeuver("right", "우회전"))
        assertEquals("straight", WalkSimpleTurnPolicy.arrowManeuver("straight", "직진"))
        assertEquals("arrive", WalkSimpleTurnPolicy.arrowManeuver("arrive", "목적지 도착"))
        // 유턴도 왼쪽으로 단순화(방향 3종 원칙)
        assertEquals("왼쪽", WalkSimpleTurnPolicy.turnWord("uturn", "유턴"))
    }

    @Test
    fun `V078_2 도보 모의주행은 1_5~2_5초 이벤트 진행으로 빠르게 넘어간다`() {
        // 기본 1.5초, 거리가 길수록 2.5초 상한까지 늘지만 그 이상은 압축
        assertEquals(1_500L, DemoTimingPolicy.briskWalkEventMs(0.0))
        assertEquals(1_500L, DemoTimingPolicy.briskWalkEventMs(-5.0))
        assertTrue(DemoTimingPolicy.briskWalkEventMs(100.0) in 1_500L..2_500L)
        assertEquals(2_500L, DemoTimingPolicy.briskWalkEventMs(5000.0))
        assertTrue(DemoTimingPolicy.briskWalkEventMs(50.0) < DemoTimingPolicy.briskWalkEventMs(400.0))
        // 도보(및 대중교통 도보 구간)는 빠른 진행, 대중교통 승차·자전거는 1× 현실 속도 유지
        assertTrue(DemoTimingPolicy.usesBriskWalk("walking"))
        assertTrue(DemoTimingPolicy.usesBriskWalk("transit", "BUS", riding = false))
        assertFalse(DemoTimingPolicy.usesBriskWalk("transit", "BUS", riding = true))
        assertFalse(DemoTimingPolicy.usesBriskWalk("bicycle"))
        assertFalse(DemoTimingPolicy.usesRealTime("walking"))
        val walkLeg = DemoTimingPolicy.demoLegDurationMs(DemoTimingPolicy.Leg(900.0, "walking"))
        assertEquals(2_500L, walkLeg)
        val busLeg = DemoTimingPolicy.demoLegDurationMs(DemoTimingPolicy.Leg(2000.0, "transit", "BUS", riding = true, stopCount = 3))
        // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01) → v0.81 (TRANSIT-DEMO-2X-FASTER-01): 8× 배속 · 하위 구간 2.25초 상한 + 정차 0.45초×3
        assertEquals(3_600L, busLeg)
        assertEquals(600L + 450L, DemoTimingPolicy.transitRideLegMs(0.0, "BUS", 1))
        assertEquals(2_250L + 350L, DemoTimingPolicy.transitRideLegMs(9_000.0, "SUBWAY", 1))
        // 배속 옵션은 그대로 적용
        assertEquals(1_250L, DemoTimingPolicy.demoLegDurationMs(DemoTimingPolicy.Leg(900.0, "walking"), 2f))
    }

    // ── 2. ROUNDABOUT-DIAGRAM-01 ────────────────────────────────────────────

    @Test
    fun `V078_3 회전교차로 출구 번호는 링-출구 번호-내 출구 호를 계산한다`() {
        assertEquals(0, RoundaboutDiagramPolicy.exitCount(0))
        assertEquals(3, RoundaboutDiagramPolicy.exitCount(1))
        assertEquals(3, RoundaboutDiagramPolicy.exitCount(2))
        assertEquals(4, RoundaboutDiagramPolicy.exitCount(4))
        // v0.82 (#16): 출구 7~20 도 강조되도록 상한 6 → 20
        assertEquals(9, RoundaboutDiagramPolicy.exitCount(9))
        assertEquals(20, RoundaboutDiagramPolicy.exitCount(20))
        // v0.82 (#16): 진입점(90°) 자리를 비우고 step = 360/(count+1) 간격 — 4지 4번째 출구가 진입 화살표와 겹치지 않는다
        assertEquals(18f, RoundaboutDiagramPolicy.exitAngleDeg(1, 4), 0.01f)
        assertEquals(-54f, RoundaboutDiagramPolicy.exitAngleDeg(2, 4), 0.01f)
        assertEquals(-126f, RoundaboutDiagramPolicy.exitAngleDeg(3, 4), 0.01f)
        assertEquals(-198f, RoundaboutDiagramPolicy.exitAngleDeg(4, 4), 0.01f)
        // 4지: 진입(90°) → 3번째 출구(-126°) = 216° 반시계, 1번째 출구(-18° 차) = 72°
        assertEquals(216f, RoundaboutDiagramPolicy.routeSweepDeg(3, 4), 0.01f)
        assertEquals(72f, RoundaboutDiagramPolicy.routeSweepDeg(1, 4), 0.01f)
        // 5·6지 호 스윕이 한 바퀴(360°)를 넘지 않는다
        assertTrue(RoundaboutDiagramPolicy.routeSweepDeg(5, 5) < 360f)
        assertTrue(RoundaboutDiagramPolicy.routeSweepDeg(6, 6) < 360f)
        // 진입점 자리(90°)와 겹치는 출구 각도 없음
        for (n in 3..8) for (i in 1..n) {
            val a = RoundaboutDiagramPolicy.exitAngleDeg(i, n)
            assertTrue("n=$n i=$i angle=$a", kotlin.math.abs(((a - 90f) % 360f + 540f) % 360f - 180f) > 5f)
        }
        // 7~20번째 출구도 강조된다
        assertTrue(RoundaboutDiagramPolicy.isTarget(7, 7))
        assertTrue(RoundaboutDiagramPolicy.isTarget(12, 12))
        assertEquals("3번째 출구", RoundaboutDiagramPolicy.label(3))
        assertEquals("", RoundaboutDiagramPolicy.label(-1))
        assertTrue(RoundaboutDiagramPolicy.isTarget(3, 3))
        assertFalse(RoundaboutDiagramPolicy.isTarget(2, 3))
    }

    // ── 3. DOUBLE-JCT-DIAGRAM-01 ────────────────────────────────────────────

    @Test
    fun `V078_4 고속 400m 안 2연속 분기만 도식 상태로 만들고 직렬화-복원한다`() {
        val j = DoubleJctPolicy.build(
            highway = true, firstManeuver = "right", firstDistM = 320.0,
            firstInstruction = "서인천IC 출구 42 우회전", secondManeuver = "left",
            secondInstruction = "이어서 43번 출구 좌회전", gapM = 180.0
        )
        assertNotNull(j)
        assertEquals("right", j!!.firstSide)
        assertEquals("left", j.secondSide)
        assertEquals(180, j.gapM)
        assertEquals(320, j.firstDistM)
        assertEquals("42번 출구", j.firstLabel)
        assertEquals("43번 출구", j.secondLabel)
        val enc = DoubleJctPolicy.encode(j)
        assertEquals("R|L|180|320|42번 출구|43번 출구", enc)
        val dec = DoubleJctPolicy.decode(enc)
        assertEquals(j, dec)
        assertEquals("이어서 180m", DoubleJctPolicy.gapLabel(dec!!))
        // 조건 밖: 고속 아님 · 400m 초과 · 5m 미만 · 직진 분기
        assertNull(DoubleJctPolicy.build(false, "right", 100.0, "", "left", "", 150.0))
        assertNull(DoubleJctPolicy.build(true, "right", 100.0, "", "left", "", 450.0))
        assertNull(DoubleJctPolicy.build(true, "right", 100.0, "", "left", "", 2.0))
        assertNull(DoubleJctPolicy.build(true, "straight", 100.0, "", "left", "", 150.0))
        assertNull(DoubleJctPolicy.decode(""))
        assertNull(DoubleJctPolicy.decode("X|Y|1|2"))
        // 고속 문맥 판정
        assertTrue(DoubleJctPolicy.isHighwayContext("highway", "", "", ""))
        assertTrue(DoubleJctPolicy.isHighwayContext("general", "경인고속도로", "", ""))
        assertTrue(DoubleJctPolicy.isHighwayContext("general", "", "", "exit"))
        assertFalse(DoubleJctPolicy.isHighwayContext("general", "봉오대로", "", ""))
        // IC 이름 파싱
        assertEquals("서인천IC", DoubleJctPolicy.exitLabel("서인천IC 진출 우회전"))
        assertEquals("", DoubleJctPolicy.exitLabel("직진"))
    }

    // ── 4. TUNNEL-DR-01 ─────────────────────────────────────────────────────

    @Test
    fun `V078_5 터널 안 5초 이상 GPS 가 끊기면 마지막 속도로 남은 거리를 줄여 추정한다`() {
        assertTrue(TunnelDeadReckoningPolicy.isInTunnel("tunnel", "", ""))
        assertTrue(TunnelDeadReckoningPolicy.isInTunnel("", "원이시루 터널", ""))
        assertTrue(TunnelDeadReckoningPolicy.isInTunnel("", "", "터널 진입"))
        assertFalse(TunnelDeadReckoningPolicy.isInTunnel("", "", "직진"))
        // 4초는 아직, 5초부터 추정(60초가 아니다)
        assertFalse(TunnelDeadReckoningPolicy.shouldEstimate(true, 4_000L))
        assertTrue(TunnelDeadReckoningPolicy.shouldEstimate(true, 5_000L))
        assertFalse(TunnelDeadReckoningPolicy.shouldEstimate(false, 10_000L))
        // 20m/s × 6초 = 120m 진행 → 남은 500m 중 380m
        val est = TunnelDeadReckoningPolicy.estimate(true, 6_000L, 500.0, 1_000_000L, 20f, 1_006_000L)
        assertNotNull(est)
        assertEquals(120.0, est!!.traveledM, 0.01)
        assertEquals(380.0, est.estimatedDistM, 0.01)
        // 과거 앵커가 없으면 추정하지 않는다
        assertNull(TunnelDeadReckoningPolicy.estimate(true, 6_000L, 500.0, 0L, 20f, 1_006_000L))
        assertNull(TunnelDeadReckoningPolicy.estimate(true, 6_000L, -1.0, 1_000_000L, 20f, 1_006_000L))
        // v0.90 (W-04): 상한은 경로 잔여 길이 기반 min(잔여/속도, 180초) — 2,000m/20m·s = 100초까지 추정한다
        val long = TunnelDeadReckoningPolicy.estimate(true, 80_000L, 2000.0, 1_000_000L, 20f, 1_080_000L)!!
        assertEquals(1600.0, long.traveledM, 0.01)
        assertTrue("45초 넘으면 저신뢰", long.lowConfidence)
        // 수정터널 1,815m·70km/h(19.4m/s) 90초 → 남은 거리 약 69m (45초 동결 해소)
        val fix90 = TunnelDeadReckoningPolicy.estimate(true, 90_000L, 1815.0, 1_000_000L, 19.4f, 1_090_000L)!!
        assertEquals(69.0, fix90.estimatedDistM, 1.5)
        assertFalse("6초는 저신뢰 아님", est.lowConfidence)
        assertEquals("GPS 끊김 · 추정", TunnelDeadReckoningPolicy.statusLabel(true))
        assertNull(TunnelDeadReckoningPolicy.statusLabel(false))
    }

    // ── 5. JUNCTION-COMPARE-01 ──────────────────────────────────────────────

    @Test
    fun `V078_6 지하차도-고가-Y자-5거리 비교 도식을 구분한다`() {
        assertEquals(JunctionComparePolicy.KIND_UNDERPASS_SPLIT, JunctionComparePolicy.kindOf("side", "", "straight", ""))
        assertEquals(JunctionComparePolicy.KIND_UNDERPASS_SPLIT, JunctionComparePolicy.kindOf("side_left", "", "", "직진"))
        assertEquals("지하차도 진입 금지 · 우측 옆길", JunctionComparePolicy.underpassCompareLabel("side"))
        assertEquals("지하차도 진입 금지 · 좌측 옆길", JunctionComparePolicy.underpassCompareLabel("side_left"))
        assertFalse(JunctionComparePolicy.underpassSideIsLeft("side"))
        assertTrue(JunctionComparePolicy.underpassSideIsLeft("side_left"))
        assertEquals(JunctionComparePolicy.KIND_OVERPASS_SPLIT, JunctionComparePolicy.kindOf("", "overpass", "", ""))
        assertEquals(JunctionComparePolicy.KIND_OVERPASS_SPLIT, JunctionComparePolicy.kindOf("", "overpass_side", "", ""))
        assertEquals("고가 진입", JunctionComparePolicy.overpassCompareLabel("overpass"))
        assertEquals("고가 옆길(지상)", JunctionComparePolicy.overpassCompareLabel("overpass_side"))
        assertEquals("top", JunctionComparePolicy.overpassHighlight("overpass"))
        assertEquals("ground", JunctionComparePolicy.overpassHighlight("overpass_side"))
        assertEquals(JunctionComparePolicy.KIND_Y_FORK, JunctionComparePolicy.kindOf("", "", "fork_right", "오른쪽 갈림길"))
        assertEquals("right", JunctionComparePolicy.yForkSide("fork_right", ""))
        assertEquals("left", JunctionComparePolicy.yForkSide("", "왼쪽 갈림길"))
        assertTrue(JunctionComparePolicy.yForkLabel("fork_right", "").contains("Y자 갈림"))
        assertEquals(JunctionComparePolicy.KIND_FIVE_WAY, JunctionComparePolicy.kindOf("", "", "left", "오거리 교차로"))
        assertEquals(JunctionComparePolicy.KIND_FIVE_WAY, JunctionComparePolicy.kindOf("", "", "left", "5거리 좌회전"))
        // 고속도로 진출 안내가 있으면 비교 도식 대신 고속도로 그림
        assertEquals("", JunctionComparePolicy.kindOf("", "exit", "right", "갈림", "exit"))
        // 5거리 방향 팔 4개(10/12/2/3시) · 강조 팔
        val arms = JunctionComparePolicy.fiveWayArms()
        assertEquals(4, arms.size)
        assertEquals(-60f, arms[0].degFromNorth, 0.01f)
        assertEquals(90f, arms[3].degFromNorth, 0.01f)
        assertEquals(0, JunctionComparePolicy.fiveWayHighlightIndex("left", ""))
        assertEquals(1, JunctionComparePolicy.fiveWayHighlightIndex("straight", ""))
        assertEquals(2, JunctionComparePolicy.fiveWayHighlightIndex("right", ""))
        assertTrue(JunctionComparePolicy.fiveWayLabel("left", "").contains("10시"))
    }

    // ── 6. TOLLGATE-LANE-01 ─────────────────────────────────────────────────

    @Test
    fun `V078_7 요금소 500m 안에서는 하이패스 차로 확인과 30km_h 서행 큐를 낸다`() {
        assertTrue(TollgateCuePolicy.isActive("인천TG", 420))
        assertFalse(TollgateCuePolicy.isActive("인천TG", 501))
        assertFalse(TollgateCuePolicy.isActive("", 420))
        assertEquals("하이패스 차로 확인 · 30km/h", TollgateCuePolicy.cueLine())
        assertEquals(" · 하이패스 차로 확인 · 30km/h", TollgateCuePolicy.bannerSuffix())
        assertTrue(TollgateCuePolicy.speechCue().contains("하이패스 차로"))
        assertTrue(TollgateCuePolicy.speechCue().contains("30킬로"))
        // 차로 번호를 지어내지 않는다 — 문구에 `1차로` 같은 숫자 차로가 없다
        assertFalse(Regex("\\d+\\s*차로").containsMatchIn(TollgateCuePolicy.cueLine()))
        assertFalse(Regex("\\d+\\s*차로").containsMatchIn(TollgateCuePolicy.speechCue()))
        assertTrue(TollgateCuePolicy.HONEST_NO_LANE_NUMBER_NOTE.contains("차로 번호"))
    }

    // ── 7. 프로토콜 신규 필드 ───────────────────────────────────────────────

    @Test
    fun `V078_8 회전교차로 출구-2연속 분기-터널 추정 필드가 프로토콜로 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 10f, accuracy = 5f,
            roundaboutExit = 3,
            doubleJct = "R|L|180|320|42번 출구|43번 출구",
            gpsEstimate = true
        )
        val json = ProtocolCodec.encodeState(msg)
        val parsed = ProtocolCodec.decode(json)
        assertTrue(parsed is ParsedMessage.State)
        val s = (parsed as ParsedMessage.State).msg
        assertEquals(3, s.roundaboutExit)
        assertEquals("R|L|180|320|42번 출구|43번 출구", s.doubleJct)
        assertTrue(s.gpsEstimate)
        // 기본값이면 생략된다(구버전 호환)
        val plain = ProtocolCodec.encodeState(StateMessage(37.5, 126.7, 0f, 0f, 5f))
        assertFalse(plain.contains("\"rndEx\""))
        assertFalse(plain.contains("\"dblJct\""))
        assertFalse(plain.contains("\"gpsE\""))
        val p = ProtocolCodec.decode(plain) as ParsedMessage.State
        assertEquals(-1, p.msg.roundaboutExit)
        assertEquals("", p.msg.doubleJct)
        assertFalse(p.msg.gpsEstimate)
    }
}
