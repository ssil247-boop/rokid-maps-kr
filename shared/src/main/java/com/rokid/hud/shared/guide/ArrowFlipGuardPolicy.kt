package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): **IC 램프·출구에서 화살표가 간헐적으로 180° 뒤집히는 오류 방지 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 발니님 실주행 제보(2026-12-28 06:02): *"부평IC 출구 안내 시 화살표 방향이 간헐적으로 뒤집힘"*.
 *
 * 원인(코드 규명):
 *  1. `GpsMapMatcher.onFix` 는 경로 접선과 GPS 진행 방위가 120° 넘게 어긋나면 **그 fix 한 번에** GPS 방위로 갈아탔다.
 *     IC 출구 램프(곡선·저속·병렬 구간)에서 GPS 방위가 한두 틱 튀면 지도 회전·자차 화살표가 반대쪽으로 뒤집혔다가
 *     다음 fix 에서 되돌아왔다(히스테리시스 없음).
 *  2. 경로 접선을 `구간 하나`(점 2개)의 방위로 계산해, 램프의 짧은 점들이 지그재그이면 접선 자체가 180° 가까이 튀었다.
 *     → 앞쪽 [TANGENT_LOOKAHEAD_M] m 를 가로지른 방위로 계산하도록 완화한다([RouteTangentPolicy]).
 *  3. 안경·폰의 `routeTangentHeadingDeg` 는 **경로 전체에서 가장 가까운 구간**을 골라, IC 램프가 스스로 가까이
 *     지나가는 구간(왕복·나들목 위아래)에서 반대 방향 구간을 집어 180° 반전시키곤 했다.
 *     → 직전 진행 방위와 어긋나는(> [ALIGN_MAX_DEG]) 구간은 후보에서 빼고 고른다.
 *  4. 3분할 중앙 회전 화살표([CenterManeuverPolicy.alignWithMapDirection])는 지도 기하 각도가 ±180° 근처이면
 *     부호만 보고 좌↔우를 뒤집었다. → |각도| > [MAP_SIDE_MAX_DEG] 이면 기하로 좌우를 뒤집지 않는다.
 */
object ArrowFlipGuardPolicy {

    /** 접선과 GPS 방위가 이보다 크게 어긋나면 '불일치' 틱으로 센다(도). */
    const val TANGENT_DISAGREE_DEG = 120.0

    /** 불일치가 이만큼 연속된 fix 동안 이어져야 GPS 방위로 갈아탄다 — 한두 틱 노이즈로는 접선 유지. */
    const val TANGENT_SWITCH_AFTER_FIXES = 3

    /** 한 fix 만에 이보다 크게(> 150°) 뒤집히면 차량이 실제로 만들 수 없는 변화 — 직전 방위 유지(도). */
    const val IMPOSSIBLE_REVERSAL_DEG = 150.0

    /** 반전 후보가 이만큼 연속돼야 진짜 반대 방향(유턴·재탐색)으로 받아들인다. */
    const val REVERSAL_ACCEPT_AFTER_FIXES = 3

    /** 반전 판정을 적용할 최소 속도(m/s) — 정차 중에는 기존 유지 로직이 따로 있다. */
    const val REVERSAL_MIN_SPEED_MPS = 1.0

    /** 경로 접선을 잴 때 앞쪽으로 보는 거리(m) — 짧은 램프 점들의 지그재그를 평균낸다. */
    const val TANGENT_LOOKAHEAD_M = 12.0

    /** 직전 진행 방위와 이보다 크게(> 80°) 어긋나는 경로 구간은 반대 차로·램프 귀로 후보에서 뺀다(도). */
    const val ALIGN_MAX_DEG = 80.0

    /** 직전 방위와 맞는 구간이 없을 때도 이 거리(m) 안의 후보는 포기하지 않는다. */
    const val CANDIDATE_DIST_MARGIN_M = 15.0

    /** 지도 기하(진출 방위−진행 방위)로 좌/우를 뒤집을 수 있는 최대 각도(도) — 이보다 크면 반대 방향 오류로 보고 유지. */
    const val MAP_SIDE_MAX_DEG = 150.0

    /** 불일치 연속 틱이 충분한가 — 이때만 GPS 방위로 갈아탄다. */
    fun sustainedDisagreement(streak: Int): Boolean = streak >= TANGENT_SWITCH_AFTER_FIXES

    /**
     * 직전 안정 방위([prevDeg])에서 [candidateDeg] 로 한 fix 만에 뒤집히는 게 불가능한가.
     *  - 속도를 모르거나(음수) 정지에 가까우면 false(기존 로직에 맡김).
     *  - 최단 각도 차가 [IMPOSSIBLE_REVERSAL_DEG] 이상이면 true.
     */
    fun isImpossibleReversal(prevDeg: Double, candidateDeg: Double, speedMps: Double): Boolean {
        if (!prevDeg.isFinite() || !candidateDeg.isFinite()) return false
        if (!speedMps.isFinite() || speedMps < REVERSAL_MIN_SPEED_MPS) return false
        return abs(HeadingUpPolicy.signedDeltaDeg(prevDeg, candidateDeg)) >= IMPOSSIBLE_REVERSAL_DEG
    }

