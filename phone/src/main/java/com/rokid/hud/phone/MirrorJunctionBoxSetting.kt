package com.rokid.hud.phone

import android.content.Context

/**
 * v5.6: **연동 모드 분기 박스 ON/OFF** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값 **ON**.
 *
 * - ON: 교차로 좌·우회전·유턴 300m 이내 → 가운데 작은 **교차로 분기 박스**(도로 꺾임 모식도 + 교차로명
 *       + 보조 차선 4칸). 고속도로 진입·IC/JC 분기·요금소 1km 이내 → **고속도로/IC 분기 박스**
 *       (본선/진출입로 2.5D 모식도 + 진입·방면 문구 + 권장 차선 방향). 그 외에는 완전히 숨긴다.
 * - OFF: 분기 박스를 띄우지 않는다(가운데 60% 시야 확보 · v5.4 보조 차선 힌트만 동작).
 */
object MirrorJunctionBoxSetting {
    const val KEY_MIRROR_JUNCTION_BOX = "mirror_junction_box_enabled"
    const val DEFAULT_ON = true
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_MIRROR_JUNCTION_BOX, null)?.trim()?.lowercase()
        return when (raw) {
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_MIRROR_JUNCTION_BOX, if (on) "true" else "false")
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
