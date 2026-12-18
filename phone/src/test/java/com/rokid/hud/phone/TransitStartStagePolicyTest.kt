package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.7 **대중교통 길안내 시작 단계 자동 판단** 테스트.
 *
 * 사용자 지시(2026-12-18): *"대중교동시 무조건 도보먼저 아냐. 버스정류장 등 거리,치값,gps등 확인판단"*
 *
 * 검증:
 *  - 위치를 모르면 도보 안내로 시작
 *  - 정류장/역까지 45m(정확도 보정 포함) 안이면 즉시 도착·승차 대기로 시작
 *  - 도보 초과 속도(≥3.3 m/s)로 노선 방향 이동 중이면 즉시 승차 중으로 시작
 *  - 그 밖(정류장까지 실제로 걸어가야 함)은 기존 도보 안내로 시작
 */
class TransitStartStagePolicyTest {

    private fun sample(
        distance: Double = 100.0,
        speed: Double = 1.4,
        accuracy: Float = 0f,
        progress: Double = 0.0,
        hasFix: Boolean = true
    ) = TransitStartSample(
        hasFix = hasFix,
        distanceToBoardStopM = distance,
        speedMps = speed,
        accuracyM = accuracy,
        routeProgressM = progress
    )

    @Test
    fun `GPS 위치를 모르면 기존 도보 안내로 시작한다`() {
        assertEquals(TransitStartStage.WALK, TransitStartStagePolicy.decide(sample(hasFix = false, speed = 15.0)))
    }

    @Test
    fun `승차 정류장 반경 45m 안이면 도보 없이 승차 대기로 시작한다`() {
        assertEquals(TransitStartStage.AT_STOP_WAIT, TransitStartStagePolicy.decide(sample(distance = 40.0)))
        // 경계값 그대로(45m)도 포함
        assertEquals(TransitStartStage.AT_STOP_WAIT, TransitStartStagePolicy.decide(sample(distance = 45.0)))
        assertEquals(TransitStartStage.WALK, TransitStartStagePolicy.decide(sample(distance = 46.0)))
    }

    @Test
    fun `GPS 정확도가 나쁘면 정확도만큼 반경을 넓힌다`() {
        // 정확도 ±20m → 반경 45+20 = 65m
        assertEquals(TransitStartStage.AT_STOP_WAIT, TransitStartStagePolicy.decide(sample(distance = 60.0, accuracy = 20f)))
        assertEquals(TransitStartStage.WALK, TransitStartStagePolicy.decide(sample(distance = 70.0, accuracy = 20f)))
        // 보정은 최대 30m 까지 — 정확도 100m 여도 반경은 75m
        assertEquals(75.0, TransitStartStagePolicy.effectiveRadiusM(100f), 0.001)
        assertEquals(TransitStartStage.WALK, TransitStartStagePolicy.decide(sample(distance = 76.0, accuracy = 100f)))
        // 정확도를 모르면(0) 기본 45m
        assertEquals(45.0, TransitStartStagePolicy.effectiveRadiusM(0f), 0.001)
    }

    @Test
    fun `이미 도보 초과 속도로 노선 방향 이동 중이면 즉시 승차 중으로 시작한다`() {
        // 60m 떨어져 있어도 12km/h 이상으로 노선 방향 이동 중 → 이미 승차 중
        assertEquals(
            TransitStartStage.ALREADY_RIDING,
            TransitStartStagePolicy.decide(sample(distance = 60.0, speed = 3.3, progress = 60.0))
        )
        assertEquals(
            TransitStartStage.ALREADY_RIDING,
            TransitStartStagePolicy.decide(sample(distance = 500.0, speed = 12.0, progress = 200.0))
        )
        // 정류장 반경 안이라도 승차 중이 우선한다
        assertEquals(
            TransitStartStage.ALREADY_RIDING,
            TransitStartStagePolicy.decide(sample(distance = 10.0, speed = 8.0, progress = 10.0))
        )
        // 도보 속도(1.4 m/s)·문턱 아래(3.2)는 승차 중이 아니다
        assertEquals(TransitStartStage.WALK, TransitStartStagePolicy.decide(sample(distance = 60.0, speed = 1.4, progress = 60.0)))
        assertEquals(TransitStartStage.WALK, TransitStartStagePolicy.decide(sample(distance = 60.0, speed = 3.2, progress = 60.0)))
    }

    @Test
    fun `노선 반대 방향 이동이나 정확도 나쁜 속도는 이미 승차로 보지 않는다`() {
        // 노선 반대(진행 거리 음수)면 승차가 아니다
        assertEquals(
            TransitStartStage.WALK,
            TransitStartStagePolicy.decide(sample(distance = 100.0, speed = 10.0, progress = -30.0))
        )
        // GPS 정확도가 너무 나쁘면(>50m) 속도를 믿지 않는다
        assertEquals(
            TransitStartStage.WALK,
            TransitStartStagePolicy.decide(sample(distance = 100.0, speed = 10.0, progress = 30.0, accuracy = 80f))
        )
        // 방향을 모르면(진행 거리 NaN) 속도만으로 판단한다
        assertEquals(
            TransitStartStage.ALREADY_RIDING,
            TransitStartStagePolicy.decide(sample(distance = 100.0, speed = 10.0, progress = Double.NaN))
        )
    }

    @Test
    fun `정류장까지 걸어가야 하는 거리면 기존 도보 안내로 시작한다`() {
        assertEquals(TransitStartStage.WALK, TransitStartStagePolicy.decide(sample(distance = 120.0, speed = 1.2)))
        assertFalse(TransitStartStagePolicy.isAlreadyRiding(sample(distance = 120.0, speed = 1.2)))
        assertTrue(TransitStartStagePolicy.isAlreadyRiding(sample(distance = 120.0, speed = 5.0, progress = 10.0)))
    }
}
