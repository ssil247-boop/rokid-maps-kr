package com.rokid.hud.phone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * v3.6: 목적지별로 자주 간 경로를 기억하는 로컬 주행 이력 한 건.
 * @param destKey 목적지 좌표 키(약 100m 격자)
 * @param roadNames 이 경로가 지나는 대표 도로명(최대 12개)
 * @param cells 경로 폴리라인을 약 200m 격자로 나눈 대표 셀(최대 120개)
 */
data class FrequentRouteEntry(
    val destKey: String,
    val roadNames: List<String>,
    val cells: List<String>,
    val atMs: Long
)

/**
 * v3.6 **자주 가는 경로 저장소** — 사용자가 추천 도로 대신 `자주 가는 경로`를 고르면
 * 목적지별로 최근에 달린 경로(도로명·좌표 셀)와 가장 비슷한 후보를 고른다.
 *
 * - 기기에만 JSON 파일 한 개(`frequent_routes.json`)로 저장한다(개인정보·서버 전송 없음).
 * - 최대 [MAX_ENTRIES]건까지 오래된 것부터 버린다.
 *
 * 안드로이드에 의존하지 않는 저장 로직이라 JVM 단위 테스트로 검증한다(`FrequentRoutePolicyTest`).
 */
class FrequentRouteStore(
    private val file: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val FILE_NAME = "frequent_routes.json"
        const val MAX_ENTRIES = 200
        const val MAX_ROADS = 12
        const val MAX_CELLS = 120

        /** 목적지 좌표 키 — 소수점 3자리(약 100m) 격자. */
        fun destKey(lat: Double, lng: Double): String =
            String.format(Locale.US, "%.3f,%.3f", lat, lng)
    }

    /** 주행 이력 한 건을 저장한다. */
    fun record(
        destKey: String,
        roadNames: List<String>,
        cells: List<String>,
        nowMs: Long = clock()
    ): FrequentRouteEntry {
        val entry = FrequentRouteEntry(
            destKey = destKey,
            roadNames = roadNames.filter { it.isNotBlank() }.distinct().take(MAX_ROADS),
            cells = cells.filter { it.isNotBlank() }.distinct().take(MAX_CELLS),
            atMs = nowMs
        )
        val list = all().toMutableList()
        list.add(entry)
        save(list.sortedByDescending { it.atMs }.take(MAX_ENTRIES))
        return entry
    }

    /** 그 목적지로 달렸던 이력(최신순). */
    fun entriesFor(destKey: String): List<FrequentRouteEntry> =
        all().filter { it.destKey == destKey }

    fun all(): List<FrequentRouteEntry> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) return emptyList()
            val arr = JSONArray(text)
            val out = ArrayList<FrequentRouteEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val dest = o.optString("dest", "")
                if (dest.isBlank()) continue
                val roads = o.optJSONArray("roads")?.let { a ->
                    (0 until a.length()).mapNotNull { k -> a.optString(k).takeIf { it.isNotBlank() } }
                } ?: emptyList()
                val cells = o.optJSONArray("cells")?.let { a ->
                    (0 until a.length()).mapNotNull { k -> a.optString(k).takeIf { it.isNotBlank() } }
                } ?: emptyList()
                out.add(FrequentRouteEntry(dest, roads, cells, o.optLong("at", 0L)))
            }
            out.sortedByDescending { it.atMs }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun count(): Int = all().size

    fun clear() {
        try { if (file.exists()) file.delete() } catch (_: Exception) {}
    }

    private fun save(list: List<FrequentRouteEntry>) {
        try {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            for (e in list) {
                arr.put(JSONObject().apply {
                    put("dest", e.destKey)
                    put("roads", JSONArray(e.roadNames))
                    put("cells", JSONArray(e.cells))
                    put("at", e.atMs)
                })
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}

/** v3.6: 폰 앱에서 쓰는 [FrequentRouteStore] 하나 — 앱 filesDir 아래 JSON 파일로 영구 저장. */
object FrequentRoutePrefs {
    @Volatile
    private var cached: FrequentRouteStore? = null

    fun get(context: Context): FrequentRouteStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            val s = FrequentRouteStore(File(app.filesDir, FrequentRouteStore.FILE_NAME))
            cached = s
            return s
        }
    }

    fun resetForTests() {
        cached = null
    }
}
