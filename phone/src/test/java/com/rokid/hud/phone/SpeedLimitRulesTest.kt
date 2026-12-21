package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 제한속도 파싱·도로 선택 규칙 단위 테스트(v2.15). */
class SpeedLimitRulesTest {

    @Test
    fun parseMaxspeedHandlesUnitsAndKoreanDefaults() {
        assertEquals(50, parseMaxspeed("50"))
        assertEquals(50, parseMaxspeed("50 km/h"))
        assertEquals(60, parseMaxspeed("60kph"))
        assertEquals(48, parseMaxspeed("30 mph"))          // 30 × 1.60934 = 48.28
        assertEquals(19, parseMaxspeed("10 kn"))           // 10 × 1.852 = 18.52
        assertEquals(50, parseMaxspeed("KR:urban"))
        assertEquals(50, parseMaxspeed("kr:urban"))
        assertEquals(60, parseMaxspeed("KR:rural"))
        assertEquals(100, parseMaxspeed("KR:expressway"))
        assertEquals(100, parseMaxspeed("KR:motorway"))
        assertEquals(50, parseMaxspeed("50;60"))           // 복수 표기 → 더 낮은 제한
        assertEquals(-1, parseMaxspeed("none"))
        assertEquals(-1, parseMaxspeed("signals"))
        assertEquals(-1, parseMaxspeed("walk"))
        assertEquals(-1, parseMaxspeed(""))
        assertEquals(-1, parseMaxspeed("abc"))
        assertEquals(-1, parseMaxspeed("0"))
    }

    @Test
    fun roadClassPriorityAvoidsSideStreetAndFootpath() {
        assertTrue(isDrivableHighway("primary"))
        assertTrue(isDrivableHighway("residential"))
        assertFalse(isDrivableHighway("footway"))
        assertFalse(isDrivableHighway("path"))
        assertFalse(isDrivableHighway("cycleway"))
        assertFalse(isDrivableHighway("construction"))

        // 현재 위치는 주도로(4m, 60km/h) 위 — 18m 옆 이면도로(30km/h)를 잡으면 안 된다.
        val mainVsService = listOf(
            WaySpeedCandidate(distanceM = 18.0, highway = "service", speedKmh = 30),
            WaySpeedCandidate(distanceM = 4.0, highway = "primary", speedKmh = 60)
        )
        assertEquals(60, chooseBestWay(mainVsService)?.speedKmh)

        // 25m 옆 residential(30)보다 12m primary(60)를 우선한다(거리+등급 가중치).
        val mainVsResidential = listOf(
            WaySpeedCandidate(distanceM = 25.0, highway = "residential", speedKmh = 30),
            WaySpeedCandidate(distanceM = 12.0, highway = "primary", speedKmh = 60)
        )
        assertEquals(60, chooseBestWay(mainVsResidential)?.speedKmh)

        // 같은 위치·같은 거리면 간선도로 등급을 선택한다.
        val sameDist = listOf(
            WaySpeedCandidate(distanceM = 10.0, highway = "residential", speedKmh = 30),
            WaySpeedCandidate(distanceM = 10.0, highway = "secondary", speedKmh = 50)
        )
        assertEquals(50, chooseBestWay(sameDist)?.speedKmh)

        // 반경 40m 밖이거나 속도를 모르는 후보는 버린다.
        assertNull(chooseBestWay(listOf(WaySpeedCandidate(45.0, "primary", 50))))
        assertNull(chooseBestWay(listOf(WaySpeedCandidate(5.0, "primary", -1))))

        // v6.2 P2-01: 주차장 통로(service) 2~3m 가 30m 옆 본선을 덮지 않는다 — service 페널티 상향
        val onService = listOf(
            WaySpeedCandidate(distanceM = 3.0, highway = "service", speedKmh = 20),
            WaySpeedCandidate(distanceM = 30.0, highway = "primary", speedKmh = 60)
        )
        assertEquals(60, chooseBestWay(onService)?.speedKmh)
        // service 도로뿐이면 그 값을 그대로 쓴다
        assertEquals(20, chooseBestWay(listOf(WaySpeedCandidate(distanceM = 3.0, highway = "service", speedKmh = 20)))?.speedKmh)
    }
}
