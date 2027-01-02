package com.rokid.hud.shared.guide

/**
 * v0.85 (TRIPLE-ROAD-SIGN-BOX-01): **하단 3분할 우측(안내 칸) 맨 아래 안내 글자 — 도로표지판 스타일 상자** 정책.
 *
 * 발니님 요청(2026-12-28 06:11): *"하단 3분할 맨 오른쪽 안내 글자를 도로표지판 스타일(속이 빈 얇은 테두리 + 방향 화살표 + 거리 + 짧은 방면명 1~2줄)로 변경"*.
 *
 * 단색 녹색(#00FF66) HUD 라 채운 배경·굵은 글자는 번지고 눈부시다. 그래서
 *  - **속이 빈 얇은 테두리**(stroke [BORDER_STROKE_PX], 채우기 없음)만 그리고,
 *  - 왼쪽에 **방향 화살표**(중앙 안내 화살표와 같은 방향 — v0.85 화살표 뒤집힘 수정과 연동),
 *  - 오른쪽에 **거리 + 짧은 방면명**(8자 기준 1~2줄)만 둔다.
 * 상자는 항상 `HudRenderPolicy.tripleRoadRect` 안에만 머문다(다른 요소와 겹침 0px).
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`V085FixesTest`)로 검증한다.
 */
object TripleRoadSignPolicy {

    /** 한 줄에 들어가는 방면명 최대 글자 수(좁은 32% 칸 기준) */
    const val NAME_LINE_MAX_CHARS = 8

    /** 방면명 최대 줄 수 */
    const val NAME_MAX_LINES = 2

    /** 속이 빈 테두리 두께(px) — 얇게 그려 눈부심·번짐을 줄인다 */
    const val BORDER_STROKE_PX = 1.1f

    /** 테두리 라운드 반경(px) */
    const val BORDER_RADIUS_PX = 3f

    /** 이 높이(px) 이상이면 거리·방면명 2줄 배치(480×640 = 24px), 작으면 한 줄(480×480 ≈ 16.8px) */
    const val TWO_LINE_MIN_BOX_H = 21f

    /** 표지판 상자 내용 */
    data class SignSpec(
        /** `drawManeuverArrow` 에 넘길 방향 표기 — straight | slight_left | slight_right | left | right | uturn */
        val arrowManeuver: String,
        /** 거리 글자 — `180m` · `1.2km` · `바로 앞` · 빈 문자열 */
        val distance: String,
        /** 짧은 방면명 1~2줄 (빈 목록이면 이름 없음) */
        val nameLines: List<String>,
        /** v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 노선번호(OSM ref) — 없으면 빈 문자열(방패 생략) */
        val ref: String = ""
    ) {
        fun hasContent(): Boolean = distance.isNotBlank() || nameLines.isNotEmpty()
    }

    /** 안내 방향 표기 → 도로표지판 화살표 방향(중앙 화살표와 같은 SSOT: [CenterManeuverPolicy.key]). */
    fun arrowManeuver(maneuver: String?): String = when (CenterManeuverPolicy.key(maneuver)) {
        "left", "sharp_left" -> "left"
        "right", "sharp_right" -> "right"
        "slight_left" -> "slight_left"
        "slight_right" -> "slight_right"
        "uturn" -> "uturn"
        else -> "straight"
    }

    /**
     * 방면명 다듬기 — 앞머리 방향 동사·거리 꾸밈말·꼬리 `방면`/`까지`·구분자를 뗀다.
     * 예: `"좌회전 — 봉오대로"` → `"봉오대로"`, `"약 300m 앞 우회전"` → `""`(이름 없음), `"부평IC 출구 방면"` → `"부평IC 출구"`.
     */
    fun cleanName(raw: String?, lat: Double = Double.NaN, lng: Double = Double.NaN): String {
        var s = AdminRegionRenamePolicy.rename(raw, lat, lng)
        if (s.isEmpty()) return ""
        s = s.replace(
            Regex("^(좌회전|우회전|직진|유턴|급\\s*(좌|우)회전|왼쪽\\s*대각선\\s*방향|오른쪽\\s*대각선\\s*방향|대각선)\\s*[—\\-:·/]?\\s*"),
            ""
        )
        s = s.replace(Regex("^(약\\s*)?[0-9.]+\\s*(m|km|미터|킬로미터)\\s*(앞|후|뒤)?\\s*[—\\-:·/]?\\s*"), "")
        s = s.replace(Regex("\\s*방면$"), "")
        // v0.91 (#3 SIGN-TEXT-AUTO-FIT-WRAP-01): 화면은 이미 `OO 방향` 이라 끝 `방향` 이 중복돼 `["문학지하차도","방향"]` 고아 2줄을 만들었다.
        s = s.replace(Regex("\\s*방향$"), "")
        s = s.replace(Regex("\\s*까지$"), "")
        s = s.replace(Regex("^[—\\-:·/\\s]+|[—\\-:·/\\s]+$"), "")
        // 꾸밈말만 남은 경우(예: "우회전", "직진")는 방면명이 아니다
        if (s in setOf("좌회전", "우회전", "직진", "유턴", "대각선", "급좌회전", "급우회전")) return ""
        return s.trim()
    }

    /** v0.91 (#3): 고아 단어로 보는 짧은 토큰(2자 이하) — `방향`·`로` 만 남는 줄을 만들지 않는다. */
    const val MIN_LINE_CHARS = 3

