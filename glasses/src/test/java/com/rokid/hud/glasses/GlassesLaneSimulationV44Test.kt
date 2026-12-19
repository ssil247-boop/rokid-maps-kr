package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * v4.4 **AR·차선폭 시뮬레이션 검증** — 합성 도로 이미지(직선·커브·교차로 직전/직후·야간·빗길/저신뢰)로
 * [GlassesLaneDetector] → [HudRenderPolicy] 레일 기하(상단 y·상/하단 반폭·중심)가
 * **실제 차선선과 픽셀 단위로 일치**하는지 검증한다.
 *
 * v4.4 에서 고친 것: v4.3 은 검출기의 top/bottom 반폭(소실점+22% 깊이 · 프레임 95% 행)을
 * HUD 레일 상단(y 285~307)·하단(y 415) 반폭으로 그대로 써서 레일이 실제 차선보다
 * 위는 약 4.6배·아래는 약 3.8배 넓었고 상단 y 가 소실점보다 위로 올라갈 수 있었다.
 * 이제는 선 피팅 기울기로 HUD 레일의 실제 y 에서 반폭을 계산한다.
 */
class GlassesLaneSimulationV44Test {

    private val W = GlassesLaneDetector.SAMPLE_W   // 96
    private val H = GlassesLaneDetector.SAMPLE_H   // 72

    /**
     * 합성 전방 도로 프레임.
     * - [horizonFrac] 소실점 높이, [centerFrac] 소실점 x(프레임 폭 비율)
     * - [bottomLeftFrac]/[bottomRightFrac] 화면 맨 아래(y=h-1) 좌·우 차선 x
     * - [curveFrac] 커브: 차선 x 를 아래로 갈수록 이 비율만큼 왼쪽(-)/오른쪽(+)으로 휜다
     * - [stopLineFrac] 교차로 직전: 가로 정지선·횡단보도 띠 (0 이면 없음)
     * - [noise] 밝기 잡음 진폭(±), [seed] 난수 시드
     * - [glareFrac] 빗길 반사(밝은 타원) 세기
     */
    private fun drawRoad(
        horizonFrac: Float = 0.42f,
        centerFrac: Float = 0.50f,
        bottomLeftFrac: Float = 0.18f,
        bottomRightFrac: Float = 0.82f,
        road: Int = 40,
        line: Int = 235,
        lineWidth: Int = 2,
        curveFrac: Float = 0f,
        stopLineFrac: Float = 0f,
        noise: Int = 0,
        seed: Int = 1,
        glareFrac: Float = 0f
    ): IntArray {
        val lum = IntArray(W * H)
        val yV = horizonFrac * H
        val rnd = Random(seed)
        for (y in 0 until H) {
            val t = ((y - yV) / ((H - 1) - yV)).coerceIn(0f, 1f)
            val bend = curveFrac * W * t * t
            for (x in 0 until W) {
                var v = road
                // 빗길 반사 — 화면 왼쪽 위(하늘 반사) 밝은 타원
                if (glareFrac > 0f) {
                    val dx = (x - W * 0.32f) / (W * 0.30f)
                    val dy = (y - H * 0.60f) / (H * 0.34f)
                    val g = 1f - (dx * dx + dy * dy)
                    if (g > 0f) v = (v + glareFrac * 120f * g).roundToInt().coerceIn(0, 255)
                }
                lum[y * W + x] = v
            }
        }
        for (y in maxOf(1, yV.toInt() + 1) until H) {
            val t = ((y - yV) / ((H - 1) - yV)).coerceIn(0f, 1f)
            val bend = curveFrac * W * t * t
            val xl = (centerFrac + (bottomLeftFrac - centerFrac) * t) * W + bend
            val xr = (centerFrac + (bottomRightFrac - centerFrac) * t) * W + bend
            paintLine(lum, y, xl, lineWidth, line)
            paintLine(lum, y, xr, lineWidth, line)
        }
        if (stopLineFrac > 0f) {
            // 교차로 직전 가로 정지선 + 횡단보도 세로 줄무늬
            val y0 = (H * stopLineFrac).toInt().coerceIn(0, H - 1)
            for (y in y0 until minOf(H, y0 + 2)) for (x in 0 until W) lum[y * W + x] = (line * 0.85f).roundToInt()
            for (y in (y0 - 5).coerceAtLeast(0) until (y0 - 1).coerceAtLeast(0)) {
                for (x in 0 until W step 4) {
                    lum[y * W + x] = line
                    if (x + 1 < W) lum[y * W + x + 1] = line
                }
            }
        }
        if (noise > 0) {
            for (i in lum.indices) lum[i] = (lum[i] + rnd.nextInt(-noise, noise + 1)).coerceIn(0, 255)
        }
        return lum
    }

