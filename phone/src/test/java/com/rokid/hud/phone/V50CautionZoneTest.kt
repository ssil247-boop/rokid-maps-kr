package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.0 **급커브 · 사고다발 주의 구간** 단위 테스트.
 *
 *  - 경로 곡률(웨이포인트 꺾임각 45° 이상)로 급커브 검출, OSM sharp_curve 표지 → 급커브 구간
 *  - 공공데이터 사고다발지역 JSON 어댑터
 *  - 600m → 300m → 직전(80m) 단계별 **한 번씩만** 음성 예고(중복 없음), 700m 밖으로 나가면 재무장
 *  - 전방(±80°) 필터와 주의 배지 문구
 */
class V50CautionZoneTest {

    private fun northToSouthRoute() = listOf(
        Waypoint(37.5000, 127.0000),
        Waypoint(37.5020, 127.0000),
        Waypoint(37.5040, 127.0000)
    )

    // 600m 북쪽에 있는 구간 하나 (lat +0.0054 ≈ 600m)
    private val zone600 = CautionZone("sharp:1", CautionKind.SHARP_CURVE, 37.5054, 127.0)
    private fun atNorth(distM: Double): Pair<Double, Double> = 37.5054 - distM / 111_320.0 to 127.0

    // ── 1. 급커브 검출 ───────────────────────────────────────────────────

    @Test
    fun `v6_2 웨이포인트가 120도 이상 꺾이거나 누적 60도 헤어핀인 곳을 급커브로 찾는다`() {
        // v6.2 P1-04: 정점 하나만 58° 꺾인 보통 교차로는 급커브가 아니다 — 120° 이상만
        val gentle = listOf(
            Waypoint(37.5000, 127.0000),
            Waypoint(37.5010, 127.0000),
            Waypoint(37.5015, 127.0010)
        )
        assertTrue("58° 단일 꺾임은 급커브 아님", CautionZonePolicy.sharpCurvesFromWaypoints(gentle).isEmpty())
        // 북쪽으로 가다가 남동쪽(147°)으로 147° 꺾이는 급커브
        val pts = listOf(
            Waypoint(37.5000, 127.0000),
            Waypoint(37.5010, 127.0000),
            Waypoint(37.50045, 127.00045)
        )
        val curves = CautionZonePolicy.sharpCurvesFromWaypoints(pts)
        assertTrue(curves.isNotEmpty())
        assertEquals(CautionKind.SHARP_CURVE, curves[0].kind)
        assertEquals(37.5010, curves[0].lat, 0.0001)
        // 직선 경로에는 급커브가 없다
        assertTrue(CautionZonePolicy.sharpCurvesFromWaypoints(northToSouthRoute()).isEmpty())
        // 웨이포인트가 2개 이하면 없음
        assertTrue(CautionZonePolicy.sharpCurvesFromWaypoints(pts.take(2)).isEmpty())
    }

    @Test
    fun `OSM sharp_curve 표지만 급커브 구간으로 바꾼다`() {
        val features = listOf(
            RoadSignFeature("osm:1", RoadSignKind.SHARP_CURVE, 37.51, 127.0, "급커브"),
            RoadSignFeature("osm:2", RoadSignKind.PEDESTRIAN, 37.52, 127.0, "횡단보도")
        )
        val zones = CautionZonePolicy.fromRoadSignFeatures(features)
        assertEquals(1, zones.size)
        assertEquals("osm:1", zones[0].id)
        assertEquals(CautionKind.SHARP_CURVE, zones[0].kind)
    }

    @Test
    fun `공공데이터 사고다발지역 JSON 을 구간으로 읽는다`() {
        val body = """
            [{"spotNm":"인천 남동구 사고다발","wgs84Lat":"37.4563","wgs84Lon":"126.7052","cnt":"7"},
             {"spotNm":"좌표 없음","wgs84Lat":"","wgs84Lon":""}]
        """.trimIndent()
        val zones = CautionZonePolicy.parseAccidentProneJson(body)
        assertEquals(1, zones.size)
        assertEquals(CautionKind.ACCIDENT, zones[0].kind)
        assertEquals("인천 남동구 사고다발", zones[0].name)
        assertEquals(37.4563, zones[0].lat, 0.0001)
        assertTrue(CautionZonePolicy.parseAccidentProneJson("not json").isEmpty())
    }

    // ── 2. 단계별 중복 없는 예고 ─────────────────────────────────────────

