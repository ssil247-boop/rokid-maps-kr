package com.rokid.hud.shared.guide

/**
 * v5.9 (1): **속도별 탄력 표시 정책** — 차선·방향 화살표를 "몇 km 전"부터 고정 거리로 일찍 띄우지 않고,
 * 지금 주행 속도로 그 지점에 도달하기까지 남은 시간(초)에 맞춰 표시 시작 거리를 탄력적으로 바꾼다.
 *
 *  - 교차로 방향(AR 화살표) 전환: `LEAD_SEC 4.5초` × 속도, 30m~160m 로 제한.
 *    · 50 km/h → 약 63m (v5.8의 고정 60m와 비슷)
 *    · 100 km/h → 약 125m (고속에서 더 일찍 준비)
 *    · 20 km/h → 30m (저속에서는 늦게)
 *  - 차선 안내 표시: `LANE_LEAD_SEC 8.0초` × 속도, 60m~350m 로 제한.
 *    · 50 km/h → 약 111m — 예전처럼 몇 km 전부터 차선을 띄우지 않는다.
 *    · 100 km/h → 약 222m.
 *  - 속도를 모르면(음수·NaN) 도심 기본 50 km/h 로 본다.
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
object ElasticDisplayPolicy {

    /** 속도를 모를 때 가정하는 도심 주행 속도(km/h) */
    const val DEFAULT_SPEED_KMH = 50.0
    /** v6.2: 교차로 방향(AR) 전환을 준비하는 시간(초) — 4.5 → 7.0초(교차로 진입 전 여유 있게 미리 표시) */
    const val TURN_LEAD_SEC = 7.0
    /** v6.2: 저속·정체에서도 교차로 80m 전부터는 AR 화살표를 유지한다(기존 30m) */
    const val TURN_MIN_RANGE_M = 80.0
    /** v6.2: 고속에서도 220m 이상 멀리 띄우지 않는다(원거리 4~5km 직진은 그대로 숨김) */
    const val TURN_MAX_RANGE_M = 220.0
    /** v6.2: 1Hz GPS 양자화·전송 지연 보상용 전방 예측 시간(초) — 최대 0.5초 앞선 거리로 게이트 판정 */
    const val FORWARD_PREDICT_SEC = 0.5
    /** 차선 안내를 띄우기 시작하는 시간(초) */
    const val LANE_LEAD_SEC = 8.0
    const val LANE_MIN_RANGE_M = 60.0
    const val LANE_MAX_RANGE_M = 350.0
    /** 완만한 꺾임·차선 유지·합류 유도 화살표 리드 시간(초) */
    const val LANE_CHANGE_LEAD_SEC = 9.0
    const val LANE_CHANGE_MIN_RANGE_M = 70.0
    const val LANE_CHANGE_MAX_RANGE_M = 380.0

    /** 속도(km/h)를 유효값으로 정리 — 모르면 도심 기본값. */
    fun effectiveSpeedKmh(speedKmh: Double): Double =
        if (!speedKmh.isFinite() || speedKmh <= 0.0) DEFAULT_SPEED_KMH else speedKmh.coerceIn(5.0, 200.0)

    private fun leadRangeM(speedKmh: Double, sec: Double, minM: Double, maxM: Double): Double =
        (effectiveSpeedKmh(speedKmh) / 3.6 * sec).coerceIn(minM, maxM)

    /** 교차로 좌·우회전·유턴 AR 화살표를 전환하기 시작하는 거리(m). */
    fun turnRangeM(speedKmh: Double): Double =
        leadRangeM(speedKmh, TURN_LEAD_SEC, TURN_MIN_RANGE_M, TURN_MAX_RANGE_M)

    /** 차선 안내(차선 화살표·차선 박스)를 띄우기 시작하는 거리(m). */
    fun laneRangeM(speedKmh: Double): Double =
        leadRangeM(speedKmh, LANE_LEAD_SEC, LANE_MIN_RANGE_M, LANE_MAX_RANGE_M)

    /** 완만한 꺾임·차선 유지·합류 유도 화살표를 띄우기 시작하는 거리(m). */
    fun laneChangeRangeM(speedKmh: Double): Double =
        leadRangeM(speedKmh, LANE_CHANGE_LEAD_SEC, LANE_CHANGE_MIN_RANGE_M, LANE_CHANGE_MAX_RANGE_M)

    /** v6.2: 0.5초 뒤 예상 거리(m) = 현재 거리 − 속도×0.5초. 이미 지났으면 0으로 둔다. */
    fun predictedDistM(distM: Double, speedKmh: Double): Double {
        if (!distM.isFinite()) return distM
        val v = if (speedKmh.isFinite() && speedKmh > 0.0) effectiveSpeedKmh(speedKmh) / 3.6 else 0.0
        return (distM - v * FORWARD_PREDICT_SEC).coerceAtLeast(0.0)
    }

    /** 거리(m)가 교차로 방향 전환 범위 안인가. 거리를 모르면(-1·NaN) false.
     *  v6.2: 전방 0.5초 예측 거리로 판정해 1Hz 지연을 보상한다. */
    fun withinTurnRange(speedKmh: Double, distM: Double): Boolean =
        distM.isFinite() && distM >= 0.0 && predictedDistM(distM, speedKmh) <= turnRangeM(speedKmh)

    /** 거리(m)가 차선 안내 범위 안인가. 거리를 모르면(-1·NaN) true(기존처럼 표시). */
    fun withinLaneRange(speedKmh: Double, distM: Double): Boolean {
        if (!distM.isFinite() || distM < 0.0) return true
        return distM <= laneRangeM(speedKmh)
    }

    /** 거리(m)가 차선변경 유도 범위 안인가. */
    fun withinLaneChangeRange(speedKmh: Double, distM: Double): Boolean =
        distM.isFinite() && distM >= 0.0 && distM <= laneChangeRangeM(speedKmh)

    /**
     * v6.0 P0-4: 안내 방향(stateManeuver)을 **탄력 거리 안에서만** 회전으로 보낸다 — 밖은 "straight".
     * 4.6km 전부터 좌회전 화살표가 3분할 중앙을 차지하던 문제를 막는다.
     * 도착·출발·직진 등 회전이 아닌 방향은 그대로 두고, 거리를 모르면(음수·NaN) 기존표현을 유지한다.
     */
    fun gatedManeuverForDisplay(maneuver: String, distM: Double, speedKmh: Double): String {
        if (maneuver.isBlank()) return maneuver
        val m = maneuver.lowercase(java.util.Locale.US)
        if (m.contains("arrive") || m.contains("depart") || m.contains("start") ||
            m.contains("straight") || m.contains("continue")) return maneuver
        if (!distM.isFinite() || distM < 0.0) return maneuver
        val lane = m.contains("slight") || m.contains("keep") || m.contains("merge") || m.contains("lane")
        val within = if (lane) withinLaneChangeRange(speedKmh, predictedDistM(distM, speedKmh)) else withinTurnRange(speedKmh, distM)
        return if (within) maneuver else "straight"
    }
}
