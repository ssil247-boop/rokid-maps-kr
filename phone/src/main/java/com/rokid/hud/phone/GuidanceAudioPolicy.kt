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
}
