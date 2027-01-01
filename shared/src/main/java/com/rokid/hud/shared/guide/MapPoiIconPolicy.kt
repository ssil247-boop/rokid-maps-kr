package com.rokid.hud.shared.guide

/**
 * v0.83 (MAP-SUBWAY-GOV-ICON-01): 지도 위 **지하철역 · 관공서 · 랜드마크 작은 아이콘 + 작은 이름** 정책 — 순수 Kotlin.
 * v0.87 (MAP-SCHOOL-ICONS-LABELS-01): 발니님 지시(2026-12-28 13:01) *"교명·시설명 텍스트 라벨은 빼고 미니 아이콘만 표시"* —
 *   지도 장소 아이콘은 **그림(아이콘)만** 그린다([showsLabel] 항상 false). 시설 성격별로 직관적인 선화 아이콘을 구분한다:
 *   - 초·중·고 → 학교(건물+깃발)
 *   - 경찰서·지구대·파출소 → 경찰모(모자)
 *   - 소방서 → 소방헬멧
 *   - 시청·구청·행정복지센터·우체국 등 관공서 → 청사 기둥
 *   - 병원 → 십자가
 *   - 지하철역 → 전철
 *   - 랜드마크 → 별
 *
 * 폰 지도(osmdroid 마커)와 안경 HUD(단색 `#00FF66` 미니맵·전체지도)가 같은 분류·그림 키를 쓴다.
 * 회전(Heading-Up) 중에도 똑바로(upright) 그린다.
 */
object MapPoiIconPolicy {

    const val SUBWAY = "subway"
    const val POLICE = "police"
    const val FIRE = "fire"
    const val SCHOOL = "school"
    const val HOSPITAL = "hospital"
    const val GOV = "gov"
    const val LANDMARK = "landmark"
    /** v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): 주요 아파트 단지 — 건물 픽토그램 + 축약 이름 */
    const val APARTMENT = "apartment"
    const val NONE = ""

    /** 글자 크기(px) — v0.87: 지도 아이콘에는 글자를 쓰지 않는다(참고용 상수 유지). */
    const val ICON_SIZE_DP = 9f
    const val LABEL_TEXT_SIZE_PX = 9f

    private val SCHOOL_WORDS = listOf("초등학교", "중학교", "고등학교", "특수학교", "학교")
    private val POLICE_WORDS = listOf("경찰서", "지구대", "파출소", "경찰청")
    private val FIRE_WORDS = listOf("소방서", "소방본부", "119안전센터", "소방")
    private val HOSPITAL_WORDS = listOf("병원", "의료원", "보건소", "응급실", "의원")
    private val GOV_WORDS = listOf(
        "시청", "구청", "군청", "동행정복지센터", "행정복지센터", "주민센터",
        "우체국", "법원", "검찰", "세무서", "국민센터", "정부", "출입국", "병무청", "교육청"
    )
    private val LANDMARK_WORDS = listOf(
        "타워", "전망대", "기념관", "기념비", "기념탑", "성문", "박물관", "미술관", "광장",
        "스타디움", "경기장", "랜드마크"
    )
    private val LANDMARK_SUFFIX = listOf("대교", "궁", "타운")

    /**
     * 아이콘 분류 — 그림이 있는 곳만. 교차로·일반 상점 등은 [NONE].
     * v0.87: 경찰·소방·학교·병원을 관공서/랜드마크와 분리해 직관적인 그림을 그린다.
     */
    fun category(kind: String?, name: String?): String {
        val k = kind?.trim()?.lowercase().orEmpty()
        val n = name?.trim().orEmpty()
        if (k == "station" || k == "subway") return SUBWAY
        if (k == "police" || POLICE_WORDS.any { n.contains(it) }) return POLICE
        if (k == "fire" || FIRE_WORDS.any { n.contains(it) }) return FIRE
        if (k == "school" || (n.contains("학교") && !n.contains("대학교") && !n.contains("학교앞"))) return SCHOOL
        if (k == "hospital" || HOSPITAL_WORDS.any { n.contains(it) }) return HOSPITAL
        if (k == "townhall" || k == "government" || k == "post_office" || GOV_WORDS.any { n.contains(it) }) return GOV
        if (k == "famous") return LANDMARK
        // v0.97 (#3): OSM 에서 온 실제 아파트 단지 — 건물 픽토그램 + 축약 이름
        if (k == ApartmentPoiPolicy.KIND || k == "apartments" || k == "residential") return APARTMENT
        if (n.contains("지하철") || n.endsWith("역") && n.length in 2..10 && !n.endsWith("기차역") && !n.contains("초등학교")) return SUBWAY
        if (n.endsWith("아파트") || n.endsWith("아파트단지")) return APARTMENT
        if (LANDMARK_WORDS.any { n.contains(it) }) return LANDMARK
        if (LANDMARK_SUFFIX.any { n.endsWith(it) } && n.length in 2..10) return LANDMARK
        return NONE
    }

