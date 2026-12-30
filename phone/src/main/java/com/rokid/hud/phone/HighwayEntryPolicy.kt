package com.rokid.hud.phone

/**
 * v2.28 **고속도로 입구 병행 구간 — `고속도로 진입` / `고속도로 진입 주의`**.
 *
 * 사용자 요청(2026-12-18): *"서인천IC 처럼 고속도로 입구가 일반도로 옆길과 나란히 있는 구간에서
 * 고속도로로 들어가는지 아닌지 알려주고, 들어가지 않으면 진입 주의를 띄워라"*
 *
 * 판별 근거(우선순위):
 *  1. **TMAP 공식 `turnType`** — 101~103 고속도로 입구, 111~113 도시고속도로 입구(진입),
 *     104~106·114~116 은 출구다(주의 대상 아님). (SK open API `자동차 경로안내` 코드표, 2026-12-18 확인)
 *  2. **안내문구** — `고속도로 진입`·`고속도로 입구`·`IC`·`JC`·`나들목`
 *  3. **도로 구분 전이** — 지금 일반도로인데 다음 구간이 고속도로([RoadClass.HIGHWAY])
 *  4. **OSM 근접 정보**([RoadFeatureClient]) — 경로는 일반도로인데 300m 안에 `motorway_link`(진입 램프)가 있다
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트로 검증한다.
 */
enum class HighwayEntryState(val key: String) {
    /** 고속도로 입구와 무관한 구간 */
    NONE(""),
    /** 경로가 실제로 고속도로로 들어간다 — `고속도로 진입` */
    ENTER("enter"),
    /** 경로는 일반도로(옆길)인데 바로 옆에 고속도로 진입 램프·IC가 있다 — `고속도로 진입 주의` */
    CAUTION("caution");

    val isActive: Boolean get() = this != NONE

    companion object {
        fun fromKey(key: String?): HighwayEntryState = when (key?.trim()?.lowercase()) {
            ENTER.key -> ENTER
            CAUTION.key -> CAUTION
            else -> NONE
        }
    }
}

object HighwayEntryPolicy {

    /** turnType 101~103 — 고속도로 입구(오른쪽·왼쪽·전방) */
    val HIGHWAY_ENTRY_TURN_TYPES: Set<Int> = setOf(101, 102, 103)
    /** turnType 111~113 — 도시고속도로 입구(오른쪽·왼쪽·전방) */
    val URBAN_HIGHWAY_ENTRY_TURN_TYPES: Set<Int> = setOf(111, 112, 113)
    /** turnType 104~106·114~116 — 고속도로·도시고속도로 출구(진입 주의 대상이 아니다) */
    val HIGHWAY_EXIT_TURN_TYPES: Set<Int> = setOf(104, 105, 106, 114, 115, 116)

    /** 진입 문구 — 경로가 고속도로로 들어간다는 표기 */
    private val ENTRY_TOKENS = listOf(
        "고속도로 진입", "고속도로 입구", "고속도로로 진입", "도시고속도로 입구",
        "고속도로에 진입", "고속 진입",
        // v0.91 (#1 HIGHWAY-EXPRESSWAY-ENTRY-SIGN-CLARITY-01): 자동차전용도로·도시고속도로 진입 문구
        "자동차전용도로 진입", "자동차전용도로 입구", "자동차전용도로로 진입",
        "자동차 전용 도로 진입", "자동차 전용도로 입구", "도시고속도로 진입", "도시고속도로로 진입"
    )

    /** 출구 문구 — 고속도로를 나가는 중이므로 진입 주의 대상이 아니다(v0.91: 자동차전용·도시고속 출구 포함). */
    private val EXIT_TOKENS = listOf(
        "고속도로 출구", "도시고속도로 출구", "자동차전용도로 출구", "자동차 전용 도로 출구",
        "고속도로 진출", "도시고속도로 진출", "자동차전용도로 진출", "IC 출구", "IC출구"
    )

    /** 주의 문구 — 고속도로 입구·분기점 이름이 안내에 나오는 표기 */
    private val CAUTION_TOKENS = listOf("IC", "JC", "나들목", "분기점", "고속도로", "고속도로 출구")

