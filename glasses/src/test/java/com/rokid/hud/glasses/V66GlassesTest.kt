package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.6 안경 테스트 — 연동 HUD **방향 아이콘 미감지 텍스트 폴백**.
 *
 * 네이버지도 차량 알림의 커스텀 `RemoteViews` 에서 회전 아이콘 방향을 읽지 못하면
 * `maneuver` 가 빈 문자열로 온다. 이때 직진 화살표로 오인시키지 않고 거리 숫자만
 * 텍스트로 보여 주며(예: `69m` + `(아이콘 미감지)`), 지명·도착 시각·남은 시간은 그대로 표시한다.
 */
class V66GlassesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val hudPolicy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }

    @Test
    fun `V66G_1 방향 아이콘이 없으면 거리만 텍스트로 그리고 직진 화살표로 지어내지 않는다`() {
        assertTrue(HudRenderPolicy.mirrorTextOnlyFallback("", "69m"))
        assertTrue(HudRenderPolicy.mirrorTextOnlyFallback(null, "69m"))
        assertFalse("방향이 있으면 화살표", HudRenderPolicy.mirrorTextOnlyFallback("left", "69m"))
        assertFalse("거리도 없으면 그리지 않음", HudRenderPolicy.mirrorTextOnlyFallback("", ""))
        assertFalse(HudRenderPolicy.mirrorTextOnlyFallback("right", "300m"))
        assertEquals("(아이콘 미감지)", HudRenderPolicy.MIRROR_NO_ICON_LABEL)
        // HudView: 텍스트 폴백 분기가 화살표 분기보다 먼저다
        val fbIdx = hudView.indexOf("if (HudRenderPolicy.mirrorTextOnlyFallback(maneuver, distText)) {")
        assertTrue(fbIdx > 0)
        val arrowIdx = hudView.indexOf("} else if (maneuver.isNotBlank() || distText.isNotBlank()) {", fbIdx)
        assertTrue(arrowIdx > fbIdx)
        assertTrue(hudView.contains("HudRenderPolicy.MIRROR_NO_ICON_LABEL, cx, rowCy + 17f, missPaint"))
        // 기존 화살표 그리기는 그대로 남는다
        assertTrue(hudView.contains("drawManeuverArrow(canvas, startX + iconSize / 2f, rowCy, iconSize, maneuver)"))
    }

    @Test
    fun `V66G_2 네이버 차량 알림 값이 연동 HUD 상태로 표시된다`() {
        val state = HudState(
            mirrorMode = true,
            mirrorSource = "naver",
            mirrorEtaText = "도착 15:10",
            mirrorRemainText = "남은 19분 · 6.8km",
            roadName = "경인교육대학교",
            distToNextStep = 69.0,
            stateManeuver = "",
            travelMode = "driving"
        )
        assertEquals("네이버내비 알림", HudRenderPolicy.mirrorSourceLabel(state.mirrorSource))
        assertEquals("도착 15:10 · 19분", HudRenderPolicy.mirrorCenterEtaLine(state.mirrorEtaText, state.mirrorRemainText))
        assertEquals("69m", HudRenderPolicy.mirrorDistanceText(69))
        assertEquals("6.8km", HudRenderPolicy.mirrorDistanceText(6800))
        assertTrue(HudRenderPolicy.mirrorHudActive(state.mirrorMode))
        assertTrue(HudRenderPolicy.mirrorTextOnlyFallback(state.stateManeuver, HudRenderPolicy.mirrorDistanceText(69)))
        // 직진 중 가운데 60% 는 비워 둔다(방향 없음 → 보조 차선 힌트 0)
        assertTrue(HudRenderPolicy.mirrorCenterBlank(true, "", 69, ""))
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "", 69, "우회전 → 우측 차선"))
    }
}
