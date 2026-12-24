package com.rokid.hud.shared.guide

import kotlin.math.hypot

/**
 * v0.74 (v0.74-ARROW-CURVE-01): **곡선형 회전 화살표 기하 정책** — 중앙 회전 아이콘을
 *  · 직진 = 곧은 세로 화살표
 *  · 좌회전 = 진행 줄기가 왼쪽으로 뚜렷하게 휘어진 곡선 화살표
 *  · 우회전 = 진행 줄기가 오른쪽으로 뚜렷하게 휘어진 곡선 화살표
 *  · 대각선(45°) · 급회전(135°) 은 휘어짐 정도로 구분
 * 으로 그리기 위한 순수 좌표(안드로이드 Canvas 비의존).
 *
 * 사용자 요청(2026-12-24 22:38): *"직진은 직진 화살표시 좌회전은 왼쪽방향으로 휘어지게 화살표시 우회전은 오른쪽으로 휘어지게 화살표시"*
 *
 * 좌표계: 화살표 상자 중심이 (0,0), 크기 1(상자 한 변 = 1). **y 음수 = 위**, **x 음수 = 왼쪽**.
 * 줄기는 3차 베지어(cubic) `start → c1 → c2 → end`, 화살촉은 `tip`을 꼭짓점으로 하는 삼각형.
 */
object CurvedTurnArrowPolicy {

    enum class Kind { STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT }

    /** 화살표 도형의 정규화 좌표(상자 크기 = 1). */
    data class Shape(
        val kind: Kind,
        /** 휘어짐 각도(도) — 0 직진, 음수 왼쪽, 양수 오른쪽 */
        val bendDeg: Int,
        val sx: Float, val sy: Float,
        val c1x: Float, val c1y: Float,
        val c2x: Float, val c2y: Float,
        val ex: Float, val ey: Float,
        val tipX: Float, val tipY: Float,
        val leftX: Float, val leftY: Float,
        val rightX: Float, val rightY: Float
    ) {
        /** 도형이 상자(-0.5..0.5) 안에 들어오는가. */
        fun fitsBox(margin: Float = 0.02f): Boolean {
            val xs = floatArrayOf(sx, c1x, c2x, ex, tipX, leftX, rightX)
            val ys = floatArrayOf(sy, c1y, c2y, ey, tipY, leftY, rightY)
            return xs.all { it in -0.5f - margin..0.5f + margin } && ys.all { it in -0.5f - margin..0.5f + margin }
        }

        /** 화살촉 방향(도) — 0 = 위(직진), 음수 왼쪽, 양수 오른쪽. */
        fun tipHeadingDeg(): Float {
            val dx = tipX - ex
            val dy = tipY - ey
            return Math.toDegrees(kotlin.math.atan2(dx.toDouble(), -dy.toDouble())).toFloat()
        }
    }

    /** 안내 maneuver 문자열 → 화살표 종류. 대각선·급회전도 구분한다. */
    fun kindOf(maneuverKey: String?): Kind {
        val m = maneuverKey?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
        return when {
            m == "slight_left" || m == "keep_left" -> Kind.SLIGHT_LEFT
            m == "slight_right" || m == "keep_right" -> Kind.SLIGHT_RIGHT
            m == "sharp_left" -> Kind.SHARP_LEFT
            m == "sharp_right" -> Kind.SHARP_RIGHT
            m == "left" -> Kind.LEFT
            m == "right" -> Kind.RIGHT
            else -> Kind.STRAIGHT
        }
    }

