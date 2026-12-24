package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.IntermediatePoint
import com.rokid.hud.shared.guide.IntermediatePointsPolicy
import com.rokid.hud.shared.guide.LaneVoiceGuidancePolicy
import com.rokid.hud.shared.guide.LaneVoiceTracker
import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.StateMessage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.73 정책 회귀 테스트 —
 *  - CENTER-01: 우측 미니맵 진출 방향 SSOT 중앙 화살표 정렬 · 중간 경유 지점 문구
 *  - LANE-01: 공개 차선 자료 기반 차선별 안내 음성(자료 없으면 침묵, 스텝당 1회, 쿨다운)
 *  - 프로토콜: lanePublic / viaPoints 직렬화·역직렬화(구버전 호환)
 */
class V073PoliciesTest {

    // ── CENTER-01: alignWithMapDirection ─────────────────────────────────
    @Test
    fun `V073_p1 우측 미니맵 진출 방향이 거의 직진이면 중앙 화살표도 직진이다`() {
        assertEquals("straight", CenterManeuverPolicy.alignWithMapDirection("left", 8.0))
        assertEquals("straight", CenterManeuverPolicy.alignWithMapDirection("slight_right", -15.0))
        assertEquals("straight", CenterManeuverPolicy.alignWithMapDirection("right", 20.0))
    }

    @Test
    fun `V073_p2 지도 경로선 방향이 안내와 다르면 우측 미니맵 방향을 따른다`() {
        // 안내 right 인데 경로선은 왼쪽으로 꺾임 → 지도 방향(left)
        assertEquals("left", CenterManeuverPolicy.alignWithMapDirection("right", -70.0))
        // 안내 left 인데 경로선은 오른쪽 → right
        assertEquals("right", CenterManeuverPolicy.alignWithMapDirection("left", 70.0))
        // 45° 미만은 대각선
        assertEquals("slight_right", CenterManeuverPolicy.alignWithMapDirection("left", 30.0))
        assertEquals("slight_left", CenterManeuverPolicy.alignWithMapDirection("right", -30.0))
        // 같은 쪽이면 기존 안내 표기(대각선 포함) 유지
        assertEquals("slight_left", CenterManeuverPolicy.alignWithMapDirection("slight_left", -60.0))
        assertEquals("left", CenterManeuverPolicy.alignWithMapDirection("left", -90.0))
    }

    @Test
    fun `V073_p3 도착·출발·유턴·회전교차로·명시적 직진·각도 미상은 기하로 덮지 않는다`() {
        assertEquals("arrive", CenterManeuverPolicy.alignWithMapDirection("arrive", 90.0))
        assertEquals("depart", CenterManeuverPolicy.alignWithMapDirection("depart", 90.0))
        assertEquals("uturn", CenterManeuverPolicy.alignWithMapDirection("uturn", 0.0))
        assertEquals("roundabout", CenterManeuverPolicy.alignWithMapDirection("roundabout", 90.0))
        assertEquals("straight", CenterManeuverPolicy.alignWithMapDirection("straight", 90.0))
        assertEquals("left", CenterManeuverPolicy.alignWithMapDirection("left", null))
        assertEquals("left", CenterManeuverPolicy.alignWithMapDirection("left", Double.NaN))
    }

    // ── CENTER-01: 중간 경유 지점 ──────────────────────────────────────────
    @Test
    fun `V073_p4 경유 지점은 가까운 순 최대 2곳만 남기고 일반 안내 단어는 버린다`() {
        val pts = listOf(
            IntermediatePoint("직진", 50),
            IntermediatePoint("계산역", 900),
            IntermediatePoint("가정교차로", 300),
            IntermediatePoint("가정교차로", 320),
            IntermediatePoint("너무먼곳", 9000),
            IntermediatePoint("", 100)
        )
        val cleaned = IntermediatePointsPolicy.sanitize(pts)
        assertEquals(listOf("가정교차로", "계산역"), cleaned.map { it.name })
        assertEquals("가정교차로 · 계산역", IntermediatePointsPolicy.label(pts))
    }

    @Test
    fun `V073_p5 경유 지점이 없으면 빈 문자열이고 이름이 길면 뒤 지점을 버린다`() {
        assertEquals("", IntermediatePointsPolicy.label(emptyList()))
        assertEquals("", IntermediatePointsPolicy.label(listOf(IntermediatePoint("도착", 10))))
        // 18자 상한 — 앞 지점이 길면 뒤 지점은 버린다
        val long = IntermediatePointsPolicy.label(
            listOf(IntermediatePoint("가나다라마바사아자차카타파하", 100), IntermediatePoint("계산역", 200))
        )
        assertEquals("가나다라마바사아자차카타파하", long)
    }

