package com.rokid.hud.phone

import kotlin.math.min
import kotlin.math.roundToInt
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy

/**
 * v2.27 **방향전환 2단계 음성 안내** — 방향전환이 필요한 곳에서만, 딱 두 번.
 *
 * 사용자 요청(2026-12-18):
 *  - *"안내가 너무 많아. 방향전환 필요시만 - 방향전환 전, 시점안내"*
 *  - *"좌회전시 등 방향전환시 `좌회전입니다.`로 수정"*
 *
 * v2.24~v2.26 은 회전 하나에 다섯 번(`약 1.2킬로미터 앞` → `약 500미터 앞` → `300미터 앞` →
 * `100미터 앞` → `잠시 후`) 읽었고, `직진입니다` 같은 곧은 길 안내까지 읽어 시끄러웠다.
 *
 * v2.27 부터는
 *  1. **방향전환(좌·우회전·유턴·분기·합류·IC/JC 진출·회전교차로)이 있는 스텝에서만** 읽는다.
 *     직진·출발·도착 스텝은 읽지 않는다(출발 `길안내를 시작하겠습니다.`·도착 `목적지에 도착하였습니다.`는
 *     [GuidanceVoice] 가 따로 읽는다).
 *  2. 각 방향전환마다 **두 번만** 읽는다.
 *
 * | 단계 | 일반도로 | 고속도로 | 고속도로 분기(IC·JC) |
 * | --- | --- | --- | --- |
 * | 사전 안내 | 약 300m 전 `약 300미터 앞 좌회전입니다.` | 약 500m 전 | 약 1km 전 |
 * | 시점 안내 | 50m 안 `좌회전입니다.` | 150m 안 | 150m 안 |
 *
 * 안드로이드에 의존하지 않는 순수 규칙·상태라 JVM 단위 테스트에서 그대로 검증한다
 * (`StepVoiceTrackerTest`, `StepVoiceSimulationTest`).
 */
object StepVoiceRules {

    /** 사전 안내 단계 키 */
    const val STAGE_ADVANCE = "advance"
    /** 시점 안내 단계 키 */
    const val STAGE_AT_TURN = "at_turn"

    /** 음성 안내 단계 */
    enum class Stage(val key: String) {
        /** 방향전환 전 사전 안내 — `약 300미터 앞 좌회전입니다.` */
        ADVANCE(STAGE_ADVANCE),
        /** 방향전환 시점 안내 — `좌회전입니다.` */
        AT_TURN(STAGE_AT_TURN)
    }

    /**
     * 음성 안내가 필요한 방향전환인가.
     * 좌·우회전, 급·완만한 회전, 유턴, 회전교차로, 갈림길(fork), 진입로·진출로(ramp), 합류(merge), 출구(exit).
     * 직진·출발·도착·차선 유지(keep)는 false — 곧은 길에서는 아무 말도 하지 않는다.
     *
     * v2.28: 지하차도 진입·옆길([UnderpassState])은 TMAP `turnType` 이 직진(11)으로 와도
     * 반드시 안내해야 하므로 이때는 방향 표기와 무관하게 true 다.
     */
    fun isGuidanceTurn(maneuver: String, underpass: UnderpassState = UnderpassState.NONE): Boolean {
        if (underpass.isActive) return true
        val m = normalizeManeuver(maneuver)
        if (m.isEmpty()) return false
        if (m.contains("arrive") || m.contains("depart") || m.contains("start")) return false
        if (m.contains("continue")) return false
        if (m.contains("keep")) return false
        // v3.6: 명시적인 직진 스텝도 진입 시 `직진입니다.` 한 번 읽는다(계속 직진·차선 유지는 무음).
        if (m.contains("straight")) return true
        return m.contains("left") || m.contains("right") || m.contains("uturn") || m.contains("u turn") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("fork") || m.contains("ramp") ||
            m.contains("merge") || m.contains("exit")
    }

    /** v3.6: 안내 방향 표기 정규화 — 소문자, '-'/'_' 를 공백으로. */
    internal fun normalizeManeuver(maneuver: String): String =
        maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')

    /** v3.6: 명시적인 직진 스텝인지(계속 직진·차선 유지는 제외). */
    fun isStraightStep(maneuver: String): Boolean {
        val m = normalizeManeuver(maneuver)
        return m.contains("straight") && !m.contains("continue") && !m.contains("keep")
    }

