package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.TripleRoadSignPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.86 (Wave 1) glasses 회귀 테스트.
 *  - 2·3번 `KEY-TEST-HARNESS-380-01` / `ROKID-GEN1-GEN2-AUTO-LAYOUT-01`:
 *    로키드2 480×380 가로형 자동 인식(띠 0.50 → 구역 174px·배율 0.882) + 480×380·mapOnRight·batteryBottom 전 조합 겹침 0px
 *  - 5번 `ROUNDABOUT-ROUTE-SHIELD-OSM-01`: 번호 없는 회전교차로 도식 폴백 + 노선번호 방패(미보유 시 생략)
 *  - 6번 `BT-DISCONNECT-CLEAR-HUD-01`: BT 끊김 시 옛 회전 안내 제거 + `폰 연결 끊김 — 안내 멈춤` 배너
 */
class V086GlassesTest {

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
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }
    private val hudActivity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }

    private val allSizes = listOf(
        480f to 640f, // 로키드 1 세로형
        480f to 380f, // v0.86 로키드 2 가로형
        480f to 480f, // 소형 정사각
        320f to 480f, // 소형 세로
        640f to 480f  // 가로(구 테스트 뷰포트)
    )

    @Test
    fun `V086_2 480x380-480x640-소형 모두 3분할 겹침 0px-matriz 전 조합`() {
        for ((w, h) in allSizes) {
            for (mapOnRight in listOf(false, true)) {
                for (batteryBottom in listOf(false, true)) {
                    for (cam in listOf(false, true)) {
                        for (sig in listOf(false, true)) {
                            for (lanes in listOf(0, 2, 4, 5)) {
                                val tag = "${w.toInt()}x${h.toInt()} mapRight=$mapOnRight batBottom=$batteryBottom cam=$cam sig=$sig lanes=$lanes"
                                assertTrue("$tag 겹침 0px", HudRenderPolicy.tripleHasNoOverlap(
                                    w, h, lanes, mapOnRight, cameraAlert = cam, signalBadge = sig, batteryBottom = batteryBottom
                                ))
                                assertTrue("$tag 상단 비움", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(
                                    w, h, lanes, mapOnRight, batteryBottom = batteryBottom
                                ))
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `V086_3 가로형은 띠를 0_50 로 자동 인식하고 세로형은 2_3 그대로다`() {
        // 480×380: 띠 190~364 → 구역 174px → 배율 0.882
        assertEquals(190f, HudRenderPolicy.tripleBandTop(480f, 380f), 0.01f)
        assertEquals(174f, HudRenderPolicy.tripleBandBottom(380f) - HudRenderPolicy.tripleBandTop(480f, 380f), 0.01f)
        assertEquals(0.882f, HudRenderPolicy.tripleCenterScale(480f, 380f), 0.01f)
        assertEquals(0.50f, HudRenderPolicy.tripleTopFraction(480f, 380f), 1e-4f)
        // 로키드 1 480×640 은 2/3 그대로(426.67~624 → 197.33px, 1.0)
        assertEquals(640f * 2f / 3f, HudRenderPolicy.tripleBandTop(480f, 640f), 0.01f)
        assertEquals(1f, HudRenderPolicy.tripleCenterScale(480f, 640f), 1e-4f)
        assertEquals(2f / 3f, HudRenderPolicy.tripleTopFraction(480f, 640f), 1e-4f)
        // 소형 480×480 · 320×480 (w <= h) 은 기존 그대로
        assertEquals(480f * 2f / 3f, HudRenderPolicy.tripleBandTop(480f, 480f), 0.01f)
        assertEquals(480f * 2f / 3f, HudRenderPolicy.tripleBandTop(320f, 480f), 0.01f)
        // 640×480 도 가로형(w > h) → 0.50
        assertEquals(240f, HudRenderPolicy.tripleBandTop(640f, 480f), 0.01f)
        assertEquals(1f, HudRenderPolicy.tripleCenterScale(640f, 480f), 1e-4f)

        // 480×380 에서 다음 회전 예고·카메라 칩·남은 거리 줄이 상태줄(364~380)을 침범하지 않는다
        for (r in listOf(
            HudRenderPolicy.tripleNextTurnRect(480f, 380f),
            HudRenderPolicy.tripleCameraChipRect(480f, 380f),
            HudRenderPolicy.tripleRemainRect(480f, 380f),
            HudRenderPolicy.tripleTransitArrivalRect(480f, 380f),
            HudRenderPolicy.tripleManeuverRect(480f, 380f),
            HudRenderPolicy.tripleRoadRect(480f, 380f)
        )) {
            assertTrue("480×380 화면 밖: ${r.toList()}", r[0] >= 0f && r[2] <= 480.01f && r[1] >= 190f - 0.01f && r[3] <= 364f + 0.01f)
        }
        // 배율 자동 인식이 HudView 모든 세로 배율 호출에 반영된다
        assertFalse("HudView 에 w 없는 tripleCenterScale(h) 잔존", hudView.contains("tripleCenterScale(h)"))
        assertFalse("HudView 에 w 없는 tripleCenterScale(height.toFloat()) 잔존", hudView.contains("tripleCenterScale(height.toFloat())"))
    }

    @Test
    fun `V086_3b batteryBottom ON 라벨 폭 57_6px-mapOnRight ON 지도-banner-eyeBadge 겹침 0px`() {
        // 480×380: 배터리 하단 ON 이어도 차선 라벨 폭 57.6px 확보, 상단 ON 이면 안내 칸 전체(145.6px)
        val narrow = HudRenderPolicy.tripleLaneLabelRect(480f, 380f, false, batteryBottom = true)
        val full = HudRenderPolicy.tripleLaneLabelRect(480f, 380f, false, batteryBottom = false)
        assertEquals(57.6f, narrow[2] - narrow[0], 0.6f)
        assertEquals(145.6f, full[2] - full[0], 0.6f)
        assertTrue("배터리 하단과 라벨 0px", !HudRenderPolicy.rectsIntersect(narrow, HudRenderPolicy.tripleBatteryRect(480f, 380f)))
        // mapOnRight ON: 지도가 우측 구역, 배터리 하단 아래에서 시작하고 안내 구역과 겹치지 않는다
        val mapR = HudRenderPolicy.tripleMapRect(480f, 380f, true)
        val zoneR = HudRenderPolicy.tripleRightZone(480f, 380f)
        val guide = HudRenderPolicy.tripleGuideZone(480f, 380f, true)
        assertTrue(mapR[0] >= zoneR[0] - 0.01f && mapR[2] <= zoneR[2] + 0.01f)
        assertTrue(mapR[3] <= HudRenderPolicy.tripleBandBottom(380f) + 0.01f)
        assertFalse("지도 ↔ 안내 구역", HudRenderPolicy.rectsIntersect(mapR, guide))
        assertFalse("지도 ↔ 배터리", HudRenderPolicy.rectsIntersect(mapR, HudRenderPolicy.tripleBatteryRect(480f, 380f)))
        // 지도가 배터리 아래(1px)에서 시작한다
        assertTrue(mapR[1] >= HudRenderPolicy.tripleBatteryRect(480f, 380f)[3])
        // mapOnRight ON + batteryBottom ON 조합 전 해상도 겹침 0px
        for ((w, h) in allSizes) {
            assertTrue("${w.toInt()}x${h.toInt()} mapRight+batBottom", HudRenderPolicy.tripleHasNoOverlap(
                w, h, 4, mapOnRight = true, cameraAlert = false, signalBadge = false, batteryBottom = true
            ))
            // 자동 종료 배너 ↔ 20분 휴식 배지 0px (480×380 2px 겹침 보정)
            assertTrue("${w.toInt()}x${h.toInt()} eyeBadge↔autoExit 겹침", HudRenderPolicy.eyeBreakBadgeNoOverlap(w, h, 92f, 18f))
            val badge = HudRenderPolicy.eyeBreakBadgeRect(w, h, 92f, 18f)
            assertTrue("${w.toInt()}x${h.toInt()} 휴식 배지가 띠 위", badge[3] <= HudRenderPolicy.tripleBandTop(w, h) + 0.01f)
            val banner = HudRenderPolicy.autoExitBannerRect(w, h)
            assertTrue("${w.toInt()}x${h.toInt()} 자동종료 배너가 띠 위", banner[3] <= HudRenderPolicy.tripleBandTop(w, h) + 0.01f)
            assertFalse("${w.toInt()}x${h.toInt()} eyeBadge↔banner", HudRenderPolicy.rectsIntersect(badge, banner))
        }
        // 480×380: 보정 후 휴식 배지 170~188 (배너 168 아래 2px, 띠 190 위 2px)
        val b380 = HudRenderPolicy.eyeBreakBadgeRect(480f, 380f, 92f, 18f)
        assertEquals(170f, b380[1], 0.01f)
        assertEquals(188f, b380[3], 0.01f)
        // HudView 가 정책 사각형으로 휴식 배지를 그린다
        assertTrue(hudView.contains("HudRenderPolicy.eyeBreakBadgeRect(w, h, bw, bh)"))
        assertTrue(policy.contains("fun eyeBreakBadgeRect("))
        // 도착 화면·상단 이정표지판도 480×380 포함 전 해상도에서 겹침 0
        for ((w, h) in allSizes) {
            assertTrue("${w.toInt()}x${h.toInt()} 도착 화면 겹침 0", HudRenderPolicy.arrivalScreenNoOverlap(w, h))
            assertTrue("${w.toInt()}x${h.toInt()} 이정표지판 겹침 0", HudRenderPolicy.tripleSignBoardNoOverlap(w, h))
            assertTrue("${w.toInt()}x${h.toInt()} 고속 이정표 겹침 0", HudRenderPolicy.highwaySignboardNoOverlap(w, h))
        }
    }

    @Test
    fun `V086_5 출구 번호 없는 회전교차로는 번호 없는 도식으로 폴백한다`() {
        // 스펙: v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01)
        assertTrue(HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram("roundabout", "", -1))
        assertTrue(HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram("roundabout_left", "", 0))
        assertTrue(HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram("", "회전교차로 안내", -1))
        assertTrue(HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram("", "로터리 진입", -1))
        assertFalse(HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram("left", "좌회전", -1))
        assertFalse("번호가 있으면 기존 번호 도식", HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram("roundabout", "", 2))
        // 번호 없는 도식은 출구 수·번호(exitCount·1..N)를 지어내지 않는다
        val start = hudView.indexOf("private fun drawTripleRoundaboutNumberlessDiagram(")
        assertTrue(start > 0)
        val body = hudView.substring(start).substringBefore("    /**\n     * v0.78 (DOUBLE-JCT-DIAGRAM-01)")
        assertFalse("번호 없는 도식이 exitCount 를 쓰지 않는다", body.contains("RoundaboutDiagramPolicy.exitCount"))
        assertFalse("번호 없는 도식이 숫자 라벨을 그리지 않는다", body.contains("canvas.drawText(\"\$i\""))
        assertFalse(body.contains("routeSweepDeg"))
        assertTrue(body.contains("canvas.drawCircle("))
        assertTrue(body.contains("HudRenderPolicy.ROUNDABOUT_NUMBERLESS_LABEL"))
        assertTrue(hudView.contains("else if (roundaboutNumberless) drawTripleRoundaboutNumberlessDiagram(canvas, w, h)"))
        // 기존 번호 도식 경로는 보존
        assertTrue(hudView.contains("else if (roundaboutShown) drawTripleRoundaboutDiagram(canvas, w, h, state.roundaboutExit)"))
        assertEquals("회전", HudRenderPolicy.ROUNDABOUT_NUMBERLESS_LABEL)
    }

    @Test
    fun `V086_5b 노선번호 방패는 OSM ref 가 있을 때만 도로표지판 상자에 그린다`() {
        // 공용 정책: ref 가 있으면 스펙에 실리고, 없으면 빈 문자열(방패 생략)
        val withRef = TripleRoadSignPolicy.build("right", "80m", "부평IC", "경인고속도로", "도로", ref = "120")
        assertEquals("120", withRef.ref)
        val noRef = TripleRoadSignPolicy.build("right", "80m", "부평IC", "경인고속도로", "도로")
        assertEquals("", noRef.ref)
        val longRef = TripleRoadSignPolicy.build("right", "80m", "부평IC", "경인고속도로", "도로", ref = "1203456789")
        assertEquals(8, longRef.ref.length)
        // 안경 배선: StateMessage.roadRef → HudState.roadRef → build(ref=...) → 상자 오른쪽 방패
        assertTrue(hudView.contains("ref = state.roadRef"))
        assertTrue(hudView.contains("val refText = spec.ref.trim()"))
        assertTrue(hudView.contains("if (refText.isNotBlank()) drawRouteRefShield("))
        assertTrue(hudView.contains("private fun drawRouteRefShield(canvas: Canvas, cx: Float, cy: Float, size: Float, ref: String)"))
        assertTrue(btClient.contains("roadRef = parsed.msg.roadRef"))
        val hs = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(hs.contains("val roadRef: String = \"\""))
    }

    @Test
    fun `V086_6 BT 가 끊기면 옛 회전 안내를 지우고 연결 끊김 배너를 표시한다`() {
        val lat = 37.5
        val lng = 126.7
        val before = HudState(
            latitude = lat, longitude = lng, bearing = 30f, speed = 10f,
            waypoints = listOf(Waypoint(lat, lng), Waypoint(lat + 0.002, lng + 0.002)),
            instruction = "300m 앞 우회전 — 부평IC 방면", maneuver = "right",
            stateManeuver = "right", rawManeuver = "right", distToNextStep = 300.0,
            laneTurns = "R,R,S,S", lanePublic = true, nextTurnManeuver = "left", nextTurnDistM = 120,
            roundaboutExit = 2, roadRef = "120", cameraDistM = 200, speedLimitKmh = 50,
            roadName = "경인고속도로", signBoard = "x", highwayAheads = "y", restAreaName = "행담도",
            restAreaDistM = 1800, restAreaText = "행담도 1.8km", roadAlertKind = "construction", roadAlertText = "공사중",
            etaMinutes = 12, destName = "부평역", remainingDestDistM = 900,
            guideActive = true, guideSeq = 7, btConnected = true, layoutMode = MapLayoutMode.BOTTOM_TRIPLE
        )
        val after = BtDisconnectHudPolicy.clearGuidanceOnDisconnect(before)
        assertFalse(after.btConnected)
        assertEquals("", after.instruction)
        assertEquals("", after.maneuver)
        assertEquals(-1.0, after.distToNextStep, 0.0)
        assertEquals("", after.laneTurns)
        assertFalse(after.lanePublic)
        assertTrue(after.waypoints.isEmpty())
        assertEquals("", after.nextTurnManeuver)
        assertEquals(-1, after.nextTurnDistM)
        assertEquals(-1, after.roundaboutExit)
        assertEquals("", after.roadRef)
        assertEquals(-1, after.cameraDistM)
        assertEquals("", after.signBoard)
        assertEquals("", after.restAreaText)
        assertEquals("", after.roadAlertText)
        assertEquals(-1, after.etaMinutes)
        assertEquals("", after.destName)
        // 재연결 resync 판정에 필요한 정보는 남긴다
        assertTrue(after.guideActive)
        assertEquals(7, after.guideSeq)
        // 위치·설정은 유지
        assertEquals(lat, after.latitude, 0.0)
        assertEquals("경인고속도로", after.roadName)
        assertEquals(MapLayoutMode.BOTTOM_TRIPLE, after.layoutMode)

        // 배너 조건: 길안내 중(!bt && guideActive)에만 표시
        assertTrue(BtDisconnectHudPolicy.shouldShowBanner(after))
        assertFalse(BtDisconnectHudPolicy.shouldShowBanner(after.copy(guideActive = false)))
        assertFalse(BtDisconnectHudPolicy.shouldShowBanner(after.copy(btConnected = true)))
        assertFalse(BtDisconnectHudPolicy.shouldShowBanner(HudState()))
        assertTrue(BtDisconnectHudPolicy.shouldRequestResyncOnReconnect(true, true, true))
        assertFalse(BtDisconnectHudPolicy.shouldRequestResyncOnReconnect(true, true, false))

        // 배너 사각형: 전 해상도에서 화면 안·3분할 띠 위(길안내 요소 비운 자리)
        for ((w, h) in allSizes) {
            val r = HudRenderPolicy.btDisconnectBannerRect(w, h)
            assertTrue("${w.toInt()}x${h.toInt()} 배너 화면 안", r[0] >= 0f && r[2] <= w && r[1] >= 0f && r[3] <= h)
            assertTrue("${w.toInt()}x${h.toInt()} 배너가 띠 위", r[3] <= HudRenderPolicy.tripleBandTop(w, h) + 0.01f)
        }

        // 배선: 연결 해제 시 정책 적용 · HudView 배너 표출 · 재연결 reset 이 maybeRequestResync 앞(즉시 resync)
        assertTrue(btClient.contains("BtDisconnectHudPolicy.clearGuidanceOnDisconnect(currentState)"))
        assertTrue(hudView.contains("drawBtDisconnectNotice(canvas, w, h)"))
        assertTrue(hudView.contains("BtDisconnectHudPolicy.shouldShowBanner(state)"))
        assertTrue(hudView.contains("BtDisconnectHudPolicy.DISCONNECT_TEXT"))
        val resetAt = hudActivity.indexOf("lastResyncGuideSeq = com.rokid.hud.shared.guide.GuideResyncPolicy.GUIDE_SEQ_UNKNOWN")
        val resyncAt = hudActivity.indexOf("maybeRequestResync(displayState)")
        assertTrue("재연결 reset 이 resync 판정보다 먼저", resetAt in 0 until resyncAt)
        assertEquals("폰 연결 끊김 — 안내 멈춤", BtDisconnectHudPolicy.DISCONNECT_TEXT)
    }
}
