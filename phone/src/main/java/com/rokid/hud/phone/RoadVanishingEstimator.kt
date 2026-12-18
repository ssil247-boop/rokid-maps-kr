package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max

/**
 * v4.0: **코너 카메라 보조 AR — 도로/인도 소실점·기울기 경량 추정기**.
 *
 * 사용자 요청(2026-12-18): *"회전/코너 전방 50m 안에서만 2~3초 간격 저주기 전방 카메라 스냅샷을 받아
 * 도로/인도 소실점·기울기 오프셋을 계산하고 AR 상대 각도에 미세 보정(±12°)을 더한다"*.
 *
 * 안드로이드 API 에 의존하지 않는 순수 배열 연산이라 JVM 단위 테스트로 검증한다.
 * 입력은 카메라 Y(휘도) 평면을 줄인 그레이스케일 배열(`lum[y * w + x]`, 0..255)이다.
 *
 * 방법:
 *  - 화면 가운데 띠([ROW_BAND_TOP_FRAC]..[ROW_BAND_BOTTOM_FRAC])의 각 행에서
 *    좌우 절반의 가장 강한 수직 에지(밝기 변화 |L(x+1)-L(x-1)| ≥ [MIN_EDGE]) 위치를 찾아
 *    두 경계의 가운데(도로/인도의 중심선)를 구한다.
 *  - 행별 중심의 가중 평균이 소실점의 x 위치다. 화면 중심에서 벗어난 정도를 -1..1 로 정규화한다(오른쪽 +).
 *  - 행별 중심의 기울기(dx/dy)로 기울기 오프셋(도)을 구한다.
 *  - 에지가 너무 약하거나 대칭이 뚜렷하지 않으면 신뢰도를 낮춰 보정을 0에 가깝게 한다(안전 폴백).
 */
data class RoadVanishing(
    /** 소실점의 화면 중심 대비 수평 오프셋(-1..1, 오른쪽 +) */
    val offsetNorm: Float = 0f,
    /** 도로 중심선의 기울기(도) — 오른쪽으로 기울면 + */
    val tiltDeg: Float = 0f,
    /** 추정 신뢰도(0..1) — 에지가 약하면 0 */
    val confidence: Float = 0f
) {
    companion object {
        val NONE = RoadVanishing(0f, 0f, 0f)
    }
}

/**
 * v4.1: 교차로 통과 후 카메라 프레임에서 추정한 **차선폭 비율·차로 중심 오프셋**.
 * - [widthScale] 0.75~1.25 (1.0 = 기준 차선폭)
 * - [centerOffset] -1..1 (오른쪽 +, 0 = 화면 중심)
 * - [confidence] 0..1 — 낮으면 [IDENTITY] 로 폴백한다.
 */
data class LaneGeometry(
    val widthScale: Float = 1f,
    val centerOffset: Float = 0f,
    val confidence: Float = 0f
) {
    companion object {
        val IDENTITY = LaneGeometry(1f, 0f, 0f)
    }
}

object RoadVanishingEstimator {

    /** AR 상대 각도에 더하는 미세 보정의 최대 크기(도) */
    const val MAX_CORRECTION_DEG = 12f
    /** 수직 에지로 인정하는 최소 밝기 변화(0..255) */
    const val MIN_EDGE = 24
    /** 분석할 행 띠의 위·아래 비율(화면 위 = 먼 곳, 아래 = 가까운 곳) */
    const val ROW_BAND_TOP_FRAC = 0.20f
    const val ROW_BAND_BOTTOM_FRAC = 0.80f
    /** 신뢰도가 이보다 낮으면 보정을 적용하지 않는다(평평한 화면·노이즈 폴백) */
    const val MIN_CONFIDENCE = 0.15f
    /** 기울기 오프셋 상한(도) */
    const val MAX_TILT_DEG = 30f
    /** 카메라 프레임을 줄여 분석할 크기 */
    const val SAMPLE_W = 64
    const val SAMPLE_H = 48
    /** v4.1: 기준 차선폭(화면 폭 대비 비율) — 이 값이면 widthScale = 1.0 */
    const val REF_LANE_WIDTH_FRAC = 0.55f
    /** v4.1: 차선폭 비율 허용 범위 */
    const val MIN_LANE_WIDTH_SCALE = 0.75f
    const val MAX_LANE_WIDTH_SCALE = 1.25f
    /** v4.1: 차로 중심 오프셋 허용 범위 */
    const val MAX_LANE_CENTER_OFFSET = 1f