    /** 고속도로 분기·진출(IC·JC·분기점·램프·갈림길)인지 — 사전 안내를 1km 로 넓힌다. */
    fun isHighwayFork(maneuver: String, instruction: String): Boolean {
        val m = maneuver.trim().lowercase()
        if (m.contains("fork") || m.contains("ramp") || m.contains("exit") || m.contains("merge")) return true
        val text = instruction.trim()
        return text.contains("IC") || text.contains("JC") || text.contains("TG") ||
            text.contains("분기") || text.contains("나들목") || text.contains("출구") ||
            text.contains("진출") || text.contains("진입")
    }

    /**
     * v0.99 (#9 `v0.99-HWY-EXIT-FIRST-AND-AREA-OVER-POI-01`): **고속도로 출구 문형**인가 —
     * 안내문에 `출구`·`나들목`·IC/JC 가 있거나 기동이 `exit` 일 때. 이때는 출구명+거리 먼저 → 방면 뒤 어순으로 읽는다.
     */
    fun isHighwayExitTurn(instruction: String, maneuver: String): Boolean {
        val m = normalizeManeuver(maneuver)
        if (m.contains("exit") || m.contains("ramp") || m.contains("fork")) return true
        val t = instruction.trim()
        return t.contains("출구") || t.contains("나들목") || t.contains("진출") || t.contains("분기")
    }

    /** v0.99 (#9): 안내문에서 고속도로 출구 이름을 뽑는다 — `부평IC 출구 우회전` → `부평IC`. 없으면 빈 문자열. */
    fun highwayExitName(instruction: String, maneuver: String = ""): String {
        val t = instruction.trim()
        // `○○IC 출구`·`○○IC`·`○○JC`·`○○TG`·`○○나들목`
        Regex("""([가-힣A-Za-z0-9]+\s?(?:IC|JC|JCT|TG|나들목))""").find(t)?.let { m ->
            val n = m.groupValues[1].replace(Regex("\\s+"), "")
            if (n.isNotBlank()) return n
        }
        // `○○ 출구` — IC 이름 없이 출구만 있는 경우
        Regex("""([가-힣A-Za-z0-9]{2,12})\s?출구""").find(t)?.let { m ->
            val n = m.groupValues[1].removeSuffix("고속도로").trim()
            if (n.isNotBlank() && n != "고속도로") return "$n 출구"
        }
        return ""
    }

    /**
     * 지금 남은 거리 [distM] 에서 읽어야 할 단계.
     * 해당 단계가 아니면 null(아무 말도 하지 않는다).
     *
     * @param roadClass 지금 구간의 도로 구분(고속도로면 500m/150m)
     * @param fork 고속도로 분기·진출인지
     * @param underpass 지하차도 진입·옆길 안내인지(v2.28 — 옆길은 100m 안에서 시점 안내)
     */
    fun stageFor(
        distM: Double,
        roadClass: RoadClass,
        fork: Boolean,
        underpass: UnderpassState = UnderpassState.NONE,
        /** v0.91 (#2 SPEED-ADAPTIVE-TURN-TIMING-01): 지금 속도(km/h) — 모르면 NaN(고정 기본거리) */
        speedKmh: Double = Double.NaN
    ): Stage? {
        if (distM.isNaN() || distM < 0.0) return null
        val bands = highwayDistances(roadClass, fork, underpass, speedKmh)
        return when {
            distM <= bands.atTurnM -> Stage.AT_TURN
            distM <= bands.advanceM -> Stage.ADVANCE
            else -> null
        }
    }

    /** 지하차도 입구에서 시점 안내를 읽는 거리(m) — 진입 직전에 놓치지 않게 일반도로(50m)보다 넓다. */
    const val UNDERPASS_AT_TURN_M = 100.0

    /**
     * 도로 구분·지하차도 여부에 따른 음성 안내 거리.
     * 지하차도 진입·옆길은 사전 300m · 시점 100m 다(입구가 갈라지기 전에 말해야 한다).
     */
    fun highwayDistances(
        roadClass: RoadClass,
        fork: Boolean,
        underpass: UnderpassState = UnderpassState.NONE,
        /** v0.91 (#2): 속도(km/h). 유효하면 TTC 탄력 임계, 모르면 기존 고정 거리. */
        speedKmh: Double = Double.NaN
    ): HighwayClassifier.VoiceDistances {
        val base = if (underpass.isActive) HighwayClassifier.VoiceDistances(HighwayClassifier.GENERAL_ADVANCE_M, UNDERPASS_AT_TURN_M)
        else HighwayClassifier.voiceDistances(roadClass, fork)
        // v0.91 (#2): 사전 = max(기본, 속도×13s) · 시점 = max(기본, 속도×5s) — 단일 정책 [TurnTimingPolicy]
        return HighwayClassifier.VoiceDistances(
            com.rokid.hud.shared.guide.TurnTimingPolicy.advanceRangeM(base.advanceM, speedKmh),
            com.rokid.hud.shared.guide.TurnTimingPolicy.atTurnRangeM(base.atTurnM, speedKmh)
        )
    }

