package com.rokid.hud.phone

import kotlin.math.floor
import kotlin.math.roundToInt
import com.rokid.hud.shared.guide.WalkEventPolicy

/**
 * v2.21: 도보 음성 안내 문장 규칙 — 안드로이드에 의존하지 않는 순수 계산이라 단위 테스트로 검증한다.
 *
 * 사용자 요청(2026-12-17): *"도보일 때 음성 안내 추가해줘. 직진 몇미터, 우회전 이런거"*
 *
 * 기존 v2.20까지 도보 음성은 **스텝이 바뀌는 순간에만** `안내문장, 스텝길이`를 읽었다. 스텝의 maneuver 는
 * 그 스텝이 **시작되는** 지점의 회전이라, 걷는 동안 들리는 말은 이미 지나온 회전이었고 "직진 80미터 후 우회전"
 * 같은 **앞으로 갈 회전 안내**가 없었다.
 *
 * v2.21 부터는 **다음 회전까지 남은 거리**를 기준으로 세 지점에서 말한다.
 *  - 120m 안: `직진 80미터 후 우회전입니다`
 *  - 50m 안 : `30미터 앞 좌회전입니다`
 *  - 18m 안 : `지금 우회전하세요`
 * 그리고 곧은 길에서는 100m 단위로 `직진 200미터 더 가세요`를 한 번씩 읽는다.
 *
 * 같은 스텝 안에서 같은 안내를 두 번 말하지 않도록 [WalkVoiceAnnouncer] 가 단계별로 한 번만 내보낸다.
 */
object WalkVoiceRules {

    /** "직진 OO미터 후 회전"을 미리 알려 주는 거리(m) */
    const val FAR_M = 120.0
    /** "OO미터 앞 회전입니다"로 짧게 알려 주는 거리(m) — v3.6 부터는 한 회전당 최대 2회(미리+지금)만 말한다. */
    const val MID_M = 50.0
    /** "지금 회전하세요" — 도보 스텝 전진 반경(15m)보다 조금 넓게 잡아 회전 직전에 반드시 들리게 한다. */
    const val NOW_M = 18.0
    /** 곧은 길 거리 안내를 다시 읽는 간격(m) — v3.6 부터는 쓰지 않는다(스텝당 최대 2회). */
    const val STRAIGHT_BUCKET_M = 100.0
    /** 곧은 길이라도 이보다 짧으면 거리 안내를 하지 않는다(짧은 스텝마다 말하면 시끄럽다). */
    const val STRAIGHT_MIN_ANNOUNCE_M = 60.0
    /** v3.6: 곧은 길의 두 번째(가까운) 안내를 읽는 거리(m) — 이 안에 들어오면 한 번 더 읽고 끝낸다. */
    const val STRAIGHT_NEAR_M = 100.0
    /** 회전이 시야에 들어오기 전(120m 밖)엦은 + 여유분 — 경계에서 "직진 120미터"와 "110미터 후 회전"이 겹치지 않게. */
    const val STRAIGHT_MARGIN_M = 10.0
    /** 목적지 안내 거리(m) */
    const val ARRIVE_M = 40.0
    /** v0.76 (WALK-VOICE-01): 횡단보도 사전 예고 거리(m) — `30미터 앞 횡단보도입니다. 좌우를 확인하고 건너세요` */
    const val CROSSWALK_FAR_M = WalkEventPolicy.CROSSWALK_FAR_M
    /** v0.76 (WALK-VOICE-01): 횡단보도 직전 안내 거리(m) — `지금 횡단보도를 건너세요` */
    const val CROSSWALK_NOW_M = WalkEventPolicy.CROSSWALK_NOW_M

    /** v0.76 (WALK-VOICE-01): 이 스텝이 횡단보도 이벤트인지(문장·랜드마크·방향 표기). */
    fun isCrosswalk(instruction: String, landmark: String = "", maneuver: String = ""): Boolean =
        WalkEventPolicy.isCrosswalkStep(instruction, maneuver, landmark)

    /** v0.76: 횡단보도 사전 예고 — `30미터 앞 횡단보도입니다. 좌우를 확인하고 건너세요` (회전이 함께면 `건너서 우회전하세요`). */
    fun crosswalkFarText(distM: Double, maneuver: String = "", imperial: Boolean = false): String {
        val dist = distancePhrase(distM, imperial)
        val tail = if (isTurnManeuver(maneuver)) "건너서 ${turnWord(maneuver)}하세요" else "좌우를 확인하고 건너세요"
        return "${dist} 앞 횡단보도입니다. $tail"
    }

