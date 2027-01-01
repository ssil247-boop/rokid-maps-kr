package com.rokid.hud.phone

import kotlin.math.abs

/**
 * v2.28 **지하차도 vs 우측 옆길 안내**.
 *
 * 사용자 요청(2026-12-18): *"지하차도로 들어가는지 우측 옆길로 가는지 안내"*
 *
 * 지하차도 입구에서는 지하차도로 내려가는 길과 그 옆(측도) 일반도로가 나란히 갈라진다.
 * 지금까지 앱은 이 둘을 구분하지 않아 `직진`만 읽었고, HUD 에도 아무 표시가 없었다.
 *
 * 판별 근거(우선순위):
 *  1. **TMAP 공식 `turnType`** — 119 지하차도, 123 지하차도옆, 130 토끼굴 진입
 *     (SK open API `자동차 경로안내` turnType 코드표, 2026-12-18 확인)
 *  2. **TMAP `description`/`name` 안내문구** — `지하차도 진입`, `지하차도옆`, `옆길`, `측도`
 *  3. **TMAP LineString `facilityType`** — 4 지하도로(경로가 실제로 지하 구간을 달린다)
 *  4. **OSM 근접 정보**([RoadFeatureClient]) — 경로는 지상인데 바로 옆에 지하차도가 있으면 옆길
 *
 * 옆길의 좌/우는 지하차도 쪽 방위와 진행 방위의 차이로 정한다(오른쪽이면 `우측 옆길`).
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트에서 그대로 검증한다.
 */
enum class UnderpassState(val key: String) {
    /** 지하차도와 무관한 구간 */
    NONE(""),
    /** 경로가 지하차도로 들어간다 — `지하차도 진입` */
    ENTER("enter"),
    /** 경로는 지하차도 옆 일반도로(측도)로 간다 — `지하차도 우측 옆길` */
    SIDE("side"),
    /** 경로는 지하차도 옆 일반도로인데 지하차도가 왼쪽에 있다 — `지하차도 좌측 옆길` */
    SIDE_LEFT("side_left");

    val isActive: Boolean get() = this != NONE

    /** 경로가 지하차도를 벗어난 지상(옆길)으로 가는가. */
    val isSide: Boolean get() = this == SIDE || this == SIDE_LEFT

    companion object {
        fun fromKey(key: String?): UnderpassState = when (key?.trim()?.lowercase()) {
            ENTER.key -> ENTER
            SIDE.key -> SIDE
            SIDE_LEFT.key -> SIDE_LEFT
            else -> NONE
        }
    }
}

object UnderpassClassifier {

    // ── TMAP 공식 코드 ────────────────────────────────────────────────
    /** turnType 119 — 지하차도 */
    const val TMAP_TURN_UNDERPASS = 119
    /** turnType 120 — 고가도로 (지하차도와 같은 분기 구조지만 지상이다) */
    const val TMAP_TURN_OVERPASS = 120
    /** turnType 121 — 터널 */
    const val TMAP_TURN_TUNNEL = 121
    /** turnType 122 — 교량 */
    const val TMAP_TURN_BRIDGE = 122
    /** turnType 123 — 지하차도옆 (지하차도를 두고 옆길로 간다) */
    const val TMAP_TURN_UNDERPASS_SIDE = 123
    /** turnType 124 — 고가도로옆 */
    const val TMAP_TURN_OVERPASS_SIDE = 124
    /** turnType 130 — 토끼굴 진입(지하차도와 같은 지하 구조물) */
    const val TMAP_TURN_RABBIT_HOLE = 130

    /** LineString facilityType 4 — 지하도로 구간 */
    const val TMAP_FACILITY_UNDERPASS = 4
    /** LineString facilityType 2 — 터널 구간 */
    const val TMAP_FACILITY_TUNNEL = 2
    /** LineString facilityType 3 — 고가도로 구간 */
    const val TMAP_FACILITY_OVERPASS = 3
    /** LineString facilityType 13 — 토끼굴 */
    const val TMAP_FACILITY_RABBIT_HOLE = 13

    /** 지하차도로 보는 안내문구 조각 — `지하차도`, `지하도로`, `지하차도 진입`. */
    private val UNDERPASS_TOKENS = listOf("지하차도", "지하도로", "지하차도로", "토끼굴")

