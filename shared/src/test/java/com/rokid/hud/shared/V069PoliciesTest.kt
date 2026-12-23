package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.LaneForkKind
import com.rokid.hud.shared.guide.LaneForkPolicy
import com.rokid.hud.shared.guide.LocationLabelPolicy
import com.rokid.hud.shared.guide.PlaceDetailPolicy
import com.rokid.hud.shared.guide.PlaceOutlineCodec
import com.rokid.hud.shared.protocol.SummaryPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.69 공용 정책 테스트 — ①중앙 화살표 탄력 거리 ②대각선·좌우 방향 ④⑦고가/지하차도 옆길 갈림길
 * ⑥현재 위치/도로명 표시 ⑧출발·도착 상세·건물 외곽선.
 */
class V069PoliciesTest {

    // ── ① 중앙 화살표 거리 탄력화 ──────────────────────────────────────────
    @Test
    fun `V069_1 중앙 화살표 탄력 거리는 저속 300~350 중속 500~700 고속 800~1000 이다`() {
        // v0.70 (LA-08): 불연속 점프를 없애고 (5→300)(40→500)(80→800)(120→1000) 연속 선형 보간으로 바뀌었다.
        val low = ElasticDisplayPolicy.centerTurnRangeM(30.0)
        val mid = ElasticDisplayPolicy.centerTurnRangeM(50.0)
        val high = ElasticDisplayPolicy.centerTurnRangeM(100.0)
        assertTrue("저속 $low", low in 300.0..500.0)
        assertTrue("중속 $mid", mid in 500.0..800.0)
        assertTrue("고속 $high", high in 800.0..1000.0)
        // 앵커
        assertEquals(300.0, ElasticDisplayPolicy.centerTurnRangeM(5.0), 0.001)
        assertEquals(500.0, ElasticDisplayPolicy.centerTurnRangeM(40.0), 0.001)
        assertEquals(800.0, ElasticDisplayPolicy.centerTurnRangeM(80.0), 0.001)
        assertEquals(1000.0, ElasticDisplayPolicy.centerTurnRangeM(120.0), 0.001)
        assertEquals(1000.0, ElasticDisplayPolicy.centerTurnRangeM(200.0), 0.001)
        // 경계 연속성 — 40·80 경계에서 1km/h 차이로 점프하지 않는다
        assertTrue(kotlin.math.abs(ElasticDisplayPolicy.centerTurnRangeM(39.999) - ElasticDisplayPolicy.centerTurnRangeM(40.001)) < 1.0)
        assertTrue(kotlin.math.abs(ElasticDisplayPolicy.centerTurnRangeM(79.999) - ElasticDisplayPolicy.centerTurnRangeM(80.001)) < 1.0)
        // 단조 증가
        assertTrue(ElasticDisplayPolicy.centerTurnRangeM(30.0) < ElasticDisplayPolicy.centerTurnRangeM(60.0))
        assertTrue(ElasticDisplayPolicy.centerTurnRangeM(60.0) < ElasticDisplayPolicy.centerTurnRangeM(100.0))
    }