    /** v0.91 (#3): 2줄일 때 둘째 줄이 2자 이하 고아 단어인가. */
    fun hasOrphanLine(lines: List<String>): Boolean =
        lines.size >= 2 && lines.drop(1).any { it.trim().replace("…", "").length in 1 until MIN_LINE_CHARS }

    /**
     * 짧은 방면명을 [maxChars] 자 기준 1~[NAME_MAX_LINES] 줄로 나눈다.
     * v0.91 (#3 SIGN-TEXT-AUTO-FIT-WRAP-01): **어절 단위 균형 분할** — 줄 길이 차 ≤ 2자, 고아 단어(2자 이하) 금지.
     *  - 공백 토큰이 2개 이상이면 어절을 통째로 나누는 지점 중 줄 길이 차가 가장 작은 곳을 고른다(둘째 줄 3자 이상).
     *  - 토큰 하나가 길거나 나눔이 마땅치 않으면 글자 수를 절반으로 나누고, 넘치면 끝을 `…` 로 말줄임.
     */
    fun nameLines(name: String, maxChars: Int = NAME_LINE_MAX_CHARS): List<String> {
        val n = name.trim()
        if (n.isEmpty()) return emptyList()
        if (n.length <= maxChars) return listOf(n)
        val tokens = n.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.size >= 2) {
            var best: List<String>? = null
            var bestDiff = Int.MAX_VALUE
            for (k in 1 until tokens.size) {
                val first = tokens.take(k).joinToString(" ")
                val second = tokens.drop(k).joinToString(" ")
                if (second.length < MIN_LINE_CHARS) continue
                if (first.length > maxChars * 2 || second.length > maxChars * 2) continue
                val diff = kotlin.math.abs(first.length - second.length)
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = listOf(first, second)
                }
            }
            if (best != null) return best.map { truncateLine(it, maxChars) }
        }
        // 토큰 하나(공백 없음) — 글자 수를 절반으로 균형 분할
        val cut = (n.length + 1) / 2
        val first = truncateLine(n.substring(0, cut).trim(), maxChars)
        val rest = truncateLine(n.substring(cut).trim(), maxChars)
        return if (rest.isEmpty()) listOf(first) else listOf(first, rest)
    }

    private fun truncateLine(s: String, maxChars: Int): String {
        val t = s.trim()
        if (t.length <= maxChars) return t
        return t.substring(0, (maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    /**
     * 표지판 내용 만들기 — 방면명 우선순위: 방면 라벨([dirLabel]) → 도로명([roadName]) → 안내 글자([fallbackText]).
     * 셋 다 방면명으로 쓸 수 없으면 이름 줄은 비고 거리·화살표만 남는다.
     */
    fun build(
        maneuver: String?,
        distanceText: String?,
        dirLabel: String?,
        roadName: String?,
        fallbackText: String?,
        /** v0.86: OSM `ref` 노선번호 — 없으면 빈 문자열(방패 생략) */
        ref: String = "",
        /** v0.92 (#2): IC/JC 출구 이름(`DoubleJctPolicy.exitLabel`) — 있으면 `○○ 방면` 보다 우선(지어내기 금지) */
        icLabel: String = "",
        /** v0.92 (#3): 행정명칭 현행화 좌표(모르면 NaN) */
        lat: Double = Double.NaN,
        lng: Double = Double.NaN,
        /**
         * v0.99 (#9 `v0.99-HWY-EXIT-FIRST-AND-AREA-OVER-POI-01`): 고속도로 출구의 **공식 지역 방면**
         * (`계양 방향`) — 출구명([icLabel])을 덮지 않고 둘째 줄에 함께 표시한다(예: `480m 부평IC` / `계양`).
         */
        areaLabel: String = ""
    ): SignSpec {
        val primary = sequenceOf(
            cleanName(icLabel, lat, lng), cleanName(dirLabel, lat, lng),
            cleanName(roadName, lat, lng), cleanName(fallbackText, lat, lng)
        )
            .firstOrNull { it.isNotBlank() }.orEmpty()
        val area = cleanName(areaLabel, lat, lng)
        val lines = if (primary.isNotBlank() && area.isNotBlank() && area != primary &&
            cleanName(icLabel, lat, lng).isNotBlank() && cleanName(icLabel, lat, lng) == primary
        ) {
            // 출구명 먼저, 공식 지역 방면은 둘째 줄 — 시설 POI 이름은 여기 들어오지 않는다(chooseDirectionName SSOT)
            nameLines(primary).take(1) + nameLines(area).take(NAME_MAX_LINES - 1)
        } else nameLines(primary)
        return SignSpec(
            arrowManeuver = arrowManeuver(maneuver),
            distance = distanceText?.trim().orEmpty(),
            nameLines = lines,
            ref = ref.trim().take(8)
        )
    }

    /** 상자 높이(px)에 맞춰 2줄 배치인가. */
    fun twoLineMode(boxH: Float): Boolean = boxH >= TWO_LINE_MIN_BOX_H

    /**
     * 상자 안에 그릴 글자 줄 목록.
     *  - 2줄 모드: 1번째 줄 = `거리 방면명1`(거리 없으면 방면명1만), 2번째 줄 = 방면명2(있을 때만).
     *  - 1줄 모드: `거리 방면명` 한 줄.
     */
    fun textRows(spec: SignSpec, boxH: Float): List<String> {
        val first = listOf(spec.distance, spec.nameLines.getOrNull(0).orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
        if (first.isBlank()) return emptyList()
        if (!twoLineMode(boxH)) return listOf(first)
        val second = spec.nameLines.getOrNull(1).orEmpty()
        return if (second.isNotBlank()) listOf(first, second) else listOf(first)
    }
}
