package com.rokid.hud.phone

/**
 * v3.6 **경로 요약은 출발 시 딱 1회** 게이트.
 *
 * 사용자 요청(2026-12-18): *"경로요약 - 출발시 한번만"*
 *
 * 지금까지는 `onRouteCalculated` 가 불릴 때마다(최초 경로·리라우팅·경유지 재계산·모드 전환) 경로 요약 음성이
 * 다시 나왔다. 이 게이트는 **새 안내 세션의 첫 경로 결과**에서만 요약을 허용하고, 같은 세션의 재탐색·재계산에서는
 * 허용하지 않는다.
 *
 * 사용 순서:
 *  1. [onNavigationStarted] — 새 길안내 출발
 *  2. [onRouteCalculated] — 경로 결과가 적용될 때마다
 *  3. [consume] — 폰이 경로 요약을 읽기 직전. 처음 한 번만 true.
 *
 * 안드로이드에 의존하지 않는 순수 상태라 JVM 단위 테스트로 검증한다(`RouteSummaryGateTest`).
 */
class RouteSummaryGate {

    /** 새 출발이 접수돼 아직 첫 경로 결과를 기다리는 중인지 */
    private var awaitingFirstRoute = false

    /** 이번 경로 결과에서 요약을 읽어야 하는지 */
    private var due = false

    fun onNavigationStarted() {
        awaitingFirstRoute = true
        due = false
    }

    /** 경로 결과가 적용됐다(최초·재탐색·모드 전환 공통). */
    fun onRouteCalculated() {
        due = awaitingFirstRoute
        awaitingFirstRoute = false
    }

    /** 요약을 읽어야 하면 true 를 돌려주고 소비한다 — 세션당 한 번만 true. */
    fun consume(): Boolean {
        if (!due) return false
        due = false
        return true
    }

    /** 안내 종료·중지. */
    fun reset() {
        awaitingFirstRoute = false
        due = false
    }

    /** 테스트·진단용 — 지금 요약 대기 중인지. */
    fun isDue(): Boolean = due
}
