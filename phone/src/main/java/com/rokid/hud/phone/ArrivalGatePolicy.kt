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
 *
 * v6.1 N-01/N-02 보강:
 *  - **속도 미상(-1f)은 정지가 아니다**: 연속 fix 위치 변화가 [UNKNOWN_SPEED_STOP_DELTA_M] 이하일 때만 정지 틱으로 센다
 *    (`hasSpeed=false` 기기에서 50km/h 통과 2틱 조기 도착 방지).
 *  - **GPS 점프 틱 거부**: 직전 유효 fix 대비 이동이 `속도×dt + 정확도` 를 넘으면 그 틱을 버리고 틱 카운터를 리셋한다
 *    (+28m 점프 2틱으로 조기 확정되던 문제).
 */
object ArrivalGatePolicy {

    /** v6.2: 일반 목적지 핀 반경(m) — 15m → 8m(조기 도착 방지) */
    const val DEFAULT_RADIUS_M = 8.0
    /** 등록된 집·회사 핀 반경(m) — 기존 100m → 60m */
    const val HOME_WORK_RADIUS_M = 60.0
    /** 일반 목적지 경로 끝 반경(m) — v6.2: 25m → 12m(도로 끝에 닿았을 때만) */
    const val ROUTE_END_DEFAULT_M = 12.0
    /** 집·회사 경로 끝 반경(m) */
    const val ROUTE_END_HOME_WORK_M = 70.0
    /** v6.2: 일반 정지 기준(m/s) — 약 4.3km/h(기존 14.4km/h 서행에서 정지로) */
    const val SLOW_SPEED_MPS = 1.2
    /** 집·회사 정차 기준(m/s) — 약 5.4km/h */
    const val STOP_SPEED_MPS = 1.5
    /** v6.2: 후보 진입 뒤 이만큼(ms) 정지를 유지해야 확정한다 */
    const val MIN_STOP_HOLD_MS = 1_500L
    /** v6.2: 이보다 나쁜 정확도(m)의 fix 는 반경을 좁히고 확인 틱·유지 시간을 더 요구한다 */
    const val TRUST_ACCURACY_M = 15.0
    /** v6.2: 핀 오프도로 거리 허용 상한(m) */
    const val PIN_OFF_ROAD_MAX_M = 30.0
    /** 일반 연속 확인 틱 수 */
    const val DEFAULT_CONFIRM_TICKS = 2
    /** 집·회사 연속 확인 틱 수 */
    const val HOME_WORK_CONFIRM_TICKS = 2
    /** 이보다 빠른 순간 속도는 GPS 점프로 보고 무시(m/s, 약 250km/h) */
    const val MAX_PLAUSIBLE_SPEED_MPS = 70.0
    /** v6.1 N-01: 속도 미상(-1f)일 때 정지로 인정할 연속 fix 위치 변화 상한(m) */
    const val UNKNOWN_SPEED_STOP_DELTA_M = 2.0
    /** v6.1 N-02: 점프 허용치 계산에서 속도를 모를 때 가정하는 도심 이동 속도(m/s, 약 54km/h) */
    const val UNKNOWN_SPEED_JUMP_ASSUMPTION_MPS = 15.0
    /** v6.1 N-02: GPS 정확도를 모를 때 기본 허용 오차(m) */
    const val DEFAULT_ACCURACY_ALLOWANCE_M = 5.0
    /** v6.1 N-02: 점프 허용치 최소 여유(m) */
    const val JUMP_MIN_ALLOWANCE_M = 3.0
    /** v6.1 N-02: 이보다 긴 시간 간격은 시간축 재획득으로 보고 점프 판정에서 제외(초) */
    const val MAX_JUMP_DT_SEC = 30.0

    fun radiusM(isHomeWork: Boolean): Double =
        if (isHomeWork) HOME_WORK_RADIUS_M else DEFAULT_RADIUS_M

    fun routeEndRadiusM(isHomeWork: Boolean): Double =
        if (isHomeWork) ROUTE_END_HOME_WORK_M else ROUTE_END_DEFAULT_M

