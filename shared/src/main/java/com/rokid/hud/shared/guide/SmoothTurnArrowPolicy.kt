package com.rokid.hud.shared.guide

/**
 * v0.97 (#1 `v0.97-SMOOTH-TURN-ARROW-AND-LANE-ICON-01`): **굵고 매끄러운 단일 연속 회전 화살표 기하 SSOT** — 순수 Kotlin.
 *
 * 발니님 지시(2027-01-01 16:07): *"화살표방향은 항상 부드럽고 자연스러워야지"* / *"이건 항상 적용시켜"*.
 * v0.96 실주행 PNG 에서 좌/우회전 화살표가 얇고 각진 ㄱ자(직선 + 꺾인 큐빅)로 보이던 문제를 없애고,
 *  · 좌회전 · 우회전은 **3차 베지어 1개**의 단일 연속 곡선(시작 접선 = 수직, 끝 접선 = 수평)으로 그리고
 *  · 유턴은 직선 → 반원(3차 베지어) → 직선이 접선 연속으로 이어지는 단일 연속 곡선으로 그린다.
 *  · 화살촉은 줄기와 같은 방향을 향하는 **큰 삼각형**(halfW 0.15)으로 통일한다.
 *
 * 좌표계: 단위 상자 `0..1` (x 오른쪽, y 아래). 안경의 하단 교차로 compact 화살표 ·
 * 우측 반전 표지판 카드 아이콘 · 초록 강조 차선 박스 안 화살표가 모두 이 기하 하나(SSOT)를 쓴다.
 */
object SmoothTurnArrowPolicy {

    enum class Kind { LEFT, RIGHT, UTURN }

    /**
     * 단위 상자 안의 화살표 기하.
     *  - L/R: `start → (c1, c2) → end` 3차 베지어 1개. 화살촉은 `base(=end)` 에서 `tip` 방향.
     *  - U: `start → (startX, archY)` 직선 → `(startX, archY) ~ (endX, archY)` 반원 아치(c1·c2) →
     *       `(endX, archY) → (endX, endY)` 직선. 화살촉은 `base(=end)` 에서 `tip`(아래) 방향.
     */
    data class Geometry(
        val kind: Kind,
        val startX: Float, val startY: Float,
        val c1x: Float, val c1y: Float,
        val c2x: Float, val c2y: Float,
        val endX: Float, val endY: Float,
        /** 유턴 아치의 가로 기준선 y (L/R 은 NaN) */
        val archY: Float = Float.NaN,
        val tipX: Float, val tipY: Float,
        val baseX: Float, val baseY: Float,
        val halfW: Float
    ) {
        /** 화살촉 좌/우 밑변 꼭짓점 — 줄기 방향에 수직으로 [halfW] 만큼 벌린다. */
        fun headPoints(): FloatArray {
            val dx = tipX - baseX
            val dy = tipY - baseY
            val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().takeIf { it > 1e-5f } ?: 1f
            val ux = dx / len
            val uy = dy / len
            val px = -uy * halfW
            val py = ux * halfW
            return floatArrayOf(
                tipX, tipY,
                baseX + px, baseY + py,
                baseX - px, baseY - py
            )
        }

        /** 상자 0..1 안에 들어오는가(화살촉 꼭짓점 포함). */
        fun fitsUnitBox(): Boolean {
            val pts = floatArrayOf(startX, startY, c1x, c1y, c2x, c2y, endX, endY, tipX, tipY) + headPoints()
            var i = 0
            while (i < pts.size) {
                if (pts[i] < -0.001f || pts[i] > 1.001f) return false
                if (pts[i + 1] < -0.001f || pts[i + 1] > 1.001f) return false
                i += 2
            }
            return true
        }
    }

    /** 좌회전 — 아래(오른쪽)에서 올라와 왼쪽으로 매끄럽게 휘는 단일 곡선. */
    private val LEFT = Geometry(
        kind = Kind.LEFT,
        startX = 0.82f, startY = 1.00f,
        c1x = 0.82f, c1y = 0.62f,
        c2x = 0.60f, c2y = 0.44f,
        endX = 0.28f, endY = 0.44f,
        tipX = 0.02f, tipY = 0.44f,
        baseX = 0.28f, baseY = 0.44f,
        halfW = 0.16f
    )

