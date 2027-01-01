package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * v5.3 — **고속도로·IC/JC 진입·진출 상세 안내 + 사전 음성** (카카오내비 방면음성 벤치마킹).
 *
 * 참고: 유튜브 `fBoGBWuXjXQ` — "카카오내비 2024년 10월~2025년 1월 초 최신 방면음성안내 모음 1"
 * (고속도로 IC·JC·하이패스IC·요금소 진입 방면 안내 실녹음). 영상에서 확인한 패턴:
 *
 * | 상황 | 카카오내비 문장 | v5.3 반영 |
 * | --- | --- | --- |
 * | 진출입 IC 사전 | `500m 앞 북장성IC 서울 방향 방면 왼쪽에 고속도로 입구입니다.` | `advanceVoice(ENTER)` |
 * | 분기점·IC | `잠시 후 부여구룡IC 규암 보령 방면 오른쪽 도로입니다.` | `advanceVoice/atTurnVoice(IC·JC)` |
 * | 입구 직전 | `이어서 고속도로 입구입니다.` | `followEntryText()` — 진입 전 회전 안내 뒤 |
 * | 진입 사전(사용자 요청) | `잠시 후 경인고속도로로 진입하세요.` | `atTurnVoice(ENTER)` → item 4 필수 문구 `{고속도로명}으로 진입하세요` |
 * | 요금소 | `이어서 요금소가 있습니다.` | `atTurnVoice(TOLLGATE)` |
 * | 방면 전환 | `경인고속도로 서울 방면으로 왼쪽 방향` | `guards` → `… 방면 … 방향입니다.` |
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`V53HighwayGuidanceTest`)로 검증한다.
 */
enum class HighwayGuideKind(val key: String) {
    /** 고속도로 입구·진입 */
    ENTER("enter"),
    /** 고속도로·도시고속도로 출구 */
    EXIT("exit"),
    /** 분기점(JC) */
    JUNCTION("jc"),
    /** 나들목(IC) */
    IC("ic"),
    /** 요금소·톨게이트(TG) */
    TOLLGATE("toll"),
    /** 방면 전환 안내(고속도로명 + 방면 + 좌/우) */
    DIRECTION("direction");

    companion object {
        fun fromKey(key: String?): HighwayGuideKind? = entries.firstOrNull { it.key == key?.trim()?.lowercase() }
    }
}

/** 고속도로 안내 한 건 — 종류·고속도로명·IC/JC명·방면·좌우. */
data class HighwayGuide(
    val kind: HighwayGuideKind,
    /** 예: `경인고속도로`, `올림픽대로` — 모르면 빈 문자열 */
    val highwayName: String = "",
    /** 예: `서인천IC`, `서운JC`, `인천TG` — 모르면 빈 문자열 */
    val icName: String = "",
    /** 방면 — 예: `서울`, `부천`, `올림픽대로 마포대교`. 모르면 빈 문자열 */
    val direction: String = "",
    /** `왼쪽` | `오른쪽` | `직진` | "" */
    val side: String = ""
) {
    /** HUD·폰 배너에 쓰는 고속도로명 — 없으면 빈 문자열. */
    fun highwayLabel(): String = highwayName.trim()
}

/** 안내 단계 — 사전(먼 거리) / 직전(잠시 후). */
enum class HighwayVoiceStage(val key: String) {
    ADVANCE("advance"),
    AT_TURN("at_turn")
}

/** 한 번에 읽을 문장 한 건. */
data class HighwayVoiceLine(val text: String, val stage: HighwayVoiceStage)

object V53HighwayGuidancePolicy {

    /** 고속도로 진입·진출·분기 사전 안내를 시작하는 거리(m) — 카카오내비 영상의 `500m 앞`·`1km 앞`. */
    const val ADVANCE_M_HIGHWAY = 1000.0
    const val ADVANCE_M_GENERAL = 500.0
    /** `잠시 후 …` 직전 안내를 읽는 거리(m). */
    const val AT_TURN_M = 150.0
    /** 진입·진출·JC 전용 상세 배너를 띄우는 최대 거리(m). */
    const val BANNER_RANGE_M = 1100.0
    /** v6.8 (B-02): 출구 HUD 배너/그림 범위 — 고속 출구 음성(2km)과 맞춘다. */
    const val EXIT_BANNER_RANGE_M = 2000.0

