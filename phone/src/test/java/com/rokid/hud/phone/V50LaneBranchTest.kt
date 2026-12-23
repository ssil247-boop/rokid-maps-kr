package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v5.0 **2.5D 차선 분기 다이어그램** 정책 단위 테스트(폰 전면 지도 카드).
 *
 *  - 교차로·IC/JC·진출입로 접근 400m 이내에만 보인다(400m 초과·도착·직진 일반로는 숨김)
 *  - `turn:lanes` 코드(L/L/-/-)를 차선으로, 쓸 수 있는 차로를 강조
 *  - 방면 라벨(`만수사거리 우회전`), 분기 방향(좌/우/직진), IC/JC 판정
 */
class V50LaneBranchTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    @Test
    fun `교차로 우회전 400m 이내에서 2_5D 분기 그림이 보인다`() {
        val m = LaneBranchPolicy.build(180.0, "right", "우회전 — 만수사거리", "S,S,R")
        assertTrue(m.visible)
        assertEquals(3, m.lanes.size)
        assertEquals(listOf(2), m.highlight) // 3번째 차선(R) 강조
        assertTrue(m.lanes[2].active)
        assertTrue("S 도 직진 가능 차선(valid)", m.lanes[0].active)
        assertFalse("강조는 우회전 차선 하나만", m.highlight.contains(0))
        assertEquals("right", m.maneuver)
        assertEquals("right", m.branchSide)
        assertEquals("만수사거리 우회전", m.label)
        assertEquals(180, m.distM)
        assertFalse(m.junction)
    }

    @Test
    fun `IC_JC 진출입로는 분기 표시와 함께 보인다`() {
        val ic = LaneBranchPolicy.build(350.0, "straight", "서인천IC 진출", "S,S,-")
        assertTrue(ic.visible)
        assertTrue(ic.junction)
        assertTrue(ic.label.contains("서인천IC"))
        assertEquals("S", ic.lanes[0].code)
        assertFalse(ic.lanes[2].active)
        assertTrue(LaneBranchPolicy.isJunction("서인천IC 진출"))
        assertTrue(LaneBranchPolicy.isJunction("분기점 합류"))
        assertFalse(LaneBranchPolicy.isJunction("우회전 — 만수사거리"))
        assertTrue(LaneBranchPolicy.isIntersection("만수사거리 우회전"))
    }

    @Test
    fun `400m 을 넘거나 일반 직진·도착이면 숨긴다`() {
        assertFalse(LaneBranchPolicy.build(400.1, "right", "우회전 — 만수사거리", "S,R").visible)
        assertFalse(LaneBranchPolicy.build(-1.0, "right", "우회전", "S,R").visible)
        assertFalse(LaneBranchPolicy.build(Double.NaN, "right", "우회전", "S,R").visible)
        assertFalse(LaneBranchPolicy.build(50.0, "arrive", "목적지 도착", "").visible)
        assertFalse(LaneBranchPolicy.build(150.0, "straight", "직진 — 큰길", "S,S,S").visible)
        // 경계 400m 은 보인다
        assertTrue(LaneBranchPolicy.build(400.0, "left", "좌회전 — 시청앞", "L,L,S").visible)
    }

    @Test
    fun `차선 정보가 없으면 회전 방향으로 기본 차선을 만든다`() {
        // v0.70 (LA-05): 안경 기본 4칸과 통일 — 우회전은 끝차로, 유턴은 U
        val right = LaneBranchPolicy.build(100.0, "right", "우회전 — 만수사거리", "")
        assertEquals(listOf("-", "-", "-", "R"), right.lanes.map { it.code })
        assertEquals(listOf(3), right.highlight)
        val left = LaneBranchPolicy.build(100.0, "left", "좌회전 — 시청앞", null)
        assertEquals(listOf("L", "-", "-", "-"), left.lanes.map { it.code })
        assertEquals("left", left.branchSide)
        val straight = LaneBranchPolicy.build(250.0, "straight", "만수 교차로", "")
        assertEquals(listOf("S", "S", "S", "S"), straight.lanes.map { it.code })
        assertEquals("straight", straight.branchSide)
    }

    @Test
    fun `좌회전과 유턴은 왼쪽 분기로 그린다`() {
        assertEquals("left", LaneBranchPolicy.branchDirection("left", "좌회전 — 시청앞"))
        assertEquals("uturn", LaneBranchPolicy.branchDirection("uturn", "유턴"))
        assertEquals("right", LaneBranchPolicy.branchDirection("right", "우회전 — 만수사거리"))
        val uturn = LaneBranchPolicy.build(100.0, "uturn", "유턴", "U,-,-")
        assertEquals("left", uturn.branchSide)
        assertEquals("uturn", uturn.maneuver)
    }

    @Test
    fun `라벨은 방면 지명 뒤에 회전 이름을 붙인다`() {
        assertEquals("만수사거리 우회전", LaneBranchPolicy.buildLabel("우회전 — 만수사거리", "right"))
        assertEquals("시청앞 좌회전", LaneBranchPolicy.buildLabel("시청앞 좌회전", "left"))
        assertEquals("우회전", LaneBranchPolicy.buildLabel("우회전", "right"))
        assertEquals("직진", LaneBranchPolicy.buildLabel("", "straight"))
        assertEquals("서인천IC 진출", LaneBranchPolicy.buildLabel("서인천IC 진출", "straight"))
    }

    @Test
    fun `폰 화면 배선 - navOverlay 카드와 서비스 모델 연결이 있다`() {
        val layout = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        assertTrue(layout.contains("com.rokid.hud.phone.LaneBranchDiagramView"))
        assertTrue(layout.contains("android:id=\"@+id/navLaneBranchView\""))
        val view = repoFile("phone/src/main/java/com/rokid/hud/phone/LaneBranchDiagramView.kt").readText()
        assertTrue(view.contains("fun bind(m: LaneBranchModel?)"))
        assertTrue(view.contains("canvas.drawPath(branch, greenStrokePaint)"))
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("fun laneBranchModel(): LaneBranchModel"))
        assertTrue(svc.contains("LaneBranchPolicy.build(frame.distToNextStep, frame.maneuver, frame.instruction, frame.laneTurns)"))
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("navLaneBranchView.bind("))
    }
}
