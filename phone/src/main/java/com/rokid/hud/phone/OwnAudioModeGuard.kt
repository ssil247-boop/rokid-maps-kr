package com.rokid.hud.phone

/**
 * v6.2 (음성 무음 원인 ①·②): **자체 오디오 모드(own) 공유 가드** — 순수 Kotlin(JVM 테스트 대상).
 *
 * v6.1에서 `BluetoothAudioRouter`·`VoiceNavigator`·`VoiceFieldReporter` 가 각자
 * `AudioManager.mode = MODE_IN_COMMUNICATION` 을 직접 잡고 풀었다. 그러면 라우터의
 * `OnModeChangedListener`(비동기, mainExecutor) 콜백이 `applyingOwnMode` 가 이미 풀린 뒤에 도착해
 * **우리 자체 SCO/TTS 라우팅을 외부 VoIP 통화(`externalVoipMode=true`)로 오인해 래치** →
 * 이후 모든 TTS·차임이 영구 무음이 됐다.
 *
 * - 세 모듈 모두 `acquire()`/`release()` 로 이 가드에 own 변경을 알린다.
 * - 라우터 리스너는 `recentlyChanged(nowMs)` (콜백 지연 400ms 창) 이면 외부 VoIP 로 보지 않는다.
 * - `inCallOrRinging()` 은 "우리가 잡은 게 아닌 통화 모드"를 이전 프로세스가 남긴
 *   **스테일 모드**로 보고 차단하지 않는다(외부 VoIP 래치가 있을 때만 차단).
 */
object OwnAudioModeGuard {
    /** own 모드 변경 직후 이 시간(ms) 안에 도착한 OnModeChangedListener 콜백은 지연 콜백으로 본다. */
    const val CALLBACK_RACE_WINDOW_MS = 400L

    const val MODE_NORMAL = 0
    const val MODE_RINGTONE = 1
    const val MODE_IN_CALL = 2
    const val MODE_IN_COMMUNICATION = 3

    @Volatile private var heldCount: Int = 0
    @Volatile private var lastOwnChangeMs: Long = 0L

    /** 우리가 SCO/TTS/음성인식용으로 통화 모드를 잡았음을 알린다. */
    fun acquire(nowMs: Long) {
        heldCount++
        lastOwnChangeMs = nowMs
    }

    /** 잡았던 통화 모드를 해제했음을 알린다. */
    fun release(nowMs: Long) {
        if (heldCount > 0) heldCount--
        lastOwnChangeMs = nowMs
    }

    fun isHeld(): Boolean = heldCount > 0

    fun heldCount(): Int = heldCount

    fun lastChangeMs(): Long = lastOwnChangeMs

    /** 최근 own 변경(해제 포함) 뒤 콜백 지연 창 안인가. */
    fun recentlyChanged(nowMs: Long, windowMs: Long = CALLBACK_RACE_WINDOW_MS): Boolean =
        lastOwnChangeMs > 0L && nowMs >= lastOwnChangeMs && nowMs - lastOwnChangeMs <= windowMs

    /**
     * 지금 통화 모드를 우리가 잡아도 되는가.
     * - IN_CALL·RINGTONE: 절대 덮지 않는다(진짜 통화·벨소리).
     * - IN_COMMUNICATION: 우리가 이미 잡았으면 그대로, 아니면 이전 프로세스가 남긴 스테일 모드로 보고
     *   회수한다(외부 VoIP 통화가 실제로 있으면 라우터의 `inCallOrRinging` 게이트가 TTS를 막는다).
     */
    fun canTakeCommunicationMode(currentMode: Int, externalVoipActive: Boolean = false): Boolean = when (currentMode) {
        MODE_IN_CALL, MODE_RINGTONE -> false
        MODE_IN_COMMUNICATION -> !externalVoipActive
        else -> true
    }

    /**
     * OnModeChangedListener 가 알려 준 [mode] 를 외부 VoIP 통화 시작으로 볼지.
     * - 우리가 잡았거나 own 변경 직후(지연 콜백 창)면 아니다.
     */
    fun isExternalVoipTransition(mode: Int, ownCommunicationMode: Boolean, nowMs: Long): Boolean {
        if (mode != MODE_IN_COMMUNICATION) return false
        if (ownCommunicationMode || isHeld()) return false
        if (recentlyChanged(nowMs)) return false
        return true
    }

    /** 테스트 초기화. */
    fun resetForTest() {
        heldCount = 0
        lastOwnChangeMs = 0L
    }
}
