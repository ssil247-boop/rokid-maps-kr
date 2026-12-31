package com.rokid.hud.shared.guide

/**
 * v0.93 (#1 `HWY-TMAP-SIGNBOARD-SCHEMATIC-01`) — 고속도로 진입·진출(IC/JC)·분기·합류와
 * 지하차도·고가도로(진입/옆길) 메인 도식을 **TMAP식 굵은 분기·합류 도식 + 반전 배지**로 통일하는 단일 출처(SSOT).
 *
 * 발니님 요청(2026-12-31 20:05): *"고속도로 진입안내를 단순화살표로 안내하면 가시성이 떨어져 / 사진처럼 가능?"*
 * 확정 지시(2026-12-31 21:41): *"X안 표시는 지우고 파란색 표시처럼하라구 멍청아. 여기까지 반영해서 예정된 새벽 펌업루틴 진행"*
 *
 *  - 메인 기동 칸의 단순 `↑` 대신 **굵고 큰 분기·합류 도식**(비선택 직진 본선은 흐리게 + 타는 램프/본선은 밝고 두껍게).
 *  - 반전 배지(속 채운 밝은 박스 + 검정 글자): `IN`(진입) · `OUT`(진출) · `합류` · `지하` · `옆길` · `고가` · `아래길`.
 *    Rokid 단색 녹색 마이크로LED 특성상 컬러 대신 밝기·반전 면 대비로 구분한다.
 *  - 방향(좌/우)은 [Schematic.side] 하나로 고정해 우측 표지판 카드 화살표·원근 유도 리본과
 *    항상 같은 방향(SSOT)을 쓰게 한다.
 *  - 도로 위험(결빙 등)·TG 배지도 **폰이 실제 데이터를 보냈을 때만** 표시한다(추정 금지).
 *  - 지하차도 진입의 비선택 지상 옆길은 **화살표·라벨·가운데 점선 없이 외곽선 2줄만** 표시한다(발니님 손그림 확정).
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트로 검증한다.
 */
object HighwaySchematicPolicy {

    const val KIND_HWY_ENTER = "hwy_enter"
    const val KIND_HWY_EXIT = "hwy_exit"
    const val KIND_HWY_MERGE = "hwy_merge"
    const val KIND_UNDERPASS_IN = "underpass_in"
    const val KIND_UNDERPASS_SIDE = "underpass_side"
    const val KIND_OVERPASS_IN = "overpass_in"
    const val KIND_OVERPASS_SIDE = "overpass_side"

    const val BADGE_IN = "IN"
    const val BADGE_OUT = "OUT"
    const val BADGE_MERGE = "합류"
    const val BADGE_UNDERPASS = "지하"
    const val BADGE_SIDE = "옆길"
    const val BADGE_OVERPASS = "고가"
    const val BADGE_BELOW = "아래길"

    /** 굵은 도식 선 두께(px, 480×640 기준 50px 높이 칸에서) — 기존 단순 화살표(4.2f)보다 굵게 */
    const val STROKE_SOLID = 7.4f
    const val STROKE_RAMP = 7.8f
    const val STROKE_DIM = 2.8f
    const val STROKE_DIVIDER = 1.8f
    const val ARROWHEAD = 13.5f
    /** 메인 칸에 큰 도식이 올라가면 위쪽 중복 미니 그림은 숨긴다 */
    const val HIDE_UPPER_GRAPHIC = true

    /** 지하차도 진입 시 비선택 지상 옆길 표시 규칙(발니님 손그림 확정) — 외곽선 2줄만, 나머지 금지 */
    const val UNDERPASS_ENTRY_SIDE_LINES = 2
    const val UNDERPASS_ENTRY_SIDE_SHOWS_ARROW = false
    const val UNDERPASS_ENTRY_SIDE_SHOWS_LABEL = false
    const val UNDERPASS_ENTRY_SIDE_SHOWS_CENTER_DASH = false

    data class Schematic(
        val kind: String,
        val badge: String,
        /** -1 왼쪽 · 0 가운데(직진) · +1 오른쪽 — 표지판·리본·도식 공용 방향 SSOT */
        val side: Int,
        /** 위쪽(직진) 기준 화살표 회전각(도). 오른쪽이 +, 왼쪽이 − */
        val arrowAngleDeg: Float,
        /** 이 도식이 표지판 카드 화살표·원근 리본과 공유하는 기동 표기 */
        val arrowManeuver: String
    ) {
        val active: Boolean get() = kind.isNotEmpty()
        val isHighway: Boolean get() = kind == KIND_HWY_ENTER || kind == KIND_HWY_EXIT || kind == KIND_HWY_MERGE
        val isUnderpass: Boolean get() = kind == KIND_UNDERPASS_IN || kind == KIND_UNDERPASS_SIDE
        val isOverpass: Boolean get() = kind == KIND_OVERPASS_IN || kind == KIND_OVERPASS_SIDE
        /** 표지판 카드 왼쪽 글리프도 같은 초소형 굵은 도식으로 통일한다 */
        val usesCardGlyph: Boolean get() = active
    }

