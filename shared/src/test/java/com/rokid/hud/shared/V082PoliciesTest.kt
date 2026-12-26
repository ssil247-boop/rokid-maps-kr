package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ConfusingForkPolicy
import com.rokid.hud.shared.guide.DoubleJct
import com.rokid.hud.shared.guide.DoubleJctPolicy
import com.rokid.hud.shared.guide.JunctionComparePolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.LaneVoiceGuidancePolicy
import com.rokid.hud.shared.guide.RoadStructureIconPolicy
import com.rokid.hud.shared.guide.RouteDirectionGuardPolicy
import com.rokid.hud.shared.guide.RestArea
import com.rokid.hud.shared.guide.RestAreaPolicy
import com.rokid.hud.shared.guide.SignalDirectionCountdownPolicy
import com.rokid.hud.shared.guide.SpeedAlertCameraPolicy
import com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy
import com.rokid.hud.shared.protocol.LaneInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.82 공용 정책 회귀 테스트 —
 *  CONFUSING-FORK-NATIONWIDE-DIAGRAM-01 · ROUTE-DIRECTION-GUARD-ALL-01 · SIGNAL-DIRECTION-COUNTDOWN-01 ·
 *  CAM-PLAUSIBLE-GUARD-FIX-01 · LANE-TRIM-OFFSET-FIX-01 · REST-AREA-DIRECTION-GUARD-01 ·
 *  DOUBLE-JCT-EXIT-LABEL-REGEX-01 · 5거리 대각선 강조 · 고가 비교 좌우.
 */
class V082PoliciesTest {

    private fun lane(dirs: String, valid: Boolean = true) = LaneInfo(directions = dirs.split(";"), valid = valid)

    // ── #4 CONFUSING-FORK ──────────────────────────────────────────────

    @Test
    fun `V082_confusingFork 연속 우회전-좌회전 갈림과 구조물 분기를 감지하고 문구를 만든다`() {
        // 고속 연속 분기 — 첫째 직진 통과, 둘째 우측 진입
        val hw = ConfusingForkPolicy.detect(
            highway = true, structureKind = "", underpass = "", highwayEntry = "",
            instruction = "올림픽대로 진입", firstManeuver = "straight", secondManeuver = "turn_right", gapM = 60.0
        )
        assertNotNull(hw)
        assertEquals(ConfusingForkPolicy.KIND_HIGHWAY_CHAIN, hw!!.kind)
        assertEquals("right", hw.secondSide)
        assertEquals("", hw.firstSide)
        assertEquals("첫째 통과 → 둘째 우측 진입", hw.label)
        assertEquals(60, hw.gapM)
        assertEquals("잘못 진입 주의", ConfusingForkPolicy.CAUTION_TEXT)
        assertEquals("고속 연속 분기", ConfusingForkPolicy.kindLabel(hw.kind))

        // 연속 좌우 회전
        val chain = ConfusingForkPolicy.detect(
            highway = false, structureKind = "", underpass = "", highwayEntry = "",
            instruction = "", firstManeuver = "turn_left", secondManeuver = "turn_right", gapM = 40.0
        )
        assertNotNull(chain)
        assertEquals(ConfusingForkPolicy.KIND_CONSECUTIVE, chain!!.kind)
        assertEquals("첫째 좌측 → 둘째 우측", ConfusingForkPolicy.label("left", "right"))
        assertEquals("첫째 우측 → 둘째 좌측", ConfusingForkPolicy.label("right", "left"))

        // 지하차도 · 고가 · 대교
        assertEquals(
            ConfusingForkPolicy.KIND_UNDERPASS,
            ConfusingForkPolicy.detect(false, "", "enter", "", "지하차도 진입", "straight", "turn_left", 80.0)!!.kind
        )
        assertEquals(
            ConfusingForkPolicy.KIND_OVERPASS,
            ConfusingForkPolicy.detect(false, "overpass", "", "", "", "straight", "turn_right", 90.0)!!.kind
        )
        assertEquals(
            ConfusingForkPolicy.KIND_BRIDGE,
            ConfusingForkPolicy.detect(false, "bridge", "", "", "", "straight", "turn_right", 90.0)!!.kind
        )

        // 간격 밖 · 직진·도착 방향 · 첫째 없는 일반 교차로 → null
        assertNull(ConfusingForkPolicy.detect(true, "", "", "", "", "straight", "turn_right", 300.0))
        assertNull(ConfusingForkPolicy.detect(true, "", "", "", "", "straight", "turn_right", 2.0))
        assertNull(ConfusingForkPolicy.detect(true, "", "", "", "", "straight", "straight", 50.0))
        assertNull(ConfusingForkPolicy.detect(true, "", "", "", "", "straight", "arrive", 50.0))
        assertNull(ConfusingForkPolicy.detect(false, "", "", "", "", "straight", "turn_right", 50.0))
        assertNull(ConfusingForkPolicy.detect(false, "", "", "", "", "turn_left", "turn_right", -1.0))
    }

