package com.rokid.hud.phone

/**
 * v0.71 (DG-01 · DG-06): **TMAP 도로등급/제한속도 캐시 유효성 게이트** — 순수 정책.
 *
 * v0.70(속도-04)은 TMAP 캐시 유효성을 `80m·45°회전` 하나로 봤고 재조회는 15초 간격이었다.
 * 그래서 50km/h 주행에서 80m(약 5.8초)를 지나면 `effectiveCategory=-1` 로 떨어져
 * `50 ↔ 미상` 제한속도 배지·과속 판정이 15초마다 깜빡였다(DG-01). 또 무효 창에서는 등급이 없어
 * OSM 30/40 도로가 등급 검증 없이 통과했다(과매칭).
 *
 * v0.71 수정:
 *  - **속도값 유효성**: 기존처럼 80m · 45°회전이면 무효(같은 도로를 벗어났으니 값은 새로 받아야 한다).
 *  - **도로등급 유효성**: 속도값과 분리해 **300m · 30초**까지 유지한다(회전으로 끊지 않는다 — 새 응답이
 *    오면 그 등급으로 대체된다). 50~100km/h에서 재조회(80m)·응답이 300m 안에 끝나므로 등급이 끊기지 않는다.
 *  - **무효일 때 즉시 재조회**: 캐시가 무효면 15초를 기다리지 않고 [INVALID_REQUERY_MIN_INTERVAL_MS]만
 *    확인한 뒤 바로 다시 조회한다(동시 조회 가드는 호출 쪽 `tmapLimitQuerying` 유지).
 *
 * 순수 계산이라 JVM 테스트로 검증한다(`V071FixesTest`).
 */
object TmapRoadLimitGate {

    const val TTL_MS = 30L * 60 * 1000
    /** 속도값 유효 반경(m) — v2.24 그대로 */
    const val SPEED_VALID_M = 80.0
    /** 속도값이 유효할 때 재조회 최소 간격(ms) — 기존 15초 */
    const val SPEED_MIN_INTERVAL_MS = 15_000L
    /** 도로등급 유효 반경(m) — v0.71: 속도값(80m)과 분리 */
    const val CATEGORY_VALID_M = 300.0
    /** 도로등급 유효 시간(ms) */
    const val CATEGORY_VALID_MS = 30_000L
    /** 캐시가 무효일 때 재조회 최소 간격(ms) — GPS 튀김 연속 조회만 막는 작은 값 */
    const val INVALID_REQUERY_MIN_INTERVAL_MS = 1_500L
    /** 이 각도(°) 이상 꺾으면 속도값 캐시를 버린다 */
    const val TURN_DEG = 45f
    /** 속도값 캐시를 새로 받을 이동 거리(m) */
    const val MOVE_M = 60.0

    /** 제한속도 값이 지금 위치·방위에서 유효한가(80m · 45°회전 · 30분 TTL). */
    fun speedValid(ageMs: Long, distM: Double, turned: Boolean, ttlMs: Long = TTL_MS): Boolean =
        ageMs in 0..ttlMs && !turned && distM <= SPEED_VALID_M

    /**
     * 도로등급이 지금 위치에서 유효한가 — 300m · 30초 · 등급 0..12.
     * 회전(45°)으로는 끊지 않는다(새 응답이 올 때까지 이전 등급을 유지해 깜빡임을 막는다).
     */
    fun categoryValid(
        ageMs: Long,
        distM: Double,
        category: Int,
        ttlMs: Long = TTL_MS
    ): Boolean = category in 0..12 && ageMs in 0..ttlMs && ageMs <= CATEGORY_VALID_MS && distM <= CATEGORY_VALID_M

    /** 재조회를 해야 하는가 — 유효하면 기존 15초 간격, 무효면 [INVALID_REQUERY_MIN_INTERVAL_MS] 뒤 바로. */
    fun shouldQuery(
        querying: Boolean,
        sinceLastQueryMs: Long,
        valid: Boolean,
        moveNeeded: Boolean
    ): Boolean {
        if (querying) return false
        if (sinceLastQueryMs < 0) return false
        if (!valid) return sinceLastQueryMs >= INVALID_REQUERY_MIN_INTERVAL_MS
        if (!moveNeeded) return false
        return sinceLastQueryMs >= SPEED_MIN_INTERVAL_MS
    }

    /**
     * 1Hz 틱 가상주행 검증용 — [seconds] 초 동안 [speedKmh] 로 직진하며 [responseMs] 안에 응답이 온다고 가정했을 때
     * `effectiveCategory` 가 한 번이라도 -1 로 떨어졌는지(깜빡임)돌려준다.
     * @return 깜빡인 틱 수(0 = 15초*… 내내 등급 유지).
     */
    fun countCategoryBlinkTicks(
        speedKmh: Double,
        seconds: Int,
        category: Int,
        responseMs: Long = 300L
    ): Int {
        if (speedKmh <= 0.0) return 0
        val mps = speedKmh / 3.6
        var atMs = 0L           // 마지막 응답 시각
        var lat = 0.0           // 마지막 응답 위치(이동 거리 m)
        var lastQueryMs = 0L
        var querying = false
        var queryIssueMs = 0L
        var blink = 0
        var tick = 0
        while (tick < seconds) {
            val now = tick * 1000L
            val x = mps * tick
            // 응답 도착 처리
            if (querying && now - queryIssueMs >= responseMs) {
                querying = false
                atMs = now
                lat = x
            }
            val age = now - atMs
            val dist = x - lat
            val valid = speedValid(age, dist, turned = false)
            if (!categoryValid(age, dist, category)) blink++
            val moveNeeded = dist > MOVE_M
            if (shouldQuery(querying, now - lastQueryMs, valid, moveNeeded)) {
                querying = true
                queryIssueMs = now
                lastQueryMs = now
            }
            tick++
        }
        return blink
    }
}
