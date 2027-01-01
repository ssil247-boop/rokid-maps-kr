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
    /**
     * v0.80 (REMAINING-KM-DISPLAY-01): 목적지까지 남은 거리 질의 — `"남은 킬로수"` · `"남은 거리"` · `"얼마 남았어"`.
     * `feedback_1798249054618.json`(봉수대로): `"남은 킬로수 표시할 것"` 이 제한속도 질의로 오분류되던 것을 바로잡는다.
     */
    data object QueryRemainingDistance : FieldReportCommand()
    /** 이동식 단속 카메라 제보 — `"이동식 카메라 있어"` */
    data object ReportMobileCamera : FieldReportCommand()
    /** 어린이보호구역 등록([add]=true) / 해제([add]=false) */
    data class SetSchoolZone(val add: Boolean) : FieldReportCommand()
    /** v5.2 (#13): 노인보호구역 등록/해제 */
    data class SetElderlyZone(val add: Boolean) : FieldReportCommand()
    /**
     * 차선 표시 보정 — [laneNumber] 1부터(첫 차선), -1 이면 마지막 차선.
     * [code] 는 [LaneGuidePolicy] 칸 코드(`S`·`L`·`R`·`U` 조합, 예: `SL` = 직좌).
     */
    data class CorrectLane(val laneNumber: Int, val code: String) : FieldReportCommand()
    /**
     * v5.2 (#13): **여러 차선 한 번에 교정** — 예: `"현재 직진안내야 차선방향도 1,2,3차선 직진이 맞아"`
     * → `maneuver="straight"`, `cells=[S,S,S]`. 1~N차선을 [code] 로 덮어쓴다.
     */
    data class CorrectLanePattern(val maneuver: String, val laneNumbers: List<Int>, val code: String) : FieldReportCommand()
    /**
     * v6.0 사용자 지시 #5: **차선별로 다른 방향 화살표 한 번에 교정** —
     * 예: `"1,2차선 좌회전 3,4차선 우회전"` → `[(1,2)="L", (3,4)="R"]`.
     * [segments] 의 각 항목은 (차선 번호 목록, 칸 코드).
     */
    data class CorrectLanePatterns(val segments: List<Pair<List<Int>, String>>) : FieldReportCommand()
    /**
     * v5.2 (#13): 도로 알림 등록/해제 — 공사중(`construction`), 사고(`accident`), 정체(`congestion`),
     * 위험물(`hazard`), 차단(`closure`). 공사중은 안경 HUD 에 공사 그림 아이콘으로 표출된다.
     */
    data class SetRoadAlert(val kind: String, val add: Boolean) : FieldReportCommand()
    /** v5.2 (#13): 고정 단속 카메라 등록/해제 */
    data class ReportFixedCamera(val add: Boolean) : FieldReportCommand()
    /**
     * v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 신호 단속 카메라 등록/해제 —
     * [kind] = `signal_speed`("신호과속카메라" → 신호·과속 동시단속카메라) | `signal_only`("신호위반카메라"·"신호"·"신호카메라" → 신호위반 단속카메라).
     */
    data class ReportSignalCamera(val kind: String, val add: Boolean) : FieldReportCommand()
    /** 안내 취소 — 기존 1터치 음성 `"안내취소"` 호환 */
    data object CancelNavigation : FieldReportCommand()
    /**
     * v0.71 (FB-03): 내비가 지원하지 않는 전환 요청 — 예: `"일어로 바꿔"`, `"영어로 바꿔"`.
     * 오안내(목적지 검색 등) 없이 구분 기록만 하도록 [Unknown] 과 나눈다.
     */
    data class UnsupportedSwitch(val kind: String) : FieldReportCommand()
    data class Unknown(val text: String) : FieldReportCommand()
}

object VoiceFieldReportParser {

