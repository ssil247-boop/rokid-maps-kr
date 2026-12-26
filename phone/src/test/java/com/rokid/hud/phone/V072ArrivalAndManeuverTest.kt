package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.72 (V072-ARRIVE-01 · V072-MANEUVER) 회귀 테스트 —
 *  - 도착 안내 1회 래치(도착 지점에서 반복 오류)
 *  - 경로선 기하 기준 대각선(slight) 안내 → 직진 정규화(`2시 방향 우회전` 오기)
 *  - 우측 미니맵 기하 ↔ 중앙 화살표 일치
 */
class V072ArrivalAndManeuverTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val service by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val tmap by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/TmapClient.kt").readText() }
    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    // ── 1. 도착 1회 래치 ─────────────────────────────────────────────────
    @Test
    fun `V072_ARRIVE01 도착 래치는 여정(세션)당 한 번만 허용한다`() {
        val latch = ArrivalAnnounceLatch()
        assertTrue(latch.allow(1))
        assertFalse(latch.allow(1))
        assertFalse(latch.allow(1))
        assertTrue(latch.isLatched(1))
        // 새 여정(세션 2)은 다시 1회 허용
        assertTrue(latch.allow(2))
        assertFalse(latch.allow(2))
        latch.reset()
        assertFalse(latch.isLatched(2))
        assertTrue(latch.allow(1))
    }

    @Test
    fun `V072_ARRIVE01 서비스 도착 콜백은 세션 래치로 중복 음성·화면을 막는다`() {
        assertTrue(service.contains("private val arrivalSpeechLatch = ArrivalAnnounceLatch()"))
        assertTrue(service.contains("private val arrivalUiLatch = ArrivalAnnounceLatch()"))
        val speech = service.substringAfter("override fun onArrivalSpeech(text: String) {").substringBefore("override fun onArrived()")
        assertTrue(speech.contains("if (!arrivalSpeechLatch.allow(navSession)) return"))
        val arrived = service.substringAfter("override fun onArrived() {").substringBefore("override fun onRerouting()")
        assertTrue(arrived.contains("if (!arrivalUiLatch.allow(navSession)) return"))
        val latchAt = arrived.indexOf("arrivalUiLatch.allow(navSession)")
        val sendStepAt = arrived.indexOf("sendStep(NavigationStep(ArrivalGuidePolicy.ARRIVAL_TEXT, \"arrive\"")
        val uiAt = arrived.indexOf("uiCallback?.onArrived()")
        assertTrue("래치가 sendStep 보다 먼저", latchAt in 0 until sendStepAt)
        assertTrue("래치가 uiCallback?.onArrived() 보다 먼저", latchAt in 0 until uiAt)
        // v0.79 (ARRIVAL-IMMEDIATE-EXIT-01): 도착 확정 즉시 안내 종료·안경/폰 종료
        assertTrue(arrived.contains("executeArrivalImmediateExit(navSession)"))
        // 안내 종료 시 래치 초기화
        val stop = service.substringAfter("fun stopNavigation(announce: Boolean = true) {").substringBefore("private fun refreshLocationTuningIfNeeded()")
        assertTrue(stop.contains("arrivalSpeechLatch.reset()"))
        assertTrue(stop.contains("arrivalUiLatch.reset()"))
    }

    @Test
    fun `V072_ARRIVE01 NavigationManager 는 여정당 1회 도착 콜백 + 도착 뒤 늦은 재탐색 응답을 버린다`() {
        assertTrue(nav.contains("private var arrivalHandledForTrip = false"))
        val confirmed = nav.substringAfter("if (arrivalConfirmed) {").substringBefore("if (currentStepIndex < steps.size - 1)")
        assertTrue(confirmed.contains("if (arrivalHandledForTrip) return"))
        assertTrue(confirmed.contains("arrivalHandledForTrip = true"))
        val handledAt = confirmed.indexOf("if (arrivalHandledForTrip) return")
        val callbackAt = confirmed.indexOf("callback.onArrivalSpeech(arrivalSpeech)")
        assertTrue(handledAt in 0 until callbackAt)
        // 시작·종료에서 초기화(새 여정은 다시 1회)
        val start = nav.substringAfter("fun startNavigation(").substringBefore("fun startNavigationWithResult(")
        assertTrue(start.contains("arrivalHandledForTrip = false"))
        val stop = nav.substringAfter("fun stopNavigation(announce: Boolean = true) {").substringBefore("fun onLocationUpdate(")
        assertTrue(stop.contains("arrivalHandledForTrip = false"))
        // 도착(안내 종료) 뒤 늦게 온 재탐색 응답이 새 경로를 덮어쓰지 않는다
        val apply = nav.substringAfter("private fun applyRouteCalculationResult(result0: RouteResult, gen: Int, fromLat: Double, fromLng: Double) {").substringBefore("routeWaypoints = result.waypoints")
        assertTrue(apply.contains("if (gen != routeGen) return"))
        assertTrue(apply.contains("ArrivalNoReroutePolicy.allowRouteResult(arrivalLocked, isNavigating)"))
    }

    // ── 2. 경로선 기하 기준 대각선 → 직진 정규화 ─────────────────────────
    @Test
    fun `V072_MANEUVER 경로선상 거의 직진인 대각선 안내는 직진으로 정규화한다`() {
        // 봉오대로 부근: 북쪽 직진 경로
        val wps = listOf(
            Waypoint(37.5300, 126.7200),
            Waypoint(37.5310, 126.7200),
            Waypoint(37.5320, 126.7200)
        )
        val step = NavigationStep(
            instruction = "2시 방향 오른쪽 대각선 — 봉오대로",
            maneuver = "slight_right",
            distance = 800.0, duration = 60.0, locationLat = 37.5310, locationLng = 126.7200
        )
        val out = TurnGeometryPolicy.normalizeSlightSteps(listOf(step), wps)
        assertEquals("straight", out[0].maneuver)
        assertEquals("직진 — 봉오대로", out[0].instruction)
        assertTrue(TurnGeometryPolicy.isNearStraightAt(step, wps))
        // 진짜 오른쪽 45° 대각선은 그대로 둔다
        val bend = listOf(
            Waypoint(37.5300, 126.7200),
            Waypoint(37.5310, 126.7200),
            Waypoint(37.531635, 126.720800)
        )
        val kept = TurnGeometryPolicy.normalizeSlightSteps(listOf(step), bend)
        assertEquals("slight_right", kept[0].maneuver)
        assertEquals("2시 방향 오른쪽 대각선 — 봉오대로", kept[0].instruction)
    }

    @Test
    fun `V072_MANEUVER 직진 정규화 문구는 방향 접두만 직진으로 바꾼다`() {
        assertEquals("직진 — 봉오대로", TurnGeometryPolicy.straightenInstruction("2시 방향 우회전 — 봉오대로"))
        assertEquals("직진", TurnGeometryPolicy.straightenInstruction("2시 방향 우회전"))
        assertEquals("직진 — 봉오대로", TurnGeometryPolicy.straightenInstruction("직진 — 봉오대로"))
        assertEquals("", TurnGeometryPolicy.straightenInstruction("  "))
    }

    @Test
    fun `V072_MANEUVER TMAP 17·18 은 회전이 아니라 대각선 문구이며 경로 적용 시 기하 정규화를 거친다`() {
        assertTrue(tmap.contains("17 -> \"10시 방향 왼쪽 대각선\""))
        assertTrue(tmap.contains("18 -> \"2시 방향 오른쪽 대각선\""))
        assertFalse("직진을 우회전으로 오기하던 문구 제거", tmap.contains("18 -> \"2시 방향 우회전\""))
        assertTrue(nav.contains("TurnGeometryPolicy.normalizeSlightSteps(result.steps, result.waypoints)"))
    }

    @Test
    fun `V072_MANEUVER 3분할 중앙 화살표는 우측 미니맵 경로선 기하에 맞춘다`() {
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.TurnBendPolicy.exitDeltaDeg(state.waypoints, state.turnLat, state.turnLng)"))
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.CenterManeuverPolicy.alignWithMapGeometry(aligned, bend)"))
        // v0.71 SSOT 정렬은 그대로 유지
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.CenterManeuverPolicy.alignWithGuidance("))
    }
}
