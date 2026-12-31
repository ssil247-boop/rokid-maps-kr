package com.rokid.hud.shared.guide

/**
 * v0.82 (CONFUSING-FORK-NATIONWIDE-DIAGRAM-01): **헷갈리는 연속 진입로·고위험 분기 감지** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-26 17:48): `"길안내시 헷갈릴수 있는도로 올림픽대로 진입과 연이은 자동차전용도로가
 * 1m남짓 연속 진입로가 있어 헷갈리는 도로는 그림으로 명확히 표시하여 헷갈리지 않게 하는 등 전국에 이런식 도로...
 * 지하차도 진입로, 대교진입로, 고가차도 등 명확히 그림으로 안내 및 주의표시할것"`.
 *
 * 합법 공개 데이터(경로 스텝·OSM `motorway_link`·`bridge`·`tunnel`·`layer`·`oneway`)로만 판단하는
 * **일반화된 기하학 탐지 규칙**이다 — 특정 지명 하드코딩 없음.
 *
 * 감지 조건:
 *  - 400m 안 이어지는 회전이 [MAX_GAP_M](150m) 안으로 **연달아** 있거나(연속 진입·분기),
 *  - 고속도로·자동차전용도로·지하차도·고가·대교 진입 구간에 150m 안 분기가 겹칠 때.
 *  ⇒ 종류([ConfusingFork.kind])로 나눠 단색 `#00FF66` 전용 비교 도식(`첫째 통과 → 둘째 우측 진입` + `잘못 진입 주의`)을 띄운다.
 */
object ConfusingForkPolicy {

    const val KIND_HIGHWAY_CHAIN = "HIGHWAY_CHAIN"
    const val KIND_UNDERPASS = "UNDERPASS"
    const val KIND_OVERPASS = "OVERPASS"
    const val KIND_BRIDGE = "BRIDGE"
    const val KIND_CONSECUTIVE = "CONSECUTIVE"

    /** 연속 분기로 보는 최대 간격(m) */
    const val MAX_GAP_M = 150.0
    const val MIN_GAP_M = 5.0
    /**
     * v0.92 (#2 CONFUSING-ROAD-STACKED-SIGN-AND-VOICE-01): **2단 `이어서` 표지·연속 음성 안내 전용 간격 상한(m)**.
     * 기존 연속 분기 도식([MAX_GAP_M] 150m)은 그대로 두고, 표지·음성의 `이어서 ○○` 예고만 300m 까지 확대한다(오탐 방지 분리).
     */
    const val CHAIN_MAX_GAP_M = 300.0
    /** 주의 문구 */
    const val CAUTION_TEXT = "잘못 진입 주의"

    data class ConfusingFork(
        val kind: String,
        /** 지금 진출 방향 — `left` | `right` | `""`(직진·구조물 진입) */
        val firstSide: String,
        /** 이어지는 분기 방향 — `left` | `right` */
        val secondSide: String,
        /** 이어지는 분기까지 간격(m) */
        val gapM: Int
    ) {
        /** 도식 표시 문구 — 예: `첫째 통과 → 둘째 우측 진입`. */
        val label: String get() = ConfusingForkPolicy.label(firstSide, secondSide)
    }

    /**
     * maneuver 문자열 → `left` | `right` (알 수 없으면 빈 문자열).
     * v0.89 (#6 FORK-SIDE-FROM-INSTRUCTION-01): `ramp`/`fork`/`exit`/`merge` 는 안내문(`오른쪽 …`)에서 좌우를 판독한다.
     */
    fun sideOf(maneuver: String?, instruction: String? = null): String {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        when {
            m.contains("left") || m.contains("좌회전") || m.contains("좌측") -> return "left"
            m.contains("right") || m.contains("우회전") || m.contains("우측") -> return "right"
        }
        val forkLike = m.contains("ramp") || m.contains("fork") || m.contains("exit") || m.contains("merge") || m.isEmpty()
        if (!forkLike) return ""
        return DoubleJctPolicy.sideFromText(instruction)
    }

    fun sideWord(side: String): String = when (side) {
        "left" -> "좌측"
        "right" -> "우측"
        else -> "직진"
    }

    /** 도식 문구 — `첫째 통과 → 둘째 우측 진입` / `첫째 좌측 → 둘째 우측`. */
    fun label(firstSide: String, secondSide: String): String =
        if (firstSide.isEmpty()) "첫째 통과 → 둘째 ${sideWord(secondSide)} 진입"
        else "첫째 ${sideWord(firstSide)} → 둘째 ${sideWord(secondSide)}"

