package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.guide.HighwayIcJcIndex
import com.rokid.hud.shared.guide.HighwayTollgateIndex
import com.rokid.hud.shared.guide.NearbyBuildingPolicy
import com.rokid.hud.shared.guide.PublicMapDataRegistry
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import com.rokid.hud.shared.guide.TurnInfoIndex
import com.rokid.hud.shared.guide.UnderpassSideArrowPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.99 (versionCode 105) 공용 정책 테스트.
 *  - #3 `v0.99-EX-IC-JC-525-BUNDLE-01`: 고속도로 출입시설 525행 파서·조회
 *  - #6 `v0.99-EX-TOLLGATE-LOCATION-BUNDLE-01`: 영업소 398행 파서·조회
 *  - #7 `v0.99-NODELINK-TURNINFO-BUNDLE-01`: 회전제한 44,108행·이분탐색·시간제/조건부 분리
 *  - #9 `v0.99-HWY-EXIT-FIRST-AND-AREA-OVER-POI-01`: 고속도로 출구 공식 방면 우선
 *  - #11 `v0.99-UNDERPASS-SIDE-ARROW-CURVE-01`: 지하차도 옆길 단일 베지어 곡선 화살표
 *  - #1/#2/#5/#6 정책(라벨 겹침 0 기하·높이 비율 파라미터·nbOl 설정·레지스트리)
 */
class V099PoliciesTest {

