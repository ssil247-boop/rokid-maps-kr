package com.rokid.hud.phone

import android.content.Context

/**
 * v0.84 (HUD-BATTERY-BACK-TOP-01): **폰·안경 배터리 표시 위치 설정** — `EncryptedSharedPreferences` 저장.
 *
 * 발니님 요청(2026-12-27 실화면 확정): 폰·안경 배터리(`폰 XX% XX%`) 기본값을 안경 화면 **맨 상단**으로 원복하고,
 * ⚙️ 설정 드롭다운에 `배터리 위치: 상단 / 하단` ON/OFF 스위치를 추가한다.
 *
 * - `false`(기본): `상단` — 화면 맨 위 오른쪽(예전 v6.2 배치, 16px/13px).
 * - `true`: `하단` — 하단 3분할 우측 화면 상단(작은 글자, 차선 라벨 폭을 피해 배치).
 *
 * 설정값은 `StateMessage.batteryBottom`(프로토콜 `batBot`)으로 안경 화면에 실시간 반영된다.
 */
object HudBatteryPosSetting {
    const val KEY_BATTERY_BOTTOM = "hud_battery_bottom"
    /** 기본값 — 발니님 요청대로 `상단` */
    const val DEFAULT_BOTTOM = false
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_BOTTOM
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_BATTERY_BOTTOM, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            "false", "0", "off", "no" -> false
            else -> DEFAULT_BOTTOM
        }
    }

    fun save(store: KeyValueStore, bottom: Boolean) {
        store.putString(KEY_BATTERY_BOTTOM, if (bottom) "true" else "false")
        cacheValue = bottom
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, bottom: Boolean) {
        save(SecurePrefsFactory.getOrCreate(context), bottom)
        cacheValue = bottom
        cacheAtMs = System.currentTimeMillis()
    }

    fun loadCached(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (SettingCachePolicy.isFresh(cacheAtMs, nowMs, CACHE_TTL_MS)) return cacheValue
        val v = load(context)
        cacheValue = v
        cacheAtMs = nowMs
        return v
    }

    fun invalidateCache() {
        cacheAtMs = 0L
    }

    /** v0.84: 스위치 라벨 — `하단`이면 `배터리 위치: 하단`, 기본이면 `배터리 위치: 상단`. */
    fun label(bottom: Boolean): String = if (bottom) "배터리 위치: 하단" else "배터리 위치: 상단"
}
