package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.LaneInfo

/**
 * v0.73 (LANE-01): **교차로 진입 전 차선별 안내 음성** — 공개 차선 자료가 있는 교차로에서만.
 *
 * 사용자 요청(2026-12-24 21:55): *"진행방향 교차로 지나기 전 각 차선 표시와 안내해줬으면 좋겠어. 물론 공개자료 있는경우"*.
 *
 *  - 입력 [lanes] 는 공개 자료(OSM `turn:lanes` 또는 경로 API `intersections.lanes`)에서 온 차선 목록뿐이다.
 *    **비어 있거나 유효한 방향이 하나도 없으면 null** — 차선을 지어내지 않는다.
 *  - 각 차선의 허용 방향을 `1·2차선 좌회전, 3차선 직진, 4차선 우회전` 처럼 간결하게 읽는다.
 *    묶음이 많거나 길면 이번 회전에 쓸 수 있는 차선만 `좌회전은 1·2차선입니다` 로 줄인다.
 */
object LaneVoiceGuidancePolicy {

    /** 같은 차선 안내를 다시 말하지 않는 최소 간격(ms) — 연속 교차로에서도 소음이 되지 않게. */
    const val COOLDOWN_MS = 6000L

    /** 한 번에 읽을 문장 최대 길이(글자 수) — 넘으면 권장 차선만 말한다. */
    const val MAX_TEXT_CHARS = 46

    /** 칸 코드 한 글자 → 사람이 읽는 방향 이름. */
    fun directionWord(c: Char): String = when (c) {
        'S' -> "직진"
        'L' -> "좌회전"
        'R' -> "우회전"
        'U' -> "유턴"
        'C' -> "진입"
        else -> ""
    }

    /** 복합 칸 코드(`SL`·`SR` …) → `직진·좌회전`. 빈 칸(`-`)은 빈 문자열. */
    fun codeWord(code: String): String {
        val norm = LaneGuidePolicy.normalizeCell(code)
        if (norm == LaneGuidePolicy.CODE_NONE) return ""
        return norm.map { directionWord(it) }.filter { it.isNotEmpty() }.joinToString("·")
    }

    private fun lanesText(range: IntRange): String =
        if (range.first == range.last) "${range.first + 1}차선"
        else "${range.first + 1}·${range.last + 1}차선"

