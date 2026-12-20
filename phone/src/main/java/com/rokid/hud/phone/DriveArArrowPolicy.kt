package com.rokid.hud.phone

import android.content.Context
import kotlin.math.abs

/**
 * v4.0: **차량 중앙 AR 안내** — 안경 3분할 HUD 중앙(y 180~330)에 띄우는 차량용 AR 화살표 정책.
 *
 * 사용자 요청(2026-12-18): *"차량 주행 중 안경 디스플레이 중앙에 직진 유지 시 앞으로 흐르는 3중 셰브론,
 * 차선 변경·회전 진입 시 목표 차로 방향으로 스르륵 미끄러지며 기울어지는 AR 차선변경 유도 화살표"*.
 *
 * - 차량 안내 중 · 설정 스위치 ON · 주차장/건물 내 아님 · 도착 아님일 때만 활성.
 * - 직진 유지·교차로 직진: 모드 `straight` (앞으로 흐르는 얇은 원근 5중 셰브론).
 * - 교차로 좌회전·우회전 진입(v4.1): [TURN_ENTRY_RANGE_M] 150m 안에서 모드 `turn_left` / `turn_right`,
 *   방향 `laneDir`(-1 왼쪽 · +1 오른쪽)과 회전 지점까지의 상대 각도(±180, +오른쪽)를 함께 보낸다.
 *   안경은 이 값으로 회전 곡선/각도에 맞춰 스르륵 휘어지는 셰브론을 그린다.
 * - 차선 변경(완만한 꺾임 `slight`·차선 유지 `keep`·합류 `merge`, 또는 `laneChangeDir`):
 *   모드 `lane_left` / `lane_right` — 목표 차로 쪽으로 미끄러지며 기울어지는 유도 화살표.
 */
object DriveArArrowPolicy {

    const val MODE_STRAIGHT = "straight"
    const val MODE_LANE_LEFT = "lane_left"
    const val MODE_LANE_RIGHT = "lane_right"
    /** v4.1: 교차로 좌회전·우회전 AR 셰브론(회전 곡선으로 휘어짐) */
    const val MODE_TURN_LEFT = "turn_left"
    const val MODE_TURN_RIGHT = "turn_right"

    /** 회전·차선 변경 진입으로 보고 유도 화살표를 띄우는 거리(m)
     *  v5.8 (5): 150m → **60m** — 150m 에서 너무 일찍 좌/우회전 화살표가 뜨던 문제를 줄인다.
     *  지도상 직진 구간에서는 직진 화살표를 유지하고, 교차로 임박 거리(60m) 안에서만 좌/우회전으로 전환한다. */
    const val TURN_ENTRY_RANGE_M = 60.0
    /** v5.8 (5): 교차로 임박 거리 별칭 — 좌·우회전·유턴 AR 전환 거리(m) */
    const val TURN_IMMINENT_RANGE_M = TURN_ENTRY_RANGE_M
    /** v5.8 (5): 완만한 꺾임·차선 유지·합류(`slight`/`keep`/`merge`) 차선변경 유도 화살표는 조금 더 일찍(120m) */
    const val LANE_CHANGE_ENTRY_RANGE_M = 120.0
    /** v5.8 (5): 3분할 우측 미니맵 진행 방향 화살표(▲) 첫 위치(m) — 비교 검증용 */
    const val MINI_MAP_ARROW_LOOKAHEAD_M = 70.0
    /** v5.8 (5): 미니맵 경로선이 이 각도 이상 꺾이면 회전 구간으로 본다 */
    const val MINI_MAP_BEND_THRESHOLD_DEG = 30.0
    /** v4.3: '필요할 때만 차량 AR 켜기' — 교차로 회전(좌·우회전·유턴)을 켜는 접근 거리(m) */
    const val TURN_ONLY_RANGE_M = 250.0

    /** 직진 셰브론을 띄우기 위한 최소 속도(km/h) — 정차·주차 중에는 띄우지 않는다(선택적 안전장치) */
    const val MIN_SPEED_KMH = 3.0

    /** 차량 AR 상태 한 벌. active=false 면 mode 는 빈 문자열, laneDir=0, 상대각=0. */
    data class Result(
        val active: Boolean = false,
        val mode: String = "",
        val laneDir: Int = 0,
        val relativeBearingDeg: Float = 0f
    ) {
        companion object {
            val INACTIVE = Result()
        }
    }

