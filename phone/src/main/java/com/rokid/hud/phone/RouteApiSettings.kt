package com.rokid.hud.phone

import android.content.Context

enum class RoutingProvider(val key: String, val labelKo: String) {
    AUTO("auto", "자동 (입력한 키 우선)"),
    NAVER("naver", "네이버 지도 (한국 차량·주소·지도 타일)"),
    OSRM("osrm", "무료 OSRM (차량·도보)"),
    TMAP("tmap", "TMAP (한국 차량·도보·대중교통)"),
    ODSAY("odsay", "ODsay (한국 대중교통)"),
    GOOGLE("google", "Google Directions (전체 모드)");

    companion object {
        fun fromKey(key: String?): RoutingProvider = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

data class RouteApiKeys(
    val provider: RoutingProvider = RoutingProvider.AUTO,
    val tmapKey: String = "",
    val odsayKey: String = "",
    val googleKey: String = "",
    /** NAVER Cloud Platform Maps Application Client ID (x-ncp-apigw-api-key-id) */
    val naverClientId: String = "",
    /** NAVER Cloud Platform Maps Application Client Secret (x-ncp-apigw-api-key) */
    val naverClientSecret: String = "",
    /** 공공데이터포털(data.go.kr) 인증키 — 국토교통부 TAGO 버스 도착 정보 */
    val dataGoKrKey: String = "",
    /** 서울 열린데이터광장 실시간 지하철 도착 정보 인증키 (본인이 발급받은 키만 사용) */
    val seoulSubwayKey: String = ""
) {
    val hasTmap: Boolean get() = tmapKey.isNotBlank()
    val hasOdsay: Boolean get() = odsayKey.isNotBlank()
    val hasGoogle: Boolean get() = googleKey.isNotBlank()
    val hasNaver: Boolean get() = naverClientId.isNotBlank() && naverClientSecret.isNotBlank()
    val hasDataGoKr: Boolean get() = dataGoKrKey.isNotBlank()
    val hasSeoulSubway: Boolean get() = seoulSubwayKey.isNotBlank()

    /** True when at least one source can give real-time transit arrivals. */
    val hasTransitRealtime: Boolean get() = hasDataGoKr || hasSeoulSubway

    /**
     * 실제로 시도할 경로 엔진. Google을 골랐는데 Google 키가 없고 TMAP 키가 있으면
     * 실패하는 Google 대신 TMAP을 기본으로 쓴다.
     */
    val effectiveProvider: RoutingProvider
        get() = if (provider == RoutingProvider.GOOGLE && !hasGoogle && hasTmap) RoutingProvider.TMAP else provider
}

/**
 * Stores routing / map API keys entered by the user on this phone only.
 * Keys are never compiled into the APK and never shared with the glasses.
 */
object RouteApiSettings {
    private const val PREFS = "rokid_route_api_prefs"
    private const val KEY_PROVIDER = "provider"
    private const val KEY_TMAP = "tmap_app_key"
    private const val KEY_ODSAY = "odsay_api_key"
    private const val KEY_GOOGLE = "google_api_key"
    private const val KEY_NAVER_ID = "naver_client_id"
    private const val KEY_NAVER_SECRET = "naver_client_secret"
    private const val KEY_DATA_GO_KR = "data_go_kr_key"
    private const val KEY_SEOUL_SUBWAY = "seoul_subway_key"
    private const val KEY_SPONSOR_URL = "sponsor_url"
    /** 기본 후원 링크 — 성실님 카카오페이 송금 QR 링크 */
    const val DEFAULT_SPONSOR_URL = "https://qr.kakaopay.com/281006011000037244641399"

    fun load(context: Context): RouteApiKeys {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val tmap = p.getString(KEY_TMAP, "") ?: ""
        val odsay = p.getString(KEY_ODSAY, "") ?: ""
        val google = p.getString(KEY_GOOGLE, "") ?: ""
        val naverId = p.getString(KEY_NAVER_ID, "") ?: ""
        val naverSecret = p.getString(KEY_NAVER_SECRET, "") ?: ""
        val dataGoKr = p.getString(KEY_DATA_GO_KR, "") ?: ""
        val seoulSubway = p.getString(KEY_SEOUL_SUBWAY, "") ?: ""
        val savedProvider = p.getString(KEY_PROVIDER, null)
        val storedProvider = if (savedProvider.isNullOrBlank()) RoutingProvider.AUTO else RoutingProvider.fromKey(savedProvider)
        val hasTmap = tmap.isNotBlank()
        val hasGoogle = google.isNotBlank()
        // 기본 경로 엔진: 엔진을 고른 적이 없거나, Google을 골랐는데 Google 키가 없고 TMAP 키가 있으면 TMAP을 기본으로 쓴다.
        val provider = when {
            storedProvider == RoutingProvider.GOOGLE && !hasGoogle && hasTmap -> RoutingProvider.TMAP
            savedProvider.isNullOrBlank() && hasTmap && !hasGoogle -> RoutingProvider.TMAP
            else -> storedProvider
        }
        return RouteApiKeys(
            provider = provider,
            tmapKey = tmap,
            odsayKey = odsay,
            googleKey = google,
            naverClientId = naverId,
            naverClientSecret = naverSecret,
            dataGoKrKey = dataGoKr,
            seoulSubwayKey = seoulSubway
        )
    }

    /** 후원 버튼(`커피 한 잔 후원하기`)에 연결할 링크 — 기본값은 카카오페이 송금 링크. */
    fun loadSponsorUrl(context: Context): String {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (p.contains(KEY_SPONSOR_URL)) p.getString(KEY_SPONSOR_URL, "")?.trim().orEmpty()
        else DEFAULT_SPONSOR_URL
    }

    fun saveSponsorUrl(context: Context, url: String) {
        val trimmed = url.trim()
        val normalized = when {
            trimmed.isBlank() -> ""
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> trimmed
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SPONSOR_URL, normalized)
            .apply()
    }

    fun save(context: Context, keys: RouteApiKeys) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PROVIDER, keys.provider.key)
            .putString(KEY_TMAP, keys.tmapKey.trim())
            .putString(KEY_ODSAY, keys.odsayKey.trim())
            .putString(KEY_GOOGLE, keys.googleKey.trim())
            .putString(KEY_NAVER_ID, keys.naverClientId.trim())
            .putString(KEY_NAVER_SECRET, keys.naverClientSecret.trim())
            .putString(KEY_DATA_GO_KR, keys.dataGoKrKey.trim())
            .putString(KEY_SEOUL_SUBWAY, keys.seoulSubwayKey.trim())
            .apply()
    }
}

/** Thrown when the chosen mode needs an API key that the user has not entered yet. */
class RouteApiKeyRequiredException(message: String) : RuntimeException(message)
