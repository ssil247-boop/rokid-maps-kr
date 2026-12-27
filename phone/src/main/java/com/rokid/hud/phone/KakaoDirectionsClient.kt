package com.rokid.hud.phone

import android.util.Log
import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * v5.3 — **카카오모빌리티 공식 길찾기 REST API** (`https://apis-navi.kakaomobility.com/v1/directions`).
 *
 * - 인증: 카카오디벨로퍼스 **REST API 키** (`Authorization: KakaoAK {REST_API_KEY}`) — 앱 설정의
 *   `카카오 REST API 키` 칸에 사용자가 넣은 키만 쓴다(하드코딩 키 없음).
 * - 공식 문서의 요청 파라미터만 사용: `origin`·`destination`·`waypoints`(경유지, `경도,위도|…`)·
 *   `priority`(`RECOMMEND` 추천 · `TIME` 최소시간 · `DISTANCE` 최단거리)·`alternatives`(대안 경로 포함).
 * - 응답의 `routes[].summary`(distance·duration·fare.toll), `sections[].roads[]`(도로명·속도·좌표),
 *   `sections[].guides[]`(안내 지점: name·guidance·type·거리·시간)를 그대로 파싱해
 *   [RouteResult] 로 만든다. 지어낸 값은 없다.
 * - 카카오 지도/로컬(장소 검색, `dapi.kakao.com`)과는 **다른 제품**이다 — 로컬 검색은
 *   [KakaoLocalClient] 를 쓰며, 카카오디벨로퍼스에서 `카카오맵` 사용 설정이 켜져 있어야 한다.
 *
 * 무료 쿼터(공식 안내 기준, 2026-12 확인 필요): 카카오모빌리티 길찾기는 카카오디벨로퍼스의
 * `카카오맵`(길찾기) 제품 사용 설정과 별도 무료 제공 한도(일 단위)가 있다. 한도를 넘기면
 * 429/쿼터 오류가 오며, 이 클라이언트는 그 오류를 그대로 [RuntimeException] 으로 올려
 * [RoutingEngine] 이 다음 엔진으로 넘어가게 한다.
 */
object KakaoDirectionsClient {

    private const val TAG = "KakaoDirections"
    const val BASE_URL = "https://apis-navi.kakaomobility.com/v1/directions"
    const val PRIORITY_RECOMMEND = "RECOMMEND"
    const val PRIORITY_TIME = "TIME"
    const val PRIORITY_DISTANCE = "DISTANCE"

    /**
     * 카카오모빌리티 길찾기 1회 호출.
     *
     * @param priority `RECOMMEND` | `TIME` | `DISTANCE`
     * @param alternatives 대안 경로 포함 여부(`alternatives=true`)
     * @return 응답 `routes[]` → [RouteResult] 목록(각각 `fareWon` = 통행료 합계 `summary.fare.toll`)
     */
    fun getRoutes(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        apiKey: String,
        via: List<Waypoint> = emptyList(),
        priority: String = PRIORITY_RECOMMEND,
        alternatives: Boolean = true
    ): List<RouteResult> {
        val key = apiKey.trim()
        if (key.isBlank()) throw RouteApiKeyRequiredException("카카오 REST API 키가 없습니다. '경로 API 설정'에서 입력해 주세요.")
        val url = buildString {
            append(BASE_URL)
            append("?origin=").append(String.format(java.util.Locale.US, "%.7f,%.7f", fromLng, fromLat))
            append("&destination=").append(String.format(java.util.Locale.US, "%.7f,%.7f", toLng, toLat))
            if (via.isNotEmpty()) {
                append("&waypoints=").append(via.take(5).joinToString("|") {
                    String.format(java.util.Locale.US, "%.7f,%.7f", it.longitude, it.latitude)
                })
            }
            append("&priority=").append(URLEncoder.encode(priority, "UTF-8"))
            if (alternatives) append("&alternatives=true")
        }
        val conn = URL("$url").openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("Authorization", "KakaoAK $key")
        conn.setRequestProperty("Accept", "application/json")
        conn.connectTimeout = 10000
        conn.readTimeout = 12000
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401 || code == 403) {
                throw RuntimeException("카카오모빌리티 길찾기 인증 실패(HTTP $code) — REST API 키와 카카오맵 사용 설정을 확인해 주세요")
            }
            if (code == 429) throw RuntimeException("카카오모빌리티 길찾기 무료 한도 초과(HTTP 429)")
            if (code != 200) {
                val msg = try { JSONObject(body).optString("msg", "") } catch (_: Exception) { "" }
                throw RuntimeException("카카오모빌리티 길찾기 HTTP $code ${msg.take(60)}".trim())
            }
            return parseRoutes(body)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseRoutes(body: String): List<RouteResult> {
        val json = JSONObject(body)
        val arr = json.optJSONArray("routes") ?: throw RuntimeException("카카오 길찾기 응답에 routes 가 없습니다")
        val out = ArrayList<RouteResult>()
        for (i in 0 until arr.length()) {
            val route = arr.optJSONObject(i) ?: continue
            val code = route.optInt("result_code", -1)
            if (code != 0) {
                Log.w(TAG, "카카오 경로 $i 실패: ${route.optString("result_msg", "")}")
                continue
            }
            try {
                out.add(parseRoute(route))
            } catch (e: Exception) {
                Log.w(TAG, "카카오 경로 $i 파싱 실패: ${e.message}")
            }
        }
        if (out.isEmpty()) throw RuntimeException("카카오 길찾기 경로를 찾지 못했습니다")
        return out
    }

