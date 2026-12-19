package com.rokid.hud.phone

import android.content.Context

/**
 * v5.5 (#15629): **앱 시작 시 안경 자동 연결 ON/OFF** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값 **ON**.
 *
 * - ON: Balni 내비 폰 앱을 열면(세션당 1회) 설정이 켜져 있고 아직 스트리밍 중이 아니며 블루투스 권한이
 *       허용되어 있으면 `ROKID 연결`(안경 스트리밍 시작 + 안경 HUD 깨우기)을 자동으로 시도한다.
 * - 블루투스 OFF·권한 미허용·페어링 안경 없음/원거리일 때는 크래시 없이 조용히 넘어가거나 1회 안내 토스트만 띄운다.
 * - OFF: 예전처럼 사용자가 위쪽 `🔗 ROKID 연결` 버튼을 눌러야 연결한다.
 */
object AutoConnectGlassesSetting {
    const val KEY_AUTO_CONNECT_GLASSES = "auto_connect_glasses_on_start"
    const val DEFAULT_ON = true
    /** v5.1: 캐시 유효 시간(ms) */
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: Boolean = DEFAULT_ON
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_AUTO_CONNECT_GLASSES, null)?.trim()?.lowercase()
        return when (raw) {
            "false", "0", "off", "no" -> false
            else -> DEFAULT_ON
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_AUTO_CONNECT_GLASSES, if (on) "true" else "false")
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

/**
 * v5.5 (#15629): **앱 시작 시 안경 자동 연결 정책** — 안드로이드에 의존하지 않는 순수 Kotlin 규칙.
 *
 * 앱 실행(`onCreate`/`onResume`)마다 불리지만 **세션(프로세스)당 1회만** 시도하고,
 * 설정 ON · 스트리밍 아님 · 권한 허용 · 블루투스 ON 일 때만 자동으로 `ROKID 연결`을 시작한다.
 */
object AutoConnectPolicy {
    enum class Decision {
        /** 자동으로 ROKID 연결(스트리밍 시작 + HUD 깨우기)을 시작한다. */
        ATTEMPT,
        /** 설정 OFF — 아무것도 하지 않는다. */
        SKIP_SETTING_OFF,
        /** 이미 스트리밍 중 — 중복 호출하지 않는다. */
        SKIP_ALREADY_STREAMING,
        /** 이번 세션에서 이미 시도했다 — 중복 호출 0건. */
        SKIP_ALREADY_ATTEMPTED,
        /** 블루투스 권한 미허용 — 권한 요청을 띄우지 않고 안내만(선택). */
        SKIP_NO_PERMISSION,
        /** 블루투스 OFF — 조용히 넘어가거나 1회 안내만. */
        SKIP_BLUETOOTH_OFF
    }

    const val TOAST_AUTO_CONNECT = "안경 자동 연결 중… (ROKID 연결)"
    const val TOAST_NO_PERMISSION = "블루투스 권한이 없어 안경 자동 연결을 건너뜁니다"
    const val TOAST_BLUETOOTH_OFF = "블루투스가 꺼져 있어 안경 자동 연결을 건너뜁니다"
    const val TOAST_NO_PAIRED_GLASSES = "페어링된 안경이 없어 자동 연결을 건너뜁니다 — 안경 페어링 후 다시 열어 주세요"
    const val TOAST_ATTEMPT_FAILED = "안경 자동 연결에 실패했습니다 — 위쪽 🔗 ROKID 연결을 눌러 주세요"

    /**
     * 지금 자동 연결을 시도할지 판단한다. 검사 순서가 곧 우선순위다.
     * 예외 없이 어떤 조합에도 값을 돌려준다(순수 함수).
     */
    fun decide(
        settingOn: Boolean,
        streaming: Boolean,
        alreadyAttemptedThisSession: Boolean,
        permissionsGranted: Boolean,
        bluetoothOn: Boolean
    ): Decision = when {
        !settingOn -> Decision.SKIP_SETTING_OFF
        alreadyAttemptedThisSession -> Decision.SKIP_ALREADY_ATTEMPTED
        streaming -> Decision.SKIP_ALREADY_STREAMING
        !permissionsGranted -> Decision.SKIP_NO_PERMISSION
        !bluetoothOn -> Decision.SKIP_BLUETOOTH_OFF
        else -> Decision.ATTEMPT
    }

    /** 시도 후 성공 여부. */
    fun isAutoConnected(decision: Decision, started: Boolean): Boolean =
        decision == Decision.ATTEMPT && started

    /** 시도하지 못했을 때 한 번만 띄우는 안내 문구 — null 이면 조용히 넘어간다. */
    fun noticeFor(decision: Decision, hasPairedGlasses: Boolean, noticeShownThisSession: Boolean = false): String? = when (decision) {
        Decision.ATTEMPT -> if (hasPairedGlasses) TOAST_AUTO_CONNECT else TOAST_NO_PAIRED_GLASSES
        Decision.SKIP_NO_PERMISSION -> if (noticeShownThisSession) null else TOAST_NO_PERMISSION
        Decision.SKIP_BLUETOOTH_OFF -> if (noticeShownThisSession) null else TOAST_BLUETOOTH_OFF
        Decision.SKIP_SETTING_OFF, Decision.SKIP_ALREADY_STREAMING, Decision.SKIP_ALREADY_ATTEMPTED -> null
    }
}
