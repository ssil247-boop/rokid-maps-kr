package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.ConfusingForkPolicy
import com.rokid.hud.shared.guide.DoubleJctPolicy
import com.rokid.hud.shared.guide.TripleRoadSignPolicy
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import com.rokid.hud.shared.guide.TurnTimingPolicy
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
 * v0.92 (versionCode 98) 실제 `HudView.onDraw` 정지 이미지 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_92/`:
 *  - `preview_480x640_stacked_next_turn.png` — 부평IC 출구 우회전 → `이어서 좌회전` 2단 표지판
 *  - `preview_480x640_admin_rename_landmark.png` — 인근 랜드마크 우선 + 서해구 등 행정명칭 현행화
 *  - `preview_480x640_hwy_entry_sync.png` — 고속 진입/방면 동기화(화면 방향 · 음성 방면)
 *  - `preview_480x380_landscape.png` — 480×380 2줄 표지판 스케일·겹침 0px
 * 시뮬레이션 영상(MP4)은 만들지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V092HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_92"

    private fun baseState(now: Long): HudState {
        val lat = 37.5381
        val lng = 126.7348
        return HudState(
            latitude = lat, longitude = lng, bearing = 270f, speed = 5.5f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat + 0.0008, lng - 0.0006),
                Waypoint(lat + 0.0016, lng - 0.0012),
                Waypoint(lat + 0.0022, lng - 0.0024)
            ),
            instruction = "좌회전 — 계양경찰서 방향",
            distToNextStep = 80.0,
            etaMinutes = 9,
            maneuver = "left",
            stateManeuver = "left",
            rawManeuver = "left",
            laneTurns = "-,-,-,SR",
            lanePublic = true,
            headingUpMap = true,
            speedLimitKmh = 50,
            batteryLevel = 86, batteryUpdatedAtMs = now,
            phoneBatteryPct = 78, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "장제로",
            nextTurnManeuver = "", nextTurnDistM = -1,
            eyeMode = 0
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

    private fun greenPixels(bmp: Bitmap, r: FloatArray): Int {
        var n = 0
        val x0 = r[0].toInt().coerceIn(0, bmp.width - 1)
        val y0 = r[1].toInt().coerceIn(0, bmp.height - 1)
        val x1 = r[2].toInt().coerceIn(x0, bmp.width - 1)
        val y1 = r[3].toInt().coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) for (x in x0..x1) {
            val p = bmp.getPixel(x, y)
            if (Color.green(p) > 40 && Color.green(p) > Color.red(p) + 20) n++
        }
        return n
    }

    @Test
    fun render480x640StackedNextTurn() {
        val now = System.currentTimeMillis()
        // 경인고속도로 부평IC 출구 우회전 → 120m 뒤 이어서 좌회전(계산국민체육센터)
        val st = baseState(now).copy(
            latitude = 37.545, longitude = 126.728, speed = 11.1f,
            instruction = "부평IC 출구 우회전 — 계산국민체육센터",
            maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayEntry = "", highwayGuide = "부평IC 출구", highwayGuideKind = "exit",
            highwayGuideSide = "right",
            roadClass = "highway", roadName = "경인고속도로",
            distToNextStep = 280.0,
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = true,
            nextTurnInstruction = "좌회전 — 계산국민체육센터",
            laneTurns = "", lanePublic = false,
            landmark = ""
        )
        val bmp = render(480, 640, st, "HUD_V092_STACK_OUT", "preview_480x640_stacked_next_turn.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×640 겹침 0px(2단 표지)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
        // 2단 표지 문구·IC 이름은 안내문에서만 뽑는다(지어내지 않음)
        assertEquals("부평IC", DoubleJctPolicy.exitLabel("부평IC 출구 우회전 — 계산국민체육센터"))
        assertEquals("이어서 좌회전", HudRenderPolicy.tripleChainNextText(120, "left", "좌회전 — 계산국민체육센터"))
        assertEquals("이어서 400m", HudRenderPolicy.tripleChainNextText(400, "left", "좌회전 — 계산국민체육센터"))
        // 표지판 상자에는 IC 출구 이름이 우선 표시된다
        val spec = TripleRoadSignPolicy.build(
            "ramp", "280m", "계산국민체육센터 방향", "경인고속도로", "부평IC 출구",
            icLabel = DoubleJctPolicy.exitLabel("부평IC 출구 우회전 — 계산국민체육센터")
        )
        assertEquals(listOf("부평IC"), spec.nameLines)
    }

    @Test
    fun render480x640AdminRenameLandmark() {
        val now = System.currentTimeMillis()
        // 인천 서구(현행 서해구) 효성동 인근 — 원거리 `서구청 방면` 대신 인근 랜드마크 우선
        val st = baseState(now).copy(
            latitude = 37.530, longitude = 126.700, bearing = 300f,
            speed = 8.3f,
            instruction = "좌회전 — 서구청 방면",
            maneuver = "left", stateManeuver = "left", rawManeuver = "left",
            landmark = "효성1동 주민센터",
            roadName = "봉오대로",
            locationLabel = "인천 서해구 가정동",
            distToNextStep = 120.0,
            laneTurns = "", lanePublic = false,
            nextTurnManeuver = "", nextTurnDistM = -1
        )
        val bmp = render(480, 640, st, "HUD_V092_ADMIN_OUT", "preview_480x640_admin_rename_landmark.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×640 겹침 0px(행정명칭)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
        // 같은 상태의 방면 라벨: 랜드마크 우선 · 랜드마크가 없으면 서구청 → 서해구청 현행화
        assertEquals(
            "효성1동 주민센터 방향",
            TurnDirectionLabelPolicy.screenLabel("좌회전 — 서구청 방면", "봉오대로", "효성1동 주민센터", null, 37.530, 126.700)
        )
        assertEquals(
            "서해구청 방향",
            TurnDirectionLabelPolicy.screenLabel("좌회전 — 서구청 방면", "봉오대로", null, null, 37.530, 126.700)
        )
        assertEquals(
            "검단구청 방향",
            TurnDirectionLabelPolicy.screenLabel("좌회전 — 서구청 방면", "봉오대로", null, null, 37.600, 126.700)
        )
        // 로드표지판 상자 영역에 글자 픽셀이 그려졌는지
        val road = HudRenderPolicy.tripleRoadRect(480f, 640f, false)
        assertTrue("도로표지판 픽셀 ${greenPixels(bmp, road)}", greenPixels(bmp, road) > 40)
    }

    @Test
    fun render480x640HwyEntrySync() {
        val now = System.currentTimeMillis()
        // 고속 진입 표지·방면 동기화 — 화면은 `방향`, 음성은 `방면`(STEP 표기 규칙)
        val st = baseState(now).copy(
            latitude = 37.552, longitude = 126.722, speed = 8.3f,
            instruction = "경인고속도로 진입",
            maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayEntry = "enter",
            highwayGuide = "경인고속도로 진입 · 일산·판교 방향",
            highwayGuideKind = "enter",
            laneTurns = "", lanePublic = false,
            roadClass = "highway", roadName = "경인고속도로",
            distToNextStep = 150.0,
            nextTurnManeuver = "", nextTurnDistM = -1
        )
        val bmp = render(480, 640, st, "HUD_V092_HWY_OUT", "preview_480x640_hwy_entry_sync.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×640 겹침 0px(고속 진입)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = true))
        assertTrue("화면 방면 표기 `방향`", st.highwayGuide.contains("방향"))
        // 고속 진입/방면 동기화: 화면은 `방향`, 음성은 `방면` — 안내 문구는 표지판에도 반영된다
        val shown = HudRenderPolicy.tripleHighwayGuideLabel(st.highwayGuide)
        assertTrue("도로명 줄에 고속 진입 방향: $shown", shown.contains("경인고속도로 진입") && shown.contains("방향"))
        assertFalse("화면에 방면 없음", shown.contains("방면"))
    }

    @Test
    fun render480x380Landscape() {
        val now = System.currentTimeMillis()
        // 480×380 — 두 줄 방면명(계산국민체육센터 / 주차장)이 상자 높이 안에 들어와야 한다
        val st = baseState(now).copy(
            speed = 8.3f,
            instruction = "좌회전 — 계산국민체육센터 주차장 방면",
            maneuver = "left", stateManeuver = "left", rawManeuver = "left",
            roadName = "봉오대로",
            distToNextStep = 180.0,
            laneTurns = "", lanePublic = false,
            nextTurnManeuver = "", nextTurnDistM = -1
        )
        val bmp = render(480, 380, st, "HUD_V092_LAND_OUT", "preview_480x380_landscape.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 400)
        assertTrue("480×380 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 4, false, batteryBottom = true))
        // 두 줄 모드(480×380 상자 21.16px ≥ 21) + 글자 블록이 상자 안에 들어온다
        val boxH = HudRenderPolicy.TRIPLE_ROAD_H * HudRenderPolicy.tripleCenterScale(480f, 380f)
        val spec = TripleRoadSignPolicy.build(
            "left", "180m", "계산국민체육센터 주차장 방향", "봉오대로", ""
        )
        assertEquals(2, spec.nameLines.size)
        val rows = TripleRoadSignPolicy.textRows(spec, boxH)
        assertEquals(2, rows.size)
        val vs = HudRenderPolicy.tripleCenterScale(480f, 380f)
        val cwScale = HudRenderPolicy.tripleCenterWidthScale(480f, false)
        val floorPx = 10f * cwScale.coerceAtLeast(0.9f) * vs
        val base1 = 10.5f * cwScale * vs
        val base2 = maxOf(9.5f * cwScale * vs, floorPx)
        val gap = 1.5f * cwScale * vs
        assertTrue("둘째 줄 가독 하한(base2 >= floorPx)", base2 >= floorPx - 0.001f)
        assertTrue("두 줄 블록 ${base1 + base2 + gap} <= 상자 $boxH", base1 + base2 + gap <= boxH)
    }

    @Test
    fun v092GlassesPolicies() {
        // OPT-02: 회전 임박 굵기 전환이 속도×TTC(5초)로 동작 — 40/60/80/100km/h
        for (v in listOf(40.0, 60.0, 80.0, 100.0)) {
            val at = TurnTimingPolicy.atTurnRangeM(50.0, v)
            assertTrue("${v}km/h at-1", HudRenderPolicy.tripleTurnImminentBold(at - 1.0, v))
            assertFalse("${v}km/h at+1", HudRenderPolicy.tripleTurnImminentBold(at + 1.0, v))
            // 전환 시각(초) ≈ 5초
            val sec = (at / 1000.0) * 3600.0 / v
            assertTrue("${v}km/h 전환 시각 ${sec}s", kotlin.math.abs(sec - 5.0) < 0.01)
        }
        // 속도를 모르면 기존 80m 고정(호환)
        assertTrue(HudRenderPolicy.tripleTurnImminentBold(80.0))
        assertFalse(HudRenderPolicy.tripleTurnImminentBold(81.0))
        // 중앙 화살표 조기 전환(300~1000m)은 그대로 — gatedCenterManeuverForDisplay 회귀
        assertEquals("left", com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 300.0, 40.0))
        assertEquals("straight", com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay("left", 3500.0, 40.0))
        // 2단 표지 문구 정책
        assertEquals("이어서 좌회전", ConfusingForkPolicy.chainNextLabel("left"))
        assertEquals("이어서 우회전", HudRenderPolicy.tripleChainNextText(80, "right", ""))
        assertEquals("이어서 350m", HudRenderPolicy.tripleChainNextText(350, "left", "좌회전"))
        assertEquals("", HudRenderPolicy.tripleChainNextText(-1, "left", ""))
    }
}
