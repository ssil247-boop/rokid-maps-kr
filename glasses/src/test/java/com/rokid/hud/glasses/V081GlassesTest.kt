package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.81 glasses 회귀 테스트 —
 *  MINIMAP-CONGESTION-LINE-CUT-01 · MAP-SPEED-AUTO-ZOOM-01 · TURN-ARROW-SPEED-ADAPTIVE-DIST-01 ·
 *  REMAINING-TIME-DIST-SINGLE-LINE-01 · TURN-ARROW-DIRECTION-LABEL-01 · CAM-ICON-VISIBLE-BANNER-01.
 */
class V081GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val hudView: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val policy: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }

    // ── 1. MINIMAP-CONGESTION-LINE-CUT-01 ────────────────────────────────────

    @Test
    fun `V081_g1 미니맵 혼잡 구간은 검정 덮어쓰기를 없애고 밝은 헤일로·점선으로 바꿨다`() {
        val miniMapBody = hudView.substringAfter("private fun drawTripleMiniMap(").substringBefore("private fun drawTripleTransitPois(")
        // 예전 검정(#001809) 덮어쓰기 삭제 — 혼잡 구간 렌더링을 하는 미니맵 본문 안에 검정 덮어쓰기가 없다
        assertFalse(miniMapBody.contains("Color.rgb(0x00, 0x18, 0x09)"))
        assertFalse(miniMapBody.contains("0x00, 0x18, 0x09"))
        // 새 정책 사용: 경로선(#00FF66) 유지 + 바깥 윤곽선 + 밝은 점선 헤일로
        assertTrue(miniMapBody.contains("MinimapCongestionStylePolicy.isCongested(lv)"))
        assertTrue(miniMapBody.contains("MinimapCongestionStylePolicy.outerHaloStroke(lv, coreStroke)"))
        assertTrue(miniMapBody.contains("MinimapCongestionStylePolicy.dottedDashIntervals(lv)"))
        assertTrue(miniMapBody.contains("MinimapCongestionStylePolicy.haloRgb()"))
        assertTrue(miniMapBody.contains("MinimapCongestionStylePolicy.doubleOutline(lv)"))
        // 경로선 코어는 그대로 그린다
        assertTrue(miniMapBody.contains("canvas.drawPath(path, tripleRouteCorePaint)"))
        // 교차로 집중 모드 130m 원형 컷은 전체화면 지도 한 곳에만 — 미니맵(drawTripleMiniMap) 에는 없다
        val focusUses = Regex("FOCUS_RADIUS_M").findAll(hudView).count()
        assertEquals("FOCUS_RADIUS_M 은 전체화면 지도 clipRadiusM 한 곳만: $focusUses", 1, focusUses)
        assertFalse(miniMapBody.contains("clipRadiusM"))
    }

    // ── 2. MAP-SPEED-AUTO-ZOOM-01 · TURN-ARROW-SPEED-ADAPTIVE-DIST-01 ────────

    @Test
    fun `V081_g2 지도 배율은 차량 속도 3구간에 따라 확대·축소하고 교차로 확대가 우선한다`() {
        val base = HudRenderPolicy.TRIPLE_MAP_SCALE
        // 저속(×1.22) 확대 · 중속(×1) 기준 · 고속(×0.86) 축소
        assertEquals(base * 1.22f, HudRenderPolicy.tripleMapScale(false, 0f, false, 0f, 1.22f), 0.001f)
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, 0f, false, 0f, 1.0f), 0.0001f)
        assertEquals(base * 0.86f, HudRenderPolicy.tripleMapScale(false, 0f, false, 0f, 0.86f), 0.001f)
        // 교차로 확대(1.85배)가 더 크면 교차로 우선 — 곱하지 않는다
        assertEquals(base * 1.85f, HudRenderPolicy.tripleMapScale(false, 0f, false, 1f, 0.86f), 0.001f)
        assertEquals(base * 1.85f, HudRenderPolicy.tripleMapScale(false, 0f, false, 1f, 1.22f), 0.001f)
        // 기존 4-인자 호출은 속도 배율 1.0 기본값으로 그대로
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, 0f, false, 0f), 0.0001f)
        // 도보는 속도 배율을 쓰지 않는다
        assertEquals(HudRenderPolicy.TRIPLE_WALK_MAP_SCALE, HudRenderPolicy.tripleMapScale(true, 0f, false, 1f, 0.86f), 0.0001f)

        // HudView 배선
        assertTrue(hudView.contains("SpeedAutoZoomPolicy.nextTier((state.speed * 3.6f).toDouble(), speedZoomTier)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleMapScaleFor("))
        // 화살표 탄력 거리도 같은 3구간 + 히스테리시스 티어를 넘긴다
        assertTrue(hudView.contains("SpeedAutoZoomPolicy.nextTier(\n            (state.speed * 3.6f).toDouble(), turnLookTier"))
        assertTrue(hudView.contains("tier = turnLookTier"))
    }

    // ── 3. REMAINING-TIME-DIST-SINGLE-LINE-01 ────────────────────────────────

    @Test
    fun `V081_g3 남은 시간과 거리는 왼쪽 칸 한 줄에 표시한다`() {
        assertEquals("18분 · 3.2km", HudRenderPolicy.tripleRemainingTimeDistLabel(18, 3210))
        assertEquals("1시간 23분 · 45.2km", HudRenderPolicy.tripleRemainingTimeDistLabel(83, 45200))
        assertEquals("850m", HudRenderPolicy.tripleRemainingTimeDistLabel(-1, 850))
        assertEquals("18분", HudRenderPolicy.tripleRemainingTimeDistLabel(18, -1))
        assertEquals("", HudRenderPolicy.tripleRemainingTimeDistLabel(-1, -1))

        val w = 480f
        val h = 640f
        val rr = HudRenderPolicy.tripleRemainRect(w, h)
        val left = HudRenderPolicy.tripleLeftZone(w, h)
        assertTrue(rr[0] >= left[0] && rr[2] <= left[2] + 0.01f)
        assertTrue(rr[3] <= HudRenderPolicy.tripleStatusRect(w, h)[1] + 0.01f)
        assertTrue(HudRenderPolicy.tripleHasNoOverlap(w, h, 4, false))
        assertTrue(HudRenderPolicy.tripleHasNoOverlap(w, h, 4, true))

        // HudView 는 한 줄 라벨을 쓰고, 예전 별도 거리 줄(tripleRemainingLabel)은 쓰지 않는다
        assertTrue(hudView.contains("HudRenderPolicy.tripleRemainingTimeDistLabel(state.etaMinutes, state.remainingDestDistM)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleRemainRect(w, h)"))
        assertFalse(hudView.contains("HudRenderPolicy.tripleRemainingLabel(state.remainingDestDistM)"))
        assertTrue(policy.contains("fun tripleRemainingTimeDistLabel(etaMinutes: Int, distM: Int): String"))
    }

    // ── 4. TURN-ARROW-DIRECTION-LABEL-01 ─────────────────────────────────────

    @Test
    fun `V081_g4 방향 화살표에 방면 글자를 함께 표시한다`() {
        // v0.96 (#1·#4): 교차로 위치명(사거리)은 방면 후보에서 빠지고 도로명이 먼저
        assertEquals("봉오대로", com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.label("가정역 사거리에서 좌회전", "봉오대로"))
        assertEquals("봉오대로", com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.label("좌회전", "봉오대로"))
        // v0.89 (#3): 화면은 `○○ 방향` — screenLabel 로 통일
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.screenLabel("))
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.combinedLabel("))
        assertTrue(hudView.contains("val isTurnArrow = centerManeuver.isNotBlank() &&"))
    }

    // ── 5. CAM-ICON-VISIBLE-BANNER-01 ────────────────────────────────────────

    @Test
    fun `V081_g5 카메라 경고는 하단 우측 큰 그림+작은 종류 글자+거리만 - 긴 글자 삭제`() {
        // 정책: 종류 글자 · 거리 · 칩 범위
        assertEquals("(과속)", HudRenderPolicy.cameraChipKindLabel("speed", false))
        assertEquals("(신호)", HudRenderPolicy.cameraChipKindLabel("signal_only", false))
        assertEquals("(신호·과속)", HudRenderPolicy.cameraChipKindLabel("signal_speed", false))
        assertEquals("(구간)", HudRenderPolicy.cameraChipKindLabel("section", false))
        assertEquals("(이동식)", HudRenderPolicy.cameraChipKindLabel("mobile", true))
        assertEquals("(과속)", HudRenderPolicy.cameraChipKindLabel("", false))
        assertEquals("200m", HudRenderPolicy.cameraChipDistanceLabel(200))
        assertEquals("1.0km", HudRenderPolicy.cameraChipDistanceLabel(1000))
        assertTrue(HudRenderPolicy.cameraChipActive(1, 1000))
        assertTrue(HudRenderPolicy.cameraChipActive(300, 1000))
        assertFalse(HudRenderPolicy.cameraChipActive(-1, 1000))
        assertFalse(HudRenderPolicy.cameraChipActive(0, 1000))

        // 3분할 겹침 0 — 카메라 칩이 뜬 상태(다다음 예고·대중교통 도착 줄 대체)로 4개 해상도 × 양쪽 배치
        // v0.82 (부수 발견): 해상도 루프에 480×480 추가(480·320·480·640 누락)
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)) {
            for (mapOnRight in listOf(false, true)) {
                val tag = "${w.toInt()}x${h.toInt()} mapOnRight=$mapOnRight"
                assertTrue("$tag 카메라 칩 겹침", HudRenderPolicy.tripleHasNoOverlap(w, h, 4, mapOnRight, cameraAlert = true))
                assertTrue("$tag 카메라 칩+신호 배지 겹침", HudRenderPolicy.tripleHasNoOverlap(w, h, 4, mapOnRight, cameraAlert = true, signalBadge = true))
                assertTrue("$tag 신호 배지 겹침", HudRenderPolicy.tripleHasNoOverlap(w, h, 4, mapOnRight, cameraAlert = false, signalBadge = true))
                assertTrue("$tag 상단 도로알림-배터리 겹침", HudRenderPolicy.roadAlertChipNoOverlap(w, h))
                assertTrue("$tag 상단 2/3 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h, 4, mapOnRight))
                val chip = HudRenderPolicy.tripleCameraChipRect(w, h, mapOnRight)
                val zone = HudRenderPolicy.tripleGuideZone(w, h, mapOnRight)
                assertTrue("$tag 칩이 안내 구역 안", chip[0] >= zone[0] - 0.01f && chip[2] <= zone[2] + 0.01f &&
                    chip[1] >= zone[1] - 0.01f && chip[3] <= zone[3] + 0.01f)
                val badge = HudRenderPolicy.tripleBadgeRect(w, h, mapOnRight)
                assertFalse("$tag 칩-배지 겹침", HudRenderPolicy.rectsIntersect(chip, badge))
                val status = HudRenderPolicy.tripleStatusRect(w, h)
                assertFalse("$tag 칩-상태줄 겹침", HudRenderPolicy.rectsIntersect(chip, status))
                // 칩이 뜨면 nextTurn·transitArrival 은 요소 목록에서 빠진다
                val names = HudRenderPolicy.tripleElementRects(w, h, 4, mapOnRight, cameraAlert = true).map { it.first }
                assertTrue(names.contains("cameraChip"))
                assertFalse(names.contains("nextTurn"))
                assertFalse(names.contains("transitArrival"))
                // 모서리 칩은 화면 안
                val corner = HudRenderPolicy.cornerCameraChipRect(w, h)
                assertTrue(corner[0] >= 0f && corner[2] <= w && corner[1] >= 0f && corner[3] <= h)
            }
        }

        // HudView 배선: 큼직한 그림 + 작은 글자 + 거리
        assertTrue(hudView.contains("private fun drawCameraAlertChip(canvas: Canvas, w: Float, h: Float, mode: MapLayoutMode)"))
        assertTrue(hudView.contains("drawCameraAlertChip(canvas, w, h, mode)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleCameraChipRect(w, h, state.mapOnRight)"))
        assertTrue(hudView.contains("HudRenderPolicy.cornerCameraChipRect(w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.cameraChipKindLabel(state.cameraKind, state.cameraIsMobile)"))
        assertTrue(hudView.contains("HudRenderPolicy.cameraChipDistanceLabel(state.cameraDistM)"))
        assertTrue(hudView.contains("drawCameraKindGlyph(canvas, iconCx, iconCy, iconSize, iconKind)"))
        // 미니맵 카메라 마커 시인성 보강
        assertTrue(HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS >= 9f)
        assertTrue(policy.contains("const val TRIPLE_CAMERA_MARKER_RADIUS = 9.6f"))

        // 기존 긴 카메라 글자 표시 삭제 — 안전운전 패널·미니 스플릿·상태줄·경고 배너 입력
        assertFalse(hudView.contains("m 전방 \$what"))
        assertFalse(hudView.contains("\"카메라 \${state.cameraDistM}m\""))
        val warnBlock = hudView.substringAfter("private fun warningBanner(): HudRenderPolicy.HudWarning?")
            .substringBefore("private fun drawWarningBand(")
        assertTrue(warnBlock.contains("cameraDistM = -1,"))
        val miniSplit = hudView.substringAfter("private fun drawMiniSplitLayout(")
            .substringBefore("private fun drawSmallCornerLayout(")
        assertFalse(miniSplit.contains("state.cameraDistM in 1..CAMERA_ALERT_RANGE_M"))
        val safePanel = hudView.substringAfter("private fun drawSafeDrivingPanel(")
            .substringBefore("private fun drawSpeedPanel(")
        assertFalse(safePanel.contains("전방 \$what"))
    }
}
