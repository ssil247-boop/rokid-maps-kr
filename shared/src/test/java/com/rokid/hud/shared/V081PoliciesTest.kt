package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CameraPassClearPolicy
import com.rokid.hud.shared.guide.DemoTimingPolicy
import com.rokid.hud.shared.guide.MinimapCongestionStylePolicy
import com.rokid.hud.shared.guide.RemainingTimeDistPolicy
import com.rokid.hud.shared.guide.SpeedAlertCameraPolicy
import com.rokid.hud.shared.guide.SpeedAutoZoomPolicy
import com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.Tier
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import com.rokid.hud.shared.guide.TurnLookaheadPolicy
import com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.81 shared 정책 회귀 테스트 —
 *  MINIMAP-CONGESTION-LINE-CUT-01 · TRANSIT-DEMO-2X-FASTER-01 · MAP-SPEED-AUTO-ZOOM-01 ·
 *  TURN-ARROW-SPEED-ADAPTIVE-DIST-01 · REMAINING-TIME-DIST-SINGLE-LINE-01 · CAM-PASS-STOP-ALL-ALERT-01 ·
 *  TURN-ARROW-DIRECTION-LABEL-01 · LIMIT-VS-CAM-LIMIT-CHIME-FIX-01 · UNDERPASS-DIRECTION-GUARD-01.
 */
class V081PoliciesTest {

    // ── 1. MINIMAP-CONGESTION-LINE-CUT-01 ────────────────────────────────────

    @Test
    fun `V081_1 미니맵 혼잡 표시는 경로선을 검정으로 덮지 않고 밝은 헤일로와 점선으로 구분한다`() {
        // 어떤 단계에서도 검정(#001809) 덮어쓰기를 쓰지 않는다
        for (lv in 2..4) {
            assertFalse(MinimapCongestionStylePolicy.overwritesRouteWithDark(lv))
            assertTrue(MinimapCongestionStylePolicy.isCongested(lv))
        }
        assertFalse(MinimapCongestionStylePolicy.isCongested(1))
        assertFalse(MinimapCongestionStylePolicy.isCongested(0))
        // 헤일로 색은 #00FF66 계열
        assertEquals(0x00FF66, MinimapCongestionStylePolicy.haloRgb())

        val core = 3.6f
        // 바깥 윤곽선은 코어보다 굵고, 단계가 높을수록 더 밝다
        val outer2 = MinimapCongestionStylePolicy.outerHaloStroke(2, core)
        val outer3 = MinimapCongestionStylePolicy.outerHaloStroke(3, core)
        val outer4 = MinimapCongestionStylePolicy.outerHaloStroke(4, core)
        assertTrue(outer2 > core && outer3 > core && outer4 > core)
        assertTrue(MinimapCongestionStylePolicy.outerHaloAlpha(2) < MinimapCongestionStylePolicy.outerHaloAlpha(3))
        assertTrue(MinimapCongestionStylePolicy.outerHaloAlpha(3) < MinimapCongestionStylePolicy.outerHaloAlpha(4))
        // 지체·정체는 이중 윤곽선, 서행은 헤일로만
        assertFalse(MinimapCongestionStylePolicy.doubleOutline(2))
        assertTrue(MinimapCongestionStylePolicy.doubleOutline(3))
        assertTrue(MinimapCongestionStylePolicy.doubleOutline(4))
        assertTrue(MinimapCongestionStylePolicy.secondOutlineExtra(4) > MinimapCongestionStylePolicy.secondOutlineExtra(3))
        // 서행은 점선 없음, 지체·정체는 밝은 점선 헤일로 — 코어보다 가늘어 경로선을 지우지 않는다
        assertEquals(null, MinimapCongestionStylePolicy.dottedDashIntervals(2))
        assertTrue(MinimapCongestionStylePolicy.dottedDashIntervals(3)!!.isNotEmpty())
        assertTrue(MinimapCongestionStylePolicy.dottedDashIntervals(4)!!.isNotEmpty())
        assertTrue(MinimapCongestionStylePolicy.dottedHaloStroke(3, core) < core)
        assertTrue(MinimapCongestionStylePolicy.dottedHaloStroke(4, core) < core)
        assertTrue(MinimapCongestionStylePolicy.dottedHaloAlpha(3) in 120..255)
        assertTrue(MinimapCongestionStylePolicy.dottedHaloAlpha(4) in 120..255)
    }

    // ── 2. TRANSIT-DEMO-2X-FASTER-01 ─────────────────────────────────────────

