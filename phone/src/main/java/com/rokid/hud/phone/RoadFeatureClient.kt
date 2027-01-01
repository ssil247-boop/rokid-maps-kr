package com.rokid.hud.phone

import android.util.Log
import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * v2.28: 주변 **도로 구조물** 조회 — 지하차도(터널·layer 음수)와 고속도로 진입 램프(`motorway_link`).
 *
 * 사용자가 지적한 실제 구간:
 *  - 서인천IC(경인고속도로)처럼 **고속도로 입구와 일반도로 옆길이 나란히** 있는 곳
 *  - 지하차도 입구에서 **지하차도와 옆길(측도)이 나란히** 갈라지는 곳
 *
 * TMAP 경로 응답의 `turnType`·`facilityType` 만으로는 "경로가 옆길로 갈 때 옆에 지하차도/램프가 있는지"를
 * 알 수 없어, **OSM(합법 공개 데이터) Overpass API** 로 현재 위치 주변 구조물을 확인한다.
 * (비공식 크롤링이 아니라 OSM 공개 API 를 그대로 쓰고, 결과는 격자 캐시에 담아 호출을 줄인다.)
 *
 * - 캐시: 약 700m 격자, 20분 TTL — 같은 곳을 지나가는 동안에는 다시 묻지 않는다.
 * - 조회는 백그라운드 1개 스레드에서만 하고, 실패하면 기존 캐시 값을 그대로 쓴다.
 */
data class RoadFeature(
    /** 주변 지하차도(지하 구간)까지 거리(m) — 없으면 -1 */
    val underpassDistM: Double = -1.0,
    /** 지하차도 이름(예: `문학지하차도`) — 모르면 빈 문자열 */
    val underpassName: String = "",
    /** 지하차도 쪽 방위(도) — 옆길 좌/우 판정용. 모르면 -1 */
    val underpassBearingDeg: Double = -1.0,
    /** 가장 가까운 지하차도 지점 좌표 — 없으면 0 */
    val underpassLat: Double = 0.0,
    val underpassLng: Double = 0.0,
    /**
     * v0.81 (UNDERPASS-DIRECTION-GUARD-01): 지하차도 way 의 두 끝 포털 좌표(진입로)와 oneway 여부.
     *  차량이 구간 가운데 옆에 있거나 반대편 진입로일 때 오안내하지 않게 [com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy] 가 쓴다.
     *  포털을 모르면(형상 없음) 0 — 기존 동작 폴백.
     */
    val underpassPortal1Lat: Double = 0.0,
    val underpassPortal1Lng: Double = 0.0,
    val underpassPortal2Lat: Double = 0.0,
    val underpassPortal2Lng: Double = 0.0,
    val underpassOneway: Boolean = false,
    /**
     * v0.82 (#6): OSM 지하차도 후보 전부(쌍굴 oneway 등) — 진행 방향이 맞는 후보를 골라 안내한다.
     * 비어 있으면 위의 단일 필드(최단 후보)로 폴백.
     */
    val underpassCandidates: List<com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.Candidate> = emptyList(),
    /** 주변 고속도로 진입 램프(`highway=motorway_link`)까지 거리(m) — 없으면 -1 */
    val rampDistM: Double = -1.0,
    /** v0.82 (#9): 가장 가까운 램프 지점 좌표·램프 way 진행 방향(도)·oneway 여부 — 앞쪽/반대 램프 판정용 */
    val rampLat: Double = 0.0,
    val rampLng: Double = 0.0,
    val rampDirDeg: Double = -1.0,
    val rampOneway: Boolean = false,
    /** 주변 고속도로 이름(예: `경인고속도로`) — 모르면 빈 문자열 */
    val motorwayName: String = "",
    /** v0.83 (OSM-BRIDGE-OVERPASS-LINK-01): 주변 교량(bridge=yes) 까지 거리(m) — 없으면 -1 */
    val bridgeDistM: Double = -1.0,
    val bridgeName: String = "",
    val bridgeLat: Double = 0.0,
    val bridgeLng: Double = 0.0,
    /** v0.83: 주변 고가도로(양수 layer) 까지 거리(m) — 없으면 -1 */
    val overpassDistM: Double = -1.0,
    val overpassName: String = "",
    val overpassLat: Double = 0.0,
    val overpassLng: Double = 0.0,
    /** v0.90 (W-02): 교량 way 진행 방향(도) — 진행 방향 정렬 판정용. 모르면 -1 */
    val bridgeBearingDeg: Double = -1.0,
    /**
     * v0.90 (W-02 ROAD-TUNNEL-VS-UNDERPASS-01): **도로터널**(OSM `tunnel=yes` 도로 way) — 예전에는 지하차도로
     * 오분류됐다. 지하차도(음수 layer 만 있는 짧은 지하 구간)와 분리해 터널로 판정하고 이름을 보존한다.
     */
    val tunnelDistM: Double = -1.0,
    val tunnelName: String = "",
    /** 터널 way 진행 방향(도) — 차량 진행 방향과 정렬(≤20°)이면 진입으로 본다. 모르면 -1 */
    val tunnelBearingDeg: Double = -1.0,
    val tunnelLat: Double = 0.0,
    val tunnelLng: Double = 0.0,
    /** 조회 시각(ms) */
    val fetchedAtMs: Long = 0L
) {
    val hasUnderpass: Boolean get() = underpassDistM >= 0.0
    val hasRamp: Boolean get() = rampDistM >= 0.0
    val hasBridge: Boolean get() = bridgeDistM >= 0.0
    val hasOverpass: Boolean get() = overpassDistM >= 0.0
    val hasTunnel: Boolean get() = tunnelDistM >= 0.0
}

