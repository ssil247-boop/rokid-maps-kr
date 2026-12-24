package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CurvedTurnArrowPolicy
import com.rokid.hud.shared.guide.DemoSpeedPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.74 정책 회귀 테스트 (shared) —
 *  - DEMO-01: 모의주행 적정 속도(도로 제한속도·도로 종류·회전 접근 감속·구간 경계 연속)
 *  - ARROW-CURVE-01: 직진=곧은 화살표, 좌/우회전=각각 왼쪽·오른쪽으로 휘어진 곡선 화살표 기하
 */
class V074PoliciesTest {

    // ── DEMO-01: 모의주행 적정 속도 ────────────────────────────────────────

    @Test
    fun `V074_p1 도로 종류와 이동 수단에 맞는 순항 속도를 고른다`() {
        // 차량: 고속도로 100 · 이름 있는 간선 60 · 일반도로 50 · 실제 제한속도가 있으면 그 값
        assertEquals(100f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(roadClass = "highway"), "driving"), 0.001f)
        assertEquals(100f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(roadName = "경부고속도로"), "driving"), 0.001f)
        assertEquals(60f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(roadName = "만수로"), "driving"), 0.001f)
        assertEquals(50f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(), "driving"), 0.001f)
        assertEquals(30f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(roadName = "만수로", limitKmh = 30), "driving"), 0.001f)
        // 도보 4.5 · 자전거 18 · 대중교통 도보 4.5 / 버스 26 / 지하철·기차 36
        assertEquals(4.5f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(), "walking"), 0.001f)
        assertEquals(18f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(), "bicycle"), 0.001f)
        assertEquals(4.5f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(riding = false), "transit"), 0.001f)
        assertEquals(26f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(riding = true, transitType = "bus"), "transit"), 0.001f)
        assertEquals(36f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(riding = true, transitType = "subway"), "transit"), 0.001f)
        assertEquals(36f, DemoSpeedPolicy.cruiseKmh(DemoSpeedPolicy.Leg(riding = true, transitType = "TRAIN"), "transit"), 0.001f)
        // 제한속도 추정 — 차량만(도보·자전거·대중교통은 -1)
        assertEquals(100, DemoSpeedPolicy.estimateLimitKmh(DemoSpeedPolicy.Leg(roadClass = "highway"), "driving"))
        assertEquals(60, DemoSpeedPolicy.estimateLimitKmh(DemoSpeedPolicy.Leg(roadName = "인주대로"), "driving"))
        assertEquals(50, DemoSpeedPolicy.estimateLimitKmh(DemoSpeedPolicy.Leg(), "driving"))
        assertEquals(30, DemoSpeedPolicy.estimateLimitKmh(DemoSpeedPolicy.Leg(limitKmh = 30), "driving"))
        assertEquals(-1, DemoSpeedPolicy.estimateLimitKmh(DemoSpeedPolicy.Leg(roadClass = "highway"), "walking"))
    }

    @Test
    fun `V074_p2 회전 종류별 접근 감속 계수와 휘어짐 각도가 구분된다`() {
        assertEquals(1f, DemoSpeedPolicy.turnFactor("straight"), 1e-4f)
        assertEquals(1f, DemoSpeedPolicy.turnFactor("depart"), 1e-4f)
        assertFalse(DemoSpeedPolicy.isTurn("straight"))
        assertEquals(0.82f, DemoSpeedPolicy.turnFactor("slight_left"), 1e-4f)
        assertEquals(0.82f, DemoSpeedPolicy.turnFactor("slight_right"), 1e-4f)
        assertEquals(0.55f, DemoSpeedPolicy.turnFactor("left"), 1e-4f)
        assertEquals(0.55f, DemoSpeedPolicy.turnFactor("right"), 1e-4f)
        assertEquals(0.40f, DemoSpeedPolicy.turnFactor("sharp_left"), 1e-4f)
        assertEquals(0.32f, DemoSpeedPolicy.turnFactor("uturn"), 1e-4f)
        assertEquals(0.50f, DemoSpeedPolicy.turnFactor("roundabout"), 1e-4f)
        assertTrue(DemoSpeedPolicy.isTurn("left"))
        // 휘어짐 각도 — 직진 0, 좌 음수, 우 양수, 대각 45, 급 135, 유턴 180
        assertEquals(0, DemoSpeedPolicy.bendDeg("straight"))
        assertEquals(-45, DemoSpeedPolicy.bendDeg("slight_left"))
        assertEquals(45, DemoSpeedPolicy.bendDeg("slight_right"))
        assertEquals(-90, DemoSpeedPolicy.bendDeg("left"))
        assertEquals(90, DemoSpeedPolicy.bendDeg("right"))
        assertEquals(-135, DemoSpeedPolicy.bendDeg("sharp_left"))
        assertEquals(135, DemoSpeedPolicy.bendDeg("sharp_right"))
        assertEquals(180, DemoSpeedPolicy.bendDeg("uturn"))
    }

    @Test
    fun `V074_p3 구간 속도는 회전 직전 감속하고 인접 구간과 끊기지 않으며 도착에서 0이 된다`() {
        // 50 → 우회전 → 60(간선) → 좌회전 → 100(고속) → 도착
        val cruises = floatArrayOf(50f, 60f, 100f)
        val speeds = DemoSpeedPolicy.legSpeeds(cruises, listOf("right", "left", "straight"))
        assertEquals(3, speeds.size)
        // 첫 구간은 순항 속도로 출발
        assertEquals(50f, speeds[0][0], 0.001f)
        // 우회전 직전: min(50,60) × 0.55 = 27.5
        assertEquals(27.5f, speeds[0][1], 0.01f)
        // 다음 구간은 그 속도에서 이어 출발
        assertEquals(speeds[0][1], speeds[1][0], 0.001f)
        // 좌회전 직전: min(60,100) × 0.55 = 33
        assertEquals(33f, speeds[1][1], 0.01f)
        assertEquals(speeds[1][1], speeds[2][0], 0.001f)
        // 마지막 구간 끝(도착) = 0
        assertEquals(0f, speeds[2][1], 0.001f)
        // 회전이 없으면 감속 없음
        val flat = DemoSpeedPolicy.legSpeeds(floatArrayOf(60f, 60f), listOf("straight", "arrive"))
        assertEquals(60f, flat[0][1], 0.001f)
        assertEquals(60f, flat[1][0], 0.001f)
        // 도보는 회전 계수가 곱해져도 도보 속도보다 커지지 않는다(하한 12km/h 미적용)
        val walk = DemoSpeedPolicy.legSpeeds(floatArrayOf(4.5f, 4.5f), listOf("right", "arrive"))
        assertTrue(walk[0][1] <= 4.5f && walk[0][1] > 0f)
        // 급회전·유턴이 우회전보다 더 느리다
        val sharp = DemoSpeedPolicy.legSpeeds(floatArrayOf(60f, 60f), listOf("sharp_left", "arrive"))
        val uturn = DemoSpeedPolicy.legSpeeds(floatArrayOf(60f, 60f), listOf("uturn", "arrive"))
        assertTrue(sharp[0][1] < 33f)
        assertTrue(uturn[0][1] < sharp[0][1])
    }

    // ── ARROW-CURVE-01: 곡선형 회전 화살표 ────────────────────────────────

    @Test
    fun `V074_p4 직진은 곧은 화살표, 좌회전은 왼쪽, 우회전은 오른쪽으로 휘어진다`() {
        assertEquals(CurvedTurnArrowPolicy.Kind.STRAIGHT, CurvedTurnArrowPolicy.kindOf("straight"))
        assertEquals(CurvedTurnArrowPolicy.Kind.STRAIGHT, CurvedTurnArrowPolicy.kindOf("depart"))
        assertEquals(CurvedTurnArrowPolicy.Kind.LEFT, CurvedTurnArrowPolicy.kindOf("left"))
        assertEquals(CurvedTurnArrowPolicy.Kind.RIGHT, CurvedTurnArrowPolicy.kindOf("right"))
        assertEquals(CurvedTurnArrowPolicy.Kind.SLIGHT_LEFT, CurvedTurnArrowPolicy.kindOf("slight_left"))
        assertEquals(CurvedTurnArrowPolicy.Kind.SLIGHT_RIGHT, CurvedTurnArrowPolicy.kindOf("slight_right"))
        assertEquals(CurvedTurnArrowPolicy.Kind.SHARP_LEFT, CurvedTurnArrowPolicy.kindOf("sharp_left"))
        assertEquals(CurvedTurnArrowPolicy.Kind.SHARP_RIGHT, CurvedTurnArrowPolicy.kindOf("sharp_right"))

        val straight = CurvedTurnArrowPolicy.shape(CurvedTurnArrowPolicy.Kind.STRAIGHT)
        // 직진: 세로 줄기(x 변화 0), 화살촉은 위(0°)
        assertEquals(0f, straight.sx, 1e-4f)
        assertEquals(0f, straight.ex, 1e-4f)
        assertEquals(0f, straight.tipHeadingDeg(), 1e-3f)
        // 좌회전: 줄기 끝·화살촉이 시작보다 왼쪽(x 음수), 화살촉은 왼쪽(-90°)을 가리킨다
        val left = CurvedTurnArrowPolicy.shape(CurvedTurnArrowPolicy.Kind.LEFT)
        assertTrue(left.ex < left.sx)
        assertTrue(left.tipX < left.ex)
        assertEquals(-90f, left.tipHeadingDeg(), 1.0f)
        assertEquals(-90, left.bendDeg)
        // 우회전: 좌회전의 좌우 대칭 — 줄기 끝·화살촉이 오른쪽(x 양수), 화살촉은 오른쪽(+90°)
        val right = CurvedTurnArrowPolicy.shape(CurvedTurnArrowPolicy.Kind.RIGHT)
        assertTrue(right.ex > right.sx)
        assertTrue(right.tipX > right.ex)
        assertEquals(90f, right.tipHeadingDeg(), 1.0f)
        assertEquals(90, right.bendDeg)
        assertEquals(-left.sx, right.sx, 1e-4f)
        assertEquals(-left.tipX, right.tipX, 1e-4f)
        // 대각선 45°, 급회전 135° — 휘어짐·화살촉 방향으로 구분된다
        val slightL = CurvedTurnArrowPolicy.shape(CurvedTurnArrowPolicy.Kind.SLIGHT_LEFT)
        val sharpL = CurvedTurnArrowPolicy.shape(CurvedTurnArrowPolicy.Kind.SHARP_LEFT)
        assertEquals(-45, slightL.bendDeg)
        assertEquals(-135, sharpL.bendDeg)
        assertTrue(slightL.tipHeadingDeg() in -70f..-30f)
        assertTrue(sharpL.tipHeadingDeg() in -170f..-100f)
        // 모든 화살표는 상자(-0.5..0.5) 안에 들어온다 — 셀 밖으로 잘리지 않는다
        for (k in CurvedTurnArrowPolicy.Kind.entries) {
            val s = CurvedTurnArrowPolicy.shape(k)
            assertTrue("$k 상자", s.fitsBox())
        }
    }
}