    // ── #6 ROUTE-DIRECTION-GUARD ──────────────────────────────────────

    @Test
    fun `V082_routeDirectionGuard 방위 미상 NaN 은 가드를 건너뛰고 경계 150m 는 범위 안이다`() {
        // 남→북 지하차도 구간 (p1 남, p2 북): 차량이 남쪽 포털 100m 아래에서 북진
        val p1Lat = 37.536944; val p1Lng = 126.734239
        val p2Lat = 37.538992; val p2Lng = 126.734239
        val carLat = p1Lat - 100.0 / 111_320.0; val carLng = p1Lng
        assertTrue(RouteDirectionGuardPolicy.spanGuides(carLat, carLng, 0.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false))
        // 반대(남진)면 포털이 뒤쪽 — 안내 금지
        assertFalse(RouteDirectionGuardPolicy.spanGuides(carLat, carLng, 180.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false))
        // 방위 미상(NaN) — 0°(북)으로 흘리지 않고 가드 건너뛰기(폴백 안내)
        assertTrue(RouteDirectionGuardPolicy.spanGuides(carLat, carLng, Double.NaN, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false))
        // 구간 안쪽 옆(가운데) — 진입로가 아니다
        val midLat = (p1Lat + p2Lat) / 2.0
        assertFalse(RouteDirectionGuardPolicy.spanGuides(midLat, carLng, 0.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false))
        // oneway 반대 — 반대편 진입로
        assertFalse(RouteDirectionGuardPolicy.spanGuides(carLat, carLng, 0.0, p2Lat, p2Lng, p1Lat, p1Lng, oneway = true))
        // 정확히 150.0m 앞 경계도 범위 안(eps)
        val edgeLat = p1Lat - 150.0 / 111_320.0
        assertTrue(RouteDirectionGuardPolicy.spanGuides(edgeLat, p1Lng, 0.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false))
        val farLat = p1Lat - 151.0 / 111_320.0
        assertFalse(RouteDirectionGuardPolicy.spanGuides(farLat, p1Lng, 0.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false))
        // 점 형태(카메라·알림) 앞/뒤
        assertTrue(RouteDirectionGuardPolicy.isAheadOfTravel(carLat, p1Lng, 0.0, p1Lat, p1Lng))
        assertFalse(RouteDirectionGuardPolicy.isAheadOfTravel(p2Lat, p1Lng, 0.0, p1Lat, p1Lng))
        assertTrue(RouteDirectionGuardPolicy.isAheadOfTravel(p2Lat, p1Lng, Double.NaN, p1Lat, p1Lng))
        // isOppositeOneway
        assertTrue(RouteDirectionGuardPolicy.isOppositeOneway(0.0, 180.0, true))
        assertFalse(RouteDirectionGuardPolicy.isOppositeOneway(0.0, 0.0, true))
        assertFalse(RouteDirectionGuardPolicy.isOppositeOneway(0.0, 180.0, false))
    }

    @Test
    fun `V082_underpassChooseGuideable 쌍굴 후보 중 진행 방향이 맞는 가까운 후보를 고른다`() {
        val p1Lat = 37.536944; val p1Lng = 126.734239
        val p2Lat = 37.538992; val p2Lng = 126.734239
        val carLat = p1Lat - 60.0 / 111_320.0; val carLng = p1Lng
        val northbound = UnderpassDirectionGuardPolicy.Candidate("북행 지하차도", p1Lat, p1Lng, 60.0, 0.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = true)
        val southbound = UnderpassDirectionGuardPolicy.Candidate("남행 지하차도", p2Lat, p2Lng, 300.0, 0.0, p2Lat, p2Lng, p1Lat, p1Lng, oneway = true)
        // 북진: 북행 후보가 가깝고 방향 맞음 — 단 남행 후보는 shouldGuide false
        val pick = UnderpassDirectionGuardPolicy.chooseGuideable(listOf(southbound, northbound), carLat, carLng, 0.0)
        assertEquals("북행 지하차도", pick?.name)
        // 남진: 둘 다 안내 불가 → null
        assertNull(UnderpassDirectionGuardPolicy.chooseGuideable(listOf(southbound, northbound), carLat, carLng, 180.0))
        // 방위 미상: 둘 다 통과 → 가장 가까운(북행)
        assertEquals("북행 지하차도", UnderpassDirectionGuardPolicy.chooseGuideable(listOf(southbound, northbound), carLat, carLng, Double.NaN)?.name)
        assertNull(UnderpassDirectionGuardPolicy.chooseGuideable(emptyList(), carLat, carLng, 0.0))
    }

