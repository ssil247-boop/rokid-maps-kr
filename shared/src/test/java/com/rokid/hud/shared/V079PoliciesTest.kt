package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CameraPassClearPolicy
import com.rokid.hud.shared.guide.JunctionAutoZoomPolicy
import com.rokid.hud.shared.guide.SpeedAlertCameraPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.79 shared 정책 회귀 테스트 —
 *  CAMERA-PASS-CLEAR-01 · SPEED-DIAG-LIMIT10-RANGE-01 · JUNCTION-AUTO-ZOOM-01.
 */
class V079PoliciesTest {

    // ── 1. CAMERA-PASS-CLEAR-01 ─────────────────────────────────────────────

    @Test
    fun `V079_1 카메라 통과는 부호 반전 0 이하와 거리 반전 1_5m 에서 즉시 성립한다`() {
        // 직전 전방(+5m) → 이번 tick 0 이하(뒤) : 예전 -3.0m 히스테리시스 없이 즉시 통과
        assertTrue(CameraPassClearPolicy.passedBySign(5.0, 0.0))
        assertTrue(CameraPassClearPolicy.passedBySign(5.0, -0.4))
        assertFalse("아직 앞이면 통과가 아니다", CameraPassClearPolicy.passedBySign(5.0, 0.5))
        assertFalse(CameraPassClearPolicy.passedBySign(null, -10.0))
        assertFalse(CameraPassClearPolicy.passedBySign(5.0, Double.NaN))

        // 직전 4m → 이번 5.6m (1.5m 넘게 멀어짐) : 저속에서도 즉시 통과
        assertTrue(CameraPassClearPolicy.passedByDistance(4.0, 5.6))
        assertTrue(CameraPassClearPolicy.passedByDistance(59.0, 61.0))
        assertFalse("1.5m 미만 멀어짐은 GPS 흔들림", CameraPassClearPolicy.passedByDistance(4.0, 5.0))
        assertFalse("60m 밖에서 멀어짐은 통과 아님", CameraPassClearPolicy.passedByDistance(61.0, 80.0))
        assertFalse("아직 가까워지는 중", CameraPassClearPolicy.passedByDistance(20.0, 12.0))

        // 직전에 전방이 아니었던 카메라·방금 제보한 이동식은 통과 아님
        assertFalse(CameraPassClearPolicy.passed(false, 4.0, 9.0, 4.0, -6.0))
        assertFalse(CameraPassClearPolicy.passed(true, 3.0, 9.0, 3.0, -6.0, selfReportedMobile = true))
        assertTrue(CameraPassClearPolicy.passed(true, 4.0, 6.0, 4.0, 5.5))
    }

    @Test
    fun `V079_1 통과한 카메라는 5분 동안 다시 경고하지 않고 표시 상태는 완전히 비워진다`() {
        val passedAt = 1_000_000L
        assertTrue(CameraPassClearPolicy.stillSuppressed(passedAt, passedAt + 1_000L))
        assertTrue(CameraPassClearPolicy.stillSuppressed(passedAt, passedAt + CameraPassClearPolicy.PASS_RETENTION_MS - 1))
        assertFalse(CameraPassClearPolicy.stillSuppressed(passedAt, passedAt + CameraPassClearPolicy.PASS_RETENTION_MS))
        assertFalse(CameraPassClearPolicy.stillSuppressed(0L, passedAt))

        assertTrue(CameraPassClearPolicy.isDisplayCleared(false, -1, false, -1))
        assertFalse(CameraPassClearPolicy.isDisplayCleared(true, -1, false, -1))
        assertFalse(CameraPassClearPolicy.isDisplayCleared(false, 120, false, -1))
        assertFalse(CameraPassClearPolicy.isDisplayCleared(false, -1, true, -1))
        assertFalse(CameraPassClearPolicy.isDisplayCleared(false, -1, false, 60))
    }

    // ── 2. SPEED-DIAG-LIMIT10-RANGE-01 ─────────────────────────────────────

    @Test
    fun `V079_2 785m 밖 카메라로는 카메라존 과속 경고음이 울리지 않는다`() {
        // 실주행 진단: speed=32 limit=30 cameraDistM=785 chime 오류 재현
        assertFalse("300m 밖 카메라존 과속은 무음", SpeedAlertCameraPolicy.shouldWarn(
            overSpeed = false, cameraZoneSpeeding = true, cameraAhead = true, cameraDistM = 785.0
        ))
        assertFalse(SpeedAlertCameraPolicy.cameraZoneSpeedingInRange(true, true, 300.1))
        assertTrue(SpeedAlertCameraPolicy.cameraZoneSpeedingInRange(true, true, 300.0))
        assertFalse(SpeedAlertCameraPolicy.cameraZoneSpeedingInRange(true, false, 120.0))
        // 300m 안이면 기존처럼 카메라존 과속 경고음
        assertTrue(SpeedAlertCameraPolicy.shouldWarn(
            overSpeed = false, cameraZoneSpeeding = true, cameraAhead = true, cameraDistM = 120.0
        ))
        // 일반 도로 과속 + 300m 안 카메라
        assertTrue(SpeedAlertCameraPolicy.shouldWarn(true, false, true, 250.0))
        assertFalse(SpeedAlertCameraPolicy.shouldWarn(true, false, true, 600.0))
        assertEquals("camera_out_of_range", SpeedAlertCameraPolicy.silentReason(true, false, true, 600.0))
    }

