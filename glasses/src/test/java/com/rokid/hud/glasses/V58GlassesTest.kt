package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.8 안경 테스트 — ⑤ AR 화살표 임박 전환(60m) · ⑥ 음성 AR 방향 수정 · ⑧ AR 차선 가이드 삭제 · 겹침 0건.
 */
class V58GlassesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val view by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val policy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }

    @Test
    fun `8 AR 차선 가이드 레일이 HudView 에서 삭제되고 화살표 렌더링만 남는다`() {
        assertFalse("drawDriveArRail 함수 삭제", view.contains("private fun drawDriveArRail"))
        assertFalse("drawDriveArRail 호출 삭제", view.contains("drawDriveArRail("))
        assertFalse("사다리꼴 레일 스트로크 삭제", view.contains("moveTo(cx - bottomHalf, bottomY)"))
        // 핵심 AR 화살표·회전 정보·차선변경 유도는 유지
        assertTrue(view.contains("private fun drawDriveArOverlay("))
        assertTrue(view.contains("private fun drawDriveTurnChevrons("))
        assertTrue(view.contains("private fun drawDriveTurnInfo("))
        assertTrue(view.contains("private fun drawDriveLaneChangeArrow("))
        assertTrue(view.contains("private fun drawWalkArOverlay("))
        assertTrue(view.contains("v5.8 (8): AR 차선 가이드"))
    }

    @Test
    fun `5 60m 임박 거리와 음성 수정 override 로 AR 방향이 정해진다`() {
        val far = HudRenderPolicy.driveArModeAlignedToManeuver(
            HudRenderPolicy.DriveArMode.STRAIGHT, "turn_left", 120.0)
        assertEquals(HudRenderPolicy.DriveArMode.STRAIGHT, far)
        val near = HudRenderPolicy.driveArModeAlignedToManeuver(
            HudRenderPolicy.DriveArMode.STRAIGHT, "turn_left", 59.9)
        assertEquals(HudRenderPolicy.DriveArMode.TURN_LEFT, near)
        val boundary = HudRenderPolicy.driveArModeAlignedToManeuver(
            HudRenderPolicy.DriveArMode.STRAIGHT, "turn_right", 60.0)
        assertEquals(HudRenderPolicy.DriveArMode.TURN_RIGHT, boundary)
        val justOut = HudRenderPolicy.driveArModeAlignedToManeuver(
            HudRenderPolicy.DriveArMode.STRAIGHT, "turn_right", 60.5)
        assertEquals(HudRenderPolicy.DriveArMode.STRAIGHT, justOut)

        // ⑥ 음성 수정 — 거리 무관 즉시
        assertEquals(
            HudRenderPolicy.DriveArMode.TURN_RIGHT,
            HudRenderPolicy.driveArModeAlignedToManeuver(
                HudRenderPolicy.DriveArMode.STRAIGHT, "turn_left", 400.0, "right")
        )
        assertEquals(
            HudRenderPolicy.DriveArMode.STRAIGHT,
            HudRenderPolicy.driveArModeAlignedToManeuver(
                HudRenderPolicy.DriveArMode.TURN_LEFT, "turn_left", 20.0, "straight")
        )
        // HudView 가 거리와 override 를 함께 넘긴다
        assertTrue(view.contains("state.effectiveManeuver(),\n            effectiveStepDistance(),\n            state.arDirectionOverride"))
    }

    @Test
    fun `6 안경 StateMessage AR 방향 수정값이 프로토콜로 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 90f, speed = 10f, accuracy = 5f,
            distToNextStep = 300.0, stateManeuver = "left", driveArActive = true,
            driveArMode = "turn_left", arDirectionOverride = "right"
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals("right", decoded.arDirectionOverride)
        // 기본값은 빈 문자열(하위 호환)
        assertEquals("", HudState().arDirectionOverride)
        val plain = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg.copy(arDirectionOverride = ""))) as ParsedMessage.State).msg
        assertEquals("", plain.arDirectionOverride)
        // BluetoothClient 가 StateMessage → HudState 로 그대로 옮긴다
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("arDirectionOverride = parsed.msg.arDirectionOverride"))
    }

    @Test
    fun `5 8 v5_8 이후에도 480x640 중앙 AR 과 하단 3분할 겹침은 0건이다`() {
        val w = 480f
        val h = 640f
        assertTrue("480x640 tripleHasNoOverlap", HudRenderPolicy.tripleHasNoOverlap(w, h))
        assertTrue("480x640 tripleHasNoOverlap(좌·우회전 차선)", HudRenderPolicy.tripleHasNoOverlap(w, h, 2))
        assertTrue("480x640 driveArClearOfTriple", HudRenderPolicy.driveArClearOfTriple(w, h))
        assertTrue("480x640 tripleKeepsTopTwoThirdsEmpty", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h))
        val r = HudRenderPolicy.driveArRect(w, h)
        val t = HudRenderPolicy.bottomNavRect(w, h, walking = false, arrowBox = false)
        assertTrue("AR 하단(y=${r[3]}) < 3분할 상단(y=${t[1]})", r[3] <= t[1])
        // 도보 AR 도 3분할과 겹치지 않는다
        val wr = HudRenderPolicy.walkArRect(w, h)
        assertTrue("도보 AR 하단(y=${wr[3]}) < 3분할 상단(y=${t[1]})", wr[3] <= t[1])
    }
}
