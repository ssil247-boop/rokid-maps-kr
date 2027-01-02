package com.rokid.hud.shared

import com.rokid.hud.shared.guide.BoldRoundedArrowPolicy
import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.guide.MidExpandVisualPolicy
import com.rokid.hud.shared.guide.SunkenUnderpassPolicy
import com.rokid.hud.shared.guide.UnderpassSideArrowPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.01 (versionCode 107) 정책 테스트 — #1·#2·#3·#4·#5·#6 공용 SSOT.
 */
class V101PoliciesTest {

    // ── #6 굵은 단색 라운드 방향 화살표 ──────────────────────────────────────

    @Test
    fun `V101_6 굵은 라운드 화살표 6방향이 상자 안에 들어오고 화살촉 방향이 맞다`() {
        assertEquals(6, BoldRoundedArrowPolicy.ALL.size)
        for (d in BoldRoundedArrowPolicy.ALL) {
            assertTrue("$d 상자 안", BoldRoundedArrowPolicy.fitsBox(d))
            assertTrue("$d 화살촉 방향", BoldRoundedArrowPolicy.headingOk(d))
        }
        // 굵은 단색 — 몸통 굵기가 상자 대비 15% 이상, 화살촉은 몸통보다 넓다(큼직한 삼각 촉)
        assertTrue(BoldRoundedArrowPolicy.STROKE_FRACTION >= 0.15f)
        assertTrue(BoldRoundedArrowPolicy.HEAD_HALF_WIDTH_FRACTION * 2f > BoldRoundedArrowPolicy.STROKE_FRACTION)
        // 쉐브론 촉(밑변 중앙이 살짝 파임)
        assertTrue(BoldRoundedArrowPolicy.HEAD_NOTCH_FRACTION > 0f)
    }

    @Test
    fun `V101_6 우회전은 둥근 코너로 꺾이고 좌회전은 정확히 좌우 대칭이다`() {
        val r = BoldRoundedArrowPolicy.geometry(BoldRoundedArrowPolicy.RIGHT)
        val l = BoldRoundedArrowPolicy.geometry(BoldRoundedArrowPolicy.LEFT)
        // 우회전: 아래에서 위로 올라가 둥근 코너(Q)로 꺾어 오른쪽으로 → 팁은 오른쪽 위
        assertTrue("우회전 코너 Q", r.segs.any { it is BoldRoundedArrowPolicy.Seg.Q })
        assertTrue("우회전 팁 오른쪽", r.tipX > 0.3f)
        assertTrue("우회전 팁 위쪽", r.tipY < 0f)
        assertEquals("좌우 대칭 팁 x", -r.tipX, l.tipX, 0.0001f)
        assertEquals("좌우 대칭 시작 x", -r.startX, l.startX, 0.0001f)
        // 직진은 곧게 위
        val s = BoldRoundedArrowPolicy.geometry(BoldRoundedArrowPolicy.STRAIGHT)
        assertEquals(0f, s.tipX, 0.0001f)
        assertTrue(s.tipY < -0.4f)
        // 유턴은 반대쪽으로 내려오는 촉(아래 방향)
        assertTrue(BoldRoundedArrowPolicy.headingOk(BoldRoundedArrowPolicy.UTURN))
        // maneuver 키 → 방향
        assertEquals(BoldRoundedArrowPolicy.RIGHT, BoldRoundedArrowPolicy.directionFor("right"))
        assertEquals(BoldRoundedArrowPolicy.LEFT, BoldRoundedArrowPolicy.directionFor("sharp_left"))
        assertEquals(BoldRoundedArrowPolicy.SLIGHT_RIGHT, BoldRoundedArrowPolicy.directionFor("keep_right"))
        assertEquals(BoldRoundedArrowPolicy.UTURN, BoldRoundedArrowPolicy.directionFor("uturn"))
        assertEquals(BoldRoundedArrowPolicy.STRAIGHT, BoldRoundedArrowPolicy.directionFor("ramp"))
    }

