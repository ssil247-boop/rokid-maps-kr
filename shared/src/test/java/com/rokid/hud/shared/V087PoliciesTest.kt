package com.rokid.hud.shared

import com.rokid.hud.shared.guide.GantrySignTextPolicy
import com.rokid.hud.shared.guide.HeadingUpPolicy
import com.rokid.hud.shared.guide.HudReadabilityFloorPolicy
import com.rokid.hud.shared.guide.LaneVoiceGuidancePolicy
import com.rokid.hud.shared.guide.MapPoiIconPolicy
import com.rokid.hud.shared.guide.OffRouteHeadingPolicy
import com.rokid.hud.shared.guide.PoiCorridorAvoidPolicy
import com.rokid.hud.shared.guide.RoundaboutDiagramPolicy
import com.rokid.hud.shared.guide.SignBoardPolicy
import com.rokid.hud.shared.guide.StructureSolidIconPolicy
import com.rokid.hud.shared.guide.TransitTimelinePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.87 (Wave 2) shared 순수 정책 회귀 테스트 — 20건 항목 중 shared 정책 담당분.
 *  - 1번 SignBoardPolicy.dirOf 분기·직진 문맥 / hampers GANTRY-TEXT-ABBR-01 · SHORTFORM-DICT-01
 *  - 0c 대중교통 슬라이딩 타임라인 / -5 지도 아이콘 전용 / 11 POI 경로 회피
 *  - -2 경로이탈 Heading-Up / 6 눈피로·야간·터널 하한 / 7 솔리드 실루엣 + 옆길 동기
 *  - 13 회전교차로 소형 화면 가드 / -4 헷갈리는 차선 음성 cue
 */
class V087PoliciesTest {

    // ── 1. GANTRY-STRAIGHT-BRANCH-01 ──
    @Test
    fun `V087_1 SignBoardPolicy 분기 좌우 해석과 직진 문맥 가드`() {
        // ramp/fork/exit/merge → highwayGuideSide
        assertEquals("R", SignBoardPolicy.dirOf("exit", "right"))
        assertEquals("L", SignBoardPolicy.dirOf("ramp", "left"))
        assertEquals("R", SignBoardPolicy.dirOf("fork", "right"))
        assertEquals("L", SignBoardPolicy.dirOf("merge", "left"))
        // 좌우를 모르면 지어내지 않는다
        assertEquals("", SignBoardPolicy.dirOf("exit", ""))
        // 평범한 직진은 문형을 점등하지 않는다
        assertEquals("", SignBoardPolicy.dirOf("straight"))
        assertFalse(SignBoardPolicy.approaching("straight", 100.0, 50.0))
        assertNull(
            SignBoardPolicy.build(
                maneuver = "straight", instruction = "직진", distM = 100.0, speedKmh = 50.0
            )
        )
        // 분기 문맥(turn:lanes 방면 등)이 있으면 직진도 S 갈래로 만든다
        assertEquals("S", SignBoardPolicy.dirOf("straight", branchContext = true))
        val board = SignBoardPolicy.build(
            maneuver = "straight", instruction = "직진 — 서울 방면",
            turnLanesRaw = "through|left", destinationLanesRaw = "서울|인천",
            distM = 100.0, speedKmh = 50.0, branchContext = true
        )
        assertNotNull(board)
        assertEquals("S", board!!.slots[board.activeIndex].dir)
        assertTrue(board.slots.size >= 2)
        // exit + right side → R 갈래
        val exitBoard = SignBoardPolicy.build(
            maneuver = "exit", instruction = "우측 출구 — 부평IC 방면",
            highwayGuideSide = "right", distM = 120.0, speedKmh = 80.0
        )
        assertNotNull(exitBoard)
        assertEquals("R", exitBoard!!.slots[exitBoard.activeIndex].dir)
        // 직진 문맥이 아닌 일반 직진엔 board 없음(상시 점등 방지)
        assertNull(
            SignBoardPolicy.build(
                maneuver = "straight", instruction = "직진하세요", distM = 100.0, speedKmh = 50.0,
                highwayGuideSide = ""
            )
        )
    }

