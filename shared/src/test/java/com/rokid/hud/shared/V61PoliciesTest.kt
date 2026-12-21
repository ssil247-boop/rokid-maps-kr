package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.HudAdaptivePolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.RouteMessage
import com.rokid.hud.shared.protocol.StateMessage
import com.rokid.hud.shared.protocol.SummaryMessage
import com.rokid.hud.shared.protocol.SummaryPoint
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v6.1 공용 회귀 테스트 — N-03(원 방향 분리) · N-07(TTS 우선순위) · N-10(NaN 가드). */
class V61PoliciesTest {

    // ── N-03: 표시용 gatedManeuver 와 차선 강조용 rawManeuver 분리 ─────────────
    @Test
    fun `N_03 50kmh 110m 좌회전에서 표시는 straight 여도 차선 강조는 left 를 유지한다`() {
        // v6.2: 턴 게이트 전환 거리 97.2m(+0.5초 예측 6.9m) → 110m 는 게이트 밖(straight)
        assertEquals("straight", ElasticDisplayPolicy.gatedManeuverForDisplay("left", 110.0, 50.0))
        // 차선 그림 범위: 50km/h 111.1m → 110m 는 차선 표시 범위 안
        assertTrue(ElasticDisplayPolicy.withinLaneRange(50.0, 110.0))
        // 안경은 rawManeuver("left")를 차선 강조에 쓴다 → 'L' 유지
        assertEquals("L", LaneGuidePolicy.emphasizedCell("L", "left"))
        assertEquals("L", LaneGuidePolicy.emphasizedCell("L", "left"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("L", "straight"))
        assertEquals(listOf("L", "L", "-"), LaneGuidePolicy.emphasizeCells(listOf("L", "L", "S"), "left"))
        assertEquals(listOf("-", "-", "S"), LaneGuidePolicy.emphasizeCells(listOf("L", "L", "S"), "straight"))
    }

    @Test
    fun `N_03 StateMessage 가 stateManeuver 와 rawManeuver 를 함께 왕복한다`() {
        val msg = StateMessage(
            37.5, 127.0, 90f, 13.9f, 8f,
            distToNextStep = 80.0,
            laneTurns = "L,L,S",
            stateManeuver = "straight",
            rawManeuver = "left"
        )
        val encoded = ProtocolCodec.encodeState(msg)
        val parsed = ProtocolCodec.decode(encoded) as ParsedMessage.State
        assertEquals("straight", parsed.msg.stateManeuver)
        assertEquals("left", parsed.msg.rawManeuver)
        assertEquals("L,L,S", parsed.msg.laneTurns)
        // rawManeuver 없는 구버전 메시지도 기본 빈 문자열로 안전
        val old = ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 0f, 5f, stateManeuver = "left"))
        assertEquals("", (ProtocolCodec.decode(old) as ParsedMessage.State).msg.rawManeuver)
    }

    // ── N-07: TTS 게이트 priority 배선 ──────────────────────────────────────
    @Test
    fun `N_07 지금 곧 임박 안내는 1_5초 최소간격에 드롭되지 않는다`() {
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("지금 좌회전하세요."))
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("곧 우회전입니다."))
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("잠시 후 어린이보호구역입니다."))
        assertFalse(HudAdaptivePolicy.isPriorityAnnouncement("300미터 앞 좌회전입니다."))

        val gate = HudAdaptivePolicy.TtsGate()
        assertTrue(gate.allow("300미터 앞 좌회전입니다.", 1_000L))
        // 다른 일반 문장은 1.5초 안이라 드롭
        assertFalse(gate.allow("300미터 앞 우회전입니다.", 2_200L))
        // 임박 안내(priority=true)는 1.5초 안이어도 통과
        assertTrue(gate.allow("지금 좌회전하세요.", 2_200L, priority = HudAdaptivePolicy.isPriorityAnnouncement("지금 좌회전하세요.")))
        // 같은 문장 중복은 priority 여도 차단(20초)
        assertFalse(gate.allow("지금 좌회전하세요.", 3_000L, priority = true))
    }

    // ── N-10: encodeState turnLat/turnLng · encodeRoute/Summary NaN 방어 ─────
    @Test
    fun `N_10 turnLat turnLng 가 NaN 이어도 State 메시지가 유실되지 않는다`() {
        val msg = StateMessage(
            37.5, 127.0, 0f, 5f, 5f,
            turnLat = Double.NaN,
            turnLng = Double.POSITIVE_INFINITY
        )
        val encoded = ProtocolCodec.encodeState(msg)
        val parsed = ProtocolCodec.decode(encoded) as ParsedMessage.State
        assertEquals(0.0, parsed.msg.turnLat, 1e-9)
        assertEquals(0.0, parsed.msg.turnLng, 1e-9)
        assertEquals(37.5, parsed.msg.latitude, 1e-9)

        // 정상 좌표는 그대로 실린다
        val ok = ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 5f, 5f, turnLat = 37.51, turnLng = 127.01))
        val okParsed = ProtocolCodec.decode(ok) as ParsedMessage.State
        assertEquals(37.51, okParsed.msg.turnLat, 1e-9)
        assertEquals(127.01, okParsed.msg.turnLng, 1e-9)
    }

    @Test
    fun `N_10 encodeRoute 와 encodeSummary 의 NaN 좌표 거리도 예외 없이 인코딩된다`() {
        val route = RouteMessage(
            waypoints = listOf(Waypoint(Double.NaN, 127.0), Waypoint(37.5, 127.01)),
            totalDistance = Double.NaN,
            totalDuration = Double.POSITIVE_INFINITY
        )
        val routeJson = ProtocolCodec.encodeRoute(route)
        assertTrue(routeJson.isNotBlank())
        val summary = SummaryMessage(
            points = listOf(SummaryPoint("walk", "도보", "120m", Double.NaN)),
            totalDistance = Double.NaN,
            totalDuration = Double.NaN
        )
        assertTrue(ProtocolCodec.encodeSummary(summary).isNotBlank())
    }
}