    /**
     * v6.2: 핀 오프도로 거리(도로 중심선→핀)를 고려한 핀 반경.
     *  - 일반: 8m 기준, 핀이 도로에서 오프도로면 `오프도로+3m` 까지 인정(상한 30m).
     *    예: 핀이 도로에서 8m 옆이면 11m → 경로 끝에 닿았을 때만 확정된다.
     *  - 정확도가 15m 보다 나쁘면 반경을 절반으로 좁혀 불확실한 fix 의 우연한 확정을 막는다.
     */
    fun pinRadiusM(
        isHomeWork: Boolean,
        pinOffRoadM: Double = 0.0,
        accuracyM: Double = Double.NaN
    ): Double {
        var r = if (isHomeWork) HOME_WORK_RADIUS_M else {
            if (pinOffRoadM.isFinite() && pinOffRoadM > 0.0) {
                (pinOffRoadM + 3.0).coerceIn(DEFAULT_RADIUS_M, PIN_OFF_ROAD_MAX_M)
            } else DEFAULT_RADIUS_M
        }
        if (!isHomeWork && accuracyM.isFinite() && accuracyM > TRUST_ACCURACY_M) r *= 0.5
        return r
    }

    /** v6.2: 정확도가 나쁜 fix 는 확인 틱·정지 유지 시간을 더 요구한다. */
    fun requiredTicks(isHomeWork: Boolean, accuracyM: Double = Double.NaN): Int {
        val base = if (isHomeWork) HOME_WORK_CONFIRM_TICKS else DEFAULT_CONFIRM_TICKS
        return if (accuracyM.isFinite() && accuracyM > TRUST_ACCURACY_M) base + 2 else base
    }

    /** v6.2: 정지를 이만큼 유지해야 하는지(ms) — 정확도가 나쁘면 더 길게. */
    fun requiredHoldMs(accuracyM: Double = Double.NaN): Long =
        if (accuracyM.isFinite() && accuracyM > TRUST_ACCURACY_M) 3_000L else MIN_STOP_HOLD_MS

    /**
     * 속도가 감속/정차 기준 안인가.
     * v6.1 N-01: 속도를 모르면(음수) 정지로 보지 않는다 — 미상은 [Tracker] 가 위치 변화(≤2m)로 판정한다.
     */
    fun isSlowOrStopped(speedMps: Double, isHomeWork: Boolean): Boolean {
        if (!speedMps.isFinite()) return false
        if (speedMps < 0.0) return false
        val limit = if (isHomeWork) STOP_SPEED_MPS else SLOW_SPEED_MPS
        return speedMps <= limit
    }

    fun isPlausibleSpeed(speedMps: Double): Boolean =
        !speedMps.isFinite() || speedMps <= MAX_PLAUSIBLE_SPEED_MPS

    /** v6.1 N-02: 직전 유효 fix 대비 이동이 허용치를 넘는 GPS 점프인가. */
    fun isGpsJump(
        movedM: Double,
        speedMps: Double,
        dtSec: Double,
        accuracyM: Double
    ): Boolean {
        if (!movedM.isFinite() || movedM <= 0.0) return false
        if (!dtSec.isFinite() || dtSec <= 0.0 || dtSec > MAX_JUMP_DT_SEC) return false
        val v = if (speedMps.isFinite() && speedMps >= 0.0) speedMps else UNKNOWN_SPEED_JUMP_ASSUMPTION_MPS
        val acc = if (accuracyM.isFinite() && accuracyM >= 0.0) accuracyM else DEFAULT_ACCURACY_ALLOWANCE_M
        val allowance = v * dtSec + acc + JUMP_MIN_ALLOWANCE_M
        return movedM > allowance
    }

    /**
     * 도착 판정 상태기 — 매 fix 마다 [onFix] 를 부르고 true 가 나오면 도착 처리한다.
     */
    class Tracker {
        private var slowTicks = 0
        /** 마지막으로 확인된 연속 정지 틱 수(테스트·진단용) */
        val confirmedTicks: Int get() = slowTicks
        /** v6.2: 후보 진입 시각(ms) — 최소 정지 유지 시간 판정용 */
        private var candidateSinceMs = 0L

        // v6.1 N-02: 직전 유효 fix 앵커 — 점프가 의심되는 틱은 앵커를 갱신하지 않는다.
        private var anchorLat = Double.NaN
        private var anchorLng = Double.NaN
        private var anchorTimeMs = 0L

        fun reset() {
            slowTicks = 0
            candidateSinceMs = 0L
            anchorLat = Double.NaN
            anchorLng = Double.NaN
            anchorTimeMs = 0L
        }