    private fun sideOf(raw: String?): Int = when (raw?.trim()?.lowercase()) {
        "left", "left_turn", "좌", "왼쪽", "side_left" -> -1
        "right", "right_turn", "우", "오른쪽", "side" -> 1
        else -> 0
    }

    private fun maneuverSide(maneuver: String?): Int {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return 0
        if (m.contains("uturn") || m.contains("u turn")) return 0
        if (m.contains("left")) return -1
        if (m.contains("right")) return 1
        return 0
    }

    private fun sideOrDefault(highwayGuideSide: String?, maneuver: String?, default: Int): Int {
        val g = sideOf(highwayGuideSide)
        if (g != 0) return g
        val m = maneuverSide(maneuver)
        return if (m != 0) m else default
    }

    /**
     * 지금 상태에서 그릴 TMAP식 도식을 고른다 — 없으면 null(일반 교차로는 기존 단순 회전 화살표 유지).
     * 우선순위: 지하차도 옆길/진입 > 고가 옆길/진입 > 고속 진입(IN) > 고속 진출·IC/JC(OUT) > 합류.
     * `highwayEntry == "caution"`(일반도로 옆 고속 램프 주의)은 기존 비교 도식을 유지하도록 null 을 돌려준다.
     */
    fun resolve(
        highwayGuideKind: String? = null,
        highwayEntry: String? = null,
        highwayGuideSide: String? = null,
        underpass: String? = null,
        structureKind: String? = null,
        maneuver: String? = null
    ): Schematic? {
        val guide = highwayGuideKind?.trim()?.lowercase().orEmpty()
        val entry = highwayEntry?.trim()?.lowercase().orEmpty()
        val under = underpass?.trim()?.lowercase().orEmpty()
        val st = structureKind?.trim()?.lowercase().orEmpty()

        if (under == "side" || under == "side_left") {
            val s = if (under == "side_left") -1 else 1
            return Schematic(KIND_UNDERPASS_SIDE, BADGE_SIDE, s, 35f * s, if (s < 0) "left" else "right")
        }
        if (under == "enter" || under == "underpass") {
            return Schematic(KIND_UNDERPASS_IN, BADGE_UNDERPASS, 0, 0f, "straight")
        }
        if (st == "overpass_side") {
            return Schematic(KIND_OVERPASS_SIDE, BADGE_BELOW, 0, 0f, "straight")
        }
        if (st == "overpass") {
            return Schematic(KIND_OVERPASS_IN, BADGE_OVERPASS, 0, 0f, "straight")
        }
        if (entry == "caution") return null
        if (guide == "enter" || entry == "enter") {
            val s = sideOrDefault(highwayGuideSide, maneuver, 1)
            return Schematic(KIND_HWY_ENTER, BADGE_IN, s, 34f * s, if (s < 0) "left" else "right")
        }
        if (guide == "exit" || guide == "ic" || guide == "jc" || st == "exit") {
            val s = sideOrDefault(highwayGuideSide, maneuver, 1)
            return Schematic(KIND_HWY_EXIT, BADGE_OUT, s, 42f * s, if (s < 0) "left" else "right")
        }
        if (st == "merge" || maneuver?.lowercase()?.contains("merge") == true) {
            val s = sideOrDefault(highwayGuideSide, maneuver, 1)
            return Schematic(KIND_HWY_MERGE, BADGE_MERGE, s, 24f * s, if (s < 0) "left" else "right")
        }
        return null
    }

    /** 도로 위험·주의(결빙 등) — 폰이 실제 데이터를 보낸 것만 표시한다(추정 금지). */
    data class Hazard(val kind: String, val text: String, val distM: Int)

    fun hazard(
        roadSignKind: String? = null, roadSignText: String? = null, roadSignDistM: Int = -1,
        cautionKind: String? = null, cautionText: String? = null, cautionDistM: Int = -1
    ): Hazard? {
        val rk = roadSignKind?.trim().orEmpty()
        val rt = roadSignText?.trim().orEmpty()
        if (rk.isNotEmpty() && rt.isNotEmpty() && roadSignDistM >= 0) return Hazard(rk, rt, roadSignDistM)
        val ck = cautionKind?.trim().orEmpty()
        val ct = cautionText?.trim().orEmpty()
        if (ck.isNotEmpty() && ct.isNotEmpty() && cautionDistM >= 0) return Hazard(ck, ct, cautionDistM)
        return null
    }

    /** 박스 안에 가운데 정렬할 남은 거리 숫자 — `326m` */
    fun hazardDistanceLabel(distM: Int): String = if (distM < 0) "" else "${distM}m"

    /** TG(요금소) 보조 배지 — 실제 다음 톨게이트 거리가 있을 때만(없으면 빈 문자열) */
    fun tgBadge(tollDistM: Int): String = if (tollDistM in 0..9999) "TG ${tollDistM}m" else ""
}
