package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.LaneInfo

/**
 * v2.28 **좌·우회전 차선 박스** — 회전 안내 때 몇 차선에서 회전할 수 있는지.
 *
 * 사용자 요청(2026-12-18): *"좌우회전시 하단 모드시 좌우회전 표시 옆에 차선 안내박스 표시"*
 *
 * 안경 하단의 좌·우회전 표시(회전 화살표 박스) 옆에 차선 칸을 나란히 그려
 * `[↰][↰][ ][ ]` / `[ ][ ][ ][↱]` 처럼 **어느 차선에서 회전하는지** 한눈에 보이게 한다.
 *
 * 차선 자료가 있으면 그것을 쓰고(OSM `turn:lanes` — [TurnLandmarkClient] 가 회전 지점에서 모은 값),
 * 없으면 **한국 도로 표준 기본값**으로 채운다:
 *  - 좌회전·유턴: 1~2차로(첫 두 칸)
 *  - 우회전: 끝차로(마지막 한 칸)
 *  - 직진·분기: 표시하지 않는다
 *
 * 칸 코드는 한 글자다 — `L` 좌회전, `R` 우회전, `U` 유턴, `S` 직진만, `-` 이번 회전에 쓸 수 없음.
 * 프로토콜에는 `L,L,-,-` 처럼 쉼표로 이어 보낸다(안경이 칸 수만큼 상자를 그린다).
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
object LaneGuidePolicy {

    const val CODE_LEFT = "L"
    const val CODE_RIGHT = "R"
    const val CODE_UTURN = "U"
    const val CODE_STRAIGHT = "S"
    const val CODE_NONE = "-"
    /** v6.8 (C-01): 회전교차로 진입 차선 — 유턴(`U`)이 아니라 진입 차선(직진 가능) 안내. */
    const val CODE_ROUNDABOUT = "C"

    /** 안경에 그릴 수 있는 최대 차선 칸 수 — 하단 회전 박스 옆 폭(480px)에 들어가는 한계 */
    const val MAX_LANES = 5

    /** 차선 자료가 없을 때 가정하는 편도 차선 수(왕복 4차로 도로 기준) */
    const val DEFAULT_LANES = 4

    /** 이 방향 안내에서 차선 박스를 띄우는가 — 좌·우회전과 유턴만. */
    fun showsForManeuver(maneuver: String): Boolean = turnCode(maneuver).isNotEmpty()

    /** 회전교차로 안내인가. */
    fun isRoundaboutManeuver(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return false
        return m.contains("roundabout") || m.contains("rotary") || m.contains("회전교차로")
    }

    /**
     * 방향 표기 → 칸 코드(좌 `L` · 우 `R` · 유턴 `U` · 회전교차로 `C`). 그 밖은 빈 문자열.
     * v6.8 (C-01): 회전교차로를 유턴(`U`)으로 바꾸던 버그 수정 — 진입 차선(`C`)으로 표시한다.
     */
    fun turnCode(maneuver: String): String {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (m.isEmpty()) return ""
        if (m.contains("roundabout") || m.contains("rotary") || m.contains("회전교차로")) return CODE_ROUNDABOUT
        if (m.contains("uturn") || m.contains("u turn")) return CODE_UTURN
        return when {
            m.contains("left") -> CODE_LEFT
            m.contains("right") -> CODE_RIGHT
            else -> ""
        }
    }

    /**
     * v3.6: 명시적인 직진 안내인가(계속 직진·차선 유지·출발·도착 제외).
     * 직진 안내에서도 차선 자료가 있으면 직진 가능 차로를 강조한다.
     */
    fun isStraightManeuver(maneuver: String): Boolean {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (m.isEmpty()) return false
        if (m.contains("arrive") || m.contains("depart") || m.contains("start")) return false
        if (m.contains("continue") || m.contains("keep")) return false
        return m.contains("straight")
    }

    /** v3.6: 복합 칸 코드의 표시 순서 — 직진(`S`) → 좌(`L`) → 우(`R`) → 유턴(`U`). `↑↱` 처럼 직진이 먼저다. */
    private val CELL_ORDER = listOf(CODE_STRAIGHT, CODE_LEFT, CODE_RIGHT, CODE_UTURN)

    /** v3.6: 차선의 허용 방향 목록(`straight`, `slight_left`, `right` …) → 복합 칸 코드(`S`, `SL`, `SR`, `SU` …). */
    fun codeFromDirections(directions: List<String>): String {
        var s = false; var l = false; var r = false; var u = false
        for (raw in directions) {
            val d = raw.trim().lowercase().replace('_', ' ').replace('-', ' ')
            if (d.isEmpty()) continue
            when {
                d.contains("uturn") || d.contains("u turn") || d.contains("reverse") -> u = true
                d.contains("left") -> l = true
                d.contains("right") -> r = true
                d.contains("straight") || d.contains("through") || d == "none" -> s = true
            }
        }
        val sb = StringBuilder()
        if (s) sb.append(CODE_STRAIGHT)
        if (l) sb.append(CODE_LEFT)
        if (r) sb.append(CODE_RIGHT)
        if (u) sb.append(CODE_UTURN)
        return sb.toString()
    }

    /** v3.6: 칸 코드 문자열을 정규화한다 — 소문자·순서 뒤바뀜·모르는 글자를 정리(모르면 `-`). */
    fun normalizeCell(raw: String?): String {
        val v = raw?.trim()?.uppercase().orEmpty()
        if (v.isEmpty() || v == CODE_NONE || v == "NONE") return CODE_NONE
        val sb = StringBuilder()
        for (c in CELL_ORDER) if (v.contains(c)) sb.append(c)
        return if (sb.isEmpty()) CODE_NONE else sb.toString()
    }

    /** v3.6: 복합 칸 코드를 글자 코드 목록으로 — `SR` → `[S, R]`, `-` → `[]`. */
    fun cellChars(code: String?): List<String> {
        val norm = normalizeCell(code)
        if (norm == CODE_NONE) return emptyList()
        return norm.map { it.toString() }
    }

    /**
     * 차선 칸 목록을 만든다.
     *
     * @param maneuver 다음 회전 방향 표기(`left`·`right`·`uturn` …)
     * @param lanes 회전 지점의 차선 정보(진입 차선 순서). 비어 있으면 표준 기본값을 쓴다.
     * @return 칸 코드 목록(`L`·`R`·`U`·`S`·`-`). 표시할 것이 없으면 빈 목록.
     */
    fun laneCells(maneuver: String, lanes: List<LaneInfo>): List<String> = laneCellsWithOffset(maneuver, lanes).cells

    /**
     * v0.82 (#22 LANE-TRIM-OFFSET-FIX-01): 5칸 절단 뒤에도 **원래 차선 번호(offset)** 를 보존한다.
     * 예: 7차선 우회전에서 끝 5칸(`3~7차선`)만 남길 때 offset=2 → 차선 번호는 `4·5`가 아니라 원래 번호 `6·7` 이다.
     */
    data class CellWindow(val cells: List<String>, val offset: Int)

    /**
     * v0.89 (#1 LANE-REAL-ARROW-DIRECTION-01): **실제 차선 방향 그대로** — 추측 기본값 없음.
     *
     * 실제 `turn:lanes`·경로 API `lanes` 가 있을 때만 칸을 만들고, 각 칸은 그 차선의 **원본 방향 코드**
     * (`L`·`R`·`SL`·`SR`·`U`·`S` …)를 그대로 담는다. 추천 차선 여부는 [emphasizedCell] 로 따로 판정하므로
     * 안경은 비추천 차선도 실제 방향 화살표를 흐린 선으로 그린다(직진으로 덮어 그리지 않는다).
     * `directions` 가 빈 칸(자리만 있는 차선)은 `-`. 이번 안내에 쓸 수 있는 차선이 하나도 없으면 빈 목록.
     */
    fun laneCellsExact(maneuver: String, lanes: List<LaneInfo>): CellWindow = laneCellsExactWithOffset(maneuver, lanes)

    fun laneCellsExactWithOffset(maneuver: String, lanes: List<LaneInfo>): CellWindow {
        val straight = isStraightManeuver(maneuver)
        val code = turnCode(maneuver)
        val roundabout = isRoundaboutManeuver(maneuver) || code == CODE_ROUNDABOUT
        if (code.isEmpty() && !straight && !roundabout) return CellWindow(emptyList(), 0)
        if (lanes.isEmpty()) return CellWindow(emptyList(), 0)
        val full = lanes.map { lane -> codeFromDirections(lane.directions) }
        val hasUsable = lanes.indices.any { i ->
            val c = full[i]
            if (c.isEmpty()) return@any false
            when {
                roundabout -> lanes[i].valid
                straight -> lanes[i].valid && c.contains(CODE_STRAIGHT)
                code == CODE_UTURN -> lanes[i].valid && c.contains(CODE_UTURN)
                code == CODE_LEFT -> lanes[i].valid && c.contains(CODE_LEFT)
                code == CODE_RIGHT -> lanes[i].valid && c.contains(CODE_RIGHT)
                else -> false
            }
        }
        if (!hasUsable) return CellWindow(emptyList(), 0)
        // v0.89 (M2): valid=false 차선도 자리와 원본 방향을 보존한다 — 강조 여부로만 구분한다.
        val cells = full.map { if (it.isEmpty()) CODE_NONE else it }
        return windowOf(cells, if (roundabout) CODE_ROUNDABOUT else code)
    }

    fun laneCellsWithOffset(maneuver: String, lanes: List<LaneInfo>): CellWindow {
        val straight = isStraightManeuver(maneuver)
        val code = turnCode(maneuver)
        if (code.isEmpty() && !straight) return CellWindow(emptyList(), 0)
        // v6.8 (C-01): 회전교차로 — 차선 자료가 있으면 각 차선의 허용 방향을 그대로 쓰고,
        //   없으면 전 차선 진입 가능(직진 칸) 기본값을 보여 준다. 유턴 칸을 만들지 않는다.
        if (code == CODE_ROUNDABOUT) {
            if (lanes.isEmpty()) return CellWindow(defaultCells(CODE_ROUNDABOUT), 0)
            val cells = lanes.map { lane -> if (!lane.valid) CODE_NONE else codeFromDirections(lane.directions) }
            return windowOf(if (cells.none { it != CODE_NONE }) defaultCells(CODE_ROUNDABOUT) else cells, CODE_ROUNDABOUT)
        }
        // v0.70 (LA-04): 대각선(slight/sharp)·차선 유지(keep) 안내에서 차선 자료가 없으면
        //   `L,-,-,-` 같은 4칸 기본값을 지어내지 않는다 — 실제 자료가 있을 때만 표시한다.
        val diagonal = maneuver.lowercase().let {
            it.contains("slight") || it.contains("sharp") || it.contains("keep")
        }
        if (lanes.isEmpty()) {
            // v3.6: 직진은 실제 차선 자료가 있을 때만 보여 준다 — 기본값으로 모든 차선을 강조하지 않는다.
            return CellWindow(if (straight || diagonal) emptyList() else defaultCells(code), 0)
        }
        if (straight) {
            // v3.6: 직진 안내 — 직진 가능한 차선을 균형 있게 권장한다.
            // v5.2 (수정 #12): **직진 안내에서는 직진(`S`)만 강조한다.**
            //   예전에는 직진+우회전 겸용 차선(`through;right` → `SR`)을 복합 코드 그대로 돌려줘
            //   작은 차선 정보(안경 3분할 가운데·폰 2.5D 분기)에 **우회전 화살표까지 굵고 밝게** 표시됐다.
            //   직진 중에는 같은 차선의 우회전·좌회전·유턴을 떼어 내 `S` 하나만 남긴다.
            //   (우회전·좌회전 전용 차선은 여전히 `-` 로 권장하지 않는다.)
            val cells = lanes.map { lane ->
                // v0.70 (LA-03): 직진 분기도 다른 분기와 같이 `lane.valid` 를 검사한다 — OSRM 의
                //   `valid=false`(다른 도로 차선)가 직진 차선으로 밝게 강조되던 버그 수정.
                if (!lane.valid) return@map CODE_NONE
                val full = codeFromDirections(lane.directions)
                if (full.contains(CODE_STRAIGHT)) CODE_STRAIGHT else CODE_NONE
            }
            if (cells.none { it != CODE_NONE }) return CellWindow(emptyList(), 0)
            return windowOf(cells, CODE_STRAIGHT)
        }
        val cells = lanes.map { lane ->
            if (!lane.valid) return@map CODE_NONE
            // v3.6: 이번 회전에 쓸 수 있는 차선은 **허용 방향 전체**를 복합 코드로 담는다.
            //       (직진+우회전 겸용 차선이 `R` 하나로 보이던 문제 — `SR` → ↑↱)
            val full = codeFromDirections(lane.directions)
            val usable = when (code) {
                CODE_UTURN -> full.contains(CODE_UTURN)
                CODE_LEFT -> full.contains(CODE_LEFT)
                CODE_RIGHT -> full.contains(CODE_RIGHT)
                else -> false
            }
            if (usable) full else CODE_NONE
        }
        // v0.83 (LANE-DEFAULT-FALLBACK-GUARD-01): OSM 차선 자료는 있으나 이 회전과 맞는 칸이 없을 때
        //   4칸 기본값(`L,-,-,-`)으로 `lanePublic=true` 를 지어내지 않는다.
        if (cells.none { it != CODE_NONE }) return CellWindow(emptyList(), 0)
        return windowOf(cells, code)
    }

    /** v0.82 (#22): 절단된 칸 목록과 함께 앞에서 버려진 칸 수(offset)를 싸으로 돌려준다. */
    private fun windowOf(cells: List<String>, code: String): CellWindow {
        if (cells.size <= MAX_LANES) return CellWindow(cells, 0)
        if (code == CODE_RIGHT) return CellWindow(cells.takeLast(MAX_LANES), cells.size - MAX_LANES)
        if (cells.last() != CODE_NONE) return CellWindow(cells.takeLast(MAX_LANES), cells.size - MAX_LANES)
        return CellWindow(cells.take(MAX_LANES), 0)
    }

    /**
     * 차선 자료가 없을 때의 한국 도로 표준 기본값.
     * v5.7: 좌회전을 `L,L,-,-` 2칸으로 강조하던 고정 가정을 없애고 1칸(`L,-,-,-`)만 강조한다 —
     *   편도 2차선 도로에서도 "2차선도 좌회전"으로 과강조되던 문제를 줄인다.
     *   우회전은 끝차로, 유턴은 첫차로.
     */
    fun defaultCells(code: String): List<String> = when (code) {
        CODE_ROUNDABOUT -> listOf(CODE_STRAIGHT, CODE_STRAIGHT, CODE_STRAIGHT, CODE_STRAIGHT)
        CODE_UTURN -> listOf(CODE_UTURN, CODE_NONE, CODE_NONE, CODE_NONE)
        CODE_LEFT -> listOf(CODE_LEFT, CODE_NONE, CODE_NONE, CODE_NONE)
        CODE_RIGHT -> listOf(CODE_NONE, CODE_NONE, CODE_NONE, CODE_RIGHT)
        else -> emptyList()
    }

    /**
     * 최대 [MAX_LANES] 칸으로 자른다 — 우회전은 끝차로가 보이도록 뒤에서, 좌회전은 앞에서 자른다.
     * v0.70 (LA-07): 6차로 이상 직진에서 **강조 차선이 잘리지 않게** — 마지막 칸이 강조면 뒤에서 자른다.
     * (v0.82 #22: 실제 절단은 [windowOf] 가 offset 과 함께 한다 — 이 함수는 호환용 나부.)
     */
    private fun trim(cells: List<String>, code: String): List<String> = windowOf(cells, code).cells

    /** 프로토콜 문자열(`L,L,-,-`)로 — 안경이 칸 수만큼 상자를 그린다. */
    fun encode(cells: List<String>): String = cells.joinToString(",")

    /** 프로토콜 문자열 → 칸 목록. 모르는 값은 빈 칸으로 본다. */
    fun parse(encoded: String?): List<String> {
        val raw = encoded?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(",").map { c -> normalizeCell(c) }.take(MAX_LANES)
    }

    /** 회전 가능한 칸 수 — 폰 화면·음성 보조 문구에 쓴다. */
    fun usableCount(cells: List<String>): Int = cells.count { it != CODE_NONE }

    /** 회전 가능한 차선 번호(1부터) — `1·2차선` 문구용. v0.82 (#22): [offset] 만큼 앞에서 절단된 원래 번호를 돌려준다. */
    fun usableLaneNumbers(cells: List<String>, offset: Int = 0): List<Int> =
        cells.mapIndexedNotNull { i, c -> if (c != CODE_NONE) i + 1 + offset else null }

    /** 사람이 읽는 문구 — `1·2차선` / `4차선`. 쓸 수 있는 칸이 없으면 빈 문자열. */
    fun label(cells: List<String>, offset: Int = 0): String {
        val usable = usableLaneNumbers(cells, offset)
        if (usable.isEmpty()) return ""
        return "${usable.joinToString("·")}차선"
    }

    /**
     * 안경에 그릴 화살표 글자. 빈 칸은 빈 문자열이다.
     * (안경은 모노스페이스 글꼴이라 `↰`·`↱`·`↶`·`↑` 를 그대로 그린다)
     */
    fun glyph(code: String): String {
        val chars = cellChars(code)
        if (chars.isEmpty()) return ""
        return chars.joinToString("") { c ->
            when (c) {
                CODE_LEFT -> "\u21B0"
                CODE_RIGHT -> "\u21B1"
                CODE_UTURN -> "\u21B6"
                CODE_STRAIGHT -> "\u2191"
                else -> ""
            }
        }
    }

    // ── v5.2: 방향 기준 통일 · 직진 강조 정규화 ─────────────────────────────────

    /**
     * v5.2 (#14): 안내 방향(maneuver)을 네 가지 방향 키로 정리한다 —
     * `left` | `right` | `uturn` | `straight`. 3분할 중앙 아이콘·중앙 AR 화살표·카메라 차선폭 보정이
     * 모두 이 키 하나를 기준으로 표출된다.
     */
    fun directionKey(maneuver: String?): String {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return "straight"
        if (m.isEmpty()) return "straight"
        if (m.contains("uturn") || m.contains("u turn") || m.contains("roundabout") || m.contains("rotary")) return "uturn"
        if (m.contains("left")) return "left"
        if (m.contains("right")) return "right"
        if (m.contains("ramp") || m.contains("fork") || m.contains("merge")) return "straight"
        return "straight"
    }

    /**
     * v5.2 (#12 회귀 방지): 주어진 안내 방향에서 **이 칸에서 굵게 강조할 코드**만 남긴다.
     *  - 직진 안내: `S` 만 (겸용 차선 `SR`→`S`, `SL`→`S`, 우회전 전용 `R`→`-`)
     *  - 좌회전: `L` 을 포함한 칸은 그대로(`SL`→`SL`), 그 밖에는 `-`
     *  - 우회전: `R` 을 포함한 칸은 그대로(`SR`→`SR`), 그 밖에는 `-`
     *  - 유턴: `U` 를 포함한 칸은 그대로, 그 밖에는 `-`
     * 안경 3분할 작은 차선 정보·차선 박스·폰 2.5D 분기가 모두 이 함수를 쓴다.
     */
    fun emphasizedCell(code: String?, maneuver: String?): String {
        val norm = normalizeCell(code)
        if (norm == CODE_NONE) return CODE_NONE
        // v6.8 (C-01): 회전교차로는 진입하는 모든 차선이 후보 — 유턴 칸으로 좁히지 않는다.
        if (isRoundaboutManeuver(maneuver)) return norm
        return when (directionKey(maneuver)) {
            "left" -> if (norm.contains(CODE_LEFT)) norm else CODE_NONE
            "right" -> if (norm.contains(CODE_RIGHT)) norm else CODE_NONE
            "uturn" -> if (norm.contains(CODE_UTURN)) norm else CODE_NONE
            else -> if (norm.contains(CODE_STRAIGHT)) CODE_STRAIGHT else CODE_NONE
        }
    }

    /** v5.2 (#12): 칸 목록 전체에 [emphasizedCell] 을 적용한다. */
    fun emphasizeCells(cells: List<String>, maneuver: String?): List<String> =
        cells.map { emphasizedCell(it, maneuver) }

    /** v5.2: `L,L,-,-` 같은 차선 코드열을 안내 방향 기준으로 정규화한다(직진이면 `S` 만 남김). */
    fun normalizeForManeuver(encoded: String?, maneuver: String?): String {
        val cells = parse(encoded)
        if (cells.isEmpty()) return ""
        return encode(emphasizeCells(cells, maneuver))
    }

    // ── v3.2: 권장 차선 판별 유틸 (밑줄 바 + 1줄 요약 라벨) ────────────────────

    /** v3.2: 이 칸이 이번 회전에 쓸 수 있는 **권장 차선**인가 (`L`·`R`·`U`·`S`). `-`·빈 값은 아니다. */
    fun isRecommended(code: String?): Boolean {
        // v3.6: 복합 코드(`SR`·`SL` 등)도 권장 차선이다. `-`·빈 값만 권장이 아니다.
        return cellChars(code).isNotEmpty()
    }

    /** v3.2: 권장 차선 번호 목록(왼쪽부터 1번). 권장 차선이 없으면 빈 목록. v0.82 (#22): 절단 offset 보정. */
    fun recommendedLaneNumbers(cells: List<String>, offset: Int = 0): List<Int> =
        cells.mapIndexedNotNull { i, c -> if (isRecommended(c)) i + 1 + offset else null }

    /**
     * v3.2: **권장 차선이 이어진 구간**의 인덱스 범위 목록 — 안경은 구간마다 밑줄 바를 하나씩 그린다.
     * 예: `L,L,-,-` → `[0..1]`, `-,-,R,R` → `[2..3]`, `L,-,-,R` → `[0..0, 3..3]`.
     */
    fun recommendedRuns(cells: List<String>): List<IntRange> {
        val runs = ArrayList<IntRange>()
        var start = -1
        for (i in cells.indices) {
            if (isRecommended(cells[i])) {
                if (start < 0) start = i
            } else if (start >= 0) {
                runs.add(start..(i - 1))
                start = -1
            }
        }
        if (start >= 0) runs.add(start..(cells.size - 1))
        return runs
    }

    /**
     * v3.2: 차선 화살표 열의 **1줄 요약 라벨** — `왼쪽 2개 차로` / `오른쪽 1개 차로` / `오른쪽 2개 차로` 등.
     *
     *  - 왼쪽 끝부터 이어진 권장 차선 → `왼쪽 N개 차로`
     *  - 오른쪽 끝까지 이어진 권장 차선 → `오른쪽 N개 차로`
     *  - 가운데 구간 → `2·3차로`, 띄엄띄엄 → `1·4차로`
     *  - 모든 차로가 권장 → `전체 N개 차로` (1칸뿐이면 `1개 차로`)
     *  - 권장 차선이 없으면 빈 문자열 (라벨을 띄우지 않는다)
     */
    fun laneSummaryLabel(cells: List<String>, maneuver: String = "", offset: Int = 0): String {
        val nums = recommendedLaneNumbers(cells, offset)
        if (nums.isEmpty()) return ""
        // v3.6: 직진 안내는 `모든 차로 직진` / `직진 가능 차로` 로 알려 준다.
        if (isStraightManeuver(maneuver)) {
            return if (nums.size == cells.size) "모든 차로 직진" else "직진 가능 차로"
        }
        val first = nums.first()
        val last = nums.last()
        val n = nums.size
        val total = cells.size
        val start = 1 + offset
        val end = offset + total
        val contiguous = nums == (first..last).toList()
        if (!contiguous) return "${nums.joinToString("·")}차로"
        return when {
            first == start && last == end -> when {
                // v0.83 (LANE-SUMMARY-TRIM-WORDING-01): 5칸 절단(offset>0) 상태의 전체창은 "전체 N개 차로"가
                //   아니라 원래 뒤쪽 끝(오른쪽) 차로다 — 원본 차선 수 조건을 추가한다.
                offset > 0 -> "오른쪽 ${n}개 차로"
                total == 1 -> "1개 차로"
                else -> "전체 ${n}개 차로"
            }
            first == start -> "왼쪽 ${n}개 차로"
            last == end -> "오른쪽 ${n}개 차로"
            first == last -> "${first}차로"
            else -> "${first}·${last}차로"
        }
    }
}
