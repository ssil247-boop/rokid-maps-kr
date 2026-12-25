package com.rokid.hud.phone

/**
 * v2.24: 지금 안내해야 할 **회전 지점(교차로)** 선택기 — 순수 계산이라 단위 테스트로 검증한다.
 *
 * 내비게이션은 회전 **150m 전**에 다음 스텝으로 미리 넘어간다(안경 HUD 가 미리 다음 안내를 보여 주도록).
 * 그래서 `currentStepIndex` 만 보고 "다음 지점"을 고르면, 회전 100m·임박 안내와 안경 교차로 집중 지도가
 * 회전을 지나가기도 전에 사라진다.
 *
 * 이 선택기는 넘어온 회전점을 **아직 지나지 않았으면 계속 그 지점**을 고르고, 지나간 뒤에만 다음 지점으로
 * 넘어간다. 지나갔는지는 그 지점까지의 **최소 거리**를 기억해 판정한다 — 거리가 다시 늘어나면 지나간 것.
 */
class GuidanceTurnTracker {

    companion object {
        /**
         * 최소 거리보다 이만큼 멀어지면 "지나갔다"로 본다(m).
         * v0.77 (TURN-SPEED-LOOKAHEAD-01): 20m → 8m — 회전을 지난 뒤 지난 안내 글씨·화살표를 즉시 지우기 위해 민감도를 높였다.
         */
        const val PASSED_MARGIN_M = 8.0
        /** v0.77: 경로 진행거리 기준 부호 있는 거리가 이보다 뒤(음수)면 아직 거리 최소값을 기다리지 않고 즉시 통과로 본다(m). */
        const val PASSED_SIGN_M = 1.5
    }

    private var trackedIndex = -1
    private var minDistM = Double.MAX_VALUE
    /** v0.76 (CENTER-CLEAR-TURN-01): 방금 지나간(통과한) 회전 지점 번호 — 없으면 -1. */
    private var passedIndex = -1

    /** 경로가 바뀌거나 안내가 끝나면 초기화한다. */
    fun reset() {
        trackedIndex = -1
        minDistM = Double.MAX_VALUE
        passedIndex = -1
    }

    /** 지금 추적 중인 스텝 번호(테스트·디버그용). */
    fun trackedStepIndex(): Int = trackedIndex

    /** v0.76: 마지막으로 통과한 회전 지점 번호(테스트·디버그용). */
    fun lastPassedIndex(): Int = passedIndex

    /**
     * @param currentStepIndex 지금 스텝 번호
     * @param stepCount 전체 스텝 수
     * @param hasPoint 그 스텝에 좌표가 있는지
     * @param distanceAt 그 스텝 지점까지 남은 거리(m, 부호는 무시)
     * @return 안내할 회전 지점 번호. 없으면 null.
     */
    fun select(
        currentStepIndex: Int,
        stepCount: Int,
        hasPoint: (Int) -> Boolean,
        distanceAt: (Int) -> Double,
        /** v0.77 (TURN-SPEED-LOOKAHEAD-01): 경로 진행거리 기준 **부호 있는** 남은 거리(지나면 음수). 모르면 NaN. */
        signedDistanceAt: ((Int) -> Double)? = null
    ): Int? {
        fun passedBySign(i: Int): Boolean {
            val s = signedDistanceAt?.invoke(i) ?: return false
            return s.isFinite() && s < -PASSED_SIGN_M
        }
        var idx = if (currentStepIndex == 0) 1 else currentStepIndex
        // v0.70 (LA-02): 연속 교차로 간격이 150m 보다 좁으면 currentStepIndex 가 앞 교차로를 다 지나기도
        //   전에 다음 교차로로 넘어간다. 아직 추적 중인 이전 회전점이 **지나지 않았으면** 그것을 계속 안내한다.
        if (trackedIndex in 0 until idx && trackedIndex < stepCount && hasPoint(trackedIndex)) {
            val dTracked = kotlin.math.abs(distanceAt(trackedIndex))
            if (dTracked < minDistM) minDistM = dTracked
            if (passedBySign(trackedIndex)) {
                // v0.77: 회전점을 막 지났다(경로 진행거리 음수) → 즉시 통과
                passedIndex = trackedIndex
                idx = maxOf(idx, trackedIndex + 1)
            } else if (dTracked <= minDistM + PASSED_MARGIN_M) return trackedIndex
            else {
                // v0.76 (CENTER-CLEAR-TURN-01): 추적 중이던 회전 지점을 지나 다음 회전으로 넘어갔다.
                passedIndex = trackedIndex
            }
        }
        while (idx < stepCount) {
            if (!hasPoint(idx)) {
                idx++
                continue
            }
            // 부호 있는 거리를 넘겨도 되도록 절댓값으로 다룬다(지나면 음수 → 여전히 "가까움").
            val d = kotlin.math.abs(distanceAt(idx))
            if (idx == currentStepIndex) {
                if (trackedIndex != idx) {
                    trackedIndex = idx
                    minDistM = d
                } else if (d < minDistM) {
                    minDistM = d
                }
                if (d <= minDistM + PASSED_MARGIN_M && !passedBySign(idx)) return idx
                // v0.76 (CENTER-CLEAR-TURN-01): 현재 안내 중인 회전점을 지나 거리가 "최소거리+여유"보다 멀어졌다.
                // v0.77: 경로 진행거리가 음수(이미 통과)면 여유를 기다리지 않고 즉시 통과 처리.
                passedIndex = idx
                idx++
                continue
            }
            return idx
        }
        return null
    }
}
