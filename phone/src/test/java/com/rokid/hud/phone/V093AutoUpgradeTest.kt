package com.rokid.hud.phone

import com.rokid.hud.shared.guide.HighwaySchematicPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.93 (versionCode 99) 펌업 2건 테스트(폰·안경 배선 + 정책).
 *  #1 `HWY-TMAP-SIGNBOARD-SCHEMATIC-01` — 고속 진입/진출·합류·지하차도·고가 도식 + IN/OUT 배지 + 3경로
 *  #2 `BOTTOM-ONLY-PERSPECTIVE-LANE-01` — 하단 전용 원근 3차선 자동 전환 설정·3경로·방향 SSOT
 */
class V093AutoUpgradeTest {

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
    private val glassesClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }
    private val glassesState by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText() }
    private val messages by lazy { repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/Messages.kt").readText() }
    private val codec by lazy { repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolCodec.kt").readText() }

    // ── #1 고속·지하·고가 TMAP식 도식 ──────────────────────────────────────

    @Test
    fun `V093_1 안경 - 메인 슬롯에 굵은 도식과 반전 배지_표지판 카드는 초소형 도식으로 통일`() {
        // 메인 기동 칸: 단순 화살표 대신 굵은 도식(배지 포함)
        assertTrue(view.contains("drawHighwaySchematic(canvas, startX, row[1] + 1f, startX + iconSize, row[3] - 1f, bigSchematic, withBadge = true)"))
        // 표지판 카드 왼쪽 글리프도 같은 초소형 굵은 도식
        assertTrue(view.contains("drawHighwaySchematic(\n                canvas, left + 2.5f, cy - arrowSize / 2f, left + 2.5f + arrowSize, cy + arrowSize / 2f,\n                cardSchematic, withBadge = false\n            )"))
        // 반전 배지(속 채운 밝은 박스 + 검정 링 + 검정 글자 가운데 정렬)
        assertTrue(view.contains("private fun drawInvertedBadge("))
        assertTrue(view.contains("style = Paint.Style.STROKE; strokeWidth = 1.2f; color = Color.BLACK"))
        // 굵은 선 두께 6.5~8.0f 정책 사용
        assertTrue(view.contains("HighwaySchematicPolicy.STROKE_SOLID * u"))
        assertTrue(view.contains("HighwaySchematicPolicy.STROKE_RAMP * u"))
        assertTrue(HighwaySchematicPolicy.STROKE_SOLID in 6.5f..8.0f)
        assertTrue(HighwaySchematicPolicy.STROKE_RAMP in 6.5f..8.0f)
        assertTrue("큰 화살촉", HighwaySchematicPolicy.ARROWHEAD >= 12f)
        // 메인 칸에 큰 도식이 올라가면 위쪽 중복 미니 그림은 숨긴다
        assertTrue(view.contains("!schematicOn && state.v5ExtrasEnabled && HudRenderPolicy.tripleShowsTunnelPortal"))
        assertTrue(view.contains("!schematicOn && state.v5ExtrasEnabled && HudRenderPolicy.tripleShowsUnderpassPortal"))
        // 표지판·리본과 같은 방향 SSOT(arrowManeuver)
        // v1.01 (#3): 지하차도 옆길 문맥에서는 iconManeuver(↗/↖) — 아니면 centerManeuver 그대로
        assertTrue(view.contains("maneuver = if (schematic != null) schematic.arrowManeuver else iconManeuver"))
        assertTrue(view.contains("val iconManeuver = underpassSideIcon.ifEmpty { centerManeuver }"))
        // 일반 교차로는 기존 단순 회전 화살표 유지(도식은 고속·지하·고가에서만)
        assertTrue(HighwaySchematicPolicy.resolve(maneuver = "left") == null)
        assertTrue(HighwaySchematicPolicy.resolve(highwayEntry = "caution") == null)
    }

    @Test
    fun `V093_1 지하차도 진입 손그림 확정 - 평행 외곽선 2줄만_화살표 라벨 가운데 점선 없음`() {
        val start = view.indexOf("KIND_UNDERPASS_IN -> {")
        val end = view.indexOf("KIND_UNDERPASS_SIDE -> {")
        assertTrue("지하차도 진입 도식 블록", start > 0 && end > start)
        val block = view.substring(start, end)
        // 굵은 ↑ 화살표가 터널 입구 안으로 들어간다
        assertTrue(block.contains("앞으로(↑) 터널 안으로 들어가는 굵은 화살표"))
        assertTrue(block.contains("forkArrowHead(canvas, gcx, top + bh * 0.46f, 0f, -1f, head, fill)"))
        // 비선택 지상 옆길: 평행 외곽선 2줄만(UNDERPASS_ENTRY_SIDE_LINES) — 점선·옆길 화살표·라벨 금지
        assertTrue(block.contains("HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES"))
        assertTrue(block.contains("진입 차로 오른쪽 외곽선과 같은 기울기(평행)"))
        assertFalse("옆길 힌트 화살표 금지", block.contains("drawSolidSideHintArrow"))
        assertFalse("가운데 점선(divider) 금지", block.contains("divider"))
        assertEquals(1, Regex("forkArrowHead\\(").findAll(block).count())
        assertEquals(2, HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_ARROW)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_LABEL)
        assertFalse(HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_SHOWS_CENTER_DASH)
    }

    @Test
    fun `V093_1 위험 스트립은 실제 데이터가 있을 때만_숫자 박스 가운데 정렬_TG 는 실제 거리만`() {
        assertTrue(view.contains("private fun drawTripleSchematicHazardStrip("))
        val start = view.indexOf("private fun drawTripleSchematicHazardStrip(")
        val block = view.substring(start, start + 2600)
        assertTrue("삼각 주의 아이콘", block.contains("val tri = ringPath().apply"))
        assertTrue("구간명은 실제 데이터 문구", block.contains("fitTextToWidth(hazard.text"))
        assertTrue("남은 거리 반전 박스", block.contains("HighwaySchematicPolicy.hazardDistanceLabel(hazard.distM)"))
        assertTrue("숫자 가운데 정렬", block.contains("textAlign = Paint.Align.CENTER"))
        assertTrue(block.contains("canvas.drawText(num, textLeft + boxW / 2f"))
        // 데이터 있을 때만 — hazard() 가 비면 그리지 않는다
        assertTrue(view.contains("val hazard = if (schematicOn) com.rokid.hud.shared.guide.HighwaySchematicPolicy.hazard("))
        assertTrue(view.contains("if (hazard != null) drawTripleSchematicHazardStrip(canvas, w, h, hazard)"))
        // TG 보조 배지 — tollDistM 실제 거리만
        assertTrue(view.contains("com.rokid.hud.shared.guide.HighwaySchematicPolicy.tgBadge(state.tollDistM)"))
        assertEquals("", HighwaySchematicPolicy.tgBadge(-1))
        assertEquals("TG 487m", HighwaySchematicPolicy.tgBadge(487))
        // 상단 정면 시야 순검정 — 위험 스트립은 하단 띠 안(포털 자리)에만 그린다
        assertTrue(block.contains("HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)"))
    }

    @Test
    fun `V093_1 3경로(실주행·기본 모의주행·fromRoute) 모두 같은 고속·구조물 필드를 싣는다`() {
        // 실주행·리싱크 빌더: highwayGuideKind/Side · underpass · structureKind · roadSign · tollDistM
        assertEquals(2, Regex("""highwayGuideKind = highwayGuide\?\.kind\?\.key\.orEmpty\(\)""").findAll(svc).count())
        assertTrue(svc.contains("roadSignKind = if (driving) roadSignKind else \"\""))
        assertTrue(svc.contains("tollDistM = if (driving) tollDistM else -1"))
        // 모의주행 빌더(기본·fromRoute 공용): highwayGuideKind/Side · underpass · structureKind · tollDistM
        assertTrue(svc.contains("highwayGuideKind = if (demoDriving) frame.highwayGuideKind else \"\""))
        assertTrue(svc.contains("highwayGuideSide = if (demoDriving) frame.highwayGuideSide else \"\""))
        assertTrue(svc.contains("underpass = if (demoDriving) demoUnderpass else \"\""))
        assertTrue(svc.contains("structureKind = demoStructureKind,"))
        assertTrue(svc.contains("tollDistM = demoTollDist,"))
        // fromRoute 는 V53HighwayGuidancePolicy.guideFor 로 진입·진출·IC/JC 를 판정해 싣는다
        val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
        assertTrue(demo.contains("V53HighwayGuidancePolicy.guideFor(leg.next, legs.getOrNull(i + 1)?.next, legs.getOrNull(i - 1)?.next)?.kind?.key.orEmpty()"))
        // v0.95 (#10): fromRoute 구조물·지하차도 필드는 실주행과 같은 DemoStructureParityPolicy(SSOT)가 채운다
        assertTrue(demo.contains("DemoStructureParityPolicy.fields(leg.next, landingBearing, landingFeature)"))
    }

    // ── #2 하단 전용 원근 3차선 모드 ────────────────────────────────────────

    @Test
    fun `V093_2 설정 토글 - ⚙️ 설정_하단 원근 3차선 자동 전환_기본 ON`() {
        assertEquals(KEY_EXPECTED, PerspectiveLaneSetting.KEY_PERSPECTIVE_LANE_AUTO)
        assertTrue(PerspectiveLaneSetting.DEFAULT_AUTO)
        assertEquals(PerspectiveLanePolicy.MODE_AUTO, PerspectiveLaneSetting.label(true))
        assertEquals(PerspectiveLanePolicy.MODE_ALWAYS_TRIPLE, PerspectiveLaneSetting.label(false))
        assertTrue(detailXml.contains("android:id=\"@+id/switchPerspectiveLane\""))
        assertTrue(detailXml.contains("하단 원근 3차선 자동 전환 (v0.93)"))
        assertTrue(main.contains("switchPerspectiveLane = findViewById(R.id.switchPerspectiveLane)"))
        assertTrue(main.contains("PerspectiveLaneSetting.save(this, checked)"))
        assertTrue(main.contains("PerspectiveLaneSetting.invalidateCache()"))
        assertTrue(main.contains("service?.pushStateNow()"))
        // State 3빌더 모두 설정을 싣는다
        assertTrue(svc.contains("private fun perspectiveLaneAutoNow()"))
        assertTrue(svc.contains("PerspectiveLaneSetting.loadCached(applicationContext)"))
        assertEquals(3, Regex("""perspectiveLaneAuto = perspectiveLaneAutoNow\(\),""").findAll(svc).count())
    }

    @Test
    fun `V093_2 프로토콜·안경 배선 - 설정과 차로별 노면 목적지`() {
        assertTrue(messages.contains("val perspectiveLaneAuto: Boolean = true"))
        assertTrue(messages.contains("val laneDestinations: String = \"\""))
        assertTrue(codec.contains("if (!msg.perspectiveLaneAuto) put(ProtocolConstants.FIELD_PERSPECTIVE_LANE_AUTO, false)"))
        assertTrue(codec.contains("if (msg.laneDestinations.isNotEmpty()) put(ProtocolConstants.FIELD_LANE_DESTINATIONS, msg.laneDestinations)"))
        assertTrue(codec.contains("perspectiveLaneAuto = json.optBoolean(ProtocolConstants.FIELD_PERSPECTIVE_LANE_AUTO, true)"))
        assertTrue(codec.contains("laneDestinations = json.optString(ProtocolConstants.FIELD_LANE_DESTINATIONS, \"\")"))
        assertTrue(glassesState.contains("val perspectiveLaneAuto: Boolean = true"))
        assertTrue(glassesState.contains("val laneDestinations: String = \"\""))
        assertTrue(glassesClient.contains("perspectiveLaneAuto = parsed.msg.perspectiveLaneAuto"))
        assertTrue(glassesClient.contains("laneDestinations = parsed.msg.laneDestinations"))
        // 기본 StateMessage 는 자동(true)
        assertTrue(StateMessage(0.0, 0.0, 0f, 0f, 0f).perspectiveLaneAuto)
    }

    @Test
    fun `V093_2 안경 - 자동 전환과 3분할 복귀_상단 순검정_방향 SSOT_노면 목적지 조건부`() {
        // 원근 모드 자동 전환/복귀
        assertTrue(view.contains("private fun perspectiveModeActive(): Boolean"))
        assertTrue(view.contains("if (!state.perspectiveLaneAuto) return false"))
        // v0.94: 우측 칸 POV(rightPovNow)가 있으면 원근 모드는 켜지지 않는다 — 조건에 pov == null 이 앞에 붙는다
        assertTrue(view.contains("if (pov == null && perspectiveModeActive()) {"))
        assertTrue(view.contains("drawPerspectiveZone(canvas, w, h)"))
        assertTrue(view.contains("PerspectiveLanePolicy.autoTrigger("))
        // 상단 순검정 유지 — 원근 모드에서는 상단 이정표·3분할을 건너뛰고 하단만 그린다
        val layoutStart = view.indexOf("private fun drawTripleLayout(")
        val layoutBlock = view.substring(layoutStart, minOf(view.length, layoutStart + 3600))
        assertTrue(layoutBlock.contains("return"))
        assertFalse("원근 모드에서 상단 이정표를 그리지 않는다", layoutBlock.substring(0, layoutBlock.indexOf("// 상단 2/3")).contains("drawTripleHighwaySignboard"))
        // 방향 SSOT — 카드·리본·차로 화살표가 PerspectiveLanePolicy.LaneSpec 하나에서 나온다
        assertTrue(view.contains("private fun perspectiveSsotManeuver(): String"))
        assertTrue(view.contains("sch?.arrowManeuver ?: tripleCenterManeuver()"))
        assertTrue(view.contains("spec.cardManeuver"))
        assertTrue(view.contains("PerspectiveLanePolicy.buildLaneSpec("))
        val roadStart = view.indexOf("private fun drawPerspectiveRoad(")
        val roadBlock = view.substring(roadStart, minOf(view.length, roadStart + 4600))
        assertTrue("리본은 spec.ribbonIndex", roadBlock.contains("spec.ribbonIndex.coerceIn(0, 2)"))
        assertTrue("차로 화살표는 spec.laneArrows", roadBlock.contains("spec.laneArrows.getOrElse(i)"))
        assertTrue("리본 휘는 쪽은 spec.side", roadBlock.contains("val vx = cx + spec.side * 12f"))
        // 노면 목적지 글자는 실제 제공(laneDestinations)일 때만
        assertTrue(roadBlock.contains("val dest = spec.laneDestinations.getOrElse(i) { \"\" }"))
        assertTrue(roadBlock.contains("if (dest.isNotBlank())"))
        // 레이아웃 겹침 0 검사 함수(perspHasNoOverlap)
        assertTrue(renderPolicy.contains("fun perspHasNoOverlap("))
        assertTrue(renderPolicy.contains("fun perspCardRect("))
        assertTrue(renderPolicy.contains("fun perspTgRect("))
        assertTrue(renderPolicy.contains("fun perspRoadRect("))
        // 설정 OFF(항상 3분할)면 자동 트리거가 참이어도 꺼진다
        assertFalse(PerspectiveLanePolicy.modeActive(false, PerspectiveLanePolicy.autoTrigger(highwayGuideKind = "exit")))
    }

    @Test
    fun `V093_2 3경로 공통 - 원근 모드 트리거 필드가 실주행·모의주행 빌더 모두에 있다`() {
        // 실주행·리싱크: highwayGuideKind / underpass / structureKind / lanePublic / laneTurns / nextTurnCaution
        assertEquals(2, Regex("""highwayGuideKind = highwayGuide\?\.kind\?\.key\.orEmpty\(\)""").findAll(svc).count())
        assertTrue(svc.contains("nextTurnCaution = nextTurn?.caution == true || confusingForkNow != null"))
        assertTrue(svc.contains("nextTurnCaution = nextTurn?.caution == true || conflictingForkNow != null"))
        // 모의주행(기본·fromRoute): 같은 필드를 frame 에서 싣는다
        assertTrue(svc.contains("nextTurnCaution = confusingDemo != null ||"))
        assertTrue(svc.contains("lanePublic = frame.laneTurns.isNotBlank()"))
        assertTrue(svc.contains("laneTurns = frame.laneTurns,"))
    }

    companion object {
        private const val KEY_EXPECTED = "lane_perspective_auto"
    }
}
