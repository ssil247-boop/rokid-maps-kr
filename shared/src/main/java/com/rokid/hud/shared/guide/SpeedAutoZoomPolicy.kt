package com.rokid.hud.shared.guide

/**
 * v0.81 (MAP-SPEED-AUTO-ZOOM-01 · TURN-ARROW-SPEED-ADAPTIVE-DIST-01): **차량 속도 3구간 통합 정책** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-26 14:11): `"지도크기 차량진행 속도에따라 보기좋게 확대,축소 자동조절"`,
 * 14:21: `"안내방향화살표도 차량속도에 따라 일정거리전 탄력적표시"`.
 *
 * 지도 자동 확대·축소와 방향 화살표 표출 선행 거리가 **같은 3개 속도 구간**을 쓴다.
 *
 * | 구간 | 속도(km/h) | 지도 배율 | 방향 화살표 선행 거리 | 폰 줌 가산 |
 * |------|-----------|-----------|------------------------|-----------|
 * | 저속 `LOW`  | 40 미만   | ×1.22 (확대) | 200m  | +0.30 |
 * | 중속 `MID`  | 40 ~ 80 미만 | ×1.00 (기준) | 500m  |  0    |
 * | 고속 `HIGH` | 80 이상   | ×0.86 (축소) | 800m  | −0.25 |
 *
 * - **히스테리시스 ±5km/h**: 오를 때는 경계+5 이상(45·85), 내릴 때는 경계−5 미만(35·75)에서만 구간이 바뀐다.
 *   경계 부근에서 속도가 흔들려도 지도 배율·화살표가 깜빡이지 않는다.
 * - 교차로 자동 확대([JunctionAutoZoomPolicy])와 겹치면 **교차로 확대가 우선**이다 — 두 배율을 곱하지 않고 큰 쪽을 쓴다.
 * - 정차(0km/h)는 저속 구간으로 본다(정차·시내에서 가까이 크게 보여 교차로·갈래를 확인).
 */
object SpeedAutoZoomPolicy {

    /** 속도 구간 3단계 */
    enum class Tier(val labelKo: String) {
        LOW("저속"), MID("중속"), HIGH("고속")
    }

    /** 저속/중속 경계(km/h) — 이 미만이면 저속 */
    const val LOW_BOUNDARY_KMH = 40.0
    /** 중속/고속 경계(km/h) — 이 이상이면 고속 */
    const val HIGH_BOUNDARY_KMH = 80.0
    /** 구간 전환 히스테리시스(km/h) */
    const val HYSTERESIS_KMH = 5.0

    /** 저속·시내 미니맵 확대 배율(기준 대비) */
    const val LOW_ZOOM_FACTOR = 1.22f
    /** 중속 기준 배율 */
    const val MID_ZOOM_FACTOR = 1.0f
    /** 고속 미니맵 축소 배율(기준 대비) — 전방 경로를 넓게 */
    const val HIGH_ZOOM_FACTOR = 0.86f

    /** 저속 구간 방향 화살표 선행 거리(m) */
    const val LOW_TURN_LOOKAHEAD_M = 200.0
    /** 중속 구간 방향 화살표 선행 거리(m) */
    const val MID_TURN_LOOKAHEAD_M = 500.0
    /** 고속 구간 방향 화살표 선행 거리(m) */
    const val HIGH_TURN_LOOKAHEAD_M = 800.0

    /** 폰 지도 줌 가산 — 저속 확대 */
    const val LOW_PHONE_ZOOM_DELTA = 0.30
    /** 폰 지도 줌 가산 — 고속 축소 */
    const val HIGH_PHONE_ZOOM_DELTA = -0.25

    /** 히스테리시스 없이 속도 하나만으로 구간을 정한다(초기 값·진단용). */
    fun tierFor(speedKmh: Double): Tier = when {
        !speedKmh.isFinite() || speedKmh <= 0.0 -> Tier.LOW
        speedKmh < LOW_BOUNDARY_KMH -> Tier.LOW
        speedKmh < HIGH_BOUNDARY_KMH -> Tier.MID
        else -> Tier.HIGH
    }

    /**
     * 직전 구간([prev])을 알고 있을 때 히스테리시스(±[HYSTERESIS_KMH])를 적용해 이번 구간을 정한다.
     * 속도를 모르면(NaN·무한) 직전 구간을 유지한다.
     */
    fun nextTier(speedKmh: Double, prev: Tier?): Tier {
        if (prev == null) return tierFor(speedKmh)
        if (!speedKmh.isFinite()) return prev
        val s = speedKmh.coerceAtLeast(0.0)
        val h = HYSTERESIS_KMH
        return when (prev) {
            Tier.LOW -> when {
                s >= HIGH_BOUNDARY_KMH + h -> Tier.HIGH
                s >= LOW_BOUNDARY_KMH + h -> Tier.MID
                else -> Tier.LOW
            }
            Tier.MID -> when {
                s >= HIGH_BOUNDARY_KMH + h -> Tier.HIGH
                s < LOW_BOUNDARY_KMH - h -> Tier.LOW
                else -> Tier.MID
            }
            Tier.HIGH -> when {
                s < LOW_BOUNDARY_KMH - h -> Tier.LOW
                s < HIGH_BOUNDARY_KMH - h -> Tier.MID
                else -> Tier.HIGH
            }
        }
    }

    /** 구간별 미니맵 배율(기준 0.7 에 곱하는 값). */
    fun zoomFactor(tier: Tier): Float = when (tier) {
        Tier.LOW -> LOW_ZOOM_FACTOR
        Tier.MID -> MID_ZOOM_FACTOR
        Tier.HIGH -> HIGH_ZOOM_FACTOR
    }

    /** 속도로 바로 구한 미니맵 배율(히스테리시스 없음). */
    fun zoomFactorForSpeed(speedKmh: Double): Float = zoomFactor(tierFor(speedKmh))

    /** 구간별 방향 화살표 표출 선행 거리(m). */
    fun turnLookaheadM(tier: Tier): Double = when (tier) {
        Tier.LOW -> LOW_TURN_LOOKAHEAD_M
        Tier.MID -> MID_TURN_LOOKAHEAD_M
        Tier.HIGH -> HIGH_TURN_LOOKAHEAD_M
    }

    /** 구간별 폰 지도 줌 가산. */
    fun phoneZoomDelta(tier: Tier): Double = when (tier) {
        Tier.LOW -> LOW_PHONE_ZOOM_DELTA
        Tier.MID -> 0.0
        Tier.HIGH -> HIGH_PHONE_ZOOM_DELTA
    }

    /**
     * 속도 자동 확대 배율과 교차로 자동 확대([junctionZoom] 0..1)를 **우선순위 결합**한다.
     * 교차로 확대가 더 크면 교차로 쪽을, 아니면 속도 배율을 쓴다(곱하지 않는다 — 과도한 확대 방지).
     */
    fun combineWithJunction(speedZoomFactor: Float, junctionZoom: Float): Float {
        val sf = if (speedZoomFactor.isFinite()) speedZoomFactor.coerceIn(HIGH_ZOOM_FACTOR - 0.05f, LOW_ZOOM_FACTOR + 0.05f) else 1f
        val jz = if (junctionZoom.isFinite()) junctionZoom.coerceIn(0f, 1f) else 0f
        // 교차로 확대가 없으면 속도 배율 그대로(고속 축소 ×0.86 포함). 교차로 확대가 걸리면 둘 중 큰 쪽.
        if (jz <= 0f) return sf
        return maxOf(sf, JunctionAutoZoomPolicy.zoomFactor(jz))
    }
}
