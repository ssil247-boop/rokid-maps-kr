package com.rokid.hud.phone

/**
 * 도착 전 주차장 안내 (v2.22).
 *
 * 차량 안내 중 목적지 500m 안으로 들어오면 목적지 주변(400m) 주차장을 한 번 조회해
 * 가장 가까운 곳을 음성·알림으로 알린다. 목적지가 주차장 자체이거나, 이미 알렸거나,
 * 안내가 도보·대중교통이면 조회하지 않는다.
 */
object ArrivalParkingPlanner {

    /** 이 거리(m) 안으로 목적지가 들어오면 주차장을 찾는다. */
    const val TRIGGER_DIST_M = 500.0
    /** 목적지에서 이 거리(m) 안의 주차장만 후보로 본다(너무 먼 곳은 안내하지 않는다). */
    const val MAX_PARKING_DIST_M = 400.0

    /** 지금 주차장 조회를 시작해야 하는지. */
    fun shouldSearch(
        distToDestM: Double,
        driving: Boolean,
        alreadySearched: Boolean,
        destinationName: String = ""
    ): Boolean {
        if (!driving || alreadySearched) return false
        if (distToDestM < 0 || distToDestM > TRIGGER_DIST_M) return false
        // 목적지가 이미 주차장이면 굳이 다른 주차장을 찾지 않는다.
        val name = destinationName.lowercase()
        if (name.contains("주차장") || name.contains("parking")) return false
        return true
    }

    /**
     * 후보 주차장 중 목적지에서 [MAX_PARKING_DIST_M] 안에 있는 가장 가까운 곳.
     * 후보가 없으면 null.
     */
    fun pickNearest(candidates: List<SearchResult>, destLat: Double, destLng: Double): SearchResult? {
        var best: SearchResult? = null
        var bestDist = Double.MAX_VALUE
        for (c in candidates) {
            val d = AheadGeometry.haversineM(destLat, destLng, c.lat, c.lng)
            if (d > MAX_PARKING_DIST_M) continue
            if (d < bestDist) {
                bestDist = d
                best = c
            }
        }
        return best
    }

    /** 음성 안내 문장. 예: "도착지 근처 주차장 — 인천시청 공영주차장, 120미터." */
    fun speechText(parking: SearchResult, destLat: Double, destLng: Double): String {
        val name = parking.displayName.substringBefore(",").trim().ifBlank { "근처 주차장" }
        val d = AheadGeometry.haversineM(destLat, destLng, parking.lat, parking.lng)
        val distText = if (d >= 1000) "${(d / 1000).toInt()}킬로미터" else "${(d / 10).toInt() * 10}미터"
        return "도착지 근처 주차장, $name, $distText."
    }

    /** 안경 알림 문구. 예: "🅿 인천시청 공영주차장 120m" */
    fun notifyText(parking: SearchResult, destLat: Double, destLng: Double): String {
        val name = parking.displayName.substringBefore(",").trim().ifBlank { "근처 주차장" }
        val d = AheadGeometry.haversineM(destLat, destLng, parking.lat, parking.lng).toInt()
        return "🅿 $name ${if (d >= 1000) "${d / 1000}km" else "${d}m"}"
    }
}
