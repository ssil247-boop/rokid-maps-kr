package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ApartmentPoiPolicy
import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.guide.NearbyBuildingItem
import com.rokid.hud.shared.guide.NearbyBuildingPolicy
import com.rokid.hud.shared.guide.PlaceOutlineCodec
import com.rokid.hud.shared.protocol.LandmarkItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.98 (versionCode 104) 공용 정책 테스트.
 *  - #1/A2 `v0.98-APARTMENT-QUERY-RELATION-AND-DEDICATED-CAP-01`: 동 번호 제외·목적지 우선 가점
 *  - #4 `v0.98-CONFUSING-ROAD-MID-HUD-EXPAND-01`: 헷갈리는 구간 중앙 확장 판정·상단 48% 순검정 경계
 *  - #5 A3 `v0.98-NEARBY-BUILDING-HEIGHT-OUTLINE-01`: 높이 파싱·5층↑ 선별·level 3 faint 인코딩
 */
class V098PoliciesTest {

    // ── #1 / A2: 아파트 동 번호 제외 필터 ──────────────────────────────────────

    @Test
    fun `동 번호만 있는 이름은 아파트 이름으로 인정하지 않는다`() {
        // 삼산동 실측: building=apartments 172동 중 156동이 712·713·101·가 같은 동 번호
        for (n in listOf("712", "713", "101", "가", "나", "101동", "712 동", "A101동", "303호", " ")) {
            assertTrue("동 번호 '$n'", ApartmentPoiPolicy.isNumericDongName(n))
        }
        for (n in listOf("삼산타운7단지 주공아파트", "가정동한신휴플러스", "계양산반도유보라", "신성미소지움 3단지아파트")) {
            assertFalse("단지명 '$n'", ApartmentPoiPolicy.isNumericDongName(n))
        }
        assertFalse(ApartmentPoiPolicy.isApartment("apartment", "712"))
        assertTrue(ApartmentPoiPolicy.isApartment("apartment", "삼산타운7단지 주공아파트"))
    }

    @Test
    fun `목적지 주변 아파트를 우선 가점해 도착지 단지가 먼저 보인다`() {
        val curLat = 37.5075; val curLng = 126.7380          // 삼산동 출발
        val destLat = 37.5313; val destLng = 126.7337         // 가정동 도착
        val nearCurrent = LandmarkItem(curLat + 0.0005, curLng + 0.0002, "현재주변아파트", "apartment")
        val nearDest = LandmarkItem(destLat + 0.0004, destLng + 0.0002, "도착지주변아파트", "apartment")
        val numeric = LandmarkItem(destLat + 0.0001, destLng + 0.0001, "101", "apartment")
        val chosen = ApartmentPoiPolicy.selectForMap(
            listOf(nearCurrent, numeric, nearDest), zoom = 16.0, lat = curLat, lng = curLng,
            destLat = destLat, destLng = destLng
        )
        assertEquals(2, chosen.size)
        assertEquals("도착지주변아파트", chosen[0].name)
        // 도착지 좌표가 없으면 기존처럼 현재 위치 가까운 순
        val plain = ApartmentPoiPolicy.selectForMap(listOf(nearCurrent, nearDest), 16.0, curLat, curLng)
        assertEquals("현재주변아파트", plain[0].name)
        // HUD 선택도 목적지 가점·동 번호 제외를 따른다
        val hud = ApartmentPoiPolicy.selectForHud(
            listOf(nearCurrent, numeric, nearDest), curLat, curLng, destLat = destLat, destLng = destLng
        )
        assertEquals("도착지주변", hud[0].label)
    }

    // ── #4: 헷갈리는 구간 중앙 확장 정책 ─────────────────────────────────────

    @Test
    fun `터널 진입은 속도 탄력 거리 안에서만 중앙 확장을 켠다`() {
        val e = ConfusingRoadExpandPolicy.resolve(
            structureKind = "tunnel", structureName = "정릉터널", instruction = "정릉터널 진입",
            distToNextStep = 300.0, speedKmh = 42.0
        )
        assertNotNull(e)
        assertEquals(ConfusingRoadExpandPolicy.KIND_TUNNEL, e!!.kind)
        assertEquals("정릉터널", e.name)
        assertEquals(300, e.distM)
        // 이름이 없으면 이름은 비우고 거리만 실제 값
        val noName = ConfusingRoadExpandPolicy.resolve(structureKind = "tunnel", structureName = "", distToNextStep = 120.0, speedKmh = 40.0)!!
        assertFalse(noName.showsName)
        // 거리가 탄력 범위 밖이면 확장하지 않는다(과속으로 TTC 초과)
        assertNull(ConfusingRoadExpandPolicy.resolve(structureKind = "tunnel", structureName = "정릉터널", distToNextStep = 950.0, speedKmh = 40.0))
        // 거리 미상이면 추정하지 않는다
        assertNull(ConfusingRoadExpandPolicy.resolve(structureKind = "tunnel", structureName = "정릉터널", distToNextStep = -1.0, speedKmh = 40.0))
    }

    @Test
    fun `IC JC 분기와 출구 직후 연속 회전은 방향 SSOT 와 함께 확장한다`() {
        val fork = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "북여주IC 출구 · 가남 방향", highwayGuideSide = "right",
            instruction = "북여주IC 출구 우회전", distToNextStep = 480.0, speedKmh = 42.0
        )
        assertNotNull(fork)
        assertEquals(ConfusingRoadExpandPolicy.KIND_IC_FORK, fork!!.kind)
        assertEquals("북여주IC", fork.exitName)
        assertEquals(1, fork.side)
        assertEquals(480, fork.distM)