object RoadFeatureClient {

    private const val TAG = "RoadFeatureClient"

    /** 캐시 격자 크기(도) — 약 500m (v0.83: 700m → 500m, 첫 구간 지연 완화) */
    private const val GRID_DEG = 0.0045
    /** 캐시 유효 시간(ms) */
    private const val TTL_MS = 20L * 60L * 1000L
    /** 조회 최소 간격(ms) — GPS 가 1초마다 들어와도 이보다 자주 묻지 않는다 (v0.83: 20초 → 6초) */
    private const val MIN_INTERVAL_MS = 6_000L
    /** v0.83 (ROAD-FEATURE-CACHE-WARM-01): 경로 선조회 간격(ms) — 공용 Overpass 예의 */
    private const val PREFETCH_GAP_MS = 700L
    /** 지하차도·램프를 찾는 반경(m) — 옆길 판정은 이 안에서만 */
    private const val SEARCH_RADIUS_M = 260

    /** v0.83: 램프로 보는 도로 종류 — 고속 램프 + 자동차전용·국도 램프 */
    private val RAMP_HIGHWAYS = setOf("motorway_link", "trunk_link", "primary_link")
    /** v0.83: 본선 이름을 쓰는 간선 — 고속도로·자동차전용도로 */
    private val TRUNK_HIGHWAYS = setOf("motorway", "trunk")

    /** v0.98 (A1): 공용 UA·엔드포인트 단일 출처 */
    private val USER_AGENT = OverpassEndpoints.USER_AGENT

    private val ENDPOINTS = OverpassEndpoints.ENDPOINTS

