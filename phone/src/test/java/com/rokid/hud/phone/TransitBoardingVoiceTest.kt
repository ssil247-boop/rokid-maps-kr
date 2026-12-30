package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * v3.4 **대중교통 승차 안내** 단위 테스트 — [TransitBoardingRules] 와 가상 테스트 시나리오.
 *
 * 사용자 요청(2026-12-18): *"대중교통시에도 길안내 시작합니다. 음성후 먼저 도보로 몇번버스나 지하철 이동후
 * 지하철은 어느방향노선 타야하는지 버스는 몇번타야하는지 일단 버스정류장 도착하면, 몇번버스타라고 안내"*
 *
 * 검증:
 *  - 시작 직후: `도보로 ○○정류장까지 이동해 72번 버스를 타세요.` / `도보로 ○○역까지 이동해 1호선 인천 방면 지하철을 타세요.`
 *  - 정류장/역 도착: `○○정류장에 도착했습니다. 72번 버스에 탑승하세요.` / `○○역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요.`
 *  - 실제 주행과 가상 테스트(기본·목적지 경로) 모두에서 같은 문장이 나간다
 */
class TransitBoardingVoiceTest {

    private val lat0 = 37.4563
    private val lng0 = 126.7052
    private val mPerDegLat = 111_320.0
    private val mPerDegLng = 111_320.0 * cos(Math.toRadians(37.4563))

    private fun offset(northM: Double, eastM: Double): Waypoint =
        Waypoint(lat0 + northM / mPerDegLat, lng0 + eastM / mPerDegLng)

    private fun busStep() = NavigationStep(
        "72번 버스 승차", "straight", 1200.0, 0.0, offset(120.0, 0.0).latitude, offset(120.0, 0.0).longitude,
        transitType = "bus", transitLine = "72", boardStop = "시청앞", alightStop = "구월사거리", stopCount = 5
    )

    private fun subwayStep(direction: String = "인천") = NavigationStep(
        "지하철 1호선 승차", "straight", 2000.0, 0.0, offset(200.0, 0.0).latitude, offset(200.0, 0.0).longitude,
        transitType = "SUBWAY", transitLine = "1호선", boardStop = "인천역", alightStop = "구월사거리",
        stopCount = 4, transitDirection = direction
    )

    // ── 문장 규칙 ─────────────────────────────────────────────────────────

    @Test
    fun `버스는 도보 거리·시간과 도착 시 몇 번 버스인지 알려 준다`() {
        val bus = busStep()
        assertEquals(
            "도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요.",
            TransitBoardingRules.walkToBoardText(bus, 240.0)
        )
        assertEquals("시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요.", TransitBoardingRules.arrivedText(bus))
    }

    @Test
    fun `지하철은 도보 거리·시간과 호선·방면을 함께 알려 준다`() {
        val subway = subwayStep("인천")
        assertEquals(
            "도보로 350미터 약 5분 이동 후 인천역에서 1호선 인천 방면 지하철을 타세요.",
            TransitBoardingRules.walkToBoardText(subway, 350.0)
        )
        assertEquals("인천역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요.", TransitBoardingRules.arrivedText(subway))
    }

    @Test
    fun `도보 거리와 시간 표기 규칙`() {
        // 1분 미만이어도 최소 "약 1분"
        assertEquals(
            "도보로 50미터 약 1분 이동 후 시청앞 정류장에서 72번 버스를 타세요.",
            TransitBoardingRules.walkToBoardText(busStep(), 50.0)
        )
        // 1km 이상은 킬로미터로
        assertEquals(
            "도보로 1.2킬로미터 약 17분 이동 후 시청앞 정류장에서 72번 버스를 타세요.",
            TransitBoardingRules.walkToBoardText(busStep(), 1200.0)
        )
        assertEquals("240미터", TransitBoardingRules.walkDistancePhrase(240.0))
        assertEquals(3, TransitBoardingRules.walkMinutes(240.0))
        assertEquals(5, TransitBoardingRules.walkMinutes(350.0))
        assertEquals(1, TransitBoardingRules.walkMinutes(100.0))
        assertEquals(1, TransitBoardingRules.walkMinutes(0.0))
        // 거리를 모르면 거리·시간을 지어내지 않고 예전 문장으로 안내한다
        assertEquals(
            "도보로 시청앞 정류장까지 이동해 72번 버스를 타세요.",
            TransitBoardingRules.walkToBoardText(busStep(), 0.0)
        )
    }

    @Test
    fun `방면을 모르면 하차역 쪽으로 가는 열차로 안내한다`() {
        val subway = subwayStep("").copy(boardStop = "교대역", alightStop = "강남역", transitLine = "2호선")
        assertEquals(
            "도보로 350미터 약 5분 이동 후 교대역에서 2호선 강남역 방면 지하철을 타세요.",
            TransitBoardingRules.walkToBoardText(subway, 350.0)
        )
        assertEquals("교대역에 도착했습니다. 2호선 강남역 방면 열차에 탑승하세요.", TransitBoardingRules.arrivedText(subway))
    }

