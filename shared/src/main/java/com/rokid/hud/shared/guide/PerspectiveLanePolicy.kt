package com.rokid.hud.shared.guide

/**
 * v0.93 (#2 `BOTTOM-ONLY-PERSPECTIVE-LANE-01`) — **상단 정면 시야 100% 순검정 유지 · 하단 영역 전용
 * 원근 3차선 유도 리본 모드**의 자동 전환/복귀 규칙·방향 SSOT·차로 화살표를 정하는 순수 정책.
 *
 * 발니님 안전 원칙(2026-12-31 20:36): *"상단까지 표시하면 운전방해돼."*
 * 확정 규칙(2026-12-31 21:00): 평상시 기존 심플한 `하단 3분할` 유지 →
 * 고속도로 진출(IC/JC)·헷갈리는 다차로 분기 진입 시에만 자동 전환 →
 * 구간을 통과하면(폰이 해당 안내 필드를 지우면) 자동으로 `하단 3분할` 복귀.
 * (v0.94 2027-01-01: 고가도로·지하차도·고속도로 **진입**은 [RightPovPolicy] 우측 칸 전용 POV 도식으로 옮겼다.)
 * `⚙️ 설정` 스위치로 `자동 전환(기본)` / `항상 3분할` 선택.
 *
 * **단일 방향 SSOT**: 우측 반전 표지판 카드 화살표 · 중앙 원근 유도 리본(휘는 쪽) · 1~3차로 화살표가
 * 모두 이 정책의 `side`/`arrowCode` 하나에서 나온다(불일치 금지).
 *
 * **노면 목적지 글자**: 무료 API 가 차로별 목적지 문구를 실제로 제공할 때만 표시한다(추정 금지).
 *
 * 안드로이드에 의존하지 않는다.
 */
object PerspectiveLanePolicy {

    const val LANES = 3
    const val MODE_AUTO = "auto"
    const val MODE_ALWAYS_TRIPLE = "always_triple"
    const val SETTING_AUTO_DEFAULT = true

    fun settingMode(auto: Boolean): String = if (auto) MODE_AUTO else MODE_ALWAYS_TRIPLE

    /**
     * 자동 전환 트리거 — 고속도로 진출(IC/JC · OUT)과 구조물 진출·합류,
     * 그리고 헷갈리는 다차로 분기에서만 참. 폰이 해당 상태를 지우면 자동으로 거짓이 되어 3분할로 복귀한다.
     *
     * v0.94 (2027-01-01): **고가도로 진입 · 지하차도 진입 · 고속도로 진입은 더 이상 이 전체 원근 3차선 모드로
     * 전환하지 않는다** — 그 구간들은 [RightPovPolicy] 의 **우측 칸 전용 운전석 시점(POV) 도식 모드**가 맡는다
     * (발니님 최종 선택: 하단 3분할 유지 · 우측 칸만 POV 도식으로 전환).
     */
    fun autoTrigger(
        highwayGuideKind: String? = null,
        highwayEntry: String? = null,
        underpass: String? = null,
        structureKind: String? = null,
        lanePublic: Boolean = false,
        laneTurns: String? = null,
        maneuver: String? = null,
        distToNextStep: Double = -1.0,
        speedKmh: Double = Double.NaN,
        nextTurnCaution: Boolean = false
    ): Boolean {
        val g = highwayGuideKind?.trim()?.lowercase().orEmpty()
        val s = structureKind?.trim()?.lowercase().orEmpty()
        // v0.94: 고속 진입(enter)은 우측 칸 POV(#3)가 맡는다 — highwayEntry(진입)도 여기서 제외한다.
        if (g == "exit" || g == "ic" || g == "jc") return true
        // v0.94: 지하차도(underpass)·고가도로(structureKind overpass/overpass_side)도 우측 칸 POV(#1·#2)로 이동.
        if (s == "exit" || s == "merge") return true
        val turning = turningManeuver(maneuver)
        val near = distToNextStep >= 0.0 && distToNextStep <= TurnTimingPolicy.laneRangeM(speedKmh)
        // v0.95 (#5 SHORT-TURN-LANE-HIGHLIGHT-01): 공개 차선 자료가 없는 교차로라도 우회전·좌회전 임박이면
        //   짧은 차선 + 회전 차선·화살표 강조 모드를 켠다.
        // v0.96 (#2 `v0.96-TURN-LANE-CURVED-SHORT-RIBBON-01`): `lanePublic` 여부와 무관하게 회전 임박이면
        //   compact 회전 차선 모드를 켠다 — OSM turn:lanes 가 있는 일반 좌/우/유턴 교차로에서도 짧은 진입 스트립 +
        //   교차로 도식 + 굵은 곡선 화살표가 나와야 한다(예전에는 nextTurnCaution && 권장≥2 일 때만 켜졌다).
        if (turning && near) return true
        if (lanePublic && !laneTurns.isNullOrBlank()) {
            val codes = LaneGuidePolicy.parse(laneTurns)
            if (codes.size >= 2 && codes.count { LaneGuidePolicy.isRecommended(it) } >= 2) {
                // 헷갈리는 다차로 분기(폰이 주의요망 = nextTurnCaution 으로 표시한 구간)에서도 자동 전환한다.
                if (nextTurnCaution && turning && near) return true
            }
        }
        return false
    }

    private fun turningManeuver(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return false
        if (m.isEmpty()) return false
        if (m.contains("straight") || m.contains("arrive") || m.contains("depart") || m.contains("start")) return false
        val code = LaneGuidePolicy.turnCode(maneuver)
        if (code == "L" || code == "R" || code == "U") return true
        return m.contains("ramp") || m.contains("fork") || m.contains("merge") || m.contains("keep")
    }

