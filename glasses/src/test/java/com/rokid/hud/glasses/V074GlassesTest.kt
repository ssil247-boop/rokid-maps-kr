package com.rokid.hud.glasses

import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

/**
 * v0.74 glasses 회귀 테스트 —
 *  - LEFT-ETA-01: 하단 3분할 왼쪽 칸 — 도착 시각 24시간(HH:mm) + 남은 소요시간 두 줄, 자동 축소·겹침 0
 *  - CENTERFIT-01: 가운데 32% 칸 — 거리·회전 문구·경유 지점 등 말줄임 대신 글자 크기 자동 축소
 *  - ARROW-CURVE-01: 직진=곧은 화살표, 좌/우회전=좌우로 휘어진 곡선 화살표 렌더러 배선
 *  - WALKMAP-01: 도보·자전거 고배율 미니맵(줌 19·건물 윤곽) + 도보 타일 윤곽선 작업 해상도 512px 상한
 */
class V074GlassesTest {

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
    private val tileManager: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/TileManager.kt").readText() }

    private class TestContext : ContextWrapper(null)

    // ── LEFT-ETA-01: 왼쪽 칸 도착 시각 + 소요시간 ──────────────────────────

    @Test
    fun `V074_g1 남은 소요시간 문구는 분·시간으로 표시한다`() {
        assertEquals("--", HudRenderPolicy.tripleDurationText(-1))
        assertEquals("0분", HudRenderPolicy.tripleDurationText(0))
        assertEquals("19분", HudRenderPolicy.tripleDurationText(19))
        assertEquals("59분", HudRenderPolicy.tripleDurationText(59))
        assertEquals("1시간", HudRenderPolicy.tripleDurationText(60))
        assertEquals("1시간 23분", HudRenderPolicy.tripleDurationText(83))
        assertEquals("2시간 5분", HudRenderPolicy.tripleDurationText(125))
        // 도착 시각은 24시간 HH:mm (자정 넘김도 00:xx)
        val kst = TimeZone.getTimeZone("Asia/Seoul")
        val cal = java.util.Calendar.getInstance(kst).apply {
            set(2026, java.util.Calendar.DECEMBER, 24, 22, 53, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        assertEquals("23:12", HudRenderPolicy.tripleArrivalClock(cal.timeInMillis, 19, kst))
        assertEquals("00:16", HudRenderPolicy.tripleArrivalClock(cal.timeInMillis, 83, kst))
        assertEquals("--:--", HudRenderPolicy.tripleArrivalClock(cal.timeInMillis, -1, kst))
    }

    @Test
    fun `V074_g2 도착 시각·소요시간 두 줄은 왼쪽 28퍼센트 칸 안에서 겹침 없이 들어간다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 640f to 480f, 480f to 480f)) {
            val left = HudRenderPolicy.tripleLeftZone(w, h)
            val eta = HudRenderPolicy.tripleEtaRect(w, h)
            val dur = HudRenderPolicy.tripleEtaDurationRect(w, h)
            val gauge = HudRenderPolicy.tripleGaugeRect(w, h)
            val limit = HudRenderPolicy.tripleLimitRect(w, h)
            val status = HudRenderPolicy.tripleStatusRect(w, h)
            for ((name, r) in listOf("eta" to eta, "dur" to dur)) {
                assertTrue("${w}x$h $name 왼쪽 안", r[0] >= left[0] - 0.01f && r[2] <= left[2] + 0.01f)
                assertTrue("${w}x$h $name 띠 안", r[1] >= left[1] - 0.01f && r[3] <= left[3] + 0.01f)
                assertFalse("${w}x$h $name 상태줄 안", HudRenderPolicy.rectsIntersect(r, status))
            }
            assertFalse("${w}x$h 도착 시각↔소요시간", HudRenderPolicy.rectsIntersect(eta, dur))
            assertTrue("${w}x$h 소요시간은 도착 시각 아래", dur[1] >= eta[3] - 0.01f)
            assertFalse("${w}x$h 게이지↔소요시간", HudRenderPolicy.rectsIntersect(gauge, dur))
            assertFalse("${w}x$h 게이지↔도착 시각", HudRenderPolicy.rectsIntersect(gauge, eta))
            assertFalse("${w}x$h 제한속도↔도착 시각", HudRenderPolicy.rectsIntersect(limit, eta))
            assertTrue("${w}x$h 3분할 겹침 0", HudRenderPolicy.tripleHasNoOverlap(w, h, 4))
            assertTrue("${w}x$h 상단 2/3 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h, 4))
        }
        // 480x640 에서는 기존 구도 그대로 — 왼쪽 세로 배율 1.0
        assertEquals(1f, HudRenderPolicy.tripleLeftVScale(480f, 640f), 1e-4f)
        // 320x480 은 좁은 폭 배율 그대로(0.667 — 기존과 같다)
        assertEquals(2f / 3f, HudRenderPolicy.tripleLeftVScale(320f, 480f), 0.01f)
        // v0.86 (ROKID-GEN1-GEN2-AUTO-LAYOUT-01): 가로형(640×480·480×380)은 띠를 0.50 까지 올려 세로 배율이 커진다
        //   — 480×380 은 구역 174px → 배율 0.882
        assertEquals(0.882f, HudRenderPolicy.tripleCenterScale(480f, 380f), 0.01f)
        assertEquals(1f, HudRenderPolicy.tripleLeftVScale(640f, 480f), 0.01f)
        assertEquals(1f, HudRenderPolicy.tripleLeftVScale(480f, 640f), 0.01f)
        // 왼쪽 칸 폭(28%) — 480px 134.4px · 320px 89.6px
        val z480 = HudRenderPolicy.tripleLeftZone(480f, 640f)
        val z320 = HudRenderPolicy.tripleLeftZone(320f, 480f)
        assertEquals(134.4f, z480[2] - z480[0], 0.05f)
        assertEquals(89.6f, z320[2] - z320[0], 0.05f)
    }

    @Test
    fun `V074_g3 HudView 왼쪽 칸은 도착 시각과 소요시간을 자동 축소해 그린다`() {
        val left = hudView.substringAfter("private fun drawTripleLeftZone(").substringBefore("private fun drawTripleCarIcon(")
        assertTrue(left.contains("HudRenderPolicy.tripleArrivalClock(now, state.etaMinutes)"))
        // v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): 소요시간·남은 거리 줄을 한 줄로 합쳤다 — `18분 · 3.2km`
        assertTrue(left.contains("HudRenderPolicy.tripleRemainingTimeDistLabel(state.etaMinutes, state.remainingDestDistM)"))
        assertTrue(left.contains("HudRenderPolicy.tripleRemainRect(w, h)"))
        assertTrue(left.contains("HudRenderPolicy.tripleLeftVScale(w, h)"))
        assertTrue("도착 시각 자동 축소", left.contains("fitTextToWidth(etaText, etaPaint"))
        assertTrue("남은 시간·거리 자동 축소", left.contains("HudRenderPolicy.fitTextSize("))
        assertTrue(policy.contains("fun tripleRemainRect("))
        assertTrue(policy.contains("fun tripleRemainingTimeDistLabel("))
    }

    // ── CENTERFIT-01: 가운데 32% 자동 글자 크기 ─────────────────────────────

    @Test
    fun `V074_g4 fitTextSize 는 폭이 넘치면 비례해서 줄이고 최소 배율로 제한한다`() {
        // 들어가면 그대로
        assertEquals(20f, HudRenderPolicy.fitTextSize(20f, 90f, 120f), 1e-4f)
        // 넘치면 120/200 = 0.6 배
        assertEquals(12f, HudRenderPolicy.fitTextSize(20f, 200f, 120f), 1e-4f)
        // 최소 배율(0.6) 밑으로는 줄이지 않는다 — 0.5 배가 필요해도 0.6 배까지
        assertEquals(12f, HudRenderPolicy.fitTextSize(20f, 400f, 120f), 1e-4f)
        // minScale 을 낮추면 그만큼 더 줄인다
        assertEquals(10f, HudRenderPolicy.fitTextSize(20f, 400f, 120f, 0.5f), 1e-4f)
        // 이상한 입력은 기본 크기 유지
        assertEquals(20f, HudRenderPolicy.fitTextSize(20f, 0f, 120f), 1e-4f)
        assertEquals(20f, HudRenderPolicy.fitTextSize(20f, 100f, 0f), 1e-4f)
    }

    @Test
    fun `V074_g5 HudView 가운데 칸 텍스트는 말줄임 대신 자동 축소로 그린다`() {
        val center = hudView.substringAfter("private fun drawTripleCenterZone(").substringBefore("private fun drawTripleViaPoints(")
        assertTrue("도로/안내명 자동 축소", center.contains("val roadFit = fitTextToWidth(roadText, roadPaint, roadRect[2] - roadRect[0]"))
        assertTrue(hudView.contains("private fun fitTextToWidth("))
        val via = hudView.substringAfter("private fun drawTripleViaPoints(").substringBefore("private fun drawTripleTransitArrival(")
        assertTrue("경유 지점 자동 축소", via.contains("val fitted = fitTextToWidth(text, p, r[2] - r[0], 0.62f)"))
        val transit = hudView.substringAfter("private fun drawTripleTransitArrival(").substringBefore("private fun drawTripleSignalBadge(")
        assertTrue("대중교통 배너 자동 축소", transit.contains("fitTextToWidth(text, p, r[2] - r[0], 0.62f)"))
        val nextTurn = hudView.substringAfter("private fun drawTripleNextTurnPreview(").substringBefore("private fun drawTripleLaneArrows(")
        assertTrue("다다음 회전 예고 자동 축소", nextTurn.contains("val text = fitTextToWidth(base, tp, nr[2] - nr[0] - arrow - gap, 0.62f)"))
        // 거리 줄은 기존처럼 가로 배율 + 한 번 더 축소
        assertTrue(center.contains("HudRenderPolicy.tripleCenterWidthScale(w, state.mapOnRight)"))
        // fitTextToWidth 는 최소 크기까지 줄여도 넘칠 때만 truncateText 로 마지막 말줄임
        val helper = hudView.substringAfter("private fun fitTextToWidth(").substringBefore("private fun formatDistance(")
        assertTrue(helper.contains("HudRenderPolicy.fitTextSize(baseSize, need, maxW, minScale)"))
        assertTrue(helper.contains("return truncateText(text, paint, maxW)"))
    }

    // ── ARROW-CURVE-01: 곡선형 회전 화살표 ─────────────────────────────────

    @Test
    fun `V074_g6 중앙 회전 화살표는 좌우회전에 곡선형 화살표를 쓰고 직진은 곧은 화살표를 쓴다`() {
        val arrow = hudView.substringAfter("private fun drawManeuverArrow(").substringBefore("private fun applyGpsConfidenceStyle(")
        assertTrue("곡선 화살표 기하 사용", arrow.contains("CurvedTurnArrowPolicy.kindOf(key)"))
        // v1.01 (#6 `v1.01-BOLD-ROUNDED-TURN-ARROW-01`): 일반 회전은 굵은 단색 라운드 화살표(6방향 SSOT)로 그린다 —
        //   v0.74 의 얇은 곡선/곧은 화살표 렌더러는 이 헬퍼로 대체됐다.
        assertTrue("굵은 라운드 화살표 렌더러", arrow.contains("drawBoldRoundedTurnArrow("))
        assertTrue("방향 SSOT", arrow.contains("BoldRoundedArrowPolicy.directionFor("))
        val bold = hudView.substringAfter("private fun drawBoldRoundedTurnArrow(").substringBefore("v0.74 (ARROW-CURVE-01): 곡선형 회전 화살표")
        assertTrue("6방향 정책 기하", bold.contains("BoldRoundedArrowPolicy.geometry(direction)"))
        assertTrue("굵은 단색 몸통", bold.contains("STROKE_FRACTION"))
        assertTrue("쉐브론 화살촉", bold.contains("g.notchX"))
        // 대각선·급회전을 회전된 직선 화살표로 대신하던 옛 배선은 없어졌다
        assertFalse(arrow.contains("drawStraightArrow(canvas, cx, cy, size, -42f)"))
        assertFalse(arrow.contains("drawStraightArrow(canvas, cx, cy, size, 42f)"))
        assertFalse(arrow.contains("drawStraightArrow(canvas, cx, cy, size, -132f)"))
        assertFalse(arrow.contains("drawStraightArrow(canvas, cx, cy, size, 132f)"))
        val fn = hudView.substringAfter("private fun drawCurvedTurnArrow(").substringBefore("private fun drawStraightArrow(")
        assertTrue("3차 베지어 줄기", fn.contains("arrowPath.cubicTo("))
        assertTrue("화살촉 삼각형", fn.contains("arrowPath.lineTo(cx + s.leftX * size"))
        assertTrue(fn.contains("CurvedTurnArrowPolicy.shape(kind)"))
        // v1.01 (#6): CurvedTurnArrowPolicy.Kind(STRAIGHT·SLIGHT_LEFT·LEFT…)를 굵은 라운드 6방향으로 매핑한다
        assertTrue(arrow.contains("else -> curvedKind.name.lowercase()"))
    }

    // ── WALKMAP-01: 도보·자전거 고배율 미니맵 + 타일 상한 ────────────────

    @Test
    fun `V074_g7 도보와 자전거는 차량보다 훨씬 가까운 고배율 미니맵을 쓴다`() {
        assertTrue(HudRenderPolicy.tripleMapWalking("walking", "walking"))
        assertTrue(HudRenderPolicy.tripleMapBicycle("bicycle", "bicycle"))
        assertFalse(HudRenderPolicy.tripleMapBicycle("driving", "driving"))
        assertTrue(HudRenderPolicy.tripleMapPedestrian("walking", "walking"))
        assertTrue(HudRenderPolicy.tripleMapPedestrian("bicycle", "bicycle"))
        assertFalse(HudRenderPolicy.tripleMapPedestrian("driving", "driving"))
        // v0.89 (#11): 자전거는 줌 17 · 배율 0.9(≈110m) 로 도보(줌 19·0.6)와 분리
        assertEquals(19, HudRenderPolicy.tripleMapZoom(true))
        assertEquals(17, HudRenderPolicy.TRIPLE_BIKE_MAP_ZOOM)
        assertEquals(0.9f, HudRenderPolicy.TRIPLE_BIKE_MAP_SCALE, 0.0001f)
        assertEquals(17, HudRenderPolicy.tripleMapZoomFor("bicycle", "bicycle"))
        assertEquals(19, HudRenderPolicy.tripleMapZoomFor("walking", "walking"))
        assertEquals(16, HudRenderPolicy.tripleMapZoomFor("driving", "driving"))
        val walkR = HudRenderPolicy.tripleMapRadiusM(480f, 640f, 37.5, walking = true)
        val carR = HudRenderPolicy.tripleMapRadiusM(480f, 640f, 37.5, walking = false)
        assertTrue("도보 반경 $walkR", walkR in HudRenderPolicy.TRIPLE_WALK_RADIUS_MIN_M..HudRenderPolicy.TRIPLE_WALK_RADIUS_MAX_M)
        assertTrue("차량 대비 크게 확대 ${carR / walkR}", carR / walkR >= 5.0)
        // 미니맵 렌더러가 도보·자전거를 같은 고배율 분기로 쓴다
        val map = hudView.substringAfter("private fun drawTripleMiniMap(").substringBefore("private fun drawTriplePlaceOutline")
        assertTrue(map.contains("HudRenderPolicy.tripleMapBicycle(state.travelMode, state.iconMode)"))
        assertTrue(map.contains("val bikeMap = HudRenderPolicy.tripleMapBicycle(state.travelMode, state.iconMode)"))
        assertTrue(map.contains("HudRenderPolicy.tripleMapZoomFor(state.travelMode, state.iconMode)"))
        assertTrue(map.contains("HudRenderPolicy.tripleMapScaleFor("))
        assertTrue(map.contains("majorOnly = !pedestrian"))
    }

    @Test
    fun `V074_g8 도보 타일 윤곽선은 512px 로 묶어 40MB 캐시를 비우지 않는다`() {
        assertEquals(512, HudRenderPolicy.WALK_OUTLINE_MAX_PX)
        // OSM 256px 원본 → 2.0배(512px), Naver @2x 512px 원본 → 1.0배(그대로, 옛 3.2배 1638px·10.7MB 방지)
        assertEquals(2f, HudRenderPolicy.walkOutlineWorkingScale(256), 1e-4f)
        assertEquals(1f, HudRenderPolicy.walkOutlineWorkingScale(512), 1e-4f)
        assertEquals(2f, HudRenderPolicy.walkOutlineWorkingScale(128), 1e-4f)
        assertEquals(1f, HudRenderPolicy.walkOutlineWorkingScale(0), 1e-4f)
        // 옛 3.2배(1638px) 작업 시 타일 한 장 메모리(1638² × 4B ≈ 10.7MB)는 64MB 캐시에 6장 미만 —
        // 새 512px(1.05MB)는 60장 가까이 들어간다
        val oldBytes = 1638 * 1638 * 4L
        val newBytes = 512 * 512 * 4L
        assertTrue("옛 작업 메모리 $oldBytes", oldBytes > 10L * 1024 * 1024)
        assertTrue("새 작업 메모리 $newBytes", newBytes < 2L * 1024 * 1024)
        // TileManager 가 새 작업 배율과 Error 방어를 쓴다
        assertTrue(tileManager.contains("HudRenderPolicy.walkOutlineWorkingScale(src.width)"))
        assertTrue(tileManager.contains("catch (t: Throwable)"))
        assertFalse("옛 3.2배 고정 작업 제거", tileManager.contains("upscale(src, WALK_OUTLINE_SCALE)"))
        assertTrue(tileManager.contains("CACHE_BYTES = 64L * 1024 * 1024"))
    }

    @Test
    fun `V074_g9 HudView 는 state 없이 생성돼도 안전하고 소요시간 상태를 유지한다`() {
        val view = HudView(TestContext())
        assertNotNull(view)
        view.state = HudState(etaMinutes = 83)
        assertEquals(83, view.state.etaMinutes)
        assertEquals("1시간 23분", HudRenderPolicy.tripleDurationText(view.state.etaMinutes))
        assertTrue(hudView.contains("val s: HudState? = state"))
    }
}
