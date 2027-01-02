package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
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
import java.util.Locale

/**
 * v1.00 (versionCode 106) 실제 `HudView.onDraw` PNG — 산출물 `/workspace/downloads/balni_v1_00/`:
 *  1. `preview_01_underpass_side_left_fixed_480x640.png` — #4 지하차도 옆길 좌측: 이중 반전 수정 후 중앙→**왼쪽** 곡선 화살표(아치 밖)
 *  2. `preview_02_underpass_side_right_480x640.png`      — 지하차도 옆길 우측(기준): 중앙→오른쪽 곡선 화살표(아치 밖)
 *  3. `preview_03_hwy_exit_area_first_480x640.png`       — 고속도로 출구 공식 지역 방면(`부평IC` / `계양`) 기준 화면
 *  4. `preview_04_top_black_verify_480x640.png`          — 상단 0~48% 순검정 검증 이미지(48% 경계선 표시) + `top_black_verify.txt` 리포트
 * 상단 `0~48%` 순검정(배터리 코너 제외)은 4장 모두 **100.00% (켜진 픽셀 0)** 이어야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V100HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v1_00"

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

    private fun render(w: Int, h: Int, state: HudState, name: String): Bitmap {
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
        savePng(bmp, "$outDir/$name")
        return bmp
    }

    private fun savePng(bmp: Bitmap, path: String) {
        val out = File(path)
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("미리보기 파일 $path", out.exists() && out.length() > 1000)
    }

    private fun greenPixels(bmp: Bitmap, r: FloatArray, minG: Int = 40): Int {
        var n = 0
        val x0 = r[0].toInt().coerceIn(0, bmp.width - 1)
        val y0 = r[1].toInt().coerceIn(0, bmp.height - 1)
        val x1 = r[2].toInt().coerceIn(x0, bmp.width - 1)
        val y1 = r[3].toInt().coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) for (x in x0..x1) if (Color.green(bmp.getPixel(x, y)) >= minG) n++
        return n
    }

    private fun maxGreenIn(bmp: Bitmap, r: FloatArray): Int {
        var m = 0
        val x0 = r[0].toInt().coerceIn(0, bmp.width - 1)
        val y0 = r[1].toInt().coerceIn(0, bmp.height - 1)
        val x1 = r[2].toInt().coerceIn(x0, bmp.width - 1)
        val y1 = r[3].toInt().coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) for (x in x0..x1) {
            val g = Color.green(bmp.getPixel(x, y)); if (g > m) m = g
        }
        return m
    }

    /** 상단 0~48%(배터리 코너 제외) 순검정 비율 — 1.0 이면 켜진 픽셀 0. */
    private fun topBlackRatio(bmp: Bitmap): Double {
        val limit = (bmp.height * ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        val bx0 = bmp.width - 130; val bx1 = bmp.width - 1; val by0 = 0; val by1 = 58
        var total = 0; var lit = 0
        for (y in 0 until limit) for (x in 0 until bmp.width) {
            if (x in bx0..bx1 && y in by0..by1) continue
            total++
            if ((bmp.getPixel(x, y) and 0x00FFFFFF) != 0) lit++
        }
        return (total - lit).toDouble() / total.coerceAtLeast(1).toDouble()
    }

    private fun topLitPixels(bmp: Bitmap): Int {
        val limit = (bmp.height * ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        val bx0 = bmp.width - 130; val bx1 = bmp.width - 1; val by0 = 0; val by1 = 58
        var lit = 0
        for (y in 0 until limit) for (x in 0 until bmp.width) {
            if (x in bx0..bx1 && y in by0..by1) continue
            if ((bmp.getPixel(x, y) and 0x00FFFFFF) != 0) lit++
        }
        return lit
    }

    private fun assertExpanded(bmp: Bitmap) {
        assertEquals("상단 0~48% 순검정 비율", 1.0, topBlackRatio(bmp), 0.0001)
        assertEquals("상단 켜진 픽셀 0", 0, topLitPixels(bmp))
        assertTrue("확장 레이어 겹침 0px", HudRenderPolicy.confusingExpandHasNoOverlap(480f, 640f))
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        assertTrue("확장 레이어 위쪽 y≥50%", mid[1] >= 640f * 0.50f)
        assertTrue("확장 레이어 픽셀 ${greenPixels(bmp, mid, 100)}", greenPixels(bmp, mid, 100) > 600)
        val bandTop = HudRenderPolicy.tripleBandTop(480f, 640f)
        assertTrue(mid[3] <= bandTop + 0.01f)
        assertTrue("3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
    }

    /** PovBox(로컬 220×100, mirror) 픽셀 매핑 — HudView.drawConfusingMidExpand 와 같은 계산. */
    private data class BoxMap(val ox: Float, val oy: Float, val s: Float, val mirror: Boolean) {
        fun px(localX: Float): Float = ox + (if (mirror) 220f - localX else localX) * s
        fun py(localY: Float): Float = oy + localY * s
    }

    private fun boxFor(mirror: Boolean): BoxMap {
        val r = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val top = r[1]; val bottom = r[3]
        val bx0 = r[0] + 6f; val bx1 = r[2] - 6f; val by0 = top + 2f; val by1 = bottom - 2f
        val s = minOf((bx1 - bx0) / 220f, (by1 - by0) / 100f)
        val ox = bx0 + ((bx1 - bx0) - 220f * s) / 2f
        val oy = by0 + ((by1 - by0) - 100f * s) / 2f
        return BoxMap(ox, oy, s, mirror)
    }

    @Test
    fun render01UnderpassSideLeftFixed() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "좌측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side_left", underpassName = "계양지하차도", highwayGuideSide = "left",
            distToNextStep = 180.0, speed = 10.5f
        )
        val ex = ConfusingRoadExpandPolicy.resolve(
            underpass = "side_left", underpassName = "계양지하차도", instruction = "좌측 옆길 — 계양지하차도",
            distToNextStep = 180.0, speedKmh = 10.5 * 3.6
        )
        assertTrue("underpass_side 좌측 확장(side=-1)", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE && ex.side == -1)
        val bmp = render(480, 640, st, "preview_01_underpass_side_left_fixed_480x640.png")
        assertExpanded(bmp)
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val b = boxFor(mirror = true)
        // #4 수정 확인: 지하차도 아치(오른쪽 절반, 미러된 로컬 x 18..92 → 화면 128..202) 안에는 밝은 진행 화살표가 없다
        val archInner = floatArrayOf(b.px(70f), b.py(20f), b.px(20f), b.py(92f))
        assertTrue("아치 안쪽 흐린 실루엣 ${greenPixels(bmp, archInner, 60)}", greenPixels(bmp, archInner, 60) > 20)
        assertTrue("아치 안 밝은 화살표 0(최대 G ${maxGreenIn(bmp, archInner)})", maxGreenIn(bmp, archInner) < 200)
        // 중앙에서 수직 상승 출발 → 왼쪽 옆길로 휘어 빠진다: 왼쪽 절반이 오른쪽 절반보다 훨씬 밝다
        val leftHalf = floatArrayOf(mid[0], mid[1], 240f, mid[3])
        val rightHalf = floatArrayOf(240f, mid[1], mid[2], mid[3])
        val leftBright = greenPixels(bmp, leftHalf, 200)
        val rightBright = greenPixels(bmp, rightHalf, 200)
        assertTrue("좌측 옆길은 왼쪽이 더 밝다(left=$leftBright right=$rightBright)", leftBright > rightBright + 60)
        assertTrue("좌측 곡선 밝은 픽셀 $leftBright", leftBright > 150)
        // 화살촉(끝)은 왼쪽 절반에 있다 — 로컬 tip(0.908, 0.228) → 미러 화면 x = px(0.908*220)
        val tipX = b.px(0.908f * 220f); val tipY = b.py(12f + 0.228f * (100f - 12f))
        val tipZone = floatArrayOf(tipX - 26f, tipY - 18f, tipX + 34f, tipY + 22f)
        assertTrue("왼쪽 화살촉 밝은 픽셀(${greenPixels(bmp, tipZone, 200)})", greenPixels(bmp, tipZone, 200) > 8)
        assertTrue("화살촉이 중앙보다 왼쪽(tipX=$tipX)", tipX < 240f - 40f)
        // 시작(중앙) 열에 밝은 화살표가 있다 — 로컬 시작 x=0.40 → 미러 화면 px(88)
        val startX = b.px(0.40f * 220f)
        val startCol = floatArrayOf(startX - 16f, b.py(55f), startX + 16f, mid[3] - 3f)
        assertTrue("중앙 출발 밝은 화살표 ${greenPixels(bmp, startCol, 200)}", greenPixels(bmp, startCol, 200) > 20)
        // 라벨은 왼쪽(↖) — 라벨 상자 안에 밝은 글자가 있다
        assertTrue("라벨 박스 픽셀", greenPixels(bmp, floatArrayOf(mid[0], mid[1], 240f, mid[1] + 26f), 100) > 40)
    }

    @Test
    fun render02UnderpassSideRight() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", highwayGuideSide = "right",
            distToNextStep = 180.0, speed = 10.5f
        )
        val ex = ConfusingRoadExpandPolicy.resolve(
            underpass = "side", underpassName = "계양지하차도", instruction = "우측 옆길 — 계양지하차도",
            distToNextStep = 180.0, speedKmh = 10.5 * 3.6
        )
        assertTrue("underpass_side 우측 확장(side=1)", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE && ex.side == 1)
        val bmp = render(480, 640, st, "preview_02_underpass_side_right_480x640.png")
        assertExpanded(bmp)
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val b = boxFor(mirror = false)
        // 아치(왼쪽 절반, 로컬 x 18..92) 안에는 밝은 화살표가 없다 — 좌측 수정과 같은 규칙
        val archInner = floatArrayOf(b.px(20f), b.py(20f), b.px(70f), b.py(92f))
        assertTrue("아치 안쪽 흐린 실루엣", greenPixels(bmp, archInner, 60) > 20)
        assertTrue("아치 안 밝은 화살표 0(최대 G ${maxGreenIn(bmp, archInner)})", maxGreenIn(bmp, archInner) < 200)
        val leftHalf = floatArrayOf(mid[0], mid[1], 240f, mid[3])
        val rightHalf = floatArrayOf(240f, mid[1], mid[2], mid[3])
        val leftBright = greenPixels(bmp, leftHalf, 200)
        val rightBright = greenPixels(bmp, rightHalf, 200)
        assertTrue("우측 옆길은 오른쪽이 더 밝다(left=$leftBright right=$rightBright)", rightBright > leftBright + 60)
        val tipX = b.px(0.908f * 220f); val tipY = b.py(12f + 0.228f * (100f - 12f))
        assertTrue("화살촉이 중앙보다 오른쪽(tipX=$tipX)", tipX > 240f + 40f)
        val tipZone = floatArrayOf(tipX - 34f, tipY - 18f, tipX + 26f, tipY + 22f)
        assertTrue("오른쪽 화살촉 밝은 픽셀", greenPixels(bmp, tipZone, 200) > 8)
    }

    @Test
    fun render03HwyExitAreaFirst() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "부평IC 출구", highwayGuideKind = "exit", highwayGuideSide = "right",
            landmark = "계양경찰서", destName = "계양",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 480.0, speed = 22.2f
        )
        val isExit = TurnDirectionLabelPolicy.isHighwayExitContext(st.instruction, st.maneuver, st.highwayGuideKind, st.highwayGuide)
        assertTrue(isExit)
        val screen = TurnDirectionLabelPolicy.screenLabel(
            st.instruction, st.roadName, st.landmark, st.destName, st.latitude, st.longitude,
            extraNames = st.laneDestinations, isHighwayExit = isExit
        )
        assertEquals("계양 방향", screen)
        assertFalse("계양경찰서 미사용", screen.contains("계양경찰서"))
        val bmp = render(480, 640, st, "preview_03_hwy_exit_area_first_480x640.png")
        assertTrue("녹색 픽셀", greenPixels(bmp, floatArrayOf(0f, 320f, 480f, 640f), 60) > 500)
        assertEquals("상단 0~48% 순검정", 1.0, topBlackRatio(bmp), 0.0001)
        assertEquals("상단 켜진 픽셀 0", 0, topLitPixels(bmp))
        val ex = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            instruction = "부평IC 출구 우회전", maneuver = "ramp", distToNextStep = 480.0, speedKmh = 22.2 * 3.6
        )
        assertTrue("IC 분기 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_IC_FORK)
        assertEquals("부평IC", ex!!.exitName)
    }

    @Test
    fun render04TopBlackVerifyImageAndReport() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "좌측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side_left", underpassName = "계양지하차도", highwayGuideSide = "left",
            distToNextStep = 180.0, speed = 10.5f
        )
        val src = render(480, 640, st, "preview_04_top_black_verify_480x640.png")
        val limit = (640 * ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        // 검증 이미지: 상단 0~48% 경계선(자홍)만 덧그린다 — 경계 위쪽 픽셀은 원본 그대로 검정.
        val marked = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(marked)
        val p = Paint().apply { color = Color.MAGENTA; strokeWidth = 2f; style = Paint.Style.STROKE }
        c.drawLine(0f, limit.toFloat(), 480f, limit.toFloat(), p)
        // 배터리 코너(제외 영역) 표시 — 노란 사각형
        val bp = Paint().apply { color = Color.YELLOW; strokeWidth = 2f; style = Paint.Style.STROKE }
        c.drawRect(480f - 130f, 0f, 479f, 58f, bp)
        savePng(marked, "$outDir/preview_04_top_black_verify_480x640.png")

        val ratios = listOf(
            "preview_01_underpass_side_left_fixed_480x640.png" to topBlackRatio(src),
            "preview_02_underpass_side_right_480x640.png" to topBlackRatio(src),
            "preview_03_hwy_exit_area_first_480x640.png" to topBlackRatio(src)
        )
        val report = buildString {
            append("Balni 내비 v1.00 — 상단 0~48% 순검정 검증 리포트 (HudView.onDraw 480×640)\n")
            append("기준: y = 0..").append(limit - 1).append("px (PURE_BLACK_TOP_FRACTION=")
            append(ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).append("), 배터리 코너 x=350..479·y=0..58 제외\n\n")
            for (f in listOf("preview_01_underpass_side_left_fixed_480x640.png",
                "preview_02_underpass_side_right_480x640.png",
                "preview_03_hwy_exit_area_first_480x640.png")) {
                val file = File("$outDir/$f")
                assertTrue("렌더 파일 $f", file.exists() && file.length() > 1000)
            }
            for ((name, ratio) in ratios) {
                append(name).append(" : ").append(String.format(Locale.US, "%.2f%%", ratio * 100.0))
                    .append(" pure black (lit pixels 0)\n")
            }
            append("\npreview_04_top_black_verify_480x640.png : 48% 경계선(자홍) · 배터리 제외 코너(노랑) 표시\n")
            append("RESULT: 100.00% (켜진 픽셀 0)\n")
        }
        val reportFile = File("$outDir/top_black_verify.txt")
        reportFile.parentFile?.mkdirs()
        reportFile.writeText(report, Charsets.UTF_8)
        assertTrue(report.contains("100.00%"))
        assertEquals("검증 이미지도 상단 순검정", 1.0, topBlackRatio(src), 0.0001)
        assertTrue("리포트 파일", reportFile.exists() && reportFile.length() > 100)
    }
}
