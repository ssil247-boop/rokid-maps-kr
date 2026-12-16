package com.rokid.hud.phone

import android.content.Context
import android.util.Log

/**
 * Picks the routing engine for the chosen travel mode.
 *
 * Auto priority:
 *  - Driving / Walking: TMAP -> Google Directions -> free OSRM (no key)
 *  - Transit:           TMAP -> ODsay -> Google Directions (a key is required; no free transit source)
 *
 * A provider the user explicitly chose in settings is tried first; if its key is missing or the
 * request fails, the auto order is used as fallback.
 */
object RoutingEngine {

    private const val TAG = "RoutingEngine"

    fun getRoute(
        context: Context,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode
    ): RouteResult {
        val keys = RouteApiSettings.load(context)
        val result = route(keys, mode, fromLat, fromLng, toLat, toLng)
        val summary = SummaryBuilder.build(result.steps, mode)
        return result.copy(mode = mode.key, summaryPoints = summary)
    }

    private fun route(
        keys: RouteApiKeys,
        mode: TravelMode,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double
    ): RouteResult {
        val attempts = ArrayList<() -> RouteResult>()

        fun addTmap() { attempts.add { TmapClient.getRoute(fromLat, fromLng, toLat, toLng, mode, keys.tmapKey) } }
        fun addGoogle() { attempts.add { GoogleDirectionsClient.getRoute(fromLat, fromLng, toLat, toLng, mode, keys.googleKey) } }
        fun addOdsay() { attempts.add { OdsayTransitClient.getRoute(fromLat, fromLng, toLat, toLng, keys.odsayKey) } }
        fun addOsrm() { attempts.add { OsrmClient.getRoute(fromLat, fromLng, toLat, toLng, mode) } }

        // 1) User's explicit choice first (only when it can serve the mode and has a key)
        when (keys.provider) {
            RoutingProvider.OSRM -> if (mode != TravelMode.TRANSIT) addOsrm()
            RoutingProvider.TMAP -> if (keys.hasTmap) addTmap()
            RoutingProvider.ODSAY -> if (mode == TravelMode.TRANSIT && keys.hasOdsay) addOdsay()
            RoutingProvider.GOOGLE -> if (keys.hasGoogle) addGoogle()
            RoutingProvider.AUTO -> {}
        }

        // 2) Automatic order
        when (mode) {
            TravelMode.DRIVING, TravelMode.WALKING -> {
                if (keys.hasTmap) addTmap()
                if (keys.hasGoogle) addGoogle()
                addOsrm()
            }
            TravelMode.TRANSIT -> {
                if (keys.hasTmap) addTmap()
                if (keys.hasOdsay) addOdsay()
                if (keys.hasGoogle) addGoogle()
                if (attempts.isEmpty()) {
                    throw RouteApiKeyRequiredException(
                        "대중교통 경로는 API 키가 필요합니다. '경로 API 설정'에서 TMAP·ODsay·Google 중 하나의 키를 입력해 주세요. (키 없이 차량·도보는 무료 OSRM으로 동작합니다.)"
                    )
                }
            }
        }

        var lastError: Exception? = null
        for (attempt in attempts) {
            try {
                return attempt()
            } catch (e: RouteApiKeyRequiredException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "경로 엔진 실패(${mode.key}): ${e.message}")
            }
        }
        throw lastError ?: RuntimeException("경로를 찾지 못했습니다.")
    }
}
