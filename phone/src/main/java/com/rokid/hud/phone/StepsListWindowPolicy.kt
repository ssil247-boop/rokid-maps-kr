package com.rokid.hud.phone

/**
 * v6.2 W01·W02 (P1-8): **장거리 도보 StepsList 전송 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 하루 30km 도보(600스텝)는 StepsList JSON 이 64KB 이고, v6.1 은 스텝이 바뀔 때마다 전체 목록을
 * 다시 보내 하루 약 37MB 를 SPP 로 전송했다(O(n²)).
 *
 * - 스텝 목록은 **경로가 바뀌거나 안경이 재연결될 때만** 보낸다(스텝 변경 시 전체 재전송 없음).
 * - 목록이 [MAX_LIST] 보다 길면 **현재 위치부터 [WINDOW] 개 창**으로 잘라 보낸다.
 * - 창이 [RESEND_STEP] 스텝 이상 앞으로 나아가면 그때만 다음 창을 다시 보낸다.
 */
object StepsListWindowPolicy {
    /** 한 번에 보내는 최대 스텝 수 */
    const val MAX_LIST = 150
    /** 현재 스텝 주변 창 크기 */
    const val WINDOW = 150
    /** 창을 다시 보내는 진행 간격(스텝) */
    const val RESEND_STEP = 25

    fun needsWindow(totalSteps: Int): Boolean = totalSteps > MAX_LIST

    /** 현재 스텝 기준 창 시작 인덱스(25스텝 경계로 내림, 뒤쪽 꼬리에서 최소 창 크기 확보) */
    fun windowStart(totalSteps: Int, currentIndex: Int): Int {
        if (totalSteps <= WINDOW) return 0
        val aligned = (currentIndex.coerceAtLeast(0) / RESEND_STEP) * RESEND_STEP
        return aligned.coerceAtMost((totalSteps - WINDOW).coerceAtLeast(0))
    }

    fun windowEnd(totalSteps: Int, start: Int): Int = (start + WINDOW).coerceAtMost(totalSteps)

    /** 스텝이 바뀌었을 때 창을 다시 보내야 하는가 — 경계(RESEND_STEP)를 넘었거나 아직 보낸 적 없으면 true */
    fun shouldResend(lastSentStart: Int, totalSteps: Int, currentIndex: Int): Boolean {
        if (!needsWindow(totalSteps)) return lastSentStart < 0
        if (lastSentStart < 0) return true
        val want = windowStart(totalSteps, currentIndex)
        return want != lastSentStart
    }
}
