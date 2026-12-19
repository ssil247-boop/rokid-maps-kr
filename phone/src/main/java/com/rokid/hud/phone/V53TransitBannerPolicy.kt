package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * v5.3 (#1) — **대중교통 승차 안내 배너 + 정거장 남음 표시**.
 *
 * 사용자 요청(2026-12-19):
 *  - *"도보 후 버스/지하철 정류장(역) 도착 시 몇 번 버스 / 몇 호선 탑승 안내 표시(폰 + 안경 HUD)"*
 *  - *"탑승 중 정류장/역 지날 때마다 현재 정류장명 + 남은 정거장 수(`3정거장 남음`) 표시·음성 안내"*
 *
 * 기존 v3.4 `TransitBoardingRules` 는 **음성** 문장만 있었고 화면 배너는 없었다.
 * 이 규칙은 승차 전(도보 중)·정류장 도착·승차 스텝 대기에서 **폰·안경 HUD 에 띄울 한 줄**을 만든다.
 *
 * | 시점 | 문구 |
 * | --- | --- |
 * | 도보 중(정류장까지 300m 밖) | `🚶 시청앞 정류장까지 240m · 72번 버스 탑승` |
 * | 정류장 도착(45m 안) | `🚏 시청앞 정류장 · 72번 버스 탑승` |
 * | 지하철 | `🚇 인천역 · 1호선 인천 방면 열차 탑승` |
 * | 탑승 중 정거장 통과 | `현재 남동구청 정류장 · 3정거장 남음` |
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`V53TransitBannerTest`)로 검증한다.
 */
object V53TransitBannerPolicy {

    /** 도보로 정류장/역에 "도착"했다고 보는 거리(m) — NavProgressBar / 자동 승차 판정과 같은 좁은 반경. */
    const val AT_STOP_RADIUS_M = 45.0

    /** 승차 스텝에 들어가 첫 정류장을 지나기 전 "대기"로 보는 거리(m). */
    const val WAITING_RADIUS_M = 300.0

    /** 도보 거리 문구 — 100m 미만 10m 단위, 1km 초과 `1.2km`. */
    fun walkDistance(meters: Double): String {
        val d = meters.coerceAtLeast(0.0)
        if (d >= 1000.0) return String.format(java.util.Locale.US, "%.1fkm", d / 1000.0)
        if (d >= 100.0) return "${(d / 10.0).roundToInt() * 10}m"
        return "${d.roundToInt()}m"
    }

    /** 승차 대상 이름 — 버스 `72번 버스`, 지하철 `1호선 인천 방면 열차`. */
    fun vehicleName(ride: NavigationStep): String = TransitBoardingRules.boardingName(ride).trim()

    /** 승차 정류장/역 이름 — `시청앞 정류장` / `인천역`. */
    fun stopLabel(ride: NavigationStep): String = TransitBoardingRules.stopLabel(ride).trim()

    /** 정류장/역 도착(또는 승차 대기) 배너 — `🚏 시청앞 정류장 · 72번 버스 탑승`. */
    fun atStopBanner(ride: NavigationStep): String {
        val icon = if (TransitBoardingRules.isSubway(ride)) "🚇" else "🚏"
        val stop = stopLabel(ride)
        val vehicle = vehicleName(ride)
        if (vehicle.isBlank()) return "$icon $stop"
        return "$icon $stop · $vehicle 탑승"
    }

    /** 도보 중 배너 — `🚶 시청앞 정류장까지 240m · 72번 버스 탑승`. */
    fun walkingBanner(ride: NavigationStep, distanceM: Double): String {
        val stop = stopLabel(ride)
        val vehicle = vehicleName(ride)
        val dist = walkDistance(distanceM)
        return if (vehicle.isBlank()) "🚶 ${stop}까지 $dist"
        else "🚶 ${stop}까지 $dist · $vehicle 탑승"
    }

    /**
     * 지금 위치 기준 승차 배너 한 줄. 승차와 무관하면 빈 문자열.
     *
     * @param ride 승차 스텝(도보 중이면 다음 승차 스텝, 승차 대기 중이면 그 승차 스텝)
     * @param distanceToStopM 승차 정류장/역까지 남은 거리(m)
     * @param onBoardWaiting 승차 스텝에 들어와 첫 정류장을 지나기 전(대기)인지
     */
    fun bannerFor(ride: NavigationStep?, distanceToStopM: Double, onBoardWaiting: Boolean): String {
        if (ride == null || distanceToStopM.isNaN() || distanceToStopM < 0.0) return ""
        return if (onBoardWaiting || distanceToStopM <= AT_STOP_RADIUS_M) atStopBanner(ride)
        else walkingBanner(ride, distanceToStopM)
    }

    /**
     * 탑승 중 현재 정류장/역 + 남은 정거장 수 — `현재 남동구청 정류장 · 3정거장 남음`
     * (`3정거장 남음` 이 사용자 요청 문구).
     */
    fun rideRemainLine(currentStopLabel: String, stopsLeft: Int): String {
        val n = stopsLeft.coerceAtLeast(0)
        val cur = currentStopLabel.trim()
        return when {
            n <= 0 && cur.isNotBlank() -> "현재 $cur · 곧 하차"
            n <= 0 -> "곧 하차"
            cur.isBlank() -> "${n}정거장 남음"
            else -> "현재 $cur · ${n}정거장 남음"
        }
    }

    /** 남은 정거장 수 문구 — `3정거장 남음`. */
    fun remainText(stopsLeft: Int): String = "${stopsLeft.coerceAtLeast(0)}정거장 남음"

    /** 하차 정류장 안내 문구 — `하차할 구월사거리 정류장까지 3정거장 남음`. */
    fun untilAlightText(alightLabel: String, stopsLeft: Int): String =
        "하차할 ${alightLabel.trim()}까지 ${stopsLeft.coerceAtLeast(0)}정거장 남음"
}
