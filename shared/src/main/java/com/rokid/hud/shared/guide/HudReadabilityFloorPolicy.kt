package com.rokid.hud.shared.guide

import kotlin.math.max

/**
 * v0.87 (HUD-EYE-NIGHT-STROKE-FLOOR-01): **눈 피로 방지 디밍(eyeMode α 0.62)·야간·터널에서 선 굵기/밝기/글자 크기 하한** — 순수 Kotlin.
 *
 * 문제: `EyeComfortPolicy` 디밍(α 0.62)과 야간·터널 상태가 겹치면 1px 안팎의 얇은 선이 안경
 * 단색 `#00FF66` OLED 에서 사라져 보였다. 그래서 상태별 **하한(floor)** 을 정해 그보다 얇게/흐리게/작게
 * 그리지 않는다.
 *  - 선 굵기 하한: 평시 1.0px · 눈피로 디밍 1.4px · 야간 1.6px · 터널 1.8px (여러 조건이면 최대)
 *  - 알파(밝기) 하한: 0.62 (눈피로 디밍 계수) — 그 아래로 더 흐려지지 않는다
 *  - 글자 크기 하한: 평시 8px · 디밍/야간/터널 9px
 */
object HudReadabilityFloorPolicy {

    const val EYE_DIM_ALPHA = EyeComfortPolicy.DIM_ALPHA_SCALE
    const val MIN_ALPHA = 0.62f

    const val DEFAULT_STROKE_FLOOR = 1.0f
    const val EYE_STROKE_FLOOR = 1.4f
    const val NIGHT_STROKE_FLOOR = 1.6f
    const val TUNNEL_STROKE_FLOOR = 1.8f

    const val DEFAULT_TEXT_FLOOR = 8.0f
    const val EYE_TEXT_FLOOR = 9.0f
    const val NIGHT_TEXT_FLOOR = 9.0f
    const val TUNNEL_TEXT_FLOOR = 9.0f

    data class Floor(
        val strokePx: Float,
        val textPx: Float,
        val alpha: Float
    )

    /** 상태별 하한을 한 번에 계산한다. */
    fun of(eyeDim: Boolean, night: Boolean, tunnel: Boolean): Floor {
        var stroke = DEFAULT_STROKE_FLOOR
        var text = DEFAULT_TEXT_FLOOR
        if (eyeDim) {
            stroke = max(stroke, EYE_STROKE_FLOOR)
            text = max(text, EYE_TEXT_FLOOR)
        }
        if (night) {
            stroke = max(stroke, NIGHT_STROKE_FLOOR)
            text = max(text, NIGHT_TEXT_FLOOR)
        }
        if (tunnel) {
            stroke = max(stroke, TUNNEL_STROKE_FLOOR)
            text = max(text, TUNNEL_TEXT_FLOOR)
        }
        return Floor(stroke, text, MIN_ALPHA)
    }

    /** 요청 선 굵기에 하한 적용. */
    fun strokePx(requested: Float, eyeDim: Boolean, night: Boolean = false, tunnel: Boolean = false): Float {
        val r = if (requested.isFinite() && requested > 0f) requested else 0f
        return max(r, of(eyeDim, night, tunnel).strokePx)
    }

    /** 요청 글자 크기(px)에 하한 적용. */
    fun textPx(requested: Float, eyeDim: Boolean, night: Boolean = false, tunnel: Boolean = false): Float {
        val r = if (requested.isFinite() && requested > 0f) requested else 0f
        return max(r, of(eyeDim, night, tunnel).textPx)
    }

    /** 요청 알파 계수(0..1)에 하한 적용 — 눈피로 디밍 계수 0.62 아래로 내려가지 않는다. */
    fun alpha(requested: Float): Float {
        val r = if (requested.isFinite()) requested else 1f
        return r.coerceIn(MIN_ALPHA, 1f)
    }

    /** 요청 안드로이드 알파(0..255)에 하한 적용. */
    fun alphaInt(requested: Int): Int = max(requested.coerceIn(0, 255), (MIN_ALPHA * 255f).toInt())

    /** 디밍 색상 — [baseColor] 의 알파를 눈피로 계수(0.62)로 낮추되 하한 아래로 내려가지 않게. */
    fun dimColor(baseColor: Int, requestedAlpha: Float = EYE_DIM_ALPHA): Int {
        val a = (Color255.alphaOf(baseColor) * alpha(requestedAlpha)).toInt().coerceIn(0, 255)
        return (baseColor and 0x00FFFFFF) or (a shl 24)
    }

    /** 안드로이드 Color 없이 알파만 뽑는 작은 도우미. */
    object Color255 {
        fun alphaOf(color: Int): Int = (color ushr 24) and 0xFF
    }

    /**
     * HUD 상태 값으로 판정: eyeMode 디밍 비트, 야간(19~07시), 터널(구조물·안내문).
     */
    fun stateFloor(eyeMode: Int, hourOfDay: Int, tunnel: Boolean): Floor {
        val eyeDim = EyeComfortPolicy.isDim(eyeMode)
        val night = hourOfDay >= EyeComfortPolicy.NIGHT_START_HOUR || hourOfDay < EyeComfortPolicy.NIGHT_END_HOUR
        return of(eyeDim, night, tunnel)
    }
}
