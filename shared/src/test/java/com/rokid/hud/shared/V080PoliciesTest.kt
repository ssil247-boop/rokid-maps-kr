package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ArrivalNoReroutePolicy
import com.rokid.hud.shared.guide.CameraKindPolicy
import com.rokid.hud.shared.guide.DemoTimingPolicy
import com.rokid.hud.shared.guide.GpsPrecisionPolicy
import com.rokid.hud.shared.guide.MapCenterPolicy
import com.rokid.hud.shared.guide.PublicMapDataRegistry
import com.rokid.hud.shared.guide.RoadStructureIconPolicy
import com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.80 shared 정책 회귀 테스트 —
 *  TRANSIT-DEMO-RIDE-FLOW-01 · TRIPLE-MAP-POS-TOGGLE-01(프로토콜) · SIGNAL-SPEED-CAM-ICON-01(cameraKind) ·
 *  GPS-MAP-PRECISION-01 · MAP-CENTER-ON-CAR-01 · ROAD-STRUCTURE-ICONS-01 · VOICE-GUIDANCE-SILENT-FIX-01 ·
 *  ARRIVAL-NO-REROUTE-EXIT-01 · MAP-DATA-PRECISION-01.
 */
class V080PoliciesTest {

    // ── 1. TRANSIT-DEMO-RIDE-FLOW-01 ─────────────────────────────────────────

    @Test
    fun `V080_1 대중교통 승차 모의주행은 정류장 단위로 시원하게 진행한다`() {
        // v0.81 (TRANSIT-DEMO-2X-FASTER-01): 8× 배속 — 하위 구간 최소 0.6초 + 정차(버스 0.45초 / 지하철 0.35초)
        assertEquals(1_050L, DemoTimingPolicy.transitRideLegMs(0.0, "BUS", 1))
        assertEquals(2_250L + 450L, DemoTimingPolicy.transitRideLegMs(9_000.0, "BUS", 1))
        assertEquals(2_250L + 350L, DemoTimingPolicy.transitRideLegMs(9_000.0, "SUBWAY", 1))
        // 지하철은 36km/h 기준 8× 배속 → 600m 는 min 상한에 안 닿고 0.6초 이상
        val subway = DemoTimingPolicy.transitRideLegMs(600.0, "SUBWAY", 1)
        assertTrue("지하철 600m ${subway}ms", subway in 1_900L..3_000L)
        assertTrue(DemoTimingPolicy.isTransitRide("transit", true))
        assertFalse(DemoTimingPolicy.isTransitRide("transit", false))
        assertFalse(DemoTimingPolicy.isTransitRide("driving", true))
        // 승차 구간은 예전 1× 대기(2000m 버스 → 277초)보다 훨씬 짧다
        val fast = DemoTimingPolicy.transitRideLegMs(2000.0, "BUS", 1)
        assertTrue("버스 2000m 하위 구간 ${fast}ms", fast <= 5_400L)
        // 배속 옵션 2× 는 더 짧게
        assertTrue(DemoTimingPolicy.transitRideLegMs(2000.0, "BUS", 1, 2f) < fast)
    }

    // ── 2. TRIPLE-MAP-POS-TOGGLE-01 · SIGNAL-SPEED-CAM-ICON-01 프로토콜 ──────

