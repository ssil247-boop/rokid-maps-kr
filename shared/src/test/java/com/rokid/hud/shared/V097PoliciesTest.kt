package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ApartmentLabelShortener
import com.rokid.hud.shared.guide.ApartmentPoiPolicy
import com.rokid.hud.shared.guide.MapPoiIconPolicy
import com.rokid.hud.shared.guide.SmoothTurnArrowPolicy
import com.rokid.hud.shared.guide.VoicePhraseDedupPolicy
import com.rokid.hud.shared.protocol.LandmarkItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.97 (versionCode 103) 공용 정책 테스트.
 *  - #1 `v0.97-SMOOTH-TURN-ARROW-AND-LANE-ICON-01`: 부드러운 단일 곡선 회전 화살표 기하 SSOT
 *  - #2 `v0.97-DEDUP-BANGMYEON-TTS-01`: 방면 조사 정규화·연속 중복 구절 축약
 *  - #3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`: 아파트 이름 축약·아파트 POI 선정/숨김·아이콘 분류
 */
class V097PoliciesTest {

    // ── #1 : 부드러운 회전 화살표 기하 ───────────────────────────────────────

    @Test
    fun `V097_1 좌 우 유턴 화살표는 모두 매끄러운 단일 곡선이고 상자 안에 들어온다`() {
        for (kind in SmoothTurnArrowPolicy.Kind.values()) {
            assertTrue("${kind} 부드러움", SmoothTurnArrowPolicy.isSmooth(kind))
            val g = SmoothTurnArrowPolicy.geometry(kind)
            assertTrue("${kind} 단위 상자 안", g.fitsUnitBox())
            val b = SmoothTurnArrowPolicy.bounds(kind)
            assertTrue("${kind} 경계 유효", b[2] > b[0] && b[3] > b[1])
            assertTrue("${kind} 경계 상자 안", b[0] >= -0.001f && b[1] >= -0.001f && b[2] <= 1.001f && b[3] <= 1.001f)
        }
        // 좌회전: 시작 접선 수직(위) · 끝 접선 수평(왼쪽) + 화살촉이 왼쪽
        val left = SmoothTurnArrowPolicy.geometry(SmoothTurnArrowPolicy.Kind.LEFT)
        assertEquals(left.startX, left.c1x, 0f)
        assertTrue(left.c1y < left.startY)
        assertEquals(left.endY, left.c2y, 0f)
        assertTrue(left.tipX < left.baseX)
        // 우회전은 좌회전의 좌우 대칭(같은 곡선 비율)
        val right = SmoothTurnArrowPolicy.geometry(SmoothTurnArrowPolicy.Kind.RIGHT)
        assertEquals(1f - left.startX, right.startX, 1e-4f)
        assertEquals(1f - left.c1x, right.c1x, 1e-4f)
        assertEquals(1f - left.c2x, right.c2x, 1e-4f)
        assertEquals(1f - left.endX, right.endX, 1e-4f)
        assertEquals(1f - left.tipX, right.tipX, 1e-4f)
        assertEquals(left.halfW, right.halfW, 1e-4f)
        // 유턴: 아치 시작·끝 접선 수직, 화살촉 아래 방향
        val u = SmoothTurnArrowPolicy.geometry(SmoothTurnArrowPolicy.Kind.UTURN)
        assertFalse(u.archY.isNaN())
        assertEquals(u.startX, u.c1x, 0f)
        assertEquals(u.endX, u.c2x, 0f)
        assertTrue(u.tipY > u.baseY)
        // 화살촉은 줄기보다 큰 삼각형(halfW 0.16 — v0.96 0.62*size 보다 넉넉)
        assertTrue("화살촉 반폭 ${left.halfW}", left.halfW >= 0.15f)
        // 코드·기동 문자열 매핑
        assertEquals(SmoothTurnArrowPolicy.Kind.LEFT, SmoothTurnArrowPolicy.kindOf("L"))
        assertEquals(SmoothTurnArrowPolicy.Kind.RIGHT, SmoothTurnArrowPolicy.kindOf("R"))
        assertEquals(SmoothTurnArrowPolicy.Kind.UTURN, SmoothTurnArrowPolicy.kindOf("U"))
        assertNull(SmoothTurnArrowPolicy.kindOf("S"))
        assertEquals(SmoothTurnArrowPolicy.Kind.LEFT, SmoothTurnArrowPolicy.kindOfManeuver("left"))
        assertEquals(SmoothTurnArrowPolicy.Kind.RIGHT, SmoothTurnArrowPolicy.kindOfManeuver("sharp_right"))
        assertEquals(SmoothTurnArrowPolicy.Kind.UTURN, SmoothTurnArrowPolicy.kindOfManeuver("uturn"))
        assertNull(SmoothTurnArrowPolicy.kindOfManeuver("straight"))
    }