    private fun asset(name: String): String {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, "phone/src/main/assets/$name")
            if (f.exists()) return f.readText(Charsets.UTF_8)
            dir = dir.parentFile
        }
        error("asset 없음: $name")
    }

    @After
    fun tearDown() {
        HighwayIcJcIndex.clear()
        HighwayTollgateIndex.clear()
        TurnInfoIndex.clear()
    }

    // ── #3 한국도로공사 IC/JC 525행 ──────────────────────────────────────────

    @Test
    fun `IC_JC 525행을 파싱하고 계양IC 판교JCT 북여주IC 를 찾는다`() {
        val rows = HighwayIcJcIndex.loadCsv(asset(HighwayIcJcIndex.ASSET_NAME))
        assertEquals(525, rows.size)
        assertEquals(525, rows.map { it.code }.toSet().size)
        assertTrue(rows.all { it.lat in 33.0..39.0 && it.lng in 124.0..132.0 })
        assertTrue(rows.all { it.name.isNotBlank() && it.routeName.isNotBlank() })
        assertEquals(525, HighwayIcJcIndex.install(asset(HighwayIcJcIndex.ASSET_NAME)))
        assertNotNull(HighwayIcJcIndex.findByName("계양IC"))
        assertNotNull(HighwayIcJcIndex.findByName("판교JCT"))
        assertNotNull(HighwayIcJcIndex.findByName("북여주IC"))
        assertEquals("판교JCT", HighwayIcJcIndex.findByName("판교JCT")?.name)
        assertEquals("수도권제1순환선", HighwayIcJcIndex.findByName("계양IC")?.routeName)
        assertEquals("중부내륙선", HighwayIcJcIndex.findByName("북여주IC")?.routeName)
        // 공식 좌표 근접 조회 — 부평IC 공식 좌표(37.524311, 126.722754)
        assertEquals("부평IC", HighwayIcJcIndex.nearest(37.524311, 126.722754, 100.0)?.name)
        assertEquals("부평IC", HighwayIcJcIndex.matchNearby(37.524311, 126.722754, "부평IC")?.name)
        assertNull("반경 밖", HighwayIcJcIndex.nearest(37.9, 127.5, 100.0))
        assertTrue(HighwayIcJcIndex.sameFacility("판교JCT", "판교 JC"))
        // 레지스트리 등록 + 허용 라이선스
        val src = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_EX_IC_JC)
        assertNotNull(src)
        assertTrue(src!!.bundled)
        assertTrue(PublicMapDataRegistry.allLicensesAllowed())
    }

    // ── #6 한국도로공사 영업소 398행 ─────────────────────────────────────────

    @Test
    fun `영업소 398행을 파싱하고 인천 남인천 서울 판교 성남을 찾는다`() {
        val rows = HighwayTollgateIndex.loadCsv(asset(HighwayTollgateIndex.ASSET_NAME))
        assertEquals(398, rows.size)
        assertEquals(398, rows.map { it.code }.toSet().size)
        assertTrue(rows.all { it.lat in 33.0..39.0 && it.lng in 124.0..132.0 })
        assertTrue(rows.all { it.name.isNotBlank() && it.code.isNotBlank() })
        assertEquals(398, HighwayTollgateIndex.install(asset(HighwayTollgateIndex.ASSET_NAME)))
        assertEquals("인천", HighwayTollgateIndex.byCode("011")?.name)
        assertEquals("남인천", HighwayTollgateIndex.byCode("053")?.name)
        assertEquals("서울", HighwayTollgateIndex.byCode("101")?.name)
        assertEquals("판교", HighwayTollgateIndex.byCode("065")?.name)
        assertEquals("성남", HighwayTollgateIndex.byCode("061")?.name)
        assertEquals("인천", HighwayTollgateIndex.findByName("인천톨게이트")?.name)
        assertEquals("인천톨게이트", HighwayTollgateIndex.byCode("011")?.displayName)
        assertEquals("인천", HighwayTollgateIndex.nearest(37.525018, 126.748683, 100.0)?.name)
        assertTrue(HighwayTollgateIndex.coverageNote().contains("민자"))
        val src = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_EX_TOLLGATE)
        assertNotNull(src)
        assertTrue(src!!.bundled)
    }

    // ── #7 표준노드링크 회전제한 44,108행 ────────────────────────────────────

    @Test
    fun `회전제한 44108행 파싱과 코드 분포 시간제 분리 검증`() {
        val rows = TurnInfoIndex.loadCsv(asset(TurnInfoIndex.ASSET_NAME))
        assertEquals(44_108, rows.size)
        assertEquals(40_380, rows.map { it.nodeId }.toSet().size)
        assertEquals(0, rows.count { it.nodeName.isBlank() || it.stLink.isBlank() || it.edLink.isBlank() })
        assertTrue(rows.all { it.lat in 33.0..39.0 && it.lng in 124.0..132.0 })
        assertTrue("nodeId 오름차순", rows.zipWithNext().all { it.first.nodeId.toLong() <= it.second.nodeId.toLong() })
        val byType = rows.groupingBy { it.turnType }.eachCount()
        assertEquals(27_821, byType[TurnInfoIndex.TYPE_UTURN])
        assertEquals(12_988, byType[TurnInfoIndex.TYPE_LEFT_BAN])
        assertEquals(2_266, byType[TurnInfoIndex.TYPE_RIGHT_BAN])
        assertEquals(1_007, byType[TurnInfoIndex.TYPE_STRAIGHT_BAN])
        assertEquals(14, byType[TurnInfoIndex.TYPE_UNPROTECTED])
        assertEquals(4, byType[TurnInfoIndex.TYPE_BUS_ONLY])
        assertEquals(3, byType[TurnInfoIndex.TYPE_P_TURN])
        assertEquals(5, byType[TurnInfoIndex.TYPE_NO_TURN])
        // 시간제 13행 — 상시 경고로 쓰지 않는다
        assertEquals(13, rows.count { it.turnOper == 1 })

        assertEquals(44_108, TurnInfoIndex.install(asset(TurnInfoIndex.ASSET_NAME)))
        // 이분탐색 nodeId 조회 — 인천 서구 표본
        val gnam = TurnInfoIndex.byNodeId("1730288000")
        assertEquals("가남로1", gnam.single().nodeName)
        assertEquals(TurnInfoIndex.TYPE_LEFT_BAN, gnam.single().turnType)
        val seoincheon = TurnInfoIndex.byNodeId("1730294000")
        assertEquals(3, seoincheon.size)
        assertEquals(setOf("101", "011", "103"), seoincheon.map { it.turnType }.toSet())
        assertEquals(TurnInfoIndex.TYPE_UTURN, TurnInfoIndex.byNodeId("1730299500").single().turnType)
        assertEquals("도화IC", TurnInfoIndex.byNodeId("1630001601").single().nodeName)
        assertTrue(TurnInfoIndex.byNodeId("9999999999").isEmpty())
    }

    @Test
    fun `회전제한은 전면 금지만 경고하고 조건부와 시간제는 분리하며 미수록을 허용으로 보지 않는다`() {
        assertEquals(44_108, TurnInfoIndex.install(asset(TurnInfoIndex.ASSET_NAME)))
        // 전면 금지 유형만 HARD_BAN
        for (t in listOf("011", "101", "102", "103", "003")) assertEquals("HARD_BAN $t", "HARD_BAN", TurnInfoIndex.restrictionClass(t))
        for (t in listOf("001", "002", "012")) assertEquals("CONDITIONAL $t", "CONDITIONAL", TurnInfoIndex.restrictionClass(t))
        assertFalse(TurnInfoIndex.isHardBan("001"))
        assertFalse(TurnInfoIndex.isHardBan("002"))
        assertFalse(TurnInfoIndex.isHardBan("012"))
        // 가남로1(좌회전 금지) 노드 좌표에서 좌회전 경고 — 문구는 좌회전 금지
        val w = TurnInfoIndex.warningsNear(37.522273, 126.677071, "left_turn", 30.0)
        assertTrue(w.any { it.nodeName == "가남로1" && it.label == "좌회전 금지" && it.speech == "전방 교차로 좌회전 금지입니다." })
        // 진행 방향이 다르면(우회전) 그 방향 금지 행만 — 가남로1 은 좌회전금지라 우회전 경고 없음
        assertTrue(TurnInfoIndex.warningsNear(37.522273, 126.677071, "right", 30.0).none { it.nodeName == "가남로1" })
        // maneuver 가 없으면 아무 경고도 만들지 않는다(추측 금지)
        assertTrue(TurnInfoIndex.warningsNear(37.522273, 126.677071, "", 30.0).isEmpty())
        // 미수록 교차로 — 빈 목록(허용·합법이라는 뜻이 아니다)
        assertTrue(TurnInfoIndex.warningsNear(37.50, 126.75, "left", 120.0).isEmpty())
        assertTrue(TurnInfoIndex.coverageDisclaimer().contains("허용"))
        assertTrue(TurnInfoIndex.coverageDisclaimer().contains("4.5%"))
        // 시간제 행은 warningsNear 에서 빠지고 timeRestrictedNear 로만 조회된다
        val full = TurnInfoIndex.loadCsv(asset(TurnInfoIndex.ASSET_NAME))
        val timeRow = full.first { it.turnOper == 1 }
        val nearWarn = TurnInfoIndex.warningsNear(timeRow.lat, timeRow.lng, TurnInfoIndex.actionOfManeuver(
            when (timeRow.turnType) { "101" -> "left"; "103" -> "right"; "102" -> "straight"; else -> "uturn" }
        ), 30.0)
        assertTrue("시간제 행은 상시 경고 제외", nearWarn.none { it.nodeId == timeRow.nodeId && it.turnType == timeRow.turnType })
        assertTrue(TurnInfoIndex.timeRestrictedNear(timeRow.lat, timeRow.lng, 30.0).any { it.nodeId == timeRow.nodeId })
        // 조건부 유형(001/002/012)은 전면 금지 경고(warningsNear)에 섞이지 않는다
        val cond = full.first { TurnInfoIndex.isConditional(it.turnType) }
        assertTrue(TurnInfoIndex.conditionalNear(cond.lat, cond.lng, 30.0).any { it.nodeId == cond.nodeId })
        val condWarn = TurnInfoIndex.warningsNear(cond.lat, cond.lng, "left", 30.0)
        assertTrue("조건부 유형은 경고에 없음", condWarn.none { it.nodeId == cond.nodeId && it.turnType == cond.turnType })
        assertTrue("경고는 전면 금지 유형만", condWarn.all { TurnInfoIndex.isHardBan(it.turnType) && !it.timeRestricted })
        val src = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_NODELINK_TURNINFO)
        assertNotNull(src)
        assertTrue(src!!.bundled)
    }

    // ── #9 고속도로 출구 — 공식 지역 방면이 시설 POI 보다 우선 ───────────────

    @Test
    fun `고속도로 출구에서는 계양 방면이 계양경찰서보다 우선한다`() {
        // 실주행 제보: instruction="부평IC 출구", landmark="계양경찰서" → 화면·음성 모두 계양 방면
        val l = TurnDirectionLabelPolicy.chooseDirectionName(
            instruction = "부평IC 출구 우회전",
            landmark = "계양경찰서",
            extraNames = "계양",
            isHighwayExit = true
        )
        assertEquals("계양 방면", l)
        assertEquals("계양 방향", TurnDirectionLabelPolicy.screenLabel(
            "부평IC 출구 우회전", landmark = "계양경찰서", extraNames = "계양", isHighwayExit = true
        ))
        assertEquals("계양", TurnDirectionLabelPolicy.voiceName(
            "부평IC 출구 우회전", landmark = "계양경찰서", extraNames = "계양", isHighwayExit = true
        ))
        // 안내문 안에 시설 POI 만 있어도 공식 지명이 있으면 공식 지명
        assertEquals("계양 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "부평IC 출구 — 계양경찰서", landmark = "계양경찰서", destName = "계양", isHighwayExit = true
        ))
        // 공식 방면이 전혀 없으면 시설 POI 를 공식처럼 쓰지 않고, 비시설 랜드마크 폴백만 허용
        val facilityOnly = TurnDirectionLabelPolicy.chooseDirectionName(
            "부평IC 출구 우회전", landmark = "계양경찰서", isHighwayExit = true
        )
        assertFalse("시설 POI 단독 사용 금지", facilityOnly.contains("계양경찰서"))
        assertEquals("계양산 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "부평IC 출구 우회전", landmark = "계양산", isHighwayExit = true
        ))
        // 일반 교차로는 기존 랜드마크 우선 유지
        assertEquals("계양경찰서 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "좌회전 — 계산사거리", landmark = "계양경찰서", extraNames = "계양", isHighwayExit = false
        ))
        assertTrue(TurnDirectionLabelPolicy.isFacilityPoi("계양경찰서"))
        assertTrue(TurnDirectionLabelPolicy.isFacilityPoi("계양구청"))
        assertTrue(TurnDirectionLabelPolicy.isFacilityPoi("계산고등학교"))
        assertFalse(TurnDirectionLabelPolicy.isFacilityPoi("계양"))
        assertTrue(TurnDirectionLabelPolicy.isHighwayExitContext("부평IC 출구 우회전", "ramp"))
        assertTrue(TurnDirectionLabelPolicy.isHighwayExitContext("출구", "straight", highwayGuideKind = "exit"))
        assertFalse(TurnDirectionLabelPolicy.isHighwayExitContext("좌회전 — 계산사거리", "left"))
    }

    // ── #11 지하차도 옆길 화살표 — 단일 연속 베지어 ──────────────────────────

    @Test
    fun `지하차도 옆길 화살표는 중앙에서 수직 출발해 옆길로 매끄럽게 휘는 단일 베지어다`() {
        assertFalse("지하차도 아치 안 진행 화살표 금지", UnderpassSideArrowPolicy.ARCH_FORWARD_ARROW_ALLOWED)
        assertTrue(UnderpassSideArrowPolicy.isSmooth(1))
        assertTrue(UnderpassSideArrowPolicy.isSmooth(-1))
        assertTrue(UnderpassSideArrowPolicy.startsAtCenter(1))
        assertTrue(UnderpassSideArrowPolicy.startsAtCenter(-1))
        val r = UnderpassSideArrowPolicy.geometry(1)
        val l = UnderpassSideArrowPolicy.geometry(-1)
        // 시작 접선 수직 상승: c1x == startX, c1y < startY
        assertEquals(r.startX, r.c1x, 1e-6f)
        assertTrue(r.c1y < r.startY)
        // 우측 옆길: x 가 오른쪽으로 전진, 화살촉도 오른쪽 위
        assertTrue(r.endX > r.startX && r.tipX > r.endX)
        assertTrue(r.tipY < r.endY)
        // 좌우 대칭: x → 1 − x
        assertEquals(1f - r.startX, l.startX, 1e-4f)
        assertEquals(1f - r.endX, l.endX, 1e-4f)
        assertEquals(1f - r.tipX, l.tipX, 1e-4f)
        // 곡선 점열 — 시작은 수직 상승(초반 x 거의 고정), 후반은 옆으로 이동
        val pts = UnderpassSideArrowPolicy.sample(1, 32)
        assertEquals(33, pts.size)
        assertTrue("초반 수직 상승", kotlin.math.abs(pts[4][0] - pts[0][0]) < 0.03f)
        assertTrue("후반 옆 이동", pts[32][0] - pts[20][0] > 0.05f)
        // 곡선 위 점 전부 단위 상자 안
        assertTrue(pts.all { it[0] in -0.001f..1.001f && it[1] in -0.001f..1.001f })
    }

    // ── #1/#2/#6 정책 ───────────────────────────────────────────────────────

    @Test
    fun `중앙 확장 라벨 박스는 상단 순검정 안에서 곡선 위로 분리되고 높이 비율은 파라미터다`() {
        val top = 640f * ConfusingRoadExpandPolicy.TOP_FRACTION
        assertEquals(top + 13f, ConfusingRoadExpandPolicy.labelCenterY(top), 0.001f)
        assertEquals(25f, ConfusingRoadExpandPolicy.LABEL_BOTTOM_OFFSET, 0.001f)
        assertTrue("라벨 박스 위쪽은 0.50h 이상", ConfusingRoadExpandPolicy.labelCenterY(top) - 12f >= top - 0.001f)
        // 높이 상한 파라미터 — 기본값 동일, 범위 고정
        val base = ConfusingRoadExpandPolicy.midRect(480f, 640f, 426.7f)
        val custom = ConfusingRoadExpandPolicy.midRect(480f, 640f, 426.7f, 0.60f)
        assertEquals(base[3], 426.7f, 0.01f)
        assertTrue(custom[3] <= 640f * 0.6001f + 0.7f)
        assertEquals(ConfusingRoadExpandPolicy.MIN_BOTTOM_FRACTION, ConfusingRoadExpandPolicy.clampBottomFraction(0.1f), 0.0001f)
        assertEquals(ConfusingRoadExpandPolicy.MAX_ALLOWED_BOTTOM_FRACTION, ConfusingRoadExpandPolicy.clampBottomFraction(2f), 0.0001f)
        // nbOl 안경 표시 수 설정 — 기본 3동, 1~5동 고정
        assertEquals(3, NearbyBuildingPolicy.HUD_MAX_DEFAULT)
        assertEquals(1, NearbyBuildingPolicy.clampHudMax(0))
        assertEquals(5, NearbyBuildingPolicy.clampHudMax(9))
        assertEquals(2, NearbyBuildingPolicy.clampHudMax(2))
    }

    @Test
    fun `톨게이트 접근은 중앙 확장으로 판정되고 IC_JF 인덱스가 공식 출구명을 보강한다`() {
        HighwayIcJcIndex.install(asset(HighwayIcJcIndex.ASSET_NAME))
        // #6 톨게이트 접근 500m 안 — KIND_TOLLGATE
        val tg = ConfusingRoadExpandPolicy.resolve(
            underpass = "", structureKind = "", instruction = "경인고속도로 진입", distToNextStep = 300.0,
            tollgateName = "인천톨게이트", tollgateDistM = 300
        )
        assertNotNull(tg)
        assertEquals(ConfusingRoadExpandPolicy.KIND_TOLLGATE, tg!!.kind)
        assertEquals("인천톨게이트", tg.name)
        assertEquals(300, tg.distM)
        // 500m 밖이면 확장 없음
        assertNull(ConfusingRoadExpandPolicy.resolve(
            instruction = "경인고속도로 진입", distToNextStep = 300.0, tollgateName = "인천톨게이트", tollgateDistM = 700
        ))
        // #3 공식 출구명이 비어도 계양IC 공식 좌표 근접 조회로 출구명 보강
        val ic = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "", highwayGuideSide = "right",
            instruction = "진출 우회전", maneuver = "ramp", distToNextStep = 200.0, speedKmh = 40.0,
            lat = 37.544596, lng = 126.747792
        )
        assertNotNull(ic)
        assertEquals(ConfusingRoadExpandPolicy.KIND_IC_FORK, ic!!.kind)
        assertEquals("계양IC", ic.exitName)
        // 레지스트리 #5 등록
        val hy = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_NODELINK_HYBRID)
        assertNotNull(hy)
        assertTrue(hy!!.bundled)
    }
}