    @Test
    fun `V069_2 탄력 거리 밖은 직진 안은 회전 대각선 화살표로 전환한다`() {
        // 50km/h → 575m(v0.70 연속 보간). 2~3km 전에는 직진(↑)
        assertEquals("straight", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 2500.0, 50.0))
        assertEquals("straight", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("right", 900.0, 50.0))
        assertEquals("left", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 500.0, 50.0))
        // 대각선도 같은 탄력 거리로 전환
        assertEquals("straight", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("slight_left", 2500.0, 50.0))
        assertEquals("slight_left", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("slight_left", 520.0, 50.0))
        // 100km/h → 900m
        assertEquals("straight", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("right", 1200.0, 100.0))
        assertEquals("right", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("right", 800.0, 100.0))
        // 30km/h → 335.7m
        assertEquals("left", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 300.0, 30.0))
        assertEquals("straight", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 460.0, 30.0))
        // 도착·출발·직진은 그대로, 거리 모름(-1)도 그대로
        assertEquals("arrive", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("arrive", 2500.0, 50.0))
        assertEquals("left", ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", -1.0, 50.0))
    }

    // ── ③⑤ 대각선·좌우 방향 절대 뒤집지 않기 ─────────────────────────────
    @Test
    fun `V069_3 안내 문장의 대각선을 좌우 대각선 방향으로 읽는다`() {
        assertEquals("slight_left", CenterManeuverPolicy.inferFromInstruction("straight", "왼쪽 대각선 방향"))
        assertEquals("slight_right", CenterManeuverPolicy.inferFromInstruction("", "오른쪽 대각선 방향으로 진행"))
        assertEquals("slight_left", CenterManeuverPolicy.inferFromInstruction("straight", "좌대각선"))
        assertEquals("slight_right", CenterManeuverPolicy.inferFromInstruction(null, "우대각선"))
        // 이미 방향이 있으면 유지
        assertEquals("left", CenterManeuverPolicy.inferFromInstruction("left", "왼쪽 대각선 방향"))
        assertEquals("right", CenterManeuverPolicy.inferFromInstruction("right", "대각선"))
        // 대각선 표기가 없는 직진은 그대로
        assertEquals("straight", CenterManeuverPolicy.inferFromInstruction("straight", "직진하세요"))
        assertTrue(CenterManeuverPolicy.isDiagonal("slight_left"))
        assertTrue(CenterManeuverPolicy.isDiagonal("slight_right"))
        assertFalse(CenterManeuverPolicy.isDiagonal("left"))
    }

    @Test
    fun `V069_4 좌회전과 우회전 화살표는 기하 각도가 반대여도 절대 뒤집히지 않는다`() {
        // v6.8 은 기하 각도를 우선해 좌/우를 뒤집었다 — 이제 안내 방향 표기가 우선이다
        assertEquals("left", CenterManeuverPolicy.resolveCenter("left", 40.0))
        assertEquals("right", CenterManeuverPolicy.resolveCenter("right", -40.0))
        assertEquals("slight_left", CenterManeuverPolicy.resolveCenter("slight_left", 30.0))
        assertEquals("slight_right", CenterManeuverPolicy.resolveCenter("slight_right", -30.0))
        // 대각선은 기하 각도가 작아도 직진으로 덮이지 않는다
        assertEquals("slight_left", CenterManeuverPolicy.resolveCenter("slight_left", -10.0))
        assertEquals("slight_right", CenterManeuverPolicy.resolveCenter("slight_right", 5.0))
        assertEquals("sharp_left", CenterManeuverPolicy.resolveCenter("sharp_left", 90.0))
        // v0.70 (화살표-09): 명시적 "직진" 안내는 기하 보완으로 좌/우가 되지 않는다 — 방향 표기가 없는 분기만 보완
        assertEquals("straight", CenterManeuverPolicy.resolveCenter("straight", 40.0))
        assertEquals("straight", CenterManeuverPolicy.resolveCenter("straight", -40.0))
        assertEquals("right", CenterManeuverPolicy.resolveCenter("merge", 40.0))
        assertEquals("left", CenterManeuverPolicy.resolveCenter("fork", -40.0))
        assertEquals("straight", CenterManeuverPolicy.resolveCenter("merge", 10.0))
        assertEquals("straight", CenterManeuverPolicy.resolveCenter("merge", 175.0))
        // 회전교차로·유턴은 기하로 덮지 않는다
        assertEquals("roundabout", CenterManeuverPolicy.resolveCenter("roundabout", 40.0))
        assertEquals("uturn", CenterManeuverPolicy.resolveCenter("uturn", -40.0))
        assertEquals(-1, CenterManeuverPolicy.sideSign("left"))
        assertEquals(1, CenterManeuverPolicy.sideSign("slight_right"))
        assertEquals(0, CenterManeuverPolicy.sideSign("straight"))
    }

    // ── ④⑦ 갈림길 종류 ───────────────────────────────────────────────────
    @Test
    fun `V069_5 지하차도 옆길과 고가도로 옆길은 전용 그림 종류다`() {
        assertEquals(LaneForkKind.UNDERPASS_SIDE, LaneForkPolicy.kindFor(underpass = "side"))
        assertEquals(LaneForkKind.UNDERPASS_SIDE, LaneForkPolicy.kindFor(underpass = "side_left"))
        assertEquals(LaneForkKind.UNDERPASS, LaneForkPolicy.kindFor(underpass = "enter"))
        assertEquals(LaneForkKind.OVERPASS, LaneForkPolicy.kindFor(structureKind = "overpass"))
        assertEquals(LaneForkKind.OVERPASS_SIDE, LaneForkPolicy.kindFor(structureKind = "overpass_side"))
        assertTrue(LaneForkPolicy.usesDedicatedGraphic(LaneForkKind.UNDERPASS_SIDE))
        assertTrue(LaneForkPolicy.usesDedicatedGraphic(LaneForkKind.OVERPASS_SIDE))
        assertEquals(1, LaneForkPolicy.sideFor("straight", underpass = "side"))
        assertEquals(-1, LaneForkPolicy.sideFor("straight", underpass = "side_left"))
    }

    // ── ⑥ 현재 위치/도로명 표시 ────────────────────────────────────────────
    @Test
    fun `V069_6 고속도로는 고속도로명 일반도로는 시도 군구 동을 표시한다`() {
        assertEquals("경부고속도로", LocationLabelPolicy.formatHighwayName("경부고속도로"))
        assertEquals("경부고속도로", LocationLabelPolicy.formatHighwayName("경부"))
        assertEquals("인천국제공항고속도로", LocationLabelPolicy.formatHighwayName("인천국제공항고속도로(공항방향)"))
        assertEquals("경인고속도로", LocationLabelPolicy.formatHighwayName("", "경인고속도로 진입"))
        assertEquals("인천 서구 가정동", LocationLabelPolicy.formatAdminLabel("인천광역시 서구 가정동"))
        assertEquals("서울 강남구 역삼동", LocationLabelPolicy.formatAdminLabel("서울특별시 강남구 역삼동"))
        assertEquals("경기 수원시 영통구 영통동", LocationLabelPolicy.formatAdminLabel("경기도 수원시 영통구 영통동"))
        assertEquals("인천 서구 가정동", LocationLabelPolicy.parseAdminFromAddressLine("대한민국 인천광역시 서구 가정동 123-4"))
        assertEquals("서울 강남구 역삼동", LocationLabelPolicy.parseAdminFromAddressLine("서울특별시 강남구 역삼동 456"))
        assertEquals("인천 서구 가정동", LocationLabelPolicy.composeAdminLabel("인천광역시", "서구", "가정동"))
        // 고속도로면 고속도로명, 일반도로면 행정동, 없으면 기존 도로명 폴백
        assertEquals(
            "인천국제공항고속도로",
            LocationLabelPolicy.locationLabelFor("highway", "인천국제공항고속도로", "인천 중구 운서동")
        )
        assertEquals(
            "인천 서구 가정동",
            LocationLabelPolicy.locationLabelFor("general", "가정로", "인천 서구 가정동")
        )
        assertEquals("가정로", LocationLabelPolicy.locationLabelFor("general", "가정로", ""))
        // 고속도로인데 도로명이 없으면 안내 문구의 고속도로명으로 폴백
        assertEquals(
            "경인고속도로",
            LocationLabelPolicy.locationLabelFor("highway", "", "인천 계양구", "경인고속도로 진입")
        )
    }

    // ── ⑧ 출발·도착 상세 + 건물 외곽선 ────────────────────────────────────
    @Test
    fun `V069_7 출발 도착 상세 명칭은 건물명과 행정동을 합치고 요약에 반영된다`() {
        assertEquals("인천경찰청 · 인천 서구 가정동", PlaceDetailPolicy.compose("인천경찰청", "인천 서구 가정동"))
        assertEquals("인천 서구 가정동", PlaceDetailPolicy.compose("", "인천 서구 가정동"))
        assertEquals("가정로", PlaceDetailPolicy.compose("", "", "가정로"))
        assertEquals("", PlaceDetailPolicy.compose("", "", ""))
        // 행정동이 이름에 이미 들어 있으면 중복하지 않는다
        assertEquals("인천 서구 가정동 주차장", PlaceDetailPolicy.compose("인천 서구 가정동 주차장", "인천 서구 가정동"))
        val pts = listOf(
            SummaryPoint("depart", "출발", "처음 안내"),
            SummaryPoint("turn", "좌회전", "가정로"),
            SummaryPoint("arrive", "목적지 도착", "총 5.2km · 약 18분")
        )
        val out = PlaceDetailPolicy.enrichSummary(pts, "인천 서구 가정동 · ○○아파트", "인천경찰청 · 인천 서구 가정동")
        assertEquals("인천 서구 가정동 · ○○아파트", out[0].detail)
        assertEquals("가정로", out[1].detail)
        assertEquals("인천경찰청 · 인천 서구 가정동 · 총 5.2km · 약 18분", out[2].detail)
        // 상세가 비면 원래 그대로
        assertEquals(pts, PlaceDetailPolicy.enrichSummary(pts, "", ""))
    }

    @Test
    fun `V069_8 건물 외곽선 직렬화는 닫힌 고리로 복원되고 없는 데이터는 빈 문자열이다`() {
        val poly = listOf(
            doubleArrayOf(37.523500, 126.677900),
            doubleArrayOf(37.523600, 126.677900),
            doubleArrayOf(37.523600, 126.678100),
            doubleArrayOf(37.523500, 126.677900)
        )
        val enc = PlaceOutlineCodec.encode(poly)
        assertTrue(enc.contains("37.523500,126.677900"))
        val dec = PlaceOutlineCodec.decode(enc)
        assertEquals(4, dec.size)
        assertEquals(dec.first()[0], dec.last()[0], 1e-9)
        assertEquals(dec.first()[1], dec.last()[1], 1e-9)
        assertEquals("", PlaceOutlineCodec.encode(listOf(doubleArrayOf(37.5, 126.6), doubleArrayOf(37.6, 126.7))))
        assertEquals("", PlaceOutlineCodec.encode(emptyList()))
        assertTrue(PlaceOutlineCodec.decode("").isEmpty())
        assertTrue(PlaceOutlineCodec.decode("bad;data").isEmpty())
        // 한국 밖 좌표는 버린다
        assertEquals("", PlaceOutlineCodec.encode(listOf(
            doubleArrayOf(10.0, 10.0), doubleArrayOf(10.1, 10.1), doubleArrayOf(10.2, 10.2)
        )))
    }
}
