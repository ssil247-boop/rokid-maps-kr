package com.rokid.hud.phone

/**
 * v4.5: **스트리밍 버튼 · `길안내 시작` 버튼 상태 정책**(순수 함수만 두어 JVM 단위 테스트로 전 흐름을 검증한다).
 *
 * 배경(실기기 피드백):
 * - v4.4 는 스트리밍 버튼(`btnStart`)을 설정 패널(펌업 탭) 안으로 옮겼다. 설정 창을 닫고 지도로 나오면
 *   스트리밍 상태가 보이지 않았고, 화면이 다시 만들어지거나 서비스 연결이 어긋나면 `streaming` 이
 *   false 로 시작해 "스트리밍이 자동으로 해제"된 것처럼 보였다.
 * - `길안내 시작`(`btnNavigate`)은 `startNavigation()` 에서 **서비스·내비게이션 매니저가 준비됐는지
 *   확인하지 않고** 곧바로 비활성화했다. 준비가 안 된 채 호출되면 응답 콜백이 오지 않아 버튼이
 *   영영 눌리지 않았다.
 *
 * 이 파일은 그 두 상태를 명시적인 상태 기계로 고정한다:
 *   OFF ──(버튼)──▶ CONNECTING ──(서비스 바인드+준비)──▶ ON
 *   ON  ──(버튼/연결 해제)──▶ OFF
 *   `길안내 시작` 은 (목적지 있음 · 스트리밍 요청됨 · 서비스 바인드 · 서비스/내비 매니저 준비 · 대기 아님)
 *   일 때만 실제로 출발시키고, 그 밖의 경우에는 **버튼을 비활성화하지 않는다**.
 */
object StreamingControlPolicy {
    /** 스트리밍 시작 요청 후 서비스 바인드가 이 시간 안에 오지 않으면 연결 중 상태를 거둔다. */
    const val CONNECT_TIMEOUT_MS = 5_000L

    enum class State { OFF, CONNECTING, ON }
    enum class Action { START, STOP }

    /** 사용자 요청(버튼을 눌러 켠 의도) · 서비스 바인드 · 서비스 인스턴스 준비 여부로 화면 상태를 결정한다. */
    fun state(requested: Boolean, bound: Boolean, serviceReady: Boolean): State = when {
        !requested -> State.OFF
        bound && serviceReady -> State.ON
        else -> State.CONNECTING
    }

    fun actionFor(state: State): Action = if (state == State.OFF) Action.START else Action.STOP

    fun isOn(state: State): Boolean = state == State.ON

    /**
     * v5.2 (#4): `스트리밍 ON/OFF` 문구를 **`ROKID 연결`** 로 통일 —
     * OFF `🔗 ROKID 연결` / 연결 중 `🔗 ROKID 연결 중…` / ON `🔗 ROKID 연결됨`.
     *
     * v6.4.1: 폰 서버만 켜졌고(clients.size == 0) 안경 소켓이 없을 때는 초록 **`🔗 ROKID 연결됨`** 을
     *   보이지 않는다 — `⏳ 안경 대기 (0대)`(주황), 실제 안경이 붙어 `size > 0` 일 때만 초록 `🔗 안경 연결됨 (N대)`.
     */
    fun chipLabel(state: State, glassesClients: Int = 0): String = when (state) {
        State.OFF -> "🔗 ROKID 연결"
        State.CONNECTING -> "🔗 ROKID 연결 중…"
        State.ON -> if (glassesClients > 0) "🔗 안경 연결됨 (${glassesClients}대)" else "⏳ 안경 대기 (0대)"
    }

    fun chipBackgroundColor(state: State, glassesClients: Int = 0): Int = when (state) {
        State.OFF -> 0xFF252A2E.toInt()
        State.CONNECTING -> 0xFFFFB74D.toInt()
        // v6.4.1: 초록은 실제 안경 소켓이 붙었을 때만. 서버만 켜진 대기 상태는 주황.
        State.ON -> if (glassesClients > 0) 0xFF00E676.toInt() else 0xFFFFB74D.toInt()
    }

    fun chipTextColor(state: State, glassesClients: Int = 0): Int = when (state) {
        State.OFF -> 0xFFB0BEC5.toInt()
        State.CONNECTING -> 0xFF000000.toInt()
        State.ON -> 0xFF000000.toInt()
    }

    /** 메인 시트 맨 아래 상태 한 줄. */
    fun statusLine(state: State, glassesClients: Int = 0): String = when (state) {
        State.ON -> if (glassesClients > 0) "🔗 안경 연결됨 (${glassesClients}대) — 목적지를 검색하세요"
        else "⏳ 안경 대기 (0대) — 안경 앱을 켜 주세요"
        State.CONNECTING -> "ROKID 연결 중…"
        State.OFF -> "ROKID 연결 꺼짐 — 위쪽 🔗 ROKID 연결 버튼을 누르세요"
    }

    /** v6.4.1: 메인 화면 하단에 항상 보여 주는 `안경전송 N대 · 연결 단계` 한 줄. */
    fun linkStageLine(clients: Int, stageLabel: String = ""): String {
        val n = clients.coerceAtLeast(0)
        val stage = stageLabel.trim().ifBlank { if (n > 0) "연결됨·대기" else "안경 미연결" }
        return "안경전송 ${n}대 · $stage"
    }

