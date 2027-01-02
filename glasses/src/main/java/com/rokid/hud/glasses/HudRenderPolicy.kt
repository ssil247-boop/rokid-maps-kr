package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.abs

/**
 * v2.20: 안경 HUD 렌더링 정책 중 안드로이드 API에 의존하지 않는 순수 계산.
 *
 * - 지도 표시 방식: `road`(도로 단선 지도, 기존 v2.18) / `route_hud`(순수 경로선 HUD — BMW ConnectedRide·Garmin HUD 방식).
 *   순수 경로선 HUD에서는 배경 지도 타일을 **한 장도** 그리지(요청하지) 않고, 완전 검정(투명) 바탕 위에
 *   경로선·현재 위치 화살표·주요 지점·회전 안내·속도만 띄운다.
 * - 교차로 접근 시 자동 줌인(885rokidOS Auto-Zoom 방식): 다음 회전 교차로까지 [AUTO_ZOOM_RANGE_M] 250m 이내면
 *   지도·경로선을 확대(차량 16→17, 도보는 추가 배율)하고, 교차로를 지나 직진 구간으로 돌아오면 원래 줌으로 복귀한다.
 *   경계에서 깜빡이지 않도록 복귀는 [AUTO_ZOOM_RELEASE_M] 280m 로 조금 늦춘 히스테리시스를 둔다.
 * - v2.21 도보 지도 확대: 타일 줌을 18 → **19**(OSM/CartoDB 최대 단계)로 올리고, 그 위에 [WALK_MAP_SCALE] 1.6배
 *   캔버스 확대를 더해 v2.20(zoom 18)보다 건물이 **약 3.2배** 크게 보이게 한다. 도보 타일은 [WALK_MAP_SCALE] 로
 *   미리 키운 해상도에서 윤곽선을 뽑아 선이 뭉개지지 않는다. 차량·대중교통은 그대로(배율 1.0).
 * - 시선 정중앙 비우기(Even G1 / BMW Peripheral HUD 배치): 글자·회전 화살표·속도·상태줄은 상단 띠(화면 30% 위)와
 *   하단 가장자리(화면 70% 아래)에만 두고, 정중앙 40% 구간에는 아무 글자·상자도 두지 않는다.
 */
object HudRenderPolicy {

    const val MAP_STYLE_ROAD = "road"
    const val MAP_STYLE_ROUTE_HUD = "route_hud"

    /** 차량·대중교통 기본 지도 줌 */
    const val DRIVE_ZOOM = 16
    /**
     * 도보 기본 타일 줌 — v2.21 에서 18 → 19 로 한 단계 더 확대했다.
     * 19 는 OSM/CartoDB 무료 타일이 제공하는 최대 단계라, 그보다 더 키울 때는 [WALK_MAP_SCALE] 캔버스 확대로 그린다.
     */
    const val WALK_ZOOM = 19
    /**
     * 도보 지도 캔버스 추가 확대 배율 — 타일 줌 위에 한 번 더 키워 건물을 크게 보여 준다.
     * v2.20(zoom 18) 대비 건물 크기는 `2 × WALK_MAP_SCALE` = 약 3.2배.
     */
    // v0.71 (WALK-01): 도보 안내 모드 지도 2배 확대(1.6 → 3.2) — 차량/자전거는 기존 축척 유지
    const val WALK_MAP_SCALE = 3.2f
    /** 교차로 자동 줌인 때 도보 추가 배율(타일 줌은 19에서 더 올릴 수 없어 화면 배율로 확대한다). */
    const val AUTO_ZOOM_SCALE = 1.25f
    /** 도보 확대 배율 하한 — v0.71 도보 2배 확대 기준(3.0 이상). */
    const val MIN_WALK_MAP_SCALE = 3.0f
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
     * 이번 프레임에 쓸 지도 줌(타일 단계) — 자동 줌인이면 기본 줌에서 한 단계 확대한다.
     * 차량·대중교통 16→17, 도보는 이미 최대 단계(19)라 19 그대로이고, 대신 [mapScale] 이 커진다.
     * v2.24: 교차로 집중 모드면 두 단계 확대(차량 16→18)해 교차로 주변 100~120m 만 보여 준다.
     * v2.27: **고속도로 IC/JC 분기**는 두 단계(4배) 대신 한 단계(2배)만 확대한다 — 고속에서 5배로
     *        당기면 분기 방향이 오히려 읽기 어렵고 차선이 화면 밖으로 밀린다.
     * 최대 [MAX_ZOOM] 을 넘지 않는다.
     */
    fun effectiveZoom(
        walking: Boolean,
        autoZoomed: Boolean,
        focused: Boolean = false,
        roadClass: String = ""
    ): Int {
        val base = baseZoom(walking)
        val zoom = when {
            focused -> base + focusZoomStep(roadClass)
            autoZoomed -> base + AUTO_ZOOM_STEP
            else -> base
        }
        return zoom.coerceAtMost(MAX_ZOOM)
    }

    /**
     * 이번 프레임에 타일·경로선을 그릴 때 곱할 화면 배율.
     * 차량·대중교통은 1.0(그대로), 도보는 [WALK_MAP_SCALE], 교차로 자동 줌인이면 여기에 [AUTO_ZOOM_SCALE] 을 더 곱한다.
     * v2.24: 교차로 집중 모드에서도 [AUTO_ZOOM_SCALE] 만큼 더 키운다.
     * v2.27: 고속도로 IC/JC 집중 모드는 화면 배율을 더 키우지 않는다(타일 한 단계 확대만).
     */
    fun mapScale(
        walking: Boolean,
        autoZoomed: Boolean,
        focused: Boolean = false,
        roadClass: String = ""
    ): Float {
        if (!walking) {
            return when {
                focused -> focusMapExtraScale(roadClass)
                autoZoomed -> 1f
                else -> 1f
            }
        }
        val extra = if (autoZoomed || focused) AUTO_ZOOM_SCALE else 1f
        return WALK_MAP_SCALE * if (focused) focusMapExtraScale(roadClass) else extra
    }

    // ── v2.24 교차로 집중 모드 ──────────────────────────────────────────
    // 사용자 요구: "교차로 좌,우회전등시 지도는 교차로만 표시하게 수정"
    //  좌·우회전·유턴·분기 등 회전 기동이 150m 안으로 들어오면 그 교차로 주변만 확대해 보여 주고,
    //  교차로를 지나 직진 구간으로 넘어가면 원래 주행 지도로 자동 복귀한다.

    /** 교차로 집중 모드로 들어가는 거리(m) */
    const val FOCUS_RANGE_M = 150.0
    /** 교차로 집중 모드가 풀리는 거리(m) — 경계 깜빡임 방지 히스테리시스 */
    const val FOCUS_RELEASE_M = 190.0
    /** 집중 모드에서 더 확대하는 타일 단계(차량 16 → 18) */
    const val FOCUS_ZOOM_STEP = 2
    /** 집중 모드에서 지도에 보여 주는 교차로 주변 반경(m) — 이 밖의 경로·표시는 그리지 않는다. */
    const val FOCUS_RADIUS_M = 130.0

    /**
     * 교차로 집중 모드를 켤지.
     *
     * @param maneuver 지금 안내 중인 회전 방향(좌·우·유턴·분기·램프·회전교차로만 대상)
     * @param distM 그 회전 지점까지 남은 거리(m)
     * @param currentlyFocused 직전 프레임에 집중 모드였는지(해제는 [FOCUS_RELEASE_M] 까지 늦춘다)
     * @param hasGuidance 경로·안내가 표시 중인지
     * @param turnKnown 회전 지점 좌표를 폰에서 받았는지(없으면 교차로를 중심에 둘 수 없다)
     */
    fun shouldFocusIntersection(
        maneuver: String,
        distM: Double,
        currentlyFocused: Boolean,
        hasGuidance: Boolean = true,
        turnKnown: Boolean = true
    ): Boolean {
        if (!hasGuidance || !turnKnown) return false
        if (!isIntersectionTurn(maneuver)) return false
        if (distM < 0.0) return false
        val limit = if (currentlyFocused) FOCUS_RELEASE_M else FOCUS_RANGE_M
        return distM <= limit
    }

    /** 집중 모드에서 지도 중심을 플레이어와 교차로 **사이**에 둘 때 교차로 쪽으로 두는 비율. */
    const val FOCUS_CENTER_TURN_WEIGHT = 0.5

    // ── v2.27 고속도로 구분 ───────────────────────────────────────────────
    // 사용자 요청(2026-12-18): "고속도로 구분"
    //  폰이 보내 준 `roadClass`(highway|general)로 안경 HUD 상단에 `고속도로` 배지를 띄우고,
    //  IC/JC 분기에서는 과도한 근접 확대(4배 타일 × 1.25 배율 = 5배) 대신 한 단계(2배)만 확대한다.

    const val ROAD_CLASS_HIGHWAY = "highway"
    const val ROAD_CLASS_GENERAL = "general"

    /** 이번 프레임 도로가 고속도로(자동차전용도로 포함)인가. */
    fun isHighwayRoad(roadClass: String?): Boolean =
        roadClass?.trim()?.lowercase() == ROAD_CLASS_HIGHWAY

    /**
     * v0.69 (6): 현재 주행 위치·도로명 배지 — 고속도로면 고속도로명 전체(`경부고속도로`),
     * 일반도로면 시·도 군·구·동(`인천 서구 가정동`). [locationLabel] 이 비면 기존 배지로 폴백한다.
     */
    fun locationBadgeText(
        locationLabel: String?,
        roadClass: String?,
        roadName: String?,
        highwayGuide: String? = null
    ): String {
        val loc = locationLabel?.trim().orEmpty()
        if (loc.isNotEmpty()) return loc
        val highway = isHighwayRoad(roadClass) ||
            com.rokid.hud.shared.guide.LocationLabelPolicy.isHighwayName(roadName)
        if (highway) {
            val hw = com.rokid.hud.shared.guide.LocationLabelPolicy.formatHighwayName(roadName, highwayGuide)
            if (hw.isNotBlank()) return hw
        }
        return highwayBadgeText(roadClass, roadName.orEmpty())
    }

    /**
     * v0.69 (4): 고가도로 표시 문구 — `고가도로 진입` vs `고가도로 옆길`(지상 측도).
     * 구조물 이름이 있으면 앞에 붙인다(`○○고가도로 진입`). 그 밖의 구조물은 빈 문자열.
     */
    fun tripleStructureLabel(structureKind: String?, structureName: String? = null): String {
        val kind = structureKind?.trim()?.lowercase().orEmpty()
        val name = structureName?.trim().orEmpty()
        val base = when {
            name.isBlank() -> "고가도로"
            name.contains("고가") -> name
            else -> "${name}고가도로"
        }
        return when (kind) {
            "overpass" -> "$base 진입"
            "overpass_side" -> "$base 옆길"
            // v0.84 (TRIPLE-BRIDGE-LABEL-01): 교량 그림만 있고 이름이 없던 상태 해결 — `${name} 진입`
            "bridge" -> "${name.ifBlank { "교량" }} 진입"
            else -> ""
        }
    }

    /**
     * 안경 상단에 띄울 고속도로 배지 문구. 고속도로가 아니면 빈 문자열(배지를 그리지 않는다).
     * 도로명이 있고 배지와 겹치지 않으면 `고속도로 · 경부`처럼 짧게 붙인다.
     */
    fun highwayBadgeText(roadClass: String?, roadName: String): String {
        if (!isHighwayRoad(roadClass)) return ""
        val name = roadName.trim()
            .replace("고속도로", "")
            .replace("고속국도", "")
            .replace("자동차전용도로", "")
            .replace("도시고속화도로", "")
            .trim()
        return if (name.isBlank()) "고속도로" else "고속도로 $name"
    }

    /** 집중 모드에서 더 확대하는 타일 단계 — 일반도로 2단계(4배), 고속도로 1단계(2배). */
    fun focusZoomStep(roadClass: String?): Int =
        if (isHighwayRoad(roadClass)) FOCUS_ZOOM_STEP_HIGHWAY else FOCUS_ZOOM_STEP

    /** 집중 모드의 화면 배율 — 일반도로는 1.25배 더, 고속도로는 그대로. */
    fun focusMapExtraScale(roadClass: String?): Float =
        if (isHighwayRoad(roadClass)) 1f else AUTO_ZOOM_SCALE

    /** 고속도로 IC/JC 집중 모드의 타일 확대 단계(2배) */
    const val FOCUS_ZOOM_STEP_HIGHWAY = 1

    /** 고속도로 배지 상자 높이(px) */
    const val ROAD_BADGE_HEIGHT = 18f    /** 고속도로 배지 좌우 여백(px) */
    const val ROAD_BADGE_PAD_X = 6f
    /** 배지 글자 폭 어림값(px) — 13px 고정폭 글꼴의 한글 글자 폭. 배치 검사용 순수 계산 */
    const val ROAD_BADGE_CHAR_PX = 13f

    /** 배지 상자 폭(px) — 글자 수 × 글자 폭 + 좌우 여백. */
    fun roadBadgeWidthPx(text: String): Float =
        if (text.isBlank()) 0f else text.length * ROAD_BADGE_CHAR_PX + ROAD_BADGE_PAD_X * 2

    /**
     * 고속도로 배지 사각형 (left, top, right, bottom).
     * 상단 띠 왼쪽에 놓여 오른쪽의 남은 거리 글자·정중앙 보호 구간을 침범하지 않는다.
     */
    fun roadBadgeRect(left: Float, top: Float, text: String, textSizePx: Float = 13f): FloatArray {
        val charPx = if (textSizePx > 0f) textSizePx else ROAD_BADGE_CHAR_PX
        val w = if (text.isBlank()) 0f else text.length * charPx + ROAD_BADGE_PAD_X * 2
        return floatArrayOf(left, top, left + w, top + ROAD_BADGE_HEIGHT)
    }

    /** 안경 지도에 이름표를 다는 주요 지점 최대 개수 — 건물·라벨이 시야를 덮지 않게 4곳. */
    fun maxLandmarkLabels(): Int = 4

    // ── v2.28 표시 모드 유지 ───────────────────────────────────────────
    // 사용자 요청(2026-12-18): *"내비하단 모드시 내비안내종료되었다고 전체모드로 화면 변경하지마"*
    //  안내가 끝나면(도착·중지·취소) 앱은 화면을 안전운전(전체) 모드로 바꿨다. 사용자가 고른
    //  하단 모드(스트립·스플릿)를 그대로 쓰고 있었으면, 안내가 끝나도 그 모드를 유지한다.

    /**
     * 안내가 끝난 뒤(안전운전·대기 화면)에 쓸 표시 모드.
     * **사용자가 고르거나 폰이 지정한 모드를 그대로 돌려준다** — 전체 모드로 강제 전환하지 않는다.
     */
    fun layoutModeWhileIdle(chosen: MapLayoutMode): MapLayoutMode = chosen

    /** 하단 모드(화면 아래 띠에 지도·안내를 그리는 모드)인가. v3.0: 하단 3분할 AR HUD 포함. */
    fun isBottomMode(mode: MapLayoutMode): Boolean =
        mode == MapLayoutMode.MINI_BOTTOM || mode == MapLayoutMode.MINI_SPLIT ||
            mode == MapLayoutMode.BOTTOM_TRIPLE

    // ── v2.28 차선 박스 (하단 회전 화살표 옆) ─────────────────────────────
    // 사용자 요청(2026-12-18): *"좌우회전시 하단 모드시 좌우회전 표시 옆에 차선 안내박스 표시"*
    //  차선 칸을 회전 화살표 박스 **바로 옆**에 나란히 그린다(예: `[↰][↰][ ][ ]`).

    /** 차선 칸 하나의 폭(px) */
    const val LANE_CELL_W = 16f
    /** 차선 칸 하나의 높이(px) */
    const val LANE_CELL_H = 20f
    /** 차선 칸 사이 간격(px) */
    const val LANE_CELL_GAP = 2f
    /** 회전 화살표 박스와 첫 칸 사이 간격(px) */
    const val LANE_CELL_START_GAP = 6f
    /** 그릴 수 있는 최대 칸 수(프로토콜 [LaneGuidePolicy.MAX_LANES] 와 같다) */
    const val LANE_CELL_MAX = 5

    /** 차선 칸 줄 전체 폭(px) — 칸 수가 0이면 0. */
    fun laneRowWidthPx(count: Int): Float {
        val n = count.coerceIn(0, LANE_CELL_MAX)
        if (n <= 0) return 0f
        return n * LANE_CELL_W + (n - 1) * LANE_CELL_GAP
    }

    /**
     * 차선 칸 줄의 사각형 (left, top, right, bottom).
     * 하단 회전 화살표 박스(중심 w/2, 아래 여백 8)의 오른쪽에 나란히 두고 세로 가운데를 맞춘다.
     *
     * @param arrowBoxSize 하단 회전 화살표 박스 한 변(px)
     * @param bottomMargin 화면 아래 끝 여백(px)
     */
    fun laneRowRect(
        w: Float,
        h: Float,
        count: Int,
        arrowBoxSize: Float = 44f,
        bottomMargin: Float = 8f
    ): FloatArray {
        val n = count.coerceIn(0, LANE_CELL_MAX)
        val rowW = laneRowWidthPx(n)
        val centerY = h - bottomMargin - arrowBoxSize / 2f
        val left = w / 2f + arrowBoxSize / 2f + LANE_CELL_START_GAP
        return floatArrayOf(left, centerY - LANE_CELL_H / 2f, left + rowW, centerY + LANE_CELL_H / 2f)
    }

    /** 차선 칸 하나의 사각형 (left, top, right, bottom). */
    fun laneCellRect(row: FloatArray, index: Int): FloatArray {
        val left = row[0] + index * (LANE_CELL_W + LANE_CELL_GAP)
        return floatArrayOf(left, row[1], left + LANE_CELL_W, row[3])
    }

    /**
     * 차선 칸 줄이 화면 안에 들어오는가 — 480px 폭에서 5칸까지 들어간다.
     * 화면 밖으로 나가면 호출부는 칸을 끝에서 줄이거나 그리지 않는다.
     */
    fun laneRowOnScreen(w: Float, h: Float, count: Int): Boolean {
        if (count <= 0) return false
        val r = laneRowRect(w, h, count)
        return r[0] >= 0f && r[2] <= w && r[1] >= 0f && r[3] <= h && r[2] > r[0] && r[3] > r[1]
    }

    /** 차선 칸 화살표 글자. 쓸 수 없는 칸(`-`)은 빈 문자열이다. */
    fun laneCellGlyph(code: String): String = when (code.trim().uppercase()) {
        "L" -> "\u21B0"
        "R" -> "\u21B1"
        "U" -> "\u21B6"
        "S" -> "\u2191"
        else -> ""
    }

    // ── v2.28 지하차도 / 고속도로 진입 배지 ────────────────────────────────

    /** 지하차도 배지 문구 — `지하차도 진입` · `지하차도 우측 옆길` · `지하차도 좌측 옆길`. */
    fun underpassBadgeText(underpass: String?, name: String = ""): String {
        val label = when {
            name.isBlank() -> "지하차도"
            name.contains("지하차도") -> name.trim()
            else -> "${name.trim()} 지하차도"
        }
        return when (underpass?.trim()?.lowercase()) {
            "enter" -> "$label 진입"
            "side" -> "$label 우측 옆길"
            "side_left" -> "$label 좌측 옆길"
            else -> ""
        }
    }

    /** 고속도로 진입 배지 — 진입할 때만. 주의는 하단 경고 밴드가 맡는다. */
    fun highwayEntryBadgeText(highwayEntry: String?): String =
        if (highwayEntry?.trim()?.lowercase() == "enter") "고속도로 진입" else ""

    /** 고속도로 진입 주의인가 — 하단 경고 밴드 입력으로 쓴다. */
    fun isHighwayCaution(highwayEntry: String?): Boolean =
        highwayEntry?.trim()?.lowercase() == "caution"

    /** 위도 1도당 미터 */
    private const val METERS_PER_DEG_LAT = 111_320.0

    /** 웹 메르카토르 타일 줌 단계에서의 미터/픽셀 (위도 [latDeg] 기준). */
    fun metersPerPixel(zoom: Int, latDeg: Double): Double =
        156_543.03392 * kotlin.math.cos(Math.toRadians(latDeg)) / (1 shl zoom)

    /**
     * 집중 모드에서 지도 중심(플레이어와 교차로의 중간)이 정해졌을 때,
     * 플레이어와 교차로가 화면 안에 모두 들어오는지 — 겹침·화면 밖 이탈 검사에 쓴다.
     *
     * @param separationM 플레이어와 교차로의 거리(m)
     * @param h 화면 높이(px)
     * @param w 화면 폭(px)
     */
    fun focusFitsOnScreen(
        separationM: Double,
        w: Float,
        h: Float,
        latDeg: Double,
        focused: Boolean = true
    ): Boolean {
        val mpp = metersPerPixel(effectiveZoom(walking = false, autoZoomed = false, focused = focused), latDeg) /
            mapScale(walking = false, autoZoomed = false, focused = focused)
        if (mpp <= 0.0) return false
        val halfOffsetM = separationM * FOCUS_CENTER_TURN_WEIGHT
        // 여유(플레이어 화살표 크기·교차로 표식 반지름) 26px
        val marginPx = 26.0
        val maxHalfM = minOf(w / 2.0, h / 2.0) * mpp - marginPx * mpp
        return halfOffsetM <= maxHalfM
    }

    /** 집중 모드 중심 좌표 — 플레이어와 교차로의 중간([FOCUS_CENTER_TURN_WEIGHT]). */
    fun focusCenter(playerLat: Double, playerLng: Double, turnLat: Double, turnLng: Double): DoubleArray =
        doubleArrayOf(
            playerLat + (turnLat - playerLat) * FOCUS_CENTER_TURN_WEIGHT,
            playerLng + (turnLng - playerLng) * FOCUS_CENTER_TURN_WEIGHT
        )