    // ── #11 SIGNAL-DIRECTION-COUNTDOWN ───────────────────────────────

    @Test
    fun `V082_signalCountdown 로컬 카운트다운과 만료·교차로 앞뒤 판정`() {
        assertEquals(20, SignalDirectionCountdownPolicy.countdownRemainSec(20, 0))
        assertEquals(20, SignalDirectionCountdownPolicy.countdownRemainSec(20, 999))
        assertEquals(19, SignalDirectionCountdownPolicy.countdownRemainSec(20, 1_000))
        assertEquals(0, SignalDirectionCountdownPolicy.countdownRemainSec(20, 25_000))
        assertEquals(-1, SignalDirectionCountdownPolicy.countdownRemainSec(-1, 5_000))
        // 현시 종료 — 남은 초가 0이 되면 만료
        assertFalse(SignalDirectionCountdownPolicy.isReadingExpired(20, 19_000))
        assertTrue(SignalDirectionCountdownPolicy.isReadingExpired(20, 20_000))
        assertTrue(SignalDirectionCountdownPolicy.isReadingExpired(0, 0))
        assertFalse(SignalDirectionCountdownPolicy.isReadingExpired(-1, 100_000))

        val carLat = 37.50; val carLng = 127.00
        val turnLat = 37.50 + 60.0 / 111_320.0   // 북쪽 60m 앞 교차로
        assertTrue(SignalDirectionCountdownPolicy.isIntersectionAhead(carLat, carLng, 0f, turnLat, carLng))
        assertFalse(SignalDirectionCountdownPolicy.isIntersectionAhead(carLat, carLng, 180f, turnLat, carLng))
        // 120m 범위 밖 → 숨김
        val farLat = 37.50 + 200.0 / 111_320.0
        assertFalse(SignalDirectionCountdownPolicy.isIntersectionAhead(carLat, carLng, 0f, farLat, carLng))
        // 교차로 좌표를 모르면 · 방위 미상이면 기존 동작(표시)
        assertTrue(SignalDirectionCountdownPolicy.isIntersectionAhead(carLat, carLng, 180f, 0.0, 0.0))
        assertTrue(SignalDirectionCountdownPolicy.isIntersectionAhead(carLat, carLng, Float.NaN, turnLat, carLng))
    }

    // ── #8 CAM-PLAUSIBLE-GUARD ───────────────────────────────────────

    @Test
    fun `V082_cameraPlausible 보호구역 20~30 예외와 저속 바닥 30 회귀`() {
        // 고속국도(0) 에 램프 70 카메라 혼입 — cameraPlausible(70,0)=false → 허용 안 함
        assertFalse(SpeedAlertCameraPolicy.cameraLimitAcceptable(70, plausibleByCategory = false, protectedZone = 0, distM = 80.0))
        // 보호구역 20·30 카메라가 150m 안이면 예외로 허용
        assertTrue(SpeedAlertCameraPolicy.cameraLimitAcceptable(20, plausibleByCategory = false, protectedZone = 1, distM = 80.0))
        assertTrue(SpeedAlertCameraPolicy.cameraLimitAcceptable(30, plausibleByCategory = false, protectedZone = 1, distM = 150.0))
        assertFalse(SpeedAlertCameraPolicy.cameraLimitAcceptable(30, plausibleByCategory = false, protectedZone = 1, distM = 151.0))
        // 보호구역이 아니면 저속 20 은 그대로 탈락 · 0 이하는 탈락
        assertFalse(SpeedAlertCameraPolicy.cameraLimitAcceptable(20, plausibleByCategory = false, protectedZone = 0, distM = 50.0))
        assertFalse(SpeedAlertCameraPolicy.cameraLimitAcceptable(0, plausibleByCategory = true, protectedZone = 1, distM = 10.0))
        assertTrue(SpeedAlertCameraPolicy.cameraLimitAcceptable(50, plausibleByCategory = true, protectedZone = 0, distM = 80.0))

        // reconcileCameraLimit: 보호구역 20 은 30 바닥으로 되돌리지 않는다
        assertEquals(20, SpeedAlertCameraPolicy.reconcileCameraLimit(roadLimitKmh = 30, cameraLimitKmh = 20, cameraAhead = true, cameraDistM = 80.0, protectedZone = true))
        assertEquals(20, SpeedAlertCameraPolicy.reconcileCameraLimit(roadLimitKmh = 10, cameraLimitKmh = 20, cameraAhead = true, cameraDistM = 80.0, protectedZone = true))
        assertEquals(30, SpeedAlertCameraPolicy.reconcileCameraLimit(roadLimitKmh = 50, cameraLimitKmh = 30, cameraAhead = true, cameraDistM = 80.0, protectedZone = true))
        // 보호구역이 아닌 주차장 저속 카메라 20 은 기존대로 도로 제한 유지(바닥 30)
        assertEquals(50, SpeedAlertCameraPolicy.reconcileCameraLimit(roadLimitKmh = 50, cameraLimitKmh = 20, cameraAhead = true, cameraDistM = 80.0, protectedZone = false))
        // 기본 인자(protectedZone=false) 호환
        assertEquals(30, SpeedAlertCameraPolicy.reconcileCameraLimit(roadLimitKmh = 30, cameraLimitKmh = 50, cameraAhead = true, cameraDistM = 100.0))
        assertEquals(30, SpeedAlertCameraPolicy.LOW_SPEED_FLOOR_KMH)
    }

