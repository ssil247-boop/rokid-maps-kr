package com.rokid.hud.shared.guide

/**
 * v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): **펌업(덮어쓰기 업데이트) 직후 첫 실행 TTS 무음 방지 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 발니님 실기기 제보(2026-12-28 06:00): *"업데이트 후 첫 실행·길안내 시작 시 음성 안내가 안 나옴"*.
 *
 * 원인: 앱이 업데이트로 새 프로세스가 되면 `MainActivity.onCreate` → `BluetoothAudioRouter.init()` 이
 * `TextToSpeech(context, this)` 를 **비동기로** 만들고 `ttsReady=false` 인 채로 돌아간다.
 * 사용자가 곧바로 길안내를 시작하면 `"길안내를 시작합니다."` 발화가 초기화 완료 전에 도착하는데,
 * 기존 코드는
 *   ① `ensureTtsAlive()` 가 아직 초기화 중인 엔진을 shutdown 하고 새로 만들어 버렸고(초기화 레이스),
 *   ② `prepareSpeech()` 가 `ttsReady=false` 라며 그 발화를 **버렸다**(큐잉 없음).
 * 그래서 첫 시작 멘트(그리고 바로 뒤 첫 회전 안내까지)가 통째로 유실됐다.
 *
 * 해결 규칙(이 파일):
 *  - **초기화 중(init 요청 뒤 [INIT_GRACE_MS] 안, onInit 전)** 에는 엔진을 재생성하지 않는다([isInitializing]).
 *  - 초기화 중 들어온 발화는 **버리지 않고 [PendingSpeechQueue] 에 넣어 두었다가** onInit 성공 직후 순서대로 발화한다.
 *  - 대기 항목은 [PENDING_TTL_MS] 가 지나면 오래된 안내이므로 버리고, 최대 [PENDING_MAX] 개만 유지한다.
 */
object TtsInitQueuePolicy {

    /** TTS init 요청 뒤 onInit 을 기다려 주는 최대 유예(ms) — 이 안에는 엔진을 재생성하지 않는다. */
    const val INIT_GRACE_MS = 12_000L

    /** 초기화 중 대기열에 넣은 발화의 유효 시간(ms) — 이보다 오래되면 늦은 안내이므로 버린다. */
    const val PENDING_TTL_MS = 15_000L

    /** 초기화 중 보관하는 최대 발화 수(오래된 것부터 버림) */
    const val PENDING_MAX = 6

    /** TextToSpeech.QUEUE_FLUSH 값(안드로이드 상수와 같은 값 — 의존 없이 비교용) */
    const val QUEUE_FLUSH = 0

    /** TextToSpeech.QUEUE_ADD 값 */
    const val QUEUE_ADD = 1

    /** 초기화 중 보관하는 발화 한 건. */
    data class PendingUtterance(
        val text: String,
        val utteranceId: String,
        val queueMode: Int,
        val notice: Boolean = false,
        val queuedAtMs: Long
    )

    /**
     * TTS 엔진이 **아직 초기화 중**인가 — init 요청 뒤 onInit 을 기다리는 중이고 유예 시간 안일 때.
     * 이 동안 엔진을 shutdown·재생성하면 초기화가 끊겨 영영 준비되지 않는다.
     */
    fun isInitializing(ttsReady: Boolean, initRequestedAtMs: Long, nowMs: Long): Boolean {
        if (ttsReady) return false
        if (initRequestedAtMs <= 0L) return false
        val elapsed = nowMs - initRequestedAtMs
        return elapsed in 0L..INIT_GRACE_MS
    }

    /**
     * 엔진을 다시 만들어야 하는가.
     *  - 초기화 중(유예 안)이면 **절대 재생성하지 않는다**.
     *  - 아직 준비 안 됨(초기화 실패·죽음): 재시도 간격([VoiceGuidanceHealthPolicy.REINIT_COOLDOWN_MS])이 지났으면 재생성.
     *  - 준비됨: 연속 오류가 기준을 넘고 간격이 지났으면 재생성([VoiceGuidanceHealthPolicy.needsReinit]).
     */
    fun shouldReinit(
        ttsReady: Boolean,
        initializing: Boolean,
        errorStreak: Int,
        msSinceLastReinit: Long
    ): Boolean {
        if (initializing) return false
        if (!ttsReady) {
            return msSinceLastReinit == Long.MAX_VALUE || msSinceLastReinit >= VoiceGuidanceHealthPolicy.REINIT_COOLDOWN_MS
        }
        return VoiceGuidanceHealthPolicy.needsReinit(errorStreak, msSinceLastReinit)
    }

    /** 대기 발화가 아직 신선한가(초기화가 늦어도 [ttlMs] 안이면 들려준다). */
    fun isFresh(queuedAtMs: Long, nowMs: Long, ttlMs: Long = PENDING_TTL_MS): Boolean {
        if (queuedAtMs <= 0L) return false
        val age = nowMs - queuedAtMs
        return age >= 0L && age <= ttlMs
    }
}

/**
 * v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): 초기화 중 도착한 발화를 순서대로 보관하는 대기열.
 * 순수 Kotlin 이라 JVM 테스트로 검증한다.
 */
class PendingSpeechQueue(
    private val capacity: Int = TtsInitQueuePolicy.PENDING_MAX,
    private val ttlMs: Long = TtsInitQueuePolicy.PENDING_TTL_MS
) {
    private val items = ArrayList<TtsInitQueuePolicy.PendingUtterance>()

    val size: Int get() = items.size

    /** 아직 대기 중인 안내 시작(notice) 발화가 있는가 — 뒤따르는 안내를 QUEUE_ADD 로 이어 읽기 위한 판정. */
    fun hasPendingNotice(): Boolean = items.any { it.notice }

    /** 발화 추가. 같은 문장·id 중복은 무시하고, 용량을 넘으면 가장 오래된 것부터 버린다. */
    fun add(u: TtsInitQueuePolicy.PendingUtterance): Boolean {
        if (u.text.isBlank()) return false
        if (items.any { it.text == u.text && it.utteranceId == u.utteranceId }) return false
        while (items.size >= capacity.coerceAtLeast(1)) items.removeAt(0)
        items.add(u)
        return true
    }

    /** 지금 시각 기준으로 신선한 항목만 순서대로 돌려주고 대기열을 비운다. */
    fun drainFresh(nowMs: Long): List<TtsInitQueuePolicy.PendingUtterance> {
        val out = items.filter { TtsInitQueuePolicy.isFresh(it.queuedAtMs, nowMs, ttlMs) }
        items.clear()
        return out
    }

    fun clear() = items.clear()

    fun snapshot(): List<TtsInitQueuePolicy.PendingUtterance> = items.toList()
}
