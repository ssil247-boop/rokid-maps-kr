package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.FuelStationItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.22 안경 UX 단위 테스트 — 고속 자동 줌아웃, 터치 메뉴, 주유소 가격 라벨.
 */
class HudV222Test {

    // ── 고속 주행 자동 줌아웃 ─────────────────────────────────────────────

    @Test
    fun `속도가 빠를수록 지도를 넓게 보여 준다`() {
        val policy = SpeedZoomPolicy()
        assertEquals(0, policy.update(40f))
        assertEquals(1.0f, policy.factor(), 0.001f)
        assertEquals(1, policy.update(61f))
        assertEquals(0.82f, policy.factor(), 0.001f)
        assertEquals(2, policy.update(82f))
        assertEquals(0.68f, policy.factor(), 0.001f)
    }

    @Test
    fun `경계에서 속도가 흔들려도 단계가 들썩이지 않는다`() {
        val policy = SpeedZoomPolicy()
        policy.update(65f) // 1단계
        assertEquals(1, policy.update(58f)) // 55~60 사이 — 그대로
        assertEquals(0, policy.update(54f)) // 55 미만이면 내려온다
        policy.update(85f) // 2단계
        assertEquals(2, policy.update(77f))
        assertEquals(1, policy.update(74f))
    }

    @Test
    fun `이상한 속도값은 0으로 본다`() {
        val policy = SpeedZoomPolicy()
        assertEquals(0, policy.update(Float.NaN))
        assertEquals(0, policy.update(-5f))
    }

    // ── 안내 중 터치 메뉴 ─────────────────────────────────────────────────

    @Test
    fun `터치 메뉴는 열고 닫고 스와이프로 항목을 옮긴다`() {
        val menu = TouchMenuState()
        assertFalse(menu.isOpen)
        assertNull(menu.selected())
        menu.open()
        assertTrue(menu.isOpen)
        assertEquals("경로 취소", menu.selected()?.label)
        menu.move(1)
        assertEquals("카메라 제보", menu.selected()?.label)
        assertEquals("camera_report", menu.selected()?.action)
        menu.move(1)
        assertEquals("음성 명령", menu.selected()?.label)
        menu.move(1) // 끝에서 처음으로
        assertEquals("경로 취소", menu.selected()?.label)
        menu.move(-1) // 앞으로 돌아간다
        assertEquals("음성 명령", menu.selected()?.label)
        menu.close()
        assertFalse(menu.isOpen)
        assertNull(menu.selected())
    }

    @Test
    fun `메뉴가 닫혀 있으면 스와이프해도 선택이 바뀌지 않는다`() {
        val menu = TouchMenuState()
        assertEquals(0, menu.move(1))
        assertNull(menu.selected())
    }

    @Test
    fun `메뉴는 3개 항목을 가진다`() {
        assertEquals(3, TouchMenuState.DEFAULT_ITEMS.size)
        assertEquals(
            listOf("cancel_route", "camera_report", "voice_command"),
            TouchMenuState.DEFAULT_ITEMS.map { it.action }
        )
    }

    // ── 주유소 가격 라벨 ──────────────────────────────────────────────────

    @Test
    fun `가격 라벨은 천단위 쉼표와 최저가 별표`() {
        assertEquals("1,589", FuelPriceLabels.priceText(1589))
        assertEquals("", FuelPriceLabels.priceText(0))
        val cheapest = FuelStationItem(37.5, 127.0, "최저주유소", "gasoline", 1589, isCheapest = true, distanceM = 400)
        val normal = FuelStationItem(37.51, 127.0, "보통주유소", "gasoline", 1640, distanceM = 500)
        assertEquals("★1,589", FuelPriceLabels.label(cheapest))
        assertEquals("1,640", FuelPriceLabels.label(normal))
        assertEquals("LPG", FuelPriceLabels.label(normal.copy(kind = "lpg", priceWon = 0)))
        assertEquals("EV", FuelPriceLabels.kindShort("ev"))
    }

    @Test
    fun `가격이 있는 항목만 지도에 그린다`() {
        val items = listOf(
            FuelStationItem(37.5, 127.0, "A", "gasoline", 1600),
            FuelStationItem(37.51, 127.0, "B", "ev", 0),
            FuelStationItem(0.0, 0.0, "C", "gasoline", 1500) // 좌표 없음
        )
        val priced = FuelPriceLabels.priced(items)
        assertEquals(1, priced.size)
        assertEquals("A", priced[0].name)
        assertEquals("D", FuelPriceLabels.cheapest(items + items[0].copy(name = "D", priceWon = 1400))?.name)
    }
}
