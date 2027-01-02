package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v5.3 — **차량 경로 옵션 비교 카드: `실시간 추천` · `실시간 무료우선` · `큰길`** (네이버지도 벤치마킹, 스크린샷 3).
 *
 * 사용자 요청(2026-12-19): 하단 가로 스크롤 카드 3장 — 맨 위에 **총 소요시간을 가장 크게**,
 * 그 아래 `거리 · 통행료`, `최단시간` 배지, 기준 경로 대비 `비교 +1시간 3분 · +18km`.
 *
 * 후보 선정 규칙(순수 함수, `V53RouteOptionsTest` 로 검증):
 *  - `실시간 추천`: 엔진이 1순위로 돌려준 경로(카카오 RECOMMEND · TMAP 추천 · OSRM 기본).
 *  - `무료우선`: 나머지 중 **통행료가 가장 적은** 경로. 통행료 0원이면 이름 그대로 `무료우선`,
 *    모두 유료면 `통행료 최소`로 정직하게 이름을 바꾼다.
 *  - `큰길`: 나머지 중 **고속도로·대로 비중이 가장 큰** 경로(고속도로 1.0 · 대로 0.6 가중).
 *  - 같은(거리 ±2%·시간 ±2%) 경로는 한 번만 남긴다.
 *  - 후보가 1개뿐이면 추천 카드 1장만 만든다(없는 옵션을 지어내지 않는다).
 */
enum class DrivingOptionKind(val key: String, val labelKo: String) {
    RECOMMENDED("recommended", "실시간 추천"),
    FASTEST("fastest", "최단시간"),
    FREE("free", "무료우선"),
    NATIONAL_ROAD("national", "국도(일반도로)"),
    MAIN_ROAD("main", "큰길")
}

/** 경로 엔진이 돌려주는 차량 경로 후보 한 건. */
data class DrivingRouteCandidate(
    val result: RouteResult,
    /** 카카오 `priority`(`RECOMMEND`·`TIME`·`DISTANCE`) · TMAP `searchOption` 라벨 · `osrm` 등 */
    val priority: String = "",
    /** 통행료(원) — 모르면 0. 카카오 `summary.fare.toll` · TMAP `totalFare` */
    val tollWon: Int = 0,
    /** `kakao` | `tmap` | `osrm` | `naver` | `google` */
    val source: String = ""
)

/** 화면에 그리는 경로 옵션 카드 한 장. */
data class RouteOptionCard(
    val kind: DrivingOptionKind,
    /** 카드 제목 — `실시간 추천` · `무료우선` · `통행료 최소` · `큰길` */
    val title: String,
    /** 가장 크게 — `1시간 42분` */
    val headline: String,
    /** `124km · 통행료 4,830원` */
    val detailLine: String,
    /** `최단시간` 배지(가장 빠른 카드만) — 없으면 빈 문자열 */
    val badge: String,
    /** 기준(실시간 추천) 대비 — `비교 +1시간 3분 · +18km` · 기준 카드는 빈 문자열 */
    val compareLine: String,
    val distanceM: Double,
    val durationSec: Double,
    val tollWon: Int,
    /** v0.98 (#3): 차종 감면·출처 반영 통행료 한 줄 — `무료` / `통행료 2,100원 (경로 요금)` / `(예상)` */
    val tollText: String = "",
    /** v0.98 (#3): 목적지까지 거리 상시 표시 — `목적지까지 124.0km` */
    val destLine: String = "",
    val result: RouteResult
)

/** v0.98 (#3): 경로 총 통행료 요약(차종 감면 반영). */
data class RouteTollSummary(
    val tollWon: Int,
    val source: String,
    val isFree: Boolean,
    val text: String
)

object V53RouteOptionsPolicy {

    /** 통행료를 `무료`라고 말할 수 있는가. */
    const val TOLL_FREE_WON = 0

    /** 근접 중복 판정 — 거리·시간이 각각 이 비율 안이면 같은 경로. */
    const val DUP_RATIO = 0.02

    /** `큰길` 후보로 볼 최소 큰길 비중. */
    const val MAIN_ROAD_MIN_SHARE = 0.25

    /** v0.98 (#3): `국도(일반도로)` 후보로 볼 최소 일반도로 비중. */
    const val NATIONAL_ROAD_MIN_SHARE = 0.60

