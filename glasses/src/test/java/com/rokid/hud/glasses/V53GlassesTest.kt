package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 안경 HUD 단위 테스트 — 대중교통 승차 배너 · 고속도로·IC/JC 안내 · 자전거 아이콘 · 프로토콜 왕복.
 */
class V53GlassesTest {

    @Test
    fun `v6_2 실시간 도착이 있으면 승차 배너보다 실시간 도착을 보여 준다`() {
        // v6.2 G05: 승차 배너가 실시간 도착을 가리지 않는다
        assertEquals(
            "72번 · 3분 후 도착",
            HudRenderPolicy.tripleTransitBannerText("🚏 시청앞 정류장 · 72번 버스 탑승", "72번 · 3분 후 도착")
        )
        // 실시간 도착이 없으면 승차 배너
        assertEquals(
            "🚏 시청앞 정류장 · 72번 버스 탑승",
            HudRenderPolicy.tripleTransitBannerText("🚏 시청앞 정류장 · 72번 버스 탑승", "")
        )
        // 승차 안내가 없으면 기존 실시간 도착 한 줄
        assertEquals("72번 · 3분 후 도착", HudRenderPolicy.tripleTransitBannerText("", "72번 · 3분 후 도착"))
        assertEquals("72번 · 3분 후 도착", HudRenderPolicy.tripleTransitBannerText(null, "72번 · 3분 후 도착"))
        assertEquals("", HudRenderPolicy.tripleTransitBannerText(null, null))
        // 같은 자리(3분할 가운데 맨 아래) 사각형을 그대로 쓴다
        val r = HudRenderPolicy.tripleTransitArrivalRect(480f, 640f)
        assertTrue(r[2] > r[0] && r[3] > r[1])
        assertTrue(r[1] > 640f * 2f / 3f)
        assertTrue(r[3] < 640f)
    }

    @Test
    fun `고속도로 안내는 도로명 줄과 배지에 반영된다`() {
        assertEquals("서인천IC · 경인고속도로 진입 · 서울 방면", HudRenderPolicy.tripleHighwayGuideLabel(" 서인천IC · 경인고속도로 진입 · 서울 방면 "))
        assertEquals("", HudRenderPolicy.tripleHighwayGuideLabel(null))
        assertEquals("", HudRenderPolicy.tripleHighwayGuideLabel(""))
        // 종류가 함께 있어야 배지로 띄운다
        assertTrue(HudRenderPolicy.hasHighwayGuide("서인천IC · 경인고속도로 진입", "enter"))
        assertFalse(HudRenderPolicy.hasHighwayGuide("서인천IC · 경인고속도로 진입", ""))
        assertFalse(HudRenderPolicy.hasHighwayGuide("", "enter"))
        assertEquals("서인천IC · 경인고속도로 진입", HudRenderPolicy.highwayGuideBadge("서인천IC · 경인고속도로 진입", "enter"))
        assertEquals("", HudRenderPolicy.highwayGuideBadge(null, "enter"))
    }

    @Test
    fun `자전거 이동수단은 자전거 아이콘 모드가 된다`() {
        assertEquals(HudRenderPolicy.TripleIconMode.BICYCLE, HudRenderPolicy.tripleIconMode("bicycle", "bicycle"))
        assertEquals(HudRenderPolicy.TripleIconMode.BICYCLE, HudRenderPolicy.tripleIconMode("", "bicycle"))
        assertEquals(HudRenderPolicy.TripleIconMode.BICYCLE, HudRenderPolicy.tripleIconMode("bike", ""))
        // 기존 모드 유지
        assertEquals(HudRenderPolicy.TripleIconMode.CAR, HudRenderPolicy.tripleIconMode("driving", "driving"))
        assertEquals(HudRenderPolicy.TripleIconMode.WALK, HudRenderPolicy.tripleIconMode("walking", "walking"))
        assertEquals(HudRenderPolicy.TripleIconMode.BUS, HudRenderPolicy.tripleIconMode("bus", "transit"))
        assertEquals(HudRenderPolicy.TripleIconMode.SUBWAY, HudRenderPolicy.tripleIconMode("subway", "transit"))
        // v6.2: TRAIN 아이콘 모드 추가
        assertEquals(HudRenderPolicy.TripleIconMode.values().size, 6)
    }

    @Test
    fun `v5_3 상태 필드가 프로토콜을 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 90f, speed = 12f, accuracy = 5f,
            transitBoardText = "🚏 시청앞 정류장 · 72번 버스 탑승",
            highwayGuide = "서인천IC · 경인고속도로 진입 · 서울 방면",
            highwayGuideKind = "enter"
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals("🚏 시청앞 정류장 · 72번 버스 탑승", decoded.transitBoardText)
        assertEquals("서인천IC · 경인고속도로 진입 · 서울 방면", decoded.highwayGuide)
        assertEquals("enter", decoded.highwayGuideKind)
        // 없으면 생략(빈 문자열) — 기존 v5.2 필드도 그대로
        val bare = (ProtocolCodec.decode(ProtocolCodec.encodeState(StateMessage(37.4563, 126.7052, 0f, 0f, 5f))) as ParsedMessage.State).msg
        assertEquals("", bare.transitBoardText)
        assertEquals("", bare.highwayGuide)
        assertEquals("", bare.highwayGuideKind)
    }

    @Test
    fun `탑승 중 정류장 줄과 배너 글자 크기`() {
        // `현재 ○○ 정류장 · … N정거장 남음` → `○○ · N정거장 남음` (3분할 도로명 줄)
        assertEquals(
            "남동구청 · 3정거장 남음",
            HudRenderPolicy.tripleTransitStopLabel("현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 3정거장 남음", "transit", "bus")
        )
        assertEquals(
            "동암역 · 1정거장 남음",
            HudRenderPolicy.tripleTransitStopLabel("현재 동암역 · 하차할 인천역까지 1정거장 남음", "transit", "subway")
        )
        // 정거장 남음이 없는 줄은 그대로
        assertEquals("이동 중 · 하차할 인천역 예정",
            HudRenderPolicy.tripleTransitStopLabel("이동 중 · 하차할 인천역 예정", "transit", "subway"))
        // 대중교통이 아니거나 비었으면 빈 문자열
        assertEquals("", HudRenderPolicy.tripleTransitStopLabel("현재 남동구청 정류장 · 3정거장 남음", "driving", "driving"))
        assertEquals("", HudRenderPolicy.tripleTransitStopLabel("", "transit", "bus"))
        assertEquals("", HudRenderPolicy.tripleTransitStopLabel(null, "transit", "bus"))
        // 승차 배너가 길면 글자를 줄인다
        assertTrue(HudRenderPolicy.tripleTransitBannerTextSize("72번 · 3분 후 도착") >
            HudRenderPolicy.tripleTransitBannerTextSize("시청앞 정류장 · 72번 버스 탑승"))
        assertEquals(15f, HudRenderPolicy.TRIPLE_TRANSIT_STOP_TEXT_SIZE, 0f)
    }

    @Test
    fun `HudState 기본값은 빈 v5_3 필드다`() {
        val s = HudState()
        assertEquals("", s.transitBoardText)
        assertEquals("", s.highwayGuide)
        assertEquals("", s.highwayGuideKind)
    }
}
