package com.rokid.hud.phone

/**
 * v3.6 **도착 안내 문구·도착 반경 정책** — 등록된 집/회사 부근에 도착하면
 * `"집에 도착하였습니다. 안내를 종료합니다."` / `"회사에 도착하였습니다. 안내를 종료합니다."` 로 안내하고,
 * 일반 목적지는 `"도착하였습니다. 안내를 종료합니다."` 로 깔끔하게 통일한다.
 *
 * 사용자 요청(2026-12-18): *"등록된 집과 회사부근일 경우, 도착시 도착하였습니다. 안내를 종료합니다"*
 *
 * - 집·회사는 목적지가 등록 좌표와 [HOME_WORK_MATCH_RADIUS_M] 안이면 그곳으로 보고,
 *   도착 인정 반경도 [HOME_WORK_ARRIVAL_RADIUS_M](100m) 로 넓혀 주차장·건물 입구 진입만으로 도착 처리한다.
 * - 일반 목적지는 기존 반경([DEFAULT_ARRIVAL_RADIUS_M], 30m)을 그대로 쓴다.
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트로 검증한다(`ArrivalSpeechPolicyTest`).
 */
object ArrivalSpeechPolicy {

    /** v6.0 P0-1 → v6.2: 일반 도착 인정 반경(m) 30m → 15m → 8m(핀+경로끝 2중 게이트와 함께) */
    const val DEFAULT_ARRIVAL_RADIUS_M = 8.0
    /** 등록된 집·회사 도착 인정 반경(m) — v6.0: 100m → 60m + 정차 확인. */
    const val HOME_WORK_ARRIVAL_RADIUS_M = 60.0
    /** 목적지가 등록된 집·회사와 이만큼 가까우면 그곳으로 목적지로 본다(m). */
    const val HOME_WORK_MATCH_RADIUS_M = 120.0

    const val DEFAULT_TEXT = "도착하였습니다."
    const val HOME_TEXT = "집에 도착하였습니다."
    const val WORK_TEXT = "회사에 도착하였습니다."
    const val END_TEXT = "안내를 종료합니다."

    fun arrivalText(slot: HomeWorkSlot?): String = when (slot) {
        HomeWorkSlot.HOME -> HOME_TEXT
        HomeWorkSlot.WORK -> WORK_TEXT
        null -> DEFAULT_TEXT
    }

    fun fullText(slot: HomeWorkSlot?): String = "${arrivalText(slot)} $END_TEXT"

    fun arrivalRadiusM(slot: HomeWorkSlot?): Double =
        if (slot != null) HOME_WORK_ARRIVAL_RADIUS_M else DEFAULT_ARRIVAL_RADIUS_M

    // ── v5.9 (6): 목적지 약 100m 전 사전 도착 안내 ─────────────────────────
    /** 사전 도착 안내를 읽기 시작하는 거리(m) */
    const val PRE_ARRIVAL_DISTANCE_M = 100.0
    const val PRE_ARRIVAL_DEFAULT_TEXT = "약 100미터 앞입니다. 곧 목적지에 도착합니다."
    const val PRE_ARRIVAL_HOME_TEXT = "약 100미터 앞입니다. 곧 집에 도착합니다."
    const val PRE_ARRIVAL_WORK_TEXT = "약 100미터 앞입니다. 곧 회사에 도착합니다."

    fun preArrivalText(slot: HomeWorkSlot?): String = when (slot) {
        HomeWorkSlot.HOME -> PRE_ARRIVAL_HOME_TEXT
        HomeWorkSlot.WORK -> PRE_ARRIVAL_WORK_TEXT
        null -> PRE_ARRIVAL_DEFAULT_TEXT
    }

    /** 이 남은 거리에서 사전 도착 안내를 내야 하는가 — 실제 도착 반경 밖이면서 100m 안. */
    fun shouldAnnouncePreArrival(distToDestM: Double, slot: HomeWorkSlot?, alreadyAnnounced: Boolean): Boolean {
        if (alreadyAnnounced) return false
        if (!distToDestM.isFinite()) return false
        val arrive = arrivalRadiusM(slot)
        return distToDestM > arrive && distToDestM <= PRE_ARRIVAL_DISTANCE_M
    }
}
