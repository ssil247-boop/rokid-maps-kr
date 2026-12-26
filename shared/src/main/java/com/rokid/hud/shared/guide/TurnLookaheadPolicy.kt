package com.rokid.hud.shared.guide

/**
 * v0.77 (TURN-SPEED-LOOKAHEAD-01): **회전 통과 즉시 지난 안내 제거 + 다음 방향 안내를 속도별 탄력 거리부터 표시**.
 *
 * 발니님 요청(2026-12-25): `"내비 안내시 방향안내글 표시는 안내방향 지나면(통과시) 없어지고,
 * 그 앞의 안내를 속도별 탄력적으로 글씨 및 방향화살표 표시"`.
 *
 *  - 지난 회전(또는 출발 스텝)을 지나면 폰이 `turnCleared = true` 를 보낸다 → 지난 글씨·화살표는 즉시 사라진다.
 *  - 그 뒤 다가오는 회전(또는 직진 스텝 중 전방 회전)은 아래 **속도별 탄력 거리** 안에 들어왔을 때만
 *    글씨와 방향 화살표를 **동시에** 바꿔 보여 준다. 그 전에는 직진(↑)·도로명(중립)이다.
 *
 * v0.81 (TURN-ARROW-SPEED-ADAPTIVE-DIST-01): 지도 자동 확대([SpeedAutoZoomPolicy])와 **같은 3개 속도 구간**을 쓴다.
 *      · 도보                       → 40m
 *      · 저속 (40km/h 미만)         → 200m
 *      · 중속 (40 ~ 80km/h 미만)    → 500m
 *      · 고속 (80km/h 이상)         → 800m
 *   구간 전환은 [SpeedAutoZoomPolicy.nextTier] 의 히스테리시스(±5km/h)를 그대로 따른다 — [tier] 를 넘기면 그 값을 쓴다.
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
object TurnLookaheadPolicy {

    /** 도보·초저속에서 다음 회전을 미리 보여 주는 거리(m) */
    const val WALK_LOOKAHEAD_M = 40.0
    /** v0.81: 3구간 경계 — [SpeedAutoZoomPolicy] 와 같은 값(40·80km/h) */
    const val LOW_SPEED_KMH = SpeedAutoZoomPolicy.LOW_BOUNDARY_KMH
    const val MID_SPEED_KMH = SpeedAutoZoomPolicy.HIGH_BOUNDARY_KMH
    const val LOW_LOOKAHEAD_M = SpeedAutoZoomPolicy.LOW_TURN_LOOKAHEAD_M
    const val MID_LOOKAHEAD_M = SpeedAutoZoomPolicy.MID_TURN_LOOKAHEAD_M
    const val HIGH_LOOKAHEAD_M = SpeedAutoZoomPolicy.HIGH_TURN_LOOKAHEAD_M
    const val MAX_LOOKAHEAD_M = HIGH_LOOKAHEAD_M

    /** 지금 속도·모드에서 다음 회전 글씨·화살표를 미리 보여 줄 거리(m). */
    fun lookaheadM(speedKmh: Double, walking: Boolean = false): Double {
        if (walking) return WALK_LOOKAHEAD_M
        return SpeedAutoZoomPolicy.turnLookaheadM(SpeedAutoZoomPolicy.tierFor(speedKmh))
    }

    /** 구간을 직접 받아 선행 거리를 돌려준다(히스테리시스 적용값 [tier] 용). */
    fun lookaheadForTier(tier: SpeedAutoZoomPolicy.Tier, walking: Boolean = false): Double =
        if (walking) WALK_LOOKAHEAD_M else SpeedAutoZoomPolicy.turnLookaheadM(tier)

    /** 속도 구간 이름 — `walk` | `low` | `city` | `highway` (테스트·진단용). */
    fun tierName(speedKmh: Double, walking: Boolean = false): String {
        if (walking) return "walk"
        return when (SpeedAutoZoomPolicy.tierFor(speedKmh)) {
            SpeedAutoZoomPolicy.Tier.LOW -> "low"
            SpeedAutoZoomPolicy.Tier.MID -> "city"
            SpeedAutoZoomPolicy.Tier.HIGH -> "highway"
        }
    }

    /** 방향 전환(좌·우·유턴·회전교차로·분기·진출·합류)을 가리키는 maneuver 인가. 직진·출발·도착·빈 값은 false. */
    fun isTurnLikeManeuver(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase(java.util.Locale.US)
            ?.replace('_', ' ')?.replace('-', ' ') ?: return false
        if (m.isEmpty()) return false
        if (m == "straight" || m == "continue" || m == "depart" || m == "arrive" || m == "start") return false
        return listOf("left", "right", "uturn", "u turn", "roundabout", "rotary", "sharp", "ramp", "exit", "fork", "merge")
            .any { m.contains(it) }
    }

    /** 출발 스텝(안내문 `출발 — …` 또는 maneuver `depart`)인가. */
    fun isDepartStep(instruction: String?, maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase(java.util.Locale.US).orEmpty()
        if (m.contains("depart") || m == "start" || m.startsWith("start ")) return true
        return instruction?.trim().orEmpty().startsWith("출발")
    }

    /** 다가오는 회전(ahead)이 지금 속도의 탄력 거리 안이라 글씨·화살표를 보여 줄 때인가. */
    fun aheadVisible(
        speedKmh: Double,
        aheadDistM: Int,
        aheadManeuver: String?,
        walking: Boolean = false,
        tier: SpeedAutoZoomPolicy.Tier? = null
    ): Boolean {
        if (!isTurnLikeManeuver(aheadManeuver)) return false
        if (aheadDistM < 0) return false
        val range = if (tier != null) lookaheadForTier(tier, walking) else lookaheadM(speedKmh, walking)
        return aheadDistM.toDouble() <= range
    }

    /**
     * 가운데 안내 문장 — 회전 통과(turnCleared) 뒤에는 지난 회전 문구를 지우고,
     * 탄력 거리 안이면 다가오는 회전 문장으로 바꾼다.
     */
    fun decideInstruction(
        currentInstruction: String?,
        currentManeuver: String?,
        turnCleared: Boolean,
        aheadManeuver: String?,
        aheadInstruction: String?,
        aheadDistM: Int,
        speedKmh: Double,
        walking: Boolean = false,
        tier: SpeedAutoZoomPolicy.Tier? = null
    ): String {
        val instr = currentInstruction?.trim().orEmpty()
        val aheadOk = aheadVisible(speedKmh, aheadDistM, aheadManeuver, walking, tier)
        if (turnCleared) {
            if (aheadOk) return aheadInstruction?.trim().orEmpty()
            return CenterTurnClearPolicy.clearPassedInstruction(instr, true)
        }
        if (aheadOk) return aheadInstruction?.trim().orEmpty()
        return instr
    }

    /**
     * 가운데 방향 화살표 — 회전 통과(turnCleared) 뒤에는 직진(↑) 또는 탄력 거리 안의 다가오는 회전,
     * 그 밖에는 기존 게이트를 통과한 현재 화살표([gatedCurrentManeuver])를 그대로 쓴다.
     * 글씨([decideInstruction])와 같은 `aheadVisible` 판정을 써서 **글씨·화살표가 함께** 바뀐다.
     */
    fun decideManeuver(
        currentInstruction: String?,
        currentManeuver: String?,
        turnCleared: Boolean,
        aheadManeuver: String?,
        aheadDistM: Int,
        speedKmh: Double,
        walking: Boolean = false,
        gatedCurrentManeuver: String = "straight",
        tier: SpeedAutoZoomPolicy.Tier? = null
    ): String {
        val aheadOk = aheadVisible(speedKmh, aheadDistM, aheadManeuver, walking, tier)
        if (turnCleared) return if (aheadOk) aheadManeuver!!.trim() else "straight"
        if (aheadOk) return aheadManeuver!!.trim()
        val cur = currentManeuver?.trim().orEmpty()
        if (isDepartStep(currentInstruction, cur)) return "straight"
        return gatedCurrentManeuver
    }
}
