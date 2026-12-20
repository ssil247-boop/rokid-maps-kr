package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v6.1 안경 회귀 테스트 — N-03(rawManeuver 차선 강조) · N-20(BT 끊김 pending 초기화) · 480×640 겹침 0. */
class V61GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val w = 480f
    private val h = 640f

    @Test
    fun `N_03 stateManeuver 가 straight 로 게이트돼도 차선 강조는 rawManeuver left 를 쓴다`() {
        val state = HudState(
            travelMode = "driving",
            laneTurns = "L,L,S",
            distToNextStep = 80.0,
            speed = 13.9f,
            maneuver = "left",
            stateManeuver = "straight",
            rawManeuver = "left"
        )
        assertEquals("straight", state.effectiveManeuver())
        assertEquals("left", state.laneManeuver())
        val emphasis = HudRenderPolicy.laneEmphasisCodes(state.laneTurns, state.laneManeuver())
        assertEquals(listOf("L", "L", "-"), emphasis)
        val label = HudRenderPolicy.tripleLaneSummaryLabel(state.laneTurns, state.laneManeuver())
        assertTrue("좌회전 요약 라벨이어야 함(직진 라벨 아님): $label", label.contains("왼쪽"))
        assertEquals("직진 가능 차로", HudRenderPolicy.tripleLaneSummaryLabel(state.laneTurns, state.effectiveManeuver()))
        // 차선 그림 자체는 80m(50km/h 111m 안)에서 보인다
        assertTrue(HudRenderPolicy.tripleLaneVisible(state.laneTurns, 80.0, 50f))
    }

    @Test
    fun `N_03 rawManeuver 가 없는 구버전 폰은 stateManeuver 로 폴백한다`() {
        val state = HudState(
            travelMode = "driving",
            laneTurns = "L,L,S",
            distToNextStep = 50.0,
            maneuver = "left",
            stateManeuver = "left",
            rawManeuver = ""
        )
        assertEquals("left", state.laneManeuver())
        assertEquals(listOf("L", "L", "-"), HudRenderPolicy.laneEmphasisCodes("L,L,S", state.laneManeuver()))
    }

    @Test
    fun `N_03 안경 HudView 와 BluetoothClient 가 rawManeuver 를 연결한다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(view.contains("val maneuverForLanes = state.laneManeuver()"))
        assertTrue(client.contains("rawManeuver = parsed.msg.rawManeuver"))
        assertTrue(state.contains("fun laneManeuver(): String"))
    }

    @Test
    fun `N_20 BT 끊김 시 TileManager clearPending 이 호출되게 배선됐다`() {
        val activity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        val tile = repoFile("glasses/src/main/java/com/rokid/hud/glasses/TileManager.kt").readText()
        assertTrue(activity.contains("if (wasBtConnected && !newState.btConnected) tileManager.clearPending()"))
        assertTrue(activity.contains("btClient.onDisconnected = { runOnUiThread { tileManager.clearPending() } }"))
        assertTrue(client.contains("var onDisconnected: (() -> Unit)? = null"))
        assertTrue(client.contains("onDisconnected?.invoke()"))
        val clearFn = Regex("""fun clearPending\(\) \{([\s\S]*?)\n    \}""").find(tile)?.groupValues?.get(1) ?: ""
        assertTrue("clearPending 이 pending 을 비워야 함", clearFn.contains("pending.clear()"))
    }

    @Test
    fun `480x640 3분할 차선 행이 표시돼도 겹침 0건이다`() {
        val zones = HudRenderPolicy.tripleZones(w, h)
        val map = HudRenderPolicy.tripleMapRect(w, h)
        val status = HudRenderPolicy.tripleStatusRect(w, h)
        val center = HudRenderPolicy.tripleCenterZone(w, h)
        val laneLabel = HudRenderPolicy.tripleLaneLabelRect(w, h)
        val laneRow = HudRenderPolicy.tripleLaneRowRect(w, h, 4)
        assertTrue(HudRenderPolicy.tripleLaneVisible("L,L,S,S", 80.0, 50f))
        assertFalse(HudRenderPolicy.rectsIntersect(laneLabel, laneRow))
        assertFalse(HudRenderPolicy.rectsIntersect(laneRow, map))
        assertFalse(HudRenderPolicy.rectsIntersect(laneLabel, map))
        // 가운데 구역 안에 머문다 · 상태줄과 구역끼리 겹치지 않는다
        assertTrue(laneRow[0] >= center[0] - 1e-3f && laneRow[2] <= center[2] + 1e-3f)
        assertTrue(laneRow[3] <= status[1] + 1e-3f)
        assertFalse(HudRenderPolicy.rectsIntersect(map, center))
        assertFalse(HudRenderPolicy.rectsIntersect(zones[0], zones[1]))
        assertFalse(HudRenderPolicy.rectsIntersect(zones[1], zones[2]))
    }
}
