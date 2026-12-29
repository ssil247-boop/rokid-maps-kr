package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * v4.6: **지하차도·고가도로·터널·진출·합류** 진입 사전 안내 — 순수 규칙(`StructureAdvancePolicyTest`).
 *
 * 사용자 요청(2026-12-19): 참고 유튜브 `T-MAP내비게이션 경고음 뜻 알고 계신가요?`
 *  - ③ 지하차도·고가 진입을 지도에 직관적으로 구분 표시(음성 예고 + 안경 미니맵 강조 연동)
 *
 * 기존(v2.28) [UnderpassClassifier] 가 `지하차도` 진입·옆길을, [HighwayEntryPolicy] 가 고속도로 진입을
 * 맡는다. 이 규칙은 **그 밖에 방향전환이 아닌 직진 스텝**에서도 안내문구·도로명에
 * `지하차도 · 고가 · 고가도로 · 터널 · 진출 · 합류`가 있으면 자연스럽게 사전 예고를 만들고,
 * 안경 오른쪽 미니맵이 같은 값을 그대로 그릴 수 있게 [StructureKind] 를 돌려준다.
 *
 * | 종류 | 예고 문장(300m 기준) | 안경 미니맵 |
 * | --- | --- | --- |
 * | 지하차도 | (기존 [UnderpassClassifier] 300m 예고 유지) | 점선 양옆 벽 가이드 |
 * | 고가도로 | `약 300미터 앞에 고가도로 진입입니다.` | 강조 꺾쇠 `>>` |
 * | 터널 | `약 300미터 앞에 터널 진입입니다.` | 강조 꺾쇠 `>>` |
 * | 진출 | `약 300미터 앞에 진출로입니다.` | 강조 꺾쇠 `>>` |
 * | 합류 | `약 300미터 앞에 합류 구간입니다.` | 강조 꺾쇠 `>>` |
 *
 * 안드로이드에 의존하지 않는다.
 */
enum class StructureKind(val key: String) {
    NONE(""),
    UNDERPASS("underpass"),
    OVERPASS("overpass"),
    /** v0.69 (4): 고가도로 옆길(지상 측도) — 고가 상판을 두고 지상 도로로 진행 */
    OVERPASS_SIDE("overpass_side"),
    TUNNEL("tunnel"),
    EXIT("exit"),
    MERGE("merge"),
    /** v0.83 (TMAP-BRIDGE-KIND-01): 다리·교량(대교) — TMAP turnType 122 · facilityKind="bridge" */
    BRIDGE("bridge");

    val isActive: Boolean get() = this != NONE

    companion object {
        fun fromKey(key: String?): StructureKind = when (key?.trim()?.lowercase()) {
            UNDERPASS.key -> UNDERPASS
            OVERPASS.key -> OVERPASS
            OVERPASS_SIDE.key -> OVERPASS_SIDE
            TUNNEL.key -> TUNNEL
            EXIT.key -> EXIT
            MERGE.key -> MERGE
            BRIDGE.key -> BRIDGE
            else -> NONE
        }
    }
}

object StructureAdvancePolicy {

    /** 사전 예고를 읽는 거리(m) — 일반도로 회전 사전 안내(300m)와 같은 느낌. */
    const val ADVANCE_M = 300.0

    /** 사전 예고 상한(허용 범위) — 350m 안에 들어오면 예고한다. */
    const val ADVANCE_RADIUS_M = 350.0

