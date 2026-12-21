package com.rokid.hud.phone

/**
 * v5.1: **지도 초기 중심 정책** — 위치를 아직 받지 못했을 때 osmdroid 기본 중심 `(0,0)`(아프리카 앞 바다)에
 * 지도가 놓여 온통 하늘색 바다만 보이던 문제(2026-12-19 실기기 스크린샷)를 고친다.
 *
 * 우선순위: 마지막 유효 위치 → 저장된 집(우리집) → 저장된 회사 → 공개 기본 좌표(인천광역시청).
 * 개인 주소는 코드·테스트에 쓰지 않는다 — 집/회사는 기기에 저장된 값만 읽는다.
 * 안드로이드에 의존하지 않아 JVM 단위 테스트(`V51CrashFixTest`)로 검증한다.
 */
object MapDefaultCenterPolicy {

    /** 공개 기본 좌표 — 인천광역시청 (37.4563, 126.7052). */
    const val FALLBACK_LAT = 37.4563
    const val FALLBACK_LNG = 126.7052

    /** 지도 중심·마커로 쓸 수 있는 좌표인가 — (0,0)·범위 밖·NaN 을 걸러낸다. */
    fun isValid(lat: Double, lng: Double): Boolean {
        if (!lat.isFinite() || !lng.isFinite()) return false
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) return false
        if (lat == 0.0 || lng == 0.0) return false
        return true
    }

    /** v6.2 A1: GPS fix 를 받아들일 한국 권역(대략) — 울릉·독도·제주 포함. */
    val KOREA_LAT_RANGE = 33.0..39.0
    val KOREA_LNG_RANGE = 124.0..132.0

    /** v6.2 A1: GPS fix 좌표가 한국 권역 안인가 — (0,0)·해외 좌표로 14,000km 오류가 생기지 않게. */
    fun isInKorea(lat: Double, lng: Double): Boolean =
        isValid(lat, lng) && lat in KOREA_LAT_RANGE && lng in KOREA_LNG_RANGE

    /** 후보 중 첫 번째 유효 좌표, 모두 없으면 공개 기본 좌표(인천광역시청). */
    fun pick(vararg candidates: Pair<Double, Double>?): Pair<Double, Double> {
        for (c in candidates) {
            if (c != null && isValid(c.first, c.second)) return c
        }
        return FALLBACK_LAT to FALLBACK_LNG
    }
}
