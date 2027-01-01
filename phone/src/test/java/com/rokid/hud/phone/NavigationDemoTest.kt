package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.25 **내비안내 테스트(가상 체험)** 단위 테스트 — 차량·대중교통·도보 세 가지 시나리오.
 *
 * 사용자 요청(2026-12-17): *"내비안내 테스트 버튼을 만들어서 실사용전 체험하게 만들어져"* ·
 * *"차량/대중교통/도보 모두 가상실행 가능하게"*
 *
 * 검증:
 *  - 세 모드 모두 `길안내를 시작하겠습니다.` 로 시작하고 `목적지에 도착하였습니다.` 뒤 **4초**에 끝난다
 *  - 구간이 0ms부터 빈틈·겹침 없이 이어지고, 거리·속도가 앞뒤로 자연스럽게 이어진다
 *  - 차량: 450→300→120→40m 구간 음성, 150m 안에서 교차로 집중 지도 조건 충족, 보호구역 30km/h +
 *    38km/h 과속 경고음
 *  - 대중교통: 정류장 도보 → 승차 → 하차까지 5·4·3·2·1정거장 카운트다운 → 하차 후 도보 → 도착
 *  - 도보: 1m 단위 거리 + 좌/우회전 음성(`직진 130미터 후 … 우회전입니다`, `지금 우회전하세요`)
 */
class NavigationDemoTest {

    private fun player(mode: TravelMode) = NavigationDemoPlayer(mode)

    // ── 공통: 시작·도착·자동 종료 ─────────────────────────────────────────

    @Test
    fun `세 모드 모두 길안내 시작 음성으로 시작한다`() {
        for (mode in TravelMode.entries) {
            val demo = player(mode)
            assertEquals("$mode 첫 구간", 0, demo.segments.first().startMs)
            // v3.4: 대중교통은 시작 음성 직후 도보로 어느 정류장/역에서 무엇을 타는지 이어 읽는다.
            if (mode == TravelMode.TRANSIT) {
                assertTrue(
                    "$mode 시작 음성",
                    demo.segments.first().voice!!.startsWith(GuidanceVoice.START_TEXT)
                )
                assertTrue(
                    "$mode 승차 안내",
                    demo.segments.first().voice!!.contains("도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요.")
                )
            } else {
                assertEquals("$mode 시작 음성", GuidanceVoice.START_TEXT, demo.segments.first().voice)
            }
            // 첫 프레임은 안내가 살아 있고 도착 전이다
            val first = demo.frameAt(0)
            assertFalse("$mode", first.arrived)
            assertFalse("$mode", first.finished)
            assertTrue("$mode 안내문구", first.instruction.isNotBlank())
        }
    }

    @Test
    fun `도착 음성 뒤 사초 뒤에 자동 종료된다`() {
        for (mode in TravelMode.entries) {
            val demo = player(mode)
            val arriveSeg = demo.segments.first { it.arrived }
            assertEquals("$mode 도착 음성", GuidanceVoice.ARRIVAL_TEXT, arriveSeg.voice)
            assertEquals("$mode 도착 시각", arriveSeg.startMs, demo.arriveMs)
            assertEquals(
                "$mode 도착 4초 뒤 종료",
                NavigationDemoPlayer.ARRIVAL_HOLD_MS,
                demo.finishMs - demo.arriveMs
            )
            // 도착 구간 안에서는 아직 끝나지 않았고, 4초가 지나면 끝난다
            val atArrival = demo.frameAt(demo.arriveMs)
            assertTrue("$mode 도착 프레임", atArrival.arrived)
            assertFalse("$mode 도착 직후는 아직 재생 중", atArrival.finished)
            assertTrue("$mode 종료 프레임", demo.frameAt(demo.finishMs).finished)
            // 체험 전체 길이는 20~30초
            assertTrue("$mode 전체 길이 ${demo.finishMs}ms", demo.finishMs in 20_000..30_000)
        }
    }

    @Test
    fun `구간은 빈틈없이 이어지고 거리와 속도가 끊기지 않는다`() {
        for (mode in TravelMode.entries) {
            val demo = player(mode)
            for (i in demo.segments.indices) {
                val seg = demo.segments[i]
                assertTrue("$mode ${seg.key} 구간 길이", seg.endMs > seg.startMs)
                if (i > 0) {
                    val prev = demo.segments[i - 1]
                    assertEquals("$mode ${prev.key}→${seg.key} 빈틈", prev.endMs, seg.startMs)
                    assertEquals(
                        "$mode ${prev.key}→${seg.key} 속도 이어짐",
                        prev.speedEndKmh, seg.speedStartKmh, 0.001f
                    )
                    // 같은 안내(같은 회전)가 이어지는 동안에는 남은 거리도 이어져야 한다.
                    // 다음 회전으로 넘어가면 새 회전까지의 거리라 값이 새로 시작한다.
                    if (prev.instruction == seg.instruction && prev.maneuver == seg.maneuver) {
                        assertEquals(
                            "$mode ${prev.key}→${seg.key} 거리 이어짐",
                            prev.distEndM, seg.distStartM, 0.001
                        )
                    }
                }
            }
            // 마지막 구간 끝 = 도착 + 4초
            assertEquals("$mode 마지막 구간", demo.finishMs, demo.segments.last().endMs)
        }
    }

