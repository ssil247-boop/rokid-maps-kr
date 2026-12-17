package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v2.21 도보 음성 안내 검증.
 *
 * 1) 문장 규칙 — 방향 낱말, 거리 읽기, 직진/회전/목적지 문장
 * 2) 상태 기계 — 같은 스텝·같은 단계는 한 번만, 스텝이 바뀌면 다시
 * 3) **모의 GPS 걷기 시뮬레이션** — 인천 시내 도보 경로를 2m 씩 걸으며 실제로 나오는 안내 순서를 확인
 */
class WalkVoiceGuideTest {

    // ── 1) 문장 규칙 ────────────────────────────────────────────────────

    @Test
    fun turnWordsCoverEveryProviderSpelling() {
        assertEquals("좌회전", WalkVoiceRules.turnWord("left"))
        assertEquals("우회전", WalkVoiceRules.turnWord("turn-right"))
        assertEquals("급우회전", WalkVoiceRules.turnWord("sharp_right"))
        assertEquals("급좌회전", WalkVoiceRules.turnWord("sharp-left"))
        assertEquals("왼쪽 방향", WalkVoiceRules.turnWord("slight left"))
        assertEquals("오른쪽 방향", WalkVoiceRules.turnWord("keep-right"))
        assertEquals("유턴", WalkVoiceRules.turnWord("uturn"))
        assertEquals("유턴", WalkVoiceRules.turnWord("U-Turn"))
        assertEquals("회전교차로", WalkVoiceRules.turnWord("roundabout-left"))
        assertEquals("갈림길", WalkVoiceRules.turnWord("fork"))
        assertEquals("직진", WalkVoiceRules.turnWord("straight"))
        assertEquals("직진", WalkVoiceRules.turnWord(""))
        assertEquals("목적지", WalkVoiceRules.turnWord("arrive"))
    }

    @Test
    fun maneuverClassificationSeparatesTurnsStraightsAndArrival() {
        assertTrue(WalkVoiceRules.isTurnManeuver("left"))
        assertTrue(WalkVoiceRules.isTurnManeuver("roundabout"))
        assertTrue(WalkVoiceRules.isTurnManeuver("slight-left"))
        assertFalse(WalkVoiceRules.isTurnManeuver("straight"))
        assertFalse(WalkVoiceRules.isTurnManeuver("depart"))
        assertFalse(WalkVoiceRules.isTurnManeuver("arrive"))
        assertTrue(WalkVoiceRules.isStraightManeuver("depart"))
        assertTrue(WalkVoiceRules.isStraightManeuver("straight"))
        assertTrue(WalkVoiceRules.isArriveManeuver("arrive"))
    }

    @Test
    fun distanceIsReadInWalkableUnits() {
        assertEquals("80미터", WalkVoiceRules.distancePhrase(78.0))
        assertEquals("120미터", WalkVoiceRules.distancePhrase(118.0))
        assertEquals("30미터", WalkVoiceRules.distancePhrase(31.0))
        assertEquals("12미터", WalkVoiceRules.distancePhrase(12.4))
        assertEquals("1.2킬로미터", WalkVoiceRules.distancePhrase(1234.0))
        // 피트·마일 설정도 따른다
        assertEquals("328피트", WalkVoiceRules.distancePhrase(100.0, imperial = true))
    }

    @Test
    fun sentencesMatchTheUserRequest() {
        assertEquals(
            "직진 80미터 후 우회전입니다",
            WalkVoiceRules.farText("right", 78.0)
        )
        assertEquals(
            "직진 80미터 후 스타벅스 앞에서 좌회전입니다",
            WalkVoiceRules.farText("left", 78.0, landmark = "스타벅스")
        )
        assertEquals("30미터 앞 좌회전입니다", WalkVoiceRules.nearText("left", 31.0))
        assertEquals("지금 우회전하세요", WalkVoiceRules.nowText("right"))
        assertEquals("직진 240미터 더 가세요", WalkVoiceRules.straightText(240.0, first = false))
        assertEquals("40미터 앞이 목적지입니다", WalkVoiceRules.arriveText(38.0))
        assertEquals(
            "도보 안내를 시작합니다. 직진 80미터 후 우회전입니다",
            WalkVoiceRules.legStartText("right", 78.0)
        )
        assertEquals(
            "도보 안내를 시작합니다. 직진 300미터 이동하세요",
            WalkVoiceRules.legStartText("straight", 300.0)
        )
    }