    private val HIGHWAY_SUFFIXES = listOf("고속도로", "고속화도로", "도시고속도로", "자동차전용도로")
    private val MAIN_ROAD_SUFFIX = "대로"
    /** v6.8 (E-02): 서울 도시고속도로 도로명 — 접미가 고속도로가 아니라 `~로` 로 끝난다.
     *  v0.91 (#1): [CityExpresswayNames] 단일 출처를 그대로 쓴다(RoadClass 와 두 벌 관리하던 모순 제거). */
    private val CITY_EXPRESSWAY_NAMES = CityExpresswayNames.ALL
    /**
     * v6.8 (C-1): 경인고속도로 인천 기점~서인천IC(10.45km)는 2017-12-01 고속도로에서 해제돼 일반도로 **인천대로**가 됐다.
     *   → `인천대로`는 고속도로가 아니다(제한속도 50km/h 구간·평면교차로 신설 중). 나머지 구간은 경인고속도로 그대로다.
     */
    private val GENERALIZED_OLD_HIGHWAY_NAMES = listOf("인천대로")

    /** 도로명이 고속도로·도시고속도로인가. */
    fun isHighwayName(name: String?): Boolean {
        val n = name?.trim().orEmpty()
        if (n.isBlank()) return false
        if (GENERALIZED_OLD_HIGHWAY_NAMES.any { n.contains(it) }) return false
        if (CITY_EXPRESSWAY_NAMES.any { n.contains(it) }) return true
        if (CityExpresswayNames.ALIASES.any { n.contains(it) }) return true
        return HIGHWAY_SUFFIXES.any { n.contains(it) }
    }

    /** 도로명이 큰길(고속도로 또는 대로)인가 — 방면 전환 안내의 고속도로명 판정에 쓴다. */
    fun isHighwayOrMain(name: String?): Boolean {
        val n = name?.trim().orEmpty()
        return isHighwayName(n) || n.endsWith(MAIN_ROAD_SUFFIX)
    }

    /** `으로`/`로` 조사 — 받침이 없거나 ㄹ 받침이면 `로`. (`경인고속도로` → `로`, `중부내륙고속도로` → `로`) */
    fun josaRo(word: String): String {
        val last = word.trim().lastOrNull() ?: return "으로"
        val code = last.code
        if (code in 0xAC00..0xD7A3) {
            val jong = (code - 0xAC00) % 28
            if (jong == 0 || jong == 8) return "로"
        }
        return "으로"
    }

    /** 거리 문구 — 100m 단위 반올림. `500m`, `1km`, `1.2km`. */
    fun distancePhrase(meters: Double): String {
        if (!meters.isFinite()) return "" // v6.0 P5-03: NaN 거리로 예외가 나지 않게
        val rounded = (meters.coerceAtLeast(0.0) / 100.0).roundToInt() * 100
        if (rounded >= 1000) {
            return if (rounded % 1000 == 0) "${rounded / 1000}km"
            else String.format(java.util.Locale.US, "%.1fkm", rounded / 1000.0)
        }
        return "${rounded.coerceAtLeast(0)}m"
    }

