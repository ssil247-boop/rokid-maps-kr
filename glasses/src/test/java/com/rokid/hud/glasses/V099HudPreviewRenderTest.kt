package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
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

/**
 * v0.99 (versionCode 105) 실제 `HudView.onDraw` PNG 5장. 산출물 `/workspace/downloads/balni_v0_99/`:
 *  1. `preview_01_exit_then_left_fixed_480x640.png`  — #1 출구→좌회전 라벨 박스 겹침 0px (상단 0~48% 순검정)
 *  2. `preview_02_underpass_side_right_480x640.png`  — #11 지하차도 옆길(우): 아치 안 화살표 0, 중앙→우측 곡선 화살표
 *  3. `preview_03_underpass_side_left_480x640.png`   — #11 지하차도 옆길(좌): 좌우 대칭 곡선 화살표
 *  4. `preview_04_underpass_compare_480x640.png`     — #11 비교 도식: 몸통 안 직진 화살표 제거(흐린 실루엣 + X) + 곡선 화살표
 *  5. `preview_05_hwy_exit_area_first_480x640.png`   — #9 부평IC 출구 · 계양 방향(계양경찰서 미사용)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V099HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_99"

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
        for (y in y0..y1) for (x in x0..x1) { val g = Color.green(bmp.getPixel(x, y)); if (g > m) m = g }
        return m
    }

    private fun topBlackRatio(bmp: Bitmap, state: HudState): Double {
        val limit = (bmp.height * ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        val bx0 = bmp.width - 130
        val bx1 = bmp.width - 1
        val by0 = 0
        val by1 = 58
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
        assertTrue("확장 레이어 픽셀 ${greenPixels(bmp, mid, 100)}", greenPixels(bmp, mid, 100) > 600)
        val bandTop = HudRenderPolicy.tripleBandTop(480f, 640f)
        assertTrue(mid[3] <= bandTop + 0.01f)
        assertTrue("3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
    }

    @Test
    fun render01ExitThenLeftFixed() {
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
        val bmp = render(480, 640, st, "HUD_V099_CHAIN_OUT", "preview_01_exit_then_left_fixed_480x640.png")
        assertExpanded(bmp, st)
        // #1: 라벨 박스(중심 y = top+13, 높이 24 → top+1..top+25) 와 곡선 겹침 0px —
        //     확장 상단 띠(top .. top+33)에서 라벨 박스 x 범위 밖에 켜진 초록 픽셀이 하나도 없어야 한다.
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val top = mid[1]
        val label = "부평IC 출구 → 곧 좌회전"
        val p = Paint().apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 15.5f }
        val tw = p.measureText(label)
        val lcx = 480f * 0.67f
        val boxL = (lcx - tw / 2f - 12f).coerceAtLeast(4f) - 16f
        val boxR = (lcx + tw / 2f + 12f).coerceAtMost(480f - 4f) + 16f
        // 라벨 박스 아래쪽 끝(top+25)까지 — 이 띠에서 라벨 박스 밖에 켜진 초록 픽셀은 0 (겹침 0px)
        val labelBottom = (top + ConfusingRoadExpandPolicy.LABEL_BOTTOM_OFFSET).toInt()
        var outside = 0
        for (y in top.toInt()..labelBottom) for (x in 0 until 480) {
            if (x in boxL.toInt()..boxR.toInt()) continue
            if (Color.green(bmp.getPixel(x, y)) >= 60) outside++
        }
        assertEquals("라벨 박스 밖 곡선 침범 픽셀 0 (겹침 0px)", 0, outside)
        // 곡선(굵은 초록)의 가장 윗줄은 라벨 박스 아래쪽 끝(345) 보다 아래에서 시작한다
        var firstCurveY = -1
        outer@ for (y in (labelBottom + 1)..(labelBottom + 40)) {
            for (x in 0 until 480) {
                if (x in boxL.toInt()..boxR.toInt()) continue
                if (Color.green(bmp.getPixel(x, y)) >= 180) { firstCurveY = y; break@outer }
            }
        }
        assertTrue("곡선 최상단 y=$firstCurveY > 라벨 박스 하단 $labelBottom", firstCurveY > labelBottom)
        // 곡선은 라벨 박스 아래에서 충분히 그려진다
        val curveZone = floatArrayOf(mid[0], (labelBottom + 1).toFloat(), mid[2], mid[3])
        assertTrue("곡선 픽셀 ${greenPixels(bmp, curveZone, 180)}", greenPixels(bmp, curveZone, 180) > 300)
        // 라벨 박스 자체가 확장 상단(0.50h) 안에 들어온다
        assertTrue("라벨 박스 상단이 0.50h 이상", top + ConfusingRoadExpandPolicy.LABEL_CENTER_OFFSET - 12f >= 640f * 0.50f - 0.01f)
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
        assertTrue("underpass_side 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE && ex.side == 1)
        val bmp = render(480, 640, st, "HUD_V099_UNDER_R_OUT", "preview_02_underpass_side_right_480x640.png")
        assertExpanded(bmp, st)
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val top = mid[1]
        // PovBox 매핑(로컬 220×100, topInset 12): s≈1.027, ox≈127
        val s = 1.027f; val ox = 127f
        // 아치 안쪽(로컬 x 20..70 = 픽셀 148..199)은 흐린 실루엣만 — 밝은 진행 화살표가 아치 안에 없다
        val archInner = floatArrayOf(ox + 20f * s, top + 20f * s, ox + 70f * s, top + 92f * s)
        assertTrue("아치 안쪽 흐린 실루엣 ${greenPixels(bmp, archInner, 60)}", greenPixels(bmp, archInner, 60) > 20)
        assertTrue("아치 안 진행 화살표 0(최대 G ${maxGreenIn(bmp, archInner)})", maxGreenIn(bmp, archInner) < 200)
        // 중앙(지하차도 방향) 수직 상승 출발 — 로컬 x≈88(픽셀 ox+88*s≈217) 아래~중간에 밝은 화살표
        val startCol = floatArrayOf(ox + 78f * s, top + 55f * s, ox + 98f * s, mid[3] - 3f)
        assertTrue("중앙 출발 밝은 화살표 ${greenPixels(bmp, startCol, 200)}", greenPixels(bmp, startCol, 200) > 20)
        // 우측 옆길로 휘어 올라간다 — 오른쪽 절반(local x > 130)에 밝은 픽셀
        val rightHalf = floatArrayOf(ox + 130f * s, top + 10f * s, mid[2], mid[3])
        assertTrue("우측 곡선 밝은 픽셀 ${greenPixels(bmp, rightHalf, 200)}", greenPixels(bmp, rightHalf, 200) > 80)
        val leftHalf = floatArrayOf(mid[0], mid[1], 240f, mid[3])
        assertTrue("우측 옆길은 오른쪽이 더 밝다", greenPixels(bmp, rightHalf, 200) > greenPixels(bmp, leftHalf, 200))
    }

    @Test
    fun render03UnderpassSideLeft() {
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
        val bmp = render(480, 640, st, "HUD_V099_UNDER_L_OUT", "preview_03_underpass_side_left_480x640.png")
        assertExpanded(bmp, st)
        val mid = HudRenderPolicy.confusingExpandRect(480f, 640f)
        val leftHalf = floatArrayOf(mid[0], mid[1], 240f, mid[3])
        val rightHalf = floatArrayOf(240f, mid[1], mid[2], mid[3])
        assertTrue("좌측 옆길은 왼쪽이 더 밝다", greenPixels(bmp, leftHalf, 200) > greenPixels(bmp, rightHalf, 200))
        assertTrue("좌측 곡선 밝은 픽셀 ${greenPixels(bmp, leftHalf, 200)}", greenPixels(bmp, leftHalf, 200) > 150)
    }

    @Test
    fun render04UnderpassCompare() {
        val now = System.currentTimeMillis()
        // v5ExtrasEnabled=false → POV·중앙 확장 없이 교차로 비교 도식(하단 3분할 안내 칸)을 직접 그린다
        val st = baseState(now).copy(
            instruction = "우측 지상 옆길 — 계양지하차도", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "side", underpassName = "계양지하차도", v5ExtrasEnabled = false,
            distToNextStep = 120.0
        )
        val kind = HudRenderPolicy.tripleJunctionCompareKind(
            st.underpass, st.structureKind, "straight", st.instruction, st.highwayGuideKind
        )
        assertEquals(com.rokid.hud.shared.guide.JunctionComparePolicy.KIND_UNDERPASS_SPLIT, kind)
        val bmp = render(480, 640, st, "HUD_V099_UNDER_CMP_OUT", "preview_04_underpass_compare_480x640.png")
        val cmp = HudRenderPolicy.tripleJunctionCompareRect(480f, 640f, false)
        assertTrue("비교 도식 픽셀 ${greenPixels(bmp, cmp, 40)}", greenPixels(bmp, cmp, 40) > 200)
        // 왼쪽 지하차도 몸통(비진행)은 흐린 실루엣 + X 컷아웃만 — 몸통 안쪽 위(아치 방향)에 밝은 진행 화살표 0개.
        // (v0.99 #11: 화살표는 몸통 중앙 아래에서 수직 출발해 곡선으로 옆길로 빠져나간다 — 위쪽 몸통 안에는 없다)
        val cx = (cmp[0] + cmp[2]) / 2f
        val top = cmp[1] + 2f
        val bottom = cmp[3] - 9f
        val ux = cx - 30f
        val upperBody = floatArrayOf(ux - 14f, top + 6f, ux + 14f, top + 6f + (bottom - top) * 0.25f)
        assertEquals("지하차도 몸통 위쪽 안 밝은 진행 화살표 0개(최대 G ${maxGreenIn(bmp, upperBody)})", 0, greenPixels(bmp, upperBody, 200))
        // 우측 옆길(우리 경로)은 밝은 곡선 화살표 — 밝은 픽셀이 있다
        val ourZone = floatArrayOf(cx - 4f, cmp[1], cmp[2], cmp[3] - 4f)
        assertTrue("옆길 곡선 화살표 밝은 픽셀 ${greenPixels(bmp, ourZone, 200)}", greenPixels(bmp, ourZone, 200) > 20)
        // 상단 0~48% 는 순검정 유지
        assertEquals("상단 0~48% 순검정", 1.0, topBlackRatio(bmp, st), 0.0001)
    }

    @Test
    fun render05HwyExitAreaFirst() {
        val now = System.currentTimeMillis()
        // #9 실주행 제보 재현: 부평IC 출구 — 공식 방면 `계양`, 시설 POI `계양경찰서` 가 랜드마크로 잡혀도 계양 방향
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
        // 음성 방면도 같은 SSOT — 계양
        assertEquals("계양", StepVoiceProbe.directionName(st.instruction, st.maneuver, st.landmark, st.destName))
        val bmp = render(480, 640, st, "HUD_V099_HWY_EXIT_OUT", "preview_05_hwy_exit_area_first_480x640.png")
        assertTrue("녹색 픽셀", greenPixels(bmp, floatArrayOf(0f, 320f, 480f, 640f), 60) > 500)
        assertEquals("상단 0~48% 순검정", 1.0, topBlackRatio(bmp, st), 0.0001)
        // IC/JC 중앙 확장이 켜진다(부평IC 출구, 480m)
        val ex = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            instruction = "부평IC 출구 우회전", maneuver = "ramp", distToNextStep = 480.0, speedKmh = 22.2 * 3.6
        )
        assertTrue("IC 분기 확장", ex != null && ex.kind == ConfusingRoadExpandPolicy.KIND_IC_FORK)
        assertEquals("부평IC", ex!!.exitName)
    }

    /** phone 모듈 접근 없이 같은 shared SSOT 를 호출한다. */
    private object StepVoiceProbe {
        fun directionName(instruction: String, maneuver: String, landmark: String, destName: String): String =
            TurnDirectionLabelPolicy.nameOnly(
                TurnDirectionLabelPolicy.chooseDirectionName(
                    instruction = instruction, landmark = landmark, destName = destName,
                    isHighwayExit = TurnDirectionLabelPolicy.isHighwayExitContext(instruction, maneuver)
                )
            )
    }
}
