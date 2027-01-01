package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * v0.98 (#2 `v0.98-DEMO-TRANSIT-TRANSFER-PARITY-01`) — **하차 후 환승·도보 후속 안내의 단일 출처(SSOT)**.
 *
 * 실주행 [NavigationManager] 가 하차 1정거장 전·환승역 도착 때 붙이던
 * `"하차 후 환승 · 도보 ○○m → ○○번 버스/○호선"` / 최종 하차 `"하차 후 도보 ○○m → 목적지"` 문구와
 * TTS(`"도보 ○○미터 이동해 ○○번 버스 승차입니다."`)를 모의주행(기본·`fromRoute`)에서도 그대로 쓰게 한다.
 *
 * 순수 Kotlin — 안드로이드 의존성 없음. JVM 단위 테스트로 검증한다.
 */
object TransitAfterRidePolicy {

    data class NextAfterRide(
        val isTransfer: Boolean,
        val walkDistanceM: Double,
        val label: String
    )

    fun isWalkStep(step: NavigationStep?): Boolean =
        step != null && step.transitType.equals("WALK", true)

    fun isRideStep(step: NavigationStep?): Boolean {
        if (step == null) return false
        val t = step.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }

    /** 승차 스텝 [rideIdx] 뒤의 도보 + (환승 승차 또는 목적지) 요약 — 실주행 스텝 목록용. */
    fun nextAfterRide(steps: List<NavigationStep>, rideIdx: Int): NextAfterRide? {
        var j = rideIdx + 1
        if (j >= steps.size) return null
        var walkDist = 0.0
        while (j < steps.size && isWalkStep(steps[j])) {
            walkDist += steps[j].distance.coerceAtLeast(0.0)
            j++
        }
        val after = steps.getOrNull(j) ?: return NextAfterRide(false, walkDist, "목적지")
        if (isRideStep(after)) return NextAfterRide(true, walkDist, SummaryBuilder.rideLabel(after))
        return NextAfterRide(false, walkDist, "목적지")
    }

    /** 모의주행 구간 목록용 — 하차 구간 [alightLegIdx] 뒤의 도보 거리 합과 다음 승차(없으면 목적지). */
    fun nextAfterLeg(
        alightLegIdx: Int,
        legCount: Int,
        legAt: (Int) -> LegView
    ): NextAfterRide {
        var j = alightLegIdx + 1
        var walkDist = 0.0
        while (j < legCount) {
            val l = legAt(j)
            if (l.riding || l.ride != null) {
                val nextRide = l.ride ?: l.step
                return NextAfterRide(true, walkDist, rideLabelOf(nextRide))
            }
            walkDist += l.walkDistanceM.coerceAtLeast(0.0)
            j++
        }
        return NextAfterRide(false, walkDist, "목적지")
    }

    /** 모의주행 구간 한 칸의 최소 정보(비공개 RouteLeg 대신). */
    data class LegView(
        val riding: Boolean,
        val ride: NavigationStep?,
        val step: NavigationStep,
        val walkDistanceM: Double
    )

    private fun rideLabelOf(step: NavigationStep): String = SummaryBuilder.rideLabel(step)

    /** 하차 후 안내 문구: `"하차 후 환승 · 도보 240m → 72번 버스"` / `"하차 후 도보 320m → 목적지"` */
    fun alightGuide(n: NextAfterRide, includeAlightPrefix: Boolean = true): String = buildString {
        if (includeAlightPrefix) append("하차 후 ")
        if (n.walkDistanceM >= 1.0) {
            if (n.isTransfer) append("환승 · ")
            append("도보 ").append(formatDistShort(n.walkDistanceM)).append(" → ").append(n.label)
        } else {
            if (n.isTransfer) append("환승 → ").append(n.label) else append(n.label)
        }
    }

    /** TTS용 하차 후 안내: `"도보 240미터 이동해 72번 버스 승차입니다."` */
    fun spokenNextAfterRide(n: NextAfterRide): String {
        return if (n.isTransfer) {
            if (n.walkDistanceM >= 1.0) "도보 ${formatDistSpoken(n.walkDistanceM)} 이동해 ${n.label} 승차입니다."
            else "${n.label}로 환승하세요."
        } else {
            if (n.walkDistanceM >= 1.0) "도보 ${formatDistSpoken(n.walkDistanceM)} 이동하면 목적지입니다."
            else "잠시 후 목적지입니다."
        }
    }

    /** 모의주행 하차 안내용 — 1정거장 전·하차 시점 공통으로 붙일 요약 한 줄(`하차 후 …`). 없으면 빈 문자열. */
    fun suffixFor(n: NextAfterRide?): String = n?.let { alightGuide(it) }.orEmpty()

    /** 모의주행 하차 TTS에 붙일 문장(`도보 … 이동해 … 승차입니다.`) — 없으면 빈 문자열. */
    fun spokenFor(n: NextAfterRide?): String = n?.let { spokenNextAfterRide(it) }.orEmpty()

    fun formatDistShort(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.1fkm", m / 1000.0) else "${m.roundToInt()}m"

    fun formatDistSpoken(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.1f킬로미터", m / 1000.0) else "${m.roundToInt()}미터"
}
