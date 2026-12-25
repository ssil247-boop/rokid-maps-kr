package com.rokid.hud.shared

import com.rokid.hud.shared.guide.BrightnessSyncPolicy
import com.rokid.hud.shared.guide.DemoTimingPolicy
import com.rokid.hud.shared.guide.DriveRecording
import com.rokid.hud.shared.guide.DriveReplayPolicy
import com.rokid.hud.shared.guide.DriveSample
import com.rokid.hud.shared.guide.RerouteRoadPolicy
import com.rokid.hud.shared.guide.RoadObservation
import com.rokid.hud.shared.guide.VoiceDuckPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.75 공용 정책 회귀 테스트 (shared) —
 *  BRIGHT-SYNC-01 · DEMO-REALSPEED-01 · DEMO-REPLAY-01 · REROUTE-HWY-01 · VOICE-DUCK-01.
 */
class V075PoliciesTest {

    // ── 1. BRIGHT-SYNC-01: 안경 기본 밝기 실시간 연동 ─────────────────────────

    @Test
    fun `V075_BRIGHT 안경 기본 밝기(0~255)를 1~10 단계와 창 밝기 비율로 바꾼다`() {
        assertEquals(BrightnessSyncPolicy.SYSTEM_MAX, 255)
        assertEquals(1, BrightnessSyncPolicy.levelOf(0.0f))
        assertEquals(1, BrightnessSyncPolicy.levelOf(0.01f))
        assertEquals(5, BrightnessSyncPolicy.levelOf(0.5f))
        assertEquals(10, BrightnessSyncPolicy.levelOf(1.0f))
        assertEquals(10, BrightnessSyncPolicy.levelFromSystem(255))
        assertEquals(5, BrightnessSyncPolicy.levelFromSystem(128))
        // 단계 → 창 밝기 비율(0..1) · 시스템 원값 변환
        assertEquals(0.1f, BrightnessSyncPolicy.fractionFromLevel(1), 0.001f)
        assertEquals(1.0f, BrightnessSyncPolicy.fractionFromLevel(10), 0.001f)
        assertEquals(0.5f, BrightnessSyncPolicy.fractionFromSystem(128), 0.01f)
        // resolve: 시스템 원값이 있으면 자동 커브보다 시스템 기본 밝기 단계를 따른다
        val fixed = BrightnessSyncPolicy.resolve(systemRaw = 128, autoCurveFallback = 0.9f)
        assertEquals(0.5f, fixed, 0.01f)
        // 시스템 원값을 못 읽으면(-1) 자동 커브 폴백 — 고정 덮어쓰기 아님
        assertEquals(0.9f, BrightnessSyncPolicy.resolve(systemRaw = -1, autoCurveFallback = 0.9f), 0.001f)
        assertEquals(-1, BrightnessSyncPolicy.levelFromSystem(0))
        // 실시간 변동 감지(원값 기준) — 기본 밝기 단계가 바뀌면 창 밝기를 다시 맞춘다
        assertTrue(BrightnessSyncPolicy.changed(128, 200))
        assertFalse(BrightnessSyncPolicy.changed(128, 128))
        assertTrue(BrightnessSyncPolicy.needsApply(0.5f, 0.7f))
        assertFalse(BrightnessSyncPolicy.needsApply(0.5f, 0.505f))
        // 창 밝기 오버라이드(-1 아님)는 고정값이므로 기본 밝기를 덮어쓰지 않도록 resolve 결과를 쓴다
        assertTrue(BrightnessSyncPolicy.isFixedOverride(0.5f))
        assertFalse(BrightnessSyncPolicy.isFixedOverride(-1f))
    }

    // ── 2. DEMO-REALSPEED-01: 도보·자전거·대중교통 1× 현실 속도 ───────────────

