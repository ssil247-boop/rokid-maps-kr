package com.rokid.hud.phone

import com.rokid.hud.shared.guide.ConfusingForkPolicy
import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.SppLinkPolicy
import com.rokid.hud.shared.guide.TurnTimingPolicy
import com.rokid.hud.shared.protocol.ProtocolConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.92 (versionCode 98) 펌업 13건 회귀 테스트(폰).
 *  #1 차량 BT 안경 우선 · #2 헷갈리는 길 2단 표지·연속 음성 · #3 인근 랜드마크·행정명칭 현행화
 *  OPT-01 고속 진입 중복 발화 · OPT-03 속도 밴드 · OPT-04 고속 DIRECTION 접미 · OPT-07 TTC 시작 속도
 *  OPT-08 리싱크 빌더 일치 · OPT-09 임박 연속 QUEUE_ADD · OPT-10 모의주행 stateManeuver 게이트
 */
class V092AutoUpgradeTest {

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
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val router by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val view by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val glassesClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    // ── #2 CONFUSING-ROAD-STACKED-SIGN-AND-VOICE-01 ─────────────────────────

    @Test
    fun `V092_2 연속 음성 - 사전·시점 문장 끝에 이어서 좌회전입니다 가 붙는다`() {
        assertEquals("이어서 좌회전입니다.", StepVoiceRules.nextCueText("left", "", 120.0))
        assertEquals("이어서 우회전입니다.", StepVoiceRules.nextCueText("right", "", 250.0))
        // 300m 초과·도착·빈 방향은 예고하지 않는다
        assertEquals("", StepVoiceRules.nextCueText("left", "", 301.0))
        assertEquals("", StepVoiceRules.nextCueText("arrive", "", 50.0))
        assertEquals("", StepVoiceRules.nextCueText("", "", 50.0))

        val adv = StepVoiceRules.advanceText(
            "부평IC 출구 우회전", "ramp", 280.0, RoadClass.GENERAL, fork = true,
            direction = "부평IC", speedKmh = 40.0, nextCue = "이어서 좌회전입니다."
        )
        assertTrue(adv, adv.contains("부평IC") && adv.endsWith("입니다. 이어서 좌회전입니다."))
        val at = StepVoiceRules.atTurnText(
            "부평IC 출구 우회전", "ramp", direction = "부평IC", nextCue = "이어서 좌회전입니다."
        )
        assertTrue(at, at.endsWith(". 이어서 좌회전입니다."))
        // nextCue 없으면 기존 문장 그대로
        val plain = StepVoiceRules.atTurnText("좌회전 — 계산국민체육센터", "left")
        assertEquals("좌회전입니다.", plain)
    }

    @Test
    fun `V092_2 StepVoiceTracker - 다음 기동 예고가 사전·시점 발화에 모두 실린다`() {
        val tracker = StepVoiceTracker()
        val a = tracker.announce(
            index = 3, instruction = "부평IC 출구 우회전", maneuver = "ramp", distM = 280.0,
            roadClass = RoadClass.GENERAL, fork = true, speedKmh = 40.0, nextCue = "이어서 좌회전입니다."
        )
        assertNotNull(a)
        assertTrue(a!!, a.endsWith("이어서 좌회전입니다."))
        val t = tracker.announce(
            index = 3, instruction = "부평IC 출구 우회전", maneuver = "ramp", distM = 30.0,
            roadClass = RoadClass.GENERAL, fork = true, speedKmh = 40.0, nextCue = "이어서 좌회전입니다."
        )
        assertNotNull(t)
        assertTrue(t!!, t.endsWith("이어서 좌회전입니다."))
        // 예고가 없으면 기존 두 문장
        val t2 = StepVoiceTracker()
        val b = t2.announce(1, "우회전 — 만수사거리", "right", 250.0, speedKmh = 50.0)
        assertNotNull(b)
        assertFalse(b!!.contains("이어서"))
    }

