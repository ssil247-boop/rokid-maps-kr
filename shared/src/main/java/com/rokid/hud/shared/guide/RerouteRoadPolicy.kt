package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.75 (v0.75-REROUTE-HWY-01): **모든 도로에서 경로이탈·도로 불일치 즉시 재탐색 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 사용자 실주행 제보(2026-12-25 09:16): *"국도안내시 고속도로에 진입하였는데, 계속국도안내하는 오류 /
 * 경로이탈시 폰 gps이용 현위치파악하여 고속도로 진입한 경우, 고속도로로 인식 길에 맞게 자동 길안내 재탐색안내할것"*
 * 09:18 보완: *"5번항목은 모든도로에서 경로이탈시 즉시 gps에서 현위치파악하여 최적경로 재검색할것임."*
 *
 * 기존 `ReroutePolicy` 는 경로선에서 50m 넘게 벗어난 경우만 봤다. 국도 옆 고속도로에 나란히 진입하면
 * 경로선과 50m 안에 있어 이탈로 잡히지 않고 국도 안내가 계속됐다. 이 정책은 **GPS 현위치의 실제 도로**
 * (고속도로 판정·연속 속도 추세·진입 램프 이력·진행 방위·정확도)를 경로의 도로와 대조해
 * 다르면 첫 틱에 바로 재탐색한다.
 *
 * - 고속도로 진입 불일치: 경로는 일반도로인데 실제 도로가 고속도로(램프 이력 또는 연속 60~70km/h↑) → 즉시
 * - 고속도로 이탈 불일치: 경로는 고속도로인데 실제 도로가 일반도로이고 속도가 40km/h 미만 지속 → 즉시
 * - 진행 방위 불일치: 경로 접선과 진행 방위가 70° 이상 어긋나고 15km/h↑ → 즉시 (모든 도로)
 * - 경로선 이탈: crossTrack > 50m → 즉시 (모든 도로)
 * - GPS 정확도가 나쁘면(>80m) 재탐색하지 않고, 보통(>30m)이면 2틱 확인
 * - 재탐색 출발점은 **스냅 좌표가 아닌 폰 GPS 현위치(raw)** 이고, 고속도로 불일치 때는 진행 방향으로
 *   [NUDGE_M]m 조금 밀어 병행 도로로 스냅되지 않게 한다.
 */
data class RoadObservation(
    /** GPS·램프·연속 속도로 판정한 지금 실제 도로가 고속도로인가 */
    val actualHighway: Boolean = false,
    val actualRoadName: String = "",
    /** 지금 경로 스텝이 말하는 도로가 고속도로인가 */
    val routeHighway: Boolean = false,
    val routeRoadName: String = "",
    val speedKmh: Float = 0f,
    /** 최근 10초 평균 속도(km/h) — 속도 추세 */
    val speedAvgKmh: Float = 0f,
    val accuracyM: Float = 0f,
    /** 진행 방위 − 경로 접선(도). 모르면 NaN */
    val headingDeltaDeg: Float = Float.NaN,
    /** 최근 고속도로 진입 램프·진입 안내를 지났는가 */
    val rampRecent: Boolean = false,
    /** 경로선까지 옆 거리(m). 모르면 -1 */
    val crossTrackM: Double = -1.0,
    val nowMs: Long = 0L
)

object RerouteRoadPolicy {

    /** 경로선 이탈 기준(m) — 모든 도로 공통 */
    const val OFF_ROUTE_M = 50.0
    /** 고속도로 진입 판정 최소 현재 속도(km/h) */
    const val HIGHWAY_ENTER_KMH = 60f
    /** 고속도로 진입 판정 최소 연속 평균 속도(km/h) */
    const val HIGHWAY_AVG_KMH = 70f
    /** 고속도로에서 일반도로로 내려온 판정 속도(km/h) */
    const val HIGHWAY_EXIT_KMH = 40f
    /** 진행 방위 불일치 기준(도) */
    const val HEADING_MISMATCH_DEG = 70f
    /** 진행 방위 불일치를 보는 최소 속도(km/h) */
    const val HEADING_MIN_SPEED_KMH = 15f
    /** GPS 정확도 — 이 이하면 첫 틱에 바로 재탐색 */
    const val GOOD_ACCURACY_M = 30f
    /** 이 정확도보다 나쁘면 GPS 튀김으로 보고 재탐색하지 않는다 */
    const val MAX_ACCURACY_M = 80f
    /** 보통 정확도일 때 필요한 연속 불일치 틱 수 */
    const val CONFIRM_FIXES = 2
    /** 최소 재탐색 간격(ms) */
    const val MIN_COOLDOWN_MS = 3_000L
    /** 고속도로 진입 불일치 재탐색 출발점을 진행 방향으로 미는 거리(m) */
    const val NUDGE_M = 25.0
    /** 램프·진입 안내를 기억하는 시간(ms) */
    const val RAMP_MEMORY_MS = 120_000L

