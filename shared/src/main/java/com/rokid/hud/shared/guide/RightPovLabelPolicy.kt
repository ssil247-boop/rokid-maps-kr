package com.rokid.hud.shared.guide

/**
 * v0.94 (#1·#2·#3) — **우측 칸 POV 시설 이름 탄력 글씨 크기·줄바꿈 헬퍼**(공통, 단일 출처).
 *
 * 발니님 지시: *"고가도로 이름만 넣으면될것 같은데 / -글씨 잘보이게 크기등 탄력적 조정"* ·
 * *"이것도 지하차도 이름 넣구 / -글자크기는 한눈에 들어오게 수정하구"* ·
 * *"마찬가지 고속도로 이름을 가시성 좋게표시"*.
 *
 *  - 이름 길이(2~4자 짧음 · 5~8자 보통 · 10자 이상 긴 이름)에 따라 글씨 크기를 **탄력적으로 확대/축소**한다.
 *  - 한 줄로는 글자가 작아지면(기준 크기 미만) **1~2줄 자동 줄바꿈**으로 나눠 더 크게 보여 준다.
 *  - 글자 폭·높이는 **상자(box) 안에 반드시 들어간다**(넘침·잘림 `0px`). 상자보다 커지는 크기는 내지 않는다.
 *
 * 폭 계산은 안드로이드에 의존하지 않는 글자폭 계수(한글·전각 1.0em · 라틴/숫자 0.58em · 공백 0.32em)로 하고,
 * 실제 그리기 직전 [com.rokid.hud.glasses.HudRenderPolicy.fitTextSize] 로 실측 폭을 한 번 더 보정한다.
 */
object RightPovLabelPolicy {

    /** 가장 큰 글씨 크기(px, 480×640 기준) — 2~4자 짧은 이름이 이 크기까지 커진다 */
    const val MAX_SIZE = 44f
    /** 이보다 작아지면 두 줄로 나눠 크게 보여 준다 */
    const val TWO_LINE_MIN_SIZE = 22f
    /** 줄 간격 배율(글씨 크기 × 이 값 = 한 줄 높이) */
    const val LINE_GAP = 1.16f
    /** 최대 줄 수 */
    const val MAX_LINES = 2
    /** 글자가 이 크기 밑으로 내려가야 하면 더 이상 줄이지 않고 말줄임(영역 밖 넘침 0) */
    const val MIN_SIZE = 8f

    data class Fitted(val lines: List<String>, val size: Float) {
        val lineHeight: Float get() = size * LINE_GAP
        val blockHeight: Float get() = lineHeight * lines.size
        val maxLineWidth: Float get() = lines.maxOfOrNull { widthEstimate(it, size) } ?: 0f
        val single: Boolean get() = lines.size <= 1

        /** 이 글자 크기·줄 구성이 상자([boxW]×[boxH]) 안에 들어가는가(넘침 0) */
        fun fits(boxW: Float, boxH: Float): Boolean =
            lines.isNotEmpty() && maxLineWidth <= boxW + 0.01f && blockHeight <= boxH + 0.01f
    }

    /** 한 글자의 폭(em) — 한글·전각 1.0 · 라틴/숫자 0.58 · 공백 0.32 */
    fun charEm(c: Char): Float = when {
        c == ' ' -> 0.32f
        c.code < 0x2E80 -> 0.58f
        else -> 1.0f
    }

    /** 문자열 폭(em 합) */
    fun widthEm(s: String): Float {
        var w = 0f
        for (c in s) w += charEm(c)
        return w
    }

    /** 글자 크기 [size] 일 때 예상 폭(px) */
    fun widthEstimate(s: String, size: Float): Float = widthEm(s) * size

