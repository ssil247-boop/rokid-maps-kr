package com.rokid.hud.shared

import com.rokid.hud.shared.guide.HighwaySchematicPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.93 (versionCode 99) 펌업 2건 공용 정책 테스트.
 *  #1 `HWY-TMAP-SIGNBOARD-SCHEMATIC-01` — 고속 진입/진출/합류·지하차도·고가 도식 + IN/OUT 배지 + SSOT
 *  #2 `BOTTOM-ONLY-PERSPECTIVE-LANE-01` — 하단 전용 원근 3차선 자동 전환/복귀·방향 SSOT·차로 화살표
 */
class V093PoliciesTest {

    // ── #1 고속·지하·고가 도식 ──────────────────────────────────────────────

    @Test
    fun `V093_1 고속 진입은 IN 배지와 우측 합류 도식으로 판정한다`() {
        val s = HighwaySchematicPolicy.resolve(
            highwayGuideKind = "enter", highwayEntry = "enter", highwayGuideSide = "right", maneuver = "ramp"
        )
        assertNotNull(s)
        assertEquals(HighwaySchematicPolicy.KIND_HWY_ENTER, s!!.kind)
        assertEquals(HighwaySchematicPolicy.BADGE_IN, s.badge)
        assertEquals(1, s.side)
        assertEquals("right", s.arrowManeuver)
        assertTrue("합류 화살표 각도는 오른쪽(+)", s.arrowAngleDeg > 0f)
        assertTrue(s.isHighway)
        assertTrue(s.usesCardGlyph)
        // 좌측 진입이면 배지·도식 방향도 왼쪽
        val left = HighwaySchematicPolicy.resolve(highwayGuideKind = "enter", highwayGuideSide = "left")!!
        assertEquals(-1, left.side)
        assertEquals("left", left.arrowManeuver)
        assertTrue(left.arrowAngleDeg < 0f)
    }

    @Test
    fun `V093_1 고속 진출·IC·JC는 OUT 배지로 판정하고 좌우는 안내 방향을 따른다`() {
        for (k in listOf("exit", "ic", "jc")) {
            val s = HighwaySchematicPolicy.resolve(highwayGuideKind = k, highwayGuideSide = "right")!!
            assertEquals(HighwaySchematicPolicy.KIND_HWY_EXIT, s.kind)
            assertEquals(HighwaySchematicPolicy.BADGE_OUT, s.badge)
            assertEquals(1, s.side)
            assertEquals("right", s.arrowManeuver)
        }
        // highwayGuideSide 가 없으면 안내 방향(maneuver) 좌우를 쓰고, 둘 다 없으면 오른쪽(+1)
        assertEquals(-1, HighwaySchematicPolicy.resolve(highwayGuideKind = "exit", maneuver = "left")!!.side)
        assertEquals(1, HighwaySchematicPolicy.resolve(highwayGuideKind = "exit")!!.side)
        // structureKind == exit 도 OUT
        assertEquals(HighwaySchematicPolicy.BADGE_OUT, HighwaySchematicPolicy.resolve(structureKind = "exit", highwayGuideSide = "left")!!.badge)
    }

    @Test
    fun `V093_1 합류는 합류 배지, 진입 주의(caution)와 일반 교차로는 도식을 쓰지 않는다`() {
        val merge = HighwaySchematicPolicy.resolve(structureKind = "merge", highwayGuideSide = "left")!!
        assertEquals(HighwaySchematicPolicy.KIND_HWY_MERGE, merge.kind)
        assertEquals(HighwaySchematicPolicy.BADGE_MERGE, merge.badge)
        assertEquals(-1, merge.side)
        // 일반도로 옆 고속 램프 주의는 기존 비교 도식 유지
        assertNull(HighwaySchematicPolicy.resolve(highwayEntry = "caution", highwayGuideSide = "right"))
        // 일반 교차로는 null(기존 단순 회전 화살표 유지)
        assertNull(HighwaySchematicPolicy.resolve(highwayGuideKind = "", maneuver = "left"))
        assertNull(HighwaySchematicPolicy.resolve(highwayGuideKind = "direction"))
    }

