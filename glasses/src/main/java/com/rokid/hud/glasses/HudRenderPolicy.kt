package com.rokid.hud.glasses

/**
 * v2.20: 안경 HUD 렌더링 정책 중 안드로이드 API에 의존하지 않는 순수 계산.
 *
 * - 지도 표시 방식: `road`(도로 단선 지도, 기존 v2.18) / `route_hud`(순수 경로선 HUD — BMW ConnectedRide·Garmin HUD 방식).
 *   순수 경로선 HUD에서는 배경 지도 타일을 **한 장도** 그리지(요청하지) 않고, 완전 검정(투명) 바탕 위에
 *   경로선·현재 위치 화살표·주요 지점·회전 안내·속도만 띄운다.
 * - 교차로 접근 시 자동 줌인(885rokidOS Auto-Zoom 방식): 다음 회전 교차로까지 [AUTO_ZOOM_RANGE_M] 250m 이내면
 *   지도·경로선을 한 단계 확대(차량 16→17, 도보 18→19)하고, 교차로를 지나 직진 구간으로 돌아오면 원래 줌으로 복귀한다.
 *   경계에서 깜빡이지 않도록 복귀는 [AUTO_ZOOM_RELEASE_M] 280m 로 조금 늦춘 히스테리시스를 둔다.
 * - 시선 정중앙 비우기(Even G1 / BMW Peripheral HUD 배치): 글자·회전 화살표·속도·상태줄은 상단 띠(화면 30% 위)와
 *   하단 가장자리(화면 70% 아래)에만 두고, 정중앙 40% 구간에는 아무 글자·상자도 두지 않는다.
 */
object HudRenderPolicy {

    const val MAP_STYLE_ROAD = "road"
    const val MAP_STYLE_ROUTE_HUD = "route_hud"

    /** 차량·대중교통 기본 지도 줌 */
    const val DRIVE_ZOOM = 16
    /** 도보 기본 지도 줌 (보도·골목·건물 윤곽선을 4배 크게) */
    const val WALK_ZOOM = 18
    /** 교차로 자동 줌인이 켜지는 거리(m) */
    const val AUTO_ZOOM_RANGE_M = 250.0
    /** 자동 줌인이 풀리는 거리(m) — 250m 경계 깜빡임 방지용 히스테리시스 */
    const val AUTO_ZOOM_RELEASE_M = 280.0
    /** 자동 줌인은 "한 단계 이상" 확대 — 기본 +1단계 */
    const val AUTO_ZOOM_STEP = 1
    /** 지원하는 최대 줌 (타일 서버 OSM/CartoDB 모두 z19까지 제공) */
    const val MAX_ZOOM = 19

    /** 주요 교차로로 보는 방향 토막 — OSRM·TMAP·네이버·구글의 표기를 모두 받아 준다. */
    private val INTERSECTION_TURN_TOKENS = setOf(
        "left", "right", "uturn", "roundabout", "rotary", "fork", "ramp"
    )

    /** 주요 교차로가 아닌 신호 — 직진, 출발·도착, 완만한 꺾임(slight), 차선 유지(keep), 합류(merge). */
    private val MINOR_MANEUVER_TOKENS = setOf(
        "straight", "depart", "arrive", "start", "continue", "slight", "keep", "merge"
    )

    /** 지도 표시 방식 문자열을 정규화한다. 모르는 값·빈 값은 기존 도로 단선 지도로 본다. */
    fun normalizeMapStyle(style: String?): String =
        if (style?.trim()?.lowercase() == MAP_STYLE_ROUTE_HUD) MAP_STYLE_ROUTE_HUD else MAP_STYLE_ROAD

    /** 순수 경로선 HUD 모드인가(배경 지도 타일 없이 경로선만). */
    fun isRouteHudMode(style: String?): Boolean = normalizeMapStyle(style) == MAP_STYLE_ROUTE_HUD

    /** 배경 지도 타일을 그려야 하는가 — 순수 경로선 HUD에서는 어떤 타일도 요청·표시하지 않는다. */
    fun drawsBaseMapTiles(style: String?): Boolean = !isRouteHudMode(style)

