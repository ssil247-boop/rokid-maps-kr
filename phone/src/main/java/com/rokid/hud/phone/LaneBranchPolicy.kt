package com.rokid.hud.phone

import com.rokid.hud.shared.guide.LaneGuidePolicy

/**
 * v5.0: **2.5D 차선 분기 다이어그램** 정책(폰 화면 `navOverlay`).
 *
 * OSM `lanes`/`turn:lanes`(라우팅 스텝의 차선 → [LaneGuidePolicy.laneCells] 로 만든 `L,R,-,-` 코드)과
 * 경로 스텝의 분기·회전 정보를 합쳐, **IC/JC·주요 교차로·진출입로 접근 시(400m 이내)**
 * 폰 화면에 경량 2.5D 원근 차선 분기 그림 카드를 띄울 모델을 만든다.
 *
 * - 진행할 차로(활성 칸)를 강조하고, 분기 방향(좌·우·직진·유턴)과 방면 라벨을 함께 준다.
 * - 안경은 사양 보호를 위해 기존 v4.3 카메라 차선 정렬 AR + 우측 미니맵을 그대로 쓴다(이 그림은 폰 전용).
 * - 무거운 3D 엔진 없이 [LaneBranchDiagramView] 가 Canvas 로 직접 그린다.
 *
 * 안드로이드에 의존하지 않는다 — JVM 단위 테스트(`V50LaneBranchTest`).
 */
data class LaneBranchLane(
    /** 차선 칸 코드 — `L`·`R`·`U`·`S` 또는 복합 `SR`, `-`(직진 불가) … */
    val code: String,
    /** 이번 회전에 쓸 수 있는(진행할) 차선인가 — 강조 표시 */
    val active: Boolean
)

data class LaneBranchModel(
    val visible: Boolean,
    /** 카드 상단 방면 라벨 — 예: `만수사거리 우회전`, `서인천IC 진출` */
    val label: String = "",
    /** 회전 방향 키 — `left` | `right` | `uturn` | `straight` */
    val maneuver: String = "straight",
    val lanes: List<LaneBranchLane> = emptyList(),
    /** 강조할 차로 인덱스(0부터) — 없으면 빈 목록 */
    val highlight: List<Int> = emptyList(),
    /** 다음 지점까지 남은 거리(m) */
    val distM: Int = -1,
    /** IC/JC·진출입로 같은 분기(램프)인가 */
    val junction: Boolean = false,
    /** 분기 방향 — `left` | `right` | `straight` (그림에서 옆으로 갈라지는 쪽) */
    val branchSide: String = "straight"
) {
    companion object {
        val HIDDEN = LaneBranchModel(visible = false)
    }
}

object LaneBranchPolicy {

    /** 이 거리 안에서만 2.5D 분기 그림을 띄운다(m). */
    const val SHOW_RANGE_M = 400.0

    /** 기본 차선 수(차선 정보가 없을 때) — v0.70 (LA-05): 안경 기본 4칸과 통일 */
    const val DEFAULT_LANES = 4

    private val JUNCTION_TOKENS = listOf(
        "ic", "jc", "나들목", "분기점", "진출입로", "진출로", "진출", "합류", "램프", "인터체인지"
    )
    private val INTERSECTION_TOKENS = listOf(
        "교차로", "사거리", "삼거리", "오거리", "육거리", "회전교차로", "로터리", "앞에서", "방면"
    )

    /** 안내 문구가 IC/JC·진출입로인가. */
    fun isJunction(instruction: String?): Boolean {
        val s = instruction?.lowercase().orEmpty()
        if (s.isBlank()) return false
        return JUNCTION_TOKENS.any { s.contains(it) }
    }

    /** 안내 문구가 주요 교차로인가. */
    fun isIntersection(instruction: String?): Boolean {
        val s = instruction?.lowercase().orEmpty()
        if (s.isBlank()) return false
        return INTERSECTION_TOKENS.any { s.contains(it) }
    }

