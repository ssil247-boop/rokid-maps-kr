package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CenterTurnClearPolicy
import com.rokid.hud.shared.guide.DemoKeyPointPolicy
import com.rokid.hud.shared.guide.SpeedAlertCameraPolicy
import com.rokid.hud.shared.guide.TransitMapIconPolicy
import com.rokid.hud.shared.guide.TurnLookaheadPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.77 공용 정책 회귀 테스트 (shared) —
 *  TURN-SPEED-LOOKAHEAD-01 · CLEAR-DEPART-TEXT-01 · SPEED-ALERT-CAM-ONLY-01 ·
 *  WALK-TRANSIT-DEMO-ICON-01(라벨) · BATTERY-VISIBILITY-01(프로토콜).
 */
class V077PoliciesTest {

    // ── 1. TURN-SPEED-LOOKAHEAD-01: 속도별 탄력 거리 ──────────────────────────

    @Test
    fun `V077_1 속도 구간별 다음 회전 표시 거리가 도보-저속-시내-고속-고속도로 순으로 커진다`() {
        // v0.81 (TURN-ARROW-SPEED-ADAPTIVE-DIST-01): 지도 자동 확대와 같은 3개 속도 구간 — 저속 200m · 중속 500m · 고속 800m
        // 도보 40m · 저속(<40) 200m · 중속(40~79) 500m · 고속(≥80) 800m
        assertEquals(40.0, TurnLookaheadPolicy.lookaheadM(4.5, walking = true), 0.001)
        assertEquals(200.0, TurnLookaheadPolicy.lookaheadM(4.5, walking = false), 0.001) // 차량 저속 구간은 200m
        assertEquals(200.0, TurnLookaheadPolicy.lookaheadM(20.0), 0.001)
        assertEquals(200.0, TurnLookaheadPolicy.lookaheadM(39.9), 0.001)
        assertEquals(500.0, TurnLookaheadPolicy.lookaheadM(40.0), 0.001)
        assertEquals(500.0, TurnLookaheadPolicy.lookaheadM(50.0), 0.001)
        assertEquals(500.0, TurnLookaheadPolicy.lookaheadM(79.0), 0.001)
        assertEquals(800.0, TurnLookaheadPolicy.lookaheadM(80.0), 0.001)
        assertEquals(800.0, TurnLookaheadPolicy.lookaheadM(110.0), 0.001)
        assertEquals(800.0, TurnLookaheadPolicy.lookaheadM(140.0), 0.001)
        // 단조 증가
        assertTrue(TurnLookaheadPolicy.lookaheadM(4.5, true) < TurnLookaheadPolicy.lookaheadM(20.0))
        assertTrue(TurnLookaheadPolicy.lookaheadM(20.0) < TurnLookaheadPolicy.lookaheadM(50.0))
        assertTrue(TurnLookaheadPolicy.lookaheadM(50.0) < TurnLookaheadPolicy.lookaheadM(80.0))
        assertEquals("walk", TurnLookaheadPolicy.tierName(4.5, true))
        assertEquals("low", TurnLookaheadPolicy.tierName(20.0))
        assertEquals("city", TurnLookaheadPolicy.tierName(50.0))
        assertEquals("highway", TurnLookaheadPolicy.tierName(90.0))
        assertEquals("highway", TurnLookaheadPolicy.tierName(120.0))
    }

