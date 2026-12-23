package com.rokid.hud.shared.guide

/**
 * v0.70 (D-2): **노면 색깔 유도선 단색(#00FF66) 4단 밝기 토큰** — 순수 상수.
 *
 * 공식 노면 색깔 유도선은 3색(분홍·연한녹색·녹색)이지만 Rokid 단색 녹색 HUD 에서는
 * 색 대신 **밝기 4단계 × 굵기 × 실선/점선 × 셰브론**으로 위계를 만든다.
 *
 *  - 내 갈래(내 경로):            100% · 굵은 실선 · 느린 셰브론
 *  - 교차로 내부(내 갈래 내부):     60% · 점선
 *  - 옆 갈래(다른 방향):            40% · 얇은 점선
 *  - 구분선:                        8%
 *
 * 근거: LoKID AIUI Monochrome 100/60/40/8% · 국토교통부 노면 색깔 유도선 매뉴얼(교차로 내부 점선).
 */
object HudBrightnessTokens {
    const val GREEN_HEX = "#00FF66"
    /** 내 갈래 — 100% */
    const val MY_BRANCH = 1.00f
    /** 교차로 내부 — 60% 점선 */
    const val INTERSECTION_INSIDE = 0.60f
    /** 옆 갈래 — 40% 얇은 점선 */
    const val OTHER_BRANCH = 0.40f
    /** 구분선 — 8% */
    const val DIVIDER = 0.08f

    /** 밝기 토큰 → 알파(0..255) */
    fun alphaOf(level: Float, baseAlpha: Int = 255): Int =
        Math.round(level.coerceIn(0f, 1f) * baseAlpha.coerceIn(0, 255)).toInt()
}
