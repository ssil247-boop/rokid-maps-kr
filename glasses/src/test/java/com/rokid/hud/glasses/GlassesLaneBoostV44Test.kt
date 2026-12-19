package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v4.4 **회전 직후 차선 스냅샷 부스트** — 좌·우회전·유턴 완료 직후 5초 동안만
 * 스냅샷 간격을 1.8초 → 0.6초로 단축한다(평상시 1.8초 유지 · 배터리·발열 절약).
 */
class GlassesLaneBoostV44Test {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    @Test
    fun `상수 - 평상시 1_8초 유지 · 회전 직후 부스트 0_6초 · 5초 창`() {
        assertEquals(1800L, GlassesLaneCameraPolicy.SNAPSHOT_INTERVAL_MS)
        assertEquals(600L, GlassesLaneCameraPolicy.TURN_EXIT_SNAPSHOT_INTERVAL_MS)
        assertEquals(5000L, GlassesLaneCameraPolicy.TURN_EXIT_BOOST_WINDOW_MS)
        assertEquals(1800L, GlassesLaneCameraPolicy.snapshotIntervalMs(false))
        assertEquals(600L, GlassesLaneCameraPolicy.snapshotIntervalMs(true))
        assertEquals(40f, GlassesLaneCameraPolicy.TURN_DETECT_HEADING_DELTA_DEG, 0.01f)
        assertEquals(2.0f, GlassesLaneCameraPolicy.TURN_DETECT_MIN_SPEED_MPS, 0.01f)
    }

    @Test
    fun `부스트 진입 - 회전 종료 직후 5초 동안만 활성되고 5초 뒤 평상시로 돌아간다`() {
        val exit = 10_000L
        assertFalse("종료 전 없음", GlassesLaneCameraPolicy.boostActive(0L, 10_000L))
        assertFalse("종료 시각 이전", GlassesLaneCameraPolicy.boostActive(exit, exit - 1L))
        assertTrue("종료 순간", GlassesLaneCameraPolicy.boostActive(exit, exit))
        assertTrue("1초 뒤", GlassesLaneCameraPolicy.boostActive(exit, exit + 1000L))
        assertTrue("4.999초 뒤(경계)", GlassesLaneCameraPolicy.boostActive(exit, exit + 4999L))
        assertFalse("정확히 5초 뒤 만료", GlassesLaneCameraPolicy.boostActive(exit, exit + 5000L))
        assertFalse("6초 뒤", GlassesLaneCameraPolicy.boostActive(exit, exit + 6000L))
        // 만료 뒤에는 간격이 평상시 1.8초로 복귀
        assertEquals(1800L, GlassesLaneCameraPolicy.snapshotIntervalMs(
            GlassesLaneCameraPolicy.boostActive(exit, exit + 5000L)))
        assertEquals(600L, GlassesLaneCameraPolicy.snapshotIntervalMs(
            GlassesLaneCameraPolicy.boostActive(exit, exit + 3000L)))
    }

    @Test
    fun `스냅샷 스케줄 - 부스트 중 0_6초 간격으로 찍고 만료 후 1_8초로 돌아온다`() {
        val exit = 2000L
        var last = exit           // 회전 종료 순간 첫 스냅샷
        // 부스트 중이면 마지막 + 600ms 에 도래
        assertFalse("종료 직후 500ms(간격 600 미만)", GlassesLaneCameraPolicy.dueForSnapshot(
            last, exit + 500L, GlassesLaneCameraPolicy.snapshotIntervalMs(GlassesLaneCameraPolicy.boostActive(exit, exit + 500L))))
        assertTrue("종료 직후 600ms 도래", GlassesLaneCameraPolicy.dueForSnapshot(
            last, exit + 600L, GlassesLaneCameraPolicy.snapshotIntervalMs(GlassesLaneCameraPolicy.boostActive(exit, exit + 600L))))
        // 부스트 동안 실제 간격 600ms 로 여러 번
        last = exit + 600L
        var snaps = 1
        var t = last
        while (t + 600L < exit + 5000L) {
            assertTrue(GlassesLaneCameraPolicy.dueForSnapshot(last, t + 600L,
                GlassesLaneCameraPolicy.snapshotIntervalMs(GlassesLaneCameraPolicy.boostActive(exit, t + 600L))))
            last = t + 600L
            t = last
            snaps++
        }
        assertTrue("부스트 5초 동안 600ms 간격이면 6~8회 스냅샷 ($snaps)", snaps in 6..8)
        // 5초 창이 끝난 뒤에는 같은 600ms 로는 더 이상 찍지 않고 1.8초 뒤에 찍는다
        val after = exit + 5000L
        val intervalAfter = GlassesLaneCameraPolicy.snapshotIntervalMs(GlassesLaneCameraPolicy.boostActive(exit, after + 600L))
        assertEquals(1800L, intervalAfter)
        assertFalse("만료 후 600ms 로는 안 찍는다", GlassesLaneCameraPolicy.dueForSnapshot(last, last + 600L, intervalAfter))
        assertTrue("만료 후 1.8초 뒤 찍는다", GlassesLaneCameraPolicy.dueForSnapshot(last, last + 1800L, intervalAfter))
    }

