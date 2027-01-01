package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.protocol.LandmarkItem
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
 * v0.90 (versionCode 96) 실제 `HudView.onDraw` 정지 이미지 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_90/`:
 *  - `preview_480x640_underpass_side_clarity.png` — 지하차도 진입 + 흐린 옆길 화살표(진입 vs 옆길 구분)
 *  - `preview_480x640_landmark_short_label.png` — 랜드마크 약칭 라벨(학교·경찰)
 *  - `preview_480x640_brightness_hierarchy.png` — 3층 밝기 위계 + 회전 임박(≤80m) 경로 굵기 강조
 *  - `preview_480x380_landscape.png` — 480×380 가로형 겹침 0px
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V090HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_90"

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
            distToNextStep = 120.0,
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
            if (Color.green(p) > 24 && Color.green(p) > Color.red(p) + 12) n++
        }
        return n
    }

    private fun totalGreen(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        return pixels.count { Color.green(it) > 24 && Color.green(it) > Color.red(it) + 12 }
    }

    @Test
    fun render480x640UnderpassSideClarity() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            signBoard = "",
            instruction = "직진 — 문학지하차도 진입",
            maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "enter",
            underpassName = "문학지하차도",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V090_UNDERPASS_OUT", "preview_480x640_underpass_side_clarity.png")
        // v0.94 (#2 UNDERPASS-POV-PERSPECTIVE-01): 지하차도 진입은 우측 칸 전용 POV 도식 —
        //   터널 아치 + 굵은 ↑, 오른쪽 지상 옆길은 화살표·라벨·점선 없이 평행 외곽선 2줄만.
        val diag = HudRenderPolicy.povDiagramRect(480f, 640f, false, false)
        assertTrue("지하차도 POV 도식 픽셀 ${greenPixels(bmp, diag)}", greenPixels(bmp, diag) > 300)
        val s = minOf((diag[2] - diag[0]) / 172f, (diag[3] - diag[1]) / 89f)
        val ox = diag[0] + ((diag[2] - diag[0]) - 172f * s) / 2f
        val sideZone = floatArrayOf(ox + 141f * s, diag[1], diag[2], diag[3])
        assertTrue("옆길 평행 외곽선 픽셀 ${greenPixels(bmp, sideZone)}", greenPixels(bmp, sideZone) > 20)
        var bright = 0
        for (y in sideZone[1].toInt()..sideZone[3].toInt()) for (x in sideZone[0].toInt()..sideZone[2].toInt()) {
            if (Color.green(bmp.getPixel(x, y)) >= 233) bright++
        }
        assertTrue("옆길 구역에 밝은 화살표 없음(밝은 픽셀 $bright)", bright == 0)
        assertTrue("480×640 POV 겹침 0px", HudRenderPolicy.povHasNoOverlap(480f, 640f, com.rokid.hud.shared.guide.RightPovPolicy.KIND_UNDERPASS, false, false))
    }

    @Test
    fun render480x640LandmarkShortLabel() {
        val now = System.currentTimeMillis()
        val lat = 37.5256
        val lng = 126.7224
        // 도보 미니맵(반경 140m) — 학교·경찰(약칭 라벨 대상) + 지하철(그림만)
        val st = baseState(now).copy(
            signBoard = "",
            travelMode = "walking", iconMode = "walking",
            instruction = "직진 — 장제로", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            laneTurns = "", lanePublic = false,
            speed = 1.3f,
            waypoints = listOf(Waypoint(lat, lng), Waypoint(lat + 0.0006, lng + 0.0002)),
            landmarks = listOf(
                LandmarkItem(lat + 0.00004, lng - 0.00010, "삼산초등학교", "school"),
                LandmarkItem(lat + 0.00006, lng + 0.00011, "부평경찰서", "police"),
                LandmarkItem(lat - 0.00005, lng + 0.00007, "부평역", "station")
            )
        )
        val bmp = render(480, 640, st, "HUD_V090_LANDMARK_OUT", "preview_480x640_landmark_short_label.png")
        val map = HudRenderPolicy.tripleMapRect(480f, 640f, false)
        assertTrue("미니맵 랜드마크 픽셀 ${greenPixels(bmp, map)}", greenPixels(bmp, map) > 200)
        assertTrue(totalGreen(bmp) > 400)
        assertTrue("480×640 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
    }

    @Test
    fun render480x640BrightnessHierarchy() {
        val now = System.currentTimeMillis()
        // 회전 임박(≤80m) — 경로 리본 굵기 강조
        val st = baseState(now).copy(signBoard = "", distToNextStep = 55.0)
        assertTrue(HudRenderPolicy.tripleTurnImminentBold(st.distToNextStep))
        val bmp = render(480, 640, st, "HUD_V090_BRIGHT_OUT", "preview_480x640_brightness_hierarchy.png")
        val map = HudRenderPolicy.tripleMapRect(480f, 640f, false)
        assertTrue("경로 리본 픽셀 ${greenPixels(bmp, map)}", greenPixels(bmp, map) > 250)
        // 최고 밝기 #00FF66 계열 픽셀이 경로·자차에 존재(배경 도로 #00AA44 와 구분)
        val w = bmp.width; val h = bmp.height
        var bright = 0
        for (y in map[1].toInt()..map[3].toInt()) for (x in map[0].toInt()..map[2].toInt()) {
            val p = bmp.getPixel(x, y)
            if (Color.green(p) >= 240 && Color.blue(p) in 80..120) bright++
        }
        assertTrue("밝은 #00FF66 픽셀 $bright", bright > 80)
        assertTrue("480×640 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 4, false, batteryBottom = true))
    }

    @Test
    fun render480x380Landscape() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(signBoard = "")
        val bmp = render(480, 380, st, "HUD_V090_LANDSCAPE_OUT", "preview_480x380_landscape.png")
        assertTrue(totalGreen(bmp) > 300)
        assertTrue("480×380 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false, batteryBottom = false))
    }
}
