package com.rokid.hud.phone

import java.util.Locale

/**
 * v5.6: **연동 모드 분기 박스 정책** — 순정 내비 알림(연동 모드)에서 교차로·고속도로/IC/JC 분기 직전
 * 안경 가운데 영역에 띄울 **작은 `#00FF66` 모식도 카드**를 만들지 정하는 순수 Kotlin 규칙.
 *
 * 티맵·네이버내비·카카오내비가 교차로·고속도로 진입 때 작게 띄우는 상세 안내처럼,
 * `Balni 내비` 의 기존 2.5D 분기 그림·[V53HighwayGuidancePolicy] 문구 감각을 이어받아
 * 아래 두 종류의 박스만 띄운다. **평소 직진·범위 밖은 완전히 숨긴다(가운데 60% 시야 확보 100%).**
 *
 *  1. **교차로 분기 박스** — 좌회전·우회전·유턴이 **300m 이내**:
 *     도로 방향 꺾임 모식도 + 교차로명(`만수사거리`) + 보조 차선 4칸(`우회전 3·4차선 (보조 참고)`).
 *  2. **고속도로/IC 분기 박스** — 고속도로 진입·IC/JC 분기·요금소가 **1km 이내**:
 *     본선/진출입로 2.5D 모식도 + `경인고속도로 진입` / `서인천IC · 서울 방면` + 권장 차선 방향.
 *
 * 트리거는 순정 알림 문구(`고속도로 진입`, `IC`, `JC`, `분기`, `출구`, `좌회전`, `우회전`, `유턴`,
 * `요금소`)와 앱 공통 maneuver 키에서 자동으로 잡고, 기존 카카오 보조 차선 정보([MirrorLaneHintResult])를
 * 결합한다. 안드로이드에 의존하지 않는다(JVM 단위 테스트 대상).
 */
data class MirrorJunctionBox(
    /** `junction`(교차로) | `highway`(고속도로·IC/JC·요금소) */
    val kind: String,
    /** 모식도 종류 — `left`|`right`|`uturn`|`highway_enter`|`ic_exit`|`jc`|`fork`|`toll` */
    val variant: String,
    /** 제목 — 예: `만수사거리` / `경인고속도로 진입` / `서인천IC 진출` */
    val title: String,
    /** 보조 줄 — 예: `우회전` / `서인천IC · 서울 방면` */
    val subtitle: String,
    /** 차선 안내 문구 — 예: `우회전 3·4차선 (보조 참고)` / `우측 차선으로 진출` */
    val laneHint: String,
    /** 보조 차선 4칸 코드 — 예: `S,S,R,R` (없으면 빈 문자열) */
    val laneCodes: String,
    /** 남은 거리(m) — 없으면 -1 */
    val distM: Int
)

object MirrorJunctionBoxPolicy {

    const val KIND_JUNCTION = "junction"
    const val KIND_HIGHWAY = "highway"

    /** 교차로 좌·우회전·유턴 박스 표시 범위(m). */
    const val TURN_RANGE_M = 300

    /** 고속도로 진입·IC/JC 분기·요금소 박스 표시 범위(m). */
    const val HIGHWAY_RANGE_M = 1000

    const val VARIANT_HIGHWAY_ENTER = "highway_enter"
    const val VARIANT_IC_EXIT = "ic_exit"
    const val VARIANT_JC = "jc"
    const val VARIANT_FORK = "fork"
    const val VARIANT_TOLL = "toll"

    /** 영문 IC/JC/TG 토큰 — 앞뒤가 영문자가 아닐 때만(예: `서인천IC`, `부천 JC`, `TG`). */
    private val IC_TOKEN = Regex("(?<![A-Za-z])(IC)(?![A-Za-z])", RegexOption.IGNORE_CASE)
    private val JC_TOKEN = Regex("(?<![A-Za-z])(JC)(?![A-Za-z])", RegexOption.IGNORE_CASE)
    private val TG_TOKEN = Regex("(?<![A-Za-z])(TG)(?![A-Za-z])", RegexOption.IGNORE_CASE)

