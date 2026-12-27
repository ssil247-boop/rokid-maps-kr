package com.rokid.hud.phone

import android.content.Context

/**
 * v0.83 (MAP-HEADING-UP-TOGGLE-01): **지도 회전(Heading-Up) ON/OFF 설정** — `EncryptedSharedPreferences` 저장.
 *
 * 발니님 요청(2026-12-27 11:14 · 17:51): *"내비 안내 시 이동방향 화살표가 항상 위쪽을 가리키도록
 * 지도 탄력적 회전(Heading-Up / 진행방향 고정) 지원 + ⚙️ 설정 드롭다운에 ON/OFF 스위치 추가"*.
 *
 * - ON (기본): `안내방향 위쪽 지도회전` — 진행 방향이 항상 화면 위(12시)를 향한다.
 * - OFF: `지도고정` — 북쪽 고정(North-Up).
 *
 * 설정값은 폰 지도 회전각과 `StateMessage.headingUpMap`(프로토콜 `hdUp`)으로 안경 미니맵까지 실시간 반영된다.
 */
object HeadingUpSetting {
    const val KEY_HEADING_UP = "heading_up_map"
    /** 기본값 — 발니님 요청대로 ON(안내방향 위쪽 지도회전) */
    const val DEFAULT_ON = true
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_HEADING_UP, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_HEADING_UP, if (on) "true" else "false")
        cacheValue = on
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) {
        save(SecurePrefsFactory.getOrCreate(context), on)
        cacheValue = on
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

    /** v0.83: 스위치 라벨 — ON 이면 `안내방향 위쪽 지도회전`, OFF 면 `지도고정`. */
    fun label(on: Boolean): String = if (on) "안내방향 위쪽 지도회전" else "지도고정"
}
