package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.8 안경 테스트 — 중앙 화살표·미니맵 방향 일치 · 지하차도 화살표 반전 해소 · 회전교차로 반시계 ·
 * 연속 회전 주의요망 · 이정표 하단 패딩 · 출구 좌우 · 도보 지도 확대.
 */
class V68GlassesTest {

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

    @Test
    fun `V68_1 중앙 화살표는 미니맵 기하 방향과 일치하고 주의요망을 진하게 그린다`() {
        assertTrue(hudView.contains("private fun tripleCenterManeuver(): String"))
        assertTrue(hudView.contains("HudRenderPolicy.turnExitHeadingDeg(state.waypoints, state.turnLat, state.turnLng)"))
        assertTrue(hudView.contains("val centerManeuver = tripleCenterManeuver()"))
        // v1.01 (#3): 거리 옆 아이콘은 지하차도 옆길 문맥에서 ↗/↖ 로 통일(아니면 centerManeuver 그대로)
        assertTrue(hudView.contains("drawManeuverArrow(canvas, startX + iconSize / 2f, rowCy, iconSize, iconManeuver"))
        assertTrue(hudView.contains("val iconManeuver = underpassSideIcon.ifEmpty { centerManeuver }"))
        assertTrue(hudView.contains("state.nextTurnCaution"))
        assertTrue(hudView.contains("주의요망"))
        // 굵기(weight) 강조 지원
        assertTrue(hudView.contains("weight: Float = 1f"))
        assertTrue(hudView.contains("weight = if (state.nextTurnCaution) 1.35f else 1f"))
    }

    @Test
    fun `V68_2 지하차도 포털 화살표는 위 방향으로 통일했다`() {
        val under = hudView.substringAfter("private fun drawTripleUnderpassPortal").substringBefore("private fun drawTripleMobileCameraNotice")
        // v0.80 (ROAD-STRUCTURE-ICONS-01): 지하차도 포털은 둥근 아치(∩)형으로 다시 그렸고 화살표는 위(▲) 방향 그대로다
        // v0.87 (CONFUSING-TWO-LAYER-ICON-01): C · 솔리드 실루엣 — 검정 컷아웃 화살표(위) + 녹색 사다리꼴 몸통
        assertTrue(hudView.contains("v0.87 (CONFUSING-TWO-LAYER-ICON-01): **지하차도 진입 — C · 솔리드 실루엣**"))
        assertTrue(under.contains("drawSolidCutoutArrow(canvas, cx, bodyTop + (bottom - bodyTop) * 0.52f, arrowH)"))
        assertTrue(under.contains("canvas.drawRoundRect(cx - halfW * 1.02f, top"))
        // 예전 아래 방향 화살표 제거
        assertFalse(under.contains("moveTo(cx, ay + s * 0.62f)"))
    }

    @Test
    fun `V68_3 회전교차로 아이콘은 반시계 방향이다`() {
        val rb = hudView.substringAfter("private fun drawRoundaboutArrow").substringBefore("// ── v3.0 하단 3분할")
        assertTrue(rb.contains("val sweepDeg = -280f"))
        assertTrue(rb.contains("val startDeg = 60f"))
        assertTrue(rb.contains("// 진행 방향 단위 벡터(각도 감소 방향): (sinθ, -cosθ)"))
        // 예전 시계 방향 addArc(120f, 280f) 제거
        assertFalse(rb.contains("addArc(rect, 120f, 280f)"))
    }

    @Test
    fun `V68_4 이정표 하단 패딩과 출구 좌우 방향을 보강했다`() {
        assertEquals(21f, HudRenderPolicy.HIGHWAY_SIGNBOARD_LINE_H, 0.001f)
        assertEquals(4f, HudRenderPolicy.HIGHWAY_SIGNBOARD_BOTTOM_PAD, 0.001f)
        val r = HudRenderPolicy.highwaySignboardRect(480f, 640f, 3)
        assertEquals(HudRenderPolicy.HIGHWAY_SIGNBOARD_TOP + 3 * 21f + 4f, r[3], 0.001f)
        assertTrue(HudRenderPolicy.highwaySignboardNoOverlap(480f, 640f, 3))
        // 출구 그림은 상태의 highwayGuideSide 를 우선 사용
        val exit = hudView.substringAfter("private fun drawTripleHighwayExitGraphic").substringBefore("private fun drawTripleMergeGraphic")
        assertTrue(exit.contains("state.highwayGuideSide"))
        assertTrue(exit.contains("\"left\" -> -1"))
        val enter = hudView.substringAfter("private fun drawTripleHighwayEntryGraphic").substringBefore("private fun drawTripleHighwayExitGraphic")
        assertTrue(enter.contains("state.highwayGuideSide"))
    }

    @Test
    fun `V68_5 도보·자전거 안내는 지도를 더 크게 그리고 밝기 설정은 일출 후 평소 일몰 후 최소 4다`() {
        // v0.71 (WALK-01): 도보 확대 2배 — 줌 19·배율 0.6, 반경 22~29m
        assertEquals(19, HudRenderPolicy.tripleMapZoom(true))
        assertEquals(0.6f, HudRenderPolicy.tripleMapScale(true), 0.0001f)
        val r = HudRenderPolicy.tripleMapRadiusM(480f, 640f, 37.5, walking = true)
        assertTrue("도보 반경 $r", r in 33.0..41.0)
        // 안경 탭: 안내 종료 후에도 원터치 음성 제보
        val activity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(activity.contains("startLocalVoiceReport()"))
        assertTrue(activity.contains("btClient.sendHudAction(ACTION_VOICE_REPORT)"))
        // v0.75 (BRIGHT-SYNC-01): 내비 밝기는 안경 기본 밝기 단계와 실시간 연동한다
        assertTrue(activity.contains("BrightnessSyncPolicy.resolve("))
        assertTrue(activity.contains("startBaseBrightnessSync()"))
        assertTrue(activity.contains("readSystemBrightness()"))
        // 밝기 정책(폴백용 자동 커브) 은 그대로 남아 있다
        val policy = repoFile("shared/src/main/java/com/rokid/hud/shared/guide/HudBrightnessPolicy.kt").readText()
        assertTrue(policy.contains("MIN_BRIGHTNESS_LEVEL = 4"))
        // 기본 밝기 연동 정책
        val sync = repoFile("shared/src/main/java/com/rokid/hud/shared/guide/BrightnessSyncPolicy.kt").readText()
        assertTrue(sync.contains("fractionFromSystem"))
        assertTrue(sync.contains("changed("))
    }
}
