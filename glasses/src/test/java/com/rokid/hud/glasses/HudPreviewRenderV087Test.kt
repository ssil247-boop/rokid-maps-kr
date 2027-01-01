package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.SignBoardPolicy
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
 * v0.87 (Wave 2): **실제 HudView.onDraw 정지 이미지** — Robolectric 네이티브 그래픽스로 앱 코드를 그대로 실행해 캡처한다.
 * 산출물 `/workspace/downloads/balni_v0_87/`:
 *  - `preview_480x640_gantry.png` — 문형(갠트리) 3갈래 (헤더·패널·보조줄)
 *  - `preview_480x640_style_c_underpass.png` — C · 솔리드 실루엣 지하차도 진입
 *  - `preview_480x640_style_c_side_road.png` — C · 솔리드 실루엣 지하차도 옆길(지상) 동기
 *  - `preview_480x640_transit_stops.png` — 대중교통 우측 칸 슬라이딩 정류장 타임라인
 *  - `preview_480x380_landscape.png` — 480×380 가로형 문형 + 겹침 0px 확인
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudPreviewRenderV087Test {

    private val outDir = "/workspace/downloads/balni_v0_87"

    private fun baseState(now: Long): HudState {
        val lat = 37.5256
        val lng = 126.7224
        return HudState(
            latitude = lat, longitude = lng, bearing = 35f, speed = 13.9f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat + 0.0012, lng + 0.0009),
                Waypoint(lat + 0.0024, lng + 0.0016),
                Waypoint(lat + 0.0030, lng + 0.0035)
            ),
            instruction = "직진 — 서울 방면",
            distToNextStep = 80.0,
            etaMinutes = 12,
            maneuver = "straight",
            stateManeuver = "straight",
            rawManeuver = "straight",
            laneTurns = "L,S,R",
            lanePublic = true,
            headingUpMap = true,
            speedLimitKmh = 100,
            batteryLevel = 84, batteryUpdatedAtMs = now,
            phoneBatteryPct = 76, phoneBatteryUpdatedAtMs = now,
            roadClass = "highway", roadName = "경인고속도로",
            roadRef = "120",
            nextTurnManeuver = "right", nextTurnDistM = 120,
            eyeMode = 0
        )
    }

    private fun gantryBoard(): String {
        val board = SignBoardPolicy.build(
            maneuver = "straight",
            instruction = "직진 — 서울 방면",
            turnLanesRaw = "left|through|right",
            destinationLanesRaw = "부평IC|서울|인천",
            distM = 80.0, speedKmh = 60.0, branchContext = true
        )!!
        return SignBoardPolicy.encode(board)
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

    private fun assertTopBandClean(bmp: Bitmap, w: Int, h: Int) {
        // v0.98 (#4): 헷갈리는 구간 중앙 확장은 y≥50% 부터 — 상단 순검정 기준은 0~48%
        val bandTop = minOf(
            HudRenderPolicy.tripleBandTop(w.toFloat(), h.toFloat()).toInt(),
            (h * com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        )
        val topBat = HudRenderPolicy.topBatteryRect(w.toFloat(), h.toFloat())
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        var strayTop = 0
        for (y in 0 until bandTop) for (x in 0 until w) {
            val p = pixels[y * w + x]
            if (!(Color.green(p) > 60 && Color.green(p) > Color.red(p) + 20)) continue
            val inBat = x >= topBat[0].toInt() - 2 && x <= topBat[2].toInt() + 2 &&
                y >= topBat[1].toInt() - 2 && y <= topBat[3].toInt() + 20
            if (!inBat) strayTop++
        }
        assertTrue("${w}x$h 상단 빈 영역 길안내 픽셀 $strayTop (0 이어야 한다)", strayTop == 0)
    }

    @Test
    fun render480x640GantryOverheadSign() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(signBoard = gantryBoard())
        val bmp = render(480, 640, st, "HUD_V087_GANTRY_OUT", "preview_480x640_gantry.png")
        assertTrue(totalGreen(bmp) > 500)
        // 헤더·패널(3갈래)·보조줄 모두 픽셀이 있다
        assertTrue(greenPixels(bmp, HudRenderPolicy.tripleGantryHeaderRect(480f, 640f)) > 20)
        assertTrue(greenPixels(bmp, HudRenderPolicy.tripleGantryPanelRect(480f, 640f)) > 150)
        assertTopBandClean(bmp, 480, 640)
    }

    @Test
    fun render480x640StyleCSolidUnderpass() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            signBoard = "",
            instruction = "문학지하차도 진입",
            underpass = "enter",
            underpassName = "문학지하차도",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V087_STYLEC_OUT", "preview_480x640_style_c_underpass.png")
        assertTrue(totalGreen(bmp) > 500)
        // 지하차도 자리(tripleTunnelPortalRect) 안에 솔리드 채움 픽셀이 충분하다
        val portal = HudRenderPolicy.tripleTunnelPortalRect(480f, 640f)
        assertTrue("지하차도 솔리드 픽셀", greenPixels(bmp, portal) > 120)
        assertTopBandClean(bmp, 480, 640)
    }

    @Test
    fun render480x640StyleCSideRoadSync() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            signBoard = "",
            instruction = "우측 지상 옆길 — 문학지하차도",
            underpass = "side",
            underpassName = "문학지하차도",
            highwayGuideSide = "right",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V087_SIDE_OUT", "preview_480x640_style_c_side_road.png")
        assertTrue(totalGreen(bmp) > 500)
        // v0.93~v0.94: 지하차도 옆길은 TMAP식 `옆길` 도식(메인 기동 칸)으로 그린다 — 옛 포털 자리 대신 도식 칸 확인
        val row = HudRenderPolicy.tripleManeuverRect(480f, 640f)
        val icon = floatArrayOf(row[0], row[1], row[0] + 62f, row[3])
        assertTrue("옆길 도식 픽셀", greenPixels(bmp, icon) > 80)
        assertTopBandClean(bmp, 480, 640)
    }

    @Test
    fun render480x640TransitStopsTimeline() {
        val now = System.currentTimeMillis()
        val stops = listOf("시청앞(1호선)", "인천시청(인천1호선)", "예술회관(인천1호선)", "인천터미널", "문학경기장", "원인재")
        val st = baseState(now).copy(
            signBoard = "",
            travelMode = "transit",
            iconMode = "bus",
            transitVehicle = "bus",
            transitStops = TransitTimelinePolicy.encode(stops, 1, 5),
            transitStopInfo = "72번 버스 이동 중 · 현재 인천시청 · 하차할 원인재까지 4정거장 남음",
            instruction = "72번 버스 이동 중",
            maneuver = "straight",
            stateManeuver = "straight",
            rawManeuver = "straight",
            laneTurns = "", lanePublic = false,
            nextTurnManeuver = "", nextTurnDistM = -1
        )
        val bmp = render(480, 640, st, "HUD_V087_TRANSIT_OUT", "preview_480x640_transit_stops.png")
        assertTrue(totalGreen(bmp) > 400)
        assertTrue("타임라인 헤더 픽셀", greenPixels(bmp, HudRenderPolicy.tripleTransitHeaderRect(480f, 640f)) > 20)
        assertTrue("타임라인 행 픽셀", greenPixels(bmp, HudRenderPolicy.tripleTransitTimelineRect(480f, 640f)) > 60)
        assertTopBandClean(bmp, 480, 640)
    }

    @Test
    fun render480x380Landscape() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(signBoard = gantryBoard())
        val bmp = render(480, 380, st, "HUD_V087_LANDSCAPE_OUT", "preview_480x380_landscape.png")
        assertTrue(totalGreen(bmp) > 300)
        assertEquals(190f, HudRenderPolicy.tripleBandTop(480f, 380f), 0.01f)
        assertTrue("문형 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false, batteryBottom = false, gantry = true))
        assertTrue("타임라인 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false, batteryBottom = false, transitTimeline = true))
        assertTrue("문형 패널 픽셀", greenPixels(bmp, HudRenderPolicy.tripleGantryPanelRect(480f, 380f)) > 80)
        assertTopBandClean(bmp, 480, 380)
    }
}
