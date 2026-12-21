package com.rokid.hud.phone

/**
 * 구간단속(과속단속구간) 구간 안에서 **평균 속도**를 계산한다 (v2.22).
 *
 * 경찰청 표준데이터의 구간단속 시점(시작)을 지나는 순간 [start] 로 구간을 열고, 이후 위치가 들어올 때마다
 * [update] 로 종점까지 남은 거리와 평균 속도를 돌려준다. 평균 속도는 시점에서 지금까지 이동한 거리 ÷ 경과 시간이다.
 *
 * 주의: 이동 거리는 시점 좌표에서 현재 좌표까지의 **직선거리**로 잰다(경로 궤적을 저장하지 않는다).
 * 구간이 곧은 고속도로·국도에서는 오차가 1~3% 수준이지만, 크게 휘는 구간에서는 실제보다 짧게 잡혀
 * 평균 속도가 낮게 나올 수 있다. 그래서 HUD 에는 "평균(구간)" 으로 표시하고, 안내 문구도 단정하지 않는다.
 */
class SectionSpeedTracker {

    /** 구간 추적 결과. [remainingM] 은 종점까지 남은 거리(m), [avgKmh] 는 평균 속도(계산 전이면 -1). */
    data class Progress(val remainingM: Int, val avgKmh: Float, val travelledM: Double, val elapsedSec: Double)

    private var active = false
    private var limitKmh = -1
    private var lengthM = 0.0
    private var startLat = 0.0
    private var startLng = 0.0
    private var startMs = 0L
    private var maxTravelledM = 0.0

    /** 구간 안인지. */
    val isActive: Boolean get() = active
    /** 구간 제한속도(모르면 -1). */
    val sectionLimitKmh: Int get() = limitKmh
    /** 구간 길이(m). */
    val sectionLengthM: Double get() = lengthM
    /** 시점 좌표 — 기존 코드가 쓰는 값과 같게 유지한다. */
    val startLatitude: Double get() = startLat
    val startLongitude: Double get() = startLng

    /**
     * 구간 시점을 지났을 때 추적을 시작한다.
     * @param lengthM 표준데이터 구간 길이(m). 0 이면 추적하지 않는다.
     */
    fun start(lat: Double, lng: Double, lengthM: Int, limitKmh: Int, nowMs: Long) {
        if (lengthM <= 0) return
        active = true
        this.lengthM = lengthM.toDouble()
        this.limitKmh = limitKmh
        this.startLat = lat
        this.startLng = lng
        this.startMs = nowMs
        this.maxTravelledM = 0.0
    }

    /**
     * 위치가 들어올 때마다 남은 거리·평균 속도를 갱신한다.
     * 종점을 250m 넘게 지나거나, 구간 길이에 비해 너무 오래 걸리면(정체·우회) 구간 추적을 끝낸다.
     * v6.2 S-11: [pathTravelledM] (경로 진행거리 차이)을 함께 받으면 직선거리 대신 큰 값을 쓴다 —
     *             90° 곡선 구간단속에서 평균 속도가 -10% 과소 계산되던 문제 수정.
     * @return 구간 안이면 [Progress], 구간을 벗어났으면 null.
     */
    fun update(lat: Double, lng: Double, nowMs: Long, pathTravelledM: Double = Double.NaN): Progress? {
        if (!active) return null
        val straight = AheadGeometry.haversineM(startLat, startLng, lat, lng)
        val travelled = if (pathTravelledM.isFinite() && pathTravelledM >= straight) pathTravelledM else straight
        if (travelled > maxTravelledM) maxTravelledM = travelled
        val elapsedMs = (nowMs - startMs).coerceAtLeast(0L)
        val remaining = lengthM - travelled
        // 18km/h(5m/s)로 달려도 구간을 벗어날 수 있는 시간의 3배를 넘기면 추적을 끝낸다(정체·우회).
        val timeLimitMs = maxOf(120_000L, ((lengthM / 5.0) * 3000.0).toLong())
        if (lengthM <= 0.0 || remaining < -250.0 || elapsedMs > timeLimitMs) {
            clear()
            return null
        }
        return Progress(
            remainingM = remaining.coerceAtLeast(0.0).toInt(),
            avgKmh = averageKmh(travelled, elapsedMs),
            travelledM = travelled,
            elapsedSec = elapsedMs / 1000.0
        )
    }

    fun clear() {
        active = false
        limitKmh = -1
        lengthM = 0.0
        startLat = 0.0
        startLng = 0.0
        startMs = 0L
        maxTravelledM = 0.0
    }

    companion object {
        /** 평균 속도를 신뢰할 수 있는 최소 이동 거리(m) — 정지 중 GPS 흔들림으로 0으로 나누는 것을 막는다. */
        const val MIN_TRAVEL_M = 30.0
        /** 평균 속도를 신뢰할 수 있는 최소 경과 시간(ms). */
        const val MIN_ELAPSED_MS = 5_000L
        /** 표시 상한(km/h) — 비현실적인 값은 잘라 낸다. */
        const val MAX_AVG_KMH = 200f

        /**
         * 평균 속도(km/h) = 이동 거리 ÷ 경과 시간 × 3.6.
         * 이동 30m·경과 5초가 안 되면 아직 믿을 수 없으므로 -1(계산 전)을 돌려준다.
         */
        fun averageKmh(travelledM: Double, elapsedMs: Long): Float {
            if (travelledM < MIN_TRAVEL_M || elapsedMs < MIN_ELAPSED_MS) return -1f
            val kmh = (travelledM / (elapsedMs / 1000.0)) * 3.6
            if (!kmh.isFinite() || kmh < 0) return -1f
            return kmh.coerceAtMost(MAX_AVG_KMH.toDouble()).toFloat()
        }
    }
}
