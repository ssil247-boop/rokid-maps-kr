package com.rokid.hud.shared.guide

/**
 * v0.77 (WALK-TRANSIT-DEMO-ICON-01 ①): **도보 모의주행(및 대중교통 첫 도보 구간)은 핵심 지점 중심으로만 진행**.
 *
 * 발니님 요청(2026-12-25): `"도보시 모의주행 속도 주요 방향지점만표시 / -대중교통시 처음 도보일 경우도 동일"`.
 *
 * 실제 경로의 도보 스텝 중 **방향 전환(좌·우회전·유턴)·횡단보도·승차/하차/환승 전환·도착·구간 시작**만
 * 이벤트 구간으로 남기고, 그 밖의 직진 구간은 뒤의 핵심 구간에 합쳐 불필요한 직진 대기 단계를 줄인다.
 * 새 지점을 지어내지 않고 실제 경로 스텝만 판정한다.
 */
object DemoKeyPointPolicy {

    /**
     * 도보 구간의 "다음 스텝"이 모의주행에서 핵심 지점인지.
     * @param firstOfWalkRun 도보 구간 묶음의 첫 구간(또는 승차·하차 직후 첫 구간)
     * @param boardingNext 다음 스텝이 승차(대중교통 탑승) 전환인지
     */
    fun isWalkingKeyStep(
        instruction: String?,
        maneuver: String?,
        landmark: String? = "",
        boardingNext: Boolean = false,
        firstOfWalkRun: Boolean = false
    ): Boolean {
        if (firstOfWalkRun || boardingNext) return true
        val instr = instruction?.trim().orEmpty()
        if (instr.isEmpty()) return false
        if (WalkEventPolicy.isCrosswalkStep(instr, maneuver, landmark)) return true
        if (WalkEventPolicy.isDirectionChange(maneuver)) return true
        val m = maneuver?.trim()?.lowercase(java.util.Locale.US).orEmpty()
        if (m.contains("arrive")) return true
        // 승차·하차·환승 전환 문장
        if (listOf("승차", "하차", "환승", "탑승", "정류장", "역 ").any { instr.contains(it) }) return true
        return false
    }

    /**
     * 구간(leg) 목록을 핵심 지점 중심으로 줄인다.
     *  - [isKey] 가 false 인 구간은 **뒤의 핵심 구간에 합친다**(그 구간의 시작을 앞당겨 거리·시간 흐름을 유지).
     *  - 뒤에 핵심 구간이 없으면 앞 핵심 구간의 끝을 늘려 흡수한다.
     *  - 첫 구간은 항상 남긴다(출발).
     * @return 남긴 인덱스 목록과 합쳐진 새 [start, end] 범위 — [prune] 이 그대로 적용한다.
     */
    fun <T> prune(
        items: List<T>,
        isKey: (Int, T) -> Boolean,
        startOf: (T) -> Double,
        endOf: (T) -> Double,
        merged: (T, Double, Double) -> T
    ): List<T> {
        if (items.size <= 1) return items
        val out = ArrayList<T>()
        var gapStart = Double.NaN
        var gapEnd = Double.NaN
        for (i in items.indices) {
            val it = items[i]
            val key = i == 0 || isKey(i, it)
            if (key) {
                val s = if (gapStart.isNaN()) startOf(it) else gapStart
                out.add(merged(it, s, endOf(it)))
                gapStart = Double.NaN
                gapEnd = Double.NaN
            } else {
                if (gapStart.isNaN()) gapStart = startOf(it)
                gapEnd = endOf(it)
            }
        }
        // 뒤에 핵심 구간이 없으면 마지막 핵심 구간의 끝을 늘려 흡수한다
        if (!gapStart.isNaN() && out.isNotEmpty()) {
            val last = out.removeAt(out.size - 1)
            out.add(merged(last, startOf(last), gapEnd))
        }
        return out
    }
}
