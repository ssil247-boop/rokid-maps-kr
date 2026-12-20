package com.rokid.hud.phone

/** v5.8 (2): 설정 뒤로가기 동작 결과. */
enum class SettingsBackAction {
    /** 하위 설정(세부 설정·API 입력·펌업·후원) → 직전 단계(⚙️ 설정 드롭다운) 재열기 */
    REOPEN_SETTINGS_POPUP,
    /** 설정 드롭다운 → 닫기(메인 화면) */
    DISMISS_POPUP,
    /** 메인 화면 → 앱 기본 뒤로가기 */
    EXIT
}

/**
 * v5.8 (2): **하위 설정 뒤로가기 시 직전 단계 복귀** — 내비게이션 스택 규칙(순수 로직).
 *
 * 사용자 요청: `"설정 → 세부 설정 등 하위 화면에서 뒤로가기 눌렀을 때 앱 초기 화면으로 빠져나가지 않고
 * 직전 단계(설정)로 복귀"`.
 *
 * 단계: 메인 화면 → ⚙️ 설정 드롭다운(popup) → 세부 설정 등 패널(overlay) → (다이얼로그는 스스로 back 처리)
 *  - 패널에서 뒤로가기(시스템 Back / 상단 ←) → [REOPEN_SETTINGS_POPUP] (overlay 닫고 ⚙️ 설정 드롭다운 다시 열기)
 *  - 드롭다운에서 뒤로가기 → [DISMISS_POPUP] (메인 화면)
 *  - 메인 화면에서 뒤로가기 → [EXIT]
 */
object SettingsBackNavigator {

    fun onBack(overlayVisible: Boolean, popupShowing: Boolean): SettingsBackAction = when {
        overlayVisible -> SettingsBackAction.REOPEN_SETTINGS_POPUP
        popupShowing -> SettingsBackAction.DISMISS_POPUP
        else -> SettingsBackAction.EXIT
    }
}
