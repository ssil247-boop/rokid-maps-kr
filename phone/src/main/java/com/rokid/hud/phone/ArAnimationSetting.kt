package com.rokid.hud.phone

import android.content.Context

/**
 * v4.2: **AR 애니메이션 (스르륵)** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장한다.
 * 기본값은 **ON**.
 * - ON: 흐르는 5중 셰브론 펄스·회전 보간·차선 변경 슬라이드가 스르륵 움직인다.
 * - OFF: 안경이 펄스 위상을 고정하고 보간을 즉시 스냅해 움직임 없이 정적으로 표시한다
 *        (프로토콜 `StateMessage.arAnimationEnabled` → `arAnim=false`).
 */
object ArAnimationSetting {
    const val KEY_AR_ANIMATION = "ar_animation"
    const val DEFAULT_ON = true

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_AR_ANIMATION, null)?.trim()?.lowercase()
        return when (raw) {
            null, "" -> DEFAULT_ON
            "false", "0", "off", "no" -> false
            else -> true
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_AR_ANIMATION, if (on) "true" else "false")
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) = save(SecurePrefsFactory.getOrCreate(context), on)
}
