package com.rokid.hud.phone

import kotlin.math.ceil

/**
 * v3.0: 도착까지 남은 예상 시간(분) — 안경 하단 3분할 AR HUD 왼쪽의 `🚗 HH:MM` 도착 예정 시각 계산용 순수 함수.
 *
 *  - 지금 스텝의 **남은 부분**(다음 안내 지점까지 거리 비율)의 소요 시간 + 뒤 스텝들의 소요 시간 합.
 *  - 스텝에 소요 시간이 없으면 남은 거리 ÷ 평균 속도(차량 40km/h · 도보 1.3m/s · 대중교통 30km/h)로 어림한다.
 *  - 안내 중이 아니거나 경로가 없으면 -1, 이미 도착했으면 0.
 */
object EtaEstimator {

    /** 스텝 하나의 길이(m)와 소요 시간(초) — [NavigationStep] 에서 뽑은 값. */
    data class StepSpan(val distanceM: Double, val durationSec: Double)

    fun remainingEtaMinutes(
        steps: List<StepSpan>,
        currentIndex: Int,
        distToNextStepM: Double,
        fallbackSpeedMps: Double
    ): Int {
        if (steps.isEmpty()) return -1
        val idx = currentIndex.coerceIn(0, steps.size - 1)
        val cur = steps[idx]
        val nextIdx = idx + 1
        // v6.0 P5-02: NaN·Infinity 입력은 ETA 미상(-1)으로 돌린다(1분/Int.MAX_VALUE 같은 오표시 방지)
        if (nextIdx < steps.size && !distToNextStepM.isFinite()) return -1
        if (!fallbackSpeedMps.isFinite() || fallbackSpeedMps <= 0.0) return -1
        // 남은 거리: 지금 스텝 끝(다음 안내 지점)까지 + 뒤 스텝 길이 합(마지막 도착 스텝 제외)
        val toNext = if (nextIdx < steps.size) distToNextStepM.coerceAtLeast(0.0) else 0.0
        var remainDist = toNext
        for (i in nextIdx until steps.size - 1) {
            val d = steps[i].distanceM
            if (d.isFinite()) remainDist += d.coerceAtLeast(0.0)
        }
        // 소요 시간: 지금 스텝은 남은 비율만큼, 뒤 스텝은 전부
        var remainSec = 0.0
        val frac = if (cur.distanceM.isFinite() && cur.distanceM > 0.0) (toNext / cur.distanceM).coerceIn(0.0, 1.0) else 1.0
        if (cur.durationSec.isFinite()) remainSec += cur.durationSec.coerceAtLeast(0.0) * frac
        for (i in nextIdx until steps.size) {
            val dur = steps[i].durationSec
            if (dur.isFinite()) remainSec += dur.coerceAtLeast(0.0)
        }
        if (remainSec <= 0.0) remainSec = remainDist / fallbackSpeedMps.coerceAtLeast(0.1)
        if (!remainSec.isFinite()) return -1
        if (remainSec <= 0.0 && remainDist <= 0.0) return 0
        val minutes = ceil(remainSec / 60.0)
        if (!minutes.isFinite() || minutes > 10_000.0) return -1
        return minutes.toInt().coerceAtLeast(1)
    }
}