    /** 두 좌표 사이 거리(m) — 교차로 반경 필터에 쓴다. */
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * METERS_PER_DEG_LAT
        val dLng = (lng2 - lng1) * METERS_PER_DEG_LAT * kotlin.math.cos(Math.toRadians((lat1 + lat2) / 2.0))
        return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
    }

    /**
     * 차량 기본 지도(zoom 16) 대비 이번 프레임 지도의 실제 확대 배율 —
     * 타일 단계(2^zoom)와 화면 배율([mapScale])을 함께 곱한 값이다(문서·테스트용).
     */
    fun magnificationVsDrive(walking: Boolean, autoZoomed: Boolean): Double {
        val tileFactor = (1 shl effectiveZoom(walking, autoZoomed)).toDouble() / (1 shl DRIVE_ZOOM)
        return tileFactor * mapScale(walking, autoZoomed)
    }

    /** v2.20(도보 zoom 18, 배율 1.0 = 차량 대비 4배) 대비 건물이 몇 배 커 보이는지 — 회귀 확인용. */
    fun magnificationVsV220Walking(): Double =
        magnificationVsDrive(walking = true, autoZoomed = false) /
            ((1 shl 18).toDouble() / (1 shl DRIVE_ZOOM))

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

    // ── v2.21 도보 회전 화살표 상자 배치 ─────────────────────────────────

    /** 도보 회전 화살표 상자 한 변 길이(px) — 차량 하단 박스(44)보다 큰 78. */
    const val WALK_ARROW_BOX_SIZE = 78f
    /** 상자와 화면 아래 끝 사이 여백(px). */
    const val WALK_ARROW_BOX_MARGIN = 8f
    /** 상자 위 거리 글자 한 줄이 차지하는 높이(px). */
    const val WALK_ARROW_LABEL_HEIGHT = 18f
    /** 상자 위 거리 글자 영역의 가로 반폭(px) — 상자 가운데 정렬. */
    const val WALK_ARROW_LABEL_HALF_WIDTH = 34f

    /**
     * 도보 회전 화살표 상자의 사각형 (left, top, right, bottom).
     * 화면 아래 가장자리 가운데에 두어 **정중앙 40% 걷는 길을 가리지 않는다**.
     * 480x640 · 640x480 · 480x480 어느 화면에서도 화면 밖으로 나가지 않고,
     * 상자 위쪽(거리 글자 포함)도 [bottomElementsTop] 아래에 머문다.
     */
    fun walkArrowBoxRect(w: Float, h: Float): FloatArray {
        val size = WALK_ARROW_BOX_SIZE
        val cx = w / 2f
        val bottom = h - WALK_ARROW_BOX_MARGIN
        val top = bottom - size
        return floatArrayOf(cx - size / 2f, top, cx + size / 2f, bottom)
    }

    /** 도보 거리 글자가 놓이는 영역 (상자 바로 위 한 줄) — 상자와 겹치지 않는지 검사에 쓴다. */
    fun walkArrowLabelRect(w: Float, h: Float): FloatArray {
        val box = walkArrowBoxRect(w, h)
        val cx = w / 2f
        return floatArrayOf(cx - WALK_ARROW_LABEL_HALF_WIDTH, box[1] - WALK_ARROW_LABEL_HEIGHT, cx + WALK_ARROW_LABEL_HALF_WIDTH, box[1])
    }

    /**
     * 도보 회전 화살표를 띄우는가 — 도보 안내 중이고 안내 문장이 있을 때.
     * 도착 화면(목적지 도착)에서는 띄우지 않는다.
     */
    fun showsWalkArrow(walking: Boolean, hasGuidance: Boolean, arrived: Boolean): Boolean =
        walking && hasGuidance && !arrived

    /**
     * 도보 화면에서 화살표·안내 문장에 쓸 방향 — 폰이 보내 준 "다음 회전"이 있으면 그것을 쓴다.
     * (스텝의 maneuver 는 그 스텝 **시작** 지점의 회전이라, 걷는 동안 화면에 띄우면 이미 지나온 회전이 된다.)
     */
    fun walkingManeuver(current: String, next: String): String =
        if (next.isNotBlank()) next else current

    /** 도보 화면에서 안내 문장 — "다음 회전" 문장이 있으면 그것을 쓴다. 없으면 지금 스텝 문장. */
    fun walkingInstruction(current: String, next: String): String =
        if (next.isNotBlank()) next else current

    // ── v2.25 하단 경고 밴드(내비 안내 바로 위) ─────────────────────────
    // 사용자 요청(2026-12-17): "어린이보호구역 등 경고 현출은 다른글과 겹치지않게 HUD 하단에서
    // 내비안내시 그 위에 경고 현출로 바꿔죠"
    //
    //  경고(어린이보호구역·단속카메라·구간단속·과속)는 **한 줄**로만 띄운다(우선순위 1건).
    //  자리는 하단 내비 안내(회전 화살표 박스 / 도보 화살표 상자)가 쓰는 띠의 **바로 위**다.
    //  → 하단 내비 글자·상단 상태줄·정중앙 지도/교차로 마커와 절대 겹치지 않는다.

    /** 경고 배너 높이(px) */
    const val WARNING_BAND_HEIGHT = 24f
    /** 경고 배너와 하단 내비 안내 사이 여백(px) */
    const val WARNING_BAND_GAP = 4f
    /** 경고 배너 좌우 여백(px) */
    const val WARNING_BAND_MARGIN_X = 8f
    /** 하단 내비 요소가 없을 때도 화면 아래 끝에서 띄우는 여백(px) */
    const val BOTTOM_NAV_MARGIN = 8f

    /**
     * 하단 내비 안내가 차지하는 높이(px).
     * 차량은 하단 회전 화살표 박스(44+8), 도보는 회전 화살표 상자(78+8) + 그 위 거리 글자(18),
     * 둘 다 없으면 아래 여백만.
     */
    fun bottomNavHeight(walking: Boolean, arrowBox: Boolean): Float = when {
        walking -> WALK_ARROW_BOX_SIZE + WALK_ARROW_BOX_MARGIN + WALK_ARROW_LABEL_HEIGHT
        arrowBox -> 44f + BOTTOM_NAV_MARGIN
        else -> BOTTOM_NAV_MARGIN
    }

    /** 하단 내비 안내 영역 (left, top, right, bottom) — 화면 아래 끝까지. */
    fun bottomNavRect(w: Float, h: Float, walking: Boolean, arrowBox: Boolean): FloatArray {
        val navH = bottomNavHeight(walking, arrowBox)
        return floatArrayOf(0f, h - navH, w, h)
    }

    /** 경고 배너 영역 (left, top, right, bottom) — 하단 내비 안내 **바로 위**. */
    fun warningBandRect(w: Float, h: Float, walking: Boolean, arrowBox: Boolean): FloatArray {
        val navH = bottomNavHeight(walking, arrowBox)
        val bottom = h - navH - WARNING_BAND_GAP
        val top = bottom - WARNING_BAND_HEIGHT
        return floatArrayOf(WARNING_BAND_MARGIN_X, top, w - WARNING_BAND_MARGIN_X, bottom)
    }

    /** 상단 상태줄·안내 띠 영역 (left, top, right, bottom) — 화면 위 끝부터 30% 까지. */
    fun topBandRect(w: Float, h: Float): FloatArray =
        floatArrayOf(0f, 0f, w, guidanceBandLimit(h))

    /** 정중앙 보호 구간(30%~70%) 사각형 — 경고 배너가 이 안으로 들어오면 안 된다. */
    fun centerFreeRect(w: Float, h: Float): FloatArray = floatArrayOf(
        0f, guidanceBandLimit(h), w, bottomElementsTop(h)
    )

    /** 두 사각형(left, top, right, bottom)이 겹치는가. 접촉(경계 일치)은 겹침으로 보지 않는다. */
    fun rectsIntersect(a: FloatArray, b: FloatArray): Boolean =
        a[0] < b[2] - 0.5f && b[0] < a[2] - 0.5f && a[1] < b[3] - 0.5f && b[1] < a[3] - 0.5f

    /** 경고 배너가 화면 안에 들어오는가. */
    fun warningBandOnScreen(w: Float, h: Float, walking: Boolean, arrowBox: Boolean): Boolean {
        val r = warningBandRect(w, h, walking, arrowBox)
        return r[0] >= 0f && r[2] <= w && r[1] >= 0f && r[3] <= h && r[2] > r[0] && r[3] > r[1]
    }

    // 경고 우선순위 — 한 줄만 띄우므로 급한 것부터.
    /** v3.9: 주차장·건물 내 — 턴바이턴 안내를 잠시 멈춘 상태(조용한 안내) */
    const val WARNING_PRIORITY_INDOOR_PARKING = 0
    /** 과속 배너(깜빡임) */
    const val WARNING_PRIORITY_OVERSPEED = 1
    /** 어린이보호구역 안(깜빡임) */
    const val WARNING_PRIORITY_SCHOOL_ZONE_IN = 2
    /** 구간단속 구간 */
    const val WARNING_PRIORITY_SECTION = 3
    /** 어린이보호구역 진입 전 */
    const val WARNING_PRIORITY_SCHOOL_ZONE_AHEAD = 4
    /** 전방 과속 단속카메라 */
    const val WARNING_PRIORITY_CAMERA = 5
    /** v3.9: 전방 톨게이트 — 이름·차종별 예상 통행료 */
    const val WARNING_PRIORITY_TOLLGATE = 6
    /** v3.9: 전방 도로표지판/위험구간(보행자·급커브·결빙·낙석·급경사) */
    const val WARNING_PRIORITY_ROAD_SIGN = 7
    /** 옆에 고속도로 진입 램프·IC가 있는데 경로는 일반도로(옆길) — 가장 약한 경고 */
    const val WARNING_PRIORITY_HIGHWAY_CAUTION = 8

    /** v3.9: 주차장·건물 내 안내 문구(안경 HUD) */
    const val INDOOR_PARKING_TEXT = "주차장/건물 내 — 도로 진입 시 안내 시작"

    /** v3.9: 안경테 1회 터치 후 음성 제보를 듣는 동안 HUD 제목 */
    const val VOICE_FIELD_REPORT_TITLE = "🎤 음성 제보 대기 중..."

    /** v3.9: 음성 듣기 오버레이 제목 — 음성 제보 메시지면 제보 대기 문구, 아니면 목적지 문구. */
    fun voiceListeningTitle(voiceMessage: String, voiceDestination: String): String {
        if (voiceMessage.contains("제보") || voiceDestination.contains("제보")) return VOICE_FIELD_REPORT_TITLE
        return "목적지를 말씀하세요"
    }

    /** 경고 배너 한 줄 + 깜빡임 여부 + 우선순위 */
    data class HudWarning(val text: String, val blinking: Boolean, val priority: Int)

    /** 경고 배너를 만들 때 쓰는 값 — Android 에 의존하지 않는 순수 입력. */
    data class WarningInput(
        val overSpeed: Boolean = false,
        val speedKmh: Int = 0,
        val speedLimitKmh: Int = -1,
        val inSchoolZone: Boolean = false,
        val schoolZoneDistM: Int = -1,
        val schoolZoneName: String = "",
        val sectionRemainingM: Int = -1,
        val sectionAvgKmh: Float = -1f,
        val cameraDistM: Int = -1,
        val cameraLimitKmh: Int = -1,
        /** v3.6: 전방 카메라가 사용자 제보 이동식 단속 카메라인지 */
        val cameraIsMobile: Boolean = false,
        /** v0.80 (SIGNAL-SPEED-CAM-ICON-01): 전방 카메라 종류 `speed`|`signal_speed`|`signal_only`|`section`|`mobile` — 없으면 빈 문자열 */
        val cameraKind: String = "",
        /** v2.28: 경로는 일반도로인데 옆에 고속도로 진입 램프·IC가 있다 */
        val highwayEntryCaution: Boolean = false,
        /** v3.9: 전방 톨게이트 — 이름·차종별 예상 통행료(원)·남은 거리(m) */
        val tollName: String = "",
        val tollFareWon: Int = -1,
        val tollDistM: Int = -1,
        /** v6.7 (5): 통행료 출처 — `tmap`(경로 요금) | `estimate`(예상 요금 · 출처 미확인) | "" */
        val tollFareSource: String = "",
        /** v3.9: 전방 도로표지판/위험구간 — 표시 문구·남은 거리(m) */
        val roadSignText: String = "",
        val roadSignDistM: Int = -1,
        /** v3.9: 주차장·건물 내 판정(턴바이턴 안내 차단 상태) */
        val indoorParking: Boolean = false
    )

    /** 경고 배너용 짧은 거리 문구 — `450m`, `1.2km`. */
    fun warningDistance(meters: Int): String =
        if (meters >= 1000) String.format(java.util.Locale.US, "%.1fkm", meters / 1000.0) else "${meters}m"

    /**
     * v6.0 G5-03: 3분할 배지 줄(폭 203px)에서 꼬리가 잘려 핵심 토큰(제한속도·서행·평균)이 사라지지 않게
     * 핵심 토큰을 **앞쪽으로** 옮긴 축약 문구를 만든다. 전체화면 경고 밴드 문구는 그대로 둔다.
     */
    fun tripleCompactWarning(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return t
        // 카메라: `! 320m 전방 과속카메라 · 제한 50km/h` → `! 제한 50km/h · 320m 과속카메라`
        val limitMatch = Regex("·\\s*(제한\\s*\\d+km/h)").find(t)
        if (limitMatch != null && (t.contains("과속카메라") || t.contains("단속카메라"))) {
            val limit = limitMatch.groupValues[1]
            val distMatch = Regex("(\\d+m)").find(t)
            val dist = distMatch?.groupValues?.get(1) ?: ""
            // v0.80: 신호위반·신호과속 등 종류별 짧은 이름
            val what = when {
                t.contains("이동식") -> "이동식 카메라"
                t.contains("신호·과속") -> "신호과속카메라"
                t.contains("신호위반") -> "신호위반카메라"
                else -> "과속카메라"
            }
            return "! $limit · $dist $what".replace("  ", " ").trim()
        }
        // 구간단속: `! 구간단속 1.2km 남음 · 평균 78km/h` → `! 평균 78km/h · 1.2km 남음`
        if (t.contains("구간단속")) {
            val avgMatch = Regex("·\\s*(평균\\s*\\d+km/h)").find(t)
            if (avgMatch != null) {
                val avg = avgMatch.groupValues[1]
                val rest = t.removePrefix("!").substringBefore("·").trim().removePrefix("구간단속").trim()
                return "! $avg · 구간단속 $rest".trim()
            }
        }
        // 보호구역 안: `! 효제초등학교 안 · 서행` → `! 서행 · 효제초등학교`
        if (t.contains(" · 서행")) {
            val name = t.removePrefix("!").substringBefore(" 안 · 서행").trim()
            return "! 서행 · $name".trim()
        }
        return t
    }

    /**
     * 지금 띄울 **한 줄** 경고. 없으면 null. 여러 경고가 겹쳐도 우선순위가 가장 높은 하나만 고른다
     * (겹침 0건은 "경고끼리도 쌓지 않는다"는 이 규칙으로 보장한다).
     */
    fun warningBanner(input: WarningInput): HudWarning? {
        // v3.9: 주차장·건물 안이면 가장 먼저 조용히 상태를 알린다(도로 진입 시 바로 사라진다).
        if (input.indoorParking) {
            return HudWarning(
                INDOOR_PARKING_TEXT,
                blinking = false,
                priority = WARNING_PRIORITY_INDOOR_PARKING
            )
        }
        if (input.overSpeed) {
            val limit = if (input.speedLimitKmh > 0) " / 제한 ${input.speedLimitKmh}km/h" else ""
            return HudWarning(
                "! 과속 ! ${input.speedKmh}km/h$limit",
                blinking = true,
                priority = WARNING_PRIORITY_OVERSPEED
            )
        }
        val zoneName = input.schoolZoneName.ifBlank { "어린이보호구역" }
        if (input.inSchoolZone) {
            return HudWarning(
                "! $zoneName 안 · 서행",
                blinking = true,
                priority = WARNING_PRIORITY_SCHOOL_ZONE_IN
            )
        }
        if (input.sectionRemainingM >= 0) {
            val avg = if (input.sectionAvgKmh > 0f)
                " · 평균 ${input.sectionAvgKmh.toInt()}km/h" else ""
            return HudWarning(
                "! 구간단속 ${warningDistance(input.sectionRemainingM)} 남음$avg",
                blinking = false,
                priority = WARNING_PRIORITY_SECTION
            )
        }
        if (input.schoolZoneDistM > 0) {
            return HudWarning(
                "! ${warningDistance(input.schoolZoneDistM)} 앞 $zoneName",
                blinking = false,
                priority = WARNING_PRIORITY_SCHOOL_ZONE_AHEAD
            )
        }
        if (input.cameraDistM in 1..com.rokid.hud.shared.guide.SpeedCameraRangePolicy.MAX_DISPLAY_M) {
            val limit = if (input.cameraLimitKmh > 0) " · 제한 ${input.cameraLimitKmh}km/h" else ""
            // v3.6: 사용자가 제보한 이동식 단속 카메라는 문구를 구분한다.
            // v0.80 (SIGNAL-SPEED-CAM-ICON-01): 신호위반·신호과속·구간단속 카메라도 종류별 이름으로 안내한다
            val what = when {
                input.cameraIsMobile -> "이동식 단속카메라"
                input.cameraKind.isNotBlank() -> com.rokid.hud.shared.guide.CameraKindPolicy.label(input.cameraKind)
                else -> "과속카메라"
            }
            return HudWarning(
                "! ${warningDistance(input.cameraDistM)} 전방 $what$limit",
                blinking = false,
                priority = WARNING_PRIORITY_CAMERA
            )
        }
        // v3.9: 전방 500m 톨게이트 — 이름과 차종별 예상 통행료
        if (input.tollDistM in 1..500 && input.tollName.isNotBlank()) {
            val fee = if (input.tollFareWon > 0) {
                val tag = when (input.tollFareSource.trim().lowercase()) {
                    "tmap" -> " (경로 요금)"
                    "estimate" -> " (예상 요금 · 출처 미확인)"
                    else -> ""
                }
                " · 약 ${String.format(java.util.Locale.US, "%,d", input.tollFareWon)}원$tag"
            } else ""
            return HudWarning(
                "! ${input.tollName} ${warningDistance(input.tollDistM)}$fee",
                blinking = false,
                priority = WARNING_PRIORITY_TOLLGATE
            )
        }
        // v3.9: 전방 도로표지판/위험구간 — 보행자 주의구간·급커브 등
        if (input.roadSignDistM in 1..250 && input.roadSignText.isNotBlank()) {
            return HudWarning(
                "! ${input.roadSignText} ${warningDistance(input.roadSignDistM)}",
                blinking = false,
                priority = WARNING_PRIORITY_ROAD_SIGN
            )
        }
        // v2.28: 서인천IC 처럼 옆에 고속도로 진입 램프가 있는 옆길 — 다른 경고보다 뒤에 한 줄로만.
        if (input.highwayEntryCaution) {
            return HudWarning(
                "! 고속도로 진입 주의",
                blinking = false,
                priority = WARNING_PRIORITY_HIGHWAY_CAUTION
            )
        }
        return null
    }

    // ── v2.28 원형 제한속도 표지 + 현재 속도 ─────────────────────────────
    // 사용자 요청(2026-12-18): *"제한속도는 상자안에 동그라미로 표시하고 그 옆에 현재속도를 표시"*
    //  상단 속도 영역 오른쪽에 도로 표지판 모양(원형 테두리 + 숫자)을 그리고 그 왼쪽에 현재 속도를 나란히 쓴다.
    //  과속이면 두 표시가 번갈아 **진하게/보통**으로 바뀌며 점멸해 바로 눈에 띈다.

    /** 제한속도 표지 원 지름(px) */
    const val SPEED_SIGN_DIAMETER = 44f
    /** 표지 원 테두리 두께(px) */
    const val SPEED_SIGN_STROKE = 2.5f
    /** 표지 원 테두리 두께(과속 강조 순간) */
    const val SPEED_SIGN_STROKE_BOLD = 4f
    /** 속도 영역 위쪽 y(px) — 상태줄(y=60) 바로 아래 */
    const val SPEED_PANEL_TOP = 66f
    /** 화면 오른쪽 여백(px) */
    const val SPEED_PANEL_MARGIN_RIGHT = 8f
    /** 현재 속도 글자 크기(px) */
    const val SPEED_PANEL_TEXT_SIZE = 26f
    /** 현재 속도 글자 예상 폭(px) — `188` 세 자리 + 여유 */
    const val SPEED_PANEL_TEXT_W = 48f
    /** 현재 속도와 표지 사이 간격(px) */
    const val SPEED_PANEL_GAP = 6f
    /** 과속 점멸 주기(ms) — 진함 ↔ 보통 */
    const val SPEED_BLINK_PERIOD_MS = 460L

    /** 속도 영역 전체 폭(px) — 현재 속도 + 간격 + 표지 원. */
    fun speedPanelWidthPx(): Float = SPEED_PANEL_TEXT_W + SPEED_PANEL_GAP + SPEED_SIGN_DIAMETER

    /** 속도 영역 사각형 (left, top, right, bottom) — 화면 오른쪽 위. */
    fun speedPanelRect(w: Float): FloatArray {
        val right = w - SPEED_PANEL_MARGIN_RIGHT
        return floatArrayOf(
            right - speedPanelWidthPx(), SPEED_PANEL_TOP, right, SPEED_PANEL_TOP + SPEED_SIGN_DIAMETER
        )
    }

    /** 제한속도 표지 원의 중심 (cx, cy). */
    fun speedSignCenter(w: Float): FloatArray {
        val r = speedPanelRect(w)
        return floatArrayOf(r[2] - SPEED_SIGN_DIAMETER / 2f, r[1] + SPEED_SIGN_DIAMETER / 2f)
    }

    /**
     * 과속 강조 순간인가 — 진한 순간이면 밝은 녹색·굵은 글씨, 아니면 보통 녹색·보통 굵기.
     * 과속이 아니면 항상 보통(true 반환은 호출부가 무시) 톤을 쓴다.
     */
    fun speedEmphasisBright(nowMs: Long): Boolean = (nowMs / SPEED_BLINK_PERIOD_MS) % 2L == 0L

    /** 속도 영역이 상단 물건과 부딪치지 않는가 — 안내 띠(30%) 위에 머물러야 한다. */
    fun speedPanelInTopBand(w: Float, h: Float): Boolean {
        val r = speedPanelRect(w)
        return r[1] >= 0f && r[3] <= guidanceBandLimit(h) + 0.5f && r[2] <= w
    }

    // ── v2.26 자차 화살표 회전 ─────────────────────────────────────────
    // 사용자 요청(2026-12-17): "내비 차모양 대신하는 화살표모양도 길안내 좌,우회전에 맞게 모양도 회전해야지."
    //
    //  지도는 진행 방위([HudState.bearing])만큼 돌려 그리므로, 화살표가 화면 위(0°)를 가리키면
    //  "지금 가는 방향"을 가리킨다. 그 위에 **다음에 빠져나가는 길**의 방위를 더해, 회전이 가까워질수록
    //  좌회전이면 왼쪽으로, 우회전이면 오른쪽으로 화살표를 조금씩 꺾는다.
    //  각도는 모두 순수 계산이라 JVM 단위 테스트(`HudV226Test`)에서 그대로 검증한다.

    /** 화살표가 꺾이는 최대 각도(도) — 유턴(180°)도 읽을 수 있게 좌우 50°까지만 꺾는다. */
    const val ARROW_MAX_SWING_DEG = 50.0
    /** 화살표가 회전 방향으로 꺾이기 시작하는 거리(m) — 이보다 멀면 진행 방향 그대로 */
    const val ARROW_TURN_RANGE_M = FOCUS_RANGE_M
    /** 이보다 작은 방향 차이는 곧은 길로 본다(도) — 직선 주행에서 화살표가 흔들리지 않게. */
    const val ARROW_STRAIGHT_TOLERANCE_DEG = 8.0

    /** 방위를 0~360° 로 정규화한다. */
    fun normalizeHeadingDeg(deg: Double): Double {
        var d = deg % 360.0
        if (d < 0.0) d += 360.0
        return d
    }

    /** [fromDeg] 에서 [toDeg] 로 가는 최단 회전량(−180°~+180°, +면 시계 방향). */
    fun signedDeltaDeg(fromDeg: Double, toDeg: Double): Double {
        var d = (toDeg - fromDeg) % 360.0
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return d
    }

    /** 두 좌표 사이 나침반 방위(0=북, 90=동). */
    fun headingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val north = (lat2 - lat1) * METERS_PER_DEG_LAT
        val east = (lng2 - lng1) * METERS_PER_DEG_LAT * kotlin.math.cos(Math.toRadians((lat1 + lat2) / 2.0))
        if (north == 0.0 && east == 0.0) return 0.0
        return normalizeHeadingDeg(Math.toDegrees(kotlin.math.atan2(east, north)))
    }

    /** 경로선 위 한 점이 속한 구간(가장 가까운 선분) — 구간 번호와 그 구간 안 위치(0~1). */
    internal data class RouteSegmentHit(val index: Int, val t: Double)

    /** [lat],[lng] 에서 가장 가까운 경로 구간. 점이 2개 미만이면 null. */
    internal fun nearestRouteSegment(waypoints: List<Waypoint>, lat: Double, lng: Double): RouteSegmentHit? {
        if (waypoints.size < 2) return null
        val cosLat = kotlin.math.cos(Math.toRadians(lat))
        var bestIndex = -1
        var bestT = 0.0
        var bestDist = Double.MAX_VALUE
        for (i in 0 until waypoints.size - 1) {
            val ax = (waypoints[i].longitude - lng) * METERS_PER_DEG_LAT * cosLat
            val ay = (waypoints[i].latitude - lat) * METERS_PER_DEG_LAT
            val bx = (waypoints[i + 1].longitude - lng) * METERS_PER_DEG_LAT * cosLat
            val by = (waypoints[i + 1].latitude - lat) * METERS_PER_DEG_LAT
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val d = kotlin.math.sqrt(px * px + py * py)
            if (d < bestDist) {
                bestDist = d
                bestIndex = i
                bestT = t
            }
        }
        if (bestIndex < 0) return null
        return RouteSegmentHit(bestIndex, bestT)
    }

    /** [from] 구간부터 앞으로 훑어 처음 만나는 0.5m 이상 구간의 방위. */
    private fun segmentHeadingAfter(waypoints: List<Waypoint>, from: Int): Double? {
        for (i in from.coerceAtLeast(0) until waypoints.size - 1) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            if (distanceM(a.latitude, a.longitude, b.latitude, b.longitude) >= 0.5) {
                return headingDeg(a.latitude, a.longitude, b.latitude, b.longitude)
            }
        }
        return null
    }

    /** [from] 구간에서 뒤로 훑어 처음 만나는 0.5m 이상 구간의 방위. */
    private fun segmentHeadingBefore(waypoints: List<Waypoint>, from: Int): Double? {
        for (i in from.coerceAtMost(waypoints.size - 2) downTo 0) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            if (distanceM(a.latitude, a.longitude, b.latitude, b.longitude) >= 0.5) {
                return headingDeg(a.latitude, a.longitude, b.latitude, b.longitude)
            }
        }
        return null
    }

    /**
     * 지금 달리고 있는 길의 방위 — 내 위치가 속한 경로 구간의 접선 방향.
     * 경로선이 없거나 점이 1개면 null(이때는 GPS 방위를 쓴다).
     */
    fun routeTangentHeadingDeg(waypoints: List<Waypoint>, lat: Double, lng: Double): Double? {
        val hit = nearestRouteSegment(waypoints, lat, lng) ?: return null
        return segmentHeadingAfter(waypoints, hit.index) ?: segmentHeadingBefore(waypoints, hit.index)
    }

    /**
     * 회전 지점([turnLat],[turnLng])을 지나 **나가는** 구간의 방위 — 화살표가 꺾여야 할 쪽.
     * 좌회전이면 진행 방위보다 왼쪽(작은 방위), 우회전이면 오른쪽(큰 방위)이 된다.
     */
    fun turnExitHeadingDeg(waypoints: List<Waypoint>, turnLat: Double, turnLng: Double): Double? {
        if (waypoints.size < 2) return null
        val hit = nearestRouteSegment(waypoints, turnLat, turnLng) ?: return null
        // 회전 지점이 구간 끝(t≈1)이면 다음 구간, 구간 시작(t≈0)이면 그 구간이 나가는 길이다.
        val start = if (hit.t >= 0.5) hit.index + 1 else hit.index
        return segmentHeadingAfter(waypoints, start) ?: segmentHeadingAfter(waypoints, hit.index)
    }

    /**
     * 회전 방향으로 꺾이는 정도(0~1). 회전 지점에 가까울수록 1에 가까워진다.
     * 150m에서 0, 0m에서 1 — smoothstep 으로 부드럽게.
     */
    fun turnSwingWeight(distToTurnM: Double, focused: Boolean): Double {
        if (distToTurnM < 0.0) return if (focused) 1.0 else 0.0
        val w = ((ARROW_TURN_RANGE_M - distToTurnM) / ARROW_TURN_RANGE_M).coerceIn(0.0, 1.0)
        return w * w * (3.0 - 2.0 * w)
    }

    /**
     * 자차 화살표를 화면에서 몇 도 돌려 그릴지.
     *
     * v2.27: **화살표를 내비 안내 방향과 일치**시킨다.
     *  - heading-up 지도에서는 지도가 [mapBearingDeg] 만큼 돌아가 있으므로, 화살표의 기준은 `0°`(화면 위)다.
     *    폰이 보내는 [mapBearingDeg] 는 **경로 접선(맵 매칭) 방위**라 직진 중이면 [travelHeadingDeg] 와 같고,
     *    화살표는 경로선 위 정면을 똑바로 가리킨다(흔들리지 않는다).
     *  - 방향전환 구간에서는 **안내 아이콘(좌회전·우회전·유턴)이 가리키는 방향**으로 꺾는다.
     *    방향 표기([maneuver])의 좌/우를 우선하고, 경로선에서 읽은 진출 방위([turnExitHeadingDeg])는
     *    각도 크기만 정한다 — 둘이 어긋나면 **안내 방향**을 따른다(반대로 꺾이지 않게).
     *
     * @param mapBearingDeg 지도를 돌린 방위(폰이 보낸 매칭 방위)
     * @param travelHeadingDeg 지금 달리는 길의 방위(경로 접선, 없으면 GPS 방위)
     * @param turnExitHeadingDeg 다음 회전을 빠져나가는 길의 방위(모르면 null → 방향 표기로만 꺾는다)
     * @param distToTurnM 회전 지점까지 남은 거리(m), 모르면 -1
     * @param focused 교차로 집중 모드(거리와 무관하게 회전 방향으로 꺾는다)
     * @param maneuver 다음 안내의 방향 표기(`left`·`right`·`uturn`·`slight_left` …). 직진·도착이면 꺾지 않는다.
     *
     * 반환값 0이면 화면 위(경로선·안내 방향), 음수면 왼쪽, 양수면 오른쪽.
     */
    fun playerArrowAngleDeg(
        mapBearingDeg: Double,
        travelHeadingDeg: Double?,
        turnExitHeadingDeg: Double? = null,
        distToTurnM: Double = -1.0,
        focused: Boolean = false,
        maneuver: String = ""
    ): Double {
        val travel = travelHeadingDeg ?: mapBearingDeg
        // 1) 지도가 돌아간 만큼 되돌린 진행 방향 — 곧은 길에서는 0(위쪽)이 된다.
        val base = signedDeltaDeg(mapBearingDeg, travel)
        if (!isIntersectionTurn(maneuver) && maneuverSign(maneuver) == 0) return base
        val sign = maneuverSign(maneuver)
        val geometric = turnExitHeadingDeg?.let { signedDeltaDeg(travel, it) }
        val swing = when {
            // 안내 방향(좌/우)이 있으면 그 부호를 쓴다 — 아이콘과 화살표가 반대로 꺾이지 않게.
            sign != 0 -> if (geometric != null && geometric * sign > 0.0) geometric else sign * ARROW_MAX_SWING_DEG
            geometric != null && abs(geometric) >= ARROW_STRAIGHT_TOLERANCE_DEG -> geometric
            else -> 0.0
        }
        if (abs(swing) < ARROW_STRAIGHT_TOLERANCE_DEG) return base
        val weight = turnSwingWeight(distToTurnM, focused)
        if (weight <= 0.0) return base
        // 2) 회전 방향으로 조금씩 꺾는다 — 0m에서 최대 [ARROW_MAX_SWING_DEG].
        val turnPart = swing.coerceIn(-ARROW_MAX_SWING_DEG, ARROW_MAX_SWING_DEG) * weight
        val angle = base + turnPart
        // 3° 미만은 흔들림으로 보고 곧은 길(위쪽)로 둔다 — 직진 중 화살표가 미세하게 떨리지 않게.
        return if (abs(angle) < 3.0) 0.0 else angle
    }

    /**
     * 방향 표기의 좌/우 부호 — 좌회전 계열 −1, 우회전 계열 +1, 그 밖(직진·분기·도착) 0.
     * 유턴은 왼쪽 유턴을 기준(−1)으로 본다(진출 방위가 있으면 크기는 그쪽을 따른다).
     */

    // ── v3.0 하단 3분할 AR HUD ────────────────────────────────────────────
    // 사용자 제안(2026-12-18, 레퍼런스 사진): "운전 시야를 가리지 않게 상단 2/3 는 완전히 비우고,
    // 하단 1/3 만 3열로 — 왼쪽 속도·도착예정, 가운데 차선·회전·도로명, 오른쪽 초미니 경로 지도."
    //  로키드 안경은 480x640 세로 화면이고 초록 단색만 표시한다. 그래서 구분은 색이 아니라
    //  **밝기(#00FF66 ↔ #2A7A45)와 선 굵기**로 하고, 화살표·자동차 아이콘은 글자가 아니라 도형으로 그린다.
    //  모든 좌표는 아래 순수 함수가 정하고 HudView 는 그 값을 그대로 그린다(겹침 검사·단위 테스트 대상).

    /** 하단 3분할 띠가 시작하는 높이 비율 — 세로형(로키드 1 480×640)은 위 2/3 를 완전히 검정(비움). */
    const val TRIPLE_TOP_FRACTION = 2f / 3f
    /**
     * v0.86 (ROKID-GEN1-GEN2-AUTO-LAYOUT-01): 가로형(로키드 2 480×380, `w > h`)은 띠 위쪽 비율을 0.50 으로 자동 인식한다.
     * 480×380 → 띠 190~364(구역 174px, 세로 배율 0.882)로 내용이 화면 안에 정확히 들어간다.
     * 세로형·정사각형(`w <= h`)은 기존 2/3(480×640 → 띠 426.67~624) 그대로다.
     */
    const val TRIPLE_TOP_FRACTION_LANDSCAPE = 0.50f
    fun tripleTopFraction(w: Float, h: Float): Float =
        if (w > h) TRIPLE_TOP_FRACTION_LANDSCAPE else TRIPLE_TOP_FRACTION
    /** v0.86: 화면 크기에 맞춘 하단 3분할 띠 위쪽 y — 가로형은 0.50, 세로형은 2/3. */
    fun tripleBandTop(w: Float, h: Float): Float = h * tripleTopFraction(w, h)
    /** 왼쪽 구역(속도·도착) 폭 비율 */
    const val TRIPLE_LEFT_FRACTION = 0.28f
    /**
     * v0.73 (MINIMAP-01): 하단 3분할 비율을 `28 : 32 : 40` 으로 조정 — 오른쪽 미니맵을 192px(480 기준)로 키우고
     * 왼쪽(속도)은 134px 그대로, 가운데(안내)는 154px 로 줄여 28+32+40 = 100% 를 유지한다.
     *
     * v0.79 (TRIPLE-SWAP-MAP-GUIDE-01): 발니님 요청으로 **가운데 ↔ 오른쪽 위치 교환** —
     * `좌(속도) | 중앙(지도 40%) | 우(차선안내·방향·도식 32%)`. 지도·안내 칸 폭은 그대로 유지해
     * (지도 192px·안내 154px @480) 가독성·겹침 0 기준을 그대로 보존한다.
     */
    const val TRIPLE_CENTER_FRACTION = 0.40f
    /** 우측 구역(차선안내·회전·도식) 폭 비율 — v0.79: 위치 교환으로 0.32 (안내 칸 폭 유지) */
    const val TRIPLE_RIGHT_FRACTION = 0.32f
    /** 맨 아래 최소 상태줄(1줄) 높이 */
    const val TRIPLE_STATUS_LINE_H = 16f

    /** 세로형 기준 하단 3분할 띠의 위쪽 y(= 화면 2/3) — 화면 폭을 모르는 호출 호환용(가로형은 [tripleBandTop] w,h 사용). */
    fun tripleBandTop(h: Float): Float = h * TRIPLE_TOP_FRACTION
    /** 구역들이 끝나는 아래쪽 y(= 상태줄 위). */
    fun tripleBandBottom(h: Float): Float = h - TRIPLE_STATUS_LINE_H

    /** 왼쪽 구역 (left, top, right, bottom) — 속도 게이지·제한속도 표지·자동차+도착 시각 */
    fun tripleLeftZone(w: Float, h: Float): FloatArray =
        floatArrayOf(0f, tripleBandTop(w, h), w * TRIPLE_LEFT_FRACTION, tripleBandBottom(h))

    /** 가운데 구역 (left, top, right, bottom) — v0.79: **초미니 경로 지도** (40%, 기존 우측 지도와 위치 교환) */
    fun tripleCenterZone(w: Float, h: Float): FloatArray =
        floatArrayOf(w * TRIPLE_LEFT_FRACTION, tripleBandTop(w, h), w * (1f - TRIPLE_RIGHT_FRACTION), tripleBandBottom(h))

    /** v0.79: 미니맵 구역 — 가운데(40%). [tripleCenterZone] 과 같은 사각형. */
    fun tripleMapZone(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray =
        if (mapOnRight) tripleRightZone(w, h) else tripleCenterZone(w, h)

    /** v0.79: 차선안내·회전·도식 구역 — 우측(32%, 기존 가운데 안내와 위치 교환). [tripleRightZone] 과 같은 사각형. */
    fun tripleGuideZone(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray =
        if (mapOnRight) tripleCenterZone(w, h) else tripleRightZone(w, h)

    /** v0.79: 안내 구역 폭(px) — 우측 32% 칸(480px에서 154px). 차선·거리 글자 배율 계산에 쓴다. */
    fun tripleCenterWidth(w: Float, mapOnRight: Boolean = false): Float =
        w * (if (mapOnRight) TRIPLE_CENTER_FRACTION else TRIPLE_RIGHT_FRACTION)

    /** v0.79: 안내 구역 가로 배율 — 480px(154px)에서 1.0, 320px(102px)에서는 약 0.67 로 줄인다. */
    fun tripleCenterWidthScale(w: Float, mapOnRight: Boolean = false): Float =
        (tripleCenterWidth(w, mapOnRight) / (480f * (if (mapOnRight) TRIPLE_CENTER_FRACTION else TRIPLE_RIGHT_FRACTION))).coerceIn(0.60f, 1f)

    /** 우측 구역 (left, top, right, bottom) — v0.79: **차선안내·방향·회전교차로/2중분기/비교 도식 등** (32%) */
    fun tripleRightZone(w: Float, h: Float): FloatArray =
        floatArrayOf(w * (1f - TRIPLE_RIGHT_FRACTION), tripleBandTop(w, h), w, tripleBandBottom(h))

    /** 맨 아래 최소 상태줄 (left, top, right, bottom) — BT·WiFi·배터리·GPS·모드를 1줄로. */
    fun tripleStatusRect(w: Float, h: Float): FloatArray =
        floatArrayOf(0f, h - TRIPLE_STATUS_LINE_H, w, h)

    // ── v6.4: 하단 상태줄 왼쪽의 짧은 BT 배지 (`BT 연결` / `BT 끊김`) ────────────
    /** v6.4: BT 배지 폭(px) — 480px·320px 모두 상태줄 왼쪽에서 WiFi·GPS 글자와 겹치지 않는다 */
    const val TRIPLE_LINK_BADGE_W = 56f
    /** v6.4: BT 배지 뒤에 WiFi·GPS 글자가 시작하는 x 오프셋(px) */
    const val TRIPLE_LINK_TEXT_START_X = 64f

    /** v6.4: 하단 상태줄 왼쪽 BT 배지 사각형 (left, top, right, bottom) — 상태줄 안에만 머문다. */
    fun tripleLinkBadgeRect(w: Float, h: Float): FloatArray {
        val top = h - TRIPLE_STATUS_LINE_H
        return floatArrayOf(2f, top + 1f, 2f + TRIPLE_LINK_BADGE_W, h - 1f)
    }

    /** v6.4: BT 배지가 3분할 요소·상단 우측 배터리·AR 영역과 겹치지 않는지(0px 검증). */
    fun tripleLinkBadgeNoOverlap(w: Float, h: Float, laneCount: Int = 4, mapOnRight: Boolean = false): Boolean {
        val badge = tripleLinkBadgeRect(w, h)
        if (badge[0] < -0.01f || badge[2] > w + 0.01f || badge[1] < -0.01f || badge[3] > h + 0.01f) return false
        val status = tripleStatusRect(w, h)
        // 상태줄 밖으로 나가지 않고 상태줄 안에만 있어야 한다
        if (badge[1] < status[1] - 0.01f || badge[3] > status[3] + 0.01f) return false
        val others = tripleElementRects(w, h, laneCount, mapOnRight).filter { it.first != "status" }.map { it.second } +
            listOf(tripleBatteryRect(w, h))
        return others.none { rectsIntersect(badge, it) }
    }

    /** 3분할 구역 목록(왼쪽·가운데·오른쪽) — 겹침 검사용. */
    fun tripleZones(w: Float, h: Float): List<FloatArray> =
        listOf(tripleLeftZone(w, h), tripleCenterZone(w, h), tripleRightZone(w, h))

    // ── 왼쪽: 원형 속도 게이지 + 원형 제한속도 표지 + 자동차 아이콘·도착 예정 시각 ──

    /** 속도 아크 게이지 지름(px) */
    const val TRIPLE_GAUGE_DIAMETER = 68f
    /** 게이지 아크 두께(보통 / 과속 강조 순간) */
    const val TRIPLE_GAUGE_STROKE = 3.5f
    const val TRIPLE_GAUGE_STROKE_BOLD = 6.5f
    /** 게이지 중심의 왼쪽 구역 기준 오프셋(px) */
    const val TRIPLE_GAUGE_CX = 46f
    const val TRIPLE_GAUGE_CY = 52f
    /** 게이지 아크가 비어 있는 각도(도) — 아래가 트이게 135° 에서 270° 스윕 */
    const val TRIPLE_GAUGE_START_DEG = 135f
    const val TRIPLE_GAUGE_SWEEP_MAX_DEG = 270f
    /** 제한속도를 모를 때 게이지 최대 속도(km/h) */
    const val TRIPLE_GAUGE_DEFAULT_MAX_KMH = 120f
    /** 제한속도 대비 게이지가 꽉 차는 배율 — 제한속도에서 80% 채워진다 */
    const val TRIPLE_GAUGE_LIMIT_FILL = 1.25f

    /** 원형 제한속도 표지 지름(px) */
    const val TRIPLE_LIMIT_DIAMETER = 28f
    const val TRIPLE_LIMIT_STROKE = 2f
    const val TRIPLE_LIMIT_STROKE_BOLD = 4f
    const val TRIPLE_LIMIT_MARGIN = 6f

    /** v0.73: 왼쪽 구역 가로 배율 — 480px(134px)에서 1.0, 320px(89.6px)에서는 약 0.67 로 줄여 게이지·표지 겹침을 막는다. */
    fun tripleLeftScale(w: Float): Float =
        ((w * TRIPLE_LEFT_FRACTION) / (480f * TRIPLE_LEFT_FRACTION)).coerceIn(0.60f, 1f)

    /** 속도 아크 게이지 원의 사각형 (left, top, right, bottom). */
    fun tripleGaugeRect(w: Float, h: Float): FloatArray {
        val z = tripleLeftZone(w, h)
        val ls = tripleLeftVScale(w, h)
        val r = TRIPLE_GAUGE_DIAMETER * ls / 2f
        val cx = z[0] + TRIPLE_GAUGE_CX * ls
        val cy = z[1] + TRIPLE_GAUGE_CY * ls
        return floatArrayOf(cx - r, cy - r, cx + r, cy + r)
    }

    /** 원형 제한속도 표지의 사각형 (left, top, right, bottom) — 왼쪽 구역 오른쪽 위. */
    fun tripleLimitRect(w: Float, h: Float): FloatArray {
        val z = tripleLeftZone(w, h)
        val ls = tripleLeftVScale(w, h)
        val r = TRIPLE_LIMIT_DIAMETER * ls / 2f
        val right = z[2] - TRIPLE_LIMIT_MARGIN * ls
        val top = z[1] + TRIPLE_LIMIT_MARGIN * ls
        return floatArrayOf(right - 2 * r, top, right, top + 2 * r)
    }

    /** 게이지가 얼마나 채워지는지(도, 0~270) — 제한속도가 있으면 제한속도의 125%에서 꽉 찬다. */
    fun tripleGaugeSweepDeg(speedKmh: Float, limitKmh: Int): Float {
        val maxKmh = if (limitKmh > 0) limitKmh * TRIPLE_GAUGE_LIMIT_FILL else TRIPLE_GAUGE_DEFAULT_MAX_KMH
        return TRIPLE_GAUGE_SWEEP_MAX_DEG * (speedKmh / maxKmh).coerceIn(0f, 1f)
    }

    /** 게이지 아크의 밝기 — 과속이면 속도 표지와 같은 박자로 진함↔보통 점멸. */
    fun tripleGaugeBright(overSpeed: Boolean, nowMs: Long): Boolean =
        !overSpeed || speedEmphasisBright(nowMs)

    /** 자동차 아이콘 + 도착 예정 시각 줄의 높이 */
    const val TRIPLE_ETA_HEIGHT = 26f
    /** 왼쪽 구역 위에서 도착 시각 줄이 시작하는 오프셋(px) */
    const val TRIPLE_ETA_TOP = 104f
    /** 자동차 아이콘 폭(px) */
    const val TRIPLE_ETA_CAR_W = 26f
    /** 도착 예정 시각 글자 크기(px) */
    const val TRIPLE_ETA_TEXT_SIZE = 20f

    /** v0.74 (LEFT-ETA-01): 왼쪽 구역 세로 배율 — 좁은 폭(tripleLeftScale)과 짧은 화면(tripleCenterScale) 중 작은 쪽.
     *  도착 시각·소요시간 두 줄이 게이지·상태줄과 겹치지 않게 왼쪽 열 전체에 쓴다(480x640 에서는 1.0 그대로). */
    fun tripleLeftVScale(w: Float, h: Float): Float = minOf(tripleLeftScale(w), tripleCenterScale(w, h))

    /** 자동차 아이콘 + 도착 예정 시각 줄의 사각형 (left, top, right, bottom). */
    fun tripleEtaRect(w: Float, h: Float): FloatArray {
        val z = tripleLeftZone(w, h)
        val ls = tripleLeftScale(w)
        val es = tripleLeftVScale(w, h)
        val left = z[0] + 6f * ls
        val top = z[1] + TRIPLE_ETA_TOP * es
        return floatArrayOf(left, top, z[2] - 4f * ls, top + TRIPLE_ETA_HEIGHT * es)
    }

    /**
     * v3.0: 도착 예정 시각 문자열 `HH:MM` — 지금 시각 + 남은 예상 시간([etaMinutes]) 분.
     * etaMinutes 가 0 미만이면 `--:--`.
     */
    fun tripleArrivalClock(
        nowMs: Long,
        etaMinutes: Int,
        tz: java.util.TimeZone = java.util.TimeZone.getDefault()
    ): String {
        if (etaMinutes < 0) return "--:--"
        val cal = java.util.Calendar.getInstance(tz)
        cal.timeInMillis = nowMs + etaMinutes * 60_000L
        return String.format(
            java.util.Locale.US, "%02d:%02d",
            cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE)
        )
    }

    // ── v0.74 (LEFT-ETA-01): 왼쪽 칸 = 도착 시각(24시간 HH:mm) + 남은 소요시간 ──────────

    /** v0.74: 남은 소요시간 문구 — `19분` · `1시간 23분` · `2시간` (모르면 `--`). */
    fun tripleDurationText(etaMinutes: Int): String {
        if (etaMinutes < 0) return "--"
        val h = etaMinutes / 60
        val m = etaMinutes % 60
        return when {
            h <= 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
    }

    /** v0.74: 도착 시각 줄 아래 소요시간 줄 — 왼쪽 구역(28% 폭) 안, 도착 시각 줄 바로 아래. */
    const val TRIPLE_ETA_DURATION_TOP = 131f
    const val TRIPLE_ETA_DURATION_H = 22f
    const val TRIPLE_ETA_DURATION_TEXT_SIZE = 16f
    fun tripleEtaDurationRect(w: Float, h: Float): FloatArray {
        val z = tripleLeftZone(w, h)
        val ls = tripleLeftScale(w)
        val es = tripleLeftVScale(w, h)
        val left = z[0] + 6f * ls
        val top = z[1] + TRIPLE_ETA_DURATION_TOP * es
        return floatArrayOf(left, top, z[2] - 4f * ls, top + TRIPLE_ETA_DURATION_H * es)
    }

    // ── v0.80 (REMAINING-KM-DISPLAY-01): 목적지까지 남은 거리 상시 표시(왼쪽 칸, 소요시간 아래) ──
    /** 소요시간 줄 아래 남은 거리 줄 오프셋(px, 480×640 기준) */
    const val TRIPLE_REMAIN_TOP = 156f
    const val TRIPLE_REMAIN_H = 22f
    const val TRIPLE_REMAIN_TEXT_SIZE = 15f

    /** v0.80: 남은 거리 줄 사각형 (left, top, right, bottom) — 왼쪽 구역, 소요시간 줄 바로 아래. */
    fun tripleRemainRect(w: Float, h: Float): FloatArray {
        val z = tripleLeftZone(w, h)
        val ls = tripleLeftScale(w)
        val es = tripleLeftVScale(w, h)
        val left = z[0] + 6f * ls
        val top = z[1] + TRIPLE_REMAIN_TOP * es
        return floatArrayOf(left, top, z[2] - 4f * ls, top + TRIPLE_REMAIN_H * es)
    }

    /** v0.80: 남은 거리 문구 — `남은 3.2km` · `남은 850m`. 모르면 빈 문자열(표시하지 않는다). */
    fun tripleRemainingLabel(distM: Int): String {
        if (distM < 0) return ""
        return if (distM >= 1000) String.format(java.util.Locale.US, "남은 %.1fkm", distM / 1000.0)
        else "남은 ${distM}m"
    }

    /**
     * v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): 남은 시간과 남은 거리 **한 줄** 문구 — `18분 · 3.2km`.
     * 양쪽 다 모르면 빈 문자열, 한쪽만 알면 그 값만. [com.rokid.hud.shared.guide.RemainingTimeDistPolicy] 공용.
     */
    fun tripleRemainingTimeDistLabel(etaMinutes: Int, distM: Int): String =
        com.rokid.hud.shared.guide.RemainingTimeDistPolicy.singleLine(etaMinutes, distM)

    /**
     * v0.74 (CENTERFIT-01 · LEFT-ETA-01): **글자 크기 자동 축소** — [measuredWidth] 가 [maxWidth] 를 넘으면
     * 들어오도록 [baseSize] 를 최대 [minScale] 배까지 줄인다. 말줄임(잘림) 대신 글자를 줄이는 데 쓴다.
     */
    fun fitTextSize(baseSize: Float, measuredWidth: Float, maxWidth: Float, minScale: Float = 0.60f): Float {
        if (baseSize <= 0f || measuredWidth <= 0f || maxWidth <= 0f) return baseSize
        if (measuredWidth <= maxWidth) return baseSize
        val k = (maxWidth / measuredWidth).coerceIn(minScale.coerceAtMost(1f), 1f)
        return baseSize * k
    }

    // ── v3.5: 왼쪽 아이콘 모드(차량·도보·버스·지하철) · 대중교통 실시간 도착 줄 ──
    // 사용자 요청(2026-12-18): "왼쪽 아래 아이콘이 항상 자동차로 고정 — 도보는 사람, 버스는 버스,
    //  지하철은 지하철 아이콘으로 바꾸고, 정류장/역 실시간 도착을 안경 HUD 글자로도 보여 줘."

    /** 하단 3분할 왼쪽 아이콘 종류 — 승용차 · 사람(도보) · 버스 · 지하철 */
    enum class TripleIconMode { CAR, WALK, BUS, SUBWAY, BICYCLE, TRAIN }

    /**
     * v3.5: 지금 구간에 맞는 아이콘 모드.
     * [iconMode] 가 `driving`·`walking`·`bus`·`subway` 이면 그것을 쓰고, 비어 있으면(구버전 폰)
     * [travelMode] 로 추정한다 — `walking`→사람, `transit`→버스, 그 밖에는 승용차.
     */
    fun tripleIconMode(iconMode: String?, travelMode: String?): TripleIconMode {
        when (iconMode?.trim()?.lowercase()) {
            "driving", "car", "drive" -> return TripleIconMode.CAR
            "walking", "walk" -> return TripleIconMode.WALK
            "bus" -> return TripleIconMode.BUS
            "train", "ktx", "srt" -> return TripleIconMode.TRAIN
            "subway", "rail", "metro" -> return TripleIconMode.SUBWAY
            // v5.3: 자전거 이동수단
            "bicycle", "bike", "cycle" -> return TripleIconMode.BICYCLE
        }
        return when (travelMode?.trim()?.lowercase()) {
            "walking", "walk" -> TripleIconMode.WALK
            "transit" -> TripleIconMode.BUS
            "bicycle" -> TripleIconMode.BICYCLE
            else -> TripleIconMode.CAR
        }
    }

    /**
     * v3.5: 대중교통 실시간 도착 한 줄(`72번 · 3분 후 도착`, `1호선 인천행 · 2분 후`)의 사각형.
     * 가운데 구역 맨 아래 — 다다음 회전 예고 줄(159~179) 바로 아래(179~197), 상태줄(624) 위에 놓는다.
     */
    const val TRIPLE_TRANSIT_ARRIVAL_TOP = 179f
    const val TRIPLE_TRANSIT_ARRIVAL_H = 18f
    const val TRIPLE_TRANSIT_ARRIVAL_TEXT_SIZE = 13f

    fun tripleTransitArrivalRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_TRANSIT_ARRIVAL_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_TRANSIT_ARRIVAL_H * s)
    }

    /** v3.5: 대중교통 실시간 도착 한 줄을 띄우는가 — 받은 글자가 비어 있지 않을 때. */
    fun tripleShowsTransitArrival(text: String?): Boolean = !text.isNullOrBlank()

    // ── v5.3: 대중교통 승차 안내 · 고속도로·IC/JC 안내 ───────────────────────

    /**
     * v5.3 → v6.2 G05: 3분할 가운데 맨 아래 한 줄에 무엇을 띄울지.
     *  v6.2: 승차 배너(`…탑승`)가 실시간 도착(`72번 · 3분 후 도착`)을 가리지 않게,
     *        실시간 도착이 있으면 그것을 먼저 보여 준다. 도착 정보가 없으면 승차 배너.
     */
    fun tripleTransitBannerText(transitBoardText: String?, transitArrivalText: String?): String {
        val board = transitBoardText?.trim().orEmpty()
        val arrival = transitArrivalText?.trim().orEmpty()
        if (arrival.isNotEmpty() && (board.isEmpty() || board.contains("탑승"))) return arrival
        if (board.isNotEmpty()) return board
        return arrival
    }

    /** v5.3: 3분할 도로명 줄에 띄울 고속도로·IC/JC 안내 — 없으면 빈 문자열이어야 기존 도로명 줄을 쓴다. */
    fun tripleHighwayGuideLabel(highwayGuide: String?): String = highwayGuide?.trim().orEmpty()

    /**
     * v5.3 (#1): 3분할 도로명 줄에 띄울 대중교통 정류장 줄 — `남동구청 · 3정거장 남음`.
     * [transitStopInfo] 예: `현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 3정거장 남음`
     * 대중교통 안내가 아니면 빈 문자열.
     */
    fun tripleTransitStopLabel(transitStopInfo: String?, travelMode: String?, iconMode: String?): String {
        val info = transitStopInfo?.trim().orEmpty()
        if (info.isEmpty()) return ""
        val mode = travelMode?.trim()?.lowercase().orEmpty()
        val icon = iconMode?.trim()?.lowercase().orEmpty()
        val transit = mode == "transit" || icon == "bus" || icon == "subway" || icon == "bicycle"
        if (!transit) return ""
        val head = info.split("·").firstOrNull()?.trim().orEmpty().removePrefix("현재").trim()
        val m = Regex("(\\d+)정거장\\s*남음").find(info)
        val base = head.removeSuffix("정류장").trim().ifBlank { head }
        return if (m != null) {
            if (base.isNotBlank()) "$base · ${m.groupValues[1]}정거장 남음" else "${m.groupValues[1]}정거장 남음"
        } else info
    }

    /** v5.3: 3분할 도로명 줄의 대중교통 정류장 줄 글자 크기 — 좁은 가운데 줄에 맞게 조금 작게. */
    const val TRIPLE_TRANSIT_STOP_TEXT_SIZE = 15f

    /** v5.3: 3분할 맨 아래 배너 줄 글자 크기 — 글자가 길면(승차 배너) 줄 안에 들어오게 줄인다. */
    fun tripleTransitBannerTextSize(text: String): Float = when {
        text.length <= 13 -> TRIPLE_TRANSIT_ARRIVAL_TEXT_SIZE
        text.length <= 17 -> 11.5f
        else -> 10f
    }

    /** v5.3: 고속도로 안내 종류가 실제로 있는지(배지 표시 판단용). */
    fun hasHighwayGuide(highwayGuide: String?, kind: String?): Boolean =
        !highwayGuide.isNullOrBlank() && !kind.isNullOrBlank()

    /** v5.3: 전체화면·미니 배지 줄에 넣을 고속도로 안내 문구 `[🛣 …]` 대신 단일 색 — 글자만. */
    fun highwayGuideBadge(highwayGuide: String?, kind: String?): String {
        if (!hasHighwayGuide(highwayGuide, kind)) return ""
        return highwayGuide!!.trim()
    }

    // ── v5.0: 신호등 배지 · 급커브/사고다발 주의 배지 · 터널 아치 포털 ─────────────

    /** v5.0: 신호등 배지 글자 크기(px) — 가운데 구역 맨 아래(대중교통 도착 줄 자리)에 그린다. */
    const val TRIPLE_SIGNAL_TEXT_SIZE = 13f

    /**
     * v5.0: 안경 HUD 신호 배지 — `[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]`. 없으면 빈 문자열.
     * v5.2 (#17): [estimated]=true(계획표 TOD 추정)이면 `·추정` 이 붙어 실시간 값과 구분된다.
     */
    fun tripleSignalBadge(signalState: String?, remainSec: Int, estimated: Boolean = false): String =
        com.rokid.hud.shared.guide.SignalDisplayPolicy.badgeText(signalState, remainSec, estimated)

    /**
     * v0.82 (SIGNAL-LABEL-AND-SLOT-01): 신호 배지에 **방향/라벨(`직진`·`좌회전`·`3현시`)** 을 병기한다.
     * 기존 3인자 [tripleSignalBadge] 의 정확문 단언은 그대로 두고, 라벨은 이 함수로만 붙인다.
     * 라벨이 비었거나 이미 배지에 들어 있으면 그대로 돌려준다.
     */
    fun tripleSignalBadgeWithLabel(signalState: String?, remainSec: Int, estimated: Boolean = false, label: String? = null): String {
        val base = tripleSignalBadge(signalState, remainSec, estimated)
        if (base.isBlank()) return ""
        val l = label?.trim().orEmpty()
        if (l.isEmpty() || base.contains(l)) return base
        return "$base $l"
    }

    /**
     * v0.82 (#12): 신호 배지 자리 — **왼쪽 칸의 빈 소요시간(etaDuration) 슬롯**.
     * v0.81 에서 소요시간·남은거리를 한 줄로 합치며 생긴 빈 자리로 옮겨, 카메라 경고 칩이 떠도
     * 신호 배지가 가리지 않고 함께 보인다(가이드 구역 세로 여유 0 — 480×640·320×480·480×480 겹침 0).
     */
    fun tripleSignalBadgeRect(w: Float, h: Float): FloatArray = tripleEtaDurationRect(w, h)

    /** v5.0: 신호 배지를 가운데 구역 맨 아래(대중교통 도착 줄과 같은 자리)에 띄우는가. */
    fun tripleShowsSignalBadge(signalState: String?): Boolean =
        com.rokid.hud.shared.guide.SignalDisplayPolicy.isActive(signalState)

    /** v5.0: 급커브·사고다발 주의 배지 — `급커브 주의 300m`. 없으면 빈 문자열. */
    fun tripleCautionBadge(text: String?, distM: Int): String {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return ""
        return if (distM >= 0) "$t ${distM}m" else t
    }

    /** v5.0: 터널 진입 아치 포털 그래픽을 그리는가 — 구조물 종류가 터널일 때. */
    fun tripleShowsTunnelPortal(structureKind: String?, underpass: String?): Boolean =
        structureKind == "tunnel"

    /**
     * v6.7 (4): 지하차도 진입 포털 그래픽을 그리는가 — 구조물이 터널이거나 지하차도 진입(`enter`)일 때.
     * 지하차도는 지면 아래로 내려가는 입구(지하차도 그림)로 그린다.
     */
    fun triplePortalKind(structureKind: String?, underpass: String?): String = when {
        structureKind == "tunnel" -> "tunnel"
        underpass?.trim()?.lowercase() == "enter" -> "underpass"
        else -> ""
    }

    fun tripleShowsUnderpassPortal(structureKind: String?, underpass: String?): Boolean =
        triplePortalKind(structureKind, underpass).isNotEmpty()

    /** v6.7 (6): 지금 갈림길 전용 그림을 그릴 종류 — 교차로는 차선 열, 나머지는 전용 도형. */
    fun tripleForkKind(
        maneuver: String?,
        laneTurns: String?,
        underpass: String?,
        highwayEntry: String?,
        structureKind: String?,
        highwayGuideKind: String?
    ): com.rokid.hud.shared.guide.LaneForkKind =
        com.rokid.hud.shared.guide.LaneForkPolicy.kindFor(
            maneuver = maneuver,
            underpass = underpass,
            highwayEntry = highwayEntry,
            structureKind = structureKind,
            highwayGuideKind = highwayGuideKind,
            hasLaneTurns = !laneTurns.isNullOrBlank()
        )

    /** v6.7 (5): 톨게이트 통행료 한 줄 — 출처 꼬리표(`경로 요금` / `예상 요금 · 출처 미확인`) 포함. */
    fun tripleTollLabel(tollName: String?, tollFareWon: Int, tollFareSource: String?, distM: Int = -1): String {
        val name = tollName?.trim().orEmpty()
        if (name.isEmpty()) return ""
        val fee = if (tollFareWon > 0) {
            val tag = when (tollFareSource?.trim()?.lowercase()) {
                "tmap" -> " (경로 요금)"
                "estimate" -> " (예상 요금 · 출처 미확인)"
                else -> ""
            }
            " · 약 ${String.format(java.util.Locale.US, "%,d", tollFareWon)}원$tag"
        } else ""
        val dist = if (distM >= 0) " · ${warningDistance(distM)}" else ""
        return "$name$fee$dist"
    }

    /** v6.7 (2): 음성 제보한 이동식 카메라를 안경 HUD 에 그릴 때의 문구. */
    fun tripleMobileCameraNoticeText(notice: Boolean): String =
        if (notice) "이동식 카메라 제보됨" else ""

    /**
     * v6.7 (5): 3분할 아래 한 줄 톨게이트 요금 안내 — `인천TG · 약 2,100원 · 예상 요금·출처 미확인`.
     * 톨게이트가 500m 안이 아니거나 이름이 없으면 빈 문자열. 실제 경로 요금이면 `경로 요금`을 붙인다.
     */
    const val TRIPLE_TOLL_LINE_TEXT_SIZE = 11f
    fun tripleTollLine(tollName: String?, tollFareWon: Int, tollFareSource: String?, distM: Int): String {
        val name = tollName?.trim().orEmpty()
        if (name.isEmpty() || distM !in 1..500) return ""
        val parts = ArrayList<String>(3)
        parts.add(name)
        if (tollFareWon > 0) parts.add("약 ${String.format(java.util.Locale.US, "%,d", tollFareWon)}원")
        when (tollFareSource?.trim()?.lowercase()) {
            "tmap" -> parts.add("경로 요금")
            "estimate" -> if (tollFareWon > 0) parts.add("예상 요금·출처 미확인")
        }
        return parts.joinToString(" · ")
    }

    /**
     * v6.7 (7): 고속도로 이정표 — 전방 IC/JC 최대 3개 줄을 만든다.
     * 데이터는 폰이 실제 경로 스텝에서만 보낸다(없으면 빈 목록 — 지명을 지어내지 않는다).
     */
    fun highwaySignboardLines(encoded: String?): List<String> =
        com.rokid.hud.shared.guide.HighwaySignboardPolicy.formatLines(
            com.rokid.hud.shared.guide.HighwaySignboardPolicy.decode(encoded)
        )

    /** v6.7 (7): 이정표 줄 높이·글자 크기·오른쪽 여백(px) */
    // v6.8 (A-05 / H-12): 3번째 줄 글자 하강선이 테두리에 닿던 문제 — 줄 높이 20→21, 하단 여백 4px
    const val HIGHWAY_SIGNBOARD_LINE_H = 21f
    const val HIGHWAY_SIGNBOARD_TEXT_SIZE = 14f
    const val HIGHWAY_SIGNBOARD_TOP = 52f
    const val HIGHWAY_SIGNBOARD_WIDTH = 170f
    const val HIGHWAY_SIGNBOARD_RIGHT_MARGIN = 8f
    const val HIGHWAY_SIGNBOARD_BOTTOM_PAD = 4f

    /** v6.7 (7): 이정표 전체 사각형 (left, top, right, bottom) — 상단 우측 배터리(8~46) 아래·상단 알림 칩(10~46) 아래. */
    // ── v0.71 (SIGN-01): 도로 방면 이정표지판 박스 ─────────────────────────────
    /** 이정표지판 박스 위쪽 y — 상단 알림 칩(10~46)과 배터리(6~30) 아래 */
    const val SIGNBOARD_TOP = 50f
    const val SIGNBOARD_SIDE_MARGIN = 10f
    const val SIGNBOARD_HEIGHT_3 = 96f
    const val SIGNBOARD_HEIGHT_2 = 90f
    const val SIGNBOARD_HEIGHT_1 = 78f
    const val SIGNBOARD_TITLE_TEXT_SIZE = 20f
    const val SIGNBOARD_SUB_TEXT_SIZE = 11f
    const val SIGNBOARD_BADGE_TEXT_SIZE = 8.5f
    const val SIGNBOARD_ARROW_SIZE = 22f

    /** 이정표지판 전체 박스 (left, top, right, bottom) — 칸 수 1~3 */
    fun tripleSignBoardRect(w: Float, h: Float, slotCount: Int): FloatArray {
        val n = slotCount.coerceIn(1, 3)
        val hgt = when (n) { 1 -> SIGNBOARD_HEIGHT_1; 2 -> SIGNBOARD_HEIGHT_2; else -> SIGNBOARD_HEIGHT_3 }
        return floatArrayOf(SIGNBOARD_SIDE_MARGIN, SIGNBOARD_TOP, w - SIGNBOARD_SIDE_MARGIN, SIGNBOARD_TOP + hgt)
    }

    /** 이정표지판 [index] 번째 칸 (left, top, right, bottom) */
    fun tripleSignBoardSlotRect(board: FloatArray, index: Int, count: Int): FloatArray {
        val n = count.coerceAtLeast(1)
        val gap = 6f
        val cw = (board[2] - board[0] - gap * (n - 1)) / n
        val l = board[0] + index * (cw + gap)
        return floatArrayOf(l, board[1], l + cw, board[3])
    }

    /** 이정표지판이 화면 안에 있고 상단 배터리·알림 칩·중앙 AR·3분할 띠와 겹치지 않는가. */
    fun tripleSignBoardNoOverlap(w: Float, h: Float): Boolean {
        val r = tripleSignBoardRect(w, h, 3)
        if (r[0] < 0f || r[1] < 0f || r[2] > w || r[3] > tripleBandTop(w, h)) return false
        if (rectsIntersect(r, tripleBatteryRect(w, h))) return false
        if (rectsIntersect(r, roadAlertChipRect(w, h))) return false
        return true
    }

    fun highwaySignboardRect(w: Float, h: Float, lineCount: Int): FloatArray {
        val n = lineCount.coerceIn(0, com.rokid.hud.shared.guide.HighwaySignboardPolicy.MAX_ITEMS)
        val width = minOf(HIGHWAY_SIGNBOARD_WIDTH, w - 16f)
        val right = w - HIGHWAY_SIGNBOARD_RIGHT_MARGIN
        return floatArrayOf(right - width, HIGHWAY_SIGNBOARD_TOP, right, HIGHWAY_SIGNBOARD_TOP + n * HIGHWAY_SIGNBOARD_LINE_H + HIGHWAY_SIGNBOARD_BOTTOM_PAD)
    }

    /** v6.7 (7): 이정표가 화면 안에 있고 배터리·알림 칩·3분할 띠와 겹치지 않는지(겹침 0 검사). */
    fun highwaySignboardNoOverlap(w: Float, h: Float, lineCount: Int = 3): Boolean {
        val r = highwaySignboardRect(w, h, lineCount)
        if (r[0] < -0.01f || r[1] < -0.01f || r[2] > w + 0.01f || r[3] > h + 0.01f) return false
        if (rectsIntersect(r, tripleBatteryRect(w, h))) return false
        if (rectsIntersect(r, roadAlertChipRect(w, h))) return false
        if (rectsIntersect(r, tripleBandRect(w, h))) return false
        return true
    }

    private fun tripleBandRect(w: Float, h: Float): FloatArray =
        floatArrayOf(0f, tripleBandTop(w, h), w, h)

    /**
     * v5.0: 터널 아치 포털 그래픽 자리 — 차선 라벨·차선 화살표 줄과 같은 높이(가운데 구역 맨 위).
     * 터널 진입 중에는 차선 화살표 대신 이 그래픽을 그린다.
     */
    fun tripleTunnelPortalRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_LANE_LABEL_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, z[1] + (TRIPLE_LANE_TOP + TRIPLE_LANE_ROW_H) * s)
    }

    // ── 가운데: 차선 화살표 열 · 회전 아이콘+남은 거리 · 도로/진입 안내명 + 배지 ──

    /** 차선 화살표 한 칸 폭(px) */
    const val TRIPLE_LANE_CELL_W = 26f
    /** 차선 화살표 한 칸 높이(px) */
    const val TRIPLE_LANE_ROW_H = 28f
    /** 차선 화살표 최대 칸 수 */
    const val TRIPLE_LANE_MAX = 5
    /**
     * v3.2: 차선 화살표 열 위 1줄 요약 라벨(`오른쪽 1개 차로`) — 라벨 높이와 글자 크기.
     * 라벨은 가운데 구역 맨 위(offset 2)에 놓고, 차선 화살표 열은 그 바로 아래(offset 20)에 온다.
     */
    const val TRIPLE_LANE_LABEL_TOP = 2f
    const val TRIPLE_LANE_LABEL_H = 16f
    const val TRIPLE_LANE_LABEL_TEXT_SIZE = 13f
    /** 차선 줄 위쪽 오프셋(px) — v3.2부터 요약 라벨 바로 아래(20) */
    const val TRIPLE_LANE_TOP = 20f
    /** v3.2: 권장 차선 아래 밑줄 바 — 두께 3px · 밝은 초록 · 칸 좌우 여백 2px */
    const val TRIPLE_LANE_UNDERLINE_H = 3f
    const val TRIPLE_LANE_UNDERLINE_INSET = 2f
    const val TRIPLE_LANE_UNDERLINE_GAP = 0.5f
    /** 활성(회전 차선) 화살표 색 — 밝고 굵은 초록 */
    const val TRIPLE_LANE_ACTIVE_COLOR = 0xFF00FF66.toInt()
    /** 비활성(직진) 화살표 색 — 연한 초록. 단색 OLED 에서도 활성과 명암이 확실히 다르다 */
    const val TRIPLE_LANE_INACTIVE_COLOR = 0xFF2A7A45.toInt()
    /** 활성 화살표 선 굵기(px) */
    const val TRIPLE_LANE_ACTIVE_STROKE = 4.2f
    /** 비활성 화살표 선 굵기(px) */
    const val TRIPLE_LANE_INACTIVE_STROKE = 2f

    /**
     * v3.2: 가운데 구역 세로 배율 — 480×640(구역 높이 197.3px)에서 1.0,
     * 480×480·640×480(구역 144px)처럼 작은 화면에서는 약 0.73으로 줄여 라벨·예고 줄까지 겹침 0건을 유지한다.
     */
    fun tripleCenterScale(h: Float): Float {
        val zoneH = tripleBandBottom(h) - tripleBandTop(h)
        return (zoneH / 197.33333f).coerceIn(0.70f, 1f)
    }

    /**
     * v0.86 (ROKID-GEN1-GEN2-AUTO-LAYOUT-01): 화면 비율 자동 인식 세로 배율 —
     * 가로형 480×380 은 띠가 190~364(174px)라 배율 0.882 로 줄어 내용이 화면 안에 들어간다.
     * 세로형 480×640 은 197.33px → 1.0 그대로다.
     */
    fun tripleCenterScale(w: Float, h: Float): Float {
        val zoneH = tripleBandBottom(h) - tripleBandTop(w, h)
        return (zoneH / 197.33333f).coerceIn(0.70f, 1f)
    }

    /** v3.2: 차선 요약 라벨 줄의 사각형 (left, top, right, bottom) — 가운데 구역 맨 위. */
    fun tripleLaneLabelRect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = true): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_LANE_LABEL_TOP * s
        // v0.83 (HUD-TRIPLE-BATTERY-POS-01): 우측 구역 상단 배터리 자리를 피해 라벨 오른쪽을 당긴다
        // v0.84 (TRIPLE-LANE-LABEL-WIDTH-01): 배터리가 상단(기본)이면 그 자리가 비어 라벨이 구역 전체 폭을 쓴다
        val right = if (!mapOnRight && batteryBottom) minOf(z[2] - 4f, tripleBatteryRect(w, h)[0] - 2f) else z[2] - 4f
        return floatArrayOf(z[0] + 4f, top, right, top + TRIPLE_LANE_LABEL_H * s)
    }

    /**
     * v3.2: 차선 요약 라벨 문구 — `오른쪽 1개 차로` · `왼쪽 2개 차로` · `오른쪽 2개 차로` … 없으면 빈 문자열.
     * v5.7: 안내 방향(maneuver)이 있으면 **강조 후 셀**([laneEmphasisCodes]) 기준으로 계산한다 —
     *   화살표는 강조 후 기준으로 그리는데 라벨만 원본 셀 기준이라 서로 맞지 않던 문제를 고친다.
     */
    fun tripleLaneSummaryLabel(laneTurns: String?, maneuver: String = "", offset: Int = 0): String {
        val cells = if (maneuver.isBlank()) tripleLaneCodes(laneTurns) else laneEmphasisCodes(laneTurns, maneuver)
        return com.rokid.hud.shared.guide.LaneGuidePolicy.laneSummaryLabel(cells, maneuver, offset)
    }

    /** v3.2: 권장 차선이 이어진 구간(칸 인덱스 범위) — 구간마다 밑줄 바를 하나씩 그린다. */
    fun tripleLaneUnderlineRuns(codes: List<String>): List<IntRange> =
        com.rokid.hud.shared.guide.LaneGuidePolicy.recommendedRuns(codes)

    /**
     * v3.2: 권장 차선 아래 **굵은 밑줄 바**의 사각형 목록 — 이어진 권장 차선은 하나로 이은 바, 띄엄띄엄이면 따로.
     * 차선 화살표 줄(row) 맨 아래 3px 안에 놓인다(화살표와 겹치지 않고 다음 회전 줄 위에 머문다).
     */
    fun tripleLaneUnderlineRects(w: Float, h: Float, codes: List<String>, mapOnRight: Boolean = false): List<FloatArray> {
        if (codes.isEmpty()) return emptyList()
        val row = tripleLaneRowRect(w, h, codes.size, mapOnRight)
        val bottom = row[3] - TRIPLE_LANE_UNDERLINE_GAP
        val top = bottom - TRIPLE_LANE_UNDERLINE_H
        return tripleLaneUnderlineRuns(codes).map { run ->
            val firstCell = tripleLaneCellRect(row, run.first, codes.size)
            val lastCell = tripleLaneCellRect(row, run.last, codes.size)
            floatArrayOf(firstCell[0] + TRIPLE_LANE_UNDERLINE_INSET, top, lastCell[2] - TRIPLE_LANE_UNDERLINE_INSET, bottom)
        }
    }

    /** v0.73: 가운데 구역(32%) 폭 안에 차선 5칸이 들어가도록 칸 폭을 줄인다 — 480px에서는 26px 그대로. */
    fun tripleLaneCellWidth(w: Float, mapOnRight: Boolean = false): Float =
        minOf(TRIPLE_LANE_CELL_W, ((tripleCenterWidth(w, mapOnRight) - 8f) / TRIPLE_LANE_MAX).coerceAtLeast(8f))

    /** 차선 화살표 줄의 사각형 (left, top, right, bottom) — 가운데 구역 안 가로 가운데 정렬. */
    fun tripleLaneRowRect(w: Float, h: Float, count: Int, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val n = count.coerceIn(0, TRIPLE_LANE_MAX)
        val rowW = n * tripleLaneCellWidth(w, mapOnRight)
        val cx = (z[0] + z[2]) / 2f
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_LANE_TOP * s
        return floatArrayOf(cx - rowW / 2f, top, cx + rowW / 2f, top + TRIPLE_LANE_ROW_H * s)
    }

    /** 차선 화살표 칸 하나의 사각형. [count] 를 주면 줄 폭을 칸 수로 나눠 좁은 화면에서도 칸이 겹치지 않는다. */
    fun tripleLaneCellRect(row: FloatArray, index: Int, count: Int = 0): FloatArray {
        val cellW = if (count > 0) (row[2] - row[0]) / count else TRIPLE_LANE_CELL_W
        val left = row[0] + index * cellW
        return floatArrayOf(left, row[1], left + cellW, row[3])
    }

    /**
     * 이 차선이 회전에 쓰는 활성 차선인가 — `-`(쓰지 않는 차선)와 빈 값이 아니면 활성.
     * 활성 차선은 밝고 굵게, 비활성 차선은 연하고 얇은 **직진 화살표**로 그린다(사진의 `↑ ↑ ↱`).
     */
    fun tripleLaneActive(code: String?): Boolean =
        com.rokid.hud.shared.guide.LaneGuidePolicy.cellChars(code).isNotEmpty()

    /**
     * 차선 칸에 그릴 화살표 종류 — 비활성(`-`)은 직진(`S`).
     * v3.6: 겸용 차선은 복합 코드 그대로 돌려준다 — `SR` 이면 `↑↱` 두 화살표를 한 칸에 그린다.
     */
    fun tripleLaneShape(code: String?): String {
        val normalized = com.rokid.hud.shared.guide.LaneGuidePolicy.normalizeCell(code)
        return if (normalized == com.rokid.hud.shared.guide.LaneGuidePolicy.CODE_NONE) "S" else normalized
    }

    /** `L,L,-,-` 같은 차선 코드 문자열을 칸 목록으로 — 비어 있으면 빈 목록. */
    fun tripleLaneCodes(laneTurns: String?): List<String> {
        val raw = laneTurns?.split(',')?.map { it.trim().uppercase() }?.filter { it.isNotEmpty() } ?: emptyList()
        if (raw.isEmpty()) return emptyList()
        return if (raw.size > TRIPLE_LANE_MAX) raw.take(TRIPLE_LANE_MAX) else raw
    }

    // ── v0.76 (TRANSIT-BOARD-ICON-01): 대중교통 승차 중 버스·지하철 모양 아이콘 ──────────
    /** 승차 수단 아이콘 영역 — 가운데 구역 맨 윗줄(차선 화살표 자리, 승차 중에는 차선이 없다). */
    const val TRIPLE_TRANSIT_VEHICLE_TOP = 5f
    const val TRIPLE_TRANSIT_VEHICLE_H = 44f
    /** 아이콘 크기(px, 480 기준) */
    const val TRIPLE_TRANSIT_VEHICLE_SIZE = 30f
    fun tripleTransitVehicleRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val cx = (z[0] + z[2]) / 2f
        val half = 26f * tripleCenterWidthScale(w)
        val top = z[1] + TRIPLE_TRANSIT_VEHICLE_TOP * s
        return floatArrayOf(cx - half, top, cx + half, top + TRIPLE_TRANSIT_VEHICLE_H * s)
    }

    /** 승차 수단 아이콘을 그릴지 — `bus` | `subway` | `train` 만 인정한다(그 밖에는 빈 값). */
    fun tripleTransitVehicleKind(transitVehicle: String?): String = when (transitVehicle?.trim()?.lowercase()) {
        "bus" -> "bus"
        "subway" -> "subway"
        "train" -> "train"
        else -> ""
    }

    /** v0.76: 승차 수단 아이콘 영역이 가운데 구역 안에 있고 다른 요소(아래 줄·지도·상태줄)와 겹치지 않는가. */
    fun tripleTransitVehicleNoOverlap(w: Float, h: Float, mapOnRight: Boolean = false): Boolean {
        val r = tripleTransitVehicleRect(w, h, mapOnRight)
        val z = tripleGuideZone(w, h, mapOnRight)
        if (r[0] < z[0] - 0.01f || r[2] > z[2] + 0.01f || r[1] < z[1] - 0.01f || r[3] > z[3] + 0.01f) return false
        val others = listOf(
            "maneuver" to tripleManeuverRect(w, h, mapOnRight),
            "road" to tripleRoadRect(w, h, mapOnRight),
            "badge" to tripleBadgeRect(w, h, mapOnRight),
            "nextTurn" to tripleNextTurnRect(w, h, mapOnRight),
            "transitArrival" to tripleTransitArrivalRect(w, h, mapOnRight),
            "map" to tripleMapRect(w, h, mapOnRight),
            "status" to tripleStatusRect(w, h)
        )
        return others.none { rectsIntersect(r, it.second) }
    }

    /** 회전 아이콘 + 남은 거리 줄의 사각형 (left, top, right, bottom) — 가운데 구역. */
    const val TRIPLE_MANEUVER_TOP = 52f
    const val TRIPLE_MANEUVER_H = 50f
    const val TRIPLE_MANEUVER_ICON = 46f
    const val TRIPLE_DIST_TEXT_SIZE = 32f
    fun tripleManeuverRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_MANEUVER_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_MANEUVER_H * s)
    }

    /** 도로/진입 안내명 줄 사각형 */
    const val TRIPLE_ROAD_TOP = 108f
    const val TRIPLE_ROAD_H = 24f
    const val TRIPLE_ROAD_TEXT_SIZE = 20f
    fun tripleRoadRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_ROAD_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_ROAD_H * s)
    }

    /** 배지 줄 사각형 */
    const val TRIPLE_BADGE_TOP = 136f
    const val TRIPLE_BADGE_H = 18f
    const val TRIPLE_BADGE_TEXT_SIZE = 12f
    const val TRIPLE_BADGE_PAD_X = 5f
    fun tripleBadgeRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_BADGE_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_BADGE_H * s)
    }

    // ── v3.2: 다다음 회전 예고 (`이어서 110m ↰`) ────────────────────────────
    // 사용자 요청(2026-12-18): "가까운 다다음 회전 예고(이어서 ○○m ↰)" — 현재 회전을 지나
    // 400m 안에 바로 이어지는 회전이 있으면 가운데 구역 맨 아래(배지 줄 아래)에 한 줄로 띄운다.

    /** v3.2: 다다음 회전 예고 줄 — 배지 줄 아래 · 상태줄 위 */
    const val TRIPLE_NEXT_TURN_TOP = 159f
    const val TRIPLE_NEXT_TURN_H = 20f
    const val TRIPLE_NEXT_TURN_TEXT_SIZE = 14f
    /** v3.2: 예고 줄 안 화살표 아이콘 한 변(px) — 글자 대신 도형으로 그린다 */
    const val TRIPLE_NEXT_TURN_ARROW = 16f
    /** v3.2: 다다음 회전 예고를 띄우는 최대 거리(m) — 이보다 멀면 띄우지 않는다 */
    const val TRIPLE_NEXT_TURN_MAX_M = 400

    /** v3.2: 다다음 회전 예고 줄의 사각형 (left, top, right, bottom). */
    fun tripleNextTurnRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_NEXT_TURN_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_NEXT_TURN_H * s)
    }

    /** v3.2: 다다음 회전 예고를 띄우는가 — 방향이 있고 거리가 0..400m 일 때. */
    fun tripleShowsNextTurn(maneuver: String?, distM: Int): Boolean =
        !maneuver.isNullOrBlank() && distM in 0..TRIPLE_NEXT_TURN_MAX_M

    /** v3.2: 예고 거리 글자 — `110m` (1km 미만만 띄우므로 m 단위, 10m 반올림은 폰이 한다). */
    fun tripleNextTurnDistance(distM: Int): String = if (distM < 0) "" else "${distM}m"

    /** v3.2: 예고 문구 — `이어서 110m ↰` / `이어서 90m ↱` / `이어서 60m ↶`. 없으면 빈 문자열. */
    fun tripleNextTurnLabel(distM: Int, maneuver: String?): String {
        if (!tripleShowsNextTurn(maneuver, distM)) return ""
        val code = com.rokid.hud.shared.guide.LaneGuidePolicy.turnCode(maneuver!!)
        val glyph = com.rokid.hud.shared.guide.LaneGuidePolicy.glyph(code)
        val d = tripleNextTurnDistance(distM)
        return if (glyph.isBlank()) "이어서 $d" else "이어서 $d $glyph"
    }

    /** v3.2: 예고 문구 중 화살표 글자를 뺀 글자(`이어서 110m`) — 안경 HudView 는 화살표를 도형으로 그린다. */
    fun tripleNextTurnText(distM: Int): String = if (distM < 0) "" else "이어서 ${tripleNextTurnDistance(distM)}"

    /**
     * v0.92 (#2 CONFUSING-ROAD-STACKED-SIGN-AND-VOICE-01): **2단 `이어서 ○○` 표지 문구** —
     * 다음 기동 이름을 알 수 있고 간격이 300m([ConfusingForkPolicy.CHAIN_MAX_GAP_M]) 안이면 `이어서 좌회전`,
     * 아니면 기존 거리 예고(`이어서 120m`)로 돌아간다(지어내지 않는다).
     */
    fun tripleChainNextText(distM: Int, maneuver: String?, instruction: String?): String {
        if (maneuver.isNullOrBlank() || distM < 0) return ""
        if (!com.rokid.hud.shared.guide.ConfusingForkPolicy.isChainGap(distM.toDouble())) {
            return tripleNextTurnText(distM)
        }
        val lbl = com.rokid.hud.shared.guide.ConfusingForkPolicy.chainNextLabel(maneuver, instruction)
        return lbl.ifBlank { tripleNextTurnText(distM) }
    }

    // ── v0.87 (GANTRY-LAYOUT-ZONE-01 · GANTRY-OVERHEAD-SIGN-01): 문형(갠트리) 전용 레이아웃 ──
    /** 문형 헤더(거리·화살표) 줄 — 회전 줄·도로 줄 자리(52~131)를 대체한다 */
    const val TRIPLE_GANTRY_HEADER_TOP = 52f
    const val TRIPLE_GANTRY_HEADER_H = 18f
    /** 갈래 패널 줄(2~3갈래) */
    const val TRIPLE_GANTRY_PANEL_TOP = 70f
    const val TRIPLE_GANTRY_PANEL_H = 46f
    /** 보조줄(`이어서 Nm` · `우측 1차로 유지`) — 단일 소유자(v0.87 GANTRY-SUBROW-01) */
    const val TRIPLE_GANTRY_SUB_TOP = 116f
    const val TRIPLE_GANTRY_SUB_H = 15f
    /** 문형 갈래가 50~150m 안 연속 갈림길이면 2단 선화 모드 */
    const val TRIPLE_GANTRY_CHAIN_MIN_M = 50
    const val TRIPLE_GANTRY_CHAIN_MAX_M = 150

    fun tripleGantryHeaderRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_GANTRY_HEADER_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_GANTRY_HEADER_H * s)
    }

    fun tripleGantryPanelRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_GANTRY_PANEL_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_GANTRY_PANEL_H * s)
    }

    fun tripleGantrySubRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_GANTRY_SUB_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_GANTRY_SUB_H * s)
    }

    /**
     * v0.87: 문형(갠트리)이 활성인가 — **2갈래 이상** 이정표지판이 있고 차량 길안내 중이며
     * 도착 화면·눈피로 최소표시·주차장 내·도보가 아닐 때만. (`!arrived && !eyeMinimal && isDriving`)
     */
    fun tripleGantryActive(
        signBoardEncoded: String?,
        isDriving: Boolean,
        arrived: Boolean,
        eyeMinimal: Boolean,
        indoorParking: Boolean,
        walking: Boolean
    ): Boolean {
        if (!isDriving || arrived || eyeMinimal || indoorParking || walking) return false
        val board = com.rokid.hud.shared.guide.SignBoardPolicy.decode(signBoardEncoded) ?: return false
        return board.slots.size >= 2
    }

    /** v0.87 (GANTRY-CHAIN-DIAGRAM-01): 문형 2단 선화 — 다음 회전이 50~150m 안에 이어질 때. */
    fun tripleGantryChainActive(
        signBoardEncoded: String?,
        isDriving: Boolean,
        arrived: Boolean,
        eyeMinimal: Boolean,
        indoorParking: Boolean,
        walking: Boolean,
        nextTurnManeuver: String?,
        nextTurnDistM: Int
    ): Boolean {
        if (!tripleGantryActive(signBoardEncoded, isDriving, arrived, eyeMinimal, indoorParking, walking)) return false
        if (nextTurnManeuver.isNullOrBlank()) return false
        return nextTurnDistM in TRIPLE_GANTRY_CHAIN_MIN_M..TRIPLE_GANTRY_CHAIN_MAX_M
    }

    /** 문형 rect 3종이 가이드 구역 안에 있고 서로·배지·지도·상태줄과 겹치지 않는가. */
    fun tripleGantryNoOverlap(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = true): Boolean {
        val rects = listOf(
            "header" to tripleGantryHeaderRect(w, h, mapOnRight),
            "panel" to tripleGantryPanelRect(w, h, mapOnRight),
            "sub" to tripleGantrySubRect(w, h, mapOnRight)
        )
        val z = tripleGuideZone(w, h, mapOnRight)
        for ((_, r) in rects) {
            if (r[0] < z[0] - 0.01f || r[2] > z[2] + 0.01f || r[1] < z[1] - 0.01f || r[3] > z[3] + 0.01f) return false
        }
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            if (rectsIntersect(rects[i].second, rects[j].second)) return false
        }
        val others = listOf(
            "badge" to tripleBadgeRect(w, h, mapOnRight),
            "map" to tripleMapRect(w, h, mapOnRight),
            "status" to tripleStatusRect(w, h),
            "laneLabel" to tripleLaneLabelRect(w, h, mapOnRight, batteryBottom)
        )
        return others.none { (_, o) -> rects.any { (_, r) -> rectsIntersect(r, o) } }
    }

    // ── v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 대중교통 우측 칸 — 아이콘+역명 헤더 + 슬라이딩 타임라인 ──
    /** v0.87: 상단 우측(유지) 배터리 하단 자리(19s) 아래에서 시작해 겹침 0 — 헤더 20~48(28px) */
    const val TRIPLE_TRANSIT_HEADER_TOP = 20f
    const val TRIPLE_TRANSIT_HEADER_H = 28f
    const val TRIPLE_TRANSIT_TIMELINE_TOP = 52f
    const val TRIPLE_TRANSIT_TIMELINE_H = 80f

    fun tripleTransitHeaderRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_TRANSIT_HEADER_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_TRANSIT_HEADER_H * s)
    }

    fun tripleTransitTimelineRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_TRANSIT_TIMELINE_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_TRANSIT_TIMELINE_H * s)
    }

    /** 타임라인 [rowCount] 행을 세로 균등 분할한 사각형 목록. */
    fun tripleTransitRowRects(w: Float, h: Float, rowCount: Int, mapOnRight: Boolean = false): List<FloatArray> {
        val r = tripleTransitTimelineRect(w, h, mapOnRight)
        val n = rowCount.coerceAtLeast(1)
        val rowH = (r[3] - r[1]) / n
        return (0 until n).map { i ->
            floatArrayOf(r[0], r[1] + i * rowH, r[2], r[1] + (i + 1) * rowH)
        }
    }

    /** 대중교통 타임라인 헤더·타임라인이 가이드 구역 안에 있고 배지·지도·상태줄과 겹치지 않는가. */
    fun tripleTransitTimelineNoOverlap(w: Float, h: Float, mapOnRight: Boolean = false): Boolean {
        val z = tripleGuideZone(w, h, mapOnRight)
        val header = tripleTransitHeaderRect(w, h, mapOnRight)
        val timeline = tripleTransitTimelineRect(w, h, mapOnRight)
        for (r in listOf(header, timeline)) {
            if (r[0] < z[0] - 0.01f || r[2] > z[2] + 0.01f || r[1] < z[1] - 0.01f || r[3] > z[3] + 0.01f) return false
        }
        if (rectsIntersect(header, timeline)) return false
        val others = listOf(
            tripleBadgeRect(w, h, mapOnRight),
            tripleMapRect(w, h, mapOnRight),
            tripleStatusRect(w, h),
            tripleCameraChipRect(w, h, mapOnRight)
        )
        return others.none { o -> rectsIntersect(header, o) || rectsIntersect(timeline, o) }
    }

    // ── v0.87 (TOP-BOARD-CROSS-OVERLAP-01): 상단 v0.71 이정표 ↔ v6.7 고속 이정표 교차 겹침 0 + 문형 활성 시 중복 억제 ──
    data class TopBoardRects(
        val signBoard: FloatArray?,
        val highway: FloatArray?
    )

    /**
     * 상단 두 이정표의 배치를 한 곳에서 정한다.
     *  - 문형(하단 갠트리)이 활성이면 상단 v0.71 이정표지판은 그리지 않는다(같은 갈래 정보 중복 억제).
     *  - 둘 다 있으면 고속 이정표를 이정표지판 **아래**로 내려 교차 겹침을 0으로 만든다.
     */
    fun topBoardsLayout(w: Float, h: Float, signBoardSlots: Int, highwayLines: Int, gantryActive: Boolean): TopBoardRects {
        val sb: FloatArray? = if (!gantryActive && signBoardSlots > 0) tripleSignBoardRect(w, h, signBoardSlots) else null
        var hw: FloatArray? = null
        if (highwayLines > 0) {
            val width = minOf(HIGHWAY_SIGNBOARD_WIDTH, w - 16f)
            val right = w - HIGHWAY_SIGNBOARD_RIGHT_MARGIN
            val top = if (sb != null) sb[3] + 4f else HIGHWAY_SIGNBOARD_TOP
            // v0.87: 상단 3분할 띠 위에 들어갈 수 있는 줄 수로 제한(480×380 가로형 등 소형 화면 넘침 0)
            val bandTop = tripleBandTop(w, h)
            val fitLines = ((bandTop - top - HIGHWAY_SIGNBOARD_BOTTOM_PAD) / HIGHWAY_SIGNBOARD_LINE_H).toInt()
            val n = minOf(highwayLines, com.rokid.hud.shared.guide.HighwaySignboardPolicy.MAX_ITEMS, fitLines)
            if (n > 0) hw = floatArrayOf(right - width, top, right, top + n * HIGHWAY_SIGNBOARD_LINE_H + HIGHWAY_SIGNBOARD_BOTTOM_PAD)
        }
        return TopBoardRects(sb, hw)
    }

    /** 상단 이정표지판·고속 이정표가 서로 겹치지 않고 상단 3분할 띠·화면 안에 들어가는가. */
    fun topBoardsNoOverlap(w: Float, h: Float, signBoardSlots: Int, highwayLines: Int, gantryActive: Boolean): Boolean {
        val l = topBoardsLayout(w, h, signBoardSlots, highwayLines, gantryActive)
        val bandTop = tripleBandTop(w, h)
        val all = listOfNotNull(l.signBoard, l.highway)
        for (r in all) {
            if (r[0] < -0.01f || r[2] > w + 0.01f || r[1] < -0.01f || r[3] > bandTop + 0.01f) return false
        }
        if (l.signBoard != null && l.highway != null && rectsIntersect(l.signBoard, l.highway)) return false
        val battery = tripleBatteryRect(w, h)
        val alert = roadAlertChipRect(w, h)
        for (r in all) {
            if (rectsIntersect(r, battery) || rectsIntersect(r, alert)) return false
        }
        return true
    }

    /**
     * 가운데 아래에 한 줄로 띄울 **도로/진입 안내명**.
     * 지하차도·고속도로 진입 배지가 있으면 그 문구(`문학지하차도 진입`, `고속도로 진입`),
     * 없으면 지금 안내 문장(예: `원이시루 터널 진입`), 그것도 없으면 도로명(`서인천IC`·`경부고속도로`).
     */
    /** v3.9: 도보 3분할 중앙 목적지 줄 — `수산물회센타까지 120m`. 이름·거리를 모르면 빈 문자열. */
    fun tripleWalkingDestinationLabel(destName: String?, remainingM: Int): String {
        val name = destName?.trim().orEmpty()
        if (name.isBlank() || remainingM < 0) return ""
        val dist = if (remainingM >= 1000) String.format(java.util.Locale.US, "%.1fkm", remainingM / 1000.0)
        else "${remainingM}m"
        return "${name}까지 ${dist}"
    }

    /** v3.9: 도보 회전 임박 거리(m) — 이 안이면 거리 대신 `우회전`처럼 방향 이름을 크게 보여 준다. */
    const val TRIPLE_WALK_TURN_NEAR_M = 50.0

    /** v3.9: 도보 회전 임박 — `우회전`/`좌회전`/`유턴`. 직진·도착·거리가 멀면 빈 문자열. */
    fun tripleWalkingTurnLabel(maneuver: String?, distM: Double): String {
        if (distM < 0.0 || distM > TRIPLE_WALK_TURN_NEAR_M) return ""
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.isEmpty() || m.contains("arrive") || m.contains("straight")) return ""
        return when {
            m.contains("uturn") || m.contains("u turn") || m.contains("u_turn") -> "유턴"
            m.contains("left") -> "좌회전"
            m.contains("right") -> "우회전"
            else -> ""
        }
    }

    fun tripleRoadLabel(
        instruction: String?,
        roadName: String?,
        underpass: String?,
        underpassName: String?,
        highwayEntry: String?,
        structureKind: String? = null,
        structureName: String? = null,
        locationLabel: String? = null
    ): String {
        val under = underpassBadgeText(underpass, underpassName.orEmpty())
        if (under.isNotBlank()) return under
        val entry = highwayEntryBadgeText(highwayEntry)
        if (entry.isNotBlank()) return entry
        // v0.69 (4): 고가도로 진입 / 고가도로 옆길 문구를 도로명 줄에 분명히 표시
        val structure = tripleStructureLabel(structureKind, structureName)
        if (structure.isNotBlank()) return structure
        val instr = instruction?.trim().orEmpty()
        // v0.83 (TRIPLE-STRAIGHT-ROADNAME-01): 직진 안내문이 `"직진"` 뿐이면 도로명(roadName)을 우선 표시한다
        if (instr.isNotBlank()) {
            val straightOnly = Regex("""^(직진|계속\s?직진|직행)\s*(?:—|-|:)?\s*$""").matches(instr)
            val road = roadName?.trim().orEmpty()
            if (straightOnly && road.isNotEmpty()) return road
            return instr
        }
        // v0.69 (6): 안내 문장이 없으면 현재 위치 표시(고속도로명·행정동)를 먼저 쓴다
        val loc = locationLabel?.trim().orEmpty()
        if (loc.isNotBlank()) return loc
        return roadName?.trim().orEmpty()
    }

    /** 가운데 아래 배지들 — `고속도로`(도로명 있으면 `고속도로 경부`) 와 `진입 주의`. */
    fun tripleBadges(roadClass: String?, roadName: String?, highwayEntry: String?): List<String> {
        val out = ArrayList<String>(2)
        val hw = highwayBadgeText(roadClass, roadName.orEmpty())
        if (hw.isNotBlank()) out.add(hw)
        if (isHighwayCaution(highwayEntry)) out.add("진입 주의")
        return out
    }

    /** 배지 하나의 폭(px) — 한글 글자 폭을 글자 크기와 같게 보수적으로 잡는다. */
    fun tripleBadgeWidthPx(text: String, textSize: Float = TRIPLE_BADGE_TEXT_SIZE): Float =
        if (text.isBlank()) 0f else text.length * textSize + TRIPLE_BADGE_PAD_X * 2

    /** 배지 줄 왼쪽부터 차례로 놓았을 때의 사각형 목록 — 줄 폭을 넘는 배지는 그리지 않는다(겹침 0). */
    fun tripleBadgeRects(w: Float, h: Float, badges: List<String>, mapOnRight: Boolean = false): List<FloatArray> {
        val row = tripleBadgeRect(w, h, mapOnRight)
        val out = ArrayList<FloatArray>(badges.size)
        var x = row[0]
        for (badge in badges) {
            val bw = tripleBadgeWidthPx(badge)
            if (bw <= 0f) continue
            if (x + bw > row[2] + 0.01f) break
            out.add(floatArrayOf(x, row[1], x + bw, row[3]))
            x += bw + 4f
        }
        return out
    }

    // ── 오른쪽: 초미니 경로 지도 ───────────────────────────────────────────

    /** 초미니 지도 사각형 (left, top, right, bottom) — 오른쪽 구역 안에 좌우 대칭 여백 4px.
     *  v5.9 (5): 예전에는 왼쪽만 +2px, 오른쪽은 화면 끝에서 -4px 로 비대칭이어서 지도 중심이 1px 왼쪽으로
     *  치우치고 오른쪽 여백이 구역 경계와 어긋났다. 이제 오른쪽 구역 중심에 정확히 맞춘다. */
    const val TRIPLE_MAP_MARGIN = 4f
    /** v5.9 (5): 오른쪽 구역 안에서 좌우 대칭 여백(2px) — 지도 중심을 오른쪽 구역 중심에 정확히 맞춘다. */
    const val TRIPLE_MAP_SIDE_MARGIN = 2f
    fun tripleMapRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        // v0.79 (TRIPLE-SWAP-MAP-GUIDE-01): 미니맵은 가운데 구역(40%) · v0.80 토글이면 오른쪽(32%, v0.78)
        val z = tripleMapZone(w, h, mapOnRight)
        // v0.83 (HUD-TRIPLE-BATTERY-POS-01): 지도가 우측 구역이면 상단 배터리 자리 아래부터 그린다(겹침 0)
        val top = if (mapOnRight) maxOf(z[1] + TRIPLE_MAP_MARGIN, tripleBatteryRect(w, h)[3] + 1f) else z[1] + TRIPLE_MAP_MARGIN
        return floatArrayOf(z[0] + TRIPLE_MAP_SIDE_MARGIN, top, z[2] - TRIPLE_MAP_SIDE_MARGIN, z[3] - TRIPLE_MAP_MARGIN)
    }

    /**
     * v5.9 (5): 3분할 모드에서 HUD 좌우 이동값(hudOffsetX)을 안전 범위로 제한한다.
     * 3분할은 화면 전체 폭을 3구역으로 꽉 채우므로 좌우로 크게 밀면 맨 우측 미니맵이 화면 밖으로 잘려
     *  "맨 우측 지도 위치가 어긋나는" 문제가 생긴다. 왼쪽 게이지 여백(약 12px)과 오른쪽 미니맵 여백(4px) 안에서만 이동한다.
     */
    fun safeHudOffsetX(w: Float, h: Float, mode: MapLayoutMode, requested: Float): Float {
        if (mode != MapLayoutMode.BOTTOM_TRIPLE) return requested
        val minOffset = -(TRIPLE_GAUGE_CX - TRIPLE_GAUGE_DIAMETER / 2f)
        val maxOffset = TRIPLE_MAP_SIDE_MARGIN
        if (minOffset >= maxOffset) return 0f
        return requested.coerceIn(minOffset, maxOffset)
    }

    /** v5.9 (1): 3분할 차선 안내 표시 여부 — 속도별 탄력 거리([ElasticDisplayPolicy.laneRangeM]) 안에서만 띄운다. */
    fun tripleLaneVisible(laneTurns: String?, distToTurnM: Double, speedKmh: Float): Boolean {
        if (laneTurns.isNullOrBlank()) return false
        val speed = if (speedKmh.isFinite() && speedKmh > 0f) speedKmh.toDouble() else Double.NaN
        return com.rokid.hud.shared.guide.ElasticDisplayPolicy.withinLaneRange(speed, distToTurnM)
    }

    /** v5.9 (7): 회전교차로 안내인가 — 회전교차로 화살표·지도 표시에 쓴다. */
    fun isRoundaboutManeuver(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        return m.contains("roundabout") || m.contains("rotary") || m.contains("회전교차로") || m.contains("로터리")
    }

    /** 초미니 지도 타일 단계 — 차량 지도와 같은 16단계를 축소 배율로 그린다. */
    const val TRIPLE_MAP_ZOOM = 16
    /** 초미니 지도 축소 배율 — 도로선이 아주 얇게, 더 넓은 교차로가 한눈에 들어온다. */
    const val TRIPLE_MAP_SCALE = 0.7f
    /**
     * v3.8: 도보 구간 초미니 지도 — 타일 17단계 + 배율 0.5.
     * 차량(16단계·0.7배, 반경 약 174m)보다 **1.43배 가까운 보행자 근접 반경(약 122m, 120~150m 급)** 으로
     * 자동 확대되어 골목 코너·진입 경로가 훨씬 크게 보인다. 타일 단계를 한 단계 올려 선명함도 챙긴다.
     */
    // v6.8 (C-4): 도보는 느리게 걷는 만큼 미니맵을 더 크게·정밀하게 — 줌 18·배율 0.6 (반경 약 50m)
    // v0.71 (WALK-01): 도보 안내 모드 지도 축척 2배 확대 — 타일 줌 18 → 19(같은 배율 0.6에서 2배) · 더 선명
    const val TRIPLE_WALK_MAP_ZOOM = 19
    const val TRIPLE_WALK_MAP_SCALE = 0.6f
    /** 도보 미니맵 반경 목표 범위(m) — 단위 테스트·문서 기준 */
    // v0.71 (WALK-01): 도보 2배 확대로 반경 약 22~29m (줌 19·배율 0.6)
    // v0.73 (MINIMAP-01): 우측 미니맵 40% 확대로 화면 반경이 넓어짐에 맞춰 도보 반경 기준을 갱신(약 37m)
    const val TRIPLE_WALK_RADIUS_MIN_M = 33.0
    const val TRIPLE_WALK_RADIUS_MAX_M = 41.0
    /** 초미니 지도 경로선 굵기(px) — 굵고 선명한 녹색 */
    const val TRIPLE_MAP_ROUTE_STROKE = 5.5f
    /** v3.8: 초미니 지도 도보 점선(•••) 굵기(px) */
    const val TRIPLE_MAP_WALK_STROKE = 4.4f
    /** v3.8: 초미니 지도 도보 점선 간격(px) — 점 길이 0.1 + 간격 */
    const val TRIPLE_MAP_WALK_DOT_GAP = 9.5f

    /** v3.8: 초미니 지도가 도보용 근접 축척을 쓰는가 — 도보 이동 중이거나 구간 아이콘이 도보일 때. */
    fun tripleMapWalking(travelMode: String?, iconMode: String?): Boolean =
        tripleIconMode(iconMode, travelMode) == TripleIconMode.WALK

    /** v0.89 (#11 BICYCLE-GUIDANCE-PARITY-01): 자전거 미니맵 — 타일 줌 17 · 배율 0.9(반경 약 110m). 도보(줌 19·0.6)와 분리. */
    const val TRIPLE_BIKE_MAP_ZOOM = 17
    const val TRIPLE_BIKE_MAP_SCALE = 0.9f

    /** v0.74 (WALKMAP-01): 자전거 이동 중인가. */
    fun tripleMapBicycle(travelMode: String?, iconMode: String?): Boolean =
        tripleIconMode(iconMode, travelMode) == TripleIconMode.BICYCLE

    /** v0.89 (#11): 이동 모드별 미니맵 타일 줌 — 도보 19, 자전거 17, 차량·대중교통 16. */
    fun tripleMapZoomFor(travelMode: String?, iconMode: String?): Int = when {
        tripleMapWalking(travelMode, iconMode) -> TRIPLE_WALK_MAP_ZOOM
        tripleMapBicycle(travelMode, iconMode) -> TRIPLE_BIKE_MAP_ZOOM
        else -> TRIPLE_MAP_ZOOM
    }

    /**
     * v0.89 (#11): 이동 모드별 미니맵 배율 — 자전거는 0.9 기준에 동적 줌·속도 자동 확대(저속 ×1.15 · 고속 ×0.9)를 허용한다.
     */
    fun tripleMapScaleFor(
        travelMode: String?,
        iconMode: String?,
        dynamicZoom: Float = 0f,
        approach: Boolean = false,
        junctionZoom: Float = 0f,
        speedZoomFactor: Float = 1f
    ): Float {
        val bike = tripleMapBicycle(travelMode, iconMode)
        if (!bike) return tripleMapScale(tripleMapWalking(travelMode, iconMode), dynamicZoom, approach, junctionZoom, speedZoomFactor)
        val dz = if (dynamicZoom.isFinite()) dynamicZoom.coerceIn(0f, 1f) else 0f
        val base = TRIPLE_BIKE_MAP_SCALE * (1f + TRIPLE_DYNAMIC_ZOOM_GAIN * dz)
        val sz = if (speedZoomFactor.isFinite()) speedZoomFactor.coerceIn(0.9f, 1.15f) else 1f
        val combined = com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.combineWithJunction(sz, junctionZoom)
        return base * combined
    }

    /** v0.74 (WALKMAP-01): 미니맵 고배율(보행자·자전거) 모드 — 차량 미니맵(반경 약 254m)보다 훨씬 가까운 지도. */
    fun tripleMapPedestrian(travelMode: String?, iconMode: String?): Boolean =
        tripleMapWalking(travelMode, iconMode) || tripleMapBicycle(travelMode, iconMode)

    /** v0.74 (WALKMAP-01): 도보/자전거 미니맵 타일 윤곽선 가공 최대 한 변(px).
     *  512px @2x 원본을 3.2배(1638px, 10.7MB/장)로 늘리면 40MB 캐시가 3~4장만에 비워져 우측 미니맵이 비었다.
     *  화면에는 154px로 그리므로 작업 해상도를 512px로 묶어도 충분히 선명하다. */
    const val WALK_OUTLINE_MAX_PX = 512

    /** v0.74: 원본 타일 크기(px)에 따른 윤곽선 작업 배율 — 256px(OSM)은 2.0배(512px), 512px(@2x)은 1.0배(그대로). */
    fun walkOutlineWorkingScale(srcPx: Int): Float {
        if (srcPx <= 0) return 1f
        return (WALK_OUTLINE_MAX_PX.toFloat() / srcPx).coerceIn(1f, 2.0f)
    }

    /** v3.8: 초미니 지도 타일 단계 — 도보는 19, 차량·대중교통은 16. */
    fun tripleMapZoom(walking: Boolean): Int = if (walking) TRIPLE_WALK_MAP_ZOOM else TRIPLE_MAP_ZOOM

    /**
     * v5.0: 교차로·지하차도·IC/JC 300m 이내 자동 확대 강도(0..1) — 오른쪽 미니맵 배율에 곱해진다.
     * 타일 줌은 그대로 두고 배율만 키우므로 타일 재적재 없이 부드럽게 확대·복귀한다.
     */
    const val TRIPLE_DYNAMIC_ZOOM_GAIN = 0.45f

    /**
     * v0.73 (MINIMAP-01): 지상·램프·지하차도 접근 시 미니맵을 한 단계 더 당겨 보여 주는 배율(+20%).
     * 우측 미니맵이 넓어진 40% 칸과 함께 쓰이며, 접근 구간이 아니면 기존 0.7 배율 그대로다.
     */
    const val TRIPLE_APPROACH_ZOOM = 1.20f

    /** v0.73: 지상·램프·지하차도·고속 진출입 접근 중인가 — 그때만 미니맵을 +20% 당긴다. */
    fun tripleApproachZoomActive(
        dynamicZoom: Float = 0f,
        underpass: String? = null,
        structureKind: String? = null,
        highwayEntry: String? = null,
        highwayGuideKind: String? = null
    ): Boolean {
        if (dynamicZoom.isFinite() && dynamicZoom > 0.01f) return true
        if (!underpass.isNullOrBlank()) return true
        val sk = structureKind?.trim()?.lowercase().orEmpty()
        if (sk == "overpass" || sk == "tunnel" || sk == "exit" || sk == "merge" || sk == "overpass_side" || sk == "underpass_side") return true
        if (!highwayEntry.isNullOrBlank()) return true
        val hk = highwayGuideKind?.trim()?.lowercase().orEmpty()
        return hk == "enter" || hk == "exit" || hk == "ic" || hk == "jc" || hk == "direction"
    }

    /** v3.8: 초미니 지도 화면 배율 — v6.8 도보는 0.6, 차량·대중교통은 0.7. v5.0: dynamicZoom(0..1) 만큼 최대 1.45배 확대.
     *  v0.73: 지상·램프·지하차도 접근 시 [TRIPLE_APPROACH_ZOOM] 만큼 추가 확대(차량 전용). */
    fun tripleMapScale(
        walking: Boolean,
        dynamicZoom: Float = 0f,
        approach: Boolean = false,
        junctionZoom: Float = 0f,
        speedZoomFactor: Float = 1f
    ): Float {
        val base = if (walking) TRIPLE_WALK_MAP_SCALE else TRIPLE_MAP_SCALE
        val dz = if (dynamicZoom.isFinite()) dynamicZoom.coerceIn(0f, 1f) else 0f
        val zoomed = base * (1f + TRIPLE_DYNAMIC_ZOOM_GAIN * dz)
        val withApproach = if (approach && !walking) zoomed * TRIPLE_APPROACH_ZOOM else zoomed
        if (walking) return withApproach
        // v0.79 (JUNCTION-AUTO-ZOOM-01): 좌회전·우회전 교차로 진입 전 자동 확대(최대 1.85배) — 통과하면 0 → 원래 축척
        // v0.81 (MAP-SPEED-AUTO-ZOOM-01): 차량 속도 자동 확대·축소(저속 ×1.22 · 중속 ×1 · 고속 ×0.86)와
        //   **교차로 확대 우선**으로 결합한다(곱하지 않고 큰 쪽 — [SpeedAutoZoomPolicy.combineWithJunction]).
        val combined = com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.combineWithJunction(
            if (speedZoomFactor.isFinite()) speedZoomFactor else 1f, junctionZoom
        )
        // v0.90 (#15 MAP-BRIGHTNESS-HIERARCHY-01): 차량 미니맵 줌 상한 2.25배(base 0.7 × 1.45 × 1.20 × 1.85) → 1.9배
        //   (동적·접근·교차로 확대가 겹칠 때 지도가 너무 당겨져 경로 주변을 잃던 문제). 도보·자전거는 기존 배율 유지.
        return (withApproach * combined).coerceAtMost(base * TRIPLE_MAP_MAX_ZOOM_FACTOR)
    }

    /** v0.90 (#15): 차량 미니맵 배율 상한(기준 배율 대비) — 기존 최대 2.25배 → 1.9배 */
    const val TRIPLE_MAP_MAX_ZOOM_FACTOR = 1.9f

    /** v0.90 (#15): 회전 임박 기준 거리(m) — 속도를 모를 때 쓰는 기존 고정값 */
    const val TRIPLE_TURN_BOLD_DIST_M = 80.0

    /**
     * v0.90 (#15): 회전 임박(≤80m)인가 — 경로 리본 굵기 강조 판정.
     * v0.92 (OPT-02 TURN-TIMING-HUD-WIRE-01): 고정 80m → 속도×TTC([TurnTimingPolicy.atTurnRangeM] 5초) 기반.
     *  - 40/60/80/100km/h → 55.6/83.3/111.1/138.9m (말이 나가는 시점 안내와 같은 임박 기준)
     *  - 속도를 모르면(NaN·≤0) 기존 80m 고정값(호환).
     */
    fun tripleTurnImminentBold(distM: Double, speedKmh: Double = Double.NaN): Boolean {
        if (!distM.isFinite() || distM < 0.0) return false
        val limit = if (speedKmh.isFinite() && speedKmh > 0.0) {
            com.rokid.hud.shared.guide.TurnTimingPolicy.atTurnRangeM(
                com.rokid.hud.shared.guide.TurnTimingPolicy.GENERAL_AT_TURN_M, speedKmh
            )
        } else TRIPLE_TURN_BOLD_DIST_M
        return distM <= limit
    }

    /** v0.90 (#15): 경로선 코어 굵기 — 회전 임박이면 더 굵게(밝기는 #00FF66 유지) */
    fun tripleRouteCoreStroke(turnImminent: Boolean): Float =
        if (turnImminent) TRIPLE_MAP_ROUTE_CORE_STROKE + 1.8f else TRIPLE_MAP_ROUTE_CORE_STROKE

    /** v0.90 (#15): 경로선 케이싱 굵기 — 회전 임박이면 함께 굵게 */
    fun tripleRouteCasingStroke(turnImminent: Boolean): Float =
        if (turnImminent) TRIPLE_MAP_ROUTE_CASING_STROKE + 2.4f else TRIPLE_MAP_ROUTE_CASING_STROKE

    /**
     * v3.8: 초미니 지도가 덮는 실제 반경(m) — 지도 사각형 짧은 변의 절반이 나타내는 거리(위도 보정).
     * 480×640(서울 위도 37.5°)에서 차량 약 174m, 도보 약 122m.
     */
    fun tripleMapRadiusM(w: Float, h: Float, latDeg: Double, walking: Boolean, approach: Boolean = false): Double {
        val r = tripleMapRect(w, h)
        val halfPx = minOf(r[2] - r[0], r[3] - r[1]) / 2.0
        val zoom = tripleMapZoom(walking)
        val scale = tripleMapScale(walking, 0f, approach).toDouble()
        if (scale <= 0.0) return 0.0
        val mpp = metersPerPixel(zoom, latDeg)
        return halfPx * mpp / scale
    }
    /** 초미니 지도 자차 화살표 크기(px) — v4.6: 15 → 17px 시인성 강화(Heading-Up 유지) */
    const val TRIPLE_MAP_CAR_SIZE = 17f
    /** 초미니 지도에 카메라 점을 찍는 거리 범위(m) — 상태의 cameraDistM 과 같은 500m */
    const val TRIPLE_MAP_CAMERA_RANGE_M = 500

    // ── v4.6: TMAP 벤치마킹 — 오른쪽 미니맵 시인성 강화(단색 녹색 #00FF66 · 알파·굵기·패턴만) ──
    /** 경로 이중 리본 — 바깥 케이싱 굵기(px, 낮은 알파) */
    const val TRIPLE_MAP_ROUTE_CASING_STROKE = TRIPLE_MAP_ROUTE_STROKE + 4.0f
    /** 경로 이중 리본 — 안쪽 밝은 코어 굵기(px) */
    const val TRIPLE_MAP_ROUTE_CORE_STROKE = 3.6f
    /** 케이싱 알파(0~255) — 단색 녹색 위계는 알파로 준다 */
    const val TRIPLE_MAP_CASING_ALPHA = 110
    /** 경로 방향 화살표(▲) 간격(m) — 차량 미니맵(63도·약 2.7m/px)에서 16px 간격 */
    const val TRIPLE_ROUTE_ARROW_SPACING_M = 45.0
    /** 경로 방향 화살표를 피하는 자차 바로 앞 거리(m) — 자차 화살표·앞쪽 V(약 22px) 뒤부터 */
    const val TRIPLE_ROUTE_ARROW_START_M = 70.0
    /** 경로 방향 화살표 최대 개수 */
    const val TRIPLE_ROUTE_ARROW_MAX = 3
    /** 경로 방향 화살표 크기(px) */
    const val TRIPLE_ROUTE_ARROW_SIZE = 5.4f
    /** 다음 회전(교차로) 강조 원 반지름(px) */
    const val TRIPLE_TURN_MARKER_RADIUS = 5.4f
    /** 다음 회전 강조 원 중심 점 반지름(px) */
    const val TRIPLE_TURN_MARKER_DOT = 1.8f
    /** 단속카메라 링 반지름(px) — v0.81 (CAM-ICON-VISIBLE-BANNER-01): 시인성 보강 7.4 → 9.6 */
    const val TRIPLE_CAMERA_MARKER_RADIUS = 9.6f
    /** 단속카메라 링 안 속도 숫자 글자 크기(px) — v0.81: 7.5 → 8.5 */
    const val TRIPLE_CAMERA_TEXT_SIZE = 8.5f

    // ── v0.81 (CAM-ICON-VISIBLE-BANNER-01): 화면 하단 우측 카메라 경고 칩 ──────────────────
    //  기존 상단·긴 문구(`! 200m 전방 과속단속 · 제한 60`)를 삭제하고, 전방 카메라가 있으면
    //  **크고 선명한 카메라 그림 아이콘 + 작은 `(신호)`/`(과속)`/`(신호·과속)` 글자 + `N m` 거리**만 띄운다.
    /** 카메라 경고 칩이 대체하는 3분할 안내 구역 아래쪽 두 줄(다다음 예고·대중교통 도착) 시작 오프셋 */
    const val TRIPLE_CAMERA_CHIP_TOP = 158f
    const val TRIPLE_CAMERA_CHIP_H = 38f
    /** 차량용 모서리 칩 크기(px) — 480×640 기준 */
    const val CAMERA_CHIP_W = 104f
    const val CAMERA_CHIP_H = 40f
    const val CAMERA_CHIP_MARGIN = 6f

    /** 전방 카메라 경고 칩을 띄우는가 — 1..CAMERA 표시 범위(1,000m). */
    fun cameraChipActive(cameraDistM: Int, alertRangeM: Int = com.rokid.hud.shared.guide.SpeedCameraRangePolicy.MAX_DISPLAY_M): Boolean =
        cameraDistM in 1..alertRangeM

    /** 카메라 경고 칩의 작은 종류 글자 — `(신호)` · `(과속)` · `(신호·과속)` · `(구간)` · `(이동식)`. */
    fun cameraChipKindLabel(cameraKind: String?, isMobile: Boolean): String {
        if (isMobile) return "(이동식)"
        return when (com.rokid.hud.shared.guide.CameraKindPolicy.normalize(cameraKind)) {
            com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_ONLY -> "(신호)"
            com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_SPEED -> "(신호·과속)"
            com.rokid.hud.shared.guide.CameraKindPolicy.SECTION -> "(구간)"
            else -> "(과속)"
        }
    }

    /** 카메라 경고 칩의 거리 글자 — `200m` · `1.0km` */
    fun cameraChipDistanceLabel(distM: Int): String =
        if (distM >= 1000) String.format(java.util.Locale.US, "%.1fkm", distM / 1000.0) else "${distM}m"

    /**
     * 3분할 안내 구역 맨 아래(다다음 회전 예고·대중교통 도착 줄 자리)의 카메라 경고 칩 사각형.
     * 이 칩이 뜨면 그 두 줄은 그리지 않는다 — 3분할 요소와 겹침 0.
     */
    fun tripleCameraChipRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val top = z[1] + TRIPLE_CAMERA_CHIP_TOP * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + TRIPLE_CAMERA_CHIP_H * s)
    }

    /** 3분할 외 레이아웃(전체화면·미니 등)의 화면 하단 우측 모서리 칩 사각형. */
    fun cornerCameraChipRect(w: Float, h: Float, bottomInset: Float = 0f, scale: Float = 1f): FloatArray {
        val cw = CAMERA_CHIP_W * scale
        val ch = CAMERA_CHIP_H * scale
        val right = w - CAMERA_CHIP_MARGIN
        val bottom = h - CAMERA_CHIP_MARGIN - bottomInset
        return floatArrayOf(right - cw, bottom - ch, right, bottom)
    }
    /** 지하차도 양옆 벽 가이드 — 경로선에서 좌우로 띄우는 거리(px) */
    const val TRIPLE_UNDERPASS_WALL_OFFSET = 8.0f
    /** 지하차도 벽 점선 선 굵기(px) */
    const val TRIPLE_UNDERPASS_WALL_STROKE = 1.4f
    /** 지하차도 벽 점선 on/off 길이(px) */
    const val TRIPLE_UNDERPASS_DASH_ON = 4.0f
    const val TRIPLE_UNDERPASS_DASH_OFF = 3.2f
    /** 고가·분기 진입 강조 꺾쇠 크기(px)와 개수 */
    const val TRIPLE_ENTRY_CHEVRON_SIZE = 4.8f
    const val TRIPLE_ENTRY_CHEVRON_COUNT = 2
    /** 강조 꺾쇠 사이 간격(px) — 크기 + 3.6 */
    const val TRIPLE_ENTRY_CHEVRON_GAP = TRIPLE_ENTRY_CHEVRON_SIZE + 3.6f
    /** 자차 삼각형 앞쪽 방향 표시(작은 위쪽 V) 크기(px) */
    const val TRIPLE_CAR_NOSE_SIZE = 4.6f

    /** 경로 방향 화살표 한 개 — 위치(위도·경도)와 진행 방위(도, 0=북). */
    data class RouteArrow(val lat: Double, val lng: Double, val bearingDeg: Double)

    /** 경로선을 따라 자차 위치에서 남은 전체 거리(m) — 경로가 없으면 0. */
    fun remainingRouteDistanceM(waypoints: List<Waypoint>, lat: Double, lng: Double): Double {
        if (waypoints.size < 2) return 0.0
        val hit = nearestRouteSegment(waypoints, lat, lng) ?: return 0.0
        var total = 0.0
        val a = waypoints[hit.index]
        val b = waypoints[hit.index + 1]
        total += distanceM(a.latitude, a.longitude, b.latitude, b.longitude) * (1.0 - hit.t)
        for (i in hit.index + 1 until waypoints.size - 1) {
            val s = waypoints[i]
            val e = waypoints[i + 1]
            total += distanceM(s.latitude, s.longitude, e.latitude, e.longitude)
        }
        return total
    }

    /**
     * 경로 위에 그릴 **방향 화살표(▲)** 지점들 — 자차 앞 [TRIPLE_ROUTE_ARROW_START_M] 부터
     * [TRIPLE_ROUTE_ARROW_SPACING_M] 간격, 최대 [TRIPLE_ROUTE_ARROW_MAX] 개, [maxAheadM] 안.
     * 경로 끝을 넘어서면 거기서 멈춘다. 도보 구간은 절반 간격·절반 거리로 촘촘히.
     *
     * @return 위치와 진행 방위(도, 0=북) 목록 — 경로·자차 위치를 모르면 빈 목록
     */
    fun tripleRouteArrows(
        waypoints: List<Waypoint>,
        lat: Double,
        lng: Double,
        maxAheadM: Double = 220.0,
        walking: Boolean = false
    ): List<RouteArrow> {
        if (waypoints.size < 2) return emptyList()
        val remain = remainingRouteDistanceM(waypoints, lat, lng)
        if (remain <= 1.0) return emptyList()
        val factor = if (walking) 0.5 else 1.0
        val start = if (walking) TRIPLE_ROUTE_ARROW_START_M * 0.75 else TRIPLE_ROUTE_ARROW_START_M
        val spacing = TRIPLE_ROUTE_ARROW_SPACING_M * factor
        val limit = minOf(maxAheadM, remain)
        val out = ArrayList<RouteArrow>(TRIPLE_ROUTE_ARROW_MAX)
        var ahead = start
        while (out.size < TRIPLE_ROUTE_ARROW_MAX && ahead < limit) {
            val p = pointAlongRoute(waypoints, lat, lng, ahead) ?: break
            val p2 = pointAlongRoute(waypoints, lat, lng, minOf(ahead + 4.0, limit))
                ?: pointAlongRoute(waypoints, lat, lng, ahead + 4.0) ?: p
            val bearing = if (p[0] != p2[0] || p[1] != p2[1]) {
                headingDeg(p[0], p[1], p2[0], p2[1])
            } else {
                headingDeg(lat, lng, p[0], p[1])
            }
            out.add(RouteArrow(p[0], p[1], bearing))
            ahead += spacing
        }
        return out
    }

    /**
     * 폴리라인 좌우 평행 오프셋 — 지하차도 양옆 점선 벽 가이드.
     * 각 점은 `floatArrayOf(x, y)`.
     */
    data class OffsetSides(val left: List<FloatArray>, val right: List<FloatArray>)

    /** 화면 좌표 폴리라인 [xs]/[ys] 를 좌우로 [offset] px 평행 이동한 두 폴리라인. 점이 2개 미만이면 null. */
    fun offsetPolyline(xs: FloatArray, ys: FloatArray, offset: Float): OffsetSides? {
        val n = minOf(xs.size, ys.size)
        if (n < 2) return null
        val left = ArrayList<FloatArray>(n)
        val right = ArrayList<FloatArray>(n)
        for (i in 0 until n) {
            val prevI = maxOf(0, i - 1)
            val nextI = minOf(n - 1, i + 1)
            var dx = xs[nextI] - xs[prevI]
            var dy = ys[nextI] - ys[prevI]
            val len = kotlin.math.sqrt(dx * dx + dy * dy)
            if (len < 1e-4f) {
                dx = 1f; dy = 0f
            } else {
                dx /= len; dy /= len
            }
            // 진행 방향의 왼쪽 법선(-dy, dx)
            val nx = -dy
            val ny = dx
            left.add(floatArrayOf(xs[i] + nx * offset, ys[i] + ny * offset))
            right.add(floatArrayOf(xs[i] - nx * offset, ys[i] - ny * offset))
        }
        return OffsetSides(left, right)
    }

    /** 단속카메라 링 안에 넣을 제한속도 숫자 — 모르면 빈 문자열(점만 찍는다). */
    fun tripleCameraBadgeText(limitKmh: Int): String =
        if (limitKmh in 1..199) limitKmh.toString() else ""

    /** v4.6: 오른쪽 미니맵 강조 종류 — 상태 값으로 판정(테스트용). */
    enum class TripleStructure {
        NONE, UNDERPASS, UNDERPASS_SIDE, OVERPASS, TUNNEL, EXIT, MERGE, HIGHWAY_ENTRY, HIGHWAY_CAUTION, BRIDGE
    }

    /** 지하차도·고가·터널·진출·합류·고속도로 진입 상태를 하나의 강조 종류로 묶는다. */
    fun tripleStructure(underpass: String?, highwayEntry: String?, structureKind: String?): TripleStructure = when {
        underpass == "enter" -> TripleStructure.UNDERPASS
        underpass == "side" || underpass == "side_left" -> TripleStructure.UNDERPASS_SIDE
        structureKind == "overpass" -> TripleStructure.OVERPASS
        structureKind == "tunnel" -> TripleStructure.TUNNEL
        structureKind == "exit" -> TripleStructure.EXIT
        structureKind == "merge" -> TripleStructure.MERGE
        structureKind == "bridge" -> TripleStructure.BRIDGE
        highwayEntry == "enter" -> TripleStructure.HIGHWAY_ENTRY
        highwayEntry == "caution" -> TripleStructure.HIGHWAY_CAUTION
        else -> TripleStructure.NONE
    }

    /** 미니맵에 지하차도 양옆 점선 벽 가이드를 그릴지 — 지하차도 진입·터널 진입. */
    fun tripleShowsUnderpassWalls(underpass: String?, structureKind: String?): Boolean =
        underpass == "enter" || structureKind == "tunnel"

    /** 미니맵에 진입부 강조 꺾쇠(`>>`)를 그릴지 — 고가·진출·합류·고속도로 진입(주의). */
    // v0.70 (화살표-16): 고속도로 진출(highwayGuideKind == "exit")도 미니맵 강조 꺾쇠를 그린다
    fun tripleShowsEntryChevrons(
        underpass: String?,
        highwayEntry: String?,
        structureKind: String?,
        highwayGuideKind: String? = null
    ): Boolean =
        highwayEntry == "enter" || highwayEntry == "caution" ||
            structureKind == "overpass" || structureKind == "exit" || structureKind == "merge" ||
            highwayGuideKind == "exit"

    /**
     * 경로선을 따라 [aheadM] 만큼 앞선 지점의 (위도, 경도). 경로가 2점 미만이거나 aheadM<0 이면 null.
     * 초미니 지도에서 **전방 단속카메라 점**을 경로 위에 찍는 데 쓴다(cameraDistM 이 이 거리).
     */
    fun pointAlongRoute(
        waypoints: List<Waypoint>,
        lat: Double,
        lng: Double,
        aheadM: Double
    ): DoubleArray? {
        if (waypoints.size < 2 || aheadM < 0.0) return null
        val hit = nearestRouteSegment(waypoints, lat, lng) ?: return null
        var remain = aheadM
        var i = hit.index
        val a = waypoints[i]
        val b = waypoints[i + 1]
        val segLen = distanceM(a.latitude, a.longitude, b.latitude, b.longitude)
        val toEnd = segLen * (1.0 - hit.t)
        if (remain <= toEnd) {
            val t = if (segLen > 0.0) (hit.t + remain / segLen).coerceIn(0.0, 1.0) else hit.t
            return doubleArrayOf(
                a.latitude + (b.latitude - a.latitude) * t,
                a.longitude + (b.longitude - a.longitude) * t
            )
        }
        remain -= toEnd
        i += 1
        while (i < waypoints.size - 1) {
            val s = waypoints[i]
            val e = waypoints[i + 1]
            val len = distanceM(s.latitude, s.longitude, e.latitude, e.longitude)
            if (remain <= len) {
                val t = if (len > 0.0) remain / len else 0.0
                return doubleArrayOf(
                    s.latitude + (e.latitude - s.latitude) * t,
                    s.longitude + (e.longitude - s.longitude) * t
                )
            }
            remain -= len
            i += 1
        }
        val last = waypoints.last()
        return doubleArrayOf(last.latitude, last.longitude)
    }

    /**
     * 초미니 지도에 찍을 **전방 단속카메라 점**의 (위도, 경도).
     * cameraDistM 이 1..500m 이고 경로선이 있으면 경로 위 그 거리 지점, 아니면 null.
     */
    fun tripleCameraPoint(
        waypoints: List<Waypoint>,
        lat: Double,
        lng: Double,
        cameraDistM: Int
    ): DoubleArray? {
        if (cameraDistM !in 1..TRIPLE_MAP_CAMERA_RANGE_M) return null
        return pointAlongRoute(waypoints, lat, lng, cameraDistM.toDouble())
    }

    /** 초미니 지도에 찍을 **신호(다음 회전 교차로) 점** — 회전 지점을 모르면 null. */
    fun tripleSignalPoint(turnLat: Double, turnLng: Double): DoubleArray? =
        if (turnLat == 0.0 && turnLng == 0.0) null else doubleArrayOf(turnLat, turnLng)

    /**
     * 하단 3분할의 모든 요소 사각형 — 겹침 0건·상단 2/3 비움 검사용.
     * 이름과 사각형을 함께 돌려준다(호출부는 영역별로 검사).
     */
    fun tripleElementRects(
        w: Float,
        h: Float,
        laneCount: Int = 4,
        mapOnRight: Boolean = false,
        cameraAlert: Boolean = false,
        signalBadge: Boolean = false,
        // v0.86 (KEY-TEST-HARNESS-380-01): 배터리 하단 배치(batteryBottom ON) 조합까지 겹침 0px 검사
        //   기본 true = v0.83~v0.85 배터리 하단 배치 기준(차선 라벨이 배터리 자리를 비워 두는 좁은 폭). 상단 배치는 false 로 검사한다.
        batteryBottom: Boolean = true,
        // v0.87 (GANTRY-LAYOUT-ZONE-01): 문형 활성 시 회전·도로 줄 대신 문형 rect 3종을 상호배타 등록한다
        gantry: Boolean = false,
        // v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 대중교통 타임라인 활성 시 차선·회전·도로·예고 줄 대신 헤더+타임라인
        transitTimeline: Boolean = false
    ): List<Pair<String, FloatArray>> {
        val out = ArrayList<Pair<String, FloatArray>>(20)
        out.add("gauge" to tripleGaugeRect(w, h))
        out.add("limit" to tripleLimitRect(w, h))
        out.add("eta" to tripleEtaRect(w, h))
        // v0.74 (LEFT-ETA-01): 도착 시각 아래 남은 소요시간 슬롯 — v0.82 (#12): 신호 배지가 이 슬롯을 대신 쓴다(둘 중 하나만)
        if (signalBadge) {
            out.add("signalBadge" to tripleSignalBadgeRect(w, h))
        } else {
            out.add("etaDuration" to tripleEtaDurationRect(w, h))
        }
        // v0.80 (REMAINING-KM-DISPLAY-01): 목적지까지 남은 거리 줄(상시 표시)
        out.add("remain" to tripleRemainRect(w, h))
        // v0.86: 배터리가 하단(우측 구역 상단)에 있을 때는 배터리 사각형도 요소로 포함해 겹침을 검사한다
        if (batteryBottom) out.add("batteryBottom" to tripleBatteryRect(w, h))
        if (transitTimeline) {
            // v0.87: 대중교통 승차 중 우측 칸 — 아이콘+역명 헤더 + 슬라이딩 타임라인
            out.add("transitHeader" to tripleTransitHeaderRect(w, h, mapOnRight))
            out.add("transitTimeline" to tripleTransitTimelineRect(w, h, mapOnRight))
            out.add("badge" to tripleBadgeRect(w, h, mapOnRight))
            if (cameraAlert) out.add("cameraChip" to tripleCameraChipRect(w, h, mapOnRight))
            out.add("map" to tripleMapRect(w, h, mapOnRight))
            out.add("status" to tripleStatusRect(w, h))
            return out
        }
        out.add("laneLabel" to tripleLaneLabelRect(w, h, mapOnRight, batteryBottom))
        if (laneCount > 0) {
            val row = tripleLaneRowRect(w, h, laneCount, mapOnRight)
            val n = laneCount.coerceIn(0, TRIPLE_LANE_MAX)
            for (i in 0 until n) out.add("lane$i" to tripleLaneCellRect(row, i, n))
        }
        if (gantry) {
            // v0.87: 문형 3종이 회전·도로·다다음 예고 줄을 대신한다(상호배타 등록 — 같은 자리를 두 번 등록하지 않는다)
            out.add("gantryHeader" to tripleGantryHeaderRect(w, h, mapOnRight))
            out.add("gantryPanel" to tripleGantryPanelRect(w, h, mapOnRight))
            out.add("gantrySub" to tripleGantrySubRect(w, h, mapOnRight))
        } else {
            out.add("maneuver" to tripleManeuverRect(w, h, mapOnRight))
            out.add("road" to tripleRoadRect(w, h, mapOnRight))
        }
        out.add("badge" to tripleBadgeRect(w, h, mapOnRight))
        if (cameraAlert) {
            // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 카메라 경고 칩이 다다음 예고·대중교통 도착 줄 자리를 대체한다
            out.add("cameraChip" to tripleCameraChipRect(w, h, mapOnRight))
        } else if (!gantry) {
            out.add("nextTurn" to tripleNextTurnRect(w, h, mapOnRight))
            // v3.5: 대중교통 실시간 도착 한 줄 (가운데 구역 맨 아래 — 다다음 회전 예고 아래)
            out.add("transitArrival" to tripleTransitArrivalRect(w, h, mapOnRight))
        }
        out.add("map" to tripleMapRect(w, h, mapOnRight))
        out.add("status" to tripleStatusRect(w, h))
        return out
    }

    /** v0.73 (CENTER-01): 가운데 화면 보조 줄에 표시할 중간 경유 지점 문구 — 빈 문자열이면 표시하지 않는다.
     *  폰이 실제 경로 스텝에서만 만든 값을 그대로 쓴다(안경은 지어내지 않는다). */
    fun tripleViaLabel(via: String?): String = via?.trim().orEmpty()

    /** 하단 3분할 요소가 모두 상단 2/3 아래(하단 1/3)에 있는가 — 위 2/3 완전 비움 검증. */
    fun tripleKeepsTopTwoThirdsEmpty(
        w: Float, h: Float, laneCount: Int = 4, mapOnRight: Boolean = false, batteryBottom: Boolean = true
    ): Boolean {
        val top = tripleBandTop(w, h)
        return tripleElementRects(w, h, laneCount, mapOnRight, batteryBottom = batteryBottom).all { (_, r) -> r[1] >= top - 0.01f }
    }

    /** 하단 3분할 요소끼리 겹치는 쌍이 하나도 없는가(요소는 모두 화면 안). */
    fun tripleHasNoOverlap(
        w: Float,
        h: Float,
        laneCount: Int = 4,
        mapOnRight: Boolean = false,
        cameraAlert: Boolean = false,
        signalBadge: Boolean = false,
        batteryBottom: Boolean = true,
        gantry: Boolean = false,
        transitTimeline: Boolean = false
    ): Boolean {
        val rects = tripleElementRects(w, h, laneCount, mapOnRight, cameraAlert, signalBadge, batteryBottom, gantry, transitTimeline)
        for (i in rects.indices) {
            val a = rects[i].second
            if (a[0] < -0.01f || a[2] > w + 0.01f || a[1] < -0.01f || a[3] > h + 0.01f) return false
            for (j in i + 1 until rects.size) {
                if (rectsIntersect(a, rects[j].second)) return false
            }
        }
        return true
    }

    fun maneuverSign(maneuver: String): Int {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (m.isEmpty()) return 0
        if (m.contains("arrive") || m.contains("depart") || m.contains("straight") || m.contains("continue")) return 0
        return when {
            m.contains("uturn") || m.contains("u turn") -> -1
            m.contains("sharp left") || m.contains("slight left") || m.contains("keep left") || m.contains("left") -> -1
            m.contains("sharp right") || m.contains("slight right") || m.contains("keep right") || m.contains("right") -> 1
            else -> 0
        }
    }

    // ── v5.2: 직진 강조 정규화 · 방향 통일 · 배터리 · 도로 알림 ──────────────────

    /**
     * v5.2 (#12): 안내 방향 기준으로 **굵게 강조할 차선 코드** 목록을 돌려준다.
     * 직진 안내에서는 겸용 차선(`SR`)도 `S` 만 남아 우회전(`↱`)이 굵게 표시되지 않는다.
     */
    fun laneEmphasisCodes(laneTurns: String?, maneuver: String?): List<String> {
        val raw = tripleLaneCodes(laneTurns)
        if (raw.isEmpty()) return emptyList()
        return raw.map { com.rokid.hud.shared.guide.LaneGuidePolicy.emphasizedCell(it, maneuver) }
    }

    /** v5.2 (#12): 이 칸이 지금 안내 방향에서 굵게 강조되는가. */
    fun tripleLaneActiveFor(code: String?, maneuver: String?): Boolean =
        com.rokid.hud.shared.guide.LaneGuidePolicy.cellChars(
            com.rokid.hud.shared.guide.LaneGuidePolicy.emphasizedCell(code, maneuver)
        ).isNotEmpty()

    /**
     * v0.89 (#1 LANE-REAL-ARROW-DIRECTION-01): 차선 칸에 그릴 **실제 차선 방향** — 원본 코드를 그대로 돌려준다.
     * 예전에는 안내 방향과 맞지 않는 차선을 전부 직진(`S`)으로 덮어 그려 좌회전·우회전·유턴 차선이 거짓 표시됐다.
     * 강조 여부는 [tripleLaneActiveFor] 로만 구분한다(강조 = 채움, 비강조 = 흐린 선).
     * 빈 칸(`-`)은 빈 문자열 — 그리지 않는다(추측 직진 금지).
     */
    fun tripleLaneShapeFor(code: String?, maneuver: String?): String {
        val norm = com.rokid.hud.shared.guide.LaneGuidePolicy.normalizeCell(code)
        return if (norm == com.rokid.hud.shared.guide.LaneGuidePolicy.CODE_NONE) "" else norm
    }

    /** v5.2 (#9): 안경 배터리 표시 — `🔋 84%`, 미수신이면 `🔋 --%`. */
    fun batteryLabel(pct: Int): String = if (pct in 0..100) "🔋 $pct%" else "🔋 --%"

    /** v5.2 (#13): 도로 알림 종류 키 → 사람이 읽는 이름. */
    fun roadAlertKindLabel(kind: String?): String = when (kind?.trim()?.lowercase()) {
        "construction", "roadwork" -> "공사중"
        "accident" -> "사고"
        "congestion", "traffic" -> "정체"
        "hazard", "obstacle", "danger" -> "위험물"
        "closure", "blocked", "closed" -> "차단"
        "elderly_zone", "elderly" -> "노인보호구역"
        "school_zone" -> "어린이보호구역"
        "cam_mobile", "mobile_camera" -> "이동식 단속"
        "cam_fixed", "fixed_camera" -> "고정 단속"
        "signal_camera" -> "신호위반 단속"
        "signal_speed_camera" -> "신호·과속 단속"
        "speed_limit" -> "제한속도"
        else -> kind?.trim().orEmpty()
    }

    /**
     * v0.82 (#1 ROAD-ALERT-FIXED-CAM-TOP-TEXT-FIX-01): 단속카메라 종류는 **상단 도로알림 칩에 글자로 띄우지 않는다**.
     * 사용자 등록 고정/이동식·신호 카메라는 하단 우측 카메라 그림 칩(`cameraDistM`/`cameraKind`)으로만 일원화한다.
     */
    fun roadAlertIsCameraKind(kind: String?): Boolean =
        kind?.trim()?.lowercase() in setOf(
            "fixed_camera", "mobile_camera", "cam_fixed", "cam_mobile", "signal_camera", "signal_speed_camera", "camera"
        )

    /** v0.82 (#1): 상단 도로알림 칩을 그릴지 — 카메라 종류는 제외, 나머지(공사중·사고·정체·보호구역·제한속도…)는 그대로. */
    fun roadAlertChipVisible(kind: String?, text: String?, distM: Int): Boolean =
        !roadAlertIsCameraKind(kind) && roadAlertChipText(kind, text, distM).isNotBlank()

    /** v5.2 (#13): 도로 알림 배지 문구 — `공사중 120m`, 문구가 있으면 함께. */
    fun roadAlertChipText(kind: String?, text: String?, distM: Int): String {
        val k = kind?.trim().orEmpty()
        if (k.isEmpty()) return ""
        val base = roadAlertKindLabel(k)
        val t = text?.trim().orEmpty()
        val label = when {
            t.isEmpty() -> base
            t.contains(base) || base.contains(t) -> t
            else -> "$t $base"
        }
        return if (distM >= 0) "$label ${distM}m" else label
    }

    /** v5.2 (#13): 공사중 그림 아이콘을 그릴 종류인가. */
    fun roadAlertShowsConstructionIcon(kind: String?): Boolean =
        kind?.trim()?.lowercase() in setOf("construction", "roadwork")

    /** v5.2 (#13): 상단 알림 칩 사각형 (left, top, right, bottom) — 상단 2/3 빈 영역 맨 위, 배터리 왼쪽 공간 안에.
     *  v0.82 (부수 발견): 기존 90~390 × 10~46 이 배터리(376~472 × 8~32)와 480에서 14×22px, 320에서 88×22px
     *  겹치던 것을 배터리 왼쪽 여유 공간(배터리 왼쪽 6px 여백) 안에 맞춰 겹침 0 으로 정리했다. */
    fun roadAlertChipRect(w: Float, h: Float): FloatArray {
        val bat = tripleBatteryRect(w, h)
        val rightLimit = bat[0] - 6f
        val available = (rightLimit - 8f).coerceAtLeast(40f)
        val chipW = minOf(available, 300f)
        val left = ((available - chipW) / 2f).coerceAtLeast(4f)
        return floatArrayOf(left, 10f, left + chipW, 46f)
    }

    /** v0.82 (부수 발견): 상단 도로알림 칩이 배터리·3분할 요소와 겹치지 않는지(480·320·480×480). */
    fun roadAlertChipNoOverlap(w: Float, h: Float): Boolean {
        val chip = roadAlertChipRect(w, h)
        if (chip[0] < -0.01f || chip[2] > w + 0.01f || chip[1] < -0.01f || chip[3] > h + 0.01f) return false
        if (rectsIntersect(chip, tripleBatteryRect(w, h))) return false
        return tripleElementRects(w, h).none { rectsIntersect(chip, it.second) }
    }

    /** v5.2 (#17): 신호 출처 라벨 — `서울 T Data 실시간` / `인천 경찰청 TOD 계획표 추정`. */
    fun signalSourceLabel(source: String?, estimated: Boolean): String =
        com.rokid.hud.shared.guide.SignalDisplayPolicy.sourceLabel(source, estimated)

    // ── v6.2: 내비 중 안경 배터리 상단 우측 16px 승격 ──────────────────────

    /** v6.2: 상단 우측 배터리 글자 크기(px) — 기존 3분할 상태줄 9px → 16px */
    const val TOP_BATTERY_TEXT_SIZE = 16f
    /** v6.2: 상단 우측 배터리 표시 영역(px) — 16px 글자 + 배터리 글리프가 들어갈 높이 24px */
    const val TOP_BATTERY_HEIGHT = 24f
    const val TOP_BATTERY_MARGIN = 8f
    /** v0.77 (BATTERY-VISIBILITY-01): 폰 배터리 글자 크기(px) — 흐릿한 11px → 13px */
    const val TOP_PHONE_BATTERY_TEXT_SIZE = 13f

    /**
     * v0.77 (BATTERY-VISIBILITY-01): 폰 배터리 표시 글씨 — 모르거나 오래되면 숨기지 않고 `폰 --%` 로 보여 준다.
     */
    fun phoneBatteryLabel(pct: Int, stale: Boolean): String =
        if (pct in 0..100 && !stale) "폰 ${pct}%" else "폰 --%"

    /** v0.77: 폰 배터리가 오래됐거나 없는지 — 안경 배터리와 같은 5분(TTL) 기준을 쓴다. */
    fun phoneBatteryStale(pct: Int, updatedAtMs: Long, nowMs: Long): Boolean =
        pct !in 0..100 || (updatedAtMs > 0L && nowMs - updatedAtMs > 300_000L)

    /**
     * v6.2: 내비 안내 중(3분할 포함) 상단 우측 배터리 영역 (left, top, right, bottom).
     * 3분할 상단 2/3 빈 공간의 오른쪽 끝에 둔다 — 하단 3분할 요소와 겹침 0.
     * 배터리 미수신·오래됨이면 같은 영역에 `--%` 표시.
     */
    fun tripleBatteryRect(w: Float, h: Float): FloatArray {
        // v0.83 (HUD-TRIPLE-BATTERY-POS-01): 폰·안경 배터리 표시를 '하단 3분할 우측 화면 상단'으로 이동
        //   — 우측 구역(32%) 안 오른쪽 위 모서리. 작은 화면에서는 세로 배율(s)만큼 줄인다.
        val z = tripleRightZone(w, h)
        val s = tripleCenterScale(w, h)
        val width = minOf(86f, (z[2] - z[0]) - 8f)
        val height = 18f * s
        return floatArrayOf(z[2] - 4f - width, z[1] + 1f, z[2] - 4f, z[1] + 1f + height)
    }

    /**
     * v0.84 (HUD-BATTERY-BACK-TOP-01): 배터리 상단(기본) 배치 — 화면 맨 위 오른쪽 모서리(96×24px).
     * v0.83 이전 v6.2 배치(16px/13px)를 그대로 복원한다.
     */
    fun topBatteryRect(w: Float, h: Float): FloatArray =
        floatArrayOf(w - TOP_BATTERY_MARGIN - 96f, TOP_BATTERY_MARGIN, w - TOP_BATTERY_MARGIN, TOP_BATTERY_MARGIN + TOP_BATTERY_HEIGHT)

    /** v0.83: 도착 완료 화면에서는 예전처럼 상단 우측 모서리에 배터리를 그린다(하단 3분할이 없는 화면). */
    fun tripleBatteryArrivalRect(w: Float, h: Float): FloatArray = topBatteryRect(w, h)

    /** v0.83: 우측 구역 상단 배터리 자리를 피하기 위한 뱌터리 폰트 크기(px) */
    const val TRIPLE_BATTERY_TEXT_SIZE = 13f
    const val TRIPLE_PHONE_BATTERY_TEXT_SIZE = 10f

    /** v6.2: 상단 우측 배터리 글자 — 잔량 0~100 이고 5분 이내 갱신이면 `84%`, 아니면 `--%` */
    fun topBatteryLabel(level: Int, updatedAtMs: Long, nowMs: Long): String {
        if (level !in 0..100) return "--%"
        if (updatedAtMs > 0L && nowMs - updatedAtMs > 300_000L) return "--%"
        return "${level}%"
    }

    /** v6.2: 상단 배터리가 오래됐거나 없음인지(흐리게 그림) */
    fun topBatteryStale(level: Int, updatedAtMs: Long, nowMs: Long): Boolean =
        level !in 0..100 || (updatedAtMs > 0L && nowMs - updatedAtMs > 300_000L)

    /** v6.2: 상단 배터리 영역이 3분할 요소와 겹치지 않는지(480×640 등 대형 시뮬용 검사). */
    fun tripleBatteryNoOverlap(w: Float, h: Float, laneCount: Int = 4, mapOnRight: Boolean = false): Boolean {
        val bat = tripleBatteryRect(w, h)
        if (bat[0] < -0.01f || bat[2] > w + 0.01f || bat[1] < -0.01f || bat[3] > h + 0.01f) return false
        val others = tripleElementRects(w, h, laneCount, mapOnRight, batteryBottom = true)
            .filter { it.first != "batteryBottom" }.map { it.second }
        return others.none { rectsIntersect(bat, it) }
    }

    /** v5.6: 도착 후 자동 종료 5초 카운트다운 배너 사각형 — 상단 2/3 의 칩 아래·분기 박스 위. */
    fun autoExitBannerRect(w: Float, h: Float): FloatArray =
        floatArrayOf(24f, 128f, w - 24f, 168f)

    /**
     * v0.86 (BT-DISCONNECT-CLEAR-HUD-01): BT 연결 끊김 안내 배너 사각형 — 화면 가로 가운데, 위쪽 빈 영역(0.30h).
     * 길안내 요소를 비운 뒤 그 자리에 표출하므로 다른 요소와 겹치지 않는다.
     */
    fun btDisconnectBannerRect(w: Float, h: Float): FloatArray {
        val bw = minOf(w - 32f, 320f)
        val bh = 36f
        val left = (w - bw) / 2f
        val top = h * 0.30f
        return floatArrayOf(left, top, left + bw, top + bh)
    }

    /**
     * v0.86 (ROKID-GEN1-GEN2-AUTO-LAYOUT-01): 20분 휴식 배지 사각형 — 3분할 띠 위쪽 짧은 테두리 배지.
     * 가로형(480×380)에서 띠 위쪽이 190px 로 올라오면 기본 자리(190-18-6=166)가 자동 종료 배너(128~168)와
     * 2px 겹치므로, 배너 아래 끝 + 2px 아래로 밀어 겹침 0px 을 보장한다(세로형 480×640 은 기존 자리 그대로).
     */
    fun eyeBreakBadgeRect(w: Float, h: Float, badgeW: Float, badgeH: Float = 18f): FloatArray {
        val bandTop = tripleBandTop(w, h)
        val preferred = bandTop - badgeH - 6f
        val belowBanner = autoExitBannerRect(w, h)[3] + 2f
        val top = maxOf(preferred, belowBanner).coerceAtMost(bandTop - badgeH)
        val cx = w / 2f
        return floatArrayOf(cx - badgeW / 2f, top, cx + badgeW / 2f, top + badgeH)
    }

    /** v0.86: 20분 휴식 배지가 자동 종료 배너·3분할 띠와 겹치지 않는가(480×380 포함 전 해상도 0px 검사). */
    fun eyeBreakBadgeNoOverlap(w: Float, h: Float, badgeW: Float = 92f, badgeH: Float = 18f): Boolean {
        val r = eyeBreakBadgeRect(w, h, badgeW, badgeH)
        if (r[0] < -0.01f || r[2] > w + 0.01f || r[1] < -0.01f || r[3] > h + 0.01f) return false
        if (r[3] > tripleBandTop(w, h) + 0.01f) return false
        if (rectsIntersect(r, autoExitBannerRect(w, h))) return false
        return true
    }

    // ── v6.3 지시 2: 도착 완료 화면 전용 레이아웃(480×640 기준, 겹침 0 검사용) ──

    /** v6.3: 도착 완료 화면 — 녹색 원형 체크 자리(중심선 위) */
    fun arrivalCheckCircleRect(w: Float, h: Float): FloatArray {
        val cx = w / 2f
        val cy = h * 0.24f
        val r = minOf(46f, w * 0.12f)
        return floatArrayOf(cx - r, cy - r, cx + r, cy + r)
    }

    /** v6.3: 도착 완료 화면 글자 줄들 — [제목 `도착했습니다`, 목적지명, 요약 줄, 친환경 한 줄] */
    fun arrivalTextRects(w: Float, h: Float): List<FloatArray> {
        val cx = w / 2f
        val half = w / 2f - 16f
        val specs: List<Pair<Float, Float>> = listOf(
            0.42f to 40f,   // 제목 36px
            0.51f to 26f,   // 목적지명 24px
            0.60f to 22f,   // 요약 줄 20px
            0.67f to 20f    // 친환경 한 줄 18px
        )
        return specs.map { (cyFrac, rowH) ->
            val cy = h * cyFrac
            val halfH = rowH / 2f
            floatArrayOf(cx - half, cy - halfH, cx + half, cy + halfH)
        }
    }

    /** v6.3: 도착 완료 화면 + 상단 우측 16px 배터리 포함 겹침 0px 검사. */
    fun arrivalScreenNoOverlap(w: Float, h: Float): Boolean {
        val rects = ArrayList<FloatArray>()
        rects.add(arrivalCheckCircleRect(w, h))
        rects.addAll(arrivalTextRects(w, h))
        // v0.83: 도착 화면은 하단 3분할이 없으므로 배터리는 상단 우측 그대로
        rects.add(tripleBatteryArrivalRect(w, h))
        // 화면 밖으로 나가는 요소 금지
        for (r in rects) {
            if (r[0] < -0.01f || r[1] < -0.01f || r[2] > w + 0.01f || r[3] > h + 0.01f) return false
        }
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            if (rectsIntersect(rects[i], rects[j])) return false
        }
        return true
    }

    /** v6.3 지시 9: 내릴 역 배너 자리 — 상단 좌측(상단 우측 배터리와 겹치지 않게 w-108까지) */
    fun alightBannerRect(w: Float, h: Float): FloatArray =
        floatArrayOf(10f, 8f, w - 112f, 54f)

    /** v6.3 지시 9: 내릴 역 테두리 깜박임 사각형 — 화면 안쪽 4px */
    fun alightBorderRect(w: Float, h: Float): FloatArray =
        floatArrayOf(4f, 4f, w - 4f, h - 4f)

    /** v6.3 지시 9: 내릴 역 배너 ↔ 상단 우측 배터리 겹침 없음 검사 */
    fun alightBannerNoOverlap(w: Float, h: Float): Boolean {
        val b = alightBannerRect(w, h)
        val bat = tripleBatteryRect(w, h)
        if (b[0] < 0f || b[2] > w || b[1] < 0f || b[3] > h) return false
        return !rectsIntersect(b, bat)
    }

    /** v6.3 지시 9: 지하철 HUD 글자 배율 적용 후 한 줄이 영역을 넘지 않는지(크게 1.25배 포함). */
    fun subwayTextFits(baseSizePx: Float, big: Boolean, maxWidth: Float, textLengthChars: Int): Boolean {
        val size = baseSizePx * (if (big) 1.25f else 1.0f)
        // monospace 자폭 ≈ 0.6em
        return size * 0.6f * textLengthChars <= maxWidth + 0.01f
    }

    // ── v0.78 (ROUNDABOUT-DIAGRAM-01 · DOUBLE-JCT-DIAGRAM-01 · JUNCTION-COMPARE-01 · TOLLGATE-LANE-01) ──

    /**
     * v0.80 (ROAD-STRUCTURE-ICONS-01): 다리(교량) 구간인가 — 안내문·도로명·구조물 종류에서 판정한다.
     * 지하차도·터널·고가·고속도로 진입 상황에는 다리 그림을 우선하지 않는다.
     */
    fun tripleShowsBridge(structureKind: String?, underpass: String?, instruction: String?, roadName: String? = null): Boolean {
        // v0.83 (TMAP-BRIDGE-KIND-01): 구조물 종류가 bridge 로 확정되면 다리 그림을 그린다
        if (structureKind?.trim()?.lowercase() == "bridge") return true
        if (!underpass.isNullOrBlank() && underpass.trim().lowercase() != "none") return false
        if (!structureKind.isNullOrBlank()) return false
        return com.rokid.hud.shared.guide.RoadStructureIconPolicy.kindOf(
            structureKind = structureKind, underpass = underpass, instruction = instruction, roadName = roadName
        ) == com.rokid.hud.shared.guide.RoadStructureIconPolicy.BRIDGE
    }

    /** v0.78: 회전교차로 출구 도식을 그리는가 — 출구 번호(1~20)가 있을 때만(없으면 지어내지 않는다). */
    fun tripleShowsRoundaboutDiagram(maneuver: String?, roundaboutExit: Int): Boolean =
        roundaboutExit in 1..20 && (isRoundaboutManeuver(maneuver) || roundaboutExit > 0)

    /** v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 번호 없는 회전교차로 도식 가운데 글자 */
    const val ROUNDABOUT_NUMBERLESS_LABEL = "회전"

    /**
     * v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): **번호 없는 회전교차로 도식 폴백** —
     * 회전교차로 안내인데 출구 번호(1~20)가 없을 때, 없는 번호를 `max(3, N)` 처럼 지어내지 않고
     * 번호·목표 출구 강조 없이 링과 진입 화살표만 그린다.
     */
    fun tripleShowsRoundaboutNumberlessDiagram(maneuver: String?, instruction: String?, roundaboutExit: Int): Boolean {
        if (roundaboutExit in 1..20) return false
        val instr = instruction.orEmpty()
        return isRoundaboutManeuver(maneuver) || instr.contains("회전교차로") || instr.contains("로터리")
    }

    /** v0.78: 회전교차로 도식 자리 — 가운데 맨 위 그림 자리(터널 포털과 같은 영역). */
    fun tripleRoundaboutRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray = tripleTunnelPortalRect(w, h, mapOnRight)

    /** v0.78: 회전교차로 도식이 화면 안·가운데 구역 안에 들어가는가(겹침 0 검사). */
    fun tripleRoundaboutNoOverlap(w: Float, h: Float, mapOnRight: Boolean = false): Boolean {
        val r = tripleRoundaboutRect(w, h, mapOnRight)
        val c = tripleGuideZone(w, h, mapOnRight)
        if (r[0] < c[0] - 0.01f || r[2] > c[2] + 0.01f) return false
        if (r[1] < c[1] - 0.01f || r[3] > c[3] + 0.01f) return false
        return true
    }

    /** v0.78: 2연속 분기 도식을 그리는가 — 인코딩 문자열이 유효할 때. */
    fun tripleShowsDoubleJct(encoded: String?): Boolean =
        com.rokid.hud.shared.guide.DoubleJctPolicy.decode(encoded) != null

    /** v0.78: 2연속 분기 도식 자리(가운데 맨 위). */
    fun tripleDoubleJctRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray = tripleTunnelPortalRect(w, h, mapOnRight)

    /** v0.78: 2연속 분기 도식 하단 거리 라벨 — `이어서 180m`. 없으면 빈 문자열. */
    fun tripleDoubleJctLabel(encoded: String?): String {
        val j = com.rokid.hud.shared.guide.DoubleJctPolicy.decode(encoded) ?: return ""
        return com.rokid.hud.shared.guide.DoubleJctPolicy.gapLabel(j)
    }

    /** v0.78: 2연속 분기 도식이 화면 안에 들어가는지(겹침 0 검사). */
    fun tripleDoubleJctNoOverlap(w: Float, h: Float, mapOnRight: Boolean = false): Boolean {
        val r = tripleDoubleJctRect(w, h, mapOnRight)
        val c = tripleGuideZone(w, h, mapOnRight)
        if (r[0] < c[0] - 0.01f || r[2] > c[2] + 0.01f) return false
        if (r[1] < c[1] - 0.01f || r[3] > c[3] + 0.01f) return false
        return true
    }

    /** v0.78 (JUNCTION-COMPARE-01): 안경 HUD 교차로 비교 도식 종류 — 없으면 빈 문자열. */
    fun tripleJunctionCompareKind(
        underpass: String?,
        structureKind: String?,
        maneuver: String?,
        instruction: String?,
        highwayGuideKind: String? = null
    ): String = com.rokid.hud.shared.guide.JunctionComparePolicy.kindOf(
        underpass, structureKind, maneuver, instruction, highwayGuideKind
    )

    /** v0.78: 비교 도식 자리 — 가운데 맨 위(터널 포털과 같은 영역). */
    fun tripleJunctionCompareRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray = tripleTunnelPortalRect(w, h, mapOnRight)

    /** v0.78: 교차로 비교 도식이 화면 안에 들어가는지(겹침 0 검사). */
    fun tripleJunctionCompareNoOverlap(w: Float, h: Float, mapOnRight: Boolean = false): Boolean {
        val r = tripleJunctionCompareRect(w, h, mapOnRight)
        val c = tripleGuideZone(w, h, mapOnRight)
        if (r[0] < c[0] - 0.01f || r[2] > c[2] + 0.01f) return false
        if (r[1] < c[1] - 0.01f || r[3] > c[3] + 0.01f) return false
        return true
    }

    /** v0.78 (TOLLGATE-LANE-01): 톨게이트 하이패스·30km/h 큐 배너 자리(가운데 맨 위 그림 자리). */
    fun tripleTollCueRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray = tripleTunnelPortalRect(w, h, mapOnRight)

    /** v0.78: 톨게이트 큐 배너를 그리는가 — 이름이 있고 500m 안일 때. */
    fun tripleShowsTollCue(tollName: String?, tollDistM: Int): Boolean =
        com.rokid.hud.shared.guide.TollgateCuePolicy.isActive(tollName, tollDistM)

    /** v0.78: 톨게이트 큐 배너 문구 — `하이패스 차로 확인 · 30km/h`. 없으면 빈 문자열. */
    fun tripleTollCueText(tollName: String?, tollDistM: Int): String =
        if (tripleShowsTollCue(tollName, tollDistM)) com.rokid.hud.shared.guide.TollgateCuePolicy.cueLine() else ""

    /** v0.78: 톨게이트 큐 배너가 가운데 구역 안에 들어가는지(겹침 0 검사). */
    fun tripleTollCueNoOverlap(w: Float, h: Float, mapOnRight: Boolean = false): Boolean {
        val r = tripleTollCueRect(w, h, mapOnRight)
        val c = tripleGuideZone(w, h, mapOnRight)
        if (r[0] < c[0] - 0.01f || r[2] > c[2] + 0.01f) return false
        if (r[1] < c[1] - 0.01f || r[3] > c[3] + 0.01f) return false
        return true
    }

    // ── v0.93 (#2 BOTTOM-ONLY-PERSPECTIVE-LANE-01): 하단 전용 원근 3차선 모드 레이아웃 ──
    //  상단 정면 시야는 100% 순검정(배터리 등 기존 최소 정보만). 하단 3분할 띠 안에서
    //  좌(속도·제한·도착) | 중(원근 3차선 유도 리본) | 우(속 채운 반전 표지판 카드 + 조건부 TG + 차선 요약 + 이어서) 로 압축한다.
    const val PERSP_CARD_TOP = 6f
    const val PERSP_CARD_H = 92f
    const val PERSP_TG_TOP = 102f
    const val PERSP_TG_H = 15f
    const val PERSP_LANE_TOP = 121f
    const val PERSP_LANE_H = 16f
    const val PERSP_CHAIN_TOP = 141f
    const val PERSP_CHAIN_H = 18f
    /** 배터리 하단 배치(batteryBottom)일 때 우측 열이 배터리(18px) 아래에서 시작하도록 내리는 오프셋 */
    const val PERSP_BATTERY_OFFSET = 20f

    /** 속 채운 반전 표지판 카드(거리·방향·방면명) — 우측 안내 칸 꼭대기 */
    fun perspCardRect(w: Float, h: Float, batteryBottom: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, false)
        val s = tripleCenterScale(w, h)
        val top = z[1] + ((if (batteryBottom) PERSP_BATTERY_OFFSET else 0f) + PERSP_CARD_TOP) * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + PERSP_CARD_H * s)
    }

    /** 조건부 `TG {m}m` 보조 배지 칩 — 카드 아래 오른쪽 정렬 */
    fun perspTgRect(w: Float, h: Float, batteryBottom: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, false)
        val s = tripleCenterScale(w, h)
        val top = z[1] + ((if (batteryBottom) PERSP_BATTERY_OFFSET else 0f) + PERSP_TG_TOP) * s
        return floatArrayOf(z[2] - 4f - 64f * s, top, z[2] - 4f, top + PERSP_TG_H * s)
    }

    /** 차선 요약 라벨(`오른쪽 1개 차로` 등 — 공개 차선 자료 있을 때만 글자 표시) */
    fun perspLaneLabelRect(w: Float, h: Float, batteryBottom: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, false)
        val s = tripleCenterScale(w, h)
        val top = z[1] + ((if (batteryBottom) PERSP_BATTERY_OFFSET else 0f) + PERSP_LANE_TOP) * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + PERSP_LANE_H * s)
    }

    /** 2단 `이어서 ○○` / 주의요망 예고 줄 — 우측 칸 맨 아래 */
    fun perspChainRect(w: Float, h: Float, batteryBottom: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, false)
        val s = tripleCenterScale(w, h)
        val top = z[1] + ((if (batteryBottom) PERSP_BATTERY_OFFSET else 0f) + PERSP_CHAIN_TOP) * s
        return floatArrayOf(z[0] + 4f, top, z[2] - 4f, top + PERSP_CHAIN_H * s)
    }

    /** 원근 3차선 유도 리본 자리 — 가운데 구역(40%) 안쪽 2px 여백. 상단 띠 위로는 절대 나가지 않는다. */
    fun perspRoadRect(w: Float, h: Float): FloatArray {
        val z = tripleMapZone(w, h, false)
        return floatArrayOf(z[0] + 2f, z[1] + 2f, z[2] - 2f, z[3] - 2f)
    }

    /** 원근 모드 요소 사각형 — 겹침 0px·상단 순검정 검사용 */
    fun perspElementRects(w: Float, h: Float, batteryBottom: Boolean = false): List<Pair<String, FloatArray>> {
        val out = ArrayList<Pair<String, FloatArray>>(12)
        out.add("gauge" to tripleGaugeRect(w, h))
        out.add("limit" to tripleLimitRect(w, h))
        out.add("eta" to tripleEtaRect(w, h))
        out.add("etaDuration" to tripleEtaDurationRect(w, h))
        out.add("remain" to tripleRemainRect(w, h))
        out.add("perspRoad" to perspRoadRect(w, h))
        out.add("perspCard" to perspCardRect(w, h, batteryBottom))
        out.add("perspTg" to perspTgRect(w, h, batteryBottom))
        out.add("perspLaneLabel" to perspLaneLabelRect(w, h, batteryBottom))
        out.add("perspChain" to perspChainRect(w, h, batteryBottom))
        out.add("status" to tripleStatusRect(w, h))
        if (batteryBottom) out.add("batteryBottom" to tripleBatteryRect(w, h))
        return out
    }

    /** 원근 모드 요소끼리 겹침 0 + 화면 안 — 하단 띠 위로 나가는 요소가 없다(상단 순검정 유지). */
    fun perspHasNoOverlap(w: Float, h: Float, batteryBottom: Boolean = false): Boolean {
        val rects = perspElementRects(w, h, batteryBottom)
        val bandTop = tripleBandTop(w, h)
        for (i in rects.indices) {
            val a = rects[i].second
            if (a[0] < -0.01f || a[2] > w + 0.01f || a[1] < -0.01f || a[3] > h + 0.01f) return false
            if (a[1] < bandTop - 0.01f) return false
            for (j in i + 1 until rects.size) {
                if (rectsIntersect(a, rects[j].second)) return false
            }
        }
        return true
    }

    // ── v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): 하단 교차로 영역 아파트 칩(최대 2개) ──
    //  상단은 100% 순검정 유지. compact 회전 차선 도식의 **위쪽 빈 영역(교차로 가로선 위·오른쪽 가장자리 선 안쪽)**
    //  에만 소형 단색 녹색 아이콘 + 축약 이름을 2줄까지 쌓는다 — 속도(좌 구역)·표지판 카드(우 구역)·화살표와
    //  절대 겹치지 않는다.
    const val APARTMENT_HUD_MAX = 2

    /** HUD 하단 교차로 영역 아파트 칩 [i] 번째 줄 (left, top, right, bottom) */
    fun apartmentHudRect(w: Float, h: Float, index: Int): FloatArray {
        val cz = tripleCenterZone(w, h)
        val cw = cz[2] - cz[0]
        val s = tripleCenterScale(w, h)
        val right = cz[0] + cw * 0.80f
        val left = cz[0] + cw * 0.36f
        val rowH = 16f * s
        val top = cz[1] + 5f * s + index.coerceIn(0, APARTMENT_HUD_MAX - 1) * (rowH + 2f * s)
        return floatArrayOf(left, top, right, top + rowH)
    }

    /**
     * 아파트 칩 자리가 하단 띠 안 + 좌 속도(게이지·제한·ETA·남은거리)·우 표지판 카드/TG/차선라벨/체인·
     * compact 교차로 가로선과 겹치지 않는지(0px) 검사한다. 상단 순검정도 지킨다.
     */
    fun apartmentHudHasNoOverlap(w: Float, h: Float, batteryBottom: Boolean = false): Boolean {
        val bandTop = tripleBandTop(w, h)
        val cz = tripleCenterZone(w, h)
        val rects = (0 until APARTMENT_HUD_MAX).map { apartmentHudRect(w, h, it) }
        // compact 교차로: perspRoadRect 안 crossY - crossHalfH(가로 도로 위쪽 선)보다 위에 있어야 화살표·교차로 선과 안 겹친다
        val road = perspRoadRect(w, h)
        val laneW = minOf((road[2] - road[0]) / 4.1f, 48f)
        val rh = road[3] - road[1]
        val crossTop = road[1] + rh * 0.38f - laneW * 0.46f
        // 교차로 세로 가장자리 선(위쪽일수록 안쪽) — 오른쪽 가장자리 선보다 왼쪽에 있어야 한다
        val cx = (road[0] + road[2]) / 2f
        val rightEdgeTop = cx + laneW * 1.34f
        val leftEdgeTop = cx - laneW * 1.34f
        val others = listOf(
            tripleGaugeRect(w, h), tripleLimitRect(w, h), tripleEtaRect(w, h),
            tripleEtaDurationRect(w, h), tripleRemainRect(w, h),
            perspCardRect(w, h, batteryBottom), perspTgRect(w, h, batteryBottom),
            perspLaneLabelRect(w, h, batteryBottom), perspChainRect(w, h, batteryBottom)
        ) + (if (batteryBottom) listOf(tripleBatteryRect(w, h)) else emptyList())
        for (i in rects.indices) {
            val a = rects[i]
            if (a[0] < -0.01f || a[2] > w + 0.01f || a[1] < bandTop - 0.01f || a[3] > cz[3] + 0.01f) return false
            if (a[0] < cz[0] - 0.01f || a[2] > cz[2] + 0.01f) return false
            if (a[1] < bandTop - 0.01f) return false
            if (a[3] > crossTop - 1f) return false
            if (a[0] < leftEdgeTop + 1f || a[2] > rightEdgeTop - 2f) return false
            if (i > 0 && rectsIntersect(a, rects[i - 1])) return false
            for (o in others) if (rectsIntersect(a, o)) return false
        }
        return true
    }

    // ── v0.98 (#4 `v0.98-CONFUSING-ROAD-MID-HUD-EXPAND-01`): 헷갈리는 구간 중앙 확장 레이어 ──
    //  하단 3분할 위쪽 y ≈ 50% ~ 하단 띠 위(66.7% / 480×640)에만 단색 녹색 벡터 원근 도식을 그린다.
    //  상단 0~48% 는 순검정 유지. 가로형(480×380)은 띠가 50%에서 시작해 확장 공간이 없다.

    /** v0.98 (#4): 중앙 확장 레이어 사각형 — y ≥ 0.50h, 하단 3분할 띠 위에서 끝난다. */
    fun confusingExpandRect(w: Float, h: Float, maxBottomFraction: Float = com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.MAX_BOTTOM_FRACTION): FloatArray =
        com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.midRect(w, h, tripleBandTop(w, h), maxBottomFraction)

    /** v0.98 (#4): 확장 레이어가 상단 48% 순검정을 침범하지 않고 하단 띠와도 겹치지 않는지(0px). */
    fun confusingExpandHasNoOverlap(w: Float, h: Float): Boolean {
        val bandTop = tripleBandTop(w, h)
        if (!com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.canExpand(w, h, bandTop)) return false
        val r = confusingExpandRect(w, h)
        if (r[0] < -0.01f || r[2] > w + 0.01f) return false
        if (r[1] < h * com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION - 0.01f) return false
        if (r[3] > bandTop + 0.01f) return false
        if (r[3] <= r[1]) return false
        // 상단 배터리·도로알림 칩 자리(y<0.48h)와 겹치지 않는다
        val battery = tripleBatteryRect(w, h)
        val alert = roadAlertChipRect(w, h)
        return !rectsIntersect(r, battery) && !rectsIntersect(r, alert)
    }

    // ── v0.94 (#1~#4 RIGHT-COLUMN POV SCHEMATIC): 우측 칸 전용 운전석 시점(POV) 도식 레이아웃 ──
    //  평상시 `하단 3분할` 그대로(좌 속도/ETA + 중앙 미니 지도 + 우 안내) → 고가·지하·고속 진입·출구 직후
    //  연속 회전 구간에서만 **우측 칸(안내 구역)** 이 POV 도식 + 시설 이름(탄력 글씨)으로 바뀐다.
    //  상단은 건드리지 않는다(하단 띠 안). 아래 rect 는 모두 우측 칸 안 + 카메라 칩 자리(158*s~) 위에서 끝난다.

    /** POV 도식 좌우 여백(px) */
    const val POV_PAD_X = 3f
    /** 배터리 하단 배치(batteryBottom)일 때 우측 칸 내용을 배터리(18px) 아래로 내리는 오프셋 */
    const val POV_BATTERY_OFFSET = 20f

    /** #1~#3 공통: 도식 → 거리 → (탄력) 시설 이름 순서 */
    const val POV_DIAGRAM_TOP = 2f
    const val POV_DIAGRAM_H = 86f
    const val POV_DIST_TOP = 89f
    const val POV_DIST_H = 24f
    const val POV_NAME_TOP = 114f
    const val POV_NAME_H = 44f
    /** 카메라 경고 칩이 올라오는 우측 칸 아래 자리 시작(px) — POV 내용은 여기서 끝난다 */
    const val POV_CHIP_FREE_TOP = 158f

    /** #4 출구→연속회전: 2줄 텍스트(위) + 통합 곡선 도식(아래) */
    const val POV_CHAIN_LINE1_TOP = 2f
    const val POV_CHAIN_LINE1_H = 28f
    const val POV_CHAIN_LINE2_TOP = 31f
    const val POV_CHAIN_LINE2_H = 22f
    const val POV_CHAIN_DIAGRAM_TOP = 56f
    const val POV_CHAIN_DIAGRAM_H = 102f

    private fun povShift(batteryBottom: Boolean, mapOnRight: Boolean): Float =
        if (batteryBottom && !mapOnRight) POV_BATTERY_OFFSET else 0f

    /** POV 가 그려지는 칸 — 우측 안내 구역(기본) 또는 지도를 오른쪽에 둔 설정이면 가운데 40% 구역 */
    fun povZoneRect(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray =
        tripleGuideZone(w, h, mapOnRight)

    private fun povRect(
        w: Float, h: Float, top: Float, height: Float, mapOnRight: Boolean, batteryBottom: Boolean
    ): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val shift = povShift(batteryBottom, mapOnRight)
        val t = z[1] + (top + shift) * s
        return floatArrayOf(z[0] + POV_PAD_X, t, z[2] - POV_PAD_X, t + height * s)
    }

    /** #1~#3: POV 도식 상자 (left, top, right, bottom) */
    fun povDiagramRect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = false): FloatArray {
        val shift = povShift(batteryBottom, mapOnRight)
        val shrink = if (shift > 0f) 16f else 0f
        return povRect(w, h, POV_DIAGRAM_TOP + shift, POV_DIAGRAM_H - shrink, mapOnRight, false)
    }

    /** #1~#3: 거리 줄(`300m`) 상자 */
    fun povDistanceRect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = false): FloatArray {
        val shift = povShift(batteryBottom, mapOnRight)
        val up = if (shift > 0f) 16f else 0f
        return povRect(w, h, POV_DIST_TOP + shift - up, POV_DIST_H, mapOnRight, false)
    }

    /** #1~#3: 탄력 글씨 시설 이름 상자 — 카메라 칩 자리(158*s) 위에서 끝난다 */
    fun povNameRect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val shift = povShift(batteryBottom, mapOnRight)
        val top = z[1] + (POV_NAME_TOP + shift) * s
        val bottom = z[1] + POV_CHIP_FREE_TOP * s
        return floatArrayOf(z[0] + POV_PAD_X, top, z[2] - POV_PAD_X, bottom)
    }

    /** #4: 첫 줄(`[↱] 부평IC 300m`) 상자 */
    fun povChainLine1Rect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = false): FloatArray {
        val shift = povShift(batteryBottom, mapOnRight)
        val squeeze = if (shift > 0f) 4f else 0f
        return povRect(w, h, POV_CHAIN_LINE1_TOP + shift, POV_CHAIN_LINE1_H - squeeze, mapOnRight, false)
    }

    /** #4: 둘째 줄(`[↰] 부평방면`) 상자 */
    fun povChainLine2Rect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = false): FloatArray {
        val shift = povShift(batteryBottom, mapOnRight)
        val squeeze = if (shift > 0f) 4f else 0f
        return povRect(w, h, POV_CHAIN_LINE2_TOP + shift, POV_CHAIN_LINE2_H - squeeze * 0.5f, mapOnRight, false)
    }

    /** #4: 통합 곡선 도식 상자 — 카메라 칩 자리(158*s) 위에서 끝난다 */
    fun povChainDiagramRect(w: Float, h: Float, mapOnRight: Boolean = false, batteryBottom: Boolean = false): FloatArray {
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val shift = povShift(batteryBottom, mapOnRight)
        val top = z[1] + (POV_CHAIN_DIAGRAM_TOP + shift) * s
        val bottom = z[1] + POV_CHIP_FREE_TOP * s
        return floatArrayOf(z[0] + POV_PAD_X, top, z[2] - POV_PAD_X, bottom)
    }

    /** POV 요소 사각형 — 겹침 0px·상단 순검정 검사용(종류별로 도식·글자 상자가 다르다) */
    fun povElementRects(
        w: Float, h: Float, kind: String, mapOnRight: Boolean = false, batteryBottom: Boolean = false
    ): List<Pair<String, FloatArray>> {
        val out = ArrayList<Pair<String, FloatArray>>(12)
        out.add("gauge" to tripleGaugeRect(w, h))
        out.add("limit" to tripleLimitRect(w, h))
        out.add("eta" to tripleEtaRect(w, h))
        out.add("etaDuration" to tripleEtaDurationRect(w, h))
        out.add("remain" to tripleRemainRect(w, h))
        if (kind == com.rokid.hud.shared.guide.RightPovPolicy.KIND_EXIT_CHAIN) {
            out.add("povLine1" to povChainLine1Rect(w, h, mapOnRight, batteryBottom))
            out.add("povLine2" to povChainLine2Rect(w, h, mapOnRight, batteryBottom))
            out.add("povChainDiagram" to povChainDiagramRect(w, h, mapOnRight, batteryBottom))
        } else {
            out.add("povDiagram" to povDiagramRect(w, h, mapOnRight, batteryBottom))
            out.add("povDistance" to povDistanceRect(w, h, mapOnRight, batteryBottom))
            out.add("povName" to povNameRect(w, h, mapOnRight, batteryBottom))
        }
        out.add("map" to tripleMapRect(w, h, mapOnRight))
        out.add("status" to tripleStatusRect(w, h))
        if (batteryBottom) out.add("batteryBottom" to tripleBatteryRect(w, h))
        return out
    }

    /**
     * POV 요소끼리 겹침 0 + 모두 하단 띠 안(상단 순검정 유지) + 카메라 경고 칩 자리(158*s~) 침범 없음.
     */
    fun povHasNoOverlap(
        w: Float, h: Float, kind: String, mapOnRight: Boolean = false, batteryBottom: Boolean = false
    ): Boolean {
        val rects = povElementRects(w, h, kind, mapOnRight, batteryBottom)
        val bandTop = tripleBandTop(w, h)
        val z = tripleGuideZone(w, h, mapOnRight)
        val s = tripleCenterScale(w, h)
        val chipTop = z[1] + POV_CHIP_FREE_TOP * s
        for (i in rects.indices) {
            val a = rects[i].second
            if (a[0] < -0.01f || a[2] > w + 0.01f || a[1] < -0.01f || a[3] > h + 0.01f) return false
            if (a[1] < bandTop - 0.01f) return false
            // POV 글자·도식 상자만 카메라 경고 칩 자리(158*s~) 위에서 끝나야 한다
            if (rects[i].first.startsWith("pov") && a[3] > chipTop + 0.01f) return false
            for (j in i + 1 until rects.size) {
                if (rectsIntersect(a, rects[j].second)) return false
            }
        }
        // POV 글자·도식 상자는 안내 구역(우측 칸) 안에 머문다
        for ((name, r) in rects) {
            if (!name.startsWith("pov")) continue
            if (r[0] < z[0] - 0.01f || r[2] > z[2] + 0.01f) return false
        }
        return true
    }
}
