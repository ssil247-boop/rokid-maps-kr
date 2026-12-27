package com.rokid.hud.shared.guide

/**
 * v0.83 (MAP-SUBWAY-GOV-ICON-01): 지도 위 **지하철역 · 관공서 · 랜드마크 작은 아이콘 + 작은 이름** 정책 — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-27 17:45 · 17:58): *"지도에 지하철역·관공서·랜드마크를 작은 아이콘(그림) + 작은 이름과 함께 표시"*.
 *
 * - 지하철역: 열차/M 마크 (역명)
 * - 관공서: 청사 기둥 아이콘 (시청·구청·동행정복지센터·경찰서·소방서·우체국 등)
 * - 랜드마크: 별/타워/기념물 (별 모양)
 *
 * 폰 지도(osmdroid 마커)와 안경 HUD(단색 `#00FF66` 미니맵·전체지도)가 같은 분류를 쓴다.
 * 아이콘·이름은 화면 크기에 맞춘 **작은 고정 크기**이며, 회전(Heading-Up) 중에도 똑바로(upright) 그린다 —
 * 안경은 회전 밖 좌표계에서 그리고, 폰은 osmdroid 마커가 항상 upright 다.
 */
object MapPoiIconPolicy {

    const val SUBWAY = "subway"
    const val GOV = "gov"
    const val LANDMARK = "landmark"
    const val NONE = ""

    /** 글자 크기(px) — 폰·안경 공통 기준(작게) */
    const val ICON_SIZE_DP = 9f
    const val LABEL_TEXT_SIZE_PX = 9f

    private val GOV_WORDS = listOf(
        "시청", "구청", "군청", "동행정복지센터", "행정복지센터", "주민센터", "경찰서", "지구대", "파출소",
        "소방서", "우체국", "법원", "검찰", "세무서", "국민센터", "정부", "출입국", "병무청", "교육청"
    )
    private val LANDMARK_WORDS = listOf(
        "타워", "전망대", "기념관", "기념비", "기념탑", "성문", "궁", "박물관", "미술관", "광장",
        "대교", "스타디움", "경기장", "랜드마크", "타운", "아이파크", "랜드마크타워", "별"
    )

    /** 랜드마크 아이콘을 그릴 분류인가 — 그림만 있는 곳(교차로·정류장 등)은 [NONE]. */
    fun category(kind: String?, name: String?): String {
        val k = kind?.trim()?.lowercase().orEmpty()
        val n = name?.trim().orEmpty()
        if (k == "station" || k == "subway") return SUBWAY
        if (k == "townhall" || k == "police" || k == "fire" || k == "government" || k == "hospital" || k == "post_office") return GOV
        if (k == "famous") return LANDMARK
        if (n.contains("지하철") || n.endsWith("역") && n.length in 2..10 && !n.endsWith("기차역") && !n.contains("초등학교")) return SUBWAY
        if (GOV_WORDS.any { n.contains(it) }) return GOV
        if (LANDMARK_WORDS.any { n.contains(it) }) return LANDMARK
        return NONE
    }

    /** 그림 모양 키 — HudView·폰 마커가 같은 이름으로 도형을 고른다. */
    fun glyph(kind: String?, name: String?): String = when (category(kind, name)) {
        SUBWAY -> "subway_m"
        GOV -> "gov_pillar"
        LANDMARK -> "landmark_star"
        else -> ""
    }

    /**
     * 겹침 회피(클러스터링) — 같은 종류가 가까우면 하나만 남긴다.
     * [minSepPx] 안에 이미 같은 분류 아이콘이 있으면 건너뛴다.
     */
    fun thin(
        items: List<Triple<Float, Float, String>>,
        minSepPx: Float = 22f
    ): List<Triple<Float, Float, String>> {
        val out = ArrayList<Triple<Float, Float, String>>()
        for (it in items) {
            if (out.any { prev -> prev.third == it.third && kotlin.math.abs(prev.first - it.first) < minSepPx && kotlin.math.abs(prev.second - it.second) < minSepPx }) continue
            out.add(it)
        }
        return out
    }
}