    // ── 2) 상태 기계 ────────────────────────────────────────────────────

    @Test
    fun eachThresholdIsSpokenOnlyOncePerStep() {
        val a = WalkVoiceAnnouncer()
        // 120m → 미리 안내
        assertEquals("직진 120미터 후 우회전입니다", a.announce(0, "right", 119.0))
        // 같은 단계에서 다시 불러도 조용하다
        assertNull(a.announce(0, "right", 110.0))
        assertNull(a.announce(0, "right", 90.0))
        // 50m → 짧게
        assertEquals("45미터 앞 우회전입니다", a.announce(0, "right", 46.0))
        assertNull(a.announce(0, "right", 40.0))
        // 18m → 지금
        assertEquals("지금 우회전하세요", a.announce(0, "right", 17.0))
        assertNull(a.announce(0, "right", 12.0))
        // 다음 스텝으로 넘어가면 다시 안내한다
        assertEquals("지금 좌회전하세요", a.announce(1, "left", 14.0))
    }

    @Test
    fun closerThresholdMarksFartherOnesAsDone() {
        val a = WalkVoiceAnnouncer()
        // GPS 가 튀어 100m 에서 시작해도, 50m 단계가 먼저 불리면 뒤늦게 "직진 120미터"가 나오지 않는다.
        assertEquals("50미터 앞 우회전입니다", a.announce(0, "right", 49.0))
        assertNull(a.announce(0, "right", 130.0))
        assertEquals("지금 우회전하세요", a.announce(0, "right", 16.0))
    }

    @Test
    fun longStraightSegmentsAnnounceEveryHundredMeters() {
        val a = WalkVoiceAnnouncer()
        assertEquals("직진 360미터 가세요", a.announce(0, "straight", 355.0))
        assertNull(a.announce(0, "straight", 320.0))
        assertEquals("직진 260미터 더 가세요", a.announce(0, "straight", 255.0))
        assertEquals("직진 160미터 더 가세요", a.announce(0, "straight", 160.0))
        assertNull(a.announce(0, "straight", 120.0))  // 100m 구간은 이미 읽었다
        // 너무 짧은 구간은 조용히 넘긴다
        assertNull(a.announce(1, "straight", 40.0))
    }

    @Test
    fun arrivalIsAnnouncedOnceAndNoArrowAfterwards() {
        val a = WalkVoiceAnnouncer()
        assertNull(a.announce(3, "arrive", 120.0))
        assertEquals("40미터 앞이 목적지입니다", a.announce(3, "arrive", 38.0))
        assertNull(a.announce(3, "arrive", 20.0))
        // 거리 미확정(-1)은 아무것도 말하지 않는다
        val b = WalkVoiceAnnouncer()
        assertNull(b.announce(0, "right", -1.0))
        assertNull(b.announce(0, "right", Double.NaN))
    }

    @Test
    fun resetStartsOverForANewRoute() {
        val a = WalkVoiceAnnouncer()
        assertEquals("지금 우회전하세요", a.announce(0, "right", 10.0))
        a.reset()
        assertEquals("지금 우회전하세요", a.announce(0, "right", 10.0))
    }

    // ── 3) 모의 GPS 걷기 시뮬레이션 ─────────────────────────────────────

    /** 경로 한 스텝 — OSRM 처럼 [location] 은 그 스텝이 시작되는(회전하는) 지점이다. */
    private data class SimStep(
        val maneuver: String,
        val instruction: String,
        val lat: Double,
        val lng: Double,
        val distance: Double,
        val landmark: String = ""
    )

    private fun dist(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(bLat - aLat)
        val dLng = Math.toRadians(bLng - aLng)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }

    /** 점 a→b 를 [stepM] 간격으로 나눠 걷기 — 각 점의 (위도, 경도) 목록. */
    private fun walkLine(
        aLat: Double, aLng: Double, bLat: Double, bLng: Double, stepM: Double = 2.0
    ): List<Pair<Double, Double>> {
        val total = dist(aLat, aLng, bLat, bLng)
        val n = (total / stepM).toInt().coerceAtLeast(1)
        return (0..n).map { i ->
            val f = i.toDouble() / n
            Pair(aLat + (bLat - aLat) * f, aLng + (bLng - aLng) * f)
        }
    }

