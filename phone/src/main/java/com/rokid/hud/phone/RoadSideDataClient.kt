package com.rokid.hud.phone

import android.util.Log
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v3.9: OSM Overpass 로 **도로표지판/위험구간 · 톨게이트 · 주차장/건물** 정보를 조회하는 세 클라이언트.
 *
 * 모두 [RoadFeatureClient] 와 같은 방식으로 동작한다 — 공개 OSM Overpass API 만 사용(비공식 크롤링 아님),
 * 약 300m 격자 캐시 + TTL, 백그라운드 1스레드, 실패 시 기존 캐시 유지 + 60초 백오프.
 * 화면·음성은 캐시만 동기적으로 읽으므로 네트워크가 느려도 안내가 멈추지 않는다.
 */
internal object OverpassMini {
    /** v0.98 (A1): 공용 UA·엔드포인트·타임아웃 단일 출처 */
    private const val USER_AGENT = OverpassEndpoints.USER_AGENT
    private val ENDPOINTS = OverpassEndpoints.ENDPOINTS

    fun post(query: String, timeoutMs: Int = OverpassEndpoints.READ_TIMEOUT_MS): String? {
        for (endpoint in ENDPOINTS) {
            if (OverpassEndpoints.isBackedOff(endpoint)) continue
            try {
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT)
                    connectTimeout = OverpassEndpoints.CONNECT_TIMEOUT_MS
                    readTimeout = timeoutMs
                    doOutput = true
                }
                try {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write("data=$query") }
                    val code = conn.responseCode
                    if (code != 200) {
                        OverpassEndpoints.recordFailure(endpoint, code, conn.getHeaderField("Retry-After"))
                        continue
                    }
                    val text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    if (!OverpassEndpoints.isUsableBody(text)) continue
                    OverpassEndpoints.recordSuccess(endpoint)
                    return text
                } finally {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                // 다음 미러 시도
            }
        }
        return null
    }

    fun hav(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2.0 * Math.asin(kotlin.math.sqrt(a))
    }

    fun centerOf(el: JSONObject): Pair<Double, Double>? {
        el.optJSONObject("center")?.let { c ->
            if (c.has("lat") && c.has("lon")) return c.getDouble("lat") to c.getDouble("lon")
        }
        if (el.has("lat") && el.has("lon")) return el.getDouble("lat") to el.getDouble("lon")
        return null
    }

    fun tagsOf(el: JSONObject): Map<String, String> {
        val t = el.optJSONObject("tags") ?: return emptyMap()
        val out = HashMap<String, String>(t.length() + 1)
        for (k in t.keys()) out[k] = t.optString(k, "")
        return out
    }
}

/** v3.9: OSM 도로표지판·위험구간 한 곳. */
object RoadSignClient {
    private const val TAG = "RoadSignClient"
    private const val GRID_DEG = 0.003
    private const val TTL_MS = 30L * 60L * 1000L
    private const val MIN_INTERVAL_MS = 8_000L
    private const val SEARCH_RADIUS_M = 350

