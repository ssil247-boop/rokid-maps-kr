package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.HeadingUpPolicy
import com.rokid.hud.shared.guide.TrafficInfoPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.RouteMessage
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.9 공용 정책 테스트 — ① 속도별 탄력 표시([ElasticDisplayPolicy]) ·
 * ③④ 탄력 Heading-Up 회전·마커/나침반 회전각([HeadingUpPolicy]) ·
 * ⑧ 실시간 교통 혼잡도 범위([TrafficInfoPolicy]) · 프로토콜 `trfRg` 왕복.
 */
class V59PoliciesTest {

    // ── ① 속도별 탄력 표시 ────────────────────────────────────────────────

    @Test
    fun `v6_2 교차로 화살표 전환 거리는 7초 리드로 속도에 비례하고 80~220m 로 제한된다`() {
        // v6.2: 리드 4.5→7.0초, 최소 30→80m, 최대 160→220m
        assertEquals(7.0, ElasticDisplayPolicy.TURN_LEAD_SEC, 1e-9)
        assertEquals(80.0, ElasticDisplayPolicy.TURN_MIN_RANGE_M, 1e-9)
        assertEquals(220.0, ElasticDisplayPolicy.TURN_MAX_RANGE_M, 1e-9)
        assertEquals(0.5, ElasticDisplayPolicy.FORWARD_PREDICT_SEC, 1e-9)
        // 속도를 모르면 도심 기본 50km/h → 50/3.6*7.0 = 97.22m
        assertEquals(97.222222, ElasticDisplayPolicy.turnRangeM(Double.NaN), 0.001)
        assertEquals(97.222222, ElasticDisplayPolicy.turnRangeM(-1.0), 0.001)
        // 저속·정체(30km/h 이하)도 최소 80m 전부터 표시
        assertEquals(80.0, ElasticDisplayPolicy.turnRangeM(30.0), 1e-9)
        assertEquals(80.0, ElasticDisplayPolicy.turnRangeM(10.0), 1e-9)
        assertEquals(97.222222, ElasticDisplayPolicy.turnRangeM(50.0), 0.001)
        assertEquals(155.555556, ElasticDisplayPolicy.turnRangeM(80.0), 0.001)
        assertEquals(194.444444, ElasticDisplayPolicy.turnRangeM(100.0), 0.001)
        assertEquals(220.0, ElasticDisplayPolicy.turnRangeM(180.0), 1e-9)
        // 100km/h 는 50km/h 보다 더 일찍
        assertTrue(ElasticDisplayPolicy.turnRangeM(100.0) > ElasticDisplayPolicy.turnRangeM(50.0))
    }

    @Test
    fun `차선 안내 거리는 8초 리드로 60~350m 이고 완만한 꺾임은 9초 리드로 70~380m 이다`() {
        assertEquals(111.111, ElasticDisplayPolicy.laneRangeM(50.0), 0.01)
        assertEquals(222.222, ElasticDisplayPolicy.laneRangeM(100.0), 0.01)
        assertEquals(60.0, ElasticDisplayPolicy.laneRangeM(10.0), 1e-9)
        assertEquals(350.0, ElasticDisplayPolicy.laneRangeM(180.0), 1e-9)
        assertEquals(125.0, ElasticDisplayPolicy.laneChangeRangeM(50.0), 1e-9)
        assertEquals(70.0, ElasticDisplayPolicy.laneChangeRangeM(10.0), 1e-9)
        assertEquals(380.0, ElasticDisplayPolicy.laneChangeRangeM(180.0), 1e-9)
    }

