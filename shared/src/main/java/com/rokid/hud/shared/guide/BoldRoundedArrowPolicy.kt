package com.rokid.hud.shared.guide

/**
 * v1.01 (#6 `v1.01-BOLD-ROUNDED-TURN-ARROW-01`) — **굵은 단색 라운드 방향 화살표 기하 SSOT**(순수 Kotlin).
 *
 * 발니님 참고 사진(2027-01-02, 로키드 카페 `200m` 우회전 `↱`): 둥근 모서리로 꺾이는 **굵고 균일한
 * 단색 `#00FF66` 몸통** + **큼직하고 또렷한 삼각 화살촉**. 0.2초 만에 읽히는 존재감이 목표다.
 *
 * 지원 6방향: `straight` · `right` · `left` · `slight_right` · `slight_left` · `uturn`.
 *  - 일반 교차로 회전(하단 3분할 회전 칸 · 표지판 카드)은 이 굵은 화살표를 쓴다.
 *  - 헷갈리는 지점(지하차도 · IC 분기 · 연속 회전)은 TMAP형 중앙 확장 도식이 담당한다(역할 분리).
 *
 * 좌표계: 화살표 상자 중심이 (0,0), 크기 1(상자 한 변 = 1), y 음수 = 위.
 * 모든 점(둥근 캡 반지름 포함)은 `−0.5 … +0.5` 안에 들어간다.
 */
object BoldRoundedArrowPolicy {

    const val STRAIGHT = "straight"
    const val RIGHT = "right"
    const val LEFT = "left"
    const val SLIGHT_RIGHT = "slight_right"
    const val SLIGHT_LEFT = "slight_left"
    const val UTURN = "uturn"

    val ALL: List<String> = listOf(STRAIGHT, RIGHT, LEFT, SLIGHT_RIGHT, SLIGHT_LEFT, UTURN)

    /** 몸통 굵기(상자 한 변 대비) — 카페 사진의 굵은 단색 라인 비율 */
    const val STROKE_FRACTION = 0.165f
    /** 화살촉 길이(상자 한 변 대비) */
    const val HEAD_LENGTH_FRACTION = 0.34f
    /** 화살촉 밑변 반폭(상자 한 변 대비) — 몸통 굵기의 약 1.7배로 큼직하게 */
    const val HEAD_HALF_WIDTH_FRACTION = 0.285f
    /** 쉐브론 화살촉 안쪽 파임(화살촉 길이 대비) — 살짝 파인 삼각형 */
    const val HEAD_NOTCH_FRACTION = 0.20f

    /** 몸통 경로 한 구간 — 직선(L) 또는 2차 베지어(Q, 둥근 모서리). */
    sealed class Seg {
        data class L(val x: Float, val y: Float) : Seg()
        data class Q(val cx: Float, val cy: Float, val x: Float, val y: Float) : Seg()
    }

    /** 방향 하나의 완성 기하 — 시작점 + 구간들 + 화살촉(팁·왼밑·오른밑·노치) */
    data class Geometry(
        val direction: String,
        val startX: Float,
        val startY: Float,
        val segs: List<Seg>,
        val tipX: Float,
        val tipY: Float,
        val leftX: Float,
        val leftY: Float,
        val rightX: Float,
        val rightY: Float,
        val notchX: Float,
        val notchY: Float
    ) {
        /** 몸통 경로를 샘플링한 점열(베지어 포함) — 그리기·검증 공용 */
        fun shaftPoints(perSeg: Int = 10): List<FloatArray> {
            val out = ArrayList<FloatArray>()
            var px = startX
            var py = startY
            out.add(floatArrayOf(px, py))
            for (s in segs) {
                when (s) {
                    is Seg.L -> {
                        px = s.x; py = s.y
                        out.add(floatArrayOf(px, py))
                    }
                    is Seg.Q -> {
                        for (k in 1..perSeg) {
                            val t = k.toFloat() / perSeg
                            val mt = 1f - t
                            val x = mt * mt * px + 2f * mt * t * s.cx + t * t * s.x
                            val y = mt * mt * py + 2f * mt * t * s.cy + t * t * s.y
                            out.add(floatArrayOf(x, y))
                        }
                        px = s.x; py = s.y
                    }
                }
            }
            return out
        }

        /** 화살촉 방향(도) — 0 = 위, 양수 = 오른쪽 */
        fun tipHeadingDeg(): Float = Math.toDegrees(kotlin.math.atan2((tipX - notchX).toDouble(), (-(tipY - notchY)).toDouble())).toFloat()
    }

    /** maneuver 키(소문자) → 6방향 중 하나. 모르면 직진. */
    fun directionFor(maneuverKey: String?): String {
        val m = maneuverKey?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
        return when {
            m.contains("uturn") || m.contains("u_turn") -> UTURN
            m.contains("slight_left") || m.contains("slightleft") || m.contains("keep_left") || m.contains("keepleft") -> SLIGHT_LEFT
            m.contains("slight_right") || m.contains("slightright") || m.contains("keep_right") || m.contains("keepright") -> SLIGHT_RIGHT
            m.contains("sharp_left") || m.contains("sharpleft") || m.contains("left") -> LEFT
            m.contains("sharp_right") || m.contains("sharpright") || m.contains("right") -> RIGHT
            else -> STRAIGHT
        }
    }