    private val HIGHWAY_NAME = Regex("([가-힣A-Za-z0-9]+고속도로)")
    private val IC_NAME = Regex("([가-힣A-Za-z0-9]+\\s?(?:IC|JC))", RegexOption.IGNORE_CASE)
    private val TOLL_NAME = Regex("([가-힣A-Za-z0-9]+\\s?(?:요금소|톨게이트|TG))", RegexOption.IGNORE_CASE)
    private val DIRECTION = Regex("([가-힣A-Za-z]+)\\s*방면")

    /** 고속도로·IC/JC·요금소 트리거 문구가 있는가. */
    fun hasHighwayTrigger(text: String?): Boolean {
        val s = text?.trim().orEmpty()
        if (s.isEmpty()) return false
        if (s.contains("고속도로 진입") || s.contains("고속도로진입") || s.contains("진입로")) return true
        if (s.contains("요금소") || s.contains("톨게이트") || s.contains("나들목")) return true
        if (s.contains("분기")) return true
        if (s.contains("출구") || s.contains("진출")) return true
        if (IC_TOKEN.containsMatchIn(s) || JC_TOKEN.containsMatchIn(s) || TG_TOKEN.containsMatchIn(s)) return true
        return false
    }

    /** 회전(좌회전·우회전·유턴) 트리거 — maneuver 키 또는 알림 문구. */
    fun hasTurnTrigger(maneuver: String?, text: String?): Boolean {
        if (MirrorNavPolicy.isTurnForLaneHint(maneuver)) return true
        val s = text.orEmpty()
        return s.contains("좌회전") || s.contains("우회전") || s.contains("유턴") || s.contains("U턴") || s.contains("u-turn")
    }

    /** 지금 알림이 어느 박스 종류인지 — `junction` | `highway` | `""`(없음). */
    fun kindOf(noti: MirrorNavState): String {
        val mode = noti.mode.ifBlank { "driving" }
        if (!mode.equals("driving", ignoreCase = true)) return ""
        val m = MirrorNavPolicy.normalizeManeuver(noti.maneuver)
        val text = noti.rawText
        // 고속도로·IC/JC·요금소가 우선 — `서인천IC 출구에서 우회전` 같은 문구는 고속도로 박스로 보여 준다.
        if (m == VARIANT_HIGHWAY_ENTER || m == VARIANT_IC_EXIT || m == VARIANT_FORK) return KIND_HIGHWAY
        if (hasHighwayTrigger(text) || hasHighwayTrigger(noti.roadName)) return KIND_HIGHWAY
        if (hasTurnTrigger(noti.maneuver, text)) return KIND_JUNCTION
        return ""
    }

    /** 박스 종류별 표시 범위(m). */
    fun rangeFor(kind: String): Int = if (kind == KIND_HIGHWAY) HIGHWAY_RANGE_M else TURN_RANGE_M

    /**
     * 지금 박스를 띄워야 하는가: 설정 ON + 종류 있음 + 거리 범위(교차로 0~300m · 고속도로/IC 0~1000m).
     * 직진·거리 없음(-1)·범위 밖·설정 OFF 는 false → 가운데 완전 비움.
     */
    fun shouldShow(enabled: Boolean, kind: String, distanceM: Int): Boolean {
        if (!enabled) return false
        if (kind != KIND_JUNCTION && kind != KIND_HIGHWAY) return false
        return distanceM in 0..rangeFor(kind)
    }

