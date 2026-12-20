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
 * v4.3 **필요할 때만 차량 AR 켜기** — 폰 설정 스위치·저장·StateMessage 전달·DriveArArrowPolicy 판정 테스트.
 */
class ArTurnOnlyV43Test {

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun `필요할 때만 차량 AR 스위치는 기본 OFF 이고 EncryptedSharedPreferences 저장소에 저장된다`() {
        val kv = MemoryStore()
        assertFalse(ArTurnOnlySetting.DEFAULT_ON)
        assertFalse(ArTurnOnlySetting.load(kv))
        ArTurnOnlySetting.save(kv, true)
        assertTrue(ArTurnOnlySetting.load(kv))
        assertTrue(kv.keys().contains(ArTurnOnlySetting.KEY_AR_TURN_ONLY))
        assertEquals("ar_turn_only", ArTurnOnlySetting.KEY_AR_TURN_ONLY)
        ArTurnOnlySetting.save(kv, false)
        assertFalse(ArTurnOnlySetting.load(kv))
        // 알 수 없는 값·빈 값은 기본 OFF
        kv.putString(ArTurnOnlySetting.KEY_AR_TURN_ONLY, "")
        assertFalse(ArTurnOnlySetting.load(kv))
        kv.putString(ArTurnOnlySetting.KEY_AR_TURN_ONLY, "on")
        assertTrue(ArTurnOnlySetting.load(kv))

        val setting = repoFile("phone/src/main/java/com/rokid/hud/phone/ArTurnOnlySetting.kt").readText()
        assertTrue(setting.contains("SecurePrefsFactory.getOrCreate(context)"))
        assertTrue(setting.contains("const val KEY_AR_TURN_ONLY = \"ar_turn_only\""))
    }

