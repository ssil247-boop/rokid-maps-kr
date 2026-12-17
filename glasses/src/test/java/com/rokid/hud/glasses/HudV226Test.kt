package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v2.26 **자차 화살표 회전** 단위 테스트.
 *
 * 사용자 요청(2026-12-17): *"내비 차모양 대신하는 화살표모양도 길안내 좌,우회전에 맞게 모양도 회전해야지."*
 *
 * 검증:
 *  - 곧은 길에서는 화살표가 위(0°)를 가리킨다
 *  - 다음 회전이 **좌회전**이면 왼쪽(음수), **우회전**이면 오른쪽(양수)으로 꺾인다
 *  - 회전 지점에 가까울수록 꺾임이 커지고(0m에서 최대), 150m 밖에서는 꺾지 않는다
 *  - 지도가 돌아가 있어도(방위 ≠ 0) 실제 진행 방향 기준으로 계산된다
 *  - 유턴(180°)처럼 큰 회전도 좌우 50° 안에서 읽을 수 있게 제한된다
 *  - 경로선(웨이포인트)에서 진행 방향·회전 후 방향을 뽑아낸다
 */
class HudV226Test {

    private val mPerDegLat = 111_320.0

    /** 시작점에서 북쪽/동쪽으로 오프셋한 좌표. */
    private fun offset(lat: Double, lng: Double, northM: Double, eastM: Double): Waypoint =
        Waypoint(
            lat + northM / mPerDegLat,
            lng + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(lat)))
        )

    private val baseLat = 37.4563
    private val baseLng = 126.7052

    /** 북쪽 200m → 동쪽 200m 로 꺾이는 우회전 경로. */
    private fun rightTurnRoute(): List<Waypoint> = listOf(
        offset(baseLat, baseLng, 0.0, 0.0),
        offset(baseLat, baseLng, 100.0, 0.0),
        offset(baseLat, baseLng, 200.0, 0.0),
        offset(baseLat, baseLng, 200.0, 100.0),
        offset(baseLat, baseLng, 200.0, 200.0)
    )

    /** 북쪽 200m → 서쪽 200m 로 꺾이는 좌회전 경로. */
    private fun leftTurnRoute(): List<Waypoint> = listOf(
        offset(baseLat, baseLng, 0.0, 0.0),
        offset(baseLat, baseLng, 100.0, 0.0),
        offset(baseLat, baseLng, 200.0, 0.0),
        offset(baseLat, baseLng, 200.0, -100.0),
        offset(baseLat, baseLng, 200.0, -200.0)
    )

    // ── 각도 유틸 ───────────────────────────────────────────────────────

    @Test
    fun `방위는 0에서 360도로 정규화된다`() {
        assertEquals(0.0, HudRenderPolicy.normalizeHeadingDeg(0.0), 0.001)
        assertEquals(10.0, HudRenderPolicy.normalizeHeadingDeg(370.0), 0.001)
        assertEquals(350.0, HudRenderPolicy.normalizeHeadingDeg(-10.0), 0.001)
        assertEquals(180.0, HudRenderPolicy.normalizeHeadingDeg(540.0), 0.001)
    }

    @Test
    fun `두 방위의 차이는 최단 회전량이다`() {
        assertEquals(90.0, HudRenderPolicy.signedDeltaDeg(0.0, 90.0), 0.001)
        assertEquals(-90.0, HudRenderPolicy.signedDeltaDeg(0.0, 270.0), 0.001)
        assertEquals(-10.0, HudRenderPolicy.signedDeltaDeg(350.0, 340.0), 0.001)
        assertEquals(10.0, HudRenderPolicy.signedDeltaDeg(355.0, 5.0), 0.001)
    }

    @Test
    fun `북쪽과 동쪽 방위를 계산한다`() {
        assertEquals(0.0, HudRenderPolicy.headingDeg(baseLat, baseLng, baseLat + 0.001, baseLng), 0.5)
        assertEquals(90.0, HudRenderPolicy.headingDeg(baseLat, baseLng, baseLat, baseLng + 0.001), 1.5)
        assertEquals(180.0, HudRenderPolicy.headingDeg(baseLat, baseLng, baseLat - 0.001, baseLng), 0.5)
        assertEquals(270.0, HudRenderPolicy.headingDeg(baseLat, baseLng, baseLat, baseLng - 0.001), 1.5)
    }

    // ── 곧은 길 ─────────────────────────────────────────────────────────

    @Test
    fun `곧은 길에서는 화살표가 위를 가리킨다`() {
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 0.0,
            distToTurnM = 50.0,
            maneuver = "straight"
        )
        assertEquals(0.0, angle, 0.001)
    }

    @Test
    fun `진행 방향과 지도 방위가 다르면 그 차이만큼 돈다`() {
        // 지도는 북쪽 고정(0°), 경로는 동쪽으로 진행 → 화살표는 오른쪽(90°)
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 90.0,
            maneuver = ""
        )
        assertEquals(90.0, angle, 0.001)
        // 지도가 진행 방위(90°)로 돌아가 있으면 다시 위(0°)
        val rotated = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 90.0,
            travelHeadingDeg = 90.0,
            maneuver = ""
        )
        assertEquals(0.0, rotated, 0.001)
    }

    // ── 우회전 ─────────────────────────────────────────────────────────

    @Test
    fun `우회전이 가까워지면 화살표가 오른쪽으로 꺾인다`() {
        val far = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 90.0,
            distToTurnM = 150.0,
            maneuver = "right"
        )
        val near = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 90.0,
            distToTurnM = 60.0,
            maneuver = "right"
        )
        val atTurn = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 90.0,
            distToTurnM = 0.0,
            maneuver = "right"
        )
        assertEquals("150m — 아직 꺾지 않는다", 0.0, far, 0.001)
        assertTrue("60m — 오른쪽으로 꺾인다($near)", near > 5.0)
        assertTrue("가까울수록 더 꺾인다($near → $atTurn)", atTurn > near)
        assertEquals("회전 지점에서 최대 우회전", HudRenderPolicy.ARROW_MAX_SWING_DEG, atTurn, 0.001)
    }

    // ── 좌회전 ─────────────────────────────────────────────────────────

    @Test
    fun `좌회전이 가까워지면 화살표가 왼쪽으로 꺾인다`() {
        val near = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 270.0,
            distToTurnM = 40.0,
            maneuver = "left"
        )
        val atTurn = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 270.0,
            distToTurnM = 0.0,
            maneuver = "left"
        )
        assertTrue("40m — 왼쪽으로 꺾인다($near)", near < -5.0)
        assertEquals("회전 지점에서 최대 좌회전", -HudRenderPolicy.ARROW_MAX_SWING_DEG, atTurn, 0.001)
        // 좌우가 뒤집히지 않는다 — 좌회전은 음수, 우회전은 양수
        val right = HudRenderPolicy.playerArrowAngleDeg(0.0, 0.0, 90.0, 0.0, maneuver = "right")
        assertTrue(right > 0.0)
    }

    @Test
    fun `교차로 집중 모드에서는 거리와 상관없이 회전 방향으로 꺾는다`() {
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 90.0,
            distToTurnM = -1.0,
            focused = true,
            maneuver = "right"
        )
        assertEquals(HudRenderPolicy.ARROW_MAX_SWING_DEG, angle, 0.001)
    }

    @Test
    fun `직진 안내에서는 회전 후 방향이 있어도 꺾지 않는다`() {
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 90.0,
            distToTurnM = 20.0,
            maneuver = "straight"
        )
        assertEquals(0.0, angle, 0.001)
    }

    @Test
    fun `유턴처럼 큰 회전도 최대 각도 안에서 읽을 수 있게 제한된다`() {
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = 180.0,
            distToTurnM = 0.0,
            maneuver = "uturn"
        )
        assertTrue("최대 각도 이하($angle)", abs(angle) <= HudRenderPolicy.ARROW_MAX_SWING_DEG + 0.001)
        assertTrue("유턴은 왼쪽 계열로 꺾인다($angle)", angle < 0.0)
    }

    @Test
    fun `회전 후 방향을 모르면 진행 방향 그대로 그린다`() {
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = 0.0,
            turnExitHeadingDeg = null,
            distToTurnM = 30.0
        )
        assertEquals(0.0, angle, 0.001)
    }

    // ── 경로선에서 방향 뽑기 ────────────────────────────────────────────

    @Test
    fun `경로선에서 지금 달리는 방향을 뽑는다`() {
        val route = rightTurnRoute()
        // 첫 구간(북쪽 100m) 중간
        val heading = HudRenderPolicy.routeTangentHeadingDeg(route, offset(baseLat, baseLng, 50.0, 0.0).latitude,
            offset(baseLat, baseLng, 50.0, 0.0).longitude)
        assertNotNull(heading)
        assertEquals(0.0, heading!!, 1.0)
        // 꺾은 뒤(동쪽 구간) 중간
        val after = HudRenderPolicy.routeTangentHeadingDeg(
            route,
            offset(baseLat, baseLng, 200.0, 50.0).latitude,
            offset(baseLat, baseLng, 200.0, 50.0).longitude
        )
        assertEquals(90.0, after!!, 1.0)
    }

    @Test
    fun `회전 지점에서 나가는 방향을 뽑는다`() {
        val right = rightTurnRoute()
        val exitRight = HudRenderPolicy.turnExitHeadingDeg(
            right,
            offset(baseLat, baseLng, 200.0, 0.0).latitude,
            offset(baseLat, baseLng, 200.0, 0.0).longitude
        )
        assertEquals("우회전 → 동쪽", 90.0, exitRight!!, 2.0)

        val left = leftTurnRoute()
        val exitLeft = HudRenderPolicy.turnExitHeadingDeg(
            left,
            offset(baseLat, baseLng, 200.0, 0.0).latitude,
            offset(baseLat, baseLng, 200.0, 0.0).longitude
        )
        assertEquals("좌회전 → 서쪽", 270.0, exitLeft!!, 2.0)
    }

    @Test
    fun `경로선으로 계산한 좌우회전이 실제 회전 방향과 같다`() {
        val right = rightTurnRoute()
        val turn = offset(baseLat, baseLng, 200.0, 0.0)
        val rightAngle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = HudRenderPolicy.routeTangentHeadingDeg(
                right, offset(baseLat, baseLng, 150.0, 0.0).latitude,
                offset(baseLat, baseLng, 150.0, 0.0).longitude
            ),
            turnExitHeadingDeg = HudRenderPolicy.turnExitHeadingDeg(right, turn.latitude, turn.longitude),
            distToTurnM = 50.0,
            maneuver = "right"
        )
        assertTrue("우회전은 오른쪽($rightAngle)", rightAngle > 5.0)

        val left = leftTurnRoute()
        val leftAngle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = HudRenderPolicy.routeTangentHeadingDeg(
                left, offset(baseLat, baseLng, 150.0, 0.0).latitude,
                offset(baseLat, baseLng, 150.0, 0.0).longitude
            ),
            turnExitHeadingDeg = HudRenderPolicy.turnExitHeadingDeg(left, turn.latitude, turn.longitude),
            distToTurnM = 50.0,
            maneuver = "left"
        )
        assertTrue("좌회전은 왼쪽($leftAngle)", leftAngle < -5.0)
    }

    @Test
    fun `경로선이 없으면 진행 방향을 쓰지 않고 0도로 둔다`() {
        val angle = HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = 0.0,
            travelHeadingDeg = null,
            turnExitHeadingDeg = null
        )
        assertEquals(0.0, angle, 0.001)
        assertEquals(null, HudRenderPolicy.routeTangentHeadingDeg(emptyList(), baseLat, baseLng))
        assertEquals(null, HudRenderPolicy.routeTangentHeadingDeg(listOf(Waypoint(baseLat, baseLng)), baseLat, baseLng))
    }
}