    @Test
    fun `범위 판정 경계와 거리를 모를 때의 기본값이 맞다`() {
        // v6.2: 50km/h 전환 범위 97.22m + 0.5초 전방 예측 6.94m = 104.17m
        assertTrue(ElasticDisplayPolicy.withinTurnRange(50.0, 104.1))
        assertFalse(ElasticDisplayPolicy.withinTurnRange(50.0, 104.3))
        assertFalse(ElasticDisplayPolicy.withinTurnRange(50.0, -1.0))
        assertFalse(ElasticDisplayPolicy.withinTurnRange(50.0, Double.NaN))
        // 차선은 거리를 모르면(-1·NaN) 기존처럼 표시한다
        assertTrue(ElasticDisplayPolicy.withinLaneRange(50.0, -1.0))
        assertTrue(ElasticDisplayPolicy.withinLaneRange(50.0, Double.NaN))
        assertTrue(ElasticDisplayPolicy.withinLaneRange(50.0, 111.1))
        assertFalse(ElasticDisplayPolicy.withinLaneRange(50.0, 111.2))
        // 같은 200m 라도 50km/h 에선 밖, 100km/h 에선 안
        assertFalse(ElasticDisplayPolicy.withinLaneRange(50.0, 200.0))
        assertTrue(ElasticDisplayPolicy.withinLaneRange(100.0, 200.0))
    }

    // ── ③④ 탄력 Heading-Up 회전·마커·나침반 ───────────────────────────────

    @Test
    fun `탄력 지도 회전은 목표 방위의 반대 회전각으로 부드럽게 다가가고 한 번에 22도를 넘지 않는다`() {
        // 동쪽 진행(bearing 90°) → 지도 캔버스 회전 -90°
        val step1 = HeadingUpPolicy.elasticMapRotationDeg(0.0, 90.0, dtMs = 100L)
        assertTrue("왼쪽(음수)으로 회전해야 한다: $step1", step1 < 0.0)
        assertTrue("한 번에 22° 이하: $step1", step1 >= -22.0)
        // 여러 번 갱신하면 -90° 에 수렴
        var cur = 0.0
        repeat(40) { cur = HeadingUpPolicy.elasticMapRotationDeg(cur, 90.0, dtMs = 200L) }
        assertEquals(-90.0, cur, 0.5)
        // 한 번의 최대 회전 제한
        assertEquals(22.0, kotlin.math.abs(HeadingUpPolicy.elasticMapRotationDeg(0.0, 180.0, dtMs = 1000L)), 1e-9)
        // 0°/360° 경계를 짧은 쪽으로 넘어간다
        val crossing = HeadingUpPolicy.elasticMapRotationDeg(350.0, 10.0, dtMs = 100L)
        assertTrue("350° 에서 10°(→ -10°)로 짧은 쪽: $crossing", crossing > 350.0 || crossing < 0.0)
        // 잘못된 값은 유지
        assertEquals(12.0, HeadingUpPolicy.elasticMapRotationDeg(12.0, Double.NaN, 100L), 1e-9)
    }

    @Test
    fun `지도 회전각에 맞춘 마커 회전은 화면 회전 0도로 화살표가 늘 위를 가리키고 나침반은 같은 방향으로 돈다`() {
        // osmdroid 마커 화면 회전 = -지도회전 - 마커회전
        for (bearing in listOf(0.0, 45.0, 90.0, 180.0, 270.0, 359.0)) {
            val mapDeg = HeadingUpPolicy.mapRotationDeg(bearing)
            val markerDeg = HeadingUpPolicy.markerRotationDegForMap(mapDeg)
            assertEquals("bearing $bearing", 0.0, -mapDeg - markerDeg, 1e-9)
        }
        // 나침반은 지도 회전각과 같은 방향 (동쪽 진행 = -90° → 북쪽이 왼쪽으로 90°)
        assertEquals(-90.0, HeadingUpPolicy.compassRotationDegForMap(-90.0), 1e-9)
        assertEquals(0.0, HeadingUpPolicy.compassRotationDegForMap(Double.NaN), 1e-9)
    }

    // ── ⑧ 실시간 교통 혼잡도 ─────────────────────────────────────────────

