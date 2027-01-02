package com.rokid.hud.shared.guide

/**
 * v1.01 (#2 `v1.01-UNDERPASS-SUNKEN-GEOMETRY-01`) — **내려가는 지하차도(썬큰 포털) 기하 SSOT**(순수 Kotlin).
 *
 * v1.00 까지의 지하차도 그림(얇은 철사 돔 아치)은 지상 터널과 구분이 어려웠다.
 * v1.01 은 **상판 가로 슬래브 + 난간 + 사선 옹벽 + 안쪽으로 좁아지는 깊이 리브 + 원형 `×` 진입금지**로
 * "내려가는 지하차도"를 직관적으로 그린다.
 *
 * 좌표계: 중앙 확장 도식의 로컬 상자 `220 × 100` (x 오른쪽, y 아래). 지하차도는 왼쪽에 두고
 * 옆길 화살표([UnderpassSideArrowPolicy], 시작 x = 0.40 × 220 = 88)는 **옹벽 바깥 바닥**에서 출발한다.
 * 좌측 옆길(`side_left`)은 이 기하를 PovBox 가 X축 대칭(미러)한다 — 별도 좌우 반전 없음.
 */
object SunkenUnderpassPolicy {

    /** 로컬 상자 폭·높이 */
    const val BOX_W = 220f
    const val BOX_H = 100f

    /** 지하차도 중심 x (왼쪽 치우침 — 옆길 화살표 자리 확보) */
    const val CX = 44f
    /** 상판(가로 슬래브) 위/아래 */
    const val DECK_TOP = 50f
    const val DECK_BOTTOM = 60f
    /** 상판 반폭 — 상판 x = CX ± DECK_HALF (10 .. 78) */
    const val DECK_HALF = 34f
    /** 난간(상판 위 짧은 세로 살) 높이 */
    const val RAIL_H = 5f
    /** 지면선 y */
    const val GROUND_Y = 92f
    /** 사선 옹벽: 상판 아래쪽 폭(반폭) → 지면 폭(반폭) — 안쪽으로 좁아진다(원근) */
    const val WALL_TOP_HALF = 27f
    const val WALL_BOT_HALF = 18f
    /** 깊이 리브(안쪽으로 좁아지는 2겹 사다리꼴) — 반폭·상단 y */
    val DEPTH_BANDS: List<FloatArray> = listOf(
        floatArrayOf(18f, 66f), // 반폭, 상단 y  → 바닥 y=GROUND_Y
        floatArrayOf(11f, 73f)
    )
    /** 원형 `×` 진입금지 표시 중심·반지름 */
    const val X_CX = CX
    const val X_CY = 78f
    const val X_R = 9.5f
    /** 옆길 화살표 시작 x — UnderpassSideArrowPolicy 의 startX(0.40) × BOX_W */
    const val SIDE_ARROW_START_X = UnderpassSideArrowPolicy.RIGHT_START_X * BOX_W

    /** 오른쪽 사선 옹벽의 x(y) — 상단(DECK_BOTTOM)에서 지면(GROUND_Y)까지 선형으로 좁아진다. */
    fun rightWallX(y: Float): Float {
        val t = ((y - DECK_BOTTOM) / (GROUND_Y - DECK_BOTTOM)).coerceIn(0f, 1f)
        return CX + WALL_TOP_HALF + (WALL_BOT_HALF - WALL_TOP_HALF) * t
    }

    /** 왼쪽 사선 옹벽의 x(y) */
    fun leftWallX(y: Float): Float = 2f * CX - rightWallX(y)

    /** 옆길 화살표가 옹벽·상판 바깥 바닥에서 출발하는가 — 화살표 굵기(반폭 6)까지 고려. */
    fun sideArrowOutsideWalls(halfStroke: Float = 6f): Boolean {
        if (SIDE_ARROW_START_X - halfStroke < CX + DECK_HALF) return false
        if (SIDE_ARROW_START_X - halfStroke < rightWallX(GROUND_Y)) return false
        // 화살표가 수직 상승하는 구간(상판 높이까지)에서도 상판 오른쪽 끝보다 바깥이어야 한다
        return SIDE_ARROW_START_X - halfStroke >= CX + DECK_HALF
    }

    /** 상판·난간·옹벽·깊이 리브·`×` 점 목록이 모두 로컬 상자(0..220, 0..100) 안인가. */
    fun fitsBox(): Boolean {
        if (CX - DECK_HALF < 0f || CX + DECK_HALF > BOX_W) return false
        if (DECK_TOP - RAIL_H < 0f || GROUND_Y > BOX_H) return false
        if (X_CY - X_R < DECK_BOTTOM || X_CY + X_R > GROUND_Y + 1f) return false
        if (X_CX - X_R < leftWallX(X_CY) - 1f || X_CX + X_R > rightWallX(X_CY) + 1f) return false
        return rightWallX(GROUND_Y) < SIDE_ARROW_START_X
    }

    /** 좌우 대칭 검증 — [side] 의 옆길 화살표(UnderpassSideArrowPolicy)와 지하차도 기하의 상대 위치. */
    fun sidesSymmetric(): Boolean = UnderpassSideArrowPolicy.geometry(1).side == 1 &&
        UnderpassSideArrowPolicy.geometry(-1).side == -1
}