    /** 사전 안내 거리 상한(m) — 이보다 멀면 조용히 기다린다. */
    fun advanceRangeM(
        roadClass: RoadClass,
        fork: Boolean,
        underpass: UnderpassState = UnderpassState.NONE,
        /** v0.92 (OPT-03): 속도(km/h) — 있으면 속도 밴드(예: 100km/h → 400m) */
        speedKmh: Double = Double.NaN
    ): Double = highwayDistances(roadClass, fork, underpass, speedKmh).advanceM

    /** 시점 안내 거리(m) */
    fun atTurnRangeM(roadClass: RoadClass, fork: Boolean, underpass: UnderpassState = UnderpassState.NONE): Double =
        highwayDistances(roadClass, fork, underpass).atTurnM

    /**
     * 방향전환 이름 — `좌회전`, `우회전`, `유턴`, `오른쪽 방향`, `갈림길`, `진입로`.
     * 갈림길·진입로·진출로는 안내문구의 구체 이름(`고속도로 출구`, `고속도로 진입`)을 우선한다.
     */
    fun turnPhrase(
        instruction: String,
        maneuver: String,
        underpass: UnderpassState = UnderpassState.NONE
    ): String {
        // v2.28: 지하차도 진입·옆길은 안내문구의 `직진` 대신 이 구절을 그대로 읽는다.
        if (underpass.isActive) return UnderpassClassifier.phraseKo(underpass)
        // v0.89 (#5 VOICE-GUIDANCE-STANDARD-PHRASING-01): 비보호 좌회전은 전용 문구로 읽는다
        if (instruction.contains("비보호")) return "비보호 좌회전"
        val (label, _) = splitInstruction(instruction, maneuver)
        val m = normalizeManeuver(maneuver)
        // v3.6: 좌·우회전(급·완만 포함)·유턴·직진은 간결한 네 가지 표현으로 통일한다.
        val canonical = when {
            m.contains("uturn") || m.contains("u turn") || m.contains("reverse") -> "유턴"
            m.contains("roundabout") || m.contains("rotary") -> "회전교차로"
            m.contains("left") -> "좌회전"
            m.contains("right") -> "우회전"
            m.contains("fork") -> "갈림길"
            m.contains("ramp") || m.contains("merge") || m.contains("exit") -> "진입로"
            m.contains("straight") || m.isEmpty() -> "직진"
            else -> WalkVoiceRules.turnWord(maneuver)
        }
        if (canonical == "갈림길" || canonical == "진입로") {
            if (label.isNotBlank() && label != canonical && label != "직진") return label
        }
        if (canonical == "회전교차로") {
            // v6.8 (C-04): 출구 번호(`2번째 출구`)가 있으면 함께 읽는다 — 회전교차로 2번째 출구
            val exit = com.rokid.hud.shared.guide.RoundaboutPolicy.exitLabel(instruction)
            if (exit.isNotBlank()) return "회전교차로 $exit"
            if (label.contains("회전교차로")) return label
        }
        return canonical
    }

    /** 안내문구를 `동작`, `지점명` 으로 나눈다 — TMAP·네이버는 `회전 — 지점명` 형태로 준다. */
    fun splitInstruction(instruction: String, maneuver: String): Pair<String, String> {
        val raw = instruction.trim()
        if (raw.isEmpty()) return Pair(WalkVoiceRules.turnWord(maneuver), "")
        val parts = raw.split("—", "-", "–")
        val label = parts.firstOrNull()?.trim().orEmpty()
        val place = parts.drop(1).joinToString(" ").trim()
        val spoken = if (label.isEmpty()) WalkVoiceRules.turnWord(maneuver) else label
        return Pair(spoken, place)
    }

    /** 도착 안내인지 — `목적지 도착` / `arrive`. */
    fun isArrival(instruction: String, maneuver: String): Boolean {
        val m = maneuver.trim().lowercase()
        if (m == "arrive" || m.contains("arrive")) return true
        val label = splitInstruction(instruction, maneuver).first
        return label.contains("목적지") || label.contains("도착")
    }

    /** 출발 스텝인지 — 출발할 때는 아무 말도 하지 않는다. */
    fun isDeparture(instruction: String, maneuver: String): Boolean {
        val m = maneuver.trim().lowercase()
        if (m == "depart" || m.contains("depart")) return true
        return splitInstruction(instruction, maneuver).first.startsWith("출발")
    }

