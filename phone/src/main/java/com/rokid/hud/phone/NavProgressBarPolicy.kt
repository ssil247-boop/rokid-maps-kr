package com.rokid.hud.phone

import com.rokid.hud.shared.guide.RouteStylePolicy
import kotlin.math.roundToInt

/**
 * v3.8 **폰 하단 대중교통·도보 진행 바** 상태 계산 — `🚶 —— 🚌 —— ▶` + 현재 진행 위치 마커.
 *
 * 사용자 요청(2026-12-18): *"도보안내시 지도와 비율 참고해"* (네이버 지도 도보 안내 화면 하단 진행 바).
 *
 * - 도보·대중교통 안내 중에만 보인다(차량은 숨김).
 * - 스텝 목록에서 **연속된 도보 스텝을 하나의 🚶 구간**으로 묶고, 승차 스텝은 🚌/🚇, 맨 끝에 ▶(도착)를 붙인다.
 * - 현재 스텝의 남은 거리로 전체 진행률(0~1)을 계산해 진행 바 채움과 위치 마커를 그린다.
 * - 문구 예: `수산물회센타까지 걷기`(마지막 도보), `시청앞까지 걷기`(환승 도보), `72번 버스 이동 중`.
 * - 안드로이드 API에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다(`NavProgressBarV38Test`).
 */
object NavProgressBarPolicy {

    enum class Icon { WALK, BUS, SUBWAY, CAR, ARRIVE }

    data class Segment(val icon: Icon, val label: String)

    data class State(
        val visible: Boolean,
        val label: String,
        val detail: String,
        val segments: List<Segment>,
        val activeIndex: Int,
        val fraction: Float
    ) {
        companion object {
            val HIDDEN = State(false, "", "", emptyList(), 0, 0f)
        }
    }

    /** 도착 스텝인가 — maneuver arrive 문구 또는 목적지 도착 안내. */
    fun isArrive(step: NavigationStep): Boolean {
        val m = step.maneuver.lowercase()
        val ins = step.instruction
        return m.contains("arrive") || ins.contains("목적지 도착") || ins.contains("도착했습니다")
    }

    /** 승차 스텝의 아이콘 종류. */
    fun rideIcon(step: NavigationStep): Icon {
        val t = step.transitType.uppercase()
        return when {
            t.contains("SUBWAY") || t.contains("RAIL") || t.contains("TRAIN") || t.contains("METRO") -> Icon.SUBWAY
            t.contains("BUS") -> Icon.BUS
            else -> Icon.CAR
        }
    }

