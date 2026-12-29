package com.rokid.hud.shared.guide

/**
 * v0.76 (WALK-VOICE-01 · DEMO-EVENT-01): **도보 횡단보도·방향 전환 이벤트 감지 + 전 모드 핵심 전환 이벤트 분류**.
 *
 * 발니님 요청(2026-12-25):
 *  - `"도보시 횡단보도 건너는 경우 / 음성안내 / 방향 전환시 음성안내등 방향전환시 안내할것"`
 *  - `"모의주행시 방향전환 도보시 예컨데 횡단보도건너는것, 방향회전하는것 중심으로 안내 - 차량,자전거,대중교통 모두 적용"`
 *
 * 도보 경로 응답(OSM/TMAP 보행자·OSRM foot)의 스텝 문장에는 횡단보도가 `횡단보도 건너기`·`crosswalk`·`건너다`·
 * `육교`·`지하보도` 같은 말로 온다. 순수 텍스트 판정만 하며 없는 횡단보도를 지어내지 않는다.
 */
object WalkEventPolicy {

    /** 횡단보도 사전 예고 거리(m) — "30미터 앞 횡단보도입니다. 좌우를 확인하세요" */
    const val CROSSWALK_FAR_M = 30.0
    /** 횡단보도 직전 안내 거리(m) — "지금 횡단보도를 건너세요" */
    const val CROSSWALK_NOW_M = 8.0

    /**
     * v0.90 (#10 WALK-CROSSWALK-OVERPASS-SPLIT-01): 횡단보도 토큰에서 육교·지하보도·건널목을 분리했다.
     * 예전에는 `육교`·`지하보도`·`건널목` 도 "횡단보도" 로 묶여 `횡단보도 건너세요` 로 잘못 안내됐다.
     */
    private val CROSSWALK_WORDS = listOf("횡단보도", "횡단", "crosswalk", "zebra", "건너", "건넌")
    /** 도보 구조물 — 육교(overpass) / 지하보도(underpass) / 철길 건널목(rail crossing) */
    private val OVERPASS_WORDS = listOf("육교")
    private val UNDERPASS_WALK_WORDS = listOf("지하보도", "지하도")
    private val RAIL_CROSSING_WORDS = listOf("건널목")
    /** 도보 계단·경사로·엘리베이터 토큰 (TMAP 127~129·218) */
    private val STAIRS_WORDS = listOf("계단")
    private val RAMP_WORDS = listOf("경사로")
    private val ELEVATOR_WORDS = listOf("엘리베이터", "엘리베타")

    /** 문장·랜드마크·방향 표기에 횡단보도가 들어 있는지(육교·지하보도·건널목은 제외). */
    fun isCrosswalkText(text: String?): Boolean {
        val t = text?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return false
        if (walkStructureKind(t) in setOf("overpass", "underpass_walk", "rail_crossing")) return false
        return CROSSWALK_WORDS.any { t.contains(it) }
    }

