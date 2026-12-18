package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v4.0 **코너 카메라 보조 AR — 도로/인도 소실점·기울기 추정기** ([RoadVanishingEstimator]) 테스트.
 * 합성 그레이스케일 이미지(밝은 도로 + 어두운 배경)로 소실점 위치·기울기·신뢰도·±12° 보정을 검증한다.
 */
class RoadVanishingEstimatorV40Test {

    private val W = RoadVanishingEstimator.SAMPLE_W
    private val H = RoadVanishingEstimator.SAMPLE_H

    /** 행 y 의 도로 중심 cx 와 반폭 half 로 합성 이미지(도로 안 210, 밖 60)를 만든다. */
    private fun roadImage(cx: (Int) -> Float, half: (Int) -> Float, w: Int = W, h: Int = H): IntArray {
        val lum = IntArray(w * h)
        for (y in 0 until h) {
            val c = cx(y)
            val hw = half(y)
            for (x in 0 until w) {
                lum[y * w + x] = if (abs(x - c) <= hw) 210 else 60
            }
        }
        return lum
    }

    @Test
    fun `좌우 대칭인 직선 도로는 오프셋과 기울기가 0에 가깝다`() {
        val img = roadImage(
            cx = { W / 2f - 0.5f },
            half = { y -> 6f + (y / H.toFloat()) * 16f }
        )
        val v = RoadVanishingEstimator.estimate(img, W, H)
        assertTrue("신뢰도 ${v.confidence}", v.confidence > 0.5f)
        assertTrue("offsetNorm=${v.offsetNorm}", abs(v.offsetNorm) < 0.08f)
        assertTrue("tiltDeg=${v.tiltDeg}", abs(v.tiltDeg) < 5f)
        assertTrue("대칭 도로 보정은 0 부근", abs(RoadVanishingEstimator.correctionDeg(v)) < 1.0f)
    }

    @Test
    fun `소실점이 오른쪽으로 치우치면 오른쪽 양수 보정이 나온다 - 최대 12도`() {
        val shifted = roadImage(
            cx = { W / 2f - 0.5f + 8f },
            half = { y -> 6f + (y / H.toFloat()) * 10f }
        )
        val v = RoadVanishingEstimator.estimate(shifted, W, H)
        assertTrue("offsetNorm=${v.offsetNorm} 는 0.15~0.4", v.offsetNorm in 0.15f..0.4f)
        val corr = RoadVanishingEstimator.correctionDeg(v)
        assertTrue("보정 $corr 는 양수", corr > 0f)
        assertTrue("보정 $corr 는 12도 이하", corr <= 12f)

        // 왼쪽으로 치우치면 음수
        val leftShift = roadImage(
            cx = { W / 2f - 0.5f - 8f },
            half = { y -> 6f + (y / H.toFloat()) * 10f }
        )
        val vl = RoadVanishingEstimator.estimate(leftShift, W, H)
        assertTrue("offsetNorm=${vl.offsetNorm}", vl.offsetNorm in -0.4f..-0.15f)
        assertTrue(RoadVanishingEstimator.correctionDeg(vl) < 0f)
        assertTrue(RoadVanishingEstimator.correctionDeg(vl) >= -12f)
    }

    @Test
    fun `보정은 항상 ±12도 안으로 제한되고 신뢰도가 낮으면 0이다`() {
        assertEquals(12f, RoadVanishingEstimator.MAX_CORRECTION_DEG, 1e-6f)
        assertEquals(12f, RoadVanishingEstimator.correctionDeg(RoadVanishing(offsetNorm = 1f, confidence = 1f)), 1e-5f)
        assertEquals(12f, RoadVanishingEstimator.correctionDeg(RoadVanishing(offsetNorm = 5f, confidence = 1f)), 1e-5f)
        assertEquals(-12f, RoadVanishingEstimator.correctionDeg(RoadVanishing(offsetNorm = -5f, confidence = 1f)), 1e-5f)
        assertEquals(0f, RoadVanishingEstimator.correctionDeg(RoadVanishing(offsetNorm = 1f, confidence = 0f)), 1e-6f)
        assertEquals(0f, RoadVanishingEstimator.correctionDeg(RoadVanishing(offsetNorm = 1f, confidence = 0.1f)), 1e-6f)
        assertEquals(0f, RoadVanishingEstimator.correctionDeg(RoadVanishing.NONE), 1e-6f)
        assertEquals(0f, RoadVanishingEstimator.correctionDeg(RoadVanishing(Float.NaN, 0f, 1f)), 1e-6f)
    }

    @Test
    fun `평평한 화면이나 너무 작은 배열은 보정 0으로 안전 폴백한다`() {
        val flat = IntArray(W * H) { 120 }
        val v = RoadVanishingEstimator.estimate(flat, W, H)
        assertEquals(RoadVanishing.NONE, v)
        assertEquals(0f, RoadVanishingEstimator.correctionDeg(v), 1e-6f)

        assertEquals(RoadVanishing.NONE, RoadVanishingEstimator.estimate(IntArray(10), 4, 2))
        assertEquals(RoadVanishing.NONE, RoadVanishingEstimator.estimate(IntArray(0), 0, 0))
    }

    @Test
    fun `도로 중심선이 오른쪽으로 기울면 양수 기울기 오프셋이 나온다`() {
        val tilt = roadImage(
            cx = { y -> 22f + (y - H / 2f) * 0.5f },
            half = { _ -> 8f }
        )
        val v = RoadVanishingEstimator.estimate(tilt, W, H)
        assertTrue("기울기 ${v.tiltDeg} 는 양수", v.tiltDeg > 10f)
        assertTrue("기울기 ${v.tiltDeg} 는 30도 이하", v.tiltDeg <= RoadVanishingEstimator.MAX_TILT_DEG)
    }

    @Test
    fun `상대 각도에 보정을 더하면 -180~180 으로 감긴다`() {
        val pos = RoadVanishing(offsetNorm = 0.5f, confidence = 1f) // +6°
        assertEquals(6f, RoadVanishingEstimator.correctionDeg(pos), 1e-4f)
        assertEquals(16f, RoadVanishingEstimator.applyCorrection(10f, pos), 1e-4f)
        // 175 + 6 = 181 → -179
        assertEquals(-179f, RoadVanishingEstimator.applyCorrection(175f, pos), 1e-3f)
        // -175 - 6 = -181 → 179
        val neg = RoadVanishing(offsetNorm = -0.5f, confidence = 1f)
        assertEquals(179f, RoadVanishingEstimator.applyCorrection(-175f, neg), 1e-3f)
        // 직접 오프셋도 ±12 로 제한
        assertEquals(12f, RoadVanishingEstimator.applyOffsetDeg(0f, 50f), 1e-4f)
        assertEquals(-12f, RoadVanishingEstimator.applyOffsetDeg(0f, -50f), 1e-4f)
        assertEquals(0f, RoadVanishingEstimator.applyOffsetDeg(10f, Float.NaN), 1e-4f)
    }

    @Test
    fun `그레이스케일 다운샘플은 크기와 값을 유지한다`() {
        val src = IntArray(128 * 96) { i -> (i % 256) }
        val small = RoadVanishingEstimator.downsample(src, 128, 96)
        assertEquals(RoadVanishingEstimator.SAMPLE_W * RoadVanishingEstimator.SAMPLE_H, small.size)
        assertTrue(small.all { it in 0..255 })
        // (0,0) → 원본 (0,0)
        assertEquals(src[0], small[0])
        // 잘못된 크기는 빈 배열
        assertEquals(0, RoadVanishingEstimator.downsample(IntArray(4), 0, 2).size)
    }
}
