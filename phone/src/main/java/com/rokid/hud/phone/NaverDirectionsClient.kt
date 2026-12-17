package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * NAVER Maps Directions 5 — 자동차 길찾기.
 * GET https://maps.apigw.ntruss.com/map-direction/v1/driving?start=lon,lat&goal=lon,lat&option=traoptimal&lang=ko
 *
 * 응답의 `route.traoptimal[0]`에서 summary(총 거리·소요시간), path(경로 좌표), guide(분기점 안내)를
 * 파싱해 기존 내비게이션 스텝/폴리라인 형식으로 변환한다.
 * 네이버 길찾기는 차량 경로만 제공한다(도보·대중교통은 TMAP/ODsay/Google/OSRM 사용).
 */
object NaverDirectionsClient {

    fun getRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        clientId: String,
        clientSecret: String,
        /** v2.22: 경유지(최대 5곳) — 네이버 길찾기 `waypoints` 파라미터(`경도,위도:경도,위도`). */
        via: List<Waypoint> = emptyList()
    ): RouteResult {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw RouteApiKeyRequiredException("네이버 지도 Client ID/Secret이 없습니다. '경로 API 설정'에서 입력해 주세요.")
        }
        val q = "/map-direction/v1/driving" +
            "?start=${fromLng},${fromLat}" +
            "&goal=${toLng},${toLat}" +
            (if (via.isEmpty()) "" else "&waypoints=" + via.take(5).joinToString(":") {
                String.format(java.util.Locale.US, "%.7f,%.7f", it.longitude, it.latitude)
            }) +
            "&option=traoptimal&lang=ko"
        val body = NaverApi.getJson(q, clientId, clientSecret)
        return parse(body, TravelMode.DRIVING)
    }

    private fun parse(body: String, mode: TravelMode): RouteResult {
        val json = JSONObject(body)
        val code = json.optInt("code", 0)
        if (code != 0) {
            val msg = json.optString("message", "").ifBlank { "경로를 찾지 못했습니다." }
            throw RuntimeException("네이버 길찾기 실패($code): $msg")
        }
        val route = json.optJSONObject("route") ?: throw RuntimeException("네이버 길찾기 응답 오류")
        val best: JSONObject = (
            route.optJSONArray("traoptimal")?.optJSONObject(0)
                ?: route.optJSONArray("trafast")?.optJSONObject(0)
                ?: route.optJSONArray("tracomfort")?.optJSONObject(0)
            ) ?: throw RuntimeException("네이버 길찾기 경로가 비어 있습니다.")

        val summary = best.optJSONObject("summary") ?: JSONObject()
        val totalDistance = summary.optDouble("distance", 0.0)
        val totalDuration = summary.optDouble("duration", 0.0) / 1000.0 // ms -> s

        val pathPoints = ArrayList<Waypoint>()
        val pathArr = best.optJSONArray("path")
        if (pathArr != null) {
            for (i in 0 until pathArr.length()) {
                val p = pathArr.optJSONArray(i) ?: continue
                if (p.length() < 2) continue
                val wp = Waypoint(p.getDouble(1), p.getDouble(0))
                if (pathPoints.isEmpty() || pathPoints.last() != wp) pathPoints.add(wp)
            }
        }
        if (pathPoints.isEmpty()) throw RuntimeException("네이버 경로 좌표가 비어 있습니다.")

        val guides = best.optJSONArray("guide") ?: JSONArray()
        val steps = ArrayList<NavigationStep>()

        // 출발 지점 안내
        val firstGuideIndex = if (guides.length() > 0) guides.getJSONObject(0).optInt("pointIndex", 0) else 0
        if (firstGuideIndex > 0) {
            val start = pathPoints[0]
            steps.add(NavigationStep("출발", "depart", 0.0, 0.0, start.latitude, start.longitude))
        }

        for (i in 0 until guides.length()) {
            val g = guides.getJSONObject(i)
            val idx = g.optInt("pointIndex", 0).coerceIn(0, pathPoints.size - 1)
            val p = pathPoints[idx]
            val type = g.optInt("type", 1)
            val text = g.optString("instructions", "").trim()
            val dist = g.optDouble("distance", 0.0)
            val durSec = g.optDouble("duration", 0.0) / 1000.0
            val isArrive = type == 88
            val isDepart = i == 0 && firstGuideIndex == 0
            val instruction = when {
                isArrive -> "목적지 도착"
                isDepart -> if (text.isBlank()) "출발" else "출발 — $text"
                text.isBlank() -> guideLabel(type)
                else -> "${guideLabel(type)} — $text"
            }
            steps.add(
                NavigationStep(
                    instruction = instruction,
                    maneuver = if (isArrive) "arrive" else if (isDepart) "depart" else guideManeuver(type),
                    distance = if (isArrive) 0.0 else dist,
                    duration = if (isArrive) 0.0 else durSec,
                    locationLat = p.latitude,
                    locationLng = p.longitude
                )
            )
        }

        if (steps.none { it.maneuver == "arrive" }) {
            val last = pathPoints.last()
            steps.add(NavigationStep("목적지 도착", "arrive", 0.0, 0.0, last.latitude, last.longitude))
        }

        return RouteResult(decimate(pathPoints), steps, totalDistance, totalDuration, mode.key)
    }

    /** Directions 5 분기점 안내 코드 → 짧은 한국어 라벨 */
    private fun guideLabel(type: Int): String = when (type) {
        1 -> "직진"
        2, 8 -> "좌회전"
        3 -> "우회전"
        4, 11, 12, 13 -> "왼쪽 방향"
        5, 14, 15, 16 -> "오른쪽 방향"
        6 -> "U턴"
        21, 91 -> "회전교차로 직진"
        22, 92 -> "회전교차로 U턴"
        in 23..27, in 93..97 -> "회전교차로 좌측"
        in 28..34, in 98..104 -> "회전교차로 우측"
        41 -> "왼쪽 도로 진입"
        42 -> "오른쪽 도로 진입"
        47 -> "휴게소 진입"
        48, 49 -> "페리항로"
        in 50..56, 75, 78 -> "고속도로 진입/진출"
        in 57..74, 76, 77, 79, 80 -> "고속도로 진입/진출"
        81, 82 -> "본선 합류"
        87 -> "경유지"
        121, 122, 123 -> "톨게이트"
        else -> "진행"
    }

    private fun guideManeuver(type: Int): String = when (type) {
        2, 8 -> "left"
        3 -> "right"
        4, 11, 12, 13 -> "slight_left"
        5, 14, 15, 16 -> "slight_right"
        6, 22, 92 -> "uturn"
        in 21..34, in 91..104 -> "roundabout"
        41 -> "fork"
        42 -> "fork"
        81, 82 -> "merge"
        in 50..80 -> "ramp"
        else -> "straight"
    }

    private fun decimate(points: List<Waypoint>): List<Waypoint> {
        if (points.size <= 500) return points
        val stride = (points.size + 499) / 500
        val out = points.filterIndexed { idx, _ -> idx % stride == 0 }.toMutableList()
        if (out.last() != points.last()) out.add(points.last())
        return out
    }
}
