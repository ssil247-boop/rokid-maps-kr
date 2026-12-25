package com.rokid.hud.shared.guide

/**
 * v0.76 (TRANSIT-BOARD-ICON-01): **대중교통 승차 중 버스·지하철 모양 아이콘 표시** 판정.
 *
 * 발니님 요청(2026-12-25): `"대중교통승차시 버스는 버스모양, 지하철은 지하철모양 그림표시"`.
 * 승차 중(버스·지하철·기차 구간)일 때만 수단 키를 돌려주고, 대기·도보 구간에서는 빈 문자열이다.
 */
object TransitVehiclePolicy {
    const val BUS = "bus"
    const val SUBWAY = "subway"
    const val TRAIN = "train"

    /** 탑승 중인 대중교통 수단 키 — `bus` | `subway` | `train` | `""`. */
    fun vehicleFor(transitType: String?, instruction: String = "", transitLine: String = ""): String {
        if (!isRidingType(transitType)) return ""
        val t = transitType?.trim()?.lowercase().orEmpty()
        val instr = instruction.trim().lowercase()
        val line = transitLine.trim().lowercase()
        return when {
            t.contains("ktx") || t.contains("srt") || t.contains("train") || t.contains("rail") ||
                t.contains("itx") || t.contains("기차") || instr.contains("ktx") || instr.contains("기차") ||
                instr.contains("열차") -> if (t.contains("sub") || t.contains("metro") || instr.contains("지하철")) SUBWAY else TRAIN
            t.contains("sub") || t.contains("metro") || t.contains("지하철") || instr.contains("지하철") ||
                instr.contains("호선") || line.contains("호선") -> SUBWAY
            t.contains("bus") || t.contains("버스") || instr.contains("버스") || instr.contains("정류장") -> BUS
            else -> BUS
        }
    }

    /** 승차 중 수단 표기인지(도보·빈 값 제외). */
    fun isRidingType(transitType: String?): Boolean {
        val t = transitType?.trim()?.lowercase().orEmpty()
        if (t.isEmpty() || t == "walk" || t == "walking" || t == "foot") return false
        return true
    }

    fun label(vehicle: String?): String = when (vehicle?.trim()?.lowercase()) {
        BUS -> "버스"
        SUBWAY -> "지하철"
        TRAIN -> "기차"
        else -> ""
    }
}
