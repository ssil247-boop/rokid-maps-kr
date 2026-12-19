package com.rokid.hud.phone

import android.content.Context

/**
 * v5.6: **연동 모드 미니맵 ON/OFF** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값 **ON**.
 *
 * - ON: 순정 내비 알림 연동 ON 상태에서 안경 하단 3분할 **오른쪽**에 실제 GPS 위치·방위 기반의
 *       `Heading-Up` 미니맵(OpenStreetMap 도로선 + 내 위치 화살표 + 나침반 `N` + 진행 방향 12시)을
 *       기존 미니맵 데이터 파이프라인 그대로 그린다. 도착 시각·남은 시간은 가운데 구역의 작은 줄로 옮긴다.
 * - OFF: v5.4 처럼 오른쪽에 도착 시각·남은 시간·나침반만 그린다.
 */
object MirrorMiniMapSetting {
    const val KEY_MIRROR_MINI_MAP = "mirror_mini_map_enabled"
    const val DEFAULT_ON = true
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_MIRROR_MINI_MAP, null)?.trim()?.lowercase()
        return when (raw) {
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_MIRROR_MINI_MAP, if (on) "true" else "false")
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
