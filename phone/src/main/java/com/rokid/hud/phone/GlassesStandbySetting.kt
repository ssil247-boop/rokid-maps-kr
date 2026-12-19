package com.rokid.hud.phone

import android.content.Context

/**
 * v5.7: **안경 상시 대기 ON/OFF** 설정 — 폰 설정(안경 설정 카드)에서 켜고 끈다. 기본값 **ON**.
 *
 * - ON: 안경 전원이 켜져 있으면 안경의 `BtStandbyService`(connectedDevice 전경 서비스)가 Bluetooth 대기를
 *       열어 두고, 폰에서 `ROKID 연결` 을 누르면 폰이 안경 대기 소켓으로 짧게 연결을 걸어 안경 HUD 를
 *       자동으로 띄운다. 이 설정값은 `SettingsMessage.glassesStandby` 로 안경에 전달된다.
 * - OFF: 안경 대기 서비스를 멈추고 부팅 때도 시작하지 않는다(안경 배터리 절약 — 운전 안 하는 날 끄기).
 */
object GlassesStandbySetting {
    const val KEY_GLASSES_STANDBY = "glasses_standby_enabled"
    const val DEFAULT_ON = true
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS
    const val PREFS_GLASSES_MAC = "glasses_standby_phone"
    const val KEY_GLASSES_MAC = "glasses_mac"

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_GLASSES_STANDBY, null)?.trim()?.lowercase()
        return when (raw) {
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_GLASSES_STANDBY, if (on) "true" else "false")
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

    /** v5.7: 지난번 안경이 접속했을 때 알려 준 안경 블루투스 MAC — 대기 깨우기 연결 대상. */
    fun loadGlassesMac(context: Context): String = try {
        context.applicationContext
            .getSharedPreferences(PREFS_GLASSES_MAC, Context.MODE_PRIVATE)
            .getString(KEY_GLASSES_MAC, "").orEmpty().trim()
    } catch (_: Exception) {
        ""
    }

    fun saveGlassesMac(context: Context, mac: String) {
        val m = mac.trim()
        if (m.isEmpty()) return
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_GLASSES_MAC, Context.MODE_PRIVATE)
                .edit().putString(KEY_GLASSES_MAC, m).apply()
        } catch (_: Exception) {
        }
    }
}

/**
 * v5.7: **안경 상시 대기 깨우기 연결 정책** — 순수 Kotlin 규칙(단위 테스트 대상).
 *
 * 폰에서 `ROKID 연결`(HudStreamingService)을 시작하면 평소처럼 SPP 서버 소켓으로 안경 접속을 기다리는 것과
 * 함께, 저장된 안경 MAC 으로 **짧은 연결을 몇 번만** 걸어 본다. 안경의 `BtStandbyService` 가 그 연결을
 * 받아 HUD 를 깨우면 안경의 `BluetoothClient` 가 평소처럼 폰 서버로 접속해 온다.
 *
 * - 무한 루프 금지: 최대 [MAX_ATTEMPTS] 회([RETRY_INTERVAL_MS] 간격)만 시도하고, 안경이 접속해 오면 즉시 멈춘다.
 * - 안경 MAC 을 모르면(한 번도 접속된 적 없음) 시도하지 않는다.
 */
object GlassesWakePolicy {
    /** 깨우기 연결 최대 시도 횟수(무한 루프 방지) */
    const val MAX_ATTEMPTS = 8
    /** 첫 시도 전 대기(서버 소켓이 열린 뒤 여유) */
    const val FIRST_DELAY_MS = 1_200L
    /** 재시도 간격 */
    const val RETRY_INTERVAL_MS = 15_000L

    fun hasGlassesMac(mac: String?): Boolean = !mac.isNullOrBlank()

    fun shouldAttempt(
        attempt: Int,
        hasGlassesMac: Boolean,
        clientsConnected: Boolean,
        running: Boolean
    ): Boolean = running && hasGlassesMac && !clientsConnected && attempt in 0 until MAX_ATTEMPTS

    fun delayBeforeAttempt(attempt: Int): Long = if (attempt <= 0) FIRST_DELAY_MS else RETRY_INTERVAL_MS
}
