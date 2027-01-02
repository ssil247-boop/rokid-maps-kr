package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.78 glasses 회귀 테스트 —
 *  WALK-DEMO-SIMPLE-TURN-01 · ROUNDABOUT-DIAGRAM-01 · DOUBLE-JCT-DIAGRAM-01 ·
 *  TUNNEL-DR-01 · JUNCTION-COMPARE-01 · TOLLGATE-LANE-01.
 */
class V078GlassesTest {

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

    // ── 1. WALK-DEMO-SIMPLE-TURN-01 ─────────────────────────────────────────

    @Test
    fun `V078_g1 도보 화면은 왼쪽-오른쪽-직진과 횡단보도 문구만 쓴다`() {
        // aria: activeInstruction 이 도보에서 WalkSimpleTurnPolicy.displayText 를 쓴다
        assertTrue(hudView.contains("WalkSimpleTurnPolicy.displayText("))
        assertTrue(hudView.contains("WalkSimpleTurnPolicy.turnWord("))
        assertTrue(hudView.contains("WalkSimpleTurnPolicy.crosswalkCue("))
        assertTrue(hudView.contains("private fun rawWalkInstruction(): String"))
        // 도보 가운데 큰 글씨는 방향 단어
        val start = hudView.indexOf("val walkWord = if (isWalkingHud()) {")
        assertTrue(start > 0)
        val body = hudView.substring(start, start + 500)
        assertTrue(body.contains("WalkSimpleTurnPolicy.turnWord(activeManeuver(), rawWalkInstruction())"))
        assertTrue(body.contains("walkWord.isNotBlank() -> walkWord"))
        // 도보 도로명 줄은 횡단보도가 우선
        assertTrue(hudView.contains("walkingCross.isNotBlank() -> walkingCross"))
        // 상태 필드·프로토콜 매핑은 없다(기존 instruction/maneuver 를 안경에서 단순화)
        assertTrue(policy.contains("fun walkingInstruction("))
    }

    // ── 2. ROUNDABOUT-DIAGRAM-01 ────────────────────────────────────────────

    @Test
    fun `V078_g2 회전교차로 출구 도식은 lanePublic 없이도 그린다`() {
        assertTrue(hudView.contains("private fun drawTripleRoundaboutDiagram(canvas: Canvas, w: Float, h: Float, exitNumber: Int)"))
        assertTrue(hudView.contains("else if (roundaboutShown) drawTripleRoundaboutDiagram(canvas, w, h, state.roundaboutExit)"))
        assertTrue(hudView.contains("HudRenderPolicy.isRoundaboutManeuver(activeManeuver())"))
        val start = hudView.indexOf("private fun drawTripleRoundaboutDiagram(")
        val body = hudView.substring(start, start + 4200)
        assertTrue(body.contains("RoundaboutDiagramPolicy.exitCount(exitNumber)"))
        assertTrue(body.contains("RoundaboutDiagramPolicy.routeSweepDeg(exitNumber, count)"))
        assertTrue(body.contains("RoundaboutDiagramPolicy.label(exitNumber)"))
        // lanePublic 조건 없이 그린다 — 함수 안에 lanePublic 이 없다
        assertFalse(body.contains("lanePublic"))
        // 정책·프로토콜 배선
        assertTrue(policy.contains("fun tripleShowsRoundaboutDiagram("))
        assertTrue(policy.contains("fun tripleRoundaboutRect("))
        assertTrue(hudState.contains("val roundaboutExit: Int = -1"))
        assertTrue(btClient.contains("roundaboutExit = parsed.msg.roundaboutExit"))
        // 겹침 0 검사
        assertTrue(HudRenderPolicy.tripleRoundaboutNoOverlap(480f, 640f))
        assertTrue(HudRenderPolicy.tripleRoundaboutNoOverlap(320f, 480f))
        assertTrue(HudRenderPolicy.tripleShowsRoundaboutDiagram("roundabout", 3))
        assertFalse(HudRenderPolicy.tripleShowsRoundaboutDiagram("left", 0))
    }

    // ── 3. DOUBLE-JCT-DIAGRAM-01 ────────────────────────────────────────────

