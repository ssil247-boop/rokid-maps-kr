package com.rokid.hud.phone

import com.rokid.hud.shared.guide.TransitTimelinePolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.88 phone 회귀 테스트.
 *
 * 1. `(v0.88-DEMO-REALROUTE-TRANSIT-STOPS-01)` — 실제 경로 기반 모의주행(`fromRoute`)에도
 *    하단 3분할 우측 `transitStops`(정류장·역 아이콘 헤더 + 슬라이딩 타임라인) 연결 — 실주행·기본 모의주행과 3경로 동일 형식.
 * 4. `v0.88 펌업 비밀번호 정책` — 해시 교체(원문 평문 미기재).
 */
class V088FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val demo by lazy { repoFile("$phoneSrc/NavigationDemoPlayer.kt").readText() }

    private val mPerDegLat = 111_320.0
    private val startLat = 37.4563
    private val startLng = 126.7052

    private fun offset(northM: Double, eastM: Double): Waypoint =
        Waypoint(startLat + northM / mPerDegLat, startLng + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(startLat))))

    private fun step(
        instruction: String, maneuver: String, distance: Double, lat: Double = 0.0, lng: Double = 0.0,
        transitType: String = "", transitLine: String = "", boardStop: String = "", alightStop: String = "",
        stopCount: Int = 0, transitStops: List<TransitStop> = emptyList()
    ) = NavigationStep(
        instruction, maneuver, distance, 0.0, lat, lng,
        transitType = transitType, transitLine = transitLine, boardStop = boardStop,
        alightStop = alightStop, stopCount = stopCount, transitStops = transitStops
    )

    private fun busRoute(): RouteResult {
        val p0 = offset(0.0, 0.0)
        val p1 = offset(0.0, 200.0)
        val p2 = offset(0.0, 2200.0)
        val p3 = offset(0.0, 2400.0)
        val names = listOf("시청앞", "남동구청", "만수동", "인천대공원입구", "송내역", "구월사거리")
        val stops = names.mapIndexed { i, name -> TransitStop(name, p1.latitude, p1.longitude + i * 0.004, i) }
        val ride = step(
            "72번 버스 승차", "depart", 2000.0, p1.latitude, p1.longitude,
            transitType = "bus", transitLine = "72", boardStop = "시청앞", alightStop = "구월사거리",
            stopCount = 5, transitStops = stops
        )
        return RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                step("시청앞 정류장까지 도보", "straight", 200.0, p0.latitude, p0.longitude),
                ride,
                step("구월사거리 하차 후 도보", "straight", 100.0, p2.latitude, p2.longitude),
                step("목적지 도착", "arrive", 0.0, p3.latitude, p3.longitude)
            ),
            totalDistance = 2300.0, totalDuration = 900.0, mode = TravelMode.TRANSIT.key
        )
    }

    // ── 1. DEMO-REALROUTE-TRANSIT-STOPS-01 ──────────────────────────────────

    @Test
    fun `V088_1 fromRoute 모의주행 승차 구간에 transitStops 타임라인이 실린다`() {
        val demo = NavigationDemoPlayer.fromRoute(busRoute(), TravelMode.TRANSIT, startLat, startLng, "구월사거리")
        val withStops = demo.segments.filter { it.transitStops.isNotBlank() }
        assertTrue("transitStops 구간 ${withStops.size}", withStops.size >= 2)
        val names = listOf("시청앞", "남동구청", "만수동", "인천대공원입구", "송내역", "구월사거리")
        // 모든 승차 구간: 같은 정류장 목록 · 하차 인덱스 5 · 현재 인덱스 단조 증가(0→5)
        var prev = -1
        for (seg in withStops) {
            val st = TransitTimelinePolicy.decode(seg.transitStops)
            assertTrue("디코드 ${seg.key}: ${seg.transitStops}", st != null && st.hasRide)
            assertEquals("정류장 목록", names, st!!.names)
            assertEquals("하차 인덱스", 5, st.alight)
            assertTrue("현재 인덱스 ${st.current} (이전 $prev)", st.current >= prev)
            prev = st.current
        }
        val first = TransitTimelinePolicy.decode(withStops.first().transitStops)!!
        val last = TransitTimelinePolicy.decode(withStops.last().transitStops)!!
        assertEquals("첫 승차 구간은 승차 정류장", 0, first.current)
        assertEquals("마지막 승차 구간은 하차 정류장", 5, last.current)
        // 하차 2정거장 전부터 하차 강조(우측 칸 타임라인 규칙)
        assertTrue(TransitTimelinePolicy.rows(last).any { it.kind == TransitTimelinePolicy.RowKind.ALIGHT && it.emphasized })
        // 승차 중이 아닌 구간은 빈 문자열
        for (seg in demo.segments) {
            if (seg.transitType.isBlank()) assertEquals("비승차 구간 ${seg.key}", "", seg.transitStops)
        }
        // frameAt 도 같은 transitStops 를 내보낸다(끝난 뒤에는 빈 문자열)
        val mid = withStops[withStops.size / 2]
        assertEquals(mid.transitStops, demo.frameAt((mid.startMs + mid.endMs) / 2).transitStops)
        assertEquals("", demo.frameAt(demo.finishMs).transitStops)
    }

    @Test
    fun `V088_1 기본 모의주행도 같은 형식의 transitStops 타임라인을 낸다`() {
        val demo = NavigationDemoPlayer(TravelMode.TRANSIT)
        val bus = demo.segments.filter { it.transitStops.isNotBlank() && it.transitType == "bus" }
        val subway = demo.segments.filter { it.transitStops.isNotBlank() && it.transitType == "subway" }
        assertTrue("버스 타임라인 구간", bus.isNotEmpty())
        assertTrue("지하철 타임라인 구간", subway.isNotEmpty())
        val busStops = TransitTimelinePolicy.decode(bus.first().transitStops)!!
        assertEquals(NavigationDemoPlayer.DEMO_TRANSIT_STOPS, busStops.names)
        assertEquals(NavigationDemoPlayer.DEMO_TRANSIT_STOPS.size - 1, busStops.alight)
        val subStops = TransitTimelinePolicy.decode(subway.first().transitStops)!!
        assertEquals(NavigationDemoPlayer.DEMO_SUBWAY_STOPS, subStops.names)
        assertEquals(NavigationDemoPlayer.DEMO_SUBWAY_STOPS.size - 1, subStops.alight)
        // 승차 전·후(대기·하차)도 같은 정류장 목록을 유지한다
        val cursors = bus.map { TransitTimelinePolicy.decode(it.transitStops)!!.current }.toSet()
        assertTrue("현재 인덱스 진행 $cursors", cursors.contains(0) && cursors.contains(busStops.alight))
    }

    @Test
    fun `V088_1 실주행과 두 모의주행이 같은 TransitTimelinePolicy 직렬화를 공유한다`() {
        // 실주행(NavigationManager) — GPS·시간추정 모두 encode 결과를 transitStopsInfo 로
        assertTrue(nav.contains("fun updateTransitStopsInfo(stops: List<TransitStop>, cursor: Int, alightIndex: Int)"))
        assertTrue(nav.contains("TransitTimelinePolicy.encode(stops.map { it.name }, cursor, alightIndex)"))
        assertTrue(nav.contains("updateTransitStopsInfo(stops, transitCursor, alightIndex)"))
        assertTrue(nav.contains("updateTransitStopsInfo(stops, cursor, alightIndex)"))
        assertTrue(nav.contains("transitStopsInfo = \"\""))
        // 프로토콜 전달(실주행 두 빌더 + 모의주행 빌더)
        assertTrue(svc.contains("transitStops = nav?.transitStopsInfo.orEmpty(),"))
        assertTrue(svc.contains("transitStops = frame.transitStops"))
        // fromRoute — 승차 구간 DemoSegment 에 transitStops 연결(transitCursor)
        val routeSeg = demo.substringAfter("private fun routeSegments(").substringBefore("private fun demoLaneWindow(")
        assertTrue(routeSeg.contains("transitStops = transitTimeline,"))
        assertTrue(routeSeg.contains("TransitTimelinePolicy.encode(rideStopsForTimeline.map { it.name }, cursor, alightIdx)"))
        val split = demo.substringAfter("private fun splitTransitLegs(").substringBefore("private fun transitAnnounceStops(")
        assertTrue(split.contains("transitCursor = cursors[i]"))
        // 실주행·기본 모의주행·fromRoute 모두 같은 형식(현재|하차|이름;…) — 왕복 검증
        val real = TransitTimelinePolicy.encode(listOf("시청앞", "남동구청", "만수동", "구월사거리"), 1, 3)
        val decoded = TransitTimelinePolicy.decode(real)!!
        assertEquals(listOf(1, 3, 4), listOf(decoded.current, decoded.alight, decoded.names.size))
        assertEquals(real, TransitTimelinePolicy.encode(decoded.names, decoded.current, decoded.alight))
    }

    // ── 4. 펌업 비밀번호 해시 교체 ───────────────────────────────────────────

    @Test
    fun `V088_4 펌업 비밀번호 해시가 새 값으로 교체됐다`() {
        val newPw = listOf(0x30, 0x30, 0x30, 0x30).map { it.toChar() }.joinToString("")
        val oldPw = listOf(0x30, 0x35, 0x31, 0x33).map { it.toChar() }.joinToString("")
        assertEquals(
            "592b67b06adee1008147f28e9ef86b07262d4f1724dc14125627421708486753",
            UpdatePasswordPolicy.EXPECTED_HASH
        )
        assertEquals(UpdatePasswordPolicy.hashOf(newPw), UpdatePasswordPolicy.EXPECTED_HASH)
        assertTrue(UpdatePasswordPolicy.verify(newPw))
        assertEquals("", UpdatePasswordPolicy.resultMessage(newPw))
        assertTrue(UpdatePasswordPolicy.verify(" $newPw "))
        assertFalse("이전 비번 거부", UpdatePasswordPolicy.verify(oldPw))
        assertEquals("비밀번호가 맞지 않습니다.", UpdatePasswordPolicy.resultMessage(oldPw))
        // 평문은 정책 소스·게이트 소스 어디에도 남기지 않는다
        val policy = repoFile("$phoneSrc/UpdatePasswordPolicy.kt").readText()
        assertFalse(policy.contains("\"$newPw\""))
        assertFalse(policy.contains(newPw))
        assertFalse(policy.contains("2674b521319524b64b41756fbddd381ee781de28d7710125629ccadcbe6c6454"))
        val gate = repoFile("$phoneSrc/UpdatePasswordGate.kt").readText()
        assertFalse(gate.contains("\"$newPw\""))
        assertTrue(policy.contains("const val SALT = \"BalniNaviUpdateGate!v5.0#salt-2026\""))
    }
}
