package com.rokid.hud.phone

import android.content.Context

/**
 * v5.6: **도착 시 자동 종료 ON/OFF** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값 **ON**.
 *
 * - ON: 목적지 도착(자체 내비 도착 이벤트 · 순정 내비 연동 알림의 `도착`/`목적지 도착`/`안내 종료` 문구 또는
 *       도착 문구 뒤 진행 중 알림이 사라짐)이 감지되면 `도착했습니다 — 5초 후 자동 종료 (취소 가능)`
 *       5초 유예 카운트다운을 띄우고, 취소하지 않으면 폰 앱·안경 앱을 자동으로 종료한다.
 * - OFF: 도착해도 자동 종료하지 않는다(기존처럼 앱을 열어 둔 채 유지).
 *
 * ※ 안드로이드 보안 정책상 타사 앱(네이버지도·티맵·카카오내비)을 다른 앱이 강제 종료할 수는 없다 —
 *    순정 앱은 자체 안내 종료 후, 우리 앱(폰·안경)만 자동 정리한다.
 */
object AutoExitOnArrivalSetting {
    const val KEY_AUTO_EXIT_ON_ARRIVAL = "auto_exit_on_arrival_enabled"
    const val DEFAULT_ON = true
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_AUTO_EXIT_ON_ARRIVAL, null)?.trim()?.lowercase()
        return when (raw) {
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_AUTO_EXIT_ON_ARRIVAL, if (on) "true" else "false")
        cacheValue = on
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) {
        save(SecurePrefsFactory.getOrCreate(context), on)
        cacheValue = on
        cacheAtMs = System.currentTimeMillis()
    }

    /** 틱마다 읽어도 메인 스레드를 막지 않는 캐시 조회. [nowMs] 는 테스트용. */
    fun loadCached(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (SettingCachePolicy.isFresh(cacheAtMs, nowMs, CACHE_TTL_MS)) return cacheValue
        val v = load(context)
        cacheValue = v
        cacheAtMs = nowMs
        return v
    }

    /** 캐시 비우기(설정 저장 직후·테스트). */
    fun invalidateCache() {
        cacheAtMs = 0L
    }
}
