package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * v0.82 (ROUTE-DIRECTION-GUARD-ALL-01): **모든 안내·그림 표시는 길안내 진행방향 기준** — 순수 Kotlin.
 *
 * 발니님 확정 원칙(2026-12-26 18:00): `"반대방향인 경우, 고가, 지하차도 등 표시하면 안돼 그건 오류야.
 * 모든 안내표시는 길안내 진행방향 기준야"`.
 *
 * - 지하차도·고가·대교·터널·고속도로 진입로 같은 **구조물 구간(polyline)** 은 진행 방향 앞쪽 **포털**이
 *   [PORTAL_RANGE_M] 안일 때만 안내한다. 구간 안쪽 옆(가운데)·반대편 진입로·먼 포털은 차단한다.
 * - `oneway` 구간이 진행 방향과 반대(>90°)면 차단한다.
 * - **진행 방위를 모르면(NaN·비유한값) 가드를 건너뛴다(폴백 안내)** — 0°(북)으로 흘러 정상 진입로를
 *   오차단하던 v0.81 실측(A14·A15)을 막는다.
 * - 도로 알림·카메라처럼 점 형태 요소는 진행 방향 **뒤쪽(±90° 밖)** 이면 표시하지 않는다([isAheadOfTravel]).
 */
object RouteDirectionGuardPolicy {

    /** 진입로(포털)로 인정하는 거리(m) */
    const val PORTAL_RANGE_M = 150.0
    /** 차량이 구간 양 끝 포털에서 이 거리(m) 안이면 '구간 안'으로 보지 않는다(포털 바로 옆은 허용) */
    const val PORTAL_EDGE_MARGIN_M = 10.0
    /** 진행 방향 '앞쪽'으로 보는 최소 코사인(약 ±87°) */
    const val AHEAD_MIN_COS = 0.05
    /** 구간 최소 길이(m) — 이보다 짧으면 형상 정보를 믿지 않는다 */
    const val MIN_SPAN_M = 5.0
    /** 경계 부동소수 오차 허용(m) — 정확히 150.0m 앞도 포털 범위 안으로 본다(A19) */
    const val RANGE_EPS_M = 1e-6

    private fun bearingDeg(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): Double {
        val north = (toLat - fromLat) * 111_320.0
        val east = (toLng - fromLng) * 111_320.0 * cos(Math.toRadians((fromLat + toLat) / 2.0))
        if (abs(north) < 1e-9 && abs(east) < 1e-9) return 0.0
        var deg = Math.toDegrees(atan2(east, north))
        if (deg < 0) deg += 360.0
        return deg
    }

    private fun distM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dy = (lat2 - lat1) * 111_320.0
        val dx = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return hypot(dx, dy)
    }

    private fun angleDeltaDeg(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }

    /**
     * 진행 방향([travelDeg]) 기준으로 점([targetLat],[targetLng])이 앞쪽(±90°)인가.
     * 진행 방위를 모르면 true(가드 건너뛰기 — 0° 폴백으로 오차단하지 않는다).
     */
    fun isAheadOfTravel(
        carLat: Double,
        carLng: Double,
        travelDeg: Double,
        targetLat: Double,
        targetLng: Double,
        minCos: Double = 0.0
    ): Boolean {
        if (!travelDeg.isFinite()) return true
        val d = distM(carLat, carLng, targetLat, targetLng)
        if (d < 1.0) return true
        val b = bearingDeg(carLat, carLng, targetLat, targetLng)
        return cos(Math.toRadians(angleDeltaDeg(travelDeg, b))) >= minCos
    }

    /**
     * 구조물 구간(polyline: 포털 p1→p2)을 지금 진행 방향에서 진입로로 안내해도 되는가.
     *  - 형상(포털) 없음 · 구간 < [MIN_SPAN_M] · 진행방위 미상 → true (기존 동작 폴백)
     *  - 구간 안쪽 옆(가운데) → false
     *  - oneway 가 진행 방향과 반대 → false
     *  - 진행 방향 앞쪽 가장 가까운 포털이 [portalRangeM] (+eps) 안 → true, 아니면 false
     */
    fun spanGuides(
        carLat: Double,
        carLng: Double,
        travelDeg: Double,
        p1Lat: Double,
        p1Lng: Double,
        p2Lat: Double,
        p2Lng: Double,
        oneway: Boolean,
        portalRangeM: Double = PORTAL_RANGE_M
    ): Boolean {
        val havePortals = !(p1Lat == 0.0 && p1Lng == 0.0) && !(p2Lat == 0.0 && p2Lng == 0.0) &&
            p1Lat.isFinite() && p1Lng.isFinite() && p2Lat.isFinite() && p2Lng.isFinite()
        if (!havePortals) return true
        // v0.82 (#6): 방위 미상(NaN)은 가드 건너뛰기 — 0°(북)으로 흘려 정상 진입로를 오차단하지 않는다
        if (!travelDeg.isFinite()) return true
        val cosLat = cos(Math.toRadians((p1Lat + p2Lat) / 2.0))
        val dx = (p2Lng - p1Lng) * 111_320.0 * cosLat
        val dy = (p2Lat - p1Lat) * 111_320.0
        val span = hypot(dx, dy)
        if (span < MIN_SPAN_M) return true
        val cx = (carLng - p1Lng) * 111_320.0 * cosLat
        val cy = (carLat - p1Lat) * 111_320.0
        val along = (cx * dx + cy * dy) / span
        // 1) 차량이 구간 안쪽 옆(가운데) → 진입로가 아니다
        if (along > PORTAL_EDGE_MARGIN_M && along < span - PORTAL_EDGE_MARGIN_M) return false
        // 2) oneway 구간이 진행 방향과 반대(반대편 진입로)
        val tx = sin(Math.toRadians(travelDeg))
        val ty = cos(Math.toRadians(travelDeg))
        if (oneway) {
            val wx = dx / span
            val wy = dy / span
            if (tx * wx + ty * wy < 0.0) return false
        }
        // 3) 진행 방향 앞쪽의 가장 가까운 포털이 portalRangeM 안
        val d1 = distM(carLat, carLng, p1Lat, p1Lng)
        val d2 = distM(carLat, carLng, p2Lat, p2Lng)
        val b1 = bearingDeg(carLat, carLng, p1Lat, p1Lng)
        val b2 = bearingDeg(carLat, carLng, p2Lat, p2Lng)
        val ahead1 = cos(Math.toRadians(angleDeltaDeg(travelDeg, b1))) >= AHEAD_MIN_COS
        val ahead2 = cos(Math.toRadians(angleDeltaDeg(travelDeg, b2))) >= AHEAD_MIN_COS
        val aheadDist = listOfNotNull(d1.takeIf { ahead1 }, d2.takeIf { ahead2 }).minOrNull() ?: return false
        return aheadDist <= portalRangeM + RANGE_EPS_M
    }

    /** oneway 구간 방향([spanDirDeg])이 진행 방향([travelDeg])과 반대인가. 방위를 모르면 false. */
    fun isOppositeOneway(travelDeg: Double, spanDirDeg: Double, oneway: Boolean): Boolean {
        if (!oneway || !travelDeg.isFinite() || !spanDirDeg.isFinite()) return false
        return cos(Math.toRadians(angleDeltaDeg(travelDeg, spanDirDeg))) < 0.0
    }
}
