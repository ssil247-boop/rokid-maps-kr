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
 * v0.85: **실제 HudView.onDraw 로 그린 정지 이미지**(480×640 3분할 HUD) — 부평IC 출구 안내 장면.
 * AI 그림이 아니라 앱 코드(HudView)를 Robolectric 네이티브 그래픽스로 그대로 실행해 Bitmap 으로 캡처한다.
 * 출력: `/workspace/downloads/balni-navi-v085-hud-preview.png` (환경변수 `HUD_PREVIEW_OUT` 로 변경 가능).
 *
 * 화면에는 v0.85 신규 배치가 그대로 보인다 — 하단 3분할 우측(안내 칸) 맨 아래 **도로표지판 스타일 상자**
 * (속이 빈 얇은 테두리 + 우회전 화살표 + 거리 `80m` + 짧은 방면명 `부평IC 출구`), 우측 상단 배터리 원복,
 * 지도 위 지하철역·관공서·랜드마크 아이콘, Heading-Up 회전.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudPreviewRenderV085Test {

    @Test
    fun render480x640BupyeongIcExitTripleHud() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = HudView(ctx)
        val now = System.currentTimeMillis()
        // 부평IC 부근 (경인고속도로 출구 램프)
        val lat = 37.5256
        val lng = 126.7224
        view.state = HudState(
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
            nextTurnManeuver = "left", nextTurnDistM = 120,
            landmarks = listOf(
                LandmarkItem(lat + 0.0009, lng + 0.0006, "가정역", "station"),
                LandmarkItem(lat + 0.0011, lng - 0.0008, "서부경찰서", "police"),
                LandmarkItem(lat + 0.0016, lng + 0.0018, "인천타워", "famous")
            ),
            eyeMode = 0
        )
        view.textAlpha = 1f
        view.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 480, 640)

        val bmp = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        view.draw(canvas)

        val pixels = IntArray(480 * 640)
        bmp.getPixels(pixels, 0, 480, 0, 0, 480, 640)
        fun greenish(p: Int) = Color.green(p) > 60 && Color.green(p) > Color.red(p) + 20
        val greenTotal = pixels.count { greenish(it) }
        assertTrue("그린 초록 픽셀 $greenTotal", greenTotal > 500)

        // 도로표지판 상자 — 속이 빈 얇은 테두리(내부를 채우지 않는다)
        val r = HudRenderPolicy.tripleRoadRect(480f, 640f, false)
        val l = r[0].toInt() + 3
        val t = r[1].toInt() + 3
        val rr = r[2].toInt() - 3
        val b = r[3].toInt() - 3
        var innerGreen = 0
        var innerAll = 0
        for (y in t..b) for (x in l..rr) {
            if (x < 0 || y < 0 || x >= 480 || y >= 640) continue
            innerAll++
            if (greenish(pixels[y * 480 + x])) innerGreen++
        }
        val innerRatio = innerGreen.toFloat() / innerAll.coerceAtLeast(1)
        assertTrue("상자 내부가 채워지지 않고 글자·화살표만 있다(ratio=$innerRatio)", innerRatio < 0.45f)
        assertTrue("상자 안에 글자·화살표 픽셀은 있다(inner=$innerGreen)", innerGreen > 30)
        // 테두리 선(상자 둘레)에 초록 픽셀이 있다
        var borderGreen = 0
        val bx0 = r[0].toInt()
        val by0 = r[1].toInt()
        val bx1 = r[2].toInt()
        val by1 = r[3].toInt()
        for (x in bx0..bx1) {
            for (y in by0..by1) {
                val onEdge = (x <= bx0 + 2 || x >= bx1 - 2 || y <= by0 + 2 || y >= by1 - 2)
                if (onEdge && x in 0 until 480 && y in 0 until 640 && greenish(pixels[y * 480 + x])) borderGreen++
            }
        }
        assertTrue("빈 테두리 선 픽셀 $borderGreen", borderGreen > 40)

        val outPath = System.getenv("HUD_PREVIEW_OUT") ?: "/workspace/downloads/balni-navi-v085-hud-preview.png"
        val out = File(outPath)
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("미리보기 파일", out.exists() && out.length() > 1000)
    }
}