    /**
     * 인천 서구 일대 도보 경로를 2m 씩 걸으며 실제로 나오는 음성 안내를 모은다.
     * 폰의 NavigationManager 와 같은 규칙(다음 스텝 15m 안에서 스텝 전진, 다음 회전까지 거리로 안내)을 쓴다.
     */
    private fun simulateWalk(
        points: List<Triple<Double, Double, String>>,
        imperial: Boolean = false
    ): List<String> {
        // points: (lat, lng, maneuver) — 마지막 점은 도착지(maneuver = arrive)
        val steps = ArrayList<SimStep>()
        for (i in points.indices) {
            val (lat, lng, man) = points[i]
            val next = points.getOrNull(i + 1)
            val d = if (next != null) dist(lat, lng, next.first, next.second) else 0.0
            val instr = when {
                man == "arrive" -> "목적지 도착"
                man == "right" -> "우회전"
                man == "left" -> "좌회전"
                else -> "직진"
            }
            steps.add(SimStep(man, instr, lat, lng, d, if (man == "right") "인천시청" else ""))
        }

        val announcer = WalkVoiceAnnouncer()
        val spoken = ArrayList<String>()
        val start = points.first()
        val firstTurn = steps.getOrNull(1) ?: return spoken
        val startDist = dist(start.first, start.second, firstTurn.lat, firstTurn.lng)
        spoken.add(
            WalkVoiceRules.legStartText(
                firstTurn.maneuver, startDist, firstTurn.landmark, imperial
            )
        )
        // 폰(NavigationManager.announceWalkLegStart)과 같이, 시작 안내에서 이미 읽은 거리는 다시 읽지 않는다.
        announcer.primeLegStart(firstTurn.maneuver, startDist, imperial)

        var stepIndex = 0
        val walkPositions = ArrayList<Pair<Double, Double>>()
        for (i in 0 until points.size - 1) {
            val a = points[i]; val b = points[i + 1]
            walkPositions.addAll(walkLine(a.first, a.second, b.first, b.second))
        }

        for ((lat, lng) in walkPositions) {
            // 다음 스텝 15m 안이면 전진 (NavigationManager.WALK_STEP_ADVANCE_RADIUS_M)
            while (stepIndex < steps.size - 1) {
                val next = steps[stepIndex + 1]
                if (dist(lat, lng, next.lat, next.lng) < 15.0) stepIndex++ else break
            }
            val target = steps.getOrNull(stepIndex + 1) ?: continue
            val d = dist(lat, lng, target.lat, target.lng)
            val text = announcer.announce(stepIndex, target.maneuver, d, target.landmark, imperial)
            if (text != null) spoken.add(text)
        }
        return spoken
    }

    @Test
    fun simulatedWalkSpeaksStraightTurnAndArrivalInOrder() {
        // 인천 서구청 앞 → 북쪽 200m 직진 → 우회전(동쪽 120m) → 좌회전(북쪽 260m) → 도착
        val route = listOf(
            Triple(37.5450, 126.6760, "depart"),
            Triple(37.5468, 126.6760, "right"),
            Triple(37.5468, 126.6774, "left"),
            Triple(37.5491, 126.6774, "arrive")
        )
        val spoken = simulateWalk(route)
        println("모의 걷기 음성 안내 ${spoken.size}건:\n" + spoken.joinToString("\n") { " - $it" })

        // (1) 걷기 시작할 때 앞으로 갈 회전까지 알려 준다
        assertTrue(spoken.first().startsWith("도보 안내를 시작합니다."))
        assertTrue(spoken.first().contains("우회전"))
        // (2) 시작 안내에 "직진 OO미터"가 들어 있다("직진 200미터 후 우회전")
        assertTrue(spoken.first(), Regex("직진 \\d+미터").containsMatchIn(spoken.first()))
        // (3) "직진 OO미터 후 우회전", "OO미터 앞 우회전", "지금 우회전하세요"가 순서대로 나온다
        val farRight = spoken.indexOfFirst { Regex("^직진 \\d+미터 후 .*우회전입니다$").matches(it) }
        val nearRight = spoken.indexOfFirst { Regex("^\\d+미터 앞 우회전입니다$").matches(it) }
        val nowRight = spoken.indexOf("지금 우회전하세요")
        assertTrue("먼 안내 없음: $spoken", farRight >= 0)
        assertTrue("가까운 안내 없음: $spoken", nearRight > farRight)
        assertTrue("지금 안내 없음: $spoken", nowRight > nearRight)
        // (4) 두 번째 회전(좌회전)도 같은 방식으로 안내한다
        assertTrue(spoken.any { Regex("^직진 \\d+미터 후 .*좌회전입니다$").matches(it) })
        assertTrue(spoken.contains("지금 좌회전하세요"))
        // (5) 목적지 안내로 끝난다
        assertTrue(spoken.last().matches(Regex("^\\d+미터 앞이 목적지입니다$")))
        // (6) 같은 문장을 연달아 두 번 말하지 않는다
        spoken.zipWithNext().forEach { (a, b) ->
            assertFalse("중복 안내: $a", a == b)
        }
        // (7) 회전 안내는 각 회전당 먼/가까운/지금 세 번을 넘지 않는다
        assertTrue(spoken.count { it.contains("우회전") } <= 4)
        assertTrue(spoken.count { it.contains("좌회전") } <= 4)
    }

