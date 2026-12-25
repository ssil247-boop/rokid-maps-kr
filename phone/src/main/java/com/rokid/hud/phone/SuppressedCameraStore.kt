package com.rokid.hud.phone

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * v0.77 (VOICE-CAMERA-CRUD-01): **삭제된 단속 카메라 억제 블랙리스트**.
 *
 * 발니님 요청(2026-12-25): `"음성 제보 시 과속 카메라 또는 이동식 카메라 등록 또는 삭제 음성 할 경우에 반영할 것."`
 *
 * 사용자가 음성(또는 폰)으로 "과속 카메라 삭제"·"이동식 카메라 삭제"라고 하면
 *  - 내가 등록한 카메라(고정: [RoadAlertStore] `fixed_camera` / 이동식: [MobileCameraStore])는 지우고,
 *  - 공공 DB([KoreaSpeedCameraDb])의 카메라가 그 자리에 있으면 **이 저장소에 억제 항목으로 남겨**
 *    앞으로 그 카메라가 접근해도 안내·경고음·HUD 배지가 뜨지 않게 한다(오탐 차단).
 *
 * 기기에만 JSON 파일 하나(`suppressed_cameras.json`)로 영구 저장한다. 개인정보 없음(좌표·키·시각만).
 */
class SuppressedCameraStore(
    private val file: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    data class Entry(
        val lat: Double,
        val lng: Double,
        /** 공공 DB 카메라 키([SpeedCamera.key]) — 모르면 빈 문자열 */
        val key: String = "",
        val atMs: Long = 0L,
        val note: String = ""
    )

    /** 같은 카메라로 보는 거리(m) — 공공 DB 행이 갱신돼 키가 바뀌어도 좌표로 잡는다. */
    private val matchRadiusM: Double get() = MATCH_RADIUS_M

    /** 지금 유효한 억제 목록(최신순, 만료분 제거). */
    fun all(nowMs: Long = clock()): List<Entry> {
        val raw = loadRaw()
        val valid = raw.filter { it.atMs > 0L && nowMs - it.atMs <= TTL_MS }
        if (valid.size != raw.size) save(valid)
        return valid.sortedByDescending { it.atMs }
    }

    /** 억제 항목을 추가한다(120m 안 같은 항목은 새로 쌓지 않고 시각만 갱신). */
    fun add(
        lat: Double,
        lng: Double,
        key: String = "",
        note: String = "",
        nowMs: Long = clock()
    ): Entry? {
        if ((lat == 0.0 && lng == 0.0) || !lat.isFinite() || !lng.isFinite()) return null
        val list = all(nowMs).toMutableList()
        val near = list.firstOrNull {
            (key.isNotBlank() && it.key == key) || AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M
        }
        if (near != null) list.remove(near)
        val entry = Entry(lat, lng, key.trim(), nowMs, note.trim().take(120))
        list.add(entry)
        save(list.sortedByDescending { it.atMs }.take(MAX_ENTRIES))
        return entry
    }

    /** 이 카메라(공공 DB)가 삭제 억제됐는지 — 키가 같거나 좌표가 45m 안이면 억제. */
    fun isSuppressed(cam: SpeedCamera, nowMs: Long = clock()): Boolean {
        val list = all(nowMs)
        if (list.isEmpty()) return false
        return list.any { e ->
            (e.key.isNotBlank() && e.key == cam.key) ||
                AheadGeometry.haversineM(cam.lat, cam.lng, e.lat, e.lng) <= matchRadiusM
        }
    }

    /** 좌표만으로 억제 여부(테스트·진단용). */
    fun isSuppressedAt(lat: Double, lng: Double, nowMs: Long = clock()): Boolean =
        all(nowMs).any { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= matchRadiusM }

    fun nearby(lat: Double, lng: Double, radiusM: Double = 120.0, nowMs: Long = clock()): List<Entry> =
        all(nowMs).filter { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedBy { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) }

    fun count(nowMs: Long = clock()): Int = all(nowMs).size

    fun clear() {
        try { if (file.exists()) file.delete() } catch (_: Exception) {}
    }

    /** 피드백 스냅샷용 JSON 배열. */
    fun toJsonArray(nowMs: Long = clock()): JSONArray {
        val arr = JSONArray()
        for (e in all(nowMs)) {
            arr.put(JSONObject().apply {
                put("lat", e.lat)
                put("lng", e.lng)
                if (e.key.isNotBlank()) put("key", e.key)
                put("at", e.atMs)
                if (e.note.isNotBlank()) put("note", e.note)
            })
        }
        return arr
    }

    private fun loadRaw(): List<Entry> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) return emptyList()
            val arr = JSONArray(text)
            val out = ArrayList<Entry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                if ((lat == 0.0 && lng == 0.0) || !lat.isFinite() || !lng.isFinite()) continue
                out.add(
                    Entry(
                        lat = lat, lng = lng,
                        key = o.optString("key", ""),
                        atMs = o.optLong("at", 0L),
                        note = o.optString("note", "")
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun save(list: List<Entry>) {
        try {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            for (e in list) {
                arr.put(JSONObject().apply {
                    put("lat", e.lat)
                    put("lng", e.lng)
                    if (e.key.isNotBlank()) put("key", e.key)
                    put("at", e.atMs)
                    if (e.note.isNotBlank()) put("note", e.note)
                })
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    companion object {
        const val FILE_NAME = "suppressed_cameras.json"
        /** 억제 유지 기간 — 1년(사실상 영구, 공공 DB 오탐/철거 반영 전까지). */
        const val TTL_MS = 365L * 24 * 60 * 60 * 1000
        const val MAX_ENTRIES = 500
        const val DEDUPE_RADIUS_M = 120.0
        /** 공공 DB 카메라와 이 거리 안이면 같은 카메라로 본다(m). */
        const val MATCH_RADIUS_M = 45.0
        /** 삭제 명령 한 번에 억제할 공공 DB 카메라 최대 수(같은 교차로 다차로 중복 포함). */
        const val DELETE_RADIUS_M = 120.0
        const val MAX_SUPPRESS_PER_DELETE = 8

        fun formatKey(lat: Double, lng: Double): String =
            String.format(Locale.US, "%.5f,%.5f", lat, lng)
    }
}

/** 폰 앱 공용 [SuppressedCameraStore] — `filesDir/suppressed_cameras.json`. */
object SuppressedCameraPrefs {
    @Volatile private var cached: SuppressedCameraStore? = null

    fun get(context: android.content.Context): SuppressedCameraStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            val s = SuppressedCameraStore(File(app.filesDir, SuppressedCameraStore.FILE_NAME))
            cached = s
            return s
        }
    }

    fun resetForTests() { cached = null }
}
