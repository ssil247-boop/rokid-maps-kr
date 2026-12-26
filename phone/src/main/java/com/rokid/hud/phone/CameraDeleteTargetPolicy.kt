package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.81 (VOICE-SPEED-CAM-KEYWORD-01): **음성 "카메라 삭제" 실제 억제 대상 고르기** — 순수 Kotlin.
 *
 * 실주행 실패(`feedback_1798262160552`, `"단속 카메라 과속 카메라 삭제 제거"` → `removedUser=0 suppressed=0`):
 *  - 기존 삭제는 **현재 위치 120m 안**만 찾았다. 스냅샷을 보면 그 순간 가장 가까운 단속카메라는 401m(방금 지나온 신호 카메라)이었고,
 *    120m 안에는 아무 카메라가 없어 아무것도 지워지지 않았다.
 *  - 바로 전 제보(`feedback_1798262045901`, `"카메라 삭제"`)는 121.9m 앞 카메라를 두고 했는데 120m 경계에 1.9m 모자라 실패했다.
 *
 * 이제 삭제 대상은 다음 우선순위로 고른다.
 *  1. 지금 안내 중인 카메라([alertedKey]) — 방금 통과한 카메라도 포함(5분 기억으로 [HudStreamingService] 가 넘긴다).
 *  2. 그 밖에는 진행 방향(heading) 전방 ±75° 또는 측방 30m 안, **300m(알림 범위) 안**의 가까운 카메라(가까운 것 + 100m 안).
 *  3. 전방에 없으면 현재 위치 **120m 안**의 가장 가까운 카메라.
 *  한 번에 최대 [MAX_TARGETS]대(같은 교차로 다차로 중복 포함)까지만 억제한다.
 */
object CameraDeleteTargetPolicy {

    /** 알림 범위와 같은 검색 반경(m) — 화면에 카메라가 떠 있는 동안의 거리 */
    const val SEARCH_RADIUS_M = 300.0
    /** 안내 중 카메라 키를 찾을 때 조회 반경(m) — 표시 상한(1,000m) + 여유 */
    const val ALERTED_LOOKAHEAD_M = 1100.0
    /** 기존 현위치 삭제 반경(m) — 전방 카메라가 없을 때 폴백 */
    const val FALLBACK_RADIUS_M = 120.0
    /** 한 번에 억제할 최대 카메라 수 */
    const val MAX_TARGETS = 8
    /** 전방으로 보는 반각(도) */
    const val AHEAD_HALF_ANGLE_DEG = 75f
    /** 측방 허용(m) — 각도가 커도 이 거리 안이면 같은 자리로 본다 */
    const val ABEAM_LATERAL_M = 30.0
    /** 가장 가까운 전방 카메라에서 이 거리(m) 안의 카메라까지 함께 지운다(같은 교차로 중복) */
    const val CLUSTER_EXTRA_M = 100.0

    /** [from]→[to] 각도 차(-180..180). */
    fun angleDelta(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    private fun aheadList(
        scored: List<Pair<SpeedCamera, Double>>,
        lat: Double,
        lng: Double,
        headingDeg: Float?
    ): List<Pair<SpeedCamera, Double>> {
        if (headingDeg == null || !headingDeg.isFinite()) return emptyList()
        return scored.filter { (cam, d) ->
            val b = bearingDeg(lat, lng, cam.lat, cam.lng).toFloat()
            val ang = abs(angleDelta(headingDeg, b))
            val rad = Math.toRadians(ang.toDouble())
            val forward = d * cos(rad)
            val lateral = d * sin(rad)
            forward > 0.0 && (ang <= AHEAD_HALF_ANGLE_DEG || lateral <= ABEAM_LATERAL_M)
        }.sortedBy { it.second }
    }

    /**
     * 삭제(억제)할 카메라 목록.
     * @param cameras 현재 위치 주변 후보(넉넉히 [ALERTED_LOOKAHEAD_M] 반경으로 조회한 목록)
     * @param alertedKey 지금 안내 중(또는 방금 통과한) 카메라 키 — 없으면 null/빈 문자열
     */
    fun select(
        cameras: List<SpeedCamera>,
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        alertedKey: String? = null
    ): List<SpeedCamera> {
        if (cameras.isEmpty()) return emptyList()
        val withDist = cameras.map { it to haversineM(lat, lng, it.lat, it.lng) }
        if (!alertedKey.isNullOrBlank()) {
            val alerted = withDist.filter { it.first.key == alertedKey }.minByOrNull { it.second }
            if (alerted != null) {
                val near = withDist
                    .filter { it.first.key != alerted.first.key && it.second <= FALLBACK_RADIUS_M }
                    .sortedBy { it.second }
                return (listOf(alerted.first) + near.map { it.first }).take(MAX_TARGETS)
            }
        }
        val near = withDist.filter { it.second <= SEARCH_RADIUS_M }
        val ahead = aheadList(near, lat, lng, headingDeg)
        if (ahead.isNotEmpty()) {
            val nearest = ahead.first().second
            return ahead.filter { it.second <= nearest + CLUSTER_EXTRA_M }.take(MAX_TARGETS).map { it.first }
        }
        return near.filter { it.second <= FALLBACK_RADIUS_M }.sortedBy { it.second }.take(MAX_TARGETS).map { it.first }
    }
}