    /** 설정 패널(펌업 탭)에 남기는 읽기 전용 상태 문구 — 버튼 중복을 두지 않는다. */
    fun settingsStatusLabel(state: State, glassesClients: Int = 0): String = when (state) {
        State.ON -> if (glassesClients > 0) "🔗 안경 연결됨 (${glassesClients}대) — 메인 화면 위쪽 🔗 버튼에서 끌 수 있습니다"
        else "⏳ 안경 대기 (0대) — 메인 화면 위쪽 🔗 버튼으로 끌 수 있습니다 · 안경 앱을 켜면 자동으로 붙습니다"
        State.CONNECTING -> "🔗 ROKID 연결 중… — 잠시만 기다려 주세요"
        State.OFF -> "🔗 ROKID 연결 꺼짐 — 메인 화면 위쪽 🔗 버튼에서 켤 수 있습니다"
    }

    /** 설정 패널 안경 상태 줄 — 지금 연결된 상태인지 한눈에 보여 준다. */
    fun glassesStatusText(savedName: String?, batteryPct: Int, state: State, glassesClients: Int = 0): String {
        val batt = if (batteryPct in 0..100) " · 배터리 ${batteryPct}%" else ""
        return when (state) {
            State.ON -> when {
                glassesClients > 0 -> if (savedName != null) "연결됨: $savedName$batt" else "안경 연결됨$batt"
                else -> if (savedName != null) "안경 대기 (0대 · 페어링: $savedName)$batt" else "안경 대기 (0대)$batt"
            }
            State.CONNECTING -> if (savedName != null) "안경 연결 중… (페어링: $savedName)$batt" else "안경 연결 중…"
            State.OFF -> if (savedName != null) "안경 미연결 (페어링: $savedName)$batt" else "안경 미연결"
        }
    }

    /** 시작 요청 뒤 연결 중 상태가 너무 오래 머문 경우. */
    fun shouldGiveUpConnecting(
        requested: Boolean,
        bound: Boolean,
        elapsedMs: Long,
        timeoutMs: Long = CONNECT_TIMEOUT_MS
    ): Boolean = requested && !bound && elapsedMs >= timeoutMs

    /** 화면 재생성 등으로 바인드만 잃었는데 서비스는 살아 있을 때 — 상태를 되살리고 다시 바인드한다. */
    fun shouldRestoreOnResume(bound: Boolean, bindingRequested: Boolean, serviceRunning: Boolean): Boolean =
        !bound && !bindingRequested && serviceRunning

    /** 서비스가 이미 끝났는데 요청만 남아 있는 경우 — 충분히 기다린 뒤에는 OFF 로 정리한다. */
    fun shouldResetOnResume(
        requested: Boolean,
        bound: Boolean,
        bindingRequested: Boolean,
        serviceRunning: Boolean,
        elapsedMs: Long,
        timeoutMs: Long = CONNECT_TIMEOUT_MS
    ): Boolean = requested && !bound && !bindingRequested && !serviceRunning && elapsedMs >= timeoutMs
}

/**
 * v4.5: `길안내 시작` 버튼 활성화·클릭 가드 규칙.
 *
 * - 버튼 비활성화는 **실제로 출발을 접수했을 때만**(대기 중) 한다.
 * - 스트리밍이 꺼져 있거나 서비스 연결이 아직 준비되지 않았으면 버튼을 그대로 살려 두고 안내만 띄운다.
 *   (v4.4 는 서비스가 준비되기 전에 비활성화부터 해서, 응답이 없는 동안 버튼이 영영 잠겼다.)
 * - 응답이 [ROUTE_START_TIMEOUT_MS] 안에 오지 않으면 대기 상태를 풀고 다시 누를 수 있게 한다.
 */
object NavStartPolicy {
    /** `길안내 시작` 을 누른 뒤 경로 계산 응답(성공·오류)을 기다리는 최대 시간. */
    const val ROUTE_START_TIMEOUT_MS = 12_000L

    enum class Decision { NO_DESTINATION, ALREADY_PENDING, NEEDS_STREAMING, SERVICE_NOT_READY, START }

    fun isButtonEnabled(hasDestination: Boolean, pending: Boolean): Boolean = hasDestination && !pending

    fun decide(
        hasDestination: Boolean,
        streamingRequested: Boolean,
        bound: Boolean,
        serviceReady: Boolean,
        navigationManagerReady: Boolean,
        pending: Boolean
    ): Decision = when {
        !hasDestination -> Decision.NO_DESTINATION
        pending -> Decision.ALREADY_PENDING
        !streamingRequested -> Decision.NEEDS_STREAMING
        !(bound && serviceReady && navigationManagerReady) -> Decision.SERVICE_NOT_READY
        else -> Decision.START
    }

    /** 안내하지 않는 결정일 때 보여 줄 토스트(사용자가 다음에 할 일을 알 수 있게). */
    fun guardMessage(decision: Decision, streamingRequested: Boolean): String? = when (decision) {
        Decision.NEEDS_STREAMING -> "먼저 ROKID 연결을 켜세요 — 화면 위쪽 🔗 ROKID 연결 버튼"
        Decision.SERVICE_NOT_READY ->
            if (streamingRequested) "ROKID 연결 준비 중입니다 — 잠시 후 다시 눌러 주세요"
            else "먼저 ROKID 연결을 켜세요 — 화면 위쪽 🔗 ROKID 연결 버튼"
        else -> null
    }

    /** 경로 계산 응답이 시간 안에 오지 않았는지. */
    fun isStale(startedAtMs: Long, nowMs: Long, timeoutMs: Long = ROUTE_START_TIMEOUT_MS): Boolean =
        startedAtMs > 0L && nowMs - startedAtMs >= timeoutMs

    /** 타임아웃 시 안내 문구. */
    fun timeoutNotice(): String = "경로 계산 응답이 없습니다 — 다시 [길안내 시작]을 눌러 주세요"
}
