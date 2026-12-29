package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * TMAP (SK open API) client — one appKey covers Korean driving, walking and transit.
 * - driving:  POST https://apis.openapi.sk.com/tmap/routes?version=1&format=json
 * - walking:  POST https://apis.openapi.sk.com/tmap/routes/pedestrian?version=1&format=json
 * - transit:  POST https://apis.openapi.sk.com/transit/routes
 * - POI 검색: GET  https://apis.openapi.sk.com/tmap/pois?version=1&searchKeyword=...
 */
object TmapClient {

    private const val USER_AGENT = "RokidHudMaps-KR/2.0"

    // ── v5.9 (8): 실시간 교통 포함(trafficInfo=Y) + 무료 한도 보호용 짧은 경로 캐시 ──
    /** 같은 출발·도착·옵션의 차량 경로를 이 시간 동안 재사용한다(실시간 교통은 60초 안에서만 유효하다고 본다). */
    internal const val ROUTE_CACHE_TTL_MS = 60_000L
    private data class CachedRoute(val atMs: Long, val result: RouteResult)
    private val routeCache = java.util.concurrent.ConcurrentHashMap<String, CachedRoute>()

    /** 테스트용 — 경로 캐시 비우기 */
    fun clearRouteCacheForTests() { routeCache.clear() }

    /** 캐시 키 — 좌표를 약 11m(소수 4자리)로 반올림해 같은 목적지의 반복 조회를 묶는다. */
    internal fun routeCacheKey(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        via: List<Waypoint>,
        searchOption: String
    ): String = String.format(
        java.util.Locale.US,
        // v6.0 P4-08: 캐시 키 좌표 정밀도를 4자리(11m) → 5자리(1m)로 — 서로 다른 출발지 좌표가 같은 키로 묶이던 충돌 방지
        "%s|%.5f,%.5f|%.5f,%.5f|%s|%s",
        mode.key, fromLat, fromLng, toLat, toLng, searchOption,
        via.joinToString("_") { String.format(java.util.Locale.US, "%.5f,%.5f", it.latitude, it.longitude) }
    )

    /**
     * v6.0 P4-03/04/05/07: TMAP traffic 항목을 [시작idx, 끝idx, 혼잡도, 속도] 목록으로 읽는다.
     * - 중첩 배열 `[[0,2,4,10],[2,4,2,20]]` 도 내부 배열을 모두 펼친다.
     * - 문자열 "[0, 8, 4, 12]" / "0,8,4,12" 도 처리.
     * - end < start 이거나 형식이 깨진 항목은 버린다.
     */
    private fun parseTrafficRanges(f: JSONObject, geom: JSONObject): List<IntArray> {
        val out = ArrayList<IntArray>()
        fun addArray(arr: JSONArray) {
            if (arr.length() == 0) return
            if (arr.opt(0) is JSONArray) {
                for (i in 0 until arr.length()) arr.optJSONArray(i)?.let { addArray(it) }
                return
            }
            if (arr.length() < 3) return
            val start = arr.optInt(0, -1)
            val end = arr.optInt(1, -1)
            if (start < 0 || end < 0 || end < start) return
            val level = arr.optInt(2, 0)
            val speed = if (arr.length() >= 4) arr.optInt(3, 0) else 0
            out.add(intArrayOf(start, end, level, speed))
        }
        val arr = f.optJSONArray("traffic") ?: geom.optJSONArray("traffic")
        if (arr != null) {
            addArray(arr)
            return out
        }
        val raw = f.optString("traffic", "").trim()
        if (raw.isEmpty()) return out
        try {
            addArray(JSONArray(raw))
        } catch (_: Exception) {
            val nums = raw.trim('[', ']').split(',').mapNotNull { it.trim().toIntOrNull() }
            if (nums.size >= 3 && nums[0] >= 0 && nums[1] >= nums[0]) {
                out.add(intArrayOf(nums[0], nums[1], nums[2], if (nums.size >= 4) nums[3] else 0))
            }
        }
        return out
    }

    /** 최근 캐시를 읽고 만료된 항목은 버린다. */
    private fun cachedRoute(key: String, nowMs: Long): RouteResult? {
        val e = routeCache[key] ?: return null
        if (nowMs - e.atMs > ROUTE_CACHE_TTL_MS) {
            routeCache.remove(key)
            return null
        }
        return e.result
    }

    private fun storeRoute(key: String, result: RouteResult, nowMs: Long) {
        if (routeCache.size >= 12) {
            val oldest = routeCache.entries.minByOrNull { it.value.atMs }?.key
            if (oldest != null) routeCache.remove(oldest)
        }
        routeCache[key] = CachedRoute(nowMs, result)
    }

    /**
     * TMAP Road API '가까운 도로 찾기' 결과 — 가장 가까운 도로 링크의 제한속도(km/h)와 도로명.
     * roadCategory(0 고속국도 ~ 12 이면도로 2), linkFacil(0 일반, 2 터널, 3 고가도로, 4 지하도로),
     * totalDistance(m)는 제한속도 해석·검증에 함께 쓴다(v2.15).
     */
    data class RoadSpeedInfo(
        val speedKmh: Int,
        val roadName: String,
        val roadCategory: Int = -1,
        val linkFacil: Int = -1,
        val totalDistance: Int = -1
    )

