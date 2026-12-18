package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.9 **속도 구간단속 안내 강화** 정책 테스트 — 진입 문장·남은 거리 문장·주요 지점 1회 음성·표시 문구.
 */
class SectionSpeedGuideV39Test {

    @Test
    fun `진입 문장은 제한속도와 구간 길이를 읽는다`() {
        assertEquals(
            "지금부터 80킬로 속도 구간단속 1.2킬로미터 구간입니다.",
            SectionSpeedGuide.entrySpeech(80, 1200)
        )
        assertEquals(
            "지금부터 60킬로 속도 구간단속 3.5킬로미터 구간입니다.",
            SectionSpeedGuide.entrySpeech(60, 3500)
        )
        // 거리 정보가 없으면 거리 없이
        assertEquals("지금부터 80킬로 속도 구간단속 구간입니다.", SectionSpeedGuide.entrySpeech(80, 0))
        // 제한속도를 모르면 속도 없이
        assertTrue(SectionSpeedGuide.entrySpeech(-1, 1200).startsWith("지금부터 속도 구간단속"))
    }

    @Test
    fun `남은 거리 음성은 킬로미터와 미터를 구분한다`() {
        assertEquals("구간단속 1킬로미터 남았습니다.", SectionSpeedGuide.remainingSpeech(1000))
        assertEquals("구간단속 500미터 남았습니다.", SectionSpeedGuide.remainingSpeech(500))
        assertEquals("구간단속 200미터 남았습니다.", SectionSpeedGuide.remainingSpeech(200))
        assertEquals("구간단속 100미터 남았습니다.", SectionSpeedGuide.remainingSpeech(100))
    }

    @Test
    fun `표시 문구는 구간단속 소수점 킬로미터 남음 형식이다`() {
        val t = SectionSpeedGuide.displayText(1234)
        assertTrue("문구: $t", t.startsWith("구간단속 1.2km 남음"))
        assertTrue(t.contains("km 남음"))
        val withLimit = SectionSpeedGuide.displayText(1234, limitKmh = 80, avgKmh = 76f)
        assertTrue(withLimit.contains("제한 80km/h"))
        assertTrue(withLimit.contains("평균 76km/h"))
        assertTrue(SectionSpeedGuide.displayText(450).startsWith("구간단속 450m 남음"))
    }

    @Test
    fun `1km - 500m - 200m - 100m 지점에서 한 번씩만 안내한다`() {
        val a = SectionSpeedGuide.RemainingAnnouncer()
        // 구간 진입 직후(1.2km)에는 아직 아무것도 읽지 않는다
        assertNull(a.onRemaining(1200))
        assertEquals("구간단속 1킬로미터 남았습니다.", a.onRemaining(990))
        // 같은 지점 근처에서 반복해도 다시 읽지 않는다(중복 발화 방지)
        assertNull(a.onRemaining(980))
        assertNull(a.onRemaining(950))
        assertNull(a.onRemaining(700))
        assertEquals("구간단속 500미터 남았습니다.", a.onRemaining(480))
        assertNull(a.onRemaining(470))
        assertNull(a.onRemaining(300))
        assertEquals("구간단속 200미터 남았습니다.", a.onRemaining(199))
        assertNull(a.onRemaining(150))
        assertEquals("구간단속 100미터 남았습니다.", a.onRemaining(90))
        assertNull(a.onRemaining(20))
        // 구간이 바뀌면 다시 안내할 수 있다
        a.reset()
        assertEquals("구간단속 1킬로미터 남았습니다.", a.onRemaining(1000))
    }

    @Test
    fun `여러 지점을 한 번에 지나가면 가장 큰 지점 하나만 읽고 나머지는 다시 읽지 않는다`() {
        val a = SectionSpeedGuide.RemainingAnnouncer()
        assertEquals("구간단속 500미터 남았습니다.", a.onRemaining(450))
        // 450m 에서 90m 로 건너뛰면 200m·100m 를 한꺼번에 지나 가장 가까운 100m 하나만 읽는다
        assertEquals("구간단속 100미터 남았습니다.", a.onRemaining(90))
        assertNull(a.onRemaining(50))
        assertEquals(setOf(1000, 500, 200, 100), a.announcedThresholds())
    }
}
