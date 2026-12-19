package com.rokid.hud.phone

import android.content.Context

/**
 * v5.4: **순정 내비 알림 연동 모드 ON/OFF** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값은 **OFF** → 기존 v5.3 자체 내비 동작을 100% 그대로 보존한다.
 *
 * - ON: Android `NotificationListenerService`([HudNotificationListenerService])로 네이버지도·티맵·
 *       카카오내비·카카오맵의 **진행 중 알림**만 읽어 안경 하단 3분할 HUD 로 미러링한다.
 *       (접근성 서비스·화면 크롤링은 사용하지 않는다 — 순수 알림 리스너 + 공식 API + 자체 GPS/DB 만 사용.)
 *       자체 TTS·경고음은 [MirrorNavPolicy.muteSelfVoiceInMirrorMode] 로 자동 음소거 → 소리 중복 0건.
 * - OFF: 기존 자체 내비·알림 미러링(v5.3) 그대로.
 */
object MirrorNavSetting {
    const val KEY_MIRROR_NAV = "mirror_nav_enabled"
    const val DEFAULT_ON = false
    /** v5.1: 캐시 유효 시간(ms) */
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_MIRROR_NAV, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            else -> false
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_MIRROR_NAV, if (on) "true" else "false")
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
