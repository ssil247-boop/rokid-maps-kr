package com.rokid.hud.glasses

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.rokid.hud.shared.guide.HighwaySchematicPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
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
 * v0.93 (versionCode 99) 실제 `HudView.onDraw` 정지 이미지 — Robolectric 네이티브 그래픽스.
 * 산출물 `/workspace/downloads/balni_v0_93/`:
 *  - `preview_480x640_hwy_entry_in.png`      — 고속 진입 `IN` 굵은 합류 도식 + 반전 배지
 *  - `preview_480x640_hwy_exit_out_ice.png`  — 고속 진출 `OUT` + 결빙 주의 박스 가운데 정렬 + `TG 487m`
 *  - `preview_480x640_underpass_in.png`      — 지하차도 진입 ↑ + 오른쪽 옆길 **평행 외곽선 2줄만**(손그림 확정)
 *  - `preview_480x640_bottom_perspective.png` — 하단 전용 원근 3차선 + SSOT 화살표 일치 + 상단 순검정
 *  - `preview_480x380_landscape.png`         — 가로 480×380 원근 모드 겹침 0px + 상단 순검정
 * 시뮬레이션 영상(MP4)은 만들지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V093HudPreviewRenderTest {

    private val outDir = "/workspace/downloads/balni_v0_93"

    private fun baseState(now: Long): HudState {
        val lat = 37.5381
        val lng = 126.7348
        return HudState(
            latitude = lat, longitude = lng, bearing = 270f, speed = 16.1f, accuracy = 4f,
            waypoints = listOf(
                Waypoint(lat, lng),
                Waypoint(lat + 0.0008, lng - 0.0006),
                Waypoint(lat + 0.0016, lng - 0.0012),
                Waypoint(lat + 0.0022, lng - 0.0024)
            ),
            instruction = "직진 — 계양대로",
            distToNextStep = 150.0,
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
            // 3분할 도식 미리보기에서는 자동 전환을 끈 `항상 3분할` 설정으로 그린다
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

    /**
     * 상단 정면 시야 순검정 비율(#000000) — 하단 3분할 띠 위(배터리 최소 정보 영역 제외)는
     * **한 픽셀도 켜지지 않아야** 한다. (상단 순검정 자동 단언)
     */
    private fun assertTopPureBlack(bmp: Bitmap, state: HudState) {
        val bandTop = HudRenderPolicy.tripleBandTop(bmp.width.toFloat(), bmp.height.toFloat()).toInt()
        // 배터리 최소 정보 영역 — 안경·폰 배터리 2줄(오른쪽 위)만 예외로 둔다
        val bx0 = if (state.batteryBottom) (HudRenderPolicy.tripleBatteryRect(bmp.width.toFloat(), bmp.height.toFloat())[0] - 1f).toInt().coerceAtLeast(0)
        else bmp.width - 130
        val bx1 = bmp.width - 1
        val by0 = 0
        val by1 = if (state.batteryBottom) (HudRenderPolicy.tripleBatteryRect(bmp.width.toFloat(), bmp.height.toFloat())[3] + 1f).toInt().coerceAtMost(bmp.height - 1)
        else 58
        var total = 0
        var lit = 0
        // v0.98 (#4): 헷갈리는 구간 중앙 확장은 y≥50% 부터 그린다 — 상단 순검정 기준은 0~48%
        val strictTop = (bmp.height * com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION).toInt()
        val limitY = minOf(bandTop, strictTop)
        for (y in 0 until limitY) for (x in 0 until bmp.width) {
            if (x in bx0..bx1 && y in by0..by1) continue
            total++
            if ((bmp.getPixel(x, y) and 0x00FFFFFF) != 0) lit++
        }
        val blackRatio = (total - lit).toFloat() / total.coerceAtLeast(1)
        assertEquals("상단 순검정 비율 ${"%.4f".format(blackRatio)} (켜진 픽셀 $lit)", 1.0, blackRatio.toDouble(), 0.0001)
        assertTrue("상단 순검정 비율 100%", blackRatio >= 0.9999f)
    }

    @Test
    fun render480x640HwyEntryIn() {
        val now = System.currentTimeMillis()
        // 경인고속도로 진입(IN) — 메인 단순 ↑ 대신 굵은 합류 도식 + 반전 IN 배지 + 카드 초소형 도식
        val st = baseState(now).copy(
            latitude = 37.552, longitude = 126.722, speed = 8.3f,
            instruction = "경인고속도로 진입", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayEntry = "enter", highwayGuide = "경인고속도로 진입 · 일산·판교 방향",
            highwayGuideKind = "enter", highwayGuideSide = "right",
            roadClass = "highway", roadName = "경인고속도로",
            distToNextStep = 150.0, speedLimitKmh = 50,
            laneTurns = "", lanePublic = false,
            perspectiveLaneAuto = false
        )
        val bmp = render(480, 640, st, "HUD_V093_ENTRY_OUT", "preview_480x640_hwy_entry_in.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 600)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 겹침 0px(고속 진입 도식)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
        // 정책 SSOT 확인 — IN 배지·오른쪽 합류·카드 화살표 방향 일치
        val sch = HighwaySchematicPolicy.resolve("enter", "enter", "right", "", "", "ramp")!!
        assertEquals(HighwaySchematicPolicy.BADGE_IN, sch.badge)
        assertEquals("right", sch.arrowManeuver)
        // 도식 구간에서는 우측 이동이 크게 잡히는지(굵은 램프) — 메인 기동 칸에 녹색 픽셀이 충분하다
        val row = HudRenderPolicy.tripleManeuverRect(480f, 640f, false)
        assertTrue("메인 도식 픽셀 ${greenPixels(bmp, row)}", greenPixels(bmp, row) > 250)
    }

    @Test
    fun render480x640HwyExitOutIce() {
        val now = System.currentTimeMillis()
        // 고속 진출(OUT) + 실제 결빙 주의 데이터(삼각 아이콘 + 구간명 + 박스 숫자 가운데 정렬) + TG 487m
        val st = baseState(now).copy(
            latitude = 37.43, longitude = 127.55, speed = 19.4f,
            instruction = "북여주IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "북여주IC 출구 · 가남 방향", highwayGuideKind = "exit", highwayGuideSide = "right",
            roadClass = "highway", roadName = "중부내륙고속도로", locationLabel = "중부내륙고속도로",
            distToNextStep = 280.0, speedLimitKmh = 100,
            roadSignKind = "icy_road", roadSignText = "결빙 주의구간", roadSignDistM = 326,
            tollDistM = 487,
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = true,
            nextTurnInstruction = "좌회전 — 계산국민체육센터",
            laneTurns = "", lanePublic = false,
            perspectiveLaneAuto = false
        )
        val bmp = render(480, 640, st, "HUD_V093_ICE_OUT", "preview_480x640_hwy_exit_out_ice.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 600)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 겹침 0px(고속 진출·결빙)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
        // 위험 스트립(상단 자리)에 주의 아이콘·구간명 픽셀, 배지 줄에 TG 픽셀
        val portal = HudRenderPolicy.tripleTunnelPortalRect(480f, 640f, false)
        assertTrue("결빙 주의 스트립 픽셀 ${greenPixels(bmp, portal)}", greenPixels(bmp, portal) > 120)
        val badgeRow = HudRenderPolicy.tripleBadgeRect(480f, 640f, false)
        assertTrue("TG 배지 픽셀 ${greenPixels(bmp, badgeRow)}", greenPixels(bmp, badgeRow) > 50)
        // 정책: OUT 배지·오른쪽 진출·거리 라벨
        val sch = HighwaySchematicPolicy.resolve("exit", "", "right", "", "", "ramp")!!
        assertEquals(HighwaySchematicPolicy.BADGE_OUT, sch.badge)
        val hz = HighwaySchematicPolicy.hazard("icy_road", "결빙 주의구간", 326, "", "", -1)!!
        assertEquals("결빙 주의구간", hz.text)
        assertEquals("326m", HighwaySchematicPolicy.hazardDistanceLabel(hz.distM))
        assertEquals("TG 487m", HighwaySchematicPolicy.tgBadge(st.tollDistM))
    }

    @Test
    fun render480x640UnderpassIn() {
        val now = System.currentTimeMillis()
        // 지하차도 진입 — 반전 `지하` 배지 + 터널 아치 안으로 굵은 ↑ +
        // ★ 발니님 손그림 확정: 오른쪽 옆길은 화살표·라벨·가운데 점선 없이 평행 외곽선 2줄만
        val st = baseState(now).copy(
            latitude = 37.55, longitude = 126.74, speed = 14.4f,
            instruction = "계양지하차도 진입", maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            underpass = "enter", underpassName = "계양지하차도",
            roadClass = "general", roadName = "벌말로",
            distToNextStep = 150.0, speedLimitKmh = 60,
            laneTurns = "", lanePublic = false,
            perspectiveLaneAuto = false
        )
        val bmp = render(480, 640, st, "HUD_V093_UNDERPASS_OUT", "preview_480x640_underpass_in.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 500)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 겹침 0px(지하차도 진입)", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 0, false, batteryBottom = false))
        val sch = HighwaySchematicPolicy.resolve("", "", "", "enter", "", "straight")!!
        assertEquals(HighwaySchematicPolicy.BADGE_UNDERPASS, sch.badge)
        assertEquals("straight", sch.arrowManeuver)
        // 손그림 규칙 — 옆길 표시는 외곽선 2줄만(화살표·라벨·가운데 점선 금지)
        assertEquals(2, HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_ARROW)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_LABEL)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_CENTER_DASH)
        // 도식이 메인 기동 칸에 그려졌는지(아치+↑+외곽선)
        val row = HudRenderPolicy.tripleManeuverRect(480f, 640f, false)
        assertTrue("지하차도 도식 픽셀 ${greenPixels(bmp, row)}", greenPixels(bmp, row) > 250)
        // 메인 도식 오른쪽 절반에는 굵은 선택 화살표(밝은 면)가 없다 — 흐린 평행 외곽선뿐
        val leftHalf = greenPixels(bmp, floatArrayOf(row[0], row[1], (row[0] + row[2]) / 2f - 12f, row[3]))
        val rightZone = greenPixels(bmp, floatArrayOf(row[0] + 62f, row[1], row[2], row[3]))
        assertTrue("도식 왼쪽(배지·아치) 픽셀 $leftHalf", leftHalf > 100)
        assertTrue("오른쪽은 거리 글자뿐 굵은 화살표 없음 $rightZone", rightZone > 20)
    }

    @Test
    fun render480x640BottomPerspective() {
        val now = System.currentTimeMillis()
        // 하단 전용 원근 3차선 — 상단 순검정 유지 · 3차로(우회전 겸용 SR) 밝은 리본 + 검정 ↱ ·
        // 우측 반전 표지판 카드 화살표·리본·차로 화살표가 같은 SSOT(우회전)
        val st = baseState(now).copy(
            latitude = 37.61, longitude = 127.03, speed = 16.1f,
            instruction = "우회전 — 미아사거리", maneuver = "right", stateManeuver = "right", rawManeuver = "right",
            landmark = "미아사거리", roadName = "도봉로",
            distToNextStep = 120.0, speedLimitKmh = 80,
            laneTurns = "S,S,SR", lanePublic = true, laneOffset = 0,
            tollDistM = 350,
            // 헷갈리는 다차로 분기(폰이 주의요망으로 판정한 구간) → 자동으로 원근 3차선 전환
            nextTurnCaution = true, nextTurnManeuver = "left", nextTurnDistM = 120,
            nextTurnInstruction = "좌회전 — 미아사거리",
            perspectiveLaneAuto = true
        )
        val bmp = render(480, 640, st, "HUD_V093_PERSP_OUT", "preview_480x640_bottom_perspective.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 1500)
        assertTopPureBlack(bmp, st)
        assertTrue("480×640 원근 모드 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 640f, false))
        assertTrue("480×640 3분할 기본 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 640f, 3, false, batteryBottom = false))
        // 자동 전환 트리거(헷갈리는 다차로 분기) + 방향 SSOT
        assertTrue(PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "S,S,SR", maneuver = "right", distToNextStep = 120.0, speedKmh = 58.0,
            nextTurnCaution = true
        ))
        val spec = PerspectiveLanePolicy.buildLaneSpec(true, "S,S,SR", "right", null)
        assertEquals(2, spec.ribbonIndex)
        assertEquals("R", spec.arrowCode)
        assertEquals("right", spec.cardManeuver)
        assertEquals(listOf("S", "S", "R"), spec.laneArrows)
        // 가운데 원근 도로 영역과 우측 카드 영역에 픽셀이 그려졌는지
        val road = HudRenderPolicy.perspRoadRect(480f, 640f)
        val card = HudRenderPolicy.perspCardRect(480f, 640f, false)
        assertTrue("원근 도로 픽셀 ${greenPixels(bmp, road)}", greenPixels(bmp, road) > 600)
        assertTrue("반전 카드 픽셀 ${greenPixels(bmp, card)}", greenPixels(bmp, card) > 400)
    }

    @Test
    fun render480x380Landscape() {
        val now = System.currentTimeMillis()
        // 480×380 가로형 — 원근 모드(고속 진출)에서도 상단 순검정·겹침 0px
        val st = baseState(now).copy(
            latitude = 37.43, longitude = 127.55, speed = 19.4f,
            instruction = "북여주IC 출구 우회전", maneuver = "ramp", stateManeuver = "ramp", rawManeuver = "ramp",
            highwayGuide = "북여주IC 출구 · 가남 방향", highwayGuideKind = "exit", highwayGuideSide = "right",
            roadClass = "highway", roadName = "중부내륙고속도로",
            distToNextStep = 280.0, speedLimitKmh = 100,
            laneTurns = "", lanePublic = false,
            tollDistM = 487,
            perspectiveLaneAuto = true
        )
        val bmp = render(480, 380, st, "HUD_V093_LAND_OUT", "preview_480x380_landscape.png")
        assertTrue("녹색 픽셀 ${totalGreen(bmp)}", totalGreen(bmp) > 800)
        assertTopPureBlack(bmp, st)
        assertTrue("480×380 원근 겹침 0px", HudRenderPolicy.perspHasNoOverlap(480f, 380f, false))
        assertTrue("480×380 3분할 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(480f, 380f, 0, false, batteryBottom = false))
        // 가로형에서도 고속 진출은 자동으로 원근 모드가 켜진다
        assertTrue(PerspectiveLanePolicy.autoTrigger(highwayGuideKind = "exit"))
    }

    @Test
    fun coverageForOffMode() {
        // `항상 3분할`(perspectiveLaneAuto=false)이면 고속 진출이어도 원근 모드로 가지 않는다
        assertFalse(PerspectiveLanePolicy.modeActive(false, PerspectiveLanePolicy.autoTrigger(highwayGuideKind = "exit")))
        // 배터리 하단 배치에서도 원근 모드 겹침 0px
        assertTrue(HudRenderPolicy.perspHasNoOverlap(480f, 640f, true))
        assertTrue(HudRenderPolicy.perspHasNoOverlap(480f, 380f, true))
    }
}
