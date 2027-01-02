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
    /** v0.79 (SNAPSHOT-DEDUPE-01): 같은 세션·같은 내용 스냅샷을 1회만 적재하기 위한 dedupe 키 저장소 */
    const val DEDUPE_PREFS = "local_state_snapshot_dedupe"
    const val KEY_LAST_DEDUPE = "last_dedupe_key"

    /**
     * v0.79 (SNAPSHOT-DEDUPE-01): 스냅샷 **내용 지문** — 제한속도·로드알림·이동식·억제·과속진단의
     * 현재 내용 전체를 SHA-256 16진 문자열로 요약한다(ts 제외 — 같은 내용이면 같은 값).
     */
    fun fingerprint(
        overrides: List<SpeedLimitOverride>,
        alerts: List<RoadAlert>,
        mobileCameras: List<MobileCameraStore.Report>,
        suppressed: List<SuppressedCameraStore.Entry>,
        diag: List<SpeedAlertDiagStore.Entry>
    ): String {
        val sb = StringBuilder()
        for (v in overrides) sb.append("O,").append(v.lat).append(',').append(v.lng).append(',')
            .append(v.limitKmh).append(',').append(v.radiusM).append(',').append(v.roadName)
            .append(',').append(v.cameraKey).append(',').append(v.createdAtMs).append(';')
        for (a in alerts) sb.append("A,").append(a.kind).append(',').append(a.lat).append(',').append(a.lng)
            .append(',').append(a.radiusM).append(',').append(a.text).append(',').append(a.createdAtMs).append(';')
        for (m in mobileCameras) sb.append("M,").append(m.lat).append(',').append(m.lng).append(',')
            .append(m.reportedAtMs).append(',').append(m.limitKmh).append(';')
        for (e in suppressed) sb.append("S,").append(e.lat).append(',').append(e.lng).append(',')
            .append(e.atMs).append(',').append(e.key).append(';')
        for (d in diag) sb.append("D,").append(d.ts).append(',').append(d.event).append(',')
            .append(d.speedKmh).append(',').append(d.limitKmh).append(',').append(d.cameraDistM).append(',')
            .append(d.cameraKey).append(',').append(d.detail).append(';')
        return sha256Hex(sb.toString())
    }

    /** v0.79: dedupe 키 — `세션ID:내용해시`. 같은 세션에서 같은 내용이면 같은 키. */
    fun dedupeKey(sessionId: Int, contentHash: String): String = "$sessionId:$contentHash"

    private fun sha256Hex(text: String): String {
        return try {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            val bytes = md.digest(text.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xff))
            sb.toString()
        } catch (_: Exception) {
            // 해시를 못 만들면 대신 길이·해시코드로 — 내용이 같으면 같은 값이 나온다
            "${text.length}:${text.hashCode()}"
        }
    }

    /** v0.79: 새 안내(세션)가 시작되면 dedupe 기록을 지운다 — 새 여정은 같은 내용이어도 1회 적재한다. */
    fun resetDedupe(context: Context) {
        try {
            val app = context.applicationContext ?: context
            app.getSharedPreferences(DEDUPE_PREFS, Context.MODE_PRIVATE).edit().remove(KEY_LAST_DEDUPE).apply()
        } catch (_: Exception) {}
    }

    fun buildJson(
        nowMs: Long,
        appVersion: String,
        overrides: List<SpeedLimitOverride>,
        alerts: List<RoadAlert>,
        mobileCameras: List<MobileCameraStore.Report>,
        suppressed: List<SuppressedCameraStore.Entry>,
        diag: List<SpeedAlertDiagStore.Entry>,
        /** v0.91 (#6): 차선 보정 스냅샷 — 교차로 신원(stepKey)과 함께 다음 주행에서 실좌표를 확정한다. */
        laneOverrides: List<UserLaneOverride> = emptyList(),
        /** v0.99 (#10): 내비 종료 시점 TTS 상태 진단 한 줄(무음 원인 추적) */
        ttsStatus: String = ""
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
        if (ttsStatus.isNotBlank()) o.put("ttsStatus", ttsStatus.take(600))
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
        // v0.91 (#6 LANE-GYEYANG-POLICE-4TH-SR-FIX-01): 차선 보정 원장 — 다음 주행 스냅샷으로 stepKey·실좌표를 확인한다.
        o.put("laneOverrides", JSONArray().apply {
            for (l in laneOverrides) put(JSONObject().apply {
                put("lat", l.lat); put("lng", l.lng); put("lane", l.laneNumber); put("code", l.code)
                put("radius", l.radiusM); put("at", l.createdAtMs)
                if (l.stepKey.isNotBlank()) put("step", l.stepKey)
                if (l.maneuver.isNotBlank()) put("man", l.maneuver)
            })
        })
        o.put("laneOverrideCount", laneOverrides.size)
        o.put("counts", JSONObject().apply {
            put("speedLimitOverrides", overrides.size)
            put("roadAlerts", alerts.size)
            put("mobileCameras", mobileCameras.size)
            put("suppressedCameras", suppressed.size)
            put("speedAlertDiag", diag.size)
            put("laneOverrides", laneOverrides.size)
        })
        return o.toString()
    }

    /**
     * 지금 로컬 저장소 전체를 한 장의 스냅샷 JSON 으로 `filesDir/fieldreports/feedback_{epoch}.json` 에 쓴다.
     * v0.79 (SNAPSHOT-DEDUPE-01): **세션 ID + 내용 해시**가 직전에 적재한 것과 같으면 다시 쓰지 않는다
     *   (종료 경로가 여러 번 불려도 같은 스냅샷이 3중 업로드되지 않는다).
     * @return 적재한 파일(중복·실패면 null — 실패해도 내비 종료를 막지 않는다).
     */
    fun writeNow(
        context: Context, appVersion: String, sessionId: Int = -1, nowMs: Long = System.currentTimeMillis(),
        ttsStatus: String = ""
    ): File? {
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
            // v0.91 (#6): 차선 보정도 스냅샷에 적재한다(교차로 신원 포함).
            val lanes = try { UserLaneOverridePrefs.get(app).all() } catch (_: Exception) { emptyList() }
            // v0.79 (SNAPSHOT-DEDUPE-01): 같은 세션·같은 내용이면 다시 적재하지 않는다
            val key = dedupeKey(sessionId, fingerprint(overrides, alerts, mobile, suppressed, diag))
            val prefs = app.getSharedPreferences(DEDUPE_PREFS, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_LAST_DEDUPE, null) == key) return null
            val json = buildJson(nowMs, appVersion, overrides, alerts, mobile, suppressed, diag, lanes, ttsStatus)
            val dir = File(app.filesDir, VoiceFeedbackPolicy.DIR_NAME).apply { mkdirs() }
            // 같은 ms 파일이 이미 있으면 1ms 씩 뒤로 밀어 충돌을 피한다
            var epoch = nowMs
            var f = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "json"))
            var guard = 0
            while (f.exists() && guard < 50) { epoch += 1; f = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "json")); guard++ }
            f.writeText(json, Charsets.UTF_8)
            prefs.edit().putString(KEY_LAST_DEDUPE, key).apply()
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