    /** 도보 스텝이 횡단보도 이벤트인지 — 안내문·랜드마크·방향 표기(`crosswalk`)를 함께 본다. */
    fun isCrosswalkStep(instruction: String?, maneuver: String? = "", landmark: String? = ""): Boolean {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.contains("crosswalk")) return true
        return isCrosswalkText(instruction) || isCrosswalkText(landmark)
    }

    /**
     * v0.90 (#10): 도보 안내문·랜드마크의 **구조물 종류** 키.
     * `overpass`(육교) · `underpass_walk`(지하보도) · `rail_crossing`(건널목) ·
     * `stairs`(계단) · `stairs_ramp`(계단·경사로) · `ramp`(경사로) · `elevator`(엘리베이터) · ""(없음).
     * TMAP 보행자 turnType 125 육교 · 126 지하보도 · 127 계단 · 128 경사로 · 129 계단·경사로 · 218 엘리베이터.
     */
    fun walkStructureKind(instruction: String?, landmark: String? = null): String {
        val t = ((instruction.orEmpty()) + " " + (landmark.orEmpty())).trim().lowercase()
        if (t.isEmpty()) return ""
        if (OVERPASS_WORDS.any { t.contains(it) }) return "overpass"
        if (UNDERPASS_WALK_WORDS.any { t.contains(it) }) return "underpass_walk"
        if (RAIL_CROSSING_WORDS.any { t.contains(it) }) return "rail_crossing"
        val stairs = STAIRS_WORDS.any { t.contains(it) }
        val ramp = RAMP_WORDS.any { t.contains(it) }
        if (ELEVATOR_WORDS.any { t.contains(it) }) return "elevator"
        if (stairs && ramp) return "stairs_ramp"
        if (stairs) return "stairs"
        if (ramp) return "ramp"
        return ""
    }

    /** 도보 구조물 안내 문구 — 없으면 빈 문자열(지어내지 않는다). */
    fun walkStructureCue(instruction: String?, landmark: String? = null): String = when (walkStructureKind(instruction, landmark)) {
        "overpass" -> "육교로 건너세요"
        "underpass_walk" -> "지하보도로 지나가세요"
        "rail_crossing" -> "건널목 건너세요"
        "stairs" -> "계단 이용"
        "stairs_ramp" -> "계단·경사로 이용"
        "ramp" -> "경사로 이용"
        "elevator" -> "엘리베이터 이용"
        else -> ""
    }

    /** 방향 전환(좌회전·우회전·유턴·대각선·회전교차로·갈림길 등) 표기인지. 직진·출발·도착은 false. */
    fun isDirectionChange(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase()?.replace('-', ' ')?.replace('_', ' ') ?: return false
        if (m.isEmpty()) return false
        if (m.contains("arrive") || m.contains("straight") || m.contains("depart") || m.contains("continue")) return false
        return m.contains("left") || m.contains("right") || m.contains("uturn") || m.contains("u turn") ||
            m.contains("sharp") || m.contains("slight") || m.contains("keep") || m.contains("bear") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("fork") || m.contains("ramp") ||
            m.contains("merge") || m.contains("exit")
    }

    /** 자전거도로·자전거길로 전환하는 구간인지(자전거 모의주행 이벤트). */
    fun isBicyclePathTransition(instruction: String?): Boolean {
        val t = instruction?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return false
        return t.contains("자전거도로") || t.contains("자전거길") || t.contains("자전거 도로") ||
            t.contains("자전거 전용") || t.contains("bicycle")
    }

    /** 이벤트 종류 키: `crosswalk` | `turn` | `bicycle_path` | `board` | `alight` | `transfer` | `walk` | `""`. */
    fun eventKind(
        mode: String,
        instruction: String?,
        maneuver: String? = "",
        landmark: String? = "",
        transitType: String? = "",
        riding: Boolean = false,
        transitLine: String? = ""
    ): String {
        val m = mode.trim().lowercase()
        val instr = instruction?.trim().orEmpty()
        val tt = transitType?.trim()?.lowercase().orEmpty()
        val transitRide = riding || (tt.isNotEmpty() && tt != "walk" && tt != "walking")
        if (m == "transit" || transitRide) {
            if (transitRide) {
                if (instr.contains("하차") || instr.contains("내리")) return "alight"
                return "board"
            }
            if (instr.contains("환승")) return "transfer"
            if (instr.contains("도보") || instr.contains("걸어") || tt == "walk" || tt == "walking") return "walk"
            if (instr.contains("승차") || instr.contains("탑승")) return "board"
            if (isCrosswalkStep(instr, maneuver, landmark)) return "crosswalk"
            if (isDirectionChange(maneuver)) return "turn"
            return ""
        }
        if (isCrosswalkStep(instr, maneuver, landmark)) return "crosswalk"
        if (m == "bicycle" && isBicyclePathTransition(instr)) return "bicycle_path"
        if (isDirectionChange(maneuver)) return "turn"
        // 차량: 진입·이탈·합류·IC/JC·교차로 같은 전환 이벤트 문장
        if (m == "driving") {
            val event = listOf("진입", "진출", "출구", "합류", "IC", "JC", "톨게이트", "회전교차로", "고속도로")
            if (event.any { instr.contains(it) }) return "turn"
        }
        if (m == "bicycle" && instr.contains("자전거")) return "bicycle_path"
        return ""
    }

    /**
     * 모의주행·안내에서 **핵심 전환 이벤트**로 음성·화면을 우선 안내할지.
     * 직진 구간의 지루한 반복 대신 횡단보도·방향 전환·승하차·환승·자전거도로 전환을 중심으로 본다.
     */
    fun isKeyEvent(
        mode: String,
        instruction: String?,
        maneuver: String? = "",
        landmark: String? = "",
        transitType: String? = "",
        riding: Boolean = false
    ): Boolean = eventKind(mode, instruction, maneuver, landmark, transitType, riding).isNotEmpty()
}