    /** v0.76: 횡단보도 직전 — `지금 횡단보도를 건너세요` (회전이 함께면 `건너서 우회전하세요`). */
    fun crosswalkNowText(maneuver: String = ""): String {
        val tail = if (isTurnManeuver(maneuver)) "건너서 ${turnWord(maneuver)}하세요" else "건너세요"
        return "지금 횡단보도를 $tail"
    }

    /**
     * v0.90 (#10 WALK-CROSSWALK-OVERPASS-SPLIT-01): 육교·지하보도·건널목·계단·경사로·엘리베이터 —
     * 횡단보도 문구(`횡단보도를 건너세요`)와 구분되는 도보 구조물 안내.
     */
    fun walkStructureFarText(kind: String, distM: Double, imperial: Boolean = false): String {
        val dist = distancePhrase(distM, imperial)
        val what = when (kind) {
            "overpass" -> "육교입니다. 육교로 건너세요"
            "underpass_walk" -> "지하보도입니다. 지하보도로 지나가세요"
            "rail_crossing" -> "건널목입니다. 좌우를 확인하고 건너세요"
            "stairs" -> "계단입니다"
            "stairs_ramp" -> "계단과 경사로입니다"
            "ramp" -> "경사로입니다"
            "elevator" -> "엘리베이터입니다"
            else -> ""
        }
        if (what.isEmpty()) return ""
        return "${dist} 앞 $what"
    }

    /** v0.90 (#10): 도보 구조물 직전 안내 — `지금 육교로 건너세요` 등. */
    fun walkStructureNowText(kind: String): String = when (kind) {
        "overpass" -> "지금 육교로 건너세요"
        "underpass_walk" -> "지금 지하보도로 지나가세요"
        "rail_crossing" -> "지금 건널목을 건너세요. 좌우를 확인하세요"
        "stairs" -> "지금 계단을 이용하세요"
        "stairs_ramp" -> "지금 계단과 경사로를 이용하세요"
        "ramp" -> "지금 경사로를 이용하세요"
        "elevator" -> "지금 엘리베이터를 이용하세요"
        else -> ""
    }

    /** 방향 표기(OSRM·TMAP·네이버·구글)를 한국어 회전 이름으로 바꾼다. */
    fun turnWord(maneuver: String): String {
        val m = normalize(maneuver)
        return when {
            m.isEmpty() -> "직진"
            m.contains("arrive") -> "목적지"
            m.contains("uturn") || m.contains("u turn") || m.contains("reverse") -> "유턴"
            m.contains("roundabout") || m.contains("rotary") -> "회전교차로"
            m.contains("sharp left") -> "급좌회전"
            m.contains("sharp right") -> "급우회전"
            m.contains("slight left") || m.contains("keep left") || m.contains("bear left") -> "왼쪽 방향"
            m.contains("slight right") || m.contains("keep right") || m.contains("bear right") -> "오른쪽 방향"
            m.contains("left") -> "좌회전"
            m.contains("right") -> "우회전"
            m.contains("fork") -> "갈림길"
            m.contains("ramp") -> "진입로"
            m.contains("depart") || m.contains("start") -> "출발"
            else -> "직진"
        }
    }

    /** 회전(좌·우·급·유턴·회전교차로·갈림길·진입로·대각선)인가 — 직진·출발·도착은 false. */
    fun isTurnManeuver(maneuver: String): Boolean {
        val m = normalize(maneuver)
        if (m.isEmpty()) return false
        if (isArriveManeuver(m)) return false
        val word = turnWord(m)
        return word != "직진" && word != "출발"
    }

    /** 도착 안내인가. */
    fun isArriveManeuver(maneuver: String): Boolean = normalize(maneuver).contains("arrive")

    /** 직진·출발(곧은 길) 안내인가. */
    fun isStraightManeuver(maneuver: String): Boolean = !isTurnManeuver(maneuver) && !isArriveManeuver(maneuver)

    /**
     * 말로 읽을 거리 — "80미터", "1.2킬로미터", "30미터", "12미터".
     * 걸으면서 듣기 좋게 100m 이상은 10m, 30m 이상은 5m, 그 아래는 1m 단위로 반올림한다.
     */
    fun distancePhrase(meters: Double, imperial: Boolean = false): String {
        if (!meters.isFinite()) return "" // v6.0 P5-03
        val d = meters.coerceAtLeast(0.0)
        if (imperial) {
            val miles = d / 1609.344
            if (miles >= 0.1) return String.format(java.util.Locale.US, "%.1f마일", miles)
            return "${(d * 3.28084).roundToInt()}피트"
        }
        // v6.0 L5-08: 반올림 후 값으로 분기 — 999.6m 가 "1000미터" 로 읽히지 않게
        val r10 = (d / 10.0).roundToInt() * 10
        return when {
            d >= 1000.0 || r10 >= 1000 -> String.format(java.util.Locale.US, "%.1f킬로미터", d / 1000.0)
            d >= 100.0 -> "${r10}미터"
            d >= 30.0 -> "${((d / 5.0).roundToInt() * 5)}미터"
            else -> "${d.roundToInt()}미터"
        }
    }

