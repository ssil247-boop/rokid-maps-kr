package com.rokid.hud.phone

import android.content.Context

/**
 * v5.0: **v5.0 확장 안내(2.5D 분기 · 자동 확대 · 터널 아치)** 설정 —
 * `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장. 기본값 **ON**.
 *
 * - ON: 2.5D 차선 분기 다이어그램(폰) · 교차로/지하차도/IC·JC 300m 자동 확대(폰+안경) ·
 *       터널 아치 포털 그래픽(폰+안경)을 표시한다.
 * - OFF: 끄면 즉시 **v4.6 처럼 깔끔하고 눈 편한 화면**으로 돌아간다
 *       (분기 그림·자동 확대·터널 아치를 끄고 기존 차선 화살표·기본 배율·글자 배너만 쓴다).
 * 신호등 표시는 별도 스위치([SignalDisplaySetting])로 따로 켜고 끈다.
 *
 * v5.1: 지도 자동 확대 틱(200ms)·배너 틱마다 이 스위치를 읽으므로 [loadCached] 로 짧게 캐시한다.
 */
object V5ExtrasSetting {
    const val KEY_V5_EXTRAS = "v5_extras_enabled"
    const val DEFAULT_ON = true
    /** v5.1: 캐시 유효 시간(ms) */
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_V5_EXTRAS, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_V5_EXTRAS, if (on) "true" else "false")
        cacheValue = on
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) {
        save(SecurePrefsFactory.getOrCreate(context), on)
        cacheValue = on
        cacheAtMs = System.currentTimeMillis()
    }

    /** v5.1: 틱마다 읽어도 메인 스레드를 막지 않는 캐시 조회. [nowMs] 는 테스트용. */
    fun loadCached(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (SettingCachePolicy.isFresh(cacheAtMs, nowMs, CACHE_TTL_MS)) return cacheValue
        val v = load(context)
        cacheValue = v
        cacheAtMs = nowMs
        return v
    }

    /** v5.1: 캐시 비우기(설정 저장 직후·테스트). */
    fun invalidateCache() {
        cacheAtMs = 0L
    }
}