    @Test
    fun `V077_2 탄력 거리 전에는 직진-중립, 안이면 글씨와 화살표가 함께 바뀐다`() {
        // 도보 40m: 50m 밖은 보이지 않고 30m 안이면 보인다
        assertFalse(TurnLookaheadPolicy.aheadVisible(4.5, 50, "left", walking = true))
        assertTrue(TurnLookaheadPolicy.aheadVisible(4.5, 30, "left", walking = true))
        // 시내 50km/h: 500m 밖은 false, 450m 면 true
        assertFalse(TurnLookaheadPolicy.aheadVisible(50.0, 550, "right"))
        assertTrue(TurnLookaheadPolicy.aheadVisible(50.0, 450, "right"))
        // 고속 100km/h: 800m 는 보이고 50km/h 에서는 같은 800m 가 안 보인다 / 고속 상한은 800m (v0.81 3구간 통일)
        assertTrue(TurnLookaheadPolicy.aheadVisible(100.0, 800, "exit"))
        assertFalse(TurnLookaheadPolicy.aheadVisible(50.0, 800, "exit"))
        assertTrue(TurnLookaheadPolicy.aheadVisible(120.0, 750, "exit"))
        assertFalse(TurnLookaheadPolicy.aheadVisible(120.0, 900, "exit"))
        // 직진·출발·도착 maneuver 는 ahead 로 쓰지 않는다
        assertFalse(TurnLookaheadPolicy.isTurnLikeManeuver("straight"))
        assertFalse(TurnLookaheadPolicy.isTurnLikeManeuver("depart"))
        assertFalse(TurnLookaheadPolicy.isTurnLikeManeuver("arrive"))
        assertFalse(TurnLookaheadPolicy.isTurnLikeManeuver(""))
        assertTrue(TurnLookaheadPolicy.isTurnLikeManeuver("left"))
        assertTrue(TurnLookaheadPolicy.isTurnLikeManeuver("uturn"))
        assertTrue(TurnLookaheadPolicy.isTurnLikeManeuver("roundabout"))

        // 직진 스텝: 탄력 거리 밖이면 현재 문장·직진 유지
        val farInstr = TurnLookaheadPolicy.decideInstruction(
            "직진 — 만수로", "straight", turnCleared = false,
            aheadManeuver = "left", aheadInstruction = "좌회전 — 인천시청", aheadDistM = 800,
            speedKmh = 50.0
        )
        val farMv = TurnLookaheadPolicy.decideManeuver(
            "직진 — 만수로", "straight", turnCleared = false,
            aheadManeuver = "left", aheadDistM = 800, speedKmh = 50.0,
            gatedCurrentManeuver = "straight"
        )
        assertEquals("직진 — 만수로", farInstr)
        assertEquals("straight", farMv)

        // 탄력 거리 안(450m)이면 글씨·화살표가 함께 좌회전으로
        val nearInstr = TurnLookaheadPolicy.decideInstruction(
            "직진 — 만수로", "straight", turnCleared = false,
            aheadManeuver = "left", aheadInstruction = "좌회전 — 인천시청", aheadDistM = 450,
            speedKmh = 50.0
        )
        val nearMv = TurnLookaheadPolicy.decideManeuver(
            "직진 — 만수로", "straight", turnCleared = false,
            aheadManeuver = "left", aheadDistM = 450, speedKmh = 50.0,
            gatedCurrentManeuver = "straight"
        )
        assertEquals("좌회전 — 인천시청", nearInstr)
        assertEquals("left", nearMv)
    }

    @Test
    fun `V077_3 회전 통과 뒤에는 지난 글씨-화살표가 즉시 사라지고 다음 회전은 탄력 거리 안에서만 보인다`() {
        // 통과 직후, 다음 회전이 800m(시내 500m 밖) → 지난 문구 제거(빈 문자열) + 직진
        val instr = TurnLookaheadPolicy.decideInstruction(
            "좌회전 — 인천시청", "left", turnCleared = true,
            aheadManeuver = "right", aheadInstruction = "우회전 — 시청역", aheadDistM = 800,
            speedKmh = 50.0
        )
        assertEquals("", instr)
        val mv = TurnLookaheadPolicy.decideManeuver(
            "좌회전 — 인천시청", "left", turnCleared = true,
            aheadManeuver = "right", aheadDistM = 800, speedKmh = 50.0
        )
        assertEquals("straight", mv)
        // 다음 회전이 300m 안 → 글씨·화살표 함께 다음 회전으로
        assertEquals(
            "우회전 — 시청역",
            TurnLookaheadPolicy.decideInstruction(
                "좌회전 — 인천시청", "left", turnCleared = true,
                aheadManeuver = "right", aheadInstruction = "우회전 — 시청역", aheadDistM = 300, speedKmh = 50.0
            )
        )
        assertEquals(
            "right",
            TurnLookaheadPolicy.decideManeuver(
                "좌회전 — 인천시청", "left", turnCleared = true,
                aheadManeuver = "right", aheadDistM = 300, speedKmh = 50.0
            )
        )
        // 도보: 35m 면 보이고 60m 면 안 보인다
        assertEquals(
            "우회전 — 스타벅스",
            TurnLookaheadPolicy.decideInstruction(
                "우회전 — 스타벅스", "right", turnCleared = true,
                aheadManeuver = "right", aheadInstruction = "우회전 — 스타벅스", aheadDistM = 35, speedKmh = 4.5, walking = true
            )
        )
        assertEquals(
            "",
            TurnLookaheadPolicy.decideInstruction(
                "우회전 — 스타벅스", "right", turnCleared = true,
                aheadManeuver = "right", aheadInstruction = "우회전 — 스타벅스", aheadDistM = 60, speedKmh = 4.5, walking = true
            )
        )
    }

    // ── 2. CLEAR-DEPART-TEXT-01: 출발 글자 제거 ──────────────────────────────