    /**
     * 사전 안내 문장 — `약 300미터 앞 좌회전입니다.`
     *
     * 거리는 남은 거리를 100m 단위로 어림하되 사전 안내 상한(일반 300m·고속 500m·분기 1km)을 넘지 않는다.
     */
    fun advanceText(
        instruction: String,
        maneuver: String,
        distM: Double,
        roadClass: RoadClass,
        fork: Boolean = false,
        underpass: UnderpassState = UnderpassState.NONE,
        /** v0.89 (#5): 경로 API·랜드마크의 실제 방면 지명 — 있으면 동작보다 먼저 `○○ 방면` 으로 읽는다 */
        direction: String = "",
        /** v0.92 (OPT-03): 현재 속도(km/h) — 거리 문구 밴드를 속도에 맞춘다 */
        speedKmh: Double = Double.NaN,
        /** v0.92 (#2): 이어지는 기동 예고(`이어서 좌회전입니다`) — 있으면 문장 끝에 붙인다 */
        nextCue: String = ""
    ): String {
        val band = advanceRangeM(roadClass, fork, underpass, speedKmh)
        val shown = min(distM.coerceAtLeast(0.0), band)
        val head = "약 ${advanceDistancePhrase(shown)} 앞"
        val dir = direction.trim()
        val tail = if (nextCue.isNotBlank()) " $nextCue" else ""
        val out = when {
            // v0.89 (#5): 분기 후 합류 — 참고표 표준 문형
            isMergeFork(maneuver) -> "$head 양쪽으로 갈라진 후 다시 만나는 도로입니다.$tail"
            underpass.isActive ->
                if (dir.isNotEmpty()) "$head ${dir} 방면 ${underpassAdvanceSentence(underpass)}$tail"
                else "$head ${UnderpassClassifier.phraseKo(underpass)}입니다.$tail"
            // v0.99 (#9): 고속도로 출구 — 출구명 + 거리 먼저, 방면은 뒤에 자연스럽게
            //   예: `약 1.2킬로미터 앞 부평IC 출구입니다. 계양 방면으로 나가세요.`
            isHighwayExitTurn(instruction, maneuver) && dir.isNotEmpty() -> {
                val exitName = highwayExitName(instruction, maneuver)
                val sameName = exitName.replace(" ", "") == dir.replace(" ", "") ||
                    exitName.replace(" ", "") == dir.replace(" ", "") + "IC"
                when {
                    exitName.isEmpty() -> "$head 출구입니다. $dir 방면으로 나가세요.$tail"
                    sameName -> "$head $exitName 출구입니다.$tail"
                    else -> "$head $exitName 출구입니다. $dir 방면으로 나가세요.$tail"
                }
            }
            else -> {
                val phrase = turnPhrase(instruction, maneuver, underpass)
                if (dir.isNotEmpty()) "$head ${directionActionPhrase(dir, phrase)}입니다.$tail"
                else "$head ${phrase}입니다.$tail"
            }
        }
        // v0.97 (#2 `v0.97-DEDUP-BANGMYEON-TTS-01`): 최종 문장 안전 가드 — 연속 중복 방면 구절 축약
        return com.rokid.hud.shared.guide.VoicePhraseDedupPolicy.collapse(out)
    }

    /**
     * v0.89 (#5): 방면 + 동작 표준 어순 — `{방면}으로 좌회전` / `{방면} 지하차도로 진입` / `{방면} 고속도로 출구`.
     *
     * v0.97 (#2 `v0.97-DEDUP-BANGMYEON-TTS-01`): 발니님 실주행 제보 *"방면으로 방면으로 중복 음성안내 수정"* —
     *  1) `dir` 끝의 중복 조사(`방면으로|방면|방향으로|방향|쪽으로|쪽`)를 떼고,
     *  2) `phrase` 앞머리의 `방면으로 …` 절을 떼어 낸 뒤 결합하며,
     *  3) `phrase` 안에 이미 방면 구절이 들어 있으면 앞에 `방면` 절을 또 붙이지 않고,
     *  4) 마지막에 연속 중복 구절을 한 번 더 축약한다([VoicePhraseDedupPolicy.collapse]).
     */
    internal fun directionActionPhrase(dir: String, phrase: String): String {
        val rawPhrase = phrase.trim()
        val head = com.rokid.hud.shared.guide.VoicePhraseDedupPolicy.normalizeDirection(dir)
        val verb = if (rawPhrase.contains("진입") || rawPhrase.contains("옆길") || rawPhrase.contains("출구") ||
            rawPhrase.contains("입구") || rawPhrase.contains("회전교차로") || rawPhrase.contains("로터리")
        ) "방면" else "방면으로"
        var body = rawPhrase
        if (head.isNotEmpty() && com.rokid.hud.shared.guide.VoicePhraseDedupPolicy.hasParticle(body)) {
            val stripped = com.rokid.hud.shared.guide.VoicePhraseDedupPolicy.stripLeadingParticle(body)
            if (stripped.isNotEmpty() && stripped != body) {
                // `방면으로 좌회전` → `좌회전` : 앞의 중복 방면 절을 떼고 지명과 한 번만 결합
                body = stripped
            } else {
                // `청라 방면으로 좌회전` 처럼 phrase 안에 이미 방면 구절이 있다 — 그대로 쓴다
                return com.rokid.hud.shared.guide.VoicePhraseDedupPolicy.collapse(body)
            }
        }
        val combined = when {
            body.isEmpty() -> head.ifEmpty { rawPhrase }
            head.isEmpty() -> body
            else -> "$head $verb $body"
        }
        return com.rokid.hud.shared.guide.VoicePhraseDedupPolicy.collapse(combined)
    }

