package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v3.1 **대중교통 정류장 전·후 음성 안내** 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"대중교통모드시 승차후 다음 정류장 지나기전 안내(남은 정류장 ㅇ개남았습니다.)
 * 지난후에도 안내추가해줘"*
 *
 * 세 부분을 나눠 검증한다.
 *  1. **문장 규칙**([TransitStopVoiceRules]) — 접근·하차·통과 문장, 남은 정류장 수, 버스/지하철 표기
 *  2. **중복 방지 상태**([TransitStopVoiceTracker]) — 정류장 인덱스 기반으로 전/후 각 1회
 *  3. **승차 시뮬레이션** — 정류장 5곳을 30km/h로 달리며 1초마다 위치가 들어올 때 나가는 문장 순서,
 *     GPS 음영에서 시간 추정으로 바뀌어도 중복되지 않는지
 */
class TransitStopVoiceTest {

    private val busStops = listOf("시청앞", "남동구청", "만수동", "인천대공원입구", "송내역", "구월사거리")

    // ── 1. 문장 규칙 ─────────────────────────────────────────────────────

    @Test
    fun `접근 안내는 곧 지날 정류장과 하차할 정류장까지 남은 수를 읽는다`() {
        assertEquals(
            "곧 남동구청 정류장 지납니다. 하차할 구월사거리 정류장까지 5정류장 남았습니다.",
            TransitStopVoiceRules.beforeText("정류장", "남동구청", 5, "구월사거리")
        )
        assertEquals(
            "곧 교대역 지납니다. 하차할 서울역까지 3정류장 남았습니다.",
            TransitStopVoiceRules.beforeText("역", "교대역", 3, "서울역")
        )
        // 남은 수가 1 이하면 다음 정류장(하차할 곳)에서 내리라고 읽는다.
        assertEquals(
            "곧 만수동 정류장 지납니다. 다음 구월사거리 정류장에서 내리세요.",
            TransitStopVoiceRules.beforeText("정류장", "만수동", 0, "구월사거리")
        )
    }

    @Test
    fun `하차 정류장 접근은 이번 정류장에서 하차하라고 읽고 하차 후 안내를 잇는다`() {
        assertEquals(
            "이번 정류장 구월사거리에서 하차하세요.",
            TransitStopVoiceRules.alightText("정류장", "구월사거리")
        )
        assertEquals(
            "이번 역 교대역에서 하차하세요. 도보 240미터 이동해 72번 버스 승차입니다.",
            TransitStopVoiceRules.alightText("역", "교대역", "도보 240미터 이동해 72번 버스 승차입니다.")
        )
    }

    @Test
    fun `통과 안내는 현재 정류장과 하차할 정류장까지 남은 수를 읽는다`() {
        assertEquals(
            "현재 남동구청 정류장, 하차할 구월사거리 정류장까지 4정류장 남았습니다.",
            TransitStopVoiceRules.afterText("정류장", "남동구청", 4, "구월사거리")
        )
        // 하차까지 1개 — 다음 정류장(하차할 곳)에서 내리라고 함께 읽는다.
        assertEquals(
            "현재 송내역 정류장, 1정류장 남았습니다. 다음 구월사거리 정류장에서 내리세요.",
            TransitStopVoiceRules.afterText("정류장", "송내역", 1, "구월사거리")
        )
        assertEquals(
            "현재 강남역, 1정류장 남았습니다. 다음 서울역에서 내리세요.",
            TransitStopVoiceRules.afterText("역", "강남역", 1, "서울역")
        )
        // 0 이하(마지막 정류장을 지난 경우)는 "0개" 대신 하차 안내로 끝낸다.
        assertEquals(
            "현재 구월사거리 정류장, 이번 정류장에서 하차하세요.",
            TransitStopVoiceRules.afterText("정류장", "구월사거리", 0)
        )
    }

    @Test
    fun `정류장 이름의 부가 정보를 잘라 읽는다`() {
        assertEquals("역삼역", TransitStopVoiceRules.cleanName("역삼역.역삼동"))
        assertEquals("강남역", TransitStopVoiceRules.cleanName("강남역(중)"))
        assertEquals("서울역", TransitStopVoiceRules.cleanName("서울역[경의중앙]"))
        assertEquals("시청앞", TransitStopVoiceRules.cleanName("  시청앞  "))
        // 자를 곳이 없으면 그대로 둔다.
        assertEquals("인천대공원입구", TransitStopVoiceRules.cleanName("인천대공원입구"))
        // 빈 문자열이면 원본 그대로(지어내지 않는다).
        assertEquals("", TransitStopVoiceRules.cleanName(""))
    }

