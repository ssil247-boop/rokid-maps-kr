package com.rokid.hud.phone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v3.6: 사용자가 직접 제보한 **제한속도 오버라이드** 한 건.
 *
 * 사용자 요청(2026-12-18): *"제한속도 다를 경우 - 제보버튼 - 몇km 입력받구 반영되도록"*
 *
 * - 저장 기준: 좌표([lat],[lng]) 반경 [radiusM](기본 150m) · 도로명([roadName]) · 카메라 ID([cameraKey]).
 * - 같은 위치(40m 안)나 같은 카메라 ID로 다시 제보하면 새로 쌓지 않고 값을 바꾼다.
 * - 이 기기에만 암호화 저장(`EncryptedSharedPreferences`)하고 서버·안경으로 보내지 않는다.
 */
data class SpeedLimitOverride(
    val lat: Double,
    val lng: Double,
    val limitKmh: Int,
    val radiusM: Double = SpeedLimitOverrideStore.DEFAULT_RADIUS_M,
    val roadName: String = "",
    val cameraKey: String = "",
    val createdAtMs: Long = 0L
) {
    val key: String get() = String.format(Locale.US, "%.5f,%.5f:%d", lat, lng, limitKmh)
}

/**
 * v3.6: 제한속도 제보 오버라이드 저장소 — 안드로이드 API 에 직접 의존하지 않고 [KeyValueStore] 로
 * JSON 문자열을 읽고 쓴다. 실제 폰에서는 [SpeedLimitOverridePrefs] 가 암호화 저장소를 넘긴다.
 */
