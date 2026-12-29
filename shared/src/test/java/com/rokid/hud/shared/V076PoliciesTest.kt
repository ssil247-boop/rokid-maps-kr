package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CenterTurnClearPolicy
import com.rokid.hud.shared.guide.HudAdaptivePolicy
import com.rokid.hud.shared.guide.MyCarArrowPolicy
import com.rokid.hud.shared.guide.TransitMapIconPolicy
import com.rokid.hud.shared.guide.TransitMapPoi
import com.rokid.hud.shared.guide.TransitVehiclePolicy
import com.rokid.hud.shared.guide.WalkEventPolicy
import com.rokid.hud.shared.guide.WalkMapPolicy
import com.rokid.hud.shared.protocol.LandmarkItem
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v0.76 공용 정책 회귀 테스트 (shared) —
 *  WALK-VOICE-01 · DEMO-EVENT-01 · TRANSIT-MAP-ICON-01 · TRANSIT-BOARD-ICON-01 ·
 *  CENTER-CLEAR-TURN-01 · MYCAR-ARROW-HEADING-01 · WALK-BUILDING-OUTLINE-01.
 */
class V076PoliciesTest {

    // ── 1. WALK-VOICE-01 · DEMO-EVENT-01: 횡단보도·방향 전환 이벤트 감지 ──────

    @Test
    fun `V076_WALK 도보 횡단보도와 방향 전환 이벤트를 감지한다`() {
        assertTrue(WalkEventPolicy.isCrosswalkStep("횡단보도 건너기 — 만수로", "straight"))
        assertTrue(WalkEventPolicy.isCrosswalkStep("crosswalk ahead", "straight"))
        // v0.90 (#10): 육교·지하보도·건널목은 횡단보도 토큰에서 분리됐다
        assertFalse(WalkEventPolicy.isCrosswalkText("육교 건너기"))
        assertEquals("overpass", WalkEventPolicy.walkStructureKind("육교 건너기"))
        assertEquals("underpass_walk", WalkEventPolicy.walkStructureKind("지하보도 진입"))
        assertEquals("rail_crossing", WalkEventPolicy.walkStructureKind("건널목 건너기"))
        assertEquals("stairs", WalkEventPolicy.walkStructureKind("계단"))
        assertEquals("stairs_ramp", WalkEventPolicy.walkStructureKind("계단·경사로"))
        assertEquals("elevator", WalkEventPolicy.walkStructureKind("엘리베이터"))
        assertTrue(WalkEventPolicy.isCrosswalkStep("횡단보도 건너기", "straight"))
        assertTrue(WalkEventPolicy.isCrosswalkStep("좌회전", "left", "3번 출구 횡단보도"))
        assertFalse(WalkEventPolicy.isCrosswalkStep("직진 — 목적지까지", "straight"))
        // 횡단보도 사전 예고 30m · 직전 8m
        assertEquals(30.0, WalkEventPolicy.CROSSWALK_FAR_M, 0.001)
        assertEquals(8.0, WalkEventPolicy.CROSSWALK_NOW_M, 0.001)
        // 방향 전환 — 좌/우/유턴/대각/회전교차로는 true, 직진·출발·도착은 false
        assertTrue(WalkEventPolicy.isDirectionChange("left"))
        assertTrue(WalkEventPolicy.isDirectionChange("slight-right"))
        assertTrue(WalkEventPolicy.isDirectionChange("uturn"))
        assertTrue(WalkEventPolicy.isDirectionChange("roundabout"))
        assertFalse(WalkEventPolicy.isDirectionChange("straight"))
        assertFalse(WalkEventPolicy.isDirectionChange("depart"))
        assertFalse(WalkEventPolicy.isDirectionChange("arrive"))
        // 자전거도로 전환
        assertTrue(WalkEventPolicy.isBicyclePathTransition("자전거도로로 전환"))
        assertFalse(WalkEventPolicy.isBicyclePathTransition("직진 — 목적지까지"))
        // 전 모드 핵심 전환 이벤트 분류
        assertEquals("crosswalk", WalkEventPolicy.eventKind("walking", "횡단보도 건너기", "straight"))
        assertEquals("turn", WalkEventPolicy.eventKind("walking", "우회전 — 스타벅스", "right"))
        assertEquals("turn", WalkEventPolicy.eventKind("driving", "우회전 — 만수사거리", "right"))
        assertEquals("turn", WalkEventPolicy.eventKind("driving", "경인고속도로 진입", "straight"))
        assertEquals("bicycle_path", WalkEventPolicy.eventKind("bicycle", "자전거도로 전환", "straight"))
        assertEquals("board", WalkEventPolicy.eventKind("transit", "72번 버스 승차", "depart", transitType = "bus"))
        assertEquals("alight", WalkEventPolicy.eventKind("transit", "구월사거리 하차", "straight", transitType = "bus"))
        assertEquals("walk", WalkEventPolicy.eventKind("transit", "도보로 200미터 이동", "straight"))
        assertEquals("", WalkEventPolicy.eventKind("driving", "직진 — 만수로", "straight"))
        assertTrue(WalkEventPolicy.isKeyEvent("walking", "횡단보도 건너기", "straight"))
        assertFalse(WalkEventPolicy.isKeyEvent("driving", "직진 — 만수로", "straight"))
    }

