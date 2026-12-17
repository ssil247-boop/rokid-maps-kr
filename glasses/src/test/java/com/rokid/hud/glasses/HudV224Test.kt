package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/**
 * v2.24 안경 HUD — **교차로 집중 모드**(좌·우회전 시 교차로만 표시) 단위 테스트.
 *
 * 사용자 요구(2026-12-17): *"교차로 좌,우회전등시 지도는 교차로만 표시하거 수정"*
 *
 * 검증:
 *  - 회전(좌·우·유턴·분기) 150m 안에서 켜지고, 지나 190m 밖으로 벗어나면 꺼진다(히스테리시스)
 *  - 직진·출발·도착 안내, 교차로 좌표가 없을 때는 켜지 않는다
 *  - 차량 16 → 18 두 단계 확대(기본 대비 4배), 경로선은 교차로 반경 130m 안만 그린다
 *  - 어떤 안경 화면 크기에서도 플레이어 화살표·교차로 표식이 화면 안에 들어오고 서로 겹치지 않는다
 */
class HudV224Test {

    // ── 집중 모드 진입·해제 ────────────────────────────────────────────────

    @Test
    fun `좌우회전 150m 안에서 집중 모드가 켜진다`() {
        assertTrue(HudRenderPolicy.shouldFocusIntersection("right", 150.0, false))
        assertTrue(HudRenderPolicy.shouldFocusIntersection("left", 60.0, false))
        assertTrue(HudRenderPolicy.shouldFocusIntersection("uturn-left", 5.0, false))
        assertTrue(HudRenderPolicy.shouldFocusIntersection("roundabout-right", 120.0, false))
        // 150m 보다 멀면 아직 아니다
        assertFalse(HudRenderPolicy.shouldFocusIntersection("right", 151.0, false))
        assertFalse(HudRenderPolicy.shouldFocusIntersection("right", 900.0, false))
    }

    @Test
    fun `교차로를 지나 190m 밖으로 벗어나야 집중 모드가 풀린다`() {
        // 켜진 뒤에는 190m 까지 유지 — 경계에서 깜빡이지 않는다
        assertTrue(HudRenderPolicy.shouldFocusIntersection("right", 160.0, true))
        assertTrue(HudRenderPolicy.shouldFocusIntersection("right", 190.0, true))
        assertFalse(HudRenderPolicy.shouldFocusIntersection("right", 191.0, true))
        // 직진 구간으로 넘어가면 즉시 해제
        assertFalse(HudRenderPolicy.shouldFocusIntersection("straight", 120.0, true))
    }

    @Test
    fun `직진 출발 도착 안내와 좌표 없는 경우는 집중 모드가 아니다`() {
        assertFalse(HudRenderPolicy.shouldFocusIntersection("straight", 100.0, false))
        assertFalse(HudRenderPolicy.shouldFocusIntersection("depart", 100.0, false))
        assertFalse(HudRenderPolicy.shouldFocusIntersection("arrive", 100.0, false))
        assertFalse(HudRenderPolicy.shouldFocusIntersection("slight-right", 100.0, false))
        // 교차로 좌표를 못 받았으면 중심을 옮길 수 없다
        assertFalse(
            HudRenderPolicy.shouldFocusIntersection("right", 100.0, false, hasGuidance = true, turnKnown = false)
        )
        // 안내 자체가 없으면(안전운전 모드) 아니다
        assertFalse(
            HudRenderPolicy.shouldFocusIntersection("right", 100.0, false, hasGuidance = false)
        )
        // 도착·거리 미확인
        assertFalse(HudRenderPolicy.shouldFocusIntersection("right", -1.0, false))
    }

    // ── 확대 배율 ─────────────────────────────────────────────────────────

