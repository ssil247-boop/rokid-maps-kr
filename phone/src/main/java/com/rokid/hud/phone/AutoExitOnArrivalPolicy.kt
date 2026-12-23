package com.rokid.hud.phone

import kotlin.math.ceil

/**
 * v5.6: **도착 시 자동 종료 정책** — 순수 Kotlin 규칙(안드로이드 의존 없음 · JVM 단위 테스트 대상).
 *
 * 1. **트리거**
 *    - 자체 내비 모드: 목적지 도착 이벤트(`arrived` / 안내 완료).
 *    - 순정 내비 연동 모드: 알림 문구(`도착`, `목적지 도착`, `안내를 종료`, `안내 종료` 등) 또는
 *      기존 진행 중 순정 내비 알림이 **도착 문구 뒤 사라질 때**.
 *      ※ `도착 19:12` 처럼 도착 **예정 시각(ETA)** 문구는 도착이 아니다 — 제외한다.
 * 2. **5초 유예 카운트다운** ([AUTO_EXIT_DELAY_MS]) — 폰 배너·토스트와 안경 HUD 에
 *    `도착했습니다 — 5초 후 자동 종료 (취소 가능)` 를 표시한다. 취소하면 종료하지 않는다.
 * 3. 유예가 끝나면 폰 앱(스트리밍·GPS·오디오 포커스·WakeLock 해제 후 `stopSelf()` + `finishAndRemoveTask()`)과
 *    안경 앱(`finishAndRemoveTask()`)을 정리한다. **한 번 도착하면 한 번만** 발동한다.
 *
 * ※ 안드로이드 보안 정책상 타사 앱(네이버지도·티맵·카카오내비)을 다른 앱이 강제로 종료할 수는
 *    없다 — 순정 앱은 자체 안내 종료 후, 우리 앱만 정리한다.
 */
data class AutoExitCountdown(
    val active: Boolean = false,
    val triggerAtMs: Long = 0L,
    val fired: Boolean = false,
    val reason: String = ""
) {
    companion object {
        val NONE = AutoExitCountdown()
    }
}

object AutoExitOnArrivalPolicy {

    /** 도착 후 자동 종료까지의 유예 시간(ms). */
    const val AUTO_EXIT_DELAY_MS = 5000L

    const val REASON_SELF_NAV = "self_nav_arrived"
    const val REASON_MIRROR_ARRIVAL_TEXT = "mirror_arrival_text"
    const val REASON_MIRROR_NOTI_REMOVED = "mirror_noti_removed"

    /** 기본 문구 — `도착했습니다 — 5초 후 자동 종료 (취소 가능)`. */
    const val COUNTDOWN_MESSAGE = "도착했습니다 — 5초 후 자동 종료 (취소 가능)"

    /** 남은 초를 넣은 카운트다운 배너 문구. */
    fun bannerText(remainingSec: Int): String {
        val s = remainingSec.coerceAtLeast(0)
        return "도착했습니다 — ${s}초 후 자동 종료 (취소 가능)"
    }

    // 도착 예정 시각(ETA) 문구 — `도착 19:12`, `오후 7:12 도착` 은 도착이 아니다.
    private val ETA_AFTER_ARRIVE = Regex("도착\\s*(?:예정\\s*)?(?:(?:오전|오후)\\s*)?\\d{1,2}:\\d{2}")
    private val ETA_BEFORE_ARRIVE = Regex("(?:(?:오전|오후)\\s*)?\\d{1,2}:\\d{2}\\s*(?:에\\s*)?도착")

    /** v6.6: 순정 내비 알림의 `안내종료`·`안내 종료` **버튼 라벨** — 종료 문장이 아니다. */
    private val ACTION_BUTTON_IN_TEXT = Regex("(?<![가-힣])안내\\s*종료(?![가-힣])")

    /** v6.6: 알림 조각 전체가 `안내종료`/`안내 종료` 같은 동작 버튼 라벨 뿐인가. */
    fun isActionButtonLabel(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        return t == "안내종료" || t == "안내 종료" || t == "안내종료하기" || t == "안내 종료하기" ||
            t == "종료" || t == "안내 끝내기"
    }

