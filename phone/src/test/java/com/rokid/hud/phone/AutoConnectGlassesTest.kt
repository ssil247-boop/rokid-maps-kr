package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.5 (#15629) 단위·E2E 테스트 — **앱 시작 시 안경 내비 앱 자동 연결**([AutoConnectGlassesSetting] · [AutoConnectPolicy]).
 *
 *  - 설정 기본 ON · OFF 저장/복원
 *  - 앱 실행(onCreate→onResume 연속 호출) 시 자동 연결 **1회만** 호출(중복 0건)
 *  - 설정 OFF 시 호출 0건
 *  - 권한 미허용 · 블루투스 OFF · 페어링 안경 없음에는 예외 없이 안전하게 통과(1회 안내만)
 */
class AutoConnectGlassesTest {

    private fun memStore() = object : KeyValueStore {
        private val m = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
        override fun contains(key: String): Boolean = m.containsKey(key)
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun keys(): Set<String> = m.keys.toSet()
    }

    /** 앱 실행 시뮬레이터 — MainActivity.maybeAutoConnectGlassesOnStart 와 같은 결정을 실제 호출 횟수로 센다. */
    private class AppStartSim(
        settingOn: Boolean,
        private val permissionsGranted: Boolean = true,
        private val bluetoothOn: Boolean = true,
        private val hasPairedGlasses: Boolean = true
    ) {
        var settingOn: Boolean = settingOn
        var streaming = false
        var attempted = false
        var startedCount = 0
        var noticeCount = 0
        var exceptionThrown = false
        var noticeShown = false

        /** onCreate 또는 onResume 한 번에 해당 — MainActivity 의 maybeAutoConnectGlassesOnStart() 와 동일 순서. */
        fun onActivityStarted() {
            try {
                val decision = AutoConnectPolicy.decide(
                    settingOn = settingOn,
                    streaming = streaming,
                    alreadyAttemptedThisSession = attempted,
                    permissionsGranted = permissionsGranted,
                    bluetoothOn = bluetoothOn
                )
                val notice = AutoConnectPolicy.noticeFor(decision, hasPairedGlasses, noticeShown)
                when (decision) {
                    AutoConnectPolicy.Decision.ATTEMPT -> {
                        attempted = true
                        if (notice != null) noticeCount++
                        if (!hasPairedGlasses) { noticeShown = true; return }
                        // checkPermissionsAndStart() → startStreaming() 성공을 시뮬레이션
                        streaming = true
                        startedCount++
                    }
                    AutoConnectPolicy.Decision.SKIP_NO_PERMISSION, AutoConnectPolicy.Decision.SKIP_BLUETOOTH_OFF -> {
                        attempted = true
                        if (notice != null) { noticeCount++; noticeShown = true }
                    }
                    else -> {}
                }
            } catch (_: Exception) {
                exceptionThrown = true
            }
        }
    }

    // ── 1. 설정 기본값 ───────────────────────────────────────────────────────

    @Test
    fun `앱 시작 시 안경 자동 연결은 기본 ON 이고 저장·복원된다`() {
        assertEquals(true, AutoConnectGlassesSetting.DEFAULT_ON)
        val store = memStore()
        // 저장 값이 없으면 기본 ON
        assertTrue(AutoConnectGlassesSetting.load(store))
        AutoConnectGlassesSetting.save(store, false)
        assertFalse(AutoConnectGlassesSetting.load(store))
        AutoConnectGlassesSetting.save(store, true)
        assertTrue(AutoConnectGlassesSetting.load(store))
        assertEquals("auto_connect_glasses_on_start", AutoConnectGlassesSetting.KEY_AUTO_CONNECT_GLASSES)
        // 명시적 false 문자열도 OFF 로 읽는다
        store.putString(AutoConnectGlassesSetting.KEY_AUTO_CONNECT_GLASSES, "false")
        assertFalse(AutoConnectGlassesSetting.load(store))
        store.putString(AutoConnectGlassesSetting.KEY_AUTO_CONNECT_GLASSES, "on")
        assertTrue(AutoConnectGlassesSetting.load(store))
    }

    // ── 2. 기본 ON — 앱 실행 시 자동 연결 1회 (중복 0건) ──────────────────────

    @Test
    fun `기본 ON 이면 앱 실행 시 자동 연결이 정확히 1회 호출되고 onCreate 와 onResume 중복 호출은 0건이다`() {
        val sim = AppStartSim(settingOn = true)
        // onCreate → onResume → (화면 복귀) onResume 세 번 불려도
        sim.onActivityStarted()
        sim.onActivityStarted()
        sim.onActivityStarted()
        assertEquals(1, sim.startedCount)
        assertTrue(sim.streaming)
        assertFalse(sim.exceptionThrown)
        // 안내 토스트는 자동 연결 시작 1회만("안경 자동 연결 중…")
        assertEquals(1, sim.noticeCount)
        assertEquals("복제 방지 가드가 세션당 1회", AutoConnectPolicy.Decision.SKIP_ALREADY_ATTEMPTED,
            AutoConnectPolicy.decide(true, false, true, true, true))
    }

    @Test
    fun `이미 스트리밍 중이면 자동 연결을 다시 호출하지 않는다`() {
        assertEquals(AutoConnectPolicy.Decision.SKIP_ALREADY_STREAMING,
            AutoConnectPolicy.decide(settingOn = true, streaming = true, alreadyAttemptedThisSession = false,
                permissionsGranted = true, bluetoothOn = true))
        val sim = AppStartSim(settingOn = true)
        sim.streaming = true
        sim.onActivityStarted()
        assertEquals(0, sim.startedCount)
        assertFalse(sim.attempted)
    }

    // ── 3. OFF — 호출 0건 ────────────────────────────────────────────────────

    @Test
    fun `설정 OFF 면 앱을 여러 번 열어도 자동 연결 호출 0건이다`() {
        val sim = AppStartSim(settingOn = false)
        sim.onActivityStarted()
        sim.onActivityStarted()
        assertEquals(0, sim.startedCount)
        assertEquals(0, sim.noticeCount)
        assertFalse(sim.streaming)
        assertFalse(sim.exceptionThrown)
        assertEquals(AutoConnectPolicy.Decision.SKIP_SETTING_OFF,
            AutoConnectPolicy.decide(false, false, false, true, true))
    }

    // ── 4. 권한 미허용 · BT OFF · 페어링 없음 — 예외 없이 안전 ────────────────

    @Test
    fun `블루투스 권한이 없으면 예외 없이 건너뛰고 안내는 1회만 띄운다`() {
        val sim = AppStartSim(settingOn = true, permissionsGranted = false)
        sim.onActivityStarted()
        sim.onActivityStarted()
        sim.onActivityStarted()
        assertEquals(0, sim.startedCount)
        assertFalse(sim.exceptionThrown)
        assertEquals(1, sim.noticeCount)
        assertEquals(AutoConnectPolicy.TOAST_NO_PERMISSION, AutoConnectPolicy.noticeFor(
            AutoConnectPolicy.Decision.SKIP_NO_PERMISSION, hasPairedGlasses = true, noticeShownThisSession = false))
        assertNull(AutoConnectPolicy.noticeFor(
            AutoConnectPolicy.Decision.SKIP_NO_PERMISSION, hasPairedGlasses = true, noticeShownThisSession = true))
    }

    @Test
    fun `블루투스가 꺼져 있으면 예외 없이 건너뛰고 1회만 안내한다`() {
        val sim = AppStartSim(settingOn = true, bluetoothOn = false)
        sim.onActivityStarted()
        sim.onActivityStarted()
        assertEquals(0, sim.startedCount)
        assertFalse(sim.exceptionThrown)
        assertEquals(1, sim.noticeCount)
        assertEquals(AutoConnectPolicy.TOAST_BLUETOOTH_OFF, AutoConnectPolicy.noticeFor(
            AutoConnectPolicy.Decision.SKIP_BLUETOOTH_OFF, hasPairedGlasses = true, noticeShownThisSession = false))
    }

    @Test
    fun `페어링된 안경이 없으면 연결을 시도하지 않고 안내만 1회 띄운다`() {
        val sim = AppStartSim(settingOn = true, hasPairedGlasses = false)
        sim.onActivityStarted()
        sim.onActivityStarted()
        assertEquals(0, sim.startedCount)
        assertFalse(sim.exceptionThrown)
        assertEquals(1, sim.noticeCount)
        assertEquals(AutoConnectPolicy.TOAST_NO_PAIRED_GLASSES, AutoConnectPolicy.noticeFor(
            AutoConnectPolicy.Decision.ATTEMPT, hasPairedGlasses = false))
        assertEquals(AutoConnectPolicy.TOAST_AUTO_CONNECT, AutoConnectPolicy.noticeFor(
            AutoConnectPolicy.Decision.ATTEMPT, hasPairedGlasses = true))
    }

    // ── 5. 정책 우선순위 · 안전성 (모든 조합 예외 0건) ──────────────────────────

    @Test
    fun `정책은 모든 입력 조합에서 예외 없이 결정을 돌려준다`() {
        var n = 0
        for (a in listOf(true, false)) for (b in listOf(true, false)) for (c in listOf(true, false))
            for (d in listOf(true, false)) for (e in listOf(true, false)) {
                val dec = AutoConnectPolicy.decide(a, b, c, d, e)
                n++
                // ATTEMPT 는 설정 ON · 미시도 · 스트리밍 아님 · 권한 OK · BT ON 일 때만
                assertEquals(a && !c && !b && d && e, dec == AutoConnectPolicy.Decision.ATTEMPT)
            }
        assertEquals(32, n)
        assertTrue(AutoConnectPolicy.isAutoConnected(AutoConnectPolicy.Decision.ATTEMPT, true))
        assertFalse(AutoConnectPolicy.isAutoConnected(AutoConnectPolicy.Decision.SKIP_SETTING_OFF, true))
        assertEquals(AutoConnectPolicy.Decision.SKIP_ALREADY_ATTEMPTED,
            AutoConnectPolicy.decide(true, false, true, false, false))
    }
}
