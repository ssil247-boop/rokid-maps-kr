package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v4.0 **안경 HUD — 스무스 AR · 차량 중앙 AR 안내(직진/차선변경) · 코너 카메라 보조 AR** 정책 테스트.
 */
class HudV40Test {

    @Test
    fun `HudState 는 v4_0 새 필드의 기본값을 갖는다`() {
        val s = HudState()
        assertTrue("차량 중앙 AR 스위치 기본 ON", s.driveArArrow)
        assertFalse(s.driveArActive)
        assertEquals("", s.driveArMode)
        assertEquals(0, s.driveArLaneDir)
        assertEquals(0f, s.driveArRelativeBearing, 1e-6f)
        assertEquals(0f, s.cameraAssistOffsetDeg, 1e-6f)
        // v3.9 필드는 그대로 유지
        assertTrue(s.walkArArrow)
        assertFalse(s.walkArActive)

        val with = s.copy(
            driveArActive = true, driveArMode = "lane_left", driveArLaneDir = -1,
            driveArRelativeBearing = -12f, cameraAssistOffsetDeg = 5.5f
        )
        assertTrue(with.driveArActive)
        assertEquals("lane_left", with.driveArMode)
        assertEquals(-1, with.driveArLaneDir)
    }

    @Test
    fun `차량 중앙 AR 은 차량 안내 중 · 스위치 ON · 주차장 건물 내 아님 · 도착 아님일 때만 보인다`() {
        assertTrue(HudRenderPolicy.driveArVisible(driving = true, switchOn = true, indoorParking = false, active = true))
        // 스위치 OFF → 미표시
        assertFalse(HudRenderPolicy.driveArVisible(driving = true, switchOn = false, indoorParking = false, active = true))
        // 도보·대중교통 승차(차량 아님) → 미표시
        assertFalse(HudRenderPolicy.driveArVisible(driving = false, switchOn = true, indoorParking = false, active = true))
        // 주차장·건물 내 차단 → 미표시
        assertFalse(HudRenderPolicy.driveArVisible(driving = true, switchOn = true, indoorParking = true, active = true))
        // 서비스가 활성으로 보내지 않으면 → 미표시
        assertFalse(HudRenderPolicy.driveArVisible(driving = true, switchOn = true, indoorParking = false, active = false))
        // 도착 화면 → 미표시
        assertFalse(HudRenderPolicy.driveArVisible(driving = true, switchOn = true, indoorParking = false, active = true, arrived = true))
    }

