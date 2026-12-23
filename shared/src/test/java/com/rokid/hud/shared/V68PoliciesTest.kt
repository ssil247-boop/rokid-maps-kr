package com.rokid.hud.shared

import com.rokid.hud.shared.guide.HighwayExitPolicy
import com.rokid.hud.shared.guide.HighwaySignboardPolicy
import com.rokid.hud.shared.guide.HighwaySpeedLimitPolicy
import com.rokid.hud.shared.guide.HudBrightnessPolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.RoundaboutPolicy
import com.rokid.hud.shared.guide.SchoolZoneGuardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.8 공용 정책 테스트 — 일출/일몰 밝기(일출 후 평소 · 일출 전·일몰 후 최소 4/10) ·
 * 이정표 파싱/거리/중복 · 출구 음성 단계 · 회전교차로 차선/출구 번호 · 어린이보호구역 가드 ·
 * 공식 고속도로 제한속도 CSV.
 */
class V68PoliciesTest {

    // ── C6. 일출 후 = 평소 밝기, 일출 전·일몰 후 = 최소 밝기 4/10 ─────────────
    @Test
    fun `V68_1 밝기는 일출 후 평소 그리고 일출 전 일몰 후 최소 4단계다`() {
        val sr = 7 * 60 + 35
        val ss = 17 * 60 + 25
        // 일출 후~일몰 전: 평소 밝기(1.0 = 10단계)
        assertEquals(1.0f, HudBrightnessPolicy.brightnessFor(sr + 1, sr, ss, false), 0.001f)
        assertEquals(1.0f, HudBrightnessPolicy.brightnessFor(12 * 60, sr, ss, false), 0.001f)
        assertEquals(1.0f, HudBrightnessPolicy.brightnessFor(ss - 1, sr, ss, false), 0.001f)
        // 일몰 후·일출 전: 최소 밝기 4단계(0.40)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(ss, sr, ss, false), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, false), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(sr - 1, sr, ss, false), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(3 * 60, sr, ss, false), 0.001f)
        assertEquals(4, HudBrightnessPolicy.MIN_BRIGHTNESS_LEVEL)
        assertEquals(4, HudBrightnessPolicy.brightnessLevel(HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, false)))
        assertEquals(10, HudBrightnessPolicy.brightnessLevel(HudBrightnessPolicy.brightnessFor(12 * 60, sr, ss, false)))
        // 밝은 주변광이어도 일몰 후에는 최소 밝기 유지, 어두운 주변광이면 낮에도 최소 밝기
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(23 * 60, sr, ss, false, lux = 400f), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(12 * 60, sr, ss, false, lux = 1f), 0.001f)
        // 강도 설정으로 최소 밝기 아래/위로 흔들지 않는다
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, false, strength = 1.5f), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, false, strength = 0.5f), 0.001f)
        // 실제 인천 겨울 날짜로도 일몰 후 최소 밝기
        val (ws, we) = HudBrightnessPolicy.sunriseSunsetMinutes(356, 37.52, 126.68)!!
        assertEquals(1.0f, HudBrightnessPolicy.brightnessFor(12 * 60, ws, we, false), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(we + 5, ws, we, false), 0.001f)
        assertTrue(HudBrightnessPolicy.isNightTime(we + 5, ws, we))
        assertFalse(HudBrightnessPolicy.isNightTime(12 * 60, ws, we))
    }

    // ── A-01/02/03. 고속도로 이정표 파싱 ─────────────────────────────────────
    @Test
    fun `V68_2 이정표는 접두형 중간 IC 괄호 하이패스 영문 오탐 중복을 처리한다`() {
        assertEquals("IC" to "공항입구", HighwaySignboardPolicy.parseMention("IC 공항입구"))
        assertEquals("IC" to "공항입구JC", HighwaySignboardPolicy.parseMention("직진 — IC 공항입구JC"))
        assertEquals("JC" to "공항신도시JC", HighwaySignboardPolicy.parseMention("JC 공항신도시JC 9.8km"))
        assertEquals("IC" to "북장성", HighwaySignboardPolicy.parseMention("IC(하이패스) 북장성"))
        assertEquals("IC" to "금산", HighwaySignboardPolicy.parseMention("I.C. 금산"))
        assertEquals("IC" to "금산", HighwaySignboardPolicy.parseMention("인터체인지 금산"))
        assertEquals("JC" to "서운JC", HighwaySignboardPolicy.parseMention("서운분기점"))
        assertNull(HighwaySignboardPolicy.parseMention("직진 — TRAFFIC"))
        assertNull(HighwaySignboardPolicy.parseMention("고속도로 진입"))
        // 거리: 1km 미만 10m 반올림 · 0m 금지
        assertEquals("50m", HighwaySignboardPolicy.distanceLabel(49))
        assertEquals("10m", HighwaySignboardPolicy.distanceLabel(3))
        assertEquals("950m", HighwaySignboardPolicy.distanceLabel(950))
        assertEquals("9.8km", HighwaySignboardPolicy.distanceLabel(9800))
        // 같은 지점이 종류만 다르게 두 줄 오면 하나로
        val deduped = HighwaySignboardPolicy.sanitize(listOf(
            com.rokid.hud.shared.guide.HighwayAheadItem("IC", "공항입구JC", 7000),
            com.rokid.hud.shared.guide.HighwayAheadItem("JC", "공항입구JC", 7000),
            com.rokid.hud.shared.guide.HighwayAheadItem("IC", "금산IC", 5300)
        ))
        assertEquals(2, deduped.size)
        assertEquals(listOf("IC 공항입구JC 7km", "IC 금산IC 5.3km"), HighwaySignboardPolicy.formatLines(deduped))
    }

    // ── B-01. 출구 음성 실제 거리·먼 단계 소진 ─────────────────────────────
    @Test
    fun `V68_3 출구 음성 단계는 실제 남은 거리로 말하고 먼 단계를 건너뛴다`() {
        val stages = HighwayExitPolicy.stageDistancesM(90f)
        assertEquals(listOf(2000, 1000, 500), stages)
        assertNull(HighwayExitPolicy.nextStage(stages, 2500.0, emptySet()))
        assertEquals(2000, HighwayExitPolicy.nextStage(stages, 1900.0, emptySet()))
        assertEquals(1000, HighwayExitPolicy.nextStage(stages, 950.0, emptySet()))
        assertEquals(500, HighwayExitPolicy.nextStage(stages, 480.0, setOf(2000, 1000)))
        assertNull(HighwayExitPolicy.nextStage(stages, 400.0, setOf(2000, 1000, 500)))
        // 1km 단계를 읽으면 더 먼 2km 단계는 소진 처리
        assertEquals(listOf(2000), HighwayExitPolicy.fartherStages(stages, 1000))
        assertEquals(emptyList<Int>(), HighwayExitPolicy.fartherStages(stages, 2000))
    }

    // ── C-01. 회전교차로 차선 ───────────────────────────────────────────────
    @Test
    fun `V68_4 회전교차로는 유턴 차선이 아니라 진입 차선으로 표시한다`() {
        assertEquals(LaneGuidePolicy.CODE_ROUNDABOUT, LaneGuidePolicy.turnCode("roundabout"))
        assertEquals(LaneGuidePolicy.CODE_UTURN, LaneGuidePolicy.turnCode("uturn"))
        assertTrue(LaneGuidePolicy.showsForManeuver("roundabout"))
        val cells = LaneGuidePolicy.laneCells("roundabout", emptyList())
        assertEquals(listOf("S", "S", "S", "S"), cells)
        assertFalse(cells.contains("U"))
        assertEquals("S", LaneGuidePolicy.emphasizedCell("S", "roundabout"))
        assertEquals("SR", LaneGuidePolicy.emphasizedCell("SR", "roundabout"))
    }

    // ── C-02/04. 회전교차로 출구 번호 ───────────────────────────────────────
    @Test
    fun `V68_5 회전교차로 출구 번호를 읽어 음성 문구를 만든다`() {
        assertEquals(2, RoundaboutPolicy.exitNumber("회전교차로 2번째 출구"))
        assertEquals(2, RoundaboutPolicy.exitNumber("두 번째 출구로 진출"))
        assertEquals(1, RoundaboutPolicy.exitNumber("1번 출구"))
        assertEquals(3, RoundaboutPolicy.exitNumber("세번째 출구"))
        assertNull(RoundaboutPolicy.exitNumber("회전교차로 진입"))
        assertEquals("2번째 출구", RoundaboutPolicy.exitLabel("좌회전 — 회전교차로 2번째 출구"))
        val p = RoundaboutPolicy.voicePhrase("300미터", "회전교차로 2번째 출구")
        assertTrue(p, p.contains("300미터 앞 회전교차로입니다."))
        assertTrue(p, p.contains("2번째 출구로 진출하세요."))
    }

    // ── A-08 / E-01. 어린이보호구역 대로변 30 오표시 차단 ───────────────────
    @Test
    fun `V68_6 어린이보호구역은 도로 등급과 거리로 30 적용을 가드한다`() {
        // 테헤란로 도성초 앞 93m · 주요도로(5~7) → 30 적용 안 함
        assertFalse(SchoolZoneGuardPolicy.effective(true, 93, 5))
        assertFalse(SchoolZoneGuardPolicy.effective(true, 40, 6))
        assertTrue(SchoolZoneGuardPolicy.effective(true, 20, 5))
        // 고속국도·도시고속 본선에서는 150m 안이어도 30 금지
        assertFalse(SchoolZoneGuardPolicy.effective(true, 10, 0))
        assertFalse(SchoolZoneGuardPolicy.effective(true, 10, 1))
        // 국도·지방도는 80m 안만
        assertTrue(SchoolZoneGuardPolicy.effective(true, 79, 2))
        assertFalse(SchoolZoneGuardPolicy.effective(true, 90, 2))
        // 등급을 모르면 기존처럼 반경 안 인정
        // v0.70 (속도-05): 등급 미상은 기본 false — 보호구역 표지·30 카메라 근거가 있을 때만 인정
        assertFalse(SchoolZoneGuardPolicy.effective(true, 140, -1))
        assertTrue(SchoolZoneGuardPolicy.effective(true, 140, -1, zoneEvidence = true))
        assertFalse(SchoolZoneGuardPolicy.effective(false, 10, -1))
    }

    // ── F. 공식 고속도로 구간별 제한속도 CSV ────────────────────────────────
    @Test
    fun `V68_7 공식 고속도로 CSV를 노선 방향 구간으로 해석한다`() {
        val csv = """
            노선명,시점부,종점부,구간길이,기점 방향 제한속도(kph),종점 방향 제한속도(kph)
            경부선,구서IC,천안IC,340.1,100,100
            경부선,천안IC ,양재IC,76,110,110
            세종포천선(안성~구리),남안성JCT,용인JCT 인근,31.1,120,120
            영동선,서안산IC,북수원IC,18.3,80,80
            영동선,북수원IC,오원4교,114,100,100
        """.trimIndent()
        val rows = HighwaySpeedLimitPolicy.parseCsv(csv)
        assertEquals(5, rows.size)
        // 노선 기본값(길이 가중 최빈값)
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "경부고속도로"))
        // 주변 IC 문맥으로 예외 구간(천안~양재 110) 찾기
        assertEquals(110, HighwaySpeedLimitPolicy.resolveLimit(rows, "경부고속도로", listOf("천안IC", "양재IC 앞")))
        // 120 구간(세종포천)
        assertEquals(120, HighwaySpeedLimitPolicy.resolveLimit(rows, "세종포천고속도로"))
        // 영동 80 구간(서안산~북수원)
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "영동고속도로", listOf("서안산IC")))
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "영동고속도로", listOf("오원4교")))
        // 고속도로가 아닌 이름은 찾지 않는다
        assertEquals(-1, HighwaySpeedLimitPolicy.resolveLimit(rows, "테헤란로"))
        // 출처·기준일 상수
        assertTrue(HighwaySpeedLimitPolicy.SOURCE.contains("한국도로공사"))
        assertEquals("15085958", HighwaySpeedLimitPolicy.DATASET_ID)
        assertEquals("2026-05-08", HighwaySpeedLimitPolicy.AS_OF)
    }
}