    private fun paintLine(lum: IntArray, y: Int, x: Float, width: Int, value: Int) {
        if (y !in 0 until H) return
        val cx = x.roundToInt()
        val lo = cx - width / 2
        for (x0 in lo until lo + width) if (x0 in 0 until W) lum[y * W + x0] = value
    }

    /** 실제 차선선의 y 에서의 좌·우 x (프레임 px). */
    private fun trueLaneX(
        y: Float,
        horizonFrac: Float = 0.42f,
        centerFrac: Float = 0.50f,
        bottomLeftFrac: Float = 0.18f,
        bottomRightFrac: Float = 0.82f,
        curveFrac: Float = 0f
    ): Pair<Float, Float> {
        val yV = horizonFrac * H
        val t = ((y - yV) / ((H - 1) - yV)).coerceIn(0f, 1f)
        val bend = curveFrac * W * t * t
        return Pair(
            (centerFrac + (bottomLeftFrac - centerFrac) * t) * W + bend,
            (centerFrac + (bottomRightFrac - centerFrac) * t) * W + bend
        )
    }

    /** 검출 결과를 실제 카메라 프레임 기하에 적용했을 때 HUD 레일 (상단y, 상단반폭, 하단반폭, 중심이동) px — 480x640. */
    private fun hudRailFromFit(fit: LaneFitResult, w: Float = 480f, h: Float = 640f): FloatArray {
        val r = HudRenderPolicy.driveArRect(w, h)
        val hz = fit.horizonYFrac
        val slope = HudRenderPolicy.cameraLaneSlope(hz, fit.bottomHalfWidthFrac, GlassesLaneDetector.BOTTOM_SAMPLE_ROW_FRAC)
        val topY = HudRenderPolicy.cameraRailTopY(w, h, hz)
        val topHalf = HudRenderPolicy.cameraRailHalfWidthAt(w, h, hz, slope, topY)
        val bottomHalf = HudRenderPolicy.cameraRailHalfWidthAt(w, h, hz, slope, r[3])
        val shift = HudRenderPolicy.cameraRailCenterShiftAt(w, h, hz, fit.centerOffset, GlassesLaneDetector.BOTTOM_SAMPLE_ROW_FRAC, r[3], fit.vanishingXOffset)
        return floatArrayOf(topY, topHalf, bottomHalf, shift)
    }