    @Test
    fun `혼잡도 라벨과 색·단색 HUD 알파·점선 규칙이 맞다`() {
        assertEquals("정보없음", TrafficInfoPolicy.label(0))
        assertEquals("원활", TrafficInfoPolicy.label(1))
        assertEquals("서행", TrafficInfoPolicy.label(2))
        assertEquals("지체", TrafficInfoPolicy.label(3))
        assertEquals("정체", TrafficInfoPolicy.label(4))
        // v6.0 P4-05: 0..4 밖의 값은 정체로 승격하지 않고 정보없음(0)으로 본다
        assertEquals("정보없음", TrafficInfoPolicy.label(9))
        assertFalse(TrafficInfoPolicy.isCongested(0))
        assertFalse(TrafficInfoPolicy.isCongested(1))
        assertTrue(TrafficInfoPolicy.isCongested(2))
        assertTrue(TrafficInfoPolicy.isCongested(4))
        // 폰 색: 서행·지체·정체가 서로 다르고 원활과 다르다
        val colors = (1..4).map { TrafficInfoPolicy.phoneColor(it) }.toSet()
        assertEquals(4, colors.size)
        assertEquals(0xFF1E88E5.toInt(), TrafficInfoPolicy.phoneColor(1))
        assertTrue(TrafficInfoPolicy.hudDashed(3))
        assertTrue(TrafficInfoPolicy.hudDashed(4))
        assertFalse(TrafficInfoPolicy.hudDashed(2))
        assertTrue(TrafficInfoPolicy.hudAlpha(4) < TrafficInfoPolicy.hudAlpha(2))
    }

    @Test
    fun `혼잡 구간 문자열을 인코딩·디코딩하고 연속 구간을 묶는다`() {
        val levels = intArrayOf(0, 1, 2, 2, 3, 1, 4, 4, 0)
        val encoded = TrafficInfoPolicy.encodeRanges(levels)
        assertEquals("2-3:2,4-4:3,6-7:4", encoded)
        // 원활(1)은 싣지 않으므로 디코딩하면 0(정보없음)으로 돌아온다
        assertArrayEquals(intArrayOf(0, 0, 2, 2, 3, 0, 4, 4, 0), TrafficInfoPolicy.decodeRanges(encoded, levels.size))
        // 원활(0·1)만 있으면 빈 문자열
        assertEquals("", TrafficInfoPolicy.encodeRanges(intArrayOf(0, 1, 1, 0)))
        // 빈 문자열·잘못된 값은 안전하게 0
        assertArrayEquals(IntArray(4), TrafficInfoPolicy.decodeRanges("", 4))
        assertArrayEquals(IntArray(4), TrafficInfoPolicy.decodeRanges("bad,1-2:x", 4))
        // 범위를 벗어난 인덱스는 무시
        assertEquals(4, TrafficInfoPolicy.decodeRanges("0-99:4", 4)[0])
        // 묶인 범위
        val spans = TrafficInfoPolicy.congestedSpans(encoded, levels.size)
        assertEquals(3, spans.size)
        assertEquals(TrafficInfoPolicy.TrafficSpan(2, 3, 2), spans[0])
        assertEquals(TrafficInfoPolicy.TrafficSpan(4, 4, 3), spans[1])
        assertEquals(TrafficInfoPolicy.TrafficSpan(6, 7, 4), spans[2])
        assertEquals(4, TrafficInfoPolicy.worstLevel(encoded, levels.size))
        assertEquals(0, TrafficInfoPolicy.worstLevel("", 4))
    }

    @Test
    fun `경로 메시지가 교통 혼잡 구간 문자열을 프로토콜 trfRg 로 왕복한다`() {
        val msg = RouteMessage(
            waypoints = listOf(Waypoint(37.5, 127.0), Waypoint(37.501, 127.0), Waypoint(37.502, 127.0)),
            totalDistance = 222.0, totalDuration = 40.0, mode = "driving",
            walkRanges = "", trafficRanges = "0-1:4"
        )
        val json = ProtocolCodec.encodeRoute(msg)
        assertTrue("trfRg 필드 포함: $json", json.contains("trfRg"))
        val parsed = ProtocolCodec.decode(json) as ParsedMessage.Route
        assertEquals("0-1:4", parsed.msg.trafficRanges)
        assertNotEquals(0, parsed.msg.waypoints.size)
        // 없으면 빈 문자열(하위 호환)
        val noTraffic = ProtocolCodec.encodeRoute(msg.copy(trafficRanges = ""))
        assertFalse(noTraffic.contains("trfRg"))
        assertEquals("", (ProtocolCodec.decode(noTraffic) as ParsedMessage.Route).msg.trafficRanges)
    }
}
