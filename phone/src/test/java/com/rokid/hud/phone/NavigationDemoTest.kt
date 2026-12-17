package com.rokid.hud.phone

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
 *  - 세 모드 모두 `길안내를 시작합니다.` 로 시작하고 `목적지에 도착하였습니다.` 뒤 **4초**에 끝난다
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
            assertEquals("$mode 시작 음성", GuidanceVoice.START_TEXT, demo.segments.first().voice)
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
    fun `차량은 우회전 사백오십 삼백 백이십 사십미터로 접근한다`() {
        val demo = player(TravelMode.DRIVING)
        // 3초: 450m 부근에서 "약 500미터 앞 … 우회전입니다."
        val t3 = demo.frameAt(3_000)
        assertEquals("right", t3.maneuver)
        assertTrue("3초 거리 ${t3.distToNextStep}", t3.distToNextStep in 440.0..455.0)
        assertTrue(t3.instruction.contains("우회전"))
        assertTrue(demo.segments.first { it.key == "turn_500" }.voice!!.contains("약 500미터 앞"))
        // 6초: 300m, 8.5초: 120m, 11초: 40m
        assertTrue(demo.frameAt(6_000).distToNextStep in 295.0..305.0)
        assertTrue(demo.frameAt(8_500).distToNextStep in 118.0..125.0)
        assertTrue(demo.frameAt(11_000).distToNextStep in 38.0..45.0)
        // 구간별 음성 문구 — 500 / 300 / 100 / 잠시 후
        val voices = demo.segments.mapNotNull { it.voice }
        assertTrue(voices.any { it.contains("약 500미터 앞") })
        assertTrue(voices.any { it.contains("300미터 앞") })
        assertTrue(voices.any { it.contains("100미터 앞") })
        assertTrue(voices.any { it.contains("잠시 후") })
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
    fun `대중교통은 정류장 도보 승차 카운트다운 하차 도보 순서로 진행된다`() {
        val demo = player(TravelMode.TRANSIT)
        val keys = demo.segments.map { it.key }
        assertEquals(
            listOf(
                "walk_to_stop", "walk_stop_near", "board",
                "ride_4", "ride_3", "ride_2", "ride_1",
                "walk_after_ride", "arrive"
            ),
            keys
        )
        // 정류장까지 도보 — 거리가 줄어든다
        assertTrue(demo.frameAt(0).distToNextStep > demo.frameAt(3_500).distToNextStep)
        // 승차 안내
        val board = demo.frameAt(7_500)
        assertTrue(board.instruction.contains("승차"))
        assertTrue(board.transitStopInfo.contains("5정거장"))
        assertEquals(5, demo.transitStopCountAt(7_500))
        // 하차까지 4 → 1 정거장 카운트다운
        assertEquals(4, demo.transitStopCountAt(10_000))
        assertEquals(3, demo.transitStopCountAt(12_000))
        assertEquals(2, demo.transitStopCountAt(14_000))
        assertEquals(1, demo.transitStopCountAt(16_000))
        assertTrue(demo.segments.first { it.key == "ride_1" }.voice!!.contains("내리세요"))
        // 하차 후 도보 → 도착
        val afterRide = demo.frameAt(18_000)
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
    fun `대중교통은 승차 중에는 안내 거리를 쓰지 않는다`() {
        val demo = player(TravelMode.TRANSIT)
        // 버스 이동 중(9~17초)에는 다음 정류장까지 거리 개념이 없다 — 정거장 수로만 안내
        val riding = demo.frameAt(12_000)
        assertEquals(0.0, riding.distToNextStep, 0.001)
        assertTrue(riding.transitStopInfo.contains("정거장"))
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
}
