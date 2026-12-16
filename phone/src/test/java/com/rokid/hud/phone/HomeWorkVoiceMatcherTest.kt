package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v2.16: 안경 음성·폰 검색어가 "우리집/회사"를 가리키는지 판정하는 규칙 검증.
 * 기존 장소 검색을 방해하지 않도록(부분 일치 오탐 없음)도 함께 확인한다.
 */
class HomeWorkVoiceMatcherTest {

    @Test
    fun homePhrases() {
        val phrases = listOf(
            "집", "우리집", "우리 집", "집으로", "집에", "집까지",
            "우리집으로", "우리집으로 가줘", "집으로 가줘", "우리 집에 가자",
            "수리집", "자택", "홈", "내비 우리집"
        )
        for (p in phrases) {
            assertEquals("'$p' 는 우리집", HomeWorkSlot.HOME, HomeWorkVoiceMatcher.slotForPhrase(p))
        }
    }

    @Test
    fun workPhrases() {
        val phrases = listOf(
            "회사", "회사로", "회사에", "회사까지", "회사로 가줘", "직장", "직장으로",
            "사무실", "오피스", "work"
        )
        for (p in phrases) {
            assertEquals("'$p' 는 회사", HomeWorkSlot.WORK, HomeWorkVoiceMatcher.slotForPhrase(p))
        }
    }

    @Test
    fun nearbyPlaceNamesAreNotHomeOrWork() {
        val others = listOf(
            "집현전", "회사동", "회사원", "강남역", "인천시청", "성심당본점",
            "홈플러스 인천점", "우리집 앞 편의점", "스타벅스", "경찰서", ""
        )
        for (p in others) {
            assertNull("'$p' 는 우리집/회사가 아니다", HomeWorkVoiceMatcher.slotForPhrase(p))
        }
    }

    @Test
    fun normalizeStripsParticlesWithoutBreakingNames() {
        assertEquals("우리집", HomeWorkVoiceMatcher.normalize("우리집으로 가줘"))
        assertEquals("집", HomeWorkVoiceMatcher.normalize("  집에 가자 "))
        assertEquals("집현전", HomeWorkVoiceMatcher.normalize("집현전"))
        assertEquals("성심당본점", HomeWorkVoiceMatcher.normalize("성심당본점"))
    }
}
