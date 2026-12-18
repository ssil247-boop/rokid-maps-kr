package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import com.rokid.hud.shared.protocol.LaneInfo
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.*

/** 회전 지점에서 확인된 주변 정보(대표 상점/건물 + 차선 안내). */
data class TurnPointInfo(
    val landmark: String = "",
    val lanes: List<LaneInfo> = emptyList()
) {
    val isEmpty: Boolean get() = landmark.isBlank() && lanes.isEmpty()
}

/**
 * 회전(좌회전·우회전·대각선·U턴 등) 지점 주변의 대표 상점/건물과 차선 안내를 찾는다.
 *
 * 공식·무료 데이터만 사용한다(비공식 크롤링 없음).
 *  1) NAVER Cloud Platform Reverse Geocoding — `map-reversegeocode/v2/gc` 의 `addition0.value`(건물명).
 *     사용자가 네이버 지도 키를 넣었을 때만 호출한다.
 *  2) OpenStreetMap Overpass API(키 불필요) — 반경 50m 안의 `shop`/`amenity`/`office`/`building` 중
 *     `name` 이 있는 가장 가까운 지점, 그리고 회전 지점에 붙은 도로의 `turn:lanes` 태그(차선 안내).
 *
 * 실제 데이터가 없으면 빈 결과를 돌려주고 화면에서는 해당 줄을 감춘다(차선 수를 지어내지 않는다).
 * 조회는 백그라운드 단일 스레드에서 순차 실행되고(과호출 방지), 결과·실패를 좌표 기준으로 캐시한다.
 */
object TurnLandmarkClient {

