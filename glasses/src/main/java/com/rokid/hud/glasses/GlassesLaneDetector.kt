package com.rokid.hud.glasses

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * v4.3: 안경 전방 카메라 프레임에서 추정한 **실제 차선 정렬 값**.
 *
 * - [horizonYFrac] 소실점(좌·우 차선이 만나는 점)의 세로 위치 — 0(화면 위) ~ 1(화면 아래).
 * - [topHalfWidthFrac] 레일 상단(먼 쪽) 반폭 / 프레임 폭 — 소실점 바로 아래에서 잰 차선 반폭.
 * - [bottomHalfWidthFrac] 레일 하단(가까운 쪽) 반폭 / 프레임 폭.
 * - [centerOffset] 차로 중심 오프셋 -1..1 (오른쪽 +, 화면 중심 기준, [GlassesLaneDetector.BOTTOM_SAMPLE_ROW_FRAC] 행 기준).
 * - [confidence] 0..1 — [GlassesLaneDetector.MIN_CONFIDENCE] (0.40) 이상이면 유효.
 * - [halfWidthSlopeFrac] v4.4: 소실점 아래로 1(프레임 높이 비율) 내려갈 때 차선 반폭이 늘어나는 비율
 *   (프레임 폭 대비). 직선 피팅에서 구한 값이라 **어느 높이 y 에서든** 반폭 = `slope · (y/h − horizonYFrac)`
 *   로 정확히 계산할 수 있다 — HUD 레일의 실제 상·하단 y 에서 차선폭과 일치시키는 데 쓴다.
 * - [vanishingXOffset] v4.4: 소실점의 가로 위치가 화면 중심에서 벗어난 정도(-1..1, 오른쪽 +).
 *   차로 중심선은 이 소실점에서 표본 행의 중심([centerOffset])까지 뻗으므로, 어느 높이의 중심도
 *   `vx + (centerOffset − vx)·(y/h − 소실점)/(표본행 − 소실점)` 로 정확히 구한다.
 */
data class LaneFitResult(
    val horizonYFrac: Float = 0.45f,
    val topHalfWidthFrac: Float = 0f,
    val bottomHalfWidthFrac: Float = 0f,
    val centerOffset: Float = 0f,
    val confidence: Float = 0f,
    val halfWidthSlopeFrac: Float = 0f,
    val vanishingXOffset: Float = 0f
) {
    companion object {
        val NONE = LaneFitResult(0.45f, 0f, 0f, 0f, 0f)
    }
}

/**
 * v4.3: **안경 카메라 차선 정렬 — 순수 경량 차선 검출기**.
 *
 * 사용자 요청(2026-12-18): *"v4.2 차량 시뮬레이션 영상의 사다리꼴 레일이 실제 차선과 맞지 않는다 —
 * 안경 카메라로 전방을 찍어 실제 차선 라인에 맞출 것"*.
 *
 * 안드로이드 API 에 의존하지 않는 순수 배열 연산이라 JVM 단위 테스트로 검증한다.
 * 입력은 카메라 Y(휘도) 평면을 줄인 그레이스케일 배열(`lum[y * w + x]`, 0..255)이다.
 *
 * 방법:
 *  1. 화면 아래쪽([ROW_TOP_FRAC]~[ROW_BOTTOM_FRAC])의 각 행에서 왼쪽 절반·오른쪽 절반의 가장 강한
 *     수직 에지(`|L(x+1)-L(x-1)|`)를 차선 경계 후보로 찾는다(가중치 = 두 에지 강도 중 작은 값).
 *  2. 후보 (y, lx, rx) 를 좌·우 각각 가중 최소제곱 직선 `x = a·y + b` 로 피팅하고 이상치는 2회 걸러낸다.
 *  3. 두 직선이 만나는 소실점 y = (bR−bL)/(aL−aR) → [LaneFitResult.horizonYFrac].
 *  4. 소실점 바로 아래(상단 표본 행)와 화면 아래(하단 표본 행)에서 차선 폭의 절반을 재어
 *     [LaneFitResult.topHalfWidthFrac]·[LaneFitResult.bottomHalfWidthFrac], 아래 행 차로 중심의
 *     화면 중심 대비 오프셋을 [LaneFitResult.centerOffset] 으로 돌려준다.
 *  5. 에지가 약하거나 직선이 수렴하지 않으면 신뢰도 0 폴백 → 안경은 기존 폰 보정/기본 레일로 그린다.
 */
