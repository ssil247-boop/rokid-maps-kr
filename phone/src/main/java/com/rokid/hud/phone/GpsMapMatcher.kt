package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v2.27 **정밀 GPS + 경로선 맵 매칭(Snap-to-Route)**.
 *
 * 사용자 요청(2026-12-18): *"gps 일반내비앱처럼 정확히 잡도록"*
 *
 * 기존(v2.26)은 GPS 원시 좌표를 그대로 화면·거리 계산에 썼기 때문에
 *  - 15~30m 오차 때문에 지도 위 화살표가 경로선 옆으로 벗어나고,
 *  - 남은 거리·회전 거리가 1초마다 튀고(직선거리로 재기 때문),
 *  - 정차 중 GPS 방위 노이즈(`bearing`)로 지도·화살표가 빙빙 돌았고,
 *  - 정확도가 나쁜 fix(터널 입구·실내)가 그대로 반영됐다.
 *
 * 이 파일은 그 문제를 **안드로이드에 의존하지 않는 순수 계산**으로 해결한다(단위 테스트 대상).
 *
 *  - [GpsFixFilter] : 정확도·순간 점프 필터, 정차 중 방위 고정, 방위 평활
 *  - [RouteSnapper] : 진행 방위에 맞는 경로선 위 가장 가까운 점으로 스냅, 경로 누적 거리(progress)
 *  - [GpsMapMatcher] : 두 가지를 묶어 화면·거리 계산에 쓸 [MatchedFix] 를 만든다
 */

/** 위치 한 건(안드로이드 `Location` 을 그대로 옮긴 값). */
data class GpsSample(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float = 0f,
    val speedMps: Float = -1f,
    val bearingDeg: Float = 0f,
    val hasBearing: Boolean = false,
    val timeMs: Long = 0L
)

/** 경로선 위로 스냅한 결과. */
data class SnapResult(
    /** 경로 구간(점 i → i+1) 번호. 경로선이 없으면 -1 */
    val segmentIndex: Int,
    val lat: Double,
    val lng: Double,
    /** 경로선에서 옆으로 벗어난 거리(m) */
    val crossTrackM: Double,
    /** 경로 시작점에서 스냅 지점까지의 누적 거리(m) */
    val progressM: Double,
    /** 스냅 지점에서의 진행 방위(경로 접선, 0=북) */
    val tangentDeg: Double,
    val onRoute: Boolean
)

/** 필터·스냅을 마친 표시용 위치. */
data class MatchedFix(
    val rawLat: Double,
    val rawLng: Double,
    val lat: Double,
    val lng: Double,
    /** 화면·지도 회전에 쓸 방위(경로 접선 우선, 없으면 평활한 GPS 진행 방위) */
    val bearingDeg: Double,
    val speedMps: Float,
    val accuracyM: Float,
    val crossTrackM: Double,
    /** 경로 시작점 기준 누적 진행 거리(m). 경로선이 없으면 -1 */
    val progressM: Double,
    val segmentIndex: Int,
    /** 경로에서 크게 벗어남(재탐색 판단 기준) */
    val offRoute: Boolean,
    /** 정차·저속이라 직전 방위(또는 경로 접선)를 유지했는지 */
    val bearingHeld: Boolean,
    /**
     * v3.4: 실내·정지 데드밴드에 걸려 직전 매칭 위치를 그대로 유지했는지.
     * true 면 좌표·진행 거리(progressM)가 직전 값 그대로다 — 제자리 흔들림으로 스텝이 넘어가지 않는다.
     */
    val deadbandHeld: Boolean = false
)

/**
 * GPS fix 필터.
 *
 * - 정확도 `accuracy > 35m` 인 fix 는 **표시에 쓰지 않는다**(직전 위치를 유지한다).
 *   단, 한 번도 fix 가 없었으면 화면이 비지 않도록 그대로 받아들인다.
 * - 1초에 55m(≈200km/h) 넘게 뛰는 좌표, 정차 중 12m 넘게 뛰는 좌표는 튀는 값으로 보고 버린다.
 * - 속도 `1.2m/s` 미만이면 GPS 방위 노이즈를 무시하고 직전 유효 방위를 유지한다.
 */
