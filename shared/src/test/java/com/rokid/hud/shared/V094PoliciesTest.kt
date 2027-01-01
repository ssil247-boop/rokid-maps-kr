package com.rokid.hud.shared

import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import com.rokid.hud.shared.guide.RightPovLabelPolicy
import com.rokid.hud.shared.guide.RightPovPolicy
import com.rokid.hud.shared.guide.TurnTimingPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.94 (versionCode 100) 펌업 4건 공용 정책 테스트.
 *  #1 `OVERPASS-POV-PERSPECTIVE-01`   — 고가도로 진입 우측 칸 POV + 이름만 탄력 글씨
 *  #2 `UNDERPASS-POV-PERSPECTIVE-01` — 지하차도 진입 우측 칸 POV + 이름만 탄력 글씨(옆길 외곽선 2줄만)
 *  #3 `HWY-ENTRY-POV-PERSPECTIVE-01` — 고속도로 진입 우측 칸 POV + 이름만 탄력 글씨(좌/우 SSOT)
 *  #4 `EXIT-THEN-TURN-CHAIN-POV-01`  — 출구 직후 연속 회전 우측 칸 통합 도식 + 2단 텍스트 + 속도 탄력 거리
 *
 * 확정 배치: **우측 칸 전용**(하단 3분할 유지 · 좌 속도/ETA + 중앙 미니 지도 고정).
 */
class V094PoliciesTest {

    // ── #1 고가도로 진입 ────────────────────────────────────────────────────

    @Test
    fun `V094_1 고가도로 진입은 우측 칸 POV 로 판정하고 이름은 실제 structureName 만 쓴다`() {
        val p = RightPovPolicy.resolve(structureKind = "overpass", structureName = "아현고가도로", distToNextStep = 300.4)
        assertNotNull(p)
        assertEquals(RightPovPolicy.KIND_OVERPASS, p!!.kind)
        assertEquals("아현고가도로", p.name)
        assertEquals(300, p.distM)
        assertEquals(0, p.side)
        assertTrue(p.showsName)
        assertTrue(p.showsDist)
        // `고가` 접미가 없는 실제 이름은 관례대로 `…고가도로` 로 붙인다
        assertEquals("아현고가도로", RightPovPolicy.overpassName("아현"))
        // 이름 데이터가 없으면 이름 글자를 지어내지 않는다(빈 문자열) — 거리만 표시
        val noName = RightPovPolicy.resolve(structureKind = "overpass", structureName = "", distToNextStep = 120.0)!!
        assertEquals(RightPovPolicy.KIND_OVERPASS, noName.kind)
        assertEquals("", noName.name)
        assertFalse(noName.showsName)
        // 고가 옆길(`overpass_side`)은 v0.95(#9)부터 고가 아래길 POV(KIND_OVERPASS_BELOW)로 그린다
        val below = RightPovPolicy.resolve(structureKind = "overpass_side")!!
        assertEquals(RightPovPolicy.KIND_OVERPASS_BELOW, below.kind)
        assertEquals(0, below.side)
        // 일반 교차로는 POV 아님
        assertNull(RightPovPolicy.resolve(maneuver = "left", distToNextStep = 80.0))
    }

    // ── #2 지하차도 진입 ────────────────────────────────────────────────────

    @Test
    fun `V094_2 지하차도 진입은 우측 칸 POV 로 판정하고 손그림 원칙 옆길 외곽선 2줄만 유지`() {
        val p = RightPovPolicy.resolve(underpass = "enter", underpassName = "계양지하차도", distToNextStep = 300.0)
        assertNotNull(p)
        assertEquals(RightPovPolicy.KIND_UNDERPASS, p!!.kind)
        assertEquals("계양지하차도", p.name)
        assertEquals(300, p.distM)
        assertEquals(0, p.side)
        // 이름이 없으면 이름을 지어내지 않는다
        assertEquals("", RightPovPolicy.underpassDisplayName(""))
        assertEquals("계양지하차도", RightPovPolicy.underpassDisplayName("계양"))
        // 지하차도 진입이 고가·고속보다 우선(같은 프레임에 겹쳐 들어와도)
        val both = RightPovPolicy.resolve(
            underpass = "enter", underpassName = "계양지하차도", structureKind = "overpass", structureName = "아현고가도로"
        )!!
        assertEquals(RightPovPolicy.KIND_UNDERPASS, both.kind)
        // 지하차도 옆길(`side`)은 v0.95(#9)부터 옆길 POV(KIND_UNDERPASS_SIDE)로 그린다 — 진입 도식 아님
        val side = RightPovPolicy.resolve(underpass = "side", underpassName = "계양지하차도")!!
        assertEquals(RightPovPolicy.KIND_UNDERPASS_SIDE, side.kind)
        assertEquals(1, side.side)
        assertEquals(RightPovPolicy.KIND_UNDERPASS_SIDE, RightPovPolicy.resolve(underpass = "side_left")!!.kind)
        assertEquals(-1, RightPovPolicy.resolve(underpass = "side_left")!!.side)
    }