    /** 인식 문장 → [FieldReportCommand]. */
    fun parse(raw: String): FieldReportCommand {
        val text = normalize(raw)
        if (text.isBlank()) return FieldReportCommand.Unknown(raw.trim())

        // 0) 기존 1터치 음성 호환 — 안내취소
        if (isCancel(text)) return FieldReportCommand.CancelNavigation

        // 0.5) v5.2 (#13): 차선·회전 방향 교정 — 여러 차선 패턴 포함
        //      예: "현재 직진안내야 차선방향도 1,2,3차선 직진이 맞아" / "4차선 마지막 차선 직좌 표시로 변경해"
        if (isLaneMention(text)) {
            // v6.0 사용자 지시 #5: 차선별로 다른 방향이 한 문장에 있으면 구간별로 나눠 저장한다
            val segments = extractLaneSegments(text)
            val distinctCodes = segments.map { it.second }.filter { it.isNotBlank() }.distinct()
            if (segments.size >= 2 && distinctCodes.size >= 2) {
                return FieldReportCommand.CorrectLanePatterns(segments)
            }
            val code = extractLaneCode(text)
            if (code.isNotBlank()) {
                val lanes = extractAllLaneNumbers(text)
                val maneuver = extractManeuverFromText(text)
                if (lanes.size >= 2) {
                    return FieldReportCommand.CorrectLanePattern(maneuver, lanes, code)
                }
                if (maneuver.isNotEmpty() && text.contains("안내") && lanes.isEmpty()) {
                    // "현재 직진안내야 차선방향도 직진이 맞아" — 차선 번호가 없으면 1~3차선 전체로 본다
                    return FieldReportCommand.CorrectLanePattern(maneuver, listOf(1, 2, 3), code)
                }
                return FieldReportCommand.CorrectLane(extractLaneNumber(text), code)
            }
        }

        // 1) 보호구역 등록/해제 — 어린이 · 노인 (v6.0 P5-11: 부정어를 그 구역 문구 뒤에서만 판정)
        if (isElderlyZoneMention(text)) return FieldReportCommand.SetElderlyZone(isAffirmativeForZone(text, listOf("노인보호구역", "노인보호", "노인구역", "실버존", "실버구역")))
        if (isSchoolZoneMention(text)) {
            // v0.86.1 (VOICE-SCHOOLZONE-CMD-CLASSIFY-01): `"고속도로 내 어린이 보호구역 안내"`·
            // `"고속도로 어린이 보호구역 오류"` 같은 **안내 요청·오류 신고** 문장은 SetSchoolZone 추가로 실행하지 않고
            // Unknown(기록 전용 recorded_only)으로 보낸다. 삭제 표현(`"방금 입력한 어린이 보호구역 삭제"`)은
            // isAffirmativeForZone 이 false 로 판정해 삭제·억제 경로(SetSchoolZone(false))로 간다.
            if (isSchoolZoneErrorOrGuidanceText(text)) return FieldReportCommand.Unknown(raw.trim())
            return FieldReportCommand.SetSchoolZone(isAffirmativeForZone(text, listOf("어린이보호구역", "어린이보호", "보호구역", "스쿨존")))
        }

        // 1.2) v5.8 (6): 안경 원터치 + 음성 AR 방향 수정 — "좌회전 방향으로 바꿔" · "우회전으로 수정" · "직진으로 정정"

        // 1.5) v5.2 (#13): 도로 알림 전 카테고리 — 공사중 · 사고 · 정체 · 위험물 · 차단
        roadAlertKindOf(text)?.let { kind -> return FieldReportCommand.SetRoadAlert(kind, isAffirmative(text)) }

        // 2) 단속 카메라 — v0.80 신호 단속 카메라(신호·과속 동시 / 신호위반)를 먼저, 그 다음 고정식 / 이동식
        //    v0.83 (VOICE-REQ-REMOVE-MISPARSE-FIX-01): `"진행 방면 카메라만 안내할 것 음성 제거"` 같은
        //    **안내 방식·음성 개선 요청**은 카메라 등록·삭제 명령으로 오인식하지 않는다.
        if (isCameraGuidanceRequest(text)) return FieldReportCommand.Unknown(raw.trim())
        signalCameraKindOf(text)?.let { kind -> return FieldReportCommand.ReportSignalCamera(kind, isAffirmative(text)) }
        if (isFixedCameraMention(text)) return FieldReportCommand.ReportFixedCamera(isAffirmative(text))
        if (isMobileCameraReport(text)) {
            // "이동식 카메라 없어졌어" → 해제로 본다
            if (!isAffirmative(text)) return FieldReportCommand.SetRoadAlert("mobile_camera", false)
            return FieldReportCommand.ReportMobileCamera
        }

        // 2.5) v0.71 (FB-03): 지원하지 않는 언어 전환 발화 — "일어로 바꿔" · "영어로 바꿔" 등.
        //   숫자·속도 언급이 없으면 제한속도 제보보다 먼저 구분해 오안내(목적지 검색 등)를 막는다.
        unsupportedSwitchKind(text)?.let { return FieldReportCommand.UnsupportedSwitch(it) }

        // 2.7) v0.71 (FB-03): "50km" · "60킬로" 단축 제한속도 제보
        parseBareSpeedKmh(text)?.let { return FieldReportCommand.SetSpeedLimit(it) }

        // 2.8) v0.80 (REMAINING-KM-DISPLAY-01): "남은 킬로수" · "남은 거리" — 제한속도 질의보다 먼저 구분한다
        if (isRemainingDistanceQuery(text)) return FieldReportCommand.QueryRemainingDistance

        // 3) v0.81 (VOICE-SPEED-LIMIT-VARIANTS-01): 제한속도 수정·제보 — **숫자가 분명하면 질의보다 먼저** 반영한다.
        //    `"제한속도 50"` · `"제한속도 50km"` · `"제한속도 80km로 정정/수정/변경/바꿔/고쳐"` · `"제한속도 50 확인"`
        //    (예전에는 isSpeedQuery 의 `확인` 같은 단어가 숫자가 있어도 질의로 빠뜨렸다.)
        if (isSpeedMention(text)) {
            val kmh = extractSpeedKmh(text)
            val asking = listOf("얼마", "몇", "뭐", "뭔", "알려", "어때", "어떻", "무슨").any { text.contains(it) }
            if (kmh != null && SpeedLimitOverrideStore.isValidKmh(kmh) && !asking) {
                return FieldReportCommand.SetSpeedLimit(kmh)
            }
        }

        // 3.5) v0.85 (VOICE-QUERY-SPEEDLIMIT-MISPARSE-FIX-01): `"현 위치에서 고속도로 안내 방향 표시"` 처럼
        //      방향·표시·고속도로·안내 기능 요청은 제한속도 질의·제보로 오인식하지 않는다.
        //      ("고속도로"의 부분 문자열 `속도` 가 isSpeedMention 에 걸려 QuerySpeedLimit 로 실행되던 버그)
        if (isSpeedMention(text) && isGuidanceFeatureRequest(text)) return FieldReportCommand.Unknown(raw.trim())

        // 3.6) 제한속도 질의 (수정보다 먼저 — "제한속도 얼마야"가 숫자 없이도 질의로)
        if (isSpeedQuery(text)) return FieldReportCommand.QuerySpeedLimit

        // 4) 제한속도 수정·제보(숫자 없음)
        if (isSpeedMention(text)) {
            // 숫자가 없으면 질의로 본다("여기 제한속도" 같은 짧은 말)
            // v6.0 P5-11: 범위 밖 숫자(예: 170·5)는 질의가 아니라 "알아듣지 못함"으로 본다
            if (Regex("""(\d{1,3}|[영공일이삼사오육육칠팔구십백]{2,6})""").containsMatchIn(text)) {
                return FieldReportCommand.Unknown(raw.trim())
            }
            return FieldReportCommand.QuerySpeedLimit
        }

        // v6.7 (2) → v0.81: "제한속도"라는 말 없이 "팔십으로 변경"·"80으로 수정/정정/고쳐"처럼 숫자+변경 동사만 말해도 제한속도 제보로 본다
        //   (차선·보호구역·카메라 문장은 위에서 이미 처리됨)
        val changeVerb = listOf(
            "으로변경", "로변경", "으로수정", "로수정", "으로바꿔", "로바꿔", "변경해", "수정해", "바꿔줘", "바꿔",
            "정정", "고쳐", "고치", "낮춰", "올려", "높여", "내려", "조정", "설정해"
        ).any { text.contains(it) }
        if (changeVerb) {
            val kmh = extractSpeedKmh(text)
            if (kmh != null && SpeedLimitOverrideStore.isValidKmh(kmh)) {
                return FieldReportCommand.SetSpeedLimit(kmh)
            }
        }

        return FieldReportCommand.Unknown(raw.trim())
    }

