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
        "고속도로에 진입", "고속 진입"
    )

    /** 주의 문구 — 고속도로 입구·분기점 이름이 안내에 나오는 표기 */
    private val CAUTION_TOKENS = listOf("IC", "JC", "나들목", "분기점", "고속도로", "고속도로 출구")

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
        if (t.contains("고속도로 출구") || t.contains("IC 출구")) return HighwayEntryState.NONE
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

    /** 하단 경고 밴드 한 줄. */
    fun warningText(state: HighwayEntryState): String =
        if (state == HighwayEntryState.CAUTION) "! 고속도로 진입 주의" else ""

    /** 음성 문장 — 진입은 한 번, 주의는 짧게. */
    fun voiceText(state: HighwayEntryState): String = when (state) {
        HighwayEntryState.ENTER -> "고속도로 진입입니다."
        HighwayEntryState.CAUTION -> "고속도로 진입 주의하세요."
        HighwayEntryState.NONE -> ""
    }
}
