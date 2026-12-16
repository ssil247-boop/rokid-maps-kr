package com.rokid.hud.phone

/** Travel modes supported by the app (Google Maps style). */
enum class TravelMode(val key: String, val labelKo: String) {
    DRIVING("driving", "차량"),
    WALKING("walking", "도보"),
    TRANSIT("transit", "대중교통");

    companion object {
        fun fromKey(key: String?): TravelMode = entries.firstOrNull { it.key == key } ?: DRIVING
    }
}