    /** v0.91 (#1): 도시고속도로명(단일 출처 [CityExpresswayNames.ALL]) 진입 문구. */
    fun isCityExpresswayEntry(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        return CityExpresswayNames.ALL.any { n ->
            t.contains("${n} 진입") || t.contains("${n}로 진입") || t.contains("${n} 입구")
        }
    }

    /** 고속도로 진입 주의를 띄우는 근접 거리(m) — OSM 진입 램프·지하차도 옆길 판정 공통 */
    const val RAMP_NEAR_M = 300.0

    /** 이 거리 안의 회전 안내에서만 진입/주의를 판단한다(m). */
    const val NOTICE_RANGE_M = 500.0

    /** 공식 turnType → 진입 여부. 출구 코드는 NONE(고속도로를 나가는 중이다). */
    fun fromTurnType(turnType: Int): HighwayEntryState = when {
        turnType in HIGHWAY_ENTRY_TURN_TYPES || turnType in URBAN_HIGHWAY_ENTRY_TURN_TYPES ->
            HighwayEntryState.ENTER
        turnType in HIGHWAY_EXIT_TURN_TYPES -> HighwayEntryState.NONE
        else -> HighwayEntryState.NONE
    }

    /**
     * 안내문구로 판정한다.
     * `고속도로 진입`·`고속도로 입구`는 진입, `IC`·`JC`·`나들목`·`고속도로`만 있으면 주의다.
     */
    fun fromText(text: String?): HighwayEntryState {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return HighwayEntryState.NONE
        if (ENTRY_TOKENS.any { t.contains(it) }) return HighwayEntryState.ENTER
        if (isCityExpresswayEntry(t)) return HighwayEntryState.ENTER
        // v0.91 (#1): 출구 문구(도시고속도로·자동차전용도로 출구 포함)는 진입 주의가 아니다(NONE).
        if (EXIT_TOKENS.any { t.contains(it) }) return HighwayEntryState.NONE
        if (CAUTION_TOKENS.any { t.contains(it) }) return HighwayEntryState.CAUTION
        return HighwayEntryState.NONE
    }

    /**
     * 스텝 하나의 고속도로 진입 상태.
     *
     * @param step 지금 안내 중인(다음) 회전 스텝
     * @param currentRoadClass 지금 달리는 도로 구분
     * @param nextStep 다음 스텝(진입 뒤 달릴 구간) — 있으면 도로 구분 전이를 본다
     */
    fun classifyStep(
        step: NavigationStep?,
        currentRoadClass: RoadClass = RoadClass.GENERAL,
        nextStep: NavigationStep? = null
    ): HighwayEntryState {
        if (step == null) return HighwayEntryState.NONE
        fromTurnType(step.turnType).let { if (it.isActive) return it }
        // 문구가 "진입"이면 바로 진입 — "IC"만 적힌 문구는 도로 구분 전이를 본 뒤에 판단한다.
        if (fromText(step.instruction) == HighwayEntryState.ENTER) return HighwayEntryState.ENTER
        fromText(step.roadName).let { if (it == HighwayEntryState.ENTER) return it }
        // 도로 구분 전이 — 일반도로를 달리는데 이 회전을 지나면 고속도로 구간이 이어진다.
        val becomingHighway = RoadClass.fromKey(step.roadClass) == RoadClass.HIGHWAY ||
            RoadClass.fromKey(nextStep?.roadClass) == RoadClass.HIGHWAY
        if (becomingHighway && !currentRoadClass.isHighway) return HighwayEntryState.ENTER
        if (fromText(step.instruction) == HighwayEntryState.CAUTION) return HighwayEntryState.CAUTION
        return HighwayEntryState.NONE
    }

