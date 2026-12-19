package com.rokid.hud.phone

import android.content.Context
import java.util.Locale

/**
 * v5.5: **기본 연동 순정 내비 앱** — `길안내 시작` 원스톱 자동 연동과 `순정 내비 바로 열기` 가
 * 공식 딥링크로 실행할 앱. 세부 설정 `순정 내비 알림 연동` 카드의 선택 칩에서 고른다.
 *
 * - [NAVER] 네이버지도(기본) — `com.nhn.android.nmap`, 공식 URL Scheme `nmap://` (공식 문서 확인)
 * - [TMAP]  티맵 — `com.skt.tmap.ku`, `tmap://` (공개 공식 문서 없음 — 커뮤니티에서 널리 쓰는 형식)
 * - [KAKAO] 카카오내비 — `com.locnall.KimGiSa`. 카카오내비는 공식 URL 스킴을 제공하지 않아
 *           (카카오모빌리티 데브톡 답변) `kakaonavi://` 시도 후 실패하면 공식 카카오맵 스킴
 *           `kakaomap://route` 로 폴백한다([fallbackPackages]).
 */
enum class PreferredMirrorApp(
    val key: String,
    val labelKo: String,
    val packageName: String,
    val fallbackPackages: List<String> = emptyList()
) {
    NAVER("naver", "네이버지도", "com.nhn.android.nmap"),
    TMAP("tmap", "티맵", "com.skt.tmap.ku"),
    KAKAO("kakao", "카카오내비", "com.locnall.KimGiSa", listOf("net.daum.android.map"));

    /** 설치 확인 대상 패키지 전체(본체 + 폴백). */
    val allPackages: List<String> get() = listOf(packageName) + fallbackPackages

    companion object {
        val DEFAULT: PreferredMirrorApp = NAVER

        fun fromKey(key: String?): PreferredMirrorApp {
            val k = key?.trim()?.lowercase(Locale.ROOT) ?: return DEFAULT
            return entries.firstOrNull { it.key == k } ?: DEFAULT
        }
    }
}

/**
 * v5.5: **기본 연동 순정 앱 선택** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장.
 * 기본값은 **네이버지도**.
 */
object PreferredMirrorAppSetting {
    const val KEY_PREFERRED_MIRROR_APP = "preferred_mirror_app"
    val DEFAULT: PreferredMirrorApp = PreferredMirrorApp.DEFAULT
    /** v5.1: 캐시 유효 시간(ms) */
    const val CACHE_TTL_MS = SettingCachePolicy.CACHE_TTL_MS

    @Volatile private var cacheValue: PreferredMirrorApp = DEFAULT
    @Volatile private var cacheAtMs: Long = 0L

    fun load(store: KeyValueStore): PreferredMirrorApp =
        PreferredMirrorApp.fromKey(store.getString(KEY_PREFERRED_MIRROR_APP, null))

    fun save(store: KeyValueStore, app: PreferredMirrorApp) {
        store.putString(KEY_PREFERRED_MIRROR_APP, app.key)
        cacheValue = app
        cacheAtMs = System.currentTimeMillis()
    }

    fun load(context: Context): PreferredMirrorApp = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, app: PreferredMirrorApp) {
        save(SecurePrefsFactory.getOrCreate(context), app)
        cacheValue = app
        cacheAtMs = System.currentTimeMillis()
    }

    /** 틱마다 읽어도 메인 스레드를 막지 않는 캐시 조회. [nowMs] 는 테스트용. */
    fun loadCached(context: Context, nowMs: Long = System.currentTimeMillis()): PreferredMirrorApp {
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