class SpeedLimitOverrideStore(
    private val store: KeyValueStore,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        /** 제보한 제한속도가 적용되는 좌표 반경(m) */
        const val DEFAULT_RADIUS_M = 150.0
        /** 같은 자리로 보고 새로 쌓지 않고 값을 갱신하는 반경(m) */
        const val DEDUPE_RADIUS_M = 40.0
        const val MAX_OVERRIDES = 300
        const val MIN_KMH = 10
        const val MAX_KMH = 160
        const val KEY_OVERRIDES = "speed_limit_overrides_v1"
        // v0.70 (속도-10): 법정 10단위 제한속도만 허용(10..160, %10==0) — RoadCategory.isLegalLimitKmh 와 통일
        fun isValidKmh(v: Int): Boolean = RoadCategory.isLegalLimitKmh(v)
    }

    private fun normalizeRoad(name: String): String =
        name.trim().lowercase(Locale.KOREA).filterNot { it.isWhitespace() }

    /** 지금 저장된 오버라이드 전체(최신순). */
    fun all(): List<SpeedLimitOverride> {
        val raw = store.getString(KEY_OVERRIDES, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<SpeedLimitOverride>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                val kmh = o.optInt("kmh", -1)
                if ((lat == 0.0 && lng == 0.0) || !isValidKmh(kmh)) continue
                out.add(
                    SpeedLimitOverride(
                        lat = lat,
                        lng = lng,
                        limitKmh = kmh,
                        radiusM = o.optDouble("radius", DEFAULT_RADIUS_M).takeIf { it > 0.0 } ?: DEFAULT_RADIUS_M,
                        roadName = o.optString("road", ""),
                        cameraKey = o.optString("cam", ""),
                        createdAtMs = o.optLong("at", 0L)
                    )
                )
            }
            out.sortedByDescending { it.createdAtMs }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 제한속도를 제보한다. 같은 자리(40m) 또는 같은 카메라 ID 의 기존 제보는 값만 바꾼다. */
    fun add(
        lat: Double,
        lng: Double,
        limitKmh: Int,
        radiusM: Double = DEFAULT_RADIUS_M,
        roadName: String = "",
        cameraKey: String = "",
        nowMs: Long = clock()
    ): SpeedLimitOverride? {
        if ((lat == 0.0 && lng == 0.0) || !isValidKmh(limitKmh)) return null
        val list = all().toMutableList()
        val near = list.firstOrNull { o ->
            (cameraKey.isNotBlank() && o.cameraKey == cameraKey) ||
                AheadGeometry.haversineM(lat, lng, o.lat, o.lng) <= DEDUPE_RADIUS_M
        }
        if (near != null) list.remove(near)
        val item = SpeedLimitOverride(
            lat = lat,
            lng = lng,
            limitKmh = limitKmh,
            radiusM = radiusM.coerceIn(20.0, 2000.0),
            roadName = roadName.trim(),
            cameraKey = cameraKey.trim(),
            createdAtMs = nowMs
        )
        list.add(item)
        save(list.sortedByDescending { it.createdAtMs }.take(MAX_OVERRIDES))
        return item
    }

    /**
     * 지금 위치([lat],[lng])·도로명([roadName])·카메라 ID([cameraKey])에 적용할 제보 제한속도.
     * - 카메라 ID 가 같으면 최우선.
     * - 도로명이 둘 다 있으면 정규화해 같은 도로만 채택(옆 도로 오적용 방지).
     * - 도로명을 모르는 제보는 반경 안이면 채택한다.
     */
    fun find(
        lat: Double,
        lng: Double,
        roadName: String = "",
        cameraKey: String = ""
    ): SpeedLimitOverride? {
        if (lat == 0.0 && lng == 0.0) return null
        val list = all()
        if (list.isEmpty()) return null
        val nowRoad = normalizeRoad(roadName)
        var best: SpeedLimitOverride? = null
        var bestDist = Double.MAX_VALUE
        var cameraMatch: SpeedLimitOverride? = null
        for (o in list) {
            val d = AheadGeometry.haversineM(lat, lng, o.lat, o.lng)
            // 반경을 벗어난 제보는 카메라 ID 가 같아도 적용하지 않는다.
            if (d > o.radiusM) continue
            if (cameraKey.isNotBlank() && o.cameraKey.isNotBlank() && o.cameraKey == cameraKey) {
                // 같은 카메라 ID — 반경 안이면 다른 도로명보다 우선한다.
                if (d < bestDist) {
                    bestDist = d
                    cameraMatch = o
                }
                continue
            }
            val oRoad = normalizeRoad(o.roadName)
            // 도로명을 둘 다 아는데 다르면 옆 도로로 보고 건너뛴다.
            if (nowRoad.isNotEmpty() && oRoad.isNotEmpty() && nowRoad != oRoad) continue
            if (d < bestDist) {
                bestDist = d
                best = o
            }
        }
        return cameraMatch ?: best
    }

    fun count(): Int = all().size

    fun removeAt(lat: Double, lng: Double): Boolean {
        val list = all().toMutableList()
        val target = list.firstOrNull { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M }
            ?: return false
        list.remove(target)
        save(list)
        return true
    }

    fun clear() {
        store.remove(KEY_OVERRIDES)
    }

    private fun save(list: List<SpeedLimitOverride>) {
        try {
            val arr = JSONArray()
            for (o in list) {
                arr.put(JSONObject().apply {
                    put("lat", o.lat)
                    put("lng", o.lng)
                    put("kmh", o.limitKmh)
                    put("radius", o.radiusM)
                    put("road", o.roadName)
                    put("cam", o.cameraKey)
                    put("at", o.createdAtMs)
                })
            }
            store.putString(KEY_OVERRIDES, arr.toString())
        } catch (_: Exception) {
        }
    }
}

/**
 * v3.6: 폰 앱에서 쓰는 [SpeedLimitOverrideStore] 하나 — v3.3 암호화 저장소(`EncryptedSharedPreferences`)에
 * JSON 문자열로 영구 저장한다. 앱을 껐다 켜도 제보가 유지된다.
 */
object SpeedLimitOverridePrefs {
    private const val KEY_OVERRIDES = SpeedLimitOverrideStore.KEY_OVERRIDES

    @Volatile
    private var cached: SpeedLimitOverrideStore? = null

    fun get(context: Context): SpeedLimitOverrideStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            val s = SpeedLimitOverrideStore(SecurePrefsFactory.getOrCreate(app))
            cached = s
            return s
        }
    }

    fun resetForTests() {
        cached = null
    }
}

