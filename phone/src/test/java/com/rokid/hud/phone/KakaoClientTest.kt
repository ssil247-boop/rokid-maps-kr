package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 (#6) 단위 테스트 — 카카오모빌리티 공식 길찾기·카카오 로컬(공식 키워드 검색) 응답 파싱.
 * 응답 구조는 2026-12-19 공식 API 에 실제로 요청해 받은 응답의 필드·문장을 그대로 따랐다.
 */
class KakaoClientTest {

    private val directionsJson = """
    {
      "trans_id": "test",
      "routes": [{
        "result_code": 0,
        "result_msg": "길찾기 성공",
        "summary": {"distance": 39060, "duration": 3866, "fare": {"taxi": 40000, "toll": 3600}},
        "sections": [{
          "roads": [
            {"name": "구월로", "distance": 401, "duration": 81, "traffic_state": 3, "traffic_speed": 23.0,
             "vertexes": [126.7052, 37.4563, 126.7060, 37.4565, 126.7070, 37.4568]},
            {"name": "경인고속도로", "distance": 9000, "duration": 600, "traffic_state": 4, "traffic_speed": 75.0,
             "vertexes": [126.7070, 37.4568, 126.7100, 37.4700, 126.7200, 37.4800]}
          ],
          "guides": [
            {"name": "출발지", "x": 126.7052, "y": 37.4563, "distance": 0, "duration": 0, "type": 100, "guidance": "출발지", "road_index": 0},
            {"name": "가좌IC", "x": 126.7070, "y": 37.4568, "distance": 401, "duration": 81, "type": 5, "guidance": "경인고속도로 서울 방면으로 왼쪽 방향", "road_index": 0},
            {"name": "서인천IC", "x": 126.7100, "y": 37.4700, "distance": 2000, "duration": 200, "type": 10, "guidance": "고속도로 입구", "road_index": 1},
            {"name": "인천TG", "x": 126.7150, "y": 37.4750, "distance": 300, "duration": 20, "type": 84, "guidance": "톨게이트 진입", "road_index": 1},
            {"name": "목적지", "x": 126.7200, "y": 37.4800, "distance": 0, "duration": 0, "type": 101, "guidance": "목적지", "road_index": -1}
          ]
        }]
      }]
    }
    """.trimIndent()

    @Test
    fun `카카오모빌리티 길찾기 응답을 경로와 스텝으로 파싱한다`() {
        val routes = KakaoDirectionsClient.parseRoutes(directionsJson)
        assertEquals(1, routes.size)
        val r = routes[0]
        assertEquals(39060.0, r.totalDistance, 0.01)
        assertEquals(3866.0, r.totalDuration, 0.01)
        assertEquals(3600, r.fareWon) // summary.fare.toll → 통행료
        assertEquals("driving", r.mode)
        assertEquals(5, r.steps.size)
        assertTrue(r.waypoints.size >= 5)
        assertEquals(37.4563, r.waypoints.first().latitude, 0.0001)
        assertEquals(126.7200, r.waypoints.last().longitude, 0.0001)

        val depart = r.steps[0]
        assertEquals("depart", depart.maneuver)

        val direction = r.steps[1]
        assertEquals("경인고속도로 서울 방면으로 왼쪽 방향", direction.guideText)
        assertEquals("가좌IC", direction.guideName)
        assertEquals("구월로", direction.roadName)
        assertEquals("slight_left", direction.maneuver)
        assertEquals("general", direction.roadClass)

        val entry = r.steps[2]
        assertEquals("고속도로 입구", entry.guideText)
        assertEquals("서인천IC", entry.guideName)
        assertEquals("경인고속도로", entry.roadName)
        assertEquals("highway", entry.roadClass)
        assertEquals(101, entry.turnType)
        assertEquals("ramp", entry.maneuver)

        val toll = r.steps[3]
        assertEquals("톨게이트 진입", toll.guideText)
        assertEquals("인천TG", toll.guideName)
        assertEquals(0, toll.turnType)
        assertEquals("straight", toll.maneuver)

        assertEquals("arrive", r.steps[4].maneuver)

        // 파싱한 스텝이 v5.3 고속도로 안내로 그대로 이어진다
        val g = V53HighwayGuidancePolicy.guideFor(entry, null, direction)
        assertNotNull(g)
        assertEquals(HighwayGuideKind.ENTER, g!!.kind)
        assertEquals("서인천IC", g.icName)
        assertEquals("경인고속도로", g.highwayName)
        assertEquals("서울", g.direction)
        assertEquals("잠시 후 경인고속도로로 진입하세요.", V53HighwayGuidancePolicy.atTurnVoice(g))
    }

    @Test
    fun `안내 문장을 maneuver 와 turnType 으로 옮긴다`() {
        assertEquals("left", KakaoDirectionsClient.maneuverFromGuidance("간석오거리 방면으로 좌회전"))
        assertEquals("right", KakaoDirectionsClient.maneuverFromGuidance("우회전"))
        assertEquals("slight_right", KakaoDirectionsClient.maneuverFromGuidance("오른쪽 직진"))
        assertEquals("ramp", KakaoDirectionsClient.maneuverFromGuidance("고속도로 입구"))
        assertEquals("exit", KakaoDirectionsClient.maneuverFromGuidance("도시고속도로 출구"))
        assertEquals("straight", KakaoDirectionsClient.maneuverFromGuidance("12시 방향"))
        assertEquals(101, KakaoDirectionsClient.turnTypeFromGuidance("고속도로 입구"))
        assertEquals(114, KakaoDirectionsClient.turnTypeFromGuidance("도시고속도로 출구"))
        assertEquals(0, KakaoDirectionsClient.turnTypeFromGuidance("12시 방향"))
    }

    @Test
    fun `카카오 로컬 키워드 검색 응답을 장소로 파싱한다`() {
        val body = """
        {"documents":[
          {"place_name":"인천광역시청","category_name":"정부,공공기관 > 지방자치단체","road_address_name":"인천 남동구 정각로 29","address_name":"인천 남동구 정부로","x":"126.7052","y":"37.4563"},
          {"place_name":"서울역","category_name":"교통,수송 > 지하철,전철","road_address_name":"","address_name":"서울 중구 한강대로 405","x":"126.9707","y":"37.5547"}
        ]}
        """.trimIndent()
        val list = KakaoLocalClient.parse(body)
        assertEquals(2, list.size)
        assertEquals("인천광역시청, 인천 남동구 정각로 29", list[0].displayName)
        assertEquals("지방자치단체", list[0].category)
        assertEquals(37.4563, list[0].lat, 0.0001)
        assertEquals(126.7052, list[0].lng, 0.0001)
        assertEquals("서울역, 서울 중구 한강대로 405", list[1].displayName)
        assertEquals("지하철,전철", list[1].category)
        // 장소 시트 유형이 카카오 분류를 우선 쓴다
        assertEquals("지하철,전철", V53PlaceSheetPolicy.sheet(list[1], null).typeLabel)
    }

    @Test
    fun `공식 https 엔드포인트만 쓰고 키를 하드코딩하지 않는다`() {
        assertEquals("https://apis-navi.kakaomobility.com/v1/directions", KakaoDirectionsClient.BASE_URL)
        assertEquals("https://dapi.kakao.com/v2/local/search/keyword.json", KakaoLocalClient.KEYWORD_URL)
        val dirSrc = repoFile("phone/src/main/java/com/rokid/hud/phone/KakaoDirectionsClient.kt").readText()
        val localSrc = repoFile("phone/src/main/java/com/rokid/hud/phone/KakaoLocalClient.kt").readText()
        for (src in listOf(dirSrc, localSrc)) {
            assertFalse(src.contains("http://"))
            assertTrue(src.contains("KakaoAK "))
            // 실제 키처럼 보이는 32자리 영숫자 문자열이 없다
            assertFalse(Regex("[0-9a-f]{32}").containsMatchIn(src))
            // 비공식 크롤링(지도·길찾기 웹페이지 HTML 긁기) 없음
            assertFalse(src.contains("place.map.kakao.com"))
            assertFalse(src.contains("map.kakao.com/main"))
        }
        // 키가 있어야만 한다: 빈 키는 즉시 안내 예외
        var threw = false
        try { KakaoDirectionsClient.getRoutes(37.4563, 126.7052, 37.5547, 126.9707, "  ") } catch (e: RouteApiKeyRequiredException) { threw = true }
        assertTrue(threw)
        assertTrue(KakaoLocalClient.search("인천광역시청", "  ").isEmpty())
    }

    @Test
    fun `카카오 REST 키가 설정에 저장되고 키 유무를 판단한다`() {
        val store = MemoryStore()
        val keys = RouteApiKeys(provider = RoutingProvider.AUTO, kakaoRestKey = "test-kakao-rest-key")
        RouteApiSettingsStore.save(store, keys)
        val loaded = RouteApiSettingsStore.load(store)
        assertEquals("test-kakao-rest-key", loaded.kakaoRestKey)
        assertTrue(loaded.hasKakao)
        assertFalse(RouteApiSettingsStore.load(MemoryStore()).hasKakao)
        assertTrue(RouteApiSettingsStore.SECRET_KEYS.contains(RouteApiSettingsStore.KEY_KAKAO_REST))
    }

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private class MemoryStore : KeyValueStore {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }
}
