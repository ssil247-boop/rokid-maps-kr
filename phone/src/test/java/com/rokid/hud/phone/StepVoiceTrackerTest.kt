package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.27 **방향전환 2단계 음성 안내** — [StepVoiceTracker] 단위 테스트.
 *
 * 사용자 요청(2026-12-18):
 *  - *"안내가 너무 많아. 방향전환 필요시만 - 방향전환 전, 시점안내"*
 *  - *"좌회전시 등 방향전환시 `좌회전입니다.`로 수정"*
 *
 * 검증:
 *  - 일반도로: `약 300미터 앞 좌회전입니다.` → `좌회전입니다.` 두 번만
 *  - 고속도로: `약 500미터 앞 ...` → `...입니다.`, IC/JC 분기는 `약 1킬로미터 앞`
 *  - 직진 스텝은 아무 말도 하지 않는다
 *  - 같은 스텝에서 같은 단계는 한 번만, 거리 흔들림으로 되돌아 읽지 않는다
 *  - 출발·도착은 읽지 않는다(시작·도착은 GuidanceVoice 담당)
 */
class StepVoiceTrackerTest {

    private val right = "우회전 — 만수사거리"
    private val left = "좌회전 — 만수사거리"

    // ── 일반도로 2단계 ────────────────────────────────────────────────

    @Test
    fun `일반도로 - 사전 안내와 시점 안내 딱 두 번`() {
        val t = StepVoiceTracker()
        // 300m 밖에서는 조용하다
        assertNull(t.announce(0, left, "left", 520.0))
        assertNull(t.announce(0, left, "left", 301.0))

        // 1) 사전 안내
        // v0.89 (#5): 거리 말머리 + 방면 + 동작 표준 문형
        assertEquals("약 300미터 앞 만수사거리 방면으로 좌회전입니다.", t.announce(0, left, "left", 300.0))
        // 같은 구간에서 다시 부르면 아무것도 읽지 않는다
        assertNull(t.announce(0, left, "left", 280.0))
        assertNull(t.announce(0, left, "left", 120.0))

        // 2) 시점 안내 — 거리 없이 동작만
        assertEquals("잠시 후 만수사거리 방면으로 좌회전입니다.", t.announce(0, left, "left", 50.0))
        // 끝까지 다시 읽지 않는다
        assertNull(t.announce(0, left, "left", 40.0))
        assertNull(t.announce(0, left, "left", 10.0))
        assertEquals(setOf("advance", "at_turn"), t.spokenKeys())
    }

    @Test
    fun `우회전도 시점에는 우회전입니다`() {
        val t = StepVoiceTracker()
        assertEquals("약 300미터 앞 만수사거리 방면으로 우회전입니다.", t.announce(0, right, "right", 280.0))
        assertEquals("잠시 후 만수사거리 방면으로 우회전입니다.", t.announce(0, right, "right", 45.0))
    }

    @Test
    fun `유턴과 대각선 방향 문구`() {
        val t = StepVoiceTracker()
        assertEquals("잠시 후 인천시청 방면으로 유턴입니다.", t.announce(0, "유턴 — 인천시청", "uturn", 40.0))
        val t2 = StepVoiceTracker()
        // v3.6: 안내 문구 통일 — 대각선 방향도 `우회전입니다.` / `좌회전입니다.`
        assertEquals("잠시 후 만수사거리 방면으로 우회전입니다.", t2.announce(0, "오른쪽 방향 — 만수사거리", "slight_right", 40.0))
        val t3 = StepVoiceTracker()
        assertEquals("잠시 후 만수사거리 방면으로 좌회전입니다.", t3.announce(0, "왼쪽 방향 — 만수사거리", "slight_left", 40.0))
    }

    @Test
    fun `사전 안내 거리는 사남 거리에 따라 어림한다`() {
        val t = StepVoiceTracker()
        // 300m 구간 안이라도 남은 거리가 100m 대이면 그 거리를 읽는다
        assertEquals("약 200미터 앞 만수사거리 방면으로 좌회전입니다.", t.announce(0, left, "left", 210.0))
        val t2 = StepVoiceTracker()
        assertEquals("약 100미터 앞 만수사거리 방면으로 우회전입니다.", t2.announce(0, right, "right", 120.0))
    }

    // ── 직진 무음 ────────────────────────────────────────────────────

