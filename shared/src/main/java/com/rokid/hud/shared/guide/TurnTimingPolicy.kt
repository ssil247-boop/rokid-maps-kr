package com.rokid.hud.shared.guide

/**
 * v0.91 (#2 SPEED-ADAPTIVE-TURN-TIMING-01): **속도 × 도달 시간(TTC) 탄력 회전 안내·화살표 전환 정책** — 단일 출처.
 *
 * 기존에는 음성(고정 300/50m)·지하차도(300/100m)·고속(500/150m)·중앙 화살표(300~1000m)·AR(7초, 80~220m)·
 * 차선(8초, 60~350m)이 **서로 다른 5세트 임계**를 써서 음성 시점과 HUD 화살표 전환 시점이 따로 놀았다.
 *
 *  - 사전 안내: `max(기본거리, 속도 × [ADVANCE_SEC] 13초)`, 상한 [ADVANCE_MAX_M] 1km
 *  - 시점(직전) 안내: `max(기본임박거리, 속도 × [AT_TURN_SEC] 5초)`, 상한 [AT_TURN_MAX_M] 250m
 *  - HUD 방향 화살표 전환: **시점 안내와 같은 거리**([atTurnRangeM]) — 말이 나오는 순간 화살표도 바뀐다
 *  - 차선 표시: `max(시점거리, 속도 × 8초)` (60~350m)
 *  - AR: `max(시점거리, 속도 × 7초)` (80~220m)
 *
 * 속도를 모르면(NaN·0 이하) 기존 고정 기본거리를 그대로 돌려준다(호환).
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
object TurnTimingPolicy {

    /** 사전 안내를 시작하는 도달 시간(초) — 12~15초 범위의 중앙값 */
    const val ADVANCE_SEC = 13.0
    /** 시점(직전) 안내·화살표 전환 도달 시간(초) — 4~6초 범위의 중앙값 */
    const val AT_TURN_SEC = 5.0
    /** 차선 안내 표시 도달 시간(초) */
    const val LANE_SEC = 8.0
    /** AR 화살표 도달 시간(초) */
    const val AR_SEC = 7.0

    const val ADVANCE_MAX_M = 1000.0
    const val AT_TURN_MAX_M = 250.0
    const val LANE_MIN_M = 60.0
    const val LANE_MAX_M = 350.0
    const val AR_MIN_M = 80.0
    const val AR_MAX_M = 220.0

    /** 기본(고정) 거리 — 일반도로 / 고속도로 */
    const val GENERAL_ADVANCE_M = 300.0
    const val GENERAL_AT_TURN_M = 50.0
    const val HIGHWAY_ADVANCE_M = 500.0
    const val HIGHWAY_AT_TURN_M = 150.0
    const val HIGHWAY_FORK_ADVANCE_M = 1000.0

    private fun mps(speedKmh: Double): Double {
        if (!speedKmh.isFinite() || speedKmh <= 0.0) return Double.NaN
        return speedKmh.coerceIn(5.0, 200.0) / 3.6
    }

    /** 사전 안내 거리(m) = clamp(max(base, 속도×13s), base, 1000). */
    fun advanceRangeM(baseM: Double, speedKmh: Double): Double {
        val v = mps(speedKmh)
        if (v.isNaN()) return baseM
        return (v * ADVANCE_SEC).coerceAtLeast(baseM).coerceAtMost(maxOf(baseM, ADVANCE_MAX_M))
    }

    /** 시점(직전) 안내·방향 화살표 전환 거리(m) = clamp(max(base, 속도×5s), base, 250). */
    fun atTurnRangeM(baseM: Double, speedKmh: Double): Double {
        val v = mps(speedKmh)
        if (v.isNaN()) return baseM
        return (v * AT_TURN_SEC).coerceAtLeast(baseM).coerceAtMost(maxOf(baseM, AT_TURN_MAX_M))
    }

    /** 차선 표시 거리(m) = clamp(max(시점거리, 속도×8s), 60, 350). */
    fun laneRangeM(speedKmh: Double, atTurnBaseM: Double = GENERAL_AT_TURN_M): Double {
        val v = mps(speedKmh)
        if (v.isNaN()) return (ElasticDisplayPolicy.effectiveSpeedKmh(speedKmh) / 3.6 * LANE_SEC).coerceIn(LANE_MIN_M, LANE_MAX_M)
        return (v * LANE_SEC).coerceAtLeast(atTurnRangeM(atTurnBaseM, speedKmh)).coerceIn(LANE_MIN_M, LANE_MAX_M)
    }

    /** AR 화살표 거리(m) = clamp(max(시점거리, 속도×7s), 80, 220). */
    fun arRangeM(speedKmh: Double, atTurnBaseM: Double = GENERAL_AT_TURN_M): Double {
        val v = mps(speedKmh)
        if (v.isNaN()) return (ElasticDisplayPolicy.effectiveSpeedKmh(speedKmh) / 3.6 * AR_SEC).coerceIn(AR_MIN_M, AR_MAX_M)
        return (v * AR_SEC).coerceAtLeast(atTurnRangeM(atTurnBaseM, speedKmh)).coerceIn(AR_MIN_M, AR_MAX_M)
    }
}
