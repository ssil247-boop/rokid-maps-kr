package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v0.72 (V072-MANEUVER): **경로선이 회전 지점에서 실제로 꺾이는 각도** — 우측 미니맵이 그리는 경로선과
 * 중앙 안내 화살표·문구가 같은 기하를 보게 하는 단일 기준(SSOT).
 *
 * - 실주행 제보(2026-12-24 19:20·19:23 봉오대로): 봉오대로를 직진 중인데 TMAP `turnType 18`(2시 방향)
 *   때문에 안내 문구가 `"2시 방향 우회전"` 으로 떴다. 경로선을 보면 그 지점에서 진행 방향이 거의 그대로
 *   (직진)인 경우가 많다 — 경로선이 |꺾임| ≤ [NEAR_STRAIGHT_DEG] 이면 대각선(slight) 안내를 직진으로 내린다.
 * - 좌/우를 뒤집지는 않는다(기하가 반대여도 무시). **거의 직진**일 때만 직진으로 내린다.
 * - 경로선이 없거나 점이 3개 미만, 회전 지점을 찾지 못하면 null — 기존 안내를 그대로 둔다(보수적).
 */
object TurnBendPolicy {

    /** 이 각도(°) 이하로 꺾이면 '거의 직진' 으로 본다. */
    const val NEAR_STRAIGHT_DEG = 20.0
    /** 방위 계산에서 무시할 너무 짧은 구간(m) */
    private const val MIN_SEGMENT_M = 3.0
    private const val EARTH_M_PER_DEG = 111_320.0

    /** -180..180 으로 정규화한 각도 차. */
    fun normalizedDelta(deg: Double): Double {
        if (!deg.isFinite()) return Double.NaN
        return ((deg % 360.0) + 540.0) % 360.0 - 180.0
    }

    /**
     * [turnLat],[turnLng] 에서 경로선이 꺾이는 각도(도).
     * 들어오는 구간 방위 → 나가는 구간 방위. 오른쪽 꺾임 +, 왼쪽 꺾임 −, 직진 0. 모르면 null.
     */
    fun exitDeltaDeg(waypoints: List<Waypoint>, turnLat: Double, turnLng: Double): Double? {
        if (waypoints.size < 3) return null
        if (!turnLat.isFinite() || !turnLng.isFinite()) return null
        if (turnLat == 0.0 && turnLng == 0.0) return null
        val idx = nearestIndex(waypoints, turnLat, turnLng) ?: return null
        val before = headingBefore(waypoints, idx) ?: return null
        val after = headingAfter(waypoints, idx) ?: return null
        return normalizedDelta(after - before)
    }

    /** |꺾임| 이 거의 직진 범위 안인가. 각도를 모르면 false(기존 유지). */
    fun isNearStraight(deltaDeg: Double?, thresholdDeg: Double = NEAR_STRAIGHT_DEG): Boolean =
        deltaDeg != null && deltaDeg.isFinite() && abs(deltaDeg) <= thresholdDeg

    /** 안내 방향 표기가 대각선(slight·keep) 계열인가. */
    fun isSlightManeuver(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase(java.util.Locale.US).orEmpty()
        return m.contains("slight") || m.contains("keep")
    }

    private fun nearestIndex(waypoints: List<Waypoint>, lat: Double, lng: Double): Int? {
        var best = -1
        var bestD = Double.MAX_VALUE
        for (i in waypoints.indices) {
            val d = distanceM(waypoints[i].latitude, waypoints[i].longitude, lat, lng)
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        if (best < 0) return null
        // 회전 지점이 첫 점·마지막 점에 너무 붙어 있으면 들어오는/나가는 구간을 판단할 수 없다.
        if (best == 0) return if (distanceM(waypoints[0].latitude, waypoints[0].longitude, lat, lng) <= MIN_SEGMENT_M) null else best
        if (best == waypoints.lastIndex) return null
        return best
    }

    private fun headingBefore(waypoints: List<Waypoint>, idx: Int): Double? {
        var i = idx - 1
        while (i >= 0) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            if (distanceM(a.latitude, a.longitude, b.latitude, b.longitude) >= MIN_SEGMENT_M) {
                return headingDeg(a.latitude, a.longitude, b.latitude, b.longitude)
            }
            i--
        }
        return null
    }

    private fun headingAfter(waypoints: List<Waypoint>, idx: Int): Double? {
        var i = idx
        while (i < waypoints.size - 1) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            if (distanceM(a.latitude, a.longitude, b.latitude, b.longitude) >= MIN_SEGMENT_M) {
                return headingDeg(a.latitude, a.longitude, b.latitude, b.longitude)
            }
            i++
        }
        return null
    }

    private fun headingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = lat2 - lat1
        val dLng = (lng2 - lng1) * cos(Math.toRadians((lat1 + lat2) / 2.0))
        val deg = Math.toDegrees(atan2(dLng, dLat))
        return (deg + 360.0) % 360.0
    }

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dx = (lng2 - lng1) * EARTH_M_PER_DEG * cos(Math.toRadians((lat1 + lat2) / 2.0))
        val dy = (lat2 - lat1) * EARTH_M_PER_DEG
        return sqrt(dx * dx + dy * dy)
    }
}