    // ── #2 : 방면 조사 정규화 · 연속 중복 축약 ─────────────────────────────

    @Test
    fun `V097_2 방면 조사 정규화와 앞머리 방면 절 제거`() {
        assertEquals("청라", VoicePhraseDedupPolicy.normalizeDirection("청라 방면으로"))
        assertEquals("청라", VoicePhraseDedupPolicy.normalizeDirection("청라 방면"))
        assertEquals("청라", VoicePhraseDedupPolicy.normalizeDirection("청라 방향으로"))
        assertEquals("청라", VoicePhraseDedupPolicy.normalizeDirection("청라 방향"))
        assertEquals("청라", VoicePhraseDedupPolicy.normalizeDirection("청라쪽으로"))
        assertEquals("청라", VoicePhraseDedupPolicy.normalizeDirection("청라쪽"))
        assertEquals("청라", VoicePhraseDedupPolicy.normalizeDirection("청라"))
        assertEquals("", VoicePhraseDedupPolicy.normalizeDirection("  "))
        // 입자만 남는 비정상 입력은 원문 유지
        assertEquals("방면", VoicePhraseDedupPolicy.normalizeDirection("방면"))
        // phrase 앞머리 방면 절 제거
        assertEquals("좌회전", VoicePhraseDedupPolicy.stripLeadingParticle("방면으로 좌회전"))
        assertEquals("좌회전", VoicePhraseDedupPolicy.stripLeadingParticle("방면 좌회전"))
        assertEquals("청라 방면으로 좌회전", VoicePhraseDedupPolicy.stripLeadingParticle("청라 방면으로 좌회전"))
        assertTrue(VoicePhraseDedupPolicy.hasParticle("방면으로 좌회전"))
        assertTrue(VoicePhraseDedupPolicy.hasParticle("청라 방면 좌회전"))
        assertFalse(VoicePhraseDedupPolicy.hasParticle("좌회전"))
    }

    @Test
    fun `V097_2 연속 중복 방면 구절은 첫 구절 하나로 축약된다`() {
        assertEquals("청라 방면으로 좌회전",
            VoicePhraseDedupPolicy.collapse("청라 방면으로 방면으로 좌회전"))
        assertEquals("방면으로 좌회전",
            VoicePhraseDedupPolicy.collapse("방면으로 방면으로 좌회전"))
        assertEquals("방면 좌회전", VoicePhraseDedupPolicy.collapse("방면 방면 좌회전"))
        assertEquals("방향으로 우회전",
            VoicePhraseDedupPolicy.collapse("방향으로 방향으로 우회전"))
        assertEquals("방면으로 좌회전",
            VoicePhraseDedupPolicy.collapse("방면으로 방면 좌회전"))
        assertEquals("방면으로좌회전",
            VoicePhraseDedupPolicy.collapse("방면으로방면으로좌회전"))
        // 정상 문장은 건드리지 않는다
        assertEquals(
            "약 300미터 앞 청라 방면으로 좌회전입니다.",
            VoicePhraseDedupPolicy.collapse("약 300미터 앞 청라 방면으로 좌회전입니다.")
        )
        // `왼쪽으로` 같은 일반 단어는 축약하지 않는다
        assertEquals("왼쪽으로 우회전입니다.", VoicePhraseDedupPolicy.collapse("왼쪽으로 우회전입니다."))
        assertEquals("", VoicePhraseDedupPolicy.collapse(""))
    }

    // ── #3 : 아파트 이름 축약 ────────────────────────────────────────────────

