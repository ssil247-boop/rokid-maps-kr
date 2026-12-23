package com.rokid.hud.shared.guide

import java.util.Locale

/**
 * v6.8 (F-01~05 / A-06): **고속도로 구간별 공식 제한속도** — 순수 계산(공용).
 *
 * 출처: **한국도로공사 「고속도로 구간별 제한속도」(공공데이터포털 15085958, 2026-05-08판 · 수정 2026-09-21)**
 *   · 이용허락 제한 없음(출처 표시) · 로그인 없이 CSV 다운로드 · 98행(노선명·시점부·종점부·구간길이·기점/종점 방향 kph).
 *   · 앱 자산 `phone/src/main/assets/highway_speed_limits_15085958.csv` 그대로 탑재(가짜 값 하드코딩 아님).
 *
 * 동작:
 *  - 현재 도로명(`경부고속도로` → 노선 `경부선`)과 경로 안내문(주변 IC/JC 이름)으로 해당 구간을 찾아
 *    공식 제한속도를 돌려준다.
 *  - 구간을 특정하지 못하면 노선 전체에서 **길이 가중 최빈값**을 쓴다(노선 기본값).
 *  - 출처·기준일은 [SOURCE]·[AS_OF] 로 화면(설정·정보)과 로그에 표시한다.
 */
data class HighwaySpeedRow(
    val routeName: String,
    val startName: String,
    val endName: String,
    val lengthKm: Double,
    /** 기점 방향(종점→기점) 제한속도 kph */
    val toStartKmh: Int,
    /** 종점 방향(기점→종점) 제한속도 kph */
    val toEndKmh: Int
)

object HighwaySpeedLimitPolicy {
    const val DATASET_ID = "15085958"
    const val AS_OF = "2026-05-08"
    const val SOURCE = "한국도로공사 「고속도로 구간별 제한속도」(공공데이터포털 15085958, 2026-05-08판)"
    const val ASSET_FILE = "highway_speed_limits_15085958.csv"

    fun parseCsv(text: String): List<HighwaySpeedRow> {
        val out = ArrayList<HighwaySpeedRow>()
        for ((idx, rawLine) in text.lines().withIndex()) {
            val line = rawLine.trim().trim('"')
            if (line.isEmpty()) continue
            if (idx == 0 && line.contains("노선명")) continue
            val p = line.split(",").map { it.trim().trim('"') }
            if (p.size < 6) continue
            val len = p[3].replace(",", "").toDoubleOrNull() ?: continue
            val a = p[4].filter { it.isDigit() }.toIntOrNull() ?: continue
            val b = p[5].filter { it.isDigit() }.toIntOrNull() ?: continue
            if (a !in 10..160 || b !in 10..160) continue
            out.add(HighwaySpeedRow(p[0].trim(), p[1].trim(), p[2].trim(), len, a, b))
        }
        return out
    }

    /** 도로명 → 노선 후보 키. `경부고속도로`→`경부`, `인천국제공항고속도로`→`인천국제공항`, `제2경인고속도로`→`제2경인`. */
    fun routeKeyOfRoadName(roadName: String?): String {
        var n = roadName?.trim().orEmpty().replace(" ", "")
        if (n.isEmpty()) return ""
        for (suf in listOf("고속도로", "고속화도로", "도시고속도로", "자동차전용도로")) {
            if (n.endsWith(suf)) { n = n.removeSuffix(suf); break }
        }
        return n
    }

    /**
     * v0.70 (속도-08): 도로명 이명·지선 별칭표 — 공식 CSV 의 노선명과 도로명이 다른 노선을 잇는다.
     *  예) 평택파주고속도로 → `평택화성 수원문산선`, 서울외곽순환고속도로 → `수도권제1순환선`,
     *      호남고속도로지선 → `호남선지선`.
     */
    private val ROUTE_ALIASES: Map<String, String> = mapOf(
        "평택파주" to "평택화성 수원문산선",
        "서울문산" to "평택화성 수원문산선",
        "서울외곽순환" to "수도권제1순환선",
        "인천공항" to "인천국제공항선",
        "인천국제공항" to "인천국제공항선",
        "용인서울" to "용인서울 오산화성선",
        "광주원주" to "제2영동선",
        "남해제1지선" to "남해제1지선",
        "남해제2지선" to "남해제2지선",
        "남해제1" to "남해제1지선",
        "남해제2" to "남해제2지선",
        "호남지선" to "호남선지선",
        "중앙지선" to "중앙선지선",
        "중부내륙지선" to "중부내륙선지선",
        "새만금포항지선" to "새만금포항선의지선"
    )