    /** 그림 모양 키 — HudView·폰 마커가 같은 이름으로 도형을 고른다. */
    fun glyph(kind: String?, name: String?): String = when (category(kind, name)) {
        SUBWAY -> "subway_m"
        POLICE -> "police_cap"
        FIRE -> "fire_helmet"
        SCHOOL -> "school_flag"
        HOSPITAL -> "hospital_cross"
        GOV -> "gov_pillar"
        LANDMARK -> "landmark_star"
        APARTMENT -> "apartment_building"
        else -> ""
    }

    /**
     * v0.90 (#2 MAP-LANDMARK-SHORT-LABEL-01): 지도 시설 아이콘 옆 **약칭 라벨**을 다는 분류.
     * v0.87 의 "그림만" 원칙은 유지하되, 그림만으로는 구분이 헷갈리는 분류(경찰·소방·학교·병원·관공서)만
     * 짧은 이름을 붙인다. 지하철(전철 그림)·랜드마크(별)는 그림이 분명하므로 글자를 달지 않는다.
     * (현재 데이터 분류는 이 7종뿐 — 주유소·충전소·약국·주차장·편의점·카페·대학교·도서관은 데이터가 없다)
     */
    fun showsLabel(category: String?): Boolean = when (category?.trim()?.lowercase()) {
        POLICE, FIRE, SCHOOL, HOSPITAL, GOV -> true
        // v0.97 (#3): 아파트는 발니님 요청대로 그림 + 축약 이름을 함께 단다
        APARTMENT -> true
        else -> false
    }

    /** 약칭 라벨 최대 글자 수(px 아님, 글자 수) */
    const val SHORT_LABEL_MAX_CHARS = 5

    /**
     * v0.90 (#2): 지도 아이콘 옆에 쓸 **약칭 이름** — 시설 종류 접미사를 줄여 5자 안으로 맞춘다.
     * 예: `삼산초등학교` → `삼산초`, `삼산경찰서` → `삼산경찰`, `계산1동행정복지센터` → `계산1동`.
     * 분류가 [showsLabel] 대상이 아니거나 이름이 비면 빈 문자열(지어내지 않는다).
     */
    fun shortLabel(category: String?, name: String?): String {
        if (!showsLabel(category)) return ""
        val raw = name?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        // v0.97 (#3): 아파트는 긴 단지명 축약 정책(브랜드·행정 접두 제거, 말줄임 없음)을 그대로 쓴다
        if (category?.trim()?.lowercase() == APARTMENT) return ApartmentLabelShortener.shorten(raw)
        var s = raw
        // 1) 긴 접미사를 짧은 말로 줄인다(초·중·고교는 학교 이름을 가장 앞 글자로 남긴다)
        val repl = listOf(
            "초등학교" to "초", "중학교" to "중", "고등학교" to "고", "특수학교" to "특수",
            "경찰청" to "경찰", "경찰서" to "경찰", "지구대" to "", "파출소" to "",
            "소방본부" to "소방", "소방서" to "소방", "119안전센터" to "119",
            "행정복지센터" to "", "주민센터" to "", "보건소" to "보건", "의료원" to "병원"
        )
        for ((k, v) in repl) {
            if (s.endsWith(k) && s.length > k.length) { s = s.removeSuffix(k) + v; break }
        }
        s = s.trim()
        if (s.isEmpty()) return ""
        return if (s.length <= SHORT_LABEL_MAX_CHARS) s else s.take(SHORT_LABEL_MAX_CHARS)
    }
}
