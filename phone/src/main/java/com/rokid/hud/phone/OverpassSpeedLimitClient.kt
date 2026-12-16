package com.rokid.hud.phone

import android.util.Log
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.*

/**
 * OSM Overpass 로 도로 제한속도와 (내장 DB 가 없을 때의 비상용) 과속 단속 카메라를 조회한다.
 * 결과는 격자(grid) 셀 단위로 캐시하며, **30분 TTL** 이 지나면 자동으로 만료돼 다시 조회한다.
 *
 * v2.15 변경:
 *  - 제한속도 조회 시 반경 40m 안의 `[highway][maxspeed]` 도로를 **모두** 받아, 현재 위치에서의
 *    최단 거리 + 도로 등급(highway) 우선순위로 하나를 고른다. 기존처럼 `elements[0]` 만 채택해
 *    옆 이면도로(30km/h)·고가도로·보도 속도를 잘못 잡던 문제를 수정했다.
 *  - `parseMaxspeed` 가 `KR:urban`(50), `KR:rural`(60), `KR:expressway`(100), `mph`/`kn`, `50;60`
 *    같은 예외 값을 처리한다.
 *  - 단속카메라의 1차 소스는 내장 경찰청 공식 DB([KoreaSpeedCameraDb])이고, 이 클래스의 OSM
 *    카메라 조회는 내장 DB 가 비어 있을 때만 쓰인다.
 */
class OverpassSpeedLimitClient {

    companion object {
        private const val TAG = "OverpassSpeed"
        private const val OVERPASS_URL = "https://overpass-api.de/api/interpreter"
        /** 같은 위치라도 이 간격(ms)보다 자주 조회하지 않는다. */
        private const val QUERY_INTERVAL_MS = 15_000L
        /** 이 거리(m) 이상 이동하면 새로 조회한다. */
        private const val QUERY_DISTANCE_M = 200.0
        /** 제한속도·도로 정보 캐시 TTL — 30분 뒤 만료되고 다시 받아온다. */
        const val CACHE_TTL_MS = 30L * 60 * 1000
        /** 캐시 격자 한 변(위도 기준 도) — 약 165m */
        private const val GRID_DEG = 0.0015
        /** 현재 셀이 없거나 만료됐을 때 주변 이 거리 안의 유효 셀을 재사용한다. */
        private const val CACHE_SEARCH_RADIUS_M = 200.0
        /** 도로 제한속도 조회 반경(m) */
        private const val WAY_QUERY_RADIUS_M = 40
        /** 과속 카메라 조회 반경(m) */
        const val CAMERA_QUERY_RADIUS_M = 2000.0
        /** 카메라 캐시를 다시 받아오기 전에 이동해도 되는 거리(m) — 2km 결과를 최대한 재사용 */
        private const val CAMERA_REFRESH_DISTANCE_M = 800.0
        private const val CAMERA_QUERY_INTERVAL_MS = 60_000L
    }

    private data class SpeedCell(val lat: Double, val lng: Double, val limitKmh: Int, val atMs: Long)
    private data class CameraCell(val lat: Double, val lng: Double, val cameras: List<SpeedCamera>, val atMs: Long)

    private val speedCells = ConcurrentHashMap<Long, SpeedCell>()
    private val cameraCells = ConcurrentHashMap<Long, CameraCell>()

    @Volatile private var lastQueryTime: Long = 0
    @Volatile private var lastQueryLat: Double = 0.0
    @Volatile private var lastQueryLng: Double = 0.0
    @Volatile private var querying: Boolean = false

    @Volatile private var lastCameraQueryTime: Long = 0
    @Volatile private var camerasQuerying: Boolean = false

    private val executor = Executors.newSingleThreadExecutor()

    /**
     * 현재 위치 주변의 제한속도(km/h)를 돌려준다. 캐시가 없거나 30분 TTL 이 지났으면 백그라운드로 새로 조회한다.
     * 모르면 -1.
     */
    fun getCachedSpeedLimit(lat: Double, lng: Double): Int {
        if (lat == 0.0 && lng == 0.0) return -1
        val now = System.currentTimeMillis()
        purgeExpired(now)
        val cell = bestSpeedCell(lat, lng, now)
        val movedFar = lastQueryLat == 0.0 && lastQueryLng == 0.0 ||
            haversineM(lat, lng, lastQueryLat, lastQueryLng) > QUERY_DISTANCE_M
        if (!querying && now - lastQueryTime > QUERY_INTERVAL_MS && (cell == null || movedFar || cell.limitKmh <= 0)) {
            querying = true
            lastQueryTime = now
            lastQueryLat = lat
            lastQueryLng = lng
            executor.execute { querySpeedLimit(lat, lng) }
        }
        return cell?.limitKmh ?: -1
    }

