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
 * v2.24 변경:
 *  - **진행 방위 가중치** — [getCachedSpeedLimit] 에 현재 진행 방위(`headingDeg`)를 넘기면, 도로 선분
 *    방위가 진행 방향과 나란한(각도 차이 ≤ 35°) 도로에 가중치를 준다. 교차로를 건너는 옆 도로나
 *    골목(30km/h)이 거리만 가까워 채택되던 문제를 줄인다.
 *  - 캐시는 고른 값이 아니라 **후보 목록**을 셀에 담는다 — 같은 위치라도 진행 방향이 바뀌면(교차로
 *    회전) 캐시를 다시 받지 않고 그 자리에서 다시 고른다.
 */
class OverpassSpeedLimitClient {

    companion object {
        private const val TAG = "OverpassSpeed"
        /** v0.98 (A1): 공용 엔드포인트(1순위 private.coffee → 폴백 overpass-api.de) */
        private val ENDPOINTS = OverpassEndpoints.ENDPOINTS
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

    private data class SpeedCell(
        val lat: Double,
        val lng: Double,
        val candidates: List<WaySpeedCandidate>,
        val atMs: Long
    ) {
        /** 방위를 모를 때(캐시 존재 여부 판단용)의 최선값. */
        val limitKmh: Int get() = chooseBestWay(candidates)?.speedKmh ?: -1
    }
    private data class CameraCell(val lat: Double, val lng: Double, val cameras: List<SpeedCamera>, val atMs: Long)

    private val speedCells = ConcurrentHashMap<Long, SpeedCell>()
    private val cameraCells = ConcurrentHashMap<Long, CameraCell>()
    /** v0.84: 다음 조회를 시작할 미러 인덱스(성공한 미러로 로테이션) */
    @Volatile private var endpointCursor: Int = 0

    @Volatile private var lastQueryTime: Long = 0
    @Volatile private var lastQueryLat: Double = 0.0
    @Volatile private var lastQueryLng: Double = 0.0
    @Volatile private var querying: Boolean = false

    @Volatile private var lastCameraQueryTime: Long = 0
    @Volatile private var camerasQuerying: Boolean = false

    private val executor = Executors.newSingleThreadExecutor()

    /** v0.70 (opt P1-5): 서비스 onDestroy 에서 실행기 스레드를 종료한다(서비스 재생성 시 스레드 누적 방지). */
    fun close() {
        try { executor.shutdownNow() } catch (_: Exception) {}
    }

    /**
     * 현재 위치 주변의 제한속도(km/h)를 돌려준다. 캐시가 없거나 30분 TTL 이 지났으면 백그라운드로 새로 조회한다.
     * 모르면 -1.
     *
     * @param headingDeg 지금 진행 방위(도, 0=북). 넘기면 그 방향과 나란한 도로를 우선 고른다(`null` 이면 거리·등급만).
     */
    fun getCachedSpeedLimit(lat: Double, lng: Double, headingDeg: Double? = null): Int {
        if (lat == 0.0 && lng == 0.0) return -1
        val now = System.currentTimeMillis()
        purgeExpired(now)
        val cell = bestSpeedCell(lat, lng, now)
        val movedFar = lastQueryLat == 0.0 && lastQueryLng == 0.0 ||
            haversineM(lat, lng, lastQueryLat, lastQueryLng) > QUERY_DISTANCE_M
        // v5.7: 캐시 후보의 거리는 조회했던 옛 위치 기준이 아니라 **지금 위치에서 선분까지의 거리**로 다시 계산한다.
        val chosen = chooseBestWay(cell?.candidates ?: emptyList(), headingDeg, lat, lng)
        if (!querying && now - lastQueryTime > QUERY_INTERVAL_MS && (cell == null || movedFar || chosen == null)) {
            querying = true
            lastQueryTime = now
            lastQueryLat = lat
            lastQueryLng = lng
            executor.execute { querySpeedLimit(lat, lng) }
        }
        return chosen?.speedKmh ?: -1
    }

    /**
     * v0.83 (LANES-PER-DIR-PASS-01): 지금 위치·진행 방향의 도로 **편도 차로수** — OSM `lanes`·`turn:lanes` 에서 읽는다.
     * 양방향 도로는 총 차로수의 절반(올림), 일방통행이면 총 차로수. 모르면 -1.
     */
    fun getCachedLanesPerDirection(lat: Double, lng: Double, headingDeg: Double? = null): Int {
        if (lat == 0.0 && lng == 0.0) return -1
        val now = System.currentTimeMillis()
        val cell = bestSpeedCell(lat, lng, now) ?: return -1
        val chosen = chooseBestWay(cell.candidates, headingDeg, lat, lng) ?: return -1
        return lanesPerDirectionOf(chosen.lanesTotal, chosen.oneway)
    }

    internal fun lanesPerDirectionOf(lanesTotal: Int, oneway: Boolean): Int {
        if (lanesTotal <= 0) return -1
        if (oneway) return lanesTotal
        return (lanesTotal + 1) / 2
    }

    private fun querySpeedLimit(lat: Double, lng: Double) {
        try {
            // v0.84 (OVERPASS-GATE-REWORK-01): 구조물 클라이언트가 방금 같은 격자를 **성공적으로** 조회했으면 중복 호출을 건넌다.
            //   스킵할 때는 lastQueryTime 을 되돌려(재시도 간격을 소모하지 않게) 다음 틱에 다시 시도한다.
            if (OverpassSharedGate.recentlyQueriedByOther("speed", lat, lng)) {
                lastQueryTime = 0L
                return
            }
            val query = "[out:json][timeout:8];way(around:$WAY_QUERY_RADIUS_M,$lat,$lng)" +
                // v0.83 (LANES-PER-DIR-PASS-01): lanes·turn:lanes 도 함께 받아 편도 차로수를 전달한다
                "[highway][~\"^(maxspeed|maxspeed:conditional|maxspeed:forward|maxspeed:backward|zone:maxspeed|source:maxspeed|lanes|lanes:forward|turn:lanes)$\"~\".\"];out tags geom;"
            val body = postOverpass(query)
            if (body != null) {
                // v0.83 (OVERPASS-CONDITIONAL-TIME-01): 현재 시각(hourOfDay)을 넘겨 maxspeed:conditional 반영
                // v0.84 (OVERPASS-MULTI-CONDITIONAL-01): 요일(ISO 1=월..7=일)도 함께 넘긴다
                val cal = java.util.Calendar.getInstance()
                val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
                val dow = ((cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7) + 1
                val candidates = parseOverpassCandidates(body, lat, lng, hour, dow)
                speedCells[cellKey(lat, lng)] = SpeedCell(lat, lng, candidates, System.currentTimeMillis())
                // v0.84: 성공한 뒤에만 mark — 실패한 호출이 상대를 90초 막지 않는다
                OverpassSharedGate.mark("speed", lat, lng)
            } else {
                OverpassSharedGate.revoke("speed", lat, lng)
            }
        } catch (e: Exception) {
            OverpassSharedGate.revoke("speed", lat, lng)
            Log.w(TAG, "Overpass speed limit query failed: ${e.message}")
        } finally {
            querying = false
        }
    }

    /**
     * v0.84 (DEMO-SPEED-RESOLVER-2PASS-01): 모의주행 시작 전 사전 조회(prefetch pass) — 지금 스레드에서
     * 짧은 타임아웃으로 Overpass 를 조회해 캐시에 넣는다. 이미 유효한 캐시가 있으면 즉시 true.
     * 실패해도 예외 없이 false(데모 시작을 막지 않는다).
     */
    fun prefetchSync(lat: Double, lng: Double, timeoutMs: Int = 1800): Boolean {
        if (lat == 0.0 && lng == 0.0) return false
        val now = System.currentTimeMillis()
        if (bestSpeedCell(lat, lng, now) != null) return true
        return try {
            val query = "[out:json][timeout:5];way(around:$WAY_QUERY_RADIUS_M,$lat,$lng)" +
                "[highway][~\"^(maxspeed|maxspeed:conditional|maxspeed:forward|maxspeed:backward|zone:maxspeed|source:maxspeed|lanes|lanes:forward|turn:lanes)$\"~\".\"];out tags geom;"
            val body = postOverpass(query, timeoutMs)
            if (body != null) {
                val cal = java.util.Calendar.getInstance()
                val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
                val dow = ((cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7) + 1
                val candidates = parseOverpassCandidates(body, lat, lng, hour, dow)
                speedCells[cellKey(lat, lng)] = SpeedCell(lat, lng, candidates, System.currentTimeMillis())
                OverpassSharedGate.mark("speed", lat, lng)
                true
            } else {
                OverpassSharedGate.revoke("speed", lat, lng)
                false
            }
        } catch (e: Exception) {
            OverpassSharedGate.revoke("speed", lat, lng)
            false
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

    /** v0.84 (SPEED-OVERPASS-MIRROR-01): 여러 Overpass 미러를 로테이션하며 조회한다 — 한 미러가 차단돼도 다음 미러로 이어 간다. */
    private fun postOverpass(query: String, timeoutMs: Int = 10000): String? {
        val n = ENDPOINTS.size
        val start = ((endpointCursor % n) + n) % n
        for (k in 0 until n) {
            val idx = (start + k) % n
            val ep = ENDPOINTS[idx]
            if (OverpassEndpoints.isBackedOff(ep)) continue
            val body = postOverpassTo(ep, query, maxOf(timeoutMs, OverpassEndpoints.READ_TIMEOUT_MS))
            if (body != null) {
                endpointCursor = idx
                return body
            }
        }
        return null
    }

    private fun postOverpassTo(endpoint: String, query: String, timeoutMs: Int): String? {
        val url = URL(endpoint)
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.setRequestProperty("User-Agent", OverpassEndpoints.USER_AGENT)
            conn.connectTimeout = OverpassEndpoints.CONNECT_TIMEOUT_MS
            conn.readTimeout = timeoutMs
            conn.doOutput = true
            OutputStreamWriter(conn.outputStream).use { it.write("data=" + URLEncoder.encode(query, "UTF-8")) }
            val code = conn.responseCode
            if (code != 200) {
                OverpassEndpoints.recordFailure(endpoint, code, conn.getHeaderField("Retry-After"))
                return null
            }
            val text = conn.inputStream.bufferedReader().readText()
            if (!OverpassEndpoints.isUsableBody(text)) return null
            OverpassEndpoints.recordSuccess(endpoint)
            return text
        } catch (e: Exception) {
            Log.d(TAG, "Overpass 실패($endpoint): ${e.message}")
            null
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

    /** Overpass 응답(way + geometry)에서 가장 알맞은 도로 제한속도를 고른다(방위 정보 없이). */
    internal fun parseOverpassSpeedLimit(body: String, lat: Double, lng: Double): Int =
        chooseBestWay(parseOverpassCandidates(body, lat, lng))?.speedKmh ?: -1

    /**
     * Overpass 응답에서 **운전 가능한 도로 후보 목록**을 뽑는다.
     * 후보마다 현재 위치에서의 최단 거리·도로 등급·제한속도와 함께 **가장 가까운 선분의 방위**를 담는다
     * (진행 방위 가중치는 고를 때 [chooseBestWay] 가 계산한다).
     * v6.2 P1-A3: conditional/zone/source/forward·backward 제한속도와 일방통행 방향, 사유지 제외를 반영한다.
     */
    internal fun parseOverpassCandidates(body: String, lat: Double, lng: Double, hourOfDay: Int? = null, dayOfWeek: Int? = null): List<WaySpeedCandidate> {
        val json = JSONObject(body)
        val elements = json.optJSONArray("elements") ?: return emptyList()
        val candidates = ArrayList<WaySpeedCandidate>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val highway = tags.optString("highway", "").trim()
            if (!isDrivableHighway(highway)) continue
            val access = tags.optString("access", "").lowercase()
            val motor = tags.optString("motor_vehicle", "").lowercase()
            val vehicle = tags.optString("vehicle", "").lowercase()
            if (access == "no" || access == "private" || motor == "no" || motor == "private" ||
                vehicle == "no" || vehicle == "private"
            ) continue
            // v6.2 P1-A3: maxspeed → conditional(시간대) → zone:maxspeed → source:maxspeed 순으로 찾는다.
            val baseSpeed = parseMaxspeed(tags.optString("maxspeed", ""))
            val condSpeed = parseMaxspeedAt(tags.optString("maxspeed:conditional", ""), hourOfDay, dayOfWeek)
            val zoneSpeed = parseMaxspeed(tags.optString("zone:maxspeed", ""))
            val sourceSpeed = parseMaxspeed(tags.optString("source:maxspeed", ""))
            val fwdSpeed = parseMaxspeed(tags.optString("maxspeed:forward", ""))
            val bwdSpeed = parseMaxspeed(tags.optString("maxspeed:backward", ""))
            val fallback = listOf(condSpeed, baseSpeed, zoneSpeed, sourceSpeed, fwdSpeed, bwdSpeed).firstOrNull { it > 0 } ?: -1
            val speedForward = listOf(fwdSpeed, condSpeed, baseSpeed, zoneSpeed, sourceSpeed).firstOrNull { it > 0 } ?: -1
            val speedBackward = listOf(bwdSpeed, condSpeed, baseSpeed, zoneSpeed, sourceSpeed).firstOrNull { it > 0 } ?: -1
            val speedKmh = if (speedForward > 0) speedForward else fallback
            if (speedKmh <= 0) continue
            val geometry = el.optJSONArray("geometry") ?: continue
            val pts = ArrayList<Pair<Double, Double>>(geometry.length())
            for (g in 0 until geometry.length()) {
                val pt = geometry.optJSONObject(g) ?: continue
                val pLat = pt.optDouble("lat", Double.NaN)
                val pLng = pt.optDouble("lon", Double.NaN)
                if (pLat.isNaN() || pLng.isNaN()) continue
                pts.add(Pair(pLat, pLng))
            }
            if (pts.isEmpty()) continue
            // v5.7: 꼭짓점(node) 거리가 아니라 **각 선분까지의 수선거리 최소값**과 그 선분 방위를 쓴다.
            //   노드 간격이 100m 안팎인 도로를 노드 중간에서 달리도 후보가 탈락하지 않는다.
            val (minDist, segBearing) = nearestOnGeometry(lat, lng, pts)
            if (minDist > WAY_QUERY_RADIUS_M) continue
            val onewayRaw = tags.optString("oneway", "").lowercase().trim()
            val oneway = onewayRaw in setOf("yes", "1", "true", "-1")
            val parkingAisle = tags.optString("service", "").lowercase() == "parking_aisle"
            // v0.83 (LANES-PER-DIR-PASS-01): 차로수 — lanes 숫자 → turn:lanes 칸 수 → lanes:forward 순으로
            // v0.84 (OVERPASS-LANES-FORWARD-01): lanes:forward·turn:lanes 칸 수는 **편도 차로수**다 — 양방향이면
            //   lanesPerDirectionOf 가 또 절반으로 나누지 않도록 총 차로수(×2)로 환산해 담는다.
            val lanesRaw = tags.optString("lanes", "").trim().toIntOrNull()
            val turnLanesCount = tags.optString("turn:lanes", "").trim().takeIf { it.isNotEmpty() }?.split('|')?.size
            val lanesForward = tags.optString("lanes:forward", "").trim().toIntOrNull()
            val perDirHint = (if (lanesForward != null && lanesForward > 0) lanesForward else turnLanesCount)?.takeIf { it > 0 }
            val lanesTotal = lanesRaw ?: (perDirHint?.let { if (oneway) it else it * 2 } ?: -1)
            candidates.add(
                WaySpeedCandidate(
                    minDist, highway, speedKmh, segBearing, pts,
                    speedForwardKmh = if (speedForward > 0) speedForward else speedKmh,
                    speedBackwardKmh = if (speedBackward > 0) speedBackward else speedKmh,
                    oneway = oneway,
                    parkingAisle = parkingAisle,
                    lanesTotal = lanesTotal
                )
            )
        }
        return candidates
    }
}

/**
 * 도로 후보가 지나는 선분의 방위(도) — 가장 가까운 점 [idx] 가 속한 선분으로 계산한다.
 * 점이 하나뿐이라 방위를 알 수 없으면 `NaN`.
 */
internal fun segmentBearingDeg(points: List<Pair<Double, Double>>, idx: Int): Double {
    if (points.size < 2 || idx < 0 || idx >= points.size) return Double.NaN
    val a = if (idx + 1 < points.size) points[idx] else points[idx - 1]
    val b = if (idx + 1 < points.size) points[idx + 1] else points[idx]
    return bearingDeg(a.first, a.second, b.first, b.second)
}

/**
 * 점 (lat,lng) 에서 선분 a-b 까지의 최단 거리(m) — 주변 수백 m 안의 등장방형 근사.
 * (v5.7: OSM 도로 꼭짓점 거리만 보던 문제를 선분 수선거리로 해결한다.)
 */
internal fun pointToSegmentDistM(
    lat: Double, lng: Double,
    aLat: Double, aLng: Double,
    bLat: Double, bLng: Double
): Double {
    val mPerDegLat = 110_540.0
    val mPerDegLng = 111_320.0 * cos(Math.toRadians(lat))
    val bx = (bLng - aLng) * mPerDegLng
    val by = (bLat - aLat) * mPerDegLat
    val px = (lng - aLng) * mPerDegLng
    val py = (lat - aLat) * mPerDegLat
    val len2 = bx * bx + by * by
    val t = if (len2 <= 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
    val cLat = aLat + t * (bLat - aLat)
    val cLng = aLng + t * (bLng - aLng)
    return haversineM(lat, lng, cLat, cLng)
}

/**
 * 도로 geometry(점 목록)에서 현재 위치까지 가장 가까운 선분까지의 거리(m)와 그 선분의 방위(도).
 * 점이 하나뿐이면 점 거리와 NaN 방위를 돌려준다.
 */
internal fun nearestOnGeometry(lat: Double, lng: Double, geometry: List<Pair<Double, Double>>): Pair<Double, Double> {
    if (geometry.isEmpty()) return Double.MAX_VALUE to Double.NaN
    if (geometry.size == 1) {
        val p = geometry[0]
        return haversineM(lat, lng, p.first, p.second) to Double.NaN
    }
    var best = Double.MAX_VALUE
    var bearing = Double.NaN
    for (i in 0 until geometry.size - 1) {
        val a = geometry[i]
        val b = geometry[i + 1]
        val d = pointToSegmentDistM(lat, lng, a.first, a.second, b.first, b.second)
        if (d < best) {
            best = d
            bearing = bearingDeg(a.first, a.second, b.first, b.second)
        }
    }
    return best to bearing
}

/**
 * Overpass 도로 후보 한 개. [wayBearingDeg] 는 이 도로 선분의 방위(모르면 NaN).
 * v5.7: [geometry] 를 함께 담아 현재 위치가 바뀌어도 **선분 거리를 다시 계산**할 수 있다.
 */
internal data class WaySpeedCandidate(
    val distanceM: Double,
    val highway: String,
    val speedKmh: Int,
    val wayBearingDeg: Double = Double.NaN,
    val geometry: List<Pair<Double, Double>> = emptyList(),
    /** v6.2: 진행 방향(선분 A→B) 제한속도와 반대 방향 제한속도 */
    val speedForwardKmh: Int = speedKmh,
    val speedBackwardKmh: Int = speedKmh,
    val oneway: Boolean = false,
    val parkingAisle: Boolean = false,
    /** v0.83 (LANES-PER-DIR-PASS-01): OSM lanes 총 차로수(모르면 -1) */
    val lanesTotal: Int = -1
)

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
    // v0.70 (속도-09): 램프 링크(_link)는 본선보다 가산 페널티 — 램프 maxspeed 가 본선을 덮지 않게 한다
    "motorway" -> 0.0
    "motorway_link" -> 10.0
    "trunk" -> 0.5
    "trunk_link" -> 10.5
    "primary" -> 1.0
    "primary_link" -> 9.0
    "secondary" -> 2.0
    "secondary_link" -> 10.0
    "tertiary" -> 4.0
    "tertiary_link" -> 12.0
    "unclassified", "residential" -> 8.0
    "living_street" -> 10.0
    // v6.2 P2-01: 주차장 통로(service)가 2m 거리로 20m 옆 본선을 덮지 않게 페널티를 크게 올린다(12→30)
    "service" -> 30.0
    else -> 15.0
}

/**
 * 진행 방위와 나란하다고 보는 각도 차이 상한(도). 이보다 크게 꺾인 도로(교차로 옆 골목)는
 * 거리가 가까워도 후순위로 뺀다.
 */
internal const val HEADING_ALIGNED_MAX_DEG = 35.0

/** 진행 방위와 나란하지 않은 도로에 더하는 거리 페널티(m) — 40m 반경 안의 어떤 나란한 도로보다 뒤로 밀린다. */
internal const val HEADING_MISALIGNED_PENALTY_M = 45.0

/**
 * 후보 중 `거리 + 도로 등급 가중치 + 진행 방위 페널티` 가 가장 낮은 도로를 고른다.
 *
 * v5.7: [lat]·[lng] 를 넘기면 후보에 담긴 도로 선분(geometry)까지의 거리와 방위를 **현재 위치 기준으로
 * 다시 계산**한다 — 200m 전 격자 셀의 옛 후보라도 지금 도로가 아니면 거리 필터(40m)에서 빠진다.
 *
 * @param headingDeg 지금 진행 방위(도). null 이면 거리·등급만 본다.
 * @param lat 현재 위도(모르면 NaN → 후보의 조회 당시 거리 사용)
 * @param lng 현재 경도(모르면 NaN)
 */
internal fun chooseBestWay(
    candidates: List<WaySpeedCandidate>,
    headingDeg: Double? = null,
    lat: Double = Double.NaN,
    lng: Double = Double.NaN
): WaySpeedCandidate? {
    if (candidates.isEmpty()) return null
    val hasCurrent = !lat.isNaN() && !lng.isNaN()
    data class Scored(val candidate: WaySpeedCandidate, val distanceM: Double, val bearingDeg: Double)
    val best = candidates
        .map { c ->
            if (hasCurrent && c.geometry.isNotEmpty()) {
                val (d, b) = nearestOnGeometry(lat, lng, c.geometry)
                Scored(c, d, if (b.isNaN()) c.wayBearingDeg else b)
            } else {
                Scored(c, c.distanceM, c.wayBearingDeg)
            }
        }
        .filter { it.distanceM <= 40.0 && it.candidate.speedKmh > 0 && highwayPenalty(it.candidate.highway) < 100.0 }
        .minByOrNull {
            it.distanceM + highwayPenalty(it.candidate.highway) + headingPenalty(it.bearingDeg, headingDeg) +
                onewayPenalty(it.candidate, it.bearingDeg, headingDeg) +
                (if (it.candidate.parkingAisle) 60.0 else 0.0)
        } ?: return null
    val bestCand = best.candidate
    val bestBearing = if (hasCurrent && bestCand.geometry.isNotEmpty()) {
        val (_, b) = nearestOnGeometry(lat, lng, bestCand.geometry)
        if (b.isNaN()) bestCand.wayBearingDeg else b
    } else bestCand.wayBearingDeg
    return bestCand.copy(speedKmh = directedSpeedKmh(bestCand, bestBearing, headingDeg))
}

/**
 * v6.2 P1-A3: 진행 방향에 따른 제한속도 — forward/backward 가 다르면 진행 방향과 나란한 쪽을 긁는다.
 * (선분 방위는 A→B. 진행 방향과의 축 차이 ≤ 90° 이면 forward, 아니면 backward.)
 */
internal fun directedSpeedKmh(candidate: WaySpeedCandidate, wayBearingDeg: Double, headingDeg: Double?): Int {
    if (candidate.speedForwardKmh == candidate.speedBackwardKmh) return candidate.speedKmh
    if (headingDeg == null || wayBearingDeg.isNaN()) return candidate.speedKmh
    var diff = ((headingDeg - wayBearingDeg) % 360.0 + 360.0) % 360.0
    if (diff > 180.0) diff -= 360.0
    val alignedForward = kotlin.math.abs(diff) <= 90.0
    return if (alignedForward) candidate.speedForwardKmh else candidate.speedBackwardKmh
}

/** v6.2 P1-A3: 일방통행 도로를 진행 방향 반대로 선택하면 큰 페널티(사실상 제외). */
internal fun onewayPenalty(candidate: WaySpeedCandidate, wayBearingDeg: Double, headingDeg: Double?): Double {
    if (!candidate.oneway || headingDeg == null || wayBearingDeg.isNaN()) return 0.0
    var diff = ((headingDeg - wayBearingDeg) % 360.0 + 360.0) % 360.0
    if (diff > 180.0) diff -= 360.0
    return if (kotlin.math.abs(diff) <= 90.0) 0.0 else 500.0
}

/**
 * 진행 방위와 이 도로 선분 방위의 각도 차이(0~90도, 도로는 양방향이므로 축만 본다)로 매기는 페널티.
 * 방위를 모르면(`wayBearing` = NaN 또는 `headingDeg` = null) 0.
 */
internal fun headingPenalty(wayBearingDeg: Double, headingDeg: Double?): Double {
    if (headingDeg == null || wayBearingDeg.isNaN()) return 0.0
    var diff = kotlin.math.abs(((wayBearingDeg - headingDeg) % 360.0 + 540.0) % 360.0 - 180.0)
    if (diff > 90.0) diff = 180.0 - diff
    return if (diff <= HEADING_ALIGNED_MAX_DEG) 0.0 else HEADING_MISALIGNED_PENALTY_M
}

/**
 * OSM `maxspeed` 문자열 → km/h. 모르면 -1.
 *  - "50", "50 km/h", "60 kph" → 그대로
 *  - "30 mph" → 48, "10 kn" → 19
 *  - "KR:urban" → 50, "KR:rural" → 60, "KR:expressway"/"KR:motorway" → 100
 *  - "50;60"(복수 표기) → 더 낮은 제한 50
 *  - "none", "signals", "variable", "walk" → -1
 */
internal fun parseMaxspeed(value: String): Int = parseMaxspeedAt(value, null)

/**
 * v6.2 P1-A3: `@ (22:00-06:00)` 같은 시간 조건을 반영해 제한속도를 해석한다.
 *  - 시간 조건이 없으면 그대로 [parseMaxspeed] 와 같다.
 *  - 시간 조건이 있고 [hourOfDay] 가 null 이면 종일 적용하지 않고 -1(모름).
 *  - 시간 조건 안이면 속도를, 밖이면 -1.
 */
internal fun parseMaxspeedAt(value: String, hourOfDay: Int?, dayOfWeek: Int? = null): Int {
    val raw = value.trim().lowercase()
    if (raw.isEmpty()) return -1
    // v0.84 (OVERPASS-MULTI-CONDITIONAL-01): 조건절(`@`) 다중 절(`50 @ (22-06); 60 @ (06-22)`)과 요일 조건을 지원한다.
    if (!raw.contains('@')) return parseMaxspeedCore(raw)
    var result = -1
    var base = -1
    for (clause in raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }) {
        val atIdx = clause.indexOf('@')
        if (atIdx < 0) {
            val s = parseMaxspeedCore(clause)
            if (s > 0 && (base < 0 || s < base)) base = s
            continue
        }
        val speed = parseMaxspeedCore(clause.substring(0, atIdx))
        if (speed <= 0) continue
        if (!conditionalMatches(clause.substring(atIdx + 1), hourOfDay, dayOfWeek)) continue
        result = if (result < 0) speed else minOf(result, speed)
    }
    if (result > 0) return result
    // 조건절이 하나도 맞지 않으면 무조건(base) 절이 있을 때만 그 값을, 없으면 -1(모름)
    return base
}

/** v0.84: conditional 절 안 시간 창·요일 조건(Mo..Su, ISO 1=월..7=일)을 판정한다. */
internal fun conditionalMatches(cond: String, hourOfDay: Int?, dayOfWeek: Int?): Boolean {
    val c = cond.lowercase()
    val window = Regex("(\\d{1,2})(?::\\d{2})?\\s*-\\s*(\\d{1,2})(?::\\d{2})?").find(c)
    if (window != null) {
        val hour = hourOfDay ?: return false
        val start = window.groupValues[1].toIntOrNull() ?: 0
        val end = window.groupValues[2].toIntOrNull() ?: 24
        val inside = if (start <= end) hour in start until end else (hour >= start || hour < end)
        if (!inside) return false
    }
    fun isoDay(s: String): Int = when (s) {
        "mo" -> 1; "tu" -> 2; "we" -> 3; "th" -> 4; "fr" -> 5; "sa" -> 6; else -> 7
    }
    val range = Regex("(mo|tu|we|th|fr|sa|su)\\s*-\\s*(mo|tu|we|th|fr|sa|su)").find(c)
    if (range != null) {
        val dow = dayOfWeek ?: return false
        val a = isoDay(range.groupValues[1])
        val b = isoDay(range.groupValues[2])
        val inside = if (a <= b) dow in a..b else (dow >= a || dow <= b)
        if (!inside) return false
    } else {
        val days = Regex("(?:^|[\\s(,;])(mo|tu|we|th|fr|sa|su)(?=[\\s),;]|$)").findAll(c).map { isoDay(it.groupValues[1]) }.toList()
        if (days.isNotEmpty()) {
            val dow = dayOfWeek ?: return false
            if (dow !in days) return false
        }
    }
    return true
}

/** v6.2: 소문자·시간절 제거 후 값 파싱(내부 공통). */
internal fun parseMaxspeedCore(rawValue: String): Int {
    // v6.0 P5-09: 시간 조건절 '@ (09:00-18:00)' 을 먼저 제거 — 시각 숫자(9·18)를 속도로 오인하지 않게
    val trimmed = rawValue.trim().lowercase().replace(Regex("""@.*$"""), "").trim()
    if (trimmed.isEmpty()) return -1
    when (trimmed) {
        "none", "signals", "variable", "implicit", "walk" -> return -1
        // v6.2 P1-A3: KR:zone30 → 30 (50 오매핑 수정)
        "kr:zone30" -> return 30
        "kr:urban", "kr:urban_zone" -> return 50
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
