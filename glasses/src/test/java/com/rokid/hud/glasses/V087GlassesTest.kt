package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.GantrySignTextPolicy
import com.rokid.hud.shared.guide.RoundaboutDiagramPolicy
import com.rokid.hud.shared.guide.SignBoardPolicy
import com.rokid.hud.shared.guide.TransitTimelinePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.87 (Wave 2) glasses 회귀 테스트.
 *  - 3·4번 문형(갠트리) 전용 레이아웃 rect + 상호배타 등록 + 전 해상도 × mapOnRight 겹침 0px
 *  - 9번 보조줄 `이어서 Nm` 단일 소유자(문형 활성 시 nextTurn 미등록)
 *  - 10번 연속 갈림길 50~150m 2단 선화 활성 조건 + doubleJct/confusingFork 이중 표시 금지
 *  - 12번 상단 v0.71 이정표 ↔ v6.7 고속 이정표 교차 겹침 0 + 문형 활성 시 중복 억제
 *  - 0c번 대중교통 우측 칸 타임라인 레이아웃 겹침 0px
 *  - 7번 C · 솔리드 실루엣 · -5 아이콘 전용 · 11 경로 회피 · -2 Heading-Up · 6 하한 · 13 회전교차로 가드 배선
 */
class V087GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val policy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }

    private val allSizes = listOf(
        480f to 640f,
        480f to 380f,
        480f to 480f,
        320f to 480f,
        640f to 480f
    )

    private fun boardEncoded(): String {
        val board = SignBoardPolicy.build(
            maneuver = "straight",
            instruction = "직진 — 서울 방면",
            turnLanesRaw = "left|through|right",
            destinationLanesRaw = "부평IC|서울|인천",
            distM = 80.0,
            speedKmh = 60.0,
            branchContext = true
        )!!
        return SignBoardPolicy.encode(board)
    }

    @Test
    fun `V087_4 문형 rect 3종 상호배타 등록·전 해상도×mapOnRight×batteryBottom 겹침 0px`() {
        for ((w, h) in allSizes) {
            for (mapOnRight in listOf(false, true)) {
                for (bat in listOf(false, true)) {
                    val tag = "${w.toInt()}x${h.toInt()} mapRight=$mapOnRight bat=$bat"
                    assertTrue("$tag 문형 자체 겹침 0px", HudRenderPolicy.tripleGantryNoOverlap(w, h, mapOnRight, bat))
                    for (lanes in listOf(0, 2, 4, 5)) {
                        assertTrue("$tag lanes=$lanes 문형 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(
                            w, h, lanes, mapOnRight, cameraAlert = false, signalBadge = false,
                            batteryBottom = bat, gantry = true
                        ))
                        assertTrue("$tag lanes=$lanes 상단 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(
                            w, h, lanes, mapOnRight, batteryBottom = bat
                        ))
                    }
                    val names = HudRenderPolicy.tripleElementRects(
                        w, h, 4, mapOnRight, batteryBottom = bat, gantry = true
                    ).map { it.first }
                    assertTrue("$tag gantryHeader", names.contains("gantryHeader"))
                    assertTrue("$tag gantryPanel", names.contains("gantryPanel"))
                    assertTrue("$tag gantrySub", names.contains("gantrySub"))
                    // 상호배타: 문형 활성 시 회전·도로·다다음 예고 줄은 등록되지 않는다
                    assertFalse("$tag maneuver 중복", names.contains("maneuver"))
                    assertFalse("$tag road 중복", names.contains("road"))
                    assertFalse("$tag nextTurn 중복(보조줄 단일 소유)", names.contains("nextTurn"))
                    assertFalse("$tag transitArrival 중복", names.contains("transitArrival"))
                }
            }
        }
    }

    @Test
    fun `V087_3 문형 활성 가드 - 도착·눈피로 최소표시·주차장·도보·1갈래는 꺼진다`() {
        val board = boardEncoded()
        assertTrue(HudRenderPolicy.tripleGantryActive(board, isDriving = true, arrived = false, eyeMinimal = false, indoorParking = false, walking = false))
        assertFalse(HudRenderPolicy.tripleGantryActive(board, isDriving = false, arrived = false, eyeMinimal = false, indoorParking = false, walking = false))
        assertFalse(HudRenderPolicy.tripleGantryActive(board, isDriving = true, arrived = true, eyeMinimal = false, indoorParking = false, walking = false))
        assertFalse(HudRenderPolicy.tripleGantryActive(board, isDriving = true, arrived = false, eyeMinimal = true, indoorParking = false, walking = false))
        assertFalse(HudRenderPolicy.tripleGantryActive(board, isDriving = true, arrived = false, eyeMinimal = false, indoorParking = true, walking = false))
        assertFalse(HudRenderPolicy.tripleGantryActive(board, isDriving = true, arrived = false, eyeMinimal = false, indoorParking = false, walking = true))
        // 1갈래 이정표는 문형이 아니라 기존 도로표지판 상자로 — 문형 비활성
        val one = SignBoardPolicy.build(
            maneuver = "right", instruction = "우회전 — 계양대로 방면", distM = 80.0, speedKmh = 50.0
        )!!
        assertFalse(HudRenderPolicy.tripleGantryActive(SignBoardPolicy.encode(one), true, false, false, false, false))
        assertFalse(HudRenderPolicy.tripleGantryActive("", true, false, false, false, false))
    }

    @Test
    fun `V087_10 연속 갈림길 50~150m 2단 선화 활성 조건과 이중 표시 금지`() {
        val board = boardEncoded()
        assertTrue(HudRenderPolicy.tripleGantryChainActive(board, true, false, false, false, false, "right", 90))
        assertTrue(HudRenderPolicy.tripleGantryChainActive(board, true, false, false, false, false, "left", 50))
        assertTrue(HudRenderPolicy.tripleGantryChainActive(board, true, false, false, false, false, "right", 150))
        assertFalse(HudRenderPolicy.tripleGantryChainActive(board, true, false, false, false, false, "right", 40))
        assertFalse(HudRenderPolicy.tripleGantryChainActive(board, true, false, false, false, false, "right", 200))
        assertFalse(HudRenderPolicy.tripleGantryChainActive(board, true, false, false, false, false, "", 90))
        assertFalse(HudRenderPolicy.tripleGantryChainActive(board, true, true, false, false, false, "right", 90))
        // HudView: 2단 활성 시 doubleJct·confusingFork 를 이중 표시하지 않는다
        assertTrue(hudView.contains("val doubleJct = if (isDriving() && !gantryChainOn)"))
        assertTrue(hudView.contains("val confusingFork = if (isDriving() && !eyeMinimal && !gantryChainOn)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleChainNextText(state.nextTurnDistM, state.nextTurnManeuver, state.nextTurnInstruction)"))
    }

    @Test
    fun `V087_12 상단 이정표지판-고속 이정표 교차 겹침 0·문형 활성 시 상단 중복 억제`() {
        for ((w, h) in allSizes) {
            for (sb in 1..3) {
                for (hw in 1..3) {
                    assertTrue("${w.toInt()}x${h.toInt()} sb=$sb hw=$hw 겹침 0",
                        HudRenderPolicy.topBoardsNoOverlap(w, h, sb, hw, gantryActive = false))
                    assertTrue("${w.toInt()}x${h.toInt()} sb=$sb hw=$hw 문형 활성 겹침 0",
                        HudRenderPolicy.topBoardsNoOverlap(w, h, sb, hw, gantryActive = true))
                }
            }
            // 둘 다 있으면 고속 이정표가 이정표지판 아래로 내려간다
            val lay = HudRenderPolicy.topBoardsLayout(w, h, 3, 3, gantryActive = false)
            assertNotNull(lay.signBoard)
            assertNotNull(lay.highway)
            assertTrue("고속 이정표 top >= 이정표지판 bottom", lay.highway!![1] >= lay.signBoard!![3])
            assertFalse(HudRenderPolicy.rectsIntersect(lay.signBoard, lay.highway))
            // 문형 활성 시 상단 v0.71 이정표지판은 억제(중복 0)
            val g = HudRenderPolicy.topBoardsLayout(w, h, 3, 3, gantryActive = true)
            assertNull("문형 활성 시 상단 이정표지판 억제", g.signBoard)
            assertNotNull(g.highway)
            assertEquals(HudRenderPolicy.HIGHWAY_SIGNBOARD_TOP, g.highway!![1], 0.01f)
        }
        assertTrue(hudView.contains("topBoardsLayout(w, h, board.slots.size, 0, gantryActive = false).signBoard"))
        assertTrue(hudView.contains("val r = if (gantryOn) return else HudRenderPolicy.topBoardsLayout"))
        assertTrue(hudView.contains("HudRenderPolicy.topBoardsLayout(w, h, signSlots, lines.size, gantryOn).highway"))
    }

    @Test
    fun `V087_0c 대중교통 타임라인 레이아웃 겹침 0px·전 해상도`() {
        for ((w, h) in allSizes) {
            for (mapOnRight in listOf(false, true)) {
                for (bat in listOf(false, true)) {
                    val tag = "${w.toInt()}x${h.toInt()} mapRight=$mapOnRight"
                    assertTrue("$tag 타임라인 자체 겹침 0", HudRenderPolicy.tripleTransitTimelineNoOverlap(w, h, mapOnRight))
                    for (cam in listOf(false, true)) {
                        assertTrue("$tag cam=$cam 타임라인 겹침 0", HudRenderPolicy.tripleHasNoOverlap(
                            w, h, 4, mapOnRight, cameraAlert = cam, batteryBottom = bat, transitTimeline = true
                        ))
                    }
                    val names = HudRenderPolicy.tripleElementRects(
                        w, h, 4, mapOnRight, batteryBottom = bat, transitTimeline = true
                    ).map { it.first }
                    assertTrue("$tag transitHeader", names.contains("transitHeader"))
                    assertTrue("$tag transitTimeline", names.contains("transitTimeline"))
                    assertFalse("$tag laneLabel 중복", names.contains("laneLabel"))
                    assertFalse("$tag maneuver 중복", names.contains("maneuver"))
                    assertFalse("$tag road 중복", names.contains("road"))
                    assertFalse("$tag nextTurn 중복", names.contains("nextTurn"))
                }
            }
        }
        // 행 세로 균등 분할이 타임라인 안에 머문다
        val tr = HudRenderPolicy.tripleTransitTimelineRect(480f, 640f)
        val rows = HudRenderPolicy.tripleTransitRowRects(480f, 640f, 5)
        assertEquals(5, rows.size)
        assertEquals(tr[1], rows.first()[1], 0.01f)
        assertEquals(tr[3], rows.last()[3], 0.01f)
        assertTrue(rows.all { it[0] == tr[0] && it[2] == tr[2] })
    }

    @Test
    fun `V087_7_13_11_-5_-2_6 HudView v0-87 배선 확인`() {
        // 3·5번 문형: tripleCenterManeuver SSOT + GantrySignTextPolicy + 강조 테마(1.4px/진행, 1.0px/비진행)
        val gantryFn = hudView.substringAfter("private fun drawTripleGantry(").substringBefore("private fun drawTripleTransitTimelinePanel(")
        assertTrue(gantryFn.contains("tripleCenterManeuver()"))
        assertTrue(gantryFn.contains("GantrySignTextPolicy.fitBranches"))
        assertTrue(gantryFn.contains("weight = if (active) 1.4f else 1.0f"))
        assertTrue(gantryFn.contains("strokeWidth = if (active) maxOf(1.4f, floor) else floor"))
        assertTrue(gantryFn.contains("color = if (active) hudBrightGreen else hudGreen"))
        assertFalse("문형에 영문 ETA 금지", gantryFn.contains("\"ETA"))
        // 6번: 하한 정책 사용
        assertTrue(gantryFn.contains("HudReadabilityFloorPolicy.strokePx"))
        assertTrue(gantryFn.contains("HudReadabilityFloorPolicy.textPx"))
        // 0c번 타임라인 패널 배선
        val transitFn = hudView.substringAfter("private fun drawTripleTransitTimelinePanel(").substringBefore("private fun drawTripleNextTurnPreview(")
        assertTrue(transitFn.contains("TransitTimelinePolicy.layoutRows"))
        assertTrue(transitFn.contains("drawTransitVehicleGlyph"))
        assertTrue(transitFn.contains("하차 · "))
        assertTrue(hudView.contains("if (transitTimelineOn) {\n            // v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01)"))
        // 7번: C · 솔리드 실루엣 — 컷아웃 화살표/솔리드 채움/옆길 스펙
        assertTrue(hudView.contains("drawSolidCutoutArrow("))
        assertTrue(hudView.contains("StructureSolidIconPolicy.SOLID_FILL_COLOR"))
        assertTrue(hudView.contains("StructureSolidIconPolicy.CUTOUT_COLOR"))
        assertTrue(hudView.contains("private fun solidStructureSpec()"))
        val sideFn = hudView.substringAfter("private fun drawTripleUnderpassSideGraphic(").substringBefore("private fun drawTripleJunctionCompare(")
        assertTrue(sideFn.contains("solidStructureSpec()"))
        // v0.99 (#11): 지하차도 옆길 화살표는 중앙→옆길 단일 베지어 곡선(UnderpassSideArrowPolicy)
        assertTrue(sideFn.contains("UnderpassSideArrowPolicy.sample("))
        assertFalse(sideFn.contains("drawSolidGreenArrow"))
        // -5번·11번: 지도 시설 아이콘 글자 없음 + 경로 회피
        val walkFn = hudView.substringAfter("private fun drawTripleWalkLandmarks(").substringBefore("private fun drawTriplePlaceOutline(")
        assertFalse("지도 시설 이름 글자 미표시", walkFn.contains("canvas.drawText(lm.name"))
        assertTrue(walkFn.contains("PoiCorridorAvoidPolicy"))
        assertTrue(walkFn.contains("avoid.chooseSpot("))
        assertTrue(hudView.contains("MapPoiIconPolicy.POLICE"))
        assertTrue(hudView.contains("MapPoiIconPolicy.SCHOOL"))
        assertTrue(hudView.contains("MapPoiIconPolicy.HOSPITAL"))
        // -2번: 경로이탈 Heading-Up 평활
        assertTrue(hudView.contains("OffRouteHeadingPolicy.stepDisplayBearing("))
        assertTrue(hudView.contains("mapRotationDeg"))
        // 13번: 회전교차로 소형 화면 가드
        val rbFn = hudView.substringAfter("private fun drawTripleRoundaboutDiagram(").substringBefore("private fun drawTripleRoundaboutNumberlessDiagram(")
        assertTrue(rbFn.contains("RoundaboutDiagramPolicy.layout("))
        assertTrue(rbFn.contains("lay.numberRadius"))
    }

    @Test
    fun `V087_13 480x380 회전교차로 도식 번호가 안내 구역 안에 들어간다`() {
        for ((w, h) in listOf(480f to 640f, 480f to 380f, 480f to 480f, 320f to 480f)) {
            val r = HudRenderPolicy.tripleRoundaboutRect(w, h, false)
            val zw = r[2] - r[0]
            val zh = r[3] - r[1]
            for (exit in listOf(1, 2, 3, 4, 5, 6)) {
                assertTrue("${w.toInt()}x${h.toInt()} ${exit}번째 출구", RoundaboutDiagramPolicy.numbersFitInside(zw, zh, exit))
            }
        }
    }

    @Test
    fun `V087_14 약칭 사전 상수-ETA 금지 계약`() {
        assertTrue(GantrySignTextPolicy.dictPairsCollisionFree())
        assertTrue(GantrySignTextPolicy.containsEta("ETA 12:00"))
        assertTrue(GantrySignTextPolicy.noEta(listOf("부평IC", "이어서 90m")))
        // 문형·타임라인 정책 상수화 확인
        assertTrue(TransitTimelinePolicy.decode(TransitTimelinePolicy.encode(listOf("가", "나"), 0, 1)) != null)
    }
}
