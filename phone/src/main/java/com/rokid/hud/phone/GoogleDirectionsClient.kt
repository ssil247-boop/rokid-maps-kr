package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Google Directions API client (API key required).
 * Supports driving / walking / transit (including Korean transit schedules & stations).
 */
object GoogleDirectionsClient {

    private const val BASE_URL = "https://maps.googleapis.com/maps/api/directions/json"
    private const val USER_AGENT = "RokidHudMaps-KR/2.0"

    fun getRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        apiKey: String,
        /** v2.22: 경유지(최대 3곳) — Google Directions `waypoints` 파라미터. */
        via: List<Waypoint> = emptyList()
    ): RouteResult = getRoutes(fromLat, fromLng, toLat, toLng, mode, apiKey, alternatives = false, via = via).first()

    /** v5.3: Google Directions 대안 경로(차량 옵션 비교 카드용) — `alternatives=true` 로 받은 모든 경로. */
    fun getAlternativeRoutes(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        apiKey: String,
        via: List<Waypoint> = emptyList()
    ): List<RouteResult> = getRoutes(fromLat, fromLng, toLat, toLng, mode, apiKey, alternatives = true, via = via)

    /**
     * Google Directions 대중교통 다중 경로 — `alternatives=true` 로 요청해 응답 `routes[]` 의
     * 여러 대중교통 경로를 모두 파싱한다(Google 은 보통 최대 3개).
     * 각 경로에 최상위 `fare.value`(원) 요금을 함께 싣는다.
     */
    fun getTransitRoutes(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        apiKey: String
    ): List<RouteResult> = getRoutes(fromLat, fromLng, toLat, toLng, TravelMode.TRANSIT, apiKey, alternatives = true)

    private fun getRoutes(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        apiKey: String,
        alternatives: Boolean,
        via: List<Waypoint> = emptyList()
    ): List<RouteResult> {
        val key = apiKey.trim()
        if (key.isBlank()) {
            throw RouteApiKeyRequiredException("Google Directions API 키가 없습니다. '경로 API 설정'에서 입력해 주세요.")
        }
        val modeParam = when (mode) {
            TravelMode.DRIVING -> "driving"
            TravelMode.WALKING -> "walking"
            TravelMode.TRANSIT -> "transit"
            // v5.3: 자전거 — Google Directions `mode=bicycling`
            TravelMode.BICYCLE -> "bicycling"
        }
        val params = buildString {
            append("origin=").append(fromLat).append(",").append(fromLng)
            append("&destination=").append(toLat).append(",").append(toLng)
            append("&mode=").append(modeParam)
            append("&language=ko")
            append("&alternatives=").append(if (alternatives) "true" else "false")
            if (via.isNotEmpty()) {
                append("&waypoints=")
                append(via.take(3).joinToString("|") {
                    String.format(java.util.Locale.US, "%.7f,%.7f", it.latitude, it.longitude)
                })
            }
            if (mode == TravelMode.TRANSIT) append("&departure_time=now")
            append("&key=").append(URLEncoder.encode(key, "UTF-8"))
        }
        val conn = (URL("$BASE_URL?$params").openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", USER_AGENT)
            connectTimeout = 12000
            readTimeout = 15000
        }
        return try {
            val code = conn.responseCode
            val body = if (code in 200..299) conn.inputStream.bufferedReader().readText()
            else conn.errorStream?.bufferedReader()?.readText() ?: ""
            if (code != 200) throw RuntimeException("Google Directions HTTP $code ${body.take(120)}")
            parseRoutes(body, mode)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRoutes(body: String, mode: TravelMode): List<RouteResult> {
        val json = JSONObject(body)
        val status = json.optString("status", "")
        if (status != "OK") {
            val msg = json.optString("error_message", status)
            if (status == "REQUEST_DENIED" || status == "OVER_DAILY_LIMIT" || status == "OVER_QUERY_LIMIT") {
                throw RuntimeException("Google Directions 오류: $msg")
            }
            throw RuntimeException("Google Directions 경로 없음: $msg")
        }
        val routes = json.getJSONArray("routes")
        if (routes.length() == 0) throw RuntimeException("경로를 찾지 못했습니다.")
        val out = ArrayList<RouteResult>()
        for (i in 0 until routes.length()) {
            val route = routes.optJSONObject(i) ?: continue
            try {
                out.add(parseRoute(route, mode))
            } catch (e: Exception) {
                android.util.Log.w("GoogleDirections", "경로 $i 파싱 실패: ${e.message}")
            }
        }
        if (out.isEmpty()) throw RuntimeException("경로를 찾지 못했습니다.")
        return out
    }

    private fun parseRoute(route: JSONObject, mode: TravelMode): RouteResult {
        val fareWon = route.optJSONObject("fare")?.optDouble("value", 0.0)?.toInt() ?: 0

        var totalDistance = 0.0
        var totalDuration = 0.0
        val steps = mutableListOf<NavigationStep>()

        val legs = route.getJSONArray("legs")
        for (li in 0 until legs.length()) {
            val leg = legs.getJSONObject(li)
            val legSteps = leg.getJSONArray("steps")
            for (si in 0 until legSteps.length()) {
                val s = legSteps.getJSONObject(si)
                val dist = s.optJSONObject("distance")?.optDouble("value", 0.0) ?: 0.0
                val dur = s.optJSONObject("duration")?.optDouble("value", 0.0) ?: 0.0
                val startLoc = s.optJSONObject("start_location")
                val lat = startLoc?.optDouble("lat", 0.0) ?: 0.0
                val lng = startLoc?.optDouble("lng", 0.0) ?: 0.0
                val travelMode = s.optString("travel_mode", mode.name)
                val transit = s.optJSONObject("transit_details")

                if (transit != null) {
                    val line = transit.optJSONObject("line")
                    val vehicleType = line?.optJSONObject("vehicle")?.optString("type", "BUS") ?: "BUS"
                    val shortName = line?.optString("short_name", "") ?: ""
                    val longName = line?.optString("name", "") ?: ""
                    val lineName = shortName.ifBlank { longName }.ifBlank { "대중교통" }
                    val transitType = normalizeVehicleType(vehicleType, lineName)
                    val typeKo = SummaryBuilder.transitTypeKo(transitType)
                    val stops = transit.optInt("num_stops", 0)
                    val boardObj = transit.optJSONObject("departure_stop")
                    val alightObj = transit.optJSONObject("arrival_stop")
                    val board = boardObj?.optString("name", "") ?: ""
                    val alight = alightObj?.optString("name", "") ?: ""
                    val transitStops = ArrayList<TransitStop>()
                    fun addStop(stopObj: JSONObject?) {
                        if (stopObj == null) return
                        val name = stopObj.optString("name", "").trim()
                        val loc = stopObj.optJSONObject("location")
                        val sLat = loc?.optDouble("lat", Double.NaN) ?: Double.NaN
                        val sLng = loc?.optDouble("lng", Double.NaN) ?: Double.NaN
                        if (name.isBlank() || sLat.isNaN() || sLng.isNaN()) return
                        if (transitStops.lastOrNull()?.name == name) return
                        transitStops.add(TransitStop(name, sLat, sLng, transitStops.size))
                    }
                    addStop(boardObj)
                    // Directions API는 경우에 따라 중간 정류장 목록(transit_details.steps)을 준다.
                    val midSteps = transit.optJSONArray("steps")
                    if (midSteps != null) {
                        for (mi in 0 until midSteps.length()) {
                            val ms = midSteps.getJSONObject(mi)
                            val td = ms.optJSONObject("transit_details") ?: ms
                            addStop(td.optJSONObject("arrival_stop"))
                        }
                    }
                    addStop(alightObj)
                    val depT = transit.optJSONObject("departure_time")?.optString("text", "") ?: ""
                    val arrT = transit.optJSONObject("arrival_time")?.optString("text", "") ?: ""
                    // v3.4: 지하철 방면(예: 인천) — Google Directions `headsign`
                    val headsign = transit.optString("headsign", "").trim()
                    val instruction = buildString {
                        append(typeKo).append(" ").append(lineName).append(" 승차")
                        if (board.isNotBlank() || alight.isNotBlank()) {
                            append(" — ").append(board).append(" → ").append(alight)
                        }
                        if (stops > 0) append(" (").append(stops).append("정거장)")
                    }
                    steps.add(
                        NavigationStep(
                            instruction = instruction,
                            maneuver = transitManeuver(transitType),
                            distance = dist,
                            duration = dur,
                            locationLat = lat,
                            locationLng = lng,
                            transitType = transitType,
                            transitLine = lineName,
                            boardStop = board,
                            alightStop = alight,
                            stopCount = stops,
                            departTime = depT,
                            arriveTime = arrT,
                            transitStops = transitStops,
                            transitDirection = headsign
                        )
                    )
                } else if (travelMode == "WALKING" && mode == TravelMode.TRANSIT) {
                    val sub = s.optString("html_instructions", "")
                    val clean = stripHtml(sub)
                    val endLoc = s.optJSONObject("end_location")
                    steps.add(
                        NavigationStep(
                            instruction = if (clean.isNotBlank()) clean else "도보로 ${SummaryBuilder.formatDist(dist)} 이동",
                            maneuver = "straight",
                            distance = dist,
                            duration = dur,
                            locationLat = lat,
                            locationLng = lng,
                            transitType = "WALK",
                            stopCount = 0,
                            walkEndLat = endLoc?.optDouble("lat", 0.0) ?: 0.0,
                            walkEndLng = endLoc?.optDouble("lng", 0.0) ?: 0.0
                        )
                    )
                } else {
                    val clean = stripHtml(s.optString("html_instructions", "")).ifBlank { "계속 진행" }
                    val googleManeuver = s.optString("maneuver", "")
                    steps.add(
                        NavigationStep(
                            instruction = clean,
                            maneuver = mapManeuver(googleManeuver, si == 0),
                            distance = dist,
                            duration = dur,
                            locationLat = lat,
                            locationLng = lng
                        )
                    )
                }
            }
            totalDistance += leg.optJSONObject("distance")?.optDouble("value", 0.0) ?: 0.0
            totalDuration += leg.optJSONObject("duration")?.optDouble("value", 0.0) ?: 0.0
        }

        // Directions API has no explicit arrival step; add one at the destination.
        val lastLeg = legs.getJSONObject(legs.length() - 1)
        val endLoc = lastLeg.optJSONObject("end_location")
        if (endLoc != null && (steps.isEmpty() || steps.last().maneuver != "arrive")) {
            steps.add(
                NavigationStep(
                    instruction = "목적지 도착",
                    maneuver = "arrive",
                    distance = 0.0,
                    duration = 0.0,
                    locationLat = endLoc.optDouble("lat", toLatFallback(route)),
                    locationLng = endLoc.optDouble("lng", 0.0)
                )
            )
        }

        val waypoints = mutableListOf<Waypoint>()
        val poly = route.optJSONObject("overview_polyline")?.optString("points", "") ?: ""
        if (poly.isNotBlank()) {
            waypoints.addAll(decodePolyline(poly))
        }
        if (waypoints.isEmpty()) {
            for (st in steps) waypoints.add(Waypoint(st.locationLat, st.locationLng))
        }
        if (waypoints.size > 500) {
            val stride = (waypoints.size + 499) / 500
            val decimated = waypoints.filterIndexed { idx, _ -> idx % stride == 0 }.toMutableList()
            if (decimated.last() != waypoints.last()) decimated.add(waypoints.last())
            return RouteResult(decimated, steps, totalDistance, totalDuration, mode.key, fareWon = fareWon)
        }
        return RouteResult(waypoints, steps, totalDistance, totalDuration, mode.key, fareWon = fareWon)
    }

    private fun toLatFallback(route: JSONObject): Double {
        val leg = route.optJSONArray("legs")?.optJSONObject(0) ?: return 0.0
        return leg.optJSONObject("end_location")?.optDouble("lat", 0.0) ?: 0.0
    }

    private fun normalizeVehicleType(vehicleType: String, lineName: String): String {
        val v = vehicleType.uppercase()
        return when {
            v.contains("SUBWAY") || v.contains("METRO") || v.contains("RAIL") || lineName.contains("호선") -> "SUBWAY"
            v.contains("BUS") -> "BUS"
            v.contains("TRAIN") -> "TRAIN"
            v.contains("TRAM") -> "TRAM"
            v.contains("FERRY") -> "FERRY"
            else -> v
        }
    }

    private fun transitManeuver(transitType: String): String = when (transitType) {
        "SUBWAY", "TRAIN" -> "straight"
        "BUS" -> "straight"
        else -> "straight"
    }

    private fun mapManeuver(raw: String, firstStep: Boolean): String {
        val m = raw.lowercase().replace('-', ' ').replace('_', ' ').trim()
        if (m.isBlank()) return if (firstStep) "depart" else "straight"
        return when {
            m.contains("uturn") || m.contains("u turn") -> "uturn"
            m.contains("sharp left") -> "sharp_left"
            m.contains("sharp right") -> "sharp_right"
            m.contains("slight left") || m.contains("keep left") -> "slight_left"
            m.contains("slight right") || m.contains("keep right") -> "slight_right"
            m.contains("roundabout") || m.contains("rotary") -> "roundabout"
            m.contains("ramp left") -> "slight_left"
            m.contains("ramp right") -> "slight_right"
            m.contains("fork left") -> "slight_left"
            m.contains("fork right") -> "slight_right"
            m.contains("merge") -> "merge"
            m.contains("ramp") -> "ramp"
            m.contains("fork") -> "fork"
            m.contains("left") -> "left"
            m.contains("right") -> "right"
            m.contains("straight") -> "straight"
            firstStep -> "depart"
            else -> "straight"
        }
    }

    private fun stripHtml(html: String): String {
        val noBreaks = html.replace(Regex("(?i)<br\\s*/?>"), " ").replace(Regex("(?i)</div>"), " ")
        val noTags = noBreaks.replace(Regex("<[^>]*>"), "")
        return noTags
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun decodePolyline(encoded: String): List<Waypoint> {
        val result = ArrayList<Waypoint>()
        var index = 0
        var lat = 0
        var lng = 0
        while (index < encoded.length) {
            var b: Int
            var shift = 0
            var resultLat = 0
            do {
                if (index >= encoded.length) break
                b = encoded[index++].code - 63
                resultLat = resultLat or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dLat = if (resultLat and 1 != 0) (resultLat shr 1).inv() else (resultLat shr 1)
            lat += dLat

            shift = 0
            var resultLng = 0
            do {
                if (index >= encoded.length) break
                b = encoded[index++].code - 63
                resultLng = resultLng or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dLng = if (resultLng and 1 != 0) (resultLng shr 1).inv() else (resultLng shr 1)
            lng += dLng
            result.add(Waypoint(lat / 1e5, lng / 1e5))
        }
        return result
    }
}
