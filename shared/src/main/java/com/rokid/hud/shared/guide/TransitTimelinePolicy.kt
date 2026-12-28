package com.rokid.hud.shared.guide

/**
 * v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): **대중교통 승차 중 하단 3분할 우측 칸 — 슬라이딩 정류장/역 타임라인** 정책.
 *
 * 발니님 요청(2026-12-29 07:31): *"대중교통 실주행·모의주행 공통 — 하단 3분할 '우측 칸'에 버스정류장·지하철역 아이콘 +
 * 정류장/역명 자동 크기 맞춤 + 슬라이딩 정류장 노선 표시"*.
 *
 *  - 전 구간을 나열하지 않고 우측 칸 폭·높이에 맞춰 **`이전 → ● 현재(강조) → 다음 → … N정거장 … → 하차`**
 *    슬라이딩 세로 타임라인으로 표시한다.
 *  - 역명은 **괄호 부제를 축약**하고(예: `인천시청(인천1호선)` → `인천시청`) 칸 폭에 맞춰 글자 크기를 자동 축소한다.
 *  - **하차 2정거장 전부터** 하차 역명을 강조한다.
 *  - 정차·정류장 정보가 없으면 빈 목록(지어내지 않음).
 *
 * 직렬화 형식(StateMessage.transitStops): `현재인덱스|하차인덱스|정류장1;정류장2;…` (정류장 ≤ 24개, 이름 ≤ 16자)
 */
object TransitTimelinePolicy {

    const val MAX_STOPS = 24
    const val MAX_NAME_CHARS = 16
    const val ALIGHT_EMPHASIS_STOPS = 2
    const val FIELDS = 3

    enum class RowKind { PREV, CURRENT, NEXT, GAP, ALIGHT }

    data class Row(
        val kind: RowKind,
        val text: String,
        val emphasized: Boolean = false,
        /** 글자 크기(px, 480 기준) — 폭에 맞춘 자동 축소 결과 */
        val textSize: Float = 10.5f
    )

    data class Stops(
        val names: List<String>,
        val current: Int,
        val alight: Int
    ) {
        val hasRide: Boolean get() = names.size >= 2 && current >= 0 && alight >= current && alight < names.size
    }

    /** 괄호·대괄호 부제를 축약한다 — `인천시청(인천1호선)` → `인천시청`. */
    fun shortenName(raw: String?): String {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return ""
        s = Regex("\\([^)]*\\)").replace(s, "")
        s = Regex("\\[[^\\]]*\\]").replace(s, "")
        s = Regex("\\s+").replace(s, " ").trim()
        if (s.length > MAX_NAME_CHARS) s = s.take(MAX_NAME_CHARS - 1).trimEnd() + "…"
        return s
    }

    /** 타임라인 직렬화. 이름이 비었거나 2개 미만이면 빈 문자열. */
    fun encode(names: List<String>, current: Int, alight: Int): String {
        val cleaned = names.take(MAX_STOPS).map { shortenName(it).replace(';', ' ').replace('|', ' ') }
            .filter { it.isNotEmpty() }
        if (cleaned.size < 2) return ""
        val cur = current.coerceIn(0, cleaned.size - 1)
        val alt = alight.coerceIn(cur, cleaned.size - 1)
        return listOf(cur.toString(), alt.toString(), cleaned.joinToString(";")).joinToString("|")
    }