    /** 이번 회전 안내의 방향 이름 — `좌회전`·`우회전`·`유턴`·`회전교차로`. 모르면 빈 문자열. */
    private fun maneuverWord(maneuver: String?): String {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.isEmpty()) return ""
        if (LaneGuidePolicy.isRoundaboutManeuver(m)) return "회전교차로 진입"
        return when {
            m.contains("uturn") || m.contains("u turn") || m.contains("u_turn") -> "유턴"
            m.contains("left") -> "좌회전"
            m.contains("right") -> "우회전"
            m.contains("straight") -> "직진"
            else -> ""
        }
    }

    /**
     * v0.76 (DEMO-EVENT-01): 칸 코드 문자열(`L,L,-,-` · `S,S,R`)로 차선별 안내 문장을 만든다 — 모의주행 이벤트 안내용.
     * 유효한 칸이 하나도 없으면 null(추측 금지).
     */
    fun textForLaneTurns(maneuver: String?, laneTurns: String?): String? {
        val raw = laneTurns?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val codes = raw.split(",").map { LaneGuidePolicy.normalizeCell(it.trim()) }
        if (codes.none { it != LaneGuidePolicy.CODE_NONE }) return null
        val parts = ArrayList<String>()
        var i = 0
        while (i < codes.size) {
            val code = codes[i]
            if (code == LaneGuidePolicy.CODE_NONE) { i++; continue }
            var j = i
            while (j + 1 < codes.size && codes[j + 1] == code) j++
            val word = codeWord(code)
            if (word.isNotEmpty()) parts.add("${lanesText(i..j)} $word")
            i = j + 1
        }
        if (parts.isEmpty()) return null
        val full = parts.joinToString(", ") + "입니다."
        if (parts.size <= 3 && full.length <= MAX_TEXT_CHARS) return full
        val mw = maneuverWord(maneuver)
        val usable = codes.indices.filter { cells -> codesIt(codes, cells, maneuver) }
        if (usable.isEmpty() || mw.isEmpty()) return full
        return "${mw}은 ${usable.joinToString("·") { (it + 1).toString() }}차선입니다."
    }

    private fun codesIt(codes: List<String>, idx: Int, maneuver: String?): Boolean {
        val need = when {
            maneuverWord(maneuver).startsWith("좌") -> 'L'
            maneuverWord(maneuver).startsWith("우") -> 'R'
            maneuverWord(maneuver).contains("유턴") -> 'U'
            maneuverWord(maneuver).contains("회전교차로") -> 'C'
            maneuverWord(maneuver) == "직진" -> 'S'
            else -> return true
        }
        return codes[idx].contains(need)
    }

    /**
     * 차선별 안내 문장 — 공개 자료가 없으면 null(호출부는 아무것도 말하지 않는다).
     */
    fun textFor(maneuver: String?, lanes: List<LaneInfo>): String? {
        if (lanes.isEmpty()) return null
        val codes = lanes.map { lane ->
            if (!lane.valid) LaneGuidePolicy.CODE_NONE else LaneGuidePolicy.codeFromDirections(lane.directions)
        }
        if (codes.none { it != LaneGuidePolicy.CODE_NONE }) return null
        // 같은 방향 묶음끼리 이어 붙인다 — `1·2차선 좌회전, 3차선 직진, 4차선 우회전`
        val parts = ArrayList<String>()
        var i = 0
        while (i < codes.size) {
            val code = codes[i]
            if (code == LaneGuidePolicy.CODE_NONE) { i++; continue }
            var j = i
            while (j + 1 < codes.size && codes[j + 1] == code) j++
            val word = codeWord(code)
            if (word.isNotEmpty()) parts.add("${lanesText(i..j)} $word")
            i = j + 1
        }
        if (parts.isEmpty()) return null
        val full = parts.joinToString(", ") + "입니다."
        if (parts.size <= 3 && full.length <= MAX_TEXT_CHARS) return full
        // 너무 길면 이번 회전에 쓸 수 있는 차선만 짧게 — 기본값(추측)은 절대 쓰지 않는다.
        // v0.82 (#22 LANE-TRIM-OFFSET-FIX-01): 6~10차선 5칸 절단 뒤에도 원래 차선 번호(offset)를 보존한다.
        val window = LaneGuidePolicy.laneCellsWithOffset(maneuver.orEmpty(), lanes)
        val usable = LaneGuidePolicy.usableLaneNumbers(window.cells, window.offset)
        val mw = maneuverWord(maneuver)
        if (usable.isEmpty() || mw.isEmpty()) return full
        return "${mw}은 ${usable.joinToString("·")}차선입니다."
    }
}

/**
 * 차선 안내를 교차로마다 **한 번만** 말하게 하는 상태 기계 — 같은 스텝·쿨다운·발화 전 차선 자료 확인.
 * 공개 차선 자료가 없는 스텝은 발화하지 않는다(추측 금지).
 */
class LaneVoiceTracker(private val cooldownMs: Long = LaneVoiceGuidancePolicy.COOLDOWN_MS) {

    private var lastStepIndex: Int = -1
    private var lastSpokenAtMs: Long = Long.MIN_VALUE
    private var lastText: String = ""

    /**
     * 지금 말할 차선 안내가 있으면 문장을 돌려주고 발화 이력을 남긴다. 없으면 null.
     *
     * @param lanes 공개 차선 자료(비어 있으면 절대 발화하지 않는다)
     * @param distM 다음 회전까지 남은 거리(m)
     * @param speedKmh 현재 속도(km/h) — 탄력 차선 표시 범위([ElasticDisplayPolicy.withinLaneRange]) 안에서만
     */
    fun announce(
        stepIndex: Int,
        maneuver: String?,
        lanes: List<LaneInfo>,
        distM: Double,
        speedKmh: Double,
        nowMs: Long
    ): String? {
        if (stepIndex < 0 || lanes.isEmpty()) return null
        if (stepIndex == lastStepIndex) return null
        if (!ElasticDisplayPolicy.withinLaneRange(speedKmh, distM)) return null
        if (lastSpokenAtMs != Long.MIN_VALUE && nowMs >= lastSpokenAtMs && nowMs - lastSpokenAtMs < cooldownMs) return null
        val text = LaneVoiceGuidancePolicy.textFor(maneuver, lanes) ?: return null
        lastStepIndex = stepIndex
        lastSpokenAtMs = nowMs
        lastText = text
        return text
    }

    fun reset() {
        lastStepIndex = -1
        lastSpokenAtMs = Long.MIN_VALUE
        lastText = ""
    }

    /** 마지막으로 말한 문장(진단·테스트용). */
    fun lastAnnounced(): String = lastText
}
