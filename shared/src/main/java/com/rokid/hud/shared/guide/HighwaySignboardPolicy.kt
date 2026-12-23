package com.rokid.hud.shared.guide

import java.util.Locale
import kotlin.math.roundToInt

/**
 * v6.7 (7): **고속도로 이정표 — 전방 주요 IC/JC 최대 3개 + 남은 거리** 정책(순수 계산).
 *
 * 사진 학습(`attachments/2026-12-23/1000025415-…jpg`, 카카오내비 고속도로 주행 화면 우측 패널):
 *   `JC 공항신도시JC 9.8km` / `IC 공항입구JC 7km` / `IC 금산IC 5.3km`
 *
 * - 데이터는 **실제 경로 스텝**의 IC/JC/TG 언급에서만 만든다 — 지명을 지어내지 않는다(없으면 빈 목록).
 * - 폰이 [encode] 로 직렬화해 `StateMessage.highwayAheads` 로 보내고, 안경이 [decode]·[formatLine] 로 그린다.
 */
data class HighwayAheadItem(val kind: String, val name: String, val distM: Int)

object HighwaySignboardPolicy {

    /** 최대 표시 개수 — 전방 주요 IC/JC 3개 */
    const val MAX_ITEMS = 3
    /** 이 거리(m)보다 먼 지점은 이정표에 넣지 않는다. */
    const val MAX_DIST_M = 20_000
    /** 항목 구분자 */
    const val ITEM_SEP = "\n"
    const val FIELD_SEP = "|"

    /**
     * v6.8 (A-01/02/03): 이정표 이름·종류 파싱 정규식.
     *  - 접두형(종류가 앞): `IC 공항입구` · `IC 공항입구JC` · `IC(하이패스) 북장성` · `I.C. 금산` · `인터체인지 금산`
     *  - 접미형(종류가 뒤): `공항신도시JC` · `금산IC` · `인천TG` · `북장성하이패스IC`
     *  - 영문 단독 단어 오탐(`TRAFFIC` → `IC TRAFFIC`) 차단: 접미형 종류 앞 글자가 영문자면 거부한다.
     */
    private val LEADING_KIND = Regex(
        "(?:^|[\\s—\\-:,(\\[])(IC|JC|TG|I\\.C\\.?|인터체인지|나들목|분기점|요금소)\\s*(?:\\(?\\s*하이패스\\s*\\)?)?\\s*([가-힣A-Za-z0-9]+(?:\\s?(?:하이패스)?\\s?(?:IC|JC|TG))?)"
    )
    private val IC_JC_TG = Regex(
        "([가-힣A-Za-z0-9]+)\\s?(?:하이패스)?\\s?((?<![A-Za-z])(?:IC|JC|TG)|나들목|분기점|요금소)"
    )
    /** `IC(하이패스)` 처럼 종류 뒤에 괄호가 붙은 표기의 괄호를 이름에서 뗀다. */
    private val TRAILING_PAREN = Regex("\\(\\s*하이패스\\s*\\)|\\s+")

    /** IC/JC/TG/나들목/분기점/요금소 → 표준 종류 키(`JC`·`IC`·`TG`). 없으면 빈 문자열. */
    fun kindOf(raw: String): String {
        val r = raw.trim().replace(" ", "").uppercase(Locale.US)
        return when {
            r == "JC" || r == "분기점" || r == "분기점JCT" || r == "JCT" -> "JC"
            r == "IC" || r == "나들목" || r == "I.C." || r == "I.C" || r == "IC." || r == "인터체인지" -> "IC"
            r == "TG" || r == "요금소" -> "TG"
            else -> r
        }
    }

    /** 이름 정규화 — 괄호·공백 제거. 중복 판정용 키에서는 종류 접미도 뗀다. */
    private fun cleanName(raw: String): String =
        TRAILING_PAREN.replace(raw.trim(), "").trim()

    private fun dedupeKey(name: String): String {
        var n = name.replace(" ", "").uppercase(Locale.US)
        for (suf in listOf("하이패스", "IC", "JC", "TG")) {
            if (n.endsWith(suf) && n.length > suf.length) {
                n = n.removeSuffix(suf)
                break
            }
        }
        return n
    }

