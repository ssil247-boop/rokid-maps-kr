package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.rokid.hud.shared.guide.BoldRoundedArrowPolicy
import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.guide.MidExpandVisualPolicy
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
import java.util.Locale

/**
 * v1.01 (versionCode 107) — 실제 `HudView.onDraw` 시뮬레이션 PNG (`/workspace/downloads/balni_v1_01/`):
 *  - `preview_01_normal_turn_bold_right_480x640.png`  #6 굵은 단색 라운드 우회전 화살표(`200m`) — 로키드 카페 참고 사진 스타일
 *  - `preview_02_normal_turn_bold_left_480x640.png`   #6 좌회전
 *  - `preview_03_normal_turn_bold_uturn_480x640.png`  #6 유턴
 *  - `preview_04_six_direction_sheet.png`            #6 6방향(직진·좌·우·완만한 좌/우·유턴) 실제 onDraw 조합 시트
 *  - `preview_05_underpass_side_right_480x640.png`   #2/#1 지하차도 옆길 우측(썬큰 포털 + × + 테이퍼드 화살표)
 *  - `preview_06_underpass_side_left_480x640.png`    #2 좌측 대칭
 *  - `preview_07_underpass_compare_480x640.png`      #3 하단 지하차도 비교(사선 옹벽 + ×, 거리 옆 ↗)
 *  - `preview_08_hwy_exit_ic_fork_480x640.png`       #4 고속 출구 Y형 일체 카펫 + `부평IC 480m · 계양 ↗` + 2줄 요약 카드
 *  - `preview_09_exit_chain_left_480x640.png`        #5 출구→곧 좌회전 완만한 S 곡선 + ①/② 배지 + 2줄 요약 카드
 *  - `preview_10_top_black_verify_480x640.png` + `top_black_verify.txt` — 상단 0~48% 순검정 검증
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V101HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v1_01"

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

    private fun renderBitmap(w: Int, h: Int, state: HudState): Bitmap {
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
        return bmp
    }

    private fun savePng(bmp: Bitmap, name: String) {
        val out = File("$outDir/$name")
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("미리보기 파일 ${out.path}", out.exists() && out.length() > 1000)
    }

    private fun render(w: Int, h: Int, state: HudState, name: String): Bitmap {
        val bmp = renderBitmap(w, h, state)
        savePng(bmp, name)
        return bmp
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

    private fun assertTopBlack(bmp: Bitmap, name: String) {
        assertEquals("$name 상단 0~48% 순검정 비율", 1.0, topBlackRatio(bmp), 0.0001)
        assertEquals("$name 상단 켜진 픽셀 0", 0, topLitPixels(bmp))
    }

    /** render10 이 다른 테스트 실행 순서와 무관하게 같은 화면을 재렌더할 수 있도록 상태를 모아 둔다. */
    private fun buildState(name: String, now: Long): HudState? = when (name) {
        "preview_01_normal_turn_bold_right_480x640.png" -> baseState(now).copy(
            instruction = "우회전 — 계양대로", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            distToNextStep = 200.0, speed = 13.9f
        )
        "preview_02_normal_turn_bold_left_480x640.png" -> baseState(now).copy(
            instruction = "좌회전 — 계산대로", maneuver = "left", stateManeuver = "left", rawManeuver = "left",
            distToNextStep = 200.0, speed = 13.9f
        )
        "preview_03_normal_turn_bold_uturn_480x640.png" -> baseState(now).copy(
            instruction = "유턴 — 봉오대로", maneuver = "uturn", stateManeuver = "uturn", rawManeuver = "uturn",
            distToNextStep = 90.0, speed = 13.9f
        )
        "preview_05_underpass_side_right_480x640.png" -> baseState(now).copy(
            instruction = "우측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", highwayGuideSide = "right",
            distToNextStep = 180.0, speed = 10.5f
        )
        "preview_06_underpass_side_left_480x640.png" -> baseState(now).copy(
            instruction = "좌측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side_left", underpassName = "계양지하차도", highwayGuideSide = "left",
            distToNextStep = 180.0, speed = 10.5f
        )
        "preview_07_underpass_compare_480x640.png" -> baseState(now).copy(
            instruction = "우측 지상 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", v5ExtrasEnabled = false, distToNextStep = 120.0
        )
        "preview_08_hwy_exit_ic_fork_480x640.png" -> baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "부평IC 출구", highwayGuideKind = "exit", highwayGuideSide = "right",
            landmark = "계양경찰서", destName = "계양",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 480.0, speed = 22.2f
        )
        "preview_09_exit_chain_left_480x640.png" -> baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "부평IC 출구", highwayGuideKind = "exit", highwayGuideSide = "right",
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = true,
            nextTurnInstruction = "좌회전 — 계산국민체육센터",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 280.0, speed = 22.2f
        )
        "preview_11_landscape_normal_turn_480x380.png" -> baseState(now).copy(
            instruction = "우회전 — 계양대로", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            distToNextStep = 200.0, speed = 13.9f
        )
        "preview_12_landscape_underpass_side_480x380.png" -> baseState(now).copy(
            instruction = "우측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", highwayGuideSide = "right",
            distToNextStep = 180.0, speed = 10.5f
        )
        else -> null
    }

    /** 일반 회전 화면(중앙 확장 없음) — 굵은 라운드 화살표가 회전 칸에 또렷하게 있다. */
    private fun renderNormalTurn(maneuver: String, instruction: String, dist: Double, name: String): Bitmap {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = instruction, maneuver = maneuver, stateManeuver = maneuver, rawManeuver = maneuver,
            distToNextStep = dist, speed = 13.9f
        )
        val bmp = render(480, 640, st, name)
        assertTopBlack(bmp, name)
        val row = HudRenderPolicy.tripleManeuverRect(480f, 640f, false)
        // 굵은 단색 화살표 — 회전 칸 왼쪽(아이콘 자리)에 밝은 픽셀이 두툼하게 있다
        val iconZone = floatArrayOf(row[0], row[1], row[0] + 70f, row[3])
        assertTrue("$name 굵은 화살표 픽셀 ${greenPixels(bmp, iconZone, 200)}", greenPixels(bmp, iconZone, 200) > 220)
        return bmp
    }

    @Test
    fun render01NormalTurnBoldRight() {
        renderNormalTurn("right", "우회전 — 계양대로", 200.0, "preview_01_normal_turn_bold_right_480x640.png")
    }

    @Test
    fun render02NormalTurnBoldLeft() {
        renderNormalTurn("left", "좌회전 — 계산대로", 200.0, "preview_02_normal_turn_bold_left_480x640.png")
    }

    @Test
    fun render03NormalTurnBoldUturn() {
        renderNormalTurn("uturn", "유턴 — 봉오대로", 90.0, "preview_03_normal_turn_bold_uturn_480x640.png")
    }

    @Test
    fun render04SixDirectionSheet() {
        val dirs = listOf(
            "right" to "우회전 — 계양대로", "left" to "좌회전 — 계산대로", "straight" to "직진 — 봉오대로",
            "slight_right" to "우측 진출 — 계양", "slight_left" to "좌측 진출 — 계산", "uturn" to "유턴 — 봉오대로"
        )
        val sheet = Bitmap.createBitmap(720, 640, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(Color.BLACK)
        val now = System.currentTimeMillis()
        for ((i, d) in dirs.withIndex()) {
            val (m, ins) = d
            val st = baseState(now).copy(
                instruction = ins, maneuver = m, stateManeuver = m, rawManeuver = m, distToNextStep = 200.0
            )
            val full = renderBitmap(480, 640, st)
            assertTopBlack(full, "6방향 $m")
            val scaled = Bitmap.createScaledBitmap(full, 240, 320, true)
            c.drawBitmap(scaled, ((i % 3) * 240).toFloat(), ((i / 3) * 320).toFloat(), null)
        }
        savePng(sheet, "preview_04_six_direction_sheet.png")
        // 6방향 모두 굵은 화살표 잉크가 있다 — 칸마다 밝은 픽셀
        for (rowIdx in 0..1) for (colIdx in 0..2) {
            val cell = floatArrayOf((colIdx * 240).toFloat(), (rowIdx * 320 + 220).toFloat(),
                (colIdx * 240 + 240).toFloat(), (rowIdx * 320 + 320).toFloat())
            assertTrue("시트 칸 $rowIdx,$colIdx 픽셀", greenPixels(sheet, cell, 150) > 40)
        }
        assertTrue("6방향 정책", BoldRoundedArrowPolicy.ALL.size == 6)
    }

    @Test
    fun render05UnderpassSideRight() {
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
        assertTrue("underpass_side 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE && ex.side == 1)
        val bmp = render(480, 640, st, "preview_05_underpass_side_right_480x640.png")
        assertTopBlack(bmp, "지하차도 옆길 우측")
        assertTrue("확장 겹침 0px", HudRenderPolicy.confusingExpandHasNoOverlap(480f, 640f))
        assertTrue("3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        assertTrue("확장 레이어 픽셀", greenPixels(bmp, mid, 100) > 600)
        // 썬큰 포털(사선 옹벽 + ×)은 흐린 실루엣 — 옛 아치 영역에 밝은 진행 화살표 0
        val s = 1.0267f; val ox = 127f; val top = mid[1]
        val portalZone = floatArrayOf(ox + 18f * s, top + 46f * s, ox + 74f * s, top + 94f * s)
        assertTrue("썬큰 포털 흐린 실루엣 ${greenPixels(bmp, portalZone, 60)}", greenPixels(bmp, portalZone, 60) > 60)
        assertTrue("포털 안 밝은 화살표 0(최대 G ${maxGreenIn(bmp, portalZone)})", maxGreenIn(bmp, portalZone) < 200)
        // 옆길 화살표(굵은 밝은 리본)는 오른쪽 절반에
        val rightHalf = floatArrayOf(240f, top, mid[2], mid[3])
        assertTrue("우측 옆길 밝은 화살표", greenPixels(bmp, rightHalf, 200) > 300)
        // 하단 우측 요약 카드 — 중앙 확장 중 중복 대형 거리·표지자 카드 대신 2줄 요약
        val z = HudRenderPolicy.tripleGuideZone(480f, 640f, false)
        assertTrue("요약 카드 픽셀", greenPixels(bmp, floatArrayOf(z[0] + 3f, z[1] + 4f, z[2] - 3f, z[1] + 118f), 60) > 60)
        val lines = MidExpandVisualPolicy.summaryLines(ex!!)
        assertEquals("↗ 우측 옆길 유지", lines[0])
        assertEquals("계양지하차도", lines[1])
    }

    @Test
    fun render06UnderpassSideLeft() {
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
        assertTrue("underpass_side 좌측 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE && ex.side == -1)
        val bmp = render(480, 640, st, "preview_06_underpass_side_left_480x640.png")
        assertTopBlack(bmp, "지하차도 옆길 좌측")
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val leftHalf = floatArrayOf(mid[0], mid[1], 240f, mid[3])
        val rightHalf = floatArrayOf(240f, mid[1], mid[2], mid[3])
        assertTrue("좌측 옆길은 왼쪽이 밝다", greenPixels(bmp, leftHalf, 200) > greenPixels(bmp, rightHalf, 200) + 100)
        assertEquals("좌측 요약 1줄", "↖ 좌측 옆길 유지", MidExpandVisualPolicy.summaryLines(ex!!)[0])
    }

    @Test
    fun render07UnderpassCompare() {
        val now = System.currentTimeMillis()
        // v5ExtrasEnabled=false → POV·중앙 확장 없이 하단 3분할 지하차도 비교 도식 + 거리 옆 ↗ 아이콘
        val st = baseState(now).copy(
            instruction = "우측 지상 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", v5ExtrasEnabled = false,
            distToNextStep = 120.0
        )
        val bmp = render(480, 640, st, "preview_07_underpass_compare_480x640.png")
        assertTopBlack(bmp, "지하차도 비교")
        val cmp = HudRenderPolicy.tripleJunctionCompareRect(480f, 640f, false)
        assertTrue("비교 도식 픽셀", greenPixels(bmp, cmp, 40) > 200)
        // 상단 0~48% 순검정
        assertEquals("상단 순검정", 1.0, topBlackRatio(bmp), 0.0001)
        // 거리 옆 아이콘은 ↗(slight_right) — 회전 칸 굵은 화살표가 아이콘 자리에 있고, 거리 글자(120m)는 그 오른쪽
        val row = HudRenderPolicy.tripleManeuverRect(480f, 640f, false)
        assertTrue("거리 옆 굵은 화살표", greenPixels(bmp, floatArrayOf(row[0], row[1], row[0] + 70f, row[3]), 200) > 150)
    }

    @Test
    fun render08HwyExitIcFork() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "부평IC 출구", highwayGuideKind = "exit", highwayGuideSide = "right",
            landmark = "계양경찰서", destName = "계양",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 480.0, speed = 22.2f
        )
        val ex = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            instruction = "부평IC 출구 우회전", maneuver = "ramp", distToNextStep = 480.0, speedKmh = 22.2 * 3.6
        )
        assertTrue("IC 분기 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_IC_FORK)
        val bmp = render(480, 640, st, "preview_08_hwy_exit_ic_fork_480x640.png")
        assertTopBlack(bmp, "고속 출구 IC 분기")
        assertTrue("확장 겹침 0px", HudRenderPolicy.confusingExpandHasNoOverlap(480f, 640f))
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        assertTrue("Y형 카펫·화살표 픽셀", greenPixels(bmp, mid, 100) > 800)
        // 배지 문구: `부평IC 480m · 계양 ↗`
        assertEquals("부평IC 480m · 계양 ↗", MidExpandVisualPolicy.icForkLabel("부평IC", 480, "계양", 1))
        // 하단 우측은 2줄 요약 카드만
        val lines = MidExpandVisualPolicy.summaryLines(ex!!, "계양")
        assertEquals("OUT · 부평IC", lines[0])
        assertEquals("계양 방향 진출", lines[1])
        val z = HudRenderPolicy.tripleGuideZone(480f, 640f, false)
        assertTrue("요약 카드 픽셀", greenPixels(bmp, floatArrayOf(z[0] + 3f, z[1] + 4f, z[2] - 3f, z[1] + 118f), 60) > 80)
        // 요약 카드 아래(남는 안내 칸)는 중복 대형 거리·표지판 카드가 없어 비어 있다(카드 아래 ~ 칩 자리)
        assertEquals("중복 거리/표지판 카드 0", 0, greenPixels(bmp, floatArrayOf(z[0] + 3f, z[1] + 122f, z[2] - 3f, z[1] + 155f), 60))
    }

    @Test
    fun render09ExitChainLeft() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "부평IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "부평IC 출구", highwayGuideKind = "exit", highwayGuideSide = "right",
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = true,
            nextTurnInstruction = "좌회전 — 계산국민체육센터",
            roadClass = "highway", roadName = "경인고속도로", locationLabel = "경인고속도로",
            distToNextStep = 280.0, speed = 22.2f
        )
        val ex = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            instruction = "부평IC 출구 우회전", maneuver = "ramp",
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnInstruction = "좌회전 — 계산국민체육센터",
            distToNextStep = 280.0, speedKmh = 22.2 * 3.6
        )
        assertTrue("exit_chain 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_EXIT_CHAIN)
        val bmp = render(480, 640, st, "preview_09_exit_chain_left_480x640.png")
        assertTopBlack(bmp, "출구→곧 좌회전")
        assertTrue("확장 겹침 0px", HudRenderPolicy.confusingExpandHasNoOverlap(480f, 640f))
        val top = HudRenderPolicy.confusingExpandRect(480f, 640f)[1]
        val labelBottom = (top + ConfusingRoadExpandPolicy.LABEL_BOTTOM_OFFSET).toInt()
        // 라벨 박스 대역(y top..top+25) 밖에는 초록 픽셀 0 — 완만한 S 곡선이 라벨을 침범하지 않는다
        val label = "부평IC 출구 → 곧 좌회전"
        val p = Paint().apply { typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD); textSize = 15.5f }
        val tw = p.measureText(label)
        val lcx = 480f * 0.67f
        val boxL = (lcx - tw / 2f - 12f).coerceAtLeast(4f) - 16f
        val boxR = (lcx + tw / 2f + 12f).coerceAtMost(480f - 4f) + 16f
        var outside = 0
        for (y in top.toInt()..labelBottom) for (x in 0 until 480) {
            if (x in boxL.toInt()..boxR.toInt()) continue
            if (Color.green(bmp.getPixel(x, y)) >= 60) outside++
        }
        assertEquals("라벨 대역 침범 픽셀 0", 0, outside)
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val curveZone = floatArrayOf(mid[0], (labelBottom + 1).toFloat(), mid[2], mid[3])
        assertTrue("곡선 픽셀", greenPixels(bmp, curveZone, 180) > 300)
        // ①/② 배지
        val b1 = MidExpandVisualPolicy.firstBadge(ex!!.side)
        val b2 = MidExpandVisualPolicy.secondBadge(ex.turnSide)
        assertEquals("① 우측 출구", b1)
        assertEquals("② 좌회전", b2)
        val rects = MidExpandVisualPolicy.badgeRects(480f, top, mid[3], ex.side, b1, b2)
        assertEquals(2, rects.size)
        assertTrue("배지 ① 이 레이어 안", rects[0][3] <= mid[3] + 0.01f && rects[0][1] > top + ConfusingRoadExpandPolicy.LABEL_BOTTOM_OFFSET)
        assertTrue("배지 ② 가 ① 위(겹침 0)", rects[1][3] < rects[0][1])
        assertTrue("배지 ② 라벨 아래", rects[1][1] > top + ConfusingRoadExpandPolicy.LABEL_BOTTOM_OFFSET)
        for (r in rects) assertTrue("배지 픽셀", greenPixels(bmp, r, 100) > 20)
        val lines = MidExpandVisualPolicy.summaryLines(ex)
        assertEquals("① 우측 출구", lines[0])
        assertEquals("② 좌회전", lines[1])
    }

    @Test
    fun render11Landscape480x380() {
        val now = System.currentTimeMillis()
        // 가로형 480×380 — 상단 0~48% 순검정 유지·3분할 겹침 0px·중앙 확장은 공간 부족으로 자동 미확장
        val st = baseState(now).copy(
            instruction = "우회전 — 계양대로", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            distToNextStep = 200.0, speed = 13.9f
        )
        val bmp = render(480, 380, st, "preview_11_landscape_normal_turn_480x380.png")
        assertTopBlack(bmp, "가로 회전")
        assertTrue("480×380 3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 0, false, batteryBottom = false))
        val stUnder = baseState(now).copy(
            instruction = "우측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", highwayGuideSide = "right",
            distToNextStep = 180.0, speed = 10.5f
        )
        val bmp2 = render(480, 380, stUnder, "preview_12_landscape_underpass_side_480x380.png")
        assertTopBlack(bmp2, "가로 지하차도 옆길")
        org.junit.Assert.assertFalse("가로형 중앙 확장 불가", HudRenderPolicy.confusingExpandHasNoOverlap(480f, 380f))
        assertTrue("가로 POV 도식 겹침 0px", HudRenderPolicy.povHasNoOverlap(480f, 380f, RightPovPolicy.KIND_UNDERPASS_SIDE))
    }

    @Test
    fun render10TopBlackVerifyImageAndReport() {
        val now = System.currentTimeMillis()
        val names = listOf(
            "preview_01_normal_turn_bold_right_480x640.png", "preview_02_normal_turn_bold_left_480x640.png",
            "preview_03_normal_turn_bold_uturn_480x640.png", "preview_05_underpass_side_right_480x640.png",
            "preview_06_underpass_side_left_480x640.png", "preview_07_underpass_compare_480x640.png",
            "preview_08_hwy_exit_ic_fork_480x640.png", "preview_09_exit_chain_left_480x640.png",
            "preview_11_landscape_normal_turn_480x380.png", "preview_12_landscape_underpass_side_480x380.png"
        )
        // 검증 이미지: 지하차도 옆길 우측 화면 위에 48% 경계선(자홍)·배터리 제외 코너(노랑)만 덧그린다
        val st = baseState(now).copy(
            instruction = "우측 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", highwayGuideSide = "right",
            distToNextStep = 180.0, speed = 10.5f
        )
        val src = renderBitmap(480, 640, st)
        val limit = (640 * ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        val marked = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(marked)
        val p = Paint().apply { color = Color.MAGENTA; strokeWidth = 2f; style = Paint.Style.STROKE }
        c.drawLine(0f, limit.toFloat(), 480f, limit.toFloat(), p)
        val bp = Paint().apply { color = Color.YELLOW; strokeWidth = 2f; style = Paint.Style.STROKE }
        c.drawRect(480f - 130f, 0f, 479f, 58f, bp)
        savePng(marked, "preview_10_top_black_verify_480x640.png")

        val report = buildString {
            append("Balni 내비 v1.01 — 상단 0~48% 순검정 검증 리포트 (HudView.onDraw 480×640)\n")
            append("기준: y = 0..").append(limit - 1).append("px (PURE_BLACK_TOP_FRACTION=")
            append(ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).append("), 배터리 코너 x=350..479·y=0..58 제외\n\n")
            for (f in names) {
                val file = File("$outDir/$f")
                if (!file.exists() || file.length() <= 1000) {
                    val st0 = buildState(f, now) ?: error("상태 없음: $f")
                    savePng(renderBitmap(480, if (f.contains("480x380")) 380 else 640, st0), f)
                }
                assertTrue("렌더 파일 $f", file.exists() && file.length() > 1000)
                val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                val ratio = topBlackRatio(bmp)
                assertEquals("$f 상단 0~48% 순검정", 1.0, ratio, 0.0001)
                assertEquals("$f 켜진 픽셀 0", 0, topLitPixels(bmp))
                append(f).append(" : ").append(String.format(Locale.US, "%.2f%%", ratio * 100.0))
                    .append(" pure black (lit pixels 0)\n")
            }
            append("\npreview_10_top_black_verify_480x640.png : 48% 경계선(자홍) · 배터리 제외 코너(노랑) 표시\n")
            append("RESULT: 100.00% (켜진 픽셀 0)\n")
        }
        val reportFile = File("$outDir/top_black_verify.txt")
        reportFile.parentFile?.mkdirs()
        reportFile.writeText(report, Charsets.UTF_8)
        assertTrue(report.contains("100.00%"))
        assertEquals("검증 이미지도 상단 순검정", 1.0, topBlackRatio(src), 0.0001)
    }
}