    /**
     * 휘도 배열에서 소실점·기울기를 추정한다.
     * 배열이 너무 작거나 값이 모두 같으면 [RoadVanishing.NONE].
     */
    fun estimate(lum: IntArray, w: Int, h: Int): RoadVanishing {
        if (w < 8 || h < 4 || lum.size < w * h) return RoadVanishing.NONE
        val top = max(1, floor(h * ROW_BAND_TOP_FRAC).toInt())
        val bottom = minOf(h - 2, floor(h * ROW_BAND_BOTTOM_FRAC).toInt())
        if (bottom <= top) return RoadVanishing.NONE
        val centerX = (w - 1) / 2.0
        val halfW = w / 2

        var weightSum = 0.0
        var midSum = 0.0
        var ySum = 0.0
        var midWeightedY = 0.0
        var y2Sum = 0.0
        var rows = 0
        var matched = 0

        for (y in top..bottom) {
            val rowOff = y * w
            // 왼쪽 절반 최강 에지
            var lx = -1
            var lv = MIN_EDGE
            for (x in 1 until halfW) {
                val v = abs(lum[rowOff + x + 1] - lum[rowOff + x - 1])
                if (v > lv) { lv = v; lx = x }
            }
            // 오른쪽 절반 최강 에지
            var rx = -1
            var rv = MIN_EDGE
            for (x in halfW until w - 1) {
                val v = abs(lum[rowOff + x + 1] - lum[rowOff + x - 1])
                if (v > rv) { rv = v; rx = x }
            }
            rows += 1
            if (lx < 0 || rx < 0) continue
            val mid = (lx + rx) / 2.0
            val weight = minOf(lv, rv).toDouble()
            weightSum += weight
            midSum += mid * weight
            ySum += y * weight
            midWeightedY += mid * y * weight
            y2Sum += y * y * weight
            matched += 1
        }

        if (matched == 0 || weightSum <= 0.0) return RoadVanishing.NONE
        val avgMid = midSum / weightSum
        val avgY = ySum / weightSum
        val avgY2 = y2Sum / weightSum
        val avgMidY = midWeightedY / weightSum
        val varY = avgY2 - avgY * avgY
        val slope = if (varY > 1e-6) (avgMidY - avgMid * avgY) / varY else 0.0
        val tiltDeg = (atan2(slope, 1.0) * 180.0 / Math.PI).toFloat().coerceIn(-MAX_TILT_DEG, MAX_TILT_DEG)

        val offsetNorm = ((avgMid - centerX) / (w / 2.0)).toFloat().coerceIn(-1f, 1f)
        val coverage = matched.toFloat() / rows.coerceAtLeast(1)
        val strength = (weightSum / (matched * 255.0)).toFloat().coerceIn(0f, 1f)
        val confidence = (coverage * (0.35f + 0.65f * strength)).coerceIn(0f, 1f)
        return RoadVanishing(offsetNorm, tiltDeg, confidence)
    }

