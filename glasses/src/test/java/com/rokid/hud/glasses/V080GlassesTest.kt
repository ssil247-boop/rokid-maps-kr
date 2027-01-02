package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.80 glasses 회귀 테스트 —
 *  TRIPLE-MAP-POS-TOGGLE-01(가운데 지도 ↔ 오른쪽 지도, 양쪽 겹침 0px) ·
 *  REMAINING-KM-DISPLAY-01(남은 거리 상시 표시) · SIGNAL-SPEED-CAM-ICON-01(카메라 그림 아이콘) ·
 *  GPS-MAP-PRECISION-01(바로 앞 거리) · MAP-CENTER-ON-CAR-01(내 차 중심 미니맵) ·
 *  ROAD-STRUCTURE-ICONS-01(아치형 지하차도·다리·고속도로 방패).
 */
class V080GlassesTest {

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

    // ── 1. TRIPLE-MAP-POS-TOGGLE-01 ─────────────────────────────────────────

    @Test
    fun `V080_g1 지도 위치 토글 - 기본 가운데 지도 40퍼센트, 켜면 오른쪽 지도 32퍼센트`() {
        val w = 480f
        val h = 640f
        // 기본(OFF): v0.79 — 가운데 지도(40%) · 오른쪽 안내(32%)
        val mapDefault = HudRenderPolicy.tripleMapZone(w, h)
        val guideDefault = HudRenderPolicy.tripleGuideZone(w, h)
        assertTrue(mapDefault.contentEquals(HudRenderPolicy.tripleCenterZone(w, h)))
        assertTrue(guideDefault.contentEquals(HudRenderPolicy.tripleRightZone(w, h)))
        assertEquals(192f, mapDefault[2] - mapDefault[0], 0.05f)
        assertEquals(153.6f, guideDefault[2] - guideDefault[0], 0.05f)

        // 토글 ON: v0.78 — 가운데 안내(40%) · 오른쪽 지도(32%)
        val mapRight = HudRenderPolicy.tripleMapZone(w, h, true)
        val guideRight = HudRenderPolicy.tripleGuideZone(w, h, true)
        assertTrue(mapRight.contentEquals(HudRenderPolicy.tripleRightZone(w, h)))
        assertTrue(guideRight.contentEquals(HudRenderPolicy.tripleCenterZone(w, h)))
        assertEquals(153.6f, mapRight[2] - mapRight[0], 0.05f)
        assertEquals(192f, guideRight[2] - guideRight[0], 0.05f)
        assertFalse(HudRenderPolicy.rectsIntersect(mapRight, guideRight))

        // 안내 rect 들은 토글 ON 이면 모두 가운데 구역(40%) 안에 있어야 한다
        val g = HudRenderPolicy.tripleGuideZone(w, h, true)
        val guideRects = listOf(
            HudRenderPolicy.tripleLaneLabelRect(w, h, true),
            HudRenderPolicy.tripleLaneRowRect(w, h, 5, true),
            HudRenderPolicy.tripleManeuverRect(w, h, true),
            HudRenderPolicy.tripleRoadRect(w, h, true),
            HudRenderPolicy.tripleBadgeRect(w, h, true),
            HudRenderPolicy.tripleNextTurnRect(w, h, true),
            HudRenderPolicy.tripleTransitArrivalRect(w, h, true),
            HudRenderPolicy.tripleTunnelPortalRect(w, h, true),
            HudRenderPolicy.tripleRoundaboutRect(w, h, true),
            HudRenderPolicy.tripleDoubleJctRect(w, h, true),
            HudRenderPolicy.tripleJunctionCompareRect(w, h, true),
            HudRenderPolicy.tripleTollCueRect(w, h, true),
            HudRenderPolicy.tripleTransitVehicleRect(w, h, true)
        )
        for (r in guideRects) {
            assertTrue("토글 ON 안내 요소가 가운데 구역 안: $r", r[0] >= g[0] - 0.01f && r[2] <= g[2] + 0.01f)
        }
        // 지도 rect 도 오른쪽 구역 안
        val mr = HudRenderPolicy.tripleMapRect(w, h, true)
        assertTrue(mr[0] >= mapRight[0] - 0.01f && mr[2] <= mapRight[2] + 0.01f)
    }

