package com.rokid.hud.shared.guide

/**
 * v6.7 (6): **차선 갈림길 그림 통합 정책** — 교차로 · 고속도로 진입/출구 · 지하차도 진입처럼
 * 길이 갈리는 순간에 어떤 그림을 그릴지 한 곳에서 정한다(안경 `HudView`·정책 테스트 공용).
 *
 * 단순 선 2개가 아니라 안경 단색 `#00FF66`에서 1초 만에 읽히는 도형으로 그리기 위해
 * 갈림길 종류([LaneForkKind])와 강조할 방향([sideFor]: −1 왼쪽 · +1 오른쪽 · 0 직진)을 함께 돌려준다.
 *
 * 안드로이드에 의존하지 않는다.
 */
enum class LaneForkKind {
    /** 갈림길 없음 */
    NONE,
    /** 일반 교차로 — 차선별 화살표 열(차선 강조 채움) */
    INTERSECTION,
    /** 고속도로 진입(램프 합류) — 램프가 본선으로 합류하는 도형 */
    HIGHWAY_ENTER,
    /** v0.82 (#9 HIGHWAY-CAUTION-GUARD-01): 고속도로 진입 **주의** — 경로는 일반도로(옆길), 옆에 램프가 있는 비교 도식 */
    HIGHWAY_CAUTION,
    /** 고속도로 출구(진출) — 본선에서 램프로 갈라지는 도형 */
    HIGHWAY_EXIT,
    /** 지하차도 진입 — 지면 아래로 내려가는 입구 도형 */
    UNDERPASS,
    /** v0.69 (7): 지하차도 옆길(지상 측도) — 지하차도 옆 지상 도로로 진행 */
    UNDERPASS_SIDE,
    /** 터널 진입 — 아치 포털 도형 */
    TUNNEL,
    /** 합류(merge) — 좌/우 차로가 합쳐지는 도형 */
    MERGE,
    /** 고가도로 진입 — 본선 위로 올라가는 도형 */
    OVERPASS,
    /** v0.69 (4): 고가도로 옆길(지상 측도) — 고가 상판을 두고 지상으로 진행 */
    OVERPASS_SIDE
}

object LaneForkPolicy {

    /** 갈림길 종류 판정 — 우선순위: 출구 > 진입 > 지하차도/터널 > 합류 > 고가 > 교차로. */
    fun kindFor(
        maneuver: String? = null,
        underpass: String? = null,
        highwayEntry: String? = null,
        structureKind: String? = null,
        highwayGuideKind: String? = null,
        hasLaneTurns: Boolean = false
    ): LaneForkKind {
        val guide = highwayGuideKind?.trim()?.lowercase().orEmpty()
        val entry = highwayEntry?.trim()?.lowercase().orEmpty()
        val under = underpass?.trim()?.lowercase().orEmpty()
        val structure = structureKind?.trim()?.lowercase().orEmpty()
        val m = maneuver?.trim()?.lowercase().orEmpty()

        if (guide == "exit" || structure == "exit") return LaneForkKind.HIGHWAY_EXIT
        if (guide == "enter" || entry == "enter") return LaneForkKind.HIGHWAY_ENTER
        // v0.82 (#9): 경로는 일반도로(옆길)인데 옆에 램프가 있으면 진입(합류) 그림이 아니라 주의 전용 비교 도식
        if (entry == "caution") return LaneForkKind.HIGHWAY_CAUTION
        if (structure == "tunnel") return LaneForkKind.TUNNEL
        if (under == "enter") return LaneForkKind.UNDERPASS
        if (under == "side" || under == "side_left") return LaneForkKind.UNDERPASS_SIDE
        if (structure == "merge" || m.contains("merge")) return LaneForkKind.MERGE
        if (structure == "overpass_side") return LaneForkKind.OVERPASS_SIDE
        if (structure == "overpass") return LaneForkKind.OVERPASS
        if (hasLaneTurns || isTurnManeuver(m)) return LaneForkKind.INTERSECTION
        return LaneForkKind.NONE
    }

    /** 이 종류가 교차로 차선 열이 아니라 전용 갈림길 그림을 쓰는가. */
    fun usesDedicatedGraphic(kind: LaneForkKind): Boolean =
        kind == LaneForkKind.HIGHWAY_ENTER || kind == LaneForkKind.HIGHWAY_CAUTION || kind == LaneForkKind.HIGHWAY_EXIT ||
            kind == LaneForkKind.UNDERPASS || kind == LaneForkKind.UNDERPASS_SIDE ||
            kind == LaneForkKind.TUNNEL || kind == LaneForkKind.MERGE ||
            kind == LaneForkKind.OVERPASS || kind == LaneForkKind.OVERPASS_SIDE

    /** 강조할 방향 — −1 왼쪽 · +1 오른쪽 · 0 직진 */
    fun sideFor(maneuver: String?, highwayEntry: String? = null, underpass: String? = null): Int {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.contains("left") || m.contains("좌회전")) return -1
        if (m.contains("right") || m.contains("우회전")) return 1
        val under = underpass?.trim()?.lowercase().orEmpty()
        if (under == "side_left") return -1
        if (under == "side") return 1
        return 0
    }

    private fun isTurnManeuver(m: String): Boolean {
        if (m.isEmpty()) return false
        if (m.contains("straight") || m.contains("arrive") || m.contains("depart") || m.contains("start")) return false
        val norm = m.replace('-', '_').replace(' ', '_')
        return m.contains("left") || m.contains("right") || norm.contains("uturn") || norm.contains("u_turn") || m.contains("u turn") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("fork") || m.contains("ramp") || m.contains("keep")
    }
}
