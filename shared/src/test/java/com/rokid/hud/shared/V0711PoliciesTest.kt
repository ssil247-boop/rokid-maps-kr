package com.rokid.hud.shared

import com.rokid.hud.shared.guide.PlaceOutlineCodec
import com.rokid.hud.shared.guide.SignBoardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.71.1 핫픽스 — v0.71 전수 점검에서 찾은 이정표지판 칸 누락(유턴) 수정 회귀 테스트. */
class V0711PoliciesTest {

    @Test
    fun `V0711_SIGN 유턴 내 방향은 다른 세 방향이 있어도 이정표지판에서 빠지지 않는다`() {
        val board = SignBoardPolicy.build(
            maneuver = "uturn",
            instruction = "유턴 — 청라 방면",
            turnLanesRaw = "left|through|right",
            destinationLanesRaw = "검단|계양|인천공항",
            distM = 120.0,
            speedKmh = 40.0
        )
        assertNotNull("유턴이어도 내 방향 칸이 있는 표지판을 만들어야 한다", board)
        board!!
        assertTrue(board.slots.size in 1..SignBoardPolicy.MAX_SLOTS)
        assertEquals("U", board.slots[board.activeIndex].dir)
        assertEquals("U", board.mine?.dir)
        assertTrue(board.slots.any { it.dir == "U" })
        // 최대 칸 수와 인코드/디코드 왕복
        val enc = SignBoardPolicy.encode(board)
        assertTrue(enc.isNotEmpty())
        val dec = SignBoardPolicy.decode(enc)
        assertNotNull(dec)
        assertEquals(board.activeIndex, dec!!.activeIndex)
        assertEquals(board.slots.size, dec.slots.size)
    }

    @Test
    fun `V0711_SIGN 좌회전 내 방향 칸은 L-S-R 세 칸 그대로다`() {
        val board = SignBoardPolicy.build(
            maneuver = "left",
            instruction = "좌회전 — 청라·인천공항·영종 방면",
            turnLanesRaw = "left|through|right",
            destinationLanesRaw = "청라|검단|계양",
            distM = 250.0,
            speedKmh = 48.0
        )
        assertNotNull(board)
        assertEquals(listOf("L", "S", "R"), board!!.slots.map { it.dir })
        assertEquals(0, board.activeIndex)
    }

    @Test
    fun `V0711_OUTLINE 레이어 문자열은 빈 입력과 구버전 형식을 모두 안전하게 읽는다`() {
        assertTrue(PlaceOutlineCodec.decodeLayered("").isEmpty())
        assertTrue(PlaceOutlineCodec.decodeLayered(null).isEmpty())
        assertTrue(PlaceOutlineCodec.decodeLayered("1:").isEmpty())
        assertTrue(PlaceOutlineCodec.decodeLayered("1:a,b;c,d").isEmpty())
        // 구버전(v0.69) 단일 문자열은 level 1 하나로 읽는다
        val legacy = "37.500000,126.700000;37.500100,126.700000;37.500100,126.700100;37.500000,126.700100"
        val dec = PlaceOutlineCodec.decodeLayered(legacy)
        assertEquals(1, dec.size)
        assertEquals(1, dec[0].first)
        assertTrue(dec[0].second.size >= 4)
        // 잘못된 레벨 접두는 숫자 범위로 보정
        val layered = PlaceOutlineCodec.encodeLayered(listOf(1 to PlaceOutlineCodec.decode(legacy), 9 to PlaceOutlineCodec.decode(legacy)))
        val d2 = PlaceOutlineCodec.decodeLayered(layered)
        assertEquals(listOf(1, 3), d2.map { it.first })
    }
}
