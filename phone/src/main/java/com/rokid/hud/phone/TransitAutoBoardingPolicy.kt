package com.rokid.hud.phone

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * v3.7 **대중교통 자동 승차 인식** — 승차 정류장/역에서 기다리는 동안 GPS 속도·방향과
 * 최근 실시간 도착 정보를 함께 보고 "이미 버스·지하철에 탄 것"으로 확인하는 순수 규칙.
 *
 * 사용자 요청(2026-12-18): *"대중교통선택시 위치값이 버스정류장이나 지하철역이구 이동방법을 버스,지하철
 * 선택시 실시간 버스,지하철 비교 GPS 값 같으면 그리고 도보속도보다 과하게 빠르면 버스등속도시
 * 대중교통 승차한것으로 인식"*
 *
 * 판정은 두 축을 함께 본다.
 *  - ① **실시간 도착·차량 근접**: 최근 조회한 실시간 도착이 임박([TransitAutoBoardingPolicy.REALTIME_IMMINENT_SEC]초 이하 ·
 *    `곧 도착` · `전 정류장` 등)하거나, 실시간 차량 위치가 내 GPS·노선 방향과 일치한다.
 *  - ② **도보 속도 초과 주행**: GPS 속도가 [TransitAutoBoardingPolicy.FAST_SPEED_MPS](3.3 m/s ≈ 12 km/h) 이상인
 *    fix 가 [TransitAutoBoardingPolicy.FAST_CONFIRM_COUNT] 번 연속(단발 GPS 튐 무시), 또는 승차 정류장/역에서
 *    노선 방향으로 [TransitAutoBoardingPolicy.LEAVE_STOP_DISTANCE_M] 이상 벗어났다.
 *
 * 도보 속도(1.4 m/s 안팎)만으로는 절대 승차로 보지 않는다. 한 번 확인한 승차 기회([key])는
 * [confirmed] 로 잠가 확인 음성을 한 번만 내보낸다(중복 발화 방지).
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`TransitAutoBoardingPolicyTest`)로 검증한다.
 */
data class AutoBoardingSample(
    /** 지금 승차 정류장/역 부근이거나 도보 → 승차 대기 구간인가 */
    val atBoardingPoint: Boolean,
    /** GPS 속도(m/s) — 모르면 음수 */
    val speedMps: Double,
    /** GPS 위치 정확도(m) — 0 이하면 모름 */
    val accuracyM: Float = 0f,
    /** 승차 정류장/역에서 노선 진행 방향으로 이동한 거리(m) — 뒤로 가면 음수, 모르면 NaN */
    val routeProgressM: Double = Double.NaN,
    /** 최근 실시간 도착 정보가 임박했는가(≤ 90초 · 곧 도착 · 전 정류장) */
    val realtimeImminent: Boolean = false,
    /** 실시간 차량 위치가 내 GPS 위치·노선 방향과 일치하는가 */
    val realtimeVehicleMatches: Boolean = false
)

class TransitAutoBoardingPolicy {

    companion object {
        /** 도보보다 확실히 빠른 차량/열차 속도 기준(m/s) — 3.3 m/s ≈ 11.9 km/h */
        const val FAST_SPEED_MPS = 3.3
        /** 이 속도가 연속 몇 번 이어져야 GPS 튐이 아닌 실제 이동으로 볼지 */
        const val FAST_CONFIRM_COUNT = 2
        /** 승차 정류장/역에서 노선 방향으로 이만큼(m) 벗어나면 승차로 본다 */
        const val LEAVE_STOP_DISTANCE_M = 50.0
        /** GPS 정확도가 이보다 나쁜 fix 는 속도 판정에 쓰지 않는다 */
        const val MAX_ACCURACY_M = 50f
        /** 실시간 도착이 임박했다고 보는 남은 시간(초) */
        const val REALTIME_IMMINENT_SEC = 90
        /** 실시간 도착 정보가 이보다 오래되면 임박 판정에 쓰지 않는다 */
        const val REALTIME_FRESH_MS = 120_000L
    }

    /** 지금 평가 중인 승차 기회 키(노선·승차 정류장으로 구분) */
    private var currentKey: String = ""

    /** 연속으로 도보 초과 속도를 기록한 fix 수 */
    @Volatile
    var consecutiveFastFixes: Int = 0
        private set

    /** 이번 승차 기회에서 이미 승차로 확인했는가 */
    @Volatile
    var confirmed: Boolean = false
        private set

    /** 새 경로·새 안내 세션에서 상태를 완전히 비운다. */
    @Synchronized
    fun reset() {
        currentKey = ""
        consecutiveFastFixes = 0
        confirmed = false
    }

    /** 지금 평가 중인 승차 기회 키(테스트·진단용). */
    fun currentKey(): String = currentKey