    @Test
    fun `V078_g3 고속 2연속 분기는 결합 도식을 그리고 다음 회전 한 줄 예고를 숨긴다`() {
        assertTrue(hudView.contains("com.rokid.hud.shared.guide.DoubleJctPolicy.decode(state.doubleJct)"))
        assertTrue(hudView.contains("if (doubleJct != null) drawTripleDoubleJctDiagram(canvas, w, h, doubleJct)"))
        assertTrue(hudView.contains("private fun drawTripleDoubleJctDiagram(canvas: Canvas, w: Float, h: Float, j: com.rokid.hud.shared.guide.DoubleJct)"))
        val start = hudView.indexOf("private fun drawTripleDoubleJctDiagram(")
        val body = hudView.substring(start, start + 3800)
        assertTrue(body.contains("j.firstSide == \"left\""))
        assertTrue(body.contains("j.secondSide == \"left\""))
        // v0.82 (#15): 위=2단계 출구+간격 거리, 아래=1단계 진출(정책 함수로 위/아래 라벨)
        assertTrue(body.contains("DoubleJctPolicy.diagramBottomLabel(j)"))
        assertTrue(body.contains("j.secondLabel"))
        assertTrue(body.contains("DoubleJctPolicy.gapLabel(j)"))
        // 2연속 분기 도식이 있으면 `이어서 110m ↰` 한 줄 예고는 그리지 않는다
        assertTrue(hudView.contains("&& !HudRenderPolicy.tripleShowsDoubleJct(state.doubleJct)"))
        // 정책 겹침 0
        assertTrue(HudRenderPolicy.tripleShowsDoubleJct("R|L|180|320|42번 출구|43번 출구"))
        assertFalse(HudRenderPolicy.tripleShowsDoubleJct(""))
        assertEquals("이어서 180m", HudRenderPolicy.tripleDoubleJctLabel("R|L|180|320|42번 출구|43번 출구"))
        assertEquals("", HudRenderPolicy.tripleDoubleJctLabel(""))
        assertTrue(HudRenderPolicy.tripleDoubleJctNoOverlap(480f, 640f))
        assertTrue(HudRenderPolicy.tripleDoubleJctNoOverlap(320f, 480f))
        // 상태·프로토콜
        assertTrue(hudState.contains("val doubleJct: String = \"\""))
        assertTrue(btClient.contains("doubleJct = parsed.msg.doubleJct"))
    }

    // ── 4. TUNNEL-DR-01 ─────────────────────────────────────────────────────

    @Test
    fun `V078_g4 터널 GPS 끊김 추정 중에는 상태줄이 GPS 끊김 추정이다`() {
        val start = hudView.indexOf("private fun gpsStatusLabel(): String {")
        val body = hudView.substring(start, start + 600)
        assertTrue(body.contains("if (state.gpsEstimate) return com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.STATUS_ESTIMATE"))
        assertTrue(hudView.contains("TunnelDeadReckoningPolicy.STATUS_ESTIMATE"))
        assertTrue(hudState.contains("val gpsEstimate: Boolean = false"))
        assertTrue(btClient.contains("gpsEstimate = parsed.msg.gpsEstimate"))
        assertEquals("GPS 끊김 · 추정", com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.STATUS_ESTIMATE)
    }

    // ── 5. JUNCTION-COMPARE-01 ──────────────────────────────────────────────

