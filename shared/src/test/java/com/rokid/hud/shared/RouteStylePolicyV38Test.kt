package com.rokid.hud.shared

import com.rokid.hud.shared.guide.RouteStylePolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.RouteMessage
import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.8 **도보 점선(•••) vs 승차·차량 실선(▲▲▲) 구간 분류** 테스트.
 *
 * - 이동 수단·스텝 앵커로 웨이포인트 세그먼트별 도보 여부를 정한다.
 * - 대중교통: 도보 → 버스 → 도보 → 지하철 → 도보 구간이 순서대로 분류된다.
 * - `walkRanges` 압축 문자열 왕복과 프로토콜(JSON) 인코딩/디코딩도 검증한다.
 */
class RouteStylePolicyV38Test {

    private fun wp(lat: Double, lng: Double) = Waypoint(lat, lng)

    // 서울 시청 근처 직선 경로 — 웨이포인트 8개(세그먼트 7개)
    private val wps = listOf(
        wp(37.5660, 126.9770), // 0 도보 시작
        wp(37.5665, 126.9770), // 1
        wp(37.5670, 126.9770), // 2 버스 승차
        wp(37.5680, 126.9770), // 3
        wp(37.5690, 126.9770), // 4
        wp(37.5700, 126.9770), // 5 버스 하차 = 도보 시작
        wp(37.5705, 126.9770), // 6
        wp(37.5710, 126.9770)  // 7 목적지
    )

    private val anchors = listOf(
        RouteStylePolicy.StepAnchor(37.5660, 126.9770, walking = true),   // 0 도보
        RouteStylePolicy.StepAnchor(37.5670, 126.9770, walking = false),  // 2 버스 승차
        RouteStylePolicy.StepAnchor(37.5700, 126.9770, walking = true),   // 5 도보
        RouteStylePolicy.StepAnchor(37.5710, 126.9770, walking = false)   // 7 도착
    )

    // ── 1. 이동 수단별 분류 ─────────────────────────────────────────────

    @Test
    fun `도보 이동 수단은 모든 세그먼트가 도보다`() {
        val mask = RouteStylePolicy.walkingSegments("walking", wps, emptyList())
        assertEquals(wps.size - 1, mask.size)
        assertTrue(mask.all { it })
    }

    @Test
    fun `차량 이동 수단은 모든 세그먼트가 실선이다`() {
        val mask = RouteStylePolicy.walkingSegments("driving", wps, anchors)
        assertEquals(wps.size - 1, mask.size)
        assertFalse(mask.any { it })
    }

    @Test
    fun `대중교통은 도보와 승차 구간을 순서대로 나눈다`() {
        val mask = RouteStylePolicy.walkingSegments("transit", wps, anchors)
        // 세그먼트 0,1 = 도보(0→2) / 2,3,4 = 버스(2→5) / 5,6 = 도보(5→7)
        assertEquals(listOf(true, true, false, false, false, true, true), mask.toList())
    }

    @Test
    fun `도보 타입 판별은 WALK 변형을 모두 받는다`() {
        assertTrue(RouteStylePolicy.isWalkType("WALK"))
        assertTrue(RouteStylePolicy.isWalkType("walking"))
        assertTrue(RouteStylePolicy.isWalkType("Foot"))
        assertFalse(RouteStylePolicy.isWalkType("BUS"))
        assertFalse(RouteStylePolicy.isWalkType("SUBWAY"))
        assertFalse(RouteStylePolicy.isWalkType(""))
        assertFalse(RouteStylePolicy.isWalkType(null))
    }

    @Test
    fun `위치 없는 앵커는 건너뛰고 도보 앵커가 없으면 전부 실선이다`() {
        val noWalk = listOf(
            RouteStylePolicy.StepAnchor(0.0, 0.0, walking = true),
            RouteStylePolicy.StepAnchor(37.5670, 126.9770, walking = false),
            RouteStylePolicy.StepAnchor(37.5710, 126.9770, walking = false)
        )
        val mask = RouteStylePolicy.walkingSegments("transit", wps, noWalk)
        assertFalse(mask.any { it })
    }

    @Test
    fun `웨이포인트가 2개 미만이면 빈 배열이다`() {
        assertTrue(RouteStylePolicy.walkingSegments("walking", listOf(wp(37.5, 127.0)), emptyList()).isEmpty())
        assertTrue(RouteStylePolicy.walkingSegments("walking", emptyList(), emptyList()).isEmpty())
    }

