package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.HudAdaptivePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v6.0 안경 회귀 테스트 — P0-4 화살표 게이트 · G5-03 축약 배지 · R7-07 초록 통일 · 적응형 프레임. */
class V60GlassesTest {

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
    fun `P0_4 원거리에서는 안경 방향이 straight 로 게이트된다`() {
        // 4.6km 전 좌회전 → straight
        assertEquals("straight", ElasticDisplayPolicy.gatedManeuverForDisplay("left", 4600.0, 50.0))
        // 교차로 임박 40m → 좌회전 유지
        assertEquals("left", ElasticDisplayPolicy.gatedManeuverForDisplay("left", 40.0, 50.0))
    }

    @Test
    fun `G5_3 3분할 경고 배지는 핵심 토큰을 앞에 둔다`() {
        // 카메라: 제한속도가 앞으로
        val cam = HudRenderPolicy.tripleCompactWarning("! 320m 전방 과속카메라 · 제한 50km/h")
        assertTrue("카메라 축약: $cam", cam.startsWith("! 제한 50km/h"))
        assertTrue(cam.contains("320m"))
        // 구간단속: 평균이 앞으로
        val sec = HudRenderPolicy.tripleCompactWarning("! 구간단속 1.2km 남음 · 평균 78km/h")
        assertTrue("구간단속 축약: $sec", sec.startsWith("! 평균 78km/h"))
        // 보호구역: 서행이 앞으로
        val sz = HudRenderPolicy.tripleCompactWarning("! 효제초등학교 안 · 서행")
        assertTrue("보호구역 축약: $sz", sz.startsWith("! 서행"))
        // 핵심 토큰 없는 문장은 그대로
        assertEquals("! 진입 주의", HudRenderPolicy.tripleCompactWarning("! 진입 주의"))
    }

    @Test
    fun `R7_07 안경 팔레트는 00FF66 계열로 통일된다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertFalse("구형 초록 #00FF00 잔존", view.contains("parseColor(\"#00FF00\")"))
        assertFalse("구형 초록 #00CC00 잔존", view.contains("parseColor(\"#00CC00\")"))
        assertFalse("구형 초록 #004400 잔존", view.contains("parseColor(\"#004400\")"))
        assertFalse("구형 초록 #008800 잔존", view.contains("parseColor(\"#008800\")"))
        assertTrue(view.contains("parseColor(\"#00FF66\")"))
    }

    @Test
    fun `P3_6 HudView 방위 평활은 dt 기반이다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("OffRouteHeadingPolicy.stepDisplayBearing(") || view.contains("HeadingUpPolicy.smoothBearingDegDt("))
        assertTrue(view.contains("drawDtMs"))
    }

    @Test
    fun `v0_75 AR 프레임 루프는 삭제되고 GPS 약화 시 경로선 스타일을 바꾼다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertFalse("AR 프레임 루프 삭제", view.contains("HudAdaptivePolicy.arFrameDelayMs("))
        assertTrue(view.contains("applyGpsConfidenceStyle("))
        // 정책 자체는 호환용으로 남아 있다
        assertTrue(HudAdaptivePolicy.arFrameDelayMs(5_000L, true) == HudAdaptivePolicy.FRAME_MS_IDLE_AR)
    }

    @Test
    fun `R7_05 지도에 OSM CARTO 출처 표시가 있다`() {
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("org.osmdroid.views.overlay.CopyrightOverlay"))
    }

    @Test
    fun `B5_05 재연결 시 경로 스텝 목록 현재 스텝을 재전송한다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("cachedRouteMsg"))
        assertTrue(svc.contains("cachedStepsListMsg"))
        assertTrue(svc.contains("cachedStepMsg"))
        assertTrue(svc.contains("ProtocolCodec.encodeRoute(it)"))
    }
}
