package com.rokid.hud.phone

import android.content.Context

/**
 * v5.0: **신호등 정보 표시** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값은 **ON**.
 *
 * - ON: 서울 T Data / 경찰청 신호 개방 데이터(인천 TOD) 신호 정보를 안경 HUD 배지
 *       (`[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]`)와 폰 배너에 보여 준다(모의주행 포함).
 * - OFF: 신호 배지를 표시하지 않는다(네트워크 신호 조회도 하지 않는다).
 * - 표시되는 신호는 **참고용**이며 항상 실제 신호등을 확인해야 한다(`SignalDisplayPolicy.CAUTION_TEXT`).
 */
object SignalDisplaySetting {
    const val KEY_SIGNAL_DISPLAY = "traffic_signal_display"
    const val DEFAULT_ON = true

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_SIGNAL_DISPLAY, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_SIGNAL_DISPLAY, if (on) "true" else "false")
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) = save(SecurePrefsFactory.getOrCreate(context), on)
}
