package com.rokid.hud.phone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * v0.77 (FEEDBACK-LOCAL-SYNC-01): **내비 종료 시 폰에 저장된 로컬 데이터 일괄 스냅샷**.
 *
 * 발니님 요청(2026-12-25): `"그리고 폰에 과속정고등 음성제보 등 저장한것 내비종료시 github에 올려
 * 다음 펍업전 피클분석 반영할것"`.
 *
 * 기존 종료 업로드 큐(`filesDir/fieldreports/feedback_*.json` + `.m4a`)에는 음성 제보·폰 버튼 제보만
 * 들어갔다. 이제 내비가 끝날 때 아래 로컬 저장소를 한 장의 스냅샷 JSON(`source=local_state_snapshot`)으로
 * 같은 큐에 적재해, [FeedbackUploadWorker] 가 비공개 저장소(`private==true`) `feedback/` 로 함께 올린다.
 *  - 제한속도 오버라이드([SpeedLimitOverrideStore])
 *  - 사용자 등록 로드 알림/고정 카메라([RoadAlertStore]) · 이동식 카메라([MobileCameraStore])
 *  - 삭제 억제 카메라 블랙리스트([SuppressedCameraStore])
 *  - 과속 경고 진단([SpeedAlertDiagStore])
 *
 * 토큰 등 비밀값은 절대 넣지 않는다. 업로드 실패 시 파일이 남아 다음 실행/네트워크 복구 때 재시도된다.
 */
object LocalStateSnapshotPolicy {
    const val SOURCE = "local_state_snapshot"
    const val REPORT_TYPE = "local_state"
    const val COMMAND = "LocalStateSnapshot"

    fun buildJson(
        nowMs: Long,
        appVersion: String,
        overrides: List<SpeedLimitOverride>,
        alerts: List<RoadAlert>,
        mobileCameras: List<MobileCameraStore.Report>,
        suppressed: List<SuppressedCameraStore.Entry>,
        diag: List<SpeedAlertDiagStore.Entry>
    ): String {
        val o = JSONObject()
        o.put("ts", nowMs)
        o.put("appVersion", appVersion)
        o.put("source", SOURCE)
        o.put("reportType", REPORT_TYPE)
        o.put("sttText", "")
        o.put("command", COMMAND)
        o.put("applied", false)
        o.put("hasAudio", false)
        o.put("note", "내비 종료 로컬 스냅샷 — 제한속도 ${overrides.size} · 로드알림/고정카메라 ${alerts.size} · " +
            "이동식 ${mobileCameras.size} · 삭제억제 ${suppressed.size} · 과속진단 ${diag.size}")
        o.put("speedLimitOverrides", JSONArray().apply {
            for (v in overrides) put(JSONObject().apply {
                put("lat", v.lat); put("lng", v.lng); put("kmh", v.limitKmh)
                put("radius", v.radiusM)
                if (v.roadName.isNotBlank()) put("road", v.roadName)
                if (v.cameraKey.isNotBlank()) put("cam", v.cameraKey)
                put("at", v.createdAtMs)
            })
        })
        o.put("roadAlerts", JSONArray().apply {
            for (a in alerts) put(JSONObject().apply {
                put("kind", a.kind); put("lat", a.lat); put("lng", a.lng)
                put("radius", a.radiusM)
                if (a.text.isNotBlank()) put("text", a.text)
                put("at", a.createdAtMs)
            })
        })
        // 사용자 카메라 — 고정 카메라(roadAlert kind=fixed_camera) / 이동식 카메라(MobileCameraStore)
        o.put("userFixedCameras", JSONArray().apply {
            for (a in alerts.filter { it.kind == "fixed_camera" }) put(JSONObject().apply {
                put("lat", a.lat); put("lng", a.lng); put("at", a.createdAtMs)
                if (a.text.isNotBlank()) put("text", a.text)
            })
        })
        o.put("mobileCameras", JSONArray().apply {
            for (m in mobileCameras) put(JSONObject().apply {
                put("lat", m.lat); put("lng", m.lng); put("at", m.reportedAtMs)
                if (m.headingDeg.isFinite() && m.headingDeg >= 0f) put("hdg", m.headingDeg.toDouble())
                if (m.limitKmh > 0) put("lim", m.limitKmh)
            })
        })
        o.put("suppressedCameras", JSONArray().apply {
            for (e in suppressed) put(JSONObject().apply {
                put("lat", e.lat); put("lng", e.lng); put("at", e.atMs)
                if (e.key.isNotBlank()) put("key", e.key)
                if (e.note.isNotBlank()) put("note", e.note)
            })
        })
        o.put("speedAlertDiag", JSONArray().apply {
            for (d in diag) put(JSONObject().apply {
                put("ts", d.ts); put("event", d.event)
                if (d.lat != 0.0 || d.lng != 0.0) { put("lat", d.lat); put("lng", d.lng) }
                if (d.speedKmh >= 0) put("speedKmh", d.speedKmh)
                if (d.limitKmh >= 0) put("limitKmh", d.limitKmh)
                if (d.cameraDistM >= 0) put("cameraDistM", d.cameraDistM)
                if (d.cameraKey.isNotBlank()) put("cameraKey", d.cameraKey)
                if (d.detail.isNotBlank()) put("detail", d.detail)
            })
        })
        o.put("counts", JSONObject().apply {
            put("speedLimitOverrides", overrides.size)
            put("roadAlerts", alerts.size)
            put("mobileCameras", mobileCameras.size)
            put("suppressedCameras", suppressed.size)
            put("speedAlertDiag", diag.size)
        })
        return o.toString()
    }

