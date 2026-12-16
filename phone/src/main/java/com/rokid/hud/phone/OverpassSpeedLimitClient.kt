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

/** 과속 단속 카메라 한 곳 (Overpass `highway=speed_camera` 노드). maxspeedKmh 는 태그에 있을 때만 > 0. */
data class SpeedCamera(
    val lat: Double,
    val lng: Double,
    val maxspeedKmh: Int
) {
    val key: String get() = String.format("%.5f,%.5f", lat, lng)
}

/**
 * OSM Overpass 로 도로 제한속도와 과속 단속 카메라를 조회한다.
 * 결과는 격자(grid) 셀 단위로 캐시하며, **30분 TTL** 이 지나면 자동으로 만료돼 다시 조회한다
 * (정차 중이거나 같은 구간을 오래 달려도 도로 정보가 현행화되도록).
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
        if (!querying && now - lastQueryTime > QUERY_INTERVAL_MS && (cell == null || movedFar)) {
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
            val query = "[out:json];way(around:30,$lat,$lng)[maxspeed];out tags;"
            val body = postOverpass(query)
            if (body != null) {
                val json = JSONObject(body)
                val elements = json.getJSONArray("elements")
                val limit = if (elements.length() > 0) {
                    val tags = elements.getJSONObject(0).optJSONObject("tags")
                    parseMaxspeed(tags?.optString("maxspeed", "") ?: "")
                } else {
                    -1
                }
                speedCells[cellKey(lat, lng)] = SpeedCell(lat, lng, limit, System.currentTimeMillis())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Overpass speed limit query failed: ${e.message}")
        } finally {
            querying = false
        }
    }

    /**
     * 현재 위치 반경 2km 안의 과속 단속 카메라 목록(캐시). 캐시가 없거나 오래됐거나 충분히 이동하면 백그라운드로 갱신한다.
     * 결과는 30분 TTL 이 지나면 만료된다.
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
            val query = "[out:json];node[\"highway\"=\"speed_camera\"](around:${CAMERA_QUERY_RADIUS_M.toInt()},$lat,$lng);out body;"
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
                Log.i(TAG, "과속 카메라 ${cameras.size}곳 캐시 (반경 ${CAMERA_QUERY_RADIUS_M.toInt()}m)")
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
            conn.setRequestProperty("User-Agent", "RokidHudMaps/1.0")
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

    private fun parseMaxspeed(value: String): Int {
        if (value.isBlank()) return -1
        // Handles: "50", "30 mph", "60 km/h", "none"
        val trimmed = value.trim()
        if (trimmed.equals("none", true) || trimmed.equals("walk", true)) return -1

        val numMatch = Regex("(\\d+)").find(trimmed) ?: return -1
        val num = numMatch.groupValues[1].toIntOrNull() ?: return -1

        return if (trimmed.contains("mph", true)) {
            (num * 1.60934).toInt() // Convert mph to km/h
        } else {
            num // Already km/h or just a number (assumed km/h)
        }
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return r * 2 * asin(sqrt(a))
    }
}
