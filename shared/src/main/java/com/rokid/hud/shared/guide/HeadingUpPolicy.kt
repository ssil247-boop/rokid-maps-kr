package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v3.6 **Heading-Up(진행 방향 위쪽) 지도 회전** 규칙 — 폰 지도와 안경 미니 지도가 같은 계산을 쓴다.
 *
 * 사용자 요청(2026-12-18): *"지도는 좌회전,우회전등 방향 전환시 방향을 위로 바꿔. 지도 고정말구"*
 *
 * - 지도는 진행 방위 [bearingDeg] 만큼 **반대쪽으로**(-bearingDeg) 돌려 진행 방향이 항상 화면 위를 향한다.
 * - 방위가 갑자기 바뀌어도(좌·우회전) 한 번에 튀지 않고 짧은 쪽 호를 따라 [maxStepDeg] 씩 부드럽게 돈다.
 * - 정지·데드밴드 중 받은 0°(또는 잘못된 값)는 **직전 유효 방위**를 유지한다 — 지도가 북쪽으로 튀지 않는다.
 * - 자차 화살표는 진행 방향을 그대로 가리키므로 지도가 돌아간 만큼 화살표는 위(0°)를 향한다.
 *
 * 안드로이드에 의존하지 않는 순수 함수라 JVM 단위 테스트로 검증한다(`HeadingUpPolicyTest`).
 */
object HeadingUpPolicy {

    /** 이보다 느리면(정지·데드밴드, m/s) 방위를 새로 잡지 않고 직전 유효 방위를 유지한다. */
    const val STOP_SPEED_MPS = 0.8f

    /** 방위(도)를 0~360 으로 정규화. */
    fun normalizeDeg(deg: Double): Double {
        if (!deg.isFinite()) return 0.0
        var d = deg % 360.0
        if (d < 0.0) d += 360.0
        return d
    }

    /** 두 방위의 최단 차이(−180~+180, +면 시계 방향). */
    fun signedDeltaDeg(fromDeg: Double, toDeg: Double): Double {
        if (!fromDeg.isFinite() || !toDeg.isFinite()) return 0.0
        var d = (toDeg - fromDeg) % 360.0
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return d
    }

    /** 유효한 방위인가 — 음수·NaN·무한대는 '모름'. 0°(정북)는 유효하다. */
    fun isValidBearing(deg: Float): Boolean = deg.isFinite() && deg >= 0f && deg <= 360f

    /**
     * 새로 받은 방위를 받아들일지 정한다.
     * - 후보가 유효하지 않거나(음수·NaN) 데드밴드 유지 중이면 → 직전 유효 방위.
     * - 속도를 아는데 정지권([STOP_SPEED_MPS] 미만)이고 후보가 직전 방위와 60° 넘게 다르면 → 직전 유효 방위
     *   (제자리 GPS 노이즈로 지도가 0°·임의 방향으로 튀지 않게).
     * - 직전 방위가 없으면 유효한 후보를 그대로 쓴다.
     */
    fun resolveBearing(
        previousValidDeg: Float,
        candidateDeg: Float,
        speedMps: Float = -1f,
        deadbandHeld: Boolean = false
    ): Float {
        val hasPrev = isValidBearing(previousValidDeg)
        val validCandidate = isValidBearing(candidateDeg)
        if (!validCandidate) return if (hasPrev) previousValidDeg else 0f
        if (deadbandHeld && hasPrev) return previousValidDeg
        if (hasPrev && speedMps >= 0f && speedMps < STOP_SPEED_MPS) {
            val delta = abs(signedDeltaDeg(previousValidDeg.toDouble(), candidateDeg.toDouble()))
            if (delta > 60.0) return previousValidDeg
        }
        return normalizeDeg(candidateDeg.toDouble()).toFloat()
    }

    /** 지도 캔버스 회전각(도) — 진행 방위의 반대. 예: 동쪽(90°)으로 가면 지도를 −90° 돌려 동쪽이 위로 간다. */
    fun mapRotationDeg(bearingDeg: Double): Double = normalizeSigned(-normalizeDeg(bearingDeg))

    /** −180~+180 범위로 접은 각. */
    fun normalizeSigned(deg: Double): Double {
        var d = deg % 360.0
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return d
    }

    /**
     * 지도 회전각을 목표(−방위) 쪽으로 [maxStepDeg] 만큼만 옮긴다 — 좌·우회전 때 지도가 부드럽게 돈다.
     * @param currentMapDeg 지금 지도 회전각(도, 캔버스 회전값)
     * @param targetBearingDeg 목표 진행 방위(도)
     * @return 다음 지도 회전각(도, −180~+180 정규화)
     */
    fun stepMapRotationDeg(currentMapDeg: Double, targetBearingDeg: Double, maxStepDeg: Double = 12.0): Double {
        if (!currentMapDeg.isFinite() || !targetBearingDeg.isFinite()) return currentMapDeg
        val target = mapRotationDeg(targetBearingDeg)
        val delta = signedDeltaDeg(currentMapDeg, target)
        if (abs(delta) <= maxStepDeg) return target
        return normalizeSigned(currentMapDeg + if (delta > 0) maxStepDeg else -maxStepDeg)
    }

