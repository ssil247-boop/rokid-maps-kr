package com.rokid.hud.phone

import android.content.Context

/**
 * v4.3: **필요할 때만 차량 AR 켜기** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장한다.
 * 기본값은 **OFF**.
 *
 * 유튜브 쇼츠(카니발 패밀리 — 필요할 때만 AR 뷰 켜기)의 **눈 피로 방지** 옵션을 반영했다.
 * - ON: 차량 주행 중 평상시 직진 구간에서는 차량 중앙 AR 을 숨겨 눈 피로를 줄이고,
 *       교차로 회전(좌·우회전·유턴 250m 이내)·차선 변경(`lane_left`/`lane_right`)·
 *       나들목/분기점/IC/JC 진입 시에만 자동으로 켠다.
 * - OFF: 기존처럼 차량 주행 중 항상 차량 AR 을 띄운다.
 * 도보 AR 은 이 설정의 영향을 받지 않는다.
 */
object ArTurnOnlySetting {
    const val KEY_AR_TURN_ONLY = "ar_turn_only"
    const val DEFAULT_ON = false

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_AR_TURN_ONLY, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            else -> false
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_AR_TURN_ONLY, if (on) "true" else "false")
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) = save(SecurePrefsFactory.getOrCreate(context), on)
}