    // ── #2 썬큰 지하차도 기하 ────────────────────────────────────────────────

    @Test
    fun `V101_2 썬큰 지하차도는 상자 안이고 옆길 화살표는 옹벽 바깥 바닥에서 출발한다`() {
        assertTrue(SunkenUnderpassPolicy.fitsBox())
        assertTrue("옆길 화살표가 옹벽·상판 바깥", SunkenUnderpassPolicy.sideArrowOutsideWalls())
        // 사선 옹벽 — 위에서 아래로 갈수록 안쪽으로 좁아진다
        val topW = SunkenUnderpassPolicy.rightWallX(SunkenUnderpassPolicy.DECK_BOTTOM)
        val botW = SunkenUnderpassPolicy.rightWallX(SunkenUnderpassPolicy.GROUND_Y)
        assertTrue("사선 옹벽 안쪽으로 좁아짐(top=$topW bot=$botW)", botW < topW)
        // 좌우 옹벽은 중심 대칭
        val y = (SunkenUnderpassPolicy.DECK_BOTTOM + SunkenUnderpassPolicy.GROUND_Y) / 2f
        assertEquals(2f * SunkenUnderpassPolicy.CX, SunkenUnderpassPolicy.leftWallX(y) + SunkenUnderpassPolicy.rightWallX(y), 0.001f)
        // 원형 × 는 옹벽 안쪽·상판 아래에 있다
        assertTrue(SunkenUnderpassPolicy.X_CY > SunkenUnderpassPolicy.DECK_BOTTOM)
        assertTrue(SunkenUnderpassPolicy.X_CX + SunkenUnderpassPolicy.X_R < SunkenUnderpassPolicy.rightWallX(SunkenUnderpassPolicy.X_CY))
        // 깊이 리브 2겹
        assertEquals(2, SunkenUnderpassPolicy.DEPTH_BANDS.size)
        assertTrue(SunkenUnderpassPolicy.sidesSymmetric())
        assertFalse(UnderpassSideArrowPolicy.ARCH_FORWARD_ARROW_ALLOWED)
    }

    // ── #4/#5 중앙 확장 배지·요약 카드 ──────────────────────────────────────

    @Test
    fun `V101_4 IC 분기 배지는 거리 숫자를 강조한 부평IC 480m 계양 형식이다`() {
        val parts = MidExpandVisualPolicy.icForkSign("부평IC", 480, "계양", 1)
        assertEquals(listOf("name", "dist", "area", "arrow"), parts.map { it.kind })
        assertEquals("450m", MidExpandVisualPolicy.distanceLabelForTest(450))
        assertEquals("부평IC 480m · 계양", MidExpandVisualPolicy.icForkLabel("부평IC", 480, "계양", 1).dropLast(2).trim())
        assertTrue(MidExpandVisualPolicy.icForkLabel("부평IC", 480, "계양", 1).endsWith("↗"))
        assertTrue(MidExpandVisualPolicy.icForkLabel("부평IC", 480, "계양", -1).endsWith("↖"))
        assertTrue("거리 강조 배율", MidExpandVisualPolicy.DIST_TEXT_SCALE >= 1.25f)
        // 실데이터 없으면 지어내지 않는다
        assertTrue(MidExpandVisualPolicy.icForkSign("", -1, "", 1).isEmpty())
        // 좌측 출구(미러) 도 같은 형식
        assertEquals("부평IC 480m · 계양 ↖", MidExpandVisualPolicy.icForkLabel("부평IC", 480, "계양", -1))

        val fork = ConfusingRoadExpandPolicy.Expand(
            ConfusingRoadExpandPolicy.KIND_IC_FORK, 1, 0, "", "부평IC", "", 480
        )
        val lines = MidExpandVisualPolicy.summaryLines(fork, "계양")
        assertEquals(listOf("OUT · 부평IC", "계양 방향 진출"), lines)
        // 방면명을 모르면 지어내지 않는다
        assertEquals(listOf("OUT · 부평IC", "출구 방향 진출"), MidExpandVisualPolicy.summaryLines(fork, ""))
    }

