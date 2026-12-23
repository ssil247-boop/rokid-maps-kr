package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.SummaryPoint

/**
 * v0.69 (8): **출발·도착 장소 상세 표시 정책** — 순수 함수.
 *
 * 검색 결과 이름(건물명·관공서명·주차장명) + 행정동(`인천 서구 가정동`)을 합쳐
 * `인천경찰청 · 인천 서구 가정동` 처럼 자세히 보여 준다. 한쪽이 비면 있는 값만 쓰고,
 * 둘 다 없으면 빈 문자열(지어내지 않는다).
 */
object PlaceDetailPolicy {

    const val DETAIL_SEPARATOR = " · "

    /** 상세 명칭 조합: `건물명 · 행정동`. 중복·빈 값은 건너뛴다. */
    fun compose(name: String?, adminLabel: String?, fallbackRoad: String? = null): String {
        val n = name?.trim().orEmpty()
        val a = adminLabel?.trim().orEmpty()
        val r = fallbackRoad?.trim().orEmpty()
        val parts = ArrayList<String>(3)
        if (n.isNotEmpty()) parts.add(n)
        if (a.isNotEmpty() && a != n && !n.contains(a)) parts.add(a)
        if (parts.isEmpty() && r.isNotEmpty()) parts.add(r)
        if (parts.isEmpty()) return ""
        if (parts.size == 1 && r.isNotEmpty() && !parts[0].contains(r) && r != parts[0]) parts.add(r)
        return parts.joinToString(DETAIL_SEPARATOR)
    }

    /**
     * 요약 화면의 출발·도착 포인트에 상세 명칭을 붙인다.
     * 상세가 비어 있으면 원래 포인트를 그대로 돌려준다(구버전·오프라인 호환).
     */
    fun enrichSummary(points: List<SummaryPoint>, originDetail: String?, destDetail: String?): List<SummaryPoint> {
        val o = originDetail?.trim().orEmpty()
        val d = destDetail?.trim().orEmpty()
        if (o.isEmpty() && d.isEmpty()) return points
        return points.map { p ->
            when (p.kind) {
                "depart" -> if (o.isNotEmpty()) p.copy(detail = o) else p
                "arrive" -> if (d.isNotEmpty()) {
                    p.copy(detail = if (p.detail.isBlank()) d else "$d${DETAIL_SEPARATOR}${p.detail}")
                } else p
                else -> p
            }
        }
    }
}
