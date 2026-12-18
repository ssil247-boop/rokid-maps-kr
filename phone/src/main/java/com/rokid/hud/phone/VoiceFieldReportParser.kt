package com.rokid.hud.phone

import com.rokid.hud.shared.guide.LaneGuidePolicy

/**
 * v3.9: **안경테 1회 터치 → 음성 제보·보정** 해석기.
 *
 * 사용자 요청(2026-12-18):
 *  *"제보버튼은 안경테 1회 터치후 현지점 또는 위치 제한속도 몇키로로 수정 또는 고쳐줘 음성하면 수정되게해줘
 *   이동식카메라도 마찬가지 안경테 1회 터치후 이동식 카메라 있어 등 비슷한말하면 입력, 제한속도 얼마야도 입력
 *   ... 왜 4차선 마지막차선표시가 우회전만 있어 직좌표시로 변경해등
 *   그리고 여기 어린이보호구역 등 아냐등 음성시 반영하게 안경테 1터치 기능 추가수정해"*
 *
 * 인식된 문장(예: `"현 지점 제한속도 50킬로로 수정"`, `"이동식 카메라 있어"`, `"여기 어린이보호구역 아냐"`,
 * `"4차선 마지막 차선 직좌 표시로 변경해"`)을 [FieldReportCommand] 로 바꾼다.
 * 안드로이드에 의존하지 않는 순수 로직이라 JVM 단위 테스트로 검증한다.
 */
sealed class FieldReportCommand {
    /** 제한속도 수정·제보 — `"현 지점 제한속도 50킬로로 수정"` */
    data class SetSpeedLimit(val kmh: Int) : FieldReportCommand()
    /** 제한속도 질의 — `"제한속도 얼마야"`, `"여기 몇키로야"` */
    data object QuerySpeedLimit : FieldReportCommand()
    /** 이동식 단속 카메라 제보 — `"이동식 카메라 있어"` */
    data object ReportMobileCamera : FieldReportCommand()
    /** 어린이보호구역 등록([add]=true) / 해제([add]=false) */
    data class SetSchoolZone(val add: Boolean) : FieldReportCommand()
    /**
     * 차선 표시 보정 — [laneNumber] 1부터(첫 차선), -1 이면 마지막 차선.
     * [code] 는 [LaneGuidePolicy] 칸 코드(`S`·`L`·`R`·`U` 조합, 예: `SL` = 직좌).
     */
    data class CorrectLane(val laneNumber: Int, val code: String) : FieldReportCommand()
    /** 안내 취소 — 기존 1터치 음성 `"안내취소"` 호환 */
    data object CancelNavigation : FieldReportCommand()
    data class Unknown(val text: String) : FieldReportCommand()
}

object VoiceFieldReportParser {

    /** 인식 문장 → [FieldReportCommand]. */
    fun parse(raw: String): FieldReportCommand {
        val text = normalize(raw)
        if (text.isBlank()) return FieldReportCommand.Unknown(raw.trim())

        // 0) 기존 1터치 음성 호환 — 안내취소
        if (isCancel(text)) return FieldReportCommand.CancelNavigation

        // 1) 어린이보호구역 등록/해제
        if (isSchoolZoneMention(text)) {
            val negative = listOf("아냐", "아니", "아닌", "아님", "아닌데", "해제", "빼", "없어", "없음", "지워", "취소")
            val add = negative.none { text.contains(it) }
            return FieldReportCommand.SetSchoolZone(add)
        }

        // 2) 이동식 단속 카메라 제보
        if (isMobileCameraReport(text)) return FieldReportCommand.ReportMobileCamera

        // 3) 제한속도 질의 (수정보다 먼저 — "제한속도 얼마야"가 숫자 없이도 질의로)
        if (isSpeedQuery(text)) return FieldReportCommand.QuerySpeedLimit

        // 4) 제한속도 수정·제보
        if (isSpeedMention(text)) {
            val kmh = extractSpeedKmh(text)
            if (kmh != null && SpeedLimitOverrideStore.isValidKmh(kmh)) {
                return FieldReportCommand.SetSpeedLimit(kmh)
            }
            // 숫자가 없으면 질의로 본다("여기 제한속도" 같은 짧은 말)
            if (kmh == null) return FieldReportCommand.QuerySpeedLimit
        }

        // 5) 차선 표시 보정
        if (isLaneMention(text)) {
            val code = extractLaneCode(text)
            if (code.isNotBlank()) {
                val lane = extractLaneNumber(text)
                return FieldReportCommand.CorrectLane(lane, code)
            }
        }

        return FieldReportCommand.Unknown(raw.trim())
    }

    /** 공백·문장부호를 제거하고 소문자로 만든다. */
    fun normalize(raw: String): String {
        return raw.trim().lowercase()
            .replace(Regex("""[\s.,!?~'"“”‘’·:;\-]+"""), "")
    }

    private fun isCancel(t: String): Boolean =
        listOf("안내취소", "내비취소", "길안내종료", "내비종료", "경로취소", "안내종료", "내비게이션취소").any { t.contains(it) } ||
            t == "종료" || t == "취소"

    private fun isSchoolZoneMention(t: String): Boolean =
        listOf("어린이보호구역", "어린이보호", "보호구역", "스쿨존").any { t.contains(it) }

