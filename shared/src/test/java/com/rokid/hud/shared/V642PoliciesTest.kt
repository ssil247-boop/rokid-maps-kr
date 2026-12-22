package com.rokid.hud.shared

import com.rokid.hud.shared.guide.SppLinkPolicy
import com.rokid.hud.shared.protocol.ProtocolConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.4.2 공유 정책 테스트 — 전용 BT SPP UUID(`BALNI_NAV_UUID`) · 안경 연결 시도 순서 ·
 * 폰 서버 신뢰 판정(MAC 일치 OR Rokid 이름) · 0대 진단 문구 · 본드 기기 정렬.
 */
class V642PoliciesTest {

    @Test
    fun `V642_1 전용 SPP UUID 는 표준 00001101 과 다른 고정 값이고 shared 상수에 있다`() {
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", ProtocolConstants.BALNI_NAV_UUID.toString())
        assertEquals("00001101-0000-1000-8000-00805f9b34fb", ProtocolConstants.LEGACY_SPP_UUID.toString().lowercase())
        assertNotEquals(ProtocolConstants.BALNI_NAV_UUID, ProtocolConstants.LEGACY_SPP_UUID)
        assertEquals(ProtocolConstants.BALNI_NAV_UUID, SppLinkPolicy.DEDICATED_UUID)
        assertEquals(ProtocolConstants.LEGACY_SPP_UUID, SppLinkPolicy.LEGACY_UUID)
    }

    @Test
    fun `V642_2 안경 연결 순서는 전용UUID secure_insecure 다음 공용UUID secure_insecure 다음 channel 1 이다`() {
        val order = SppLinkPolicy.glassesAttemptOrder()
        assertEquals(5, order.size)
        assertEquals(listOf("전용UUID secure", "전용UUID insecure", "공용UUID secure", "공용UUID insecure", "channel 1 fallback"), order.map { it.label })
        // 전용 UUID 를 먼저, 공용은 뒤에 — 전용 두 시도가 모두 공용보다 앞선다
        val lastDedicated = order.indexOfLast { it.dedicatedUuid }
        val firstLegacy = order.indexOfFirst { !it.dedicatedUuid }
        assertTrue(lastDedicated < firstLegacy)
        assertEquals(SppLinkPolicy.Transport.CHANNEL1, order.last().transport)
        // secure 가 insecure 보다 먼저
        assertEquals(SppLinkPolicy.Transport.SECURE, order[0].transport)
        assertEquals(SppLinkPolicy.Transport.INSECURE, order[1].transport)
        assertEquals(SppLinkPolicy.Transport.SECURE, order[2].transport)
        assertEquals(SppLinkPolicy.Transport.INSECURE, order[3].transport)
    }

