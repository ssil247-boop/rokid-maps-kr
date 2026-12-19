package com.rokid.hud.shared.guide

/**
 * v5.0: **실시간 신호등 표시 정책** — 서울 T Data · 인천 경찰청 신호 개방 데이터의
 * 신호 상태/잔여 초를 안경 HUD(`#00FF66` 단색)와 폰 화면 문구로 바꾼다.
 *
 * 안경은 단색 녹색만 표시하므로 색 대신 **아이콘 + 남은 초 배지**로 구분한다.
 *  - 진행(초록): `[▲ 진행 12s]`
 *  - 정지(빨강): `[■ 정지 25s]`
 *  - 황색:       `[● 황색]`
 *  - 알 수 없음: 빈 문자열(배지를 띄우지 않는다)
 *
 * ※ 신호 정보는 호출 시점 기준의 **참고용** 데이터다(통신 지연·제어기 오차 가능).
 *   지도/도로 위에서 항상 실제 신호등을 먼저 확인해야 하며, 그 문구를 [CAUTION_TEXT] 로 함께 보여 준다.
 */
object SignalDisplayPolicy {

    const val STATE_GREEN = "green"
    const val STATE_RED = "red"
    const val STATE_YELLOW = "yellow"

    /** 설정/안내에 항상 함께 보여 주는 주의 문구 */
    const val CAUTION_TEXT = "참고용 · 실제 신호등 확인 필수"

    /** 남은 초 상한 — 제어기 값이 비정상적으로 클 때 자르지 않고 그대로 두되 음수만 막는다. */
    fun normalizeRemain(remainSec: Int): Int = if (remainSec < 0) -1 else remainSec

    /** 정규화된 상태 키 — 모르는 값이면 빈 문자열. */
    fun normalizeState(state: String?): String = when (state?.trim()?.lowercase()) {
        STATE_GREEN, "g", "green", "go", "allowed", "protected-movement-allowed", "permissive-movement-allowed" -> STATE_GREEN
        STATE_RED, "r", "red", "stop", "stop-and-remain" -> STATE_RED
        STATE_YELLOW, "y", "yellow", "amber", "caution" -> STATE_YELLOW
        else -> ""
    }

    /** 신호 상태 이름(서울 T Data `…StatNm` 값) → 상태 키. 모르면 빈 문자열. */
    fun stateFromStatusName(statusName: String?): String {
        val s = statusName?.trim()?.lowercase().orEmpty()
        if (s.isEmpty()) return ""
        return when {
            s.contains("stop") || s.contains("red") -> STATE_RED
            s.contains("yellow") || s.contains("amber") || s.contains("clearance") || s.contains("change") -> STATE_YELLOW
            s.contains("allowed") || s.contains("green") || s.contains("go") -> STATE_GREEN
            else -> ""
        }
    }

    /** 안경 HUD·폰 배너용 한 줄 배지 — `[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]` / 없으면 빈 문자열. */
    fun badgeText(state: String?, remainSec: Int = -1): String {
        val s = normalizeState(state)
        val r = normalizeRemain(remainSec)
        val sec = if (r >= 0) "${r}s" else ""
        return when (s) {
            STATE_GREEN -> if (sec.isEmpty()) "[▲ 진행]" else "[▲ 진행 $sec]"
            STATE_RED -> if (sec.isEmpty()) "[■ 정지]" else "[■ 정지 $sec]"
            STATE_YELLOW -> "[● 황색]"
            else -> ""
        }
    }

    /** 황색이면 초까지 붙인 배지가 의미가 적으므로 위 [badgeText] 처럼 아이콘만 쓴다. */
    fun isActive(state: String?): Boolean = normalizeState(state).isNotEmpty()
}
