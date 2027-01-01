package com.rokid.hud.phone

/**
 * v0.95 (#6 `V95-PERSONAL-API-KEY-NOTICE-AND-ODSAY-FIRST-01`): **공유 앱의 개인 API 키 안내** 정책 — 순수 Kotlin.
 *
 * 공유 APK 에는 제작자 키가 들어가지 않는다. 사용자가 자기 무료 키를 넣어야 차량 외 대중교통·
 * 장소 검색 등이 동작한다. 첫 실행과 `⚙️ 설정 > 경로 API` 화면에 이 안내를 띄우고,
 * 키가 하나라도 입력돼 있으면 배너를 감춘다.
 */
object PersonalApiKeyNoticePolicy {

    /** 안내 배너 문구 (발니님 확정, 2027-01-01 10:36) */
    const val NOTICE_TEXT = "공유 앱에는 제작자 키가 포함되지 않으며, 본인 무료 API 키를 입력해야 동작합니다."

    /** 첫 실행 1회 안내를 이미 보여 줬는지 기록하는 SharedPreferences 키 */
    const val PREF_FIRST_NOTICE_SHOWN = "personal_api_key_first_notice_shown"

    /**
     * 안내 배너를 보여야 하는가 — 입력된 경로 API 키가 하나도 없을 때.
     * @param hasAnyKey TMAP·ODsay·Google·네이버·카카오 키 중 하나라도 있는가
     */
    fun shouldShowNotice(hasAnyKey: Boolean): Boolean = !hasAnyKey

    /**
     * 첫 실행 안내 팝업을 보여야 하는가 — 키가 없고, 이전에 한 번도 보여 준 적이 없을 때.
     */
    fun shouldShowFirstRun(hasAnyKey: Boolean, alreadyShown: Boolean): Boolean =
        !hasAnyKey && !alreadyShown
}