    @Test
    fun `V077_4 출발 스텝은 출발 완료 신호가 오면 지워지고 직진 문장은 유지된다`() {
        // 출발 스텝 판별
        assertTrue(TurnLookaheadPolicy.isDepartStep("출발 — 봉오대로", "depart"))
        assertTrue(TurnLookaheadPolicy.isDepartStep("출발", "depart"))
        assertTrue(TurnLookaheadPolicy.isDepartStep("아무거나", "depart"))
        assertFalse(TurnLookaheadPolicy.isDepartStep("좌회전 — 만수로", "left"))
        assertFalse(TurnLookaheadPolicy.isDepartStep("직진 — 봉오대로", "straight"))
        // 출발 전(turnCleared=false): 그대로 표시
        assertEquals(
            "출발 — 봉오대로",
            TurnLookaheadPolicy.decideInstruction(
                "출발 — 봉오대로", "depart", turnCleared = false,
                aheadManeuver = "", aheadInstruction = "", aheadDistM = -1, speedKmh = 0.0
            )
        )
        // 출발 완료(turnCleared=true): 지난 출발 글자 제거
        assertEquals(
            "",
            TurnLookaheadPolicy.decideInstruction(
                "출발 — 봉오대로", "depart", turnCleared = true,
                aheadManeuver = "", aheadInstruction = "", aheadDistM = -1, speedKmh = 20.0
            )
        )
        assertEquals("", CenterTurnClearPolicy.clearPassedInstruction("출발 — 봉오대로", true))
        assertEquals("출발 — 봉오대로", CenterTurnClearPolicy.clearPassedInstruction("출발 — 봉오대로", false))
        // 직진 문장은 turnCleared 여도 유지(지난 회전 문구만 지운다)
        assertEquals("직진 — 봉오대로", CenterTurnClearPolicy.clearPassedInstruction("직진 — 봉오대로", true))
        // 출발 완료 + 전방 회전이 탄력 거리 안(저속 200m 안 150m) → 다음 회전 문장
        assertEquals(
            "좌회전 — 계양대로",
            TurnLookaheadPolicy.decideInstruction(
                "출발 — 봉오대로", "depart", turnCleared = true,
                aheadManeuver = "left", aheadInstruction = "좌회전 — 계양대로", aheadDistM = 150, speedKmh = 25.0
            )
        )
        // 출발 스텝 화살표도 직진(중립)
        assertEquals(
            "straight",
            TurnLookaheadPolicy.decideManeuver(
                "출발 — 봉오대로", "depart", turnCleared = false,
                aheadManeuver = "", aheadDistM = -1, speedKmh = 0.0, gatedCurrentManeuver = "depart"
            )
        )
    }

    // ── 3. SPEED-ALERT-CAM-ONLY-01: 카메라 없으면 과속 경고음 무음 ────────────

    @Test
    fun `V077_5 카메라 없음-초과는 무음, 유효 카메라-초과는 경고, 범위 밖-억제분은 무음이다`() {
        // 카메라 없음 + 과속 → 무음
        assertFalse(SpeedAlertCameraPolicy.shouldWarn(overSpeed = true, cameraZoneSpeeding = false, cameraAhead = false, cameraDistM = -1.0))
        assertEquals("no_camera", SpeedAlertCameraPolicy.silentReason(true, false, false, -1.0))
        // 카메라 있음(250m, 300m 안) + 과속 → 경고
        assertTrue(SpeedAlertCameraPolicy.shouldWarn(true, false, cameraAhead = true, cameraDistM = 250.0))
        assertEquals("", SpeedAlertCameraPolicy.silentReason(true, false, true, 250.0))
        // 카메라가 경고 범위(300m) 밖(600m) → 무음
        assertFalse(SpeedAlertCameraPolicy.shouldWarn(true, false, true, 600.0))
        assertEquals("camera_out_of_range", SpeedAlertCameraPolicy.silentReason(true, false, true, 600.0))
        // 카메라 제한 기준 과속(cameraZoneSpeeding)은 카메라가 곧 있으므로 경고
        assertTrue(SpeedAlertCameraPolicy.shouldWarn(overSpeed = false, cameraZoneSpeeding = true, cameraAhead = true, cameraDistM = 120.0))
        // 삭제·억제된 카메라는 목록에서 빠져 cameraAhead=false → 무음
        assertFalse(SpeedAlertCameraPolicy.shouldWarn(true, false, cameraAhead = false, cameraDistM = -1.0))
        // 과속이 아니면 이유는 not_overspeed
        assertEquals("not_overspeed", SpeedAlertCameraPolicy.silentReason(false, false, false, -1.0))
        assertEquals(300.0, SpeedAlertCameraPolicy.ALERT_RANGE_M, 0.001)
    }

    // ── 4. WALK-TRANSIT-DEMO-ICON-01: 도보 모의주행 핵심 지점만 ────────────────

