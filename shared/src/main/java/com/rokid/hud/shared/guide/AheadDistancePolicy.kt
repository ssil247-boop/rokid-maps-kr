package com.rokid.hud.shared.guide

/**
 * v0.95 (#1 `HWY-SIGNBOARD-PASSED-IC-FILTER-01` · #7 `V95-VIA-POINTS-PASSED-FILTER-01`):
 * **이미 지나온 IC/JC/경유지 되살아남 방지** — 앞선 항목만 남기는 순수 거리 필터.
 *
 * 기존 `NavigationManager.alongRouteDistanceTo` 는 경로 진행거리 차이 `turnProgress - fix.progressM` 이
 * 음수(이미 지나감)일 때 **양수 직선거리로 폴백**했다. 그래서 호출부의 `if (d < 0) continue` 필터가 항상
 * 거짓(죽은 필터)이 되어, 지나온 `서인천IC`·경유지가 양수 거리로 되살아나 이정표·경유지 라벨에 남았다.
 *
 * 규칙:
 *  - 부호 있는 경로 진행거리([signedM])를 알면 그 값을 쓴다. `-PASSED_TOLERANCE_M`(-15m) 보다 뒤면 **지난 것**으로 제외.
 *  - 소폭 GPS 오차(-15m ≤ signed < 0)는 아직 지나지 않은 것으로 보고 남은 거리 0m 로 본다.
 *  - 부호 있는 거리를 모르면(NaN — 경로 매칭 미수립) 직선거리로 폴백하되, 진행 방향 뒤쪽([fallbackAhead] = false)은 버린다.
 */
object AheadDistancePolicy {

    /** 지난 것으로 확정하는 여유(m) — 이보다 더 뒤(-15m 미만)면 지난 항목 */
    const val PASSED_TOLERANCE_M = 15.0

    /**
     * 앞선 남은 거리(m). 지났거나 진행 방향 뒤쪽이면 null(표시하지 않는다).
     * @param signedM 경로 진행거리 기준 부호 있는 남은 거리(m, 지나면 음수). 모르면 NaN
     * @param straightM 직선거리(m) — 경로 매칭이 없을 때만 쓰는 폴백
     * @param fallbackAhead 부호 있는 거리가 없을 때 직선거리를 써도 되는가(진행 방향 앞쪽인가)
     */
    fun aheadDistance(signedM: Double, straightM: Double, fallbackAhead: Boolean = true): Double? {
        if (signedM.isFinite()) {
            if (signedM < -PASSED_TOLERANCE_M) return null
            return signedM.coerceAtLeast(0.0)
        }
        if (!fallbackAhead) return null
        if (!straightM.isFinite() || straightM < 0.0) return null
        return straightM
    }

    /** 부호 있는 거리로 보면 이미 지난 항목인가(소폭 오차 여유 포함). NaN 은 지난 것이 아니다. */
    fun isPassed(signedM: Double): Boolean = signedM.isFinite() && signedM < -PASSED_TOLERANCE_M
}