    @Test
    fun `직진 스텝은 사전 안내 없이 임박할 때 직진입니다 한 번만 읽는다`() {
        // v3.6: 직진은 사전 안내(≈300m) 없이, 50m 안에서 `직진입니다.` 딱 1회만
        val t = StepVoiceTracker()
        assertNull(t.announce(0, "직진 — 인주대로", "straight", 900.0))
        assertNull(t.announce(0, "직진 — 인주대로", "straight", 300.0))
        assertNull(t.announce(0, "직진 — 인주대로", "straight", 80.0))
        assertEquals("잠시 후 인주대로 방면으로 직진입니다.", t.announce(0, "직진 — 인주대로", "straight", 40.0))
        assertNull(t.announce(0, "직진 — 인주대로", "straight", 20.0))
    }

    @Test
    fun `계속 직진과 차선 유지도 읽지 않는다`() {
        val t = StepVoiceTracker()
        assertNull(t.announce(0, "계속 직진", "continue", 200.0))
        assertNull(t.announce(0, "1차선 유지", "keep_left", 200.0))
        assertNull(t.announce(0, "차선 유지", "keep right", 200.0))
    }

    // ── 고속도로 ─────────────────────────────────────────────────────

    @Test
    fun `고속도로 - 500미터 사전 안내와 150미터 시점 안내`() {
        val t = StepVoiceTracker()
        // 일반도로 기준(300m)이 아니라 고속도로 기준(500m)로 읽는다
        assertEquals("약 500미터 앞 판교IC 방면으로 우회전입니다.", t.announce(0, "우회전 — 판교IC", "right", 480.0, RoadClass.HIGHWAY))
        // 150m 밖에서는 아직 시점 안내가 아니다
        assertNull(t.announce(0, "우회전 — 판교IC", "right", 200.0, RoadClass.HIGHWAY))
        assertEquals("잠시 후 판교IC 방면으로 우회전입니다.", t.announce(0, "우회전 — 판교IC", "right", 150.0, RoadClass.HIGHWAY))
        assertNull(t.announce(0, "우회전 — 판교IC", "right", 100.0, RoadClass.HIGHWAY))
    }

    @Test
    fun `고속도로 분기 - 1킬로미터 전에 미리 알린다`() {
        val t = StepVoiceTracker()
        val instr = "고속도로 출구 — 서울외곽순환JC"
        assertEquals(
            "약 1킬로미터 앞 서울외곽순환JC 방면 고속도로 출구입니다.",
            t.announce(0, instr, "ramp", 1000.0, RoadClass.HIGHWAY, fork = true)
        )
        assertEquals("잠시 후 서울외곽순환JC 방면 고속도로 출구입니다.", t.announce(0, instr, "ramp", 140.0, RoadClass.HIGHWAY, fork = true))
    }

    @Test
    fun `분기 판정은 방향표기와 안내문구를 함께 본다`() {
        assertTrue(StepVoiceRules.isHighwayFork("ramp", "고속도로 진입"))
        assertTrue(StepVoiceRules.isHighwayFork("fork", ""))
        assertTrue(StepVoiceRules.isHighwayFork("stock", "판교IC 진출"))
        assertFalse(StepVoiceRules.isHighwayFork("left", "만수사거리 좌회전"))
    }

    // ── 상태 관리 ─────────────────────────────────────────────────────

    @Test
    fun `시점 안내를 먼저 하면 사전 안내를 되돌아 읽지 않는다`() {
        val t = StepVoiceTracker()
        // 리라우팅 직후처럼 이미 40m 앞에서 시작
        assertEquals("잠시 후 만수사거리 방면으로 좌회전입니다.", t.announce(0, left, "left", 40.0))
        // GPS 흘들림으로 거리가 늘어나도 사전 안내를 다시 하지 않는다
        assertNull(t.announce(0, left, "left", 320.0))
        assertNull(t.announce(0, left, "left", 900.0))
    }