    private val cache = ConcurrentHashMap<String, Pair<Long, List<RoadSignFeature>>>()
    private val inFlight = AtomicBoolean(false)
    @Volatile private var lastRequestAtMs = 0L
    @Volatile private var backoffUntilMs = 0L
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "road-sign-client").apply { isDaemon = true }
    }

    private fun keyOf(lat: Double, lng: Double): String =
        "${Math.round(lat / GRID_DEG)}:${Math.round(lng / GRID_DEG)}"

    /** 현재 위치 반경 [radiusM] 안의 캐시된 표지 (없으면 빈 목록 — 조회는 [refresh] 가 한다). */
    fun cached(lat: Double, lng: Double, radiusM: Double = 320.0): List<RoadSignFeature> {
        val now = System.currentTimeMillis()
        val out = LinkedHashMap<String, RoadSignFeature>()
        for (entry in cache.values) {
            val (at, list) = entry
            if (now - at > TTL_MS) continue
            for (f in list) {
                if (OverpassMini.hav(lat, lng, f.lat, f.lng) <= radiusM) out[f.key] = f
            }
        }
        return out.values.toList()
    }

    fun refresh(lat: Double, lng: Double) {
        if (lat == 0.0 && lng == 0.0) return
        val now = System.currentTimeMillis()
        if (now < backoffUntilMs) return
        if (now - lastRequestAtMs < MIN_INTERVAL_MS) return
        val k = keyOf(lat, lng)
        cache[k]?.let { if (now - it.first <= TTL_MS) return }
        if (!inFlight.compareAndSet(false, true)) return
        lastRequestAtMs = now
        executor.execute {
            try {
                val r = SEARCH_RADIUS_M
                val q = "[out:json][timeout:8];(" +
                    "nwr(around:$r,$lat,$lng)[\"traffic_sign\"];" +
                    "nwr(around:$r,$lat,$lng)[\"hazard\"];" +
                    "nwr(around:$r,$lat,$lng)[\"crossing\"~\"marked|zebra|uncontrolled\"];" +
                    "nwr(around:$r,$lat,$lng)[\"highway\"=\"crossing\"];" +
                    "nwr(around:$r,$lat,$lng)[\"school_zone\"];" +
                    "nwr(around:$r,$lat,$lng)[\"sharp_curve\"];" +
                    "nwr(around:$r,$lat,$lng)[\"icy_road\"];" +
                    "nwr(around:$r,$lat,$lng)[\"falling_rocks\"];" +
                    "nwr(around:$r,$lat,$lng)[\"steep_incline\"];" +
                    // v0.99 (#4 `v0.99-TRAFFIC-CALMING-3PATH-01`): 과속방지턱
                    "nwr(around:$r,$lat,$lng)[\"traffic_calming\"];" +
                    ");out tags center 120;"
                val body = OverpassMini.post(q)
                if (body != null) {
                    cache[k] = System.currentTimeMillis() to parse(body, lat, lng)
                }
            } catch (e: Exception) {
                Log.d(TAG, "도로표지판 조회 실패: ${e.message}")
                backoffUntilMs = System.currentTimeMillis() + 60_000L
            } finally {
                inFlight.set(false)
            }
        }
    }

    /** Overpass 응답 → [RoadSignFeature] 목록 (테스트용으로 internal). */
    internal fun parse(body: String, lat: Double, lng: Double): List<RoadSignFeature> {
        val out = ArrayList<RoadSignFeature>()
        val elements = try { JSONObject(body).optJSONArray("elements") } catch (_: Exception) { null } ?: return out
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val (eLat, eLng) = OverpassMini.centerOf(el) ?: continue
            if (OverpassMini.hav(lat, lng, eLat, eLng) > SEARCH_RADIUS_M + 60) continue
            val tags = OverpassMini.tagsOf(el)
            val kind = RoadSignAlertPolicy.classify(tags) ?: continue
            val id = "${el.optString("type", "n")}/${el.optLong("id", i.toLong())}"
            val name = tags["name"].orEmpty().trim()
            out.add(RoadSignFeature(key = id, kind = kind, lat = eLat, lng = eLng, name = name))
        }
        return out
    }

    fun clearCache() = cache.clear()
}

/** v3.9: OSM `barrier=toll_booth` 톨게이트 한 곳. */
data class TollGate(
    val key: String,
    /** 표시용 이름 — `인천톨게이트` 처럼 정리된 이름 */
    val name: String,
    val lat: Double,
    val lng: Double,
    /** TMAP 경로 안내점에서 얻었는지(OSM 대비 우선순위에 쓴다) */
    val fromRoute: Boolean = false
)

object TollgateClient {
    private const val TAG = "TollgateClient"
    private const val GRID_DEG = 0.02
    private const val TTL_MS = 30L * 60L * 1000L
    private const val MIN_INTERVAL_MS = 10_000L
    private const val SEARCH_RADIUS_M = 1500

