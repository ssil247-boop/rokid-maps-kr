package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.5 안경 테스트 — v0.75 에서 순정 내비 알림 연동(미러) HUD 를 전부 삭제했다.
 * 남은 것은 **v6.4.2 전용 SPP UUID 우선 연결 순서**(보존 항목)와 미러 HUD 잔여물이 없다는 확인이다.
 */
class V65GlassesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val hudPolicy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }
    private val hudState by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }

    @Test
    fun `V65G_1 v0_75 순정 내비 연동 미러 HUD 잔여물이 없다`() {
        assertFalse("HudState 미러 필드", hudState.contains("mirrorMode"))
        assertFalse("BluetoothClient 미러 매핑", btClient.contains("mirrorMode = parsed.msg.mirrorMode"))
        assertFalse("HudView 미러 레이아웃", hudView.contains("drawMirrorLayout"))
        assertFalse("HudRenderPolicy 미러 정책", hudPolicy.contains("fun mirrorHudActive"))
        assertFalse("미러 전용 문자열", hudView.contains("mirrorChipText"))
    }

    @Test
    fun `V65G_5 v6_4_2 전용 SPP UUID 우선 연결 순서는 그대로다`() {
        assertTrue(btClient.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(btClient.contains("SppLinkPolicy.orderBondedDevices("))
        assertTrue(btClient.contains("hello_ack"))
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", com.rokid.hud.shared.protocol.ProtocolConstants.BALNI_NAV_UUID.toString())
    }
}
