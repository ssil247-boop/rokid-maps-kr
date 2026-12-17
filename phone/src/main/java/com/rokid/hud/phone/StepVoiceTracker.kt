package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * v2.24: 차량 길안내 **단계별 거리 구간 음성 안내** 규칙 — 티맵·네이버내비처럼 다음 회전까지 남은
 * 거리에 따라 여러 번 미리 알려 준다.
 *
 * 사용자 피드백(2026-12-17): *"내비앱 티맵이나 네이버내비처럼 음성 길안내해야지"*
 *
 * v2.23까지는 스텝이 **바뀌는 순간에만** `안내문구, 1.2킬로미터 후`를 한 번 읽었다. 그래서
 *  - 한 스텝(회전)마다 한 번만 들리고,
 *  - `"우회전, 1.2킬로미터 후"` 처럼 거리가 뒤에 붙어 말이 거꾸로였으며,
 *  - 회전이 코앞일 때 다시 말해 주지 않았다.
 *
 * v2.24부터는 다음 회전까지 남은 거리로 다섯 구간에서 **각각 한 번씩** 읽는다.
 *
 * | 구간 | 남은 거리 | 문장 예 |
 * | --- | --- | --- |
 * | [Band.FAR] | 800m 초과(새 스텝 진입 때 1회) | `약 1.2킬로미터 앞, 만수사거리 방면 우회전입니다.` |
 * | [Band.NEAR_500] | 350m 초과 ~ 550m 이하 | `약 500미터 앞, 만수사거리 방면 우회전입니다.` |
 * | [Band.NEAR_300] | 180m 초과 ~ 350m 이하 | `300미터 앞, 만수사거리 방면 우회전입니다.` |
 * | [Band.NEAR_100] | 60m 초과 ~ 180m 이하 | `100미터 앞, 만수사거리 방면 우회전입니다.` |
 * | [Band.IMMINENT] | 60m 이하 | `잠시 후, 만수사거리 방면 우회전입니다.` |
 *
 * 안드로이드에 의존하지 않는 순수 규칙·상태라 JVM 단위 테스트에서 그대로 검증한다
 * (`StepVoiceTrackerTest`, `DrivingSimulationTest`).
 */
object StepVoiceRules {

    /** 새 스텝에서 미리 알려 주는 거리(m) — 이보다 멀면 안읽고 기다린다. */
    const val FAR_M = 800.0

    /** 500m 구간 상한(m) */
    const val NEAR_500_MAX_M = 550.0
    /** 500m 구간 하한(m) */
    const val NEAR_500_MIN_M = 350.0
    /** 300m 구간 상한(m) */
    const val NEAR_300_MAX_M = 350.0
    /** 300m 구간 하한(m) */
    const val NEAR_300_MIN_M = 180.0
    /** 100m 구간 상한(m) */
    const val NEAR_100_MAX_M = 180.0
    /** 100m 구간 하한(m) */
    const val NEAR_100_MIN_M = 60.0
    /** "잠시 후"로 읽는 거리(m) */
    const val IMMINENT_M = 60.0

    /** 거리 구간 — 가까운 순서(작을수록 회전에 가깝다). */
    enum class Band(val key: String) {
        IMMINENT("imminent"),
        NEAR_100("100"),
        NEAR_300("300"),
        NEAR_500("500"),
        FAR("far")
    }

    /** 남은 거리로 지금 알려야 할 구간. 어느 구간에도 들지 않으면 null(550m 초과 ~ 800m 이하). */
    fun bandFor(distM: Double): Band? = when {
        distM.isNaN() || distM < 0.0 -> null
        distM <= IMMINENT_M -> Band.IMMINENT
        distM <= NEAR_100_MAX_M -> Band.NEAR_100
        distM <= NEAR_300_MAX_M -> Band.NEAR_300
        distM <= NEAR_500_MAX_M -> Band.NEAR_500
        distM > FAR_M -> Band.FAR
        else -> null
    }

