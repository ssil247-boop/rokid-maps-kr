package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.7 **E2E 시뮬레이션** — 실주행에서 겪은 3묶음(제한속도 · 차선 · 반복 안내)을 한 주행 시나리오로 이어서 검증한다.
 *
 * -제한속도: OSM 후보(선분 거리) → 위치 이동 후 현재 위치 재계산 → SpeedLimitResolver → 알림 파서 km/h → 연동 오버레이
 * -차선: laneTurnsAt 소스 계약(지금 안내 중인 회전 기준) + 턴 차선 역방향 반전 + 미확인 차선 수 단순 힌트
 * -반복 안내: 600m 예고 래치 + 저속에서도 30m 가드 + 재탐색 스텝 음성 이관 + 주의구간 방위 흔들림
 */
class V57E2ESimulationTest {

    private val wayJson = """
        {"elements":[{
          "type":"way",
          "tags":{"highway":"primary","maxspeed":"50"},
          "geometry":[{"lat":37.5000,"lon":126.7000},{"lat":37.5000,"lon":126.7050}]
        }]}
    """.trimIndent()

    @Test
    fun `주행 시나리오 — 제한속도가 현재 도로 기준으로 바뀌고 알림 50km-h 를 읽는다`() {
        val resolver = SpeedLimitResolver()
        val client = OverpassSpeedLimitClient()
        val midLat = 37.5000
        val midLng = 126.7025
        val candidates = client.parseOverpassCandidates(wayJson, midLat, midLng)

        // 1) 도로 위(노드 중간) → OSM 50
        val osmOnRoad = chooseBestWay(candidates, headingDeg = 90.0, lat = midLat, lng = midLng)?.speedKmh ?: -1
        assertEquals(50, osmOnRoad)
        val onRoad = resolver.resolve(SpeedLimitInputs(osmLimitKmh = osmOnRoad, tmapRoadCategory = 5))
        assertEquals(50, onRoad.limitKmh)
        assertEquals(SpeedLimitSource.OSM, onRoad.source)

        // 2) 옆길로 55m 벗어남 → 옛 캐시를 쓰지 않고 OSM 없음 → 도로 등급 표준값(주요도로 50)으로 폴백
        val offLat = midLat + 55.0 / 110_540.0
        val osmOff = chooseBestWay(candidates, headingDeg = 90.0, lat = offLat, lng = midLng)?.speedKmh ?: -1
        assertEquals(-1, osmOff)
        val fallback = resolver.resolve(SpeedLimitInputs(osmLimitKmh = osmOff, tmapLimitKmh = -1, tmapRoadCategory = 9))
        assertEquals(30, fallback.limitKmh)
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, fallback.source)

        // 3) 순정 알림 "단속 250m (50km/h)" → 50을 읽어 연동 HUD 제한속도 1순위
        val parsed = ExternalNavNotificationParser.parse("com.nhn.android.nmap", "네이버지도", "단속 250m (50km/h)")
        assertNotNull(parsed)
        assertEquals(50, parsed!!.speedLimitKmh)
        val overlay = MirrorNavPolicy.overlay(
            noti = parsed.copy(maneuver = "right", distanceM = 250, roadName = "만수사거리"),
            db = MirrorNavPolicy.DbFallback(speedLimitKmh = 70),
            laneHintEnabled = true,
            speedMps = 56f / 3.6f
        )
        assertEquals(50, overlay.speedLimitKmh)
        assertTrue(overlay.overSpeed)
        assertEquals("단속 250m (50km/h)", overlay.mirrorChipText)
        assertEquals("우회전 → 우측 차선", overlay.mirrorLaneHint)
        assertEquals("", overlay.mirrorLaneCodes)
        assertEquals("우회전 → 우측 차선", overlay.mirrorBoxLaneHint)

