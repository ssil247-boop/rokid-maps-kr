package com.rokid.hud.shared.guide

import kotlin.math.roundToInt

/**
 * v0.94 (#1~#4) — **우측 칸 전용 운전석 시점(POV) 도식 모드**의 단일 출처(SSOT).
 *
 * 발니님 최종 선택(2027-01-01 08:18): **우측 칸 전용 (하단 3분할 유지 · 좌측 속도/ETA + 중앙 미니 화살표 고정)**
 *  - 평상시: 원래 `하단 3분할` 일반 안내 화면 그대로.
 *  - 고가도로 진입 · 지하차도 진입 · 고속도로 진입 · 고속도로 출구 직후 연속 회전 구간에서만
 *    **우측 칸**이 운전석 시점(POV) 도식 + 시설 이름(탄력 글씨 크기)으로 전환된다.
 *  - 구간을 통과하면(폰이 해당 상태 필드를 지우면) 자동으로 원래 `하단 3분할` 일반 안내 화면으로 복귀한다.
 *
 * 원칙
 *  - 모든 방향(좌/우)은 이 정책 하나(SSOT)에서 나온다: 우측 칸 도식의 휘는 쪽 = `side` / `turnSide`.
 *  - 시설 이름·출구명·방면명·거리는 **폰이 실제 데이터를 보냈을 때만** 채운다(추정 금지). 없으면 빈 문자열.
 *  - 상단 정면 시야는 건드리지 않는다(순검정 유지) — 도식·글자 모두 하단 3분할 띠 안 우측 칸에만 그린다.
 *  - #4 의 표출 거리는 기존 [TurnTimingPolicy] 속도 탄력 거리를 그대로 연결한다(빠를수록 일찍 켜진다).
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트로 검증한다.
 */
object RightPovPolicy {

    /** #1 고가도로 진입 — 교각 위로 올라가는 고가 Deck + 곡선 진입 화살표 */
    const val KIND_OVERPASS = "overpass"
    /** #2 지하차도 진입 — 정면 터널 아치 + 굵은 ↑ + 오른쪽 옆길 평행 외곽선 2줄만 */
    const val KIND_UNDERPASS = "underpass"
    /** #3 고속도로 진입 — 직진 본선(흐림) + 밝은 램프 곡선 화살표 + 미니 표지판 IN */
    const val KIND_HWY_ENTRY = "hwy_entry"
    /** #4 고속도로 출구 직후 연속 회전 — 2줄 텍스트 + 흐린 본선/고어 + 굵은 출구→연속회전 곡선 화살표 */
    const val KIND_EXIT_CHAIN = "exit_chain"

    /** #4 출구 직후 `곧이어` 연속 회전으로 보는 다음 회전 최대 간격(m) — 기존 연속 회전 표지 상한과 동일 */
    const val CHAIN_NEXT_MAX_M = 300

    /** #4 속도 탄력 표출 거리 기준(m) — 고속 직전 안내 기본거리(TTC 13초와 함께 증가) */
    const val CHAIN_BASE_RANGE_M = TurnTimingPolicy.HIGHWAY_AT_TURN_M

    /** 고속도로 이름으로 인정하는 접미(도로명 폴백용) */
    private val HIGHWAY_SUFFIXES = listOf("고속도로", "고속화도로", "도시고속도로", "자동차전용도로")
    private val IC_JC_NAME = Regex("^[가-힣A-Za-z0-9]+ ?(IC|JC)$")
    private val IC_NAME_IN_TEXT = Regex("([가-힣A-Za-z0-9]+)\\s?(?:하이패스)?\\s?(IC|JC)")