    /** 고속도로 박스 모식도 종류 — `highway_enter`|`ic_exit`|`jc`|`fork`|`toll`. */
    fun highwayVariant(noti: MirrorNavState): String {
        val m = MirrorNavPolicy.normalizeManeuver(noti.maneuver)
        val text = noti.rawText
        val road = noti.roadName
        val all = "$text $road"
        if (all.contains("요금소") || all.contains("톨게이트") || TG_TOKEN.containsMatchIn(all)) return VARIANT_TOLL
        if (m == VARIANT_HIGHWAY_ENTER || text.contains("고속도로 진입") || text.contains("고속도로진입") || text.contains("진입로")) {
            return VARIANT_HIGHWAY_ENTER
        }
        if (JC_TOKEN.containsMatchIn(all) || text.contains("분기점")) return VARIANT_JC
        if (m == VARIANT_IC_EXIT || text.contains("출구") || text.contains("진출") || text.contains("나들목") || IC_TOKEN.containsMatchIn(all)) {
            return VARIANT_IC_EXIT
        }
        return VARIANT_FORK
    }

    /** 교차로 박스 모식도 종류 — `left`|`right`|`uturn`. */
    fun junctionVariant(noti: MirrorNavState): String {
        val fam = MirrorNavPolicy.directionFamilyOf(noti.maneuver)
        if (fam.isNotEmpty()) return fam
        val s = noti.rawText
        return when {
            s.contains("유턴") || s.contains("U턴") -> "uturn"
            s.contains("좌회전") || s.contains("왼쪽") -> "left"
            s.contains("우회전") || s.contains("오른쪽") -> "right"
            else -> "straight"
        }
    }

    private fun highwayNameOf(noti: MirrorNavState): String {
        HIGHWAY_NAME.find(noti.rawText)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val road = noti.roadName.trim()
        return if (road.endsWith("고속도로")) road else ""
    }

    private fun icNameOf(noti: MirrorNavState): String {
        IC_NAME.find(noti.rawText)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val road = noti.roadName.trim()
        return if (road.endsWith("IC", true) || road.endsWith("JC", true)) road else ""
    }

    private fun tollNameOf(noti: MirrorNavState): String {
        TOLL_NAME.find(noti.rawText)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val road = noti.roadName.trim()
        return if (road.endsWith("요금소") || road.endsWith("톨게이트", true) || road.endsWith("TG", true)) road else ""
    }

    private fun directionOf(noti: MirrorNavState): String =
        DIRECTION.find(noti.rawText)?.let { "${it.groupValues[1].trim()} 방면" }.orEmpty()

    private fun highwayTitle(variant: String, highwayName: String, icName: String, tollName: String): String = when (variant) {
        VARIANT_HIGHWAY_ENTER -> (highwayName.ifBlank { "고속도로" }) + " 진입"
        VARIANT_IC_EXIT -> (icName.ifBlank { "IC" }) + " 진출"
        VARIANT_JC -> (icName.ifBlank { "JC" }) + " 분기"
        VARIANT_FORK -> if (icName.isNotBlank()) "$icName 분기" else "분기점"
        VARIANT_TOLL -> tollName.ifBlank { "요금소" }
        else -> (highwayName.ifBlank { "고속도로" }) + " 진입"
    }

    private fun highwaySubtitle(noti: MirrorNavState, variant: String, title: String): String {
        val icName = icNameOf(noti)
        val direction = directionOf(noti)
        val highwayName = highwayNameOf(noti)
        val parts = ArrayList<String>(4)
        if (icName.isNotBlank() && !title.contains(icName)) parts.add(icName)
        if (direction.isNotBlank()) parts.add(direction)
        if (highwayName.isNotBlank() && !title.contains(highwayName)) parts.add(highwayName)
        if (parts.isNotEmpty()) return parts.joinToString(" · ")
        val road = noti.roadName.trim()
        if (road.isNotBlank() && !title.contains(road)) return road
        return when (variant) {
            VARIANT_HIGHWAY_ENTER -> "진입 차선 유지"
            VARIANT_IC_EXIT -> "진출 준비"
            VARIANT_JC -> "분기 준비"
            VARIANT_FORK -> "분기 준비"
            VARIANT_TOLL -> "요금소 통과"
            else -> ""
        }
    }