    /** v0.98 (#3): 일반도로(비고속) 주행 거리 비중(0..1) — 국도 후보 판정용. */
    fun nationalRoadShare(result: RouteResult): Double {
        var general = 0.0
        var total = 0.0
        for (s in result.steps) {
            val d = s.distance.coerceAtLeast(0.0)
            if (d <= 0.0) continue
            total += d
            val rc = RoadClass.fromKey(s.roadClass) ?: RoadClass.GENERAL
            if (!rc.isHighway) general += d
        }
        if (total <= 0.0) return 0.0
        return (general / total).coerceIn(0.0, 1.0)
    }

    /**
     * v0.98 (#3 `v0.98-DRIVING-ROUTE-OPTIONS-AND-TOLL-DISPLAY-01`): 경로 총 통행료 요약.
     *  - 경로 API 가 준 실제 요금(`fareWon` > 0)은 `source == "tmap"` 이면 `경로 요금`, 그 외는 `예상`
     *  - 없으면 고속도로 주행거리 × 43원/km 추정(`예상`), 고속 구간이 없으면 `무료`
     *  - 차종 감면(TollFarePolicy) 반영
     */
    fun routeTollSummary(
        result: RouteResult,
        source: String = "",
        vehicle: VehicleClass = VehicleClass.DEFAULT
    ): RouteTollSummary {
        val base = result.fareWon.coerceAtLeast(0)
        if (base > 0) {
            val won = TollFarePolicy.discountedWon(base, vehicle)
            val srcKey = if (source.trim().lowercase() == "tmap") TollFareSource.TMAP_ROUTE.key else TollFareSource.DISTANCE_ESTIMATE.key
            // v0.99 (#2 `v0.99-MUSE-REVIEW-CHECKS-01`): 실제 경로 요금과 추정을 명확히 구분(글자만 '예상'이면 실제와 혼동)
            val tag = if (srcKey == TollFareSource.TMAP_ROUTE.key) "경로 요금" else "예상 · 출처 미확인"
            return RouteTollSummary(won, srcKey, false, "통행료 ${TollFarePolicy.formatWon(won)}원 ($tag)")
        }
        var hw = 0.0
        for (s in result.steps) {
            val rc = RoadClass.fromKey(s.roadClass) ?: RoadClass.GENERAL
            if (rc.isHighway) hw += s.distance.coerceAtLeast(0.0)
        }
        val estBase = TollFarePolicy.estimateBaseFareWon(hw)
        if (estBase > 0) {
            val won = TollFarePolicy.discountedWon(estBase, vehicle)
            return RouteTollSummary(won, TollFareSource.DISTANCE_ESTIMATE.key, false, "통행료 ${TollFarePolicy.formatWon(won)}원 (예상 · 출처 미확인)")
        }
        return RouteTollSummary(0, TollFareSource.NONE.key, true, "무료")
    }

    /** v0.98 (#3): 목적지까지 거리 상시 표시 문구 — `목적지까지 124.0km` / `목적지까지 850m`. */
    fun destDistanceLine(distanceM: Double): String {
        if (distanceM >= 1000.0) return "목적지까지 " + String.format(java.util.Locale.US, "%.1fkm", distanceM / 1000.0)
        return "목적지까지 ${distanceM.roundToInt().coerceAtLeast(0)}m"
    }

    /** 도로명이 큰길(대로·고속도로)인가. */
    fun isMainRoadName(name: String): Boolean {
        val n = name.trim()
        if (n.isBlank()) return false
        return n.contains("고속도로") || n.endsWith("대로") || n.endsWith("순환로") ||
            n.contains("강변북로") || n.contains("올림픽대로") || n.contains("경인로") ||
            n.endsWith("간선도로") || n.endsWith("고속화도로")
    }

    /**
     * 경로의 `큰길` 점수(거리 가중) — 고속도로 구간 1.0, 대로 등 큰길 이름 0.6.
     * 도로 구분(`roadClass`)이 highway 면 1.0.
     */
    fun mainRoadScoreMeters(result: RouteResult): Double {
        var score = 0.0
        for (s in result.steps) {
            val d = s.distance.coerceAtLeast(0.0)
            if (d <= 0.0) continue
            when {
                (RoadClass.fromKey(s.roadClass) ?: RoadClass.GENERAL).isHighway -> score += d
                isMainRoadName(s.roadName) -> score += d * 0.6
            }
        }
        return score
    }