    private val cache = ConcurrentHashMap<String, Pair<Long, List<TollGate>>>()
    private val inFlight = AtomicBoolean(false)
    @Volatile private var lastRequestAtMs = 0L
    @Volatile private var backoffUntilMs = 0L
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tollgate-client").apply { isDaemon = true }
    }

    fun cached(lat: Double, lng: Double, radiusM: Double = 1200.0): List<TollGate> {
        val now = System.currentTimeMillis()
        val out = LinkedHashMap<String, TollGate>()
        for ((_, entry) in cache) {
            val (at, list) = entry
            if (now - at > TTL_MS) continue
            for (g in list) if (OverpassMini.hav(lat, lng, g.lat, g.lng) <= radiusM) out[g.key] = g
        }
        return out.values.toList()
    }

    fun refresh(lat: Double, lng: Double) {
        if (lat == 0.0 && lng == 0.0) return
        val now = System.currentTimeMillis()
        if (now < backoffUntilMs) return
        if (now - lastRequestAtMs < MIN_INTERVAL_MS) return
        val k = "${Math.round(lat / GRID_DEG)}:${Math.round(lng / GRID_DEG)}"
        cache[k]?.let { if (now - it.first <= TTL_MS) return }
        if (!inFlight.compareAndSet(false, true)) return
        lastRequestAtMs = now
        executor.execute {
            try {
                val q = "[out:json][timeout:8];" +
                    "nwr(around:$SEARCH_RADIUS_M,$lat,$lng)[\"barrier\"=\"toll_booth\"];" +
                    "out tags center 80;"
                val body = OverpassMini.post(q)
                if (body != null) cache[k] = System.currentTimeMillis() to parse(body, lat, lng)
            } catch (e: Exception) {
                Log.d(TAG, "톨게이트 조회 실패: ${e.message}")
                backoffUntilMs = System.currentTimeMillis() + 60_000L
            } finally {
                inFlight.set(false)
            }
        }
    }

    internal fun parse(body: String, lat: Double, lng: Double): List<TollGate> {
        val out = ArrayList<TollGate>()
        val elements = try { JSONObject(body).optJSONArray("elements") } catch (_: Exception) { null } ?: return out
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val (eLat, eLng) = OverpassMini.centerOf(el) ?: continue
            if (OverpassMini.hav(lat, lng, eLat, eLng) > SEARCH_RADIUS_M + 100) continue
            val tags = OverpassMini.tagsOf(el)
            val rawName = tags["name"].orEmpty().trim().ifBlank { "톨게이트" }
            val id = "osm/${el.optLong("id", i.toLong())}"
            out.add(TollGate(id, TollFarePolicy.normalizeGateName(rawName), eLat, eLng))
        }
        return out
    }

    fun clearCache() = cache.clear()
}

/** v3.9: OSM 주차장·건물 — 현재 위치가 주차장·건물 안인지 판정하는 재료. */
data class IndoorPlace(
    /** 가장 가까운 `amenity=parking` 또는 `parking=underground/multi-storey` 까지 거리(m). 없으면 -1 */
    val parkingDistM: Double = -1.0,
    /** 가장 가까운 `building=*` 까지 거리(m). 없으면 -1 */
    val buildingDistM: Double = -1.0,
    val parkingName: String = "",
    /** v5.9 (7): 가장 가까운 주차장이 지하·다층·옥상·커버드(실내)인가. false 면 야외 평면 주차장. */
    val parkingCovered: Boolean = true
)

internal data class IndoorPlaceFeature(
    val key: String,
    val lat: Double,
    val lng: Double,
    val isParking: Boolean,
    val isBuilding: Boolean,
    val name: String,
    /** v5.9 (7): 지하·다층·옥상·covered 주차장 여부 */
    val coveredParking: Boolean = false
)

object IndoorPlaceClient {
    private const val TAG = "IndoorPlaceClient"
    private const val GRID_DEG = 0.0005
    private const val TTL_MS = 10L * 60L * 1000L
    private const val MIN_INTERVAL_MS = 6_000L
    private const val MIN_MOVE_M = 25.0
    private const val SEARCH_RADIUS_M = 60

