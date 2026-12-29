package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.79 glasses 회귀 테스트 —
 *  TRIPLE-SWAP-MAP-GUIDE-01(중앙 지도 ↔ 우측 안내) · JUNCTION-AUTO-ZOOM-01 ·
 *  CAMERA-PASS-CLEAR-01(HUD 카메라 표지 즉시 제거).
 */
class V079GlassesTest {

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
    private val hudState: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }
    private val btClient: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    // ── 1. TRIPLE-SWAP-MAP-GUIDE-01 ─────────────────────────────────────────

    @Test
    fun `V079_g1 하단 3분할은 좌 속도 - 중앙 지도 40퍼센트 - 우 안내 32퍼센트로 교환됐다`() {
        assertEquals(0.28f, HudRenderPolicy.TRIPLE_LEFT_FRACTION, 1e-4f)
        assertEquals(0.40f, HudRenderPolicy.TRIPLE_CENTER_FRACTION, 1e-4f)
        assertEquals(0.32f, HudRenderPolicy.TRIPLE_RIGHT_FRACTION, 1e-4f)

        val w = 480f
        val h = 640f
        val left = HudRenderPolicy.tripleLeftZone(w, h)
        val center = HudRenderPolicy.tripleCenterZone(w, h)
        val right = HudRenderPolicy.tripleRightZone(w, h)
        assertFalse(HudRenderPolicy.rectsIntersect(left, center))
        assertFalse(HudRenderPolicy.rectsIntersect(center, right))

        // 중앙 = 지도 (192px 폭 = 40%)
        val map = HudRenderPolicy.tripleMapRect(w, h)
        assertTrue(center.contentEquals(HudRenderPolicy.tripleMapZone(w, h)))
        assertEquals(center[0], map[0] - HudRenderPolicy.TRIPLE_MAP_SIDE_MARGIN, 0.01f)
        assertEquals(center[2], map[2] + HudRenderPolicy.TRIPLE_MAP_SIDE_MARGIN, 0.01f)
        assertTrue("지도 폭 ${map[2] - map[0]}", map[2] - map[0] >= 180f)
        assertEquals(192f, center[2] - center[0], 0.05f)

        // 우측 = 안내 (차선·회전·도로명·배지·다음 회전·대중교통·도식)
        val guide = HudRenderPolicy.tripleGuideZone(w, h)
        assertTrue(right.contentEquals(guide))
        assertEquals(153.6f, right[2] - right[0], 0.05f)
        val guideRects = listOf(
            HudRenderPolicy.tripleLaneLabelRect(w, h),
            HudRenderPolicy.tripleLaneRowRect(w, h, 5),
            HudRenderPolicy.tripleManeuverRect(w, h),
            HudRenderPolicy.tripleRoadRect(w, h),
            HudRenderPolicy.tripleBadgeRect(w, h),
            HudRenderPolicy.tripleNextTurnRect(w, h),
            HudRenderPolicy.tripleTransitArrivalRect(w, h),
            HudRenderPolicy.tripleTunnelPortalRect(w, h),
            HudRenderPolicy.tripleRoundaboutRect(w, h),
            HudRenderPolicy.tripleDoubleJctRect(w, h),
            HudRenderPolicy.tripleJunctionCompareRect(w, h),
            HudRenderPolicy.tripleTollCueRect(w, h),
            HudRenderPolicy.tripleTransitVehicleRect(w, h)
        )
        for (r in guideRects) {
            assertTrue("안내 요소가 우측 구역 안: $r", r[0] >= guide[0] - 0.01f && r[2] <= guide[2] + 0.01f)
        }
    }

    @Test
    fun `V079_g1 위치 교환 뒤에도 모든 화면 크기에서 겹침 0건이고 상단 2분의 3은 비어 있다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)) {
            assertTrue("${w}x$h 겹침 0(차선 5칸)", HudRenderPolicy.tripleHasNoOverlap(w, h, 5))
            assertTrue("${w}x$h 상단 2/3 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h, 5))
            assertTrue("${w}x$h 배터리 겹침 0", HudRenderPolicy.tripleBatteryNoOverlap(w, h, 5))
            assertTrue("${w}x$h 회전교차로 도식 겹침 0", HudRenderPolicy.tripleRoundaboutNoOverlap(w, h))
            assertTrue("${w}x$h 2연속 분기 겹침 0", HudRenderPolicy.tripleDoubleJctNoOverlap(w, h))
            assertTrue("${w}x$h 비교 도식 겹침 0", HudRenderPolicy.tripleJunctionCompareNoOverlap(w, h))
            assertTrue("${w}x$h 요금소 큐 겹침 0", HudRenderPolicy.tripleTollCueNoOverlap(w, h))
        }
        // 가로 배율·칸 폭은 위치 교환 전과 같다(안내 칸 32% 유지)
        assertTrue(HudRenderPolicy.tripleCenterWidthScale(480f) == 1f)
        assertTrue(HudRenderPolicy.tripleCenterWidthScale(320f) < 0.8f)
        assertEquals(26f, HudRenderPolicy.tripleLaneCellWidth(480f), 0.01f)
        assertTrue(HudRenderPolicy.tripleLaneVisible("L,L,S,S", 80.0, 50f))
    }

    @Test
    fun `V079_g1 HudView 는 안내를 우측 구역에 지도와 함께 그린다`() {
        assertTrue(hudView.contains("private fun drawTripleCenterZone(canvas: Canvas, w: Float, h: Float)"))
        val guideStart = hudView.indexOf("private fun drawTripleCenterZone(")
        assertTrue(guideStart > 0)
        assertTrue(hudView.substring(guideStart, guideStart + 300).contains("HudRenderPolicy.tripleGuideZone(w, h, state.mapOnRight)"))
        // 지도는 tripleMapRect(가운데 구역) 그대로
        val mapStart = hudView.indexOf("private fun drawTripleMiniMap(")
        assertTrue(hudView.substring(mapStart, mapStart + 300).contains("HudRenderPolicy.tripleMapRect(w, h, state.mapOnRight)"))
        // 정책 함수 배치
        assertTrue(policy.contains("fun tripleGuideZone(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray ="))
        assertTrue(policy.contains("if (mapOnRight) tripleCenterZone(w, h) else tripleRightZone(w, h)"))
        assertTrue(policy.contains("fun tripleMapZone(w: Float, h: Float, mapOnRight: Boolean = false): FloatArray ="))
        assertTrue(policy.contains("if (mapOnRight) tripleRightZone(w, h) else tripleCenterZone(w, h)"))
    }

    // ── 2. JUNCTION-AUTO-ZOOM-01 ────────────────────────────────────────────

    @Test
    fun `V079_g2 교차로 진입 자동 확대가 안경 미니맵 배율에 적용되고 도보는 그대로다`() {
        val base = HudRenderPolicy.TRIPLE_MAP_SCALE
        // junctionZoom=0 이면 기존과 같다
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, 0f, false, 0f), 0.0001f)
        assertEquals(base * 1.45f, HudRenderPolicy.tripleMapScale(false, 1f, false, 0f), 0.001f)
        // 교차로 자동 확대 최대 = 1.85배 (0.7 → 1.295)
        assertEquals(base * 1.85f, HudRenderPolicy.tripleMapScale(false, 0f, false, 1f), 0.001f)
        // v0.90 (#15): 동적·접근·교차로 확대가 겹쳐도 1.9배 상한 — 기존 2.25배 → 1.9배
        assertEquals(base * HudRenderPolicy.TRIPLE_MAP_MAX_ZOOM_FACTOR, HudRenderPolicy.tripleMapScale(false, 1f, true, 1f), 0.002f)
        assertEquals(base * 1.45f * 1.20f, HudRenderPolicy.tripleMapScale(false, 1f, true, 0f), 0.002f)
        // 범위 밖·NaN 은 0..1 로 자른다
        assertEquals(HudRenderPolicy.tripleMapScale(false, 0f, false, 1f), HudRenderPolicy.tripleMapScale(false, 0f, false, 5f), 0.0001f)
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, 0f, false, -1f), 0.0001f)
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, 0f, false, Float.NaN), 0.0001f)
        // 도보 미니맵은 교차로 자동 확대를 적용하지 않는다
        assertEquals(HudRenderPolicy.TRIPLE_WALK_MAP_SCALE, HudRenderPolicy.tripleMapScale(true, 0f, false, 1f), 0.0001f)
    }

    @Test
    fun `V079_g2 안경은 junctionZoom 상태를 받아 미니맵 배율에 넘긴다`() {
        assertTrue(hudState.contains("val junctionZoom: Float = 0f"))
        assertTrue(btClient.contains("junctionZoom = parsed.msg.junctionZoom"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleMapScaleFor("))
    }

    // ── 3. CAMERA-PASS-CLEAR-01 (HUD 표지 잔류 0) ──────────────────────────

    @Test
    fun `V079_g3 카메라 거리가 -1 이면 경고 배너·표지·미니맵 점이 모두 그려지지 않는다`() {
        // 통과 후 폰이 cameraDistM=-1 을 보내면 HUD 경고 배너에 카메라 문구가 없어야 한다
        val driving = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(overSpeed = false, speedKmh = 40, speedLimitKmh = 50, cameraDistM = -1)
        )
        assertTrue(driving == null || !driving.text.contains("카메라"))
        val ahead = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(overSpeed = false, speedKmh = 40, speedLimitKmh = 50, cameraDistM = 120, cameraLimitKmh = 60)
        )
        assertNotNull(ahead)
        assertTrue(ahead!!.text.contains("카메라"))
        // 미니맵 카메라 점은 1..500m 일 때만
        assertNull(HudRenderPolicy.tripleCameraPoint(listOf(
            com.rokid.hud.shared.protocol.Waypoint(37.5, 127.0),
            com.rokid.hud.shared.protocol.Waypoint(37.51, 127.0)
        ), 37.5, 127.0, -1))
        assertNotNull(HudRenderPolicy.tripleCameraPoint(listOf(
            com.rokid.hud.shared.protocol.Waypoint(37.5, 127.0),
            com.rokid.hud.shared.protocol.Waypoint(37.51, 127.0)
        ), 37.5, 127.0, 120))
    }
}
