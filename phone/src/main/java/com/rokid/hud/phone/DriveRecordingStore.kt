package com.rokid.hud.phone

import android.content.Context
import com.rokid.hud.shared.guide.DriveRecording
import com.rokid.hud.shared.guide.DriveReplayPolicy
import com.rokid.hud.shared.guide.DriveSample
import com.rokid.hud.shared.guide.ReplayTimeline
import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * v0.75 (DEMO-REPLAY-01): **실주행 기록 저장소** — 실제 차량 길안내 중 폰 GPS 표본(시각·좌표·속도·방위각·도로명)을
 * 로컬(`filesDir/drive_recordings/drive_recordings.json`)에 1초 간격으로 누적하고, **도착(주행 완료)** 시
 * 한 건의 [DriveRecording] 으로 저장한다. 모의주행 때 같은 경로면 [findReplayFor] → [timelineFor] 로
 * 기록된 속도·타이밍 그대로 재생한다. 기록이 없는 경로는 기존 DemoSpeedPolicy 모의주행으로 자동 폴백한다.
 *
 * - 기기에만 저장(개인정보·서버 전송 없음). 최대 [MAX_RECORDINGS]건까지 오래된 것부터 버린다.
 * - 안드로이드 의존은 파일 입출력뿐 — 순수 판정은 [DriveReplayPolicy] 가 맡는다.
 */
