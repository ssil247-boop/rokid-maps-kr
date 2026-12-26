package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * ODsay 대중교통 길찾기 API (한국 지하철·버스, API 키 필요).
 * GET https://api.odsay.com/v1/api/searchPubTransPathT?SX=..&SY=..&EX=..&EY=..&OPT=0&apiKey=..
 */
object OdsayTransitClient {

    private const val BASE_URL = "https://api.odsay.com/v1/api/searchPubTransPathT"
    private const val USER_AGENT = "RokidHudMaps-KR/2.0"

    fun getRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        apiKey: String
    ): RouteResult {
        // 단일 경로 API 호환: 다중 후보 중 첫 번째(가장 빠른) 경로를 돌려준다.
        return getTransitRoutes(fromLat, fromLng, toLat, toLng, apiKey).first()
    }

    /**
     * ODsay 대중교통 다중 경로 — 응답 `result.path[]` 의 지하철/버스/버스+지하철(pathType 1·2·3)
     * 후보를 모두 파싱한다. 각 경로에 `info.payment`(원) 요금을 함께 싣는다.
     */
    fun getTransitRoutes(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        apiKey: String,
        searchPathType: Int = 0
    ): List<RouteResult> {
        val key = apiKey.trim()
        if (key.isBlank()) {
            throw RouteApiKeyRequiredException("ODsay API 키가 없습니다. '경로 API 설정'에서 입력해 주세요.")
        }
        // v0.69 (2): v6.8 이 추가한 시외·고속(도시간) 전용 조건(SearchType 1 + 현재 시각 파라미터)이
        //   같은 시내 구간(인천 가정동→인천경찰청)에서 `ODsay 오류: -99`(결과 없음)를 돌려줬다.
        //   도시내 기본 조회로 되돌린다 — 그 두 파라미터를 생략(기본값 0·도시내)한다.
        // v0.82 (#5 TRANSIT-SUBWAY-ONLY-FILTER-01): `지하철만`(searchPathType=1) / `버스만`(2) 필터를 공식 파라미터로 연동한다.
        val url = if (searchPathType in 1..2) {
            buildRequestUrl(fromLat, fromLng, toLat, toLng, key, searchPathType)
        } else {
            buildRequestUrl(fromLat, fromLng, toLat, toLng, key)
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            connectTimeout = 12000
            readTimeout = 15000
        }
        val body = try {
            val code = conn.responseCode
            val text = if (code in 200..299) conn.inputStream.bufferedReader().readText()
            else conn.errorStream?.bufferedReader()?.readText() ?: ""
            if (code != 200) throw RuntimeException("ODsay HTTP $code: ${text.take(120)}")
            text
        } finally {
            conn.disconnect()
        }
        return parseRoutes(body, toLat, toLng, fromLat, fromLng)
    }

    /**
     * v0.69 (2): ODsay 도시내 기본 조회 URL.
     * 시내 구간에서 문제를 일으킨 시외·고속 전용 파라미터(SearchType 1 · 시각 파라미터)는 넣지 않는다(기본값 = 도시내).
     */
    internal fun buildRequestUrl(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        apiKey: String
    ): String = "$BASE_URL?SX=$fromLng&SY=$fromLat&EX=$toLng&EY=$toLat&OPT=0&apiKey=${URLEncoder.encode(apiKey.trim(), "UTF-8")}"

    /**
     * v0.82 (#5 TRANSIT-SUBWAY-ONLY-FILTER-01): **지하철만 필터 연동** — ODsay 공식 `searchPathType`
     * (1 = 지하철만, 2 = 버스만)을 붙여 서버에서 먼저 거른 결과를 받는다. 일반 조회(0)는 기존 URL 그대로.
     */
    internal fun buildRequestUrl(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        apiKey: String,
        searchPathType: Int
    ): String = buildRequestUrl(fromLat, fromLng, toLat, toLng, apiKey) + "&searchPathType=$searchPathType"

    /** 대중교통 필터 → ODsay searchPathType (지하철만=1, 버스만=2, 그 밖=0). */
    fun pathTypeForFilter(filter: TransitFilter): Int = when (filter) {
        TransitFilter.SUBWAY_ONLY -> 1
        TransitFilter.BUS_ONLY -> 2
        else -> 0
    }

    private fun parseRoutes(
        body: String,
        destLat: Double,
        destLng: Double,
        fromLat: Double = Double.NaN,
        fromLng: Double = Double.NaN
    ): List<RouteResult> {
        val json = JSONObject(body)
        json.optJSONObject("error")?.let { err ->
            throw RuntimeException("ODsay 오류: ${err.optString("message", err.optString("code", "알 수 없음"))}")
        }
        val result = json.optJSONObject("result") ?: throw RuntimeException("ODsay 응답 오류")
        val paths: JSONArray = result.optJSONArray("path")
            ?: throw RuntimeException("대중교통 경로를 찾지 못했습니다.")
        if (paths.length() == 0) throw RuntimeException("대중교통 경로를 찾지 못했습니다.")
        val out = ArrayList<RouteResult>()
        for (i in 0 until paths.length()) {
            val path = paths.optJSONObject(i) ?: continue
            try {
                out.add(parsePath(path, destLat, destLng, fromLat, fromLng))
            } catch (e: Exception) {
                android.util.Log.w("OdsayTransitClient", "대중교통 경로 $i 파싱 실패: ${e.message}")
            }
        }
        if (out.isEmpty()) throw RuntimeException("대중교통 경로를 찾지 못했습니다.")
        return out
    }

    private fun parsePath(
        path: JSONObject,
        destLat: Double,
        destLng: Double,
        fromLat: Double = Double.NaN,
        fromLng: Double = Double.NaN
    ): RouteResult {
        val info = path.optJSONObject("info") ?: JSONObject()
        val totalDistance = info.optDouble("totalDistance", 0.0)
        val totalDuration = info.optDouble("totalTime", 0.0) * 60.0 // minutes -> seconds
        val fareWon = info.optInt("payment", 0)
        val subPaths = path.optJSONArray("subPath") ?: JSONArray()

        val waypoints = ArrayList<Waypoint>()
        val steps = ArrayList<NavigationStep>()
        var lastLat = destLat
        var lastLng = destLng
        var prevAlight = ""
        var prevLat = 0.0
        var prevLng = 0.0

        for (i in 0 until subPaths.length()) {
            val sp = subPaths.getJSONObject(i)
            val type = sp.optInt("trafficType", 3)
            val dist = sp.optDouble("distance", 0.0)
            val sec = sp.optDouble("sectionTime", 0.0) * 60.0 // minutes -> seconds
            // v6.0 W1-04/05: ODsay 도보 subPath 는 start/end 좌표가 없다 — 없으면 앞 구간 끝·다음 승차점·출발지·목적지로 잇는다
            val startLatOpt = optCoord(sp, "startY")
            val startLngOpt = optCoord(sp, "startX")
            val endLatOpt = optCoord(sp, "endY")
            val endLngOpt = optCoord(sp, "endX")
            val startLat = startLatOpt ?: prevLat
            val startLng = startLngOpt ?: prevLng
            var endLat = endLatOpt ?: lastLat
            var endLng = endLngOpt ?: lastLng

            if (type == 3) {
                // 도보 구간의 시작점: 앞 구간 끝(prev) → 없으면 경로 출발지(from)
                val walkStartLat = startLatOpt ?: (if (prevLat != 0.0 || prevLng != 0.0) prevLat else fromLat.takeIf { it.isFinite() } ?: 0.0)
                val walkStartLng = startLngOpt ?: (if (prevLat != 0.0 || prevLng != 0.0) prevLng else fromLng.takeIf { it.isFinite() } ?: 0.0)
                // 도보 구간의 끝: 다음 승차 구간 시작점 → 없으면(마지막 도보) 목적지
                val nextStart = nextRideStart(subPaths, i + 1)
                val walkEndLat = endLatOpt ?: nextStart?.first ?: (if (destLat != 0.0 || destLng != 0.0) destLat else prevLat)
                val walkEndLng = endLngOpt ?: nextStart?.second ?: (if (destLat != 0.0 || destLng != 0.0) destLng else prevLng)
                endLat = walkEndLat
                endLng = walkEndLng
                if (dist > 0 || sec > 0) {
                    val mins = (sec / 60.0).toInt().coerceAtLeast(1)
                    val nextBoard = nextRideBoardName(subPaths, i + 1)
                    val instruction = when {
                        prevAlight.isNotBlank() && nextBoard.isNotBlank() ->
                            "환승 도보 — $prevAlight → $nextBoard (${mins}분)"
                        dist > 0 -> "도보로 ${SummaryBuilder.formatDist(dist)} 이동 (${mins}분)"
                        else -> "환승 도보 이동 (${mins}분)"
                    }
                    steps.add(
                        NavigationStep(
                            instruction = instruction,
                            maneuver = "straight",
                            distance = dist,
                            duration = sec,
                            locationLat = walkStartLat,
                            locationLng = walkStartLng,
                            transitType = "WALK",
                            walkEndLat = walkEndLat,
                            walkEndLng = walkEndLng
                        )
                    )
                }
                if (walkStartLat != 0.0 || walkStartLng != 0.0) addWp(waypoints, walkStartLat, walkStartLng)
                if (walkEndLat != 0.0 || walkEndLng != 0.0) addWp(waypoints, walkEndLat, walkEndLng)
            } else {
                val transitType = if (type == 1) "SUBWAY" else "BUS"
                val typeKo = SummaryBuilder.transitTypeKo(transitType)
                // v6.0 W1-07: ODsay 지하철 응답의 lane 은 배열이 아니라 객체일 수 있다
                val lineName = extractLineName(sp.opt("lane"), typeKo)
                // v3.4: 지하철 방면 — ODsay `way`(예: 인천) 또는 wayCode(1=상행, 2=하행).
                val direction = sp.optString("way", "").trim().ifBlank {
                    when (sp.optInt("wayCode", 0)) {
                        1 -> "상행"
                        2 -> "하행"
                        else -> ""
                    }
                }
                val board = sp.optString("startName", "")
                val alight = sp.optString("endName", "")
                val stopCount = sp.optInt("stationCount", 0)
                addWp(waypoints, startLat, startLng)
                val stations = sp.optJSONObject("passStopList")?.optJSONArray("stations")
                val transitStops = ArrayList<TransitStop>()
                if (stations != null) {
                    for (si in 0 until stations.length()) {
                        val st = stations.getJSONObject(si)
                        // v6.0 W1-08: 좌표가 없는 역도 목록에 남겨 정거장 수가 어긋나지 않게 한다(거리 계산에서만 0 좌표 제외)
                        val lat = st.optString("y", "").toDoubleOrNull()
                        val lng = st.optString("x", "").toDoubleOrNull()
                        val stationName = st.optString("stationName", "").trim()
                        val hasCoord = lat != null && lng != null && lat.isFinite() && lng.isFinite() && (lat != 0.0 || lng != 0.0)
                        if (hasCoord) addWp(waypoints, lat!!, lng!!)
                        if (stationName.isNotBlank()) {
                            val order = st.optInt("index", si + 1)
                            transitStops.add(TransitStop(stationName, if (hasCoord) lat!! else 0.0, if (hasCoord) lng!! else 0.0, order - 1))
                        }
                    }
                }
                addWp(waypoints, endLat, endLng)
                val instruction = buildString {
                    append(typeKo).append(" ").append(lineName).append(" 승차")
                    if (board.isNotBlank() || alight.isNotBlank()) {
                        append(" — ").append(board).append(" → ").append(alight)
                    }
                    if (stopCount > 0) append(" (").append(stopCount).append("정거장)")
                }
                steps.add(
                    NavigationStep(
                        instruction = instruction,
                        maneuver = "straight",
                        distance = dist,
                        duration = sec,
                        locationLat = startLat,
                        locationLng = startLng,
                        transitType = transitType,
                        transitLine = lineName,
                        boardStop = board,
                        alightStop = alight,
                        stopCount = stopCount,
                        transitStops = transitStops,
                        transitDirection = direction,
                        // v5.3: 구간별 요금(ODsay subPath `fare`, 있으면 표시)
                        fareWon = sp.optInt("fare", 0)
                    )
                )
                prevAlight = alight
            }
            // remember previous end point for walking leg placement
            if (endLat != 0.0 || endLng != 0.0) {
                prevLat = endLat
                prevLng = endLng
                lastLat = endLat
                lastLng = endLng
            }
        }

        // v6.0 W1-04/05: 도착 스텝·웨이포인트 끝은 하차역이 아니라 실제 목적지 좌표
        val finalLat = if (destLat.isFinite() && (destLat != 0.0 || destLng != 0.0)) destLat else lastLat
        val finalLng = if (destLng.isFinite() && (destLat != 0.0 || destLng != 0.0)) destLng else lastLng
        addWp(waypoints, finalLat, finalLng)
        steps.add(NavigationStep("목적지 도착", "arrive", 0.0, 0.0, finalLat, finalLng))
        return RouteResult(decimate(waypoints), steps, totalDistance, totalDuration, TravelMode.TRANSIT.key, fareWon = fareWon)
    }

    /** v6.0 W1-04: JSONObject 좌표 필드 — 없거나 0·NaN 이면 null. */
    private fun optCoord(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val d = o.optDouble(key, Double.NaN)
        return if (d.isFinite() && d != 0.0) d else null
    }

    /** v6.0 W1-04: 다음 승차(비도보) 구간의 시작 좌표. */
    private fun nextRideStart(subPaths: JSONArray, from: Int): Pair<Double, Double>? {
        for (i in from until subPaths.length()) {
            val sp = subPaths.optJSONObject(i) ?: continue
            if (sp.optInt("trafficType", 3) == 3) continue
            val lat = optCoord(sp, "startY") ?: continue
            val lng = optCoord(sp, "startX") ?: continue
            return Pair(lat, lng)
        }
        return null
    }

    private fun nextRideBoardName(subPaths: JSONArray, from: Int): String {
        for (i in from until subPaths.length()) {
            val sp = subPaths.getJSONObject(i)
            if (sp.optInt("trafficType", 3) != 3) {
                return sp.optString("startName", "")
            }
        }
        return ""
    }

    private fun extractLineName(lane: Any?, fallback: String): String {
        val l: JSONObject? = when (lane) {
            is JSONArray -> if (lane.length() > 0) lane.optJSONObject(0) else null
            is JSONObject -> lane
            else -> null
        }
        if (l == null) return fallback
        val name = l.optString("name", "").ifBlank { l.optString("busNo", "") }
        return name.ifBlank { fallback }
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
