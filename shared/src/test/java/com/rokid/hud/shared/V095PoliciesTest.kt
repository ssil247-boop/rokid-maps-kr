package com.rokid.hud.shared

import com.rokid.hud.shared.guide.AheadDistancePolicy
import com.rokid.hud.shared.guide.GantrySignTextPolicy
import com.rokid.hud.shared.guide.HighwaySchematicPolicy
import com.rokid.hud.shared.guide.LaneDestinationPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.guide.RightPovPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.95 (versionCode 101) 공용 정책 테스트 — 전국 감사 시나리오 N01~N18 중 공용 정책 영역.
 *  - #1/N01·N06·N10·N14·N15: 이미 지난 IC/JC 필터(AheadDistancePolicy)
 *  - #3/N02·N03·N05·N08·N09: 출구명/방면명 SSOT · 방면 지명 출구명 제외 · 중복 제거 · 지난 출구 차단
 *  - #9/N12·N13: 지하차도 옆길·고가 아래길 POV 우선순위
 *  - #5/N16: 회전 임박 짧은 차선 + 회전 차선 강조(자료 없어도 켜짐)
 *  - #14: 차로별 노면 목적지 3칸 창
 *  - #13: 표지판 옛 명칭(서울외곽순환) 제거 · 도시 접두/고속 약칭 전국 보강
 */
class V095PoliciesTest {

    // ── #1 · #7 : 지난 항목 필터 ─────────────────────────────────────────────

    @Test
    fun `V095_1 N01 N06 N10 N14 N15 지난 IC 는 제외하고 소폭 오차만 0m 로 남긴다`() {
        // 서인천IC 를 막 지났다(signed -5m) → 아직 통과 전으로 보고 0m
        assertEquals(0.0, AheadDistancePolicy.aheadDistance(-5.0, 120.0, true)!!, 0.0)
        // 소폭 오차 여유(-15m) 경계
        assertEquals(0.0, AheadDistancePolicy.aheadDistance(-15.0, 120.0, true)!!, 0.0)
        // 여유를 넘어 지난 IC(-15.1m, -120m) → 제외
        assertNull(AheadDistancePolicy.aheadDistance(-15.1, 120.0, true))
        assertNull(AheadDistancePolicy.aheadDistance(-120.0, 120.0, true))
        // 전방 부평IC(+300m) 즉시 표출
        assertEquals(300.0, AheadDistancePolicy.aheadDistance(300.0, 280.0, true)!!, 0.0)
        // 경로 매칭 없음(NaN) → 직선거리 폴백. 단 진행 방향 뒤쪽이면 버린다
        assertEquals(80.0, AheadDistancePolicy.aheadDistance(Double.NaN, 80.0, true)!!, 0.0)
        assertNull(AheadDistancePolicy.aheadDistance(Double.NaN, 80.0, false))
        assertTrue(AheadDistancePolicy.isPassed(-120.0))
        assertFalse(AheadDistancePolicy.isPassed(-5.0))
        assertFalse(AheadDistancePolicy.isPassed(Double.NaN))
    }

    @Test
    fun `V095_7 N17 지난 경유지도 같은 임계값(-15m)으로 제외한다`() {
        assertNull(AheadDistancePolicy.aheadDistance(-5.1 - 10.0, 60.0, true))
        assertNull(AheadDistancePolicy.aheadDistance(-200.0, 60.0, true))
        assertEquals(500.0, AheadDistancePolicy.aheadDistance(500.0, 480.0, true)!!, 0.0)
    }

    // ── #3 : 출구/방면 명칭 SSOT ─────────────────────────────────────────────