    @Test
    fun `V075_DEMO 도보 4_5km_h 자전거 18km_h 버스 정차 지하철 역 정차가 현실 시간으로 계산된다`() {
        assertEquals(4.5f, DemoTimingPolicy.WALK_KMH, 0.001f)
        assertEquals(18f, DemoTimingPolicy.BICYCLE_KMH, 0.001f)
        assertEquals(26f, DemoTimingPolicy.BUS_KMH, 0.001f)
        assertEquals(36f, DemoTimingPolicy.SUBWAY_KMH, 0.001f)
        // v0.78 (WALK-DEMO-SIMPLE-TURN-01): 도보 모의주행은 4.5km/h 1× 대기 대신 빠른 이벤트 진행(1.5~2.5초)
        assertFalse(DemoTimingPolicy.usesRealTime("walking"))
        assertTrue(DemoTimingPolicy.usesRealTime("bicycle"))
        assertTrue(DemoTimingPolicy.usesRealTime("transit"))
        assertFalse(DemoTimingPolicy.usesRealTime("driving"))
        assertTrue(DemoTimingPolicy.usesBriskWalk("walking"))
        assertFalse(DemoTimingPolicy.usesBriskWalk("transit", "BUS", riding = true))
        assertTrue(DemoTimingPolicy.usesBriskWalk("transit", "BUS", riding = false))
        assertTrue(DemoTimingPolicy.briskWalkEventMs(10.0) in 1_500L..2_500L)
        assertTrue(DemoTimingPolicy.briskWalkEventMs(5000.0) in 1_500L..2_500L)
        assertEquals(DemoTimingPolicy.WALK_DEMO_EVENT_MAX_MS, DemoTimingPolicy.briskWalkEventMs(5000.0))

        // 도보 450m → 4.5km/h = 1.25m/s → 360초
        val walk = DemoTimingPolicy.legDurationMs(DemoTimingPolicy.Leg(450.0, "walking"))
        assertEquals(360_000L, walk)
        // 자전거 1,800m → 18km/h = 5m/s → 360초
        val bike = DemoTimingPolicy.legDurationMs(DemoTimingPolicy.Leg(1800.0, "bicycle"))
        assertEquals(360_000L, bike)
        // 버스 2,000m 승차 3정류장 → 주행 277초 + (정차 20초 + 신호 12초)×3 = 96초
        val bus = DemoTimingPolicy.legDurationMs(DemoTimingPolicy.Leg(2000.0, "transit", "BUS", riding = true, stopCount = 3))
        assertEquals(276_923L + 96_000L, bus)
        // 지하철 6,000m 승차 4역 → 주행 600초 + 역 정차 30초×4
        val subway = DemoTimingPolicy.legDurationMs(DemoTimingPolicy.Leg(6000.0, "transit", "SUBWAY", riding = true, stopCount = 4))
        assertEquals(600_000L + 120_000L, subway)
        // 대중교통 도보 구간은 도보 속도
        assertEquals(4.5f, DemoTimingPolicy.cruiseKmh("transit", "BUS", riding = false), 0.001f)
        // 기본 배속 1×, 옵션 배속 2×는 절반 시간
        assertEquals(1f, DemoTimingPolicy.DEFAULT_SPEED_MULTIPLIER, 0.001f)
        assertEquals(180_000L, DemoTimingPolicy.applyMultiplier(360_000L, 2f))
        assertEquals("1×", DemoTimingPolicy.multiplierLabel(1f))
        assertEquals("2×", DemoTimingPolicy.multiplierLabel(2f))
    }

    // ── 3. DEMO-REPLAY-01: 실주행 기록 타임라인 ────────────────────────────────

    private val northRoute = listOf(Waypoint(37.50, 126.70), Waypoint(37.51, 126.70), Waypoint(37.52, 126.70))

    private fun recordingOf(speedsKmh: List<Float>): DriveRecording {
        // 북쪽 직선 경로 약 2.224km — 표본 간격 10초
        val samples = speedsKmh.mapIndexed { i, v ->
            val mps = v / 3.6
            val distM = i * 10.0 * mps
            DriveSample(tMs = i * 10_000L, lat = 37.50 + distM / 111_320.0, lng = 126.70, speedKmh = v, bearingDeg = 0f)
        }
        return DriveRecording(
            id = "t1", label = "계양경찰서 → 루원시티 대성베르힐 2차",
            startLat = samples.first().lat, startLng = samples.first().lng,
            endLat = samples.last().lat, endLng = samples.last().lng,
            samples = samples, recordedAtMs = 1000L
        )
    }

