package com.rokid.hud.shared.guide

/**
 * v0.81 (TURN-ARROW-DIRECTION-LABEL-01): **방향 안내 화살표에 방면 글자 함께 표시** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-26 14:24): `"그리고 화살표로 방향안내시 어느방향인지 도로명이나 건물등 방향글자도 표시"`.
 *
 * v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01` · #4 `v0.96-DIRECTION-LANDMARK-OR-NEWTOWN-FIRST-01`):
 * 발니님 제보(2027-01-01 14:28): *"교차로 길안내시 안내방향에 맞는 교차로 이동방향표시 / -계양구청 사거리 / -계양구청 반대방향 임."*
 * 발니님 지시(2027-01-01 14:40): *"길안내시 몇키로 방향 대로(봉오대로 )대신 랜드마크 방향 안내 또는 안내방향 신도시로 안내"*.
 *  - **회전 위치명(`○○사거리`·`○○교차로`·`○○삼거리`·`○○오거리`·`○○로터리`)과 이동 방면명을 분리**한다.
 *    교차로 이름은 "회전하는 위치"이지 "나아가는 방향"이 아니므로 방면/방향 후보에서 빼고, 다른 방면이 전혀 없을 때만 최후 폴백.
 *  - **진출 방위 역방향 가드**: 좌표가 있는 랜드마크가 회전 뒤 진행 방위(outgoing bearing)와 `|Δ| > 90°`면 후보에서 무조건 탈락.
 *  - **우선순위**: ① 진출 방위와 일치하는 검증된 랜드마크 → ② API `○○ 방면`·OSM `destination:lanes` 속 **신도시·권역 지명**
 *    → ③ 그 밖의 API 지명(대시 지점명·`…에서/쪽`·`○○ 방면`) → ④ 목적지 지명 → ⑤ 도로명(`봉오대로` 등) 최후 폴백
 *    → ⑥ 교차로 위치명(최후) → ⑦ 빈 문자열(지어내지 않는다).
 *  - 표지판 상자([label]·[screenLabel]·[voiceName])·문형 제목([SignBoardPolicy.build])·음성([com.rokid.hud.phone.StepVoiceRules.directionName])
 *    이 모두 이 함수 하나(SSOT)를 쓴다.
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
    private val FROM = Regex("""([가-힣A-Za-z0-9 ]{1,20}?)\s*(?:에서|쪽으로|쪽)""")
    private val ROADISH = Regex("""([가-힣A-Za-z0-9]{1,15}(?:대로|로|길))(?=\s|$|[에서쪽방면])""")

    /** 도로명 판별 — `봉오대로`·`계양대로`·`벌말로`·`양지길` 처럼 도로 접미로 끝나는 짧은 토큰. */
    private val ROAD_FULL = Regex("""^[가-힣A-Za-z0-9]{1,15}(?:대로|로|길)$""")

    /** 회전 위치명 판별 — 방면(나아가는 방향)이 아니라 교차로 이름. */
    private val JUNCTION_TAIL = Regex("""(?:사거리|교차로|삼거리|오거리|로터리|회전교차로)$""")

    /**
     * v0.99 (#9 `v0.99-HWY-EXIT-FIRST-AND-AREA-OVER-POI-01`): **시설·기관 POI 이름** —
     * 고속도로 출구 방면에서는 공식 지역·신도시·권역 지명(`계양` 등)이 이런 POI(`계양경찰서`·`구청`·`학교`·`병원`·`마트` …)보다
     * 항상 우선한다. 일반 교차로의 기존 랜드마크 우선순위는 그대로 둔다.
     */
    private val FACILITY_POI = Regex("""(?:경찰서|지구대|파출소|구청|시청|군청|주민센터|행정복지센터|우체국|소방서|도서관|학교|대학교|대학|병원|의원|보건소|마트|백화점|아울렛|주유소|은행|체육관|공원|아파트|역)$""")

    /** v0.99 (#9): 시설·기관 POI 이름인가 — 고속도로 출구 방면 후보에서 공식 지명보다 뒤로 미룬다. */
    fun isFacilityPoi(name: String?): Boolean {
        val t = name?.trim().orEmpty()
        if (t.isEmpty()) return false
        return FACILITY_POI.containsMatchIn(t)
    }

    /**
     * v0.99 (#9): **고속도로 출구 문맥**인가 — 안내문·기동·고속도로 안내 종류에 출구/IC/JC/exit 신호가 있을 때.
     * 이 문맥에서는 [chooseDirectionName] 이 공식 지역·신도시·권역 방면(`계양 방면`)을 관공서·시설 랜드마크보다 우선한다.
     */
    fun isHighwayExitContext(
        instruction: String? = null,
        maneuver: String? = null,
        highwayGuideKind: String? = null,
        highwayGuide: String? = null
    ): Boolean {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: ""
        if (m.contains("exit")) return true
        val k = highwayGuideKind?.trim()?.lowercase().orEmpty()
        if (k == "exit" || k == "ic" || k == "jc") return true
        val t = (instruction.orEmpty() + " " + highwayGuide.orEmpty())
        return t.contains("출구") || t.contains("나들목") || Regex("""(?:IC|JC|JCT)""").containsMatchIn(t)
    }

    private val NAME_SPLIT = Regex("""[;|,·ㆍ/]""")

    private fun cleanToken(raw: String?): String {
        var t = raw?.trim().orEmpty()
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

    /** v0.96: 회전 위치명(`○○사거리`·`○○교차로` …)인가 — 방면/방향 라벨의 1순위가 아니다. */
    fun isJunctionName(name: String?): Boolean {
        val t = name?.trim().orEmpty()
        if (t.isEmpty()) return false
        return JUNCTION_TAIL.containsMatchIn(t)
    }

    /** v0.96: 도로명인가 — `봉오대로`·`벌말로`·`양지길`. */
    fun isRoadNameLike(name: String?): Boolean {
        val t = name?.trim().orEmpty()
        if (t.isEmpty()) return false
        return ROAD_FULL.matches(t)
    }

    /** v0.96: 진출 방위 역방향 가드 — 좌표 있는 랜드마크가 `|Δ| > 90°`면 후보에서 무조건 탈락. */
    fun landmarkDirectionAllowed(outgoingBearingDeg: Double, landmarkBearingDeg: Double): Boolean =
        OutgoingDirectionGuardPolicy.allowed(outgoingBearingDeg, landmarkBearingDeg)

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
        lng: Double = Double.NaN,
        outgoingBearingDeg: Double = Double.NaN,
        landmarkBearingDeg: Double = Double.NaN,
        extraNames: String? = null,
        /** v0.99 (#9): 고속도로 출구면 공식 지역 방면이 시설 POI 랜드마크보다 우선 */
        isHighwayExit: Boolean = false
    ): String = toScreen(
        label(instruction, roadName, landmark, destName, lat, lng, outgoingBearingDeg, landmarkBearingDeg, extraNames, isHighwayExit)
    )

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
        lng: Double = Double.NaN,
        outgoingBearingDeg: Double = Double.NaN,
        landmarkBearingDeg: Double = Double.NaN,
        extraNames: String? = null,
        isHighwayExit: Boolean = false
    ): String = nameOnly(
        label(instruction, roadName, landmark, destName, lat, lng, outgoingBearingDeg, landmarkBearingDeg, extraNames, isHighwayExit)
    )

    /** 안내문·랜드마크·도로명·목적지에서 짧은 방면 라벨을 만든다. 없으면 빈 문자열. */
    fun label(
        instruction: String?,
        roadName: String? = null,
        landmark: String? = null,
        destName: String? = null,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN,
        outgoingBearingDeg: Double = Double.NaN,
        landmarkBearingDeg: Double = Double.NaN,
        extraNames: String? = null,
        isHighwayExit: Boolean = false
    ): String = chooseDirectionName(
        instruction, landmark, roadName, destName, lat, lng, outgoingBearingDeg, landmarkBearingDeg, extraNames, isHighwayExit
    )

    /**
     * v0.92 (#3 NEARBY-LANDMARK-AND-NATIONAL-ADMIN-RENAME-01) → v0.96 (#1·#4): **방면 라벨 단일 선택 함수** —
     * 표지판 상자([label]·[screenLabel]·[voiceName])·문형 제목([SignBoardPolicy.build])·음성([StepVoiceRules.directionName])이
     * 모두 이 함수를 쓴다.
     *
     * 우선순위(v0.96): ① 진출 방위와 일치하는(`|Δ| ≤ 90°`) 검증된 랜드마크 → ② API `○○ 방면`·`destination:lanes`
     * 속 **신도시·권역 지명**(실제 응답에 든 문자열만) → ③ 그 밖의 API 지명(대시 지점명·`…에서/쪽`·`○○ 방면`)
     * → ④ 목적지 지명 → 05 도로명(안내문 속 도로명 → 현재 도로명) 최후 폴백 → ⑥ 교차로 위치명(최후) → ⑦ 빈 문자열.
     *
     * @param outgoingBearingDeg 진출 방위(도) — 회전 통과 뒤 진행 방향. 모르면 NaN(가드 생략).
     * @param landmarkBearingDeg 교차로 → 랜드마크 방위(도). 모르면 NaN(가드 생략).
     * @param extraNames OSM `destination:lanes`·`destination` 등 실제 API 응답의 방면 문자열(선택).
     *
     * 행정명칭 변경(`AdminRegionRenamePolicy`)은 좌표([lat]·[lng]) 가드 안에서 각 이름 조각에 먼저 적용한다.
     */
    fun chooseDirectionName(
        instruction: String?,
        landmark: String? = null,
        roadName: String? = null,
        destName: String? = null,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN,
        outgoingBearingDeg: Double = Double.NaN,
        landmarkBearingDeg: Double = Double.NaN,
        extraNames: String? = null,
        /**
         * v0.99 (#9 `v0.99-HWY-EXIT-FIRST-AND-AREA-OVER-POI-01`): **고속도로 출구 문맥**이면
         * ① 공식 지역·신도시·권역·API 방면(`계양` 등)이 ② 관공서·시설 랜드마크(`계양경찰서`·`구청`·`학교`·`병원`·`마트`)보다
         * **항상 우선**한다. 공식 방면이 전혀 없을 때만 비(非)시설 랜드마크로 폴백한다.
         * 일반 교차로(false)는 기존 랜드마크 우선순위를 그대로 유지한다.
         */
        isHighwayExit: Boolean = false
    ): String {
        fun rename(s: String?): String = AdminRegionRenamePolicy.rename(s, lat, lng)
        val instr = rename(instruction)

        // ① 검증된 랜드마크 — 진출 방위 역방향(|Δ| > 90°)이면 후보에서 무조건 탈락.
        //    v0.99 (#9): 고속도로 출구 문맥에서는 시설 POI 랜드마크를 공식 방면보다 먼저 쓰지 않는다.
        val lmRaw = cleanToken(rename(landmark))
        val lmValid = lmRaw.isNotEmpty() && !isJunctionName(lmRaw) &&
            landmarkDirectionAllowed(outgoingBearingDeg, landmarkBearingDeg)
        if (!isHighwayExit && lmValid) {
            return "$lmRaw 방면"
        }

        // API 지명 후보 수집 — 교차로 위치명(CROSS)은 방면 후보에서 제외하고 최후 폴백으로만 둔다
        val apiNames = ArrayList<String>()
        var instrRoad = ""
        var junctionFallback = ""
        var facilityFallback = ""
        fun addToken(raw: String?) {
            for (part in (raw ?: "").split(NAME_SPLIT)) {
                val t = cleanToken(part)
                if (t.isEmpty()) continue
                if (isJunctionName(t)) {
                    if (junctionFallback.isEmpty()) junctionFallback = t
                    continue
                }
                if (isRoadNameLike(t)) {
                    if (instrRoad.isEmpty()) instrRoad = t
                    continue
                }
                // v0.99 (#9): 고속도로 출구에서는 시설·기관 POI 를 공식 방면 후보로 쓰지 않는다
                if (isHighwayExit && isFacilityPoi(t)) {
                    if (facilityFallback.isEmpty()) facilityFallback = t
                    continue
                }
                if (t !in apiNames) apiNames.add(t)
            }
        }
        if (instr.isNotEmpty()) {
            // 대시 뒤 지점명(`좌회전 — 롯데마트`, `좌회전 — 청라·인천공항·영종 방면`)
            val dashParts = instr.split('—', '–')
            if (dashParts.size > 1) addToken(dashParts.drop(1).joinToString(" "))
            // v0.96: `오른쪽 방향 — …` 의 `오른쪽` 이 `…쪽` 으로 잡히지 않게 방향 말을 먼저 걷어낸다
            val scan = instr.replace(Regex("""(?:오른쪽|왼쪽|오른편|왼편|우측|좌측|오른\s?방향|왼\s?방향)"""), " ")
            // `…에서 / …쪽`
            FROM.findAll(scan).forEach { m -> addToken(m.groupValues.getOrNull(1)) }
            // `○○ 방면`
            BANGMYEON.findAll(scan).forEach { m -> addToken(m.groupValues.getOrNull(1)) }
            // 안내문 속 도로명
            ROADISH.findAll(scan).forEach { m ->
                val t = cleanToken(m.groupValues.getOrNull(1))
                if (t.isNotEmpty() && instrRoad.isEmpty()) instrRoad = t
            }
        }
        // OSM destination:lanes / destination — 실제 응답 문자열만
        if (!extraNames.isNullOrBlank()) addToken(extraNames)

        // ② 신도시·권역 지명 (API·OSM 응답에 실제로 들어 있을 때만)
        val newTown = apiNames.firstOrNull { NewTownDirectionPolicy.isNewTown(it) }
        if (newTown != null) return "$newTown 방면"

        // ③ 그 밖의 API 지명(대시 지점명·…에서/쪽·○○ 방면·OSM destination)
        apiNames.firstOrNull()?.let { return "$it 방면" }

        // ④ 목적지 지명
        val dest = cleanToken(rename(destName))
        if (dest.isNotEmpty() && !isJunctionName(dest)) return "$dest 방면"

        // v0.99 (#9): 고속도로 출구에서 공식 방면이 전혀 없을 때만 — 비(非)시설 검증 랜드마크 폴백
        if (isHighwayExit && lmValid && !isFacilityPoi(lmRaw)) {
            return "$lmRaw 방면"
        }

        // ⑤ 도로명 최후 폴백 (안내문 속 도로명 → 현재 도로명)
        if (instrRoad.isNotEmpty()) return instrRoad
        val road = cleanToken(rename(roadName))
        if (road.isNotEmpty() && !isJunctionName(road)) return road

        // ⑥ 교차로 위치명은 진출 방면이 전혀 없을 때만 최후 폴백 — 반대 지명 오안내보다는 교차로 이름
        if (junctionFallback.isNotEmpty()) return "$junctionFallback 방면"

        // 고속도로 출구: 공식 방면이 전혀 없을 때 시설 POI 라도 기존 지명이었으면 최후 폴백(단독 사용 금지 아님 — 지어내지 않음)
        if (isHighwayExit && facilityFallback.isNotEmpty()) return "$facilityFallback 방면"

        // ⑦ 지어내지 않는다
        return ""
    }
}