    @Test
    fun simulatedWalkKeepsStraightUpdatesOnALongBlock() {
        // 인천대로변 곧은 보도 900m — 100m 단위로 "직진 OO미터"를 다시 읽는다
        val route = listOf(
            Triple(37.5450, 126.6760, "depart"),
            Triple(37.5531, 126.6760, "right"),
            Triple(37.5531, 126.6770, "arrive")
        )
        val spoken = simulateWalk(route)
        println("긴 직진 구간 음성 안내: ${spoken.joinToString(" | ")}")
        val straight = spoken.filter { it.matches(Regex("^직진 \\d+미터 (더 )?가세요$")) }
        assertTrue("직진 거리 안내가 부족: $straight", straight.size >= 5)
        assertTrue(straight.first().matches(Regex("^직진 \\d+미터 가세요$")))
        assertTrue(straight.drop(1).all { it.matches(Regex("^직진 \\d+미터 더 가세요$")) })
        // 거리는 줄어들기만 한다
        val numbers = straight.map { it.replace(Regex("[^0-9]"), "").toInt() }
        numbers.zipWithNext().forEach { (a, b) -> assertTrue("거리 증가: $numbers", a >= b) }
        // 마지막 회전도 안내된다
        assertTrue(spoken.any { it == "지금 우회전하세요" })
    }

    @Test
    fun simulatedWalkInImperialUnitsUsesFeet() {
        val route = listOf(
            Triple(37.5450, 126.6760, "depart"),
            Triple(37.5460, 126.6760, "right"),
            Triple(37.5460, 126.6766, "arrive")
        )
        val spoken = simulateWalk(route, imperial = true)
        println("피트·마일 안내: ${spoken.joinToString(" | ")}")
        assertTrue(spoken.first().contains("피트") || spoken.first().contains("마일"))
        assertTrue(spoken.any { it.contains("피트") })
        assertFalse(spoken.any { it.contains("미터") })
    }

    @Test
    fun simulatedWalkNeverRepeatsTheSameSentenceWithinAStep() {
        // 같은 자리를 여러 번 지나가도(GPS 흔들림) 한 단계는 한 번만 읽는다.
        val announcer = WalkVoiceAnnouncer()
        val texts = (1..40).mapNotNull { announcer.announce(0, "right", 90.0) }
        assertEquals(1, texts.size)
        val again = (1..40).mapNotNull { announcer.announce(0, "right", 90.0) }
        assertTrue(again.isEmpty())
    }

    @Test
    fun walkingRouteGateUsesNextStepDistanceNotStepLength() {
        // announce 에 넘기는 거리는 "다음 회전까지" 남은 거리다 — 스텝 길이(200m)가 아니다.
        // 200m 스텝을 걷다 130m 지점이면 다음 회전까지 70m → "직진 70미터 후 우회전".
        val a = WalkVoiceAnnouncer()
        val text = a.announce(0, "right", 70.0)
        assertEquals("직진 70미터 후 우회전입니다", text)
        assertTrue(abs(WalkVoiceRules.FAR_M - 120.0) < 0.001)
    }
}
