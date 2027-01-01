package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.SummaryPoint
import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 대중교통 승차 구간에서 경유하는 정류장/역 한 곳. index 는 승차 구간 안에서의 순서(0=승차). */
data class TransitStop(
    val name: String,
    val lat: Double,
    val lon: Double,
    val index: Int
)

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
    val realtime: String = "",
    /** 대중교통 승차 구간의 경유 정류장/역 (승차역 → 하차역 순서) */
    val transitStops: List<TransitStop> = emptyList(),
    /** 회전 지점 주변의 대표 상점/건물 이름 (예: "스타벅스 강남역점") */
    val landmark: String = "",
    /**
     * v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): 회전 지점 → 랜드마크 방위(도).
     * 좌표로 찾은 시설만 채워진다(모르면 NaN — 역방향 가드 생략).
     */
    val landmarkBearingDeg: Double = Double.NaN,
    /** 차선 안내 (OSRM intersections.lanes 또는 OSM turn:lanes) */
    val lanes: List<LaneInfo> = emptyList(),
    /** 도보(WALK) 구간의 끝 좌표 — 환승 시 다음 승차 정류장/역, 마지막 도보는 목적지. 0이면 미상 */
    val walkEndLat: Double = 0.0,
    val walkEndLng: Double = 0.0,
    /** 대중교통 경로의 도보 구간을 자동 도보 내비로 펼친(턴바이턴) 스텝인지 */
    val walkExpanded: Boolean = false,
    /**
     * v2.27: 이 스텝에서 실제로 달리는 도로 이름(예: `경부고속도로`, `인주대로`).
     * TMAP LineString `name`, OSRM `step.name` 에서 채운다. 고속도로 구분([RoadClass])의 근거가 된다.
     */
    val roadName: String = "",
    /**
     * v2.27: 이 스텝 도로의 구분 — `highway`(고속도로·자동차전용도로) | `general`(일반도로) | ""(모름).
     * TMAP LineString `roadType` 을 [HighwayClassifier.fromTmapRoadType] 로 해석해 채운다.
     */
    val roadClass: String = "",
    /**
     * v2.28: TMAP 공식 `turnType` — 119 지하차도, 123 지하차도옆, 101~103 고속도로 입구 등.
     * 0 이면 모름(OSRM·네이버·구글 경로). 지하차도·고속도로 진입 판별에 쓴다.
     */
    val turnType: Int = 0,
    /**
     * v2.28: 이 스텝 구간의 시설물 구분 키 — `underpass`(지하도로) | `tunnel` | `overpass` | `bridge` | "".
     * TMAP LineString `facilityType` 을 [UnderpassClassifier.facilityKind] 로 해석한 값이다.
     */
    val facilityKind: String = "",
    /** v2.28: 시설물 이름(예: `문학지하차도`) — TMAP `facilityName`·`name` 에서 채운다. */
    val facilityName: String = "",
    /**
     * v3.4: 승차 방면(지하철) — `1호선 인천 방면` 의 `인천`.
     * ODsay `way`(없으면 wayCode 1=상행·2=하행), Google `headsign`, TMAP `way` 에서 채운다. 모르면 "".
     */
    val transitDirection: String = "",
    /**
     * v5.3: 이 승차 구간의 요금(원) — API 가 구간별 요금을 줄 때만 채운다. 모르면 0(표시 생략).
     */
    val fareWon: Int = 0,
    /**
     * v5.3: 카카오모빌리티 길찾기 `guides[].name`(예: `서인천IC`, `인천TG`, `가좌IC고가교`)·
     * `guides[].guidance`(예: `경인고속도로 서울 방면으로 왼쪽 방향`, `고속도로 입구`). 없으면 "".
     */
    val guideName: String = "",
    val guideText: String = ""
)