    // ── #3 고속도로 진입 ────────────────────────────────────────────────────

    @Test
    fun `V094_3 고속도로 진입은 좌우 SSOT 대칭이고 이름은 실제 highwayGuide 에서만 뽑는다`() {
        val r = RightPovPolicy.resolve(
            highwayGuideKind = "enter", highwayEntry = "enter",
            highwayGuide = "경인고속도로 진입 · 일산·판교 방향", highwayGuideSide = "right", maneuver = "ramp",
            distToNextStep = 150.0
        )!!
        assertEquals(RightPovPolicy.KIND_HWY_ENTRY, r.kind)
        assertEquals("경인고속도로", r.name)
        assertEquals(1, r.side)
        assertEquals(150, r.distM)
        // 왼쪽 진입 — 같은 데이터에서 방향만 왼쪽(대칭 SSOT)
        val l = RightPovPolicy.resolve(
            highwayGuideKind = "enter", highwayGuide = "경인고속도로 진입 · 일산·판교 방향",
            highwayGuideSide = "left", distToNextStep = 150.0
        )!!
        assertEquals(-1, l.side)
        assertEquals(r.name, l.name)
        // highwayGuideSide 가 없으면 안내 방향(maneuver) 좌우, 둘 다 없으면 오른쪽
        assertEquals(-1, RightPovPolicy.resolve(highwayGuideKind = "enter", maneuver = "left")!!.side)
        assertEquals(1, RightPovPolicy.resolve(highwayGuideKind = "enter")!!.side)
        // 일반 문구(`고속도로 진입`)는 이름을 지어내지 않는다 — 도로명이 고속도로일 때만 폴백
        val generic = RightPovPolicy.resolve(highwayGuideKind = "enter", highwayGuide = "고속도로 진입 · 서울 방향", roadName = "벌말로")!!
        assertEquals("", generic.name)
        val fallback = RightPovPolicy.resolve(highwayGuideKind = "enter", highwayGuide = "고속도로 진입", roadName = "수도권제2순환고속도로")!!
        assertEquals("수도권제2순환고속도로", fallback.name)
        // `caution`(일반도로 옆 고속 램프 주의)은 POV 대상 아님
        assertNull(RightPovPolicy.resolve(highwayEntry = "caution", highwayGuideSide = "right"))
        // `고속도로 진입` 뒤 방향 문구가 붙어도 이름은 앞 토큰만
        assertEquals("중부내륙고속도로", RightPovPolicy.highwayNameFromGuide("중부내륙고속도로 진입 · 충주·문경 방향"))
    }

    // ── #4 출구 직후 연속 회전 ──────────────────────────────────────────────

    private fun exitChain(
        side: String = "right",
        next: String = "left",
        nextInst: String = "좌회전 — 부평방면",
        nextDist: Int = 120,
        dist: Double = 250.0,
        speed: Double = 80.0
    ) = RightPovPolicy.resolve(
        highwayGuideKind = "exit", highwayGuide = "부평IC 출구", highwayGuideSide = side,
        instruction = "부평IC 출구 우회전",
        nextTurnManeuver = next, nextTurnInstruction = nextInst, nextTurnDistM = nextDist,
        distToNextStep = dist, speedKmh = speed
    )

