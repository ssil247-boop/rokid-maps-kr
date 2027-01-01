package com.rokid.hud.shared.guide

/**
 * v0.87 (GANTRY-TEXT-ABBR-01 · GANTRY-SHORTFORM-DICT-01): **문형(갠트리) 표지판 글자 축약·크기 정책** — 순수 Kotlin.
 *
 * 하단 3분할 우측 안내 칸(480 기준 153.6px, 내용 폭 145.6px)에 갈래 2~3개를 나란히 넣으면 패널 하나가
 * 46~71px 로 좁아 v0.85 규칙(2줄·8자 말줄임)으로는 5.4~7.1px 로 뭉개졌다. 이 정책은
 *  1) **글자 크기 사다리**(갈래 수별 기본→하한: 1갈래 11px, 2갈래 10→9px, 3갈래 9→8px)를 먼저 쓰고,
 *  2) 그래도 안 들어가면 **공식 약칭 사전**(`SHORTFORM_DICT`)으로 줄인 뒤(행정접두 제거 → 도로명 축약 →
 *     구조물 축약 → 꾸밈말 제거 → 공백 제거 → 2차 도로명 축약 → 도시명 제거 → 꼬리 축약),
 *  3) 축약 결과에 다시 가장 큰 글자 크기를 적용하고,
 *  4) **갈래끼리 같은 글자가 되면(충돌) 충돌을 푼다**(IC/JC/TG 종류 접미는 보존, 단어 경계 절단).
 *
 * 기관명(`○○시청`·`○○구청`·`○○경찰서` 등)은 행정접두만 떼고 임의 약칭하지 않는다(S1 기관명 제외).
 * 축약은 IC/JC/TG 같은 **상호 구분이 필요한 자료**에만 적용하고, 영문 `ETA` 표기는 금지한다.
 */
object GantrySignTextPolicy {

    /** 안내 칸 내용 폭(480 기준, 좌우 4px 여백 제외) */
    const val CONTENT_W = 145.6f
    /** 갈래 패널 사이 간격(px) */
    const val PANEL_GAP = 3.0f
    /** 패널 좌우 안쪽 여백(px) */
    const val PANEL_PAD = 2.5f
    /** 1갈래(도로표지판 상자 모드)에서 화살표 오른쪽 글자 폭(px) */
    const val SINGLE_TEXT_W = 119.1f

    /** 금지 토큰 — 왼쪽 칸은 `HH:mm`/`N분` 만 쓴다(영문 ETA 금지). */
    const val FORBIDDEN_TOKEN = "ETA"

    /** 갈래 수별 글자 크기 사다리 — base / floor(px) */
    fun baseTextSize(branches: Int): Float = when (branches.coerceIn(1, 3)) { 1 -> 11f; 2 -> 10f; else -> 9f }
    fun floorTextSize(branches: Int): Float = when (branches.coerceIn(1, 3)) { 1 -> 11f; 2 -> 9f; else -> 8f }

    /**
     * v0.87 (GANTRY-SHORTFORM-DICT-01): **공식 약칭 사전 상수** — 일관된 축약·테스트 고정용.
     * 값은 왼쪽이 원문, 오른쪽이 공식 약칭이다.
     */
    val SHORTFORM_DICT: List<Pair<String, String>> = listOf(
        "인천국제공항고속도로" to "인천공항고속",
        "인천국제공항" to "인천공항",
        "국제공항고속도로" to "공항고속",
        "수도권제1순환고속도로" to "수도권1순환",
        "수도권제1순환" to "1순환",
        "수도권제2순환고속도로" to "수도권2순환",
        "제2경인고속도로" to "제2경인",
        "제3경인고속도로" to "제3경인",
        "경인고속도로" to "경인고속",
        "경부고속도로" to "경부고속",
        "서해안고속도로" to "서해안고속",
        "영동고속도로" to "영동고속",
        "중부고속도로" to "중부고속",
        // v0.95 (#13 SIGN-ABBR-STALE-AND-CITIES-01): 전국 고속도로 약칭 확충
        "중부내륙고속도로" to "중부내륙고속",
        "중앙고속도로" to "중앙고속",
        "당진영덕고속도로" to "당진영덕고속",
        "통영대전고속도로" to "통영대전고속",
        "서천공주고속도로" to "서천공주고속",
        "순천완주고속도로" to "순천완주고속",
        "평택파주고속도로" to "평택파주고속",
        "서울양양고속도로" to "서울양양고속",
        "광주원주고속도로" to "광주원주고속",
        "광주대구고속도로" to "광주대구고속",
        "부산울산고속도로" to "부산울산고속",
        "대구부산고속도로" to "대구부산고속",
        "울산고속도로" to "울산고속",
        "서울문산고속도로" to "서울문산고속",
        "용인서울고속도로" to "용인서울고속",
        "남해고속도로" to "남해고속",
        "호남고속도로" to "호남고속"
    )