    /**
     * 순정 내비 알림 문구가 **목적지 도착 / 안내 종료**를 뜻하는가.
     * `도착 19:12` 같은 ETA·`도착 예정`·`도착까지` 는 false.
     * v6.6: 네이버지도 차량 알림의 `안내종료` 버튼 라벨은 도착 문장이 아니다 — 문장 속 버튼 라벨을 지우고
     *       `안내를 종료합니다`·`안내 종료합니다`·`목적지 도착` 같은 **실제 종료·도착 문장**만 true.
     */
    fun isArrivalText(text: String?): Boolean {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return false
        if (isActionButtonLabel(raw)) return false
        val s = ACTION_BUTTON_IN_TEXT.replace(raw, " ").replace(Regex("\\s{2,}"), " ").trim()
        if (s.isEmpty()) return false
        if (s.contains("목적지 도착") || s.contains("목적지에 도착")) return true
        if (s.contains("도착했습니다") || s.contains("도착하였습니다") || s.contains("도착함")) return true
        if (s.contains("안내를 종료") || s.contains("안내 종료합니다") || s.contains("안내 종료했습니다") ||
            s.contains("안내 종료되었") || s.contains("안내가 종료") || s.contains("안내를 마칩니다")) return true
        if (!s.contains("도착")) return false
        if (ETA_AFTER_ARRIVE.containsMatchIn(s) || ETA_BEFORE_ARRIVE.containsMatchIn(s)) return false
        if (s.contains("도착 예정") || s.contains("도착예정") || s.contains("도착까지") || s.contains("도착 전")) return false
        return true
    }

    /**
     * 순정 내비 연동 모드 — 진행 중 알림이 **도착 문구 뒤 사라졌을 때** 자동 종료를 트리거할지.
     * 도착 문구를 본 적이 있어야 한다.
     */
    fun mirrorRemovedAfterArrival(arrivalTextSeen: Boolean): Boolean = arrivalTextSeen

    /** 유예 카운트다운 시작. */
    fun startCountdown(reason: String, nowMs: Long): AutoExitCountdown =
        AutoExitCountdown(active = true, triggerAtMs = nowMs + AUTO_EXIT_DELAY_MS, fired = false, reason = reason)

    fun remainingMs(triggerAtMs: Long, nowMs: Long): Long = (triggerAtMs - nowMs).coerceAtLeast(0L)

    fun remainingSeconds(triggerAtMs: Long, nowMs: Long): Int =
        ceil(remainingMs(triggerAtMs, nowMs) / 1000.0).toInt()

    /** 지금 종료를 실행해야 하는가 — 설정 ON + 카운트다운 중 + 유예 시간 경과. */
    fun shouldFire(countdown: AutoExitCountdown, settingOn: Boolean, nowMs: Long): Boolean =
        settingOn && countdown.active && !countdown.fired && nowMs >= countdown.triggerAtMs

    /** 안경 HUD·폰 배너에 띄울 남은 초 문구 — 카운트다운 중이 아니면 빈 문자열. */
    fun countdownBannerText(countdown: AutoExitCountdown, nowMs: Long): String {
        if (!countdown.active) return ""
        return bannerText(remainingSeconds(countdown.triggerAtMs, nowMs))
    }
}

/**
 * v5.6: 도착 후 자동 종료 **5초 유예 카운트다운 상태기**.
 *
 * - 한 번 도착하면 **한 번만** 발동한다(`fired`).
 * - 취소하면 같은 도착에 대해 다시 발동하지 않는다(`cancel()` → `fired=true`).
 * - 설정이 OFF 면 도착 이벤트가 와도 아무 일도 하지 않는다(종료 0건).
 * - 새 안내를 시작할 때 [reset] 으로 초기화한다.
 */
class AutoExitSequencer {
    var countdown: AutoExitCountdown = AutoExitCountdown.NONE
        private set
    var fireCount: Int = 0
        private set

    val isCountingDown: Boolean get() = countdown.active
    val isConsumed: Boolean get() = countdown.fired

    /** 도착 감지 → 카운트다운을 시작했으면 true. 이미 진행 중·종료·취소됐거나 설정 OFF 면 false. */
    fun onArrival(reason: String, nowMs: Long, settingOn: Boolean): Boolean {
        if (!settingOn) return false
        if (countdown.active || countdown.fired) return false
        countdown = AutoExitOnArrivalPolicy.startCountdown(reason, nowMs)
        return true
    }

    /** 유예가 끝났으면 true 를 돌려주며 **1회만** 발동한다. */
    fun tick(nowMs: Long, settingOn: Boolean): Boolean {
        if (!countdown.active || countdown.fired) return false
        if (!settingOn) {
            countdown = countdown.copy(active = false, fired = true)
            return false
        }
        if (nowMs < countdown.triggerAtMs) return false
        countdown = countdown.copy(active = false, fired = true)
        fireCount += 1
        return true
    }

    /** 카운트다운 중 취소 — 취소됐으면 true. 취소 뒤에는 같은 도착으로 다시 발동하지 않는다. */
    fun cancel(): Boolean {
        if (!countdown.active) return false
        countdown = countdown.copy(active = false, fired = true)
        return true
    }

    /** 새 안내 시작 등으로 초기화. */
    fun reset() {
        countdown = AutoExitCountdown.NONE
        fireCount = 0
    }
}
