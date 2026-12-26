package com.rokid.hud.shared.guide

/**
 * v0.81 (UNDERPASS-DIRECTION-GUARD-01): **지하차도 반대편 진입로 오안내 방지** — 순수 Kotlin.
 *
 * 음성 제보(`feedback_1798261712798`, 장제로 37.537196 126.734239):
 * `"지하차도는 반대편에서 진입로임 현 위치에는 들어가는 위치 없음"`.
 *
 * 실제 OSM 구조(2026-12-26 확인):
 *  - 장제로 지하차도 way(`tunnel=yes, layer=-1, lanes=4, oneway=no`)는 남(37.536944)→북(37.538992) 구간.
 *  - 차량은 그 **구간 한가운데 옆 지상 도로**를 남쪽으로 달리고 있었다(진입로가 아닌 위치).
 *  - 기존 코드는 지하차도 중심까지 거리(88m ≤ 150m)만 보고 "지하차도 좌측 옆길"을 안내했다.
 *
 * 이제 OSM 지하차도 근접 안내는 다음을 모두 만족할 때만 한다.
 *  1. 차량이 지하차도 **구간(polyline span)의 안쪽 옆**에 나란히 있지 않다 — 구간 안이면 진입로가 아니므로 안내하지 않는다.
 *  2. 진행 방향 **앞쪽**에 있는 가장 가까운 **포털(way 끝점)**이 [PORTAL_RANGE_M](150m) 안이다.
 *  3. `oneway` 지하차도가 진행 방향과 **반대**(>90°)가 아니다(반대편 진입로).
 *  지하차도 형상(포털 좌표)을 모르면 기존 동작(안내)으로 폴백한다 — 지어내지 않는다.
 *
 * v0.82 (#6 ROUTE-DIRECTION-GUARD-ALL-01): 계산 본체를 [RouteDirectionGuardPolicy.spanGuides] 로 일반화했다
 * (고가·대교·터널·고속도로 진입로에도 같은 규칙). 진행 방위를 모르면(NaN) 가드를 건너뛰고(폴백 안내),
 * 경계 150.0m 앞도 범위 안(eps)으로 본다. 여러 후보(쌍굴) 지하차도 중 **방향이 맞는 후보**를 고른다([chooseGuideable]).
 */
object UnderpassDirectionGuardPolicy {

    /** 진입로(포털)로 인정하는 거리(m) */
    const val PORTAL_RANGE_M = RouteDirectionGuardPolicy.PORTAL_RANGE_M
    /** 차량이 구간 양 끝 포털에서 이 거리(m) 안이면 '구간 안'으로 보지 않는다(포털 바로 옆은 허용) */
    const val PORTAL_EDGE_MARGIN_M = RouteDirectionGuardPolicy.PORTAL_EDGE_MARGIN_M
    /** 진행 방향 '앞쪽'으로 보는 최소 코사인(약 ±87°) */
    const val AHEAD_MIN_COS = RouteDirectionGuardPolicy.AHEAD_MIN_COS
    /** 지하차도 최소 길이(m) — 이보다 짧으면 형상 정보를 믿지 않는다 */
    const val MIN_SPAN_M = RouteDirectionGuardPolicy.MIN_SPAN_M

    /**
     * 지금 진행 방향([travelDeg])에서 이 지하차도를 근접 안내(진입/옆길)로 보여도 되는가.
     * 포털 좌표를 모르면 true(기존 동작 폴백). 방위 미상(NaN)도 true(오차단 방지).
     * @param oneway 지하차도 way 가 oneway 인가(방향이 p1→p2 로 고정)
     */
    fun shouldGuide(
        carLat: Double,
        carLng: Double,
        travelDeg: Double,
        p1Lat: Double,
        p1Lng: Double,
        p2Lat: Double,
        p2Lng: Double,
        oneway: Boolean,
        portalRangeM: Double = PORTAL_RANGE_M
    ): Boolean = RouteDirectionGuardPolicy.spanGuides(
        carLat, carLng, travelDeg, p1Lat, p1Lng, p2Lat, p2Lng, oneway, portalRangeM
    )

    /** 쌍굴 등 지하차도 후보 하나 — [com.rokid.hud.phone.RoadFeatureClient] 가 OSM way 별로 만든다. */
    data class Candidate(
        val name: String,
        val nearLat: Double,
        val nearLng: Double,
        val distM: Double,
        val bearingDeg: Double,
        val p1Lat: Double,
        val p1Lng: Double,
        val p2Lat: Double,
        val p2Lng: Double,
        val oneway: Boolean
    )

    /**
     * v0.82 (#6): 후보 여럿 중 **진행 방향이 맞는(shouldGuide) 가장 가까운 후보**를 고른다.
     * 방향이 맞는 후보가 없으면 null(반대편·구간 안쪽 옆만 있으면 안내하지 않는다).
     */
    fun chooseGuideable(
        candidates: List<Candidate>,
        carLat: Double,
        carLng: Double,
        travelDeg: Double,
        portalRangeM: Double = PORTAL_RANGE_M
    ): Candidate? {
        if (candidates.isEmpty()) return null
        return candidates
            .filter { shouldGuide(carLat, carLng, travelDeg, it.p1Lat, it.p1Lng, it.p2Lat, it.p2Lng, it.oneway, portalRangeM) }
            .minByOrNull { it.distM }
    }
}
