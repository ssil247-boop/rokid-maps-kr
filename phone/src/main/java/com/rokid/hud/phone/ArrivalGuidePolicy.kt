package com.rokid.hud.phone

/**
 * v2.24: 목적지 **도착 시 안내 자동 종료** 정책 — 순수 상태 기계라 JVM 단위 테스트로 검증한다
 * (`ArrivalGuidePolicyTest`).
 *
 * 사용자 요구(2026-12-17): *"도착시 내비안내종료하구"*
 *
 * 도착하면 다음 순서로 정확히 한 번씩 처리한다.
 *  1. `"목적지에 도착하였습니다."` 안내(도착 안내)
 *  2. `"길안내를 마칩니다."` 안내(종료 안내, 도착 안내 **뒤에** 이어 읽기)
 *  3. [teardownDelayMs] 뒤에 안경 HUD·폰 내비 상태를 정리(빈 경로·빈 스텝 전송, 버튼 상태 복귀)
 *
 * - 도착 이벤트가 여러 번 와도(위치 콜백 중복·정지 중 흔들림) 한 번만 계획한다.
 * - 정리 전에 사용자가 새 안내를 시작하면([onNavigationStarted] 로 세션 번호가 바뀌면) 정리를 취소한다 —
 *   방금 시작한 안내를 도착 정리가 지워 버리면 안 된다.
 * - [HudStreamingService] 가 `mainHandler.postDelayed` 로 깨워 [shouldTeardown] 을 확인한다.
 */
class ArrivalGuidePolicy(private val teardownDelayMs: Long = DEFAULT_TEARDOWN_DELAY_MS) {

    companion object {
        /** 도착 안내·종료 안내를 읽을 시간을 주는 정리 지연(ms) — 두 문장 합쳐 약 3.5초 */
        const val DEFAULT_TEARDOWN_DELAY_MS = 4_000L
        /** 도착할 때 읽는 문장 — v3.6: `도착하였습니다.` (집·회사는 [ArrivalSpeechPolicy]) */
        const val ARRIVAL_TEXT = ArrivalSpeechPolicy.DEFAULT_TEXT

        /** 도착으로 안내를 끝낼 때 이어 읽는 문장 */
        const val ARRIVAL_END_TEXT = "안내를 종료합니다."
    }

    /** 도착 시 해야 할 일 — 읽을 문장과 정리 예정 시각. */
    data class ArrivalPlan(
        val announceArrival: Boolean,
        val announceEnd: Boolean,
        val teardownAtMs: Long
    )

    private var sessionId: Int = -1
    private var plan: ArrivalPlan? = null

    /** 새 안내가 시작됐다 — 세션 번호를 바꾸고 예약된 정리를 버린다. */
    fun onNavigationStarted(session: Int) {
        sessionId = session
        plan = null
    }

    /** 안내가 중지·취소됐다(도착이 아닌 종료) — 예약된 정리를 버린다. */
    fun onNavigationStopped() {
        plan = null
    }

    /** 도착 이벤트. 이번 세션에서 처음이면 계획을 돌려주고, 중복·다른 세션이면 null. */
    fun onArrived(session: Int, nowMs: Long): ArrivalPlan? {
        if (session != sessionId) return null
        if (plan != null) return null
        val p = ArrivalPlan(
            announceArrival = true,
            announceEnd = true,
            teardownAtMs = nowMs + teardownDelayMs
        )
        plan = p
        return p
    }

    /** 정리할 때가 됐는지 — 참이면 한 번만 true 를 돌려주고 예약을 비운다. */
    fun shouldTeardown(session: Int, nowMs: Long): Boolean {
        val p = plan ?: return false
        if (session != sessionId) return false
        if (nowMs < p.teardownAtMs) return false
        plan = null
        return true
    }

    /** 아직 정리를 기다리는 중인지(테스트·디버그용). */
    fun isTeardownPending(): Boolean = plan != null

    /** 정리 예정 시각(테스트·디버그용). 예약이 없으면 -1. */
    fun teardownAtMs(): Long = plan?.teardownAtMs ?: -1L
}
