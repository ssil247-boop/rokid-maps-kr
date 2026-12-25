package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v0.75 (v0.75-DEMO-REPLAY-01): **실주행 기록 기반 모의주행 재현 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 사용자 요청(2026-12-25 09:20): *"모의주행시 실제주행하며 기록된 속도 등에 맞춰 실제 안경앱에서 보여주는것을
 * 그대로 모의주행시에도 보여줄것 (예) 계양경찰서, 루원시티 대성베르힐 2차 집과 회사로 저장된곳으로
 * 그동안 내비를 이용 지나온길임."*
 *
 * - 실제 주행 중 로컬에 저장한 **주행 기록**(시각·좌표·속도·방위각·도로명)이 있는 경로에서 모의주행을 실행하면,
 *   기록된 **속도·타이밍 그대로** 같은 경로선 위를 재생한다.
 * - 기록이 없는 경로는 기존 `DemoSpeedPolicy` 적정 속도 모의주행으로 자동 폴백한다.
 * - 기록은 경로선(waypoints)에 투영해 경로 진행거리(m)↔시각(ms) 타임라인으로 바꾼다.
 */
data class DriveSample(
    /** 주행 시작(0ms)부터 경과한 시각(ms). */
    val tMs: Long,
    val lat: Double,
    val lng: Double,
    /** 그 시점 GPS 속도(km/h). 모르면 -1. */
    val speedKmh: Float = -1f,
    val bearingDeg: Float = Float.NaN,
    val roadName: String = ""
)

/** 실주행 한 번의 기록. */
data class DriveRecording(
    val id: String,
    /** 표시 이름 — 예: `계양경찰서 → 루원시티 대성베르힐 2차`. */
    val label: String = "",
    val startLat: Double,
    val startLng: Double,
    val endLat: Double,
    val endLng: Double,
    val samples: List<DriveSample>,
    val recordedAtMs: Long = 0L,
    val mode: String = "driving"
) {
    val durationMs: Long get() = samples.lastOrNull()?.tMs ?: 0L
    val isValid: Boolean get() = samples.size >= DriveReplayPolicy.MIN_SAMPLES && durationMs >= DriveReplayPolicy.MIN_DURATION_MS
}

/** 경로선 위 한 점의 재생 정보. */
data class ReplayPoint(
    val tMs: Long,
    /** 경로 시작부터 진행 거리(m). */
    val progressM: Double,
    val speedKmh: Float,
    val bearingDeg: Float
)

/** 기록 → 경로선 타임라인. */
data class ReplayTimeline(
    val routeLengthM: Double,
    val durationMs: Long,
    val points: List<ReplayPoint>
) {
    fun progressAt(tMs: Long): Double {
        if (points.isEmpty()) return 0.0
        if (tMs <= points.first().tMs) return points.first().progressM
        if (tMs >= points.last().tMs) return points.last().progressM
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            if (tMs <= b.tMs) {
                val span = (b.tMs - a.tMs).coerceAtLeast(1L)
                val f = ((tMs - a.tMs).toDouble() / span.toDouble()).coerceIn(0.0, 1.0)
                return a.progressM + (b.progressM - a.progressM) * f
            }
        }
        return points.last().progressM
    }

    fun speedAt(tMs: Long): Float {
        if (points.isEmpty()) return 0f
        if (tMs <= points.first().tMs) return points.first().speedKmh
        if (tMs >= points.last().tMs) return points.last().speedKmh
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            if (tMs <= b.tMs) {
                val span = (b.tMs - a.tMs).coerceAtLeast(1L)
                val f = ((tMs - a.tMs).toDouble() / span.toDouble()).coerceIn(0.0, 1.0)
                return (a.speedKmh + (b.speedKmh - a.speedKmh) * f).toFloat()
            }
        }
        return points.last().speedKmh
    }

    /** 진행 거리(progressM)에 도달하는 시각(ms) — 구간 시간 배분용. 선형 보간. */
    fun elapsedAtProgress(progressM: Double): Long {
        if (points.isEmpty()) return 0L
        if (progressM <= points.first().progressM) return points.first().tMs
        if (progressM >= points.last().progressM) return points.last().tMs
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            if (progressM <= b.progressM) {
                val span = b.progressM - a.progressM
                if (abs(span) < 1e-6) return b.tMs
                val f = ((progressM - a.progressM) / span).coerceIn(0.0, 1.0)
                return a.tMs + ((b.tMs - a.tMs) * f).toLong()
            }
        }
        return points.last().tMs
    }
}

