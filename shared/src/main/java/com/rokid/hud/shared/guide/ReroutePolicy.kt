package com.rokid.hud.shared.guide

/**
 * v0.71 (REROUTE-01): **경로 이탈 즉시 재검색** 판정 정책 — 순수 함수(공용).
 *
 * 사용자 요청(2026-12-24 17:22): *"경로이탈시 즉시 재검색 후 안내시작"*
 *  - 이탈 판정이 나오면 수동 확인·긴 지연 없이 바로 재탐색한다(쿨다운 15초 → [MIN_COOLDOWN_MS] 3초).
 *  - GPS 튀김 가드: 정확도가 나쁜 fix(> [MAX_ACCURACY_M])·비현실 속도(> [JUMP_SPEED_MPS])는 이탈로
 *    보지 않고, 정확도가 좋지 않을 때(> [GOOD_ACCURACY_M])는 연속 [CONFIRM_FIXES]틱 이탈이어야 한다.
 *  - 정확도가 좋은 fix(≤ [GOOD_ACCURACY_M])는 첫 틱에 바로 재탐색한다.
 */
object ReroutePolicy {

    /** 최소 쿨다운(ms) — 과도한 중복 호출만 막는다(기존 15초 → 3초). */
    const val MIN_COOLDOWN_MS = 3_000L
    /** 이 정확도(m) 이하면 첫 이탈 틱에 바로 재탐색 */
    const val GOOD_ACCURACY_M = 30f
    /** 이 정확도(m)보다 나쁘면 GPS 튀김으로 보고 이탈 판정을 보류 */
    const val MAX_ACCURACY_M = 80f
    /** 이 속도(m/s)보다 빠르면(약 250km/h↑) GPS 튀김으로 본다 */
    const val JUMP_SPEED_MPS = 70f
    /** 정확도가 보통일 때 필요한 연속 이탈 틱 수 */
    const val CONFIRM_FIXES = 2

    fun isJump(accuracyM: Float, speedMps: Float): Boolean {
        if (accuracyM.isFinite() && accuracyM > MAX_ACCURACY_M) return true
        if (speedMps.isFinite() && speedMps > JUMP_SPEED_MPS) return true
        return false
    }

    /** 이탈 판정 한 틱 반영 — 연속 이탈 횟수. 튀김 fix 는 0 으로 되돌린다. */
    fun nextConsecutive(offRoute: Boolean, prev: Int, accuracyM: Float, speedMps: Float): Int {
        if (!offRoute) return 0
        if (isJump(accuracyM, speedMps)) return 0
        return (prev + 1).coerceAtLeast(0)
    }

    /** 지금 재탐색을 실행해야 하는가. */
    fun shouldReroute(
        offRoute: Boolean,
        consecutiveOffRoute: Int,
        accuracyM: Float,
        speedMps: Float,
        sinceLastRerouteMs: Long
    ): Boolean {
        if (!offRoute) return false
        if (isJump(accuracyM, speedMps)) return false
        val good = accuracyM.isFinite() && accuracyM in 0f..GOOD_ACCURACY_M
        val need = if (good) 1 else CONFIRM_FIXES
        if (consecutiveOffRoute < need) return false
        if (sinceLastRerouteMs >= 0 && sinceLastRerouteMs < MIN_COOLDOWN_MS) return false
        return true
    }
}
