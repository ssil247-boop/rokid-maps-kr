package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import com.rokid.hud.shared.protocol.Waypoint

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
 * 대중교통은 [getTransitRoutes]로 여러 경로 후보(최대 5개, 빠른 순)를 돌려주고, 단일 경로 API인
 * [getRoute]는 그중 가장 빠른 첫 후보를 돌려준다. 대중교통 경로는 [TransitScheduleHelper]로
 * 출발·도착 시각과 실시간 도착 정보를 채운다.
 */
object RoutingEngine {

    private const val TAG = "RoutingEngine"

    fun getRoute(
        context: Context,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        /** v2.22: 경유지(최대 3곳) — 차량 경로에서만 쓴다. */
        via: List<Waypoint> = emptyList(),
        /** v3.6: `자주 가는 경로` 모드인지 */
        frequentMode: Boolean = false,
        /** v3.6: 목적지 키(자주 가는 경로 이력 조회) — 비어 있으면 좌표로 만든다. */
        destinationKey: String = ""
    ): RouteResult = getRouteChoice(context, fromLat, fromLng, toLat, toLng, mode, via, frequentMode, destinationKey).result

    /**
     * v3.6: 경로 방식(추천 도로 vs 자주 가는 경로)을 적용해 경로를 고른다.
     * - 추천 도로(기본) 또는 차량 외 모드: 지금까지의 기본 추천 경로 1순위.
     * - 자주 가는 경로(차량): 추천·대안 후보 중 내 주행 이력(도로명·좌표 셀)과 가장 비슷한 후보.
     *   이력이 없으면 추천 도로로 폴백하고 안내 문구를 함께 돌려준다.
     */
    fun getRouteChoice(
        context: Context,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        mode: TravelMode,
        via: List<Waypoint> = emptyList(),
        frequentMode: Boolean = false,
        destinationKey: String = ""
    ): RouteChoice {
        if (mode == TravelMode.TRANSIT) {
            // 단일 경로 API 호환: 다중 후보 중 가장 빠른(첫) 경로.
            // 안내에 쓸 단일 경로이므로 실시간 도착 정보까지 보강한다.
            val r = refreshTransitSchedule(context, getTransitRoutes(context, fromLat, fromLng, toLat, toLng).first().result)
            return RouteChoice(r)
        }
        val keys = RouteApiSettings.load(context)
        val primary = route(keys, mode, fromLat, fromLng, toLat, toLng, via)
        val summary = SummaryBuilder.build(primary.steps, mode)
        val recommended = primary.copy(mode = mode.key, summaryPoints = summary)
        if (!frequentMode || mode != TravelMode.DRIVING) return RouteChoice(recommended, candidateLabel = "추천")

        val destKey = destinationKey.ifBlank { FrequentRouteStore.destKey(toLat, toLng) }
        val history = try { FrequentRoutePrefs.get(context).entriesFor(destKey) } catch (_: Exception) { emptyList() }
        val candidates = ArrayList<RouteCandidate>()
        candidates.add(FrequentRoutePolicy.candidate("추천", recommended))
        // 대안 후보: TMAP 경로 옵션 1·2, OSRM alternatives. 실패는 조용히 건넌다(추천 경로는 이미 확보).
        if (keys.hasTmap) {
            for ((idx, opt) in listOf("1" to "최적", "2" to "최단")) {
                try {
                    val r = routeWith(keys, mode, fromLat, fromLng, toLat, toLng, via, tmapSearchOption = idx) ?: continue
                    val sum = SummaryBuilder.build(r.steps, mode)
                    candidates.add(FrequentRoutePolicy.candidate("$opt 대안", r.copy(mode = mode.key, summaryPoints = sum)))
                } catch (_: Exception) {}
            }
        }
        try {
            val alts = OsrmClient.getAlternativeRoutes(fromLat, fromLng, toLat, toLng, mode, via, limit = 3)
            alts.drop(1).forEachIndexed { i, r ->
                val sum = SummaryBuilder.build(r.steps, mode)
                candidates.add(FrequentRoutePolicy.candidate("대안 ${i + 1}", r.copy(mode = mode.key, summaryPoints = sum)))
            }
        } catch (_: Exception) {}

        // 같은 경로(거리·기하가 거의 같은 것)는 중복 후보로 쌓지 않는다.
        val distinct = ArrayList<RouteCandidate>()
        for (c in candidates) {
            val dup = distinct.any { d ->
                kotlin.math.abs(d.result.totalDistance - c.result.totalDistance) < 30.0 &&
                    d.result.waypoints.size == c.result.waypoints.size &&
                    d.cells.intersect(c.cells.toSet()).size >= (c.cells.size * 0.9).toInt().coerceAtLeast(1)
            }
            if (!dup) distinct.add(c)
        }
        val choice = FrequentRoutePolicy.choose(distinct, history, nowMs = System.currentTimeMillis())
        return choice ?: RouteChoice(recommended, FrequentRoutePolicy.NOTICE_NO_HISTORY, candidateLabel = "추천")
    }

