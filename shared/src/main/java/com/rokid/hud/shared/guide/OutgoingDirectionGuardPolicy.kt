package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): **진출 방위(outgoing bearing) 역방향 가드** — 순수 Kotlin.
 *
 * 발니님 제보(2027-01-01 14:28): *"교차로 길안내시 안내방향에 맞는 교차로 이동방향표시 / -계양구청 사거리 / -계양구청 반대방향 임."*
 *
 * 회전 지점(교차로) 좌표에서 시설/랜드마크까지의 방위와, **회전 뒤 실제로 나아가는 진출 방위**의 각도 차이가
 * `|Δ| > 90°`(역방향)이면 그 랜드마크는 방면·방향 라벨 후보에서 **무조건 탈락**시킨다.
 * 좌표(방위)를 모르면 판정 근거가 없으므로 탈락시키지 않는다(기존 동작 유지 — 지어내지 않는다).
 *
 * 안드로이드에 의존하지 않는다.
 */
object OutgoingDirectionGuardPolicy {

    /** 역방향 판정 임계 각도(도) — 이 값을 **초과**(> 90°)할 때만 탈락. 정확히 90°(측면)는 허용. */
    const val MAX_DELTA_DEG = 90.0

    /** 두 방위(도)의 최소 각도 차(0..180). 한쪽이라도 유한하지 않으면 NaN. */
    fun angleDeltaDeg(a: Double, b: Double): Double {
        if (!a.isFinite() || !b.isFinite()) return Double.NaN
        val d = abs(((a - b) % 360.0 + 540.0) % 360.0 - 180.0)
        return d.coerceIn(0.0, 180.0)
    }

    /**
     * 좌표 A → B 방위(도, 0=북 · 90=동 · 180=남 · 270=서). 같은 점이거나 좌표가 유효하지 않으면 NaN.
     */
    fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        if (!lat1.isFinite() || !lng1.isFinite() || !lat2.isFinite() || !lng2.isFinite()) return Double.NaN
        if (lat1 !in -90.0..90.0 || lat2 !in -90.0..90.0) return Double.NaN
        if (lat1 == lat2 && lng1 == lng2) return Double.NaN
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lng2 - lng1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        if (x == 0.0 && y == 0.0) return Double.NaN
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /**
     * 대상 방위([targetBearingDeg] = 교차로 → 시설)가 진출 방위의 역방향인가.
     * 방위를 모르면(NaN) **허용**(탈락은 좌표가 있을 때만 — 요구사항: "좌표가 있는 시설/랜드마크는 … 탈락").
     */
    fun allowed(outgoingBearingDeg: Double, targetBearingDeg: Double): Boolean {
        val delta = angleDeltaDeg(outgoingBearingDeg, targetBearingDeg)
        if (!delta.isFinite()) return true
        return delta <= MAX_DELTA_DEG + 1e-9
    }

    /** 좌표로 직접 판정 — 교차로([fromLat],[fromLng]) 에서 시설([targetLat],[targetLng]) 방위를 진출 방위와 비교. */
    fun allowedTarget(
        outgoingBearingDeg: Double,
        fromLat: Double,
        fromLng: Double,
        targetLat: Double,
        targetLng: Double
    ): Boolean = allowed(outgoingBearingDeg, bearingDeg(fromLat, fromLng, targetLat, targetLng))

    /**
     * 경로 스텝 좌표열에서 [index] 회전 지점 **통과 뒤 진행 방위(진출 방위)** — 같은 좌표는 건너뛰고 다음에
     * 나오는 서로 다른 지점을 쓴다. 뒤쪽 지점이 없으면 NaN(판정 불가 → 허용).
     */
    fun outgoingBearing(points: List<Pair<Double, Double>>, index: Int): Double {
        val cur = points.getOrNull(index) ?: return Double.NaN
        for (j in index + 1 until points.size) {
            val nxt = points[j]
            if (nxt.first == cur.first && nxt.second == cur.second) continue
            val b = bearingDeg(cur.first, cur.second, nxt.first, nxt.second)
            if (b.isFinite()) return b
        }
        return Double.NaN
    }

    /** 두 좌표 사이 거리(m) — 같은 점·잘못된 좌표 판정에만 쓴다. */
    internal fun samePoint(lat1: Double, lng1: Double, lat2: Double, lng2: Double, epsDeg: Double = 1e-7): Boolean =
        abs(lat1 - lat2) <= epsDeg && abs(lng1 - lng2) <= epsDeg

    /** 좌표가 실제로 존재하는지(한국 범위 밖 0,0 포함) — 방위 판정 가능 여부. */
    fun hasCoord(lat: Double, lng: Double): Boolean =
        lat.isFinite() && lng.isFinite() && (lat != 0.0 || lng != 0.0) && sqrt(lat * lat + lng * lng) > 0.0
}
