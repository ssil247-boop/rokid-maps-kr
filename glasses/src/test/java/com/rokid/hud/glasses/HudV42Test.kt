package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v4.2 **안경 HUD — 도보 두꺼운 입체(이중 테두리 띠) 5중 셰브론 · 도보 목적지 원형 타겟 링+핀 ·
 * 차량 차선폭 사다리꼴 주행 레일 · 교차로 좌/우 가로 연속 셰브론(`<<<<<`/`>>>>>`)** 정책 테스트.
 */
class HudV42Test {

    @Test
    fun `도보 입체 셰브론은 가까운 쪽이 두껍고 선명하며 먼 쪽은 얇고 은은하다`() {
        val rh = 130f // 480x640 도보 AR 영역 높이(405-275)
        val nearThick = HudRenderPolicy.walkArBandThickness(rh, 0f)
        val farThick = HudRenderPolicy.walkArBandThickness(rh, 1f)
        assertEquals(rh * HudRenderPolicy.WALK_AR_BAND_NEAR_FRAC, nearThick, 0.01f)
        assertEquals(rh * HudRenderPolicy.WALK_AR_BAND_FAR_FRAC, farThick, 0.01f)
        assertTrue("가까운 쪽 띠가 더 두껍다 ($nearThick vs $farThick)", nearThick > farThick * 2f)
        // 단조 감소(원근)
        var prev = Float.MAX_VALUE
        for (i in 0..10) {
            val th = HudRenderPolicy.walkArBandThickness(rh, i / 10f)
            assertTrue(th < prev)
            prev = th
        }
        // 범위 밖 보정
        assertEquals(nearThick, HudRenderPolicy.walkArBandThickness(rh, -3f), 0.01f)
        assertEquals(farThick, HudRenderPolicy.walkArBandThickness(rh, 9f), 0.01f)

        // 원근 밝기: 가까움 1.0 → 먼 곳 0.55
        assertEquals(1f, HudRenderPolicy.walkArPerspectiveAlpha(0f), 1e-6f)
        assertEquals(HudRenderPolicy.WALK_AR_FAR_ALPHA, HudRenderPolicy.walkArPerspectiveAlpha(1f), 1e-6f)
        assertTrue(HudRenderPolicy.walkArPerspectiveAlpha(1f) < HudRenderPolicy.walkArPerspectiveAlpha(0f))

        // 입체 깊이: 가까운 쪽이 더 깊다
        assertTrue(HudRenderPolicy.walkArDepth(rh, 0f) > HudRenderPolicy.walkArDepth(rh, 1f))
        assertTrue(HudRenderPolicy.walkArDepth(rh, 1f) > 0f)

        // v4.3: 5중·3.0초 주기·영역 y 275~405 유지
        assertEquals(5, HudRenderPolicy.AR_CHEVRON_COUNT)
        assertEquals(3000L, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS)
        val r = HudRenderPolicy.walkArRect(480f, 640f)
        assertEquals(275f, r[1], 0.01f)
        assertEquals(405f, r[3], 0.01f)
    }

