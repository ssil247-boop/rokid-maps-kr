package com.rokid.hud.phone

/**
 * v2.23: 길안내 시작·종료 음성 안내를 **정확히 한 번씩만** 만들어 내는 상태 기계.
 *
 * 사용자 요청: "내비앱 내비 길안내 시작시 길안내시작합니다. 음성으로 길안내 마칩니다. 음성으로 안내해줘"
 *
 * - 시작: 경로 탐색이 끝나 실제 안내가 시작될 때(차량·도보·대중교통 공통) 한 번만 → [START_TEXT]
 * - 종료: **안내가 진행 중이던 상태**에서 끝날 때(목적지 도착·폰 `중지`·안경 `경로 취소`·음성 `종료`) 한 번만 → [END_TEXT]
 * - 경로 재계산(리라우팅)·경유지 추가로 경로가 다시 계산되는 것은 "시작"이 아니므로 다시 읽지 않는다.
 * - 도착 뒤에 오는 `중지`처럼 이미 끝난 상태의 정지는 다시 읽지 않는다(중복 발화 방지).
 *
 * Android 의존성이 없어 JVM 단위 테스트에서 그대로 검증한다(`GuidanceVoiceTest`, `GuidanceVoiceSimulationTest`).
 */
class GuidanceVoice {

    companion object {
        /** 안내 시작 때 읽는 문장 */
        const val START_TEXT = "길안내를 시작하겠습니다."

        /** 안내가 끝날 때 읽는 문장 — 사용자가 중지·취소한 경우 */
        const val END_TEXT = "길안내를 마칩니다."

        /** v2.24 → v3.6: 목적지 도착 안내 — `도착하였습니다.` (집·회사는 별도 문구, [ArrivalSpeechPolicy]) */
        const val ARRIVAL_TEXT = ArrivalSpeechPolicy.DEFAULT_TEXT

        /** v2.24: 목적지 도착으로 안내를 끝낼 때 읽는 문장 — 도착 안내 뒤에 이어 읽는다. */
        const val ARRIVAL_END_TEXT = "안내를 종료합니다."
    }

    /**
     * "시작합니다"를 읽은 뒤 아직 "마칩니다"를 읽지 않은 상태인지.
     * 위치 콜백 스레드(도착 판정)와 메인 스레드(중지 버튼)가 함께 만지므로 `@Volatile`.
     */
    @Volatile
    var isActive = false
        private set

    /**
     * 안내가 실제로 시작됐다.
     * @return 이번에 시작 음성을 읽어야 하면 [START_TEXT], 이미 안내 중이었으면 null.
     */
    @Synchronized
    fun onGuidanceStarted(): String? {
        if (isActive) return null
        isActive = true
        return START_TEXT
    }

    /**
     * 안내가 끝났다(도착·중지·취소).
     *
     * @param arrival 목적지에 **도착**해서 끝났는지. 도착이면 [ARRIVAL_END_TEXT]("안내를 종료합니다."),
     *   사용자가 중지·취소했으면 [END_TEXT]("길안내를 마칩니다.")를 읽는다.
     * @return 이번에 종료 음성을 읽어야 하면 그 문장, 이미 끝난 상태였으면 null.
     */
    @Synchronized
    fun onGuidanceEnded(arrival: Boolean = false): String? {
        if (!isActive) return null
        isActive = false
        return if (arrival) ARRIVAL_END_TEXT else END_TEXT
    }

    /** 소리 없이 안내 상태만 초기화한다(서비스 종료·연결 해제 등). */
    @Synchronized
    fun reset() {
        isActive = false
    }
}