    // ── #22 LANE-TRIM-OFFSET ─────────────────────────────────────────

    @Test
    fun `V082_laneTrimOffset 7차선 우회전 5칸 절단 뒤 원래 차선 번호를 보존한다`() {
        val seven = List(7) { i -> if (i >= 5) lane("right") else lane("through") }
        val window = LaneGuidePolicy.laneCellsWithOffset("turn_right", seven)
        assertEquals(5, window.cells.size)
        assertEquals(2, window.offset)
        assertEquals(listOf("6", "7"), LaneGuidePolicy.usableLaneNumbers(window.cells, window.offset).map { it.toString() })
        assertEquals("6·7차선", LaneGuidePolicy.label(window.cells, window.offset))
        assertEquals("오른쪽 2개 차로", LaneGuidePolicy.laneSummaryLabel(window.cells, "turn_right", window.offset))
        // 옛 함수(laneCells) 는 절단된 칸만 돌려준다(호환)
        assertEquals(window.cells, LaneGuidePolicy.laneCells("turn_right", seven))
        // 5차선 이하는 offset 0
        val four = List(4) { i -> if (i >= 3) lane("right") else lane("through") }
        val w4 = LaneGuidePolicy.laneCellsWithOffset("turn_right", four)
        assertEquals(0, w4.offset)
        assertEquals("4차선", LaneGuidePolicy.label(w4.cells, w4.offset))
        // 음성 문구도 원래 번호(6·7차선)를 읽는다 — 예전에는 4·5차선으로 오안내
        val text = LaneVoiceGuidancePolicy.textFor("turn_right", seven)
        assertNotNull(text)
        assertTrue(text!!, text.contains("6·7차선"))
        assertFalse(text.contains("4·5차선"))
        // 왼쪽 회전은 앞에서 자르므로 offset 0 유지(1·2차선)
        val sevenLeft = List(7) { i -> if (i < 2) lane("left") else lane("through") }
        val wl = LaneGuidePolicy.laneCellsWithOffset("turn_left", sevenLeft)
        assertEquals(0, wl.offset)
        assertEquals(listOf(1, 2), LaneGuidePolicy.usableLaneNumbers(wl.cells, wl.offset))
    }

    // ── #19 REST-AREA-DIRECTION ──────────────────────────────────────

