package com.rokid.hud.phone

import android.content.Context

/**
 * v5.4: **보조 차선 힌트 ON/OFF** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값 **ON**.
 *
 * - ON: 순정 내비 알림에서 회전 방향(좌회전/우회전/유턴) + 남은 거리 **300m 이내**일 때만
 *       안경 가운데에 초단순 4칸 보조 차선 힌트를 띄운다(직진 중에는 가운데 60% 완전 비움).
 *       카카오 REST 키가 있으면 백그라운드 경량 보조 조회(캐시·쿨다운)로 차선 정보를 확인하고,
 *       키가 없거나 실패·불일치 시 안전한 단순 방향 힌트(`우회전 → 우측 차선`)로 폴백한다.
 * - OFF: 보조 차선 힌트를 표시하지 않는다(가운데 60% 항상 비움).
 */
object MirrorLaneHintSetting {
    const val KEY_MIRROR_LANE_HINT = "mirror_lane_hint_enabled"
    const val DEFAULT_ON = true
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_MIRROR_LANE_HINT, null)?.trim()?.lowercase()
        return when (raw) {
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_MIRROR_LANE_HINT, if (on) "true" else "false")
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

    fun invalidateCache() {
        cacheAtMs = 0L
    }
}