    @Test
    fun `재생 범위를 벗어난 시각도 안전하게 처리한다`() {
        val demo = player(TravelMode.DRIVING)
        val before = demo.frameAt(-5_000)
        assertEquals(0, before.elapsedMs)
        assertEquals(demo.segments.first().key, before.segmentKey)
        val after = demo.frameAt(demo.finishMs + 30_000)
        assertTrue(after.finished)
        assertTrue(after.arrived)
        assertEquals(0f, after.speedKmh, 0.001f)
        assertEquals(-1, after.cameraDistM)
    }

    // ── 차량 ──────────────────────────────────────────────────────────────

    @Test
    fun `차량은 우회전을 사전 안내와 시점 안내 두 번만 읽는다`() {
        val demo = player(TravelMode.DRIVING)
        // 3초: 450m 부근 — 사전 안내는 일반도로 300m 기준 문구
        val t3 = demo.frameAt(3_000)
        assertEquals("right", t3.maneuver)
        assertTrue("3초 거리 ${t3.distToNextStep}", t3.distToNextStep in 440.0..455.0)
        assertTrue(t3.instruction.contains("우회전"))
        assertEquals(
            "약 300미터 앞 우회전입니다.",
            demo.segments.first { it.key == "turn_500" }.voice
        )
        // 6초: 300m, 8.5초: 120m, 11초: 40m — 화면 거리는 그대로 보여 준다
        assertTrue(demo.frameAt(6_000).distToNextStep in 295.0..305.0)
        assertTrue(demo.frameAt(8_500).distToNextStep in 118.0..125.0)
        assertTrue(demo.frameAt(11_000).distToNextStep in 38.0..45.0)
        // v2.27: 방향전환 음성은 딱 두 번(사전 + 시점)
        val voices = demo.segments.filter { it.key.startsWith("turn_") }.mapNotNull { it.voice }
        assertEquals("음성 문장: $voices", 2, voices.size)
        assertEquals("약 300미터 앞 우회전입니다.", voices[0])
        assertEquals("우회전입니다.", voices[1])
        // 거리는 시간이 갈수록 줄어든다(주행 흐름)
        var last = Double.MAX_VALUE
        for (t in 3_000..12_750 step 250) {
            val d = demo.frameAt(t).distToNextStep
            assertTrue("${t}ms 거리 ${d}", d <= last + 0.001)
            last = d
        }
    }

    @Test
    fun `차량은 백오십미터 안에서 안경 교차로 집중 지도 조건을 만족한다`() {
        val demo = player(TravelMode.DRIVING)
        // 교차로 반경 150m 안(집중 모드 진입 조건) — 8.5초 이후
        assertTrue(demo.frameAt(9_000).distToNextStep <= 150.0)
        assertTrue(demo.frameAt(12_000).distToNextStep <= 150.0)
        // 그 전(6초, 300m)에는 아직 집중 모드가 아니다
        assertTrue(demo.frameAt(6_000).distToNextStep > 150.0)
        // 교차로 좌표를 함께 보내야 안경이 지도 중심을 옮길 수 있다
        val turn = demo.turnPoint()
        assertTrue(turn.latitude > demo.baseLat)
        assertTrue(demo.routeResult().waypoints.size >= 2)
    }

    @Test
    fun `차량은 보호구역 삼십킬로에서 삼십팔킬로 과속 경고음을 울린다`() {
        val demo = player(TravelMode.DRIVING)
        // 16~19초: 보호구역 안, 제한 30km/h
        val inZone = demo.frameAt(17_000)
        assertTrue(inZone.inSchoolZone)
        assertEquals(30, inZone.speedLimitKmh)
        assertTrue(inZone.schoolZoneName.contains("어린이보호구역") || inZone.schoolZoneName.contains("초등학교"))
        // 19~21초: 38km/h — 과속(허용 +3 초과)
        val over = demo.frameAt(20_000)
        assertTrue("20초 속도 ${over.speedKmh}", over.speedKmh >= 38f)
        assertTrue("과속 판정", over.overSpeed(3))
        assertTrue("카메라 전방", over.cameraDistM in 1..500)
        assertEquals(30, over.cameraLimitKmh)
        // 경고음은 과속 구간에서 한 번 — 티맵식 `삐-비-빅!`
        val chimes = demo.segments.filter { it.chime != DemoChime.NONE }
        assertEquals(1, chimes.size)
        assertEquals(DemoChime.OVERSPEED_WARNING, chimes.first().chime)
        assertEquals("overspeed", chimes.first().key)
        // 보호구역 진입 전에는 제한속도가 30km/h 로 미리 내려간다
        assertEquals(30, demo.frameAt(13_500).speedLimitKmh)
        assertTrue(demo.frameAt(13_500).schoolZoneDistM > 0)
    }

    // ── 대중교통 ──────────────────────────────────────────────────────────