    /** 120m 안에서 미리 알려 주는 문장 — "직진 80미터 후 우회전입니다" (+ "스타벅스 앞에서"). */
    fun farText(maneuver: String, distM: Double, landmark: String = "", imperial: Boolean = false): String {
        val word = turnWord(maneuver)
        val dist = distancePhrase(distM, imperial)
        val place = landmark.trim()
        return if (place.isNotEmpty()) "직진 $dist 후 $place 앞에서 ${word}입니다"
        else "직진 $dist 후 ${word}입니다"
    }

    /** 50m 안에서 짧게 알려 주는 문장 — "30미터 앞 좌회전입니다". */
    fun nearText(maneuver: String, distM: Double, imperial: Boolean = false): String {
        val word = turnWord(maneuver)
        return "${distancePhrase(distM, imperial)} 앞 ${word}입니다"
    }

    /** 회전 직전 문장 — "지금 우회전하세요". */
    fun nowText(maneuver: String): String = "지금 ${turnWord(maneuver)}하세요"

    /** 곧은 길 거리 안내 — 처음 "직진 300미터 가세요", 이후 "직진 200미터 더 가세요". */
    fun straightText(distM: Double, imperial: Boolean = false, first: Boolean = true): String {
        val dist = distancePhrase(distM, imperial)
        return if (first) "직진 $dist 가세요" else "직진 $dist 더 가세요"
    }

    /** 목적지가 가까울 때 — "40미터 앞이 목적지입니다". */
    fun arriveText(distM: Double, imperial: Boolean = false): String =
        "${distancePhrase(distM, imperial)} 앞이 목적지입니다"

    /**
     * 도보 안내를 시작할 때 — "도보 안내를 시작합니다. 직진 80미터 후 우회전입니다".
     * 곧은 길이면 "도보 안내를 시작합니다. 직진 300미터 이동하세요".
     */
    fun legStartText(
        maneuver: String,
        distM: Double,
        landmark: String = "",
        imperial: Boolean = false,
        /** v0.76: 스텝 안내문 — 횡단보도 아이템이면 횡단보도 문장으로 시작한다 */
        instruction: String = ""
    ): String {
        val head = "도보 안내를 시작합니다."
        if (distM <= 0.0) return head
        if (isCrosswalk(instruction, landmark, maneuver)) {
            return if (distM <= CROSSWALK_FAR_M) "$head ${crosswalkFarText(distM, maneuver, imperial)}"
            else if (isTurnManeuver(maneuver)) "$head ${farText(maneuver, distM, landmark, imperial)}"
            else head
        }
        return when {
            isArriveManeuver(maneuver) -> "$head ${arriveText(distM, imperial)}"
            isTurnManeuver(maneuver) -> "$head ${farText(maneuver, distM, landmark, imperial)}"
            else -> "$head 직진 ${distancePhrase(distM, imperial)} 이동하세요"
        }
    }

    /** 방향 표기 정규화 — 소문자, '-'/'_'를 공백으로. */
    private fun normalize(maneuver: String): String =
        maneuver.trim().lowercase().replace('-', ' ').replace('_', ' ').replace(Regex("\\s+"), " ")
}

/**
 * 도보 음성 안내 상태 기계 — 같은 스텝 안에서 같은 단계의 안내를 두 번 말하지 않는다.
 *
 * 호출 순서:
 *  1. 경로가 시작되거나 스텝이 바뀌면 [onStep] 으로 알린다(새 스텝이면 안내 이력이 초기화된다).
 *  2. 위치가 갱신될 때마다 [announce] 에 **다음 회전까지 남은 거리**를 넣는다. 말할 문장이 있으면 돌려준다.
 */
class WalkVoiceAnnouncer {

    /** 지금 안내 중인 스텝 번호 — 바뀌면 단계별 발화 이력을 지운다. */
    private var stepIndex: Int = -1
    private val spoken = HashSet<String>()
    private var straightCount = 0
    /** 마지막으로 "직진 OO미터"를 읽은 100m 구간과 숫자 — 같은 거리를 두 번 읽지 않는다. */
    private var lastStraightBucket = Int.MAX_VALUE
    private var lastStraightDigits = ""

