package com.rokid.hud.phone

/**
 * v6.4.1: **출발 전 1회 한정 기지국·Wi-Fi(NETWORK_PROVIDER) 초기 위치 폴백 정책** (순수 Kotlin, JVM 테스트 대상).
 *
 * 배경(2026-12-23 실기기 제보): `v5.9` 에서 `NETWORK_PROVIDER` 를 아예 빼 버린 뒤, 실내 창가에서
 * 출발하면 GPS fix 가 한 번도 들어오지 않아 길안내가 `GPS 대기` 에 막혔다.
 *
 * 원칙:
 *  - `v5.9` 원칙은 그대로 — **GPS fix 가 한 번이라도 들어오면(주행 중) 기지국·Wi-Fi 위치는 절대 쓰지 않는다**.
 *  - **GPS fix 가 아직 전혀 없을 때(lastLat==0 && lastLng==0)에만** 최근 NETWORK 위치 1건을 출발·경로 계산용으로 허용한다.
 *  - 위치가 너무 오래됐거나(> 10분) 정확도가 너무 나쁘면(> 3km) 거부한다.
 */
object NetworkDepartureFallbackPolicy {

    /** 이보다 정확도가 나쁜 기지국/Wi-Fi 위치는 출발지로 쓰지 않는다 */
    const val MAX_ACCURACY_M = 3_000f

    /** 이보다 오래된 마지막 위치는 쓰지 않는다 (10분) */
    const val MAX_AGE_MS = 10 * 60_000L

    /**
     * 출발 전 초기 위치로 쓸 수 있는지.
     * @param hasGpsFix 지금까지 GPS fix 를 한 번이라도 받았는지 — true 면 절대 false
     * @param provider 위치 제공자 이름 (`network` 포함이어야 함)
     * @param accuracyM 정확도(m). 0 이하(모름)는 거부
     * @param ageMs 마지막 위치의 나이(ms). 시각을 모르면([Long.MAX_VALUE]) 거부
     * @param inKorea 국내 좌표인지
     */
    fun canUseForDeparture(
        hasGpsFix: Boolean,
        provider: String,
        accuracyM: Float,
        ageMs: Long,
        inKorea: Boolean
    ): Boolean {
        if (hasGpsFix) return false
        if (!provider.contains("network", ignoreCase = true)) return false
        if (!inKorea) return false
        if (!accuracyM.isFinite() || accuracyM <= 0f || accuracyM > MAX_ACCURACY_M) return false
        if (ageMs < 0L || ageMs > MAX_AGE_MS) return false
        return true
    }

    /** GPS fix 가 도착하면 초기 폴백을 끄고 GPS 전용으로 전환한다. */
    fun shouldSwitchToGps(gpsFixArrived: Boolean): Boolean = gpsFixArrived

    /** 화면 표시용 짧은 문구 (폰 상태줄) */
    fun label(accuracyM: Float): String {
        val acc = accuracyM.toInt().coerceAtLeast(0)
        return if (acc > 0) "📍 실내/기지국 기준 (정확도 ${acc}m)" else "📍 실내/기지국 기준"
    }
}