    @Test
    fun `대중교통은 정류장마다 지나기 전과 지난 직후를 안내한다`() {
        val demo = player(TravelMode.TRANSIT)
        val keys = demo.segments.map { it.key }
        assertEquals(
            listOf(
                "walk_to_stop", "walk_stop_near",
                "bus_stop_arrive", "bus_wait", "bus_board",
                "bus_ride_before_1", "bus_ride_after_1",
                "bus_ride_before_2", "bus_ride_after_2",
                "bus_alight",
                "transfer_walk",
                "subway_stop_arrive", "subway_wait", "subway_board",
                "subway_ride_before_1", "subway_ride_after_1",
                "subway_alight",
                "walk_after_ride", "arrive"
            ),
            keys
        )
        // 정류장까지 도보 — 거리가 줄어든다
        assertTrue(demo.frameAt(0).distToNextStep > demo.frameAt(1_900).distToNextStep)
        // 버스 정류장 도착·대기 — 버스 아이콘 + 실시간 도착 HUD 글 + 현재 정류장·남은 정류장 수
        val busWait = demo.frameAt(6_000)
        assertEquals("bus", busWait.iconMode)
        assertTrue("v0.91 HH:MM 포함: ${busWait.transitArrivalText}", busWait.transitArrivalText.startsWith("72번 · 3분 후 ("))
        assertTrue(busWait.instruction.contains("승차"))
        assertTrue(busWait.transitStopInfo.contains("현재 시청앞 정류장"))
        assertTrue(busWait.transitStopInfo.contains("3정거장 남음"))
        assertEquals(3, demo.transitStopCountAt(6_000))
        // 하차까지 3 → 1 정류장 카운트다운(전·후 구간마다 한 칸씩)
        assertEquals(3, demo.transitStopCountAt(7_500))
        assertEquals(3, demo.transitStopCountAt(8_500))
        assertEquals(2, demo.transitStopCountAt(9_500))
        assertEquals(2, demo.transitStopCountAt(10_500))
        assertEquals(1, demo.transitStopCountAt(12_000))
        // 지하철 환승(1호선 인천 방면) — 지하철 아이콘 + 실시간 도착 HUD 글
        val subwayWait = demo.frameAt(16_500)
        assertEquals("subway", subwayWait.iconMode)
        assertTrue("v0.91 HH:MM 포함: ${subwayWait.transitArrivalText}", subwayWait.transitArrivalText.startsWith("1호선 인천 방향 · 2분 후 ("))
        assertTrue(subwayWait.transitStopInfo.contains("현재 부평역"))
        assertTrue(subwayWait.transitStopInfo.contains("2정거장 남음"))
        assertEquals(2, demo.transitStopCountAt(16_500))
        assertEquals(2, demo.transitStopCountAt(18_000))
        assertEquals(2, demo.transitStopCountAt(19_200))
        assertEquals(1, demo.transitStopCountAt(21_500))

        // v3.1 → v3.7: 정류장마다 "곧 → 현재" 문장이 실제 주행과 같은 순서로 나간다
        val voices = demo.segments.mapNotNull { it.voice }
        assertEquals("발화 ${voices.size}건 $voices", 19, voices.size)
        // v3.4: 시작 음성 직후 도보 거리·시간과 함께 어느 정류장에서 무엇을 타는지, 정류장 도착 시 승차 안내를 읽는다.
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
        // v0.91 (#5): 예정 시각을 함께 읽는다
        assertTrue("v0.91 시각 포함: ${voices[3]}", voices[3].startsWith("약 3분 후, ") && voices[3].endsWith(" 72번 버스 도착 예정입니다."))
        // v3.7: 대기 후 도착 임박·속도 상승 → 자동 승차 확인
        assertEquals("72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.", voices[4])
        assertEquals("곧 남동구청 정류장 지납니다. 하차할 구월사거리 정류장까지 3정류장 남았습니다.", voices[5])
        assertEquals("현재 남동구청 정류장, 하차할 구월사거리 정류장까지 2정류장 남았습니다.", voices[6])
        assertEquals("곧 만수동 정류장 지납니다. 하차할 구월사거리 정류장까지 2정류장 남았습니다.", voices[7])
        // v0.98 (#2): 하차 1정거장 전·하차 시점에 실주행과 같은 하차 후 환승 안내가 붙는다
        assertEquals(
            "현재 만수동 정류장, 1정류장 남았습니다. 다음 구월사거리 정류장에서 내리세요. 도보 120미터 이동해 1호선 승차입니다.",
            voices[8]
        )
        assertEquals("이번 정류장 구월사거리에서 하차하세요. 도보 120미터 이동해 1호선 승차입니다.", voices[9])
        // v3.5: 환승 도보 → 지하철역 도착·대기(실시간 도착 음성) → v3.7 자동 승차 확인
        assertEquals("도보로 120미터 약 2분 이동 후 부평역에서 1호선 인천 방면 지하철을 타세요.", voices[10])
        assertEquals("부평역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요. 하차할 인천역까지 2정류장 남았습니다.", voices[11])
        assertTrue("v0.91 시각 포함: ${voices[12]}", voices[12].startsWith("약 2분 후, ") && voices[12].endsWith(" 1호선 인천 방면 열차 도착 예정입니다."))
        assertEquals("1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.", voices[13])
        assertEquals("곧 동암역 지납니다. 하차할 인천역까지 2정류장 남았습니다.", voices[14])
        assertEquals("현재 동암역, 1정류장 남았습니다. 다음 인천역에서 내리세요. 도보 100미터 이동하면 목적지입니다.", voices[15])
        assertEquals("이번 역 인천에서 하차하세요. 도보 100미터 이동하면 목적지입니다.", voices[16])
        assertEquals("내렸습니다. 목적지까지 도보 100미터입니다.", voices[17])
        assertEquals(GuidanceVoice.ARRIVAL_TEXT, voices[18])
        // 같은 문장이 두 번 나가지 않는다
        assertEquals("중복 발화 없음", voices.size, voices.toSet().size)
        // 하차 후 도보 → 도착
        val afterRide = demo.frameAt(24_500)
        assertTrue(afterRide.instruction.contains("목적지"))
        assertTrue(afterRide.transitStopInfo.isBlank())
        assertTrue(demo.frameAt(demo.arriveMs + 1).transitStopInfo.isBlank())
        // 대중교통 경로 요약에 버스·요금이 담긴다
        val route = demo.routeResult()
        assertEquals("transit", route.mode)
        assertEquals(1_500, route.fareWon)
        assertTrue(route.summaryPoints.any { it.title.contains("시청앞") })
    }

