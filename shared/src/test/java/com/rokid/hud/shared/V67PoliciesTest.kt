package com.rokid.hud.shared

import com.rokid.hud.shared.guide.HighwayAheadItem
import com.rokid.hud.shared.guide.HighwayExitPolicy
import com.rokid.hud.shared.guide.HighwaySignboardPolicy
import com.rokid.hud.shared.guide.LaneForkKind
import com.rokid.hud.shared.guide.LaneForkPolicy
import com.rokid.hud.shared.guide.SpeedCameraRangePolicy
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.7 (1)(5)(6)(7) 공용 순수 정책 — 단위 테스트.
 *
 * 1. 과속 카메라 탄력 거리 정책 — 300m 알림 고정 + 표시 거리(저속 400 · 중속 600 · 고속 1,000 · 미상 500)
 * 5. 고속도로 출구 탄력 안내 단계 — 80km/h↑ 2km·1km·500m / 중속 1km·500m·300m / 저속 500m·250m
 * 6. 차선 갈림길 종류 — 교차로·고속도로 진입/출구·지하차도·터널·합류·고가
 * 7. 고속도로 이정표 — 실제 언급만 파싱 · 거리 문구 · 인코딩/디코딩 · 가짜 지명 금지
 */
class V67PoliciesTest {

    // ── 1. 과속 카메라 탄력 거리 ─────────────────────────────────────────────

    @Test
    fun `V67_1 과속 카메라 표시 거리는 속도에 따라 탄력적이고 알림은 300m 고정`() {
        assertEquals(400, SpeedCameraRangePolicy.displayRangeM(20f))
        assertEquals(400, SpeedCameraRangePolicy.displayRangeM(39.9f))
        assertEquals(600, SpeedCameraRangePolicy.displayRangeM(40f))
        assertEquals(600, SpeedCameraRangePolicy.displayRangeM(79f))
        assertEquals(1000, SpeedCameraRangePolicy.displayRangeM(80f))
        assertEquals(1000, SpeedCameraRangePolicy.displayRangeM(120f))
        // 속도 미상(-1·NaN)은 500m
        assertEquals(500, SpeedCameraRangePolicy.displayRangeM(-1f))
        assertEquals(500, SpeedCameraRangePolicy.displayRangeM(Float.NaN))

        // 저속: 350m 표시·450m 숨김
        assertTrue(SpeedCameraRangePolicy.shouldDisplay(350.0, 30f))
        assertFalse(SpeedCameraRangePolicy.shouldDisplay(450.0, 30f))
        // 중속: 550m 표시·650m 숨김
        assertTrue(SpeedCameraRangePolicy.shouldDisplay(550.0, 50f))
        assertFalse(SpeedCameraRangePolicy.shouldDisplay(650.0, 50f))
        // 고속: 950m 표시·1050m 숨김
        assertTrue(SpeedCameraRangePolicy.shouldDisplay(950.0, 100f))
        assertFalse(SpeedCameraRangePolicy.shouldDisplay(1050.0, 100f))
        // 알림은 속도와 무관하게 300m
        assertEquals(300.0, SpeedCameraRangePolicy.ALERT_RANGE_M, 0.001)
        assertTrue(SpeedCameraRangePolicy.shouldAlert(300.0))
        assertFalse(SpeedCameraRangePolicy.shouldAlert(300.1))
        assertFalse(SpeedCameraRangePolicy.shouldAlert(Double.NaN))
        assertEquals(1000, SpeedCameraRangePolicy.MAX_DISPLAY_M)
        assertEquals(1100.0, SpeedCameraRangePolicy.LOOKAHEAD_M, 0.001)
    }

    // ── 5. 고속도로 출구 탄력 단계 ──────────────────────────────────────────