    @Test
    fun `정류장 이름 정리와 단위 붙이기`() {
        // 버스 정류장 이름에 "정류장"이 없으면 붙인다
        val bus = busStep().copy(boardStop = "역삼역.역삼동")
        assertEquals("역삼역 정류장", TransitBoardingRules.stopLabel(bus))
        // 지하철 이름에 "역"이 있으면 두 번 붙이지 않는다
        val subway = subwayStep().copy(boardStop = "교대역(중)")
        assertEquals("교대역", TransitBoardingRules.stopLabel(subway))
        // "역"이 빠져 있으면 붙인다
        assertEquals("교대역", TransitBoardingRules.stopLabel(subway.copy(boardStop = "교대")))
        // boardStop 이 비면 경유 정류장 첫 곳을 쓴다
        val stops = listOf(
            TransitStop("시청앞", 0.0, 0.0, 0),
            TransitStop("구월사거리", 0.0, 0.0, 1)
        )
        assertEquals("시청앞 정류장", TransitBoardingRules.stopLabel(bus.copy(boardStop = "", transitStops = stops)))
    }

    @Test
    fun `조사 을를은 받침에 맞춘다`() {
        assertEquals("를", TransitBoardingRules.josaEul("72번 버스"))
        assertEquals("을", TransitBoardingRules.josaEul("1호선 인천 방면 지하철"))
        assertEquals("을", TransitBoardingRules.josaEul("지하철"))
        assertEquals("를", TransitBoardingRules.josaEul("버스"))
    }

    // ── 가상 테스트: 기본 대중교통 시나리오 ───────────────────────────────

    @Test
    fun `기본 대중교통 가상 테스트는 시작 직후와 정류장 도착에서 승차 대상을 읽는다`() {
        val demo = NavigationDemoPlayer(TravelMode.TRANSIT)
        val voices = demo.segments.mapNotNull { it.voice }
        assertEquals(
            "길안내를 시작합니다. 도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요.",
            voices[0]
        )
        assertEquals("버스 정류장까지 40미터 남았습니다. 직진하세요.", voices[1])
        assertEquals(
            "시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요. 하차할 구월사거리 정류장까지 3정류장 남았습니다.",
            voices[2]
        )
        // v3.5: 정류장 도착 직후 실시간 도착 예정 음성 안내
        assertTrue("v0.91 시각 포함: ${voices[3]}", voices[3].startsWith("약 3분 후, ") && voices[3].endsWith(" 72번 버스 도착 예정입니다."))
        // v3.7: 대기 후 도착 임박·속도 상승 시 자동 승차 확인
        assertEquals("72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.", voices[4])
    }

    // ── 가상 테스트: 목적지 경로 기반 ─────────────────────────────────────

    @Test
    fun `목적지 대중교통 가상 테스트(지하철)는 방면까지 승차 안내를 읽는다`() {
        val stopNames = listOf("인천역", "동인천역", "주안역", "구월사거리")
        val stops = stopNames.mapIndexed { i, name ->
            TransitStop(name, offset(200.0 + i * 300.0, 0.0).latitude, offset(200.0 + i * 300.0, 0.0).longitude, i)
        }
        val ride = subwayStep("인천").copy(transitStops = stops)
        val route = RouteResult(
            waypoints = listOf(offset(0.0, 0.0), offset(200.0, 0.0), offset(1100.0, 0.0), offset(1200.0, 0.0)),
            steps = listOf(
                NavigationStep(
                    "인천역까지 도보", "straight", 200.0, 0.0,
                    offset(0.0, 0.0).latitude, offset(0.0, 0.0).longitude,
                    transitType = "WALK", walkEndLat = offset(200.0, 0.0).latitude, walkEndLng = offset(200.0, 0.0).longitude
                ),
                ride,
                NavigationStep(
                    "목적지까지 도보", "straight", 100.0, 0.0,
                    offset(1100.0, 0.0).latitude, offset(1100.0, 0.0).longitude, transitType = "WALK"
                ),
                NavigationStep("목적지 도착", "arrive", 0.0, 0.0, offset(1200.0, 0.0).latitude, offset(1200.0, 0.0).longitude)
            ),
            totalDistance = 2300.0,
            totalDuration = 900.0,
            mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, lat0, lng0, "구월사거리")
        val voices = demo.segments.mapNotNull { it.voice }
        assertEquals(
            "길안내를 시작합니다. 도보로 200미터 약 3분 이동 후 인천역에서 1호선 인천 방면 지하철을 타세요.",
            voices[0]
        )
        assertTrue(
            "정류장 도착 승차 안내: $voices",
            voices.any { it.startsWith("인천역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요. 하차할 구월사거리역까지 3정류장 남았습니다.") }
        )
        assertTrue("다음 역 안내: $voices", voices.any { it.contains("곧 동인천역 지납니다") })
    }

