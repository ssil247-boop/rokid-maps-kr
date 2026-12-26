package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * v0.81 (UNDERPASS-DIRECTION-GUARD-01): **지하차도 반대편 진입로 오안내 방지** — 순수 Kotlin.
 *
 * 음성 제보(`feedback_1798261712798`, 장제로 37.537196 126.734239):
 * `"지하차도는 반대편에서 진입로임 현 위치에는 들어가는 위치 없음"`.
 *
 * 실제 OSM 구조(2026-12-26 확인):
 *  - 장제로 지하차도 way(`tunnel=yes, layer=-1, lanes=4, oneway=no`)는 남(37.536944)→북(37.538992) 구간.
 *  - 차량은 그 **구간 한가운데 옆 지상 도로**를 남쪽으로 달리고 있었다(진입로가 아닌 위치).
 *  - 기존 코드는 지하차도 중심까지 거리(88m ≤ 150m)만 보고 "지하차도 좌측 옆길"을 안내했다.
 *
 * 이제 OSM 지하차도 근접 안내는 다음을 모두 만족할 때만 한다.
 *  1. 차량이 지하차도 **구간(polyline span)의 안쪽 옆**에 나란히 있지 않다 — 구간 안이면 진입로가 아니므로 안내하지 않는다.
 *  2. 진행 방향 **앞쪽**에 있는 가장 가까운 **포털(way 끝점)**이 [PORTAL_RANGE_M](150m) 안이다.
 *  3. `oneway` 지하차도가 진행 방향과 **반대**(>90°)가 아니다(반대편 진입로).
 *  지하차도 형상(포털 좌표)을 모르면 기존 동작(안내)으로 폴백한다 — 지어내지 않는다.
 */
object UnderpassDirectionGuardPolicy {

    /** 진입로(포털)로 인정하는 거리(m) */
    const val PORTAL_RANGE_M = 150.0
    /** 차량이 구간 양 끝 포털에서 이 거리(m) 안이면 '구간 안'으로 보지 않는다(포털 바로 옆은 허용) */
    const val PORTAL_EDGE_MARGIN_M = 10.0
    /** 진행 방향 '앞쪽'으로 보는 최소 코사인(약 ±87°) */
    const val AHEAD_MIN_COS = 0.05
    /** 지하차도 최소 길이(m) — 이보다 짧으면 형상 정보를 믿지 않는다 */
    const val MIN_SPAN_M = 5.0

    private fun havePortals(p1Lat: Double, p1Lng: Double, p2Lat: Double, p2Lng: Double): Boolean =
        !(p1Lat == 0.0 && p1Lng == 0.0) && !(p2Lat == 0.0 && p2Lng == 0.0) &&
            p1Lat.isFinite() && p1Lng.isFinite() && p2Lat.isFinite() && p2Lng.isFinite()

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
     * 지금 진행 방향([travelDeg])에서 이 지하차도를 근접 안내(진입/옆길)로 보여도 되는가.
     * 포털 좌표를 모르면 true(기존 동작 폴백).
     * @param oneway 지하차도 way 가 oneway 인가(방향이 p1→p2 로 고정)
     */
    fun shouldGuide(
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
        if (!havePortals(p1Lat, p1Lng, p2Lat, p2Lng)) return true
        if (!travelDeg.isFinite()) return false
        // 로컬 미터 좌표 (동 = +x, 북 = +y)
        val cosLat = cos(Math.toRadians((p1Lat + p2Lat) / 2.0))
        val dx = (p2Lng - p1Lng) * 111_320.0 * cosLat
        val dy = (p2Lat - p1Lat) * 111_320.0
        val span = hypot(dx, dy)
        if (span < MIN_SPAN_M) return true
        val cx = (carLng - p1Lng) * 111_320.0 * cosLat
        val cy = (carLat - p1Lat) * 111_320.0
        val along = (cx * dx + cy * dy) / span
        // 1) 차량이 지하차도 구간 안쪽 옆(가운데) → 진입로가 아니다
        if (along > PORTAL_EDGE_MARGIN_M && along < span - PORTAL_EDGE_MARGIN_M) return false
        // 2) oneway 지하차도가 진행 방향과 반대(반대편 진입로)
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
        val aheadDist = listOfNotNull(
            d1.takeIf { ahead1 },
            d2.takeIf { ahead2 }
        ).minOrNull() ?: return false
        return aheadDist <= portalRangeM
    }
}
