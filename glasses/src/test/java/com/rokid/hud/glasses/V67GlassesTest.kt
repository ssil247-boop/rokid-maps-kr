package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.LaneForkKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.7 안경 HUD 테스트 — 1·2·3·4·5·6·7번 안경 쪽 표시 정책과 화면 겹침 0 검사.
 */
class V67GlassesTest {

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
    private val hudState by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    // ── 1. 카메라 거리 표시 상한 확대 ────────────────────────────────────────

    @Test
    fun `V67G_1 카메라 경고·표시 상한이 1,000m 로 확대됐다`() {
        // 폰이 속도별 탄력 범위 안일 때만 cameraDistM 을 보내고, 안경은 1,000m 까지 받는다
        assertTrue(hudView.contains("CAMERA_ALERT_RANGE_M = com.rokid.hud.shared.guide.SpeedCameraRangePolicy.MAX_DISPLAY_M"))
        assertTrue(HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(cameraDistM = 900, cameraLimitKmh = 100)) != null)
        val w = HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(cameraDistM = 950, cameraLimitKmh = 100))!!
        assertTrue(w.text.contains("950m"))
        assertTrue(HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(cameraDistM = 1001)) == null)
    }

    // ── 4. 지하차도 포털 ────────────────────────────────────────────────────

    @Test
    fun `V67G_4 지하차도 진입이면 터널과 다른 지하차도 입구 그림을 그린다`() {
        assertEquals("tunnel", HudRenderPolicy.triplePortalKind("tunnel", ""))
        assertEquals("underpass", HudRenderPolicy.triplePortalKind("", "enter"))
        assertEquals("", HudRenderPolicy.triplePortalKind("", "side"))
        assertEquals("", HudRenderPolicy.triplePortalKind("", ""))
        assertTrue(HudRenderPolicy.tripleShowsUnderpassPortal("", "enter"))
        assertTrue(HudRenderPolicy.tripleShowsUnderpassPortal("tunnel", ""))
        assertFalse(HudRenderPolicy.tripleShowsUnderpassPortal("", "side"))
        // 기존 터널 판정은 그대로(터널만)
        assertTrue(HudRenderPolicy.tripleShowsTunnelPortal("tunnel", ""))
        assertFalse(HudRenderPolicy.tripleShowsTunnelPortal("", "enter"))
        // HudView: 지하차도 전용 함수가 있고 지하차도 분기에서 불린다
        assertTrue(hudView.contains("private fun drawTripleUnderpassPortal("))
        assertTrue(hudView.contains("HudRenderPolicy.tripleShowsUnderpassPortal(state.structureKind, state.underpass)"))
        assertTrue(hudView.contains("drawTripleUnderpassPortal(canvas, w, h)"))
    }

    // ── 3·6. 교차로 차선 강조(채움) · 갈림길 전용 도형 ──────────────────────

    @Test
    fun `V67G_3 교차로 진행 차선은 채움으로 강조하고 갈림길 도형을 통일했다`() {
        // 진행 차선 = 밝은 초록 채움 상자 + 배경색(검정) 화살표
        assertTrue(hudView.contains("v6.7 (3)"))
        assertTrue(hudView.contains("style = Paint.Style.FILL; color = tripleLaneActiveColor"))
        assertTrue(hudView.contains("drawTripleLaneShape(canvas, ccx, ccy - 1.5f, shape, Color.BLACK"))
        // 갈림길 종류별 전용 그림이 모두 있다
        for (fn in listOf(
            "drawTripleHighwayEntryGraphic(", "drawTripleHighwayExitGraphic(",
            "drawTripleMergeGraphic(", "drawTripleOverpassGraphic(", "drawTripleMobileCameraNotice("
        )) {
            assertTrue("HudView 누락: $fn", hudView.contains("private fun $fn"))
        }
        assertTrue(HudView_forkKind())
        // HudRenderPolicy 위임
        assertEquals(LaneForkKind.HIGHWAY_ENTER, HudRenderPolicy.tripleForkKind("straight", "", "", "enter", "", ""))
        assertEquals(LaneForkKind.HIGHWAY_EXIT, HudRenderPolicy.tripleForkKind("straight", "", "", "", "", "exit"))
        assertEquals(LaneForkKind.UNDERPASS, HudRenderPolicy.tripleForkKind("straight", "", "enter", "", "", ""))
        assertEquals(LaneForkKind.INTERSECTION, HudRenderPolicy.tripleForkKind("turn_left", "L,L,-,-", "", "", "", ""))
        assertEquals(LaneForkKind.NONE, HudRenderPolicy.tripleForkKind("straight", "", "", "", "", ""))
    }

    private fun HudView_forkKind(): Boolean {
        // HudView 가 정책 함수로 갈림길 종류를 물어 각 전용 그림으로 분기한다
        return hudView.contains("HudRenderPolicy.tripleForkKind(") &&
            hudView.contains("LaneForkKind.HIGHWAY_ENTER -> drawTripleHighwayEntryGraphic") &&
            hudView.contains("LaneForkKind.HIGHWAY_EXIT -> drawTripleHighwayExitGraphic")
    }

    // ── 5. 톨게이트 요금 + 출처 꼬리표 ───────────────────────────────────────

    @Test
    fun `V67G_5 톨게이트 요금은 출처 꼬리표와 함께 표시하고 추정은 예상 요금 출처 미확인으로 구분한다`() {
        val estimate = HudRenderPolicy.tripleTollLine("인천TG", 2100, "estimate", 420)
        assertTrue(estimate.contains("인천TG"))
        assertTrue(estimate.contains("2,100원"))
        assertTrue(estimate.contains("예상 요금·출처 미확인"))
        val tmap = HudRenderPolicy.tripleTollLine("인천TG", 2100, "tmap", 420)
        assertTrue(tmap.contains("경로 요금"))
        assertFalse(tmap.contains("출처 미확인"))
        // 500m 밖·이름 없음 → 빈 문자열
        assertEquals("", HudRenderPolicy.tripleTollLine("인천TG", 2100, "estimate", 501))
        assertEquals("", HudRenderPolicy.tripleTollLine("", 2100, "estimate", 420))
        // 경고 배너도 출처를 구분한다
        val warn = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(tollName = "인천TG", tollFareWon = 2100, tollDistM = 420, tollFareSource = "estimate")
        )!!
        assertTrue(warn.text.contains("예상 요금 · 출처 미확인"))
        val warnReal = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(tollName = "인천TG", tollFareWon = 2100, tollDistM = 420, tollFareSource = "tmap")
        )!!
        assertTrue(warnReal.text.contains("경로 요금"))
        // HudView 가 톨게이트 줄을 그리고, 같은 경고 배지를 중복으로 넣지 않는다
        assertTrue(hudView.contains("drawTripleTollLine(canvas, w, h, tollLine)"))
        assertTrue(hudView.contains("warn.priority == HudRenderPolicy.WARNING_PRIORITY_TOLLGATE && tollLine.isNotBlank()"))
    }

    // ── 2. 이동식 카메라 즉시 표시 ──────────────────────────────────────────

    @Test
    fun `V67G_2 이동식 카메라 제보 직후 안경 HUD 에 그림과 문구를 표시한다`() {
        assertFalse(HudState().mobileCameraNotice)
        assertTrue(hudState.contains("val mobileCameraNotice: Boolean = false"))
        assertTrue(btClient.contains("mobileCameraNotice = parsed.msg.mobileCameraNotice"))
        assertEquals("이동식 카메라 제보됨", HudRenderPolicy.tripleMobileCameraNoticeText(true))
        assertEquals("", HudRenderPolicy.tripleMobileCameraNoticeText(false))
        assertTrue(hudView.contains("if (isDriving() && state.mobileCameraNotice)"))
        assertTrue(hudView.contains("drawTripleMobileCameraNotice(canvas, w, h)"))
    }

    // ── 7. 고속도로 이정표 ──────────────────────────────────────────────────

    @Test
    fun `V67G_7 고속도로 이정표 - 우측 상단 최대 3줄 · 겹침 0 · 데이터 없으면 안 그림`() {
        val lines = HudRenderPolicy.highwaySignboardLines("JC|공항신도시JC|9800\nIC|공항입구JC|7000\nIC|금산IC|5300")
        assertEquals(listOf("JC 공항신도시JC 9.8km", "IC 공항입구JC 7km", "IC 금산IC 5.3km"), lines)
        assertTrue(HudRenderPolicy.highwaySignboardLines("").isEmpty())
        assertTrue(HudRenderPolicy.highwaySignboardLines(null).isEmpty())

        // 480×640 · 320×480 · 480×480 모두 겹침 0
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 480f to 480f)) {
            assertTrue("겹침 ${w}x$h", HudRenderPolicy.highwaySignboardNoOverlap(w, h, 3))
            val r = HudRenderPolicy.highwaySignboardRect(w, h, 3)
            assertTrue("화면 안", r[0] >= 0f && r[2] <= w + 0.01f && r[1] >= 0f && r[3] <= h + 0.01f)
            // 하단 3분할 띠(2/3 지점)보다 위
            assertTrue("3분할과 분리", r[3] <= HudRenderPolicy.tripleBandTop(h))
        }
        // HudView 가 3분할 레이아웃에서 이정표를 그리고, 데이터가 없으면 그리지 않는다
        assertTrue(hudView.contains("drawTripleHighwaySignboard(canvas, w, h)"))
        assertTrue(hudView.contains("val lines = HudRenderPolicy.highwaySignboardLines(state.highwayAheads)"))
        assertTrue(hudView.contains("if (lines.isEmpty()) return"))
    }

    // ── 3분할 겹침 0 회귀 ───────────────────────────────────────────────────

    @Test
    fun `V67G_8 3분할 HUD 겹침 0 유지 - 480x640 과 640x480`() {
        assertTrue(HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 4))
        assertTrue(HudRenderPolicy.tripleHasNoOverlap(640f, 480f, 4))
        assertTrue(HudRenderPolicy.tripleBatteryNoOverlap(480f, 640f, 4))
        assertTrue(HudRenderPolicy.tripleBatteryNoOverlap(320f, 480f, 4))
        assertTrue(HudRenderPolicy.tripleLinkBadgeNoOverlap(480f, 640f, 4))
        // 새 필드가 HudState·BluetoothClient 에 배선됐다
        for (f in listOf("tollFareSource", "highwayAheads")) {
            assertTrue("HudState 누락 $f", hudState.contains("val $f:"))
            assertTrue("BluetoothClient 누락 $f", btClient.contains("$f = parsed.msg.$f"))
        }
    }
}
