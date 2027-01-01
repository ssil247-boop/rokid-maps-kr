package com.rokid.hud.shared.guide

/**
 * v0.95 (#14 `V95-LANE-DESTINATIONS-WIRING-01`): **차로별 노면 목적지 문구**를 상태 메시지의
 * 3칸 문자열(`|` 구분)로 바꾸는 순수 정책.
 *
 * OSM `destination:lanes` 원문(예: `청라|검단|계양|인천공항`, 차로 수 = 원본 차로 수)에서
 * 화면에 보이는 3칸 창([laneOffset] 만큼 앞을 버린 창)만 잘라 낸다. 원문이 없으면 빈 문자열을
 * 돌려주어 지어내지 않는다(추정 금지).
 */
object LaneDestinationPolicy {

    const val LANES = 3

    /** 원문 `destination:lanes` → 3칸 창 문자열. 없으면 빈 문자열. */
    fun encode(raw: String?, laneOffset: Int = 0): String {
        val r = raw?.trim().orEmpty()
        if (r.isEmpty()) return ""
        val cells = r.split('|').map { it.trim() }
        if (cells.all { it.isEmpty() }) return ""
        val off = laneOffset.coerceAtLeast(0)
        val window = List(LANES) { i -> cells.getOrElse(off + i) { "" } }
        if (window.all { it.isEmpty() }) return ""
        return window.joinToString("|")
    }
}