    /**
     * OSM 근접 정보까지 반영한 최종 판단.
     *
     * @param stepState 스텝·문구로 판단한 상태
     * @param rampNearM 주변 `motorway_link`(진입 램프)까지 거리(m), 모르면 -1
     * @param currentRoadClass 지금 도로 구분
     * @param distToTurnM 다음 회전까지 남은 거리(m), 모르면 -1
     * @param rampAheadM v0.82 (#9): 진행 방향 기준 **부호 있는 앞쪽 거리**(m) — 뒤·원면 음수, 모르면 NaN(기존 근접 폴백)
     * @param rampOnewayOpposite v0.82 (#9): 앞쪽 램프가 oneway 이고 진행 방향과 반대(반대편 램프)
     * @param suppressed v0.82 (#9): 고속도로를 막 내려온 직후처럼 주의를 띄우면 안 되는 상황
     */
    fun resolve(
        stepState: HighwayEntryState,
        rampNearM: Double,
        currentRoadClass: RoadClass,
        distToTurnM: Double,
        rampAheadM: Double = Double.NaN,
        rampOnewayOpposite: Boolean = false,
        suppressed: Boolean = false
    ): HighwayEntryState {
        if (stepState == HighwayEntryState.ENTER) return HighwayEntryState.ENTER
        if (currentRoadClass.isHighway) return stepState
        if (suppressed) return stepState
        if (distToTurnM >= 0.0 && distToTurnM > NOTICE_RANGE_M) return stepState
        // v0.82 (#9): 램프 형상·방향을 알면 **앞쪽 램프만** 주의 — 뒤·반대편 램프는 주의를 띄우지 않는다.
        //   형상/방위가 없으면(rampAheadM=NaN) 기존 300m 근접 폴백 유지(과차단 방지).
        if (rampAheadM.isFinite()) {
            if (!rampOnewayOpposite && rampAheadM in 1.0..RAMP_NEAR_M) return HighwayEntryState.CAUTION
            return stepState
        }
        if (rampNearM in 1.0..RAMP_NEAR_M) return HighwayEntryState.CAUTION
        return stepState
    }

    /** 안경 상단 배지 문구 — 진입할 때만 `고속도로 진입`. 주의는 하단 경고 밴드가 맡는다. */
    fun badgeText(state: HighwayEntryState): String =
        if (state == HighwayEntryState.ENTER) "고속도로 진입" else ""

    /**
     * v0.91 (#1): 진입 배지 첫 줄 — 도로명을 알면 `경인고속도로 진입`·`올림픽대로 진입`, 모르면 `고속도로 진입`.
     */
    fun entryHeadline(roadName: String?): String {
        val n = roadName?.trim().orEmpty()
        if (n.isBlank()) return "고속도로 진입"
        val label = if (n.endsWith("진입")) n else "$n 진입"
        return label
    }

    /**
     * v0.91 (#1): 방면 목록 정리 — 중복 제거·공백 정리 후 **최대 2개**, 없으면 빈 목록(추측 금지).
     * 방면 원문에 이미 `방면`·`방향`이 붙어 있으면 뗀다.
     */
    fun cleanDirections(directions: List<String>?): List<String> {
        if (directions == null) return emptyList()
        val out = ArrayList<String>()
        for (raw in directions) {
            val d = raw.trim()
                .replace(Regex("\\s*방면$"), "")
                .replace(Regex("\\s*방향$"), "")
                .trim()
            if (d.isBlank()) continue
            if (out.any { it == d }) continue
            out.add(d)
            if (out.size >= 2) break
        }
        return out
    }

    /** v0.91 (#1): 화면용 방면 줄 — `일산·판교 방향` (방면 없으면 빈 문자열, 화면은 `방향`). */
    fun entryDirectionScreenText(directions: List<String>?): String {
        val d = cleanDirections(directions)
        return if (d.isEmpty()) "" else "${d.joinToString("·")} 방향"
    }

    /**
     * v0.91 (#1): 안내문구에서 방면 뽑기 — `… 일산·판교 방면 …` 의 `방면` 앞 토막(최대 2개).
     * 문구에 `방면` 이 없으면 빈 목록(추측하지 않는다).
     */
    fun directionsFromText(text: String?): List<String> {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return emptyList()
        val idx = t.indexOf("방면")
        if (idx <= 0) return emptyList()
        val before = t.substring(0, idx).trim()
        val last = before.split(Regex("\\s+")).lastOrNull()?.trim().orEmpty()
        if (last.isEmpty()) return emptyList()
        val parts = last.split("·", ",", "/", "&").map { it.trim() }.filter { it.isNotEmpty() }
        return cleanDirections(parts)
    }

