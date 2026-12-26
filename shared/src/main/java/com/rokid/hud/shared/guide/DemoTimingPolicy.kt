package com.rokid.hud.shared.guide

/**
 * v0.75 (v0.75-DEMO-REALSPEED-01): **자전거·도보·대중교통 모의주행 현실 속도·타이밍 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 사용자 요청(2026-12-25 09:24): *"모의주행 자전거,도보,대중교통 안내시에도 실제 주행속도에 맞게 현실속도에 맞게 진행할것
 * -그래야 모의주행하며 오류잡아낼수 있음."*
 *
 * 기존 모의주행은 경로 전체를 30초로 압축해 실제와 다른 속도로 지나가 오류를 놓쳤다.
 * v0.75 부터 **도보·자전거·대중교통은 1× 현실 속도(기본)** 로 진행한다.
 *
 * - 도보: 약 4.5 km/h (1.25 m/s) — `v0.74 DemoSpeedPolicy.WALK_KMH` 와 같은 값
 * - 자전거: 약 18 km/h (5.0 m/s) — 15~18 km/h 범위의 상단
 * - 버스: 주행 26 km/h + **정류장 정차 20초** + **신호 대기 12초/정류장** → 도심 평균 약 15~19 km/h
 * - 지하철·기차: 주행 36 km/h(기차 60 km/h) + **역 정차 30초/역**
 * - 차량 모의주행은 기존 압축 타임라인(30초)을 그대로 쓴다(실주행 기록 재생은 별도 [DriveReplayPolicy]).
 * - 배속은 옵션(기본 1× = [DEFAULT_SPEED_MULTIPLIER])으로만 두고, 필요할 때만 곱한다.
 */
object DemoTimingPolicy {

    /** 기본 배속 — 1× 현실 속도. */
    const val DEFAULT_SPEED_MULTIPLIER = 1f
    const val MIN_SPEED_MULTIPLIER = 0.25f
    const val MAX_SPEED_MULTIPLIER = 8f

    const val WALK_KMH = 4.5f
    const val BICYCLE_KMH = 18f
    const val BUS_KMH = 26f
    const val SUBWAY_KMH = 36f
    const val TRAIN_KMH = 60f

    /** 버스 정류장 정차(승하차) 시간(ms). */
    const val BUS_STOP_DWELL_MS = 20_000L
    /** 버스 정류장 사이 신호 대기 평균(ms). */
    const val BUS_SIGNAL_DWELL_MS = 12_000L
    /** 지하철·기차 역 정차 시간(ms). */
    const val SUBWAY_STATION_DWELL_MS = 30_000L

    /** 모의주행 구간 하나의 시간 계산 입력. */
    data class Leg(
        val distanceM: Double,
        val mode: String,
        /** 승차 구간의 `transitType` (BUS·SUBWAY·TRAIN 등) — 도보·자전거·차량은 빈 문자열. */
        val transitType: String = "",
        /** 지금 대중교통에 타고 있는 구간인가. */
        val riding: Boolean = false,
        /** 승차 구간의 정류장·역 수(하차 포함). 모르면 0 → 1로 센다. */
        val stopCount: Int = 0
    )

    /**
     * v0.78 (v0.78-WALK-DEMO-SIMPLE-TURN-01): **도보 모의주행은 빠른 이벤트 진행** — 더 이상 4.5km/h 1× 로 기다리지 않는다.
     * 발니님 요청(2026-12-25 16:39): `"기존껏 현실반영하니, 너무 느림"`.
     * 도보(및 대중교통의 도보 구간)는 핵심 지점마다 [WALK_DEMO_EVENT_MIN_MS]~[WALK_DEMO_EVENT_MAX_MS] 로
     * 짧고 빠르게 넘기고, 긴 직진 구간은 이벤트 시간 안에 압축한다.
     */
    const val WALK_DEMO_EVENT_MIN_MS = 1_500L
    const val WALK_DEMO_EVENT_MAX_MS = 2_500L
    /** 이벤트 기본 시간에 더하는 1m 당 시간(ms) — 100m 직진에서 +200ms, 500m 이상은 상한 2.5초. */
    const val WALK_DEMO_MS_PER_M = 2.0

    /** 이 이동 수단이 1× 현실 시간으로 진행되는가 — 자전거·대중교통 승차(도보는 빠른 이벤트 진행, v0.80 승차는 빠른 정류장 단위 진행). */
    fun usesRealTime(mode: String?): Boolean = when (mode?.trim()?.lowercase()) {
        "bicycle", "transit" -> true
        else -> false
    }

