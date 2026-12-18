package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * v4.3 **안경 카메라 차선 정렬** — 합성 차선 이미지로 [GlassesLaneDetector] 와
 * [GlassesLaneCameraPolicy] 를 검증한다.
 */
class GlassesLaneDetectorTest {

    /**
     * 합성 전방 도로 프레임: 어두운 노면 위에 소실점([horizonFrac], 가로 [centerFrac])을 향해 모이는 좌·우 흰 차선.
     * 두 차선은 소실점에서 만나고([centerFrac]), 화면 아래(y=h-1)에서 각각 [bottomLeftFrac]·[bottomRightFrac] 이 된다.
     */
    private fun drawLane(
        w: Int = GlassesLaneDetector.SAMPLE_W,
        h: Int = GlassesLaneDetector.SAMPLE_H,
        horizonFrac: Float = 0.42f,
        centerFrac: Float = 0.50f,
        bottomLeftFrac: Float = 0.18f,
        bottomRightFrac: Float = 0.82f,
        road: Int = 40,
        line: Int = 235,
        lineWidth: Int = 2
    ): IntArray {
        val lum = IntArray(w * h) { road }
        val yV = horizonFrac * h
        val yStart = maxOf(1, floor(yV).toInt() + 1)
        for (y in yStart until h) {
            val t = ((y - yV) / ((h - 1) - yV)).coerceIn(0f, 1f)
            val xl = (centerFrac + (bottomLeftFrac - centerFrac) * t) * w
            val xr = (centerFrac + (bottomRightFrac - centerFrac) * t) * w
            paintLine(lum, w, h, y, xl, lineWidth, line)
            paintLine(lum, w, h, y, xr, lineWidth, line)
        }
        return lum
    }

    private fun paintLine(lum: IntArray, w: Int, h: Int, y: Int, x: Float, width: Int, value: Int) {
        if (y !in 0 until h) return
        val cx = x.roundToInt()
        val lo = cx - width / 2
        for (x0 in lo until lo + width) {
            if (x0 in 0 until w) lum[y * w + x0] = value
        }
    }

    @Test
    fun `중앙 정렬 합성 차선에서 소실점 높이 - 상하단 반폭 - 중심을 추정한다`() {
        val w = GlassesLaneDetector.SAMPLE_W
        val h = GlassesLaneDetector.SAMPLE_H
        val lum = drawLane(w = w, h = h, horizonFrac = 0.42f)
        val r = GlassesLaneDetector.detect(lum, w, h)

        assertTrue("신뢰도 ${r.confidence} 는 0.40 이상이어야 한다", GlassesLaneDetector.isUsable(r))
        assertTrue("신뢰도 ${r.confidence}", r.confidence >= GlassesLaneDetector.MIN_CONFIDENCE)
        // 소실점 높이 ≈ 0.42
        assertEquals("소실점 높이 ${r.horizonYFrac}", 0.42f, r.horizonYFrac, 0.07f)
        // 하단 반폭: (0.82-0.18)/2 = 0.32 (프레임 폭 대비)
        assertEquals("하단 반폭 ${r.bottomHalfWidthFrac}", 0.32f, r.bottomHalfWidthFrac, 0.06f)
        // 상단 반폭: 소실점 바로 아래이므로 하단보다 확실히 좁다
        assertTrue("상단 반폭 ${r.topHalfWidthFrac} < 하단 반폭 ${r.bottomHalfWidthFrac}",
            r.topHalfWidthFrac > 0.02f && r.topHalfWidthFrac < r.bottomHalfWidthFrac * 0.75f)
        // 중심은 화면 가운데
        assertTrue("중심 오프셋 ${r.centerOffset}", abs(r.centerOffset) < 0.12f)
        // 값 범위
        assertTrue(r.horizonYFrac in 0f..1f && r.centerOffset in -1f..1f)
    }

