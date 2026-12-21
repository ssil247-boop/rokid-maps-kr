package com.rokid.hud.phone

import android.content.Context
import org.json.JSONObject

/**
 * v6.2 P1-9 (W04): **일시정지·이어하기 세션 상태 보존**.
 *
 * 경로·스텝은 메모리에만 있어 시스템이 서비스를 정리하면(밤 숙박·배터리 교체·메모리 회수) 여정이
 * 사라졌다. 안내 중 목적지·이동수단·스텝 인덱스·일시정지 여부를 private prefs 에 저장해 두고,
 * 서비스가 START_STICKY 로 다시 뜨거나 앱을 다시 열었을 때 이어서 경로를 계산·안내한다.
 */
object SessionStateStore {
    private const val PREFS = "rokid_nav_session"
    private const val K_DEST_LAT = "dest_lat"
    private const val K_DEST_LNG = "dest_lng"
    private const val K_DEST_NAME = "dest_name"
    private const val K_MODE = "mode"
    private const val K_STEP_INDEX = "step_index"
    private const val K_ACTIVE = "active"
    private const val K_PAUSED = "paused"
    private const val K_UPDATED_AT = "updated_at"

    data class Saved(
        val active: Boolean,
        val destLat: Double,
        val destLng: Double,
        val destName: String,
        val modeKey: String,
        val stepIndex: Int,
        val paused: Boolean,
        val updatedAtMs: Long
    )

    fun save(
        context: Context,
        destLat: Double,
        destLng: Double,
        destName: String,
        modeKey: String,
        stepIndex: Int,
        paused: Boolean
    ) {
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(K_ACTIVE, true)
                .putLong(K_DEST_LAT, destLat.toRawBits())
                .putLong(K_DEST_LNG, destLng.toRawBits())
                .putString(K_DEST_NAME, destName)
                .putString(K_MODE, modeKey)
                .putInt(K_STEP_INDEX, stepIndex)
                .putBoolean(K_PAUSED, paused)
                .putLong(K_UPDATED_AT, System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {}
    }

    fun clear(context: Context) {
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(K_ACTIVE, false)
                .putBoolean(K_PAUSED, false)
                .apply()
        } catch (_: Exception) {}
    }

    fun load(context: Context): Saved? {
        try {
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!p.getBoolean(K_ACTIVE, false)) return null
            val lat = kotlin.Double.fromBits(p.getLong(K_DEST_LAT, 0L))
            val lng = kotlin.Double.fromBits(p.getLong(K_DEST_LNG, 0L))
            if (!MapDefaultCenterPolicy.isInKorea(lat, lng)) return null
            return Saved(
                active = true,
                destLat = lat,
                destLng = lng,
                destName = p.getString(K_DEST_NAME, "") ?: "",
                modeKey = p.getString(K_MODE, TravelMode.DRIVING.key) ?: TravelMode.DRIVING.key,
                stepIndex = p.getInt(K_STEP_INDEX, 0),
                paused = p.getBoolean(K_PAUSED, false),
                updatedAtMs = p.getLong(K_UPDATED_AT, 0L)
            )
        } catch (_: Exception) {
            return null
        }
    }
}
