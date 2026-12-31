package com.rokid.hud.phone

import android.content.Context

/**
 * v0.93 (#2 `BOTTOM-ONLY-PERSPECTIVE-LANE-01`): **하단 전용 원근 3차선 자동 전환 설정** — `EncryptedSharedPreferences` 저장.
 *
 * - `true`(기본): `자동 전환` — 고속도로 진입·진출(IC/JC) · 헷갈리는 다차로 분기(및 데이터 있는 지하/고가)
 *   진입 시에만 안경이 하단 원근 3차선 모드로 자동 전환하고, 구간을 통과하면 자동으로 하단 3분할로 복귀한다.
 * - `false`: `항상 3분할` — 자동 전환을 끄고 항상 기존 하단 3분할만 쓴다.
 *
 * 설정값은 `StateMessage.perspectiveLaneAuto`(프로토콜 `plAuto`, false 일 때만 전송)로 안경 화면에 실시간 반영된다.
 */
object PerspectiveLaneSetting {
    const val KEY_PERSPECTIVE_LANE_AUTO = "lane_perspective_auto"
    /** 기본값 — 자동 전환 */
    const val DEFAULT_AUTO = com.rokid.hud.shared.guide.PerspectiveLanePolicy.SETTING_AUTO_DEFAULT
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_AUTO
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_PERSPECTIVE_LANE_AUTO, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            "false", "0", "off", "no" -> false
            else -> DEFAULT_AUTO
        }
    }

    fun save(store: KeyValueStore, auto: Boolean) {
        store.putString(KEY_PERSPECTIVE_LANE_AUTO, if (auto) "true" else "false")
        cacheValue = auto
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, auto: Boolean) {
        save(SecurePrefsFactory.getOrCreate(context), auto)
        cacheValue = auto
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

    /** 스위치 라벨 — 켜짐(기본)=`자동 전환`, 꺼짐=`항상 3분할`. */
    fun label(auto: Boolean): String =
        if (auto) com.rokid.hud.shared.guide.PerspectiveLanePolicy.MODE_AUTO else
            com.rokid.hud.shared.guide.PerspectiveLanePolicy.MODE_ALWAYS_TRIPLE
}