    @Test
    fun `V095_3 N02 부평IC 출구 후 좌회전 - 방면 지명은 출구명이 아니다`() {
        // 안내문이 `좌회전 — 부평IC 방면` 이면 부평IC 는 방면 지명 → 출구명 후보에서 제외
        assertEquals("", RightPovPolicy.exitNameFrom("좌회전 — 부평IC 방면", ""))
        // 출구 안내문(`부평IC 출구`)은 출구명으로 인정
        assertEquals("부평IC", RightPovPolicy.exitNameFrom("부평IC 출구 우회전", "부평IC 출구"))
        // 안내문에 방면 지명만 있어도 highwayGuide 의 현행 출구명을 쓴다
        assertEquals("부평IC", RightPovPolicy.exitNameFrom("좌회전 — 부평 방면", "부평IC 출구"))
        // 방면명 추출은 다음 회전 안내문에서만
        assertEquals("부평방면", RightPovPolicy.directionNameFrom("좌회전 — 부평방면"))
    }

    @Test
    fun `V095_3 N03 지난 출구 스텝이면 연속 회전 POV 를 띄우지 않는다`() {
        val base = RightPovPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            instruction = "부평IC 출구 우회전", maneuver = "ramp",
            nextTurnManeuver = "left", nextTurnInstruction = "좌회전 — 부평방면", nextTurnDistM = 120,
            distToNextStep = 300.0, speedKmh = 90.0
        )
        assertNotNull(base)
        assertEquals(RightPovPolicy.KIND_EXIT_CHAIN, base!!.kind)
        assertEquals("부평IC", base.exitName)
        assertEquals("부평방면", base.directionName)
        // 출구 스텝을 이미 지났다면(exitStepPassed) 지난 출구 도식을 띄우지 않는다
        assertNull(RightPovPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            nextTurnManeuver = "left", nextTurnInstruction = "좌회전 — 부평방면", nextTurnDistM = 120,
            distToNextStep = 300.0, speedKmh = 90.0, exitStepPassed = true
        ))
    }

    @Test
    fun `V095_3 N05 출구명과 같은 IC 방면명은 중복 표기하지 않는다`() {
        val p = RightPovPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            nextTurnManeuver = "left", nextTurnInstruction = "좌회전 — 부평IC 방면", nextTurnDistM = 100,
            distToNextStep = 200.0, speedKmh = 80.0
        )!!
        assertEquals("부평IC", p.exitName)
        assertEquals("", p.directionName)
        assertEquals("부평IC 200m", RightPovPolicy.exitLine(p.exitName, p.distM))
        // 다른 지명 방면은 그대로 남는다(N08·N09)
        val other = RightPovPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "전주IC 출구", highwayGuideSide = "left",
            nextTurnManeuver = "left", nextTurnInstruction = "좌회전 — 전주 방면", nextTurnDistM = 150,
            distToNextStep = 150.0, speedKmh = 60.0
        )!!
        assertEquals("전주IC", other.exitName)
        assertEquals("전주방면", other.directionName)
        assertEquals(-1, other.side)
    }

    // ── #9 : 지하차도 옆길 · 고가 아래길 POV ────────────────────────────────

    @Test
    fun `V095_9 N13 지하차도 옆길은 진입보다 우선하고 좌우를 미러한다`() {
        val right = RightPovPolicy.resolve(underpass = "side", underpassName = "계양지하차도", distToNextStep = 120.0)!!
        assertEquals(RightPovPolicy.KIND_UNDERPASS_SIDE, right.kind)
        assertEquals(1, right.side)
        assertEquals("계양지하차도", right.name)
        val left = RightPovPolicy.resolve(underpass = "side_left", underpassName = "계양지하차도")!!
        assertEquals(RightPovPolicy.KIND_UNDERPASS_SIDE, left.kind)
        assertEquals(-1, left.side)
        // 같은 프레임에 enter 가 섞여도 side 가 최우선(진입 화살표가 진해지지 않는다)
        val mixed = RightPovPolicy.resolve(underpass = "side", structureKind = "overpass", highwayGuideKind = "enter")!!
        assertEquals(RightPovPolicy.KIND_UNDERPASS_SIDE, mixed.kind)
        // 진입(enter)은 진입 도식 그대로
        val enter = RightPovPolicy.resolve(underpass = "enter", underpassName = "계양지하차도")!!
        assertEquals(RightPovPolicy.KIND_UNDERPASS, enter.kind)
    }

    @Test
    fun `V095_9 N12 고가 아래길은 고가 진입과 구분되고 우선순위 표가 도식 정책과 같다`() {
        val below = RightPovPolicy.resolve(structureKind = "overpass_side", structureName = "동서고가로")!!
        assertEquals(RightPovPolicy.KIND_OVERPASS_BELOW, below.kind)
        assertEquals(0, below.side)
        assertEquals("동서고가로", below.name)
        val over = RightPovPolicy.resolve(structureKind = "overpass", structureName = "동서고가로")!!
        assertEquals(RightPovPolicy.KIND_OVERPASS, over.kind)
        // 우선순위 SSOT: 지하옆길 > 지하진입 > 고가아래길 > 고가진입 > 고속진입 > 출구연쇄
        assertEquals(
            listOf(
                RightPovPolicy.KIND_UNDERPASS_SIDE, RightPovPolicy.KIND_UNDERPASS,
                RightPovPolicy.KIND_OVERPASS_BELOW, RightPovPolicy.KIND_OVERPASS,
                RightPovPolicy.KIND_HWY_ENTRY, RightPovPolicy.KIND_EXIT_CHAIN
            ),
            RightPovPolicy.PRIORITY
        )
        // HighwaySchematicPolicy 와 같은 상태에서 같은 우열을 가진다(양 정책 분기 집합 일치)
        assertEquals(HighwaySchematicPolicy.KIND_UNDERPASS_SIDE, HighwaySchematicPolicy.resolve(underpass = "side_left")!!.kind)
        assertEquals(HighwaySchematicPolicy.KIND_OVERPASS_SIDE, HighwaySchematicPolicy.resolve(structureKind = "overpass_side")!!.kind)
        assertEquals(-1, HighwaySchematicPolicy.resolve(underpass = "side_left")!!.side)
        // 정책 우선순위: side > enter
        assertEquals(RightPovPolicy.KIND_UNDERPASS_SIDE, RightPovPolicy.resolve(underpass = "side", highwayEntry = "enter")!!.kind)
        // enter > overpass_side
        assertEquals(RightPovPolicy.KIND_UNDERPASS, RightPovPolicy.resolve(underpass = "enter", structureKind = "overpass_side")!!.kind)
    }

    // ── #5 : 회전 임박 짧은 차선 ─────────────────────────────────────────────

    @Test
    fun `V095_5 N16 차선 자료가 없어도 우회전 좌회전 임박이면 짧은 차선 모드가 켜진다`() {
        assertTrue(PerspectiveLanePolicy.autoTrigger(
            lanePublic = false, maneuver = "right", distToNextStep = 80.0, speedKmh = 50.0
        ))
        assertTrue(PerspectiveLanePolicy.autoTrigger(
            lanePublic = false, maneuver = "left", distToNextStep = 60.0, speedKmh = 40.0
        ))
        // 직진·먼 거리는 켜지지 않는다
        assertFalse(PerspectiveLanePolicy.autoTrigger(
            lanePublic = false, maneuver = "straight", distToNextStep = 80.0, speedKmh = 50.0
        ))
        assertFalse(PerspectiveLanePolicy.autoTrigger(
            lanePublic = false, maneuver = "right", distToNextStep = 900.0, speedKmh = 50.0
        ))
    }

    @Test
    fun `V095_5 N16 직진 3차선 기본값을 지어내지 않고 회전 차선 한 칸만 강조한다`() {
        val right = PerspectiveLanePolicy.buildLaneSpec(lanePublic = false, maneuver = "right")
        assertEquals(listOf("", "", "R"), right.laneArrows)
        assertEquals(2, right.ribbonIndex)
        assertEquals(1, right.side)
        assertTrue("회전 임박 짧은 차선", right.compact)
        val left = PerspectiveLanePolicy.buildLaneSpec(lanePublic = false, maneuver = "left")
        assertEquals(listOf("L", "", ""), left.laneArrows)
        assertEquals(0, left.ribbonIndex)
        assertEquals(-1, left.side)
        // 공개 차선이 전부 직진이어도 회전 안내면 회전 차선을 강조한다
        val straightOnly = PerspectiveLanePolicy.buildLaneSpec(lanePublic = true, laneTurns = "S,S,S", maneuver = "right")
        assertEquals("R", straightOnly.laneArrows[2])
        assertFalse("직진 3차선 그대로", straightOnly.laneArrows == listOf("S", "S", "S"))
        // 직진 기동은 압축 모드가 아니다
        assertFalse(PerspectiveLanePolicy.buildLaneSpec(lanePublic = false, maneuver = "straight").compact)
    }

    // ── #14 : 차로별 노면 목적지 ─────────────────────────────────────────────

    @Test
    fun `V095_14 차로별 목적지는 실제 원문만 3칸 창으로 자른다`() {
        assertEquals("청라|검단|계양", LaneDestinationPolicy.encode("청라|검단|계양|인천공항", 0))
        assertEquals("검단|계양|인천공항", LaneDestinationPolicy.encode("청라|검단|계양|인천공항", 1))
        assertEquals("청라|검단|", LaneDestinationPolicy.encode("청라|검단", 0))
        assertEquals("", LaneDestinationPolicy.encode(null, 0))
        assertEquals("", LaneDestinationPolicy.encode("   ", 0))
        assertEquals("", LaneDestinationPolicy.encode("||", 0))
    }

    // ── #13 : 표지판 옛 명칭 제거 · 전국 보강 ────────────────────────────────

    @Test
    fun `V095_13 서울외곽순환 옛 명칭은 현행 수도권제1순환으로 통일한다`() {
        assertTrue(GantrySignTextPolicy.dictPairsCollisionFree())
        // 옛 명칭이 사전에 남아 있지 않다
        assertFalse(GantrySignTextPolicy.SHORTFORM_DICT.any { it.second.contains("서울외곽") })
        // 별칭으로 들어와도 현행 명칭으로 바뀐 뒤 약칭된다
        val l = GantrySignTextPolicy.fit("서울외곽순환고속도로", 1)
        assertFalse("옛 명칭 잔존: ${l.text}", l.text.contains("서울외곽"))
        assertTrue("현행 순환 약칭: ${l.text}", l.text.contains("순환"))
        assertEquals("수도권1순환", GantrySignTextPolicy.normalizeStale("서울외곽순환"))
        assertEquals("수도권제1순환고속도로", GantrySignTextPolicy.normalizeStale("서울외곽순환고속도로"))
    }

    @Test
    fun `V095_13 전국 고속도로 약칭과 도시 접두를 갖춘다`() {
        assertEquals("중부내륙고속", GantrySignTextPolicy.cRoad1("중부내륙고속도로"))
        assertEquals("당진영덕고속", GantrySignTextPolicy.cRoad1("당진영덕고속도로"))
        assertEquals("순천완주고속", GantrySignTextPolicy.cRoad1("순천완주고속도로"))
        assertEquals("중앙고속", GantrySignTextPolicy.cRoad1("중앙고속도로"))
        for (city in listOf("군산", "목포", "여수", "순천", "경주", "원주", "강릉", "진주", "김해", "안동")) {
            assertTrue("도시 접두 $city", GantrySignTextPolicy.CITY_PREFIXES.contains(city))
        }
        // 도시 접두 제거 S6b — 목포IC 처럼 너무 짧아지면 유지, 목포북항IC → 북항IC
        assertEquals("IC", GantrySignTextPolicy.cDropCity("목포IC"))
        assertEquals("북항IC", GantrySignTextPolicy.cDropCity("목포북항IC"))
        // 전국 노선도 3갈래 패널에 들어간다
        for (raw in listOf("당진영덕고속도로", "서울양양고속도로", "광주원주고속도로")) {
            val f = GantrySignTextPolicy.fit(raw, 3)
            assertTrue("$raw → ${f.text} 적재", f.fits && f.textSize >= 8f)
        }
    }
}
