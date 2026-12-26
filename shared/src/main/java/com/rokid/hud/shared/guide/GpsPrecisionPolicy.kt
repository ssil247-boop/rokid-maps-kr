package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v0.80 (GPS-MAP-PRECISION-01): **GPS 정밀화 · 교차로 체감 거리 보정 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 발니님 요청(2026-12-26 09:18): *"내비 안내시 gps 최대한 정교히할것 / 주요교차로 좌회전,우회전 안내시 gps만 의존하지말고
 * 지형지물, 지도등 참고해서 최대한 m후 방향전환인지 안내 및 지도상 내차표시"*
 * 실주행 제보(`feedback_1798243849565.json`, 야생화로): `distToNextM=32.4m`, `speed=0`,
 * *"교차로가 바로 앞에 있는데 30m 앞이라고 안내하고 있음"*
 *
 * GPS 원시 좌표만 보면 정지 중에는 정확도(±5~15m)만큼 거리가 흔들린다. 지도(경로 스냅 거리)를 기준으로 하되
 * **정확도와 속도를 함께 반영**해 체감 거리를 보정하고, 교차로 직전 정차 시에는 숫자 대신 `바로 앞`·`곧`으로 안내한다.
 */
object GpsPrecisionPolicy {

    /** 정차·서행으로 보는 속도(km/h) — 이 속도 이하면 교차로 직전 체감 보정을 적용한다. */
    const val STOPPED_KMH = 3f
    /** 저속(시내 정체) 상한(km/h) */
    const val LOW_SPEED_KMH = 25f

    /** 주행 중 고정밀 위치 요청 주기(ms) — v0.80: 800ms → 500ms 로 촘촘하게(2Hz 가능 기기에서 위치 갱신을 앞당긴다). */
    const val DRIVING_INTERVAL_MS = 500L
    /** 도보 위치 요청 주기(ms) */
    const val WALK_INTERVAL_MS = 600L

    /** 위치 정확도 가중치(0..1) — 정확도 ≤ 5m: 1.0, 30m 이상: 0.4 로 낮춘다(지도 매칭·거리 보정에 곱한다). */
    fun accuracyWeight(accuracyM: Float): Float {
        val a = if (accuracyM.isFinite() && accuracyM > 0f) accuracyM else 30f
        return when {
            a <= 5f -> 1.0f
            a >= 30f -> 0.4f
            else -> 1.0f - (a - 5f) / 25f * 0.6f
        }
    }

    /** 위치 요청 주기(ms) — 차량 주행 500ms, 도보 600ms. */
    fun updateIntervalMs(walking: Boolean): Long = if (walking) WALK_INTERVAL_MS else DRIVING_INTERVAL_MS

    /** 정지 중 위치 흔들림 반경(m) — 정확도의 절반, 최대 12m. */
    fun stationaryDriftM(accuracyM: Float): Double {
        val a = if (accuracyM.isFinite() && accuracyM > 0f) accuracyM.toDouble() else 10.0
        return (a * 0.5).coerceIn(1.0, 12.0)
    }

    /**
     * 교차로·방향전환까지 체감 거리(m) 보정 — 지도 경로 스냅 거리(`distM`)를 기준으로
     * **정차 시에는 정확도만큼 앞당겨**(정지선에 바짝 붙어 있음을 반영) 실제보다 멀게 보이지 않게 한다.
     * 저속·정확도 양호일수록 조금만 앞당기고, 정확도가 나쁠수록 그만큼 거리 신뢰를 낮춘다(최대 40%).
     */
    fun correctedDistToTurnM(distM: Double, speedKmh: Float, accuracyM: Float): Double {
        if (!distM.isFinite() || distM < 0.0) return distM
        val v = if (speedKmh.isFinite()) speedKmh.coerceAtLeast(0f) else 0f
        val drift = stationaryDriftM(accuracyM)
        val cut = when {
            v <= STOPPED_KMH -> drift
            v <= LOW_SPEED_KMH -> drift * 0.5
            else -> 0.0
        }
        return (distM - cut).coerceAtLeast(0.0)
    }

