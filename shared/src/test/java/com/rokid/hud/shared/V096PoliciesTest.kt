package com.rokid.hud.shared

import com.rokid.hud.shared.guide.NewTownDirectionPolicy
import com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy
import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.guide.SignBoardPolicy
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.96 (versionCode 102) 공용 정책 테스트.
 *  - #1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`: 교차로 진출 방위 역방향 랜드마크 탈락 · `○○사거리` 방면명 분리
 *  - #2 `v0.96-TURN-LANE-CURVED-SHORT-RIBBON-01`: lanePublic 교차로 좌/우/유턴 compact 활성 · 유턴(U) 스펙
 *  - #4 `v0.96-DIRECTION-LANDMARK-OR-NEWTOWN-FIRST-01`: 랜드마크·신도시 우선, 도로명 최후 폴백
 */
class V096PoliciesTest {

    // ── #1 : 교차로 반대 방향 안내 방지 ─────────────────────────────────────

    @Test
    fun `V096_1 계양구청 사거리에서 계양구청 반대 방향 회전이면 계양구청 방면을 쓰지 않는다`() {
        // 계양구청 사거리(37.5373, 126.7376) 부근 · 계양구청은 교차로 동쪽(방위 ≈ 90°)
        val jLat = 37.5373; val jLng = 126.7376
        val lmLat = 37.5373; val lmLng = 126.7388
        val lmBearing = OutgoingDirectionGuardPolicy.bearingDeg(jLat, jLng, lmLat, lmLng)
        assertEquals(90.0, lmBearing, 0.5)
        // 서쪽으로 진출(방위 270°) → |Δ| = 180° 역방향 → 랜드마크 후보에서 무조건 탈락
        val west = TurnDirectionLabelPolicy.screenLabel(
            "좌회전 — 계양구청 사거리", "계양대로", "계양구청", null, jLat, jLng,
            outgoingBearingDeg = 270.0, landmarkBearingDeg = lmBearing
        )
        assertFalse("역방향 랜드마크가 남으면 안 된다: $west", west.contains("계양구청"))
        assertEquals("계양대로 방향", west)
        // 교차로 위치명(계양구청 사거리)도 방면 1순위에서 빠진다 — 지명이 없으면 도로명이 먼저
        val labelNoLandmark = TurnDirectionLabelPolicy.label("좌회전 — 계양구청 사거리", "계양대로")
        assertEquals("계양대로", labelNoLandmark)
        // 동쪽으로 진출(방위 90°) → 같은 방향이면 검증된 랜드마크가 1순위
        val east = TurnDirectionLabelPolicy.screenLabel(
            "좌회전 — 계양구청 사거리", "계양대로", "계양구청", null, jLat, jLng,
            outgoingBearingDeg = 90.0, landmarkBearingDeg = lmBearing
        )
        assertEquals("계양구청 방향", east)
    }