    @Test
    fun `스텝이 바뀌면 같은 안내문구라도 다시 두 번 안내한다`() {
        val t = StepVoiceTracker()
        assertEquals("약 300미터 앞 만수사거리 방면으로 우회전입니다.", t.announce(0, right, "right", 290.0))
        assertEquals("잠시 후 만수사거리 방면으로 우회전입니다.", t.announce(0, right, "right", 40.0))
        // 연속 같은 문구의 두 번째 회전 — 새 스텝이므로 다시 읽는다
        assertEquals("약 300미터 앞 만수사거리 방면으로 우회전입니다.", t.announce(1, right, "right", 295.0))
        assertEquals("잠시 후 만수사거리 방면으로 우회전입니다.", t.announce(1, right, "right", 30.0))
        assertEquals(1, t.currentStepIndex())
    }

    @Test
    fun `리라우팅으로 초기화하면 같은 스텝도 다시 안내한다`() {
        val t = StepVoiceTracker()
        assertNotNull(t.announce(0, right, "right", 200.0))
        assertNull(t.announce(0, right, "right", 190.0))
        t.reset()
        assertEquals(-1, t.currentStepIndex())
        assertTrue(t.spokenKeys().isEmpty())
        assertNotNull(t.announce(0, right, "right", 200.0))
    }

    // ── 출발·도착 ────────────────────────────────────────────────────

    @Test
    fun `출발과 도착은 이 트랙커가 읽지 않는다`() {
        val t = StepVoiceTracker()
        assertNull(t.announce(0, "출발 — 인천시청", "depart", 1200.0))
        assertNull(t.announce(0, "출발", "depart", 40.0))
        assertNull(t.announce(0, "목적지 도착", "arrive", 1500.0))
        assertNull(t.announce(0, "목적지 도착", "arrive", 30.0))
    }

    // ── 규칙 함수 ────────────────────────────────────────────────────

    @Test
    fun `단계 판정 경계값 - 일반도로`() {
        assertEquals(StepVoiceRules.Stage.AT_TURN, StepVoiceRules.stageFor(50.0, RoadClass.GENERAL, false))
        assertEquals(StepVoiceRules.Stage.ADVANCE, StepVoiceRules.stageFor(51.0, RoadClass.GENERAL, false))
        assertEquals(StepVoiceRules.Stage.ADVANCE, StepVoiceRules.stageFor(300.0, RoadClass.GENERAL, false))
        assertNull(StepVoiceRules.stageFor(300.5, RoadClass.GENERAL, false))
    }

    @Test
    fun `단계 판정 경계값 - 고속도로와 분기`() {
        assertEquals(150.0, StepVoiceRules.atTurnRangeM(RoadClass.HIGHWAY, false), 0.001)
        assertEquals(500.0, StepVoiceRules.advanceRangeM(RoadClass.HIGHWAY, false), 0.001)
        assertEquals(1000.0, StepVoiceRules.advanceRangeM(RoadClass.HIGHWAY, true), 0.001)
        assertEquals(300.0, StepVoiceRules.advanceRangeM(RoadClass.GENERAL, false), 0.001)
        assertNull(StepVoiceRules.stageFor(600.0, RoadClass.HIGHWAY, false))
        assertEquals(StepVoiceRules.Stage.ADVANCE, StepVoiceRules.stageFor(600.0, RoadClass.HIGHWAY, true))
    }

    @Test
    fun `안내문구 분리와 출발 도착 판정`() {
        assertEquals(Pair("우회전", "만수사거리"), StepVoiceRules.splitInstruction(right, "right"))
        assertEquals(Pair("좌회전", ""), StepVoiceRules.splitInstruction("", "left"))
        assertTrue(StepVoiceRules.isArrival("목적지 도착", "arrive"))
        assertTrue(StepVoiceRules.isArrival("", "arrive"))
        assertFalse(StepVoiceRules.isArrival(right, "right"))
        assertTrue(StepVoiceRules.isDeparture("출발 — 인천시청", "depart"))
        assertFalse(StepVoiceRules.isDeparture(right, "right"))
    }

    @Test
    fun `거리 문구`() {
        assertEquals("300미터", StepVoiceRules.advanceDistancePhrase(300.0))
        assertEquals("1킬로미터", StepVoiceRules.advanceDistancePhrase(1000.0))
        assertEquals("1.2킬로미터", StepVoiceRules.advanceDistancePhrase(1234.0))
        assertEquals("1.2킬로미터", DistancePhrase.approx(1234.0))
        assertEquals("900미터", DistancePhrase.approx(870.0))
        assertEquals("300미터", DistancePhrase.fixed(300.0))
    }
}