    /**
     * v0.95 (#13): **옛 명칭 → 현행 명칭** 별칭. 2020년 개칭된 `서울외곽순환고속도로` 는
     * `수도권제1순환고속도로` 와 같은 도로다 — 옛 이름을 그대로 화면에 내보내지 않고 현행 약칭으로 통일한다.
     * (구 입력 호환은 이 별칭으로만 유지한다.)
     */
    val STALE_ALIASES: List<Pair<String, String>> = listOf(
        "서울외곽순환고속도로" to "수도권제1순환고속도로",
        "서울외곽순환" to "수도권1순환"
    )

    /** 옛 명칭을 현행 명칭으로 바꾼다. */
    fun normalizeStale(s: String): String {
        var out = s
        for ((old, new) in STALE_ALIASES) {
            if (out.contains(old)) out = out.replace(old, new)
        }
        return out
    }

    /** 행정 접두 — `인천광역시청 → 시청`, `인천광역시 가정지하차도 → 가정지하차도` 용 */
    val ADMIN_PREFIXES: List<String> = listOf(
        "서울특별시", "부산광역시", "대구광역시", "인천광역시", "광주광역시", "대전광역시", "울산광역시",
        "세종특별자치시", "경기도", "강원특별자치도", "강원도", "충청북도", "충청남도", "전북특별자치도",
        "전라북도", "전라남도", "전남광주통합특별시", "경상북도", "경상남도", "제주특별자치도", "제주도"
    )

    /** 도시·지역 접두(2차 축약 S6b — `수원신갈IC → 신갈IC`, `인천IC → IC` 처럼 너무 짧아지면 유지) */
    val CITY_PREFIXES: List<String> = listOf(
        "서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "수원", "춘천", "청주", "천안",
        "전주", "포항", "창원", "제주", "안양", "성남", "고양", "용인", "화성", "김포", "파주", "평택", "안산", "부천",
        // v0.95 (#13): 전국 주요 도시 확충 — 표지판 축약 1단계를 전국에서 동일하게 적용
        "군산", "목포", "여수", "순천", "경주", "구미", "원주", "강릉", "속초", "충주", "제천", "공주",
        "익산", "양산", "진주", "통영", "김해", "안동", "김천", "나주", "광양", "시흥", "군포", "의정부",
        "남양주", "하남", "오산", "이천", "여주", "논산", "보령", "서산", "당진", "아산", "영주", "상주"
    )

    /** 노선 종류 접미 — 약칭·꼬리 절단에서 끝까지 보존한다. */
    val ROUTE_SUFFIXES: List<String> = listOf("IC", "JC", "TG", "I.C.", "J.C.", "T.G.")

    /** 기관명(임의 약칭 금지 — 행정접두만 제거) 키워드 */
    val ORG_TOKENS: List<String> = listOf(
        "시청", "구청", "군청", "행정복지센터", "주민센터", "경찰서", "지구대", "파출소", "소방서",
        "우체국", "법원", "검찰", "세무서", "교육청", "병원", "학교", "대학교", "공항공사"
    )

    data class GantryLabel(
        /** 패널에 그릴 최종 글자 */
        val text: String,
        /** 적용 글자 크기(px, 480 기준) */
        val textSize: Float,
        /** 적용 단계 이름 (`S0`·`S1`… `S7`·`collision`) */
        val step: String,
        /** 패널 폭 안에 들어가는가 */
        val fits: Boolean
    )