    /** v0.89 (#5): 지하차도 사전 문형 — `지하차도로 진입하세요` / `지하차도 우측 옆길입니다` (거리 말머리 뒤에 붙인다). */
    internal fun underpassAdvanceSentence(underpass: UnderpassState): String = when (underpass) {
        UnderpassState.ENTER -> "지하차도로 진입하세요."
        UnderpassState.SIDE -> "지하차도 우측 옆길입니다"
        UnderpassState.SIDE_LEFT -> "지하차도 좌측 옆길입니다"
        else -> ""
    }

    /**
     * v0.89 (#5): 음성 표준 문형의 `OO 방면` 지명 — 우선순위: ① 경로 API 안내문 지점명 → ② 검증된 랜드마크.
     * 지하차도·합류 표준 문형은 방면을 쓰지 않는다. 없으면 빈 문자열(추측 금지).
     */
    fun directionName(
        instruction: String,
        maneuver: String,
        landmark: String,
        underpass: UnderpassState = UnderpassState.NONE,
        /** v0.92 (#3): 행정명칭 현행화 좌표(모르면 NaN) */
        lat: Double = Double.NaN,
        lng: Double = Double.NaN,
        /** v0.96 (#1): 회전 뒤 진출 방위(도) — 역방향 랜드마크 탈락. 모르면 NaN. */
        outgoingBearingDeg: Double = Double.NaN,
        /** v0.96 (#1): 교차로 → 랜드마크 방위(도). 모르면 NaN. */
        landmarkBearingDeg: Double = Double.NaN,
        /** v0.96 (#4): 도로명·목적지 지명 — 도로명보다 목적지·신도시·랜드마크를 먼저 고른다 */
        roadName: String = "",
        destName: String = ""
    ): String {
        if (underpass.isActive) return ""
        val m = normalizeManeuver(maneuver)
        if (m.contains("merge") || m.contains("합류")) return ""
        // v0.96 (#1·#4): 표지판 상자·문형 표지판과 **같은 단일 선택 함수**(SSOT)로 음성 방면 지명을 고른다 —
        //   교차로 위치명(○○사거리)은 방면 후보에서 빠지고, 진출 방위 역방향 랜드마크는 탈락하며,
        //   랜드마크·신도시·API 지명·목적지 지명이 도로명보다 먼저다.
        val dir = TurnDirectionLabelPolicy.nameOnly(
            TurnDirectionLabelPolicy.chooseDirectionName(
                instruction = instruction,
                landmark = landmark,
                roadName = roadName.ifBlank { null },
                destName = destName.ifBlank { null },
                lat = lat,
                lng = lng,
                outgoingBearingDeg = outgoingBearingDeg,
                landmarkBearingDeg = landmarkBearingDeg,
                // v0.99 (#9): 고속도로 출구에서는 공식 지역 방면(`계양`)이 시설 POI(`계양경찰서`)보다 우선
                isHighwayExit = isHighwayExitTurn(instruction, maneuver)
            )
        )
        // v0.92 (#3): 좌표 가드 안에서 행정명칭 현행화(인천 서구청 → 서해구청 등)
        return com.rokid.hud.shared.guide.AdminRegionRenamePolicy.rename(dir, lat, lng).take(16)
    }

