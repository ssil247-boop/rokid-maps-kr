package com.rokid.hud.phone

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 이동식(고정식 아님) 과속 단속 카메라 제보를 **기기에만** 저장한다 (v2.22).
 *
 * - 저장 내용: 위도·경도·제보 시각. 개인정보(누가·어떤 기기에서)는 담지 않는다.
 * - 만료: 제보한 날부터 30일. 만료된 제보는 읽을 때 지운다.
 * - 상한: 300건. 넘으면 오래된 것부터 버린다.
 * - 서버로 보내지 않는다(공유·전송 없음). 안내 중 현재 위치 주변 제보를 같은 방식으로 경고하는 데만 쓴다.
 *
 * JSON 파일 한 개(`mobile_camera_reports.json`)로 저장해 앱을 껐다 켜도 유지된다.
 */
class MobileCameraStore(
    private val file: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    data class Report(
        val lat: Double,
        val lng: Double,
        val reportedAtMs: Long,
        /** v3.6: 제보할 때의 진행 방위(도, 0=북) — 모르면 -1 */
        val headingDeg: Float = -1f,
        /** v3.6: 제보할 때 고른 제한속도(km/h) — 모르면 -1 */
        val limitKmh: Int = -1
    ) {
        val key: String get() = String.format(java.util.Locale.US, "%.5f,%.5f", lat, lng)
        fun ageDays(nowMs: Long): Double = (nowMs - reportedAtMs) / 86_400_000.0
    }

    /** 같은 자리 중복 제보를 합칠 때 쓰는 반경(m). */
    private val dedupeRadiusM = 40.0

    /**
     * 현재 위치를 이동식 카메라로 제보한다.
     * 40m 안에 이미 제보가 있으면 새로 쌓지 않고 그 제보의 시각만 갱신한다.
     * @return 이번에 새로 만든(또는 갱신한) 제보.
     */
    fun add(
        lat: Double,
        lng: Double,
        nowMs: Long = clock(),
        headingDeg: Float = -1f,
        limitKmh: Int = -1
    ): Report {
        if (lat == 0.0 && lng == 0.0) throw IllegalArgumentException("좌표가 없습니다")
        val list = load(nowMs).toMutableList()
        val near = list.firstOrNull { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= dedupeRadiusM }
        val report = Report(lat, lng, nowMs, headingDeg, limitKmh)
        if (near != null) {
            list.remove(near)
        }
        list.add(report)
        save(list.sortedByDescending { it.reportedAtMs }.take(MAX_REPORTS))
        return report
    }

    /** 지금 유효한(30일 이내) 제보 목록 — 최신순. 만료분은 지운다. */
    fun active(nowMs: Long = clock()): List<Report> = load(nowMs)

    /** (lat,lng) 반경 [radiusM] 안의 유효한 제보(가까운 순). */
    fun nearby(lat: Double, lng: Double, radiusM: Double = 600.0, nowMs: Long = clock()): List<Report> {
        return active(nowMs)
            .filter { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedBy { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) }
    }

    /** 제보 하나를 지운다(잘못 제보했을 때). */
    fun remove(report: Report, nowMs: Long = clock()) {
        val list = load(nowMs).filterNot { it.key == report.key }
        save(list)
    }

    fun clear() {
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    private fun load(nowMs: Long): List<Report> {
        val raw = loadRaw()
        val valid = raw.filter { nowMs - it.reportedAtMs <= TTL_MS && it.reportedAtMs > 0L }
        return if (valid.size != raw.size) {
            save(valid)
            valid
        } else valid
    }

    private fun loadRaw(): List<Report> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) return emptyList()
            val arr = JSONArray(text)
            val out = ArrayList<Report>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                val at = o.optLong("at", 0L)
                if (lat == 0.0 && lng == 0.0) continue
                val heading = o.optDouble("hdg", -1.0).toFloat()
                val limit = o.optInt("lim", -1)
                out.add(Report(lat, lng, at, heading, limit))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(list: List<Report>) {
        try {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            for (r in list) {
                arr.put(JSONObject().apply {
                    put("lat", r.lat)
                    put("lng", r.lng)
                    put("at", r.reportedAtMs)
                    if (r.headingDeg.isFinite() && r.headingDeg >= 0f) put("hdg", r.headingDeg.toDouble())
                    if (r.limitKmh > 0) put("lim", r.limitKmh)
                })
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    companion object {
        /** 제보 유효 기간 — 30일. */
        const val TTL_MS = 30L * 24 * 60 * 60 * 1000
        /** 저장 상한. */
        const val MAX_REPORTS = 300
        const val FILE_NAME = "mobile_camera_reports.json"
    }
}