    @Test
    fun `V093_1 지하차도 진입·옆길·고가 진입·아래길 배지와 방향 SSOT`() {
        val upIn = HighwaySchematicPolicy.resolve(underpass = "enter")!!
        assertEquals(HighwaySchematicPolicy.BADGE_UNDERPASS, upIn.badge)
        assertEquals("straight", upIn.arrowManeuver)
        assertEquals(0, upIn.side)
        assertTrue(upIn.isUnderpass)

        val upSideR = HighwaySchematicPolicy.resolve(underpass = "side")!!
        assertEquals(HighwaySchematicPolicy.BADGE_SIDE, upSideR.badge)
        assertEquals(1, upSideR.side)
        assertEquals("right", upSideR.arrowManeuver)
        val upSideL = HighwaySchematicPolicy.resolve(underpass = "side_left")!!
        assertEquals(-1, upSideL.side)
        assertEquals("left", upSideL.arrowManeuver)

        val ovIn = HighwaySchematicPolicy.resolve(structureKind = "overpass")!!
        assertEquals(HighwaySchematicPolicy.BADGE_OVERPASS, ovIn.badge)
        assertEquals("straight", ovIn.arrowManeuver)
        assertTrue(ovIn.isOverpass)
        val ovSide = HighwaySchematicPolicy.resolve(structureKind = "overpass_side")!!
        assertEquals(HighwaySchematicPolicy.BADGE_BELOW, ovSide.badge)
        assertEquals("straight", ovSide.arrowManeuver)
    }

