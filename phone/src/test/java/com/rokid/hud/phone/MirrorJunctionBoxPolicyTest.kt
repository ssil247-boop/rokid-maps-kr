package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.6 단위 테스트 — **연동 모드 분기 상세 박스 정책**([MirrorJunctionBoxPolicy]) ·
 * **연동 모드 미니맵/분기 박스 설정**([MirrorMiniMapSetting] · [MirrorJunctionBoxSetting]).
 *
 * 공개 예시 지명(`만수로`, `만수사거리`, `서인천IC`, `경인고속도로`, `서울 방면`)만 쓴다.
 */
class MirrorJunctionBoxPolicyTest {

    private fun memStore() = object : KeyValueStore {
        private val m = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
        override fun contains(key: String): Boolean = m.containsKey(key)
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun keys(): Set<String> = m.keys.toSet()
    }

    private fun noti(
        maneuver: String = "",
        distanceM: Int = -1,
        roadName: String = "",
        rawText: String = "",
        mode: String = "driving"
    ) = MirrorNavState(
        source = MirrorNavSource.NAVER,
        mode = mode,
        maneuver = maneuver,
        distanceM = distanceM,
        roadName = roadName,
        rawText = rawText
    )

    // ── 1. 평소 직진·범위 밖 → 완전 숨김 ─────────────────────────────────────

    @Test
    fun `직진 중에는 어떤 거리에서도 박스를 띄우지 않는다`() {
        val straight = noti(maneuver = "straight", distanceM = 120, roadName = "만수로", rawText = "만수로 · 직진 · 120m")
        assertEquals("", MirrorJunctionBoxPolicy.kindOf(straight))
        assertNull(MirrorJunctionBoxPolicy.build(straight))
        // 직진 문구만 있고 회전·고속도로 토큰이 없으면 숨김
        val straightText = noti(distanceM = 80, rawText = "만수로 직진 안내 80m")
        assertNull(MirrorJunctionBoxPolicy.build(straightText))
    }

    @Test
    fun `교차로 회전은 300m 까지이고 301m 부터는 숨긴다`() {
        val r300 = noti(maneuver = "right", distanceM = 300, roadName = "만수사거리",
            rawText = "만수사거리 · 우회전 · 300m")
        assertTrue(MirrorJunctionBoxPolicy.shouldShow(true, MirrorJunctionBoxPolicy.KIND_JUNCTION, 300))
        assertFalse(MirrorJunctionBoxPolicy.shouldShow(true, MirrorJunctionBoxPolicy.KIND_JUNCTION, 301))
        assertTrue(MirrorJunctionBoxPolicy.shouldShow(true, MirrorJunctionBoxPolicy.KIND_JUNCTION, 0))
        assertFalse(MirrorJunctionBoxPolicy.shouldShow(true, MirrorJunctionBoxPolicy.KIND_JUNCTION, -1))
        assertNull(MirrorJunctionBoxPolicy.build(r300.copy(distanceM = 301)))
        assertNull(MirrorJunctionBoxPolicy.build(r300.copy(distanceM = -1)))
        assertEquals(MirrorJunctionBoxPolicy.KIND_JUNCTION, MirrorJunctionBoxPolicy.kindOf(r300))
    }

    @Test
    fun `고속도로 진입·IC·JC·요금소는 1km 까지이고 1001m 부터는 숨긴다`() {
        val highway = noti(maneuver = "highway_enter", distanceM = 1000, roadName = "서인천IC",
            rawText = "경인고속도로 진입 · 서인천IC · 서울 방면 · 1km")
        assertTrue(MirrorJunctionBoxPolicy.shouldShow(true, MirrorJunctionBoxPolicy.KIND_HIGHWAY, 1000))
        assertFalse(MirrorJunctionBoxPolicy.shouldShow(true, MirrorJunctionBoxPolicy.KIND_HIGHWAY, 1001))
        assertFalse(MirrorJunctionBoxPolicy.shouldShow(true, MirrorJunctionBoxPolicy.KIND_HIGHWAY, -1))
        assertEquals(MirrorJunctionBoxPolicy.KIND_HIGHWAY, MirrorJunctionBoxPolicy.kindOf(highway))
        assertNull(MirrorJunctionBoxPolicy.build(highway.copy(distanceM = 1001)))
        assertTrue(MirrorJunctionBoxPolicy.build(highway) != null)
    }

    @Test
    fun `설정 OFF 면 박스를 만들지 않는다`() {
        val r300 = noti(maneuver = "right", distanceM = 300, roadName = "만수사거리",
            rawText = "만수사거리 · 우회전 · 300m")
        assertNull(MirrorJunctionBoxPolicy.build(r300, boxEnabled = false))
        val highway = noti(maneuver = "highway_enter", distanceM = 600, roadName = "서인천IC",
            rawText = "경인고속도로 진입 · 서인천IC · 서울 방면 · 600m")
        assertNull(MirrorJunctionBoxPolicy.build(highway, boxEnabled = false))
    }

    // ── 2. 교차로 분기 박스 ────────────────────────────────────────────────