        // 4) 프로토콜 왕복 — 안경이 받는 상태
        val msg = StateMessage(
            latitude = midLat, longitude = midLng, bearing = 90f, speed = 56f / 3.6f, accuracy = 5f,
            speedLimitKmh = overlay.speedLimitKmh, distToNextStep = 250.0, overSpeed = overlay.overSpeed,
            stateManeuver = overlay.maneuver, roadName = overlay.roadName,
            mirrorMode = true, mirrorSource = overlay.mirrorSource,
            mirrorLaneHint = overlay.mirrorLaneHint, mirrorLaneCodes = overlay.mirrorLaneCodes,
            mirrorChipText = overlay.mirrorChipText, mirrorChipKind = overlay.mirrorChipKind,
            mirrorBoxKind = overlay.mirrorBoxKind, mirrorBoxLaneHint = overlay.mirrorBoxLaneHint,
            mirrorBoxLaneCodes = overlay.mirrorBoxLaneCodes, mirrorBoxDistM = overlay.mirrorBoxDistM
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals(50, decoded.speedLimitKmh)
        assertTrue(decoded.overSpeed)
        assertEquals("우회전 → 우측 차선", decoded.mirrorLaneHint)
        assertEquals("", decoded.mirrorLaneCodes)
    }

    @Test
    fun `주행 시나리오 — 차선 반전과 반복 안내 가드가 함께 동작한다`() {
        // 1) 역방향 도로의 turn:lanes → 좌우 반전
        val lanes = TurnLandmarkClient.parseTurnLanes("left|through|right")
        assertEquals(3, lanes.size)
        val info = TurnPointInfo("", lanes, wayBearingDeg = 90.0)
        val reversed = info.lanesForHeading(270.0)
        assertEquals(listOf("right"), reversed[0].directions)
        assertEquals(listOf("left"), reversed[2].directions)
        // 반전 후 우회전 가능 차선은 첫 칸(R) 하나 — 뒤집힌 순서 그대로 요약 라벨이 계산된다
        val cells = com.rokid.hud.shared.guide.LaneGuidePolicy.laneCells(
            "right", reversed.map { it.copy(valid = true) }
        )
        assertEquals("왼쪽 1개 차로", com.rokid.hud.shared.guide.LaneGuidePolicy.laneSummaryLabel(cells))

        // 2) 600m 카메라 예고 — 20초가 지나도 같은 카메라는 1회
        val advance = SpeedCameraAdvanceTracker()
        assertTrue(advance.shouldAnnounce("cam-1", 600.0, 0L))
        assertFalse(advance.shouldAnnounce("cam-1", 560.0, 20_000L))
        assertFalse(advance.shouldAnnounce("cam-1", 420.0, 45_000L))

        // 3) 서행(15km/h) 중 같은 안내를 20m마다 반복해도 30m 전까지 차단
        val guard = StationaryRepeatGuard()
        assertTrue(guard.shouldAnnounce("step:약 300미터 앞 우회전입니다.", 4.2f, 37.5000, 126.7000, 1_000L))
        assertFalse(guard.shouldAnnounce("step:약 200미터 앞 우회전입니다.", 4.2f, 37.50018, 126.7000, 2_000L))
        assertTrue(guard.shouldAnnounce("step:약 200미터 앞 우회전입니다.", 4.2f, 37.50030, 126.7000, 3_000L))

        // 4) 재탐색 — 같은 (instruction, maneuver) 스텝이면 이미 읽은 단계를 이관
        val steps = listOf(
            NavigationStep("좌회전 — 만수사거리", "left", 200.0, 20.0, 37.501, 126.7000),
            NavigationStep("우회전 — 만수로", "right", 300.0, 30.0, 37.502, 126.7000)
        )
        val tracker = StepVoiceTracker()
        assertNotNull(tracker.announce(0, "좌회전 — 만수사거리", "left", 280.0))
        val carry = tracker.spokenKeys()
        tracker.reset()
        val idx = StepVoiceCarry.findSameStep(steps, "좌회전 — 만수사거리", "left")
        assertEquals(0, idx)
        tracker.markSpoken(idx, *carry.toTypedArray())
        assertEquals(null, tracker.announce(idx, "좌회전 — 만수사거리", "left", 280.0))

        // 5) 주의구간 — 방위가 흔들려도 700m 안이면 다시 안내하지 않는다
        val caution = CautionZonePolicy.Tracker()
        val zone = CautionZone("curve-1", CautionKind.SHARP_CURVE, 37.5000, 126.7040, "급커브")
        assertEquals(1, caution.onLocation(37.5000, 126.7000, 90f, listOf(zone)).size)
        assertTrue(caution.onLocation(37.5000, 126.7000, 300f, listOf(zone)).isEmpty())
        assertTrue(caution.onLocation(37.5000, 126.7000, 90f, listOf(zone)).isEmpty())
    }
}
