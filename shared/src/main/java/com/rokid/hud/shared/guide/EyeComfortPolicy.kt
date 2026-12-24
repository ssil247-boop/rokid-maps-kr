package com.rokid.hud.shared.guide

/**
 * v0.71 (EYE-01): **배터리 절약 + 눈 피로 방지 모드** — 순수 정책(공용).
 *
 * 로키드 단색 녹색(`#00FF66`) waveguide 특성상 야간 눈부심·장시간 초점 피로가 있고, 검은 배경은
 * 픽셀이 꺼져 눈 피로 완화가 곧 배터리 절약으로 이어진다. 설정 ON/OFF 토글(폰 ⚙️ 설정)로 켠다.
 *  - ① **절전·야간 디밍(`MODE_BORDER_DIM`)**: 야간/저조도·장시간(30분↑) 시 채움 박스를 얇은 테두리로
 *    바꾸고 밝기 단계를 낮춘다(`DIM_ALPHA_SCALE`).
 *  - ② **임박 시만 표시(`MODE_MINIMAL`)**: 변화 없는 직선 구간은 최소 정보만 남기고 교차로·이정표·
 *    카메라 임박 시에만 표시한다.
 *  - ③ **20분 연속 사용 휴식 알림**: 20분마다 1회 짧은 배지 + 음성 1회.
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다(`V071PoliciesTest`).
 */
object EyeComfortPolicy {

    /** 모드 OFF — 표시는 기존과 100% 동일. */
    const val MODE_OFF = 0
    /** ② 직선 구간 최소 표시 (비트 1) */
    const val MODE_MINIMAL = 1
    /** ① 채움 박스 → 얇은 테두리 + 밝기 디밍 (비트 2) */
    const val MODE_BORDER_DIM = 2
    /** ① + ② 둘 다 (비트 OR) */
    const val MODE_BORDER_MINIMAL = 3

    /** 이 시간(분) 이상 연속 사용하면 저조도가 아니어도 디밍·테두리로 전환(장시간) */
    const val LONG_USE_MIN = 30
    /** 연속 사용 휴식 알림 주기(분) */
    const val BREAK_INTERVAL_MIN = 20
    /** 저조도 판정 조도(lux) — 이 값 이하이면 저조도로 본다 */
    const val LOW_LIGHT_LUX = 10f
    /** 야간 시작 시각(포함) */
    const val NIGHT_START_HOUR = 19
    /** 야간 종료 시각(미포함) */
    const val NIGHT_END_HOUR = 7
    /** 저조도·장시간 디밍 시 밝기(알파) 배율 */
    const val DIM_ALPHA_SCALE = 0.62f
    /** 휴식 배지 표시 시간(ms) */
    const val BREAK_BADGE_MS = 20_000L
    /** 짧은 배지 문구 */
    const val BREAK_BADGE_TEXT = "20분 주행 · 눈을 잠시 쉬어 주세요"
    /** 음성 1회 안내 문구 */
    const val BREAK_VOICE_TEXT = "20분째 안내 중입니다. 잠시 눈을 쉬어 주세요."

    /** 야간(19~07시) 또는 저조도(lux ≤ 10)인가. [lux] 가 음수·NaN 이면 시각만 본다. */
    fun isNightOrLowLight(hourOfDay: Int, lux: Float): Boolean {
        if (lux.isFinite() && lux >= 0f && lux <= LOW_LIGHT_LUX) return true
        val h = ((hourOfDay % 24) + 24) % 24
        return h >= NIGHT_START_HOUR || h < NIGHT_END_HOUR
    }

    /** ① 채움 박스→테두리 + 디밍을 켤 조건 — 야간/저조도 또는 장시간(30분↑). */
    fun dimActive(enabled: Boolean, hourOfDay: Int, lux: Float, continuousMinutes: Int): Boolean {
        if (!enabled) return false
        return isNightOrLowLight(hourOfDay, lux) || continuousMinutes >= LONG_USE_MIN
    }

    /** 안경에 보낼 모드 비트(0=OFF · 1=최소 표시 · 2=테두리 디밍 · 3=둘 다). */
    fun modeBits(enabled: Boolean, hourOfDay: Int, lux: Float, continuousMinutes: Int): Int {
        if (!enabled) return MODE_OFF
        var bits = MODE_MINIMAL
        if (dimActive(enabled, hourOfDay, lux, continuousMinutes)) bits = bits or MODE_BORDER_DIM
        return bits
    }

    fun isDim(mode: Int): Boolean = (mode and MODE_BORDER_DIM) != 0
    fun isMinimal(mode: Int): Boolean = (mode and MODE_MINIMAL) != 0

    /** ② 직선 구간 최소 표시 — 모드 ON · 직진 안내 · 임박 이벤트·교차로가 없을 때만 true. */
    fun minimalStraight(
        mode: Int,
        maneuver: String,
        distM: Double,
        speedKmh: Double,
        hasUpcomingEvent: Boolean
    ): Boolean {
        if (!isMinimal(mode)) return false
        if (hasUpcomingEvent) return false
        if (CenterManeuverPolicy.key(maneuver) != "straight") return false
        // 교차로 방향 표시 거리 안이면 최소 표시를 풀고 정상 표시한다
        val near = distM.isFinite() && distM >= 0.0 && distM <= ElasticDisplayPolicy.turnRangeM(speedKmh)
        return !near
    }

    /** ③ 20분 연속 사용 휴식 알림 — [lastReminderMinute] 이후 20분이 지났으면 true(20,40,60…분). */
    fun breakDue(continuousMinutes: Int, lastReminderMinute: Int): Boolean {
        if (continuousMinutes < BREAK_INTERVAL_MIN) return false
        return continuousMinutes - lastReminderMinute >= BREAK_INTERVAL_MIN
    }
}