    @Test
    fun `대중교통 가상 테스트는 도보 사람 버스 지하철 아이콘과 실시간 도착 안내를 보여 준다`() {
        val demo = player(TravelMode.TRANSIT)
        // 도보 구간 — 사람(걷는) 아이콘
        assertEquals("walking", demo.frameAt(500).iconMode)
        assertEquals("walking", demo.frameAt(2_500).iconMode)
        // 버스 정류장 도착·대기 — 버스 아이콘 + `72번 · 3분 후 도착` + 음성
        val busStop = demo.segments.first { it.key == "bus_stop_arrive" }
        val busWait = demo.segments.first { it.key == "bus_wait" }
        assertEquals("bus", busStop.iconMode)
        assertTrue(busStop.transitArrivalText.startsWith("72번 · 3분 후 ("))
        assertEquals("bus", busWait.iconMode)
        assertTrue("v0.91 HH:MM 포함: ${busWait.transitArrivalText}", busWait.transitArrivalText.startsWith("72번 · 3분 후 ("))
        assertTrue("v0.91 시각 포함: ${busWait.voice}", busWait.voice!!.startsWith("약 3분 후, ") && busWait.voice!!.endsWith(" 72번 버스 도착 예정입니다."))
        // v3.7: 대기 후 속도 상승 + 도착 임박(잠시 후) → 자동 승차 확인
        val busBoard = demo.segments.first { it.key == "bus_board" }
        assertEquals("bus", busBoard.iconMode)
        assertEquals("v0.91: 승차 인식 즉시 도착 글 숨김", "", busBoard.transitArrivalText)
        assertEquals("72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.", busBoard.voice)
        assertTrue("속도 상승 ${busBoard.speedStartKmh}→${busBoard.speedEndKmh}", busBoard.speedStartKmh == 0f && busBoard.speedEndKmh >= 12f)
        // 버스 승차 중에는 버스 아이콘 유지·도착 글은 내려간다
        assertEquals("bus", demo.frameAt(8_500).iconMode)
        assertEquals("", demo.frameAt(8_500).transitArrivalText)
        // 환승 도보 — 다시 사람 아이콘
        assertEquals("walking", demo.frameAt(14_500).iconMode)
        assertEquals("", demo.frameAt(14_500).transitArrivalText)
        // 지하철역 도착·대기 — 지하철 아이콘 + `1호선 인천행 · 2분 후` + 음성
        val subStop = demo.segments.first { it.key == "subway_stop_arrive" }
        val subWait = demo.segments.first { it.key == "subway_wait" }
        assertEquals("subway", subStop.iconMode)
        assertTrue(subStop.transitArrivalText.startsWith("1호선 인천 방향 · 2분 후 ("))
        assertEquals("subway", subWait.iconMode)
        assertTrue(subWait.transitArrivalText.startsWith("1호선 인천 방향 · 2분 후 ("))
        assertTrue("v0.91 시각 포함: ${subWait.voice}", subWait.voice!!.startsWith("약 2분 후, ") && subWait.voice!!.endsWith(" 1호선 인천 방면 열차 도착 예정입니다."))
        // v3.7: 지하철도 대기 후 속도 상승 + 도착 임박(잠시 후) → 자동 승차 확인
        val subBoard = demo.segments.first { it.key == "subway_board" }
        assertEquals("subway", subBoard.iconMode)
        assertEquals("v0.91: 승차 인식 즉시 도착 글 숨김", "", subBoard.transitArrivalText)
        assertEquals("1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.", subBoard.voice)
        assertTrue("속도 상승 ${subBoard.speedStartKmh}→${subBoard.speedEndKmh}", subBoard.speedStartKmh == 0f && subBoard.speedEndKmh >= 12f)
        // 지하철 승차 중에는 지하철 아이콘 유지·도착 글 없음
        assertEquals("subway", demo.frameAt(20_500).iconMode)
        assertEquals("", demo.frameAt(20_500).transitArrivalText)
        // 하차 후 도보 — 사람 아이콘
        assertEquals("walking", demo.frameAt(24_500).iconMode)
        // 도착 4초 뒤(끝난 뒤)에는 도착 글이 없다
        assertEquals("", demo.frameAt(demo.finishMs).transitArrivalText)
        // 차량·도보 가상 테스트는 각각 승용차·사람 아이콘
        assertEquals("driving", player(TravelMode.DRIVING).frameAt(1_000).iconMode)
        assertEquals("walking", player(TravelMode.WALKING).frameAt(1_000).iconMode)
        // 가상 테스트도 분 단위 도착 예정 문장은 실시간 도착 안내 규칙을 쓴다
        assertTrue(GuidanceAudioPolicy.isTransitArrivalVoice(busWait.voice!!))
        assertTrue(GuidanceAudioPolicy.isTransitArrivalVoice(subWait.voice!!))
    }