    /**
     * v0.92 (#2): 이어지는 기동 예고 문장 — `이어서 좌회전입니다`.
     * 간격이 [ConfusingForkPolicy.CHAIN_MAX_GAP_M] 안이고 다음 기동을 알 수 있을 때만 만든다(지어내지 않는다).
     */
    fun nextCueText(nextManeuver: String, nextInstruction: String = "", gapM: Double = Double.NaN): String {
        if (!com.rokid.hud.shared.guide.ConfusingForkPolicy.isChainGap(gapM)) return ""
        val w = com.rokid.hud.shared.guide.ConfusingForkPolicy.nextActionWord(nextManeuver, nextInstruction)
        if (w.isEmpty()) return ""
        return "이어서 ${w}입니다."
    }

    private fun isMergeFork(maneuver: String): Boolean {
        val m = normalizeManeuver(maneuver)
        return m.contains("merge") || m.contains("합류")
    }

    /**
     * 시점 안내 문장 — `좌회전입니다.` / `우회전입니다.` / `유턴입니다.` / `오른쪽 방향입니다.`
     * 사용자가 지정한 문구대로 거리 없이 동작만 읽는다.
     *
     * v2.28: 지하차도는 사용자 요청 문구 그대로 `지하차도로 진입하세요.` · `지하차도 옆길로 가세요.`
     */
    fun atTurnText(
        instruction: String,
        maneuver: String,
        underpass: UnderpassState = UnderpassState.NONE,
        /** v0.89 (#5): 실제 방면 지명 — 있으면 `잠시 후 {방면} 방면으로 좌회전입니다.` */
        direction: String = "",
        /** v0.92 (#2): 이어지는 기동 예고(`이어서 좌회전입니다`) — 있으면 문장 끝에 붙인다 */
        nextCue: String = ""
    ): String {
        val dir = direction.trim()
        val tail = if (nextCue.isNotBlank()) " $nextCue" else ""
        val out = when {
            isMergeFork(maneuver) -> "잠시 후 양쪽으로 갈라진 후 다시 만나는 도로입니다.$tail"
            underpass.isActive -> {
                val base = UnderpassClassifier.atTurnVoice(underpass, dir)
                if (tail.isEmpty()) base else base.trimEnd('.') + ".$tail"
            }
            // v0.99 (#9): 고속도로 출구 시점 안내 — 출구로 나가라는 말 먼저, 방면은 뒤에
            //   예: `부평IC 출구로 나가세요. 계양 방면입니다.`
            isHighwayExitTurn(instruction, maneuver) && dir.isNotEmpty() -> {
                val exitName = highwayExitName(instruction, maneuver)
                val sameName = exitName.replace(" ", "") == dir.replace(" ", "") ||
                    exitName.replace(" ", "") == dir.replace(" ", "") + "IC"
                when {
                    exitName.isEmpty() -> "출구로 나가세요. $dir 방면입니다.$tail"
                    sameName -> "$exitName 출구로 나가세요.$tail"
                    else -> "$exitName 출구로 나가세요. $dir 방면입니다.$tail"
                }
            }
            else -> {
                val phrase = turnPhrase(instruction, maneuver)
                if (dir.isNotEmpty()) "잠시 후 ${directionActionPhrase(dir, phrase)}입니다.$tail"
                // v3.6: `좌회전입니다.` `우회전입니다.` `직진입니다.` `유턴입니다.` — 거리·수식어 없이 동작만 깔끔하게.
                else "$phrase 입니다.$tail".replace(" 입니다", "입니다")
            }
        }
        // v0.97 (#2 `v0.97-DEDUP-BANGMYEON-TTS-01`): 최종 문장 안전 가드
        return com.rokid.hud.shared.guide.VoicePhraseDedupPolicy.collapse(out)
    }

    /** 사전 안내 거리 문구 — `300미터`, `500미터`, `1킬로미터`, `1.2킬로미터`. */
    fun advanceDistancePhrase(meters: Double): String {
        if (!meters.isFinite()) return "" // v6.0 P5-03
        val rounded = (meters / 100.0).roundToInt() * 100.0
        if (rounded >= 1000.0) {
            return if (rounded % 1000.0 == 0.0) {
                "${(rounded / 1000.0).roundToInt()}킬로미터"
            } else {
                String.format(java.util.Locale.US, "%.1f킬로미터", rounded / 1000.0)
            }
        }
        return "${rounded.roundToInt()}미터"
    }
}

/** 거리 문구 만들기 — 소수점·단위를 말로 읽기 좋게. */
internal object DistancePhrase {