    @Test
    fun `v4_1 차량 중앙 AR 은 노면 높이 y 285에서 415 이고 하단 3분할과 겹치지 않는다`() {
        val w = 480f
        val h = 640f
        val r = HudRenderPolicy.driveArRect(w, h)
        assertEquals(285f, r[1], 0.01f)
        assertEquals(415f, r[3], 0.01f)
        assertEquals(w / 2f, (r[0] + r[2]) / 2f, 0.01f)
        assertTrue(HudRenderPolicy.driveArClearOfTriple(w, h))
        assertTrue(r[3] < HudRenderPolicy.tripleBandTop(h))
        // 가로 화면에서도 겹치지 않고 화면 안에 든다
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val rr = HudRenderPolicy.driveArRect(sw, sh)
            assertTrue("${sw}x$sh", rr[0] >= 0f && rr[2] <= sw && rr[1] >= 0f && rr[3] <= sh)
            assertTrue("${sw}x$sh 겹침 0", HudRenderPolicy.driveArClearOfTriple(sw, sh))
            assertTrue(HudRenderPolicy.driveArRect(sw, sh)[3] < HudRenderPolicy.tripleBandTop(sh))
        }
        // v4.1: 도보 AR 은 더 낮은 발앞 보도 밴드(y 275~405)를 쓴다
        val w2 = HudRenderPolicy.walkArRect(w, h)
        assertEquals(275f, w2[1], 0.01f)
        assertEquals(405f, w2[3], 0.01f)
    }

    @Test
    fun `차량 AR 모드 문자열과 차선변경 방향을 정규화한다`() {
        assertEquals(HudRenderPolicy.DriveArMode.STRAIGHT, HudRenderPolicy.normalizeDriveArMode("straight", 0))
        assertEquals(HudRenderPolicy.DriveArMode.LANE_LEFT, HudRenderPolicy.normalizeDriveArMode("lane_left", -1))
        assertEquals(HudRenderPolicy.DriveArMode.LANE_RIGHT, HudRenderPolicy.normalizeDriveArMode("lane_right", 1))
        assertEquals(HudRenderPolicy.DriveArMode.OFF, HudRenderPolicy.normalizeDriveArMode("off", 0))
        // 모드가 비어 있어도 방향이 있으면 차선변경으로 본다
        assertEquals(HudRenderPolicy.DriveArMode.LANE_LEFT, HudRenderPolicy.normalizeDriveArMode("", -1))
        assertEquals(HudRenderPolicy.DriveArMode.LANE_RIGHT, HudRenderPolicy.normalizeDriveArMode("", 1))
        assertEquals(HudRenderPolicy.DriveArMode.STRAIGHT, HudRenderPolicy.normalizeDriveArMode("", 0))
        // lane_change + 방향
        assertEquals(HudRenderPolicy.DriveArMode.LANE_LEFT, HudRenderPolicy.normalizeDriveArMode("lane_change", -1))
        assertEquals(HudRenderPolicy.DriveArMode.LANE_RIGHT, HudRenderPolicy.normalizeDriveArMode("lane_change", 1))
        // 모르는 값은 직진
        assertEquals(HudRenderPolicy.DriveArMode.STRAIGHT, HudRenderPolicy.normalizeDriveArMode("???", 0))
    }

    @Test
    fun `차선변경 유도 화살표는 목표 차로 방향으로 미끄러지고 기울어진다`() {
        assertEquals(-1, HudRenderPolicy.driveArLaneDir(HudRenderPolicy.DriveArMode.LANE_LEFT))
        assertEquals(1, HudRenderPolicy.driveArLaneDir(HudRenderPolicy.DriveArMode.LANE_RIGHT))
        assertEquals(0, HudRenderPolicy.driveArLaneDir(HudRenderPolicy.DriveArMode.STRAIGHT))

        assertEquals(-HudRenderPolicy.DRIVE_AR_SLIDE_FRAC, HudRenderPolicy.driveArSlideFrac(HudRenderPolicy.DriveArMode.LANE_LEFT), 1e-6f)
        assertEquals(HudRenderPolicy.DRIVE_AR_SLIDE_FRAC, HudRenderPolicy.driveArSlideFrac(HudRenderPolicy.DriveArMode.LANE_RIGHT), 1e-6f)
        assertEquals(0f, HudRenderPolicy.driveArSlideFrac(HudRenderPolicy.DriveArMode.STRAIGHT), 1e-6f)
        assertTrue("왼쪽 미끄러짐은 음수", HudRenderPolicy.driveArSlideFrac(HudRenderPolicy.DriveArMode.LANE_LEFT) < 0f)

        assertEquals(-HudRenderPolicy.DRIVE_AR_TILT_DEG, HudRenderPolicy.driveArTiltDeg(HudRenderPolicy.DriveArMode.LANE_LEFT), 1e-6f)
        assertEquals(HudRenderPolicy.DRIVE_AR_TILT_DEG, HudRenderPolicy.driveArTiltDeg(HudRenderPolicy.DriveArMode.LANE_RIGHT), 1e-6f)
        assertEquals(0f, HudRenderPolicy.driveArTiltDeg(HudRenderPolicy.DriveArMode.STRAIGHT), 1e-6f)

        assertTrue(HudRenderPolicy.driveArIsLaneChange(HudRenderPolicy.DriveArMode.LANE_LEFT))
        assertTrue(HudRenderPolicy.driveArIsLaneChange(HudRenderPolicy.DriveArMode.LANE_RIGHT))
        assertFalse(HudRenderPolicy.driveArIsLaneChange(HudRenderPolicy.DriveArMode.STRAIGHT))
        assertFalse(HudRenderPolicy.driveArIsLaneChange(HudRenderPolicy.DriveArMode.OFF))
    }

    @Test
    fun `코너 카메라 보조 보정은 ±12도로 제한된다`() {
        assertEquals(12f, HudRenderPolicy.AR_CAMERA_MAX_CORRECTION_DEG, 1e-6f)
        assertEquals(5f, HudRenderPolicy.arCameraCorrectionDeg(5f), 1e-6f)
        assertEquals(-12f, HudRenderPolicy.arCameraCorrectionDeg(-30f), 1e-6f)
        assertEquals(12f, HudRenderPolicy.arCameraCorrectionDeg(99f), 1e-6f)
        assertEquals(0f, HudRenderPolicy.arCameraCorrectionDeg(Float.NaN), 1e-6f)
    }

    @Test
    fun `원근 셰브론 기하는 흐름 위치에 따라 앞으로 갈수록 작아진다`() {
        val hh = 75f
        val hw = 120f
        val nearY = HudRenderPolicy.arChevronY(hh, 0f)
        val farY = HudRenderPolicy.arChevronY(hh, 1f)
        assertTrue("위로 흐른다 ($nearY → $farY)", farY < nearY)
        assertTrue(HudRenderPolicy.arChevronHalfWidth(hw, 1f) < HudRenderPolicy.arChevronHalfWidth(hw, 0f))
        // 범위 밖 t 는 0..1 로 제한
        assertEquals(nearY, HudRenderPolicy.arChevronY(hh, -2f), 1e-5f)
        assertEquals(farY, HudRenderPolicy.arChevronY(hh, 5f), 1e-5f)
    }

    @Test
    fun `v4_1 스무스 AR 속도 상수 - 펄스 1_9~2_0초, 보간 반감기 약 0_24초`() {
        assertTrue(HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS in 1900L..2000L)
        assertTrue(HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS in 1900L..2000L)
        assertEquals(340f, HudRenderPolicy.AR_SMOOTH_TAU_MS, 0.01f)
        assertEquals(380f, HudRenderPolicy.AR_SLIDE_TAU_MS, 0.01f)
        val a = ArMotionSmoother.alpha(16f, HudRenderPolicy.AR_SMOOTH_TAU_MS)
        assertTrue("60fps 계수 $a", a in 0.04f..0.055f)
        val half = HudRenderPolicy.AR_SMOOTH_TAU_MS * kotlin.math.ln(2.0)
        assertTrue("반감기 ${half}ms", half in 220.0..260.0)
        val slideHalf = HudRenderPolicy.AR_SLIDE_TAU_MS * kotlin.math.ln(2.0)
        assertTrue("슬라이드 반감기 ${slideHalf}ms", slideHalf in 250.0..290.0)
    }

    @Test
    fun `HudView 와 정책이 v4_0 스무스 AR - 차량 AR - 60fps 루프를 배선한다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("if (mode == MapLayoutMode.BOTTOM_TRIPLE) drawWalkArOverlay(canvas, w, h)"))
        assertTrue(view.contains("if (mode == MapLayoutMode.BOTTOM_TRIPLE) drawDriveArOverlay(canvas, w, h)"))
        assertTrue(view.contains("postInvalidateOnAnimation()"))
        // v4.2: 펄스 위상은 HudRenderPolicy.arPulsePhase(애니메이션 OFF 시 고정)를 거쳐 ArMotionSmoother.pulsePhase 로 간다
        assertTrue(view.contains("HudRenderPolicy.arPulsePhase("))
        val policyForPhase = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policyForPhase.contains("ArMotionSmoother.pulsePhase(nowMs, periodMs)"))
        assertTrue(view.contains("ArMotionSmoother.chevronFlowT("))
        assertTrue(view.contains("ArMotionSmoother.chevronAlpha("))
        assertTrue(view.contains("ArMotionSmoother.bendAmount("))
        assertTrue(view.contains("HudRenderPolicy.driveArVisible("))
        assertTrue(view.contains("HudRenderPolicy.driveArRect(w, h)"))
        assertTrue(view.contains("HudRenderPolicy.normalizeDriveArMode(state.driveArMode, state.driveArLaneDir)"))
        assertTrue(view.contains("private fun drawDriveLaneChangeArrow("))
        assertTrue(view.contains("drawDriveArOverlay"))
        assertTrue(view.contains("arGreen") || view.contains("#00FF66"))
        assertTrue("v4.0 색 #00FF66", view.contains("#00FF66"))

        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("fun driveArVisible("))
        assertTrue(policy.contains("fun driveArRect("))
        assertTrue(policy.contains("fun driveArClearOfTriple("))
        assertTrue(policy.contains("enum class DriveArMode"))

        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val driveArArrow: Boolean = true"))
        assertTrue(state.contains("val driveArActive: Boolean = false"))
        assertTrue(state.contains("val driveArMode: String = \"\""))

        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("driveArActive = parsed.msg.driveArActive"))
        assertTrue(bt.contains("driveArMode = parsed.msg.driveArMode"))
        assertTrue(bt.contains("driveArArrow = parsed.msg.driveArArrow"))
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
