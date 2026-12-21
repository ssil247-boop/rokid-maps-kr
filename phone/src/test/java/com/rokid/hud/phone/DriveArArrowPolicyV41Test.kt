package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v4.1 **교차로 직진·좌회전·우회전 AR 모두 표시** — `DriveArArrowPolicy` 의
 * `straight` / `turn_left` / `turn_right` / `lane_left` / `lane_right` 모드 테스트.
 */
class DriveArArrowPolicyV41Test {

    private fun compute(
        maneuver: String,
        dist: Double,
        target: Float = 90f,
        heading: Float = 90f,
        laneChangeDir: Int = 0
    ) = DriveArArrowPolicy.compute(
        driving = true, navigating = true, switchOn = true, indoorParking = false,
        arrived = false, hasFix = true, maneuver = maneuver, distToTurnM = dist,
        targetBearingDeg = target, headingDeg = heading, speedKmh = 40f,
        laneChangeDir = laneChangeDir
    )

    @Test
    fun `교차로 직진은 straight 모드로 활성이고 상대각은 0이다`() {
        assertEquals("straight", DriveArArrowPolicy.MODE_STRAIGHT)
        val r = compute("straight", 80.0)
        assertTrue(r.active)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, r.mode)
        assertEquals(0, r.laneDir)
        assertEquals(0f, r.relativeBearingDeg, 1e-4f)
        assertTrue(DriveArArrowPolicy.isStraight(r.mode))
        assertFalse(DriveArArrowPolicy.isTurn(r.mode))
    }

    @Test
    fun `교차로 좌회전은 turn_left, 우회전은 turn_right 셰브론 곡선 모드다`() {
        assertEquals("turn_left", DriveArArrowPolicy.MODE_TURN_LEFT)
        assertEquals("turn_right", DriveArArrowPolicy.MODE_TURN_RIGHT)

        val right = compute("right", 50.0, target = 100f, heading = 90f)
        assertEquals(DriveArArrowPolicy.MODE_TURN_RIGHT, right.mode)
        assertEquals(1, right.laneDir)
        assertEquals(10f, right.relativeBearingDeg, 0.001f)
        assertTrue(DriveArArrowPolicy.isTurn(right.mode))
        assertFalse(DriveArArrowPolicy.isStraight(right.mode))

        val left = compute("left", 45.0, target = 70f, heading = 90f)
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, left.mode)
        assertEquals(-1, left.laneDir)
        assertEquals(-20f, left.relativeBearingDeg, 0.001f)

        // 유턴도 교차로 회전 셰브론
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, compute("uturn", 30.0).mode)
        // v5.8 (5): 교차로 임박 60m 밖이면 직진 셰브론
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute("left", 120.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute("right", 120.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute("right", 300.0).mode)
    }

    @Test
    fun `완만한 꺾임과 차선변경 방향은 lane_left lane_right 슬라이드 유도로 유지된다`() {
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, compute("slight right", 60.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_LANE_LEFT, compute("keep left", 60.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, compute("merge right", 80.0).mode)
        assertFalse(DriveArArrowPolicy.isTurn(DriveArArrowPolicy.MODE_LANE_LEFT))
        // 차선변경 방향을 직접 받으면 교차로 회전 중에도 lane_* 모드
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, compute("straight", -1.0, laneChangeDir = 1).mode)
        assertEquals(DriveArArrowPolicy.MODE_LANE_LEFT, compute("right", 80.0, laneChangeDir = -1).mode)
        assertEquals(1, compute("straight", -1.0, laneChangeDir = 1).laneDir)
        // 범위 밖·모르는 방향은 straight
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute("", 50.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute("arrive", 10.0).mode)
    }

    @Test
    fun `상대 각도 계산은 좌우 부호를 유지한다`() {
        // v5.9 (1): 40km/h 탄력 거리 50m 안으로 넣어 turn 모드가 되게 한다.
        val right = compute("right", 40.0, target = 120f, heading = 90f)
        assertTrue(right.relativeBearingDeg > 0f)
        val left = compute("left", 40.0, target = 60f, heading = 90f)
        assertTrue(left.relativeBearingDeg < 0f)
        // 정면 직진 모드는 상대각 0
        assertEquals(0f, compute("straight", 60.0, target = 150f, heading = 90f).relativeBearingDeg, 1e-4f)
    }
}
