package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.LandmarkItem

/**
 * v0.76 (WALK-BUILDING-OUTLINE-01): **도보 지도 — 얇은 건물 외곽선 + 랜드마크(역·출구 등) 이름**.
 *
 * 발니님 확정(2026-12-25 `"응. 그래 너 생각이 좋겠다"`):
 *  - 시야 가림·눈부심 방지를 위해 **면을 꽉 채운(솔리드) 녹색 건물 블록 금지** — 얇은 외곽선(라인)으로 연하게만.
 *  - **보행 경로·내 위치 화살표·회전 방향 화살표**는 굵고 진하게 최우선 유지.
 *  - 주요 랜드마크(`서울역`·`3번 출구` 등) 이름을 함께 표시.
 *  - v0.74 WALKMAP-01 안전선(512px 상한·64MB 캐시·Throwable 방어) 유지.
 */
object WalkMapPolicy {
    /** 건물 외곽선 선 굵기(px) — 얇게 */
    const val BUILDING_OUTLINE_STROKE_PX = 1.0f
    /** 건물 외곽선 밝기 배율(0~1) — 연하게 */
    const val BUILDING_OUTLINE_ALPHA = 0.55f
    /** 건물 면 채움 금지(솔리드 블록 금지) */
    const val BUILDING_FILL_ALLOWED = false
    /** 도보 타일(건물 윤곽선) 비트맵 알파(0~255) — 도로·경로선보다 뒤로 물러나게 */
    const val WALK_TILE_ALPHA = 176
    /** 도보 미니맵에 표시할 랜드마크 최대 개수·반경(m) */
    const val LANDMARK_MAX = 4
    const val LANDMARK_RADIUS_M = 140.0
    /** 랜드마크 이름 글자 크기(px, 480 기준) */
    const val LANDMARK_TEXT_SIZE = 9.5f
    /** 출구(3번 출구 등) 이름 판정 */
    private val EXIT_REGEX = Regex("(\\d+\\s*번\\s*출구|출입구|출구)$")

    fun isExitName(name: String): Boolean = EXIT_REGEX.containsMatchIn(name.trim())

    /**
     * 도보 미니맵에 그릴 주요 랜드마크 — 이름이 있고 반경 안인 것, 가까운 순.
     * 역·출구를 먼저 보여 주고 같은 이름·너무 가까운 중복은 하나만 남긴다.
     */
    fun visibleLandmarks(
        items: List<LandmarkItem>,
        lat: Double,
        lng: Double,
        radiusM: Double = LANDMARK_RADIUS_M,
        maxCount: Int = LANDMARK_MAX
    ): List<LandmarkItem> {
        if (items.isEmpty() || !lat.isFinite() || !lng.isFinite() || lat == 0.0 || lng == 0.0) return emptyList()
        val scored = items
            .filter { it.name.isNotBlank() && it.lat.isFinite() && it.lng.isFinite() && it.lat != 0.0 && it.lng != 0.0 }
            .map { it to TransitMapIconPolicy.haversineM(lat, lng, it.lat, it.lng) }
            .filter { it.second <= radiusM }
            .sortedWith(compareBy({ if (it.first.kind == "station" || isExitName(it.first.name)) 0 else 1 }, { it.second }))
        val out = ArrayList<LandmarkItem>()
        for ((lm, _) in scored) {
            if (out.any { it.name == lm.name }) continue
            out.add(lm)
            if (out.size >= maxCount) break
        }
        return out
    }

    /**
     * 건물 외곽선 알파(0~255) — 면 채움은 항상 0(솔리드 금지), 선은 [baseAlpha] 에 연함 배율을 곱한다.
     */
    fun outlineFillAlpha(baseAlpha: Int): Int = if (BUILDING_FILL_ALLOWED) baseAlpha else 0

    fun outlineStrokeAlpha(baseAlpha: Int): Int = (baseAlpha * BUILDING_OUTLINE_ALPHA).toInt().coerceIn(24, 255)

    fun outlineStrokeWidth(level: Int): Float = when (level) {
        1 -> 1.2f
        else -> BUILDING_OUTLINE_STROKE_PX
    }
}