        // 출구 직후 곧 좌회전(07 순서: 우측 출구 → 곧 좌회전) → exit_chain
        val chain = ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
            instruction = "부평IC 출구 우회전", maneuver = "right",
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnInstruction = "좌회전 — 계산국민체육센터",
            distToNextStep = 280.0, speedKmh = 80.0
        )
        assertNotNull(chain)
        assertEquals(ConfusingRoadExpandPolicy.KIND_EXIT_CHAIN, chain!!.kind)
        assertEquals("부평IC", chain.exitName)
        assertEquals(1, chain.side)
        assertEquals(-1, chain.turnSide)

        // 이미 지난 출구면 확장하지 않는다(통과 즉시 복귀)
        assertNull(
            ConfusingRoadExpandPolicy.resolve(
                highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = "right",
                instruction = "부평IC 출구 우회전", nextTurnManeuver = "left", nextTurnDistM = 120,
                distToNextStep = 60.0, speedKmh = 30.0, exitStepPassed = true
            )
        )
    }

    @Test
    fun `지하차도 옆길과 고가 아래길은 좌우 방향을 지켜 확장한다`() {
        val side = ConfusingRoadExpandPolicy.resolve(
            underpass = "side", underpassName = "계양지하차도", distToNextStep = 180.0, speedKmh = 38.0
        )!!
        assertEquals(ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE, side.kind)
        assertEquals(1, side.side)
        assertEquals("계양지하차도", side.name)
        val left = ConfusingRoadExpandPolicy.resolve(
            underpass = "side_left", underpassName = "계양지하차도", distToNextStep = 180.0, speedKmh = 38.0
        )!!
        assertEquals(-1, left.side)
        val below = ConfusingRoadExpandPolicy.resolve(
            structureKind = "overpass_side", structureName = "계양고가교", distToNextStep = 200.0, speedKmh = 40.0
        )!!
        assertEquals(ConfusingRoadExpandPolicy.KIND_OVERPASS_BELOW, below.kind)
        assertEquals("계양고가교", below.name)
    }

    @Test
    fun `중앙 확장은 상단 48% 순검정을 침범하지 않고 가로형에서는 켜지지 않는다`() {
        // 480×640 세로형: 띠 위 426.7 → 확장 자리 320~426.7, 상단 0~48%(307) 순검정 유지
        assertTrue(ConfusingRoadExpandPolicy.canExpand(480f, 640f, 640f * 2f / 3f))
        val mid = ConfusingRoadExpandPolicy.midRect(480f, 640f, 640f * 2f / 3f)
        assertTrue(mid[1] >= 640f * ConfusingRoadExpandPolicy.PURE_BLACK_TOP_FRACTION)
        assertTrue(mid[1] >= 640f * ConfusingRoadExpandPolicy.TOP_FRACTION)
        assertTrue(mid[3] <= 640f * 2f / 3f + 0.01f)
        assertTrue(mid[3] > mid[1])
        // 480×380 가로형: 띠가 50%에서 시작해 확장 공간 없음
        assertFalse(ConfusingRoadExpandPolicy.canExpand(480f, 380f, 380f * 0.50f))
    }

    // ── #5 A3: 주변 대형 건물 높이·외곽선 ─────────────────────────────────────

    @Test
    fun `건물 높이와 층수를 파싱해 5층 이상만 대형 건물로 고른다`() {
        assertEquals(45.0, NearbyBuildingPolicy.heightMeters("45", null), 0.001)
        assertEquals(45.0, NearbyBuildingPolicy.heightMeters("45 m", null), 0.001)
        assertEquals(45.0, NearbyBuildingPolicy.heightMeters("", "15"), 0.001)
        assertEquals(15.0, NearbyBuildingPolicy.heightMeters(null, "5"), 0.001)
        assertEquals(0.0, NearbyBuildingPolicy.heightMeters("", ""), 0.001)
        assertTrue(NearbyBuildingPolicy.isLarge("45", null))
        assertTrue(NearbyBuildingPolicy.isLarge("", "5"))
        assertFalse(NearbyBuildingPolicy.isLarge("", "4"))
        assertFalse(NearbyBuildingPolicy.isLarge("12 m", null))
    }

    @Test
    fun `주변 대형 건물은 160m 안 가까운 순 상위 8동 폰과 3동 안경 외곽선으로 나눈다`() {
        val lat = 37.5313; val lng = 126.7337
        fun item(name: String, dLat: Double, h: Double, lv: Int = 0): NearbyBuildingItem {
            val p = listOf(
                doubleArrayOf(lat + dLat, lng), doubleArrayOf(lat + dLat + 0.0001, lng),
                doubleArrayOf(lat + dLat + 0.0001, lng + 0.0001), doubleArrayOf(lat + dLat, lng + 0.0001)
            )
            return NearbyBuildingItem(name, lat + dLat + 0.00005, lng + 0.00005, h, lv, p)
        }
        val items = (1..10).map { item("건물$it", 0.00008 * it, 40.0 + it) } + item("너무멀다", 0.01, 80.0) + item("낮은건물", 0.00002, 12.0, 4)
        val phone = NearbyBuildingPolicy.select(items, lat, lng, NearbyBuildingPolicy.PHONE_MAX)
        assertEquals(8, phone.size)
        assertEquals("건물1", phone[0].name)
        val hud = NearbyBuildingPolicy.select(items, lat, lng, NearbyBuildingPolicy.HUD_MAX)
        assertEquals(3, hud.size)
        val enc = NearbyBuildingPolicy.encodeOutline(hud)
        assertTrue("level 3 faint: $enc", enc.startsWith("3:"))
        val decoded = PlaceOutlineCodec.decodeLayered(enc)
        assertEquals(3, decoded.size)
        assertTrue(decoded.all { it.first == 3 && it.second.size >= 3 })
    }
}
