package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.SummaryPoint
import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class NavigationStep(
    val instruction: String,
    val maneuver: String,
    val distance: Double,
    val duration: Double,
    val locationLat: Double,
    val locationLng: Double,
    val transitType: String = "",
    val transitLine: String = "",
    val boardStop: String = "",
    val alightStop: String = "",
    val stopCount: Int = 0,
    val departTime: String = "",
    val arriveTime: String = "",
    /** 실시간 도착 정보 (공공데이터 TAGO 버스 / 서울 열린데이터광장 지하철) */
    val realtime: String = ""
)

data class RouteResult(
    val waypoints: List<Waypoint>,
    val steps: List<NavigationStep>,
    val totalDistance: Double,
    val totalDuration: Double,
    val mode: String = "driving",
    val summaryPoints: List<SummaryPoint> = emptyList()
)

/**
 * Free, key-less routing via OSRM (FOSSGIS instances, OpenStreetMap data).
 * Supported profiles: driving (routed-car) and walking (routed-foot).
 * Transit is not available without an API key (TMAP / ODsay / Google).
 */
object OsrmClient {

    private const val USER_AGENT = "RokidHudMaps-KR/2.0"

    private fun baseUrls(mode: TravelMode): List<String> = when (mode) {
        TravelMode.DRIVING -> listOf(
            "https://routing.openstreetmap.de/routed-car/route/v1/driving",
            "https://router.project-osrm.org/route/v1/driving"
        )
        TravelMode.WALKING -> listOf(
            "https://routing.openstreetmap.de/routed-foot/route/v1/foot",
            "https://routing.openstreetmap.de/routed-foot/route/v1/driving",
            "https://router.project-osrm.org/route/v1/driving"
        )
        TravelMode.TRANSIT -> emptyList()
    }

    fun getRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode = TravelMode.DRIVING
    ): RouteResult {
        if (mode == TravelMode.TRANSIT) {
            throw RouteApiKeyRequiredException(
                "대중교통 경로는 API 키가 필요합니다. 아래 '경로 API 설정'에서 TMAP·ODsay·Google 키를 입력해 주세요."
            )
        }
        var lastError: Exception? = null
        for (base in baseUrls(mode)) {
            try {
                return requestRoute(base, fromLat, fromLng, toLat, toLng, mode)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw RuntimeException("무료 경로 서버에 연결하지 못했습니다: ${lastError?.message ?: "알 수 없는 오류"}")
    }

    private fun requestRoute(
        baseUrl: String,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode
    ): RouteResult {
        val url = URL("$baseUrl/$fromLng,$fromLat;$toLng,$toLat?overview=full&geometries=geojson&steps=true")
        val conn = url.openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.connectTimeout = 10000
        conn.readTimeout = 10000

        return try {
            val code = conn.responseCode
            if (code != 200) throw RuntimeException("OSRM HTTP $code")
            val body = conn.inputStream.bufferedReader().readText()
            parseRouteResponse(body, mode)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRouteResponse(body: String, mode: TravelMode): RouteResult {
        val json = JSONObject(body)
        if (json.getString("code") != "Ok") {
            throw RuntimeException("경로를 찾지 못했습니다 (${json.optString("message", json.getString("code"))})")
        }

        val route = json.getJSONArray("routes").getJSONObject(0)
        val totalDistance = route.getDouble("distance")
        val totalDuration = route.getDouble("duration")

        val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
        val waypoints = mutableListOf<Waypoint>()
        val stride = maxOf(1, coords.length() / 500)
        for (i in 0 until coords.length() step stride) {
            val c = coords.getJSONArray(i)
            waypoints.add(Waypoint(latitude = c.getDouble(1), longitude = c.getDouble(0)))
        }
        if (waypoints.size > 1) {
            val last = coords.getJSONArray(coords.length() - 1)
            val lastWp = Waypoint(latitude = last.getDouble(1), longitude = last.getDouble(0))
            if (waypoints.last() != lastWp) waypoints.add(lastWp)
        }

        val steps = mutableListOf<NavigationStep>()
        val legs = route.getJSONArray("legs")
        for (li in 0 until legs.length()) {
            val legSteps = legs.getJSONObject(li).getJSONArray("steps")
            for (si in 0 until legSteps.length()) {
                val s = legSteps.getJSONObject(si)
                val m = s.getJSONObject("maneuver")
                val loc = m.getJSONArray("location")
                val type = m.getString("type")
                val modifier = m.optString("modifier", "")
                val name = s.optString("name", "")

                steps.add(NavigationStep(
                    instruction = buildInstruction(type, modifier, name),
                    maneuver = toManeuverKey(type, modifier),
                    distance = s.getDouble("distance"),
                    duration = s.getDouble("duration"),
                    locationLat = loc.getDouble(1),
                    locationLng = loc.getDouble(0)
                ))
            }
        }

        return RouteResult(waypoints, steps, totalDistance, totalDuration, mode.key)
    }

    private fun buildInstruction(type: String, modifier: String, name: String): String {
        val road = if (name.isBlank()) "" else " — $name"
        return when (type) {
            "depart" -> if (name.isBlank()) "출발" else "출발 — $name"
            "arrive" -> "목적지 도착"
            "turn" -> "${modifierLabel(modifier)}$road"
            "new name" -> "직진$road"
            "merge" -> "합류$road"
            "on ramp" -> "진입로$road"
            "off ramp" -> "출구$road"
            "fork" -> "갈림길 ${modifierLabel(modifier)}$road"
            "end of road" -> "도로 끝 ${modifierLabel(modifier)}$road"
            "continue" -> "계속 진행$road"
            "roundabout", "rotary" -> "회전교차로 진입$road"
            "roundabout turn" -> "회전교차로 ${modifierLabel(modifier)}$road"
            "notification" -> name.ifBlank { "계속 진행" }
            else -> "계속 진행$road"
        }
    }

    private fun modifierLabel(modifier: String): String = when (modifier) {
        "left" -> "좌회전"
        "right" -> "우회전"
        "straight" -> "직진"
        "slight left" -> "왼쪽 방향"
        "slight right" -> "오른쪽 방향"
        "sharp left" -> "급좌회전"
        "sharp right" -> "급우회전"
        "uturn" -> "U턴"
        else -> "진행"
    }

    private fun toManeuverKey(type: String, modifier: String): String = when {
        type == "arrive" -> "arrive"
        type == "depart" -> "depart"
        type == "roundabout" || type == "rotary" -> modifier.ifBlank { "straight" }
        modifier.isNotBlank() -> modifier
        else -> "straight"
    }
}
