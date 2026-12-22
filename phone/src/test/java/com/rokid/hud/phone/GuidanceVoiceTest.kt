package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.23 길안내 시작·종료 음성 안내 — [GuidanceVoice] 단위 테스트.
 *
 * 사용자 요청: "내비앱 내비 길안내 시작시 길안내시작합니다. 음성으로 길안내 마칩니다. 음성으로 안내해줘"
 *  - 시작은 한 번, 종료는 한 번. 안내가 없는 상태의 정지·연속 정지는 침묵.
 */
class GuidanceVoiceTest {

    @Test
    fun `안내 시작은 길안내를 시작하겠습니다를 한 번만 돌려준다`() {
        val voice = GuidanceVoice()
        assertFalse(voice.isActive)

        assertEquals("길안내를 시작하겠습니다.", voice.onGuidanceStarted())
        assertTrue(voice.isActive)
        // 경로 재계산(리라우팅)·경유지 추가로 경로가 다시 계산돼도 시작을 또 읽지 않는다.
        assertNull(voice.onGuidanceStarted())
    }

    @Test
    fun `안내 종료는 길안내를 마칩니다를 한 번만 돌려준다`() {
        val voice = GuidanceVoice()
        voice.onGuidanceStarted()

        assertEquals("길안내를 마칩니다.", voice.onGuidanceEnded())
        assertFalse(voice.isActive)
        // stop() 이 연속 두 번 불려도 두 번째는 침묵.
        assertNull(voice.onGuidanceEnded())
    }

    @Test
    fun `안내를 시작하지 않았으면 정지해도 아무것도 읽지 않는다`() {
        val voice = GuidanceVoice()

        assertNull(voice.onGuidanceEnded())
        assertFalse(voice.isActive)
    }

    @Test
    fun `종료 뒤 새 안내를 시작하면 시작 문장을 다시 읽는다`() {
        val voice = GuidanceVoice()

        assertEquals(GuidanceVoice.START_TEXT, voice.onGuidanceStarted())
        assertEquals(GuidanceVoice.END_TEXT, voice.onGuidanceEnded())
        assertEquals(GuidanceVoice.START_TEXT, voice.onGuidanceStarted())
        assertEquals(GuidanceVoice.END_TEXT, voice.onGuidanceEnded())
    }

    @Test
    fun `reset 은 소리 없이 안내 상태만 지운다`() {
        val voice = GuidanceVoice()
        voice.onGuidanceStarted()

        voice.reset()

        assertFalse(voice.isActive)
        assertNull(voice.onGuidanceEnded())
    }

    @Test
    fun `문장은 요구한 문구 그대로다`() {
        assertEquals("길안내를 시작하겠습니다.", GuidanceVoice.START_TEXT)
        assertEquals("길안내를 마칩니다.", GuidanceVoice.END_TEXT)
        // v3.6: 도착 문구 통일 — 일반 목적지는 `도착하였습니다.` (집·회사는 ArrivalSpeechPolicy 전용 문구)
        assertEquals("도착하였습니다.", GuidanceVoice.ARRIVAL_TEXT)
        assertEquals("집에 도착하였습니다.", ArrivalSpeechPolicy.arrivalText(HomeWorkSlot.HOME))
        assertEquals("회사에 도착하였습니다.", ArrivalSpeechPolicy.arrivalText(HomeWorkSlot.WORK))
        assertEquals("안내를 종료합니다.", GuidanceVoice.ARRIVAL_END_TEXT)
        assertEquals(GuidanceVoice.ARRIVAL_TEXT, ArrivalGuidePolicy.ARRIVAL_TEXT)
    }

    @Test
    fun `목적지 도착이면 안내를 종료합니다를 읽는다`() {
        val voice = GuidanceVoice()
        voice.onGuidanceStarted()

        assertEquals(GuidanceVoice.ARRIVAL_END_TEXT, voice.onGuidanceEnded(arrival = true))
        assertFalse(voice.isActive)
        // 도착 뒤 중지·취소는 다시 읽지 않는다
        assertNull(voice.onGuidanceEnded())
        assertNull(voice.onGuidanceEnded(arrival = true))
    }

    @Test
    fun `도착과 사용자 중지는 서로 다른 종료 문장을 쓴다`() {
        val arrival = GuidanceVoice().apply { onGuidanceStarted() }
        assertEquals("안내를 종료합니다.", arrival.onGuidanceEnded(arrival = true))

        val manual = GuidanceVoice().apply { onGuidanceStarted() }
        assertEquals("길안내를 마칩니다.", manual.onGuidanceEnded())
    }
}