    private fun isMobileCameraReport(t: String): Boolean {
        val mobile = t.contains("이동식") || t.contains("이동카메라") || t.contains("이동단속")
        val camera = t.contains("카메라") || t.contains("단속") || t.contains("단속기")
        return mobile && camera
    }

    private fun isSpeedMention(t: String): Boolean =
        listOf("제한속도", "속도제한", "제한속", "속도를", "속도는", "속도").any { t.contains(it) } ||
            t.contains("킬로") || t.contains("키로")

    private fun isSpeedQuery(t: String): Boolean {
        val question = listOf("얼마", "몇", "뭐", "뭔", "알려", "어때", "어떻", "확인").any { t.contains(it) }
        val speedWord = listOf("제한속도", "속도", "키로", "킬로", "km").any { t.contains(it) }
        return question && speedWord
    }

    /** 문장에서 제한속도(km/h)를 뽑는다 — 숫자(`50`) 또는 한국어 수(`오십`). */
    fun extractSpeedKmh(normalized: String): Int? {
        // 아라비아 숫자 우선 — 10~160 범위의 2~3자리
        Regex("""(\d{2,3})""").findAll(normalized).forEach { m ->
            val v = m.groupValues[1].toIntOrNull()
            if (v != null && SpeedLimitOverrideStore.isValidKmh(v)) return v
        }
        // 한국어 수 — "속도오십킬로", "제한속도육십으로", "삼십"
        val koTokens = Regex("""(?:제한속도|속도제한|속도|킬로|키로|으로|로|야|입니다|이야)*([영공일이삼사오육륙칠팔구십백]{2,6})""")
        for (m in koTokens.findAll(normalized)) {
            val token = m.groupValues[1]
            val v = parseKoreanNumber(token) ?: continue
            if (SpeedLimitOverrideStore.isValidKmh(v)) return v
        }
        return null
    }

    /** 한국어 수 읽기 — `"오십"`→50, `"백이십"`→120, `"삼십오"`→35. */
    fun parseKoreanNumber(token: String): Int? {
        if (token.isEmpty()) return null
        token.toIntOrNull()?.let { return it }
        val digits = mapOf(
            '영' to 0, '공' to 0, '일' to 1, '이' to 2, '삼' to 3, '사' to 4,
            '오' to 5, '육' to 6, '륙' to 6, '칠' to 7, '팔' to 8, '구' to 9
        )
        var total = 0
        var num = -1
        for (c in token) {
            when {
                digits.containsKey(c) -> num = digits[c]!!
                c == '십' -> {
                    total += (if (num < 0) 1 else num) * 10
                    num = -1
                }
                c == '백' -> {
                    total += (if (num < 0) 1 else num) * 100
                    num = -1
                }
                else -> return null
            }
        }
        if (num >= 0) total += num
        return if (total > 0) total else null
    }

    private fun isLaneMention(t: String): Boolean = t.contains("차선") || t.contains("차로")

    /** 차선 번호 — `"4차선"`→4, `"마지막차선"`→-1, `"첫차선"`→1, `"두번째차로"`→2. 없으면 -1(마지막). */
    fun extractLaneNumber(normalized: String): Int {
        Regex("""(\d{1,2})(?:차선|차로)""").find(normalized)?.let { m ->
            return m.groupValues[1].toIntOrNull() ?: -1
        }
        val ordinals = listOf(
            "첫번째" to 1, "첫째" to 1, "첫" to 1,
            "두번째" to 2, "둘째" to 2,
            "세번째" to 3, "셋째" to 3,
            "네번째" to 4, "넷째" to 4,
            "다섯번째" to 5, "다섯째" to 5
        )
        for ((w, n) in ordinals) {
            if (normalized.contains(w + "차선") || normalized.contains(w + "차로") || normalized.contains(w)) return n
        }
        // 한국어 수 + 차선 ("사차선")
        Regex("""([일이삼사오육칠팔구십]{1,2})(?:차선|차로)""").find(normalized)?.let { m ->
            parseKoreanNumber(m.groupValues[1])?.let { return it }
        }
        // 마지막·끝 차선
        return -1
    }

    /** 방향 말 → [LaneGuidePolicy] 칸 코드(`S`·`L`·`R`·`U` 조합, 순서 S→L→R→U). */
    fun extractLaneCode(normalized: String): String {
        var s = false; var l = false; var r = false; var u = false
        if (normalized.contains("직좌")) { s = true; l = true }
        if (normalized.contains("직우")) { s = true; r = true }
        if (normalized.contains("직진") || normalized.contains("직선")) s = true
        if (normalized.contains("좌회전") || normalized.contains("좌회") || normalized.contains("좌측")) l = true
        if (normalized.contains("우회전") || normalized.contains("우회") || normalized.contains("우측")) r = true
        if (normalized.contains("유턴") || normalized.contains("유턴")) u = true
        val sb = StringBuilder()
        if (s) sb.append(LaneGuidePolicy.CODE_STRAIGHT)
        if (l) sb.append(LaneGuidePolicy.CODE_LEFT)
        if (r) sb.append(LaneGuidePolicy.CODE_RIGHT)
        if (u) sb.append(LaneGuidePolicy.CODE_UTURN)
        return sb.toString()
    }
}