    @Test
    fun `직선 도로 - 검출 차선으로 계산한 HUD 레일이 실제 차선선과 픽셀 오차 3px 이내로 일치한다`() {
        val lum = drawRoad()
        val fit = GlassesLaneDetector.detect(lum, W, H)
        assertTrue("직선 도로는 사용 가능해야 한다 (conf ${fit.confidence})", GlassesLaneDetector.isUsable(fit))
        val g = hudRailFromFit(fit)
        val w = 480f; val h = 640f
        // HUD 레일 상·하단 y 에서 실제 차선 반폭(프레임 비율 × HUD 폭)과 비교
        val bottomY = HudRenderPolicy.driveArRect(w, h)[3]
        val bottomFrac = bottomY / h
        val (xlB, xrB) = trueLaneX(bottomFrac * H)
        val trueBottomHalf = (xrB - xlB) / 2f / W * w
        val topFrac = g[0] / h
        val (xlT, xrT) = trueLaneX(topFrac * H)
        val trueTopHalf = (xrT - xlT) / 2f / W * w
        val trueCenterShift = ((xrB + xlB) / 2f - W / 2f) / W * w
        assertTrue("하단 반폭 ${g[2]} vs 실제 $trueBottomHalf", abs(g[2] - trueBottomHalf) < 3f)
        assertTrue("상단 반폭 ${g[1]} vs 실제 $trueTopHalf", abs(g[1] - trueTopHalf) < 3f)
        assertTrue("중심 이동 ${g[3]} vs 실제 $trueCenterShift", abs(g[3] - trueCenterShift) < 4f)
        // v4.3 방식(반폭 비율을 그대로, 최소 0.08/0.10 클램프)과 비교 — v4.4 가 실제 차선폭에 훨씬 가깝다
        val v43Bottom = HudRenderPolicy.cameraLaneBottomHalfWidth(w, fit.bottomHalfWidthFrac)
        val v43Top = HudRenderPolicy.cameraLaneTopHalfWidth(w, fit.topHalfWidthFrac)
        assertTrue("v4.3 하단 반폭 $v43Bottom 이 실제 $trueBottomHalf 보다 크게 넓었다", v43Bottom > trueBottomHalf * 2f)
        assertTrue("v4.3 상단 반폭 $v43Top 이 실제 $trueTopHalf 보다 훨씬 넓었다", v43Top > trueTopHalf * 2.5f)
        println(String.format("VERIFY straight: v44 top=%.1f bottom=%.1f shift=%.1f | true top=%.1f bottom=%.1f | v43 top=%.1f bottom=%.1f",
            g[1], g[2], g[3], trueTopHalf, trueBottomHalf, v43Top, v43Bottom))
        // 레일 상단은 소실점보다 아래(화면 아래쪽)에 있어야 한다 — v4.3 은 위로 올라갈 수 있었다
        assertTrue("레일 상단 ${g[0]} 이 소실점 ${fit.horizonYFrac * h} 보다 위", g[0] >= fit.horizonYFrac * h - 0.01f)
        assertTrue("레일 상단 ${g[0]} 이 차량 AR 영역 [285, 415] 안", g[0] in 285f..415f)
    }

    @Test
    fun `좌우로 치우친 도로 - 중심 오프셋이 실제 차로 중심 이동과 일치한다`() {
        val lum = drawRoad(centerFrac = 0.60f, bottomLeftFrac = 0.28f, bottomRightFrac = 0.92f)
        val fit = GlassesLaneDetector.detect(lum, W, H)
        assertTrue(GlassesLaneDetector.isUsable(fit))
        assertTrue("오른쪽 치우침 오프셋 ${fit.centerOffset}", fit.centerOffset > 0.15f)
        val g = hudRailFromFit(fit)
        val w = 480f; val h = 640f
        val bottomFrac = HudRenderPolicy.driveArRect(w, h)[3] / h
        val (xl, xr) = trueLaneX(bottomFrac * H, centerFrac = 0.60f, bottomLeftFrac = 0.28f, bottomRightFrac = 0.92f)
        val trueShift = ((xl + xr) / 2f - W / 2f) / W * w
        assertTrue("레일 중심 이동 ${g[3]} vs 실제 $trueShift", abs(g[3] - trueShift) < 4f)
        // v4.3 중심 이동보다 실제 이동에 가깝다
        val v43Shift = HudRenderPolicy.cameraLaneCenterShiftX(w, fit.centerOffset)
        assertTrue("v4.3 이동 $v43Shift 은 실제 $trueShift 에서 20px 넘게 벗어났다", abs(v43Shift - trueShift) > 20f)
        println(String.format("VERIFY shifted: v44 shift=%.1f | true shift=%.1f | v43 shift=%.1f", g[3], trueShift, v43Shift))
    }

