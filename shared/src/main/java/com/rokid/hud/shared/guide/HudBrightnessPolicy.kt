package com.rokid.hud.shared.guide

/**
 * v6.3 (사용자 지시 4): **안경 화면 밝기 주야간 자동 커브** — 순수 Kotlin(JVM 테스트 대상).
 *
 * - 낮·밝을 때: 야외 시인성 향상을 위해 평소보다 조금 더 밝게(상한 부스트).
 * - 저녁·야간: 눈부심 방지를 위해 평소보다 더 어둡게(낮은 최저 밝기).
 * - 연동 기준: 일출·일몰 시각(위·경도로 계산, 겨울 인천 ~07:45 / ~17:20) + 터널 진입/이탈
 *   + 가능하면 안경 주변광 센서(`TYPE_LIGHT`) 보조.
 * - `strength`(0.5~1.5): 자동 커브 강도 — 클수록 낮/밤 차이를 크게. `manualFixed`(auto=false)면
 *   값을 바꾸지 않는다(-1 반환 → 호출자가 손대지 않음).
 *
 * 반환값은 Android `WindowManager.LayoutParams.screenBrightness` 에 넣는 0..1 값이다
 * (물리 최대/최소 휘도는 안경 하드웨어 한계 안에서 OS 가 적용).
 */
object HudBrightnessPolicy {

    /** 낮 기본 밝기(상한 부스트) — 일출 후·일몰 전 평소 밝기 */
    const val DAY_BRIGHTNESS = 1.0f
    /**
     * v6.8 C6 (발니님 최종 지시): **일출 전·일몰 후 = 최소 밝기(밝기 4)**.
     * 안경 밝기는 1~10 단계로 보고, 최소 허용은 **4단계**(= screenBrightness 0.40)다.
     * 10단계 = DAY_BRIGHTNESS(1.0), 4단계 = 0.40. 하드웨어가 다른 범위면 호출자가 0..1 로 클램프한다.
     */
    const val MIN_BRIGHTNESS_LEVEL = 4
    const val MAX_BRIGHTNESS_LEVEL = 10
    /** 최소 밝기 4단계 → 0..1 비율 (0.40) */
    const val MIN_BRIGHTNESS = MIN_BRIGHTNESS_LEVEL / MAX_BRIGHTNESS_LEVEL.toFloat()
    /** 야간 최저 밝기 — 낮보다 훨씬 어둡게(눈부심 방지). v6.8: 최소 밝기 4단계와 같은 값 */
    const val NIGHT_BRIGHTNESS = MIN_BRIGHTNESS
    /** 일출·일몰 무렵(황혼) 밝기 — v6.8부터 시간 기준으로는 쓰지 않음(호환 상수) */
    const val DUSK_BRIGHTNESS = 0.70f
    /** 터널 안 밝기 */
    const val TUNNEL_BRIGHTNESS = 0.34f
    /** 자동 커브를 하지 않은 상태(수동 고정) — 호출자가 창 밝기를 그대로 둔다 */
    const val NO_CHANGE = -1f
    /** 주변광(lux) 판정 — 이보다 어두우면 야간(최소 밝기) */
    const val LUX_NIGHT_BELOW = 5.0f
    /** 이보다 밝으면 낮 */
    const val LUX_DAY_ABOVE = 150.0f
    /** 일출·일몰 앞뒤 황혼 폭(분) — 호환 상수 */
    const val DUSK_HALF_WINDOW_MIN = 40
    /** 강도 허용 범위 */
    const val MIN_STRENGTH = 0.5f
    const val MAX_STRENGTH = 1.5f

    /** 태양 적위(도) — 근사식(연중 오차 ±1° 이내). */
    fun solarDeclinationDeg(dayOfYear: Int): Double {
        val n = dayOfYear.coerceIn(1, 366)
        return 23.44 * kotlin.math.sin(Math.toRadians(360.0 / 365.0 * (284 + n)))
    }

    /**
     * 일출·일몰 시각(분, 0..1439) 근사 — 위도·경도·표준자오선(한국 135°) 기준.
     * 지평선 굴절(-0.833°) 보정.
     * @return Pair(일출 분, 일몰 분) — 백야·극야면 null
     */
    fun sunriseSunsetMinutes(
        dayOfYear: Int,
        latitudeDeg: Double = 37.52,
        longitudeDeg: Double = 126.68,
        standardMeridianDeg: Double = 135.0
    ): Pair<Int, Int>? {
        val decl = Math.toRadians(solarDeclinationDeg(dayOfYear))
        val phi = Math.toRadians(latitudeDeg)
        val cosH = -kotlin.math.tan(phi) * kotlin.math.tan(decl) - kotlin.math.sin(Math.toRadians(0.833)) / kotlin.math.cos(phi) / kotlin.math.cos(decl)
        if (cosH < -1.0 || cosH > 1.0) return null
        val hourAngleDeg = Math.toDegrees(kotlin.math.acos(cosH))
        // 한국 표준시(동경 135°)는 서울(126.68°)보다 동쪽 — 태양 정오는 12시보다 늦다(겨울 인천 ~12:33)
        val solarNoonMin = 720.0 + 4.0 * (standardMeridianDeg - longitudeDeg) // 분
        val halfDayMin = hourAngleDeg * 4.0
        val sunrise = (solarNoonMin - halfDayMin).toInt().coerceIn(0, 1439)
        val sunset = (solarNoonMin + halfDayMin).toInt().coerceIn(0, 1439)
        return Pair(sunrise, sunset)
    }

