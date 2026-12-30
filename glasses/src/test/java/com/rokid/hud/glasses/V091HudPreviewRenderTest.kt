package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.protocol.Waypoint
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
 * v0.91 (versionCode 97) 실제 `HudView.onDraw` 정지 이미지 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_91/`:
 *  - `preview_480x640_lane_sr_override.png` — 계양경찰서 4차선 우회전·직진 겸용(SR) 보정
 *  - `preview_480x640_sign_wrap_fit.png` — `문학지하차도 방향` → `방향` 접미 제거 1줄 자동 맞춤
 *  - `preview_480x640_highway_entry.png` — `경인고속도로 진입 · 일산·판교 방향` 고속 진입
 *  - `preview_480x640_transit_arrival.png` — `1호선 인천 방향 · 2분 후 (12:54)` 실시간 도착
 *  - `preview_480x380_landscape.png` — 480×380 가로형 겹침 0px
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V091HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_91"

    private fun baseState(now: Long): HudState {
        val lat = 37.5381
        val lng = 126.7348
        return HudState(
            latitude = lat, longitude = lng, bearing = 270f, speed = 5.5f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat + 0.0008, lng - 0.0006),
                Waypoint(lat + 0.0016, lng - 0.0012),
                Waypoint(lat + 0.0022, lng - 0.0024)
            ),
            instruction = "좌회전 — 계양경찰서 방향",
            distToNextStep = 80.0,
            etaMinutes = 9,
            maneuver = "left",
            stateManeuver = "left",
            rawManeuver = "left",
            laneTurns = "-,-,-,SR",
            lanePublic = true,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 86, batteryUpdatedAtMs = now,
            phoneBatteryPct = 78, phoneBatteryUpdatedAtMs = now,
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

    private fun totalGreen(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        return pixels.count { Color.green(it) > 24 && Color.green(it) > Color.red(it) + 12 }
    }

    @Test
    fun render480x640LaneSrOverride() {
        val now = System.currentTimeMillis()
        // 계양경찰서 좌회전 후 교차로 4차선을 우회전·직진 겸용(SR)으로 보정 — 직진 안내에서 4차선 강조
        val st = baseState(now).copy(
            instruction = "직진 — 계양대로 방향",
            maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            laneTurns = "-,-,-,SR", lanePublic = true,
            speed = 13.9f, distToNextStep = 79.0
        )
        val bmp = render(480, 640, st, "HUD_V091_LANE_OUT", "preview_480x640_lane_sr_override.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 500)
        assertTrue("480×640 겹침 0px(차선 4칸)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 4, false, batteryBottom = true))
    }

    @Test
    fun render480x640SignWrapFit() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "좌회전 — 문학지하차도 방향",
            roadName = "문학지하차도 방향",
            distToNextStep = 120.0,
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V091_SIGN_OUT", "preview_480x640_sign_wrap_fit.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×640 겹침 0px(표지판)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
    }

    @Test
    fun render480x640HighwayEntry() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "경인고속도로 진입",
            maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayEntry = "enter",
            highwayGuide = "경인고속도로 진입 · 일산·판교 방향",
            highwayGuideKind = "enter",
            laneTurns = "", lanePublic = false,
            roadClass = "highway", roadName = "경인고속도로",
            distToNextStep = 150.0
        )
        val bmp = render(480, 640, st, "HUD_V091_HWY_OUT", "preview_480x640_highway_entry.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×640 겹침 0px(고속 진입)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
    }

    @Test
    fun render480x640TransitArrival() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평역 승차 — 1호선",
            maneuver = "depart", stateManeuver = "depart", rawManeuver = "depart",
            travelMode = "transit", iconMode = "subway",
            transitArrivalText = "1호선 인천 방향 · 2분 후 (12:54)",
            laneTurns = "", lanePublic = false,
            speed = 0f
        )
        val bmp = render(480, 640, st, "HUD_V091_TRANSIT_OUT", "preview_480x640_transit_arrival.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×640 겹침 0px(대중교통)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
    }

    @Test
    fun render480x380Landscape() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "좌회전 — 문학지하차도 방향",
            roadName = "문학지하차도 방향"
        )
        val bmp = render(480, 380, st, "HUD_V091_LAND_OUT", "preview_480x380_landscape.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×380 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false, batteryBottom = true))
    }
}
