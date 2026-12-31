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

    private val BANGMYEON = Regex("""([가-힣A-Za-z0-9 ·ㆍ]{2,40}?)\s*방면""")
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
        // v0.83 (TRIPLE-TURN-TEXT-ENHANCE-01): 방면 라벨 상한을 16자 → 24자로 넓혀 지명이 잘리지 않게 한다
        return t.take(MAX_LABEL_CHARS)
    }

    /** v0.83: 방면 라벨 최대 글자 수(기존 16 → 24) */
    const val MAX_LABEL_CHARS = 24
    /** v0.83: 안내문 + 방면 라벨 병기 시 최대 글자 수 */
    const val MAX_COMBINED_CHARS = 30

    /** 안내문 앞의 동작 말(좌회전·우회전 등)을 떼고 핵심 지명·도로명만 남긴다. */
    fun instructionCore(instruction: String?): String {
        var t = instruction?.trim().orEmpty()
        if (t.isEmpty()) return ""
        val lead = Regex(
            "^(좌회전|우회전|직진|유턴|급좌회전|급우회전|대각선|좌측|우측|왼쪽|오른쪽|8시\\s?방향\\s?급좌회전|" +
                "10시\\s?방향\\s?왼쪽\\s?대각선|2시\\s?방향\\s?오른쪽\\s?대각선|4시\\s?방향\\s?급우회전|" +
                "왼쪽\\s?고속도로\\s?(입구|출구)|오른쪽\\s?고속도로\\s?(입구|출구)|전방\\s?고속도로\\s?(입구|출구)|회전교차로|출구)"
        )
        t = lead.replaceFirst(t, "").trim()
        t = t.trimStart('—', '-', ':', '·', ' ').trim()
        if (MANEUVER_WORDS.contains(t) || MANEUVER_ONLY.matches(t)) return ""
        val cleaned = t.split(' ').filter { it.isNotBlank() && it !in MANEUVER_WORDS }.joinToString(" ").trim()
        return cleaned.take(MAX_LABEL_CHARS)
    }

    /**
     * v0.83 (TRIPLE-TURN-TEXT-ENHANCE-01): 회전 시 16자 방면 라벨이 안내문을 통째로 덮지 않도록
     * **핵심 지명(안내문) + 방면 라벨(· 랜드마크)** 을 병기한다.
     * 예: `가정역 사거리 · 가정역 방면`, `봉오대로 · 봉오대로 방면` → 중복이면 한 번만.
     */
    fun combinedLabel(instruction: String?, dirLabel: String?, landmark: String? = null): String {
        val dir = dirLabel?.trim().orEmpty()
        val core = instructionCore(instruction)
        if (core.isEmpty()) return dir
        if (dir.isEmpty()) return core
        val dirName = dir.removeSuffix("방면").removeSuffix("방향").trim()
        if (dirName.isNotEmpty() && (core.contains(dirName) || dirName.contains(core))) {
            return if (core.length >= dir.length) core else dir
        }
        val lm = landmark?.trim().orEmpty()
        val extra = if (lm.isNotEmpty() && !core.contains(lm) && !dir.contains(lm)) "$lm · $dir" else dir
        return "$core · $extra".take(MAX_COMBINED_CHARS)
    }

    /**
     * v0.89 (#3 RIGHT-PANEL-DIRECTION-TEXT-01): **화면 표시용** — 항상 `○○ 방향` 으로 끝낸다.
     * 지명 정책은 [label] 하나로 두고 화면은 `방향`, 음성은 `방면` 접미만 다르게 붙인다(M3).
     * 화면: `롯데마트 방향` · `삼산경찰서 방향` · `봉오대로 방향`.
     */
    fun screenLabel(
        instruction: String?,
        roadName: String? = null,
        landmark: String? = null,
        destName: String? = null,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN
    ): String = toScreen(label(instruction, roadName, landmark, destName, lat, lng))

    /** 방면/방면 라벨을 화면용 `○○ 방향` 으로 바꾼다. 도로명처럼 접미가 없으면 ` 방향` 을 붙인다. */
    fun toScreen(label: String?): String {
        val t = label?.trim().orEmpty()
        if (t.isEmpty()) return ""
        return when {
            t.endsWith("방면") -> t.removeSuffix("방면").trimEnd() + " 방향"
            t.endsWith("방향") -> t
            else -> "$t 방향"
        }
    }

    /** v0.89 (#3·#5): 음성용 순수 지명 — `○○ 방면` 의 `○○` 부분만 돌려준다. 없으면 빈 문자열. */
    fun nameOnly(label: String?): String =
        label?.trim().orEmpty().removeSuffix("방면").removeSuffix("방향").trim()

    /** v0.89 (#5): 음성 표준 문형의 `OO 방면` 에 들어갈 지명(접미 없음). */
    fun voiceName(
        instruction: String?,
        roadName: String? = null,
        landmark: String? = null,
        destName: String? = null,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN
    ): String = nameOnly(label(instruction, roadName, landmark, destName, lat, lng))

    /** 안내문·랜드마크·도로명·목적지에서 짧은 방면 라벨을 만든다. 없으면 빈 문자열. */
    fun label(
        instruction: String?,
        roadName: String? = null,
        landmark: String? = null,
        destName: String? = null,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN
    ): String = chooseDirectionName(instruction, landmark, roadName, destName, lat, lng)

    /**
     * v0.92 (#3 NEARBY-LANDMARK-AND-NATIONAL-ADMIN-RENAME-01): **방면 라벨 단일 선택 함수** —
     * 표지판 상자([label]·[screenLabel]·[voiceName])·문형 제목(`SignBoardPolicy.build`)·음성([StepVoiceRules.directionName])이
     * 모두 이 함수를 쓴다.
     *
     * 우선순위: ① 안내문 교차로명 → ② 안내문 대시 뒤 지점명(`좌회전 — 롯데마트`) → ③ `…에서/쪽`
     *         → ④ **검증된 근거리 랜드마크**(있다면 안내문의 원거리 `○○ 방면` 보다 우선) → ⑤ 안내문 `○○ 방면`
     *         → ⑥ 안내문 속 도로명 → ⑦ 랜드마크 → ⑧ 도로명 → ⑨ 목적지. 없으면 빈 문자열(지어내지 않는다).
     *
     * 행정명칭 변경(`AdminRegionRenamePolicy`)은 좌표([lat]·[lng]) 가드 안에서 각 이름 조각에 먼저 적용한다.
     */
    fun chooseDirectionName(
        instruction: String?,
        landmark: String? = null,
        roadName: String? = null,
        destName: String? = null,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN
    ): String {
        fun rename(s: String?): String = AdminRegionRenamePolicy.rename(s, lat, lng)
        val instr = rename(instruction)
        val lmRaw = cleanToken(rename(landmark))
        if (instr.isNotEmpty()) {
            // ① 교차로명
            CROSS.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return "$t 방면"
            }
            // ② 대시 뒤 지점명 — 단, `— 서구청 방면` 처럼 `방면` 문구는 원거리 방면으로 보고 인근 랜드마크에 양보한다
            val dashParts = instr.split('—', '–')
            if (dashParts.size > 1) {
                val rawDash = dashParts.drop(1).joinToString(" ")
                val t = cleanToken(rawDash)
                if (t.isNotEmpty() && !rawDash.contains("방면")) return "$t 방면"
            }
            // ③ …에서 / …쪽
            FROM.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return "$t 방면"
            }
            // ④ 검증된 인근 랜드마크 우선 — 멀리 있는 `○○구청 방면` 보다 교차로 주변 시설을 먼저 쓴다
            if (lmRaw.isNotEmpty()) return "$lmRaw 방면"
            // ⑤ 안내문 `○○ 방면`(원거리 방면 문구)
            BANGMYEON.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return "$t 방면"
            }
            // ⑥ 안내문 속 도로명
            ROADISH.find(instr)?.groupValues?.getOrNull(1)?.let { raw ->
                val t = cleanToken(raw)
                if (t.isNotEmpty()) return t
            }
        }
        if (lmRaw.isNotEmpty()) return "$lmRaw 방면"
        val road = cleanToken(rename(roadName))
        if (road.isNotEmpty()) return road
        val dest = cleanToken(rename(destName))
        if (dest.isNotEmpty()) return "$dest 방면"
        return ""
    }
}