class GpsFixFilter {

    companion object {
        /** 이보다 정확도가 나쁜 fix 는 표시에 쓰지 않는다. */
        const val MAX_ACCURACY_M = 35f
        /** 정차(저속) 판정 속도(m/s) — 이보다 느리면 방위를 고정한다. */
        const val STOP_SPEED_MPS = 1.2f
        /** 사람이 낼 수 있는 최대 이동 속도(m/s) — 55m/s ≈ 200km/h. */
        const val MAX_SPEED_MPS = 55.0
        /** 정차 중 허용하는 좌표 흔들림(m) — 정확도와 무관하게 이보다 크면 튄 값. */
        const val STOP_JUMP_M = 12.0
        /** 방위 평활 계수(이동 중) — 1이면 그대로, 작을수록 부드럽다. */
        const val HEADING_SMOOTH_ALPHA = 0.45
        /** v3.4: 이 속도(m/s) 미만이면 저속(도보) — 방위를 더 부드럽게 평활한다. */
        const val WALK_SLOW_SPEED_MPS = 1.5f
        /** v3.4: 저속 방위 평활 계수 — GPS 방위 노이즈로 화살표가 튀지 않게 더 작다. */
        const val SLOW_HEADING_SMOOTH_ALPHA = 0.2
        /** v3.4: 이보다 나쁜 정확도(m)는 실내 fix 로 본다. */
        const val INDOOR_ACCURACY_M = 20f
        /** v3.4: 실내 저속에서 이보다 크게 튀는 좌표는 버린다(최소 기준 m). */
        const val INDOOR_JUMP_MIN_M = 12.0
        /** v3.4: 저속에서 실내 점프로 보는 제한 속도(m/s). */
        const val INDOOR_JUMP_MAX_SPEED_MPS = 1.5f
    }

    private var lastLat = 0.0
    private var lastLng = 0.0
    private var lastTimeMs = 0L
    private var hasLast = false

    /** 마지막으로 유효했던 진행 방위(도) */
    var headingDeg: Double = Double.NaN
        private set
    var headingValid: Boolean = false
        private set

    /** 마지막 fix 가 정확도 때문에 걸러졌는지(디버그·테스트용) */
    var lastRejectedForAccuracy = false
        private set

    fun reset() {
        lastLat = 0.0
        lastLng = 0.0
        lastTimeMs = 0L
        hasLast = false
        headingDeg = Double.NaN
        headingValid = false
        lastRejectedForAccuracy = false
    }