    // v0.83 (ROAD-FEATURE-CACHE-CONCURRENCY-01): HashMap → ConcurrentHashMap, TTL(20분) 만료 정리
    private val cache = ConcurrentHashMap<String, RoadFeature>()
    private val inFlight = AtomicBoolean(false)
    private var lastRequestAtMs = 0L
    private var backoffUntilMs = 0L
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "road-feature").apply { isDaemon = true }
    }

    /**
     * v0.83 (ROAD-FEATURE-CACHE-WARM-01): 경로를 받자마자 앞쪽 격자 몇 곳을 미리 조회해둔다 —
     * 첫 구간에서 OSM 구조물 캐시가 비어 지하차도·고가·교량 안내가 늦어지는 것을 줄인다.
     */
    fun prefetchAlong(points: List<Waypoint>, maxCells: Int = 6) {
        if (points.size < 2) return
        val keys = LinkedHashSet<String>()
        val cells = ArrayList<Pair<Double, Double>>()
        var lastLat = points[0].latitude; var lastLng = points[0].longitude
        for (p in points) {
            if (cells.size >= maxCells) break
            if (cells.isNotEmpty() && haversineM(lastLat, lastLng, p.latitude, p.longitude) < 350.0) continue
            lastLat = p.latitude; lastLng = p.longitude
            if (cached(p.latitude, p.longitude) != null) continue
            if (!keys.add(keyOf(p.latitude, p.longitude))) continue
            cells.add(p.latitude to p.longitude)
        }
        if (cells.isEmpty()) return
        executor.execute {
            for ((la, ln) in cells) {
                try {
                    // v0.84 (OVERPASS-GATE-REWORK-01): 선조회도 공유 게이트를 통과한다 — 다른 클라이언트가 방금 성공 조회한 격자는 건넌다
                    if (cached(la, ln) == null && !OverpassSharedGate.recentlyQueriedByOther("road", la, ln)) {
                        val feature = fetch(la, ln)
                        if (feature != null) {
                            cache[keyOf(la, ln)] = feature
                            OverpassSharedGate.mark("road", la, ln)
                        } else {
                            OverpassSharedGate.revoke("road", la, ln)
                        }
                    }
                } catch (e: Exception) {
                    OverpassSharedGate.revoke("road", la, ln)
                    Log.d(TAG, "경로 선조회 실패: ${e.message}")
                }
                try { Thread.sleep(PREFETCH_GAP_MS) } catch (_: InterruptedException) { return@execute }
            }
        }
    }

    /** 캐시된 값(없으면 null) — 이 값만 동기적으로 읽어 안내에 쓴다. */
    fun cached(lat: Double, lng: Double): RoadFeature? {
        val key = keyOf(lat, lng)
        val f = cache[key] ?: return null
        val now = System.currentTimeMillis()
        if (now - f.fetchedAtMs > TTL_MS) {
            cache.remove(key, f)
            return null
        }
        return f
    }

    /** v0.83: TTL 이 지난 캐시 항목을 정리한다. */
    private fun purgeExpired(now: Long = System.currentTimeMillis()) {
        cache.entries.removeIf { now - it.value.fetchedAtMs > TTL_MS }
    }

    /**
     * 주변 구조물을 (필요하면) 백그라운드로 다시 조회한다.
     * 화면·음성은 [cached] 값만 쓰므로 네트워크가 늦어도 안내가 멈추지 않는다.
     */
    fun refresh(lat: Double, lng: Double) {
        if (lat == 0.0 && lng == 0.0) return
        val now = System.currentTimeMillis()
        purgeExpired(now)
        if (now < backoffUntilMs) return
        if (now - lastRequestAtMs < MIN_INTERVAL_MS) return
        cached(lat, lng)?.let { return } // 이 격자는 이미 최신
        // v0.83 (OVERPASS-QUERY-MERGE-OPT-01): 제한속도 클라이언트가 방금 같은 격자를 조회했으면 중복 호출을 건넌다
        if (OverpassSharedGate.recentlyQueriedByOther("road", lat, lng, now)) return
        if (!inFlight.compareAndSet(false, true)) return
        lastRequestAtMs = now
        executor.execute {
            try {
                val feature = fetch(lat, lng)
                if (feature != null) {
                    cache[keyOf(lat, lng)] = feature
                    // v0.84 (OVERPASS-GATE-REWORK-01): 성공한 뒤에만 mark — 실패한 호출은 철회하고 재시도 가능하게 둔다
                    OverpassSharedGate.mark("road", lat, lng)
                } else {
                    OverpassSharedGate.revoke("road", lat, lng)
                }
            } catch (e: Exception) {
                OverpassSharedGate.revoke("road", lat, lng)
                Log.d(TAG, "주변 도로 구조물 조회 실패: ${e.message}")
                backoffUntilMs = System.currentTimeMillis() + 60_000L
            } finally {
                inFlight.set(false)
            }
        }
    }

    /** 테스트·진단용 — 캐시를 비운다. */
    fun clearCache() {
        cache.clear()
    }

    /** 테스트용 — 조회 결과를 직접 넣는다. */
    fun putForTest(lat: Double, lng: Double, feature: RoadFeature) {
        cache[keyOf(lat, lng)] = feature
    }

    private fun keyOf(lat: Double, lng: Double): String {
        val gLat = Math.round(lat / GRID_DEG)
        val gLng = Math.round(lng / GRID_DEG)
        return "$gLat:$gLng"
    }

    private fun fetch(lat: Double, lng: Double): RoadFeature? {
        val r = SEARCH_RADIUS_M
        // v0.81 (UNDERPASS-DIRECTION-GUARD-01): `center` 대신 `geom` — 지하차도 way 의 포털(양 끝)과 형상으로 방향을 판정한다
        // v0.82 (#10 OSM-TUNNEL-HIGHWAY-FILTER-01): 지하차도·음수 layer 조회에 도로(`highway`) 필터를 붙여
        //   철도·지하철(railway)·보행자 지하도(footway)·지하주차장 램프·culvert 가 지하차도로 채택되지 않게 한다.
        val query = "[out:json][timeout:8];(" +
            "way(around:$r,$lat,$lng)[\"tunnel\"][\"highway\"];" +
            "way(around:$r,$lat,$lng)[\"layer\"~\"^-\"][\"highway\"];" +
            "way(around:$r,$lat,$lng)[\"highway\"~\"^(motorway_link|motorway)$\"];" +
            // v0.83 (OSM-BRIDGE-OVERPASS-LINK-01): 대교·교량(bridge=yes), 양수 layer(고가·지상 위),
            //   자동차전용·국도 램프(trunk_link·primary_link·trunk) 추가.
            "way(around:$r,$lat,$lng)[\"bridge\"][\"highway\"];" +
            "way(around:$r,$lat,$lng)[\"layer\"~\"^[1-9]\"][\"highway\"];" +
            "way(around:$r,$lat,$lng)[\"highway\"~\"^(trunk_link|primary_link|trunk)$\"];" +
            ");out tags geom 60;"
        for (endpoint in ENDPOINTS) {
            if (OverpassEndpoints.isBackedOff(endpoint)) continue
            val body = post(endpoint, query) ?: continue
            return parse(body, lat, lng)
        }
        return null
    }

    private fun post(endpoint: String, query: String): String? {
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
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write("data=$query") }
                val code = conn.responseCode
                if (code != 200) {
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
            Log.d(TAG, "Overpass 실패($endpoint): ${e.message}")
            null
        }
    }

    /**
     * Overpass 응답 → [RoadFeature].
     * 지하차도는 `tunnel` 태그나 음수 `layer`(지하)를 가진 way, 램프는 `highway=motorway_link` way 다.
     * `motorway` 본선은 이름만 참고한다(램프가 없어도 고속도로 이름을 보여 주기 위해).
     */
    internal fun parse(body: String, lat: Double, lng: Double): RoadFeature {
        val json = JSONObject(body)
        val elements = json.optJSONArray("elements") ?: return RoadFeature(fetchedAtMs = System.currentTimeMillis())
        var bestUnderDist = Double.MAX_VALUE
        var bestUnderName = ""
        var bestUnderLat = 0.0
        var bestUnderLng = 0.0
        var bestP1Lat = 0.0
        var bestP1Lng = 0.0
        var bestP2Lat = 0.0
        var bestP2Lng = 0.0
        var bestOneway = false
        var bestRampDist = Double.MAX_VALUE
        var bestRampLat = 0.0
        var bestRampLng = 0.0
        var bestRampDir = -1.0
        var bestRampOneway = false
        var motorwayName = ""
        // v0.83 (OSM-BRIDGE-OVERPASS-LINK-01): 교량·고가 후보
        var bestBridgeDist = Double.MAX_VALUE
        var bestBridgeName = ""
        var bestBridgeLat = 0.0
        var bestBridgeLng = 0.0
        var bestOverDist = Double.MAX_VALUE
        var bestOverName = ""
        var bestOverLat = 0.0
        var bestOverLng = 0.0
        var bestBridgeDir = -1.0
        // v0.90 (W-02): 도로터널(OSM tunnel=yes) 후보 — 지하차도와 분리한다
        var bestTunnelDist = Double.MAX_VALUE
        var bestTunnelName = ""
        var bestTunnelLat = 0.0
        var bestTunnelLng = 0.0
        var bestTunnelDir = -1.0
        val underpassCandidates = ArrayList<com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.Candidate>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val bulk = tunnelShape(el, lat, lng)
            val elLat = bulk?.nearLat ?: centerOf(el)?.first ?: continue
            val elLng = bulk?.nearLng ?: centerOf(el)?.second ?: continue
            val d = if (bulk != null) bulk.nearDistM else haversineM(lat, lng, elLat, elLng)
            val name = tags.optString("name", "").trim()
            val layerRaw = tags.optString("layer", "").trim()
            val tunnelRaw = tags.optString("tunnel", "").trim().lowercase()
            val tunnelTagged = tunnelRaw.isNotEmpty() && tunnelRaw != "no"
            val isTunnel = tunnelTagged || layerRaw.startsWith("-")
            val highway = tags.optString("highway", "").lowercase()
            // v0.82 (#10): 지하차도로 보지 않는 도로 종류·터널 분류 — 철도·지하철·보행자 지하도·주차장 램프·culvert 배제
            val nonRoadHighway = highway.isEmpty() || highway in setOf(
                "footway", "pedestrian", "cycleway", "steps", "path", "service", "corridor", "platform",
                "construction", "proposed", "bridleway", "track"
            )
            val isRailway = tags.has("railway") && highway.isEmpty()
            val excludedTunnel = tunnelRaw == "building_passage" || tunnelRaw == "culvert" || tunnelRaw == "no" && !layerRaw.startsWith("-")
            // v0.90 (W-02): OSM `tunnel=yes` 도로 way 는 **도로터널** — 지하차도 옆길 후보로 넣지 않는다.
            //   단 OSM 은 지하차도(예: `장제로` layer=-1, tunnel=yes)도 tunnel 태그로 적으므로,
            //   이름이 `~터널` 이거나 고속·간선(motorway/trunk/primary)일 때만 도로터널로 본다.
            //   `문학지하차도`·도로명(`장제로`) 같은 지하차도 way 는 기존처럼 underpass 후보로 남긴다.
            val nameLooksTunnel = name.contains("터널")
            val isRoadTunnel = tunnelTagged && !excludedTunnel && !nonRoadHighway && !isRailway &&
                (nameLooksTunnel || highway in setOf("motorway", "trunk", "primary"))
            if (isRoadTunnel) {
                var cDir = -1.0
                if (bulk != null && bulk.spanM >= 5.0) {
                    val owRaw = tags.optString("oneway", "").trim().lowercase()
                    cDir = if (owRaw == "-1") bearingDeg(bulk.p2Lat, bulk.p2Lng, bulk.p1Lat, bulk.p1Lng)
                    else bearingDeg(bulk.p1Lat, bulk.p1Lng, bulk.p2Lat, bulk.p2Lng)
                }
                if (d < bestTunnelDist) {
                    bestTunnelDist = d
                    bestTunnelName = name
                    bestTunnelLat = elLat
                    bestTunnelLng = elLng
                    bestTunnelDir = cDir
                }
            }
            if (isTunnel && !isRoadTunnel && !nonRoadHighway && !isRailway && !excludedTunnel) {
                // 지하 구간 이름이 없으면 `지하차도`로 부른다 — 이름이 있는 way를 우선한다.
                var cName = name
                var cP1Lat = 0.0; var cP1Lng = 0.0; var cP2Lat = 0.0; var cP2Lng = 0.0; var cOneway = false
                if (bulk != null && bulk.spanM >= 5.0) {
                    var aLat = bulk.p1Lat; var aLng = bulk.p1Lng
                    var bLat = bulk.p2Lat; var bLng = bulk.p2Lng
                    val owRaw = tags.optString("oneway", "").trim().lowercase()
                    val ow = owRaw == "yes" || owRaw == "true" || owRaw == "1"
                    // oneway=-1 은 way 진행 방향이 반대 — 두 끝을 바꿔 방향을 맞춘다
                    if (owRaw == "-1") { val t = aLat; aLat = bLat; bLat = t; val t2 = aLng; aLng = bLng; bLng = t2 }
                    cP1Lat = aLat; cP1Lng = aLng; cP2Lat = bLat; cP2Lng = bLng
                    cOneway = ow || owRaw == "-1"
                }
                underpassCandidates.add(
                    com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.Candidate(
                        name = cName, nearLat = elLat, nearLng = elLng, distM = d,
                        bearingDeg = bearingDeg(lat, lng, elLat, elLng),
                        p1Lat = cP1Lat, p1Lng = cP1Lng, p2Lat = cP2Lat, p2Lng = cP2Lng, oneway = cOneway
                    )
                )
                if (d < bestUnderDist - 1.0 || (d < bestUnderDist && name.isNotBlank() && bestUnderName.isBlank())) {
                    bestUnderDist = d
                    bestUnderName = name
                    bestUnderLat = elLat
                    bestUnderLng = elLng
                    bestP1Lat = cP1Lat; bestP1Lng = cP1Lng; bestP2Lat = cP2Lat; bestP2Lng = cP2Lng
                    bestOneway = cOneway
                }
            }
            val isBridge = tags.optString("bridge", "").trim().lowercase().let { it.isNotEmpty() && it != "no" }
            val isElevated = layerRaw.toIntOrNull()?.let { it > 0 } == true
            if (isBridge && !isRailway && !nonRoadHighway && d < bestBridgeDist) {
                bestBridgeDist = d
                bestBridgeName = name
                bestBridgeLat = elLat
                bestBridgeLng = elLng
                bestBridgeDir = if (bulk != null && bulk.spanM >= 5.0) {
                    val owRaw = tags.optString("oneway", "").trim().lowercase()
                    if (owRaw == "-1") bearingDeg(bulk.p2Lat, bulk.p2Lng, bulk.p1Lat, bulk.p1Lng)
                    else bearingDeg(bulk.p1Lat, bulk.p1Lng, bulk.p2Lat, bulk.p2Lng)
                } else -1.0
            } else if (isElevated && !isBridge && !isRailway && !nonRoadHighway && d < bestOverDist) {
                bestOverDist = d
                bestOverName = name
                bestOverLat = elLat
                bestOverLng = elLng
            }
            if (highway in RAMP_HIGHWAYS && d < bestRampDist) {
                bestRampDist = d
                bestRampLat = elLat
                bestRampLng = elLng
                // 램프 way 진행 방향(포털1→2) — oneway 램프가 진행 방향과 반대인지 판정에 쓴다
                if (bulk != null && bulk.spanM >= 5.0) {
                    val owRaw = tags.optString("oneway", "").trim().lowercase()
                    val aLat = bulk.p1Lat; val aLng = bulk.p1Lng; val bLat = bulk.p2Lat; val bLng = bulk.p2Lng
                    bestRampDir = if (owRaw == "-1") bearingDeg(bLat, bLng, aLat, aLng) else bearingDeg(aLat, aLng, bLat, bLng)
                    bestRampOneway = owRaw == "yes" || owRaw == "true" || owRaw == "1" || owRaw == "-1"
                } else {
                    bestRampDir = -1.0
                    bestRampOneway = false
                }
            }
            if (highway in TRUNK_HIGHWAYS && motorwayName.isBlank() && name.isNotBlank() && d <= SEARCH_RADIUS_M) {
                motorwayName = name
            }
        }
        val hasUnder = bestUnderDist != Double.MAX_VALUE
        // v0.81: 지하차도 쪽 방위는 중심이 아니라 **가장 가까운 형상 지점** 기준 — 차 운전석 기준 좌/우가 더 정확하다
        return RoadFeature(
            underpassDistM = if (hasUnder) bestUnderDist else -1.0,
            underpassName = if (hasUnder) bestUnderName else "",
            underpassBearingDeg = if (hasUnder) bearingDeg(lat, lng, bestUnderLat, bestUnderLng) else -1.0,
            underpassLat = bestUnderLat,
            underpassLng = bestUnderLng,
            underpassPortal1Lat = bestP1Lat,
            underpassPortal1Lng = bestP1Lng,
            underpassPortal2Lat = bestP2Lat,
            underpassPortal2Lng = bestP2Lng,
            underpassOneway = bestOneway,
            underpassCandidates = underpassCandidates,
            rampDistM = if (bestRampDist != Double.MAX_VALUE) bestRampDist else -1.0,
            rampLat = bestRampLat,
            rampLng = bestRampLng,
            rampDirDeg = bestRampDir,
            rampOneway = bestRampOneway,
            motorwayName = motorwayName,
            bridgeDistM = if (bestBridgeDist != Double.MAX_VALUE) bestBridgeDist else -1.0,
            bridgeName = bestBridgeName,
            bridgeLat = bestBridgeLat,
            bridgeLng = bestBridgeLng,
            overpassDistM = if (bestOverDist != Double.MAX_VALUE) bestOverDist else -1.0,
            overpassName = bestOverName,
            overpassLat = bestOverLat,
            overpassLng = bestOverLng,
            bridgeBearingDeg = bestBridgeDir,
            tunnelDistM = if (bestTunnelDist != Double.MAX_VALUE) bestTunnelDist else -1.0,
            tunnelName = if (bestTunnelDist != Double.MAX_VALUE) bestTunnelName else "",
            tunnelBearingDeg = bestTunnelDir,
            tunnelLat = bestTunnelLat,
            tunnelLng = bestTunnelLng,
            fetchedAtMs = System.currentTimeMillis()
        )
    }

    /** 지하차도 way 형상 — 가장 가까운 지점·거리·양 끝 포털·길이(m). 형상이 없으면 null. */
    private data class TunnelShape(
        val nearLat: Double, val nearLng: Double, val nearDistM: Double,
        val p1Lat: Double, val p1Lng: Double, val p2Lat: Double, val p2Lng: Double,
        val spanM: Double
    )

    private fun tunnelShape(el: JSONObject, lat: Double, lng: Double): TunnelShape? {
        val geom = el.optJSONArray("geometry") ?: return null
        if (geom.length() < 2) return null
        val cosLat = Math.cos(Math.toRadians(lat))
        val pts = ArrayList<DoubleArray>(geom.length())
        for (i in 0 until geom.length()) {
            val o = geom.optJSONObject(i) ?: continue
            val la = o.optDouble("lat", Double.NaN)
            val lo = o.optDouble("lon", Double.NaN)
            if (la.isNaN() || lo.isNaN()) continue
            pts.add(doubleArrayOf(la, lo))
        }
        if (pts.size < 2) return null
        var bestD = Double.MAX_VALUE
        var bestLat = pts[0][0]
        var bestLng = pts[0][1]
        for (i in 0 until pts.size - 1) {
            val aLat = pts[i][0]; val aLng = pts[i][1]
            val bLat = pts[i + 1][0]; val bLng = pts[i + 1][1]
            // 로컬 미터 좌표로 점-선분 최단점
            val ax = (aLng - lng) * 111_320.0 * cosLat; val ay = (aLat - lat) * 111_320.0
            val bx = (bLng - lng) * 111_320.0 * cosLat; val by = (bLat - lat) * 111_320.0
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 1e-9) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + dx * t; val py = ay + dy * t
            val d = Math.sqrt(px * px + py * py)
            if (d < bestD) {
                bestD = d
                bestLat = aLat + (bLat - aLat) * t
                bestLng = aLng + (bLng - aLng) * t
            }
        }
        val p1 = pts.first(); val p2 = pts.last()
        val span = haversineM(p1[0], p1[1], p2[0], p2[1])
        return TunnelShape(bestLat, bestLng, bestD, p1[0], p1[1], p2[0], p2[1], span)
    }

    private fun centerOf(el: JSONObject): Pair<Double, Double>? {
        val center = el.optJSONObject("center")
        val la = el.optDouble("lat", center?.optDouble("lat", Double.NaN) ?: Double.NaN)
        val lo = el.optDouble("lon", center?.optDouble("lon", Double.NaN) ?: Double.NaN)
        if (la.isNaN() || lo.isNaN()) return null
        return la to lo
    }

    /** 두 좌표 사이 거리(m) — 짧은 거리 근사. */
    internal fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * 111_320.0
        val dLng = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
    }

    /** [from] → [to] 나침반 방위(0=북, 90=동). */
    internal fun bearingDeg(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): Double {
        val north = (toLat - fromLat) * 111_320.0
        val east = (toLng - fromLng) * 111_320.0 * cos(Math.toRadians((fromLat + toLat) / 2.0))
        if (abs(north) < 1e-9 && abs(east) < 1e-9) return 0.0
        var deg = Math.toDegrees(atan2(east, north))
        if (deg < 0) deg += 360.0
        return deg
    }

    /**
     * 진행 방위 [travelDeg] 기준으로 [RoadFeature] 의 지하차도가 오른쪽/왼쪽인지.
     * 지하차도 방위를 모르면 우측(한국 지하차도 옆길의 일반적 배치)으로 본다.
     */
    fun underpassSide(feature: RoadFeature?, travelDeg: Double): UnderpassState {
        val f = feature ?: return UnderpassState.SIDE
        if (f.underpassBearingDeg < 0.0) return UnderpassState.SIDE
        return UnderpassClassifier.sideFromBearings(travelDeg, f.underpassBearingDeg)
    }

    /** 경로 점 목록에서 지금 위치 기준 진행 방위 — 없으면 [fallbackDeg]. */
    fun travelBearing(waypoints: List<Waypoint>, lat: Double, lng: Double, fallbackDeg: Double = 0.0): Double {
        if (waypoints.size >= 2) {
            var best = Double.MAX_VALUE
            var bestDeg = fallbackDeg
            for (i in 0 until waypoints.size - 1) {
                val a = waypoints[i]
                val b = waypoints[i + 1]
                val d = haversineM(lat, lng, a.latitude, a.longitude)
                if (d < best) {
                    best = d
                    bestDeg = bearingDeg(a.latitude, a.longitude, b.latitude, b.longitude)
                }
            }
            if (best < 60.0) return bestDeg
        }
        return fallbackDeg
    }
}
