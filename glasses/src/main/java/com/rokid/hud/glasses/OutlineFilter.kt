package com.rokid.hud.glasses

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 지도 타일 픽셀 → 초록 윤곽선 픽셀(ARGB) 변환기 (v2.14, v2.17 다듬기).
 *
 * 안드로이드 Bitmap 에 의존하지 않는 순수 배열 연산만 담아 둔다(그래서 JVM 테스트로 합성/실제 타일을
 * 그대로 검증할 수 있다). TileManager.toOutline() 이 이 결과를 Bitmap 으로 옮긴다.
 *
 * 두 가지 모드:
 *  - [majorOnly] = false (도보 등): 윤곽선 모드 — 모든 건물·도로의 1px 윤곽선. 단 v2.17 부터
 *    아주 작은 글자·아이콘 파편(8px 이하 고립 요소)만 걷어 내고 선을 매끄럽게 정돈한다.
 *  - [majorOnly] = true (차량 주행): 운전 시야를 가리는 자잘한 주택·상가 건물과 글자를 걷어 내고
 *    **도로선과 큰 주요 건물/랜드마크 윤곽선만** 남긴다.
 *
 * v2.17 에서 사람이 보기 편하게 다듬은 것:
 *  1) **세선화(세선화/Zhang-Suen)** — 2px 이상 뭉개진 굵은 테두리를 1px 중심선으로 정돈한다.
 *  2) **끊김 보간(gap bridging)** — 선이 1px 비어 점선처럼 끊겨 보이는 곳을 이어 준다
 *     (양쪽 이웃이 있고 수직 방향이 비어 있는 "구멍"만 메워, 나란한 두 선 사이를 막지 않는다).
 *  3) **작은 파편 정리** — 주행은 48px·14px 박스 미만, 도보는 6px·8px 박스 이하 고립 덩어리 제거.
 *  4) **밝기 균일화** — 남은 선의 밝기를 190~255 로 올리고 제곱근 곡선으로 고르게 밝혀
 *     도파관에서 약한 선도 또렷하게 보이게 한다.
 */
object OutlineFilter {

    /** 윤곽선 임계값을 정할 때 쓰는 그라디언트 백분위 (타일마다 자동 적응). */
    const val EDGE_PERCENTILE = 0.88
    /** 아무리 평평한 타일이어도 이 값보다 약한 기울기는 선으로 보지 않는다(노이즈 차단). */
    const val EDGE_MIN_GRADIENT = 26
    /** 윤곽선 최소/최대 밝기 — 너무 어두우면 도파관에서 안 보이고, 안쪽 음영은 남기지 않는다. */
    const val EDGE_MIN_VALUE = 190
    const val EDGE_FULL_VALUE = 255

    /** majorOnly: 저대비 경계를 거르기 위한 기울기 임계값의 하한/상한. */
    const val MAJOR_MIN_GRADIENT = 90
    const val MAJOR_MAX_GRADIENT = 160

    /** majorOnly: 이보다 작은 고립 윤곽선 덩어리는 지운다(픽셀 수). */
    const val MAJOR_MIN_COMPONENT_PX = 48
    /** majorOnly: 바운딩 박스 가로·세로가 모두 이 값(px) 이하인 덩어리는 지운다. */
    const val MAJOR_SMALL_BBOX_PX = 14

    /** 도보(majorOnly=false): 이보다 작은 고립 파편(글자·아이콘 조각)은 지운다(픽셀 수). */
    const val WALK_MIN_COMPONENT_PX = 8
    /**
     * 도보: 바운딩 박스 가로·세로가 모두 이 값(px) 이하인 조각은 지운다.
     * 지도 글자 크기 8px 짜리 요소도 Sobel 가장자리가 1px 씩 번지므로 10px 로 잡는다.
     */
    const val WALK_SMALL_BBOX_PX = 10

    /** 세선화 최대 반복 횟수(가로·세로 한 번씩 도는 1회를 1로 센다). */
    private const val THIN_MAX_ITERATIONS = 8

