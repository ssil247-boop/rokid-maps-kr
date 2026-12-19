package com.rokid.hud.shared

import com.rokid.hud.shared.guide.SignalDisplayPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.0 **신호등 표시 정책** — 상태 키/서울 T Data 상태 이름 → 안경·폰 배지 문구.
 *  - 진행: `[▲ 진행 12s]` · 정지: `[■ 정지 25s]` · 황색: `[● 황색]`
 *  - 참고용 주의 문구(`참고용 · 실제 신호등 확인 필수`) 상수 확인
 */
class SignalDisplayPolicyTest {

    @Test
    fun `진행·정지·황색 배지 문구가 정확하다`() {
        assertEquals("[▲ 진행 12s]", SignalDisplayPolicy.badgeText("green", 12))
        assertEquals("[■ 정지 25s]", SignalDisplayPolicy.badgeText("red", 25))
        assertEquals("[● 황색]", SignalDisplayPolicy.badgeText("yellow", 8))
        assertEquals("[▲ 진행]", SignalDisplayPolicy.badgeText("green", -1))
        assertEquals("[■ 정지]", SignalDisplayPolicy.badgeText("red", -1))
    }

    @Test
    fun `알 수 없는 상태는 배지를 띄우지 않는다`() {
        assertEquals("", SignalDisplayPolicy.badgeText("", 10))
        assertEquals("", SignalDisplayPolicy.badgeText(null, 10))
        assertEquals("", SignalDisplayPolicy.badgeText("purple", 10))
        assertFalse(SignalDisplayPolicy.isActive(""))
        assertFalse(SignalDisplayPolicy.isActive(null))
        assertTrue(SignalDisplayPolicy.isActive("green"))
    }

    @Test
    fun `서울 T Data 상태 이름을 상태 키로 바꾼다`() {
        assertEquals("green", SignalDisplayPolicy.stateFromStatusName("protected-Movement-Allowed"))
        assertEquals("green", SignalDisplayPolicy.stateFromStatusName("permissive-Movement-Allowed"))
        assertEquals("red", SignalDisplayPolicy.stateFromStatusName("stop-And-Remain"))
        assertEquals("yellow", SignalDisplayPolicy.stateFromStatusName("yellow-clearance"))
        assertEquals("", SignalDisplayPolicy.stateFromStatusName(null))
        assertEquals("", SignalDisplayPolicy.stateFromStatusName(""))
        assertEquals("", SignalDisplayPolicy.stateFromStatusName("unknown-value"))
    }

    @Test
    fun `주의 문구는 항상 참고용이며 실제 신호등 확인을 요구한다`() {
        assertEquals("참고용 · 실제 신호등 확인 필수", SignalDisplayPolicy.CAUTION_TEXT)
    }
}