    @Test
    fun `설정 화면에 switchArTurnOnly 스위치가 있고 MainActivity 가 저장소에 연결한다`() {
        val xml = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
        val list = root.getElementsByTagName("Switch")
        var found = false
        var checked: String? = null
        for (i in 0 until list.length) {
            val el = list.item(i) as Element
            if (el.getAttribute("android:id") == "@+id/switchArTurnOnly") {
                found = true
                checked = el.getAttribute("android:checked")
            }
        }
        assertTrue("switchArTurnOnly 스위치가 설정 화면에 있어야 한다", found)
        assertEquals("기본 OFF", "false", checked)
        assertTrue(xml.contains("필요할 때만 차량 AR 켜기"))
        assertTrue(xml.contains("250m 이내"))
        assertTrue(xml.contains("IC/JC"))

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("private lateinit var switchArTurnOnly: android.widget.Switch"))
        assertTrue(main.contains("findViewById(R.id.switchArTurnOnly)"))
        assertTrue(main.contains("ArTurnOnlySetting.load(this)"))
        assertTrue(main.contains("ArTurnOnlySetting.save(this, checked)"))
    }

    @Test
    fun `HudStreamingService 가 필요할 때만 AR 과 카메라 보조 스위치를 StateMessage 세 곳 모두에 싣는다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("private fun arTurnOnlyOn(): Boolean = try {"))
        assertTrue(svc.contains("ArTurnOnlySetting.load(applicationContext)"))
        assertTrue(svc.contains("ArTurnOnlySetting.DEFAULT_ON"))
        assertEquals("StateMessage 구성 3곳(현재 상태·가상 체험·위치 시뮬레이션) 모두 실어야 한다",
            3, Regex("""arTurnOnlyEnabled = arTurnOnlyOn\(\)""").findAll(svc).count())
        assertEquals("카메라 보조 AR 스위치도 3곳 모두 실려야 한다",
            3, Regex("""cameraAssistEnabled = cameraAssistOn\(\)""").findAll(svc).count())
        // 실제 주행 판정: 필요할 때만 AR + 안내 문구 + 고속도로 진입 상태를 DriveArArrowPolicy 에 넘긴다
        assertTrue(svc.contains("turnOnly = arTurnOnlyOn(),"))
        assertTrue(svc.contains("instruction = instruction,"))
        assertTrue(svc.contains("highwayEntry = highwayEntry"))
        // 설정 메시지에도 두 스위치를 싣는다
        assertTrue(svc.contains("arTurnOnlyEnabled: Boolean = false,"))
        assertTrue(svc.contains("cameraAssistEnabled: Boolean = false"))
    }

    @Test
    fun `DriveArArrowPolicy - 필요할 때만 AR 은 직진 평상시 숨기고 회전 250m - 차선변경 - IC JC 진입 때만 활성이다`() {
        assertEquals(250.0, DriveArArrowPolicy.TURN_ONLY_RANGE_M, 1e-6)

        // 평상시 직진 — turnOnly ON 이면 비활성(숨김)
        val hidden = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "straight", distToTurnM = 500.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 50f, turnOnly = true
        )
        assertFalse(hidden.active)
        assertEquals("", hidden.mode)

        // turnOnly OFF 면 기존처럼 직진 셰브론
        val normal = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "straight", distToTurnM = 500.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 50f
        )
        assertTrue(normal.active)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, normal.mode)

        // 교차로 좌회전 200m (250m 이내) — 켜짐(아직 150m 밖이라 straight 셰브론)
        val nearLeft = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "left", distToTurnM = 200.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 50f, turnOnly = true
        )
        assertTrue(nearLeft.active)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, nearLeft.mode)
        // v5.8 (5): 120m 는 아직 임박 거리 밖 — 켜짐(straight 셰브론)
        val midLeft = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "left", distToTurnM = 120.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 50f, turnOnly = true
        )
        assertTrue(midLeft.active)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, midLeft.mode)
        // 60m 안이면 회전 셰브론
        val turnLeft = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "left", distToTurnM = 55.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 50f, turnOnly = true
        )
        assertTrue(turnLeft.active)
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, turnLeft.mode)

        // 250m 밖 회전 — 숨김
        val farLeft = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "left", distToTurnM = 260.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 50f, turnOnly = true
        )
        assertFalse(farLeft.active)

        // 유턴 100m — 켜짐(임박 60m 밖이라 직진 셰브론), 40m 는 회전 셰브론
        val uturn = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "uturn", distToTurnM = 100.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 40f, turnOnly = true
        )
        assertTrue(uturn.active)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, uturn.mode)
        val uturnNear = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "uturn", distToTurnM = 40.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 40f, turnOnly = true
        )
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, uturnNear.mode)

        // 차선 변경(laneChangeDir) — 켜짐 (lane_left/lane_right)
        val laneChange = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "straight", distToTurnM = 900.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 50f, laneChangeDir = 1, turnOnly = true
        )
        assertTrue(laneChange.active)
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, laneChange.mode)

        // 나들목/분기점/IC/JC 진입 — 켜짐
        for (ins in listOf("인천IC 진입", "JC", "나들목 진입", "분기점", "고속도로 진입")) {
            assertTrue("안내 문구 '$ins' 는 필요", DriveArArrowPolicy.turnOnlyNeeded("straight", 900.0, instruction = ins))
        }
        val ic = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "straight", distToTurnM = 900.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 70f, turnOnly = true,
            instruction = "인천IC 진입"
        )
        assertTrue(ic.active)
        assertTrue(DriveArArrowPolicy.turnOnlyNeeded("straight", 900.0, highwayEntry = "enter"))
        assertFalse(DriveArArrowPolicy.turnOnlyNeeded("straight", 900.0, instruction = "서곶로 직진"))

        // 도보·주차장·도착 등 기존 비활성 조건은 그대로
        val walking = DriveArArrowPolicy.compute(
            driving = false, navigating = true, switchOn = true, indoorParking = false,
            arrived = false, hasFix = true, maneuver = "left", distToTurnM = 100.0,
            targetBearingDeg = 0f, headingDeg = 0f, speedKmh = 5f, turnOnly = true
        )
        assertFalse(walking.active)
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
