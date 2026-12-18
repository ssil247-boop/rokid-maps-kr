package com.rokid.hud.phone

import kotlin.math.max

/**
 * v3.1 **대중교통 정류장 전·후 음성 안내** — 승차 후 정류장을 지나기 **전**과 **직후**에 남은 정류장 수를 읽는다.
 *
 * 사용자 요청(2026-12-18): *"대중교통모드시 승차후 다음 정류장 지나기전 안내(남은 정류장 ㅇ개남았습니다.)
 * 지난후에도 안내추가해줘"*
 *
 * v3.0 까지는 정류장에 **도착한 순간에만** `이번 정거장은 ○○입니다. 하차까지 N정거장 남았습니다.`를
 * 한 번 읽었고, 정류장을 지나간 뒤에는 아무 말도 없었다. v3.1 부터는 정류장마다 **두 번** 읽는다.
 *
 * | 시점 | 문장 |
 * | --- | --- |
 * | 다음 정류장 접근(300m 안) | `곧 남동구청 정류장 지납니다. 하차할 구월사거리 정류장까지 3정류장 남았습니다.` |
 * | 하차 정류장 접근 | `이번 정류장 구월사거리에서 하차하세요.` (하차 후 환승·도보 안내를 이어서) |
 * | 정류장을 지난 직후 | `현재 남동구청 정류장, 하차할 구월사거리 정류장까지 2정류장 남았습니다.` |
 * | 지난 뒤 하차까지 1개 | `현재 만수동 정류장, 1정류장 남았습니다. 다음 구월사거리 정류장에서 내리세요.` |
 *
 * v3.7 사용자 지시(2026-12-18): *"대중교통시 현재 ㅇㅇ정류장 몇정류장남았습니다. 안내"* ·
 * *"목적지 ㅇㅇ정류장은 몇정류장남았습니다안내"* — 통과·진행 안내마다 **현재 정류장/역 이름과
 * 하차할 정류장/역까지 남은 정류장 수**를 함께 읽는다. 남은 수는 `정류장`으로 통일해 읽는다.
 *
 * 남은 정류장 수는 **하차 정류장까지 남은 정류장 수**(지금 타고 있는 정류장 기준)이며, 접근 안내에서는
 * 다음 정류장을 포함한 수, 통과 안내에서는 방금 지난 정류장을 뺀 수다. 그래서 두 문장의 수가 하나씩 줄어든다.
 *
 * 안드로이드에 의존하지 않는 순수 규칙·상태라 JVM 단위 테스트(`TransitStopVoiceTest`)에서 그대로 검증한다.
 */
object TransitStopVoiceRules {

    /** 접근(전) 안내 거리(m) — 다음 정류장/역이 이 안에 들어오면 한 번 읽는다. */
    const val APPROACH_RADIUS_M = 300.0

    /** GPS 음영(시간 추정)에서 접근 안내를 읽는 남은 시간(초) — 다음 정류장 통과 예정 이만큼 전. */
    const val APPROACH_LEAD_SEC = 45.0

    /** 정류장/역 "도착"으로 보는 반경(m) — `NavigationManager.TRANSIT_STOP_RADIUS_M` 과 같은 값. */
    const val STOP_RADIUS_M = 150.0

    /** 이 반경 안에 붙었다가 이만큼(m) 더 멀어지면 "지나갔다"로 본다. */
    const val PASS_MARGIN_M = 60.0

    /**
     * GPS 로 정류장을 **지나갔는지** 판정한다.
     * 다음 정류장 [STOP_RADIUS_M] 안에 가장 가깝게 붙었다가([minDistM]) 그보다 [PASS_MARGIN_M] 넘게
     * 멀어졌으면 지난 것으로 본다 — 버스가 정류장을 지나면 거리가 줄다가 늘어나기 때문이다.
     */
    fun isStopPassed(distToNextM: Double, minDistM: Double): Boolean {
        if (!distToNextM.isFinite() || !minDistM.isFinite()) return false
        if (distToNextM <= STOP_RADIUS_M) return false
        if (minDistM > STOP_RADIUS_M) return false
        return distToNextM > minDistM + PASS_MARGIN_M
    }

    /** 대중교통 수단 표기 — 지하철·철도는 `역`, 버스는 `정류장`. */
    fun unit(isSubway: Boolean): String = if (isSubway) "역" else "정류장"

    /**
     * v3.7: 정류장/역 이름에 단위를 붙인 표기 — 버스 `시청앞 정류장`, 지하철 `부평역`.
     * 이미 단위가 붙어 있으면 두 번 붙이지 않는다.
     */
    fun label(unit: String, stopName: String): String {
        val name = cleanName(stopName)
        if (name.isBlank()) return unit
        return when {
            unit == "역" -> if (name.endsWith("역")) name else "${name}역"
            else -> if (name.endsWith("정류장")) name else "$name 정류장"
        }
    }