    /** 지금 시각(일출·일몰 기준)이 낮·황혼·밤 중 어디인가 (호환용 — v6.8 판정은 [isNightTime] 사용). */
    fun phaseFor(minuteOfDay: Int, sunriseMin: Int, sunsetMin: Int): String {
        val m = minuteOfDay
        return when {
            m in (sunriseMin - DUSK_HALF_WINDOW_MIN)..(sunriseMin + DUSK_HALF_WINDOW_MIN) -> "dusk"
            m in (sunsetMin - DUSK_HALF_WINDOW_MIN)..(sunsetMin + DUSK_HALF_WINDOW_MIN) -> "dusk"
            m in sunriseMin..sunsetMin -> "day"
            else -> "night"
        }
    }

    /**
     * v6.8 C6: **일출 전·일몰 후 = 야간(최소 밝기)**.
     * 일출 시각부터 일몰 시각까지(포함)가 낮이다. 자정 넘김(일출 > 일몰)은 일출 전을 야간으로 본다.
     */
    fun isNightTime(minuteOfDay: Int, sunriseMin: Int, sunsetMin: Int): Boolean {
        if (sunriseMin == sunsetMin) return false
        if (sunriseMin < sunsetMin) return minuteOfDay < sunriseMin || minuteOfDay >= sunsetMin
        return minuteOfDay >= sunsetMin && minuteOfDay < sunriseMin
    }

    /** 0..1 밝기 → 1~10 단계(반올림, 4 미만이면 4로 올림 — 최소 밝기 4단계 보장). */
    fun brightnessLevel(brightness: Float): Int {
        if (!brightness.isFinite()) return MAX_BRIGHTNESS_LEVEL
        val lv = kotlin.math.round(brightness.coerceIn(0f, 1f) * MAX_BRIGHTNESS_LEVEL).toInt()
        return lv.coerceIn(MIN_BRIGHTNESS_LEVEL, MAX_BRIGHTNESS_LEVEL)
    }

    /** 주변광(lux)으로 본 위상 — lux < 0 이면 센서 없음(null) */
    fun phaseFromLux(lux: Float): String? = when {
        !lux.isFinite() || lux < 0f -> null
        lux < LUX_NIGHT_BELOW -> "night"
        lux < LUX_DAY_ABOVE * 0.3f -> "dusk"
        else -> "day"
    }

    /**
     * 최종 밝기(0..1). [manualFixed] 가 true 면 [NO_CHANGE](-1) — 수동 고정 모드.
     * v6.8 C6 발니님 최종 지시:
     *  - **일출 후 = 평소 밝기(1.0)**
     *  - **일출 전·일몰 후 = 최소 밝기(4단계 = 0.40)**
     *  - 터널 안은 더 어둡게 [TUNNEL_BRIGHTNESS].
     *  - 주변광 센서는 **더 어두운 쪽** 채택한다(센서가 밝아도 일몰 후면 최소 밝기 유지 — v6.3
     *    "밝은 주변광이면 밤 시각에도 낮 밝기" 동작은 v6.8 최종 지시로 폐기).
     */
    fun brightnessFor(
        minuteOfDay: Int,
        sunriseMin: Int,
        sunsetMin: Int,
        inTunnel: Boolean,
        lux: Float = -1f,
        strength: Float = 1.0f,
        manualFixed: Boolean = false
    ): Float {
        if (manualFixed) return NO_CHANGE
        val st = if (strength.isFinite()) strength.coerceIn(MIN_STRENGTH, MAX_STRENGTH) else 1.0f
        val darkByTime = isNightTime(minuteOfDay, sunriseMin, sunsetMin)
        val darkByLux = lux.isFinite() && lux >= 0f && lux < LUX_NIGHT_BELOW
        val base: Float = when {
            inTunnel -> TUNNEL_BRIGHTNESS
            darkByTime || darkByLux -> MIN_BRIGHTNESS
            else -> DAY_BRIGHTNESS
        }
        // v6.8 C6: 일출 전·일몰 후는 **항상 최소 밝기 4단계(0.40)** — 강도 설정으로 이 아래/위로 흔들지 않는다.
        //   터널은 [TUNNEL_BRIGHTNESS]. 낮은 항상 평소 밝기(1.0).
        if (base <= MIN_BRIGHTNESS) return base.coerceIn(0.05f, 1.0f)
        val diff = (DAY_BRIGHTNESS - base) * st
        return (DAY_BRIGHTNESS - diff).coerceIn(MIN_BRIGHTNESS, 1.0f)
    }

    /** 화면 글자 알파/대비 커브(0.75..1.0) — 야간에는 과한 밝기를 낮춰 눈부심을 줄인다. */
    fun textAlphaFor(brightness: Float): Float {
        if (!brightness.isFinite() || brightness <= 0f) return 1.0f
        return (0.72f + 0.28f * brightness).coerceIn(0.72f, 1.0f)
    }
}