    @Test
    fun `도보 목적지 80m 이내에서만 원형 타겟 핀이 표시되고 핀과 셰브론이 겹치지 않는다`() {
        assertTrue(HudRenderPolicy.walkArShowDestPin(0))
        assertTrue(HudRenderPolicy.walkArShowDestPin(37))
        assertTrue(HudRenderPolicy.walkArShowDestPin(80))
        assertFalse(HudRenderPolicy.walkArShowDestPin(81))
        assertFalse(HudRenderPolicy.walkArShowDestPin(-1))
        assertFalse(HudRenderPolicy.walkArShowDestPin(500))

        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val r = HudRenderPolicy.walkArRect(sw, sh)
            val chev = HudRenderPolicy.walkArChevronRect(sw, sh, showDestPin = true)
            val noPin = HudRenderPolicy.walkArChevronRect(sw, sh, showDestPin = false)
            // 핀 없으면 셰브론은 기존 v4.1 영역 그대로
            assertEquals(r[1], noPin[1], 0.01f)
            assertEquals(r[3], noPin[3], 0.01f)
            // 핀 있으면 상단 핀 영역(34%)을 비우고 아래로 내려간다
            assertEquals(r[1] + (r[3] - r[1]) * HudRenderPolicy.WALK_AR_PIN_ZONE_FRAC, chev[1], 0.01f)
            assertTrue(chev[3] == r[3])

            val c = HudRenderPolicy.walkArTargetCenter(sw, sh)
            val ringR = HudRenderPolicy.walkArTargetRingRadius(sw, sh)
            val ringBottom = c[1] + ringR * 0.55f
            val pinTop = HudRenderPolicy.walkArPinTopY(sw, sh)
            assertTrue("${sw}x$sh 핀 꼭대기($pinTop)가 AR 영역 위(${r[1]}) 밖으로 나가지 않는다", pinTop >= r[1] - 0.5f)
            assertTrue("${sw}x$sh 타겟 링 아래($ringBottom)가 셰브론 영역 위(${chev[1]})보다 위", ringBottom <= chev[1] - 0.5f)
            assertTrue("${sw}x$sh 링 반지름 양수", ringR > 0f)
            assertTrue(HudRenderPolicy.walkArPinHeadRadius(sw, sh) > 0f)
            assertTrue("${sw}x$sh 핀/링이 좌우 화면 안", c[0] - ringR >= 0f && c[0] + ringR <= sw)
        }
    }

    @Test
    fun `차량 사다리꼴 레일은 위가 좁고 아래가 넓으며 전 구간에서 셰브론을 감싼다`() {
        val rw = 192f // 480 * 0.40
        val top = HudRenderPolicy.driveRailHalfWidth(rw, 0f)
        val bottom = HudRenderPolicy.driveRailHalfWidth(rw, 1f)
        assertEquals(rw * HudRenderPolicy.DRIVE_RAIL_TOP_HALF_FRAC, top, 0.01f)
        assertEquals(rw * HudRenderPolicy.DRIVE_RAIL_BOTTOM_HALF_FRAC, bottom, 0.01f)
        assertTrue("아래가 위보다 넓다 ($bottom > $top)", bottom > top * 1.3f)
        // 단조 증가(위→아래)
        var prev = -1f
        for (i in 0..10) {
            val hw = HudRenderPolicy.driveRailHalfWidth(rw, i / 10f)
            assertTrue(hw > prev)
            prev = hw
        }
        // 범위 밖 보정
        assertEquals(top, HudRenderPolicy.driveRailHalfWidth(rw, -1f), 0.01f)
        assertEquals(bottom, HudRenderPolicy.driveRailHalfWidth(rw, 2f), 0.01f)
        // 차선폭·중심 보정(레일 폭은 rwScaled 에 비례하고, 중심은 cx 이동으로 반영)
        assertEquals(bottom * 1.20f, HudRenderPolicy.driveRailHalfWidth(rw * 1.20f, 1f), 0.01f)
        assertEquals(rw * 0.35f, HudRenderPolicy.driveArCenterShiftX(rw, 1f), 0.01f)

        // 전 구간 셰브론 감싸기 + 실제 px 로도 확인
        for (i in 0..20) {
            val t = i / 20f
            assertTrue("t=$t 에서 레일이 셰브론을 감싼다", HudRenderPolicy.driveRailEnclosesChevron(t))
            val u = HudRenderPolicy.driveChevronBaseU(t)
            val railHw = HudRenderPolicy.driveRailHalfWidth(rw, u)
            val chevHw = HudRenderPolicy.driveArHalfWidth(rw, t, 1f)
            assertTrue("t=$t 레일($railHw) > 셰브론($chevHw)", railHw > chevHw)
        }
        // v4.1 회귀: y 285~415·하단 3분할 겹침 0
        val r = HudRenderPolicy.driveArRect(480f, 640f)
        assertEquals(285f, r[1], 0.01f)
        assertEquals(415f, r[3], 0.01f)
        assertTrue(HudRenderPolicy.driveArClearOfTriple(480f, 640f))
    }

    @Test
    fun `교차로 가로 연속 셰브론은 회전 방향으로 작은 것에서 큰 것으로 흐르고 레일 안 아이콘과 겹치지 않는다`() {
        val rw = 192f
        val cx = 240f
        val r = HudRenderPolicy.driveArRect(480f, 640f)
        val rh = r[3] - r[1]

        assertEquals(5, HudRenderPolicy.DRIVE_TURN_CHEVRON_COUNT)
        // 왼쪽 회전(<<<<<): 가까운 쪽(t=0) 오른쪽 → 먼 쪽(t=1) 왼쪽
        val l0 = HudRenderPolicy.driveTurnChevronX(cx, rw, HudRenderPolicy.DriveArMode.TURN_LEFT, 0f)
        val l1 = HudRenderPolicy.driveTurnChevronX(cx, rw, HudRenderPolicy.DriveArMode.TURN_LEFT, 1f)
        assertTrue(l0 > cx && l1 < cx && l0 > l1)
        // 오른쪽 회전(>>>>>): 가까운 쪽(t=0) 왼쪽 → 먼 쪽(t=1) 오른쪽
        val r0 = HudRenderPolicy.driveTurnChevronX(cx, rw, HudRenderPolicy.DriveArMode.TURN_RIGHT, 0f)
        val r1 = HudRenderPolicy.driveTurnChevronX(cx, rw, HudRenderPolicy.DriveArMode.TURN_RIGHT, 1f)
        assertTrue(r0 < cx && r1 > cx && r1 > r0)
        // 좌우 대칭
        assertEquals(cx - (l0 - cx), r0, 0.01f)
        assertEquals(cx - (l1 - cx), r1, 0.01f)
        // 직진 모드는 가로 셰브론 없음(중심)
        assertEquals(cx, HudRenderPolicy.driveTurnChevronX(cx, rw, HudRenderPolicy.DriveArMode.STRAIGHT, 0.3f), 0.01f)

        // 원근 배율: 가까운 쪽 1.0 → 먼 쪽 0.55 (작은 것에서 큰 것으로)
        assertEquals(1f, HudRenderPolicy.driveTurnChevronScale(0f), 1e-6f)
        assertEquals(HudRenderPolicy.DRIVE_TURN_CHEVRON_MIN_SCALE, HudRenderPolicy.driveTurnChevronScale(1f), 1e-6f)
        var prev = Float.MAX_VALUE
        for (i in 0..10) {
            val s = HudRenderPolicy.driveTurnChevronScale(i / 10f)
            assertTrue(s < prev)
            prev = s
        }
        // 크기(세로 반높이·가로 반폭)도 먼 쪽이 작다
        val hNear = HudRenderPolicy.driveTurnChevronHalfHeight(rh, HudRenderPolicy.driveTurnChevronScale(0f))
        val hFar = HudRenderPolicy.driveTurnChevronHalfHeight(rh, HudRenderPolicy.driveTurnChevronScale(1f))
        val wNear = HudRenderPolicy.driveTurnChevronHalfWidth(rw, HudRenderPolicy.driveTurnChevronScale(0f))
        val wFar = HudRenderPolicy.driveTurnChevronHalfWidth(rw, HudRenderPolicy.driveTurnChevronScale(1f))
        assertTrue(hNear > hFar && wNear > wFar)

        // 세로 배치: 가로 셰브론 줄(위) → 레일 안 회전 아이콘+거리(아래), 하단 3분할 겹침 0
        val rowCy = HudRenderPolicy.driveTurnRowCenterY(480f, 640f)
        val infoCy = HudRenderPolicy.driveTurnInfoCenterY(480f, 640f)
        assertTrue("줄 중심($rowCy)이 노면 영역 위(${r[1]}) 안", rowCy > r[1])
        assertTrue("아이콘 줄($infoCy)이 가로 셰브론 줄($rowCy) 아래", infoCy - rowCy > hNear + 12f)
        assertTrue("아이콘 줄($infoCy)이 노면 영역 아래(${r[3]}) 안", infoCy < r[3])
        assertTrue("가로 셰브론 꼭대기(${rowCy - hNear})가 노면 영역 위(${r[1]}) 안", rowCy - hNear > r[1])
        assertTrue("하단 3분할 겹침 0", r[3] < HudRenderPolicy.tripleBandTop(640f))

        // 가로 화면 밖으로 나가면 안 된다(가까운 끝 + 반폭 ≤ 화면 안)
        for (i in 0..10) {
            val t = i / 10f
            val s = HudRenderPolicy.driveTurnChevronScale(t)
            val hw = HudRenderPolicy.driveTurnChevronHalfWidth(rw, s)
            val lx = HudRenderPolicy.driveTurnChevronX(cx, rw, HudRenderPolicy.DriveArMode.TURN_LEFT, t)
            val rx = HudRenderPolicy.driveTurnChevronX(cx, rw, HudRenderPolicy.DriveArMode.TURN_RIGHT, t)
            assertTrue(lx - hw >= 0f && lx + hw <= 480f)
            assertTrue(rx - hw >= 0f && rx + hw <= 480f)
        }
    }

    @Test
    fun `AR 애니메이션 OFF 면 펄스 위상이 고정되고 HudState 기본값은 ON 이다`() {
        // ON 이면 시간에 따라 흐른다(주기 2.0초/1.9초)
        val a0 = HudRenderPolicy.arPulsePhase(0L, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS, animationEnabled = true)
        val a1 = HudRenderPolicy.arPulsePhase(750L, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS, animationEnabled = true)
        assertEquals(0f, a0, 1e-6f)
        assertEquals(0.25f, a1, 1e-6f)
        assertTrue(a1 != a0)
        // OFF 면 시각이 달라도 같은 고정 위상
        assertEquals(HudRenderPolicy.AR_STATIC_PHASE, HudRenderPolicy.arPulsePhase(0L, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS, animationEnabled = false), 1e-6f)
        assertEquals(HudRenderPolicy.AR_STATIC_PHASE, HudRenderPolicy.arPulsePhase(7777L, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS, animationEnabled = false), 1e-6f)
        assertEquals(0.10f, HudRenderPolicy.AR_STATIC_PHASE, 1e-6f)
        // 고정 위상이어도 5중 셰브론은 모두 보인다(흐름 위치가 0.1, 0.3, 0.5, 0.7, 0.9 로 퍼진다)
        val expected = listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)
        for (i in 0 until HudRenderPolicy.AR_CHEVRON_COUNT) {
            val t = ArMotionSmoother.chevronFlowT(HudRenderPolicy.AR_STATIC_PHASE, i, HudRenderPolicy.AR_CHEVRON_COUNT)
            assertEquals(expected[i], t, 1e-4f)
        }

        // HudState 기본값은 ON
        assertTrue(HudState().arAnimationEnabled)
        assertFalse(HudState().copy(arAnimationEnabled = false).arAnimationEnabled)
    }

    @Test
    fun `HudView 가 v4_2 입체 셰브론 - 목적지 핀 - 사다리꼴 레일 - 가로 연속 셰브론을 배선한다`() { 
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("HudRenderPolicy.walkArShowDestPin(state.remainingDestDistM)"))
        assertTrue(view.contains("HudRenderPolicy.walkArChevronRect(w, h, showPin)"))
        assertTrue(view.contains("HudRenderPolicy.walkArBandThickness(baseRh, t)"))
        assertTrue(view.contains("HudRenderPolicy.walkArPerspectiveAlpha(t)"))
        assertTrue(view.contains("HudRenderPolicy.walkArDepth(rh, t)"))
        assertTrue(view.contains("if (showPin) drawWalkDestPin(canvas, w, h)"))
        assertTrue(view.contains("private fun drawWalkChevronBand("))
        assertTrue(view.contains("private fun drawWalkDestPin("))
        assertTrue(view.contains("HudRenderPolicy.walkArTargetCenter(w, h)"))
        assertTrue(view.contains("HudRenderPolicy.walkArTargetRingRadius(w, h)"))
        assertTrue(view.contains("drawDriveArRail(canvas, railCx, railTopY, railBottomY, railTopHalf, railBottomHalf)"))
        assertTrue(view.contains("HudRenderPolicy.driveRailHalfWidth(rwScaled, 0f)"))
        assertTrue(view.contains("HudRenderPolicy.driveRailHalfWidth(rwScaled, 1f)"))
        assertTrue(view.contains("drawDriveTurnChevrons(canvas, w, h, railCx, railW, rh, mode, yaw, phase)"))
        assertTrue(view.contains("drawDriveTurnInfo(canvas, w, h, railCx, mode)"))
        assertTrue(view.contains("HudRenderPolicy.DRIVE_TURN_CHEVRON_COUNT"))
        assertTrue(view.contains("HudRenderPolicy.driveTurnChevronX(0f, rwScaled, mode, t)"))
        assertTrue(view.contains("HudRenderPolicy.driveTurnChevronScale(t)"))
        assertTrue(view.contains("HudRenderPolicy.driveTurnRowCenterY(w, h)"))
        assertTrue(view.contains("HudRenderPolicy.driveTurnInfoCenterY(w, h)"))
        // 차선변경 유도 화살표 유지
        assertTrue(view.contains("drawDriveLaneChangeArrow(canvas, railCx + slidePulse, cy, rwScaled, rh, tilt, 0.85f * breathe)"))
        // 대중교통 도보 ON / 버스·지하철 OFF 범위(v4.0)는 그대로 walkAr/driveAr 조건 사용
        assertTrue(view.contains("HudRenderPolicy.walkArVisible("))
        assertTrue(view.contains("HudRenderPolicy.driveArVisible("))

        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("const val WALK_AR_BAND_NEAR_FRAC = 0.065f"))
        assertTrue(policy.contains("const val WALK_AR_BAND_FAR_FRAC = 0.022f"))
        assertTrue(policy.contains("const val WALK_AR_FAR_ALPHA = 0.55f"))
        assertTrue(policy.contains("const val WALK_AR_DEST_NEAR_M = 80"))
        assertTrue(policy.contains("const val WALK_AR_PIN_ZONE_FRAC = 0.34f"))
        assertTrue(policy.contains("fun walkArShowDestPin("))
        assertTrue(policy.contains("fun walkArChevronRect("))
        assertTrue(policy.contains("fun walkArTargetCenter("))
        assertTrue(policy.contains("fun walkArTargetRingRadius("))
        assertTrue(policy.contains("fun walkArPinHeadRadius("))
        assertTrue(policy.contains("fun walkArPinTopY("))
        assertTrue(policy.contains("const val DRIVE_RAIL_TOP_HALF_FRAC = 0.345f"))
        assertTrue(policy.contains("const val DRIVE_RAIL_BOTTOM_HALF_FRAC = 0.55f"))
        assertTrue(policy.contains("fun driveRailHalfWidth("))
        assertTrue(policy.contains("fun driveRailEnclosesChevron("))
        assertTrue(policy.contains("const val DRIVE_TURN_CHEVRON_COUNT = 5"))
        assertTrue(policy.contains("const val DRIVE_TURN_ROW_CENTER_FRAC = 0.32f"))
        assertTrue(policy.contains("const val DRIVE_TURN_CHEVRON_MIN_SCALE = 0.55f"))
        assertTrue(policy.contains("fun driveTurnChevronX("))
        assertTrue(policy.contains("fun driveTurnChevronScale("))
        assertTrue(policy.contains("fun driveTurnRowCenterY("))
        assertTrue(policy.contains("fun driveTurnInfoCenterY("))

        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val remainingDestDistM: Int = -1"))
        assertTrue(state.contains("val arAnimationEnabled: Boolean = true"))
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
