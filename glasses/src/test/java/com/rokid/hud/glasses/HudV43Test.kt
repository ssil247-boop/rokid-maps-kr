package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * v4.3 **안경 HUD — 안경 카메라 차선 정렬 · 3.0초 Ease-In-Out 스르륵 · 필요할 때만 차량 AR** 정책 테스트.
 */
class HudV43Test {

    @Test
    fun `v4_3 스르륵 속도 - 도보·차량 3_0초 주기, 보간 τ 450ms, 슬라이드 480ms`() {
        assertEquals(3000L, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS)
        assertEquals(3000L, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS)
        assertEquals(450f, HudRenderPolicy.AR_SMOOTH_TAU_MS, 0.01f)
        assertEquals(480f, HudRenderPolicy.AR_SLIDE_TAU_MS, 0.01f)
        assertEquals(450f, ArMotionSmoother.DEFAULT_TAU_MS, 0.01f)
        // 16ms(60fps) 프레임당 계수는 약 0.035 로 더 부드럽게 따라간다
        val a = ArMotionSmoother.alpha(16f, HudRenderPolicy.AR_SMOOTH_TAU_MS)
        assertTrue("60fps 계수 $a", a in 0.033f..0.037f)
        // 3.0초 주기 — 1.5초 뒤 반주기
        assertEquals(0.5f, HudRenderPolicy.arPulsePhase(1500L, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS, true), 1e-5f)
        // 애니메이션 OFF 면 여전히 고정 위상
        assertEquals(HudRenderPolicy.AR_STATIC_PHASE,
            HudRenderPolicy.arPulsePhase(1234L, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS, false), 1e-6f)
    }

    @Test
    fun `셰브론 알파와 크기는 사인 Ease-In-Out 페이드로 양 끝에서 부드럽게 나타나고 사라진다`() {
        // Ease-In-Out 페이드: 양 끝 0, 가운데 1
        assertEquals(0f, ArMotionSmoother.easeInOutFade(0f), 1e-5f)
        assertEquals(1f, ArMotionSmoother.easeInOutFade(0.5f), 1e-5f)
        assertEquals(0f, ArMotionSmoother.easeInOutFade(1f), 1e-5f)
        assertEquals(0.5f, ArMotionSmoother.easeInOutFade(0.25f), 1e-4f)
        assertEquals(0.5f, ArMotionSmoother.easeInOutFade(0.75f), 1e-4f)
        // 대칭 · 단조 증가(0~0.5)
        var prev = -1f
        for (i in 0..20) {
            val t = i / 40f
            val f = ArMotionSmoother.easeInOutFade(t)
            assertTrue(f >= prev)
            prev = f
            assertEquals(f, ArMotionSmoother.easeInOutFade(1f - t), 1e-5f)
        }
        // 예전 sin(πt) 보다 양 끝에서 훨씬 부드럽게 0 에서 시작한다(맨 앞/맨 뒤 자연스러운 등장·소멸)
        assertTrue(ArMotionSmoother.easeInOutFade(0.1f) < sin((0.1f * PI).toFloat()) * 0.5f)
        // chevronAlpha 가 Ease-In-Out 페이드를 쓴다 (t=0.25 에서 0.5, 예전 sin 은 0.707)
        assertEquals(0.5f, ArMotionSmoother.chevronAlpha(0.25f, 0, 1), 1e-4f)
        assertEquals(1f, ArMotionSmoother.chevronAlpha(0.5f, 0, 1), 1e-4f)
        assertEquals(0f, ArMotionSmoother.chevronAlpha(0f, 0, 1), 1e-5f)

        // 크기 곡선: 페이드 0 → 0.55배, 가운데 1 → 1.0배
        assertEquals(HudRenderPolicy.CHEVRON_END_SIZE_SCALE, HudRenderPolicy.chevronSizeFade(0f), 1e-5f)
        assertEquals(1f, HudRenderPolicy.chevronSizeFade(1f), 1e-5f)
        assertEquals(0.55f, HudRenderPolicy.CHEVRON_END_SIZE_SCALE, 1e-5f)
        assertTrue(HudRenderPolicy.chevronSizeFade(0.5f) > HudRenderPolicy.chevronSizeFade(0.1f))
        assertEquals(HudRenderPolicy.CHEVRON_END_SIZE_SCALE, HudRenderPolicy.chevronSizeFade(Float.NaN), 1e-5f)
    }

