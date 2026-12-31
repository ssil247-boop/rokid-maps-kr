package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 (#4·#5) 단위 테스트 — 고속도로·IC/JC 진입·진출 안내 + 카카오내비 방면음성 벤치마킹.
 *
 * 예시 문장은 유튜브 `fBoGBWuXjXQ`(카카오내비 방면음성 모음)와 카카오모빌리티 공식 길찾기 응답의
 * 실제 `guides[].guidance` 문장을 따랐다(공개 도로·IC 이름만, 개인 정보 없음).
 */
class V53HighwayGuidanceTest {

    private fun kakaoStep(guidance: String, name: String, road: String = "", prev: Boolean = false) = NavigationStep(
        instruction = if (name.isBlank()) guidance else "$guidance — $name",
        maneuver = "straight",
        distance = 500.0,
        duration = 40.0,
        locationLat = 37.4563,
        locationLng = 126.7052,
        roadName = road,
        guideName = name,
        guideText = guidance
    )

    @Test
    fun `고속도로 입구는 ENTER 로 판별하고 도로명을 고속도로명으로 쓴다`() {
        val entry = kakaoStep("고속도로 입구", "서인천IC", "경인고속도로")
        val g = V53HighwayGuidancePolicy.guideFor(entry)
        assertNotNull(g)
        assertEquals(HighwayGuideKind.ENTER, g!!.kind)
        assertEquals("서인천IC", g.icName)
        assertEquals("경인고속도로", g.highwayName)
        // 진입 전 문구(사용자 요청): `잠시 후 {고속도로명}으로 진입하세요` — 받침에 따라 로/으로
        assertEquals("잠시 후 경인고속도로로 진입하세요.", V53HighwayGuidancePolicy.atTurnVoice(g))
        assertTrue(V53HighwayGuidancePolicy.atTurnVoice(g).contains("진입하세요"))
    }

    @Test
    fun `직전 방면 전환 스텝에서 방면과 좌우를 이어받는다`() {
        val prev = kakaoStep("경인고속도로 서울 방면으로 왼쪽 방향", "가좌IC", "인천대로")
        val prevGuide = V53HighwayGuidancePolicy.guideFor(prev)!!
        assertEquals(HighwayGuideKind.DIRECTION, prevGuide.kind)
        assertEquals("경인고속도로", prevGuide.highwayName)
        assertEquals("서울", prevGuide.direction)
        assertEquals("왼쪽", prevGuide.side)

        val entry = kakaoStep("고속도로 입구", "서인천IC", "경인고속도로")
        val g = V53HighwayGuidancePolicy.guideFor(entry, null, prev)!!
        assertEquals("서울", g.direction)
        assertEquals("왼쪽", g.side)
        // `500m 앞 서인천IC 서울 방면 왼쪽에 고속도로 입구입니다.`
        assertEquals("500m 앞 서인천IC 서울 방면 왼쪽에 고속도로 입구입니다.", V53HighwayGuidancePolicy.advanceVoice(g, 470.0))
        // `잠시 후 서인천IC 서울 방면 왼쪽 도로입니다.`는 진출·분기 문형
        val exit = kakaoStep("고속도로 출구", "신월IC", "경인고속도로")
        val eg = V53HighwayGuidancePolicy.guideFor(exit, null, prev)!!
        assertEquals(HighwayGuideKind.EXIT, eg.kind)
        // v0.89 (#5·#16): 고속 출구 시점 문구는 `… 고속도로 출구입니다.`
        assertEquals("잠시 후 신월IC 서울 방면 왼쪽 고속도로 출구입니다.", V53HighwayGuidancePolicy.atTurnVoice(eg))
    }

    @Test
    fun `분기점과 IC는 잠시 후 방면 도로입니다 문형으로 안내한다`() {
        val jc = kakaoStep("12시 방향", "서운JC", "경인고속도로")
        val jg = V53HighwayGuidancePolicy.guideFor(jc)!!
        assertEquals(HighwayGuideKind.JUNCTION, jg.kind)
        assertEquals("서운JC", jg.icName)
        assertTrue(V53HighwayGuidancePolicy.atTurnVoice(jg).startsWith("잠시 후 서운JC"))
        assertTrue(V53HighwayGuidancePolicy.atTurnVoice(jg).endsWith("도로입니다."))

        val ic = kakaoStep("12시 방향", "부평IC", "경인고속도로")
        val ig = V53HighwayGuidancePolicy.guideFor(ic)!!
        assertEquals(HighwayGuideKind.IC, ig.kind)
        assertTrue(V53HighwayGuidancePolicy.atTurnVoice(ig).contains("부평IC"))
    }

    @Test
    fun `요금소는 이어서 요금소가 있습니다 로 안내한다`() {
        val tg = kakaoStep("톨게이트 진입", "인천TG", "경인고속도로")
        val g = V53HighwayGuidancePolicy.guideFor(tg)!!
        assertEquals(HighwayGuideKind.TOLLGATE, g.kind)
        assertEquals("인천TG", g.icName)
        assertEquals("이어서 요금소가 있습니다.", V53HighwayGuidancePolicy.atTurnVoice(g))
        assertTrue(V53HighwayGuidancePolicy.advanceVoice(g, 480.0).contains("인천TG 요금소"))
    }

    @Test
    fun `일반 회전이나 지하차도는 고속도로 안내가 아니다`() {
        assertNull(V53HighwayGuidancePolicy.guideFor(kakaoStep("우회전", "시청", "세종대로")))
        assertNull(V53HighwayGuidancePolicy.guideFor(kakaoStep("간석오거리 방면으로 좌회전", "석천사거리", "구월로")))
        assertNull(V53HighwayGuidancePolicy.guideFor(null))
    }

    @Test
    fun `으로 로 조사와 거리 문구`() {
        assertEquals("로", V53HighwayGuidancePolicy.josaRo("경인고속도로"))
        assertEquals("로", V53HighwayGuidancePolicy.josaRo("서울외곽순환고속도로"))
        assertEquals("로", V53HighwayGuidancePolicy.josaRo("서울"))
        assertEquals("으로", V53HighwayGuidancePolicy.josaRo("부산"))
        assertEquals("500m", V53HighwayGuidancePolicy.distancePhrase(480.0))
        assertEquals("1km", V53HighwayGuidancePolicy.distancePhrase(960.0))
        assertEquals("1.2km", V53HighwayGuidancePolicy.distancePhrase(1200.0))
        assertEquals("300m", V53HighwayGuidancePolicy.distancePhrase(280.0))
    }

    @Test
    fun `배너와 HUD 한 줄은 아는 값만 잇는다`() {
        val entry = kakaoStep("고속도로 입구", "서인천IC", "경인고속도로")
        val prev = kakaoStep("경인고속도로 서울 방면으로 왼쪽 방향", "가좌IC", "인천대로")
        val g = V53HighwayGuidancePolicy.guideFor(entry, null, prev)!!
        val banner = V53HighwayGuidancePolicy.displayText(g, 420.0)
        assertEquals("서인천IC · 경인고속도로 진입 · 서울 방면 · 400m", banner)
        // HUD 도로명 줄은 짧게(가운데 줄 폭 제한) — 진입은 고속도로명, 출구·분기·요금소는 IC 이름
        assertEquals("경인고속도로 진입 · 서울 방향", V53HighwayGuidancePolicy.hudText(g))
        val exitGuide = V53HighwayGuidancePolicy.guideFor(kakaoStep("고속도로 출구", "신월IC", "경인고속도로"))!!
        assertEquals("신월IC 출구", V53HighwayGuidancePolicy.hudText(exitGuide))
        val jcGuide = V53HighwayGuidancePolicy.guideFor(kakaoStep("12시 방향", "서운JC", "경인고속도로"))!!
        assertEquals("서운JC 분기", V53HighwayGuidancePolicy.hudText(jcGuide))
        val dirGuide = V53HighwayGuidancePolicy.guideFor(kakaoStep("경인고속도로 서울 방면으로 왼쪽 방향", "가좌IC"))!!
        assertEquals("서울 방향", V53HighwayGuidancePolicy.hudText(dirGuide))
        val tollGuide = V53HighwayGuidancePolicy.guideFor(kakaoStep("톨게이트 진입", "인천TG", "경인고속도로"))!!
        assertEquals("인천TG 요금소", V53HighwayGuidancePolicy.hudText(tollGuide))
        val toll = V53HighwayGuidancePolicy.guideFor(kakaoStep("톨게이트 진입", "인천TG", "경인고속도로"))!!
        assertEquals("인천TG 요금소", V53HighwayGuidancePolicy.displayText(toll, -1.0))
        // 진입 문구 `이어서 고속도로 입구입니다.`
        assertEquals("이어서 고속도로 입구입니다.", V53HighwayGuidancePolicy.followEntryText())
    }

    @Test
    fun `발화 상태 기계는 스텝마다 사전 1회 직전 1회만 읽는다`() {
        val prev = kakaoStep("경인고속도로 서울 방면으로 왼쪽 방향", "가좌IC", "인천대로")
        val entry = kakaoStep("고속도로 입구", "서인천IC", "경인고속도로")
        val g = V53HighwayGuidancePolicy.guideFor(entry, null, prev)!!
        val tracker = HighwayGuideVoiceTracker()
        // 1km 밖 — 아무 말도 안 함
        assertNull(tracker.announce(6, g, 1500.0))
        // 1km 안 — 사전 안내 1회
        val adv = tracker.announce(6, g, 820.0)
        assertNotNull(adv)
        assertEquals(HighwayVoiceStage.ADVANCE, adv!!.stage)
        assertEquals("800m 앞 서인천IC 서울 방면 왼쪽에 고속도로 입구입니다.", adv.text)
        // 같은 스텝 두 번 다시 안 읽음
        assertNull(tracker.announce(6, g, 600.0))
        // 150m 안 — 직전 안내 1회
        val at = tracker.announce(6, g, 120.0)
        assertNotNull(at)
        assertEquals(HighwayVoiceStage.AT_TURN, at!!.stage)
        assertEquals("잠시 후 경인고속도로로 진입하세요.", at.text)
        assertNull(tracker.announce(6, g, 90.0))
        // 다음 스텝 — 새로 사전·직전 1회
        val next = kakaoStep("12시 방향", "부평IC", "경인고속도로")
        val ng = V53HighwayGuidancePolicy.guideFor(next)!!
        assertNotNull(tracker.announce(7, ng, 900.0))
        assertNull(tracker.announce(7, ng, 900.0))
        assertNotNull(tracker.announce(7, ng, 100.0))
        // reset 후 다시 읽는다
        tracker.reset()
        assertNotNull(tracker.announce(7, ng, 900.0))
    }

    @Test
    fun `고속도로 진입 사전 반경은 1km 그 밖은 500m`() {
        val entry = V53HighwayGuidancePolicy.guideFor(kakaoStep("고속도로 입구", "서인천IC", "경인고속도로"))!!
        assertEquals(1000.0, V53HighwayGuidancePolicy.advanceRangeM(entry), 0.0)
        val dir = V53HighwayGuidancePolicy.guideFor(kakaoStep("경인고속도로 서울 방면으로 왼쪽 방향", "가좌IC"))!!
        assertEquals(500.0, V53HighwayGuidancePolicy.advanceRangeM(dir, RoadClass.GENERAL), 0.0)
        assertEquals(1000.0, V53HighwayGuidancePolicy.advanceRangeM(dir, RoadClass.HIGHWAY), 0.0)
    }
}
