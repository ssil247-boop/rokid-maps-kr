package com.rokid.hud.shared.guide

/**
 * v0.81 (TURN-ARROW-DIRECTION-LABEL-01): **방향 안내 화살표에 방면 글자 함께 표시** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-26 14:24): `"그리고 화살표로 방향안내시 어느방향인지 도로명이나 건물등 방향글자도 표시"`.
 *
 * 우선순위 폴백으로 짧은 방면 라벨을 만든다.
 *  1. 안내문의 `○○ 방면` → `○○ 방면`
 *  2. 안내문의 교차로 이름(`○○사거리`·`○○교차로`·`○○삼거리`·`○○오거리`·`○○로터리`) → `○○ 방면`
 *  3. 안내문의 `○○에서`·`○○ 쪽` → `○○ 방면`
 *  4. 안내문의 도로명(`○○대로`·`○○로`·`○○길`) → 도로명 그대로
 *  5. 회전 지점 랜드마크([landmark]) → `○○ 방면`
 *  6. 도로명([roadName]) → 도로명 그대로(예: `봉오대로`)
 *  7. 목적지([destName]) → `○○ 방면`
 *  8. 아무것도 없으면 빈 문자열(지어내지 않는다)
 *
 * 안내문이 `좌회전`·`우회전`·`직진`처럼 방향 말뿐이면 이름이 없으므로 다음 폴백을 쓴다.
 */
object TurnDirectionLabelPolicy {

    private val MANEUVER_WORDS = setOf(
        "좌회전", "우회전", "직진", "유턴", "대각선", "급좌회전", "급우회전",
        "좌측", "우측", "왼쪽", "오른쪽", "방향", "안내", "진입", "통과", "이동", "경유",
        "후", "진행", "계속", "약", "곧", "잠시"
    )

    private val MANEUVER_ONLY = Regex("""^(좌회전|우회전|직진|유턴|대각선|급좌회전|급우회전|좌측|우측|왼쪽|오른쪽|계속|직행|진입|도착|출발)$""")

    private val BANGMYEON = Regex("""([가-힣A-Za-z0-9 ]{2,24}?)\s*방면""")
    private val CROSS = Regex("""([가-힣A-Za-z0-9 ]{1,20}?(?:사거리|교차로|삼거리|오거리|로터리|회전교차로))""")
    private val FROM = Regex("""([가-힣A-Za-z0-9 ]{1,20}?)\s*(?:에서|쪽으로|쪽)""")
    private val ROADISH = Regex("""([가-힣A-Za-z0-9]{1,15}(?:대로|로|길))(?=\s|$|[에서쪽방면])""")

    private fun cleanToken(raw: String): String {
        var t = raw.trim()
        if (MANEUVER_WORDS.contains(t)) return ""
        t = t.replace(Regex("""(?:에서|쪽으로|쪽|방면으로|방면|으로)$"""), "").trim()
        t = t.split(' ').filter { it.isNotBlank() && it !in MANEUVER_WORDS }.joinToString(" ").trim()
        if (t.length < 2) return ""
        if (MANEUVER_ONLY.matches(t)) return ""
        return t.take(16)
    }

    /** 안내문·랜드마크·도로명·목적지에서 짧은 방면 라벨을 만든다. 없으면 빈 문자열. */
    fun label(
        instruction: String?,
        roadName: String? = null,
        landmark: String? = null,
        destName: String? = null
    ): String {
        val instr = instruction?.trim().orEmpty()
        if (instr.isNotEmpty()) {
            BANGMYEON.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return "$t 방면"
            }
            CROSS.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return "$t 방면"
            }
            FROM.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return "$t 방면"
            }
            ROADISH.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return t
            }
        }
        val lm = cleanToken(landmark?.trim().orEmpty())
        if (lm.isNotEmpty()) return "$lm 방면"
        val road = cleanToken(roadName?.trim().orEmpty())
        if (road.isNotEmpty()) return road
        val dest = cleanToken(destName?.trim().orEmpty())
        if (dest.isNotEmpty()) return "$dest 방면"
        return ""
    }
}