    @Test
    fun `V080_g2 양쪽 지도 배치 모두 480x640 과 320x480 에서 겹침 0px 이다`() {
        val sizes = listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)
        for ((w, h) in sizes) {
            for (mapOnRight in listOf(false, true)) {
                val tag = "${w.toInt()}x${h.toInt()} mapOnRight=$mapOnRight"
                assertTrue("$tag 겹침", HudRenderPolicy.tripleHasNoOverlap(w, h, 4, mapOnRight))
                assertTrue("$tag 상단 2/3 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h, 4, mapOnRight))
                assertTrue("$tag 배터리 겹침", HudRenderPolicy.tripleBatteryNoOverlap(w, h, 4, mapOnRight))
                assertTrue("$tag BT 배지 겹침", HudRenderPolicy.tripleLinkBadgeNoOverlap(w, h, 4, mapOnRight))
                assertTrue("$tag 승차 아이콘 겹침", HudRenderPolicy.tripleTransitVehicleNoOverlap(w, h, mapOnRight))
                assertTrue("$tag 회전교차로 도식", HudRenderPolicy.tripleRoundaboutNoOverlap(w, h, mapOnRight))
                assertTrue("$tag 2연속 분기", HudRenderPolicy.tripleDoubleJctNoOverlap(w, h, mapOnRight))
                assertTrue("$tag 비교 도식", HudRenderPolicy.tripleJunctionCompareNoOverlap(w, h, mapOnRight))
                assertTrue("$tag 요금소 큐", HudRenderPolicy.tripleTollCueNoOverlap(w, h, mapOnRight))
            }
        }
    }

    @Test
    fun `V080_g3 안경 상태와 블루투스 파싱에 mapOnRight 와 cameraKind 가 배선됐다`() {
        assertTrue(hudState.contains("val mapOnRight: Boolean = false"))
        assertTrue(hudState.contains("val cameraKind: String = \"\""))
        assertTrue(btClient.contains("mapOnRight = parsed.msg.mapOnRight"))
        assertTrue(btClient.contains("cameraKind = parsed.msg.cameraKind"))
        // HudView 가 모든 3분할 정책 호출에 state.mapOnRight 를 넘긴다
        assertTrue(hudView.contains("HudRenderPolicy.tripleMapRect(w, h, state.mapOnRight)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleGuideZone(w, h, state.mapOnRight)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleManeuverRect(w, h, state.mapOnRight)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleCenterWidthScale(w, state.mapOnRight)"))
        assertEquals(false, hudView.contains("HudRenderPolicy.tripleGuideZone(w, h)"))
    }

    // ── 2. REMAINING-KM-DISPLAY-01 ───────────────────────────────────────────

    @Test
    fun `V080_g4 남은 거리 줄은 왼쪽 칸에 있고 km_m 문구가 맞다`() {
        assertEquals("남은 3.2km", HudRenderPolicy.tripleRemainingLabel(3210))
        assertEquals("남은 850m", HudRenderPolicy.tripleRemainingLabel(850))
        assertEquals("남은 0m", HudRenderPolicy.tripleRemainingLabel(0))
        assertEquals("", HudRenderPolicy.tripleRemainingLabel(-1))

        val w = 480f
        val h = 640f
        val rr = HudRenderPolicy.tripleRemainRect(w, h)
        val left = HudRenderPolicy.tripleLeftZone(w, h)
        // 왼쪽 구역 안, 소요시간 줄 아래, 상태줄 위
        assertTrue(rr[0] >= left[0] && rr[2] <= left[2] + 0.01f)
        assertTrue(rr[1] >= HudRenderPolicy.tripleEtaDurationRect(w, h)[3] - 0.01f)
        assertTrue(rr[3] <= HudRenderPolicy.tripleStatusRect(w, h)[1] + 0.01f)
        // 겹침 검사 목록에 포함된다
        assertTrue(HudRenderPolicy.tripleElementRects(w, h, 4).any { it.first == "remain" })
        // HudView 가 남은 시간·거리 한 줄을 그린다(v0.81: 한 줄로 통합)
        assertTrue(hudView.contains("HudRenderPolicy.tripleRemainingTimeDistLabel(state.etaMinutes, state.remainingDestDistM)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleRemainRect(w, h)"))
    }

    // ── 3. SIGNAL-SPEED-CAM-ICON-01 ──────────────────────────────────────────

