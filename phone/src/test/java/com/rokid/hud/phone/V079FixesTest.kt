package com.rokid.hud.phone

import com.rokid.hud.shared.guide.CameraPassClearPolicy
import com.rokid.hud.shared.guide.JunctionAutoZoomPolicy
import com.rokid.hud.shared.guide.SpeedAlertCameraPolicy
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.79 phone 회귀 테스트 —
 *  CAMERA-PASS-CLEAR-01 · SPEED-DIAG-LIMIT10-RANGE-01 · ARRIVAL-IMMEDIATE-EXIT-01 ·
 *  SNAPSHOT-DEDUPE-01 · JUNCTION-AUTO-ZOOM-01.
 */
class V079FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val snap by lazy { repoFile("$phoneSrc/LocalStateSnapshotPolicy.kt").readText() }
    private val dzoom by lazy { repoFile("$phoneSrc/DynamicZoomPolicy.kt").readText() }

    // ── 1. CAMERA-PASS-CLEAR-01 ─────────────────────────────────────────────

    @Test
    fun `V079_1 카메라 통과 즉시 표지·과속 상태·경고음을 모두 비운다`() {
        // 통과 판정은 CameraPassClearPolicy (부호 반전 ≤0 · 거리 반전 +1.5m)
        assertTrue(svc.contains("CameraPassClearPolicy.passedByDistance(prevD, d)"))
        assertTrue(svc.contains("CameraPassClearPolicy.passedBySign(prevFwd, fwdNow)"))
        assertTrue(svc.contains("val passedByDistance = prevAhead && !mobileSelfReport"))
        assertTrue(svc.contains("val passedBySign = prevAhead && !mobileSelfReport"))
        // 통과 블록 안에서 즉시 clearCameraAlertNow() — 표지·아이콘·거리/과속 문구·경고음·TTS 제거
        val passBlock = svc.substringAfter("if (passedByDistance || passedBySign) {").substringBefore("continue")
        assertTrue(passBlock.contains("clearCameraAlertNow()"))
        // 헬퍼: 전방 카메라 상태를 모두 -1/false 로 비우고 차임 정지·과속 게이트 리셋
        val helper = svc.substringAfter("private fun clearCameraAlertNow() {").substringBefore("    }")
        for (must in listOf(
            "cameraDistM = -1", "cameraLimitKmh = -1", "cameraAheadLimitKmh = -1",
            "cameraZoneSpeeding = false", "cameraAheadActive = false", "cameraAheadDistM = -1.0",
            "speedAlertChime.stopNow()", "speedAlertGate.reset()"
        )) assertTrue("clearCameraAlertNow 누락: $must", helper.contains(must))
        // 전방 카메라가 없을 때도 같은 헬퍼로 비운다
        val noBest = svc.substringAfter("if (best == null) {").substringBefore("return")
        assertTrue(noBest.contains("clearCameraAlertNow()"))
        // 정책: 5분 유지·완전 비움 검증
        assertTrue(CameraPassClearPolicy.isDisplayCleared(false, -1, false, -1))
        assertFalse(CameraPassClearPolicy.isDisplayCleared(true, 120, true, 60))
    }

    // ── 2. SPEED-DIAG-LIMIT10-RANGE-01 ─────────────────────────────────────

    @Test
    fun `V079_2 원거리 785m chime 과 limitKmh 10 오탐을 두 곳에서 막는다`() {
        // ① 카메라존 과속도 300m 안 카메라일 때만
        val speedingLine = svc.substringAfter("val speeding = best.hasSpeedEnforcement && zoneLimit > 0")
            .substringBefore("cameraZoneSpeeding = speeding")
        assertTrue(speedingLine.contains("SpeedAlertCameraPolicy.cameraInAlertRange(true, bestDist)"))
        assertTrue(svc.contains("SpeedAlertCameraPolicy.guardLowSpeedLimit(\n            limit, cameraAhead = true, cameraDistM = bestDist, cameraLimitKmh = cameraAheadLimitKmh"))
        // ② 상태 빌더 두 곳 모두: 도로 제한(10km/h)을 전방 카메라 본선 제한(≥30)으로 보정
        assertEquals(2, Regex("SpeedAlertCameraPolicy\\.guardLowSpeedLimit\\(\\n\\s+speedLimit, cameraAheadActive, cameraAheadDistM, cameraAheadLimitKmh").findAll(svc).count())
        // shouldWarn 에도 카메라 범위 게이트가 들어간다
        assertTrue(svc.contains("SpeedAlertCameraPolicy.shouldWarn("))
        assertFalse(SpeedAlertCameraPolicy.shouldWarn(false, true, true, 785.0))
        assertEquals(60, SpeedAlertCameraPolicy.guardLowSpeedLimit(10, true, 122.0, 60))
        // 진단: 화면 거리·제한 표시는 그대로 두고 소리 판정만 막는다(기존 정책 유지)
        assertTrue(svc.contains("SpeedAlertCameraPolicy.silentReason("))
    }

    // ── 3. ARRIVAL-IMMEDIATE-EXIT-01 ────────────────────────────────────────

    @Test
    fun `V079_3 목적지 도착 확정 즉시 안내 종료·안경·폰 종료를 실행하고 업로드를 먼저 예약한다`() {
        val arrived = svc.substringAfter("override fun onArrived() {").substringBefore("override fun onRerouting()")
        assertTrue(arrived.contains("executeArrivalImmediateExit(navSession)"))
        // 도착화면 유지 대기(4초/30초) · 카운트다운 없이 즉시
        assertFalse(arrived.contains("arrivalKeepMs"))
        assertFalse(arrived.contains("postDelayed"))
        assertFalse(arrived.contains("scheduleEndAutoExit(\"arrival\""))

        val fn = svc.substringAfter("private fun executeArrivalImmediateExit(session: Int) {").substringBefore("    private fun bearingDeg")
        // ① 종료 직전 WorkManager 비동기 업로드 예약이 먼저
        val uploadAt = fn.indexOf("scheduleFeedbackUploadOnExit()")
        val autoExitAt = fn.indexOf("autoExitNowFlag = true")
        assertTrue("업로드 예약이 autoExitNow 보다 먼저", uploadAt in 1 until autoExitAt)
        // ② 안경 즉시 종료 신호
        assertTrue(fn.contains("autoExitNowFlag = true"))
        assertTrue(fn.contains("broadcastState(force = true)"))
        // ③ 서비스 정리 + 폰 앱 종료
        assertTrue(fn.contains("disconnectAndStop()"))
        assertTrue(fn.contains("uiCallback?.onAutoExitFinished()"))
        // 자동 종료 설정 OFF 면 안내만 조용히 종료
        assertTrue(fn.contains("if (!autoExitSettingOn()) {"))
        assertTrue(fn.contains("stopNavigation(announce = false)"))
        // 폰 앱 즉시 종료 (finishAndRemoveTask/폰 앱 종료 콜백)
        val finish = main.substringAfter("override fun onAutoExitFinished() {").substringBefore("/** 음성")
        assertTrue(finish.contains("finishAndRemoveTask()"))
        // 안경 종료: autoExitNow → finishFromAutoExit (유지)
        val glasses = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(glasses.contains("newState.autoExitNow"))
        assertTrue(glasses.contains("private fun finishFromAutoExit()"))
    }

    // ── 4. SNAPSHOT-DEDUPE-01 ───────────────────────────────────────────────

    @Test
    fun `V079_4 같은 세션-같은 내용 스냅샷은 1회만 적재한다`() {
        // 순수 정책: 내용 지문·dedupe 키
        val overrides = listOf(SpeedLimitOverride(37.5, 127.0, 60, 150.0, "봉오대로", "", 1_700_000_000_000))
        val alerts = listOf(RoadAlert(id = "a1", kind = "fixed_camera", text = "고정 단속 카메라", lat = 37.51, lng = 127.01, radiusM = 150.0, createdAtMs = 1_700_000_000_001))
        val fp1 = LocalStateSnapshotPolicy.fingerprint(overrides, alerts, emptyList(), emptyList(), emptyList())
        val fp2 = LocalStateSnapshotPolicy.fingerprint(overrides, alerts, emptyList(), emptyList(), emptyList())
        val fp3 = LocalStateSnapshotPolicy.fingerprint(overrides, emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals("같은 내용은 같은 해시", fp1, fp2)
        assertNotEquals("다른 내용은 다른 해시", fp1, fp3)
        assertTrue(fp1.length == 64)
        assertEquals("7:abc", LocalStateSnapshotPolicy.dedupeKey(7, "abc"))
        assertNotEquals(
            LocalStateSnapshotPolicy.dedupeKey(7, fp1),
            LocalStateSnapshotPolicy.dedupeKey(8, fp1)
        )
        // writeNow 는 dedupe 키가 같으면 파일을 쓰지 않는다
        assertTrue(snap.contains("DEDUPE_PREFS"))
        assertTrue(snap.contains("if (prefs.getString(KEY_LAST_DEDUPE, null) == key) return null"))
        assertTrue(snap.contains("prefs.edit().putString(KEY_LAST_DEDUPE, key).apply()"))
        assertTrue(snap.contains("fun resetDedupe(context: Context)"))
        // 서비스: 세션 ID 를 넘기고, 새 안내 시작 시 dedupe 기록 초기화
        assertTrue(svc.contains("LocalStateSnapshotPolicy.writeNow(applicationContext, BuildConfig.VERSION_NAME, navSession)"))
        assertEquals(2, Regex("LocalStateSnapshotPolicy\\.resetDedupe\\(applicationContext\\)").findAll(svc).count())
        // 종료 경로 중복 호출 제거: scheduleEndAutoExit 안의 scheduleFeedbackUploadOnExit 는 1회
        val sched = svc.substringAfter("private fun scheduleEndAutoExit(reason: String, graceMs: Long) {").substringBefore("    }\n")
        assertEquals(1, Regex("scheduleFeedbackUploadOnExit\\(\\)").findAll(sched).count())
    }

    // ── 5. JUNCTION-AUTO-ZOOM-01 ────────────────────────────────────────────

    @Test
    fun `V079_5 좌우회전 교차로 진입 시 안경-폰 지도가 자동 확대되고 통과 후 복귀한다`() {
        // 두 State 빌더 모두 junctionZoom 을 싣는다
        assertEquals(2, Regex("val junctionZoomNow = if \\(driving\\) com\\.rokid\\.hud\\.shared\\.guide\\.JunctionAutoZoomPolicy\\.zoomLevel\\(").findAll(svc).count())
        assertEquals(2, Regex("junctionZoom = junctionZoomNow").findAll(svc).count())
        assertTrue(svc.contains("JunctionAutoZoomPolicy.zoomLevel(\n            distToNext, rawManeuver, nav?.currentInstruction.orEmpty(), speedKmh"))
        assertTrue(svc.contains("fun junctionZoomLevel(): Float"))
        // 폰 지도 목표 줌에 교차로 확대 반영
        assertTrue(main.contains("DynamicZoomPolicy.phoneTargetZoom(walking, service?.dynamicZoomBoost() ?: 0f, service?.junctionZoomLevel() ?: 0f, service?.speedZoomFactor() ?: 1f)"))
        assertTrue(dzoom.contains("PHONE_JUNCTION_GAIN"))
        assertTrue(dzoom.contains("PHONE_JUNCTION_ZOOM_MAX"))
        assertEquals(minOf(16.5 + DynamicZoomPolicy.PHONE_ZOOM_GAIN + DynamicZoomPolicy.PHONE_JUNCTION_GAIN, DynamicZoomPolicy.PHONE_JUNCTION_ZOOM_MAX),
            DynamicZoomPolicy.phoneTargetZoom(false, 1f, 1f), 0.001)
        assertTrue(DynamicZoomPolicy.phoneTargetZoom(false, 1f, 0f) > DynamicZoomPolicy.phoneTargetZoom(false, 1f) - 0.01)
        assertTrue(DynamicZoomPolicy.phoneTargetZoom(false, 1f, 1f) > DynamicZoomPolicy.phoneTargetZoom(false, 1f, 0f))
        // 교차로 확대는 주행에서만 — 도보는 그대로
        assertEquals(PhoneNavMapPolicy.WALK_ZOOM, DynamicZoomPolicy.phoneTargetZoom(true, 1f, 1f), 0.001)
        // 통과 후(직진 스텝) → 0 (원래 축척 복귀)
        assertEquals(0f, JunctionAutoZoomPolicy.zoomLevel(20.0, "straight", "직진", 40f), 0.001f)
        assertTrue(JunctionAutoZoomPolicy.zoomLevel(80.0, "left", "좌회전", 40f) > 0.5f)

        // 프로토콜: junctionZoom(0..1) 왕복
        val msg = StateMessage(37.5, 127.0, 0f, 0f, 5f, junctionZoom = 0.6f)
        val parsed = ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as com.rokid.hud.shared.protocol.ParsedMessage.State
        assertEquals(0.6f, parsed.msg.junctionZoom, 0.001f)
        val zero = ProtocolCodec.decode(ProtocolCodec.encodeState(StateMessage(37.5, 127.0, 0f, 0f, 5f))) as com.rokid.hud.shared.protocol.ParsedMessage.State
        assertEquals(0f, zero.msg.junctionZoom, 0.001f)
    }
}