data class RouteResult(
    val waypoints: List<Waypoint>,
    val steps: List<NavigationStep>,
    val totalDistance: Double,
    val totalDuration: Double,
    val mode: String = "driving",
    val summaryPoints: List<SummaryPoint> = emptyList(),
    /** 대중교통 요금(원). API가 요금을 주지 않으면 0. */
    val fareWon: Int = 0,
    /**
     * v5.9 (8): 실시간 교통 혼잡 구간 — `"0-12:3,13-20:2"` (웨이포인트 세그먼트 i→i+1, 혼잡도 2·3·4).
     * TMAP `trafficInfo=Y` 응답에서만 채워지고, 다른 엔진은 빈 문자열이다.
     */
    val trafficRanges: String = ""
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
        // v5.3: 자전거 — FOSSGIS 공개 OSRM `routed-bike` 프로필(OpenStreetMap 자전거 도로·경사 반영, 키 불필요)
        TravelMode.BICYCLE -> listOf(
            "https://routing.openstreetmap.de/routed-bike/route/v1/bike",
            "https://routing.openstreetmap.de/routed-bike/route/v1/driving"
        )
        TravelMode.TRANSIT -> emptyList()
    }

    fun getRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode = TravelMode.DRIVING,
        /** v2.22: 경유지(최대 3곳) — OSRM 은 좌표 사이를 `;` 로 이어 붙인다. */
        via: List<Waypoint> = emptyList()
    ): RouteResult {
        if (mode == TravelMode.TRANSIT) {
            throw RouteApiKeyRequiredException(
                "대중교통 경로는 API 키가 필요합니다. 아래 '경로 API 설정'에서 TMAP·ODsay·Google 키를 입력해 주세요."
            )
        }
        var lastError: Exception? = null
        for (base in baseUrls(mode)) {
            try {
                return requestRoute(base, fromLat, fromLng, toLat, toLng, mode, via)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw RuntimeException("무료 경로 서버에 연결하지 못했습니다: ${lastError?.message ?: "알 수 없는 오류"}")
    }

    /**
     * v3.6: OSRM `alternatives=true` 로 차량 경로 후보(최대 [limit]개)를 받아 온다.
     * 무료 공개 서버가 대안 경로를 지원하지 않으면 첫 경로만 돌려준다(자주 가는 경로 선택용).
     */
    fun getAlternativeRoutes(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode = TravelMode.DRIVING,
        via: List<Waypoint> = emptyList(),
        limit: Int = 3
    ): List<RouteResult> {
        if (mode == TravelMode.TRANSIT) return emptyList()
        var lastError: Exception? = null
        for (base in baseUrls(mode)) {
            try {
                return requestRoutes(base, fromLat, fromLng, toLat, toLng, mode, via, alternatives = true, limit = limit)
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
        mode: TravelMode,
        via: List<Waypoint> = emptyList()
    ): RouteResult = requestRoutes(baseUrl, fromLat, fromLng, toLat, toLng, mode, via, false, 1).first()

    private fun requestRoutes(
        baseUrl: String,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        via: List<Waypoint> = emptyList(),
        alternatives: Boolean = false,
        limit: Int = 1
    ): List<RouteResult> {
        val coords = buildString {
            append(String.format(java.util.Locale.US, "%.7f,%.7f", fromLng, fromLat))
            for (v in via.take(3)) {
                append(";").append(String.format(java.util.Locale.US, "%.7f,%.7f", v.longitude, v.latitude))
            }
            append(";").append(String.format(java.util.Locale.US, "%.7f,%.7f", toLng, toLat))
        }
        val alt = if (alternatives) "&alternatives=true" else ""
        val url = URL("$baseUrl/$coords?overview=full&geometries=geojson&steps=true$alt")
        val conn = url.openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.connectTimeout = 10000
        conn.readTimeout = 10000

        return try {
            val code = conn.responseCode
            if (code != 200) throw RuntimeException("OSRM HTTP $code")
            val body = conn.inputStream.bufferedReader().readText()
            parseRouteResponses(body, mode, limit)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRouteResponses(body: String, mode: TravelMode, limit: Int = 1): List<RouteResult> {
        val json = JSONObject(body)
        if (json.getString("code") != "Ok") {
            throw RuntimeException("경로를 찾지 못했습니다 (${json.optString("message", json.getString("code"))})")
        }
        val arr = json.getJSONArray("routes")
        val out = ArrayList<RouteResult>(arr.length())
        for (ri in 0 until minOf(arr.length(), limit.coerceAtLeast(1))) {
            val route = arr.getJSONObject(ri)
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
                    val exitNumber = if (m.has("exit")) m.optInt("exit", -1).takeIf { it in 1..20 } else null

                    steps.add(NavigationStep(
                        instruction = buildInstruction(type, modifier, name, exitNumber),
                        maneuver = toManeuverKey(type, modifier),
                        distance = s.getDouble("distance"),
                        duration = s.getDouble("duration"),
                        locationLat = loc.getDouble(1),
                        locationLng = loc.getDouble(0),
                        lanes = parseLanes(s),
                        // v2.27: 고속도로 구분 근거 — OSRM 은 도로명(`name`)만 준다.
                        roadName = name.trim(),
                        roadClass = HighwayClassifier.fromRoadName(name)?.key ?: "",
                        // v0.83 (TMAP-BRIDGE-KIND-01): OSRM 도로명이 대교·교량이면 facilityKind="bridge"
                        facilityKind = if (com.rokid.hud.shared.guide.RoadStructureIconPolicy.isBridgeName(name)) "bridge" else ""
                    ))
                }
            }

            out.add(RouteResult(waypoints, steps, totalDistance, totalDuration, mode.key))
        }
        return out
    }

    private fun parseRouteResponse(body: String, mode: TravelMode): RouteResult =
        parseRouteResponses(body, mode, 1).first()

    /**
     * OSRM `step.maneuver` 옆 `intersections[].lanes` 에서 차선별 허용 방향과 valid 여부를 읽는다.
     * 차선 데이터가 없는 교차로는 빈 목록을 돌려주고, 차선 안내는 표시하지 않는다.
     */
    private fun parseLanes(step: JSONObject): List<LaneInfo> {
        val intersections = step.optJSONArray("intersections") ?: return emptyList()
        for (i in 0 until intersections.length()) {
            val inter = intersections.optJSONObject(i) ?: continue
            val lanes = inter.optJSONArray("lanes") ?: continue
            if (lanes.length() == 0) continue
            val out = ArrayList<LaneInfo>(lanes.length())
            for (li in 0 until lanes.length()) {
                val lane = lanes.optJSONObject(li) ?: continue
                val ind = lane.optJSONArray("indications") ?: JSONArray()
                val dirs = ArrayList<String>()
                for (k in 0 until ind.length()) {
                    val d = normalizeLaneDirection(ind.optString(k))
                    if (d.isNotBlank()) dirs.add(d)
                }
                // v0.89 (#1 M2): indications 가 빈 차선도 자리를 보존한다 — 차선 번호가 왼쪽으로 밀리지 않게
                out.add(LaneInfo(dirs, lane.optBoolean("valid", true)))
            }
            if (out.isNotEmpty()) return out
        }
        return emptyList()
    }

    /** OSRM/OSM 차선 방향 표기를 앱 공통 키로 정규화한다('_'·'-'·공백 표기를 모두 허용). */
    internal fun normalizeLaneDirection(raw: String): String =
        when (raw.trim().lowercase().replace('_', ' ').replace('-', ' ').replace(Regex("\\s+"), " ")) {
            "left" -> "left"
            "slight left" -> "slight_left"
            "sharp left" -> "sharp_left"
            "right" -> "right"
            "slight right" -> "slight_right"
            "sharp right" -> "sharp_right"
            "through", "straight", "none" -> "straight"
            "uturn", "u turn", "reverse" -> "uturn"
            "merge to left" -> "slight_left"
            "merge to right" -> "slight_right"
            else -> ""
        }

    private fun buildInstruction(type: String, modifier: String, name: String, exitNumber: Int? = null): String {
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
            // v6.8 (C-03): `roundabout turn` · `exit roundabout` + 출구 번호(maneuver.exit) 지원
            "roundabout", "rotary", "roundabout turn" -> "회전교차로 진입$road"
            "exit roundabout" -> if (exitNumber != null) "회전교차로 ${exitNumber}번째 출구$road" else "회전교차로 진출$road"
            // v0.70 (화살표-15): OSRM `exit rotary` 미매핑 수정
            "exit rotary" -> if (exitNumber != null) "회전교차로 ${exitNumber}번째 출구$road" else "회전교차로 진출$road"
            "notification" -> name.ifBlank { "계속 진행" }
            else -> "계속 진행$road"
        }
    }

    private fun modifierLabel(modifier: String): String = when (modifier) {
        "left" -> "좌회전"
        "right" -> "우회전"
        "straight" -> "직진"
        "slight left" -> "왼쪽 대각선 방향"
        "slight right" -> "오른쪽 대각선 방향"
        "sharp left" -> "급좌회전"
        "sharp right" -> "급우회전"
        "uturn" -> "U턴"
        else -> "진행"
    }

    /**
     * OSRM modifier 를 안경 화살표가 구분할 수 있는 표준 방향 키로 정규화한다.
     * straight | slight_left | slight_right | left | right | sharp_left | sharp_right | uturn
     */
    private fun toManeuverKey(type: String, modifier: String): String = when {
        type == "arrive" -> "arrive"
        type == "depart" -> "depart"
        // v5.9 (7): 회전교차로는 좌/우가 아니라 회전교차로 화살표·안내로 통일한다.
        // v6.8 (C-03): `roundabout turn`·`exit roundabout`·`maneuver.exit` 까지 회전교차로로 묶는다.
        type == "roundabout" || type == "rotary" || type == "roundabout turn" || type == "exit roundabout" || type == "exit rotary" -> "roundabout"
        type == "on ramp" -> "ramp"
        type == "off ramp" -> "exit"
        else -> normalizeModifier(modifier)
    }

    internal fun normalizeModifier(modifier: String): String = when (modifier.trim().lowercase()) {
        "left" -> "left"
        "right" -> "right"
        "slight left" -> "slight_left"
        "slight right" -> "slight_right"
        "sharp left" -> "sharp_left"
        "sharp right" -> "sharp_right"
        "uturn", "u-turn" -> "uturn"
        else -> "straight"
    }
}
