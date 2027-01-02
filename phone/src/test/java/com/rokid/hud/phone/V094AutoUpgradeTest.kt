package com.rokid.hud.phone

import com.rokid.hud.shared.guide.RightPovLabelPolicy
import com.rokid.hud.shared.guide.RightPovPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.94 (versionCode 100) 펌업 4건 테스트 — 폰·안경 배선 + 정책 + 3경로.
 *  #1 `OVERPASS-POV-PERSPECTIVE-01`   · #2 `UNDERPASS-POV-PERSPECTIVE-01`
 *  #3 `HWY-ENTRY-POV-PERSPECTIVE-01`  · #4 `EXIT-THEN-TURN-CHAIN-POV-01`
 *
 * 확정 배치: **우측 칸 전용**(하단 3분할 유지 · 좌 속도/ETA + 중앙 미니 지도 고정).
 */
class V094AutoUpgradeTest {

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val view by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val renderPolicy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }

    // ── 우측 칸 전용 POV 배치 ───────────────────────────────────────────────

    @Test
    fun `V094 안경 - 우측 칸 전용 POV 전환과 자동 복귀_하단 3분할 좌우 고정`() {
        assertTrue(view.contains("private fun rightPovNow(): com.rokid.hud.shared.guide.RightPovPolicy.Pov?"))
        assertTrue(view.contains("private fun drawTripleRightPovZone(canvas: Canvas, w: Float, h: Float, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov)"))
        val start = view.indexOf("private fun drawTripleLayout(")
        val end = view.indexOf("private fun drawTripleSignBoard(")
        assertTrue(start > 0 && end > start)
        val block = view.substring(start, end)
        // 평상시 3분할 그대로 → 우측(안내) 칸만 POV 도식으로 교체, 좌 속도/중앙 미니 지도는 유지
        assertTrue(block.contains("val pov = rightPovNow()"))
        assertTrue(block.contains("if (pov != null) drawTripleRightPovZone(canvas, w, h, pov) else drawTripleCenterZone(canvas, w, h)"))
        assertTrue(block.contains("drawTripleLeftZone(canvas, w, h)"))
        assertTrue(block.contains("drawTripleMiniMap(canvas, w, h)"))
        // 상단은 순검정 유지 — POV 모드에서는 상단 이정표·간판을 그리지 않는다
        assertTrue(block.contains("if (pov == null) drawTripleHighwaySignboard(canvas, w, h)"))
        assertTrue(block.contains("if (pov == null) drawTripleSignBoard(canvas, w, h)"))
        // 전체 원근 3차선(v0.93)보다 우측 칸 POV 가 우선한다
        assertTrue(view.contains("if (pov == null && perspectiveModeActive()) {"))
        assertTrue(view.contains("// v0.94: 고가도로·지하차도·고속 진입(및 출구 직후 연속 회전)은 우측 칸 전용 POV 도식이 우선한다"))
        assertTrue(view.contains("if (rightPovNow() != null) return false"))
        // 자동 복귀: 폰이 상태를 지우면 resolve 가 null → 평상시 3분할
        assertTrue(RightPovPolicy.resolve().let { it == null })
        // POV 는 실제 데이터가 있을 때만 — 도보·도착·주차장·눈피로 최소모드에서는 끄고, 추정 금지
        assertTrue(view.contains("if (!isDriving() || isWalkingHud() || isArrivedScreen() || state.instruction.isBlank()) return null"))
        assertTrue(view.contains("if (state.indoorParking || !state.v5ExtrasEnabled) return null"))
        assertTrue(view.contains("if (eyeMinimalNow()) return null"))
        assertTrue(view.contains("instruction = state.instruction, maneuver = tripleCenterManeuver(),"))
        assertTrue(view.contains("structureKind = state.structureKind, structureName = state.structureName,"))
        assertTrue(view.contains("underpass = state.underpass, underpassName = state.underpassName,"))
        assertTrue(view.contains("nextTurnManeuver = state.nextTurnManeuver, nextTurnInstruction = state.nextTurnInstruction,"))
        assertTrue(view.contains("distToNextStep = effectiveStepDistance(),"))
        assertTrue(view.contains("speedKmh = (state.speed * 3.6f).toDouble()"))
    }

    @Test
    fun `V094 안경 - 네 종류 POV 도식이 한 함수 세트로 그려지고 방향 SSOT 를 쓴다`() {
        assertTrue(view.contains("private fun drawPovDiagram(canvas: Canvas, r: FloatArray, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov)"))
        assertTrue(view.contains("private fun drawPovOverpass(canvas: Canvas, r: FloatArray)"))
        assertTrue(view.contains("private fun drawPovUnderpass(canvas: Canvas, r: FloatArray)"))
        assertTrue(view.contains("private fun drawPovHwyEntry(canvas: Canvas, r: FloatArray, side: Int)"))
        assertTrue(view.contains("private fun drawPovExitChain(canvas: Canvas, w: Float, h: Float, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov)"))
        assertTrue(view.contains("private fun drawPovExitChainDiagram(canvas: Canvas, r: FloatArray, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov)"))
        assertTrue(view.contains("private fun drawPovDistance("))
        assertTrue(view.contains("private fun drawPovName("))
        assertTrue(view.contains("KIND_OVERPASS -> drawPovOverpass(canvas, r)"))
        assertTrue(view.contains("KIND_UNDERPASS -> drawPovUnderpass(canvas, r)"))
        assertTrue(view.contains("KIND_HWY_ENTRY -> drawPovHwyEntry(canvas, r, pov.side)"))
        // 방향 SSOT — 고속 진입 좌/우 미러, 출구 좌/우 + 연속 회전 좌/우 조합
        assertTrue(view.contains("val b = PovBox(r, 172f, 89f, side < 0)"))
        assertTrue(view.contains("val b = PovBox(r, 120f, 114f, pov.side < 0)"))
        assertTrue(view.contains("val opposite = pov.turnSide * pov.side < 0"))
        assertTrue(view.contains("drawPovBoxedArrow(canvas, r1[0], r1[1] + (h1 - icon) / 2f, icon, pov.side < 0, hudBrightGreen, 255)"))
        assertTrue(view.contains("drawPovBoxedArrow(canvas, r2[0], r2[1] + (h2 - icon) / 2f, icon, pov.turnSide < 0, hudGreen, 235)"))
        // 도식·글자 모두 우측 칸 상자(HudRenderPolicy.pov*Rect) 안에서만 그린다
        assertTrue(view.contains("HudRenderPolicy.povDiagramRect(w, h, state.mapOnRight, state.batteryBottom)"))
        assertTrue(view.contains("HudRenderPolicy.povDistanceRect(w, h, state.mapOnRight, state.batteryBottom)"))
        assertTrue(view.contains("HudRenderPolicy.povNameRect(w, h, state.mapOnRight, state.batteryBottom)"))
        assertTrue(view.contains("HudRenderPolicy.povChainLine1Rect(w, h, state.mapOnRight, state.batteryBottom)"))
        assertTrue(view.contains("HudRenderPolicy.povChainLine2Rect(w, h, state.mapOnRight, state.batteryBottom)"))
        assertTrue(view.contains("HudRenderPolicy.povChainDiagramRect(w, h, state.mapOnRight, state.batteryBottom)"))
    }

    // ── #1 고가도로 ────────────────────────────────────────────────────────

    @Test
    fun `V094_1 고가도로 진입 도식 - 굵은 Deck 외곽선 2줄 교각 2개 곡선 화살표 흐린 아래길`() {
        val start = view.indexOf("private fun drawPovOverpass(")
        val end = view.indexOf("private fun drawPovUnderpass(")
        assertTrue(start > 0 && end > start)
        val block = view.substring(start, end)
        assertTrue("교각 2개", block.contains("listOf(0.645f to 12f, 0.82f to 10.5f)"))
        assertTrue("Deck 외곽선 2줄", block.contains("povBandEdges(center, b.sz(26f), b.sz(8f))"))
        assertTrue("흐린 아래길 분리선 2줄", block.contains("b.p(92f, 68f), b.p(168f, 68f)") && block.contains("b.p(104f, 79f), b.p(168f, 79f)"))
        assertTrue("밝게 채운 곡선 진입 화살표", block.contains("povFilledArrow(canvas, center.subList(0, cut + 1), bright, b.sz(12.5f), b.sz(25f), b.sz(20f), halo = true)"))
        // 잔선(가드레일 세로 살)·하단 3버튼·글자 없이 도형만 — 회전 버튼/차선 화살표/텍스트를 그리지 않는다
        assertFalse("하단 3버튼 없음", block.contains("drawTripleLaneShape"))
        assertFalse("글자 없음", block.contains("canvas.drawText"))
        assertFalse("가드레일 세로 살(반복 세로선) 금지", block.contains("for (k in 0 until"))
    }

    // ── #2 지하차도 ─────────────────────────────────────────────────────────

    @Test
    fun `V094_2 지하차도 진입 도식 - 옆길은 평행 외곽선 2줄만_점선 화살표 라벨 0개`() {
        val start = view.indexOf("private fun drawPovUnderpass(")
        val end = view.indexOf("private fun drawPovHwyEntry(")
        assertTrue(start > 0 && end > start)
        val block = view.substring(start, end)
        assertTrue(block.contains("HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES"))
        assertTrue(block.contains("★ 오른쪽 지상 옆길: 진입 차로 오른쪽 외곽선과 평행한 외곽선 2줄만(점선·화살표·라벨 없음)"))
        assertFalse("옆길 가운데 점선 금지", block.contains("DashPathEffect"))
        assertFalse("옆길 화살표 금지", block.contains("drawSolidSideHintArrow") || block.contains("forkArrowHead"))
        assertFalse("옆길 라벨 금지", block.contains("옆길\""))
        // 화살표는 터널 안으로 들어가는 밝은 ↑ 하나뿐
        assertEquals(1, Regex("povFilledArrow\\(").findAll(block).count())
        assertTrue(block.contains("povFilledArrow(canvas, listOf(b.p(80f, 81f), b.p(80f, 39f)), bright, b.sz(14f), b.sz(33f), b.sz(21f), halo = false)"))
        // 터널 아치 2겹(바깥·안쪽) + 발치 연결
        assertEquals(2, Regex("povPortalPoints\\(").findAll(block).count())
        // 손그림 원칙 플래그
        assertEquals(2, com.rokid.hud.shared.guide.HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES)
        assertFalse(com.rokid.hud.shared.guide.HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_ARROW)
        assertFalse(com.rokid.hud.shared.guide.HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_LABEL)
        assertFalse(com.rokid.hud.shared.guide.HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_CENTER_DASH)
    }

    // ── #3 고속도로 진입 ────────────────────────────────────────────────────

    @Test
    fun `V094_3 고속도로 진입 도식 - 본선 흐린 화살표 램프 곡선 화살표 IN 미니 표지판 좌우 대칭`() {
        val start = view.indexOf("private fun drawPovHwyEntry(")
        val end = view.indexOf("private fun drawPovDistance(")
        assertTrue(start > 0 && end > start)
        val block = view.substring(start, end)
        assertTrue("본선 차선 점선", block.contains("b.p(34f, 89f), b.p(60f, 16f)"))
        assertTrue("고어 라인", block.contains("b.p(92f, 89f), b.p(80f, 48f)") && block.contains("b.p(80f, 48f), b.p(65f, 16f)"))
        assertTrue("램프 안쪽", block.contains("povQuad(b.p(80f, 48f), b.p(98f, 32f), b.p(140f, 21f), 24)"))
        assertTrue("램프 바깥쪽", block.contains("povBezier(b.p(132f, 89f), b.p(130f, 68f), b.p(138f, 47f), b.p(169f, 30f), 30)"))
        assertTrue("본선 흐린 직진 화살표 2개", block.contains("b.p(28.7f, 67f), b.p(40.8f, 45f)") && block.contains("b.p(63.7f, 67f), b.p(64.1f, 45f)"))
        assertTrue("밝은 램프 화살표", block.contains("povBezier(b.p(111f, 82f), b.p(108f, 63f), b.p(116f, 44f), b.p(149f, 31f), 30)"))
        assertTrue("미니 표지판 IN", block.contains("canvas.drawText(\"IN\","))
        assertTrue("표지판 기둥·받침", block.contains("b.p(160.2f, 64f), b.p(160.2f, 81f)") && block.contains("b.p(155f, 82f), b.p(165.5f, 82f)"))
        assertFalse("길가 풀·가드레일 잔선 없음", block.contains("가드레일 세로") || block.contains("풀"))
        // 좌/우 진입 SSOT 대칭
        val right = RightPovPolicy.resolve(highwayGuideKind = "enter", highwayGuide = "경인고속도로 진입 · 서울 방향", highwayGuideSide = "right")!!
        val left = RightPovPolicy.resolve(highwayGuideKind = "enter", highwayGuide = "경인고속도로 진입 · 서울 방향", highwayGuideSide = "left")!!
        assertEquals(1, right.side)
        assertEquals(-1, left.side)
        assertEquals(right.name, left.name)
    }

    // ── #4 출구 직후 연속 회전 ──────────────────────────────────────────────

    @Test
    fun `V094_4 출구 직후 연속 회전 - 2줄 텍스트와 통합 곡선 도식_작은 라벨 제거_탄력 표출`() {
        val start = view.indexOf("private fun drawPovExitChain(")
        val end = view.indexOf("private fun drawPovExitChainDiagram(")
        assertTrue(start > 0 && end > start)
        val block = view.substring(start, end)
        // 위 2줄: `[↱] {출구명} {거리}` / `[↰] {방면명}` — 실데이터 있을 때만
        assertTrue(block.contains("val line1 = com.rokid.hud.shared.guide.RightPovPolicy.exitLine(pov.exitName, pov.distM)"))
        assertTrue(block.contains("if (line1.isNotEmpty()) {"))
        assertTrue(block.contains("if (pov.showsDirection) {"))
        // v1.01 (#5): 라벨 여백·축약 정리 — 오른쪽 여백(2f·s)을 남기고 긴 방면명은 `방면` 접미를 먼저 뗀다
        assertTrue(block.contains("val fit = fitTextToWidth(line1, p, (r1[2] - tx - 2f * s).coerceAtLeast(10f), 0.55f)"))
        assertTrue(block.contains("val maxW2 = (r2[2] - tx - 2f * s).coerceAtLeast(10f)"))
        assertTrue(block.contains("name2 = name2.removeSuffix(\"방면\").trimEnd()"))
        assertTrue(block.contains("val fit = fitTextToWidth(name2, p, maxW2, 0.62f)"))
        assertTrue(block.contains("drawPovBoxedArrow("))
        // 작은 라벨(`경인고속도로`·`좌회전` 등) 제거 — 문자열 라벨을 직접 그리지 않는다
        assertFalse(block.contains("\"경인고속도로\""))
        assertFalse(block.contains("\"좌회전\""))
        assertFalse(block.contains("\"고속도로\""))
        // 아래 통합 도식
        assertTrue(block.contains("drawPovExitChainDiagram(canvas, HudRenderPolicy.povChainDiagramRect(w, h, state.mapOnRight, state.batteryBottom), pov)"))

        val dStart = view.indexOf("private fun drawPovExitChainDiagram(")
        val dEnd = view.indexOf("private fun drawTripleTunnelPortal(")
        assertTrue(dStart > 0 && dEnd > dStart)
        val diag = view.substring(dStart, dEnd)
        assertTrue("흐린 본선 직진", diag.contains("b.p(1f, 110f), b.p(11f, 2f)") && diag.contains("b.p(32f, 110f), b.p(25f, 2f)"))
        assertTrue("본선 위 직진 꺾쇠", diag.contains("b.p(11.5f, 19f), b.p(19.5f, 1f), b.p(27f, 19f)"))
        assertTrue("고어 삼각형", diag.contains("moveTo(b.x(37f), b.y(18f)); lineTo(b.x(37f), b.y(50f)); lineTo(b.x(55f), b.y(34f)); close()"))
        assertTrue("굵은 출구→연속회전 곡선 화살표", diag.contains("povFilledArrow(canvas, local.map { b.p(it[0], it[1]) }, bright, b.sz(11f), b.sz(24f), b.sz(14f), halo = true)"))
        assertTrue("바깥 흐린 외곽선", diag.contains("povOffsetPolyline(local, 13f, rightHand = true)"))
        assertTrue("좌우 조합 SSOT", diag.contains("val opposite = pov.turnSide * pov.side < 0"))

        // 속도별 탄력 표출 거리 — TurnTimingPolicy 연결(빠를수록 일찍)
        val lo = RightPovPolicy.exitChainRangeM(30.0)
        val hi = RightPovPolicy.exitChainRangeM(100.0)
        assertTrue("빠를수록 일찍: $lo < $hi", lo < hi)
        assertTrue(RightPovPolicy.exitChainVisible(300.0, 100.0))
        assertFalse(RightPovPolicy.exitChainVisible(300.0, 30.0))
        // 좌/우 출구 × 좌/우 회전 4조합 모두 생성 + 데이터 없으면 지어내지 않는다
        for (side in listOf("left", "right")) for (next in listOf("left", "right")) {
            val p = RightPovPolicy.resolve(
                highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = side,
                instruction = "부평IC 출구 우회전", nextTurnManeuver = next, nextTurnInstruction = "좌회전 — 부평방면",
                nextTurnDistM = 120, distToNextStep = 300.0, speedKmh = 100.0
            )!!
            assertEquals(RightPovPolicy.KIND_EXIT_CHAIN, p.kind)
            assertEquals(if (side == "left") -1 else 1, p.side)
            assertEquals(if (next == "left") -1 else 1, p.turnSide)
            assertEquals("부평IC", p.exitName)
            assertEquals("부평방면", p.directionName)
        }
        val bare = RightPovPolicy.resolve(
            highwayGuideKind = "exit", highwayGuideSide = "right", nextTurnManeuver = "left",
            nextTurnInstruction = "", nextTurnDistM = 80, distToNextStep = 200.0, speedKmh = 100.0
        )!!
        assertEquals("", bare.exitName)
        assertEquals("", bare.directionName)
    }

    // ── #1~#3 탄력 글씨 + 겹침 0 + 상단 순검정 ─────────────────────────────

    @Test
    fun `V094 안경 - 시설 이름 탄력 글씨_짧음 보통 긺 3종_넘침 0px 와 겹침 0px 검사 함수`() {
        assertTrue(view.contains("val fitted = com.rokid.hud.shared.guide.RightPovLabelPolicy.fit(pov.name, boxW, boxH)"))
        assertTrue(view.contains("size = com.rokid.hud.shared.guide.RightPovLabelPolicy.shrinkToWidth(\"\", widest, size, boxW)"))
        assertTrue(view.contains("for (line in fitted.lines) {"))
        assertTrue(view.contains("if (!pov.showsName) return"))
        assertTrue(view.contains("if (!pov.showsDist) return"))
        // 우측 칸 상자 함수와 겹침 0px·상단 순검정 검사
        assertTrue(renderPolicy.contains("fun povDiagramRect("))
        assertTrue(renderPolicy.contains("fun povDistanceRect("))
        assertTrue(renderPolicy.contains("fun povNameRect("))
        assertTrue(renderPolicy.contains("fun povChainLine1Rect("))
        assertTrue(renderPolicy.contains("fun povChainLine2Rect("))
        assertTrue(renderPolicy.contains("fun povChainDiagramRect("))
        assertTrue(renderPolicy.contains("fun povElementRects("))
        assertTrue(renderPolicy.contains("fun povHasNoOverlap("))
        assertTrue(renderPolicy.contains("const val POV_CHIP_FREE_TOP = 158f"))
        assertTrue(renderPolicy.contains("fun povZoneRect("))
        // 3종 길이 이름이 모두 상자 안에서 가장 큰 크기(짧음 > 보통 > 긺), 넘침 0
        val boxW = 147.6f
        val boxH = 44f
        val short = RightPovLabelPolicy.fit("서해안", boxW, boxH)
        val mid = RightPovLabelPolicy.fit("계양지하차도", boxW, boxH)
        val long = RightPovLabelPolicy.fit("서울외곽순환고속도로", boxW, boxH)
        assertTrue(short.size > mid.size && mid.size > long.size)
        for (f in listOf(short, mid, long)) assertTrue(f.fits(boxW, boxH))
    }

    // ── 3경로 전수 반영 ─────────────────────────────────────────────────────

    @Test
    fun `V094 3경로(실주행·리싱크·기본 모의주행·fromRoute) 모두 같은 구조물·고속·연속회전 필드를 싣는다`() {
        // 실주행·리싱크 빌더: structureName · underpassName · highwayGuide · highwayGuideSide · nextTurn 3종
        assertEquals(2, Regex("""structureName = structure\?\.second\.orEmpty\(\),""").findAll(svc).count())
        assertEquals(2, Regex("""underpassName = if \(liveSection\.active && liveSection\.kind == "underpass"\) liveSection\.name else entry\?\.underpassName\.orEmpty\(\),""").findAll(svc).count())
        assertEquals(2, Regex("""highwayGuide = if \(highwayGuide != null\) V53HighwayGuidancePolicy\.hudText\(highwayGuide\) else "",\n""").findAll(svc).count())
        assertEquals(2, Regex("""highwayGuideSide = highwaySideKey\(highwayGuide\),""").findAll(svc).count())
        assertEquals(2, Regex("""nextTurnManeuver = nextTurn\?\.maneuver\.orEmpty\(\),""").findAll(svc).count())
        assertEquals(2, Regex("""nextTurnDistM = nextTurn\?\.distanceM \?: -1,""").findAll(svc).count())
        assertTrue(svc.contains("nextTurnInstruction = nextTurnInstructionNow,"))
        assertTrue(svc.contains("nextTurnInstruction = nextTurnInstruction2,"))
        // 기본 모의주행·fromRoute 공용 빌더
        assertTrue(svc.contains("structureName = demoStructureName,"))
        assertTrue(svc.contains("underpassName = if (demoDriving) demoUnderpassName else \"\","))
        assertTrue(svc.contains("highwayGuide = if (demoDriving) frame.highwayGuide else \"\","))
        assertTrue(svc.contains("highwayGuideKind = if (demoDriving) frame.highwayGuideKind else \"\","))
        assertTrue(svc.contains("highwayGuideSide = if (demoDriving) frame.highwayGuideSide else \"\","))
        assertTrue(svc.contains("nextTurnManeuver = nextTurnManeuver,"))
        assertTrue(svc.contains("nextTurnDistM = nextTurnDistM,"))
        assertTrue(svc.contains("nextTurnInstruction = nextTurnInstruction,"))
        // fromRoute(모의 플레이어)가 V53·구조물·연속회전 값을 만들어 프레임에 싣는다
        val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
        assertTrue(demo.contains("V53HighwayGuidancePolicy.guideFor(leg.next, legs.getOrNull(i + 1)?.next, legs.getOrNull(i - 1)?.next)?.kind?.key.orEmpty()"))
        assertTrue(demo.contains("structureName = if (finished) \"\" else seg.structureName,"))
        assertTrue(demo.contains("underpassName = if (finished) \"\" else seg.underpassName,"))
    }

    // ── 설정 토글 보존 · 보류 항목 · 버전 ────────────────────────────────────

    @Test
    fun `V094 설정 토글과 보류 항목 - v0_93 원근 3차선 토글 보존_ITS CCTV 는 미구현 유지`() {
        // v0.93 설정 토글은 그대로 보존(자동/항상 3분할)
        assertEquals("lane_perspective_auto", PerspectiveLaneSetting.KEY_PERSPECTIVE_LANE_AUTO)
        assertTrue(PerspectiveLaneSetting.DEFAULT_AUTO)
        assertTrue(detailXml.contains("android:id=\"@+id/switchPerspectiveLane\""))
        assertTrue(main.contains("PerspectiveLaneSetting.save(this, checked)"))
        // 보류 항목(ITS CCTV)은 미구현·미활성 유지 — 키·엔드포인트가 앱 코드에 없다
        for (f in listOf("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt", "glasses/src/main/java/com/rokid/hud/glasses/HudView.kt", "shared/src/main/java/com/rokid/hud/shared/guide/RightPovPolicy.kt")) {
            val text = repoFile(f).readText()
            assertFalse("$f 에 ITS_API_KEY 없음", text.contains("ITS_API_KEY"))
            assertFalse("$f 에 its.go.kr 없음", text.contains("its.go.kr"))
        }
        // 버전
        assertTrue(phoneGradle.contains("versionCode = 107"))
        assertTrue(phoneGradle.contains("versionName = \"1.01\""))
        assertTrue(glassesGradle.contains("versionCode = 107"))
        assertTrue(glassesGradle.contains("versionName = \"1.01\""))
    }
}
