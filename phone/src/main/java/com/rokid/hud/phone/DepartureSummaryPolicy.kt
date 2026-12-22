package com.rokid.hud.phone

/**
 * v5.2 (#11): **출발 시 경로 요약 생략** — 순수 정책.
 *
 * 사용자 요청(2026-12-19): *"출발시 경로요약 생략."*
 *
 * 예전에는 `길안내를 시작하겠습니다.` 뒤에 `경로 요약. 차량 경로, 총 5.2킬로미터, 약 18분. …` 를
 * 길게 읽어 첫 회전 안내가 늦어졌다. 이제 출발 직후에는 요약을 읽지 않고
 * **바로 첫 회전 안내·주행 상태로 진입**한다.
 *
 * (경로 요약 글 자체는 폰 요약 화면·안경 요약 화면에 남아 있고, 필요하면 사용자가 직접 본다.)
 */
object DepartureSummaryPolicy {
    /** 출발 시 경로 요약 TTS 를 읽는가 — v5.2 부터 항상 생략. */
    const val SKIP_DEPARTURE_SUMMARY = true

    /** 모드와 무관하게 출발 요약을 읽지 않는다. */
    fun shouldSpeakDepartureSummary(modeKey: String?): Boolean = !SKIP_DEPARTURE_SUMMARY
}
