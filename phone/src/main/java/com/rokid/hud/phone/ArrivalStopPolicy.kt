package com.rokid.hud.phone

/**
 * v0.77 (ARRIVAL-EXIT-01): **도착 판정 보강 — 도심 GPS 오차(3m 초과)에서도 도착이 확정되게**.
 *
 * 실기기 제보(2026-12-25 13:44~13:45):
 *  - `"도착 시 자동으로 대비 종료하도록 할 것"`, `"내비 도착 후에도 계속해서 안내하는 오류"`
 *  - 로그: `maneuver=arrive`, `instrLen=6`(목적지 도착), 정확도 9.9~10.8m, 속도 1.8~5.5km/h — 그런데도 도착이
 *    확정되지 않아 30초 뒤 재탐색(새 경로 `depart`)이 걸려 계속 안내했다.
 *
 * 원인: v0.74 정밀 도착(반경 1m)은 정확도 ≤3m 일 때만이고, 그 밖에는 반경 8m·경로끝 12m·정지 1.2m/s 라
 *  정확도 10m 안팎의 실제 도심 GPS 에서는 목적지 옆을 지나도 좁아 판정이 안 됐다. 또 경로 끝을 조금 지나
 *  `remainingRouteM` 이 음수가 되면 `>= 0` 조건에 걸려 영영 도착으로 보지 않았다.
 *
 *  - 정확도 ≤3m: v0.74 그대로(1m 정밀 반경).
 *  - 정확도 >3m: 반경을 `정확도 × 1.25`(최대 30m)까지 넓히고, 경로 끝은 `-40m`(조금 지나침)까지 인정한다.
 *  - 속도 기준도 오차가 클 때는 3.0m/s(10.8km/h)까지 — 주차장 진입·서행 정차를 도착으로 본다(2틱+1.5초 유지).
 */
object ArrivalStopPolicy {

    /** 정확도 비례 반경 계수 */
    const val ACCURACY_RADIUS_FACTOR = 1.25
    /** 정확도 비례 반경 상한(m) */
    const val MAX_ACCURACY_RADIUS_M = 30.0
    /** 경로 끝을 이만큼 지나쳐도 도착으로 본다(m) */
    const val PASSED_END_GRACE_M = 40.0
    /** 오차가 클 때(정확도 >3m) 허용하는 서행 정차 속도(m/s, 약 10.8km/h) */
    const val ACCURACY_SLOW_SPEED_MPS = 3.0

    /** 오차 반영 도착 반경(m) — 정밀 모드(≤3m)는 [ArrivalGatePolicy.pinRadiusM] 그대로. */
    fun effectiveRadiusM(isHomeWork: Boolean, pinOffRoadM: Double, accuracyM: Double): Double {
        val base = ArrivalGatePolicy.pinRadiusM(isHomeWork, pinOffRoadM, accuracyM)
        if (ArrivalGatePolicy.isPrecisionArrival(accuracyM, isHomeWork)) return base
        if (isHomeWork || !accuracyM.isFinite() || accuracyM <= 0.0) return base
        val scaled = (accuracyM * ACCURACY_RADIUS_FACTOR).coerceAtMost(MAX_ACCURACY_RADIUS_M)
        return maxOf(base, scaled)
    }

    /** 경로 끝 반경(m) — 오차가 크면 같은 비례 반경을 쓴다. */
    fun effectiveRouteEndRadiusM(isHomeWork: Boolean, accuracyM: Double): Double {
        val base = ArrivalGatePolicy.routeEndRadiusM(isHomeWork)
        if (ArrivalGatePolicy.isPrecisionArrival(accuracyM, isHomeWork)) return base
        if (isHomeWork || !accuracyM.isFinite() || accuracyM <= 0.0) return base
        return maxOf(base, (accuracyM * ACCURACY_RADIUS_FACTOR).coerceAtMost(MAX_ACCURACY_RADIUS_M))
    }

    /** 남은 경로 거리가 도착 범위(경로 끝을 조금 지나친 음수 포함)인가. */
    fun remainingRouteOk(remainingRouteM: Double, accuracyM: Double, isHomeWork: Boolean): Boolean {
        if (!remainingRouteM.isFinite()) return false
        val endR = effectiveRouteEndRadiusM(isHomeWork, accuracyM)
        return remainingRouteM >= -PASSED_END_GRACE_M && remainingRouteM <= endR
    }

    /** 정지/감속 기준 속도(m/s) — 정밀 모드(≤3m)는 기존 1.2(집·회사 1.5) 그대로, 오차가 크면 3.0 까지. */
    fun slowSpeedLimitMps(accuracyM: Double, isHomeWork: Boolean): Double {
        if (isHomeWork) return ArrivalGatePolicy.STOP_SPEED_MPS
        if (ArrivalGatePolicy.isPrecisionArrival(accuracyM, isHomeWork)) return ArrivalGatePolicy.SLOW_SPEED_MPS
        if (accuracyM.isFinite() && accuracyM > ArrivalGatePolicy.PRECISION_ACCURACY_M) return ACCURACY_SLOW_SPEED_MPS
        return ArrivalGatePolicy.SLOW_SPEED_MPS
    }
}
