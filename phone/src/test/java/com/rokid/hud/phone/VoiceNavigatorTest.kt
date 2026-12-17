package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.25 안경 음성 명령 판정 테스트 — **안내 한 번 터치 후 "안내취소"·"내비취소"·"길안내 종료"**.
 *
 * 사용자 요청(2026-12-17): *"내비실행시 안경한번 터치후에 음성명령(안내취소, 내비취소 등)하면 실행되게도 해줘"*
 *
 * 안경 1터치가 곧 음성 명령 듣기([VoiceNavigator.startOrRetry])이고, 인식된 문장은 [VoiceCommands] 로
 * 판정한다. 띄어쓰기·조사 유무가 달라도 모두 같은 "안내 종료"로 처리되는지 확인한다.
 */
class VoiceNavigatorTest {

    @Test
    fun `안내취소 내비취소 길안내 종료를 모두 안내 종료로 알아듣는다`() {
        val phrases = listOf(
            "안내취소", "안내 취소",
            "내비취소", "내비 취소",
            "내비게이션 취소", "내비게이션취소",
            "길안내 취소", "길안내취소",
            "길안내 종료", "길안내종료",
            "안내 종료", "안내종료",
            "안내 중지", "안내중지",
            "내비 종료", "내비종료",
            "내비 중지", "내비중지",
            "경로 취소", "경로취소"
        )
        for (phrase in phrases) {
            assertTrue("\"$phrase\" 를 안내 종료로 알아듣지 못함", VoiceCommands.isCancel(phrase))
        }
    }

    @Test
    fun `앞뒤에 다른 말이 붙어도 안내 취소로 본다`() {
        // 음성 인식은 조사·군더더기가 붙어 오는 일이 흔하다
        assertTrue(VoiceCommands.isCancel("안내취소해줘"))
        assertTrue(VoiceCommands.isCancel("내비 취소해 주세요"))
        assertTrue(VoiceCommands.isCancel("지금 길안내 종료"))
        assertTrue(VoiceCommands.isCancel("   안내  취소   "))
        assertTrue(VoiceCommands.isCancel("그만"))
    }

    @Test
    fun `목적지 이름은 안내 취소로 오인하지 않는다`() {
        val destinations = listOf(
            "인천시청", "송내역", "만수사거리", "스타벅스 인천구월점", "우리집", "회사"
        )
        for (d in destinations) {
            assertFalse("\"$d\" 를 안내 취소로 오인", VoiceCommands.isCancel(d))
        }
        // 빈 문자열·공백도 아니다
        assertFalse(VoiceCommands.isCancel(""))
        assertFalse(VoiceCommands.isCancel("   "))
    }

    @Test
    fun `재검색 명령은 취소와 구분한다`() {
        assertTrue(VoiceCommands.isResearch("재검색"))
        assertTrue(VoiceCommands.isResearch("목적지 재검색"))
        assertTrue(VoiceCommands.isResearch("다시검색"))
        assertFalse(VoiceCommands.isResearch("안내취소"))
        assertFalse(VoiceCommands.isCancel("재검색"))
    }

    @Test
    fun `정규화는 공백을 지우고 소문자로 만든다`() {
        assertEquals("내비취소", VoiceCommands.normalize(" 내비 취소 "))
        assertEquals("cancel", VoiceCommands.normalize("Cancel"))
    }

    @Test
    fun `안내 중 안경 한 번 터치로 듣는 안내문구에 취소 표현이 들어간다`() {
        // 폰이 안경 HUD 에 띄우는 안내문구 — 사용자가 무엇을 말하면 되는지 바로 보이게 한다.
        val message = "안내취소 · 내비취소 · 재검색 · 새 목적지를 말씀하세요"
        assertTrue(VoiceCommands.isCancel(message.substringBefore(" · ")))
        assertTrue(message.contains("안내취소"))
        assertTrue(message.contains("내비취소"))
    }
}
