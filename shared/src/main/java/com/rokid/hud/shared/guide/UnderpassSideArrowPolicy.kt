package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.hypot

/**
 * v0.99 (#11 `v0.99-UNDERPASS-SIDE-ARROW-CURVE-01`): **지하차도 옆길 화살표 기하 SSOT** — 순수 Kotlin.
 *
 * 발니님 지시(2027-01-02 09:50 · 09:55): *"지하차도 옆길 안내시 화살표는 지하차도 안으로 되어있음"*,
 * *"지하차도 방향으로 화살표 그려지다 곡선을 이용 우측으로 화살표 이동하게"*.
 *
 * 규칙:
 *  - **지하차도 아치 안에 진행 화살표를 그리지 않는다** — 지하차도는 비진행(흐린 실루엣 + `X` 컷아웃)만.
 *  - 옆길 화살표는 **단일 연속 3차 베지어 1개**: 중앙(지하차도 방향)에서 **수직 상승 출발** → 부드럽게 휘어
 *    옆길(오른쪽 `side=+1` / 왼쪽 `side=-1` 은 좌우 대칭)로 빠져나가 올라간다. `ROUND` cap/join.
 *
 * 좌표계: 단위 상자 `0..1` (x 오른쪽, y 아래).
 */
object UnderpassSideArrowPolicy {

    /** 지하차도 아치 안쪽에 진행 화살표를 그리는가 — 항상 false(비진행 실루엣 + X 만). */
    const val ARCH_FORWARD_ARROW_ALLOWED = false

    data class Geometry(
        val side: Int,
        val startX: Float, val startY: Float,
        val c1x: Float, val c1y: Float,
        val c2x: Float, val c2y: Float,
        val endX: Float, val endY: Float,
        val tipX: Float, val tipY: Float,
        val halfW: Float
    ) {
        val baseX: Float get() = endX
        val baseY: Float get() = endY

        /** 화살촉 좌/우 밑변 꼭짓점 — 줄기 방향에 수직으로 [halfW] 만큼 벌린다. */
        fun headPoints(): FloatArray {
            val dx = tipX - baseX
            val dy = tipY - baseY
            val len = hypot(dx.toDouble(), dy.toDouble()).toFloat().takeIf { it > 1e-5f } ?: 1f
            val ux = dx / len
            val uy = dy / len
            val px = -uy * halfW
            val py = ux * halfW
            return floatArrayOf(tipX, tipY, baseX + px, baseY + py, baseX - px, baseY - py)
        }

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

    /** v1.01: 옆길 화살표 시작 x(단위 상자) — SunkenUnderpassPolicy 가 옹벽 바깥 여부를 검증할 때 쓴다. */
    const val RIGHT_START_X = 0.40f

    /** 오른쪽 옆길 — 중앙에서 수직 상승 출발, 오른쪽 위로 부드럽게 휘어 빠진다. */
    private val RIGHT = Geometry(
        side = 1,
        startX = RIGHT_START_X, startY = 1.00f,
        c1x = 0.40f, c1y = 0.58f,
        c2x = 0.56f, c2y = 0.46f,
        endX = 0.80f, endY = 0.30f,
        tipX = 0.908f, tipY = 0.228f,
        halfW = 0.11f
    )

    /** 왼쪽 옆길 — 오른쪽의 정확한 좌우 대칭(x → 1 − x). */
    private val LEFT = Geometry(
        side = -1,
        startX = 1f - RIGHT.startX, startY = RIGHT.startY,
        c1x = 1f - RIGHT.c1x, c1y = RIGHT.c1y,
        c2x = 1f - RIGHT.c2x, c2y = RIGHT.c2y,
        endX = 1f - RIGHT.endX, endY = RIGHT.endY,
        tipX = 1f - RIGHT.tipX, tipY = RIGHT.tipY,
        halfW = RIGHT.halfW
    )

    fun geometry(side: Int): Geometry = if (side < 0) LEFT else RIGHT

    /** 시작점이 중앙(지하차도 방향)인가 — |x − 0.5| ≤ 0.12. */
    fun startsAtCenter(side: Int): Boolean = abs(geometry(side).startX - 0.5f) <= 0.12f

    /** 단일 연속 베지어 곡선이 매끄러운가: 시작 접선 수직 상승 · 끝 접선이 옆길 방향 · 화살촉 방향 일치. */
    fun isSmooth(side: Int): Boolean {
        val g = geometry(side)
        if (!g.fitsUnitBox()) return false
        // 시작 접선 = 수직 위쪽: c1x == startX, c1y < startY
        if (g.c1x != g.startX || g.c1y >= g.startY) return false
        // 곡선이 옆(side) 방향으로 휘어 나간다: 제어점 x 가 진행 방향으로 단조 증가/감소
        val dir = if (side < 0) -1f else 1f
        if ((g.c1x - g.startX) * dir < 0f) return false
        if ((g.c2x - g.c1x) * dir < 0f) return false
        if ((g.endX - g.c2x) * dir <= 0f) return false
        // 끝 접선·화살촉이 같은 옆 방향을 향한다
        val curveDx = g.endX - g.c2x
        val headDx = g.tipX - g.baseX
        if (curveDx * headDx <= 0f) return false
        // 위로 올라간다(끝 y < 시작 y)
        return g.endY < g.startY && g.tipY < g.endY + 0.15f
    }

    /** 베지어 위의 점 — [t] 0..1. */
    fun pointAt(side: Int, t: Float): FloatArray {
        val g = geometry(side)
        val mt = 1f - t
        val x = mt * mt * mt * g.startX + 3f * mt * mt * t * g.c1x + 3f * mt * t * t * g.c2x + t * t * t * g.endX
        val y = mt * mt * mt * g.startY + 3f * mt * mt * t * g.c1y + 3f * mt * t * t * g.c2y + t * t * t * g.endY
        return floatArrayOf(x, y)
    }

    /** 곡선 점열(기본 32점) — 화면 그리기·렌더 테스트용. */
    fun sample(side: Int, n: Int = 32): List<FloatArray> = (0..n).map { pointAt(side, it.toFloat() / n) }
}
