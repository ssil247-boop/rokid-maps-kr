package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ApartmentOutlinePolicy
import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.EyeComfortPolicy
import com.rokid.hud.shared.guide.PlaceOutlineCodec
import com.rokid.hud.shared.guide.ReroutePolicy
import com.rokid.hud.shared.guide.SignBoardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.71 공용 정책 회귀 테스트 —
 * EYE-01(배터리 절약+눈 피로 방지) · SIGN-01(방면 이정표지판) · APT-01(아파트 단지 레이어) ·
 * REROUTE-01(즉시 재탐색) · HUD-01(원본 길안내 SSOT 정렬).
 */
class V071PoliciesTest {

    // ── EYE-01 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_EYE01 야간·저조도·장시간에만 테두리+디밍을 켠다`() {
        // 낮 12시 · 조도 모름 · 5분 → 디밍 아님(최소 표시만)
        assertFalse(EyeComfortPolicy.dimActive(true, 12, -1f, 5))
        assertEquals(EyeComfortPolicy.MODE_MINIMAL, EyeComfortPolicy.modeBits(true, 12, -1f, 5))
        // 야간(20시) → 디밍
        assertTrue(EyeComfortPolicy.dimActive(true, 20, -1f, 5))
        assertEquals(EyeComfortPolicy.MODE_BORDER_MINIMAL, EyeComfortPolicy.modeBits(true, 20, -1f, 5))
        // 저조도(lux 5) → 디밍
        assertTrue(EyeComfortPolicy.dimActive(true, 12, 5f, 5))
        // 장시간(30분↑) → 디밍
        assertTrue(EyeComfortPolicy.dimActive(true, 12, 100f, 30))
        assertFalse(EyeComfortPolicy.dimActive(true, 12, 100f, 29))
        // OFF → 아무것도 안 함
        assertEquals(EyeComfortPolicy.MODE_OFF, EyeComfortPolicy.modeBits(false, 22, 0f, 60))
        assertFalse(EyeComfortPolicy.dimActive(false, 22, 0f, 60))
        assertTrue(EyeComfortPolicy.isDim(EyeComfortPolicy.MODE_BORDER_DIM))
        assertTrue(EyeComfortPolicy.isMinimal(EyeComfortPolicy.MODE_BORDER_MINIMAL))
        assertFalse(EyeComfortPolicy.isMinimal(EyeComfortPolicy.MODE_BORDER_DIM))
    }

    @Test
    fun `V071_EYE01 직선·임박 없음일 때만 최소 표시한다`() {
        val far = ElasticDisplayPolicy.turnRangeM(50.0) + 200.0
        assertTrue(EyeComfortPolicy.minimalStraight(EyeComfortPolicy.MODE_MINIMAL, "straight", far, 50.0, false))
        // 임박 이벤트 있으면 최소 표시 아님
        assertFalse(EyeComfortPolicy.minimalStraight(EyeComfortPolicy.MODE_MINIMAL, "straight", far, 50.0, true))
        // 회전 안내면 아님
        assertFalse(EyeComfortPolicy.minimalStraight(EyeComfortPolicy.MODE_MINIMAL, "left", far, 50.0, false))
        // 교차로 임박 거리 안이면 아님
        assertFalse(EyeComfortPolicy.minimalStraight(EyeComfortPolicy.MODE_MINIMAL, "straight", 50.0, 50.0, false))
        // OFF 면 안 함
        assertFalse(EyeComfortPolicy.minimalStraight(EyeComfortPolicy.MODE_OFF, "straight", far, 50.0, false))
    }

    @Test
    fun `V071_EYE01 20분마다 휴식 알림이 한 번씩 뜬다`() {
        assertFalse(EyeComfortPolicy.breakDue(19, 0))
        assertTrue(EyeComfortPolicy.breakDue(20, 0))
        assertFalse(EyeComfortPolicy.breakDue(39, 20))
        assertTrue(EyeComfortPolicy.breakDue(40, 20))
        assertFalse(EyeComfortPolicy.breakDue(40, 40))
        assertTrue(EyeComfortPolicy.BREAK_BADGE_TEXT.contains("20분"))
        assertTrue(EyeComfortPolicy.BREAK_VOICE_TEXT.contains("눈"))
        assertTrue(EyeComfortPolicy.DIM_ALPHA_SCALE in 0.5f..0.7f)
    }

    // ── SIGN-01 ────────────────────────────────────────────────────────
    @Test
    fun `V071_SIGN01 방면 지명을 안내 문장에서 뽑는다`() {
        val (t1, s1) = SignBoardPolicy.parseDirectionPhrase("좌회전 — 청라·인천공항·영종 방면")
        assertEquals("청라", t1)
        assertEquals("인천공항·영종", s1)
        val (t2, s2) = SignBoardPolicy.parseDirectionPhrase("우회전 — 의성IC·군위 방면")
        assertEquals("의성IC", t2)
        assertEquals("군위", s2)
        assertEquals("" to "", SignBoardPolicy.parseDirectionPhrase("직진"))
    }

    @Test
    fun `V071_SIGN01 OSM turn+destination lanes 로 2~3칸 이정표지판을 만든다`() {
        val board = SignBoardPolicy.build(
            maneuver = "left",
            instruction = "좌회전 — 청라·인천공항·영종 방면",
            landmark = "",
            roadName = "경명대로",
            turnLanesRaw = "left|through|right",
            destinationLanesRaw = "청라|검단|계양",
            distM = 250.0,
            speedKmh = 48.0
        )
        assertNotNull(board)
        board!!
        assertEquals(3, board.slots.size)
        assertEquals(0, board.activeIndex)
        assertEquals("L", board.mine!!.dir)
        assertEquals("청라", board.mine!!.title)
        assertEquals("인천공항·영종", board.mine!!.sub1)
        assertEquals(listOf("L", "S", "R"), board.slots.map { it.dir })
        assertEquals("검단", board.slots[1].title)
        assertEquals("계양", board.slots[2].title)
        // 직렬화 왕복
        val enc = SignBoardPolicy.encode(board)
        assertTrue(enc.isNotEmpty() && enc.length <= SignBoardPolicy.FIELD_MAX_CHARS)
        val dec = SignBoardPolicy.decode(enc)
        assertNotNull(dec)
        assertEquals(board.activeIndex, dec!!.activeIndex)
        assertEquals(board.slots.map { it.dir to it.title }, dec.slots.map { it.dir to it.title })
    }

    @Test
    fun `V071_SIGN01 OSM 방면 정보가 없으면 내 방향 단독으로 띄운다`() {
        val board = SignBoardPolicy.build(
            maneuver = "right",
            instruction = "우회전 — 의성IC·군위 방면",
            landmark = "의성IC",
            roadName = "국도 5호선",
            turnLanesRaw = "",
            destinationLanesRaw = "",
            distM = 400.0,
            speedKmh = 72.0
        )
        assertNotNull(board)
        board!!
        assertEquals(1, board.slots.size)
        assertTrue(board.single)
        assertEquals("R", board.slots[0].dir)
        assertEquals("의성IC", board.slots[0].title)
        assertEquals("군위", board.slots[0].sub1)
        // 직진·먼 거리·유턴 아님 → 표지판 없음
        assertNull(SignBoardPolicy.build("straight", "직진", distM = 100.0, speedKmh = 50.0))
        assertNull(SignBoardPolicy.build("left", "좌회전", distM = 5000.0, speedKmh = 50.0))
        assertTrue(SignBoardPolicy.approaching("left", 250.0, 48.0))
        assertFalse(SignBoardPolicy.approaching("straight", 250.0, 48.0))
    }

    // ── APT-01 ─────────────────────────────────────────────────────────
    private fun way(lat: Double, lng: Double, tags: String): String {
        val d = 0.00025
        return "{\"type\":\"way\",\"tags\":$tags,\"geometry\":[" +
            "{\"lat\":${lat - d},\"lon\":${lng - d}},{\"lat\":${lat - d},\"lon\":${lng + d}}," +
            "{\"lat\":${lat + d},\"lon\":${lng + d}},{\"lat\":${lat + d},\"lon\":${lng - d}}]}"
    }

    @Test
    fun `V071_APT01 아파트 단지 경계와 개별 동을 4단 밝기 레이어로 만든다`() {
        val lat = 37.5
        val lng = 126.73
        val b1 = way(37.50005, 126.73005, "{\"building\":\"apartments\",\"name\":\"래미안 102동\"}")
        val b2 = way(37.50030, 126.73030, "{\"building\":\"apartments\",\"name\":\"101동\"}")
        val b3 = way(37.50200, 126.73030, "{\"building\":\"apartments\",\"name\":\"103동\"}")
        val b4 = way(37.49950, 126.72980, "{\"building\":\"yes\",\"name\":\"상가\"}")
        val b5 = way(37.50060, 126.73060, "{\"landuse\":\"residential\",\"name\":\"래미안 아파트\"}")
        val body = "{\"elements\":[$b1,$b2,$b3,$b4,$b5]}"
        val site = ApartmentOutlinePolicy.parseOverpass(body, lat, lng)
        assertTrue(site.isApartment)
        val byLabel = site.polygons.associateBy { it.label }
        // 대상 동(가장 가까운 102동) = 100%
        assertEquals(ApartmentOutlinePolicy.LEVEL_TARGET, byLabel["102동"]!!.level)
        assertEquals("target", byLabel["102동"]!!.kind)
        // 단지 외곽 경계 = 40%
        assertEquals(ApartmentOutlinePolicy.LEVEL_MAIN, byLabel["래미안 아파트"]!!.level)
        assertEquals("boundary", byLabel["래미안 아파트"]!!.kind)
        // 60m 안 주변 동 = 40%, 먼 동 = 22%
        assertEquals(ApartmentOutlinePolicy.LEVEL_MAIN, byLabel["101동"]!!.level)
        assertEquals(ApartmentOutlinePolicy.LEVEL_FAINT, byLabel["103동"]!!.level)
        // 일반 건물 = 22%
        assertEquals(ApartmentOutlinePolicy.LEVEL_FAINT, byLabel["상가"]!!.level)
        // 직렬화 → 레이어 3단 이상
        val enc = ApartmentOutlinePolicy.encode(site.polygons)
        assertTrue(enc.isNotEmpty() && enc.length <= ApartmentOutlinePolicy.FIELD_MAX_CHARS)
        val layers = PlaceOutlineCodec.decodeLayered(enc)
        assertTrue(layers.size >= 3)
        assertTrue(layers.any { it.first == 1 } && layers.any { it.first == 2 } && layers.any { it.first == 3 })
        // 이전 v0.69 형식(레벨 접두 없음)도 level 1 로 읽힌다
        val legacy = PlaceOutlineCodec.encode(site.polygons.first().points)
        val legacyLayers = PlaceOutlineCodec.decodeLayered(legacy)
        assertEquals(1, legacyLayers.size)
        assertEquals(1, legacyLayers[0].first)
    }

    @Test
    fun `V071_APT01 아파트가 아니면 가장 가까운 건물 하나만 100퍼센트로 그린다`() {
        val b1 = way(37.50010, 126.73010, "{\"building\":\"commercial\",\"name\":\"상가\"}")
        val b2 = way(37.50150, 126.73010, "{\"building\":\"office\",\"name\":\"사무소\"}")
        val body = "{\"elements\":[$b1,$b2]}"
        val site = ApartmentOutlinePolicy.parseOverpass(body, 37.5, 126.73)
        assertFalse(site.isApartment)
        assertEquals(1, site.polygons.size)
        assertEquals(ApartmentOutlinePolicy.LEVEL_TARGET, site.polygons[0].level)
        assertEquals("상가", site.polygons[0].label)
    }

    // ── REROUTE-01 ─────────────────────────────────────────────────────
    @Test
    fun `V071_REROUTE01 정확도 좋은 fix 는 첫 틱에 바로, 튀김은 거른다`() {
        assertEquals(3_000L, ReroutePolicy.MIN_COOLDOWN_MS)
        // 정확도 10m → 첫 이탈 틱에 바로 재탐색(쿨다운 지남)
        assertTrue(ReroutePolicy.shouldReroute(true, 1, 10f, 12f, 10_000L))
        // 정확도 50m → 연속 2틱이어야
        assertFalse(ReroutePolicy.shouldReroute(true, 1, 50f, 12f, 10_000L))
        assertTrue(ReroutePolicy.shouldReroute(true, 2, 50f, 12f, 10_000L))
        // GPS 튀김(정확도 90m·속도 80m/s)은 이탈로 안 본다
        assertFalse(ReroutePolicy.shouldReroute(true, 5, 90f, 12f, 10_000L))
        assertFalse(ReroutePolicy.shouldReroute(true, 5, 10f, 80f, 10_000L))
        // 최소 쿨다운 3초 유지
        assertFalse(ReroutePolicy.shouldReroute(true, 1, 10f, 12f, 2_000L))
        assertTrue(ReroutePolicy.shouldReroute(true, 1, 10f, 12f, 3_100L))
        // 이탈 아님 → false
        assertFalse(ReroutePolicy.shouldReroute(false, 3, 10f, 12f, 10_000L))
        // 연속 카운트 — 튀김 fix 는 0 으로 되돌린다
        assertEquals(1, ReroutePolicy.nextConsecutive(true, 0, 10f, 10f))
        assertEquals(0, ReroutePolicy.nextConsecutive(true, 1, 95f, 10f))
        assertEquals(0, ReroutePolicy.nextConsecutive(false, 2, 10f, 10f))
    }

    // ── HUD-01 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_HUD01 중앙 화살표를 원본 길안내 SSOT 에 맞춘다`() {
        // 음성·원본 안내가 직진이면 중앙이 우회전이어도 직진
        assertEquals("straight", CenterManeuverPolicy.alignWithGuidance("right", "straight", "직진 — 청라 방면"))
        assertEquals("straight", CenterManeuverPolicy.alignWithGuidance("left", "straight", "직진"))
        // 원본이 우회전인데 중앙이 좌회전 → 원본(우회전)
        assertEquals("right", CenterManeuverPolicy.alignWithGuidance("left", "right", "우회전 — 계양 방면"))
        // 원본과 같은 계열이면 중앙(대각선 포함) 유지
        assertEquals("slight_left", CenterManeuverPolicy.alignWithGuidance("slight_left", "left", "좌회전 — 청라"))
        assertEquals("right", CenterManeuverPolicy.alignWithGuidance("right", "sharp_right", "급우회전"))
        // 회전교차로·유턴·분기(기하 보완 대상)는 중앙 값 유지
        assertEquals("right", CenterManeuverPolicy.alignWithGuidance("right", "roundabout", "회전교차로"))
        assertEquals("right", CenterManeuverPolicy.alignWithGuidance("right", "merge", "합류"))
        // 안내 문장의 대각선 보완도 SSOT 로 인정
        assertEquals("slight_right", CenterManeuverPolicy.alignWithGuidance("straight", "straight", "오른쪽 대각선 방향"))
    }
}