    private fun parseRoute(route: JSONObject): RouteResult {
        val summary = route.optJSONObject("summary") ?: JSONObject()
        val totalDistance = summary.optDouble("distance", 0.0)
        val totalDuration = summary.optDouble("duration", 0.0)
        val toll = summary.optJSONObject("fare")?.optInt("toll", 0) ?: 0
        val sections = route.optJSONArray("sections") ?: org.json.JSONArray()

        val rawPoints = ArrayList<Waypoint>()
        val steps = ArrayList<NavigationStep>()
        for (si in 0 until sections.length()) {
            val sec = sections.optJSONObject(si) ?: continue
            val roads = sec.optJSONArray("roads") ?: org.json.JSONArray()
            val roadNames = ArrayList<String>(roads.length())
            val roadStarts = ArrayList<Int>(roads.length())
            for (ri in 0 until roads.length()) {
                val rd = roads.optJSONObject(ri) ?: continue
                val name = rd.optString("name", "").trim()
                roadNames.add(name)
                roadStarts.add(rawPoints.size)
                val verts = rd.optJSONArray("vertexes") ?: continue
                var k = 0
                while (k + 1 < verts.length()) {
                    val x = verts.optDouble(k, Double.NaN)
                    val y = verts.optDouble(k + 1, Double.NaN)
                    if (x.isFinite() && y.isFinite()) rawPoints.add(Waypoint(y, x))
                    k += 2
                }
            }
            val guides = sec.optJSONArray("guides") ?: org.json.JSONArray()
            for (gi in 0 until guides.length()) {
                val g = guides.optJSONObject(gi) ?: continue
                val type = g.optInt("type", 0)
                val guidance = g.optString("guidance", "").trim()
                val name = g.optString("name", "").trim()
                val x = g.optDouble("x", 0.0)
                val y = g.optDouble("y", 0.0)
                val dist = g.optDouble("distance", 0.0)
                val dur = g.optDouble("duration", 0.0)
                val roadIndex = g.optInt("road_index", -1)
                if (type == 100) {
                    // 출발지
                    steps.add(
                        NavigationStep(
                            instruction = if (guidance.isNotBlank()) guidance else "출발",
                            maneuver = "depart",
                            distance = 0.0,
                            duration = 0.0,
                            locationLat = y,
                            locationLng = x,
                            guideName = name,
                            guideText = guidance
                        )
                    )
                    continue
                }
                if (type == 101) {
                    // 목적지
                    steps.add(
                        NavigationStep(
                            instruction = "목적지 도착",
                            maneuver = "arrive",
                            distance = 0.0,
                            duration = 0.0,
                            locationLat = y,
                            locationLng = x,
                            guideName = name,
                            guideText = guidance
                        )
                    )
                    continue
                }
                val roadName = roadNames.getOrNull(roadIndex)?.trim().orEmpty()
                val maneuver = maneuverFromGuidance(guidance)
                val turnType = turnTypeFromGuidance(guidance)
                val instruction = when {
                    guidance.isBlank() && name.isBlank() -> "직진"
                    guidance.isBlank() -> "직진 — $name"
                    name.isBlank() -> guidance
                    guidance.contains(name) -> guidance
                    else -> "$guidance — $name"
                }
                val facility = when {
                    guidance.contains("지하차도") -> "underpass"
                    guidance.contains("고가") -> "overpass"
                    guidance.contains("터널") -> "tunnel"
                    // v0.83 (TMAP-BRIDGE-KIND-01): 카카오 안내문·지점명이 교량·대교면 bridge
                    com.rokid.hud.shared.guide.RoadStructureIconPolicy.isBridgeName(guidance) ||
                        com.rokid.hud.shared.guide.RoadStructureIconPolicy.isBridgeName(name) -> "bridge"
                    else -> ""
                }
                steps.add(
                    NavigationStep(
                        instruction = instruction,
                        maneuver = maneuver,
                        distance = dist.coerceAtLeast(0.0),
                        duration = dur.coerceAtLeast(0.0),
                        locationLat = y,
                        locationLng = x,
                        roadName = roadName,
                        roadClass = HighwayClassifier.fromRoadName(roadName)?.key ?: "",
                        turnType = turnType,
                        facilityKind = facility,
                        facilityName = if (facility.isNotBlank()) name else "",
                        landmark = name,
                        guideName = name,
                        guideText = guidance
                    )
                )
            }
        }
        val waypoints = decimate(rawPoints, 600)
        return RouteResult(
            waypoints = waypoints,
            steps = steps,
            totalDistance = totalDistance,
            totalDuration = totalDuration,
            mode = TravelMode.DRIVING.key,
            fareWon = toll
        )
    }

