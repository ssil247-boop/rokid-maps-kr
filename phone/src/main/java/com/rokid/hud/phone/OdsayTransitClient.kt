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
        apiKey: String
    ): List<RouteResult> {
        val key = apiKey.trim()
        if (key.isBlank()) {
            throw RouteApiKeyRequiredException("ODsay API 키가 없습니다. '경로 API 설정'에서 입력해 주세요.")
        }
        val url = "$BASE_URL?SX=$fromLng&SY=$fromLat&EX=$toLng&EY=$toLat&OPT=0&apiKey=${URLEncoder.encode(key, "UTF-8")}"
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
        return parseRoutes(body, toLat, toLng)
    }

    private fun parseRoutes(body: String, destLat: Double, destLng: Double): List<RouteResult> {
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
                out.add(parsePath(path, destLat, destLng))
            } catch (e: Exception) {
                android.util.Log.w("OdsayTransitClient", "대중교통 경로 $i 파싱 실패: ${e.message}")
            }
        }
        if (out.isEmpty()) throw RuntimeException("대중교통 경로를 찾지 못했습니다.")
        return out
    }

    private fun parsePath(path: JSONObject, destLat: Double, destLng: Double): RouteResult {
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
            val startLat = sp.optDouble("startY", 0.0)
            val startLng = sp.optDouble("startX", 0.0)
            val endLat = sp.optDouble("endY", lastLat)
            val endLng = sp.optDouble("endX", lastLng)

            if (type == 3) {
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
                            locationLat = if (prevLat != 0.0 || prevLng != 0.0) prevLat else startLat,
                            locationLng = if (prevLat != 0.0 || prevLng != 0.0) prevLng else startLng,
                            transitType = "WALK",
                            walkEndLat = endLat,
                            walkEndLng = endLng
                        )
                    )
                }
                if (startLat != 0.0 || startLng != 0.0) addWp(waypoints, startLat, startLng)
                if (endLat != 0.0 || endLng != 0.0) addWp(waypoints, endLat, endLng)
            } else {
                val transitType = if (type == 1) "SUBWAY" else "BUS"
                val typeKo = SummaryBuilder.transitTypeKo(transitType)
                val lineName = extractLineName(sp.optJSONArray("lane"), typeKo)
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
                        val lat = st.optString("y", "").toDoubleOrNull() ?: continue
                        val lng = st.optString("x", "").toDoubleOrNull() ?: continue
                        addWp(waypoints, lat, lng)
                        val stationName = st.optString("stationName", "").trim()
                        if (stationName.isNotBlank()) {
                            val order = st.optInt("index", si + 1)
                            transitStops.add(TransitStop(stationName, lat, lng, order - 1))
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

        steps.add(NavigationStep("목적지 도착", "arrive", 0.0, 0.0, lastLat, lastLng))
        return RouteResult(decimate(waypoints), steps, totalDistance, totalDuration, TravelMode.TRANSIT.key, fareWon = fareWon)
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

    private fun extractLineName(lane: JSONArray?, fallback: String): String {
        if (lane == null || lane.length() == 0) return fallback
        val l = lane.getJSONObject(0)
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