    @Test
    fun `GPS 통과 판정은 가까웠다가 60미터 넘게 멀어질 때만 지난 것으로 본다`() {
        // 200m → 90m(붙음) → 165m(90+60 넘게 멀어짐) = 지났다
        assertFalse(TransitStopVoiceRules.isStopPassed(200.0, 250.0))
        assertTrue(TransitStopVoiceRules.isStopPassed(165.0, 90.0))
        // 아직 반경 안이면 지난 것이 아니다.
        assertFalse(TransitStopVoiceRules.isStopPassed(140.0, 40.0))
        // 60m 차이만으로는 부족하다(정지 중 GPS 흔들림).
        assertFalse(TransitStopVoiceRules.isStopPassed(160.0, 110.0))
        // 반경 안에 붙은 적이 없으면(멀리서 지나침) 이 판정으로는 지나갔다고 하지 않는다.
        assertFalse(TransitStopVoiceRules.isStopPassed(400.0, 200.0))
        // 값이 없으면 판정하지 않는다.
        assertFalse(TransitStopVoiceRules.isStopPassed(Double.NaN, 90.0))
        assertFalse(TransitStopVoiceRules.isStopPassed(200.0, Double.MAX_VALUE))
    }

    // ── 2. 중복 방지 상태 ────────────────────────────────────────────────

    @Test
    fun `접근 안내는 정류장마다 한 번만 나간다`() {
        val tracker = TransitStopVoiceTracker()
        assertTrue(tracker.markApproach(1))
        assertFalse("같은 정류장 두 번째", tracker.markApproach(1))
        assertFalse("뒤로 되돌아간 정류장", tracker.markApproach(0))
        assertTrue("다음 정류장", tracker.markApproach(2))
        assertFalse(tracker.markApproach(2))
        assertEquals(2, tracker.beforeSpokenIndex)
    }

    @Test
    fun `통과 안내는 정류장 번호가 커질 때만 나가고 승차역과 하차역은 읽지 않는다`() {
        val tracker = TransitStopVoiceTracker()
        assertNull("커서가 그대로", tracker.onCursorAdvanced(1, 1, 5))
        assertEquals("1번 정류장 통과", 1, tracker.onCursorAdvanced(0, 1, 5))
        assertNull("같은 정류장 다시", tracker.onCursorAdvanced(1, 1, 5))
        // 한 번에 1→3 으로 건너뛰면 가장 최근(3)만 읽고 2는 읽은 것으로 표시한다.
        assertEquals(3, tracker.onCursorAdvanced(1, 3, 5))
        assertNull("건너뛴 2번은 다시 읽지 않는다", tracker.onCursorAdvanced(2, 2, 5))
        // 하차 정류장(5)은 통과 안내 대신 하차 안내를 쓴다.
        assertNull(tracker.onCursorAdvanced(3, 5, 5))
        assertEquals(5, tracker.afterSpokenIndex)
    }

    @Test
    fun `한 틱에 통과와 접근이 겹치면 통과 안내만 읽고 다음 틱에 접근 안내를 읽는다`() {
        val tracker = TransitStopVoiceTracker()
        // 1번 정류장을 지나 2번 정류장이 200m 앞 — 같은 틱에 두 조건이 모두 참이다.
        val passed = tracker.onTick(
            previousCursor = 0, cursor = 1, alightIndex = 5,
            stopNames = busStops, unit = "정류장",
            nextStopDistanceM = 200.0
        )
        assertEquals("남동구청 통과", "현재 남동구청 정류장, 하차할 구월사거리 정류장까지 4정류장 남았습니다.", passed)
        // 접근 안내는 아직 읽지 않은 상태로 남아 다음 틱에 나간다.
        val approach = tracker.onTick(
            previousCursor = 1, cursor = 1, alightIndex = 5,
            stopNames = busStops, unit = "정류장",
            nextStopDistanceM = 190.0
        )
        assertEquals("곧 만수동 정류장 지납니다. 하차할 구월사거리 정류장까지 4정류장 남았습니다.", approach)
        assertNull(
            "세 번째 틱에는 아무 말도 없다",
            tracker.onTick(1, 1, 5, busStops, "정류장", nextStopDistanceM = 150.0)
        )
    }

