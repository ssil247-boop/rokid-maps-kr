package com.rokid.hud.phone

/**
 * v0.91 (#1 HIGHWAY-EXPRESSWAY-ENTRY-SIGN-CLARITY-01): 서울·수도권 **도시고속도로·자동차전용도로 이름 단일 출처**.
 * RoadClass(고속 판정)·V53(고속 안내 판정)·HighwayEntryPolicy(진입 문구 판정)가 모두 이 목록을 쓴다.
 */
object CityExpresswayNames {
    val ALL: List<String> = listOf(
        "강변북로", "올림픽대로", "자유로", "북부간선도로", "동부간선도로", "서부간선도로",
        "남부순환로", "내부순환로", "언주로 지하차도", "수도권제1순환", "수도권제2순환",
        "신월여의지하도로",
        // v0.95 (#12 CITY-EXPRESSWAY-NAMES-NATIONWIDE-01): 전국 도시고속·자동차전용도로 공식 명칭 추가
        //   (수도권 밖 비-TMAP 경로에서도 도시고속 진입을 HIGHWAY 로 분류하기 위함)
        "강남순환로", "분당수서로",
        // 부산
        "번영로", "관문대로", "동서고가로", "충장고가로", "강변대로",
        // 대구
        "신천대로", "앞산순환로",
        // 대전
        "갑천도시고속도로"
    )

    /** v0.91: 구식 표기(`동부간선로`·`서부간선로`)도 같은 도로로 인정한다. */
    val ALIASES: List<String> = listOf("동부간선로", "서부간선로")

    fun contains(name: String?): Boolean {
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return false
        return ALL.any { n.contains(it) } || ALIASES.any { n.contains(it) }
    }
}

/**
 * v2.27 **고속도로 / 일반도로 구분**.
 *
 * 사용자 요청(2026-12-18): *"고속도로 구분"*
 *
 * 지금까지 앱은 주행 중인 도로가 고속도로인지 일반도로인지 구분하지 않아
 *  - 안경 HUD·폰 화면에 `고속도로` 표시가 없었고,
 *  - 음성 안내 거리(일반도로 300m / 고속도로 500m)를 나눌 수 없었고,
 *  - 옆 일반도로의 제한속도를 고속도로 구간에 그대로 쓰는 오인이 있었다.
 *
 * 이 파일은 그 구분을 **안드로이드에 의존하지 않는 순수 규칙**으로 만든다(단위 테스트 대상).
 *
 * 판별 근거(우선순위):
 *  1. 경로 스텝에 붙은 도로 구분([NavigationStep.roadClass]) — TMAP LineString `roadType` 파싱 결과
 *  2. 경로 스텝에 붙은 도로명([NavigationStep.roadName]) — TMAP LineString `name`, OSRM `name`
 *  3. 스텝 안내문구(`고속도로 진입 — 경부고속도로`, `고속도로 출구 — 판교IC` 등)
 *
 * 도로명 판정은 **`고속`·`자동차전용` 글자**와 자동차전용 간선도로 이름만 인정한다.
 * (`중앙대로`·`호남선` 같은 일반도로 이름을 고속도로로 잘못 잡지 않기 위해서다)
 */
enum class RoadClass(val key: String, val labelKo: String) {
    /** 고속도로·고속국도·자동차전용도로(도시고속화도로 포함) */
    HIGHWAY("highway", "고속도로"),
    /** 일반도로 */
    GENERAL("general", "일반도로");

    val isHighway: Boolean get() = this == HIGHWAY

    companion object {
        /** 프로토콜·저장 문자열(`highway` | `general`) → [RoadClass]. 모르는 값은 null. */
        fun fromKey(key: String?): RoadClass? = when (key?.trim()?.lowercase()) {
            HIGHWAY.key -> HIGHWAY
            GENERAL.key -> GENERAL
            else -> null
        }
    }
}

object HighwayClassifier {

    /** 도로 종류·이름에 들어 있는 고속 표기 — 이 글자가 있으면 고속도로·자동차전용도로다. */
    private val HIGHWAY_TOKENS = listOf("고속도로", "고속국도", "고속화도로", "고속화", "고속", "자동차전용", "민자고속")

    /** 일반도로 표기 — 명시되어 있으면 고속으로 보지 않는다. */
    private val GENERAL_TOKENS = listOf("일반도로", "이면도로", "골목", "보행자", "보도")

