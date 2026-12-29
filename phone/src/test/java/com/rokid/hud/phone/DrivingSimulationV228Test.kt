package com.rokid.hud.phone

import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.protocol.LaneInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v2.28 **지하차도·차선·고속도로 진입** 단위 테스트.
 *
 * 사용자 요청(2026-12-18, 실주행 후):
 *  - *"지하차도로 들어가는지 우측 옆길로 가는지 안내"*
 *  - *"좌우회전시 하단 모드시 좌우회전 표시 옆에 차선 안내박스 표시"*
 *  - *"서인천IC 처럼 고속도로 입구 병행 구간에서 고속도로 진입 주의"*
 *
 * 근거는 **TMAP 공식 코드표**(turnType 119 지하차도 · 123 지하차도옆 · 101~103 고속도로 입구,
 * LineString facilityType 4 지하도로)와 **OSM 공개 데이터**(tunnel·layer·motorway_link)다.
 */
class DrivingSimulationV228Test {

    private fun step(
        instruction: String,
        maneuver: String,
        turnType: Int = 0,
        facilityKind: String = "",
        facilityName: String = "",
        roadClass: String = "",
        lanes: List<LaneInfo> = emptyList()
    ) = NavigationStep(
        instruction = instruction,
        maneuver = maneuver,
        distance = 300.0,
        duration = 30.0,
        locationLat = 37.4563,
        locationLng = 126.7052,
        roadClass = roadClass,
        turnType = turnType,
        facilityKind = facilityKind,
        facilityName = facilityName,
        lanes = lanes
    )

    // ── 1. 지하차도 vs 우측 옆길 ──────────────────────────────────────────

