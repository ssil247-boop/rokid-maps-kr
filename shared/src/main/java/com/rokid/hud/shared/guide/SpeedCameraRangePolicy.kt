package com.rokid.hud.shared.guide

/**
 * v6.7 (1): **과속 단속 카메라 알림·거리 표시 탄력 거리 정책** — 순수 계산(단위 테스트 대상).
 *
 * 사용자 지시(2026-12-23): *"과속 카메라 300m 전부터 알림 울림"* + *"화면에 현재 속도를 감안한
 * 적정 거리 전부터 남은 거리 표시(저속 300~400m, 중속 500~600m, 고속 800~1,000m)"*.
 *
 *  - 알림(경고음·짧은 안내)은 속도와 무관하게 **300m 전**부터 울린다.
 *  - 화면의 남은 거리 표시는 주행 속도에 따라 미리 보여 주는 거리가 달라진다.
 *      · 저속(40km/h 미만)   → 400m 전부터
 *      · 중속(40~79km/h)     → 600m 전부터
 *      · 고속(80km/h 이상)   → 1,000m 전부터
 *      · 속도 미상           → 500m 전부터
 *  - 폰은 이 범위 밖이면 `cameraDistM = -1` 로 보내고, 안경은 1,000m 까지를 표시 상한으로 받는다.
 *
 * 안드로이드에 의존하지 않는다.
 */
object SpeedCameraRangePolicy {

    /** 알림(경고음·단거리 안내) 기준 거리(m) — 속도와 무관하게 300m 전부터. */
    const val ALERT_RANGE_M = 300.0
    /** 저속 경계(km/h) — 이 미만이면 저속 구간. */
    const val LOW_SPEED_KMH = 40f
    /** 고속 경계(km/h) — 이 이상이면 고속 구간. */
    const val HIGH_SPEED_KMH = 80f
    /** 저속 표시 시작 거리(m) */
    const val LOW_DISPLAY_M = 400
    /** 중속 표시 시작 거리(m) */
    const val MID_DISPLAY_M = 600
    /** 고속 표시 시작 거리(m) */
    const val HIGH_DISPLAY_M = 1000
    /** 속도를 모를 때 표시 시작 거리(m) */
    const val UNKNOWN_DISPLAY_M = 500
    /** 표시 상한(m) — 안경·폰이 같은 값을 쓴다. */
    const val MAX_DISPLAY_M = HIGH_DISPLAY_M
    /** 폰이 미리 조회하는 최대 반경(m) — 표시 상한 + 100m 여유. */
    const val LOOKAHEAD_M = MAX_DISPLAY_M + 100.0

    /** 주행 속도(km/h)에 따른 남은 거리 표시 시작 거리(m). */
    fun displayRangeM(speedKmh: Float): Int = when {
        !speedKmh.isFinite() || speedKmh < 0f -> UNKNOWN_DISPLAY_M
        speedKmh < LOW_SPEED_KMH -> LOW_DISPLAY_M
        speedKmh < HIGH_SPEED_KMH -> MID_DISPLAY_M
        else -> HIGH_DISPLAY_M
    }

    /** 지금 속도에서 이 거리의 카메라 남은 거리를 화면에 표시할지. */
    fun shouldDisplay(distM: Double, speedKmh: Float): Boolean =
        !distM.isNaN() && distM >= 0.0 && distM <= displayRangeM(speedKmh)

    /** 300m 전 알림(경고음·짧은 안내) 거리 안인지. */
    fun shouldAlert(distM: Double): Boolean =
        !distM.isNaN() && distM >= 0.0 && distM <= ALERT_RANGE_M
}