    private fun querySpeedLimit(lat: Double, lng: Double) {
        try {
            val query = "[out:json][timeout:8];way(around:$WAY_QUERY_RADIUS_M,$lat,$lng)" +
                "[highway][maxspeed];out tags geom;"
            val body = postOverpass(query)
            if (body != null) {
                val limit = parseOverpassSpeedLimit(body, lat, lng)
                speedCells[cellKey(lat, lng)] = SpeedCell(lat, lng, limit, System.currentTimeMillis())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Overpass speed limit query failed: ${e.message}")
        } finally {
            querying = false
        }
    }

    /**
     * 내장 경찰청 DB 가 비어 있을 때만 쓰는 비상용 OSM 단속카메라 목록(캐시).
     * (평소에는 [KoreaSpeedCameraDb] 가 공식 DB 를 즉시 돌려준다.)
     */
    fun getNearbySpeedCameras(lat: Double, lng: Double): List<SpeedCamera> {
        if (lat == 0.0 && lng == 0.0) return emptyList()
        val now = System.currentTimeMillis()
        purgeExpired(now)
        val validCells = cameraCells.values.filter { now - it.atMs <= CACHE_TTL_MS }
        val nearestCellDist = validCells.minOfOrNull { haversineM(lat, lng, it.lat, it.lng) }
        val needFresh = nearestCellDist == null || nearestCellDist > CAMERA_REFRESH_DISTANCE_M
        if (!camerasQuerying && needFresh && now - lastCameraQueryTime > CAMERA_QUERY_INTERVAL_MS) {
            camerasQuerying = true
            lastCameraQueryTime = now
            executor.execute { querySpeedCameras(lat, lng) }
        }
        val seen = HashSet<String>()
        val out = ArrayList<SpeedCamera>()
        for (cell in validCells) {
            for (cam in cell.cameras) {
                if (haversineM(lat, lng, cam.lat, cam.lng) > CAMERA_QUERY_RADIUS_M) continue
                if (seen.add(cam.key)) out.add(cam)
            }
        }
        return out
    }

    private fun querySpeedCameras(lat: Double, lng: Double) {
        try {
            val query = "[out:json][timeout:10];node[\"highway\"=\"speed_camera\"](around:${CAMERA_QUERY_RADIUS_M.toInt()},$lat,$lng);out body;"
            val body = postOverpass(query)
            if (body != null) {
                val json = JSONObject(body)
                val elements = json.getJSONArray("elements")
                val cameras = ArrayList<SpeedCamera>()
                for (i in 0 until elements.length()) {
                    val el = elements.getJSONObject(i)
                    if (el.optString("type", "") != "node") continue
                    val cLat = el.optDouble("lat", Double.NaN)
                    val cLng = el.optDouble("lon", Double.NaN)
                    if (cLat.isNaN() || cLng.isNaN() || cLat == 0.0 || cLng == 0.0) continue
                    val tags = el.optJSONObject("tags")
                    val maxspeed = parseMaxspeed(tags?.optString("maxspeed", "") ?: "")
                    cameras.add(SpeedCamera(cLat, cLng, maxspeed))
                }
                cameraCells[cellKey(lat, lng)] = CameraCell(lat, lng, cameras, System.currentTimeMillis())
                Log.i(TAG, "OSM 과속 카메라 ${cameras.size}곳 캐시 (비상용)")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Overpass speed camera query failed: ${e.message}")
        } finally {
            camerasQuerying = false
        }
    }

    private fun postOverpass(query: String): String? {
        val url = URL(OVERPASS_URL)
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.setRequestProperty("User-Agent", "BalniHudMaps/2.15")
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.doOutput = true
            OutputStreamWriter(conn.outputStream).use { it.write("data=" + URLEncoder.encode(query, "UTF-8")) }
            return if (conn.responseCode == 200) conn.inputStream.bufferedReader().readText() else null
        } finally {
            conn.disconnect()
        }
    }

    private fun bestSpeedCell(lat: Double, lng: Double, now: Long): SpeedCell? {
        speedCells[cellKey(lat, lng)]?.let { if (now - it.atMs <= CACHE_TTL_MS) return it }
        return speedCells.values
            .filter { now - it.atMs <= CACHE_TTL_MS && haversineM(lat, lng, it.lat, it.lng) <= CACHE_SEARCH_RADIUS_M }
            .minByOrNull { haversineM(lat, lng, it.lat, it.lng) }
    }

    /** 30분 TTL 이 지난 격자 셀을 캐시에서 지운다 (다음 조회 때 새로 받아오게). */
    private fun purgeExpired(now: Long) {
        speedCells.entries.removeIf { now - it.value.atMs > CACHE_TTL_MS }
        cameraCells.entries.removeIf { now - it.value.atMs > CACHE_TTL_MS }
    }

    private fun cellKey(lat: Double, lng: Double): Long {
        val gLat = floor(lat / GRID_DEG).toLong()
        val gLng = floor(lng / GRID_DEG).toLong()
        return (gLat shl 32) xor (gLng and 0xffffffffL)
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return r * 2 * asin(sqrt(a))
    }

    /** Overpass 응답(way + geometry)에서 가장 알맞은 도로 제한속도를 고른다. */
    internal fun parseOverpassSpeedLimit(body: String, lat: Double, lng: Double): Int {
        val json = JSONObject(body)
        val elements = json.optJSONArray("elements") ?: return -1
        val candidates = ArrayList<WaySpeedCandidate>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val highway = tags.optString("highway", "").trim()
            if (!isDrivableHighway(highway)) continue
            val access = tags.optString("access", "").lowercase()
            val motor = tags.optString("motor_vehicle", "").lowercase()
            if (access == "no" || access == "private" || motor == "no") continue
            val rawSpeed = tags.optString("maxspeed", "").ifBlank {
                tags.optString("maxspeed:forward", "").ifBlank { tags.optString("maxspeed:backward", "") }
            }
            val speedKmh = parseMaxspeed(rawSpeed)
            if (speedKmh <= 0) continue
            val geometry = el.optJSONArray("geometry") ?: continue
            var minDist = Double.MAX_VALUE
            for (g in 0 until geometry.length()) {
                val pt = geometry.optJSONObject(g) ?: continue
                val pLat = pt.optDouble("lat", Double.NaN)
                val pLng = pt.optDouble("lon", Double.NaN)
                if (pLat.isNaN() || pLng.isNaN()) continue
                val d = haversineM(lat, lng, pLat, pLng)
                if (d < minDist) minDist = d
            }
            if (minDist > WAY_QUERY_RADIUS_M) continue
            candidates.add(WaySpeedCandidate(minDist, highway, speedKmh))
        }
        return chooseBestWay(candidates)?.speedKmh ?: -1
    }
}

