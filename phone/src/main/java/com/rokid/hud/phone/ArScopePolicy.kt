package com.rokid.hud.phone

/**
 * v4.0: **중앙 AR 적용 범위 정책** (사용자 지시 2026-12-18).
 *
 * *"대중교통시 도보출발시는 증강현실 그대로 적용하고 버스,지하철탑승시는 기존처럼 안내할 것.
 *   증강현실 버전은 도보와 차량운전시 적용."*
 *
 * - **도보 AR ON**: 도보 모드(`travelMode == walking`) 또는 대중교통 경로의 도보 이동·환승 도보 구간
 *   (`iconMode == walking`/`walk`, 도보 안내 `walkingGuidance`).
 * - **중앙 AR OFF**: 대중교통 버스·지하철 탑승/대기 구간(`iconMode == bus`/`subway`) — 기존 하단 3분할
 *   정류장·역 안내만 표시한다.
 * - **차량 AR ON**: 차량 운전 모드(`iconMode == driving` 또는 `travelMode == driving`).
 *
 * 안드로이드 API 에 의존하지 않아 JVM 단위 테스트로 검증한다.
 */
object ArScopePolicy {

    private val TRANSIT_RIDE_ICONS = setOf("bus", "subway", "train", "rail", "metro")
    private val WALK_ICONS = setOf("walking", "walk")
    private val DRIVE_ICONS = setOf("driving", "car", "drive")

    /** 정규화된 아이콘 키(`driving|walking|bus|subway` 등 소문자). */
    private fun norm(s: String?): String = s?.trim()?.lowercase().orEmpty()

    /**
     * 도보 중앙 AR 을 켜는 범위인가 — 도보 모드이거나, 대중교통의 도보 이동·환승 도보 구간.
     * 버스·지하철 탑승/대기 구간은 절대 켜지 않는다.
     */
    fun isWalkArScope(travelModeKey: String, iconMode: String, walkingGuidance: Boolean = false): Boolean {
        val icon = norm(iconMode)
        if (icon in TRANSIT_RIDE_ICONS) return false
        if (walkingGuidance) return true
        if (norm(travelModeKey) in WALK_ICONS) return true
        // 대중교통(transit) 경로에서 iconMode 가 도보 구간으로 표시될 때
        return icon in WALK_ICONS
    }

    /** 차량 중앙 AR 을 켜는 범위인가 — 도보·대중교통(승차·대기)에서는 켜지 않고 차량 운전 모드에서만. */
    fun isDriveArScope(travelModeKey: String, iconMode: String, walkingGuidance: Boolean = false): Boolean {
        if (walkingGuidance) return false
        val mode = norm(travelModeKey)
        val isDriveMode = mode == "driving" || mode == "car" || mode == "drive"
        val icon = norm(iconMode)
        if (icon in TRANSIT_RIDE_ICONS || icon in WALK_ICONS) return false
        if (icon in DRIVE_ICONS) return isDriveMode
        if (icon.isNotEmpty()) return false
        return isDriveMode
    }

    /** 어느 중앙 AR 도 켜지 않는 구간인가 — 대중교통 버스·지하철 탑승/대기(기존 하단 3분할 안내만). */
    fun isTransitRide(iconMode: String): Boolean = norm(iconMode) in TRANSIT_RIDE_ICONS
}
