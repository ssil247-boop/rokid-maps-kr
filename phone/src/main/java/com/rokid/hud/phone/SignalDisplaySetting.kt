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
 *
 * v5.1: 길안내 중에는 위치·상태 틱마다 이 스위치를 읽는다. 그때마다 `EncryptedSharedPreferences` 를
 *      복호화하면 메인 스레드가 느려지므로(ANR·발열·배터리), [loadCached] 로 짧게 캐시한다.
 *      같은 프로세스에서 [save] 하면 캐시가 즉시 갱신된다.
 */
object SignalDisplaySetting {
    const val KEY_SIGNAL_DISPLAY = "traffic_signal_display"
    const val DEFAULT_ON = true
    /** v5.1: 캐시 유효 시간(ms) — 이 시간 동안은 EncryptedSharedPreferences 를 다시 읽지 않는다. */
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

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
