package com.rokid.hud.phone

import com.rokid.hud.shared.guide.ConfusingForkPolicy

/**
 * v0.92 (OPT-08 RESYNC-STATE-BUILDER-PARITY-01): **실시간 상태 빌더 ↔ 안경 리싱크 빌더 공용 판정**.
 *
 * 실주행 상태를 만드는 두 곳(`HudStreamingService.onLocationUpdateInternal` 실시간 빌더와
 * `currentStateMessage` 리싱크 빌더)이 `nextTurnCaution`·`highwayAheads` 를 서로 다르게 계산해
 * 안경 재연결(resync) 순간에 `주의요망` 이 사라지거나 고속 이정표가 빠지던 불일치를 없앤다.
 * 순수 함수라 JVM 단위 테스트로 같은 입력 → 같은 출력을 고정한다.
 */
object StateBuilderParityPolicy {

    /**
     * 고속도로 이정표(`highwayAheads`)를 표시할 조건 — 실시간·리싱크 공용.
     * v6.8 (A-04): `tmapRoadCategory` 0/1(고속국도·도시고속) 도 포함한다.
     */
    fun highwayAheadsGate(
        roadClassIsHighway: Boolean,
        hasHighwayGuide: Boolean,
        highwayEntryKey: String,
        tmapRoadCategory: Int
    ): Boolean = roadClassIsHighway || hasHighwayGuide || highwayEntryKey == "enter" ||
        tmapRoadCategory == 0 || tmapRoadCategory == 1

    /**
     * 헷갈리는 연속 분기(`nextTurnCaution` 근거) — 실시간·리싱크 공용.
     * `secondInstruction`·`highwaySide` 를 두 빌더 모두 넘긴다.
     */
    fun confusingFork(
        highway: Boolean,
        structureKind: String?,
        underpass: String?,
        highwayEntry: String?,
        instruction: String?,
        rawManeuver: String,
        highwaySide: String,
        nextManeuver: String?,
        nextGapM: Double,
        nextInstruction: String?
    ): ConfusingForkPolicy.ConfusingFork? = ConfusingForkPolicy.detect(
        highway = highway,
        structureKind = structureKind,
        underpass = underpass,
        highwayEntry = highwayEntry,
        instruction = instruction,
        firstManeuver = (rawManeuver + " " + highwaySide).trim(),
        secondManeuver = nextManeuver,
        gapM = nextGapM,
        secondInstruction = nextInstruction,
        highwaySide = highwaySide
    )
}