    // ── v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 대중교통 승차 모의주행은 **정류장/역 단위로 시원하게** ────────
    /**
     * 발니님 실기기 제보(2026-12-26 10:31): *"모의주행시 대중교통 버스가 속도가 느린건지 거의 안움직였어"*.
     *
     * 원인: 승차 구간이 정류장 단위로 쪼개진 **하위 구간마다 정차·신호 대기(20초+12초)를 노선 전체 정류장 수만큼**
     * 더해(예: 5정류장 → 8하위구간 × 160초 = 21분) 1× 현실 시간에선 버스가 멈춘 것처럼 보였다.
     *
     * v0.80: 이동 시간은 일반 버스·지하철 속도(26/36km/h) 기준을 유지하되 [TRANSIT_RIDE_DEMO_MULTIPLIER] 배속으로
     * 빠르게 진행하고, 하위 구간당 정차 시간은 [TRANSIT_STOP_DWELL_DEMO_BUS_MS]·[TRANSIT_STOP_DWELL_DEMO_SUBWAY_MS] 로 줄인다.
     * 하위 구간 하나의 시간은 [TRANSIT_RIDE_LEG_MIN_MS]~[TRANSIT_RIDE_LEG_MAX_MS] 로 제한해 다음 정류장/역마다
     * 짧고 분명하게 넘어간다.
     */
    // v0.81 (TRANSIT-DEMO-2X-FASTER-01): 발니님 요청(2026-12-26 12:08) "대중교통 모의주행시 안내 지금속도 2배 더 빠르게"
    //   → v0.80(4× 배속 · 하위 구간 1.2~4.5초 · 정차 0.9/0.7초)을 **2배 더 빠르게(8× 배속)**.
    const val TRANSIT_RIDE_DEMO_MULTIPLIER = 8f
    /** 승차 하위 구간 최소 시간(ms) — 너무 빨라 안내를 놓치지 않게 */
    const val TRANSIT_RIDE_LEG_MIN_MS = 600L
    /** 승차 하위 구간 최대 시간(ms) — 긴 구간도 2.25초 안에 넘어간다 */
    const val TRANSIT_RIDE_LEG_MAX_MS = 2_250L
    const val TRANSIT_STOP_DWELL_DEMO_BUS_MS = 450L
    const val TRANSIT_STOP_DWELL_DEMO_SUBWAY_MS = 350L

    /**
     * v0.80: 대중교통 승차 하위 구간 하나(정류장/역 1곳 단위)의 모의주행 시간(ms).
     * @param distanceM 이 하위 구간의 거리(m)
     * @param transitType `BUS`·`SUBWAY`·`TRAIN` 등
     * @param stopCount 이 하위 구간에 포함된 정차 수(기본 1 — 쪼개진 구간당 한 곳)
     */
    fun transitRideLegMs(
        distanceM: Double,
        transitType: String?,
        stopCount: Int = 1,
        multiplier: Float = DEFAULT_SPEED_MULTIPLIER
    ): Long {
        val cruise = cruiseKmh("transit", transitType, riding = true)
        val travel = travelMs(distanceM, cruise)
        val m = if (multiplier.isFinite() && multiplier > 0f) multiplier.coerceIn(MIN_SPEED_MULTIPLIER, MAX_SPEED_MULTIPLIER) else DEFAULT_SPEED_MULTIPLIER
        val speedup = (TRANSIT_RIDE_DEMO_MULTIPLIER * m).coerceAtLeast(1f)
        val moving = (travel / speedup).toLong().coerceIn(TRANSIT_RIDE_LEG_MIN_MS, TRANSIT_RIDE_LEG_MAX_MS)
        val stops = stopCount.coerceAtLeast(1)
        val dwellPerStop = if (isSubwayLike(transitType)) TRANSIT_STOP_DWELL_DEMO_SUBWAY_MS else TRANSIT_STOP_DWELL_DEMO_BUS_MS
        val dwell = (stops * dwellPerStop / m).toLong().coerceAtLeast(1L)
        return (moving + dwell).coerceAtLeast(1L)
    }

    /** v0.80: 승차 구간인가 — 대중교통 모드에서 타고 있는 중. */
    fun isTransitRide(mode: String?, riding: Boolean): Boolean =
        mode?.trim()?.lowercase() == "transit" && riding

    /** 도보 구간(도보 모드 전체 + 대중교통 도보 구간)이 빠른 이벤트 진행을 쓰는가. */
    fun usesBriskWalk(mode: String?, transitType: String = "", riding: Boolean = false): Boolean =
        when (mode?.trim()?.lowercase()) {
            "walking" -> true
            "transit" -> !riding
            else -> false
        }

    /** 도보 핵심 이벤트 하나의 시간(ms) — 1.5~2.5초, 긴 직진은 압축(상한). 배속 옵션은 곱한다. */
    fun briskWalkEventMs(distanceM: Double, multiplier: Float = DEFAULT_SPEED_MULTIPLIER): Long {
        val d = if (distanceM.isFinite() && distanceM > 0.0) distanceM else 0.0
        val base = (WALK_DEMO_EVENT_MIN_MS + d * WALK_DEMO_MS_PER_M).toLong()
            .coerceIn(WALK_DEMO_EVENT_MIN_MS, WALK_DEMO_EVENT_MAX_MS)
        return applyMultiplier(base, multiplier)
    }