    @Test
    fun `V094_4 출구 직후 연속 회전 - 출구명·방면명·좌우 조합 SSOT`() {
        val p = exitChain()
        assertNotNull(p)
        assertEquals(RightPovPolicy.KIND_EXIT_CHAIN, p!!.kind)
        assertEquals(1, p.side)          // 출구 오른쪽
        assertEquals(-1, p.turnSide)     // 이어서 좌회전
        assertEquals("부평IC", p.exitName)
        assertEquals("부평방면", p.directionName)
        assertEquals(250, p.distM)
        assertEquals("부평IC 250m", RightPovPolicy.exitLine(p.exitName, p.distM))
        // 좌/우 출구 × 좌/우 연속 회전 4조합이 모두 같은 규칙으로 만들어지고, 데이터가 없으면 지어내지 않는다
        val rl = exitChain(side = "right", next = "left")!!
        val rr = exitChain(side = "right", next = "right")!!
        val ll = exitChain(side = "left", next = "left")!!
        val lr = exitChain(side = "left", next = "right")!!
        assertEquals(1, rl.side); assertEquals(-1, rl.turnSide)
        assertEquals(1, rr.side); assertEquals(1, rr.turnSide)
        assertEquals(-1, ll.side); assertEquals(-1, ll.turnSide)
        assertEquals(-1, lr.side); assertEquals(1, lr.turnSide)
        // highwayGuideSide 가 없으면 안내 방향(maneuver)을 쓴다
        val noSide = RightPovPolicy.resolve(
            highwayGuideKind = "exit", highwayGuide = "부평IC 출구", maneuver = "exit left",
            nextTurnManeuver = "right", nextTurnInstruction = "우회전 — 계산역", nextTurnDistM = 100,
            distToNextStep = 200.0, speedKmh = 80.0
        )!!
        assertEquals(-1, noSide.side)
        assertEquals(1, noSide.turnSide)
        assertEquals("계산역방면", noSide.directionName)
        // 안내문이 없으면 출구명·방면명은 빈 문자열(추정 금지) — 그래도 도식은 나온다
        val bare = RightPovPolicy.resolve(
            highwayGuideKind = "exit", highwayGuideSide = "right",
            nextTurnManeuver = "left", nextTurnInstruction = "", nextTurnDistM = 80,
            distToNextStep = 200.0, speedKmh = 80.0
        )!!
        assertEquals("", bare.exitName)
        assertEquals("", bare.directionName)
        assertEquals("200m", RightPovPolicy.exitLine(bare.exitName, bare.distM))
    }

    @Test
    fun `V094_4 출구 직후 연속 회전이 아닐 때는 우측 칸 POV 를 켜지 않는다`() {
        // 다음 회전이 없으면(일반 출구) → v0.94 #4 대상 아님
        assertNull(exitChain(next = "", nextInst = "", nextDist = -1))
        // 다음 회전이 너무 멀면(`곧이어` 아님 — 300m 초과) → 아님
        assertNull(exitChain(nextDist = 450))
        // 다음 회전이 유턴·직진이면 아님
        assertNull(exitChain(next = "uturn", nextInst = "유턴 — 부평"))
        assertNull(exitChain(next = "straight", nextInst = "직진"))
        // 출구 상태가 아니면 아님(IC 일반 나들목 안내만 있고 출구 아님) → highwayGuideKind 가 비면 아님
        assertNull(
            RightPovPolicy.resolve(
                nextTurnManeuver = "left", nextTurnInstruction = "좌회전 — 부평방면", nextTurnDistM = 100,
                distToNextStep = 200.0, speedKmh = 80.0
            )
        )
        // IC/JC 나들목·분기 상태에서도 다음 회전이 곧이면 대상
        assertEquals(
            RightPovPolicy.KIND_EXIT_CHAIN,
            RightPovPolicy.resolve(
                highwayGuideKind = "ic", highwayGuideSide = "right",
                nextTurnManeuver = "left", nextTurnInstruction = "좌회전 — 부평방면", nextTurnDistM = 120,
                distToNextStep = 200.0, speedKmh = 80.0
            )!!.kind
        )
    }