    private fun alightLabel(unit: String, alightName: String): String =
        if (cleanName(alightName).isBlank()) "하차할 $unit" else label(unit, alightName)

    private fun nextAlightLabel(unit: String, alightName: String): String =
        if (cleanName(alightName).isBlank()) "다음 $unit" else "다음 ${label(unit, alightName)}"

    /**
     * 정류장 이름의 부가 정보를 잘라 표시를 짧게 만든다.
     * (`역삼역.역삼동` → `역삼역`, `강남역(중)` → `강남역`)
     */
    fun cleanName(raw: String): String {
        var s = raw.trim()
        for (sep in listOf(".", "·", "(", "[", ",", "/")) {
            val i = s.indexOf(sep)
            if (i > 0) s = s.substring(0, i)
        }
        return s.trim().ifBlank { raw.trim() }
    }

    /**
     * 정류장 통과 **전** 안내 — `곧 남동구청 정류장 지납니다. 하차할 구월사거리 정류장까지 3정류장 남았습니다.`
     *
     * @param remainingStops 이 정류장을 지나면 하차까지 남는 정류장 수(다음 정류장 포함, 1 이상)
     * @param alightName 하차할 정류장/역 이름(모르면 빈 문자열)
     */
    fun beforeText(unit: String, stopName: String, remainingStops: Int, alightName: String = ""): String {
        val name = label(unit, stopName)
        val n = max(1, remainingStops)
        if (n <= 1) {
            return "곧 $name 지납니다. ${nextAlightLabel(unit, alightName)}에서 내리세요."
        }
        return "곧 $name 지납니다. 하차할 ${alightLabel(unit, alightName)}까지 ${n}정류장 남았습니다."
    }

    /**
     * 하차 정류장 **접근** 안내 — `이번 정류장 ○○에서 하차하세요.` + 하차 후 안내(있으면).
     * 하차 정류장은 `다음 정류장`이 아니라 `이번 정류장`으로 읽어야 내릴 곳을 놓치지 않는다.
     */
    fun alightText(unit: String, stopName: String, afterAlightText: String = ""): String {
        val name = cleanName(stopName)
        val base = "이번 $unit ${name}에서 하차하세요."
        return if (afterAlightText.isBlank()) base else "$base $afterAlightText"
    }

    /**
     * 정류장을 지난 **직후** 안내 —
     * `현재 남동구청 정류장, 하차할 구월사거리 정류장까지 2정류장 남았습니다.`
     * `현재 만수동 정류장, 1정류장 남았습니다. 다음 구월사거리 정류장에서 내리세요.`
     *
     * @param remainingStops 방금 지난 정류장을 뺀 남은 정류장 수(하차 정류장까지)
     * @param alightName 하차할 정류장/역 이름(모르면 빈 문자열)
     */
    fun afterText(unit: String, stopName: String, remainingStops: Int, alightName: String = ""): String {
        val name = label(unit, stopName)
        val m = remainingStops.coerceAtLeast(0)
        return when {
            m <= 0 -> "현재 $name, 이번 ${unit}에서 하차하세요."
            m == 1 -> "현재 $name, 1정류장 남았습니다. ${nextAlightLabel(unit, alightName)}에서 내리세요."
            else -> "현재 $name, 하차할 ${alightLabel(unit, alightName)}까지 ${m}정류장 남았습니다."
        }
    }
}

/**
 * v3.1 정류장 전·후 안내의 **중복 방지 상태** — 정류장 번호(인덱스)로 정확히 한 번씩만 읽게 한다.
 *
 * - [beforeSpokenIndex]: 접근(전) 안내를 읽은 가장 큰 정류장 번호
 * - [afterSpokenIndex]: 통과(후) 안내를 읽은 가장 큰 정류장 번호
 *
 * GPS 기반 추적과 시간 기반(음영 구간) 추정이 **같은 상태**를 공유한다. 그래서 GPS 가 잠깐 끊겼다
 * 돌아와도 같은 정류장의 전/후 안내가 다시 나가지 않고, 시간 추정이 먼저 지나간 정류장도 중복되지 않는다.
 */
class TransitStopVoiceTracker {

    /** 접근(전) 안내를 읽은 정류장 번호 — 없으면 -1 */
    @Volatile
    var beforeSpokenIndex: Int = -1
        private set

    /** 통과(후) 안내를 읽은 정류장 번호 — 없으면 -1 */
    @Volatile
    var afterSpokenIndex: Int = -1
        private set

