package com.rokid.hud.glasses

import android.content.Context

/**
 * v5.7: **안경 상시 대기 ON/OFF 설정** (기본 ON).
 *
 * - 안경 전원이 켜지면 `BOOT_COMPLETED` → `BtStandbyService`(connectedDevice 전경 서비스)가
 *   가벼운 Bluetooth 대기만 연다. 폰에서 `ROKID 연결` 을 누르면 대기 서비스가 연결을 받아
 *   `Balni 내비` HUD 를 자동으로 띄운다.
 * - 폰 설정(`안경 상시 대기 ON/OFF`)에서 끄면 `SettingsMessage.glassesStandby = false` 로 내려오고,
 *   이 설정을 OFF 로 저장한 뒤 대기 서비스를 멈춘다. OFF 면 부팅 때도 시작하지 않는다.
 * - 배터리 광탈 방지: 대기 중 GPS·카메라·화면·WakeLock 을 쓰지 않는다(연결 순간에만 2.5초 WakeLock).
 */
object StandbySetting {

    const val PREFS_NAME = "glasses_standby"
    const val KEY_ENABLED = "standby_enabled"
    const val DEFAULT_ENABLED = true

    fun isEnabled(context: Context): Boolean = try {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, DEFAULT_ENABLED)
    } catch (_: Exception) {
        DEFAULT_ENABLED
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, enabled).apply()
        } catch (_: Exception) {
        }
    }

    /** 설정이 바뀌었을 때 대기 서비스를 켜거나 끈다. */
    fun apply(context: Context, enabled: Boolean) {
        setEnabled(context, enabled)
        if (enabled) BtStandbyService.start(context) else BtStandbyService.stop(context)
    }
}