    /** 역직렬화. 형식이 틀리면 null. */
    fun decode(encoded: String?): Stops? {
        val text = encoded?.trim().orEmpty()
        if (text.isEmpty()) return null
        val parts = text.split('|', limit = FIELDS)
        if (parts.size < 3) return null
        val cur = parts[0].toIntOrNull() ?: return null
        val alt = parts[1].toIntOrNull() ?: return null
        val names = parts[2].split(';').map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_STOPS)
        if (names.size < 2) return null
        val c = cur.coerceIn(0, names.size - 1)
        val a = alt.coerceIn(c, names.size - 1)
        return Stops(names, c, a)
    }

    /** 하차 강조 — 하차까지 남은 정거장이 [ALIGHT_EMPHASIS_STOPS] 이하일 때. */
    fun emphasizeAlight(current: Int, alight: Int): Boolean = alight - current <= ALIGHT_EMPHASIS_STOPS

    /** 남은 정거장 수(현재 정류장 기준). */
    fun remainingStops(current: Int, alight: Int): Int = (alight - current).coerceAtLeast(0)

    /**
     * 우측 칸 타임라인 행 목록(위→아래).
     * 슬라이딩 표시: 이전 → ● 현재(강조) → 다음 → … N정거장 … → 하차(2정거장 전부터 강조).
     */
    fun rows(stops: Stops, maxRows: Int = 5): List<Row> {
        val names = stops.names
        if (names.size < 2) return emptyList()
        val cur = stops.current.coerceIn(0, names.size - 1)
        val al = stops.alight.coerceIn(cur, names.size - 1)
        val out = ArrayList<Row>(5)
        val remain = al - cur
        if (remain <= 0) {
            // 하차 정류장에 도착 — 현재(하차) 한 줄만 강조
            out.add(Row(RowKind.ALIGHT, shortenName(names[al]), true))
            if (maxRows >= 2 && cur > 0) out.add(0, Row(RowKind.PREV, shortenName(names[cur - 1]), false))
            return out.take(maxRows.coerceAtLeast(1))
        }
        if (cur > 0) out.add(Row(RowKind.PREV, shortenName(names[cur - 1]), false))
        out.add(Row(RowKind.CURRENT, shortenName(names[cur]), true))
        val alightEmph = emphasizeAlight(cur, al)
        if (remain == 1) {
            // 다음 = 하차
            out.add(Row(RowKind.ALIGHT, shortenName(names[al]), true))
        } else {
            out.add(Row(RowKind.NEXT, shortenName(names[cur + 1]), false))
            if (remain > 2) {
                out.add(Row(RowKind.GAP, "… ${remain - 1}정거장 …", false))
            }
            out.add(Row(RowKind.ALIGHT, shortenName(names[al]), alightEmph))
        }
        // 행 수 상한(작은 화면) — 이전·갭을 먼저 덜어내고 현재·하차는 남긴다
        var list: List<Row> = out
        if (list.size > maxRows) {
            list = list.filter { it.kind != RowKind.GAP }.ifEmpty { list }
        }
        if (list.size > maxRows) {
            list = list.filter { it.kind != RowKind.PREV }.ifEmpty { list }
        }
        return list.take(maxRows.coerceAtLeast(1))
    }

    /**
     * 글자 크기 자동 맞춤 — 기본 [baseSize] 에서 [minSize] 아래로 내려가지 않게 폭에 맞춘다(폭이 모자라면 [minSize]).
     * 0.62em 폭 기준(한글 1.0em·라틴 0.62em, 보수값).
     */
    fun fitTextSize(text: String, maxWidthPx: Float, baseSize: Float = 10.5f, minSize: Float = 7.5f): Float {
        if (text.isEmpty() || maxWidthPx <= 0f) return baseSize
        val em = GantrySignTextPolicy.widthEm(text).coerceAtLeast(0.6f)
        val fit = maxWidthPx / em
        return fit.coerceIn(minSize, baseSize)
    }

    /**
     * 행에 글자 크기를 입혀 돌려준다 — 줄 폭 [rowWidthPx], 최대 글자 [baseSize].
     * 하차 강조 행은 조금 더 굵게 그리도록 [Row.emphasized] 를 유지한다.
     */
    fun layoutRows(stops: Stops, rowWidthPx: Float, baseSize: Float = 10.5f, minSize: Float = 7.5f, maxRows: Int = 5): List<Row> =
        rows(stops, maxRows).map { it.copy(textSize = fitTextSize(it.text, rowWidthPx, baseSize, minSize)) }

    /** 타임라인 점 표시 — 현재=●(강조), 이전=○(흐림), 다음=•, 하차=▼ */
    fun glyph(kind: RowKind): String = when (kind) {
        RowKind.PREV -> "○"
        RowKind.CURRENT -> "●"
        RowKind.NEXT -> "•"
        RowKind.GAP -> "⋮"
        RowKind.ALIGHT -> "▼"
    }
}
