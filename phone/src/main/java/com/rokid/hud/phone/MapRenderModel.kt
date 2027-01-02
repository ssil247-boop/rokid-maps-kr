package com.rokid.hud.phone

import com.rokid.hud.shared.guide.RouteStylePolicy
import com.rokid.hud.shared.guide.TrafficInfoPolicy
import com.rokid.hud.shared.protocol.Waypoint
import java.util.Locale

/**
 * v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`) — **렌더러 중립 지도 모델** (순수 Kotlin, JVM 테스트 대상).
 *
 * osmdroid(기존 OSM) 듀얼 엔진과 MapLibre(벡터지도 3D)가 **같은 입력**을 쓰도록 경로선(케이싱/코어/도보 도트/교통 3색),
 * 진행 방향 화살표(▲), 내 위치 마커, 출구·회전 등 마커를 엔진중립 데이터로 만든다.
 * 실주행(`onRouteCalculated`)·기본 모의주행(`onDemoStarted`)·`fromRoute` 모의주행은 모두 같은
 * `currentRouteWaypoints`·`currentRouteResult` 를 채우므로, 이 빌더 하나를 거치면 **3경로 패리티**가 유지된다.
 *
 * GeoJSON 직렬화([featureCollectionLines] 등)도 순수 문자열로 만들어 JVM 에서 검증한다.
 */
data class MapLatLng(val lat: Double, val lng: Double)

enum class MapLineKind(val key: String) {
    ROUTE_CASING("casing"),
    ROUTE_CORE("core"),
    WALK_DOT("walk"),
    TRAFFIC_SLOW("traffic_slow"),
    TRAFFIC_DELAY("traffic_delay"),
    TRAFFIC_JAM("traffic_jam")
}

data class MapLine(val kind: MapLineKind, val points: List<MapLatLng>)

data class MapArrow(
    val lat: Double,
    val lng: Double,
    val bearingDeg: Double,
    /** 화살촉 삼각형 — tip, left, right 순서 */
    val triangle: List<MapLatLng>
)

/** 지도 위 점 마커 — 내 위치·장소 핀·대중교통 정류장·랜드마크·아파트·다음 회전/출구. */
data class MapMarker(
    val id: String,
    val kind: String,
    val lat: Double,
    val lng: Double,
    val label: String = "",
    /** 내 위치 화살표의 진행 방위(도, 0=북) */
    val headingDeg: Double = 0.0
) {
    companion object {
        const val KIND_USER = "user"
        const val KIND_PLACE = "place"
        const val KIND_EXIT = "exit"
        const val KIND_TURN = "turn"
    }
}

/** 폴리곤 오버레이 — 장소 건물 윤곽(3단) · 주변 대형 건물 외곽선. */
data class MapPolygon(val kind: String, val level: Int, val points: List<MapLatLng>)

data class MapRouteModel(
    val lines: List<MapLine> = emptyList(),
    val arrows: List<MapArrow> = emptyList(),
    val hasWalking: Boolean = false,
    val hasDriving: Boolean = false
) {
    fun isEmpty(): Boolean = lines.isEmpty() && arrows.isEmpty()

    /** 동일 경로·동일 스타일인지 비교하기 위한 서명 — 엔진 전달 시 변경 없으면 다시 그리지 않는다. */
    fun signature(): String = buildString {
        for (l in lines) {
            append(l.kind.key).append(':').append(l.points.size)
            l.points.firstOrNull()?.let { append('@').append(q(it.lat)).append(',').append(q(it.lng)) }
            append(';')
        }
        append("a=").append(arrows.size)
    }

    private fun q(v: Double): String = String.format(Locale.US, "%.5f", v)
}

/** 한 시점의 지도 화면 전체 상태 — 두 엔진(OSM/벡터) 모두 이 모델을 같은 순서로 받는다. */
data class MapScreenModel(
    val engine: MapEngine,
    val style: MapStyleKind,
    val route: MapRouteModel = MapRouteModel(),
    val idleRoute: List<MapLatLng> = emptyList(),
    val user: MapMarker? = null,
    val markers: List<MapMarker> = emptyList(),
    val polygons: List<MapPolygon> = emptyList()
)

object MapRenderModelBuilder {

