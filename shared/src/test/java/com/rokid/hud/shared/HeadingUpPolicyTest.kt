package com.rokid.hud.shared

import com.rokid.hud.shared.guide.HeadingUpPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.6 Heading-Up(진행 방향 위쪽) 지도 회전 — [HeadingUpPolicy] 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"지도는 좌회전,우회전등 방향 전환시 방향을 위로 바꿔. 지도 고정말구"*
 *
 * 검증:
 *  - 지도는 진행 방위의 반대(−bearing)로 돈다
 *  - 좌·우회전 때 한 번에 튀지 않고 짧은 쪽 호를 따라 조금씩 돈다
 *  - 정지·데드밴드 중에는 직전 유효 방위를 유지해 0°(북쪽)로 튀지 않는다
 *  - 360° 경계(350° ↔ 10°)에서도 짧은 쪽으로 돈다
 */
class HeadingUpPolicyTest {

    @Test
    fun `지도 회전각은 진행 방위의 반대다`() {
        assertEquals(0.0, HeadingUpPolicy.mapRotationDeg(0.0), 1e-9)
        assertEquals(-90.0, HeadingUpPolicy.mapRotationDeg(90.0), 1e-9)
        assertEquals(180.0, HeadingUpPolicy.mapRotationDeg(180.0), 1e-9)
        // 270°(서쪽) → +90° 회전(서쪽이 위로)
        assertEquals(90.0, HeadingUpPolicy.mapRotationDeg(270.0), 1e-9)
        assertEquals(-45, HeadingUpPolicy.rotationRounded(45.0))
    }

    @Test
    fun `방위 정규화와 부호 있는 최단 차이`() {
        assertEquals(0.0, HeadingUpPolicy.normalizeDeg(360.0), 1e-9)
        assertEquals(350.0, HeadingUpPolicy.normalizeDeg(-10.0), 1e-9)
        assertEquals(450.0 % 360.0, HeadingUpPolicy.normalizeDeg(450.0), 1e-9)
        // 350° → 10° 는 시계 방향 +20° (긴 길 -340° 가 아니다)
        assertEquals(20.0, HeadingUpPolicy.signedDeltaDeg(350.0, 10.0), 1e-9)
        assertEquals(-20.0, HeadingUpPolicy.signedDeltaDeg(10.0, 350.0), 1e-9)
        assertEquals(180.0, HeadingUpPolicy.signedDeltaDeg(0.0, 180.0), 1e-9)
    }

    @Test
    fun `정지 중 0도 튐은 무시하고 직전 유효 방위를 유지한다`() {
        // 정지 중(0.2m/s) 후보가 직전(90°)과 90° 넘게 다르다 → 90° 유지
        val kept = HeadingUpPolicy.resolveBearing(90f, 0f, speedMps = 0.2f)
        assertEquals(90f, kept, 1e-3f)
        // 주행 중(10m/s)이면 새 방위(180°)를 그대로 받는다
        val moved = HeadingUpPolicy.resolveBearing(90f, 180f, speedMps = 10f)
        assertEquals(180f, moved, 1e-3f)
        // 데드밴드 유지 중이면 주행 중이어도 직전 방위 유지
        assertEquals(90f, HeadingUpPolicy.resolveBearing(90f, 200f, speedMps = 10f, deadbandHeld = true), 1e-3f)
        // 후보가 없으면(음수·NaN) 직전 유효 방위
        assertEquals(90f, HeadingUpPolicy.resolveBearing(90f, -1f, speedMps = 10f), 1e-3f)
        assertEquals(90f, HeadingUpPolicy.resolveBearing(90f, Float.NaN, speedMps = 10f), 1e-3f)
        // 직전 방위가 없고 후보도 없으면 0
        assertEquals(0f, HeadingUpPolicy.resolveBearing(-1f, -1f, speedMps = 0f), 1e-3f)
        // 직전 방위가 없으면 유효 후보를 받는다
        assertEquals(270f, HeadingUpPolicy.resolveBearing(-1f, 270f, speedMps = 5f), 1e-3f)
    }

    @Test
    fun `정지 중 작은 흔들림은 받되 60도 넘는 튐만 막는다`() {
        assertEquals(95f, HeadingUpPolicy.resolveBearing(90f, 95f, speedMps = 0.3f), 1e-3f)
        assertEquals(90f, HeadingUpPolicy.resolveBearing(90f, 151f, speedMps = 0.3f), 1e-3f)
    }

    @Test
    fun `좌우회전 시 지도는 한 번에 튀지 않고 짧은 쪽으로 부드럽게 돈다`() {
        // 북쪽(0°)에서 동쪽(90°)으로 우회전 — 목표 지도각 −90°, 한 번에 최대 14° 씩
        var cur = 0.0
        val steps = ArrayList<Double>()
        repeat(10) {
            cur = HeadingUpPolicy.stepMapRotationDeg(cur, 90.0, maxStepDeg = 14.0)
            steps.add(cur)
        }
        assertTrue("첫 걸음이 너무 크다: ${steps.first()}", steps.first() >= -14.001)
        assertEquals(-90.0, cur, 1e-6)
        // 단조 감소(동쪽 쪽으로 계속)
        steps.zipWithNext().forEach { (a, b) -> assertTrue("$a → $b", b <= a) }

        // 지도각 0° 에서 진행 350°(북서) → 목표 지도각 +10° — 짧은 쪽(+10°)으로 돈다(한 바퀴 -350° 아님)
        val next = HeadingUpPolicy.stepMapRotationDeg(0.0, 350.0, maxStepDeg = 4.0)
        assertEquals(4.0, next, 1e-6)
        // 목표가 한 걸음 안이면 정확히 목표에서 멈춘다
        assertEquals(10.0, HeadingUpPolicy.stepMapRotationDeg(8.0, 350.0, maxStepDeg = 4.0), 1e-6)
    }

    @Test
    fun `방위 평활도 짧은 쪽 호를 따른다`() {
        val s = HeadingUpPolicy.smoothBearingDeg(350.0, 10.0, alpha = 0.5)
        assertEquals(0.0, s, 1e-6)
        assertEquals(90.0, HeadingUpPolicy.smoothBearingDeg(Double.NaN, 90.0, 0.5), 1e-6)
        assertEquals(90.0, HeadingUpPolicy.smoothBearingDeg(0.0, 90.0, 1.0), 1e-6)
        assertEquals(45.0, HeadingUpPolicy.smoothBearingDeg(0.0, 90.0, 0.5), 1e-6)
    }

    @Test
    fun `유효한 방위 판정`() {
        assertTrue(HeadingUpPolicy.isValidBearing(0f))
        assertTrue(HeadingUpPolicy.isValidBearing(359.9f))
        assertFalse(HeadingUpPolicy.isValidBearing(-1f))
        assertFalse(HeadingUpPolicy.isValidBearing(Float.NaN))
        assertFalse(HeadingUpPolicy.isValidBearing(400f))
    }
}
