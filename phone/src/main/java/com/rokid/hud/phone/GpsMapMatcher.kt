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
    val timeMs: Long = 0L,
    /** v5.9 (6): 위치 제공자(`gps`·`fused`·`network`·`passive`) — 기지국·Wi-Fi 위치(네트워크) 혼입 차단용 */
    val provider: String = "",
    /** v6.2: 속도 정확도(m/s) — 1.5m/s 보다 나쁘면 도플러 속도를 믿지 않는다(모르면 NaN) */
    val speedAccuracyMps: Float = Float.NaN,
    /** v6.2: 방위 정확도(도) — 30° 보다 나쁘면 방위를 버린다(모르면 NaN) */
    val bearingAccuracyDeg: Float = Float.NaN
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
        /** v6.0 P0-8: 정확도 기준을 30m 로 통일(서비스 35m·칼만 30m·필터 25m 혼용 해소). */
        const val MAX_ACCURACY_M = 30f
        /** v6.2 P1-C1: 도보 안내 중 정확도 완화 기준(m) — 도심 빌딩·고가·역·지하상가 35~60m 허용 */
        const val MAX_ACCURACY_WALK_M = 60f
        /** v5.9 (6): 기지국·Wi-Fi 기반 저정밀 위치 제공자 이름 조각 — 아예 받지 않는다. */
        const val NETWORK_PROVIDER_HINT = "network"
        /** 정차(저속) 판정 속도(m/s) — 이보다 느리면 방위를 고정한다. */
        const val STOP_SPEED_MPS = 1.2f
        /** 사람이 낼 수 있는 최대 이동 속도(m/s) — v6.2 P0: 55→100m/s(360km/h). KTX 250~300km/h 순항을 수용한다. */
        const val MAX_SPEED_MPS = 100.0
        /** v6.1 N-15: 시간축 혼합/재획득으로 보는 큰 간격(ms) — 24시간 넘게 앞으로 점프하면 epoch 혼합으로 본다.
         *  v6.2 P1-03: 180초를 넘는 **정상적인 앞쪽 공백**(장대터널·카페리)은 공백으로 인정한다. */
        const val MAX_TIME_AXIS_GAP_MS = 24L * 60 * 60 * 1000
        /** v6.2 P1-03: 시간축이 뒤로 가거나(음수) 24시간 넘게 앞으로 뛴 경우만 시간축 혼합으로 본다. */
        fun isTimeAxisJump(prevMs: Long, nextMs: Long): Boolean {
            if (prevMs <= 0L || nextMs <= 0L) return false
            if (nextMs < prevMs) return true
            return nextMs - prevMs > MAX_TIME_AXIS_GAP_MS
        }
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
        /** v6.3 지시 3 보너스: 15m 초과 급점프 — 방위 평활 강화(6→1/22→10 = 각각 1/6·1/10) */
        const val JUMP_SMOOTH_THRESHOLD_M = 15.0
        const val JUMP_SMOOTH_HARD_M = 22.0
        const val JUMP_SMOOTH_ALPHA_SOFT = 1.0 / 6.0
        const val JUMP_SMOOTH_ALPHA_HARD = 1.0 / 10.0

        /** v6.3: 직전 fix 대비 이동량으로 방위 평활 계수를 고른다 — 급점프 순간 화살표가 튀지 않게 더 천천히. */
        fun headingSmoothAlpha(movedM: Double, walkSlow: Boolean): Double = when {
            movedM.isFinite() && movedM > JUMP_SMOOTH_HARD_M -> JUMP_SMOOTH_ALPHA_HARD
            movedM.isFinite() && movedM > JUMP_SMOOTH_THRESHOLD_M -> JUMP_SMOOTH_ALPHA_SOFT
            walkSlow -> SLOW_HEADING_SMOOTH_ALPHA
            else -> HEADING_SMOOTH_ALPHA
        }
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

    /** v6.2: 연속으로 거부된 fix 수 — 2틱 이상이면 서비스가 gpsQuality 를 POOR 로 내려 시간 추정으로 폴백 */
    var consecutiveRejects = 0
        private set

    fun reset() {
        lastLat = 0.0
        lastLng = 0.0
        lastTimeMs = 0L
        hasLast = false
        headingDeg = Double.NaN
        headingValid = false
        lastRejectedForAccuracy = false
        consecutiveRejects = 0
    }

    /**
     * fix 하나를 검사한다.
     * @param maxAccuracyM v6.2: 도보 안내 중에는 [MAX_ACCURACY_WALK_M] 60m 로 완화한다.
     * @return 표시에 쓸 fix(좌표·방위·속도). 걸러야 하면 null.
     */
    fun accept(sample: GpsSample, maxAccuracyM: Float = MAX_ACCURACY_M): GpsSample? {
        val result = acceptInternal(sample, maxAccuracyM)
        if (result == null) consecutiveRejects++ else consecutiveRejects = 0
        return result
    }

    private fun acceptInternal(sample: GpsSample, maxAccuracyM: Float): GpsSample? {
        lastRejectedForAccuracy = false
        if (!sample.lat.isFinite() || !sample.lng.isFinite()) return null
        if (sample.lat == 0.0 && sample.lng == 0.0) return null
        // v6.2 A1: 좌표가 한국 권역 밖이면 거부한다(대서양 (0,0)·해외 좌표로 14,000km 오류 방지)
        if (!MapDefaultCenterPolicy.isInKorea(sample.lat, sample.lng)) return null
        // v5.9 (6): NETWORK_PROVIDER(기지국·Wi-Fi) 위치는 정밀 내비에 쓰지 않는다.
        if (sample.provider.contains(NETWORK_PROVIDER_HINT, ignoreCase = true)) return null

        val acc = sample.accuracyM
        // v6.0 P0-9: 첫 fix 도 정확도 게이트를 통과해야 한다(80m 첫 fix 로 offRoute·다음 fix 거부 방지)
        if (acc > maxAccuracyM && acc > 0f) {
            lastRejectedForAccuracy = true
            return null
        }

        val dtSec = if (hasLast && sample.timeMs > lastTimeMs) {
            ((sample.timeMs - lastTimeMs) / 1000.0).coerceAtLeast(0.001)
        } else 0.0
        // v6.1 N-15 → v6.2 P1-03: 시간축이 뒤로 가거나 24시간 넘게 뛴 경우(단조 시계 ↔ epoch 혼합)만 앵커를 리셋한다.
        //   180초 넘는 정상적인 앞쪽 공백(장대터널·카페리)은 dt 를 그대로 써 공백 후 재획득을 허용한다.
        val axisJump = hasLast && isTimeAxisJump(lastTimeMs, sample.timeMs)
        if (axisJump) { hasLast = false }
        var movedFromLastM = Double.NaN
        if (hasLast && dtSec > 0.0) {
            val moved = haversineM(lastLat, lastLng, sample.lat, sample.lng)
            movedFromLastM = moved
            // v6.2 A2: 속도 정확도가 1.5m/s 보다 나쁘면 신고 속도를 믿지 않고 이동량/dt 로 대신한다.
            val speedReliable = sample.speedMps >= 0f &&
                !(sample.speedAccuracyMps.isFinite() && sample.speedAccuracyMps > 1.5f)
            val reportedSpeed = if (speedReliable) sample.speedMps.toDouble() else moved / dtSec
            val speed = if (speedReliable) sample.speedMps.toDouble() else moved / dtSec
            // 비현실적 순간 점프(v6.2: 100m/s = 360km/h 까지 허용 — KTX 순항)
            if (moved / dtSec > MAX_SPEED_MPS && moved > 40.0) return null
            // 정차 중 좌표 흔들림
            if (speed < STOP_SPEED_MPS && moved > max(STOP_JUMP_M, (acc * 1.5).toDouble())) return null
            // v6.1 N-14: 1초 급점프(36km/h 에서 50m)를 막되 정확도 범위의 횡방향 흔들림(±22~28m)은 허용한다
            //            한도 = (신고속도×dt + 정확도×2)×2, 최소 35m
            if (dtSec <= 3.0) {
                val jumpLimit = max(35.0, (reportedSpeed * dtSec + acc * 2.0) * 2.0)
                if (moved > jumpLimit) return null
            }
            // v3.4: 실내(정확도 20m 초과) 저속 이동 중 큰 좌표 점프는 실내 튐으로 보고 버린다 — 도보 GPS 정밀화.
            val reported = sample.speedMps
            if (acc > INDOOR_ACCURACY_M && reported >= 0f && reported < INDOOR_JUMP_MAX_SPEED_MPS &&
                moved > max(INDOOR_JUMP_MIN_M, acc * 0.5)
            ) return null
        }

        val speed = when {
            sample.speedMps >= 0f && !(sample.speedAccuracyMps.isFinite() && sample.speedAccuracyMps > 1.5f) -> sample.speedMps
            hasLast && dtSec > 0.0 -> (haversineM(lastLat, lastLng, sample.lat, sample.lng) / dtSec).toFloat()
            else -> -1f
        }

        // ── 진행 방위 ────────────────────────────────────────────────
        var bearing = sample.bearingDeg.toDouble()
        // v6.2 A2: 방위 정확도가 30° 보다 나쁘면 방위를 버린다.
        val bearingTrust = !(sample.bearingAccuracyDeg.isFinite() && sample.bearingAccuracyDeg > 30f)
        var hasNewBearing = sample.hasBearing && bearing.isFinite() && bearingTrust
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
            // v6.3: 15m 초과 급점프 순간에는 1/6, 22m 초과는 1/10 로 더 강하게 평활한다.
            val alpha = headingSmoothAlpha(movedFromLastM, speed >= 0f && speed < WALK_SLOW_SPEED_MPS)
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
    fun snap(
        lat: Double,
        lng: Double,
        hintSegment: Int = lastSegmentIndex,
        maxAdvanceM: Double = MAX_ADVANCE_M,
        /** v5.9 (6): 진행 방위(도) — 있으면 반대 방향·급어긋난 구간에 벌점을 줘 스냅 정확도를 높인다. */
        headingDeg: Double = Double.NaN
    ): SnapResult? {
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
            // v5.9 (6): 진행 방위와 어긋나는 구간(평행 반대 도로·옆 골목)에 벌점 — 경로선 스냅 강화.
            if (headingDeg.isFinite()) {
                val segBearing = bearingBetween(a.latitude, a.longitude, b.latitude, b.longitude)
                val diff = abs(angleDeltaDeg(headingDeg, segBearing))
                if (diff > 120.0) score += 90.0
                else if (diff > 75.0) score += 25.0
            }
            if (score < bestDist - 0.01 || (kotlin.math.abs(score - bestDist) <= 0.01 && progress > bestProgress)) {
                // v6.1 N-13: 동점(평행 반대차로·U턴 겹침)이면 진행이 더 앞선(큰 progress) 구간을 고른다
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

    /**
     * 구간 [index] 의 진행 방위.
     * v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 구간 하나의 방위 대신 앞쪽 12m 를 가로지른 **부드러운 접선**
     * ([com.rokid.hud.shared.guide.RouteTangentPolicy.smoothTangentDeg]) 을 쓴다 — IC 출구 램프의 짧은 점들이
     * 지그재그일 때 접선이 180° 튀어 화살표가 뒤집히던 문제를 막는다. 남은 거리가 0.5m 미만이면 뒤 구간으로 폴백.
     */
    fun tangentAt(index: Int): Double {
        val segCount = waypoints.size - 1
        if (segCount < 1) return 0.0
        val s = index.coerceIn(0, segCount - 1)
        return com.rokid.hud.shared.guide.RouteTangentPolicy.smoothTangentDeg(waypoints, s)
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

    /**
     * v0.90 (S2-N03): **진행 방향 aware** 경로 누적 거리 — 현재 진행거리 [hintM] 보다 앞쪽(뒤로 [backToleranceM]
     * 까지만 허용)에 있는 같은 좌표 후보 중 **가장 가까운(작은 progress)** 것을 고른다.
     *
     * 유턴·P턴·왕복처럼 같은 좌표를 두 번 지나는 경로에서 기존 [progressOf] 는 첫 번째 최소값(지나온 outbound
     * progress)을 돌려줘 두 번째 회전이 "이미 통과"로 오판됐다. 앞쪽 후보가 없으면 기존 [progressOf] 와 같은 값.
     */
    fun progressOfAhead(lat: Double, lng: Double, hintM: Double, backToleranceM: Double = 30.0, tieToleranceM: Double = 3.0): Double? {
        if (waypoints.isEmpty()) return null
        if (waypoints.size == 1) return 0.0
        val cosLat = cos(Math.toRadians(lat))
        var bestDist = Double.MAX_VALUE
        val dists = DoubleArray(waypoints.size - 1)
        val progs = DoubleArray(waypoints.size - 1)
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
            dists[i] = d
            progs[i] = cum[i] + t * (cum[i + 1] - cum[i])
            if (d < bestDist) bestDist = d
        }
        val minAllowed = hintM - backToleranceM
        var aheadProgress = Double.MAX_VALUE
        var fallback = progs[0]
        var fallbackDist = dists[0]
        for (i in dists.indices) {
            if (dists[i] <= bestDist + tieToleranceM) {
                if (progs[i] >= minAllowed && progs[i] < aheadProgress) aheadProgress = progs[i]
                if (dists[i] < fallbackDist) { fallbackDist = dists[i]; fallback = progs[i] }
            }
        }
        return if (aheadProgress < Double.MAX_VALUE) aheadProgress else fallback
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
        /** v6.0 P2-01/02: 이 간격(초) 이상의 GPS 공백만 터널 공백으로 보고 스냅 탐색을 넓힌다 */
        const val GAP_SNAP_MIN_SEC = 5.0
        /** v6.0 P2-01/02: 공백 중 스냅 탐색 한계 = v·dt·1.5 */
        const val GAP_SNAP_FACTOR = 1.5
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

    /** v6.0 P0-1: 현재 경로선 전체 길이(m) — 경로 끝까지 남은 거리 계산에 쓴다. */
    val routeLengthM: Double get() = snapper.lengthM

    private var haveAccepted = false
    private var smoothedLat = 0.0
    private var smoothedLng = 0.0
    private var lastProgress = -1.0
    /** v6.0 P2-01/02: 직전 유효 fix 시각(elapsedRealtime ms) — 긴 GPS 공백(터널) 판정용 */
    private var lastAcceptedTimeMs = 0L
    var lastMatched: MatchedFix? = null
        private set
    // ── v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 화살표 180° 뒤집힘 방지 상태 ──
    /** 경로 접선과 GPS 방위가 120° 넘게 어긋난 연속 fix 수 */
    private var tangentDisagreeStreak = 0
    /** 직전에 채택한 안정 진행 방위 — 한 fix 만의 150° 넘는 반전을 거부하는 기준 */
    private var lastStableBearingDeg = Double.NaN
    /** 불가능한 반전 후보가 연속으로 들어온 횟수 */
    private var reversalStreak = 0

    /** 경로가 새로 계산되면 호출 — 스냅 기준점을 새 경로로 옮긴다. */
    fun setRoute(waypoints: List<Waypoint>) {
        snapper = RouteSnapper(waypoints)
        lastProgress = -1.0
        lastAcceptedTimeMs = 0L
        lastMatched = null
        tangentDisagreeStreak = 0
        lastStableBearingDeg = Double.NaN
        reversalStreak = 0
    }

    fun reset() {
        filter.reset()
        snapper = RouteSnapper(emptyList())
        haveAccepted = false
        smoothedLat = 0.0
        smoothedLng = 0.0
        lastProgress = -1.0
        lastAcceptedTimeMs = 0L
        lastMatched = null
        tangentDisagreeStreak = 0
        lastStableBearingDeg = Double.NaN
        reversalStreak = 0
    }

    /**
     * fix 하나를 매칭한다.
     * @param routeWaypoints 지금 안내 중인 경로선(경로가 바뀌면 [setRoute] 로 알린다)
     * @return 표시용 위치. 필터에서 걸러졌으면 null(직전 표시 유지).
     */
    fun onFix(
        sample: GpsSample,
        routeWaypoints: List<Waypoint>? = null,
        /** v6.2: 도보 안내 중 정확도 완화(60m) */
        maxAccuracyM: Float = GpsFixFilter.MAX_ACCURACY_M,
        /** v6.2 P1-02: 페리(도선) 항로 구간 — 50m 이탈 대신 이탈 판정을 보류한다 */
        ferryMode: Boolean = false
    ): MatchedFix? {
        if (routeWaypoints != null && routeWaypoints !== snapper.waypoints) {
            if (routeWaypoints.size != snapper.waypoints.size ||
                (routeWaypoints.isNotEmpty() && snapper.waypoints.isNotEmpty() && routeWaypoints.first() != snapper.waypoints.first())
            ) {
                snapper = RouteSnapper(routeWaypoints)
                lastProgress = -1.0
            }
        }
        val accepted = filter.accept(sample, maxAccuracyM) ?: return null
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

        // v6.0 P2-01/02: 긴 GPS 공백(터널·지하차도, 4초 이상)에만 v·dt·1.5 탐색을 허용하고
        //               짧은 간격의 급점프는 탐색 한계를 좁혀 차단한다.
        val dtSec = if (lastAcceptedTimeMs > 0L && accepted.timeMs > lastAcceptedTimeMs)
            (accepted.timeMs - lastAcceptedTimeMs) / 1000.0 else 0.0
        // v6.1 N-15 → v6.2 P1-03: 시간축 혼합(뒤로 가거나 24시간 넘게 뛴 경우)만 공백 허용을 막는다.
        //   180초 넘는 정상적인 앞쪽 공백(장대터널·카페리 선내)은 postGap=true 로 재획득한다.
        val axisJump = lastAcceptedTimeMs > 0L && GpsFixFilter.isTimeAxisJump(lastAcceptedTimeMs, accepted.timeMs)
        val postGap = dtSec >= GAP_SNAP_MIN_SEC && !axisJump
        val speedForAdvance = max(if (accepted.speedMps > 0f) accepted.speedMps.toDouble() else 10.0, 5.0)
        val maxAdvance = when {
            postGap -> {
                // v6.2 P1-03: 30분(26km) 공백 뒤에도 경로 끝까지 재획득할 수 있게 공백 탐색 상한을 넉넉히 둔다.
                min(max(RouteSnapper.MAX_ADVANCE_M, speedForAdvance * dtSec * GAP_SNAP_FACTOR), max(5_000.0, snapper.lengthM))
            }
            dtSec > 0.1 && !axisJump -> {
                // v6.1 N-14: 짧은 간격(dt≤3s) 탐색 상한을 (신고 속도·dt + 정확도·1.5)×1.5 로 조이고 하한 80m 를 없앤다.
                //   단 웨이포인트 간격이 큰 경로(고속도로 등)에서 다음 구간에 닿지 못하지 않도록
                //   현재 구간 길이만큼은 여유를 둔다.
                val acc = accepted.accuracyM.toDouble().coerceAtLeast(0.0)
                val bound = max(35.0, (speedForAdvance * dtSec + acc * 1.5) * 1.5)
                val hint = snapper.lastSegmentIndex
                val hintLen = if (hint >= 0 && hint + 1 < snapper.waypoints.size) {
                    haversineM(snapper.waypoints[hint].latitude, snapper.waypoints[hint].longitude,
                        snapper.waypoints[hint + 1].latitude, snapper.waypoints[hint + 1].longitude)
                } else 0.0
                min(RouteSnapper.MAX_ADVANCE_M, bound + hintLen)
            }
            else -> RouteSnapper.MAX_ADVANCE_M
        }
        lastAcceptedTimeMs = accepted.timeMs
        val snap = snapper.snap(
            accepted.lat, accepted.lng,
            maxAdvanceM = maxAdvance,
            headingDeg = if (filter.headingValid) filter.headingDeg else Double.NaN
        )
        // v6.1 N-15: 시간축 혼합(axisJump)으로 dt 를 못 믿는 fix 가 직전 진행에서 크게 뛰면(예: 800m 점프) 거부한다.
        //   (짧은 간격의 1초 급점프는 GpsFixFilter 의 이동 한도가 먼저 걸러 낸다.)
        if (snap != null && axisJump && lastProgress >= 0.0) {
            val acc = accepted.accuracyM.toDouble().coerceAtLeast(0.0)
            val allowed = max(30.0, (speedForAdvance + acc * 1.5) * 1.5)
            if (snap.progressM - lastProgress > allowed) return null
        }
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
                val disagree = !stopped && filter.headingValid &&
                    abs(angleDeltaDeg(snap.tangentDeg, filter.headingDeg)) > com.rokid.hud.shared.guide.ArrowFlipGuardPolicy.TANGENT_DISAGREE_DEG
                if (disagree) {
                    tangentDisagreeStreak++
                    // v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 한두 fix 만의 120° 넘는 어긋남(IC 램프 곡선·GPS 방위 노이즈)은
                    //   접선을 유지한다 — 연속 3틱 이상 어긋날 때만 GPS 진행 방위로 갈아탄다(히스테리시스).
                    bearing = if (com.rokid.hud.shared.guide.ArrowFlipGuardPolicy.sustainedDisagreement(tangentDisagreeStreak)) {
                        filter.headingDeg
                    } else snap.tangentDeg
                } else {
                    tangentDisagreeStreak = 0
                    bearing = snap.tangentDeg
                }
            } else {
                tangentDisagreeStreak = 0
            }
        } else {
            tangentDisagreeStreak = 0
        }
        if (bearing.isNaN()) {
            // 방위를 아직 모르면 경로 접선 → 그래도 없으면 0(북쪽)
            bearing = snap?.tangentDeg ?: 0.0
            held = true
        } else if (stopped) {
            held = true
        }
        // v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 한 fix 만에 150° 넘게 뒤집히는 건 차량이 만들 수 없는 변화 —
        //   직전 안정 방위를 유지한다(반전 후보가 3틱 연속이면 진짜 반대 방향으로 받아들임).
        if (!stopped && bearing.isFinite() && lastStableBearingDeg.isFinite() &&
            com.rokid.hud.shared.guide.ArrowFlipGuardPolicy.isImpossibleReversal(
                lastStableBearingDeg, bearing, accepted.speedMps.toDouble()
            )
        ) {
            reversalStreak++
            if (com.rokid.hud.shared.guide.ArrowFlipGuardPolicy.acceptSustainedReversal(reversalStreak)) {
                lastStableBearingDeg = bearing
            } else {
                bearing = lastStableBearingDeg
            }
        } else if (bearing.isFinite()) {
            reversalStreak = 0
            if (!stopped) lastStableBearingDeg = bearing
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

        // v6.0 P2-01/02: 공백 직후 첫 fix 는 스냅 지연으로 crossTrack 이 커도 이탈로 보지 않는다
        // v6.2 P1-02: 페리(도선) 항로 구간에서는 50m 이탈 판정을 보류한다(항로 400m 편위로 15초마다 재탐색 방지).
        val offRoute = if (snap != null && !postGap && !ferryMode) cross > OFF_ROUTE_M else false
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
 * v3.4 → v3.6 **출발 직후 실제 이동 판정** — 내비를 켠 직후 제자리·주차장 저속 이동에서는
 * 스텝 전진·임박 회전 음성을 보류한다.
 *
 * v3.6 사용자 피드백(2026-12-18): *"출발시 바로 좌회전등 하지말것 — 특히 출발전 주차장에서 유턴등 안내"*
 *  - 기존(12m, 0.8m/s)은 주차장에서 조금 움직여도 열려 버렸다.
 *  - **누적 실제 이동 ≥ [minMoveDistanceM](25m) AND 속도 ≥ [moveSpeedMps](1.5m/s ≈ 5.4km/h)** 일 때만 이동 시작.
 *  - 경로선에 안정적으로 붙었으면([routeStable]) 누적 [routeStableMinMoveM](15m) + 같은 속도 조건에서 열 수 있다.
 *  - 정지 중 순간 점프(한 fix 100m 초과)는 누적 거리에서 뺀다.
 *  - 한 번 이동 시작으로 판정되면 그 경로에서는 계속 true.
 *
 * 안드로이드에 의존하지 않는 순수 상태라 JVM 단위 테스트로 검증한다.
 */
class GpsMovementGate(
    private val moveSpeedMps: Float = DEFAULT_MOVE_SPEED_MPS,
    private val minMoveDistanceM: Double = DEFAULT_MIN_MOVE_M,
    private val routeStableMinMoveM: Double = DEFAULT_ROUTE_STABLE_MIN_MOVE_M,
    /** v6.2 P1-C3: 저속 서행 인정 속도(m/s) — 기본 0.5, 도보 0.3 */
    private val lowMoveSpeedMps: Float = LOW_MOVE_SPEED_MPS,
    private val slowMoveTicks: Int = SLOW_MOVE_TICKS
) {
    companion object {
        /** v3.6: 출발 검증 최소 속도(m/s) — 약 5.4km/h */
        const val DEFAULT_MOVE_SPEED_MPS = 1.5f
        /** v3.6: 출발 검증 누적 이동 거리(m) */
        const val DEFAULT_MIN_MOVE_M = 25.0
        /** v3.6: 도로 매칭이 안정될 때 허용하는 누적 이동 거리(m) */
        const val DEFAULT_ROUTE_STABLE_MIN_MOVE_M = 15.0
        /** v3.6: 한 fix 사이에 이보다 크게 뛰면 GPS 순간 점프로 보고 누적 거리에서 뺀다(m). */
        const val MAX_SINGLE_STEP_M = 100.0
        /** v6.0 P0-6: 5.4km/h 미만 서행(정체)에서도 이동으로 인정하는 최소 속도(m/s) */
        const val LOW_MOVE_SPEED_MPS = 0.5f
        /** v6.0 P0-6: 서행 이동으로 인정하기까지 필요한 연속 틱 수 */
        const val SLOW_MOVE_TICKS = 3
        /** v6.2 P1-C3: 도보 출발 게이트 — 0.8m/s·8m(경로 안정 5m)·저속 0.3m/s(느린 걸음 1.1km/h) */
        const val WALK_MOVE_SPEED_MPS = 0.8f
        const val WALK_MIN_MOVE_M = 8.0
        const val WALK_ROUTE_STABLE_MIN_MOVE_M = 5.0
        const val WALK_LOW_MOVE_SPEED_MPS = 0.3f
        fun walk(): GpsMovementGate = GpsMovementGate(
            moveSpeedMps = WALK_MOVE_SPEED_MPS,
            minMoveDistanceM = WALK_MIN_MOVE_M,
            routeStableMinMoveM = WALK_ROUTE_STABLE_MIN_MOVE_M,
            lowMoveSpeedMps = WALK_LOW_MOVE_SPEED_MPS
        )
    }

    private var prevLat = 0.0
    private var prevLng = 0.0
    private var hasAnchor = false
    private var slowMovingTicks = 0

    /** 출발점부터 누적한 실제 이동 거리(m) */
    var cumulativeM: Double = 0.0
        private set

    /** 실제로 이동을 시작한 것으로 판정됐는지 */
    var hasMoved: Boolean = false
        private set

    /** 경로가 새로 계산되거나 안내가 끝나면 초기화한다. */
    fun reset() {
        prevLat = 0.0
        prevLng = 0.0
        hasAnchor = false
        cumulativeM = 0.0
        hasMoved = false
        slowMovingTicks = 0
    }

    /** 정밀화된 출발 좌표로 기준점을 직접 잡는다(출발 위치 필터가 수렴했을 때). */
    fun anchor(lat: Double, lng: Double) {
        prevLat = lat
        prevLng = lng
        hasAnchor = true
        cumulativeM = 0.0
        slowMovingTicks = 0
    }

    /**
     * fix 하나로 이동 시작 여부를 갱신한다.
     * @param routeStable 경로선 스냅이 연속으로 안정적인지(도로 매칭 안정화)
     * @return 실제로 이동을 시작했으면 true(안내 시작 직후·주차장 저속 중에는 false)
     */
    fun onFix(lat: Double, lng: Double, speedMps: Float, routeStable: Boolean = false): Boolean {
        if (hasMoved) return true
        if (!hasAnchor) {
            prevLat = lat
            prevLng = lng
            hasAnchor = true
            return false
        }
        val step = haversineM(prevLat, prevLng, lat, lng)
        // GPS 순간 점프는 누적하지 않는다.
        if (step.isFinite() && step <= MAX_SINGLE_STEP_M) cumulativeM += step
        prevLat = lat
        prevLng = lng
        val speedOk = speedMps < 0f || speedMps >= moveSpeedMps
        // v6.0 P0-6: 5.4km/h 미만 서행도 누적 거리+연속 틱이면 이동으로 인정(정지 GPS 흔들림 0.5m/s 미만은 제외)
        val slowMoving = speedMps >= lowMoveSpeedMps && speedMps < moveSpeedMps
        if (slowMoving) slowMovingTicks++ else if (speedMps < lowMoveSpeedMps) slowMovingTicks = 0
        if (!speedOk) {
            if (slowMoving && slowMovingTicks >= slowMoveTicks &&
                (cumulativeM >= minMoveDistanceM || (routeStable && cumulativeM >= routeStableMinMoveM))
            ) {
                hasMoved = true
                return true
            }
            return false
        }
        if (cumulativeM >= minMoveDistanceM) {
            hasMoved = true
            return true
        }
        if (routeStable && cumulativeM >= routeStableMinMoveM) {
            hasMoved = true
            return true
        }
        return false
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

/**
 * v3.6 **출발 위치 정밀화 필터** — 내비를 시작한 순간의 고정밀 출발 좌표를 고른다.
 *
 *  - 정확도(accuracy)가 [maxAccuracyM] 보다 나쁜 fix(네트워크·실내 초기 점프)는 버린다.
 *  - 좋은 fix 가 [requiredGoodFixes] 번 **연속으로 수렴**(직전 fix 와의 이동이 속도·정확도에 비해 제자리 튐이 아님)해야
 *    출발 좌표로 인정한다.
 *  - 수렴 전에는 움직임 게이트·회전 음성을 열지 않아, 출발 직후 좌표가 튀어도 안내가 나가지 않는다.
 */
class DeparturePositionFilter(
    private val maxAccuracyM: Float = DEFAULT_MAX_ACCURACY_M,
    private val requiredGoodFixes: Int = DEFAULT_REQUIRED_FIXES
) {
    companion object {
        /** 출발 좌표로 인정하는 최소 정확도(m) */
        const val DEFAULT_MAX_ACCURACY_M = 25f
        /** 연속으로 수렴해야 하는 좋은 fix 수 */
        const val DEFAULT_REQUIRED_FIXES = 3
        /** 정확도를 모르는 fix(accuracy<=0)도 허용하되 수렴 판정은 그대로 한다. */
        const val UNKNOWN_ACCURACY = 0f
    }

    private var lastLat = 0.0
    private var lastLng = 0.0
    private var lastTimeMs = 0L
    private var goodCount = 0

    /** 수렴한 출발 좌표(아직이면 NaN) */
    var anchorLat: Double = Double.NaN
        private set
    var anchorLng: Double = Double.NaN
        private set
    var converged: Boolean = false
        private set
    /** 정확도 때문에 버린 fix 수(테스트·진단용) */
    var rejectedAccuracy: Int = 0
        private set

    fun reset() {
        lastLat = 0.0
        lastLng = 0.0
        lastTimeMs = 0L
        goodCount = 0
        anchorLat = Double.NaN
        anchorLng = Double.NaN
        converged = false
        rejectedAccuracy = 0
    }

    /**
     * fix 하나를 검사한다.
     * @return 이번 fix 가 좋은 출발 후보였으면 true, 정확도 나쁨·점프로 버렸으면 false.
     */
    fun onFix(sample: GpsSample): Boolean {
        if (!sample.lat.isFinite() || !sample.lng.isFinite()) return false
        if (sample.lat == 0.0 && sample.lng == 0.0) return false
        val acc = sample.accuracyM
        if (acc > 0f && acc > maxAccuracyM) {
            // 정확도 나쁜 초기·네트워크 좌표 — 버리고 연속 수렴도 끊는다.
            rejectedAccuracy++
            goodCount = 0
            return false
        }
        if (goodCount > 0 && lastTimeMs > 0L && sample.timeMs > lastTimeMs) {
            val dt = (sample.timeMs - lastTimeMs) / 1000.0
            val moved = haversineM(lastLat, lastLng, sample.lat, sample.lng)
            val allowed = maxOf(stepLimitM(sample, dt), (acc * 3f).toDouble() + 15.0)
            if (moved > allowed) {
                // 이전 후보와 너무 멀다 — 튀는 값으로 보고 새 수렴을 이 fix 부터 시작한다.
                goodCount = 1
                lastLat = sample.lat
                lastLng = sample.lng
                lastTimeMs = sample.timeMs
                return true
            }
        }
        goodCount++
        lastLat = sample.lat
        lastLng = sample.lng
        lastTimeMs = sample.timeMs
        if (goodCount >= requiredGoodFixes) {
            converged = true
            anchorLat = sample.lat
            anchorLng = sample.lng
        }
        return true
    }

    private fun stepLimitM(sample: GpsSample, dtSec: Double): Double {
        val speed = if (sample.speedMps > 0f) sample.speedMps.toDouble() else 40.0
        return maxOf(60.0, speed * dtSec * 2.5 + 20.0)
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

/**
 * v3.6 **출발 유턴(U-turn) 가드** — 출발 지점 반경(주차장·출차로)에서 속도가 낮고 방위가 불안정할 때
 * `유턴입니다.` 같은 첫 스텝 유턴 안내가 절대 나오지 않게 막는다.
 *
 *  - 출발 반경 [departureRadiusM] 안에서는 이동이 검증([departed])되기 전까지 모든 유턴 안내를 막는다.
 *  - 이동을 시작했더라도 출발 반경 안에서 속도 < [minSpeedMps] 이거나 방위가 불안정하면(최근 방위 변화가 큼) 막는다.
 *  - 첫 안내 지점이 유턴이고 출발점에서 [firstTurnRadiusM] 안이면 이동 전에는 특히 막는다.
 */
class DepartureUturnGuard(
    private val departureRadiusM: Double = DEFAULT_DEPARTURE_RADIUS_M,
    private val minSpeedMps: Float = 1.5f,
    private val stableDeltaDeg: Double = 30.0,
    private val stableFixesNeeded: Int = 3
) {
    companion object {
        /** 주차장·출발 구역으로 보는 출발점 반경(m) */
        const val DEFAULT_DEPARTURE_RADIUS_M = 60.0
    }

    private var lastHeadingDeg = Double.NaN
    private var stableCount = 0
    var bearingStable: Boolean = false
        private set

    fun reset() {
        lastHeadingDeg = Double.NaN
        stableCount = 0
        bearingStable = false
    }

    /** 진행 방위를 넣어 안정 여부를 갱신한다. 방위가 없으면 불안정으로 본다. */
    fun onHeading(headingDeg: Double?) {
        if (headingDeg == null || !headingDeg.isFinite()) {
            stableCount = 0
            bearingStable = false
            return
        }
        if (lastHeadingDeg.isFinite()) {
            val d = abs(normalizeDeg(headingDeg) - normalizeDeg(lastHeadingDeg))
            val delta = min(d, 360.0 - d)
            if (delta <= stableDeltaDeg) stableCount++ else stableCount = 0
        } else {
            stableCount = 1
        }
        lastHeadingDeg = headingDeg
        bearingStable = stableCount >= stableFixesNeeded
    }

    /**
     * 이 유턴 안내를 막아야 하는가.
     * @param isUturn 안내 방향이 유턴인지
     * @param distanceFromStartM 출발점에서 지금 위치까지 거리(m)
     * @param speedMps 지금 속도(m/s, 모르면 음수)
     * @param departed 실제 이동이 검증됐는지([GpsMovementGate.hasMoved])
     * @param bearingStable 방위가 안정적인지(기본은 [onHeading] 으로 갱신된 값)
     */
    fun shouldBlock(
        isUturn: Boolean,
        distanceFromStartM: Double,
        speedMps: Float,
        departed: Boolean,
        bearingStable: Boolean = this.bearingStable
    ): Boolean {
        if (!isUturn) return false
        if (!departed) return true
        if (distanceFromStartM <= departureRadiusM && (speedMps < minSpeedMps || !bearingStable)) return true
        return false
    }

    /** 방위가 두 값 사이에서 얼마나 흔들렸는지(도) — 테스트·진단용. */
    fun lastHeading(): Double = lastHeadingDeg

    private fun normalizeDeg(deg: Double): Double {
        var d = deg % 360.0
        if (d < 0.0) d += 360.0
        return d
    }
}

/**
 * v5.9 (6): **가속도·자이로 센서 퓨전 칼만 필터** — GPS 사이를 센서(전방 가속도·각속도)로 예측하고
 * GPS 측정(정확도 = 측정 분산)으로 보정해 위치·속도를 부드럽게 만든다.
 *
 * - 상태: 동쪽 x·북쪽 y 위치(m, 첫 GPS 기준)와 속도 vx·vy (4상태, 축별 2×2 공분산).
 * - 예측: 자이로 각속도로 속도 벡터를 회전, 전방 가속도를 진행 방향에 더하고 위치를 적분.
 * - 보정: GPS 좌표를 측정값으로 써서 칼만 이득(K = P/(P+R), R = accuracy²)으로 위치·속도를 보정.
 * - 정확도 나쁜 fix(accuracy > 30m)나 기지국·Wi-Fi(network) fix 는 보정에 쓰지 않는다.
 * - 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
class SensorFusionKalman {

    companion object {
        private const val METERS_PER_DEG_LAT = 111_320.0
        /** 이보다 나쁜 정확도(m)의 GPS 는 보정하지 않는다 — v6.0 P0-8: 필터·서비스와 같은 30m. */
        const val MAX_GPS_ACCURACY_M = 30f
        /** 속도가 이보다 작으면 진행 방향을 마지막 진행 방향(또는 GPS 방위)으로 본다. */
        const val MIN_HEADING_SPEED_MPS = 0.6
        /** 프로세스 잡음(가속도 오차) 분산 — 초당(m/s²)² */
        const val PROCESS_ACCEL_NOISE = 1.2
        const val PROCESS_VEL_NOISE = 0.08
        /** 센서 값이 비정상일 때 자른다. */
        const val MAX_ACCEL_MPS2 = 6.0
        const val MAX_YAW_RATE_RAD_S = 1.2
        /** v6.0 P0-7: 한 번의 예측 적분 상한(초) */
        const val MAX_PREDICT_DT_SEC = 2.0
    }

    private var initialized = false
    private var originLat = 0.0
    private var originLng = 0.0
    private var x = 0.0
    private var y = 0.0
    private var vx = 0.0
    private var vy = 0.0
    private var lastTimeMs = 0L
    private var accelForward = 0.0
    private var yawRateRadS = 0.0
    private var lastHeadingRad = 0.0
    private var hasHeading = false

    // 축별 공분산 2×2 (위치, 속도) — [0][0]=P00, [0][1]=P01, [1][0]=P10, [1][1]=P11
    private val pX = Array(2) { DoubleArray(2) }
    private val pY = Array(2) { DoubleArray(2) }

    val isInitialized: Boolean get() = initialized

    fun reset() {
        initialized = false
        originLat = 0.0
        originLng = 0.0
        x = 0.0; y = 0.0; vx = 0.0; vy = 0.0
        lastTimeMs = 0L
        accelForward = 0.0
        yawRateRadS = 0.0
        lastHeadingRad = 0.0
        hasHeading = false
        for (i in 0..1) for (j in 0..1) { pX[i][j] = 0.0; pY[i][j] = 0.0 }
    }

    /** 센서 이벤트(전방 가속도 m/s²·자이로 z축 각속도 rad/s) — 다음 GPS 까지 위치를 예측한다. */
    fun updateImu(
        accelForwardMps2: Float,
        yawRateRadPerSec: Float,
        nowMs: Long
    ) {
        if (!accelForwardMps2.isFinite() || !yawRateRadPerSec.isFinite()) return
        if (!initialized) return
        predictTo(nowMs)
        accelForward = accelForwardMps2.toDouble().coerceIn(-MAX_ACCEL_MPS2, MAX_ACCEL_MPS2)
        yawRateRadS = yawRateRadPerSec.toDouble().coerceIn(-MAX_YAW_RATE_RAD_S, MAX_YAW_RATE_RAD_S)
    }

    /**
     * GPS 측정으로 상태를 보정한다.
     * @return 보정된 (위도, 경도). 정확도가 나쁘거나 network 제공자면 예전 추정값(또는 GPS 원본)을 돌려준다.
     */
    fun updateGps(
        lat: Double,
        lng: Double,
        accuracyM: Float,
        speedMps: Float = -1f,
        bearingDeg: Float = 0f,
        hasBearing: Boolean = false,
        timeMs: Long = System.currentTimeMillis(),
        provider: String = ""
    ): DoubleArray {
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return doubleArrayOf(lat, lng)
        val badProvider = provider.contains("network", ignoreCase = true)
        val badAccuracy = accuracyM > 0f && accuracyM > MAX_GPS_ACCURACY_M
        // v6.2 S-17/G-05: 첫 초기화도 정확도 게이트를 통과해야 한다(80m 첫 fix 로 초기화하던 문제)
        if (badProvider || badAccuracy) {
            return doubleArrayOf(lat, lng)
        }
        if (!initialized) {
            originLat = lat
            originLng = lng
            x = 0.0; y = 0.0
            val sp = if (speedMps > 0f) speedMps.toDouble() else 0.0
            val br = if (hasBearing && bearingDeg.isFinite()) Math.toRadians(bearingDeg.toDouble()) else 0.0
            vx = Math.sin(br) * sp
            vy = Math.cos(br) * sp
            if (hasBearing) { lastHeadingRad = br; hasHeading = true }
            val r = (if (accuracyM > 0f) accuracyM.toDouble() else 5.0).coerceAtLeast(2.0)
            val rv = 4.0
            pX[0][0] = r * r; pX[0][1] = 0.0; pX[1][0] = 0.0; pX[1][1] = rv * rv
            pY[0][0] = r * r; pY[0][1] = 0.0; pY[1][0] = 0.0; pY[1][1] = rv * rv
            lastTimeMs = timeMs
            initialized = true
            return doubleArrayOf(lat, lng)
        }
        if (badProvider || badAccuracy) {
            // v6.0 P0-8: 나쁜 fix 에서 IMU 적분값(표류 위치)을 돌려주지 않는다 — 원시 좌표를 그대로 돌려 보류
            return doubleArrayOf(lat, lng)
        }
        predictTo(timeMs)
        val cosLat = Math.cos(Math.toRadians(originLat))
        val mx = (lng - originLng) * METERS_PER_DEG_LAT * cosLat
        val my = (lat - originLat) * METERS_PER_DEG_LAT
        val r = (if (accuracyM > 0f) accuracyM.toDouble() else 5.0).coerceAtLeast(2.0)
        val measVar = r * r
        // 위치 보정(칼만 이득)
        val ix = mx - x
        val sx = pX[0][0] + measVar
        if (sx > 1e-9) {
            val k0 = pX[0][0] / sx
            val k1 = pX[1][0] / sx
            x += k0 * ix
            vx += k1 * ix
            val p00 = pX[0][0]; val p01 = pX[0][1]; val p10 = pX[1][0]; val p11 = pX[1][1]
            pX[0][0] = (1.0 - k0) * p00
            pX[0][1] = (1.0 - k0) * p01
            pX[1][0] = p10 - k1 * p00
            pX[1][1] = p11 - k1 * p01
        }
        val iy = my - y
        val sy = pY[0][0] + measVar
        if (sy > 1e-9) {
            val k0 = pY[0][0] / sy
            val k1 = pY[1][0] / sy
            y += k0 * iy
            vy += k1 * iy
            val p00 = pY[0][0]; val p01 = pY[0][1]; val p10 = pY[1][0]; val p11 = pY[1][1]
            pY[0][0] = (1.0 - k0) * p00
            pY[0][1] = (1.0 - k0) * p01
            pY[1][0] = p10 - k1 * p00
            pY[1][1] = p11 - k1 * p01
        }
        // 속도·방위 측정은 약하게만 섞는다(센서 예측을 과도하게 덮지 않게).
        if (speedMps >= 0f && hasBearing && bearingDeg.isFinite()) {
            val br = Math.toRadians(bearingDeg.toDouble())
            val mvx = Math.sin(br) * speedMps
            val mvy = Math.cos(br) * speedMps
            vx = vx * 0.7 + mvx * 0.3
            vy = vy * 0.7 + mvy * 0.3
            lastHeadingRad = br
            hasHeading = true
        }
        return currentLatLng() ?: doubleArrayOf(lat, lng)
    }

    /** 지금까지의 퓨전 추정 위치(위도, 경도) — 초기화 전이면 null. */
    fun currentLatLng(): DoubleArray? {
        if (!initialized) return null
        val cosLat = Math.cos(Math.toRadians(originLat)).coerceAtLeast(1e-6)
        return doubleArrayOf(
            originLat + y / METERS_PER_DEG_LAT,
            originLng + x / (METERS_PER_DEG_LAT * cosLat)
        )
    }

    /** 테스트·진단용 — x, y, vx, vy. */
    fun debugState(): DoubleArray = doubleArrayOf(x, y, vx, vy)

    private fun predictTo(nowMs: Long) {
        if (!initialized) return
        if (lastTimeMs <= 0L) { lastTimeMs = nowMs; return }
        if (nowMs <= lastTimeMs) return
        // v6.0 P0-7: dt 상한은 2.0초 — 급증(시계 점프·오랜 공백)으로 위치가 한 번에 튀지 않게 보정한다
        val dt = ((nowMs - lastTimeMs) / 1000.0).coerceIn(0.0, MAX_PREDICT_DT_SEC)
        lastTimeMs = nowMs
        if (dt <= 0.0) return
        // 자이로 각속도로 속도 벡터 회전
        if (yawRateRadS != 0.0) {
            val dTh = yawRateRadS * dt
            val c = Math.cos(dTh); val s = Math.sin(dTh)
            val nvx = vx * c - vy * s
            val nvy = vx * s + vy * c
            vx = nvx; vy = nvy
        }
        // 진행 방향 — 속도가 있으면 진행 방향, 없으면 마지막/ GPS 방위
        val speed = kotlin.math.sqrt(vx * vx + vy * vy)
        val heading = if (speed >= MIN_HEADING_SPEED_MPS) Math.atan2(vx, vy)
            else if (hasHeading) lastHeadingRad else 0.0
        lastHeadingRad = heading
        val ax = accelForward * Math.sin(heading)
        val ay = accelForward * Math.cos(heading)
        // 위치 적분(등가감속 포함) 및 속도 적분
        x += vx * dt + 0.5 * ax * dt * dt
        y += vy * dt + 0.5 * ay * dt * dt
        vx += ax * dt
        vy += ay * dt
        // 공분산 예측 — F=[[1,dt],[0,1]], Q 로 외부 가속도 오차를 반영
        val qA = PROCESS_ACCEL_NOISE * PROCESS_ACCEL_NOISE
        val qV = PROCESS_VEL_NOISE * PROCESS_VEL_NOISE
        predictCov(pX, dt, qA, qV)
        predictCov(pY, dt, qA, qV)
    }

    private fun predictCov(p: Array<DoubleArray>, dt: Double, qA: Double, qV: Double) {
        val p00 = p[0][0]; val p01 = p[0][1]; val p10 = p[1][0]; val p11 = p[1][1]
        // F P F^T
        val n00 = p00 + dt * (p01 + p10) + dt * dt * p11
        val n01 = p01 + dt * p11
        val n10 = p10 + dt * p11
        val n11 = p11
        p[0][0] = n00 + qA * dt * dt * dt * dt / 4.0
        p[0][1] = n01 + qA * dt * dt * dt / 2.0
        p[1][0] = n10 + qA * dt * dt * dt / 2.0
        p[1][1] = n11 + qA * dt * dt + qV * dt
    }
}
