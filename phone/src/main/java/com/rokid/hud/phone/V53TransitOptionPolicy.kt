package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * v5.3 — **대중교통 경로 목록: 총 소요시간 가장 크게 + 필터·정렬 + 구간별 배지/시간/요금** (네이버지도 벤치마킹).
 *
 * 사용자 요청(2026-12-19, 스크린샷 1): 상단 `대중교통(총시간) / 차량 / 도보 / 자전거` 칩, 그 아래 필터 탭,
 * 카드마다 **큰 총 소요시간** → `출발-도착 시각 · 요금` → 노선 배지·구간별 시간·요금.
 *
 * - 필터: `전체` · `최단시간` · `최소환승` · `버스만` · `지하철만`
 * - 카드 맨 위: 총 소요시간(`2시간 52분`)을 가장 크게 → `오후 6:37 - 오후 9:29 · 15,000원`
 *   → 구간별(`🚶 도보 …`, `🚌 3-2 · 인천종합터미널 > 서산공용버스터미널 · 1시간 33분 · 13,500원`)
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`V53TransitOptionTest`)로 검증한다.
 */
enum class TransitFilter(val key: String, val labelKo: String) {
    ALL("all", "전체"),
    FASTEST("fastest", "최단시간"),
    FEWEST_TRANSFERS("fewest", "최소환승"),
    BUS_ONLY("bus", "버스만"),
    SUBWAY_ONLY("subway", "지하철만");

    companion object {
        fun fromKey(key: String?): TransitFilter = entries.firstOrNull { it.key == key } ?: ALL
    }
}

/** 대중교통 카드의 구간 한 줄. */
data class TransitSegmentLine(
    /** `walk` | `ride` */
    val kind: String,
    /** `🚶` | `🚌` | `🚇` */
    val icon: String,
    /** 노선 배지 — `3-2` · `인천2호선` · 도보는 빈 문자열 */
    val badge: String,
    /** `인천종합터미널 > 서산공용버스터미널` · 도보는 `도보 240m` */
    val detail: String,
    /** `1시간 33분` */
    val timeText: String,
    /** `13,500원` — 모르면 빈 문자열 */
    val fareText: String
) {
    /** 한 줄 표기 — `🚌 3-2 · 인천종합터미널 > 서산공용버스터미널 · 1시간 33분 · 13,500원` */
    fun line(): String = buildString {
        append(icon).append(" ")
        if (badge.isNotBlank()) append(badge).append(" · ")
        append(detail)
        if (timeText.isNotBlank()) append(" · ").append(timeText)
        if (fareText.isNotBlank()) append(" · ").append(fareText)
    }
}

/** 대중교통 카드 한 장(네이버지도 형식). */
data class TransitCard(
    val option: TransitRouteOption,
    /** 가장 크게 보여 주는 총 소요시간 — `2시간 52분` */
    val headline: String,
    /** 출발-도착 시각 · 요금 — `오후 6:37 - 오후 9:29 · 15,000원` */
    val scheduleLine: String,
    /** 뱃지 줄 — `⚡ 최단시간 · 🔄 최소환승` 또는 `최적` */
    val badgeLine: String,
    val segments: List<TransitSegmentLine>
)

object V53TransitOptionPolicy {

    /** v0.74 (TRANSIT-FILTER-01): 최단시간 후보 묶음의 허용 폭(s) — 가장 빠른 후보와 1분 이내로 묶음(사실상 최속 1개) */
    const val FASTEST_TIE_SEC = 60.0

    /** v0.74: 버스만 다니는 후보인가 — 승차 구간에 지하철·기차가 없는 경로. */
    fun isBusOnly(option: TransitRouteOption): Boolean =
        option.modeCategory == "BUS" || option.modeCategory == "EXPRESSBUS" || option.modeCategory == "OTHER"

    /** v0.74: 지하철만 다니는 후보인가. */
    fun isSubwayOnly(option: TransitRouteOption): Boolean = option.modeCategory == "SUBWAY"