    @Test
    fun `V082_restAreaDirection 상하행 쌍 형상으로 진행 방향을 판정해 반대편 휴게소를 거른다`() {
        val up = RestArea("횡성(인천)", "영동선", "50", "상행", 37.464983, 128.135449, "일반휴게소")
        val down = RestArea("횡성(강릉)", "영동선", "50", "하행", 37.462755, 128.133969, "일반휴게소")
        val areas = listOf(up, down)
        assertEquals("횡성", RestAreaPolicy.baseName("횡성(인천)"))
        // 영동선 동쪽(강릉 방면, 90°) 주행 = 하행
        val carLat = 37.4626; val carLng = 128.1270
        assertEquals("하행", RestAreaPolicy.travelDirectionLabel(carLat, carLng, 90f, "영동고속도로", areas))
        // 서쪽(인천 방면, 270°) 주행 = 상행
        assertEquals("상행", RestAreaPolicy.travelDirectionLabel(carLat, carLng, 270f, "영동고속도로", areas))
        // 방위 미상 → 판정 불가(null)
        assertNull(RestAreaPolicy.travelDirectionLabel(carLat, carLng, null, "영동고속도로", areas))
        // 상행 판정이면 상행 휴게소만 후보 (서쪽으로 가는 차는 휴게소 동쪽에서 출발)
        val carUpLat = 37.4648; val carUpLng = 128.1440
        val aheadUp = RestAreaPolicy.nearestAhead(areas, carUpLat, carUpLng, 270f, "영동고속도로",
            directionLabel = RestAreaPolicy.travelDirectionLabel(carUpLat, carUpLng, 270f, "영동고속도로", areas))
        assertNotNull(aheadUp)
        assertEquals("상행", aheadUp!!.area.direction)
        val aheadDown = RestAreaPolicy.nearestAhead(areas, carLat, carLng, 90f, "영동고속도로",
            directionLabel = RestAreaPolicy.travelDirectionLabel(carLat, carLng, 90f, "영동고속도로", areas))
        assertNotNull(aheadDown)
        assertEquals("하행", aheadDown!!.area.direction)
    }

    // ── #21 DOUBLE-JCT EXIT LABEL ───────────────────────────────────

    @Test
    fun `V082_doubleJct exitLabel 앞말을 걷어내고 도식 위아래 라벨에 간격을 넣는다`() {
        assertEquals("서인천IC", DoubleJctPolicy.exitLabel("약 300m 앞 서인천IC"))
        assertEquals("용인JC", DoubleJctPolicy.exitLabel("우회전 후 용인JC"))
        assertEquals("가산IC", DoubleJctPolicy.exitLabel("가산IC"))
        assertEquals("42번 출구", DoubleJctPolicy.exitLabel("42번 출구로 진출"))
        assertEquals("", DoubleJctPolicy.exitLabel(""))
        val j = DoubleJct(firstSide = "right", secondSide = "left", gapM = 180, firstDistM = 320, firstLabel = "42번 출구", secondLabel = "43번 출구")
        assertEquals("43번 출구 · 이어서 180m", DoubleJctPolicy.diagramTopLabel(j))
        assertEquals("42번 출구", DoubleJctPolicy.diagramBottomLabel(j))
        assertEquals("이어서 180m", DoubleJctPolicy.gapLabel(j))
        assertEquals("이어서 180m", DoubleJctPolicy.diagramTopLabel(j.copy(secondLabel = "")))
        assertEquals("320m", DoubleJctPolicy.diagramBottomLabel(j.copy(firstLabel = "")))
        assertEquals("진출", DoubleJctPolicy.diagramBottomLabel(j.copy(firstLabel = "", firstDistM = -1)))
    }

    // ── #13·#14 5거리 대각선 강조 · 고가 비교 좌우 ───────────────────

    @Test
    fun `V082_junctionCompare 대각선 우회전은 3시 방향을 강조하고 고가 비교 좌우를 안내 방향과 맞춘다`() {
        assertEquals(3, JunctionComparePolicy.fiveWayHighlightIndex("slight_right", "대각선 오른쪽"))
        assertEquals(3, JunctionComparePolicy.fiveWayHighlightIndex("", "대각선 방향"))
        assertEquals(2, JunctionComparePolicy.fiveWayHighlightIndex("turn_right", "우회전"))
        assertEquals(0, JunctionComparePolicy.fiveWayHighlightIndex("turn_left", "좌회전"))
        assertEquals(1, JunctionComparePolicy.fiveWayHighlightIndex("straight", "직진"))
        assertEquals(3, JunctionComparePolicy.fiveWayHighlightIndex("", "대각선"))
        assertTrue(JunctionComparePolicy.overpassHighlightLeft("turn_left", "왼쪽 고가도로"))
        assertTrue(JunctionComparePolicy.overpassHighlightLeft("", "좌측"))
        assertFalse(JunctionComparePolicy.overpassHighlightLeft("turn_right", "고가도로"))
        // 구조물 아이콘 정책은 그대로 (대교/고가/터널)
        assertEquals(RoadStructureIconPolicy.BRIDGE, RoadStructureIconPolicy.kindOf("bridge", "", "", null))
    }
}
