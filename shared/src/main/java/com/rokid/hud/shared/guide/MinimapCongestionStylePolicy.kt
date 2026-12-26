package com.rokid.hud.shared.guide

/**
 * v0.81 (MINIMAP-CONGESTION-LINE-CUT-01): **안경 미니맵 혼잡 구간 표시 — 경로선을 지우지 않는 방식** — 순수 Kotlin.
 *
 * 발니님 실기기 제보(2026-12-26 11:57): `"내비 모의주행 차량 길안내시 지도상 안내선이 중간에 없어지는구간이 있네."`.
 *
 * 원인: `HudView.drawTripleMiniMap` 이 혼잡(`지체 lv 3`·`정체 lv 4`) 구간에서 밝은 `#00FF66` 경로선 위에
 * **거의 검정인 `#001809` 점선을 더 굵게 덮어** 단색 AR 안경에서 안내선이 통째로 잘려 사라진 것처럼 보였다.
 *
 * 이제 경로선(`#00FF66`)은 끊김 없이 **연속 유지**하고, 혼잡은 선을 지우지 않는 방법으로 구분한다.
 *  - 서행(lv 2): 경로선 바깥의 **넓은 반투명 헤일로**(#00FF66, 알파 낮음)
 *  - 지체(lv 3): 바깥쪽 **이중 윤곽선**(#00FF66 헤일로) + 경로선 위 **밝은 점선 헤일로**(덮지 않고 위에 얹는 밝은 점)
 *  - 정체(lv 4): 바깥 윤곽선 두 겹 + 더 촘촘한 밝은 점선 헤일로
 *  - 어떤 단계에서도 검정(`#001809`)으로 경로선을 덮지 않는다([overwritesRouteWithDark] = false).
 */
object MinimapCongestionStylePolicy {

    /** 혼잡으로 보는 교통 단계(2 서행 · 3 지체 · 4 정체) — [TrafficInfoPolicy.isCongested] 와 같은 기준. */
    fun isCongested(level: Int): Boolean = level >= 2

    /** 혼잡 구간을 검정으로 덮어 경로선을 지우는 방식인가 — 항상 false(v0.81 수정). */
    fun overwritesRouteWithDark(level: Int): Boolean = false

    /** 경로선 코어 굵이(px) 위에 얹는 바깥 윤곽선/헤일로 굵기(px). */
    fun outerHaloStroke(level: Int, coreStroke: Float): Float = when (level) {
        2 -> coreStroke + 5.5f
        3 -> coreStroke + 4.5f
        else -> coreStroke + 6.0f
    }

    /** 바깥 윤곽선 알파(0~255) — 서행은 옅게, 지체·정체는 더 밝게. */
    fun outerHaloAlpha(level: Int): Int = when (level) {
        2 -> 70
        3 -> 120
        else -> 150
    }

    /** 경로선 위에 얹는 **밝은 점선 헤일로**의 굵기(px) — 코어보다 가늘어야 경로선이 살아 보인다. */
    fun dottedHaloStroke(level: Int, coreStroke: Float): Float = when (level) {
        2 -> coreStroke
        3 -> coreStroke * 0.62f
        else -> coreStroke * 0.72f
    }

    /** 점선 on/off 길이(px) — 지체는 성기게, 정체는 촘촘하게. 서행은 점선 없음(null). */
    fun dottedDashIntervals(level: Int): FloatArray? = when (level) {
        2 -> null
        3 -> floatArrayOf(2.8f, 3.4f)
        else -> floatArrayOf(1.5f, 2.2f)
    }

    /** 점선 헤일로 알파(0~255) — 밝은 #00FF66. */
    fun dottedHaloAlpha(level: Int): Int = when (level) {
        2 -> 0
        3 -> 190
        else -> 230
    }

    /** 바깥 이중 윤곽선을 더 그리는가 — 지체·정체만(서행은 헤일로 하나). */
    fun doubleOutline(level: Int): Boolean = level >= 3

    /** 두 번째 바깥 윤곽선 오프셋(px, 코어 기준) — 정체가 가장 넓다. */
    fun secondOutlineExtra(level: Int): Float = when (level) {
        3 -> 2.4f
        else -> 3.2f
    }

    /** 혼잡 표시 색 — 항상 #00FF66 계열(검정 덮어쓰기 없음). */
    fun haloRgb(): Int = 0x00FF66
}
