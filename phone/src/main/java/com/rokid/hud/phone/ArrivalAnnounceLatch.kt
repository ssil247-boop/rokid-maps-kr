package com.rokid.hud.phone

/**
 * v0.72 (V072-ARRIVE-01): **도착 안내 1회 래치** — 실주행 제보 `"도착지점. 반복하는 오류있음"`.
 *
 * 도착 확정 뒤 자동 종료 유예·요약 화면 유지 시간 동안 같은 여정의 도착 콜백(음성·배너·화면)이 다시 오면
 * 한 번만 내보낸다. 새 여정이 시작되면 세션 번호가 바뀌므로 다시 1회 허용된다.
 */
class ArrivalAnnounceLatch {
    private var latchedSession: Int = Int.MIN_VALUE

    /** 이 세션에서 처음이면 true(래치), 이미 이 세션에 래치됐으면 false. */
    fun allow(session: Int): Boolean {
        if (latchedSession == session) return false
        latchedSession = session
        return true
    }

    fun isLatched(session: Int): Boolean = latchedSession == session

    /** 안내 종료·새 여정 시작 시 명시적으로 비운다. */
    fun reset() {
        latchedSession = Int.MIN_VALUE
    }
}
