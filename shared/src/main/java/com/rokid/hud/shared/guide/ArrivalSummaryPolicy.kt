package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v6.3 (사용자 지시 2·3②): **도착 완료 화면 요약 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 레이아웃(참고 이미지 확정): 녹색 원형 체크 → `도착했습니다` → 목적지명 → 모드별 요약 줄 →
 * 친환경 한 줄(도보·자전거·대중교통 전용).
 *
 * 계수(근거를 코드에 남긴다 — 지어내지 않는다):
 *  - 보폭 0.78m/걸음(성인 평균), 도보 소모열량 0.04kcal/걸음.
 *  - 자전거 28kcal/km(시속 16km 완만한 주행).
 *  - 승용차 평균 CO₂ 170g/km(환경부 승용차 온실가스 배출계수 계열, 소형~중형 평균 수준).
 *  - 대중교통은 승용차 대비 약 50% 절감으로 본다(환승·혼잡도 보정 여지 — 추정 계수).
 *  - `1분 · 436m` 같은 비현실적 문구를 막기 위해 도보 거리·걸음이 25% 넘게 어긋나면
 *    보폭 기반 걸음 거리를 우선한다(지시 3②).
 */
object ArrivalSummaryPolicy {

    const val STRIDE_M = 0.78
    const val KCAL_PER_STEP = 0.04
    const val BIKE_KCAL_PER_KM = 28.0
    const val CAR_CO2_G_PER_KM = 170.0
    const val TRANSIT_SAVE_RATIO = 0.5
    /** 도보 거리·걸음 불일치 허용 오차(25%) */
    const val WALK_MISMATCH_RATIO = 0.25
    /** 도보 도착 완료 화면 유지 시간(ms) — 10초 → 30초(지시 3 보너스) */
    const val WALK_ARRIVAL_KEEP_MS = 30_000L
    /** 차량 등 도착 완료 화면 유지 시간(ms) — 기존 4초 유지 */
    const val DEFAULT_ARRIVAL_KEEP_MS = 4_000L
    /** 걸음 수 상한(비정상 GPS 폭주 방지 — 1걸음 0.2m 미만 금지) */
    const val MIN_STEP_STRIDE_M = 0.2

    fun isWalkLike(modeKey: String): Boolean = modeKey.equals("walking", true) || modeKey.equals("transit", true)

    /** 걸음 수로 본 걷기 거리(m). */
    fun distanceFromSteps(steps: Int, strideM: Double = STRIDE_M): Double {
        if (steps <= 0) return 0.0
        return steps * strideM.coerceAtLeast(MIN_STEP_STRIDE_M)
    }

    /**
     * 도보 도착 요약 거리 — 걸음 수와 GPS 거리가 25% 넘게 어긋나면 걸음 기반 거리를 우선한다.
     * 걸음 수를 모르면(≤0) GPS 거리를 그대로 쓴다.
     */
    fun resolveWalkDistance(gpsDistanceM: Double, steps: Int, strideM: Double = STRIDE_M): Double {
        if (!gpsDistanceM.isFinite() || gpsDistanceM <= 0.0) return distanceFromSteps(steps, strideM)
        if (steps <= 0) return gpsDistanceM
        val bySteps = distanceFromSteps(steps, strideM)
        val diffRatio = abs(bySteps - gpsDistanceM) / gpsDistanceM
        return if (diffRatio > WALK_MISMATCH_RATIO) bySteps else gpsDistanceM
    }

    /** 걸음 수를 모를 때 거리로 추정(도보 전용). */
    fun estimateSteps(distanceM: Double, strideM: Double = STRIDE_M): Int {
        if (!distanceM.isFinite() || distanceM <= 0.0) return 0
        return (distanceM / strideM.coerceAtLeast(MIN_STEP_STRIDE_M)).roundToInt()
    }

    fun walkKcal(steps: Int): Int = (steps.coerceAtLeast(0) * KCAL_PER_STEP).roundToInt()

    fun bikeKcal(distanceM: Double): Int {
        if (!distanceM.isFinite() || distanceM <= 0.0) return 0
        return (distanceM / 1000.0 * BIKE_KCAL_PER_KM).roundToInt()
    }