    @Test
    fun `교차로 우회전 300m — 만수사거리 + 차선 수 미확인 단순 방향 힌트 (v5_7)`() {
        val r = noti(maneuver = "right", distanceM = 300, roadName = "만수사거리",
            rawText = "만수사거리 · 우회전 · 300m")
        // v5.7: 차선 수 미확인(기본값)이면 4칸을 지어내지 않고 단순 방향 힌트만
        val kakao = MirrorNavPolicy.kakaoLaneHint("right")
        val box = MirrorJunctionBoxPolicy.build(r, laneHint = kakao, boxEnabled = true, laneHintEnabled = true)!!
        assertEquals("junction", box.kind)
        assertEquals("right", box.variant)
        assertEquals("만수사거리", box.title)
        assertEquals("우회전", box.subtitle)
        assertEquals("우회전 → 우측 차선", box.laneHint)
        assertEquals("", box.laneCodes)
        assertEquals(300, box.distM)
        // 실제 차선 수가 확인된 경우에만 숫자 4칸을 쓴다
        val known = MirrorNavPolicy.kakaoLaneHint("right", 4)
        val boxKnown = MirrorJunctionBoxPolicy.build(r, laneHint = known, boxEnabled = true, laneHintEnabled = true)!!
        assertEquals("우회전 3·4차선 (보조 참고)", boxKnown.laneHint)
        assertEquals("S,S,R,R", boxKnown.laneCodes)
    }

    @Test
    fun `카카오 힌트가 없으면 폴백 방향 힌트만 쓰고 4칸을 지어내지 않는다`() {
        val r = noti(maneuver = "left", distanceM = 150, roadName = "만수사거리",
            rawText = "만수사거리 좌회전 150m")
        val box = MirrorJunctionBoxPolicy.build(r, laneHint = null)!!
        assertEquals("left", box.variant)
        assertEquals("좌회전", box.subtitle)
        assertEquals("좌회전 → 좌측 차선", box.laneHint)
        assertEquals("", box.laneCodes)
    }

    @Test
    fun `유턴과 보조 차선 힌트 OFF 조합`() {
        val u = noti(maneuver = "uturn", distanceM = 80, roadName = "만수사거리", rawText = "유턴 80m")
        val box = MirrorJunctionBoxPolicy.build(u)!!
        assertEquals("uturn", box.variant)
        assertEquals("유턴", box.subtitle)
        assertEquals("", box.laneCodes)
        // 보조 차선 힌트 OFF — 박스는 뜨지만 차선 칸은 비운다
        val noLane = MirrorJunctionBoxPolicy.build(u, laneHintEnabled = false)!!
        assertEquals("", noLane.laneHint)
        assertEquals("", noLane.laneCodes)
    }

    @Test
    fun `회전 문구가 maneuver 없이 텍스트에만 있어도 트리거된다`() {
        for ((text, variant) in listOf(
            "만수사거리에서 좌회전 200m" to "left",
            "만수사거리 우회전 120m" to "right",
            "만수사거리 유턴 60m" to "uturn"
        )) {
            val n = noti(maneuver = "", distanceM = 200, roadName = "만수사거리", rawText = text)
            assertEquals(MirrorJunctionBoxPolicy.KIND_JUNCTION, MirrorJunctionBoxPolicy.kindOf(n))
            assertEquals(variant, MirrorJunctionBoxPolicy.junctionVariant(n))
        }
    }

    // ── 3. 고속도로/IC 분기 박스 ────────────────────────────────────────────

    @Test
    fun `고속도로 진입 600m — 경인고속도로 진입 · 서인천IC · 서울 방면 + 권장 차선`() {
        val n = noti(maneuver = "highway_enter", distanceM = 600, roadName = "서인천IC",
            rawText = "경인고속도로 진입 · 서인천IC · 서울 방면 · 600m")
        assertEquals(MirrorJunctionBoxPolicy.KIND_HIGHWAY, MirrorJunctionBoxPolicy.kindOf(n))
        val box = MirrorJunctionBoxPolicy.build(n)!!
        assertEquals("highway", box.kind)
        assertEquals("highway_enter", box.variant)
        assertEquals("경인고속도로 진입", box.title)
        assertEquals("서인천IC · 서울 방면", box.subtitle)
        assertEquals("우측 진입로 합류", box.laneHint)
        // v5.7: 고속도로 박스도 차선 수 미확인 시 4칸을 지어내지 않는다
        assertEquals("", box.laneCodes)
        assertEquals(600, box.distM)
    }