    @Test
    fun `V076_PRIORITY 횡단보도 직전 안내는 임박 안내로 우선한다`() {
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("지금 횡단보도를 건너세요"))
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("지금 우회전하세요"))
        assertFalse(HudAdaptivePolicy.isPriorityAnnouncement("30미터 앞 횡단보도입니다. 좌우를 확인하고 건너세요"))
    }

    // ── 2. CENTER-CLEAR-TURN-01: 회전 완료 후 지난 안내 문구 제거 ────────────

    @Test
    fun `V076_TURNCLR 회전을 마치면 지난 회전 문구를 지우고 다음 회전만 보여 준다`() {
        assertTrue(CenterTurnClearPolicy.hasTurnKeyword("좌회전 — 만수사거리"))
        assertTrue(CenterTurnClearPolicy.hasTurnKeyword("우회전 — 스타벅스"))
        assertTrue(CenterTurnClearPolicy.hasTurnKeyword("U-turn ahead"))
        assertFalse(CenterTurnClearPolicy.hasTurnKeyword("직진 — 목적지까지"))
        // 회전 완료 전에는 그대로, 완료 뒤에는 지난 회전 문구를 비운다(도로명 폴백)
        assertEquals("좌회전 — 만수사거리", CenterTurnClearPolicy.clearPassedInstruction("좌회전 — 만수사거리", false))
        assertEquals("", CenterTurnClearPolicy.clearPassedInstruction("좌회전 — 만수사거리", true))
        assertEquals("", CenterTurnClearPolicy.clearPassedInstruction("우회전 — 스타벅스", true))
        assertEquals("직진 — 목적지까지", CenterTurnClearPolicy.clearPassedInstruction("직진 — 목적지까지", true))
        // 회전 완료 뒤 중앙 화살표 — 다가오는 다음 회전(400m 안) 또는 직진
        assertEquals("straight", CenterTurnClearPolicy.effectiveNextManeuver(true, "", -1))
        assertEquals("left", CenterTurnClearPolicy.effectiveNextManeuver(true, "left", 120))
        assertEquals("straight", CenterTurnClearPolicy.effectiveNextManeuver(true, "left", 900))
        assertEquals("", CenterTurnClearPolicy.effectiveNextManeuver(false, "left", 120))
        // 회전 완료 뒤 다다음 회전 예고는 숨긴다
        assertTrue(CenterTurnClearPolicy.shouldShowNextTurnPreview(false, "left", 100))
        assertFalse(CenterTurnClearPolicy.shouldShowNextTurnPreview(true, "left", 100))
        assertFalse(CenterTurnClearPolicy.shouldShowNextTurnPreview(false, "left", 900))
    }

    // ── 3. MYCAR-ARROW-HEADING-01: 내 차 화살표 회전·차선 이동 ─────────────

    @Test
    fun `V076_ARROW 내 차 화살표가 경로 방향·차선 위치로 회전하고 이동하며 정차 중에는 유지된다`() {
        // 진행 방향 — 경로 접선 우선
        assertEquals(90.0, MyCarArrowPolicy.travelHeadingDeg(90.0, 10.0, 8f, Double.NaN), 0.01)
        // 정차·저속이면 직전 방향 유지(방위 노이즈 억제)
        assertEquals(45.0, MyCarArrowPolicy.travelHeadingDeg(90.0, 10.0, 0.2f, 45.0), 0.01)
        assertEquals(90.0, MyCarArrowPolicy.travelHeadingDeg(null, 90.0, 5f, Double.NaN), 0.01)
        // 지도 회전각에서 진행 방향을 뺀 짧은 쪽 호 — 직진이면 0°, 오른쪽이면 +
        assertEquals(0.0, MyCarArrowPolicy.arrowAngleDeg(90.0, 90.0, 0.0, 16L), 0.01)
        val smooth = MyCarArrowPolicy.arrowAngleDeg(0.0, 90.0, 0.0, 16L)
        assertTrue("보간 중간값 $smooth", smooth > 0.0 && smooth < 90.0)
        // 짧은 쪽 호: 350° → 10° 는 +20°
        val near = MyCarArrowPolicy.arrowAngleDeg(350.0, 10.0, 20.0, 16L)
        assertTrue("짧은 호 $near", abs(near - 20.0) < 1.0)
        // 차선 위치 — `S,S,R` 우회전은 3차선(오른쪽) → 양수, 좌회전은 음수
        val rightShift = MyCarArrowPolicy.laneShiftPx("S,S,R", "right")
        assertTrue("오른쪽 차선 이동 $rightShift", rightShift > 0f)
        val leftShift = MyCarArrowPolicy.laneShiftPx("L,L,S", "left")
        assertTrue("왼쪽 차선 이동 $leftShift", leftShift < 0f)
        assertEquals(0f, MyCarArrowPolicy.laneShiftPx("", "right"), 0.001f)
        assertEquals(0f, MyCarArrowPolicy.laneShiftPx("S,S,S", "right"), 0.001f)
        // 회전 지점에 가까우면 이동을 줄인다
        assertEquals(rightShift, MyCarArrowPolicy.fadeByTurnDistance(rightShift, 50.0), 0.001f)
        assertTrue(abs(MyCarArrowPolicy.fadeByTurnDistance(rightShift, 3.0)) < abs(rightShift))
        assertEquals(0f, MyCarArrowPolicy.fadeByTurnDistance(rightShift, 0.0), 0.001f)
        // 경로 접선 방위 — 북쪽으로 가는 경로
        val wps = listOf(Waypoint(37.5000, 126.7000), Waypoint(37.5010, 126.7000), Waypoint(37.5010, 126.7010))
        val tangent = MyCarArrowPolicy.routeTangentHeadingDeg(wps, 37.5002, 126.7000)
        assertNotNull(tangent)
        assertTrue("북쪽 방위 $tangent", abs(tangent!!) < 5.0)
        assertNull(MyCarArrowPolicy.routeTangentHeadingDeg(listOf(Waypoint(37.5, 126.7)), 37.5, 126.7))
    }

    // ── 4. TRANSIT-MAP-ICON-01 · TRANSIT-BOARD-ICON-01 ─────────────────────

    @Test
    fun `V076_TRANSITPOI 정류장·역 좌표를 직렬화하고 가까운 순·밀집 제어로 고른다`() {
        assertEquals(TransitMapIconPolicy.KIND_BUS, TransitMapIconPolicy.kindOf("bus"))
        assertEquals(TransitMapIconPolicy.KIND_SUBWAY, TransitMapIconPolicy.kindOf("subway"))
        assertEquals(TransitMapIconPolicy.KIND_SUBWAY, TransitMapIconPolicy.kindOf("train"))
        val pois = listOf(
            TransitMapPoi("bus", 37.5000, 126.7000, "시청앞"),
            TransitMapPoi("bus", 37.5001, 126.7000, "겹침정류장"), // 11m 안 — 밀집 제어로 제외
            TransitMapPoi("subway", 37.5010, 126.7000, "인천역"),
            TransitMapPoi("bus", 0.0, 0.0, "잘못된좌표")
        )
        val enc = TransitMapIconPolicy.encode(pois)
        assertTrue(enc.contains("bus|37.500000|126.700000|시청앞"))
        assertTrue(enc.contains("subway|37.501000|126.700000|인천역"))
        assertFalse(enc.contains("잘못된좌표"))
        val dec = TransitMapIconPolicy.decode(enc)
        assertEquals(3, dec.size)
        val subwayPoi = dec.first { it.name == "인천역" }
        assertEquals("subway", subwayPoi.kind)
        assertEquals(TransitMapIconPolicy.KIND_BUS, dec.first { it.name == "시청앞" }.kind)
        val vis = TransitMapIconPolicy.visible(dec, 37.5000, 126.7000)
        assertEquals(2, vis.size) // 같은 종류 11m 겹침 → 하나만
        assertEquals("시청앞", vis[0].name)
        // 반경 밖은 제외
        assertTrue(TransitMapIconPolicy.visible(dec, 37.6000, 126.7000, radiusM = 100.0).isEmpty())
        // 깨진 문자열은 조용히 무시
        assertTrue(TransitMapIconPolicy.decode("bus|abc|def|x;garbage").isEmpty())
        // 승차 수단 판정
        assertEquals("bus", TransitVehiclePolicy.vehicleFor("bus"))
        assertEquals("subway", TransitVehiclePolicy.vehicleFor("subway"))
        assertEquals("train", TransitVehiclePolicy.vehicleFor("train"))
        assertEquals("", TransitVehiclePolicy.vehicleFor("WALK"))
        assertEquals("", TransitVehiclePolicy.vehicleFor(""))
        assertEquals("버스", TransitVehiclePolicy.label("bus"))
    }

    // ── 5. WALK-BUILDING-OUTLINE-01: 얇은 외곽선·랜드마크 ─────────────────

    @Test
    fun `V076_WALKMAP 도보는 솔리드 건물 금지·얇은 외곽선·가까운 랜드마크만 표시한다`() {
        assertFalse(WalkMapPolicy.BUILDING_FILL_ALLOWED)
        assertEquals(0, WalkMapPolicy.outlineFillAlpha(40))
        assertTrue(WalkMapPolicy.outlineStrokeAlpha(255) < 255)
        assertTrue(WalkMapPolicy.outlineStrokeWidth(1) <= 1.5f)
        assertTrue(WalkMapPolicy.BUILDING_OUTLINE_STROKE_PX <= 1.2f)
        assertTrue(WalkMapPolicy.WALK_TILE_ALPHA in 100..220)
        val items = listOf(
            LandmarkItem(37.5000, 126.7000, "관공서", "government"),
            LandmarkItem(37.5004, 126.7000, "서울역", "station"),
            LandmarkItem(37.5005, 126.7000, "3번 출구", "station"),
            LandmarkItem(37.5200, 126.7000, "먼곳", "famous")
        )
        val vis = WalkMapPolicy.visibleLandmarks(items, 37.5000, 126.7000, radiusM = 300.0)
        assertTrue(vis.any { it.name == "서울역" })
        assertTrue(vis.any { it.name == "3번 출구" })
        assertFalse(vis.any { it.name == "먼곳" })
        assertTrue(WalkMapPolicy.isExitName("3번 출구"))
        assertFalse(WalkMapPolicy.isExitName("서울역"))
    }

    // ── 6. 프로토콜 왕복: turnCleared · transitPois · transitVehicle ────────

    @Test
    fun `V076_PROTOCOL 새 상태 필드가 인코드·디코드 왕복한다`() {
        val enc = TransitMapIconPolicy.encode(listOf(TransitMapPoi("bus", 37.5000, 126.7000, "시청앞")))
        val msg = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 90f, speed = 3f, accuracy = 5f,
            turnCleared = true, transitPois = enc, transitVehicle = "bus"
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue(json.contains("\"tnClr\":true"))
        assertTrue(json.contains("\"trVh\":\"bus\""))
        assertTrue(json.contains("\"trPoi\""))
        val parsed = ProtocolCodec.decode(json)
        assertTrue(parsed is ParsedMessage.State)
        val st = (parsed as ParsedMessage.State).msg
        assertTrue(st.turnCleared)
        assertEquals("bus", st.transitVehicle)
        assertEquals(enc, st.transitPois)
        // 기본값은 생략된다(구버전 호환)
        val base = ProtocolCodec.encodeState(StateMessage(37.5, 126.7, 0f, 0f, 5f))
        assertFalse(base.contains("tnClr"))
        assertFalse(base.contains("trVh"))
        assertFalse(base.contains("trPoi"))
    }
}
