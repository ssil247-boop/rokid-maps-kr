package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.24 주행 시뮬레이션 — 가상 GPS 궤적으로 **차량 안내 음성·제한속도 판정**을 처음부터 끝까지 돌려 본다.
 *
 * 실제 폰·안경 없이 판단 로직만 검증한다(서비스가 쓰는 것과 같은 클래스):
 *  - 회전 지점 선택([GuidanceTurnTracker]): 스텝이 150m 전에 넘어가도 회전을 지날 때까지 같은 교차로를 가리킨다
 *  - 단계별 음성([StepVoiceTracker]): 교차로마다 >800m·500·300·100·잠시 후 다섯 번, 순서대로 한 번씩
 *  - 제한속도([SpeedLimitResolver]): 보호구역 30 → 구간단속 80 → 전방 카메라 50 → OSM 60 → TMAP 이상치 배제
 *
 * 궤적: 60km/h(16.67m/s)로 북쪽으로 3km 주행. 안내 지점 1,000m·2,000m(회전), 3,000m(도착).
 */
class StepVoiceSimulationTest {

    private val mps = 60.0 / 3.6

    /** 안내 스텝 — [atM] 은 출발점에서의 누적 거리. */
    private data class Step(val atM: Double, val instruction: String, val maneuver: String)

    private val steps = listOf(
        Step(0.0, "출발 — 인천시청", "depart"),
        Step(1000.0, "우회전 — 만수사거리", "right"),
        Step(2000.0, "우회전 — 만수사거리", "right"),   // 안내문구가 같은 연속 우회전
        Step(3000.0, "목적지 도착", "arrive")
    )

    /** 실제 앱과 같은 순서로 스텝을 넘기고 회전 지점을 골라 음성 안내를 내보내며 주행한다. */
    private fun drive(advanceRadiusM: Double = 150.0): List<Pair<Int, String>> {
        val voice = StepVoiceTracker()
        val turnTracker = GuidanceTurnTracker()
        val out = ArrayList<Pair<Int, String>>()
        var index = 0
        var pos = 0.0
        while (pos <= steps.last().atM) {
            // 실제 내비게이션: 다음 안내 지점 150m 전에 스텝을 넘긴다.
            if (index < steps.size - 1 && steps[index + 1].atM - pos < advanceRadiusM) {
                index++
                continue
            }
            val selected = turnTracker.select(
                currentStepIndex = index,
                stepCount = steps.size,
                hasPoint = { true },
                distanceAt = { i -> steps[i].atM - pos }   // 지나면 음수
            )
            if (selected != null) {
                val s = steps[selected]
                voice.announce(selected, s.instruction, s.maneuver, s.atM - pos)?.let { out.add(selected to it) }
            }
            pos += mps
        }
        return out
    }

    @Test
    fun `주행하면 교차로마다 딱 두 번씩 순서대로 안내한다`() {
        val announcements = drive()
        val byTurn = announcements.groupBy({ it.first }, { it.second })

        // 회전 두 곳만 안내한다(도착은 GuidanceVoice 담당)
        assertEquals(setOf(1, 2), byTurn.keys)
        assertEquals(4, announcements.size)

        for (turn in listOf(1, 2)) {
            val texts = byTurn[turn]!!
            assertEquals("교차로 $turn 안내 횟수: $texts", 2, texts.size)
            // 1) 사전 안내 → 2) 시점 안내(거리 없이 동작만)
            assertTrue("turn=$turn first=${texts[0]}", texts[0].startsWith("약 "))
            assertTrue("turn=$turn first=${texts[0]}", texts[0].endsWith("우회전입니다."))
            assertEquals("잠시 후 만수사거리 방면으로 우회전입니다.", texts[1])
        }
    }

    @Test
    fun `직진 구간에서는 임박할 때 직진입니다 한 번만 나온다`() {
        val voice = StepVoiceTracker()
        // v3.6: 3km 직진 경로 — 사전 안내 없이, 50m 안에서 `직진입니다.` 딱 1회만
        val spoken = ArrayList<String>()
        var pos = 0.0
        while (pos < 3000.0) {
            voice.announce(1, "직진 — 경인로", "straight", 3000.0 - pos)?.let { spoken.add(it) }
            pos += 16.67
        }
        assertEquals(listOf("잠시 후 경인로 방면으로 직진입니다."), spoken)
    }