    @Test
    fun `대중교통은 승차 중에는 안내 거리를 쓰지 않는다`() {
        val demo = player(TravelMode.TRANSIT)
        // 버스 이동 중(8~12초)에는 다음 정류장까지 거리 개념이 없다 — 정거장 수로만 안내
        val riding = demo.frameAt(8_500)
        assertEquals(0.0, riding.distToNextStep, 0.001)
        assertTrue(riding.transitStopInfo.contains("정류장"))
        // 승차 중에는 어린이보호구역·카메라 경고가 없다
        assertFalse(riding.inSchoolZone)
        assertEquals(-1, riding.cameraDistM)
    }

    // ── 도보 ──────────────────────────────────────────────────────────────

    @Test
    fun `도보는 미터 단위 거리로 좌우회전을 안내한다`() {
        val demo = player(TravelMode.WALKING)
        // 첫 구간 거리는 1m 단위(도보 확대 지도) — 1000m 미만
        assertTrue(demo.frameAt(1_000).distToNextStep in 220.0..241.0)
        // 회전 안내 세 단계
        val voices = demo.segments.mapNotNull { it.voice }
        assertTrue("먼 안내", voices.any { it.contains("직진") && it.contains("우회전입니다") })
        assertTrue("가까운 안내", voices.any { it.contains("앞 우회전입니다") })
        assertTrue("지금 회전", voices.any { it.contains("지금 우회전하세요") })
        // 회전 지점 대표 건물 이름이 말에 들어간다
        assertTrue(voices.any { it.contains("스타벅스") })
        // 마지막 도보 구간은 목적지 안내
        assertTrue(voices.any { it.contains("목적지입니다") })
        // 걷는 속도 — 차량(40km/h)과 구분된다
        assertTrue(demo.frameAt(5_000).speedKmh < 10f)
        assertEquals("walking", demo.routeResult().mode)
    }

    @Test
    fun `도보 경로는 회전 지점을 포함한다`() {
        val demo = player(TravelMode.WALKING)
        val wp = demo.routeResult().waypoints
        assertTrue("경로선 점 3개 이상", wp.size >= 3)
        val turn = demo.turnPoint()
        assertNotNull(turn)
        assertTrue("회전 지점이 출발지 북쪽", turn.latitude > demo.baseLat)
    }

    // ── 모드 선택 ─────────────────────────────────────────────────────────

    @Test
    fun `현재 선택한 이동 수단으로 그 모드 시나리오가 만들어진다`() {
        for (mode in TravelMode.entries) {
            val demo = NavigationDemoPlayer(mode)
            assertEquals(mode, demo.mode)
            assertEquals(mode.key, demo.frameAt(1_000).mode.key)
            assertEquals(mode.key, demo.routeResult().mode)
        }
        // 잘못된 키는 차량으로 본다(기존 앱 규칙과 동일)
        assertEquals(TravelMode.DRIVING, TravelMode.fromKey("???"))
    }

    @Test
    fun `어느 모드든 위치를 못 잡아도 기본 좌표로 동작한다`() {
        val demo = NavigationDemoPlayer(TravelMode.DRIVING, baseLat = 0.0, baseLng = 0.0)
        // 좌표 0,0 이면 기본 인천 좌표로 대체해 지도·교차로 좌표가 살아 있다
        assertTrue(demo.baseLat > 30.0)
        assertTrue(demo.turnPoint().latitude > demo.baseLat)
    }

    // ══ v2.26: 목적지 실제 경로 기반 가상 테스트 ════════════════════════
    // 사용자 요청(2026-12-17): "가상테스트도 목적지 정해서 할수 있게해줘"

    private val mPerDegLat = 111_320.0
    private val routeStartLat = 37.4563
    private val routeStartLng = 126.7052