    private val cache = ConcurrentHashMap<String, Pair<Long, List<IndoorPlaceFeature>>>()
    private val inFlight = AtomicBoolean(false)
    @Volatile private var lastRequestAtMs = 0L
    @Volatile private var lastRequestLat = 0.0
    @Volatile private var lastRequestLng = 0.0
    @Volatile private var backoffUntilMs = 0L
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "indoor-place-client").apply { isDaemon = true }
    }

    private fun keyOf(lat: Double, lng: Double): String =
        "${Math.round(lat / GRID_DEG)}:${Math.round(lng / GRID_DEG)}"

    /** 현재 위치에서 가장 가까운 주차장·건물 거리(캐시만 읽음 — 조회는 [refresh]). */
    fun cached(lat: Double, lng: Double): IndoorPlace? {
        val now = System.currentTimeMillis()
        var parking = -1.0
        var building = -1.0
        var parkingName = ""
        var parkingCovered = true
        var found = false
        for ((_, entry) in cache) {
            val (at, list) = entry
            if (now - at > TTL_MS) continue
            for (f in list) {
                val d = OverpassMini.hav(lat, lng, f.lat, f.lng)
                if (d > 200.0) continue
                if (f.isParking && (parking < 0.0 || d < parking)) {
                    parking = d
                    parkingName = f.name
                    parkingCovered = f.coveredParking
                    found = true
                }
                if (f.isBuilding && (building < 0.0 || d < building)) {
                    building = d
                    found = true
                }
            }
        }
        return if (found) IndoorPlace(parking, building, parkingName, parkingCovered) else null
    }

    fun refresh(lat: Double, lng: Double) {
        if (lat == 0.0 && lng == 0.0) return
        val now = System.currentTimeMillis()
        if (now < backoffUntilMs) return
        if (now - lastRequestAtMs < MIN_INTERVAL_MS) return
        if (lastRequestLat != 0.0 || lastRequestLng != 0.0) {
            if (OverpassMini.hav(lat, lng, lastRequestLat, lastRequestLng) < MIN_MOVE_M) return
        }
        val k = keyOf(lat, lng)
        cache[k]?.let { if (now - it.first <= TTL_MS) return }
        if (!inFlight.compareAndSet(false, true)) return
        lastRequestAtMs = now
        lastRequestLat = lat
        lastRequestLng = lng
        executor.execute {
            try {
                val r = SEARCH_RADIUS_M
                val q = "[out:json][timeout:8];(" +
                    "nwr(around:$r,$lat,$lng)[\"amenity\"=\"parking\"];" +
                    "nwr(around:$r,$lat,$lng)[\"parking\"~\"underground|multi-storey\"];" +
                    "nwr(around:$r,$lat,$lng)[\"building\"];" +
                    ");out tags center 120;"
                val body = OverpassMini.post(q)
                if (body != null) cache[k] = System.currentTimeMillis() to parseFeatures(body, lat, lng)
            } catch (e: Exception) {
                Log.d(TAG, "주차장·건물 조회 실패: ${e.message}")
                backoffUntilMs = System.currentTimeMillis() + 60_000L
            } finally {
                inFlight.set(false)
            }
        }
    }

    internal fun parseFeatures(body: String, lat: Double, lng: Double): List<IndoorPlaceFeature> {
        val out = ArrayList<IndoorPlaceFeature>()
        val elements = try { JSONObject(body).optJSONArray("elements") } catch (_: Exception) { null } ?: return out
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val (eLat, eLng) = OverpassMini.centerOf(el) ?: continue
            if (OverpassMini.hav(lat, lng, eLat, eLng) > SEARCH_RADIUS_M + 40) continue
            val tags = OverpassMini.tagsOf(el)
            val amenity = tags["amenity"].orEmpty()
            val parking = tags["parking"].orEmpty()
            val isParking = amenity == "parking" || parking == "underground" || parking == "multi-storey"
            val isBuilding = tags.containsKey("building")
            if (!isParking && !isBuilding) continue
            // v5.9 (7): 지하·다층·옥상·covered·건물 내 주차장만 실내 주차장으로 본다. parking=surface/노상은 야외.
            // v6.1 N-05: amenity=parking 인데 parking 태그가 없으면 평면(surface) 주차장으로 추정해 보수 완화
            //            (속도≤6m/s 조건이 붙어 50km/h 본선 오차단을 막는다).
            val covered = parking.contains("underground") || parking.contains("multi") ||
                parking == "roof" || parking == "garage_boxes" ||
                tags["covered"] == "yes" || tags["building"] == "parking"
            out.add(
                IndoorPlaceFeature(
                    key = "${el.optString("type", "n")}/${el.optLong("id", i.toLong())}",
                    lat = eLat,
                    lng = eLng,
                    isParking = isParking,
                    isBuilding = isBuilding,
                    name = tags["name"].orEmpty(),
                    coveredParking = covered
                )
            )
        }
        return out
    }

    /** 테스트·진단용 — [parseFeatures] 결과에서 현재 위치 기준 [IndoorPlace] 를 만든다. */
    internal fun placeFromFeatures(features: List<IndoorPlaceFeature>, lat: Double, lng: Double): IndoorPlace? {
        var parking = -1.0
        var building = -1.0
        var name = ""
        var covered = true
        for (f in features) {
            val d = OverpassMini.hav(lat, lng, f.lat, f.lng)
            if (f.isParking && (parking < 0.0 || d < parking)) { parking = d; name = f.name; covered = f.coveredParking }
            if (f.isBuilding && (building < 0.0 || d < building)) building = d
        }
        return if (parking >= 0.0 || building >= 0.0) IndoorPlace(parking, building, name, covered) else null
    }

    fun clearCache() = cache.clear()
}