    /** v3.6: TMAP 경로 옵션을 바꿔 부른 차량 경로 1순위 — 대안 후보용. */
    private fun routeWith(
        keys: RouteApiKeys,
        mode: TravelMode,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        via: List<Waypoint>,
        tmapSearchOption: String
    ): RouteResult? {
        if (tmapSearchOption == "0") return route(keys, mode, fromLat, fromLng, toLat, toLng, via)
        if (!keys.hasTmap) return null
        return TmapClient.getRoute(fromLat, fromLng, toLat, toLng, mode, keys.tmapKey, via, searchOption = tmapSearchOption)
    }

    /**
     * v5.3: **차량 경로 옵션 후보 여러 개** — `실시간 추천`·`무료우선`·`큰길` 비교 카드용.
     *
     * 한 엔진의 응답 안에서 서로 다른 경로만 모은다(같은 엔진 = 같은 기준으로 비교).
     *  - 카카오모빌리티 키가 있으면: `RECOMMEND`(+대안) → `DISTANCE` → `TIME` 응답을 합쳐 거리·시간·통행료가 다른후보를 모은다.
     *  - TMAP 키만 있으면: `searchOption` 0(추천)·1(최적)·2(최단).
     *  - 그 밖에는 네이버/Google 대안 → 무료 OSRM 대안
     * 호출이 실패하면 다음 엔진으로 넘어가고, 모두 실패하면 예외를 올린다.
     */
    fun getDrivingOptions(
        context: Context,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        via: List<Waypoint> = emptyList()
    ): List<DrivingRouteCandidate> {
        val keys = RouteApiSettings.load(context)
        // 1) 카카오모빌리티 (공식 길찾기 REST) — 거리·시간·통행료를 주고 대안 경로를 함께 돌려준다
        if (keys.hasKakao) {
            try {
                val out = ArrayList<DrivingRouteCandidate>()
                val rec = KakaoDirectionsClient.getRoutes(
                    fromLat, fromLng, toLat, toLng, keys.kakaoRestKey, via,
                    priority = KakaoDirectionsClient.PRIORITY_RECOMMEND, alternatives = true
                )
                rec.forEachIndexed { i, r ->
                    out.add(withSummary(r, mode = TravelMode.DRIVING, priority = if (i == 0) "RECOMMEND" else "RECOMMEND_ALT", toll = r.fareWon, source = "kakao"))
                }
                for ((prio, label) in listOf(KakaoDirectionsClient.PRIORITY_DISTANCE to "DISTANCE", KakaoDirectionsClient.PRIORITY_TIME to "TIME")) {
                    try {
                        val extra = KakaoDirectionsClient.getRoutes(
                            fromLat, fromLng, toLat, toLng, keys.kakaoRestKey, via,
                            priority = prio, alternatives = false
                        )
                        extra.forEach { r -> out.add(withSummary(r, mode = TravelMode.DRIVING, priority = label, toll = r.fareWon, source = "kakao")) }
                    } catch (e: Exception) {
                        Log.w(TAG, "카카오 $label 대안 실패: ${e.message}")
                    }
                }
                if (out.isNotEmpty()) return out
            } catch (e: Exception) {
                Log.w(TAG, "카카오 차량 경로 실패: ${e.message}")
            }
        }
        // 2) TMAP — v0.98 (#3): searchOption 0(추천)·1(최소시간=최단시간 후보)·2(최단거리) 보강
        if (keys.hasTmap) {
            try {
                val out = ArrayList<DrivingRouteCandidate>()
                for ((opt, label) in listOf("0" to "RECOMMEND", "1" to "TIME", "2" to "SHORTEST")) {
                    try {
                        val r = if (opt == "0") route(keys, TravelMode.DRIVING, fromLat, fromLng, toLat, toLng, via)
                        else TmapClient.getRoute(fromLat, fromLng, toLat, toLng, TravelMode.DRIVING, keys.tmapKey, via, searchOption = opt)
                        out.add(withSummary(r, mode = TravelMode.DRIVING, priority = label, toll = r.fareWon, source = "tmap"))
                    } catch (e: Exception) {
                        Log.w(TAG, "TMAP $label 실패: ${e.message}")
                    }
                }
                if (out.isNotEmpty()) return out
            } catch (e: Exception) {
                Log.w(TAG, "TMAP 차량 옵션 실패: ${e.message}")
            }
        }
        // 3) 네이버 / Google 대안 → 무료 OSRM 대안
        val out = ArrayList<DrivingRouteCandidate>()
        if (keys.hasNaver) {
            try {
                val r = NaverDirectionsClient.getRoute(fromLat, fromLng, toLat, toLng, keys.naverClientId, keys.naverClientSecret, via)
                out.add(withSummary(r, TravelMode.DRIVING, "RECOMMEND", 0, "naver"))
            } catch (e: Exception) { Log.w(TAG, "네이버 차량 경로 실패: ${e.message}") }
        }
        if (keys.hasGoogle) {
            try {
                GoogleDirectionsClient.getAlternativeRoutes(fromLat, fromLng, toLat, toLng, TravelMode.DRIVING, keys.googleKey, via).forEachIndexed { i, r ->
                    out.add(withSummary(r, TravelMode.DRIVING, if (i == 0) "RECOMMEND" else "ALT", 0, "google"))
                }
            } catch (e: Exception) { Log.w(TAG, "Google 차량 경로 실패: ${e.message}") }
        }
        try {
            OsrmClient.getAlternativeRoutes(fromLat, fromLng, toLat, toLng, TravelMode.DRIVING, via, limit = 3).forEachIndexed { i, r ->
                out.add(withSummary(r, TravelMode.DRIVING, if (i == 0) "RECOMMEND" else "ALT", 0, "osrm"))
            }
        } catch (e: Exception) { Log.w(TAG, "OSRM 대안 실패: ${e.message}") }
        if (out.isEmpty()) throw RuntimeException("차량 경로를 찾지 못했습니다")
        return out
    }

