package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.SummaryPoint

/**
 * Builds the "key points" summary of a route: departure, major turns, transit rides /
 * transfers and arrival. Shown on the phone and on the glasses' summary HUD screen.
 */
object SummaryBuilder {

    private const val MAX_POINTS = 8
    private const val MIN_TURN_SPACING_M = 80.0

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

        return if (points.size <= MAX_POINTS) points
        else points.take(MAX_POINTS - 1) + points.last()
    }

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
        "BUS", "EXPRESSBUS" -> "버스"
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

    fun formatDist(m: Double): String = if (m >= 1000) String.format("%.1f km", m / 1000) else String.format("%.0f m", m)

    fun formatDuration(seconds: Double): String {
        val mins = (seconds / 60).toInt().coerceAtLeast(1)
        return if (mins >= 60) "${mins / 60}시간 ${mins % 60}분" else "${mins}분"
    }
}
