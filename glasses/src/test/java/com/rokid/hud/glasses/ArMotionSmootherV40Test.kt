package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

/**
 * v4.0 **스무스 AR 애니메이션 엔진** ([ArMotionSmoother]) 테스트.
 * 사용자 지시(2026-12-18): "스르륵 속도를 시뮬레이션보다 조금 느리게" —
 * 16ms 프레임당 계수 약 0.06~0.08, 반감기 0.18~0.25초, 펄스 주기 1.35~1.5초.
 */
class ArMotionSmootherV40Test {

    @Test
    fun `기본 시간 상수는 260ms 이고 16ms 프레임당 계수는 약 0_06, 반감기는 0_18초 부근이다`() {
        assertEquals(260f, ArMotionSmoother.DEFAULT_TAU_MS, 0.01f)
        val m = ArMotionSmoother()
        assertEquals(260f, m.tauMs, 0.01f)

        val a16 = ArMotionSmoother.alpha(16f, m.tauMs)
        assertTrue("16ms alpha=$a16 — 0.05~0.09 사이여야 한다", a16 in 0.05f..0.09f)
        assertTrue("alpha ≈ 0.06", a16 in 0.055f..0.075f)

        // 반감기 = τ·ln2 ≈ 0.18초 — 180ms 동안 목표의 절반에 닿는다
        val halfLifeMs = m.tauMs * ln(2.0)
        assertTrue("반감기 ${halfLifeMs}ms", halfLifeMs in 180.0..250.0)
        val s = ArMotionSmoother()
        s.snapTo(0f, 0L)
        val after = s.update(100f, 180L)
        assertTrue("180ms 뒤 값=$after (약 50)", after in 44f..56f)
    }

    @Test
    fun `update 는 목표를 향해 부드럽게 수렴하고 첫 호출은 즉시 맞춘다`() {
        val s = ArMotionSmoother(tauMs = 260f)
        assertEquals("첫 호출은 목표로 스냅", 40f, s.update(40f, 1000L), 1e-4f)
        var v = s.value
        var t = 1000L
        val path = ArrayList<Float>()
        repeat(90) {
            t += 16L
            v = s.update(100f, t)
            path.add(v)
        }
        // 첫 프레임은 급격히 뛰지 않는다(60 이하) — "조금씩 스르륵"
        assertTrue("첫 프레임 값 ${path[0]}", path[0] < 46f)
        // 단조 증가
        for (i in 1 until path.size) assertTrue(path[i] >= path[i - 1] - 1e-4f)
        // 90프레임(1.44초)이면 목표 근처(95% 이상)에 수렴
        assertTrue("최종 값 $v", v > 96f)
        assertTrue(ArMotionSmoother.nearlyEqual(s.value, 100f, 4f))
    }

    @Test
    fun `각도 보간은 180도 경계를 짧은 쪽 호로 넘어간다`() {
        assertEquals(2f, ArMotionSmoother.wrapDeg(2f), 1e-4f)
        assertEquals(-2f, ArMotionSmoother.wrapDeg(358f), 1e-4f)
        assertEquals(-180f, ArMotionSmoother.wrapDeg(-180f), 1e-4f)
        assertEquals(-180f, ArMotionSmoother.wrapDeg(180f), 1e-4f)

        // 170° → -170° 는 +20° 로 이동해야 한다(0° 를 가로지르지 않는다)
        val mid = ArMotionSmoother.lerpAngle(170f, -170f, 0.5f)
        assertTrue("mid=$mid 은 ±180 근처여야 한다", kotlin.math.abs(mid) > 170f)

        val s = ArMotionSmoother(tauMs = 260f)
        s.snapTo(170f, 0L)
        var t = 0L
        var v = 170f
        repeat(60) {
            t += 16L
            v = s.update(-170f, t, angular = true)
            // 0° 근처를 지나면 잘못된 방향(긴 호)으로 간 것
            assertFalse("v=$v 가 0° 근처를 지나았다", kotlin.math.abs(v) < 100f)
        }
        assertEquals(-170f, v, 2f)
    }

