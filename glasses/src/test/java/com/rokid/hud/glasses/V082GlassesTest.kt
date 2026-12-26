package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.82 안경 HUD 회귀 테스트 —
 *  #12 신호 배지 왼쪽 칸 슬롯 이동 · #1 상단 카메라 글자 차단 · 부수 발견 상단 도로알림-배터리 겹침 0 ·
 *  #4 헷갈리는 분기 도식 · #9 고속 진입 주의 도식 · #14 고가 비교 좌우 · #15 2연속 분기 위아래 라벨.
 */
class V082GlassesTest {

    private val hudView: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    private fun repoFile(path: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("repo file not found: $path")
    }

    @Test
    fun `V082_1 신호 배지는 왼쪽 칸 빈 소요시간 슬롯으로 옮겨 카메라 칩과 함께 떠도 겹침 0 이다`() {
        // 슬롯 = 왼쪽 칸 etaDuration 자리
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)) {
            val slot = HudRenderPolicy.tripleSignalBadgeRect(w, h)
            val eta = HudRenderPolicy.tripleEtaDurationRect(w, h)
            assertTrue("${w.toInt()}x${h.toInt()} 신호 슬롯=etaDuration", slot.contentEquals(eta))
            // 왼쪽 칸 안에 있고 가이드 구역(카메라 칩 자리)과 겹치지 않는다
            val zone = HudRenderPolicy.tripleGuideZone(w, h, false)
            assertFalse("가이드 구역과 겹침", HudRenderPolicy.rectsIntersect(slot, zone))
            val chip = HudRenderPolicy.tripleCameraChipRect(w, h, false)
            assertFalse("카메라 칩과 겹침", HudRenderPolicy.rectsIntersect(slot, chip))
            // 신호 배지가 켜지면 시트 목록엔 signalBadge 만, etaDuration 은 빠진다(둘 중 하나)
            val names = HudRenderPolicy.tripleElementRects(w, h, 4, false, cameraAlert = true, signalBadge = true).map { it.first }
            assertTrue(names.contains("signalBadge"))
            assertFalse(names.contains("etaDuration"))
            assertTrue(names.contains("cameraChip"))
            // 카메라 칩 + 신호 배지 동시 상태 겹침 0
            assertTrue(HudRenderPolicy.tripleHasNoOverlap(w, h, 4, false, cameraAlert = true, signalBadge = true))
            assertTrue(HudRenderPolicy.tripleHasNoOverlap(w, h, 4, true, cameraAlert = true, signalBadge = true))
        }
        // 기존 3인자 exact-string 보존 + 라벨 병기
        assertEquals("[▲ 진행 12s]", HudRenderPolicy.tripleSignalBadge("green", 12))
        assertEquals("[▲ 진행 12s] 직진", HudRenderPolicy.tripleSignalBadgeWithLabel("green", 12, false, "직진"))
        assertEquals("[▲ 진행 12s]", HudRenderPolicy.tripleSignalBadgeWithLabel("green", 12, false, "  "))
        assertEquals("[■ 정지 25s] 3현시", HudRenderPolicy.tripleSignalBadgeWithLabel("red", 25, false, "3현시"))
        assertEquals("", HudRenderPolicy.tripleSignalBadgeWithLabel("", -1, false, "직진"))
    }

    @Test
    fun `V082_2 상단 도로알림 칩은 단속카메라 종류를 글자로 띄우지 않고 하단 카메라 그림 칩으로만 보여 준다`() {
        for (k in listOf("fixed_camera", "mobile_camera", "cam_fixed", "cam_mobile", "signal_camera", "signal_speed_camera")) {
            assertTrue(k, HudRenderPolicy.roadAlertIsCameraKind(k))
            assertFalse(k, HudRenderPolicy.roadAlertChipVisible(k, "카메라", 120))
        }
        assertFalse(HudRenderPolicy.roadAlertIsCameraKind("construction"))
        assertTrue(HudRenderPolicy.roadAlertChipVisible("construction", "", 120))
        assertTrue(HudRenderPolicy.roadAlertChipVisible("school_zone", "어린이보호구역", 80))
        assertEquals("신호위반 단속", HudRenderPolicy.roadAlertKindLabel("signal_camera"))
        assertEquals("신호·과속 단속", HudRenderPolicy.roadAlertKindLabel("signal_speed_camera"))
        // HudView 상단 칩은 카메라 종류면 그리지 않는다
        assertTrue(hudView.contains("if (HudRenderPolicy.roadAlertIsCameraKind(kind)) return"))
    }

    @Test
    fun `V082_3 부수 발견 상단 도로알림 칩은 배터리와 480·320·480×480 에서 겹치지 않는다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)) {
            val chip = HudRenderPolicy.roadAlertChipRect(w, h)
            val bat = HudRenderPolicy.tripleBatteryRect(w, h)
            assertFalse("${w.toInt()}x${h.toInt()} 도로알림-배터리 겹침", HudRenderPolicy.rectsIntersect(chip, bat))
            assertTrue("${w.toInt()}x${h.toInt()} 화면 안", chip[0] >= 0f && chip[2] <= w && chip[1] >= 0f && chip[3] <= h)
            assertTrue("${w.toInt()}x${h.toInt()} 전 요소 겹침 0", HudRenderPolicy.roadAlertChipNoOverlap(w, h))
        }
        // 480×640 기존 계약(가운데 부근) 유지
        val r = HudRenderPolicy.roadAlertChipRect(480f, 640f)
        assertTrue(r[0] < 240f && r[2] > 240f)
    }

    @Test
    fun `V082_4 헷갈리는 연속 분기 도식과 고속 진입 주의 전용 도식이 안경에 배선돼 있다`() {
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.ConfusingForkPolicy.detect("))
        assertTrue(hudView.contains("else if (confusingFork != null) drawTripleConfusingForkDiagram(canvas, w, h, confusingFork)"))
        assertTrue(hudView.contains("private fun drawTripleConfusingForkDiagram(canvas: Canvas, w: Float, h: Float, f: com.rokid.hud.shared.guide.ConfusingForkPolicy.ConfusingFork)"))
        val body = hudView.substringAfter("private fun drawTripleConfusingForkDiagram(").take(2600)
        assertTrue(body.contains("\"! \" + f.label"))
        // #9: CAUTION 은 합류 그림이 아니라 주의 전용 비교 도식
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.LaneForkKind.HIGHWAY_CAUTION -> drawTripleHighwayCautionGraphic(canvas, w, h)"))
        assertTrue(hudView.contains("private fun drawTripleHighwayCautionGraphic(canvas: Canvas, w: Float, h: Float)"))
        assertTrue(hudView.contains("! 고속도로 진입 주의"))
        // #14 고가 비교 좌우 인자 · #15 2연속 분기 위아래 라벨
        assertTrue(hudView.contains("private fun drawTripleOverpassCompare(canvas: Canvas, w: Float, h: Float, highlightLeft: Boolean = false)"))
        assertTrue(hudView.contains("JunctionComparePolicy.overpassHighlightLeft(activeManeuver(), activeInstruction())"))
        assertTrue(hudView.contains("val ourSide = if (highlightLeft) -1f else 1f"))
        assertTrue(hudView.contains("DoubleJctPolicy.diagramBottomLabel(j)"))
        assertTrue(hudView.contains("j.secondLabel"))
    }
}
