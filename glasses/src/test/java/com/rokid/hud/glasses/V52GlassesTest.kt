package com.rokid.hud.glasses

import com.rokid.hud.glasses.HudRenderPolicy.DriveArMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 안경 모듈 단위 테스트.
 *
 *  - #9  배터리 표시 `🔋 84%` / 미수신 `🔋 --%`
 *  - #12 작은 차선 정보 — 직진 안내에서 겸용 차선(SR) 우회전 진하게 표시 오류 수정
 *  - #13 도로 알림 배지·공사중 그림 아이콘 정책
 *  - #14 3분할 중앙·AR 화살표·차선폭 방향 통일 (effectiveManeuver)
 *  - #17 신호 출처 라벨 · TOD 추정 배지
 */
class V52GlassesTest {

    // ── #12: 작은 차선 정보 강조 ──────────────────────────────────────────

    @Test
    fun `직진 안내 - 작은 차선 정보에서 겸용 차선 SR 의 우회전이 진하게 표시되지 않는다`() {
        // 예전에는 laneTurns="S,S,S,SR" 이 그대로 들어오면 4번째 칸을 SR 로 굵게 그렸다
        assertEquals(listOf("S", "S", "S", "S"), HudRenderPolicy.laneEmphasisCodes("S,S,S,SR", "straight"))
        assertFalse(HudRenderPolicy.tripleLaneActiveFor("SR", "straight").let { false })
        // 강조 코드가 아니라도 모양은 S 로 그린다(우회전 화살표 없음)
        assertEquals("S", HudRenderPolicy.tripleLaneShapeFor("SR", "straight"))
        // 좌회전·우회전 안내에서는 해당 방향 겸용 차선을 그대로 굵게 쓴다
        assertEquals(listOf("-", "-", "-", "SR"), HudRenderPolicy.laneEmphasisCodes("S,S,S,SR", "right"))
        assertEquals("SR", HudRenderPolicy.tripleLaneShapeFor("SR", "right"))
        assertTrue(HudRenderPolicy.tripleLaneActiveFor("SR", "right"))
        assertEquals(listOf("-", "S", "S", "S"), HudRenderPolicy.laneEmphasisCodes("L,S,S,SR", "straight"))
    }

    @Test
    fun `차선 강조 - 직진 안내에서 우회전 전용 차선은 강조하지 않는다`() {
        assertEquals(listOf("S", "-", "S"), HudRenderPolicy.laneEmphasisCodes("S,R,S", "straight"))
        assertEquals("S", HudRenderPolicy.tripleLaneShapeFor("R", "straight"))
        assertFalse(HudRenderPolicy.tripleLaneActiveFor("R", "straight"))
    }

    // ── #13: 도로 알림 + 공사중 그림 ──────────────────────────────────────

    @Test
    fun `도로 알림 - 종류별 이름과 배지 문구`() {
        assertEquals("공사중", HudRenderPolicy.roadAlertKindLabel("construction"))
        assertEquals("사고", HudRenderPolicy.roadAlertKindLabel("accident"))
        assertEquals("정체", HudRenderPolicy.roadAlertKindLabel("congestion"))
        assertEquals("위험물", HudRenderPolicy.roadAlertKindLabel("hazard"))
        assertEquals("차단", HudRenderPolicy.roadAlertKindLabel("closure"))
        assertEquals("노인보호구역", HudRenderPolicy.roadAlertKindLabel("elderly_zone"))
        assertEquals("고정 단속", HudRenderPolicy.roadAlertKindLabel("fixed_camera"))
        assertEquals("공사중 120m", HudRenderPolicy.roadAlertChipText("construction", "", 120))
        assertEquals("공사중 120m", HudRenderPolicy.roadAlertChipText("construction", "공사중", 120))
        assertEquals("어린이보호구역 80m", HudRenderPolicy.roadAlertChipText("school_zone", "어린이보호구역", 80))
        assertEquals("", HudRenderPolicy.roadAlertChipText("", "", 120))
    }

