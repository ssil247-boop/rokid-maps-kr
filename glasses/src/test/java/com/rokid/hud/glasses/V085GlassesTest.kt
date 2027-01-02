package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.MyCarArrowPolicy
import com.rokid.hud.shared.guide.TripleRoadSignPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos

/**
 * v0.85 glasses 회귀 테스트 — 도로표지판 상자(3분할 우측 안내 글자) · IC 출구 화살표 뒤집힘 방지 배선 · 겹침 0px.
 */
class V085GlassesTest {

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
    private val policy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val allSign by lazy { repoFile("shared/src/main/java/com/rokid/hud/shared/guide/TripleRoadSignPolicy.kt").readText() }

    @Test
    fun `V085_g1 도로표지판 상자는 tripleRoadRect 안에만 머물고 모든 화면 크기에서 겹침 0px다`() {
        val sizes = listOf(480f to 640f, 320f to 480f, 480f to 480f, 640f to 480f)
        for ((w, h) in sizes) {
            for (mapOnRight in listOf(false, true)) {
                for (lanes in listOf(0, 2, 4, 5)) {
                    for (cam in listOf(false, true)) {
                        assertTrue(
                            "겹침 0px 필요 ${w}x$h lane=$lanes cam=$cam mapRight=$mapOnRight",
                            HudRenderPolicy.tripleHasNoOverlap(w, h, lanes, mapOnRight, cameraAlert = cam)
                        )
                    }
                }
                // 안내 구역 안에 있고 다음 줄(배지) 위에서 끝난다
                val r = HudRenderPolicy.tripleRoadRect(w, h, mapOnRight)
                val z = HudRenderPolicy.tripleGuideZone(w, h, mapOnRight)
                val badge = HudRenderPolicy.tripleBadgeRect(w, h, mapOnRight)
                assertTrue(r[0] >= z[0] - 0.01f && r[2] <= z[2] + 0.01f)
                assertTrue("상자 아래가 배지 줄을 넘지 않는다", r[3] <= badge[1] + 0.01f)
                // 상자 높이가 21px 이상(480×640 · v0.86 가로형 640×480)이면 2줄, 작은 화면(0.73·0.882 배율)은 1줄
                val boxH = r[3] - r[1]
                if (boxH >= TripleRoadSignPolicy.TWO_LINE_MIN_BOX_H) assertTrue(TripleRoadSignPolicy.twoLineMode(boxH))
                else assertFalse(TripleRoadSignPolicy.twoLineMode(boxH))
            }
        }
        // 상자는 tripleRoadRect 를 그대로 받아 그 안에(STROKE) 그린다 — 별도 사각형을 새로 만들지 않는다
        assertTrue(hudView.contains("drawTripleRoadSignBox(canvas, roadRect, roadSignSpec)"))
        assertTrue(allSign.contains("상자는 항상 `HudRenderPolicy.tripleRoadRect` 안에만 머문다"))
    }

    @Test
    fun `V085_g2 우측 안내 글자는 도로표지판 상자로 그리고 도보-대중교통은 기존 글자를 유지한다`() {
        val fn = hudView.substringAfter("private fun drawTripleRoadSignBox(").substringBefore("    /**\n     * v0.76 (TRANSIT-MAP-ICON-01)")
        // 속이 빈 얇은 테두리 — STROKE 만, FILL 없음
        assertTrue(fn.contains("Paint.Style.STROKE"))
        assertFalse(fn.contains("Paint.Style.FILL"))
        assertTrue(fn.contains("TripleRoadSignPolicy.BORDER_STROKE_PX"))
        // 방향 화살표 + 거리 + 짧은 방면명 줄
        assertTrue(fn.contains("drawManeuverArrow("))
        assertTrue(fn.contains("TripleRoadSignPolicy.textRows(spec, boxH)"))
        assertTrue(fn.contains("fitTextToWidth("))
        // 차량 길안내(도착 전)에서만 상자, 그 밖에는 기존 roadText 글자 유지
        val guide = hudView.substringAfter("val roadSignSpec = if (").substringBefore("val structureLabel =")
        assertTrue(guide.contains("isDriving() && !isWalkingHud() && !arrived && !transitStopLabelShown && !eyeMinimal"))
        assertTrue(guide.contains("TripleRoadSignPolicy.build("))
        assertTrue(hudView.contains("val roadFit = fitTextToWidth(roadText, roadPaint, roadRect[2] - roadRect[0], 0.62f)"))
        // 화살표 방향은 중앙 안내 화살표와 같은 SSOT(centerManeuver)를 넘긴다
        // v0.93 (#1): 고속·지하·고가 도식 구간에서는 도식의 방향 SSOT(arrowManeuver)를 넘긴다
        assertTrue(guide.contains("maneuver = if (schematic != null) schematic.arrowManeuver else iconManeuver"))
        // v1.01 (#3): iconManeuver 는 기본 centerManeuver, 지하차도 옆길에서는 ↗/↖ 로 통일된다
        assertTrue(hudView.contains("val iconManeuver = underpassSideIcon.ifEmpty { centerManeuver }"))
        assertTrue(guide.contains("dirLabel = dirLabel, roadName = state.roadName, fallbackText = roadText"))
    }