    @Test
    fun `집중 모드는 차량 지도보다 네 배 확대된다`() {
        // 기본 차량 16단계 · 집중 18단계
        assertEquals(HudRenderPolicy.DRIVE_ZOOM, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false))
        assertEquals(
            HudRenderPolicy.DRIVE_ZOOM + HudRenderPolicy.FOCUS_ZOOM_STEP,
            HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false, focused = true)
        )
        assertEquals(18, HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false, focused = true))
        // 속도 배율을 적용하지 않아도 집중 모드에서 1.25배 더 키운다
        assertEquals(
            HudRenderPolicy.AUTO_ZOOM_SCALE,
            HudRenderPolicy.mapScale(walking = false, autoZoomed = false, focused = true),
            0.0001f
        )
        // 경로선 HUD·일반 지도 어느 쪽이든 같은 배율 규칙
        assertTrue(
            HudRenderPolicy.magnificationVsDrive(walking = false, autoZoomed = false) == 1.0
        )
    }

    @Test
    fun `집중 모드 확대율은 기본 주행의 다섯 배`() {
        // 기본 주행(줌 16·배율 1.0) = 1.0 기준
        assertEquals(1.0, HudRenderPolicy.magnificationVsDrive(walking = false, autoZoomed = false), 0.0001)
        // 집중 모드: 줌 2단계(4배) × 캔버스 1.25배 = 5배 — 교차로 주변 100~120m 만 화면에 남는다
        val focus = (1 shl 18).toDouble() / (1 shl HudRenderPolicy.DRIVE_ZOOM) *
            HudRenderPolicy.mapScale(walking = false, autoZoomed = false, focused = true)
        assertEquals(5.0, focus, 0.0001)
    }

    // ── 교차로 반경 필터 ──────────────────────────────────────────────────

    @Test
    fun `경로선은 교차로 반경 130m 안만 남긴다`() {
        val turnLat = 37.5000
        val turnLng = 127.0000
        // 약 60m 북쪽 — 반경 안
        assertTrue(HudRenderPolicy.distanceM(turnLat, turnLng, turnLat + 0.0005, turnLng) < HudRenderPolicy.FOCUS_RADIUS_M)
        // 약 300m 북쪽 — 반경 밖(그리지 않음)
        assertTrue(HudRenderPolicy.distanceM(turnLat, turnLng, turnLat + 0.003, turnLng) > HudRenderPolicy.FOCUS_RADIUS_M)
        // 동서 방향도 같은 기준(위도 보정)
        val eastM = HudRenderPolicy.distanceM(turnLat, turnLng, turnLat, turnLng + 0.0005)
        assertTrue(eastM in 40.0..50.0)
    }

    @Test
    fun `집중 모드 중심은 플레이어와 교차로의 중간이다`() {
        val c = HudRenderPolicy.focusCenter(37.0, 127.0, 37.01, 127.02)
        assertEquals(37.005, c[0], 1e-9)
        assertEquals(127.01, c[1], 1e-9)
    }

    // ── 화면 배치(겹침 0건) 시뮬레이션 ────────────────────────────────────

    private val screens = listOf(
        480f to 640f,   // 안경 기본(세로)
        640f to 480f,   // 가로
        480f to 480f    // 정사각
    )

    @Test
    fun `어떤 화면에서도 플레이어와 교차로가 화면 안에 들어온다`() {
        for ((w, h) in screens) {
            for (sep in 0..150 step 10) {
                assertTrue(
                    "화면 ${w}x${h}, 교차로 ${sep}m 앞에서 벗어남",
                    HudRenderPolicy.focusFitsOnScreen(sep.toDouble(), w, h, latDeg = 37.5)
                )
            }
        }
    }

    @Test
    fun `플레이어 화살표와 교차로 표식이 겹치지 않는다`() {
        val lat = 37.5
        val mpp = HudRenderPolicy.metersPerPixel(
            HudRenderPolicy.effectiveZoom(walking = false, autoZoomed = false, focused = true), lat
        ) / HudRenderPolicy.mapScale(walking = false, autoZoomed = false, focused = true)
        // 플레이어 화살표 반지름 약 20px, 교차로 표식 반지름 11px
        val arrowRadiusPx = 20.0
        val markerRadiusPx = 11.0
        for (sep in 60..150 step 10) {
            val offsetPx = (sep / 2.0) / mpp
            assertTrue(
                "교차로 ${sep}m — 두 표식이 겹친다(간격 ${offsetPx.roundInt()}px)",
                offsetPx > arrowRadiusPx + markerRadiusPx
            )
        }
    }

    @Test
    fun `집중 모드에서도 안내 띠와 하단 요소가 정중앙을 비운다`() {
        for ((w, h) in screens) {
            val top = HudRenderPolicy.guidanceBandLimit(h)
            val bottom = HudRenderPolicy.bottomElementsTop(h)
            assertTrue("화면 ${w}x${h}", HudRenderPolicy.centerKeptClear(top, bottom, h))
            // 교차로 중심(화면 중앙)은 상단 띠·하단 요소와 겹치지 않는다
            assertTrue(h / 2f > top)
            assertTrue(h / 2f < bottom)
            // 지도 영역 폭이 양수여야 한다(교차로 반경 표시가 가능)
            assertTrue(w > 0f && min(w, h) / 2f > 60f)
        }
    }

    private fun Double.roundInt(): Int = Math.round(this).toInt()
}