object GlassesLaneDetector {

    /** 이 신뢰도 이상이면 차선 정렬값을 HUD 레일에 적용한다 */
    const val MIN_CONFIDENCE = 0.40f
    /** 분석용으로 줄여 쓰는 그레이스케일 배열 크기 */
    const val SAMPLE_W = 96
    const val SAMPLE_H = 72
    /** 차선 에지를 찾을 행 범위(화면 위 = 먼 곳, 아래 = 가까운 곳) */
    const val ROW_TOP_FRAC = 0.30f
    const val ROW_BOTTOM_FRAC = 0.96f
    /** 수직 에지로 인정하는 최소 밝기 변화(0..255) */
    const val MIN_EDGE = 16
    /** 레일 상단 표본 행 — 소실점에서 화면 아래까지 깊이의 이 비율만큼 내려온 행 */
    const val TOP_SAMPLE_DEPTH_FRAC = 0.22f
    /** 레일 하단 표본 행 — 화면 높이의 이 비율(가까운 쪽) */
    const val BOTTOM_SAMPLE_ROW_FRAC = 0.95f
    /** 직선 피팅에서 이 비율(화면 폭 대비)보다 멀리 벗어난 행은 이상치로 버린다 */
    const val MAX_RESIDUAL_FRAC = 0.10f
    /** 두 차선 경계 사이 폭이 이 비율(화면 폭 대비)보다 좁은 소실점 바로 아래 행은 버린다(양자화 오차 큼) */
    const val MIN_LANE_WIDTH_FRAC = 0.12f
    /** 소실점 허용 범위(화면 높이 대비) — 밖이면 수렴 실패로 본다 */
    const val MIN_HORIZON_FRAC = -0.25f
    const val MAX_HORIZON_FRAC = 0.80f
    /** 차선 반폭 허용 범위(프레임 폭 대비) */
    const val MIN_HALF_WIDTH_FRAC = 0.02f
    const val MAX_HALF_WIDTH_FRAC = 0.50f
    /** 기울기가 이보다 완만하지 않으면(수렴하지 않으면) 실패 */
    const val MIN_CONVERGENCE = 1e-4f

