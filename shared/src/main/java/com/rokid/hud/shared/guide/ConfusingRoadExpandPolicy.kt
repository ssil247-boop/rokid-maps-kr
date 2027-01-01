package com.rokid.hud.shared.guide

import kotlin.math.roundToInt

/**
 * v0.98 (#4 `v0.98-CONFUSING-ROAD-MID-HUD-EXPAND-01`) — **헷갈리는 구간 중앙 확장 도식 정책(SSOT)**.
 *
 * 발니님 지시(2027-01-01 23:45~23:48): 평소 하단 3분할을 유지하다가, **헷갈리는 구간에만**
 * 하단 3분할 위쪽 **화면 중앙선(y≈50%)부터 하단 띠 위까지** 단색 녹색 벡터 원근 도식을 확장해 보여 주고,
 * 구간을 통과하면 즉시 하단 3분할로 자동 복귀한다.
 *
 * 안전 원칙
 *  - 상단 `0% ~ 48%` 픽셀은 항상 `#000000` 순검정 — 확장 레이어는 `y ≥ 50%` 에서만 그린다.
 *  - 가로형(480×380, 하단 띠가 50%에서 시작)은 확장할 공간이 없어 확장하지 않는다.
 *  - 거리·이름·방향은 폰이 실제 데이터를 보냈을 때만 표시한다(추정 생성 금지).
 *  - 확장 대상: ① 터널 진입 ② IC/JC 분기·출구 ③ 지하차도 옆길 ④ 고가 아래길 ⑤ 출구 직후 연속 회전.
 *  - 속도 탄력 거리([TurnTimingPolicy.advanceRangeM]) 안에서만 켜진다.
 */
object ConfusingRoadExpandPolicy {

    const val KIND_TUNNEL = "tunnel"
    const val KIND_IC_FORK = "ic_fork"
    const val KIND_UNDERPASS_SIDE = "underpass_side"
    const val KIND_OVERPASS_BELOW = "overpass_below"
    const val KIND_EXIT_CHAIN = "exit_chain"

    /** 확장 레이어가 시작할 수 있는 가장 위 비율 — 상단 48% 는 순검정 유지 */
    const val TOP_FRACTION = 0.50f
    /** 상단 순검정 보장 비율 */
    const val PURE_BLACK_TOP_FRACTION = 0.48f
    /** 확장 레이어가 차지하는 최대 아래 비율(하단 띠 위까지) */
    const val MAX_BOTTOM_FRACTION = 0.72f

    const val TUNNEL_RANGE_M = 300.0
    const val IC_FORK_RANGE_M = 500.0