    /**
     * fix 하나를 검사한다.
     * @return 표시에 쓸 fix(좌표·방위·속도). 걸러야 하면 null.
     */
    fun accept(sample: GpsSample): GpsSample? {
        lastRejectedForAccuracy = false
        if (!sample.lat.isFinite() || !sample.lng.isFinite()) return null
        if (sample.lat == 0.0 && sample.lng == 0.0) return null

        val acc = sample.accuracyM
        if (acc > MAX_ACCURACY_M && hasLast) {
            lastRejectedForAccuracy = true
            return null
        }

        val dtSec = if (hasLast && sample.timeMs > lastTimeMs) {
            ((sample.timeMs - lastTimeMs) / 1000.0).coerceAtLeast(0.001)
        } else 0.0
        if (hasLast && dtSec > 0.0) {
            val moved = haversineM(lastLat, lastLng, sample.lat, sample.lng)
            val speed = if (sample.speedMps > 0f) sample.speedMps.toDouble() else moved / dtSec
            // 비현실적 순간 점프
            if (moved / dtSec > MAX_SPEED_MPS && moved > 40.0) return null
            // 정차 중 좌표 흔들림
            if (speed < STOP_SPEED_MPS && moved > max(STOP_JUMP_M, (acc * 1.5).toDouble())) return null
            if (dtSec <= 3.0 && moved > max(120.0, speed * dtSec * 3.0 + acc)) return null
            // v3.4: 실내(정확도 20m 초과) 저속 이동 중 큰 좌표 점프는 실내 튐으로 보고 버린다 — 도보 GPS 정밀화.
            val reported = sample.speedMps
            if (acc > INDOOR_ACCURACY_M && reported >= 0f && reported < INDOOR_JUMP_MAX_SPEED_MPS &&
                moved > max(INDOOR_JUMP_MIN_M, acc * 0.5)
            ) return null
        }

        val speed = when {
            sample.speedMps >= 0f -> sample.speedMps
            hasLast && dtSec > 0.0 -> (haversineM(lastLat, lastLng, sample.lat, sample.lng) / dtSec).toFloat()
            else -> -1f
        }

        // ── 진행 방위 ────────────────────────────────────────────────
        var bearing = sample.bearingDeg.toDouble()
        var hasNewBearing = sample.hasBearing && bearing.isFinite()
        lastBearingHeld = speed < STOP_SPEED_MPS
        if (speed < STOP_SPEED_MPS) {
            // 정차·저속: GPS 방위는 노이즈이므로 쓰지 않는다.
            hasNewBearing = false
        } else if (!hasNewBearing && hasLast) {
            // 방위를 주지 않는 fix 는 이동 방향으로 대신한다(3m 이상 움직였을 때만).
            if (haversineM(lastLat, lastLng, sample.lat, sample.lng) >= 3.0) {
                bearing = bearingDeg(lastLat, lastLng, sample.lat, sample.lng)
                hasNewBearing = true
            }
        }
        if (hasNewBearing) {
            // v3.4: 걷는 속도(1.5m/s 미만)에서는 방위를 더 천천히 따라가 화살표가 튀지 않게 한다.
            val alpha = if (speed >= 0f && speed < WALK_SLOW_SPEED_MPS) SLOW_HEADING_SMOOTH_ALPHA else HEADING_SMOOTH_ALPHA
            headingDeg = if (headingValid) smoothAngle(headingDeg, bearing, alpha) else bearing
            headingValid = true
        }

        lastLat = sample.lat
        lastLng = sample.lng
        lastTimeMs = sample.timeMs
        hasLast = true
        return sample.copy(speedMps = speed)
    }

    /** 현재 기억하는 유효 방위(없으면 NaN). */
    fun currentHeadingDeg(): Double = if (headingValid) headingDeg else Double.NaN

    /** 이번 fix 가 정차(저속)여서 방위를 새로 잡지 않았는지. */
    var lastBearingHeld = false
        private set

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
        return normalizeDeg(Math.toDegrees(atan2(y, x)))
    }
}

/** 각도를 0~360° 로 정규화. */
internal fun normalizeDeg(deg: Double): Double {
    var d = deg % 360.0
    if (d < 0.0) d += 360.0
    return d
}

/** 두 방위의 최단 차이(−180~+180, +면 시계 방향). */
internal fun angleDeltaDeg(fromDeg: Double, toDeg: Double): Double {
    var d = (toDeg - fromDeg) % 360.0
    if (d > 180.0) d -= 360.0
    if (d <= -180.0) d += 360.0
    return d
}

/** 방위 평활 — 0°/360° 경계에서도 짧은 쪽으로 돈다. */
internal fun smoothAngle(prevDeg: Double, newDeg: Double, alpha: Double): Double =
    normalizeDeg(prevDeg + angleDeltaDeg(prevDeg, newDeg) * alpha)

/**
 * 경로선(폴리라인) 위로 좌표를 스냅한다.
 *
 * 내비게이션 앱처럼 **지금 진행 중인 위치 근처의 앞쪽 구간만** 본다(hint 구간부터 [MAX_ADVANCE_M] 앞까지).
 * 그래야 경로가 스스로 가까이 지나가는 구간(왕복·나들목 아래 위 도로)에서 엉뚱한 구간으로 붙지 않는다.
 */
class RouteSnapper(waypoints: List<Waypoint>) {

    companion object {
        /** hint 위치에서 앞으로 이만큼(m)까지만 스냅 후보로 본다. */
        const val MAX_ADVANCE_M = 600.0
        /** hint 뒤로 이만큼(m)까지는 후진 스냅을 허용한다(GPS 잠깐 밀림). */
        const val ALLOW_BACK_M = 40.0
        /** 이보다 가까우면 경로 위로 본다(m). */
        const val ON_ROUTE_M = 50.0
    }