    /** 고속도로 박스 권장 차선 — 방향(좌/우)을 정하고 4칸 코드와 문구를 만든다. */
    private fun highwayLane(noti: MirrorNavState, variant: String): Pair<String, String> {
        val m = MirrorNavPolicy.normalizeManeuver(noti.maneuver)
        val text = noti.rawText
        val leftTurn = m.contains("left") || text.contains("좌회전") || text.contains("왼쪽")
        val rightTurn = m.contains("right") || text.contains("우회전") || text.contains("오른쪽")
        return when (variant) {
            VARIANT_HIGHWAY_ENTER -> "S,S,S,R" to "우측 진입로 합류"
            VARIANT_IC_EXIT -> if (leftTurn && !rightTurn) "L,L,S,S" to "좌측 차선으로 진출"
                else "S,S,R,R" to "우측 차선으로 진출"
            VARIANT_JC, VARIANT_FORK -> if (leftTurn && !rightTurn) "L,L,S,S" to "좌측 차선으로 분기"
                else "S,S,R,R" to "우측 차선으로 분기"
            VARIANT_TOLL -> "S,S,S,S" to "요금소 차선 유지"
            else -> "S,S,R,R" to "우측 차선 유지"
        }
    }

    private fun maneuverLabel(variant: String): String = when (variant) {
        "left" -> "좌회전"
        "right" -> "우회전"
        "uturn" -> "유턴"
        else -> "직진"
    }

    /**
     * 연동 HUD 가운데 분기 박스 모델을 만든다. 표시하지 않을 조건이면 null.
     *
     * @param laneHint 카카오 보조 조회 결과(있으면) — 교차로 박스 보조 차선 4칸에 결합.
     * @param boxEnabled `연동 모드 분기 박스 ON/OFF`
     * @param laneHintEnabled `보조 차선 힌트 ON/OFF` — OFF 면 교차로 박스의 차선 4칸을 비운다.
     */
    fun build(
        noti: MirrorNavState,
        laneHint: MirrorLaneHintResult? = null,
        boxEnabled: Boolean = true,
        laneHintEnabled: Boolean = true
    ): MirrorJunctionBox? {
        val kind = kindOf(noti)
        if (!shouldShow(boxEnabled, kind, noti.distanceM)) return null
        if (kind == KIND_HIGHWAY) {
            val variant = highwayVariant(noti)
            val title = highwayTitle(variant, highwayNameOf(noti), icNameOf(noti), tollNameOf(noti))
            val subtitle = highwaySubtitle(noti, variant, title)
            val (codes, label) = highwayLane(noti, variant)
            return MirrorJunctionBox(
                kind = KIND_HIGHWAY,
                variant = variant,
                title = title,
                subtitle = subtitle,
                laneHint = label,
                laneCodes = codes,
                distM = noti.distanceM
            )
        }
        val variant = junctionVariant(noti)
        val title = noti.roadName.trim().ifBlank { "교차로" }
        val subtitle = maneuverLabel(variant)
        val dirManeuver = if (variant == "straight") noti.maneuver else variant
        var hint = ""
        var codes = ""
        if (laneHintEnabled) {
            if (laneHint != null && laneHint.label.isNotBlank()) {
                hint = laneHint.label
                codes = laneHint.codes.ifBlank {
                    MirrorNavPolicy.kakaoLaneHint(dirManeuver).codes
                }
            } else {
                val fb = MirrorNavPolicy.fallbackLaneHint(dirManeuver)
                hint = fb.label
                codes = fb.codes
            }
        }
        return MirrorJunctionBox(
            kind = KIND_JUNCTION,
            variant = variant,
            title = title,
            subtitle = subtitle,
            laneHint = hint,
            laneCodes = codes,
            distM = noti.distanceM
        )
    }
}
