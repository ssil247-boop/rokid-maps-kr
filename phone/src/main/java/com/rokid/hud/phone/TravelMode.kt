package com.rokid.hud.phone

/** Travel modes supported by the app (Google Maps style). v5.3: 자전거(bicycle) 추가. */
enum class TravelMode(val key: String, val labelKo: String) {
    DRIVING("driving", "차량"),
    WALKING("walking", "도보"),
    TRANSIT("transit", "대중교통"),
    BICYCLE("bicycle", "자전거");

    companion object {
        fun fromKey(key: String?): TravelMode = entries.firstOrNull { it.key == key } ?: DRIVING

        /** 상단 이동수단 칩 순서 — 네이버지도 스크린샷과 같은 `대중교통 · 차량 · 도보 · 자전거`. */
        val CHIP_ORDER: List<TravelMode> = listOf(TRANSIT, DRIVING, WALKING, BICYCLE)
    }
}
