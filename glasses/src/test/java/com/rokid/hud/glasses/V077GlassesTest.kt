package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.77 glasses 회귀 테스트 —
 *  CLEAR-DEPART-TEXT-01 · WALK-TRANSIT-DEMO-ICON-01(이름 라벨·승차 그림) ·
 *  TURN-SPEED-LOOKAHEAD-01(탄력 거리) · BATTERY-VISIBILITY-01(폰 배터리).
 */
class V077GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val hudView: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val policy: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val hudState: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }
    private val btClient: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    // ── 1. TURN-SPEED-LOOKAHEAD-01 · CLEAR-DEPART-TEXT-01: 안경 중앙 안내 ────

    @Test
    fun `V077_g1 안경 중앙 글씨-화살표가 탄력 거리와 회전 통과-출발 제거 정책을 쓴다`() {
        // 안내 문장: TurnLookaheadPolicy.decideInstruction
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.TurnLookaheadPolicy.decideInstruction("))
        // 중앙 화살표(activeManeuver): TurnLookaheadPolicy.decideManeuver
        val am = hudView.substringAfter("private fun activeManeuver(): String =").substringBefore("/**")
        assertTrue(am.contains("com.rokid.hud.shared.guide.TurnLookaheadPolicy.decideManeuver("))
        assertTrue(am.contains("state.turnAheadManeuver"))
        assertTrue(am.contains("state.turnAheadDistM"))
        // tripleCenterManeuver: turnCleared 우선 + 탄력 거리 안이면 다가오는 회전
        val start = hudView.indexOf("private fun tripleCenterManeuver(): String {")
        assertTrue(start > 0)
        val body = hudView.substring(start, start + 900)
        assertTrue(body.contains("if (state.turnCleared) return activeManeuver()"))
        assertTrue(body.contains("TurnLookaheadPolicy.aheadVisible("))
        assertTrue(body.contains("return state.turnAheadManeuver.trim()"))
        // 상태 필드 · 프로토콜 매핑
        assertTrue(hudState.contains("val turnAheadManeuver: String = \"\""))
        assertTrue(hudState.contains("val turnAheadDistM: Int = -1"))
        assertTrue(hudState.contains("val turnAheadInstruction: String = \"\""))
        assertTrue(btClient.contains("turnAheadManeuver = parsed.msg.turnAheadManeuver"))
        assertTrue(btClient.contains("turnAheadDistM = parsed.msg.turnAheadDistM"))
        assertTrue(btClient.contains("turnAheadInstruction = parsed.msg.turnAheadInstruction"))
    }

    @Test
    fun `V077_g2 출발 배지는 출발을 마치면(turnCleared) 지워진다`() {
        assertTrue(hudView.contains("if (state.currentStepIndex == 0 && state.originDetail.isNotBlank() && !state.turnCleared) badges.add(\"출발 \${state.originDetail}\")"))
    }

    // ── 2. WALK-TRANSIT-DEMO-ICON-01: 정류장·역 이름 라벨 + 승차 그림 ────────

    @Test
    fun `V077_g3 미니맵 정류장-역은 이름 라벨을 함께 그리고 겹치면 건너뛴다`() {
        val start = hudView.indexOf("private fun drawTripleTransitPois(")
        assertTrue(start > 0)
        val body = hudView.substring(start, start + 3600)
        assertTrue(body.contains("com.rokid.hud.shared.guide.TransitMapIconPolicy.labelOf(p.name)"))
        assertTrue(body.contains("canvas.drawText(label, tx, s[1] + tp.textSize * 0.36f, tp)"))
        assertTrue(body.contains("RectF.intersects(it, labelRect)"))
        assertTrue(body.contains("labelRect?.let { occupied.add(it) }"))
        // 라벨이 지도 밖으로 나가면 그 아이콘은 건너뛴다
        assertTrue(body.contains("labelRect.left < left + 1f || labelRect.right > left + mw - 1f"))
    }

    @Test
    fun `V077_g4 대중교통 승차 중에는 가운데-미니맵-안내 모양 자체가 버스-지하철-기차 그림이다`() {
        assertTrue(hudView.contains("private fun drawTransitVehicleGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, kind: String)"))
        // 가운데 화살표 자리
        val center = hudView.substringAfter("val rideKind = HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle)").substringBefore("if (distW > 0f) {")
        assertTrue(center.contains("drawTransitVehicleGlyph(canvas, startX + iconSize / 2f, rowCy, iconSize * 1.2f, rideKind)"))
        // 미니맵 내 차 자리
        val mini = hudView.substringAfter("val rideGlyph = HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle)").substringBefore("canvas.restore()")
        assertTrue(mini.contains("drawTransitVehicleGlyph(canvas, carCx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE * 1.35f, rideGlyph)"))
        assertTrue(mini.contains("drawTripleCarArrow(canvas, carCx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, arrowAngle.toFloat())"))
        // 승차 수단이 아니면 기존 화살표
        val glyph = hudView.substringAfter("private fun drawTransitVehicleGlyph(").substringBefore("/**")
        assertTrue(glyph.contains("drawTripleSubwayIcon"))
        assertTrue(glyph.contains("drawTripleTrainIcon"))
        assertTrue(glyph.contains("drawTripleBusIcon"))
    }

    // ── 3. BATTERY-VISIBILITY-01: 폰 배터리 표시 ──────────────────────────────

    @Test
    fun `V077_g5 폰 배터리는 13px 밝은 글씨로 표시하고 미수신-오래됨이면 폰 -- 퍼센트 로 보여 준다`() {
        assertEquals(10f, HudRenderPolicy.TRIPLE_PHONE_BATTERY_TEXT_SIZE, 0.001f)
        assertEquals("폰 84%", HudRenderPolicy.phoneBatteryLabel(84, stale = false))
        assertEquals("폰 --%", HudRenderPolicy.phoneBatteryLabel(-1, stale = true))
        assertEquals("폰 --%", HudRenderPolicy.phoneBatteryLabel(84, stale = true))
        assertTrue(HudRenderPolicy.phoneBatteryStale(-1, 0L, 1_000L))
        assertFalse(HudRenderPolicy.phoneBatteryStale(84, 1_000L, 2_000L))
        assertTrue(HudRenderPolicy.phoneBatteryStale(84, 1_000L, 1_000L + 300_001L))
        // 3분할 상단 우측: 폰 배터리를 숨기지 않고 항상 그린다(밝은 초록 BOLD)
        val top = hudView.substringAfter("private fun drawTopRightBattery(").substringBefore("private fun drawTripleLeftZone(")
        assertTrue(top.contains("HudRenderPolicy.phoneBatteryLabel(state.phoneBatteryPct, phoneStale)"))
        assertTrue(top.contains("Typeface.BOLD"))
        // v0.84 #29: 기본은 상단(13px), 하단 설정일 때만 TRIPLE_PHONE_BATTERY_TEXT_SIZE * batScale
        assertTrue(top.contains("val phoneTextSize = if (topMode) HudRenderPolicy.TOP_PHONE_BATTERY_TEXT_SIZE"))
        assertTrue(top.contains("else HudRenderPolicy.TRIPLE_PHONE_BATTERY_TEXT_SIZE * batScale"))
        assertFalse("if (state.phoneBatteryPct in 0..100) {", top.contains("if (state.phoneBatteryPct in 0..100) {"))
        // 3분할 외 레이아웃 상태줄에도 폰 배터리를 그린다
        val status = hudView.substringAfter("private fun drawStatusBar(").substringBefore("private fun drawModeIndicator(")
        assertTrue(status.contains("HudRenderPolicy.phoneBatteryLabel(state.phoneBatteryPct, phoneStaleNow)"))
        // 수신 시각 기록
        assertTrue(hudState.contains("val phoneBatteryUpdatedAtMs: Long = 0L"))
        assertTrue(btClient.contains("phoneBatteryUpdatedAtMs = if (parsed.msg.phoneBatteryPct in 0..100) System.currentTimeMillis() else 0L"))
        // 정책 상수 문서화 확인
        assertTrue(policy.contains("fun phoneBatteryLabel(pct: Int, stale: Boolean): String"))
    }
}