/**
 * v3.9: TMAP 경로에서 톨게이트 정보를 뽑고, 전방 500m 안 톨게이트를 찾는 정책.
 * - 경로 안내점 설명에 `요금소`·`톨게이트` 가 들어간 스텝을 톨게이트로 본다.
 * - OSM `barrier=toll_booth` 와 합쳐(가까운 것 우선) 500m 안 전방 톨게이트를 고른다.
 */
object TollgateRouteSupport {

    /** 고속도로 구간(roadClass=highway) 총 거리(m) — TMAP totalFare 가 없을 때 요금 추정에 쓴다. */
    fun highwayMeters(result: RouteResult?): Double {
        if (result == null) return 0.0
        var sum = 0.0
        for (s in result.steps) {
            if (s.roadClass == RoadClass.HIGHWAY.key) sum += s.distance
        }
        return sum
    }

    /** 경로의 1종 승용 기준 총 통행료(원) — TMAP `totalFare` 우선, 없으면 고속도로 거리로 추정. */
    fun baseFareWon(result: RouteResult?): Int {
        if (result == null) return 0
        if (result.fareWon > 0) return result.fareWon
        return TollFarePolicy.estimateBaseFareWon(highwayMeters(result))
    }

    /**
     * v6.7 (5): 통행료 출처 — TMAP 경로 `totalFare` 가 있으면 실제 경로 요금,
     * 없으면 고속도로 거리 추정치(`예상 요금 · 출처 미확인`)다.
     */
    fun fareSource(result: RouteResult?): TollFareSource {
        if (result == null) return TollFareSource.NONE
        if (result.fareWon > 0) return TollFareSource.TMAP_ROUTE
        if (highwayMeters(result) > 0.0) return TollFareSource.DISTANCE_ESTIMATE
        return TollFareSource.NONE
    }

    /** 경로 스텝에서 톨게이트를 뽑는다 — 설명에 `요금소`·`톨게이트` 가 있는 안내점. */
    fun gatesFromRoute(result: RouteResult?): List<TollGate> {
        if (result == null) return emptyList()
        val out = LinkedHashMap<String, TollGate>()
        for (s in result.steps) {
            val text = (s.facilityName + " " + s.instruction + " " + s.roadName).trim()
            if (!text.contains("요금소") && !text.contains("톨게이트") && !text.contains("TG", ignoreCase = true)) continue
            if (s.locationLat == 0.0 && s.locationLng == 0.0) continue
            val raw = extractGateName(s.instruction).ifBlank { extractGateName(s.facilityName) }.ifBlank { "톨게이트" }
            val name = TollFarePolicy.normalizeGateName(raw)
            val key = "route:${String.format(java.util.Locale.US, "%.4f,%.4f", s.locationLat, s.locationLng)}"
            out.putIfAbsent(key, TollGate(key, name, s.locationLat, s.locationLng, fromRoute = true))
        }
        return out.values.toList()
    }

    /** `"직진 — 인천요금소"` → `"인천요금소"`. */
    fun extractGateName(instruction: String): String {
        val cleaned = instruction.trim()
        if (cleaned.isBlank()) return ""
        val afterDash = cleaned.substringAfter("—", "").substringAfter("-", "").trim()
        val candidate = afterDash.ifBlank { cleaned }
        val token = candidate.split(' ', ',', '(', ')').firstOrNull {
            it.contains("요금소") || it.contains("톨게이트") || it.contains("TG", ignoreCase = true)
        } ?: return ""
        return token
    }

