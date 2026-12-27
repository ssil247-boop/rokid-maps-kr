package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.abs

/**
 * v0.76 (MYCAR-ARROW-HEADING-01): **지도 내 내 차 화살표 — 길안내 진행 방향·차선 위치에 맞춰 회전·이동**.
 *
 * 발니님 요청(2026-12-25): `"하단3분할 모드 등 지도내에서 내차표시 화살표는 길안내방향 차선세 맞게 화살표모양 움질일것"`.
 *
 * 지금까지는 지도가 진행 방위로 돌고 화살표가 늘 화면 위(0°)에 고정돼 있어, 차선을 바꾸거나 회전에
 * 접근해도 길안내 방향·차선 위치가 화살표에 드러나지 않았다. 이 정책은
 *  1) **진행 방향** — 경로 접선(길안내 방향)을 기준으로 지도 회전각에서 되돌린 각도(헤딩 오프셋)를 계산하고,
 *  2) **차선 위치** — 공개 차선 코드(`L,R,S,…`)에서 이번 회전에 쓸 권장 차선의 좌우 위치를 픽셀 이동량으로 바꾸며,
 *  3) **저속 정차** — 정지·저속일 때 방위 노이즈로 화살표가 떨지 않게 직전 방향을 유지하고,
 *  4) **각도 보간** — 짧은 쪽 호를 따라 시간상수 기반으로 부드럽게 돈다.
 *
 * 안드로이드에 의존하지 않는 순수 함수라 JVM 단위 테스트로 검증한다.
 */
object MyCarArrowPolicy {

    /** 이보다 느리면 정차로 보고 직전 방향을 유지한다(m/s). */
    const val STOP_SPEED_MPS = 0.8
    /** 화살표 회전 평활 시간상수(ms). */
    const val TURN_TAU_MS = 140.0
    /** 이보다 작은 방향 오차는 흔들림으로 보고 위쪽(0°)으로 둔다(도). */
    const val DEADBAND_DEG = 2.5
    /** 화살표가 한 번에 꺾을 수 있는 최대 각도(도). */
    const val MAX_ANGLE_DEG = 165.0
    /** 차선 위치에 따른 좌우 최대 이동(px, 480 기준 미니맵) */
    const val LANE_SHIFT_MAX_PX = 5.5f
    /** 회전 지점에 이보다 가까우면 차선 이동을 줄여 경로선(회전점)에서 벗어나 보이지 않게 한다(m). */
    const val LANE_SHIFT_FADE_M = 12.0

    /**
     * 화살표가 가리킬 진행 방위(도)를 고른다.
     *  - 경로 접선(길안내 진행 방향)이 있으면 그것을 우선한다 — 지도·경로선과 어긋나지 않는다.
     *  - 정지·저속(0 ≤ speed < STOP_SPEED)이면 직전 방향을 유지한다(GPS 방위 노이즈 억제).
     *  - 그 밖에는 GPS 진행 방위를 쓴다.
     */
    fun travelHeadingDeg(
        routeTangentDeg: Double?,
        gpsBearingDeg: Double,
        speedMps: Float,
        previousHeadingDeg: Double
    ): Double {
        if (speedMps >= 0f && speedMps < STOP_SPEED_MPS && previousHeadingDeg.isFinite()) {
            return HeadingUpPolicy.normalizeDeg(previousHeadingDeg)
        }
        if (routeTangentDeg != null && routeTangentDeg.isFinite()) {
            return HeadingUpPolicy.normalizeDeg(routeTangentDeg)
        }
        if (gpsBearingDeg.isFinite() && gpsBearingDeg >= 0.0) return HeadingUpPolicy.normalizeDeg(gpsBearingDeg)
        return if (previousHeadingDeg.isFinite()) HeadingUpPolicy.normalizeDeg(previousHeadingDeg) else 0.0
    }

    /**
     * 화면에 그릴 화살표 회전각(도, 0=위, −왼쪽, +오른쪽) — 지도 회전각에서 진행 방위를 뺀 **짧은 쪽 호**.
     * [prevAngleDeg] 에서 [dtMs] 시간만큼 지수 평활하고, 작은 흔들림은 0° 로 둔다.
     */
    fun arrowAngleDeg(
        mapBearingDeg: Double,
        travelHeadingDeg: Double,
        prevAngleDeg: Double = 0.0,
        dtMs: Long = 16L
    ): Double {
        var target = HeadingUpPolicy.signedDeltaDeg(mapBearingDeg, travelHeadingDeg)
        if (!target.isFinite()) target = 0.0
        if (abs(target) > MAX_ANGLE_DEG) target = if (target > 0) MAX_ANGLE_DEG else -MAX_ANGLE_DEG
        val prev = if (prevAngleDeg.isFinite()) prevAngleDeg else 0.0
        val smoothed = if (dtMs > 0L) {
            HeadingUpPolicy.smoothBearingDegDt(prev, target, dtMs, TURN_TAU_MS)
                .let { if (it > 180.0) it - 360.0 else it }
        } else target
        return if (abs(smoothed) < DEADBAND_DEG) 0.0 else smoothed
    }