    @Test
    fun `야간 도로 - 어두운 노면과 잡음에도 차선을 읽고 차선폭을 맞춘다`() {
        for (seed in 1..5) {
            val lum = drawRoad(road = 18, line = 180, noise = 10, seed = seed)
            val fit = GlassesLaneDetector.detect(lum, W, H)
            assertTrue("야간(seed=$seed) 검출 실패 conf=${fit.confidence}", GlassesLaneDetector.isUsable(fit))
            assertEquals(0.42f, fit.horizonYFrac, 0.08f)
            val g = hudRailFromFit(fit)
            val w = 480f; val h = 640f
            val (xl, xr) = trueLaneX(HudRenderPolicy.driveArRect(w, h)[3] / h * H)
            val trueBottomHalf = (xr - xl) / 2f / W * w
            assertTrue("야간 하단 반폭 ${g[2]} vs $trueBottomHalf", abs(g[2] - trueBottomHalf) < 5f)
        }
    }

    @Test
    fun `빗길 - 저대비·빗길 반사에서는 저신뢰로 폴백하거나 읽은 값이 정확하다`() {
        val lum = drawRoad(road = 62, line = 84, noise = 12, seed = 7, glareFrac = 0.9f, lineWidth = 1)
        val fit = GlassesLaneDetector.detect(lum, W, H)
        if (GlassesLaneDetector.isUsable(fit)) {
            // 읽었다면 기하가 맞아야 한다
            assertEquals(0.42f, fit.horizonYFrac, 0.10f)
            val g = hudRailFromFit(fit)
            val w = 480f; val h = 640f
            val (xl, xr) = trueLaneX(HudRenderPolicy.driveArRect(w, h)[3] / h * H)
            val trueBottomHalf = (xr - xl) / 2f / W * w
            assertTrue("빗길 하단 반폭 ${g[2]} vs $trueBottomHalf", abs(g[2] - trueBottomHalf) < 8f)
        } else {
            // 저신뢰 → 안경은 기존 폰 보정/기본 레일로 안전 폴백한다
            assertFalse(GlassesLaneDetector.isUsable(fit))
            assertTrue(fit.confidence < GlassesLaneDetector.MIN_CONFIDENCE || fit.confidence == 0f)
            assertEquals(LaneFitResult.NONE.confidence, GlassesLaneDetector.sanitize(fit).confidence, 1e-6f)
        }
        // 신뢰도 경계값 0.40 — 0.399 는 폴백, 0.40 은 적용
        val justBelow = LaneFitResult(0.45f, 0.1f, 0.3f, 0f, confidence = 0.399f, halfWidthSlopeFrac = 0.5f)
        val atMin = LaneFitResult(0.45f, 0.1f, 0.3f, 0f, confidence = 0.40f, halfWidthSlopeFrac = 0.5f)
        assertFalse(GlassesLaneDetector.isUsable(justBelow))
        assertTrue(GlassesLaneDetector.isUsable(atMin))
        assertTrue(HudRenderPolicy.cameraLaneFitUsable(atMin.confidence))
        assertFalse(HudRenderPolicy.cameraLaneFitUsable(justBelow.confidence))
    }

    @Test
    fun `커브 도로 - 잘못된 직선 피팅을 쓰지 않고 폴백하거나 오차를 안전 범위로 제한한다`() {
        for (curve in listOf(-10f, -6f, 6f, 10f)) {
            val lum = drawRoad(curveFrac = curve)
            val fit = GlassesLaneDetector.detect(lum, W, H)
            if (GlassesLaneDetector.isUsable(fit)) {
                // 사용한다면 HUD 레일이 실제 차선에서 크게 벗어나지 않아야 한다
                val g = hudRailFromFit(fit)
                val w = 480f; val h = 640f
                val bottomFrac = HudRenderPolicy.driveArRect(w, h)[3] / h
                val (xl, xr) = trueLaneX(bottomFrac * H, curveFrac = curve)
                val trueBottomHalf = (xr - xl) / 2f / W * w
                val trueShift = ((xl + xr) / 2f - W / 2f) / W * w
                assertTrue("커브 $curve 하단 반폭 ${g[2]} vs 실제 $trueBottomHalf", abs(g[2] - trueBottomHalf) < 12f)
                assertTrue("커브 $curve 중심 이동 ${g[3]} vs 실제 $trueShift", abs(g[3] - trueShift) < 14f)
            }
        }
    }

