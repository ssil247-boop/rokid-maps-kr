package com.rokid.hud.phone

import kotlin.math.abs

/**
 * v3.4 **가상 테스트 버튼 동작 결정** — 장소를 검색한 직후, 실제 길안내 중, 스트리밍 전 어느 상태에서도
 * `[🧪 가상 테스트]`를 누르면 바로 체험이 시작되게 무엇을 할지 정한다(순수 계산 — 단위 테스트 대상).
 *
 * 원인(v3.3까지): 장소를 새로 검색해 고르면 화면만 경로 카드로 바꾸고 **켜져 있던 길안내를 끝내지 않아**
 * `NavigationManager.isNavigating` 이 true 로 남았다. 그러면 `onDemoTestClicked()` 와
 * `startNavigationDemoTo()` 가 "길안내 중"이라며 가상 테스트를 거부했는데, 경로 취소 버튼이 있는
 * `navStatus` 카드는 숨겨져 있어서 — 다시 `길안내 시작`을 눌러 카드를 띄운 뒤 `경로 취소`를 해야
 * 비로소 가상 테스트가 동작했다.
 *
 * v3.4부터는 실제 길안내가 켜져 있어도 먼저 조용히 끝내고(`stopNavigation`) 곧바로 가상 테스트를 시작한다.
 */
object DemoStartPolicy {

    data class Plan(
        /** 서비스가 아직 없어 먼저 띄우고, 연결되면 다시 결정한다 */ val pendingService: Boolean = false,
        /** 돌고 있는 가상 체험을 멈춘다 */ val stopDemo: Boolean = false,
        /** 켜져 있는 실제 길안내를 조용히 끝낸다 */ val stopNavigation: Boolean = false,
        /** 바로 가상 테스트를 시작한다 */ val startDemo: Boolean = false
    )

    fun plan(
        serviceReady: Boolean,
        demoRunning: Boolean,
        serviceDemoRunning: Boolean,
        isNavigating: Boolean
    ): Plan {
        if (!serviceReady) return Plan(pendingService = true)
        if (demoRunning || serviceDemoRunning) return Plan(stopDemo = true)
        return Plan(stopNavigation = isNavigating, startDemo = true)
    }
}

/**
 * v3.4 **가상 테스트 출발지 결정** — 서비스에 위치 fix 가 없으면(스트리밍 직후·실내) 마지막 알려진 위치 →
 * 그래도 없으면 기본 인천 좌표를 쓴다. `(0, 0)` 좌표로 경로를 계산하지 않는다.
 */
object DemoStartLocation {

    fun resolve(
        serviceLat: Double,
        serviceLng: Double,
        lastKnownLat: Double,
        lastKnownLng: Double
    ): Pair<Double, Double> {
        if (isValid(serviceLat, serviceLng)) return Pair(serviceLat, serviceLng)
        if (isValid(lastKnownLat, lastKnownLng)) return Pair(lastKnownLat, lastKnownLng)
        return Pair(NavigationDemoPlayer.DEFAULT_BASE_LAT, NavigationDemoPlayer.DEFAULT_BASE_LNG)
    }

    private fun isValid(lat: Double, lng: Double): Boolean =
        (lat != 0.0 || lng != 0.0) && lat.isFinite() && lng.isFinite() &&
            abs(lat) <= 90.0 && abs(lng) <= 180.0
}