    @Test
    fun `IC 출구·JC 분기·요금소 문구를 각각의 모식도 종류로 바꾼다`() {
        val icExit = noti(maneuver = "ic_exit", distanceM = 800, roadName = "서인천IC",
            rawText = "서인천IC 출구 · 서울 방면 · 800m")
        val exitBox = MirrorJunctionBoxPolicy.build(icExit)!!
        assertEquals("ic_exit", exitBox.variant)
        assertEquals("서인천IC 진출", exitBox.title)
        assertTrue(exitBox.subtitle.contains("서울 방면"))
        assertEquals("우측 차선으로 진출", exitBox.laneHint)
        assertEquals("", exitBox.laneCodes)

        val jc = noti(distanceM = 500, rawText = "부천JC 분기 · 인천 방면 · 500m")
        val jcBox = MirrorJunctionBoxPolicy.build(jc)!!
        assertEquals("jc", jcBox.variant)
        assertEquals("부천JC 분기", jcBox.title)
        assertEquals("인천 방면", jcBox.subtitle)

        val toll = noti(distanceM = 200, rawText = "인천요금소 · 200m")
        val tollBox = MirrorJunctionBoxPolicy.build(toll)!!
        assertEquals("toll", tollBox.variant)
        assertEquals("인천요금소", tollBox.title)
        assertEquals("요금소 차선 유지", tollBox.laneHint)
    }

    @Test
    fun `IC·JC·분기·출구·요금소 토큰이 maneuver 없이도 자동 트리거된다`() {
        for (text in listOf(
            "서인천IC 600m", "부천 JC 400m", "분기점 300m", "출구 500m", "인천요금소 200m", "고속도로 진입 1km"
        )) {
            val n = noti(distanceM = 400, rawText = text)
            assertEquals("text=$text", MirrorJunctionBoxPolicy.KIND_HIGHWAY, MirrorJunctionBoxPolicy.kindOf(n))
        }
    }

    @Test
    fun `영문 단어 속 ic 문자는 IC 트리거가 아니다`() {
        // traffic 속 `ic` 같은 부분 일치는 트리거하지 않는다
        val n = noti(maneuver = "straight", distanceM = 100, rawText = "traffic info 100m")
        assertFalse(MirrorJunctionBoxPolicy.hasHighwayTrigger("traffic info"))
        assertEquals("", MirrorJunctionBoxPolicy.kindOf(n))
    }

    @Test
    fun `대중교통·도보 모드는 분기 박스를 띄우지 않는다`() {
        val bus = noti(maneuver = "right", distanceM = 200, roadName = "시청앞 정류장",
            rawText = "72번 · 시청앞 정류장 · 우회전 200m", mode = "transit")
        assertNull(MirrorJunctionBoxPolicy.build(bus))
        val walk = noti(maneuver = "right", distanceM = 200, mode = "walking", rawText = "도보 200m 우회전")
        assertNull(MirrorJunctionBoxPolicy.build(walk))
    }

    // ── 4. overlay 결합 + 설정 ────────────────────────────────────────────

    @Test
    fun `overlay 가 미니맵 스위치와 분기 박스 필드를 그대로 싣는다`() {
        val r = noti(maneuver = "right", distanceM = 300, roadName = "만수사거리",
            rawText = "만수사거리 · 우회전 · 300m")
        val db = MirrorNavPolicy.DbFallback()
        val on = MirrorNavPolicy.overlay(r, db, laneHintEnabled = true, miniMapEnabled = true, junctionBoxEnabled = true)
        assertTrue(on.mirrorMiniMap)
        assertEquals("junction", on.mirrorBoxKind)
        assertEquals("right", on.mirrorBoxVariant)
        assertEquals("만수사거리", on.mirrorBoxTitle)
        // v5.7: 카카오 힌트가 없을 때 overlay 는 단순 방향 힌트만 싣고 4칸을 지어내지 않는다
        assertEquals("", on.mirrorBoxLaneCodes)
        assertEquals(300, on.mirrorBoxDistM)
        // 미니맵 OFF · 박스 OFF 조합
        val off = MirrorNavPolicy.overlay(r, db, laneHintEnabled = true, miniMapEnabled = false, junctionBoxEnabled = false)
        assertFalse(off.mirrorMiniMap)
        assertEquals("", off.mirrorBoxKind)
        assertEquals("", off.mirrorBoxTitle)
        assertEquals(-1, off.mirrorBoxDistM)
        // v5.4 필드(보조 차선 힌트)는 그대로 유지
        assertEquals("우회전 → 우측 차선", on.mirrorLaneHint)
    }

    @Test
    fun `미니맵·분기 박스 설정은 기본 ON 이고 저장값을 읽는다`() {
        val s = memStore()
        assertTrue(MirrorMiniMapSetting.load(s))
        assertTrue(MirrorJunctionBoxSetting.load(s))
        MirrorMiniMapSetting.save(s, false)
        MirrorJunctionBoxSetting.save(s, false)
        assertFalse(MirrorMiniMapSetting.load(s))
        assertFalse(MirrorJunctionBoxSetting.load(s))
        MirrorMiniMapSetting.save(s, true)
        assertTrue(MirrorMiniMapSetting.load(s))
        assertEquals("mirror_mini_map_enabled", MirrorMiniMapSetting.KEY_MIRROR_MINI_MAP)
        assertEquals("mirror_junction_box_enabled", MirrorJunctionBoxSetting.KEY_MIRROR_JUNCTION_BOX)
        MirrorMiniMapSetting.invalidateCache()
        MirrorJunctionBoxSetting.invalidateCache()
    }
}