    data class Pov(
        val kind: String,
        /** 램프·출구가 갈라지는 쪽: −1 왼쪽 · 0 중앙(고가·지하) · +1 오른쪽 — 도식·화살표 방향 SSOT */
        val side: Int,
        /** #4 연속 회전의 다음 기동 방향: −1 좌회전 · +1 우회전 · 0 없음 */
        val turnSide: Int,
        /** 시설 이름 — 고가도로 이름 · 지하차도 이름 · 고속도로 이름 (실데이터 없으면 빈 문자열) */
        val name: String,
        /** #4 출구명 — 예: `부평IC` (실데이터 없으면 빈 문자열) */
        val exitName: String,
        /** #4 방면명 — 예: `부평방면` (실데이터 없으면 빈 문자열) */
        val directionName: String,
        /** 남은 거리(m). 모르면 −1(거리 글자를 그리지 않는다) */
        val distM: Int
    ) {
        val active: Boolean get() = kind.isNotEmpty()
        val showsName: Boolean get() = name.isNotBlank()
        val showsExit: Boolean get() = exitName.isNotBlank()
        val showsDirection: Boolean get() = directionName.isNotBlank()
        val showsDist: Boolean get() = distM >= 0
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

    /** 다음 회전 방향(−1 좌 · +1 우) — 좌/우회전만 인정한다(유턴·직진은 연속 회전 도식 대상 아님) */
    fun turnSideOf(nextTurnManeuver: String?): Int = when (maneuverSide(nextTurnManeuver)) {
        -1 -> -1
        1 -> 1
        else -> 0
    }

    /** 고가도로 이름 — 실제 `structureName` 이 있을 때만. `고가` 가 없으면 `…고가도로` 로 붙인다. */
    fun overpassName(structureName: String?): String {
        val n = structureName?.trim().orEmpty()
        if (n.isEmpty()) return ""
        return if (n.contains("고가")) n else "${n}고가도로"
    }

    /** 지하차도 이름 — 실제 `underpassName` 이 있을 때만. `지하차도` 가 없으면 붙인다. */
    fun underpassDisplayName(underpassName: String?): String {
        val n = underpassName?.trim().orEmpty()
        if (n.isEmpty()) return ""
        return if (n.contains("지하차도")) n else "${n}지하차도"
    }

    /**
     * 고속도로 이름 — `highwayGuide` 한 줄(폰 `hudText`)의 앞부분 `{이름} 진입` 에서만 뽑는다.
     * 예: `경인고속도로 진입 · 일산·판교 방향` → `경인고속도로`. 일반 문구(`고속도로 진입`)면 빈 문자열(추정 금지).
     */
    fun highwayNameFromGuide(highwayGuide: String?): String {
        val t = highwayGuide?.trim().orEmpty()
        if (t.isEmpty()) return ""
        val head = t.split("·").firstOrNull()?.trim().orEmpty()
        if (!head.endsWith("진입")) return ""
        val n = head.removeSuffix("진입").trim()
        if (n.isEmpty()) return ""
        if (n == "고속도로" || n == "도시고속도로" || n == "자동차전용도로" || n == "고속화도로") return ""
        return n
    }

    /** 도로명 폴백 — 고속도로 접미가 붙은 실제 도로명일 때만 이름으로 쓴다. */
    fun highwayNameFromRoad(roadName: String?): String {
        val n = roadName?.trim().orEmpty()
        if (n.isEmpty()) return ""
        return if (HIGHWAY_SUFFIXES.any { n.contains(it) }) n else ""
    }

    /**
     * #4 출구명 — 안내문의 IC/JC 이름(`DoubleJctPolicy.exitLabel`)을 먼저 쓰고,
     * 없으면 `highwayGuide`(`부평IC 출구` · `부평IC`)에서만 뽑는다. 없으면 빈 문자열.
     */
    fun exitNameFrom(instruction: String?, highwayGuide: String?): String {
        val fromInstr = DoubleJctPolicy.exitLabel(instruction)
        if (fromInstr.isNotBlank() && !fromInstr.endsWith("번 출구")) return fromInstr
        val g = highwayGuide?.trim().orEmpty()
        if (g.isEmpty()) return ""
        for (suffix in listOf(" 출구", " 분기", " 요금소")) {
            if (g.endsWith(suffix)) {
                val n = g.removeSuffix(suffix).trim()
                if (n.isNotEmpty() && n != "고속도로" && n != "분기") return n
            }
        }
        if (IC_JC_NAME.matches(g)) return g.replace(" ", "")
        IC_NAME_IN_TEXT.find(g)?.let { return it.groupValues[1] + it.groupValues[2] }
        return ""
    }

    /**
     * #4 방면명 — 다음 회전 안내문(`nextTurnInstruction`)에서만 뽑는다(`TurnDirectionLabelPolicy.label`).
     * 예: `좌회전 — 부평방면` → `부평방면`. 없으면 빈 문자열(지어내지 않는다).
     */
    fun directionNameFrom(nextTurnInstruction: String?): String {
        val t = nextTurnInstruction?.trim().orEmpty()
        if (t.isEmpty()) return ""
        val lbl = TurnDirectionLabelPolicy.label(t)
        if (lbl.isBlank()) return ""
        return if (lbl.endsWith(" 방면")) lbl.removeSuffix(" 방면").trimEnd() + "방면" else lbl
    }

    /** #4 속도 탄력 표출 거리(m) — 기존 [TurnTimingPolicy.advanceRangeM] (TTC 13초·기본 150m·상한 1km). */
    fun exitChainRangeM(speedKmh: Double): Double {
        val v = ElasticDisplayPolicy.effectiveSpeedKmh(speedKmh)
        return TurnTimingPolicy.advanceRangeM(CHAIN_BASE_RANGE_M, v)
    }

    /** #4 표출 게이트 — 출구까지 남은 거리가 속도 탄력 거리 안인가. 빠를수록 더 일찍 켜진다. */
    fun exitChainVisible(distM: Double, speedKmh: Double): Boolean {
        if (!distM.isFinite() || distM < 0.0) return false
        return ElasticDisplayPolicy.predictedDistM(distM, speedKmh) <= exitChainRangeM(speedKmh)
    }

    private fun distOf(distToNextStep: Double): Int =
        if (distToNextStep.isFinite() && distToNextStep >= 0.0) distToNextStep.roundToInt() else -1

    /**
     * 지금 우측 칸을 POV 도식으로 바꿔야 하는지 — 없으면 null(평상시 하단 3분할 일반 안내 유지).
     * 우선순위: 지하차도 진입 > 고가도로 진입 > 고속도로 진입 > 고속도로 출구 직후 연속 회전.
     *
     * @param highwayGuideKind 폰의 고속도로 안내 종류(`enter`·`exit`·`ic`·`jc`·`direction`…)
     * @param highwayGuide 폰의 고속도로 안내 한 줄(`경인고속도로 진입 · 일산 방향`, `부평IC 출구`)
     * @param highwayEntry 지하차도·고속 진입 상태(`enter`·`caution`) — `caution` 은 POV 대상 아님
     * @param highwayGuideSide 출구·램프 좌우(`left`·`right`)
     * @param nextTurnManeuver 다다음/다음 회전 방향 — #4 연속 회전 판정
     * @param nextTurnDistM 다음 회전까지 거리(m) — #4 `곧이어`(0..300m) 판정
     * @param distToNextStep 지금 안내 기동까지 남은 거리(m)
     * @param speedKmh 현재 속도(km/h) — #4 속도 탄력 표출 거리
     */
    fun resolve(
        highwayGuideKind: String? = null,
        highwayGuide: String? = null,
        highwayGuideSide: String? = null,
        highwayEntry: String? = null,
        underpass: String? = null,
        underpassName: String? = null,
        structureKind: String? = null,
        structureName: String? = null,
        instruction: String? = null,
        maneuver: String? = null,
        roadName: String? = null,
        nextTurnManeuver: String? = null,
        nextTurnInstruction: String? = null,
        nextTurnDistM: Int = -1,
        distToNextStep: Double = -1.0,
        speedKmh: Double = Double.NaN
    ): Pov? {
        val guide = highwayGuideKind?.trim()?.lowercase().orEmpty()
        val entry = highwayEntry?.trim()?.lowercase().orEmpty()
        val under = underpass?.trim()?.lowercase().orEmpty()
        val st = structureKind?.trim()?.lowercase().orEmpty()
        val dist = distOf(distToNextStep)

        // #2 지하차도 진입
        if (under == "enter" || under == "underpass") {
            return Pov(KIND_UNDERPASS, 0, 0, underpassDisplayName(underpassName), "", "", dist)
        }
        // #1 고가도로 진입
        if (st == "overpass") {
            return Pov(KIND_OVERPASS, 0, 0, overpassName(structureName), "", "", dist)
        }
        // #3 고속도로 진입 — `caution`(일반도로 옆 램프 주의)은 제외
        if (entry != "caution" && (guide == "enter" || entry == "enter")) {
            val s = sideOrDefault(highwayGuideSide, maneuver, 1)
            val nm = highwayNameFromGuide(highwayGuide).ifBlank { highwayNameFromRoad(roadName) }
            return Pov(KIND_HWY_ENTRY, s, 0, nm, "", "", dist)
        }
        // #4 고속도로 출구 직후 연속 회전 — 출구 상태 + 곧이어(≤300m) 좌/우회전 + 속도 탄력 거리 안
        val isExit = guide == "exit" || guide == "ic" || guide == "jc" || st == "exit"
        if (isExit) {
            val ts = turnSideOf(nextTurnManeuver)
            if (ts != 0 && nextTurnDistM in 0..CHAIN_NEXT_MAX_M && exitChainVisible(distToNextStep, speedKmh)) {
                val s = sideOrDefault(highwayGuideSide, maneuver, 1)
                return Pov(
                    kind = KIND_EXIT_CHAIN,
                    side = s,
                    turnSide = ts,
                    name = "",
                    exitName = exitNameFrom(instruction, highwayGuide),
                    directionName = directionNameFrom(nextTurnInstruction),
                    distM = dist
                )
            }
        }
        return null
    }

    /** 거리 글자 — `300m` · `1.2km`. 모르면 빈 문자열. */
    fun distanceLabel(distM: Int): String = when {
        distM < 0 -> ""
        distM >= 1000 -> String.format(java.util.Locale.US, "%.1fkm", distM / 1000.0)
        else -> "${distM}m"
    }

    /** #4 첫 줄 문구 — `부평IC 300m` (출구명·거리 중 아는 값만). 둘 다 없으면 빈 문자열. */
    fun exitLine(exitName: String, distM: Int): String {
        val d = distanceLabel(distM)
        val n = exitName.trim()
        return listOf(n, d).filter { it.isNotEmpty() }.joinToString(" ")
    }
}