    /**
     * v5.9 (3): **탄력 지도 회전** — 목표(−방위) 쪽으로 지수 감쇠(시간상수 [tauMs]) 만큼 다가가되,
     * 한 번에 [maxStepDeg] 를 넘지 않는다. 회전이 클수록 탄력적으로 빠르게, 작을수록 부드럽게 따라간다.
     *
     * @param currentMapDeg 지금 지도 회전각(도, 캔버스 회전값)
     * @param targetBearingDeg 목표 진행 방위(도)
     * @param dtMs 지난 갱신 이후 경과(ms) — 1..1000 으로 자른다
     * @param tauMs 시간 상수(ms, 기본 380ms — 반감기 약 0.26초)
     * @param maxStepDeg 갱신 한 번의 최대 회전(도, 기본 22°) — 급회전에도 튀지 않는다
     */
    fun elasticMapRotationDeg(
        currentMapDeg: Double,
        targetBearingDeg: Double,
        dtMs: Long,
        tauMs: Double = 380.0,
        maxStepDeg: Double = 22.0
    ): Double {
        if (!currentMapDeg.isFinite() || !targetBearingDeg.isFinite()) return currentMapDeg
        val target = mapRotationDeg(targetBearingDeg)
        val delta = signedDeltaDeg(currentMapDeg, target)
        if (abs(delta) < 0.05) return target
        val dt = dtMs.coerceIn(1L, 1000L).toDouble()
        val tau = if (tauMs.isFinite() && tauMs > 1.0) tauMs else 380.0
        var step = delta * (1.0 - kotlin.math.exp(-dt / tau))
        val maxS = if (maxStepDeg.isFinite() && maxStepDeg > 0.0) maxStepDeg else 22.0
        if (abs(step) > maxS) step = if (step > 0) maxS else -maxS
        return normalizeSigned(currentMapDeg + step)
    }

    /**
     * v5.9 (4): 지도 회전각(캔버스 회전값)에 맞춰 **자차 마커에 넣을 회전값**.
     * osmdroid 마커는 화면에서 `-지도회전 - 마커회전` 만큼 돌아가므로 `-지도회전` 을 넣어야
     * 화살표가 늘 위(진행 방향)를 가리킨다.
     */
    fun markerRotationDegForMap(mapOrientationDeg: Double): Double =
        if (mapOrientationDeg.isFinite()) -mapOrientationDeg else 0.0

    /** v5.9 (3): 북쪽 나침반 뷰를 지도 회전각과 같은 방향으로 돌릴 회전값(도). */
    fun compassRotationDegForMap(mapOrientationDeg: Double): Double =
        if (mapOrientationDeg.isFinite()) mapOrientationDeg else 0.0

    /** 두 방위를 짧은 쪽으로 [alpha] 만큼 섞는다(지도 부드러운 회전·방위 평활). */
    fun smoothBearingDeg(prevDeg: Double, targetDeg: Double, alpha: Double): Double {
        if (!prevDeg.isFinite()) return normalizeDeg(targetDeg)
        if (!targetDeg.isFinite()) return normalizeDeg(prevDeg)
        val a = alpha.coerceIn(0.0, 1.0)
        return normalizeDeg(prevDeg + signedDeltaDeg(prevDeg, targetDeg) * a)
    }

    /** v6.0 P3-06/G5-04: 안경 방위 평활의 시간 상수(ms) — 그리기 간격(dt) 기준 지수 평활 */
    const val BEARING_SMOOTH_TAU_MS = 90.0

    /**
     * v6.0 P3-06/G5-04: **그리기 간격(dtMs) 기반** 방위 평활 — 60fps(16ms)든 1Hz(1000ms)든 같은 시간 상수로 수렴한다.
     * 기존 프레임 횟수(alpha 0.35) 기준은 AR 루프가 꺼지면 1Hz 그리기에서 90° 회전이 7초나 지연됐다.
     */
    fun smoothBearingDegDt(
        prevDeg: Double,
        targetDeg: Double,
        dtMs: Long,
        tauMs: Double = BEARING_SMOOTH_TAU_MS
    ): Double {
        if (!prevDeg.isFinite()) return normalizeDeg(targetDeg)
        if (!targetDeg.isFinite()) return normalizeDeg(prevDeg)
        val dt = dtMs.coerceAtLeast(1L).toDouble()
        val tau = if (tauMs.isFinite() && tauMs > 1.0) tauMs else BEARING_SMOOTH_TAU_MS
        val alpha = 1.0 - kotlin.math.exp(-dt / tau)
        return smoothBearingDeg(prevDeg, targetDeg, alpha)
    }

    /** 현재 진행 방위로 화면에 그릴 지도 회전각을 정수 도로(디버그·테스트용). */
    fun rotationRounded(bearingDeg: Double): Int = mapRotationDeg(bearingDeg).roundToInt()
}