    /** `경인고속도로 서울 방면으로 왼쪽 방향` → 고속도로명·방면·좌우. */
    private fun parseDirectionLine(text: String): Triple<String, String, String> {
        val t = text.trim()
        // 1) 방면 부분 — `… 방면` 앞까지
        val bangIdx = t.indexOf("방면")
        val beforeBang = if (bangIdx > 0) t.substring(0, bangIdx).trim() else ""
        var highway = ""
        var direction = ""
        if (beforeBang.isNotBlank()) {
            // 고속도로/대로 이름으로 시작하면 그 부분을 고속도로명으로 분리한다.
            val tokens = beforeBang.split(Regex("\\s+"))
            var splitAt = -1
            for (i in tokens.indices) {
                val tok = tokens[i]
                if (isHighwayOrMain(tok)) { splitAt = i; break }
            }
            if (splitAt >= 0) {
                highway = tokens.take(splitAt + 1).joinToString(" ")
                direction = tokens.drop(splitAt + 1).joinToString(" ").trim()
            } else {
                direction = beforeBang
            }
        }
        // v0.70 (화살표-04): 네이버의 "좌측/우측"·TMAP "전방" 표기 인식
        val side = when {
            t.contains("왼쪽") || t.contains("좌측") -> "왼쪽"
            t.contains("오른쪽") || t.contains("우측") -> "오른쪽"
            t.contains("직진") || t.contains("전방") || t.contains("12시") -> "직진"
            else -> ""
        }
        return Triple(highway, direction, side)
    }