    /** 차량 AR 을 표시할 조건 — 차량 안내 중 · 스위치 ON · 주차장/건물 내 아님 · 도착 아님 · 위치 있음. */
    fun active(
        driving: Boolean,
        navigating: Boolean,
        switchOn: Boolean,
        indoorParking: Boolean,
        arrived: Boolean,
        hasFix: Boolean
    ): Boolean = driving && navigating && switchOn && !indoorParking && !arrived && hasFix

    /**
     * 안내 방향 표기 → 차선변경 방향. 왼쪽·유턴·회전교차로 = -1, 오른쪽 = +1, 직진·그 밖 = 0.
     * (한국 도로에서 유턴은 좌측 차로에서 돈다.)
     */
    fun laneDirForManeuver(maneuver: String): Int {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (m.isEmpty()) return 0
        if (m.contains("arrive") || m.contains("depart") || m.contains("start") ||
            m.contains("straight") || m.contains("continue")
        ) return 0
        return when {
            m.contains("uturn") || m.contains("u turn") || m.contains("roundabout") || m.contains("rotary") -> -1
            m.contains("left") -> -1
            m.contains("right") -> 1
            else -> 0
        }
    }

    /** v4.1: 차선 변경 계열 방향 표기인가 — 완만한 꺾임(slight)·차선 유지(keep)·합류(merge)·차선(lane). */
    fun isLaneChangeManeuver(maneuver: String): Boolean {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (m.isEmpty()) return false
        if (m.contains("arrive") || m.contains("depart") || m.contains("start") || m.contains("straight")) return false
        return m.contains("slight") || m.contains("keep") || m.contains("merge") || m.contains("lane")
    }

    /**
     * 방향 표기와 회전 지점까지 남은 거리(m)로 모드를 정한다.
     * v4.1:
     * - `laneChangeDir`(-1/+1)이 있으면 차선 변경 유도(`lane_left`/`lane_right`).
     * - 완만한 꺾임·차선 유지·합류가 [LANE_CHANGE_ENTRY_RANGE_M] 120m 안이면 `lane_left`/`lane_right`.
     * - 교차로 좌회전·우회전·유턴이 [TURN_ENTRY_RANGE_M] **60m** 안이면 `turn_left`/`turn_right` (v5.8: 150m→60m — 너무 이른 전환 방지).
     * - 그 밖(직진 유지·교차로 직진, 회전이 멀거나 이미 지남, 도착)은 `straight`.
     */
    fun modeFor(
        maneuver: String,
        distToTurnM: Double,
        laneChangeDir: Int = 0,
        /** v5.9 (1): 지금 주행 속도(km/h). 알면 속도 비례 탄력 거리([ElasticDisplayPolicy])를 쓴다. 모르면 기존 60/120m. */
        speedKmh: Double = Double.NaN
    ): String {
        if (laneChangeDir < 0) return MODE_LANE_LEFT
        if (laneChangeDir > 0) return MODE_LANE_RIGHT
        val dir = laneDirForManeuver(maneuver)
        if (dir == 0) return MODE_STRAIGHT
        if (!distToTurnM.isFinite() || distToTurnM < 0.0) return MODE_STRAIGHT
        val lane = isLaneChangeManeuver(maneuver)
        val range = if (speedKmh.isFinite() && speedKmh > 0.0) {
            if (lane) com.rokid.hud.shared.guide.ElasticDisplayPolicy.laneChangeRangeM(speedKmh)
            else com.rokid.hud.shared.guide.ElasticDisplayPolicy.turnRangeM(speedKmh)
        } else {
            if (lane) LANE_CHANGE_ENTRY_RANGE_M else TURN_ENTRY_RANGE_M
        }
        if (distToTurnM > range) return MODE_STRAIGHT
        return when {
            lane && dir < 0 -> MODE_LANE_LEFT
            lane && dir > 0 -> MODE_LANE_RIGHT
            dir < 0 -> MODE_TURN_LEFT
            else -> MODE_TURN_RIGHT
        }
    }