    var waypoints: List<Waypoint> = waypoints
        private set

    /** 점 i 까지의 누적 거리(m) */
    private var cum = DoubleArray(0)
    /** 마지막으로 스냅한 구간 번호 — 다음 스냅의 탐색 시작점 */
    var lastSegmentIndex: Int = -1
        private set

    init {
        rebuild(waypoints)
    }

    val lengthM: Double get() = if (cum.isEmpty()) 0.0 else cum.last()

    fun setRoute(waypoints: List<Waypoint>) {
        rebuild(waypoints)
        lastSegmentIndex = -1
    }

    private fun rebuild(points: List<Waypoint>) {
        waypoints = points
        cum = DoubleArray(points.size)
        for (i in 1 until points.size) {
            cum[i] = cum[i - 1] + distanceM(points[i - 1].latitude, points[i - 1].longitude, points[i].latitude, points[i].longitude)
        }
    }

    /** 경로선이 스냅에 쓸 만큼 충분한가. */
    fun hasRoute(): Boolean = waypoints.size >= 2 && lengthM > 1.0

    /**
     * @param hintSegment 직전 스냅 구간 번호(-1이면 전체 탐색)
     * @param maxAdvanceM hint 앞쪽 탐색 한계(m)
     */
    fun snap(lat: Double, lng: Double, hintSegment: Int = lastSegmentIndex, maxAdvanceM: Double = MAX_ADVANCE_M): SnapResult? {
        if (!hasRoute()) return null
        val segCount = waypoints.size - 1
        val hint = if (hintSegment in 0 until segCount) hintSegment else -1
        var start = if (hint >= 0) max(0, hint - 2) else 0
        // 뒤로 너무 멀리 돌아가지는 않는다(경로 이탈 후 재진입 대비 약간만).
        if (hint >= 0) {
            while (start > 0 && cum[hint] - cum[start] > ALLOW_BACK_M) start++
        }
        var best = -1
        var bestT = 0.0
        var bestDist = Double.MAX_VALUE
        var bestProgress = 0.0
        val cosLat = cos(Math.toRadians(lat))
        val hintProgress = if (hint >= 0) cum[hint] else -1.0
        var i = start
        while (i < segCount) {
            if (hint >= 0 && cum[i] - cum[max(0, hint)] > maxAdvanceM) break
            val a = waypoints[i]
            val b = waypoints[i + 1]
            val ax = (a.longitude - lng) * 111_320.0 * cosLat
            val ay = (a.latitude - lat) * 111_320.0
            val bx = (b.longitude - lng) * 111_320.0 * cosLat
            val by = (b.latitude - lat) * 111_320.0
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val d = sqrt(px * px + py * py)
            val progress = cum[i] + t * (cum[i + 1] - cum[i])
            // 직전 위치보다 뒤로 50m 넘게 튀는 후보는 벌점 — 평행 도로 오스냅 방지
            var score = d
            if (hintProgress >= 0 && progress < hintProgress - 50.0) score += 120.0
            if (score < bestDist) {
                bestDist = score
                best = i
                bestT = t
                bestProgress = progress
            }
            i++
        }
        if (best < 0) return null
        val a = waypoints[best]
        val b = waypoints[best + 1]
        val sLat = a.latitude + (b.latitude - a.latitude) * bestT
        val sLng = a.longitude + (b.longitude - a.longitude) * bestT
        val cross = distanceM(lat, lng, sLat, sLng)
        lastSegmentIndex = best
        return SnapResult(
            segmentIndex = best,
            lat = sLat,
            lng = sLng,
            crossTrackM = cross,
            progressM = bestProgress,
            tangentDeg = tangentAt(best),
            onRoute = cross <= ON_ROUTE_M
        )
    }