        /**
         * @param distToPinM 목적지 핀까지 직선거리(m)
         * @param remainingRouteM 경로 끝까지 남은 경로 거리(m, 모르면 NaN)
         * @param speedMps 지금 속도(m/s, 모르면 음수)
         * @param isHomeWork 등록된 집·회사 목적지인지
         * @param stepNearEnd 현재 스텝이 경로 마지막 부근인지
         * @param posLat v6.1: 현재 fix 위도(모르면 NaN)
         * @param posLng v6.1: 현재 fix 경도(모르면 NaN)
         * @param accuracyM v6.1: GPS 정확도(m, 모르면 NaN)
         * @param timeMs v6.1: fix 시각(ms, 모르면 0)
         * @return 도착 확정 여부
         */
        fun onFix(
            distToPinM: Double,
            remainingRouteM: Double,
            speedMps: Double,
            isHomeWork: Boolean,
            stepNearEnd: Boolean,
            posLat: Double = Double.NaN,
            posLng: Double = Double.NaN,
            accuracyM: Double = Double.NaN,
            timeMs: Long = 0L,
            /** v6.2: 도로 중심선(경로 끝)에서 목적지 핀까지 오프도로 거리(m). 모르면 0 */
            pinOffRoadM: Double = 0.0
        ): Boolean {
            if (!distToPinM.isFinite() || distToPinM < 0.0) { slowTicks = 0; return false }
            if (!isPlausibleSpeed(speedMps)) { slowTicks = 0; return false }

            // v6.1 N-01/N-02: 위치 기반 판정. 직전 유효 fix 대비 이동량을 먼저 구한다.
            val hasPos = posLat.isFinite() && posLng.isFinite()
            var movedFromAnchor = Double.NaN
            var dtSec = Double.NaN
            if (hasPos) {
                if (anchorLat.isFinite() && anchorLng.isFinite()) {
                    movedFromAnchor = haversineM(anchorLat, anchorLng, posLat, posLng)
                    dtSec = if (anchorTimeMs > 0L && timeMs > 0L && timeMs > anchorTimeMs) {
                        (timeMs - anchorTimeMs) / 1000.0
                    } else if (anchorTimeMs == 0L && timeMs == 0L) {
                        1.0 // 시각이 없으면 1초 창으로 가정
                    } else if (timeMs > 0L && anchorTimeMs > 0L) {
                        Double.NaN // 시간 역행 → 시간축 재획득으로 점프 판정 제외
                    } else {
                        1.0
                    }
                }
                // v6.1 N-02: 직전 유효 fix 대비 비현실적 점프 틱은 거부하고 앵커를 유지한다
                if (movedFromAnchor.isFinite() &&
                    dtSec.isFinite() && dtSec > 0.0 && dtSec <= MAX_JUMP_DT_SEC &&
                    isGpsJump(movedFromAnchor, speedMps, dtSec, accuracyM)
                ) {
                    slowTicks = 0
                    return false
                }
                anchorLat = posLat
                anchorLng = posLng
                anchorTimeMs = timeMs
            }

            val withinPin = distToPinM <= pinRadiusM(isHomeWork, pinOffRoadM, accuracyM)
            val withinRouteEnd = remainingRouteM.isFinite() && remainingRouteM >= 0.0 &&
                remainingRouteM <= routeEndRadiusM(isHomeWork)
            if (!withinPin || !withinRouteEnd || !stepNearEnd) {
                slowTicks = 0
                candidateSinceMs = 0L
                return false
            }

            // v6.1 N-01: 속도 미상(-1)이면 위치 변화 ≤ 2m 일 때만 정지로 인정한다
            val stopped: Boolean = if (speedMps.isFinite() && speedMps >= 0.0) {
                isSlowOrStopped(speedMps, isHomeWork)
            } else {
                movedFromAnchor.isFinite() && movedFromAnchor <= UNKNOWN_SPEED_STOP_DELTA_M
            }
            if (!stopped) {
                // 아직 빠르다(통과 중) — 확인 틱을 새로 센다
                slowTicks = 0
                candidateSinceMs = 0L
                return false
            }
            if (slowTicks == 0) candidateSinceMs = timeMs
            slowTicks++
            if (slowTicks < requiredTicks(isHomeWork, accuracyM)) return false
            // v6.2: 최소 정지 유지 시간(시각을 모르는 옛 호출은 유지 시간 검사 생략)
            if (timeMs > 0L && candidateSinceMs > 0L) {
                return timeMs - candidateSinceMs >= requiredHoldMs(accuracyM)
            }
            return true
        }
    }
}