    @Test
    fun `V080_g5 카메라 종류별 이름으로 경고 배지를 만들고 그림 아이콘을 그린다`() {
        // 기존(종류 없음)은 과속카메라 그대로
        val plain = HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(cameraDistM = 200, cameraLimitKmh = 50))
        assertTrue(plain!!.text.contains("과속카메라"))
        // 신호위반 단속카메라
        val signal = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(cameraDistM = 200, cameraLimitKmh = 50, cameraKind = "signal_only")
        )
        assertTrue(signal!!.text.contains("신호위반 단속카메라"))
        // 신호·과속 동시단속카메라
        val both = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(cameraDistM = 150, cameraLimitKmh = 60, cameraKind = "signal_speed")
        )
        assertTrue(both!!.text.contains("신호·과속 동시단속카메라"))
        // 이동식은 기존 문구 우선
        val mobile = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(cameraDistM = 100, cameraIsMobile = true)
        )
        assertTrue(mobile!!.text.contains("이동식 단속카메라"))

        // 3분할 축약 배지도 종류별 이름 유지
        assertTrue(HudRenderPolicy.tripleCompactWarning(signal.text).contains("신호위반카메라"))
        assertTrue(HudRenderPolicy.tripleCompactWarning(both.text).contains("신호과속카메라"))
        assertTrue(HudRenderPolicy.tripleCompactWarning(plain.text).contains("과속카메라"))

        // HudView 가 종류별 그림 아이콘을 그리고 경고 입력에 cameraKind 를 넘긴다
        assertTrue(hudView.contains("private fun drawCameraKindGlyph("))
        assertTrue(hudView.contains("drawCameraKindGlyph(canvas, s[0], s[1], HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS * 1.42f, camKind)"))
        assertTrue(hudView.contains("cameraKind = if (driving) state.cameraKind else \"\""))
        // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 긴 카메라 글자 줄은 삭제 — 하단 우측 카메라 그림 칩이 종류 글자를 작게 쓴다
        assertTrue(hudView.contains("HudRenderPolicy.cameraChipKindLabel(state.cameraKind, state.cameraIsMobile)"))
        assertTrue(policy.contains("val cameraKind: String = \"\""))
    }

    // ── 4. GPS-MAP-PRECISION-01 ──────────────────────────────────────────────

    @Test
    fun `V080_g6 교차로 직전 정차 거리 글자는 바로 앞으로 바뀐다`() {
        assertTrue(hudView.contains("GpsPrecisionPolicy.hudDistanceText(rawStepDist, state.speed * 3.6f, state.accuracy)"))
        assertTrue(hudView.contains("val rawStepDist = effectiveStepDistance()"))
        assertEquals("바로 앞", com.rokid.hud.shared.guide.GpsPrecisionPolicy.hudDistanceText(32.4, 0f, 10f))
    }

    // ── 5. MAP-CENTER-ON-CAR-01 ──────────────────────────────────────────────

    @Test
    fun `V080_g7 미니맵은 내 차 화살표를 정중앙에 고정하고 지도를 반대로 옮긴다`() {
        assertTrue(hudView.contains("MapCenterPolicy.cameraShiftX(carLaneShiftPx)"))
        assertTrue(hudView.contains("MapCenterPolicy.carAnchorX(cx0, carLaneShiftPx)"))
        assertTrue(hudView.contains("val cx = cx0 + camShiftX"))
        assertTrue(hudView.contains("drawTripleCarArrow(canvas, carCx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, arrowAngle.toFloat())"))
        // 예전처럼 내 차 화살표를 좌우로 비켜 그리지 않는다
        assertFalse(hudView.contains("drawTripleCarArrow(canvas, cx + carLaneShiftPx, cy"))
    }

    // ── 6. ROAD-STRUCTURE-ICONS-01 ───────────────────────────────────────────

    @Test
    fun `V080_g8 지하차도는 둥근 아치형이고 다리_고속도로 그림이 있다`() {
        // 지하차도 비교 도식·포털 모두 둥근 아치(arcTo 180도 스윕)로 다시 그린다
        // v0.88 (STRUCTURE-COMPARE-SOLID-C-01): 비교 도식은 C·솔리드 실루엣(녹색 면+검정 컷아웃)으로 통일 — 아치는 터널 포털에 남는다
        assertTrue(hudView.contains("private fun drawTripleUnderpassCompare("))
        assertTrue(hudView.contains("private fun drawTripleUnderpassPortal("))
        assertTrue(hudView.contains("arcTo(RectF(cx - outerR, archTop, cx + outerR, archTop + 2f * outerR), 180f, 180f, false)"))
        val cmp = hudView.substringAfter("private fun drawTripleUnderpassCompare(").substringBefore("private fun drawTripleOverpassCompare(")
        // v0.99 (#11): 지하차도 몸통 안 직진 컷아웃 화살표 제거 — 흐린 실루엣 + X 컷아웃 + 중앙→옆길 곡선 화살표
        assertTrue("v0.99 지하차도 비교 도식", cmp.contains("solidDimGreen()") && cmp.contains("drawSolidCutoutX(") && cmp.contains("UnderpassSideArrowPolicy.sample(") && !cmp.contains("drawSolidCutoutArrow("))
        // 다리 그림·고속도로 방패 표지
        assertTrue(hudView.contains("private fun drawTripleBridgeGraphic("))
        assertTrue(hudView.contains("private fun drawHighwayShieldGlyph("))
        assertTrue(hudView.contains("drawHighwayShieldGlyph(canvas, r[0] + 11f, top + 10f, 18f)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleShowsBridge(state.structureKind, state.underpass, activeInstruction(), state.roadName)"))
        assertTrue(policy.contains("fun tripleShowsBridge("))
        // 다리 판정: 지하차도·구조물 종류가 있으면 다리 그림을 우선하지 않는다
        assertTrue(HudRenderPolicy.tripleShowsBridge(null, null, "서해대교 통과", ""))
        assertFalse(HudRenderPolicy.tripleShowsBridge(null, "side", "서해대교", ""))
        assertFalse(HudRenderPolicy.tripleShowsBridge("tunnel", null, "서해대교", ""))
        assertFalse(HudRenderPolicy.tripleShowsBridge(null, null, "직진 — 계산사거리", ""))
    }
}
