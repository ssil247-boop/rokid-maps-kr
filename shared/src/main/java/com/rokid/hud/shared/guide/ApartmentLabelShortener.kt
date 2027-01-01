package com.rokid.hud.shared.guide

/**
 * v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): **긴 아파트 단지명 축약** — 순수 Kotlin.
 *
 * 발니님 요청(2027-01-01 16:48): *"아파트 그림과 이름표시(아파트 네임이 긴 경우 줄임말표시)"*.
 * 지도·안경 HUD 라벨 폭에 맞게 **말줄임(…) 없이** 짧고 알아보기 쉬운 이름으로 줄인다.
 *
 * 규칙(순서대로, 실제 원문에 있는 글자만 사용 — 지어내지 않는다):
 *  1. 괄호·대괄호·쉼표 부가정보 제거 (`(1단지)`, `[재건축]`, `, 인천` 등)
 *  2. 시·도 접두 제거 (`인천광역시 `, `서울특별시 `, 공백이 있는 `인천 ` 등)
 *  3. 군더더기 접미 반복 제거 (`아파트단지`, `아파트`, `단지`, `APT`, `1단지`, `2차` …)
 *  4. 일반 지구 명칭 제거 (`국제도시`, `신도시`, `택지개발지구`, `지구`)
 *  5. 공백 토큰 중 행정 접두(`서구`, `가정동` …) 제거
 *  6. 그래도 [maxLen] 자보다 길면:
 *     - 아파트 브랜드 토큰(자이·힐스테이트·푸르지오·래미안·더샵·포레나·한화포레나·반도유보라 …)이
 *       뒤쪽에 있으면 **브랜드부터** 남기고, 앞에 짧은 동네 이름(1~3자)이 있으면 함께 붙인다
 *       (예: `계양산반도유보라아이비파크` → `계양산반도유보라`, `인천청라국제도시한화포레나` → `한화포레나`)
 *     - 브랜드가 없으면 앞 [maxLen] 자만 남긴다(… 없음)
 */
object ApartmentLabelShortener {

    const val DEFAULT_MAX_CHARS = 8

    private val PAREN_SUFFIX = Regex("\\s*[(（\\[].*$")
    private val COMMA_SUFFIX = Regex("\\s*,.*$")
    private val CITY_PREFIX = Regex(
        "^(?:인천광역시|서울특별시|부산광역시|대구광역시|대전광역시|광주광역시|울산광역시|세종특별자치시|" +
            "경기도|강원특별자치도|강원도|충청북도|충청남도|전북특별자치도|전라북도|전라남도|" +
            "경상북도|경상남도|제주특별자치도|전남광주통합특별시)\\s*"
    )
    private val SHORT_CITY_PREFIX = Regex(
        "^(?:인천|서울|부산|대구|대전|광주|울산|수원|성남|고양|용인|안양|안산|부천|화성|김포|파주)\\s+"
    )
    private val PHASE_SUFFIX = Regex("\\s*제?\\d+\\s*(?:단지|차|블록|구역)\\s*$")
    private val ADMIN_WORDS = listOf(
        "아파트단지", "아파트상가", "아파트", "APT", "apt", "단지", "분양", "임대", "재건축"
    )
    private val DISTRICT_WORDS = listOf(
        "택지개발지구", "도시개발구역", "공공주택지구", "국제도시", "신도시", "지구"
    )
    private val ADMIN_TOKEN_SUFFIX = listOf("특별시", "광역시", "시", "도", "구", "군", "동", "읍", "면", "리")