    /** 거리 문구 — `약 1.2킬로미터 앞`, `약 900미터 앞`, `300미터 앞`, `잠시 후`. */
    fun distancePhrase(band: Band, distM: Double, imperial: Boolean = false): String = when (band) {
        Band.FAR -> "약 " + DistancePhrase.approx(distM, imperial) + " 앞"
        Band.NEAR_500 -> if (imperial) "약 0.3마일 앞" else "약 500미터 앞"
        Band.NEAR_300 -> DistancePhrase.fixed(300.0, imperial) + " 앞"
        Band.NEAR_100 -> DistancePhrase.fixed(100.0, imperial) + " 앞"
        Band.IMMINENT -> "잠시 후"
    }

    /**
     * 안내문구를 말로 다듬는다.
     * - `"우회전 — 만수사거리"` → `("우회전", "만수사거리")` (TMAP·네이버는 `회전 — 지점명` 형태)
     * - 안내문구가 없으면 maneuver 로 회전 이름을 만든다.
     */
    fun splitInstruction(instruction: String, maneuver: String): Pair<String, String> {
        val raw = instruction.trim()
        if (raw.isEmpty()) return Pair(WalkVoiceRules.turnWord(maneuver), "")
        val parts = raw.split("—", "-", "–")
        val label = parts.firstOrNull()?.trim().orEmpty()
        val place = parts.drop(1).joinToString(" ").trim()
        val spoken = if (label.isEmpty()) WalkVoiceRules.turnWord(maneuver) else label
        return Pair(spoken, place)
    }

    /** 도착 안내인지 — `목적지 도착` / `arrive`. */
    fun isArrival(instruction: String, maneuver: String): Boolean {
        val m = maneuver.trim().lowercase()
        if (m == "arrive" || m.contains("arrive")) return true
        val label = splitInstruction(instruction, maneuver).first
        return label.contains("목적지") || label.contains("도착")
    }

    /** 출발 스텝인지 — 출발할 때는 "약 1킬로미터 앞, 출발입니다"를 읽지 않는다. */
    fun isDeparture(instruction: String, maneuver: String): Boolean {
        val m = maneuver.trim().lowercase()
        if (m == "depart" || m.contains("depart")) return true
        return splitInstruction(instruction, maneuver).first.startsWith("출발")
    }

    /**
     * 한 구간의 안내 문장.
     *
     * @param band 지금 알려야 할 거리 구간
     * @param instruction 다음 안내 지점의 안내문구(예: `우회전 — 만수사거리`)
     * @param maneuver 다음 안내 지점의 방향 표기(예: `right`)
     * @param landmark 회전 지점 대표 상점·건물(없으면 빈 문자열)
     * @param distM 남은 거리(m) — [Band.FAR] 에서만 실제 거리를 읽는다
     */
    fun announcement(
        band: Band,
        instruction: String,
        maneuver: String,
        landmark: String = "",
        distM: Double = 0.0,
        imperial: Boolean = false
    ): String {
        val dist = distancePhrase(band, distM, imperial)
        if (isArrival(instruction, maneuver)) {
            return if (band == Band.IMMINENT) "$dist, 목적지에 도착합니다."
            else "$dist, 목적지입니다."
        }
        val (label, place) = splitInstruction(instruction, maneuver)
        // 방면: 안내문구의 지점명을 우선하고, 없으면 회전 지점 대표 건물을 쓴다.
        val toward = place.ifBlank { landmark.trim() }
        val core = if (toward.isNotBlank()) "$toward 방면 $label" else label
        return "$dist, ${core}입니다."
    }
}

/** 거리 문구 만들기 — 소수점·단위를 말로 읽기 좋게. */
internal object DistancePhrase {