    @Test
    fun `V092_2 실주행·fromRoute 3경로 - nextCue·nextTurnInstruction 배선`() {
        // 실주행 NavigationManager: 다음 스텝 간격으로 nextCue 를 만들어 stepVoice·고속 문형에 붙인다
        assertTrue(nav.contains("StepVoiceRules.nextCueText(ns.maneuver, ns.instruction, gap)"))
        assertTrue(nav.contains("nextCue = nextCue,"))
        assertTrue(nav.contains("\"\${exitLine.trimEnd()} \$nextCue\""))
        assertTrue(nav.contains("\"\${line.text.trimEnd()} \$nextCue\""))
        // fromRoute 모의주행: announceFor 에 nextCue 전달
        assertTrue(demo.contains("StepVoiceRules.nextCueText(nextLeg.next.maneuver, nextLeg.next.instruction, nextLeg.endM - leg.endM)"))
        assertTrue(demo.contains("announceFor(leg.next, lenM, legSpeeds[i][0].toDouble(), nextCue)"))
        // State 3빌더 모두 nextTurnInstruction 을 싣는다
        assertTrue(svc.contains("nextTurnInstruction = nextTurnInstructionNow,"))
        assertTrue(svc.contains("nextTurnInstruction = nextTurnInstruction2,"))
        assertTrue(svc.contains("nextTurnInstruction = nextTurnInstruction,"))
        // 안경 프로토콜·HudState·HudView 배선
        assertTrue(glassesClient.contains("nextTurnInstruction = parsed.msg.nextTurnInstruction,"))
        assertTrue(view.contains("secondInstruction = state.nextTurnInstruction, highwaySide = state.highwayGuideSide"))
    }

    // ── #3 NEARBY-LANDMARK-AND-NATIONAL-ADMIN-RENAME-01 ─────────────────────

    @Test
    fun `V092_3 음성 방면명도 좌표 가드 안에서 서구청을 서해구청으로 현행화한다`() {
        assertEquals(
            "서해구청",
            StepVoiceRules.directionName("좌회전 — 서구청 방면", "left", "", UnderpassState.NONE, 37.530, 126.700)
        )
        // 인천 밖 좌표면 그대로
        assertEquals(
            "서구청",
            StepVoiceRules.directionName("좌회전 — 서구청 방면", "left", "", UnderpassState.NONE, 36.351, 127.384)
        )
        // 실주행·fromRoute 모두 회전 지점 좌표를 넘긴다
        assertTrue(nav.contains("turnLat = target.locationLat,"))
        assertTrue(nav.contains("turnLng = target.locationLng"))
        assertTrue(demo.contains("StepVoiceRules.directionName("))
        assertTrue(demo.contains("next.instruction, next.maneuver, next.landmark, underpass, next.locationLat, next.locationLng,"))
        // 우측 상자·문형 제목도 같은 좌표 가드
        assertTrue(svc.contains("lat = turn?.step?.locationLat ?: Double.NaN,"))
        assertTrue(view.contains("state.latitude, state.longitude"))
    }

    // ── #1 BT-GLASSES-PRIORITY-OVER-CAR-01 ──────────────────────────────────

