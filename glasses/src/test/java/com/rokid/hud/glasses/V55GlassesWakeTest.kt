package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.5 (#15640) 안경 **Wake-on-Connect** 정책·가드 단위 테스트([WakeOnConnectPolicy]) +
 * 소스/매니페스트 계약(화면 깨우기 플래그 · 3초 이하 타임아웃 · 안전 해제).
 *
 * 정직한 제약: 안경 전원 완전 OFF·블루투스 단절 상태에서는 깨울 수 없다(정책이 btConnected=false 를 거부).
 */
class V55GlassesWakeTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val activity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }
    private val controller by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudWakeController.kt").readText() }
    private val service by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudWakeService.kt").readText() }
    private val manifest by lazy { repoFile("glasses/src/main/AndroidManifest.xml").readText() }

    // ── 1. 타임아웃 상한 (3초 이하) ────────────────────────────────────────────

    @Test
    fun `WakeLock 타임아웃 상수는 3초 이하이고 clamp 가 상한을 지킨다`() {
        assertTrue(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS in 1..3_000)
        assertTrue(WakeOnConnectPolicy.SCREEN_WAKE_TIMEOUT_MS in 1..3_000)
        assertEquals(2_500L, WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS)
        assertEquals(1_000L, WakeOnConnectPolicy.SCREEN_WAKE_TIMEOUT_MS)
        // 상한 초과 요청은 상한으로 잘린다
        assertEquals(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS, WakeOnConnectPolicy.clampTimeout(60_000L))
        assertEquals(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS, WakeOnConnectPolicy.clampTimeout(3_001L))
        assertEquals(500L, WakeOnConnectPolicy.clampTimeout(500L))
        assertEquals(1L, WakeOnConnectPolicy.clampTimeout(0L))
        assertTrue(WakeOnConnectPolicy.isSafeTimeout(2_500L))
        assertFalse(WakeOnConnectPolicy.isSafeTimeout(3_001L))
        assertFalse(WakeOnConnectPolicy.isSafeTimeout(0L))
    }

    // ── 2. 깨우기 시도 판단 ───────────────────────────────────────────────────

    @Test
    fun `블루투스가 끊겨 있으면 깨우지 않는다`() {
        assertFalse(WakeOnConnectPolicy.shouldAttempt(
            btConnected = false, screenOn = false, connectionJustEstablished = true,
            lastAttemptAtMs = 0L, nowMs = 100_000L))
        assertFalse(WakeOnConnectPolicy.shouldAttempt(
            btConnected = false, screenOn = true, connectionJustEstablished = false,
            lastAttemptAtMs = 0L, nowMs = 100_000L))
    }

    @Test
    fun `연결이 막 성립하면 화면이 켜져 있어도 깨우기 시도를 1회 한다`() {
        assertTrue(WakeOnConnectPolicy.shouldAttempt(
            btConnected = true, screenOn = true, connectionJustEstablished = true,
            lastAttemptAtMs = 0L, nowMs = 100_000L))
        // 이미 켜져 있고 연결 성립도 아니면 불필요
        assertFalse(WakeOnConnectPolicy.shouldAttempt(
            btConnected = true, screenOn = true, connectionJustEstablished = false,
            lastAttemptAtMs = 0L, nowMs = 100_000L))
    }

    @Test
    fun `디스플레이가 꺼져 있는 대기 상태에서 StateMessage 가 오면 깨우기를 시도한다`() {
        assertTrue(WakeOnConnectPolicy.shouldAttempt(
            btConnected = true, screenOn = false, connectionJustEstablished = false,
            lastAttemptAtMs = 0L, nowMs = 100_000L))
    }

    @Test
    fun `같은 깨우기 시도는 최소 간격 안에 반복하지 않는다`() {
        val t = 1_000_000L
        // 방금(2초 전) 시도함 → 중복 0건
        assertFalse(WakeOnConnectPolicy.shouldAttempt(true, false, true, t, t + 2_000L))
        assertFalse(WakeOnConnectPolicy.shouldAttempt(true, false, true, t, t + WakeOnConnectPolicy.MIN_WAKE_INTERVAL_MS - 1))
        // 간격이 지나면 다시 허용
        assertTrue(WakeOnConnectPolicy.shouldAttempt(true, false, true, t, t + WakeOnConnectPolicy.MIN_WAKE_INTERVAL_MS))
        // 시계 역행은 안전하게 거부
        assertFalse(WakeOnConnectPolicy.shouldAttempt(true, false, true, t, t - 10L))
    }

    // ── 3. 즉시 해제 가드 ─────────────────────────────────────────────────────

    @Test
    fun `잡은 WakeLock 은 반드시 해제 대상으로 판정된다`() {
        assertTrue(WakeOnConnectPolicy.shouldRelease(acquired = true, isHeld = true))
        assertFalse(WakeOnConnectPolicy.shouldRelease(acquired = true, isHeld = false))
        assertFalse(WakeOnConnectPolicy.shouldRelease(acquired = false, isHeld = true))
        assertFalse(WakeOnConnectPolicy.shouldRelease(acquired = false, isHeld = false))
    }

    // ── 4. 소스·매니페스트 계약 ───────────────────────────────────────────────

    @Test
    fun `HUD 액티비티는 API 27 이상 setShowWhenLocked setTurnScreenOn 과 구형 폴백 플래그를 적용한다`() {
        assertTrue(controller.contains("activity.setShowWhenLocked(true)"))
        assertTrue(controller.contains("activity.setTurnScreenOn(true)"))
        assertTrue(controller.contains("Build.VERSION_CODES.O_MR1"))
        assertTrue(controller.contains("FLAG_SHOW_WHEN_LOCKED"))
        assertTrue(controller.contains("FLAG_TURN_SCREEN_ON"))
        assertTrue(controller.contains("FLAG_KEEP_SCREEN_ON"))
        assertTrue(activity.contains("HudWakeController.applyWakeFlags(this)"))
        // 호출 경로: 연결 성립/StateMessage 수신 시 깨우기
        assertTrue(activity.contains("HudWakeController.wakeOnConnect("))
        assertTrue(activity.contains("connectionJustEstablished = newState.btConnected && !wasBtConnected"))
        assertTrue(activity.contains("override fun onNewIntent(intent: Intent?)"))
        assertTrue(activity.contains("HudWakeController.wakeOnce(this)"))
    }

    @Test
    fun `깨우기 유틸은 3초 이하 PARTIAL_WAKE_LOCK 만 쓰고 try catch 와 finally 에서 즉시 해제한다`() {
        assertTrue(controller.contains("PowerManager.PARTIAL_WAKE_LOCK"))
        // 장시간 잡는 FULL_WAKE_LOCK 등은 쓰지 않는다
        assertFalse(controller.contains("FULL_WAKE_LOCK"))
        // 타임아웃 상수로만 acquire
        assertTrue(controller.contains("partial.acquire(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS)"))
        assertTrue(controller.contains("screen.acquire(WakeOnConnectPolicy.SCREEN_WAKE_TIMEOUT_MS)"))
        // 안전 try-catch + finally 즉시 해제
        assertTrue(controller.contains("finally"))
        assertTrue(controller.contains(".release()"))
        assertTrue(controller.contains("catch (e: Exception)"))
        // 서비스도 같은 상한 + finally 해제
        assertTrue(service.contains("lock?.acquire(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS)"))
        assertTrue(service.contains("finally"))
        assertTrue(service.contains(".release()"))
        assertTrue(service.contains("START_NOT_STICKY"))
        // 매니페스트: WAKE_LOCK 권한 + 깨우기 서비스 등록(비공개)
        assertTrue(manifest.contains("android.permission.WAKE_LOCK"))
        assertTrue(manifest.contains(".HudWakeService"))
        assertTrue(manifest.contains("android:exported=\"false\""))
        // 기존 접근성·WRITE_SECURE_SETTINGS 재도입 없음
        assertFalse(manifest.contains("WRITE_SECURE_SETTINGS"))
        assertFalse(manifest.contains("AccessibilityService"))
    }
}