    @Test
    fun `V081_2 대중교통 모의주행은 v0_80 보다 2배 빠른 8배속이다`() {
        assertEquals(8f, DemoTimingPolicy.TRANSIT_RIDE_DEMO_MULTIPLIER, 0.0001f)
        assertEquals(600L, DemoTimingPolicy.TRANSIT_RIDE_LEG_MIN_MS)
        assertEquals(2_250L, DemoTimingPolicy.TRANSIT_RIDE_LEG_MAX_MS)
        assertEquals(450L, DemoTimingPolicy.TRANSIT_STOP_DWELL_DEMO_BUS_MS)
        assertEquals(350L, DemoTimingPolicy.TRANSIT_STOP_DWELL_DEMO_SUBWAY_MS)
        // v0.80(4× · 4.5초 상한 + 0.9초 정차)과 비교해 절반 수준
        assertEquals(1_050L, DemoTimingPolicy.transitRideLegMs(0.0, "BUS", 1))
        assertEquals(2_700L, DemoTimingPolicy.transitRideLegMs(9_000.0, "BUS", 1))
        val v080Short = 1_200L + 900L
        val v081Short = DemoTimingPolicy.transitRideLegMs(0.0, "BUS", 1)
        assertTrue("$v081Short vs $v080Short", v081Short * 2 <= v080Short + 200L)
    }

    // ── 3. MAP-SPEED-AUTO-ZOOM-01 · TURN-ARROW-SPEED-ADAPTIVE-DIST-01 ────────

    @Test
    fun `V081_3 속도 3구간 - 저속 확대 · 중속 기준 · 고속 축소 와 화살표 탄력 거리 통일`() {
        assertEquals(Tier.LOW, SpeedAutoZoomPolicy.tierFor(20.0))
        assertEquals(Tier.MID, SpeedAutoZoomPolicy.tierFor(50.0))
        assertEquals(Tier.HIGH, SpeedAutoZoomPolicy.tierFor(90.0))
        // 정차는 저속(확대)
        assertEquals(Tier.LOW, SpeedAutoZoomPolicy.tierFor(0.0))
        assertTrue(SpeedAutoZoomPolicy.zoomFactor(Tier.LOW) > 1f)
        assertEquals(1f, SpeedAutoZoomPolicy.zoomFactor(Tier.MID), 0.0001f)
        assertTrue(SpeedAutoZoomPolicy.zoomFactor(Tier.HIGH) < 1f)
        // 화살표 선행 거리도 같은 3구간
        assertEquals(200.0, SpeedAutoZoomPolicy.turnLookaheadM(Tier.LOW), 0.001)
        assertEquals(500.0, SpeedAutoZoomPolicy.turnLookaheadM(Tier.MID), 0.001)
        assertEquals(800.0, SpeedAutoZoomPolicy.turnLookaheadM(Tier.HIGH), 0.001)
        assertEquals(SpeedAutoZoomPolicy.turnLookaheadM(Tier.LOW), TurnLookaheadPolicy.lookaheadM(20.0), 0.001)
        assertEquals(SpeedAutoZoomPolicy.turnLookaheadM(Tier.HIGH), TurnLookaheadPolicy.lookaheadM(95.0), 0.001)
        assertTrue(SpeedAutoZoomPolicy.phoneZoomDelta(Tier.LOW) > 0.0)
        assertTrue(SpeedAutoZoomPolicy.phoneZoomDelta(Tier.HIGH) < 0.0)
        assertEquals(0.0, SpeedAutoZoomPolicy.phoneZoomDelta(Tier.MID), 0.0001)
    }

