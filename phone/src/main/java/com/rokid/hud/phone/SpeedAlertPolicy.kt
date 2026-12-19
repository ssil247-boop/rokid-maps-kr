package com.rokid.hud.phone

/**
 * v4.6: TMAP 벤치마킹 **과속 경고음(`띵동~`) 쿨다운 정책** — 순수 상태 기계(`SpeedAlertPolicyTest`).
 *
 * 요구사항:
 *  - 제한속도 + 허용 마진(설정값)을 넘으면 **즉시** 한 번 울린다.
 *  - 계속 초과 중이면 **4~6초 간격**으로 다시 울린다(너무 시끄럽지 않게).
 *  - 속도가 허용 범위 안으로 내려오면 상태를 **리셋**해, 다음에 다시 초과하면 즉시 울린다.
 *  - 단속 구간(전방 카메라·구간단속) 안에서 초과 중이면 같은 규칙으로 울린다.
 *
 * 안드로이드에 의존하지 않는다.
 */
object SpeedAlertPolicy {

    /** 초과 지속 중 재경고 간격(ms) — 4~6초 범위의 5초. */
    const val COOLDOWN_MS = 5_000L

    /** 과속 판정 — 제한속도를 모르면(≤0) 과속이 아니다. 허용 마진을 더한 값을 넘어야 한다. */
    fun isOver(speedKmh: Float, limitKmh: Int, toleranceKmh: Int): Boolean =
        limitKmh > 0 && speedKmh.isFinite() && speedKmh > limitKmh + toleranceKmh.coerceAtLeast(0)

    /**
     * 600m 사전 예고 상한 거리(m). GPS 오차·늦은 경로 진입을 고려해 600m 보다 조금 넓게 본다.
     * 문구는 항상 `약 600미터 앞에 …` 로 읽는다.
     */
    const val ADVANCE_RADIUS_M = 640.0

    /** 600m 사전 예고 문구에 쓰는 기준 거리(m). */
    const val ADVANCE_SPOKEN_M = 600
}

/**
 * 과속 경고음 쿨다운 게이트.
 *
 * 사용 예:
 * ```
 * val gate = SpeedAlertGate()
 * if (gate.onTick(nowMs, over = overSpeed || cameraZoneSpeeding)) playDdingDong()
 * ```
 */
class SpeedAlertGate(private val cooldownMs: Long = SpeedAlertPolicy.COOLDOWN_MS) {

    private var lastChimeAtMs = 0L
    private var over = false
    private var chimeCount = 0

    /** 지금 과속 상태로 기억하고 있는지(테스트·디버그용). */
    val isOverNow: Boolean get() = over

    /** 지금까지 울린 횟수(테스트·디버그용). */
    val chimes: Int get() = chimeCount

    /** 안내 종료·재시작 때 초기화. */
    fun reset() {
        lastChimeAtMs = 0L
        over = false
        chimeCount = 0
    }

    /**
     * @param nowMs 현재 시각(ms)
     * @param over 제한속도 + 허용 마진 초과 여부(단속구간 제한 포함)
     * @return 지금 `띵동~` 차임을 울려야 하면 true
     */
    fun onTick(nowMs: Long, over: Boolean): Boolean {
        if (!over) {
            // 허용 범위 안으로 내려오면 리셋 — 다음 초과 때 곧바로 울린다.
            this.over = false
            lastChimeAtMs = 0L
            return false
        }
        val entering = !this.over
        this.over = true
        if (entering) {
            lastChimeAtMs = nowMs
            chimeCount++
            return true
        }
        if (nowMs - lastChimeAtMs >= cooldownMs) {
            lastChimeAtMs = nowMs
            chimeCount++
            return true
        }
        return false
    }
}