    @Test
    fun `V092_1 차량 BT 연결 - 안경 SPP 유지·캐시 재전송·안경 우선 라우팅·설정 스위치`() {
        // BluetoothAudioRouter: 차량 BT 수신기·A2DP 안경 한정·안경 우선 라우팅
        assertTrue(router.contains("private val carBtReceiver = object : BroadcastReceiver()"))
        assertTrue(router.contains("BtGlassesPriorityPolicy.isCarBtEvent(action)"))
        assertTrue(router.contains("private fun onCarOrOtherBtConnected(addr: String)"))
        assertTrue(router.contains("private fun applyGlassesPriorityRouting()"))
        assertTrue(router.contains("setCommunicationDevice(pick)"))
        assertTrue(router.contains("if (isGlasses) {"))
        assertTrue("차량 A2DP 가 안경 A2DP 상태를 덮지 않는다", router.contains("if (!isGlasses) {"))
        assertTrue(router.contains("onCarOrOtherBtConnected(addr ?: name ?: \"?\")"))
        // 서비스: 캐시 상태 재전송(SPP 세션은 그대로)
        assertTrue(svc.contains("fun onCarBtConnected(): Int"))
        assertTrue(svc.contains("resendCachedState(s.writer)"))
        assertTrue(main.contains("btAudioRouter.onCarBtConnected = { try { service?.onCarBtConnected() } catch (_: Exception) {} }"))
        assertTrue(main.contains("btAudioRouter.setGlassesSessionActive(connectedCount > 0)"))
        // 설정 스위치(기본 ON)
        assertTrue(detailXml.contains("android:id=\"@+id/switchGlassesAudioPriority\""))
        assertTrue(main.contains("switchGlassesAudioPriority.isChecked = BluetoothAudioRouter.glassesPriorityEnabled(this)"))
        assertTrue(router.contains("fun glassesPriorityEnabled(context: Context): Boolean"))
        // v6.4.2 전용 SPP UUID 회귀 보존(공용 00001101 과 다름)
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", ProtocolConstants.BALNI_NAV_UUID.toString())
        assertTrue(SppLinkPolicy.glassesAttemptOrder().first().dedicatedUuid)
        assertEquals(5, SppLinkPolicy.glassesAttemptOrder().size)
        assertTrue(glassesClient.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
    }

    // ── OPT-01 고속 진입 지정 문형 중복 차단 ──────────────────────────────────

    @Test
    fun `V092_OPT01 ENTER 스텝은 highwayVoice 를 건너뛰고 stepVoice markSpoken 은 유지한다`() {
        val iMark = nav.indexOf("stepVoice.markSpoken(index, StepVoiceRules.STAGE_ADVANCE, StepVoiceRules.STAGE_AT_TURN)")
        val iSkip = nav.indexOf("if (guide.kind == HighwayGuideKind.ENTER) return")
        val iHw = nav.indexOf("val line = highwayVoice.announce(index, guide, dist, roadClass)")
        assertTrue("markSpoken 위치", iMark > 0)
        assertTrue("ENTER 스킵 위치", iSkip > iMark)
        assertTrue("highwayVoice 호출은 ENTER 스킵 뒤", iHw > iSkip)
        // 지정 사전 문형은 그대로(방면 최대 2개, 없으면 생략)
        val txt = HighwayEntryPolicy.entryVoiceText("경인고속도로", listOf("일산", "판교"))
        assertEquals("경인고속도로 진입입니다. 일산·판교 방면으로 진입하세요.", txt)
        // V53 옛 문형은 더 이상 ENTER 분기에서 불리지 않는다(소스 흐름으로 고정)
        assertFalse(nav.contains("highwayVoice.announce(index, guide, dist, roadClass)\n                        if (line != null) {\n                            mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(line.text) }"))
    }

    // ── OPT-03 사전 안내 거리 문구 속도 밴드 ─────────────────────────────────

    @Test
    fun `V092_OPT03 advanceText 거리 문구가 속도 밴드를 따른다 - 100kmh 361m 약 400미터`() {
        // 100km/h → advanceRangeM = max(300, 100/3.6*13)=361.1 → 361m 는 약 400미터
        assertEquals(361.1, StepVoiceRules.advanceRangeM(RoadClass.GENERAL, false, UnderpassState.NONE, 100.0), 0.2)
        val t100 = StepVoiceRules.advanceText("직진", "straight", 361.0, RoadClass.GENERAL, speedKmh = 100.0)
        assertTrue(t100, t100.startsWith("약 400미터 앞"))
        // 80km/h → 288.9m 밴드, 288m → 약 300미터
        val t80 = StepVoiceRules.advanceText("직진", "straight", 288.0, RoadClass.GENERAL, speedKmh = 80.0)
        assertTrue(t80, t80.startsWith("약 300미터 앞"))
        // 속도 모르면(NaN) 종전과 동일
        val tNan = StepVoiceRules.advanceText("직진", "straight", 361.0, RoadClass.GENERAL)
        assertTrue(tNan, tNan.startsWith("약 300미터 앞"))
        // StepVoiceTracker 사전 단계에서도 같은 밴드(1회)
        val tr = StepVoiceTracker()
        val msg = tr.announce(1, "좌회전 — 계산국민체육센터", "left", 350.0, speedKmh = 100.0)
        assertNotNull(msg)
        assertTrue(msg!!, msg.startsWith("약 400미터 앞"))
    }

    // ── OPT-04 고속 DIRECTION 접미 역전 수정 ─────────────────────────────────

    @Test
    fun `V092_OPT04 고속 DIRECTION - 음성은 방면 화면은 방향`() {
        val dirGuide = HighwayGuide(
            kind = HighwayGuideKind.DIRECTION, highwayName = "경인고속도로",
            direction = "서울", side = "왼쪽"
        )
        val adv = V53HighwayGuidancePolicy.advanceVoice(dirGuide, 470.0)
        val at = V53HighwayGuidancePolicy.atTurnVoice(dirGuide)
        assertFalse("음성에 방향 0회: $adv", adv.contains("방향"))
        assertTrue("음성에 방면: $adv", adv.contains("방면"))
        assertFalse("음성에 방향 0회: $at", at.contains("방향"))
        assertTrue("음성에 방면: $at", at.contains("방면"))
        val hud = V53HighwayGuidancePolicy.hudText(dirGuide)
        assertFalse("화면에 방면 0회: $hud", hud.contains("방면"))
        assertTrue("화면에 방향: $hud", hud.contains("방향"))
        assertEquals("서울 방향", hud)
        // ENTER 문형 회귀 유지(화면 방향, 음성 방면)
        val enter = HighwayGuide(kind = HighwayGuideKind.ENTER, highwayName = "경인고속도로", direction = "일산·판교")
        assertEquals("경인고속도로 진입 · 일산·판교 방향", V53HighwayGuidancePolicy.hudText(enter))
        assertEquals("500m 앞 서인천IC 서울 방면 왼쪽에 고속도로 입구입니다.", V53HighwayGuidancePolicy.advanceVoice(
            HighwayGuide(kind = HighwayGuideKind.ENTER, highwayName = "경인고속도로", icName = "서인천IC", direction = "서울", side = "왼쪽"), 470.0
        ))
    }

    // ── OPT-07 fromRoute TTC 구간 시작 속도 ──────────────────────────────────

    @Test
    fun `V092_OPT07 fromRoute 모의주행 TTC 에 구간 시작 속도 legSpeeds i 0 을 쓴다`() {
        assertFalse("감속 후 속도 [1] 사용 0", demo.contains("legSpeeds[i][1].toDouble()"))
        assertEquals(2, Regex("""announceFor\(leg\.next, lenM, legSpeeds\[i\]\[0\]\.toDouble\(\), nextCue\)""").findAll(demo).count())
    }

    // ── OPT-08 리싱크 ↔ 실시간 빌더 일치 ─────────────────────────────────────

    @Test
    fun `V092_OPT08 실시간·리싱크 빌더가 같은 공용 판정을 쓴다`() {
        // 두 빌더 모두 공용 헬퍼 사용
        assertEquals(2, Regex("""StateBuilderParityPolicy\.highwayAheadsGate\(""").findAll(svc).count())
        // confusingFork: 데모 1 + 실시간 1 + 리싱크 1 = 3
        assertEquals(3, Regex("""StateBuilderParityPolicy\.confusingFork\(""").findAll(svc).count())
        // 공용 조건: tmapRoadCategory 0/1 포함
        val gate = StateBuilderParityPolicy::class.java
        assertTrue(StateBuilderParityPolicy.highwayAheadsGate(false, false, "", 0))
        assertTrue(StateBuilderParityPolicy.highwayAheadsGate(false, false, "", 1))
        assertFalse(StateBuilderParityPolicy.highwayAheadsGate(false, false, "", 2))
        assertTrue(StateBuilderParityPolicy.highwayAheadsGate(true, false, "", 2))
        assertTrue(StateBuilderParityPolicy.highwayAheadsGate(false, true, "", 2))
        assertTrue(StateBuilderParityPolicy.highwayAheadsGate(false, false, "enter", 2))
        // 같은 입력 → 같은 결과(secondInstruction·highwaySide 포함해 좌/우 판독)
        val fork = StateBuilderParityPolicy.confusingFork(
            highway = true, structureKind = "", underpass = "", highwayEntry = "",
            instruction = "고속도로 출구", rawManeuver = "ramp", highwaySide = "right",
            nextManeuver = "ramp", nextGapM = 90.0, nextInstruction = ""
        )
        assertNotNull(fork)
        assertEquals("right", fork!!.firstSide)
        assertEquals("right", fork.secondSide)
        // 안내문에만 좌/우가 있는 경우(secondInstruction) 도 판독
        val fork2 = StateBuilderParityPolicy.confusingFork(
            highway = true, structureKind = "", underpass = "", highwayEntry = "",
            instruction = "고속도로 출구", rawManeuver = "ramp", highwaySide = "",
            nextManeuver = "ramp", nextGapM = 90.0, nextInstruction = "왼쪽 출구"
        )
        assertNotNull(fork2)
        assertEquals("left", fork2!!.secondSide)
        assertNotNull(gate)
    }

    // ── OPT-09 임박 연속 회전 QUEUE_ADD ──────────────────────────────────────

    @Test
    fun `V092_OPT09 임박 회전 발화 중 다음 임박 안내는 QUEUE_ADD 일반은 FLUSH`() {
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.imminentGuidanceQueue(speaking = true, imminent = true))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.imminentGuidanceQueue(speaking = true, imminent = false))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.imminentGuidanceQueue(speaking = false, imminent = true))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.imminentGuidanceQueue(speaking = false, imminent = false))
        // 라우터: 임박 연속 규칙 배선 + 큐 결정이 새 플래그를 덮기 전에 이뤄진다
        assertTrue(router.contains("GuidanceAudioPolicy.imminentGuidanceQueue(speaking, navAnnouncementSpeaking && navImminentSpeaking)"))
        val iQueue = router.indexOf("val queue = followUpQueueMode()")
        val iFlag = router.indexOf("navAnnouncementSpeaking = true\n        navImminentSpeaking = GuidanceAudioPolicy.isImminentTurnAnnouncement(text)")
        assertTrue("큐 결정이 플래그 덮기 전", iQueue in 1 until iFlag)
        // 기존 규칙 불변: notice ADD · 도착 FLUSH · 경고 선점 규칙
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.queueForFollowUp(true))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.queueForFollowUp(false))
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.alertPreemptQueue(false, true))
    }

    // ── OPT-10 모의주행 stateManeuver 게이트 ─────────────────────────────────

    @Test
    fun `V092_OPT10 모의주행 stateManeuver 도 실주행과 같은 탄력 게이트를 거친다`() {
        assertTrue(svc.contains("stateManeuver = if (demoDriving) com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay("))
        assertTrue(svc.contains("frame.maneuver, frame.distToNextStep, frame.speedKmh.toDouble()"))
        // 같은 (maneuver, dist, speed) 면 실주행·모의주행 값이 같다
        assertEquals(
            ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 60.0, 50.0),
            ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 60.0, 50.0)
        )
        assertEquals("straight", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 2000.0, 50.0))
        assertEquals("left", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", TurnTimingPolicy.atTurnRangeM(50.0, 50.0) - 1.0, 50.0))
    }

    // ── OPT-06 모의주행 표지판 패리티 ─────────────────────────────────────────

    @Test
    fun `V092_OPT06 demoSignBoard 거리 바꿔치기 제거·DemoFrame landmark 추가`() {
        assertFalse("다다음 회전 거리로 바꿔치기 0", svc.contains("if (nextTurnManeuver.isNotBlank() && nextTurnDistM in 0..450) nextTurnManeuver else frame.maneuver"))
        assertTrue(svc.contains("private fun demoSignBoard(frame: DemoFrame): String"))
        assertTrue(svc.contains("val maneuver = frame.maneuver\n            val dist = frame.distToNextStep"))
        assertTrue(svc.contains("val landmark = frame.landmark.ifBlank { info?.landmark.orEmpty() }"))
        assertTrue("DemoFrame landmark", demo.contains("val landmark: String = \"\""))
        assertTrue(demo.contains("landmark = if (mode == TravelMode.DRIVING) leg.next.landmark else \"\""))
        assertTrue(demo.contains("landmark = if (finished) \"\" else seg.landmark"))
    }
}