    /** 경로 톨게이트 수로 1종 기준 총 통행료를 나눈 게이트별 기준 요금. */
    fun perGateBaseFare(totalBaseWon: Int, gateCount: Int): Int {
        if (totalBaseWon <= 0 || gateCount <= 0) return 0
        return TollFarePolicy.roundTo100(totalBaseWon.toDouble() / gateCount)
    }

    /**
     * v0.90 (#14): 게이트별 요금은 경로 총 통행료를 게이트 수로 **균등 분배한 추정**이다 —
     * 실제 게이트별 요금과 다를 수 있음을 정직하게 알린다(말할 추가 문장).
     */
    fun perGateEstimateNote(gateCount: Int): String =
        if (gateCount > 1) "게이트가 ${gateCount}곳이라 총 통행료를 균등 분배한 추정입니다." else ""
}

/**
 * v0.90 (#14 TOLL-TRACKER-ROUTE-FILTER-01): **톨게이트 경로 근접·진행 방향 필터** — 순수 계산.
 * 옆 도로·반대편 차로 요금소를 우리 경로의 전방 요금소로 오안내하지 않게:
 *  1. 요금소 위치가 경로선에서 [MAX_ROUTE_DEVIATION_M] 안에 있어야 한다(경로 근접).
 *  2. 경로 투영 진행거리가 현재 위치 투영보다 뒤가 아니어야 한다(앞쪽).
 *  3. 현재 위치에서 요금소를 보는 방위가 경로 접선 진행 방향과 [MAX_TANGENT_DELTA_DEG] 안이어야 한다(방향).
 */
object TollgateRouteFilterPolicy {
    const val MAX_ROUTE_DEVIATION_M = 30.0
    const val AHEAD_TOLERANCE_M = 15.0
    const val MAX_TANGENT_DELTA_DEG = 75.0

    data class Projection(val distM: Double, val progressM: Double, val tangentDeg: Double)

    fun project(
        lat: Double,
        lng: Double,
        route: List<com.rokid.hud.shared.protocol.Waypoint>
    ): Projection? {
        if (route.size < 2) return null
        val cosLat = Math.cos(Math.toRadians(lat))
        var bestD = Double.MAX_VALUE
        var bestProg = 0.0
        var bestTan = 0.0
        var cum = 0.0
        for (i in 0 until route.size - 1) {
            val a = route[i]
            val b = route[i + 1]
            val ax = (a.longitude - lng) * 111_320.0 * cosLat
            val ay = (a.latitude - lat) * 111_320.0
            val bx = (b.longitude - lng) * 111_320.0 * cosLat
            val by = (b.latitude - lat) * 111_320.0
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val d = kotlin.math.sqrt(px * px + py * py)
            val segLen = kotlin.math.sqrt(len2)
            val north = (b.latitude - a.latitude) * 111_320.0
            val east = (b.longitude - a.longitude) * 111_320.0 * kotlin.math.cos(Math.toRadians((a.latitude + b.latitude) / 2.0))
            val tan = ((Math.toDegrees(kotlin.math.atan2(east, north)) + 360.0) % 360.0)
            if (d < bestD) {
                bestD = d
                bestProg = cum + t * segLen
                bestTan = tan
            }
            cum += segLen
        }
        return Projection(bestD, bestProg, bestTan)
    }

    fun isAheadOnRoute(
        lat: Double, lng: Double, gateLat: Double, gateLng: Double,
        route: List<com.rokid.hud.shared.protocol.Waypoint>?
    ): Boolean {
        if (route == null || route.size < 2) return true
        val cur = project(lat, lng, route) ?: return true
        val gate = project(gateLat, gateLng, route) ?: return true
        if (gate.distM > MAX_ROUTE_DEVIATION_M) return false
        if (gate.progressM < cur.progressM - AHEAD_TOLERANCE_M) return false
        // 경로 접선 진행 방향과 요금소 방위의 차이
        val phi1 = Math.toRadians(lat)
        val phi2 = Math.toRadians(gateLat)
        val dLng = Math.toRadians(gateLng - lng)
        val y = sin(dLng) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
        val bearing = (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
        var delta = (bearing - cur.tangentDeg) % 360.0
        if (delta > 180.0) delta -= 360.0
        if (delta < -180.0) delta += 360.0
        return abs(delta) <= MAX_TANGENT_DELTA_DEG
    }
}

/** v3.9: 전방 500m 안 톨게이트를 찾아 한 번만 TTS 로 알리는 추적기. */
class TollgateTracker(private val alertRangeM: Double = 500.0) {

