package com.rokid.hud.shared.guide

/**
 * v6.0 2단계: **적응형 AR 프레임·밝기 프로필·TTS 게이트 정책** — 순수 Kotlin(JVM 테스트 대상).
 *
 * - 적응형 AR 프레임: 상태 변화가 최근에 있었으면 60fps(16ms), AR 이 보이지만 변화가 없으면
 *   15fps(66ms)로 낮춰 발열·배터리를 줄인다(Garmin/연구 벤치마킹).
 * - 밝기 프로필: 터널 안은 더 어둡게, 야간(22~06시)은 주간보다 낮추는 등급.
 * - TTS 게이트: 같은 문장 20초 중복 차단 + 일반 안내 최소 간격(1.5초).
 */
object HudAdaptivePolicy {

    /** 상태가 방금 바뀐 경우 AR 프레임 간격(ms, 약 60fps) */
    const val FRAME_MS_ACTIVE = 16L
    /** AR 이 보이지만 상태 변화가 없을 때의 프레임 간격(ms, 약 15fps) */
    const val FRAME_MS_IDLE_AR = 66L
    /** 이 시간(ms) 이상 상태 변화가 없으면 적응형 저프레임으로 내린다 */
    const val IDLE_AR_AFTER_MS = 1_200L
    /** AR 이 안 보일 때 재그리기 간격(ms) */
    const val FRAME_MS_HIDDEN = 250L

    /** onDraw 다음 프레임까지의 지연(ms) — postInvalidateDelayed 값. */
    fun arFrameDelayMs(sinceLastStateChangeMs: Long, arVisible: Boolean): Long = when {
        !arVisible -> FRAME_MS_HIDDEN
        sinceLastStateChangeMs >= IDLE_AR_AFTER_MS -> FRAME_MS_IDLE_AR
        else -> FRAME_MS_ACTIVE
    }

    /** 밝기 프로필(0..1) — 터널 < 야간 < 저녁/이른아침 < 주간 */
    const val BRIGHTNESS_DAY = 1.0f
    const val BRIGHTNESS_NIGHT = 0.72f
    const val BRIGHTNESS_TUNNEL = 0.6f

    fun brightnessFor(hourOfDay: Int, inTunnel: Boolean): Float = when {
        inTunnel -> BRIGHTNESS_TUNNEL
        hourOfDay >= 22 || hourOfDay < 6 -> BRIGHTNESS_NIGHT
        hourOfDay >= 19 || hourOfDay < 7 -> 0.85f
        else -> BRIGHTNESS_DAY
    }

    /**
     * v6.1 N-07: 임박 안내(우선순위 TTS)인가 — "지금 좌회전", "곧 우회전", "잠시 후 어린이보호구역" 처럼
     * 바로 행동해야 하는 문장은 1.5초 최소 간격에 드롭하지 않도록 게이트를 우회한다(중복만 차단).
     */
    fun isPriorityAnnouncement(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        // v6.2 S-10: "지금" 단독 시작은 "지금은 …아니라…" 같은 설명·부정 문장까지 우선 차단하므로
        //   실제 임박 행동 문형("지금 바로/지금 좌회전/지금 우회전/지금 유턴/지금 진입/지금 출발/지금 직진/지금 회전")만 인정한다.
        // v0.76 (WALK-VOICE-01): 횡단보도 직전 안내(`지금 횡단보도를 건너세요`)도 임박 안내로 우선한다.
        val nowImminent = Regex("지금\\s*(바로|좌회전|우회전|유턴|진입|출발|직진|회전|차선|합류|분기|횡단보도|건너)").containsMatchIn(t)
        val soon = Regex("(^|\\s)곧\\s*\\S").containsMatchIn(t) ||
            Regex("(^|\\s)바로\\s*(진입|출발|좌회전|우회전|유턴|회전)").containsMatchIn(t)
        return nowImminent || soon || t.contains("임박") || t.contains("잠시 후") || t.contains("잠시후")
    }

    /** v6.0 TTS 게이트 — 같은 문장 중복 차단(20초) + 일반 안내 최소 간격(1.5초). */
    class TtsGate(
        private val minGapMs: Long = DEFAULT_MIN_GAP_MS,
        private val duplicateWindowMs: Long = DEFAULT_DUPLICATE_WINDOW_MS
    ) {
        private var lastAtMs = 0L
        private var lastText = ""

        fun allow(text: String, nowMs: Long, priority: Boolean = false): Boolean {
            val t = text.trim()
            if (t.isEmpty()) return false
            if (t == lastText && lastAtMs > 0L && nowMs - lastAtMs < duplicateWindowMs) return false
            if (!priority && lastAtMs > 0L && nowMs - lastAtMs in 0 until minGapMs) return false
            lastAtMs = nowMs
            lastText = t
            return true
        }

        fun reset() {
            lastAtMs = 0L
            lastText = ""
        }

        companion object {
            const val DEFAULT_MIN_GAP_MS = 1_500L
            const val DEFAULT_DUPLICATE_WINDOW_MS = 20_000L
        }
    }
}
