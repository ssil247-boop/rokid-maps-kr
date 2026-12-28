package com.rokid.hud.phone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v3.9: **어린이보호구역 등록/해제 오버라이드** — 안경테 1회 터치 음성 제보
 * (`"여기 어린이보호구역이야"`, `"어린이보호구역 아냐"`)로 저장한다.
 *
 * - 등록(add=true): 현재 위치 반경 [DEFAULT_RADIUS_M](150m)에 어린이보호구역을 추가한다.
 * - 해제(add=false): 현재 위치 반경 안의 기존 내장 DB(전국 12,400곳) 보호구역을 제외한다.
 * - 이 기기에만 암호화 저장(`EncryptedSharedPreferences`)하고 서버로 보내지 않는다.
 */
data class UserSchoolZoneOverride(
    val lat: Double,
    val lng: Double,
    val add: Boolean,
    val radiusM: Double = UserSchoolZoneOverrideStore.DEFAULT_RADIUS_M,
    val createdAtMs: Long = 0L
)

class UserSchoolZoneOverrideStore(
    private val store: KeyValueStore,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DEFAULT_RADIUS_M = 150.0
        const val DEDUPE_RADIUS_M = 40.0
        const val MAX_OVERRIDES = 200
        const val KEY_OVERRIDES = "user_school_zone_overrides_v1"
        /** v0.86.1 (VOICE-SCHOOLZONE-CMD-CLASSIFY-01): 삭제 명령이 방금 추가한/인근 사용자 제보 보호구역을 찾는 반경(m). */
        const val DELETE_NEAREST_RADIUS_M = 1000.0
    }

    fun all(): List<UserSchoolZoneOverride> {
        val raw = store.getString(KEY_OVERRIDES, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<UserSchoolZoneOverride>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                if (lat == 0.0 && lng == 0.0) continue
                out.add(
                    UserSchoolZoneOverride(
                        lat = lat, lng = lng,
                        add = o.optBoolean("add", true),
                        radiusM = o.optDouble("radius", DEFAULT_RADIUS_M).takeIf { it > 0.0 } ?: DEFAULT_RADIUS_M,
                        createdAtMs = o.optLong("at", 0L)
                    )
                )
            }
            out.sortedByDescending { it.createdAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 현재 위치에 등록([add]=true) 또는 해제([add]=false) 오버라이드를 저장한다. 같은 자리(40m)는 교체한다. */
    fun add(
        lat: Double,
        lng: Double,
        add: Boolean,
        radiusM: Double = DEFAULT_RADIUS_M,
        nowMs: Long = clock()
    ): UserSchoolZoneOverride? {
        if (lat == 0.0 && lng == 0.0) return null
        val list = all().toMutableList()
        list.removeAll { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M }
        val item = UserSchoolZoneOverride(
            lat = lat, lng = lng, add = add,
            radiusM = radiusM.coerceIn(30.0, 1000.0), createdAtMs = nowMs
        )
        list.add(item)
        save(list.sortedByDescending { it.createdAtMs }.take(MAX_OVERRIDES))
        return item
    }

    /** 지금 위치에 적용되는 가장 가까운 오버라이드(반경 안) — 없으면 null. */
    fun find(lat: Double, lng: Double): UserSchoolZoneOverride? {
        if (lat == 0.0 && lng == 0.0) return null
        return all()
            .filter { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= it.radiusM }
            .minByOrNull { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) }
    }

    /**
     * v0.86.1 (VOICE-SCHOOLZONE-CMD-CLASSIFY-01): 삭제 명령 — 가장 가까운(반경 [radiusM]) **사용자 등록**(add=true)
     * 오버라이드를 지운다. `"방금 입력한 어린이 보호구역 삭제"` 처럼 추가한 뒤 40m 넘게 이동한 위치에서도 지울 수 있게
     * 기본 반경을 1km 로 둔다. 지운 항목이 없으면 null.
     */
    fun removeNearestAdded(lat: Double, lng: Double, radiusM: Double = DELETE_NEAREST_RADIUS_M): UserSchoolZoneOverride? {
        if (lat == 0.0 && lng == 0.0) return null
        val list = all().toMutableList()
        val target = list.filter { it.add && AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= radiusM }
            .minByOrNull { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) } ?: return null
        list.remove(target)
        save(list.sortedByDescending { it.createdAtMs })
        return target
    }

    /**
     * v0.86.1: 음성 삭제·해제 명령의 처리 경로.
     * ① 인근(가장 가까운) 사용자 등록 보호구역을 지우고 ② 현재 자리에 해제(억제) 오버라이드를 남겨
     * 내장 DB 보호구역도 반경 안에서 안내하지 않게 한다.
     * @return 지운 사용자 등록 오버라이드(없으면 null)
     */
    fun removeAddedAndSuppress(
        lat: Double,
        lng: Double,
        radiusM: Double = DELETE_NEAREST_RADIUS_M,
        nowMs: Long = clock()
    ): UserSchoolZoneOverride? {
        if (lat == 0.0 && lng == 0.0) return null
        val removed = removeNearestAdded(lat, lng, radiusM)
        add(lat, lng, add = false, nowMs = nowMs)
        return removed
    }

    /** 같은 자리 오버라이드를 지운다. */
    fun removeAt(lat: Double, lng: Double): Boolean {
        val list = all().toMutableList()
        val before = list.size
        list.removeAll { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M }
        if (list.size == before) return false
        save(list)
        return true
    }

    fun clear() = store.remove(KEY_OVERRIDES)

    /**
     * 내장 DB 에서 읽은 주변 보호구역([dbZones])에 사용자 오버라이드를 적용한 **실제 적용 목록**을 만든다.
     * - 해제(override.add=false) 반경 안의 DB 보호구역은 뺀다.
     * - 등록(override.add=true) 반경 안이면 가짜 보호구역([SchoolZone])을 더한다(이미 같은 자리에 DB 보호구역이 있으면 중복하지 않는다).
     */
    fun effectiveNearby(lat: Double, lng: Double, dbZones: List<SchoolZone>): List<SchoolZone> {
        val overrides = all()
        if (overrides.isEmpty()) return dbZones
        val out = ArrayList<SchoolZone>()
        for (z in dbZones) {
            val excluded = overrides.any { !it.add && AheadGeometry.haversineM(it.lat, it.lng, z.lat, z.lng) <= it.radiusM }
            if (!excluded) out.add(z)
        }
        for (o in overrides) {
            if (!o.add) continue
            if (AheadGeometry.haversineM(lat, lng, o.lat, o.lng) > o.radiusM) continue
            val already = out.any { AheadGeometry.haversineM(it.lat, it.lng, o.lat, o.lng) <= o.radiusM * 0.5 }
            if (!already) {
                out.add(SchoolZone(o.lat, o.lng, "", SchoolZone.KIND_OTHER, o.radiusM.toInt()))
            }
        }
        return out.sortedBy { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) }
    }

    private fun save(list: List<UserSchoolZoneOverride>) {
        try {
            val arr = JSONArray()
            for (o in list) arr.put(JSONObject().apply {
                put("lat", o.lat); put("lng", o.lng); put("add", o.add)
                put("radius", o.radiusM); put("at", o.createdAtMs)
            })
            store.putString(KEY_OVERRIDES, arr.toString())
        } catch (_: Exception) {
        }
    }
}

/** v3.9: 폰 앱에서 쓰는 [UserSchoolZoneOverrideStore] — 암호화 저장소(SecurePrefsFactory). */
object UserSchoolZoneOverridePrefs {
    @Volatile private var cached: UserSchoolZoneOverrideStore? = null
    fun get(context: Context): UserSchoolZoneOverrideStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            val s = UserSchoolZoneOverrideStore(SecurePrefsFactory.getOrCreate(app))
            cached = s
            return s
        }
    }
    fun resetForTests() { cached = null }
}