    /**
     * 이번 회전에 쓸 권장 차선의 좌우 위치(px) — 음수 왼쪽, 양수 오른쪽.
     *
     * 공개 차선 코드([laneTurns], 예: `S,S,R` · `L,L,-,-`)가 없거나 방향이 맞지 않으면 0(가운데).
     * 같은 방향의 차선이 여러 개면 그 평균 위치를 쓴다. 추측으로 차선을 만들지 않는다.
     */
    fun laneShiftPx(
        laneTurns: String?,
        maneuver: String?,
        maxShiftPx: Float = LANE_SHIFT_MAX_PX,
        scale: Float = 1f
    ): Float {
        val raw = laneTurns?.trim().orEmpty()
        if (raw.isEmpty()) return 0f
        val cells = raw.split(",").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        if (cells.size < 2) return 0f
        val want = when (maneuverSignal(maneuver)) {
            -1 -> 'L'
            1 -> 'R'
            2 -> 'U'
            3 -> 'S'
            else -> return 0f
        }
        val usable = cells.indices.filter { i ->
            val c = cells[i].filter { it in "LSRU" }
            c.isNotEmpty() && c.any { ch -> if (want == 'U') ch == 'U' else ch == want }
        }
        if (usable.isEmpty()) return 0f
        val center = usable.average() // 0-based
        val half = (cells.size - 1) / 2.0
        val normalized = if (half <= 0.0) 0.0 else (center - half) / half // −1..+1
        val shift = (normalized * maxShiftPx * scale).toFloat()
        return if (abs(shift) < 0.35f) 0f else shift
    }

    /** 방향 표기 → 차선 문자 신호: 좌 −1, 우 +1, 유턴 2, 직진 3, 그 밖 0. */
    fun maneuverSignal(maneuver: String?): Int {
        val m = maneuver?.trim()?.lowercase()?.replace('-', ' ')?.replace('_', ' ') ?: return 0
        if (m.isEmpty()) return 0
        if (m.contains("uturn") || m.contains("u turn")) return 2
        if (m.contains("left") || m.contains("좌회전")) return -1
        if (m.contains("right") || m.contains("우회전")) return 1
        if (m.contains("straight") || m.contains("직진")) return 3
        return 0
    }

    /** 회전 지점에 가까울수록 차선 이동을 줄인다 — 경로선·회전 마커 위에서 화살표가 벗어나지 않게. */
    fun fadeByTurnDistance(shiftPx: Float, distToTurnM: Double): Float {
        if (shiftPx == 0f) return 0f
        if (!distToTurnM.isFinite() || distToTurnM < 0.0) return shiftPx
        if (distToTurnM >= LANE_SHIFT_FADE_M) return shiftPx
        val k = (distToTurnM / LANE_SHIFT_FADE_M).coerceIn(0.0, 1.0).toFloat()
        return shiftPx * k
    }

    /**
     * v0.76 (MYCAR-ARROW-HEADING-01): 현재 위치에서 가장 가까운 경로 구간의 진행 방위(도) — 길안내 방향.
     * 경로가 없거나 좌표가 이상하면 null.
     */
    fun routeTangentHeadingDeg(
        waypoints: List<Waypoint>,
        lat: Double,
        lng: Double,
        /** v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 직전 진행 방위 — 반대 방향(왕복·램프 귀로) 구간을 후보에서 뺀다 */
        prevHeadingDeg: Double? = null
    ): Double? {
        if (waypoints.size < 2) return null
        if (!lat.isFinite() || !lng.isFinite()) return null
        val cosLat = kotlin.math.cos(Math.toRadians(lat))
        val x0 = lng
        val candidates = ArrayList<Pair<Double, Double>>(waypoints.size - 1)
        for (i in 0 until waypoints.size - 1) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            if (!a.latitude.isFinite() || !a.longitude.isFinite() || !b.latitude.isFinite() || !b.longitude.isFinite()) continue
            // v0.85: 중점 거리가 아니라 **점-선분 거리**로 — 긴 직선 구간에서도 실제로 가장 가까운 구간을 고른다
            val ax = (a.longitude - x0) * 111_320.0 * cosLat
            val ay = (a.latitude - lat) * 111_320.0
            val bx = (b.longitude - x0) * 111_320.0 * cosLat
            val by = (b.latitude - lat) * 111_320.0
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val d = kotlin.math.sqrt(px * px + py * py)
            candidates.add(Pair(d, bearingDeg(a.latitude, a.longitude, b.latitude, b.longitude)))
        }
        if (candidates.isEmpty()) return null
        return ArrowFlipGuardPolicy.chooseConsistentTangent(candidates, prevHeadingDeg)
    }

    /** a → b 진행 방위(도, 0~360). */
    fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = kotlin.math.sin(dLng) * kotlin.math.cos(Math.toRadians(lat2))
        val x = kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.sin(Math.toRadians(lat2)) -
            kotlin.math.sin(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) * kotlin.math.cos(dLng)
        return HeadingUpPolicy.normalizeDeg(Math.toDegrees(kotlin.math.atan2(y, x)))
    }
}
