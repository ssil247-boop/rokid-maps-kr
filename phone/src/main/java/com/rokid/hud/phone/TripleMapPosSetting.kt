package com.rokid.hud.phone

import android.content.Context

/**
 * v0.80 (TRIPLE-MAP-POS-TOGGLE-01): **하단 3분할 지도 위치 토글** — `EncryptedSharedPreferences` 저장. 기본값 **OFF(가운데 지도)**.
 *
 * - OFF (기본): v0.79 배치 — `좌 속도 | 가운데 지도 40% | 우 차선안내·도식 32%`
 * - ON: v0.78 배치 — `좌 속도 | 가운데 차선안내·도식 40% | 우 지도 32%`
 *
 * 발니님 요청(2026-12-26 07:14): *"혹시 모르니 토글스위치 좋겠다."*
 * 설정값은 `StateMessage.mapOnRight`(프로토콜 `mapR`)로 실려 안경 HUD 에 실시간 반영된다.
 */
object TripleMapPosSetting {
    const val KEY_MAP_ON_RIGHT = "triple_map_on_right"
    /** 기본값 — v0.79 처럼 가운데 지도 */
    const val DEFAULT_ON_RIGHT = false
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON_RIGHT
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_MAP_ON_RIGHT, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON_RIGHT
        }
    }

    fun save(store: KeyValueStore, onRight: Boolean) {
        store.putString(KEY_MAP_ON_RIGHT, if (onRight) "true" else "false")
        cacheValue = onRight
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, onRight: Boolean) {
        save(SecurePrefsFactory.getOrCreate(context), onRight)
        cacheValue = onRight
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
}