    /**
     * 헷갈리는 연속 분기를 감지한다. 해당 없으면 null.
     *
     * @param highway 고속도로·자동차전용도로 문맥인가
     * @param structureKind 구조물 종류(`overpass`·`overpass_side`·`bridge`·`tunnel`·`exit`·`merge`)
     * @param underpass 지하차도 상태(`enter`·`side`·`side_left`)
     * @param highwayEntry 고속도로 진입 상태(`enter`·`caution`)
     * @param instruction 지금 안내문
     * @param firstManeuver 지금 안내 방향(회전)
     * @param secondManeuver 이어지는 회전 방향
     * @param gapM 이어지는 회전까지 간격(m) — 모르면 -1
     */
    fun detect(
        highway: Boolean,
        structureKind: String?,
        underpass: String?,
        highwayEntry: String?,
        instruction: String?,
        firstManeuver: String?,
        secondManeuver: String?,
        gapM: Double,
        /** v0.89 (#6): 이어지는 분기의 안내문 — `ramp/fork` 좌우 판독용 */
        secondInstruction: String? = null,
        /** v0.89 (#6): 고속도로 안내 좌/우(`left`|`right`) — 판독 보강 */
        highwaySide: String = ""
    ): ConfusingFork? {
        if (!gapM.isFinite() || gapM < MIN_GAP_M || gapM > MAX_GAP_M) return null
        val m2 = secondManeuver?.trim().orEmpty().lowercase()
        if (m2.isEmpty()) return null
        if (m2.contains("arrive") || m2.contains("depart") || m2.contains("start")) return null
        val second = sideOf(m2, secondInstruction).ifEmpty {
            when (highwaySide.trim().lowercase()) { "left" -> "left"; "right" -> "right"; else -> "" }
        }
        val straightSecond = m2 == "straight" || m2 == "continue" || m2.contains("continue")
        // v0.83 (CONFUSING-FORK-STRAIGHT-01): 두 번째 분기가 '직진(본선 vs 측도/옆길)'인 경우도 포함한다 —
        //   안내문에 분기·측도·옆길·본선·우회 문자열이 있을 때만(일반 교차로 직진 오탐 방지).
        val instrText = instruction.orEmpty()
        val straightFork = second.isEmpty() && straightSecond &&
            listOf("측도", "옆길", "옆도로", "본선", "우회", "진입", "분기", "갈림", "구도로").any { instrText.contains(it) }
        if (second.isEmpty() && !straightFork) return null
        val st = structureKind?.trim()?.lowercase().orEmpty()
        val under = underpass?.trim()?.lowercase().orEmpty()
        val entry = highwayEntry?.trim()?.lowercase().orEmpty()
        val first = sideOf(firstManeuver, instruction)
        val bridgeWord = RoadStructureIconPolicy.kindOf(structureKind, underpass, instruction, null) == RoadStructureIconPolicy.BRIDGE
        val kind = when {
            under == "enter" || under == "side" || under == "side_left" -> KIND_UNDERPASS
            st == "overpass" || st == "overpass_side" -> KIND_OVERPASS
            bridgeWord -> KIND_BRIDGE
            highway || entry == "enter" || entry == "caution" || st == "exit" || st == "merge" || st == "tunnel" -> KIND_HIGHWAY_CHAIN
            // 완전한 연속 회전(두 번 다 좌우 회전)과 직진 분기(본선 vs 측도/옆길) — 직진 뒤 일반 회전은 제외
            first.isNotEmpty() -> KIND_CONSECUTIVE
            straightFork -> KIND_CONSECUTIVE
            else -> return null
        }
        return ConfusingFork(kind = kind, firstSide = first, secondSide = second, gapM = kotlin.math.round(gapM).toInt().coerceAtLeast(0))
    }

    /** 도식 종류 라벨 — `지하차도 분기` · `고가 분기` · `대교 진입` · `고속 연속 분기` · `연속 분기`. */
    fun kindLabel(kind: String): String = when (kind) {
        KIND_HIGHWAY_CHAIN -> "고속 연속 분기"
        KIND_UNDERPASS -> "지하차도 분기"
        KIND_OVERPASS -> "고가 분기"
        KIND_BRIDGE -> "대교 진입"
        else -> "연속 분기"
    }

    // ── v0.92 (#2): `이어서 ○○` 2단 표지·연속 음성 예고 ──────────────────────────

    /** 2단 `이어서` 표지·연속 음성 예고를 띄우는 간격인가 — [MIN_GAP_M] .. [CHAIN_MAX_GAP_M]. */
    fun isChainGap(gapM: Double): Boolean =
        gapM.isFinite() && gapM >= MIN_GAP_M && gapM <= CHAIN_MAX_GAP_M

    /**
     * 다음 기동의 짧은 이름 — `좌회전`·`우회전`·`유턴`·`직진`·`회전교차로`·`진출`·`합류`·`진입`.
     * 방향을 알 수 없거나 도착·출발이면 빈 문자열(지어내지 않는다).
     */
    fun nextActionWord(maneuver: String?, instruction: String? = null): String {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.isEmpty()) return ""
        if (m.contains("arrive") || m.contains("depart") || m.contains("start")) return ""
        if (m.contains("roundabout") || m.contains("rotary")) return "회전교차로"
        if (m.contains("uturn") || m.contains("u_turn") || m.contains("u turn") || m.contains("reverse")) return "유턴"
        if (m.contains("sharp_left") || m.contains("sharp left")) return "급좌회전"
        if (m.contains("sharp_right") || m.contains("sharp right")) return "급우회전"
        if (m.contains("left")) return "좌회전"
        if (m.contains("right")) return "우회전"
        if (m.contains("straight") || m.contains("continue")) return "직진"
        if (m.contains("merge")) return "합류"
        if (m.contains("exit")) return "진출"
        if (m.contains("ramp") || m.contains("fork")) {
            return when (sideOf(m, instruction)) {
                "left" -> "좌측 진출"
                "right" -> "우측 진출"
                else -> "진입"
            }
        }
        return ""
    }

    /** 2단 표지용 `이어서 좌회전` — 다음 기동을 알 수 없으면 빈 문자열. */
    fun chainNextLabel(maneuver: String?, instruction: String? = null): String {
        val w = nextActionWord(maneuver, instruction)
        return if (w.isEmpty()) "" else "이어서 $w"
    }
}
