package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.3 안경 테스트 — 도착 완료 화면 480×640 겹침 0px(상단 우측 16px 배터리 포함),
 * 내릴 역 배너·테두리 겹침, 지하철 글자 크게(1.25배) 수용, 밝기 자동 커브·resync 배선 확인.
 */
class V63GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    @Test
    fun `V63_1 도착 완료 화면은 480x640 에서 체크·제목·목적지·요약·친환경 줄과 16px 배터리가 겹치지 않는다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            assertTrue("${w}x$h 도착 화면 0px 겹침", HudRenderPolicy.arrivalScreenNoOverlap(w, h))
            val rows = HudRenderPolicy.arrivalTextRects(w, h)
            assertEquals(4, rows.size)
            // 줄들이 위에서 아래로 순서대로, 서로 겹치지 않는다
            for (i in 0 until rows.size - 1) {
                assertTrue("줄 $i 아래에 $i+1", rows[i][3] <= rows[i + 1][1] + 0.01f)
            }
            // 체크 원은 제목 위
            val circle = HudRenderPolicy.arrivalCheckCircleRect(w, h)
            assertTrue(circle[3] <= rows[0][1] + 0.01f)
            // 상단 우측 배터리와도 겹치지 않는다
            val bat = HudRenderPolicy.tripleBatteryRect(w, h)
            assertTrue(!(rows[0][0] < bat[2] && bat[0] < rows[0][2] && rows[0][1] < bat[3] && bat[1] < rows[0][3]))
        }
    }

    @Test
    fun `V63_2 내릴 역 배너는 상단 우측 배터리와 겹치지 않고 테두리 깜번임 사각형은 화면 안이다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            assertTrue(HudRenderPolicy.alightBannerNoOverlap(w, h))
            val br = HudRenderPolicy.alightBorderRect(w, h)
            assertEquals(4f, br[0], 0.01f)
            assertEquals(w - 4f, br[2], 0.01f)
            assertTrue(br[1] >= 0f && br[3] <= h)
            assertTrue(HudRenderPolicy.alightBannerRect(w, h)[3] <= h / 3f)
        }
    }

    @Test
    fun `V63_3 지하철 HUD 글자 크게는 1_25배이며 배너 폭 안에 들어오는지 계산할 수 있다`() {
        // 배너 폭 = 480 - 112 - 10 = 358px, '내리세요 · 시청역' 10자
        val bannerW = HudRenderPolicy.alightBannerRect(480f, 640f)[2] - HudRenderPolicy.alightBannerRect(480f, 640f)[0]
        val normal = "내리세요 · 시청역".length
        assertTrue(HudRenderPolicy.subwayTextFits(22f, big = false, maxWidth = bannerW, textLengthChars = normal))
        // 22px × 1.25 = 27.5px → 0.6em × 10자 = 165px ≤ 358 → 크게도 들어간다
        assertTrue(HudRenderPolicy.subwayTextFits(22f, big = true, maxWidth = bannerW, textLengthChars = normal))
        // 아주 긴 역 이름은 크게에서 한도를 넘겨 잘림 대상이 된다
        assertFalse(HudRenderPolicy.subwayTextFits(22f, big = true, maxWidth = bannerW, textLengthChars = 40))
    }

    @Test
    fun `V63_4 안경은 밝기 자동 커브와 resync 와 도착 요약과 내릴 역 알림을 배선했다`() {
        val hudView = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(hudView.contains("drawArrivalScreen"))
        assertTrue(hudView.contains("도착했습니다"))
        assertTrue(hudView.contains("state.arrivalSummary"))
        assertTrue(hudView.contains("state.arrivalEco"))
        assertTrue(hudView.contains("drawAlightOverlay"))
        assertTrue(hudView.contains("state.alightAlert"))
        assertTrue(hudView.contains("© OSM"))
        assertTrue(hudView.contains("textAlpha"))

        val activity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(activity.contains("HudBrightnessPolicy.brightnessFor"))
        assertTrue(activity.contains("sunriseSunsetMinutes"))
        assertTrue(activity.contains("TYPE_LIGHT"))
        assertTrue(activity.contains("GuideResyncPolicy.shouldRequest"))
        assertTrue(activity.contains("sendResync()"))
        assertTrue(activity.contains("wake_phone"))

        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(client.contains("fun sendResync"))
        assertTrue(client.contains("lastRouteAtMs"))
        assertTrue(client.contains("lastStepAtMs"))
        assertTrue(client.contains("guideSeq = parsed.msg.guideSeq"))
        assertTrue(client.contains("alightAlert = parsed.msg.alightAlert"))

        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val arrivalSummary"))
        assertTrue(state.contains("val alightAlert"))
        assertTrue(state.contains("val brightnessAuto"))
        assertTrue(state.contains("val subwayTextBig"))
    }
}
