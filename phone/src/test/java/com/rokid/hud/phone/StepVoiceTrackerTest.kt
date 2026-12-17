package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.24 차량 단계별 음성 안내 — [StepVoiceTracker] 단위 테스트.
 *
 * 사용자 요구: 티맵/네이버내비처럼 **거리 구간별로 여러 번** 안내하고, 거꾸로 된
 * `"우회전, 1.2킬로미터 후"` 대신 `"약 1.2킬로미터 앞, ... 우회전입니다."` 로 말한다.
 */
class StepVoiceTrackerTest {

    private val right = "우회전 — 만수사거리"

    @Test
    fun `구간별로 한 번씩 다섯 번 안내한다`() {
        val t = StepVoiceTracker()
        // 새 스텝 진입(1.2km) — 약 1.2킬로미터 앞
        val far = t.announce(0, right, "right", 1200.0)
        assertNotNull(far)
        assertTrue(far!!.startsWith("약 1.2킬로미터 앞"))
        assertTrue(far.contains("만수사거리 방면 우회전입니다"))

        // 같은 거리에서 또 부르면 아무것도 읽지 않는다
        assertNull(t.announce(0, right, "right", 1180.0))
        // 800m 초과~550m 사이는 조용히 기다린다
        assertNull(t.announce(0, right, "right", 700.0))
        assertNull(t.announce(0, right, "right", 600.0))

        val b500 = t.announce(0, right, "right", 520.0)
        assertEquals("약 500미터 앞, 만수사거리 방면 우회전입니다.", b500)
        val b300 = t.announce(0, right, "right", 300.0)
        assertEquals("300미터 앞, 만수사거리 방면 우회전입니다.", b300)
        val b100 = t.announce(0, right, "right", 120.0)
        assertEquals("100미터 앞, 만수사거리 방면 우회전입니다.", b100)
        val now = t.announce(0, right, "right", 40.0)
        assertEquals("잠시 후, 만수사거리 방면 우회전입니다.", now)

        // 각 구간은 한 번만 — 이후 같은 스텝에서는 아무것도 읽지 않는다
        assertNull(t.announce(0, right, "right", 40.0))
        assertNull(t.announce(0, right, "right", 45.0))
        assertEquals(setOf("imminent", "100", "300", "500", "far"), t.spokenKeys())
    }

    @Test
    fun `거리 구간 경계값`() {
        assertEquals(StepVoiceRules.Band.IMMINENT, StepVoiceRules.bandFor(60.0))
        assertEquals(StepVoiceRules.Band.NEAR_100, StepVoiceRules.bandFor(60.5))
        assertEquals(StepVoiceRules.Band.NEAR_100, StepVoiceRules.bandFor(180.0))
        assertEquals(StepVoiceRules.Band.NEAR_300, StepVoiceRules.bandFor(180.5))
        assertEquals(StepVoiceRules.Band.NEAR_300, StepVoiceRules.bandFor(350.0))
        assertEquals(StepVoiceRules.Band.NEAR_500, StepVoiceRules.bandFor(350.5))
        assertEquals(StepVoiceRules.Band.NEAR_500, StepVoiceRules.bandFor(550.0))
        assertNull(StepVoiceRules.bandFor(550.5))
        assertNull(StepVoiceRules.bandFor(800.0))
        assertEquals(StepVoiceRules.Band.FAR, StepVoiceRules.bandFor(800.5))
        assertNull(StepVoiceRules.bandFor(-1.0))
    }

    @Test
    fun `스텝이 바뀌면 같은 안내문구라도 다시 안내한다`() {
        val t = StepVoiceTracker()
        assertEquals("300미터 앞, 만수사거리 방면 우회전입니다.", t.announce(0, right, "right", 300.0))
        assertNull(t.announce(0, right, "right", 280.0))

        // 다음 스텝도 안내문구가 똑같은 연속 우회전 — 그래도 새 스텝이므로 읽어야 한다
        val next = t.announce(1, right, "right", 310.0)
        assertEquals("300미터 앞, 만수사거리 방면 우회전입니다.", next)
        assertEquals(1, t.currentStepIndex())

        // 두 번째 스텝의 100m 안내도 정상
        assertEquals("100미터 앞, 만수사거리 방면 우회전입니다.", t.announce(1, right, "right", 150.0))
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

    @Test
    fun `가까운 구간을 먼저 읽으면 먼 구간은 되돌아 읽지 않는다`() {
        val t = StepVoiceTracker()
        // 스텝이 40m 남은 지점에서 시작(리라우팅 직후 등) — 잠시 후 안내만
        assertEquals("잠시 후, 만수사거리 방면 우회전입니다.", t.announce(0, right, "right", 40.0))
        // GPS 흔들림으로 거리가 늘어나도 300m·500m 안내를 다시 하지 않는다
        assertNull(t.announce(0, right, "right", 320.0))
        assertNull(t.announce(0, right, "right", 900.0))
    }

    @Test
    fun `안내문구가 없으면 방향으로 문장을 만든다`() {
        val t = StepVoiceTracker()
        assertEquals("100미터 앞, 좌회전입니다.", t.announce(0, "", "left", 100.0))
    }

    @Test
    fun `건물 랜드마크를 방면으로 읽는다`() {
        val t = StepVoiceTracker()
        val text = t.announce(0, "우회전", "right", 100.0, landmark = "파리바게뜨")
        assertEquals("100미터 앞, 파리바게뜨 방면 우회전입니다.", text)
    }

    @Test
    fun `도착 안내는 목적지로 읽는다`() {
        val t = StepVoiceTracker()
        val far = t.announce(0, "목적지 도착", "arrive", 1500.0)
        assertEquals("약 1.5킬로미터 앞, 목적지입니다.", far)
        val soon = t.announce(0, "목적지 도착", "arrive", 50.0)
        assertEquals("잠시 후, 목적지에 도착합니다.", soon)
    }

    @Test
    fun `출발 스텝은 읽지 않는다`() {
        val t = StepVoiceTracker()
        assertNull(t.announce(0, "출발 — 인천시청", "depart", 1200.0))
        assertNull(t.announce(0, "출발", "depart", 40.0))
    }

    @Test
    fun `거리 문구는 100m 단위로 어림한다`() {
        assertEquals("1.2킬로미터", DistancePhrase.approx(1234.0))
        assertEquals("900미터", DistancePhrase.approx(870.0))
        assertEquals("1.0킬로미터", DistancePhrase.approx(1000.0))
        assertEquals("300미터", DistancePhrase.fixed(300.0))
    }

    @Test
    fun `직진 안내도 거리 구간을 지킨다`() {
        val t = StepVoiceTracker()
        val text = t.announce(0, "직진 — 인주대로", "straight", 500.0)
        assertEquals("약 500미터 앞, 인주대로 방면 직진입니다.", text)
    }

    @Test
    fun `안내문구 분리와 도착 판정`() {
        assertEquals(Pair("우회전", "만수사거리"), StepVoiceRules.splitInstruction(right, "right"))
        assertEquals(Pair("우회전", ""), StepVoiceRules.splitInstruction("우회전", "right"))
        assertEquals(Pair("좌회전", ""), StepVoiceRules.splitInstruction("", "left"))
        assertTrue(StepVoiceRules.isArrival("목적지 도착", "arrive"))
        assertTrue(StepVoiceRules.isArrival("", "arrive"))
        assertFalse(StepVoiceRules.isArrival(right, "right"))
        assertTrue(StepVoiceRules.isDeparture("출발 — 인천시청", "depart"))
        assertFalse(StepVoiceRules.isDeparture(right, "right"))
    }
}
