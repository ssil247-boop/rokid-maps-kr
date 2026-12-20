package com.rokid.hud.phone

/**
 * v6.0 P0-1: **도착 판정 2중 게이트** — 순수 Kotlin 규칙(JVM 단위 테스트 대상).
 *
 * 기존(v5.9)은 목적지 핀까지 직선거리 반경(일반 30m · 집/회사 100m) 하나만 보면 즉시 도착 처리해
 *  - 옆 도로 25m 통과 중에도 도착,
 *  - GPS 앞쪽 오차·점프로 30~50m 밖에서 도착,
 *  - 5km/h 서행에서는 이동 게이트가 안 열려 도착 자체가 안 되고,
 *  - 집/회사는 100m 반경 때문에 출발하자마자 도착
 * 이 생겼다.
 *
 * v6.0 확정 규칙(설계 기준 #3):
 *  - **핀 + 경로끝 2중 조건**: 핀(목적지 좌표)까지 직선거리 ≤ 반경 AND 경로 끝까지 남은 거리 ≤ 경로끝 반경.
 *  - **감속/정차 확인**: 일반은 감속(약 14km/h 이하) 2틱 연속, 집/회사는 정차(약 5km/h 이하) 2틱 연속.
 *  - 비현실적 속도(점프) fix 는 무시.
 *  - 일반 반경 15m, 집/회사 60m.
 */
object ArrivalGatePolicy {

    /** 일반 목적지 핀 반경(m) — 기존 30m → 15m */
    const val DEFAULT_RADIUS_M = 15.0
    /** 등록된 집·회사 핀 반경(m) — 기존 100m → 60m */
    const val HOME_WORK_RADIUS_M = 60.0
    /** 일반 목적지 경로 끝 반경(m) — 경로선 누적 거리 기준 */
    const val ROUTE_END_DEFAULT_M = 25.0
    /** 집·회사 경로 끝 반경(m) */
    const val ROUTE_END_HOME_WORK_M = 70.0
    /** 일반 감속 기준(m/s) — 약 14.4km/h */
    const val SLOW_SPEED_MPS = 4.0
    /** 집·회사 정차 기준(m/s) — 약 5.4km/h */
    const val STOP_SPEED_MPS = 1.5
    /** 일반 연속 확인 틱 수 */
    const val DEFAULT_CONFIRM_TICKS = 2
    /** 집·회사 연속 확인 틱 수 */
    const val HOME_WORK_CONFIRM_TICKS = 2
    /** 이보다 빠른 순간 속도는 GPS 점프로 보고 무시(m/s, 약 250km/h) */
    const val MAX_PLAUSIBLE_SPEED_MPS = 70.0

    fun radiusM(isHomeWork: Boolean): Double =
        if (isHomeWork) HOME_WORK_RADIUS_M else DEFAULT_RADIUS_M

    fun routeEndRadiusM(isHomeWork: Boolean): Double =
        if (isHomeWork) ROUTE_END_HOME_WORK_M else ROUTE_END_DEFAULT_M

    fun requiredTicks(isHomeWork: Boolean): Int =
        if (isHomeWork) HOME_WORK_CONFIRM_TICKS else DEFAULT_CONFIRM_TICKS

    /** 속도가 감속/정차 기준 안인가 — 속도를 모르면(음수) 정지로 본다. */
    fun isSlowOrStopped(speedMps: Double, isHomeWork: Boolean): Boolean {
        if (!speedMps.isFinite()) return false
        if (speedMps < 0.0) return true
        val limit = if (isHomeWork) STOP_SPEED_MPS else SLOW_SPEED_MPS
        return speedMps <= limit
    }

    fun isPlausibleSpeed(speedMps: Double): Boolean =
        !speedMps.isFinite() || speedMps <= MAX_PLAUSIBLE_SPEED_MPS

    /**
     * 도착 판정 상태기 — 매 fix 마다 [onFix] 를 부르고 true 가 나오면 도착 처리한다.
     */
    class Tracker {
        private var slowTicks = 0
        /** 마지막으로 확인된 연속 감속/정차 틱 수(테스트·진단용) */
        val confirmedTicks: Int get() = slowTicks

        fun reset() {
            slowTicks = 0
        }

        /**
         * @param distToPinM 목적지 핀까지 직선거리(m)
         * @param remainingRouteM 경로 끝까지 남은 경로 거리(m, 모르면 NaN)
         * @param speedMps 지금 속도(m/s, 모르면 음수)
         * @param isHomeWork 등록된 집·회사 목적지인지
         * @param stepNearEnd 현재 스텝이 경로 마지막 부근인지
         * @return 도착 확정 여부
         */
        fun onFix(
            distToPinM: Double,
            remainingRouteM: Double,
            speedMps: Double,
            isHomeWork: Boolean,
            stepNearEnd: Boolean
        ): Boolean {
            if (!distToPinM.isFinite() || distToPinM < 0.0) { slowTicks = 0; return false }
            if (!isPlausibleSpeed(speedMps)) { slowTicks = 0; return false }
            val withinPin = distToPinM <= radiusM(isHomeWork)
            val withinRouteEnd = remainingRouteM.isFinite() && remainingRouteM >= 0.0 &&
                remainingRouteM <= routeEndRadiusM(isHomeWork)
            if (!withinPin || !withinRouteEnd || !stepNearEnd) {
                slowTicks = 0
                return false
            }
            if (!isSlowOrStopped(speedMps, isHomeWork)) {
                // 아직 빠르다(통과 중) — 확인 틱을 새로 센다
                slowTicks = 0
                return false
            }
            slowTicks++
            return slowTicks >= requiredTicks(isHomeWork)
        }
    }
}
