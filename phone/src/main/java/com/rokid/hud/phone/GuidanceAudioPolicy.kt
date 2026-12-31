package com.rokid.hud.phone

/**
 * v3.4 **길안내 음성 TTS 큐 규칙** — `길안내를 시작하겠습니다.` 같은 시작 안내를 읽는 동안
 * 바로 뒤에 오는 음성(대중교통 `도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요.`,
 * 도보 안내 등)이 `TextToSpeech.QUEUE_FLUSH` 로 끊기지 않고 **이어서** 읽히도록 결정한다.
 *
 * 사용자 확인 요청(2026-12-18): *"음성으로 안내해야해"* — 실제 주행 경로
 * (`NavigationManager` → `HudStreamingService` → `MainActivity` → `BluetoothAudioRouter`)과
 * 가상 테스트(`NavigationDemoPlayer` → `onDemoVoice`) 양쪽에서 같은 규칙을 쓴다.
 *
 * - 시작 안내(notice)를 읽는 중이면 → `ADD` (현재 문장을 끊지 않고 큐에 쌓는다)
 * - 아니면 → `FLUSH` (최신 문장을 바로 읽는다)
 * - 가상 테스트에서 `길안내를 시작하겠습니다.` 로 시작하는 음성은 notice 로 읽어(FLUSH + noticePlaying),
 *   바로 다음 구간 음성이 시작 안내를 끊지 못하게 한다.
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`GuidanceAudioPolicyTest`)로 검증한다.
 */
object GuidanceAudioPolicy {

    /** TextToSpeech 큐 방식 */
    enum class Queue { FLUSH, ADD }

    /** 안내 시작·종료 음성을 읽는 중인지에 따른 뒤따르는 음성의 큐 방식. */
    fun queueForFollowUp(noticePlaying: Boolean): Queue =
        if (noticePlaying) Queue.ADD else Queue.FLUSH

    /**
     * 가상 테스트 음성을 안내 시작 음성(notice)으로 읽어야 하는지 —
     * `길안내를 시작하겠습니다.` 로 시작하면 그 문장(과 이어 붙은 승차 안내)을 notice 로 읽는다.
     */
    fun demoVoiceAsNotice(text: String): Boolean =
        text.trimStart().startsWith(GuidanceVoice.START_TEXT)

    /** 가상 테스트 음성의 큐 방식 — notice 로 읽는 첫 음성은 FLUSH, 이후는 notice 재생 여부를 따른다. */
    fun demoQueue(text: String, noticePlaying: Boolean): Queue =
        if (demoVoiceAsNotice(text)) Queue.FLUSH else queueForFollowUp(noticePlaying)

    /**
     * v3.5: 대중교통 실시간 도착 예정 안내인가 —
     * `약 3분 후 72번 버스 도착 예정입니다.` · `약 2분 후 1호선 인천 방면 열차 도착 예정입니다.`
     */
    fun isTransitArrivalVoice(text: String): Boolean = text.contains("도착 예정입니다")

    /**
     * v3.5: 실시간 도착 예정 안내의 TTS 큐 방식 — 정류장/역 도착·승차 안내 등
     * 앞서 읽던 문장을 끊지 않도록 **항상 `QUEUE_ADD`** 로 이어 읽는다.
     */
    fun transitArrivalQueue(): Queue = Queue.ADD

    /**
     * v3.7: 대중교통 자동 승차 확인 안내인가 —
     * `72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.` · `1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.`
     */
    fun isAutoBoardingVoice(text: String): Boolean = text.contains(TransitAutoBoardingRules.CONFIRM_MARK)

    /**
     * v3.7: 자동 승차 확인 안내의 TTS 큐 방식 — 바로 앞의 승차 안내·실시간 도착 안내를
     * 끊지 않도록 **항상 `QUEUE_ADD`** 로 이어 읽는다.
     */
    fun autoBoardingQueue(): Queue = Queue.ADD

    /**
     * v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 임박 회전 안내 문장인가 — `잠시 후`·`곧`·`지금` 또는
     * 거리 문구가 150m 이하(`약 100미터 앞…`)인 회전 안내. 이런 안내가 읽히는 중에는 경고가 끊지 않는다.
     */
    fun isImminentTurnAnnouncement(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (t.contains("잠시 후") || t.contains("곧 ") || t.contains("지금 ")) return true
        val m = Regex("(\\d{1,4})\\s*(?:미터|m)").find(t) ?: return false
        val d = m.groupValues[1].toIntOrNull() ?: return false
        return d <= IMMINENT_TURN_M
    }

    /** v0.86: 임박 회전 안내로 보는 거리 상한(m) */
    const val IMMINENT_TURN_M = 150

    /**
     * v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): **경고(카메라·과속 등) 발화의 선점(queue) 규칙**.
     *  - 시작·종료 안내(notice)나 임박 회전 안내가 발화 중이면 → `ADD`(끝나고 이어 읽어 중간 절단·미재낭독 방지)
     *  - 그 밖(멀리 있는 회전 안내·조용한 상태) → `FLUSH`(경고를 즉시 읽는다)
     */
    fun alertPreemptQueue(noticePlaying: Boolean, imminentTurnSpeaking: Boolean): Queue =
        if (noticePlaying || imminentTurnSpeaking) Queue.ADD else Queue.FLUSH

    /**
     * v0.90 (#8 TRANSIT-TRANSFER-VOICE-MERGE-01): 대중교통 환승 도보 진입 안내인가 —
     * `도보로 240미터 이동해 …`, `도보로 … 이동하면 목적지입니다.`, `환승 …` 같은 도보 전환 안내.
     */
    fun isTransitTransferVoice(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        return (t.startsWith("도보로") && (t.contains("승차") || t.contains("목적지") || t.contains("환승"))) ||
            t.contains("환승 도보")
    }

    /**
     * v0.90 (#8): 환승 도보 진입 안내의 TTS 큐 방식 — 앞서 읽던 하차 안내가 아직 발화 중이면
     * `QUEUE_ADD` 로 이어 읽어 끊지 않는다(그 밖에는 FLUSH).
     */
    fun transitTransferQueue(speakingNow: Boolean): Queue = if (speakingNow) Queue.ADD else Queue.FLUSH

    /** v0.86: 도착 안내(도착하였습니다·집/회사 도착·안내를 종료합니다) — 절대 뒤로 밀리면 안 되므로 항상 FLUSH. */
    fun isArrivalVoice(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        return t.contains("도착하였습니다") || t.contains("도착했습니다") ||
            t == GuidanceVoice.ARRIVAL_END_TEXT || t == ArrivalSpeechPolicy.END_TEXT
    }

    /**
     * v0.92 (OPT-09 IMMINENT-CHAIN-QUEUE-ADD-01): **임박 회전 안내가 발화 중이고 다음도 임박 회전 안내면 `ADD`** —
     * 짧은 연속 회전에서 뒤따르는 시점 안내가 앞 문장(`우회전입니다.`)을 `FLUSH` 로 자르지 않게 한다.
     * 일반 간격(앞 안내가 임박 회전이 아니거나 조용할 때)은 기존처럼 `FLUSH` (최신 안내 우선).
     */
    fun imminentGuidanceQueue(speaking: Boolean, imminent: Boolean): Queue =
        if (speaking && imminent) Queue.ADD else Queue.FLUSH
}
