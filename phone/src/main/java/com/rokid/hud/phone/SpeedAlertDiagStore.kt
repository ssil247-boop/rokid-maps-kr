package com.rokid.hud.phone

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * v0.77 (FEEDBACK-LOCAL-SYNC-01 · SPEED-ALERT-CAM-ONLY-01): **과속 경고 진단 기록**.
 *
 * 경고음이 울린 때(`chime`)와 카메라가 없어 일부러 무음으로 둔 때(`silent_no_camera`),
 * 카메라 접근 알림(`camera_alert`)을 짧게 남겨 두었다가 내비 종료 시 비공개 피드백 저장소의
 * 로컬 스냅샷(`source=local_state_snapshot`)에 함께 올린다. 기기에만 최근 [MAX_ENTRIES]건 보관한다.
 */
class SpeedAlertDiagStore(
    private val file: File,
    /** v0.83 (SPEED-DIAG-SESSION-MARKER-01): 기록 시 앱 버전 — 이전 버전 데이터 혼동 방지 */
    private val appVersion: String = "",
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    /** v0.83: 지금 길안내 세션 시작 시각 — 새 진단 항목에 함께 기록해 이전 세션 데이터와 구분한다. */
    @Volatile var sessionStartTs: Long = 0L

    data class Entry(
        val ts: Long,
        val event: String,
        val lat: Double = 0.0,
        val lng: Double = 0.0,
        val speedKmh: Int = -1,
        val limitKmh: Int = -1,
        val cameraDistM: Int = -1,
        val cameraKey: String = "",
        val detail: String = "",
        /** v0.83: 이 항목이 속한 길안내 세션 시작 시각(ms, 모르면 0) */
        val sessionStartTs: Long = 0L,
        /** v0.83: 이 항목이 기록될 때의 앱 버전 */
        val appVersionAtAdd: String = ""
    )

    /** 진단 한 건 추가 — 최근 [MAX_ENTRIES]건만 남긴다. */
    fun add(
        event: String,
        lat: Double = 0.0,
        lng: Double = 0.0,
        speedKmh: Int = -1,
        limitKmh: Int = -1,
        cameraDistM: Int = -1,
        cameraKey: String = "",
        detail: String = "",
        nowMs: Long = clock()
    ) {
        try {
            val list = all().toMutableList()
            list.add(Entry(nowMs, event, lat, lng, speedKmh, limitKmh, cameraDistM, cameraKey.take(80), detail.take(120),
                sessionStartTs = sessionStartTs, appVersionAtAdd = appVersion))
            val trimmed = list.sortedBy { it.ts }.takeLast(MAX_ENTRIES)
            save(trimmed)
        } catch (_: Exception) {
        }
    }

    fun all(): List<Entry> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) return emptyList()
            val arr = JSONArray(text)
            val out = ArrayList<Entry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    Entry(
                        ts = o.optLong("ts", 0L),
                        event = o.optString("event", ""),
                        lat = o.optDouble("lat", 0.0),
                        lng = o.optDouble("lng", 0.0),
                        speedKmh = o.optInt("speedKmh", -1),
                        limitKmh = o.optInt("limitKmh", -1),
                        cameraDistM = o.optInt("cameraDistM", -1),
                        cameraKey = o.optString("cameraKey", ""),
                        detail = o.optString("detail", ""),
                        sessionStartTs = o.optLong("sessionStartTs", 0L),
                        appVersionAtAdd = o.optString("appVersionAtAdd", "")
                    )
                )
            }
            out.sortedBy { it.ts }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun count(): Int = all().size

    fun clear() {
        try { if (file.exists()) file.delete() } catch (_: Exception) {}
    }

    fun toJsonArray(): JSONArray {
        val arr = JSONArray()
        for (e in all()) {
            arr.put(JSONObject().apply {
                put("ts", e.ts)
                put("event", e.event)
                if (e.lat != 0.0 || e.lng != 0.0) { put("lat", e.lat); put("lng", e.lng) }
                if (e.speedKmh >= 0) put("speedKmh", e.speedKmh)
                if (e.limitKmh >= 0) put("limitKmh", e.limitKmh)
                if (e.cameraDistM >= 0) put("cameraDistM", e.cameraDistM)
                if (e.cameraKey.isNotBlank()) put("cameraKey", e.cameraKey)
                if (e.detail.isNotBlank()) put("detail", e.detail)
                if (e.sessionStartTs > 0L) put("sessionStartTs", e.sessionStartTs)
                if (e.appVersionAtAdd.isNotBlank()) put("appVersionAtAdd", e.appVersionAtAdd)
            })
        }
        return arr
    }

    private fun save(list: List<Entry>) {
        try {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            for (e in list) {
                arr.put(JSONObject().apply {
                    put("ts", e.ts)
                    put("event", e.event)
                    put("lat", e.lat)
                    put("lng", e.lng)
                    put("speedKmh", e.speedKmh)
                    put("limitKmh", e.limitKmh)
                    put("cameraDistM", e.cameraDistM)
                    put("cameraKey", e.cameraKey)
                    put("detail", e.detail)
                    if (e.sessionStartTs > 0L) put("sessionStartTs", e.sessionStartTs)
                    if (e.appVersionAtAdd.isNotBlank()) put("appVersionAtAdd", e.appVersionAtAdd)
                })
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    companion object {
        const val FILE_NAME = "speed_alert_diag.json"
        const val MAX_ENTRIES = 200
    }
}

/** 폰 앱 공용 [SpeedAlertDiagStore] — `filesDir/speed_alert_diag.json`. */
object SpeedAlertDiagPrefs {
    @Volatile private var cached: SpeedAlertDiagStore? = null

    fun get(context: android.content.Context): SpeedAlertDiagStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            // v0.83 (SPEED-DIAG-SESSION-MARKER-01): 기록할 때의 앱 버전을 함께 남긴다
            val s = SpeedAlertDiagStore(File(app.filesDir, SpeedAlertDiagStore.FILE_NAME), appVersion = BuildConfig.VERSION_NAME)
            cached = s
            return s
        }
    }

    fun resetForTests() { cached = null }
}