    /**
     * v5.8 (5) **비교용**: 3분할 우측 미니맵의 진행 방향 화살표(▲)처럼 경로선을 앞으로 따라가며
     * 다음 [lookaheadM] 안에서 경로 방위가 진행 방위에서 얼마나 꺾이는지(도, 양수=오른쪽) 최대값을 잰다.
     * - 경로선이 곧은 직진 구간이면 0 에 가깝다.
     * - 교차로가 가까워져 경로선이 꺾이는 지점이 앞 [lookaheadM] 안에 들어오면 그 각도가 나온다.
     * 이 값이 [MINI_MAP_BEND_THRESHOLD_DEG] 이상이면 미니맵 화살표 기준 연동은 회전으로 판정한다.
     * (실제 비교 결과 — [modeFor] 의 교차로 임박 거리 60m 기준을 채택. 근거는 V58FixesTest 참고.)
     */
    fun routeBendAheadDeg(
        waypoints: List<com.rokid.hud.shared.protocol.Waypoint>,
        lat: Double,
        lng: Double,
        headingDeg: Float,
        lookaheadM: Double = MINI_MAP_ARROW_LOOKAHEAD_M
    ): Float {
        if (waypoints.size < 2) return 0f
        // 현재 위치에서 가장 가까운 경로 선분 위에서부터 앞으로 lookaheadM 만큼 경로를 따라간다.
        var best = Double.MAX_VALUE
        var startIdx = 0
        var bestT = 0.0
        for (i in 0 until waypoints.size - 1) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            val d = pointToSegmentDistM(lat, lng, a.latitude, a.longitude, b.latitude, b.longitude)
            if (d < best) {
                best = d
                startIdx = i
                bestT = projectionT(lat, lng, a.latitude, a.longitude, b.latitude, b.longitude)
            }
        }
        var maxPositive = 0.0
        var maxNegative = 0.0
        var remain = lookaheadM
        var prevBearing = headingDeg
        var curSeg = startIdx
        while (curSeg < waypoints.size - 1 && remain > 0.0) {
            val a = waypoints[curSeg]
            val b = waypoints[curSeg + 1]
            val segLen = haversineM(a.latitude, a.longitude, b.latitude, b.longitude)
            val fromFrac = if (curSeg == startIdx) bestT else 0.0
            // 선분의 남은 길이
            val segRemain = segLen * (1.0 - fromFrac)
            if (segRemain <= 0.01) { curSeg++; continue }
            val segBearing = bearingDeg(a.latitude, a.longitude, b.latitude, b.longitude).toFloat()
            // 진행 방위(또는 직전 구간 방위) 대비 꺾임 각도(양수=오른쪽, 음수=왼쪽)
            val deflection = angleDeltaSigned(deg = segBearing.toDouble(), ref = prevBearing.toDouble())
            if (deflection > maxPositive) maxPositive = deflection
            if (deflection < maxNegative) maxNegative = deflection
            prevBearing = segBearing
            remain -= minOf(remain, segRemain)
            curSeg++
        }
        // 좌·우 중 더 크게 꺾인 쪽(절댓값 기준)을 돌려준다.
        return (if (kotlin.math.abs(maxNegative) > kotlin.math.abs(maxPositive)) maxNegative else maxPositive).toFloat()
    }

    /** v5.8 (5) **비교용**: 미니맵 진행 방향 화살표가 꺾임 각도([routeBendDeg], 양수=오른쪽)를 보일 때 회전 모드로 볼지. */
    fun modeForByMiniMapArrow(maneuver: String, routeBendDeg: Float, laneChangeDir: Int = 0): String {
        if (laneChangeDir < 0) return MODE_LANE_LEFT
        if (laneChangeDir > 0) return MODE_LANE_RIGHT
        val dir = laneDirForManeuver(maneuver)
        if (dir == 0) return MODE_STRAIGHT
        if (!routeBendDeg.isFinite() || kotlin.math.abs(routeBendDeg) < MINI_MAP_BEND_THRESHOLD_DEG) return MODE_STRAIGHT
        // 꺾이는 방향이 안내 방향과 반대면(오른쪽 경로인데 좌회전 안내 등) 직진으로 둔다.
        if (dir > 0 && routeBendDeg <= 0f) return MODE_STRAIGHT
        if (dir < 0 && routeBendDeg >= 0f) return MODE_STRAIGHT
        val lane = isLaneChangeManeuver(maneuver)
        return when {
            lane && dir < 0 -> MODE_LANE_LEFT
            lane && dir > 0 -> MODE_LANE_RIGHT
            dir < 0 -> MODE_TURN_LEFT
            else -> MODE_TURN_RIGHT
        }
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double =
        AheadGeometry.haversineM(lat1, lng1, lat2, lng2)

    private fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val north = (lat2 - lat1) * 110_540.0
        val east = (lng2 - lng1) * 111_320.0 * kotlin.math.cos(Math.toRadians((lat1 + lat2) / 2.0))
        if (north == 0.0 && east == 0.0) return 0.0
        var deg = Math.toDegrees(kotlin.math.atan2(east, north)) % 360.0
        if (deg < 0.0) deg += 360.0
        return deg
    }

    /** 부호 있는 방위차(-180..180, 양수=오른쪽). */
    private fun angleDeltaSigned(deg: Double, ref: Double): Double {
        var d = (deg - ref) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }

    private fun pointToSegmentDistM(lat: Double, lng: Double, aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val t = projectionT(lat, lng, aLat, aLng, bLat, bLng)
        val pLat = aLat + (bLat - aLat) * t
        val pLng = aLng + (bLng - aLng) * t
        return haversineM(lat, lng, pLat, pLng)
    }

    private fun projectionT(lat: Double, lng: Double, aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val cosLat = kotlin.math.cos(Math.toRadians(lat))
        val ax = (aLng - lng) * cosLat
        val ay = (aLat - lat)
        val bx = (bLng - lng) * cosLat
        val by = (bLat - lat)
        val dx = bx - ax
        val dy = by - ay
        val den = dx * dx + dy * dy
        if (den <= 1e-18) return 0.0
        return (-(ax * dx + ay * dy) / den).coerceIn(0.0, 1.0)
    }

    /** 모드 문자열 → 차선변경·회전 방향(-1/+1/0). */
    fun laneDirForMode(mode: String, fallbackLaneDir: Int = 0): Int = when (mode) {
        MODE_LANE_LEFT, MODE_TURN_LEFT -> -1
        MODE_LANE_RIGHT, MODE_TURN_RIGHT -> 1
        else -> fallbackLaneDir.coerceIn(-1, 1)
    }

    /** 목표 방위 − 진행 방위(-180~180도, 양수 = 오른쪽). [WalkArArrowPolicy] 와 같은 규칙. */
    fun relativeBearingDeg(targetBearingDeg: Float, headingDeg: Float): Float =
        WalkArArrowPolicy.relativeBearingDeg(targetBearingDeg, headingDeg)

    /**
     * 한 번에 계산한 차량 AR 상태.
     *
     * @param maneuver 다음 회전 방향 표기
     * @param distToTurnM 다음 회전 지점까지 남은 거리(m) — 모르면 -1
     * @param targetBearingDeg 회전 지점까지의 방위(도) — 모르면 0
     * @param headingDeg 지금 진행 방위(도)
     */
    fun compute(
        driving: Boolean,
        navigating: Boolean,
        switchOn: Boolean,
        indoorParking: Boolean,
        arrived: Boolean,
        hasFix: Boolean,
        maneuver: String,
        distToTurnM: Double,
        targetBearingDeg: Float,
        headingDeg: Float,
        speedKmh: Float = Float.MAX_VALUE,
        /** v4.1: 차선 변경 방향(-1 왼쪽 · 0 없음 · +1 오른쪽) — 있으면 차선변경 유도 모드 */
        laneChangeDir: Int = 0,
        /** v4.3: 필요할 때만 차량 AR 켜기 — ON 이면 회전·차선변경·IC/JC 진입 때만 활성 */
        turnOnly: Boolean = false,
        /** v4.3: 안내 문구 — 나들목/분기점/IC/JC/고속도로 진입 판정용 */
        instruction: String = "",
        /** v4.3: 고속도로·도시고속도로 진입 상태(`enter`/`caution`) — 있으면 필요 */
        highwayEntry: String = ""
    ): Result {
        if (!active(driving, navigating, switchOn, indoorParking, arrived, hasFix)) return Result.INACTIVE
        if (speedKmh.isFinite() && speedKmh < MIN_SPEED_KMH) return Result.INACTIVE
        if (turnOnly && !turnOnlyNeeded(maneuver, distToTurnM, laneChangeDir, instruction, highwayEntry)) {
            return Result.INACTIVE
        }
        val mode = modeFor(maneuver, distToTurnM, laneChangeDir, speedKmh.toDouble())
        val laneDir = laneDirForMode(mode)
        val rel = if (mode == MODE_STRAIGHT) 0f else relativeBearingDeg(targetBearingDeg, headingDeg)
        return Result(active = true, mode = mode, laneDir = laneDir, relativeBearingDeg = rel)
    }

    /**
     * v4.3: **필요할 때만 차량 AR 켜기** 판정 — 지금 차량 AR 이 필요한가.
     *  - 차선 변경 방향([laneChangeDir]) 또는 차선변경 모드이면 ON
     *  - 교차로 회전(좌·우회전·유턴·회전교차로) 방향 표기가 [TURN_ONLY_RANGE_M] 250m 안이면 ON
     *  - 나들목/분기점/IC/JC 진입([highwayEntry] 또는 안내 문구 토큰)이면 ON
     *  - 그 밖의 평상시 직진 구간은 OFF(숨김 — 눈 피로 감소)
     */
    fun turnOnlyNeeded(
        maneuver: String,
        distToTurnM: Double,
        laneChangeDir: Int = 0,
        instruction: String = "",
        highwayEntry: String = ""
    ): Boolean {
        if (laneChangeDir != 0) return true
        if (highwayEntry.isNotBlank()) return true
        if (isInterchangeInstruction(instruction)) return true
        if (!isTurnOrLaneChangeManeuver(maneuver)) return false
        if (!distToTurnM.isFinite() || distToTurnM < 0.0) return false
        return distToTurnM <= TURN_ONLY_RANGE_M
    }

    /** v4.3: 방향 표기가 회전·차선변경 계열인가(직진·도착·출발·시작은 아니다). */
    fun isTurnOrLaneChangeManeuver(maneuver: String): Boolean {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (m.isEmpty()) return false
        if (m.contains("arrive") || m.contains("depart") || m.contains("start") ||
            m.contains("straight") || m.contains("continue")
        ) return false
        return m.contains("left") || m.contains("right") || m.contains("uturn") || m.contains("u turn") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("slight") ||
            m.contains("keep") || m.contains("merge") || m.contains("lane") ||
            m.contains("ramp") || m.contains("fork")
    }

    /** v4.3: 안내 문구가 나들목·분기점·IC/JC·고속도로 진입을 가리키는가. */
    fun isInterchangeInstruction(instruction: String): Boolean {
        val t = instruction.trim()
        if (t.isEmpty()) return false
        if (t.contains("나들목") || t.contains("분기점") || t.contains("고속도로 진입") ||
            t.contains("고속도로 입구") || t.contains("도시고속도로 입구") || t.contains("고속도로로 진입")
        ) return true
        val tokens = t.split(' ', '(', ')', '·', ',', '/', '→')
        return tokens.any { it == "IC" || it == "JC" || it.endsWith("IC") || it.endsWith("JC") }
    }

    /** 회전 지점이 아직 먼 직진 유지 — 차선변경·회전 유도 없이 직진 셰브론만. */
    fun isStraight(mode: String): Boolean =
        mode != MODE_LANE_LEFT && mode != MODE_LANE_RIGHT && mode != MODE_TURN_LEFT && mode != MODE_TURN_RIGHT

    /** v4.1: 교차로 좌회전·우회전 셰브론 모드인가. */
    fun isTurn(mode: String): Boolean = mode == MODE_TURN_LEFT || mode == MODE_TURN_RIGHT

    /** 좌우 판정(±15° 안이면 0). */
    fun side(relativeBearingDeg: Float, toleranceDeg: Float = 15f): Int = when {
        !relativeBearingDeg.isFinite() || abs(relativeBearingDeg) <= toleranceDeg -> 0
        relativeBearingDeg > 0f -> 1
        else -> -1
    }
}

/**
 * v4.0: `차량 중앙 AR 안내` 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장한다.
 * 기본값은 **ON**.
 */
object DriveArArrowSetting {
    const val KEY_DRIVE_AR_ARROW = "drive_ar_arrow"
    const val DEFAULT_ON = true

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_DRIVE_AR_ARROW, null)?.trim()?.lowercase()
        return when (raw) {
            null, "" -> DEFAULT_ON
            "false", "0", "off", "no" -> false
            else -> true
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_DRIVE_AR_ARROW, if (on) "true" else "false")
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) = save(SecurePrefsFactory.getOrCreate(context), on)
}
