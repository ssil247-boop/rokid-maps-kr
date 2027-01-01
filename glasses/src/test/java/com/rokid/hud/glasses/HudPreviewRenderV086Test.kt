package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.protocol.LandmarkItem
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
 * v0.86 (ROKID-GEN1-GEN2-AUTO-LAYOUT-01): **실제 HudView.onDraw 정지 이미지 2장** —
 *  - 480×640 (로키드 1 세로형): `/workspace/downloads/balni-navi-v086-hud-480x640.png`
 *  - 480×380 (로키드 2 가로형): `/workspace/downloads/balni-navi-v086-hud-480x380.png`
 * 앱 코드(HudView)를 Robolectric 네이티브 그래픽스로 그대로 실행해 Bitmap 으로 캡처한다(AI 그림 아님).
 * 노선번호 방패(OSM ref `120`)·도로표지판 상자·하단 3분할 자동 레이아웃을 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudPreviewRenderV086Test {

    private fun stateFor(now: Long): HudState {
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
            instruction = "우회전 — 부평IC 출구 방면",
            distToNextStep = 80.0,
            etaMinutes = 12,
            maneuver = "right",
            stateManeuver = "right",
            rawManeuver = "right",
            laneTurns = "R,R,S,S",
            lanePublic = true,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 84, batteryUpdatedAtMs = now,
            phoneBatteryPct = 76, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "경인고속도로",
            roadRef = "120", // v0.86: 노선번호 방패(OSM ref)
            nextTurnManeuver = "left", nextTurnDistM = 120,
            landmarks = listOf(
                LandmarkItem(lat + 0.0009, lng + 0.0006, "가정역", "station"),
                LandmarkItem(lat + 0.0011, lng - 0.0008, "서부경찰서", "police"),
                LandmarkItem(lat + 0.0016, lng + 0.0018, "인천타워", "famous")
            ),
            eyeMode = 0,
            // v0.96 (#2): 회전 임박이면 자동으로 compact 회전 차선 모드(원근 영역)가 켜진다 —
            //   이 테스트는 `항상 3분할` 설정에서의 v0.86 3분할 표지판·노선번호 방패 레이아웃을 검증한다.
            perspectiveLaneAuto = false
        )
    }

    private fun render(w: Int, h: Int, envKey: String, defaultPath: String): Bitmap {
        val ctx = RuntimeEnvironment.getApplication()
        val view = HudView(ctx)
        view.state = stateFor(System.currentTimeMillis())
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
        val outPath = System.getenv(envKey) ?: defaultPath
        val out = File(outPath)
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("미리보기 파일 $outPath", out.exists() && out.length() > 1000)
        return bmp
    }

    private fun checkLayout(bmp: Bitmap, w: Int, h: Int) {
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        fun greenish(p: Int) = Color.green(p) > 60 && Color.green(p) > Color.red(p) + 20
        val greenTotal = pixels.count { greenish(it) }
        assertTrue("${w}x$h 그린 초록 픽셀 $greenTotal", greenTotal > 500)

        // 도로표지판 상자 — 속이 빈 얇은 테두리(내부를 채우지 않는다) + 방향 화살표·거리·방면명
        val r = HudRenderPolicy.tripleRoadRect(w.toFloat(), h.toFloat(), false)
        val l = r[0].toInt() + 3
        val t = r[1].toInt() + 3
        val rr = r[2].toInt() - 3
        val b = r[3].toInt() - 3
        var innerGreen = 0
        var innerAll = 0
        for (y in t..b) for (x in l..rr) {
            if (x < 0 || y < 0 || x >= w || y >= h) continue
            innerAll++
            if (greenish(pixels[y * w + x])) innerGreen++
        }
        val innerRatio = innerGreen.toFloat() / innerAll.coerceAtLeast(1)
        assertTrue("${w}x$h 상자 내부가 채워지지 않고 글자·화살표·방패만 있다(ratio=$innerRatio)", innerRatio < 0.50f)
        assertTrue("${w}x$h 상자 안 픽셀($innerGreen)", innerGreen > 25)

        // 노선번호 방패(오른쪽 끝) — 방패 자리에 초록 픽셀이 있다
        val boxH = r[3] - r[1]
        val shieldSize = (boxH - 5f).coerceIn(11f, 18f)
        val sx = (r[2] - 3f - shieldSize / 2f).toInt()
        val sy = ((r[1] + r[3]) / 2f).toInt()
        var shieldGreen = 0
        val half = (shieldSize / 2f).toInt() + 2
        for (y in (sy - half)..(sy + half)) for (x in (sx - half)..(sx + half)) {
            if (x in 0 until w && y in 0 until h && greenish(pixels[y * w + x])) shieldGreen++
        }
        assertTrue("${w}x$h 노선번호 방패 픽셀($shieldGreen)", shieldGreen > 8)

        // 하단 3분할 띠 위(상단 빈 영역)에는 상단 우측 배터리만 있고 길안내 요소는 없다
        val bandTop = HudRenderPolicy.tripleBandTop(w.toFloat(), h.toFloat()).toInt()
        val topBat = HudRenderPolicy.topBatteryRect(w.toFloat(), h.toFloat())
        var strayTop = 0
        for (y in 0 until bandTop) for (x in 0 until w) {
            if (!greenish(pixels[y * w + x])) continue
            // 상단 우측 배터리는 2줄(안경 % / 폰 %) 이고 아래로 조금 더 내려온다
            val inBat = x >= topBat[0].toInt() - 2 && x <= topBat[2].toInt() + 2 &&
                y >= topBat[1].toInt() - 2 && y <= topBat[3].toInt() + 20
            if (!inBat) strayTop++
        }
        assertTrue("${w}x$h 상단 빈 영역에 길안내 픽셀 $strayTop (0 이어야 한다)", strayTop == 0)

        // 맨 아래 상태줄(16px) 에 상태 표시 픽셀이 있다
        var statusGreen = 0
        for (y in (h - 16) until h) for (x in 0 until w) if (greenish(pixels[y * w + x])) statusGreen++
        assertTrue("${w}x$h 상태줄 픽셀($statusGreen)", statusGreen > 20)
    }

    @Test
    fun render480x640Rokid1TripleHud() {
        val bmp = render(480, 640, "HUD_PREVIEW_480X640_OUT", "/workspace/downloads/balni-navi-v086-hud-480x640.png")
        checkLayout(bmp, 480, 640)
        // 로키드 1 은 세로형 2/3 띠 그대로
        assertEquals(640f * 2f / 3f, HudRenderPolicy.tripleBandTop(480f, 640f), 0.01f)
    }

    @Test
    fun render480x380Rokid2LandscapeTripleHud() {
        val bmp = render(480, 380, "HUD_PREVIEW_480X380_OUT", "/workspace/downloads/balni-navi-v086-hud-480x380.png")
        checkLayout(bmp, 480, 380)
        // 로키드 2 가로형 — 띠 0.50(190~364), 배율 0.882 로 자동 인식
        assertEquals(190f, HudRenderPolicy.tripleBandTop(480f, 380f), 0.01f)
        assertEquals(0.882f, HudRenderPolicy.tripleCenterScale(480f, 380f), 0.01f)
        assertTrue(HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false))
    }
}