    /** 구간 [index] 의 진행 방위. 길이 0.5m 미만이면 앞쪽의 실제 구간을 쓴다. */
    fun tangentAt(index: Int): Double {
        val segCount = waypoints.size - 1
        if (segCount < 1) return 0.0
        val s = index.coerceIn(0, segCount - 1)
        for (i in s until segCount) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            if (distanceM(a.latitude, a.longitude, b.latitude, b.longitude) >= 0.5) {
                return bearingBetween(a.latitude, a.longitude, b.latitude, b.longitude)
            }
        }
        for (i in s downTo 0) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            if (distanceM(a.latitude, a.longitude, b.latitude, b.longitude) >= 0.5) {
                return bearingBetween(a.latitude, a.longitude, b.latitude, b.longitude)
            }
        }
        return 0.0
    }

    /**
     * 임의 좌표(회전 지점·도착지 등)의 경로 누적 거리 — 전체 경로에서 가장 가까운 점.
     * 회전까지 남은 거리를 **경로를 따라** 재기 위해 쓴다(직선거리보다 정확·매끄럽다).
     */
    fun progressOf(lat: Double, lng: Double): Double? {
        if (waypoints.isEmpty()) return null
        if (waypoints.size == 1) return 0.0
        val cosLat = cos(Math.toRadians(lat))
        var bestDist = Double.MAX_VALUE
        var bestProgress = 0.0
        for (i in 0 until waypoints.size - 1) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            val ax = (a.longitude - lng) * 111_320.0 * cosLat
            val ay = (a.latitude - lat) * 111_320.0
            val bx = (b.longitude - lng) * 111_320.0 * cosLat
            val by = (b.latitude - lat) * 111_320.0
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val d = sqrt(px * px + py * py)
            if (d < bestDist) {
                bestDist = d
                bestProgress = cum[i] + t * (cum[i + 1] - cum[i])
            }
        }
        return bestProgress
    }

    private fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * 111_320.0
        val dLng = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return sqrt(dLat * dLat + dLng * dLng)
    }

    private fun bearingBetween(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val north = (lat2 - lat1) * 111_320.0
        val east = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        if (north == 0.0 && east == 0.0) return 0.0
        return normalizeDeg(Math.toDegrees(atan2(east, north)))
    }
}

/**
 * GPS fix 필터 + 경로선 스냅을 묶은 **맵 매칭기**.
 *
 * 화면·남은 거리·회전 거리·지도 회전(방위)은 모두 이 결과를 쓴다.
 * 경로에서 50m 넘게 벗어나면 [MatchedFix.offRoute] 가 true 가 되어 재탐색을 부른다.
 */
class GpsMapMatcher {

    companion object {
        /** 경로에서 이만큼 벗어나면 재탐색 대상(m). */
        const val OFF_ROUTE_M = 50.0
        /** 저속에서 스냅 좌표 흔들림을 줄이는 평활 계수 */
        const val SNAP_SMOOTH_ALPHA = 0.6
        /** v3.4: 이 속도(m/s) 미만이면 정지 상태로 보고 좌표 데드밴드를 적용한다. */
        const val DEADBAND_SPEED_MPS = 0.8f
        /** v3.4: 속도를 모르는 fix 가 이보다 나쁜 정확도(m)면 실내·정지로 본다. */
        const val INDOOR_ACCURACY_M = 20f
        /** v3.4: 데드밴드 최소 반경(m) — 정확도가 좋아도 이 안의 미세 흔들림은 무시한다. */
        const val DEADBAND_MIN_M = 8.0
        /** v3.4: 데드밴드 최대 반경(m) — 정확도가 나빠도 이보다 넓게 무시하지는 않는다. */
        const val DEADBAND_MAX_M = 30.0
    }

    val filter = GpsFixFilter()
    var snapper = RouteSnapper(emptyList())
        private set

    private var haveAccepted = false
    private var smoothedLat = 0.0
    private var smoothedLng = 0.0
    private var lastProgress = -1.0
    var lastMatched: MatchedFix? = null
        private set

    /** 경로가 새로 계산되면 호출 — 스냅 기준점을 새 경로로 옮긴다. */
    fun setRoute(waypoints: List<Waypoint>) {
        snapper = RouteSnapper(waypoints)
        lastProgress = -1.0
        lastMatched = null
    }