    // ── 2·14. GANTRY-TEXT-ABBR-01 / GANTRY-SHORTFORM-DICT-01 ──
    @Test
    fun `V087_2 문형 글자 축약 사전 무충돌·단어경계 절단·ETA 금지`() {
        // 공식 약칭 사전 전 쌍 충돌 검사
        assertTrue(GantrySignTextPolicy.dictPairsCollisionFree())
        assertTrue(GantrySignTextPolicy.isOrgName("인천광역시청"))
        assertTrue(GantrySignTextPolicy.isOrgName("가천대길병원"))
        assertFalse(GantrySignTextPolicy.isOrgName("부평IC"))

        // 축약: 수도권제1순환고속도로 → 수도권1순환 (3갈래 패널 안에 들어감)
        val l1 = GantrySignTextPolicy.fit("좌회전 — 수도권제1순환고속도로 방면", 3)
        assertTrue("축약 결과 8px 이상·패널 적재: ${l1.text} ${l1.textSize}", l1.fits && l1.textSize >= 8f)
        assertTrue(l1.text.length < "수도권제1순환고속도로".length)
        assertTrue(l1.text.contains("순환"))

        // 3갈래 기본 9px → 안 들어가면 축약, 8px 하한 유지
        val l2 = GantrySignTextPolicy.fit("부평IC 출구", 3)
        assertTrue(l2.textSize >= 8f && l2.fits)
        // 기관명은 임의 약칭하지 않는다(행정접두 제거만)
        val org = GantrySignTextPolicy.fit("인천광역시청 방면", 2)
        assertEquals("인천광역시청", org.text)
        // IC/JC/TG 종류 접미는 꼬리 절단에서도 보존
        val big = GantrySignTextPolicy.fit("수원신갈IC", 3)
        assertTrue("접미 보존: ${big.text}", big.text.endsWith("IC"))
        // 영문 ETA 금지
        assertTrue(GantrySignTextPolicy.containsEta("ETA 08:09"))
        assertTrue(GantrySignTextPolicy.noEta(listOf(l1.text, l2.text, org.text)))
        // 갈래 충돌 방지 — 서로 다른 원문이 약칭 후에도 서로 달라야 한다
        val collision = GantrySignTextPolicy.fitBranches(listOf("부평IC 출구", "부평IC 진입"), 3)
        assertNotEqualsLabel(collision[0].text, collision[1].text)
        // 같은 이름 갈래는 충돌해소 불가 — 원문 유지(갈래를 지어내지 않는다)
        val same = GantrySignTextPolicy.fitBranches(listOf("계양", "계양"), 2)
        assertEquals("계양", same[0].text)
        assertEquals("계양", same[1].text)
    }

    private fun assertNotEqualsLabel(a: String, b: String) {
        assertTrue("갈래 글자가 충돌: $a / $b", a != b)
    }

