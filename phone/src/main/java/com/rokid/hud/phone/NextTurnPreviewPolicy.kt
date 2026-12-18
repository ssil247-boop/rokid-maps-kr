package com.rokid.hud.phone

import com.rokid.hud.shared.guide.LaneGuidePolicy
import kotlin.math.roundToInt

/**
 * v3.2 **다다음 회전 예고** — 지금 안내 중인 회전(교차로)을 지나 바로 이어지는 회전이
 * 가까이(400m 이하) 있을 때 안경 HUD 의 `이어서 110m ↰` 예고를 만들기 위한 순수 계산이다.
 *
 * 사용자 요청(2026-12-18): "가까운 다다음 회전 예고 (`이어서 ○○m ↰`)"
 *
 *  - 지금 회전 다음 스텝부터 차례로 보며 **회전 스텝(좌·우·유턴·회전교차로 — [LaneGuidePolicy.showsForManeuver])**
 *    을 찾는다. 그 사이의 직진·출발·도착 스텝은 건너뛴다.
 *  - 그 회전까지의 거리(현재 회전 지점 → 다다음 회전 지점)가 [MAX_GAP_M] 이하일 때만 예고를 돌려준다.
 *  - 거리는 차량 HUD 와 같은 10m 단위(20m 미만은 1m)로 반올림해 1초마다 글자가 흔들리지 않게 한다.
 *
 * 안드로이드에 의존하지 않아 JVM 단위 테스트로 검증한다.
 */
data class NextTurnPreview(val maneuver: String, val distanceM: Int)

object NextTurnPreviewPolicy {

    /** 예고를 띄우는 최대 거리(m) — 현재 회전 지점에서 다다음 회전까지. */
    const val MAX_GAP_M = 400.0

    /** 이보다 가까우면 같은 교차로 안의 회전으로 보고 예고를 띄우지 않는다(m). */
    const val MIN_GAP_M = 5.0

    /** 이 스텝이 회전 안내(좌·우·유턴·회전교차로)인가. 직진·출발·도착은 아니다. */
    fun isTurnStep(step: NavigationStep): Boolean = LaneGuidePolicy.showsForManeuver(step.maneuver)

    /**
     * 다다음 회전 예고를 찾는다.
     *
     * @param steps 전체 스텝
     * @param currentTurnIndex 지금 안내 중인 회전 스텝 번호([NavigationManager.currentGuidanceTurn] 의 index)
     * @param gapFromCurrentTurn 지금 회전 지점에서 해당 스텝 지점까지의 거리(m)를 재는 함수
     * @return 방향과 거리. 이어지는 회전이 없거나 400m 넘게 떨어져 있으면 null.
     */
    fun find(
        steps: List<NavigationStep>,
        currentTurnIndex: Int,
        gapFromCurrentTurn: (NavigationStep) -> Double
    ): NextTurnPreview? {
        if (currentTurnIndex !in steps.indices) return null
        for (i in (currentTurnIndex + 1) until steps.size) {
            val s = steps[i]
            if (!isTurnStep(s)) continue
            if (s.locationLat == 0.0 && s.locationLng == 0.0) return null
            val gap = gapFromCurrentTurn(s)
            if (gap.isNaN() || gap < MIN_GAP_M || gap > MAX_GAP_M) return null
            return NextTurnPreview(s.maneuver, roundMeters(gap))
        }
        return null
    }

    /** 거리 글자 반올림 — 20m 미만은 1m 그대로, 그 이상은 10m 단위(차량 HUD 의 거리 표기와 같다). */
    fun roundMeters(gapM: Double): Int {
        if (gapM < 20.0) return gapM.roundToInt().coerceAtLeast(0)
        return ((gapM / 10.0).roundToInt() * 10).coerceAtLeast(0)
    }
}