    /** 약 100m 단위로 반올림한 어림 거리 — `약 1.2킬로미터`, `약 900미터`. */
    fun approx(meters: Double, imperial: Boolean = false): String {
        val d = meters.coerceAtLeast(0.0)
        if (imperial) {
            val miles = d / 1609.344
            if (miles >= 0.2) return String.format(java.util.Locale.US, "%.1f마일", miles)
            return "${((d * 3.28084 / 50.0).roundToInt() * 50)}피트"
        }
        val rounded = (d / 100.0).roundToInt() * 100.0
        if (rounded >= 1000.0) {
            return String.format(java.util.Locale.US, "%.1f킬로미터", rounded / 1000.0)
        }
        return "${rounded.roundToInt()}미터"
    }

    /** 고정 거리 — `300미터`, `0.2마일`. */
    fun fixed(meters: Double, imperial: Boolean = false): String {
        if (imperial) {
            val miles = meters / 1609.344
            return if (miles >= 0.1) String.format(java.util.Locale.US, "%.1f마일", miles)
            else "${(meters * 3.28084).roundToInt()}피트"
        }
        return "${meters.roundToInt()}미터"
    }
}

/**
 * v5.7: **재탐색 시 스텝 음성 이관 규칙** — 경로가 새로 계산돼 `stepVoice.reset()` 된 뒤에도
 * 직전에 말한 스텝과 **같은 (instruction, maneuver)** 스텝이 새 경로 첫머리에 있으면 그 발화 이력을 옮겨
 * 같은 회전 안내를 다시 읽지 않게 한다.
 */
object StepVoiceCarry {
    /** 새 경로 스텝 목록에서 직전에 말한 스텝과 같은 (instruction, maneuver) 스텝의 첫 인덱스 — 없으면 -1. */
    fun findSameStep(steps: List<NavigationStep>, instruction: String, maneuver: String): Int {
        if (instruction.isBlank()) return -1
        return steps.indexOfFirst { it.instruction == instruction && it.maneuver == maneuver }
    }

    /** 옮길 발화 이력이 있는지(비어 있으면 이관할 것 없음). */
    fun canCarry(spokenKeys: Set<String>): Boolean = spokenKeys.isNotEmpty()
}

/**
 * v2.27 방향전환 2단계 발화 상태 기계.
 *
 * - 스텝([announce] 의 `index`)이 바뀌면 발화 이력을 지운다 → 연속으로 같은 안내문구인 두 회전도 각각 안내된다.
 * - 같은 스텝에서는 [StepVoiceRules.Stage.ADVANCE]·[StepVoiceRules.Stage.AT_TURN] 각각 **한 번만** 말한다.
 * - 시점 안내를 읽으면 사전 안내는 이미 지난 것으로 표시해, GPS 흔들림으로 거리가 늘어나도 되돌아 읽지 않는다.
 * - 방향전환이 없는 스텝(직진)·출발·도착은 아무것도 돌려주지 않는다.
 * - 리라우팅·경로 재계산·안내 종료 때 [reset] 한다.
 */
class StepVoiceTracker {

    /** 지금 안내 중인 스텝 번호 — 바뀌면 발화 이력을 지운다. */
    private var stepIndex: Int = -1
    private val spoken = HashSet<String>()

    /** 마지막으로 만든 문장(디버그·테스트용). */
    var lastText: String = ""
        private set

    /** 지금까지 이 스텝에서 읽은 단계 키(테스트·디버그용). */
    fun spokenKeys(): Set<String> = spoken.toSet()

    /** 현재 기억하는 스텝 번호(테스트·디버그용). */
    fun currentStepIndex(): Int = stepIndex

    /**
     * v5.3: 다른 안내(고속도로 전용 안내 [HighwayGuideVoiceTracker])가 이 스텝의 단계를 대신 읽었을 때,
     * 같은 단계를 일반 회전 안내로 또 읽지 않게 발화 이력에 표시한다.
     */
    fun markSpoken(index: Int, vararg keys: String) {
        if (index != stepIndex) {
            stepIndex = index
            spoken.clear()
        }
        for (k in keys) spoken.add(k)
    }

    /** 경로가 새로 계산되거나 안내가 끝날 때 초기화한다. */
    fun reset() {
        stepIndex = -1
        spoken.clear()
        lastText = ""
    }

    /**
     * v0.89 (#5): 음성 표준 문형의 `OO 방면` 지명.
     * 우선순위: ① 경로 API 안내문의 지점명(`좌회전 — 만수사거리`) → ② 검증된 랜드마크. 없으면 빈 문자열(추측 금지).
     * 지하차도·합류 표준 문형은 방면을 쓰지 않는다.
     */
    internal fun spokenDirection(
        instruction: String,
        maneuver: String,
        landmark: String,
        underpass: UnderpassState,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN,
        outgoingBearingDeg: Double = Double.NaN,
        landmarkBearingDeg: Double = Double.NaN,
        roadName: String = "",
        destName: String = ""
    ): String =
        StepVoiceRules.directionName(
            instruction, maneuver, landmark, underpass, lat, lng,
            outgoingBearingDeg, landmarkBearingDeg, roadName, destName
        )

