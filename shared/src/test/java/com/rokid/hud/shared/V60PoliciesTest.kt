package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.HeadingUpPolicy
import com.rokid.hud.shared.guide.HudAdaptivePolicy
import com.rokid.hud.shared.guide.TrafficInfoPolicy
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v6.0 공용 정책 회귀 테스트(1~7차 시뮬레이션 핵심 버그 재발 방지). */
class V60PoliciesTest {

    // ── P0-4: stateManeuver 탄력 거리 게이트 ────────────────────────────────
    @Test
    fun `P0_4 표시 방향은 탄력 거리 밖에서 straight 로 숨는다`() {
        // 50km/h 기본 전환 거리 = 4.5초 × 13.9m/s ≈ 62.5m
        assertEquals("straight", ElasticDisplayPolicy.gatedManeuverForDisplay("left", 4600.0, 50.0))
        assertEquals("left", ElasticDisplayPolicy.gatedManeuverForDisplay("left", 50.0, 50.0))
        // 도착·직진·출발은 그대로
        assertEquals("arrive", ElasticDisplayPolicy.gatedManeuverForDisplay("arrive", 4600.0, 50.0))
        assertEquals("straight", ElasticDisplayPolicy.gatedManeuverForDisplay("straight", 4600.0, 50.0))
        // 거리를 모르면 기존 표현 유지
        assertEquals("right", ElasticDisplayPolicy.gatedManeuverForDisplay("right", -1.0, 50.0))
        // 속도가 높을수록 더 일찍 표시(100km/h → 125m)
        // v6.2: 100km/h 전환 범위 194.4m + 0.5초 예측 13.9m = 208.3m
        assertEquals("right", ElasticDisplayPolicy.gatedManeuverForDisplay("right", 110.0, 100.0))
        assertEquals("right", ElasticDisplayPolicy.gatedManeuverForDisplay("right", 200.0, 100.0))
        assertEquals("straight", ElasticDisplayPolicy.gatedManeuverForDisplay("right", 230.0, 100.0))
    }

    // ── P4-05/P4-10: 교통 혼잡도 정규화·범위 절단 ────────────────────────────
    @Test
    fun `P4_5 정의 밖 혼잡도는 정체로 승격하지 않는다`() {
        assertEquals(0, TrafficInfoPolicy.normalizeLevel(5))
        assertEquals(0, TrafficInfoPolicy.normalizeLevel(-3))
        assertEquals(4, TrafficInfoPolicy.normalizeLevel(4))
        assertEquals("정보없음", TrafficInfoPolicy.label(5))
    }

    @Test
    fun `P4_10 decodeRanges 는 거대 범위를 잘라 폭주하지 않는다`() {
        val t0 = System.nanoTime()
        val levels = TrafficInfoPolicy.decodeRanges("0-2147483647:4", 5)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertArrayEquals(intArrayOf(4, 4, 4, 4, 4), levels)
        assertTrue("거대 범위 처리 ${ms}ms", ms < 200)
        // 9 같은 정의 밖 레벨은 정보없음
        assertArrayEquals(intArrayOf(0, 0, 0, 0), TrafficInfoPolicy.decodeRanges("0-3:9", 4))
    }

    // ── P3-06/G5-04: dt 기반 방위 평활 ───────────────────────────────────────
    @Test
    fun `P3_6 방위 평활은 1Hz 그리기에서도 빠르게 수렴한다`() {
        var deg = 0.0
        // 1Hz(1000ms) 그리기 2회 → 90° 목표에 거의 도달
        deg = HeadingUpPolicy.smoothBearingDegDt(deg, 90.0, 1000L)
        deg = HeadingUpPolicy.smoothBearingDegDt(deg, 90.0, 1000L)
        assertTrue("1Hz 2틱 뒤 $deg", kotlin.math.abs(90.0 - deg) < 1.0)
        // 60fps(16ms)는 부드럽게 조금씩
        val step = HeadingUpPolicy.smoothBearingDegDt(0.0, 90.0, 16L)
        assertTrue("16ms 한 틱 $step", step > 0.0 && step < 20.0)
        // 0/360 경계 짧은 쪽
        assertTrue(HeadingUpPolicy.smoothBearingDegDt(350.0, 10.0, 16L) > 350.0)
    }

    // ── 2단계: 적응형 프레임·밝기·TTS 게이트 ────────────────────────────────
    @Test
    fun `적응형 AR 프레임은 변화가 없으면 15fps 로 내린다`() {
        assertEquals(HudAdaptivePolicy.FRAME_MS_ACTIVE, HudAdaptivePolicy.arFrameDelayMs(100L, true))
        assertEquals(HudAdaptivePolicy.FRAME_MS_IDLE_AR, HudAdaptivePolicy.arFrameDelayMs(5_000L, true))
        assertEquals(HudAdaptivePolicy.FRAME_MS_HIDDEN, HudAdaptivePolicy.arFrameDelayMs(100L, false))
    }

    @Test
    fun `밝기 프로필은 터널과 야간에 낮아진다`() {
        assertEquals(HudAdaptivePolicy.BRIGHTNESS_DAY, HudAdaptivePolicy.brightnessFor(14, false), 1e-6f)
        assertEquals(HudAdaptivePolicy.BRIGHTNESS_NIGHT, HudAdaptivePolicy.brightnessFor(23, false), 1e-6f)
        assertEquals(HudAdaptivePolicy.BRIGHTNESS_TUNNEL, HudAdaptivePolicy.brightnessFor(14, true), 1e-6f)
        assertTrue(HudAdaptivePolicy.brightnessFor(20, false) < HudAdaptivePolicy.BRIGHTNESS_DAY)
    }

    @Test
    fun `TTS 게이트는 같은 문장 중복과 최소 간격을 막는다`() {
        val g = HudAdaptivePolicy.TtsGate()
        assertTrue(g.allow("좌회전입니다.", 10_000L))
        assertFalse("1.5초 미만 간격", g.allow("우회전입니다.", 10_500L))
        assertTrue(g.allow("우회전입니다.", 12_000L))
        assertFalse("20초 내 같은 문장", g.allow("우회전입니다.", 20_000L))
        assertTrue("우선순위는 간격 무시", g.allow("긴급", 20_100L, priority = true))
    }

    // ── P5-04: NaN/Inf 상태가 인코딩을 깨지 않는다 ──────────────────────────
    @Test
    fun `P5_4 상태 메시지의 NaN Infinity 는 유한값으로 바뀌어 인코딩된다`() {
        val msg = StateMessage(
            latitude = Double.NaN,
            longitude = 127.0,
            bearing = Float.POSITIVE_INFINITY,
            speed = Float.NaN,
            accuracy = 5f,
            distToNextStep = Double.NaN,
            walkArRelativeBearing = Float.NEGATIVE_INFINITY,
            driveArRelativeBearing = Float.NaN
        )
        val encoded = ProtocolCodec.encodeState(msg)
        assertTrue(encoded.isNotBlank())
        val decoded = ProtocolCodec.decode(encoded)
        assertTrue(decoded is com.rokid.hud.shared.protocol.ParsedMessage.State)
        val st = (decoded as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertTrue(st.latitude.isFinite())
        assertTrue(st.bearing.isFinite())
        assertTrue(st.speed.isFinite())
    }
}