    @Test
    fun `V080_2 StateMessage 의 mapOnRight 와 cameraKind 가 프로토콜로 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 90f, speed = 10f, accuracy = 5f,
            cameraKind = CameraKindPolicy.SIGNAL_ONLY, mapOnRight = true
        )
        val json = ProtocolCodec.encodeState(msg)
        assertTrue("mapR 이 실려야 한다", json.contains("\"mapR\":true"))
        assertTrue(json.contains("\"camK\":\"signal_only\""))
        val back = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertEquals("signal_only", back.cameraKind)
        assertTrue(back.mapOnRight)

        // 기본값이면 프로토콜에서 생략(구버전 호환)
        val def = ProtocolCodec.encodeState(StateMessage(37.5, 126.7, 0f, 0f, 5f))
        assertFalse(def.contains("mapR"))
        assertFalse(def.contains("camK"))
        val backDef = (ProtocolCodec.decode(def) as ParsedMessage.State).msg
        assertFalse(backDef.mapOnRight)
        assertEquals("", backDef.cameraKind)
    }

    // ── 3. SIGNAL-SPEED-CAM-ICON-01 · VOICE-SIGNAL-CAM-CRUD-01 ───────────────

    @Test
    fun `V080_3 카메라 종류는 단속구분 비트로 판정하고 종류별 이름·그림을 고른다`() {
        assertEquals(CameraKindPolicy.SPEED, CameraKindPolicy.of(CameraKindPolicy.TYPE_SPEED))
        assertEquals(CameraKindPolicy.SIGNAL_ONLY, CameraKindPolicy.of(CameraKindPolicy.TYPE_SIGNAL))
        assertEquals(CameraKindPolicy.SIGNAL_SPEED, CameraKindPolicy.of(CameraKindPolicy.TYPE_SPEED or CameraKindPolicy.TYPE_SIGNAL))
        assertEquals(CameraKindPolicy.SECTION, CameraKindPolicy.of(CameraKindPolicy.TYPE_SECTION))
        assertEquals(CameraKindPolicy.MOBILE, CameraKindPolicy.of(CameraKindPolicy.TYPE_SPEED, mobile = true))
        assertEquals(CameraKindPolicy.SPEED, CameraKindPolicy.of(0))

        assertTrue(CameraKindPolicy.hasSignalEnforcement("signal_only"))
        assertTrue(CameraKindPolicy.hasSignalEnforcement("signal_speed"))
        assertFalse(CameraKindPolicy.hasSignalEnforcement("speed"))
        assertTrue(CameraKindPolicy.hasSpeedEnforcement("signal_speed"))
        assertFalse(CameraKindPolicy.hasSpeedEnforcement("signal_only"))

        assertEquals("과속 단속카메라", CameraKindPolicy.label("speed"))
        assertEquals("신호위반 단속카메라", CameraKindPolicy.label("signal_only"))
        assertEquals("신호·과속 동시단속카메라", CameraKindPolicy.label("signal_speed"))
        assertEquals("신호위반카메라", CameraKindPolicy.badgeLabel("signal_only"))
        assertEquals("신호과속카메라", CameraKindPolicy.badgeLabel("signal_speed"))
        assertEquals("signal_cam", CameraKindPolicy.iconKind("signal_only"))
        assertEquals("signal_cam", CameraKindPolicy.iconKind("signal_speed"))
        assertEquals("speed_cam", CameraKindPolicy.iconKind("speed"))
        assertEquals("speed_cam", CameraKindPolicy.iconKind(""))

        // 음성제보 종류 → 피드백 기록 종류
        assertEquals("signal_speed", CameraKindPolicy.feedbackKind("signal_speed"))
        assertEquals("signal_only", CameraKindPolicy.feedbackKind("signal_only"))
        assertEquals("fixed", CameraKindPolicy.feedbackKind("speed"))
        assertEquals("signal_speed", CameraKindPolicy.fromVoiceKind("signal_speed"))
        assertEquals("signal_only", CameraKindPolicy.fromVoiceKind("signal_only"))
        assertEquals("", CameraKindPolicy.fromVoiceKind("nope"))
    }

    // ── 4. GPS-MAP-PRECISION-01 ──────────────────────────────────────────────

    @Test
    fun `V080_4 교차로 직전 정차 32_4m 는 바로 앞으로 보정하고 정확도로 거리를 앞당긴다`() {
        // 실주행 제보: distToNextM=32.4, speed=0, 정확도 10m → "30m 앞" 대신 "바로 앞"
        assertEquals("바로 앞", GpsPrecisionPolicy.approachLabel(32.4, 0f, 10f))
        assertEquals("바로 앞", GpsPrecisionPolicy.hudDistanceText(32.4, 0f, 10f))
        assertEquals(2, GpsPrecisionPolicy.approachLevel(32.4, 0f, 10f))
        // 주행 중(50km/h)에서는 숫자 거리 그대로
        assertEquals("120m", GpsPrecisionPolicy.hudDistanceText(120.0, 50f, 8f))
        assertEquals("", GpsPrecisionPolicy.approachLabel(120.0, 50f, 8f))
        // 정차 보정: 정확도 절반(최대 12m) 만큼 앞당긴다
        assertEquals(27.4, GpsPrecisionPolicy.correctedDistToTurnM(32.4, 0f, 10f), 0.001)
        assertEquals(5.0, GpsPrecisionPolicy.stationaryDriftM(10f), 0.001)
        assertEquals(12.0, GpsPrecisionPolicy.stationaryDriftM(100f), 0.001)
        // 저속은 절반만, 주행 중엔 보정 없음
        assertEquals(29.9, GpsPrecisionPolicy.correctedDistToTurnM(32.4, 15f, 10f), 0.001)
        assertEquals(32.4, GpsPrecisionPolicy.correctedDistToTurnM(32.4, 60f, 10f), 0.001)
        // 정확도 가중치 · 갱신 주기
        assertEquals(1.0f, GpsPrecisionPolicy.accuracyWeight(5f), 0.001f)
        assertEquals(0.4f, GpsPrecisionPolicy.accuracyWeight(30f), 0.001f)
        assertEquals(0.7f, GpsPrecisionPolicy.accuracyWeight(17.5f), 0.001f)
        assertEquals(500L, GpsPrecisionPolicy.updateIntervalMs(false))
        assertEquals(600L, GpsPrecisionPolicy.updateIntervalMs(true))
        // 음성 문장 조각
        assertEquals("바로 앞", GpsPrecisionPolicy.speechDistancePhrase(32.4, 0f, 10f))
        assertEquals("500미터", GpsPrecisionPolicy.speechDistancePhrase(500.0, 60f, 5f))
        assertEquals("1.2km", GpsPrecisionPolicy.formatDistance(1234.0))
        assertTrue(GpsPrecisionPolicy.withinDrift(6.0, 10f))
        assertFalse(GpsPrecisionPolicy.withinDrift(20.0, 10f))
    }

    // ── 5. MAP-CENTER-ON-CAR-01 ──────────────────────────────────────────────

    @Test
    fun `V080_5 미니맵 카메라 중심은 내 차에 고정되고 차선 이동분만큼 지도가 반대로 움직인다`() {
        assertEquals(-6f, MapCenterPolicy.cameraShiftX(6f), 0.001f)
        assertEquals(0f, MapCenterPolicy.cameraShiftX(0f), 0.001f)
        assertEquals(-MapCenterPolicy.MAX_SHIFT_PX, MapCenterPolicy.cameraShiftX(40f), 0.001f)
        // 내 차 화살표는 항상 정중앙
        assertEquals(240f, MapCenterPolicy.carAnchorX(240f, 12f), 0.001f)
        assertTrue(MapCenterPolicy.isCenteredOnCar(240f, 240f))
        assertFalse(MapCenterPolicy.isCenteredOnCar(240f, 246f))
        assertEquals(6f, MapCenterPolicy.offCenterPx(246f, 240f), 0.001f)
    }

    // ── 6. ROAD-STRUCTURE-ICONS-01 ───────────────────────────────────────────

    @Test
    fun `V080_6 지하차도_다리_고속도로 구조물 그림 종류를 판정한다`() {
        assertEquals(RoadStructureIconPolicy.UNDERPASS, RoadStructureIconPolicy.kindOf(underpass = "side"))
        assertEquals(RoadStructureIconPolicy.UNDERPASS, RoadStructureIconPolicy.kindOf(instruction = "문학지하차도 진입"))
        assertEquals(RoadStructureIconPolicy.OVERPASS, RoadStructureIconPolicy.kindOf(structureKind = "overpass"))
        assertEquals(RoadStructureIconPolicy.TUNNEL, RoadStructureIconPolicy.kindOf(structureKind = "tunnel"))
        assertEquals(RoadStructureIconPolicy.BRIDGE, RoadStructureIconPolicy.kindOf(instruction = "서해대교 통과"))
        assertEquals(RoadStructureIconPolicy.BRIDGE, RoadStructureIconPolicy.kindOf(roadName = "인천대교"))
        assertEquals(RoadStructureIconPolicy.HIGHWAY, RoadStructureIconPolicy.kindOf(highwayEntry = "enter"))
        assertEquals(RoadStructureIconPolicy.HIGHWAY, RoadStructureIconPolicy.kindOf(instruction = "직진", roadClass = "highway"))
        assertEquals("", RoadStructureIconPolicy.kindOf(instruction = "직진 — 계산사거리"))

        assertTrue(RoadStructureIconPolicy.isBridgeName("가정대교"))
        assertTrue(RoadStructureIconPolicy.isBridgeName("교량 진입"))
        assertFalse(RoadStructureIconPolicy.isBridgeName("대교차로"))
        assertFalse(RoadStructureIconPolicy.isBridgeName(""))

        assertEquals("지하차도", RoadStructureIconPolicy.label("underpass"))
        assertEquals("다리", RoadStructureIconPolicy.label("bridge"))
        assertEquals("고속도로", RoadStructureIconPolicy.label("highway"))
        assertEquals("arch_underpass", RoadStructureIconPolicy.glyph("underpass"))
        assertEquals("bridge_cable", RoadStructureIconPolicy.glyph("bridge"))
        assertEquals("highway_shield", RoadStructureIconPolicy.glyph("highway"))
        assertEquals(180f, RoadStructureIconPolicy.ARCH_START_DEG, 0.01f)
        assertEquals(180f, RoadStructureIconPolicy.ARCH_SWEEP_DEG, 0.01f)
    }

    // ── 7. VOICE-GUIDANCE-SILENT-FIX-01 ──────────────────────────────────────

    @Test
    fun `V080_7 음성 무음 원인을 판정하고 볼륨 0 복구_TTS 재초기화_VoIP 래치 해제를 결정한다`() {
        assertEquals(VoiceGuidanceHealthPolicy.TTS_NOT_READY, VoiceGuidanceHealthPolicy.silentReason(false, false, 5, 15))
        assertEquals(VoiceGuidanceHealthPolicy.IN_CALL, VoiceGuidanceHealthPolicy.silentReason(true, true, 5, 15))
        assertEquals(VoiceGuidanceHealthPolicy.VOLUME_ZERO, VoiceGuidanceHealthPolicy.silentReason(true, false, 0, 15))
        assertEquals(VoiceGuidanceHealthPolicy.OK, VoiceGuidanceHealthPolicy.silentReason(true, false, 5, 15))

        assertTrue(VoiceGuidanceHealthPolicy.needsVolumeFix(0, 15))
        assertFalse(VoiceGuidanceHealthPolicy.needsVolumeFix(3, 15))
        assertEquals(6, VoiceGuidanceHealthPolicy.boostedVolume(0, 15))
        assertEquals(5, VoiceGuidanceHealthPolicy.boostedVolume(5, 15))
        assertEquals(1, VoiceGuidanceHealthPolicy.boostedVolume(0, 1))
        assertEquals(0, VoiceGuidanceHealthPolicy.boostedVolume(0, 0))

        assertTrue(VoiceGuidanceHealthPolicy.needsReinit(3, 60_000L))
        assertFalse(VoiceGuidanceHealthPolicy.needsReinit(3, 59_999L))
        assertFalse(VoiceGuidanceHealthPolicy.needsReinit(2, 500_000L))
        assertTrue(VoiceGuidanceHealthPolicy.speakingStuck(true, 1_000L, 1_000L + 25_000L))
        assertFalse(VoiceGuidanceHealthPolicy.speakingStuck(true, 1_000L, 1_000L + 24_999L))
        assertFalse(VoiceGuidanceHealthPolicy.speakingStuck(false, 1_000L, 999_999L))

        // 굳은 VoIP 래치: NORMAL 인데 래치만 남았거나, 자체 SCO 아닌 스테일 통화모드
        assertTrue(VoiceGuidanceHealthPolicy.shouldClearVoipLatch(true, VoiceGuidanceHealthPolicy.MODE_NORMAL, false, false))
        assertTrue(VoiceGuidanceHealthPolicy.shouldClearVoipLatch(true, VoiceGuidanceHealthPolicy.MODE_IN_COMMUNICATION, false, false))
        assertFalse(VoiceGuidanceHealthPolicy.shouldClearVoipLatch(true, VoiceGuidanceHealthPolicy.MODE_IN_COMMUNICATION, true, false))
        assertFalse(VoiceGuidanceHealthPolicy.shouldClearVoipLatch(true, VoiceGuidanceHealthPolicy.MODE_IN_COMMUNICATION, false, true))
        assertFalse(VoiceGuidanceHealthPolicy.shouldClearVoipLatch(true, VoiceGuidanceHealthPolicy.MODE_IN_CALL, false, false))
        assertFalse(VoiceGuidanceHealthPolicy.shouldClearVoipLatch(false, VoiceGuidanceHealthPolicy.MODE_NORMAL, false, false))

        val line = VoiceGuidanceHealthPolicy.summary("OK", 8, 15, true, false, false, 0, false)
        assertTrue(line.contains("voice=OK"))
        assertTrue(line.contains("vol=8/15"))
        assertTrue(line.contains("voipLatch=false"))
    }

    // ── 8. ARRIVAL-NO-REROUTE-EXIT-01 ────────────────────────────────────────

    @Test
    fun `V080_8 도착 확정 뒤에는 재탐색_경로 결과_콜백을 모두 막고 즉시 종료를 한 번만 실행한다`() {
        assertFalse(ArrivalNoReroutePolicy.allowReroute(arrivalLocked = true, isNavigating = true))
        assertFalse(ArrivalNoReroutePolicy.allowReroute(false, false))
        assertTrue(ArrivalNoReroutePolicy.allowReroute(false, true))
        assertFalse(ArrivalNoReroutePolicy.allowRouteResult(true, true))
        assertTrue(ArrivalNoReroutePolicy.allowRouteResult(false, true))

        assertTrue(ArrivalNoReroutePolicy.shouldIgnoreCallback(true, 3, -1))
        assertTrue(ArrivalNoReroutePolicy.shouldIgnoreCallback(false, 3, 3))
        assertFalse(ArrivalNoReroutePolicy.shouldIgnoreCallback(false, 3, 2))
        assertFalse(ArrivalNoReroutePolicy.shouldIgnoreCallback(false, 3, -1))

        assertTrue(ArrivalNoReroutePolicy.shouldRunImmediateExit(2, 3))
        assertFalse(ArrivalNoReroutePolicy.shouldRunImmediateExit(3, 3))
        assertTrue(ArrivalNoReroutePolicy.shouldCancelTimers(true))
        assertTrue(ArrivalNoReroutePolicy.shouldSkipLocationTick(true))
        assertFalse(ArrivalNoReroutePolicy.shouldSkipLocationTick(false))
    }

    // ── 9. MAP-DATA-PRECISION-01 ─────────────────────────────────────────────

    @Test
    fun `V080_9 공개 지도 데이터 출처는 모두 허용 라이선스이고 제한속도 신뢰 순위를 정한다`() {
        assertTrue(PublicMapDataRegistry.allLicensesAllowed())
        assertNotNull(PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_POLICE_CAMERA))
        assertNotNull(PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_OSM_OVERPASS))
        assertNull(PublicMapDataRegistry.byKey("unknown_source"))
        assertTrue(PublicMapDataRegistry.provenanceLine().contains("전국무인교통단속카메라표준데이터"))
        assertTrue(PublicMapDataRegistry.provenanceLine().contains("OpenStreetMap"))

        assertEquals(1, PublicMapDataRegistry.speedLimitRank("override"))
        assertEquals(2, PublicMapDataRegistry.speedLimitRank("camera"))
        assertEquals(3, PublicMapDataRegistry.speedLimitRank("tmap"))
        assertEquals(4, PublicMapDataRegistry.speedLimitRank("highway"))
        assertEquals(5, PublicMapDataRegistry.speedLimitRank("osm"))
        assertEquals(6, PublicMapDataRegistry.speedLimitRank("estimate"))
        assertTrue(PublicMapDataRegistry.overrides("camera", "osm"))
        assertTrue(PublicMapDataRegistry.overrides("override", "tmap"))
        assertFalse(PublicMapDataRegistry.overrides("osm", "camera"))
        assertFalse(PublicMapDataRegistry.isAllowedLicense("무단 크롤링"))
        assertTrue(PublicMapDataRegistry.isAllowedLicense("공공누리 1유형"))
    }
}