    @Test
    fun `회전을 지나야 다음 교차로 안내로 넘어간다`() {
        val tracker = GuidanceTurnTracker()
        // 회전 지점(1000m)에 150m 앞(위치 850m)에서 스텝이 넘어간 뒤에도 같은 교차로를 가리킨다
        assertEquals(1, tracker.select(0, steps.size, { true }, { i -> steps[i].atM - 850.0 }))
        assertEquals(1, tracker.select(1, steps.size, { true }, { i -> steps[i].atM - 850.0 }))
        assertEquals(1, tracker.select(1, steps.size, { true }, { i -> steps[i].atM - 870.0 }))
        assertEquals(1, tracker.select(1, steps.size, { true }, { i -> steps[i].atM - 990.0 }))
        // 지나간 뒤(거리가 다시 멀어짐) 다음 교차로로
        assertEquals(2, tracker.select(1, steps.size, { true }, { i -> steps[i].atM - 1050.0 }))
        // 리라우팅하면 처음부터
        tracker.reset()
        assertEquals(1, tracker.select(0, steps.size, { true }, { i -> steps[i].atM - 400.0 }))
    }

    @Test
    fun `안내 시작 직후에도 출발 스텝은 읽지 않고 교차로도 300m 안에서만 읽는다`() {
        val voice = StepVoiceTracker()
        assertNull(voice.announce(0, "출발 — 인천시청", "depart", 1000.0))
        // 1km 밖에서는 아직 조용하고, 300m 안에서 사전 안내를 읽는다
        assertNull(voice.announce(1, "우회전 — 만수사거리", "right", 1000.0))
        assertEquals("약 300미터 앞 만수사거리 방면으로 우회전입니다.", voice.announce(1, "우회전 — 만수사거리", "right", 300.0))
    }

    @Test
    fun `리라우팅되면 새 경로 첫 교차로부터 다시 안내한다`() {
        val voice = StepVoiceTracker()
        drive()
        voice.reset()
        val text = voice.announce(1, "좌회전 — 구월로", "left", 300.0)
        assertEquals("약 300미터 앞 구월로 방면으로 좌회전입니다.", text)
    }

    // ── 제한속도 전환 시나리오 ──────────────────────────────────────────────

    @Test
    fun `주행 중 제한속도가 보호구역·구간단속·카메라·OSM·등급표준 순서로 바뀐다`() {
        val resolver = SpeedLimitResolver()

        // 1) 어린이보호구역 안 — 도로 값이 60이어도 30
        assertEquals(
            30,
            resolver.resolve(
                SpeedLimitInputs(
                    inSchoolZone = true,
                    osmLimitKmh = 60, tmapLimitKmh = 60, tmapRoadCategory = 2
                )
            ).limitKmh
        )

        // 2) 구간단속 구간 안 — 80
        assertEquals(
            80,
            resolver.resolve(
                SpeedLimitInputs(
                    sectionActive = true, sectionLimitKmh = 80,
                    osmLimitKmh = 60, tmapLimitKmh = 60, tmapRoadCategory = 2
                )
            ).limitKmh
        )

        // 3) 전방 300m 카메라 — 50 (도로 60보다 단속 기준이 우선)
        assertEquals(
            50,
            resolver.resolve(
                SpeedLimitInputs(
                    cameraAheadLimitKmh = 50,
                    osmLimitKmh = 60, tmapLimitKmh = 60, tmapRoadCategory = 2
                )
            ).limitKmh
        )

        // 4) 평지 도로 — OSM 60
        assertEquals(
            60,
            resolver.resolve(
                SpeedLimitInputs(osmLimitKmh = 60, tmapLimitKmh = 50, tmapRoadCategory = 2)
            ).limitKmh
        )

        // 5) OSM 이 없는 골목에서 TMAP 이 옆 이면도로 값(30)을 잡았지만 등급은 주요도로 → 표준 50
        assertEquals(
            50,
            resolver.resolve(
                SpeedLimitInputs(osmLimitKmh = -1, tmapLimitKmh = 30, tmapRoadCategory = 5)
            ).limitKmh
        )
    }

    @Test
    fun `고속도로에서 옆 골목 값이 잡혀도 고속도로 제한속도를 쓴다`() {
        val resolver = SpeedLimitResolver()
        val c = resolver.resolve(
            SpeedLimitInputs(osmLimitKmh = -1, tmapLimitKmh = 30, tmapRoadCategory = 0)
        )
        assertEquals(100, c.limitKmh)
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, c.source)
    }
}
