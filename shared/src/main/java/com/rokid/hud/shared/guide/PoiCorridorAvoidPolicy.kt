package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v0.87 (POI-LABEL-CORRIDOR-AVOID-01): **미니맵 POI·랜드마크 아이콘이 경로선·자차·꺾쇠를 피하는지** 판정 — 순수 Kotlin.
 *
 * 발니님 원칙(실주행=모의주행 공통): 자차 > 경로선 > 회전 강조 > 구조물 > 랜드마크/지하철·관공서 아이콘.
 * 아이콘/라벨이 경로선(±6px), 자차 화살표(반경 13+2), 회전 강조 꺾쇠와 겹치면 그리지 않는다.
 * (도보 라벨은 반대쪽으로 뒤집어 한 번 더 시도하고 그래도 겹치면 생략한다.)
 *
 * 좌표는 모두 **화면 좌표(px)** 기준이다 — HudView 가 회전·투영을 끝낸 점 목록을 넘긴다.
 * 안드로이드에 의존하지 않아 JVM 단위 테스트로 검증한다.
 */
object PoiCorridorAvoidPolicy {

    /** 경로선 회피 여유(px, 좌우) — v0.87 확정값 */
    const val CORRIDOR_PAD_PX = 6f
    /** 자차 화살표 회피 반경(13 + 2) */
    const val EGO_AVOID_RADIUS_PX = 15f
    /** 회전 강조 원 회피 반경(반지름 + 4) */
    const val TURN_AVOID_RADIUS_PX = 10f
    /** 아이콘 기본 충돌 박스 반지름(px) */
    const val ICON_HALF_PX = 6f