    @Test
    fun `V096_1 진출 방위 역방향 가드 - 전국 대표 교차로 6쌍(반대·동일 방향)`() {
        // name, 교차로 lat, lng, 시설 lat, lng, 같은 방향 진출 방위, 반대 방향 진출 방위
        data class Pair(
            val name: String, val jLat: Double, val jLng: Double,
            val tLat: Double, val tLng: Double, val same: Double, val opposite: Double
        )
        val cases = listOf(
            Pair("계양구청", 37.5373, 126.7376, 37.5373, 126.7389, 90.0, 270.0),          // 동쪽 시설
            Pair("부평역", 37.4895, 126.7244, 37.4880, 126.7244, 180.0, 0.0),              // 남쪽 시설
            Pair("인천시청", 37.4561, 126.7056, 37.4561, 126.7040, 270.0, 90.0),           // 서쪽 시설
            Pair("청라호수공원", 37.5350, 126.6460, 37.5360, 126.6460, 0.0, 180.0),         // 북쪽 시설
            Pair("송도센트럴파크", 37.3920, 126.6390, 37.3920, 126.6405, 90.0, 270.0),     // 동쪽 시설
            Pair("판교역", 37.3947, 127.1112, 37.3932, 127.1112, 180.0, 0.0),              // 남쪽 시설
            Pair("동탄역", 37.2005, 127.0950, 37.2005, 127.0964, 90.0, 270.0)              // 동쪽 시설
        )
        assertTrue("6쌍 이상", cases.size >= 6)
        for (c in cases) {
            val tb = OutgoingDirectionGuardPolicy.bearingDeg(c.jLat, c.jLng, c.tLat, c.tLng)
            // 같은 방향(|Δ| ≤ 90°) → 허용
            assertTrue("${c.name} 같은 방향 허용", OutgoingDirectionGuardPolicy.allowed(c.same, tb))
            assertTrue("${c.name} 같은 방향 좌표 판정", OutgoingDirectionGuardPolicy.allowedTarget(c.same, c.jLat, c.jLng, c.tLat, c.tLng))
            // 반대 방향(|Δ| > 90°) → 무조건 탈락
            assertFalse("${c.name} 반대 방향 탈락", OutgoingDirectionGuardPolicy.allowed(c.opposite, tb))
            assertFalse("${c.name} 반대 방향 좌표 판정", OutgoingDirectionGuardPolicy.allowedTarget(c.opposite, c.jLat, c.jLng, c.tLat, c.tLng))
            // 라벨에도 랜드마크가 나타나지 않는다
            val lbl = TurnDirectionLabelPolicy.chooseDirectionName(
                "좌회전 — ${c.name} 사거리", c.name, "대로", null, c.jLat, c.jLng,
                outgoingBearingDeg = c.opposite, landmarkBearingDeg = tb
            )
            assertFalse("${c.name} 반대 라벨: $lbl", lbl.contains(c.name))
        }
        // 경계: 정확히 90°(측면)는 허용, 90.1°는 탈락
        assertTrue(OutgoingDirectionGuardPolicy.allowed(0.0, 90.0))
        assertTrue(OutgoingDirectionGuardPolicy.allowed(0.0, 270.0))
        assertFalse(OutgoingDirectionGuardPolicy.allowed(0.0, 90.1))
        assertFalse(OutgoingDirectionGuardPolicy.allowed(0.0, 269.9))
        // 방위를 모르면(좌표 없음) 탈락시키지 않는다
        assertTrue(OutgoingDirectionGuardPolicy.allowed(Double.NaN, 90.0))
        assertTrue(OutgoingDirectionGuardPolicy.allowed(90.0, Double.NaN))
        assertEquals(Double.NaN, OutgoingDirectionGuardPolicy.bearingDeg(37.5, 126.7, 37.5, 126.7), 0.0)
        // 스텝 좌표열에서 진출 방위 — 같은 좌표는 건너뛰고 다음 지점을 쓴다
        val pts = listOf(
            37.5370 to 126.7360,
            37.5373 to 126.7376,
            37.5373 to 126.7376,
            37.5373 to 126.7388
        )
        assertEquals(90.0, OutgoingDirectionGuardPolicy.outgoingBearing(pts, 1), 0.5)
        assertEquals(Double.NaN, OutgoingDirectionGuardPolicy.outgoingBearing(pts, 3), 0.0)
    }

    @Test
    fun `V096_1 교차로 위치명은 방면 후보에서 빠지고 다른 방면이 없을 때만 최후 폴백이다`() {
        assertTrue(TurnDirectionLabelPolicy.isJunctionName("계양구청 사거리"))
        assertTrue(TurnDirectionLabelPolicy.isJunctionName("가정역 삼거리"))
        assertTrue(TurnDirectionLabelPolicy.isJunctionName("만수교차로"))
        assertFalse(TurnDirectionLabelPolicy.isJunctionName("계양구청"))
        // 안내문 교차로명만 있으면 도로명이 먼저
        assertEquals("봉오대로", TurnDirectionLabelPolicy.label("좌회전 — 계양구청 사거리", "봉오대로"))
        // 도로명·랜드마크·방면이 전혀 없을 때만 교차로 이름
        assertEquals("계양구청 사거리 방면", TurnDirectionLabelPolicy.label("좌회전 — 계양구청 사거리", ""))
        // `…에서` 도 교차로명이면 방면이 아니다
        assertEquals("계양대로", TurnDirectionLabelPolicy.label("계양구청 사거리에서 우회전", "계양대로"))
    }

    // ── #4 : 랜드마크·신도시 우선 · 도로명 최후 폴백 ─────────────────────────

