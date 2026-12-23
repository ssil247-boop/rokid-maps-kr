package com.rokid.hud.phone

import com.rokid.hud.shared.guide.HighwayExitPolicy

/**
 * v6.7 (5): **고속도로 출구 탄력 안내 추적기** — 속도에 맞춘 단계(고속 2km·1km·500m, 중속 1km·500m·300m,
 * 저속 500m·250m)마다 한 번씩 출구 안내를 만든다.
 *
 * 스텝이 바뀌면 단계 이력을 지운다. 같은 단계는 한 번만 돌려준다.
 */
class HighwayExitVoiceTracker {

    private var stepIndex: Int = -1
    private val announcedStages = HashSet<Int>()

    /** 테스트·디버그용 */ fun spokenStages(): Set<Int> = announcedStages.toSet()
    fun currentStepIndex(): Int = stepIndex

    fun reset() {
        stepIndex = -1
        announcedStages.clear()
    }

    /**
     * @return 읽을 문장. 출구 안내가 아니거나 아직 단계에 닿지 않았거나 이미 읽었으면 null.
     */
    fun announce(index: Int, guide: HighwayGuide?, distM: Double, speedKmh: Float): String? {
        if (guide == null || guide.kind != HighwayGuideKind.EXIT) return null
        if (index != stepIndex) {
            stepIndex = index
            announcedStages.clear()
        }
        val stages = HighwayExitPolicy.stageDistancesM(speedKmh)
        // v6.8 (B-01): 실제 남은 거리보다 멀리 지나온 단계는 소진 처리한다.
        //   - 단계 상수(2km/1km/500m)가 아니라 **실제 남은 거리**로 문구를 만든다(1.4km에서 "2km 앞" 금지).
        //   - 속도 회복/스텝 전환으로 먼 단계가 뒤늦게 열려도 이미 지나온 먼 거리 단계는 다시 읽지 않는다.
        val stage = HighwayExitPolicy.nextStage(stages, distM, announcedStages) ?: return null
        announcedStages.addAll(HighwayExitPolicy.fartherStages(stages, stage))
        announcedStages.add(stage)
        return V53HighwayGuidancePolicy.advanceVoice(guide, distM.coerceAtLeast(0.0))
    }
}
