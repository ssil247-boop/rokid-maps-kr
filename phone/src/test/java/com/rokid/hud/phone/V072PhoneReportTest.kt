package com.rokid.hud.phone

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.72 (V072-LIMITBTN-01 · V072-REPORT-UI-01) 회귀 테스트 —
 *  - 폰 제보 버튼(제한속도·이동식 카메라 등)도 비공개 GitHub 피드백 큐(`fieldreports/feedback_*.json`)로 적재
 *  - 모든 폰 제보 버튼 누름 확인(햅틱 + 버튼 색·문구 `제보됨 ✓` + 토스트)
 */
class V072PhoneReportTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val service by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val feedback by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText() }
    private val worker by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/FeedbackUploadWorker.kt").readText() }

    // ── 1. 피드백 JSON — 폰 제보 필드 ─────────────────────────────────────
    @Test
    fun `V072_LIMITBTN01 폰 버튼 제보 JSON 은 source·reportType·방위·요약을 싣는다`() {
        val meta = VoiceFeedbackMeta(
            epochMs = 1_790_000_000_000L,
            lat = 37.53057, lng = 126.72868,
            speedKmh = 33.3, speedLimitKmh = 50,
            roadName = "봉오대로", maneuver = "", distToNextM = -1.0, travelMode = "driving",
            sttText = "제한속도 50km/h 제보 · 봉오대로",
            command = "speed_limit", applied = true, note = "phone_button speed_limit",
            appVersion = "0.72",
            source = PhoneReportFeedback.SOURCE, reportType = "speed_limit",
            headingDeg = 123.0, direction = "남동"
        )
        val o = JSONObject(VoiceFeedbackPolicy.buildJson(meta, hasAudio = false))
        assertEquals("phone_button", o.getString("source"))
        assertEquals("speed_limit", o.getString("reportType"))
        assertEquals(123.0, o.getDouble("headingDeg"), 0.001)
        assertEquals("남동", o.getString("direction"))
        assertEquals(37.53057, o.getDouble("lat"), 0.00001)
        assertEquals(126.72868, o.getDouble("lng"), 0.00001)
        assertEquals(50, o.getInt("speedLimitKmh"))
        assertEquals("봉오대로", o.getString("roadName"))
        assertEquals("제한속도 50km/h 제보 · 봉오대로", o.getString("sttText"))
        assertFalse(o.getBoolean("hasAudio"))
        // 기존 음성 제보는 기본 source=voice (회귀 없음)
        val voiceJson = JSONObject(VoiceFeedbackPolicy.buildJson(VoiceFeedbackMeta(epochMs = 1L, appVersion = "0.72"), false))
        assertEquals("voice", voiceJson.getString("source"))
    }

    @Test
    fun `V072_LIMITBTN01 PhoneReportFeedback 은 음성 제보와 같은 로컬 큐에 적재하고 업로드를 예약한다`() {
        assertTrue(feedback.contains("const val SOURCE = \"phone_button\""))
        assertTrue(feedback.contains("object PhoneReportFeedback"))
        val q = feedback.substringAfter("object PhoneReportFeedback").substringBefore("/** ⚙️ 설정에 저장하는 피드백 저장소")
        assertTrue(q.contains("hasAudio = false"))
        assertTrue(q.contains("VoiceFeedbackPolicy.fileNameOf(epoch, \"json\")"))
        assertTrue(q.contains("VoiceFeedbackPolicy.pruneLocal(dir)"))
        assertTrue(q.contains("FeedbackUploadScheduler.enqueue(context)"))
        // 업로더의 비공개 저장소 검사(공개 저장소 금지)는 그대로 유지
        assertTrue(feedback.contains("optBoolean(\"private\", false)"))
        assertTrue(worker.contains("uploadPendingBatch(repo, token)"))
        // 토큰 하드코딩 0
        assertFalse(feedback.contains("ghp_"))
    }

    @Test
    fun `V072_LIMITBTN01 폰 제보 버튼 두 곳(제한속도·이동식 카메라) 모두 피드백 큐에 적재한다`() {
        assertTrue(service.contains("private fun queuePhoneReportFeedback("))
        assertTrue(service.contains("source: String = PhoneReportFeedback.SOURCE"))
        assertTrue(service.contains("PhoneReportFeedback.queueAsync(applicationContext, meta, feedbackLogTail())"))
        val spd = service.substringAfter("fun reportSpeedLimitHere(limitKmh: Int): Boolean {").substringBefore("private fun effectiveTmapCategory(")
        assertTrue(spd.contains("queuePhoneReportFeedback("))
        assertTrue(spd.contains("reportType = \"speed_limit\""))
        val cam = service.substringAfter("fun reportMobileCameraHere(limitKmh: Int = -1): Boolean {").substringBefore("private fun reportMobileCameraAtCurrent()")
        assertTrue(cam.contains("queuePhoneReportFeedback("))
        assertTrue(cam.contains("reportType = \"mobile_camera\""))
        // 위치·도로·속도·제한속도·방위를 meta 에 담는다
        assertTrue(service.contains("headingDeg = if (heading >= 0f) heading.toDouble() else -1.0"))
        assertTrue(service.contains("direction = direction"))
        // 서비스 미바인드 폴백 제보도 같은 큐로
        assertTrue(main.contains("private fun queuePhoneReportFeedbackLocal("))
        assertTrue(main.contains("queuePhoneReportFeedbackLocal(\"speed_limit\""))
        assertTrue(main.contains("queuePhoneReportFeedbackLocal(\"mobile_camera\""))
        assertTrue(main.contains("PhoneReportFeedback.queueAsync(applicationContext, meta)"))
    }

    // ── 2. 버튼 누름 확인 ────────────────────────────────────────────────
    @Test
    fun `V072_REPORTUI01 모든 제보 버튼은 누르는 즉시 햅틱과 버튼 색·문구 확인을 보여 준다`() {
        // 공용 헬퍼
        assertTrue(main.contains("private fun haptic(view: View?)"))
        assertTrue(main.contains("performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)"))
        assertTrue(main.contains("private fun flashReportButton(button: Button?, ok: Boolean, text: String, durationMs: Long = 1800L)"))
        assertTrue(main.contains("ReportButtonStyle"))
        assertTrue(main.contains("button.backgroundTintList = android.content.res.ColorStateList.valueOf("))
        assertTrue(main.contains("button.postDelayed(restore, durationMs)"))
        // 결과 콜백에서 버튼 확인 문구
        assertTrue(main.contains("flashReportButton(pendingSpeedReportButton, ok, if (ok) \"제보됨 ✓\" else \"제보 실패\", 1800L)"))
        assertTrue(main.contains("flashReportButton(pendingCameraReportButton, ok, if (ok) \"제보됨 ✓\" else \"제보 실패\", 1800L)"))
        // 여섯 버튼 모두 햅틱/누름 확인과 연결
        assertTrue(main.contains("btnOverlayReportCamera.setOnClickListener { v ->"))
        assertTrue(main.contains("btnOverlayReportSpeedLimit.setOnClickListener { v ->"))
        assertTrue(main.contains("btnOverlayVoiceReport.setOnClickListener { v -> startVoiceFieldReportFromUi(v as? Button) }"))
        assertTrue(main.contains("btnReportCamera.setOnClickListener { v ->"))
        assertTrue(main.contains("btnReportSpeedLimit.setOnClickListener { v ->"))
        assertTrue(main.contains("flashReportButton(btn, true, \"🎤 듣는 중…\", 2200L)"))
        // 서비스 실패 시 버튼에 실패 표시 + 토스트
        assertTrue(main.contains("flashReportButton(pendingCameraReportButton, false, \"제보 실패\", 1800L)"))
        assertTrue(main.contains("flashReportButton(pendingSpeedReportButton, false, \"위치 없음\", 1800L)"))
        // 기존 저장·영구 반영 경로 유지
        assertTrue(main.contains("live.reportSpeedLimitHere(kmh)"))
        assertTrue(main.contains("live.reportMobileCameraHere(selectedLimit)"))
        assertTrue(main.contains("Toast.makeText(this@MainActivity, text, Toast.LENGTH_SHORT).show()"))
        assertTrue(service.contains("speedLimitOverrideStore.add(lat, lng, limitKmh, roadName = road, cameraKey = camKey)"))
    }
}
