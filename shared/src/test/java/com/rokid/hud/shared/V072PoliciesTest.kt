package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.TurnBendPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.72 공용 정책 테스트 — V072-MANEUVER:
 * 경로선(우측 미니맵)이 회전 지점에서 꺾이는 각도([TurnBendPolicy])와
 * 중앙 화살표를 경로선 기하에 맞추는 규칙([CenterManeuverPolicy.alignWithMapGeometry]).
 */
class V072PoliciesTest {

    // 실주행 제보 좌표(봉오대로 부근) 기준
    private val wp0 = Waypoint(37.5300, 126.7200)
    private val wp1 = Waypoint(37.5310, 126.7200) // 북쪽으로 111m

    @Test
    fun `V072_MANEUVER 직진 경로는 꺾임 0도 - 거의 직진이다`() {
        val wps = listOf(wp0, wp1, Waypoint(37.5320, 126.7200))
        val d = TurnBendPolicy.exitDeltaDeg(wps, 37.5310, 126.7200)
        assertNotNull(d)
        assertTrue("직진 꺾임 0도", kotlin.math.abs(d!!) < 1.0)
        assertTrue(TurnBendPolicy.isNearStraight(d))
    }

    @Test
    fun `V072_MANEUVER 오른쪽 45도·왼쪽 45도 꺾임은 대각선 유지다`() {
        val right = listOf(wp0, wp1, Waypoint(37.531635, 126.720800))
        val dr = TurnBendPolicy.exitDeltaDeg(right, 37.5310, 126.7200)!!
        assertTrue("오른쪽 +45도 근처 ($dr)", dr > 35.0 && dr < 55.0)
        assertFalse(TurnBendPolicy.isNearStraight(dr))

        val left = listOf(wp0, wp1, Waypoint(37.531635, 126.719200))
        val dl = TurnBendPolicy.exitDeltaDeg(left, 37.5310, 126.7200)!!
        assertTrue("왼쪽 -45도 근처 ($dl)", dl < -35.0 && dl > -55.0)
        assertFalse(TurnBendPolicy.isNearStraight(dl))
    }

    @Test
    fun `V072_MANEUVER 경로선이 없거나 점이 부족하면 모른다(null)`() {
        assertNull(TurnBendPolicy.exitDeltaDeg(listOf(wp0, wp1), 37.5310, 126.7200))
        assertNull(TurnBendPolicy.exitDeltaDeg(emptyList(), 37.5310, 126.7200))
        // 회전 지점 좌표가 비어 있으면 모른다
        assertNull(TurnBendPolicy.exitDeltaDeg(listOf(wp0, wp1, Waypoint(37.5320, 126.7200)), 0.0, 0.0))
    }

    @Test
    fun `V072_MANEUVER normalizedDelta 는 -180~180 으로 정규화한다`() {
        assertEquals(0.0, TurnBendPolicy.normalizedDelta(0.0), 0.001)
        assertEquals(90.0, TurnBendPolicy.normalizedDelta(450.0), 0.001)
        assertEquals(-90.0, TurnBendPolicy.normalizedDelta(270.0), 0.001)
        assertEquals(-90.0, TurnBendPolicy.normalizedDelta(-90.0), 0.001)
    }

    @Test
    fun `V072_MANEUVER 우측지도 경로선이 거의 직진이면 중앙 화살표를 직진으로 내린다`() {
        assertEquals("straight", CenterManeuverPolicy.alignWithMapGeometry("left", 8.0))
        assertEquals("straight", CenterManeuverPolicy.alignWithMapGeometry("slight_right", -12.0))
        // 좌/우 반전은 하지 않는다 — 기하가 반대여도 기존 안내 유지
        assertEquals("left", CenterManeuverPolicy.alignWithMapGeometry("left", 60.0))
        assertEquals("right", CenterManeuverPolicy.alignWithMapGeometry("right", -60.0))
        // 기하를 모르면 기존 유지
        assertEquals("left", CenterManeuverPolicy.alignWithMapGeometry("left", null))
        // 유턴·회전교차로·도착·출발은 건드리지 않는다
        assertEquals("uturn", CenterManeuverPolicy.alignWithMapGeometry("uturn", 0.0))
        assertEquals("roundabout", CenterManeuverPolicy.alignWithMapGeometry("roundabout", 0.0))
        assertEquals("arrive", CenterManeuverPolicy.alignWithMapGeometry("arrive", 0.0))
        assertEquals("depart", CenterManeuverPolicy.alignWithMapGeometry("depart", 0.0))
        // 이미 직진이면 그대로
        assertEquals("straight", CenterManeuverPolicy.alignWithMapGeometry("straight", 45.0))
    }

    @Test
    fun `V072_MANEUVER isSlightManeuver 는 slight·keep 계열만 본다`() {
        assertTrue(TurnBendPolicy.isSlightManeuver("slight_left"))
        assertTrue(TurnBendPolicy.isSlightManeuver("slight_right"))
        assertTrue(TurnBendPolicy.isSlightManeuver("keep_right"))
        assertFalse(TurnBendPolicy.isSlightManeuver("left"))
        assertFalse(TurnBendPolicy.isSlightManeuver("straight"))
        assertFalse(TurnBendPolicy.isSlightManeuver(null))
    }
}