    @Test
    fun `V077_6 도보 모의주행은 방향 전환-횡단보도-승하차-도착만 남기고 직진은 합친다`() {
        assertTrue(DemoKeyPointPolicy.isWalkingKeyStep("횡단보도 건너기 — 만수로", "straight"))
        assertTrue(DemoKeyPointPolicy.isWalkingKeyStep("우회전 — 스타벅스", "right"))
        assertTrue(DemoKeyPointPolicy.isWalkingKeyStep("유턴", "uturn"))
        assertTrue(DemoKeyPointPolicy.isWalkingKeyStep("목적지 도착", "arrive"))
        assertTrue(DemoKeyPointPolicy.isWalkingKeyStep("시청앞 정류장 승차", "straight", boardingNext = true))
        assertTrue(DemoKeyPointPolicy.isWalkingKeyStep("직진 — 만수로", "straight", firstOfWalkRun = true))
        assertFalse(DemoKeyPointPolicy.isWalkingKeyStep("직진 — 만수로", "straight"))
        assertFalse(DemoKeyPointPolicy.isWalkingKeyStep("계속 직진", "straight"))

        // 구간 5개 중 0(출발), 2(횡단보도), 4(좌회전)만 핵심 → 1·3 은 뒤 핵심 구간에 합쳐진다
        data class Leg(val s: Double, val e: Double, val key: Boolean, val name: String)
        val legs = listOf(
            Leg(0.0, 100.0, true, "start"),
            Leg(100.0, 200.0, false, "straight1"),
            Leg(200.0, 300.0, true, "cross"),
            Leg(300.0, 450.0, false, "straight2"),
            Leg(450.0, 500.0, true, "left")
        )
        val pruned = DemoKeyPointPolicy.prune(
            legs, isKey = { _, l -> l.key }, startOf = { it.s }, endOf = { it.e },
            merged = { l, s, e -> l.copy(s = s, e = e) }
        )
        assertEquals(listOf("start", "cross", "left"), pruned.map { it.name })
        assertEquals(100.0, pruned[1].s, 0.001)   // straight1 을 흡수해 100 에서 시작
        assertEquals(300.0, pruned[1].e, 0.001)
        assertEquals(300.0, pruned[2].s, 0.001)   // straight2 를 흡수해 300 에서 시작
        assertEquals(500.0, pruned[2].e, 0.001)
        // 뒤에 핵심이 없는 꼬리 직진은 앞 핵심 구간의 끝을 늘려 흡수
        val tail = listOf(
            Leg(0.0, 100.0, true, "start"),
            Leg(100.0, 160.0, false, "tail")
        )
        val prunedTail = DemoKeyPointPolicy.prune(
            tail, isKey = { _, l -> l.key }, startOf = { it.s }, endOf = { it.e },
            merged = { l, s, e -> l.copy(s = s, e = e) }
        )
        assertEquals(1, prunedTail.size)
        assertEquals(160.0, prunedTail[0].e, 0.001)
    }

    // ── 5. 라벨 · 프로토콜 필드 ────────────────────────────────────────────────

    @Test
    fun `V077_7 정류장-역 이름 라벨과 다가오는 회전 프로토콜 필드가 최대-복원된다`() {
        assertEquals("시청앞", TransitMapIconPolicy.labelOf(" 시청앞 "))
        assertEquals("", TransitMapIconPolicy.labelOf(null))
        val long = TransitMapIconPolicy.labelOf("가".repeat(30))
        assertEquals(TransitMapIconPolicy.MAX_NAME_CHARS, long.length)

        // StateMessage 의 turnAhead 3필드 인코딩/디코딩
        val msg = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 0f, accuracy = 5f,
            turnCleared = true,
            turnAheadManeuver = "left", turnAheadDistM = 240, turnAheadInstruction = "좌회전 — 인천시청",
            phoneBatteryPct = 77
        )
        val json = ProtocolCodec.encodeState(msg)
        val parsed = ProtocolCodec.decode(json)
        assertTrue(parsed is ParsedMessage.State)
        val state = (parsed as ParsedMessage.State).msg
        assertEquals("left", state.turnAheadManeuver)
        assertEquals(240, state.turnAheadDistM)
        assertEquals("좌회전 — 인천시청", state.turnAheadInstruction)
        assertTrue(state.turnCleared)
        assertEquals(77, state.phoneBatteryPct)
        // 없는 경우 기본값
        val empty = ProtocolCodec.decode(ProtocolCodec.encodeState(
            StateMessage(37.5, 126.7, 0f, 0f, 5f)
        )) as ParsedMessage.State
        assertEquals("", empty.msg.turnAheadManeuver)
        assertEquals(-1, empty.msg.turnAheadDistM)
        assertEquals("", empty.msg.turnAheadInstruction)
    }
}
