package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.HudAdaptivePolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.SettingsMessage
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.2 공용 정책 테스트 — AR 화살표 조기 표시(7.0초/80~220m/0.5초 예측), TTS 우선순위 매처 보강,
 * 프로토콜 신규 필드(폰 배터리 `pbat`, 폰 TTS 발화 중 `ptts`) 왕복.
 */
class V62PoliciesTest {

    // ── 사용자 지시 2: 교차로 AR 화살표 조기 표시 ────────────────────────────
    @Test
    fun `V62_1 교차로 AR 전환은 7초 리드와 80~220m 로 넓히고 0_5초 앞선 거리로 판정한다`() {
        assertEquals(7.0, ElasticDisplayPolicy.TURN_LEAD_SEC, 1e-9)
        assertEquals(80.0, ElasticDisplayPolicy.TURN_MIN_RANGE_M, 1e-9)
        assertEquals(220.0, ElasticDisplayPolicy.TURN_MAX_RANGE_M, 1e-9)
        assertEquals(0.5, ElasticDisplayPolicy.FORWARD_PREDICT_SEC, 1e-9)
        // 정체(15km/h)·저속에서도 최소 80m 전부터 (기존 30m)
        assertEquals(80.0, ElasticDisplayPolicy.turnRangeM(15.0), 1e-9)
        assertEquals("정체 15km/h · 80m 좌회전은 표시", "left",
            ElasticDisplayPolicy.gatedManeuverForDisplay("left", 80.0, 15.0))
        // 50m 앞은 전방 예측(0.5초×15km/h≈2.1m)을 더해도 80m 안
        assertEquals("left", ElasticDisplayPolicy.gatedManeuverForDisplay("left", 50.0, 15.0))
        // 4~5km 직진 구간은 그대로 깨끗하게
        assertEquals("straight", ElasticDisplayPolicy.gatedManeuverForDisplay("left", 4500.0, 100.0))
        // 80km/h → 155.6m, 100km/h → 194.4m
        assertEquals(155.556, ElasticDisplayPolicy.turnRangeM(80.0), 0.01)
        assertEquals(194.444, ElasticDisplayPolicy.turnRangeM(100.0), 0.01)
        // 0.5초 전방 예측: 50km/h·100m → 93.06m
        assertEquals(93.055, ElasticDisplayPolicy.predictedDistM(100.0, 50.0), 0.01)
        assertTrue(ElasticDisplayPolicy.withinTurnRange(50.0, 104.1))
        assertFalse(ElasticDisplayPolicy.withinTurnRange(50.0, 104.3))
    }

    // ── TTS 우선순위 매처 보강 ───────────────────────────────────────────────
    @Test
    fun `V62_2 우선 안내 매처는 지금 바로·곧·임박만 잡고 지금은 아니라는 일반 문장을 잡지 않는다`() {
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("지금 바로 좌회전입니다."))
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("곧 우회전입니다."))
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("잠시 후 교차로입니다."))
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("곧 도착합니다."))
        assertTrue(HudAdaptivePolicy.isPriorityAnnouncement("지금 유턴입니다"))
        assertFalse(HudAdaptivePolicy.isPriorityAnnouncement("지금은 교차로가 아니라 골목입니다."))
        assertFalse(HudAdaptivePolicy.isPriorityAnnouncement("잠시 정차할 구간은 아닙니다."))
        assertFalse(HudAdaptivePolicy.isPriorityAnnouncement("약 300미터 앞 우회전입니다."))
        assertFalse(HudAdaptivePolicy.isPriorityAnnouncement(""))
    }

    // ── 프로토콜 v6.2: 폰 배터리·폰 TTS 발화 중 ─────────────────────────────
    @Test
    fun `V62_3 StateMessage 폰 배터리 잔량이 왕복하고 모르면 생략한다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 127.0, bearing = 10f, speed = 5f, accuracy = 8f,
            phoneBatteryPct = 73
        )
        val encoded = ProtocolCodec.encodeState(msg)
        assertTrue(encoded.contains("pbat"))
        val parsed = (ProtocolCodec.decode(encoded) as ParsedMessage.State).msg
        assertEquals(73, parsed.phoneBatteryPct)

        val unknown = StateMessage(37.5, 127.0, 0f, 0f, 5f)
        assertEquals(-1, unknown.phoneBatteryPct)
        assertFalse(ProtocolCodec.encodeState(unknown).contains("pbat"))
        val parsedUnknown = (ProtocolCodec.decode(ProtocolCodec.encodeState(unknown)) as ParsedMessage.State).msg
        assertEquals(-1, parsedUnknown.phoneBatteryPct)
    }

    @Test
    fun `V62_4 SettingsMessage 폰 TTS 발화 중 플래그가 왕복하고 기본은 true 이다`() {
        val base = SettingsMessage(ttsEnabled = true)
        assertTrue("기본값 true — 안경 자체 TTS 이중 발화 방지", base.phoneTtsActive)
        val encoded = ProtocolCodec.encodeSettings(base.copy(phoneTtsActive = false))
        val parsed = (ProtocolCodec.decode(encoded) as ParsedMessage.Settings).msg
        assertFalse(parsed.phoneTtsActive)
        val parsedDefault = (ProtocolCodec.decode(ProtocolCodec.encodeSettings(base)) as ParsedMessage.Settings).msg
        assertTrue(parsedDefault.phoneTtsActive)
    }
}
