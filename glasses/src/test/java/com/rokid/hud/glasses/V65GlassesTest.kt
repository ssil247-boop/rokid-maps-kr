package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.5 안경 테스트 — **순정 내비 알림 연동(미러/브릿지 모드) HUD** 가 `state.mirrorMode == true` 일 때만
 * 단색 `#00FF66` 3분할 연동 HUD 를 그리고, OFF·기본값에서는 v6.4.2 자체 내비 HUD 그대로인지 확인한다.
 */
class V65GlassesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val hudPolicy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    @Test
    fun `V65G_1 mirrorMode 기본값은 false 이고 true 일 때만 연동 HUD 가 활성화된다`() {
        val plain = HudState()
        assertFalse(plain.mirrorMode)
        assertFalse(HudRenderPolicy.mirrorHudActive(plain.mirrorMode))
        assertTrue(HudRenderPolicy.mirrorHudActive(true))
        // HudView: BOTTOM_TRIPLE + mirrorMode 일 때만 drawMirrorLayout
        assertTrue(hudView.contains("val mirror = mode == MapLayoutMode.BOTTOM_TRIPLE && HudRenderPolicy.mirrorHudActive(state.mirrorMode)"))
        assertTrue(hudView.contains("MapLayoutMode.BOTTOM_TRIPLE -> if (mirror) drawMirrorLayout(canvas, w, h) else drawTripleLayout(canvas, w, h)"))
    }

    @Test
    fun `V65G_2 직진 중에는 가운데 60퍼센트를 비우고 회전 300m 이내에만 4칸 보조 차선 힌트를 띄운다`() {
        // 직진 — 항상 비움
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "straight", 100, "직진 → 직진 차선"))
        assertTrue(HudRenderPolicy.mirrorCenterBlank(true, "straight", 100, "직진 → 직진 차선"))
        // 우회전 300m 이내 + 힌트 있음 → 4칸 힌트
        assertTrue(HudRenderPolicy.mirrorCenterLaneVisible(true, "right", 300, "우회전 → 우측 차선"))
        assertFalse(HudRenderPolicy.mirrorCenterBlank(true, "right", 300, "우회전 → 우측 차선"))
        // 300m 밖 · 힌트 없음 · mirrorMode OFF → 비움
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "right", 301, "우회전 → 우측 차선"))
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "right", 120, ""))
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(false, "right", 120, "우회전 → 우측 차선"))
        assertEquals(300, HudRenderPolicy.MIRROR_LANE_HINT_RANGE_M)
        // 4칸 셀 코드 · 단순 방향 힌트 폴백
        assertEquals(listOf("S", "S", "R", "R"), HudRenderPolicy.mirrorLaneCells("right", "S,S,R,R", "x"))
        assertEquals(4, HudRenderPolicy.mirrorLaneCells("right", "", "우회전 → 우측 차선").size)
    }

    @Test
    fun `V65G_3 연동 HUD 는 상단 칩_배터리 가운데 힌트 하단 3분할을 단색으로 그린다`() {
        // 단색 #00FF66 계열 그린 사용
        assertTrue(hudPolicy.contains("fun mirrorHudActive("))
        assertTrue(hudPolicy.contains("fun mirrorSourceLabel("))
        assertTrue(hudPolicy.contains("fun mirrorChipSourceLabel("))
        assertTrue(hudPolicy.contains("fun mirrorCenterLaneVisible("))
        assertTrue(hudPolicy.contains("fun mirrorCenterBlank("))
        assertTrue(hudPolicy.contains("fun mirrorLaneCells("))
        assertTrue(hudPolicy.contains("fun mirrorMiniMapVisible("))
        assertTrue(hudPolicy.contains("fun mirrorJunctionBoxVisible("))
        assertTrue(hudPolicy.contains("fun mirrorEtaRect("))
        // 상단: 단속/공사 칩 + 배터리%
        assertTrue(hudView.contains("drawMirrorTopArea(canvas, w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorChipRect(w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorBatteryRect(w, h)"))
        // 가운데: 4칸 보조 차선 · 분기 박스
        assertTrue(hudView.contains("drawMirrorLaneHintIfNeeded(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorJunctionBoxIfNeeded(canvas, w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorLaneCells(maneuver, state.mirrorLaneCodes, hint)"))
        // 하단 3분할: 속도+제한속도 / 화살표+거리+도로+출처(대중교통 요약) / 도착시각·남은시간·나침반(또는 미니맵)
        assertTrue(hudView.contains("drawMirrorLeftZone(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorCenterZone(canvas, w, h)"))
        assertTrue(hudView.contains("drawMirrorRightZone(canvas, w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorSpeedRect(w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorLimitRect(w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorSourceLabel(state.mirrorSource)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorEtaRect(w, h)"))
        assertTrue(hudView.contains("HudRenderPolicy.mirrorRemainRect(w, h)"))
        assertTrue(hudView.contains("drawCompass("))
        assertTrue(hudView.contains("drawMirrorMiniMap(canvas, w, h)"))
        assertTrue(hudView.contains("순정 연동 ON"))
    }

    @Test
    fun `V65G_4 대중교통_도보 요약도 연동 HUD 가운데에 표시된다`() {
        assertTrue(hudView.contains("state.transitArrivalText"))
        assertTrue(hudPolicy.contains("fun mirrorSourceLabel("))
        assertEquals("네이버내비 알림", HudRenderPolicy.mirrorSourceLabel("naver"))
        assertEquals("티맵 알림", HudRenderPolicy.mirrorSourceLabel("tmap"))
        assertEquals("카카오내비 알림", HudRenderPolicy.mirrorSourceLabel("kakao"))
        assertEquals("순정 내비 알림", HudRenderPolicy.mirrorSourceLabel(""))
        // 연동 상태 필드가 HudState 에 있다(BluetoothClient 가 파싱해 옮긴다)
        val state = HudState(
            mirrorMode = true, mirrorSource = "tmap", mirrorEtaText = "도착 19:12",
            mirrorRemainText = "남은 38분 · 24.5km", mirrorLaneHint = "우회전 → 우측 차선",
            mirrorChipText = "단속 250m (50km/h)", mirrorChipKind = "camera_noti"
        )
        assertTrue(state.mirrorMode)
        assertEquals("tmap", state.mirrorSource)
        assertEquals("단속 250m (50km/h)", state.mirrorChipText)
        assertTrue(btClient.contains("mirrorMode = parsed.msg.mirrorMode"))
        assertTrue(btClient.contains("mirrorSource = parsed.msg.mirrorSource"))
    }

    @Test
    fun `V65G_5 v6_4_2 전용 SPP UUID 우선 연결 순서는 그대로다`() {
        assertTrue(btClient.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(btClient.contains("SppLinkPolicy.orderBondedDevices("))
        assertTrue(btClient.contains("hello_ack"))
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", com.rokid.hud.shared.protocol.ProtocolConstants.BALNI_NAV_UUID.toString())
    }
}
