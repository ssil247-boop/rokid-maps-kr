package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v3.4 **도보 방위 안정화** — 회전벡터 센서 방위 계산([HeadingSensorMath])과
 * 방위 평활기([WalkHeadingFilter]) 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"도보시에도 이용하니, gps 최대한 정확히 위치하는법도 찾아보구"*
 *
 *  - 회전 행렬에서 기기가 향한 방위를 구한다(평평하면 위쪽 Y축, 세워 들면 뒷면 카메라 -Z축)
 *  - 한 번에 최대 각도 이상 꺾이지 않아 저속에서 화살표가 튀지 않는다
 *  - 센서 방위를 조금 섞어 준다
 */
class WalkHeadingFilterTest {

    // 회전 행렬(3×3, 행 우선) — 세계 좌표(동, 북, 상) 기준 각 기기 축의 성분
    private val flatTopNorth = floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f
    )
    private val flatTopEast = floatArrayOf(
        0f, 1f, 0f,
        -1f, 0f, 0f,
        0f, 0f, 1f
    )
    /** 세워 든 폰 — 뒷면 카메라(-Z)가 남쪽을 향한다 */
    private val uprightCameraSouth = floatArrayOf(
        -1f, 0f, 0f,
        0f, 0f, 1f,
        0f, 1f, 0f
    )
    /** 세워 든 폰 — 뒷면 카메라(-Z)가 동쪽을 향한다 */
    private val uprightCameraEast = floatArrayOf(
        0f, 0f, -1f,
        1f, 0f, 0f,
        0f, 1f, 0f
    )

    @Test
    fun `평평하게 들면 기기 위쪽 방향이 방위다`() {
        assertEquals(0.0, HeadingSensorMath.azimuthFromRotationMatrix(flatTopNorth)!!, 0.01)
        assertEquals(90.0, HeadingSensorMath.azimuthFromRotationMatrix(flatTopEast)!!, 0.01)
    }

    @Test
    fun `세워 들면 뒷면 카메라가 향하는 방향이 방위다`() {
        assertEquals(180.0, HeadingSensorMath.azimuthFromRotationMatrix(uprightCameraSouth)!!, 0.01)
        assertEquals(90.0, HeadingSensorMath.azimuthFromRotationMatrix(uprightCameraEast)!!, 0.01)
    }

    @Test
    fun `방향을 알 수 없는 행렬은 null 이다`() {
        assertNull(HeadingSensorMath.azimuthFromRotationMatrix(FloatArray(4)))
        // 모든 축의 수평 성분이 0 (이론상 없지만) → null
        val bad = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f)
        assertNull(HeadingSensorMath.azimuthFromRotationMatrix(bad))
    }

    @Test
    fun `한 번에 최대 각도보다 많이 꺾이지 않는다`() {
        val filter = WalkHeadingFilter(maxStepDeg = 20.0)
        assertEquals(0.0, filter.update(0.0, null), 0.01)
        // 갑자기 동쪽(90°)으로 튀어도 한 번에 20° 를 넘지 않는다
        val first = filter.update(90.0, null)
        assertTrue("한 번 변화 ${angleDeltaDeg(0.0, first)}°", angleDeltaDeg(0.0, first) <= 20.001)
        assertTrue("조금은 움직인다", angleDeltaDeg(0.0, first) > 0.0)
        // 반대로 서쪽(-90°)으로 튀어도 한 번에 20° 를 넘지 않는다
        var h = first
        repeat(10) {
            val next = filter.update(-90.0, null)
            assertTrue("변화 ${angleDeltaDeg(h, next)}°", abs(angleDeltaDeg(h, next)) <= 20.001)
            h = next
        }
    }

    @Test
    fun `같은 방향이 계속 들어오면 결국 따라간다`() {
        val filter = WalkHeadingFilter()
        filter.update(0.0, null)
        var h = 0.0
        repeat(20) { h = filter.update(90.0, null) }
        assertEquals("동쪽에 수렴", 90.0, h, 1.0)
    }

    @Test
    fun `센서 방위를 섞으면 그 쪽으로 조금 더 돌아간다`() {
        val plain = WalkHeadingFilter()
        plain.update(0.0, null)
        val h1 = plain.update(0.0, null) // 목표 0° → 그대로
        val blend = WalkHeadingFilter()
        blend.update(0.0, null)
        val h2 = blend.update(0.0, 180.0) // 목표 0°, 센서 180° → 그 사이로
        assertTrue("센서 쪽으로 움직인다 $h1 → $h2", abs(angleDeltaDeg(0.0, h2)) > abs(angleDeltaDeg(0.0, h1)))
        assertTrue("방위는 유효 범위", h2 in 0.0..360.0)
    }

    @Test
    fun `입력이 없으면 직전 방위를 유지한다`() {
        val filter = WalkHeadingFilter()
        assertTrue(filter.update(Double.NaN, null).isNaN())
        assertEquals(45.0, filter.update(45.0, null), 0.01)
        assertEquals(45.0, filter.update(Double.NaN, null), 0.01)
        assertEquals(45.0, filter.update(Double.NaN, Double.NaN), 0.01)
        filter.reset()
        assertTrue(filter.headingDeg.isNaN())
        assertNotNull(filter.update(120.0, null).let { if (it == 120.0) it else null })
    }
}