    /** IC·JC·TG 이름 뽑기 — `서인천IC`, `서운JC`, `인천TG`, `북장성하이패스IC`. */
    fun extractIcName(raw: String?): String {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty()) return ""
        val m = Regex("([가-힣A-Za-z0-9]+\\s?(?:하이패스)?\\s?(?:IC|JC|TG|나들목|분기점|요금소))").find(t)
        if (m != null) return m.groupValues[1].replace(" ", "")
        // v6.8: `IC 공항입구`·`IC(하이패스) 북장성`·`I.C. 금산` 접두형도 이름을 뽑는다
        return com.rokid.hud.shared.guide.HighwaySignboardPolicy.parseMention(t)?.second.orEmpty()
    }

    /**
     * 스텝 하나 → 고속도로 안내. 해당 없으면 null.
     *
     * @param step 안내 중인(다음) 회전 스텝
     * @param next 다음 스텝(진입 뒤 달릴 구간) — 고속도로명 추정에 쓴다
     * @param prev 직전 스텝 — 방면(`서울 방면`) 상속에 쓴다
     */
    fun guideFor(
        step: NavigationStep?,
        next: NavigationStep? = null,
        prev: NavigationStep? = null
    ): HighwayGuide? {
        if (step == null) return null
        val text = listOf(step.guideText, step.instruction).filter { it.isNotBlank() }.joinToString(" ")
        val nameCandidates = listOf(step.guideName, step.landmark, step.instruction).filter { it.isNotBlank() }

        // 1) 요금소
        if (text.contains("톨게이트") || text.contains("요금소") || nameCandidates.any { Regex("\\b[가-힣A-Za-z0-9]+TG\\b").containsMatchIn(it) || it.contains("TG") }) {
            val nm = nameCandidates.map { extractIcName(it) }.firstOrNull { it.isNotBlank() }
                ?: nameCandidates.firstOrNull { it.contains("TG") || it.contains("요금소") || it.contains("톨게이트") }?.trim().orEmpty()
            val dir = parseDirectionLine(text)
            return HighwayGuide(HighwayGuideKind.TOLLGATE, highwayName = dir.first, icName = nm, direction = dir.second, side = dir.third)
        }

        val enterText = text.contains("고속도로 입구") || text.contains("고속도로 진입") || text.contains("고속도로로 진입") ||
            text.contains("도시고속도로 입구") || text.contains("고속도로에 진입") || text.contains("도시고속도로 진입") ||
            text.contains("자동차전용도로 진입") || text.contains("자동차 전용 도로 진입") ||
            text.contains("자동차전용도로 입구") || text.contains("도시고속도로로 진입") ||
            HighwayEntryPolicy.isCityExpresswayEntry(text)
        // v6.8 (B-04·B-05·H-07): 네이버 공식 라벨의 `진출`, 카카오 `IC 출구`, OSRM `off ramp — …` 까지 출구로 인식
        val exitText = text.contains("고속도로 출구") || text.contains("도시고속도로 출구") ||
            text.contains("고속도로 진출") || text.contains("도시고속도로 진출") || text.contains("자동차전용도로 진출") ||
            Regex("IC\\s*출구").containsMatchIn(text) || text.contains("IC출구") || text.contains("off ramp") ||
            (text.contains("출구") && text.contains("고속도로"))
        val jcText = text.contains("분기점") || Regex("[가-힣A-Za-z0-9]+\\s?JC").containsMatchIn(text) ||
            nameCandidates.any { Regex("[가-힣A-Za-z0-9]+\\s?JC").containsMatchIn(it) }
        val icText = Regex("[가-힣A-Za-z0-9]+\\s?IC").containsMatchIn(text) || text.contains("나들목") || text.contains("하이패스IC")
        val directionText = text.contains("방면") && text.contains("방향") && isHighwayOrMain(text) &&
            !enterText && !exitText

        val turnType = step.turnType
        val kind: HighwayGuideKind = when {
            enterText || turnType in HighwayEntryPolicy.HIGHWAY_ENTRY_TURN_TYPES || turnType in HighwayEntryPolicy.URBAN_HIGHWAY_ENTRY_TURN_TYPES -> HighwayGuideKind.ENTER
            exitText || turnType in HighwayEntryPolicy.HIGHWAY_EXIT_TURN_TYPES -> HighwayGuideKind.EXIT
            // `경인고속도로 서울 방면으로 왼쪽 방향` 같은 방면 전환 안내 — IC 이름이 붙어 있어도 이것이 우선이다.
            directionText -> HighwayGuideKind.DIRECTION
            jcText -> HighwayGuideKind.JUNCTION
            icText -> HighwayGuideKind.IC
            else -> return null
        }

        val dir = parseDirectionLine(text)
        var ic = nameCandidates.map { extractIcName(it) }.firstOrNull { it.isNotBlank() }.orEmpty()
        if (ic.isBlank() && (kind == HighwayGuideKind.ENTER || kind == HighwayGuideKind.EXIT || kind == HighwayGuideKind.IC || kind == HighwayGuideKind.JUNCTION)) {
            ic = ""
        }
        var highway = dir.first
        if (highway.isBlank()) {
            highway = listOf(step.roadName, next?.roadName.orEmpty()).map { it.trim() }.firstOrNull { isHighwayName(it) }.orEmpty()
        }
        var direction = dir.second
        var side = dir.third
        // 직전 스텝이 같은 고속도로의 방면 전환이면 방면·좌우를 이어받는다 — `서인천IC 서울 방면 오른쪽에 고속도로 입구입니다.`
        // v0.95 (#3 EXIT-CHAIN-PASSED-IC-AND-LABELS-01): 직전 문구의 IC·고속도로가 현재 스텝과 **다른** 것이면 상속하지 않는다
        //   (지난 서인천IC 방면이 현재 부평IC 출구 안내에 섞이던 문제).
        if ((kind == HighwayGuideKind.ENTER || kind == HighwayGuideKind.EXIT) && (direction.isBlank() || side.isBlank()) && prev != null) {
            val prevText = listOf(prev.guideText, prev.instruction).filter { it.isNotBlank() }.joinToString(" ")
            if (prevText.contains("방면") && isHighwayOrMain(prevText)) {
                val p = parseDirectionLine(prevText)
                // v0.95 (#3): 직전 문구가 `○○IC 방면` 처럼 **다른 IC 이름을 방면으로** 달고 있으면 상속하지 않는다
                val dirIc = Regex("([가-힣A-Za-z0-9]+\\s?(?:IC|JC))\\s*방면").find(prevText)
                    ?.groupValues?.get(1)?.replace(" ", "").orEmpty()
                val sameIc = dirIc.isBlank() || ic.isBlank() || dirIc.equals(ic.replace(" ", ""), ignoreCase = true)
                val prevHw = p.first.trim()
                val sameHighway = prevHw.isBlank() || highway.isBlank() ||
                    prevHw == highway || highway.contains(prevHw) || prevHw.contains(highway)
                if (sameIc && sameHighway) {
                    if (direction.isBlank() && isHighwayName(p.first).let { it || p.first.contains("고속도로") || p.first.endsWith("대로") }) direction = p.second
                    if (side.isBlank() && p.third.isNotBlank() && p.third != "직진") side = p.third
                }
            }
        }
        if (direction.isBlank() || direction.length > 16) {
            // 방면이 없거나 너무 길면 방면 문구는 생략한다(지어내지 않는다).
            if (direction.length > 16) direction = ""
        }
        // v0.91 (#1): 진입 안내에 방면이 없으면 안내문구·고속도로명에서 방면을 찾아본다(추측 금지 — 문구에 있을 때만).
        if (kind == HighwayGuideKind.ENTER && direction.isBlank()) {
            direction = HighwayEntryPolicy.directionsFromText(text).joinToString("·")
        }
        return HighwayGuide(kind = kind, highwayName = highway, icName = ic, direction = direction, side = side)
    }

    private fun directionPart(direction: String): String = if (direction.isBlank()) "" else " $direction 방면"
    private fun sidePart(side: String): String =
        if (side.isBlank() || side == "직진") "" else " $side"

    /** 사전 안내 문장 — `500m 앞 서인천IC 서울 방면 오른쪽에 고속도로 입구입니다.` */
    fun advanceVoice(guide: HighwayGuide, distM: Double): String {
        val d = distancePhrase(distM)
        val ic = guide.icName
        val dir = directionPart(guide.direction)
        val side = sidePart(guide.side)
        return when (guide.kind) {
            HighwayGuideKind.ENTER -> when {
                ic.isNotBlank() -> "${d} 앞 ${ic}${dir}${side}에 고속도로 입구입니다."
                guide.highwayName.isNotBlank() -> "${d} 앞 ${guide.highwayName} 입구입니다."
                else -> "${d} 앞 고속도로 입구입니다."
            }
            HighwayGuideKind.EXIT -> when {
                ic.isNotBlank() -> "${d} 앞 ${ic}${dir}${side}에 고속도로 출구입니다."
                else -> "${d} 앞 고속도로 출구입니다."
            }
            HighwayGuideKind.JUNCTION, HighwayGuideKind.IC -> when {
                ic.isNotBlank() -> "${d} 앞 ${ic}${dir}${side} 도로입니다."
                else -> "${d} 앞 ${if (guide.kind == HighwayGuideKind.JUNCTION) "분기점" else "나들목"}입니다."
            }
            // v0.92 (OPT-04): 음성은 `방면` — 화면(`방향`)과 접미 역전 수정
            HighwayGuideKind.DIRECTION -> "${d} 앞 ${guide.highwayName}${dir}${side} 방면입니다."
            HighwayGuideKind.TOLLGATE -> "${d} 앞 ${ic.ifBlank { "요금소" }}${if (ic.isNotBlank()) " 요금소" else ""}가 있습니다."
        }
    }

    /**
     * 직전(`잠시 후 …`) 안내 문장.
     * 진입은 사용자 요청 문구 **`잠시 후 {고속도로명}으로 진입하세요.`** (받침에 따라 `…로`),
     * 분기·진출은 카카오내비식 `잠시 후 ○○IC △△ 방면 오른쪽 도로입니다.`
     */
    fun atTurnVoice(guide: HighwayGuide): String {
        val ic = guide.icName
        val dir = directionPart(guide.direction)
        val side = sidePart(guide.side)
        return when (guide.kind) {
            HighwayGuideKind.ENTER -> when {
                guide.highwayName.isNotBlank() -> "잠시 후 ${guide.highwayName}${josaRo(guide.highwayName)} 진입하세요."
                ic.isNotBlank() -> "잠시 후 ${ic}에서 진입하세요."
                else -> "잠시 후 고속도로로 진입하세요."
            }
            HighwayGuideKind.EXIT -> when {
                ic.isNotBlank() -> "잠시 후 ${ic}${dir}${side} 고속도로 출구입니다."
                // v6.8 (B-06): 좌측 출구여도 "오른쪽"으로 말하던 기본 문구 제거 — 아는 방향이 있을 때만 말한다.
                else -> "잠시 후${side} 고속도로 출구입니다."
            }
            HighwayGuideKind.JUNCTION, HighwayGuideKind.IC -> when {
                ic.isNotBlank() -> "잠시 후 ${ic}${dir}${side} 도로입니다."
                else -> "잠시 후 ${if (guide.kind == HighwayGuideKind.JUNCTION) "분기점" else "나들목"}입니다."
            }
            HighwayGuideKind.DIRECTION -> "잠시 후 ${guide.highwayName}${dir}${side} 방면입니다."
            HighwayGuideKind.TOLLGATE -> "이어서 요금소가 있습니다."
        }
    }

    /** 카카오내비 `이어서 고속도로 입구입니다.` — 진입 전 회전 안내에 이어 붙이는 한 줄. */
    fun followEntryText(): String = "이어서 고속도로 입구입니다."

    /** 사전 안내 반경(m) — 고속도로·분기·진출입은 1km, 그 밖은 500m. */
    fun advanceRangeM(guide: HighwayGuide, roadClass: RoadClass = RoadClass.GENERAL): Double {
        val highwayKind = guide.kind == HighwayGuideKind.ENTER || guide.kind == HighwayGuideKind.EXIT ||
            guide.kind == HighwayGuideKind.JUNCTION || guide.kind == HighwayGuideKind.IC ||
            guide.kind == HighwayGuideKind.TOLLGATE
        return if (highwayKind || roadClass.isHighway) ADVANCE_M_HIGHWAY else ADVANCE_M_GENERAL
    }

    /**
     * 폰 상단 배너·안경 도로명 줄에 쓰는 한 줄 — `서인천IC · 경인고속도로 진입 · 서울 방면` (+ 거리).
     * 화면 문구라 지어내지 않고 아는 값만 잇는다.
     */
    fun displayText(guide: HighwayGuide, distM: Double = -1.0): String {
        val parts = ArrayList<String>()
        when (guide.kind) {
            HighwayGuideKind.ENTER -> {
                if (guide.icName.isNotBlank()) parts.add(guide.icName)
                parts.add(if (guide.highwayName.isNotBlank()) "${guide.highwayName} 진입" else "고속도로 진입")
            }
            HighwayGuideKind.EXIT -> {
                if (guide.icName.isNotBlank()) parts.add(guide.icName)
                parts.add("고속도로 출구")
            }
            HighwayGuideKind.JUNCTION -> {
                if (guide.icName.isNotBlank()) parts.add(guide.icName)
                parts.add("분기")
            }
            HighwayGuideKind.IC -> {
                if (guide.icName.isNotBlank()) parts.add(guide.icName)
                parts.add("나들목")
            }
            HighwayGuideKind.TOLLGATE -> {
                parts.add(if (guide.icName.isNotBlank()) "${guide.icName} 요금소" else "요금소")
            }
            HighwayGuideKind.DIRECTION -> {
                parts.add(guide.highwayName.ifBlank { "고속도로" })
                if (guide.direction.isNotBlank()) parts.add("${guide.direction} 방면")
                if (guide.side.isNotBlank() && guide.side != "직진") parts.add(guide.side)
            }
        }
        if (guide.kind == HighwayGuideKind.ENTER || guide.kind == HighwayGuideKind.EXIT ||
            guide.kind == HighwayGuideKind.JUNCTION || guide.kind == HighwayGuideKind.IC
        ) {
            if (guide.direction.isNotBlank()) parts.add("${guide.direction} 방면")
        }
        val body = parts.joinToString(" · ")
        return if (distM >= 0.0 && distM <= BANNER_RANGE_M) "$body · ${distancePhrase(distM)}" else body
    }

    /**
     * 안경 HUD 도로명 줄 — 글자 폭이 좁아(3분할 가운데 줄 약 200px, 20f) **짧은 표기**만 쓴다.
     *  - 진입: `경인고속도로 진입` (고속도로명을 모르면 `고속도로 진입`)
     *  - 출구: `신월IC 출구` · 분기: `서운JC 분기` · 나들목: `부평IC` · 요금소: `인천TG 요금소`
     *  - 방면 전환: `서울 방면`
     * 전체 상세(IC·고속도로명·방면)는 폰 배너 [displayText] 가 맡는다.
     */
    fun hudText(guide: HighwayGuide): String = when (guide.kind) {
        // v0.91 (#1): 진입은 도로명 + 방면(화면은 `방향`) — 방면이 없으면 도로명만.
        HighwayGuideKind.ENTER -> {
            val head = if (guide.highwayName.isNotBlank()) "${guide.highwayName} 진입" else "고속도로 진입"
            val dirs = HighwayEntryPolicy.cleanDirections(guide.direction.split("·", ",", "/"))
            if (dirs.isEmpty()) head else "$head · ${dirs.joinToString("·")} 방향"
        }
        HighwayGuideKind.EXIT -> if (guide.icName.isNotBlank()) "${guide.icName} 출구" else "고속도로 출구"
        HighwayGuideKind.JUNCTION -> if (guide.icName.isNotBlank()) "${guide.icName} 분기" else "분기"
        HighwayGuideKind.IC -> guide.icName.ifBlank { "나들목" }
        HighwayGuideKind.TOLLGATE -> if (guide.icName.isNotBlank()) "${guide.icName} 요금소" else "요금소"
        // v0.92 (OPT-04): 화면은 `방향` — 음성(`방면`)과 역전돼 있던 것을 바로잡는다
        HighwayGuideKind.DIRECTION -> if (guide.direction.isNotBlank()) "${guide.direction} 방향" else guide.highwayName
    }
}

