package com.rokid.hud.phone

import com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.96 (versionCode 102) 폰 배선 테스트 — 5건.
 *  - #1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`: 진출 방위 역방향 랜드마크 탈락 · 3경로 배선
 *  - #2 `v0.96-TURN-LANE-CURVED-SHORT-RIBBON-01`: lanePublic 교차로 좌/우/유턴 compact 3경로
 *  - #4 `v0.96-DIRECTION-LANDMARK-OR-NEWTOWN-FIRST-01`: 음성·표지판 도로명 대신 랜드마크·신도시·목적지
 *  - #5 `v0.96-CANCEL-COMMAND-NOT-FEEDBACK-01`: "안내 종료"·"내비종료"·"길안내 종료" → CancelNavigation · 피드백 업로드 제외
 */
class V096FixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
    private val turnLm by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/TurnLandmarkClient.kt").readText() }
    private val voice by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/StepVoiceTracker.kt").readText() }
    private val view by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    // ── #1 : 진출 방위 역방향 가드 ───────────────────────────────────────────

    @Test
    fun `V096_1 랜드마크 조회는 진출 방위 역방향 후보를 탈락시키고 방위를 함께 보관한다`() {
        // TurnPointInfo — 방위와 함께 가드된 랜드마크만 돌려준다
        val info = TurnPointInfo(landmark = "계양구청", landmarkBearingDeg = 90.0)
        assertEquals("", info.directionLandmark(270.0))   // |Δ| = 180 → 탈락
        assertEquals("계양구청", info.directionLandmark(90.0)) // 같은 방향 → 허용
        assertEquals("계양구청", info.directionLandmark(Double.NaN)) // 방위 모름 → 기존 유지
        // 좌표 없는 랜드마크(방위 NaN)는 그대로
        assertEquals("스타벅스", TurnPointInfo(landmark = "스타벅스").directionLandmark(0.0))
        // 조회·배치·디스크 캐시가 방위를 보존한다
        assertTrue(turnLm.contains("val landmarkBearingDeg: Double = Double.NaN"))
        assertTrue(turnLm.contains("o.put(\"lmb\""))
        assertTrue(turnLm.contains("o.optDouble(\"lmb\", Double.NaN)"))
        assertTrue(turnLm.contains("OutgoingDirectionGuardPolicy.allowed(outgoingBearingDeg, bearing)"))
        assertTrue(turnLm.contains("landmarkBearingDeg = namePick?.bearingDeg ?: Double.NaN"))
        // 스텝 좌표열에서 진출 방위를 계산한다
        val steps = listOf(
            NavigationStep("출발", "depart", 0.0, 0.0, 37.5370, 126.7360),
            NavigationStep("좌회전 — 계양구청 사거리", "left", 300.0, 20.0, 37.5373, 126.7376),
            NavigationStep("우회전 — 봉오대로", "right", 500.0, 30.0, 37.5373, 126.7389)
        )
        // 1번 스텝(좌회전 지점) 통과 뒤 진행 방향 = 1→2 = 동쪽(90°)
        assertEquals(90.0, TurnLandmarkClient.outgoingBearing(steps, 1), 0.5)
        assertEquals(Double.NaN, TurnLandmarkClient.outgoingBearing(steps, 2), 0.0)
    }

    @Test
    fun `V096_1 폰의 3경로(실주행·기본 모의주행·fromRoute)가 같은 가드를 쓴다`() {
        // 실주행 — withTurnInfo 가 진출 방위를 계산해 조회·부착에 같은 가드를 적용
        assertTrue(nav.contains("val outgoing = TurnLandmarkClient.outgoingBearing(steps, index)"))
        assertTrue(nav.contains("val guarded = info.directionLandmark(outgoing)"))
        assertTrue(nav.contains("val guarded = found.directionLandmark(TurnLandmarkClient.outgoingBearing(steps, index))"))
        assertTrue(nav.contains("fun outgoingBearingAt(index: Int): Double = TurnLandmarkClient.outgoingBearing(steps, index)"))
        assertTrue(nav.contains("fun directionSafeLandmark(step: NavigationStep?, index: Int): String {"))
        // 음성 — 진출 방위·랜드마크 방위를 넘겨 역방향 랜드마크 탈락
        assertTrue(nav.contains("val outgoingHere = outgoingBearingAt(index)"))
        assertTrue(nav.contains("outgoingBearingDeg = outgoingHere,"))
        assertTrue(nav.contains("landmarkBearingDeg = target.landmarkBearingDeg,"))
        // 문형 표지판 — 같은 진출 방위·랜드마크 방위
        assertTrue(svc.contains("val outgoing = turn?.let { navigationManager?.outgoingBearingAt(it.index) } ?: Double.NaN"))
        assertTrue(svc.contains("outgoingBearingDeg = outgoing,"))
        assertTrue(svc.contains("nextLandmark = navigationManager?.nextDirectionSafeLandmark() ?: (next?.landmark ?: \"\")"))
        // fromRoute 모의주행 — 구간 랜드마크를 진출 방위로 거른다
        assertTrue(demo.contains("if (mode == TravelMode.DRIVING) legs = ArrayList(guardDirectionLandmarks(legs))"))
        assertTrue(demo.contains("private fun guardDirectionLandmarks(legs: List<RouteLeg>): List<RouteLeg> {"))
        // 안경 우측 박스 — 폰이 걸러 보낸 랜드마크(state.landmark)를 SSOT 로 표시
        assertTrue(view.contains("TurnDirectionLabelPolicy.screenLabel("))
    }

    // ── #2 : 3경로 공통 compact 회전 차선 ───────────────────────────────────

    @Test
    fun `V096_2 실주행·기본 모의주행·fromRoute 모두 같은 compact 회전 차선 정책을 쓴다`() {
        // 안경은 state 하나로 판정한다 — 폰 3경로가 같은 필드(lanePublic·laneTurns·maneuver·distToNextStep)를 싣는다
        val viewText = view
        assertTrue(viewText.contains("lanePublic = state.lanePublic, laneTurns = state.laneTurns,"))
        assertTrue(viewText.contains("maneuver = tripleCenterManeuver(), distToNextStep = effectiveStepDistance(),"))
        // 실주행·모의주행 모두 lanePublic·laneTurns 를 싣는다(v0.95 배선 유지)
        assertTrue(svc.contains("lanePublic = frame.laneTurns.isNotBlank()"))
        assertTrue(svc.contains("signBoardEncoded(turn, rawManeuver, guidanceInstr"))
        // 같은 상태면 3경로 모두 compact 가 켜진다 — lanePublic 교차로의 단일 좌/우/유턴 차로
        for ((turns, maneuver) in listOf("L,S,S" to "left", "S,S,R" to "right", "U,S,S" to "uturn")) {
            val trig = PerspectiveLanePolicy.autoTrigger(
                lanePublic = true, laneTurns = turns, maneuver = maneuver, distToNextStep = 80.0, speedKmh = 45.0
            )
            assertTrue("$turns $maneuver", trig)
            val spec = PerspectiveLanePolicy.buildLaneSpec(true, turns, maneuver)
            assertTrue("compact $turns", spec.compact)
            assertEquals("카드 화살표 SSOT", maneuver, spec.cardManeuver)
        }
        // fromRoute 랜드마크 가드가 모의주행 안내음성·표지판(frame.landmark·DemoSegment.landmark)에 전파된다
        assertTrue(demo.contains("landmark = if (mode == TravelMode.DRIVING) leg.next.landmark else \"\""))
        assertTrue(demo.contains("landmark = if (finished) \"\" else seg.landmark"))
    }

    // ── #4 : 방향 안내 도로명 → 랜드마크·신도시·목적지 우선 ──────────────────

    @Test
    fun `V096_4 음성·표지판도 도로명보다 랜드마크·신도시·목적지 지명을 먼저 쓴다`() {
        // 음성 — 목적지 지명이 도로명보다 우선
        assertEquals(
            "청라국제도시",
            StepVoiceRules.directionName(
                "직선 구간 2.6km — 봉오대로", "straight", "", UnderpassState.NONE,
                37.5313, 126.7337, roadName = "봉오대로", destName = "청라국제도시"
            )
        )
        // 음성 — API 방면 속 신도시 지명이 최우선(원문 그대로)
        assertEquals(
            "청라국제도시",
            StepVoiceRules.directionName(
                "좌회전 — 청라국제도시 방면", "left", "", UnderpassState.NONE,
                37.5313, 126.7337, roadName = "봉오대로", destName = "가정동"
            )
        )
        // 음성 — 검증된 랜드마크가 있으면 도로명보다 우선(진출 방위 일치)
        assertEquals(
            "계양구청",
            StepVoiceRules.directionName(
                "좌회전 — 봉오대로", "left", "계양구청", UnderpassState.NONE,
                37.5373, 126.7376, outgoingBearingDeg = 90.0, landmarkBearingDeg = 90.0, roadName = "봉오대로"
            )
        )
        // 음성 — 반대 방향 랜드마크는 탈락하고 다음 후보(도로명)로 내려간다
        assertEquals(
            "봉오대로",
            StepVoiceRules.directionName(
                "좌회전 — 계양구청 사거리", "left", "계양구청", UnderpassState.NONE,
                37.5373, 126.7376, outgoingBearingDeg = 270.0, landmarkBearingDeg = 90.0, roadName = "봉오대로"
            )
        )
        // 음성 — 랜드마크·신도시·목적지가 모두 없을 때만 도로명
        assertEquals(
            "봉오대로",
            StepVoiceRules.directionName("좌회전 — 봉오대로", "left", "", UnderpassState.NONE, roadName = "봉오대로")
        )
        // 음성 방면명이 공용 단일 선택 함수(SSOT)를 쓴다
        assertTrue(voice.contains("TurnDirectionLabelPolicy.chooseDirectionName("))
        // 폰 음성 호출부가 도로명·목적지 지명을 넘긴다
        assertTrue(nav.contains("roadName = target.roadName,"))
        assertTrue(nav.contains("destName = destinationName"))
        // 표지판(폰)도 OSM destination 실제 값(내 차로 방향 칸)에서 신도시를 찾는다
        val board = com.rokid.hud.shared.guide.SignBoardPolicy.build(
            maneuver = "left", instruction = "좌회전 — 봉오대로", roadName = "봉오대로",
            turnLanesRaw = "left|through|right", destinationLanesRaw = "청라국제도시|검단|계양",
            distM = 90.0, speedKmh = 50.0
        )!!
        assertEquals("청라국제도시", board.title)
        // 안경 우측 박스도 같은 함수 — laneDestinations(실제 OSM 차로 목적지)를 보탠다
        assertTrue(view.contains("laneDestinations = state.laneDestinations"))
    }

    // ── #5 : "안내 종료"·"내비종료"·"길안내 종료" → CancelNavigation · 피드백 제외 ──

    @Test
    fun `V096_5 안내 종료·내비종료·길안내 종료는 CancelNavigation 이다`() {
        val cancels = listOf(
            "안내 종료", "안내종료", "안내 종료.", "안내 종료!",
            "내비 종료", "내비종료", "내비 종료.",
            "길안내 종료", "길안내종료", "길 안내 종료",
            "내비게이션 종료", "안내를 종료", "내비를 종료"
        )
        for (t in cancels) {
            assertTrue("$t → CancelNavigation", VoiceFieldReportParser.parse(t) is FieldReportCommand.CancelNavigation)
            assertTrue("$t 정책", VoiceCancelFeedbackPolicy.isCancelCommand(t))
        }
        // 일반 제보·질의는 종료 명령이 아니다
        assertFalse(VoiceFieldReportParser.parse("현 지점 제한속도 50킬로로 수정") is FieldReportCommand.CancelNavigation)
        assertFalse(VoiceFieldReportParser.parse("이동식 카메라 있어") is FieldReportCommand.CancelNavigation)
        assertFalse(VoiceFieldReportParser.parse("제한속도 얼마야") is FieldReportCommand.CancelNavigation)
        // 실제 제보 파일처럼 command=CancelNavigation 인 항목은 피드백 업로드 대상이 아니다
        assertFalse(VoiceCancelFeedbackPolicy.shouldRecord("CancelNavigation", applied = true))
        assertFalse(VoiceCancelFeedbackPolicy.shouldRecord("CancelNavigation", applied = false))
        assertFalse(VoiceCancelFeedbackPolicy.shouldUploadJson("""{"command":"CancelNavigation","applied":true}"""))
        // v0.96 (#5 확장): 명령으로 정상 파싱·적용된(applied=true) 발화는 모두 업로드 제외, Unknown(제보)은 유지
        assertFalse(VoiceCancelFeedbackPolicy.shouldRecord("SetSpeedLimit", applied = true))
        assertFalse(VoiceCancelFeedbackPolicy.shouldUploadJson("""{"command":"SetSpeedLimit","applied":true}"""))
        assertFalse(VoiceCancelFeedbackPolicy.shouldUploadJson("""{"command":"ReportFixedCamera","applied":true}"""))
        assertFalse(VoiceCancelFeedbackPolicy.shouldUploadJson("""{"command":"ReportSignalCamera","applied":true}"""))
        assertTrue(VoiceCancelFeedbackPolicy.shouldRecord("Unknown", applied = false))
        assertTrue(VoiceCancelFeedbackPolicy.shouldUploadJson("""{"command":"Unknown","applied":false,"note":"recorded_only"}"""))
        assertTrue(VoiceCancelFeedbackPolicy.shouldUploadJson("""{"command":"UnsupportedSwitch","applied":false}"""))
        // 배선: 인식 결과 저장 전 종료·명령 발화 제외 · 이미 쌓인 항목도 업로드에서 제외·정리
        val reporter = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText()
        val feedback = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText()
        assertTrue(reporter.contains("if (VoiceCancelFeedbackPolicy.shouldRecord(commandName, applied = appliedNow)) {"))
        assertTrue(feedback.contains("if (!VoiceCancelFeedbackPolicy.shouldUploadJson(json)) {"))
        // 음성 명령 실행 경로: CancelNavigation → stopNavigation()
        assertTrue(svc.contains("is FieldReportCommand.CancelNavigation -> {"))
        assertTrue(svc.contains("stopNavigation()"))
    }

    @Test
    fun `V096_5 제한속도 숫자·카메라 등록·삭제 발화는 즉시 명령으로 파싱된다`() {
        // 제한속도 변경 지시 — 공백·문장부호 무시
        assertEquals(FieldReportCommand.SetSpeedLimit(50), VoiceFieldReportParser.parse("제한속도 50"))
        assertEquals(FieldReportCommand.SetSpeedLimit(60), VoiceFieldReportParser.parse("제한속도60"))
        assertEquals(FieldReportCommand.SetSpeedLimit(70), VoiceFieldReportParser.parse("제한속도 70."))
        // 카메라 등록 지시
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("과속카메라"))
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("과속 카메라 설치"))
        assertEquals(FieldReportCommand.ReportSignalCamera("signal_speed", true), VoiceFieldReportParser.parse("신호과속카메라"))
        assertEquals(FieldReportCommand.ReportSignalCamera("signal_only", true), VoiceFieldReportParser.parse("신호카메라"))
        // 카메라 삭제 지시 → 사용자 삭제·억제(추가 아님)
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("과속카메라 삭제"))
        assertEquals(FieldReportCommand.ReportSignalCamera("signal_speed", false), VoiceFieldReportParser.parse("신호과속카메라 삭제"))
        assertEquals(FieldReportCommand.ReportSignalCamera("signal_only", false), VoiceFieldReportParser.parse("신호카메라삭제"))
        // 명령이 아닌 개선·오류 제보는 Unknown 으로 남아 피드백 업로드 대상이다
        assertTrue(VoiceFieldReportParser.parse("교차로 길안내시 안내방향에 맞는 교차로 이동방향표시 -계양구청 사거리") is FieldReportCommand.Unknown)
        assertTrue(VoiceFieldReportParser.parse("직선 구간 2.6km 안내를 봉오대로라고 하지 말고 청라국제도시") is FieldReportCommand.Unknown)
        // 실행 경로 — 적용된 명령은 appliedNow=true 로 실행되고 저장은 건너뛴다
        val reporter2 = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText()
        assertTrue(reporter2.contains("val appliedNow = !unknown && unsupportedSwitch == null"))
        assertTrue(svc.contains("is FieldReportCommand.SetSpeedLimit -> {"))
        assertTrue(svc.contains("is FieldReportCommand.ReportFixedCamera -> {"))
        assertTrue(svc.contains("is FieldReportCommand.ReportSignalCamera -> {"))
    }
}