    /**
     * 휘도 배열에서 차선 정렬값을 추정한다.
     * 배열이 너무 작거나 차선이 없으면 [LaneFitResult.NONE](신뢰도 0)을 돌려준다.
     */
    fun detect(lum: IntArray, w: Int, h: Int): LaneFitResult {
        if (w < 16 || h < 12 || lum.size < w * h) return LaneFitResult.NONE
        val yTop = max(1, floor(h * ROW_TOP_FRAC).toInt())
        val yBottom = min(h - 2, floor(h * ROW_BOTTOM_FRAC).toInt())
        if (yBottom <= yTop) return LaneFitResult.NONE
        val half = w / 2
        val centerX = (w - 1) / 2.0
        val totalRows = yBottom - yTop + 1

        // 1) 행별 좌·우 최강 수직 에지
        val ys = FloatArray(totalRows)
        val lxs = FloatArray(totalRows)
        val rxs = FloatArray(totalRows)
        val ws = FloatArray(totalRows)
        var n = 0
        for (y in yTop..yBottom) {
            val off = y * w
            var lx = -1
            var lv = MIN_EDGE
            var x = 1
            while (x < half) {
                val v = abs(lum[off + x + 1] - lum[off + x - 1])
                if (v > lv) {
                    lv = v
                    lx = x
                }
                x++
            }
            var rx = -1
            var rv = MIN_EDGE
            x = half
            while (x < w - 1) {
                val v = abs(lum[off + x + 1] - lum[off + x - 1])
                if (v > rv) {
                    rv = v
                    rx = x
                }
                x++
            }
            if (lx < 0 || rx < 0 || rx <= lx) continue
            if (rx - lx < w * MIN_LANE_WIDTH_FRAC) continue
            ys[n] = y.toFloat()
            // v4.4: 픽셀 정수 에지 대신 그 주변 밝은 차선 화소의 무게중심(서브픽셀)을 쓴다 —
            //       96px 샘플에서 1px 양자화 오차가 HUD 480px 에서 7px 중심 편향으로 커지던 문제 수정
            lxs[n] = subpixelLineCenter(lum, off, w, lx, 1, half - 1)
            rxs[n] = subpixelLineCenter(lum, off, w, rx, half, w - 2)
            ws[n] = min(lv, rv).toFloat()
            n++
        }
        if (n < 6) return LaneFitResult.NONE

        // 2) 좌·우 직선 가중 최소제곱 피팅 + 이상치 2회 제거
        var left = weightedFit(ys, lxs, ws, n) ?: return LaneFitResult.NONE
        var right = weightedFit(ys, rxs, ws, n) ?: return LaneFitResult.NONE
        val maxResidual = max(2.0f, w * MAX_RESIDUAL_FRAC)
        var kept = n
        for (pass in 0 until 2) {
            var m = 0
            for (i in 0 until n) {
                val y = ys[i]
                val resL = abs((left[0] * y + left[1]) - lxs[i])
                val resR = abs((right[0] * y + right[1]) - rxs[i])
                if (resL <= maxResidual && resR <= maxResidual) {
                    ys[m] = y
                    lxs[m] = lxs[i]
                    rxs[m] = rxs[i]
                    ws[m] = ws[i]
                    m++
                }
            }
            if (m < 6) return LaneFitResult.NONE
            kept = m
            left = weightedFit(ys, lxs, ws, kept) ?: return LaneFitResult.NONE
            right = weightedFit(ys, rxs, ws, kept) ?: return LaneFitResult.NONE
        }
        val aL = left[0].toDouble()
        val bL = left[1].toDouble()
        val aR = right[0].toDouble()
        val bR = right[1].toDouble()

        // 3) 소실점 — 두 직선이 만나는 y. 화면 좌표(y 아래로 증가)에서 왼쪽 차선은 아래로 갈수록
        //    왼쪽으로(aL<0), 오른쪽 차선은 오른쪽으로(aR>0) 벌어지므로 (aR - aL) > 0 이다.
        val denom = aR - aL
        if (denom <= MIN_CONVERGENCE) return LaneFitResult.NONE
        val yV = (bL - bR) / denom
        val hz = (yV / h).toFloat()
        if (!hz.isFinite() || hz < MIN_HORIZON_FRAC || hz > MAX_HORIZON_FRAC) return LaneFitResult.NONE
        // 아래로 갈수록 폭이 넓어져야 한다: (aR - aL) > 0
        if (aR - aL <= MIN_CONVERGENCE) return LaneFitResult.NONE

        val yVClamped = yV.coerceIn(0.0, h * MAX_HORIZON_FRAC.toDouble())
        val rTop = (yVClamped + TOP_SAMPLE_DEPTH_FRAC.toDouble() * (h - yVClamped))
            .coerceIn(yTop.toDouble(), (h - 2).toDouble())
        val rBottom = maxOf(rTop, (h * BOTTOM_SAMPLE_ROW_FRAC.toDouble()).coerceIn(yTop.toDouble(), (h - 2).toDouble()))
        val wTop = widthAt(aL, bL, aR, bR, rTop)
        val wBottom = widthAt(aL, bL, aR, bR, rBottom)
        if (wTop <= 0.0 || wBottom <= 0.0 || wBottom <= wTop) return LaneFitResult.NONE

        // 4) 반폭(프레임 폭 대비) · 중심 오프셋
        val topHalf = ((wTop / 2.0) / w).toFloat()
        val bottomHalf = ((wBottom / 2.0) / w).toFloat()
        val centerBottom = ((aL * rBottom + bL) + (aR * rBottom + bR)) / 2.0
        val centerOffset = ((centerBottom - centerX) / (w / 2.0)).toFloat().coerceIn(-1f, 1f)

        // 5) 신뢰도 — 표본 커버리지 · 에지 강도 · 피팅 잔차 · 차선 폭 정합성
        var sumW = 0.0
        var sumRes = 0.0
        for (i in 0 until kept) {
            sumW += ws[i]
            val y = ys[i]
            sumRes += abs((left[0] * y + left[1]) - lxs[i]).toDouble()
            sumRes += abs((right[0] * y + right[1]) - rxs[i]).toDouble()
        }
        val coverage = (kept.toFloat() / totalRows.coerceAtLeast(1)).coerceIn(0f, 1f)
        val strength = ((sumW / kept) / 255.0).toFloat().coerceIn(0f, 1f)
        val meanRes = (sumRes / (kept * 2)).toFloat()
        val fitQ = (1f - meanRes / maxResidual).coerceIn(0f, 1f)
        val widthOk = topHalf in MIN_HALF_WIDTH_FRAC..MAX_HALF_WIDTH_FRAC &&
            bottomHalf in MIN_HALF_WIDTH_FRAC..MAX_HALF_WIDTH_FRAC &&
            topHalf <= bottomHalf * 0.95f
        if (!widthOk) return LaneFitResult.NONE
        val confidence = (coverage * (0.40f + 0.60f * strength) * (0.45f + 0.55f * fitQ)).coerceIn(0f, 1f)
        if (confidence < 0.01f) return LaneFitResult.NONE
        // v4.4: 직선 기울기로 '높이 비율 1당 반폭 비율'을 구한다 — 어느 y 에서든 반폭을 정확히 계산
        val rbFrac = (rBottom / h).toFloat()
        val slopeFrac = if (rbFrac > hz + 1e-3f) (bottomHalf / (rbFrac - hz)).coerceIn(0f, 4f) else 0f
        // v4.4: 소실점 가로 위치 — 벗어난 화면/차로에서도 어느 높이의 차로 중심을 정확히 구한다
        val xV = aL * yV + bL
        val vxOff = ((xV - centerX) / (w / 2.0)).toFloat().coerceIn(-1f, 1f)
        return LaneFitResult(
            horizonYFrac = hz.coerceIn(0f, 1f),
            topHalfWidthFrac = topHalf,
            bottomHalfWidthFrac = bottomHalf,
            centerOffset = centerOffset,
            confidence = confidence,
            halfWidthSlopeFrac = slopeFrac,
            vanishingXOffset = vxOff
        )
    }

