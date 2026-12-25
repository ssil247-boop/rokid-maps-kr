package com.rokid.hud.shared.guide

/**
 * v0.76 (CENTER-CLEAR-TURN-01): **하단 3분할 가운데 — 회전 완료 후 지난 방향 안내 문구 즉시 제거**.
 *
 * 발니님 요청(2026-12-25): `"하단3분할 화면에서 좌회전, 우회전 안내에 따라 한 경우에는 좌회전, 우회전 글자
 * 없어질것. / 안내전 방향 안내만표시하고 / 안내후 지난후에는 지난안내글자 없앨것"`.
 *
 * 폰은 방금 안내한 회전 지점을 지나 직진 구간에 들어서면 `StateMessage.turnCleared = true` 를 보낸다.
 * 안경은 그 신호를 받은 동안 지난 회전 문구(`좌회전 — …`, `우회전 — …`)를 지우고, 다가오는 회전
 * (nextTurnManeuver·nextTurnDistM)만 중앙 화살표·문구로 보여 준다.
 */
object CenterTurnClearPolicy {

    /** 다가오는 다음 회전을 중앙에 바로 보여 줄 최대 거리(m) — 이보다 멀면 직진(↑). */
    const val NEXT_TURN_SHOW_M = 400

    private val TURN_WORDS = listOf(
        "좌회전", "우회전", "유턴", "급좌회전", "급우회전", "대각선", "왼쪽 방향", "오른쪽 방향",
        "회전교차로", "진입로", "갈림길", "좌측", "우측", "left", "right", "uturn", "u turn", "u-turn"
    )

    /** 문장에 지난 회전(방향 전환)을 가리키는 말이 들어 있는지 — `직진` 문장은 false. */
    fun hasTurnKeyword(text: String?): Boolean {
        val t = text?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return false
        return TURN_WORDS.any { t.contains(it) }
    }

    /**
     * 회전을 마친 직후의 안내 문장 — 지난 회전 문구면 빈 문자열로 지운다(안경은 도로명/위치 표시로 폴백).
     * 직진·도착 같은 현재 안내 문장은 그대로 둔다.
     * v0.77 (CLEAR-DEPART-TEXT-01): 출발 스텝(`출발 — …`)도 출발 완료 뒤 `turnCleared` 가 오면 함께 지운다.
     */
    fun clearPassedInstruction(instruction: String?, turnCleared: Boolean): String {
        val instr = instruction?.trim().orEmpty()
        if (!turnCleared || instr.isEmpty()) return instr
        return if (hasTurnKeyword(instr) || instr.startsWith("출발")) "" else instr
    }

    /**
     * 회전 완료 뒤 중앙 화살표가 가리킬 방향 — 다가오는 다음 회전이 400m 안이면 그 방향, 아니면 직진.
     */
    fun effectiveNextManeuver(turnCleared: Boolean, nextTurnManeuver: String?, nextTurnDistM: Int): String {
        if (!turnCleared) return ""
        val next = nextTurnManeuver?.trim().orEmpty()
        if (next.isNotEmpty() && nextTurnDistM in 0..NEXT_TURN_SHOW_M) return next
        return "straight"
    }

    /** 회전 완료 뒤에는 다다음 회전 예고(`이어서 110m ↰`)를 숨긴다 — 다음 회전이 이미 중앙 화살표다. */
    fun shouldShowNextTurnPreview(turnCleared: Boolean, nextTurnManeuver: String?, nextTurnDistM: Int): Boolean =
        !turnCleared && !nextTurnManeuver.isNullOrBlank() && nextTurnDistM in 0..NEXT_TURN_SHOW_M
}