    @Test
    fun `V67_5 고속도로 출구는 고속 2km·1km·500m 등 속도에 맞춰 단계 안내`() {
        assertEquals(listOf(2000, 1000, 500), HighwayExitPolicy.stageDistancesM(100f))
        assertEquals(listOf(2000, 1000, 500), HighwayExitPolicy.stageDistancesM(80f))
        assertEquals(listOf(1000, 500, 300), HighwayExitPolicy.stageDistancesM(60f))
        assertEquals(listOf(500, 250), HighwayExitPolicy.stageDistancesM(30f))
        assertEquals(listOf(500, 250), HighwayExitPolicy.stageDistancesM(-1f))
        assertEquals(2000, HighwayExitPolicy.advanceRangeM(90f))
        assertEquals(1000, HighwayExitPolicy.advanceRangeM(60f))
        assertEquals(500, HighwayExitPolicy.advanceRangeM(20f))

        // 단계별 1회 — 1,500m 에서는 아직, 1,900m→2,000m 단계, 950m→1,000m, 450m→500m, 이미 읽은 단계는 건너뜀
        val stages = listOf(2000, 1000, 500)
        assertEquals(null, HighwayExitPolicy.nextStage(stages, 2100.0, emptySet()))
        assertEquals(2000, HighwayExitPolicy.nextStage(stages, 1900.0, emptySet()))
        assertEquals(1000, HighwayExitPolicy.nextStage(stages, 950.0, setOf(2000)))
        assertEquals(1000, HighwayExitPolicy.nextStage(stages, 950.0, emptySet()))
        assertEquals(500, HighwayExitPolicy.nextStage(stages, 480.0, setOf(2000, 1000)))
        assertEquals(null, HighwayExitPolicy.nextStage(stages, 400.0, setOf(2000, 1000, 500)))
        assertEquals(null, HighwayExitPolicy.nextStage(stages, Double.NaN, emptySet()))
    }

    // ── 6. 차선 갈림길 종류 ─────────────────────────────────────────────────

    @Test
    fun `V67_6 갈림길 종류와 강조 방향을 통일해 판정한다`() {
        assertEquals(LaneForkKind.HIGHWAY_EXIT, LaneForkPolicy.kindFor(highwayGuideKind = "exit"))
        assertEquals(LaneForkKind.HIGHWAY_EXIT, LaneForkPolicy.kindFor(structureKind = "exit"))
        assertEquals(LaneForkKind.HIGHWAY_ENTER, LaneForkPolicy.kindFor(highwayGuideKind = "enter"))
        assertEquals(LaneForkKind.HIGHWAY_ENTER, LaneForkPolicy.kindFor(highwayEntry = "enter"))
        // v0.82 (#9): 경로는 일반도로인데 옆에 램프가 있는 경우는 진입(합류) 그림이 아니라 주의 전용 비교 도식
        assertEquals(LaneForkKind.HIGHWAY_CAUTION, LaneForkPolicy.kindFor(highwayEntry = "caution"))
        assertTrue(LaneForkPolicy.usesDedicatedGraphic(LaneForkKind.HIGHWAY_CAUTION))
        assertEquals(LaneForkKind.TUNNEL, LaneForkPolicy.kindFor(structureKind = "tunnel", underpass = "enter"))
        assertEquals(LaneForkKind.UNDERPASS, LaneForkPolicy.kindFor(underpass = "enter"))
        assertEquals(LaneForkKind.MERGE, LaneForkPolicy.kindFor(structureKind = "merge"))
        assertEquals(LaneForkKind.OVERPASS, LaneForkPolicy.kindFor(structureKind = "overpass"))
        assertEquals(LaneForkKind.INTERSECTION, LaneForkPolicy.kindFor(maneuver = "turn_left"))
        assertEquals(LaneForkKind.INTERSECTION, LaneForkPolicy.kindFor(hasLaneTurns = true))
        assertEquals(LaneForkKind.NONE, LaneForkPolicy.kindFor(maneuver = "straight", hasLaneTurns = false))
        assertEquals(LaneForkKind.NONE, LaneForkPolicy.kindFor())

        assertTrue(LaneForkPolicy.usesDedicatedGraphic(LaneForkKind.HIGHWAY_ENTER))
        assertTrue(LaneForkPolicy.usesDedicatedGraphic(LaneForkKind.UNDERPASS))
        assertFalse(LaneForkPolicy.usesDedicatedGraphic(LaneForkKind.INTERSECTION))
        assertFalse(LaneForkPolicy.usesDedicatedGraphic(LaneForkKind.NONE))

        assertEquals(-1, LaneForkPolicy.sideFor("turn_left"))
        assertEquals(1, LaneForkPolicy.sideFor("turn_right"))
        assertEquals(1, LaneForkPolicy.sideFor("straight", underpass = "side"))
        assertEquals(-1, LaneForkPolicy.sideFor("straight", underpass = "side_left"))
        assertEquals(0, LaneForkPolicy.sideFor("straight"))
    }

    // ── 7. 고속도로 이정표 ─────────────────────────────────────────────────