    /**
     * TMAP Road API '가까운 도로 찾기' — 현재 좌표에서 가장 가까운 TMAP 도로 링크의 제한속도를 돌려준다.
     * GET https://apis.openapi.sk.com/tmap/road/nearToRoad?version=1&lat=..&lon=..&radius=100
     * 응답 `resultData.header.speed`(제한속도 km/h), `resultData.header.roadName`.
     * (TMAP 경로안내 응답 자체에는 제한속도·단속카메라 필드가 없어, 제한속도는 이 도로 API로 보강한다.
     *  TMAP Open API에는 단속카메라 조회 API가 없다.)
     */
    /**
     * v2.24: TMAP 「가까운 도로 찾기」로 현재 위치의 도로 제한속도를 읽는다.
     *
     * v2.23까지는 반경 100m 로 받아 옆 골목·고가·램프 링크가 잡혔으므로 기본 반경을 **40m** 로 좁혔다.
     * 결과의 `roadCategory`(원도로등급)·`roadName` 도 함께 돌려주어 [SpeedLimitResolver] 가 상식 범위를
     * 검증하고 교차 도로 카메라 오탐을 거를 수 있게 한다.
     */
    fun getNearbyRoadSpeed(lat: Double, lng: Double, appKey: String, radius: Int = 40): RoadSpeedInfo? {
        val key = appKey.trim()
        if (key.isBlank()) return null
        val safeRadius = radius.coerceIn(10, 100)
        val url = "https://apis.openapi.sk.com/tmap/road/nearToRoad?version=1" +
            "&lat=$lat&lon=$lng&radius=$safeRadius&opt=0"
        return try {
            val header = JSONObject(getJson(url, key))
                .optJSONObject("resultData")?.optJSONObject("header") ?: return null
            // 응답의 speed 는 매칭된 링크의 제한속도(km/h)다. 문자열로 오는 경우도 방어적으로 읽고,
            // 0·음수·비정상 값(>160)은 미조회로 본다. (v2.15 점검: 단위는 km/h 로 확인)
            val speed = header.optString("speed", "").toIntOrNull()
                ?: header.optInt("speed", -1)
            if (speed !in 5..160) return null
            RoadSpeedInfo(
                speedKmh = speed,
                roadName = header.optString("roadName", "").trim(),
                roadCategory = header.optInt("roadCategory", -1),
                linkFacil = header.optInt("linkFacil", -1),
                totalDistance = header.optInt("totalDistance", -1)
            )
        } catch (e: Exception) {
            android.util.Log.w("TmapClient", "nearToRoad 제한속도 조회 실패: ${e.message}")
            null
        }
    }

