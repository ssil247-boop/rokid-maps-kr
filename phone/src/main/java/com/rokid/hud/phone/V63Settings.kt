package com.rokid.hud.phone

import android.content.Context

/**
 * v6.3 설정 키 모음 — 모두 `rokid_hud_prefs`(`PREFS_HUD`) 에 저장한다.
 * 기본값: 밝기 자동 커브 ON · 강도 1.0 · 지하철 글자 보통 · 지하철 음성 ON · TTS 기본 음성 · 말하기 속도 1.0.
 */
object V63Settings {
    const val PREFS = "rokid_hud_prefs"
    /** v6.3 지시 4: 안경 밝기 주야간 자동 커브 ON/OFF (기본 true) */
    const val KEY_BRIGHTNESS_AUTO = "brightness_auto_curve"
    /** v6.3 지시 4: 자동 커브 강도 0.5~1.5 (기본 1.0) */
    const val KEY_BRIGHTNESS_STRENGTH = "brightness_strength"
    /** v6.3 지시 9: 지하철 탑승 HUD 글자 크게 (기본 false=보통) */
    const val KEY_SUBWAY_TEXT_BIG = "subway_text_big"
    /** v6.3 지시 9: 지하철 탑승 HUD 음성 안내 (기본 true) */
    const val KEY_SUBWAY_VOICE = "subway_voice"
    /** v6.3 지시 10③: 안내 목소리(TTS voice 이름, 빈 값=기본) */
    const val KEY_TTS_VOICE = "tts_voice_name"
    /** v6.3 지시 10③: 말하기 속도 배율(0.7~1.5, 기본 1.0) */
    const val KEY_TTS_RATE = "tts_speech_rate"
    /** v6.3 지시 10③: 목소리 높낮이(0.8~1.2, 기본 1.0) */
    const val KEY_TTS_PITCH = "tts_speech_pitch"
    /** v6.3 지시 10⑤: 폴더블 펼침 화면에서 2단 레이아웃 사용 (기본 true) */
    const val KEY_FOLDABLE_TWO_PANE = "foldable_two_pane"

    const val MIN_STRENGTH = 0.5f
    const val MAX_STRENGTH = 1.5f
    const val MIN_RATE = 0.7f
    const val MAX_RATE = 1.5f
    const val MIN_PITCH = 0.8f
    const val MAX_PITCH = 1.2f

    fun brightnessAuto(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_BRIGHTNESS_AUTO, true)

    fun setBrightnessAuto(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_BRIGHTNESS_AUTO, on).apply()
    }

    fun brightnessStrength(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_BRIGHTNESS_STRENGTH, 1.0f).coerceIn(MIN_STRENGTH, MAX_STRENGTH)

    fun setBrightnessStrength(context: Context, value: Float) {
        val v = if (value.isFinite()) value.coerceIn(MIN_STRENGTH, MAX_STRENGTH) else 1.0f
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_BRIGHTNESS_STRENGTH, v).apply()
    }

    fun subwayTextBig(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SUBWAY_TEXT_BIG, false)

    fun setSubwayTextBig(context: Context, big: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SUBWAY_TEXT_BIG, big).apply()
    }

    fun subwayVoice(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SUBWAY_VOICE, true)

    fun setSubwayVoice(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SUBWAY_VOICE, on).apply()
    }

    fun ttsVoice(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TTS_VOICE, "") ?: ""

    fun setTtsVoice(context: Context, name: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TTS_VOICE, name ?: "").apply()
    }

    fun ttsRate(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_TTS_RATE, 1.0f).coerceIn(MIN_RATE, MAX_RATE)

    fun setTtsRate(context: Context, value: Float) {
        val v = if (value.isFinite()) value.coerceIn(MIN_RATE, MAX_RATE) else 1.0f
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_TTS_RATE, v).apply()
    }

    fun ttsPitch(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_TTS_PITCH, 1.0f).coerceIn(MIN_PITCH, MAX_PITCH)

    fun setTtsPitch(context: Context, value: Float) {
        val v = if (value.isFinite()) value.coerceIn(MIN_PITCH, MAX_PITCH) else 1.0f
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_TTS_PITCH, v).apply()
    }
}
