package com.rokid.hud.shared.guide

/**
 * v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): **도착 확정 뒤 재탐색·경로 갱신 차단 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 발니님 요청(2026-12-26 09:18): *"목적지 도착시 오류 / -목적지 도착 화면을 띄운후, 다시 재탐색 안내함 /
 * -목적지 도착안내화면 띄우는 경우, 내비 종료할것"*
 *
 * 도착이 한 번 확정되면(`arrivalLocked=true`) 그 순간부터
 *  - 경로이탈 재탐색(`offRoute` → `calculateRoute`) · 도로 불일치 재탐색(`updateRoadObservation`)
 *  - 늦게 도착한 경로 계산 결과(`applyRouteCalculationResult`)
 *  - 재탐색 안내 콜백(`onRerouting`) · 경로 갱신(`onRouteCalculated`)
 * 을 모두 막고, 도착 화면을 띄웠으면 **무조건 즉시 종료 경로**(`executeArrivalImmediateExit`)를 한 번만 실행한다.
 * 새 길안내가 시작되면(`startNavigation`) 잠금은 풀린다.
 */
object ArrivalNoReroutePolicy {

    /** 재탐색(경로 계산)을 허용하는가 — 도착 잠금이 걸렸거나 안내 중이 아니면 금지. */
    fun allowReroute(arrivalLocked: Boolean, isNavigating: Boolean): Boolean = !arrivalLocked && isNavigating

    /** 경로 계산 결과 반영을 허용하는가 — 도착 잠금이 걸렸으면 늦게 온 결과도 버린다. */
    fun allowRouteResult(arrivalLocked: Boolean, isNavigating: Boolean): Boolean = !arrivalLocked && isNavigating

    /** 늦게 도착한 재탐색·경로 갱신 콜백을 무시해야 하는가. */
    fun shouldIgnoreCallback(arrivalExitInProgress: Boolean, callbackSession: Int, arrivalSession: Int): Boolean {
        if (arrivalExitInProgress) return true
        return arrivalSession >= 0 && callbackSession >= 0 && callbackSession == arrivalSession
    }

    /** 도착 화면을 띄웠으면 즉시 종료를 실행해야 하는가 — 같은 세션에 한 번만. */
    fun shouldRunImmediateExit(doneSession: Int, session: Int): Boolean = doneSession != session

    /** 도착 확정 시 재탐색 예약(타이머·콜백)을 지워야 하는가 — 항상 참(도착 확정 즉시). */
    fun shouldCancelTimers(arrivalLocked: Boolean): Boolean = arrivalLocked

    /** 도착 확정 직후라 위치 틱 처리를 건너뛰어야 하는가(도착 화면·종료를 덮지 않게). */
    fun shouldSkipLocationTick(arrivalExitInProgress: Boolean): Boolean = arrivalExitInProgress
}
