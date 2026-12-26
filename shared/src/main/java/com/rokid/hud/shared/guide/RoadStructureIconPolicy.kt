package com.rokid.hud.shared.guide

/**
 * v0.80 (ROAD-STRUCTURE-ICONS-01): **도로 구조물 그림 아이콘 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 발니님 요청(2026-12-26 10:58): *"3. 지하차도 그림을 둥글게 지하차도 모양으로 표시하여 한눈에 알아보게 개선 /
 * -고속도로, 다리, 지하차도 그림모양도 시야에 잘들어오는 모양으로 그리기"*
 *
 * `#00FF66` 단색 안경 HUD 에서 바로 알아보도록 구조물 종류를 정하고, 각 그림의 모양을 정의한다.
 *  - `UNDERPASS` 지하차도 — **둥근 아치형(∩) 입구**
 *  - `TUNNEL` 터널 — 둥근 아치 + 안쪽 원근 아치
 *  - `BRIDGE` 다리(교량) — 상판 + 두 교각 + 사장 케이블(아치/사장교 문양)
 *  - `HIGHWAY` 고속도로 — 둥근 방패(노선 표지) 안 두 겹 위 화살표(⌃⌃)
 *  - `OVERPASS` 고가도로 — 상판 + 교각 + 위로 올라가는 화살표
 */
object RoadStructureIconPolicy {

    const val UNDERPASS = "underpass"
    const val TUNNEL = "tunnel"
    const val BRIDGE = "bridge"
    const val HIGHWAY = "highway"
    const val OVERPASS = "overpass"

    private val BRIDGE_WORDS = listOf("교량", "대교", "다리", "브릿지", "브리지", "교상", "bridge")
    private val UNDERPASS_WORDS = listOf("지하차도", "지하차", "지하도", "underpass")
    private val TUNNEL_WORDS = listOf("터널", "tunnel")

    /**
     * 지금 안내할 구조물 그림 종류 — 없으면 빈 문자열.
     * 우선순위: 지하차도 > 고가 > 터널 > 다리(교량) > 고속도로.
     */
    fun kindOf(
        structureKind: String? = null,
        underpass: String? = null,
        instruction: String? = null,
        roadName: String? = null,
        highwayEntry: String? = null,
        highwayGuideKind: String? = null,
        roadClass: String? = null
    ): String {
        val st = structureKind?.trim()?.lowercase().orEmpty()
        val un = underpass?.trim()?.lowercase().orEmpty()
        val instr = instruction?.trim().orEmpty()
        val road = roadName?.trim().orEmpty()
        if (un.isNotEmpty() && un != "none") return UNDERPASS
        if (UNDERPASS_WORDS.any { instr.contains(it, true) }) return UNDERPASS
        if (st == "overpass" || st == "overpass_side") return OVERPASS
        if (st == "tunnel" || TUNNEL_WORDS.any { instr.contains(it, true) || road.contains(it, true) }) return TUNNEL
        if (isBridgeName(instr) || isBridgeName(road)) return BRIDGE
        if (st == "bridge") return BRIDGE
        if (!highwayEntry.isNullOrBlank() || !highwayGuideKind.isNullOrBlank()) return HIGHWAY
        if (st == "exit" || st == "merge") return HIGHWAY
        if (roadClass?.trim()?.lowercase() in listOf("highway", "expressway", "motorway")) return HIGHWAY
        return ""
    }

    /** 다리(교량) 이름인가 — `서해대교`, `교량`, `다리` 등. (단, `다리가` 처럼 조사가 붙은 일반 문장은 순수 단어로만 본다) */
    fun isBridgeName(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        // `대교` 는 `대교차로`·`대교앞` 같은 교차로 이름도 있어 `대교` 뒤에 길/로/사거리/교차로가 오면 제외한다.
        if (t.contains("대교차로") || t.contains("대교앞") || t.contains("대교사거리")) return false
        return BRIDGE_WORDS.any { t.contains(it, true) }
    }

    /** 사람이 읽는 구조물 이름. */
    fun label(kind: String?): String = when (kind?.trim()?.lowercase()) {
        UNDERPASS -> "지하차도"
        TUNNEL -> "터널"
        BRIDGE -> "다리"
        HIGHWAY -> "고속도로"
        OVERPASS -> "고가도로"
        else -> ""
    }

    /** 안경 그림 모양 키 — HudView 가 같은 이름으로 도형을 고른다. */
    fun glyph(kind: String?): String = when (kind?.trim()?.lowercase()) {
        UNDERPASS -> "arch_underpass"
        TUNNEL -> "arch_tunnel"
        BRIDGE -> "bridge_cable"
        HIGHWAY -> "highway_shield"
        OVERPASS -> "overpass_deck"
        else -> ""
    }

    /** 지하차도 아치 비율 — 둥근 아치(반원) 높이 ÷ 폭. 모든 구조물 그림이 같은 둥근 아치 비율을 쓴다. */
    const val ARCH_ASPECT = 0.5f

    /**
     * 둥근 아치 입구의 호 시작·스위프 각도(도) — 안드로이드 Canvas.arcTo 와 같은 규약(3시=0°, 시계 방향).
     * 왼쪽 기둥에서 시작해 위를 지나 오른쪽 기둥까지 그린다.
     */
    const val ARCH_START_DEG = 180f
    const val ARCH_SWEEP_DEG = 180f
}