    /** 경로가 새로 계산되거나 안내가 끝날 때 초기화한다. */
    fun reset() {
        stepIndex = -1
        spoken.clear()
        straightCount = 0
        lastStraightBucket = Int.MAX_VALUE
        lastStraightDigits = ""
    }

    /** 스텝이 바뀌었음을 알린다 — 새 스텝이면 발화 이력을 지운다. */
    fun onStep(index: Int) {
        if (index != stepIndex) {
            stepIndex = index
            spoken.clear()
            straightCount = 0
            lastStraightBucket = Int.MAX_VALUE
            lastStraightDigits = ""
        }
    }

    /**
     * 도보 안내를 시작할 때 이미 같은 거리를 읽었음을 알린다 —
     * "도보 안내를 시작합니다. 직진 200미터 후 우회전입니다" 바로 뒤에 "직진 200미터 가세요"나
     * "직진 200미터 후 우회전입니다"가 또 붙지 않도록.
     */
    fun primeLegStart(maneuver: String, distM: Double, imperial: Boolean = false, index: Int = 0, instruction: String = "") {
        if (distM.isNaN() || distM < 0.0) return
        // 시작 안내는 그 스텝(기본 0번)에서 나온 것이다 — 첫 announce 가 이력을 지우지 않도록 맞춰 둔다.
        stepIndex = index
        // v0.76: 횡단보도 시작 안내가 이미 읽은 단계도 표시한다.
        if (WalkVoiceRules.isCrosswalk(instruction, "", maneuver)) {
            if (distM <= WalkVoiceRules.CROSSWALK_FAR_M) spoken.add("cross_far")
            if (distM <= WalkVoiceRules.CROSSWALK_NOW_M) { spoken.add("cross_now"); spoken.add("cross_far") }
            if (distM <= WalkVoiceRules.CROSSWALK_FAR_M && WalkVoiceRules.isTurnManeuver(maneuver)) spoken.add("far")
            if (distM <= WalkVoiceRules.CROSSWALK_NOW_M) spoken.add("now")
            return
        }
        // 회전이 이미 120m 안이라면 시작 안내가 그 회전을 미리 말했다(18m 안이면 지금 안내도 지난 것으로 본다).
        if (WalkVoiceRules.isTurnManeuver(maneuver)) {
            if (distM <= WalkVoiceRules.FAR_M) spoken.add("far")
            if (distM <= WalkVoiceRules.NOW_M) spoken.add("now")
            return
        }
        if (distM < WalkVoiceRules.STRAIGHT_MIN_ANNOUNCE_M) return
        // v3.6: 시작 안내가 직진 거리 안내를 이미 말했다 — 같은 단계를 다시 읽지 않는다(스텝당 최대 2회).
        if (distM > WalkVoiceRules.STRAIGHT_NEAR_M) spoken.add("straight_far") else spoken.add("straight_near")
    }

    private fun digitsOf(text: String): String = text.filter { it.isDigit() }

    /** 지금까지 이 스텝에서 읽은 단계 키들(테스트·디버그용). */
    fun spokenKeys(): Set<String> = spoken.toSet()