    @Test
    fun `V094_4 속도별 탄력 표출 거리 - 빠를수록 일찍 켜지고 TurnTimingPolicy 를 그대로 쓴다`() {
        val low = RightPovPolicy.exitChainRangeM(30.0)
        val mid = RightPovPolicy.exitChainRangeM(60.0)
        val high = RightPovPolicy.exitChainRangeM(100.0)
        val faster = RightPovPolicy.exitChainRangeM(120.0)
        assertTrue("저속 $low", low >= TurnTimingPolicy.GENERAL_AT_TURN_M)
        assertTrue("빠를수록 커진다: $low < $mid < $high < $faster", low < mid && mid < high && high < faster)
        // 기존 TurnTimingPolicy.advanceRangeM(고속 기본 150m, 속도 × 13초, 상한 1km) 그대로
        assertEquals(TurnTimingPolicy.advanceRangeM(TurnTimingPolicy.HIGHWAY_AT_TURN_M, 100.0), high, 0.0001)
        assertEquals(150.0, low, 0.0001)              // 30km/h → 108m < 150m 기본
        assertEquals(361.0, high, 1.0)                // 100km/h → 27.8m/s × 13s = 361m
        // 게이트: 같은 300m 라도 저속(30km/h)이면 아직 안 켜지고, 100km/h 면 켜진다
        assertFalse(RightPovPolicy.exitChainVisible(300.0, 30.0))
        assertTrue(RightPovPolicy.exitChainVisible(300.0, 100.0))
        assertFalse(RightPovPolicy.exitChainVisible(450.0, 100.0))
        assertTrue(RightPovPolicy.exitChainVisible(450.0, 130.0)) // 469m 까지 커버
        // 거리 모름(-1·NaN)이면 켜지 않는다
        assertFalse(RightPovPolicy.exitChainVisible(-1.0, 100.0))
        assertFalse(RightPovPolicy.exitChainVisible(Double.NaN, 100.0))
        // resolve 도 같은 게이트를 쓴다: 300m 에서 30km/h 는 null, 100km/h 는 POV
        assertNull(exitChain(dist = 300.0, speed = 30.0))
        assertNotNull(exitChain(dist = 300.0, speed = 100.0))
    }

    // ── 자동 전환·복귀 (v0.93 → v0.94 소유 이동) ───────────────────────────

    @Test
    fun `V094 자동 전환과 복귀 - 우측 칸 POV 가 전체 원근 3차선 모드보다 우선한다`() {
        // 고가·지하·고속 진입은 이제 전체 원근 3차선(PerspectiveLanePolicy)을 켜지 않는다
        assertFalse(PerspectiveLanePolicy.autoTrigger(structureKind = "overpass"))
        assertFalse(PerspectiveLanePolicy.autoTrigger(underpass = "enter"))
        assertFalse(PerspectiveLanePolicy.autoTrigger(highwayGuideKind = "enter"))
        assertFalse(PerspectiveLanePolicy.autoTrigger(highwayEntry = "enter"))
        // 대신 우측 칸 POV 가 켜진다
        assertNotNull(RightPovPolicy.resolve(structureKind = "overpass", structureName = "아현고가도로"))
        assertNotNull(RightPovPolicy.resolve(underpass = "enter", underpassName = "계양지하차도"))
        assertNotNull(RightPovPolicy.resolve(highwayGuideKind = "enter", highwayGuide = "경인고속도로 진입"))
        // 구간을 통과해 폰이 상태를 지우면 자동 복귀(null → 하단 3분할 일반 안내)
        assertNull(RightPovPolicy.resolve())
        assertNull(RightPovPolicy.resolve(highwayGuideKind = "", highwayEntry = "", underpass = "", structureKind = ""))
        // 일반 헷갈리는 다차로 분기의 기존 원근 3차선 모드·설정 토글은 그대로 살아 있다
        assertTrue(PerspectiveLanePolicy.autoTrigger(
            lanePublic = true, laneTurns = "L,L,S,S", maneuver = "left", distToNextStep = 100.0,
            speedKmh = 50.0, nextTurnCaution = true
        ))
        assertTrue(PerspectiveLanePolicy.modeActive(true, true))
        assertFalse(PerspectiveLanePolicy.modeActive(false, true))
        // 일반 출구(OUT, 다음 회전 없음)는 v0.93 원근 3차선 모드가 그대로 맡는다
        assertTrue(PerspectiveLanePolicy.autoTrigger(highwayGuideKind = "exit"))
        assertNull(RightPovPolicy.resolve(highwayGuideKind = "exit", highwayGuideSide = "right", distToNextStep = 300.0, speedKmh = 100.0))
    }

    // ── 탄력 글씨 크기·줄바꿈 헬퍼 ──────────────────────────────────────────

