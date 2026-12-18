package com.rokid.hud.phone

/**
 * v3.6 **실제 길안내 ↔ 가상 테스트 상호 배제(mutual exclusion)** 상태 기계.
 *
 * 사용자 요청(2026-12-18): *"내비안내와 가상운전 겹치지않도록 - 둘중하나만"*
 *
 * 실제 길안내(`isNavigating`)와 가상 테스트(`isDemoRunning`)는 **절대 동시에** 돌 수 없다.
 * 상태를 하나만 들고, 전환 요청마다 무엇을 먼저 멈춰야 하는지 [ModeSwitchPlan] 으로 돌려준다.
 * 서비스([HudStreamingService])는 계획대로 실제 안내·가상 테스트·음성·핸들러를 모두 정리한 뒤에만
 * 새 모드를 시작한다. 레이스 상황(이전 모드의 틱·콜백이 늦게 도착)에서도 다른 모드가 살아 있으면
 * [canStartReal]/[canStartDemo] 로 차단한다.
 *
 * 안드로이드에 의존하지 않는 순수 상태라 JVM 단위 테스트로 검증한다(`NavigationModeArbiterTest`).
 */
enum class GuidanceMode {
    /** 아무 안내도 없는 안전운전 상태 */ NONE,
    /** 실제 길안내 */ REAL,
    /** 가상 테스트 */ DEMO
}

/**
 * 새 모드를 시작하기 전에 해야 할 정리.
 * @param stopReal 실제 길안내를 먼저 멈춰야 하는지
 * @param stopDemo 가상 테스트를 먼저 멈춰야 하는지
 * @param target 시작할 모드
 */
data class ModeSwitchPlan(
    val stopReal: Boolean,
    val stopDemo: Boolean,
    val target: GuidanceMode
)

class NavigationModeArbiter {

    var mode: GuidanceMode = GuidanceMode.NONE
        private set

    val canStartReal: Boolean get() = mode != GuidanceMode.DEMO
    val canStartDemo: Boolean get() = mode != GuidanceMode.REAL

    /** 실제 길안내를 시작하려 할 때의 정리 계획. */
    fun planReal(): ModeSwitchPlan = ModeSwitchPlan(
        stopReal = mode == GuidanceMode.REAL,
        stopDemo = mode == GuidanceMode.DEMO,
        target = GuidanceMode.REAL
    )

    /** 가상 테스트를 시작하려 할 때의 정리 계획. */
    fun planDemo(): ModeSwitchPlan = ModeSwitchPlan(
        stopReal = mode == GuidanceMode.REAL,
        stopDemo = mode == GuidanceMode.DEMO,
        target = GuidanceMode.DEMO
    )

    /** 실제 길안내가 실제로 시작됐다. */
    fun markRealStarted() {
        mode = GuidanceMode.REAL
    }

    /** 가상 테스트가 실제로 시작됐다. */
    fun markDemoStarted() {
        mode = GuidanceMode.DEMO
    }

    /** 실제 길안내가 끝났다(도착·중지·취소). 다른 모드가 돌고 있으면 건드리지 않는다. */
    fun onRealStopped() {
        if (mode == GuidanceMode.REAL) mode = GuidanceMode.NONE
    }

    /** 가상 테스트가 끝났다. 실제 길안내가 돌고 있으면 건드리지 않는다. */
    fun onDemoStopped() {
        if (mode == GuidanceMode.DEMO) mode = GuidanceMode.NONE
    }

    fun reset() {
        mode = GuidanceMode.NONE
    }
}