    /**
     * 필터 적용 — 필터마다 **서로 다른 실제 부분집합**을 돌려 준다(칩 개수·카드 목록이 필터별로 달라진다).
     *  - 전체: 모든 후보(소요시간 순)
     *  - 최단시간: 가장 빠른 후보와 1분 이내인 후보만
     *  - 최소환승: 환승 횟수가 가장 적은 후보만(환승 같으면 소요시간 순)
     *  - 버스만 / 지하철만: 승차 수단이 그 종류뿐인 후보만(소요시간 순)
     * 결과가 비면 빈 목록(UI 가 안내).
     */
    fun apply(options: List<TransitRouteOption>, filter: TransitFilter): List<TransitRouteOption> {
        val byDuration = options.sortedBy { it.durationSec }
        if (byDuration.isEmpty()) return emptyList()
        return when (filter) {
            TransitFilter.ALL -> byDuration
            TransitFilter.FASTEST -> {
                val cutoff = byDuration.first().durationSec + FASTEST_TIE_SEC
                byDuration.filter { it.durationSec <= cutoff + 1e-6 }
            }
            TransitFilter.FEWEST_TRANSFERS -> {
                val minTransfer = byDuration.minOf { it.transferCount }
                byDuration.filter { it.transferCount == minTransfer }
                    .sortedWith(compareBy<TransitRouteOption> { it.transferCount }.thenBy { it.durationSec })
            }
            TransitFilter.BUS_ONLY -> byDuration.filter { isBusOnly(it) }
            TransitFilter.SUBWAY_ONLY -> byDuration.filter { isSubwayOnly(it) }
        }
    }

    /** 필터 칩에 붙일 개수 — `전체 5` · `버스만 2` … */
    fun countFor(options: List<TransitRouteOption>, filter: TransitFilter): Int = apply(options, filter).size

    /** 칩 문구 — `버스만 2` (0개면 `버스만 0`, 칩은 비활성 표시용). */
    fun chipLabel(options: List<TransitRouteOption>, filter: TransitFilter): String =
        "${filter.labelKo} ${countFor(options, filter)}"

    /** 총 소요시간을 가장 크게 보여 줄 문구 — `2시간 52분` · `42분` · `1시간 5분`. */
    fun headline(durationSec: Double): String {
        val totalMin = (durationSec.coerceAtLeast(0.0) / 60.0).roundToInt().coerceAtLeast(1)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h <= 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
    }

    /** `18:37` → `오후 6:37`, `09:05` → `오전 9:05`, `00:10` → `오전 0:10`. 형식이 다르면 그대로. */
    fun clock12(raw: String): String {
        val m = Regex("(\\d{1,2})\\s*:\\s*(\\d{2})").find(raw.trim()) ?: return raw.trim()
        val hour = m.groupValues[1].toIntOrNull() ?: return raw.trim()
        val minute = m.groupValues[2]
        val ampm = if (hour < 12) "오전" else "오후"
        val h12 = when {
            hour == 0 -> 0
            hour > 12 -> hour - 12
            else -> hour
        }
        return "$ampm $h12:$minute"
    }

    /** `오후 6:37 - 오후 9:29 · 15,000원` — 시각을 모르면 요금만, 둘 다 없으면 빈 문자열. */
    fun scheduleLine(option: TransitRouteOption): String {
        val steps = option.result.steps
        val depart = steps.firstOrNull { it.departTime.isNotBlank() }?.departTime.orEmpty()
        val arrive = steps.lastOrNull { it.arriveTime.isNotBlank() }?.arriveTime.orEmpty()
        val parts = ArrayList<String>()
        if (depart.isNotBlank() && arrive.isNotBlank()) {
            parts.add("${clock12(depart)} - ${clock12(arrive)}")
        } else if (depart.isNotBlank()) {
            parts.add("${clock12(depart)} 출발")
        }
        if (option.fareWon > 0) parts.add(TransitRouteOption.formatWon(option.fareWon))
        return parts.joinToString(" · ")
    }

    /** 카드 뱃지 줄 — `⚡ 최단시간`·`🔄 최소환승`을 앞에, 없으면 `최적`. */
    fun badgeLine(option: TransitRouteOption): String {
        val clean = option.badges.map { it.replace("⚡", "").replace("🔄", "").trim() }.filter { it.isNotBlank() }
        if (clean.isEmpty()) return "최적"
        return clean.joinToString(" · ")
    }

