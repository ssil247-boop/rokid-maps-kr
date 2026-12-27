package com.rokid.hud.phone

/**
 * v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): **목적지(건물 등) 입구 도착 판정 정교화** — 순수 Kotlin 정책(JVM 테스트 대상).
 *
 * 발니님 실주행 제보(2026-12-28 07:16): 도착 전에 안내가 일찍 종료됨.
 *
 * 원인: v0.77 `ArrivalStopPolicy` 는 정확도가 나쁠 때 반경을 `정확도 × 1.25`(최대 30m)로 넓혀
 * 정확도 20m 인 도심에서 **목적지 20m 전에 서행 정차(type 3m/s)** 하는 것만으로도 도착으로 확정했다.
 * 경로 끝 반경도 같은 값이라 "입구에 닿기 전"에 안내가 끝났다.
 *
 * 해결(이 정책):
 *  - 도착 기준점은 **입구 좌표** = 경로의 마지막 점(진입로 위 목적지 입구)이다. 핀(건물 중심)까지 거리가 아니라
 *    입구까지 거리로 판정한다.
 *  - 입구 반경은 정확도와 무관하게 **최대 [ENTRANCE_MAX_M] m(15m)** 로 제한한다:
 *    `정확도 × 0.75`(8~15m). 정확도가 나쁘면 반경을 늘리는 대신 기존처럼 확인 틱·유지 시간을 늘린다.
 *  - 경로 끝 반경도 같은 입구 반경(최대 15m)을 쓴다 — 경로를 거의 다 지나쳐야 도착이다.
 *  - 정확도 ≤3m 정밀 모드는 기존(1m 반경·12m 경로 끝) 그대로, 집·회사는 30m(기존 60m 의 절반), 역은 30m(기존 유지).
 *  - '최근접 통과' 폴백도 **입구 반경 안**에서만 인정한다(반경 밖 일찍 서행 정차로는 도착이 아니다).
 */
object ArrivalEntrancePolicy {

    /** 정확도를 모를 때 입구 반경(m) — 기존 DEFAULT_RADIUS_M 유지 */
    const val ENTRANCE_UNKNOWN_ACC_M = 8.0
    /** 입구 반경 최소(m) — 정확도 10m 안팎 도심에서의 기준 */
    const val ENTRANCE_MIN_M = 8.0
    /** 입구 반경 최대(m) — 정확도가 나빠도 이보다 넓게 인정하지 않는다(조기 도착 방지) */
    const val ENTRANCE_MAX_M = 15.0
    /** 정확도 대비 입구 반경 계수(정확도 × 계수) */
    const val ENTRANCE_ACC_FACTOR = 0.75
    /** 집·회사 입구 반경(m) — 기존 60m → 30m */
    const val ENTRANCE_HOME_WORK_M = 30.0

    /** 입구(경로 끝) 기준 반경(m). 모르면 NaN 허용. */
    fun entranceRadiusM(accuracyM: Double, isHomeWork: Boolean, isStation: Boolean = false): Double {
        if (isStation) return ArrivalGatePolicy.STATION_EXIT_RADIUS_M
        if (isHomeWork) return ENTRANCE_HOME_WORK_M
        if (ArrivalGatePolicy.isPrecisionArrival(accuracyM, isHomeWork)) return ArrivalGatePolicy.PRECISION_RADIUS_M
        if (!accuracyM.isFinite() || accuracyM <= ArrivalGatePolicy.PRECISION_ACCURACY_M) return ENTRANCE_UNKNOWN_ACC_M
        return (accuracyM * ENTRANCE_ACC_FACTOR).coerceIn(ENTRANCE_MIN_M, ENTRANCE_MAX_M)
    }

    /** 경로 끝(입구 진입로)까지 남은 거리 반경(m) — 입구 반경과 같은 상한을 쓴다. */
    fun routeEndRadiusM(accuracyM: Double, isHomeWork: Boolean): Double {
        if (isHomeWork) return ArrivalGatePolicy.ROUTE_END_HOME_WORK_M
        if (ArrivalGatePolicy.isPrecisionArrival(accuracyM, isHomeWork)) return ArrivalGatePolicy.ROUTE_END_DEFAULT_M
        return entranceRadiusM(accuracyM, isHomeWork)
    }

    /** 남은 경로 거리가 입구 도착 범위 안인가(경로 끝을 조금 지나친 음수 [PASSED_END_GRACE_M] 포함). */
    fun remainingRouteOk(remainingRouteM: Double, accuracyM: Double, isHomeWork: Boolean): Boolean {
        if (!remainingRouteM.isFinite()) return false
        val endR = routeEndRadiusM(accuracyM, isHomeWork)
        return remainingRouteM >= -ArrivalStopPolicy.PASSED_END_GRACE_M && remainingRouteM <= endR
    }

    /**
     * 입구 거리 판정 — 입구([entranceDistM])가 [entranceRadiusM] 안인가.
     * 입구 거리를 모르면(핀 좌표만 있을 때) 핀 거리([pinDistM])를 입구 거리로 본다.
     */
    fun withinEntrance(entranceDistM: Double, pinDistM: Double, accuracyM: Double, isHomeWork: Boolean, isStation: Boolean = false): Boolean {
        val d = if (entranceDistM.isFinite() && entranceDistM >= 0.0) entranceDistM else pinDistM
        if (!d.isFinite() || d < 0.0) return false
        return d <= entranceRadiusM(accuracyM, isHomeWork, isStation)
    }
}
