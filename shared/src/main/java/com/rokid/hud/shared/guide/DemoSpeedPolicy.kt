package com.rokid.hud.shared.guide

/**
 * v0.74 (v0.74-DEMO-01): **모의주행 적정 속도 정책** — 모의주행(가상 주행)이 고정/임의 속도가 아니라
 * 실제 주행처럼 도로 제한속도(어린이보호구역 30 · 일반도로 50~60 · 간선 60 · 고속도로 100~110)와
 * 교차로 회전 접근 감속을 반영해 속도를 표시·안내하도록 계산하는 순수 규칙.
 *
 * 사용자 요청(2026-12-24 22:37): *"모의주행시 실주행처럼 적정속도 안내"*
 *
 * - 이동 수단별 기본 속도: 도보 4.5 · 자전거 18 · 버스 26 · 지하철·기차 36 km/h
 * - 차량: 구간 실제 제한속도(보호구역 30·단속카메라 제한속도)가 있으면 그 값,
 *   없으면 도로 종류로 추정 — 고속도로(또는 `고속` 이름) 100, 이름 있는 도로(간선) 60, 그 밖 일반도로 50.
 * - 교차로 경계(구간 끝) 속도 = 인접 두 구간 순항 속도의 최솟값 × 회전 종류 계수
 *   (대각선 0.82 · 좌/우회전 0.55 · 급회전 0.40 · 유턴 0.32 · 회전교차로 0.50) — 회전 직전 감속.
 * - 첫 구간은 순항 속도로 출발(모의주행은 달리는 장면부터), 마지막 주행 구간 끝은 0(도착 정지).
 * - 인접 구간의 끝 속도와 다음 구간의 시작 속도가 같아 속도가 끊기지 않는다.
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 `shared` JVM 단위 테스트로 검증한다.
 */
object DemoSpeedPolicy {

    /** 도보 기본 속도(km/h) */
    const val WALK_KMH = 4.5f
    /** 자전거 기본 속도(km/h) */
    const val BICYCLE_KMH = 18f
    /** 버스·고속버스 승차 기본 속도(km/h) */
    const val TRANSIT_BUS_KMH = 26f
    /** 지하철·기차 승차 기본 속도(km/h) */
    const val TRANSIT_SUBWAY_KMH = 36f
    /** 이름 없는 일반도로(동네길) 추정 속도(km/h) */
    const val GENERAL_ROAD_KMH = 50f
    /** 이름 있는 도로(간선) 추정 속도(km/h) */
    const val ARTERIAL_ROAD_KMH = 60f
    /** 고속도로 추정 속도(km/h) */
    const val HIGHWAY_KMH = 100f
    /** 어린이보호구역 제한속도(km/h) */
    const val SCHOOL_ZONE_KMH = 30
    /** 단속카메라·보호구역에서 맛보는 모의 과속 폭(km/h) — 실제 앱의 경고 체험용 */
    const val OVERSPEED_DEMO_MARGIN_KMH = 8f

    /** 회전 종류별 접근 감속 계수 */
    const val TURN_FACTOR_SLIGHT = 0.82f
    const val TURN_FACTOR_NORMAL = 0.55f
    const val TURN_FACTOR_SHARP = 0.40f
    const val TURN_FACTOR_UTURN = 0.32f
    const val TURN_FACTOR_ROUNDABOUT = 0.50f
    /** 회전 직전 속도 하한(km/h) — 차량 속도가 이 이상일 때만 적용 */
    const val MIN_TURN_SPEED_KMH = 12f
    /** 이 속도 이상인 구간에만 회전 하한을 적용한다(도보·자전거·대중교통 도보 구간은 그대로) */
    const val TURN_FLOOR_APPLY_FROM_KMH = 15f

    /** 구간 하나의 도로 정보 — 속도 계산 입력. */
    data class Leg(
        val maneuver: String = "",
        val roadClass: String = "",
        val roadName: String = "",
        /** 구간 실제 제한속도(km/h). 모르면 -1. */
        val limitKmh: Int = -1,
        val transitType: String = "",
        val riding: Boolean = false
    )

    /** 고속도로(자동차전용도로 포함)인가 — 스텝 도로구분 또는 도로명. */
    fun isHighwayRoad(roadClass: String?, roadName: String?): Boolean {
        val rc = roadClass?.trim()?.lowercase().orEmpty()
        if (rc == "highway" || rc == "expressway" || rc == "motorway") return true
        val n = roadName.orEmpty()
        return n.contains("고속도로") || n.contains("고속") || n.contains("자동차전용")
    }

    /** 지하철·기차 승차 유형인가. */
    fun isSubwayType(transitType: String?): Boolean {
        val t = transitType?.trim()?.lowercase().orEmpty()
        return t.contains("subway") || t.contains("metro") || t.contains("train") || t.contains("rail")
    }

