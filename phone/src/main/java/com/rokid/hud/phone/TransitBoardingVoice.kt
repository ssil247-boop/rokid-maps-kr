package com.rokid.hud.phone

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.round

/**
 * v3.4 **대중교통 승차 안내 문장 규칙** — 대중교통 안내를 시작하자마자(첫 구간이 도보이면)
 * "어느 정류장/역까지 걸어가서 몇 번 버스(또는 몇 호선 어느 방면 지하철)를 타는지"를 먼저 읽고,
 * 그 정류장/역에 도착하면 "○○정류장에 도착했습니다. 72번 버스에 탑승하세요."처럼 다시 한 번 알려 준다.
 *
 * 사용자 요청(2026-12-18): *\"대중교통시에도 길안내 시작합니다. 음성후 먼저 도보로 몇번버스나 지하철 이동후
 * 지하철은 어느방향노선 타야하는지 버스는 몇번타야하는지 ... 버스정류장 도착하면, 몇번버스타라고 안내\"*
 *
 * | 시점 | 문장 |
 * | --- | --- |
 * | 도보 구간 시작 | `도보로 시청앞 정류장까지 이동해 72번 버스를 타세요.` |
 * |  | `도보로 인천역까지 이동해 1호선 인천 방면 지하철을 타세요.` |
 * | 정류장/역 도착 | `시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요.` |
 * |  | `인천역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요.` |
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`TransitBoardingVoiceTest`)로 검증한다.
 */
object TransitBoardingRules {

    /** 지하철·철도 승차 구간인지 (버스는 false) */
    fun isSubway(step: NavigationStep): Boolean =
        step.transitType.uppercase().let { it == "SUBWAY" || it == "RAIL" || it == "TRAIN" || it == "METRO" }

    /** v6.2: 기차(KTX·SRT·무궁화 등) 승차 구간인지 — "지하철"이 아니라 "기차"로 호칭한다. */
    fun isTrain(step: NavigationStep): Boolean =
        step.transitType.uppercase().let { it == "TRAIN" || it == "RAIL" }

    /** 정류장/역 표기 — 버스는 `정류장`, 지하철은 `역`. */
    fun unit(step: NavigationStep): String = TransitStopVoiceRules.unit(isSubway(step))

    /** 승차 정류장/역 이름 — `boardStop` 이 비면 경유 정류장의 첫 곳으로 대신한다. */
    fun boardStopName(step: NavigationStep): String {
        val cleaned = TransitStopVoiceRules.cleanName(step.boardStop)
        if (cleaned.isNotBlank()) return cleaned
        val first = step.transitStops.firstOrNull()?.name.orEmpty()
        return TransitStopVoiceRules.cleanName(first)
    }

    /**
     * 지하철 방면 이름 — `1호선 인천 방면` 의 `인천`.
     * ODsay `way` · Google `headsign` · TMAP `way` 로 받은 [NavigationStep.transitDirection] 을 쓰고,
     * 없으면 하차역(마지막 경유역) 쪽으로 가는 열차로 안내한다.
     */
    fun directionName(step: NavigationStep): String {
        val d = TransitStopVoiceRules.cleanName(step.transitDirection)
        if (d.isNotBlank()) return d
        val alight = TransitStopVoiceRules.cleanName(step.alightStop)
        if (alight.isNotBlank()) return alight
        val last = step.transitStops.lastOrNull()?.name.orEmpty()
        return TransitStopVoiceRules.cleanName(last)
    }

    /** 노선 이름 — 버스 `72` → `72번`, 그 밖에는 API 가 준 이름 그대로. */
    private fun lineLabel(step: NavigationStep): String {
        val raw = step.transitLine.trim()
        if (raw.isEmpty()) return ""
        if (!isSubway(step) && raw.all { it.isDigit() }) return "${raw}번"
        return raw
    }