    /**
     * v4.1: 교차로 통과 후 차선 보정 — 좌우 최강 에지 사이의 **차로 폭**과 **중심**을 추정한다.
     * 화면 폭 대비 평균 차로 폭을 기준([REF_LANE_WIDTH_FRAC])과 비교해 widthScale(0.75~1.25)을,
     * 차로 중심이 화면 중심에서 벗어난 정도를 centerOffset(-1..1, 오른쪽 +)으로 돌려준다.
     * 신뢰도가 낮거나 평평한 화면·너무 작은 배열은 [LaneGeometry.IDENTITY](1.0/0.0) 폴백.
     */
    fun estimateLane(lum: IntArray, w: Int, h: Int): LaneGeometry {
        if (w < 8 || h < 4 || lum.size < w * h) return LaneGeometry.IDENTITY
        val top = max(1, floor(h * ROW_BAND_TOP_FRAC).toInt())
        val bottom = minOf(h - 2, floor(h * ROW_BAND_BOTTOM_FRAC).toInt())
        if (bottom <= top) return LaneGeometry.IDENTITY
        val centerX = (w - 1) / 2.0
        val halfW = w / 2

        var weightSum = 0.0
        var midSum = 0.0
        var widthSum = 0.0
        var rows = 0
        var matched = 0
        for (y in top..bottom) {
            val rowOff = y * w
            var lx = -1
            var lv = MIN_EDGE
            for (x in 1 until halfW) {
                val v = abs(lum[rowOff + x + 1] - lum[rowOff + x - 1])
                if (v > lv) { lv = v; lx = x }
            }
            var rx = -1
            var rv = MIN_EDGE
            for (x in halfW until w - 1) {
                val v = abs(lum[rowOff + x + 1] - lum[rowOff + x - 1])
                if (v > rv) { rv = v; rx = x }
            }
            rows += 1
            if (lx < 0 || rx < 0 || rx <= lx) continue
            val weight = minOf(lv, rv).toDouble()
            weightSum += weight
            midSum += ((lx + rx) / 2.0) * weight
            widthSum += (rx - lx).toDouble() * weight
            matched += 1
        }
        if (matched == 0 || weightSum <= 0.0) return LaneGeometry.IDENTITY
        val avgMid = midSum / weightSum
        val avgWidth = widthSum / weightSum
        val coverage = matched.toFloat() / rows.coerceAtLeast(1)
        val strength = (weightSum / (matched * 255.0)).toFloat().coerceIn(0f, 1f)
        val confidence = (coverage * (0.35f + 0.65f * strength)).coerceIn(0f, 1f)
        if (confidence < MIN_CONFIDENCE) return LaneGeometry.IDENTITY
        val rawScale = ((avgWidth / w) / REF_LANE_WIDTH_FRAC).toFloat()
            .coerceIn(MIN_LANE_WIDTH_SCALE, MAX_LANE_WIDTH_SCALE)
        val widthScale = (1f + (rawScale - 1f) * confidence).coerceIn(MIN_LANE_WIDTH_SCALE, MAX_LANE_WIDTH_SCALE)
        val centerOffset = (((avgMid - centerX) / (w / 2.0)).toFloat() * confidence)
            .coerceIn(-MAX_LANE_CENTER_OFFSET, MAX_LANE_CENTER_OFFSET)
        return LaneGeometry(widthScale, centerOffset, confidence)
    }

    /** v4.1: 추정 차선 보정을 안전 범위로 정리한다 — 신뢰도 낮으면 1.0/0.0 폴백. */
    fun sanitizeLane(g: LaneGeometry): LaneGeometry {
        if (g.confidence < MIN_CONFIDENCE || !g.widthScale.isFinite() || !g.centerOffset.isFinite()) {
            return LaneGeometry.IDENTITY
        }
        return LaneGeometry(
            g.widthScale.coerceIn(MIN_LANE_WIDTH_SCALE, MAX_LANE_WIDTH_SCALE),
            g.centerOffset.coerceIn(-MAX_LANE_CENTER_OFFSET, MAX_LANE_CENTER_OFFSET),
            g.confidence
        )
    }

    /**
     * 추정값 → AR 상대 각도 보정(도). 신뢰도가 [MIN_CONFIDENCE] 보다 낮거나 값이 이상하면 0.
     * 결과는 항상 ±[MAX_CORRECTION_DEG] 안이다.
     */
    fun correctionDeg(v: RoadVanishing, maxDeg: Float = MAX_CORRECTION_DEG): Float {
        if (!v.offsetNorm.isFinite() || !v.confidence.isFinite()) return 0f
        if (v.confidence < MIN_CONFIDENCE) return 0f
        val raw = v.offsetNorm * maxDeg * v.confidence
        return raw.coerceIn(-maxDeg, maxDeg)
    }

    /** 각도를 -180..180 으로 정규화한다. */
    fun wrapDeg(deg: Float): Float {
        if (!deg.isFinite()) return 0f
        var r = (deg + 180f) % 360f
        if (r < 0f) r += 360f
        return r - 180f
    }

    /** AR 상대 각도(도)에 보정을 더해 -180..180 으로 감는다. */
    fun applyCorrection(relativeDeg: Float, v: RoadVanishing): Float =
        wrapDeg(relativeDeg + correctionDeg(v))

    /** 보정 각도(도)를 상대 각도에 더해 -180..180 으로 감는다. */
    fun applyOffsetDeg(relativeDeg: Float, offsetDeg: Float): Float =
        wrapDeg(relativeDeg + offsetDeg.coerceIn(-MAX_CORRECTION_DEG, MAX_CORRECTION_DEG))

    /**
     * 그레이스케일 원본(sw×sh)을 dw×dh 로 최근접 샘플링해 줄인다(카메라 Y 평면 → 분석 배열).
     */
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
}