    private const val TAG = "TurnLandmark"
    private val OVERPASS_URLS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter"
    )
    private const val USER_AGENT = "RokidHudMaps-KR/2.3 (turn info: landmark, lanes)"
    private const val SEARCH_RADIUS_M = 50
    private const val LANE_SEARCH_RADIUS_M = 30
    private const val MAX_PREFETCH = 5
    private const val QUERY_GAP_MS = 1800L
    /** 공용 Overpass 가 용량 초과(429·502·504)일 때 이 시간 동안 더 호출하지 않는다. */
    private const val BACKOFF_MS = 60_000L

    @Volatile private var backoffUntil = 0L
    private val EMPTY = TurnPointInfo()

    /** 좌표키 → 조회 결과. 빈 결과도 캐시해 같은 지점을 반복 조회하지 않는다. */
    private val cache = ConcurrentHashMap<String, TurnPointInfo>()

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "turn-info").apply { isDaemon = true }
    }

    private fun key(lat: Double, lon: Double): String = String.format("%.4f,%.4f", lat, lon)

    /** 이미 조회된 결과(없으면 null). 어느 스레드에서 읽어도 된다. */
    fun cached(lat: Double, lon: Double): TurnPointInfo? = cache[key(lat, lon)]

    /** 회전 스텝들의 좌표를 미리 조회해 둔다(경로 계산 직후 호출). v3.6: 직진 차선 안내용 스텝도 미리 조회한다. */
    fun prefetch(context: Context, steps: List<NavigationStep>) {
        val all = steps.asSequence()
            .filter { isLaneStep(it) }
            .map { Triple(it.locationLat, it.locationLng, it.maneuver) }
            .filter { it.first != 0.0 || it.second != 0.0 }
            .filter { cache[key(it.first, it.second)] == null }
            .distinct()
        // 회전 스텝을 먼저, 그 다음 직진 스텝을 조회한다(직진이 많아 회전 조회를 굶기지 않게).
        val turns = all.filter { isTurnManeuver(it.third) }.take(MAX_PREFETCH).toList()
        val straights = all.filter { !isTurnManeuver(it.third) }.take(3).toList()
        val targets = (turns + straights).distinct()
        if (targets.isEmpty()) return
        val appContext = context.applicationContext
        executor.execute {
            for ((lat, lon, maneuver) in targets) {
                try {
                    lookupBlocking(appContext, lat, lon, maneuver)
                } catch (e: Exception) {
                    Log.w(TAG, "prefetch 실패 ${key(lat, lon)}: ${e.message}")
                }
                try { Thread.sleep(QUERY_GAP_MS) } catch (_: InterruptedException) { return@execute }
            }
        }
    }

    /** v3.6: 차선 안내 자료를 조회할 스텝인지 — 회전 + 명시적 직진(출발·도착·계속 직진 제외). */
    fun isLaneStep(step: NavigationStep): Boolean {
        if (isTurnStep(step)) return true
        val m = step.maneuver.lowercase().replace('_', ' ').replace('-', ' ')
        if (step.transitType.isNotBlank() && !step.transitType.equals("WALK", true)) return false
        if (m.contains("depart") || m.contains("arrive") || m.contains("continue") || m.contains("keep")) return false
        return m.contains("straight")
    }

    private fun isTurnManeuver(maneuver: String): Boolean {
        val m = maneuver.lowercase()
        return m.contains("left") || m.contains("right") || m.contains("uturn") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("fork") ||
            m.contains("ramp") || m.contains("merge")
    }

    /** 한 지점을 지금 조회한다(백그라운드 스레드에서만 호출). 캐시가 있으면 그대로 돌려준다. */
    fun lookupBlocking(
        context: Context,
        lat: Double,
        lon: Double,
        maneuver: String = ""
    ): TurnPointInfo {
        val k = key(lat, lon)
        cache[k]?.let { return it }

        val keys = try { RouteApiSettings.load(context) } catch (_: Exception) { null }
        val naverBuilding = if (keys != null && keys.hasNaver) {
            naverBuildingName(lat, lon, keys.naverClientId, keys.naverClientSecret)
        } else null

        val osm = overpassInfo(lat, lon, maneuver)
        val landmark = when {
            osm.landmark.isNotBlank() -> osm.landmark
            naverBuilding != null -> naverBuilding
            else -> ""
        }
        val info = TurnPointInfo(landmark, osm.lanes)
        cache[k] = info
        if (!info.isEmpty) Log.i(TAG, "회전 지점 $k → ${info.landmark} / ${info.lanes.size}차선")
        return info
    }

    /** 회전 안내가 필요한 스텝인지(출발·직진·도착 제외). */
    fun isTurnStep(step: NavigationStep): Boolean {
        val m = step.maneuver.lowercase()
        if (m.isBlank()) return false
        if (m.contains("depart") || m.contains("arrive")) return false
        if (step.transitType.isNotBlank() && !step.transitType.equals("WALK", true)) return false
        return m.contains("left") || m.contains("right") || m.contains("uturn") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("fork") ||
            m.contains("ramp") || m.contains("merge")
    }

    // ── NAVER Reverse Geocoding (건물명) ──────────────────────────────────

    private fun naverBuildingName(
        lat: Double,
        lng: Double,
        clientId: String,
        clientSecret: String
    ): String? {
        return try {
            val q = "/map-reversegeocode/v2/gc?coords=$lng,$lat&orders=roadaddr,addr&output=json"
            val body = NaverApi.getJson(q, clientId, clientSecret)
            val results = JSONObject(body).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val land = r.optJSONObject("land")
                val names = listOfNotNull(
                    land?.optJSONObject("addition0")?.optString("value")?.trim(),
                    r.optJSONObject("addition0")?.optString("value")?.trim()
                )
                for (n in names) {
                    if (n.isNullOrBlank()) continue
                    if (n.length < 2 || n.all { it.isDigit() || it == '-' }) continue
                    return n
                }
            }
            null
        } catch (e: Exception) {
            Log.d(TAG, "네이버 역지오코딩 실패: ${e.message}")
            null
        }
    }

    // ── OpenStreetMap Overpass (주변 상점·건물 + turn:lanes) ──────────────

    private fun overpassInfo(lat: Double, lng: Double, maneuver: String): TurnPointInfo {
        if (System.currentTimeMillis() < backoffUntil) return TurnPointInfo()
        val r = SEARCH_RADIUS_M
        val lr = LANE_SEARCH_RADIUS_M
        val query = buildString {
            append("[out:json][timeout:8];(")
            for (tag in listOf("shop", "amenity", "office", "building")) {
                append("node(around:$r,$lat,$lng)[\"name\"][\"$tag\"];")
                append("way(around:$r,$lat,$lng)[\"name\"][\"$tag\"];")
            }
            append("way(around:$lr,$lat,$lng)[\"turn:lanes\"];")
            append("way(around:$lr,$lat,$lng)[\"turn:lanes:forward\"];")
            append(");out center 80;")
        }
        for (endpoint in OVERPASS_URLS) {
            val body = postOverpass(endpoint, query) ?: continue
            return try {
                val json = JSONObject(body)
                TurnPointInfo(
                    landmark = pickBestName(json, lat, lng) ?: "",
                    lanes = pickLanes(json, lat, lng, maneuver)
                )
            } catch (e: Exception) {
                Log.d(TAG, "Overpass 응답 해석 실패: ${e.message}")
                TurnPointInfo()
            }
        }
        // 모든 엔드포인트가 실패 — 잠시 쉬었다가 다시 시도한다(안내는 기존 문구로 계속).
        backoffUntil = System.currentTimeMillis() + BACKOFF_MS
        return TurnPointInfo()
    }

    private fun postOverpass(endpoint: String, query: String): String? {
        return try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                connectTimeout = 8000
                readTimeout = 10000
                doOutput = true
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write("data=$query") }
                val code = conn.responseCode
                if (code != 200) {
                    Log.d(TAG, "Overpass HTTP $code ($endpoint)")
                    return null
                }
                conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.d(TAG, "Overpass 조회 실패($endpoint): ${e.message}")
            null
        }
    }

    private fun pickBestName(json: JSONObject, lat: Double, lng: Double): String? {
        val elements = json.optJSONArray("elements") ?: return null
        data class Candidate(val name: String, val priority: Int, val distance: Double)

        val candidates = ArrayList<Candidate>()
        for (i in 0 until elements.length()) {
            val el = elements.getJSONObject(i)
            val tags = el.optJSONObject("tags") ?: continue
            val name = tags.optString("name", "").trim()
            if (name.length < 2) continue
            if (name.all { it.isDigit() }) continue
            val (elLat, elLng) = centerOf(el) ?: continue
            val dist = haversineM(lat, lng, elLat, elLng)
            val priority = when {
                tags.has("shop") -> 0
                tags.has("amenity") -> {
                    val amenity = tags.optString("amenity", "").lowercase()
                    if (amenity in setOf(
                            "bank", "pharmacy", "cafe", "fast_food", "restaurant",
                            "convenience", "hospital", "school", "university", "library", "post_office"
                        )
                    ) 0 else 1
                }
                tags.has("office") -> 2
                tags.has("building") -> 3
                else -> 4
            }
            candidates.add(Candidate(name, priority, dist))
        }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(compareBy({ it.priority }, { it.distance })).first().name
    }

    /**
     * 회전 지점에 붙은 도로의 `turn:lanes` 를 차선 목록으로 바꾼다.
     * 회전 방향과 맞지 않는 도로(교차로의 다른 길)의 값은 믿지 않고 버린다.
     */
    private fun pickLanes(json: JSONObject, lat: Double, lng: Double, maneuver: String): List<LaneInfo> {
        val elements = json.optJSONArray("elements") ?: return emptyList()
        val wanted = expectedDirections(maneuver)
        data class LaneCandidate(val lanes: List<LaneInfo>, val distance: Double)

        val candidates = ArrayList<LaneCandidate>()
        for (i in 0 until elements.length()) {
            val el = elements.getJSONObject(i)
            val tags = el.optJSONObject("tags") ?: continue
            val raw = tags.optString("turn:lanes", "")
                .ifBlank { tags.optString("turn:lanes:forward", "") }
                .trim()
            if (raw.isBlank()) continue
            val (elLat, elLng) = centerOf(el) ?: continue
            var lanes = parseTurnLanes(raw)
            if (lanes.isEmpty()) continue
            if (wanted.isNotEmpty()) {
                // 이번 회전에 쓸 수 있는 차선만 valid 로 표시한다 (안경은 진입 차선을 밝은 녹색으로 그린다).
                lanes = lanes.map { lane ->
                    lane.copy(valid = lane.directions.any { it in wanted })
                }
                if (lanes.none { it.valid }) continue
            }
            candidates.add(LaneCandidate(lanes, haversineM(lat, lng, elLat, elLng)))
        }
        if (candidates.isEmpty()) return emptyList()
        return candidates.sortedBy { it.distance }.first().lanes
    }

    /** "left|through|through;right" → 차선 3개(LaneInfo). ';' 와 ':' 모두 값 구분자로 본다. */
    internal fun parseTurnLanes(raw: String): List<LaneInfo> {
        val lanes = ArrayList<LaneInfo>()
        for (part in raw.split("|")) {
            val dirs = ArrayList<String>()
            for (token in part.split(";", ":")) {
                val d = OsrmClient.normalizeLaneDirection(token)
                if (d.isNotBlank() && d !in dirs) dirs.add(d)
            }
            if (dirs.isNotEmpty()) lanes.add(LaneInfo(dirs, true))
        }
        return lanes
    }

    /** 이번 회전에서 기대하는 방향(대각선 포함). turn:lanes 검증에 쓴다. */
    private fun expectedDirections(maneuver: String): Set<String> {
        val m = maneuver.lowercase().replace('-', '_').replace(' ', '_')
        return when {
            m.contains("uturn") -> setOf("uturn")
            m.contains("sharp_left") -> setOf("sharp_left", "left")
            m.contains("slight_left") -> setOf("slight_left", "left")
            m.contains("left") -> setOf("left", "slight_left", "sharp_left")
            m.contains("sharp_right") -> setOf("sharp_right", "right")
            m.contains("slight_right") -> setOf("slight_right", "right")
            m.contains("right") -> setOf("right", "slight_right", "sharp_right")
            // v3.6: 직진 안내 차선 조회 — 직진 가능 차선만 유효로 표시한다.
            m.contains("straight") -> setOf("straight")
            else -> emptySet()
        }
    }

    private fun centerOf(el: JSONObject): Pair<Double, Double>? {
        val center = el.optJSONObject("center")
        val lat = el.optDouble("lat", center?.optDouble("lat", Double.NaN) ?: Double.NaN)
        val lng = el.optDouble("lon", center?.optDouble("lon", Double.NaN) ?: Double.NaN)
        if (lat.isNaN() || lng.isNaN()) return null
        return lat to lng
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
