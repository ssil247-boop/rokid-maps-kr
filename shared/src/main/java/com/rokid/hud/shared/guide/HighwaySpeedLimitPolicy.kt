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

    /** 도로명에 맞는 노선 행들 — 접두 일치(`제2경인`은 `제2경인선`, `경인`은 `경인선`만)을 우선한다. */
    fun rowsForRoad(rows: List<HighwaySpeedRow>, roadName: String?): List<HighwaySpeedRow> {
        val key = routeKeyOfRoadName(roadName)
        if (key.isEmpty()) return emptyList()
        // 정확 접두: 노선명이 key 로 시작하고 그 다음이 선/공백/괄호/끝
        val exact = rows.filter { r ->
            val rk = r.routeName.replace(" ", "")
            rk.startsWith(key) && (rk.length == key.length || rk[key.length] in "선(" || rk.length > key.length && rk[key.length] == '(')
        }
        if (exact.isNotEmpty()) return exact
        // `중부내륙` → `중부내륙선` 등 key 가 노선명 안에 포함(단, 다른 노선의 접미와 겹치지 않게 최단 노선명 우선)
        val contains = rows.filter { it.routeName.replace(" ", "").contains(key) }
        if (contains.isEmpty()) return emptyList()
        val minLen = contains.minOf { it.routeName.length }
        val shortest = contains.filter { it.routeName.length == minLen }
        // 같은 길이에 `중앙선`·`중앙선지선` 처럼 더 긴 파생이 섞이면 접두 그룹만
        val prefix = shortest.filter { it.routeName.replace(" ", "").startsWith(key) }
        return if (prefix.isNotEmpty()) prefix else shortest
    }

    private fun normPlace(s: String): String =
        s.replace(" ", "").replace("인근", "").replace("부근", "")
            .replace("IC", "", ignoreCase = true).replace("JCT", "", ignoreCase = true)
            .replace("JC", "", ignoreCase = true).replace("TG", "", ignoreCase = true)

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
        val contextCompact = contextText.joinToString(" ").replace(" ", "")
        // 1) 구간 특정 — 시점/종점 이름이 안내문에 있으면 그 구간
        val matched = candidates.filter { r ->
            val s = normPlace(r.startName)
            val e = normPlace(r.endName)
            (s.length >= 2 && contextCompact.contains(s)) || (e.length >= 2 && contextCompact.contains(e))
        }
        if (matched.isNotEmpty()) {
            // 안내문에서 더 멀리? 구간 길이로 가중해 가장 많이 겹치는 행을 고른다
            val best = matched.maxByOrNull { r ->
                val s = normPlace(r.startName); val e = normPlace(r.endName)
                (if (s.length >= 2 && contextCompact.contains(s)) 1 else 0) + (if (e.length >= 2 && contextCompact.contains(e)) 1 else 0)
            }!!
            // 진행 방향: 안내문에 종점 이름이 있으면 종점 방향, 시점 이름이 있으면 기점 방향
            val s = normPlace(best.startName); val e = normPlace(best.endName)
            val hasEnd = e.length >= 2 && contextCompact.contains(e)
            val hasStart = s.length >= 2 && contextCompact.contains(s)
            val limit = when {
                hasEnd && !hasStart -> best.toEndKmh
                hasStart && !hasEnd -> best.toStartKmh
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
