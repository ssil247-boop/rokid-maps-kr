package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy
import com.rokid.hud.shared.protocol.LaneInfo
import org.json.JSONArray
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
    val lanes: List<LaneInfo> = emptyList(),
    /** v5.7: 차선을 way 그려진 방향 기준으로 읽었을 때의 도로 진행 방위(도). 이미 진행 방위에 맞춰 정렬했으면 NaN. */
    val wayBearingDeg: Double = Double.NaN,
    /** v0.71 (SIGN-01): OSM `turn:lanes`(진행 방향 정렬) · `destination:lanes`(정렬) · `destination` 태그 */
    val turnLanesRaw: String = "",
    val destinationLanesRaw: String = "",
    val destinationTag: String = "",
    /** v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): OSM way `ref` 노선번호(예: `120`·`42`) — 없으면 빈 문자열(방패 생략) */
    val ref: String = "",
    /** v0.96 (#1): 교차로 좌표 → 랜드마크 방위(도). 좌표가 있는 시설만 채워진다(모르면 NaN). */
    val landmarkBearingDeg: Double = Double.NaN
) {
    /**
     * v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): 진출 방위 역방향(|Δ| > 90°) 랜드마크는
     * 방면·방향 안내에서 **무조건 탈락**시킨다. 방위를 모르면 그대로 쓴다(좌표가 있을 때만 탈락).
     */
    fun directionLandmark(outgoingBearingDeg: Double): String =
        if (landmark.isNotBlank() && OutgoingDirectionGuardPolicy.allowed(outgoingBearingDeg, landmarkBearingDeg)) landmark else ""

    val isEmpty: Boolean get() = landmark.isBlank() && lanes.isEmpty() &&
        turnLanesRaw.isBlank() && destinationLanesRaw.isBlank() && destinationTag.isBlank() && ref.isBlank()

    /**
     * v5.7: 차량 진행 방위에 맞춰 차선 순서를 돌려준다.
     * OSM `turn:lanes` 는 way 를 그린 방향의 좌→우다 — way 와 반대 방향으로 달리면(각도 차 ≥ 60°) 좌우를 뒤집는다.
     */
    fun lanesForHeading(headingDeg: Double?): List<LaneInfo> {
        if (lanes.isEmpty()) return lanes
        if (headingDeg == null || !headingDeg.isFinite() || wayBearingDeg.isNaN()) return lanes
        return if (TurnLandmarkClient.shouldReverseLaneOrder(wayBearingDeg, headingDeg)) lanes.reversed() else lanes
    }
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
    /** v0.98 (A1): 공용 엔드포인트·UA 단일 출처 */
    private val OVERPASS_URLS = OverpassEndpoints.ENDPOINTS
    private const val USER_AGENT = OverpassEndpoints.USER_AGENT
    private const val SEARCH_RADIUS_M = 50
    /**
     * v0.90 (#13 TURN-LANE-FETCH-THROTTLE-01): 차선(`turn:lanes`) 조회 반경 30 → 55m.
     * 교차로 정지선이 회전 지점 좌표에서 30m 넘게 떨어진 곳에서도 차선 태그를 잡는다.
     */
    private const val LANE_SEARCH_RADIUS_M = 55
    private const val MAX_PREFETCH = 8
    private const val QUERY_GAP_MS = 1800L
    /** v0.83 (LANE-PREFETCH-LATENCY-01): 첫 몇 곳은 짧은 간격으로 빠르게 채운다 */
    private const val FAST_GAP_MS = 650L
    private const val FAST_GAP_COUNT = 3
    private const val MAX_PREFETCH_STRAIGHT = 5
    /** v0.83: 공용 Overpass 백오프 — 첫 실패 15초에서 시작해 성공 시 초기화, 최대 60초 */
    private const val INITIAL_BACKOFF_MS = 15_000L
    /** 공용 Overpass 가 용량 초과(429·502·504)일 때 최대 이 시간 동안 더 호출하지 않는다. */
    private const val BACKOFF_MS = 60_000L

    @Volatile private var backoffUntil = 0L
    @Volatile private var backoffMs = INITIAL_BACKOFF_MS
    private val EMPTY = TurnPointInfo()

    /**
     * v0.86 (TURN-OSM-GATE-TTL-ENCODE-01): 캐시 유효 시간 20분 — 성공 응답만 TTL 안에서 재사용하고
     * 실패(전 엔드포인트 오류·백오프·게이트 스킵) 응답은 캐시하지 않는다(예전에는 실패한 빈 결과가 세션 내내 고정됐다).
     */
    private const val CACHE_TTL_MS = 20L * 60L * 1000L
    /**
     * v0.90 (#13): **디스크 캐시 7일** — OSM `turn:lanes`·방면·노선번호(ref)는 잘 바뀌지 않으므로
     * 앱을 다시 켜도 7일 동안은 Overpass 를 다시 묻지 않는다(데이터 출처: © OpenStreetMap contributors, ODbL).
     */
    private const val DISK_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val DISK_CACHE_FILE = "turn_lane_cache.json"
    private data class CacheEntry(val info: TurnPointInfo, val atMs: Long)
    /** 좌표키 → 성공 조회 결과(TTL 20분). 실패 응답은 넣지 않는다. */
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    /** 좌표키 → 디스크 캐시(7일). 첫 조회 때 파일에서 한 번 읽는다. */
    private val diskCache = ConcurrentHashMap<String, CacheEntry>()
    @Volatile private var diskLoaded = false
    /** 같은 좌표를 중복 조회하지 않게 대기 중인 키(단일 스레드 대기열). */
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "turn-info").apply { isDaemon = true }
    }

    private fun key(lat: Double, lon: Double): String = String.format(java.util.Locale.US, "%.4f,%.4f", lat, lon)

    /** 이미 조회된 결과(없으면 null · TTL 20분 지난 항목도 없음으로 본다). 어느 스레드에서 읽어도 된다. */
    fun cached(lat: Double, lon: Double): TurnPointInfo? {
        val k = key(lat, lon)
        val e = cache[k] ?: return null
        if (System.currentTimeMillis() - e.atMs > CACHE_TTL_MS) {
            cache.remove(k, e)
            return null
        }
        return e.info
    }

    /** v0.86: 테스트용 캐시 초기화. */
    internal fun clearCacheForTests() {
        cache.clear()
        diskCache.clear()
        inFlightKeys.clear()
        diskLoaded = false
        backoffUntil = 0L
        backoffMs = INITIAL_BACKOFF_MS
        OverpassSharedGate.clearForTests()
    }

    // ── v0.90 (#13): 디스크 캐시 7일 (© OpenStreetMap contributors, ODbL) ──────────────

    private fun diskFile(context: Context): java.io.File = java.io.File(context.filesDir, DISK_CACHE_FILE)

    @Synchronized
    private fun ensureDiskLoaded(context: Context) {
        if (diskLoaded) return
        diskLoaded = true
        try {
            val f = diskFile(context)
            if (!f.exists() || f.length() <= 0L || f.length() > 2_000_000L) return
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val k = o.optString("k", "")
                val at = o.optLong("at", 0L)
                if (k.isBlank() || at <= 0L || now - at > DISK_CACHE_TTL_MS) continue
                val lanes = ArrayList<LaneInfo>()
                val la = o.optJSONArray("lanes")
                if (la != null) {
                    for (li in 0 until la.length()) {
                        val lo = la.optJSONObject(li) ?: continue
                        val da = lo.optJSONArray("d") ?: JSONArray()
                        val dirs = ArrayList<String>()
                        for (di in 0 until da.length()) da.optString(di).takeIf { it.isNotBlank() }?.let { dirs.add(it) }
                        lanes.add(LaneInfo(dirs, lo.optBoolean("v", true)))
                    }
                }
                val info = TurnPointInfo(
                    landmark = o.optString("lm", ""),
                    lanes = lanes,
                    wayBearingDeg = o.optDouble("wb", Double.NaN),
                    turnLanesRaw = o.optString("tlr", ""),
                    destinationLanesRaw = o.optString("dlr", ""),
                    destinationTag = o.optString("dt", ""),
                    ref = o.optString("ref", ""),
                    landmarkBearingDeg = o.optDouble("lmb", Double.NaN)
                )
                diskCache[k] = CacheEntry(info, at)
            }
        } catch (e: Exception) {
            Log.d(TAG, "디스크 캐시 읽기 실패: ${e.message}")
        }
    }

    @Synchronized
    private fun saveDiskEntry(context: Context, key: String, info: TurnPointInfo, atMs: Long) {
        try {
            diskCache[key] = CacheEntry(info, atMs)
            val arr = JSONArray()
            for ((k, e) in diskCache) {
                val o = JSONObject()
                o.put("k", k)
                o.put("at", e.atMs)
                o.put("lm", e.info.landmark)
                o.put("wb", if (e.info.wayBearingDeg.isNaN()) JSONObject.NULL else e.info.wayBearingDeg)
                o.put("tlr", e.info.turnLanesRaw)
                o.put("dlr", e.info.destinationLanesRaw)
                o.put("dt", e.info.destinationTag)
                o.put("ref", e.info.ref)
                o.put("lmb", if (e.info.landmarkBearingDeg.isNaN()) JSONObject.NULL else e.info.landmarkBearingDeg)
                val la = JSONArray()
                for (lane in e.info.lanes) {
                    val lo = JSONObject()
                    lo.put("d", JSONArray(lane.directions))
                    lo.put("v", lane.valid)
                    la.put(lo)
                }
                o.put("lanes", la)
                arr.put(o)
            }
            diskFile(context).writeText(arr.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.d(TAG, "디스크 캐시 저장 실패: ${e.message}")
        }
    }

    /** v0.90 (#13): 디스크 캐시(7일)에서 꺼내 메모리 캐시에 올린다. 없으면 null. */
    private fun cachedFromDisk(context: Context, key: String): TurnPointInfo? {
        ensureDiskLoaded(context)
        val e = diskCache[key] ?: return null
        if (System.currentTimeMillis() - e.atMs > DISK_CACHE_TTL_MS) {
            diskCache.remove(key)
            return null
        }
        cache[key] = CacheEntry(e.info, System.currentTimeMillis())
        return e.info
    }

    /** v0.90 (#13): 차선 병합 — OSM `turn:lanes`(기본)의 빈 칸을 경로 API(OSRM·TMAP) 차선(보조)으로 채운다. 자리 보존. */
    fun mergeLaneAssist(primary: List<LaneInfo>, assist: List<LaneInfo>): List<LaneInfo> {
        if (primary.isEmpty()) return assist
        if (assist.isEmpty() || assist.size != primary.size) return primary
        return primary.mapIndexed { i, lane ->
            if (lane.directions.isNotEmpty()) lane
            else if (assist[i].directions.isNotEmpty()) lane.copy(directions = assist[i].directions) else lane
        }
    }

    /**
     * v0.90 (#13): **온디맨드 차선 조회 — 단일 스레드 대기열에 넣는다**(호출부가 raw Thread 를 만들지 않는다).
     * 캐시(메모리·디스크 7일)에 있으면 즉시 결과를 넘기고, 없으면 대기열에서 조회해 결과가 있을 때만 돌려준다.
     */
    fun requestLookup(
        context: Context,
        lat: Double,
        lon: Double,
        maneuver: String,
        headingDeg: Double,
        /** v0.96 (#1): 회전 뒤 진출 방위(도) — 역방향 랜드마크 후보 탈락에 쓴다. 모르면 NaN. */
        outgoingBearingDeg: Double = Double.NaN,
        onResult: (TurnPointInfo) -> Unit
    ) {
        cached(lat, lon)?.let { onResult(it); return }
        val k = key(lat, lon)
        if (cachedFromDisk(context, k)?.let { onResult(it); true } == true) return
        if (!inFlightKeys.add(k)) return
        val app = context.applicationContext
        executor.execute {
            try {
                val found = lookupBlocking(app, lat, lon, maneuver, headingDeg, outgoingBearingDeg)
                if (found != null && !found.isEmpty) onResult(found)
            } catch (e: Exception) {
                Log.d(TAG, "회전 지점 조회 실패: ${e.message}")
            } finally {
                inFlightKeys.remove(k)
            }
        }
    }

    /** v0.90 (#13): 묶음 조회 대상 한 곳 — 좌표·방향 표기·접근 방위. */
    data class BatchTarget(
        val lat: Double, val lon: Double, val maneuver: String, val headingDeg: Double,
        val outgoingBearingDeg: Double = Double.NaN
    )

    /** 회전 스텝들의 좌표를 미리 조회해 둔다(경로 계산 직후 호출). v3.6: 직진 차선 안내용 스텝도 미리 조회한다. */
    fun prefetch(context: Context, steps: List<NavigationStep>) {
        data class Target(val lat: Double, val lon: Double, val maneuver: String, val headingDeg: Double, val outgoingBearingDeg: Double)
        val all = steps.mapIndexedNotNull { i, s ->
            if (!isLaneStep(s)) return@mapIndexedNotNull null
            if (s.locationLat == 0.0 && s.locationLng == 0.0) return@mapIndexedNotNull null
            Target(s.locationLat, s.locationLng, s.maneuver, approachHeading(steps, i), outgoingBearing(steps, i))
        }.filter { cached(it.lat, it.lon) == null }
        // 회전 스텝을 먼저, 그 다음 직진 스텝을 조회한다(직진이 많아 회전 조회를 굶기지 않게).
        val turns = all.filter { isTurnManeuver(it.maneuver) }.distinctBy { it.lat to it.lon }.take(MAX_PREFETCH)
        val straights = all.filter { !isTurnManeuver(it.maneuver) }.distinctBy { it.lat to it.lon }.take(MAX_PREFETCH_STRAIGHT)
        val targets = (turns + straights).distinctBy { it.lat to it.lon }
        if (targets.isEmpty()) return
        val appContext = context.applicationContext
        executor.execute {
            // v0.90 (#13 TURN-LANE-FETCH-THROTTLE-01): 앞 회전 여러 곳은 **한 번의 Overpass 쿼리**로 묶어 조회한다
            var startIdx = 0
            if (turns.size >= 2) {
                val batch = turns.map { BatchTarget(it.lat, it.lon, it.maneuver, it.headingDeg, it.outgoingBearingDeg) }
                try {
                    if (lookupBatchBlocking(appContext, batch)) startIdx = turns.size
                } catch (e: Exception) {
                    Log.w(TAG, "prefetch 묶음 조회 실패: ${e.message}")
                }
            }
            for ((idx, t) in targets.withIndex()) {
                if (idx < startIdx) continue
                try {
                    lookupBlocking(appContext, t.lat, t.lon, t.maneuver, t.headingDeg, t.outgoingBearingDeg)
                } catch (e: Exception) {
                    Log.w(TAG, "prefetch 실패 ${key(t.lat, t.lon)}: ${e.message}")
                }
                // v0.83 (LANE-PREFETCH-LATENCY-01): 첫 3곳은 650ms 간격으로 빨리, 이후엔 1.8초 간격
                try { Thread.sleep(if (idx < FAST_GAP_COUNT) FAST_GAP_MS else QUERY_GAP_MS) } catch (_: InterruptedException) { return@execute }
            }
        }
    }

    /**
     * v0.90 (#13): 앞 회전 여러 곳을 **한 번의 Overpass 쿼리**로 조회해 각 지점의 차선·랜드마크·ref 를 캐시한다.
     * 실패하면 false(호출부가 기존 단건 조회로 폴백).
     */
    private fun lookupBatchBlocking(context: Context, targets: List<BatchTarget>): Boolean {
        if (targets.isEmpty()) return false
        if (System.currentTimeMillis() < backoffUntil) return false
        val app = context.applicationContext
        val pending = targets.filter { cached(it.lat, it.lon) == null && cachedFromDisk(app, key(it.lat, it.lon)) == null }
        if (pending.isEmpty()) return true
        val r = SEARCH_RADIUS_M
        val lr = LANE_SEARCH_RADIUS_M
        val query = buildString {
            append("[out:json][timeout:8];(")
            for (t in pending) {
                for (tag in listOf("shop", "amenity", "office", "building")) {
                    append("node(around:$r,${t.lat},${t.lon}[\"name\"][\"$tag\"];")
                    append("way(around:$r,${t.lat},${t.lon}[\"name\"][\"$tag\"];")
                }
                append("way(around:$lr,${t.lat},${t.lon}[\"turn:lanes\"];")
                append("way(around:$lr,${t.lat},${t.lon}[\"turn:lanes:forward\"];")
                append("way(around:$lr,${t.lat},${t.lon}[\"turn:lanes:backward\"];")
                append("way(around:$lr,${t.lat},${t.lon}[\"destination:lanes\"];")
                append("way(around:$lr,${t.lat},${t.lon}[\"destination\"];")
                append("way(around:$lr,${t.lat},${t.lon}[\"highway\"][\"ref\"];")
            }
            append(");out geom 80;")
        }
        for (endpoint in OVERPASS_URLS) {
            val body = postOverpass(endpoint, query) ?: continue
            try {
                val json = JSONObject(body)
                val at = System.currentTimeMillis()
                for (t in pending) {
                    val pick = pickLanes(json, t.lat, t.lon, t.maneuver, t.headingDeg)
                    val namePick = pickBestName(json, t.lat, t.lon, t.headingDeg, t.outgoingBearingDeg)
                    val info = TurnPointInfo(
                        landmark = namePick?.name ?: "",
                        lanes = pick.lanes,
                        wayBearingDeg = pick.wayBearingDeg,
                        turnLanesRaw = pick.turnLanesRaw,
                        destinationLanesRaw = pick.destinationLanesRaw,
                        destinationTag = pick.destinationTag,
                        ref = pickRoadRef(json, t.lat, t.lon, t.headingDeg),
                        landmarkBearingDeg = namePick?.bearingDeg ?: Double.NaN
                    )
                    val k = key(t.lat, t.lon)
                    cache[k] = CacheEntry(info, at)
                    if (!info.isEmpty) saveDiskEntry(app, k, info, at)
                    OverpassSharedGate.mark("turn", t.lat, t.lon)
                }
                backoffMs = INITIAL_BACKOFF_MS
                return true
            } catch (e: Exception) {
                Log.d(TAG, "Overpass 묶음 응답 해석 실패: ${e.message}")
                continue
            }
        }
        backoffUntil = System.currentTimeMillis() + backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(BACKOFF_MS)
        for (t in pending) OverpassSharedGate.revoke("turn", t.lat, t.lon)
        return false
    }

    /** v5.7: 앞 스텝 좌표 → 이 스텝 좌표 방향(접근 방위). 알 수 없으면 NaN. */
    internal fun approachHeading(steps: List<NavigationStep>, index: Int): Double {
        val cur = steps.getOrNull(index) ?: return Double.NaN
        for (j in index - 1 downTo 0) {
            val p = steps.getOrNull(j) ?: continue
            if (p.locationLat == 0.0 && p.locationLng == 0.0) continue
            if (p.locationLat == cur.locationLat && p.locationLng == cur.locationLng) continue
            return bearingDeg(p.locationLat, p.locationLng, cur.locationLat, cur.locationLng)
        }
        return Double.NaN
    }

    /**
     * v0.96 (#1): [index] 회전 지점을 **통과한 뒤 진행 방위(진출 방위)** — 같은 좌표는 건너뛰고 다음에 나오는
     * 서로 다른 스텝 좌표로 계산한다. 뒤쪽 지점이 없으면 NaN(판정 불가 → 가드 생략).
     */
    internal fun outgoingBearing(steps: List<NavigationStep>, index: Int): Double {
        val cur = steps.getOrNull(index) ?: return Double.NaN
        if (cur.locationLat == 0.0 && cur.locationLng == 0.0) return Double.NaN
        val pts = steps.map { it.locationLat to it.locationLng }
        return OutgoingDirectionGuardPolicy.outgoingBearing(pts, index)
    }

    /** v5.7: way 방향과 차량 방위가 60° 이상 어긋나면 칸 순서를 뒤집어야 한다. */
    internal fun shouldReverseLaneOrder(wayBearingDeg: Double, headingDeg: Double): Boolean {
        if (wayBearingDeg.isNaN() || !headingDeg.isFinite()) return false
        return angleDelta(wayBearingDeg.toFloat(), headingDeg.toFloat()) >= 60f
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
        maneuver: String = "",
        /** v5.7: 차량 진행 방위(도) — way 와 방향이 어긋나면 차선 순서를 뒤집고 후보 정렬에 쓴다. 모르면 NaN. */
        headingDeg: Double = Double.NaN,
        /** v0.96 (#1): 회전 뒤 진출 방위(도) — 역방향 랜드마크는 후보에서 무조건 탈락. 모르면 NaN. */
        outgoingBearingDeg: Double = Double.NaN
    ): TurnPointInfo {
        cached(lat, lon)?.let { return it }
        // v0.90 (#13): 디스크 캐시(7일)에 있으면 Overpass 를 다시 묻지 않는다
        cachedFromDisk(context, key(lat, lon))?.let { return it }
        // v0.83 (LANE-PREFETCH-LATENCY-01): 백오프 중에는 빈 결과를 캐시하지 않는다 — 잠시면 다시 조회한다.
        if (System.currentTimeMillis() < backoffUntil) return TurnPointInfo()
        // v0.86 (TURN-OSM-GATE-TTL-ENCODE-01): 공용 Overpass 게이트에 `turn` 등록 — 다른 클라이언트가 같은 격자를
        //   방금 성공 조회했으면 중복 호출을 건넌다(스킵은 캐시하지 않아 다음 조회에서 다시 시도).
        if (OverpassSharedGate.recentlyQueriedByOther("turn", lat, lon)) return TurnPointInfo()

        val keys = try { RouteApiSettings.load(context) } catch (_: Exception) { null }
        val naverBuilding = if (keys != null && keys.hasNaver) {
            naverBuildingName(lat, lon, keys.naverClientId, keys.naverClientSecret)
        } else null

        val osm = overpassInfo(lat, lon, maneuver, headingDeg, outgoingBearingDeg)
        val landmark = when {
            osm.info.landmark.isNotBlank() -> osm.info.landmark
            naverBuilding != null -> naverBuilding
            else -> ""
        }
        val info = TurnPointInfo(
            landmark, osm.info.lanes, osm.info.wayBearingDeg, osm.info.turnLanesRaw,
            osm.info.destinationLanesRaw, osm.info.destinationTag, osm.info.ref, osm.info.landmarkBearingDeg
        )
        // v0.86: OSM 조회가 성공했을 때만 캐시한다 — 실패(전 엔드포인트 오류·해석 실패)는 빈 값을 영구 캐시하지 않는다.
        if (osm.ok) {
            cache[key(lat, lon)] = CacheEntry(info, System.currentTimeMillis())
            // v0.90 (#13): 빈 결과가 아닌 성공 조회만 디스크 캐시(7일)에 남긴다
            if (!info.isEmpty) saveDiskEntry(context, key(lat, lon), info, System.currentTimeMillis())
        }
        if (!info.isEmpty) Log.i(TAG, "회전 지점 ${key(lat, lon)} → ${info.landmark} / ${info.lanes.size}차선 / ref=${info.ref}")
        return info
    }

    /** v0.83 (STRAIGHT-LANDMARK-01): 직진 스텝(출발·도착·계속 직진 제외)도 랜드마크 대상으로본다. */
    fun isStraightLaneStep(step: NavigationStep): Boolean = !isTurnStep(step) && isLaneStep(step)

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

    private data class OsmLookup(val info: TurnPointInfo, val ok: Boolean)

    private fun overpassInfo(
        lat: Double,
        lng: Double,
        maneuver: String,
        headingDeg: Double = Double.NaN,
        outgoingBearingDeg: Double = Double.NaN
    ): OsmLookup {
        if (System.currentTimeMillis() < backoffUntil) return OsmLookup(TurnPointInfo(), false)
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
            append("way(around:$lr,$lat,$lng)[\"turn:lanes:backward\"];")
            // v0.71 (SIGN-01): 방면 이정표지판용 OSM 도로 방면 태그
            append("way(around:$lr,$lat,$lng)[\"destination:lanes\"];")
            append("way(around:$lr,$lat,$lng)[\"destination\"];")
            // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 노선번호 방패용 OSM `ref` — 같은 쿼리에 병합(추가 호출 0)
            append("way(around:$lr,$lat,$lng)[\"highway\"][\"ref\"];")
            // v5.7: 중심(center) 대신 도로 geometry 를 받아 차량 위치 주변 선분 거리·방위로 고른다.
            append(");out geom 80;")
        }
        for (endpoint in OVERPASS_URLS) {
            val body = postOverpass(endpoint, query) ?: continue
            try {
                val json = JSONObject(body)
                val pick = pickLanes(json, lat, lng, maneuver, headingDeg)
                val namePick = pickBestName(json, lat, lng, headingDeg, outgoingBearingDeg)
                val info = TurnPointInfo(
                    landmark = namePick?.name ?: "",
                    lanes = pick.lanes,
                    wayBearingDeg = pick.wayBearingDeg,
                    turnLanesRaw = pick.turnLanesRaw,
                    destinationLanesRaw = pick.destinationLanesRaw,
                    destinationTag = pick.destinationTag,
                    ref = pickRoadRef(json, lat, lng, headingDeg),
                    landmarkBearingDeg = namePick?.bearingDeg ?: Double.NaN
                )
                backoffMs = INITIAL_BACKOFF_MS // v0.83: 성공하면 백오프 초기화
                OverpassSharedGate.mark("turn", lat, lng) // v0.86: 성공 후에만 게이트 기록
                return OsmLookup(info, true)
            } catch (e: Exception) {
                Log.d(TAG, "Overpass 응답 해석 실패: ${e.message}")
                continue // 해석 실패는 다음 미러로 시도(실패를 성공으로 캐시하지 않는다)
            }
        }
        // 모든 엔드포인트가 실패 — 잠시 쉬었다가 다시 시도한다(안내는 기존 문구로 계속).
        // v0.83: 첫 실패 15초 → 성공하면 초기화, 연속 실패하면 2배씩 늘려 최대 60초
        backoffUntil = System.currentTimeMillis() + backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(BACKOFF_MS)
        OverpassSharedGate.revoke("turn", lat, lng) // v0.86: 실패한 호출은 기록 철회
        return OsmLookup(TurnPointInfo(), false)
    }

    /**
     * v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 회전 지점 주변 `highway` way 중 차량 위치·진행 방향에 가장 맞는
     * way 의 `ref`(노선번호)를 고른다. 없으면 빈 문자열(방패 생략 — 지어내지 않는다).
     */
    private fun pickRoadRef(json: JSONObject, lat: Double, lng: Double, headingDeg: Double = Double.NaN): String {
        val elements = json.optJSONArray("elements") ?: return ""
        data class RefCandidate(val ref: String, val score: Double)
        val candidates = ArrayList<RefCandidate>()
        for (i in 0 until elements.length()) {
            val el = elements.getJSONObject(i)
            val tags = el.optJSONObject("tags") ?: continue
            if (tags.optString("highway", "").isBlank()) continue
            val raw = tags.optString("ref", "").trim()
            if (raw.isBlank()) continue
            // `120;42` 처럼 여러 노선이 함께 적힌 ref 는 첫 노선만 방패에 쓴다(길이 제한).
            val ref = raw.split(';').firstOrNull()?.trim().orEmpty().take(8)
            if (ref.isBlank()) continue
            val geometry = geometryOf(el)
            val (segDist, segBearing) = if (geometry.size >= 2) {
                nearestOnGeometry(lat, lng, geometry)
            } else {
                val (elLat, elLng) = centerOf(el) ?: continue
                haversineM(lat, lng, elLat, elLng) to Double.NaN
            }
            val score = segDist + headingPenalty(segBearing, if (headingDeg.isFinite()) headingDeg else null)
            candidates.add(RefCandidate(ref, score))
        }
        return candidates.minByOrNull { it.score }?.ref.orEmpty()
    }

    private fun postOverpass(endpoint: String, query: String): String? {
        return try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                connectTimeout = OverpassEndpoints.CONNECT_TIMEOUT_MS
                readTimeout = OverpassEndpoints.READ_TIMEOUT_MS
                doOutput = true
            }
            try {
                // v0.86 (TURN-OSM-GATE-TTL-ENCODE-01): 폼 본문 URL 인코딩 — `&`·`+`·공백이 섞여도 깨지지 않게
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write("data=$encoded") }
                val code = conn.responseCode
                if (code != 200) {
                    Log.d(TAG, "Overpass HTTP $code ($endpoint)")
                    OverpassEndpoints.recordFailure(endpoint, code, conn.getHeaderField("Retry-After"))
                    return null
                }
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                if (!OverpassEndpoints.isUsableBody(text)) return null
                OverpassEndpoints.recordSuccess(endpoint)
                text
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.d(TAG, "Overpass 조회 실패($endpoint): ${e.message}")
            null
        }
    }

    /** v0.96 (#1): 고른 랜드마크 이름과 교차로 → 랜드마크 방위(도). */
    internal data class NamePick(val name: String, val bearingDeg: Double)

    private fun pickBestName(
        json: JSONObject,
        lat: Double,
        lng: Double,
        headingDeg: Double = Double.NaN,
        outgoingBearingDeg: Double = Double.NaN
    ): NamePick? {
        val elements = json.optJSONArray("elements") ?: return null
        // v0.83 (LANDMARK-DIRECTION-GUARD-01): 진행 방향 뒤편(각도 > 90°) 상점이 가깝다는 이유로 선택되던 것을 막는다
        // v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): **진출 방위(outgoing) 역방향(|Δ| > 90°) 후보는 무조건 탈락**시킨다.
        //   계양구청 사거리에서 계양구청 반대 방향으로 회전할 때 교차로 옆 계양구청이 "계양구청 방면"으로 안내되던 오류.
        data class Candidate(val name: String, val priority: Int, val distance: Double, val behind: Boolean, val bearing: Double)

        val candidates = ArrayList<Candidate>()
        for (i in 0 until elements.length()) {
            val el = elements.getJSONObject(i)
            val tags = el.optJSONObject("tags") ?: continue
            val name = tags.optString("name", "").trim()
            if (name.length < 2) continue
            if (name.all { it.isDigit() }) continue
            val (elLat, elLng) = centerOf(el) ?: continue
            val dist = haversineM(lat, lng, elLat, elLng)
            val bearing = bearingDeg(lat, lng, elLat, elLng).toFloat().toDouble()
            // v0.96 (#1): 좌표가 있는 시설이 진출 방향의 역방향(|Δ| > 90°)이면 후보에서 무조건 탈락
            if (!OutgoingDirectionGuardPolicy.allowed(outgoingBearingDeg, bearing)) continue
            val behind = headingDeg.isFinite() && angleDelta(bearing.toFloat(), headingDeg.toFloat()) > 90f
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
            candidates.add(Candidate(name, priority, dist, behind, bearing))
        }
        if (candidates.isEmpty()) return null
        // 진행 방향 앞쪽 후보를 먼저 고르고, 앞쪽이 없으면 뒤쪽 후보로 폴백한다(지어내지 않음).
        // v0.96 (#1): 진출 방위와 정면으로 맞는(|Δ| ≤ 45°) 후보를 먼저 쓴다 — 옆·뒤쪽 시설보다 진행 방면 시설이 방면명답다.
        val sorted = candidates.sortedWith(
            compareBy<Candidate>(
                { c ->
                    val d = OutgoingDirectionGuardPolicy.angleDeltaDeg(outgoingBearingDeg, c.bearing)
                    if (d.isFinite() && d > 45.0) 1 else 0
                },
                { it.behind }, { it.priority }, { it.distance }
            )
        )
        val best = sorted.first()
        return NamePick(best.name, best.bearing)
    }

    private data class LanePick(
        val lanes: List<LaneInfo> = emptyList(),
        val wayBearingDeg: Double = Double.NaN,
        val turnLanesRaw: String = "",
        val destinationLanesRaw: String = "",
        val destinationTag: String = ""
    )

    /**
     * 회전 지점에 붙은 도로의 `turn:lanes` 를 차선 목록으로 바꾼다.
     *
     * v5.7 수정:
     *  - 후보 정렬: way 중심 거리가 아니라 **차량 위치 주변 선분 거리 + 진행 방위 정렬** 점수.
     *  - way 진행 방향이 차량 방위와 60° 이상 어긋나면 `turn:lanes:backward` 를 우선 쓰거나 칸 순서를 뒤집는다.
     *  - `valid` 는 항상 true — 방향 판정은 [com.rokid.hud.shared.guide.LaneGuidePolicy.laneCells] 가 한다.
     */
    private fun pickLanes(
        json: JSONObject,
        lat: Double,
        lng: Double,
        maneuver: String,
        headingDeg: Double = Double.NaN
    ): LanePick {
        val elements = json.optJSONArray("elements") ?: return LanePick()
        val wanted = expectedDirections(maneuver)
        data class Candidate(
            val lanes: List<LaneInfo>,
            val score: Double,
            val wayBearingDeg: Double,
            val turnLanesRaw: String = "",
            val destinationLanesRaw: String = "",
            val destinationTag: String = ""
        )

        val candidates = ArrayList<Candidate>()
        for (i in 0 until elements.length()) {
            val el = elements.getJSONObject(i)
            val tags = el.optJSONObject("tags") ?: continue
            val forwardRaw = tags.optString("turn:lanes", "").ifBlank { tags.optString("turn:lanes:forward", "") }.trim()
            val backwardRaw = tags.optString("turn:lanes:backward", "").trim()
            if (forwardRaw.isBlank() && backwardRaw.isBlank()) continue
            val geometry = geometryOf(el)
            val (segDist, segBearing) = if (geometry.size >= 2) {
                nearestOnGeometry(lat, lng, geometry)
            } else {
                val (elLat, elLng) = centerOf(el) ?: continue
                haversineM(lat, lng, elLat, elLng) to Double.NaN
            }
            // v0.70 (LA-09): 조회 시점 진행 방위로 좌우를 정렬해 캐시하지 않는다 —
            //   **way 가 그려진 방향 기준 차선 + wayBearingDeg** 를 저장하고 읽을 때 lanesForHeading 으로 정렬한다.
            //   (같은 교차로를 반대 방향으로 다시 지날 때 좌우가 뒤집힌 캐시가 재사용되던 문제)
            val reverse = headingDeg.isFinite() && !segBearing.isNaN() &&
                shouldReverseLaneOrder(segBearing, headingDeg)
            var lanes: List<LaneInfo>
            var orientedDeg: Double
            if (reverse) {
                lanes = if (backwardRaw.isNotBlank()) parseTurnLanes(backwardRaw)
                    else parseTurnLanes(forwardRaw).reversed()
                orientedDeg = if (segBearing.isNaN()) Double.NaN else ((segBearing + 180.0) % 360.0)
            } else {
                // way 진행 방향 태그가 없고 반대 방향 태그만 있는 way 는 건너뛴다(반대 방향 태그 왜곡 방지)
                if (forwardRaw.isBlank()) continue
                lanes = parseTurnLanes(forwardRaw)
                orientedDeg = segBearing
            }
            if (lanes.isEmpty()) continue
            // v5.7: valid 는 항상 true — 방향 판정은 LaneGuidePolicy.laneCells 가 한다.
            lanes = lanes.map { it.copy(valid = true) }
            val directionPenalty = if (wanted.isEmpty()) 0.0 else if (lanes.any { lane ->
                    lane.directions.any { it in wanted }
                }) 0.0 else 35.0
            val score = segDist + headingPenalty(segBearing, if (headingDeg.isFinite()) headingDeg else null) + directionPenalty
            // v0.71 (SIGN-01): 방면 태그도 진행 방향에 맞춰 정렬해 함께 싣는다
            val destFwd = tags.optString("destination:lanes", "").ifBlank { tags.optString("destination:lanes:forward", "") }.trim()
            val destBwd = tags.optString("destination:lanes:backward", "").trim()
            val destTag = tags.optString("destination", "").ifBlank { tags.optString("destination:forward", "") }.trim()
            val destLanes = if (reverse) {
                if (destBwd.isNotBlank()) destBwd else destFwd.split('|').reversed().joinToString("|")
            } else destFwd
            val turnRawAligned = if (reverse) {
                if (backwardRaw.isNotBlank()) backwardRaw else forwardRaw.split('|').reversed().joinToString("|")
            } else forwardRaw
            candidates.add(Candidate(lanes, score, orientedDeg, turnRawAligned, destLanes, destTag))
        }
        if (candidates.isEmpty()) return LanePick()
        val best = candidates.minByOrNull { it.score } ?: return LanePick()
        return LanePick(best.lanes, best.wayBearingDeg, best.turnLanesRaw, best.destinationLanesRaw, best.destinationTag)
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
            // v5.7: 빈 칸(`a||b|c`)을 버리지 않고 그대로 한 칸으로 유지한다 — 뒤 칸 번호가 밀리지 않게.
            lanes.add(LaneInfo(dirs, true))
        }
        // 칸이 모두 비어 있으면 차선 정보 없음으로 본다.
        if (lanes.all { it.directions.isEmpty() }) return emptyList()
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
        if (!lat.isNaN() && !lng.isNaN()) return lat to lng
        // v5.7: `out geom` 응답은 way 에 geometry 만 있다 — 그 가운데 점을 중심으로 본다.
        val g = geometryOf(el)
        if (g.isEmpty()) return null
        return g[g.size / 2]
    }

    /** v5.7: Overpass way geometry → (lat,lng) 목록. */
    private fun geometryOf(el: JSONObject): List<Pair<Double, Double>> {
        val arr = el.optJSONArray("geometry") ?: return emptyList()
        val out = ArrayList<Pair<Double, Double>>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val pLat = p.optDouble("lat", Double.NaN)
            val pLng = p.optDouble("lon", Double.NaN)
            if (!pLat.isNaN() && !pLng.isNaN()) out.add(pLat to pLng)
        }
        return out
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
