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
 * v4.2 **AR 애니메이션 (스르륵) 켜기/끄기** — 폰 설정 스위치·저장·StateMessage 전달·안경 배선 테스트.
 */
class ArAnimationV42Test {

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun `AR 애니메이션 스위치는 기본 ON 이고 EncryptedSharedPreferences 저장소에 저장된다`() {
        val kv = MemoryStore()
        assertTrue(ArAnimationSetting.DEFAULT_ON)
        assertTrue(ArAnimationSetting.load(kv))
        ArAnimationSetting.save(kv, false)
        assertFalse(ArAnimationSetting.load(kv))
        assertTrue(kv.keys().contains(ArAnimationSetting.KEY_AR_ANIMATION))
        ArAnimationSetting.save(kv, true)
        assertTrue(ArAnimationSetting.load(kv))
        // 알 수 없는 값·빈 값은 기본 ON(움직임 유지)
        kv.putString(ArAnimationSetting.KEY_AR_ANIMATION, "")
        assertTrue(ArAnimationSetting.load(kv))
        kv.putString(ArAnimationSetting.KEY_AR_ANIMATION, "off")
        assertFalse(ArAnimationSetting.load(kv))
        kv.putString(ArAnimationSetting.KEY_AR_ANIMATION, "0")
        assertFalse(ArAnimationSetting.load(kv))
    }

    @Test
    fun `설정 화면에 switchArAnimation 스위치가 있고 MainActivity 가 저장소에 연결한다`() {
        val xml = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
        val list = root.getElementsByTagName("Switch")
        var found = false
        for (i in 0 until list.length) {
            val el = list.item(i) as Element
            if (el.getAttribute("android:id") == "@+id/switchArAnimation") found = true
        }
        assertTrue("switchArAnimation 스위치가 설정 화면에 있어야 한다", found)
        assertTrue(xml.contains("AR 애니메이션 (스르륵)"))
        assertTrue(xml.contains("정적으로 고정") || xml.contains("고정 표시"))

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("private lateinit var switchArAnimation: android.widget.Switch"))
        assertTrue(main.contains("findViewById(R.id.switchArAnimation)"))
        assertTrue(main.contains("ArAnimationSetting.load(this)"))
        assertTrue(main.contains("ArAnimationSetting.save(this, checked)"))

        val setting = repoFile("phone/src/main/java/com/rokid/hud/phone/ArAnimationSetting.kt").readText()
        assertTrue(setting.contains("const val KEY_AR_ANIMATION = \"ar_animation\""))
        assertTrue(setting.contains("const val DEFAULT_ON = true"))
        assertTrue(setting.contains("SecurePrefsFactory.getOrCreate(context)"))
    }

    @Test
    fun `HudStreamingService 가 StateMessage 세 곳 모두에 AR 애니메이션 스위치를 싣는다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("private fun arAnimationOn(): Boolean = try {"))
        assertTrue(svc.contains("ArAnimationSetting.load(applicationContext)"))
        assertTrue(svc.contains("ArAnimationSetting.DEFAULT_ON"))
        val count = Regex("""arAnimationEnabled = arAnimationOn\(\)""").findAll(svc).count()
        assertEquals("StateMessage 구성 3곳(현재 상태·가상 체험·위치 시뮬레이션) 모두 실어야 한다", 3, count)
    }

    @Test
    fun `안경 HudRenderPolicy 와 HudView 가 애니메이션 OFF 일 때 펄스 고정과 즉시 스냅을 한다`() {
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("const val AR_STATIC_PHASE = 0.10f"))
        assertTrue(policy.contains("fun arPulsePhase(nowMs: Long, periodMs: Long, animationEnabled: Boolean): Float"))
        assertTrue(policy.contains("if (!animationEnabled) AR_STATIC_PHASE else ArMotionSmoother.pulsePhase(nowMs, periodMs)"))

        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("private fun smoothAr(smoother: ArMotionSmoother, target: Float, now: Long, angular: Boolean = false): Float"))
        assertTrue(view.contains("if (state.arAnimationEnabled) return smoother.update(target, now, angular = angular)"))
        assertTrue(view.contains("smoother.snapTo(if (target.isFinite()) target else 0f, now)"))
        assertTrue(view.contains("HudRenderPolicy.arPulsePhase(now, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS, state.arAnimationEnabled)"))
        assertTrue(view.contains("HudRenderPolicy.arPulsePhase(now, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS, state.arAnimationEnabled)"))
        assertTrue(view.contains("state.arAnimationEnabled &&"))
        // 정지 시에는 60fps 루프를 돌리지 않는다
        assertTrue(view.contains("if (mode == MapLayoutMode.BOTTOM_TRIPLE && state.arAnimationEnabled &&"))

        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val arAnimationEnabled: Boolean = true"))
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("arAnimationEnabled = parsed.msg.arAnimationEnabled"))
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
