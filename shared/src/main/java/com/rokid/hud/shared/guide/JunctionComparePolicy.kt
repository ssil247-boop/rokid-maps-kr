package com.rokid.hud.shared.guide

/**
 * v0.78 (v0.78-JUNCTION-COMPARE-01): **안경 HUD 교차로 비교 도식 정책** — 순수 계산(공용).
 *
 * 차선 공개 자료(`lanePublic`)가 없어도 읽히는 단색 `#00FF66` 도식 종류를 정한다.
 *  - `UNDERPASS_SPLIT`: 지하차도 vs 지상 옆길 나란히 비교 — `지하차도 진입 금지 · 우측 옆길`
 *  - `OVERPASS_SPLIT`: 고가 위 vs 지상 아래 갈림 — `고가 진입` / `고가 옆길(지상)`
 *  - `Y_FORK`: 시골길·산길 Y자 갈림 — 강조 갈래 + 흐린 다른 갈래
 *  - `FIVE_WAY`: 다지(5거리) 대각선 교차로 — 실제 방향 팔(10시/12시/2시/3시)과 내 회전 팔 강조
 */
object JunctionComparePolicy {

    const val KIND_UNDERPASS_SPLIT = "UNDERPASS_SPLIT"
    const val KIND_OVERPASS_SPLIT = "OVERPASS_SPLIT"
    const val KIND_Y_FORK = "Y_FORK"
    const val KIND_FIVE_WAY = "FIVE_WAY"

    private val FIVE_WAY_WORDS = listOf("오거리", "5거리", "다섯거리", "5지", "오지", "5-way", "5way", "다지")
    private val Y_FORK_WORDS = listOf("갈림", "분기", "갈래")

    /** 도식 종류 판정. 해당 없으면 빈 문자열. */
    fun kindOf(
        underpass: String?,
        structureKind: String?,
        maneuver: String?,
        instruction: String?,
        highwayGuideKind: String? = null
    ): String {
        val under = underpass?.trim()?.lowercase().orEmpty()
        val structure = structureKind?.trim()?.lowercase().orEmpty()
        val m = maneuver?.trim()?.lowercase().orEmpty()
        val t = instruction?.trim().orEmpty()
        if (under == "side") return KIND_UNDERPASS_SPLIT
        if (under == "side_left") return KIND_UNDERPASS_SPLIT
        if (structure == "overpass" || structure == "overpass_side") return KIND_OVERPASS_SPLIT
        // 고속도로 진출·합류·터널은 전용 고속도로 그림이 우선한다.
        if (!highwayGuideKind.isNullOrBlank()) return ""
        if (structure == "exit" || structure == "merge" || structure == "tunnel") return ""
        if (FIVE_WAY_WORDS.any { t.contains(it) } || m.contains("five") || m.contains("5way")) return KIND_FIVE_WAY
        if (m.contains("fork") || m.contains("keep") || m.contains("bear") || Y_FORK_WORDS.any { t.contains(it) }) {
            return KIND_Y_FORK
        }
        return ""
    }

    /** 지하차도 vs 지상 옆길 비교 라벨 — 예: `지하차도 진입 금지 · 우측 옆길`. */
    fun underpassCompareLabel(underpass: String?): String {
        val side = if (underpass?.trim()?.lowercase() == "side_left") "좌측 옆길" else "우측 옆길"
        return "지하차도 진입 금지 · $side"
    }

    /** 지상 옆길 쪽(우리 경로)이 오른쪽인가 — `side_left` 면 왼쪽. */
    fun underpassSideIsLeft(underpass: String?): Boolean = underpass?.trim()?.lowercase() == "side_left"

    /** 고가 비교 라벨 — 우리 경로에 따라 `고가 진입` 또는 `고가 옆길(지상)`. */
    fun overpassCompareLabel(structureKind: String?): String =
        if (structureKind?.trim()?.lowercase() == "overpass_side") "고가 옆길(지상)" else "고가 진입"

    /** 고가 위·아래 도식에서 강조할 쪽 — `top`(고가 위) | `ground`(지상). */
    fun overpassHighlight(structureKind: String?): String =
        if (structureKind?.trim()?.lowercase() == "overpass_side") "ground" else "top"