    /** 문장에서 IC/JC/TG 하나를 뽑는다 — `공항신도시JC` → (`JC`, `공항신도시JC`), `IC 공항입구JC` → (`IC`, `공항입구JC`). 없으면 null. */
    fun parseMention(text: String?): Pair<String, String>? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        // 1) 종류가 앞에 오는 표기 — 문장 어디서나(예: `직진 — IC 공항입구JC`) 찾는다.
        //    접두가 있으면 종류는 접두를 우선하고 이름은 접두 뒤 토큰을 쓴다(종류 뒤바뀜 방지).
        val lead = LEADING_KIND.find(t)
        if (lead != null) {
            val kind = kindOf(lead.groupValues[1])
            val name = cleanName(lead.groupValues[2].replace(" ", ""))
            if (kind.isNotEmpty() && name.isNotEmpty()) return kind to name
        }
        // 2) 접미형 `공항신도시JC`
        val m = IC_JC_TG.find(t) ?: return null
        val token = cleanName(m.groupValues[1].trim())
        val kind = kindOf(m.groupValues[2])
        if (token.isEmpty() || kind.isEmpty()) return null
        // 영문 단독 토큰 오탐(TRAFFIC 등) 거부: 토큰 전체가 영문 대문자이고 종류 접미가 앞 글자에 붙어 있으면 제외
        if (token.all { it in 'A'..'Z' } && token.endsWith(kind) && token.length <= kind.length + 1) return null
        val name = if (token.endsWith(kind, ignoreCase = true)) token else token + kind
        return kind to name
    }

    /** 거리 문구 — `9.8km` · `7km` · `5.3km` · `950m` (1km 이상 100m 반올림, 1km 미만 10m 반올림 · 0m 금지). */
    fun distanceLabel(distM: Int): String {
        if (distM < 0) return ""
        if (distM < 1000) return "${((distM + 5) / 10 * 10).coerceAtLeast(10)}m"
        val km10 = (distM / 100.0).roundToInt() // 100m 단위
        val km = km10 / 10.0
        return if (km10 % 10 == 0) "${km10 / 10}km" else String.format(Locale.US, "%.1fkm", km)
    }

    /** 한 줄 — `IC 금산IC 5.3km`. */
    fun formatLine(item: HighwayAheadItem): String {
        val d = distanceLabel(item.distM)
        return listOf(kindOf(item.kind), item.name.trim(), d).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun formatLines(items: List<HighwayAheadItem>): List<String> = items.map { formatLine(it) }

    /**  정리 — 거리 범위 밖 제거 · 같은 지점 중복 제거 · 가장 가까운 3개까지 고른 뒤 **먼 것 → 가까운 것** 순(이정표와 같은 순서). */
    fun sanitize(items: List<HighwayAheadItem>): List<HighwayAheadItem> {
        val seen = HashSet<String>()
        val picked = ArrayList<HighwayAheadItem>()
        for (it in items.sortedBy { it.distM }) {
            if (it.distM < 0 || it.distM > MAX_DIST_M) continue
            val kind = kindOf(it.kind)
            val name = it.name.trim()
            if (kind.isEmpty() || name.isEmpty()) continue
            // v6.8 (A-02): 같은 지점이 종류만 바뀐 두 줄(`IC 공항입구JC`·`JC 공항입구JC`)로 중복되던 문제 —
            //   종류를 뺀 이름 키로 한 번만 남긴다.
            val key = dedupeKey(name)
            if (!seen.add(key)) continue
            picked.add(HighwayAheadItem(kind, name, it.distM))
            if (picked.size >= MAX_ITEMS) break
        }
        return picked.sortedByDescending { it.distM }
    }

    /** 안경으로 보낼 직렬화 문자열 — 비어 있으면 빈 문자열. */
    fun encode(items: List<HighwayAheadItem>): String =
        sanitize(items).joinToString(ITEM_SEP) { "${kindOf(it.kind)}${FIELD_SEP}${it.name.replace(FIELD_SEP, " ")}${FIELD_SEP}${it.distM}" }

    /** 직렬화 문자열 → 항목 목록. 잘못된 줄은 버린다. */
    fun decode(text: String?): List<HighwayAheadItem> {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<HighwayAheadItem>()
        for (line in raw.split(ITEM_SEP)) {
            val p = line.split(FIELD_SEP)
            if (p.size < 3) continue
            val kind = kindOf(p[0])
            val name = p[1].trim()
            val dist = p[2].trim().toIntOrNull() ?: continue
            if (kind.isEmpty() || name.isEmpty() || dist < 0) continue
            out.add(HighwayAheadItem(kind, name, dist))
        }
        return sanitize(out)
    }
}