    @Test
    fun `회전 완료 감지 - 회전 스텝 종료 · 큰 방위각 변화 · 유턴을 잡고 직진·저속 흔들림은 무시한다`() {
        // ① 좌회전 스텝 → 다음 스텝(직진)
        assertTrue(GlassesLaneCameraPolicy.turnExitDetected("left", 3, 10f, "straight", 4, 12f, 8f))
        assertTrue(GlassesLaneCameraPolicy.turnExitDetected("turn-right", 3, 10f, "", 4, 12f, 8f))
        assertTrue("유턴 후", GlassesLaneCameraPolicy.turnExitDetected("uturn", 5, 0f, "straight", 6, 0f, 5f))
        // ② 같은 스텝이라도 방향이 회전이 아니게 됨
        assertTrue(GlassesLaneCameraPolicy.turnExitDetected("right", 3, 0f, "straight", 3, 5f, 8f))
        // ③ 큰 방위각 변화 — 주행 중 40° 이상
        assertTrue(GlassesLaneCameraPolicy.turnExitDetected("straight", 3, 350f, "straight", 3, 40f, 8f))
        assertTrue(GlassesLaneCameraPolicy.turnExitDetected("", 0, 10f, "", 0, 60f, 12f))
        // 직진 유지·작은 흔들림·서행 중 방위 변화는 아니다
        assertFalse(GlassesLaneCameraPolicy.turnExitDetected("straight", 3, 10f, "straight", 3, 15f, 10f))
        assertFalse("저속 나침반 흔들림", GlassesLaneCameraPolicy.turnExitDetected("straight", 3, 10f, "straight", 3, 90f, 1.0f))
        // 회전에 '진입'하는 순간은 종료가 아니다
        assertFalse(GlassesLaneCameraPolicy.turnExitDetected("straight", 3, 10f, "right", 3, 14f, 8f))
        assertFalse(GlassesLaneCameraPolicy.isTurnManeuver("straight"))
        assertFalse(GlassesLaneCameraPolicy.isTurnManeuver("depart"))
        assertFalse(GlassesLaneCameraPolicy.isTurnManeuver(""))
        assertTrue(GlassesLaneCameraPolicy.isTurnManeuver("slight left"))
        assertTrue(GlassesLaneCameraPolicy.isTurnManeuver("sharp_right"))
        assertTrue(GlassesLaneCameraPolicy.isTurnManeuver("uturn"))
    }

    @Test
    fun `부스트 중에도 저신뢰는 폴백 - 0_4 미만 추정은 레일에 적용하지 않는다`() {
        assertFalse(HudRenderPolicy.cameraLaneFitUsable(0.39f))
        assertFalse(GlassesLaneDetector.isUsable(LaneFitResult(0.45f, 0.1f, 0.3f, 0f, confidence = 0.39f, halfWidthSlopeFrac = 0.55f)))
        assertTrue(HudRenderPolicy.cameraLaneFitUsable(0.6f))
        // 부스트(0.6초 간격)로 받은 추정이어도 6초 지나면 폐기한다(스테일)
        assertTrue(GlassesLaneCameraPolicy.isStale(10_000L, 16_001L))
        assertFalse(GlassesLaneCameraPolicy.isStale(10_000L, 15_000L))
    }

    @Test
    fun `배선 - 추적기 update 가 부스트 간격을 쓰고 HudActivity 가 회전 종료를 넘긴다`() {
        val tracker = repoFile("glasses/src/main/java/com/rokid/hud/glasses/GlassesLaneCameraTracker.kt").readText()
        assertTrue(tracker.contains("fun update(nowMs: Long, shouldScan: Boolean, turnExitAtMs: Long = 0L)"))
        assertTrue(tracker.contains("GlassesLaneCameraPolicy.boostActive(turnExitAtMs, nowMs)"))
        assertTrue(tracker.contains("GlassesLaneCameraPolicy.snapshotIntervalMs(boost)"))
        assertTrue(tracker.contains("const val TURN_EXIT_BOOST_WINDOW_MS = 5000L"))
        assertTrue(tracker.contains("const val TURN_EXIT_SNAPSHOT_INTERVAL_MS = 600L"))
        val activity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(activity.contains("GlassesLaneCameraPolicy.turnExitDetected("))
        assertTrue(activity.contains("laneTurnExitAtMs = now"))
        assertTrue(activity.contains("laneCameraTracker.update(now, should, laneTurnExitAtMs)"))
        assertTrue("부스트 동안 틱 300ms", activity.contains("laneTickBoostMs = 300L") && activity.contains("if (boost) laneTickBoostMs else laneTickMs"))
    }
}