object DriveReplayPolicy {

    /** 기록으로 인정하는 최소 표본 수. */
    const val MIN_SAMPLES = 3
    /** 기록으로 인정하는 최소 주행 시간(ms). */
    const val MIN_DURATION_MS = 3_000L
    /** 출발지 일치 허용 거리(m). */
    const val MATCH_START_M = 300.0
    /** 도착지 일치 허용 거리(m). */
    const val MATCH_END_M = 300.0
    /** 표본이 경로선 위에 있다고 보는 거리(m). */
    const val MATCH_SAMPLE_M = 80.0
    /** 이 점수 이상이면 그 기록을 재생한다. */
    const val MATCH_THRESHOLD = 0.55

    private const val EARTH_R = 6371000.0

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        if (!lat1.isFinite() || !lng1.isFinite() || !lat2.isFinite() || !lng2.isFinite()) return Double.MAX_VALUE
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return EARTH_R * 2 * atan2(sqrt(a), sqrt((1 - a).coerceAtLeast(0.0)))
    }

    private fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val north = (lat2 - lat1) * 111_320.0
        val east = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        if (abs(north) < 1e-9 && abs(east) < 1e-9) return Float.NaN
        var b = Math.toDegrees(atan2(east, north)).toFloat()
        if (b < 0f) b += 360f
        return b
    }

    /** 경로선의 누적 거리표 — 각 점까지의 진행 거리(m). */
    private fun cumulative(waypoints: List<Waypoint>): DoubleArray {
        val out = DoubleArray(waypoints.size)
        for (i in 1 until waypoints.size) {
            out[i] = out[i - 1] + distanceM(
                waypoints[i - 1].latitude, waypoints[i - 1].longitude,
                waypoints[i].latitude, waypoints[i].longitude
            )
        }
        return out
    }

    /**
     * 좌표를 경로선에 투영 — 가장 가까운 구간의 선분 위 점.
     * @return (경로 진행 거리 m, 경로선까지 거리 m). 경로가 비면 (-1, MAX).
     */
    fun projectOnRoute(lat: Double, lng: Double, waypoints: List<Waypoint>, cum: DoubleArray = cumulative(waypoints)): Pair<Double, Double> {
        if (waypoints.size < 2) return -1.0 to Double.MAX_VALUE
        var bestProg = -1.0
        var bestOff = Double.MAX_VALUE
        val cosLat = cos(Math.toRadians(lat))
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
            val t = if (len2 > 1e-9) ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val px = ax + dx * t
            val py = ay + dy * t
            val off = hypot(px, py)
            if (off < bestOff) {
                bestOff = off
                bestProg = cum[i] + (cum[i + 1] - cum[i]) * t
            }
        }
        return bestProg to bestOff
    }

    /**
     * 기록이 이 경로와 같은 길인지 점수(0..1).
     *  - 출발지 근접(0.2) + 도착지 근접(0.2) + 기록 표본이 경로선 위(80m 안)인 비율(0.6)
     */
    fun matchScore(
        rec: DriveRecording,
        waypoints: List<Waypoint>,
        startLat: Double = waypoints.firstOrNull()?.latitude ?: Double.NaN,
        startLng: Double = waypoints.firstOrNull()?.longitude ?: Double.NaN,
        endLat: Double = waypoints.lastOrNull()?.latitude ?: Double.NaN,
        endLng: Double = waypoints.lastOrNull()?.longitude ?: Double.NaN
    ): Double {
        if (!rec.isValid || waypoints.size < 2) return 0.0
        val cum = cumulative(waypoints)
        val startScore = if (distanceM(rec.startLat, rec.startLng, startLat, startLng) <= MATCH_START_M) 0.2 else 0.0
        val endScore = if (distanceM(rec.endLat, rec.endLng, endLat, endLng) <= MATCH_END_M) 0.2 else 0.0
        // 표본은 최대 30개만 균등 샘플링해 계산 비용을 묶는다
        val step = (rec.samples.size / 30).coerceAtLeast(1)
        var on = 0
        var total = 0
        for (i in rec.samples.indices step step) {
            val s = rec.samples[i]
            val (_, off) = projectOnRoute(s.lat, s.lng, waypoints, cum)
            if (off <= MATCH_SAMPLE_M) on++
            total++
        }
        val routeScore = if (total == 0) 0.0 else on.toDouble() / total.toDouble()
        return startScore + endScore + 0.6 * routeScore
    }

    /** 기록 중 이 경로에 맞는 것 하나를 고른다(점수 최고, 문턱 이상). 없으면 null → 폴백. */
    fun choose(
        recordings: List<DriveRecording>,
        waypoints: List<Waypoint>,
        startLat: Double = waypoints.firstOrNull()?.latitude ?: Double.NaN,
        startLng: Double = waypoints.firstOrNull()?.longitude ?: Double.NaN,
        endLat: Double = waypoints.lastOrNull()?.latitude ?: Double.NaN,
        endLng: Double = waypoints.lastOrNull()?.longitude ?: Double.NaN
    ): DriveRecording? {
        var best: DriveRecording? = null
        var bestScore = MATCH_THRESHOLD
        for (r in recordings) {
            val s = matchScore(r, waypoints, startLat, startLng, endLat, endLng)
            if (s >= bestScore) {
                bestScore = s
                best = r
            }
        }
        return best
    }

    /** 기록 → 경로선 타임라인. 표본이 경로선을 따라가야 한다. */
    fun buildTimeline(rec: DriveRecording, waypoints: List<Waypoint>): ReplayTimeline? {
        if (rec.samples.size < MIN_SAMPLES || waypoints.size < 2) return null
        val cum = cumulative(waypoints)
        val total = cum.lastOrNull() ?: return null
        if (total <= 0.0) return null
        val t0 = rec.samples.first().tMs
        val points = ArrayList<ReplayPoint>(rec.samples.size)
        var lastProg = -1.0
        for (i in rec.samples.indices) {
            val s = rec.samples[i]
            val (rawProg, off) = projectOnRoute(s.lat, s.lng, waypoints, cum)
            // 경로선에서 너무 벗어난 표본(터널·GPS 튀김)은 진행 거리를 직전 값으로 유지한다
            var prog = if (off <= MATCH_SAMPLE_M && rawProg >= 0.0) rawProg else if (lastProg >= 0.0) lastProg else 0.0
            if (prog < lastProg) prog = lastProg
            lastProg = prog
            val speed = if (s.speedKmh.isFinite() && s.speedKmh >= 0f) s.speedKmh else {
                if (i == 0) 0f else {
                    val p = rec.samples[i - 1]
                    val dtSec = (s.tMs - p.tMs).coerceAtLeast(1L) / 1000.0
                    (distanceM(p.lat, p.lng, s.lat, s.lng) / dtSec * 3.6).toFloat()
                }
            }
            val bearing = if (s.bearingDeg.isFinite()) s.bearingDeg else Float.NaN
            points.add(ReplayPoint(s.tMs - t0, prog, speed, bearing))
        }
        if (points.size < MIN_SAMPLES) return null
        return ReplayTimeline(total, points.last().tMs, points)
    }
}
