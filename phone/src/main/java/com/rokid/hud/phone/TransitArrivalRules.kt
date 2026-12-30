package com.rokid.hud.phone

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * v3.5 **대중교통 실시간 도착 안내 규칙** — 공공데이터(TAGO 버스 / 서울 지하철)에서 받은
 * 도착 예정 시간(초)을 **음성 문장**과 **안경 3분할 HUD 한 줄**로 바꾼다.
 *
 * 사용자 요청(2026-12-18): *"버스정류장이나 지하철역 도착시 실시간 도착 예정 정보를
 * 음성으로 안내하고 안경 HUD 글자로도 보여 줘"*
 *
 * | 수단 | HUD 글 | 음성 |
 * | --- | --- | --- |
 * | 버스 (3분) | `72번 · 3분 후 도착` | `약 3분 후 72번 버스 도착 예정입니다.` |
 * | 버스 (1분 이하) | `72번 · 잠시 후 도착` | `잠시 후 72번 버스 도착 예정입니다.` |
 * | 지하철 (2분, 인천 방면) | `1호선 인천행 · 2분 후` | `약 2분 후 1호선 인천 방면 열차 도착 예정입니다.` |
 * | 지하철 (1분 이하) | `1호선 인천행 · 잠시 후` | `잠시 후 1호선 인천 방면 열차 도착 예정입니다.` |
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`TransitArrivalRulesTest`)로 검증한다.
 */
data class TransitArrivalInfo(
    /** `bus` | `subway` */
    val kind: String,
    /** 노선 표기 원문 — 버스 `72`, 지하철 `1호선`·`수도권 1호선` */
    val line: String,
    /** 지하철 방면/행선지 — `인천` (버스는 빈 문자열이어도 된다) */
    val direction: String = "",
    /** 도착까지 남은 초 (0 이상) */
    val etaSec: Int,
    /** 버스: 남은 정거장 수(모르면 -1) */
    val stopsLeft: Int = -1,
    /** v0.91 (#5): TAGO SubwayInfo 시간표 기반 도착 예정인지 — `시간표 기준` 라벨을 붙인다. */
    val timetableBased: Boolean = false
)

object TransitArrivalRules {

    /** 실시간 도착 정보를 다시 조회하는 최소 간격(ms) — 대기 중 분 단위 갱신에 충분하다. */
    const val REFRESH_INTERVAL_MS = 20_000L

    /** 정류장/역에 **접근**했다고 보고 실시간 도착을 조회하기 시작하는 거리(m) */
    const val APPROACH_RADIUS_M = 250.0

    /** 정류장/역에 **도착·대기** 중으로 보는 거리(m) */
    const val AT_STOP_RADIUS_M = 300.0

    /** 이 시간(초) 이하면 `잠시 후`로 말한다 — 사용자 기준 "1분 이하". */
    const val SOON_SEC = 60

    /** 조회를 다시 할 때인가 — 첫 조회([lastFetchMs] <= 0)이거나 [REFRESH_INTERVAL_MS] 가 지났을 때. */
    fun shouldRefresh(lastFetchMs: Long, nowMs: Long): Boolean =
        lastFetchMs <= 0L || nowMs - lastFetchMs >= REFRESH_INTERVAL_MS

    /** 버스 노선 표기 — `72` → `72번`. 이미 `번`이 붙었거나 다른 표기면 그대로 둔다. */
    fun busLineLabel(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return "버스"
        if (t.endsWith("번")) return t
        return if (t.all { it.isDigit() }) "${t}번" else t
    }

    /** 지하철 노선 표기 — `수도권 1호선` → `1호선`, `2호선` 그대로, 그 밖의 노선명은 그대로. */
    fun subwayLineLabel(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return "지하철"
        val m = Regex("(\\d{1,2})\\s*호선").find(t)
        if (m != null) return "${m.groupValues[1]}호선"
        return t
    }

    /** 방면 이름 정리 — `인천` (괄호·점 부가정보 제거). */
    fun directionLabel(raw: String): String = TransitStopVoiceRules.cleanName(raw)

    /** 지하철·철도 구간인가. */
    fun isSubway(info: TransitArrivalInfo): Boolean = isSubwayKind(info.kind)

    fun isSubwayKind(kind: String): Boolean =
        kind.equals("subway", true) || kind.equals("train", true) ||
            kind.equals("rail", true) || kind.equals("metro", true)

    /** 도착까지 남은 분 — 1분 이하는 0, 그 밖에는 반올림(최소 1분). */
    fun etaMinutes(etaSec: Int): Int {
        val sec = etaSec.coerceAtLeast(0)
        if (sec <= SOON_SEC) return 0
        return max(1, (sec / 60.0).roundToInt())
    }