    /** 지하차도 표기 — [UnderpassClassifier] 와 같은 기준. */
    private val UNDERPASS_TOKENS = listOf("지하차도", "지하도로", "토끼굴")
    /** 고가도로 표기. */
    // v0.70 (화살표-14): 네이버 Directions5 의 "고가차로 진입/옆길" 표기 추가
    private val OVERPASS_TOKENS = listOf("고가도로", "고가 도로", "고가교", "고가 진입", "고가 옆", "고가로", "고가옆", "고가도로옆", "고가도로 옆", "고가차로")
    /** v0.69 (4): 고가도로 **옆길**(지상 측도) 표기 — `고가도로옆`, `고가 옆`, `측도`, `옆길`. */
    private val SIDE_TOKENS = listOf("옆길", "옆도로", "옆", "측도")
    /** 터널 표기. */
    private val TUNNEL_TOKENS = listOf("터널")
    /** 진출 표기 — 고속도로·도시고속도로 진출로. */
    private val EXIT_TOKENS = listOf("진출")
    /** 합류 표기. */
    private val MERGE_TOKENS = listOf("합류")
    /** v0.83 (TMAP-BRIDGE-KIND-01): 교량 표기 — `대교`·`교량`·`다리` (단 `대교차로` 같은 교차로 이름은 제외) */
    private val BRIDGE_TOKENS = listOf("교량", "대교", "다리", "브릿지", "브리지")

    /**
     * 안내문구·도로명에서 구조물 종류를 판정한다.
     * 우선순위: 지하차도 → 고가도로 → 터널 → 진출 → 합류.
     */
    fun kindOf(
        instruction: String?,
        roadName: String? = null,
        turnType: Int = 0,
        /** v0.90 (W-02): TMAP LineString 시설물 구분 — `tunnel` · `overpass` · `underpass` · `bridge` */
        facilityKind: String? = null
    ): StructureKind {
        // v0.69 (4): TMAP 공식 turnType — 120 고가도로(진입), 124 고가도로옆(지상 옆길)
        if (turnType == 124) return StructureKind.OVERPASS_SIDE
        if (turnType == 120) return StructureKind.OVERPASS
        // v0.83 (TMAP-BRIDGE-KIND-01): TMAP turnType 122 = 교량
        if (turnType == 122) return StructureKind.BRIDGE
        val text = listOf(instruction.orEmpty(), roadName.orEmpty()).joinToString(" ").trim()
        // v0.90 (W-02): 문구에 이름(예: `광안대로`)만 있어 토큰이 없을 때 TMAP facilityKind 를 근거로 삼는다
        if (text.isEmpty()) return when (facilityKind?.trim()?.lowercase()) {
            "tunnel" -> StructureKind.TUNNEL
            "overpass" -> StructureKind.OVERPASS
            "underpass" -> StructureKind.UNDERPASS
            "bridge" -> StructureKind.BRIDGE
            else -> StructureKind.NONE
        }
        if (UNDERPASS_TOKENS.any { text.contains(it) }) return StructureKind.UNDERPASS
        // `고가` 는 단독보다 `고가도로`·`고가로`·`고가 진입` 같은 복합 표기를 우선한다.
        if (OVERPASS_TOKENS.any { text.contains(it) } || Regex("(^|[\\s—\\-])고가($|[\\s—\\-])").containsMatchIn(text)) {
            // v0.69 (4): 고가도로 표기 + 옆길 표기(옆·측도·옆길) → 고가도로 옆길
            if (SIDE_TOKENS.any { text.contains(it) } && !text.contains("진입")) return StructureKind.OVERPASS_SIDE
            return StructureKind.OVERPASS
        }
        if (TUNNEL_TOKENS.any { text.contains(it) }) return StructureKind.TUNNEL
        // v0.83 (TMAP-BRIDGE-KIND-01): 교량 — `대교차로`·`대교앞` 같은 교차로 이름은 제외한다(RoadStructureIconPolicy 와 같은 기준)
        if (!text.contains("대교차로") && !text.contains("대교앞") && !text.contains("대교사거리") &&
            BRIDGE_TOKENS.any { text.contains(it) }) return StructureKind.BRIDGE
        if (EXIT_TOKENS.any { text.contains(it) }) return StructureKind.EXIT
        if (MERGE_TOKENS.any { text.contains(it) }) return StructureKind.MERGE
        // v0.90 (W-02): 문구 토큰으로 못 가린 구조물은 공식 facilityKind 로 판정한다
        return when (facilityKind?.trim()?.lowercase()) {
            "tunnel" -> StructureKind.TUNNEL
            "overpass" -> StructureKind.OVERPASS
            "underpass" -> StructureKind.UNDERPASS
            "bridge" -> StructureKind.BRIDGE
            else -> StructureKind.NONE
        }
    }

