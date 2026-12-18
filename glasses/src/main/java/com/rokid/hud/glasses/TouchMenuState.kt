package com.rokid.hud.glasses

/** 안경 터치 메뉴 한 칸. [action] 은 폰으로 보내는 hud_action 값이다. */
data class TouchMenuItem(val label: String, val action: String)

/**
 * 안내 중 안경 1터치 메뉴 상태 (v2.22).
 *
 *  - 한 번 터치하면 메뉴가 열리고([open]),
 *  - 터치패드 앞/뒤 스와이프로 항목을 옮기고([move], 순환),
 *  - 다시 터치하면 지금 항목을 실행한다([selected]).
 *  - 메뉴가 열려 있지 않을 때 한 번 터치는 "메뉴 열기"로 쓴다.
 *  - 음성 듣는 중이면 터치가 곧 취소다(HudActivity 가 판단).
 *
 * 항목 순서·문구는 여기 한 곳에서 정한다(그리기와 실행이 같은 목록을 본다).
 */
class TouchMenuState(items: List<TouchMenuItem>? = null) {

    val items: List<TouchMenuItem> = items ?: DEFAULT_ITEMS

    var isOpen: Boolean = false
        private set

    var index: Int = 0
        private set

    fun open() {
        isOpen = true
        index = 0
    }

    fun close() {
        isOpen = false
        index = 0
    }

    /** 스와이프로 항목 이동(+1 = 다음, -1 = 이전). 끝에서 반대편으로 돌아간다. */
    fun move(delta: Int): Int {
        if (!isOpen || items.isEmpty()) return index
        index = ((index + delta) % items.size + items.size) % items.size
        return index
    }

    fun selected(): TouchMenuItem? = if (isOpen) items.getOrNull(index) else null

    fun select(index: Int) {
        if (index in items.indices) this.index = index
    }

    companion object {
        /**
         * v3.9: 안경테 1회 터치(주행·안내 중) → 폰 음성 제보·보정 듣기 트리거.
         * (`voice_report_trigger` — 폰이 [VoiceFieldReportParser] 로 해석해 제한속도·카메라·보호구역·차선 표시를 보정)
         */
        const val ACTION_VOICE_REPORT = "voice_report_trigger"

        /** 기본 메뉴 — 경로 취소 / 카메라 제보 / 음성 명령 */
        val DEFAULT_ITEMS = listOf(
            TouchMenuItem("경로 취소", "cancel_route"),
            TouchMenuItem("카메라 제보", "camera_report"),
            TouchMenuItem("음성 명령", "voice_command")
        )
    }
}