    /**
     * 자동차전용 간선도로 이름 — `고속` 글자가 없어도 고속도로와 같은 기준(자동차전용도로)으로 본다.
     * 사용자 요구("고속도로 구분")의 대상에 자동차전용도로가 포함된다.
     */
    /**
     * v0.91 (#1): 도시고속도로·자동차전용도로 이름 **단일 출처** — [HighwayClassifier.AUTO_ONLY_ROAD_NAMES] 와
     * [V53HighwayGuidancePolicy.CITY_EXPRESSWAY_NAMES] 가 서로 달라 진입 판정·고속 안내 판정이 빗나가던 문제를 막는다(동부간선도로 = 정식 명칭).
     */
    val AUTO_ONLY_ROAD_NAMES = CityExpresswayNames.ALL

    /** 제한속도만 보고 고속도로로 보는 하한(자동차전용도로 90km/h). */
    const val HIGHWAY_SPEED_LIMIT_MIN_KMH = 90

    /** TMAP `roadType` 문자열 → 도로 구분. 모르는 값·빈 값은 null. */
    fun fromTmapRoadType(roadType: String?): RoadClass? {
        val t = roadType?.trim().orEmpty()
        if (t.isEmpty()) return null
        if (GENERAL_TOKENS.any { t.contains(it) }) return RoadClass.GENERAL
        if (HIGHWAY_TOKENS.any { t.contains(it) }) return RoadClass.HIGHWAY
        // TMAP `roadType` 은 문자열(고속도로/도시고속도로/일반도로)이 표준이지만, 응답에 따라
        // 숫자 코드가 올 수 있다. 0·1(고속도로·도시고속도로)만 고속으로 본다.
        return when (t) {
            "0", "1" -> RoadClass.HIGHWAY
            "2", "3", "4", "5" -> RoadClass.GENERAL
            else -> null
        }
    }

    /** 도로명 하나로 판정 — `경부고속도로`, `수도권제1순환고속도로`, `강변북로`, `인주대로` … */
    fun fromRoadName(roadName: String?): RoadClass? {
        val name = roadName?.trim().orEmpty()
        if (name.isEmpty()) return null
        if (GENERAL_TOKENS.any { name.contains(it) }) return RoadClass.GENERAL
        if (HIGHWAY_TOKENS.any { name.contains(it) }) return RoadClass.HIGHWAY
        if (AUTO_ONLY_ROAD_NAMES.any { name.contains(it) }) return RoadClass.HIGHWAY
        // 이름이 있는데 고속도로 이름이 아니라면 일반도로다(`인주대로`, `낙생로` …).
        return RoadClass.GENERAL
    }

    /** 안내문구로 판정 — `고속도로 진입 — 경부고속도로`, `고속도로 출구 — 판교IC`. */
    fun fromInstruction(instruction: String?): RoadClass? {
        val text = instruction?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (GENERAL_TOKENS.any { text.contains(it) }) return RoadClass.GENERAL
        if (HIGHWAY_TOKENS.any { text.contains(it) }) return RoadClass.HIGHWAY
        if (AUTO_ONLY_ROAD_NAMES.any { text.contains(it) }) return RoadClass.HIGHWAY
        return null
    }

    /**
     * 스텝 하나의 도로 구분.
     * @return 판정 불가면 null(이때는 [roadClassAt] 이 앞뒤 스텝으로 보완한다)
     */
    fun classifyStep(step: NavigationStep?): RoadClass? {
        if (step == null) return null
        RoadClass.fromKey(step.roadClass)?.let { return it }
        fromRoadName(step.roadName)?.let { return it }
        fromInstruction(step.instruction)?.let { return it }
        return null
    }

    /**
     * 지금 주행 중인 구간의 도로 구분 — 현재 스텝 → 지나온 스텝(최대 3개) 순으로 본다.
     * 고속도로에 한 번 들어가면 다음 일반도로 스텝이 명시될 때까지 고속도로로 유지된다
     * (램프·터널처럼 도로명이 비는 스텝에서 배지가 깜빡이지 않게).
     */
    fun roadClassAt(steps: List<NavigationStep>, index: Int): RoadClass {
        if (steps.isEmpty()) return RoadClass.GENERAL
        val safe = index.coerceIn(0, steps.size - 1)
        classifyStep(steps.getOrNull(safe))?.let { return it }
        for (back in 1..3) {
            classifyStep(steps.getOrNull(safe - back))?.let { return it }
        }
        return RoadClass.GENERAL
    }

