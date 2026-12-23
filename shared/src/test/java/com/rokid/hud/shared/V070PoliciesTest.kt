package com.rokid.hud.shared

import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.HighwaySpeedLimitPolicy
import com.rokid.hud.shared.guide.HighwaySpeedRow
import com.rokid.hud.shared.guide.HudBrightnessTokens
import com.rokid.hud.shared.guide.LaneForkKind
import com.rokid.hud.shared.guide.LaneForkPolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.RestArea
import com.rokid.hud.shared.guide.RestAreaPolicy
import com.rokid.hud.shared.protocol.LaneInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.70 공용 정책 회귀 테스트 — 차선(LA-03/04/07) · 고속 공식 CSV(01/06/08) · 휴게소 · 밝기 토큰 · 화살표. */
class V070PoliciesTest {

    // ── LA-03 직진 분기도 lane.valid 검사 ──────────────────────────────
    @Test
    fun `V070_LA03 직진 안내에서 valid=false 차선은 강조하지 않는다`() {
        val lanes = listOf(
            LaneInfo(listOf("straight"), valid = false),
            LaneInfo(listOf("straight"), valid = false),
            LaneInfo(listOf("straight"), valid = true),
            LaneInfo(listOf("right"), valid = false)
        )
        assertEquals(listOf("-", "-", "S", "-"), LaneGuidePolicy.laneCells("straight", lanes))
    }

    @Test
    fun `V070_LA04 대각선이나 keep 안내에서 차선 자료가 없으면 기본 차선을 지어내지 않는다`() {
        assertTrue(LaneGuidePolicy.laneCells("slight_left", emptyList()).isEmpty())
        assertTrue(LaneGuidePolicy.laneCells("slight_right", emptyList()).isEmpty())
        assertTrue(LaneGuidePolicy.laneCells("sharp_left", emptyList()).isEmpty())
        assertTrue(LaneGuidePolicy.laneCells("keep_left", emptyList()).isEmpty())
        // 일반 좌회전은 기존 기본값 유지
        assertEquals(listOf("L", "-", "-", "-"), LaneGuidePolicy.laneCells("left", emptyList()))
        // 대각선이라도 실제 차선 자료가 있으면 그대로 표시
        val real = listOf(LaneInfo(listOf("slight_left")), LaneInfo(listOf("straight")))
        assertEquals(listOf("L", "-"), LaneGuidePolicy.laneCells("slight_left", real))
    }

    @Test
    fun `V070_LA07 6차로 직진에서 끝차로 직진 강조가 잘리지 않는다`() {
        val lanes = listOf(
            LaneInfo(listOf("left")), LaneInfo(listOf("left")), LaneInfo(listOf("straight")),
            LaneInfo(listOf("straight")), LaneInfo(listOf("straight")), LaneInfo(listOf("straight", "right"))
        )
        val cells = LaneGuidePolicy.laneCells("straight", lanes)
        assertEquals(5, cells.size)
        assertEquals(4, cells.count { it == "S" })
    }

    // ── 화살표 정책 (17/LA-06/09) ─────────────────────────────────────
    @Test
    fun `V070_화살표17 키 정규화와 LA06 분기 키`() {
        assertEquals("uturn", CenterManeuverPolicy.key("u-turn"))
        assertEquals("uturn", CenterManeuverPolicy.key("U TURN"))
        assertEquals("slight_left", CenterManeuverPolicy.key("keep-left"))
        assertEquals("merge", CenterManeuverPolicy.key("merge"))
        assertEquals("fork", CenterManeuverPolicy.key("fork"))
        assertEquals("ramp", CenterManeuverPolicy.key("ramp"))
        assertEquals("exit", CenterManeuverPolicy.key("exit"))
        assertTrue(CenterManeuverPolicy.allowsGeometric("merge"))
        assertFalse(CenterManeuverPolicy.allowsGeometric("straight"))
        assertFalse(CenterManeuverPolicy.allowsGeometric("left"))
    }

    @Test
    fun `V070_LA13 u_turn 과 roundabout 도 교차로 회전으로 인식한다`() {
        assertEquals(LaneForkKind.INTERSECTION, LaneForkPolicy.kindFor(maneuver = "u_turn"))
        assertEquals(LaneForkKind.INTERSECTION, LaneForkPolicy.kindFor(maneuver = "roundabout"))
        assertEquals(LaneForkKind.INTERSECTION, LaneForkPolicy.kindFor(maneuver = "u-turn"))
    }

