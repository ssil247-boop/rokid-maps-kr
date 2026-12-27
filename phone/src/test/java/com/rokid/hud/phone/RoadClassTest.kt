package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.27 **고속도로 구분** — [HighwayClassifier] 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"고속도로 구분"*
 */
class RoadClassTest {

    private fun step(
        instruction: String,
        roadName: String = "",
        roadClass: String = "",
        maneuver: String = "straight"
    ) = NavigationStep(
        instruction = instruction,
        maneuver = maneuver,
        distance = 1000.0,
        duration = 60.0,
        locationLat = 37.5,
        locationLng = 127.0,
        roadName = roadName,
        roadClass = roadClass
    )

    // ── 도로명 ─────────────────────────────────────────────────────────

    @Test
    fun `고속도로 이름을 고속도로로 본다`() {
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("경부고속도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("서해안고속도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("수도권제1순환고속도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("인천공항고속도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("자동차전용도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("강변북로"))
    }

    @Test
    fun `일반도로 이름은 일반도로로 본다`() {
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromRoadName("인주대로"))
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromRoadName("만수로"))
        // '중앙'·'호남' 같은 글자만으로 고속도로로 잘못 잡지 않는다
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromRoadName("중앙대로"))
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromRoadName("호남로"))
        // 이름이 없으면 판단하지 않는다(앞뒤 스텝으로 보완)
        assertNull(HighwayClassifier.fromRoadName(""))
    }

    // ── TMAP roadType ──────────────────────────────────────────────────

    @Test
    fun `TMAP 도로 종류를 해석한다`() {
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromTmapRoadType("고속도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromTmapRoadType("도시고속도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromTmapRoadType("자동차전용도로"))
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromTmapRoadType("일반도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromTmapRoadType("0"))
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromTmapRoadType("2"))
        assertNull(HighwayClassifier.fromTmapRoadType("알수없음"))
        assertNull(HighwayClassifier.fromTmapRoadType(""))
    }

    // ── 안내문구 ───────────────────────────────────────────────────────

    @Test
    fun `고속도로 진입 출구 안내문구`() {
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromInstruction("고속도로 진입 — 경부고속도로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromInstruction("고속도로 출구 — 판교IC"))
        assertNull(HighwayClassifier.fromInstruction("우회전 — 만수사거리"))
        // 시설 이름만으로는 고속도로로 보지 않는다(일반도로의 IC 오인 방지)
        assertNull(HighwayClassifier.fromInstruction("직진 — 인천IC방면"))
        assertNull(HighwayClassifier.fromInstruction(""))
    }

    // ── 스텝·구간 판정 ─────────────────────────────────────────────────

    @Test
    fun `스텝의 도로 구분 근거를 우선순위로 읽는다`() {
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.classifyStep(step("직진", roadClass = "highway")))
        assertEquals(RoadClass.GENERAL, HighwayClassifier.classifyStep(step("직진", roadName = "인주대로")))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.classifyStep(step("직진", roadName = "경부고속도로")))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.classifyStep(step("고속도로 진입")))
        assertNull(HighwayClassifier.classifyStep(step("직진")))
        assertNull(HighwayClassifier.classifyStep(null))
    }

    @Test
    fun `램프처럼 도로명이 번 스텝은 지나온 스텝의 구분을 이어 받는다`() {
        val steps = listOf(
            step("출발 — 서울", roadName = "경부고속도로"),
            step("고속도로 출구 — 판교IC", maneuver = "ramp"),
            step("직진"),
            step("우회전 — 낙생로", roadName = "낙생로"),
            step("목적지 도착", maneuver = "arrive")
        )
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.roadClassAt(steps, 0))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.roadClassAt(steps, 1))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.roadClassAt(steps, 2)) // 도로명 없는 스텝
        assertEquals(RoadClass.GENERAL, HighwayClassifier.roadClassAt(steps, 3))
        assertEquals("경부고속도로", HighwayClassifier.roadNameAt(steps, 2))
        assertEquals("낙생로", HighwayClassifier.roadNameAt(steps, 3))
        assertEquals(RoadClass.GENERAL, HighwayClassifier.roadClassAt(emptyList(), 0))
    }

    // ── 제한속도 보정 ──────────────────────────────────────────────────

    @Test
    fun `고속도로에서는 옆 일반도로 제한속도를 쓰지 않는다`() {
        // 일반도로: 조회값 그대로
        assertEquals(50, HighwayClassifier.effectiveSpeedLimitKmh(50, RoadClass.GENERAL))
        assertEquals(-1, HighwayClassifier.effectiveSpeedLimitKmh(-1, RoadClass.GENERAL))
        // 고속도로: v0.83 — 도시고속·자동차전용 50·60 실측값도 존중한다(70 미만을 100으로 덮지 않는다)
        assertEquals(60, HighwayClassifier.effectiveSpeedLimitKmh(60, RoadClass.HIGHWAY))
        assertEquals(50, HighwayClassifier.effectiveSpeedLimitKmh(50, RoadClass.HIGHWAY))
        // 30 이하(옆 골목·램프 오인)는 여전히 기본값 100
        assertEquals(100, HighwayClassifier.effectiveSpeedLimitKmh(30, RoadClass.HIGHWAY))
        assertEquals(100, HighwayClassifier.effectiveSpeedLimitKmh(-1, RoadClass.HIGHWAY))
        // 고속도로 실제 값(80~130)은 그대로
        assertEquals(80, HighwayClassifier.effectiveSpeedLimitKmh(80, RoadClass.HIGHWAY))
        assertEquals(110, HighwayClassifier.effectiveSpeedLimitKmh(110, RoadClass.HIGHWAY))
        assertEquals(HighwayClassifier.HIGHWAY_DEFAULT_SPEED_LIMIT_KMH, 100)
    }

    @Test
    fun `제한속도 90 이상은 고속도로 힌트`() {
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromSpeedLimit(100))
        assertNull(HighwayClassifier.fromSpeedLimit(60))
    }

    @Test
    fun `음성 안내 거리는 도로 구분과 분기에 따로 정해진다`() {
        val g = HighwayClassifier.voiceDistances(RoadClass.GENERAL, false)
        assertEquals(300.0, g.advanceM, 0.001)
        assertEquals(50.0, g.atTurnM, 0.001)
        val h = HighwayClassifier.voiceDistances(RoadClass.HIGHWAY, false)
        assertEquals(500.0, h.advanceM, 0.001)
        assertEquals(150.0, h.atTurnM, 0.001)
        val f = HighwayClassifier.voiceDistances(RoadClass.HIGHWAY, true)
        assertEquals(1000.0, f.advanceM, 0.001)
        assertEquals(150.0, f.atTurnM, 0.001)
    }

    @Test
    fun `도로 구분 키 왕복 변환`() {
        assertEquals(RoadClass.HIGHWAY, RoadClass.fromKey("highway"))
        assertEquals(RoadClass.HIGHWAY, RoadClass.fromKey(" HIGHWAY "))
        assertEquals(RoadClass.GENERAL, RoadClass.fromKey("general"))
        assertNull(RoadClass.fromKey(""))
        assertNull(RoadClass.fromKey("x"))
        assertTrue(RoadClass.HIGHWAY.isHighway)
        assertFalse(RoadClass.GENERAL.isHighway)
        assertEquals("고속도로", RoadClass.HIGHWAY.labelKo)
    }
}