    /** 글자 하나의 폭(em) — 한글 1.0, 라틴/숫자/기호 0.62 (v0.85 실측 보수값). */
    fun charEm(ch: Char): Float = if (ch.code < 0x2E80) 0.62f else 1.0f
    fun widthEm(s: String): Float = s.sumOf { charEm(it).toDouble() }.toFloat()
    fun widthPx(s: String, size: Float): Float = widthEm(s) * size

    /** 갈래 패널 안쪽 글자 폭(px) */
    fun panelInnerWidth(branches: Int): Float {
        val n = branches.coerceIn(1, 3)
        val outer = (CONTENT_W - PANEL_GAP * (n - 1)) / n
        return outer - 2f * PANEL_PAD
    }

    /** 갈래 n 일 때 글자 영역 폭(1갈래는 도로표지판 상자 모드처럼 화살표 자리를 뺀 폭) */
    fun textAreaWidth(branches: Int): Float =
        if (branches.coerceIn(1, 3) == 1) SINGLE_TEXT_W else panelInnerWidth(branches)

    /** 문형·약칭 결과에 영문 `ETA` 가 섞여 있는가(금지 검사). */
    fun containsEta(text: String?): Boolean =
        text?.contains(FORBIDDEN_TOKEN, ignoreCase = true) == true

    /** 영문 `ETA` 금지 — 라벨 목록에 하나라도 있으면 false. */
    fun noEta(labels: List<String>): Boolean = labels.none { containsEta(it) }

    private val ROUTE_TYPE = Regex("(IC|JC|TG|I\\.C\\.|J\\.C\\.|T\\.G\\.)$")
    private val PAREN = Regex("\\([^)]*\\)|\\[[^\\]]*\\]")
    private val ADMIN_SPLIT = Regex("^([가-힣]{2,5}(?:시|군|구))\\s+(.+)$")

    /** S1: 행정 접두 제거 */
    fun cAdmin(s: String): String {
        for (a in ADMIN_PREFIXES) {
            if (s.startsWith(a) && s.length - a.length >= 2) return s.substring(a.length).trim()
        }
        val m = ADMIN_SPLIT.find(s) ?: return s
        return m.groupValues[2].trim()
    }

    /** S2: 도로명 축약 1차 */
    fun cRoad1(s: String): String {
        if (s.contains("국제공항고속도로")) return s.replace("국제공항고속도로", "공항")
        for ((k, v) in SHORTFORM_DICT) {
            if (s == k) return v
        }
        val pats = listOf(
            Regex("^수도권제(\\d+)순환고속도로$") to "수도권$1순환",
            Regex("^제(\\d+)순환고속도로$") to "$1순환",
            Regex("^(.{2,})도시고속도로$") to "$1",
            Regex("^(.{2,})자동차전용도로$") to "$1",
            Regex("^(.{2,})고속도로$") to "$1고속"
        )
        for ((re, rep) in pats) {
            val r = re.replace(s, rep)
            if (r != s) return r
        }
        return s
    }

    /** S3: 구조물 축약 */
    fun cStruct(s: String): String {
        val r = s
            .replace(Regex("지하차도$"), "지하")
            .replace(Regex("(?:고가도로|고가차도|고가교)$"), "고가")
            .replace(Regex("회전교차로$"), "회전")
            .replace(Regex("(북|남|동|서)단$"), "$1")
        return r
    }

    /** S4: 꾸밈말·일반도로 제거 (기관명은 `광역시청 → 시청` 만, 임의 약칭 금지) */
    fun cTrim(s: String, kind: String): String {
        var r = PAREN.replace(s, "").trim()
        if (r != s && r.isNotEmpty()) return r
        r = Regex("\\s*(출구|진입)$").replace(s, "").trim()
        if (r.isNotEmpty() && r != s) return r
        r = s.replace("광역시청", "시청").replace("특별시청", "시청")
        if (r != s) return r
        r = Regex("\\s*(사거리|오거리|삼거리|교차로)$").replace(s, "").trim()
        if (r.length >= 2 && r != s) return r
        r = Regex("^(.{2,})도로$").replace(s, "$1")
        if (r != s) return r
        if (kind == "place" && s.length >= 3 && s.last() in "동읍면") return s.dropLast(1)
        return s
    }

