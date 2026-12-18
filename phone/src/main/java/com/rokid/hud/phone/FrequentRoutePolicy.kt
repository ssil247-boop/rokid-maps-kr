package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import java.util.Locale
import kotlin.math.roundToInt

/**
 * v3.6 **경로 방식 선택 정책** — `[추천 도로]` vs `[자주 가는 경로]`.
 *
 * 사용자 요청(2026-12-18): *"길안내 자주가는 경로할지, 추천도로선택하게 버튼 만들것"*
 *
 * - `[추천 도로]` : 지금까지처럼 TMAP/OSRM 기본 추천 경로(1순위).
 * - `[자주 가는 경로]` : 목적지까지 여러 경로 후보(추천·대안) 중 [FrequentRouteStore] 에 쌓인
 *   **내 주행 이력(도로명 + 경로 좌표 셀)** 과 일치도가 가장 높은 후보를 고른다.
 *   이력이 없거나 일치하는 후보가 없으면 추천 경로(첫 후보)로 폴백하고 안내 문구를 돌려준다.
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다(`FrequentRoutePolicyTest`).
 */
data class RouteCandidate(
    /** 진단·안내용 이름 — `추천`, `대안 1`, `O 대안` 등 */
    val label: String,
    val result: RouteResult,
    val roadNames: List<String>,
    val cells: List<String>
)

data class RouteChoice(
    val result: RouteResult,
    /** 사용자에게 알려 줄 안내 문구(없으면 빈 문자열) */
    val notice: String = "",
    /** 자주 가는 경로가 실제로 선택됐는지 */
    val usedFrequent: Boolean = false,
    /** 선택된 후보의 이름 */
    val candidateLabel: String = ""
)

object FrequentRoutePolicy {

    const val NOTICE_NO_HISTORY = "자주 가는 경로 이력이 없어 추천 도로로 안내합니다"
    const val NOTICE_USED_FREQUENT = "자주 가는 경로로 안내합니다"
    const val NOTICE_NO_MATCH = "이력과 비슷한 대안 경로가 없어 추천 도로로 안내합니다"

    /** 경로 폴리라인을 격자 셀로 바꿀 때 한 변(도) — 약 220m. */
    const val CELL_DEG = 0.002

    /** 이 점수 미만이면 이력과 맞는 후보가 없다고 본다. */
    const val MIN_SCORE = 0.08

    private fun normalizeRoad(name: String): String =
        name.trim().lowercase(Locale.KOREA).filterNot { it.isWhitespace() }

    /** 경로의 대표 도로명 — 스텝의 `roadName` 우선, 없으면 안내문구의 `— 도로명` 부분. */
    fun roadNamesOf(result: RouteResult): List<String> {
        val out = LinkedHashSet<String>()
        for (s in result.steps) {
            val road = s.roadName.trim().ifBlank {
                s.instruction.substringAfter("—", "").trim()
            }
            if (road.isNotBlank() && road.length >= 2) out.add(road)
            if (out.size >= FrequentRouteStore.MAX_ROADS) break
        }
        return out.toList()
    }

    /** 경로 좌표를 약 220m 격자 셀 문자열(`lat,lng`) 목록으로 — 이력 비교에 쓴다. */
    fun cellsOf(waypoints: List<Waypoint>): List<String> {
        if (waypoints.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        for (p in waypoints) {
            val gLat = (p.latitude / CELL_DEG).roundToInt() * CELL_DEG
            val gLng = (p.longitude / CELL_DEG).roundToInt() * CELL_DEG
            out.add(String.format(Locale.US, "%.3f,%.3f", gLat, gLng))
            if (out.size >= FrequentRouteStore.MAX_CELLS) break
        }
        return out.toList()
    }

    /** 경로 결과 하나를 후보로 감싼다. */
    fun candidate(label: String, result: RouteResult): RouteCandidate =
        RouteCandidate(label, result, roadNamesOf(result), cellsOf(result.waypoints))

    /**
     * 후보가 이력과 얼마나 비슷한지 점수(0 이상) — 클수록 자주 간 경로와 가깝다.
     *  - 도로명 일치(가중치 0.6): 이력에서 그 도로를 지난 횟수만큼 더해 후보 도로 수로 나눔
     *  - 좌표 셀 일치(가중치 0.4): 후보 셀 중 이력에 있던 셀 비율
     */
    fun score(candidate: RouteCandidate, history: List<FrequentRouteEntry>): Double {
        if (history.isEmpty()) return 0.0
        val roadCounts = HashMap<String, Int>()
        for (e in history) for (r in e.roadNames) {
            val k = normalizeRoad(r)
            if (k.isNotEmpty()) roadCounts[k] = (roadCounts[k] ?: 0) + 1
        }
        val histCells = HashSet<String>()
        for (e in history) for (c in e.cells) histCells.add(c)

        val candRoads = candidate.roadNames.map { normalizeRoad(it) }.filter { it.isNotEmpty() }.distinct()
        val roadScore = if (candRoads.isEmpty()) 0.0 else {
            val hits = candRoads.sumOf { roadCounts[it] ?: 0 }
            hits.toDouble() / candRoads.size
        }
        val cellScore = if (candidate.cells.isEmpty() || histCells.isEmpty()) 0.0 else {
            candidate.cells.count { it in histCells }.toDouble() / candidate.cells.size
        }
        return 0.6 * roadScore + 0.4 * cellScore
    }

    /**
     * 자주 가는 경로 모드에서 후보 중 이력과 가장 맞는 것을 고른다.
     * @return 선택 결과. 후보가 비면 null.
     */
    fun choose(candidates: List<RouteCandidate>, history: List<FrequentRouteEntry>): RouteChoice? {
        if (candidates.isEmpty()) return null
        val fallback = candidates.first()
        if (history.isEmpty()) {
            return RouteChoice(fallback.result, NOTICE_NO_HISTORY, usedFrequent = false, candidateLabel = fallback.label)
        }
        var best = candidates.first()
        var bestScore = -1.0
        for (c in candidates) {
            val s = score(c, history)
            if (s > bestScore) {
                bestScore = s
                best = c
            }
        }
        if (bestScore < MIN_SCORE) {
            return RouteChoice(fallback.result, NOTICE_NO_MATCH, usedFrequent = false, candidateLabel = fallback.label)
        }
        return RouteChoice(best.result, NOTICE_USED_FREQUENT, usedFrequent = true, candidateLabel = best.label)
    }
}