    /** 브랜드 토큰(긴 것부터 먼저 찾는다 — `더샵` 보다 `송도더샵` 이 아니라 `포레나` 등). */
    private val BRANDS = listOf(
        "한화포레나", "e편한세상", "이편한세상", "힐스테이트", "롯데캐슬", "반도유보라",
        "호반베르디움", "중흥S클래스", "동원로얄듀크", "한신휴플러스", "신동아파밀리에",
        "제일풍경채", "대방노블랜드", "LH천년나무", "한양수자인", "삼성래미안", "코오롱하늘채",
        "푸르지오", "아이파크", "포레나", "아시아드", "편한세상", "써밋", "리슈빌", "파밀리에",
        "풍경채", "천년나무", "휴먼시아", "예가", "데시앙", "한내들", "미소지움", "블루밍",
        "래미안", "더샵", "자이", "SK뷰", "에스케이뷰", "우미린", "벽산", "한신", "현대홈타운",
        "두산위브", "신동아", "대우이안", "사랑으로", "수자인", "주공"
    ).sortedByDescending { it.length }

    /** 긴 아파트 단지명을 지도 라벨용으로 축약한다. 이름이 비면 빈 문자열. */
    fun shorten(raw: String, maxLen: Int = DEFAULT_MAX_CHARS): String {
        val limit = maxLen.coerceAtLeast(3)
        val original = raw.trim()
        if (original.isEmpty()) return ""
        var t = original
        t = PAREN_SUFFIX.replace(t, "").trim()
        t = COMMA_SUFFIX.replace(t, "").trim()
        t = CITY_PREFIX.replace(t, "").trim()
        t = SHORT_CITY_PREFIX.replace(t, "").trim()
        if (t.isEmpty()) t = original

        // 3) 군더더기 접미 + 단지·차수 반복 제거 (단지·차수 꼬리를 먼저 뗀다: `래미안1단지` → `래미안`)
        var guard = 0
        while (guard++ < 6) {
            val before = t
            t = PHASE_SUFFIX.replace(t, "").trim()
            for (w in ADMIN_WORDS) {
                if (t.endsWith(w) && t.length > w.length) {
                    t = t.dropLast(w.length).trim()
                    break
                }
            }
            if (t == before) break
        }
        if (t.isEmpty()) t = original

        // 4) 지구·도시 일반어 제거
        for (w in DISTRICT_WORDS) t = t.replace(w, "")
        t = t.trim()
        if (t.isEmpty()) t = original

        // 5) 공백 토큰 중 행정 접두(서구·가정동 …) 제거 — 브랜드로 시작하면 건드리지 않는다
        val brandAtStart = BRANDS.firstOrNull { t.startsWith(it) }
        val tokens = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.size > 1 && brandAtStart == null) {
            var i = 0
            while (i < tokens.size - 1 && ADMIN_TOKEN_SUFFIX.any { tokens[i].endsWith(it) } && tokens[i].length <= 5) i++
            t = tokens.drop(i).joinToString("")
        } else {
            t = tokens.joinToString("")
        }
        if (t.isEmpty()) t = original

        if (t.length <= limit) return t

        // 5-1) 붙여 쓴 행정 접두(서구가정동한신휴플러스 → 한신휴플러스) — 브랜드로 시작하지 않을 때만
        if (brandAtStart == null) {
            // (도/광역시는 지명 속 글자와 겹쳐 오절단 위험이 있어 뺀다 — 예: 계양산반도유보라)
            val adminPrefix = Regex("^(?:[가-힣]{1,4}(?:시|구|군|동|읍|면|리))(?=[가-힣]{3,})")
            val m = adminPrefix.find(t)
            if (m != null && m.range.first == 0) {
                val rest = t.substring(m.value.length)
                if (rest.length >= 2 && rest.length < t.length) t = rest
            }
        }
        if (t.length <= limit) return t

        // 6) 브랜드 토큰부터 남기기(앞 1~3자 동네 이름은 한도 안이면 함께)
        val brand = BRANDS.firstOrNull { t.contains(it) }
        if (brand != null) {
            val idx = t.indexOf(brand)
            val fromBrand = t.substring(idx)
            if (fromBrand.length <= limit) return fromBrand
            if (idx in 1..3 && idx + brand.length <= limit) return t.substring(0, idx) + brand
            return fromBrand.take(limit)
        }
        // 7) 브랜드가 없으면 앞 limit 자만(말줄임 없음)
        return t.take(limit)
    }
}