    /** `…선지선` 처럼 기본 노선에 파생된 지선 행인가(접두 오염 방지). */
    private fun isDerivedBranchRoute(rk: String): Boolean =
        rk.endsWith("선지선") || rk.endsWith("선의지선")

    /** 도로명에 맞는 노선 행들 — 별칭·정확 접두를 우선하고 파생 지선(`…선지선`)은 기본 노선에 섞지 않는다. */
    fun rowsForRoad(rows: List<HighwaySpeedRow>, roadName: String?): List<HighwaySpeedRow> {
        val key = routeKeyOfRoadName(roadName)
        if (key.isEmpty()) return emptyList()
        val compactKey = key.replace(" ", "")
        // 1) 별칭 — 도로명 → 공식 노선명
        val alias = ROUTE_ALIASES[compactKey]
        if (alias != null) {
            val a = alias.replace(" ", "")
            val aliasRows = rows.filter { r -> r.routeName.replace(" ", "").startsWith(a) }
            if (aliasRows.isNotEmpty()) return aliasRows
        }
        // 1-b) 도로명이 `…고속도로지선`·`…고속도로제N지선` 형태면 `…선지선`·`…제N지선` 노선을 찾는다.
        val roadCompact = roadName?.trim().orEmpty().replace(" ", "")
        if (roadCompact.endsWith("지선") && roadCompact.contains("고속도로")) {
            val before = roadCompact.substringBefore("고속도로")
            val afterHighway = roadCompact.substringAfter("고속도로").removeSuffix("지선") // "" 또는 "제1"
            val branchRows = rows.filter { r ->
                val rk = r.routeName.replace(" ", "")
                rk.startsWith(before) && rk.endsWith("지선") && (afterHighway.isEmpty() || rk.contains(afterHighway))
            }
            if (branchRows.isNotEmpty()) return branchRows
        }
        // 2) 정확 접두: 노선명이 key 로 시작하고 그 다음이 선/공백/괄호/끝 — 단 `…선지선` 파생은 제외
        val exact = rows.filter { r ->
            val rk = r.routeName.replace(" ", "")
            if (!rk.startsWith(compactKey)) return@filter false
            val rest = rk.substring(compactKey.length)
            if (rest.isEmpty()) return@filter true
            if (rest.startsWith("선지선") || rest.startsWith("선의지선")) return@filter false
            rest[0] in "선("
        }
        if (exact.isNotEmpty()) return exact
        // 3) key 가 노선명 안에 포함(단, 다른 노선의 접미와 겹치지 않게 최단 노선명 우선)
        val contains = rows.filter { it.routeName.replace(" ", "").contains(compactKey) }
        if (contains.isEmpty()) return emptyList()
        val minLen = contains.minOf { it.routeName.length }
        val shortest = contains.filter { it.routeName.length == minLen }
        val prefix = shortest.filter { it.routeName.replace(" ", "").startsWith(compactKey) }
        return if (prefix.isNotEmpty()) prefix else shortest
    }

    private fun normPlace(s: String): String =
        s.replace(" ", "").replace("인근", "").replace("부근", "")
            .replace("IC", "", ignoreCase = true).replace("JCT", "", ignoreCase = true)
            .replace("JC", "", ignoreCase = true).replace("TG", "", ignoreCase = true)

