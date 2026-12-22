package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.7 안경 테스트 — **안경 상시 Bluetooth 대기(부팅 자동 시작 + 배터리 안전장치)** ·
 * 차선 요약 라벨을 강조 후 셀 기준으로 계산 · 매니페스트/소스 계약.
 */
class V57GlassesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val manifest by lazy { repoFile("glasses/src/main/AndroidManifest.xml").readText() }
    private val standbyService by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BtStandbyService.kt").readText() }
    private val bootReceiver by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BootReceiver.kt").readText() }
    private val standbySetting by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/StandbySetting.kt").readText() }
    private val controller by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudWakeController.kt").readText() }
    private val activity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    // ── 1. 정책 (순수 규칙) ──────────────────────────────────────────────────

    @Test
    fun `상시 대기 정책 — 설정 ON 일 때만 부팅 시작·연결 시 깨우기, OFF 면 중지`() {
        assertTrue(StandbyPolicy.shouldStartOnBoot(true))
        assertFalse(StandbyPolicy.shouldStartOnBoot(false))
        assertTrue(StandbyPolicy.shouldWakeHud(true, true))
        assertFalse(StandbyPolicy.shouldWakeHud(false, true))
        assertFalse(StandbyPolicy.shouldWakeHud(true, false))
        assertTrue(StandbyPolicy.shouldStop(false))
        assertFalse(StandbyPolicy.shouldStop(true))
        // 깨우기 WakeLock 타임아웃은 기존 2.5초 상한만 쓴다
        assertEquals(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS, StandbyPolicy.wakeLockTimeoutMs())
        assertTrue(StandbyPolicy.wakeLockTimeoutMs() in 1..3_000)
    }

    @Test
    fun `상시 대기 설정 기본값은 ON 이다`() {
        assertTrue(StandbySetting.DEFAULT_ENABLED)
        assertTrue(standbySetting.contains("const val DEFAULT_ENABLED = true"))
        assertTrue(standbySetting.contains("fun isEnabled("))
        assertTrue(standbySetting.contains("fun setEnabled("))
        assertTrue(standbySetting.contains("BtStandbyService.start(context)"))
        assertTrue(standbySetting.contains("BtStandbyService.stop(context)"))
    }

    // ── 2. 안경 자동 실행 배선 ────────────────────────────────────────────────

    @Test
    fun `부팅 수신기는 BOOT_COMPLETED 에서 설정 ON 일 때만 대기 서비스를 시작한다`() {
        assertTrue(bootReceiver.contains("Intent.ACTION_BOOT_COMPLETED"))
        assertTrue(bootReceiver.contains("StandbyPolicy.shouldStartOnBoot(enabled)"))
        assertTrue(bootReceiver.contains("BtStandbyService.start(context)"))
        // OFF 면 시작하지 않고 반환
        val bootIdx = bootReceiver.indexOf("StandbyPolicy.shouldStartOnBoot")
        assertTrue(bootReceiver.substring(bootIdx, bootIdx + 160).contains("return"))
        // receiver 는 BOOT_COMPLETED 인텐트 필터 + 설정 ON 확인 후에만 시작
        assertTrue(manifest.contains("android:name=\".BootReceiver\""))
        assertTrue(manifest.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(manifest.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
        // Android 14+ 전경 서비스 권한
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE"))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE"))
        // 서비스 등록: connectedDevice 타입 · exported=false
        val svcIdx = manifest.indexOf("android:name=\".BtStandbyService\"")
        assertTrue(svcIdx >= 0)
        val svcBlock = manifest.substring(svcIdx, minOf(manifest.length, svcIdx + 220))
        assertTrue(svcBlock.contains("android:exported=\"false\""))
        assertTrue(svcBlock.contains("android:foregroundServiceType=\"connectedDevice\""))
    }

    @Test
    fun `대기 서비스는 순수 accept 하나와 연결 순간의 짧은 WakeLock 만 쓴다`() {
        assertTrue(standbyService.contains("FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE"))
        assertTrue(standbyService.contains("socket.accept()"))
        assertTrue(standbyService.contains("ServiceCompat.startForeground("))
        // 연결 순간에만 기존 HudWakeController 로 짧게 잡고 finally 에서 즉시 해제
        assertTrue(standbyService.contains("HudWakeController.wakeBrieflyForService(applicationContext)"))
        assertTrue(controller.contains("fun wakeBrieflyForService("))
        assertTrue(controller.contains("partial.acquire(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS)"))
        assertTrue(controller.contains("finally"))
        // 대기 중 상시 WakeLock 절대 금지 — 서비스가 직접 acquire() 하지 않는다
        assertFalse(standbyService.contains("newWakeLock("))
        assertFalse(standbyService.contains("PARTIAL_WAKE_LOCK"))
        // GPS · 카메라 · 화면 켜기 · 무한 재연결 루프 금지
        assertFalse(standbyService.contains("LocationManager"))
        assertFalse(standbyService.contains("FusedLocation"))
        assertFalse(standbyService.contains("Camera"))
        assertFalse(standbyService.contains("FLAG_KEEP_SCREEN_ON"))
        assertFalse(standbyService.contains("setTurnScreenOn"))
        assertFalse(standbyService.contains("createRfcommSocket"))
        assertFalse(standbyService.contains("connectLoop"))
        // 무한 루프가 아니라 Bluetooth 상태 변경(ACTION_STATE_CHANGED) 때만 소켓을 다시 연다
        assertTrue(standbyService.contains("BluetoothAdapter.ACTION_STATE_CHANGED"))
        // 전경 알림은 조용한 최소 중요도 채널
        assertTrue(standbyService.contains("IMPORTANCE_MIN"))
        assertTrue(standbyService.contains("setSilent(true)"))
        // v6.4.2: 폰 HudStreamingService 와 같은 전용 SPP UUID(BALNI_NAV_UUID) 로 대기 + 구버전 공용 UUID 병렬
        assertTrue(standbyService.contains("ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(standbyService.contains("ProtocolConstants.LEGACY_SPP_UUID"))
    }

    @Test
    fun `설정 OFF 는 폰에서 내려오면 대기 서비스를 멈추고, 앱 실행 시에도 대기 서비스를 올린다`() {
        assertTrue(btClient.contains("parsed.msg.glassesStandby"))
        assertTrue(btClient.contains("StandbySetting.apply(ctx, want)"))
        assertTrue(btClient.contains("BtStandbyService.start(ctx)"))
        assertTrue(activity.contains("StandbySetting.isEnabled(this) && !BtStandbyService.isRunning()"))
        assertTrue(activity.contains("BtStandbyService.start(this)"))
        // OFF 가 내려오면 서비스가 스스로 멈춘다
        assertTrue(standbyService.contains("StandbyPolicy.shouldStop(StandbySetting.isEnabled(this))"))
        assertTrue(standbyService.contains("stopSelf()"))
    }

    // ── 3. 차선 요약 라벨 — 강조 후 셀 기준 ──────────────────────────────────

    @Test
    fun `차선 요약 라벨은 강조 후 셀 기준으로 계산한다`() {
        // 우회전 안내인데 셀은 [L,L,-,-] (엇갈린 경우) → 강조할 셀이 없어 라벨을 띄우지 않는다
        assertEquals("", HudRenderPolicy.tripleLaneSummaryLabel("L,L,-,-", "right"))
        // 우회전 안내 + [S,S,R,R] → 오른쪽 2개 차로 (겸용 셀 SR 은 R 만 강조)
        assertEquals("오른쪽 2개 차로", HudRenderPolicy.tripleLaneSummaryLabel("S,S,R,R", "right"))
        assertEquals("오른쪽 1개 차로", HudRenderPolicy.tripleLaneSummaryLabel("S,S,S,SR", "right"))
        // 직진 안내 — 겸용 SR 도 S 만 남아 모든 차로 직진
        assertEquals("모든 차로 직진", HudRenderPolicy.tripleLaneSummaryLabel("S,S,S,SR", "straight"))
        // 좌회전 자료 없을 때 기본값 L,-,-,- → 왼쪽 1개 차로
        assertEquals("왼쪽 1개 차로", HudRenderPolicy.tripleLaneSummaryLabel("L,-,-,-", "left"))
        // 방향 미지정이면 기존 동작 유지
        assertEquals("왼쪽 2개 차로", HudRenderPolicy.tripleLaneSummaryLabel("L,L,-,-"))
    }
}