    @Test
    fun `교차로 직전 정지선·횡단보도 - 차선을 유지하고 교차로 직후 좁아진 차로에 다시 정렬한다`() {
        // 직전: 넓은 교차로(차로 폭 넓음) + 정지선·횡단보도
        val before = drawRoad(bottomLeftFrac = 0.10f, bottomRightFrac = 0.90f, stopLineFrac = 0.80f)
        val fitBefore = GlassesLaneDetector.detect(before, W, H)
        assertTrue("교차로 직전 검출 실패 conf=${fitBefore.confidence}", GlassesLaneDetector.isUsable(fitBefore))
        // 직후: 다시 좁은 차로 — 오른쪽으로 치우친 새 차로
        val after = drawRoad(centerFrac = 0.56f, bottomLeftFrac = 0.30f, bottomRightFrac = 0.82f)
        val fitAfter = GlassesLaneDetector.detect(after, W, H)
        assertTrue("교차로 직후 검출 실패", GlassesLaneDetector.isUsable(fitAfter))
        val gBefore = hudRailFromFit(fitBefore)
        val gAfter = hudRailFromFit(fitAfter)
        assertTrue("교차로 직후 차로가 더 좁다 (${gAfter[2]} < ${gBefore[2]})", gAfter[2] < gBefore[2] * 0.8f)
        // 교차로 후 재정렬 — 오프셋 부호가 새 차로(오른쪽)를 가리킨다
        assertTrue("교차로 후 오프셋 ${fitAfter.centerOffset}", fitAfter.centerOffset > 0.05f)
        // ArMotionSmoother τ450 — 교차로 후 새 정렬로 스윽 따라간다(과도한 오버슈트 없음, 3초 안 95% 수렴)
        val sm = ArMotionSmoother(450f)
        val target = gAfter[3]
        sm.snapTo(gBefore[3], 0L)
        var t = 0L
        var maxOvershoot = 0f
        while (t < 3000L) {
            t += 16L
            val v = sm.update(target, t)
            if (target > gBefore[3]) maxOvershoot = maxOf(maxOvershoot, v - target)
            else maxOvershoot = maxOf(maxOvershoot, target - v)
        }
        assertTrue("오버슈트 $maxOvershoot", maxOvershoot < 0.5f)
        assertTrue("3초 뒤 수렴 ${sm.value} → $target", abs(sm.value - target) < abs(target - gBefore[3]) * 0.05f + 0.05f)
    }

    @Test
    fun `신뢰도 낮은 검출은 레일을 덮지 않는다 - 폴백 기본 레일이 유지된다`() {
        val w = 480f; val h = 640f
        val r = HudRenderPolicy.driveArRect(w, h)
        val baseTop = HudRenderPolicy.driveRailHalfWidth(192f, 0f)
        val baseBottom = HudRenderPolicy.driveRailHalfWidth(192f, 1f)
        // 신뢰도 0.39 → 폴백: 정책의 적용 조건이 false
        assertFalse(HudRenderPolicy.cameraLaneFitUsable(0.39f))
        // 기본 레일이 차량 AR 영역·하단 3분할과 겹치지 않는다
        assertTrue(HudRenderPolicy.driveArClearOfTriple(w, h))
        assertTrue("기본 레일 상단 ${r[1]}·하단 ${r[3]}", r[1] in 0f..h && r[3] <= h && r[1] < r[3])
        // 기본 레일 반폭(사다리꼴)은 위가 좁고 아래가 넓다
        assertEquals(192f * 0.345f, baseTop, 0.01f)
        assertEquals(192f * 0.55f, baseBottom, 0.01f)
        assertTrue(baseBottom > baseTop)
        // detect() 가 차선 없는 평평한 화면을 폴백으로 돌려준다
        val flat = IntArray(W * H) { 50 }
        assertEquals(LaneFitResult.NONE, GlassesLaneDetector.detect(flat, W, H))
    }