    @Test
    fun `V101_5 출구 연속 회전 1 2 순서 배지와 요약은 겹침 0px 이다`() {
        assertEquals("① 우측 출구", MidExpandVisualPolicy.firstBadge(1))
        assertEquals("① 좌측 출구", MidExpandVisualPolicy.firstBadge(-1))
        assertEquals("② 좌회전", MidExpandVisualPolicy.secondBadge(-1))
        assertEquals("② 우회전", MidExpandVisualPolicy.secondBadge(1))
        assertEquals("", MidExpandVisualPolicy.secondBadge(0))

        val chain = ConfusingRoadExpandPolicy.Expand(
            ConfusingRoadExpandPolicy.KIND_EXIT_CHAIN, 1, -1, "", "부평IC", "계산국민체육센터", 280
        )
        assertEquals(listOf("① 우측 출구", "② 좌회전"), MidExpandVisualPolicy.summaryLines(chain))

        val w = 480f; val top = 320f; val bottom = 426.67f
        val rects = MidExpandVisualPolicy.badgeRects(w, top, bottom, 1, "① 우측 출구", "② 좌회전")
        assertEquals(2, rects.size)
        fun intersect(a: FloatArray, b: FloatArray) = a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]
        assertFalse("배지 ①·② 겹침 0", intersect(rects[0], rects[1]))
        for (r in rects) {
            assertTrue("레이어 안", r[0] >= 0f && r[2] <= w && r[1] > top + ConfusingRoadExpandPolicy.LABEL_BOTTOM_OFFSET && r[3] <= bottom)
        }
        // 출구가 왼쪽이면 배지는 왼쪽 정렬(도식과 같은 쪽)
        val leftRects = MidExpandVisualPolicy.badgeRects(w, top, bottom, -1, "① 좌측 출구", "② 좌회전")
        assertTrue(leftRects[0][0] <= 6f)
        assertTrue(rects[0][2] >= w - 6f)
        // 배지 글자 폭이 레이어 폭 안에 들어온다
        assertTrue(MidExpandVisualPolicy.badgeWidthPx("① 우측 출구") < w * 0.25f)
    }

    @Test
    fun `V101_2 지하차도 옆길 요약과 기존 중앙 확장 판정 회귀 없음`() {
        val side = ConfusingRoadExpandPolicy.Expand(
            ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE, 1, 0, "계양지하차도", "", "", 180
        )
        assertEquals(listOf("↗ 우측 옆길 유지", "계양지하차도"), MidExpandVisualPolicy.summaryLines(side))
        val sideLeft = side.copy(side = -1)
        assertEquals("↖ 좌측 옆길 유지", MidExpandVisualPolicy.summaryLines(sideLeft)[0])
        // 기존 확장 판정 회귀 0
        val ex = ConfusingRoadExpandPolicy.resolve(
            underpass = "side", underpassName = "계양지하차도", instruction = "우측 옆길 — 계양지하차도",
            distToNextStep = 180.0, speedKmh = 37.8
        )
        assertEquals(ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE, ex!!.kind)
        assertEquals(1, ex.side)
        val exLeft = ConfusingRoadExpandPolicy.resolve(
            underpass = "side_left", underpassName = "계양지하차도", instruction = "좌측 옆길 — 계양지하차도",
            distToNextStep = 180.0, speedKmh = 37.8
        )
        assertEquals(-1, exLeft!!.side)
    }
}

/** 테스트 보조 — shared 정책의 거리 라벨 그대로. */
private fun MidExpandVisualPolicy.distanceLabelForTest(m: Int): String = ConfusingRoadExpandPolicy.distanceLabel(m)