    /** 자동차 대신 이 이동수단으로 줄인 CO₂(g). 차량은 0. */
    fun co2SavedGrams(modeKey: String, distanceM: Double): Int {
        if (!distanceM.isFinite() || distanceM <= 0.0) return 0
        val km = distanceM / 1000.0
        return when (modeKey.lowercase()) {
            "walking", "bicycle" -> (km * CAR_CO2_G_PER_KM).roundToInt()
            "transit" -> (km * CAR_CO2_G_PER_KM * TRANSIT_SAVE_RATIO).roundToInt()
            else -> 0
        }
    }

    /** 거리 표기 — 1km 미만 `664m`, 이상 `1.2km`. */
    fun distanceLabel(distanceM: Double): String {
        if (!distanceM.isFinite() || distanceM < 0.0) return "--"
        if (distanceM < 1000.0) return "${distanceM.roundToInt()}m"
        val km = distanceM / 1000.0
        val s = String.format(java.util.Locale.US, "%.1f", km)
        return s.removeSuffix(".0") + "km"
    }

    /** 시간 표기 — 60분 미만 `N분`, 이상 `H시간 M분`. */
    fun durationLabel(elapsedSec: Double): String {
        if (!elapsedSec.isFinite() || elapsedSec < 0.0) return "--"
        val totalMin = (elapsedSec / 60.0).roundToInt().coerceAtLeast(1)
        return if (totalMin < 60) "${totalMin}분" else "${totalMin / 60}시간 ${totalMin % 60}분"
    }

    fun co2Label(grams: Int): String = if (grams >= 1000) "${grams / 1000}kg" else "${grams}g"

    /**
     * 모드별 요약 줄.
     *  도보: `12분 · 664m · 886걸음 · 35kcal`
     *  자전거: `12분 · 3.2km · 92kcal`
     *  대중교통: `34분 · 8.1km`
     *  차량: `12분 · 5.2km` (+ [efficiencyText] 있으면 ` · 15.2km/L`)
     */
    fun summaryLine(
        modeKey: String,
        elapsedSec: Double,
        distanceM: Double,
        steps: Int = -1,
        efficiencyText: String = ""
    ): String {
        val parts = ArrayList<String>()
        parts.add(durationLabel(elapsedSec))
        when (modeKey.lowercase()) {
            "walking" -> {
                val resolvedM = resolveWalkDistance(distanceM, steps)
                val stepCount = if (steps > 0) steps else estimateSteps(resolvedM)
                parts.add(distanceLabel(resolvedM))
                if (stepCount > 0) parts.add("${stepCount}걸음")
                val kcal = walkKcal(stepCount)
                if (kcal > 0) parts.add("${kcal}kcal")
            }
            "bicycle" -> {
                parts.add(distanceLabel(distanceM))
                val kcal = bikeKcal(distanceM)
                if (kcal > 0) parts.add("${kcal}kcal")
            }
            "transit" -> parts.add(distanceLabel(distanceM))
            else -> {
                parts.add(distanceLabel(distanceM))
                if (efficiencyText.isNotBlank()) parts.add(efficiencyText.trim())
            }
        }
        return parts.joinToString(" · ")
    }

    /** 친환경 한 줄 — 도보·자전거·대중교통 전용, 차량은 빈 문자열. */
    fun ecoLine(modeKey: String, distanceM: Double): String {
        val g = co2SavedGrams(modeKey, distanceM)
        if (g <= 0) return ""
        val how = when (modeKey.lowercase()) {
            "walking" -> "걸어서"
            "bicycle" -> "자전거로"
            "transit" -> "대중교통으로"
            else -> return ""
        }
        return "자동차 대신 ${how} CO₂ ${co2Label(g)} 줄였어요"
    }

    /** 도착 완료 화면 유지 시간(ms) — 도보 30초, 그 외 4초. */
    fun arrivalKeepMs(modeKey: String): Long =
        if (isWalkLike(modeKey)) WALK_ARRIVAL_KEEP_MS else DEFAULT_ARRIVAL_KEEP_MS
}