    fun getRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        appKey: String,
        /** v2.22: 경유지(최대 3곳) — TMAP `passList` 로 넘긴다(차량 경로만 지원). */
        via: List<Waypoint> = emptyList(),
        /** v3.6: 자주 가는 경로 후보용 TMAP 경로 옵션 — 0 추천(기본), 1 최적, 2 최단 */
        searchOption: String = "0"
    ): RouteResult {
        val key = appKey.trim()
        if (key.isBlank()) {
            throw RouteApiKeyRequiredException("TMAP appKey가 없습니다. '경로 API 설정'에서 입력해 주세요.")
        }
        return when (mode) {
            TravelMode.DRIVING -> {
                // v5.9 (8): 같은 요청 반복(경로 비교·모의주행·재조회)의 무료 API 한도 보호 — 60초 캐시
                val cacheKey = routeCacheKey(fromLat, fromLng, toLat, toLng, mode, via, searchOption)
                val now = System.currentTimeMillis()
                cachedRoute(cacheKey, now)?.let { return it }
                val body = JSONObject().apply {
                    put("startX", fromLng); put("startY", fromLat)
                    put("endX", toLng); put("endY", toLat)
                    put("reqCoordType", "WGS84GEO"); put("resCoordType", "WGS84GEO")
                    put("searchOption", searchOption); put("sort", "index")
                    // v5.9 (8): TMAP 공식 옵션 — Y: 교통정보(혼잡도·속도) 포함, N: 미포함.
                    //   기존 "0" 은 문서에 없는 값이라 실시간 교통이 꺼져 있었다.
                    put("trafficInfo", "Y")
                    // 경유지: "경도,위도_경도,위도" 형식. TMAP 은 최대 5곳까지 받는다.
                    if (via.isNotEmpty()) {
                        put("passList", via.take(5).joinToString("_") {
                            String.format(java.util.Locale.US, "%.7f,%.7f", it.longitude, it.latitude)
                        })
                    }
                }.toString()
                val resp = postJson("https://apis.openapi.sk.com/tmap/routes?version=1&format=json", key, body)
                val parsed = parseGeoJson(resp, mode)
                storeRoute(cacheKey, parsed, now)
                parsed
            }
            TravelMode.WALKING -> {
                val body = JSONObject().apply {
                    put("startX", fromLng); put("startY", fromLat)
                    put("endX", toLng); put("endY", toLat)
                    put("reqCoordType", "WGS84GEO"); put("resCoordType", "WGS84GEO")
                    put("startName", "%EC%B6%9C%EB%B0%9C")
                    put("endName", "%EB%8F%84%EC%B0%A9")
                    put("searchOption", "0"); put("sort", "index")
                }.toString()
                val resp = postJson("https://apis.openapi.sk.com/tmap/routes/pedestrian?version=1&format=json", key, body)
                parseGeoJson(resp, mode)
            }
            TravelMode.TRANSIT -> {
                // 단일 경로 API 호환: 다중 후보 중 가장 빠른(첫) 경로를 돌려준다.
                getTransitRoutes(fromLat, fromLng, toLat, toLng, key).first()
            }
            // v5.3: TMAP 오픈 API 는 자전거 경로를 제공하지 않는다 — 무료 OSRM `routed-bike` 로 돌린다(지어내지 않음)
            TravelMode.BICYCLE -> throw RuntimeException("TMAP 은 자전거 경로를 지원하지 않습니다")
        }
    }

    /**
     * TMAP 대중교통 다중 경로 — 응답 `metaData.plan.itineraries` 의 여러 경로를 모두 파싱한다.
     * `count` 최대 10까지 요청하고, 화면에서는 [TransitRouteOptionBuilder]가 중복 제거·최대 5개로 추린다.
     * 각 경로에 `fare.regular.totalFare`(원) 요금을 함께 싣는다.
     */
    fun getTransitRoutes(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        appKey: String
    ): List<RouteResult> {
        val key = appKey.trim()
        if (key.isBlank()) {
            throw RouteApiKeyRequiredException("TMAP appKey가 없습니다. '경로 API 설정'에서 입력해 주세요.")
        }
        val body = JSONObject().apply {
            put("startX", fromLng.toString()); put("startY", fromLat.toString())
            put("endX", toLng.toString()); put("endY", toLat.toString())
            put("count", 10); put("lang", 0); put("format", "json")
        }.toString()
        val resp = postJson("https://apis.openapi.sk.com/transit/routes", key, body)
        return parseTransitRoutes(resp, toLat, toLng)
    }

    // ── POI (장소·상호명) 검색 ───────────────────────────────────────────

    /**
     * TMAP POI 통합검색 — 상호·식당·역명 같은 장소 이름 검색.
     * GET https://apis.openapi.sk.com/tmap/pois?version=1&searchKeyword=...&resCoordType=WGS84GEO&reqCoordType=WGS84GEO&count=15
     * centerLat/centerLon 이 있으면 그 주변 결과를 우선 정렬해 준다.
     */
    fun searchPoi(
        query: String,
        appKey: String,
        centerLat: Double = 0.0,
        centerLon: Double = 0.0,
        count: Int = 15
    ): List<SearchResult> {
        val key = appKey.trim()
        if (key.isBlank()) {
            throw RouteApiKeyRequiredException("TMAP appKey가 없습니다. '경로 API 설정'에서 입력해 주세요.")
        }
        val keyword = query.trim()
        if (keyword.isBlank()) return emptyList()
        val url = StringBuilder("https://apis.openapi.sk.com/tmap/pois?version=1")
            .append("&searchKeyword=").append(URLEncoder.encode(keyword, "UTF-8"))
            .append("&searchType=all")
            .append("&resCoordType=WGS84GEO&reqCoordType=WGS84GEO")
            .append("&count=").append(count.coerceIn(1, 30))
        if (centerLat != 0.0 || centerLon != 0.0) {
            url.append("&centerLat=").append(centerLat).append("&centerLon=").append(centerLon)
        }
        return parsePoi(getJson(url.toString(), key))
    }

    private fun getJson(urlStr: String, appKey: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("appKey", appKey)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
            connectTimeout = 8000
            readTimeout = 12000
        }
        return try {
            val code = conn.responseCode
            val resp = if (code in 200..299) conn.inputStream.bufferedReader().readText()
            else conn.errorStream?.bufferedReader()?.readText() ?: ""
            if (code != 200) throw RuntimeException("TMAP HTTP $code: ${extractTmapError(resp).take(160)}")
            resp
        } finally {
            conn.disconnect()
        }
    }

    private fun parsePoi(body: String): List<SearchResult> {
        val root = JSONObject(body)
        val info = root.optJSONObject("searchPoiInfo") ?: return emptyList()
        val pois = info.optJSONObject("pois") ?: return emptyList()
        val arr: JSONArray = when (val p = pois.opt("poi")) {
            is JSONArray -> p
            is JSONObject -> JSONArray().put(p)
            else -> return emptyList()
        }
        val out = ArrayList<SearchResult>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val name = p.optString("name", "").trim()
            if (name.isBlank()) continue
            val lat = poiCoord(p, "lat", "frontLat", "centerLat", "noorLat") ?: continue
            val lon = poiCoord(p, "lon", "frontLon", "centerLon", "noorLon") ?: continue
            if (lat == 0.0 && lon == 0.0) continue
            val addr = poiAddress(p)
            val display = if (addr.isBlank()) name else "$name, $addr"
            if (out.none { it.displayName == display }) out.add(SearchResult(display, lat, lon))
        }
        return out
    }

    private fun poiCoord(p: JSONObject, vararg keys: String): Double? {
        for (k in keys) {
            val d = p.optString(k, "").trim().toDoubleOrNull()
            if (d != null && d != 0.0) return d
        }
        return null
    }

    /** 새 주소(도로명) → 도로명주소 → 지역명 순으로 표시용 주소를 만든다. */
    private fun poiAddress(p: JSONObject): String {
        val newAddr = p.optJSONObject("newAddressList")
            ?.optJSONArray("newAddress")
            ?.optJSONObject(0)
            ?.optString("newAddress", "")
            ?.trim()
            .orEmpty()
        if (newAddr.isNotBlank()) return newAddr
        val roadName = p.optString("roadName", "").trim()
        val firstNo = p.optString("firstNo", "").trim()
        val secondNo = p.optString("secondNo", "").trim()
        if (roadName.isNotBlank()) {
            val num = when {
                firstNo.isNotBlank() && secondNo.isNotBlank() -> "$firstNo-$secondNo"
                firstNo.isNotBlank() -> firstNo
                else -> ""
            }
            return if (num.isBlank()) roadName else "$roadName $num"
        }
        return listOf(
            p.optString("upperAddrName", "").trim(),
            p.optString("middleAddrName", "").trim(),
            p.optString("lowerAddrName", "").trim(),
            p.optString("detailAddrName", "").trim()
        ).filter { it.isNotBlank() }.distinct().joinToString(" ")
    }

    private fun postJson(urlStr: String, appKey: String, body: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("appKey", appKey)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("User-Agent", USER_AGENT)
            connectTimeout = 12000
            readTimeout = 15000
            doOutput = true
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = conn.responseCode
            val resp = if (code in 200..299) conn.inputStream.bufferedReader().readText()
            else conn.errorStream?.bufferedReader()?.readText() ?: ""
            if (code != 200) throw RuntimeException("TMAP HTTP $code: ${extractTmapError(resp).take(160)}")
            resp
        } finally {
            conn.disconnect()
        }
    }

    private fun extractTmapError(resp: String): String {
        return try {
            val j = JSONObject(resp)
            j.optString("errorMessage").ifBlank { j.optString("message", resp) }
        } catch (_: Exception) { resp }
    }

    // ── Driving / Walking (GeoJSON FeatureCollection) ─────────────────────

    private data class PointFeature(
        val featureIndex: Int,
        val lat: Double,
        val lng: Double,
        val props: JSONObject
    )

    internal fun parseGeoJson(body: String, mode: TravelMode): RouteResult {
        val json = JSONObject(body)
        val features: JSONArray = json.optJSONArray("features")
            ?: throw RuntimeException("TMAP 응답을 해석하지 못했습니다.")
        if (features.length() == 0) throw RuntimeException("경로를 찾지 못했습니다.")

        val waypoints = ArrayList<Waypoint>()
        // v5.9 (8): 웨이포인트 세그먼트별 혼잡도(0..4) — TMAP `traffic` [시작,끝,혼잡도,속도]
        val segLevels = ArrayList<Int>()
        val points = ArrayList<PointFeature>()
        val lineDist = DoubleArray(features.length())
        val lineTime = DoubleArray(features.length())
        // v2.27: 스텝별 도로명·도로 구분(고속도로 판별) 근거 — LineString properties
        val lineRoadName = arrayOfNulls<String>(features.length())
        val lineRoadClass = arrayOfNulls<RoadClass>(features.length())
        // v2.28: 스텝별 시설물 구분(지하차도·터널·고가도로) — LineString `facilityType`/`facilityName`
        val lineFacilityKind = arrayOfNulls<String>(features.length())
        val lineFacilityName = arrayOfNulls<String>(features.length())
        var totalDistance = 0.0
        var totalDuration = 0.0
        var hasTotalDistance = false
        var hasTotalTime = false
        // v3.9: TMAP 자동차 경로 응답의 `totalFare`(1종 승용 기준 톨게이트 요금 합계, 원) — 톨게이트 요금 안내에 쓴다.
        var totalFare = 0

        for (i in 0 until features.length()) {
            val f = features.getJSONObject(i)
            val geom = f.optJSONObject("geometry") ?: continue
            val props = f.optJSONObject("properties") ?: JSONObject()
            when (geom.optString("type")) {
                "Point" -> {
                    val c = geom.optJSONArray("coordinates") ?: continue
                    if (c.length() < 2) continue
                    points.add(PointFeature(i, c.getDouble(1), c.getDouble(0), props))
                    val pt = props.optString("pointType")
                    if (pt == "S" || pt == "SP" || i == 0) {
                        if (props.has("totalDistance")) {
                            totalDistance = props.optDouble("totalDistance", 0.0)
                            hasTotalDistance = true
                        }
                        if (props.has("totalTime")) {
                            totalDuration = props.optDouble("totalTime", 0.0)
                            hasTotalTime = true
                        }
                        // v3.9: 총 통행료(1종 승용) — 없거나 0이면 고속도로 거리로 추정한다.
                        if (props.has("totalFare")) totalFare = props.optInt("totalFare", 0)
                    }
                }
                "LineString" -> {
                    val c = geom.optJSONArray("coordinates") ?: continue
                    // v6.0 P4-03/04/05/07: traffic [시작idx, 끝idx, 혼잡도, 속도] 는 **좌표 인덱스 범위**에만 적용한다.
                    //   중첩 배열·문자열도 받고, 정의 밖 혼잡도는 0(정보없음), 역전 범위(end<start)는 무시.
                    val trafficRanges = parseTrafficRanges(f, geom)
                    val trafficSpeedKmh = trafficRanges.firstOrNull { it[3] > 0 }?.get(3) ?: 0
                    var prevRawIdx = -1
                    for (k in 0 until c.length()) {
                        val cc = c.optJSONArray(k) ?: continue
                        if (cc.length() < 2) continue
                        val wp = Waypoint(cc.getDouble(1), cc.getDouble(0))
                        if (waypoints.isEmpty() || waypoints.last() != wp) {
                            waypoints.add(wp)
                            if (waypoints.size >= 2) {
                                // 이 세그먼트(직전 좌표 → 현재 좌표)를 덮는 traffic 범위의 혼잡도
                                val segStartIdx = if (prevRawIdx >= 0) prevRawIdx else k
                                var lv = 0
                                // v6.1 N-11: 세그먼트(p→k)가 범위 안이려면 양 끝이 모두 범위 안이어야 한다(p>=r[0] && k<=r[1]).
                                // 첫 좌표가 앞 라인의 끝점과 같아 생략된 경우 로컬 세그먼트 시작은 k-1 이다.
                                // 겹치는 범위는 더 좁은 범위 → 더 뒤에서 시작하는 범위 순으로 우선한다.
                                val p = if (prevRawIdx >= 0) prevRawIdx else (k - 1).coerceAtLeast(0)
                                val match = trafficRanges
                                    .filter { p >= it[0] && k <= it[1] }
                                    .minWithOrNull(compareBy<IntArray>({ it[1] - it[0] }, { -it[0] }))
                                if (match != null) {
                                    lv = if (match[2] in 1..4) match[2] else 0
                                }
                                segLevels.add(lv)
                            }
                            prevRawIdx = k
                        }
                    }
                    lineDist[i] = props.optDouble("distance", 0.0)
                    val baseTime = props.optDouble("time", 0.0)
                    // 실시간 교통 속도를 얻었으면 소요 시간을 교통 반영값으로 보강한다(TMAP time 우선).
                    lineTime[i] = if (baseTime > 0.0) baseTime else if (trafficSpeedKmh > 0) {
                        lineDist[i] / (trafficSpeedKmh / 3.6)
                    } else 0.0
                    // v2.27: `name` 은 도로명, `roadType` 은 `고속도로`/`도시고속도로`/`일반도로` 같은 도로 종류다.
                    lineRoadName[i] = props.optString("name", "").trim().ifBlank { null }
                    lineRoadClass[i] = HighwayClassifier.fromTmapRoadType(props.optString("roadType", ""))
                        ?: HighwayClassifier.fromRoadName(props.optString("name", ""))
                    // v2.28: 4 지하도로·13 토끼굴·2 터널·3 고가도로 — 지하차도/옆길 판별 근거
                    val facilityType = props.optString("facilityType", "")
                    lineFacilityKind[i] = UnderpassClassifier.facilityKind(facilityType).ifBlank { null }
                    lineFacilityName[i] = props.optString("facilityName", "").trim().ifBlank { null }
                        ?: props.optString("name", "").trim().ifBlank { null }
                }
            }
        }

        if (!hasTotalDistance) totalDistance = lineDist.sum()
        if (!hasTotalTime) totalDuration = lineTime.sum()

        val steps = ArrayList<NavigationStep>()
        for (pi in points.indices) {
            val p = points[pi]
            val nextIdx = if (pi + 1 < points.size) points[pi + 1].featureIndex else features.length()
            var segDist = 0.0
            var segTime = 0.0
            for (fi in p.featureIndex + 1 until nextIdx) {
                segDist += lineDist[fi]
                segTime += lineTime[fi]
            }
            // v2.27: 이 스텝 구간의 도로명·도로 구분(거리 가중 다수결)
            var highwayM = 0.0
            var generalM = 0.0
            var nameBestM = -1.0
            var nameBest = ""
            for (fi in p.featureIndex + 1 until nextIdx) {
                val d = lineDist[fi]
                when (lineRoadClass[fi]) {
                    RoadClass.HIGHWAY -> highwayM += d
                    RoadClass.GENERAL -> generalM += d
                    null -> {}
                }
                val nm = lineRoadName[fi] ?: continue
                if (d > nameBestM) {
                    nameBestM = d
                    nameBest = nm
                }
            }
            val stepRoadClass = when {
                highwayM > 0.0 && highwayM >= generalM -> RoadClass.HIGHWAY.key
                generalM > 0.0 -> RoadClass.GENERAL.key
                else -> ""
            }
            // v2.28: 이 스텝 구간의 시설물 구분(거리 가중 다수결) — 지하차도·터널·고가도로
            var facilityKind = ""
            var facilityBestM = -1.0
            var facilityName = ""
            for (fi in p.featureIndex + 1 until nextIdx) {
                val d = lineDist[fi]
                val kind = lineFacilityKind[fi] ?: continue
                if (d > facilityBestM) {
                    facilityBestM = d
                    facilityKind = kind
                    facilityName = lineFacilityName[fi].orEmpty()
                }
            }
            val pointType = p.props.optString("pointType", "")
            val turnType = p.props.optInt("turnType", 0)
            val desc = p.props.optString("description", "").ifBlank { p.props.optString("name", "") }
            val isStart = pointType == "S" || pointType == "SP" || turnType == 200
            val isEnd = pointType == "E" || pointType == "EP" || turnType == 201 || turnType == 203
            val instruction: String
            val maneuver: String
            when {
                isStart -> {
                    instruction = if (desc.isBlank()) "출발" else "출발 — $desc"
                    maneuver = "depart"
                }
                isEnd -> {
                    instruction = "목적지 도착"
                    maneuver = "arrive"
                }
                else -> {
                    val label = turnLabel(turnType, mode)
                    // v5.9 (7): 회전교차로 안내 — TMAP 에는 전용 turnType 이 없고 설명에 회전교차로·로터리·"N번째 출구"로 온다.
                    val roundabout = mode == TravelMode.DRIVING && roundaboutHint(desc, turnType)
                    // v0.70 (화살표-06): 회전교차로 문구 앞머리 "좌회전/우회전 —" 제거 — "회전교차로 — <설명>" 으로 통일
                    val finalLabel = if (roundabout) "회전교차로" else label
                    instruction = if (desc.isBlank()) finalLabel else "$finalLabel — $desc"
                    maneuver = if (mode == TravelMode.WALKING) walkingManeuver(turnType)
                        else if (roundabout) "roundabout" else turnManeuver(turnType)
                }
            }
            steps.add(
                NavigationStep(
                    instruction = instruction,
                    maneuver = maneuver,
                    distance = if (isEnd) 0.0 else segDist,
                    duration = if (isEnd) 0.0 else segTime,
                    locationLat = p.lat,
                    locationLng = p.lng,
                    roadName = nameBest,
                    roadClass = stepRoadClass,
                    // v2.28: 지하차도(119)·지하차도옆(123)·고속도로 입구(101~103) 판별용 공식 값
                    turnType = turnType,
                    // v0.83 (TMAP-BRIDGE-KIND-01): turnType 122(교량) → facilityKind="bridge"
                    facilityKind = facilityKind.ifBlank { if (turnType == 122) "bridge" else "" },
                    facilityName = facilityName.ifBlank { p.props.optString("facilityName", "").trim() },
                    // v0.83 (TMAP-LANE-PARSE-CHECK-01): TMAP 응답에 차선 배열이 있으면 파싱해 연동(없으면 빈 목록 → OSM 보완)
                    lanes = parseTmapLanes(p.props)
                )
            )
        }

        if (steps.none { it.maneuver == "arrive" } && points.isNotEmpty()) {
            val last = points.last()
            steps.add(NavigationStep("목적지 도착", "arrive", 0.0, 0.0, last.lat, last.lng))
        }

        // v5.9 (8): 교통 혼잡 구간도 웨이포인트와 같은 비율로 줄여 범위 문자열로 만든다.
        val decimated = decimateWithTraffic(waypoints, segLevels)
        val trafficRanges = com.rokid.hud.shared.guide.TrafficInfoPolicy.encodeRanges(decimated.second)
        return RouteResult(decimated.first, steps, totalDistance, totalDuration, mode.key, fareWon = totalFare, trafficRanges = trafficRanges)
    }

    /** v5.9 (7): 설명이 회전교차로(로터리)·출구 번호 안내를 가리키는가. */
    internal fun roundaboutHint(desc: String, turnType: Int): Boolean {
        val t = desc.trim()
        // v6.0 P3-08: "회전 교차로"(띄어쓰기)도 인식 · v6.1 N-17: raw string 백슬래시 이스케이프 오류 수정(\s+ 1개)
        val compact = t.replace(Regex("""\s+"""), "")
        if (t.contains("회전교차로") || compact.contains("회전교차로") || t.contains("로터리")) return true
        // skip(가)
        if (turnType in 71..76 && (t.contains("출구") || Regex("""[1-9]번째\s*출구""").containsMatchIn(t))) return true
        return false
    }

    /** 웨이포인트를 줄일 때 세그먼트별 혼잡도도 같은 인덱스 규칙으로 함께 줄인다. */
    private fun decimateWithTraffic(points: List<Waypoint>, levels: List<Int>): Pair<List<Waypoint>, IntArray> {
        if (points.size <= 500) {
            // 세그먼트 수 = 점 수 - 1 에 맞춘다.
            val out = IntArray((points.size - 1).coerceAtLeast(0)) { i -> levels.getOrElse(i) { 0 } }
            return Pair(points, out)
        }
        val stride = (points.size + 499) / 500
        val keep = ArrayList<Int>()
        var idx = 0
        while (idx < points.size) { keep.add(idx); idx += stride }
        if (keep.last() != points.size - 1) keep.add(points.size - 1)
        val outPts = keep.map { points[it] }
        val outLevels = IntArray((outPts.size - 1).coerceAtLeast(0)) { k ->
            val segStart = keep[k]
            levels.getOrElse(segStart) { 0 }
        }
        return Pair(outPts, outLevels)
    }

    // ── v0.83 (TMAP-LANE-PARSE-CHECK-01): TMAP 차선 필드 확인·파싱 ──────────────────

    /**
     * TMAP CarRoute v2 `features[].properties` 에 차선 필드가 있는지 실확인한 결과 —
     * 공식 문서 기준 properties 는 `turnType`·`pointType`·`description`·`name`·`roadType`·
     * `facilityType`·`facilityName`·`startNodeId`·`endNodeId` 등이고 **차선 배열 필드는 없다**.
     * 따라서 차량 1순위 TMAP 경로의 차선 안내는 OSM `turn:lanes`(TurnLandmarkClient) 보완에 맡기고,
     * 혹시 응답에 `lanes`·`laneList`(문자열 배열, 예: `["좌회전","직진"]`) 가 오면 이 파서로 바로 연동한다.
     */
    internal fun parseTmapLanes(props: JSONObject): List<com.rokid.hud.shared.protocol.LaneInfo> {
        val arr: JSONArray = props.optJSONArray("lanes") ?: props.optJSONArray("laneList") ?: return emptyList()
        if (arr.length() == 0) return emptyList()
        val out = ArrayList<com.rokid.hud.shared.protocol.LaneInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val directions = ArrayList<String>()
            var valid = true
            val item = arr.opt(i)
            when (item) {
                is JSONObject -> {
                    valid = item.optBoolean("valid", true)
                    val dirArr = item.optJSONArray("directions") ?: item.optJSONArray("direction")
                    if (dirArr != null) {
                        for (k in 0 until dirArr.length()) tmapLaneDirection(dirArr.optString(k))?.let { directions.add(it) }
                    } else {
                        tmapLaneDirection(item.optString("direction", ""))?.let { directions.add(it) }
                    }
                }
                is String -> {
                    // `좌회전|직진` 처럼 한 칸에 여러 방향이 들어올 수 있다
                    for (raw in item.split('|', ',', '/')) tmapLaneDirection(raw)?.let { directions.add(it) }
                }
                else -> {}
            }
            out.add(com.rokid.hud.shared.protocol.LaneInfo(directions = directions, valid = valid))
        }
        return out
    }

    /** TMAP 차선 방향 문자열 → OSRM 과 같은 방향 키. 모르면 null. */
    internal fun tmapLaneDirection(raw: String): String? {
        val t = raw.trim().lowercase().replace(" ", "")
        if (t.isEmpty()) return null
        return when {
            t.contains("좌회전") || t.contains("left") -> "left"
            t.contains("우회전") || t.contains("right") -> "right"
            t.contains("유턴") || t.contains("uturn") -> "uturn"
            t.contains("직진") || t.contains("straight") || t.contains("through") -> "straight"
            else -> null
        }
    }

    private fun turnManeuver(turnType: Int): String = when (turnType) {
        14, 15, 136 -> "uturn"
        in 101..106, in 111..116 -> "ramp"
        71, 72 -> "fork"
        // v0.70 (화살표-03): 16(8시)=급좌, 17(10시)=왼쪽 대각선, 18(2시)=오른쪽 대각선, 19(4시)=급우 — 도보와 같은 기준.
        16 -> "sharp_left"
        17 -> "slight_left"
        18 -> "slight_right"
        19 -> "sharp_right"
        12, 44, 75, 76, 118, 139, 140 -> "left"
        13, 43, 73, 74, 117 -> "right"
        // v0.70 (화살표-02): TMAP 시계 방향 안내 131~142 — 131(1시)~135(5시) 오른쪽 계열, 136(6시) U턴,
        //   137(7시)·138(8시) 급좌, 139(9시)·140(10시) 좌회전, 141(11시) 왼쪽 대각선, 142(12시) 직진.
        131 -> "slight_right"
        132, 133 -> "right"
        134, 135 -> "sharp_right"
        137, 138 -> "sharp_left"
        141 -> "slight_left"
        142 -> "straight"
        else -> "straight"
    }

    /**
     * TMAP 보행자 안내 turnType → 안경 화살표 방향 키.
     * 11 직진 / 12 좌 / 13 우 / 14 U턴 / 16 8시(급좌) / 17 10시(대각 좌) / 18 2시(대각 우) / 19 4시(급우),
     * 211~217 횡단보도(방향별), 125~129·218 육교·지하보도·계단·경사로·엘리베이터는 직진으로 처리한다.
     */
    private fun walkingManeuver(turnType: Int): String = when (turnType) {
        12, 212 -> "left"
        13, 213 -> "right"
        14, 15 -> "uturn"
        16, 214 -> "sharp_left"
        17, 215 -> "slight_left"
        18, 216 -> "slight_right"
        19, 217 -> "sharp_right"
        else -> "straight"
    }

    private fun turnLabel(turnType: Int, mode: TravelMode): String {
        if (mode == TravelMode.WALKING) {
            val label = when (turnType) {
                12, 212 -> "좌회전"
                13, 213 -> "우회전"
                14, 15 -> "U턴"
                16, 214 -> "8시 방향 급좌회전"
                17, 215 -> "10시 방향 왼쪽"
                18, 216 -> "2시 방향 오른쪽"
                19, 217 -> "4시 방향 급우회전"
                11, 211 -> "직진"
                125 -> "육교"
                126 -> "지하보도"
                127 -> "계단"
                128 -> "경사로"
                129 -> "계단·경사로"
                218 -> "엘리베이터"
                else -> "직진"
            }
            // v0.90 (#10 WALK-CROSSWALK-OVERPASS-SPLIT-01): TMAP 211~217 횡단보도 turnType 토큰을
            //   안내문에 보존한다 — WalkEventPolicy 가 횡단보도를 감지해 전용 음성·HUD 문구를 낸다.
            return if (turnType in 211..217) "횡단보도 $label" else label
        }
        return when (turnType) {
            11, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63 -> "직진"
            // v0.70 (화살표-03): 16(8시) 급좌 · 17(10시) 왼쪽 대각선 · 18(2시) 오른쪽 대각선 · 19(4시) 급우
            // v0.72 (V072-MANEUVER): 17·18 은 '회전'이 아니라 공식 표기 그대로 대각선으로 읽는다
            //   (실주행 제보: 직진 방향인데 "2시 방향 우회전"으로 오기 — 경로선상 거의 직진이면 TurnGeometryPolicy 가 "직진"으로 정규화)
            16 -> "8시 방향 급좌회전"
            17 -> "10시 방향 왼쪽 대각선"
            18 -> "2시 방향 오른쪽 대각선"
            19 -> "4시 방향 급우회전"
            12 -> "좌회전"
            13 -> "우회전"
            14, 15 -> "U턴"
            43, 117 -> "오른쪽"
            44, 118 -> "왼쪽"
            // v0.70 (화살표-05): TMAP 공식 입출구 좌/우/전방 — 문구에 방향을 보존해 램프 그림 좌/우가 살아남게 한다
            101, 111 -> "오른쪽 고속도로 입구"
            102, 112 -> "왼쪽 고속도로 입구"
            103, 113 -> "전방 고속도로 입구"
            104, 114 -> "오른쪽 고속도로 출구"
            105, 115 -> "왼쪽 고속도로 출구"
            106, 116 -> "전방 고속도로 출구"
            71, 72 -> "출구"
            73, 74 -> "오른쪽 길"
            75, 76 -> "왼쪽 길"
            119 -> "지하차도"
            123 -> "지하차도옆"
            120 -> "고가도로"
            124 -> "고가도로옆"
            121 -> "터널"
            122 -> "교량"
            130 -> "터널 진입"
            191 -> "제한속도 구간"
            192 -> "사고다발 구간"
            193 -> "급커브"
            194 -> "낙석주의"
            // v0.70 (화살표-02): 시계 방향 안내 131~142 — 시각(時) 표기
            131 -> "1시 방향"
            132 -> "2시 방향"
            133 -> "3시 방향"
            134 -> "4시 방향"
            135 -> "5시 방향"
            136 -> "6시 방향"
            137 -> "7시 방향"
            138 -> "8시 방향"
            139 -> "9시 방향"
            140 -> "10시 방향"
            141 -> "11시 방향"
            142 -> "12시 방향"
            else -> "직진"
        }
    }

    // ── Transit ───────────────────────────────────────────────────────────

    private fun parseTransitRoutes(body: String, destLat: Double, destLng: Double): List<RouteResult> {
        val json = JSONObject(body)
        val itineraries = json.optJSONObject("metaData")
            ?.optJSONObject("plan")
            ?.optJSONArray("itineraries")
        if (itineraries == null || itineraries.length() == 0) {
            throw RuntimeException("대중교통 경로를 찾지 못했습니다.")
        }
        val out = ArrayList<RouteResult>()
        for (i in 0 until minOf(itineraries.length(), 10)) {
            val it = itineraries.optJSONObject(i) ?: continue
            try {
                out.add(parseTransitItinerary(it, destLat, destLng))
            } catch (e: Exception) {
                android.util.Log.w("TmapClient", "대중교통 경로 $i 파싱 실패: ${e.message}")
            }
        }
        if (out.isEmpty()) throw RuntimeException("대중교통 경로를 찾지 못했습니다.")
        return out
    }

    private fun parseTransitItinerary(it: JSONObject, destLat: Double, destLng: Double): RouteResult {
        val totalTime = it.optDouble("totalTime", 0.0)
        // TMAP 대중교통 요금: fare.regular.totalFare (원). 응답이 없으면 0.
        val fareWon = it.optJSONObject("fare")?.optJSONObject("regular")?.let { reg ->
            if (reg.has("totalFare")) reg.optInt("totalFare", 0) else reg.optInt("totalAmount", 0)
        } ?: 0
        val totalDistance = it.optDouble("totalDistance", 0.0)
        val legs = it.optJSONArray("legs") ?: JSONArray()

        val waypoints = ArrayList<Waypoint>()
        val steps = ArrayList<NavigationStep>()
        var lastLat = destLat
        var lastLng = destLng

        for (li in 0 until legs.length()) {
            val leg = legs.getJSONObject(li)
            val mode = leg.optString("mode", "WALK").uppercase()
            val dist = leg.optDouble("distance", 0.0)
            val sec = leg.optDouble("sectionTime", 0.0)
            val start = leg.optJSONObject("start")
            val end = leg.optJSONObject("end")
            val startLat = start?.optDouble("lat", 0.0) ?: 0.0
            val startLng = start?.optDouble("lon", 0.0) ?: 0.0
            val endLat = end?.optDouble("lat", destLat) ?: destLat
            val endLng = end?.optDouble("lon", destLng) ?: destLng
            val startName = start?.optString("name", "") ?: ""
            val endName = end?.optString("name", "") ?: ""
            if (startLat != 0.0 || startLng != 0.0) addWp(waypoints, startLat, startLng)
            // TMAP 대중교통 응답은 구간 시각을 종종 문자열로 포함한다(없으면 경로 계산 시점 기준으로 계산).
            val depTime = firstNonBlank(
                leg.optString("departureTime", ""),
                leg.optString("departureDateTime", ""),
                start?.optString("departureTime", "") ?: "",
                start?.optString("departureDateTime", "") ?: ""
            )
            val arrTime = firstNonBlank(
                leg.optString("arrivalTime", ""),
                leg.optString("arrivalDateTime", ""),
                end?.optString("arrivalTime", "") ?: "",
                end?.optString("arrivalDateTime", "") ?: ""
            )

            if (mode == "WALK") {
                val subSteps = leg.optJSONArray("steps")
                if (subSteps != null) {
                    for (si in 0 until subSteps.length()) {
                        val st = subSteps.getJSONObject(si)
                        parseLineString(st.optString("linestring", ""), waypoints)
                    }
                }
                addWp(waypoints, endLat, endLng)
                val mins = (sec / 60.0).toInt().coerceAtLeast(1)
                val instruction = if (endName.isNotBlank() && endName != "도착지" && endName != "출발지") {
                    "도보로 ${endName}까지 ${SummaryBuilder.formatDist(dist)} (${mins}분)"
                } else {
                    "도보로 ${SummaryBuilder.formatDist(dist)} 이동 (${mins}분)"
                }
                steps.add(
                    NavigationStep(
                        instruction = instruction,
                        maneuver = "straight",
                        distance = dist,
                        duration = sec,
                        locationLat = startLat,
                        locationLng = startLng,
                        transitType = "WALK",
                        departTime = depTime,
                        arriveTime = arrTime,
                        walkEndLat = endLat,
                        walkEndLng = endLng
                    )
                )
            } else {
                val route = leg.optString("route", "").ifBlank { "대중교통" }
                val transitType = normalizeTransitMode(mode)
                // v6.2 P1-1 (T04): 기차 type 코드를 차종명으로 보존한다(1 KTX · 11 SRT · 12 무궁화호 등).
                val trainKind = if (transitType == "TRAIN") trainTypeName(leg.optInt("type", -1)) else ""
                val routeLabel = when {
                    transitType == "TRAIN" && trainKind.isNotBlank() &&
                        (route.isBlank() || route == "대중교통" || route == kindLabelFallback(transitType)) -> trainKind
                    else -> route
                }
                // v6.2 P1-4 (T05): service=0(운행 종료) 구간 표시
                val serviceEnded = leg.optString("service", "1").trim() == "0"
                val typeKo = SummaryBuilder.transitTypeKo(transitType)
                val stations = leg.optJSONObject("passStopList")?.optJSONArray("stations")
                parseLineString(leg.optJSONObject("passShape")?.optString("linestring", "") ?: "", waypoints)
                val transitStops = ArrayList<TransitStop>()
                if (stations != null) {
                    for (si in 0 until stations.length()) {
                        val st = stations.getJSONObject(si)
                        val lat = st.optString("lat", "").toDoubleOrNull()
                        val lon = st.optString("lon", "").toDoubleOrNull()
                        if (lat != null && lon != null) addWp(waypoints, lat, lon)
                        val stationName = st.optString("stationName", "")
                            .ifBlank { st.optString("stationnames", "") }
                            .trim()
                        if (lat != null && lon != null && stationName.isNotBlank()) {
                            val order = st.optInt("stationIndex", si + 1)
                            transitStops.add(TransitStop(stationName, lat, lon, order - 1))
                        }
                    }
                }
                addWp(waypoints, endLat, endLng)
                val stopCount = if (stations != null && stations.length() > 1) stations.length() - 1 else 0
                val instruction = buildString {
                    if (serviceEnded) append("운행 종료 · ")
                    append(typeKo).append(" ").append(routeLabel).append(" 승차")
                    if (startName.isNotBlank() || endName.isNotBlank()) {
                        append(" — ").append(startName).append(" → ").append(endName)
                    }
                    if (stopCount > 0) append(" (").append(stopCount).append("정거장)")
                }
                // v3.4: 지하철 방면 — TMAP 응답에 있으면 쓰고, 없으면 빈 문자열(하차역으로 방면을 안내한다).
                val direction = firstNonBlank(leg.optString("way", ""), leg.optString("direction", ""))
                steps.add(
                    NavigationStep(
                        instruction = instruction,
                        maneuver = "straight",
                        distance = dist,
                        duration = sec,
                        locationLat = startLat,
                        locationLng = startLng,
                        transitType = transitType,
                        transitLine = routeLabel,
                        boardStop = startName,
                        alightStop = endName,
                        stopCount = stopCount,
                        departTime = depTime,
                        arriveTime = arrTime,
                        transitStops = transitStops,
                        transitDirection = direction
                    )
                )
            }
            lastLat = endLat
            lastLng = endLng
        }

        steps.add(NavigationStep("목적지 도착", "arrive", 0.0, 0.0, lastLat, lastLng))
        return RouteResult(decimate(waypoints), steps, totalDistance, totalTime, TravelMode.TRANSIT.key, fareWon = fareWon)
    }

    private fun normalizeTransitMode(mode: String): String = when (mode.uppercase()) {
        "SUBWAY" -> "SUBWAY"
        // v6.2 P1-1 (T02): 고속·시외버스(EXPRESSBUS)를 시내버스와 띄지 않고 보존한다.
        "BUS" -> "BUS"
        "EXPRESSBUS" -> "EXPRESSBUS"
        "TRAIN" -> "TRAIN"
        "AIRPLANE" -> "AIRPLANE"
        "FERRY" -> "FERRY"
        else -> mode.uppercase()
    }

    /** v6.2: TMAP 기차 type 코드 → 차종명(모르면 빈 문자열). */
    internal fun trainTypeName(type: Int): String = when (type) {
        1, 5 -> "KTX"
        11, 8 -> "SRT"
        12 -> "무궁화호"
        15, 6 -> "ITX-새마을"
        16, 7 -> "ITX-청춘"
        else -> ""
    }

    private fun kindLabelFallback(type: String): String = when (type) {
        "TRAIN" -> "기차"
        "SUBWAY" -> "지하철"
        "BUS" -> "버스"
        else -> "대중교통"
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim() ?: ""

    private fun parseLineString(linestring: String, out: MutableList<Waypoint>) {
        if (linestring.isBlank()) return
        for (pair in linestring.trim().split(Regex("\\s+"))) {
            val parts = pair.split(",")
            if (parts.size < 2) continue
            val lng = parts[0].toDoubleOrNull() ?: continue
            val lat = parts[1].toDoubleOrNull() ?: continue
            addWp(out, lat, lng)
        }
    }

    private fun addWp(out: MutableList<Waypoint>, lat: Double, lng: Double) {
        if (lat == 0.0 && lng == 0.0) return
        val wp = Waypoint(lat, lng)
        if (out.isEmpty() || out.last() != wp) out.add(wp)
    }

    private fun decimate(points: List<Waypoint>): List<Waypoint> {
        if (points.size <= 500) return points
        val stride = (points.size + 499) / 500
        val out = points.filterIndexed { idx, _ -> idx % stride == 0 }.toMutableList()
        if (out.last() != points.last()) out.add(points.last())
        return out
    }
}