    @Test
    fun `V67_7 전방 IC·JC 이정표 - 실제 언급만 파싱하고 거리 문구와 직렬화를 검증한다`() {
        // 사진 학습: JC 공항신도시JC 9.8km / IC 공항입구JC 7km / IC 금산IC 5.3km
        assertEquals("JC" to "공항신도시JC", HighwaySignboardPolicy.parseMention("JC 공항신도시JC"))
        assertEquals("IC" to "공항입구JC", HighwaySignboardPolicy.parseMention("IC 공항입구JC 7km"))
        assertEquals("IC" to "금산IC", HighwaySignboardPolicy.parseMention("금산IC"))
        assertEquals("JC" to "서운JC", HighwaySignboardPolicy.parseMention("서운분기점"))
        assertEquals("TG" to "인천TG", HighwaySignboardPolicy.parseMention("인천요금소"))
        // IC/JC 가 없는 문장은 지어내지 않는다
        assertEquals(null, HighwaySignboardPolicy.parseMention("고속도로 진입"))
        assertEquals(null, HighwaySignboardPolicy.parseMention(""))
        assertEquals(null, HighwaySignboardPolicy.parseMention(null))

        assertEquals("9.8km", HighwaySignboardPolicy.distanceLabel(9800))
        assertEquals("7km", HighwaySignboardPolicy.distanceLabel(7000))
        assertEquals("5.3km", HighwaySignboardPolicy.distanceLabel(5300))
        assertEquals("800m", HighwaySignboardPolicy.distanceLabel(800))
        assertEquals("1.1km", HighwaySignboardPolicy.distanceLabel(1080))

        val items = listOf(
            HighwayAheadItem("JC", "공항신도시JC", 9800),
            HighwayAheadItem("IC", "공항입구JC", 7000),
            HighwayAheadItem("IC", "금산IC", 5300),
            HighwayAheadItem("IC", "먼IC", 25000) // 20km 밖 제외
        )
        assertEquals(
            listOf("JC 공항신도시JC 9.8km", "IC 공항입구JC 7km", "IC 금산IC 5.3km"),
            HighwaySignboardPolicy.formatLines(HighwaySignboardPolicy.sanitize(items))
        )
        // 최대 3개 · 가까운 순 · 중복 제거
        val dup = listOf(
            HighwayAheadItem("IC", "금산IC", 5300),
            HighwayAheadItem("IC", "금산IC", 5100),
            HighwayAheadItem("IC", "A", 1000),
            HighwayAheadItem("IC", "B", 2000),
            HighwayAheadItem("IC", "C", 3000),
            HighwayAheadItem("IC", "D", 4000)
        )
        val clean = HighwaySignboardPolicy.sanitize(dup)
        assertEquals(3, clean.size)
        // 가장 가까운 3개(A·B·C)를 고른 뒤 이정표 순서(먼 것 → 가까운 것)로 돌려준다
        assertEquals(listOf("C", "B", "A"), clean.map { it.name })
        assertEquals(3000, clean.first().distM)
        assertEquals(1000, clean.last().distM)

        val encoded = HighwaySignboardPolicy.encode(items)
        assertTrue(encoded.contains("JC|공항신도시JC|9800"))
        val decoded = HighwaySignboardPolicy.decode(encoded)
        assertEquals(3, decoded.size)
        assertEquals("공항신도시JC", decoded.first { it.kind == "JC" }.name)
        // 빈 값·잘못된 줄은 버린다
        assertTrue(HighwaySignboardPolicy.decode("").isEmpty())
        assertTrue(HighwaySignboardPolicy.decode("bad-line\nIC|x|abc").isEmpty())
    }

    @Test
    fun `V67_7b StateMessage 새 필드가 프로토콜로 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.49, longitude = 126.49, bearing = 83f, speed = 22f, accuracy = 5f,
            mobileCameraNotice = true,
            tollFareSource = "estimate",
            highwayAheads = "IC|금산IC|5300\nJC|공항신도시JC|9800"
        )
        val json = ProtocolCodec.encodeState(msg)
        val parsed = ProtocolCodec.decode(json)
        assertTrue(parsed is com.rokid.hud.shared.protocol.ParsedMessage.State)
        val s = (parsed as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertTrue(s.mobileCameraNotice)
        assertEquals("estimate", s.tollFareSource)
        assertEquals("IC|금산IC|5300\nJC|공항신도시JC|9800", s.highwayAheads)
        // 기본값이면 생략된다(구버전 호환)
        val plain = ProtocolCodec.encodeState(StateMessage(37.49, 126.49, 0f, 0f, 5f))
        assertFalse(plain.contains("mobCam"))
        assertFalse(plain.contains("tllSrc"))
        assertFalse(plain.contains("hwAhead"))
    }
}