    /** 반전 후보가 이만큼 연속됐으면 진짜 반대 방향으로 받아들인다. */
    fun acceptSustainedReversal(streak: Int): Boolean = streak >= REVERSAL_ACCEPT_AFTER_FIXES

    /**
     * 지도 기하 각도로 중앙 화살표 좌/우를 뒤집어도 되는 범위인가.
     * |delta| 가 너무 작으면(직진 판정은 기존 규칙) 또는 [MAP_SIDE_MAX_DEG] 를 넘으면(±180° 근처 = 반대 방향 오류) false.
     */
    fun mapDirectionTrustworthy(deltaDeg: Double): Boolean {
        if (!deltaDeg.isFinite()) return false
        val d = abs(HeadingUpPolicy.signedDeltaDeg(0.0, deltaDeg))
        return d > CenterManeuverPolicy.GEOMETRIC_MIN_DEG && d <= MAP_SIDE_MAX_DEG
    }

    /**
     * 경로 위에서 직전 진행 방위([prevHeadingDeg])와 **이어지는** 구간의 진행 방위(도).
     *  - 가장 가까운 구간 거리 [bestDistM] 기준 + [CANDIDATE_DIST_MARGIN_M] 안의 구간 중
     *  - 직전 방위와 [ALIGN_MAX_DEG] 이내로 같은 방향인 구간이 있으면 그중 가장 가까운 것.
     *  - 그런 구간이 없으면(첫 fix·유턴 직후) 가장 가까운 구간을 그대로 쓴다.
     */
    fun chooseConsistentTangent(
        segments: List<Pair<Double, Double>>,
        prevHeadingDeg: Double?
    ): Double? {
        if (segments.isEmpty()) return null
        var bestDist = Double.MAX_VALUE
        for ((d, _) in segments) if (d < bestDist) bestDist = d
        if (prevHeadingDeg == null || !prevHeadingDeg.isFinite()) {
            return segments.firstOrNull { it.first <= bestDist + 0.01 }?.second
        }
        val limit = bestDist + CANDIDATE_DIST_MARGIN_M
        var aligned: Pair<Double, Double>? = null
        for ((d, b) in segments) {
            if (d > limit) continue
            val diff = abs(HeadingUpPolicy.signedDeltaDeg(prevHeadingDeg, b))
            if (diff <= ALIGN_MAX_DEG && (aligned == null || d < aligned.first)) aligned = Pair(d, b)
        }
        if (aligned != null) return aligned.second
        return segments.firstOrNull { it.first <= bestDist + 0.01 }?.second
    }
}

/**
 * v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 경로 구간의 **부드러운 접선 방위** — 앞쪽 [lookaheadM] m 를 가로지른 방향.
 * 짧은 램프 점들의 지그재그(1~2m 구간이 반대로 꺾인 것)로 접선이 180° 튀지 않게 한다.
 */
object RouteTangentPolicy {

    private const val EARTH_M_PER_DEG = 111_320.0

    fun distanceM(a: Waypoint, b: Waypoint): Double {
        val dx = (b.longitude - a.longitude) * EARTH_M_PER_DEG * cos(Math.toRadians((a.latitude + b.latitude) / 2.0))
        val dy = (b.latitude - a.latitude) * EARTH_M_PER_DEG
        return sqrt(dx * dx + dy * dy)
    }

    fun bearingDeg(a: Waypoint, b: Waypoint): Double {
        val north = (b.latitude - a.latitude) * EARTH_M_PER_DEG
        val east = (b.longitude - a.longitude) * EARTH_M_PER_DEG * cos(Math.toRadians((a.latitude + b.latitude) / 2.0))
        if (north == 0.0 && east == 0.0) return 0.0
        return HeadingUpPolicy.normalizeDeg(Math.toDegrees(kotlin.math.atan2(east, north)))
    }

    /**
     * 구간 [index] 에서 앞으로 [lookaheadM] m(또는 경로 끝) 떨어진 점까지의 방위.
     * 남은 거리가 0.5m 미만이면 뒤쪽 유효 구간의 방위로 폴백한다.
     */
    fun smoothTangentDeg(waypoints: List<Waypoint>, index: Int, lookaheadM: Double = ArrowFlipGuardPolicy.TANGENT_LOOKAHEAD_M): Double {
        val segCount = waypoints.size - 1
        if (segCount < 1) return 0.0
        val s = index.coerceIn(0, segCount - 1)
        val a = waypoints[s]
        var acc = 0.0
        var target = -1
        for (i in s until segCount) {
            val p = waypoints[i]
            val q = waypoints[i + 1]
            acc += distanceM(p, q)
            if (acc >= lookaheadM || i == segCount - 1) { target = i + 1; break }
        }
        if (target > s) {
            val b = waypoints[target]
            val direct = distanceM(a, b)
            if (direct >= 0.5) return bearingDeg(a, b)
        }
        // 남은 경로가 너무 짧다 — 뒤쪽(진입) 유효 구간 방위를 쓴다
        for (i in s downTo 0) {
            if (i + 1 >= waypoints.size) continue
            val p = waypoints[i]
            val q = waypoints[i + 1]
            if (distanceM(p, q) >= 0.5) return bearingDeg(p, q)
        }
        return 0.0
    }
}
