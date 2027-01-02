package com.rokid.hud.phone

import com.rokid.hud.shared.guide.ConfusingForkPolicy
import com.rokid.hud.shared.guide.DoubleJctPolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.SubwayHudPolicy
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import com.rokid.hud.shared.guide.WalkEventPolicy
import com.rokid.hud.shared.protocol.LaneInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.89 Wave 1 회귀 테스트 — #1 · #3 · #5(+#16) · #6 · #7 · #9 · #11 · #12.
 * 순수 정책 계산 + 소스 배선 확인. 안드로이드 런타임·실기기 없이 JVM 에서 돈다.
 */
class V089Wave1Test {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일 없음: $relative")
    }

    private fun lane(vararg dirs: String, valid: Boolean = true) = LaneInfo(dirs.toList(), valid)

    // ── #1 LANE-REAL-ARROW-DIRECTION-01 ──

    @Test
    fun `V089_1 4차선 좌회전은 실제 차선 방향 그대로 L S S R 을 돌려준다`() {
        val lanes = listOf(lane("left"), lane("straight"), lane("straight"), lane("right"))
        val cells = LaneGuidePolicy.laneCellsExact("left", lanes).cells
        assertEquals(listOf("L", "S", "S", "R"), cells)
        // 강조(추천)는 좌회전 가능 차선만 — 비추천 차선은 원본 방향을 유지한다
        assertEquals(listOf("L", "-", "-", "-"), LaneGuidePolicy.emphasizeCells(cells, "left"))
        assertEquals(listOf(1), LaneGuidePolicy.recommendedLaneNumbers(LaneGuidePolicy.emphasizeCells(cells, "left")))
        // 비추천 차선도 원본 방향 코드(강조 여부는 별도) — 직진으로 덮지 않는다
        assertEquals("S", LaneGuidePolicy.normalizeCell(cells[1]))
        assertEquals("R", LaneGuidePolicy.normalizeCell(cells[3]))
    }

    @Test
    fun `V089_1 실데이터가 없으면 추측 기본 차선을 만들지 않는다`() {
        assertTrue(LaneGuidePolicy.laneCellsExact("left", emptyList()).cells.isEmpty())
        assertTrue(LaneGuidePolicy.laneCellsExact("right", emptyList()).cells.isEmpty())
        assertTrue(LaneGuidePolicy.laneCellsExact("straight", emptyList()).cells.isEmpty())
        // 이번 회전에 쓸 수 있는 차선이 실제 자료에 없으면 표시하지 않는다
        val straightOnly = listOf(lane("straight"), lane("straight"))
        assertTrue(LaneGuidePolicy.laneCellsExact("right", straightOnly).cells.isEmpty())
    }

    @Test
    fun `V089_1 장제로 교차로 4차선 우회전 보정은 유지된다`() {
        // 2026-12-29 11:03 음성제보 CorrectLane — lat 37.53811, lng 126.73484, 4차선 → R
        val override = UserLaneOverride(37.53811, 126.73484, 4, "R")
        val applied = UserLaneOverrideStore.apply(emptyList(), LaneGuidePolicy.DEFAULT_LANES, listOf(override))
        assertEquals(listOf("-", "-", "-", "R"), applied)
        // 좌회전 안내에서 4차선 R 은 강조(추천)가 아니라 흐린 원본 화살표로 그려진다
        assertEquals("-", LaneGuidePolicy.emphasizedCell(applied[3], "left"))
        assertEquals("R", LaneGuidePolicy.normalizeCell(applied[3]))
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("overrides.isNotEmpty()"))
        assertTrue(nav.contains("UserLaneOverrideStore.apply(baseCells, totalLanes, overrides)"))
        assertTrue(nav.contains("LaneGuidePolicy.laneCellsExact(step.maneuver, lanes).cells"))
    }

    @Test
    fun `V089_1 OSRM 차선 빈 칸은 자리를 보존한다`() {
        val osrm = repoFile("phone/src/main/java/com/rokid/hud/phone/OsrmClient.kt").readText()
        assertFalse(osrm.contains("if (dirs.isEmpty()) continue"))
        assertTrue(osrm.contains("out.add(LaneInfo(dirs, lane.optBoolean(\"valid\", true)))"))
    }

    // ── #3 RIGHT-PANEL-DIRECTION-TEXT-01 ──

    @Test
    fun `V089_3 화면은 항상 방향 음성은 방면 접미만 다르다`() {
        assertEquals("롯데마트 방향", TurnDirectionLabelPolicy.screenLabel("좌회전 — 롯데마트", "봉오대로"))
        assertEquals("봉오대로 방향", TurnDirectionLabelPolicy.screenLabel("좌회전", "봉오대로"))
        assertEquals("삼산경찰서 방향", TurnDirectionLabelPolicy.screenLabel("우회전", "", "삼산경찰서"))
        assertEquals("롯데마트", TurnDirectionLabelPolicy.voiceName("좌회전 — 롯데마트", "봉오대로"))
        // v0.96 (#1·#4): 교차로 위치명(사거리)은 방면 후보에서 빠지고 도로명이 먼저
        assertEquals("봉오대로", TurnDirectionLabelPolicy.label("가정역 사거리에서 좌회전", "봉오대로"))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("TurnDirectionLabelPolicy.screenLabel("))
        assertTrue(view.contains("TurnDirectionLabelPolicy.toScreen(lbl.text)"))
    }

    // ── #5 + #16 VOICE-GUIDANCE-STANDARD-PHRASING-01 ──

    @Test
    fun `V089_5 거리 말머리 방면 좌우 동작 순서로 읽는다`() {
        assertEquals(
            "약 300미터 앞 만수사거리 방면으로 좌회전입니다.",
            StepVoiceRules.advanceText("좌회전 — 만수사거리", "left", 300.0, RoadClass.GENERAL, false, UnderpassState.NONE, "만수사거리")
        )
        assertEquals(
            "잠시 후 만수사거리 방면으로 좌회전입니다.",
            StepVoiceRules.atTurnText("좌회전 — 만수사거리", "left", UnderpassState.NONE, "만수사거리")
        )
        // 방면 지명이 없으면 기존 문구 그대로(지어내지 않는다)
        assertEquals(
            "약 300미터 앞 좌회전입니다.",
            StepVoiceRules.advanceText("좌회전", "left", 300.0, RoadClass.GENERAL)
        )
        assertEquals("좌회전입니다.", StepVoiceRules.atTurnText("좌회전", "left"))
    }

    @Test
    fun `V089_5 비보호 좌회전과 분기 후 합류는 표준 문구로 읽는다`() {
        assertEquals(
            "약 300미터 앞 비보호 좌회전입니다.",
            StepVoiceRules.advanceText("비보호 좌회전 — 시청앞", "left", 300.0, RoadClass.GENERAL)
        )
        assertEquals(
            "약 300미터 앞 양쪽으로 갈라진 후 다시 만나는 도로입니다.",
            StepVoiceRules.advanceText("합류", "merge", 300.0, RoadClass.GENERAL)
        )
        assertEquals(
            "잠시 후 양쪽으로 갈라진 후 다시 만나는 도로입니다.",
            StepVoiceRules.atTurnText("합류", "merge")
        )
    }

    @Test
    fun `V089_16 지하차도 옆길 좌우와 고속 출구 시점 문구를 복원한다`() {
        assertEquals("지하차도 우측 옆길입니다.", UnderpassClassifier.atTurnVoice(UnderpassState.SIDE))
        assertEquals("지하차도 좌측 옆길입니다.", UnderpassClassifier.atTurnVoice(UnderpassState.SIDE_LEFT))
        assertEquals(
            "잠시 후 만수 방면 지하차도 우측 옆길입니다.",
            UnderpassClassifier.atTurnVoice(UnderpassState.SIDE, "만수")
        )
        assertEquals(
            "약 300미터 앞 만수 방면 지하차도로 진입하세요.",
            StepVoiceRules.advanceText("지하차도 — 만수", "straight", 300.0, RoadClass.GENERAL, false, UnderpassState.ENTER, "만수")
        )
        val exit = HighwayGuide(
            kind = HighwayGuideKind.EXIT,
            highwayName = "경인고속도로", icName = "신월IC", direction = "서울", side = "왼쪽"
        )
        assertTrue(V53HighwayGuidancePolicy.atTurnVoice(exit).endsWith("고속도로 출구입니다."))
        assertFalse(V53HighwayGuidancePolicy.atTurnVoice(exit).endsWith("도로입니다."))
    }

    // ── #6 FORK-SIDE-FROM-INSTRUCTION-01 ──

    @Test
    fun `V089_6 TMAP ramp fork 좌우를 안내문에서 판독한다`() {
        assertEquals("right", DoubleJctPolicy.sideOf("ramp", "오른쪽 고속도로 출구 — 신월IC"))
        assertEquals("left", DoubleJctPolicy.sideOf("fork", "왼쪽 고속도로 출구 — 신월IC"))
        assertEquals("", DoubleJctPolicy.sideOf("ramp", "고속도로 출구"))
        val jct = DoubleJctPolicy.build(
            highway = true,
            firstManeuver = "ramp", firstDistM = 350.0, firstInstruction = "오른쪽 고속도로 출구 — 42번 출구",
            secondManeuver = "fork", secondInstruction = "왼쪽 고속도로 출구 — 43번 출구",
            gapM = 180.0
        )
        assertNotNull(jct)
        assertEquals("right", jct!!.firstSide)
        assertEquals("left", jct.secondSide)
        assertEquals("42번 출구", jct.firstLabel)
        assertEquals("43번 출구", jct.secondLabel)
    }

    @Test
    fun `V089_6 confusingFork 도 ramp fork 좌우와 HighwayGuide side 로 판정한다`() {
        val c = ConfusingForkPolicy.detect(
            highway = true, structureKind = "", underpass = "", highwayEntry = "",
            instruction = "오른쪽 고속도로 출구 — 신월IC", firstManeuver = "ramp",
            secondManeuver = "fork", gapM = 90.0, secondInstruction = "왼쪽 고속도로 출구 — 신월IC"
        )
        assertNotNull(c)
        assertEquals("right", c!!.firstSide)
        assertEquals("left", c.secondSide)
        val c2 = ConfusingForkPolicy.detect(
            highway = true, structureKind = "", underpass = "", highwayEntry = "",
            instruction = "고속도로 출구", firstManeuver = "ramp",
            secondManeuver = "ramp", gapM = 90.0, secondInstruction = "", highwaySide = "right"
        )
        assertNotNull(c2)
        assertEquals("right", c2!!.secondSide)
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("StateBuilderParityPolicy.confusingFork("))
        assertTrue(svc.contains("highwaySide = highwaySideKey(highwayGuide)"))
        assertTrue(svc.contains("nextInstruction = nextTurnInstruction"))
    }

    // ── #7 TOLL-VOICE-NOT-NOTICE-01 ──

    @Test
    fun `V089_7 톨게이트는 거리 말머리 2단계로 읽고 notice 경로를 쓰지 않는다`() {
        val s1 = TollFarePolicy.stage1Speech(480, "인천요금소", VehicleClassCompat.EV, 2100, TollFareSource.DISTANCE_ESTIMATE)
        assertTrue(s1.startsWith("400미터 앞 인천톨게이트가 있습니다."))
        assertTrue(s1.contains("2,100원"))
        val s2 = TollFarePolicy.stage2Speech(190, "인천요금소")
        assertTrue(s2.startsWith("100미터 앞 인천톨게이트입니다."))
        assertTrue(s2.contains("하이패스"))
        val tracker = TollgateTracker()
        val gate = TollGate("k", "인천톨게이트", 37.5, 126.7, fromRoute = true)
        assertEquals("far", tracker.stageFor(gate.key, 450))
        assertNull("같은 게이트 1단계는 1회만", tracker.stageFor(gate.key, 430))
        assertEquals("near", tracker.stageFor(gate.key, 180))
        assertNull("같은 게이트 2단계도 1회만", tracker.stageFor(gate.key, 120))
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertFalse(svc.contains("TollFarePolicy.speechWithSource(approach.gate.name"))
        assertTrue(svc.contains("TollFarePolicy.stage1Speech(approach.distanceM, approach.gate.name"))
        assertTrue(svc.contains("TollFarePolicy.stage2Speech(approach.distanceM, approach.gate.name"))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("fitTextToWidth(text, p, r[2] - r[0], 0.72f)"))
    }

    /** 차종 enum 이름 의존을 줄이기 위한 별칭 — 실제로는 VehicleClass.ECO_EV */
    private object VehicleClassCompat {
        val EV = VehicleClass.ECO_EV
    }

    // ── #9 SUBWAY-HUD-WIRING-01 ──

    @Test
    fun `V089_9 남은 역 줄 환승 배너 열차 도착 라벨을 실제 데이터로 배선한다`() {
        assertEquals("남은 역 3개 ●●●○○", SubwayHudPolicy.remainingStopsLine(3, 5))
        assertEquals("남은 역 1개 ●○○", SubwayHudPolicy.remainingStopsLine(1, 3))
        assertEquals("환승 2호선", SubwayHudPolicy.transferLine("2호선", ""))
        assertEquals("3:30", SubwayHudPolicy.arrivalLabel(210, true))
        assertEquals("예상", SubwayHudPolicy.arrivalLabel(null, false))
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("SubwayHudPolicy.remainingStopsLine(left, stops.size - 1)"))
        assertTrue(nav.contains("SubwayHudPolicy.transferLine(rideLabel("))
        // v0.91 (#5): 지하철 도착도 HH:MM 포함 공통 문구
        assertTrue(nav.contains("TransitArrivalRules.hudText(info, hudNow)"))
    }

    // ── #11 BICYCLE-GUIDANCE-PARITY-01 ──

    @Test
    fun `V089_11 자전거는 도보식 안내와 필터를 쓰고 속도 필드는 지운다`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("travelMode == TravelMode.WALKING || travelMode == TravelMode.BICYCLE || walkingSubNav"))
        assertTrue(nav.contains("farM = farBand"))
        assertTrue(nav.contains("nowM = nowBand"))
        val filter = WalkGuidanceFilter.isWalkState(com.rokid.hud.shared.protocol.StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 4f, accuracy = 4f,
            travelMode = "bicycle", iconMode = "bicycle"
        ))
        assertTrue(filter)
        val bikeMsg = com.rokid.hud.shared.protocol.StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 4f, accuracy = 4f,
            travelMode = "bicycle", iconMode = "bicycle",
            laneTurns = "S,S", cameraDistM = 100, speedLimitKmh = 50, overSpeed = true, roadClass = "highway"
        )
        val cleaned = WalkGuidanceFilter.suppressVehicleOnly(bikeMsg)
        assertEquals(-1, cleaned.speedLimitKmh)
        assertFalse(cleaned.overSpeed)
        assertEquals("", cleaned.laneTurns)
        assertEquals("", cleaned.roadClass)
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("HudRenderPolicy.tripleMapZoomFor(state.travelMode, state.iconMode)"))
        assertTrue(view.contains("HudRenderPolicy.tripleMapScaleFor("))
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("const val TRIPLE_BIKE_MAP_ZOOM = 17"))
        assertTrue(policy.contains("const val TRIPLE_BIKE_MAP_SCALE = 0.9f"))
    }

    // ── #12 DEMO-PARITY-TOLL-UNDERPASS-TRANSIT-01 ──

    @Test
    fun `V089_12 모의주행에도 톨게이트 필드 승차 배너 내리세요 알림 지하차도 음성이 실린다`() {
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(demo.contains("val transitBoardText: String = \"\""))
        assertTrue(demo.contains("val alightAlert: String = \"\""))
        assertTrue(demo.contains("SubwayHudPolicy.alightAlert(true, left, alightName)"))
        assertTrue(demo.contains("UnderpassClassifier.classifyStep(next)"))
        assertTrue(demo.contains("StepVoiceRules.directionName("))
        assertTrue(demo.contains("roadName = next.roadName, destName = destinationName"))
        assertTrue(svc.contains("tollName = demoTollName"))
        assertTrue(svc.contains("tollFareSource = demoTollSource"))
        assertTrue(svc.contains("transitBoardText = frame.transitBoardText"))
        assertTrue(svc.contains("alightAlert = frame.alightAlert"))
        assertTrue(svc.contains("TollgateRouteSupport.gatesFromRoute(routeForToll)"))
        assertTrue(WalkEventPolicy.isCrosswalkStep("횡단보도 건너기", "straight", ""))
    }

    @Test
    fun `V089 버전은 95 와 0_89 이다`() {
        val phone = repoFile("phone/build.gradle.kts").readText()
        val glasses = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(phone.contains("versionCode = 105"))
        assertTrue(phone.contains("versionName = \"0.99\""))
        assertTrue(glasses.contains("versionCode = 105"))
        assertTrue(glasses.contains("versionName = \"0.99\""))
    }
}
