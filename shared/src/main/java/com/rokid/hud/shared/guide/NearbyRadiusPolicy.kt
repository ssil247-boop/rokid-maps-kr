package com.rokid.hud.shared.guide

import kotlin.math.roundToInt

/**
 * v6.3 (사용자 지시 5): **주변 목적지 단계별 반경 검색** — 순수 Kotlin(JVM 테스트 대상).
 *
 * - 기본: 내 주변 `1km` → 결과 `3곳 미만`이면 `3km` → 그래도 부족하면 `전국`(반경 제한 없음).
 * - 차량·EV(고속 주행·충전): `3km → 10km → 전국`.
 * - 고유 지명·시설명(`인천공항`, `강남역` …)은 2회 API 낭비 없이 바로 전국 검색.
 * - 결과는 가까운 순 정렬 + `127m`, `1.2km` 거리 표기.
 *
 * 반경 값 `null` 은 "전국(반경 제한 없음)"을 뜻한다.
 */
object NearbyRadiusPolicy {

    const val MIN_RESULTS = 3

    /** 검색 단계 목록(미터, 마지막은 null=전국). */
    fun stages(modeKey: String, isEv: Boolean = false): List<Int?> {
        val vehicle = isEv || modeKey.equals("driving", true)
        return if (vehicle) listOf(3_000, 10_000, null) else listOf(1_000, 3_000, null)
    }

    /**
     * 지금 단계의 결과 수가 충분한지. 부족하면 다음 단계로 넘어간다.
     * @return 다음 단계 인덱스, 마지막이면 -1
     */
    fun nextStage(stageIndex: Int, resultCount: Int, stages: List<Int?>): Int {
        if (resultCount >= MIN_RESULTS) return -1
        return if (stageIndex + 1 < stages.size) stageIndex + 1 else -1
    }

    /** 고유 지명·시설명 판정 — 이런 이름은 반경을 넓혀 가며 두 번 호출하지 않고 바로 전국 검색. */
    fun isUniqueLandmark(query: String): Boolean {
        val q = query.replace(" ", "").trim()
        if (q.length < 2) return false
        // 역·공항·터미널·대학교·병원·관공서·랜드마크 접미어
        val suffixes = listOf(
            "역", "공항", "터미널", "대학교", "대학", "병원", "시청", "구청", "군청", "도청",
            "박물관", "미술관", "궁", "타워", "랜드마크", "아울렛", "백화점", "마트", "휴게소",
            "IC", "JC", "출구", "해수욕장", "유원지", "공원", "체육관", "경기장", "성당", "사찰"
        )
        if (suffixes.any { q.endsWith(it, ignoreCase = true) || q.contains(it) }) return true
        return false
    }

    /** 마지막 검색 반경(m)이었던 결과를 더 가까운 순으로 정렬(반경 제한이면 그 안만). */
    fun <T> filterAndSort(
        items: List<T>,
        radiusM: Int?,
        distanceOf: (T) -> Double
    ): List<T> {
        val within = if (radiusM == null) items else items.filter { distanceOf(it) <= radiusM }
        return within.sortedBy { distanceOf(it) }
    }

    /** 거리 표기 — 1km 미만 `127m`, 이상 `1.2km`. */
    fun distanceLabel(distanceM: Double): String {
        if (!distanceM.isFinite() || distanceM < 0.0) return "--"
        if (distanceM < 1000.0) return "${distanceM.roundToInt()}m"
        val s = String.format(java.util.Locale.US, "%.1f", distanceM / 1000.0)
        return s.removeSuffix(".0") + "km"
    }

    /** 단계 안내 문구 — 예: `주변 1km`, `주변 3km`, `전국` (결과 없을 때 확장 안내에 쓴다) */
    fun stageLabel(radiusM: Int?): String =
        if (radiusM == null) "전국" else "주변 " + (if (radiusM >= 1000) "${radiusM / 1000}km" else "${radiusM}m")
}