class DriveRecordingStore(
    private val dir: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, DIR_NAME))

    companion object {
        const val DIR_NAME = "drive_recordings"
        const val FILE_NAME = "drive_recordings.json"
        const val MAX_RECORDINGS = 30
        /** 표본 간격(ms) — 1초에 한 점 */
        const val SAMPLE_INTERVAL_MS = 900L
        /** 한 기록의 표본 상한(약 2시간) — 파일이 무한정 커지지 않게 */
        const val MAX_SAMPLES_PER_RECORDING = 7_200
    }

    private val file: File get() = File(dir, FILE_NAME)

    private var sessionActive = false
    private var sessionStartMs = 0L
    private var sessionMode = "driving"
    private var sessionLabel = ""
    private var lastSampleAtMs = 0L
    private val sessionSamples = ArrayList<DriveSample>()

    val isRecording: Boolean get() = sessionActive
    val sessionSampleCount: Int get() = sessionSamples.size

    /** 실제 길안내 시작 시 호출 — 새 주행 세션을 연다. */
    @Synchronized
    fun startSession(mode: String = "driving", label: String = "", nowMs: Long = clock()) {
        sessionActive = true
        sessionStartMs = nowMs
        sessionMode = mode
        sessionLabel = label
        lastSampleAtMs = 0L
        sessionSamples.clear()
    }

    /** GPS 표본 하나 — [SAMPLE_INTERVAL_MS] 보다 자주 오면 무시한다. */
    @Synchronized
    fun addSample(
        lat: Double,
        lng: Double,
        speedKmh: Float,
        bearingDeg: Float,
        roadName: String = "",
        nowMs: Long = clock()
    ) {
        if (!sessionActive) return
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return
        if (lastSampleAtMs != 0L && nowMs - lastSampleAtMs < SAMPLE_INTERVAL_MS) return
        if (sessionSamples.size >= MAX_SAMPLES_PER_RECORDING) return
        lastSampleAtMs = nowMs
        sessionSamples.add(
            DriveSample(
                tMs = (nowMs - sessionStartMs).coerceAtLeast(0L),
                lat = lat,
                lng = lng,
                speedKmh = if (speedKmh.isFinite() && speedKmh >= 0f) speedKmh else -1f,
                bearingDeg = bearingDeg,
                roadName = roadName.take(40)
            )
        )
    }

    /**
     * 주행 완료(도착) — 세션 표본이 [DriveReplayPolicy.isValid] 기준을 넘으면 한 건으로 저장한다.
     * @return 저장된 기록(너무 짧으면 null)
     */
    @Synchronized
    fun finishSession(
        label: String = "",
        endLat: Double = Double.NaN,
        endLng: Double = Double.NaN,
        nowMs: Long = clock()
    ): DriveRecording? {
        if (!sessionActive) return null
        sessionActive = false
        val samples = sessionSamples.toList()
        sessionSamples.clear()
        if (samples.size < DriveReplayPolicy.MIN_SAMPLES) return null
        val duration = samples.last().tMs - samples.first().tMs
        if (duration < DriveReplayPolicy.MIN_DURATION_MS) return null
        val first = samples.first()
        val last = samples.last()
        val rec = DriveRecording(
            id = "rec-${sessionStartMs}",
            label = label.ifBlank { sessionLabel },
            startLat = first.lat,
            startLng = first.lng,
            endLat = if (endLat.isFinite()) endLat else last.lat,
            endLng = if (endLng.isFinite()) endLng else last.lng,
            samples = samples,
            recordedAtMs = sessionStartMs,
            mode = sessionMode
        )
        if (!rec.isValid) return null
        val list = loadAll().filter { it.id != rec.id }.toMutableList()
        list.add(rec)
        save(list.sortedByDescending { it.recordedAtMs }.take(MAX_RECORDINGS))
        return rec
    }

    /** 도착 전 중지 — 저장하지 않고 버린다. */
    @Synchronized
    fun cancelSession() {
        sessionActive = false
        sessionSamples.clear()
        lastSampleAtMs = 0L
    }

    fun loadAll(): List<DriveRecording> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) return emptyList()
            val arr = JSONArray(text)
            val out = ArrayList<DriveRecording>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val sa = o.optJSONArray("samples") ?: continue
                val samples = ArrayList<DriveSample>(sa.length())
                for (k in 0 until sa.length()) {
                    val s = sa.optJSONObject(k) ?: continue
                    samples.add(
                        DriveSample(
                            tMs = s.optLong("t", 0L),
                            lat = s.optDouble("lat", Double.NaN),
                            lng = s.optDouble("lng", Double.NaN),
                            speedKmh = s.optDouble("v", -1.0).toFloat(),
                            bearingDeg = s.optDouble("b", Double.NaN).toFloat(),
                            roadName = s.optString("r", "")
                        )
                    )
                }
                val rec = DriveRecording(
                    id = o.optString("id", ""),
                    label = o.optString("label", ""),
                    startLat = o.optDouble("sLat", Double.NaN),
                    startLng = o.optDouble("sLng", Double.NaN),
                    endLat = o.optDouble("eLat", Double.NaN),
                    endLng = o.optDouble("eLng", Double.NaN),
                    samples = samples,
                    recordedAtMs = o.optLong("at", 0L),
                    mode = o.optString("mode", "driving")
                )
                if (rec.id.isNotBlank() && rec.samples.isNotEmpty()) out.add(rec)
            }
            out.sortedByDescending { it.recordedAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 이 경로선에 맞는 실주행 기록 하나 — 없으면 null(기존 적정 속도 모의주행으로 폴백). */
    fun findReplayFor(waypoints: List<Waypoint>): DriveRecording? {
        if (waypoints.size < 2) return null
        return try { DriveReplayPolicy.choose(loadAll(), waypoints) } catch (_: Exception) { null }
    }

    /** 기록 → 경로선 타임라인. 경로가 비거나 표본이 부족하면 null. */
    fun timelineFor(rec: DriveRecording, waypoints: List<Waypoint>): ReplayTimeline? =
        try { DriveReplayPolicy.buildTimeline(rec, waypoints) } catch (_: Exception) { null }

    /** 학습/재생 기록 전체 삭제 — 되돌릴 수 없음(UI 확인 후 호출). */
    @Synchronized
    fun clear() {
        try { if (file.exists()) file.delete() } catch (_: Exception) {}
    }

    fun count(): Int = loadAll().size

    private fun save(list: List<DriveRecording>) {
        try {
            dir.mkdirs()
            val arr = JSONArray()
            for (rec in list) {
                val sa = JSONArray()
                for (s in rec.samples) {
                    sa.put(JSONObject().apply {
                        put("t", s.tMs)
                        put("lat", s.lat)
                        put("lng", s.lng)
                        put("v", s.speedKmh.toDouble())
                        put("b", if (s.bearingDeg.isFinite()) s.bearingDeg.toDouble() else Double.NaN)
                        if (s.roadName.isNotBlank()) put("r", s.roadName)
                    })
                }
                arr.put(JSONObject().apply {
                    put("id", rec.id)
                    put("label", rec.label)
                    put("sLat", rec.startLat)
                    put("sLng", rec.startLng)
                    put("eLat", rec.endLat)
                    put("eLng", rec.endLng)
                    put("at", rec.recordedAtMs)
                    put("mode", rec.mode)
                    put("samples", sa)
                })
            }
            val tmp = File(dir, "$FILE_NAME.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(arr.toString())
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }
}

/** v0.75: 폰 앱에서 쓰는 [DriveRecordingStore] 하나. */
object DriveRecordingPrefs {
    @Volatile
    private var cached: DriveRecordingStore? = null

    fun get(context: Context): DriveRecordingStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val s = DriveRecordingStore(context.applicationContext ?: context)
            cached = s
            return s
        }
    }

    fun resetForTests() {
        cached = null
    }

    /** 사람이 읽는 기록 요약 — `계양경찰서 → 루원시티 대성베르힐 2차 · 12분 · 4.2km` (테스트·진단용). */
    fun describe(rec: DriveRecording): String {
        val mins = (rec.durationMs / 60_000.0)
        return String.format(Locale.US, "%s · %.1f분 · 표본 %d", rec.label.ifBlank { "주행 기록" }, mins, rec.samples.size)
    }
}
