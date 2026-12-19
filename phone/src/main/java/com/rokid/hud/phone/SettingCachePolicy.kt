package com.rokid.hud.phone

/**
 * v5.1: **설정 캐시 신선도 정책** — 길안내 중 메인 스레드는 지도 틱(200ms)·배너 틱(1초)·위치 콜백마다
 * `v5.0 확장 안내`·`신호등 정보 표시` 스위치를 읽는다. 매번 `EncryptedSharedPreferences` 를 복호화하면
 * 메인 스레드가 느려지므로 [SignalDisplaySetting.loadCached] / [V5ExtrasSetting.loadCached] 가
 * [CACHE_TTL_MS] 동안 캐시 값을 쓴다. 시계가 거꾸로 가거나(음수 경과) 캐시가 없으면(<=0) 다시 읽는다.
 * 순수 계산이라 JVM 단위 테스트(`V51CrashFixTest`)로 검증한다.
 */
object SettingCachePolicy {
    const val CACHE_TTL_MS = 1_500L

    fun isFresh(cacheAtMs: Long, nowMs: Long, ttlMs: Long = CACHE_TTL_MS): Boolean {
        if (cacheAtMs <= 0L) return false
        val age = nowMs - cacheAtMs
        return age in 0 until ttlMs
    }
}