    @Test
    fun `V078_g5 지하차도-고가-Y자-5거리 비교 도식이 안경에 연결돼 있다`() {
        assertTrue(hudView.contains("HudRenderPolicy.tripleJunctionCompareKind("))
        assertTrue(hudView.contains("else if (compareKind.isNotEmpty()) drawTripleJunctionCompare(canvas, w, h, compareKind)"))
        assertTrue(hudView.contains("private fun drawTripleJunctionCompare(canvas: Canvas, w: Float, h: Float, kind: String)"))
        assertTrue(hudView.contains("private fun drawTripleUnderpassCompare(canvas: Canvas, w: Float, h: Float)"))
        assertTrue(hudView.contains("private fun drawTripleOverpassCompare(canvas: Canvas, w: Float, h: Float, highlightLeft: Boolean = false)"))
        assertTrue(hudView.contains("private fun drawTripleYForkGraphic(canvas: Canvas, w: Float, h: Float)"))
        assertTrue(hudView.contains("private fun drawTripleFiveWayDiagram(canvas: Canvas, w: Float, h: Float)"))
        // 지하차도 비교: X 자리 표시 + 라벨
        // v1.01 (#3): 사선 옹벽·깊이 리브·원형 × 가 추가되며 본문이 길어졌다 — 함수 끝까지 본다
        val start = hudView.indexOf("private fun drawTripleUnderpassCompare(")
        val body = hudView.substring(start, start + 5600)
        assertTrue(body.contains("JunctionComparePolicy.underpassCompareLabel(state.underpass)"))
        assertTrue(body.contains("JunctionComparePolicy.underpassSideIsLeft(state.underpass)"))
        // 고가 비교
        val ov = hudView.substring(hudView.indexOf("private fun drawTripleOverpassCompare("), hudView.indexOf("private fun drawTripleOverpassCompare(") + 3200)
        assertTrue(ov.contains("JunctionComparePolicy.overpassCompareLabel(state.structureKind)"))
        assertTrue(ov.contains("JunctionComparePolicy.overpassHighlight(state.structureKind)"))
        // Y자·5거리
        val yf = hudView.substring(hudView.indexOf("private fun drawTripleYForkGraphic("), hudView.indexOf("private fun drawTripleYForkGraphic(") + 3000)
        assertTrue(yf.contains("JunctionComparePolicy.yForkSide(activeManeuver(), activeInstruction())"))
        assertTrue(yf.contains("JunctionComparePolicy.yForkLabel(activeManeuver(), activeInstruction())"))
        val fw = hudView.substring(hudView.indexOf("private fun drawTripleFiveWayDiagram("), hudView.indexOf("private fun drawTripleFiveWayDiagram(") + 3400)
        assertTrue(fw.contains("JunctionComparePolicy.fiveWayArms()"))
        assertTrue(fw.contains("JunctionComparePolicy.fiveWayHighlightIndex(activeManeuver(), activeInstruction())"))
        assertTrue(fw.contains("JunctionComparePolicy.fiveWayLabel(activeManeuver(), activeInstruction())"))
        // 정책 겹침 0
        assertTrue(HudRenderPolicy.tripleJunctionCompareNoOverlap(480f, 640f))
        assertTrue(HudRenderPolicy.tripleJunctionCompareNoOverlap(320f, 480f))
        assertEquals("UNDERPASS_SPLIT", HudRenderPolicy.tripleJunctionCompareKind("side", "", "", ""))
        assertEquals("OVERPASS_SPLIT", HudRenderPolicy.tripleJunctionCompareKind("", "overpass_side", "", ""))
        assertEquals("Y_FORK", HudRenderPolicy.tripleJunctionCompareKind("", "", "fork_right", "갈림길"))
        assertEquals("FIVE_WAY", HudRenderPolicy.tripleJunctionCompareKind("", "", "left", "오거리"))
        assertEquals("", HudRenderPolicy.tripleJunctionCompareKind("", "", "left", "좌회전"))
    }

    // ── 6. TOLLGATE-LANE-01 ─────────────────────────────────────────────────

    @Test
    fun `V078_g6 요금소는 기존 통행료 줄과 함께 하이패스-30km_h 큐 배너를 띄운다`() {
        assertTrue(hudView.contains("HudRenderPolicy.tripleShowsTollCue(state.tollName, state.tollDistM)"))
        assertTrue(hudView.contains("private fun drawTripleTollCueBanner(canvas: Canvas, w: Float, h: Float)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleTollCueText(state.tollName, state.tollDistM)"))
        assertTrue(hudView.contains("TollgateCuePolicy.CUE_HIPASS"))
        assertTrue(hudView.contains("TollgateCuePolicy.CUE_SPEED"))
        assertTrue(policy.contains("fun tripleShowsTollCue("))
        assertTrue(policy.contains("fun tripleTollCueText("))
        assertEquals("하이패스 차로 확인 · 30km/h", HudRenderPolicy.tripleTollCueText("인천TG", 420))
        assertEquals("", HudRenderPolicy.tripleTollCueText("인천TG", 501))
        assertEquals("", HudRenderPolicy.tripleTollCueText("", 420))
        assertTrue(HudRenderPolicy.tripleTollCueNoOverlap(480f, 640f))
        assertTrue(HudRenderPolicy.tripleTollCueNoOverlap(320f, 480f))
        // 기존 통행료 한 줄은 그대로 남는다
        val tollLine = HudRenderPolicy.tripleTollLine("인천TG", 2100, "estimate", 420)
        assertTrue(tollLine.contains("인천TG"))
        assertTrue(tollLine.contains("2,100원"))
        assertTrue(tollLine.contains("예상 요금·출처 미확인"))
        // 차로 번호를 지어내는 문구가 없다
        val start = hudView.indexOf("private fun drawTripleTollCueBanner(")
        val body = hudView.substring(start, start + 2000)
        assertTrue(body.contains("차로 번호는 안내하지 않습니다"))
        assertFalse(body.contains("1차로"))
    }
}