    @Test
    fun `600m_300m_직전 단계는 구간마다 한 번씩만 예고한다`() {
        val tracker = CautionZonePolicy.Tracker()
        val zones = listOf(zone600)

        // 600m 밖(650m)에서는 아무 것도 없다
        val (lat650, lng) = atNorth(650.0)
        assertTrue(tracker.onLocation(lat650, lng, 0f, zones).isEmpty())

        // 600m → 600 단계 1회
        val (lat590, _) = atNorth(590.0)
        val a1 = tracker.onLocation(lat590, lng, 0f, zones)
        assertEquals(1, a1.size)
        assertEquals(CautionZonePolicy.Stage.ADVANCE_600, a1[0].stage)
        assertEquals("약 600미터 앞에 급커브 구간입니다.", a1[0].speech)

        // 같은 거리에서 다시 호출해도 중복 없음
        assertTrue(tracker.onLocation(lat590, lng, 0f, zones).isEmpty())

        // 300m → 300 단계 1회
        val (lat295, _) = atNorth(295.0)
        val a2 = tracker.onLocation(lat295, lng, 0f, zones)
        assertEquals(1, a2.size)
        assertEquals(CautionZonePolicy.Stage.ADVANCE_300, a2[0].stage)
        assertTrue(a2[0].speech.contains("300미터"))
        assertTrue(a2[0].speech.contains("속도를 줄이세요"))
        assertTrue(tracker.onLocation(lat295, lng, 0f, zones).isEmpty())

        // 80m 안 → 직전 1회
        val (lat70, _) = atNorth(70.0)
        val a3 = tracker.onLocation(lat70, lng, 0f, zones)
        assertEquals(1, a3.size)
        assertEquals(CautionZonePolicy.Stage.IMMINENT, a3[0].stage)
        assertTrue(a3[0].speech.contains("감속하세요"))
        assertTrue(tracker.onLocation(lat70, lng, 0f, zones).isEmpty())
        assertEquals(3, tracker.spokenKeys().size)
    }

    @Test
    fun `한 번에 여러 단계를 건너뛰면 가장 급한 단계 하나만 읽고 나머지는 다시 읽지 않는다`() {
        val tracker = CautionZonePolicy.Tracker()
        val zones = listOf(zone600)
        val (lat250, lng) = atNorth(250.0)
        val alerts = tracker.onLocation(lat250, lng, 0f, zones)
        assertEquals(1, alerts.size)
        assertEquals(CautionZonePolicy.Stage.ADVANCE_300, alerts[0].stage)
        // 건너뛴 600 단계로 돌아가도 다시 읽지 않는다
        val (lat500, _) = atNorth(500.0)
        assertTrue(tracker.onLocation(lat500, lng, 0f, zones).isEmpty())
    }

    @Test
    fun `구간이 700m 밖으로 멀어지면 다시 접근할 때 다시 예고한다`() {
        val tracker = CautionZonePolicy.Tracker()
        val zones = listOf(zone600)
        val (lat295, lng) = atNorth(295.0)
        assertEquals(1, tracker.onLocation(lat295, lng, 0f, zones).size)
        // 800m 밖으로 벗어남 → 기록 해제
        val (lat800, _) = atNorth(800.0)
        assertTrue(tracker.onLocation(lat800, lng, 0f, zones).isEmpty())
        assertTrue(tracker.spokenKeys().isEmpty())
        // 다시 295m 로 접근 → 다시 예고
        assertEquals(1, tracker.onLocation(lat295, lng, 0f, zones).size)
    }

    @Test
    fun `사고다발 구간은 사고다발 문구로 예고하고 배지 문구를 만든다`() {
        val accident = CautionZone("acc:1", CautionKind.ACCIDENT, 37.5054, 127.0)
        val tracker = CautionZonePolicy.Tracker()
        val (lat, lng) = atNorth(280.0)
        val alerts = tracker.onLocation(lat, lng, 0f, listOf(accident))
        assertEquals(1, alerts.size)
        assertEquals("약 300미터 앞에 사고다발 구간입니다. 주의하세요.", alerts[0].speech)
        assertEquals("사고다발 구간 280m", CautionZonePolicy.badgeText(CautionKind.ACCIDENT, 280))
        assertEquals("급커브 주의구간 120m", CautionZonePolicy.badgeText(CautionKind.SHARP_CURVE, 120))
    }

    @Test
    fun `뒤쪽 구간은 전방 필터에서 제외하고 가까운 순으로 정렬한다`() {
        val near = CautionZone("n", CautionKind.SHARP_CURVE, 37.5054 - 500.0 / 111_320.0, 127.0)
        val far = CautionZone("f", CautionKind.ACCIDENT, 37.5054 - 200.0 / 111_320.0, 127.0)
        val behind = CautionZone("b", CautionKind.ACCIDENT, 37.5054 + 300.0 / 111_320.0, 127.0) // 남쪽(뒤)
        val (lat, lng) = atNorth(550.0)
        val ahead = CautionZonePolicy.zonesAhead(lat, lng, 0f, listOf(far, near, behind), 600.0)
        assertEquals(listOf("n", "f"), ahead.map { it.first.id })
        // 범위 밖(차에서 500m 앞)은 400m 필터에서 제외
        val out = CautionZone("out", CautionKind.ACCIDENT, 37.5054 - 50.0 / 111_320.0, 127.0)
        assertTrue(CautionZonePolicy.zonesAhead(lat, lng, 0f, listOf(out), 400.0).isEmpty())
    }
}