    @Test
    fun `TMAP 공식 turnType 으로 지하차도 진입과 옆길을 가른다`() {
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.fromTurnType(119))
        assertEquals(UnderpassState.SIDE, UnderpassClassifier.fromTurnType(123))
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.fromTurnType(130))
        // 고가도로·고가도로옆·터널·교량은 지하차도가 아니다
        for (code in listOf(120, 124, 121, 122)) {
            assertEquals("turnType=$code", UnderpassState.NONE, UnderpassClassifier.fromTurnType(code))
        }
    }

    @Test
    fun `안내문구로도 진입과 옆길을 가른다`() {
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.fromText("지하차도 — 문학지하차도"))
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.fromText("지하차도 진입 — 서인천"))
        assertEquals(UnderpassState.SIDE, UnderpassClassifier.fromText("지하차도옆 — 문학지하차도"))
        assertEquals(UnderpassState.SIDE, UnderpassClassifier.fromText("지하차도 옆길"))
        assertEquals(UnderpassState.NONE, UnderpassClassifier.fromText("고가도로 옆길"))
        assertEquals(UnderpassState.NONE, UnderpassClassifier.fromText("터널"))
        assertEquals(UnderpassState.NONE, UnderpassClassifier.fromText("우회전 — 만수사거리"))
    }

    @Test
    fun `LineString facilityType 4 는 지하 구간이다`() {
        assertTrue(UnderpassClassifier.isUnderpassFacility("4"))
        assertTrue(UnderpassClassifier.isUnderpassFacility("지하도로"))
        assertTrue(UnderpassClassifier.isUnderpassFacility("13"))
        assertFalse(UnderpassClassifier.isUnderpassFacility("0"))
        assertFalse(UnderpassClassifier.isUnderpassFacility("2"))
        assertEquals("underpass", UnderpassClassifier.facilityKind("4"))
        assertEquals("tunnel", UnderpassClassifier.facilityKind("2"))
        assertEquals("overpass", UnderpassClassifier.facilityKind("3"))
        assertEquals("bridge", UnderpassClassifier.facilityKind("1"))
        assertEquals("", UnderpassClassifier.facilityKind("0"))
    }

    @Test
    fun `스텝 하나의 지하차도 상태와 이름`() {
        val enterStep = step("지하차도 — 문학지하차도", "straight", turnType = 119, facilityName = "문학지하차도")
        assertEquals(UnderpassState.ENTER, UnderpassClassifier.classifyStep(enterStep))
        assertEquals("문학지하차도", UnderpassClassifier.underpassName(enterStep))
        assertEquals("문학지하차도 진입", UnderpassClassifier.badgeText(UnderpassState.ENTER, "문학지하차도"))
        assertEquals("지하차도 우측 옆길", UnderpassClassifier.badgeText(UnderpassState.SIDE))
        assertEquals("지하차도 좌측 옆길", UnderpassClassifier.badgeText(UnderpassState.SIDE_LEFT))
        // 일반 회전 스텝은 지하차도와 무관
        assertEquals(UnderpassState.NONE, UnderpassClassifier.classifyStep(step("우회전 — 만수사거리", "right")))
        assertEquals("", UnderpassClassifier.badgeText(UnderpassState.NONE))
    }

    @Test
    fun `지하차도가 오른쪽에 있으면 우측 옆길 왼쪽이면 좌측 옆길`() {
        // 북쪽(0도)으로 가는데 지하차도가 동쪽(90도) → 오른쪽
        assertEquals(UnderpassState.SIDE, UnderpassClassifier.sideFromBearings(0.0, 90.0))
        assertEquals(UnderpassState.SIDE, UnderpassClassifier.sideFromBearings(350.0, 30.0))
        // 서쪽(270도) → 왼쪽
        assertEquals(UnderpassState.SIDE_LEFT, UnderpassClassifier.sideFromBearings(0.0, 270.0))
        assertEquals(UnderpassState.SIDE_LEFT, UnderpassClassifier.sideFromBearings(10.0, 340.0))
    }

    @Test
    fun `지하차도 옆길 음성은 두 단계로 읽는다`() {
        // 사전 안내 — 약 300미터 앞 지하차도 진입입니다.
        assertEquals(
            "약 300미터 앞 지하차도 진입입니다.",
            StepVoiceRules.advanceText("지하차도 — 문학지하차도", "straight", 300.0, RoadClass.GENERAL, false, UnderpassState.ENTER)
        )
        // 시점 안내 — 사용자 지정 문구
        assertEquals(
            "지하차도로 진입하세요.",
            StepVoiceRules.atTurnText("지하차도 — 문학지하차도", "straight", UnderpassState.ENTER)
        )
        // v0.89 (#5·#16): 시점 안내에서도 좌/우를 복원한다 — HUD 배지(`지하차도 우측 옆길`)와 동기
        assertEquals(
            "지하차도 우측 옆길입니다.",
            StepVoiceRules.atTurnText("지하차도옆", "straight", UnderpassState.SIDE)
        )
        assertEquals(
            "지하차도 좌측 옆길입니다.",
            StepVoiceRules.atTurnText("지하차도옆", "straight", UnderpassState.SIDE_LEFT)
        )
        // 옆길 사전 안내는 좌/우를 구분한다
        assertEquals(
            "약 300미터 앞 지하차도 우측 옆길입니다.",
            StepVoiceRules.advanceText("지하차도옆", "straight", 300.0, RoadClass.GENERAL, false, UnderpassState.SIDE)
        )
        // 직진 스텝이라도 지하차도면 방향전환으로 본다
        // v3.6: 명시적 직진 스텝도 `직진입니다.` 를 읽으므로 방향 안내 대상이다.
        assertTrue(StepVoiceRules.isGuidanceTurn("straight"))
        assertFalse(StepVoiceRules.isGuidanceTurn("depart"))
        assertTrue(StepVoiceRules.isGuidanceTurn("straight", UnderpassState.ENTER))
        assertTrue(StepVoiceRules.isGuidanceTurn("straight", UnderpassState.SIDE))
    }

    @Test
    fun `지하차도 진입 주행 시뮬레이션 - 사전과 시점 딱 두 번`() {
        val tracker = StepVoiceTracker()
        val spoken = ArrayList<String>()
        // 500m → 320m → 280m → 120m → 95m → 60m 순으로 접근
        for (dist in listOf(500.0, 320.0, 280.0, 120.0, 95.0, 60.0)) {
            tracker.announce(
                index = 1,
                instruction = "지하차도 — 문학지하차도",
                maneuver = "straight",
                distM = dist,
                roadClass = RoadClass.GENERAL,
                fork = false,
                underpass = UnderpassState.ENTER
            )?.let { spoken.add(it) }
        }
        assertEquals(
            listOf("약 300미터 앞 지하차도 진입입니다.", "지하차도로 진입하세요."),
            spoken
        )
        // 옆길은 100m 안에서 시점 안내
        assertEquals(
            StepVoiceRules.Stage.AT_TURN,
            StepVoiceRules.stageFor(95.0, RoadClass.GENERAL, false, UnderpassState.SIDE)
        )
        assertEquals(
            StepVoiceRules.Stage.ADVANCE,
            StepVoiceRules.stageFor(280.0, RoadClass.GENERAL, false, UnderpassState.SIDE)
        )
        assertTrue(StepVoiceRules.stageFor(320.0, RoadClass.GENERAL, false, UnderpassState.SIDE) == null)    }

    @Test
    fun `OSM 지하차도 근접으로 옆길을 판정한다`() {
        val feature = RoadFeature(
            underpassDistM = 40.0,
            underpassName = "문학지하차도",
            underpassBearingDeg = 90.0,
            underpassLat = 37.4563,
            underpassLng = 126.7062
        )
        // 북쪽으로 가는데 지하차도가 동쪽 → 우측 옆길
        assertEquals(UnderpassState.SIDE, RoadFeatureClient.underpassSide(feature, 0.0))
        assertEquals(UnderpassState.SIDE_LEFT, RoadFeatureClient.underpassSide(feature, 180.0))
        // 방위를 모르면 우측으로 본다(한국 지하차도 옆길의 일반적 배치)
        assertEquals(UnderpassState.SIDE, RoadFeatureClient.underpassSide(null, 0.0))
    }

    // ── 2. 좌·우회전 차선 박스 ────────────────────────────────────────────

    @Test
    fun `차선 자료가 없으면 한국 표준 기본값을 쓴다`() {
        // v5.7: 차선 자료가 없을 때 좌회전은 1칸만 강조한다
        assertEquals(listOf("L", "-", "-", "-"), LaneGuidePolicy.laneCells("left", emptyList()))
        assertEquals(listOf("-", "-", "-", "R"), LaneGuidePolicy.laneCells("right", emptyList()))
        assertEquals(listOf("U", "-", "-", "-"), LaneGuidePolicy.laneCells("uturn", emptyList()))
        // 직진·분기는 차선 박스를 띄우지 않는다
        assertTrue(LaneGuidePolicy.laneCells("straight", emptyList()).isEmpty())
        assertTrue(LaneGuidePolicy.laneCells("fork", emptyList()).isEmpty())
        assertFalse(LaneGuidePolicy.showsForManeuver("straight"))
        assertTrue(LaneGuidePolicy.showsForManeuver("slight_left"))
    }

    @Test
    fun `OSM turn lanes 가 있으면 그 차선을 그대로 쓴다`() {
        val lanes = listOf(
            LaneInfo(listOf("left"), valid = true),
            LaneInfo(listOf("left", "straight"), valid = true),
            LaneInfo(listOf("straight"), valid = false),
            LaneInfo(listOf("right"), valid = false)
        )
        // v3.6: 겸용 차선(좌회전+직진)은 복합 코드 `SL`(↑↰)로 보존한다.
        assertEquals(listOf("L", "SL", "-", "-"), LaneGuidePolicy.laneCells("left", lanes))
        assertEquals("1·2차선", LaneGuidePolicy.label(LaneGuidePolicy.laneCells("left", lanes)))
        assertEquals(2, LaneGuidePolicy.usableCount(LaneGuidePolicy.laneCells("left", lanes)))

        // 우회전 — 끝차로만 유효
        val rightLanes = listOf(
            LaneInfo(listOf("straight"), valid = false),
            LaneInfo(listOf("straight"), valid = false),
            LaneInfo(listOf("right"), valid = true)
        )
        assertEquals(listOf("-", "-", "R"), LaneGuidePolicy.laneCells("right", rightLanes))
    }

    @Test
    fun `차선 코드는 프로토콜 문자열로 오간다`() {
        val cells = LaneGuidePolicy.laneCells("left", emptyList())
        assertEquals("L,-,-,-", LaneGuidePolicy.encode(cells))
        assertEquals(cells, LaneGuidePolicy.parse("L,-,-,-"))
        assertEquals(cells, LaneGuidePolicy.parse(" l , - , x , - "))
        assertTrue(LaneGuidePolicy.parse("").isEmpty())
        // 최대 5칸까지만
        assertEquals(5, LaneGuidePolicy.parse("L,L,L,L,L,L").size)
        // 글자
        assertEquals("\u21B0", LaneGuidePolicy.glyph("L"))
        assertEquals("\u21B1", LaneGuidePolicy.glyph("R"))
        assertEquals("\u21B6", LaneGuidePolicy.glyph("U"))
        assertEquals("", LaneGuidePolicy.glyph("-"))
    }

    @Test
    fun `차선이 여섯 개면 우회전은 끝차로가 보이게 자른다`() {
        val six = (1..6).map { LaneInfo(listOf("straight", "right"), valid = true) }
        val cells = LaneGuidePolicy.laneCells("right", six)
        assertEquals(5, cells.size)
        // v3.6: 직진+우회전 겸용 차선은 `SR` 복합 코드(↑↱)
        assertEquals("SR", cells.last())
        val leftSix = (1..6).map { LaneInfo(listOf("left"), valid = true) }
        val leftCells = LaneGuidePolicy.laneCells("left", leftSix)
        assertEquals(5, leftCells.size)
        assertEquals("L", leftCells.first())
    }

    // ── 3. 고속도로 진입 / 진입 주의 ──────────────────────────────────────

    @Test
    fun `TMAP 공식 turnType 으로 고속도로 진입을 잡는다`() {
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromTurnType(101))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromTurnType(103))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromTurnType(112))
        // 출구 코드는 진입이 아니다
        assertEquals(HighwayEntryState.NONE, HighwayEntryPolicy.fromTurnType(104))
        assertEquals(HighwayEntryState.NONE, HighwayEntryPolicy.fromTurnType(116))
    }

    @Test
    fun `안내문구로 진입과 주의를 가른다`() {
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("고속도로 진입 — 서인천IC"))
        assertEquals(HighwayEntryState.ENTER, HighwayEntryPolicy.fromText("고속도로 입구"))
        assertEquals(HighwayEntryState.CAUTION, HighwayEntryPolicy.fromText("우회전 — 서인천IC"))
        assertEquals(HighwayEntryState.CAUTION, HighwayEntryPolicy.fromText("경인고속도로"))
        assertEquals(HighwayEntryState.NONE, HighwayEntryPolicy.fromText("직진 — 만수사거리"))
    }

    @Test
    fun `다음 구간이 고속도로면 진입으로 본다`() {
        val general = step("우회전 — 서인천IC", "right", roadClass = "general")
        val highwayNext = step("직진", "straight", roadClass = "highway")
        assertEquals(
            HighwayEntryState.ENTER,
            HighwayEntryPolicy.classifyStep(general, RoadClass.GENERAL, highwayNext)
        )
        // 이미 고속도로를 달리는 중이면 진입 판정을 하지 않는다
        assertEquals(
            HighwayEntryState.NONE,
            HighwayEntryPolicy.classifyStep(step("직진", "straight"), RoadClass.HIGHWAY, null)
        )
    }

    @Test
    fun `경로는 일반도로인데 옆에 램프가 있으면 진입 주의`() {
        val sideStep = step("우회전 — 서인천IC", "right", roadClass = "general")
        val stepState = HighwayEntryPolicy.classifyStep(sideStep, RoadClass.GENERAL, null)
        // 램프 180m 앞 — 300m 안이면 주의
        assertEquals(
            HighwayEntryState.CAUTION,
            HighwayEntryPolicy.resolve(stepState, 180.0, RoadClass.GENERAL, 250.0)
        )
        // 램프가 700m 멀면 주의 없음
        assertEquals(
            stepState,
            HighwayEntryPolicy.resolve(stepState, 700.0, RoadClass.GENERAL, 250.0)
        )
        // 회전이 너무 멀면(600m) 아직 주의를 띄우지 않는다
        assertEquals(
            HighwayEntryState.NONE,
            HighwayEntryPolicy.resolve(HighwayEntryState.NONE, 100.0, RoadClass.GENERAL, 600.0)
        )
        // 고속도로를 달리는 중에는 옆 램프로 주의를 띄우지 않는다
        assertEquals(
            HighwayEntryState.NONE,
            HighwayEntryPolicy.resolve(HighwayEntryState.NONE, 100.0, RoadClass.HIGHWAY, 200.0)
        )
        // 진입은 램프 거리와 무관하게 진입
        assertEquals(
            HighwayEntryState.ENTER,
            HighwayEntryPolicy.resolve(HighwayEntryState.ENTER, -1.0, RoadClass.GENERAL, 400.0)
        )
    }

    @Test
    fun `고속도로 진입·주의 문구와 음성`() {
        assertEquals("고속도로 진입", HighwayEntryPolicy.badgeText(HighwayEntryState.ENTER))
        assertEquals("", HighwayEntryPolicy.badgeText(HighwayEntryState.CAUTION))
        assertEquals("! 고속도로 진입 주의", HighwayEntryPolicy.warningText(HighwayEntryState.CAUTION))
        assertEquals("", HighwayEntryPolicy.warningText(HighwayEntryState.ENTER))
        assertEquals("고속도로 진입입니다.", HighwayEntryPolicy.voiceText(HighwayEntryState.ENTER))
        assertEquals("고속도로 진입 주의하세요.", HighwayEntryPolicy.voiceText(HighwayEntryState.CAUTION))
    }

    @Test
    fun `고속도로 진입 주의는 스텝당 한 번만 읽는다`() {
        val announced = HashSet<Int>()
        val spoken = ArrayList<String>()
        fun tick(index: Int, state: HighwayEntryState, dist: Double) {
            if (state == HighwayEntryState.CAUTION && dist <= HighwayEntryPolicy.RAMP_NEAR_M &&
                announced.add(index)
            ) {
                spoken.add(HighwayEntryPolicy.voiceText(HighwayEntryState.CAUTION))
            }
        }
        tick(4, HighwayEntryState.CAUTION, 280.0)
        tick(4, HighwayEntryState.CAUTION, 150.0)
        tick(4, HighwayEntryState.CAUTION, 40.0)
        tick(5, HighwayEntryState.CAUTION, 310.0)
        tick(5, HighwayEntryState.CAUTION, 250.0)
        assertEquals(2, spoken.size)
        assertTrue(spoken.all { it == "고속도로 진입 주의하세요." })
    }

    // ── 4. OSM 구조물 조회 해석 ───────────────────────────────────────────

    @Test
    fun `Overpass 응답에서 지하차도와 진입 램프를 찾는다`() {
        val lat = 37.4563
        val lng = 126.7052
        // 동쪽 약 60m 에 지하차도(터널) way, 동쪽 약 100m 에 motorway_link
        val underLng = lng + 60.0 / (111_320.0 * kotlin.math.cos(Math.toRadians(lat)))
        val rampLng = lng + 100.0 / (111_320.0 * kotlin.math.cos(Math.toRadians(lat)))
        val body = """
            {"elements":[
              {"type":"way","center":{"lat":$lat,"lon":$underLng},
               "tags":{"highway":"secondary","tunnel":"yes","layer":"-1","name":"문학지하차도"}},
              {"type":"way","center":{"lat":$lat,"lon":$rampLng},
               "tags":{"highway":"motorway_link"}},
              {"type":"way","center":{"lat":$lat,"lon":$rampLng},
               "tags":{"highway":"motorway","name":"경인고속도로"}}
            ]}
        """.trimIndent()
        val feature = RoadFeatureClient.parse(body, lat, lng)
        assertTrue("지하차도 거리 ${feature.underpassDistM}", abs(feature.underpassDistM - 60.0) < 3.0)
        assertEquals("문학지하차도", feature.underpassName)
        assertEquals(90.0, feature.underpassBearingDeg, 3.0)
        assertTrue("램프 거리 ${feature.rampDistM}", abs(feature.rampDistM - 100.0) < 3.0)
        assertEquals("경인고속도로", feature.motorwayName)
    }

    @Test
    fun `구조물이 없으면 거리 마이너스 하나`() {
        val feature = RoadFeatureClient.parse("""{"elements":[]}""", 37.4563, 126.7052)
        assertEquals(-1.0, feature.underpassDistM, 1e-9)
        assertEquals(-1.0, feature.rampDistM, 1e-9)
        assertFalse(feature.hasUnderpass)
        assertFalse(feature.hasRamp)
    }

    @Test
    fun `경로 진행 방위는 가장 가까운 구간 방향`() {
        val lat = 37.4563
        val lng = 126.7052
        // 북쪽으로 가는 경로 — 진행 방위 0도
        val north = listOf(
            com.rokid.hud.shared.protocol.Waypoint(lat, lng),
            com.rokid.hud.shared.protocol.Waypoint(lat + 200.0 / 111_320.0, lng)
        )
        assertEquals(0.0, RoadFeatureClient.travelBearing(north, lat, lng), 1.0)
        // 경로가 멀리 있으면 대체 방위를 쓴다
        val far = listOf(
            com.rokid.hud.shared.protocol.Waypoint(lat + 1.0, lng),
            com.rokid.hud.shared.protocol.Waypoint(lat + 1.01, lng)
        )
        assertEquals(123.0, RoadFeatureClient.travelBearing(far, lat, lng, 123.0), 1e-9)
    }

    // ── 5. 과속 띠링띠링 ─────────────────────────────────────────────────

    @Test
    fun `과속 경고음은 띠링띠링이고 예전 단조 뚜뚜와 다르다`() {
        val notes = WarningChimeSynth.overspeedWarningNotes()
        assertEquals(4, notes.size)
        assertEquals(notes[0].freqHz, notes[2].freqHz, 1e-9)
        assertEquals(notes[1].freqHz, notes[3].freqHz, 1e-9)
        assertNotEquals(notes[0].freqHz, notes[1].freqHz)
        val pcm = WarningChimeSynth.overspeedWarningPcm()
        assertTrue(pcm.size > 20_000)
        assertTrue(WarningChimeSynth.peak(pcm) < 32_000)
        // 음 사이에 실제 무음이 있어 '띠링 띠링'으로 끊어 들린다
        // v3.6:  1음 105ms → 50ms 무음 → 2음 150ms → **130ms 무음** → 3음 105ms → 50ms → 4음 210ms
        val ms = { m: Int -> WarningChimeSynth.SAMPLE_RATE * m / 1000 }
        val gapStart = ms(105) + ms(50) + ms(150)
        val gapEnd = gapStart + ms(130)
        for (i in gapStart until gapEnd) {
            assertEquals("무음 구간 샘플 $i", 0, pcm[i].toInt())
        }
        // 2음과 3음 사이가 비어 있으니 두 번 울리는 것으로 들린다
        assertTrue(gapEnd - gapStart > ms(100))
    }
}
