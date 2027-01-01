package com.rokid.hud.phone

import com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * v0.95 (#8 `V95-UNDERPASS-OSM-SIDE-ENTER-MISCLASS-01`): **OSM 지하차도 옆길의 진입(ENTER) 오분류 수정** — 순수 정책.
 *
 * 기존 `NavigationManager.entryGuidanceFor` 는 OSM 후보의 `bearingDeg`(차량 → 지하차도 최근접점 방위)가
 * 진행 방위와 ±20° 안이면 무조건 `ENTER` 로 판정했다. 옆 지상도로로 지하차도 포털에 정면으로 다가가면
 * 최근접점이 정면이 되어 **옆길인데 진입("지하차도로 진입하세요")으로 오분류**됐다.
 *
 * 이제:
 *  1. 지하차도 **구간 축 방향**(p1→p2, oneway=-1 은 이미 뒤집혀 들어온다)과 진행 방향이 정렬(≤20°)이고,
 *  2. 차량이 구간 중심선 **위**(측방 오프셋 ≤ 5m)에 있을 때만 `ENTER`.
 *  그 밖의 정렬(또는 측방에 있음)이면 구간이 차량 진행 방향의 어느 쪽에 있는지로 `SIDE`/`SIDE_LEFT` 를 고른다.
 *  형상(포털)이 없거나 진행 방위를 모르면 방위 기반 옆길 판정으로 폴백한다 — 진입으로 단정하지 않는다.
 */
object UnderpassApproachPolicy {

    /** 차량이 지하차도 차로(중심선) 위에 있다고 보는 측방 오프셋(m) */
    const val ON_AXIS_LATERAL_M = 5.0
    /** 구간 축과 진행 방향을 정렬로 보는 최대 각(도) */
    const val AXIS_ALIGN_DEG = 20.0
    /** 구간 최소 길이(m) — 이보다 짧으면 축을 믿지 않는다 */
    const val MIN_SPAN_M = 5.0

    private fun angleDelta(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return abs(d)
    }

    /**
     * OSM 지하차도 후보 하나를 진행 방향 기준으로 분류한다.
     * @param travelDeg 진행 방위(도, 0=북). 모르면 NaN
     */
    fun classify(
        carLat: Double,
        carLng: Double,
        travelDeg: Double,
        cand: UnderpassDirectionGuardPolicy.Candidate
    ): UnderpassState {
        val hasPortals = !(cand.p1Lat == 0.0 && cand.p1Lng == 0.0) && !(cand.p2Lat == 0.0 && cand.p2Lng == 0.0) &&
            cand.p1Lat.isFinite() && cand.p1Lng.isFinite() && cand.p2Lat.isFinite() && cand.p2Lng.isFinite()
        if (hasPortals) {
            val cosLat = cos(Math.toRadians((cand.p1Lat + cand.p2Lat) / 2.0))
            val dx = (cand.p2Lng - cand.p1Lng) * 111_320.0 * cosLat
            val dy = (cand.p2Lat - cand.p1Lat) * 111_320.0
            val span = hypot(dx, dy)
            if (span >= MIN_SPAN_M) {
                val ux = dx / span
                val uy = dy / span
                // 차량 → 구간 중심선 위 최근접점(무한 직선) 오프셋
                val cx = (carLng - cand.p1Lng) * 111_320.0 * cosLat
                val cy = (carLat - cand.p1Lat) * 111_320.0
                val along = cx * ux + cy * uy
                val px = along * ux
                val py = along * uy
                val lateralX = px - cx
                val lateralY = py - cy
                val lateralM = hypot(lateralX, lateralY)
                if (travelDeg.isFinite()) {
                    val axisDeg = normalizeDeg(Math.toDegrees(atan2(ux, uy)))
                    val align = minOf(angleDelta(travelDeg, axisDeg), angleDelta(travelDeg, normalizeDeg(axisDeg + 180.0)))
                    if (align <= AXIS_ALIGN_DEG) {
                        if (lateralM <= ON_AXIS_LATERAL_M) return UnderpassState.ENTER
                        // 진행 방향 오른쪽 단위벡터 (동, 북) = (cos θ, -sin θ)
                        val rightX = cos(Math.toRadians(travelDeg))
                        val rightY = -sin(Math.toRadians(travelDeg))
                        val rightDot = lateralX * rightX + lateralY * rightY
                        return if (rightDot > 0.0) UnderpassState.SIDE else UnderpassState.SIDE_LEFT
                    }
                }
            }
        }
        // 폴백: 차량 → 최근접점 방위로 좌/우 옆길만 판정한다(진입으로 단정하지 않는다)
        if (!travelDeg.isFinite() || !cand.bearingDeg.isFinite()) return UnderpassState.SIDE
        return UnderpassClassifier.sideFromBearings(travelDeg, cand.bearingDeg)
    }

    private fun normalizeDeg(deg: Double): Double {
        var d = deg % 360.0
        if (d < 0.0) d += 360.0
        return d
    }
}