    /**
     * 공백·문장부호를 제거하고 소문자로 만든다.
     * v6.0 L5-03/04/05: NFKC 정규화로 전각 숫자(５０)·전각 공백(U+3000)·NFD 자모 분해 한글을먼저 정리한다.
     */
    fun normalize(raw: String): String {
        val compat = try {
            java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC)
        } catch (_: Exception) { raw }
        return compat.trim().lowercase(java.util.Locale.US)
            .replace(Regex("""[\s\u3000\u00A0.,!?~'"“”‘’·:;\-]+"""), "")
    }

    private fun isCancel(t: String): Boolean =
        // v0.96 (#5 `v0.96-CANCEL-COMMAND-NOT-FEEDBACK-01`): "안내 종료"·"내비 종료"·"길안내 종료" 등은
        //   음성제보가 아니라 **길안내 종료 명령**이다(공백·문장부호는 normalize 가 지운다).
        VoiceCancelFeedbackPolicy.CANCEL_PHRASES.any { t.contains(it) } ||
            listOf("그만해").any { t.contains(it) } ||
            t == "종료" || t == "취소" || t == "취소해" || t == "그만"

    /** v6.0 P5-11: 그 구역 문구 뒤쪽에서만 부정어를 찾아 등록/해제를 판정한다. */
    private fun isAffirmativeForZone(text: String, keywords: List<String>): Boolean {
        val kw = keywords.firstOrNull { text.contains(it) } ?: return isAffirmative(text)
        val idx = text.indexOf(kw)
        // v6.1 N-19: 판정 창을 8자 → 문장 끝(또는 다음 보호구역 키워드 전)까지 확장 — 긴 부정문 오판 방지
        val tailStart = idx + kw.length
        val nextZoneKeyword = ALL_ZONE_KEYWORDS
            .filter { it != kw && !kw.contains(it) && !it.contains(kw) }
            .mapNotNull { other -> text.indexOf(other, tailStart).takeIf { it >= 0 } }
            .minOrNull()
        val tail = text.substring(idx, nextZoneKeyword ?: text.length)
        return NEGATIVE_WORDS.none { tail.contains(it) }
    }

    /** 모든 보호구역 키워드(부정어 창을 다음 구역 키워드 앞에서 끊는 뎐 사용). */
    private val ALL_ZONE_KEYWORDS = listOf(
        "어린이보호구역", "어린이보호", "보호구역", "스쿨존",
        "노인보호구역", "노인보호", "노인구역", "실버존", "실버구역"
    )

    private fun isSchoolZoneMention(t: String): Boolean =
        listOf("어린이보호구역", "어린이보호", "보호구역", "스쿨존").any { t.contains(it) }

    /**
     * v0.86.1 (VOICE-SCHOOLZONE-CMD-CLASSIFY-01): 보호구역 문장에 섞인 **오류·신고·안내·부재** 표현.
     * 이런 문장은 추가(등록) 명령이 아니다 — 오안내 신고·오류 제보·안내 방식 요청이 스쿨존을 새로 등록하던 문제를 막는다.
     * (부정·해제 표현 `아냐`·`아니야`·`아니고`·`삭제`·`해제` 는 여전히 SetSchoolZone(false) 해제·삭제 경로다.)
     */
    fun isSchoolZoneErrorOrGuidanceText(t: String): Boolean =
        listOf("오류", "오안내", "잘못", "틀렸", "틀려", "안내", "제보", "신고", "아님", "없음").any { t.contains(it) }

    /**
     * v6.7 (2): 이동식 카메라 제보 — "이동식 카메라"·"이동카메라"·"이동단속"·"이동식 단속카메라"·
     * 오인식으로 "이동식"만 / "이동 카메라"처럼 들려도 이동식 카메라 제보로 본다(부분 일치 허용).
     */
    private fun isMobileCameraReport(t: String): Boolean {
        val mobile = t.contains("이동식") || t.contains("이동카메라") || t.contains("이동단속")
        val camera = t.contains("카메라") || t.contains("단속") || t.contains("단속기") || t.contains("단속카")
        if (mobile && camera) return true
        // 부분 일치: "이동식" 하나만, 또는 "이동" + "카메라"
        if (t.contains("이동식")) return true
        if (t.contains("이동") && camera) return true
        return false
    }

    /**
     * v0.85 (VOICE-QUERY-SPEEDLIMIT-MISPARSE-FIX-01): `고속도로`·`고속화도로`·`고속국도` 의 `고속`+`도로` 안에
     * 들어 있는 `속도` 가 제한속도 문맥으로 잡히지 않도록 도로 이름을 먼저 걷어낸다.
     * (`feedback_1798405437132.json` — "현 위치에서 고속도로 안내 방향 표시" → QuerySpeedLimit 오인식)
     */
    fun stripHighwayWords(t: String): String =
        t.replace(Regex("고속(?:도로|화도로|국도|철도)"), "").replace("고속도", "")

    private fun isSpeedMention(t: String): Boolean {
        val s = stripHighwayWords(t)
        return listOf("제한속도", "속도제한", "제한속", "속도를", "속도는", "속도").any { s.contains(it) } ||
            s.contains("킬로") || s.contains("키로") || s.contains("km")
    }

    /**
     * v0.85 (VOICE-QUERY-SPEEDLIMIT-MISPARSE-FIX-01): 방향·표시·고속도로·안내 **기능 요청**인가.
     * 제한속도를 직접 묻는 말(제한속도·속도제한·"속도 얼마" 등)이 없으면 제한속도 질의로 보지 않는다.
     * 예: `"현 위치에서 고속도로 안내 방향 표시"` · `"고속도로 방향 표시해줘"` · `"안내 방향 표시"`
     * 반대로 `"고속도로 제한속도 얼마야"` · `"고속도로 속도 얼마야"` 는 제한속도 질의다.
     */
    fun isGuidanceFeatureRequest(t: String): Boolean {
        if (t.contains("제한속도") || t.contains("속도제한") || t.contains("제한속")) return false
        val askSpeed = (t.contains("속도") || t.contains("킬로") || t.contains("키로") || t.contains("km")) &&
            listOf("얼마", "몇", "뭐", "뭔", "알려", "어때", "어떻", "무슨").any { t.contains(it) }
        if (askSpeed) return false
        val feature = listOf("방향", "표시", "고속도로", "안내", "보여", "나타내", "켜줘", "켜기", "숨겨", "지워표시").any { t.contains(it) }
        return feature
    }

    /**
     * v0.71 (FB-03): 지원하지 않는 전환 발화 — `"일어로 바꿔"`(`sttText="일어로 바꿔"`, applied=false).
     * 언어 전환·번역 요청은 내비 기능이 아니므로 구분 기록한다. 속도·숫자가 섞이면 제한속도 제보가 우선이다.
     */
    private fun unsupportedSwitchKind(t: String): String? {
        val switchVerb = listOf("바꿔", "바꾸", "변경", "수정", "켜", "해줘", "해").any { t.contains(it) }
        val lang = listOf("일어", "일본어", "영어", "중국어", "중국말", "중국", "베트남어", "태국어", "독일어", "프랑스어", "스페인어", "러시아어")
        if (lang.any { t.contains(it) } && (switchVerb || t.contains("로"))) return "language"
        if (t.contains("번역") || t.contains("통역")) return "translate"
        return null
    }

    /**
     * v0.71 (FB-03): 단축 제한속도 발화 — `"50km"` · `"60km"` · `"70킬로"` 처럼 숫자(2~3자리)+단위만.
     * `"50km"` 는 사용자 확인(2026-12-24 14:31)대로 **제한속도 50km** 뜻이다.
     */
    fun parseBareSpeedKmh(normalized: String): Int? {
        val m = Regex("""^(\d{2,3})(km|킬로|키로)$""").find(normalized) ?: return null
        val v = m.groupValues[1].toIntOrNull() ?: return null
        return if (SpeedLimitOverrideStore.isValidKmh(v)) v else null
    }

    private fun isSpeedQuery(t: String): Boolean {
        val s = stripHighwayWords(t)
        val question = listOf("얼마", "몇", "뭐", "뭔", "알려", "어때", "어떻", "확인").any { s.contains(it) }
        val speedWord = listOf("제한속도", "속도", "키로", "킬로", "km").any { s.contains(it) }
        return question && speedWord
    }

    /**
     * v0.80 (REMAINING-KM-DISPLAY-01): 남은 거리 질의인가 — `남은 킬로수` · `남은 거리` · `남은거리 표시` · `얼마 남았어`.
     * `제한속도 얼마야` 처럼 제한속도를 묻는 발화와 구분한다(제한속도/속도제한 이 들어 있으면 제외).
     */
    fun isRemainingDistanceQuery(t: String): Boolean {
        if (t.contains("제한속도") || t.contains("속도제한")) return false
        val keys = listOf("남은거리", "남은킬로", "남은키로", "남은km", "남은주행", "남은미터", "남은마일", "남거리", "남은정거장")
        if (keys.any { t.contains(it) }) return true
        val remain = t.contains("남았") || t.contains("남은") || t.contains("남어")
        val dist = t.contains("거리") || t.contains("킬로") || t.contains("키로") || t.contains("km")
        return remain && dist
    }

    /** 문장에서 제한속도(km/h)를 뽑는다 — 숫자(`50`) 또는 한국어 수(`오십`, `팔십`, `백`). */
    fun extractSpeedKmh(normalized: String): Int? {
        // 아라비아 숫자 우선 — 10~160 범위의 2~3자리
        Regex("""(\d{2,3})""").findAll(normalized).forEach { m ->
            val v = m.groupValues[1].toIntOrNull()
            if (v != null && SpeedLimitOverrideStore.isValidKmh(v)) return v
        }
        // v6.7 (2): 한국어 수 — 한 글자 `백`(100)·`십`(10)도 허용, "팔십으로"·"백으로"의 조사가 붙어도 읽는다
        val koTokens = Regex("""(?:제한속도|속도제한|속도|킬로|키로|으로|로|야|입니다|이야)*([영공일이삼사오육륙칠팔구십백]{1,6})""")
        for (m in koTokens.findAll(normalized)) {
            val token = m.groupValues[1]
            if (token.isEmpty()) continue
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

    // ── v5.8 (6): AR 화살표 방향 수정 ─────────────────────────────────────

    private val AR_CORRECTION_KEYWORDS = listOf(
        "바꿔", "바꾸", "바꿀", "수정", "정정", "고쳐", "고치", "고칠", "변경", "맞춰", "맞춤",
        "틀려", "틀렸", "잘못"
    )

    /** v6.1 N-16: 불만·질문 어미 — 수정 동사가 없는 문장이 교정으로 오인되지 않게 한다. */
    private val AR_COMPLAINT_OR_QUESTION = listOf(
        "안보여", "안보임", "안보", "안나와", "안나옴", "안떠", "없어", "없음",
        "왜", "언제", "어디", "뭐", "무슨", "어때", "맞아"
    )

    /**
     * v6.0 사용자 지시 #5: `"12차선좌회전34차선우회전"`(normalize 후) 처럼 차선 묶음+방향이 이어진 문장을
     * 구간별 (차선 번호 목록, 칸 코드) 으로 나눈다. 방향 코드가 비는 구간은 버린다.
     */
    fun extractLaneSegments(normalized: String): List<Pair<List<Int>, String>> {
        val out = ArrayList<Pair<List<Int>, String>>()
        val re = Regex("""(\d{1,6})(?:차선|차로)([가-힣a-z]*)""")
        for (m in re.findAll(normalized)) {
            val digits = m.groupValues[1]
            val tail = m.groupValues[2]
            val code = extractLaneCode(tail)
            if (code.isBlank()) continue
            val n = digits.toIntOrNull()
            val asList = digits.length >= 3 || (n != null && n > 5 && digits.all { it in '1'..'5' })
            val lanes = if (asList) {
                digits.mapNotNull { c -> c.digitToInt().takeIf { it in 1..5 } }.distinct()
            } else listOfNotNull(n?.takeIf { it in 1..5 })
            if (lanes.isNotEmpty()) out.add(Pair(lanes, code))
        }
        return out
    }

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

    // ── v5.2 (#13): 전 카테고리 확장 파서 도우미 ──────────────────────────────

    private val NEGATIVE_WORDS = listOf(
        "아냐", "아니", "아닌", "아님", "아닌데", "해제", "빼", "없어", "없음", "없어졌", "지워", "취소", "말고", "아니야",
        // v0.77 (VOICE-CAMERA-CRUD-01): 삭제 계열도 해제(부정)로 본다 — "과속 카메라 삭제"·"이동식 카메라 지워"
        "삭제", "제거", "없애", "치워", "오탐",
        // v0.81 (VOICE-SPEED-CAM-KEYWORD-01): 철거·지우·없어짐 등 삭제 표현 확장
        "철거", "지우", "없어짐", "없어져", "가짜", "꺼줘"
    )

    /** 부정 표현이 없으면 등록(true), 있으면 해제(false). */
    fun isAffirmative(text: String): Boolean = NEGATIVE_WORDS.none { text.contains(it) }

    private fun isElderlyZoneMention(t: String): Boolean =
        listOf("노인보호구역", "노인보호", "노인구역", "실버존", "실버구역", "노인보호구역").any { t.contains(it) }

    /**
     * v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 신호 단속 카메라 발화 판정 —
     *  - `"신호과속카메라"`(유사 띄어쓰기·오인식 포함, `신호`와 `과속`이 함께) → `signal_speed`(신호·과속 동시단속카메라)
     *  - `"신호위반카메라"` · `"신호"` · `"신호카메라"` → `signal_only`(신호위반 단속카메라)
     * @return [com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_SPEED] / [com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_ONLY], 아니면 null
     */
    fun signalCameraKindOf(t: String): String? {
        if (!t.contains("신호")) return null
        if (t.contains("신호과속") || (t.contains("신호") && t.contains("과속"))) {
            return com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_SPEED
        }
        if (t.contains("신호위반")) return com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_ONLY
        // 오인식 허용: 신호카메라·신호카몌라·신호캠 등
        val cameraWord = t.contains("카메라") || t.contains("카몌라") || t.contains("캠") || t.contains("단속")
        if (cameraWord) return com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_ONLY
        // "신호" 한 마디(등록·삭제 동사·조사 포함) — 예: "신호", "신호 있어", "신호 등록", "신호 지워"
        if (t.contains("신호등") || t.contains("신호대기") || t.contains("신호대")) return null
        val trimVerb = Regex("""(등록|등록해|추가|있어|있음|이야|이에요|야|요|해|해줘|좀|표시|해제|삭제|지워|지워줘|없애|빼)$""")
        val trimPlace = Regex("""^(여기|현지점|이곳|현위치|여기에|현지점에)""")
        var rest = t
        repeat(3) { rest = rest.replace(trimPlace, "").replace(trimVerb, "") }
        rest = rest.replace("신호", "")
        return if (rest.isEmpty()) com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_ONLY else null
    }

    /**
     * v0.83 (VOICE-REQ-REMOVE-MISPARSE-FIX-01): 카메라 **안내 방식·음성에 대한 기능 개선 요청**인가.
     *
     * `feedback_1798360691731`(2026-12-27, 서곶로): `"진행 방면 카메라만 안내할 것 음성 제거"` 는
     * "진행방면 카메라만 안내하고 음성은 빼 달라"는 요청인데 `음성**제거**`의 `제거`가 부정어로 잡혀
     * `ReportFixedCamera(add=false)` 로 오인식, 실제 카메라 2대가 suppressed 되었다.
     *
     * 아래 문구는 카메라 등록·삭제가 아니라 안내 정책 요청이므로 [FieldReportCommand.Unknown] 으로 둔다.
     * - `~만 안내` · `카메라만` · `진행방면/진행방향 … 안내`
     * - `안내할 것` · `안내해 줘` · `안내하게` · `안내하도록`
     * - `안내 음성/소리 … 제거/삭제/없애/빼/줄/꺼`
     */
    fun isCameraGuidanceRequest(t: String): Boolean {
        val cameraCtx = t.contains("카메라") || t.contains("카몌라") || t.contains("캠") || t.contains("단속")
        if (!cameraCtx) return false
        if (t.contains("만안내") || t.contains("카메라만") || t.contains("단속카메라만")) return true
        // v0.84 (VOICE-GUIDE-ONLY-TOKEN-01): `"단속카메라 안내만 해줘"`(정규화 안내만) 같은 변형 추가
        if (listOf("안내만", "알림만", "표시만", "음성만", "안내는", "알림은", "표시는").any { t.contains(it) }) return true
        if ((t.contains("진행방면") || t.contains("진행방향")) && t.contains("안내")) return true
        if (listOf("안내할것", "안내해줘", "안내하게", "안내하도록", "안내좀", "안내해라").any { t.contains(it) }) return true
        if (Regex("(음성|소리|음향|안내음|알림음)(제거|삭제|없애|빼|줄|꺼|끄|off)").containsMatchIn(t)) return true
        return false
    }

    private fun isFixedCameraMention(t: String): Boolean {
        // v0.81 (VOICE-SPEED-CAM-KEYWORD-01): 기존 키워드·규칙은 유지하고 인식 폭을 넓힌다 —
        //  `"카메라 삭제"` · `"과속카메라 지워/없애/삭제/철거"` · `"속도단속 카메라 추가/있어/등록"` · `"과속 카메라 있어"`
        val camera = t.contains("카메라") || t.contains("카몌라") || t.contains("캠") || t.contains("단속기") || t.contains("단속카")
        val mobile = t.contains("이동식") || t.contains("이동카메라") || t.contains("이동단속") || t.contains("이동카몌라")
        val speedWord = t.contains("고정식") || t.contains("고정카메라") || t.contains("고정단속") || t.contains("고정형") ||
            t.contains("과속카메라") || t.contains("과속카몌라") || t.contains("단속카메라") || t.contains("단속카몌라") ||
            t.contains("과속") || t.contains("속도단속") || t.contains("속도위반") || t.contains("고정") ||
            t.contains("단속기") || t.contains("단속카")
        if (!camera || mobile) return false
        if (speedWord) return true
        // 일반 `카메라` + 삭제/추가 표현 (예: "카메라 삭제", "카메라 지워", "카메라 추가", "카메라 있어", "카메라 등록")
        val verbWord = listOf(
            "삭제", "지워", "지우", "없애", "없어", "없음", "철거", "제거", "치워", "아냐", "아니", "오탐", "빼",
            "추가", "있어", "있음", "등록", "생겼", "설치", "넣어"
        ).any { t.contains(it) }
        return verbWord
    }

    /** 문장에서 도로 알림 종류 키를 찾는다 — 공사중·사고·정체·위험물·차단. 없으면 null. */
    fun roadAlertKindOf(t: String): String? {
        return when {
            listOf("공사중", "공사중이야", "공사중으로", "공사중이", "공사하고", "공사구간", "도로공사", "공사").any { t.contains(it) } -> "construction"
            listOf("위험물", "장애물", "낙하물", "낙석", "위험구간").any { t.contains(it) } -> "hazard"
            listOf("차단", "통제", "폐쇄", "막혀있", "진입금지").any { t.contains(it) } -> "closure"
            listOf("사고", "추돌", "접촉사고").any { t.contains(it) } -> "accident"
            listOf("정체", "막히", "막혀", "차가많", "차가많", "밀림", "서행구간").any { t.contains(it) } -> "congestion"
            else -> null
        }
    }

    /** 문장에 언급된 안내 방향 — `straight` | `left` | `right` | `uturn` | 빈 문자열. */
    fun extractManeuverFromText(normalized: String): String {
        return when {
            normalized.contains("직진안내") || normalized.contains("직진이맞") || normalized.contains("직진중") ||
                normalized.contains("직진구간") || normalized.contains("현재직진") -> "straight"
            normalized.contains("좌회전안내") || normalized.contains("좌회전이맞") || normalized.contains("좌회전중") ||
                normalized.contains("현재좌회전") -> "left"
            normalized.contains("우회전안내") || normalized.contains("우회전이맞") || normalized.contains("우회전중") ||
                normalized.contains("현재우회전") -> "right"
            normalized.contains("유턴안내") || normalized.contains("유턴이맞") || normalized.contains("현재유턴") -> "uturn"
            else -> ""
        }
    }

    /**
     * 문장에 나온 모든 차선 번호(1부터, 등장 순서, 중복 제거) — `"1,2,3차선"` → `[1,2,3]`,
     * `"1차선 2차선 3차선"` → `[1,2,3]`, `"4차선"` → `[4]`.
     */
    fun extractAllLaneNumbers(normalized: String): List<Int> {
        val out = LinkedHashSet<Int>()
        // normalize() 가 쉼표·점·공백을 지우므로 "1,2,3차선" 은 "123차선" 으로 들어온다.
        // 3자리 이상 숫자덩어리는 차선 번호 목록(1·2·3차선)으로 풀고, 1~2자리는 한 차선 번호로 본다.
        Regex("""(\d{1,6})(?:차선|차로)""").findAll(normalized).forEach { m ->
            val digits = m.groupValues[1]
            val n = digits.toIntOrNull()
            val asList = digits.length >= 3 || (n != null && n > 5 && digits.all { it in '1'..'5' })
            if (asList) {
                digits.forEach { c -> c.digitToInt().takeIf { it in 1..5 }?.let { out.add(it) } }
            } else {
                n?.takeIf { it in 1..5 }?.let { out.add(it) }
            }
        }
        return out.toList()
    }

    /**
     * 방향 말 → [LaneGuidePolicy] 칸 코드(`S`·`L`·`R`·`U` 조합, 순서 S→L→R→U).
     *
     * v0.90 (W-07): `"4차선이 우회전으로 표시돼 있는데 좌회전으로 바꿔"` 처럼 **현재 표시(오류)** 와
     * **바꿀 목표 방향**이 한 문장에 함께 들어오면 목표 방향만 남긴다 — 예전에는 둘을 합친 `LR` 로 저장돼
     * 좌+우 화살표가 동시에 그려졌다. 목표어(바꿔·변경·수정·정정·고쳐·맞아·표시로…) 앞쪽 12자만 보고
     * 방향 단어를 고른다. 목표어가 없으면 기존처럼 문장 전체에서 읽는다.
     */
    fun extractLaneCode(normalized: String): String {
        val markers = listOf("바꿔", "변경", "수정", "정정", "고쳐", "로해", "맞아", "맞습니다", "맞음", "이어야", "여야", "표시로")
        var bestPos = -1
        var targetCode = ""
        for (m in markers) {
            var idx = normalized.lastIndexOf(m)
            while (idx >= 0) {
                val seg = normalized.substring((idx - TARGET_WINDOW_CHARS).coerceAtLeast(0), idx)
                val c = laneCodeOfWords(seg)
                if (c.isNotBlank()) {
                    if (idx > bestPos) { bestPos = idx; targetCode = c }
                    break
                }
                idx = normalized.lastIndexOf(m, idx - 1)
            }
        }
        if (targetCode.isNotBlank()) return targetCode
        return laneCodeOfWords(normalized)
    }

    /** v0.90 (W-07): 목표 방향 단어를 찾는 창 크기(글자 수, 공백 제거 후) — `오류우회전으로바꿔` 같은 8자 창 */
    private const val TARGET_WINDOW_CHARS = 8

    /** 문장 조각에서 방향 단어 → 칸 코드(`S`·`L`·`R`·`U`). */
    private fun laneCodeOfWords(text: String): String {
        var s = false; var l = false; var r = false; var u = false
        if (text.contains("직좌")) { s = true; l = true }
        if (text.contains("직우")) { s = true; r = true }
        if (text.contains("직진") || text.contains("직선")) s = true
        if (text.contains("좌회전") || text.contains("좌회") || text.contains("좌측")) l = true
        if (text.contains("우회전") || text.contains("우회") || text.contains("우측")) r = true
        if (text.contains("유턴")) u = true
        val sb = StringBuilder()
        if (s) sb.append(LaneGuidePolicy.CODE_STRAIGHT)
        if (l) sb.append(LaneGuidePolicy.CODE_LEFT)
        if (r) sb.append(LaneGuidePolicy.CODE_RIGHT)
        if (u) sb.append(LaneGuidePolicy.CODE_UTURN)
        return sb.toString()
    }
}
