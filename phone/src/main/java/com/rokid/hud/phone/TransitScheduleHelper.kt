package com.rokid.hud.phone

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 대중교통 경로에 **출발·도착 시각**과 **실시간 도착 정보**를 채워 넣는다.
 *
 * 1) 시각: 경로 API가 준 시각(Google `departure_time.text` 등)을 `HH:mm`으로 정리하고,
 *    주지 않는 구간(TMAP·ODsay)은 지금 시각 + 누적 소요시간으로 예정 시각을 계산한다.
 * 2) 실시간: 승차 구간마다 공공데이터(TAGO 버스 / 서울 지하철)에서 도착 예정 정보를 조회한다.
 *    키가 없거나 조회에 실패하면 예정 시각만 남기고 조용히 넘어간다.
 */
object TransitScheduleHelper {

    private const val MAX_REALTIME_STEPS = 2

    /**
     * @param includeRealtime true 면 실시간 도착(TAGO·서울 지하철) 조회까지 채운다.
     *   여러 대중교통 후보를 한 번에 나열할 때는 false 로 두어(KST 시각만 계산) 목록이 빨리 뜨게 하고,
     *   각 후보의 첫 승차 정류장 실시간 도착은 화면에서 후보별로 따로 조회한다.
     */
    fun enrich(result: RouteResult, keys: RouteApiKeys, includeRealtime: Boolean = true): RouteResult {
        if (result.steps.none { isRide(it) }) return result

        var processed = withClockTimes(result, System.currentTimeMillis())
        if (includeRealtime && keys.hasTransitRealtime) {
            processed = withRealtime(processed, keys)
        }
        return processed
    }

    private fun withClockTimes(result: RouteResult, nowMs: Long): RouteResult {
        var cumSec = 0.0
        var changed = false
        val steps = result.steps.map { step ->
            // v6.2 P1-3 (T10): 시각표가 없는 기차·고속버스 구간에 `지금+도보시간`을 출발 시각으로 **지어내지 않는다**.
            //   API 가 준 시각이 있으면 그대로 정리만 하고, 없으면 빈 문자열로 둔다(예정 시각 미상).
            val noFabrication = step.transitType.uppercase() in setOf("TRAIN", "RAIL", "EXPRESSBUS")
            val depart = if (isRide(step)) {
                step.departTime.takeIf { it.isNotBlank() }?.let(::normalizeClock)
                    ?: if (noFabrication) "" else formatClock(nowMs + (cumSec * 1000).toLong())
            } else step.departTime
            val durSec = step.duration.coerceAtLeast(0.0)
            val arrive = if (isRide(step)) {
                step.arriveTime.takeIf { it.isNotBlank() }?.let(::normalizeClock)
                    ?: if (noFabrication && depart.isBlank()) "" else formatClock(nowMs + ((cumSec + durSec) * 1000).toLong())
            } else step.arriveTime
            cumSec += durSec
            if (depart != step.departTime || arrive != step.arriveTime) changed = true
            step.copy(departTime = depart, arriveTime = arrive)
        }
        return if (changed) result.copy(steps = steps) else result
    }

    private fun withRealtime(result: RouteResult, keys: RouteApiKeys): RouteResult {
        var used = 0
        var changed = false
        val steps = result.steps.map { step ->
            if (!isRide(step) || used >= MAX_REALTIME_STEPS) return@map step
            used++
            val text = try {
                when (step.transitType.uppercase()) {
                    "SUBWAY", "RAIL", "TRAIN" ->
                        if (keys.hasSeoulSubway) {
                            PublicTransitArrivalClient.subwayArrival(step.boardStop, step.transitLine, keys.seoulSubwayKey, step.transitDirection)
                        } else null
                    "BUS", "EXPRESSBUS" ->
                        if (keys.hasDataGoKr) {
                            PublicTransitArrivalClient.busArrival(
                                step.locationLat, step.locationLng, step.transitLine, keys.dataGoKrKey
                            )
                        } else null
                    else -> null
                }
            } catch (_: Exception) { null }
            if (text.isNullOrBlank()) step else {
                changed = true
                step.copy(realtime = text)
            }
        }
        return if (changed) result.copy(steps = steps) else result
    }

    fun isRide(step: NavigationStep): Boolean {
        val t = step.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }

    /** "오후 2:05", "14:05", "2:05 PM" → "14:05" */
    fun normalizeClock(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        val m = Regex("(\\d{1,2})\\s*:\\s*(\\d{2})").find(text) ?: return text
        var hour = m.groupValues[1].toIntOrNull() ?: return text
        val minute = m.groupValues[2]
        val isPm = text.contains("오후") || text.contains("PM", true) || text.contains("pm")
        val isAm = text.contains("오전") || text.contains("AM", true) || text.contains("am")
        if (isPm && hour < 12) hour += 12
        if (isAm && hour == 12) hour = 0
        // v6.2 P1-3 (T11): 24:10 같은 자정 넘김을 00:10 으로 정규화한다(하루 넘침 표기는 별도 없음).
        if (hour >= 24) hour %= 24
        return String.format(Locale.US, "%02d:%s", hour, minute)
    }

    /** v6.2: 자정을 넘어가는 도착 시각인지 — 출발보다 작으면 다음 날. (T11 일부) */
    fun crossesMidnight(depart: String, arrive: String): Boolean {
        val d = depart.split(":").getOrNull(0)?.toIntOrNull() ?: return false
        val a = arrive.split(":").getOrNull(0)?.toIntOrNull() ?: return false
        return arrive.isNotBlank() && a < d
    }

    fun formatClock(epochMs: Long): String =
        SimpleDateFormat("HH:mm", Locale.KOREA).format(Date(epochMs))
}