    /** 설정(auto/항상 3분할)과 트리거를 함께 본 최종 판정 — 설정이 OFF(항상 3분할)면 절대 켜지지 않는다 */
    fun modeActive(settingAuto: Boolean, trigger: Boolean): Boolean = settingAuto && trigger

    /** 기동 방향 좌우 SSOT — −1 왼쪽 · 0 직진 · +1 오른쪽 */
    fun maneuverSide(maneuver: String?): Int {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return 0
        if (m.contains("uturn") || m.contains("u turn")) return 0
        if (m.contains("left")) return -1
        if (m.contains("right")) return 1
        return 0
    }

    /** 기동의 차선 화살표 코드 — `L`/`R`/`U`/`S` (직진·램프·분기는 `S`) */
    fun maneuverArrowCode(maneuver: String?): String {
        val c = LaneGuidePolicy.turnCode(maneuver ?: "")
        return when (c) {
            "L", "R", "U" -> c
            else -> "S"
        }
    }

    data class LaneSpec(
        /** 밝게 채운 추천 차로 리본 인덱스(0..2) */
        val ribbonIndex: Int,
        /** 리본이 휘는 좌우 — −1 왼쪽 · 0 직진 · +1 오른쪽 (표지판 카드 화살표와 같은 SSOT) */
        val side: Int,
        /** 추천 차로 화살표 코드(`L`/`R`/`U`/`S`) */
        val arrowCode: String,
        /** 1~3차로 화살표 코드 3개 — 빈 문자열이면 그 차로에 화살표를 그리지 않는다 */
        val laneArrows: List<String>,
        /** 노면 목적지 문구 3개 — 무료 API 가 실제 제공할 때만 채워진다(없으면 빈 문자열) */
        val laneDestinations: List<String>,
        /** v0.95 (#5): 회전(좌/우) 임박 차선 강조 모드 — 차선을 짧게 압축하고 회전 차선만 진하게 그린다 */
        val compact: Boolean = false
    ) {
        /** 표지판 카드 화살표(같은 SSOT `arrowCode` 를 drawManeuverArrow 기동 표기로) */
        val cardManeuver: String
            get() = when (arrowCode) {
                "L" -> "left"
                "R" -> "right"
                "U" -> "uturn"
                else -> "straight"
            }
    }

    /**
     * 원근 3차선 스펙 만들기.
     *  - 공개 차선 자료가 정확히 3칸이면 그 칸의 강조(권장) 차선을 리본으로, 나머지 칸은 실제 방향 화살표.
     *  - 차선 수가 3이 아니거나 자료가 없으면 방향 SSOT(좌→1차로·우→3차로·직진→2차로)로 리본을 정하고
     *    나머지 차로는 흐린 직진 화살표(추정 차선 정보를 지어내지 않는다).
     * @param laneDestinations 차로별 목적지 문구(`|` 구분) — 폰이 실제 API 값일 때만 보낸다.
     */
    fun buildLaneSpec(
        lanePublic: Boolean,
        laneTurns: String? = null,
        maneuver: String? = null,
        laneDestinations: String? = null
    ): LaneSpec {
        val side = maneuverSide(maneuver)
        val arrowCode = maneuverArrowCode(maneuver)
        val codes = if (lanePublic) LaneGuidePolicy.parse(laneTurns) else emptyList()
        var ribbon = when {
            arrowCode == "U" -> 0
            side < 0 -> 0
            side > 0 -> LANES - 1
            else -> 1
        }
        // v0.95 (#5): 자료가 없을 때 직진("S") 3칸을 지어내지 않는다 — 강조할 회전 차선 한 칸만 화살표를 채운다
        val arrows = MutableList(LANES) { "" }
        if (codes.size == LANES) {
            val emph = LaneGuidePolicy.emphasizeCells(codes, maneuver)
            val reco = emph.indexOfFirst { LaneGuidePolicy.isRecommended(it) }
            if (reco >= 0) ribbon = reco
            for (i in 0 until LANES) {
                val chars = LaneGuidePolicy.cellChars(codes[i])
                arrows[i] = when {
                    i == ribbon -> arrowCode
                    chars.isEmpty() -> ""
                    chars.contains("S") -> "S"
                    else -> chars.first()
                }
            }
        } else if (lanePublic && codes.size >= 2) {
            val emph = LaneGuidePolicy.emphasizeCells(codes, maneuver)
            val nums = emph.mapIndexedNotNull { i, c -> if (LaneGuidePolicy.isRecommended(c)) i else null }
            if (nums.isNotEmpty()) {
                val avg = nums.average()
                ribbon = ((avg + 0.5) / codes.size * LANES).toInt().coerceIn(0, LANES - 1)
            }
        }
        arrows[ribbon] = arrowCode
        // v0.96 (#2): 유턴(U)도 compact 회전 차선 모드에 포함한다
        val compact = arrowCode == "L" || arrowCode == "R" || arrowCode == "U"
        return LaneSpec(ribbon, side, arrowCode, arrows.toList(), parseDestinations(laneDestinations), compact)
    }

    /** 차로별 목적지 문구(`미아사거리|월곡동|양로`) → 3칸. 없으면 모두 빈 문자열(지어내지 않는다). */
    fun parseDestinations(encoded: String?): List<String> {
        val raw = encoded?.trim().orEmpty()
        if (raw.isEmpty()) return List(LANES) { "" }
        val parts = raw.split('|').map { it.trim() }
        return List(LANES) { i -> parts.getOrElse(i) { "" } }
    }
}