    /**
     * 지금 로컬 저장소 전체를 한 장의 스냅샷 JSON 으로 `filesDir/fieldreports/feedback_{epoch}.json` 에 쓴다.
     * @return 적재한 파일(실패하면 null — 실패해도 내비 종료를 막지 않는다).
     */
    fun writeNow(context: Context, appVersion: String, nowMs: Long = System.currentTimeMillis()): File? {
        return try {
            val app = context.applicationContext ?: context
            val overrides = try { SpeedLimitOverridePrefs.get(app).all() } catch (_: Exception) { emptyList() }
            val alerts = try { RoadAlertPrefs.get(app).active(nowMs) } catch (_: Exception) { emptyList() }
            val mobile = try {
                val f = File(app.filesDir, MobileCameraStore.FILE_NAME)
                MobileCameraStore(f) { nowMs }.active(nowMs)
            } catch (_: Exception) { emptyList() }
            val suppressed = try { SuppressedCameraPrefs.get(app).all(nowMs) } catch (_: Exception) { emptyList() }
            val diag = try { SpeedAlertDiagPrefs.get(app).all() } catch (_: Exception) { emptyList() }
            val json = buildJson(nowMs, appVersion, overrides, alerts, mobile, suppressed, diag)
            val dir = File(app.filesDir, VoiceFeedbackPolicy.DIR_NAME).apply { mkdirs() }
            // 같은 ms 파일이 이미 있으면 1ms 씩 뒤로 밀어 충돌을 피한다
            var epoch = nowMs
            var f = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "json"))
            var guard = 0
            while (f.exists() && guard < 50) { epoch += 1; f = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "json")); guard++ }
            f.writeText(json, Charsets.UTF_8)
            VoiceFeedbackPolicy.pruneLocal(dir)
            f
        } catch (_: Exception) {
            null
        }
    }

    /** 진단 로그용 짧은 요약. */
    fun summaryOf(json: String): String {
        return try {
            val o = JSONObject(json)
            val c = o.optJSONObject("counts") ?: JSONObject()
            String.format(
                Locale.US, "제한속도 %d · 로드알림 %d · 이동식 %d · 억제 %d · 과속진단 %d",
                c.optInt("speedLimitOverrides"), c.optInt("roadAlerts"), c.optInt("mobileCameras"),
                c.optInt("suppressedCameras"), c.optInt("speedAlertDiag")
            )
        } catch (_: Exception) { "" }
    }
}
