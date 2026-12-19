package com.rokid.hud.glasses

/**
 * v5.7: **안경 상시 Bluetooth 대기 정책** — 안드로이드에 의존하지 않는 순수 규칙(단위 테스트 대상).
 *
 * 사용자 요구(2026-12-19): *"폰앱에서 로키드 연결 눌러도 안경에서 내비 작동하려면 안경 터치 후 앱을
 * 선택해야 한다 — 자동화가 안 됐다."*
 *
 * 해결: 안경 전원이 켜지면 `BootReceiver`(BOOT_COMPLETED) → [BtStandbyService] 가
 * `connectedDevice` 전경 서비스로 **순수 accept() 대기**만 한다. 폰이 `ROKID 연결` 을 시작하면
 * 폰이 안경 대기 소켓으로 연결을 걸어 오고, 그 순간에만 [HudWakeController] 로 2.5초 WakeLock 을
 * 잡았다가 `finally` 에서 즉시 해제하고 `Balni 내비` HUD 를 띄운다.
 *
 * 배터리 안전장치:
 * - 대기 중 WakeLock 상시 점유 금지 — 연결이 들어온 순간에만 [WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS].
 * - 대기 중 GPS · 카메라 · 화면 켜기 · 무한 재연결 루프 금지 — 블로킹 `accept()` 하나만 돈다.
 * - `안경 상시 대기 ON/OFF` 가 OFF 면 부팅 때 시작하지 않고, 켜져 있을 때만 연결을 받는다.
 */
object StandbyPolicy {

    /** 부팅·앱 업데이트 직후 상시 대기 서비스를 시작할지 — 설정 ON 일 때만. */
    fun shouldStartOnBoot(settingEnabled: Boolean): Boolean = settingEnabled

    /** 대기 소켓에 연결이 들어왔을 때 HUD 를 깨워 띄울지 — 설정 ON 일 때만. */
    fun shouldWakeHud(settingEnabled: Boolean, connectionAccepted: Boolean): Boolean =
        settingEnabled && connectionAccepted

    /** 대기 서비스가 스스로 멈춰야 하는지(설정 OFF). */
    fun shouldStop(settingEnabled: Boolean): Boolean = !settingEnabled

    /** 대기 중 WakeLock 은 절대 잡지 않는다 — 연결을 받은 뒤 깨우기 순간의 짧은 타임아웃만 허용. */
    fun wakeLockTimeoutMs(): Long = WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS

    /** 서비스가 전경 알림에 쓸 채널·알림 ID(고정). */
    const val CHANNEL_ID = "balni_standby"
    const val NOTIFICATION_ID = 4101
}