    @Test
    fun `V642_3 폰 신뢰 판정은 본드 가기 저장 MAC 일치 또는 Rokid_로키드_Glasses 이름이면 허용하고 그 밖은 사유를 남긴다`() {
        val saved = "AA:BB:CC:DD:EE:01"
        // 저장 MAC 일치
        assertEquals(SppLinkPolicy.Trust.ALLOW_SAVED_MAC, SppLinkPolicy.trust(true, saved, saved, "Galaxy S26"))
        assertEquals(SppLinkPolicy.Trust.ALLOW_SAVED_MAC, SppLinkPolicy.trust(true, saved.lowercase(), saved, null))
        // MAC 이 바뀌어도 이름이 Rokid/로키드/Glasses 면 허용(새 MAC 저장)
        assertEquals(SppLinkPolicy.Trust.ALLOW_ROKID_NAME, SppLinkPolicy.trust(true, "11:22:33:44:55:66", saved, "Rokid Glasses"))
        assertEquals(SppLinkPolicy.Trust.ALLOW_ROKID_NAME, SppLinkPolicy.trust(true, "11:22:33:44:55:66", saved, "로키드 안경"))
        assertEquals(SppLinkPolicy.Trust.ALLOW_ROKID_NAME, SppLinkPolicy.trust(true, "11:22:33:44:55:66", saved, "Smart Glasses"))
        assertTrue(SppLinkPolicy.Trust.ALLOW_ROKID_NAME.allowed)
        // 저장 MAC 이 있고 이름도 안경이 아닌 다른 MAC — 거부 + 사유
        assertEquals(SppLinkPolicy.Trust.DENY_MAC_MISMATCH, SppLinkPolicy.trust(true, "11:22:33:44:55:66", saved, "Galaxy S26"))
        assertFalse(SppLinkPolicy.Trust.DENY_MAC_MISMATCH.allowed)
        assertEquals("MAC불일치", SppLinkPolicy.Trust.DENY_MAC_MISMATCH.rejectLabel)
        // 미본딩 거부
        assertEquals(SppLinkPolicy.Trust.DENY_NOT_BONDED, SppLinkPolicy.trust(false, saved, saved, "Rokid Glasses"))
        assertEquals("미본딩", SppLinkPolicy.Trust.DENY_NOT_BONDED.rejectLabel)
        // 주소 없음 거부
        assertEquals(SppLinkPolicy.Trust.DENY_NO_ADDRESS, SppLinkPolicy.trust(true, "", saved, "Rokid Glasses"))
        assertEquals("주소없음", SppLinkPolicy.Trust.DENY_NO_ADDRESS.rejectLabel)
        // 저장 MAC 이 아직 없는 첫 연결 — 본드된 기기면 허용(기존 동작 유지)
        assertEquals(SppLinkPolicy.Trust.ALLOW_BONDED_FIRST, SppLinkPolicy.trust(true, "11:22:33:44:55:66", "", "Galaxy S26"))
        assertEquals(SppLinkPolicy.Trust.ALLOW_BONDED_FIRST, SppLinkPolicy.trust(true, "11:22:33:44:55:66", "invalid", null))
        assertTrue(SppLinkPolicy.Trust.ALLOW_BONDED_FIRST.allowed)
        // 이름 판별
        assertTrue(SppLinkPolicy.isGlassesName("Rokid"))
        assertTrue(SppLinkPolicy.isGlassesName("로키드 내비"))
        assertTrue(SppLinkPolicy.isGlassesName("glasses"))
        assertFalse(SppLinkPolicy.isGlassesName("Galaxy S26"))
        assertFalse(SppLinkPolicy.isGlassesName(null))
    }

    @Test
    fun `V642_4 0대 진단 문구는 서버 상태와 수락_거부 카운터와 마지막 거부 사유를 보여준다`() {
        assertEquals(
            "서버 OK(전용UUID) · 수락0/거부0",
            SppLinkPolicy.linkDiagnostics(true, true, 0, 0, "")
        )
        assertEquals(
            "서버 OK(전용UUID) · 수락0/거부2 · 거부:MAC불일치",
            SppLinkPolicy.linkDiagnostics(true, false, 0, 2, "MAC불일치")
        )
        assertEquals(
            "서버 OK(공용UUID만) · 수락0/거부0",
            SppLinkPolicy.linkDiagnostics(false, true, 0, 0, "")
        )
        assertEquals(
            "서버 실패 · 수락0/거부0",
            SppLinkPolicy.linkDiagnostics(false, false, 0, 0, "")
        )
        // 거부가 0이면 사유가 남아 있어도 표시하지 않는다
        assertEquals(
            "서버 OK(전용UUID) · 수락1/거부0",
            SppLinkPolicy.linkDiagnostics(true, true, 1, 0, "MAC불일치")
        )
    }

    @Test
    fun `V642_5 본드 기기 정렬은 폰 0x200 을 먼저 로키드 이름 기기는 뒤로 미룬다`() {
        val infos = listOf(
            SppLinkPolicy.BondedDeviceInfo("Rokid Glasses", 0x200),
            SppLinkPolicy.BondedDeviceInfo("Galaxy S26", 0x200),
            SppLinkPolicy.BondedDeviceInfo("카스테레오", 0x240)
        )
        val order = SppLinkPolicy.orderBondedDevices(infos)
        // 로키드 이름 기기는 건너뛰고 폰(0x200) → 그 밖 기기 순
        assertEquals(listOf(1, 2), order)
        // 로키드 이름 기기밖에 없으면 그 기기라도 시도한다
        assertEquals(listOf(0), SppLinkPolicy.orderBondedDevices(listOf(infos[0])))
        // 폰 클래스가 여럿이면 모두 폰이 먼저
        val two = listOf(
            SppLinkPolicy.BondedDeviceInfo("기타", 0x240),
            SppLinkPolicy.BondedDeviceInfo("Phone A", 0x200),
            SppLinkPolicy.BondedDeviceInfo("Phone B", 0x200)
        )
        assertEquals(listOf(1, 2, 0), SppLinkPolicy.orderBondedDevices(two))
        assertEquals(0x200, SppLinkPolicy.PHONE_MAJOR_CLASS)
    }
}