    /**
     * 다음 회전까지 [distM] 남았을 때 말할 문장. 없으면 null.
     *
     * @param index 스텝 번호(바뀌면 이력 초기화)
     * @param maneuver 다음 회전의 방향 표기
     * @param distM 다음 회전(또는 목적지)까지 남은 거리
     * @param landmark 다음 회전 지점의 대표 상점/건물(없으면 빈 문자열)
     * @param moving v3.4: 출발 직후 정지 상태에서는 false — 임박 회전(`지금 우회전하세요`) 등을 보류한다.
     */
    fun announce(
        index: Int,
        maneuver: String,
        distM: Double,
        landmark: String = "",
        imperial: Boolean = false,
        moving: Boolean = true,
        /** v0.76 (WALK-VOICE-01): 스텝 안내문 — 횡단보도를 감지해 횡단보도 음성 안내를 낸다 */
        instruction: String = "",
        /** v0.89 (#11): 자전거 속도 가변 밴드 — 회전 사전 안내 거리(m), 기본 도보 120m */
        farM: Double = WalkVoiceRules.FAR_M,
        /** v0.89 (#11): 회전 직전 안내 거리(m), 기본 도보 18m */
        nowM: Double = WalkVoiceRules.NOW_M
    ): String? {
        onStep(index)
        if (distM.isNaN() || distM < 0.0) return null
        // v3.4: 제자리에 있을 때는 단계를 소비하지 않고 아무 말도 하지 않는다(실제로 걷기 시작하면 읽는다).
        if (!moving) return null

        // 1) 목적지 — 40m 안에서 한 번만.
        if (WalkVoiceRules.isArriveManeuver(maneuver)) {
            if (distM > WalkVoiceRules.ARRIVE_M) return null
            return if (spoken.add("arrive")) WalkVoiceRules.arriveText(distM, imperial) else null
        }

        // 1-b) v0.76 (WALK-VOICE-01): 횡단보도 — 사전 예고(30m 안) 1회 + 직전(8m 안) 1회를 절대 삼키지 않는다.
        //     회전이 함께 있는 스텝이면 "건너서 우회전하세요" 로 합쳐 말하고, 회전 단계도 소진 처리한다.
        if (WalkEventPolicy.isCrosswalkStep(instruction, maneuver, landmark)) {
            val turn = WalkVoiceRules.isTurnManeuver(maneuver)
            if (distM <= WalkVoiceRules.CROSSWALK_NOW_M) {
                val first = spoken.add("cross_now")
                spoken.add("cross_far")
                if (turn) { spoken.add("now"); spoken.add("far") }
                return if (first) WalkVoiceRules.crosswalkNowText(maneuver) else null
            }
            if (distM <= WalkVoiceRules.CROSSWALK_FAR_M) {
                val first = spoken.add("cross_far")
                if (turn) spoken.add("far")
                return if (first) WalkVoiceRules.crosswalkFarText(distM, maneuver, imperial) else null
            }
            // 30m 밖 — 횡단보도 안내는 기다린다. 회전이 함께 있으면 회전 사전 안내(120m)만 진행한다.
            if (!turn) return null
        }

        // 1-c) v0.90 (#10): 육교·지하보도·건널목·계단·경사로·엘리베이터 — 횡단보도와 다른 문구로 안내한다.
        val structKind = WalkEventPolicy.walkStructureKind(instruction, landmark)
        if (structKind.isNotEmpty() && !WalkEventPolicy.isCrosswalkStep(instruction, maneuver, landmark)) {
            val turnS = WalkVoiceRules.isTurnManeuver(maneuver)
            if (distM <= WalkVoiceRules.CROSSWALK_NOW_M) {
                val first = spoken.add("struct_now")
                spoken.add("struct_far")
                if (turnS) { spoken.add("now"); spoken.add("far") }
                return if (first) WalkVoiceRules.walkStructureNowText(structKind) else null
            }
            if (distM <= WalkVoiceRules.CROSSWALK_FAR_M) {
                val first = spoken.add("struct_far")
                if (turnS) spoken.add("far")
                return if (first) WalkVoiceRules.walkStructureFarText(structKind, distM, imperial) else null
            }
            if (!turnS) return null
        }

        // 2) 회전 — v3.6: 한 회전당 **최대 2회**만. 미리(120m 안) 1회 + 지금(18m 안) 1회.
        //    중간(50m) 안내와 곧은 길 거리 반복 안내는 없앴다 — 한 지점에서 말이 너무 많았다.
        if (WalkVoiceRules.isTurnManeuver(maneuver)) {
            if (distM <= nowM) {
                val announce = spoken.add("now")
                spoken.add("far")
                return if (announce) WalkVoiceRules.nowText(maneuver) else null
            }
            if (distM <= farM) {
                return if (spoken.add("far")) WalkVoiceRules.farText(maneuver, distM, landmark, imperial) else null
            }
            // 회전이 120m 밖이면 조용히 기다린다 — 이 스텝에서는 더 말하지 않는다.
            return null
        }

        // 3) 곧은 길 — v3.6: 스텝당 **최대 2회**. 멀 때 1회("직진 OO미터 가세요") + 100m 안에서 1회("직진 OO미터 더 가세요").
        if (distM < WalkVoiceRules.STRAIGHT_MIN_ANNOUNCE_M) return null
        if (distM > WalkVoiceRules.STRAIGHT_NEAR_M) {
            return if (spoken.add("straight_far")) {
                straightCount++
                WalkVoiceRules.straightText(distM, imperial, first = true)
            } else null
        }
        if (!spoken.add("straight_near")) return null
        val first = !spoken.contains("straight_far")
        val text = WalkVoiceRules.straightText(distM, imperial, first = first)
        val digits = digitsOf(text)
        if (digits == lastStraightDigits) return null
        lastStraightDigits = digits
        straightCount++
        return text
    }
}