    /** 차선 정렬값을 안전 범위로 정리한다 — 이상한 값은 실패(NONE). */
    fun sanitize(r: LaneFitResult?): LaneFitResult {
        if (r == null) return LaneFitResult.NONE
        if (!r.horizonYFrac.isFinite() || !r.topHalfWidthFrac.isFinite() ||
            !r.bottomHalfWidthFrac.isFinite() || !r.centerOffset.isFinite() || !r.confidence.isFinite()
        ) return LaneFitResult.NONE
        if (r.confidence < MIN_CONFIDENCE) return LaneFitResult.NONE
        val top = r.topHalfWidthFrac.coerceIn(0f, MAX_HALF_WIDTH_FRAC)
        val bottom = r.bottomHalfWidthFrac.coerceIn(0f, MAX_HALF_WIDTH_FRAC)
        if (bottom <= 0f || top <= 0f || top > bottom) return LaneFitResult.NONE
        val hz = r.horizonYFrac.coerceIn(0f, 1f)
        val slope = if (r.halfWidthSlopeFrac.isFinite() && r.halfWidthSlopeFrac > 0f) {
            r.halfWidthSlopeFrac.coerceIn(0f, 4f)
        } else {
            // v4.4: 예전 결과(slope 없음)는 아래 표본의 반폭에서 기울기를 복원한다
            (bottom / (BOTTOM_SAMPLE_ROW_FRAC - hz).coerceAtLeast(0.02f)).coerceIn(0f, 4f)
        }
        return LaneFitResult(
            horizonYFrac = hz,
            topHalfWidthFrac = top,
            bottomHalfWidthFrac = bottom,
            centerOffset = r.centerOffset.coerceIn(-1f, 1f),
            confidence = r.confidence.coerceIn(0f, 1f),
            halfWidthSlopeFrac = slope,
            vanishingXOffset = if (r.vanishingXOffset.isFinite()) r.vanishingXOffset.coerceIn(-1f, 1f) else 0f
        )
    }

