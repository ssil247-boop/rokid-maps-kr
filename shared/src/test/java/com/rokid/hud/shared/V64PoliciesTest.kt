package com.rokid.hud.shared

import com.rokid.hud.shared.guide.GlassesLinkStagePolicy
import com.rokid.hud.shared.guide.GuideResyncPolicy
import com.rokid.hud.shared.guide.HudLinkStatusPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.4 정책 테스트(공유 순수 Kotlin).
 *  - 지시 1: resync 5회 뒤 영구 포기 → 15초 느린 재시도·guideSeq 변경 시 재무장, 안경 3상태/BT 배지, 폰 진단 문구
 */
class V64PoliciesTest {

    @Test
    fun `V64_1 resync 는 5회가 넘어도 15초 간격으로 계속 요청하고 guideSeq 가 바뀌면 즉시 다시 센다`() {
        // 평소에는 3초 간격
        assertFalse(GuideResyncPolicy.shouldRequestV64(true, 5, 0, true, 9_000, 10_000, 1, 5))
        assertTrue(GuideResyncPolicy.shouldRequestV64(true, 5, 0, true, 7_000, 10_000, 1, 5))
        // 5회 초과: 5초 지났어도 아직 안 보냄(15초 간격)
        assertFalse(GuideResyncPolicy.shouldRequestV64(true, 5, 0, true, 5_000, 10_000, 5, 5))
        // 15초 지나면 다시 요청(포기하지 않는다)
        assertTrue(GuideResyncPolicy.shouldRequestV64(true, 5, 0, true, 0, 15_000, 6, 5))
        // 안내 세대(guideSeq)가 바뀌면 시도를 0 으로 보고 3초 간격으로 다시 요청
        assertTrue(GuideResyncPolicy.shouldRequestV64(true, 6, 0, true, 5_000, 8_000, 7, 5))
        // guideActive=false·guideSeq=0·데이터 있음 → 요청 안 함
        assertFalse(GuideResyncPolicy.shouldRequestV64(false, 5, 0, true, 0, 10_000, 0, 5))
        assertFalse(GuideResyncPolicy.shouldRequestV64(true, 0, 0, true, 0, 10_000, 0, 5))
        assertFalse(GuideResyncPolicy.shouldRequestV64(true, 5, 100, false, 0, 10_000, 0, 5))
        // 시도 초기화 판정
        assertTrue(GuideResyncPolicy.shouldResetAttemptsV64(100, false, 5, 5))
        assertTrue(GuideResyncPolicy.shouldResetAttemptsV64(0, true, 6, 5))
        assertFalse(GuideResyncPolicy.shouldResetAttemptsV64(0, true, 5, 5))
    }

    @Test
    fun `V64_2 안경 3상태(연결 안 됨·폰 대기 중·경로 수신 대기)와 BT 배지 문구가 구분된다`() {
        assertEquals("연결 안 됨", HudLinkStatusPolicy.idleLabel(btConnected = false, guideActive = false, waypoints = 0, instructionBlank = true))
        assertEquals("폰 대기 중", HudLinkStatusPolicy.idleLabel(btConnected = true, guideActive = false, waypoints = 0, instructionBlank = true))
        assertEquals("경로 수신 대기", HudLinkStatusPolicy.idleLabel(btConnected = true, guideActive = true, waypoints = 0, instructionBlank = true))
        assertEquals("경로 수신 대기", HudLinkStatusPolicy.idleLabel(btConnected = true, guideActive = true, waypoints = 80, instructionBlank = true))
        // 세 상태 라벨은 서로 다르다
        val labels = listOf(false to false, true to false, true to true).map { (bt, active) ->
            HudLinkStatusPolicy.idleLabel(bt, active, 0, true)
        }
        assertEquals(3, labels.toSet().size)
        assertEquals("BT 연결", HudLinkStatusPolicy.btBadge(true))
        assertEquals("BT 끊김", HudLinkStatusPolicy.btBadge(false))
        assertTrue(HudLinkStatusPolicy.idleHint(true, true, 0, true).isNotBlank())
        assertTrue(HudLinkStatusPolicy.idleHint(false, false, 0, true).isNotBlank())
        assertTrue(HudLinkStatusPolicy.idleHint(true, false, 0, true).isNotBlank())
    }

    @Test
    fun `V64_3 폰 앱 안경 연결 단계 진단 문구가 미연결·대기·경로 계산 중·경로 전송 완료를 구분한다`() {
        assertEquals("안경 미연결", GlassesLinkStagePolicy.stageLabel(0, guideActive = true, routePoints = 0, routeSentAtMs = 0, stepInstrLen = 0))
        assertEquals("연결됨·대기", GlassesLinkStagePolicy.stageLabel(1, guideActive = false, routePoints = 0, routeSentAtMs = 0, stepInstrLen = 0))
        assertEquals("연결됨·경로 계산 중", GlassesLinkStagePolicy.stageLabel(1, guideActive = true, routePoints = 0, routeSentAtMs = 0, stepInstrLen = 0))
        val sent = GlassesLinkStagePolicy.stageLabel(1, true, routePoints = 412, routeSentAtMs = 123_456, stepInstrLen = 18)
        assertEquals("경로 전송 완료 412pt · 안내 18자", sent)
        val resynced = GlassesLinkStagePolicy.stageLabel(1, true, 412, 123_456, 18, resyncCount = 2)
        assertTrue(resynced.contains("resync 2회"))
        assertTrue(resynced.contains("경로 전송 완료 412pt"))
    }
}