    private val ENTRY_TOKENS = listOf("고속도로 진입", "고속도로 입구", "고속도로로 진입", "도시고속도로 입구", "나들목 진입")

    /** 안내문구가 고속도로 진입을 말하는가. */
    fun instructionSaysHighwayEntry(instruction: String?, roadName: String? = null): Boolean {
        val t = (instruction.orEmpty() + " " + roadName.orEmpty())
        if (t.contains("고속도로 출구")) return false
        return ENTRY_TOKENS.any { t.contains(it) }
    }

    /** 정확도 게이트 — 나쁜 fix 는 판단하지 않는다. */
    fun accuracyUsable(accuracyM: Float): Boolean = !accuracyM.isFinite() || accuracyM <= MAX_ACCURACY_M

    /** 고속도로 진입 불일치 — 경로는 일반도로, 실제는 고속도로. */
    fun isHighwayEntryMismatch(obs: RoadObservation): Boolean {
        if (!obs.actualHighway || obs.routeHighway) return false
        if (!accuracyUsable(obs.accuracyM)) return false
        return obs.speedKmh >= HIGHWAY_ENTER_KMH || obs.speedAvgKmh >= HIGHWAY_AVG_KMH || obs.rampRecent
    }

    /** 고속도로 이탈 불일치 — 경로는 고속도로, 실제는 일반도로(저속 지속). */
    fun isHighwayExitMismatch(obs: RoadObservation): Boolean {
        if (obs.actualHighway || !obs.routeHighway) return false
        if (!accuracyUsable(obs.accuracyM)) return false
        return obs.speedKmh in 0f..HIGHWAY_EXIT_KMH && obs.speedAvgKmh in 0f..(HIGHWAY_EXIT_KMH + 10f) && obs.rampRecent
    }

    /** 진행 방위 불일치 — 경로 접선과 반대·급각도로 달리는 중(모든 도로). */
    fun isHeadingMismatch(obs: RoadObservation): Boolean {
        if (!obs.headingDeltaDeg.isFinite()) return false
        if (!accuracyUsable(obs.accuracyM)) return false
        if (obs.speedKmh < HEADING_MIN_SPEED_KMH) return false
        val d = abs(normalizeDeg(obs.headingDeltaDeg))
        return d >= HEADING_MISMATCH_DEG
    }

    /** 경로선 이탈 — crossTrack 기준(모든 도로). */
    fun isOffRoute(obs: RoadObservation): Boolean = obs.crossTrackM > OFF_ROUTE_M

    /** 어느 한 근거든 불일치인가. */
    fun isMismatch(obs: RoadObservation): Boolean =
        isHighwayEntryMismatch(obs) || isHighwayExitMismatch(obs) || isHeadingMismatch(obs) || isOffRoute(obs)

    /** 강한 근거 — 정확도 좋은 고속도로 진입 불일치는 첫 틱에 바로. */
    fun isStrong(obs: RoadObservation): Boolean =
        isHighwayEntryMismatch(obs) && obs.accuracyM.isFinite() && obs.accuracyM <= GOOD_ACCURACY_M

    /**
     * 지금 재탐색을 실행할지.
     * @param consecutive 이 불일치가 연속으로 관측된 틱 수(현재 틱 포함)
     */
    fun shouldReroute(obs: RoadObservation, consecutive: Int, sinceLastRerouteMs: Long): Boolean {
        if (!isMismatch(obs)) return false
        if (!accuracyUsable(obs.accuracyM)) return false
        val good = obs.accuracyM.isFinite() && obs.accuracyM <= GOOD_ACCURACY_M
        val need = if (good || isStrong(obs)) 1 else CONFIRM_FIXES
        if (consecutive < need) return false
        if (sinceLastRerouteMs in 0 until MIN_COOLDOWN_MS) return false
        return true
    }

    /** 진행 방위를 따라 [meters]m 앞선 좌표 — 병행 도로 스냅 방지용 재탐색 출발점. */
    fun nudgeStartPoint(lat: Double, lng: Double, headingDeg: Float, meters: Double = NUDGE_M): Pair<Double, Double> {
        if (!lat.isFinite() || !lng.isFinite() || !headingDeg.isFinite() || meters == 0.0) return lat to lng
        val rad = Math.toRadians(headingDeg.toDouble())
        val dNorth = cos(rad) * meters
        val dEast = sin(rad) * meters
        val nLat = lat + dNorth / 111_320.0
        val nLng = lng + dEast / (111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.01))
        return nLat to nLng
    }

    fun normalizeDeg(d: Float): Float {
        var x = d % 360f
        if (x > 180f) x -= 360f
        if (x < -180f) x += 360f
        return x
    }

    /** 두 방위의 차이(도, -180..180). */
    fun headingDelta(a: Float, b: Float): Float = normalizeDeg(a - b)
}