    /** HUD 에 적용할 만큼 유효한(신뢰도 ≥ [MIN_CONFIDENCE]) 추정인가. */
    fun isUsable(r: LaneFitResult?): Boolean =
        r != null && r.confidence.isFinite() && r.confidence >= MIN_CONFIDENCE && sanitize(r) !== LaneFitResult.NONE

    /** 그레이스케일 원본(sw×sh)을 dw×dh 로 최근접 샘플링해 줄인다(카메라 Y 평면 → 분석 배열). */
    fun downsample(src: IntArray, sw: Int, sh: Int, dw: Int = SAMPLE_W, dh: Int = SAMPLE_H): IntArray {
        if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0 || src.size < sw * sh) return IntArray(0)
        val out = IntArray(dw * dh)
        for (y in 0 until dh) {
            val sy = (y * sh / dh).coerceIn(0, sh - 1)
            for (x in 0 until dw) {
                val sx = (x * sw / dw).coerceIn(0, sw - 1)
                out[y * dw + x] = src[sy * sw + sx].coerceIn(0, 255)
            }
        }
        return out
    }

    /**
     * v4.4: 에지 피크 [peakX] 주변 ±[SUB_WINDOW] 화소에서 밝은 차선 화소의 무게중심(서브픽셀)을 구한다.
     * 창 안의 가장 어두운 값을 바탕(노면)으로 보고, 그보다 밝은 만큼을 가중치로 쓴다.
     * 창에 밝은 화소가 없으면(에지가 약하면) [peakX] 그대로.
     */
    private fun subpixelLineCenter(lum: IntArray, off: Int, w: Int, peakX: Int, lo: Int, hi: Int): Float {
        val a = max(lo, peakX - SUB_WINDOW)
        val b = min(hi, peakX + SUB_WINDOW)
        if (b < a) return peakX.toFloat()
        var base = 255
        for (x in a..b) {
            val v = lum[off + x]
            if (v < base) base = v
        }
        var sw = 0f
        var sx = 0f
        for (x in a..b) {
            val wgt = (lum[off + x] - base).coerceAtLeast(0).toFloat()
            if (wgt <= 0f) continue
            sw += wgt
            sx += wgt * x
        }
        if (sw <= 0f) return peakX.toFloat()
        return sx / sw
    }

    /** v4.4: 서브픽셀 무게중심을 재는 창 반경(샘플 화소) */
    const val SUB_WINDOW = 3

    /** 가중 최소제곱 직선 `x = a·y + b` → [a, b]. 표본이 부족하거나 퇴화하면 null. */
    private fun weightedFit(ys: FloatArray, xs: FloatArray, ws: FloatArray, count: Int): FloatArray? {
        var sw = 0f
        var sy = 0f
        var sx = 0f
        var syy = 0f
        var sxy = 0f
        for (i in 0 until count) {
            val w = ws[i]
            if (w <= 0f) continue
            val y = ys[i]
            val x = xs[i]
            sw += w
            sy += w * y
            sx += w * x
            syy += w * y * y
            sxy += w * y * x
        }
        if (sw <= 0f) return null
        val den = sw * syy - sy * sy
        if (abs(den) < 1e-6f) return null
        val a = (sw * sxy - sy * sx) / den
        val b = (sx - a * sy) / sw
        if (!a.isFinite() || !b.isFinite()) return null
        return floatArrayOf(a, b)
    }

    private fun widthAt(aL: Double, bL: Double, aR: Double, bR: Double, y: Double): Double =
        ((aR * y + bR) - (aL * y + bL))
}
