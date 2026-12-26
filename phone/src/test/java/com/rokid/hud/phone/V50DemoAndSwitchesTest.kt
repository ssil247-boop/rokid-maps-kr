package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v5.0 **모의주행 확장 데이터 · 설정 스위치 · 명칭 통일 · 배선** 단위 테스트.
 *
 *  - 모의주행(차량)에서 신호등 배지(green→red→yellow), 터널 구조물, 사고다발 주의 배지, 차선 코드가 흐른다
 *  - `v5.0 확장 안내` 스위치(기본 ON) — OFF 면 분기 그림·자동 확대·터널 아치를 끈다
 *  - 세부 설정 패널에 신호등 정보 표시·v5 확장 안내 스위치, API 패널에 신호등 API 키 3칸
 *  - 사용자에게 보이는 `가상 테스트/가상 체험` 문구가 `모의주행` 으로 통일됐다
 */
class V50DemoAndSwitchesTest {

    private class FakeStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
        private val map = LinkedHashMap<String, String>(initial)
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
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

    // ── 1. 모의주행 확장 데이터 ──────────────────────────────────────────

    @Test
    fun `모의주행 차량 시나리오에 신호등·터널·주의 배지·차선 코드가 흐른다`() {
        val player = NavigationDemoPlayer(TravelMode.DRIVING)
        // 1초: 진행 신호(초록) + 남은 초
        val start = player.frameAt(1_000)
        assertEquals("green", start.signalState)
        assertTrue(start.signalRemainSec in 12..14)
        assertEquals("직진", start.signalLabel)
        // 3.5초: 우회전 접근 + 차선 코드(3차선 우회전 강조)
        val turn = player.frameAt(3_500)
        assertEquals("S,S,R", turn.laneTurns)
        assertEquals("right", turn.maneuver)
        // 7초: 정지 신호(빨강)
        val red = player.frameAt(7_000)
        assertEquals("red", red.signalState)
        assertTrue(red.signalRemainSec in 22..25)
        // 14초: 터널 구조물 + 황색
        val tunnel = player.frameAt(14_000)
        assertEquals("tunnel", tunnel.structureKind)
        assertEquals("원이시루 터널", tunnel.structureName)
        assertEquals("yellow", tunnel.signalState)
        assertTrue(tunnel.instruction.contains("터널"))
        // 20초: 사고다발 주의 배지(600→300m 보간)
        val caution = player.frameAt(20_000)
        assertEquals("accident", caution.cautionKind)
        assertEquals("사고다발 구간", caution.cautionText)
        assertTrue(caution.cautionDistM in 400..500)
        // 도착 뒤에는 배지를 비운다
        val arrived = player.frameAt(26_000)
        assertEquals("", arrived.signalState)
        assertEquals("", arrived.structureKind)
        assertEquals(-1, arrived.cautionDistM)
    }

    // ── 2. 설정 스위치 ───────────────────────────────────────────────────

    @Test
    fun `v5_0 확장 안내 스위치는 기본 ON 이고 저장값을 따른다`() {
        val store = FakeStore()
        assertTrue(V5ExtrasSetting.DEFAULT_ON)
        assertTrue(V5ExtrasSetting.load(store))
        V5ExtrasSetting.save(store, false)
        assertFalse(V5ExtrasSetting.load(store))
        V5ExtrasSetting.save(store, true)
        assertTrue(V5ExtrasSetting.load(store))
    }

    @Test
    fun `세부 설정에 신호등 표시·v5_0 확장 안내 스위치가 있고 API 패널에 신호 키 3칸이 있다`() {
        val detail = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        assertTrue(detail.contains("android:id=\"@+id/switchSignalDisplay\""))
        assertTrue(detail.contains("android:id=\"@+id/switchV5Extras\""))
        assertTrue(detail.contains("신호등 정보 표시"))
        assertTrue(detail.contains("v5.0 확장 안내 (2.5D 분기 · 자동 확대 · 터널 아치)"))
        assertTrue(detail.contains("참고용 · 실제 신호등 확인 필수"))
        assertTrue(detail.contains("끄면 즉시 v4.6처럼 깔끔하고 눈 편한 화면으로 돌아갑니다"))
        val api = repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText()
        assertTrue(api.contains("android:id=\"@+id/etSeoulTDataKey\""))
        assertTrue(api.contains("android:id=\"@+id/etSeoulSignalItstId\""))
        assertTrue(api.contains("android:id=\"@+id/etPoliceSignalKey\""))
    }

