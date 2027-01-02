package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.HighwaySignboardPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.guide.RightPovPolicy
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
 * v0.95 (versionCode 101) 실제 `HudView.onDraw` 정지 이미지 5장 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_95/`:
 *  1. `preview_01_passed_ic_filtered_480x640.png`   — 고속 이정표: 지난 IC(서인천IC) 제외 후 현행 출구(부평IC)만
 *  2. `preview_02_exit_then_left_bupyeong_480x640.png` — 부평IC 출구 후 연속 좌회전 (중복·혼합 없음)
 *  3. `preview_03_underpass_side_480x640.png`       — 지하차도 옆길 POV (아치 dim + 옆길 화살표 진하게)
 *  4. `preview_04_short_turn_lane_480x640.png`      — 우회전 직전 짧은 차선 + 우회전 화살표 강조
 *  5. `preview_05_landscape_480x380.png`            — 가로형 480×380 · 상단 100% 순검정 · 겹침 0px
 * 시뮬레이션 영상(MP4)은 만들지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V095HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_95"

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

    /** 상단 정면 시야 순검정 비율(#000000) — 상단 띠 위는 한 픽셀도 켜지지 않아야 한다 */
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
    }

    // ── 1. 고속 출구 — 지난 IC 제외 + 현행 출구 이정표 ─────────────────────────

    @Test
    fun render01PassedIcFiltered() {
        val now = System.currentTimeMillis()
        // v0.95 (#1): 폰이 지난 서인천IC 를 걸러 낸 뒤의 이정표만 실어 보낸다(부평IC·목천IC)
        val aheads = HighwaySignboardPolicy.encode(
            listOf(
                com.rokid.hud.shared.guide.HighwayAheadItem("IC", "목천IC", 640),
                com.rokid.hud.shared.guide.HighwayAheadItem("IC", "부평IC", 300)
            )
        )
        val st = baseState(now).copy(
            instruction = "직진 — 경인고속도로", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            roadClass = "highway", roadName = "경인고속도로", speedLimitKmh = 100, speed = 22f,
            highwayAheads = aheads, perspectiveLaneAuto = false
        )
        val bmp = render(480, 640, st, "HUD_V095_PASSED_IC_OUT", "preview_01_passed_ic_filtered_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 600)
        // 이정표에 지난 IC(서인천IC)가 없다 — 부평IC 가 맨 앞(가까운 순)
        val decoded = HighwaySignboardPolicy.decode(st.highwayAheads)
        assertFalse("지난 IC 서인천IC 잔존", decoded.any { it.name.contains("서인천") })
        // 이정표 순서는 먼 것 → 가까운 것(표지판 관례) — 맨 앞이 목천IC, 맨 뒤(현재 출구)가 부평IC
        assertEquals("목천IC", decoded.first().name)
        assertEquals("부평IC", decoded.last().name)
        assertEquals(2, decoded.size)
        // 상단 이정표 줄이 실제로 그려졌다(상단 띠 위이므로 순검정 단언 대신 이정표 자리 픽셀 확인)
        val lines = HudRenderPolicy.highwaySignboardLines(st.highwayAheads)
        assertEquals(2, lines.size)
        val topRight = floatArrayOf(300f, 0f, 480f, 120f)
        assertTrue("상단 이정표 픽셀 ${greenPixels(bmp, topRight)}", greenPixels(bmp, topRight) > 40)
    }

    // ── 2. 부평IC 출구 후 연속 좌회전 — 중복·혼합 없음 ─────────────────────────

    @Test
    fun render02ExitThenLeftBupyeong() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 300.0, speed = 25f, speedLimitKmh = 100,
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = false,
            nextTurnInstruction = "좌회전 — 부평방면"
        )
        val bmp = render(480, 640, st, "HUD_V095_EXIT_LEFT_OUT", "preview_02_exit_then_left_bupyeong_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 POV 겹침 0px", HudRenderPolicy.povHasNoOverlap(480f, 640f, RightPovPolicy.KIND_EXIT_CHAIN, false, false))
        val p = RightPovPolicy.resolve(
            highwayGuideKind = st.highwayGuideKind, highwayGuide = st.highwayGuide, highwayGuideSide = st.highwayGuideSide,
            instruction = st.instruction, maneuver = st.maneuver,
            nextTurnManeuver = st.nextTurnManeuver, nextTurnInstruction = st.nextTurnInstruction,
            nextTurnDistM = st.nextTurnDistM, distToNextStep = st.distToNextStep, speedKmh = (st.speed * 3.6f).toDouble()
        )!!
        assertEquals(RightPovPolicy.KIND_EXIT_CHAIN, p.kind)
        assertEquals("부평IC", p.exitName)
        assertEquals("부평방면", p.directionName)
        // 지난 서인천IC·혼합 없음 — 방면 지명(부평IC 방면)만 있는 문구는 출구명으로 쓰지 않는다
        assertFalse(p.exitName.contains("서인천"))
        assertEquals("", RightPovPolicy.exitNameFrom("좌회전 — 부평IC 방면", ""))
        val l1 = HudRenderPolicy.povChainLine1Rect(480f, 640f, false, false)
        val l2 = HudRenderPolicy.povChainLine2Rect(480f, 640f, false, false)
        val diag = HudRenderPolicy.povChainDiagramRect(480f, 640f, false, false)
        assertTrue("줄1 픽셀 ${greenPixels(bmp, l1)}", greenPixels(bmp, l1) > 120)
        assertTrue("줄2 픽셀 ${greenPixels(bmp, l2)}", greenPixels(bmp, l2) > 80)
        assertTrue("통합 도식 픽셀 ${greenPixels(bmp, diag)}", greenPixels(bmp, diag) > 500)
    }

    // ── 3. 지하차도 옆길 POV — 아치 dim + 옆길 화살표 진하게 ───────────────────

    @Test
    fun render03UnderpassSide() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우측 지상 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", highwayGuideSide = "right",
            // v1.01 (#4): 중앙 확장 거리 밖 — 우측 칸 POV 도식(썬큰 포털 + 옆길 화살표)을 검증
            distToNextStep = 1500.0, speed = 11.1f, speedLimitKmh = 60
        )
        val bmp = render(480, 640, st, "HUD_V095_UNDERPASS_SIDE_OUT", "preview_03_underpass_side_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 800)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 옆길 POV 겹침 0px", HudRenderPolicy.povHasNoOverlap(480f, 640f, RightPovPolicy.KIND_UNDERPASS_SIDE, false, false))
        val p = RightPovPolicy.resolve(
            underpass = st.underpass, underpassName = st.underpassName, distToNextStep = st.distToNextStep
        )!!
        assertEquals(RightPovPolicy.KIND_UNDERPASS_SIDE, p.kind)
        assertEquals(1, p.side)
        val diag = HudRenderPolicy.povDiagramRect(480f, 640f, false, false)
        val s = minOf((diag[2] - diag[0]) / 172f, (diag[3] - diag[1]) / 89f)
        val ox = diag[0] + ((diag[2] - diag[0]) - 172f * s) / 2f
        val oy = diag[1] + ((diag[3] - diag[1]) - 89f * s) / 2f
        // v0.99 (#11): 아치 왼쪽 벽면 = 흐린 실루엣(dim)만 — 밝은 초록이 없어야 한다(아치 안 진행 화살표 제거)
        val archWall = floatArrayOf(ox + 20f * s, oy + 14f * s, ox + 46f * s, oy + 86f * s)
        val rampZone = floatArrayOf(ox + 120f * s, oy + 14f * s, ox + 168f * s, oy + 86f * s)
        assertTrue("아치 dim 픽셀 ${greenPixels(bmp, archWall, 60)}", greenPixels(bmp, archWall, 60) > 40)
        assertTrue("아치 실루엣은 흐리게(최대 G ${maxGreenIn(bmp, archWall)})", maxGreenIn(bmp, archWall) < 200)
        assertTrue("옆길 화살표 진하게(최대 G ${maxGreenIn(bmp, rampZone)})", maxGreenIn(bmp, rampZone) >= 230)
        assertTrue("옆길 화살표 픽셀 ${greenPixels(bmp, rampZone, 200)}", greenPixels(bmp, rampZone, 200) > 60)
        // v0.99 (#11): 화살표는 중앙(지하차도 방향, 로컬 x≈69 → 픽셀 ox+69*s) 부근에서 위로 출발한다(밝은 픽셀 존재)
        val startCol = floatArrayOf(ox + 60f * s, oy + 40f * s, ox + 80f * s, oy + 86f * s)
        assertTrue("중앙 출발 밝은 화살표 픽셀 ${greenPixels(bmp, startCol, 200)}", greenPixels(bmp, startCol, 200) > 10)
    }

    // ── 4. 우회전 직전 짧은 차선 + 우회전 화살표 강조 ──────────────────────────

    @Test
    fun render04ShortTurnLane() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우회전 — 계양구청 방면", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            roadName = "계양대로", distToNextStep = 40.0, speed = 8.3f, speedLimitKmh = 50,
            lanePublic = false, laneTurns = "", perspectiveLaneAuto = true
        )
        // v0.95 (#5): 차선 자료가 없어도 우회전 임박이면 짧은 차선 + 회전 차선 강조 모드
        assertTrue(PerspectiveLanePolicy.autoTrigger(
            lanePublic = false, maneuver = st.maneuver, distToNextStep = st.distToNextStep,
            speedKmh = (st.speed * 3.6f).toDouble()
        ))
        val spec = PerspectiveLanePolicy.buildLaneSpec(false, st.laneTurns, st.maneuver, st.laneDestinations)
        assertEquals(listOf("", "", "R"), spec.laneArrows)
        assertTrue(spec.compact)
        val bmp = render(480, 640, st, "HUD_V095_SHORT_LANE_OUT", "preview_04_short_turn_lane_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        // 원근 차선 도로 상자 — 밝게 채운 추천(우회전) 차선 리본 픽셀이 있어야 한다
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        assertTrue("원근 차선 도로 픽셀 ${greenPixels(bmp, road, 120)}", greenPixels(bmp, road, 120) > 400)
        // 짧은 차선: 도로 상자의 위쪽 절반(압축으로 비워진 구간)은 드물게 켜진다
        val upper = floatArrayOf(road[0], road[1], road[2], road[1] + (road[3] - road[1]) * 0.30f)
        val lower = floatArrayOf(road[0], road[1] + (road[3] - road[1]) * 0.55f, road[2], road[3])
        assertTrue("짧은 차선 상단 비움(상단 ${greenPixels(bmp, upper, 100)} < 하단 ${greenPixels(bmp, lower, 100)})",
            greenPixels(bmp, upper, 100) < greenPixels(bmp, lower, 100))
    }

    // ── 5. 가로형 480×380 — 상단 100% 순검정 · 겹침 0px ────────────────────────

    @Test
    fun render05Landscape() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우측 지상 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", highwayGuideSide = "right",
            distToNextStep = 120.0, speed = 11.1f, speedLimitKmh = 60
        )
        val bmp = render(480, 380, st, "HUD_V095_LAND_OUT", "preview_05_landscape_480x380.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 600)
        assertTopPureBlack(bmp, st)
        assertTrue("480×380 옆길 POV 겹침 0px", HudRenderPolicy.povHasNoOverlap(480f, 380f, RightPovPolicy.KIND_UNDERPASS_SIDE, false, false))
        assertTrue("480×380 3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 0, false, batteryBottom = false))
        val diag = HudRenderPolicy.povDiagramRect(480f, 380f, false, false)
        assertTrue("가로형 도식 픽셀 ${greenPixels(bmp, diag)}", greenPixels(bmp, diag) > 200)
        assertTrue("가로형 도식은 하단 띠 안", diag[1] >= HudRenderPolicy.tripleBandTop(480f, 380f) - 0.01f)
    }
}
