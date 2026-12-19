package com.rokid.hud.shared

import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.SignalDisplayPolicy
import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.ProtocolConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 (#12 · #14 · #17) 공유 계층 단위 테스트.
 *
 *  - #12: 직진 안내에서 겸용 차선(SR)의 우회전 화살표가 굵게 강조되지 않는다
 *  - #14: 방향 키(left/right/uturn/straight) 하나로 3분할 중앙·AR·차선폭·차선 강조가 통일된다
 *  - #17: 신호 배지가 인천 TOD 추정값에 `·추정` 을 붙이고 출처 라벨을 구분한다
 *  - State 메시지 v5.2 필드(stateManeuver·roadAlert*·signalEstimated·signalSource)가 왕복 인코딩된다
 */
class LaneGuidePolicyV52Test {

    private fun lane(vararg dirs: String, valid: Boolean = true) = LaneInfo(dirs.toList(), valid)

    // ── #12: 직진 안내 작은 차선 정보의 우회전 진하게 표시 오류 ──────────────

    @Test
    fun `직진 안내 - 겸용 차선 SR 은 S 만 남아 우회전이 강조되지 않는다`() {
        val lanes = listOf(
            lane("straight"), lane("straight"), lane("straight"), lane("straight", "right")
        )
        val cells = LaneGuidePolicy.laneCells("straight", lanes)
        assertEquals(listOf("S", "S", "S", "S"), cells)

        // 어떤 형태로 들어와도(이전 저장·오버라이드 SR 포함) 직진 안내 강조는 S 하나뿐
        assertEquals("S", LaneGuidePolicy.emphasizedCell("SR", "straight"))
        assertEquals("S", LaneGuidePolicy.emphasizedCell("SL", "straight"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("R", "straight"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("L", "straight"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("-", "straight"))
        assertEquals("↑", LaneGuidePolicy.glyph(LaneGuidePolicy.emphasizedCell("SR", "straight")))
        assertFalse(LaneGuidePolicy.glyph(LaneGuidePolicy.emphasizedCell("SR", "straight")).contains("↱"))
    }

    @Test
    fun `직진 안내 - 고정 차선 정규화 normalizeForManeuver 는 SR 을 S 로 바꾼다`() {
        assertEquals("S,S,S,S", LaneGuidePolicy.normalizeForManeuver("S,S,S,SR", "straight"))
        // 좌회전·우회전 안내에서는 겸용 차선을 그대로 둔다(해당 방향이 강조)
        assertEquals("SL,SL,-,-", LaneGuidePolicy.normalizeForManeuver("SL,SL,-,-", "left"))
        assertEquals("-,SR", LaneGuidePolicy.normalizeForManeuver("S,SR", "right"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("S", "right"))
        assertEquals("SR", LaneGuidePolicy.emphasizedCell("SR", "right"))
    }

    @Test
    fun `직진 안내 - 우회전 전용 차선은 강조하지 않는다`() {
        val lanes = listOf(lane("straight"), lane("right"), lane("straight"))
        val cells = LaneGuidePolicy.laneCells("straight", lanes)
        assertEquals(listOf("S", "-", "S"), cells)
        assertEquals(listOf(1, 3), LaneGuidePolicy.recommendedLaneNumbers(cells))
    }

    // ── #14: 방향 키 통일 ─────────────────────────────────────────────────

    @Test
    fun `안내 방향 키 - 좌회전 우회전 유턴 직진 네 가지로 정리한다`() {
        assertEquals("left", LaneGuidePolicy.directionKey("turn_left"))
        assertEquals("left", LaneGuidePolicy.directionKey("left"))
        assertEquals("right", LaneGuidePolicy.directionKey("turn_right"))
        assertEquals("right", LaneGuidePolicy.directionKey("right"))
        assertEquals("uturn", LaneGuidePolicy.directionKey("uturn"))
        assertEquals("uturn", LaneGuidePolicy.directionKey("u_turn"))
        assertEquals("straight", LaneGuidePolicy.directionKey("straight"))
        assertEquals("straight", LaneGuidePolicy.directionKey("ramp"))
        assertEquals("straight", LaneGuidePolicy.directionKey(null))
        assertEquals("straight", LaneGuidePolicy.directionKey(""))
    }

    @Test
    fun `방향별 강조 - 좌회전 안내는 SL 차선만, 우회전 안내는 SR 차선만 강조한다`() {
        assertEquals(listOf("SL", "-", "-"), LaneGuidePolicy.emphasizeCells(listOf("SL", "S", "SR"), "left"))
        assertEquals(listOf("-", "-", "SR"), LaneGuidePolicy.emphasizeCells(listOf("SL", "S", "SR"), "right"))
        assertEquals(listOf("-", "U", "-"), LaneGuidePolicy.emphasizeCells(listOf("S", "U", "SR"), "uturn"))
        assertEquals(listOf("S", "S", "S"), LaneGuidePolicy.emphasizeCells(listOf("SL", "S", "SR"), "straight"))
    }

    // ── #17: 신호 표시 — 실시간 vs TOD 추정 구분 ────────────────────────────

    @Test
    fun `신호 배지 - 서울 실시간은 색과 남은 초, 인천 TOD 추정은 추정 표시`() {
        assertEquals("[▲ 진행 35s]", SignalDisplayPolicy.badgeText("green", 35, estimated = false))
        assertEquals("[■ 정지 12s]", SignalDisplayPolicy.badgeText("red", 12, estimated = false))
        assertEquals("[● 황색]", SignalDisplayPolicy.badgeText("yellow", -1, estimated = false))
        // 실시간 값은 estimated=false 에서 추정 표시가 없다
        assertFalse(SignalDisplayPolicy.badgeText("green", 20, estimated = false).contains("추정"))
        // TOD 추정: 색을 단정하지 않는다 (state="tod")
        val tod = SignalDisplayPolicy.badgeText("tod", 18, estimated = true)
        assertTrue(tod.contains("추정"))
        assertTrue(tod.contains("18s"))
        assertFalse(tod.contains("진행"))
        assertFalse(tod.contains("정지"))
        assertTrue(SignalDisplayPolicy.isActive("tod"))
    }

    @Test
    fun `신호 출처 라벨 - 서울과 인천 TOD 를 솔직히 구분한다`() {
        assertEquals("서울 T Data 실시간", SignalDisplayPolicy.sourceLabel("seoul", false))
        assertEquals("인천 경찰청 TOD 계획표 추정", SignalDisplayPolicy.sourceLabel("incheon_tod", true))
        assertTrue(SignalDisplayPolicy.sourceLabel("incheon_tod", true).contains("추정"))
    }

    // ── State 프로토콜 v5.2 필드 왕복 ───────────────────────────────────────

    @Test
    fun `State 메시지 v5 내신 필드가 인코딩 후 그대로 복원된다`() {
        val msg = com.rokid.hud.shared.protocol.StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 120f, speed = 8f, accuracy = 5f,
            speedLimitKmh = 50, distToNextStep = 180.0, stateManeuver = "turn_left",
            roadAlertKind = "construction", roadAlertText = "", roadAlertDistM = 120,
            signalState = "tod", signalRemainSec = 18, signalLabel = "3현시",
            signalEstimated = true, signalSource = "incheon_tod"
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertEquals("turn_left", decoded.stateManeuver)
        assertEquals("construction", decoded.roadAlertKind)
        assertEquals(120, decoded.roadAlertDistM)
        assertEquals("tod", decoded.signalState)
        assertEquals(18, decoded.signalRemainSec)
        assertEquals(true, decoded.signalEstimated)
        assertEquals("incheon_tod", decoded.signalSource)
        assertEquals(ProtocolConstants.FIELD_STATE_MANEUVER, "mvS")
        assertEquals(ProtocolConstants.FIELD_ROAD_ALERT_KIND, "raK")
    }
}