    /**
     * 화살표 도형 — [kind] 에 해당하는 베지어 줄기와 화살촉 삼각형.
     * 우회전 계열은 좌회전 도형의 x 를 뒤집어 만든다(좌우 대칭).
     */
    fun shape(kind: Kind): Shape = when (kind) {
        Kind.STRAIGHT -> Shape(
            kind = Kind.STRAIGHT, bendDeg = 0,
            sx = 0f, sy = 0.46f,
            c1x = 0f, c1y = 0.16f,
            c2x = 0f, c2y = -0.12f,
            ex = 0f, ey = -0.30f,
            tipX = 0f, tipY = -0.46f,
            leftX = -0.22f, leftY = -0.24f,
            rightX = 0.22f, rightY = -0.24f
        )
        Kind.SLIGHT_LEFT -> curved(Kind.SLIGHT_LEFT, bendDeg = -45,
            sx = 0.00f, sy = 0.46f, c1x = 0.00f, c1y = 0.12f, c2x = -0.04f, c2y = -0.14f, ex = -0.16f, ey = -0.26f,
            headLen = 0.20f, halfW = 0.145f)
        Kind.LEFT -> curved(Kind.LEFT, bendDeg = -90,
            sx = 0.10f, sy = 0.46f, c1x = 0.10f, c1y = 0.04f, c2x = 0.02f, c2y = -0.14f, ex = -0.18f, ey = -0.14f,
            headLen = 0.22f, halfW = 0.150f)
        Kind.SHARP_LEFT -> curved(Kind.SHARP_LEFT, bendDeg = -135,
            sx = 0.16f, sy = 0.44f, c1x = 0.16f, c1y = -0.08f, c2x = -0.04f, c2y = -0.26f, ex = -0.20f, ey = -0.06f,
            headLen = 0.22f, halfW = 0.150f)
        Kind.SLIGHT_RIGHT -> mirror(shape(Kind.SLIGHT_LEFT), Kind.SLIGHT_RIGHT)
        Kind.RIGHT -> mirror(shape(Kind.LEFT), Kind.RIGHT)
        Kind.SHARP_RIGHT -> mirror(shape(Kind.SHARP_LEFT), Kind.SHARP_RIGHT)
    }

    /** 줄기 끝(ex,ey)에서 접선 방향으로 화살촉 삼각형(tip· 양쪽 밑변)을 만든다. */
    private fun curved(
        kind: Kind, bendDeg: Int,
        sx: Float, sy: Float, c1x: Float, c1y: Float, c2x: Float, c2y: Float, ex: Float, ey: Float,
        headLen: Float, halfW: Float
    ): Shape {
        // 화살촉 방향 = 줄기 끝 접선(c2 → end)
        var tx = ex - c2x
        var ty = ey - c2y
        val len = hypot(tx.toDouble(), ty.toDouble()).toFloat().takeIf { it > 1e-4f } ?: 1f
        tx /= len
        ty /= len
        val tipX = ex + tx * headLen
        val tipY = ey + ty * headLen
        // 밑변 중심은 줄기 끝보다 살짝 뒤(화살촉이 줄기를 덮지 않게)
        val bx = ex - tx * 0.03f
        val by = ey - ty * 0.03f
        // 진행 방향의 수직 벡터
        val px = -ty
        val py = tx
        return Shape(
            kind = kind, bendDeg = bendDeg,
            sx = sx, sy = sy, c1x = c1x, c1y = c1y, c2x = c2x, c2y = c2y, ex = ex, ey = ey,
            tipX = tipX, tipY = tipY,
            leftX = bx + px * halfW, leftY = by + py * halfW,
            rightX = bx - px * halfW, rightY = by - py * halfW
        )
    }

    /** 좌우 대칭 — x 부호를 뒤집는다. */
    private fun mirror(s: Shape, kind: Kind): Shape = Shape(
        kind = kind, bendDeg = -s.bendDeg,
        sx = -s.sx, sy = s.sy,
        c1x = -s.c1x, c1y = s.c1y,
        c2x = -s.c2x, c2y = s.c2y,
        ex = -s.ex, ey = s.ey,
        tipX = -s.tipX, tipY = s.tipY,
        leftX = -s.leftX, leftY = s.leftY,
        rightX = -s.rightX, rightY = s.rightY
    )
}
