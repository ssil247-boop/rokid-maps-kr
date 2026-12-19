package com.rokid.hud.phone

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v5.2 (#16): **차량 정차·신호 대기 중 동일 안내 반복 금지** — 순수 상태 기계.
 *
 * 사용자 요청(2026-12-19): *"차량정차, 신호대기시 동일한 안내 반복하지마."*
 *
 * - 같은 종류의 안내(문장의 숫자만 다른 같은 문장 포함)가 정차 중에 다시 오면 **차단**한다.
 * - 실제로 [rearmDistanceM] 이상 이동했거나, 안내 종류가 바뀌었거나, 다시 주행 속도가 되면 **재무장**해
 *   다음 안내를 1회 허용한다.
 * - 정지 임계값은 [stopSpeedMps](≈ 1.4 m/s ≈ 5 km/h).
 *
 * v5.7: **속도와 무관하게** 같은 키는 기준점에서 [rearmDistanceM](30m) 이상 이동하기 전까지 차단한다 —
 * 예전에는 5km/h 이상이면 무조건 허용해서 서행·정체 중 반복을 막지 못했다.
 */
class StationaryRepeatGuard(
    private val stopSpeedMps: Float = 1.4f,
    private val rearmDistanceM: Double = 30.0
) {
    companion object {
        /** 안내 키 정규화 — 숫자만 다른 같은 문장은 같은 안내로 본다. */
        fun normalizeKey(text: String): String =
            text.trim().replace(Regex("""\d+"""), "#").replace(Regex("""\s+"""), " ")

        private fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
            return r * 2 * asin(sqrt(a))
        }
    }

    private var key: String = ""
    private var anchorLat: Double = 0.0
    private var anchorLng: Double = 0.0
    private var anchorAtMs: Long = 0L
    private var suppressed: Int = 0

    /** 지금까지 정차 중이라 건너뛴 같은 안내 횟수(진단·테스트용). */
    val suppressedCount: Int get() = suppressed

    /** 마지막으로 허용한 안내 키(테스트용). */
    val lastKey: String get() = key

    fun reset() {
        key = ""
        anchorLat = 0.0
        anchorLng = 0.0
        anchorAtMs = 0L
    }

    /**
     * 이 안내를 지금 내보내도 되는가.
     *  - 처음 보는 안내(다른 키) → 허용하고 이 지점을 기준점으로 기억
     *  - 같은 안내 + 기준점에서 [rearmDistanceM] 미만 이동 → 속도와 무관하게 **차단** (v5.7: 서행·정체 포함)
     *  - 같은 안내 + [rearmDistanceM] 이상 이동 → 허용하고 기준점 갱신
     */
    fun shouldAnnounce(
        key: String,
        @Suppress("unused") speedMps: Float,
        lat: Double,
        lng: Double,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val k = normalizeKey(key)
        if (k.isEmpty()) return false
        if (k != this.key) {
            this.key = k
            anchorLat = lat
            anchorLng = lng
            anchorAtMs = nowMs
            return true
        }
        val moved = if (lat == 0.0 && lng == 0.0) 0.0 else distanceM(lat, lng, anchorLat, anchorLng)
        if (moved >= rearmDistanceM) {
            anchorLat = lat
            anchorLng = lng
            anchorAtMs = nowMs
            return true
        }
        suppressed++
        return false
    }
}