    /** 큰길 비중(0..1) — 총 거리 대비 큰길 점수. */
    fun mainRoadShare(result: RouteResult): Double {
        val total = result.totalDistance.takeIf { it > 0.0 }
            ?: result.steps.sumOf { it.distance.coerceAtLeast(0.0) }
        if (total <= 0.0) return 0.0
        return (mainRoadScoreMeters(result) / total).coerceIn(0.0, 1.0)
    }

    /** 통행료 — 후보의 tollWon(없으면 result.fareWon). */
    fun tollOf(candidate: DrivingRouteCandidate): Int =
        if (candidate.tollWon > 0) candidate.tollWon else candidate.result.fareWon.coerceAtLeast(0)

    private fun nearDuplicate(a: DrivingRouteCandidate, b: DrivingRouteCandidate): Boolean {
        val da = a.result.totalDistance
        val db = b.result.totalDistance
        val ta = a.result.totalDuration
        val tb = b.result.totalDuration
        if (da <= 0.0 || db <= 0.0) return false
        val distClose = abs(da - db) <= maxOf(da, db) * DUP_RATIO
        val timeClose = if (ta > 0.0 && tb > 0.0) abs(ta - tb) <= maxOf(ta, tb) * DUP_RATIO else true
        return distClose && timeClose
    }

    /** 중복 제거(입력 순서 유지). */
    fun distinct(candidates: List<DrivingRouteCandidate>): List<DrivingRouteCandidate> {
        val out = ArrayList<DrivingRouteCandidate>()
        for (c in candidates) {
            if (out.none { nearDuplicate(it, c) }) out.add(c)
        }
        return out
    }

    /**
     * 후보 목록에서 화면에 보여 줄 카드 3종(추천·무료우선·큰길)을 고른다.
     * 반환은 `[실시간 추천, (무료우선), (큰길)]` 순서이며 없는 종류는 빠진다.
     */
    fun buildCards(
        candidates: List<DrivingRouteCandidate>,
        nowMs: Long = 0L,
        vehicle: VehicleClass = VehicleClass.DEFAULT
    ): List<RouteOptionCard> {
        val list = distinct(candidates)
        if (list.isEmpty()) return emptyList()
        val rec = list.first()
        val rest = list.drop(1)
        val used = HashSet<DrivingRouteCandidate>()
        val chosen = ArrayList<Pair<DrivingOptionKind, DrivingRouteCandidate>>()
        chosen.add(DrivingOptionKind.RECOMMENDED to rec)
        used.add(rec)
        if (rest.isNotEmpty()) {
            // v0.98 (#3): 최단시간 — 남은 후보 중 추천보다 의미 있게(0.5%) 빠른 가장 빠른 경로(없으면 표시하지 않는다)
            val fastest = rest
                .filter { it.result.totalDuration > 0.0 && it.result.totalDuration < rec.result.totalDuration * 0.995 }
                .minByOrNull { it.result.totalDuration }
            if (fastest != null && used.add(fastest)) chosen.add(DrivingOptionKind.FASTEST to fastest)
            // 무료우선 — 남은 후보 중 통행료 최소(통행료 0이면 무료우선, 모두 유료면 통행료 최소)
            val forFree = rest.filter { !used.contains(it) }
            val free = forFree.minWithOrNull(compareBy<DrivingRouteCandidate> { tollOf(it) }.thenBy { it.result.totalDuration })
            if (free != null && used.add(free)) chosen.add(DrivingOptionKind.FREE to free)
            // 국도(일반도로) — 남은 후보 중 일반도로 비중 최대(≥60%) & 통행료 0
            val national = rest.filter { !used.contains(it) && tollOf(it) == TOLL_FREE_WON && nationalRoadShare(it.result) >= NATIONAL_ROAD_MIN_SHARE }
                .maxWithOrNull(compareBy<DrivingRouteCandidate> { nationalRoadShare(it.result) }.thenByDescending { it.result.totalDuration })
            if (national != null && used.add(national)) chosen.add(DrivingOptionKind.NATIONAL_ROAD to national)
            // 큰길 — 남은 후보 중 고속·대로 비중 최대
            val forMain = rest.filter { !used.contains(it) }
            if (forMain.isNotEmpty()) {
                val main = forMain.maxWithOrNull(
                    compareBy<DrivingRouteCandidate> { mainRoadShare(it.result) }.thenByDescending { it.result.totalDuration }
                )
                if (main != null && mainRoadShare(main.result) >= MAIN_ROAD_MIN_SHARE && used.add(main)) {
                    chosen.add(DrivingOptionKind.MAIN_ROAD to main)
                }
            }
        }
        val minDuration = chosen.minOf { it.second.result.totalDuration }
        return chosen.map { (kind, c) ->
            val toll = tollOf(c)
            val isBase = kind == DrivingOptionKind.RECOMMENDED
            val title = when {
                kind == DrivingOptionKind.FREE && toll > TOLL_FREE_WON -> "통행료 최소"
                else -> kind.labelKo
            }
            val tollSummary = routeTollSummary(c.result, c.source, vehicle)
            RouteOptionCard(
                kind = kind,
                title = title,
                headline = formatDurationBig(c.result.totalDuration),
                detailLine = detailLine(c.result.totalDistance, toll),
                badge = if (c.result.totalDuration <= minDuration + 0.5) "최단시간" else "",
                compareLine = if (isBase) "" else compareLine(c.result, rec.result),
                distanceM = c.result.totalDistance,
                durationSec = c.result.totalDuration,
                tollWon = toll,
                tollText = tollSummary.text,
                destLine = destDistanceLine(c.result.totalDistance),
                result = c.result
            )
        }
    }

