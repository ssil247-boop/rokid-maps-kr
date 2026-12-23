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
        val stage = HighwayExitPolicy.nextStage(stages, distM, announcedStages) ?: return null
        announcedStages.add(stage)
        return V53HighwayGuidancePolicy.advanceVoice(guide, stage.toDouble())
    }
}
