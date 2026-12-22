package com.rokid.hud.shared.guide

/**
 * v6.3 (사용자 지시 9): **대중교통(지하철) 탑승 중 안경 HUD 강화** — 순수 Kotlin(JVM 테스트 대상).
 *
 * - 타는 역 실시간 열차 도착 남은 시간(`3:30`) — 미지원·BT 끊김 시 `예상` 폴백.
 * - 탑승 중 남은 역 수 + 남은 역 줄(●○…).
 * - 내릴 역 직전: 화면 테두리 느린 깜빡임(0.8~1초 주기) + `내리세요` 표시.
 * - 환승역: 갈아탈 호선 + 첫 열차. `타는 문`·`나갈 출구`는 API 가 준 값만 표시(추정 금지 — 없으면 빈칸).
 * - 글자 크기 `보통/크게` 배율.
 */
object SubwayHudPolicy {

    /** 테두리 깜빡임 반주기(ms) — 900ms 주기(0.8~1초 범위) */
    const val BLINK_HALF_PERIOD_MS = 450L
    /** 기대 소요시간 추정치 — 정거장당 평균 2분(BT 끊김 시 `예상` 로컬 타이머) */
    const val SECONDS_PER_STOP_ESTIMATE = 120

    /** 내릴 역 직전 알림 문구 — 지하철에서 남은 역 ≤1일 때만. 없으면 빈 문자열. */
    fun alightAlert(isSubway: Boolean, stopsLeft: Int, alightName: String): String {
        if (!isSubway) return ""
        if (stopsLeft > 1) return ""
        val n = alightName.trim()
        if (stopsLeft <= 0) return if (n.isBlank()) "내리세요" else "내리세요 · $n"
        return if (n.isBlank()) "곧 내리세요" else "곧 내리세요 · $n"
    }

    /** 테두리 깜빡임 현재 위상 — 알림이 있을 때만 450ms 반주기로 켜짐/꺼짐. */
    fun blinkOn(nowMs: Long, alertActive: Boolean): Boolean {
        if (!alertActive) return false
        return ((nowMs / BLINK_HALF_PERIOD_MS) % 2L) == 0L
    }

    /**
     * 열차 도착 남은 시간 — `3:30` 형식. 실시간 정보가 없거나(미지원 노선) BT 가 끊겼으면 `예상`.
     * @param remainSec 남은 초 (모르면 null)
     * @param realtime 실시간 API 값인지
     */
    fun arrivalLabel(remainSec: Int?, realtime: Boolean): String {
        if (!realtime || remainSec == null || remainSec < 0) return "예상"
        val m = remainSec / 60
        val s = remainSec % 60
        return String.format(java.util.Locale.US, "%d:%02d", m, s)
    }

    /** 남은 역 줄 — 예: `남은 역 3개 ●●○`. */
    fun remainingStopsLine(stopsLeft: Int, totalStops: Int): String {
        if (stopsLeft <= 0) return "내릴 역"
        val total = totalStops.coerceAtLeast(stopsLeft).coerceAtMost(10)
        val filled = stopsLeft.coerceAtMost(total)
        val dots = buildString {
            repeat(total) { i -> append(if (i < filled) '●' else '○') }
        }
        return "남은 역 ${stopsLeft}개 $dots"
    }

    /** 환승역 안내 — `환승 1호선 · 첫 열차 3:30`. */
    fun transferLine(lineName: String, firstTrainLabel: String): String {
        val l = lineName.trim()
        if (l.isBlank()) return ""
        val t = firstTrainLabel.trim()
        return if (t.isBlank()) "환승 $l" else "환승 $l · 첫 열차 $t"
    }

    /** 타는 문 — 무료 API 가 준 역만 표시, 없으면 빈칸(추정 금지). */
    fun boardDoorText(door: String?): String = door?.trim().orEmpty()

    /** 나갈 출구 — API 가 준 값만, 없으면 빈칸. */
    fun exitText(exit: String?): String = exit?.trim().orEmpty()

    /** 글자 크기 배율 — 보통 1.0 / 크게 1.25. */
    fun textScale(big: Boolean): Float = if (big) 1.25f else 1.0f

    /** BT 끊김 시 로컬 예상 남은 시간(초) — 남은 역 수 × 정거장당 2분. */
    fun offlineRemainSec(stopsLeft: Int): Int = stopsLeft.coerceAtLeast(0) * SECONDS_PER_STOP_ESTIMATE

    /** BT 끊김 시 `예상` 꼬리표를 붙인다 — 예: `3:30 예상` → `예상 4:00`. */
    fun offlineLabel(stopsLeft: Int): String {
        val sec = offlineRemainSec(stopsLeft)
        val m = sec / 60
        return "예상 ${m}분"
    }
}