    /** S5: 공백 제거 */
    fun cNoSpace(s: String): String = s.replace(" ", "")

    /** S6: 도로명 2차 축약 */
    fun cRoad2(s: String): String {
        var r = Regex("^(.{2,})고속$").replace(s, "$1")
        if (r != s) return r
        r = Regex("^수도권(\\d)순환$").replace(s, "$1순환")
        if (r != s) return r
        r = Regex("^(.+)회전$").replace(s, "$1")
        if (r != s) return r
        return s
    }

    /** S6b: 앞 도시명 제거 (IC/JC/TG 또는 3자 이상 남을 때만) */
    fun cDropCity(s: String): String {
        for (c in CITY_PREFIXES) {
            if (s.startsWith(c) && s.length - c.length >= 2) {
                val r = s.substring(c.length).trim()
                if (ROUTE_TYPE.containsMatchIn(r) || r.length >= 3) return r
            }
        }
        return s
    }

    /**
     * S7: 꼬리 축약 — 글자 예산에 맞춰 뒤에서부터 남기되 **IC/JC/TG 종류 접미는 보존**한다.
     * 예: `수원신갈IC` → `신갈IC`, `수원장안JC` → `장안JC`.
     */
    fun cTail(s: String, budgetEm: Float): String {
        val m = ROUTE_TYPE.find(s)
        val suffix = m?.groupValues?.getOrNull(1).orEmpty()
        val stem = if (suffix.isEmpty()) s else s.dropLast(suffix.length)
        if (suffix.isNotEmpty()) {
            val allow = budgetEm - widthEm(suffix)
            var out = ""
            for (i in stem.indices.reversed()) {
                val ch = stem[i]
                if (widthEm(ch + out) > allow) break
                out = ch + out
            }
            return out + suffix
        }
        var out = ""
        for (i in stem.indices.reversed()) {
            val ch = stem[i]
            if (widthEm(ch + out) > budgetEm) break
            out = ch + out
        }
        return out
    }

    /** 단어 경계 절단 — 공백이 있으면 마지막 공백에서, 없으면 cTail(접미 보존). */
    fun wordBoundaryTruncate(s: String, budgetEm: Float): String {
        if (widthEm(s) <= budgetEm) return s
        val sp = s.lastIndexOf(' ')
        if (sp >= 1 && widthEm(s.substring(0, sp)) <= budgetEm) return s.substring(0, sp)
        return cTail(s, budgetEm)
    }

    /** 축약 사다리 S1~S6b — 예산 안에 드는 첫 단계를 돌려준다. */
    fun abbreviate(raw: String, budgetEm: Float, kind: String = "road"): Pair<String, String> {
        val s = normalizeStale(TripleRoadSignPolicy.cleanName(raw))
        if (s.isEmpty()) return "" to "clean"
        if (widthEm(s) <= budgetEm) return s to "S0"
        val steps: List<Pair<String, (String) -> String>> = listOf(
            "S1" to { x: String -> cAdmin(x) },
            "S2" to { x: String -> cRoad1(x) },
            "S3" to { x: String -> cStruct(x) },
            "S4" to { x: String -> cTrim(x, kind) },
            "S5" to { x: String -> cNoSpace(x) },
            "S6" to { x: String -> cRoad2(x) },
            "S6b" to { x: String -> cDropCity(x) }
        )
        var cur = s
        for ((name, fn) in steps) {
            cur = fn(cur)
            if (cur.isNotEmpty() && widthEm(cur) <= budgetEm) return cur to name
        }
        return wordBoundaryTruncate(cur, budgetEm) to "S7"
    }

