package com.rokid.hud.phone

/**
 * v5.1: **edge-to-edge 인셋 정책** — Android 15/16(`targetSdk 36`)은 앱 화면을 시스템 바 뒤까지
 * 꽉 채워 그리게 강제한다. 그대로 두면 `Balni 내비` 헤더·`📡 스트리밍`·`⚙️`·설정 뒤로가기 버튼 윗부분이
 * 상태바에 반쯤 가려진다(2026-12-19 실기기 스크린샷).
 *
 * [MainActivity] 가 `WindowInsetsCompat.Type.systemBars() or displayCutout() or ime()` 로 읽은 인셋(px)을
 * 이 순수 함수로 위/아래/좌/우 패딩으로 바꿔 `mainRoot`·`settingsOverlay`·`navOverlay` 에 적용한다.
 * 안드로이드에 의존하지 않아 JVM 단위 테스트(`V51CrashFixTest`)로 검증한다.
 */
object EdgeToEdgePolicy {

    /** 화면 콘텐츠(헤더·시트·설정·길안내 바)에 줘야 할 패딩(px). */
    data class Padding(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /**
     * 시스템 인셋(px) → 콘텐츠 패딩(px).
     * - 위: 상태바와 디스플레이 컷아웃 중 큰 값
     * - 아래: 내비게이션 바·컷아웃·IME(키보드) 중 큰 값 — 하단 시트가 키보드에 가리지 않는다
     * - 음수(기기·API 에 따라 -1 등)는 0으로 막는다.
     */
    fun padding(
        statusBarsTop: Int,
        navigationBarsBottom: Int,
        cutoutTop: Int = 0,
        cutoutBottom: Int = 0,
        left: Int = 0,
        right: Int = 0,
        imeBottom: Int = 0
    ): Padding = Padding(
        left = left.coerceAtLeast(0),
        top = maxOf(statusBarsTop, cutoutTop, 0),
        right = right.coerceAtLeast(0),
        bottom = maxOf(navigationBarsBottom, cutoutBottom, imeBottom, 0)
    )
}