    /**
     * v0.78: 모의주행 구간 시간 — 도보(및 대중교통 도보 구간)는 빠른 이벤트 진행,
     * 자전거·대중교통 승차는 기존 1× 현실 시간([legDurationMs]), 차량은 다른 압축 타임라인을 쓴다.
     */
    fun demoLegDurationMs(leg: Leg, multiplier: Float = DEFAULT_SPEED_MULTIPLIER): Long {
        if (usesBriskWalk(leg.mode, leg.transitType, leg.riding)) return briskWalkEventMs(leg.distanceM, multiplier)
        // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 승차 구간은 정류장/역 단위로 시원하게(4× · 하위 구간당 정차 1곳)
        if (isTransitRide(leg.mode, leg.riding)) return transitRideLegMs(leg.distanceM, leg.transitType, leg.stopCount, multiplier)
        return applyMultiplier(legDurationMs(leg), multiplier).coerceAtLeast(1L)
    }

    fun isSubwayLike(transitType: String?): Boolean {
        val t = transitType?.trim()?.lowercase().orEmpty()
        return t.contains("subway") || t.contains("metro") || t.contains("train") || t.contains("rail")
    }

    fun isTrainLike(transitType: String?): Boolean {
        val t = transitType?.trim()?.lowercase().orEmpty()
        return t == "train" || t.contains("ktx") || t.contains("rail") || t.contains("itx") || t.contains("srt")
    }

    /** 주행 중 순항 속도(km/h). 도보 4.5 · 자전거 18 · 버스 26 · 지하철 36 · 기차 60. */
    fun cruiseKmh(mode: String?, transitType: String? = "", riding: Boolean = false): Float {
        return when (mode?.trim()?.lowercase()) {
            "walking" -> WALK_KMH
            "bicycle" -> BICYCLE_KMH
            "transit" -> if (!riding) WALK_KMH else when {
                isTrainLike(transitType) -> TRAIN_KMH
                isSubwayLike(transitType) -> SUBWAY_KMH
                else -> BUS_KMH
            }
            else -> 0f
        }
    }

    fun kmhToMps(kmh: Float): Float = kmh / 3.6f

    /** 정차·대기 합계(ms) — 승차 구간에만 붙는다. */
    fun dwellMs(mode: String?, transitType: String?, riding: Boolean, stopCount: Int): Long {
        if (mode?.trim()?.lowercase() != "transit" || !riding) return 0L
        val n = stopCount.coerceAtLeast(1)
        return if (isSubwayLike(transitType)) {
            n * SUBWAY_STATION_DWELL_MS
        } else {
            n * (BUS_STOP_DWELL_MS + BUS_SIGNAL_DWELL_MS)
        }
    }

    /** 이동 시간(ms) = 거리 ÷ 순항 속도. 속도가 0 이면 0. */
    fun travelMs(distanceM: Double, cruiseKmh: Float): Long {
        if (!distanceM.isFinite() || distanceM <= 0.0) return 0L
        if (!cruiseKmh.isFinite() || cruiseKmh <= 0f) return 0L
        val mps = kmhToMps(cruiseKmh).toDouble()
        return ((distanceM / mps) * 1000.0).toLong().coerceAtLeast(1L)
    }

    /** 구간 하나의 시간(ms) — 이동 + 정차·신호. */
    fun legDurationMs(leg: Leg): Long {
        val cruise = cruiseKmh(leg.mode, leg.transitType, leg.riding)
        return travelMs(leg.distanceM, cruise) + dwellMs(leg.mode, leg.transitType, leg.riding, leg.stopCount)
    }

    /** 전체 구간 시간 합(ms). */
    fun totalMs(legs: List<Leg>): Long = legs.sumOf { legDurationMs(it) }

    /** 배속 곱 — 1× 기본, 옵션 배속만 허용 범위로 제한. */
    fun applyMultiplier(ms: Long, multiplier: Float = DEFAULT_SPEED_MULTIPLIER): Long {
        val m = if (multiplier.isFinite()) multiplier.coerceIn(MIN_SPEED_MULTIPLIER, MAX_SPEED_MULTIPLIER) else DEFAULT_SPEED_MULTIPLIER
        if (m <= 0f) return ms
        return (ms / m).toLong().coerceAtLeast(1L)
    }

    /** 사람이 읽는 배속 표기 — `1×` · `2×`. */
    fun multiplierLabel(multiplier: Float): String {
        val m = if (multiplier.isFinite()) multiplier.coerceIn(MIN_SPEED_MULTIPLIER, MAX_SPEED_MULTIPLIER) else DEFAULT_SPEED_MULTIPLIER
        return if (kotlin.math.abs(m - kotlin.math.round(m)) < 0.05f) "${kotlin.math.round(m).toInt()}×"
        else String.format(java.util.Locale.US, "%.1f×", m)
    }
}