    /**
     * GPS fix 한 건을 평가한다.
     * @param key 승차 기회 키(예: `ride:1:72:시청앞`) — 키가 바뀌면 새 승차 기회로 보고 상태를 초기화한다.
     * @return 이 fix 로 **처음** 승차가 확인되면 true (같은 승차 기회의 뒤 호출은 false → 중복 발화 방지)
     */
    @Synchronized
    fun onFix(key: String, sample: AutoBoardingSample): Boolean {
        if (key != currentKey) {
            currentKey = key
            consecutiveFastFixes = 0
            confirmed = false
        }
        if (confirmed) return false
        if (!sample.atBoardingPoint) {
            consecutiveFastFixes = 0
            return false
        }
        val accurate = sample.accuracyM <= 0f || sample.accuracyM <= MAX_ACCURACY_M
        val fast = accurate && sample.speedMps.isFinite() && sample.speedMps >= FAST_SPEED_MPS
        consecutiveFastFixes = if (fast) consecutiveFastFixes + 1 else 0
        val fastConfirmed = consecutiveFastFixes >= FAST_CONFIRM_COUNT
        val leftStop = sample.routeProgressM.isFinite() && sample.routeProgressM >= LEAVE_STOP_DISTANCE_M
        val realtimeMatch = sample.realtimeImminent || sample.realtimeVehicleMatches
        // ② 도보 초과 속도(연속 2회) 이면서 ① 실시간 임박·차량 일치 또는 노선 방향 50m 이탈일 때 승차로 확인한다.
        if (fastConfirmed && (realtimeMatch || leftStop)) {
            confirmed = true
            return true
        }
        return false
    }
}

/**
 * v3.7 자동 승차 인식의 문장·실시간 판정·방향 계산 — [TransitAutoBoardingPolicy] 와 함께 쓰는 순수 규칙.
 */
object TransitAutoBoardingRules {

    /** 승차 확인 문장의 표지 — `탑승한 것으로 확인되어 안내를 시작합니다.` */
    const val CONFIRM_MARK = "탑승한 것으로 확인"

    /**
     * 차량 이름 — 버스 `72번 버스`, 지하철 `1호선 열차`.
     * 확인 문장 예: `72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.` /
     * `1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.`
     */
    fun vehicleLabel(step: NavigationStep): String {
        if (TransitBoardingRules.isSubway(step)) {
            val line = TransitArrivalRules.subwayLineLabel(step.transitLine)
            return if (line == "지하철") "지하철" else "$line 열차"
        }
        val line = TransitArrivalRules.busLineLabel(step.transitLine)
        return if (line == "버스" || line.endsWith("버스")) line else "$line 버스"
    }

    /** 승차 확인 TTS — 승차 기회당 1회 발화한다. */
    fun confirmedText(step: NavigationStep): String =
        "${vehicleLabel(step)}에 ${CONFIRM_MARK}되어 안내를 시작합니다."

    /**
     * 최근 실시간 도착 정보가 임박했는가.
     * 남은 시간 [TransitAutoBoardingPolicy.REALTIME_IMMINENT_SEC]초 이하이거나 남은 정거장 0~1
     * (곧 도착·전 정류장)이면 참. [ageMs] 가 [TransitAutoBoardingPolicy.REALTIME_FRESH_MS] 보다 오래되면 거짓.
     */
    fun isRealtimeImminent(info: TransitArrivalInfo?, ageMs: Long): Boolean {
        if (info == null) return false
        if (ageMs > TransitAutoBoardingPolicy.REALTIME_FRESH_MS) return false
        if (info.etaSec <= TransitAutoBoardingPolicy.REALTIME_IMMINENT_SEC) return true
        return info.stopsLeft in 0..1
    }

    /**
     * 실시간 차량 위치가 내 GPS·노선 방향과 일치하는가 —
     * 실시간 차량이 바로 전 정류장([TransitArrivalInfo.stopsLeft] 0~1) 또는 곧 도착(60초 이하)이고,
     * 내 위치가 승차 정류장/역 반경([TransitArrivalRules.AT_STOP_RADIUS_M]) 안이면서 노선 방향에서 벗어나지 않았다.
     */
    fun vehiclePositionMatches(info: TransitArrivalInfo?, distToStopM: Double, routeProgressM: Double): Boolean {
        if (info == null) return false
        if (info.stopsLeft !in 0..1 && info.etaSec > TransitArrivalRules.SOON_SEC) return false
        if (!distToStopM.isFinite() || distToStopM > TransitArrivalRules.AT_STOP_RADIUS_M) return false
        return !routeProgressM.isFinite() || routeProgressM >= 0.0
    }

    /** 두 지점 사이 방위(도, 0=북, 90=동). 같은 점이면 NaN. */
    fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
        if (x == 0.0 && y == 0.0) return Double.NaN
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /**
     * 승차 정류장/역([stopLat], [stopLng])에서 노선 진행 방위([routeBearingDeg]) 쪽으로
     * 현재 위치([lat], [lng])가 얼마나 떨어져 있는지(m). 노선 반대쪽이면 음수.
     * 방위를 모르면 NaN.
     */
    fun alongRouteM(stopLat: Double, stopLng: Double, routeBearingDeg: Double, lat: Double, lng: Double): Double {
        if (!routeBearingDeg.isFinite()) return Double.NaN
        val northM = (lat - stopLat) * 110_540.0
        val eastM = (lng - stopLng) * 111_320.0 * cos(Math.toRadians(stopLat))
        val b = Math.toRadians(routeBearingDeg)
        return eastM * sin(b) + northM * cos(b)
    }
}
