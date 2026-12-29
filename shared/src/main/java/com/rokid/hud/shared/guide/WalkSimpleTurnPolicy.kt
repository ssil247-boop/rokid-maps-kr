package com.rokid.hud.shared.guide

/**
 * v0.78 (v0.78-WALK-DEMO-SIMPLE-TURN-01): **도보 안내·도보 모의주행(대중교통 도보 구간 포함) 방향 문구 단순화**.
 *
 * 발니님 요청(2026-12-25 16:38~16:40):
 *  - `"내비앱 도보 모의주행의 경우 방향회전 왼쪽, 오른쪽, 직진방향만 보여줄것 / -횡단보도 건너세요. 등"`
 *  - `"모의주행 대중교통시 도보하는 경우도 동일"` · `"실제 안내도 동일"`
 *
 * 실제 경로 스텝 문장(`우회전 후 30m 직진하여 횡단보도 건너기 …`)은 복잡해서 한눈에 안 들어온다.
 * 도보에서는 방향을 **왼쪽 · 오른쪽 · 직진** 셋 중 하나로만 줄이고, 꼭 필요한 보행 안내
 * (`횡단보도 건너세요.` · `출발` · `도착`)만 덧붙인다. 없는 정보를 지어내지 않는다.
 */
object WalkSimpleTurnPolicy {

    const val LEFT = "왼쪽"
    const val RIGHT = "오른쪽"
    const val STRAIGHT = "직진"
    const val DEPART = "출발"
    const val ARRIVE = "도착"
    const val CROSSWALK = "횡단보도 건너세요."

    /** 도보 방향 3종 키 — `left` | `right` | `straight` | `depart` | `arrive`. */
    fun directionKey(maneuver: String?, instruction: String?): String {
        val m = maneuver?.trim()?.lowercase(java.util.Locale.US)?.replace('-', ' ')?.replace('_', ' ') ?: ""
        val t = instruction?.trim().orEmpty()
        if (m.contains("arrive") || t.contains("도착")) return "arrive"
        if (m.contains("depart") || t == "출발" || t.startsWith("출발")) return "depart"
        when {
            m.contains("uturn") || m.contains("u turn") || m.contains("유턴") -> return "left"
            m.contains("left") || m.contains("좌회전") || m.contains("왼쪽") || m.contains("좌측") ||
                m.contains("slight left") || m.contains("keep left") || m.contains("bear left") -> return "left"
            m.contains("right") || m.contains("우회전") || m.contains("오른쪽") || m.contains("우측") ||
                m.contains("slight right") || m.contains("keep right") || m.contains("bear right") -> return "right"
            m.contains("straight") || m.contains("continue") || m.contains("직진") -> return "straight"
        }
        // 방향 표기가 없거나 분기(fork) 등이면 문장에서만 판별한다(좌→우 순서로 먼저 나오는 쪽).
        val leftAt = firstIndexOf(t, listOf("좌회전", "왼쪽", "좌측", "↰", "left"))
        val rightAt = firstIndexOf(t, listOf("우회전", "오른쪽", "우측", "↱", "right", "오른쪽"))
        if (leftAt >= 0 && (rightAt < 0 || leftAt < rightAt)) return "left"
        if (rightAt >= 0) return "right"
        if (t.contains("유턴") || t.contains("u턴")) return "left"
        return "straight"
    }

    private fun firstIndexOf(text: String, words: List<String>): Int {
        var best = -1
        for (w in words) {
            val i = text.indexOf(w, ignoreCase = true)
            if (i >= 0 && (best < 0 || i < best)) best = i
        }
        return best
    }

    /** 도보 방향 단어 — `왼쪽` | `오른쪽` | `직진` | `출발` | `도착`. */
    fun turnWord(maneuver: String?, instruction: String?): String = when (directionKey(maneuver, instruction)) {
        "left" -> LEFT
        "right" -> RIGHT
        "depart" -> DEPART
        "arrive" -> ARRIVE
        else -> STRAIGHT
    }

    /** 도보 횡단보도 안내 — 횡단보도 스텝이면 `횡단보도 건너세요.`, 아니면 빈 문자열. */
    fun crosswalkCue(maneuver: String?, instruction: String?, landmark: String? = null): String =
        if (WalkEventPolicy.isCrosswalkStep(instruction, maneuver, landmark)) CROSSWALK else ""

    /**
     * v0.90 (#10): 횡단보도가 아닌 도보 구조물 안내 — 육교·지하보도·건널목·계단·경사로·엘리베이터.
     * 횡단보도가 함께면 횡단보도 문구가 우선한다(기존 동작 유지).
     */
    fun structureCue(maneuver: String?, instruction: String?, landmark: String? = null): String {
        if (WalkEventPolicy.isCrosswalkStep(instruction, maneuver, landmark)) return ""
        val cue = WalkEventPolicy.walkStructureCue(instruction, landmark)
        return if (cue.isEmpty()) "" else "$cue."
    }

    /**
     * 도보 화면에 보여 줄 짧은 안내문.
     *  - 횡단보도 + 방향 전환: `횡단보도 건너고 오른쪽` / `횡단보도 건너고 왼쪽`
     *  - 횡단보도만(직진): `횡단보도 건너세요.`
     *  - 방향만: `왼쪽` / `오른쪽` / `직진` / `출발` / `도착`
     */
    fun displayText(maneuver: String?, instruction: String?, landmark: String? = null): String {
        val key = directionKey(maneuver, instruction)
        val cross = WalkEventPolicy.isCrosswalkStep(instruction, maneuver, landmark)
        val struct = structureCue(maneuver, instruction, landmark)
        return when {
            key == "arrive" -> ARRIVE
            key == "depart" -> if (cross) CROSSWALK else DEPART
            cross && key == "left" -> "횡단보도 건너고 $LEFT"
            cross && key == "right" -> "횡단보도 건너고 $RIGHT"
            cross -> CROSSWALK
            // v0.90 (#10): 육교·지하보도·건널목·계단·경사로·엘리베이터는 전용 문구로 구분
            struct.isNotEmpty() && key == "straight" -> struct
            struct.isNotEmpty() -> "$struct · " + when (key) { "left" -> LEFT; "right" -> RIGHT; else -> STRAIGHT }
            key == "left" -> LEFT
            key == "right" -> RIGHT
            else -> STRAIGHT
        }
    }

    /** 안경 화살표·방향 표시에 쓸 maneuver — `left` | `right` | `straight` | `arrive`. */
    fun arrowManeuver(maneuver: String?, instruction: String?): String = when (directionKey(maneuver, instruction)) {
        "left" -> "left"
        "right" -> "right"
        "arrive" -> "arrive"
        else -> "straight"
    }
}
