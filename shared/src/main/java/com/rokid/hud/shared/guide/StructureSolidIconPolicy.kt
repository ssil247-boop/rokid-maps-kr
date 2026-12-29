package com.rokid.hud.shared.guide

/**
 * v0.87 (CONFUSING-TWO-LAYER-ICON-01): **하단 3분할 우측 지형물 아이콘 — `C · 솔리드 실루엣` 통일 + 옆길 음성/아이콘 동기화** 정책.
 *
 * 발니님 확정(2026-12-29 07:45): 레퍼런스 `downloads/balni-navi-style-C-solid.png` — 순수 `#000000` 바탕,
 * **고대비 녹색 면 채움 + 검정 네거티브 컷아웃 화살표**. 대상: 지하차도 · 고가 · 터널 · 대교 · 옆길.
 *
 * 음성과 그림이 엇갈리지 않도록 **옆길(지상/측도) 음성 안내가 나올 때는 그림의 강조 화살표도 반드시 옆길**로 간다:
 *  - `underpass == "side"` → 옆길 오른쪽(+1), `"side_left"` → 왼쪽(-1)
 *  - `structureKind == "overpass_side"` / `highwayEntry == "caution"` → 옆길(지상) 강조
 *  - 그 밖에는 `highwayGuideSide`(left/right) 또는 안내 방향(maneuver 좌/우)을 따른다.
 */
object StructureSolidIconPolicy {

    const val UNDERPASS = "underpass"
    const val UNDERPASS_SIDE = "underpass_side"
    const val OVERPASS = "overpass"
    const val OVERPASS_SIDE = "overpass_side"
    const val TUNNEL = "tunnel"
    const val BRIDGE = "bridge"

    /** 컷아웃(네거티브) 화살표 색 — 순수 검정 */
    const val CUTOUT_COLOR = 0xFF000000.toInt()
    /** 솔리드 실루엣 채움 색 — 고대비 녹색 */
    const val SOLID_FILL_COLOR = 0xFF00FF66.toInt()

    /** 그림 안 화살표가 가리키는 경로 */
    enum class ArrowPath { MAIN, SIDE }

    data class IconSpec(
        val kind: String,
        /** 강조 화살표가 본선(지하차도·고가·터널·대교)인지 옆길(지상/측도)인지 */
        val arrowPath: ArrowPath,
        /** 옆길 강조 좌우 — 왼쪽 -1, 오른쪽 +1, 가운데 0 */
        val highlightSide: Int,
        /** 옆길 음성 안내가 활성인 상태인가(음성·그림 동기 검증용) */
        val sideRoadVoice: Boolean
    ) {
        val solid: Boolean get() = true
    }

    private fun sideOf(side: String?): Int = when (side?.trim()?.lowercase()) {
        "left" -> -1
        "right" -> 1
        else -> 0
    }