    @Test
    fun `안경 카메라 차선 정렬값이 유효할 때만 레일 상단 y - 상하단 반폭 - 중심에 반영된다`() {
        // 신뢰도 0.40 이상만 유효
        assertTrue(HudRenderPolicy.cameraLaneFitUsable(0.40f))
        assertTrue(HudRenderPolicy.cameraLaneFitUsable(0.85f))
        assertFalse(HudRenderPolicy.cameraLaneFitUsable(0.399f))
        assertFalse(HudRenderPolicy.cameraLaneFitUsable(Float.NaN))
        assertEquals(0.40f, HudRenderPolicy.CAMERA_LANE_MIN_CONFIDENCE, 1e-6f)

        val w = 480f
        val h = 640f
        val r = HudRenderPolicy.driveArRect(w, h)
        // 소실점이 명목(0.45)보다 위면 레일 상단은 차량 AR 영역 위(285)에서 멈춘다
        assertEquals(r[1], HudRenderPolicy.cameraLaneTopY(w, h, 0.20f), 0.01f)
        assertEquals(r[1], HudRenderPolicy.cameraLaneTopY(w, h, 0.45f), 0.01f)
        // 소실점이 아래면 그만큼 내려가지만 307(640 기준) 을 넘지 않는다 — 위 지도 영역 침범 금지
        val mid = HudRenderPolicy.cameraLaneTopY(w, h, 0.60f)
        assertTrue("소실점 0.60 → 상단 y $mid", mid > r[1] && mid <= h * HudRenderPolicy.CAMERA_LANE_TOP_MAX_FRAC + 0.01f)
        val low = HudRenderPolicy.cameraLaneTopY(w, h, 1.0f)
        assertEquals(307f, low, 0.01f)
        for (hz in listOf(-1f, 0f, 0.3f, 0.45f, 0.5f, 0.7f, 1f, 2f, Float.NaN)) {
            val top = HudRenderPolicy.cameraLaneTopY(w, h, hz)
            assertTrue("horizon=$hz 상단 y $top 가 차량 AR 영역 밖", top >= r[1] - 0.01f && top <= 307f + 0.01f)
            assertTrue("하단 3분할 경계 준수", r[3] < HudRenderPolicy.tripleBandTop(h))
        }
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val rr = HudRenderPolicy.driveArRect(sw, sh)
            val top = HudRenderPolicy.cameraLaneTopY(sw, sh, 0.9f)
            assertTrue("${sw}x$sh 상단 y $top ∈ [${rr[1]}, ${rr[3]}]", top >= rr[1] && top <= rr[3])
            assertTrue("${sw}x$sh 하단 3분할 겹침 0", rr[3] < HudRenderPolicy.tripleBandTop(sh))
            assertTrue(HudRenderPolicy.driveArClearOfTriple(sw, sh))
        }

        // 상/하단 반폭 — 프레임 폭 비율을 HUD px 로 옮기고 안전 범위로 제한
        assertEquals(w * 0.15f, HudRenderPolicy.cameraLaneTopHalfWidth(w, 0.15f), 0.01f)
        assertEquals(w * HudRenderPolicy.CAMERA_LANE_TOP_HALF_MIN_FRAC, HudRenderPolicy.cameraLaneTopHalfWidth(w, 0.01f), 0.01f)
        assertEquals(w * HudRenderPolicy.CAMERA_LANE_TOP_HALF_MAX_FRAC, HudRenderPolicy.cameraLaneTopHalfWidth(w, 0.9f), 0.01f)
        assertEquals(w * 0.25f, HudRenderPolicy.cameraLaneBottomHalfWidth(w, 0.25f), 0.01f)
        assertEquals(w * HudRenderPolicy.CAMERA_LANE_BOTTOM_HALF_MIN_FRAC, HudRenderPolicy.cameraLaneBottomHalfWidth(w, 0f), 0.01f)
        assertEquals(w * HudRenderPolicy.CAMERA_LANE_BOTTOM_HALF_MAX_FRAC, HudRenderPolicy.cameraLaneBottomHalfWidth(w, 0.9f), 0.01f)
        assertEquals(w * HudRenderPolicy.CAMERA_LANE_CENTER_SHIFT_FRAC, HudRenderPolicy.cameraLaneCenterShiftX(w, 1f), 0.01f)
        assertEquals(-w * HudRenderPolicy.CAMERA_LANE_CENTER_SHIFT_FRAC, HudRenderPolicy.cameraLaneCenterShiftX(w, -3f), 0.01f)

        // 중심 정리: 레일이 화면 밖으로 나가지 않는다
        val bottomHalf = HudRenderPolicy.cameraLaneBottomHalfWidth(w, 0.42f) // 201.6
        for (desired in listOf(-999f, 0f, 240f, 999f, Float.NaN)) {
            val cx = HudRenderPolicy.clampCameraRailCenterX(w, bottomHalf, desired)
            assertTrue("cx=$cx 레일이 화면 밖", cx - bottomHalf >= 2f - 0.01f && cx + bottomHalf <= w - 2f + 0.01f)
        }