    /** 회전 계열 방향인가(좌·우·유턴·약/급회전 등). */
    fun isTurnManeuver(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.isEmpty()) return false
        if (m.contains("arrive") || m.contains("depart")) return false
        // v0.70 (LA-13): roundabout 도 회전 계열로 인식한다
        return m.contains("left") || m.contains("right") || m.contains("uturn") || m.contains("u_turn") ||
            m.contains("u turn") || m.contains("ramp") || m.contains("fork") || m.contains("merge") ||
            m.contains("exit") || m.contains("roundabout") || m.contains("rotary")
    }

    /** 분기 방향 — 좌/우/유턴/직진. IC/JC의 `진출`은 문구의 좌우 표현을 따른다. */
    fun branchDirection(maneuver: String?, instruction: String?): String {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        val ins = instruction?.lowercase().orEmpty()
        return when {
            m.contains("uturn") || m.contains("u_turn") || m.contains("u turn") -> "uturn"
            m.contains("left") -> "left"
            m.contains("right") -> "right"
            ins.contains("좌회전") || ins.contains("왼쪽") -> "left"
            ins.contains("우회전") || ins.contains("오른쪽") -> "right"
            ins.contains("유턴") -> "uturn"
            else -> "straight"
        }
    }

    /**
     * 2.5D 분기 그림 모델 만들기.
     *
     * @param distToNextStepM 다음 안내 지점까지 거리(m) — 0..400 일 때만 보인다.
     * @param maneuver 스텝의 회전 방향
     * @param instruction 안내 문구(방면 라벨·IC/JC 판정)
     * @param laneTurns `L,L,-,-` 같은 차선 칸 코드(없으면 기본 차선으로 그림)
     */
    fun build(
        distToNextStepM: Double,
        maneuver: String?,
        instruction: String?,
        laneTurns: String?
    ): LaneBranchModel {
        if (distToNextStepM.isNaN() || distToNextStepM < 0.0 || distToNextStepM > SHOW_RANGE_M) {
            return LaneBranchModel.HIDDEN
        }
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.contains("arrive")) return LaneBranchModel.HIDDEN
        val junction = isJunction(instruction)
        val intersection = isIntersection(instruction)
        val turn = isTurnManeuver(maneuver)
        if (!junction && !intersection && !turn) return LaneBranchModel.HIDDEN

        val rawCodes = laneTurns?.split(',')?.map { it.trim().uppercase() }?.filter { it.isNotEmpty() }.orEmpty()
        val cells = if (rawCodes.isNotEmpty()) rawCodes else defaultCodes(maneuver)
        val dir = branchDirection(maneuver, instruction)
        // v0.89 (#1): 칸에는 실제 방향 코드가 실린다 — active = 유효 차선(빈 칸 `-` 아님), highlight = 이번 분기 방향 차선
        val lanes = cells.map { code ->
            LaneBranchLane(code = code, active = LaneGuidePolicy.cellChars(code).isNotEmpty())
        }
        // 이번 회전에 쓸 수 있는(방향이 맞는) 차선만 강조한다 — 예: 우회전이면 `R`/`SR` 차선만.
        val highlight = lanes.indices.filter { laneSupports(cells[it], dir) }.ifEmpty {
            lanes.indices.filter { lanes[it].active }
        }.ifEmpty { listOf(lanes.size / 2) }
        // 유턴·좌회전은 왼쪽, 우회전·진출(우측)은 오른쪽; 직진뿐이면 직진 분기
        val side = when (dir) {
            "left", "uturn" -> "left"
            "right" -> "right"
            else -> if (junction) "right" else "straight"
        }
        val label = buildLabel(instruction, dir)
        return LaneBranchModel(
            visible = true,
            label = label,
            maneuver = dir,
            lanes = lanes,
            highlight = highlight,
            distM = distToNextStepM.toInt().coerceAtLeast(0),
            junction = junction,
            branchSide = side
        )
    }

    /** 차선 칸 코드가 이번 분기 방향을 지원하는가 — `SR` 같은 복합 코드는 둘 다 지원한다. */
    fun laneSupports(code: String, dir: String): Boolean {
        val chars = LaneGuidePolicy.cellChars(code)
        if (chars.isEmpty()) return false
        return when (dir) {
            "left" -> chars.any { it.contains('L') }
            "right" -> chars.any { it.contains('R') }
            "uturn" -> chars.any { it.contains('U') }
            else -> chars.any { it.contains('S') }
        }
    }

    /** 안내 문구에서 방면 라벨을 짧게 — `우회전 — 만수사거리` → `만수사거리 우회전`. */
    fun buildLabel(instruction: String?, dir: String): String {
        val text = instruction?.trim().orEmpty()
        val dirKo = when (dir) {
            "left" -> "좌회전"
            "right" -> "우회전"
            "uturn" -> "유턴"
            else -> ""
        }
        if (text.isEmpty()) return dirKo.ifEmpty { "직진" }
        // `우회전 — 만수사거리` / `만수사거리 우회전` 모두에서 지명만 남긴다.
        val cleaned = text.replace("우회전", "").replace("좌회전", "").replace("유턴", "")
            .replace("—", " ").replace("-", " ").replace("·", " ").replace("  ", " ").trim(',', ' ', '.')
        return when {
            cleaned.isBlank() -> dirKo.ifEmpty { text }
            dirKo.isEmpty() -> cleaned
            else -> "$cleaned $dirKo"
        }
    }

    /** 차선 정보가 없을 때 회전 방향에 맞는 기본 차선 코드 — v0.70 (LA-05): 4칸 통일, 유턴은 `U`. */
    fun defaultCodes(maneuver: String?): List<String> {
        val m = maneuver?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
        return when {
            m.contains("uturn") || m.contains("u_turn") || m.contains("roundabout") || m.contains("rotary") ->
                listOf("U", "-", "-", "-")
            m.contains("left") -> listOf("L", "-", "-", "-")
            m.contains("right") -> listOf("-", "-", "-", "R")
            else -> listOf("S", "S", "S", "S")
        }
    }
}
