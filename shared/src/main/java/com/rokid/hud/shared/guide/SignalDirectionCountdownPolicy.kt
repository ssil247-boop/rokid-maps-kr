package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * v0.82 (SIGNAL-DIRECTION-COUNTDOWN-01): **실시간 신호 교차로 앞/뒤·통과 판정 + 잔여초 로컬 카운트다운** — 순수 Kotlin.
 *
 * 문제(2026-12-26 전국 재점검 N5):
 *  - 인천 TOD 추정 신호는 30초마다만 갱신돼 남은 초가 그동안 멈춰 있었고, 교차로를 지나쳐도 최대 60초(TTL)까지
 *    이전 교차로 신호 배지가 남았다.
 *  - 교차로 **뒤(지나간)** 에서도 신호가 떠 방향과 맞지 않았다.
 *
 * 해결:
 *  - [countdownRemainSec] — 마지막 수신 시각부터 흐른 초만큼 남은 초를 로컬에서 차감(0 아래로는 안 내려감).
 *  - [isIntersectionAhead] — 다음 회전(교차로) 좌표가 진행 방향 **앞쪽**(±90° 안)이고 [SIGNAL_RANGE_M] 안일 때만 표시.
 *    교차로 좌표를 모르면(0,0) 기존 동작 유지(true). 진행 방위를 모르면 기존 동작 유지(true).
 *  - [isReadingExpired] — 남은 초가 0이 되면(현시 종료) 새 값이 올 때까지 숨긴다.
 */
object SignalDirectionCountdownPolicy {

    /** 신호 배지를 표시하는 교차로 반경(m) — 이 밖으로 나가면 즉시 숨긴다 */
    const val SIGNAL_RANGE_M = 120.0
    /** 지나간 교차로 판정 여유(m) — 이보다 뒤면 숨김 */
    const val PASSED_MARGIN_M = 12.0
    /** 앞쪽으로 보는 최소 코사인(약 ±93°) */
    const val AHEAD_MIN_COS = -0.05

    /** 로컬 카운트다운 — [remainSec] 에서 [elapsedMs] 경과 초를 뺀다. 모르면(-1) 그대로 -1. */
    fun countdownRemainSec(remainSec: Int, elapsedMs: Long): Int {
        if (remainSec < 0) return -1
        val elapsedSec = (elapsedMs.coerceAtLeast(0L) / 1000L).toInt()
        return (remainSec - elapsedSec).coerceAtLeast(0)
    }

    /** 카운트다운 끝(현시 종료) — 남은 초가 있었는데 0이 되었다면 만료로 본다. */
    fun isReadingExpired(remainSec: Int, elapsedMs: Long): Boolean =
        remainSec >= 0 && countdownRemainSec(remainSec, elapsedMs) <= 0 && elapsedMs >= remainSec * 1000L

    private fun bearingDeg(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): Double {
        val north = (toLat - fromLat) * 111_320.0
        val east = (toLng - fromLng) * 111_320.0 * cos(Math.toRadians((fromLat + toLat) / 2.0))
        if (abs(north) < 1e-9 && abs(east) < 1e-9) return 0.0
        var deg = Math.toDegrees(atan2(east, north))
        if (deg < 0) deg += 360.0
        return deg
    }

    private fun distM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dy = (lat2 - lat1) * 111_320.0
        val dx = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return hypot(dx, dy)
    }

    /**
     * 신호를 표시해도 되는 위치인가 — 교차로가 진행 방향 앞쪽이고 [rangeM] 안일 때만 true.
     * 교차로 좌표를 모르면(true 폴백), 진행 방위가 유한하지 않으면(true 폴백).
     */
    fun isIntersectionAhead(
        carLat: Double,
        carLng: Double,
        headingDeg: Float,
        turnLat: Double,
        turnLng: Double,
        rangeM: Double = SIGNAL_RANGE_M
    ): Boolean {
        if (turnLat == 0.0 && turnLng == 0.0) return true
        if (!carLat.isFinite() || !carLng.isFinite()) return true
        val d = distM(carLat, carLng, turnLat, turnLng)
        // 교차로를 지나쳤거나(거리 반전) 범위 밖 — 즉시 숨긴다
        if (d > rangeM + PASSED_MARGIN_M) return false
        val h = headingDeg.toDouble()
        if (!h.isFinite()) return true
        val b = bearingDeg(carLat, carLng, turnLat, turnLng)
        var delta = (b - h) % 360.0
        if (delta > 180.0) delta -= 360.0
        if (delta < -180.0) delta += 360.0
        return cos(Math.toRadians(delta)) >= AHEAD_MIN_COS
    }
}