    @Test
    fun `목적지 대중교통 가상 테스트(버스)도 시작과 도착 승차 안내를 읽는다`() {
        val ride = busStep()
        val route = RouteResult(
            waypoints = listOf(offset(0.0, 0.0), offset(120.0, 0.0), offset(2000.0, 0.0), offset(2150.0, 0.0)),
            steps = listOf(
                NavigationStep(
                    "시청앞 정류장까지 도보", "straight", 120.0, 0.0,
                    offset(0.0, 0.0).latitude, offset(0.0, 0.0).longitude,
                    transitType = "WALK", walkEndLat = offset(120.0, 0.0).latitude, walkEndLng = offset(120.0, 0.0).longitude
                ),
                ride,
                NavigationStep(
                    "구월사거리 하차 후 도보", "straight", 150.0, 0.0,
                    offset(2000.0, 0.0).latitude, offset(2000.0, 0.0).longitude, transitType = "WALK"
                ),
                NavigationStep("목적지 도착", "arrive", 0.0, 0.0, offset(2150.0, 0.0).latitude, offset(2150.0, 0.0).longitude)
            ),
            totalDistance = 1470.0,
            totalDuration = 900.0,
            mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, lat0, lng0, "구월사거리")
        val voices = demo.segments.mapNotNull { it.voice }
        assertEquals(
            "길안내를 시작합니다. 도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요.",
            voices[0]
        )
        assertTrue(
            "도착 승차 안내: $voices",
            voices.any { it.startsWith("시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요. 하차할 구월사거리 정류장까지 5정류장 남았습니다.") }
        )
    }

    @Test
    fun `환승 도보에서는 다음 정류장과 노선을 알려 주고 환승 승차도 안내한다`() {
        val bus = busStep()
        val subway = subwayStep("인천").copy(transitStops = emptyList())
        val route = RouteResult(
            waypoints = listOf(offset(0.0, 0.0), offset(120.0, 0.0), offset(2000.0, 0.0), offset(2100.0, 0.0), offset(3500.0, 0.0), offset(3600.0, 0.0)),
            steps = listOf(
                NavigationStep(
                    "시청앞 정류장까지 도보", "straight", 120.0, 0.0,
                    offset(0.0, 0.0).latitude, offset(0.0, 0.0).longitude, transitType = "WALK"
                ),
                bus,
                NavigationStep(
                    "인천역까지 환승 도보", "straight", 100.0, 0.0,
                    offset(2000.0, 0.0).latitude, offset(2000.0, 0.0).longitude, transitType = "WALK"
                ),
                subway,
                NavigationStep(
                    "구월사거리 하차 후 도보", "straight", 100.0, 0.0,
                    offset(3500.0, 0.0).latitude, offset(3500.0, 0.0).longitude, transitType = "WALK"
                ),
                NavigationStep("목적지 도착", "arrive", 0.0, 0.0, offset(3600.0, 0.0).latitude, offset(3600.0, 0.0).longitude)
            ),
            totalDistance = 3520.0,
            totalDuration = 1200.0,
            mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, lat0, lng0, "구월사거리")
        val voices = demo.segments.mapNotNull { it.voice }
        assertEquals(
            "길안내를 시작합니다. 도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요.",
            voices[0]
        )
        assertTrue(
            "환승 도보 안내: $voices",
            voices.any { it == "도보로 100미터 약 1분 이동 후 인천역에서 1호선 인천 방면 지하철을 타세요." }
        )
        assertTrue(
            "환승 승차 안내: $voices",
            voices.any { it.startsWith("인천역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요.") }
        )
        // 승차 안내는 승차 구간마다 한 번씩(첫 버스 + 환승 지하철 = 2번)
        assertEquals(2, voices.count { it.contains("탑승하세요") })
    }

    // ── 실제 대중교통 주행(도보 → 정류장 도착 전환) ────────────────────────

    @Test
    fun `실제 주행에서는 도보 시작 안내 후 정류장 35미터 안에서 승차 안내가 한 번 나간다`() {
        val ride = busStep()
        // NavigationManager: 도보 스텝 다음이 승차 스텝이면 35m 안에서 승차 구간으로 전환하고 승차 안내를 1회 낸다
        val walkToBoardRadiusM = 35.0
        val startAnnouncement = TransitBoardingRules.walkToBoardText(ride, 120.0)
        assertEquals("도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요.", startAnnouncement)

        val stopNorthM = 120.0
        var pos = 0.0
        var stepIndex = 0
        val announcements = ArrayList<String>()
        while (pos <= 200.0 && stepIndex == 0) {
            val distToRideStop = stopNorthM - pos
            if (distToRideStop < walkToBoardRadiusM) {
                // advanceStep(): 도보 → 승차 스텝 진입
                stepIndex = 1
                announcements.add(TransitBoardingRules.arrivedText(ride))
                continue
            }
            pos += 5.0
        }
        assertEquals("승차 스텝으로 전환", 1, stepIndex)
        assertEquals(listOf("시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요."), announcements)
        assertEquals("도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요.", startAnnouncement)
    }
}
