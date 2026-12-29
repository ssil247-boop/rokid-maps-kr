package com.rokid.hud.shared.guide

/**
 * v6.8 (A-08 / E-01 / H-03): **어린이보호구역 인근 대로변 30 오표시 차단** — 순수 계산(공용).
 *
 * 내장 보호구역 DB(`kr_school_zones.bin.gz`, 12,413곳)는 모두 중심점 + 반경 150m 원이다.
 * 그대로 쓰면 테헤란로 도성초 앞(중심에서 93m) 같은 **대로 본선**에서도 30km/h 로 덮였다.
 * 도로 등급(TMAP roadCategory: 0 고속국도 · 1 도시고속 · 2 국도 · 3~4 지방도 · 5~7 주요도로 · 8+ 기타/이면)과
 * 보호구역 중심에서의 거리를 함께 보고 **실제 보호구역 도로 구간 안일 때만** 30을 적용한다.
 *
 * - 고속국도·도시고속(0·1): 보호구역 30을 절대 덮지 않는다(본선 제한속도 유지).
 * - 주요도로·대로(5~7): 보호구역 중심 30m 안(실제 도로변 구간)일 때만 인정.
 * - 국도·지방도(2~4): 중심 80m 안일 때만 인정.
 * - 등급을 모르면(-1 등): 기존처럼 반경 안이면 인정(보수적).
 *
 * 공식 보호구역 도로구간(폴리라인) 데이터가 확보되면 이 정책을 교체한다(현재는 등급·거리 근사).
 */
object SchoolZoneGuardPolicy {

    const val MAJOR_ROAD_ZONE_RADIUS_M = 30
    const val NATIONAL_ROAD_ZONE_RADIUS_M = 80

    /**
     * 이 도로 등급에서 보호구역 30km/h 제한을 적용할지.
     * v0.70 (속도-05): 등급 미상(-1 등)은 기본 false(대로 우선) — 다만 보호구역 표지·30 카메라 같은
     *   근거([zoneEvidence])가 있으면 인정한다. 150m 원이 대로 본선까지 30으로 덮던 문제를 막는다.
     */
    fun effective(inZone: Boolean, zoneDistM: Int, roadCategory: Int, zoneEvidence: Boolean = false): Boolean {
        if (!inZone) return false
        return when (roadCategory) {
            0, 1 -> false
            5, 6, 7 -> zoneDistM in 0..MAJOR_ROAD_ZONE_RADIUS_M
            2, 3, 4 -> zoneDistM in 0..NATIONAL_ROAD_ZONE_RADIUS_M
            else -> zoneEvidence
        }
    }

    /**
     * v0.90 (W-03): **이 도로 등급에서 보호구역 제한속도가 실제로 적용되는가** —
     * 접근 중(!inZone) 하향 예고 코치([com.rokid.hud.phone.SchoolZoneCoachPolicy])의 배선 조건.
     * [effective] 에 구역 안·중심 거리 0 을 넣어 등급 판정만 꺼낸다(고속·도시고속 0/1 은 false).
     */
    fun zoneAppliesOn(roadCategory: Int, zoneEvidence: Boolean = false): Boolean =
        effective(true, 0, roadCategory, zoneEvidence)
}