    @Test
    fun `V093_1 지하차도 진입 - 비선택 지상 옆길은 외곽선 2줄만_화살표 라벨 가운데 점선 금지`() {
        // 발니님 손그림 확정(2026-12-31 21:41)
        assertEquals(2, HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_ARROW)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_LABEL)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_CENTER_DASH)
    }

    @Test
    fun `V093_1 위험 스트립과 TG 배지는 실제 데이터가 있을 때만 나온다`() {
        assertNull(HighwaySchematicPolicy.hazard("", "", -1, "", "", -1))
        assertNull("거리 없는 위험 데이터는 표시하지 않는다", HighwaySchematicPolicy.hazard("icy_road", "결빙 주의구간", -1))
        assertNull("문구 없는 위험 데이터는 표시하지 않는다", HighwaySchematicPolicy.hazard("icy_road", "", 200))
        val h = HighwaySchematicPolicy.hazard("icy_road", "결빙 주의구간", 326)!!
        assertEquals("icy_road", h.kind)
        assertEquals("결빙 주의구간", h.text)
        assertEquals(326, h.distM)
        assertEquals("326m", HighwaySchematicPolicy.hazardDistanceLabel(326))
        // roadSign 이 없으면 caution 데이터로 폴백(실제 데이터 있을 때만)
        val c = HighwaySchematicPolicy.hazard("", "", -1, "sharp_curve", "급커브 주의", 120)!!
        assertEquals("급커브 주의", c.text)
        // TG 배지 — 거리 없으면 빈 문자열
        assertEquals("", HighwaySchematicPolicy.tgBadge(-1))
        assertEquals("TG 487m", HighwaySchematicPolicy.tgBadge(487))
    }

    // ── #2 하단 전용 원근 3차선 모드 ─────────────────────────────────────────

    @Test
    fun `V093_2 자동 전환 트리거 - 고속 IC JC·지하·고가·헷갈리는 다차로 분기에서만 켜진다`() {
        for (g in listOf("exit", "ic", "jc")) {
            assertTrue("고속 $g", PerspectiveLanePolicy.autoTrigger(highwayGuideKind = g))
        }
        assertTrue(PerspectiveLanePolicy.autoTrigger(structureKind = "exit"))
        assertTrue(PerspectiveLanePolicy.autoTrigger(structureKind = "merge"))
        // v0.94 (2027-01-01): 고속 진입·지하차도·고가도로 진입은 전체 원근 3차선 모드에서 빠지고
        //   `RightPovPolicy` 의 우측 칸 전용 POV 도식으로 옮겼다(발니님 최종 선택).
        assertFalse("v0.94: 고속 진입은 우측 칸 POV", PerspectiveLanePolicy.autoTrigger(highwayGuideKind = "enter"))
        assertFalse("v0.94: highwayEntry=enter 는 우측 칸 POV", PerspectiveLanePolicy.autoTrigger(highwayEntry = "enter"))
        assertFalse("v0.94: 지하차도는 우측 칸 POV", PerspectiveLanePolicy.autoTrigger(underpass = "enter"))
        assertFalse("v0.94: 지하차도 옆길은 우측 칸 POV", PerspectiveLanePolicy.autoTrigger(underpass = "side"))
        assertFalse("v0.94: 고가도로는 우측 칸 POV", PerspectiveLanePolicy.autoTrigger(structureKind = "overpass"))
        assertFalse("v0.94: 고가 옆길은 우측 칸 POV", PerspectiveLanePolicy.autoTrigger(structureKind = "overpass_side"))
        // 평상시(일반도로 직선·차선 자료 없음)는 3분할 유지
        assertFalse(PerspectiveLanePolicy.autoTrigger())
        assertFalse(PerspectiveLanePolicy.autoTrigger(lanePublic = false, laneTurns = "L,L,S,S"))
        // 헷갈리는 다차로 분기: 공개 차선 2개 이상 권장 + 회전 안내 + 가까운 거리 + 주의요망(폰 판정)
        assertTrue(PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "L,L,S,S", maneuver = "left", distToNextStep = 100.0, speedKmh = 50.0,
            nextTurnCaution = true
        ))
        // v0.96 (#2): 공개 차선이 있는 일반 좌회전 교차로에서도 회전 임박이면 compact 회전 차선 모드를 켠다
        assertTrue("v0.96: 일반 좌회전 임박은 compact 회전 차선 모드", PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "L,L,S,S", maneuver = "left", distToNextStep = 100.0, speedKmh = 50.0,
            nextTurnCaution = false
        ))
        assertFalse("직진 안내는 분기 트리거 아님", PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "S,S,S,S", maneuver = "straight", distToNextStep = 100.0, speedKmh = 50.0,
            nextTurnCaution = true
        ))
        assertFalse("먼 거리는 트리거 아님", PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "L,L,S,S", maneuver = "left", distToNextStep = 500.0, speedKmh = 50.0,
            nextTurnCaution = true
        ))
        // 통과 후(폰이 고속·구조물 필드를 지우면) 자동으로 꺼져 3분할로 복귀
        assertFalse(PerspectiveLanePolicy.autoTrigger(highwayGuideKind = "", highwayEntry = "", underpass = "", structureKind = ""))
    }

    @Test
    fun `V093_2 설정이 항상 3분할이면 트리거가 참이어도 절대 켜지지 않는다`() {
        assertTrue(PerspectiveLanePolicy.modeActive(true, true))
        assertFalse(PerspectiveLanePolicy.modeActive(true, false))
        assertFalse("항상 3분할", PerspectiveLanePolicy.modeActive(false, true))
        assertTrue(PerspectiveLanePolicy.SETTING_AUTO_DEFAULT)
        assertEquals(PerspectiveLanePolicy.MODE_AUTO, PerspectiveLanePolicy.settingMode(true))
        assertEquals(PerspectiveLanePolicy.MODE_ALWAYS_TRIPLE, PerspectiveLanePolicy.settingMode(false))
    }

    @Test
    fun `V093_2 방향 SSOT - 우커브면 리본 3차로·카드 화살표도 우회전으로 일치한다`() {
        val right = PerspectiveLanePolicy.buildLaneSpec(lanePublic = false, maneuver = "ramp right")
        assertEquals(1, right.side)
        assertEquals(2, right.ribbonIndex)
        assertEquals("R", right.arrowCode)
        assertEquals("right", right.cardManeuver)
        // v0.95 (#5): 차선 자료가 없으면 직진("S") 3칸을 지어내지 않고 강조할 회전 차선 한 칸만 채운다
        assertEquals(listOf("", "", "R"), right.laneArrows)
        assertTrue("v0.95: 회전 임박 짧은 차선 모드", right.compact)

        val left = PerspectiveLanePolicy.buildLaneSpec(lanePublic = false, maneuver = "left")
        assertEquals(-1, left.side)
        assertEquals(0, left.ribbonIndex)
        assertEquals("L", left.arrowCode)
        assertEquals(listOf("L", "", ""), left.laneArrows)
        assertTrue(left.compact)

        val straight = PerspectiveLanePolicy.buildLaneSpec(lanePublic = false, maneuver = "straight")
        assertEquals(0, straight.side)
        assertEquals(1, straight.ribbonIndex)
        assertEquals("S", straight.arrowCode)
        // 카드 화살표 기동 표기와 방향이 항상 같은 SSOT
        for (m in listOf("left", "right", "straight", "uturn", "ramp left", "exit right")) {
            val sp = PerspectiveLanePolicy.buildLaneSpec(false, null, m)
            assertEquals(PerspectiveLanePolicy.maneuverSide(m), sp.side)
            assertEquals(PerspectiveLanePolicy.maneuverArrowCode(m), sp.arrowCode)
        }
    }

    @Test
    fun `V093_2 공개 3차선 자료가 있으면 실제 권장 차선을 리본으로 쓰고 나머지는 실제 화살표`() {
        // 4차선 창을 3차로로 보정하지 않고 그대로 쓸 때(3칸) — 3차로 우회전 겸용(SR) 강조
        val spec = PerspectiveLanePolicy.buildLaneSpec(lanePublic = true, laneTurns = "S,S,SR", maneuver = "right")
        assertEquals(2, spec.ribbonIndex)
        assertEquals("R", spec.arrowCode)
        assertEquals("R", spec.laneArrows[2])
        assertEquals("S", spec.laneArrows[0])
        assertEquals("S", spec.laneArrows[1])
        // 좌회전 3차로 — 왼쪽 끝 강조
        val l = PerspectiveLanePolicy.buildLaneSpec(lanePublic = true, laneTurns = "L,-,S", maneuver = "left")
        assertEquals(0, l.ribbonIndex)
        assertEquals("L", l.laneArrows[0])
        assertEquals("", l.laneArrows[1]) // 쓸 수 없는 차로(-)는 화살표를 지어내지 않는다
        assertEquals("S", l.laneArrows[2])
        // 차선 수가 3이 아니면 방향 SSOT 로 리본만 정하고 나머지는 흐린 직진
        val four = PerspectiveLanePolicy.buildLaneSpec(lanePublic = true, laneTurns = "L,L,S,S", maneuver = "left")
        assertEquals(0, four.ribbonIndex)
        assertEquals("L", four.arrowCode)
        assertEquals("L", four.laneArrows[0])
    }

    @Test
    fun `V093_2 노면 목적지 글자는 실제 제공될 때만 채워진다_추정 금지`() {
        val none = PerspectiveLanePolicy.buildLaneSpec(false, null, "right", null)
        assertEquals(listOf("", "", ""), none.laneDestinations)
        val empty = PerspectiveLanePolicy.parseDestinations("")
        assertEquals(3, empty.size)
        assertTrue(empty.all { it.isEmpty() })
        val given = PerspectiveLanePolicy.parseDestinations("미아사거리|월곡동|양로")
        assertEquals(listOf("미아사거리", "월곡동", "양로"), given)
    }

    // ── 프로토콜 왕복 ────────────────────────────────────────────────────────

    @Test
    fun `V093 프로토콜 - 하단 원근 3차선 설정과 차로별 목적지가 왕복한다`() {
        val base = StateMessage(latitude = 37.5, longitude = 126.7, bearing = 0f, speed = 0f, accuracy = 5f)
        // 기본값은 자동(true)·목적지 없음 — JSON 에서 생략된다
        val dflt = ProtocolCodec.encodeState(base)
        assertFalse(dflt.contains(ProtocolConstants.FIELD_PERSPECTIVE_LANE_AUTO))
        assertFalse(dflt.contains(ProtocolConstants.FIELD_LANE_DESTINATIONS))
        val parsedDefault = ProtocolCodec.decode(dflt) as ParsedMessage.State
        assertTrue(parsedDefault.msg.perspectiveLaneAuto)
        assertEquals("", parsedDefault.msg.laneDestinations)
        // 항상 3분할(false)과 차로별 목적지는 실려서 그대로 돌아온다
        val custom = base.copy(perspectiveLaneAuto = false, laneDestinations = "미아사거리|월곡동|양로")
        val json = ProtocolCodec.encodeState(custom)
        assertTrue(json.contains(ProtocolConstants.FIELD_PERSPECTIVE_LANE_AUTO))
        assertTrue(json.contains(ProtocolConstants.FIELD_LANE_DESTINATIONS))
        val parsed = ProtocolCodec.decode(json) as ParsedMessage.State
        assertFalse(parsed.msg.perspectiveLaneAuto)
        assertEquals("미아사거리|월곡동|양로", parsed.msg.laneDestinations)
    }
}