    /** 지금 주행 중인 도로명(모르면 빈 문자열) — 배지 옆에 함께 보여 준다. */
    fun roadNameAt(steps: List<NavigationStep>, index: Int): String {
        if (steps.isEmpty()) return ""
        val safe = index.coerceIn(0, steps.size - 1)
        for (back in 0..3) {
            val name = steps.getOrNull(safe - back)?.roadName?.trim().orEmpty()
            if (name.isNotEmpty()) return name
        }
        return ""
    }

    /** 제한속도만으로 고속도로 여부를 보정한다(근거가 전혀 없을 때만 부른다). */
    fun fromSpeedLimit(limitKmh: Int): RoadClass? =
        if (limitKmh >= HIGHWAY_SPEED_LIMIT_MIN_KMH) RoadClass.HIGHWAY else null

    /** 고속도로 기본 제한속도(km/h) — 조회값을 믿을 수 없을 때 쓴다. */
    const val HIGHWAY_DEFAULT_SPEED_LIMIT_KMH = 100

    /**
     * 고속도로 구간에서 옆 일반도로의 낮은 제한속도를 그대로 쓰지 않도록 보정한다.
     *
     * 고속도로 기본 제한속도는 편도 100km/h(경찰청 고시 100~110)이고, 도심 고속화도로는 80~90km/h 다.
     * 그래서 **80km/h 미만으로 읽힌 값은 버리고 고속도로 기본값([HIGHWAY_DEFAULT_SPEED_LIMIT_KMH])을 쓴다**
     * (옆 골목·램프·이면도로 제한속도 오인 방지). 일반도로는 조회값을 그대로 쓴다.
     *
     * @param measuredKmh 조회된 제한속도(-1이면 모름)
     * @param roadClass 지금 구간의 도로 구분
     * @return 표시·과속 판정에 쓸 제한속도. 일반도로에서 모르면 -1.
     */
    fun effectiveSpeedLimitKmh(measuredKmh: Int, roadClass: RoadClass): Int {
        if (!roadClass.isHighway) return measuredKmh
        // v6.0 H1-07: 도시고속화도로·구간단속의 70km/h 제한이 100으로 덮이던 문제 — 측정값 70~130은 신뢰한다.
        // v0.83 (HIGHWAY-UNDER70-OVERWRITE-FIX-01): 올림픽대로·강변북로·내부순환로 같은 도시고속·자동차전용도로의
        //   50·60km/h 실측 제한도 존중한다(예전에는 70 미만을 전부 100으로 덮었다).
        //   램프·옆 골목 오인(30 이하·-1·130 초과)만 기본 100으로 보정.
        return if (measuredKmh in HIGHWAY_MIN_TRUSTED_LIMIT_KMH..130) measuredKmh else HIGHWAY_DEFAULT_SPEED_LIMIT_KMH
    }

    /** v0.83: 고속도로 분류에서 실측값을 그대로 믿는 최소 제한속도(도시고속 50·60 포함). */
    const val HIGHWAY_MIN_TRUSTED_LIMIT_KMH = 50

    // ── 음성 안내 거리 (사전 안내 / 시점 안내) ─────────────────────────────
    //  일반도로: 약 300m 전 1회 → 50m 안 1회
    //  고속도로: 약 500m 전 1회 → 150m 안 1회
    //  고속도로 분기(IC·JC·분기점): 약 1km 전 1회 → 150m 안 1회

    const val GENERAL_ADVANCE_M = 300.0
    const val GENERAL_AT_TURN_M = 50.0
    const val HIGHWAY_ADVANCE_M = 500.0
    const val HIGHWAY_AT_TURN_M = 150.0
    const val HIGHWAY_FORK_ADVANCE_M = 1000.0

    /** 안내 거리 묶음 — 사전 안내 거리(m)와 시점 안내 거리(m). */
    data class VoiceDistances(val advanceM: Double, val atTurnM: Double)

    /**
     * 스텝·도로 구분에 맞는 음성 안내 거리.
     * @param fork 고속도로 분기·진출(IC·JC·램프·갈림길)인지
     */
    fun voiceDistances(roadClass: RoadClass, fork: Boolean): VoiceDistances = when {
        roadClass.isHighway && fork -> VoiceDistances(HIGHWAY_FORK_ADVANCE_M, HIGHWAY_AT_TURN_M)
        roadClass.isHighway -> VoiceDistances(HIGHWAY_ADVANCE_M, HIGHWAY_AT_TURN_M)
        else -> VoiceDistances(GENERAL_ADVANCE_M, GENERAL_AT_TURN_M)
    }
}