    // ── 0c. TRANSIT-RIGHT-PANEL-STOPS-01 ──
    @Test
    fun `V087_0c 대중교통 슬라이딩 타임라인 encode·괄호 축약·하차 2정거장 전 강조`() {
        val names = listOf("시청앞(1호선)", "인천시청(인천1호선)", "예술회관(인천1호선)", "인천터미널", "문학경기장", "원인재")
        val enc = TransitTimelinePolicy.encode(names, 1, 5)
        val dec = TransitTimelinePolicy.decode(enc)
        assertNotNull(dec)
        assertEquals(6, dec!!.names.size)
        assertEquals("시청앞", dec.names[0])
        assertEquals("인천시청", dec.names[1])
        assertEquals(1, dec.current)
        assertEquals(5, dec.alight)
        assertTrue(dec.hasRide)

        // 행: 이전 → 현재(강조) → 다음 → 갭 → 하차
        val rows = TransitTimelinePolicy.rows(dec)
        assertEquals(TransitTimelinePolicy.RowKind.PREV, rows.first().kind)
        val curRow = rows.first { it.kind == TransitTimelinePolicy.RowKind.CURRENT }
        assertEquals("인천시청", curRow.text)
        assertTrue(curRow.emphasized)
        assertTrue(rows.any { it.kind == TransitTimelinePolicy.RowKind.NEXT })
        val gap = rows.first { it.kind == TransitTimelinePolicy.RowKind.GAP }
        assertTrue(gap.text.contains("정거장"))
        val alight = rows.first { it.kind == TransitTimelinePolicy.RowKind.ALIGHT }
        assertEquals("원인재", alight.text)
        assertFalse("4정거장 남음 — 하차 강조 아님", alight.emphasized)

        // 하차 2정거장 전부터 하차 역명 강조
        assertFalse(TransitTimelinePolicy.emphasizeAlight(0, 3))
        assertTrue(TransitTimelinePolicy.emphasizeAlight(0, 2))
        assertTrue(TransitTimelinePolicy.emphasizeAlight(3, 5))
        val near = TransitTimelinePolicy.decode(TransitTimelinePolicy.encode(names, 3, 5))!!
        assertTrue(TransitTimelinePolicy.rows(near).first { it.kind == TransitTimelinePolicy.RowKind.ALIGHT }.emphasized)

        // 1정거장 남으면 다음 = 하차 행
        val one = TransitTimelinePolicy.decode(TransitTimelinePolicy.encode(names, 4, 5))!!
        val oneRows = TransitTimelinePolicy.rows(one)
        assertTrue(oneRows.last().kind == TransitTimelinePolicy.RowKind.ALIGHT && oneRows.last().emphasized)

        // 하차 정거장 도착 — ALIGHT 행 하나(현재·하차 강조)로 표시
        val atAlight = TransitTimelinePolicy.decode(TransitTimelinePolicy.encode(names, 5, 5))!!
        assertTrue(atAlight.hasRide)
        assertTrue(TransitTimelinePolicy.rows(atAlight).any { it.kind == TransitTimelinePolicy.RowKind.ALIGHT && it.emphasized })

        // 글자 자동 크기 맞춤 — 긴 이름은 작아지고 하한 7.5 아래로 안 내려간다
        val big = TransitTimelinePolicy.fitTextSize("인천국제공항국제여객터미널", 80f, 10.5f, 7.5f)
        assertTrue(big in 7.5f..10.5f)
        assertTrue(TransitTimelinePolicy.fitTextSize("시청", 200f, 10.5f, 7.5f) == 10.5f)

        // 자료 없음 — 지어내지 않음
        assertNull(TransitTimelinePolicy.decode(""))
        assertNull(TransitTimelinePolicy.decode("1|2|한개"))
        assertEquals("", TransitTimelinePolicy.encode(listOf("시청"), 0, 0))
    }

