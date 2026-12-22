package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.4 **길안내 TTS 큐 검증** — `길안내를 시작하겠습니다.` 바로 뒤에 오는
 * `도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요.` 같은 승차 안내가
 * `TextToSpeech.QUEUE_FLUSH` 로 끊기지 않고 이어서 발화되는지 시뮬레이션한다.
 *
 * 사용자 확인 요청(2026-12-18): *"음성으로 안내해야해"*
 *
 * `BluetoothAudioRouter` 의 TTS 큐 규칙(`QUEUE_FLUSH`/`QUEUE_ADD`, notice 재생 플래그)을 그대로 흉내 낸
 * [TtsQueueSim] 으로 실제 주행 경로(`speakGuidanceNotice` → `speakTransit`/`speakWalkAnnouncement`)와
 * 가상 테스트(`onDemoVoice`) 두 순서를 돌려 본다.
 */
class GuidanceAudioPolicyTest {

    companion object {
        private const val START = GuidanceVoice.START_TEXT
        private const val WALK_TO_BOARD = "도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요."
        private const val WALK_LEG_START = "도보 안내를 시작합니다. 직진 200미터 후 우회전입니다"
        private const val BOARD_ARRIVED = "시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요."
    }

    /** BluetoothAudioRouter 의 TTS 큐를 그대로 흉내 낸 시뮬레이터. */
    private class TtsQueueSim {
        val spoken = ArrayList<String>()
        private data class Item(val text: String, val isNotice: Boolean)
        private val queue = ArrayDeque<Item>()
        private var current: Item? = null
        private var currentEndMs = 0L
        private var noticePlaying = false
        private var noticeUntilMs = 0L
        var nowMs = 0L
        /** 뒤따르는 음성마다 어떤 큐 방식이 쓰였는지 (테스트 확인용) */
        val followUpQueues = ArrayList<Pair<String, GuidanceAudioPolicy.Queue>>()

        private fun duration(text: String): Long = 400L + text.length * 220L

        fun isNoticePlaying(): Boolean = noticePlaying && nowMs < noticeUntilMs

        /** BluetoothAudioRouter.speakGuidanceNotice */
        fun speakGuidanceNotice(text: String, appendAfterCurrent: Boolean = false) {
            noticePlaying = true
            noticeUntilMs = nowMs + 900L + text.length * 220L
            if (appendAfterCurrent) {
                queue.add(Item(text, true))
            } else {
                current = Item(text, true)
                currentEndMs = nowMs + duration(text)
                queue.clear()
            }
        }

        /** BluetoothAudioRouter.speakTransit / speakWalkAnnouncement / speakDrivingAnnouncement 공통 규칙 */
        fun speakFollowUp(text: String) {
            val mode = GuidanceAudioPolicy.queueForFollowUp(isNoticePlaying())
            followUpQueues.add(text to mode)
            if (mode == GuidanceAudioPolicy.Queue.ADD) {
                queue.add(Item(text, false))
            } else {
                current = Item(text, false)
                currentEndMs = nowMs + duration(text)
                queue.clear()
            }
        }

        /** MainActivity.onDemoVoice */
        fun onDemoVoice(text: String) {
            if (GuidanceAudioPolicy.demoVoiceAsNotice(text)) speakGuidanceNotice(text)
            else speakFollowUp(text)
        }

        /** 시간을 [targetMs] 까지 진행하며 끝난 발화를 spoken 에 쌓는다. */
        fun advanceTo(targetMs: Long) {
            while (true) {
                val cur = current
                if (cur != null && currentEndMs <= targetMs) {
                    spoken.add(cur.text)
                    if (cur.isNotice) noticePlaying = false
                    val next = queue.removeFirstOrNull()
                    if (next != null) {
                        current = next
                        currentEndMs += duration(next.text)
                    } else {
                        current = null
                    }
                } else break
            }
            nowMs = targetMs
        }
    }

    // ── 규칙 ─────────────────────────────────────────────────────────────

