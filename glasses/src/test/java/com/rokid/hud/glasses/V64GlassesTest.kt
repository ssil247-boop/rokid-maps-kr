package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.4 안경 테스트 — 3상태(연결 안 됨·폰 대기 중·경로 수신 대기)+하단 BT 배지 480×640·320×480 겹침 0px,
 * resync 15초 느린 재시도·세대 재무장 배선, sendHudAction 사용자 음성 표시 정리.
 */
class V64GlassesTest {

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
    fun `V64_1 하단 BT 배지는 480x640·320x480 모두 상태줄 안에 있고 다른 3분할 요소·배터리·AR 과 겹치지 않는다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            assertTrue("${w}x$h BT 배지 0px 겹침", HudRenderPolicy.tripleLinkBadgeNoOverlap(w, h))
            val badge = HudRenderPolicy.tripleLinkBadgeRect(w, h)
            val status = HudRenderPolicy.tripleStatusRect(w, h)
            // 상태줄 안에만 머문다
            assertTrue(badge[1] >= status[1] && badge[3] <= status[3])
            assertTrue(badge[0] >= 0f && badge[2] <= w)
            // 배지는 상태줄의 왼쪽 절반 안에서 끝난다(홈·WiFi·GPS 글자가 뒤에서 시작)
            assertTrue(badge[2] <= w / 2f)
            assertTrue(HudRenderPolicy.TRIPLE_LINK_TEXT_START_X > badge[2])
            // 상단 우측 배터리와 겹치지 않는다
            val bat = HudRenderPolicy.tripleBatteryRect(w, h)
            assertFalse(badge[0] < bat[2] && bat[0] < badge[2] && badge[1] < bat[3] && bat[1] < badge[3])
        }
    }

    @Test
    fun `V64_2 안경 3상태 라벨은 서로 다른 문구이며 BT 배지 문구가 짧다`() {
        val disconnected = com.rokid.hud.shared.guide.HudLinkStatusPolicy.idleLabel(false, false, 0, true)
        val waiting = com.rokid.hud.shared.guide.HudLinkStatusPolicy.idleLabel(true, false, 0, true)
        val routeWaiting = com.rokid.hud.shared.guide.HudLinkStatusPolicy.idleLabel(true, true, 0, true)
        assertEquals("연결 안 됨", disconnected)
        assertEquals("폰 대기 중", waiting)
        assertEquals("경로 수신 대기", routeWaiting)
        assertEquals(3, setOf(disconnected, waiting, routeWaiting).size)
        // 56px 배지 안에 9px 글씨로 들어간다(한글 1자 ≈ 9px)
        assertTrue("BT 연결".length * 9f <= HudRenderPolicy.TRIPLE_LINK_BADGE_W + 0.01f)
        assertTrue("BT 끊김".length * 9f <= HudRenderPolicy.TRIPLE_LINK_BADGE_W + 0.01f)
    }

    @Test
    fun `V64_3 안경은 3상태 라벨과 BT 배지를 그리고 resync 는 15초 느린 재시도로 배선했다`() {
        val hudView = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(hudView.contains("HudLinkStatusPolicy.idleLabel"))
        assertTrue(hudView.contains("HudLinkStatusPolicy.btBadge"))
        assertTrue(hudView.contains("tripleLinkBadgeRect"))
        // 예전 단일 문구를 그리던 분기는 사라졌다
        assertFalse(hudView.contains("if (isSafeDrivingMode()) \"안전운전 중\" else \"대기 중\""))

        val activity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(activity.contains("shouldRequestV64"))
        assertTrue(activity.contains("shouldResetAttemptsV64"))
        assertTrue(activity.contains("lastResyncGuideSeq"))

        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("if (action == \"voice_report_trigger\" || action == \"voice_report_text\" || action == \"voice_cancel\") markUserVoiceTap()"))
        // 모든 hud_action 을 사용자 음성 세션으로 표시하던 중복 호출이 사라졌다
        assertFalse(bt.contains("markUserVoiceTap()\n        markUserVoiceTap()"))
    }
}
