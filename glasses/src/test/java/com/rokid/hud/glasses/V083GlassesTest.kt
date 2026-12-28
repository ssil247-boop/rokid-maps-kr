package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.MapPoiIconPolicy
import com.rokid.hud.shared.protocol.LandmarkItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.83 glasses 회귀 테스트 — 배터리 위치 이동(#45) · Heading-Up 토글(#27) · POI 아이콘(#44) ·
 * 교량 kind(#5) · 회전 안내 병기(#10) · 직진 도로명(#25) · 480×640 겹침 0.
 */
class V083GlassesTest {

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

    // ── #45 HUD-TRIPLE-BATTERY-POS-01 ───────────────────────────────────────
    @Test
    fun `V083_45 배터리는 하단 3분할 우측 화면 상단에 있고 겹침 0건이다`() {
        for ((w, h) in listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)) {
            val rz = HudRenderPolicy.tripleRightZone(w, h)
            val r = HudRenderPolicy.tripleBatteryRect(w, h)
            assertTrue("${w}x$h 우측 화면 안", r[0] >= rz[0] - 0.01f && r[2] <= rz[2] + 0.01f)
            assertTrue("${w}x$h 우측 화면 상단", r[1] >= rz[1] - 0.01f && r[3] <= rz[1] + 22f)
            assertTrue("${w}x$h 화면 안", r[0] >= 0f && r[3] <= h)
            for (mapOnRight in listOf(false, true)) {
                for (lanes in listOf(2, 4, 5)) {
                    assertTrue("${w}x$h mapOnRight=$mapOnRight lanes=$lanes 배터리 겹침 0",
                        HudRenderPolicy.tripleBatteryNoOverlap(w, h, lanes, mapOnRight))
                    assertTrue("${w}x$h mapOnRight=$mapOnRight lanes=$lanes 전체 겹침 0",
                        HudRenderPolicy.tripleHasNoOverlap(w, h, lanes, mapOnRight))
                    assertTrue("${w}x$h 상단 2-3 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(w, h, lanes, mapOnRight))
                }
            }
            // 도착 화면(하단 3분할 없음)은 상단 우측 그대로 겹침 0
            assertTrue("${w}x$h 도착 화면 0px 겹침", HudRenderPolicy.arrivalScreenNoOverlap(w, h))
        }
        assertTrue(hudView.contains("HudRenderPolicy.tripleBatteryRect(w, height.toFloat())"))
        assertTrue(hudView.contains("HudRenderPolicy.TRIPLE_BATTERY_TEXT_SIZE"))
        assertTrue(hudView.contains("HudRenderPolicy.TRIPLE_PHONE_BATTERY_TEXT_SIZE"))
        assertEquals(13f, HudRenderPolicy.TRIPLE_BATTERY_TEXT_SIZE, 0f)
        assertEquals(10f, HudRenderPolicy.TRIPLE_PHONE_BATTERY_TEXT_SIZE, 0f)
    }

    // ── #27 MAP-HEADING-UP-TOGGLE-01 (안경) ─────────────────────────────────
    @Test
    fun `V083_27 안경 미니맵은 Heading-Up 설정 OFF 면 북쪽 위로 고정한다`() {
        assertTrue(hudView.contains("private val mapRotationDeg: Float get() = if (state.headingUpMap) displayBearingDeg else 0f"))
        assertTrue(hudView.contains("canvas.rotate(-mapRotationDeg, cx, cy)"))
        assertTrue(hudState.contains("val headingUpMap: Boolean = true"))
        assertTrue(btClient.contains("headingUpMap = parsed.msg.headingUpMap"))
    }

    // ── #44 MAP-SUBWAY-GOV-ICON-01 (안경) ───────────────────────────────────
    @Test
    fun `V083_44 지도에 지하철역 관공서 랜드마크를 작은 아이콘과 이름으로 그린다`() {
        assertTrue(hudView.contains("private fun drawPoiGlyphSmall(canvas: Canvas, x: Float, y: Float, category: String)"))
        assertTrue(hudView.contains("MapPoiIconPolicy.category(lm.kind, lm.name)"))
        assertTrue(hudView.contains("if (walking || isDriving()) drawTripleWalkLandmarks("))
        // 아이콘은 회전 밖 좌표계(투영된 화면 좌표)에서 그려 항상 똑바로 — drawLandmarkLabels 안에서 sx, sy 로 그린다
        val fn = hudView.substringAfter("private fun drawLandmarkLabels(").substringBefore("private fun warningBanner()")
        assertTrue(fn.contains("drawPoiGlyphSmall(canvas, sx, sy, poiCat)"))
        // v0.87 (MAP-SCHOOL-ICONS-LABELS-01): 지도 시설 아이콘은 글자 없이 그림만
        assertFalse(fn.contains("canvas.drawText(lm.name, textLeft"))
        assertFalse(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.SUBWAY))
        // 정책: 종류 분류와 겹침 회피
        assertEquals(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.category("station", "부평역"))
        assertEquals(MapPoiIconPolicy.POLICE, MapPoiIconPolicy.category("police", "서부경찰서"))
        assertEquals(MapPoiIconPolicy.LANDMARK, MapPoiIconPolicy.category("famous", "인천타워"))
        val items = listOf(LandmarkItem(37.5, 126.7, "부평역", "station"), LandmarkItem(37.5, 126.7, "서부경찰서", "police"))
        assertTrue(items.all { MapPoiIconPolicy.category(it.kind, it.name).isNotEmpty() })
    }

    // ── #5·#10·#25 표시 정책 ────────────────────────────────────────────────
    @Test
    fun `V083_25 직진 안내문이 직진 뿐이면 도로명을 우선 표시한다`() {
        assertEquals("봉오대로", HudRenderPolicy.tripleRoadLabel("직진", "봉오대로", "", "", ""))
        assertEquals("좌회전 — 봉오대로", HudRenderPolicy.tripleRoadLabel("좌회전 — 봉오대로", "봉오대로", "", "", ""))
        assertEquals("고속도로 진입", HudRenderPolicy.tripleRoadLabel("직진", "경인고속도로", "", "", "enter"))
    }

    @Test
    fun `V083_5 교량 구조물 종류가 다리 그림 조건을 켜고 힌트도 유지한다`() {
        assertEquals(HudRenderPolicy.TripleStructure.BRIDGE,
            HudRenderPolicy.tripleStructure(null, null, "bridge"))
        assertTrue(HudRenderPolicy.tripleShowsBridge("bridge", null, "직진", "서해대교"))
        assertFalse(HudRenderPolicy.tripleShowsBridge("overpass", null, "직진", "서해대교"))
    }

    @Test
    fun `V083_10 회전 안내문은 방면 라벨과 병기한다`() {
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.combinedLabel("))
        val combined = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.combinedLabel("좌회전 — 봉오대로", "가정역 방면", "가정역")
        assertTrue(combined.contains("봉오대로") && combined.contains("가정역"))
    }

    // ── #41 HUD-PAINT-CACHE-OPT-01 ──────────────────────────────────────────
    @Test
    fun `V083_41 그리기 메서드 Paint 를 링 버퍼로 재사용한다`() {
        val inMethod = hudView.lines().count { it.startsWith("        ") && it.contains("Paint(Paint.ANTI_ALIAS_FLAG)") }
        assertEquals(0, inMethod)
        assertTrue(hudView.contains("private fun ringPaint(): Paint"))
        assertTrue(hudView.lines().count { it.contains("ringPaint()") } >= 150)
    }
}