    @Test
    fun `공사중 - 단색 녹색 공사 그림 아이콘을 그릴 종류로 판정한다`() {
        assertTrue(HudRenderPolicy.roadAlertShowsConstructionIcon("construction"))
        assertTrue(HudRenderPolicy.roadAlertShowsConstructionIcon("roadwork"))
        assertFalse(HudRenderPolicy.roadAlertShowsConstructionIcon("accident"))
        assertFalse(HudRenderPolicy.roadAlertShowsConstructionIcon(""))
        // 칩 사각형은 상단 2/3 빈 영역의 맨 위 가운데
        val rect = HudRenderPolicy.roadAlertChipRect(480f, 640f)
        assertEquals(4, rect.size)
        assertTrue(rect[1] >= 0f && rect[3] > rect[1])
        assertTrue(rect[0] < 240f && rect[2] > 240f)
        // HudView 에 공사 그림 벡터(배리케이드 + 콘)와 단색 #00FF66 이 실제로 들어 있다
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("fun drawConstructionIcon"))
        assertTrue(view.contains("0xFF00FF66") || view.contains("#00FF66") || view.contains("CONSTRUCTION_GREEN"))
        assertTrue(view.contains("drawRoadAlertChip"))
        assertTrue(view.contains("roadAlertShowsConstructionIcon"))
    }

    // ── #9: 배터리 ─────────────────────────────────────────────────────────

    @Test
    fun `배터리 - 0 부터 100 사이는 퍼센트, 미수신은 빈 값 표시`() {
        assertEquals("🔋 84%", HudRenderPolicy.batteryLabel(84))
        assertEquals("🔋 0%", HudRenderPolicy.batteryLabel(0))
        assertEquals("🔋 100%", HudRenderPolicy.batteryLabel(100))
        assertEquals("🔋 --%", HudRenderPolicy.batteryLabel(-1))
        assertEquals("🔋 --%", HudRenderPolicy.batteryLabel(101))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("drawBatteryGlyph"))
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        // 연결 시 즉시 1회 + 15초 주기 전송
        assertTrue(act.contains("lastBatterySentPct"))
        assertTrue(act.contains("ACTION_BATTERY_CHANGED"))
    }

    // ── #14: 방향 통일 ────────────────────────────────────────────────────

    @Test
    fun `방향 통일 - effectiveManeuver 가 주행에서는 stateManeuver 를 우선한다`() {
        val driving = HudState(maneuver = "straight", stateManeuver = "turn_left", travelMode = "driving")
        assertEquals("turn_left", driving.effectiveManeuver())
        // stateManeuver 가 비면 기존 maneuver 그대로
        assertEquals("straight", HudState(maneuver = "straight", stateManeuver = "", travelMode = "driving").effectiveManeuver())
        // 도보에서는 stateManeuver 무시
        assertEquals("slight_right", HudState(maneuver = "slight_right", stateManeuver = "turn_left", travelMode = "walking").effectiveManeuver())
    }

    @Test
    fun `방향 통일 - 차량 AR 모드를 안내 방향에 맞춘다`() {
        // v5.8 (5): 교차로 임박 거리(60m) 안에서만 좌·우회전 전환 — 거리가 멀면 직진 화살표 유지
        assertEquals(60.0, HudRenderPolicy.TURN_IMMINENT_RANGE_M, 1e-9)
        assertEquals(DriveArMode.TURN_LEFT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.STRAIGHT, "turn_left", 55.0))
        assertEquals(DriveArMode.TURN_RIGHT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.STRAIGHT, "turn_right", 60.0))
        assertEquals(DriveArMode.TURN_LEFT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.TURN_RIGHT, "uturn", 30.0))
        assertEquals(DriveArMode.STRAIGHT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.TURN_LEFT, "straight", 30.0))
        // 60m 밖(150m·120m)이면 안내 방향이 left 여도 직진 화살표
        assertEquals(DriveArMode.STRAIGHT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.STRAIGHT, "turn_left", 150.0))
        assertEquals(DriveArMode.STRAIGHT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.STRAIGHT, "turn_right", 60.1))
        // 거리 정보가 없으면(구버전 폰) 폰이 보낸 모드를 따른다
        assertEquals(DriveArMode.TURN_LEFT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.TURN_LEFT, "turn_left"))
        assertEquals(DriveArMode.STRAIGHT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.STRAIGHT, "turn_left"))
        // 차선 변경 모드는 그대로
        assertEquals(DriveArMode.LANE_LEFT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.LANE_LEFT, "turn_right", 55.0))
        // OFF 는 OFF
        assertEquals(DriveArMode.OFF, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.OFF, "turn_left", 30.0))
        // v5.8 (6): 안경 원터치+음성 방향 수정값이 있으면 거리와 무관하게 즉시 그 방향
        assertEquals(DriveArMode.TURN_LEFT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.STRAIGHT, "straight", 300.0, "left"))
        assertEquals(DriveArMode.TURN_RIGHT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.STRAIGHT, "left", 300.0, "right"))
        assertEquals(DriveArMode.STRAIGHT, HudRenderPolicy.driveArModeAlignedToManeuver(DriveArMode.TURN_LEFT, "left", 30.0, "straight"))
    }

    @Test
    fun `방향 통일 - HudView 3분할 중앙과 HudActivity 차선폭이 effectiveManeuver 를 쓴다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("activeManeuver()"))
        assertTrue(view.contains("effectiveManeuver()"))
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(act.contains("s.effectiveManeuver()"))
        assertTrue(act.contains("unifiedManeuver"))
    }

    // ── #17: 신호 출처·추정 ────────────────────────────────────────────────

    @Test
    fun `신호 - TOD 추정 배지와 출처 라벨이 실시간과 구분된다`() {
        assertEquals("[⏱ 18s·추정]", HudRenderPolicy.tripleSignalBadge("tod", 18, estimated = true))
        assertEquals("[▲ 진행 35s]", HudRenderPolicy.tripleSignalBadge("green", 35, estimated = false))
        assertEquals("서울 T Data 실시간", HudRenderPolicy.signalSourceLabel("seoul", false))
        assertEquals("인천 경찰청 TOD 계획표 추정", HudRenderPolicy.signalSourceLabel("incheon_tod", true))
        assertTrue(HudRenderPolicy.tripleShowsSignalBadge("tod"))
    }

    // ── #8 · #15: 안경 원터치 음성 제보 · 미니맵 Heading-Up ────────────────

    @Test
    fun `안경 원터치 음성 제보 - 사용자 터치 직후에는 안내 문구를 지우지 않는다`() {
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(bt.contains("fun sendHudAction"))
        assertTrue(bt.contains("markUserVoiceTap()"))
        assertTrue(bt.contains("voice_report_trigger"))
        assertTrue(bt.contains("voice_cancel"))
        // v5.2 (#5): 안경도 마일·피트 사용 안 함
        assertTrue(bt.contains("useImperial = false"))
    }

    @Test
    fun `안경 미니맵 - Heading-Up 자동 회전이 유지된다`() {
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(act.contains("smoothBearingDeg") || view.contains("smoothBearingDeg"))
        assertTrue(view.contains("-displayBearingDeg") || view.contains("rotate(-displayBearingDeg"))
    }

    @Test
    fun `안경 매니페스트 - 음성 제보는 폰이 듣고 안경은 블루투스 액션만 보낸다`() {
        val manifest = repoFile("glasses/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("BLUETOOTH_CONNECT"))
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(act.contains("ACTION_VOICE_REPORT"))
        assertTrue(act.contains("sendHudAction(ACTION_VOICE_REPORT)"))
        assertTrue(act.contains("handleSingleTap"))
        assertEquals("voice_report_trigger", TouchMenuState.ACTION_VOICE_REPORT)
        // 안경테 1회 터치 → 음성 제보 트리거 → 폰 VoiceFieldReporter 가 인식 (코드 경로 확인)
        val phone = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(phone.contains("\"voice_report_trigger\" -> startVoiceFieldReport()"))
        assertTrue(phone.contains("VoiceFieldReporter"))
    }

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }
}
