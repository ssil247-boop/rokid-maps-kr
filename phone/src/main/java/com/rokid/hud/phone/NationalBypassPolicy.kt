package com.rokid.hud.phone

/**
 * v0.83 (NATIONAL-BYPASS-POLICY-01): **국도 우회길(본선 vs 우회로/측도) 판정 정책**.
 *
 * 국도 구간에서 경로가 `우회로`·`우회도로`·`측도` 같은 우회길로 빠지거나, 반대로 우회로 옆
 * `국도 본선`으로 이어지는 경우를 위한 전용 토큰·판정·예고 문장이다.
 * 이전에는 `우회`·`우회도로` 처리 규칙이 0건이어서 우회로 진입을 안내하지 않았다.
 *
 * 안드로이드에 의존하지 않는다.
 */
object NationalBypassPolicy {

    /** 국도 본선 */
    const val KIND_MAIN = "main"
    /** 국도 우회로(우회도로) */
    const val KIND_BYPASS = "bypass"
    /** 측도·옛길(지방도·구도로) */
    const val KIND_SIDE = "side"
    const val NONE = ""

    /** 사전 예고 반경(m) — 일반도로 회전 예고와 같은 300m */
    const val ADVANCE_RADIUS_M = 300.0

    // v0.84 (NATIONAL-BYPASS-TOKEN-01): "우회"가 "우회전" 부분문자열과 일치하던 오인식 수정 — 우회(?!전)
    private val BYPASS_REGEX = Regex("우회(?!전)")
    private val SIDE_TOKENS = listOf("측도", "옆길", "옆도로", "보조도로", "구도로", "옛국도", "옛 국도", "구 국도")
    private val MAIN_TOKENS = listOf("국도본선", "국도 본선", "본선")

    /** 국도인가 — `국도`, `○○번 국도`, `국도3호선` 같은 도로명. */
    fun isNationalRoad(roadName: String?): Boolean {
        val r = roadName?.trim().orEmpty()
        if (r.isEmpty()) return false
        if (r.contains("국도")) return true
        return Regex("""\d{1,3}\s*번\s*(국도|도로)""").containsMatchIn(r) && r.contains("국도")
    }

    /**
     * 안내문구·도로명에서 우회길 종류를 판정한다.
     * 우선순위: 우회로(bypass) > 측도/옛길(side) > 국도 본선(main). 국도 문맥이 아니면 NONE.
     */
    fun kindOf(instruction: String?, roadName: String? = null): String {
        val text = listOf(instruction.orEmpty(), roadName.orEmpty()).joinToString(" ").trim()
        if (text.isEmpty()) return NONE
        val nationalCtx = text.contains("국도") || isNationalRoad(roadName) || BYPASS_REGEX.containsMatchIn(instruction.orEmpty())
        if (!nationalCtx) return NONE
        if (BYPASS_REGEX.containsMatchIn(text)) return KIND_BYPASS
        if (SIDE_TOKENS.any { text.contains(it) }) return KIND_SIDE
        if (isNationalRoad(roadName) && MAIN_TOKENS.any { text.contains(it) }) return KIND_MAIN
        return NONE
    }

    fun isBypass(instruction: String?, roadName: String? = null): Boolean =
        kindOf(instruction, roadName) == KIND_BYPASS

    fun label(kind: String?): String = when (kind?.trim()?.lowercase()) {
        KIND_BYPASS -> "국도 우회로"
        KIND_SIDE -> "측도"
        KIND_MAIN -> "국도 본선"
        else -> ""
    }

    /** 사전 예고 문장 — 우회로/측도만 읽는다(본선은 따로 안내하지 않는다). 모르면 빈 문자열. */
    fun advanceText(kind: String, name: String = "", distM: Double = 300.0): String {
        val d = StructureAdvancePolicy.distancePhrase(distM)
        val n = name.trim()
        return when (kind?.trim()?.lowercase()) {
            KIND_BYPASS -> "약 $d 앞에 ${n.ifBlank { "국도 우회로" }} 입니다."
            KIND_SIDE -> "약 $d 앞에 ${n.ifBlank { "측도" }} 입니다."
            else -> ""
        }
    }
}
