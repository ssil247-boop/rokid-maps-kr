package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.0 **다이내믹 줌(자동 확대)** 정책 단위 테스트.
 *
 *  - 교차로·지하차도·IC/JC 진입 300m 이내에서만 대상(300m 초과·직진·도착은 제외)
 *  - 300m 진입 → 부드럽게 1.0까지 상승 → 유지 → 구간 통과(대상 아님) → 스르륵 0으로 복귀
 *  - 폰 지도 목표 줌 = 주행 16.5 + 최대 +0.85(상한 17.4), 도보는 그대로 18.8
 */
class V50DynamicZoomTest {

    @Test
    fun `300m 이내 교차로 회전·지하차도·IC_JC 는 자동 확대 대상이다`() {
        assertTrue(DynamicZoomPolicy.isZoomTarget(250.0, "right", "우회전 — 만수사거리"))
        assertTrue(DynamicZoomPolicy.isZoomTarget(300.0, "left", "좌회전 — 시청앞"))
        assertTrue(DynamicZoomPolicy.isZoomTarget(120.0, "uturn", "유턴"))
        assertTrue(DynamicZoomPolicy.isZoomTarget(200.0, "straight", "서인천IC 진출"))
        assertTrue(DynamicZoomPolicy.isZoomTarget(150.0, "straight", "만수 교차로"))
        assertTrue(DynamicZoomPolicy.isZoomTarget(250.0, "straight", "지하차도 진입", underpass = "enter"))
        assertTrue(DynamicZoomPolicy.isZoomTarget(200.0, "straight", "고가도로 진입", structureKind = "overpass"))
        assertTrue(DynamicZoomPolicy.isZoomTarget(100.0, "straight", "", structureKind = "tunnel"))
    }

    @Test
    fun `300m 밖이거나 직진·도착·정보 없음은 자동 확대 대상이 아니다`() {
        assertFalse(DynamicZoomPolicy.isZoomTarget(300.1, "right", "우회전 — 만수사거리"))
        assertFalse(DynamicZoomPolicy.isZoomTarget(600.0, "right", "우회전 — 만수사거리"))
        assertFalse(DynamicZoomPolicy.isZoomTarget(-1.0, "right", "우회전"))
        assertFalse(DynamicZoomPolicy.isZoomTarget(150.0, "straight", "직진 — 큰길"))
        assertFalse(DynamicZoomPolicy.isZoomTarget(30.0, "arrive", "목적지 도착"))
        assertFalse(DynamicZoomPolicy.isZoomTarget(Double.NaN, "right", "우회전"))
    }

    @Test
    fun `300m 진입 - 유지 - 통과 복귀가 부드럽게 보간된다`() {
        val tracker = DynamicZoomPolicy.Tracker(smoothSeconds = 0.6f)
        assertEquals(0f, tracker.boost, 0.0001f)

        // 300m 진입: 0.3초 뒤 절반, 0.6초 뒤 1.0
        var t = 0L
        tracker.update(true, t)
        assertEquals(0f, tracker.boost, 0.0001f) // 첫 호출은 경과 시간 0
        t += 300
        assertEquals(0.5f, tracker.update(true, t), 0.001f)
        t += 300
        assertEquals(1.0f, tracker.update(true, t), 0.001f)

        // 유지 구간(계속 대상): 1.0 유지
        t += 1000
        assertEquals(1.0f, tracker.update(true, t), 0.0001f)

        // 구간 통과(다음 스텝이 400m 밖 → 대상 아님): 0.3초에 절반, 0.6초에 0
        t += 300
        assertEquals(0.5f, tracker.update(false, t), 0.01f)
        t += 300
        assertEquals(0.0f, tracker.update(false, t), 0.001f)
        // 계속 비대상이면 0 유지
        t += 1000
        assertEquals(0f, tracker.update(false, t), 0.0001f)
    }

   

    @Test
    fun `폰 지도 목표 줌은 주행에서 최대 17_35 이고 도보는 그대로다`() {
        assertEquals(16.5, DynamicZoomPolicy.phoneTargetZoom(false, 0f), 0.0001)
        assertEquals(16.5, DynamicZoomPolicy.phoneTargetZoom(false, 0f), 0.0001)
        assertEquals(16.5 + DynamicZoomPolicy.PHONE_ZOOM_GAIN, DynamicZoomPolicy.phoneTargetZoom(false, 1f), 0.0001)
        assertTrue(DynamicZoomPolicy.phoneTargetZoom(false, 1f) <= DynamicZoomPolicy.PHONE_ZOOM_MAX)
        // 범위 밖은 자른다
        assertEquals(DynamicZoomPolicy.phoneTargetZoom(false, 1f), DynamicZoomPolicy.phoneTargetZoom(false, 5f), 0.0001)
        // 도보는 근접 줌 18.8 그대로(자동 확대 없음)
        assertEquals(PhoneNavMapPolicy.WALK_ZOOM, DynamicZoomPolicy.phoneTargetZoom(true, 1f), 0.0001)
    }

    @Test
    fun `진입과 복귀는 폰 지도 줌 스텝으로도 끊기지 않는다`() {
        var zoom = PhoneNavMapPolicy.DRIVE_ZOOM
        val target = DynamicZoomPolicy.phoneTargetZoom(false, 1f)
        repeat(10) { zoom = PhoneNavMapPolicy.stepZoom(zoom, target) }
        assertEquals(target, zoom, 0.0001)
        assertTrue(zoom > PhoneNavMapPolicy.DRIVE_ZOOM)
    }
}