    /**
     * 이 구간의 **도로 제한속도 추정값**(km/h, 표시·판정용) — 실제 제한속도(limitKmh)가 있으면 그것을,
     * 없으면 도로 종류로 추정한다. 도보·자전거·대중교통은 제한속도 개념이 없어 -1.
     */
    fun estimateLimitKmh(leg: Leg, mode: String?): Int {
        if (mode != "driving") return -1
        if (leg.limitKmh > 0) return leg.limitKmh
        return when {
            isHighwayRoad(leg.roadClass, leg.roadName) -> HIGHWAY_KMH.toInt()
            !leg.roadName.isNullOrBlank() -> ARTERIAL_ROAD_KMH.toInt()
            else -> GENERAL_ROAD_KMH.toInt()
        }
    }

    /**
     * 구간 **순항 속도**(km/h) — 제한속도/도로 종류/이동 수단에 맞는 평상시 속도.
     * [leg].limitKmh 가 있으면 그 값(모의 과속 구간은 호출부가 limit+8 을 넘긴다).
     */
    fun cruiseKmh(leg: Leg, mode: String?): Float = when (mode?.trim()?.lowercase()) {
        "walking" -> WALK_KMH
        "bicycle" -> BICYCLE_KMH
        "transit" -> if (leg.riding) {
            if (isSubwayType(leg.transitType)) TRANSIT_SUBWAY_KMH else TRANSIT_BUS_KMH
        } else WALK_KMH
        else -> when {
            leg.limitKmh > 0 -> leg.limitKmh.toFloat()
            isHighwayRoad(leg.roadClass, leg.roadName) -> HIGHWAY_KMH
            !leg.roadName.isNullOrBlank() -> ARTERIAL_ROAD_KMH
            else -> GENERAL_ROAD_KMH
        }
    }

    /** 회전 종류별 접근 감속 계수 — 직진/출발/도착은 1.0(감속 없음). */
    fun turnFactor(maneuver: String?): Float {
        val m = maneuver?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
        if (m.isEmpty()) return 1f
        return when {
            m.contains("uturn") || m.contains("u_turn") -> TURN_FACTOR_UTURN
            m.contains("sharp") -> TURN_FACTOR_SHARP
            m.contains("roundabout") || m.contains("rotary") || m.contains("회전교차로") -> TURN_FACTOR_ROUNDABOUT
            m.contains("slight") || m.contains("keep_left") || m.contains("keep_right") -> TURN_FACTOR_SLIGHT
            m.contains("left") || m.contains("right") -> TURN_FACTOR_NORMAL
            else -> 1f
        }
    }

    /** 회전이면 true(감속이 있는 좌·우·대각·급·유턴·회전교차로). */
    fun isTurn(maneuver: String?): Boolean = turnFactor(maneuver) < 0.999f

    /** 화살표 휘어짐 각도(도) — 0 직진, 음수 왼쪽, 양수 오른쪽, 180 유턴. */
    fun bendDeg(maneuver: String?): Int {
        val m = maneuver?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
        if (m.isEmpty()) return 0
        return when {
            m.contains("uturn") || m.contains("u_turn") -> 180
            m.contains("sharp_left") -> -135
            m.contains("sharp_right") -> 135
            m.contains("slight_left") || m.contains("keep_left") -> -45
            m.contains("slight_right") || m.contains("keep_right") -> 45
            m.contains("left") -> -90
            m.contains("right") -> 90
            else -> 0
        }
    }

    /**
     * 구간별 `[시작 속도, 끝 속도]`(km/h).
     *
     * @param cruises 구간별 순항 속도(각 구간의 도로·수단에 맞는 속도)
     * @param maneuvers 각 구간 **끝**의 회전 안내(그 구간이 다가가는 교차로의 maneuver)
     */
    fun legSpeeds(cruises: FloatArray, maneuvers: List<String?>): Array<FloatArray> {
        val n = cruises.size
        if (n <= 0) return emptyArray()
        val boundary = FloatArray(n + 1)
        boundary[0] = cruises[0].coerceAtLeast(0f)
        for (k in 1 until n) {
            val base = minOf(cruises[k - 1], cruises[k]).coerceAtLeast(0f)
            val factor = turnFactor(maneuvers.getOrNull(k - 1))
            var v = base * factor
            if (base >= TURN_FLOOR_APPLY_FROM_KMH) v = v.coerceAtLeast(MIN_TURN_SPEED_KMH)
            boundary[k] = v.coerceAtMost(base)
        }
        boundary[n] = 0f
        return Array(n) { i ->
            floatArrayOf(boundary[i], boundary[i + 1])
        }
    }
}