    fun reset() {
        beforeSpokenIndex = -1
        afterSpokenIndex = -1
    }

    /**
     * 정류장 커서가 [previousCursor] → [cursor] 로 전진했다. 통과 안내를 읽을 정류장 번호를 돌려준다.
     *
     * 한 번에 여러 정류장을 건너뛴 경우(터널에서 나와 GPS 가 한꺼번에 잡힌 경우 등)에는
     * **가장 최근에 지난 정류장 하나만** 읽는다 — 이미 지나간 정류장을 줄줄이 읽으면 시끄럽다.
     * 건너뛴 정류장도 "읽은 것"으로 표시해 나중에 다시 읽지 않는다.
     *
     * @return 통과 안내를 읽을 정류장 번호(1 이상, 하차 정류장 미만). 읽을 것이 없으면 null.
     */
    @Synchronized
    fun onCursorAdvanced(previousCursor: Int, cursor: Int, alightIndex: Int): Int? {
        if (cursor <= previousCursor) return null
        if (cursor <= afterSpokenIndex) return null
        val target = cursor.coerceAtMost(alightIndex)
        afterSpokenIndex = target
        // 승차 정류장(0)은 승차 안내에서 이미 읽었고, 하차 정류장은 통과 안내 대신 하차 안내를 쓴다.
        return if (target in 1 until alightIndex) target else null
    }

    /**
     * [index] 번 정류장의 접근(전) 안내를 읽어야 하는지 — 처음이면 true 로 표시하고, 두 번째부터는 false.
     */
    @Synchronized
    fun markApproach(index: Int): Boolean {
        if (index < 0) return false
        if (index <= beforeSpokenIndex) return false
        beforeSpokenIndex = index
        return true
    }

    /**
     * **한 틱의 정류장 진행 → 읽을 안내 한 문장**(없으면 null). GPS 추적과 시간 추정이 함께 쓰는 유일한 판단 지점이다.
     *
     * 1. 커서가 전진했으면 **통과** 안내를 읽는다(한 틱에 하나).
     * 2. 아니면 다음 정류장에 가까워졌는지 보고(거리 [TransitStopVoiceRules.APPROACH_RADIUS_M] 안 또는
     *    남은 시간 [TransitStopVoiceRules.APPROACH_LEAD_SEC] 초 안) **접근** 안내를 읽는다(정류장당 1회).
     * 3. 통과 안내가 나간 틱에서는 접근 안내를 겹치지 않는다 — 바로 붙은 두 문장이 반복돼 들리지 않게 한다.
     *
     * @param stopNames 정류장 이름(승차 → 하차 순서)
     * @param unit `정류장` 또는 `역`
     * @param nextStopDistanceM 다음 정류장까지 거리(m) — 모르면 NaN
     * @param nextStopEtaSec 다음 정류장까지 남은 시간(초) — 모르면 NaN
     * @param alightSuffix 하차 정류장 접근 때 이어 읽을 문장(하차 후 환승·도보 안내)
     */
    @Synchronized
    fun onTick(
        previousCursor: Int,
        cursor: Int,
        alightIndex: Int,
        stopNames: List<String>,
        unit: String,
        nextStopDistanceM: Double = Double.NaN,
        nextStopEtaSec: Double = Double.NaN,
        alightSuffix: String = ""
    ): String? {
        val passed = onCursorAdvanced(previousCursor, cursor, alightIndex)
        if (passed != null) {
            val name = stopNames.getOrNull(passed).orEmpty()
            val alightName = stopNames.getOrNull(alightIndex).orEmpty()
            return TransitStopVoiceRules.afterText(unit, name, alightIndex - passed, alightName)
        }
        val approach = cursor + 1
        if (approach > alightIndex) return null
        val due = (nextStopDistanceM.isFinite() && nextStopDistanceM <= TransitStopVoiceRules.APPROACH_RADIUS_M) ||
            (nextStopEtaSec.isFinite() && nextStopEtaSec <= TransitStopVoiceRules.APPROACH_LEAD_SEC)
        if (!due) return null
        if (!markApproach(approach)) return null
        val name = stopNames.getOrNull(approach).orEmpty()
        return if (approach < alightIndex) {
            TransitStopVoiceRules.beforeText(
                unit, name, alightIndex - approach + 1,
                stopNames.getOrNull(alightIndex).orEmpty()
            )
        } else {
            TransitStopVoiceRules.alightText(unit, name, alightSuffix)
        }
    }

    /** 이번 승차 구간에서 이미 읽은 접근 안내가 있는지(디버그·테스트용). */
    fun hasSpokenAny(): Boolean = beforeSpokenIndex >= 0 || afterSpokenIndex >= 0
}