    @Test
    fun `차로가 화면 오른쪽으로 치우치면 중심 오프셋이 양수로 나온다`() {
        val w = GlassesLaneDetector.SAMPLE_W
        val h = GlassesLaneDetector.SAMPLE_H
        val centered = drawLane(w = w, h = h)
        val shifted = drawLane(w = w, h = h, centerFrac = 0.58f, bottomLeftFrac = 0.26f, bottomRightFrac = 0.90f)

        val rc = GlassesLaneDetector.detect(centered, w, h)
        val rs = GlassesLaneDetector.detect(shifted, w, h)
        assertTrue(GlassesLaneDetector.isUsable(rs))
        assertTrue("오른쪽 치우침 ${rs.centerOffset} > 중앙 ${rc.centerOffset}", rs.centerOffset > rc.centerOffset + 0.12f)
        assertTrue("오른쪽 치우침은 양수여야 한다 (${rs.centerOffset})", rs.centerOffset > 0.1f)
        // 반폭은 비슷하게 유지된다(같은 차선 폭 0.64)
        assertEquals(rc.bottomHalfWidthFrac, rs.bottomHalfWidthFrac, 0.07f)
    }

    @Test
    fun `좁은 차선은 하단 반폭이 더 작게 추정된다`() {
        val w = GlassesLaneDetector.SAMPLE_W
        val h = GlassesLaneDetector.SAMPLE_H
        val wide = drawLane(w = w, h = h)
        val narrow = drawLane(w = w, h = h, bottomLeftFrac = 0.28f, bottomRightFrac = 0.72f)

        val rw = GlassesLaneDetector.detect(wide, w, h)
        val rn = GlassesLaneDetector.detect(narrow, w, h)
        assertTrue(GlassesLaneDetector.isUsable(rn))
        assertTrue("좁은 차선 ${rn.bottomHalfWidthFrac} < 넓은 차선 ${rw.bottomHalfWidthFrac}",
            rn.bottomHalfWidthFrac < rw.bottomHalfWidthFrac - 0.03f)
    }

    @Test
    fun `소실점이 아래에 있으면 소실점 높이가 커진다`() {
        val w = GlassesLaneDetector.SAMPLE_W
        val h = GlassesLaneDetector.SAMPLE_H
        val high = drawLane(w = w, h = h, horizonFrac = 0.36f)
        val low = drawLane(w = w, h = h, horizonFrac = 0.52f)
        val rh = GlassesLaneDetector.detect(high, w, h)
        val rl = GlassesLaneDetector.detect(low, w, h)
        assertTrue(GlassesLaneDetector.isUsable(rh) && GlassesLaneDetector.isUsable(rl))
        assertTrue("아래 소실점 ${rl.horizonYFrac} > 위 소실점 ${rh.horizonYFrac}", rl.horizonYFrac > rh.horizonYFrac + 0.05f)
    }

    @Test
    fun `차선이 없는 평평한 화면이나 수렴하지 않는 선은 신뢰도가 낮아 사용하지 않는다`() {
        val w = GlassesLaneDetector.SAMPLE_W
        val h = GlassesLaneDetector.SAMPLE_H
        // 평평한 노면
        val flat = IntArray(w * h) { 60 }
        val rf = GlassesLaneDetector.detect(flat, w, h)
        assertFalse(GlassesLaneDetector.isUsable(rf))
        assertEquals(0f, rf.confidence, 1e-6f)

        // 수렴하지 않는 평행한 두 밝은 기둥(차선이 아니다)
        val parallel = IntArray(w * h) { 40 }
        for (y in 0 until h) {
            paintLine(parallel, w, h, y, 0.20f * w, 2, 235)
            paintLine(parallel, w, h, y, 0.80f * w, 2, 235)
        }
        val rp = GlassesLaneDetector.detect(parallel, w, h)
        assertFalse("평행선은 차선으로 쓰지 않는다 (conf ${rp.confidence})", GlassesLaneDetector.isUsable(rp))

        // 너무 작은 배열
        assertEquals(LaneFitResult.NONE, GlassesLaneDetector.detect(IntArray(10), 2, 5))
    }

