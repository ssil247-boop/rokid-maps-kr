package com.rokid.hud.phone

/**
 * v6.1 N-06: **제한속도 하향 예고 코치 조건** — 순수 Kotlin 계산.
 *
 * v6.0 조건(`!inZone && distanceM in 1..150`)은 `SchoolZoneTracker` 가 `distanceM` 을 구역 **중심**까지
 * 거리로 주고 실DB 보호구역 반경이 전부 150m 라서 `!inZone`(중심거리>150) 과 `≤150` 이 공집합이었다.
 * 이제 구역 **경계**까지 남은 거리(중심거리 − 반경)가 150m 안일 때 1회 발동한다(실DB 반경 150m → 중심 151~300m).
 */
object SchoolZoneCoachPolicy {
    /** 구역 경계까지 이 거리(m) 안일 때 하향 예고 */
    const val COACH_LEAD_M = 150

    fun edgeDistM(centerDistM: Int, radiusM: Int): Int = centerDistM - radiusM

    fun shouldCoach(inZone: Boolean, centerDistM: Int, radiusM: Int): Boolean {
        if (inZone) return false
        val edge = edgeDistM(centerDistM, radiusM)
        return edge in 1..COACH_LEAD_M
    }
}