    /** 지하차도를 두고 옆길로 가는 표기 — `지하차도옆`, `지하차도 옆`, `옆길`, `측도`. */
    private val SIDE_TOKENS = listOf("옆", "측도", "옆길", "옆도로", "지하차도옆", "고가옆")

    /** 안내 대상이 아닌 표기 — 고가도로·터널은 지하차도 안내를 띄우지 않는다. */
    private val NOT_UNDERPASS_TOKENS = listOf("고가도로", "고가", "터널", "교량", "한강")

    /** v0.95 (#8): 문구에서 진입을 확정하는 단서 — 비-TMAP 경로에서 `지하차도`라는 낱말만으로 진입을 단정하지 않는다. */
    private val ENTER_TOKENS = listOf("진입", "지하차도로", "지하도로", "토끼굴")

    /**
     * TMAP `turnType` → 지하차도 상태.
     * 119(지하차도)·130(토끼굴 진입)은 진입, 123(지하차도옆)은 옆길이다.
     * 120·124·121·122(고가·터널·교량)는 지하차도가 아니므로 NONE.
     */
    fun fromTurnType(turnType: Int): UnderpassState = when (turnType) {
        TMAP_TURN_UNDERPASS, TMAP_TURN_RABBIT_HOLE -> UnderpassState.ENTER
        TMAP_TURN_UNDERPASS_SIDE -> UnderpassState.SIDE
        else -> UnderpassState.NONE
    }

    /**
     * TMAP LineString `facilityType`(숫자 또는 문자열) → 이 구간이 지하 구간인가.
     * 4 지하도로·13 토끼굴만 지하로 본다(2 터널은 산·강 아래라 지하차도 안내 대상이 아니다).
     */
    fun isUnderpassFacility(facilityType: String?): Boolean {
        val t = facilityType?.trim().orEmpty()
        if (t.isEmpty()) return false
        if (t == TMAP_FACILITY_UNDERPASS.toString() || t == TMAP_FACILITY_RABBIT_HOLE.toString()) return true
        if (UNDERPASS_TOKENS.any { t.contains(it) }) return true
        return false
    }

    /** 시설물 구분 키 — `underpass` | `tunnel` | `overpass` | `bridge` | "" (모름). */
    fun facilityKind(facilityType: String?): String {
        val t = facilityType?.trim().orEmpty()
        return when {
            t.isEmpty() -> ""
            isUnderpassFacility(t) -> "underpass"
            t == TMAP_FACILITY_TUNNEL.toString() || t.contains("터널") -> "tunnel"
            t == TMAP_FACILITY_OVERPASS.toString() || t.contains("고가") -> "overpass"
            t == "1" || t == "90" || t.contains("교량") -> "bridge"
            else -> ""
        }
    }

    /**
     * 안내문구·도로명으로 판정한다.
     * `지하차도옆`·`옆길`·`측도`가 있으면 옆길, 그 밖에 `지하차도`가 있으면 진입이다.
     * 고가도로·터널만 적힌 문구는 지하차도 안내를 띄우지 않는다.
     */
    fun fromText(text: String?): UnderpassState {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return UnderpassState.NONE
        val hasUnderpass = UNDERPASS_TOKENS.any { t.contains(it) }
        if (!hasUnderpass) return UnderpassState.NONE
        if (SIDE_TOKENS.any { t.contains(it) }) return UnderpassState.SIDE
        // `지하차도` 대신 고가·터널만 적힌 경우(예: `고가도로 옆`)는 대상이 아니다.
        if (NOT_UNDERPASS_TOKENS.any { t.contains(it) } && !t.contains("지하차도")) {
            return UnderpassState.NONE
        }
        // v0.95 (#8 V95-UNDERPASS-OSM-SIDE-ENTER-MISCLASS-01): 옆길 토큰이 없어도 `지하차도` 라는 말이 스쳤다고
        //   진입(ENTER)으로 단정하지 않는다. 진입 단서(진입·지하차도로…)가 있거나 안내문 맨 앞이 지하차도일 때만 진입.
        val lead = t.substringBefore('—').substringBefore('-').trim()
        if (ENTER_TOKENS.any { t.contains(it) } || lead.startsWith("지하차도")) {
            return UnderpassState.ENTER
        }
        return UnderpassState.NONE
    }