    /** 이동 수단에 따른 기본 지도 줌. */
    fun baseZoom(walking: Boolean): Int = if (walking) WALK_ZOOM else DRIVE_ZOOM

    /**
     * 주요 교차로·회전·분기 판단: 좌/우회전, 급회전(sharp), 유턴, 분기점(fork)·램프, 회전교차로만 true.
     * "turn-left", "sharp_right", "uturn-left", "roundabout-left" 처럼 제공자마다 다른 표기를 모두 받아 준다.
     * 직진(straight), 출발(depart), 도착(arrive), 완만한 꺾임(slight left/right), 빈 값은 false.
     */
    fun isIntersectionTurn(maneuver: String): Boolean {
        val tokens = maneuver.trim().lowercase()
            .replace('_', '-').replace(' ', '-')
            .split('-')
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        if (tokens.any { it in MINOR_MANEUVER_TOKENS }) return false
        return tokens.any { it in INTERSECTION_TURN_TOKENS }
    }

    /**
     * 다음 회전 교차로 접근으로 자동 줌인을 유지·시작할지.
     *
     * @param maneuver 현재 안내 단계의 방향 표기
     * @param distM 다음 안내 지점까지 남은 거리(m)
     * @param currentlyZoomed 직전 프레임에 이미 자동 줌인 상태였는지
     * @param hasGuidance 경로·안내가 실제로 표시 중인지(안전운전 모드가 아닌지)
     */
    fun shouldAutoZoom(
        maneuver: String,
        distM: Double,
        currentlyZoomed: Boolean,
        hasGuidance: Boolean = true
    ): Boolean {
        if (!hasGuidance) return false
        if (!isIntersectionTurn(maneuver)) return false
        if (distM < 0.0) return false
        val limit = if (currentlyZoomed) AUTO_ZOOM_RELEASE_M else AUTO_ZOOM_RANGE_M
        return distM <= limit
    }

    /**
     * 이번 프레임에 쓸 지도 줌 — 자동 줌인이면 기본 줌에서 한 단계 확대한다.
     * 차량·대중교통 16→17, 도보 18→19. 최대 [MAX_ZOOM] 을 넘지 않는다.
     */
    fun effectiveZoom(walking: Boolean, autoZoomed: Boolean): Int {
        val base = baseZoom(walking)
        val zoom = if (autoZoomed) base + AUTO_ZOOM_STEP else base
        return zoom.coerceAtMost(MAX_ZOOM)
    }

    // ── 시선 정중앙 비우기 배치 ─────────────────────────────────────────
    // 480x640 안경 화면 기준: 정중앙 구간 y=192..448(30%~70%)에는
    // 경로 안내 글자·회전 화살표·속도·상태줄·알림을 두지 않는다.

    /** 정중앙 보호 구간 비율(위) — 상단 요소는 화면 높이의 30% 위에서 끝나야 한다. */
    const val CENTER_FREE_TOP_FRACTION = 0.30f
    /** 정중앙 보호 구간 비율(아래) — 하단 요소는 화면 높이의 70% 아래에서 시작한다. */
    const val CENTER_FREE_BOTTOM_FRACTION = 0.70f

    /** 상단 안내 띠가 끝나도 되는 최대 y(= 화면 30%). */
    fun guidanceBandLimit(h: Float): Float = h * CENTER_FREE_TOP_FRACTION

    /** 하단 가장자리 요소(회전 화살표 상자·알림·안전운전 패널)가 시작해도 되는 최소 y(= 화면 70%). */
    fun bottomElementsTop(h: Float): Float = h * CENTER_FREE_BOTTOM_FRACTION

    /** 상단 띠 끝과 하단 요소 시작이 정중앙 구간(30%~70%)을 비웠는지. */
    fun centerKeptClear(topBandBottom: Float, bottomBandTop: Float, h: Float): Boolean =
        topBandBottom <= guidanceBandLimit(h) + 0.5f && bottomBandTop >= bottomElementsTop(h) - 0.5f
}