    fun geometry(direction: String): Geometry = when (direction) {
        RIGHT -> geometry(LEFT).let { mirror(it, RIGHT) }
        SLIGHT_RIGHT -> geometry(SLIGHT_LEFT).let { mirror(it, SLIGHT_RIGHT) }
        LEFT -> LEFT_G
        SLIGHT_LEFT -> SLIGHT_LEFT_G
        UTURN -> UTURN_G
        else -> STRAIGHT_G
    }

    private fun mirror(g: Geometry, dir: String): Geometry = g.copy(
        direction = dir,
        startX = -g.startX,
        segs = g.segs.map {
            when (it) {
                is Seg.L -> Seg.L(-it.x, it.y)
                is Seg.Q -> Seg.Q(-it.cx, it.cy, -it.x, it.y)
            }
        },
        tipX = -g.tipX, leftX = -g.leftX, rightX = -g.rightX, notchX = -g.notchX
    )

    // ── 6방향 기하 (좌표 상자: −0.5 … +0.5) ──────────────────────────────

    private val STRAIGHT_G: Geometry = run {
        val shaft = listOf<Seg>(Seg.L(0f, -0.14f))
        head(STRAIGHT, 0f, 0.40f, shaft, 0f, -0.14f, 0f, -1f)
    }

    private val LEFT_G: Geometry = run {
        val shaft = listOf<Seg>(
            Seg.L(0.22f, 0.06f),
            Seg.Q(0.22f, -0.18f, -0.02f, -0.18f),
            Seg.L(-0.12f, -0.18f)
        )
        head(LEFT, 0.22f, 0.40f, shaft, -0.12f, -0.18f, -1f, 0f)
    }

    private val SLIGHT_LEFT_G: Geometry = run {
        val shaft = listOf<Seg>(
            Seg.L(0.10f, 0.04f),
            Seg.Q(0.10f, -0.08f, 0.03f, -0.18f)
        )
        head(SLIGHT_LEFT, 0.10f, 0.42f, shaft, 0.03f, -0.18f, -0.07f, -0.10f)
    }

    private val UTURN_G: Geometry = run {
        val shaft = listOf<Seg>(
            Seg.L(0.20f, 0.06f),
            Seg.Q(0.20f, -0.30f, 0f, -0.30f),
            Seg.Q(-0.20f, -0.30f, -0.20f, 0.06f),
            Seg.L(-0.20f, 0.08f)
        )
        head(UTURN, 0.20f, 0.38f, shaft, -0.20f, 0.08f, 0f, 1f)
    }

    /** 줄기 끝([ex],[ey])의 접선 방향([tx],[ty], 정규화 전)으로 화살촉(팁·밑변·노치)을 만든다. */
    private fun head(
        dir: String, sx: Float, sy: Float, segs: List<Seg>, ex: Float, ey: Float, tx: Float, ty: Float
    ): Geometry {
        val len = kotlin.math.hypot(tx.toDouble(), ty.toDouble()).toFloat().coerceAtLeast(0.0001f)
        val ux = tx / len
        val uy = ty / len
        val tipX = ex + ux * HEAD_LENGTH_FRACTION
        val tipY = ey + uy * HEAD_LENGTH_FRACTION
        val bx = ex - ux * 0.01f
        val by = ey - uy * 0.01f
        val px = -uy
        val py = ux
        val hw = HEAD_HALF_WIDTH_FRACTION
        return Geometry(
            direction = dir, startX = sx, startY = sy, segs = segs,
            tipX = tipX, tipY = tipY,
            leftX = bx + px * hw, leftY = by + py * hw,
            rightX = bx - px * hw, rightY = by - py * hw,
            notchX = bx + ux * (HEAD_LENGTH_FRACTION * HEAD_NOTCH_FRACTION),
            notchY = by + uy * (HEAD_LENGTH_FRACTION * HEAD_NOTCH_FRACTION)
        )
    }

    /** 모든 잉크(샘플 점 ± 둥근 캡/조인 반지름, 화살촉 꼭짓점)가 상자 안에 있는가. */
    fun fitsBox(direction: String, margin: Float = 0.02f): Boolean {
        val g = geometry(direction)
        val half = STROKE_FRACTION / 2f
        for (p in g.shaftPoints()) {
            if (p[0] - half < -0.5f - margin || p[0] + half > 0.5f + margin) return false
            if (p[1] - half < -0.5f - margin || p[1] + half > 0.5f + margin) return false
        }
        val pts = floatArrayOf(g.tipX, g.tipY, g.leftX, g.leftY, g.rightX, g.rightY)
        for (v in pts) if (v < -0.5f - margin || v > 0.5f + margin) return false
        return true
    }

    /** 화살촉 방향이 의도한 방향인가(도 단위, 0=위, − 왼쪽, + 오른쪽, ±180=아래). */
    fun headingOk(direction: String): Boolean {
        val h = geometry(direction).tipHeadingDeg()
        return when (direction) {
            STRAIGHT -> kotlin.math.abs(h) <= 5f
            RIGHT -> h in 80f..100f
            LEFT -> h in -100f..-80f
            SLIGHT_RIGHT -> h in 15f..75f
            SLIGHT_LEFT -> h in -75f..-15f
            UTURN -> kotlin.math.abs(h) >= 170f
            else -> false
        }
    }
}
