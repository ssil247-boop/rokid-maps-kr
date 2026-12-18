package com.rokid.hud.phone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * v3.6: 자주 검색·도착한 장소 이력 한 곳.
 * @param score 검색 1회 = 1점, 도착 1회 = 2점 — 2점 이상이면 "자주 찾는 곳" 후보.
 */
data class PlaceFrequencyEntry(
    val name: String,
    val lat: Double,
    val lng: Double,
    val searches: Int,
    val arrivals: Int,
    val lastAtMs: Long
) {
    val score: Int get() = searches + arrivals * 2
}

/**
 * v3.6 **장소 빈도 저장소** — 자주 검색하고 도착하는 곳을 기억해 집/회사 원터치 저장을 제안한다.
 *
 * 사용자 요청(2026-12-18): *"자주검색사고 도착하는곳 집 또는 회사로 저장저장"*
 *
 * - 검색 선택(`recordSearch`)과 주행 도착(`recordArrival`)을 같은 장소(반경 120m 또는 같은 이름)로 합산한다.
 * - 이력은 이 기기에만 JSON(`place_frequency.json`)으로 저장하고 서버로 보내지 않는다.
 * - [frequentCandidates] 는 점수 2점 이상(예: 검색 2회, 또는 도착 1회)인 곳을 점수 순으로 돌려준다.
 *
 * 안드로이드에 의존하지 않는 저장 로직이라 JVM 단위 테스트로 검증한다(`PlaceFrequencyStoreTest`).
 */
class PlaceFrequencyStore(
    private val file: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val FILE_NAME = "place_frequency.json"
        const val MAX_ENTRIES = 100
        const val MIN_CANDIDATE_SCORE = 2
        const val DEDUPE_RADIUS_M = 120.0
        const val ACQUIRE_RADIUS_M = 120.0
        const val SUGGEST_MIN_SCORE = 2
        const val PREFS_NAME = "rokid_hud_prefs"
        const val PREF_ROUTE_PREFERENCE = "route_preference_mode"

        fun normalizeName(name: String): String =
            name.trim().lowercase(Locale.KOREA).filterNot { it.isWhitespace() || it in ",.·-()[]" }
    }

    fun all(): List<PlaceFrequencyEntry> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) return emptyList()
            val arr = JSONArray(text)
            val out = ArrayList<PlaceFrequencyEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                if (name.isBlank() || (lat == 0.0 && lng == 0.0)) continue
                out.add(
                    PlaceFrequencyEntry(
                        name = name,
                        lat = lat,
                        lng = lng,
                        searches = o.optInt("searches", 0),
                        arrivals = o.optInt("arrivals", 0),
                        lastAtMs = o.optLong("at", 0L)
                    )
                )
            }
            out.sortedWith(compareByDescending<PlaceFrequencyEntry> { it.score }.thenByDescending { it.lastAtMs })
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun recordSearch(name: String, lat: Double, lng: Double, nowMs: Long = clock()): PlaceFrequencyEntry? =
        record(name, lat, lng, addSearch = 1, addArrival = 0, nowMs = nowMs)

    fun recordArrival(name: String, lat: Double, lng: Double, nowMs: Long = clock()): PlaceFrequencyEntry? =
        record(name, lat, lng, addSearch = 0, addArrival = 1, nowMs = nowMs)

    private fun record(
        name: String,
        lat: Double,
        lng: Double,
        addSearch: Int,
        addArrival: Int,
        nowMs: Long
    ): PlaceFrequencyEntry? {
        val clean = name.trim()
        if (clean.isBlank() || (lat == 0.0 && lng == 0.0)) return null
        val list = all().toMutableList()
        val norm = normalizeName(clean)
        val idx = list.indexOfFirst { e ->
            AheadGeometry.haversineM(lat, lng, e.lat, e.lng) <= DEDUPE_RADIUS_M ||
                (norm.isNotEmpty() && normalizeName(e.name) == norm)
        }
        val updated = if (idx >= 0) {
            val old = list.removeAt(idx)
            PlaceFrequencyEntry(
                name = clean,
                lat = lat,
                lng = lng,
                searches = old.searches + addSearch,
                arrivals = old.arrivals + addArrival,
                lastAtMs = nowMs
            )
        } else {
            PlaceFrequencyEntry(clean, lat, lng, addSearch, addArrival, nowMs)
        }
        list.add(updated)
        save(list.sortedWith(compareByDescending<PlaceFrequencyEntry> { it.score }.thenByDescending { it.lastAtMs }).take(MAX_ENTRIES))
        return updated
    }

    /** 자주 찾는 후보(기본 2점 이상) — 점수 높은 순. */
    fun frequentCandidates(minScore: Int = MIN_CANDIDATE_SCORE, limit: Int = 3): List<PlaceFrequencyEntry> =
        all().filter { it.score >= minScore }.take(limit)

    /** 가장 자주 찾는 후보 하나 — 없으면 null. */
    fun topCandidate(minScore: Int = MIN_CANDIDATE_SCORE): PlaceFrequencyEntry? =
        frequentCandidates(minScore, 1).firstOrNull()

    /** 이 장소가 등록된 집/회사 좌표 부근(120m 안)인지 판정한다 — 도착 안내용. */
    fun matchingSavedSlot(context: Context, lat: Double, lng: Double): HomeWorkSlot? {
        if (lat == 0.0 && lng == 0.0) return null
        for (slot in HomeWorkSlot.entries) {
            val p = HomeWorkPlaces.load(context, slot) ?: continue
            if (AheadGeometry.haversineM(lat, lng, p.lat, p.lng) <= ACQUIRE_RADIUS_M) return slot
        }
        return null
    }

    fun clear() {
        try { if (file.exists()) file.delete() } catch (_: Exception) {}
    }

    private fun save(list: List<PlaceFrequencyEntry>) {
        try {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            for (e in list) {
                arr.put(JSONObject().apply {
                    put("name", e.name)
                    put("lat", e.lat)
                    put("lng", e.lng)
                    put("searches", e.searches)
                    put("arrivals", e.arrivals)
                    put("at", e.lastAtMs)
                })
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}

/** v3.6: 폰 앱에서 쓰는 [PlaceFrequencyStore] 하나 — filesDir 아래 JSON 으로 영구 저장. */
object PlaceFrequencyPrefs {
    @Volatile
    private var cached: PlaceFrequencyStore? = null

    fun get(context: Context): PlaceFrequencyStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            val s = PlaceFrequencyStore(File(app.filesDir, PlaceFrequencyStore.FILE_NAME))
            cached = s
            return s
        }
    }

    fun resetForTests() {
        cached = null
    }
}
