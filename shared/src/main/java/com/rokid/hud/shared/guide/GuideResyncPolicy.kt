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
    /** 연속 요청 상한 — 초과하면 빠른 재시도는 멈추고 느린 재시도로 바꾼다 */
    const val MAX_ATTEMPTS = 5
    /** v6.4: 빠른 재시도 상한을 넘긴 뒤에도 포기하지 않고 이 간격(ms)으로 계속 요청한다 */
    const val SLOW_RETRY_INTERVAL_MS = 15_000L
    /** v6.4: 마지막으로 resync 를 보낸 안내 세대 번호 — 바뀌면(새 경로·안내) 시도를 처음부터 다시 센다 */
    const val GUIDE_SEQ_UNKNOWN = -1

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

    /**
     * v6.4: 5회를 넘겨도 포기하지 않는다 — 15초 간격 느린 재시도로 계속 요청하고,
     * 폰의 안내 세대 번호([guideSeq])가 바뀌면(새 경로·재안내) 시도를 처음부터 다시 센다.
     * (v6.3 은 5회 뒤 영구히 멈춰 경로가 늦게 오면 안경이 '대기' 화면에 남았다)
     */
    fun shouldRequestV64(
        guideActive: Boolean,
        guideSeq: Int,
        waypoints: Int,
        instructionBlank: Boolean,
        lastRequestAtMs: Long,
        nowMs: Long,
        attempts: Int,
        lastGuideSeq: Int = GUIDE_SEQ_UNKNOWN
    ): Boolean {
        if (!guideActive || guideSeq <= 0) return false
        if (!isMissing(waypoints, instructionBlank)) return false
        val seqChanged = lastGuideSeq != GUIDE_SEQ_UNKNOWN && guideSeq != lastGuideSeq
        val effectiveAttempts = if (seqChanged) 0 else attempts
        val interval = if (effectiveAttempts >= MAX_ATTEMPTS) SLOW_RETRY_INTERVAL_MS else MIN_INTERVAL_MS
        if (lastRequestAtMs > 0L && nowMs - lastRequestAtMs in 0 until interval) return false
        return true
    }

    /** v6.4: 데이터가 돌아오거나 세대 번호가 바뀌면 시도 횟수를 0 으로 되돌릴지 */
    fun shouldResetAttemptsV64(waypoints: Int, instructionBlank: Boolean, guideSeq: Int, lastGuideSeq: Int): Boolean =
        !isMissing(waypoints, instructionBlank) || (lastGuideSeq != GUIDE_SEQ_UNKNOWN && guideSeq != lastGuideSeq)
}

/**
 * v6.4: **안경 화면의 연결 상태 3분류 + 짧은 BT 배지 문구** — 순수 Kotlin(JVM 테스트 대상).
 *
 * v6.3 실사용에서 안경이 `안전운전 중`/`대기 중`에 머물러 "연결이 안 된 것인지, 폰이 대기 중인지,
 * 안내는 시작됐는데 경로가 안 온 것인지"를 구분할 수 없었다. 세 상태를 분명히 나눈다:
 *  - `연결 안 됨`   : 폰과 BT SPP 가 연결되지 않음
 *  - `폰 대기 중`   : 연결은 됐고 폰이 아직 길안내 중이 아님(안전운전)
 *  - `경로 수신 대기`: 폰이 길안내 중이라고 알렸지만 경로·안내 문구가 아직 안경에 도착하지 않음
 */
object HudLinkStatusPolicy {

    enum class IdleState { DISCONNECTED, NO_RESPONSE, PHONE_WAITING, ROUTE_WAITING }

    /**
     * v6.4.1: [handshakeFailed] = BT 소켓은 붙었지만 3초 안에 폰의 유효 JSON 이 오지 않아 닫은 직후.
     * 엉뚱한 채널에 붙어 '폰 대기 중'으로 보이던 가짜 연결을 `서버 미응답`으로 구분한다.
     */
    fun idleState(
        btConnected: Boolean,
        guideActive: Boolean,
        waypoints: Int,
        instructionBlank: Boolean,
        handshakeFailed: Boolean = false
    ): IdleState =
        when {
            !btConnected && handshakeFailed -> IdleState.NO_RESPONSE
            !btConnected -> IdleState.DISCONNECTED
            guideActive && (waypoints < 2 || instructionBlank) -> IdleState.ROUTE_WAITING
            else -> IdleState.PHONE_WAITING
        }

    /** 가운데 구역 큰 상태 문구 */
    fun idleLabel(
        btConnected: Boolean,
        guideActive: Boolean,
        waypoints: Int,
        instructionBlank: Boolean,
        handshakeFailed: Boolean = false
    ): String =
        when (idleState(btConnected, guideActive, waypoints, instructionBlank, handshakeFailed)) {
            IdleState.DISCONNECTED -> "연결 안 됨"
            IdleState.NO_RESPONSE -> "서버 미응답"
            IdleState.ROUTE_WAITING -> "경로 수신 대기"
            IdleState.PHONE_WAITING -> "폰 대기 중"
        }

    /** 하단 상태줄 짧은 BT 배지 문구 — 480px 폭에서 9px 글씨로 62px 안에 들어간다 */
    fun btBadge(btConnected: Boolean, handshakeFailed: Boolean = false): String = when {
        btConnected -> "BT 연결"
        handshakeFailed -> "BT 미응답"
        else -> "BT 끊김"
    }

    /** 연결 상태 보조 한 줄(폰 대기 중 아래) */
    fun idleHint(
        btConnected: Boolean,
        guideActive: Boolean,
        waypoints: Int,
        instructionBlank: Boolean,
        handshakeFailed: Boolean = false
    ): String =
        when (idleState(btConnected, guideActive, waypoints, instructionBlank, handshakeFailed)) {
            IdleState.DISCONNECTED -> "폰 앱에서 안경 연결을 확인하세요"
            IdleState.NO_RESPONSE -> "폰 앱을 다시 열어 주세요"
            IdleState.ROUTE_WAITING -> "경로·안내 다시 요청 중"
            IdleState.PHONE_WAITING -> "안전운전 · 탭: 음성 목적지"
        }
}

/**
 * v6.4: **폰 앱에 표시하는 안경 BT 연결 단계 진단 문구** — 순수 Kotlin(JVM 테스트 대상).
 *  - `안경 미연결`            : SPP 클라이언트 0대
 *  - `연결됨·대기`            : 연결됐고 길안내 전
 *  - `연결됨·경로 계산 중`     : 안내 중인데 아직 경로를 보내지 못함
 *  - `경로 전송 완료 Npt`     : 경로(웨이포인트 N개)·안내 문구 전송 완료
 */
object GlassesLinkStagePolicy {

    fun stageLabel(
        clients: Int,
        guideActive: Boolean,
        routePoints: Int,
        routeSentAtMs: Long,
        stepInstrLen: Int,
        resyncCount: Int = 0
    ): String {
        if (clients <= 0) return "안경 미연결"
        if (!guideActive) return "연결됨·대기"
        if (routeSentAtMs <= 0L || routePoints < 2) return "연결됨·경로 계산 중"
        val base = "경로 전송 완료 ${routePoints}pt"
        val withStep = if (stepInstrLen > 0) "$base · 안내 ${stepInstrLen}자" else base
        return if (resyncCount > 0) "$withStep · resync ${resyncCount}회" else withStep
    }
}