    @Test
    fun `V096_4 봉오대로보다 랜드마크와 신도시를 먼저 안내한다`() {
        // ① 검증된 랜드마크가 있으면 도로명보다 우선
        assertEquals("계양구청 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "좌회전 — 봉오대로", "계양구청", "봉오대로", "인천 서구 가정동", 37.5373, 126.7376,
            outgoingBearingDeg = 90.0, landmarkBearingDeg = 90.0
        ))
        // ② API 방면 속 신도시 지명 — 도로명보다 우선, 원문 그대로
        assertEquals("청라국제도시 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "좌회전 — 청라국제도시 방면", null, "봉오대로", null
        ))
        // ② OSM destination:lanes 의 신도시 지명(실제 응답 값)
        assertEquals("청라 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "직진 — 봉오대로", null, "봉오대로", null, extraNames = "청라|검단|계양"
        ))
        // ② 신도시가 소분류 보조 이름에 있어도 찾는다
        assertEquals("루원시티 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "우회전 — 루원시티 방면", null, "가정로", null
        ))
        // ③ 신도시가 아닌 API 지명도 도로명보다 우선
        assertEquals("계양 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "우회전 — 계양 방면", null, "봉오대로", null
        ))
        // ④ 목적지 지명은 도로명보다 우선
        assertEquals("청라국제도시 방면", TurnDirectionLabelPolicy.chooseDirectionName(
            "직선 구간 2.6km", null, "봉오대로", "청라국제도시"
        ))
        // ⑤ 랜드마크·신도시·목적지가 모두 없을 때만 도로명 폴백
        assertEquals("봉오대로", TurnDirectionLabelPolicy.chooseDirectionName("직진", null, "봉오대로", null))
        assertEquals("봉오대로", TurnDirectionLabelPolicy.chooseDirectionName("직선 구간 2.6km — 봉오대로", null, "가정로", null))
        // ⑥ 아무것도 없으면 지어내지 않는다(추정 지명 0건)
        assertEquals("", TurnDirectionLabelPolicy.chooseDirectionName("좌회전", null, null, null))
        // 신도시 사전은 판별용 — 응답에 없으면 절대 만들지 않는다
        assertEquals("", TurnDirectionLabelPolicy.chooseDirectionName("좌회전", null, "", ""))
        assertTrue(NewTownDirectionPolicy.isNewTown("청라국제도시"))
        assertTrue(NewTownDirectionPolicy.isNewTown("청라"))
        assertTrue(NewTownDirectionPolicy.isNewTown("루원시티"))
        assertFalse(NewTownDirectionPolicy.isNewTown("봉오대로"))
        assertFalse(NewTownDirectionPolicy.isNewTown("계양구청"))
    }

    @Test
    fun `V096_1 V096_4 반대 방향 랜드마크 차단과 신도시 우선이 충돌하지 않는다`() {
        // 계양구청(역방향, 탈락) + API 방면에 청라(신도시) → 청라 방면
        val lbl = TurnDirectionLabelPolicy.chooseDirectionName(
            "좌회전 — 청라 방면", "계양구청", "봉오대로", "계양구청", 37.5373, 126.7376,
            outgoingBearingDeg = 270.0, landmarkBearingDeg = 90.0
        )
        assertEquals("청라 방면", lbl)
        // 역방향 랜드마크뿐이고 다른 방면이 없으면 도로명 → 교차로명 순으로 내려간다
        val lbl2 = TurnDirectionLabelPolicy.chooseDirectionName(
            "좌회전 — 계양구청 사거리", "계양구청", null, null, 37.5373, 126.7376,
            outgoingBearingDeg = 270.0, landmarkBearingDeg = 90.0
        )
        assertEquals("계양구청 사거리 방면", lbl2)
        // 문형 표지판도 같은 SSOT — 역방향 랜드마크 제목이 나오지 않는다
        val board = SignBoardPolicy.build(
            maneuver = "left", instruction = "좌회전 — 계양구청 사거리", landmark = "계양구청",
            roadName = "계양대로", distM = 80.0, speedKmh = 40.0,
            lat = 37.5373, lng = 126.7376, outgoingBearingDeg = 270.0, landmarkBearingDeg = 90.0
        )
        assertNotNull(board)
        assertEquals("계양대로", board!!.title)
        assertFalse(board.mine!!.title.contains("계양구청"))
        // 같은 방향이면 랜드마크 제목
        val board2 = SignBoardPolicy.build(
            maneuver = "left", instruction = "좌회전 — 계양구청 사거리", landmark = "계양구청",
            roadName = "계양대로", distM = 80.0, speedKmh = 40.0,
            lat = 37.5373, lng = 126.7376, outgoingBearingDeg = 90.0, landmarkBearingDeg = 90.0
        )
        assertEquals("계양구청", board2!!.title)
        // OSM destination:lanes 의 신도시 지명이 표지 제목으로 (내 차로 방향 칸만)
        val board3 = SignBoardPolicy.build(
            maneuver = "left", instruction = "좌회전 — 봉오대로", roadName = "봉오대로",
            turnLanesRaw = "left|through|right", destinationLanesRaw = "청라국제도시|검단|계양",
            distM = 90.0, speedKmh = 50.0
        )
        assertEquals("청라국제도시", board3!!.title)
        // 다른 차로(destination) 지명이 내 방향 제목을 덮지 않는다
        val board4 = SignBoardPolicy.build(
            maneuver = "right", instruction = "우회전 — 봉오대로", roadName = "봉오대로",
            turnLanesRaw = "left|through|right", destinationLanesRaw = "청라국제도시|검단|계양",
            distM = 90.0, speedKmh = 50.0
        )
        assertEquals("계양", board4!!.title)
    }

    // ── #2 : 교차로 좌/우/유턴 짧은 차선 + 교차로 도식 + 곡선 화살표 ──────────

    @Test
    fun `V096_2 lanePublic 교차로의 단일 좌 우 유턴 차로에서도 compact 회전 차선 모드가 켜진다`() {
        // OSM turn:lanes 가 있는 일반 교차로 — 예전에는 nextTurnCaution && 권장≥2 가 아니면 꺼져 있었다
        assertTrue("L|S|S 좌회전 임박", PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "L,S,S", maneuver = "left", distToNextStep = 90.0, speedKmh = 50.0
        ))
        assertTrue("S|S|R 우회전 임박", PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "S,S,R", maneuver = "right", distToNextStep = 70.0, speedKmh = 40.0
        ))
        assertTrue("U|S|S 유턴 임박", PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "U,S,S", maneuver = "uturn", distToNextStep = 60.0, speedKmh = 30.0
        ))
        // 먼 거리·직진은 켜지지 않는다
        assertFalse(PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "L,S,S", maneuver = "left", distToNextStep = 900.0, speedKmh = 50.0
        ))
        assertFalse(PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "S,S,S", maneuver = "straight", distToNextStep = 80.0, speedKmh = 50.0
        ))
        // 설정(항상 3분할)이 OFF면 절대 켜지지 않는다
        assertFalse(PerspectiveLanePolicy.modeActive(false, true))
        assertTrue(PerspectiveLanePolicy.modeActive(true, true))
    }

    @Test
    fun `V096_2 좌 우 유턴 스펙은 같은 SSOT 로 compact 와 카드 방향이 일치한다`() {
        val left = PerspectiveLanePolicy.buildLaneSpec(true, "L,S,S", "left")
        assertTrue(left.compact)
        assertEquals(0, left.ribbonIndex)
        assertEquals("L", left.arrowCode)
        assertEquals("left", left.cardManeuver)
        assertEquals(listOf("L", "S", "S"), left.laneArrows)

        val right = PerspectiveLanePolicy.buildLaneSpec(true, "S,S,R", "right")
        assertTrue(right.compact)
        assertEquals(2, right.ribbonIndex)
        assertEquals("R", right.arrowCode)
        assertEquals("right", right.cardManeuver)
        assertEquals(listOf("S", "S", "R"), right.laneArrows)

        val uturn = PerspectiveLanePolicy.buildLaneSpec(true, "U,S,S", "uturn")
        assertTrue("유턴도 compact", uturn.compact)
        assertEquals("유턴 차로는 왼쪽 1차로", 0, uturn.ribbonIndex)
        assertEquals("U", uturn.arrowCode)
        assertEquals("uturn", uturn.cardManeuver)
        assertEquals(listOf("U", "S", "S"), uturn.laneArrows)

        // 자료가 없어도 유턴은 왼쪽 1차로 강조
        val uturnNoData = PerspectiveLanePolicy.buildLaneSpec(false, null, "uturn")
        assertEquals(0, uturnNoData.ribbonIndex)
        assertEquals("U", uturnNoData.arrowCode)
        assertTrue(uturnNoData.compact)
        // 직진은 압축 모드가 아니다
        assertFalse(PerspectiveLanePolicy.buildLaneSpec(true, "S,S,S", "straight").compact)
    }
}
