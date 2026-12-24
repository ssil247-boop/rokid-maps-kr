package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.9 **안경 HUD — 구간단속 남은 거리 · 톨게이트 요금 · 도로표지판 주의 · 주차장/건물 내 상태** 정책 테스트.
 */
class HudV39Test {

    private fun banner(input: HudRenderPolicy.WarningInput) = HudRenderPolicy.warningBanner(input)

    @Test
    fun `구간단속 남은 거리는 구간단속 소수점 km 남음 형식으로 한 줄 경고에 뜬다`() {
        val w = banner(HudRenderPolicy.WarningInput(sectionRemainingM = 1234))
        assertNotNull(w)
        assertEquals("! 구간단속 1.2km 남음", w!!.text)
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_SECTION, w.priority)
        assertFalse(w.blinking)
        // 1km 미만은 m 단위
        assertEquals("! 구간단속 450m 남음", banner(HudRenderPolicy.WarningInput(sectionRemainingM = 450))!!.text)
        // 평균 속도도 함께
        assertTrue(banner(HudRenderPolicy.WarningInput(sectionRemainingM = 1200, sectionAvgKmh = 82f))!!.text.contains("평균 82km/h"))
    }

    @Test
    fun `주차장 - 건물 내 상태는 가장 높은 우선순위로 조용히 표시된다`() {
        val w = banner(
            HudRenderPolicy.WarningInput(
                overSpeed = true, speedKmh = 88, speedLimitKmh = 60,
                cameraDistM = 200, cameraLimitKmh = 60,
                sectionRemainingM = 800,
                indoorParking = true
            )
        )
        assertNotNull(w)
        assertEquals(HudRenderPolicy.INDOOR_PARKING_TEXT, w!!.text)
        assertEquals("주차장/건물 내 — 도로 진입 시 안내 시작", w.text)
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_INDOOR_PARKING, w.priority)
        assertFalse(w.blinking)
        // 가드가 꺼지면 원래 경고가 다시 보인다
        val off = banner(HudRenderPolicy.WarningInput(overSpeed = true, speedKmh = 88, speedLimitKmh = 60, indoorParking = false))
        assertTrue(off!!.text.startsWith("! 과속 !"))
    }

    @Test
    fun `전방 톨게이트는 이름과 차종별 예상 통행료를 보여 준다`() {
        val w = banner(HudRenderPolicy.WarningInput(tollName = "인천톨게이트", tollFareWon = 2100, tollDistM = 420))
        assertNotNull(w)
        assertEquals("! 인천톨게이트 420m · 약 2,100원", w!!.text)
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_TOLLGATE, w.priority)
        // 요금을 모르면 이름과 거리만
        assertEquals(
            "! 인천톨게이트 420m",
            banner(HudRenderPolicy.WarningInput(tollName = "인천톨게이트", tollFareWon = -1, tollDistM = 420))!!.text
        )
        // 500m 밖이면 뜨지 않는다
        assertNull(banner(HudRenderPolicy.WarningInput(tollName = "인천톨게이트", tollFareWon = 2100, tollDistM = 700)))
    }

    @Test
    fun `전방 도로표지판 주의구간은 한 줄로 표시되고 우선순위가 지켜진다`() {
        val w = banner(HudRenderPolicy.WarningInput(roadSignText = "보행자 주의구간", roadSignDistM = 180))
        assertNotNull(w)
        assertEquals("! 보행자 주의구간 180m", w!!.text)
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_ROAD_SIGN, w.priority)
        assertNull(banner(HudRenderPolicy.WarningInput(roadSignText = "보행자 주의구간", roadSignDistM = 300)))

        // 우선순위: 과속 > 보호구역 > 구간단속 > 카메라 > 톨게이트 > 도로표지판 > 고속도로 진입 주의
        assertTrue(HudRenderPolicy.WARNING_PRIORITY_INDOOR_PARKING < HudRenderPolicy.WARNING_PRIORITY_OVERSPEED)
        assertTrue(HudRenderPolicy.WARNING_PRIORITY_OVERSPEED < HudRenderPolicy.WARNING_PRIORITY_SECTION)
        assertTrue(HudRenderPolicy.WARNING_PRIORITY_SECTION < HudRenderPolicy.WARNING_PRIORITY_CAMERA)
        assertTrue(HudRenderPolicy.WARNING_PRIORITY_CAMERA < HudRenderPolicy.WARNING_PRIORITY_TOLLGATE)
        assertTrue(HudRenderPolicy.WARNING_PRIORITY_TOLLGATE < HudRenderPolicy.WARNING_PRIORITY_ROAD_SIGN)
        assertTrue(HudRenderPolicy.WARNING_PRIORITY_ROAD_SIGN < HudRenderPolicy.WARNING_PRIORITY_HIGHWAY_CAUTION)
        // 카메라가 있으면 톨게이트보다 카메라
        val camFirst = banner(
            HudRenderPolicy.WarningInput(
                cameraDistM = 300, cameraLimitKmh = 80,
                tollName = "인천톨게이트", tollFareWon = 2100, tollDistM = 420
            )
        )
        assertTrue(camFirst!!.text.contains("과속카메라"))
    }

    @Test
    fun `HudState 는 v3_9 새 필드의 기본값을 갖는다`() {
        val s = HudState()
        assertEquals("", s.tollName)
        assertEquals(-1, s.tollFareWon)
        assertEquals(-1, s.tollDistM)
        assertEquals("", s.roadSignKind)
        assertEquals("", s.roadSignText)
        assertEquals(-1, s.roadSignDistM)
        assertFalse(s.indoorParking)
        assertEquals("", s.destName)
        assertEquals(-1, s.remainingDestDistM)
        val with = s.copy(tollName = "인천톨게이트", tollFareWon = 2100, tollDistM = 420, indoorParking = true)
        assertEquals("인천톨게이트", with.tollName)
        assertTrue(with.indoorParking)
    }

    @Test
    fun `도보 3분할 중앙 줄은 목적지까지 남은 거리를 보여 준다 - 시뮬레이션과 동일`() {
        assertEquals("수산물회센타까지 120m", HudRenderPolicy.tripleWalkingDestinationLabel("수산물회센타", 120))
        assertEquals("수산물회센타까지 80m", HudRenderPolicy.tripleWalkingDestinationLabel("수산물회센타", 80))
        assertEquals("인천역까지 1.2km", HudRenderPolicy.tripleWalkingDestinationLabel("인천역", 1200))
        assertEquals("", HudRenderPolicy.tripleWalkingDestinationLabel("", 120))
        assertEquals("", HudRenderPolicy.tripleWalkingDestinationLabel("수산물회센타", -1))
    }

    @Test
    fun `도보 회전 50m 안에서는 거리 대신 방향 이름을 크게 보여 준다`() {
        assertEquals(50.0, HudRenderPolicy.TRIPLE_WALK_TURN_NEAR_M, 1e-9)
        assertEquals("우회전", HudRenderPolicy.tripleWalkingTurnLabel("right", 30.0))
        assertEquals("좌회전", HudRenderPolicy.tripleWalkingTurnLabel("left", 50.0))
        assertEquals("유턴", HudRenderPolicy.tripleWalkingTurnLabel("uturn", 12.0))
        // 거리가 멀면 방향 이름 대신 거리(80m)를 보여 준다
        assertEquals("", HudRenderPolicy.tripleWalkingTurnLabel("right", 80.0))
        assertEquals("", HudRenderPolicy.tripleWalkingTurnLabel("straight", 20.0))
        assertEquals("", HudRenderPolicy.tripleWalkingTurnLabel("arrive", 10.0))
        assertEquals("", HudRenderPolicy.tripleWalkingTurnLabel("right", -1.0))
    }

    @Test
    fun `도보 중앙 AR 화살표는 도보 - 스위치 ON - 실내 아님일 때만 보인다`() {
        assertTrue(HudRenderPolicy.walkArVisible(walking = true, switchOn = true, indoorParking = false, active = true))
        // 스위치 OFF → 미표시
        assertFalse(HudRenderPolicy.walkArVisible(walking = true, switchOn = false, indoorParking = false, active = true))
        // 비도보(차량·대중교통·대기) → 미표시
        assertFalse(HudRenderPolicy.walkArVisible(walking = false, switchOn = true, indoorParking = false, active = true))
        // 주차장·건물 내 차단 중 → 미표시
        assertFalse(HudRenderPolicy.walkArVisible(walking = true, switchOn = true, indoorParking = true, active = true))
        // 서비스가 활성으로 보내지 않으면(도보 안내 아님) 미표시
        assertFalse(HudRenderPolicy.walkArVisible(walking = true, switchOn = true, indoorParking = false, active = false))
        // 도착 화면 → 미표시
        assertFalse(HudRenderPolicy.walkArVisible(walking = true, switchOn = true, indoorParking = false, active = true, arrived = true))
    }

    @Test
    fun `AR 화살표는 v4_1 낮아진 y 275에서 405 이고 하단 3분할과 겹치지 않는다`() {
        val w = 480f
        val h = 640f
        val r = HudRenderPolicy.walkArRect(w, h)
        assertEquals(275f, r[1], 0.01f)
        assertEquals(405f, r[3], 0.01f)
        assertEquals(w / 2f, (r[0] + r[2]) / 2f, 0.01f)
        assertTrue(HudRenderPolicy.walkArClearOfTriple(w, h))
        // 하단 3분할 띠 시작(640의 2/3 ≈ 426.7)보다 위에 있어야 한다
        assertTrue(r[3] < HudRenderPolicy.tripleBandTop(h))
        // 가로 화면에서도 겹치지 않는다
        assertTrue(HudRenderPolicy.walkArClearOfTriple(640f, 480f))
        assertTrue(HudRenderPolicy.walkArRect(640f, 480f)[3] < HudRenderPolicy.tripleBandTop(480f))
        // 화면 밖으로 나가지 않는다
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val rr = HudRenderPolicy.walkArRect(sw, sh)
            assertTrue(rr[0] >= 0f && rr[2] <= sw && rr[1] >= 0f && rr[3] <= sh)
        }
    }

    @Test
    fun `AR 화살표 회전 - 정면 15도 안 강조, 좌우 ±60도로 제한`() {
        assertEquals(15f, HudRenderPolicy.WALK_AR_STRAIGHT_DEG, 1e-6f)
        assertEquals(60f, HudRenderPolicy.WALK_AR_MAX_YAW_DEG, 1e-6f)
        assertTrue(HudRenderPolicy.walkArStraight(0f))
        assertTrue(HudRenderPolicy.walkArStraight(14f))
        assertTrue(HudRenderPolicy.walkArStraight(-15f))
        assertFalse(HudRenderPolicy.walkArStraight(15.1f))
        assertFalse(HudRenderPolicy.walkArStraight(-16f))
        assertFalse(HudRenderPolicy.walkArStraight(Float.NaN))
        assertEquals(0f, HudRenderPolicy.walkArYawDeg(0f), 1e-6f)
        assertEquals(-22f, HudRenderPolicy.walkArYawDeg(-22f), 1e-6f)
        assertEquals(40f, HudRenderPolicy.walkArYawDeg(40f), 1e-6f)
        assertEquals(60f, HudRenderPolicy.walkArYawDeg(120f), 1e-6f)
        assertEquals(-60f, HudRenderPolicy.walkArYawDeg(-120f), 1e-6f)
        assertEquals(0f, HudRenderPolicy.walkArYawDeg(Float.NaN), 1e-6f)
    }

    @Test
    fun `안경 1회 터치 음성 제보일 때만 제보 대기 문구를 띄운다`() {
        assertEquals("🎤 음성 제보 대기 중...", HudRenderPolicy.VOICE_FIELD_REPORT_TITLE)
        assertEquals(
            "🎤 음성 제보 대기 중...",
            HudRenderPolicy.voiceListeningTitle("🎤 음성 제보 대기 중...", "")
        )
        assertEquals("목적지를 말씀하세요", HudRenderPolicy.voiceListeningTitle("", ""))
        assertEquals("목적지를 말씀하세요", HudRenderPolicy.voiceListeningTitle("목적지를 말씀하세요", "수산물회센타"))
        assertEquals(TouchMenuState.ACTION_VOICE_REPORT, "voice_report_trigger")
    }

    @Test
    fun `긴 주차장 안내 문구도 3분할 중앙 배지 폭 안에 들어온다`() {
        val w = 480f
        val h = 640f
        val rect = HudRenderPolicy.tripleBadgeRect(w, h)
        val rowW = rect[2] - rect[0]
        // v0.73: 가운데 32% 폭 — HUD 는 배지 글자를 줄 폭에 맞춰 잘라 그린다(truncateText).
        // 잘린 문구가 배지 줄 안에 들어가고 첫 배지 상자가 줄을 넘지 않는지 확인한다.
        val maxChars = ((rowW - 2 * HudRenderPolicy.TRIPLE_BADGE_PAD_X) / HudRenderPolicy.TRIPLE_BADGE_TEXT_SIZE).toInt()
        assertTrue("배지 줄에 10자 이상은 들어가야 한다: $maxChars", maxChars >= 10)
        val fitted = HudRenderPolicy.INDOOR_PARKING_TEXT.take(maxChars)
        val rects = HudRenderPolicy.tripleBadgeRects(w, h, listOf(fitted))
        assertEquals(1, rects.size)
        assertTrue(rects[0][2] <= rect[2] + 0.01f)
        // 3분할 배치 겹침 검사는 경고 배지가 있어도 0건 그대로다
        assertTrue(HudRenderPolicy.tripleHasNoOverlap(w, h, 4))
    }
}
