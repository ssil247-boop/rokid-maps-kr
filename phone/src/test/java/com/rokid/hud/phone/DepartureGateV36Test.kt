package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.6 출발 위치 정교화 · 주차장 유턴/좌회전 억제 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"출발시 바로 좌회전등 하지말것 - 특히 출발전 주차장에서 유턴등 안내 - 출발시 위치 정교하게"*
 *
 *  - [DeparturePositionFilter] : 정확도 나쁜 초기·네트워크 좌표를 버리고 좋은 fix 3회 연속 수렴으로 출발 좌표를 확정
 *  - [DepartureUturnGuard] : 출발 검증 전에는 유턴 안내를 무조건 차단, 출발 반경(60m) 안 저속·방위 불안정도 차단
 *  - [GpsMovementGate] : 누적 실제 이동 25m · 속도 1.5m/s(약 5.4km/h) 이상이어야 출발로 인정
 */
class DepartureGateV36Test {

    private fun sample(lat: Double, lng: Double, acc: Float = 8f, t: Long) =
        GpsSample(lat = lat, lng = lng, accuracyM = acc, speedMps = 0f, timeMs = t)

    @Test
    fun `정확도 나쁜 초기 좌표는 버리고 좋은 fix 3회 연속으로 출발 좌표를 정한다`() {
        val filter = DeparturePositionFilter()
        val baseLat = 37.4560
        val baseLng = 126.7050

        // 정확도 80m · 120m — 네트워크·초기 점프, 버린다
        assertFalse(filter.onFix(sample(baseLat + 0.01, baseLng, acc = 80f, t = 1000)))
        assertFalse(filter.onFix(sample(baseLat - 0.02, baseLng, acc = 120f, t = 2000)))
        assertEquals(2, filter.rejectedAccuracy)
        assertFalse(filter.converged)

        // 좋은 fix 2개까지는 아직 수렴 전
        assertTrue(filter.onFix(sample(baseLat, baseLng, acc = 8f, t = 3000)))
        assertFalse(filter.converged)
        assertTrue(filter.onFix(sample(baseLat + 0.00002, baseLng, acc = 8f, t = 4000)))
        assertFalse(filter.converged)

        // 세 번째 좋은 fix — 수렴 완료, 출발 좌표는 좋은 fix 들의 평균 부근
        assertTrue(filter.onFix(sample(baseLat + 0.00003, baseLng, acc = 6f, t = 5000)))
        assertTrue(filter.converged)
        assertEquals(baseLat + 0.00002, filter.anchorLat, 0.00002)
        assertEquals(baseLng, filter.anchorLng, 0.00002)
    }

    @Test
    fun `좋은 fix 사이에 나쁜 fix 가 끼면 연속 수렴이 끊긴다`() {
        val filter = DeparturePositionFilter()
        val lat = 37.4560
        val lng = 126.7050
        assertTrue(filter.onFix(sample(lat, lng, 8f, 1000)))
        assertTrue(filter.onFix(sample(lat, lng, 8f, 2000)))
        assertFalse("정확도 50m", filter.onFix(sample(lat, lng, 50f, 3000)))
        assertFalse(filter.converged)
        assertTrue(filter.onFix(sample(lat, lng, 8f, 4000)))
        assertFalse("다시 1개부터", filter.converged)
        assertTrue(filter.onFix(sample(lat, lng, 8f, 5000)))
        assertFalse("아직 2개", filter.converged)
        assertTrue(filter.onFix(sample(lat, lng, 8f, 6000)))
        assertTrue(filter.converged)
    }

    @Test
    fun `수렴 중 갑자기 멀리 튀는 좌표는 새 후보로 다시 센다`() {
        val filter = DeparturePositionFilter()
        val lat = 37.4560
        val lng = 126.7050
        assertTrue(filter.onFix(sample(lat, lng, 8f, 1000)))
        // 1초 뒤 50m 밖 — 튐으로 보고 이 fix 부터 다시 센다
        assertTrue(filter.onFix(sample(lat + 0.00045, lng, 8f, 2000)))
        assertFalse(filter.converged)
    }