    /** 우회전 — 좌회전의 좌우 대칭(같은 곡선 비율). */
    private val RIGHT = Geometry(
        kind = Kind.RIGHT,
        startX = 0.18f, startY = 1.00f,
        c1x = 0.18f, c1y = 0.62f,
        c2x = 0.40f, c2y = 0.44f,
        endX = 0.72f, endY = 0.44f,
        tipX = 0.98f, tipY = 0.44f,
        baseX = 0.72f, baseY = 0.44f,
        halfW = 0.16f
    )

    /** 유턴 — 오른쪽 다리 상승 → 반원 아치 → 왼쪽 다리 하강(아래 화살촉). */
    private val UTURN = Geometry(
        kind = Kind.UTURN,
        startX = 0.80f, startY = 1.00f,
        c1x = 0.80f, c1y = 0.00f,
        c2x = 0.20f, c2y = 0.00f,
        endX = 0.20f, endY = 0.76f,
        archY = 0.40f,
        tipX = 0.20f, tipY = 0.98f,
        baseX = 0.20f, baseY = 0.76f,
        halfW = 0.16f
    )

    fun geometry(kind: Kind): Geometry = when (kind) {
        Kind.LEFT -> LEFT
        Kind.RIGHT -> RIGHT
        Kind.UTURN -> UTURN
    }

    /** 차선/카드 코드(`L`/`R`/`U`) → 기하 종류. 그 밖은 null. */
    fun kindOf(arrowCode: String?): Kind? = when (arrowCode?.trim()?.uppercase()) {
        "L" -> Kind.LEFT
        "R" -> Kind.RIGHT
        "U" -> Kind.UTURN
        else -> null
    }

    /** 기동 문자열(`left`/`right`/`uturn` 등) → 기하 종류. 그 밖은 null. */
    fun kindOfManeuver(maneuver: String?): Kind? {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return null
        return when {
            m.contains("uturn") || m.contains("u turn") -> Kind.UTURN
            m.contains("left") -> Kind.LEFT
            m.contains("right") -> Kind.RIGHT
            else -> null
        }
    }

    /** 코드(`L`/`R`/`U`) → 기동 문자열 */
    fun maneuverOf(kind: Kind): String = when (kind) {
        Kind.LEFT -> "left"
        Kind.RIGHT -> "right"
        Kind.UTURN -> "uturn"
    }

    /**
     * 화살표(줄기 제어점+화살촉)가 차지하는 단위 상자 경계 `[minX, minY, maxX, maxY]` —
     * 카드 아이콘·차선 박스 안에 같은 비율로 맞춰 그릴 때 쓴다.
     */
    fun bounds(kind: Kind): FloatArray {
        val g = geometry(kind)
        val hp = g.headPoints()
        val xs = floatArrayOf(g.startX, g.c1x, g.c2x, g.endX, g.tipX, hp[2], hp[4])
        val ys = floatArrayOf(g.startY, g.c1y, g.c2y, g.endY, g.tipY, hp[3], hp[5])
        return floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
    }

    /**
     * 곡선의 부드러움 검사 — 시작·끝 접선이 화살촉 방향과 맞고(각진 꺾임 0),
     * 모든 제어점이 상자 안에 있는지. 단위 테스트·회귀 검증용.
     */
    fun isSmooth(kind: Kind): Boolean {
        val g = geometry(kind)
        if (!g.fitsUnitBox()) return false
        if (kind == Kind.UTURN) {
            // 시작 직선(수직 상승) → 아치 시작 접선 수직, 아치 끝 접선 수직 → 하강 직선
            if (g.archY.isNaN()) return false
            if (g.c1x != g.startX) return false
            if (g.c2x != g.endX) return false
            if (g.c1y >= g.archY || g.c2y >= g.archY) return false
            // 화살촉은 아래 방향
            return g.tipY > g.baseY && kotlin.math.abs(g.tipX - g.baseX) < 1e-4f
        }
        // 시작 접선 = 수직(위쪽): c1x == startX, c1y < startY
        if (g.c1x != g.startX || g.c1y >= g.startY) return false
        // 끝 접선 = 수평(옆쪽): c2y == endY, tip/base 와 같은 y
        if (g.c2y != g.endY || g.baseY != g.endY || g.tipY != g.endY) return false
        // 곡선이 진행하는 x 방향이 화살촉이 가리키는 방향과 같다
        val curveDx = g.endX - g.c2x
        val headDx = g.tipX - g.baseX
        return curveDx * headDx > 0f
    }
}
