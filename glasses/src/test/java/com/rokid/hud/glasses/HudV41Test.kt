package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v4.1 **안경 HUD — AR 5중 셰브론 · 노면 위치 낮춤(y 285~415) · 스르륵 더 느린 속도 ·
 * 교차로 직진/좌회전/우회전 AR · 교차로 통과 후 차선폭/중심 보정 반영** 정책 테스트.
 */
class HudV41Test {

    @Test
    fun `AR 셰브론은 5개이고 도보 275~405 · 차량 285~415 로 낮아져 3분할과 겹침 0이다`() {
        assertEquals(5, HudRenderPolicy.AR_CHEVRON_COUNT)
        val w = 480f
        val h = 640f
        val walk = HudRenderPolicy.walkArRect(w, h)
        assertEquals(275f, walk[1], 0.01f)
        assertEquals(405f, walk[3], 0.01f)
        val drive = HudRenderPolicy.driveArRect(w, h)
        assertEquals(285f, drive[1], 0.01f)
        assertEquals(415f, drive[3], 0.01f)
        assertTrue("도보 AR 겹침 0", HudRenderPolicy.walkArClearOfTriple(w, h))
        assertTrue("차량 AR 겹침 0", HudRenderPolicy.driveArClearOfTriple(w, h))
        assertTrue(drive[3] < HudRenderPolicy.tripleBandTop(h))
        // v4.0(y 180~330)보다 아래로 내려왔고 하단 3분할 경계(426.7) 위에 머문다
        assertTrue(drive[1] > 180f && drive[3] > 330f && drive[3] < 420f + 10f)
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val wr = HudRenderPolicy.walkArRect(sw, sh)
            val dr = HudRenderPolicy.driveArRect(sw, sh)
            assertTrue("${sw}x$sh 도보 화면 안", wr[0] >= 0f && wr[2] <= sw && wr[1] >= 0f && wr[3] <= sh)
            assertTrue("${sw}x$sh 차량 화면 안", dr[0] >= 0f && dr[2] <= sw && dr[1] >= 0f && dr[3] <= sh)
            assertTrue("${sw}x$sh 도보 겹침 0", HudRenderPolicy.walkArClearOfTriple(sw, sh))
            assertTrue("${sw}x$sh 차량 겹침 0", HudRenderPolicy.driveArClearOfTriple(sw, sh))
        }
    }

    @Test
    fun `차량 AR 폭은 실제 차선폭에 맞게 좁고 차선폭 비율 보정이 반영된다`() {
        val r = HudRenderPolicy.driveArRect(480f, 640f)
        val width = r[2] - r[0]
        assertEquals(480f * HudRenderPolicy.DRIVE_AR_WIDTH_FRAC, width, 0.01f)
        assertTrue("좁아진 차선폭 ($width px)", width <= 220f && width < 480f * 0.45f)

        val hwNear = HudRenderPolicy.arChevronHalfWidth(width, 0f)
        assertEquals(hwNear * 1.25f, HudRenderPolicy.driveArHalfWidth(width, 0f, 1.25f), 0.01f)
        assertEquals(hwNear * 0.75f, HudRenderPolicy.driveArHalfWidth(width, 0f, 0.75f), 0.01f)
        // 원근: 멀수록 좁아진다
        assertTrue(HudRenderPolicy.driveArHalfWidth(width, 1f, 1f) < HudRenderPolicy.driveArHalfWidth(width, 0f, 1f))

        // 허용 범위 밖·이상한 값은 1.0 폴백, 0.75~1.25 로 제한
        assertEquals(1f, HudRenderPolicy.sanitizeLaneWidthScale(null), 1e-6f)
        assertEquals(1f, HudRenderPolicy.sanitizeLaneWidthScale(Float.NaN), 1e-6f)
        assertEquals(1f, HudRenderPolicy.sanitizeLaneWidthScale(0f), 1e-6f)
        assertEquals(0.75f, HudRenderPolicy.sanitizeLaneWidthScale(0.2f), 1e-6f)
        assertEquals(1.25f, HudRenderPolicy.sanitizeLaneWidthScale(3.0f), 1e-6f)
        assertEquals(1.0f, HudRenderPolicy.sanitizeLaneWidthScale(1.0f), 1e-6f)
    }

    @Test
    fun `차로 중심 오프셋이 AR 수평 위치를 좌우로 옮긴다`() {
        val rw = 192f
        assertEquals(0f, HudRenderPolicy.driveArCenterShiftX(rw, 0f), 1e-4f)
        assertEquals(rw * HudRenderPolicy.DRIVE_AR_OFFSET_FRAC, HudRenderPolicy.driveArCenterShiftX(rw, 1f), 1e-4f)
        assertEquals(-rw * HudRenderPolicy.DRIVE_AR_OFFSET_FRAC, HudRenderPolicy.driveArCenterShiftX(rw, -1f), 1e-4f)
        // 범위 밖·이상한 값은 -1..1 / 0 으로 정리
        assertEquals(HudRenderPolicy.driveArCenterShiftX(rw, 1f), HudRenderPolicy.driveArCenterShiftX(rw, 9f), 1e-4f)
        assertEquals(0f, HudRenderPolicy.driveArCenterShiftX(rw, Float.NaN), 1e-4f)
        assertEquals(0f, HudRenderPolicy.sanitizeLaneCenterOffset(null), 1e-6f)
        assertEquals(0f, HudRenderPolicy.sanitizeLaneCenterOffset(Float.NaN), 1e-6f)
        assertEquals(-1f, HudRenderPolicy.sanitizeLaneCenterOffset(-5f), 1e-6f)
    }

    @Test
    fun `교차로 직진은 straight, 좌회전은 turn_left, 우회전은 turn_right 로 정규화된다`() {
        assertEquals(HudRenderPolicy.DriveArMode.STRAIGHT, HudRenderPolicy.normalizeDriveArMode("straight", 0))
        assertEquals(HudRenderPolicy.DriveArMode.TURN_LEFT, HudRenderPolicy.normalizeDriveArMode("turn_left", -1))
        assertEquals(HudRenderPolicy.DriveArMode.TURN_RIGHT, HudRenderPolicy.normalizeDriveArMode("turn_right", 1))
        assertEquals(HudRenderPolicy.DriveArMode.TURN_LEFT, HudRenderPolicy.normalizeDriveArMode("left", -1))
        assertEquals(HudRenderPolicy.DriveArMode.TURN_RIGHT, HudRenderPolicy.normalizeDriveArMode("right", 1))
        // 차선변경 유도(lane_left/lane_right)는 그대로 유지
        assertEquals(HudRenderPolicy.DriveArMode.LANE_LEFT, HudRenderPolicy.normalizeDriveArMode("lane_left", -1))
        assertEquals(HudRenderPolicy.DriveArMode.LANE_RIGHT, HudRenderPolicy.normalizeDriveArMode("lane_right", 1))

        assertTrue(HudRenderPolicy.driveArIsTurn(HudRenderPolicy.DriveArMode.TURN_LEFT))
        assertTrue(HudRenderPolicy.driveArIsTurn(HudRenderPolicy.DriveArMode.TURN_RIGHT))
        assertFalse(HudRenderPolicy.driveArIsTurn(HudRenderPolicy.DriveArMode.STRAIGHT))
        assertFalse(HudRenderPolicy.driveArIsTurn(HudRenderPolicy.DriveArMode.LANE_LEFT))
        assertTrue(HudRenderPolicy.driveArIsLaneChange(HudRenderPolicy.DriveArMode.LANE_LEFT))
        assertFalse(HudRenderPolicy.driveArIsLaneChange(HudRenderPolicy.DriveArMode.TURN_LEFT))
        // 회전 방향 부호
        assertEquals(-1, HudRenderPolicy.driveArLaneDir(HudRenderPolicy.DriveArMode.TURN_LEFT))
        assertEquals(1, HudRenderPolicy.driveArLaneDir(HudRenderPolicy.DriveArMode.TURN_RIGHT))
        // 회전 모드는 슬라이드·기울기 없이 셰브론 곡선으로 휜다
        assertEquals(0f, HudRenderPolicy.driveArSlideFrac(HudRenderPolicy.DriveArMode.TURN_LEFT), 1e-6f)
        assertEquals(0f, HudRenderPolicy.driveArTiltDeg(HudRenderPolicy.DriveArMode.TURN_RIGHT), 1e-6f)
    }

    @Test
    fun `교차로 회전 셰브론 목표 휘어짐 각도는 방향대로 ±15~60도이고 기본 ±38도다`() {
        assertEquals(-38f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.TURN_LEFT, 0f), 1e-4f)
        assertEquals(38f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.TURN_RIGHT, 0f), 1e-4f)
        assertEquals(25f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.TURN_RIGHT, 25f), 1e-4f)
        assertEquals(-25f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.TURN_LEFT, -25f), 1e-4f)
        assertEquals(-60f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.TURN_LEFT, -120f), 1e-4f)
        assertEquals(60f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.TURN_RIGHT, 120f), 1e-4f)
        assertEquals(0f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.STRAIGHT, 30f), 1e-4f)
        assertEquals(-38f, HudRenderPolicy.driveArTurnYawDeg(HudRenderPolicy.DriveArMode.TURN_LEFT, Float.NaN), 1e-4f)
    }

    @Test
    fun `v4_3 속도 상수 - 펄스 3_0초, 보간 τ 450ms, 슬라이드 480ms`() {
        assertEquals(3000L, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS)
        assertEquals(3000L, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS)
        assertEquals(450f, HudRenderPolicy.AR_SMOOTH_TAU_MS, 0.01f)
        assertEquals(480f, HudRenderPolicy.AR_SLIDE_TAU_MS, 0.01f)
        assertEquals(450f, ArMotionSmoother.DEFAULT_TAU_MS, 0.01f)
        assertTrue(ArMotionSmoother.alpha(16f, HudRenderPolicy.AR_SMOOTH_TAU_MS) in 0.03f..0.04f)
    }

    @Test
    fun `HudState 와 BluetoothClient 가 v4_1 차선 보정 필드를 기본값으로 갖고 복사한다`() {
        val s = HudState()
        assertEquals(1f, s.laneWidthScale, 1e-6f)
        assertEquals(0f, s.laneCenterOffset, 1e-6f)
        val with = s.copy(laneWidthScale = 1.12f, laneCenterOffset = 0.3f)
        assertEquals(1.12f, with.laneWidthScale, 1e-6f)
        assertEquals(0.3f, with.laneCenterOffset, 1e-6f)

        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("laneWidthScale = parsed.msg.laneWidthScale"))
        assertTrue(bt.contains("laneCenterOffset = parsed.msg.laneCenterOffset"))
        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val laneWidthScale: Float = 1f"))
        assertTrue(state.contains("val laneCenterOffset: Float = 0f"))
    }

    @Test
    fun `HudView 가 5중 셰브론 - 낮아진 위치 - 회전 곡선 - 차선폭 보정을 배선한다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("HudRenderPolicy.driveArHalfWidth(rwScaled, t, laneWidthScale)"))
        assertTrue(view.contains("HudRenderPolicy.driveArCenterShiftX(rw, laneCenterOffset)"))
        assertTrue(view.contains("HudRenderPolicy.driveArIsTurn(mode)"))
        assertTrue(view.contains("HudRenderPolicy.driveArTurnYawDeg(mode, state.driveArRelativeBearing)"))
        // v4.2: 교차로 회전은 가로 연속 셰브론(<<<<< / >>>>>)으로 그리고 회전각 평활값으로 살짝 기울인다
        assertTrue(view.contains("canvas.rotate(yaw * 0.12f)"))
        assertTrue(view.contains("HudRenderPolicy.sanitizeLaneWidthScale(state.laneWidthScale)"))
        assertTrue(view.contains("HudRenderPolicy.sanitizeLaneCenterOffset(state.laneCenterOffset)"))
        assertTrue(view.contains("val levels = HudRenderPolicy.AR_CHEVRON_COUNT"))

        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("const val AR_CHEVRON_COUNT = 5"))
        assertTrue(policy.contains("const val AR_WALK_PULSE_PERIOD_MS = 3000L"))
        assertTrue(policy.contains("const val AR_DRIVE_PULSE_PERIOD_MS = 3000L"))
        assertTrue(policy.contains("const val AR_SMOOTH_TAU_MS = 450f"))
        assertTrue(policy.contains("const val AR_SLIDE_TAU_MS = 480f"))
        assertTrue(policy.contains("const val WALK_AR_TOP_FRAC = 275f / 640f"))
        assertTrue(policy.contains("const val WALK_AR_BOTTOM_FRAC = 405f / 640f"))
        assertTrue(policy.contains("const val DRIVE_AR_TOP_FRAC = 285f / 640f"))
        assertTrue(policy.contains("const val DRIVE_AR_BOTTOM_FRAC = 415f / 640f"))
        assertTrue(policy.contains("fun driveArHalfWidth("))
        assertTrue(policy.contains("fun driveArCenterShiftX("))
        assertTrue(policy.contains("fun driveArIsTurn("))
        assertTrue(policy.contains("fun driveArTurnYawDeg("))
        assertTrue(policy.contains("fun sanitizeLaneWidthScale("))
        assertTrue(policy.contains("fun sanitizeLaneCenterOffset("))
        assertTrue(policy.contains("TURN_LEFT, TURN_RIGHT"))
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }
}