    // ── v2.17 지도 글자·아이콘 억제 ──
    /** 이보다 밝은 타일에서만 글자 억제를 한다(어두운 스타일 타일 보호). */
    private const val LABEL_MIN_TILE_LUM = 195
    /** 이 밝기 이하 픽셀을 글자·아이콘 획 후보로 본다(#333~#666). */
    private const val LABEL_MAX_LUM = 115
    /** 글자 한 줄·아이콘으로 볼 수 있는 최대 크기(px) — 둘 다 넘으면 도로·철도 같은 실제 선으로 본다. */
    private const val LABEL_MAX_BBOX_W = 96
    private const val LABEL_MAX_BBOX_H = 16
    private const val LABEL_RADIUS = 3
    private const val LABEL_INPAINT_PASSES = 2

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

        // 1-b) v2.17: 지도 글자·아이콘(어두운 획)을 지우고 배경색으로 메운다.
        //      글자는 획 둘레에 구슬 같은 가짜 윤곽선을 만들어 지도를 읽기 어렵게 한다.
        suppressDarkLabels(lum, w, h)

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

        // 5) v2.17 히스테리시스 — 강한 선에 8연결된 약한 기울기도 살려 점선처럼 끊긴 선을 잇는다.
        //    (안티에일리어싱된 건물·도로 경계는 1px 걸러 기울기가 약해져 선이 토막난다)
        growWeakEdges(keep, magArr, w, h, lowThreshold = maxOf(EDGE_MIN_GRADIENT, (threshold * 0.45f).toInt()))

        // 6) v2.17 세선화 — 2px 이상 뭉개진 굵은 테두리를 1px 중심선으로 정돈한다.
        thinLines(keep, w, h)

        // 7) v2.17 끊김(1px 구멍) 보간 — 점선처럼 끊긴 선을 이어 준다.
        bridgeGaps(keep, w, h)

        // 8) 작은 고립 덩어리 제거 — 주행은 자잘한 건물·글자, 도보는 아주 작은 글자 파편.
        removeSmallComponents(
            keep, w, h,
            minPx = if (majorOnly) MAJOR_MIN_COMPONENT_PX else WALK_MIN_COMPONENT_PX,
            maxBbox = if (majorOnly) MAJOR_SMALL_BBOX_PX else WALK_SMALL_BBOX_PX
        )
        // 세선화·파편 제거 뒤에 다시 생긴 1px 끊김을 한 번 더 잇는다.
        bridgeGaps(keep, w, h)