    @Test
    fun `V097_3 긴 아파트 단지명은 말줄임 없이 짧고 알아보기 쉽게 축약된다`() {
        assertEquals("한화포레나", ApartmentLabelShortener.shorten("인천청라국제도시한화포레나아파트"))
        assertEquals("청라한화포레나", ApartmentLabelShortener.shorten("청라국제도시한화포레나아파트"))
        assertEquals("한화포레나", ApartmentLabelShortener.shorten("인천광역시 서구 청라동 한화포레나아파트"))
        assertEquals("계양산반도유보라", ApartmentLabelShortener.shorten("계양산반도유보라아이비파크아파트"))
        assertEquals("한신휴플러스", ApartmentLabelShortener.shorten("가정동한신휴플러스아파트"))
        assertEquals("한신휴플러스", ApartmentLabelShortener.shorten("인천 서구 가정동 한신휴플러스아파트"))
        assertEquals("우미린", ApartmentLabelShortener.shorten("인천 서구 가정동 우미린 아파트"))
        assertEquals("래미안", ApartmentLabelShortener.shorten("래미안1단지"))
        assertEquals("힐스테이트", ApartmentLabelShortener.shorten("힐스테이트 2차 아파트"))
        assertEquals("신동아파밀리에", ApartmentLabelShortener.shorten("신동아파밀리에아파트"))
        assertEquals("자이더포레스트", ApartmentLabelShortener.shorten("인천계양자이더포레스트"))
        assertEquals("대방노블랜드", ApartmentLabelShortener.shorten("새솔마을대방노블랜드아파트"))
        assertEquals("더샵퍼스트월드", ApartmentLabelShortener.shorten("송도더샵퍼스트월드아파트"))
        assertEquals("검단우미린파크뷰", ApartmentLabelShortener.shorten("검단신도시우미린파크뷰아파트"))
        assertEquals("e편한세상레이크", ApartmentLabelShortener.shorten("e편한세상레이크포레아파트"))
        assertEquals("아파트", ApartmentLabelShortener.shorten("아파트"))
        assertEquals("", ApartmentLabelShortener.shorten("   "))
        // 말줄임(…·...) 문자 없음
        for (raw in listOf(
            "인천청라국제도시한화포레나아파트", "계양산반도유보라아이비파크아파트",
            "행복한마을푸른숲어린이공원아파트", "e편한세상레이크포레아파트"
        )) {
            val s = ApartmentLabelShortener.shorten(raw)
            assertTrue("빈 이름 아님: $raw", s.isNotEmpty())
            assertTrue("최대 8자: $raw → $s (${s.length})", s.length <= ApartmentLabelShortener.DEFAULT_MAX_CHARS)
            assertFalse("말줄임 없음: $s", s.contains("…") || s.contains("..."))
        }
        // maxLen 인자도 지켜진다
        assertTrue(ApartmentLabelShortener.shorten("행복한마을푸른숲어린이공원아파트", 6).length <= 6)
    }

    // ── #3 : 아파트 POI 분류·선정 ─────────────────────────────────────────────