    // ── LANE-01: 차선별 음성 안내 ─────────────────────────────────────────
    private fun lane(vararg dirs: String, valid: Boolean = true) = LaneInfo(dirs.toList(), valid)

    @Test
    fun `V073_p6 공개 차선 자료가 없거나 방향이 비면 안내 문장을 만들지 않는다`() {
        assertNull(LaneVoiceGuidancePolicy.textFor("left", emptyList()))
        assertNull(LaneVoiceGuidancePolicy.textFor("left", listOf(LaneInfo(emptyList(), true))))
        assertNull(LaneVoiceGuidancePolicy.textFor("left", listOf(LaneInfo(listOf("left"), valid = false))))
    }

    @Test
    fun `V073_p7 차선별 허용 방향을 간결하게 읽는다`() {
        val lanes = listOf(lane("left"), lane("left"), lane("straight"), lane("right"))
        val text = LaneVoiceGuidancePolicy.textFor("left", lanes)
        assertEquals("1·2차선 좌회전, 3차선 직진, 4차선 우회전입니다.", text)
        // 복합 방향(직진+우회전)
        val mixed = LaneVoiceGuidancePolicy.textFor("right", listOf(lane("straight", "right"), lane("straight")))
        assertEquals("1차선 직진·우회전, 2차선 직진입니다.", mixed)
    }

    @Test
    fun `V073_p8 차선 묶음이 많으면 이번 회전 권장 차선만 짧게 말한다`() {
        // 5개 차선이 모두 다른 방향 → 46자 초과 → 권장 차선(좌회전 포함 차선)만
        val lanes = listOf(
            lane("uturn"), lane("left"), lane("straight"), lane("right"), lane("straight")
        )
        val text = LaneVoiceGuidancePolicy.textFor("left", lanes)!!
        assertTrue("짧게 줄여야 함: $text", text.length <= 46)
        assertTrue(text, text.contains("좌회전은") && text.contains("2차선"))
        assertFalse("기본값을 지어내면 안 됨: $text", text.contains("1차선"))
    }

    @Test
    fun `V073_p9 차선 안내는 스텝당 한 번, 쿨다운 안에서는 다시 말하지 않는다`() {
        val tracker = LaneVoiceTracker()
        val lanes = listOf(lane("left"), lane("straight"), lane("right"))
        val first = tracker.announce(3, "left", lanes, 80.0, 50.0, 1_000L)
        assertEquals("1차선 좌회전, 2차선 직진, 3차선 우회전입니다.", first)
        // 같은 스텝 두 번째 → 없음
        assertNull(tracker.announce(3, "left", lanes, 60.0, 50.0, 9_000L))
        // 다음 스텝이지만 쿨다운(6초) 안 → 없음
        assertNull(tracker.announce(4, "left", lanes, 80.0, 50.0, 3_000L))
        // 쿨다운 지나면 다음 스텝 안내
        val next = tracker.announce(4, "left", lanes, 80.0, 50.0, 8_000L)
        assertEquals(first, next)
        // 탄력 차선 범위 밖(50km/h → 약 111m)이면 안내하지 않는다
        val fresh = LaneVoiceTracker()
        assertNull(fresh.announce(5, "left", lanes, 200.0, 50.0, 1_000L))
        // 차선 자료가 없으면 쿨다운과 무관하게 절대 안내하지 않는다
        assertNull(fresh.announce(5, "left", emptyList(), 50.0, 50.0, 2_000L))
    }

    // ── 프로토콜: lanePublic · viaPoints ─────────────────────────────────
    @Test
    fun `V073_p10 lanePublic 과 viaPoints 는 true·비어있지 않을 때만 싣고 역직렬화한다`() {
        val msg = StateMessage(
            37.5, 127.0, 0f, 0f, 5f,
            laneTurns = "L,L,S", lanePublic = true, viaPoints = "가정교차로 · 계산역"
        )
        val json = JSONObject(ProtocolCodec.encodeState(msg))
        assertTrue(json.optBoolean(ProtocolConstants.FIELD_LANE_PUBLIC, false))
        assertEquals("가정교차로 · 계산역", json.optString(ProtocolConstants.FIELD_VIA_POINTS, ""))
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertTrue(decoded.lanePublic)
        assertEquals("가정교차로 · 계산역", decoded.viaPoints)

        // 기본값이면 필드 자체를 생략한다(구버전 호환)
        val plain = JSONObject(ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 0f, 5f)))
        assertFalse(plain.has(ProtocolConstants.FIELD_LANE_PUBLIC))
        assertFalse(plain.has(ProtocolConstants.FIELD_VIA_POINTS))
        val decPlain = (ProtocolCodec.decode(ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 0f, 5f))) as ParsedMessage.State).msg
        assertFalse(decPlain.lanePublic)
        assertEquals("", decPlain.viaPoints)
    }
}