    /**
     * 현재 상태에서 그릴 솔리드 실루엣 종류와 강조 경로를 정한다. 종류가 없으면 null.
     * 우선순위: 지하차도 > 고가 > 터널 > 대교.
     */
    fun resolve(
        structureKind: String? = null,
        underpass: String? = null,
        highwayEntry: String? = null,
        highwayGuideSide: String? = null,
        maneuver: String? = null,
        instruction: String? = null,
        roadName: String? = null
    ): IconSpec? {
        val st = structureKind?.trim()?.lowercase().orEmpty()
        val un = underpass?.trim()?.lowercase().orEmpty()
        val guidSide = sideOf(highwayGuideSide).let { if (it != 0) it else CenterManeuverPolicy.sideSign(maneuver) }
        if (un == "side" || un == "side_left") {
            val s = if (un == "side_left") -1 else 1
            return IconSpec(UNDERPASS_SIDE, ArrowPath.SIDE, s, sideRoadVoice = true)
        }
        if (un == "enter" || un == "underpass") {
            return IconSpec(UNDERPASS, ArrowPath.MAIN, guideline(guidSide), sideRoadVoice = false)
        }
        if (st == "overpass_side") {
            return IconSpec(OVERPASS_SIDE, ArrowPath.SIDE, guideline(guidSide), sideRoadVoice = true)
        }
        if (st == "overpass") {
            return IconSpec(OVERPASS, ArrowPath.MAIN, guideline(guidSide), sideRoadVoice = false)
        }
        if (highwayEntry == "caution") {
            // 고속 진입 주의 = 우리 길은 옆길(일반도로)
            return IconSpec(OVERPASS_SIDE, ArrowPath.SIDE, guideline(guidSide), sideRoadVoice = true)
        }
        if (st == "tunnel" || instruction?.contains("터널") == true || roadName?.contains("터널") == true) {
            return IconSpec(TUNNEL, ArrowPath.MAIN, 0, sideRoadVoice = false)
        }
        if (st == "bridge" || RoadStructureIconPolicy.isBridgeName(instruction) || RoadStructureIconPolicy.isBridgeName(roadName)) {
            return IconSpec(BRIDGE, ArrowPath.MAIN, 0, sideRoadVoice = false)
        }
        if (un == "underpass_side") {
            return IconSpec(UNDERPASS_SIDE, ArrowPath.SIDE, 1, sideRoadVoice = true)
        }
        return null
    }

    private fun guideline(side: Int): Int = if (side == 0) 1 else side

    /** 옆길 안내 문구 별칭 — 그림과 함께 쓸 짧은 이름. */
    fun label(spec: IconSpec): String = when (spec.kind) {
        UNDERPASS -> "지하차도"
        UNDERPASS_SIDE -> "지상 옆길"
        OVERPASS -> "고가도로"
        OVERPASS_SIDE -> "지상 옆길"
        TUNNEL -> "터널"
        BRIDGE -> "대교"
        else -> ""
    }

    /**
     * v0.90 (#4 UNDERPASS-OVERPASS-SIDE-CLARITY-01): 지하차도·고가 **진입** 그림에서도 옆길 화살표를
     * 생략하지 않고 **흐리게** 함께 표시한다(진입=밝은 본선 화살표 vs 옆길=흐린 화살표로 명확히 구분).
     */
    fun entryShowsDimSideArrow(spec: IconSpec?): Boolean =
        spec != null && spec.arrowPath == ArrowPath.MAIN && (spec.kind == UNDERPASS || spec.kind == OVERPASS)

    /** v0.90 (#4): 진입 그림의 옆길 힌트 화살표 알파(0~255) — 본선(255)보다 확실히 흐리게 */
    const val SIDE_HINT_ALPHA = 90

    /** v0.90 (#4): 비진행(금지·X) 갈래는 흑(컷아웃)·녹(실루엣) 2색만 쓴다 — 별도 경고색을 쓰지 않는다. */
    fun forbiddenUsesOnlyTwoColorCutout(): Boolean = true

    /** 음성·그림 동기 검증 — 옆길 음성이면 반드시 옆길 화살표여야 한다. */
    fun voiceMatchesIcon(spec: IconSpec, sideRoadVoiceActive: Boolean): Boolean =
        !sideRoadVoiceActive || (spec.sideRoadVoice && spec.arrowPath == ArrowPath.SIDE)

    /**
     * 컷아웃 화살표 폴리곤(정규화 좌표 −1..1, 위쪽 화살표) — HudView 가 중심·크기를 곱해 검정으로 채운다.
     * 반환은 [x0,y0, x1,y1, ...] 순서의 닫힌 도형 꼭짓점.
     */
    fun cutoutArrowPoints(): FloatArray = floatArrayOf(
        0f, -0.82f,
        -0.52f, -0.05f,
        -0.22f, -0.05f,
        -0.22f, 0.82f,
        0.22f, 0.82f,
        0.22f, -0.05f,
        0.52f, -0.05f
    )
}
