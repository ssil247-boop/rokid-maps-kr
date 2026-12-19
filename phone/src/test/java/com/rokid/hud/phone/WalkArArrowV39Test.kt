package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.9 **도보 중앙 3D AR 화살표** — 폰 설정 스위치·상대 방위 계산·프로토콜·배선 테스트.
 */
class WalkArArrowV39Test {

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun `상대 방위는 목표 방위에서 진행 방위를 뺀 -180~180도이다`() {
        assertEquals(0f, WalkArArrowPolicy.relativeBearingDeg(0f, 0f), 0.001f)
        assertEquals(90f, WalkArArrowPolicy.relativeBearingDeg(90f, 0f), 0.001f)
        assertEquals(-90f, WalkArArrowPolicy.relativeBearingDeg(270f, 0f), 0.001f)
        // 350도 목표, 10도 진행 → -20도(왼쪽)
        assertEquals(-20f, WalkArArrowPolicy.relativeBearingDeg(350f, 10f), 0.001f)
        // 10도 목표, 350도 진행 → +20도(오른쪽)
        assertEquals(20f, WalkArArrowPolicy.relativeBearingDeg(10f, 350f), 0.001f)
        // 270도 목표, 90도 진행 → 180도(뒤)
        assertEquals(180f, WalkArArrowPolicy.relativeBearingDeg(270f, 90f), 0.001f)
        // 90도 목표, 270도 진행 → -180도 → 180도로 정규화
        assertEquals(180f, WalkArArrowPolicy.relativeBearingDeg(90f, 270f), 0.001f)
        // 이상한 값은 0
        assertEquals(0f, WalkArArrowPolicy.relativeBearingDeg(Float.NaN, 10f), 0.001f)
        assertEquals(0f, WalkArArrowPolicy.relativeBearingDeg(10f, Float.POSITIVE_INFINITY), 0.001f)
    }

    @Test
    fun `정면은 플러스마이너스 15도 안이고 좌우를 구분한다`() {
        assertEquals(15f, WalkArArrowPolicy.STRAIGHT_TOLERANCE_DEG, 1e-6f)
        assertTrue(WalkArArrowPolicy.isStraight(0f))
        assertTrue(WalkArArrowPolicy.isStraight(15f))
        assertTrue(WalkArArrowPolicy.isStraight(-15f))
        assertFalse(WalkArArrowPolicy.isStraight(15.1f))
        assertFalse(WalkArArrowPolicy.isStraight(-16f))
        assertFalse(WalkArArrowPolicy.isStraight(Float.NaN))
        assertEquals(0, WalkArArrowPolicy.side(10f))
        assertEquals(1, WalkArArrowPolicy.side(30f))
        assertEquals(-1, WalkArArrowPolicy.side(-30f))
    }

    @Test
    fun `AR 화살표 스위치는 기본 ON 이고 EncryptedSharedPreferences 저장소에 저장된다`() {
        val kv = MemoryStore()
        // 저장 전 기본값 ON
        assertTrue(WalkArArrowSetting.load(kv))
        assertTrue(WalkArArrowSetting.DEFAULT_ON)
        WalkArArrowSetting.save(kv, false)
        assertFalse(WalkArArrowSetting.load(kv))
        assertTrue(kv.keys().contains(WalkArArrowSetting.KEY_WALK_AR_ARROW))
        WalkArArrowSetting.save(kv, true)
        assertTrue(WalkArArrowSetting.load(kv))
        // 알 수 없는 값은 기본 ON
        kv.putString(WalkArArrowSetting.KEY_WALK_AR_ARROW, "")
        assertTrue(WalkArArrowSetting.load(kv))
    }

