package com.rokid.hud.shared

import com.rokid.hud.shared.guide.MapPoiIconPolicy
import com.rokid.hud.shared.guide.SchoolZoneGuardPolicy
import com.rokid.hud.shared.guide.StructureSolidIconPolicy
import com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy
import com.rokid.hud.shared.guide.WalkEventPolicy
import com.rokid.hud.shared.guide.WalkSimpleTurnPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.90 (versionCode 96) 공용 정책 회귀 테스트 — #2 · #4 · #10 · W-03 · W-04. */
class V090PoliciesTest {

    @Test
    fun `V090_2 약칭 라벨은 헷갈리는 분류만 5자 이내로 만든다`() {
        assertTrue(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.POLICE))
        assertTrue(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.FIRE))
        assertTrue(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.SCHOOL))
        assertTrue(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.HOSPITAL))
        assertTrue(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.GOV))
        assertFalse(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.SUBWAY))
        assertFalse(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.LANDMARK))
        assertEquals("삼산초", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.SCHOOL, "삼산초등학교"))
        assertEquals("가천대길병", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.HOSPITAL, "가천대길병원"))
        for (name in listOf("삼산초등학교", "계산1동행정복지센터", "부평소방서", "인천광역시청")) {
            val lab = MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.SCHOOL, name)
            assertTrue("5자 이내: $lab", lab.length in 1..MapPoiIconPolicy.SHORT_LABEL_MAX_CHARS)
        }
        assertEquals("", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.SUBWAY, "부평역"))
        assertEquals("", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.POLICE, "  "))
    }

    @Test
    fun `V090_4 진입 그림 옆길 힌트 · 금지 2색 컷아웃 정책`() {
        val enter = StructureSolidIconPolicy.resolve(underpass = "enter")!!
        val side = StructureSolidIconPolicy.resolve(underpass = "side")!!
        val overpassEnter = StructureSolidIconPolicy.resolve(structureKind = "overpass")!!
        assertTrue(StructureSolidIconPolicy.entryShowsDimSideArrow(enter))
        assertTrue(StructureSolidIconPolicy.entryShowsDimSideArrow(overpassEnter))
        assertFalse(StructureSolidIconPolicy.entryShowsDimSideArrow(side))
        assertTrue(StructureSolidIconPolicy.forbiddenUsesOnlyTwoColorCutout())
        assertEquals(0xFF000000.toInt(), StructureSolidIconPolicy.CUTOUT_COLOR)
        assertEquals(0xFF00FF66.toInt(), StructureSolidIconPolicy.SOLID_FILL_COLOR)
        assertTrue(StructureSolidIconPolicy.SIDE_HINT_ALPHA in 40..140)
    }

    @Test
    fun `V090_10 육교·지하보도·건널목을 횡단보도에서 분리하고 계단·경사로·엘리베이터 안내를 구분한다`() {
        assertFalse(WalkEventPolicy.isCrosswalkText("육교 건너기"))
        assertFalse(WalkEventPolicy.isCrosswalkStep("지하보도 진입", "straight"))
        assertFalse(WalkEventPolicy.isCrosswalkText("건널목 건너기"))
        assertTrue(WalkEventPolicy.isCrosswalkText("횡단보도 건너기"))
        assertEquals("overpass", WalkEventPolicy.walkStructureKind("육교"))
        assertEquals("underpass_walk", WalkEventPolicy.walkStructureKind("지하보도"))
        assertEquals("rail_crossing", WalkEventPolicy.walkStructureKind("건널목"))
        assertEquals("stairs", WalkEventPolicy.walkStructureKind("계단"))
        assertEquals("ramp", WalkEventPolicy.walkStructureKind("경사로"))
        assertEquals("stairs_ramp", WalkEventPolicy.walkStructureKind("계단·경사로"))
        assertEquals("elevator", WalkEventPolicy.walkStructureKind("엘리베이터"))
        assertEquals("육교로 건너세요", WalkEventPolicy.walkStructureCue("육교"))
        assertEquals("육교로 건너세요.", WalkSimpleTurnPolicy.structureCue("straight", "육교"))
        assertEquals("지하보도로 지나가세요.", WalkSimpleTurnPolicy.structureCue("straight", "지하보도"))
        assertEquals("건널목 건너세요.", WalkSimpleTurnPolicy.structureCue("straight", "건널목"))
        assertEquals("계단 이용.", WalkSimpleTurnPolicy.structureCue("straight", "계단"))
        assertEquals("", WalkSimpleTurnPolicy.structureCue("straight", "횡단보도 건너기"))
        // 횡단보도 문구 우선
        assertTrue(WalkSimpleTurnPolicy.displayText("straight", "횡단보도 건너기").contains("횡단보도 건너세요"))
    }

    @Test
    fun `V090_W03 스쿨존 적용 등급 판정과 W-04 터널 상한 정책`() {
        assertTrue(SchoolZoneGuardPolicy.zoneAppliesOn(5))
        assertTrue(SchoolZoneGuardPolicy.zoneAppliesOn(2))
        assertFalse(SchoolZoneGuardPolicy.zoneAppliesOn(0))
        assertFalse(SchoolZoneGuardPolicy.zoneAppliesOn(1))
        assertFalse(SchoolZoneGuardPolicy.zoneAppliesOn(-1, false))
        assertTrue(SchoolZoneGuardPolicy.zoneAppliesOn(-1, true))

        assertTrue(kotlin.math.abs(TunnelDeadReckoningPolicy.maxEstimateMs(1815.0, 19.4f) - 93_557L) < 1_000L)
        assertEquals(180_000L, TunnelDeadReckoningPolicy.maxEstimateMs(999_999.0, 1.0f))
        val e = TunnelDeadReckoningPolicy.estimate(true, 90_000L, 1815.0, 1_000_000L, 19.4f, 1_090_000L)!!
        assertEquals(69.0, e.estimatedDistM, 1.5)
        assertTrue(e.lowConfidence)
        val short = TunnelDeadReckoningPolicy.estimate(true, 6_000L, 500.0, 1_000_000L, 20f, 1_006_000L)!!
        assertFalse(short.lowConfidence)
    }
}
