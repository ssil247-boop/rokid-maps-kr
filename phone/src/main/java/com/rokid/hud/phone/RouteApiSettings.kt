package com.rokid.hud.phone

import android.content.Context

enum class RoutingProvider(val key: String, val labelKo: String) {
    AUTO("auto", "자동 (입력한 키 우선)"),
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
    val googleKey: String = ""
) {
    val hasTmap: Boolean get() = tmapKey.isNotBlank()
    val hasOdsay: Boolean get() = odsayKey.isNotBlank()
    val hasGoogle: Boolean get() = googleKey.isNotBlank()
}

/**
 * Stores routing API keys entered by the user on this phone only.
 * Keys are never compiled into the APK and never shared with the glasses.
 */
object RouteApiSettings {
    private const val PREFS = "rokid_route_api_prefs"
    private const val KEY_PROVIDER = "provider"
    private const val KEY_TMAP = "tmap_app_key"
    private const val KEY_ODSAY = "odsay_api_key"
    private const val KEY_GOOGLE = "google_api_key"

    fun load(context: Context): RouteApiKeys {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return RouteApiKeys(
            provider = RoutingProvider.fromKey(p.getString(KEY_PROVIDER, RoutingProvider.AUTO.key)),
            tmapKey = p.getString(KEY_TMAP, "") ?: "",
            odsayKey = p.getString(KEY_ODSAY, "") ?: "",
            googleKey = p.getString(KEY_GOOGLE, "") ?: ""
        )
    }

    fun save(context: Context, keys: RouteApiKeys) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PROVIDER, keys.provider.key)
            .putString(KEY_TMAP, keys.tmapKey.trim())
            .putString(KEY_ODSAY, keys.odsayKey.trim())
            .putString(KEY_GOOGLE, keys.googleKey.trim())
            .apply()
    }
}

/** Thrown when the chosen mode needs an API key that the user has not entered yet. */
class RouteApiKeyRequiredException(message: String) : RuntimeException(message)