    @Test
    fun `V075_REPLAY 기록된 속도·타이밍 그대로 타임라인을 만들고 없는 경로는 선택되지 않는다`() {
        val rec = recordingOf(listOf(0f, 30f, 50f, 50f, 30f, 0f))
        assertTrue(rec.isValid)
        assertEquals(50_000L, rec.durationMs)
        val tl = DriveReplayPolicy.buildTimeline(rec, northRoute)
        assertNotNull(tl)
        // 기록된 속도를 그대로 돌려준다(정지 0 포함)
        assertEquals(0f, tl!!.speedAt(0L), 0.01f)
        assertEquals(50f, tl.speedAt(30_000L), 0.01f)
        assertEquals(0f, tl.speedAt(50_000L), 0.01f)
        // 진행 거리는 시간에 따라 단조 증가한다
        assertTrue(tl.progressAt(30_000L) > tl.progressAt(10_000L))
        assertEquals(tl.progressAt(20_000L), tl.progressAt(20_000L), 0.001)
        // 도달 시각과 진행 거리는 서로 역함수에 가깝다
        val p = tl.progressAt(25_000L)
        assertTrue(kotlin.math.abs(tl.elapsedAtProgress(p) - 25_000L) <= 1_000L)
        // 이 경로에 맞는 기록을 고른다
        val picked = DriveReplayPolicy.choose(listOf(rec), northRoute)
        assertNotNull(picked)
        // 전혀 다른 경로(부산)면 기록 없음 → 기존 적정 속도 모의주행 폴백
        val farRoute = listOf(Waypoint(35.10, 129.00), Waypoint(35.11, 129.00), Waypoint(35.12, 129.00))
        assertNull(DriveReplayPolicy.choose(listOf(rec), farRoute))
        // 표본이 3개 미만이면 기록으로 인정하지 않는다
        val tiny = rec.copy(samples = rec.samples.take(2))
        assertFalse(tiny.isValid)
        assertNull(DriveReplayPolicy.buildTimeline(tiny, northRoute))
    }

    // ── 4. REROUTE-HWY-01: 국도 안내 중 고속도로 진입 → 즉시 재탐색 ─────────────

