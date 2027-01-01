package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.ApartmentPoiPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.protocol.LandmarkItem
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
 * v0.97 (versionCode 103) 실제 `HudView.onDraw` 정지 이미지 5장 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_97/`:
 *  1. `preview_01_left_turn_apartment_480x640.png` — 좌회전 단일 베지어 곡선 + 화살촉 + 아파트 칩 2개(축약 이름)
 *  2. `preview_02_right_turn_480x640.png`          — 우회전 단일 베지어 곡선(좌회전 좌우 대칭) + 아파트 칩
 *  3. `preview_03_uturn_return_lane_480x640.png`   — 유턴 단일 연속 Path 아치 + 반대 차로 복귀 + 아파트 칩
 *  4. `preview_04_lane_box_clean_480x640.png`      — 초록 강조 차선 박스 안 중복 `|` 막대 0 · 깔끔한 검정 화살표 1개
 *  5. `preview_05_landscape_480x380.png`           — 가로형 480×380 · 상단 100% 순검정 · 아파트 칩 겹침 0
 * 시뮬레이션 영상(MP4)은 만들지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V097HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_97"

    private fun apartmentLandmarks(lat: Double, lng: Double): List<LandmarkItem> = listOf(
        LandmarkItem(lat + 0.0010, lng + 0.0004, "가정동한신휴플러스", "apartment"),
        LandmarkItem(lat + 0.0016, lng - 0.0005, "계양산반도유보라", "apartment"),
        LandmarkItem(lat + 0.0008, lng + 0.0001, "인천 계양경찰서", "police")
    )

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
            perspectiveLaneAuto = true,
            landmarks = apartmentLandmarks(lat, lng)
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
        val outPath = System.getenv(envKey) ?: (if (defaultName.startsWith("/")) defaultName else "$outDir/$defaultName")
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

    // ── 1. 좌회전 — 부드러운 단일 베지어 곡선 + 아파트 칩 2개 ──────────────────────────

    @Test
    fun render01LeftTurnApartment() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "좌회전 — 봉오대로", maneuver = "left", stateManeuver = "left", rawManeuver = "left",
            roadName = "봉오대로", destName = "인천 서구 청라동",
            lanePublic = true, laneTurns = "L,S,S", laneDestinations = "청라|검단|계양",
            distToNextStep = 80.0, speed = 12.5f
        )
        val spec = PerspectiveLanePolicy.buildLaneSpec(true, st.laneTurns, "left", st.laneDestinations)
        assertTrue(spec.compact)
        assertEquals("L", spec.arrowCode)
        val bmp = render(480, 640, st, "HUD_V097_LEFT_OUT", "preview_01_left_turn_apartment_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        assertTrue("아파트 칩 겹침 0px", HudRenderPolicy.apartmentHudHasNoOverlap(480f, 640f, false))
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        val rh = road[3] - road[1]
        // 굵은 좌회전 곡선 화살표가 교차로 왼쪽 출구로 나간다(밝은 초록 >= 220)
        val exit = floatArrayOf(road[0] - 2f, road[1] + rh * 0.38f - 22f, road[0] + 34f, road[1] + rh * 0.38f + 14f)
        assertTrue("좌회전 출구 화살표 픽셀 ${greenPixels(bmp, exit, 200)}", greenPixels(bmp, exit, 200) > 30)
        // 곡선 줄기가 위쪽 수직 구간에서 부드럽게 휘어 출구로 이어진다 — 중간 구간에도 밝은 픽셀
        val midCurve = floatArrayOf(road[0] + 8f, road[1] + rh * 0.44f, road[0] + 60f, road[1] + rh * 0.66f)
        assertTrue("좌회전 곡선 중간 픽셀 ${greenPixels(bmp, midCurve, 200)}", greenPixels(bmp, midCurve, 200) > 40)
        // 하단 초록 강조 차선 박스 — 깔끔한 검정 화살표 1개
        val laneW = minOf((road[2] - road[0]) / 4.1f, 48f)
        val cx = (road[0] + road[2]) / 2f
        val stripH = rh * 0.30f
        val stripTop = road[3] - stripH
        // v0.97: 스트립 꼭대기 바로 아래(박스 위쪽 띠)에는 중복 `|` 세로 막대가 없어야 한다 — 검정 픽셀 0
        //  (박스 사다리꼴 안쪽만 검사 — 위쪽은 좁아진다)
        val probeY = (stripTop + 3f).toInt()
        val tProbe = 3f / stripH
        val bxL = cx - 1.5f * laneW; val bxR = cx - 0.5f * laneW
        val txL = cx - 1.5f * laneW * 0.88f; val txR = cx - 0.5f * laneW * 0.88f
        val probeX0 = (txL + (bxL - txL) * tProbe).toInt() + 4
        val probeX1 = (txR + (bxR - txR) * tProbe).toInt() - 4
        var blackInTop = 0
        for (x in probeX0..probeX1) if (Color.green(bmp.getPixel(x, probeY)) < 150) blackInTop++
        assertEquals("강조 차선 박스 위쪽에 중복 막대 없음(검정 픽셀 $blackInTop)", 0, blackInTop)
        // 검정 화살표가 박스 중앙에 있다
        val boxRect = floatArrayOf(cx - 1.5f * laneW + 4f, stripTop + stripH * 0.15f, cx - 0.5f * laneW - 4f, road[3] - 3f)
        var blackArrow = 0
        for (y in boxRect[1].toInt()..boxRect[3].toInt()) for (x in boxRect[0].toInt()..boxRect[2].toInt()) {
            if (Color.green(bmp.getPixel(x, y)) < 60) blackArrow++
        }
        assertTrue("강조 박스 안 검정 화살표 픽셀 $blackArrow", blackArrow > 20)
        // 아파트 칩 2줄 — 칩 자리에 밝은 초록 픽셀이 있다
        for (i in 0 until HudRenderPolicy.APARTMENT_HUD_MAX) {
            val r = HudRenderPolicy.apartmentHudRect(480f, 640f, i)
            assertTrue("아파트 칩[$i] 픽셀 ${greenPixels(bmp, r, 150)}", greenPixels(bmp, r, 150) > 25)
        }
        // 아파트가 없으면 칩 자리는 비어 있다
        val empty = render(480, 640, st.copy(landmarks = emptyList()), "HUD_V097_EMPTY_OUT", "/workspace/tmp/tmp_v097_empty.png")
        for (i in 0 until HudRenderPolicy.APARTMENT_HUD_MAX) {
            val r = HudRenderPolicy.apartmentHudRect(480f, 640f, i)
            assertEquals("아파트 없으면 칩[$i] 비움", 0, greenPixels(empty, r, 150))
        }
    }

    // ── 2. 우회전 — 좌회전 좌우 대칭 단일 베지어 곡선 ───────────────────────────────

    @Test
    fun render02RightTurn() {
        val now = System.currentTimeMillis()
        val st = baseState(now).copy(
            instruction = "우회전 — 루원시티 방면", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            roadName = "가정로", destName = "인천 서구 가정동",
            lanePublic = true, laneTurns = "S,S,R", laneDestinations = "",
            distToNextStep = 70.0, speed = 11f
        )
        val spec = PerspectiveLanePolicy.buildLaneSpec(true, st.laneTurns, "right", st.laneDestinations)
        assertTrue(spec.compact)
        assertEquals("R", spec.arrowCode)
        assertEquals(2, spec.ribbonIndex)
        val bmp = render(480, 640, st, "HUD_V097_RIGHT_OUT", "preview_02_right_turn_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        assertTrue("아파트 칩 겹침 0px", HudRenderPolicy.apartmentHudHasNoOverlap(480f, 640f, false))
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        val rh = road[3] - road[1]
        val exit = floatArrayOf(road[2] - 34f, road[1] + rh * 0.38f - 22f, road[2] + 2f, road[1] + rh * 0.38f + 14f)
        assertTrue("우회전 출구 화살표 픽셀 ${greenPixels(bmp, exit, 200)}", greenPixels(bmp, exit, 200) > 30)
        // 우회전 박스 — 3차로(오른쪽) 강조 박스 안 검정 화살표
        val laneW = minOf((road[2] - road[0]) / 4.1f, 48f)
        val cx = (road[0] + road[2]) / 2f
        val stripH = rh * 0.30f
        val stripTop = road[3] - stripH
        val boxRect = floatArrayOf(cx + 0.5f * laneW + 4f, stripTop + stripH * 0.15f, cx + 1.5f * laneW - 4f, road[3] - 3f)
        var blackArrow = 0
        for (y in boxRect[1].toInt()..boxRect[3].toInt()) for (x in boxRect[0].toInt()..boxRect[2].toInt()) {
            if (Color.green(bmp.getPixel(x, y)) < 60) blackArrow++
        }
        assertTrue("우회전 강조 박스 검정 화살표 픽셀 $blackArrow", blackArrow > 20)
    }

    // ── 3. 유턴 — 단일 연속 Path + 반대 차로 복귀 공간 + 아파트 칩 ─────────────────────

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
        assertEquals(0, spec.ribbonIndex)
        val bmp = render(480, 640, st, "HUD_V097_UTURN_OUT", "preview_03_uturn_return_lane_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        assertTrue("아파트 칩 겹침 0px(유턴 아치 포함)", HudRenderPolicy.apartmentHudHasNoOverlap(480f, 640f, false))
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        val l = road[0]; val rt = road[2]; val top = road[1]; val bottom = road[3]
        val rw = rt - l; val rh = bottom - top
        val cx = (l + rt) / 2f
        val laneW = minOf(rw / 4.7f, 42f)
        val returnLane = floatArrayOf(cx - 3.2f * laneW, top + rh * 0.45f, cx - 1.9f * laneW, bottom - 4f)
        assertTrue("유턴 복귀 차로 화살표 픽셀 ${greenPixels(bmp, returnLane, 200)}", greenPixels(bmp, returnLane, 200) > 30)
        val arch = floatArrayOf(cx - 3.2f * laneW, top, cx + 0.5f * laneW, top + rh * 0.30f)
        assertTrue("유턴 아치 픽셀 ${greenPixels(bmp, arch, 200)}", greenPixels(bmp, arch, 200) > 30)
        val approach = floatArrayOf(cx - 1.6f * laneW, top + rh * 0.30f, cx - 0.7f * laneW, bottom - 10f)
        assertTrue("유턴 진입 화살표 픽셀 ${greenPixels(bmp, approach, 200)}", greenPixels(bmp, approach, 200) > 30)
        // 소스 — 유턴 단일 연속 Path + 좌/우 단일 베지어 + 카드 아이콘 통일
        val viewSrc = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(viewSrc.contains("cubicTo(sx, apexY, ox, apexY, ox, crossY)"))
        assertTrue(viewSrc.contains("private fun drawCompactTurnLane("))
        assertTrue(viewSrc.contains("private fun drawSmoothArrowOnBox("))
        assertTrue(viewSrc.contains("private fun drawSmoothArrowFitted("))
        assertTrue(viewSrc.contains("SmoothTurnArrowPolicy.kindOf(spec.arrowCode)"))
        assertFalse("각진 직선+꺾인 큐빅 제거", viewSrc.contains("cubicTo(sx, crossY - crossHalfH * 1.25f"))
        assertFalse("중복 | 세로 막대 제거", viewSrc.contains("canvas.drawLine(glyphX, glyphY - 10f, sx, stripTop, blackStroke)"))
        // 아파트 칩은 compact 교차로에서만 그린다
        assertTrue(viewSrc.contains("if (spec.compact) drawPerspectiveApartmentChips(canvas, w, h)"))
        assertTrue(viewSrc.contains("ApartmentPoiPolicy.selectForHud("))
    }

    // ── 4. 초록 강조 차선 박스 깔끔 검정 화살표 (긴 아파트 이름 축약 포함) ────────────────

    @Test
    fun render04LaneBoxClean() {
        val now = System.currentTimeMillis()
        val base = baseState(now)
        val st = base.copy(
            instruction = "좌회전 — 계양대로", maneuver = "left", stateManeuver = "left", rawManeuver = "left",
            roadName = "계양대로", destName = "인천 계양구",
            lanePublic = true, laneTurns = "L,L,S", laneDestinations = "",
            distToNextStep = 75.0, speed = 11f,
            landmarks = listOf(
                LandmarkItem(base.latitude + 0.0010, base.longitude + 0.0004, "인천청라국제도시한화포레나아파트", "apartment"),
                LandmarkItem(base.latitude + 0.0015, base.longitude - 0.0004, "계양산반도유보라아이비파크아파트", "apartment")
            )
        )
        val chips = ApartmentPoiPolicy.selectForHud(st.landmarks, st.latitude, st.longitude)
        assertEquals(2, chips.size)
        for (c in chips) assertTrue("축약 이름 8자 이하: ${c.label}", c.label.length <= 8)
        val bmp = render(480, 640, st, "HUD_V097_CLEAN_OUT", "preview_04_lane_box_clean_480x640.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 900)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        assertTrue("아파트 칩 겹침 0px", HudRenderPolicy.apartmentHudHasNoOverlap(480f, 640f, false))
        // 칩 자리 안에 2줄 모두 초록 픽셀, 서로 겹치지 않는다
        for (i in 0 until HudRenderPolicy.APARTMENT_HUD_MAX) {
            val r = HudRenderPolicy.apartmentHudRect(480f, 640f, i)
            assertTrue("아파트 칩[$i] 픽셀 ${greenPixels(bmp, r, 150)}", greenPixels(bmp, r, 150) > 25)
        }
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
        val bmp = render(480, 380, st, "HUD_V097_LAND_OUT", "preview_05_landscape_480x380.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 700)
        assertTopPureBlack(bmp, st)
        assertTrue("480×380 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 380f, false))
        assertTrue("480×380 아파트 칩 겹침 0px", HudRenderPolicy.apartmentHudHasNoOverlap(480f, 380f, false))
        assertTrue("480×380 3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 0, false, batteryBottom = false))
        val road = HudRenderPolicy.perspRoadRect(480f, 380f)
        assertTrue("가로형 도로 상자는 하단 띠 안", road[1] >= HudRenderPolicy.tripleBandTop(480f, 380f) - 0.01f)
        assertTrue("가로형 도로 픽셀 ${greenPixels(bmp, road, 120)}", greenPixels(bmp, road, 120) > 400)
        for (i in 0 until HudRenderPolicy.APARTMENT_HUD_MAX) {
            val r = HudRenderPolicy.apartmentHudRect(480f, 380f, i)
            assertTrue("가로형 아파트 칩[$i] 픽셀 ${greenPixels(bmp, r, 150)}", greenPixels(bmp, r, 150) > 15)
        }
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