    @Test
    fun `시작 안내를 읽는 동안에는 뒤따르는 음성을 QUEUE_ADD 로 쌓는다`() {
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.queueForFollowUp(true))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.queueForFollowUp(false))
    }

    @Test
    fun `가상 테스트에서 길안내를 시작하겠습니다로 시작하는 음성은 안내 시작 음성으로 읽는다`() {
        assertTrue(GuidanceAudioPolicy.demoVoiceAsNotice(START))
        assertTrue(GuidanceAudioPolicy.demoVoiceAsNotice("$START $WALK_TO_BOARD"))
        assertFalse(GuidanceAudioPolicy.demoVoiceAsNotice("도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요."))
        assertFalse(GuidanceAudioPolicy.demoVoiceAsNotice("시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요."))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.demoQueue(START, noticePlaying = true))
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.demoQueue(BOARD_ARRIVED, noticePlaying = true))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.demoQueue(BOARD_ARRIVED, noticePlaying = false))
    }

    // ── 실제 대중교통 주행: NavigationManager → HudStreamingService → MainActivity → BluetoothAudioRouter ──

    @Test
    fun `실제 주행 — 시작 음성 뒤 도보 승차 안내와 도보 안내가 끊기지 않고 순서대로 읽힌다`() {
        val sim = TtsQueueSim()
        // applyRouteCalculationResult: onGuidanceAnnouncement(START) → onRouteCalculated(요약은 생략) →
        //   onWalkStepEntered(0) → onTransitProgress(도보 승차 안내) → onWalkAnnouncement(도보 구간 시작)
        sim.speakGuidanceNotice(START)
        sim.nowMs = 5
        sim.speakFollowUp(WALK_TO_BOARD)     // MainActivity.onTransitProgress → btAudioRouter.speakTransit
        sim.nowMs = 10
        sim.speakFollowUp(WALK_LEG_START)    // onWalkAnnouncement → btAudioRouter.speakWalkAnnouncement
        sim.advanceTo(60_000)

        assertEquals(
            "시작 → 도보 승차 안내 → 도보 안내 순서로 모두 읽혀야 한다: ${sim.spoken}",
            listOf(START, WALK_TO_BOARD, WALK_LEG_START),
            sim.spoken
        )
        // 둘 다 QUEUE_ADD — 시작 음성을 끊지 않고 뒤에 쌓였다
        assertEquals(GuidanceAudioPolicy.Queue.ADD, sim.followUpQueues[0].second)
        assertEquals(GuidanceAudioPolicy.Queue.ADD, sim.followUpQueues[1].second)
        assertTrue(sim.followUpQueues[0].first.contains("도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요."))
    }

    @Test
    fun `실제 주행 — 정류장 도착 승차 안내도 TTS 로 읽힌다`() {
        val sim = TtsQueueSim()
        sim.speakGuidanceNotice(START)
        sim.nowMs = 5
        sim.speakFollowUp(WALK_TO_BOARD)
        // 2분 뒤 정류장 35m 안에 들어와 advanceStep → announceBoarding → onTransitProgress
        sim.advanceTo(120_000)
        sim.speakFollowUp(BOARD_ARRIVED)
        sim.advanceTo(180_000)

        assertEquals(BOARD_ARRIVED, sim.spoken.last())
        assertEquals(
            "시작 안내를 읽는 중이 아니면 최신 문장을 바로 읽는다(QUEUE_FLUSH)",
            GuidanceAudioPolicy.Queue.FLUSH,
            sim.followUpQueues.last().second
        )
    }

    // ── 가상 테스트: NavigationDemoPlayer → onDemoVoice ────────────────────

    @Test
    fun `가상 테스트 — 시작 음성과 이어 붙은 도보 승차 안내가 다음 구간 음성에 끊기지 않는다`() {
        val firstVoice = "$START $WALK_TO_BOARD"
        val sim = TtsQueueSim()
        // 첫 구간(0ms): "길안내를 시작하겠습니다. 도보로 ... 타세요." → 안내 시작 음성(notice)로 읽는다
        sim.onDemoVoice(firstVoice)
        // 2.6초 뒤 다음 구간 음성 — 아직 시작 음성을 읽는 중
        sim.advanceTo(2_600)
        sim.onDemoVoice("버스 정류장까지 40미터 남았습니다. 직진하세요.")
        assertEquals(GuidanceAudioPolicy.Queue.ADD, sim.followUpQueues.last().second)
        assertEquals("첫 음성은 아직 재생 중 — 끊기지 않았다", 0, sim.spoken.size)
        // 충분히 시간이 지나면 두 문장이 순서대로 완료된다
        sim.advanceTo(40_000)
        assertEquals(
            listOf(firstVoice, "버스 정류장까지 40미터 남았습니다. 직진하세요."),
            sim.spoken
        )
    }

    @Test
    fun `가상 테스트 — 정류장 도착 승차 안내도 TTS 로 읽힌다`() {
        val sim = TtsQueueSim()
        // 시작 음성이 끝난 뒤 도착 승차 안내가 나온다
        sim.onDemoVoice("$START $WALK_TO_BOARD")
        sim.advanceTo(30_000)
        val arrived = "시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요. 하차까지 5정거장입니다."
        sim.onDemoVoice(arrived)
        sim.advanceTo(60_000)
        assertEquals(arrived, sim.spoken.last())
    }
}