    @Test
    fun `3_0초 Ease-In-Out 페이드 - 한 주기 내내 5중 셰브론이 부드럽게 흐르며 경계에서 끊기지 않는다`() {
        val period = HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS
        assertEquals(3000L, period)
        var prev = -1f
        for (ms in 0..3000 step 16) {
            val phase = HudRenderPolicy.arPulsePhase(ms.toLong(), period, true)
            assertTrue(phase in 0f..1f)
            val alphas = (0 until HudRenderPolicy.AR_CHEVRON_COUNT).map {
                ArMotionSmoother.chevronAlpha(phase, it, HudRenderPolicy.AR_CHEVRON_COUNT)
            }
            // 어느 순간에도 모두 꺼지지 않는다 (흐름이 끊겨 보이지 않게)
            assertTrue("phase=$phase 알파 합 ${alphas.sum()}", alphas.sum() > 0.8f)
            // 16ms 전과 비교해 알파 변화는 완만하다 (Ease-In-Out)
            if (prev >= 0f) assertTrue(abs(alphas[0] - prev) < 0.35f)
            prev = alphas[0]
        }
        // 주기 경계 연속: phase 0 직전(2999ms)과 0ms 의 첫 셰브론 알파가 이어진다
        val aEnd = ArMotionSmoother.chevronAlpha(HudRenderPolicy.arPulsePhase(2999L, period, true), 0)
        val aStart = ArMotionSmoother.chevronAlpha(HudRenderPolicy.arPulsePhase(0L, period, true), 0)
        assertTrue(abs(aEnd - aStart) < 0.02f)
        // 양 끝(맨 앞·맨 뒤)은 작고 은은하게, 가운데는 크고 선명하게
        val sizeMid = HudRenderPolicy.chevronSizeFade(ArMotionSmoother.chevronAlpha(0.5f, 0, 1))
        val sizeEnd = HudRenderPolicy.chevronSizeFade(ArMotionSmoother.chevronAlpha(0f, 0, 1))
        assertTrue(sizeMid > sizeEnd)
        assertEquals(0.55f, sizeEnd, 1e-4f)
    }

    @Test
    fun `레일 안 셰브론 - 카메라 차선폭으로 좁아진 레일에서도 셰브론이 레일 밖으로 나가지 않는다`() {
        val lum = drawRoad()
        val fit = GlassesLaneDetector.detect(lum, W, H)
        assertTrue(GlassesLaneDetector.isUsable(fit))
        val g = hudRailFromFit(fit)
        val topHalf = g[1]; val bottomHalf = g[2]
        assertTrue("상단 반폭 $topHalf < 하단 $bottomHalf", topHalf < bottomHalf)
        assertTrue("상단 반폭 $topHalf 가 차선폭(${bottomHalf})보다 좁고 0 이상", topHalf >= 0f)
        for (i in 0..20) {
            val t = i / 20f
            val railAt = HudRenderPolicy.railHalfWidthAt(topHalf, bottomHalf, t)
            assertTrue("t=$t 레일 반폭 $railAt > 0", railAt > 0f)
            // 레일 안에 그리는 셰브론은 railAt*0.86 을 넘지 않는다
            val chevMax = railAt * HudRenderPolicy.CHEVRON_RAIL_MAX_RATIO
            assertTrue(chevMax <= railAt)
        }
        // 레일이 화면 밖으로 나가지 않는다
        val cx = HudRenderPolicy.clampCameraRailCenterX(480f, bottomHalf, 240f + g[3])
        assertTrue(cx - bottomHalf >= 1.99f && cx + bottomHalf <= 478.01f)
    }
}
