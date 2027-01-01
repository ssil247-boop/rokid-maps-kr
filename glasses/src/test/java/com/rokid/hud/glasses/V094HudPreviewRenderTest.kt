package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.RightPovPolicy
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
 * v0.94 (versionCode 100) 실제 `HudView.onDraw` 정지 이미지 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_94/`:
 *  - `preview_480x640_overpass_in.png`      — #1 고가도로 진입 우측 칸 POV (교각 2개·Deck 외곽선 2줄·곡선 화살표) + `아현고가도로`
 *  - `preview_480x640_underpass_in.png`     — #2 지하차도 진입 우측 칸 POV (터널 아치·↑·오른쪽 옆길 외곽선 2줄만) + `계양지하차도`
 *  - `preview_480x640_hwy_entry_in.png`     — #3 고속도로 진입 우측 칸 POV (본선·램프 곡선 화살표·IN 미니 표지판) + `경인고속도로`
 *  - `preview_480x640_exit_then_left.png`   — #4 출구 직후 연속 회전(부평IC → 좌회전) 2줄 텍스트 + 통합 곡선 도식
 *  - `preview_480x380_landscape.png`        — 가로 480×380 (출구→연속회전) 상단 순검정·겹침 0px
 * 시뮬레이션 영상(MP4)은 만들지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V094HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_94"

    private fun baseState(now: Long): HudState {
        val lat = 37.5381
        val lng = 126.7348
        return HudState(
            latitude = lat, longitude = lng, bearing = 270f, speed = 8.3f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat + 0.0008, lng - 0.0006),
                Waypoint(lat + 0.0016, lng - 0.0012),
                Waypoint(lat + 0.0022, lng - 0.0024)
            ),
            instruction = "직진 — 벌말로",
            distToNextStep = 300.0,
            etaMinutes = 9,
            maneuver = "straight",
            stateManeuver = "straight",
            rawManeuver = "straight",
            laneTurns = "", lanePublic = false,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 86, batteryUpdatedAtMs = now,
            phoneBatteryPct = 78, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "벌말로",
            nextTurnManeuver = "", nextTurnDistM = -1,
            eyeMode = 0,
            // 원근 3차선 모드(v0.93)는 꺼 두어도 v0.94 우측 칸 POV 는 독립적으로 켜진다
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
        val w = bmp.width
        val h = bmp.height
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

    private fun maxGreenIn(bmp: Bitmap, r: FloatArray): Int {
        var m = 0
        val x0 = r[0].toInt().coerceIn(0, bmp.width - 1)
        val y0 = r[1].toInt().coerceIn(0, bmp.height - 1)
        val x1 = r[2].toInt().coerceIn(x0, bmp.width - 1)
        val y1 = r[3].toInt().coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) for (x in x0..x1) {
            val g = Color.green(bmp.getPixel(x, y))
            if (g > m) m = g
        }
        return m
    }

    /** 픽셀이 그려진 최저 x·최고 x — 글자가 상자 밖으로 넘치지 않았는지 확인용 */
    private fun litBoundsX(bmp: Bitmap, r: FloatArray, minG: Int = 60): IntArray {
        var lo = Int.MAX_VALUE
        var hi = -1
        val x0 = r[0].toInt().coerceIn(0, bmp.width - 1)
        val y0 = r[1].toInt().coerceIn(0, bmp.height - 1)
        val x1 = r[2].toInt().coerceIn(x0, bmp.width - 1)
        val y1 = r[3].toInt().coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) for (x in x0..x1) {
            if (Color.green(bmp.getPixel(x, y)) >= minG) {
                if (x < lo) lo = x
                if (x > hi) hi = x
            }
        }
        return intArrayOf(lo, hi)
    }

    private fun litBoundsY(bmp: Bitmap, r: FloatArray, minG: Int = 60): IntArray {
        var lo = Int.MAX_VALUE
        var hi = -1
        val x0 = r[0].toInt().coerceIn(0, bmp.width - 1)
        val y0 = r[1].toInt().coerceIn(0, bmp.height - 1)
        val x1 = r[2].toInt().coerceIn(x0, bmp.width - 1)
        val y1 = r[3].toInt().coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) for (x in x0..x1) {
            if (Color.green(bmp.getPixel(x, y)) >= minG) {
                if (y < lo) lo = y
                if (y > hi) hi = y
            }
        }
        return intArrayOf(lo, hi)
    }

    /**
     * 상단 정면 시야 순검정 비율(#000000) — 하단 3분할 띠 위(배터리 최소 정보 영역 제외)는
     * **한 픽셀도 켜지지 않아야** 한다. (상단 순검정 자동 단언)
     */
    private fun assertTopPureBlack(bmp: Bitmap, state: HudState) {
        val bandTop = HudRenderPolicy.tripleBandTop(bmp.width.toFloat(), bmp.height.toFloat()).toInt()
        val bx0 = if (state.batteryBottom) (HudRenderPolicy.tripleBatteryRect(bmp.width.toFloat(), bmp.height.toFloat())[0] - 1f).toInt().coerceAtLeast(0)
        else bmp.width - 130
        val bx1 = bmp.width - 1
        val by0 = 0
        val by1 = if (state.batteryBottom) (HudRenderPolicy.tripleBatteryRect(bmp.width.toFloat(), bmp.height.toFloat())[3] + 1f).toInt().coerceAtMost(bmp.height - 1)
        else 58
        var total = 0
        var lit = 0
        // v0.98 (#4): 헷갈리는 구간 중앙 확장은 y≥50% 부터 — 상단 순검정 기준은 0~48%
        val strictTop = minOf(bandTop, (bmp.height * com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt())
        for (y in 0 until strictTop) for (x in 0 until bmp.width) {
            if (x in bx0..bx1 && y in by0..by1) continue
            total++
            if ((bmp.getPixel(x, y) and 0x00FFFFFF) != 0) lit++
        }
        val blackRatio = (total - lit).toFloat() / total.coerceAtLeast(1)
        assertEquals("상단 순검정 비율 ${"%.4f".format(blackRatio)} (켜진 픽셀 $lit)", 1.0, blackRatio.toDouble(), 0.0001)
        assertTrue("상단 순검정 비율 100%", blackRatio >= 0.9999f)
    }

    /** POV 3종 공통 단언 — 상단 순검정·겹침 0·도식/거리/이름 칸에 픽셀·이름 글자가 상자 안(넘침 0) */
    private fun assertPovCommon(bmp: Bitmap, st: HudState, kind: String, name: String) {
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 POV 겹침 0px($kind)", HudRenderPolicy.povHasNoOverlap(480f, 640f, kind, false, false))
        val diag = HudRenderPolicy.povDiagramRect(480f, 640f, false, false)
        val dist = HudRenderPolicy.povDistanceRect(480f, 640f, false, false)
        val nameR = HudRenderPolicy.povNameRect(480f, 640f, false, false)
        assertTrue("도식 픽셀 ${greenPixels(bmp, diag)}", greenPixels(bmp, diag) > 300)
        assertTrue("거리 글자 픽셀 ${greenPixels(bmp, dist)}", greenPixels(bmp, dist) > 40)
        assertTrue("이름 글자 픽셀 ${greenPixels(bmp, nameR)}", greenPixels(bmp, nameR) > 150)
        // 이름 글자는 상자 안에서만 켜진다(넘침·잘림 0px)
        val bx = litBoundsX(bmp, nameR)
        val by = litBoundsY(bmp, nameR)
        assertTrue("이름 가로 [${bx[0]},${bx[1]}] ⊂ [${nameR[0]},${nameR[2]}]", bx[0] >= nameR[0].toInt() && bx[1] <= nameR[2].toInt())
        assertTrue("이름 세로 [${by[0]},${by[1]}] ⊂ [${nameR[1]},${nameR[3]}]", by[0] >= nameR[1].toInt() && by[1] <= nameR[3].toInt())
        // 이름이 상자 폭을 충분히 채운다(탄력 크기 — 작게 뭉치지 않음)
        assertTrue("이름 글자 폭 ${bx[1] - bx[0]} / 상자 ${nameR[2] - nameR[0]}", (bx[1] - bx[0]) >= (nameR[2] - nameR[0]) * 0.72f)
        // 상단 띠 위로는 아무것도 없다(하단 3분할 띠 안에서만)
        assertTrue("POV 도식은 하단 띠 안", diag[1] >= HudRenderPolicy.tripleBandTop(480f, 640f) - 0.01f)
        assertTrue("POV 이름은 하단 띠 안", nameR[1] >= HudRenderPolicy.tripleBandTop(480f, 640f) - 0.01f)
        // 이름 상자는 카메라 경고 칩 자리(158*s~) 위에서 끝난다
        val chipTop = HudRenderPolicy.tripleBandTop(480f, 640f) + 158f
        assertTrue("이름 상자 끝 ${nameR[3]} ≤ 카메라 칩 자리 $chipTop", nameR[3] <= chipTop + 0.01f)
        // 좌측 속도 게이지·중앙 미니 지도는 그대로 남아 있다(하단 3분할 유지)
        assertTrue("좌측 게이지 유지", greenPixels(bmp, HudRenderPolicy.tripleGaugeRect(480f, 640f)) > 60)
    }

    @Test
    fun render480x640OverpassIn() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "아현고가도로 진입", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            structureKind = "overpass", structureName = "아현고가도로",
            distToNextStep = 300.0, speed = 8.3f, speedLimitKmh = 50
        )
        val bmp = render(480, 640, st, "HUD_V094_OVERPASS_OUT", "preview_480x640_overpass_in.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 800)
        assertPovCommon(bmp, st, RightPovPolicy.KIND_OVERPASS, "아현고가도로")
        // 정책 SSOT — 실제 structureName 만 이름으로
        val p = RightPovPolicy.resolve(structureKind = st.structureKind, structureName = st.structureName, distToNextStep = st.distToNextStep)!!
        assertEquals(RightPovPolicy.KIND_OVERPASS, p.kind)
        assertEquals("아현고가도로", p.name)
    }

    @Test
    fun render480x640UnderpassIn() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "계양지하차도 진입", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "enter", underpassName = "계양지하차도",
            distToNextStep = 300.0, speed = 14.4f, speedLimitKmh = 60
        )
        val bmp = render(480, 640, st, "HUD_V094_UNDERPASS_OUT", "preview_480x640_underpass_in.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 800)
        assertPovCommon(bmp, st, RightPovPolicy.KIND_UNDERPASS, "계양지하차도")
        // ★ 발니님 손그림 확정: 오른쪽 지상 옆길은 외곽선 2줄만(화살표·라벨·가운데 점선 없음)
        val diag = HudRenderPolicy.povDiagramRect(480f, 640f, false, false)
        val s = minOf((diag[2] - diag[0]) / 172f, (diag[3] - diag[1]) / 89f)
        val ox = diag[0] + ((diag[2] - diag[0]) - 172f * s) / 2f
        val sideZone = floatArrayOf(ox + 141f * s, diag[1], diag[2], diag[3])
        assertTrue("옆길 외곽선(중간 밝기) 픽셀 ${greenPixels(bmp, sideZone, 110)}", greenPixels(bmp, sideZone, 110) > 20)
        assertTrue("옆길 구역에 밝은 화살표 없음(최대 G ${maxGreenIn(bmp, sideZone)})", maxGreenIn(bmp, sideZone) <= 232)
        assertEquals(2, com.rokid.hud.shared.guide.HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES)
    }

    @Test
    fun render480x640HwyEntryIn() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "경인고속도로 진입", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayEntry = "enter", highwayGuideKind = "enter", highwayGuide = "경인고속도로 진입 · 일산·판교 방향",
            highwayGuideSide = "right", roadClass = "highway", roadName = "경인고속도로",
            distToNextStep = 300.0, speed = 8.3f, speedLimitKmh = 50
        )
        val bmp = render(480, 640, st, "HUD_V094_HWY_ENTRY_OUT", "preview_480x640_hwy_entry_in.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 800)
        assertPovCommon(bmp, st, RightPovPolicy.KIND_HWY_ENTRY, "경인고속도로")
        // 방향 SSOT — 오른쪽 진입
        val p = RightPovPolicy.resolve(
            highwayGuideKind = st.highwayGuideKind, highwayGuide = st.highwayGuide,
            highwayGuideSide = st.highwayGuideSide, maneuver = st.maneuver, distToNextStep = st.distToNextStep
        )!!
        assertEquals(1, p.side)
        assertEquals("경인고속도로", p.name)
    }

    @Test
    fun render480x640ExitThenLeft() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 300.0, speed = 25f, speedLimitKmh = 100,
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = false,
            nextTurnInstruction = "좌회전 — 부평방면"
        )
        val bmp = render(480, 640, st, "HUD_V094_EXIT_LEFT_OUT", "preview_480x640_exit_then_left.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 POV 겹침 0px(출구→연속회전)", HudRenderPolicy.povHasNoOverlap(480f, 640f, RightPovPolicy.KIND_EXIT_CHAIN, false, false))
        val l1 = HudRenderPolicy.povChainLine1Rect(480f, 640f, false, false)
        val l2 = HudRenderPolicy.povChainLine2Rect(480f, 640f, false, false)
        val diag = HudRenderPolicy.povChainDiagramRect(480f, 640f, false, false)
        assertTrue("줄1 픽셀 ${greenPixels(bmp, l1)}", greenPixels(bmp, l1) > 120)
        assertTrue("줄2 픽셀 ${greenPixels(bmp, l2)}", greenPixels(bmp, l2) > 80)
        assertTrue("통합 도식 픽셀 ${greenPixels(bmp, diag)}", greenPixels(bmp, diag) > 500)
        assertTrue("도식은 하단 띠 안", diag[1] >= HudRenderPolicy.tripleBandTop(480f, 640f) - 0.01f)
        // 글자는 상자 안에서만(넘침 0)
        val b1 = litBoundsX(bmp, l1)
        val b2 = litBoundsX(bmp, l2)
        assertTrue("줄1 가로 [${b1[0]},${b1[1]}] ⊂ [${l1[0]},${l1[2]}]", b1[0] >= l1[0].toInt() && b1[1] <= l1[2].toInt())
        assertTrue("줄2 가로 [${b2[0]},${b2[1]}] ⊂ [${l2[0]},${l2[2]}]", b2[0] >= l2[0].toInt() && b2[1] <= l2[2].toInt())
        // 2단 텍스트: 첫 줄(출구명+거리)이 둘째 줄(방면명)보다 밝다
        assertTrue("첫 줄 밝기 > 둘째 줄", maxGreenIn(bmp, l1) >= maxGreenIn(bmp, l2))
        // 도식 SSOT — 오른쪽 출구 → 왼쪽 연속회전
        val p = RightPovPolicy.resolve(
            highwayGuideKind = st.highwayGuideKind, highwayGuide = st.highwayGuide,
            highwayGuideSide = st.highwayGuideSide, instruction = st.instruction, maneuver = st.maneuver,
            nextTurnManeuver = st.nextTurnManeuver, nextTurnInstruction = st.nextTurnInstruction,
            nextTurnDistM = st.nextTurnDistM, distToNextStep = st.distToNextStep,
            speedKmh = (st.speed * 3.6f).toDouble()
        )!!
        assertEquals(RightPovPolicy.KIND_EXIT_CHAIN, p.kind)
        assertEquals(1, p.side)
        assertEquals(-1, p.turnSide)
        assertEquals("부평IC", p.exitName)
        assertEquals("부평방면", p.directionName)
        assertEquals("부평IC 300m", RightPovPolicy.exitLine(p.exitName, p.distM))
        // 속도 탄력 — 90km/h(25m/s) → 약 325m 까지 켜짐(300m 표출), 30km/h 였다면 꺼짐
        assertTrue(RightPovPolicy.exitChainVisible(300.0, 90.0))
        assertTrue(!RightPovPolicy.exitChainVisible(300.0, 30.0))
    }

    @Test
    fun render480x380Landscape() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            roadClass = "highway", roadName = "경인고속도로",
            distToNextStep = 300.0, speed = 25f, speedLimitKmh = 100,
            nextTurnManeuver = "left", nextTurnDistM = 120,
            nextTurnInstruction = "좌회전 — 부평방면"
        )
        val bmp = render(480, 380, st, "HUD_V094_LAND_OUT", "preview_480x380_landscape.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 600)
        assertTopPureBlack(bmp, st)
        assertTrue("480×380 POV 겹침 0px", HudRenderPolicy.povHasNoOverlap(480f, 380f, RightPovPolicy.KIND_EXIT_CHAIN, false, false))
        assertTrue("480×380 3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 0, false, batteryBottom = false))
        val diag = HudRenderPolicy.povChainDiagramRect(480f, 380f, false, false)
        assertTrue("가로형 도식 픽셀 ${greenPixels(bmp, diag)}", greenPixels(bmp, diag) > 250)
        assertTrue("가로형 도식은 하단 띠 안", diag[1] >= HudRenderPolicy.tripleBandTop(480f, 380f) - 0.01f)
        assertTrue("가로형 도식 끝 ≤ 카메라 칩 자리", diag[3] <= HudRenderPolicy.tripleBandTop(480f, 380f) + 158f * (174f / 197.33333f) + 0.5f)
    }

    @Test
    fun coveragePovNoOverlapAllSizesAndBatteryBottom() {
        // 480×640 · 480×380 · 배터리 하단 배치 · 지도 오른쪽 설정까지 4종 도식 모두 겹침 0
        for (kind in listOf(
            RightPovPolicy.KIND_OVERPASS, RightPovPolicy.KIND_UNDERPASS,
            RightPovPolicy.KIND_HWY_ENTRY, RightPovPolicy.KIND_EXIT_CHAIN
        )) {
            assertTrue("$kind 640", HudRenderPolicy.povHasNoOverlap(480f, 640f, kind, false, false))
            assertTrue("$kind 380", HudRenderPolicy.povHasNoOverlap(480f, 380f, kind, false, false))
            assertTrue("$kind 640 batteryBottom", HudRenderPolicy.povHasNoOverlap(480f, 640f, kind, false, true))
            assertTrue("$kind 380 batteryBottom", HudRenderPolicy.povHasNoOverlap(480f, 380f, kind, false, true))
            assertTrue("$kind 640 mapOnRight", HudRenderPolicy.povHasNoOverlap(480f, 640f, kind, true, false))
        }
        // 배터리 하단 배치에서도 이름 상자는 카메라 칩 자리 위에서 끝난다
        val nameR = HudRenderPolicy.povNameRect(480f, 640f, false, true)
        assertTrue("batteryBottom 이름 높이 ${nameR[3] - nameR[1]}", nameR[3] - nameR[1] >= 20f)
    }
}
