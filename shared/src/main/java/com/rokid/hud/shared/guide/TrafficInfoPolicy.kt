package com.rokid.hud.shared.guide

/**
 * v5.9 (8): **실시간 교통정보(혼잡도) 표시 정책** — TMAP 경로 응답의 `traffic` 값
 * `[시작index, 마지막index, 혼잡도, 속도]` 를 공용 규칙으로 해석한다.
 *
 * 혼잡도: 0 정보없음 · 1 원활 · 2 서행 · 3 지체 · 4 정체.
 *  - 폰 지도(컬러): 원활/정보없음 = 경로 파랑, 서행 = 주황, 지체 = 진주황, 정체 = 빨강.
 *  - 안경 미니맵(단색 녹색 #00FF66): 색 대신 **밝기 + 점선** 으로 구분한다(서행 = 조금 어둡게, 지체 = 점선, 정체 = 굵은 점선).
 *  - 프로토콜 문자열: `"시작-끝:혼잡도,시작-끝:혼잡도"` (세그먼트 i→i+1, 양 끝 포함). 원활(0·1)은 싣지 않는다.
 */
object TrafficInfoPolicy {

    const val LEVEL_NONE = 0
    const val LEVEL_SMOOTH = 1
    const val LEVEL_SLOW = 2
    const val LEVEL_DELAY = 3
    const val LEVEL_JAM = 4

    /** 정규화 — 0..4 밖은 0(정보없음). v6.0 P4-05: 5 이상을 정체(4)로 승격하지 않는다. */
    fun normalizeLevel(level: Int): Int = if (level in LEVEL_NONE..LEVEL_JAM) level else LEVEL_NONE

    fun label(level: Int): String = when (normalizeLevel(level)) {
        LEVEL_SMOOTH -> "원활"
        LEVEL_SLOW -> "서행"
        LEVEL_DELAY -> "지체"
        LEVEL_JAM -> "정체"
        else -> "정보없음"
    }

    /** 표시할 만큼 막힌 구간인가(서행 이상). */
    fun isCongested(level: Int): Boolean = normalizeLevel(level) >= LEVEL_SLOW

    /** 폰 지도 경로선 색(ARGB). */
    fun phoneColor(level: Int): Int = when (normalizeLevel(level)) {
        LEVEL_SLOW -> 0xFFFFB300.toInt()   // 서행 — 주황
        LEVEL_DELAY -> 0xFFFB8C00.toInt()  // 지체 — 진주황
        LEVEL_JAM -> 0xFFE53935.toInt()    // 정체 — 빨강
        else -> 0xFF1E88E5.toInt()         // 원활/정보없음 — 기존 경로 파랑
    }

    /** 안경 단색 HUD 알파(0..255) — 막힐수록 약간 어둡게 두되 점선 패턴으로 구분. */
    fun hudAlpha(level: Int): Int = when (normalizeLevel(level)) {
        LEVEL_SLOW -> 205
        LEVEL_DELAY -> 175
        LEVEL_JAM -> 150
        else -> 255
    }

    /** 안경 미니맵에서 점선으로 그릴 혼잡도인가(지체·정체). */
    fun hudDashed(level: Int): Boolean = normalizeLevel(level) >= LEVEL_DELAY

    /**
     * 세그먼트별 혼잡도 목록(길이 = waypoints.size - 1)을 압축 문자열로.
     * 원활(0·1)은 싣지 않는다. 예: `"0-12:3,13-20:2"`.
     */
    fun encodeRanges(levels: IntArray): String {
        if (levels.isEmpty()) return ""
        val sb = StringBuilder()
        var i = 0
        while (i < levels.size) {
            val lv = normalizeLevel(levels[i])
            if (!isCongested(lv)) { i++; continue }
            var j = i
            while (j + 1 < levels.size && normalizeLevel(levels[j + 1]) == lv) j++
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(i).append('-').append(j).append(':').append(lv)
            i = j + 1
        }
        return sb.toString()
    }

    /** 압축 문자열 → 세그먼트별 혼잡도 배열(길이 [segCount], 기본 0). */
    fun decodeRanges(ranges: String?, segCount: Int): IntArray {
        val out = IntArray(segCount.coerceAtLeast(0))
        if (ranges.isNullOrBlank() || out.isEmpty()) return out
        for (part in ranges.split(',')) {
            val p = part.trim()
            if (p.isEmpty()) continue
            val colon = p.indexOf(':')
            if (colon <= 0) continue
            val span = p.substring(0, colon).trim()
            val lv = normalizeLevel(p.substring(colon + 1).trim().toIntOrNull() ?: 0)
            if (!isCongested(lv)) continue
            val dash = span.indexOf('-')
            val start = span.substring(0, if (dash >= 0) dash else span.length).trim().toIntOrNull() ?: continue
            val end0 = if (dash >= 0) span.substring(dash + 1).trim().toIntOrNull() ?: start else start
            if (end0 < start) continue
            // v6.0 P4-10: 거대 범위를 먼저 잘라 선형 루프 폭주를 막는다(안경 onDraw 프리즈 방지)
            val sIdx = start.coerceIn(0, out.size - 1)
            val eIdx = end0.coerceIn(sIdx, out.size - 1)
            for (k in sIdx..eIdx) out[k] = lv
        }
        return out
    }

    /**
     * 연속으로 같은 혼잡도인 구간을 묶은 범위 목록 — (시작 세그먼트, 끝 세그먼트, 혼잡도).
     * 폰 지도에서 혼잡 구간만 다른 색 Polyline 으로 덧그릴 때 쓴다. 원활 구간은 포함하지 않는다.
     */
    fun congestedSpans(ranges: String?, segCount: Int): List<TrafficSpan> {
        val levels = decodeRanges(ranges, segCount)
        val out = ArrayList<TrafficSpan>()
        var i = 0
        while (i < levels.size) {
            if (!isCongested(levels[i])) { i++; continue }
            val lv = levels[i]
            var j = i
            while (j + 1 < levels.size && levels[j + 1] == lv) j++
            out.add(TrafficSpan(i, j, lv))
            i = j + 1
        }
        return out
    }

    data class TrafficSpan(val startSeg: Int, val endSeg: Int, val level: Int)

    /** 전체 구간 중 가장 심한 혼잡도(0..4) — 요약 배지용. */
    fun worstLevel(ranges: String?, segCount: Int): Int {
        val levels = decodeRanges(ranges, segCount)
        var worst = 0
        for (v in levels) if (v > worst) worst = v
        return worst
    }
}
