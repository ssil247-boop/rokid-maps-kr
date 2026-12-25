package com.rokid.hud.shared.guide

/**
 * v0.79 (JUNCTION-AUTO-ZOOM-01): **좌회전·우회전 교차로 진입 전 지도 자동 확대 → 통과 후 원래 축척 복귀**.
 *
 * 음성 제보(2026-12-25 20:32, `feedback_1798198353610.json`):
 * `"좌회전등 교차로 교차로 좌회전 등 교차로 진화 시지도 확대 요망 음성 제보"`.
 *
 * v5.0 다이내믹 줌(1.45배)은 있었지만 교차로 직전에 충분히 크게 보이지 않았다. 이 정책은 **좌회전·우회전·
 * 유턴·회전교차로 등 교차로 회전**에서만(직진·도착 제외) 속도에 맞는 진입 거리부터 확대 강도 0→1 을
 * 계산해 안경 미니맵·폰 지도를 최대 [MAX_ZOOM_GAIN] 만큼 더 키운다.
 *
 * - 진입 거리: `100 + 속도(km/h) × 3` m, 120~320m 범위(저속 120m · 50km/h 250m · 80km/h 320m).
 * - 확대 강도: 진입 거리에서 0 → [FULL_ZOOM_AT_M] 30m 안에서 1.
 * - 회전을 통과하면 다음 스텝이 직진이거나 거리가 멀어 `isJunctionApproach=false` → 강도 0 → 원래 축척 복귀.
 * - 안드로이드에 의존하지 않는 순수 정책이라 JVM 단위 테스트로 검증한다.
 */
object JunctionAutoZoomPolicy {

    /** 진입 거리 하한(m) */
    const val MIN_RANGE_M = 120.0
    /** 진입 거리 상한(m) */
    const val MAX_RANGE_M = 320.0
    /** 속도 1km/h 당 진입 거리 가산(m) */
    const val RANGE_PER_KMH = 3.0
    /** 이 거리(m) 안이면 최대 확대(강도 1) */
    const val FULL_ZOOM_AT_M = 30.0
    /** 안경 미니맵 추가 확대 배율 상한 — `1 + MAX_ZOOM_GAIN` = 1.85배 */
    const val MAX_ZOOM_GAIN = 0.85f

    private val JUNCTION_MANEUVERS = listOf(
        "left", "right", "uturn", "u_turn", "u turn", "sharp", "slight",
        "roundabout", "rotary", "fork", "ramp", "merge", "keep", "exit"
    )
    private val JUNCTION_TOKENS = listOf(
        "교차로", "사거리", "삼거리", "오거리", "회전교차로", "로터리"
    )

    /** 속도(km/h)에 따른 교차로 자동 확대 진입 거리(m). */
    fun rangeM(speedKmh: Float): Double {
        val s = if (speedKmh.isFinite() && speedKmh > 0f) speedKmh.toDouble() else 0.0
        return (100.0 + s * RANGE_PER_KMH).coerceIn(MIN_RANGE_M, MAX_RANGE_M)
    }

    /** 이번 스텝이 확대 대상 교차로 회전인가 — 좌/우회전·유턴·회전교차로 등(직진·도착·출발 제외). */
    fun isJunctionTurn(maneuver: String?, instruction: String?): Boolean {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.contains("arrive") || m.contains("depart")) return false
        if (JUNCTION_MANEUVERS.any { m.contains(it) }) return true
        val instr = instruction.orEmpty()
        if (instr.isBlank()) return false
        // 직진 안내문이어도 '○○교차로'처럼 교차로 이름이 들어 있고 좌/우회전 단어가 없으면 제외한다.
        if (m.contains("straight")) return false
        return JUNCTION_TOKENS.any { instr.contains(it) }
    }

    /** 교차로 자동 확대 대상인가 — 회전이고, 거리가 속도별 진입 거리 안(0 포함)일 때. */
    fun isJunctionApproach(
        distM: Double,
        maneuver: String?,
        instruction: String?,
        speedKmh: Float
    ): Boolean {
        if (!distM.isFinite() || distM < 0.0) return false
        if (!isJunctionTurn(maneuver, instruction)) return false
        return distM <= rangeM(speedKmh)
    }

    /** 확대 강도 0..1 — 진입 거리에서 0, [FULL_ZOOM_AT_M] 안에서 1. 대상이 아니면 0. */
    fun zoomLevel(
        distM: Double,
        maneuver: String?,
        instruction: String?,
        speedKmh: Float
    ): Float {
        if (!isJunctionApproach(distM, maneuver, instruction, speedKmh)) return 0f
        val range = rangeM(speedKmh)
        val span = (range - FULL_ZOOM_AT_M).coerceAtLeast(1.0)
        return ((range - distM) / span).coerceIn(0.0, 1.0).toFloat()
    }

    /** 강도(0..1)를 지도 배율에 곱할 배율로 — 1.0 ~ 1.85. */
    fun zoomFactor(level: Float): Float {
        val l = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
        return 1f + MAX_ZOOM_GAIN * l
    }
}