    /**
     * v0.82 (#14): 고가 비교 도식에서 **강조(우리 경로) 쪽을 왼쪽에 그릴지** — 좌회전·좌측 안내면 왼쪽,
     * 그 밖(우회전·우측·모름)은 오른쪽. 도식 좌우를 안내 방향과 맞춘다.
     */
    fun overpassHighlightLeft(maneuver: String?, instruction: String?): Boolean {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        val t = instruction?.trim().orEmpty()
        if (m.contains("left") || t.contains("왼쪽") || t.contains("좌측") || t.contains("좌회전")) return true
        return false
    }

    /** Y자 갈림 강조 갈래 — `left` | `right`. 알 수 없으면 빈 문자열(양쪽 다 흐리게 그린다). */
    fun yForkSide(maneuver: String?, instruction: String?): String {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        val t = instruction?.trim().orEmpty()
        when {
            m.contains("left") || m.contains("keep left") || m.contains("bear left") -> return "left"
            m.contains("right") || m.contains("keep right") || m.contains("bear right") -> return "right"
        }
        val left = t.contains("왼쪽") || t.contains("좌회전") || t.contains("좌측") || t.contains("left", true)
        val right = t.contains("오른쪽") || t.contains("우회전") || t.contains("우측") || t.contains("right", true)
        return when {
            left && !right -> "left"
            right && !left -> "right"
            else -> ""
        }
    }

    /** Y자 갈림 주의 라벨 — `Y자 갈림길 · 좁은길 주의`. */
    fun yForkLabel(maneuver: String?, instruction: String?): String {
        val side = yForkSide(maneuver, instruction)
        return when (side) {
            "left" -> "Y자 갈림 · 왼쪽"
            "right" -> "Y자 갈림 · 오른쪽"
            else -> "Y자 갈림길"
        }
    }

    /** 5거리 방향 팔 하나. */
    data class FiveWayArm(
        val key: String,
        /** 화면 시계 방향 이름 — `10시` · `12시` · `2시` · `3시` */
        val clockLabel: String,
        /** 북(12시) 기준 시계 방향 각도(도) — 10시 = -60, 12시 = 0, 2시 = +60, 3시 = +90 */
        val degFromNorth: Float
    )

    /** 5거리 목적지 방향 팔 4개 — 진입(아래, 180°)을 뺀 나머지. */
    fun fiveWayArms(): List<FiveWayArm> = listOf(
        FiveWayArm("left", "10시", -60f),
        FiveWayArm("straight", "12시", 0f),
        FiveWayArm("right", "2시", 60f),
        FiveWayArm("far_right", "3시", 90f)
    )

    /** 내 회전(maneuver·안내문)에 해당하는 5거리 팔 인덱스 — 없으면 -1. */
    fun fiveWayHighlightIndex(maneuver: String?, instruction: String?): Int {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        // v0.82 (#13): 대각선(slight_right)은 2시(오른쪽, 2)가 아니라 3시(far_right, 3) 팔을 강조한다
        when {
            m.contains("left") || m.contains("좌회전") -> return 0
            m.contains("slight_right") || m.contains("대각선") || m.contains("diagonal") -> return 3
            m.contains("right") || m.contains("우회전") -> return 2
            m.contains("straight") || m.contains("직진") -> return 1
        }
        val t = instruction?.trim().orEmpty()
        return when {
            t.contains("대각선") -> 3
            t.contains("왼쪽") || t.contains("좌회전") -> 0
            t.contains("오른쪽") || t.contains("우회전") -> 2
            t.contains("직진") -> 1
            else -> -1
        }
    }

    /** 5거리 도식 라벨 — `5거리 · 10시 방향`. 강조 팔이 없으면 `5거리 교차로`. */
    fun fiveWayLabel(maneuver: String?, instruction: String?): String {
        val i = fiveWayHighlightIndex(maneuver, instruction)
        val arms = fiveWayArms()
        return if (i in arms.indices) "5거리 · ${arms[i].clockLabel} 방향" else "5거리 교차로"
    }
}
