package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.TransitMapIconPolicy
import com.rokid.hud.shared.guide.WalkMapPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.76 glasses 회귀 테스트 —
 *  CENTER-CLEAR-TURN-01 · TRANSIT-BOARD-ICON-01 · TRANSIT-MAP-ICON-01 ·
 *  MYCAR-ARROW-HEADING-01 · WALK-BUILDING-OUTLINE-01.
 */
class V076GlassesTest {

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

    private val sizes = listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)

    // ── 1. CENTER-CLEAR-TURN-01 ─────────────────────────────────────────────

    @Test
    fun `V076_g1 회전 완료 신호가 지난 회전 문구·화살표·다다음 예고를 지운다`() {
        // 가운데 안내 문장 — 지난 회전 문구 제거 정책 사용 (v0.77: TurnLookaheadPolicy 가 CenterTurnClearPolicy 를 감싼다)
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.TurnLookaheadPolicy.decideInstruction("))
        assertTrue(repoFile("shared/src/main/java/com/rokid/hud/shared/guide/TurnLookaheadPolicy.kt").readText()
            .contains("CenterTurnClearPolicy.clearPassedInstruction(instr, true)"))
        // 회전 완료 뒤 중앙 화살표는 다가오는 다음 회전 또는 직진
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.TurnLookaheadPolicy.decideManeuver("))
        assertTrue(hudView.contains("CenterTurnClearPolicy.shouldShowNextTurnPreview("))
        // tripleCenterManeuver 도 turnCleared 를 우선 처리
        val start = hudView.indexOf("private fun tripleCenterManeuver(): String {")
        assertTrue(start > 0)
        val body = hudView.substring(start, start + 600)
        assertTrue(body.contains("if (state.turnCleared) return activeManeuver()"))
        // 다다음 회전 예고는 회전 완료 직후 숨긴다
        assertTrue(hudView.contains("CenterTurnClearPolicy.shouldShowNextTurnPreview("))
        // 상태 필드 · 프로토콜 매핑
        assertTrue(hudState.contains("val turnCleared: Boolean = false"))
        assertTrue(btClient.contains("turnCleared = parsed.msg.turnCleared"))
    }

    // ── 2. TRANSIT-BOARD-ICON-01: 승차 중 버스·지하철 모양 그림 ──────────────

    @Test
    fun `V076_g2 승차 수단 아이콘 영역이 480x640·320x480·480x480·640x480 에서 겹침 0px 이다`() {
        assertEquals("bus", HudRenderPolicy.tripleTransitVehicleKind("bus"))
        assertEquals("subway", HudRenderPolicy.tripleTransitVehicleKind("subway"))
        assertEquals("train", HudRenderPolicy.tripleTransitVehicleKind("train"))
        assertEquals("", HudRenderPolicy.tripleTransitVehicleKind(""))
        assertEquals("", HudRenderPolicy.tripleTransitVehicleKind("walking"))
        for ((w, h) in sizes) {
            assertTrue("${w}x$h 승차 수단 아이콘 겹침", HudRenderPolicy.tripleTransitVehicleNoOverlap(w, h))
            val r = HudRenderPolicy.tripleTransitVehicleRect(w, h)
            val z = HudRenderPolicy.tripleGuideZone(w, h)
            assertTrue("${w}x$h 우측 안내 구역 안", r[0] >= z[0] && r[2] <= z[2] && r[1] >= z[1] && r[3] <= z[3])
            assertTrue("${w}x$h 상단 2/3 비움", r[1] >= HudRenderPolicy.tripleBandTop(w, h) - 0.01f)
        }
    }

    @Test
    fun `V076_g2b HudView 가 승차 중 수단에 맞는 버스·지하철·기차 그림을 그린다`() {
        assertTrue(hudView.contains("HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle).isNotEmpty()"))
        assertTrue(hudView.contains("drawTripleTransitVehicleIcon(canvas, w, h)"))
        val start = hudView.indexOf("private fun drawTripleTransitVehicleIcon(")
        assertTrue(start > 0)
        val body = hudView.substring(start, start + 900)
        assertTrue(body.contains("\"subway\" -> drawTripleSubwayIcon("))
        assertTrue(body.contains("\"train\" -> drawTripleTrainIcon("))
        assertTrue(body.contains("else -> drawTripleBusIcon("))
        // 승차 수단 아이콘이 차량 전용 차선·분기 그림보다 먼저(대중교통 승차 중에는 차선 없음)
        val center = hudView.indexOf("private fun drawTripleCenterZone(")
        val vehicleIdx = hudView.indexOf("drawTripleTransitVehicleIcon(canvas, w, h)", center)
        val forkIdx = hudView.indexOf("else if (isDriving() && !state.indoorParking && !eyeMinimal)", center)
        assertTrue(vehicleIdx in center until forkIdx)
        assertTrue(hudState.contains("val transitVehicle: String = \"\""))
        assertTrue(btClient.contains("transitVehicle = parsed.msg.transitVehicle"))
    }

    // ── 3. TRANSIT-MAP-ICON-01: 미니맵 정류장·역 아이콘 ──────────────────────

    @Test
    fun `V076_g3 미니맵이 버스정류장·지하철역을 서로 다른 아이콘으로 그리고 겹침을 건너뛴다`() {
        assertTrue(hudView.contains("drawTripleTransitPois(canvas, gpxX, gpxY, n, scale, cx, cy, left, top, mw, mh)"))
        assertTrue(hudView.contains("TransitMapIconPolicy.decode(state.transitPois)"))
        assertTrue(hudView.contains("TransitMapIconPolicy.visible("))
        val start = hudView.indexOf("private fun drawTransitPoiGlyph(")
        assertTrue(start > 0)
        val body = hudView.substring(start, start + 900)
        assertTrue(body.contains("TransitMapIconPolicy.KIND_SUBWAY"))
        assertTrue("겹침 시 건너뜀", body.contains("drawTransitPoiGlyph"))
        assertTrue(hudView.contains("if (occupied.any { RectF.intersects(it, box) || (labelRect != null && RectF.intersects(it, labelRect)) }) continue"))
        assertEquals(TransitMapIconPolicy.KIND_SUBWAY, TransitMapIconPolicy.kindOf("subway"))
        assertTrue(hudState.contains("val transitPois: String = \"\""))
        assertTrue(btClient.contains("transitPois = parsed.msg.transitPois"))
    }

    // ── 4. MYCAR-ARROW-HEADING-01: 내 차 화살표 회전·차선 이동 ───────────────

    @Test
    fun `V076_g4 내 차 화살표가 경로 방향·차선 위치·저속 유지 정책으로 그려진다`() {
        assertTrue(hudView.contains("MyCarArrowPolicy.travelHeadingDeg("))
        assertTrue(hudView.contains("MyCarArrowPolicy.arrowAngleDeg("))
        assertTrue(hudView.contains("MyCarArrowPolicy.laneShiftPx("))
        assertTrue(hudView.contains("MyCarArrowPolicy.fadeByTurnDistance("))
        assertTrue(hudView.contains("drawTripleCarArrow(canvas, carCx, cy,"))
        // 전 경로 화살표(전체 화면 등)도 경로 접선 우선 + 정차 유지
        val start = hudView.indexOf("private fun playerArrowAngleDeg(): Float {")
        assertTrue(start > 0)
        val body = hudView.substring(start, start + 600)
        assertTrue(body.contains("MyCarArrowPolicy.travelHeadingDeg("))
        // v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 직전 방향과 이어지는 공용 접선(방향 일관)으로 교체
        assertTrue(body.contains("MyCarArrowPolicy.routeTangentHeadingDeg("))
        assertTrue(body.contains("state.waypoints, state.latitude, state.longitude, playerHeadingHoldDeg"))
        // 폰 지도도 같은 정책을 쓴다
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("MyCarArrowPolicy.arrowAngleDeg("))
        assertTrue(main.contains("service?.selfArrowHeadingDeg("))
        assertTrue(main.contains("updateTransitPoiMarkers()"))
        assertTrue(main.contains("buildTransitPoiMarkerIcon("))
    }

    // ── 5. WALK-BUILDING-OUTLINE-01: 얇은 건물 외곽선 + 랜드마크 ────────────

    @Test
    fun `V076_g5 도보 지도는 건물을 솔리드로 채우지 않고 얇은 외곽선과 랜드마크 이름만 그린다`() {
        assertFalse(WalkMapPolicy.BUILDING_FILL_ALLOWED)
        assertEquals(0, WalkMapPolicy.outlineFillAlpha(36))
        // 도보 분기: 외곽선만 그린다(면 채움 drawPath 없음)
        val walkBranch = hudView.indexOf("if (isWalkingHud()) {\n                // v0.76: 솔리드 금지")
        assertTrue("도보 외곽선 분기", walkBranch > 0)
        val branchBlock = hudView.substring(walkBranch, walkBranch + 600)
        assertTrue(branchBlock.contains("WalkMapPolicy.BUILDING_OUTLINE_ALPHA"))
        assertTrue(branchBlock.contains("WalkMapPolicy.outlineStrokeWidth(lv)"))
        assertTrue(branchBlock.contains("canvas.drawPath(path, outlineStrokePaint)"))
        val elseIdx = branchBlock.indexOf("} else {")
        assertTrue(elseIdx > 0)
        assertFalse("도보 분기에서 면 채움 금지", branchBlock.substring(0, elseIdx).contains("outlineFillPaint"))
        // 도보 타일(건물 윤곽선)은 연한 알파로 그린다
        assertTrue(hudView.contains("if (!majorOnly) walkTilePaint else tilePaint"))
        assertTrue(hudView.contains("WalkMapPolicy.WALK_TILE_ALPHA"))
        assertTrue(WalkMapPolicy.WALK_TILE_ALPHA < 255)
        // 랜드마크 이름(역·출구 등) — 가까운 것만, 겹치면 건너뜀
        assertTrue(hudView.contains("if (walking || isDriving()) drawTripleWalkLandmarks("))
        assertTrue(hudView.contains("WalkMapPolicy.visibleLandmarks("))
        assertTrue(hudView.contains("state.landmarks"))
        // 보행 경로·내 위치 화살표는 타일·랜드마크 뒤(위)에 그려진다 — drawTiles 호출이 랜드마크·화살표보다 먼저
        val mapStart = hudView.indexOf("private fun drawTripleMiniMap(")
        val tileCall = hudView.indexOf("drawTiles(canvas, cx, cy, gpxX, gpxY, mw, mh, n, zoom, majorOnly = !pedestrian, scale = scale)", mapStart)
        val lmCall = hudView.indexOf("if (walking || isDriving()) drawTripleWalkLandmarks(", mapStart)
        val carCall = hudView.indexOf("drawTripleCarArrow(canvas, carCx, cy,", mapStart)
        assertTrue(tileCall in mapStart until lmCall && lmCall < carCall)
        // v0.74 WALKMAP-01 안전선 유지
        val tm = repoFile("glasses/src/main/java/com/rokid/hud/glasses/TileManager.kt").readText()
        assertTrue(tm.contains("catch (t: Throwable)"))
        assertTrue(tm.contains("WALK_OUTLINE_MAX_PX") || repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText().contains("WALK_OUTLINE_MAX_PX"))
    }
}
