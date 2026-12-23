package com.rokid.hud.phone

/**
 * v6.1 N-04: **구간단속 길이 추정기** — 표준데이터 `sectionLenM=0` 시점 카메라의 종점을 고른다.
 *
 * v6.0 은 같은 도로명 해시의 종점 중 최근접을 골라 **반대 방향 차로 종점**을 잡았다(실DB 46곳 중 26곳, 56.5%).
 * 이제 진행 방향(`directionCode`) 일치 종점을 우선하고, 일치하는 종점이 없으면 방향 불명(0) 종점만 허용하며,
 * 그마저 없으면 추정실패(0, unknown 유지)로 둔다 — 반대방향 종점으로 길이를 오추정하지 않는다.
 */
object SectionLengthEstimator {
    const val MIN_ESTIMATE_M = 100.0
    const val MAX_ESTIMATE_M = 30_000.0

    /** 추정에 쓸 종점 카메라를 고른다. 없으면 null. */
    fun chooseEnd(cam: SpeedCamera, ends: List<SpeedCamera>): Pair<SpeedCamera, Double>? {
        val candidates = ends.filter {
            it.isSectionEnd && it.isSection && (it.lat != cam.lat || it.lng != cam.lng)
        }
        if (candidates.isEmpty()) return null
        val dir = cam.directionCode
        // 1) 같은 directionCode 우선. 없으면 방향 미기재(0) 종점만 허용. 반대 방향(다른 비영 값)은 쓰지 않는다.
        val dirMatched = if (dir == 0) candidates else candidates.filter { it.directionCode == dir }
        val dirPool = when {
            dir == 0 -> candidates
            dirMatched.isNotEmpty() -> dirMatched
            else -> candidates.filter { it.directionCode == 0 }
        }
        // 2) 같은 도로명 해시 우선(해시 0이면 같은 도로명을 확인할 수 없으므로 해시 조건 없이)
        val pool = if (cam.roadNameHash != 0) dirPool.filter { it.roadNameHash == cam.roadNameHash } else dirPool
        val sameDir = if (dirPool.isNotEmpty() && pool.isNotEmpty()) {
            pool.map { it to haversineM(cam.lat, cam.lng, it.lat, it.lng) }
                .filter { it.second in MIN_ESTIMATE_M..MAX_ESTIMATE_M }
                .minByOrNull { it.second }
        } else null
        if (sameDir != null) return sameDir
        // v0.70 (SC-05): 같은 방향 종점이 없으면 **종점이 선언한 길이**(end.sectionLenM>0)와
        //   측정 거리가 ±25% 안에 드는 종점을 후보로 채택한다(반대방향이어도 거리 일치로 확인).
        return candidates.map { it to haversineM(cam.lat, cam.lng, it.lat, it.lng) }
            .filter { (_, dist) ->
                dist in MIN_ESTIMATE_M..MAX_ESTIMATE_M
            }
            .filter { (end, dist) ->
                val declared = end.sectionLenM
                declared > 0 && kotlin.math.abs(dist - declared) <= declared * 0.25
            }
            .minByOrNull { it.second }
    }

    /** 추정 길이(m). 알 수 없으면 0. */
    fun estimateLengthM(cam: SpeedCamera, ends: List<SpeedCamera>): Int {
        if (cam.sectionLenM > 0) return cam.sectionLenM
        return chooseEnd(cam, ends)?.second?.let { Math.round(it).toInt() } ?: 0
    }
}