    /**
     * v0.70 (속도-01): 지명 대조 — 정규화 결과가 2자 이하인 짧은 지명(`울산IC`→`울산`)은
     * 문자열 부분일치 대신 **IC/JCT/TG 접미가 붙은 원문 토큰**으로만 대조한다(다른 지명·도로명 오매칭 차단).
     */
    private fun placeMatches(rawName: String, contextCompact: String): Boolean {
        val n = normPlace(rawName)
        if (n.length < 2) return false
        if (n.length <= 2) {
            val compactRaw = rawName.replace(" ", "").replace("인근", "").replace("부근", "")
            return contextCompact.contains(compactRaw, ignoreCase = true)
        }
        return contextCompact.contains(n)
    }

    /** 문맥 목록에서 이 지명이 처음 나타난 위치(없으면 -1). */
    private fun firstIndex(items: List<String>, rawName: String): Int {
        val n = normPlace(rawName)
        if (n.length < 2) return -1
        for ((i, c) in items.withIndex()) {
            if (placeMatches(rawName, c)) return i
        }
        return -1
    }

    private fun intLimit(raw: String, fallback: Int): Int {
        val n = raw.filter { it.isDigit() }.toIntOrNull() ?: return fallback
        return if (n in 60..130 && n % 10 == 0) n else fallback
    }

    /**
     * 공식 구간 제한속도 조회.
     * @param contextText 경로 안내문(주변 IC/JC 이름이 들어 있는 문자열들) — 구간을 특정하는 힌트.
     * @param defaultKmh 구간을 못 찾았을 때 노선 기본값이 없으면 쓸 값(기본 100).
     * @return 제한속도 kph, 모르면 -1.
     */
    fun resolveLimit(rows: List<HighwaySpeedRow>, roadName: String?, contextText: List<String> = emptyList(), defaultKmh: Int = 100): Int {
        val candidates = rowsForRoad(rows, roadName)
        if (candidates.isEmpty()) return -1
        // v0.70 (속도-01·07): 문맥은 **안내 지명만** — 도로명·방면 문자열은 호출부에서 빼고,
        //   한 항목(스텝)이 앞 지점에 해당한다는 전제로 순서를 유지한다.
        val items = contextText.map { it.replace(" ", "") }.filter { it.isNotEmpty() }
        val contextCompact = items.joinToString(" ")
        // 1) 구간 특정 — 시점/종점 지명이 안내문에 있으면 그 구간
        val scored = candidates.mapNotNull { r ->
            val s = placeMatches(r.startName, contextCompact)
            val e = placeMatches(r.endName, contextCompact)
            if (!s && !e) null else Triple(r, (if (s) 1 else 0) + (if (e) 1 else 0), e && !s)
        }
        if (scored.isNotEmpty()) {
            // 점수(두 지점 모두 겹침) 최대 → 동점이면 앞 지점이 종점인 행(진입 전 구간) 우선
            val best = scored.sortedWith(
                compareByDescending<Triple<HighwaySpeedRow, Int, Boolean>> { it.second }
                    .thenByDescending { it.third }
            ).first().first
            val iS = firstIndex(items, best.startName)
            val iE = firstIndex(items, best.endName)
            val hasStart = iS >= 0
            val hasEnd = iE >= 0
            val limit = when {
                hasStart && hasEnd -> {
                    // v0.70 (속도-06): 양 끝이 다 문맥에 있으면 **가장 가까운(먼저 나오는) 지점**을 기준으로 방향을 정한다.
                    //   오원4교(앞)·횡성휴게소(지난) → start 인 오원4교 방향 = 기점방향 80.
                    if (iS <= iE) best.toStartKmh else best.toEndKmh
                }
                hasStart -> best.toStartKmh
                hasEnd -> best.toEndKmh
                else -> maxOf(best.toStartKmh, best.toEndKmh)
            }
            return intLimit(limit.toString(), defaultKmh)
        }
        // 2) 노선 기본값 — 길이 가중 최빈값
        val weights = HashMap<Int, Double>()
        for (r in candidates) {
            weights[r.toStartKmh] = (weights[r.toStartKmh] ?: 0.0) + r.lengthKm
            weights[r.toEndKmh] = (weights[r.toEndKmh] ?: 0.0) + r.lengthKm
        }
        val mode = weights.maxByOrNull { it.value }?.key ?: return -1
        return intLimit(mode.toString(), defaultKmh)
    }
}
