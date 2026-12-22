package com.rokid.hud.glasses

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.4.2 안경 테스트 — 전용 UUID 우선 연결 순서(전용 secure→insecure→공용 secure→insecure→channel1),
 * 모든 시도 3초 핸드셰이크, 기기별 실패 사유 로그, 로키드 이름 기기 건너뛰고 폰 우선, 상시 대기 소켓 전용 UUID.
 */
class V642GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val bt by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    @Test
    fun `V642_1 안경은 전용UUID secure_insecure 다음 공용UUID secure_insecure 다음 channel 1 순서로 시도한다`() {
        assertTrue(bt.contains("ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(bt.contains("ProtocolConstants.LEGACY_SPP_UUID"))
        val i1 = bt.indexOf("\"전용UUID secure\"")
        val i2 = bt.indexOf("\"전용UUID insecure\"")
        val i3 = bt.indexOf("\"공용UUID secure\"")
        val i4 = bt.indexOf("\"공용UUID insecure\"")
        val i5 = bt.indexOf("\"channel 1 fallback\"")
        assertTrue("5개 시도 라벨 순서", listOf(i1, i2, i3, i4, i5).all { it >= 0 })
        assertTrue("전용 secure < 전용 insecure", i1 < i2)
        assertTrue("전용 insecure < 공용 secure", i2 < i3)
        assertTrue("공용 secure < 공용 insecure", i3 < i4)
        assertTrue("공용 insecure < channel 1", i4 < i5)
        // 전용 UUID 로 두 소켓을 만든다
        assertTrue(bt.contains("createRfcommSocketToServiceRecord(SPP_UUID)"))
        assertTrue(bt.contains("createInsecureRfcommSocketToServiceRecord(SPP_UUID)"))
        assertTrue(bt.contains("createRfcommSocketToServiceRecord(LEGACY_SPP_UUID)"))
        assertTrue(bt.contains("createInsecureRfcommSocketToServiceRecord(LEGACY_SPP_UUID)"))
    }

    @Test
    fun `V642_2 모든 시도는 3초 핸드셰이크를 통과해야 하고 무응답이면 닫고 다음으로 넘어가며 기기별 실패 이유를 남긴다`() {
        // awaitHandshake 는 시도 루프 안에서 매번 불린다
        val tryBlock = bt.substringAfter("private fun tryConnect(device: BluetoothDevice): HandshakenSocket?")
            .substringBefore("private fun awaitHandshake(")
        assertTrue(tryBlock.contains("val pending = awaitHandshake(r)"))
        assertTrue(tryBlock.contains("if (pending == null)"))
        assertTrue(tryBlock.contains("try { s.close() } catch (_: Exception) {}"))
        assertTrue(tryBlock.contains("continue"))
        // 기기별 실패 이유 로그
        assertTrue(bt.contains("lastFailureReason"))
        assertTrue(bt.contains("기기 연결 실패"))
        assertTrue(bt.contains("모든 UUID·channel 1 시도 실패"))
    }

    @Test
    fun `V642_3 본드 기기는 로키드 이름 기기를 건너뛰고 폰 0x200 을 먼저 시도한다`() {
        assertTrue(bt.contains("SppLinkPolicy.orderBondedDevices(infos)"))
        assertTrue(bt.contains("SppLinkPolicy.BondedDeviceInfo"))
        assertTrue(bt.contains("건너뜀(로키드 이름 기기"))
        // 옛 majorDeviceClass 0x200 직접 필터가 정책으로 대체됐다
        assertFalse(bt.contains("d.bluetoothClass?.majorDeviceClass == 0x200\n        }"))
        // 상시 대기 서버도 전용 UUID 를 먼저 연다
        val standby = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BtStandbyService.kt").readText()
        assertTrue(standby.contains("ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(standby.contains("ProtocolConstants.LEGACY_SPP_UUID"))
        val iDed = standby.indexOf("open(SPP_UUID, SERVICE_NAME)")
        val iLeg = standby.indexOf("open(LEGACY_SPP_UUID")
        assertTrue(iDed >= 0 && iLeg > iDed)
        assertTrue(standby.contains("BOND_BONDED"))
    }

    @Test
    fun `V642_4 안경 480x640·320x480 HUD 겹침 0px 는 그대로다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            assertTrue(HudRenderPolicy.tripleLinkBadgeNoOverlap(w, h))
        }
    }
}