    @Test
    fun `V085_g3 IC 램프에서 반대 방향 구간을 고르지 않아 자차 화살표가 뒤집히지 않는다`() {
        val lat0 = 37.5256
        val lng0 = 126.7224
        val mLat = 111_320.0
        val mLng = 111_320.0 * cos(Math.toRadians(lat0))
        fun wp(n: Double, e: Double) = Waypoint(lat0 + n / mLat, lng0 + e / mLng)
        // 왕복 근접 루프 램프: 북상(0~60m) → 우회전해 남하(같은 도로 옆 8m) — 현재 위치가 두 구간 모두 가까운 지점
        val loop = listOf(
            wp(0.0, 0.0), wp(30.0, 0.0), wp(60.0, 0.0), wp(66.0, 4.0), wp(60.0, 8.0), wp(30.0, 8.0), wp(0.0, 8.0)
        )
        // 두 구간 사이 정중앙(동쪽 4m) — 북상·남하 구간과 거리가 같아 예전 '가장 가까운 구간' 선택이 뒤집혔다
        val midLng = lng0 + 4.0 / mLng
        val midLat = loop[1].latitude
        // 북상 중(직전 방위 0°) → 북쪽 구간(0°)을 골라야 한다
        val headingNorth = MyCarArrowPolicy.routeTangentHeadingDeg(loop, midLat, midLng, prevHeadingDeg = 0.0)
        assertNotNull(headingNorth)
        val diffNorth = kotlin.math.min(headingNorth!!, 360.0 - headingNorth)
        assertTrue("북상 중 접선이 북쪽이어야 한다: $headingNorth", diffNorth < 30.0)
        // 남하 중(직전 방위 180°) → 남쪽 구간(180°)을 골라야 한다
        val headingSouth = MyCarArrowPolicy.routeTangentHeadingDeg(loop, midLat, midLng, prevHeadingDeg = 180.0)
        assertNotNull(headingSouth)
        assertTrue("남하 중 접선이 남쪽이어야 한다: $headingSouth", kotlin.math.abs(headingSouth!! - 180.0) < 30.0)
        // 직전 방향이 없으면 가장 가까운 구간(전체 탐색) — null 이 아니다
        assertNotNull(MyCarArrowPolicy.routeTangentHeadingDeg(loop, midLat, midLng))

        // 배선 — 안경 자차 화살표(전체 화면·3분할 지도) 둘 다 직전 방향 일관 접선 + 중앙 화살표 히스테리시스
        assertEquals(2, Regex("MyCarArrowPolicy\\.routeTangentHeadingDeg\\(").findAll(hudView).count())
        assertTrue(hudView.contains("state.waypoints, state.latitude, state.longitude, playerHeadingHoldDeg"))
        assertFalse(hudView.contains("HudRenderPolicy.routeTangentHeadingDeg("))
        assertTrue(hudView.contains("CenterManeuverPolicy.applyFlipHysteresis("))
        assertTrue(hudView.contains("CenterManeuverPolicy.alignWithMapDirection(geomAligned, mapExitDelta)"))
        // ±180° 기하 오류는 좌우를 뒤집지 않는다
        assertEquals("left", CenterManeuverPolicy.alignWithMapDirection("left", -179.0))
        assertEquals("right", CenterManeuverPolicy.alignWithMapDirection("right", 179.0))
        // HudView 는 외부 상태 없이도 안전하게 생성된다(직전 방향 필드 초기값)
        assertTrue(hudView.contains("private var lastTripleCenterManeuver: String = \"\""))
        assertTrue(policy.contains("fun tripleRoadRect("))
    }
}
