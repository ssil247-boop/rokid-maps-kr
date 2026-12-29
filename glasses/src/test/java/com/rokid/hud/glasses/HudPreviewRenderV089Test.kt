package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.SignBoard
import com.rokid.hud.shared.guide.SignBoardPolicy
import com.rokid.hud.shared.guide.SignSlot
import com.rokid.hud.shared.guide.TransitTimelinePolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * v0.89 Wave 1 실제 `HudView.onDraw` 정지 이미지 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_89/`:
 *  - `preview_480x640_lane_real_arrows.png` — 4차선 좌회전 실제 화살표(L,S,S,R)
 *  - `preview_480x640_right_panel_direction.png` — 우측 패널 `○○ 방향`
 *  - `preview_480x640_gantry_direction.png` — 문형 안내표지판 `○○ 방향`
 *  - `preview_480x640_subway_demo.png` — 지하철/모의주행(남은 역 줄·내리세요)
 *  - `preview_480x380_landscape.png` — 480×380 가로형 겹침 0px
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudPreviewRenderV089Test {

    private val outDir = "/workspace/downloads/balni_v0_89"

    private fun baseState(now: Long): HudState {
        val lat = 37.5256
        val lng = 126.7224
        return HudState(
            latitude = lat, longitude = lng, bearing = 35f, speed = 11.1f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat + 0.0012, lng + 0.0009),
                Waypoint(lat + 0.0024, lng + 0.0016),
                Waypoint(lat + 0.0030, lng + 0.0035)
            ),
            instruction = "좌회전 — 롯데마트",
            distToNextStep = 80.0,
            etaMinutes = 12,
            maneuver = "left",
            stateManeuver = "left",
            rawManeuver = "left",
            laneTurns = "L,S,S,R",
            lanePublic = true,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 84, batteryUpdatedAtMs = now,
            phoneBatteryPct = 76, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "장제로",
            nextTurnManeuver = "", nextTurnDistM = -1,
            eyeMode = 0
        )
    }

    private fun render(w: Int, h: Int, state: HudState, envKey: String, defaultName: String): Bitmap {
        val ctx = RuntimeEnvironment.getApplication()
        val view = HudView(ctx)
        view.state = state
        view.textAlpha = 1f
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        view.draw(canvas)
        val outPath = System.getenv(envKey) ?: "$outDir/$defaultName"
        val out = File(outPath)
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("미리보기 파일 $outPath", out.exists() && out.length() > 1000)
        return bmp
    }

    private fun greenPixels(bmp: Bitmap, r: FloatArray): Int {
        val w = bmp.width
        val h = bmp.height
        val l = r[0].toInt().coerceAtLeast(0)
        val t = r[1].toInt().coerceAtLeast(0)
        val rr = r[2].toInt().coerceAtMost(w - 1)
        val b = r[3].toInt().coerceAtMost(h - 1)
        var n = 0
        for (y in t..b) for (x in l..rr) {
            val p = bmp.getPixel(x, y)
            if (Color.green(p) > 60 && Color.green(p) > Color.red(p) + 20) n++
        }
        return n
    }

    private fun totalGreen(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        return pixels.count { Color.green(it) > 60 && Color.green(it) > Color.red(it) + 20 }
    }

    /** v0.89 (#1): tripleLaneShapeFor 는 원본 방향을 그대로 — 비추천 차선도 실제 화살표. */
    @Test
    fun v089LaneShapeKeepsRealDirection() {
        assertEquals("SR", HudRenderPolicy.tripleLaneShapeFor("SR", "straight"))
        assertEquals("R", HudRenderPolicy.tripleLaneShapeFor("R", "straight"))
        assertEquals("R", HudRenderPolicy.tripleLaneShapeFor("R", "left"))
        assertEquals("S", HudRenderPolicy.tripleLaneShapeFor("S", "left"))
        assertEquals("", HudRenderPolicy.tripleLaneShapeFor("-", "left"))
        assertTrue(HudRenderPolicy.tripleLaneActiveFor("L", "left"))
        assertTrue(!HudRenderPolicy.tripleLaneActiveFor("R", "left"))
    }

    @Test
    fun render480x640LaneRealArrows() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(signBoard = "")
        val bmp = render(480, 640, st, "HUD_V089_LANE_OUT", "preview_480x640_lane_real_arrows.png")
        assertTrue(totalGreen(bmp) > 500)
        val row = HudRenderPolicy.tripleLaneRowRect(480f, 640f, 4, false)
        val c0 = HudRenderPolicy.tripleLaneCellRect(row, 0, 4)
        val c3 = HudRenderPolicy.tripleLaneCellRect(row, 3, 4)
        // 1차선(좌회전)은 채움 강조 — 밝기 높음 / 4차선(우회전, 비추천)도 흐린 화살표 픽셀이 그려진다
        assertTrue("1차선 강조 픽셀 ${greenPixels(bmp, c0)}", greenPixels(bmp, c0) > 30)
        assertTrue("4차선 원본 우회전 화살표 픽셀 ${greenPixels(bmp, c3)}", greenPixels(bmp, c3) > 8)
        assertTrue("480×640 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 4, false, batteryBottom = true))
    }

    @Test
    fun render480x640RightPanelDirection() {
        val now = System.currentTimeMillis()
        // v0.89 (#3): 우측 패널 도로표지판 상자에 `○○ 방향` — 안내문 지점명(경로 API)에서 지명을 뽑는다
        val st = baseState(now).copy(
            signBoard = "",
            instruction = "좌회전 — 롯데마트",
            distToNextStep = 120.0
        )
        val bmp = render(480, 640, st, "HUD_V089_DIR_OUT", "preview_480x640_right_panel_direction.png")
        val road = HudRenderPolicy.tripleRoadRect(480f, 640f, false)
        assertTrue("도로표지판 상자 픽셀 ${greenPixels(bmp, road)}", greenPixels(bmp, road) > 60)
        assertTrue("480×640 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
    }

    @Test
    fun render480x640GantryDirection() {
        val now = System.currentTimeMillis()
        // v0.89 (#3): 문형(갠트리) 표지판 활성 갈래도 `○○ 방향`
        val board = SignBoard(
            slots = listOf(
                SignSlot("L", "롯데마트", ""),
                SignSlot("R", "삼산경찰서", "")
            ),
            activeIndex = 0, distM = 180.0, speedKmh = 40.0
        )
        val st = baseState(now).copy(
            signBoard = SignBoardPolicy.encode(board),
            instruction = "좌회전 — 롯데마트",
            roadName = "장제로",
            distToNextStep = 150.0
        )
        assertTrue(HudRenderPolicy.tripleGantryActive(st.signBoard, true, false, false, false, false))
        val bmp = render(480, 640, st, "HUD_V089_GANTRY_OUT", "preview_480x640_gantry_direction.png")
        val panels = HudRenderPolicy.tripleGantryPanelRect(480f, 640f, false)
        assertTrue("문형 패널 픽셀 ${greenPixels(bmp, panels)}", greenPixels(bmp, panels) > 80)
        assertTrue("480×640 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
    }

    @Test
    fun render480x640SubwayDemo() {
        val now = System.currentTimeMillis()
        // v0.89 (#9·#12): 지하철 모의주행 — 남은 역 줄 배너 + 내리세요 알림
        val encoded = TransitTimelinePolicy.encode(listOf("인천역", "부평역", "삼산역", "구월역"), 2, 3)
        val st = baseState(now).copy(
            signBoard = "",
            travelMode = "transit",
            iconMode = "subway",
            transitVehicle = "subway",
            transitStops = encoded,
            transitStopInfo = "현재 삼산역 · 하차할 구월역까지 1역 남음",
            transitBoardText = "남은 역 1개 ●○○",
            alightAlert = "곧 내리세요 · 구월역",
            instruction = "지하철 이동 중",
            maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V089_SUBWAY_OUT", "preview_480x640_subway_demo.png")
        assertTrue(totalGreen(bmp) > 400)
        assertTrue("타임라인 헤더 픽셀", greenPixels(bmp, HudRenderPolicy.tripleTransitHeaderRect(480f, 640f)) > 20)
        assertTrue("타임라인 행 픽셀", greenPixels(bmp, HudRenderPolicy.tripleTransitTimelineRect(480f, 640f)) > 60)
    }

    @Test
    fun render480x380Landscape() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(signBoard = "")
        val bmp = render(480, 380, st, "HUD_V089_LANDSCAPE_OUT", "preview_480x380_landscape.png")
        assertTrue(totalGreen(bmp) > 300)
        assertTrue("480×380 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false, batteryBottom = false))
    }
}