    /** 구조물 이름을 안내문구·시설물 이름에서 짧게 뽑는다 — 예: `원이시루 터널`, `문학지하차도`. 모르면 빈 문자열. */
    fun nameOf(kind: StructureKind, instruction: String?, facilityName: String? = null, roadName: String? = null): String {
        if (kind == StructureKind.NONE) return ""
        if (kind == StructureKind.BRIDGE) return bridgeNameOf(instruction, facilityName, roadName)
        val suffix = when (kind) {
            StructureKind.UNDERPASS -> "지하차도"
            StructureKind.OVERPASS -> "고가도로"
            StructureKind.OVERPASS_SIDE -> "고가도로"
            StructureKind.TUNNEL -> "터널"
            else -> return ""
        }
        for (src in listOf(facilityName.orEmpty(), instruction.orEmpty(), roadName.orEmpty())) {
            val tokens = src.split(' ', '—', '-', ',', '(', ')', '→')
            for (raw in tokens) {
                val t = raw.trim()
                if (t.endsWith(suffix) && t.length in (suffix.length + 1)..(suffix.length + 10)) return t
            }
            // `원이시루 터널 진입` 처럼 앞 단어와 띄어 쓴 이름
            val idx = src.indexOf(suffix)
            if (idx > 0) {
                val before = src.substring(0, idx).trim().split(' ').lastOrNull().orEmpty().trim('—', '-', '(', ')')
                if (before.length in 1..8 && before.all { it.isLetterOrDigit() || it in '가'..'힣' }) return "$before $suffix"
            }
        }
        return ""
    }

    /** v0.83: 교량 이름 추출 — `서해대교`·`영종대교`·`○○교량`. 모르면 빈 문자열. */
    private fun bridgeNameOf(instruction: String?, facilityName: String?, roadName: String?): String {
        for (src in listOf(facilityName.orEmpty(), instruction.orEmpty(), roadName.orEmpty())) {
            for (raw in src.split(' ', '—', '-', ',', '(', ')', '→')) {
                val t = raw.trim()
                if (t.length in 2..14 && !t.contains("교차로") && !t.contains("사거리") &&
                    (t.endsWith("대교") || t.endsWith("교량") || t.endsWith("다리") || t.contains("대교"))) {
                    return t
                }
            }
        }
        return ""
    }

    /** 진입 예고 문장. [kind] 가 NONE·UNDERPASS 면 빈 문자열(지하차도는 기존 [UnderpassClassifier] 가 읽는다). */
    fun advanceText(kind: StructureKind, name: String = "", distM: Double = ADVANCE_M): String {
        if (kind == StructureKind.NONE || kind == StructureKind.UNDERPASS) return ""
        val d = distancePhrase(distM)
        val n = name.trim()
        return when (kind) {
            StructureKind.OVERPASS -> "약 $d 앞에 ${n.ifBlank { "고가도로" }} 진입입니다."
            StructureKind.OVERPASS_SIDE -> "약 $d 앞에 ${n.ifBlank { "고가도로" }} 옆길입니다."
            StructureKind.TUNNEL -> "약 $d 앞에 ${n.ifBlank { "터널" }} 진입입니다."
            StructureKind.EXIT -> if (n.isBlank()) "약 $d 앞에 진출로입니다." else "약 $d 앞에 $n 진출입니다."
            StructureKind.MERGE -> if (n.isBlank()) "약 $d 앞에 합류 구간입니다." else "약 $d 앞에 $n 합류입니다."
            StructureKind.BRIDGE -> "약 $d 앞에 ${n.ifBlank { "교량" }} 입니다."
            else -> ""
        }
    }

    /** 이름을 모를 때 쓰는 기본 이름 — `고가도로` · `터널` · `진출로` · `합류 구간`. */
    fun defaultLabel(kind: StructureKind): String = when (kind) {
        StructureKind.UNDERPASS -> "지하차도"
        StructureKind.OVERPASS -> "고가도로"
        StructureKind.OVERPASS_SIDE -> "고가도로 옆길"
        StructureKind.TUNNEL -> "터널"
        StructureKind.EXIT -> "진출로"
        StructureKind.MERGE -> "합류 구간"
        StructureKind.BRIDGE -> "교량"
        StructureKind.NONE -> ""
    }