    private fun withSummary(
        r: RouteResult,
        mode: TravelMode,
        priority: String,
        toll: Int,
        source: String
    ): DrivingRouteCandidate {
        val sum = SummaryBuilder.build(r.steps, mode)
        val result = r.copy(mode = mode.key, summaryPoints = sum)
        return DrivingRouteCandidate(result = result, priority = priority, tollWon = toll.coerceAtLeast(0), source = source)
    }

    /**
     * 대중교통 다중 경로 후보를 돌려준다.
     * - 사용자가 고른 엔진(대중교통 가능한 TMAP·ODsay·Google 중 키가 있는 것)을 먼저 시도하고,
     *   실패하면 자동 우선순위 TMAP → ODsay → Google 순으로 넘어간다.
     * - 첫 성공 엔진의 경로들을 출발·도착 시각/실시간 도착 정보로 보강하고,
     *   [TransitRouteOptionBuilder]로 중복 제거·최단시간 순 정렬·최대 5개·뱃지(⚡ 최단시간 / 🔄 최소환승)를 붙인다.
     */
    fun getTransitRoutes(
        context: Context,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        searchPathType: Int = 0
    ): List<TransitRouteOption> {
        val keys = RouteApiSettings.load(context)
        val attempts = transitAttempts(keys, fromLat, fromLng, toLat, toLng, searchPathType)
        if (attempts.isEmpty()) {
            throw RouteApiKeyRequiredException(
                "대중교통 경로는 API 키가 필요합니다. '경로 API 설정'에서 ODsay(권장·일 1,000건)·TMAP·Google 중 하나의 키를 입력해 주세요. (무료 TMAP 대중교통은 일 10건 한도입니다. 키 없이 차량·도보는 무료 OSRM으로 동작합니다.)"
            )
        }
        var lastError: Exception? = null
        for (attempt in attempts) {
            try {
                val raw = attempt()
                if (raw.isEmpty()) continue
                val enriched = raw.map { r ->
                    val e = try {
                        // 여러 후보를 빠르게 나열하기 위해 여기서는 시각(로컬 계산)만 채우고,
                        // 첫 승차 정류장 실시간 도착은 화면에서 후보별로 비동기 조회한다.
                        TransitScheduleHelper.enrich(r, keys, includeRealtime = false)
                    } catch (ex: Exception) {
                        Log.w(TAG, "대중교통 시각 보강 실패: ${ex.message}")
                        r
                    }
                    e.copy(
                        mode = TravelMode.TRANSIT.key,
                        summaryPoints = SummaryBuilder.build(e.steps, TravelMode.TRANSIT)
                    )
                }
                val options0 = TransitRouteOptionBuilder.build(enriched)
                // v0.91 (#4): 지하철만(1)·버스만(2) 필터면 요청 수단만 있는 옵션만 채택 — 없으면 혼합 폴백(배지 명시).
                val fin = TransitRouteSearchPolicy.finalize(options0, searchPathType)
                if (fin.first.isNotEmpty()) return fin.first
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "대중교통 경로 엔진 실패: ${e.message}")
            }
        }
        throw lastError ?: RuntimeException("대중교통 경로를 찾지 못했습니다.")
    }

    /**
     * 사용자가 고른 대중교통 후보를 안내 시작 직전에 다시 보강한다.
     * 경로 목록을 불러온 뒤 시간이 지났을 수 있으므로 실시간 도착 정보를 다시 조회하고
     * 비어 있는 출발·도착 시각을 채운다.
     */
    fun refreshTransitSchedule(context: Context, result: RouteResult): RouteResult {
        val keys = RouteApiSettings.load(context)
        val enriched = try {
            TransitScheduleHelper.enrich(result, keys)
        } catch (e: Exception) {
            Log.w(TAG, "대중교통 시각·실시간 보강 실패: ${e.message}")
            result
        }
        return enriched.copy(
            mode = TravelMode.TRANSIT.key,
            summaryPoints = SummaryBuilder.build(enriched.steps, TravelMode.TRANSIT)
        )
    }

    /** 대중교통 시도 순서 — 명시 선택(키 있는 경우) 먼저, 이어서 자동 우선순위(중복 제외). */
    private fun transitAttempts(
        keys: RouteApiKeys,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        searchPathType: Int = 0
    ): List<() -> List<RouteResult>> {
        val attempts = ArrayList<() -> List<RouteResult>>()
        val added = HashSet<RoutingProvider>()

        fun addTmap() {
            if (keys.hasTmap && added.add(RoutingProvider.TMAP)) {
                attempts.add { TmapClient.getTransitRoutes(fromLat, fromLng, toLat, toLng, keys.tmapKey) }
            }
        }
        fun addOdsay() {
            if (keys.hasOdsay && added.add(RoutingProvider.ODSAY)) {
                // v0.82 (#5): 지하철만(1)·버스만(2) 필터면 ODsay 공식 searchPathType 으로 서버 검색
                attempts.add {
                    if (searchPathType in 1..2) OdsayTransitClient.getTransitRoutes(fromLat, fromLng, toLat, toLng, keys.odsayKey, searchPathType)
                    else OdsayTransitClient.getTransitRoutes(fromLat, fromLng, toLat, toLng, keys.odsayKey)
                }
            }
        }
        fun addGoogle() {
            if (keys.hasGoogle && added.add(RoutingProvider.GOOGLE)) {
                attempts.add { GoogleDirectionsClient.getTransitRoutes(fromLat, fromLng, toLat, toLng, keys.googleKey) }
            }
        }

        // v0.91 (#4 TRANSIT-SUBWAY-ONLY-ODSAY-PRIORITY-01): 지하철만·버스만이면 ODsay(searchPathType)를 1순위로.
        val order = TransitRouteSearchPolicy.engineOrder(
            keys.effectiveProvider, keys.hasTmap, keys.hasOdsay, keys.hasGoogle, searchPathType
        )
        when (keys.effectiveProvider) {
            RoutingProvider.TMAP -> addTmap()
            RoutingProvider.ODSAY -> addOdsay()
            RoutingProvider.GOOGLE -> addGoogle()
            else -> {}
        }
        for (p in order) when (p) {
            RoutingProvider.TMAP -> addTmap()
            RoutingProvider.ODSAY -> addOdsay()
            RoutingProvider.GOOGLE -> addGoogle()
            else -> {}
        }
        // 자동 우선순위: ODsay → TMAP → Google
        addOdsay()
        addTmap()
        addGoogle()
        return attempts
    }

    private fun route(
        keys: RouteApiKeys,
        mode: TravelMode,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        via: List<Waypoint> = emptyList()
    ): RouteResult {
        val attempts = ArrayList<() -> RouteResult>()

        fun addNaver() {
            attempts.add {
                NaverDirectionsClient.getRoute(fromLat, fromLng, toLat, toLng, keys.naverClientId, keys.naverClientSecret, via)
            }
        }
        // v5.3: 카카오모빌리티 공식 길찾기(차량) — 여러 대안 중 첫 경로를 쓴다
        fun addKakao() {
            attempts.add {
                KakaoDirectionsClient.getRoutes(fromLat, fromLng, toLat, toLng, keys.kakaoRestKey, via).first()
            }
        }
        fun addTmap() { attempts.add { TmapClient.getRoute(fromLat, fromLng, toLat, toLng, mode, keys.tmapKey, via) } }
        fun addGoogle() { attempts.add { GoogleDirectionsClient.getRoute(fromLat, fromLng, toLat, toLng, mode, keys.googleKey, via) } }
        fun addOdsay() { attempts.add { OdsayTransitClient.getRoute(fromLat, fromLng, toLat, toLng, keys.odsayKey) } }
        fun addOsrm() { attempts.add { OsrmClient.getRoute(fromLat, fromLng, toLat, toLng, mode, via) } }

        // 1) User's explicit choice first (only when it can serve the mode and has a key)
        when (keys.effectiveProvider) {
            RoutingProvider.NAVER -> if (mode == TravelMode.DRIVING && keys.hasNaver) addNaver()
            RoutingProvider.KAKAO -> if (mode == TravelMode.DRIVING && keys.hasKakao) addKakao()
            RoutingProvider.OSRM -> if (mode != TravelMode.TRANSIT) addOsrm()
            RoutingProvider.TMAP -> if (keys.hasTmap && mode != TravelMode.BICYCLE) addTmap()
            RoutingProvider.ODSAY -> if (mode == TravelMode.TRANSIT && keys.hasOdsay) addOdsay()
            RoutingProvider.GOOGLE -> if (keys.hasGoogle) addGoogle()
            RoutingProvider.AUTO -> {}
        }

        // 2) Automatic order
        when (mode) {
            TravelMode.DRIVING -> {
                if (keys.hasNaver) addNaver()
                if (keys.hasTmap) addTmap()
                if (keys.hasKakao) addKakao()
                if (keys.hasGoogle) addGoogle()
                addOsrm()
            }
            TravelMode.WALKING -> {
                if (keys.hasTmap) addTmap()
                if (keys.hasGoogle) addGoogle()
                addOsrm()
            }
            // v5.3: 자전거 — Google Directions(bicycling) 또는 무료 OSRM `routed-bike`(키 불필요)
            TravelMode.BICYCLE -> {
                if (keys.hasGoogle) addGoogle()
                addOsrm()
            }
            TravelMode.TRANSIT -> {
                // v0.95 (#6): ODsay(일 1,000건) 우선 — SK TMAP 대중교통은 Free 일 10건뿐이다
                if (keys.hasOdsay) addOdsay()
                if (keys.hasTmap) addTmap()
                if (keys.hasGoogle) addGoogle()
                if (attempts.isEmpty()) {
                    throw RouteApiKeyRequiredException(
                        "대중교통 경로는 API 키가 필요합니다. '경로 API 설정'에서 ODsay(권장·일 1,000건)·TMAP·Google 중 하나의 키를 입력해 주세요. (무료 TMAP 대중교통은 일 10건 한도입니다. 키 없이 차량·도보는 무료 OSRM으로 동작합니다.)"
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