    /** 카카오 `guides[].guidance` 문장 → 앱 공통 maneuver 키. 문장을 우선 보고, 모르면 `straight`. */
    fun maneuverFromGuidance(guidance: String): String {
        val t = guidance.trim()
        if (t.isEmpty()) return "straight"
        // v6.8 (C-02): 카카오 회전교차로 문구 인식 추가
        if (t.contains("회전교차로") || t.contains("회전 교차로") || t.contains("로터리")) return "roundabout"
        // v6.8 (B-05): 카카오 `IC 출구`(문구에 "고속도로" 없음)도 출구로 인식
        if (t.contains("고속도로 출구") || t.contains("도시고속도로 출구") || Regex("IC\\s*출구").containsMatchIn(t) ||
            t.contains("IC출구") || (t.contains("출구") && t.contains("고속도로"))) return "exit"
        if (t.contains("고속도로 입구") || t.contains("도시고속도로 입구") || t.contains("IC 진입") || t.contains("고속도로 진입")) return "ramp"
        return when {
            t.contains("유턴") || t.contains("U턴") -> "uturn"
            t.contains("좌회전") -> "left"
            t.contains("우회전") -> "right"
            t.contains("왼쪽") && !t.contains("회전") -> "slight_left"
            t.contains("오른쪽") && !t.contains("회전") -> "slight_right"
            t.contains("지하차도 진입") || t.contains("고가도로 옆길") || t.contains("고가 진입") -> "straight"
            else -> "straight"
        }
    }

    /** 카카오 안내 문장 → TMAP 호환 `turnType`(고속도로 입구 101~103 · 출구 104~106 · 도시고속도로 출구 114~116 · 회전교차로 72). */
    fun turnTypeFromGuidance(guidance: String): Int {
        val t = guidance.trim()
        return when {
            t.contains("회전교차로") || t.contains("회전 교차로") || t.contains("로터리") -> 72
            t.contains("고속도로 입구") || t.contains("고속도로 진입") -> 101
            t.contains("도시고속도로 입구") || t.contains("도시고속도로 진입") -> 111
            t.contains("도시고속도로 출구") || t.contains("도시고속도로 진출") -> 114
            // v6.8 (B-05): `IC 출구`도 출구 코드로
            t.contains("고속도로 출구") || t.contains("고속도로 진출") || Regex("IC\\s*출구").containsMatchIn(t) || t.contains("IC출구") -> 104
            else -> 0
        }
    }

    private fun decimate(points: List<Waypoint>, maxPoints: Int): List<Waypoint> {
        if (points.size <= maxPoints) return points
        val stride = (points.size + maxPoints - 1) / maxPoints
        val out = ArrayList<Waypoint>(maxPoints + 1)
        var i = 0
        while (i < points.size) {
            out.add(points[i])
            i += stride
        }
        if (out.last() != points.last()) out.add(points.last())
        return out
    }
}