    /**
     * 교차로 직전 체감 구간 — 정차·저속에서 지도 거리가 이 안이면 숫자 대신 `바로 앞`/`곧`으로 말한다.
     * @return 2 = 바로 앞, 1 = 곧, 0 = 숫자 거리로 안내
     */
    fun approachLevel(distM: Double, speedKmh: Float, accuracyM: Float): Int {
        if (!distM.isFinite() || distM < 0.0) return 0
        val v = if (speedKmh.isFinite()) speedKmh.coerceAtLeast(0f) else 0f
        val a = if (accuracyM.isFinite() && accuracyM > 0f) accuracyM.coerceAtMost(30f) else 10f
        // 정지 시: 흔들림 반경을 반영해 `바로 앞` 폭을 넓힌다(32m·정확도 10m → 바로 앞).
        val nowM: Double
        val soonM: Double
        when {
            v <= STOPPED_KMH -> {
                nowM = 30.0 + a * 0.5      // 10m → 35m
                soonM = 60.0 + a * 1.0     // 70m
            }
            v <= LOW_SPEED_KMH -> {
                nowM = 18.0
                soonM = 45.0
            }
            else -> {
                nowM = 25.0
                soonM = 70.0
            }
        }
        return when {
            distM <= nowM -> 2
            distM <= soonM -> 1
            else -> 0
        }
    }

    /** 교차로·방향전환 체감 문구 — `바로 앞` / `곧` / 빈 문자열(숫자 거리 사용). */
    fun approachLabel(distM: Double, speedKmh: Float, accuracyM: Float): String = when (approachLevel(distM, speedKmh, accuracyM)) {
        2 -> "바로 앞"
        1 -> "곧"
        else -> ""
    }

    /**
     * 안경 HUD 거리 글자 — 교차로 직전 정차·저속이면 `바로 앞`/`곧`, 아니면 보정 거리(`30m`·`1.2km`).
     * 기존 표기(`formatDistance`)와 같은 형식을 유지한다.
     */
    fun hudDistanceText(distM: Double, speedKmh: Float, accuracyM: Float): String {
        if (!distM.isFinite() || distM < 0.0) return ""
        approachLabel(distM, speedKmh, accuracyM).let { if (it.isNotEmpty()) return it }
        val d = correctedDistToTurnM(distM, speedKmh, accuracyM)
        return formatDistance(d)
    }

    /** 음성용 거리 문장 조각 — `바로 앞` / `곧` / `약 30미터` — 뒤에 `좌회전입니다` 를 붙인다. */
    fun speechDistancePhrase(distM: Double, speedKmh: Float, accuracyM: Float): String {
        if (!distM.isFinite() || distM < 0.0) return ""
        when (approachLevel(distM, speedKmh, accuracyM)) {
            2 -> return "바로 앞"
            1 -> return "곧"
        }
        val d = correctedDistToTurnM(distM, speedKmh, accuracyM)
        val rounded = if (d >= 1000.0) ((d / 100.0).roundToInt() * 100).toDouble() else (d / 10.0).roundToInt() * 10.0
        return if (rounded >= 1000.0) String.format(java.util.Locale.US, "%.1f킬로미터", rounded / 1000.0)
        else "${rounded.roundToInt()}미터"
    }

    /** 앱의 거리 표기와 같은 형식 — `850m` · `1.2km`. */
    fun formatDistance(meters: Double): String {
        if (!meters.isFinite() || meters < 0.0) return ""
        return if (meters >= 1000.0) String.format(java.util.Locale.US, "%.1fkm", meters / 1000.0)
        else "${meters.roundToInt()}m"
    }

    /**
     * 지도 위 내 차 위치 보정 — 정지 중 GPS 흔들림(정확도/2, 최대 12m)에 비해 스냅 위치가 경로에서
     * [offRouteM] 만큼 벗어나 있으면 경로 위로 당겨 표시한다.
     * @return 지도에 그릴 내 차 위치가 경로에서 벗어난 정도(m) — 이 값이 [stationaryDriftM] 안이면 그대로 표시
     */
    fun withinDrift(offRouteM: Double, accuracyM: Float): Boolean {
        if (!offRouteM.isFinite()) return false
        return abs(offRouteM) <= stationaryDriftM(accuracyM) + 2.0
    }
}