    /** v0.91 (#1): 화면 진입 배지 두 줄 — [도로명 진입, 방면 방향]. 방면이 없으면 한 줄. */
    fun entryScreenLines(roadName: String?, directions: List<String>?): List<String> {
        val head = entryHeadline(roadName)
        val dir = entryDirectionScreenText(directions)
        return if (dir.isBlank()) listOf(head) else listOf(head, dir)
    }

    /**
     * v0.91 (#1): 발니님 지정 진입 음성 — **`"○○고속도로 진입입니다. 일산·판교 방향으로 진입하세요."`**
     * 도로명이 없으면 `고속도로 진입입니다.`, 방면이 없으면 방면 문장은 생략한다(추측 금지).
     * 음성은 `방면` 접미를 쓴다(화면은 `방향`).
     */
    fun entryVoiceText(roadName: String?, directions: List<String>?): String {
        val n = roadName?.trim().orEmpty()
        val head = if (n.isBlank()) "고속도로 진입입니다." else "$n 진입입니다."
        val d = cleanDirections(directions)
        if (d.isEmpty()) return head
        val josa = if (d.size == 1) V53HighwayGuidancePolicy.josaRo(d[0]) else ""
        val phrase = if (d.size == 1) "${d[0]}${josa} 진입하세요." else "${d.joinToString("·")} 방면으로 진입하세요."
        return "$head $phrase"
    }

    /** 하단 경고 밴드 한 줄. */
    fun warningText(state: HighwayEntryState): String =
        if (state == HighwayEntryState.CAUTION) "! 고속도로 진입 주의" else ""

    /** 음성 문장 — 진입은 한 번, 주의는 짧게. */
    fun voiceText(state: HighwayEntryState): String = when (state) {
        HighwayEntryState.ENTER -> "고속도로 진입입니다."
        HighwayEntryState.CAUTION -> "고속도로 진입 주의하세요."
        HighwayEntryState.NONE -> ""
    }

    /** v0.91 (#1): 진입 상태일 때 도로명·방면까지 담은 음성 — ENTER 가 아니면 기존 [voiceText]. */
    fun voiceText(state: HighwayEntryState, roadName: String?, directions: List<String>?): String = when (state) {
        HighwayEntryState.ENTER -> entryVoiceText(roadName, directions)
        else -> voiceText(state)
    }
}

/**
 * v0.91 (#1): 고속도로·자동차전용도로·도시고속도로 **진입** 안내 상태 기계 — 스텝당 사전 1회 → 시점 1회.
 * 문형은 [HighwayEntryPolicy.entryVoiceText] 하나를 쓴다:
 * `"경인고속도로 진입입니다. 일산·판교 방향으로 진입하세요."`
 * 직전 진입이 먼저 오는 경우 거리 말머리를 붙인다(`"500m 앞 경인고속도로 진입입니다. …"`).
 */
class HighwayEntryVoiceTracker {
    private var stepIndex: Int = -1
    private val spoken = HashSet<String>()

    fun reset() {
        stepIndex = -1
        spoken.clear()
    }

    fun announce(
        index: Int,
        distM: Double,
        roadName: String,
        directions: List<String>,
        advanceRangeM: Double = 500.0,
        atTurnM: Double = 150.0
    ): String? {
        if (index != stepIndex) {
            stepIndex = index
            spoken.clear()
        }
        if (distM.isNaN() || distM < 0.0) return null
        return when {
            distM <= atTurnM -> {
                if (!spoken.add("at")) return null
                spoken.add("adv")
                HighwayEntryPolicy.entryVoiceText(roadName, directions)
            }
            distM <= advanceRangeM -> {
                if (!spoken.add("adv")) return null
                val head = V53HighwayGuidancePolicy.distancePhrase(distM)
                "$head 앞 ${HighwayEntryPolicy.entryVoiceText(roadName, directions)}"
            }
            else -> null
        }
    }
}
