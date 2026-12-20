package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.6 도착 안내 문구·도착 반경 정책([ArrivalSpeechPolicy]) 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"등록된 집과 회사부근일 경우, 도착시 도착하였습니다. 안내를 종료합니다"*
 */
class ArrivalSpeechPolicyTest {

    @Test
    fun `일반 목적지는 도착하였습니다 안내를 종료합니다로 통일한다`() {
        assertEquals("도착하였습니다.", ArrivalSpeechPolicy.arrivalText(null))
        assertEquals("도착하였습니다. 안내를 종료합니다.", ArrivalSpeechPolicy.fullText(null))
        assertEquals("도착하였습니다.", GuidanceVoice.ARRIVAL_TEXT)
        assertEquals("안내를 종료합니다.", GuidanceVoice.ARRIVAL_END_TEXT)
    }

    @Test
    fun `등록된 집과 회사 부근이면 전용 도착 문구를 읽는다`() {
        assertEquals("집에 도착하였습니다.", ArrivalSpeechPolicy.arrivalText(HomeWorkSlot.HOME))
        assertEquals("회사에 도착하였습니다.", ArrivalSpeechPolicy.arrivalText(HomeWorkSlot.WORK))
        assertEquals("집에 도착하였습니다. 안내를 종료합니다.", ArrivalSpeechPolicy.fullText(HomeWorkSlot.HOME))
        assertEquals("회사에 도착하였습니다. 안내를 종료합니다.", ArrivalSpeechPolicy.fullText(HomeWorkSlot.WORK))
    }

    @Test
    fun `v6_0 도착 인정 반경은 일반 15m 집과 회사 60m 이다`() {
        assertEquals(15.0, ArrivalSpeechPolicy.arrivalRadiusM(null), 1e-9)
        assertEquals(60.0, ArrivalSpeechPolicy.arrivalRadiusM(HomeWorkSlot.HOME), 1e-9)
        assertEquals(60.0, ArrivalSpeechPolicy.arrivalRadiusM(HomeWorkSlot.WORK), 1e-9)
        // 목적지가 등록 좌표 120m 안이면 집·회사로 본다
        assertTrue(ArrivalSpeechPolicy.HOME_WORK_MATCH_RADIUS_M >= ArrivalSpeechPolicy.HOME_WORK_ARRIVAL_RADIUS_M)
    }
}
