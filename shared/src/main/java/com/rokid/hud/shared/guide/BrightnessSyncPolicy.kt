package com.rokid.hud.shared.guide

/**
 * v0.75 (v0.75-BRIGHT-SYNC-01): **안경 기본 밝기 단계 실시간 연동 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 사용자 요청(2026-12-25 09:16): *"내비앱 실행시 밝기조절을 기본안경 밝기와 연동되게할것 /
 * 내비실행시 기본안경밝기단계 변동에 따라 내비앱 밝기도 연동될것"*
 *
 * - 내비 앱(안경 HUD)의 자체 주야간 자동 커브·고정 밝기가 **안경(시스템) 기본 밝기**를 덮어쓰지 않는다.
 * - 안경 기본 밝기는 `Settings.System.SCREEN_BRIGHTNESS`(0..255) — 1~10 단계로 환산해 다룬다.
 * - 실행 중 기본 밝기 값이 바뀌면(시스템 설정 변경·안경 밝기 버튼) 창 밝기를 같은 비율로 즉시 맞춘다.
 * - 시스템 밝기 값을 읽지 못하면(≤0·미지원) 종전 자동 커브 값으로 폴백한다.
 */
object BrightnessSyncPolicy {

    /** Android `Settings.System.SCREEN_BRIGHTNESS` 최대값(기본 255). */
    const val SYSTEM_MAX = 255
    /** 안경 밝기 단계 범위 — 1(가장 어둠) ~ 10(최대). */
    const val MIN_LEVEL = 1
    const val MAX_LEVEL = 10
    /** 창 밝기 최소값 — 0(완전 꺼짐)으로 내려가지 않게. */
    const val MIN_WINDOW_FRACTION = 0.05f
    /** 기본 밝기와 현재 창 밝기가 같다고 볼 허용 오차. */
    const val MATCH_TOLERANCE = 0.02f

    /** 시스템 밝기 원값(0..255)이 유효한가 — 0 이하는 "모름". */
    fun hasSystemBrightness(raw: Int, max: Int = SYSTEM_MAX): Boolean =
        raw > 0 && max > 0 && raw <= max

    /** 시스템 밝기 원값 → 0..1 창 밝기 비율. 유효하지 않으면 -1(모름). */
    fun fractionFromSystem(raw: Int, max: Int = SYSTEM_MAX): Float {
        if (!hasSystemBrightness(raw, max)) return -1f
        return (raw.toFloat() / max.toFloat()).coerceIn(MIN_WINDOW_FRACTION, 1f)
    }

    /** 0..1 비율 → 안경 밝기 단계(1~10). */
    fun levelOf(fraction: Float): Int {
        if (!fraction.isFinite() || fraction <= 0f) return MIN_LEVEL
        return kotlin.math.round(fraction.coerceIn(0f, 1f) * MAX_LEVEL).toInt().coerceIn(MIN_LEVEL, MAX_LEVEL)
    }

    /** 시스템 밝기 원값 → 안경 밝기 단계(1~10). 모르면 -1. */
    fun levelFromSystem(raw: Int, max: Int = SYSTEM_MAX): Int {
        val f = fractionFromSystem(raw, max)
        return if (f < 0f) -1 else levelOf(f)
    }

    /** 안경 밝기 단계(1~10) → 0..1 창 밝기 비율. */
    fun fractionFromLevel(level: Int): Float =
        (level.coerceIn(MIN_LEVEL, MAX_LEVEL).toFloat() / MAX_LEVEL.toFloat()).coerceIn(MIN_WINDOW_FRACTION, 1f)

    /**
     * 내비 앱이 적용할 최종 창 밝기(0..1).
     * @param systemRaw `Settings.System.SCREEN_BRIGHTNESS` 원값(모르면 ≤0)
     * @param autoCurveFallback 시스템 밝기를 못 읽을 때만 쓰는 종전 자동 커브 값
     */
    fun resolve(systemRaw: Int, autoCurveFallback: Float, max: Int = SYSTEM_MAX): Float {
        val base = fractionFromSystem(systemRaw, max)
        if (base >= 0f) return base
        if (autoCurveFallback.isFinite() && autoCurveFallback > 0f) {
            return autoCurveFallback.coerceIn(MIN_WINDOW_FRACTION, 1f)
        }
        return -1f
    }

    /** 실행 중 기본 밝기 원값이 바뀌었는가 — 처음 읽음(prev ≤0 → 유효 값)도 변경으로 본다. */
    fun changed(prevRaw: Int, newRaw: Int): Boolean = prevRaw != newRaw

    /** 지금 창 밝기가 기본 밝기와 같은 단계인가 — 다르면 창 밝기를 다시 맞춘다. */
    fun needsApply(currentWindowBrightness: Float, targetFraction: Float): Boolean {
        if (!targetFraction.isFinite() || targetFraction <= 0f) return false
        if (!currentWindowBrightness.isFinite() || currentWindowBrightness < 0f) return true
        return kotlin.math.abs(currentWindowBrightness - targetFraction) > MATCH_TOLERANCE
    }

    /** 창 밝기 값이 유효한가 — `WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE(-1)` 은 "기본값"으로 본다. */
    fun isFixedOverride(brightness: Float): Boolean = brightness.isFinite() && brightness >= 0f
}