    /** 승차 대상(타세요): 버스 `72번 버스`, 지하철 `1호선 인천 방면 지하철`, 기차 `KTX … 기차` */
    fun vehicleName(step: NavigationStep): String {
        if (!isSubway(step)) return SummaryBuilder.rideLabel(step)
        val line = lineLabel(step)
        val dir = directionName(step)
        val noun = if (isTrain(step)) "기차" else "지하철"
        return when {
            line.isBlank() && dir.isBlank() -> noun
            line.isBlank() -> "$dir 방면 $noun"
            dir.isBlank() -> "$line $noun"
            else -> "$line $dir 방면 $noun"
        }
    }

    /** 승차 대상(탑승하세요): 버스 `72번 버스`, 지하철 `1호선 인천 방면 열차`, 기차 `KTX … 열차` */
    fun boardingName(step: NavigationStep): String {
        if (!isSubway(step)) return SummaryBuilder.rideLabel(step)
        val line = lineLabel(step)
        val dir = directionName(step)
        val train = isTrain(step)
        return when {
            line.isBlank() && dir.isBlank() -> if (train) "기차" else "열차"
            line.isBlank() -> "$dir 방면 " + if (train) "기차" else "열차"
            dir.isBlank() -> "$line " + if (train) "기차" else "열차"
            else -> "$line $dir 방면 " + if (train) "열차" else "열차"
        }
    }

    /** `○○정류장` / `○○역` — 이름에 이미 단위가 붙어 있으면 두 번 붙이지 않는다. */
    fun stopLabel(step: NavigationStep): String {
        val name = boardStopName(step)
        val u = unit(step)
        return when {
            name.isBlank() -> u
            name.endsWith(u) -> name
            u == "역" -> "${name}역"
            else -> "$name 정류장"
        }
    }

    /** 도보 속도 가정(m/s) — 대중교통 도보 구간 소요 시간 계산(기존 도보 구간 추정과 같은 1.2m/s). */
    const val WALK_SPEED_MPS = 1.2

    /** 도보 거리(말) — 1km 미만은 `240미터`, 이상은 `1.2킬로미터`. */
    fun walkDistancePhrase(distM: Double): String {
        val d = distM.coerceAtLeast(0.0)
        return if (d >= 1000.0) String.format(java.util.Locale.US, "%.1f킬로미터", d / 1000.0)
        else "${round(d).toInt()}미터"
    }

    /** 도보 소요 시간(분, 반올림·최소 1분) — 240m→약 3분, 350m→약 5분. */
    fun walkMinutes(distM: Double): Int {
        val mins = (distM.coerceAtLeast(0.0) / WALK_SPEED_MPS / 60.0).roundToInt()
        return max(1, mins)
    }

    /**
     * 첫 승차 안내 — `도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요.`
     * `도보로 350미터 약 5분 이동 후 인천역에서 1호선 인천 방면 지하철을 타세요.`
     * @param walkDistanceM 도보 구간 거리(m) — 모르면(0 이하·NaN) 예전 문장으로 안내한다.
     */
    fun walkToBoardText(step: NavigationStep, walkDistanceM: Double): String {
        val vehicle = vehicleName(step)
        val stop = stopLabel(step)
        if (!walkDistanceM.isFinite() || walkDistanceM <= 0.0) {
            return "도보로 ${stop}까지 이동해 $vehicle${josaEul(vehicle)} 타세요."
        }
        return "도보로 ${walkDistancePhrase(walkDistanceM)} 약 ${walkMinutes(walkDistanceM)}분 이동 후 " +
            "${stop}에서 $vehicle${josaEul(vehicle)} 타세요."
    }

    /** 정류장/역 도착 승차 안내 — `○○정류장에 도착했습니다. 72번 버스에 탑승하세요.` */
    fun arrivedText(step: NavigationStep): String =
        "${stopLabel(step)}에 도착했습니다. ${boardingName(step)}에 탑승하세요."

    /** 목적어 조사 `을`/`를` — 마지막 글자에 받침이 있으면 `을`. */
    internal fun josaEul(word: String): String {
        val last = word.trim().lastOrNull() ?: return "을"
        val code = last.code
        if (code in 0xAC00..0xD7A3) {
            return if ((code - 0xAC00) % 28 != 0) "을" else "를"
        }
        return "을"
    }
}
