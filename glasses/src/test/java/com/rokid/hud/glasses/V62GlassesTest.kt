package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.SettingsMessage
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.2 안경 테스트 — 상단 우측 16px 배터리(0px 겹침), 폰 배터리·폰 TTS 발화 중 플래그,
 * 기차 아이콘, 실시간 도착 우선 배너, onStop 유예·더블탭 종료 확인.
 */
class V62GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    // ── 사용자 지시 5: 안경 배터리 상단 우측 16px ────────────────────────────
    @Test
    fun `V62_1 안경 배터리는 480x640 HUD 상단 우측 16px 이고 어떤 3분할 요소와도 겹치지 않는다`() {
        assertEquals(16f, HudRenderPolicy.TOP_BATTERY_TEXT_SIZE, 0f)
        assertEquals(24f, HudRenderPolicy.TOP_BATTERY_HEIGHT, 0f)
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            val r = HudRenderPolicy.tripleBatteryRect(w, h)
            assertEquals(4, r.size)
            assertTrue("화면 안", r[0] >= 0f && r[2] <= w && r[1] >= 0f && r[3] <= h)
            assertTrue("오른쪽 절반", r[0] > w / 2f)
            assertTrue("상단", r[3] < h / 3f)
            assertTrue("폭 충분(16px+%%)", r[2] - r[0] >= 80f)
            assertTrue("높이 24px", r[3] - r[1] >= 24f)
            for (lanes in listOf(2, 3, 4, 5)) {
                assertTrue("${w}x$h lanes=$lanes 0px 겹침", HudRenderPolicy.tripleBatteryNoOverlap(w, h, lanes))
            }
        }
        // 상단 2/3 빈 영역 안에 들어가 기존 3분할 요소들(하단)과 세로로도 겹치지 않는다
        val bat = HudRenderPolicy.tripleBatteryRect(480f, 640f)
        for ((_, rect) in HudRenderPolicy.tripleElementRects(480f, 640f, 4)) {
            assertTrue("3분할 요소는 배터리 아래", rect[1] >= bat[3] - 0.01f)
        }
    }

    @Test
    fun `V62_2 배터리 미수신·오래됨은 --% 로 표시하고 5분 이내 0~100 만 퍼센트를 보여 준다`() {
        assertEquals("84%", HudRenderPolicy.topBatteryLabel(84, 1_000L, 2_000L))
        assertEquals("--%", HudRenderPolicy.topBatteryLabel(-1, 1_000L, 2_000L))
        assertEquals("--%", HudRenderPolicy.topBatteryLabel(150, 1_000L, 2_000L))
        assertEquals("--%", HudRenderPolicy.topBatteryLabel(84, 1_000L, 1_000L + 300_001L))
        assertFalse(HudRenderPolicy.topBatteryStale(84, 1_000L, 2_000L))
        assertTrue(HudRenderPolicy.topBatteryStale(-1, 0L, 2_000L))
        assertTrue(HudRenderPolicy.topBatteryStale(84, 1_000L, 1_000L + 400_000L))
        // HudView 가 상단 우측에 16px 글씨로 그린다
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("drawTopRightBattery(canvas, w)"))
        assertTrue(view.contains("HudRenderPolicy.TOP_BATTERY_TEXT_SIZE"))
        assertTrue(view.contains("drawBatteryGlyph("))
        // 기존 하단 9px 줄에서 배터리를 뺐다
        val statusStart = view.indexOf("private fun drawTripleStatusLine")
        val statusEnd = view.indexOf("private fun ", statusStart + 10)
        val status = view.substring(statusStart, statusEnd)
        assertFalse(status.contains("drawBatteryGlyph"))
    }

    // ── 폰 배터리·폰 TTS 발화 중 ─────────────────────────────────────────────
    @Test
    fun `V62_3 폰 배터리와 폰 TTS 플래그가 안경 상태로 들어오고 기본값이 안전하다`() {
        val st = HudState()
        assertEquals(-1, st.phoneBatteryPct)
        assertTrue("기본 true — 이중 TTS 방지", st.phoneTtsActive)
        val msg = StateMessage(37.5, 127.0, 0f, 0f, 5f, phoneBatteryPct = 42)
        val parsed = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals(42, parsed.phoneBatteryPct)
        val set = (ProtocolCodec.decode(ProtocolCodec.encodeSettings(SettingsMessage(ttsEnabled = true, phoneTtsActive = false))) as ParsedMessage.Settings).msg
        assertFalse(set.phoneTtsActive)
        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(client.contains("phoneBatteryPct = parsed.msg.phoneBatteryPct"))
        assertTrue(client.contains("phoneTtsActive = parsed.msg.phoneTtsActive"))
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue("폰 TTS 발화 중엔 안경 자체 TTS 생략", act.contains("newState.ttsEnabled && !newState.phoneTtsActive"))
        assertTrue("batteryUpdatedAtMs 갱신", act.contains("batteryUpdatedAtMs = System.currentTimeMillis()"))
    }

    // ── 기차 아이콘·실시간 도착 우선 ─────────────────────────────────────────
    @Test
    fun `V62_4 기차는 TRAIN 아이콘이고 실시간 도착이 승차 배너보다 먼저 보인다`() {
        assertEquals(HudRenderPolicy.TripleIconMode.TRAIN, HudRenderPolicy.tripleIconMode("train", "transit"))
        assertEquals(HudRenderPolicy.TripleIconMode.TRAIN, HudRenderPolicy.tripleIconMode("ktx", "transit"))
        assertTrue(repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText().contains("drawTripleTrainIcon"))
        assertEquals("72번 · 3분 후 도착",
            HudRenderPolicy.tripleTransitBannerText("🚏 시청앞 정류장 · 72번 버스 탑승", "72번 · 3분 후 도착"))
        assertEquals("3번 출구 이용",
            HudRenderPolicy.tripleTransitBannerText("3번 출구 이용", "72번 · 3분 후 도착"))
        assertEquals("🚏 시청앞 정류장 · 72번 버스 탑승",
            HudRenderPolicy.tripleTransitBannerText("🚏 시청앞 정류장 · 72번 버스 탑승", null))
    }

    // ── onStop 유예·더블탭 종료 확인·비정상 거리 ─────────────────────────────
    @Test
    fun `V62_5 내비 중 다른 앱 전환은 5분 유예하고 더블탭 종료는 한 번 더 확인하며 14,000km 는 숨긴다`() {
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(act.contains("NAV_EXIT_ON_STOP_DELAY_MS = 300_000L"))
        assertTrue(act.contains("val delay = if (isNavigating(hudView.state)) NAV_EXIT_ON_STOP_DELAY_MS else EXIT_ON_STOP_DELAY_MS"))
        assertTrue(act.contains("requestExitWithConfirm()"))
        assertTrue(act.contains("EXIT_CONFIRM_WINDOW_MS"))
        assertTrue(act.contains("EXIT_CONFIRM_MESSAGE"))
        assertFalse("더블탭이 바로 shutdownApp 하지 않는다", act.contains("hudView.onDoubleTap = { shutdownApp() }"))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("meters > 2_000_000"))
        assertTrue(view.contains("return \"--\""))
    }
}
