package com.rokid.hud.glasses

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 지도 타일 픽셀 → 초록 윤곽선 픽셀(ARGB) 변환기 (v2.14).
 *
 * 안드로이드 Bitmap 에 의존하지 않는 순수 배열 연산만 담아 둔다(그래서 JVM 테스트로 합성/실제 타일을
 * 그대로 검증할 수 있다). TileManager.toOutline() 이 이 결과를 Bitmap 으로 옮긴다.
 *
 * 두 가지 모드:
 *  - [majorOnly] = false (도보 등): v2.11~v2.13 과 같은 윤곽선 모드 — 모든 건물·도로·라벨의 1px 윤곽선.
 *  - [majorOnly] = true (차량 주행): 운전 시야를 가리는 자잘한 주택·상가 건물과 글자를 걷어 내고
 *    **도로선과 큰 주요 건물/랜드마크 윤곽선만** 남긴다.
 *      1) 기울기(Sobel) 임계값을 90~160 사이로 조정해 저대비 경계(#d9d0c9 / #e0d8d0 건물 vs
 *         #f2efe9 바탕 같은 흐릿한 경계)를 거르고, 도로가 조각나지 않게 상한을 둔다.
 *      2) 남은 윤곽선 픽셀의 8연결 요소에서 픽셀 수 < 48 이거나 바운딩 박스 가로·세로가 모두 14px 이하인
 *         작은 고립 덩어리(작은 건물 사각형, 글자, 점선 조각)를 제거한다.
 */
object OutlineFilter {

    /** 윤곽선 임계값을 정할 때 쓰는 그라디언트 백분위 (타일마다 자동 적응). */
    const val EDGE_PERCENTILE = 0.88
    /** 아무리 평평한 타일이어도 이 값보다 약한 기울기는 선으로 보지 않는다(노이즈 차단). */
    const val EDGE_MIN_GRADIENT = 26
    /** 윤곽선 최소/최대 밝기 — 너무 어두우면 도파관에서 안 보이고, 안쪽 음영은 남기지 않는다. */
    const val EDGE_MIN_VALUE = 170
    const val EDGE_FULL_VALUE = 255

    /** majorOnly: 저대비 경계를 거르기 위한 기울기 임계값의 하한/상한. */
    const val MAJOR_MIN_GRADIENT = 90
    const val MAJOR_MAX_GRADIENT = 160

    /** majorOnly: 이보다 작은 고립 윤곽선 덩어리는 지운다(픽셀 수). */
    const val MAJOR_MIN_COMPONENT_PX = 48
    /** majorOnly: 바운딩 박스 가로·세로가 모두 이 값(px) 이하인 덩어리는 지운다. */
    const val MAJOR_SMALL_BBOX_PX = 14

    /**
     * [pixels] (ARGB, 길이 w*h) 를 윤곽선 픽셀로 바꾼다.
     * 결과는 입력과 같은 길이의 ARGB 배열이며, 윤곽선이 아닌 픽셀은 0(완전 투명 = 도파관 OFF)이다.
     */
    fun toOutlinePixels(pixels: IntArray, w: Int, h: Int, majorOnly: Boolean): IntArray {
        val n = w * h
        val out = IntArray(n)
        if (w < 3 || h < 3) return out

        // 1) 밝기 (투명 배경은 0)
        val lum = IntArray(n)
        for (i in 0 until n) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            lum[i] = if (a < 8) 0 else {
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                (r * 77 + g * 150 + b * 29) shr 8
            }
        }

        // 2) Sobel 기울기
        val gxArr = IntArray(n)
        val gyArr = IntArray(n)
        val hist = IntArray(1024)
        var interiorCount = 0
        for (y in 1 until h - 1) {
            var idx = y * w + 1
            for (x in 1 until w - 1) {
                val l00 = lum[idx - w - 1]; val l01 = lum[idx - w]; val l02 = lum[idx - w + 1]
                val l10 = lum[idx - 1];                            val l12 = lum[idx + 1]
                val l20 = lum[idx + w - 1]; val l21 = lum[idx + w]; val l22 = lum[idx + w + 1]
                val gx = (-l00 + l02) - 2 * l10 + 2 * l12 - l20 + l22
                val gy = (-l00 - 2 * l01 - l02) + (l20 + 2 * l21 + l22)
                gxArr[idx] = gx
                gyArr[idx] = gy
                val mag = sqrt((gx * gx + gy * gy).toDouble()).toInt()
                hist[if (mag > 1023) 1023 else mag]++
                interiorCount++
                idx++
            }
        }
        if (interiorCount == 0) return out

