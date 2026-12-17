package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint

/**
 * 2시간 연속 주행 휴식 알림 (v2.22).
 *
 * 주행(차량 안내)을 시작한 시각을 기준으로 2시간이 지나면 한 번 알리고, 그 뒤로는 1시간마다 알린다.
 * 내비를 끊거나 15분 넘게 멈춰 서면 주행 세션이 초기화된다([shouldKeepSession]).
 * 순수 계산만 담당한다(실제 음성·POI 조회는 HudStreamingService).
 */
object RestReminderPolicy {

    /** 첫 휴식 알림까지의 주행 시간 — 2시간. */
    const val FIRST_AFTER_MS = 2L * 60 * 60 * 1000
    /** 이후 반복 알림 간격 — 1시간. */
    const val REPEAT_EVERY_MS = 60L * 60 * 1000
    /** 이만큼(15분) 넘게 서 있으면 주행 세션을 끊는다(주차·정차로 간주). */
    const val STATIONARY_RESET_MS = 15L * 60 * 1000

    /**
     * 지금 휴식 알림을 내야 하는지.
     * @param driveStartMs 주행 세션 시작 시각(0이면 세션 없음)
     * @param lastReminderMs 마지막으로 알린 시각(0이면 아직 없음)
     */
    fun isDue(driveStartMs: Long, lastReminderMs: Long, nowMs: Long): Boolean {
        if (driveStartMs <= 0L || nowMs < driveStartMs) return false
        val elapsed = nowMs - driveStartMs
        if (elapsed < FIRST_AFTER_MS) return false
        if (lastReminderMs <= 0L) return true
        return nowMs - lastReminderMs >= REPEAT_EVERY_MS
    }

    /** 안내 문구. 예: "2시간째 운전 중입니다. 가까운 휴게소에서 쉬어 가세요." */
    fun message(elapsedMs: Long): String {
        val hours = (elapsedMs / (60L * 60 * 1000)).coerceAtLeast(2)
        return "${hours}시간째 운전 중입니다. 가까운 휴게소에서 쉬어 가세요."
    }
}

/**
 * 경로선에서 "지금부터 10~30km 앞" 지점을 골라, 그 주변에서 휴게소·졸음쉼터를 찾는 데 쓴다.
 * 경로선이 없으면(=안전운전 모드) 진행 방향 10km 지점을 쓸 수 없으므로 null 을 돌려준다.
 */
object RestStopFinder {

    /**
     * 경로선([waypoints])에서 현재 위치에서 [minAheadM]~[maxAheadM] 사이의 중간 지점을 돌려준다.
     * 경로가 짧으면 경로 끝(목적지)을 쓴다 — 목적지 주변 휴게소라도 안내하는 편이 낫다.
     */
    fun anchorAhead(
        waypoints: List<Waypoint>,
        lat: Double,
        lng: Double,
        minAheadM: Double = 10_000.0,
        maxAheadM: Double = 30_000.0
    ): Waypoint? {
        if (waypoints.size < 2) return null
        // 현재 위치에서 가장 가까운 경로선 위 점을 찾아 거기서부터 누적한다.
        var nearestIdx = 0
        var nearestDist = Double.MAX_VALUE
        for (i in waypoints.indices) {
            val d = AheadGeometry.haversineM(lat, lng, waypoints[i].latitude, waypoints[i].longitude)
            if (d < nearestDist) {
                nearestDist = d
                nearestIdx = i
            }
        }
        var acc = 0.0
        var last = waypoints[nearestIdx]
        for (i in nearestIdx + 1 until waypoints.size) {
            val wp = waypoints[i]
            acc += AheadGeometry.haversineM(last.latitude, last.longitude, wp.latitude, wp.longitude)
            last = wp
            if (acc >= maxAheadM) break
            if (acc >= minAheadM) return wp
        }
        return waypoints.last()
    }

    /** 후보 중 기준점에 가장 가까운 것. 후보가 없으면 null. */
    fun <T> nearest(candidates: List<T>, lat: Double, lng: Double, coord: (T) -> Pair<Double, Double>): T? {
        var best: T? = null
        var bestDist = Double.MAX_VALUE
        for (c in candidates) {
            val (cLat, cLng) = coord(c)
            val d = AheadGeometry.haversineM(lat, lng, cLat, cLng)
            if (d < bestDist) {
                bestDist = d
                best = c
            }
        }
        return best
    }
}