    @Test
    fun `V081_4 속도 구간은 히스테리시스 ±5kmh 로 경계 왕복 깜빡임을 막는다`() {
        // 저속에서 올라갈 때: 44km/h 는 아직 저속, 45km/h 에서 중속
        assertEquals(Tier.LOW, SpeedAutoZoomPolicy.nextTier(44.0, Tier.LOW))
        assertEquals(Tier.MID, SpeedAutoZoomPolicy.nextTier(45.0, Tier.LOW))
        // 중속에서 내려갈 때: 36km/h 는 아직 중속, 34.9km/h 에서 저속
        assertEquals(Tier.MID, SpeedAutoZoomPolicy.nextTier(36.0, Tier.MID))
        assertEquals(Tier.LOW, SpeedAutoZoomPolicy.nextTier(34.9, Tier.MID))
        // 중속 → 고속: 84 는 중속, 85 에서 고속 / 고속 → 중속: 76 은 고속, 74.9 에서 중속
        assertEquals(Tier.MID, SpeedAutoZoomPolicy.nextTier(84.0, Tier.MID))
        assertEquals(Tier.HIGH, SpeedAutoZoomPolicy.nextTier(85.0, Tier.MID))
        assertEquals(Tier.HIGH, SpeedAutoZoomPolicy.nextTier(76.0, Tier.HIGH))
        assertEquals(Tier.MID, SpeedAutoZoomPolicy.nextTier(74.9, Tier.HIGH))
        // 첫 틱(prev null)은 즉시 구간 판정
        assertEquals(Tier.HIGH, SpeedAutoZoomPolicy.nextTier(100.0, null))
        // 속도를 모르면 직전 구간 유지
        assertEquals(Tier.HIGH, SpeedAutoZoomPolicy.nextTier(Double.NaN, Tier.HIGH))
        // 화살표 판정도 tier 를 넘기면 히스테리시스 구간값을 쓴다 (45km/h 로 중속 유지 → 500m)
        assertTrue(TurnLookaheadPolicy.aheadVisible(45.0, 480, "left", tier = Tier.MID))
        assertFalse(TurnLookaheadPolicy.aheadVisible(45.0, 480, "left", tier = Tier.LOW))
    }

    @Test
    fun `V081_5 속도 확대는 교차로 확대와 우선순위 결합한다 - 큰 쪽만 쓰고 곱하지 않는다`() {
        // 교차로 확대가 없으면 속도 배율 그대로
        assertEquals(SpeedAutoZoomPolicy.LOW_ZOOM_FACTOR, SpeedAutoZoomPolicy.combineWithJunction(1.22f, 0f), 0.001f)
        assertEquals(SpeedAutoZoomPolicy.HIGH_ZOOM_FACTOR, SpeedAutoZoomPolicy.combineWithJunction(0.86f, 0f), 0.001f)
        // 교차로 확대(최대 1.85)가 더 크면 교차로 쪽을 쓴다(곱하지 않는다)
        assertEquals(1.85f, SpeedAutoZoomPolicy.combineWithJunction(1.22f, 1f), 0.001f)
        assertEquals(1.85f, SpeedAutoZoomPolicy.combineWithJunction(0.86f, 1f), 0.001f)
        // 교차로 확대가 약하면(0) 속도 확대 유지
        assertEquals(1.22f, SpeedAutoZoomPolicy.combineWithJunction(1.22f, 0.05f), 0.001f)
    }

    // ── 4. REMAINING-TIME-DIST-SINGLE-LINE-01 ────────────────────────────────

    @Test
    fun `V081_6 남은 시간과 거리는 한 줄로 합친다 - 18분 · 3_2km`() {
        assertEquals("18분 · 3.2km", RemainingTimeDistPolicy.singleLine(18, 3210))
        assertEquals("1시간 23분 · 45.2km", RemainingTimeDistPolicy.singleLine(83, 45200))
        assertEquals("2시간 · 101.0km", RemainingTimeDistPolicy.singleLine(120, 101000))
        assertEquals("850m", RemainingTimeDistPolicy.singleLine(-1, 850))
        assertEquals("18분", RemainingTimeDistPolicy.singleLine(18, -1))
        assertEquals("", RemainingTimeDistPolicy.singleLine(-1, -1))
        assertEquals("0분 · 0m", RemainingTimeDistPolicy.singleLine(0, 0))
        assertEquals("18분", RemainingTimeDistPolicy.durationLabel(18))
        assertEquals("3.2km", RemainingTimeDistPolicy.distanceLabel(3210))
    }

    // ── 5. TURN-ARROW-DIRECTION-LABEL-01 ─────────────────────────────────────

