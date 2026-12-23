package com.rokid.hud.shared.guide

/**
 * v6.7 (5): **고속도로 출구 탄력 안내 거리** — 주행 속도가 높을수록 더 일찍 출구를 알린다.
 *
 * 사용자 지시(2026-12-23): *"고속도로 출구(나가는 경우) 그림 명확히 표시 + 몇 km 전부터 나가는지
 * 속도에 맞게 탄력적 안내 (예: 80~100km/h↑일 때 2km·1km·500m 등)"*.
 *
 *  - 고속(80km/h 이상): 2km → 1km → 500m
 *  - 중속(50~79km/h):   1km → 500m → 300m
 *  - 저속(50km/h 미만) 또는 속도 미상: 500m → 250m
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
object HighwayExitPolicy {

    const val HIGH_SPEED_KMH = 80f
    const val MID_SPEED_KMH = 50f

    /** 속도(km/h)에 맞는 출구 안내 단계 거리(m) — 먼 곳부터. */
    fun stageDistancesM(speedKmh: Float): List<Int> = when {
        !speedKmh.isFinite() || speedKmh < 0f -> listOf(500, 250)
        speedKmh >= HIGH_SPEED_KMH -> listOf(2000, 1000, 500)
        speedKmh >= MID_SPEED_KMH -> listOf(1000, 500, 300)
        else -> listOf(500, 250)
    }

    /** 출구 사전 안내를 시작하는 최대 거리(m). */
    fun advanceRangeM(speedKmh: Float): Int = stageDistancesM(speedKmh).maxOrNull() ?: 500

    /** 거리(m)에 도달했을 때 아직 안내하지 않은 단계 중 가장 가까운(작은) 것. 없으면 null.
     *  v6.8 (B-01): 실제 남은 거리(distM)보다 이미 멀리 지나온 단계는 선택하지 않는다.
     *  예: 950m 에서 아직 아무 단계도 안 읽었으면 2km 가 아니라 1km 단계를 고른다.
     *  속도 회복으로 더 먼 단계(2km)가 새로 열렸을 때도 이미 지나온 단계(1km·500m)는 소진 처리하고
     *  실제 남은 거리로만 안내한다. */
    fun nextStage(stageDistances: List<Int>, distM: Double, alreadyAnnounced: Set<Int>): Int? {
        if (!distM.isFinite() || distM < 0.0) return null
        return stageDistances.filter { it !in alreadyAnnounced && distM <= it }.minOrNull()
    }

    /**
     * v6.8 (B-01): [chosen] 보다 먼 단계들 — 이미 이번 단계를 지나왔으므로 다시 발화하지 않도록 소진 처리한다.
     * 예: 1.05km에서 1km 단계를 읽었으면 2km 단계는 건너뛴 것으로 표시한다(속도 회복 시 "2km 앞" 재발화 금지).
     */
    fun fartherStages(stageDistances: List<Int>, chosen: Int): List<Int> =
        stageDistances.filter { it > chosen }
}
