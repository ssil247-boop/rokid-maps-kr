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
                val body = JSONObject().apply {
                    put("startX", fromLng); put("startY", fromLat)
                    put("endX", toLng); put("endY", toLat)
                    put("reqCoordType", "WGS84GEO"); put("resCoordType", "WGS84GEO")
                    put("searchOption", searchOption); put("sort", "index")
                    put("trafficInfo", "0")
                    // 경유지: "경도,위도_경도,위도" 형식. TMAP 은 최대 5곳까지 받는다.
                    if (via.isNotEmpty()) {
                        put("passList", via.take(5).joinToString("_") {
                            String.format(java.util.Locale.US, "%.7f,%.7f", it.longitude, it.latitude)
                        })
                    }
                }.toString()
                val resp = postJson("https://apis.openapi.sk.com/tmap/routes?version=1&format=json", key, body)
                parseGeoJson(resp, mode)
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

    private fun parseGeoJson(body: String, mode: TravelMode): RouteResult {
        val json = JSONObject(body)
        val features: JSONArray = json.optJSONArray("features")
            ?: throw RuntimeException("TMAP 응답을 해석하지 못했습니다.")
        if (features.length() == 0) throw RuntimeException("경로를 찾지 못했습니다.")

        val waypoints = ArrayList<Waypoint>()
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
                    for (k in 0 until c.length()) {
                        val cc = c.optJSONArray(k) ?: continue
                        if (cc.length() < 2) continue
                        val wp = Waypoint(cc.getDouble(1), cc.getDouble(0))
                        if (waypoints.isEmpty() || waypoints.last() != wp) waypoints.add(wp)
                    }
                    lineDist[i] = props.optDouble("distance", 0.0)
                    lineTime[i] = props.optDouble("time", 0.0)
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
                    instruction = if (desc.isBlank()) label else "$label — $desc"
                    maneuver = if (mode == TravelMode.WALKING) walkingManeuver(turnType) else turnManeuver(turnType)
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
                    facilityKind = facilityKind,
                    facilityName = facilityName.ifBlank { p.props.optString("facilityName", "").trim() }
                )
            )
        }

        if (steps.none { it.maneuver == "arrive" } && points.isNotEmpty()) {
            val last = points.last()
            steps.add(NavigationStep("목적지 도착", "arrive", 0.0, 0.0, last.lat, last.lng))
        }

        return RouteResult(decimate(waypoints), steps, totalDistance, totalDuration, mode.key, fareWon = totalFare)
    }

    private fun turnManeuver(turnType: Int): String = when (turnType) {
        14, 15 -> "uturn"
        in 101..106, in 111..116 -> "ramp"
        71, 72 -> "fork"
        12, 16, 17, 44, 75, 76, 118, 138, 139, 140 -> "left"
        13, 18, 19, 43, 73, 74, 117, 131, 132, 133, 134, 135, 136, 137, 141, 142 -> "right"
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
            return when (turnType) {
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
        }
        return when (turnType) {
            11, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63 -> "직진"
            12, 16, 17 -> "좌회전"
            13, 18, 19 -> "우회전"
            14, 15 -> "U턴"
            43, 117 -> "오른쪽"
            44, 118 -> "왼쪽"
            101, 102, 103, 111, 112, 113 -> "고속도로 진입"
            104, 105, 106, 114, 115, 116 -> "고속도로 출구"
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
            131, 132, 133, 134, 135, 136, 137, 138, 139, 140, 141, 142 -> "방향 안내"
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
                    append(typeKo).append(" ").append(route).append(" 승차")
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
                        transitLine = route,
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
        "BUS", "EXPRESSBUS" -> "BUS"
        "TRAIN" -> "TRAIN"
        "AIRPLANE" -> "AIRPLANE"
        "FERRY" -> "FERRY"
        else -> mode.uppercase()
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