    @Test
    fun `reset 과 snapTo 는 평활 상태를 초기화한다`() {
        val s = ArMotionSmoother(tauMs = 260f)
        s.update(50f, 0L)
        s.update(90f, 16L)
        assertTrue(s.value > 50f)
        s.reset()
        assertEquals(0f, s.value, 1e-5f)
        assertEquals(-1L, s.lastUpdateMs)
        s.snapTo(33f, 500L)
        assertEquals(33f, s.value, 1e-5f)
        assertEquals(500L, s.lastUpdateMs)
        // 큰 dt(앱 복귀)도 maxStep(200ms) 로 제한해 한 번에 다 따라가지 않는다
        val jumped = s.update(120f, 500L + 10_000L)
        assertTrue("한 번에 다 따라가면 안 된다 ($jumped)", jumped in 60f..100f)
    }

    @Test
    fun `이상한 값은 무시하고 dt 0 이하는 변화 없다`() {
        val s = ArMotionSmoother(tauMs = 260f)
        s.snapTo(10f, 100L)
        assertEquals(10f, s.update(Float.NaN, 116L), 1e-5f)
        assertEquals(10f, s.update(80f, 100L), 1e-5f) // dt=0
        assertEquals(1f, ArMotionSmoother.alpha(16f, 0f), 1e-5f)
        assertEquals(0f, ArMotionSmoother.alpha(0f, 260f), 1e-5f)
    }

    @Test
    fun `셰브론 펄스 - 주기는 1_35~1_5초이고 3중 셰브론이 앞으로 연속 흐른다`() {
        assertEquals(1500L, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS)
        assertEquals(1400L, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS)
        assertTrue(HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS in 1350L..1500L)
        assertTrue(HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS in 1350L..1500L)

        assertEquals(0f, ArMotionSmoother.pulsePhase(0L, 1500L), 1e-5f)
        assertEquals(0.5f, ArMotionSmoother.pulsePhase(750L, 1500L), 1e-5f)
        assertEquals(0.25f, ArMotionSmoother.pulsePhase(1875L, 1500L), 1e-5f)
        assertEquals(0f, ArMotionSmoother.pulsePhase(5L, 0L), 1e-5f)

        // 3개 셰브론은 1/3 주기씩 어긋나 같은 순간 서로 다른 위치에서 흐른다
        val t0 = ArMotionSmoother.chevronFlowT(0f, 0, 3)
        val t1 = ArMotionSmoother.chevronFlowT(0f, 1, 3)
        val t2 = ArMotionSmoother.chevronFlowT(0f, 2, 3)
        assertEquals(0f, t0, 1e-5f)
        assertEquals(1f / 3f, t1, 1e-4f)
        assertEquals(2f / 3f, t2, 1e-4f)
        // 위상이 커지면 흐름 위치도 커진다(앞으로 흐름)
        assertTrue(ArMotionSmoother.chevronFlowT(0.2f, 0, 3) > t0)
        // 양 끝에서 투명, 가운데에서 가장 밝다
        assertEquals(0f, ArMotionSmoother.chevronAlpha(0f, 0, 3), 1e-4f)
        assertEquals(1f, ArMotionSmoother.chevronAlpha(0.5f, 0, 3), 1e-4f)
        assertEquals(1f, ArMotionSmoother.chevronAlpha(0.5f + 2f / 3f, 1, 3), 1e-3f)
        assertTrue(ArMotionSmoother.chevronAlpha(0.25f, 0, 3) in 0.5f..1f)
        // 3중 셰브론 상수
        assertEquals(3, HudRenderPolicy.AR_CHEVRON_COUNT)
    }

    @Test
    fun `회전 시 휘어짐 양은 ±60도에서 ±1 로 제한된다`() {
        assertEquals(0f, ArMotionSmoother.bendAmount(0f, 60f), 1e-5f)
        assertEquals(0.5f, ArMotionSmoother.bendAmount(30f, 60f), 1e-5f)
        assertEquals(-0.5f, ArMotionSmoother.bendAmount(-30f, 60f), 1e-5f)
        assertEquals(1f, ArMotionSmoother.bendAmount(120f, 60f), 1e-5f)
        assertEquals(-1f, ArMotionSmoother.bendAmount(-120f, 60f), 1e-5f)
        assertEquals(0f, ArMotionSmoother.bendAmount(Float.NaN, 60f), 1e-5f)
    }
}
