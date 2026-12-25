package com.rokid.hud.phone

import com.rokid.hud.shared.guide.ElasticDisplayPolicy
import com.rokid.hud.shared.guide.HeadingUpPolicy
import com.rokid.hud.shared.guide.TrafficInfoPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * v5.9 **E2E 시뮬레이션** — 한 줄로 이어서 검증한다.
 *  A. 저속(30km/h)·고속(100km/h) 주행에서 차선·회전 안내 전환 거리가 속도 비례 탄력적으로 달라진다.
 *  B. 가속도·자이로 칼만 퓨전 + 경로선 스냅 → 튀는 GPS 보정, NETWORK fix 차단, 100m 전 사전 도착 안내 1회.
 *  C. TMAP 실시간 교통 응답 → 프로토콜 → 안경 미니맵 혼잡 구간 → 480×640 미니맵 우측 구역 좌표.
 */
class V59E2ESimulationTest {

    // ── A. 속도별 탄력 표시 ───────────────────────────────────────────────

    @Test
    fun `A 속도가 다르면 같은 100m 앞에서도 화살표와 차선 표시가 달라진다`() {
        fun firstTurnDistance(speedKmh: Float): Double {
            var d = 300.0
            while (d >= 0.0) {
                if (ElasticDisplayPolicy.withinTurnRange(speedKmh.toDouble(), d)) return d
                d -= 0.1
            }
            return -1.0
        }
        val slow = firstTurnDistance(30f)
        val fast = firstTurnDistance(100f)
        // 전방 예측(0.5초) 이 포함되므로 turnRangeM + 예측거리 안에서 전환된다
        val predSlow = 30.0 / 3.6 * ElasticDisplayPolicy.FORWARD_PREDICT_SEC
        val predFast = 100.0 / 3.6 * ElasticDisplayPolicy.FORWARD_PREDICT_SEC
        assertTrue("slow=$slow", slow in (ElasticDisplayPolicy.turnRangeM(30.0) - 0.2)..(ElasticDisplayPolicy.turnRangeM(30.0) + predSlow + 0.2))
        assertTrue("fast=$fast", fast in (ElasticDisplayPolicy.turnRangeM(100.0) - 0.2)..(ElasticDisplayPolicy.turnRangeM(100.0) + predFast + 0.2))
        // v6.2: 최소 80m 로 인해 저속/고속 비가 3배에서 약 2.4배로 줄었다
        assertTrue("고속이 더 먼저 준비: slow=$slow fast=$fast", fast > slow * 2.0)
        // 차선 안내: 50km/h 200m 앞은 아직, 100km/h 200m 앞은 이미 표시
        assertFalse(ElasticDisplayPolicy.withinLaneRange(50.0, 200.0))
        assertTrue(ElasticDisplayPolicy.withinLaneRange(100.0, 200.0))
        // AR 화살표 전환과 지도 Heading-Up 탄력 회전이 같이 움직인다
        var mapDeg = 0.0
        repeat(20) { mapDeg = HeadingUpPolicy.elasticMapRotationDeg(mapDeg, targetBearingDeg = 90.0, dtMs = 100L) }
        val markerDeg = HeadingUpPolicy.markerRotationDegForMap(mapDeg)
        assertEquals("마커는 늘 진행 방향(위)", 0.0, -mapDeg - markerDeg, 1e-9)
        assertTrue("동쪽 진행이면 지도는 왼쪽으로 회전", mapDeg < -30.0)
    }

    // ── B. GPS 정밀화 + 100m 전 도착 안내 ──────────────────────────────────

    @Test
    fun `B 칼만 퓨전과 스냅으로 GPS 오차가 줄고 NETWORK fix 는 버리며 100m 전에 한 번 안내한다`() {
        val lat0 = 37.5; val lng0 = 127.0
        val cosLat = cos(Math.toRadians(lat0))
        val mPerLat = 111_320.0
        val mPerLng = 111_320.0 * cosLat
        fun north(m: Double) = Waypoint(lat0 + m / mPerLat, lng0)
        val route = (0..20).map { north(it * 15.0) } // 300m 북쪽 직선
        val matcher = GpsMapMatcher()
        matcher.setRoute(route)
        val fusion = SensorFusionKalman()
        var t = 10_000L
        var lastMatched: MatchedFix? = null
        var maxErr = 0.0
        for (i in 0..20) {
            val trueNorth = i * 12.0 // 12m/s = 43km/h
            val noisyEast = if (i % 2 == 0) 9.0 else -9.0
            val rawLat = lat0 + trueNorth / mPerLat
            val rawLng = lng0 + noisyEast / mPerLng
            // v5.9 (6): 기지국·Wi-Fi(network) fix 는 매칭기가 거부한다
            assertNull(matcher.onFix(GpsSample(rawLat, rawLng, 12f, 12f, 0f, true, t, provider = "network")))
            val fused = fusion.updateGps(rawLat, rawLng, 12f, 12f, 0f, true, t, "gps")
            val fix = matcher.onFix(GpsSample(fused[0], fused[1], 12f, 12f, 0f, true, t, provider = "gps"))
            if (fix != null) {
                lastMatched = fix
                val err = hypot((fix.lat - lat0) * mPerLat - trueNorth, (fix.lng - lng0) * mPerLng)
                maxErr = maxOf(maxErr, err)
            }
            t += 1_000L
        }
        assertNotNull(lastMatched)
        assertTrue("스냅+퓨전 최대 오차 ${maxErr}m < 2m", maxErr < 2.0)
        assertFalse(lastMatched!!.offRoute)

        // 100m 전 사전 도착 안내 — 150m(안내 없음) → 100m(1회) → 70m → 20m(이미 안내) → 도착
        var announced = false
        val spoken = ArrayList<Double>()
        for (dist in listOf(150.0, 120.0, 100.0, 70.0, 40.0, 20.0, 5.0)) {
            if (ArrivalSpeechPolicy.shouldAnnouncePreArrival(dist, null, announced)) {
                announced = true
                spoken.add(dist)
            }
        }
        assertEquals("100m 전에서 한 번만", listOf(100.0), spoken)
    }

