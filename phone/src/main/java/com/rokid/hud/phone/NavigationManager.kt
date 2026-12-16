package com.rokid.hud.phone

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.*

interface NavigationCallback {
    fun onRouteCalculated(result: RouteResult)
    fun onStepChanged(step: NavigationStep)
    fun onNavigationError(message: String)
    fun onArrived()
    fun onRerouting()
    /** Called when the current speed exceeds the road speed limit (with cooldown handled by the service). */
    fun onOverspeed(speedKmh: Int, limitKmh: Int) {}

    /**
     * 대중교통 승차 중 정류장 진행 상황.
     * @param info 화면·안경 표시용 한 줄 (예: "이번 역: 교대역 · 하차까지 2정거장")
     * @param announcement 새 정류장에 들어올 때 한 번만 전달되는 음성 안내 문장 (없으면 null)
     */
    fun onTransitProgress(info: String, announcement: String?) {}

    /** 현재 스텝의 회전 지점 대표 상점/건물이 나중에(비동기) 확인됐을 때 — 같은 스텝을 다시 전달한다. */
    fun onStepLandmark(step: NavigationStep) {}
}

class NavigationManager(
    private val context: Context,
    private val callback: NavigationCallback
) {

    companion object {
        private const val TAG = "NavManager"
        private const val STEP_ADVANCE_RADIUS_M = 150.0
        /** 도보는 걷는 속도에 맞춰 훨씬 촘촘하게 다음 안내 지점으로 넘긴다 (12~15m). */
        private const val WALK_STEP_ADVANCE_RADIUS_M = 15.0
        /** 대중교통 승차 구간은 하차역을 지나치기 전에 넘어가도록 반경을 좁힌다. */
        private const val TRANSIT_STEP_ADVANCE_RADIUS_M = 60.0
        private const val OFF_ROUTE_RADIUS_M = 80.0
        private const val REROUTE_COOLDOWN_MS = 15000L
        private const val ARRIVAL_RADIUS_M = 30.0
        /** 정류장/역 "도착"으로 볼 반경 */
        private const val TRANSIT_STOP_RADIUS_M = 150.0
        /** 이 거리 안에 있을 때만 지나온 정류장 건너뛰기를 허용한다. */
        private const val TRANSIT_SKIP_MAX_DISTANCE_M = 500.0
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    var isNavigating = false; private set

    private var destLat = 0.0
    private var destLng = 0.0
    var travelMode: TravelMode = TravelMode.DRIVING
        private set
    var steps: List<NavigationStep> = emptyList()
        private set
    private var routeWaypoints: List<Waypoint> = emptyList()
    var currentStepIndex = 0
        private set
    private var lastRerouteTime = 0L

    // ── 대중교통 정류장 추적 상태 ─────────────────────────────────────────
    /** 현재 승차 구간에서의 정류장 커서(뒤로 되돌아가지 않는다). */
    private var transitCursor = -1
    /** 이미 안내한 정류장 순번 (정류장당 1회만 음성 안내). */
    private var transitAnnounced = HashSet<Int>()
    private var lastTransitInfo = ""

    /** 스텝 순번 → 회전 지점 정보(대표 상점/건물·차선) */
    private val turnPoints = HashMap<Int, TurnPointInfo>()
    private val turnPointRequested = HashSet<Int>()

    /** 화면·안경에 표시할 현재 정류장/역 한 줄 (없으면 빈 문자열). */
    var transitStopInfo: String = ""
        private set

    val currentInstruction: String
        get() = steps.getOrNull(currentStepIndex)?.instruction ?: ""

    val currentManeuver: String
        get() = steps.getOrNull(currentStepIndex)?.maneuver ?: ""

    val currentStepDistance: Double
        get() = steps.getOrNull(currentStepIndex)?.distance ?: 0.0

    val currentStep: NavigationStep?
        get() = steps.getOrNull(currentStepIndex)

    fun startNavigation(
        destLat: Double,
        destLng: Double,
        currentLat: Double,
        currentLng: Double,
        mode: TravelMode = TravelMode.DRIVING
    ) {
        this.destLat = destLat
        this.destLng = destLng
        this.travelMode = mode
        isNavigating = true
        resetTransitTracking()
        calculateRoute(currentLat, currentLng, destLat, destLng)
    }

    fun stopNavigation() {
        isNavigating = false
        steps = emptyList()
        routeWaypoints = emptyList()
        currentStepIndex = 0
        resetTransitTracking()
        turnPoints.clear()
        turnPointRequested.clear()
    }

    fun onLocationUpdate(lat: Double, lng: Double) {
        if (!isNavigating || steps.isEmpty()) return

        val distToDest = haversineM(lat, lng, destLat, destLng)
        if (distToDest < ARRIVAL_RADIUS_M && currentStepIndex >= steps.size - 2) {
            isNavigating = false
            resetTransitTracking()
            mainHandler.post { callback.onArrived() }
            return
        }

        if (currentStepIndex < steps.size - 1) {
            val next = steps[currentStepIndex + 1]
            val distToNext = haversineM(lat, lng, next.locationLat, next.locationLng)
            if (distToNext < stepAdvanceRadius(currentStep)) {
                advanceStep()
                return
            }
        }

        if (travelMode == TravelMode.TRANSIT) {
            // Transit routes follow fixed lines; do not reroute off the (sparse) station polyline.
            updateTransitProgress(lat, lng)
            return
        }

        val nearestDist = nearestRouteDistance(lat, lng)
        if (nearestDist > OFF_ROUTE_RADIUS_M) {
            val now = System.currentTimeMillis()
            if (now - lastRerouteTime > REROUTE_COOLDOWN_MS) {
                lastRerouteTime = now
                Log.i(TAG, "Off route (${nearestDist.toInt()}m), rerouting...")
                mainHandler.post { callback.onRerouting() }
                calculateRoute(lat, lng, destLat, destLng)
            }
        }
    }

    /** 이동 수단·현재 스텝에 맞는 "다음 안내 지점 도달" 판정 반경. */
    private fun stepAdvanceRadius(step: NavigationStep?): Double = when {
        travelMode == TravelMode.WALKING -> WALK_STEP_ADVANCE_RADIUS_M
        step != null && isRideStep(step) -> TRANSIT_STEP_ADVANCE_RADIUS_M
        else -> STEP_ADVANCE_RADIUS_M
    }

    private fun advanceStep() {
        currentStepIndex++
        resetTransitTracking()
        Log.i(TAG, "Advanced to step $currentStepIndex: ${steps[currentStepIndex].instruction}")
        val step = withTurnInfo(currentStepIndex)
        mainHandler.post { callback.onStepChanged(step) }
    }

    /**
     * 스텝에 회전 지점의 대표 상점/건물과 차선 안내를 붙인다.
     * 캐시에 있으면 바로 붙이고, 없으면 백그라운드로 조회해 확인되는 대로 같은 스텝을 다시 통보한다.
     */
    private fun withTurnInfo(index: Int): NavigationStep {
        val step = steps.getOrNull(index) ?: return NavigationStep("", "", 0.0, 0.0, 0.0, 0.0)
        var info = turnPoints[index] ?: TurnLandmarkClient.cached(step.locationLat, step.locationLng)
        if (info != null) turnPoints[index] = info

        if (info == null && TurnLandmarkClient.isTurnStep(step) && turnPointRequested.add(index)) {
            val stepLat = step.locationLat
            val stepLng = step.locationLng
            val maneuver = step.maneuver
            Thread {
                val found = try {
                    TurnLandmarkClient.lookupBlocking(context, stepLat, stepLng, maneuver)
                } catch (e: Exception) {
                    Log.d(TAG, "회전 지점 조회 실패: ${e.message}")
                    null
                }
                if (found != null && !found.isEmpty && isNavigating) {
                    turnPoints[index] = found
                    val current = steps.getOrNull(index) ?: return@Thread
                    val updated = current.copy(
                        landmark = found.landmark.ifBlank { current.landmark },
                        lanes = current.lanes.ifEmpty { found.lanes }
                    )
                    steps = steps.toMutableList().also { if (index < it.size) it[index] = updated }
                    mainHandler.post {
                        if (isNavigating && index == currentStepIndex) callback.onStepLandmark(updated)
                    }
                }
            }.start()
        }

        if (info == null) return step
        return step.copy(
            landmark = info.landmark.ifBlank { step.landmark },
            lanes = step.lanes.ifEmpty { info.lanes }
        )
    }

    private fun calculateRoute(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double) {
        Thread {
            try {
                val result = RoutingEngine.getRoute(context, fromLat, fromLng, toLat, toLng, travelMode)
                routeWaypoints = result.waypoints
                steps = result.steps
                currentStepIndex = 0
                resetTransitTracking()
                turnPoints.clear()
                turnPointRequested.clear()
                // 회전 지점 랜드마크·차선 정보를 미리 받아 두면 스텝이 바뀔 때 바로 안내할 수 있다.
                TurnLandmarkClient.prefetch(context, result.steps)

                mainHandler.post {
                    callback.onRouteCalculated(result)
                    if (steps.isNotEmpty()) {
                        callback.onStepChanged(withTurnInfo(0))
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Route calculation failed", e)
                mainHandler.post { callback.onNavigationError(e.message ?: "경로를 계산하지 못했습니다.") }
            }
        }.start()
    }

    fun getDistanceToNextStep(lat: Double, lng: Double): Double {
        if (!isNavigating || steps.isEmpty()) return -1.0
        val idx = if (currentStepIndex < steps.size - 1) currentStepIndex + 1 else currentStepIndex
        val step = steps[idx]
        return haversineM(lat, lng, step.locationLat, step.locationLng)
    }

    // ── 대중교통 정류장 추적 ──────────────────────────────────────────────

    private fun isRideStep(step: NavigationStep): Boolean {
        val t = step.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }

    private fun isSubway(step: NavigationStep): Boolean =
        step.transitType.uppercase().let { it == "SUBWAY" || it == "RAIL" || it == "TRAIN" }

    private fun resetTransitTracking() {
        transitCursor = -1
        transitAnnounced.clear()
        lastTransitInfo = ""
        if (transitStopInfo.isNotEmpty()) {
            transitStopInfo = ""
            mainHandler.post { callback.onTransitProgress("", null) }
        }
    }

    /**
     * GPS 위치로 승차 구간 안의 현재 정류장/역을 판정한다.
     * - 반경 150m 안에 들어온 정류장을 "이번 정류장"으로 삼고 커서를 전진시킨다(뒤로 가지 않음).
     * - 새 정류장에 들어올 때마다 정류장당 1회만 음성 안내를 요청한다.
     */
    private fun updateTransitProgress(lat: Double, lng: Double) {
        val step = steps.getOrNull(currentStepIndex)
        if (step == null || !isRideStep(step) || step.transitStops.size < 2) {
            if (transitStopInfo.isNotEmpty() || lastTransitInfo.isNotEmpty()) resetTransitTracking()
            return
        }
        val stops = step.transitStops
        val alightIndex = stops.size - 1

        if (transitCursor < 0) {
            transitCursor = 0
            // 승차역은 승차 스텝 안내에서 이미 말했으므로 중복 안내하지 않는다.
            transitAnnounced.add(0)
        }

        // 지나온 정류장 건너뛰기: 가까이 있을 때 다음 정류장이 더 가까우면 커서를 전진.
        while (transitCursor < alightIndex) {
            val dCur = haversineM(lat, lng, stops[transitCursor].lat, stops[transitCursor].lon)
            if (dCur > TRANSIT_SKIP_MAX_DISTANCE_M) break
            val dNext = haversineM(lat, lng, stops[transitCursor + 1].lat, stops[transitCursor + 1].lon)
            if (dNext >= dCur) break
            transitCursor++
        }

        val current = stops[transitCursor]
        val distToCurrent = haversineM(lat, lng, current.lat, current.lon)
        val atStop = distToCurrent <= TRANSIT_STOP_RADIUS_M
        val stopsLeft = (alightIndex - transitCursor).coerceAtLeast(0)

        val info = buildTransitInfo(step, transitCursor, stopsLeft, atStop)

        if (atStop && transitAnnounced.add(transitCursor)) {
            val announcement = buildTransitAnnouncement(step, transitCursor, stopsLeft)
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, announcement) }
            return
        }

        if (info != lastTransitInfo) {
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, null) }
        }
    }

    private fun buildTransitInfo(step: NavigationStep, index: Int, stopsLeft: Int, atStop: Boolean): String {
        val stops = step.transitStops
        val unit = if (isSubway(step)) "역" else "정거장"
        val name = displayStopName(stops[index].name)
        return when {
            stopsLeft == 0 && atStop -> "이번 $unit: $name · 여기서 하차"
            stopsLeft == 0 -> "다음 $unit: $name · 하차 정류장"
            atStop -> "이번 $unit: $name · 하차까지 ${stopsLeft}정거장"
            index == 0 -> "탑승 $unit: $name · 하차까지 ${stopsLeft}정거장"
            else -> "다음 $unit: $name · 하차까지 ${stopsLeft}정거장"
        }
    }

    private fun buildTransitAnnouncement(step: NavigationStep, index: Int, stopsLeft: Int): String {
        val stops = step.transitStops
        val subway = isSubway(step)
        val unit = if (subway) "역" else "정거장"
        val name = cleanStopName(stops[index].name)
        val alightName = cleanStopName(stops.last().name)
        return when {
            stopsLeft == 0 -> "이번 $unit ${name}에서 하차하세요."
            stopsLeft == 1 -> "다음 $unit ${alightName}에서 내리세요."
            subway -> "이번 역은 ${name}입니다. 하차까지 ${stopsLeft}정거장 남았습니다."
            else -> "이번 정거장은 ${name}입니다. 하차까지 ${stopsLeft}정거장 남았습니다."
        }
    }

    /** 버스 정류장 이름의 부가 정보("역삼역.역삼동", "강남역(중)")를 잘라 표시를 짧게 만든다. */
    private fun cleanStopName(raw: String): String {
        var s = raw.trim()
        for (sep in listOf(".", "·", "(", "[", ",", "/")) {
            val i = s.indexOf(sep)
            if (i > 0) s = s.substring(0, i)
        }
        return s.trim().ifBlank { raw.trim() }
    }

    private fun displayStopName(raw: String): String {
        val s = cleanStopName(raw)
        return if (s.length > 12) s.take(11) + "…" else s
    }

    private fun nearestRouteDistance(lat: Double, lng: Double): Double {
        if (routeWaypoints.isEmpty()) return Double.MAX_VALUE
        return routeWaypoints.minOf { wp -> haversineM(lat, lng, wp.latitude, wp.longitude) }
    }

    internal fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return r * 2 * asin(sqrt(a))
    }
}