    @Test
    fun `프로토콜 - 설정 스위치와 상대 각도가 오간다`() {
        val settings = com.rokid.hud.shared.protocol.ProtocolCodec.encodeSettings(
            com.rokid.hud.shared.protocol.SettingsMessage(ttsEnabled = true, walkArArrow = false)
        )
        assertTrue(settings.contains("\"walkAr\":false"))
        val decS = com.rokid.hud.shared.protocol.ProtocolCodec.decode(settings)
        assertFalse((decS as com.rokid.hud.shared.protocol.ParsedMessage.Settings).msg.walkArArrow)
        // 스위치 필드가 없는 구버전 설정은 기본 ON
        val legacySettings = """{"t":"settings","ttsEnabled":true}"""
        val legacy = com.rokid.hud.shared.protocol.ProtocolCodec.decode(legacySettings)
        assertTrue((legacy as com.rokid.hud.shared.protocol.ParsedMessage.Settings).msg.walkArArrow)

        val state = com.rokid.hud.shared.protocol.ProtocolCodec.encodeState(
            com.rokid.hud.shared.protocol.StateMessage(
                37.5, 127.0, 90f, 1.1f, 5f,
                walkArActive = true, walkArRelativeBearing = -22.5f
            )
        )
        assertTrue(state.contains("\"wkArA\":true"))
        assertTrue(state.contains("\"wkArB\":-22.5"))
        val decState = com.rokid.hud.shared.protocol.ProtocolCodec.decode(state)
            as com.rokid.hud.shared.protocol.ParsedMessage.State
        assertTrue(decState.msg.walkArActive)
        assertEquals(-22.5f, decState.msg.walkArRelativeBearing, 0.001f)
        // 기본값이면 필드를 싣지 않는다
        val plain = com.rokid.hud.shared.protocol.ProtocolCodec.encodeState(
            com.rokid.hud.shared.protocol.StateMessage(37.5, 127.0, 0f, 0f, 5f)
        )
        assertFalse(plain.contains("\"wkArA\""))
        assertFalse(plain.contains("\"wkArB\""))
    }

    @Test
    fun `폰 설정 화면에 도보 중앙 AR 화살표 스위치가 있고 서비스가 스위치대로 상태를 보낸다`() {
        val xml = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
        val list = root.getElementsByTagName("Switch")
        var found = false
        for (i in 0 until list.length) {
            val el = list.item(i) as Element
            if (el.getAttribute("android:id") == "@+id/switchWalkArArrow") found = true
        }
        assertTrue("switchWalkArArrow 스위치가 설정 화면에 있어야 한다", found)
        assertTrue(xml.contains("도보 중앙 AR 화살표"))

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("findViewById(R.id.switchWalkArArrow)"))
        assertTrue(main.contains("WalkArArrowSetting.load(this)"))
        assertTrue(main.contains("WalkArArrowSetting.save(this, checked)"))
        assertTrue(main.contains("walkArArrow = try { WalkArArrowSetting.load(this)"))

        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("walkArArrow: Boolean = true"))
        assertTrue(svc.contains("private fun walkArStateFor("))
        assertTrue(svc.contains("WalkArArrowSetting.load(applicationContext)"))
        assertTrue(svc.contains("nav.activeModeKey == TravelMode.WALKING.key || nav.activeIconMode == \"walking\""))
        assertTrue(svc.contains("indoorParkingActive")) // 주차장·건물 내 차단
        assertTrue(svc.contains("WalkArArrowPolicy.relativeBearingDeg(targetBearing, headingDeg)"))
        assertTrue(svc.contains("walkArActive = walkAr.first"))

        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("if (mode == MapLayoutMode.BOTTOM_TRIPLE) drawWalkArOverlay(canvas, w, h)"))
        assertTrue(view.contains("HudRenderPolicy.walkArVisible("))
        assertTrue(view.contains("HudRenderPolicy.walkArYawDeg(state.walkArRelativeBearing)"))
        assertTrue(view.contains("HudRenderPolicy.walkArStraight(state.walkArRelativeBearing)"))
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("fun walkArVisible("))
        assertTrue(policy.contains("fun walkArRect("))
        assertTrue(policy.contains("fun walkArYawDeg("))
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }
}