    // ── C. 실시간 교통 → 프로토콜 → 안경 미니맵 ─────────────────────────────

    @Test
    fun `C TMAP 교통 응답이 프로토콜을 거쳐 안경 miniMap 혼잡 구간이 되고 미니맵은 우측 구역 중심에 있다`() {
        val body = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.5]},
               "properties":{"index":0,"pointType":"S","turnType":200,"totalDistance":400,"totalTime":60}},
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.5],[127.0,37.502],[127.0,37.504]]},
               "traffic":[0,2,2,25],"properties":{"index":1,"lineIndex":1,"distance":444,"time":40,"name":"도로","roadType":"일반도로"}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.504]},
               "properties":{"index":2,"pointType":"N","turnType":13,"description":"우회전"}},
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.504],[127.0,37.506]]},
               "traffic":[0,1,4,8],"properties":{"index":3,"lineIndex":2,"distance":222,"time":20,"name":"도로","roadType":"일반도로"}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.506]},
               "properties":{"index":4,"pointType":"E","turnType":201,"description":""}}
            ]}
        """.trimIndent()
        val route = TmapClient.parseGeoJson(body, TravelMode.DRIVING)
        assertTrue(route.trafficRanges.contains(":2"))
        assertTrue(route.trafficRanges.contains(":4"))
        // 폰 → 프로토콜 → 안경
        val wire = ProtocolCodec.encodeRoute(
            com.rokid.hud.shared.protocol.RouteMessage(
                route.waypoints, route.totalDistance, route.totalDuration, route.mode,
                "", route.trafficRanges
            )
        )
        val decoded = ProtocolCodec.decode(wire) as ParsedMessage.Route
        assertEquals(route.trafficRanges, decoded.msg.trafficRanges)
        val segCount = (decoded.msg.waypoints.size - 1).coerceAtLeast(0)
        val spans = TrafficInfoPolicy.congestedSpans(decoded.msg.trafficRanges, segCount)
        assertTrue("혼잡 구간 ${spans.size}개", spans.size >= 2)
        assertTrue(spans.any { it.level == 4 })
        // 안경 색 대신 단색 패턴·알파로 구분
        assertTrue(TrafficInfoPolicy.hudDashed(4))
        assertTrue(TrafficInfoPolicy.hudAlpha(4) < TrafficInfoPolicy.hudAlpha(2))
        // 미니맵 우측 구역 대칭·안전 오프셋
        val w = 480f; val h = 640f
        val right = HudRenderPolicyCompat.tripleRightZone(w, h)
        val map = HudRenderPolicyCompat.tripleMapRect(w, h)
        assertEquals((right[0] + right[2]) / 2f, (map[0] + map[2]) / 2f, 1e-4f)
        val offset = HudRenderPolicyCompat.safeHudOffsetX(w, h, true, 80f)
        assertTrue(map[2] + offset <= w + 1e-4f)
        // 안경 퓨전 숫자 검증: 정확도 12m 노이즈를 퓨전이 절반 이하로 줄인다
        val mPerLng = 111_320.0 * cos(Math.toRadians(37.5))
        val k = SensorFusionKalman()
        val lat = 37.5; val lng = 127.0
        var raw = 0.0; var fusedErr = 0.0
        var tt = 1_000L
        for (i in 0..8) {
            val east = if (i % 2 == 0) 9.0 else -9.0
            val f = k.updateGps(lat, lng + east / mPerLng, 12f, 10f, 0f, true, tt, "gps")
            if (i >= 1) {
                raw += abs(east)
                fusedErr += abs((f[1] - lng) * mPerLng)
            }
            tt += 1_000L
        }
        assertTrue("퓨전 오차 ${fusedErr} < 원시 ${raw}의 60%", fusedErr < raw * 0.6)
    }
}

/**
 * 테스트에서 글래스 진입 없이 같은 수식을 검증하기 위한 얇은 래퍼 —
 * 실제 값은 글래스 `HudRenderPolicy` 와 같은 공식(좌우 대칭 2px, 안전 오프셋 ±12/+2)을 쓴다.
 */
private object HudRenderPolicyCompat {
    const val SIDE_MARGIN = 2f
    const val GAUGE_CX = 46f
    const val GAUGE_DIAMETER = 68f
    fun tripleRightZone(w: Float, h: Float): FloatArray =
        floatArrayOf(w * 0.72f, h * 2f / 3f, w, h - 16f)
    fun tripleMapRect(w: Float, h: Float): FloatArray {
        val z = tripleRightZone(w, h)
        return floatArrayOf(z[0] + SIDE_MARGIN, z[1] + 4f, z[2] - SIDE_MARGIN, z[3] - 4f)
    }
    fun safeHudOffsetX(w: Float, h: Float, triple: Boolean, requested: Float): Float {
        if (!triple) return requested
        return requested.coerceIn(-(GAUGE_CX - GAUGE_DIAMETER / 2f), SIDE_MARGIN)
    }
}