    @Test
    fun `하차 정류장 접근은 하차 안내를 읽고 하차 후 안내를 잇는다`() {
        val tracker = TransitStopVoiceTracker()
        val text = tracker.onTick(
            previousCursor = 4, cursor = 4, alightIndex = 5,
            stopNames = busStops, unit = "정류장",
            nextStopDistanceM = 280.0,
            alightSuffix = "도보 150미터 이동하면 목적지입니다."
        )
        assertEquals(
            "이번 정류장 구월사거리에서 하차하세요. 도보 150미터 이동하면 목적지입니다.",
            text
        )
    }

    @Test
    fun `초기화하면 같은 정류장도 다시 안내한다`() {
        val tracker = TransitStopVoiceTracker()
        assertTrue(tracker.markApproach(1))
        assertEquals(1, tracker.onCursorAdvanced(0, 1, 5))
        assertTrue(tracker.hasSpokenAny())
        tracker.reset()
        assertFalse(tracker.hasSpokenAny())
        assertTrue(tracker.markApproach(1))
        assertEquals(1, tracker.onCursorAdvanced(0, 1, 5))
    }

    // ── 3. 승차 시뮬레이션 ───────────────────────────────────────────────

    /** 1초마다 (위치=승차 구간 진행 거리 m) 를 만들어 주는 가상 버스 주행. */
    private class RideSim(
        private val stopPositionsM: List<Double>,
        private val speedMps: Double = 8.33 // 30km/h
    ) {
        private val alightIndex = stopPositionsM.size - 1
        private var cursor = 0
        private var minDistToNext = Double.MAX_VALUE
        private val tracker = TransitStopVoiceTracker()
        private val names = stopPositionsM.indices.map { "정류장$it" }
        /** 시각 → 그때 나간 문장 */
        val announcements = ArrayList<String>()
        val announcementTimes = ArrayList<Int>()
        private var t = 0

        fun tick(): Boolean {
            val travelled = speedMps * t
            val nextIdx = cursor + 1
            val distToNext = if (nextIdx <= alightIndex) abs(stopPositionsM[nextIdx] - travelled) else Double.NaN
            if (distToNext.isFinite() && distToNext <= TransitStopVoiceRules.STOP_RADIUS_M) {
                if (distToNext < minDistToNext) minDistToNext = distToNext
            }
            val oldCursor = cursor
            if (nextIdx <= alightIndex && TransitStopVoiceRules.isStopPassed(distToNext, minDistToNext)) {
                cursor = nextIdx
                minDistToNext = Double.MAX_VALUE
            }
            // 두 정류장의 중간을 지나면 다음 정류장이 더 가까워 커서를 넘긴다(NavigationManager 의 건너뛰기 규칙).
            while (cursor < alightIndex) {
                val dCur = abs(stopPositionsM[cursor] - travelled)
                if (dCur > 500.0) break
                val dNext = abs(stopPositionsM[cursor + 1] - travelled)
                if (dNext >= dCur) break
                cursor++
                minDistToNext = Double.MAX_VALUE
            }
            val approachDist = if (cursor + 1 <= alightIndex) abs(stopPositionsM[cursor + 1] - travelled) else Double.NaN
            val text = tracker.onTick(
                previousCursor = oldCursor,
                cursor = cursor,
                alightIndex = alightIndex,
                stopNames = names,
                unit = "정류장",
                nextStopDistanceM = approachDist,
                alightSuffix = if (cursor + 1 == alightIndex) "도보 150미터 이동하면 목적지입니다." else ""
            )
            t++
            if (text != null) {
                announcements.add(text)
                announcementTimes.add(t)
            }
            return cursor < alightIndex
        }
    }

