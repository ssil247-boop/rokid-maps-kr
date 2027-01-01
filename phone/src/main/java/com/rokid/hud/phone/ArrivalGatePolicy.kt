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

    // ── v6.3 (사용자 지시 3⑤ · N-P0-01): 도보 전용 도착 게이트 ─────────────────
    /** 도보 직선 반경(m) — 정확도가 좋을 때(≤15m) */
    const val WALK_RADIUS_M = 25.0
    /** 도보 경로 끝(도로선) 반경(m) — 정확도가 좋을 때 목적지 건물 오프셋 허용 */
    const val WALK_ROUTE_END_M = 70.0
    /** 도보는 걷는 중(약 7.2km/h 이하)에도 도착을 확정한다 — 차량용 1.2m/s 정지는 walking 에 적용하지 않는다 */
    const val WALK_SPEED_MPS = 2.0
    /** 도보 연속 확인 틱 */
    const val WALK_CONFIRM_TICKS = 2
    /** v6.3 지시 3③: 역 출입구 기준 도착 — 출입구(또는 역 중심 폴백)에서 30m 안이면 역 도착 */
    const val STATION_EXIT_RADIUS_M = 30.0

    // ── v0.74 (v0.74-ARRIVE-PREC-01): 정밀 GPS 도착 판정 — 정확도 ≤3m 이면 목적지 1m 도달 시 도착 ──
    /** v0.74: 이 정확도(≤)면 1m 정밀 도착 기준을 쓴다. 이보다 나쁘면(>3m) 종전 최근접 통과+정지 폴백. */
    const val PRECISION_ACCURACY_M = 3.0
    /** v0.74: 정밀 도착 반경(m) — 목적지에서 정확히 1m 안에 닿았을 때 */
    const val PRECISION_RADIUS_M = 1.0
    /** v0.74: 폴백(정확도 >3m) '최근접 통과 + 정지' — 지금 위치가 최근접 지점에서 이만큼 안이면 그 정지로 인정 */
    const val CLOSEST_APPROACH_TOLERANCE_M = 5.0

    /** v0.74: 정밀 도착 모드인가 — GPS 정확도가 3m 이하이고 등록된 집·회사가 아닌 일반 목적지. */
    fun isPrecisionArrival(accuracyM: Double, isHomeWork: Boolean = false): Boolean =
        !isHomeWork && accuracyM.isFinite() && accuracyM >= 0.0 && accuracyM <= PRECISION_ACCURACY_M

    fun radiusM(isHomeWork: Boolean): Double =
        if (isHomeWork) HOME_WORK_RADIUS_M else DEFAULT_RADIUS_M

    fun routeEndRadiusM(isHomeWork: Boolean): Double =
        if (isHomeWork) ROUTE_END_HOME_WORK_M else ROUTE_END_DEFAULT_M

    /**
     * v6.2 → v6.3: 핀 오프도로 거리(도로 중심선→핀)를 고려한 핀 반경.
     *  - 일반: 8m 기준, 핀이 도로에서 오프도로면 `오프도로+3m` 까지 인정(상한 30m).
     *  - 정확도가 15m 보다 나쁘면 **기본 반경만** 절반으로 좁히고(N-P0-02),
     *    오프도로 보정값이 있으면 `max(기본×0.5, 오프도로+3)` 로 하한을 보장해
     *    정확도 20m·오프도로 20m 핀에서도 도로 끝에 닿으면 도착할 수 있게 한다.
     */
    fun pinRadiusM(
        isHomeWork: Boolean,
        pinOffRoadM: Double = 0.0,
        accuracyM: Double = Double.NaN
    ): Double {
        // v0.74 (ARRIVE-PREC-01): 정확도 3m 이하 → 목적지 1m 도달 시 도착(발니님 확정: "정확하게 1m 도착시 도착표시")
        if (isPrecisionArrival(accuracyM, isHomeWork)) return PRECISION_RADIUS_M
        val base = if (isHomeWork) HOME_WORK_RADIUS_M else DEFAULT_RADIUS_M
        val bad = !isHomeWork && accuracyM.isFinite() && accuracyM > TRUST_ACCURACY_M
        val adjustedBase = if (bad) base * 0.5 else base
        val hasOffRoad = !isHomeWork && pinOffRoadM.isFinite() && pinOffRoadM > 0.0
        val offRoadRadius = if (hasOffRoad) (pinOffRoadM + 3.0).coerceIn(base, PIN_OFF_ROAD_MAX_M) else 0.0
        return if (hasOffRoad) maxOf(adjustedBase, offRoadRadius) else adjustedBase
    }

    /** v6.3: 도보 도착 허용 반경 — 직선 25m. 역이면 출입구/중심 30m. */
    fun walkRadiusM(accuracyM: Double = Double.NaN, isStation: Boolean = false): Double {
        if (isStation) return STATION_EXIT_RADIUS_M
        return WALK_RADIUS_M
    }

    /** v6.3: 도보는 걷는 중(≤2.0m/s)에도 도착 후보 — 속도를 모르면 이동 중으로 본다. */
    fun isWalkSpeedOk(speedMps: Double): Boolean {
        if (!speedMps.isFinite() || speedMps < 0.0) return true
        return speedMps <= WALK_SPEED_MPS
    }

    /** v6.3 지시 3③: 목적지 이름이 역(지하철역·전철역·○○역)인지 — 역이면 출입구 기준 30m 도착을 적용한다. */
    fun looksLikeStation(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty()) return false
        if (n.endsWith("역") || n.endsWith("역사")) return true
        return n.contains("지하철역") || n.contains("전철역") || n.contains("기차역")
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

        // v0.74 (ARRIVE-PREC-01): 폴백(정확도 >3m)에서 쓰는 최근접 통과 거리(m) — 다가오다 멈춘 자리로 판정
        private var closestDistM = Double.MAX_VALUE
        /** v0.74: 지금까지 목적지에 가장 가까웠던 거리(m) — 모르면 NaN */
        val closestApproachM: Double get() = if (closestDistM == Double.MAX_VALUE) Double.NaN else closestDistM
        // v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 입구(경로 끝) 기준 최근접 거리(m) — 입구 반경 안에서만 폴백 인정
        private var closestEntranceM = Double.MAX_VALUE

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
            closestDistM = Double.MAX_VALUE
            closestEntranceM = Double.MAX_VALUE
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
            pinOffRoadM: Double = 0.0,
            /** v6.3 N-P0-01: 도보 전용 게이트(직사 반경 25m · 경로끝 70m · 걷는 중 허용) */
            walking: Boolean = false,
            /** v6.3 지시 3③: 목적지가 역(출입구 기준 30m 도착)인지 */
            isStation: Boolean = false,
            /**
             * v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): **입구(경로 끝) 좌표까지 거리(m)** — 목적지 핀(건물 중심)이 아니라
             * 경로가 끝나는 입구 좌표까지의 거리로 도착을 판정한다. 모르면(NaN) 핀 거리로 폴백.
             */
            distToEntranceM: Double = Double.NaN
        ): Boolean {
            if (!distToPinM.isFinite() || distToPinM < 0.0) { slowTicks = 0; return false }
            if (!isPlausibleSpeed(speedMps)) { slowTicks = 0; return false }
            if (distToPinM < closestDistM) closestDistM = distToPinM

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

            // v6.3: 도보 전용 게이트 — 걷는 중(≤2.0m/s)에도 도착 후보로 본다(N-P0-01).
            if (walking) {
                val goodAcc = !accuracyM.isFinite() || accuracyM <= TRUST_ACCURACY_M
                val straightOk = distToPinM <= walkRadiusM(accuracyM, isStation)
                val routeEndOk = remainingRouteM.isFinite() && remainingRouteM >= 0.0 &&
                    remainingRouteM <= WALK_ROUTE_END_M
                val within = if (goodAcc) (straightOk || routeEndOk) else (straightOk && routeEndOk)
                if (!within || !stepNearEnd) {
                    slowTicks = 0
                    candidateSinceMs = 0L
                    return false
                }
                if (!isWalkSpeedOk(speedMps)) {
                    slowTicks = 0
                    candidateSinceMs = 0L
                    return false
                }
                slowTicks++
                return slowTicks >= WALK_CONFIRM_TICKS
            }

            // v0.74 (ARRIVE-PREC-01): 정확도 ≤3m → 1m 정밀 반경, >3m → 종전 최근접 통과·정지 폴백
            // v0.77 (ARRIVAL-EXIT-01): 오차가 큰(>3m) 도심 GPS 는 정확도 비례 반경·경로끝 음수 여유·서행 3m/s 적용
            // v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): **입구(경로 끝) 좌표 기준**으로 정교화 —
            //   정확도 20m 라도 입구 반경 최대 15m(정확도×0.75)·경로 끝 반경 15m 로 제한해 목적지 20m 전 서행 정차에서
            //   일찍 종료되던 문제를 막는다. 입구 거리를 모르면 기존 핀 기준 정책 그대로.
            val precision = isPrecisionArrival(accuracyM, isHomeWork)
            val fbRadius = ArrivalStopPolicy.effectiveRadiusM(isHomeWork, pinOffRoadM, accuracyM)
            val hasEntrance = distToEntranceM.isFinite() && distToEntranceM >= 0.0
            val entranceDist = if (hasEntrance) distToEntranceM else distToPinM
            if (entranceDist < closestEntranceM) closestEntranceM = entranceDist
            val entranceRadius = ArrivalEntrancePolicy.effectiveEntranceRadiusM(accuracyM, isHomeWork, isStation, pinOffRoadM)
            val withinEntrance = entranceDist <= entranceRadius ||
                (closestEntranceM <= entranceRadius && entranceDist <= closestEntranceM + CLOSEST_APPROACH_TOLERANCE_M)
            val withinPin = if (precision) {
                distToPinM <= PRECISION_RADIUS_M
            } else {
                // 폴백: 반경 안이거나, 다가오다 가장 가까웠던 지점(최근접 통과)이 반경 안이고 그 자리에 멈춰 있을 때
                distToPinM <= fbRadius ||
                    (closestDistM <= fbRadius && distToPinM <= closestDistM + CLOSEST_APPROACH_TOLERANCE_M)
            }
            val withinRouteEnd = if (hasEntrance) {
                ArrivalEntrancePolicy.remainingRouteOk(remainingRouteM, accuracyM, isHomeWork, pinOffRoadM)
            } else {
                ArrivalStopPolicy.remainingRouteOk(remainingRouteM, accuracyM, isHomeWork)
            }
            val proximityOk = if (hasEntrance) withinEntrance else withinPin
            if (!proximityOk || !withinRouteEnd || !stepNearEnd) {
                slowTicks = 0
                candidateSinceMs = 0L
                return false
            }

            // v6.1 N-01: 속도 미상(-1)이면 위치 변화 ≤ 2m 일 때만 정지로 인정한다
            // v0.77: 오차가 크면 서행(3m/s, 10.8km/h)까지 도착 정차로 인정
            val stopped: Boolean = if (speedMps.isFinite() && speedMps >= 0.0) {
                speedMps <= ArrivalStopPolicy.slowSpeedLimitMps(accuracyM, isHomeWork)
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
