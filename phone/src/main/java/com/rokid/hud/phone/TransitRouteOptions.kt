package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * 대중교통 경로 후보 한 건 — 여러 대중교통 선택지(버스 / 지하철 / 버스+지하철 / 최단시간 / 최소환승)를
 * 폰 화면의 "대중교통 경로 선택" 목록에 보여 주기 위한 메타데이터 묶음.
 */
data class TransitRouteOption(
    val result: RouteResult,
    /** BUS | SUBWAY | MIXED | OTHER | WALK */
    val modeCategory: String,
    /** 예: "🚌 버스", "🚇 지하철", "🚌🚇 버스+지하철" */
    val modeLabel: String,
    /** 예: ["⚡ 최단시간", "🔄 최소환승"] */
    val badges: List<String>,
    /** 총 요금(원). 모르면 0. */
    val fareWon: Int,
    /** 대중교통 승차 구간 수 - 1 (환승 횟수) */
    val transferCount: Int,
    /** 총 소요시간(초) */
    val durationSec: Double,
    /** 여정 한 줄 요약: "도보 240m → 72번 버스(5정거장) → 도보 120m" */
    val chainSummary: String,
    /** 첫 승차 구간 (실시간 도착 조회용). 도보만 있는 경로면 null. */
    val firstRide: NavigationStep?
) {
    /**
     * 목록 제목 줄 예: "⚡ 최단시간 · 🚌 버스 · 32분 · 총 요금 1,500원 · 환승 0회"
     */
    fun titleLine(): String = buildString {
        if (badges.isNotEmpty()) {
            append(badges.joinToString(" · ")).append(" · ")
        }
        append(modeLabel)
        append(" · ").append(SummaryBuilder.formatDuration(durationSec))
        if (fareWon > 0) append(" · 총 요금 ").append(formatWon(fareWon))
        append(" · 환승 ").append(transferCount).append("회")
    }

    /** 목록 부제(여정 사슬) — 너무 길면 자르지 않고 그대로 두어 ScrollView 안에서 줄바꿈되게 한다. */
    fun chainLine(): String = chainSummary

    companion object {
        fun formatWon(won: Int): String = String.format(java.util.Locale.US, "%,d원", won)
    }
}

/**
 * 대중교통 경로 응답 목록을 화면에 보여 줄 후보 목록으로 정리한다.
 * - 같은 여정(사슬 요약)과 같은 소요시간(분 단위)의 거의 동일한 경로는 중복 제거
 * - 소요시간 짧은 순으로 정렬해 최대 5개
 * - `⚡ 최단시간`(가장 짧은 소요시간), `🔄 최소환승`(환승이 더 적은 후보가 있을 때만) 뱃지 부여
 */
object TransitRouteOptionBuilder {

    const val MAX_OPTIONS = 5
    const val BADGE_FASTEST = "⚡ 최단시간"
    const val BADGE_FEWEST_TRANSFERS = "🔄 최소환승"

    fun build(results: List<RouteResult>): List<TransitRouteOption> {
        val base = ArrayList<TransitRouteOption>()
        val seen = HashSet<String>()
        for (r in results) {
            val rides = r.steps.filter { isRide(it) }
            val chain = SummaryBuilder.buildTransitChainSummary(r.steps)
            if (rides.isEmpty() && chain.isBlank()) continue
            val duration = r.totalDuration.takeIf { it > 0.0 }
                ?: r.steps.sumOf { it.duration.coerceAtLeast(0.0) }
            // 같은 여정 사슬 + 같은 소요시간(분)이면 사실상 같은 경로로 보고 하나만 남긴다.
            val dedupeKey = chain + "|" + (duration / 60.0).roundToInt()
            if (!seen.add(dedupeKey)) continue
            val (category, label) = category(rides)
            base.add(
                TransitRouteOption(
                    result = r,
                    modeCategory = category,
                    modeLabel = label,
                    badges = emptyList(),
                    fareWon = r.fareWon,
                    transferCount = (rides.size - 1).coerceAtLeast(0),
                    durationSec = duration,
                    chainSummary = chain,
                    firstRide = rides.firstOrNull()
                )
            )
        }
        if (base.isEmpty()) return emptyList()

        val sorted = base.sortedBy { it.durationSec }.take(MAX_OPTIONS)
        val minDuration = sorted.minOf { it.durationSec }
        val minTransfer = sorted.minOf { it.transferCount }
        val maxTransfer = sorted.maxOf { it.transferCount }
        val transferDiffers = minTransfer < maxTransfer

        return sorted.map { option ->
            val badges = ArrayList<String>()
            if (option.durationSec <= minDuration + 0.5) badges.add(BADGE_FASTEST)
            if (transferDiffers && option.transferCount == minTransfer) badges.add(BADGE_FEWEST_TRANSFERS)
            option.copy(badges = badges)
        }
    }

    /** 승차 구간의 수단 구성으로 모드 분류 (v6.2: 기차·고속버스 분리) */
    fun category(rides: List<NavigationStep>): Pair<String, String> {
        val hasExpress = rides.any { it.transitType.equals("EXPRESSBUS", true) }
        val hasBus = rides.any { it.transitType.equals("BUS", true) }
        val hasSubway = rides.any { it.transitType.equals("SUBWAY", true) || it.transitType.equals("METRO", true) }
        val hasTrain = rides.any { it.transitType.equals("TRAIN", true) || it.transitType.equals("RAIL", true) }
        val kinds = listOf(hasBus || hasExpress, hasSubway, hasTrain).count { it }
        return when {
            kinds >= 2 -> "MIXED" to listOfNotNull(
                if (hasBus || hasExpress) "🚌 버스" else null,
                if (hasSubway) "🚇 지하철" else null,
                if (hasTrain) "🚆 기차" else null
            ).joinToString("+")
            hasTrain -> "TRAIN" to "🚆 기차"
            hasExpress -> "EXPRESSBUS" to "🚌 고속버스"
            hasBus -> "BUS" to "🚌 버스"
            hasSubway -> "SUBWAY" to "🚇 지하철"
            rides.isNotEmpty() -> "OTHER" to "🚌 대중교통"
            else -> "WALK" to "🚶 도보"
        }
    }

    private fun isRide(step: NavigationStep): Boolean {
        val t = step.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }
}