    /**
     * 글자 크기 사다리 → 축약 → 재적용 → 단어 경계 절단. **크기 조절과 약칭을 분리**한다.
     * @param branchCount 그 패널을 포함한 갈래 수(1~3)
     */
    fun fit(raw: String?, branchCount: Int, kind: String = "road"): GantryLabel {
        val n = branchCount.coerceIn(1, 3)
        val area = textAreaWidth(n)
        val base = baseTextSize(n)
        val floor = floorTextSize(n)
        val cleaned = normalizeStale(TripleRoadSignPolicy.cleanName(raw))
        if (cleaned.isEmpty()) return GantryLabel("", base, "clean", true)
        val sizes = if (floor < base) listOf(base, floor) else listOf(base)
        for (sz in sizes) {
            if (widthPx(cleaned, sz) <= area) return GantryLabel(cleaned, sz, "S0", true)
        }
        val budgetEm = area / floor
        val (out, step) = abbreviate(cleaned, budgetEm, kind)
        for (sz in sizes) {
            if (widthPx(out, sz) <= area) return GantryLabel(out, sz, step, true)
        }
        // 아직 넘치면 단어 경계 절단(IC/JC/TG 접미 보존)
        val tail = wordBoundaryTruncate(out, budgetEm)
        return GantryLabel(tail, floor, "$step+cut", widthPx(tail, floor) <= area + 0.01f)
    }

    /**
     * **갈래 충돌 방지** — 여러 갈래 라벨을 각각 [fit] 한 뒤, 서로 같은 글자가 되면(약칭 충돌)
     * 충돌한 라벨을 덜 줄인 꼬리 절단(접미 보존)으로 다시 만들어 서로 다르게 만든다.
     * 그래도 같으면 뒤에서부터 남기는 길이를 늘려 가며 구분점을 찾고, 끝내 같으면 원문 유지를 시도한다.
     */
    fun fitBranches(raws: List<String?>, branchCount: Int = raws.size, kind: String = "road"): List<GantryLabel> {
        val n = branchCount.coerceAtLeast(1)
        val out = raws.map { fit(it, n, kind) }.toMutableList()
        val area = textAreaWidth(n)
        val floor = floorTextSize(n)
        val budget = area / floor
        // 충돌 그룹 해소
        var guard = 0
        while (guard++ < 8) {
            val seen = HashMap<String, Int>()
            var changed = false
            for (i in out.indices) {
                val t = out[i].text
                if (t.isEmpty()) continue
                val prev = seen[t]
                if (prev != null) {
                    // 충돌: i 를 원문에서 조금 더 남겨(예산 + 여유) 접미를 보존한 채 다시 자른다
                    val raw = normalizeStale(TripleRoadSignPolicy.cleanName(raws.getOrNull(i)))
                    val alt = cTail(raw, budget + 0.62f * (guard + 1))
                    if (alt.isNotEmpty() && alt != t) {
                        out[i] = GantryLabel(alt, floor, "collision", widthPx(alt, floor) <= area + 0.01f)
                        changed = true
                    } else {
                        // 원문 그대로가 유일하게 구분되면 원문 표시(폭은 넘더라도 잘못된 갈래 표기는 금지)
                        val orig = raw.ifBlank { t }
                        if (orig != t) {
                            out[i] = GantryLabel(orig, floor, "collision-raw", false)
                            changed = true
                        }
                    }
                } else {
                    seen[t] = i
                }
            }
            if (!changed) break
        }
        return out
    }

    /** 약칭 사전 전 쌍 충돌 검사 — 서로 다른 원문이 같은 약칭으로 합쳐지는 쌍이 없어야 한다. */
    fun dictPairsCollisionFree(dict: List<Pair<String, String>> = SHORTFORM_DICT): Boolean {
        val keys = HashSet<String>()
        val vals = HashMap<String, String>()
        for ((k, v) in dict) {
            if (k.isBlank() || v.isBlank()) return false
            if (!keys.add(k)) return false
            val prev = vals.putIfAbsent(v, k)
            if (prev != null && prev != k) return false
        }
        // 전 쌍: 서로 다른 원문의 약칭이 서로의 접두·동치가 되지 않는지(짧은 약칭이 다른 원문과 같은 결과 금지)
        for (i in dict.indices) for (j in i + 1 until dict.size) {
            val (ka, va) = dict[i]
            val (kb, vb) = dict[j]
            if (ka == kb) return false
            if (va == vb) return false
            if (va == kb && vb == ka) return false
        }
        return true
    }

    /** 기관명(임의 약칭 금지 대상)인가. */
    fun isOrgName(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        return ORG_TOKENS.any { t.contains(it) }
    }
}
