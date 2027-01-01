package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 (#9·#11) 단위 테스트 — 차량 경로 옵션 비교 카드(`실시간 추천`·`무료우선`·`큰길`).
 */
class V53RouteOptionsTest {

    private fun step(dist: Double, road: String = "", cls: String = "") =
        NavigationStep("직진", "straight", dist, dist / 15.0, 37.4563, 126.7052, roadName = road, roadClass = cls)

    private fun route(distM: Double, durSec: Double, steps: List<NavigationStep>, toll: Int = 0) =
        RouteResult(emptyList(), steps, distM, durSec, "driving", fareWon = toll)

    // 공개 좌표·일반 도로명만 사용한 예시(개인 주소 없음)
    private val recResult = route(
        124000.0, 6120.0,
        listOf(step(20000.0, "인주대로", "general"), step(90000.0, "경인고속도로", "highway"), step(14000.0, "서해대로", "general")),
        toll = 4830
    )
    private val freeResult = route(
        142000.0, 9900.0,
        listOf(step(60000.0, "수인로", "general"), step(82000.0, "남동로", "general")),
        toll = 0
    )
    private val mainResult = route(
        126000.0, 6600.0,
        listOf(step(40000.0, "경부고속도로", "highway"), step(86000.0, "경인고속도로", "highway")),
        toll = 6200
    )

    @Test
    fun `큰길 이름과 고속도로 비중을 계산한다`() {
        assertTrue(V53RouteOptionsPolicy.isMainRoadName("경인고속도로"))
        assertTrue(V53RouteOptionsPolicy.isMainRoadName("인주대로"))
        assertTrue(V53RouteOptionsPolicy.isMainRoadName("강변북로"))
        assertFalse(V53RouteOptionsPolicy.isMainRoadName("수인로"))
        // 고속도로 1.0 · 대로 0.6 가중 — 경인고속도로 90000 + (인주대로 20000 + 서해대로 14000) × 0.6
        val score = V53RouteOptionsPolicy.mainRoadScoreMeters(recResult)
        assertEquals(90000.0 + (20000.0 + 14000.0) * 0.6, score, 0.01)
        assertEquals(1.0, V53RouteOptionsPolicy.mainRoadShare(mainResult), 0.001)
        assertTrue(V53RouteOptionsPolicy.mainRoadShare(freeResult) < 0.25)
    }

    @Test
    fun `후보가 세 개면 추천 무료우선 큰길 카드를 만든다`() {
        val cards = V53RouteOptionsPolicy.buildCards(
            listOf(
                DrivingRouteCandidate(recResult, "RECOMMEND", 4830, "kakao"),
                DrivingRouteCandidate(freeResult, "DISTANCE", 0, "kakao"),
                DrivingRouteCandidate(mainResult, "TIME", 6200, "kakao")
            ), 1_700_000_000_000L
        )
        assertEquals(3, cards.size)
        assertEquals(listOf("실시간 추천", "무료우선", "큰길"), cards.map { it.title })
        // 맨 위 큰 시간
        assertEquals("1시간 42분", cards[0].headline)
        assertEquals("2시간 45분", cards[1].headline)
        assertEquals("1시간 50분", cards[2].headline)
        // 거리 · 통행료
        assertEquals("124km · 통행료 4,830원", cards[0].detailLine)
        assertEquals("142km · 통행료 0원", cards[1].detailLine)
        // 최단시간 배지는 가장 빠른 카드에만
        assertEquals("최단시간", cards[0].badge)
        assertEquals("", cards[1].badge)
        assertEquals("", cards[2].badge)
        // 기준 카드는 비교 줄 없음, 나머지는 +시간 · +거리
        assertEquals("", cards[0].compareLine)
        assertEquals("비교 +1시간 3분 · +18km", cards[1].compareLine)
        assertEquals("비교 +8분 · +2km", cards[2].compareLine)
    }

    @Test
    fun `무료 경로가 없으면 통행료 최소로 정직하게 이름 짓는다`() {
        val alt = route(130000.0, 6900.0, listOf(step(130000.0, "경인고속도로", "highway")), toll = 2700)
        val cards = V53RouteOptionsPolicy.buildCards(
            listOf(
                DrivingRouteCandidate(recResult, "RECOMMEND", 4830, "kakao"),
                DrivingRouteCandidate(alt, "ALT", 2700, "kakao")
            )
        )
        assertEquals(2, cards.size)
        assertEquals("통행료 최소", cards[1].title)
        assertEquals("통행료 최소", "통행료 최소") // 문서화: 유료뿐이면 free 라벨을 쓰지 않는다
        assertEquals("2,700원", cards[1].detailLine.substringAfter("통행료 "))
    }

    @Test
    fun `후보가 하나면 추천 카드만 만든다`() {
        val cards = V53RouteOptionsPolicy.buildCards(listOf(DrivingRouteCandidate(recResult, "RECOMMEND", 4830, "tmap")))
        assertEquals(1, cards.size)
        assertEquals(DrivingOptionKind.RECOMMENDED, cards[0].kind)
        assertEquals("실시간 추천", cards[0].title)
    }

    @Test
    fun `큰길 비중이 낮은 후보는 큰길 카드로 만들지 않는다`() {
        val low1 = route(130000.0, 6900.0, listOf(step(130000.0, "수인로", "general")), toll = 0)
        val low2 = route(135000.0, 7200.0, listOf(step(135000.0, "남동로", "general")), toll = 0)
        val cards = V53RouteOptionsPolicy.buildCards(
            listOf(
                DrivingRouteCandidate(recResult, "RECOMMEND", 4830, "kakao"),
                DrivingRouteCandidate(low1, "ALT1", 0, "kakao"),
                DrivingRouteCandidate(low2, "ALT2", 0, "kakao")
            )
        )
        // v0.98 (#3): 추천 + 무료우선 + 국도(일반도로) 까지 — 큰길 비중 0 이라 큰길 카드 없음
        assertEquals(listOf("실시간 추천", "무료우선", "국도(일반도로)"), cards.map { it.title })
    }

    @Test
    fun `비슷한 후보는 한 번만 남긴다`() {
        val almostSame = route(124500.0, 6150.0, listOf(step(124500.0, "경인고속도로", "highway")))
        val list = V53RouteOptionsPolicy.distinct(
            listOf(
                DrivingRouteCandidate(recResult, "RECOMMEND", 4830, "kakao"),
                DrivingRouteCandidate(almostSame, "ALT", 4830, "kakao"),
                DrivingRouteCandidate(freeResult, "DISTANCE", 0, "kakao")
            )
        )
        assertEquals(2, list.size)
        assertTrue(list[0].result === recResult)
        assertTrue(list[1].result === freeResult)
    }

    @Test
    fun `시간·거리 비교 표기`() {
        assertEquals("+1시간 3분", V53RouteOptionsPolicy.signedDuration(3780.0))
        assertEquals("-12분", V53RouteOptionsPolicy.signedDuration(-720.0))
        assertEquals("+0분", V53RouteOptionsPolicy.signedDuration(10.0))
        assertEquals("+18km", V53RouteOptionsPolicy.signedDistance(18000.0))
        assertEquals("-3km", V53RouteOptionsPolicy.signedDistance(-3200.0))
        assertEquals("124km", V53RouteOptionsPolicy.formatDistance(124000.0))
        assertEquals("850m", V53RouteOptionsPolicy.formatDistance(850.0))
        assertEquals("124km · 통행료 4,830원", V53RouteOptionsPolicy.detailLine(124000.0, 4830))
        // 도착 시각 — 시각을 모르면 빈 문자열
        assertEquals("", V53RouteOptionsPolicy.arrivalText(0L, 6120.0))
        assertTrue(V53RouteOptionsPolicy.arrivalText(1_700_000_000_000L, 6120.0).endsWith(" 도착"))
        assertTrue(V53RouteOptionsPolicy.arrivalText(1_700_000_000_000L, 6120.0).contains("오전") ||
            V53RouteOptionsPolicy.arrivalText(1_700_000_000_000L, 6120.0).contains("오후"))
    }
}