    data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        fun intersects(o: Rect): Boolean =
            !(right <= o.left || left >= o.right || bottom <= o.top || top >= o.bottom)
    }

    /** 선분(a→b)과 축 정렬 사각형이 만나는가 — 보수적(여유 포함) 판정. */
    fun segmentIntersectsRect(
        x1: Float, y1: Float, x2: Float, y2: Float,
        r: Rect, pad: Float = 0f
    ): Boolean {
        val l = r.left - pad
        val t = r.top - pad
        val rr = r.right + pad
        val b = r.bottom + pad
        // 끝점이 사각형 안
        if ((x1 in l..rr && y1 in t..b) || (x2 in l..rr && y2 in t..b)) return true
        // 사각형 변과 선분 교차
        if (segIntersect(x1, y1, x2, y2, l, t, rr, t)) return true
        if (segIntersect(x1, y1, x2, y2, rr, t, rr, b)) return true
        if (segIntersect(x1, y1, x2, y2, rr, b, l, b)) return true
        if (segIntersect(x1, y1, x2, y2, l, b, l, t)) return true
        return false
    }

    private fun cross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Float =
        (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

    private fun segIntersect(
        ax: Float, ay: Float, bx: Float, by: Float,
        cx: Float, cy: Float, dx: Float, dy: Float
    ): Boolean {
        val d1 = cross(cx, cy, dx, dy, ax, ay)
        val d2 = cross(cx, cy, dx, dy, bx, by)
        val d3 = cross(ax, ay, bx, by, cx, cy)
        val d4 = cross(ax, ay, bx, by, dx, dy)
        if (((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
        ) return true
        return abs(d1) < 1e-4f || abs(d2) < 1e-4f || abs(d3) < 1e-4f || abs(d4) < 1e-4f
    }

    /** 경로선 폴리라인([points] = x,y 쌍 목록)의 ±[pad] 회랑과 아이콘 박스가 겹치는가. */
    fun hitsCorridor(points: List<FloatArray>, rect: Rect, pad: Float = CORRIDOR_PAD_PX): Boolean {
        if (points.size < 2) return false
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            if (segmentIntersectsRect(a[0], a[1], b[0], b[1], rect, pad)) return true
        }
        return false
    }

    /** 자차 화살표·회전 강조 원과 겹치는가. */
    fun hitsCircle(rect: Rect, cx: Float, cy: Float, radius: Float): Boolean {
        val nearX = cx.coerceIn(rect.left, rect.right)
        val nearY = cy.coerceIn(rect.top, rect.bottom)
        val dx = cx - nearX
        val dy = cy - nearY
        return dx * dx + dy * dy <= radius * radius
    }

    /** 아이콘 중심 기준 충돌 박스. */
    fun iconRect(cx: Float, cy: Float, half: Float = ICON_HALF_PX): Rect =
        Rect(cx - half, cy - half, cx + half, cy + half)

    /** 라벨 박스(왼쪽/오른쪽 배치) — 도보 라벨 뒤집기 판정용. */
    fun labelRect(px: Float, py: Float, width: Float, textHeight: Float, onLeft: Boolean): Rect =
        if (onLeft) Rect(px - 5f - width, py - textHeight * 0.6f, px + 3f, py + textHeight * 0.6f)
        else Rect(px - 3f, py - textHeight * 0.6f, px + 5f + width, py + textHeight * 0.6f)

    /**
     * 후보 아이콘을 놓아도 되는가 — 경로 회랑·자차·회전 강조·이미 놓은 것([occupied])과 모두 떨어져 있어야 한다.
     */
    fun canPlace(
        points: List<FloatArray>,
        rect: Rect,
        occupied: List<Rect>,
        egoCx: Float,
        egoCy: Float,
        turnCx: Float? = null,
        turnCy: Float? = null,
        pad: Float = CORRIDOR_PAD_PX
    ): Boolean {
        if (hitsCorridor(points, rect, pad)) return false
        if (hitsCircle(rect, egoCx, egoCy, EGO_AVOID_RADIUS_PX)) return false
        if (turnCx != null && turnCy != null && hitsCircle(rect, turnCx, turnCy, TURN_AVOID_RADIUS_PX)) return false
        if (occupied.any { it.intersects(rect) }) return false
        return true
    }

    /**
     * 아이콘을 놓을 자리 선택 — 원래 자리가 안 되면 대각/상하 대안(최대 [maxTries])을 찾는다.
     * 대안 자리까지 모두 막히면 null(생략).
     */
    fun chooseSpot(
        points: List<FloatArray>,
        px: Float, py: Float,
        half: Float = ICON_HALF_PX,
        occupied: List<Rect>,
        egoCx: Float, egoCy: Float,
        turnCx: Float? = null, turnCy: Float? = null,
        left: Float, top: Float, right: Float, bottom: Float,
        pad: Float = CORRIDOR_PAD_PX
    ): FloatArray? {
        val offsets = arrayOf(
            floatArrayOf(0f, 0f),
            floatArrayOf(half * 2f + 2f, 0f),
            floatArrayOf(-(half * 2f + 2f), 0f),
            floatArrayOf(0f, -(half * 2f + 2f)),
            floatArrayOf(0f, half * 2f + 2f)
        )
        for (o in offsets) {
            val cx = px + o[0]
            val cy = py + o[1]
            val rect = iconRect(cx, cy, half)
            if (rect.left < left + 1f || rect.right > right - 1f || rect.top < top + 1f || rect.bottom > bottom - 1f) continue
            if (canPlace(points, rect, occupied, egoCx, egoCy, turnCx, turnCy, pad)) return floatArrayOf(cx, cy)
        }
        return null
    }

    /** 두 박스 목록이 서로 겹치지 않는지(테스트용). */
    fun anyOverlap(rects: List<Rect>): Boolean {
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            if (rects[i].intersects(rects[j])) return true
        }
        return false
    }

    /** 경로 회랑과 아이콘 박스들 중 겹치는 개수(0 이어야 함). */
    fun corridorOverlapCount(points: List<FloatArray>, rects: List<Rect>, pad: Float = CORRIDOR_PAD_PX): Int =
        rects.count { hitsCorridor(points, it, pad) }

    /** 바운딩 박스 — 테스트·디버그용. */
    fun bounds(points: List<FloatArray>): Rect? {
        if (points.isEmpty()) return null
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (p in points) {
            l = min(l, p[0]); t = min(t, p[1]); r = max(r, p[0]); b = max(b, p[1])
        }
        return Rect(l, t, r, b)
    }
}
