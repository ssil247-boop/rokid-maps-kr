package com.rokid.hud.shared.guide

/**
 * v0.69 (6): **현재 주행 위치·도로명 표시 정책** — 순수 함수.
 *
 *  - 고속도로 운행 시: 고속도로명 전체 표시 (`경부고속도로`, `인천국제공항고속도로` …).
 *  - 일반도로 운행 시: 시·도 + 시군구 + 동 (`인천 서구 가정동`, `서울 강남구 역삼동`).
 *  - 역지오코딩·Geocoder 결과가 없으면 기존 도로명으로 안전 폴백한다(지어내지 않는다).
 */
object LocationLabelPolicy {

    private val HIGHWAY_WORDS = listOf("고속도로", "고속국도", "고속화도로", "도시고속도로", "자동차전용도로")

    /** `고속도로` 성격의 도로명인가. */
    fun isHighwayName(name: String?): Boolean {
        val t = name?.trim().orEmpty()
        if (t.isEmpty()) return false
        return HIGHWAY_WORDS.any { t.contains(it) }
    }

    /**
     * 고속도로명을 표시용으로 정리한다.
     *  - 괄호·방향 표기(`(서울방향)` 등)를 떼고 `고속도로` 접미를 맞춘다. (`경부` → `경부고속도로`)
     *  - [roadName] 이 비면 [highwayGuide] (`경인고속도로 진입`, `서인천IC · 경인고속도로 진입 …`)에서
     *    고속도로 이름 토큰만 뽑는다.
     */
    fun formatHighwayName(roadName: String?, highwayGuide: String? = null): String {
        var name = cleanToken(roadName)
        if (name.isBlank()) {
            val tokens = highwayGuide.orEmpty().split('·', '—', '-', ',', '/')
                .flatMap { it.trim().split(Regex("\\s+")) }
            name = tokens.map { cleanToken(it) }.firstOrNull {
                it.isNotBlank() && (isHighwayName(it) || it.endsWith("고속") || it.endsWith("고속도로"))
            }.orEmpty()
        }
        if (name.isBlank()) return ""
        if (HIGHWAY_WORDS.any { name.contains(it) }) return name
        if (name.endsWith("고속")) return name + "도로"
        // `경부` 처럼 노선 이름만 있으면 `경부고속도로`
        return if (name.length in 2..10) "${name}고속도로" else name
    }

    /** 괄호·따옴표·안내 접미(`진입/진출/출구`)를 떼어낸다. */
    private fun cleanToken(raw: String?): String {
        var t = raw?.trim().orEmpty()
        t = t.replace(Regex("\\([^)]*\\)"), "").replace(Regex("\\[[^]]*]"), "").trim()
        t = t.removePrefix("약 ").trim()
        for (suffix in listOf("진입", "진출", "출구", "입구", "방면", "방향")) {
            if (t.endsWith(suffix) && t.length > suffix.length + 1) {
                t = t.removeSuffix(suffix).trim()
            }
        }
        return t
    }

    /**
     * 행정구역 표시를 `시·도 시군구 동` 형식으로 정리한다.
     *  - `인천광역시 서구 가정동` → `인천 서구 가정동`
     *  - `서울특별시 강남구 역삼동` → `서울 강남구 역삼동`
     *  - `경기도 수원시 영통구 영통동` → `경기 수원시 영통구 영통동`
     */
    fun formatAdminLabel(raw: String?): String {
        val tokens = raw?.trim().orEmpty().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""
        val out = ArrayList<String>(tokens.size)
        for ((i, tok) in tokens.withIndex()) {
            if (i == 0) {
                out.add(shortenRegion(tok))
            } else if (tok == "대한민국" || tok.matches(Regex("\\d+.*"))) {
                continue
            } else {
                out.add(tok)
            }
        }
        return out.joinToString(" ")
    }

    /** 시·도 이름 축약: `인천광역시`→`인천`, `서울특별시`→`서울`, `경기도`→`경기`, `제주특별자치도`→`제주`. */
    fun shortenRegion(token: String): String {
        val t = token.trim()
        val suffixes = listOf(
            "특별자치시", "특별자치도", "특별시", "광역시", "도"
        )
        for (s in suffixes) {
            if (t.endsWith(s) && t.length > s.length) return t.removeSuffix(s)
        }
        return t
    }

    /**
     * 역지오코딩 응답에서 시·도/시군구/동을 합쳐 행정구역 표시를 만든다.
     * 빈 조각은 건너뛰고, 첫 조각(시·도)만 축약한다.
     */
    fun composeAdminLabel(region1: String?, region2: String?, region3: String?): String {
        val parts = listOf(region1, region2, region3).map { it?.trim().orEmpty() }.filter { it.isNotBlank() }
        if (parts.isEmpty()) return ""
        return formatAdminLabel(parts.joinToString(" "))
    }

    /**
     * 지오코더 주소 한 줄(`대한민국 인천광역시 서구 가정동 123-4` 등)에서 시·도/구·동을 뽑는다.
     * 도로명(`가정로`)·번호 토큰은 행정동이 아니므로 건너뛴다.
     */
    fun parseAdminFromAddressLine(line: String?): String {
        val tokens = line?.replace(",", " ")?.trim().orEmpty().split(Regex("\\s+"))
            .filter { it.isNotBlank() && it != "대한민국" }
        if (tokens.isEmpty()) return ""
        val out = ArrayList<String>()
        val first = tokens.firstOrNull() ?: return ""
        if (!first.matches(Regex("\\d+.*"))) out.add(shortenRegion(first))
        for (tok in tokens.drop(1)) {
            if (tok.matches(Regex("\\d+.*"))) continue
            if (tok.endsWith("로") || tok.endsWith("길") || tok.endsWith("대로")) continue
            if (tok.endsWith("동") || tok.endsWith("읍") || tok.endsWith("면") ||
                (tok.endsWith("가") && tok.length <= 3)) {
                if (!out.contains(tok)) out.add(tok)
            } else if (tok.endsWith("구") || tok.endsWith("군") || tok.endsWith("시")) {
                if (!out.contains(tok)) out.add(tok)
            }
            if (out.size >= 3) break
        }
        return out.joinToString(" ")
    }

    /**
     * 지금 위치 표시 — 고속도로면 고속도로명, 일반도로면 행정구역(`인천 서구 가정동`)을 우선하고
     * 없으면 기존 도로명으로 폴백한다.
     */
    fun locationLabelFor(
        roadClass: String?,
        roadName: String?,
        adminLabel: String? = null,
        highwayGuide: String? = null
    ): String {
        val highway = roadClass?.trim()?.lowercase() == "highway" || isHighwayName(roadName)
        return if (highway) {
            formatHighwayName(roadName, highwayGuide)
        } else {
            formatAdminLabel(adminLabel).ifBlank { roadName?.trim().orEmpty() }
        }
    }
}
