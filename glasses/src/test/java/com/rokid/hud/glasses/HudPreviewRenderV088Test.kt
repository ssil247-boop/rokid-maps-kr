package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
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
 * v0.88: **실제 HudView.onDraw 정지 이미지** — Robolectric 네이티브 그래픽스로 앱 코드를 그대로 실행해 캡처한다.
 * 산출물 `/workspace/downloads/balni_v0_88/`:
 *  - `preview_480x640_overpass_compare.png` — 고가 비교 도식 C · 솔리드 실루엣
 *  - `preview_480x640_underpass_compare.png` — 지하차도 비교 도식 C · 솔리드 실루엣
 *  - `preview_480x640_fromroute_transit_stops.png` — `fromRoute` 모의주행 `transitStops` 타임라인
 *  - `preview_480x380_landscape_compare.png` — 480×380 가로형 비교 도식
 *  - `preview_480x640_oncreate_idle.png` — onCreate 직후 초기 대기 화면
 *  - `preview_480x640_startup_notice.png` — 초기화 오류 시 짧은 녹색 상태 문구
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudPreviewRenderV088Test {

    private val outDir = "/workspace/downloads/balni_v0_88"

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
            nextTurnManeuver = "", nextTurnDistM = -1,
            eyeMode = 0
        )
    }

    private fun render(w: Int, h: Int, state: HudState, envKey: String, defaultName: String, notice: String = ""): Bitmap {
        val ctx = RuntimeEnvironment.getApplication()
        val view = HudView(ctx)
        view.state = state
        view.textAlpha = 1f
        if (notice.isNotEmpty()) view.startupNotice = notice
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

    private fun blackPixels(bmp: Bitmap, r: FloatArray): Int {
        val w = bmp.width
        val h = bmp.height
        val l = r[0].toInt().coerceAtLeast(0)
        val t = r[1].toInt().coerceAtLeast(0)
        val rr = r[2].toInt().coerceAtMost(w - 1)
        val b = r[3].toInt().coerceAtMost(h - 1)
        var n = 0
        for (y in t..b) for (x in l..rr) {
            val p = bmp.getPixel(x, y)
            if (Color.red(p) < 30 && Color.green(p) < 30 && Color.blue(p) < 30) n++
        }
        return n
    }

    @Test
    fun render480x640OverpassCompareSolidC() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            signBoard = "",
            instruction = "고가도로 진입 — 부평 방면",
            maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            structureKind = "overpass", structureName = "부평고가교",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V088_OVERPASS_OUT", "preview_480x640_overpass_compare.png")
        assertTrue(totalGreen(bmp) > 500)
        val rect = HudRenderPolicy.tripleJunctionCompareRect(480f, 640f)
        assertTrue("고가 비교 솔리드 픽셀 ${greenPixels(bmp, rect)}", greenPixels(bmp, rect) > 150)
        // 순수 #000000 바탕 위 고대비 녹색 면 — 검정 컷아웃 화살표가 파여 있다
        assertTrue("고가 비교 컷아웃 ${blackPixels(bmp, rect)}", blackPixels(bmp, rect) > 300)
        assertEquals("OVERPASS_SPLIT", HudRenderPolicy.tripleJunctionCompareKind("", "overpass", "straight", "고가도로 진입 — 부평 방면"))
    }

    @Test
    fun render480x640UnderpassCompareSolidC() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            signBoard = "",
            instruction = "우측 지상 옆길 — 문학지하차도",
            underpass = "side", underpassName = "문학지하차도",
            highwayGuideSide = "right",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V088_UNDERPASS_OUT", "preview_480x640_underpass_compare.png")
        assertTrue(totalGreen(bmp) > 500)
        // v0.93~v0.94: 지하차도 옆길은 TMAP식 `옆길` 도식(메인 기동 칸)으로 그린다
        val row = HudRenderPolicy.tripleManeuverRect(480f, 640f)
        val icon = floatArrayOf(row[0], row[1], row[0] + 62f, row[3])
        assertTrue("지하차도 옆길 도식 픽셀 ${greenPixels(bmp, icon)}", greenPixels(bmp, icon) > 120)
        assertEquals("UNDERPASS_SPLIT", HudRenderPolicy.tripleJunctionCompareKind("side", "", "straight", "우측 지상 옆길 — 문학지하차도"))
    }

    @Test
    fun render480x640FromRouteTransitStops() {
        val now = System.currentTimeMillis()
        // v0.88 (DEMO-REALROUTE-TRANSIT-STOPS-01): 실제 경로 기반 모의주행(fromRoute)이 보내는 transitStops 와 같은 형식
        val stops = listOf("시청앞", "남동구청", "만수동", "인천대공원입구", "송내역", "구월사거리")
        val encoded = TransitTimelinePolicy.encode(stops, 3, 5)
        assertEquals("3|5|시청앞;남동구청;만수동;인천대공원입구;송내역;구월사거리", encoded)
        val st = baseState(now).copy(
            signBoard = "",
            travelMode = "transit",
            iconMode = "bus",
            transitVehicle = "bus",
            transitStops = encoded,
            transitStopInfo = "72번 버스 이동 중 · 현재 인천대공원입구 · 하차할 구월사거리까지 2정거장 남음",
            instruction = "72번 버스 이동 중",
            maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 640, st, "HUD_V088_FROMROUTE_OUT", "preview_480x640_fromroute_transit_stops.png")
        assertTrue(totalGreen(bmp) > 400)
        assertTrue("타임라인 헤더 픽셀", greenPixels(bmp, HudRenderPolicy.tripleTransitHeaderRect(480f, 640f)) > 20)
        assertTrue("타임라인 행 픽셀", greenPixels(bmp, HudRenderPolicy.tripleTransitTimelineRect(480f, 640f)) > 60)
    }

    @Test
    fun render480x380LandscapeCompare() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            signBoard = "",
            instruction = "고가도로 진입 — 부평 방면",
            maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            structureKind = "overpass", structureName = "부평고가교",
            laneTurns = "", lanePublic = false
        )
        val bmp = render(480, 380, st, "HUD_V088_LANDSCAPE_OUT", "preview_480x380_landscape_compare.png")
        assertTrue(totalGreen(bmp) > 300)
        val rect = HudRenderPolicy.tripleJunctionCompareRect(480f, 380f)
        assertTrue("가로형 고가 비교 픽셀 ${greenPixels(bmp, rect)}", greenPixels(bmp, rect) > 120)
        assertTrue("비교 도식 화면 안", HudRenderPolicy.tripleJunctionCompareNoOverlap(480f, 380f))
        assertTrue("480×380 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false, batteryBottom = false))
    }

    @Test
    fun render480x640OnCreateIdle() {
        // onCreate 직후 초기 대기 화면 — 아직 폰 상태가 없는 기본 HudState
        val bmp = render(480, 640, HudState(), "HUD_V088_IDLE_OUT", "preview_480x640_oncreate_idle.png")
        assertTrue("대기 화면 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 200)
    }

    @Test
    fun render480x640StartupNotice() {
        val bmp = render(
            480, 640, HudState(), "HUD_V088_NOTICE_OUT", "preview_480x640_startup_notice.png",
            notice = "초기화 오류 — 앱을 다시 열어 주세요"
        )
        val h = 640
        val band = floatArrayOf(0f, h * 0.5f - 18f, 480f, h * 0.5f + 18f)
        assertTrue("상태 문구 녹색 픽셀 ${greenPixels(bmp, band)}", greenPixels(bmp, band) > 100)
    }
}