    @Test
    fun `V094 탄력 글씨 - 짧은(2~4자)·보통(5~8자)·긴(10자 이상) 이름 모두 상자 안 가장 큰 크기`() {
        // 480×640 우측 칸 이름 상자(실측): 폭 147.6 · 높이 44
        val boxW = 147.6f
        val boxH = 44f
        val short = RightPovLabelPolicy.fit("서해안", boxW, boxH)       // 3자
        val short4 = RightPovLabelPolicy.fit("내부순환", boxW, boxH)    // 4자
        val mid = RightPovLabelPolicy.fit("계양지하차도", boxW, boxH)    // 6자
        val mid8 = RightPovLabelPolicy.fit("서울제물포터널", boxW, boxH)  // 7자
        val long = RightPovLabelPolicy.fit("서울외곽순환고속도로", boxW, boxH) // 11자
        val longer = RightPovLabelPolicy.fit("수도권제1순환고속도로", boxW, boxH) // 12자
        // 짧은 이름이 가장 크고, 길수록 작아진다(탄력)
        assertTrue("짧은 ${short.size} > 보통 ${mid.size}", short.size > mid.size)
        assertTrue("보통 ${mid.size} ≥ 8자 ${mid8.size}", mid.size >= mid8.size)
        assertTrue("보통 ${mid.size} > 긴 ${long.size}", mid.size > long.size)
        assertTrue("3자 ${short.size} ≥ 4자 ${short4.size}", short.size >= short4.size)
        assertTrue("4자 ${short4.size} > 보통 ${mid.size}", short4.size > mid.size)
        // 짧은 이름은 크게(30px 이상), 긴 이름도 읽을 수 있는 크기(15px 이상)
        assertTrue("짧은 이름 ${short.size}px", short.size >= 30f)
        assertTrue("긴 이름 ${long.size}px", long.size >= 15f)
        // 긴 이름은 1~2줄로 나뉘어 더 크게 보인다
        assertEquals(1, short.lines.size)
        assertEquals(1, mid.lines.size)
        assertTrue("긴 이름은 2줄", long.lines.size == 2)
        assertTrue("12자도 2줄", longer.lines.size == 2)
        assertEquals("서울외곽순환고속도로", long.lines.joinToString(""))
        // 모든 경우 상자 밖으로 넘치지 않는다(넘침·잘림 0px)
        for (f in listOf(short, short4, mid, mid8, long, longer)) {
            assertTrue("폭 ${f.maxLineWidth} ≤ $boxW", f.maxLineWidth <= boxW + 0.01f)
            assertTrue("높이 ${f.blockHeight} ≤ $boxH", f.blockHeight <= boxH + 0.01f)
            assertTrue(f.fits(boxW, boxH))
        }
        // 가로형(480×380) 이름 상자(폭 147.6 · 높이 38.8)에서도 넘침 0
        for (n in listOf("서해안", "계양지하차도", "경인고속도로", "서울외곽순환고속도로")) {
            val f = RightPovLabelPolicy.fit(n, 147.6f, 38.8f)
            assertTrue("$n 가로형 폭", f.maxLineWidth <= 147.6f + 0.01f)
            assertTrue("$n 가로형 높이", f.blockHeight <= 38.8f + 0.01f)
        }
        // 공백이 있는 이름은 공백에서 나눈다
        assertEquals(listOf("수도권", "제1순환"), RightPovLabelPolicy.splitTwoLines("수도권 제1순환"))
        // 아주 긴 이름도 상자 안으로 잘라 넘침 0
        val huge = RightPovLabelPolicy.fit("대한민국제일번째아주아주긴고속도로이름", 40f, 20f)
        assertTrue(huge.fits(40f, 20f))
        // 빈 이름은 아무것도 그리지 않는다
        assertTrue(RightPovLabelPolicy.fit("", boxW, boxH).lines.isEmpty())
    }

    @Test
    fun `V094 탄력 글씨 - 글자폭 계수와 실측 보정(shrinkToWidth)`() {
        assertEquals(1.0f, RightPovLabelPolicy.charEm('가'))
        assertEquals(0.58f, RightPovLabelPolicy.charEm('A'))
        assertEquals(0.32f, RightPovLabelPolicy.charEm(' '))
        assertEquals(3.0f, RightPovLabelPolicy.widthEm("고가도"), 0.001f)
        // 실측 폭이 상자보다 넓으면 비율만큼 줄인다(넘침 0)
        assertEquals(10f, RightPovLabelPolicy.shrinkToWidth("x", 200f, 20f, 100f), 0.001f)
        assertEquals(20f, RightPovLabelPolicy.shrinkToWidth("x", 80f, 20f, 100f), 0.001f)
        // 거리 글자
        assertEquals("300m", RightPovPolicy.distanceLabel(300))
        assertEquals("1.2km", RightPovPolicy.distanceLabel(1200))
        assertEquals("", RightPovPolicy.distanceLabel(-1))
        assertEquals("부평IC 300m", RightPovPolicy.exitLine("부평IC", 300))
        assertEquals("300m", RightPovPolicy.exitLine("", 300))
    }
}