    fun reset() {
        filter.reset()
        snapper = RouteSnapper(emptyList())
        haveAccepted = false
        smoothedLat = 0.0
        smoothedLng = 0.0
        lastProgress = -1.0
        lastMatched = null
    }

    /**
     * fix 하나를 매칭한다.
     * @param routeWaypoints 지금 안내 중인 경로선(경로가 바뀌면 [setRoute] 로 알린다)
     * @return 표시용 위치. 필터에서 걸러졌으면 null(직전 표시 유지).
     */
    fun onFix(sample: GpsSample, routeWaypoints: List<Waypoint>? = null): MatchedFix? {
        if (routeWaypoints != null && routeWaypoints !== snapper.waypoints) {
            if (routeWaypoints.size != snapper.waypoints.size ||
                (routeWaypoints.isNotEmpty() && snapper.waypoints.isNotEmpty() && routeWaypoints.first() != snapper.waypoints.first())
            ) {
                snapper = RouteSnapper(routeWaypoints)
                lastProgress = -1.0
            }
        }
        val accepted = filter.accept(sample) ?: return null
        val stopped = accepted.speedMps in 0f..GpsFixFilter.STOP_SPEED_MPS

        // v3.4: 실내·정지 좌표 데드밴드 — 제자리에서의 미세한 흔들림(정확도 범위 안)은 무시하고
        //       직전 매칭 위치·진행 거리·방위를 그대로 유지한다. 그래야 제자리에서 스텝이 넘어가거나
        //       "좌회전입니다" 같은 임박 회전 음성이 나가지 않는다.
        val stationary = (accepted.speedMps >= 0f && accepted.speedMps < DEADBAND_SPEED_MPS) ||
            (accepted.speedMps < 0f && accepted.accuracyM > INDOOR_ACCURACY_M)
        if (stationary && haveAccepted) {
            val moved = haversineM(smoothedLat, smoothedLng, accepted.lat, accepted.lng)
            val deadband = max(DEADBAND_MIN_M, min(accepted.accuracyM.toDouble(), DEADBAND_MAX_M))
            val prev = lastMatched
            if (prev != null && moved <= deadband) {
                val held = prev.copy(
                    rawLat = accepted.lat,
                    rawLng = accepted.lng,
                    speedMps = accepted.speedMps,
                    accuracyM = accepted.accuracyM,
                    bearingHeld = true,
                    deadbandHeld = true
                )
                lastMatched = held
                return held
            }
        }

        val snap = snapper.snap(accepted.lat, accepted.lng)
        var bearing = filter.currentHeadingDeg()
        var held = false

        var lat = accepted.lat
        var lng = accepted.lng
        var progress = -1.0
        var segment = -1
        var cross = -1.0

        if (snap != null) {
            segment = snap.segmentIndex
            cross = snap.crossTrackM
            lat = snap.lat
            lng = snap.lng
            progress = snap.progressM
            // 경로 위에서는 경로 접선 방위를 쓴다 — 화살표·지도가 경로선과 정확히 일치하고,
            // 정차 중에도 방위가 흔들리지 않는다.
            if (snap.onRoute && !snap.tangentDeg.isNaN()) {
                bearing = if (!stopped && filter.headingValid && abs(angleDeltaDeg(snap.tangentDeg, filter.headingDeg)) > 120.0) {
                    // 진행 방위와 경로 접선이 120° 넘게 어긋나면(유턴 직후·경로 재계산) 진행 방위를 믿는다.
                    filter.headingDeg
                } else snap.tangentDeg
            }
        }
        if (bearing.isNaN()) {
            // 방위를 아직 모르면 경로 접선 → 그래도 없으면 0(북쪽)
            bearing = snap?.tangentDeg ?: 0.0
            held = true
        } else if (stopped) {
            held = true
        }

        // 정차 중 스냅 좌표 평활 — 1초마다 좌표가 1~2m 튀어 화살표가 떨리지 않게.
        if (haveAccepted && stopped) {
            smoothedLat = smoothedLat + (lat - smoothedLat) * SNAP_SMOOTH_ALPHA
            smoothedLng = smoothedLng + (lng - smoothedLng) * SNAP_SMOOTH_ALPHA
            lat = smoothedLat
            lng = smoothedLng
        } else {
            smoothedLat = lat
            smoothedLng = lng
        }
        haveAccepted = true

        // 진행 거리는 뒤로 가지 않게(정차 중 흔들림 방지)
        if (progress >= 0.0) {
            if (lastProgress >= 0.0 && progress < lastProgress - 5.0 && !stopped) {
                progress = lastProgress
            }
            lastProgress = progress
        }

        val offRoute = if (snap != null) cross > OFF_ROUTE_M else false
        val fix = MatchedFix(
            rawLat = accepted.lat,
            rawLng = accepted.lng,
            lat = lat,
            lng = lng,
            bearingDeg = normalizeDeg(bearing),
            speedMps = accepted.speedMps,
            accuracyM = accepted.accuracyM,
            crossTrackM = cross,
            progressM = progress,
            segmentIndex = segment,
            offRoute = offRoute,
            bearingHeld = held,
            deadbandHeld = false
        )
        lastMatched = fix
        return fix
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /**
     * 회전 지점까지 남은 거리 — 경로를 따라 잰다(같은 도로에서 1초마다 튀지 않는다).
     * 회전 지점이 이미 지나갔으면(진행 거리 뒤) null → 호출한 쪽이 직선거리로 대신한다.
     */
    fun distanceAheadTo(lat: Double, lng: Double, progressM: Double): Double? {
        if (progressM < 0.0) return null
        val target = snapper.progressOf(lat, lng) ?: return null
        val d = target - progressM
        return if (d >= 0.0) d else null
    }
}

/**
 * v3.4 **출발 직후 실제 이동 판정** — 내비를 켠 직후 제자리에 있을 때는 실제로 이동을 시작한 것으로 보지 않는다.
 *
 * 사무실·실내에서 내비를 켜면 첫 fix 가 경로 출발점에 스냅된 채로 머문다. 이때 스텝을 넘기거나
 * 임박 회전(`좌회전입니다`)을 읽으면 "제자리에 있는데 벌써 좌회전"이 된다.
 *  - 속도가 [moveSpeedMps] 이상이고 출발점(anchor)에서 [minMoveDistanceM] 넘게 움직였을 때만 **이동 시작**으로 본다.
 *  - 한 번 이동 시작으로 판정되면 그 경로에서는 계속 true(정차 중 흔들림은 [GpsMapMatcher] 데드밴드가 막는다).
 *  - 속도를 모르는 fix 는 거리만으로 판정한다.
 *
 * 안드로이드에 의존하지 않는 순수 상태라 JVM 단위 테스트로 검증한다.
 */
class GpsMovementGate(
    private val moveSpeedMps: Float = GpsMapMatcher.DEADBAND_SPEED_MPS,
    private val minMoveDistanceM: Double = 12.0
) {
    private var anchorLat = 0.0
    private var anchorLng = 0.0
    private var hasAnchor = false

    /** 실제로 이동을 시작한 것으로 판정됐는지 */
    var hasMoved: Boolean = false
        private set

    /** 경로가 새로 계산되거나 안내가 끝나면 초기화한다. */
    fun reset() {
        anchorLat = 0.0
        anchorLng = 0.0
        hasAnchor = false
        hasMoved = false
    }

    /**
     * fix 하나로 이동 시작 여부를 갱신한다.
     * @return 실제로 이동을 시작했으면 true(안내 시작 직후·정지 중에는 false)
     */
    fun onFix(lat: Double, lng: Double, speedMps: Float): Boolean {
        if (hasMoved) return true
        if (!hasAnchor) {
            anchorLat = lat
            anchorLng = lng
            hasAnchor = true
            return false
        }
        val dist = haversineM(anchorLat, anchorLng, lat, lng)
        if (dist < minMoveDistanceM) return false
        // 속도를 알면 실제 이동 속도도 함께 본다 — 정지 중 좌표가 한 번 튀었다고 열리지 않게.
        if (speedMps >= 0f && speedMps < moveSpeedMps) return false
        hasMoved = true
        return true
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}
