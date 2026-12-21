package com.rokid.hud.phone

/**
 * v6.2 A6: **GnssStatus 위성수·CN0 보조 판정** — 순수 Kotlin(JVM 테스트 대상).
 *
 * FusedLocationProvider 는 fix 의 정확도만 주므로 도심 협곡·다중경로 여부를 알기 어렵다.
 * Android `LocationManager.registerGnssStatusCallback` 으로 위성 상태(사용 중 위성 수·평균 CN0)를
 * 함께 받아, 위성이 부족하거나 신호가 약하면 GPS 품질을 POOR 로 낮춰(시간 추정·경고 표시) 보수적으로 다룬다.
 * 추가 권한은 필요 없다(위치 권한만 있으면 된다).
 */
class GnssQualityMonitor(
    private val minUsedInFix: Int = DEFAULT_MIN_USED,
    private val minAvgCn0DbHz: Float = DEFAULT_MIN_AVG_CN0
) {
    companion object {
        const val DEFAULT_MIN_USED = 4
        const val DEFAULT_MIN_AVG_CN0 = 25f
        /** 이 시간(ms) 안에 위성 상태 갱신이 있어야 판정에 쓴다(오래되면 모름 취급). */
        const val STALE_MS = 15_000L
    }

    private var satellitesUsed: Int = -1
    private var avgCn0: Float = Float.NaN
    private var updatedAtMs: Long = 0L

    fun onGnssStatus(usedInFix: Int, averageCn0DbHz: Float, nowMs: Long) {
        satellitesUsed = usedInFix
        avgCn0 = averageCn0DbHz
        updatedAtMs = nowMs
    }

    /** 위성 상태가 아직 없거나 오래됐으면 false(모르면 막지 않는다 — 보수적). */
    fun isPoor(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (updatedAtMs <= 0L || nowMs - updatedAtMs > STALE_MS) return false
        if (satellitesUsed < 0) return false
        if (satellitesUsed < minUsedInFix) return true
        return avgCn0.isFinite() && avgCn0 > 0f && avgCn0 < minAvgCn0DbHz
    }

    fun reset() {
        satellitesUsed = -1
        avgCn0 = Float.NaN
        updatedAtMs = 0L
    }

    fun lastUsed(): Int = satellitesUsed
    fun lastAvgCn0(): Float = avgCn0
}
