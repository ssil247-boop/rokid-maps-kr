package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 (#3·#7·#10) 단위 테스트 — 검색 → 장소 목록 → 장소 바텀시트(출발/도착/공유) → 도착 → 이동수단 선택.
 */
class V53PlaceFlowTest {

    @Test
    fun `흐름은 검색 결과 탭에서 장소 시트로 먼저 가고 도착을 눌러야 이동수단 선택으로 간다`() {
        assertEquals(PlaceFlowStage.PLACE_SHEET, V53PlaceFlowPolicy.stageAfterSearchResultTap())
        assertEquals(PlaceFlowStage.MODE_SELECT, V53PlaceFlowPolicy.stageAfterDestinationConfirmed())
        assertEquals(PlaceFlowStage.MODE_SELECT, V53PlaceFlowPolicy.stageAfter(PlaceSheetAction.DESTINATION))
        assertEquals(PlaceFlowStage.PLACE_SHEET, V53PlaceFlowPolicy.stageAfter(PlaceSheetAction.ORIGIN))
        assertEquals(PlaceFlowStage.PLACE_SHEET, V53PlaceFlowPolicy.stageAfter(PlaceSheetAction.SHARE))
        assertEquals(PlaceFlowStage.SEARCH, V53PlaceFlowPolicy.stageAfterDismiss())
        // 검색 즉시 대중교통 경로를 부르지 않는다
        assertFalse(V53PlaceFlowPolicy.loadsTransitOnSearch())
        // 이동수단 칩 순서 — 대중교통 · 차량 · 도보 · 자전거
        assertEquals(
            listOf(TravelMode.TRANSIT, TravelMode.DRIVING, TravelMode.WALKING, TravelMode.BICYCLE),
            V53PlaceFlowPolicy.MODE_CHIP_ORDER
        )
        assertEquals(listOf("출발", "도착", "공유"), PlaceSheetAction.entries.map { it.labelKo })
    }

    @Test
    fun `네 가지 이동수단이 있고 자전거 라벨이 자전거다`() {
        assertEquals(listOf("driving", "walking", "transit", "bicycle"), TravelMode.entries.map { it.key })
        assertEquals("자전거", TravelMode.BICYCLE.labelKo)
        assertEquals(TravelMode.BICYCLE, TravelMode.fromKey("bicycle"))
        // OSRM 자전거 프로필 경로는 공개 FOSSGIS 라우터(키 불필요)
        assertEquals(listOf(TravelMode.TRANSIT, TravelMode.DRIVING, TravelMode.WALKING, TravelMode.BICYCLE), TravelMode.CHIP_ORDER)
    }

    @Test
    fun `거리 문구와 하버사인 거리`() {
        assertEquals("", V53PlaceFlowPolicy.distanceText(null))
        assertEquals("", V53PlaceFlowPolicy.distanceText(-1.0))
        assertEquals("0m", V53PlaceFlowPolicy.distanceText(0.0))
        assertEquals("350m", V53PlaceFlowPolicy.distanceText(350.0))
        assertEquals("1.5km", V53PlaceFlowPolicy.distanceText(1500.0))
        assertEquals("84km", V53PlaceFlowPolicy.distanceText(84000.0))
        // 인천광역시청(37.4563, 126.7052) ↔ 서울역(37.5547, 126.9707) ≈ 25.6km
        val d = V53PlaceFlowPolicy.distanceMeters(37.4563, 126.7052, 37.5547, 126.9707)
        assertTrue(d != null && d in 24000.0..28000.0)
        // 좌표 없음(0,0) 이면 null
        assertNull(V53PlaceFlowPolicy.distanceMeters(0.0, 0.0, 37.5547, 126.9707))
    }

    @Test
    fun `장소 유형 추정과 카테고리 우선`() {
        assertEquals("관공서", V53PlaceFlowPolicy.typeOf("인천광역시청, 인천 남동구 정각로 29"))
        assertEquals("아파트", V53PlaceFlowPolicy.typeOf("해피아파트"))
        assertEquals("지하철역", V53PlaceFlowPolicy.typeOf("서울역"))
        assertEquals("관공서", V53PlaceFlowPolicy.typeOf("인천광역시청"))
        assertEquals("편의점", V53PlaceFlowPolicy.typeOf("GS25 인천시청점"))
        assertEquals("장소", V53PlaceFlowPolicy.typeOf("역삼"))
        val place = SearchResult("인천광역시청, 인천 남동구 정각로 29", 37.4563, 126.7052)
        val ui = V53PlaceFlowPolicy.sheet(place, 1200.0)
        assertEquals("인천광역시청", ui.title)
        assertEquals("관공서", ui.typeLabel)
        assertEquals("1.2km", ui.distanceText)
        assertEquals("관공서 · 1.2km", V53PlaceFlowPolicy.subtitle(ui))
        // 카카오 로컬 분류가 있으면 그것을 쓴다
        val kakaoPlace = SearchResult("래미안아파트, 서울 서초구", 37.5, 127.0, category = "아파트")
        assertEquals("아파트", V53PlaceFlowPolicy.sheet(kakaoPlace, null).typeLabel)
        assertEquals("아파트", V53PlaceFlowPolicy.subtitle(V53PlaceFlowPolicy.sheet(kakaoPlace, null)))
        assertEquals("인천 남동구 정각로 29", V53PlaceFlowPolicy.addressOf(place.displayName))
        assertEquals("", V53PlaceFlowPolicy.addressOf("서울역"))
    }

    @Test
    fun `공유 문구는 공개 카카오맵 링크만 담는다`() {
        val place = SearchResult("인천광역시청, 인천 남동구 정각로 29", 37.4563, 126.7052)
        val text = V53PlaceFlowPolicy.shareText(place)
        assertTrue(text.startsWith("인천광역시청"))
        assertTrue(text.contains("인천 남동구 정각로 29"))
        assertTrue(text.contains("https://map.kakao.com/link/map/%EC%9D%B8%EC%B2%9C%EA%B4%91%EC%97%AD%EC%8B%9C%EC%B2%AD,37.456300,126.705200"))
        // 개인정보·키 없음
        assertFalse(text.contains("key="))
        assertFalse(text.contains("apikey", true))
    }

    @Test
    fun `출발지를 현재 위치와 멀리 고르면 안내 시작 전 알린다`() {
        val far = SearchResult("서울역", 37.5547, 126.9707)
        assertTrue(V53PlaceFlowPolicy.shouldWarnCustomOrigin(far, 37.4563, 126.7052))
        val near = SearchResult("가까운 곳", 37.4566, 126.7055)
        assertFalse(V53PlaceFlowPolicy.shouldWarnCustomOrigin(near, 37.4563, 126.7052))
        assertFalse(V53PlaceFlowPolicy.shouldWarnCustomOrigin(null, 37.4563, 126.7052))
        // 출발지 지정은 같은 장소를 그대로 돌려준다
        assertEquals(far, V53PlaceFlowPolicy.asOrigin(far))
    }
}