    @Test
    fun `출발 검증 전에는 유턴 안내를 절대 내보내지 않는다`() {
        val guard = DepartureUturnGuard()
        val departed = false
        assertTrue("미이동 — 유턴 차단", guard.shouldBlock(isUturn = true, distanceFromStartM = 5.0, speedMps = 2f, departed = departed))
        assertTrue("미이동 — 먼 거리여도 차단", guard.shouldBlock(true, 200.0, 10f, departed))
        assertFalse("유턴이 아니면 상관없다", guard.shouldBlock(false, 5.0, 2f, departed))
    }

    @Test
    fun `출발 반경 안 저속이나 방위 불안정이면 유턴을 막는다`() {
        val guard = DepartureUturnGuard()
        // 출발 검증은 됐지만 주차장 반경(60m) 안에서 저속(0.8m/s) → 유턴 차단
        assertTrue(guard.shouldBlock(true, 20.0, 0.8f, departed = true, bearingStable = true))
        // 방위가 불안정하면 속도가 있어도 차단
        assertTrue(guard.shouldBlock(true, 30.0, 5f, departed = true, bearingStable = false))
        // 반경 안이라도 속도 충분 + 방위 안정 → 허용
        assertFalse(guard.shouldBlock(true, 30.0, 4f, departed = true, bearingStable = true))
        // 반경 밖(80m) + 출발 검증 완료 → 허용
        assertFalse(guard.shouldBlock(true, 80.0, 4f, departed = true, bearingStable = false))
    }

    @Test
    fun `방위가 세 번 연속 비슷해야 안정으로 본다`() {
        val guard = DepartureUturnGuard()
        guard.onHeading(90.0)
        assertFalse(guard.bearingStable)
        guard.onHeading(95.0)
        assertFalse(guard.bearingStable)
        guard.onHeading(100.0)
        assertTrue(guard.bearingStable)
        // 갑자기 90° 바뀌면 다시 불안정
        guard.onHeading(200.0)
        assertFalse(guard.bearingStable)
        // 방위 없음 → 불안정
        guard.onHeading(null)
        assertFalse(guard.bearingStable)
    }

    @Test
    fun `이동 게이트 - 누적 25m 와 1_5m_s 를 모두 넘어야 출발로 인정한다`() {
        val gate = GpsMovementGate()
        val baseLat = 37.4560
        val baseLng = 126.7050
        assertFalse(gate.onFix(baseLat, baseLng, 0f))
        // 10m 씩 2번 = 20m (속도 충분해도 거리 부족)
        assertFalse(gate.onFix(baseLat + 0.00009, baseLng, 3f))
        assertFalse(gate.onFix(baseLat + 0.00018, baseLng, 3f))
        assertEquals(20.0, gate.cumulativeM, 2.0)
        // 1.2m/s 는 느림 — 거리가 쌓여도 아직
        assertFalse(gate.onFix(baseLat + 0.00027, baseLng, 1.2f))
        assertFalse(gate.hasMoved)
        // 1.6m/s + 누적 30m → 출발 인정
        assertTrue(gate.onFix(baseLat + 0.00027, baseLng, 1.6f))
        assertTrue(gate.hasMoved)
    }

    @Test
    fun `이동 게이트 - 도로 매칭이 안정되면 누적 15m 부터 허용한다`() {
        val gate = GpsMovementGate()
        val baseLat = 37.4560
        val baseLng = 126.7050
        gate.onFix(baseLat, baseLng, 0f)
        assertFalse(gate.onFix(baseLat + 0.00014, baseLng, 2f, routeStable = false)) // 약 15.6m
        assertTrue(gate.onFix(baseLat + 0.00014, baseLng, 2f, routeStable = true))
    }

    @Test
    fun `이동 게이트 - GPS 순간 점프 100m 초과는 누적하지 않는다`() {
        val gate = GpsMovementGate()
        val baseLat = 37.4560
        val baseLng = 126.7050
        gate.onFix(baseLat, baseLng, 0f)
        assertFalse(gate.onFix(baseLat + 0.02, baseLng, 5f)) // 약 2.2km 점프
        assertEquals(0.0, gate.cumulativeM, 0.001)
    }
}