        // 3) 타일별 자동 임계값 — 상위 (1-EDGE_PERCENTILE) 만 윤곽선으로 남긴다.
        //    majorOnly(차량)는 90~160 사이로 묶어 저대비 건물 경계를 거르고, 도로가 조각나지 않게 한다.
        val target = (interiorCount * EDGE_PERCENTILE).toInt()
        var acc = 0
        var percentileMag = 1023
        for (m in hist.indices) {
            acc += hist[m]
            if (acc >= target) { percentileMag = m; break }
        }
        val threshold = if (majorOnly) {
            percentileMag.coerceIn(MAJOR_MIN_GRADIENT, MAJOR_MAX_GRADIENT)
        } else {
            maxOf(EDGE_MIN_GRADIENT, percentileMag)
        }
        val span = (1023 - threshold).coerceAtLeast(1)

        // 4) 그라디언트 방향 억제(NMS) → 1px 윤곽선
        val keep = BooleanArray(n)
        val magArr = IntArray(n)
        val diag = 2.414f // tan(67.5°) — 대각선/축 판정 경계
        for (y in 1 until h - 1) {
            var idx = y * w + 1
            for (x in 1 until w - 1) {
                val gx = gxArr[idx]
                val gy = gyArr[idx]
                if (gx == 0 && gy == 0) { idx++; continue }
                val mag = sqrt((gx * gx + gy * gy).toDouble()).toInt()
                magArr[idx] = mag
                if (mag < threshold) { idx++; continue }

                val ax = abs(gx)
                val ay = abs(gy)
                val (n1, n2) = when {
                    ax > ay * diag -> idx - 1 to idx + 1                            // 가로 기울기 → 좌우 비교
                    ay > ax * diag -> idx - w to idx + w                            // 세로 기울기 → 위아래 비교
                    gx * gy > 0 -> idx - w - 1 to idx + w + 1                       // ↘ 방향
                    else -> idx - w + 1 to idx + w - 1                              // ↗ 방향
                }
                val m1 = magArr[n1].let { if (it != 0) it else gradientMag(gxArr, gyArr, n1) }
                val m2 = magArr[n2].let { if (it != 0) it else gradientMag(gxArr, gyArr, n2) }
                if (mag < m1 || mag < m2) { idx++; continue }
                keep[idx] = true
                idx++
            }
        }

        // 5) majorOnly: 작은 고립 윤곽선 덩어리(자잘한 건물 사각형·글자·점선 조각) 제거
        if (majorOnly) {
            removeSmallComponents(keep, w, h)
        }

        // 6) 윤곽선만 초록으로. 안쪽 채움색은 남기지 않는다(알파 0 = 완전 투명).
        for (i in keep.indices) {
            if (!keep[i]) continue
            val strength = ((magArr[i] - threshold).toFloat() / span).coerceIn(0f, 1f)
            val v = (EDGE_MIN_VALUE + (EDGE_FULL_VALUE - EDGE_MIN_VALUE) * strength).toInt()
            val blue = (v * 102) / 255 // #00FF66 계열
            out[i] = (0xFF shl 24) or (v shl 8) or blue
        }
        return out
    }

    private fun gradientMag(gxArr: IntArray, gyArr: IntArray, i: Int): Int {
        val gx = gxArr[i]
        val gy = gyArr[i]
        return sqrt((gx * gx + gy * gy).toDouble()).toInt()
    }

    /**
     * 남은 윤곽선 픽셀의 8연결 요소를 세어, 픽셀 수 < [MAJOR_MIN_COMPONENT_PX] 이거나
     * 바운딩 박스 가로·세로가 모두 [MAJOR_SMALL_BBOX_PX] 이하인 덩어리를 지운다.
     */
    private fun removeSmallComponents(keep: BooleanArray, w: Int, h: Int) {
        val n = w * h
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        val component = IntArray(n)
        for (start in 0 until n) {
            if (seen[start] || !keep[start]) continue
            var qh = 0
            var qt = 0
            var count = 0
            seen[start] = true
            queue[qt++] = start
            var minX = w; var maxX = -1; var minY = h; var maxY = -1
            while (qh < qt) {
                val idx = queue[qh++]
                component[count++] = idx
                val x = idx % w
                val y = idx / w
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val ni = ny * w + nx
                        if (!seen[ni] && keep[ni]) {
                            seen[ni] = true
                            queue[qt++] = ni
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (count < MAJOR_MIN_COMPONENT_PX || (bw <= MAJOR_SMALL_BBOX_PX && bh <= MAJOR_SMALL_BBOX_PX)) {
                for (k in 0 until count) keep[component[k]] = false
            }
        }
    }
}