    // ── 2. 스팬·압축 문자열 ──────────────────────────────────────────────

    @Test
    fun `같은 스타일 세그먼트를 스팬으로 묶는다`() {
        val mask = RouteStylePolicy.walkingSegments("transit", wps, anchors)
        val spans = RouteStylePolicy.spans(mask)
        assertEquals(3, spans.size)
        assertEquals(RouteStylePolicy.Span(0, 1, true), spans[0])
        assertEquals(RouteStylePolicy.Span(2, 4, false), spans[1])
        assertEquals(RouteStylePolicy.Span(5, 6, true), spans[2])
    }

    @Test
    fun `도보 범위 문자열을 만들고 되돌린다`() {
        val mask = RouteStylePolicy.walkingSegments("transit", wps, anchors)
        val text = RouteStylePolicy.formatRanges(mask)
        assertEquals("0-1,5-6", text)
        val back = RouteStylePolicy.walkingSegmentsFromRanges(text, wps.size)
        assertEquals(mask.toList(), back.toList())
    }

    @Test
    fun `도보 구간이 없으면 빈 문자열이다`() {
        val mask = RouteStylePolicy.walkingSegments("driving", wps, emptyList())
        assertEquals("", RouteStylePolicy.formatRanges(mask))
        assertTrue(RouteStylePolicy.parseRanges("").isEmpty())
    }

    @Test
    fun `잘못된 범위 문자열은 건너뛰고 범위 밖은 잘라낸다`() {
        val ranges = RouteStylePolicy.parseRanges(" 0-2 , x-y, 5 , 4-1, 10-20 ")
        assertEquals(3, ranges.size)
        assertEquals(0..2, ranges[0])
        assertEquals(5..5, ranges[1])
        assertEquals(10..20, ranges[2])
        val mask = RouteStylePolicy.walkingSegmentsFromRanges("10-20", wps.size) // 세그먼트 7개(0..6)
        assertFalse(mask.any { it }) // 범위 밖(10~20)은 아예 무시한다
        assertEquals(2, RouteStylePolicy.parseRanges("0-2,5-6").size)
    }

    @Test
    fun `안경용 분류는 walkRanges 가 없고 도보 이동이면 전체 도보로 본다`() {
        val walkAll = RouteStylePolicy.walkingSegmentsFor("", wps.size, "walking")
        assertTrue(walkAll.all { it })
        val driveNone = RouteStylePolicy.walkingSegmentsFor("", wps.size, "driving")
        assertFalse(driveNone.any { it })
        val transitNone = RouteStylePolicy.walkingSegmentsFor("", wps.size, "transit")
        assertFalse(transitNone.any { it })
    }

    @Test
    fun `안경용 분류는 walkRanges 가 있으면 그 범위만 도보로 본다`() {
        val mask = RouteStylePolicy.walkingSegmentsFor("0-1,5-6", wps.size, "transit")
        assertEquals(listOf(true, true, false, false, false, true, true), mask.toList())
    }

    // ── 3. 프로토콜 ────────────────────────────────────────────────────

    @Test
    fun `경로 메시지에 도보 범위가 실려 왕복한다`() {
        val msg = RouteMessage(wps, 1200.0, 600.0, "transit", walkRanges = "0-1,5-6")
        val json = ProtocolCodec.encodeRoute(msg)
        val obj = JSONObject(json)
        assertEquals("0-1,5-6", obj.getString(ProtocolConstants.FIELD_WALK_RANGES))
        val parsed = ProtocolCodec.decode(json)
        assertTrue(parsed is ParsedMessage.Route)
        val route = (parsed as ParsedMessage.Route).msg
        assertEquals("0-1,5-6", route.walkRanges)
        assertEquals("transit", route.mode)
        assertEquals(wps.size, route.waypoints.size)
    }

    @Test
    fun `도보 구간이 없는 경로 메시지는 walkRanges 필드를 넣지 않는다`() {
        val msg = RouteMessage(wps, 1200.0, 600.0, "driving")
        val obj = JSONObject(ProtocolCodec.encodeRoute(msg))
        assertFalse(obj.has(ProtocolConstants.FIELD_WALK_RANGES))
        val parsed = ProtocolCodec.decode(obj.toString()) as ParsedMessage.Route
        assertEquals("", parsed.msg.walkRanges)
    }
}