    @Test
    fun `V081_7 방향 화살표 방면 글자는 안내문-교차로-랜드마크-도로명-목적지 순으로 폴백한다`() {
        // 안내문의 `방면`
        // v0.96 (#4): 도로명은 접미 없이 최후 폴백(`봉오대로`) — 화면 `봉오대로 방향`·음성 `봉오대로 방면` 으로 같게 쓰인다
        assertEquals("봉오대로", TurnDirectionLabelPolicy.label("봉오대로 방면으로 우회전", "가정로"))
        // 교차로 이름 — v0.96 (#1·#4): 회전 위치명(사거리)은 방면 후보에서 빼고 도로명을 먼저 쓴다
        assertEquals("봉오대로", TurnDirectionLabelPolicy.label("가정역 사거리에서 좌회전", "봉오대로"))
        // 도로명도 없으면 교차로 위치명이 최후 폴백
        assertEquals("가정역 사거리 방면", TurnDirectionLabelPolicy.label("가정역 사거리에서 좌회전", ""))
        // `○○에서`
        assertEquals("가정역 방면", TurnDirectionLabelPolicy.label("가정역에서 좌회전", ""))
        // 방향 말뿐이면 도로명으로
        assertEquals("가정로", TurnDirectionLabelPolicy.label("좌회전", "가정로"))
        // 도로명도 없으면 랜드마크
        assertEquals("가정역 방면", TurnDirectionLabelPolicy.label("좌회전", "", "가정역"))
        // 그것도 없으면 목적지
        assertEquals("범어역 방면", TurnDirectionLabelPolicy.label("좌회전", "", "", "범어역"))
        // 아무것도 없으면 지어내지 않는다
        assertEquals("", TurnDirectionLabelPolicy.label("좌회전", "", "", ""))
        assertEquals("", TurnDirectionLabelPolicy.label("", "", "", ""))
    }

    // ── 6. LIMIT-VS-CAM-LIMIT-CHIME-FIX-01 ───────────────────────────────────

    @Test
    fun `V081_8 도로 제한 30 구간에서 카메라 제한 50 이 혼입되지 않는다`() {
        // 보호구역 30 · 카메라 50 → 30 유지(봉오대로 feedback_1798261786190 "또 50")
        assertEquals(30, SpeedAlertCameraPolicy.reconcileCameraLimit(30, 50, cameraAhead = true, cameraDistM = 258.0))
        // 도로 50 · 카메라 30 → 더 낮은 30
        assertEquals(30, SpeedAlertCameraPolicy.reconcileCameraLimit(50, 30, cameraAhead = true, cameraDistM = 120.0))
        // 도로 60 · 카메라 50 → 카메라 50
        assertEquals(50, SpeedAlertCameraPolicy.reconcileCameraLimit(60, 50, cameraAhead = true, cameraDistM = 120.0))
        // 도로 10 저속값은 카메라 60 으로 보정(기존 guardLowSpeedLimit 유지)
        assertEquals(60, SpeedAlertCameraPolicy.reconcileCameraLimit(10, 60, cameraAhead = true, cameraDistM = 122.0))
        // 도로 제한을 모르면 카메라 제한
        assertEquals(50, SpeedAlertCameraPolicy.reconcileCameraLimit(-1, 50, cameraAhead = true, cameraDistM = 100.0))
        // 카메라가 없으면 도로 제한
        assertEquals(30, SpeedAlertCameraPolicy.reconcileCameraLimit(30, -1, cameraAhead = false, cameraDistM = -1.0))
        assertEquals(30, SpeedAlertCameraPolicy.reconcileCameraLimit(30, 50, cameraAhead = true, cameraDistM = 500.0))
    }

    @Test
    fun `V081_9 비과속 chime 발화 억제와 같은 카메라 연속 3회 chime 차단`() {
        // 스냅샷: speedKmh=30 · limitKmh=30 · cameraDistM=258 비과속인데 chime → 이제 무음
        assertFalse(
            SpeedAlertCameraPolicy.shouldWarn(
                overSpeed = true, cameraZoneSpeeding = false, cameraAhead = true, cameraDistM = 258.0,
                speedKmh = 30.4, limitKmh = 30
            )
        )
        // 제한 +3km/h 초과부터는 울린다 (34 > 30+3)
        assertTrue(
            SpeedAlertCameraPolicy.shouldWarn(
                overSpeed = true, cameraZoneSpeeding = false, cameraAhead = true, cameraDistM = 198.0,
                speedKmh = 34.0, limitKmh = 30
            )
        )
        // 기존 호출(속도·제한 없음)은 그대로 동작
        assertTrue(SpeedAlertCameraPolicy.shouldWarn(true, false, cameraAhead = true, cameraDistM = 250.0))
        // 카메라존 과속도 +3km/h 데드밴드
        assertFalse(SpeedAlertCameraPolicy.speedingInCameraZone(30.4, 30, 0))
        assertTrue(SpeedAlertCameraPolicy.speedingInCameraZone(34.0, 30, 0))
        assertFalse(SpeedAlertCameraPolicy.speedingInCameraZone(33.0, 30, 3))
        assertTrue(SpeedAlertCameraPolicy.speedingInCameraZone(36.1, 30, 3))
        // 같은 카메라 차임은 최대 2회
        assertTrue(SpeedAlertCameraPolicy.allowCameraChime(0))
        assertTrue(SpeedAlertCameraPolicy.allowCameraChime(1))
        assertFalse(SpeedAlertCameraPolicy.allowCameraChime(2))
        assertFalse(SpeedAlertCameraPolicy.allowCameraChime(3))
        assertEquals(2, SpeedAlertCameraPolicy.MAX_CHIMES_PER_CAMERA)
    }