    /** 노선 배지 — 버스 숫자 노선은 `3-2`, 지하철은 `인천2호선`·`7호선` 그대로. */
    fun lineBadge(step: NavigationStep): String {
        val raw = step.transitLine.trim()
        if (raw.isBlank()) return ""
        val isSubway = TransitBoardingRules.isSubway(step)
        return if (!isSubway && raw.all { it.isDigit() }) "${raw}번" else raw
    }

    /** 승차 구간의 경유 정류장(승차 → 하차) 표시 — 이름을 짧게 다듬는다. */
    fun stopArrow(step: NavigationStep): String {
        val board = TransitStopVoiceRules.cleanName(step.boardStop).ifBlank {
            TransitStopVoiceRules.cleanName(step.transitStops.firstOrNull()?.name.orEmpty())
        }
        val alight = TransitStopVoiceRules.cleanName(step.alightStop).ifBlank {
            TransitStopVoiceRules.cleanName(step.transitStops.lastOrNull()?.name.orEmpty())
        }
        if (board.isBlank() && alight.isBlank()) return ""
        if (alight.isBlank()) return board
        if (board.isBlank()) return alight
        return "$board > $alight"
    }

    private fun isWalkStep(step: NavigationStep): Boolean = step.transitType.equals("WALK", true)

    private fun isRideStep(step: NavigationStep): Boolean {
        val t = step.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }

    /** 경로 스텝 → 구간별 줄 목록(도보·승차·환승 도보). 도착 스텝은 뺀다. */
    fun segmentLines(result: RouteResult): List<TransitSegmentLine> {
        val out = ArrayList<TransitSegmentLine>()
        for (step in result.steps) {
            if (step.maneuver.equals("arrive", true)) continue
            if (isWalkStep(step)) {
                if (step.distance < 1.0 && step.duration < 1.0) continue
                out.add(
                    TransitSegmentLine(
                        kind = "walk",
                        icon = "🚶",
                        badge = "",
                        detail = "도보 " + if (step.distance >= 1000) {
                            String.format(java.util.Locale.US, "%.1fkm", step.distance / 1000.0)
                        } else "${step.distance.roundToInt()}m",
                        timeText = SummaryBuilder.formatDuration(step.duration.coerceAtLeast(1.0)),
                        fareText = ""
                    )
                )
            } else if (isRideStep(step)) {
                out.add(
                    TransitSegmentLine(
                        kind = "ride",
                        icon = if (TransitBoardingRules.isSubway(step)) "🚇" else "🚌",
                        badge = lineBadge(step),
                        detail = stopArrow(step),
                        timeText = SummaryBuilder.formatDuration(step.duration.coerceAtLeast(1.0)),
                        fareText = if (step.fareWon > 0) TransitRouteOption.formatWon(step.fareWon) else ""
                    )
                )
            }
        }
        return out
    }

    /** 후보 → 카드. */
    fun card(option: TransitRouteOption): TransitCard = TransitCard(
        option = option,
        headline = headline(option.durationSec),
        scheduleLine = scheduleLine(option),
        badgeLine = badgeLine(option),
        segments = segmentLines(option.result)
    )

    /** 필터 결과를 카드 목록으로. */
    fun cards(options: List<TransitRouteOption>, filter: TransitFilter): List<TransitCard> =
        apply(options, filter).map { card(it) }

    /** 필터 결과가 없을 때 보여 줄 안내 문구. */
    fun emptyMessage(filter: TransitFilter): String = when (filter) {
        TransitFilter.ALL -> "대중교통 경로가 없습니다"
        TransitFilter.BUS_ONLY -> "버스만 다니는 경로가 없습니다 — 전체 경로를 확인해 보세요"
        TransitFilter.SUBWAY_ONLY -> "지하철만 다니는 경로가 없습니다 — 전체 경로를 확인해 보세요"
        TransitFilter.FASTEST -> "대중교통 경로가 없습니다"
        TransitFilter.FEWEST_TRANSFERS -> "대중교통 경로가 없습니다"
    }
}