    // ── -5. MAP-SCHOOL-ICONS-LABELS-01 ──
    @Test
    fun `V087_-5 지도 시설 아이콘 전용 — 학교·경찰·소방·관공서·병원·지하철 구분`() {
        assertEquals(MapPoiIconPolicy.SCHOOL, MapPoiIconPolicy.category("school", "계산초등학교"))
        assertEquals(MapPoiIconPolicy.SCHOOL, MapPoiIconPolicy.category("", "계산고등학교"))
        assertEquals(MapPoiIconPolicy.POLICE, MapPoiIconPolicy.category("police", "서부경찰서"))
        assertEquals(MapPoiIconPolicy.FIRE, MapPoiIconPolicy.category("fire", "부평소방서"))
        assertEquals(MapPoiIconPolicy.GOV, MapPoiIconPolicy.category("townhall", "인천광역시청"))
        assertEquals(MapPoiIconPolicy.GOV, MapPoiIconPolicy.category("", "가정동행정복지센터"))
        assertEquals(MapPoiIconPolicy.HOSPITAL, MapPoiIconPolicy.category("hospital", "가천대길병원"))
        assertEquals(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.category("station", "부평역"))
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("junction", "가정역 사거리"))
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("", "별빛마을"))
        assertEquals("school_flag", MapPoiIconPolicy.glyph("school", "계산초등학교"))
        assertEquals("police_cap", MapPoiIconPolicy.glyph("police", "서부경찰서"))
        assertEquals("fire_helmet", MapPoiIconPolicy.glyph("fire", "부평소방서"))
        assertEquals("hospital_cross", MapPoiIconPolicy.glyph("hospital", "가천대길병원"))
        assertEquals("gov_pillar", MapPoiIconPolicy.glyph("townhall", "인천광역시청"))
        assertEquals("subway_m", MapPoiIconPolicy.glyph("station", "부평역"))
        // v0.90 (#2): 헷갈리는 분류(경찰·소방·학교·병원·관공서)만 약칭 라벨 — 지하철·랜드마크는 그림만
        for (cat in listOf(MapPoiIconPolicy.POLICE, MapPoiIconPolicy.FIRE, MapPoiIconPolicy.SCHOOL, MapPoiIconPolicy.HOSPITAL, MapPoiIconPolicy.GOV)) {
            assertTrue("${cat} 약칭 라벨", MapPoiIconPolicy.showsLabel(cat))
        }
        for (cat in listOf(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.LANDMARK)) {
            assertFalse("${cat} 그림만", MapPoiIconPolicy.showsLabel(cat))
        }
        assertEquals("삼산초", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.SCHOOL, "삼산초등학교"))
        assertEquals("삼산경찰", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.POLICE, "삼산경찰서"))
        assertEquals("부평소방", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.FIRE, "부평소방서"))
        assertEquals("계산1동", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.GOV, "계산1동행정복지센터"))
        assertEquals("", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.SUBWAY, "부평역"))
    }

    // ── 11. POI-LABEL-CORRIDOR-AVOID-01 ──
    @Test
    fun `V087_11 POI 아이콘 경로선 ±6px·자차·회전 강조 회피`() {
        val route = listOf(floatArrayOf(0f, 100f), floatArrayOf(200f, 100f))
        // 경로선 바로 위 → 회피
        val onLine = PoiCorridorAvoidPolicy.iconRect(100f, 100f, 6f)
        assertTrue(PoiCorridorAvoidPolicy.hitsCorridor(route, onLine))
        // 5px 위 → ±6px 회랑 안 → 회피
        assertTrue(PoiCorridorAvoidPolicy.hitsCorridor(route, PoiCorridorAvoidPolicy.iconRect(100f, 95f, 6f)))
        // 충분히 위(여유 6px 밖) → 허용
        assertFalse(PoiCorridorAvoidPolicy.hitsCorridor(route, PoiCorridorAvoidPolicy.iconRect(100f, 86f, 6f)))
        // 자차 화살표(반경 15) 안 → 회피
        assertFalse(
            PoiCorridorAvoidPolicy.canPlace(
                route, PoiCorridorAvoidPolicy.iconRect(40f, 130f, 6f), emptyList(), egoCx = 40f, egoCy = 130f
            )
        )
        // 회전 강조 원 안 → 회피
        assertFalse(
            PoiCorridorAvoidPolicy.canPlace(
                route, PoiCorridorAvoidPolicy.iconRect(190f, 60f, 6f), emptyList(), egoCx = 40f, egoCy = 130f,
                turnCx = 190f, turnCy = 60f
            )
        )
        // 겹치면 대안 자리로 옮기고, 자리 모두 막히면 null
        val spot = PoiCorridorAvoidPolicy.chooseSpot(
            route, 100f, 100f, half = 6f, occupied = emptyList(), egoCx = 40f, egoCy = 130f,
            turnCx = null, turnCy = null, left = 0f, top = 0f, right = 200f, bottom = 180f
        )
        assertNotNull(spot)
        val placed = PoiCorridorAvoidPolicy.iconRect(spot!![0], spot[1], 6f)
        assertFalse(PoiCorridorAvoidPolicy.hitsCorridor(route, placed))
        assertFalse(PoiCorridorAvoidPolicy.hitsCircle(placed, 40f, 130f, PoiCorridorAvoidPolicy.EGO_AVOID_RADIUS_PX))
        // 촘촘한 막힘에서 공간이 없으면 생략
        val none = PoiCorridorAvoidPolicy.chooseSpot(
            route, 100f, 100f, half = 6f, occupied = emptyList(), egoCx = 100f, egoCy = 100f,
            turnCx = null, turnCy = null, left = 0f, top = 0f, right = 20f, bottom = 20f
        )
        assertNull(none)
        assertEquals(0, PoiCorridorAvoidPolicy.corridorOverlapCount(route, listOf(placed)))
    }

    // ── -2. REROUTE-OFFROUTE-HEADING-UP-01 ──
    @Test
    fun `V087_-2 경로이탈 시 실제 이동방위 우선·저속 히스테리시스·화살표 12시`() {
        // 경로이탈 — 경로 접선(북쪽) 대신 실제 이동 방위(동쪽 90°)를 쓴다
        val offBearing = OffRouteHeadingPolicy.selectBearing(
            routeBearing = 10f, movementBearing = 90f, speedMps = 12f,
            previousValid = 10f, offRoute = true, rerouting = false
        )
        assertEquals(90f, offBearing, 0.01f)
        // 재경로 중도 이동 방위 우선
        val rerouting = OffRouteHeadingPolicy.selectBearing(
            routeBearing = 10f, movementBearing = 180f, speedMps = 12f,
            previousValid = 90f, offRoute = false, rerouting = true
        )
        assertEquals(180f, rerouting, 0.01f)
        // 정상 주행은 경로 접선 우선
        val normal = OffRouteHeadingPolicy.selectBearing(
            routeBearing = 45f, movementBearing = 300f, speedMps = 12f,
            previousValid = 45f, offRoute = false, rerouting = false
        )
        assertEquals(45f, normal, 0.01f)
        // 저속(정지) 중 60° 점프는 거부하고 직전 유효 방위 유지
        val held = OffRouteHeadingPolicy.selectBearing(
            routeBearing = 10f, movementBearing = 190f, speedMps = 0.3f,
            previousValid = 90f, offRoute = true, rerouting = false
        )
        assertEquals(90f, held, 0.01f)
        // 이동 방위가 없으면(음수) 직전 유효 방위 → 경로 접선 순으로 폴백
        val fallback = OffRouteHeadingPolicy.selectBearing(
            routeBearing = -1f, movementBearing = -1f, speedMps = 5f,
            previousValid = 120f, offRoute = true, rerouting = false
        )
        assertEquals(120f, fallback, 0.01f)
        // 안경 방위 평활 — 저속 큰 점프 무시
        val step = OffRouteHeadingPolicy.stepDisplayBearing(90f, 300f, 0.2f, dtMs = 100L)
        assertEquals(90f, step, 0.01f)
        // Heading-Up: 지도 회전각(−방위)을 빼면 자차 화살표는 항상 12시
        val bearing = 135f
        val mapDeg = HeadingUpPolicy.mapRotationDeg(bearing.toDouble()).toFloat()
        val arrow = OffRouteHeadingPolicy.arrowAngleDeg(90f, 90f)
        assertTrue("화살표 12시: $arrow", OffRouteHeadingPolicy.pointsToTwelve(arrow))
        assertEquals(-135f, mapDeg, 0.01f)
    }

    // ── 6. HUD-EYE-NIGHT-STROKE-FLOOR-01 ──
    @Test
    fun `V087_6 눈피로·야간·터널 선굵기-밝기-글자 하한`() {
        // 평시 1px 요청 → 1.0
        assertEquals(1.0f, HudReadabilityFloorPolicy.strokePx(0.8f, eyeDim = false), 0.001f)
        // 눈피로 디밍 → 1.4 하한
        assertEquals(1.4f, HudReadabilityFloorPolicy.strokePx(1.0f, eyeDim = true), 0.001f)
        // 야간 → 1.6 / 터널 → 1.8
        assertEquals(1.6f, HudReadabilityFloorPolicy.strokePx(1.2f, eyeDim = false, night = true), 0.001f)
        assertEquals(1.8f, HudReadabilityFloorPolicy.strokePx(1.2f, eyeDim = false, tunnel = true), 0.001f)
        assertEquals(1.8f, HudReadabilityFloorPolicy.strokePx(1.2f, eyeDim = true, night = true, tunnel = true), 0.001f)
        // 이미 굵으면 그대로
        assertEquals(4.2f, HudReadabilityFloorPolicy.strokePx(4.2f, eyeDim = true, night = true, tunnel = true), 0.001f)
        // 글자 하한
        assertEquals(8f, HudReadabilityFloorPolicy.textPx(6f, eyeDim = false), 0.001f)
        assertEquals(9f, HudReadabilityFloorPolicy.textPx(7f, eyeDim = true), 0.001f)
        assertEquals(9f, HudReadabilityFloorPolicy.textPx(7f, eyeDim = false, night = true), 0.001f)
        assertEquals(12f, HudReadabilityFloorPolicy.textPx(12f, eyeDim = true, night = true), 0.001f)
        // 알파 하한 0.62 — 더 흐려지지 않는다
        assertEquals(0.62f, HudReadabilityFloorPolicy.alpha(0.3f), 0.001f)
        assertEquals(1f, HudReadabilityFloorPolicy.alpha(1.4f), 0.001f)
        assertEquals((0.62f * 255).toInt(), HudReadabilityFloorPolicy.alphaInt(40))
        // 상태 조합
        val f = HudReadabilityFloorPolicy.stateFloor(eyeMode = 2, hourOfDay = 22, tunnel = true)
        assertEquals(1.8f, f.strokePx, 0.001f)
        assertEquals(9f, f.textPx, 0.001f)
        assertEquals(0.62f, f.alpha, 0.001f)
    }

    // ── 7. CONFUSING-TWO-LAYER-ICON-01 ──
    @Test
    fun `V087_7 솔리드 실루엣 분류와 옆길 음성-아이콘 동기`() {
        // 지하차도 진입 — 본선 화살표
        val enter = StructureSolidIconPolicy.resolve(underpass = "enter")!!
        assertEquals(StructureSolidIconPolicy.UNDERPASS, enter.kind)
        assertEquals(StructureSolidIconPolicy.ArrowPath.MAIN, enter.arrowPath)
        // 지하차도 옆길 — 오른쪽/왼쪽 강조
        val sideR = StructureSolidIconPolicy.resolve(underpass = "side")!!
        assertEquals(StructureSolidIconPolicy.UNDERPASS_SIDE, sideR.kind)
        assertEquals(StructureSolidIconPolicy.ArrowPath.SIDE, sideR.arrowPath)
        assertEquals(1, sideR.highlightSide)
        assertTrue(sideR.sideRoadVoice)
        val sideL = StructureSolidIconPolicy.resolve(underpass = "side_left")!!
        assertEquals(-1, sideL.highlightSide)
        // 고가 옆길 — 옆길 강조
        val overSide = StructureSolidIconPolicy.resolve(structureKind = "overpass_side", highwayGuideSide = "left")!!
        assertEquals(StructureSolidIconPolicy.OVERPASS_SIDE, overSide.kind)
        assertEquals(StructureSolidIconPolicy.ArrowPath.SIDE, overSide.arrowPath)
        assertEquals(-1, overSide.highlightSide)
        assertTrue(overSide.sideRoadVoice)
        // 고속 진입 주의 = 우리 길은 옆길
        val caution = StructureSolidIconPolicy.resolve(highwayEntry = "caution", highwayGuideSide = "right")!!
        assertEquals(StructureSolidIconPolicy.ArrowPath.SIDE, caution.arrowPath)
        assertTrue(caution.sideRoadVoice)
        // 터널·대교
        assertEquals(StructureSolidIconPolicy.TUNNEL, StructureSolidIconPolicy.resolve(structureKind = "tunnel")!!.kind)
        assertEquals(StructureSolidIconPolicy.BRIDGE, StructureSolidIconPolicy.resolve(roadName = "인천대교")!!.kind)
        // 음성·그림 동기 — 옆길 음성이면 반드시 옆길 화살표
        assertTrue(StructureSolidIconPolicy.voiceMatchesIcon(sideR, true))
        assertFalse(StructureSolidIconPolicy.voiceMatchesIcon(enter, true))
        assertTrue(StructureSolidIconPolicy.voiceMatchesIcon(enter, false))
        // 컷아웃 화살표 — 순수 #000000(알파 255)
        assertEquals(0, StructureSolidIconPolicy.CUTOUT_COLOR and 0x00FFFFFF)
        assertEquals(255, StructureSolidIconPolicy.CUTOUT_COLOR ushr 24)
        assertTrue(StructureSolidIconPolicy.cutoutArrowPoints().size >= 14)
    }

    // ── 13. ROUNDABOUT-SMALL-DIAGRAM-GUARD-01 ──
    @Test
    fun `V087_13 480x380 소형 화면 회전교차로 반지름-출구번호 넘침 0`() {
        // 3분할 우측(안내) 구역: 480×380 w=153.6, h=174(띠 0.50·상태줄 16)
        val smallW = 480f * 0.32f
        val smallH = 380f - 190f - 16f
        val bigW = 480f * 0.32f
        val bigH = 640f - 640f * 2f / 3f - 16f
        for (exit in 1..20) {
            assertTrue("480×380 ${exit}번째 출구 번호 넘침", RoundaboutDiagramPolicy.numbersFitInside(smallW, smallH, exit))
            assertTrue("480×640 ${exit}번째 출구 번호 넘침", RoundaboutDiagramPolicy.numbersFitInside(bigW, bigH, exit))
        }
        val small = RoundaboutDiagramPolicy.layout(smallW, smallH, 4)
        val big = RoundaboutDiagramPolicy.layout(bigW, bigH, 4)
        assertTrue("소형 화면 번호 거리가 더 작다: ${small.numberRadius} vs ${big.numberRadius}", small.numberRadius < big.numberRadius)
        assertTrue(small.radius <= big.radius)
        assertTrue(small.numberTextPx <= big.numberTextPx)
        assertTrue(small.radius > 6f)
    }

    // ── -4. INTERSECTION-LANE-GUIDANCE-01 ──
    @Test
    fun `V087_-4 헷갈리는 차선 간결 음성 cue — 자료 있을 때만`() {
        // 직진 안내 + 좌회전 전용차선 섞임
        val cue = LaneVoiceGuidancePolicy.confusingLaneCue("S,S,L", "straight")
        assertNotNull(cue)
        assertTrue(cue!!.contains("좌회전 전용차선 주의"))
        assertTrue(cue.contains("직진은 1·2차선입니다"))
        // 직진 안내 + 우회전 전용차선
        val cueR = LaneVoiceGuidancePolicy.confusingLaneCue("S,L,R", "straight")
        assertNotNull(cueR)
        assertTrue(cueR!!.contains("주의"))
        // 일반적인 좌회전+직진 차선은 기존 안내로 충분 — null
        assertNull(LaneVoiceGuidancePolicy.confusingLaneCue("S,S,S", "straight"))
        assertNull(LaneVoiceGuidancePolicy.confusingLaneCue("L,L,S", "left"))
        assertNull(LaneVoiceGuidancePolicy.confusingLaneCue("L,S,S", "left"))
        // 자료 없음 → 지어내지 않음
        assertNull(LaneVoiceGuidancePolicy.confusingLaneCue("", "straight"))
        assertNull(LaneVoiceGuidancePolicy.confusingLaneCue("-,S", "straight"))
    }
}