    /** `1시간 42분` · `2시간 45분` · `42분` — 카드 맨 위 큰 시간. */
    fun formatDurationBig(seconds: Double): String {
        val totalMin = (seconds.coerceAtLeast(0.0) / 60.0).roundToInt().coerceAtLeast(1)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h <= 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
    }

    /** `124km` · `850m` — 카드 거리. */
    fun formatDistance(meters: Double): String {
        if (meters >= 1000.0) return "${(meters / 1000.0).roundToInt()}km"
        return "${meters.roundToInt().coerceAtLeast(0)}m"
    }

    /** `124km · 통행료 4,830원` — 거리·통행료 한 줄. */
    fun detailLine(distanceM: Double, tollWon: Int): String =
        "${formatDistance(distanceM)} · 통행료 ${String.format(java.util.Locale.US, "%,d원", tollWon.coerceAtLeast(0))}"

    /** `+1시간 3분` · `-12분` · `+0분` — 부호 있는 시간 차. */
    fun signedDuration(deltaSec: Double): String {
        val mins = (deltaSec / 60.0).roundToInt()
        val sign = if (mins < 0) "-" else "+"
        val absMin = abs(mins)
        val h = absMin / 60
        val m = absMin % 60
        val body = when {
            h <= 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
        return "$sign$body"
    }

    /** `+18km` · `-3km` · `+0km` — 부호 있는 거리 차(km 반올림). */
    fun signedDistance(deltaM: Double): String {
        val km = (deltaM / 1000.0).roundToInt()
        val sign = if (km < 0) "-" else "+"
        return "$sign${abs(km)}km"
    }

    /** 기준 경로 대비 비교 줄 — `비교 +1시간 3분 · +18km`. */
    fun compareLine(candidate: RouteResult, base: RouteResult): String =
        "비교 ${signedDuration(candidate.totalDuration - base.totalDuration)} · ${signedDistance(candidate.totalDistance - base.totalDistance)}"

    /** 도착 예정 시각 문구(`오후 4:20 도착`) — 시각을 모르면(nowMs<=0) 빈 문자열. */
    fun arrivalText(nowMs: Long, durationSec: Double): String {
        if (nowMs <= 0L) return ""
        val arrive = nowMs + (durationSec.coerceAtLeast(0.0) * 1000.0).toLong()
        val text = java.text.SimpleDateFormat("HH:mm", java.util.Locale.KOREA).format(java.util.Date(arrive))
        return "${V53TransitOptionPolicy.clock12(text)} 도착"
    }
}
