package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v4.6 **안경 오른쪽 미니맵 TMAP 스타일 강화** 정책·기하 단위 테스트.
 *
 * 사용자 요청(2026-12-19): *"증강현실은 유지하면서 오른쪽 지도표시를 티맵 벤치마킹"*
 *
 * 검증:
 *  - 경로 이중 리본(케이싱 > 코어) + 경로 진행 방향 화살표(▲) 지점 계산
 *  - 지하차도·터널 양옆 점선 벽 가이드 오프셋 폴리라인
 *  - 고가·분기·진출·합류·고속도로 진입 강조 꺾쇠 조건
 *  - 단속카메라 링 속도 숫자
 *  - 중앙 AR(HudRenderPolicy v4.4 차선 정렬 · v4.0/v4.3 AR 심볼) 회귀 없음
 *  - 모든 색은 단색 녹색 #00FF66 (알파·굵기·패턴으로만 위계)
 */
class HudV46Test {

    private val w = 480f
    private val h = 640f

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    // ── 1. 경로 이중 리본 · 방향 화살표 ────────────────────────────────────

    @Test
    fun `경로 이중 리본은 케이싱이 코어보다 굵고 기존 경로선 굵기 이상이다`() {
        assertTrue(HudRenderPolicy.TRIPLE_MAP_ROUTE_CASING_STROKE > HudRenderPolicy.TRIPLE_MAP_ROUTE_CORE_STROKE)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_ROUTE_CASING_STROKE >= HudRenderPolicy.TRIPLE_MAP_ROUTE_STROKE)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_ROUTE_CORE_STROKE in 2.5f..5.5f)
        // 케이싱은 낮은 알파(0~255)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_CASING_ALPHA in 50..180)
    }

    @Test
    fun `경로 방향 화살표는 자차 앞 일정 간격으로 최대 3개다`() {
        // 북쪽으로 약 334m 직선 경로
        val route = listOf(Waypoint(37.5, 127.0), Waypoint(37.503, 127.0))
        val arrows = HudRenderPolicy.tripleRouteArrows(route, 37.5, 127.0)
        assertEquals(HudRenderPolicy.TRIPLE_ROUTE_ARROW_MAX, arrows.size)
        assertEquals(3, arrows.size)
        assertTrue(HudRenderPolicy.TRIPLE_ROUTE_ARROW_MAX == 3)
        // 첫 화살표는 자차 화살표·앞쪽 V 를 피해 TRIPLE_ROUTE_ARROW_START_M 만큼 앞
        val firstM = HudRenderPolicy.distanceM(37.5, 127.0, arrows[0].lat, arrows[0].lng)
        assertEquals(HudRenderPolicy.TRIPLE_ROUTE_ARROW_START_M, firstM, 1.0)
        assertTrue("자차 앞 화살표 시작 거리", HudRenderPolicy.TRIPLE_ROUTE_ARROW_START_M >= 60.0)
        // 간격은 TRIPLE_ROUTE_ARROW_SPACING_M
        val d12 = HudRenderPolicy.distanceM(arrows[0].lat, arrows[0].lng, arrows[1].lat, arrows[1].lng)
        val d23 = HudRenderPolicy.distanceM(arrows[1].lat, arrows[1].lng, arrows[2].lat, arrows[2].lng)
        assertEquals(HudRenderPolicy.TRIPLE_ROUTE_ARROW_SPACING_M, d12, 1.5)
        assertEquals(HudRenderPolicy.TRIPLE_ROUTE_ARROW_SPACING_M, d23, 1.5)
        // 북쪽 직선 → 방위 0도
        for (a in arrows) assertTrue("방위 ${a.bearingDeg}", a.bearingDeg < 1.0 || a.bearingDeg > 359.0)
        // 화살표는 자차보다 앞(위도 증가)
        for (a in arrows) assertTrue(a.lat > 37.5)
    }

    @Test
    fun `방향 화살표는 경로 끝과 maxAhead를 넘지 않는다`() {
        // 약 89m 짧은 경로 — 화살표 1개(70m)만
        val shortRoute = listOf(Waypoint(37.5, 127.0), Waypoint(37.5008, 127.0))
        val short = HudRenderPolicy.tripleRouteArrows(shortRoute, 37.5, 127.0)
        assertEquals(1, short.size)
        // maxAhead 제한
        val route = listOf(Waypoint(37.5, 127.0), Waypoint(37.503, 127.0))
        val limited = HudRenderPolicy.tripleRouteArrows(route, 37.5, 127.0, maxAheadM = 100.0)
        assertEquals(1, limited.size)
        // 경로가 2점 미만이거나 끝에 있으면 빈 목록
        assertTrue(HudRenderPolicy.tripleRouteArrows(listOf(Waypoint(37.5, 127.0)), 37.5, 127.0).isEmpty())
        assertTrue(HudRenderPolicy.tripleRouteArrows(route, 37.503, 127.0).isEmpty())
        // 도보는 절반 간격으로 더 촘촘히
        val walk = HudRenderPolicy.tripleRouteArrows(route, 37.5, 127.0, walking = true)
        assertEquals(3, walk.size)
        val w12 = HudRenderPolicy.distanceM(walk[0].lat, walk[0].lng, walk[1].lat, walk[1].lng)
        assertTrue("도보 간격 $w12", w12 < HudRenderPolicy.TRIPLE_ROUTE_ARROW_SPACING_M)
    }

    @Test
    fun `방향 화살표는 꺾이는 경로에서 진행 방위를 따라간다`() {
        // 북쪽 약 90m → 동쪽으로 꺾음 (꺾인 뒤 화살표가 동쪽을 가리킨다)
        val route = listOf(Waypoint(37.5, 127.0), Waypoint(37.5008, 127.0), Waypoint(37.5008, 127.002))
        val arrows = HudRenderPolicy.tripleRouteArrows(route, 37.5, 127.0)
        assertEquals(3, arrows.size)
        // 첫 화살표(70m)는 북쪽(0도)
        assertTrue(arrows[0].bearingDeg < 2.0 || arrows[0].bearingDeg > 358.0)
        // 꺾인 뒤 화살표는 동쪽(약 90도)
        val turn = arrows.last()
        assertTrue("방위 ${turn.bearingDeg}", turn.bearingDeg > 80.0 && turn.bearingDeg < 100.0)
    }

    // ── 2. 지하차도 · 터널 점선 벽 가이드 ──────────────────────────────────

    @Test
    fun `오프셋 폴리라인은 경로 좌우에 대칭 벽을 만든다`() {
        val xs = floatArrayOf(0f, 10f, 20f)
        val ys = floatArrayOf(0f, 0f, 0f)
        val sides = HudRenderPolicy.offsetPolyline(xs, ys, 8f)
        assertNotNull(sides)
        assertEquals(3, sides!!.left.size)
        assertEquals(3, sides.right.size)
        for (i in 0..2) {
            assertEquals(xs[i], sides.left[i][0], 0.01f)
            assertEquals(xs[i], sides.right[i][0], 0.01f)
            // 진행 방향(오른쪽)의 좌·우 법선 → y가 위아래로 8px
            assertEquals(ys[i] + 8f, sides.left[i][1], 0.01f)
            assertEquals(ys[i] - 8f, sides.right[i][1], 0.01f)
        }
        // 점이 2개 미만이면 null
        assertNull(HudRenderPolicy.offsetPolyline(floatArrayOf(1f), floatArrayOf(1f), 8f))
        assertNull(HudRenderPolicy.offsetPolyline(floatArrayOf(), floatArrayOf(), 8f))
        // 벽 오프셋은 케이싱 바깥(케이싱 반폭보다 크다)
        assertTrue(HudRenderPolicy.TRIPLE_UNDERPASS_WALL_OFFSET > HudRenderPolicy.TRIPLE_MAP_ROUTE_CASING_STROKE / 2f)
        assertTrue(HudRenderPolicy.TRIPLE_UNDERPASS_DASH_ON > 0f && HudRenderPolicy.TRIPLE_UNDERPASS_DASH_OFF > 0f)
    }

    // ── 3. 구조물 강조 조건 · 카메라 속도 숫자 ─────────────────────────────

    @Test
    fun `지하차도 진입과 터널은 점선 벽, 고가와 분기는 꺾쇠를 그린다`() {
        // 벽 가이드
        assertTrue(HudRenderPolicy.tripleShowsUnderpassWalls("enter", ""))
        assertTrue(HudRenderPolicy.tripleShowsUnderpassWalls("", "tunnel"))
        assertFalse(HudRenderPolicy.tripleShowsUnderpassWalls("side", ""))
        assertFalse(HudRenderPolicy.tripleShowsUnderpassWalls("", "overpass"))
        assertFalse(HudRenderPolicy.tripleShowsUnderpassWalls("", ""))
        // 꺾쇠
        assertTrue(HudRenderPolicy.tripleShowsEntryChevrons("", "enter", ""))
        assertTrue(HudRenderPolicy.tripleShowsEntryChevrons("", "caution", ""))
        assertTrue(HudRenderPolicy.tripleShowsEntryChevrons("", "", "overpass"))
        assertTrue(HudRenderPolicy.tripleShowsEntryChevrons("", "", "exit"))
        assertTrue(HudRenderPolicy.tripleShowsEntryChevrons("", "", "merge"))
        assertFalse(HudRenderPolicy.tripleShowsEntryChevrons("enter", "", ""))
        assertFalse(HudRenderPolicy.tripleShowsEntryChevrons("", "", "tunnel"))
        assertFalse(HudRenderPolicy.tripleShowsEntryChevrons("", "", ""))
    }

    @Test
    fun `구조물 종류를 하나의 강조 종류로 묶는다`() {
        assertEquals(HudRenderPolicy.TripleStructure.UNDERPASS, HudRenderPolicy.tripleStructure("enter", "", ""))
        assertEquals(HudRenderPolicy.TripleStructure.UNDERPASS_SIDE, HudRenderPolicy.tripleStructure("side_left", "", ""))
        assertEquals(HudRenderPolicy.TripleStructure.OVERPASS, HudRenderPolicy.tripleStructure("", "", "overpass"))
        assertEquals(HudRenderPolicy.TripleStructure.TUNNEL, HudRenderPolicy.tripleStructure("", "", "tunnel"))
        assertEquals(HudRenderPolicy.TripleStructure.EXIT, HudRenderPolicy.tripleStructure("", "", "exit"))
        assertEquals(HudRenderPolicy.TripleStructure.MERGE, HudRenderPolicy.tripleStructure("", "", "merge"))
        assertEquals(HudRenderPolicy.TripleStructure.HIGHWAY_ENTRY, HudRenderPolicy.tripleStructure("", "enter", ""))
        assertEquals(HudRenderPolicy.TripleStructure.HIGHWAY_CAUTION, HudRenderPolicy.tripleStructure("", "caution", ""))
        assertEquals(HudRenderPolicy.TripleStructure.NONE, HudRenderPolicy.tripleStructure("", "", ""))
        // 지하차도가 고속도로보다 우선
        assertEquals(HudRenderPolicy.TripleStructure.UNDERPASS, HudRenderPolicy.tripleStructure("enter", "enter", "tunnel"))
    }

    @Test
    fun `단속카메라 링 안에는 제한속도 숫자를, 모르면 점을 찍는다`() {
        assertEquals("50", HudRenderPolicy.tripleCameraBadgeText(50))
        assertEquals("100", HudRenderPolicy.tripleCameraBadgeText(100))
        assertEquals("30", HudRenderPolicy.tripleCameraBadgeText(30))
        assertEquals("", HudRenderPolicy.tripleCameraBadgeText(-1))
        assertEquals("", HudRenderPolicy.tripleCameraBadgeText(0))
        assertEquals("", HudRenderPolicy.tripleCameraBadgeText(250))
        assertTrue(HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS > HudRenderPolicy.TRIPLE_TURN_MARKER_RADIUS)
        assertTrue(HudRenderPolicy.TRIPLE_CAMERA_TEXT_SIZE in 6f..10f)
    }

    @Test
    fun `자차 삼각형은 커지고 헤일로·앞쪽 V 로 시인성을 높였다`() {
        assertEquals(17f, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, 0.001f)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_CAR_SIZE > 15f)
        assertTrue(HudRenderPolicy.TRIPLE_CAR_NOSE_SIZE in 3f..7f)
        assertTrue(HudRenderPolicy.TRIPLE_ENTRY_CHEVRON_COUNT == 2)
        assertTrue(HudRenderPolicy.TRIPLE_ENTRY_CHEVRON_SIZE in 4f..8f)
    }

    // ── 4. 레이아웃 회귀 없음 · 중앙 AR 그대로 ──────────────────────────────

    @Test
    fun `하단 3분할 배치와 겹침 0건 규칙은 그대로다`() {
        assertTrue(HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h))
        assertTrue(HudRenderPolicy.tripleHasNoOverlap(w, h))
        val map = HudRenderPolicy.tripleMapRect(w, h)
        assertTrue(map[2] - map[0] >= 120f && map[3] - map[1] >= 140f)
        // v0.79 위치 교환: 미니맵은 가운데 구역 안
        val rz = HudRenderPolicy.tripleMapZone(w, h)
        assertTrue(map[0] >= rz[0] && map[2] <= w && map[3] <= rz[3])
    }

    @Test
    fun `v0_75 중앙 AR 정책과 렌더러는 삭제되고 핵심 HUD 심볼은 남아 있다`() {
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        for (removed in listOf(
            "fun cameraRailTopY", "fun cameraLaneSlope", "fun cameraRailHalfWidthAt",
            "fun driveArRect", "fun driveArVisible", "fun walkArRect", "fun walkArVisible",
            "fun driveArTurnOnlyNeeded"
        )) {
            assertFalse("AR 삭제: $removed", policy.contains(removed))
        }
        assertTrue("지도·화살표 정책 유지", policy.contains("fun playerArrowAngleDeg"))
        assertTrue("상단 배터리 유지", policy.contains("fun tripleBatteryRect"))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        for (removed in listOf(
            "private fun drawDriveArOverlay", "private fun drawWalkArOverlay",
            "private fun drawDriveTurnChevrons", "private fun drawMirrorLayout"
        )) {
            assertFalse("AR/미러 렌더러 삭제: $removed", view.contains(removed))
        }
        for (kept in listOf("private fun drawTripleMiniMap", "private fun drawTripleCarArrow", "private fun drawTripleLayout")) {
            assertTrue("핵심 렌더러 유지: $kept", view.contains(kept))
        }
        assertFalse("차선 가이드 레일 삭제", view.contains("drawDriveArRail"))
    }

    // ── 5. 렌더러 배선 · 단색 녹색 #00FF66 ─────────────────────────────────

    @Test
    fun `미니맵 렌더러가 이중 리본·화살표·벽·꺾쇠·카메라 숫자를 모두 그린다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        for (sym in listOf(
            "tripleRouteCasingPaint", "tripleRouteCorePaint", "tripleRouteArrowPaint", "tripleRouteArrowNotchPaint",
            "tripleMarkerNotchPaint",
            "tripleTurnRingPaint", "tripleTurnDotPaint", "tripleCameraRingPaint", "tripleCameraTextPaint",
            "tripleUnderpassWallPaint", "tripleChevronPaint", "tripleCarHaloPaint", "tripleCarPaint", "tripleCarNosePaint",
            "HudRenderPolicy.tripleRouteArrows(", "HudRenderPolicy.offsetPolyline(",
            "HudRenderPolicy.tripleShowsUnderpassWalls(", "HudRenderPolicy.tripleShowsEntryChevrons(",
            "HudRenderPolicy.tripleCameraBadgeText(", "drawTripleRouteArrow(", "drawDashedPolyline(",
            "drawTripleEntryChevrons("
        )) {
            assertTrue("미니맵 배선 누락: $sym", view.contains(sym))
        }
        // 미니맵 요소는 단색 녹색 #00FF66 (새 팔레트)
        assertTrue(view.contains("private val hudMapGreen = Color.parseColor(\"#00FF66\")"))
        assertTrue(view.contains("Color.argb(HudRenderPolicy.TRIPLE_MAP_CASING_ALPHA, 0x00, 0xFF, 0x66)"))
        assertTrue(view.contains("Color.argb(205, 0x00, 0xFF, 0x66)"))
        assertTrue(view.contains("Color.argb(90, 0x00, 0xFF, 0x66)"))
        // 미니맵은 지도 사각형 안으로 자른다(clipRect) — 상단 2/3(중앙 AR) 침범 금지
        val fn = view.substring(view.indexOf("private fun drawTripleMiniMap"), view.indexOf("private fun drawTripleRouteArrow"))
        assertTrue(fn.contains("canvas.clipRect(left, top, left + mw, top + mh)"))
        assertTrue(fn.contains("canvas.rotate(-displayBearingDeg, cx, cy)"))
        // 단속카메라 링 안에 숫자(문자열)를 그린다
        assertTrue(fn.contains("canvas.drawText(badge, s[0], baseline, tripleCameraTextPaint)"))
        // 링 안 숫자가 경로선에 묻히지 않게 어두운 노치를 먼저 깐다
        assertTrue(fn.contains("tripleMarkerNotchPaint"))
        // 방향 화살표는 노치 뒤에 밝은 화살표를 그려 리본 위에서도 또렷하다(drawTripleRouteArrow 안)
        assertTrue(view.contains("canvas.drawPath(notch, tripleRouteArrowNotchPaint)"))
        assertTrue(view.contains("tripleChevronNotchPaint"))
        // 자차는 Heading-Up 유지(지도 회전 기준 플레이어 각도)
        // v0.76 (MYCAR-ARROW-HEADING-01): 길안내 방향·차선 위치에 맞춰 회전·이동한다
        // v0.80 (MAP-CENTER-ON-CAR-01): 내 차 화살표는 미니맵 정중앙(carCx)에 고정
        assertTrue(fn.contains("drawTripleCarArrow(canvas, carCx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, arrowAngle.toFloat())"))
        assertTrue(fn.contains("MyCarArrowPolicy.travelHeadingDeg("))
        assertTrue(fn.contains("MyCarArrowPolicy.arrowAngleDeg("))
    }

    @Test
    fun `안경 공유 프로토콜이 구조물 종류·이름 필드를 싣는다`() {
        val shared = repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/Messages.kt").readText()
        assertTrue(shared.contains("val structureKind: String = \"\""))
        assertTrue(shared.contains("val structureName: String = \"\""))
        val constants = repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolConstants.kt").readText()
        assertTrue(constants.contains("FIELD_STRUCTURE_KIND = \"stK\""))
        assertTrue(constants.contains("FIELD_STRUCTURE_NAME = \"stN\""))
        val codec = repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolCodec.kt").readText()
        assertTrue(codec.contains("FIELD_STRUCTURE_KIND, msg.structureKind"))
        assertTrue(codec.contains("json.optString(ProtocolConstants.FIELD_STRUCTURE_KIND"))
    }
}