    private fun offset(lat: Double, lng: Double, northM: Double, eastM: Double): Waypoint =
        Waypoint(
            lat + northM / mPerDegLat,
            lng + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(lat)))
        )

    private fun step(
        instruction: String,
        maneuver: String,
        distance: Double,
        lat: Double = 0.0,
        lng: Double = 0.0,
        transitType: String = "",
        transitLine: String = "",
        boardStop: String = "",
        alightStop: String = "",
        stopCount: Int = 0
    ) = NavigationStep(
        instruction, maneuver, distance, 0.0, lat, lng,
        transitType = transitType, transitLine = transitLine,
        boardStop = boardStop, alightStop = alightStop, stopCount = stopCount
    )

    /** 북 300m → 동 300m(우회전) → 북 300m(좌회전) 3구간 900m 차량 경로. */
    private fun drivingRoute(total: Double = 900.0): RouteResult {
        val p0 = offset(routeStartLat, routeStartLng, 0.0, 0.0)
        val p1 = offset(routeStartLat, routeStartLng, 300.0, 0.0)
        val p2 = offset(routeStartLat, routeStartLng, 300.0, 300.0)
        val p3 = offset(routeStartLat, routeStartLng, 600.0, 300.0)
        return RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                step("출발 — 시청 앞", "depart", 300.0, p0.latitude, p0.longitude),
                step("우회전 — 하나은행", "right", 300.0, p1.latitude, p1.longitude),
                step("좌회전 — 남동구청", "left", 300.0, p2.latitude, p2.longitude),
                step("목적지 도착", "arrive", 0.0, p3.latitude, p3.longitude)
            ),
            totalDistance = total,
            totalDuration = 180.0,
            mode = TravelMode.DRIVING.key
        )
    }

    @Test
    fun `목적지 경로로 차량 가상 주행을 만든다`() {
        val demo = NavigationDemoPlayer.fromRoute(
            drivingRoute(), TravelMode.DRIVING,
            routeStartLat, routeStartLng, "인천시청"
        )
        assertTrue(demo.isRouteBased)
        assertEquals(TravelMode.DRIVING, demo.mode)
        // 스텝 3개(우회전·좌회전·도착) + 도착 구간
        assertEquals(4, demo.segments.size)
        // 실제 안내 방향을 그대로 따른다
        assertEquals("right", demo.segments[0].maneuver)
        assertEquals("left", demo.segments[1].maneuver)
        assertTrue(demo.segments[0].instruction.contains("우회전"))
        assertTrue(demo.segments[0].instruction.contains("하나은행"))
        // 25~35초 압축 타임라인 + 도착 4초
        assertEquals(NavigationDemoPlayer.ARRIVAL_HOLD_MS, demo.finishMs - demo.arriveMs)
        assertTrue("전체 ${demo.finishMs}ms", demo.finishMs in 25_000..35_000)
        // 구간이 빈틈없이 이어지고 첫 구간은 시작 음성
        for (i in demo.segments.indices) {
            assertTrue(demo.segments[i].endMs > demo.segments[i].startMs)
            if (i > 0) assertEquals(demo.segments[i - 1].endMs, demo.segments[i].startMs)
        }
        assertTrue("시작 음성", demo.segments.first().voice!!.startsWith(GuidanceVoice.START_TEXT))
        assertEquals(GuidanceVoice.ARRIVAL_TEXT, demo.segments.first { it.arrived }.voice)
        // 회전까지 남은 거리는 구간 안에서 줄어 0이 된다
        assertEquals(300.0, demo.segments[0].distStartM, 0.001)
        assertEquals(0.0, demo.segments[0].distEndM, 0.001)
        assertTrue(demo.frameAt(1_000).distToNextStep < 300.0)
    }

    @Test
    fun `목적지 경로 재생은 웨이포인트를 따라 이동한다`() {
        val demo = NavigationDemoPlayer.fromRoute(
            drivingRoute(), TravelMode.DRIVING, routeStartLat, routeStartLng, "인천시청"
        )
        val points = demo.routeResult().waypoints
        val start = demo.positionAt(0)
        assertEquals(points.first().latitude, start.latitude, 1e-9)
        assertEquals(points.first().longitude, start.longitude, 1e-9)
        // 도착 시각에는 경로 끝(목적지)에 서 있어야 한다
        val arrived = demo.positionAt(demo.arriveMs)
        assertEquals(points.last().latitude, arrived.latitude, 1e-9)
        assertEquals(points.last().longitude, arrived.longitude, 1e-9)
        // 중간 위치는 경로선 위(가장 가까운 선분에서 10m 이내)에 있다
        val mid = demo.positionAt(demo.arriveMs / 2)
        var near = Double.MAX_VALUE
        for (i in 0 until points.size - 1) {
            val ax = (points[i].longitude - mid.longitude) * mPerDegLat * kotlin.math.cos(Math.toRadians(mid.latitude))
            val ay = (points[i].latitude - mid.latitude) * mPerDegLat
            val bx = (points[i + 1].longitude - mid.longitude) * mPerDegLat * kotlin.math.cos(Math.toRadians(mid.latitude))
            val by = (points[i + 1].latitude - mid.latitude) * mPerDegLat
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            near = minOf(near, kotlin.math.hypot(ax + dx * t, ay + dy * t))
        }
        assertTrue("경로선에서 $near m", near < 10.0)
        // 처음에는 북쪽으로 출발한다
        assertEquals(0f, demo.headingAt(0), 5f)
        // 꺾은 뒤에는 동쪽(90°)으로 돈다
        assertTrue(demo.headingAt(demo.arriveMs / 2) > 45f)
    }

    @Test
    fun `목적지 경로에 실제 카메라와 어린이보호구역을 싣는다`() {
        val hazards = listOf(
            RouteHazard(RouteHazard.KIND_CAMERA, 300.0, limitKmh = 50),
            RouteHazard(RouteHazard.KIND_SCHOOL_ZONE, 500.0, "테스트초등학교", 30, 100)
        )
        val demo = NavigationDemoPlayer.fromRoute(
            drivingRoute(), TravelMode.DRIVING, routeStartLat, routeStartLng, "인천시청", hazards
        )
        // 카메라가 있는 구간: 제한 50km/h, 전방 카메라 거리 1~500m, 제한속도+8 과속 체험
        val first = demo.segments[0]
        assertEquals(50, first.speedLimitKmh)
        assertEquals(58f, first.speedStartKmh, 0.001f)
        assertEquals(DemoChime.OVERSPEED_WARNING, first.chime)
        val early = demo.frameAt(1_000)
        assertTrue("카메라 ${early.cameraDistM}m", early.cameraDistM in 1..500)
        assertEquals(50, early.cameraLimitKmh)
        assertTrue(early.overSpeed(3))
        // 보호구역 안 구간: 30km/h · 구역 이름
        val inZone = demo.segments[1]
        assertTrue(inZone.inSchoolZone)
        assertEquals(30, inZone.speedLimitKmh)
        assertEquals("테스트초등학교", inZone.schoolZoneName)
    }

    @Test
    fun `목적지 경로가 도보면 도보 속도와 미터 안내를 쓴다`() {
        val p0 = offset(routeStartLat, routeStartLng, 0.0, 0.0)
        val p1 = offset(routeStartLat, routeStartLng, 120.0, 0.0)
        val p2 = offset(routeStartLat, routeStartLng, 120.0, 80.0)
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2),
            steps = listOf(
                step("출발", "depart", 120.0, p0.latitude, p0.longitude),
                step("우회전 — 스타벅스", "right", 80.0, p1.latitude, p1.longitude),
                step("목적지 도착", "arrive", 0.0, p2.latitude, p2.longitude)
            ),
            totalDistance = 200.0,
            totalDuration = 150.0,
            mode = TravelMode.WALKING.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.WALKING, routeStartLat, routeStartLng, "스타벅스")
        assertTrue(demo.frameAt(2_000).speedKmh < 10f)
        assertEquals("right", demo.segments[0].maneuver)
        val voices = demo.segments.mapNotNull { it.voice }
        assertTrue("도보 안내 문구", voices.any { it.contains("우회전") })
        assertTrue(voices.any { it.contains("목적지") })
        assertTrue(demo.segments.last().arrived)
    }

    @Test
    fun `목적지 경로가 대중교통이면 실제 노선과 정거장으로 안내한다`() {
        val p0 = offset(routeStartLat, routeStartLng, 0.0, 0.0)
        val p1 = offset(routeStartLat, routeStartLng, 0.0, 200.0)
        val p2 = offset(routeStartLat, routeStartLng, 0.0, 2200.0)
        val p3 = offset(routeStartLat, routeStartLng, 0.0, 2300.0)
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                step("시청앞 정류장까지 도보", "straight", 200.0, p0.latitude, p0.longitude),
                step("72번 버스 승차", "depart", 0.0, p1.latitude, p1.longitude,
                    transitType = "bus", transitLine = "72", boardStop = "시청앞",
                    alightStop = "남동구청", stopCount = 5),
                step("72번 버스 이동", "straight", 2000.0, p1.latitude, p1.longitude,
                    transitType = "bus", transitLine = "72", boardStop = "시청앞",
                    alightStop = "남동구청", stopCount = 5),
                step("남동구청 하차 후 도보", "straight", 100.0, p2.latitude, p2.longitude),
                step("목적지 도착", "arrive", 0.0, p3.latitude, p3.longitude)
            ),
            totalDistance = 2300.0,
            totalDuration = 900.0,
            mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, routeStartLat, routeStartLng, "남동구청")
        // v0.75 (DEMO-REALSPEED-01): 도보·대중교통 모의주행은 현실 속도 모드(30초 압축 아님)
        assertTrue("현실 시간 모드", demo.isRealTime)
        // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 승차 구간은 정류장 단위로 시원하게 진행 — 예전 1× 대기(수십 분)보다 짧다
        assertTrue("전체 ${demo.finishMs}ms", demo.finishMs in 5_000..60_000)
        val infos = demo.segments.map { it.transitStopInfo }.filter { it.isNotBlank() }
        assertTrue("노선 표기 $infos", infos.any { it.contains("72번 버스") })
        assertTrue("하차할 정류장 $infos", infos.any { it.contains("하차할") })
        assertTrue("하차 정류장 $infos", infos.any { it.contains("남동구청") })
        val voices = demo.segments.mapNotNull { it.voice }
        assertTrue("승차 음성 $voices", voices.any { it.contains("탑승하세요") })
        assertEquals(GuidanceVoice.ARRIVAL_TEXT, demo.segments.last().voice)
        // 승차 중에는 다음 정류장까지 거리 개념이 없다
        val riding = demo.segments.first { it.transitStopInfo.contains("이동 중") }
        assertEquals(0.0, riding.distStartM, 0.001)
    }

    @Test
    fun `목적지 대중교통 경로도 정류장마다 전과 후를 안내한다`() {
        val p0 = offset(routeStartLat, routeStartLng, 0.0, 0.0)
        val p1 = offset(routeStartLat, routeStartLng, 0.0, 200.0)
        val p2 = offset(routeStartLat, routeStartLng, 0.0, 2200.0)
        val p3 = offset(routeStartLat, routeStartLng, 0.0, 2300.0)
        val stopNames = listOf("시청앞", "남동구청", "만수동", "인천대공원입구", "송내역", "구월사거리")
        val stops = stopNames.mapIndexed { i, name ->
            TransitStop(name, p1.latitude, p1.longitude + i * 0.004, i)
        }
        val ride = NavigationStep(
            "72번 버스 승차", "depart", 2000.0, 0.0, p1.latitude, p1.longitude,
            transitType = "bus", transitLine = "72", boardStop = "시청앞",
            alightStop = "구월사거리", stopCount = 5, transitStops = stops
        )
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                step("시청앞 정류장까지 도보", "straight", 200.0, p0.latitude, p0.longitude),
                ride,
                step("구월사거리 하차 후 도보", "straight", 100.0, p2.latitude, p2.longitude),
                step("목적지 도착", "arrive", 0.0, p3.latitude, p3.longitude)
            ),
            totalDistance = 2300.0,
            totalDuration = 900.0,
            mode = TravelMode.TRANSIT.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.TRANSIT, routeStartLat, routeStartLng, "구월사거리")
        val voices = demo.segments.mapNotNull { it.voice }
        val stopVoices = voices.filter { it.contains("정류장") && (it.contains("남았습니다") || it.contains("하차하세요")) }
        assertEquals("정류장 전·후 문장 $stopVoices", 9, stopVoices.size)
        assertTrue("승차 안내", voices.any { it.contains("탑승하세요") })
        assertTrue("첫 접근 $voices", voices.any { it.contains("곧 남동구청 정류장 지납니다. 하차할 구월사거리 정류장까지 5정류장 남았습니다.") })
        assertTrue("통과 $voices", voices.any { it.contains("현재 송내역 정류장, 1정류장 남았습니다. 다음 구월사거리 정류장에서 내리세요.") })
        // v0.98 (#2): 하차 후 후속 안내는 실주행과 같은 공용 헬퍼 문구(이 스텝은 WALK 태그가 없어 '잠시 후 목적지입니다.')
        assertTrue("하차 + 하차 후 안내 $voices", voices.any { it == "이번 정류장 구월사거리에서 하차하세요. 잠시 후 목적지입니다." })
        // 표시줄·정거장 수도 실제 노선을 따른다
        val infos = demo.segments.map { it.transitStopInfo }.filter { it.isNotBlank() }
        assertTrue("노선 표기 $infos", infos.any { it.contains("72번 버스") })
        assertTrue("남은 정류장 $infos", infos.any { it.contains("하차할 구월사거리 정류장까지 5정거장 남음") })
        assertTrue("정류장 이름 $infos", infos.any { it.contains("남동구청") })
        // 같은 문장이 두 번 나가지 않는다
        assertEquals("중복 발화 없음", voices.size, voices.toSet().size)
        // v0.75 (DEMO-REALSPEED-01): 대중교통은 1× 현실 속도 타임라인
        assertTrue("현실 시간 모드", demo.isRealTime)
        // v0.81 (TRANSIT-DEMO-2X-FASTER-01): 승차 구간 8× 배속 — 전체 길이도 v0.80(>35초)보다 짧아졌다(약 32초)
        assertTrue("전체 ${demo.finishMs}ms", demo.finishMs in 20_000..35_000)
    }

    @Test
    fun `스텝이 많은 긴 경로도 24구간 이하로 압축한다`() {
        val points = ArrayList<Waypoint>()
        val steps = ArrayList<NavigationStep>()
        var north = 0.0
        points.add(offset(routeStartLat, routeStartLng, 0.0, 0.0))
        for (i in 0 until 60) {
            north += 100.0
            val p = offset(routeStartLat, routeStartLng, north, (i % 2) * 100.0)
            points.add(p)
            steps.add(
                step(
                    if (i % 2 == 0) "우회전 — $i" else "좌회전 — $i",
                    if (i % 2 == 0) "right" else "left",
                    100.0, p.latitude, p.longitude
                )
            )
        }
        steps.add(step("목적지 도착", "arrive", 0.0, points.last().latitude, points.last().longitude))
        val route = RouteResult(points, steps, 6_000.0, 600.0, TravelMode.DRIVING.key)
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.DRIVING, routeStartLat, routeStartLng, "먼 곳")
        assertTrue("구간 ${demo.segments.size}", demo.segments.size <= NavigationDemoPlayer.ROUTE_MAX_SEGMENTS + 1)
        assertTrue(demo.finishMs in 25_000..35_000)
        for (seg in demo.segments) {
            assertTrue("${seg.key} 구간 길이", seg.endMs - seg.startMs >= NavigationDemoPlayer.ROUTE_MIN_SEGMENT_MS)
        }
    }

    @Test
    fun `스텝이 비어 있는 경로도 도착까지 재생한다`() {
        val p0 = offset(routeStartLat, routeStartLng, 0.0, 0.0)
        val p1 = offset(routeStartLat, routeStartLng, 200.0, 0.0)
        val route = RouteResult(listOf(p0, p1), emptyList(), 200.0, 60.0, TravelMode.DRIVING.key)
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.DRIVING, routeStartLat, routeStartLng, "도착지")
        assertTrue(demo.segments.size >= 2)
        assertTrue(demo.segments.last().arrived)
        assertEquals(GuidanceVoice.ARRIVAL_TEXT, demo.segments.last().voice)
        assertTrue(demo.frameAt(demo.finishMs).finished)
        assertEquals(demo.segments.first().key, demo.frameAt(0).segmentKey)
    }
}
