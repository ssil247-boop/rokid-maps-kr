package com.rokid.hud.shared.guide

/**
 * v6.3 (지시 6·8): **안경 경로·안내 누락 복구 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 폰이 길안내 중(`guideActive`, `guideSeq>0`)이라고 알려 왔는데 안경에 경로선(`waypoints`)이나
 * 안내 문구(`instruction`)가 비어 있으면 `resync` 를 보내 폰이 가진 경로·스텝을 다시 받는다.
 * 무한 요청을 막기 위해 최소 간격(3초)·최대 횟수(5회)를 둔다. 데이터가 돌아오면 다시 무장한다.
 */
object GuideResyncPolicy {

    /** 같은 이유로 다시 요청하기까지의 최소 간격(ms) */
    const val MIN_INTERVAL_MS = 3_000L
    /** 연속 요청 상한 — 초과하면 폰·BT 상태를 의심하고 잠시 멈춘다 */
    const val MAX_ATTEMPTS = 5

    /** 안경 화면에 표시할 경로·안내가 빠졌는지 */
    fun isMissing(waypoints: Int, instructionBlank: Boolean): Boolean =
        waypoints < 2 || instructionBlank

    /**
     * resync 요청을 보낼지.
     * @param guideActive 폰의 State 가 길안내 중이라고 알려 왔는지
     * @param guideSeq 폰의 경로·안내 세대 번호(0 = 구버전 폰 → 요청하지 않음)
     * @param waypoints 안경이 가진 경로 포인트 수
     * @param instructionBlank 현재 안내 문구가 비었는지
     * @param lastRequestAtMs 마지막 resync 요청 시각(0 = 없음)
     * @param nowMs 지금 시각
     * @param attempts 이번 누락 동안의 연속 요청 횟수
     */
    fun shouldRequest(
        guideActive: Boolean,
        guideSeq: Int,
        waypoints: Int,
        instructionBlank: Boolean,
        lastRequestAtMs: Long,
        nowMs: Long,
        attempts: Int
    ): Boolean {
        if (!guideActive || guideSeq <= 0) return false
        if (!isMissing(waypoints, instructionBlank)) return false
        if (attempts >= MAX_ATTEMPTS) return false
        if (lastRequestAtMs > 0L && nowMs - lastRequestAtMs in 0 until MIN_INTERVAL_MS) return false
        return true
    }

    /** 데이터가 돌아오면 요청 횟수를 초기화할지 */
    fun shouldResetAttempts(waypoints: Int, instructionBlank: Boolean): Boolean =
        !isMissing(waypoints, instructionBlank)
}