    @Test
    fun `정류장 5곳을 달리면 정류장마다 전 안내와 후 안내가 한 번씩 나간다`() {
        // 0m 승차역, 이후 500m 간격 — 30km/h 로 약 6분(360초) 주행을 1초 단위로 본다.
        val positions = listOf(0.0, 500.0, 1000.0, 1500.0, 2000.0, 2500.0)
        val sim = RideSim(positions)
        var guard = 0
        while (sim.tick() && guard < 2_000) guard++

        val texts = sim.announcements
        // 1~4번 정류장: 전 + 후, 5번(하차): 전 안내만 → 4*2 + 1 = 9
        assertEquals("발화 문장 $texts", 9, texts.size)
        assertEquals("곧 정류장1 정류장 지납니다. 하차할 정류장5 정류장까지 5정류장 남았습니다.", texts[0])
        assertEquals("현재 정류장1 정류장, 하차할 정류장5 정류장까지 4정류장 남았습니다.", texts[1])
        assertEquals("곧 정류장2 정류장 지납니다. 하차할 정류장5 정류장까지 4정류장 남았습니다.", texts[2])
        assertEquals("현재 정류장2 정류장, 하차할 정류장5 정류장까지 3정류장 남았습니다.", texts[3])
        assertEquals("현재 정류장3 정류장, 하차할 정류장5 정류장까지 2정류장 남았습니다.", texts[5])
        assertEquals(
            "현재 정류장4 정류장, 1정류장 남았습니다. 다음 정류장5 정류장에서 내리세요.",
            texts[7]
        )
        assertEquals(
            "이번 정류장 정류장5에서 하차하세요. 도보 150미터 이동하면 목적지입니다.",
            texts[8]
        )
        // 접근 안내가 통과 안내보다 먼저다(정류장마다 전 → 후).
        for (i in 0 until 4) {
            assertTrue("${i}번 정류장 전 안내가 먼저", texts[i * 2].startsWith("곧 "))
            assertTrue("${i}번 정류장 후 안내", texts[i * 2 + 1].startsWith("현재 "))
        }
        // 남은 정류장 수는 5 → 4 → 4 → 3 … 으로 줄어든다(같은 정류장 전/후는 같은 수).
        assertEquals("남은 정류장 수가 단조 감소", true, monotoneRemaining(texts))
        // 같은 문장이 두 번 나가지 않는다.
        assertEquals("중복 발화 없음", texts.size, texts.toSet().size)
    }

    @Test
    fun `시간 추정으로 바뀌어도 같은 정류장을 다시 읽지 않는다`() {
        val tracker = TransitStopVoiceTracker()
        val names = listOf("시청앞", "남동구청", "만수동", "수원역")
        // GPS 로 1번 정류장 접근·통과
        assertEquals(
            "곧 남동구청 정류장 지납니다. 하차할 수원역 정류장까지 3정류장 남았습니다.",
            tracker.onTick(0, 0, 3, names, "정류장", nextStopDistanceM = 250.0)
        )
        // 정류장을 지나 2번 정류장에 접근 중 GPS 가 끊겼다 — 커서는 1.
        assertEquals(
            "현재 남동구청 정류장, 하차할 수원역 정류장까지 2정류장 남았습니다.",
            tracker.onTick(0, 1, 3, names, "정류장", nextStopDistanceM = 420.0)
        )
        // 시간 추정이 켜져 2번 정류장 45초 전 — 접근 안내 1회
        assertEquals(
            "곧 만수동 정류장 지납니다. 하차할 수원역 정류장까지 2정류장 남았습니다.",
            tracker.onTick(1, 1, 3, names, "정류장", nextStopEtaSec = 44.0)
        )
        assertNull("같은 정류장 접근 중복 없음", tracker.onTick(1, 1, 3, names, "정류장", nextStopEtaSec = 30.0))
        // GPS 가 돌아와 2번 정류장을 지났다 — 통과 안내 1회
        assertEquals(
            "현재 만수동 정류장, 1정류장 남았습니다. 다음 수원역 정류장에서 내리세요.",
            tracker.onTick(1, 2, 3, names, "정류장", nextStopDistanceM = 380.0)
        )
        // 하차 정류장 접근 — 시간 추정으로도 하차 안내
        assertEquals(
            "이번 정류장 수원역에서 하차하세요.",
            tracker.onTick(2, 2, 3, names, "정류장", nextStopEtaSec = 40.0)
        )
        assertNull(tracker.onTick(3, 3, 3, names, "정류장", nextStopEtaSec = 5.0))
    }

    /** 문장에 들어 있는 "N정류장 남았습니다" 수가 계속 줄어드는지. */
    private fun monotoneRemaining(texts: List<String>): Boolean {
        val counts = texts.mapNotNull { Regex("(\\d+)정류장 남").find(it)?.groupValues?.get(1)?.toInt() }
        if (counts.isEmpty()) return false
        for (i in 1 until counts.size) {
            if (counts[i] > counts[i - 1]) return false
        }
        return counts.last() == 1
    }
}