    /**
     * 다음 방향전환까지 [distM] 남았을 때 읽을 문장. 없으면 null.
     *
     * @param index 현재 안내 중인 회전(교차로) 번호 — 바뀌면 발화 이력이 초기화된다
     * @param instruction 방향전환 안내문구(예: `우회전 — 만수사거리`)
     * @param maneuver 방향 표기(예: `right`)
     * @param distM 방향전환 지점까지 남은 거리(m)
     * @param roadClass 지금 구간의 도로 구분 — 고속도로면 500m/150m 기준
     * @param atTurnAllowed v3.4: 실제로 이동 중일 때만 true — 출발 직후 정지 상태(내비만 켠 상태)에서는
     *   임박 회전(`좌회전입니다.`)을 보류한다. false 면 발화하지 않고 단계도 소비하지 않아, 이동을 시작하면 읽는다.
     */
    fun announce(
        index: Int,
        instruction: String,
        maneuver: String,
        distM: Double,
        roadClass: RoadClass = RoadClass.GENERAL,
        fork: Boolean = StepVoiceRules.isHighwayFork(maneuver, instruction),
        landmark: String = "",
        underpass: UnderpassState = UnderpassState.NONE,
        atTurnAllowed: Boolean = true,
        /** v0.91 (#2): 속도(km/h) — TTC 탄력 안내 시점 */
        speedKmh: Double = Double.NaN,
        /** v0.92 (#2): 이어지는 기동 예고(`이어서 좌회전입니다`) — 짧은 간격 연속 회전 */
        nextCue: String = "",
        /** v0.92 (#3): 행정명칭 현행화 좌표(모르면 NaN) */
        turnLat: Double = Double.NaN,
        turnLng: Double = Double.NaN,
        /** v0.96 (#1): 진출 방위·랜드마크 방위(도) — 역방향 랜드마크 탈락 */
        outgoingBearingDeg: Double = Double.NaN,
        landmarkBearingDeg: Double = Double.NaN,
        /** v0.96 (#4): 도로명·목적지 지명 — 도로명보다 목적지 지명 우선 */
        roadName: String = "",
        destName: String = ""
    ): String? {
        if (index != stepIndex) {
            stepIndex = index
            spoken.clear()
        }
        if (distM.isNaN() || distM < 0.0) return null
        if (StepVoiceRules.isDeparture(instruction, maneuver)) return null
        // 도착은 [GuidanceVoice] 가 읽는다("목적지에 도착하였습니다. 안내를 종료합니다.").
        if (StepVoiceRules.isArrival(instruction, maneuver)) return null
        // 방향전환이 없는 스텝(직진)은 아무 말도 하지 않는다 — 사용자 요청의 핵심.
        if (!StepVoiceRules.isGuidanceTurn(maneuver, underpass)) return null

        val stage = StepVoiceRules.stageFor(distM, roadClass, fork, underpass, speedKmh) ?: return null
        // v0.89 (#5): 방면 지명 — 안내문 지점명(경로 API) 우선, 없으면 랜드마크. 지어내지 않는다.
        val direction = spokenDirection(
            instruction, maneuver, landmark, underpass, turnLat, turnLng,
            outgoingBearingDeg, landmarkBearingDeg, roadName, destName
        )
        when (stage) {
            StepVoiceRules.Stage.AT_TURN -> {
                // v3.4: 출발 직후 정지 상태에서는 임박 회전 음성을 보류한다(단계 표시도 하지 않는다).
                if (!atTurnAllowed) return null
                if (!spoken.add(StepVoiceRules.STAGE_AT_TURN)) return null
                spoken.add(StepVoiceRules.STAGE_ADVANCE)
                val text = StepVoiceRules.atTurnText(instruction, maneuver, underpass, direction, nextCue)
                lastText = text
                return text
            }
            StepVoiceRules.Stage.ADVANCE -> {
                // v3.6: 단순 직진은 진입 시 `직진입니다.` 한 번만 — 사전 안내는 하지 않는다(최대 1회).
                if (StepVoiceRules.isStraightStep(maneuver) && !underpass.isActive) return null
                if (!spoken.add(StepVoiceRules.STAGE_ADVANCE)) return null
                val text = StepVoiceRules.advanceText(instruction, maneuver, distM, roadClass, fork, underpass, direction, speedKmh, nextCue)
                lastText = text
                return text
            }
        }
    }
}
