package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.SettingsMessage
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.20: 지도 표시 방식 설정이 프로토콜(settings 메시지)로 폰 → 안경에 그대로 전달되는지 검증.
 */
class MapStyleSettingsCodecTest {

    @Test
    fun settingsRoundTripCarriesRouteHudMapStyle() {
        val encoded = ProtocolCodec.encodeSettings(
            SettingsMessage(ttsEnabled = true, mapStyle = "route_hud")
        )
        val parsed = ProtocolCodec.decode(encoded)
        assertEquals(true, parsed is ParsedMessage.Settings)
        assertEquals("route_hud", (parsed as ParsedMessage.Settings).msg.mapStyle)
    }

    @Test
    fun settingsDefaultMapStyleIsRoadForBackwardCompatibility() {
        val encoded = ProtocolCodec.encodeSettings(SettingsMessage(ttsEnabled = false))
        val parsed = ProtocolCodec.decode(encoded) as ParsedMessage.Settings
        assertEquals("road", parsed.msg.mapStyle)
        // 기존 v2.19 이하 폰이 보내는 mapStyle 없는 메시지도 도로 단선 지도로 읽는다.
        val legacy = """{"t":"settings","ttsEnabled":true,"mapStyle_absent":true}"""
        assertEquals("road", (ProtocolCodec.decode(legacy) as ParsedMessage.Settings).msg.mapStyle)
    }
}