        // 9) 윤곽선만 초록으로. 안쪽 채움색은 남기지 않는다(알파 0 = 완전 투명).
        //    v2.17: 밝기를 190~255 로 올리고 제곱근 곡선으로 고르게 밝힌다(약한 선도 또렷하게).
        for (i in keep.indices) {
            if (!keep[i]) continue
            val strength = ((magArr[i] - threshold).toFloat() / span).coerceIn(0f, 1f)
            val tone = sqrt(strength.toDouble()).toFloat()
            val v = (EDGE_MIN_VALUE + (EDGE_FULL_VALUE - EDGE_MIN_VALUE) * tone).toInt()
                .coerceIn(EDGE_MIN_VALUE, EDGE_FULL_VALUE)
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
     * v2.17: 지도 글자·아이콘 억제.
     *
     * OSM 타일의 도로명 글자와 픽토그램은 **어두운 획(#333~#666)** 이고, 글자 한 줄은 폭은 넓지만
     * 높이가 작다(보통 8~14px). 반면 도로·철도 같은 실제 선은 길게 이어져 어느 한 변이 매우 크다.
     * 그래서 (1) 밝은 스타일 타일에서만, (2) 어두운 픽셀 덩어리 중 **가로·세로가 모두 작은** 덩어리
     * (글자 한 줄·아이콘)를 골라, (3) 주변 바탕색으로 메운다. 메운 자리는 기울기가 0 이라 윤곽선이
     * 생기지 않으므로, 글자 획 둘레에 생기던 구슬 같은 가짜 윤곽선이 사라진다.
     *
     * 어두운 스타일(CARTO dark 등)에서는 타일 평균 밝기 조건이 먼저 걸러 내 아무것도 지우지 않는다.
     */
    private fun suppressDarkLabels(lum: IntArray, w: Int, h: Int) {
        val n = w * h
        val pw = w + 1
        val integral = LongArray(pw * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val o = y * w
            val po = (y + 1) * pw
            val ppo = y * pw
            for (x in 0 until w) {
                rowSum += lum[o + x]
                integral[po + x + 1] = integral[ppo + x + 1] + rowSum
            }
        }
        fun boxMean(x: Int, y: Int, r: Int): Int {
            val x0 = (x - r).coerceAtLeast(0)
            val y0 = (y - r).coerceAtLeast(0)
            val x1 = (x + r).coerceAtMost(w - 1)
            val y1 = (y + r).coerceAtMost(h - 1)
            val area = (x1 - x0 + 1) * (y1 - y0 + 1)
            val s = integral[(y1 + 1) * pw + (x1 + 1)] - integral[y0 * pw + (x1 + 1)] -
                integral[(y1 + 1) * pw + x0] + integral[y0 * pw + x0]
            return (s / area).toInt()
        }

        // 밝은 스타일 타일에서만 동작(어두운 스타일은 글자도 밝아 이 규칙이 맞지 않는다).
        val tileMean = integral[h * pw + w] / n
        if (tileMean < LABEL_MIN_TILE_LUM) return

        // 1) 어두운 픽셀 덩어리(8연결)를 모아 글자·아이콘 모양인 것만 표시한다.
        val mask = BooleanArray(n)
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        val members = IntArray(n)
        var any = false
        for (start in 0 until n) {
            if (seen[start] || lum[start] > LABEL_MAX_LUM) continue
            var qh = 0
            var qt = 0
            var count = 0
            var minX = w; var maxX = -1; var minY = h; var maxY = -1
            seen[start] = true
            queue[qt++] = start
            while (qh < qt) {
                val idx = queue[qh++]
                members[count++] = idx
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
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val ni = ny * w + nx
                        if (!seen[ni] && lum[ni] <= LABEL_MAX_LUM) {
                            seen[ni] = true
                            queue[qt++] = ni
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            // 글자 한 줄·아이콘 크기(가로·세로 모두 작음)만 글자로 본다 — 긴 도로·철도 선은 건드리지 않는다.
            if (bw <= LABEL_MAX_BBOX_W && bh <= LABEL_MAX_BBOX_H) {
                for (k in 0 until count) mask[members[k]] = true
                any = true
            }
        }
        if (!any) return

        // 2) 두 번 메우면 2~3px 두께 획도 바탕색으로 채워진다.
        val work = lum.copyOf()
        for (pass in 0 until LABEL_INPAINT_PASSES) {
            for (y in 0 until h) {
                val o = y * w
                for (x in 0 until w) {
                    val i = o + x
                    if (!mask[i]) continue
                    var sum = 0
                    var cnt = 0
                    for (dy in -1..1) {
                        val ny = y + dy
                        if (ny < 0 || ny >= h) continue
                        for (dx in -1..1) {
                            val nx = x + dx
                            if (nx < 0 || nx >= w) continue
                            val ni = ny * w + nx
                            if (mask[ni]) continue
                            sum += work[ni]; cnt++
                        }
                    }
                    work[i] = if (cnt > 0) sum / cnt else boxMean(x, y, LABEL_RADIUS)
                }
            }
        }
        for (i in 0 until n) if (mask[i]) lum[i] = work[i]
    }

    /**
     * 히스테리시스 임계값 — NMS 로 강하게 남은 선([keep])에서 8연결로 이어진
     * [lowThreshold] 이상 픽셀을 함께 살린다. 안티에일리어싱 경계에서 생기는 1px 끊김을 메운다.
     */
    private fun growWeakEdges(keep: BooleanArray, magArr: IntArray, w: Int, h: Int, lowThreshold: Int) {
        val n = w * h
        val queue = IntArray(n)
        var qh = 0
        var qt = 0
        for (i in 0 until n) if (keep[i]) queue[qt++] = i
        while (qh < qt) {
            val i = queue[qh++]
            val x = i % w
            val y = i / w
            for (dy in -1..1) {
                val ny = y + dy
                if (ny < 0 || ny >= h) continue
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    if (nx < 0 || nx >= w) continue
                    val ni = ny * w + nx
                    if (keep[ni] || magArr[ni] < lowThreshold) continue
                    keep[ni] = true
                    queue[qt++] = ni
                }
            }
        }
    }

    /**
     * Zhang-Suen 세선화 — 남은 윤곽선(boolean)을 1px 폭 중심선으로 줄인다.
     * 이미 1px 인 선은 그대로 두고, 2px 이상 뭉개진 테두리만 얇게 만든다(대각선 선은 보존).
     */
    private fun thinLines(keep: BooleanArray, w: Int, h: Int) {
        val del = ArrayList<Int>(256)
        var iter = 0
        var changed = true
        while (changed && iter < THIN_MAX_ITERATIONS) {
            changed = false
            for (step in 0..1) {
                del.clear()
                for (y in 1 until h - 1) {
                    var i = y * w + 1
                    for (x in 1 until w - 1) {
                        if (keep[i]) {
                            val p2 = keep[i - w]; val p3 = keep[i - w + 1]
                            val p4 = keep[i + 1]; val p5 = keep[i + w + 1]
                            val p6 = keep[i + w]; val p7 = keep[i + w - 1]
                            val p8 = keep[i - 1]; val p9 = keep[i - w - 1]
                            var b = 0
                            if (p2) b++; if (p3) b++; if (p4) b++; if (p5) b++
                            if (p6) b++; if (p7) b++; if (p8) b++; if (p9) b++
                            if (b in 2..6) {
                                var a = 0
                                if (!p2 && p3) a++
                                if (!p3 && p4) a++
                                if (!p4 && p5) a++
                                if (!p5 && p6) a++
                                if (!p6 && p7) a++
                                if (!p7 && p8) a++
                                if (!p8 && p9) a++
                                if (!p9 && p2) a++
                                if (a == 1) {
                                    val remove = if (step == 0) {
                                        !(p2 && p4 && p6) && !(p4 && p6 && p8)
                                    } else {
                                        !(p2 && p4 && p8) && !(p2 && p6 && p8)
                                    }
                                    if (remove) del.add(i)
                                }
                            }
                        }
                        i++
                    }
                }
                if (del.isNotEmpty()) {
                    for (i in del) keep[i] = false
                    changed = true
                }
            }
            iter++
        }
    }

    /**
     * 1px 구멍만 메운다 — 좌우(또는 상하·대각)에 윤곽선이 있고 **양쪽 수직 이웃이 함께 채워져 있지는
     * 않은** 자리만 채운다. 나란한 두 선 사이를 두껍게 덮지 않으면서, 선 하나가 1px 빠진 곳은 잇는다.
     */
    private fun bridgeGaps(keep: BooleanArray, w: Int, h: Int) {
        val add = ArrayList<Int>(128)
        for (y in 1 until h - 1) {
            var i = y * w + 1
            for (x in 1 until w - 1) {
                if (!keep[i]) {
                    val l = keep[i - 1]; val r = keep[i + 1]
                    val u = keep[i - w]; val d = keep[i + w]
                    val ul = keep[i - w - 1]; val ur = keep[i - w + 1]
                    val dl = keep[i + w - 1]; val dr = keep[i + w + 1]
                    // 양쪽 이웃이 함께 채워진 경우(다른 선과의 사이)는 메우지 않는다.
                    val horizontal = l && r && !(u && d)
                    val vertical = u && d && !(l && r)
                    val diagDown = ul && dr && !(ur && dl)
                    val diagUp = ur && dl && !(ul && dr)
                    if (horizontal || vertical || diagDown || diagUp) add.add(i)
                }
                i++
            }
        }
        for (i in add) keep[i] = true
    }

    /**
     * 남은 윤곽선 픽셀의 8연결 요소를 세어, 픽셀 수 < [minPx] 이거나
     * 바운딩 박스 가로·세로가 모두 [maxBbox] 이하인 덩어리를 지운다.
     */
    private fun removeSmallComponents(keep: BooleanArray, w: Int, h: Int, minPx: Int, maxBbox: Int) {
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
            if (count < minPx || (bw <= maxBbox && bh <= maxBbox)) {
                for (k in 0 until count) keep[component[k]] = false
            }
        }
    }
}