    @Test
    fun `downsample 과 sanitize - isUsable 는 이상한 값을 NONE 으로 폴백한다`() {
        val w = GlassesLaneDetector.SAMPLE_W
        val h = GlassesLaneDetector.SAMPLE_H
        val big = drawLane(w = w * 2, h = h * 2)
        val small = GlassesLaneDetector.downsample(big, w * 2, h * 2, w, h)
        assertEquals(w * h, small.size)
        val r = GlassesLaneDetector.detect(small, w, h)
        assertTrue(GlassesLaneDetector.isUsable(r))

        assertTrue(GlassesLaneDetector.sanitize(null) === LaneFitResult.NONE)
        assertEquals(LaneFitResult.NONE.confidence, GlassesLaneDetector.sanitize(
            LaneFitResult(0.4f, 0.1f, 0.2f, 0f, confidence = 0.39f)).confidence, 1e-6f)
        val ok = GlassesLaneDetector.sanitize(LaneFitResult(0.5f, 0.1f, 0.3f, 2f, confidence = 0.8f))
        assertEquals(1f, ok.centerOffset, 1e-6f)
        // 상단 반폭이 하단보다 크면 실패
        assertEquals(0f, GlassesLaneDetector.sanitize(LaneFitResult(0.4f, 0.3f, 0.2f, 0f, 0.8f)).confidence, 1e-6f)
        // NaN
        assertFalse(GlassesLaneDetector.isUsable(LaneFitResult(Float.NaN, 0.1f, 0.2f, 0f, 0.9f)))
        assertFalse(GlassesLaneDetector.isUsable(LaneFitResult(0.4f, 0.1f, 0.2f, 0f, 0.39f)))
    }

    @Test
    fun `안경 카메라 추적 정책 - 1_8초 간격 - 카메라 보조 AR ON 과 주행 중에만 동작한다`() {
        assertTrue(GlassesLaneCameraPolicy.SNAPSHOT_INTERVAL_MS in 1500L..2000L)
        assertEquals(1800L, GlassesLaneCameraPolicy.SNAPSHOT_INTERVAL_MS)

        assertTrue(GlassesLaneCameraPolicy.shouldScan(true, true, false, true, true))
        assertFalse("카메라 보조 AR OFF", GlassesLaneCameraPolicy.shouldScan(false, true, false, true, true))
        assertFalse("도보·정차(주행 아님)", GlassesLaneCameraPolicy.shouldScan(true, false, false, true, true))
        assertFalse("실내 주차장", GlassesLaneCameraPolicy.shouldScan(true, true, true, true, true))
        assertFalse("권한 없음", GlassesLaneCameraPolicy.shouldScan(true, true, false, false, true))
        assertFalse("카메라 미지원", GlassesLaneCameraPolicy.shouldScan(true, true, false, true, false))

        // 스냅샷 간격
        assertTrue(GlassesLaneCameraPolicy.dueForSnapshot(0L, 10_000L))
        assertFalse(GlassesLaneCameraPolicy.dueForSnapshot(10_000L, 11_000L))
        assertTrue(GlassesLaneCameraPolicy.dueForSnapshot(10_000L, 11_800L))
        // 오래된 추정은 폐기
        assertTrue(GlassesLaneCameraPolicy.isStale(0L, 1000L))
        assertFalse(GlassesLaneCameraPolicy.isStale(10_000L, 15_000L))
        assertTrue(GlassesLaneCameraPolicy.isStale(10_000L, 16_001L))
        // 주행을 벗어나면 8초 뒤 카메라를 닫는다
        assertFalse(GlassesLaneCameraPolicy.shouldRelease(0L, 999_999L))
        assertFalse(GlassesLaneCameraPolicy.shouldRelease(10_000L, 15_000L))
        assertTrue(GlassesLaneCameraPolicy.shouldRelease(10_000L, 18_000L))

        // 저해상도 YUV 크기 선택
        assertEquals(2, GlassesLaneCameraPolicy.pickSmallestIndex(listOf(640, 320, 160), listOf(480, 240, 120)))
        assertEquals(-1, GlassesLaneCameraPolicy.pickSmallestIndex(emptyList(), emptyList()))
    }
}