    /** 거리 문구 — 100m 단위 반올림(예: `300미터`). */
    fun distancePhrase(meters: Double): String {
        if (!meters.isFinite()) return "" // v6.0 P5-03
        val rounded = (meters.coerceAtLeast(0.0) / 100.0).roundToInt() * 100
        if (rounded >= 1000) {
            return if (rounded % 1000 == 0) "${rounded / 1000}킬로미터"
            else String.format(java.util.Locale.US, "%.1f킬로미터", rounded / 1000.0)
        }
        return "${maxOf(100, rounded)}미터"
    }
}

/**
 * 스텝별 구조물 사전 예고 1회 기록.
 *
 * - 스텝([announce] 의 `stepIndex`)이 바뀌면 기록을 지운다 → 다음 터널·고가도 다시 안내.
 * - 지하차도([StructureKind.UNDERPASS])는 기존 [StepVoiceTracker] 가 읽으므로 여기서는 돌려주지 않는다(중복 금지).
 * - [advanceRangeM] 안에서 **사전 예고 1회**만 읽는다.
 * - 호출부([NavigationManager])는 그 스텝에서 [StepVoiceTracker] 가 아직 아무 말도 하지 않았을 때만 부른다 —
 *   방향전환 안내(사전 안내)와 겹쳐 두 문장이 연달아 읽히지 않게 한다.
 */
class StructureAdvanceTracker(
    private val advanceRangeM: Double = StructureAdvancePolicy.ADVANCE_RADIUS_M
) {
    private var stepIndex: Int = -1
    private val spoken = HashSet<String>()
    var lastKind: StructureKind = StructureKind.NONE
        private set

    /** 테스트·디버그용 */
    fun spokenKeys(): Set<String> = spoken.toSet()

    fun reset() {
        stepIndex = -1
        spoken.clear()
        lastKind = StructureKind.NONE
    }

    /** 지금 기억하는 스텝 번호(테스트·디버그용) */
    fun currentStepIndex(): Int = stepIndex

    /**
     * @param stepIndex 현재 안내 중인 스텝 번호
     * @param instruction 안내문구
     * @param roadName 도로명
     * @param distM 다음 회전 지점까지 남은 거리(m)
     * @param facilityName 시설물 이름(모르면 빈 문자열)
     * @param skip 구조물이 있어도 안내하지 말아야 하면 true(주차장·건물 내 등)
     * @return 읽을 문장. 없으면 null.
     */
    fun announce(
        stepIndex: Int,
        instruction: String?,
        roadName: String? = null,
        distM: Double,
        facilityName: String? = null,
        skip: Boolean = false
    ): String? {
        if (stepIndex != this.stepIndex) {
            this.stepIndex = stepIndex
            spoken.clear()
            lastKind = StructureKind.NONE
        }
        if (skip || distM.isNaN() || distM < 0.0) return null
        val kind = StructureAdvancePolicy.kindOf(instruction, roadName)
        if (kind == StructureKind.NONE) {
            // v0.83 (NATIONAL-BYPASS-POLICY-01): 국도 우회로·측도 진입 예고
            val bk = NationalBypassPolicy.kindOf(instruction, roadName)
            if (bk == NationalBypassPolicy.KIND_BYPASS || bk == NationalBypassPolicy.KIND_SIDE) {
                if (distM > advanceRangeM) return null
                if (!spoken.add("bypass:" + bk)) return null
                return NationalBypassPolicy.advanceText(bk, "", distM)
            }
            return null
        }
        if (kind == StructureKind.UNDERPASS) return null
        lastKind = kind
        if (distM > advanceRangeM) return null
        if (!spoken.add(kind.key)) return null
        val name = StructureAdvancePolicy.nameOf(kind, instruction, facilityName, roadName)
        return StructureAdvancePolicy.advanceText(kind, name, distM)
    }
}