    /**
     * 경로 모델 — 기존 `MainActivity.updateNavMap()` 의 osmdroid Polyline/Polygon 규칙을 그대로 옮긴 SSOT.
     *  - 도보 구간: `#2B7BFF` 점선 도트(굵기 14px) 1겹
     *  - 차량·대중교통 실선: 짙은 남색 케이싱(30px) + 밝은 파란 코어(17px)
     *  - 차량 + 실시간 교통: 혼잡 구간(서행 주황·지체 진주황·정체 빨강)을 코어+4px(21px) 로 덧그림
     *  - 실선 구간 위 방향 화살표(▲ 흰색 삼각형, 55m 간격·최대 90개)
     */
    fun routeModel(
        waypoints: List<Waypoint>,
        walkingMask: BooleanArray,
        drivingTraffic: Boolean,
        trafficRanges: String?
    ): MapRouteModel {
        val n = waypoints.size
        if (n < 2) return MapRouteModel()
        val segCount = n - 1
        val mask = BooleanArray(segCount) { i -> walkingMask.getOrElse(i) { false } }
        val lines = ArrayList<MapLine>()
        var hasWalking = false
        var hasDriving = false
        for (span in RouteStylePolicy.spans(mask)) {
            val pts = waypoints.subList(span.startSeg, span.endSeg + 2).map { MapLatLng(it.latitude, it.longitude) }
            if (pts.size < 2) continue
            if (span.walking) {
                hasWalking = true
                lines.add(MapLine(MapLineKind.WALK_DOT, pts))
            } else {
                hasDriving = true
                lines.add(MapLine(MapLineKind.ROUTE_CASING, pts))
                lines.add(MapLine(MapLineKind.ROUTE_CORE, pts))
            }
        }
        if (drivingTraffic && segCount >= 1 && mask.any { !it }) {
            for (ts in TrafficInfoPolicy.congestedSpans(trafficRanges, segCount)) {
                val a = ts.startSeg.coerceIn(0, segCount - 1)
                val b = ts.endSeg.coerceIn(a, segCount - 1)
                val pts = waypoints.subList(a, b + 2).map { MapLatLng(it.latitude, it.longitude) }
                if (pts.size < 2) continue
                val kind = when (TrafficInfoPolicy.normalizeLevel(ts.level)) {
                    TrafficInfoPolicy.LEVEL_JAM -> MapLineKind.TRAFFIC_JAM
                    TrafficInfoPolicy.LEVEL_DELAY -> MapLineKind.TRAFFIC_DELAY
                    else -> MapLineKind.TRAFFIC_SLOW
                }
                lines.add(MapLine(kind, pts))
            }
        }
        val arrows = ArrayList<MapArrow>()
        for (span in RouteStylePolicy.spans(mask)) {
            if (span.walking) continue
            val pts = waypoints.subList(span.startSeg, span.endSeg + 2)
            for (arrow in PhoneNavMapPolicy.arrowsAlong(pts)) {
                val tri = PhoneNavMapPolicy.arrowTriangle(arrow).map { MapLatLng(it.latitude, it.longitude) }
                arrows.add(MapArrow(arrow.lat, arrow.lng, arrow.bearingDeg, tri))
            }
        }
        return MapRouteModel(lines, arrows, hasWalking, hasDriving)
    }

    /**
     * 실주행·모의주행·`fromRoute` 가 공통으로 쓰는 진입점 — `MainActivity.updateNavMap()` 이 이 함수 하나만 호출한다.
     * [result] 와 [waypoints] 크기가 같을 때만 결과의 도보 구간/교통 구간을 쓰고, 아니면 [travelModeKey]·[fallbackTrafficRanges] 로 폴백.
     */
    fun routeModelFor(
        waypoints: List<Waypoint>,
        result: RouteResult?,
        travelModeKey: String,
        fallbackTrafficRanges: String?
    ): MapRouteModel {
        if (waypoints.size < 2) return MapRouteModel()
        val trafficMode = travelModeKey.trim().lowercase(Locale.US)
        val mask: BooleanArray = when {
            result != null && result.waypoints.size == waypoints.size -> PhoneNavMapPolicy.walkingSegments(result)
            trafficMode == "walking" -> BooleanArray(waypoints.size - 1) { true }
            else -> BooleanArray(waypoints.size - 1)
        }
        val trafficStr = if (result != null && result.waypoints.size == waypoints.size) result.trafficRanges
        else fallbackTrafficRanges.orEmpty()
        return routeModel(waypoints, mask, trafficMode == "driving", trafficStr)
    }

    /** 유휴(안내 전) 선택 경로선 — `#2F80ED` 12px ROUND. */
    fun idleRoute(waypoints: List<Waypoint>): List<MapLatLng> =
        if (waypoints.size < 2) emptyList() else waypoints.map { MapLatLng(it.latitude, it.longitude) }

    /** 내 위치 마커 — 위치 미수신((0,0))이면 null(바다 위에 띄우지 않는다). */
    fun userMarker(lat: Double, lng: Double, headingDeg: Double, visible: Boolean): MapMarker? {
        if (!visible || !MapDefaultCenterPolicy.isValid(lat, lng)) return null
        return MapMarker(MapMarker.KIND_USER, MapMarker.KIND_USER, lat, lng, "", headingDeg)
    }

