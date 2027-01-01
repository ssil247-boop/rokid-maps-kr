package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * v0.98 (versionCode 104) #4 `v0.98-CONFUSING-ROAD-MID-HUD-EXPAND-01` 실제 `HudView.onDraw` PNG 5장.
 * 산출물 `/workspace/downloads/balni_v0_98/`:
 *  1. `preview_01_tunnel_mid_expand_480x640.png`     — 정릉터널형 중앙 확장(터널 아치·녹색 카펫·이름/거리)
 *  2. `preview_02_ic_fork_mid_expand_480x640.png`    — 북여주IC 분기형 중앙 확장(흐린 본선+밝은 램프 곡선)
 *  3. `preview_03_underpass_side_mid_expand_480x640.png` — 지하차도 옆길형 중앙 확장(흐린 아치+옆길 화살표)
 *  4. `preview_04_exit_then_left_mid_expand_480x640.png` — 출구→좌회전(`07` 순서) 확장(우측 카드 출구→곧 좌회전)
 *  5. `preview_05_passed_return_480x640.png`         — 통과 복귀 기본 하단 3분할(중앙 확장 없음)
 * 상단 0~48% 픽셀 `#000000` 순검정 비율을 측정해 단언한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V098HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_98"

    private fun baseState(now: Long): HudState {
        val lat = 37.5313
        val lng = 126.7337
        return HudState(
            latitude = lat, longitude = lng, bearing = 90f, speed = 11.7f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat, lng + 0.0008),
                Waypoint(lat, lng + 0.0016)
            ),
            instruction = "직진 — 봉오대로",
            distToNextStep = 120.0,
            etaMinutes = 9,
            maneuver = "straight",
            stateManeuver = "straight",
            rawManeuver = "straight",
            laneTurns = "", lanePublic = false,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 86, batteryUpdatedAtMs = now,
            phoneBatteryPct = 78, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "봉오대로",
            nextTurnManeuver = "", nextTurnDistM = -1,
            eyeMode = 0,
            perspectiveLaneAuto = false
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
        val w = bmp.width; val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        return pixels.count { Color.green(it) > 24 && Color.green(it) > Color.red(it) + 12 }
    }

    private fun greenPixels(bmp: Bitmap, r: FloatArray, minG: Int = 40): Int {
        var n = 0
        val x0 = r[0].toInt().coerceIn(0, bmp.width - 1)
        val y0 = r[1].toInt().coerceIn(0, bmp.height - 1)
        val x1 = r[2].toInt().coerceIn(x0, bmp.width - 1)
        val y1 = r[3].toInt().coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) for (x in x0..x1) {
            if (Color.green(bmp.getPixel(x, y)) >= minG) n++
        }
        return n
    }

    /** 상단 0~48% 픽셀 순검정 비율 측정(배터리 영역 제외) — 확장 중에도 100% 여야 한다. */
    private fun topBlackRatio(bmp: Bitmap, state: HudState): Double {
        val limit = (bmp.height * ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        val bx0 = if (state.batteryBottom) (HudRenderPolicy.tripleBatteryRect(bmp.width.toFloat(), bmp.height.toFloat())[0] - 1f).toInt().coerceAtLeast(0)
        else bmp.width - 130
        val bx1 = bmp.width - 1
        val by0 = 0
        val by1 = if (state.batteryBottom) (HudRenderPolicy.tripleBatteryRect(bmp.width.toFloat(), bmp.height.toFloat())[3] + 1f).toInt().coerceAtMost(bmp.height - 1)
        else 58
        var total = 0; var lit = 0
        for (y in 0 until limit) for (x in 0 until bmp.width) {
            if (x in bx0..bx1 && y in by0..by1) continue
            total++
            if ((bmp.getPixel(x, y) and 0x00FFFFFF) != 0) lit++
        }
        return ((total - lit).toDouble() / total.coerceAtLeast(1).toDouble())
    }

    private fun assertExpanded(bmp: Bitmap, st: HudState) {
        val ratio = topBlackRatio(bmp, st)
        assertEquals("상단 0~48% 순검정 비율", 1.0, ratio, 0.0001)
        assertTrue("확장 레이어 겹침 0px", HudRenderPolicy.confusingExpandHasNoOverlap(480f, 640f))
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        assertTrue("확장 레이어 위쪽 y≥50%", mid[1] >= 640f * 0.50f)
        // 확장 레이어 안에 실제 녹색 도식 픽셀이 그려졌다
        assertTrue("확장 레이어 픽셀 ${greenPixels(bmp, mid, 100)}", greenPixels(bmp, mid, 100) > 600)
        // 하단 3분할 띠와 겹치지 않는다
        val bandTop = HudRenderPolicy.tripleBandTop(480f, 640f)
        assertTrue(mid[3] <= bandTop + 0.01f)
        assertTrue("3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
    }

    @Test
    fun render01TunnelMidExpand() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "정릉터널 진입", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            structureKind = "tunnel", structureName = "정릉터널", roadName = "내부순환로",
            distToNextStep = 300.0, speed = 11.7f, roadClass = "highway"
        )
        val bmp = render(480, 640, st, "HUD_V098_TUNNEL_OUT", "preview_01_tunnel_mid_expand_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertExpanded(bmp, st)
    }

    @Test
    fun render02IcForkMidExpand() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "북여주IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "북여주IC 출구 · 가남 방향", highwayGuideKind = "exit", highwayGuideSide = "right",
            roadClass = "highway", roadName = "중부내륙고속도로", locationLabel = "중부내륙고속도로",
            distToNextStep = 480.0, speed = 11.7f, tollDistM = 487
        )
        val bmp = render(480, 640, st, "HUD_V098_IC_OUT", "preview_02_ic_fork_mid_expand_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertExpanded(bmp, st)
    }

    @Test
    fun render03UnderpassSideMidExpand() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우측 옆길 — 계양지하차도", maneuver = "slight_right", stateManeuver = "slight_right", rawManeuver = "slight_right",
            underpass = "side", underpassName = "계양지하차도", roadName = "계양대로",
            distToNextStep = 180.0, speed = 10.5f
        )
        val bmp = render(480, 640, st, "HUD_V098_UNDER_OUT", "preview_03_underpass_side_mid_expand_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertExpanded(bmp, st)
    }

    @Test
    fun render04ExitThenLeftMidExpand() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "부평IC 출구", highwayGuideKind = "exit", highwayGuideSide = "right",
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = true,
            nextTurnInstruction = "좌회전 — 계산국민체육센터",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 280.0, speed = 22.2f
        )
        // 07 순서: 출구(우측) → 곧 좌회전 = exit_chain 확장 종류
        val ex = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            instruction = "부평IC 출구 우회전", maneuver = "ramp",
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnInstruction = "좌회전 — 계산국민체육센터",
            distToNextStep = 280.0, speedKmh = 22.2 * 3.6
        )
        assertTrue("exit_chain 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_EXIT_CHAIN)
        val bmp = render(480, 640, st, "HUD_V098_CHAIN_OUT", "preview_04_exit_then_left_mid_expand_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertExpanded(bmp, st)
    }

    @Test
    fun render05PassedReturnDefault() {
        val now = System.currentTimeMillis()
        // 구간 통과 뒤(평상시) — 헷갈리는 필드가 모두 사라져 하단 3분할만. 중앙 확장 자리는 순검정.
        val st = baseState(now).copy(
            instruction = "직진 — 봉오대로", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            structureKind = "", structureName = "", underpass = "", underpassName = "",
            highwayGuide = "", highwayGuideKind = "", highwayGuideSide = "",
            distToNextStep = 120.0, speed = 11.7f, turnCleared = true,
            laneTurns = "L,S,S", lanePublic = true
        )
        val bmp = render(480, 640, st, "HUD_V098_PASSED_OUT", "preview_05_passed_return_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        // 복귀 후: 상단은 하단 띠 위까지 100% 순검정, 중앙 확장 자리에도 그려진 것이 없다
        val ratio = topBlackRatio(bmp, st)
        assertEquals("상단 0~48% 순검정", 1.0, ratio, 0.0001)
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        assertEquals("복귀 후 중앙 확장 자리 비움", 0, greenPixels(bmp, mid, 60))
        assertTrue("480×640 3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
        // 확장 비활성(평상시) 확인
        assertTrue(
            ConfusingRoadExpandPolicy.resolve(
                structureKind = "", underpass = "", highwayGuideKind = "", instruction = "직진 — 봉오대로",
                distToNextStep = 120.0, speedKmh = 42.0
            ) == null
        )
        assertFalse(HudRenderPolicy.confusingExpandHasNoOverlap(480f, 380f))
    }
}