    data class Expand(
        val kind: String,
        /** 갈라지는 쪽: −1 왼쪽 · 0 중앙 · +1 오른쪽 */
        val side: Int,
        /** 출구 직후 연속 회전의 다음 회전 방향: −1 좌 · +1 우 · 0 없음 */
        val turnSide: Int,
        /** 시설 이름 — 터널명 · 지하차도명 · 고가도로명 · 고속도로명 */
        val name: String,
        /** IC/JC 출구명 */
        val exitName: String,
        /** 다음 회전 방면명 */
        val directionName: String,
        /** 남은 거리(m). 모르면 −1 */
        val distM: Int
    ) {
        val showsName: Boolean get() = name.isNotBlank()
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

    private fun distOf(distToNextStep: Double): Int =
        if (distToNextStep.isFinite() && distToNextStep >= 0.0) distToNextStep.roundToInt() else -1

    /**
     * 확장 가능한 화면인가 — 세로형처럼 하단 띠 위에 최소 [minHeightPx] 이상 공간이 있어야 한다.
     * 480×640: 0.50h = 320, 띠 위 426.7 → 106px 확보. 480×380(가로형): 띠 위 190 = 0.50h → 불가.
     */
    fun canExpand(w: Float, h: Float, bandTop: Float): Boolean {
        val top = h * TOP_FRACTION
        val pureBlack = h * PURE_BLACK_TOP_FRACTION
        return top + 1f >= pureBlack && bandTop - top >= 40f
    }

    /** 확장 레이어가 그려지는 사각형 (left, top, right, bottom) — y ≥ 0.50h, 하단 띠 위에서 끝난다. */
    fun midRect(w: Float, h: Float, bandTop: Float): FloatArray {
        val top = h * TOP_FRACTION
        val bottom = bandTop.coerceAtMost(h * MAX_BOTTOM_FRACTION + 0.001f * h).coerceAtLeast(top)
        return floatArrayOf(0f, top, w, bottom)
    }

    /**
     * 지금 헷갈리는 구간 중앙 확장을 켜야 하는지 — 없으면 null(평상시 하단 3분할).
     * 우선순위는 [RightPovPolicy.PRIORITY] 와 같은 계열: 지하차도 옆길 > 고가 아래길 > 터널 > IC/JC 분기 > 출구 연속 회전.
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
        speedKmh: Double = Double.NaN,
        exitStepPassed: Boolean = false
    ): Expand? {
        val guide = highwayGuideKind?.trim()?.lowercase().orEmpty()
        val entry = highwayEntry?.trim()?.lowercase().orEmpty()
        val under = underpass?.trim()?.lowercase().orEmpty()
        val st = structureKind?.trim()?.lowercase().orEmpty()
        val dist = distOf(distToNextStep)
        val d = if (dist >= 0) dist.toDouble() else Double.NaN
        if (d.isNaN()) return null

        // ① 지하차도 옆길
        if (under == "side" || under == "side_left") {
            val s = if (under == "side_left") -1 else 1
            if (d <= TurnTimingPolicy.advanceRangeM(TUNNEL_RANGE_M, speedKmh)) {
                return Expand(
                    KIND_UNDERPASS_SIDE, s, 0, RightPovPolicy.underpassDisplayName(underpassName), "", "", dist
                )
            }
        }
        // ② 고가 아래길
        if (st == "overpass_side") {
            if (d <= TurnTimingPolicy.advanceRangeM(TUNNEL_RANGE_M, speedKmh)) {
                return Expand(KIND_OVERPASS_BELOW, 0, 0, RightPovPolicy.overpassName(structureName), "", "", dist)
            }
        }
        // ③ 터널 진입 — 실제 구조물 종류가 tunnel 일 때만(이름 없으면 이름 생략)
        if (st == "tunnel") {
            if (d <= TurnTimingPolicy.advanceRangeM(TUNNEL_RANGE_M, speedKmh)) {
                val nm = structureName?.trim().orEmpty()
                return Expand(KIND_TUNNEL, 0, 0, nm, "", "", dist)
            }
        }
        // ④ IC/JC 분기·출구 — 고속도로 안내 종류(ic/jc/exit) 또는 highwayGuide 에 IC/JC 출구명이 있을 때
        val isFork = guide == "ic" || guide == "jc" || guide == "exit" || st == "exit"
        if (isFork && !exitStepPassed) {
            val exitName = RightPovPolicy.exitNameFrom(instruction, highwayGuide)
            if (exitName.isNotBlank() && d <= TurnTimingPolicy.advanceRangeM(IC_FORK_RANGE_M, speedKmh)) {
                val s = sideOf(highwayGuideSide).let { if (it != 0) it else maneuverSide(maneuver).let { m -> if (m != 0) m else 1 } }
                // 출구 직후 연속 회전이 있으면 exit_chain 확장이 우선(더 헷갈리는 구간)
                val ts = RightPovPolicy.turnSideOf(nextTurnManeuver)
                if (ts != 0 && nextTurnDistM in 0..RightPovPolicy.CHAIN_NEXT_MAX_M && RightPovPolicy.exitChainVisible(d, speedKmh)) {
                    val dirName = RightPovPolicy.directionNameFrom(nextTurnInstruction)
                    return Expand(KIND_EXIT_CHAIN, s, ts, "", exitName, dirName, dist)
                }
                return Expand(KIND_IC_FORK, s, 0, "", exitName, "", dist)
            }
        }
        // ⑤ 출구 직후 연속 회전(고속도로 출구 상태 + 곧이어 좌/우회전)
        if (isFork && !exitStepPassed) {
            val ts = RightPovPolicy.turnSideOf(nextTurnManeuver)
            if (ts != 0 && nextTurnDistM in 0..RightPovPolicy.CHAIN_NEXT_MAX_M && RightPovPolicy.exitChainVisible(d, speedKmh)) {
                val exitName = RightPovPolicy.exitNameFrom(instruction, highwayGuide)
                val s = sideOf(highwayGuideSide).let { if (it != 0) it else maneuverSide(maneuver).let { m -> if (m != 0) m else 1 } }
                return Expand(
                    KIND_EXIT_CHAIN, s, ts, "", exitName, RightPovPolicy.directionNameFrom(nextTurnInstruction), dist
                )
            }
        }
        return null
    }

    /** 거리 라벨 — `300m` · `1.2km`. 모르면 빈 문자열. */
    fun distanceLabel(distM: Int): String = RightPovPolicy.distanceLabel(distM)
}