    /**
     * 스텝 하나의 지하차도 상태.
     *  turnType(공식) → 안내문구 → 시설물 구분(facilityType) 순으로 본다.
     */
    fun classifyStep(step: NavigationStep?): UnderpassState {
        if (step == null) return UnderpassState.NONE
        fromTurnType(step.turnType).let { if (it.isActive) return it }
        fromText(step.instruction).let { if (it.isActive) return it }
        fromText(step.roadName).let { if (it.isActive) return it }
        if (step.facilityKind == "underpass") return UnderpassState.ENTER
        return UnderpassState.NONE
    }

    /** 지하차도 이름 — 안내문구·도로명·시설물 이름에서 `지하차도`가 붙은 이름을 뽑는다. */
    fun underpassName(step: NavigationStep?): String {
        if (step == null) return ""
        val candidates = listOf(step.facilityName, step.roadName, step.instruction)
        for (c in candidates) {
            for (word in c.split(' ', '—', '-', ',', '(', ')')) {
                val w = word.trim()
                if (w.contains("지하차도") && w.length in 4..16) return w
            }
        }
        return ""
    }

    /**
     * 지하차도가 진행 방향의 어느 쪽에 있는지 — [travelDeg] 진행 방위, [targetDeg] 지하차도 쪽 방위.
     * 오른쪽(시계 방향, +)이면 [UnderpassState.SIDE], 왼쪽이면 [UnderpassState.SIDE_LEFT].
     */
    fun sideFromBearings(travelDeg: Double, targetDeg: Double): UnderpassState {
        var delta = (targetDeg - travelDeg) % 360.0
        if (delta > 180.0) delta -= 360.0
        if (delta <= -180.0) delta += 360.0
        if (abs(delta) < 1.0) return UnderpassState.SIDE
        return if (delta > 0.0) UnderpassState.SIDE else UnderpassState.SIDE_LEFT
    }

    /** HUD 배지 문구 — `지하차도 진입` · `지하차도 우측 옆길` · `지하차도 좌측 옆길`. */
    fun badgeText(state: UnderpassState, name: String = ""): String {
        val label = when {
            name.isNotBlank() && !name.contains("지하차도") -> "$name 지하차도"
            name.isNotBlank() -> name
            else -> "지하차도"
        }
        return when (state) {
            UnderpassState.NONE -> ""
            UnderpassState.ENTER -> "$label 진입"
            UnderpassState.SIDE -> "$label 우측 옆길"
            UnderpassState.SIDE_LEFT -> "$label 좌측 옆길"
        }
    }

    /** 사전 안내에 넣을 짧은 구절 — `지하차도 진입` · `지하차도 우측 옆길`. */
    fun phraseKo(state: UnderpassState): String = when (state) {
        UnderpassState.NONE -> ""
        UnderpassState.ENTER -> "지하차도 진입"
        UnderpassState.SIDE -> "지하차도 우측 옆길"
        UnderpassState.SIDE_LEFT -> "지하차도 좌측 옆길"
    }

    /**
     * 시점(회전 지점) 음성 — 사용자 지정 문구 그대로 짧게.
     * v0.89 (#5·#16 HWY-EXIT-AT-TURN-PHRASE-01): 옆길 좌/우를 시점 안내에서도 복원(HUD 배지와 동기)
     * + 방면 지명이 있으면 `잠시 후 {방면} 방면 …` 표준 어순으로 읽는다.
     */
    fun atTurnVoice(state: UnderpassState, direction: String = ""): String {
        val d = direction.trim()
        val lead = if (d.isEmpty()) "" else "잠시 후 $d 방면 "
        return when (state) {
            UnderpassState.NONE -> ""
            UnderpassState.ENTER -> "${lead}지하차도로 진입하세요."
            UnderpassState.SIDE -> "${lead}지하차도 우측 옆길입니다."
            UnderpassState.SIDE_LEFT -> "${lead}지하차도 좌측 옆길입니다."
        }
    }
}