    /**
     * 이름을 상자([boxW]×[boxH])에 **가장 크게** 들어가게 맞춘다.
     *  - 짧은 이름(2~4자): 한 줄에서 [maxSize] 까지 커진다(높이 한도 안).
     *  - 보통(5~8자): 한 줄 크기가 [TWO_LINE_MIN_SIZE] 미만이면 두 줄로 나눠 더 큰 크기를 고른다.
     *  - 긴 이름(10자 이상): 두 줄로 나눠 최대한 크게, 그래도 작으면 그 크기로 넣는다(넘침 0).
     *  - 상자가 너무 좁아 [MIN_SIZE] 밑으로 내려가야 하면 최소 크기로 그리고 뒤를 `…` 로 줄인다.
     */
    fun fit(name: String, boxW: Float, boxH: Float, maxSize: Float = MAX_SIZE): Fitted {
        val n = name.trim()
        if (n.isEmpty() || boxW <= 1f || boxH <= 1f) return Fitted(emptyList(), 0f)
        val emAll = widthEm(n).coerceAtLeast(0.01f)
        val s1 = minOf(maxSize, boxW / emAll, boxH / LINE_GAP)
        val lines2 = splitTwoLines(n)
        var lines = listOf(n)
        var size = s1
        if (lines2.size >= 2) {
            val em2 = lines2.maxOf { widthEm(it) }.coerceAtLeast(0.01f)
            val s2 = minOf(maxSize, boxW / em2, boxH / (LINE_GAP * 2))
            // 두 줄이 더 클 때만 두 줄(한 줄과 같거나 작으면 한 줄 유지)
            if (s2 > s1 + 0.01f) { lines = lines2; size = s2 }
        }
        if (size >= MIN_SIZE) return Fitted(lines, size)
        // 아주 좁은 상자: 최소 크기로 그리고 글자를 잘라 넘침을 막는다(영역 밖 0px)
        return Fitted(lines.map { truncateToWidth(it, boxW, MIN_SIZE) }, MIN_SIZE)
    }

    /** [size] 크기에서 [boxW] 를 넘지 않게 뒤를 `…` 로 줄인다. */
    fun truncateToWidth(line: String, boxW: Float, size: Float): String {
        if (widthEstimate(line, size) <= boxW) return line
        val ell = "…"
        val ellEm = widthEm(ell)
        var em = 0f
        val sb = StringBuilder()
        for (c in line) {
            val ce = charEm(c)
            if ((em + ce + ellEm) * size > boxW) break
            sb.append(c); em += ce
        }
        return sb.toString().trimEnd() + ell
    }

    /**
     * 두 줄로 나눈다 — 공백이 있으면 가운데에 가장 가까운 공백에서, 없으면 글자 수 가운데에서 나눈다.
     * (2~3자처럼 너무 짧은 이름은 한 줄 유지)
     */
    fun splitTwoLines(name: String): List<String> {
        val t = name.trim()
        if (t.length < 4) return listOf(t)
        val mid = t.length / 2
        var best = -1
        var bestDist = Int.MAX_VALUE
        for (i in t.indices) {
            if (t[i] == ' ') {
                val d = if (i < mid) mid - i else i - mid
                if (i > 0 && i < t.length - 1 && d < bestDist) { best = i; bestDist = d }
            }
        }
        val parts = if (best > 0) {
            listOf(t.substring(0, best).trim(), t.substring(best + 1).trim())
        } else {
            listOf(t.substring(0, mid).trim(), t.substring(mid).trim())
        }
        return parts.filter { it.isNotEmpty() }
    }

    /**
     * 그리기 보정 — 실제 [Paint] 로 잰 폭이 상자보다 넓으면 글자 크기를 줄이고, 그래도 넘치면 말줄임.
     * [HudView] 가 [fit] 결과 줄 목록을 그릴 때 마지막으로 통과시킨다(넘침·잘림 0px 보장).
     */
    fun shrinkToWidth(line: String, measuredWidth: Float, size: Float, boxW: Float): Float {
        if (measuredWidth <= 0f || size <= 0f || boxW <= 0f) return size
        if (measuredWidth <= boxW) return size
        return (size * boxW / measuredWidth).coerceAtLeast(MIN_SIZE)
    }
}
