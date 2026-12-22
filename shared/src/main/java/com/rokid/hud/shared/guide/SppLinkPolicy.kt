package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.ProtocolConstants
import java.util.UUID

/**
 * v6.4.2: **안경 ↔ 폰 BT SPP 연결 정책** (순수 Kotlin, JVM 테스트 대상).
 *
 * 실기기 v6.4.1 제보: 폰은 `안경 대기 (0대)`(clients.size == 0), 안경은 소켓을 열었으나 3초 안에
 * 폰의 `hello_ack` JSON 이 0바이트 — 공용 표준 SPP UUID(`00001101`)로 연 폰 서버에 안경 연결이
 * 닿지 않았다. 그래서
 *  1) 전용 UUID [ProtocolConstants.BALNI_NAV_UUID] 를 신설하고 안경은
 *     **전용 secure → 전용 insecure → 공용 secure → 공용 insecure → channel 1 fallback** 순서로 시도한다.
 *  2) 폰은 본드된 기기 중 **저장 MAC 일치 OR 이름에 Rokid/로키드/Glasses** 인 안경만 수용한다.
 *  3) 폰 화면 `안경전송 0대` 줄에 서버 상태·수락/거부 카운터·마지막 거부 사유를 함께 보여 준다.
 */
object SppLinkPolicy {

    val DEDICATED_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID
    val LEGACY_UUID: UUID = ProtocolConstants.LEGACY_SPP_UUID

    /** 안경이 기기 하나에 시도하는 RFCOMM 방식 */
    enum class Transport { SECURE, INSECURE, CHANNEL1 }

    /** 한 번의 연결 시도 — 전용 UUID 인지, 어떤 소켓인지, 로그 라벨 */
    data class Attempt(val dedicatedUuid: Boolean, val transport: Transport, val label: String)

    /**
     * v6.4.2 안경 연결 시도 순서 — 전용 UUID 를 먼저, 공용 00001101 은 구버전 호환으로 뒤에,
     * 마지막에 channel 1 fallback. 모든 시도는 3초 핸드셰이크를 통과해야만 연결 확정이다.
     */
    fun glassesAttemptOrder(): List<Attempt> = listOf(
        Attempt(true, Transport.SECURE, "전용UUID secure"),
        Attempt(true, Transport.INSECURE, "전용UUID insecure"),
        Attempt(false, Transport.SECURE, "공용UUID secure"),
        Attempt(false, Transport.INSECURE, "공용UUID insecure"),
        Attempt(false, Transport.CHANNEL1, "channel 1 fallback")
    )

    /** 폰 서버의 연결 상대 판정 결과 */
    enum class Trust(val allowed: Boolean, val rejectLabel: String) {
        ALLOW_SAVED_MAC(true, ""),
        ALLOW_ROKID_NAME(true, ""),
        /** 저장된 안경 MAC 이 아직 없는 첫 연결 — 본드된 기기면 기존처럼 허용 */
        ALLOW_BONDED_FIRST(true, ""),
        DENY_NOT_BONDED(false, "미본딩"),
        DENY_NO_ADDRESS(false, "주소없음"),
        DENY_MAC_MISMATCH(false, "MAC불일치")
    }

    private val MAC_REGEX = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")

    fun isValidMac(addr: String?): Boolean = !addr.isNullOrBlank() && MAC_REGEX.matches(addr)

    /** 안경(로키드) 기기 이름인지 — 이름에 Rokid / 로키드 / Glasses 포함(대소문자 무시). */
    fun isGlassesName(name: String?): Boolean {
        val n = name?.trim()?.lowercase().orEmpty()
        if (n.isEmpty()) return false
        return n.contains("rokid") || n.contains("로키드") || n.contains("glasses") || n.contains("글래스")
    }

    /**
     * v6.4.2 신뢰 판정:
     * 본드되지 않았으면 거부 → 저장 MAC 과 일치하면 허용 → 이름이 Rokid/로키드/Glasses 면 허용(새 MAC 저장)
     * → 저장 MAC 이 아직 없으면 본드된 첫 연결로 허용 → 그 밖의 MAC 불일치는 거부.
     */
    fun trust(bonded: Boolean, address: String?, savedMac: String?, deviceName: String?): Trust {
        if (!bonded) return Trust.DENY_NOT_BONDED
        if (address.isNullOrBlank()) return Trust.DENY_NO_ADDRESS
        if (isValidMac(savedMac) && address.equals(savedMac, ignoreCase = true)) return Trust.ALLOW_SAVED_MAC
        if (isGlassesName(deviceName)) return Trust.ALLOW_ROKID_NAME
        if (!isValidMac(savedMac)) return Trust.ALLOW_BONDED_FIRST
        return Trust.DENY_MAC_MISMATCH
    }

    /**
     * 폰 화면 `안경전송 0대` 때 함께 보여 줄 서버 진단 한 줄.
     * 예: `서버 OK(전용UUID) · 수락0/거부0` / `서버 OK(전용UUID) · 수락0/거부1 · 거부:MAC불일치`
     */
    fun linkDiagnostics(
        dedicatedListening: Boolean,
        legacyListening: Boolean,
        accepts: Int,
        rejects: Int,
        lastReject: String
    ): String {
        val server = when {
            dedicatedListening -> "서버 OK(전용UUID)"
            legacyListening -> "서버 OK(공용UUID만)"
            else -> "서버 실패"
        }
        val base = "$server · 수락${accepts.coerceAtLeast(0)}/거부${rejects.coerceAtLeast(0)}"
        return if (rejects > 0 && lastReject.isNotBlank()) "$base · 거부:$lastReject" else base
    }

    /** 안경 `getBondedDevices()` 정렬용 기기 정보 */
    data class BondedDeviceInfo(val name: String, val majorClass: Int)

    const val PHONE_MAJOR_CLASS = 0x200

    /**
     * v6.4.2 본드 기기 시도 순서(인덱스 목록):
     * 폰(`majorDeviceClass == 0x200`)이면서 이름이 안경(로키드)이 아닌 기기를 맨 앞에,
     * 그다음 이름이 안경이 아닌 기기, 이름에 Rokid/로키드가 든 기기는 다른 기기가 있을 때는 건너뛴다.
     */
    fun orderBondedDevices(infos: List<BondedDeviceInfo>): List<Int> {
        val glassesNamed = infos.indices.filter { isGlassesName(infos[it].name) }
        val phones = infos.indices.filter { it !in glassesNamed && infos[it].majorClass == PHONE_MAJOR_CLASS }
        val others = infos.indices.filter { it !in glassesNamed && it !in phones }
        val ordered = phones + others
        return if (ordered.isNotEmpty()) ordered else glassesNamed
    }
}
