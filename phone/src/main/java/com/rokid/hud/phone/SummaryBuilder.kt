package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.SummaryPoint
import kotlin.math.roundToInt

/**
 * Builds the "key points" summary of a route: departure, major turns, transit rides /
 * transfers and arrival. Shown on the phone and on the glasses' summary HUD screen.
 */
object SummaryBuilder {

    private const val MAX_POINTS = 8
    /** v6.2 P1-1 (T20): 대중교통 다환승(파주→랕끝 9구간)을 뒤에서 잘라내지 않도록 더 많은 포인트를 허용한다. */
    private const val TRANSIT_MAX_POINTS = 16
    private const val MIN_TURN_SPACING_M = 80.0
    /** 여정 요약에서 이보다 짧은 도보는 눈에 거슬리지 않게 생략한다. */
    private const val CHAIN_MIN_WALK_M = 20.0

    fun build(steps: List<NavigationStep>, mode: TravelMode): List<SummaryPoint> {
        if (steps.isEmpty()) return emptyList()

        // Cumulative distance at the start of each step
        val cumBefore = DoubleArray(steps.size)
        var acc = 0.0
        for (i in steps.indices) {
            cumBefore[i] = acc
            acc += steps[i].distance.coerceAtLeast(0.0)
        }
        val totalDistance = acc
        val totalDuration = steps.sumOf { it.duration.coerceAtLeast(0.0) }

        val points = mutableListOf<SummaryPoint>()
        val first = steps.first()
        points.add(
            SummaryPoint(
                kind = "depart",
                title = "출발",
                detail = cleanInstruction(first.instruction, "출발"),
                distance = 0.0
            )
        )

        if (mode == TravelMode.TRANSIT) {
            var rideIndex = 0
            for (i in steps.indices) {
                val s = steps[i]
                if (!isRide(s)) continue
                val typeKo = transitTypeKo(s.transitType)
                val line = s.transitLine.ifBlank { typeKo }
                val title = if (rideIndex == 0) "$typeKo $line 승차" else "환승 · $typeKo $line"
                val detailParts = mutableListOf<String>()
                if (s.boardStop.isNotBlank() || s.alightStop.isNotBlank()) {
                    detailParts.add("${s.boardStop.ifBlank { "승차" }} → ${s.alightStop.ifBlank { "하차" }}")
                }
                if (s.stopCount > 0) detailParts.add("${s.stopCount}정거장")
                if (s.departTime.isNotBlank() && s.arriveTime.isNotBlank()) {
                    detailParts.add("${s.departTime} 출발 → ${s.arriveTime} 도착")
                } else if (s.departTime.isNotBlank() || s.arriveTime.isNotBlank()) {
                    detailParts.add("${s.departTime}${s.arriveTime}".trim())
                }
                if (s.realtime.isNotBlank()) detailParts.add(s.realtime)
                points.add(
                    SummaryPoint(
                        kind = if (rideIndex == 0) "ride" else "transfer",
                        title = title,
                        detail = detailParts.joinToString(" · "),
                        distance = cumBefore[i]
                    )
                )
                rideIndex++
            }
        } else {
            val turns = mutableListOf<SummaryPoint>()
            var lastKeptDist = -1e9
            for (i in steps.indices) {
                val s = steps[i]
                if (!isKeyTurn(s.maneuver)) continue
                val d = cumBefore[i]
                if (d - lastKeptDist < MIN_TURN_SPACING_M) continue
                turns.add(
                    SummaryPoint(
                        kind = "turn",
                        title = maneuverKo(s.maneuver),
                        detail = cleanInstruction(s.instruction, ""),
                        distance = d
                    )
                )
                lastKeptDist = d
                if (turns.size >= 5) break
            }
            points.addAll(turns)
        }

        // Arrival point
        val last = steps.last()
        val arriveStep = steps.lastOrNull { it.maneuver.contains("arrive", true) } ?: last
        val arriveIdx = steps.indexOf(arriveStep).coerceAtLeast(0)
        val arrivalDetail = buildString {
            append("총 ").append(formatDist(totalDistance)).append(" · 약 ").append(formatDuration(totalDuration))
            if (mode == TravelMode.TRANSIT) {
                append(" · ").append(TransitScheduleHelper.formatClock(System.currentTimeMillis() + (totalDuration * 1000).toLong())).append(" 도착 예정")
            }
        }
        points.add(
            SummaryPoint(
                kind = "arrive",
                title = "목적지 도착",
                detail = arrivalDetail,
                distance = if (arriveStep.maneuver.contains("arrive", true)) cumBefore[arriveIdx] else totalDistance
            )
        )

        val maxPoints = if (mode == TravelMode.TRANSIT) TRANSIT_MAX_POINTS else MAX_POINTS
        return if (points.size <= maxPoints) points
        else points.take(maxPoints - 1) + points.last()
    }

    // ── 대중교통 여정 한 줄 요약 ────────────────────────────────────────

