package com.rokid.hud.glasses

/**
 * v5.5 (#15640): **안경 Wake-on-Connect 정책** — 디스플레이가 꺼진 대기 상태에서
 * 폰의 `ROKID 연결`/`StateMessage` 수신(블루투스 연결 성립) 시 안경 HUD 를 깨우기 위한 순수 Kotlin 규칙.
 *
 * 안전 원칙:
 * - WakeLock 타임아웃은 **3초 이하**(2.5초) — 잡은 즉시 같은 함수에서 해제한다(배터리 소모·오작동 방지).
 * - 같은 깨우기 시도는 [MIN_WAKE_INTERVAL_MS] 안에 반복하지 않는다(StateMessage 가 초당 여러 번 와도 1회만).
 * - 블루투스가 끊겨 있으면(btConnected=false) 깨우지 않는다.
 *
 * **정직한 제약(로키드 펌웨어/안드로이드)**:
 * - 안경 **전원이 완전히 OFF** 이거나 블루투스가 **단절**된 상태에서는 폰이 안경을 깨울 수 없다 —
 *   블루투스 소켓은 안경 앱이 살아 있어야 연결되므로, 전원 OFF·앱 종료 상태에서는 안경을 직접 켤 수 없다.
 * - 깨우기는 OS·펌웨어가 허용할 때만 동작한다(배터리 최적화 제외·다른 앱 위에 표시 권장).
 */
object WakeOnConnectPolicy {

    /** PARTIAL_WAKE_LOCK 타임아웃 상한 — 3초 이하. */
    const val WAKE_LOCK_TIMEOUT_MS = 2_500L

    /** 화면 깨우기(best-effort) 타임아웃 — 3초 이하. */
    const val SCREEN_WAKE_TIMEOUT_MS = 1_000L

    /** 같은 깨우기 시도 최소 간격 — 초당 여러 번 오는 StateMessage 를 1회로 합친다. */
    const val MIN_WAKE_INTERVAL_MS = 10_000L

    /**
     * 지금 깨우기를 시도할지.
     *
     * @param btConnected 폰과 블루투스가 연결되어 있는가 — 끊김 상태면 깨울 수 없다
     * @param screenOn 디스플레이가 이미 켜져 있는가
     * @param connectionJustEstablished 방금 연결/첫 StateMessage 를 받았는가
     * @param lastAttemptAtMs 직전 깨우기 시도 시각(0 = 없음)
     */
    fun shouldAttempt(
        btConnected: Boolean,
        screenOn: Boolean,
        connectionJustEstablished: Boolean,
        lastAttemptAtMs: Long,
        nowMs: Long
    ): Boolean {
        if (!btConnected) return false
        if (nowMs < lastAttemptAtMs) return false
        if (lastAttemptAtMs > 0L && nowMs - lastAttemptAtMs < MIN_WAKE_INTERVAL_MS) return false
        // 연결이 막 성립했거나, 화면이 꺼져 있을 때만 시도한다(이미 켜져 있고 평소 상태면 불필요)
        return connectionJustEstablished || !screenOn
    }

    /** WakeLock 타임아웃은 항상 3초 이하로 제한한다. */
    fun clampTimeout(timeoutMs: Long): Long = timeoutMs.coerceIn(1L, WAKE_LOCK_TIMEOUT_MS)

    /** 이번 시도가 장시간 잡아 두지 않는지(타임아웃 상한 준수 확인). */
    fun isSafeTimeout(timeoutMs: Long): Boolean = timeoutMs in 1L..WAKE_LOCK_TIMEOUT_MS

    /** 깨우기 시도 뒤 WakeLock 이 반드시 해제 대상인지 — 잡았으면 해제해야 한다. */
    fun shouldRelease(acquired: Boolean, isHeld: Boolean): Boolean = acquired && isHeld
}