    // ── 7. CAM-PASS-STOP-ALL-ALERT-01 ────────────────────────────────────────

    @Test
    fun `V081_10 통과 카메라는 5분 기억해 GPS 가 튀어도 재안내하지 않는다`() {
        val passed = HashMap<String, Long>()
        val now = 1_000_000L
        CameraPassClearPolicy.recordPass(passed, "camA", now)
        // 5분 안 — 통과 기억
        assertTrue(CameraPassClearPolicy.isPassed(passed, "camA", now + 1_000L))
        assertTrue(CameraPassClearPolicy.isPassed(passed, "camA", now + 299_999L))
        // 5분 경과 — 만료
        assertFalse(CameraPassClearPolicy.isPassed(passed, "camA", now + 300_000L))
        // 모르는 키는 통과 아님
        assertFalse(CameraPassClearPolicy.isPassed(passed, "camB", now + 1_000L))
        // 만료분만 정리
        passed["camOld"] = now - 400_000L
        CameraPassClearPolicy.prunePassed(passed, now)
        assertFalse(passed.containsKey("camOld"))
        assertTrue(passed.containsKey("camA"))
        // 빈 키는 기억하지 않는다
        CameraPassClearPolicy.recordPass(passed, "", now)
        assertFalse(passed.containsKey(""))
        // 신호 카메라 키(typeMask=2)도 같은 기억을 쓴다
        val sigKey = "37.52996,126.73335,2,0,3"
        CameraPassClearPolicy.recordPass(passed, sigKey, now)
        assertTrue(CameraPassClearPolicy.isPassed(passed, sigKey, now + 50_000L))
    }

    // ── 8. UNDERPASS-DIRECTION-GUARD-01 ──────────────────────────────────────

    @Test
    fun `V081_11 지하차도 반대편 진입로와 구간 중간 옆에서는 안내하지 않는다`() {
        // 장제로 실좌표: 지하차도 way 남(37.536944,126.734355) → 북(37.538992,126.734574), oneway=no
        val p1Lat = 37.536944; val p1Lng = 126.734355
        val p2Lat = 37.538992; val p2Lng = 126.734574
        val carLat = 37.537196; val carLng = 126.734239
        // 남행(185°) — 차량은 지하차도 구간 한가운데 옆 지상 → 안내 금지
        assertFalse(
            UnderpassDirectionGuardPolicy.shouldGuide(carLat, carLng, 185.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false)
        )
        // 북행(5°) 도 같음(구간 안쪽 옆)
        assertFalse(
            UnderpassDirectionGuardPolicy.shouldGuide(carLat, carLng, 5.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false)
        )
        // 남쪽 포털에서 60m 앞에서 북행(5°) → 진입로가 앞 → 안내
        val southApproachLat = 37.536944 - 60.0 / 111_320.0
        assertTrue(
            UnderpassDirectionGuardPolicy.shouldGuide(southApproachLat, 126.734355, 5.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false)
        )
        // 같은 위치에서 남행(185°) — 포털은 뒤 → 안내 금지
        assertFalse(
            UnderpassDirectionGuardPolicy.shouldGuide(southApproachLat, 126.734355, 185.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false)
        )
        // 북쪽 포털에서 멀리(300m)면 앞이어도 150m 밖 → 금지
        val farNorthLat = 37.538992 + 300.0 / 111_320.0
        assertFalse(
            UnderpassDirectionGuardPolicy.shouldGuide(farNorthLat, 126.734574, 185.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = false)
        )
        // oneway 지하차도가 남→북인데 남행이면 반대편 진입로 → 금지
        assertFalse(
            UnderpassDirectionGuardPolicy.shouldGuide(southApproachLat, 126.734355, 185.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = true)
        )
        // 북행이면 진입 가능
        assertTrue(
            UnderpassDirectionGuardPolicy.shouldGuide(southApproachLat, 126.734355, 5.0, p1Lat, p1Lng, p2Lat, p2Lng, oneway = true)
        )
        // 포털을 모르면(0,0) 기존 동작 폴백
        assertTrue(UnderpassDirectionGuardPolicy.shouldGuide(carLat, carLng, 185.0, 0.0, 0.0, 0.0, 0.0, oneway = false))
    }
}