    @Test
    fun `V097_3 MapPoiIconPolicy 는 아파트를 건물 아이콘 + 축약 이름으로 분류한다`() {
        assertEquals(MapPoiIconPolicy.APARTMENT, MapPoiIconPolicy.category("apartment", "청라자이아파트"))
        assertEquals(MapPoiIconPolicy.APARTMENT, MapPoiIconPolicy.category("", "계양산반도유보라아파트"))
        assertEquals(MapPoiIconPolicy.APARTMENT, MapPoiIconPolicy.category("residential", "가정동우미린"))
        assertEquals("apartment_building", MapPoiIconPolicy.glyph("apartment", "청라자이아파트"))
        assertTrue(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.APARTMENT))
        assertEquals("한화포레나", MapPoiIconPolicy.shortLabel(MapPoiIconPolicy.APARTMENT, "인천청라국제도시한화포레나아파트"))
        // 기존 분류는 그대로
        assertEquals(MapPoiIconPolicy.NONE, MapPoiIconPolicy.category("", "별빛마을"))
        assertEquals(MapPoiIconPolicy.LANDMARK, MapPoiIconPolicy.category("", "인천대교"))
        assertEquals(MapPoiIconPolicy.SUBWAY, MapPoiIconPolicy.category("station", "부평역"))
    }

    @Test
    fun `V097_3 HUD 는 가장 가까운 아파트 최대 2곳만 고르고 이름을 축약한다`() {
        val meLat = 37.5313; val meLng = 126.7337
        val items = listOf(
            LandmarkItem(meLat + 0.0005, meLng, "인천 계양구청", "townhall"),
            LandmarkItem(meLat + 0.0030, meLng, "청라국제도시한화포레나아파트", "apartment"),
            LandmarkItem(meLat + 0.0012, meLng, "가정동한신휴플러스아파트", "apartment"),
            LandmarkItem(meLat + 0.0018, meLng, "계양산반도유보라아이비파크아파트", "apartment"),
            LandmarkItem(meLat + 0.0200, meLng, "너무먼아파트", "apartment")
        )
        val chips = ApartmentPoiPolicy.selectForHud(items, meLat, meLng)
        assertEquals(2, chips.size)
        assertEquals("한신휴플러스", chips[0].label)
        assertEquals("계양산반도유보라", chips[1].label)
        assertTrue("비아파트 제외", chips.none { it.item.kind == "townhall" })
        assertTrue("먼 아파트 제외", chips.none { it.label.contains("너무먼") })
        // 이름 중복 제거
        val dup = listOf(
            LandmarkItem(meLat + 0.001, meLng, "청라자이아파트", "apartment"),
            LandmarkItem(meLat + 0.0011, meLng, "청라자이", "apartment")
        )
        assertEquals(1, ApartmentPoiPolicy.selectForHud(dup, meLat, meLng).size)
        assertTrue(ApartmentPoiPolicy.selectForHud(emptyList(), meLat, meLng).isEmpty())
    }

    @Test
    fun `V097_3 폰 지도는 저줌에서 아파트를 숨기고 라벨이 겹치는 아파트는 하나만 고른다`() {
        val meLat = 37.5313; val meLng = 126.7337
        val items = listOf(
            LandmarkItem(37.5320, 126.7340, "청라자이아파트", "apartment"),
            LandmarkItem(37.5321, 126.7341, "한화포레나아파트", "apartment"), // ~15m — 같은 화면 픽셀에 겹침
            LandmarkItem(37.5340, 126.7380, "반도유보라아파트", "apartment"), // ~550m — 떨어짐
            LandmarkItem(37.5350, 126.7337, "우미린아파트", "apartment")
        )
        // 저줌(15.0 < 15.5) 숨김
        assertTrue(ApartmentPoiPolicy.selectForMap(items, 15.0, meLat, meLng).isEmpty())
        assertTrue(ApartmentPoiPolicy.selectForMap(items, 15.49, meLat, meLng).isEmpty())
        // 드라이브 줌(16.5) — 겹치는 2곳 중 1곳만, 최대 3곳
        val atDrive = ApartmentPoiPolicy.selectForMap(items, 16.5, meLat, meLng)
        assertTrue("1곳 이상", atDrive.isNotEmpty())
        assertTrue("최대 3곳: ${atDrive.size}", atDrive.size <= ApartmentPoiPolicy.MAP_MAX)
        assertTrue("겹치는 두 곳이 함께 나오지 않는다", atDrive.count { it.lat < 37.5325 } <= 1)
        // 줌이 깊어지면 간격이 벌어져 더 많이 보인다
        val atDeep = ApartmentPoiPolicy.selectForMap(items, 19.5, meLat, meLng)
        assertTrue("저줌보다 많이: ${atDeep.size} >= ${atDrive.size}", atDeep.size >= atDrive.size)
        // 월드 픽셀 — 줌 1 증가 시 2배
        val p1 = ApartmentPoiPolicy.worldPx(37.5313, 126.7337, 16.0)
        val p2 = ApartmentPoiPolicy.worldPx(37.5313, 126.7337, 17.0)
        assertEquals(2.0, (p2[0] - ApartmentPoiPolicy.worldPx(0.0, 0.0, 17.0)[0]) / (p1[0] - ApartmentPoiPolicy.worldPx(0.0, 0.0, 16.0)[0]), 1e-6)
        assertNotNull(atDrive)
    }
}