    data class Approach(val gate: TollGate, val distanceM: Int)

    companion object {
        /** v0.89 (#7): 하이패스·서행 2차 안내 거리(m) */
        const val NEAR_STAGE_M = 200
    }

    private val announced = HashSet<String>()
    private var activeKey: String = ""
    // v0.89 (#7 TOLL-VOICE-NOT-NOTICE-01): 거리 말머리 2단계 안내 — 500m 1회, 200m 1회
    private val farStaged = HashSet<String>()
    private val nearStaged = HashSet<String>()

    /** 테스트용 */ fun announcedKeys(): Set<String> = announced.toSet()

    fun reset() {
        announced.clear()
        farStaged.clear()
        nearStaged.clear()
        activeKey = ""
    }

    /**
     * v0.89 (#7): 이번 틱에 읽을 톨게이트 안내 단계 — `"far"`(≈500m 거리 말머리·통행료) / `"near"`(≈200m 하이패스·서행) / null.
     * 게이트마다 단계별 1회만 돌려준다.
     */
    fun stageFor(key: String, distM: Int): String? {
        if (distM <= NEAR_STAGE_M) {
            if (!nearStaged.add(key)) return null
            farStaged.add(key)
            return "near"
        }
        if (distM <= alertRangeM) {
            if (!farStaged.add(key)) return null
            return "far"
        }
        return null
    }

    /**
     * 위치 갱신 — 전방 500m 안 가장 가까운 톨게이트를 돌려준다.
     * @param firstAnnouncement 이번 호출에서 처음 접근한 톨게이트인가(호출부가 TTS 1회 재생 판단에 쓴다)
     */
    fun update(
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        gates: List<TollGate>,
        /** v0.90 (#14): 현재 경로 웨이포인트 — 옆/반대편 요금소를 거르는 경로 근접·방향 필터 */
        route: List<com.rokid.hud.shared.protocol.Waypoint>? = null
    ): Pair<Approach, Boolean>? {
        // 1.2km 밖으로 멀어진 게이트는 다시 무장한다(같은 게이트를 나중에 다시 지날 때 재안내)
        val presentKeys = gates.filter { OverpassMini.hav(lat, lng, it.lat, it.lng) <= 1200.0 }
            .map { it.key }.toSet()
        announced.retainAll(presentKeys)
        farStaged.retainAll(presentKeys)
        nearStaged.retainAll(presentKeys)
        var best: TollGate? = null
        var bestDist = Double.MAX_VALUE
        for (g in gates) {
            val d = OverpassMini.hav(lat, lng, g.lat, g.lng)
            if (d > alertRangeM) continue
            if (!TollgateRouteFilterPolicy.isAheadOnRoute(lat, lng, g.lat, g.lng, route)) continue
            if (!isAhead(lat, lng, headingDeg, g.lat, g.lng, d)) continue
            if (d < bestDist) {
                bestDist = d
                best = g
            }
        }
        if (best == null) {
            activeKey = ""
            return null
        }
        activeKey = best.key
        val first = announced.add(best.key)
        return Approach(best, bestDist.toInt()) to first
    }

    fun activeGateKey(): String = activeKey

    private fun isAhead(lat: Double, lng: Double, heading: Float?, gLat: Double, gLng: Double, dist: Double): Boolean {
        if (dist <= 20.0) return true
        if (heading == null || !heading.isFinite()) return true
        val phi1 = Math.toRadians(lat)
        val phi2 = Math.toRadians(gLat)
        val dLng = Math.toRadians(gLng - lng)
        val y = sin(dLng) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
        val bearing = ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0).toFloat()
        val delta = ((bearing - heading) % 360f + 540f) % 360f - 180f
        return abs(delta) <= 75f
    }
}
