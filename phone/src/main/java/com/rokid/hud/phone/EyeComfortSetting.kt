package com.rokid.hud.phone

import android.content.Context

/**
 * v0.71 (EYE-01): **배터리 절약 + 눈 피로 방지 모드 ON/OFF** 설정 — `EncryptedSharedPreferences`.
 * 기본값 **ON**(배터리·눈 피로 보호가 기본). 켜면 안경 HUD 가 `EyeComfortPolicy` 비트에 따라
 * 야간/저조도·장시간에 테두리+디밍, 직선 구간 최소 표시, 20분 휴식 알림을 적용한다.
 */
object EyeComfortSetting {
    const val KEY_EYE_COMFORT = "eye_comfort_mode_enabled"
    const val DEFAULT_ON = true
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_EYE_COMFORT, null)?.trim()?.lowercase()
        return when (raw) {
            "false", "0", "off", "no" -> false
            "true", "1", "on", "yes" -> true
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_EYE_COMFORT, if (on) "true" else "false")
        cacheValue = on
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) {
        save(SecurePrefsFactory.getOrCreate(context), on)
        cacheValue = on
        cacheAtMs = System.currentTimeMillis()
    }

    /** 틱마다 읽어도 메인 스레드를 막지 않는 캐시 조회. */
    fun loadCached(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (SettingCachePolicy.isFresh(cacheAtMs, nowMs, CACHE_TTL_MS)) return cacheValue
        val v = try { load(context) } catch (_: Exception) { DEFAULT_ON }
        cacheValue = v
        cacheAtMs = nowMs
        return v
    }

    fun invalidateCache() {
        cacheAtMs = 0L
    }
}
