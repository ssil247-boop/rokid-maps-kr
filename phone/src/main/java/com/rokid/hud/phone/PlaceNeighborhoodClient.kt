package com.rokid.hud.phone

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * v0.98 (#5 A4 `v0.98-PLACE-NEIGHBORHOOD-LABEL-01`) — **동·읍·면 이름 폴백**.
 *
 * 역지오코딩(NAVER·Android Geocoder)이 실패하거나 공란일 때만 OSM `place=suburb/quarter/neighbourhood/town/village`
 * 노드 이름을 600m 안에서 가장 가까운 1곳 골라 `locationLabel` 폴백으로 쓴다(합성·추정 없음).
 * 셀(≈300m) 캐시 30분 · 실패 백오프 60초 · 무료 OSM(ODbL)만.
 */
object PlaceNeighborhoodClient {

    private const val GRID = 0.003
    private const val RADIUS_M = 600
    private const val FAIL_BACKOFF_MS = 60_000L
    private const val TTL_MS = 30L * 60L * 1000L

    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()
    @Volatile private var failUntilMs = 0L
    @Volatile private var inFlight = false
    @Volatile private var lastLat = 0.0
    @Volatile private var lastLng = 0.0
    @Volatile private var lastAtMs = 0L

    private fun cellKey(lat: Double, lng: Double): String =
        "${Math.round(lat / GRID)}:${Math.round(lng / GRID)}"

    fun clearForTests() {
        cache.clear(); failUntilMs = 0L; inFlight = false
        lastLat = 0.0; lastLng = 0.0; lastAtMs = 0L
    }

    /** 캐시된 동 이름(가장 가까운 셀) — 없으면 빈 문자열. */
    fun cached(lat: Double, lng: Double): String {
        val now = System.currentTimeMillis()
        cache[cellKey(lat, lng)]?.let { if (now - it.first <= TTL_MS) return it.second }
        var best = ""
        var bestD = Double.MAX_VALUE
        for ((_, e) in cache) {
            if (now - e.first > TTL_MS) continue
            if (e.second.isBlank()) continue
            // 셀 캐시는 좌표를 저장하지 않으므로 가장 최근 유효 항목을 쓴다(같은 300m 셀 안에서만 신뢰)
            if (e.first > bestD) continue
            bestD = e.first.toDouble(); best = e.second
        }
        return best
    }

    fun refresh(lat: Double, lng: Double) {
        if (lat == 0.0 && lng == 0.0) return
        val now = System.currentTimeMillis()
        if (now < failUntilMs) return
        val key = cellKey(lat, lng)
        cache[key]?.let { if (now - it.first <= TTL_MS) return }
        if (now - lastAtMs < 45_000L && com.rokid.hud.shared.guide.NearbyBuildingPolicy.distanceM(lat, lng, lastLat, lastLng) < 250.0) return
        if (inFlight) return
        inFlight = true
        lastLat = lat; lastLng = lng; lastAtMs = now
        try {
            val query = "[out:json][timeout:10][maxsize:1048576];" +
                "node(around:$RADIUS_M,$lat,$lng)[\"place\"~\"suburb|quarter|neighbourhood|town|village\"][\"name\"];" +
                "out tags 20;"
            val body = OverpassEndpoints.post(query)
            if (body == null) {
                failUntilMs = now + FAIL_BACKOFF_MS
                return
            }
            cache[key] = now to parseNearest(body, lat, lng)
        } catch (_: Exception) {
            failUntilMs = now + FAIL_BACKOFF_MS
        } finally {
            inFlight = false
        }
    }

    /** 응답에서 가장 가까운 `place` 이름 1개 — 없으면 빈 문자열. */
    internal fun parseNearest(body: String, lat: Double, lng: Double): String {
        val elements: JSONArray = try { JSONObject(body).optJSONArray("elements") } catch (_: Exception) { null } ?: return ""
        var best = ""
        var bestD = Double.MAX_VALUE
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val name = tags.optString("name", "").trim()
            if (name.isBlank()) continue
            val elat = e.optDouble("lat", 0.0)
            val elng = e.optDouble("lon", 0.0)
            if (elat == 0.0 && elng == 0.0) continue
            val d = com.rokid.hud.shared.guide.NearbyBuildingPolicy.distanceM(lat, lng, elat, elng)
            if (d < bestD) { bestD = d; best = name }
        }
        return best
    }
}
