package com.rokid.hud.phone

import android.content.Context

/**
 * 저장된 우리집·회사 위치 한 곳.
 * 이름(`label`)·주소(`address`)·위도(`lat`)·경도(`lng`)를 함께 들고 있어,
 * 버튼에 이름과 주소를 보여 주고 안내는 좌표로 바로 시작한다.
 */
data class HomeWorkPlace(
    val label: String,
    val address: String,
    val lat: Double,
    val lng: Double,
    val savedAt: Long = System.currentTimeMillis()
) {
    val hasCoords: Boolean get() = lat != 0.0 || lng != 0.0

    /** 카드·목록에 보여 줄 이름 (예: "우리집 · 인천광역시 남동구 …") */
    fun displayName(): String = if (address.isBlank()) label else "$label · $address"
}

/**
 * 우리집·회사 위치를 SharedPreferences `rokid_hud_prefs` 에 저장한다.
 *
 * 저장 키 (v2.16):
 * ```
 * home_label / home_address / home_lat / home_lng / home_savedAt
 * work_label / work_address / work_lat / work_lng / work_savedAt
 * ```
 * 좌표는 float 정밀도 손실(약 1m)을 피하려고 문자열로 저장한다.
 */
object HomeWorkPlaces {

    private const val PREFS = "rokid_hud_prefs"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(slot: HomeWorkSlot, name: String) = "${slot.key}_$name"

    /** 저장된 위치. 없으면 null. */
    fun load(context: Context, slot: HomeWorkSlot): HomeWorkPlace? {
        val p = prefs(context)
        val lat = p.getString(key(slot, "lat"), null)?.toDoubleOrNull() ?: return null
        val lng = p.getString(key(slot, "lng"), null)?.toDoubleOrNull() ?: return null
        if (lat == 0.0 && lng == 0.0) return null
        return HomeWorkPlace(
            label = p.getString(key(slot, "label"), null)?.takeIf { it.isNotBlank() } ?: slot.defaultLabel,
            address = p.getString(key(slot, "address"), "").orEmpty(),
            lat = lat,
            lng = lng,
            savedAt = p.getLong(key(slot, "savedAt"), 0L)
        )
    }

    fun save(context: Context, slot: HomeWorkSlot, place: HomeWorkPlace) {
        prefs(context).edit()
            .putString(key(slot, "label"), place.label.ifBlank { slot.defaultLabel })
            .putString(key(slot, "address"), place.address)
            .putString(key(slot, "lat"), place.lat.toString())
            .putString(key(slot, "lng"), place.lng.toString())
            .putLong(key(slot, "savedAt"), place.savedAt)
            .apply()
    }

    fun clear(context: Context, slot: HomeWorkSlot) {
        prefs(context).edit()
            .remove(key(slot, "label"))
            .remove(key(slot, "address"))
            .remove(key(slot, "lat"))
            .remove(key(slot, "lng"))
            .remove(key(slot, "savedAt"))
            .apply()
    }

    /**
     * 음성·검색어가 우리집/회사를 가리키고 그 위치가 저장돼 있으면 그 위치를 돌려준다.
     * (저장돼 있지 않으면 null — 호출한 쪽이 "먼저 저장해 주세요" 안내를 한다)
     */
    fun matchSaved(context: Context, phrase: String): Pair<HomeWorkSlot, HomeWorkPlace>? {
        val slot = HomeWorkVoiceMatcher.slotForPhrase(phrase) ?: return null
        val place = load(context, slot) ?: return null
        return slot to place
    }
}
