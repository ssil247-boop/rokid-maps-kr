package com.rokid.hud.shared.guide

import kotlin.math.abs

/**
 * v0.87 (REROUTE-OFFROUTE-HEADING-UP-01): **경로이탈·재경로 중 Heading-Up(실제 이동방향 위쪽) 유지** 정책 — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-28 12:39): *"경로이탈 시 이탈 후 실제 진행방향을 위쪽(12시)으로 이동 — 이동방향에 맞게 지도 회전 유지"*.
 *
 * 기존에는 경로를 벗어나면 매칭 경로 접선 방위가 없거나 옛 경로 방위로 남아 지도가 북쪽/옛 방향으로 되돌아갔다.
 * 이 정책은:
 *  - **경로이탈·재경로 중**에는 경로 접선 대신 **실제 차량 이동 방위(GPS/IMU)** 를 우선한다.
 *  - 이동 방위가 유효하지 않으면 직전 유효 방위, 그것도 없으면 경로 접선.
 *  - 정지·저속([LOW_SPEED_MPS] 미만)에서는 후보가 직전 방위와 [LOW_SPEED_HYSTERESIS_DEG] 넘게 다르면
 *    GPS 노이즈로 보고 직전 방위를 유지한다(떨림 방지 히스테리시스).
 *  - 자차 화살표는 지도 회전각(−방위) 위에서 항상 12시(0°)를 가리킨다([arrowAngleDeg]).
 */
object OffRouteHeadingPolicy {

    /** 저속 판정(m/s) — 이보다 느리면 방위 노이즈로 본다 */
    const val LOW_SPEED_MPS = 2.0f
    /** 저속에서 방위 후보를 버리는 차이(도) */
    const val LOW_SPEED_HYSTERESIS_DEG = 35.0
    /** 중속 이상에서 방위 후보를 버리는 최소 차이(도) — 완전 반대만 차단 */
    const val HIGH_SPEED_HYSTERESIS_DEG = 150.0

    /** 경로이탈·재경로 중인가 — 이때는 경로 접선 대신 실제 이동 방위를 쓴다. */
    fun prefersMovementHeading(offRoute: Boolean, rerouting: Boolean): Boolean = offRoute || rerouting

    /**
     * 화면·안경에 보낼 진행 방위를 고른다.
     * @param routeBearing 경로 매칭 접선 방위(모르면 음수/NaN)
     * @param movementBearing 실제 GPS/IMU 이동 방위(모르면 음수/NaN)
     * @param speedMps 현재 속도(m/s, 모르면 음수)
     * @param previousValid 이전 유효 방위(없으면 음수)
     * @param offRoute 경로이탈 상태
     * @param rerouting 재경로 계산 중
     */
    fun selectBearing(
        routeBearing: Float,
        movementBearing: Float,
        speedMps: Float,
        previousValid: Float,
        offRoute: Boolean,
        rerouting: Boolean
    ): Float {
        val validMove = HeadingUpPolicy.isValidBearing(movementBearing)
        val validRoute = HeadingUpPolicy.isValidBearing(routeBearing)
        val hasPrev = HeadingUpPolicy.isValidBearing(previousValid)
        val preferred = if (prefersMovementHeading(offRoute, rerouting)) {
            when {
                validMove -> movementBearing
                validRoute -> routeBearing
                else -> -1f
            }
        } else {
            when {
                validRoute -> routeBearing
                validMove -> movementBearing
                else -> -1f
            }
        }
        if (!HeadingUpPolicy.isValidBearing(preferred)) return if (hasPrev) previousValid else 0f
        if (preferred == previousValid) return preferred
        if (hasPrev) {
            val delta = abs(HeadingUpPolicy.signedDeltaDeg(previousValid.toDouble(), preferred.toDouble()))
            val sp = if (speedMps.isFinite() && speedMps >= 0f) speedMps else -1f
            // 저속·속도 미상(정지)에서는 큰 방위 점프를 거부(정지 중 제자리 노이즈 방지)
            if (sp < LOW_SPEED_MPS && delta > LOW_SPEED_HYSTERESIS_DEG && delta < 360.0 - LOW_SPEED_HYSTERESIS_DEG) {
                return previousValid
            }
            if (sp >= LOW_SPEED_MPS && delta > HIGH_SPEED_HYSTERESIS_DEG) return previousValid
        }
        return HeadingUpPolicy.normalizeDeg(preferred.toDouble()).toFloat()
    }

    /**
     * 안경 HUD 그리기용 방위 평활 + 저속 히스테리시스.
     * 후보가 정지 중 크게 튀면 직전 표시 방위를 유지하고, 아니면 시간상수 기반 지수 평활한다.
     */
    fun stepDisplayBearing(
        currentDeg: Float,
        candidateDeg: Float,
        speedMps: Float,
        dtMs: Long,
        tauMs: Double = HeadingUpPolicy.BEARING_SMOOTH_TAU_MS
    ): Float {
        if (!HeadingUpPolicy.isValidBearing(candidateDeg)) return currentDeg
        if (HeadingUpPolicy.isValidBearing(currentDeg)) {
            val delta = abs(HeadingUpPolicy.signedDeltaDeg(currentDeg.toDouble(), candidateDeg.toDouble()))
            val sp = if (speedMps.isFinite() && speedMps >= 0f) speedMps else -1f
            if (sp < LOW_SPEED_MPS && delta > LOW_SPEED_HYSTERESIS_DEG && delta < 360.0 - LOW_SPEED_HYSTERESIS_DEG) {
                return currentDeg
            }
            return HeadingUpPolicy.smoothBearingDegDt(
                currentDeg.toDouble(), candidateDeg.toDouble(), dtMs, tauMs
            ).toFloat()
        }
        return HeadingUpPolicy.normalizeDeg(candidateDeg.toDouble()).toFloat()
    }

    /**
     * Heading-Up 지도에서 자차 화살표가 가리킬 화면 각도(도) — [mapBearingDeg] 는 지도가 위로 두는 방위(= 진행 방위)다.
     * 지도 회전각은 `-mapBearingDeg` 이므로 `진행 방위 − mapBearingDeg = 0` → 화살표가 항상 12시(0°)를 가리킨다.
     * 경로이탈 중에도 같은 식이라 화살표가 위쪽을 유지한다.
     */
    fun arrowAngleDeg(bearingDeg: Float, mapBearingDeg: Float): Float {
        if (!bearingDeg.isFinite() || !mapBearingDeg.isFinite()) return 0f
        return HeadingUpPolicy.signedDeltaDeg(mapBearingDeg.toDouble(), bearingDeg.toDouble()).toFloat()
    }

    /** 12시(위쪽)를 가리키는가 — 화살표 각도 허용 오차 [toleranceDeg]. */
    fun pointsToTwelve(arrowAngleDeg: Float, toleranceDeg: Float = 12f): Boolean {
        if (!arrowAngleDeg.isFinite()) return false
        val d = abs(HeadingUpPolicy.normalizeSigned(arrowAngleDeg.toDouble()))
        return d <= toleranceDeg || d >= 360.0 - toleranceDeg
    }
}