    /**
     * 진행 바 상태를 계산한다.
     *
     * @param mode 이동 수단 — 도보·대중교통일 때만 표시(차량·모름은 숨김)
     * @param steps 전체 스텝(경로 순서)
     * @param currentIndex 현재 안내 중인 스텝 인덱스
     * @param remainingToNextStepM 현재 스텝의 남은 거리(m) — 모르면 음수
     * @param destinationName 목적지 이름(예: `수산물회센타`) — 없으면 `목적지`
     * @param transitInfo 대중교통 승차 중 현재 정류장·하차 정보 한 줄(있으면 상세 줄에 표시)
     */
    fun compute(
        mode: TravelMode?,
        steps: List<NavigationStep>,
        currentIndex: Int,
        remainingToNextStepM: Double,
        destinationName: String = "",
        transitInfo: String = ""
    ): State {
        if (steps.isEmpty()) return State.HIDDEN
        if (mode != TravelMode.WALKING && mode != TravelMode.TRANSIT) return State.HIDDEN

        val dest = destinationName.trim().ifEmpty { "목적지" }
        val walkingAll = mode == TravelMode.WALKING
        val segs = ArrayList<Segment>()
        val stepToSeg = IntArray(steps.size) { -1 }

        fun isWalkStep(i: Int): Boolean =
            !isArrive(steps[i]) && (walkingAll || RouteStylePolicy.isWalkType(steps[i].transitType))

        var i = 0
        while (i < steps.size) {
            val st = steps[i]
            if (isArrive(st)) {
                stepToSeg[i] = segs.size
                segs.add(Segment(Icon.ARRIVE, "목적지 도착"))
                i++
                continue
            }
            if (isWalkStep(i)) {
                var j = i
                while (j + 1 < steps.size && isWalkStep(j + 1)) j++
                val nextRide = (j + 1 until steps.size)
                    .map { steps[it] }
                    .firstOrNull { !isArrive(it) && !walkingAll && !RouteStylePolicy.isWalkType(it.transitType) }
                val boardRaw = nextRide?.boardStop?.trim().orEmpty()
                val target = if (boardRaw.isNotBlank()) {
                    TransitStopVoiceRules.cleanName(boardRaw)
                } else dest
                val label = "${target.ifBlank { dest }}까지 걷기"
                val segIndex = segs.size
                segs.add(Segment(Icon.WALK, label))
                for (k in i..j) stepToSeg[k] = segIndex
                i = j + 1
            } else {
                val segIndex = segs.size
                val ride = runCatching { SummaryBuilder.rideLabel(st) }.getOrDefault("").ifBlank {
                    SummaryBuilder.transitTypeKo(st.transitType)
                }
                segs.add(Segment(rideIcon(st), "${ride.trim()} 이동 중"))
                stepToSeg[i] = segIndex
                i++
            }
        }
        if (segs.lastOrNull()?.icon != Icon.ARRIVE) segs.add(Segment(Icon.ARRIVE, "목적지 도착"))

        val idx = currentIndex.coerceIn(0, steps.size - 1)
        val active = stepToSeg[idx].let { if (it < 0) 0 else it }.coerceIn(0, segs.size - 1)

        // 진행률 — 스텝 거리 합계 대비 지나온 거리 + 현재 스텝 안 진행분
        var total = 0.0
        var doneBefore = 0.0
        for (k in steps.indices) {
            val d = if (isArrive(steps[k])) 0.0 else steps[k].distance.coerceAtLeast(0.0)
            total += d
            if (k < idx) doneBefore += d
        }
        val curStep = steps[idx]
        val curDist = if (isArrive(curStep)) 0.0 else curStep.distance.coerceAtLeast(0.0)
        val inStep: Double = when {
            isArrive(curStep) -> curDist
            curDist > 0.0 && remainingToNextStepM >= 0.0 ->
                (curDist - remainingToNextStepM.coerceIn(0.0, curDist))
            else -> 0.0
        }
        val fraction: Float = when {
            isArrive(curStep) -> 1f
            total > 0.0 -> ((doneBefore + inStep) / total).coerceIn(0.0, 1.0).toFloat()
            else -> 0f
        }

        val curSeg = segs[active]
        val label = curSeg.label
        val remainingM = if (isArrive(curStep)) 0.0 else (total - (doneBefore + inStep)).coerceAtLeast(0.0)
        val detail = if (transitInfo.isNotBlank() && curSeg.icon != Icon.WALK && curSeg.icon != Icon.ARRIVE) {
            transitInfo.trim()
        } else if (remainingM > 0.0) {
            "남은 거리 ${formatDistanceM(remainingM)}"
        } else ""

        return State(
            visible = true,
            label = label,
            detail = detail,
            segments = segs,
            activeIndex = active,
            fraction = fraction
        )
    }

    /** 거리 문구 — 1km 미만은 10m 반올림 `120m`, 이상은 `1.2km`. */
    fun formatDistanceM(m: Double): String {
        if (m >= 1000.0) return String.format(java.util.Locale.US, "%.1fkm", m / 1000.0)
        val r = ((m / 10.0).roundToInt() * 10)
        return if (r >= 1000) String.format(java.util.Locale.US, "%.1fkm", r / 1000.0) else "${r}m"
    }
}