    // ── 고속도로 공식 CSV (속도-01/06/08) ─────────────────────────────
    private val rows = listOf(
        HighwaySpeedRow("울산선", "언양JCT", "울산TG", 12.7, 100, 100),
        HighwaySpeedRow("울산선", "울산TG", "울산IC", 1.6, 80, 80),
        HighwaySpeedRow("영동선", "서창JCT", "서안산IC", 12.5, 100, 100),
        HighwaySpeedRow("영동선", "서안산IC", "북수원IC", 18.3, 80, 80),
        HighwaySpeedRow("영동선", "북수원IC", "오원4교", 114.0, 100, 100),
        HighwaySpeedRow("영동선", "오원4교", "횡성휴게소 인근", 7.0, 80, 100),
        HighwaySpeedRow("영동선", "횡성휴게소 인근", "강릉JCT", 82.6, 100, 100),
        HighwaySpeedRow("호남선", "서순천IC", "논산JCT", 194.2, 100, 100),
        HighwaySpeedRow("호남선지선", "논산JCT", "벌곡휴게소 인근", 23.9, 100, 100),
        HighwaySpeedRow("호남선지선", "벌곡휴게소 인근", "계룡IC 인근", 3.3, 80, 80),
        HighwaySpeedRow("호남선지선", "계룡IC 인근", "회덕JCT", 27.0, 100, 100),
        HighwaySpeedRow("평택화성 수원문산선(수원~광명)", "봉담IC", "남광명TG", 22.4, 100, 100),
        HighwaySpeedRow("평택화성 수원문산선(수원~광명)", "남광명TG", "성채소하IC", 4.6, 80, 80),
        HighwaySpeedRow("수도권제1순환선", "판교JCT", "퇴계원IC", 32.9, 100, 100),
        HighwaySpeedRow("중앙선", "금호JCT", "춘천휴게소(춘천)인근", 272.2, 100, 100),
        HighwaySpeedRow("중앙선", "춘천휴게소(춘천)인근", "춘천IC", 5.5, 100, 80),
        HighwaySpeedRow("중앙선지선", "김해JCT", "양산JCT", 17.4, 100, 100)
    )