    /** 음성용 시간 표현 — `약 3분 후` / `잠시 후` */
    fun etaSpeech(etaSec: Int): String {
        val m = etaMinutes(etaSec)
        return if (m <= 0) "잠시 후" else "약 ${m}분 후"
    }

    /** HUD 용 시간 표현 — `3분 후` / `잠시 후` */
    fun etaHud(etaSec: Int): String {
        val m = etaMinutes(etaSec)
        return if (m <= 0) "잠시 후" else "${m}분 후"
    }

    /** v0.91 (#5): 도착 예정 시각 `HH:MM` (기기 지역 시간) — 지금 + 남은 초. */
    fun arrivalClock(etaSec: Int, nowMs: Long): String = formatClock(nowMs + etaSec.coerceAtLeast(0) * 1000L)

    /** v0.91 (#5): epoch ms → `HH:MM` */
    fun formatClock(epochMs: Long): String =
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(epochMs))

    /** v0.91 (#5): 음성용 시각 — `12시 55분` */
    fun speechClock(etaSec: Int, nowMs: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs + etaSec.coerceAtLeast(0) * 1000L }
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val m = cal.get(java.util.Calendar.MINUTE)
        return "${h}시 ${m}분"
    }

    /** v0.91 (#5): HUD 꼬리표 — ` (12:55)` · 시간표 기반이면 ` (12:55·시간표 기준)` — 시각은 지금 기준. */
    fun clockSuffix(info: TransitArrivalInfo, nowMs: Long, includeSuffix: Boolean = true): String {
        if (!includeSuffix) return ""
        val clock = arrivalClock(info.etaSec, nowMs)
        return if (info.timetableBased) " ($clock·시간표 기준)" else " (${clock})"
    }

    /**
     * 음성 문장 — `약 3분 후 72번 버스 도착 예정입니다.` /
     * `약 2분 후 1호선 인천 방면 열차 도착 예정입니다.`
     * v0.91 (#5): 예정 시각을 함께 읽는다 — `약 3분 후, 12시 55분경 72번 버스 도착 예정입니다.`
     */
    fun speechText(info: TransitArrivalInfo, nowMs: Long = System.currentTimeMillis()): String {
        val eta = etaSpeech(info.etaSec)
        val clock = "${speechClock(info.etaSec, nowMs)}경"
        if (!isSubway(info)) {
            val line = busLineLabel(info.line)
            val vehicle = if (line.endsWith("버스")) line else "$line 버스"
            return "$eta, $clock $vehicle 도착 예정입니다."
        }
        val line = subwayLineLabel(info.line)
        val dir = directionLabel(info.direction)
        val dirPart = if (dir.isBlank()) "" else " $dir 방면"
        return "$eta, $clock $line$dirPart 열차 도착 예정입니다."
    }

    /**
     * HUD 한 줄 — v0.91 (#5): `72번 · 3분 후 (12:55)` / `1호선 인천 방향 · 2분 후 (12:54)`
     * (지하철은 화면도 `방향` 접미로 통일, 시간표 기반이면 `시간표 기준` 표기).
     */
    fun hudText(info: TransitArrivalInfo, nowMs: Long = System.currentTimeMillis()): String {
        val eta = etaHud(info.etaSec)
        val suffix = clockSuffix(info, nowMs)
        if (!isSubway(info)) return "${busLineLabel(info.line)} · $eta$suffix"
        val line = subwayLineLabel(info.line)
        val dir = directionLabel(info.direction)
        val head = if (dir.isBlank()) line else "$line $dir 방향"
        return "$head · $eta$suffix"
    }

    /** v0.91 (#5): 실시간 도착 정보를 불러오지 못했을 때 한 줄(투명 안내). */
    fun unavailableText(kind: String): String =
        if (isSubwayKind(kind)) "실시간 도착 정보 없음" else "실시간 도착 정보 없음"

    /**
     * 기존 [PublicTransitArrivalClient] 의 표시 문자열(예: `실시간 약 3분 후 도착 (2정거장 전)`,
     * `실시간 3분 후 도착 · 성수행`)을 HUD 한 줄로 바꾼다. 형식을 알아볼 수 없으면 빈 문자열.
     */
    fun hudFromRealtime(kind: String, line: String, direction: String, realtime: String, nowMs: Long = System.currentTimeMillis()): String {
        val text = realtime.trim()
        if (text.isEmpty()) return ""
        val soon = text.contains("곧 도착")
        val minMatch = Regex("(\\d+)\\s*분").find(text)
        // v0.91 (#5): ODsay `realtime` 은 `3:30`(m:ss) 형식도 온다.
        val msMatch = Regex("^\\s*(\\d{1,3}):(\\d{2})\\s*$").find(text)
        val etaSec = when {
            minMatch != null -> (minMatch.groupValues[1].toIntOrNull() ?: return "") * 60
            msMatch != null -> (msMatch.groupValues[1].toIntOrNull() ?: return "") * 60 + (msMatch.groupValues[2].toIntOrNull() ?: 0)
            soon -> 30
            else -> return ""
        }
        var dir = directionLabel(direction)
        if (isSubwayKind(kind) && dir.isBlank()) {
            val after = text.substringAfter("·", "").trim()
            dir = directionLabel(after.removeSuffix("행"))
        }
        return hudText(TransitArrivalInfo(kind, line, dir, etaSec), nowMs)
    }

    /** v0.91 (#5): 도보로 정류장·역에 도착했다고 보는 거리(m) — 이 안이면 APPROACH 가 아니라 AT_STOP(표시). */
    const val WALK_AT_STOP_RADIUS_M = 60.0

    /** 지금 실시간 도착 정보를 조회할 단계. */
    enum class Phase { NONE, APPROACH, AT_STOP }

    /**
     * 지금 실시간 도착 정보를 조회할 단계 — 정류장/역에 **접근**(도보 250m 안) 또는
     * **도착·대기**(승차 스텝이거나 다음이 승차인 도보 스텝이면서 정류장/역 300m 안).
     * v0.91 (#5 TRANSIT-REALTIME-ARRIVAL-3PATH-01): 도보→승차(AT_STOP 포함)까지 300m 안이면 AT_STOP —
     * 표시는 AT_STOP 에서만, APPROACH 는 사전 조회(캐시) 전용이다([displaysAt]).
     */
    fun phaseFor(
        onRideStep: Boolean,
        nextIsRideStep: Boolean,
        distToBoardStopM: Double,
        transitCursor: Int
    ): Phase {
        if (!distToBoardStopM.isFinite() || distToBoardStopM < 0.0) return Phase.NONE
        if (onRideStep) {
            return if (transitCursor <= 0 && distToBoardStopM <= AT_STOP_RADIUS_M) Phase.AT_STOP
            else Phase.NONE
        }
        if (nextIsRideStep) {
            // v0.91 (#5): 도보 중 정류장·역 60m 안 = 도착(AT_STOP, 표시) · 그 밖 250m 안 = APPROACH(사전 조회만)
            if (distToBoardStopM <= WALK_AT_STOP_RADIUS_M) return Phase.AT_STOP
            if (distToBoardStopM <= APPROACH_RADIUS_M) return Phase.APPROACH
        }
        return Phase.NONE
    }

    /** v0.91 (#5): 이 단계에서 HUD·음성으로 도착 예정을 보여 주는가 — 도착·대기(AT_STOP)만. APPROACH 는 캐시만. */
    fun displaysAt(phase: Phase): Boolean = phase == Phase.AT_STOP

    /**
     * v3.5: 하단 3분할 왼쪽 아이콘 모드 — `driving` | `walking` | `bus` | `subway`.
     * 도보 안내(대중교통 도보 구간 포함)면 `walking`, 대중교통 승차 스텝이면 수단에 따라
     * `bus`/`subway`, 차량은 `driving`.
     */
    fun iconModeFor(travelModeKey: String, walkingGuidance: Boolean, stepTransitType: String): String {
        if (walkingGuidance) return "walking"
        if (travelModeKey.equals(TravelMode.WALKING.key, true)) return "walking"
        // v5.3: 자전거 — 안경 3분할 왼쪽 아이콘 모드 `bicycle`
        if (travelModeKey.equals(TravelMode.BICYCLE.key, true)) return "bicycle"
        if (travelModeKey.equals(TravelMode.TRANSIT.key, true)) {
            val t = stepTransitType.trim().uppercase()
            return when {
                t == "WALK" -> "walking"
                // v6.2 P1-1 (T03): KTX·기차는 지하철이 아니라 `train` 아이콘 모드로 보낸다.
                t == "TRAIN" || t == "RAIL" || t.contains("TRAIN") -> "train"
                t == "SUBWAY" || t == "METRO" -> "subway"
                t.contains("SUB") -> "subway"
                else -> "bus"
            }
        }
        return "driving"
    }
}

/**
 * v3.5 승차 기회(승차 스텝)별 실시간 도착 안내 **중복 발화 방지** — 같은 정류장/역의
 * 도착 예정 안내는 한 번만 읽는다. 조회는 계속되어 HUD 글(몇 분 후)은 갱신된다.
 */
class TransitArrivalVoiceTracker {
    private val spokenKeys = HashSet<String>()

    /** [key] 승차 기회의 첫 발화면 true 로 표시하고, 두 번째부터는 false. */
    @Synchronized
    fun markSpoken(key: String): Boolean {
        if (key.isBlank()) return false
        return spokenKeys.add(key)
    }

    @Synchronized
    fun reset() {
        spokenKeys.clear()
    }
}
