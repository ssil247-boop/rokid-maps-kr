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
 * v0.83: **실제 HudView.onDraw 로 그린 정지 이미지**(480×640 3분할 HUD) — AI 그림이 아니라
 * 앱 코드(HudView)를 Robolectric 네이티브 그래픽스로 그대로 실행해 Bitmap 으로 캡처한다.
 * 출력: `/workspace/downloads/balni-navi-v083-hud-preview.png` (환경변수 `HUD_PREVIEW_OUT` 로 변경 가능).
 *
 * 화면에는 v0.83 신규 배치가 그대로 보인다 — 하단 3분할 우측 화면 상단 폰·안경 배터리,
 * 지도 위 지하철역·관공서·랜드마크 작은 아이콘, Heading-Up 회전, 회전 안내문+방면 병기.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudPreviewRenderV083Test {

    @Test
    fun render480x640TripleHud() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = HudView(ctx)
        val now = System.currentTimeMillis()
        val lat = 37.5228
        val lng = 126.6784
        view.state = HudState(
            latitude = lat, longitude = lng, bearing = 35f, speed = 13.9f, accuracy = 4f,
            // 앞쪽(진행 방향)으로 이어지는 경로 — Heading-Up 회전 확인용
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat + 0.0012, lng + 0.0009),
                Waypoint(lat + 0.0024, lng + 0.0016),
                Waypoint(lat + 0.0030, lng + 0.0035)
            ),
            instruction = "좌회전 — 봉오대로",
            distToNextStep = 180.0,
            etaMinutes = 12,
            stateManeuver = "turn_left",
            laneTurns = "L,L,S,S",
            lanePublic = true,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 84, batteryUpdatedAtMs = now,
            phoneBatteryPct = 76, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "봉오대로",
            nextTurnManeuver = "right", nextTurnDistM = 120,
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

        // 그린 픽셀 확인 — 검정 배경 위에 초록 HUD 가 실제로 그려졌는지
        val pixels = IntArray(480 * 640)
        bmp.getPixels(pixels, 0, 480, 0, 0, 480, 640)
        val greenish = pixels.count { Color.green(it) > 60 && Color.green(it) > Color.red(it) + 20 }
        assertTrue("그린 초록 픽셀 $greenish", greenish > 500)

        val outPath = System.getenv("HUD_PREVIEW_OUT") ?: "/workspace/downloads/balni-navi-v083-hud-preview.png"
        val out = File(outPath)
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("미리보기 파일", out.exists() && out.length() > 1000)
    }
}