    /** 약 100m 단위로 반올림한 어림 거리 — `약 1.2킬로미터`, `약 900미터`. */
    fun approx(meters: Double, imperial: Boolean = false): String {
        val d = meters.coerceAtLeast(0.0)
        if (imperial) {
            val miles = d / 1609.344
            if (miles >= 0.2) return String.format(java.util.Locale.US, "%.1f마일", miles)
            return "${((d * 3.28084 / 50.0).roundToInt() * 50)}피트"
        }
        // 100m 단위로 어림한 값이 1,000m 이상이면 킬로미터로 읽는다("약 1000미터" 대신 "약 1.0킬로미터").
        // 휴대폰 로케일이 쉼표 소수점을 쓰는 지역이어도 "1.0킬로미터"가 되도록 Locale.US 를 고정한다.
        val rounded = (d / 100.0).roundToInt() * 100.0
        if (rounded >= 1000.0) {
            return String.format(java.util.Locale.US, "%.1f킬로미터", rounded / 1000.0)
        }
        return "${rounded.roundToInt()}미터"
    }

    /** 고정 거리 — `300미터`, `0.2마일`. */
    fun fixed(meters: Double, imperial: Boolean = false): String {
        if (imperial) {
            val miles = meters / 1609.344
            return if (miles >= 0.1) String.format(java.util.Locale.US, "%.1f마일", miles)
            else "${(meters * 3.28084).roundToInt()}피트"
        }
        return "${meters.roundToInt()}미터"
    }
}

/**
 * v2.24: 차량 안내 스텝별 거리 구간 발화 상태 기계.
 *
 * - 스텝([announce] 의 `index`)이 바뀌면 발화 이력을 지우므로, **연속으로 같은 안내문구**인
 *   두 회전(예: `우회전 — 하나은행` → `우회전 — 하나은행`)도 각각 안내된다.
 * - 같은 스텝 안에서는 구간마다 한 번만 말한다. 더 가까운 구간을 읽으면 지난 구간은 모두
 *   읽은 것으로 표시해, GPS 흔들림으로 거리가 잠깐 늘어나도 먼 구간을 다시 읽지 않는다.
 * - 리라우팅·경로 재계산·안내 종료 때 [reset] 으로 초기화한다.
 */
class StepVoiceTracker {

    /** 지금 안내 중인 스텝 번호 — 바뀌면 구간 이력을 지운다. */
    private var stepIndex: Int = -1
    private val spoken = HashSet<String>()

    /** 마지막으로 만든 문장(디버그·테스트용). */
    var lastText: String = ""
        private set

    /** 경로가 새로 계산되거나 안내가 끝날 때 초기화한다. */
    fun reset() {
        stepIndex = -1
        spoken.clear()
        lastText = ""
    }

    /** 지금까지 이 스텝에서 읽은 구간 키(테스트·디버그용). */
    fun spokenKeys(): Set<String> = spoken.toSet()

    /** 현재 기억하는 스텝 번호(테스트·디버그용). */
    fun currentStepIndex(): Int = stepIndex

    /**
     * 다음 안내 지점까지 [distM] 남았을 때 말할 문장. 없으면 null.
     *
     * @param index 현재 스텝 번호(바뀌면 발화 이력 초기화)
     * @param instruction 다음 안내 지점의 안내문구
     * @param maneuver 다음 안내 지점의 방향 표기
     * @param distM 다음 안내 지점까지 남은 거리(m)
     * @param landmark 다음 안내 지점의 대표 상점·건물(없으면 빈 문자열)
     */
    fun announce(
        index: Int,
        instruction: String,
        maneuver: String,
        distM: Double,
        landmark: String = "",
        imperial: Boolean = false
    ): String? {
        if (index != stepIndex) {
            stepIndex = index
            spoken.clear()
        }
        if (distM.isNaN() || distM < 0.0) return null
        if (StepVoiceRules.isDeparture(instruction, maneuver)) return null

        val band = StepVoiceRules.bandFor(distM) ?: return null
        if (!spoken.add(band.key)) return null
        // 더 먼 구간은 이미 지난 것으로 표시 — 뒤늦게 거리가 늘어나도 다시 읽지 않는다.
        for (b in StepVoiceRules.Band.values()) {
            if (b.ordinal > band.ordinal) spoken.add(b.key)
        }
        val text = StepVoiceRules.announcement(band, instruction, maneuver, landmark, distM, imperial)
        lastText = text
        return text
    }
}