    @Test
    fun `V070_속도01 2자 지명은 접미 토큰과 도로명 문맥으로 오매칭되지 않는다`() {
        // '울산' 만으로는 울산IC/울산TG 를 매칭하지 않는다 → 노선 기본값 100(길이 가중)
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "울산고속도로", listOf("울산")))
        // 접미 토큰이 있으면 그 구간 — 울산TG→울산IC(종점방향 80)
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "울산고속도로", listOf("울산IC")))
        // 도로명 문자열이 문맥에 들어가도 매칭되지 않는다(호출부에서도 제외)
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "호남고속도로", listOf("호남고속도로")))
    }

    @Test
    fun `V070_속도06 영동선 오원4교 기점방향 80 이 반환된다`() {
        // 오원4교(앞)·횡성휴게소(지난) → row4 매칭, 가장 가까운 오원4교가 start → 기점방향 80
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "영동고속도로", listOf("오원4교", "횡성휴게소")))
        // 오원4교만 있으면 동점 → 앞 지점이 종점인 행(북수원~오원4교 100) 우선
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "영동고속도로", listOf("오원4교")))
    }

    @Test
    fun `V070_속도08 별칭과 지선 분리`() {
        // 평택파주 → 평택화성 수원문산선
        val pf = HighwaySpeedLimitPolicy.rowsForRoad(rows, "평택파주고속도로")
        assertTrue(pf.isNotEmpty())
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "평택파주고속도로", listOf("성채소하IC")))
        // 서울외곽순환 → 수도권제1순환선
        assertTrue(HighwaySpeedLimitPolicy.rowsForRoad(rows, "서울외곽순환고속도로").any { it.routeName == "수도권제1순환선" })
        // 호남고속도로에는 호남선지선 이 섞이지 않는다
        val hn = HighwaySpeedLimitPolicy.rowsForRoad(rows, "호남고속도로")
        assertEquals(listOf("호남선"), hn.map { it.routeName }.distinct())
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "호남고속도로", listOf("계룡IC")))
        // 호남고속도로지선 → 호남선지선
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "호남고속도로지선", listOf("계룡IC")))
        // 중앙고속도로에는 중앙선지선 이 섞이지 않는다
        assertEquals(listOf("중앙선"), HighwaySpeedLimitPolicy.rowsForRoad(rows, "중앙고속도로").map { it.routeName }.distinct())
        // 중앙선 춘천 방면(지난 문맥 아님) → 기본 100
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "중앙고속도로", emptyList()))
    }

    // ── 휴게소 (휴게소-01) ─────────────────────────────────────────
    @Test
    fun `V070_휴게소 CSV 파싱과 속도별 탄력 거리`() {
        val csv = """
            휴게소명,도로종류,도로노선번호,도로노선명,도로노선방향,위도,경도,휴게소종류
            강릉(강릉),고속국도,50,영동선,하행,37.758206,128.806648,일반휴게소
            ,,,,37.0,127.0,일반휴게소
            바깥,고속국도,1,경부선,상행,10.0,10.0,일반휴게소
        """.trimIndent()
        val list = RestAreaPolicy.parseCsv(csv)
        assertEquals(1, list.size)
        assertEquals("강릉(강릉)", list[0].name)
        assertEquals("영동선", list[0].roadName)
        assertEquals(1000.0, RestAreaPolicy.advanceRangeM(80.0), 0.001)
        assertEquals(1500.0, RestAreaPolicy.advanceRangeM(100.0), 0.001)
        assertEquals(2000.0, RestAreaPolicy.advanceRangeM(120.0), 0.001)
        assertEquals(300.0, RestAreaPolicy.nearRangeM(60.0), 0.001)
        assertEquals(500.0, RestAreaPolicy.nearRangeM(120.0), 0.001)
        assertTrue(RestAreaPolicy.advanceRangeM(80.0) < RestAreaPolicy.advanceRangeM(100.0))
        assertTrue(RestAreaPolicy.advanceText("횡성휴게소", 1500.0).contains("횡성휴게소"))
        assertTrue(RestAreaPolicy.nearText("횡성휴게소", 400.0).contains("횡성휴게소"))
        assertTrue(RestAreaPolicy.routeMatches("영동선", "영동고속도로"))
        assertFalse(RestAreaPolicy.routeMatches("경부선", "영동고속도로"))
    }

    @Test
    fun `V070_휴게소 진행 방향 안에서 가장 가까운 곳을 고른다`() {
        val areas = listOf(
            RestArea("앞휴게소", "영동선", "50", "하행", 37.0010, 127.0000, "일반휴게소"),   // 북쪽 111m
            RestArea("뒤휴게소", "영동선", "50", "상행", 36.9990, 127.0000, "일반휴게소"),   // 남쪽 111m(반대)
            RestArea("먼휴게소", "영동선", "50", "하행", 37.0200, 127.0000, "일반휴게소")    // 2.2km
        )
        val ahead = RestAreaPolicy.nearestAhead(areas, 37.0, 127.0, 0f, "영동고속도로")
        assertNotNull(ahead)
        assertEquals("앞휴게소", ahead!!.area.name)
        assertNull(RestAreaPolicy.nearestAhead(areas, 37.0, 127.0, 180f, "영동고속도로")?.takeIf { it.area.name == "앞휴게소" })
        // 반대 방향(남쪽)에서는 뒤휴게소가 앞
        val back = RestAreaPolicy.nearestAhead(areas, 37.0, 127.0, 180f, "영동고속도로")
        assertEquals("뒤휴게소", back!!.area.name)
    }

    // ── 밝기 토큰 (D-2) ─────────────────────────────────────────────
    @Test
    fun `V070_유도선 단색 4단 밝기 토큰`() {
        assertEquals("#00FF66", HudBrightnessTokens.GREEN_HEX)
        assertEquals(1.00f, HudBrightnessTokens.MY_BRANCH, 0.0001f)
        assertEquals(0.60f, HudBrightnessTokens.INTERSECTION_INSIDE, 0.0001f)
        assertEquals(0.40f, HudBrightnessTokens.OTHER_BRANCH, 0.0001f)
        assertEquals(0.08f, HudBrightnessTokens.DIVIDER, 0.0001f)
        assertEquals(255, HudBrightnessTokens.alphaOf(HudBrightnessTokens.MY_BRANCH))
        assertEquals(20, HudBrightnessTokens.alphaOf(HudBrightnessTokens.DIVIDER))
    }
}
