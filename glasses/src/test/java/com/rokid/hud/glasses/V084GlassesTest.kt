package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.ConfusingForkPolicy
import com.rokid.hud.shared.guide.MapPoiIconPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.84 glasses 회귀 테스트 — 직진 분기 도식(#9) · 차선 라벨 폭(#11) · 도로 라벨 맞춤(#15) ·
 * 교량 이름(#16) · Path 재사용(#24) · 배터리 상단 기본/하단 스위치(#29) · POI 아이콘 보강(#30).
 */
class V084GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val hudState by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    // ── #29 HUD-BATTERY-BACK-TOP-01 ─────────────────────────────────────────
    @Test
    fun `V084_29 배터리 기본은 화면 맨 상단이고 하단 설정일 때만 3분할 우측 상단이다`() {
        assertFalse(hudState.contains("val batteryBottom: Boolean = true"))
        assertTrue(hudState.contains("val batteryBottom: Boolean = false"))
        assertTrue(btClient.contains("batteryBottom = parsed.msg.batteryBottom"))
        val fn = hudView.substringAfter("private fun drawTopRightBattery(").substringBefore("private fun drawTripleLeftZone(")
        assertTrue(fn.contains("val topMode = arrived || !state.batteryBottom"))
        assertTrue(fn.contains("state.batteryBottom -> HudRenderPolicy.tripleBatteryRect(w, height.toFloat())"))
        assertTrue(fn.contains("else -> HudRenderPolicy.topBatteryRect(w, height.toFloat())"))
        assertTrue(fn.contains("HudRenderPolicy.TOP_BATTERY_TEXT_SIZE"))
        assertTrue(fn.contains("HudRenderPolicy.TOP_PHONE_BATTERY_TEXT_SIZE"))
        // 상단/하단 두 모드 모두 겹침 0
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)) {
            val top = HudRenderPolicy.topBatteryRect(w, h)
            assertTrue(top[0] >= 0f && top[2] <= w && top[1] >= 0f && top[3] < HudRenderPolicy.tripleBandTop(h))
            for (lanes in listOf(2, 4, 5)) {
                assertTrue("${w}x$h 상단배터리 vs 3분할 겹침 0", HudRenderPolicy.tripleElementRects(w, h, lanes, false).none { r ->
                    val b = r.second
                    top[0] < b[2] && top[2] > b[0] && top[1] < b[3] && top[3] > b[1]
                })
                assertTrue("${w}x$h 하단배터리 겹침 0", HudRenderPolicy.tripleBatteryNoOverlap(w, h, lanes, false))
                assertTrue("${w}x$h 하단 전체 겹침 0", HudRenderPolicy.tripleHasNoOverlap(w, h, lanes, false))
            }
        }
    }

    // ── #11 TRIPLE-LANE-LABEL-WIDTH-01 ──────────────────────────────────────
    @Test
    fun `V084_11 배터리 상단이면 차선 라벨이 우측 구역 전체 폭을 쓴다`() {
        val full = HudRenderPolicy.tripleLaneLabelRect(480f, 640f, false, batteryBottom = false)
        val narrow = HudRenderPolicy.tripleLaneLabelRect(480f, 640f, false, batteryBottom = true)
        assertEquals(145.6f, full[2] - full[0], 0.6f)
        assertEquals(57.6f, narrow[2] - narrow[0], 0.6f)
        assertTrue(full[2] - full[0] >= "오른쪽 2개 차로".length * HudRenderPolicy.TRIPLE_LANE_LABEL_TEXT_SIZE * 0.62f)
        // 작은 화면(320×480)에서도 최소 배율 글자폭 이상 확보
        val small = HudRenderPolicy.tripleLaneLabelRect(320f, 480f, false, batteryBottom = false)
        assertTrue(small[2] - small[0] > 0f)
        assertTrue(hudView.contains("HudRenderPolicy.tripleLaneLabelRect(w, h, state.mapOnRight, state.batteryBottom)"))
    }

    // ── #15 TRIPLE-ROAD-LABEL-FIT-01 ────────────────────────────────────────
    @Test
    fun `V084_15 3분할 회전 라벨은 폭에 맞으면 병기, 아니면 짧은 방면 라벨`() {
        val rr = HudRenderPolicy.tripleRoadRect(480f, 640f, false)
        val maxChars = ((rr[2] - rr[0]) / (HudRenderPolicy.TRIPLE_ROAD_TEXT_SIZE * 0.62f)).toInt()
        assertEquals(11, maxChars)
        val combined = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.combinedLabel(
            "좌회전 — 봉오대로", "가정역 사거리 방면", "가정역"
        )
        assertTrue(combined.length > maxChars)
        val fn = hudView.substringAfter("private fun drawTripleCenterZone(").substringBefore("private fun drawTripleLaneArrows(")
        assertTrue(fn.contains("val maxChars = ((rr[2] - rr[0]) / (HudRenderPolicy.TRIPLE_ROAD_TEXT_SIZE * 0.62f)).toInt().coerceAtLeast(1)"))
        assertTrue(fn.contains("if (combined.length <= maxChars) combined else dirLabel"))
    }

    // ── #16 TRIPLE-BRIDGE-LABEL-01 ──────────────────────────────────────────
    @Test
    fun `V084_16 교량은 이름 진입 라벨과 TripleStructure BRIDGE 렌더가 연결된다`() {
        assertEquals("서해대교 진입", HudRenderPolicy.tripleStructureLabel("bridge", "서해대교"))
        assertEquals("인천대교 진입", HudRenderPolicy.tripleStructureLabel("bridge", "인천대교"))
        assertEquals("교량 진입", HudRenderPolicy.tripleStructureLabel("bridge", ""))
        assertTrue(hudView.contains("HudRenderPolicy.tripleStructure(state.underpass, state.highwayEntry, state.structureKind) == HudRenderPolicy.TripleStructure.BRIDGE"))
        assertTrue(hudView.contains("drawTripleBridgeGraphic(canvas, w, h)"))
    }

    // ── #9 STRAIGHT-FORK-DIAGRAM-01 ─────────────────────────────────────────
    @Test
    fun `V084_9 직진 분기 도식은 본선 직진 화살표와 흐린 옆길 갈래로 그린다`() {
        val fn = hudView.substringAfter("private fun drawTripleConfusingForkDiagram(").substringBefore("private fun drawTripleJunctionCompare(")
        assertTrue(fn.contains("if (f.secondSide.isEmpty()) {"))
        assertTrue(fn.contains("// 본선 직진 — 굵고 밝은 화살표"))
        assertTrue(fn.contains("forkArrowHead(canvas, cx, top + 2f, 0f, -1f, 8f, fill)"))
        assertTrue(fn.contains("val branchX = cx + side * 26f"))
        assertEquals("첫째 통과 → 둘째 직진 진입", ConfusingForkPolicy.label("", ""))
    }

    // ── #24 HUD-PATH-REUSE-OPT-01 ───────────────────────────────────────────
    @Test
    fun `V084_24 그리기 메서드의 Path() 할당을 링 버퍼로 재사용한다`() {
        assertTrue(hudView.contains("private val pathRing = Array(96) { Path() }"))
        assertTrue(hudView.contains("private fun ringPath(): Path"))
        // 메서드 안(8칸 들여쓰기)에 새 Path() 할당이 남아 있지 않다(ringPath() 제외)
        val methodAlloc = hudView.lines().count {
            it.startsWith("        ") && it.contains("Path()") && !it.contains("ringPath()") && !it.contains("private val")
        }
        assertEquals(0, methodAlloc)
        assertTrue(hudView.lines().count { it.contains("ringPath()") } >= 40)
        // 필드 재사용 Path 는 유지
        assertTrue(hudView.contains("private val landmarkMarkerPath = Path()"))
    }

    // ── #30 HUD-LANDMARK-BRIDGE-SUBWAY-ICONS-01 ─────────────────────────────
    @Test
    fun `V084_30 지도 포인트 아이콘은 지하철-관공서-랜드마크 우선으로 선명하게 그린다`() {
        assertTrue(hudView.contains("fun poiPriority(lm: com.rokid.hud.shared.protocol.LandmarkItem): Int"))
        assertTrue(hudView.contains("val ordered = items.sortedBy { poiPriority(it) }"))
        assertTrue(hudView.contains("for (lm in ordered.take(MAX_LANDMARK_LABELS))"))
        assertTrue(hudView.contains("val r = 5.0f"))
        assertTrue(hudView.contains("strokeWidth = 1.5f"))
        assertEquals(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.category("station", "검단오류역"))
        assertEquals(MapPoiIconPolicy.GOV, MapPoiIconPolicy.category("police", "서부경찰서"))
        assertEquals(MapPoiIconPolicy.LANDMARK, MapPoiIconPolicy.category("famous", "인천타워"))
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("", "대교사거리"))
        // 겹침 회피: 기존 라벨 사각형 검사 유지
        val fn = hudView.substringAfter("private fun drawLandmarkLabels(").substringBefore("private fun drawPoiGlyphSmall(")
        assertTrue(fn.contains("if (occupied.any { RectF.intersects(it, labelRect) }) continue"))
    }
}