        // 카메라 정렬 반폭에서도 셰브론이 레일 안에 머문다
        val topHalf = HudRenderPolicy.cameraLaneTopHalfWidth(w, 0.12f)
        val rw = 192f
        val ratio = (bottomHalf / HudRenderPolicy.driveRailHalfWidth(rw, 1f)).coerceIn(0.5f, 2.4f)
        for (i in 0..20) {
            val t = i / 20f
            val railAt = HudRenderPolicy.railHalfWidthAt(topHalf, bottomHalf, t)
            val chev = minOf(HudRenderPolicy.driveArHalfWidth(rw, t, 1f) * ratio,
                railAt * HudRenderPolicy.CHEVRON_RAIL_MAX_RATIO)
            assertTrue("t=$t 셰브론 $chev 이 레일 $railAt 밖", chev < railAt)
        }
        // 레일 반폭은 위(먼 쪽)가 아래(가까운 쪽)보다 좁다
        assertTrue(HudRenderPolicy.railHalfWidthAt(topHalf, bottomHalf, 1f) <
            HudRenderPolicy.railHalfWidthAt(topHalf, bottomHalf, 0f))
    }

    @Test
    fun `필요할 때만 차량 AR - 평상시 직진은 숨기고 회전 250m - 차선변경 - IC JC 진입 때만 켠다`() {
        // 평상시 직진 — 숨김
        assertFalse(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 300.0))
        assertFalse(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 80.0))
        assertFalse(HudRenderPolicy.driveArTurnOnlyNeeded("", "straight", 50.0))
        // 교차로 회전 250m 이내 — 좌/우회전·유턴
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "left", 200.0))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "right", 250.0))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "uturn", 120.0))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "slight right", 200.0))
        assertFalse(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "left", 251.0))
        assertFalse(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "uturn", -1.0))
        // 폰이 이미 회전·차선변경 모드를 보냈으면 켬
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("turn_left", "straight", 400.0))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("turn_right", "", -1.0))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("lane_left", "straight", 400.0))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("lane_right", "", -1.0))
        // 나들목/분기점/IC/JC/고속도로 진입
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 300.0, instruction = "인천IC 진입"))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 300.0, instruction = "JC"))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 300.0, instruction = "나들목 진입"))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 300.0, instruction = "분기점"))
        assertTrue(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 300.0, highwayEntry = "enter"))
        assertFalse(HudRenderPolicy.driveArTurnOnlyNeeded("straight", "straight", 300.0, instruction = "서곶로 직진"))

        // HudRenderPolicy.driveArVisible — turnOnly ON 이면 needed 일 때만, OFF 면 기존대로 항상
        assertFalse(HudRenderPolicy.driveArVisible(true, true, false, true, false, turnOnly = true, turnOnlyNeeded = false))
        assertTrue(HudRenderPolicy.driveArVisible(true, true, false, true, false, turnOnly = true, turnOnlyNeeded = true))
        assertTrue(HudRenderPolicy.driveArVisible(true, true, false, true, false, turnOnly = false, turnOnlyNeeded = false))
        // 기본값은 기존과 같다(기존 테스트 호환)
        assertTrue(HudRenderPolicy.driveArVisible(true, true, false, true))
        // 도보 AR 조건은 영향 없음(기존 시그니처 그대로)
        assertTrue(HudRenderPolicy.walkArVisible(true, true, false, true))
        assertFalse(HudRenderPolicy.walkArVisible(false, true, false, true))
    }

    @Test
    fun `HudView 와 HudActivity 가 카메라 차선 정렬 - 3_0초 페이드 - 필요할 때만 AR 을 배선한다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("var cameraLaneFit: LaneFitResult? = null"))
        assertTrue(view.contains("HudRenderPolicy.cameraLaneFitUsable(fit.confidence)"))
        // v4.4: v4.3 의 반폭 비율 직접 적용(레일이 차선보다 2~3배 넓던 오차)을 선 피팅 기울기 기반 기하로 교체
        assertTrue(view.contains("HudRenderPolicy.cameraRailTopY(w, h, fit!!.horizonYFrac)"))
        assertTrue(view.contains("HudRenderPolicy.cameraLaneSlope("))
        assertTrue(view.contains("HudRenderPolicy.cameraRailHalfWidthAt("))
        assertTrue(view.contains("HudRenderPolicy.cameraRailCenterShiftAt("))
        assertTrue(view.contains("HudRenderPolicy.clampCameraRailCenterX("))
        assertTrue(view.contains("HudRenderPolicy.railHalfWidthAt(railTopHalf, railBottomHalf, t)"))
        assertTrue(view.contains("HudRenderPolicy.chevronSizeFade(flowAlpha)"))
        assertTrue(view.contains("drawDriveArRail(canvas, railCx, railTopY, railBottomY, railTopHalf, railBottomHalf)"))
        assertTrue(view.contains("private fun drawDriveArRail("))
        assertTrue(view.contains("turnOnly = state.arTurnOnlyEnabled"))
        assertTrue(view.contains("turnOnlyNeeded = isDriveArTurnOnlyNeeded()"))
        assertTrue(view.contains("HudRenderPolicy.driveArTurnOnlyNeeded("))
        assertTrue(view.contains("private fun resetDriveArSmoothers()"))
        assertTrue(view.contains("driveArRailTopSmoother"))
        assertTrue(view.contains("driveArRailTopHalfSmoother"))
        assertTrue(view.contains("driveArRailBottomHalfSmoother"))
        assertTrue(view.contains("driveArRailCenterSmoother"))
        // 도보 AR 은 필요할 때만 설정의 영향을 받지 않는다 — walkArVisible 호출은 그대로
        assertTrue(view.contains("HudRenderPolicy.walkArVisible("))
        // 도보·차량 모두 3.0초 주기 상수를 쓴다
        assertTrue(view.contains("HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS"))
        assertTrue(view.contains("HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS"))

        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("const val AR_WALK_PULSE_PERIOD_MS = 3000L"))
        assertTrue(policy.contains("const val AR_DRIVE_PULSE_PERIOD_MS = 3000L"))
        assertTrue(policy.contains("const val AR_SMOOTH_TAU_MS = 450f"))
        assertTrue(policy.contains("const val AR_SLIDE_TAU_MS = 480f"))
        assertTrue(policy.contains("const val CAMERA_LANE_MIN_CONFIDENCE = 0.40f"))
        assertTrue(policy.contains("fun cameraLaneTopY("))
        assertTrue(policy.contains("fun cameraLaneTopHalfWidth("))
        assertTrue(policy.contains("fun cameraLaneBottomHalfWidth("))
        assertTrue(policy.contains("fun cameraLaneCenterShiftX("))
        assertTrue(policy.contains("fun cameraRailTopY("))
        assertTrue(policy.contains("fun cameraLaneSlope("))
        assertTrue(policy.contains("fun cameraRailHalfWidthAt("))
        assertTrue(policy.contains("fun cameraRailCenterShiftAt("))
        assertTrue(policy.contains("fun driveArTurnOnlyNeeded("))
        assertTrue(policy.contains("const val TURN_ONLY_RANGE_M = 250.0"))
        assertTrue(policy.contains("const val CHEVRON_END_SIZE_SCALE = 0.55f"))

        val motion = repoFile("glasses/src/main/java/com/rokid/hud/glasses/ArMotionSmoother.kt").readText()
        assertTrue(motion.contains("fun easeInOutSine("))
        assertTrue(motion.contains("fun easeInOutFade("))
        assertTrue(motion.contains("const val DEFAULT_TAU_MS = 450f"))

        // 안경 카메라 추적기·액티비티 배선과 권한
        val activity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(activity.contains("GlassesLaneCameraTracker("))
        assertTrue(activity.contains("GlassesLaneCameraPolicy.shouldScan("))
        assertTrue(activity.contains("hudView.cameraLaneFit = fit"))
        assertTrue(activity.contains("laneCameraTracker.release()"))
        assertTrue(activity.contains("Manifest.permission.CAMERA"))
        assertTrue(activity.contains("laneTickRunnable"))

        val tracker = repoFile("glasses/src/main/java/com/rokid/hud/glasses/GlassesLaneCameraTracker.kt").readText()
        assertTrue(tracker.contains("class GlassesLaneCameraTracker("))
        assertTrue(tracker.contains("object GlassesLaneCameraPolicy"))
        assertTrue(tracker.contains("const val SNAPSHOT_INTERVAL_MS = 1800L"))
        assertTrue(tracker.contains("GlassesLaneDetector.detect("))

        val manifest = repoFile("glasses/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.CAMERA"))
        assertTrue(manifest.contains("android.hardware.camera.any"))
        assertTrue(manifest.contains("android:required=\"false\""))

        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val arTurnOnlyEnabled: Boolean = false"))
        assertTrue(state.contains("val cameraAssistEnabled: Boolean = false"))
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("arTurnOnlyEnabled = parsed.msg.arTurnOnlyEnabled"))
        assertTrue(bt.contains("cameraAssistEnabled = parsed.msg.cameraAssistEnabled"))
        assertEquals(2, Regex("""cameraAssistEnabled = parsed\.msg\.cameraAssistEnabled""").findAll(bt).count())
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