    /**
     * 다음 회전/출구 지점 — 출구·회전 안내를 지도 위에 표시하기 위한 마커(3경로 공용).
     * [steps] 의 [stepIndex] 스텝 종료 좌표가 다음 회전 지점이다(없으면 null — 추정 생성 금지).
     */
    fun nextTurnMarker(
        steps: List<NavigationStep>,
        stepIndex: Int,
        fallbackLat: Double = 0.0,
        fallbackLng: Double = 0.0,
        maneuver: String = ""
    ): MapMarker? {
        val st = steps.getOrNull(stepIndex) ?: return null
        val lat = if (st.locationLat != 0.0 || st.locationLng != 0.0) st.locationLat else fallbackLat
        val lng = if (st.locationLat != 0.0 || st.locationLng != 0.0) st.locationLng else fallbackLng
        if (!MapDefaultCenterPolicy.isValid(lat, lng)) return null
        val m = maneuver.trim().lowercase(Locale.US)
        val isExit = m == "ramp" || m == "exit" || m.contains("highway") || m == "merge"
        val kind = if (isExit) MapMarker.KIND_EXIT else MapMarker.KIND_TURN
        return MapMarker("next:$stepIndex", kind, lat, lng, st.instruction.take(24))
    }

    // ── GeoJSON 직렬화 (MapLibre GeoJsonSource 입력 — 순수 문자열) ─────────────

    private fun esc(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append(String.format(Locale.US, "\\u%04x", c.code)) else append(c)
            }
        }
    }

    private fun latLng(lat: Double, lng: Double): String =
        String.format(Locale.US, "[%.6f,%.6f]", lng, lat)

    private fun lineString(points: List<MapLatLng>): String =
        points.joinToString(",", "[", "]") { latLng(it.lat, it.lng) }

    /** 라인 종류 하나만 골라 FeatureCollection 문자열로 — MapLibre `GeoJsonSource.setGeoJson(String)`. */
    fun featureCollectionLines(model: MapRouteModel, kind: MapLineKind): String {
        val sb = StringBuilder()
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (line in model.lines) {
            if (line.kind != kind || line.points.size < 2) continue
            if (!first) sb.append(',')
            first = false
            sb.append("{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"LineString\",\"coordinates\":")
            sb.append(lineString(line.points)).append("}}")
        }
        sb.append("]}")
        return sb.toString()
    }

    fun featureCollectionArrows(model: MapRouteModel): String {
        val sb = StringBuilder()
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (a in model.arrows) {
            if (a.triangle.size < 3) continue
            if (!first) sb.append(',')
            first = false
            sb.append("{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[")
            sb.append(a.triangle.joinToString(",", "[", "]") { latLng(it.lat, it.lng) })
            sb.append("]}}")
        }
        sb.append("]}")
        return sb.toString()
    }

    fun featureCollectionIdleRoute(points: List<MapLatLng>): String =
        if (points.size < 2) "{\"type\":\"FeatureCollection\",\"features\":[]}"
        else "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"LineString\",\"coordinates\":${lineString(points)}}}]}"

    /** 점 마커 FeatureCollection — 속성 `kind`·`label`·`icon`·`hdg`. */
    fun featureCollectionMarkers(markers: List<MapMarker>, iconPrefix: String = "balni-poi-"): String {
        val sb = StringBuilder()
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (m in markers) {
            if (!first) sb.append(',')
            first = false
            val icon = when {
                m.kind == MapMarker.KIND_USER -> "balni-user-arrow"
                else -> iconPrefix + m.kind
            }
            sb.append("{\"type\":\"Feature\",\"properties\":{\"id\":\"").append(esc(m.id))
            sb.append("\",\"kind\":\"").append(esc(m.kind))
            sb.append("\",\"label\":\"").append(esc(m.label))
            sb.append("\",\"icon\":\"").append(esc(icon))
            sb.append("\",\"hdg\":").append(String.format(Locale.US, "%.1f", m.headingDeg))
            sb.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":").append(latLng(m.lat, m.lng)).append("}}")
        }
        sb.append("]}")
        return sb.toString()
    }

    /** 폴리곤 FeatureCollection — 속성 `kind`·`level`. */
    fun featureCollectionPolygons(polys: List<MapPolygon>): String {
        val sb = StringBuilder()
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (p in polys) {
            if (p.points.size < 3) continue
            if (!first) sb.append(',')
            first = false
            sb.append("{\"type\":\"Feature\",\"properties\":{\"kind\":\"").append(esc(p.kind))
            sb.append("\",\"level\":").append(p.level).append("},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[")
            sb.append(p.points.joinToString(",", "[", "]") { latLng(it.lat, it.lng) })
            if (p.points.first() != p.points.last()) sb.append(',').append(latLng(p.points.first().lat, p.points.first().lng))
            sb.append("]}}")
        }
        sb.append("]}")
        return sb.toString()
    }
}
