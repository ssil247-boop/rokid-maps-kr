package com.rokid.hud.phone

import android.content.Context

/**
 * v0.75 (v0.75-ROUTE-LEARN-01): **자주 가는 길 학습 ON/OFF** 설정(기본 ON).
 * - ON: 같은 목적지로 길안내를 시작하면 학습된 경로를 최우선 후보로 정렬·안내한다.
 * - OFF: 항상 추천 도로를 쓴다(학습 기록은 남아 있고 지우기 버튼으로 초기화).
 */
object FrequentRouteSetting {
    private const val PREFS = "rokid_hud_prefs"
    private const val KEY_ROUTE_LEARN = "route_learn_enabled"
    const val DEFAULT_ON = true

    fun isEnabled(context: Context): Boolean =
        try { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ROUTE_LEARN, DEFAULT_ON) }
        catch (_: Exception) { DEFAULT_ON }

    fun setEnabled(context: Context, on: Boolean) {
        try { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ROUTE_LEARN, on).apply() }
        catch (_: Exception) {}
    }

    /** 학습 기록 전체 초기화(자주 가는 경로 이력 + 실주행 기록). */
    fun clearAll(context: Context) {
        try { FrequentRoutePrefs.get(context).clear() } catch (_: Exception) {}
        try { DriveRecordingPrefs.get(context).clear() } catch (_: Exception) {}
    }
}