    @Test
    fun `V075_REROUTE 국도 안내 중 고속도로 진입은 첫 틱에 재탐색되고 병행 국도는 재탐색하지 않는다`() {
        // 국도 안내 중, 내비 도로 판정은 고속도로 + 연속 80km/h + 정확도 10m → 첫 틱 재탐색
        val hwEntry = RoadObservation(
            actualHighway = true, actualRoadName = "경인고속도로",
            routeHighway = false, routeRoadName = "경인로",
            speedKmh = 85f, speedAvgKmh = 80f, accuracyM = 10f,
            headingDeltaDeg = 5f, rampRecent = true, crossTrackM = 20.0, nowMs = 1_000L
        )
        assertTrue(RerouteRoadPolicy.isHighwayEntryMismatch(hwEntry))
        assertTrue(RerouteRoadPolicy.isStrong(hwEntry))
        assertTrue(RerouteRoadPolicy.shouldReroute(hwEntry, consecutive = 1, sinceLastRerouteMs = 99_999L))
        // 쿨다운 3초 안에는 다시 재탐색하지 않는다
        assertFalse(RerouteRoadPolicy.shouldReroute(hwEntry, consecutive = 1, sinceLastRerouteMs = 1_000L))
        // 정확도가 나쁘면(>80m) GPS 튀김으로 보고 재탐색하지 않는다
        assertFalse(RerouteRoadPolicy.shouldReroute(hwEntry.copy(accuracyM = 120f), consecutive = 5, sinceLastRerouteMs = 99_999L))
        // 국도에서 국도(평행 도로)로 그냥 달리는 중 — 고속도로 판정 아님 → 불일치 아님
        val parallel = hwEntry.copy(actualHighway = false, actualRoadName = "경인로", routeRoadName = "경인로", crossTrackM = 15.0, headingDeltaDeg = 2f)
        assertFalse(RerouteRoadPolicy.isMismatch(parallel))
        // 고속도로 진입 불일치는 진행 방향으로 25m 민 재탐색 출발점을 쓴다
        val (nLat, nLng) = RerouteRoadPolicy.nudgeStartPoint(37.50, 126.70, headingDeg = 0f)
        assertTrue(nLat > 37.50)
        assertEquals(126.70, nLng, 1e-6)
        // 진행 방위 70° 이상 어긋나고 15km/h 이상이면 모든 도로에서 재탐색
        val heading = RoadObservation(actualHighway = false, routeHighway = false, speedKmh = 40f, accuracyM = 10f, headingDeltaDeg = 90f, crossTrackM = 10.0)
        assertTrue(RerouteRoadPolicy.isHeadingMismatch(heading))
        assertTrue(RerouteRoadPolicy.shouldReroute(heading, 1, 99_999L))
        // 경로선 50m 이탈은 모든 도로에서 재탐색
        val off = RoadObservation(actualHighway = false, routeHighway = false, speedKmh = 30f, accuracyM = 10f, headingDeltaDeg = 0f, crossTrackM = 65.0)
        assertTrue(RerouteRoadPolicy.isOffRoute(off))
        assertTrue(RerouteRoadPolicy.shouldReroute(off, 1, 99_999L))
        // 고속도로 이탈(경로는 고속도로, 실제 일반도로 저속 + 램프 이력)
        val exit = RoadObservation(actualHighway = false, routeHighway = true, routeRoadName = "경인고속도로", speedKmh = 20f, speedAvgKmh = 25f, accuracyM = 10f, rampRecent = true)
        assertTrue(RerouteRoadPolicy.isHighwayExitMismatch(exit))
        // 정확도 보통(30m 초과)이면 2틱 확인 후 재탐색
        val medium = hwEntry.copy(accuracyM = 45f)
        assertFalse(RerouteRoadPolicy.shouldReroute(medium, 1, 99_999L))
        assertTrue(RerouteRoadPolicy.shouldReroute(medium, 2, 99_999L))
        // 안내문구가 고속도로 진입을 말하는지
        assertTrue(RerouteRoadPolicy.instructionSaysHighwayEntry("경인고속도로 진입"))
        assertFalse(RerouteRoadPolicy.instructionSaysHighwayEntry("고속도로 출구"))
    }

    // ── 5. VOICE-DUCK-01: TTS 출력 중 원터치 음성 제보 수신 ────────────────────

    @Test
    fun `V075_VOICE TTS·경고음 출력 중이면 덕킹하고 ERROR_AUDIO·RECOGNIZER_BUSY 도 조용히 재시도한다`() {
        assertTrue(VoiceDuckPolicy.shouldDuck(ttsSpeaking = true, chimePlaying = false))
        assertTrue(VoiceDuckPolicy.shouldDuck(ttsSpeaking = false, chimePlaying = true))
        assertFalse(VoiceDuckPolicy.shouldDuck(ttsSpeaking = false, chimePlaying = false))
        assertEquals(320L, VoiceDuckPolicy.settleDelayMs(ducked = true))
        assertEquals(0L, VoiceDuckPolicy.settleDelayMs(ducked = false))
        assertEquals(3, VoiceDuckPolicy.ERR_AUDIO)
        assertEquals(8, VoiceDuckPolicy.ERR_RECOGNIZER_BUSY)
        assertTrue(VoiceDuckPolicy.isDuckRetryable(3))
        assertTrue(VoiceDuckPolicy.isDuckRetryable(8))
        assertFalse(VoiceDuckPolicy.isDuckRetryable(9))
        assertTrue(VoiceDuckPolicy.isTransientAudioError(3))
        assertTrue(VoiceDuckPolicy.isTransientAudioError(8))
        assertEquals(listOf("STOP_TTS", "STOP_CHIMES", "ABANDON_AUDIO_FOCUS", "RELEASE_SCO", "WAIT_SETTLE", "START_LISTENING"), VoiceDuckPolicy.DUCK_ACTIONS)
    }
}