    /**
     * 대중교통 경로 스텝을 "도보 240m → 72번 버스(5정거장) → 도보 120m → 15번 버스(3정거장) → 도보 180m"
     * 처럼 한 줄 여정 사슬로 만든다. 20m 미만의 짧은 도보는 생략하고, 정거장 수가 있으면
     * 버스는 `(N정거장)`, 지하철은 `(N역)`을 붙인다.
     */
    fun buildTransitChainSummary(steps: List<NavigationStep>): String {
        if (steps.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var walkAcc = 0.0
        fun flushWalk() {
            if (walkAcc >= CHAIN_MIN_WALK_M) {
                parts.add("도보 ${formatChainDist(walkAcc)}")
            } else if (walkAcc >= 1.0 && parts.isEmpty()) {
                // 출발 직후의 아주 짧은 도보라도 여정의 시작은 보여 준다.
                parts.add("도보 ${formatChainDist(walkAcc)}")
            }
            walkAcc = 0.0
        }
        for (s in steps) {
            if (isWalk(s)) {
                walkAcc += s.distance.coerceAtLeast(0.0)
                continue
            }
            if (!isRide(s)) continue
            flushWalk()
            val stops = if (s.stopCount > 0) {
                "(" + s.stopCount + (if (isSubwayLantern(s)) "역" else "정거장") + ")"
            } else ""
            parts.add(rideLabel(s) + stops)
        }
        flushWalk()
        return parts.joinToString(" → ")
    }

    /** 여정 요약을 음성으로 읽는 문장 (예: "도보 240미터, 72번 버스 5정거장, 환승 후 15번 버스 3정거장 순으로 안내합니다.") */
    fun buildTransitChainSpeech(steps: List<NavigationStep>): String {
        if (steps.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var walkAcc = 0.0
        var ridesSoFar = 0
        fun flushWalk() {
            if (walkAcc >= CHAIN_MIN_WALK_M) parts.add("도보 ${formatChainDistSpoken(walkAcc)}")
            walkAcc = 0.0
        }
        for (s in steps) {
            if (isWalk(s)) {
                walkAcc += s.distance.coerceAtLeast(0.0)
                continue
            }
            if (!isRide(s)) continue
            flushWalk()
            val label = rideLabel(s)
            val stops = if (s.stopCount > 0) " ${s.stopCount}" + (if (isSubwayLantern(s)) "역" else "정거장") else ""
            parts.add(if (ridesSoFar == 0) "$label$stops" else "환승 후 $label$stops")
            ridesSoFar++
        }
        flushWalk()
        if (parts.isEmpty()) return ""
        return parts.joinToString(", ") + " 순으로 안내합니다."
    }

    /** 다음 승차 노선 이름 (예: "2호선", "72번 버스", "지하철") */
    fun rideLabel(step: NavigationStep): String {
        val typeKo = transitTypeKo(step.transitType)
        val raw = step.transitLine.trim()
        if (raw.isBlank()) return typeKo
        if (raw.contains(typeKo) || raw.contains("호선")) return raw
        val line = if (step.transitType.equals("BUS", true) && raw.all { it.isDigit() }) "${raw}번" else raw
        return "$line $typeKo"
    }

    private fun isSubwayLantern(step: NavigationStep): Boolean =
        step.transitType.uppercase().let { it == "SUBWAY" || it == "RAIL" || it == "TRAIN" }

    private fun isWalk(s: NavigationStep): Boolean = s.transitType.equals("WALK", true)

    private fun formatChainDist(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.1fkm", m / 1000.0) else "${m.roundToInt()}m"

    private fun formatChainDistSpoken(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.1f킬로미터", m / 1000.0) else "${m.roundToInt()}미터"

    private fun isRide(s: NavigationStep): Boolean {
        val t = s.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }

    private fun isKeyTurn(maneuver: String): Boolean {
        val m = maneuver.lowercase()
        if (m == "depart" || m == "arrive" || m == "straight" || m.isBlank()) return false
        return m.contains("left") || m.contains("right") || m.contains("uturn") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("fork") ||
            m.contains("ramp") || m.contains("merge")
    }

    private fun maneuverKo(maneuver: String): String {
        val m = maneuver.lowercase()
        return when {
            m.contains("uturn") -> "U턴"
            m.contains("slight left") -> "왼쪽 방향"
            m.contains("slight right") -> "오른쪽 방향"
            m.contains("sharp left") -> "급좌회전"
            m.contains("sharp right") -> "급우회전"
            m.contains("left") -> "좌회전"
            m.contains("right") -> "우회전"
            m.contains("roundabout") || m.contains("rotary") -> "회전교차로"
            m.contains("merge") -> "합류"
            m.contains("ramp") -> "진입로"
            m.contains("fork") -> "갈림길"
            else -> "진행"
        }
    }

    fun transitTypeKo(type: String): String = when (type.uppercase()) {
        "SUBWAY", "RAIL" -> "지하철"
        "EXPRESSBUS" -> "고속버스"
        "BUS" -> "버스"
        "TRAIN" -> "기차"
        "AIRPLANE" -> "항공"
        "FERRY" -> "해운"
        "WALK" -> "도보"
        else -> "대중교통"
    }

    private fun cleanInstruction(instruction: String, fallback: String): String {
        val trimmed = instruction.trim()
        return trimmed.ifBlank { fallback }
    }

    fun formatDist(m: Double): String {
        if (!m.isFinite()) return "" // v6.0 S1-13: NaN 거리 방어
        val r = (m / 10.0).roundToInt() * 10
        // v6.0 L5-08: 반올림 후 값으로 분기 — 999.6m → "1.0 km"
        return if (m >= 1000 || r >= 1000) String.format(java.util.Locale.US, "%.1f km", m / 1000) else String.format(java.util.Locale.US, "%.0f m", m)
    }

    fun formatDuration(seconds: Double): String {
        val mins = (seconds / 60).toInt().coerceAtLeast(1)
        return if (mins >= 60) "${mins / 60}시간 ${mins % 60}분" else "${mins}분"
    }
}
