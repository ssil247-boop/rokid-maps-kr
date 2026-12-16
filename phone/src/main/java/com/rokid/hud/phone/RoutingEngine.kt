package com.rokid.hud.phone

import android.content.Context
import android.util.Log

/**
 * Picks the routing engine for the chosen travel mode.
 *
 * Auto priority:
 *  - Driving: NAVER Directions 5 (key) -> TMAP -> Google Directions -> free OSRM
 *  - Walking: TMAP -> Google Directions -> free OSRM (no key)
 *  - Transit: TMAP -> ODsay -> Google Directions (a key is required; no free transit source)
 *
 * A provider the user explicitly chose in settings is tried first; if its key is missing or the
 * request fails, the auto order is used as fallback.
 *
 * 대중교통 경로는 계산 직후 [TransitScheduleHelper]로 출발·도착 시각과 실시간 도착 정보를 채운다.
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
        var result = route(keys, mode, fromLat, fromLng, toLat, toLng)
        if (mode == TravelMode.TRANSIT) {
            result = try {
                TransitScheduleHelper.enrich(result, keys)
            } catch (e: Exception) {
                Log.w(TAG, "대중교통 시각·실시간 보강 실패: ${e.message}")
                result
            }
        }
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

        fun addNaver() {
            attempts.add {
                NaverDirectionsClient.getRoute(fromLat, fromLng, toLat, toLng, keys.naverClientId, keys.naverClientSecret)
            }
        }
        fun addTmap() { attempts.add { TmapClient.getRoute(fromLat, fromLng, toLat, toLng, mode, keys.tmapKey) } }
        fun addGoogle() { attempts.add { GoogleDirectionsClient.getRoute(fromLat, fromLng, toLat, toLng, mode, keys.googleKey) } }
        fun addOdsay() { attempts.add { OdsayTransitClient.getRoute(fromLat, fromLng, toLat, toLng, keys.odsayKey) } }
        fun addOsrm() { attempts.add { OsrmClient.getRoute(fromLat, fromLng, toLat, toLng, mode) } }

        // 1) User's explicit choice first (only when it can serve the mode and has a key)
        when (keys.effectiveProvider) {
            RoutingProvider.NAVER -> if (mode == TravelMode.DRIVING && keys.hasNaver) addNaver()
            RoutingProvider.OSRM -> if (mode != TravelMode.TRANSIT) addOsrm()
            RoutingProvider.TMAP -> if (keys.hasTmap) addTmap()
            RoutingProvider.ODSAY -> if (mode == TravelMode.TRANSIT && keys.hasOdsay) addOdsay()
            RoutingProvider.GOOGLE -> if (keys.hasGoogle) addGoogle()
            RoutingProvider.AUTO -> {}
        }

        // 2) Automatic order
        when (mode) {
            TravelMode.DRIVING -> {
                if (keys.hasNaver) addNaver()
                if (keys.hasTmap) addTmap()
                if (keys.hasGoogle) addGoogle()
                addOsrm()
            }
            TravelMode.WALKING -> {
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
                        "대중교통 경로는 API 키가 필요합니다. '경로 API 설정'에서 TMAP·ODsay·Google 중 하나의 키를 입력해 주세요. (네이버 지도는 차량 경로만 제공합니다. 키 없이 차량·도보는 무료 OSRM으로 동작합니다.)"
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