    @Test
    fun `V079_2 10km_h 저속 제한이 본선 카메라 제한 60을 덮지 않는다`() {
        // 실주행 진단: speed=17 limit=10 (전방 122m 카메라 제한 60) chime 오류 재현
        assertEquals(60, SpeedAlertCameraPolicy.guardLowSpeedLimit(10, cameraAhead = true, cameraDistM = 122.0, cameraLimitKmh = 60))
        assertEquals(50, SpeedAlertCameraPolicy.guardLowSpeedLimit(20, true, 150.0, 50))
        // 정상 제한(30 이상)은 그대로
        assertEquals(50, SpeedAlertCameraPolicy.guardLowSpeedLimit(50, true, 122.0, 60))
        assertEquals(60, SpeedAlertCameraPolicy.guardLowSpeedLimit(60, true, 122.0, 60))
        // 30 미만 카메라 제한은 본선 제한으로 쓰지 않는다(주차장·이면도로 카메라)
        assertEquals(10, SpeedAlertCameraPolicy.guardLowSpeedLimit(10, true, 120.0, 20))
        assertEquals(10, SpeedAlertCameraPolicy.guardLowSpeedLimit(10, true, 120.0, -1))
        // 카메라가 범위 밖이거나 없으면 도로 제한 그대로 (단위 테스트)
        assertEquals(10, SpeedAlertCameraPolicy.guardLowSpeedLimit(10, true, 301.0, 60))
        assertEquals(10, SpeedAlertCameraPolicy.guardLowSpeedLimit(10, false, 122.0, 60))
        // 0(모름)은 바꾸지 않는다
        assertEquals(-1, SpeedAlertCameraPolicy.guardLowSpeedLimit(-1, true, 122.0, 60))
    }

    // ── 3. JUNCTION-AUTO-ZOOM-01 ────────────────────────────────────────────

    @Test
    fun `V079_3 좌우회전 교차로 진입 거리와 확대 강도를 속도에 맞춰 계산한다`() {
        // 진입 거리 — 속도 비례, 120~320m
        assertEquals(120.0, JunctionAutoZoomPolicy.rangeM(0f), 0.01)
        assertEquals(190.0, JunctionAutoZoomPolicy.rangeM(30f), 0.01)
        assertEquals(250.0, JunctionAutoZoomPolicy.rangeM(50f), 0.01)
        assertEquals(320.0, JunctionAutoZoomPolicy.rangeM(80f), 0.01)
        assertEquals(320.0, JunctionAutoZoomPolicy.rangeM(200f), 0.01)
        assertEquals(120.0, JunctionAutoZoomPolicy.rangeM(Float.NaN), 0.01)

        // 좌·우회전·유턴·회전교차로 등은 대상, 직진·도착·출발은 제외
        assertTrue(JunctionAutoZoomPolicy.isJunctionTurn("left", "좌회전 — 계산사거리"))
        assertTrue(JunctionAutoZoomPolicy.isJunctionTurn("right", "우회전"))
        assertTrue(JunctionAutoZoomPolicy.isJunctionTurn("uturn", "유턴"))
        assertTrue(JunctionAutoZoomPolicy.isJunctionTurn("roundabout", "회전교차로"))
        assertFalse(JunctionAutoZoomPolicy.isJunctionTurn("straight", "직진 — 큰길"))
        assertFalse(JunctionAutoZoomPolicy.isJunctionTurn("arrive", "목적지 도착"))
        assertFalse(JunctionAutoZoomPolicy.isJunctionTurn("depart", "출발"))
        assertTrue(JunctionAutoZoomPolicy.isJunctionTurn("", "가정사거리 앞"))

        // 진입 거리 밖 → 0, 안 → 서서히, 30m 안 → 1
        assertEquals(0f, JunctionAutoZoomPolicy.zoomLevel(300.0, "left", "", 50f), 0.001f)
        assertEquals(0f, JunctionAutoZoomPolicy.zoomLevel(250.1, "left", "", 50f), 0.001f)
        val mid = JunctionAutoZoomPolicy.zoomLevel(125.0, "left", "", 50f)
        assertTrue("중간 강도 $mid", mid > 0.5f && mid < 0.6f)
        assertEquals(1f, JunctionAutoZoomPolicy.zoomLevel(30.0, "left", "", 50f), 0.001f)
        assertEquals(1f, JunctionAutoZoomPolicy.zoomLevel(0.0, "right", "", 50f), 0.001f)
        // 통과 후(직진 스텝 또는 거리 멂) → 0 (원래 축척 복귀)
        assertEquals(0f, JunctionAutoZoomPolicy.zoomLevel(400.0, "left", "", 50f), 0.001f)
        assertEquals(0f, JunctionAutoZoomPolicy.zoomLevel(20.0, "straight", "직진", 50f), 0.001f)
        assertEquals(0f, JunctionAutoZoomPolicy.zoomLevel(-1.0, "left", "", 50f), 0.001f)

        // 배율 1.0 ~ 1.85
        assertEquals(1f, JunctionAutoZoomPolicy.zoomFactor(0f), 0.001f)
        assertEquals(1.85f, JunctionAutoZoomPolicy.zoomFactor(1f), 0.001f)
        assertEquals(JunctionAutoZoomPolicy.zoomFactor(1f), JunctionAutoZoomPolicy.zoomFactor(5f), 0.001f)
        assertEquals(1f, JunctionAutoZoomPolicy.zoomFactor(Float.NaN), 0.001f)
        assertNotEquals(JunctionAutoZoomPolicy.zoomFactor(0f), JunctionAutoZoomPolicy.zoomFactor(0.5f))
    }
}
