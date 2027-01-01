package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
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
 * v0.96 (versionCode 102) 실제 `HudView.onDraw` 정지 이미지 5장 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_96/`:
 *  1. `preview_01_left_turn_480x640.png`            — 짧은 3차로 스트립 + 교차로 `+` + 굵은 좌회전 곡선 화살표 + 신도시 `청라`
 *  2. `preview_02_right_turn_480x640.png`           — 짧은 3차로 스트립 + 교차로 `+` + 굵은 우회전 곡선 화살표 + 신도시 `루원시티`
 *  3. `preview_03_uturn_return_lane_480x640.png`    — 단일 연속 Path 유턴 아치 + 왼쪽 중앙선·반대 차로(복귀 공간)
 *  4. `preview_04_reverse_landmark_guard_480x640.png` — `계양구청 사거리` 반대 방향: 역방향 랜드마크(계양구청) 제외, 도로명 `계양대로` 표출
 *  5. `preview_05_landscape_480x380.png`            — 가로형 480×380 · 상단 100% 순검정 · 겹침 0px
 * 시뮬레이션 영상(MP4)은 만들지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V096HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_96"

    private fun baseState(now: Long): HudState {
        val lat = 37.5313
        val lng = 126.7337
        return HudState(
            latitude = lat, longitude = lng, bearing = 90f, speed = 12.5f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat, lng + 0.0008),
                Waypoint(lat, lng + 0.0016)
            ),
            instruction = "좌회전 — 봉오대로",
            distToNextStep = 80.0,
            etaMinutes = 9,
            maneuver = "left",
            stateManeuver = "left",
            rawManeuver = "left",
            laneTurns = "L,S,S", lanePublic = true,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 86, batteryUpdatedAtMs = now,
            phoneBatteryPct = 78, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "봉오대로",
            nextTurnManeuver = "", nextTurnDistM = -1,
            eyeMode = 0,
            perspectiveLaneAuto = true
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
        for (y in 0 until bandTop) for (x in 0 until bmp.width) {
            if (x in bx0..bx1 && y in by0..by1) continue
            total++
            if ((bmp.getPixel(x, y) and 0x00FFFFFF) != 0) lit++
        }
        val blackRatio = (total - lit).toFloat() / total.coerceAtLeast(1)
        assertEquals("상단 순검정 비율 ${"%.4f".format(blackRatio)} (켜진 픽셀 $lit)", 1.0, blackRatio.toDouble(), 0.0001)
    }

    // ── 1. 좌회전 — 짧은 3차로 + 교차로 + + 굵은 좌회전 곡선 화살표 + 신도시 청라 ─────────

    @Test
    fun render01LeftTurnNewTown() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "좌회전 — 봉오대로", maneuver = "left", stateManeuver = "left", rawManeuver = "left",
            roadName = "봉오대로", destName = "인천 서구 청라동",
            lanePublic = true, laneTurns = "L,S,S", laneDestinations = "청라|검단|계양",
            distToNextStep = 80.0, speed = 12.5f
        )
        // 진출 방위·신도시 SSOT: OSM destination:lanes 실값(청라)이 도로명(봉오대로)보다 먼저
        val dir = TurnDirectionLabelPolicy.screenLabel(
            st.instruction, st.roadName, null, st.destName, st.latitude, st.longitude,
            extraNames = st.laneDestinations
        )
        assertTrue("신도시 우선: $dir", dir.startsWith("청라"))
        assertFalse("도로명이 먼저 나오면 안 된다: $dir", dir.contains("봉오대로"))
        // lanePublic 교차로의 단일 좌회전 차로에서도 compact 활성
        assertTrue(PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "L,S,S", maneuver = "left",
            distToNextStep = 80.0, speedKmh = 45.0
        ))
        val spec = PerspectiveLanePolicy.buildLaneSpec(true, st.laneTurns, "left", st.laneDestinations)
        assertTrue(spec.compact)
        assertEquals("L", spec.arrowCode)
        assertEquals("left", spec.cardManeuver)
        val bmp = render(480, 640, st, "HUD_V096_LEFT_OUT", "preview_01_left_turn_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        val rh = road[3] - road[1]
        // 하단 짧은 스트립은 밝은 리본으로 채워진다
        val lower = floatArrayOf(road[0], road[1] + rh * 0.58f, road[2], road[3])
        assertTrue("짧은 3차로 스트립 픽셀 ${greenPixels(bmp, lower, 120)}", greenPixels(bmp, lower, 120) > 400)
        // 위쪽 절반(압축으로 비워진 구간)은 아래보다 드물게 켜진다 — 긴 직진 사다리꼴이 아니다
        val upper = floatArrayOf(road[0], road[1], road[2], road[1] + rh * 0.28f)
        assertTrue(
            "짧은 차선 상단 비움(상단 ${greenPixels(bmp, upper, 100)} < 하단 ${greenPixels(bmp, lower, 100)})",
            greenPixels(bmp, upper, 100) < greenPixels(bmp, lower, 100)
        )
        // 굵은 좌회전 곡선 화살표가 교차로 왼쪽 출구로 나간다(밝은 초록 >= 220)
        val exit = floatArrayOf(road[0] - 2f, road[1] + rh * 0.38f - 22f, road[0] + 34f, road[1] + rh * 0.38f + 14f)
        assertTrue("좌회전 출구 화살표 픽셀 ${greenPixels(bmp, exit, 200)}", greenPixels(bmp, exit, 200) > 30)
        // 교차로 가로 도로 2줄(십자 +)이 그려졌다 — 도로 상자 안 중간 높이 좌우로 선이 있다
        val crossLine = floatArrayOf(road[0] + 60f, road[1] + rh * 0.38f - 26f, road[2] - 60f, road[1] + rh * 0.38f + 26f)
        assertTrue("교차로 도식 픽셀 ${greenPixels(bmp, crossLine, 110)}", greenPixels(bmp, crossLine, 110) > 60)
    }

    // ── 2. 우회전 — 짧은 3차로 + 교차로 + + 굵은 우회전 곡선 화살표 + 신도시 루원시티 ─────

    @Test
    fun render02RightTurnNewTown() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우회전 — 루원시티 방면", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            roadName = "가정로", destName = "인천 서구 가정동",
            lanePublic = true, laneTurns = "S,S,R", laneDestinations = "",
            distToNextStep = 70.0, speed = 11f
        )
        val dir = TurnDirectionLabelPolicy.screenLabel(st.instruction, st.roadName, null, st.destName, st.latitude, st.longitude)
        assertEquals("루원시티 방향", dir)
        val spec = PerspectiveLanePolicy.buildLaneSpec(true, st.laneTurns, "right", st.laneDestinations)
        assertTrue(spec.compact)
        assertEquals("R", spec.arrowCode)
        assertEquals("right", spec.cardManeuver)
        assertEquals(2, spec.ribbonIndex)
        val bmp = render(480, 640, st, "HUD_V096_RIGHT_OUT", "preview_02_right_turn_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        val rh = road[3] - road[1]
        val lower = floatArrayOf(road[0], road[1] + rh * 0.58f, road[2], road[3])
        assertTrue("짧은 3차로 스트립 픽셀 ${greenPixels(bmp, lower, 120)}", greenPixels(bmp, lower, 120) > 400)
        val upper = floatArrayOf(road[0], road[1], road[2], road[1] + rh * 0.28f)
        assertTrue(
            "짧은 차선 상단 비움(상단 ${greenPixels(bmp, upper, 100)} < 하단 ${greenPixels(bmp, lower, 100)})",
            greenPixels(bmp, upper, 100) < greenPixels(bmp, lower, 100)
        )
        // 굵은 우회전 곡선 화살표가 교차로 오른쪽 출구로 나간다
        val exit = floatArrayOf(road[2] - 34f, road[1] + rh * 0.38f - 22f, road[2] + 2f, road[1] + rh * 0.38f + 14f)
        assertTrue("우회전 출구 화살표 픽셀 ${greenPixels(bmp, exit, 200)}", greenPixels(bmp, exit, 200) > 30)
    }

    // ── 3. 유턴 — 단일 연속 Path + 왼쪽 중앙선·반대 차로 복귀 공간 ────────────────────────

    @Test
    fun render03UturnReturnLane() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "유턴 — 봉오대로", maneuver = "uturn", stateManeuver = "uturn", rawManeuver = "uturn",
            roadName = "봉오대로", destName = "",
            lanePublic = true, laneTurns = "U,S,S", laneDestinations = "",
            distToNextStep = 60.0, speed = 8f
        )
        val spec = PerspectiveLanePolicy.buildLaneSpec(true, st.laneTurns, "uturn", st.laneDestinations)
        assertTrue("유턴도 compact", spec.compact)
        assertEquals("U", spec.arrowCode)
        assertEquals("uturn", spec.cardManeuver)
        assertEquals(0, spec.ribbonIndex)
        val bmp = render(480, 640, st, "HUD_V096_UTURN_OUT", "preview_03_uturn_return_lane_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        val l = road[0]; val rt = road[2]; val top = road[1]; val bottom = road[3]
        val rw = rt - l; val rh = bottom - top
        val cx = (l + rt) / 2f
        val laneW = minOf(rw / 4.7f, 42f)
        // 왼쪽 반대 차로(복귀 공간): ya 아래쪽 왼쪽 영역에 밝은 화살표가 내려온다
        val returnLane = floatArrayOf(cx - 3.2f * laneW, top + rh * 0.45f, cx - 1.9f * laneW, bottom - 4f)
        assertTrue("유턴 복귀 차로 화살표 픽셀 ${greenPixels(bmp, returnLane, 200)}", greenPixels(bmp, returnLane, 200) > 30)
        // 아치 꼭대기(위쪽 영역)에 곡선이 있다
        val arch = floatArrayOf(cx - 3.2f * laneW, top, cx + 0.5f * laneW, top + rh * 0.30f)
        assertTrue("유턴 아치 픽셀 ${greenPixels(bmp, arch, 200)}", greenPixels(bmp, arch, 200) > 30)
        // 진입 차로(추천 1차로) 세로 화살표가 교차로까지 올라간다
        val approach = floatArrayOf(cx - 1.6f * laneW, top + rh * 0.30f, cx - 0.7f * laneW, bottom - 10f)
        assertTrue("유턴 진입 화살표 픽셀 ${greenPixels(bmp, approach, 200)}", greenPixels(bmp, approach, 200) > 30)
        // 중앙선·반대 차로 외곽선이 왼쪽에 그려진다(진한 초록 실선)
        val median = floatArrayOf(cx - 1.9f * laneW, top + rh * 0.45f, cx - 1.2f * laneW, bottom - 20f)
        assertTrue("중앙선·반대 차로 픽셀 ${greenPixels(bmp, median, 90)}", greenPixels(bmp, median, 90) > 25)
        // 단일 연속 Path — 소스에 아치 cubicTo 한 번 + drawPath 한 번
        val viewSrc = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(viewSrc.contains("cubicTo(sx, apexY, ox, apexY, ox, crossY)"))
        assertTrue(viewSrc.contains("private fun drawCompactTurnLane("))
        assertTrue(viewSrc.contains("private fun drawCompactArrowHead("))
    }

    // ── 4. 계양구청 사거리 반대 방향 — 역방향 랜드마크 제외 표출 ────────────────────────

    @Test
    fun render04ReverseLandmarkGuard() {
        val now = System.currentTimeMillis()
        val jLat = 37.5373; val jLng = 126.7376
        val lmBearing = OutgoingDirectionGuardPolicy.bearingDeg(jLat, jLng, 37.5373, 126.7389) // 동쪽 계양구청
        // 서쪽으로 진출(|Δ| = 180°) → 계양구청은 역방향 랜드마크라 탈락, 도로명 계양대로가 표출
        val label = TurnDirectionLabelPolicy.screenLabel(
            "좌회전 — 계양구청 사거리", "계양대로", "계양구청", null, jLat, jLng,
            outgoingBearingDeg = 270.0, landmarkBearingDeg = lmBearing
        )
        assertEquals("계양대로 방향", label)
        assertFalse(label.contains("계양구청"))
        // 폰이 건너 보내는 값처럼 역방향 랜드마크는 state.landmark 에서 이미 빠졌다
        val st = baseState(now).copy(
            instruction = "좌회전 — 계양구청 사거리", maneuver = "left", stateManeuver = "left", rawManeuver = "left",
            roadName = "계양대로", landmark = "", destName = "",
            lanePublic = true, laneTurns = "L,S,S", laneDestinations = "",
            latitude = jLat, longitude = jLng, distToNextStep = 75.0, speed = 11f
        )
        val bmp = render(480, 640, st, "HUD_V096_REVERSE_OUT", "preview_04_reverse_landmark_guard_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        // 도로명이 표출되고 역방향 랜드마크·사거리명은 방면 라벨에 없다
        val shown = TurnDirectionLabelPolicy.screenLabel(
            st.instruction, st.roadName, st.landmark, st.destName, st.latitude, st.longitude,
            outgoingBearingDeg = 270.0, landmarkBearingDeg = lmBearing
        )
        assertFalse("계양구청 잔존: $shown", shown.contains("계양구청"))
        assertFalse("사거리명이 방면으로 새지 않음: $shown", shown.contains("사거리"))
        assertTrue("도로명 표출: $shown", shown.contains("계양대로"))
        // 반대(동쪽)로 진출하면 같은 랜드마크가 검증되어 표출된다
        val forward = TurnDirectionLabelPolicy.screenLabel(
            "좌회전 — 계양구청 사거리", "계양대로", "계양구청", null, jLat, jLng,
            outgoingBearingDeg = 90.0, landmarkBearingDeg = lmBearing
        )
        assertEquals("계양구청 방향", forward)
    }

    // ── 5. 가로형 480×380 — 상단 100% 순검정 · 겹침 0px ────────────────────────────────

    @Test
    fun render05Landscape() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우회전 — 루원시티 방면", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            roadName = "가정로", destName = "인천 서구 가정동",
            lanePublic = true, laneTurns = "S,S,R", laneDestinations = "",
            distToNextStep = 70.0, speed = 11f
        )
        val bmp = render(480, 380, st, "HUD_V096_LAND_OUT", "preview_05_landscape_480x380.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 700)
        assertTopPureBlack(bmp, st)
        assertTrue("480×380 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 380f, false))
        assertTrue("480×380 3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 0, false, batteryBottom = false))
        val road = HudRenderPolicy.perspRoadRect(480f, 380f)
        assertTrue("가로형 도로 상자는 하단 띠 안", road[1] >= HudRenderPolicy.tripleBandTop(480f, 380f) - 0.01f)
        assertTrue("가로형 도로 픽셀 ${greenPixels(bmp, road, 120)}", greenPixels(bmp, road, 120) > 400)
    }

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }
}