    @Test
    fun `MainActivity 와 서비스에 v5_0 스위치·상태 배선이 있다`() {
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        for (sym in listOf(
            "switchSignalDisplay = findViewById(R.id.switchSignalDisplay)",
            "switchV5Extras = findViewById(R.id.switchV5Extras)",
            "SignalDisplaySetting.save(this, checked)",
            "V5ExtrasSetting.save(this, checked)",
            "etSeoulTDataKey = findViewById(R.id.etSeoulTDataKey)",
            "etPoliceSignalKey = findViewById(R.id.etPoliceSignalKey)",
            "DynamicZoomPolicy.phoneTargetZoom(walking, service?.dynamicZoomBoost() ?: 0f, service?.junctionZoomLevel() ?: 0f, service?.speedZoomFactor() ?: 1f)",
            "navTunnelPortal.bind(",
            "svc.signalBannerText()?.let { \"🚦 \$it\" }",
            "svc.cautionBannerText()",
            "navLaneBranchView = findViewById(R.id.navLaneBranchView)",
            "navTunnelPortal = findViewById(R.id.navTunnelPortal)"
        )) {
            assertTrue("MainActivity 배선 누락: $sym", main.contains(sym))
        }
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        for (sym in listOf(
            "fun computeV5State(",
            "signalState = v5.signalState",
            "dynamicZoom = v5.dynamicZoom",
            "cautionText = v5.cautionText",
            "v5ExtrasEnabled = v5.v5Extras",
            "signalState = if (demoSignalOn) frame.signalState else \"\"",
            "cautionKind = frame.cautionKind",
            "structureKind = frame.structureKind",
            "laneTurns = frame.laneTurns",
            "fun signalBannerText(): String?",
            "fun tunnelPortalName(): String?",
            "fun cautionBannerText(): String?",
            "CautionZonePolicy.fromRoadSignFeatures(features)",
            "skipKinds = setOf(RoadSignKind.SHARP_CURVE)"
        )) {
            assertTrue("HudStreamingService 배선 누락: $sym", svc.contains(sym))
        }
        val layout = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        assertTrue(layout.contains("com.rokid.hud.phone.TunnelPortalView"))
        assertTrue(layout.contains("android:id=\"@+id/navTunnelPortal\""))
    }

    // ── 3. 명칭 통일: 가상 테스트 → 모의주행 ───────────────────────────────

    @Test
    fun `사용자에게 보이는 가상 테스트 문구가 모의주행으로 통일됐다`() {
        val layout = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        assertTrue(layout.contains("🧪 모의주행"))
        assertFalse("버튼 문구에 가상 테스트가 남으면 안 된다", layout.contains("가상 테스트"))
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        for (old in listOf("🧪 가상 체험", "가상 체험을 준비하는 중입니다", "가상 체험을 중지했습니다", "가상 체험을 시작하지 못했습니다", "🧪 가상 테스트", "가상 안내를 준비합니다")) {
            assertFalse("옛 문구 남음: $old", main.contains(old))
        }
        assertTrue(main.contains("🧪 모의주행"))
        assertTrue(main.contains("모의주행을 중지했습니다"))
        assertTrue(main.contains("모의주행을 준비하는 중입니다"))
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        assertFalse(demo.contains("\"가상 주행 테스트\""))
        assertTrue(demo.contains("모의주행 테스트"))
        assertTrue(demo.contains("모의주행 대중교통 테스트"))
        assertTrue(demo.contains("모의주행 도보 테스트"))
    }
}