/** Overpass 도로 후보 한 개. */
internal data class WaySpeedCandidate(val distanceM: Double, val highway: String, val speedKmh: Int)

/** 운전에 쓰는 도로 등급인지(보도·자전거도로·계단 등 제외). */
internal fun isDrivableHighway(highway: String): Boolean = when (highway.lowercase()) {
    "footway", "pedestrian", "path", "steps", "cycleway", "bridleway", "corridor",
    "platform", "construction", "proposed", "abandoned", "razed", "raceway", "bus_guideway" -> false
    "" -> false
    else -> true
}

/**
 * 도로 등급 우선순위(작을수록 우선). 같은 거리면 간선도로 > 이면도로 순으로 고르고,
 * 실제 거리(m)에 이 가중치를 더해 점수가 가장 낮은 후보를 채택한다.
 */
internal fun highwayPenalty(highway: String): Double = when (highway.lowercase()) {
    "motorway", "motorway_link" -> 0.0
    "trunk", "trunk_link" -> 0.5
    "primary", "primary_link" -> 1.0
    "secondary", "secondary_link" -> 2.0
    "tertiary", "tertiary_link" -> 4.0
    "unclassified", "residential" -> 8.0
    "living_street" -> 10.0
    "service" -> 12.0
    else -> 15.0
}

/** 후보 중 `거리 + 도로 등급 가중치` 가 가장 낮은 도로를 고른다. */
internal fun chooseBestWay(candidates: List<WaySpeedCandidate>): WaySpeedCandidate? {
    return candidates
        .filter { it.distanceM <= 40.0 && it.speedKmh > 0 && highwayPenalty(it.highway) < 100.0 }
        .minByOrNull { it.distanceM + highwayPenalty(it.highway) }
}

/**
 * OSM `maxspeed` 문자열 → km/h. 모르면 -1.
 *  - "50", "50 km/h", "60 kph" → 그대로
 *  - "30 mph" → 48, "10 kn" → 19
 *  - "KR:urban" → 50, "KR:rural" → 60, "KR:expressway"/"KR:motorway" → 100
 *  - "50;60"(복수 표기) → 더 낮은 제한 50
 *  - "none", "signals", "variable", "walk" → -1
 */
internal fun parseMaxspeed(value: String): Int {
    val trimmed = value.trim().lowercase()
    if (trimmed.isEmpty()) return -1
    when (trimmed) {
        "none", "signals", "variable", "implicit", "walk" -> return -1
        "kr:urban", "kr:urban_zone", "kr:zone30" -> return 50
        "kr:rural" -> return 60
        "kr:expressway", "kr:motorway", "kr:highway" -> return 100
        "kr:living_street" -> return 20
    }
    val mph = Regex("(\\d+(?:\\.\\d+)?)\\s*mph").find(trimmed)
    if (mph != null) {
        val kmh = (mph.groupValues[1].toDouble() * 1.60934).roundToInt()
        return if (kmh in 5..160) kmh else -1
    }
    val knots = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:kn|knots?)").find(trimmed)
    if (knots != null) {
        val kmh = (knots.groupValues[1].toDouble() * 1.852).roundToInt()
        return if (kmh in 5..160) kmh else -1
    }
    val nums = Regex("\\d+(?:\\.\\d+)?").findAll(trimmed)
        .mapNotNull { it.value.toDoubleOrNull() }
        .filter { it > 0.0 }
        .toList()
    if (nums.isEmpty()) return -1
    val kmh = nums.min().roundToInt()
    return if (kmh in 5..160) kmh else -1
}
