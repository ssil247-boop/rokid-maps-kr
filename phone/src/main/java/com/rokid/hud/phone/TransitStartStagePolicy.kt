package com.rokid.hud.phone

/**
 * v3.7 **대중교통 길안내 시작 단계 자동 판단** — 첫 스텝이 도보(`WALK`)여도 무조건 도보 안내부터
 * 시작하지 않고, 현재 GPS 위치·속도·정확도와 첫 승차 정류장/역까지 거리를 보고 시작 단계를 고른다.
 *
 * 사용자 지시(2026-12-18): *"대중교동시 무조건 도보먼저 아냐. 버스정류장 등 거리,치값,gps등 확인판단"*
 *
 * | 시작 단계 | 조건 | 안내 |
 * | --- | --- | --- |
 * | [TransitStartStage.ALREADY_RIDING] | 도보 초과 속도(≥ [TransitAutoBoardingPolicy.FAST_SPEED_MPS])로 노선 방향 이동 중 | 도보 스텝을 건너뛰고 즉시 승차 중(`bus`/`subway` 아이콘 + 남은 정류장 카운트다운 + 탑승 확인 음성) |
 * | [TransitStartStage.AT_STOP_WAIT] | 현재 GPS가 첫 승차 정류장/역 반경([AT_STOP_RADIUS_M] + 정확도 보정) 안 | `도보로 이동 후…` 생략, 즉시 도착·승차 대기(`bus`/`subway` 아이콘 + 실시간 도착 조회·음성 + `○○정류장에 도착했습니다. … 탑승하세요.`) |
 * | [TransitStartStage.WALK] | 승차 정류장/역까지 실제로 걸어가야 함(> 반경) 또는 위치를 모름 | 기존 도보(`walking` 아이콘 + `도보로 ○○미터 약 N분 이동 후…`) |
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`TransitStartStagePolicyTest`)로 검증한다.
 */
enum class TransitStartStage {
    /** 정류장/역까지 실제로 걸어가야 한다 — 기존 도보 안내로 시작 */
    WALK,
    /** 이미 승차 정류장/역 반경 안 — 도보 안내 없이 승차 대기(실시간 도착 안내)로 시작 */
    AT_STOP_WAIT,
    /** 이미 도보 초과 속도로 노선 방향 이동 중 — 도보 스텝을 건너뛰고 승차 중으로 시작 */
    ALREADY_RIDING
}

/** 시작 단계 판단에 쓰는 현재 GPS·거리 표본. */
data class TransitStartSample(
    /** 현재 GPS 위치를 알고 있는가 */
    val hasFix: Boolean,
    /** 첫 승차 정류장/역까지 거리(m) — 모르면 NaN */
    val distanceToBoardStopM: Double,
    /** GPS 속도(m/s) — 모르면 음수 */
    val speedMps: Double,
    /** GPS 정확도(m) — 0 이하면 모름 */
    val accuracyM: Float = 0f,
    /** 승차 정류장/역에서 노선 진행 방향으로 이동한 거리(m) — 뒤면 음수, 모르면 NaN */
    val routeProgressM: Double = Double.NaN
)

object TransitStartStagePolicy {

    /** 이미 정류장/역에 있다고 보는 기본 반경(m) */
    const val AT_STOP_RADIUS_M = 45.0

    /** GPS 정확도 때문에 넓혀 주는 최대 보정(m) — 정확도 ±20m 면 반경 65m 까지 인정 */
    const val MAX_ACCURACY_PADDING_M = 30.0

    /** GPS 정확도 보정을 더한 정류장/역 도착 반경(m). */
    fun effectiveRadiusM(accuracyM: Float): Double {
        val pad = if (accuracyM.isFinite() && accuracyM > 0f) {
            accuracyM.coerceAtMost(MAX_ACCURACY_PADDING_M.toFloat()).toDouble()
        } else 0.0
        return AT_STOP_RADIUS_M + pad
    }

    /** 이미 도보 초과 속도로 노선 방향 이동 중인가. */
    fun isAlreadyRiding(sample: TransitStartSample): Boolean {
        if (!sample.hasFix) return false
        val accurate = sample.accuracyM <= 0f || sample.accuracyM <= TransitAutoBoardingPolicy.MAX_ACCURACY_M
        val fast = accurate && sample.speedMps.isFinite() && sample.speedMps >= TransitAutoBoardingPolicy.FAST_SPEED_MPS
        // 노선 방향을 모르면(방위 NaN) 속도만으로 판단한다.
        val along = !sample.routeProgressM.isFinite() || sample.routeProgressM >= 0.0
        return fast && along
    }

    /** GPS 위치·속도·정확도·정류장 거리로 시작 단계를 고른다. */
    fun decide(sample: TransitStartSample): TransitStartStage {
        if (!sample.hasFix) return TransitStartStage.WALK
        if (isAlreadyRiding(sample)) return TransitStartStage.ALREADY_RIDING
        if (sample.distanceToBoardStopM.isFinite() &&
            sample.distanceToBoardStopM <= effectiveRadiusM(sample.accuracyM)
        ) return TransitStartStage.AT_STOP_WAIT
        return TransitStartStage.WALK
    }
}