/**
 * v5.3 고속도로 안내 상태 기계 — 스텝마다 사전(`advance`) 1회 → 직전(`at_turn`) 1회.
 *
 * 스텝이 바뀌면 발화 이력을 지운다. 같은 단계는 한 번만 돌려준다. 안내가 끝나면 [reset].
 */
class HighwayGuideVoiceTracker {

    private var stepIndex: Int = -1
    private val spoken = HashSet<String>()

    /** 테스트·디버그용 */ fun spokenKeys(): Set<String> = spoken.toSet()
    fun currentStepIndex(): Int = stepIndex

    fun reset() {
        stepIndex = -1
        spoken.clear()
    }

    /**
     * @return 읽을 문장(단계 포함). 아직 읽을 때가 아니거나 이미 읽었으면 null.
     */
    fun announce(index: Int, guide: HighwayGuide?, distM: Double, roadClass: RoadClass = RoadClass.GENERAL): HighwayVoiceLine? {
        if (index != stepIndex) {
            stepIndex = index
            spoken.clear()
        }
        if (guide == null || distM.isNaN() || distM < 0.0) return null
        val atRange = V53HighwayGuidancePolicy.AT_TURN_M
        val advanceRange = V53HighwayGuidancePolicy.advanceRangeM(guide, roadClass)
        if (distM <= atRange) {
            if (!spoken.add(HighwayVoiceStage.AT_TURN.key)) return null
            spoken.add(HighwayVoiceStage.ADVANCE.key)
            return HighwayVoiceLine(V53HighwayGuidancePolicy.atTurnVoice(guide), HighwayVoiceStage.AT_TURN)
        }
        if (distM <= advanceRange) {
            if (!spoken.add(HighwayVoiceStage.ADVANCE.key)) return null
            return HighwayVoiceLine(V53HighwayGuidancePolicy.advanceVoice(guide, distM), HighwayVoiceStage.ADVANCE)
        }
        return null
    }
}
