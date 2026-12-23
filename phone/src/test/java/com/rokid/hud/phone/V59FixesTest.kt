package com.rokid.hud.phone

import com.rokid.hud.shared.guide.TrafficInfoPolicy
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * v5.9 단위·계약 테스트 — 9묶음 + UI 1건.
 *  1. 속도별 탄력 차선·방향 화살표
 *  2. 원터치+음성 방향 화살표 수정 표현 확대
 *  3·4. 폰 지도 탄력 Heading-Up 회전 + 마커/나침반(좌우 일치)
 *  5. 3분할 맨 우측 지도 위치(글래스 테스트에서 좌표 검증 + 서비스 소스 계약)
 *  6. GPS 정밀화(NETWORK 차단·정확도·칼만 센서 퓨전·스냅) + 100m 전 사전 도착 안내
 *  7. 야외 주차장 과차단 완화 + 회전교차로 표시·안내
 *  8. 실시간 교통(trafficInfo=Y·혼잡 구간 파싱·캐시)
 *  9. 지자체 신호등 자동 전환·미개방 숨김·출처 라벨
 * 10. API 패널 hint 잘림 해결
 */
class V59FixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val apiXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText() }
    private val mainXml by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }

    // ── 1. 속도별 탄력 화살표 ─────────────────────────────────────────────

    @Test
    fun `1 방향 화살표는 속도별 탄력 거리로 전환된다`() {
        fun computeAt(speed: Float, dist: Double) = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "left", distToTurnM = dist, targetBearingDeg = 270f, headingDeg = 0f, speedKmh = speed
        )
        // 100km/h → 125m : 100m 앞에서 좌회전 전환
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, computeAt(100f, 100.0).mode)
        // 30km/h → 37.5m : 100m 앞은 직진, 30m 앞은 좌회전
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, computeAt(30f, 100.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, computeAt(30f, 30.0).mode)
        // 차선변경 유도도 속도별 (30km/h → 9초×30 = 76.5m)
        val lane = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "slight right", distToTurnM = 150.0, targetBearingDeg = 90f, headingDeg = 0f, speedKmh = 30f
        )
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, lane.mode)
        val laneNear = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "slight right", distToTurnM = 60.0, targetBearingDeg = 90f, headingDeg = 0f, speedKmh = 30f
        )
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, laneNear.mode)
    }

    @Test
    fun `1 차선 안내는 속도별 탄력 거리 안에서만 표시하고 글래스도 같은 정책을 쓴다`() {
        val idx = nav.indexOf("private fun laneTurnsInternal(")
        val body = nav.substring(idx, minOf(nav.length, idx + 1800))
        assertTrue(body.contains("ElasticDisplayPolicy.withinLaneRange(speedKmhForLane, turn.distanceM)"))
        assertTrue(nav.contains("val speedKmhForLane = if (lastSpeed > 0f) lastSpeed * 3.6 else Double.NaN"))
        val glassesPolicy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(glassesPolicy.contains("ElasticDisplayPolicy.withinLaneRange(speed, distToTurnM)"))
        val hudView = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(hudView.contains("HudRenderPolicy.tripleLaneVisible(state.laneTurns, effectiveStepDistance(), state.speed * 3.6f)"))
        assertTrue(hudView.contains("state.speed * 3.6f"))
    }

    // ── 2. 음성 방향 화살표 수정 표현 확대 ────────────────────────────────

    @Test
    fun `2 현위치 방향 화살표·안내 화살표 + 바꿀것·정정해·틀렸어 표현을 인식한다`() {
        assertEquals(FieldReportCommand.CorrectArDirection("right"), VoiceFieldReportParser.parse("현위치 방향 화살표 우회전으로 바꿀것"))
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("안내 화살표 좌회전으로 정정해"))
        assertEquals(FieldReportCommand.CorrectArDirection("straight"), VoiceFieldReportParser.parse("화살표 직진으로 수정해"))
        assertEquals(FieldReportCommand.CorrectArDirection("right"), VoiceFieldReportParser.parse("현위치 방향 화살표 우회전으로 틀렸어"))
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("안내 화살표 좌측으로 바꿀것"))
        assertEquals(FieldReportCommand.CorrectArDirection("straight"), VoiceFieldReportParser.parse("방향 화살표 직선으로 변경해"))
        // 방향이 없는 일반 말은 수정 명령이 아니다
        assertFalse(VoiceFieldReportParser.parse("우회전입니다") is FieldReportCommand.CorrectArDirection)
    }

    // ── 3·4. 폰 지도 탄력 Heading-Up + 마커/나침반 ───────────────────────

    @Test
    fun `3·4 폰 지도는 탄력 Heading-Up 회전을 쓰고 마커 회전각은 지도 회전각에서 계산한다`() {
        val updateStart = main.indexOf("private val navMapUpdateRunnable")
        val updateBody = main.substring(updateStart, minOf(main.length, updateStart + 3200))
        assertTrue(updateBody.contains("HeadingUpPolicy.elasticMapRotationDeg("))
        assertTrue(updateBody.contains("navMapView.setMapOrientation(navMapOrientationDeg.toFloat())"))
        assertTrue(updateBody.contains("HeadingUpPolicy.markerRotationDegForMap(navMapOrientationDeg).toFloat()"))
        // 예전 북쪽 고정 틱이 지도 회전을 0 으로 덮지 않는다
        val headingStart = main.indexOf("private val mapHeadingRunnable")
        val headingBody = main.substring(headingStart, minOf(main.length, headingStart + 900))
        assertFalse(headingBody.contains("setMapOrientation(0f)"))
        assertTrue(headingBody.contains("compassRotationDegForMap(navMapOrientationDeg)"))
        // 나침반 뷰
        assertTrue(mainXml.contains("android:id=\"@+id/navCompass\""))
        assertTrue(main.contains("navCompass = findViewById(R.id.navCompass)"))
        assertTrue(main.contains("navCompass?.rotation = com.rokid.hud.shared.guide.HeadingUpPolicy"))
    }

    // ── 6. GPS 정밀화 + 100m 전 사전 도착 안내 ────────────────────────────

    @Test
    fun `6 기지국·Wi-Fi(NETWORK) 위치를 차단하고 정확도 필터를 25m 로 강화한다`() {
        val filter = GpsFixFilter()
        // 첫 fix 가 network 제공자면 거부
        assertNull(filter.accept(GpsSample(37.5, 127.0, accuracyM = 15f, timeMs = 1_000L, provider = "network")))
        // GPS 제공자 20m 는 통과
        assertNotNull(filter.accept(GpsSample(37.5, 127.0, accuracyM = 20f, timeMs = 1_000L, provider = "gps")))
        // v6.0 P0-8: 정확도 기준 30m 통일 — 26m 는 통과(5초 정지 방지), 31m 는 거부
        assertNotNull(filter.accept(GpsSample(37.5001, 127.0, accuracyM = 26f, timeMs = 2_000L, provider = "gps")))
        assertNull(filter.accept(GpsSample(37.5002, 127.0, accuracyM = 31f, timeMs = 3_000L, provider = "gps")))
        assertTrue(filter.lastRejectedForAccuracy)
        // 30m 경계는 통과
        assertNotNull(filter.accept(GpsSample(37.5003, 127.0, accuracyM = 30f, timeMs = 4_000L, provider = "gps")))
        // 서비스 소스에 NETWORK_PROVIDER 위치 업데이트 요청·balanced 요청이 없다
        // (v6.4.1: GPS fix 가 한 번도 없을 때만 1회 getLastKnownLocation 폴백은 허용 — 정책 경유)
        assertFalse("PRIORITY_BALANCED_POWER_ACCURACY 제거", svc.contains("PRIORITY_BALANCED_POWER_ACCURACY"))
        assertFalse("NETWORK_PROVIDER 위치 요청 없음", svc.contains("requestLocationUpdates(\n                        android.location.LocationManager.NETWORK_PROVIDER"))
        assertEquals("NETWORK_PROVIDER 는 1회 초기 위치 조회만", 1,
            Regex("getLastKnownLocation\\(android\\.location\\.LocationManager\\.NETWORK_PROVIDER\\)").findAll(svc).count())
        assertTrue("NETWORK 폴백은 정책 경유", svc.contains("NetworkDepartureFallbackPolicy.canUseForDeparture("))
        assertTrue("NETWORK 제공자 차단", svc.contains("provider.contains(\"network\", ignoreCase = true)"))
        assertTrue("정확도 상한 30m 차단(도보 60m)", svc.contains("rawAcc > 30f") && svc.contains("MAX_ACCURACY_WALK_M"))
    }

    @Test
    fun `6 가속도·자이로 칼만 퓨전이 튀는 GPS를 부드럽게 만들고 센서로 예측한다`() {
        val k = SensorFusionKalman()
        val lat0 = 37.5; val lng0 = 127.0
        val mPerLat = 111_320.0
        val mPerLng = 111_320.0 * cos(Math.toRadians(lat0))
        // 10m/s 북쪽 주행, 동쪽으로 ±8m 튀는 GPS 10초
        var t = 1_000L
        var rawErrSum = 0.0
        var fusedErrSum = 0.0
        for (i in 0..10) {
            val trueNorth = i * 10.0
            val noisyEast = if (i % 2 == 0) 8.0 else -8.0
            val gpsLat = lat0 + trueNorth / mPerLat
            val gpsLng = lng0 + noisyEast / mPerLng
            val fused = k.updateGps(gpsLat, gpsLng, accuracyM = 10f, speedMps = 10f, bearingDeg = 0f, hasBearing = true, timeMs = t, provider = "gps")
            if (i >= 1) {
                rawErrSum += kotlin.math.abs(noisyEast)
                val northS = (fused[0] - lat0) * mPerLat
                val eastS = (fused[1] - lng0) * mPerLng
                fusedErrSum += kotlin.math.hypot(eastS, northS - trueNorth)
            }
            t += 1_000L
        }
        assertTrue("칼만 퓨전 오차($fusedErrSum)가 원시 GPS 오차($rawErrSum)보다 작아야 한다", fusedErrSum < rawErrSum * 0.7)
        // 센서 예측: 정지 상태에서 전방 가속도 2m/s² 를 1초 주면 북쪽으로 약 1m 이동
        val k2 = SensorFusionKalman()
        k2.updateGps(lat0, lng0, accuracyM = 5f, speedMps = 0f, bearingDeg = 0f, hasBearing = true, timeMs = 1_000L, provider = "gps")
        k2.updateImu(2f, 0f, 1_000L)
        k2.updateImu(2f, 0f, 2_000L)
        val state = k2.debugState() // x, y, vx, vy
        assertTrue("예측 북쪽 이동 ${state[1]}m", state[1] in 0.5..1.6)
        // 자이로 각속도로 속도 벡터가 돈다: 동쪽 10m/s 로 달리다 +90° 회전 -> 북쪽
        val k3 = SensorFusionKalman()
        k3.updateGps(lat0, lng0, accuracyM = 5f, speedMps = 10f, bearingDeg = 90f, hasBearing = true, timeMs = 1_000L, provider = "gps")
        k3.updateImu(0f, 0.5f, 1_000L)
        k3.updateImu(0f, 0.5f, 2_000L)
        val v = k3.debugState()
        assertTrue("북쪽 속도가 생긴다 vy=${v[3]}", v[3] > 1.0)
        // v6.0 P0-8: 나쁜 정확도는 보정하지 않고 IMU 적분값(표류 위치) 대신 원시 좌표를 그대로 돌려 보류한다
        val after = k3.updateGps(lat0 + 0.01, lng0 + 0.01, accuracyM = 80f, timeMs = 3_000L, provider = "gps")
        assertEquals(lat0 + 0.01, after[0], 1e-6)
        assertEquals(lng0 + 0.01, after[1], 1e-6)
    }

    @Test
    fun `6 경로선 스냅은 진행 방위와 반대인 평행 구간을 피한다`() {
        val lat0 = 37.5; val lng0 = 127.0
        val mPerLat = 111_320.0
        // 같은 위치를 지나는 왕복 경로: 0~100m 북쪽(올라가는 길) → 100~200m 남쪽(내려오는 길, 6m 옆)
        val route = listOf(
            Waypoint(lat0, lng0),
            Waypoint(lat0 + 100 / mPerLat, lng0),
            Waypoint(lat0 + 200 / mPerLat, lng0 + 6 / (111_320.0 * cos(Math.toRadians(lat0)))),
            Waypoint(lat0 + 100 / mPerLat, lng0 + 6 / (111_320.0 * cos(Math.toRadians(lat0))))
        )
        val snapper = RouteSnapper(route)
        // 50m 지점, 북쪽(0°) 진행 — 올라가는 구간에 붙어야 한다
        val north = snapper.snap(lat0 + 50 / mPerLat, lng0 + 2 / (111_320.0 * cos(Math.toRadians(lat0))), headingDeg = 0.0)
        assertNotNull(north)
        assertTrue("북쪽 진행은 1구간: ${north!!.segmentIndex}", north.segmentIndex == 0)
        // 50m 지점, 남쪽(180°) 진행 — 내려가는 구간(남쪽 방향)이어야 한다
        val snapper2 = RouteSnapper(route)
        val south = snapper2.snap(lat0 + 50 / mPerLat, lng0 + 4 / (111_320.0 * cos(Math.toRadians(lat0))), headingDeg = 180.0)
        assertNotNull(south)
        val bearing = south!!.tangentDeg
        assertTrue("남쪽 진행은 남쪽 구간(방위 160~200): $bearing", bearing > 150.0 || bearing < 10.0)
    }

    @Test
    fun `6 목적지 100m 전 사전 도착 안내를 한 번만 읽는다`() {
        assertEquals("약 100미터 앞입니다. 곧 목적지에 도착합니다.", ArrivalSpeechPolicy.preArrivalText(null))
        assertEquals("약 100미터 앞입니다. 곧 집에 도착합니다.", ArrivalSpeechPolicy.preArrivalText(HomeWorkSlot.HOME))
        assertEquals("약 100미터 앞입니다. 곧 회사에 도착합니다.", ArrivalSpeechPolicy.preArrivalText(HomeWorkSlot.WORK))
        assertTrue(ArrivalSpeechPolicy.shouldAnnouncePreArrival(100.0, null, false))
        assertTrue(ArrivalSpeechPolicy.shouldAnnouncePreArrival(60.0, null, false))
        assertFalse(ArrivalSpeechPolicy.shouldAnnouncePreArrival(100.1, null, false))
        // 이미 안내했거나 실제 도착 반경 안이면 안내하지 않는다
        assertFalse(ArrivalSpeechPolicy.shouldAnnouncePreArrival(80.0, null, true))
        // v6.2: 도착 반경 8m — 5m 는 도착 반경 안(사전 안내 안 함), 10m 는 사전 안내 대상
        assertFalse(ArrivalSpeechPolicy.shouldAnnouncePreArrival(5.0, null, false))
        // 내비 소스 계약
        assertTrue(nav.contains("ArrivalSpeechPolicy.shouldAnnouncePreArrival(distToDest, arrivalSlot, preArrivalAnnounced)"))
        assertTrue(nav.contains("private var preArrivalAnnounced = false"))
        assertTrue(svc.contains("SensorFusionKalman()"))
        assertTrue(svc.contains("startFusionSensors(sm)"))
    }

    // ── 7. 야외 주차장 완화 + 회전교차로 ──────────────────────────────────

    @Test
    fun `7 야외 평면 주차장에서는 회전 안내를 막지 않고 지하·다층 주차장만 막는다`() {
        // 야외 주차장(covered=false) + 정상 GPS → 두 번 연속이어도 차단하지 않는다
        val g = IndoorParkingGuard()
        repeat(3) {
            assertFalse(g.update(accuracyM = 8f, speedMps = 2.0f, parkingDistM = 10.0, parkingCovered = false))
        }
        assertFalse(g.isActive)
        // 야외 주차장이면 GPS 정확도가 조금 나빠도(40m) 실내로 판정하지 않는다
        repeat(3) { assertFalse(g.update(accuracyM = 40f, speedMps = 1.0f, parkingDistM = 10.0, parkingCovered = false)) }
        // 지하·다층 주차장(covered=true)·저속은 2회 확인 후 차단
        val g2 = IndoorParkingGuard()
        assertFalse(g2.update(accuracyM = 8f, speedMps = 2.0f, parkingDistM = 10.0, parkingCovered = true))
        assertTrue(g2.update(accuracyM = 8f, speedMps = 2.0f, parkingDistM = 10.0, parkingCovered = true))
        assertEquals("parking", g2.lastReason)
        // v6.1 N-05: 덮인 주차장이라도 **신규 진입**은 저속(≤6m/s) 또는 정확도 저하(>25m) 조건이 필요하다(g3 는 빠른 신규 진입 → 차단 안 함)
        val g3 = IndoorParkingGuard()
        repeat(3) { assertFalse(g3.update(accuracyM = 8f, speedMps = 6.5f, parkingDistM = 8.0, parkingCovered = true)) }
        // v6.0 P0-10 유지: 이미 실내 판정 중이면 출차 25~30km/h(6.5m/s)에서도 차단이 유지된다
        assertTrue(g2.update(accuracyM = 8f, speedMps = 6.5f, parkingDistM = 8.0, parkingCovered = true))
        assertEquals("parking", g2.lastReason)
    }

    @Test
    fun `7 OSM 주차장 태그로 지하·다층과 야외 평면을 구분한다`() {
        val body = """
            {"elements":[
              {"type":"way","id":11,"center":{"lat":37.50009,"lon":127.0},"tags":{"amenity":"parking","parking":"surface","name":"야외주차장"}},
              {"type":"way","id":12,"center":{"lat":37.50027,"lon":127.0},"tags":{"amenity":"parking","parking":"underground","name":"지하주차장"}}
            ]}
        """.trimIndent()
        val features = IndoorPlaceClient.parseFeatures(body, 37.5, 127.0)
        assertEquals(2, features.size)
        assertTrue(features.any { it.isParking && !it.coveredParking && it.name == "야외주차장" })
        assertTrue(features.any { it.isParking && it.coveredParking && it.name == "지하주차장" })
        // 37.5 에서는 야외(약 10m)가 지하(약 30m)보다 가깝다
        val nearOutdoor = IndoorPlaceClient.placeFromFeatures(features, 37.5, 127.0)!!
        assertEquals(10.0, nearOutdoor.parkingDistM, 2.5)
        assertFalse("가까운 주차장이 야외면 parkingCovered=false", nearOutdoor.parkingCovered)
    }

    @Test
    fun `7 TMAP·OSRM 회전교차로 안내를 회전교차로 maneuver 로 정규화한다`() {
        assertTrue(TmapClient.roundaboutHint("회전교차로에서 두 번째 출구로 나갑니다", 72))
        assertTrue(TmapClient.roundaboutHint("로터리 진입 후 우회전", 13))
        assertTrue(TmapClient.roundaboutHint("2번째 출구", 72))
        assertFalse(TmapClient.roundaboutHint("만수사거리 방면 우회전", 13))
        assertFalse(TmapClient.roundaboutHint("고속도로 진입", 101))
        val osrm = repoFile("$phoneSrc/OsrmClient.kt").readText()
        assertTrue(osrm.contains("type == \"roundabout\" || type == \"rotary\" || type == \"roundabout turn\" || type == \"exit roundabout\" || type == \"exit rotary\" -> \"roundabout\""))
    }

    // ── 8. 실시간 교통 ───────────────────────────────────────────────────

    @Test
    fun `8 TMAP 경로 응답의 실시간 교통(trafficInfo=Y)과 혼잡 구간·회전교차로를 파싱한다`() {
        val tmap = repoFile("$phoneSrc/TmapClient.kt").readText()
        assertTrue(tmap.contains("put(\"trafficInfo\", \"Y\")"))
        assertFalse(tmap.contains("put(\"trafficInfo\", \"0\")"))
        assertTrue(tmap.contains("cachedRoute(cacheKey, now)?.let { return it }"))
        assertTrue(tmap.contains("storeRoute(cacheKey, parsed, now)"))
        assertEquals(60_000L, TmapClient.ROUTE_CACHE_TTL_MS)
        // v6.0 P4-08: 캐시 키 좌표를 소수 5자리(약 1m)로 — 4.3m 다른 출발지가 같은 키로 묶이지 않는다
        val k1 = TmapClient.routeCacheKey(37.50001, 127.00001, 37.6, 127.1, TravelMode.DRIVING, emptyList(), "0")
        val k2 = TmapClient.routeCacheKey(37.50004, 127.00004, 37.6, 127.1, TravelMode.DRIVING, emptyList(), "0")
        val k3 = TmapClient.routeCacheKey(37.50001, 127.00001, 37.6, 127.1, TravelMode.WALKING, emptyList(), "0")
        assertFalse(k1 == k2)
        assertFalse(k1 == k3)

        val body = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.5]},
               "properties":{"index":0,"pointType":"S","turnType":200,"totalDistance":300,"totalTime":45,"totalFare":0}},
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.5],[127.0,37.501],[127.0,37.502]]},
               "traffic":[0,2,3,20],
               "properties":{"index":1,"lineIndex":1,"distance":204,"time":30,"name":"테스트로","roadType":"일반도로"}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.502]},
               "properties":{"index":2,"pointType":"N","turnType":72,"description":"회전교차로 두 번째 출구"}},
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.502],[127.0,37.503]]},
               "traffic":[0,1,4,12],
               "properties":{"index":3,"lineIndex":2,"distance":96,"time":0,"name":"테스트로","roadType":"일반도로"}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.503]},
               "properties":{"index":4,"pointType":"E","turnType":201,"description":""}}
            ]}
        """.trimIndent()
        val route = TmapClient.parseGeoJson(body, TravelMode.DRIVING)
        assertEquals(300.0, route.totalDistance, 1e-6)
        assertEquals(45.0, route.totalDuration, 1e-6)
        assertEquals("0-1:3,2-2:4", route.trafficRanges)
        // 혼잡 구간 디코딩
        val spans = TrafficInfoPolicy.congestedSpans(route.trafficRanges, (route.waypoints.size - 1).coerceAtLeast(0))
        assertEquals(2, spans.size)
        assertEquals(3, spans[0].level)
        assertEquals(4, spans[1].level)
        // 회전교차로 안내가 maneuver="roundabout" 으로
        assertTrue(route.steps.any { it.maneuver == "roundabout" })
        // time 이 0 인 구간은 교통 속도(12km/h)로 소요 시간을 채운다(96m / 3.33m/s ≈ 28.8s)
        val lineStep = route.steps.firstOrNull { it.maneuver == "roundabout" }
        assertNotNull(lineStep)
        assertTrue("교통 속도 기반 소요시간 ${lineStep!!.duration}", lineStep.duration > 20.0)
        // 교통 문자열이 "[0, 1, 2, 40]" 문자열로 오는 경우도 파싱
        val strBody = body.replace("\"traffic\":[0,2,3,20]", "\"traffic\":\"[0, 2, 2, 40]\"")
        val route2 = TmapClient.parseGeoJson(strBody, TravelMode.DRIVING)
        assertTrue(route2.trafficRanges.contains(":2"))
    }

    @Test
    fun `8 폰 지도는 교통 혼잡 구간을 색으로 덧그리고 글래스는 trafficRanges 를 받는다`() {
        assertTrue(main.contains("TrafficInfoPolicy.congestedSpans(trafficStr, segCount)"))
        assertTrue(main.contains("TrafficInfoPolicy.phoneColor(ts.level)"))
        assertTrue(svc.contains("lastTrafficRanges = trafficRanges"))
        val glassesState = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        val glassesBt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        val glassesView = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(glassesState.contains("val trafficRanges: String = \"\""))
        assertTrue(glassesBt.contains("trafficRanges = parsed.msg.trafficRanges"))
        assertTrue(glassesView.contains("TrafficInfoPolicy.decodeRanges(state.trafficRanges, wps.size - 1)"))
    }

    // ── 9. 지자체 신호등 자동 전환 ────────────────────────────────────────

    @Test
    fun `9 위치 기반으로 서울 실시간·인천 TOD·미개방 지역을 자동 전환한다`() {
        assertEquals(SignalRegion.SEOUL, SignalProviderRouter.regionFor(37.55, 126.98))
        assertEquals(SignalRegion.INCHEON, SignalProviderRouter.regionFor(37.45, 126.65))
        assertEquals(SignalRegion.UNSUPPORTED, SignalProviderRouter.regionFor(36.5, 127.5))
        assertEquals(SignalRegion.UNSUPPORTED, SignalProviderRouter.regionFor(0.0, 0.0))
        assertTrue(SignalProviderRouter.sourceAllowedInRegion("seoul", SignalRegion.SEOUL))
        assertFalse(SignalProviderRouter.sourceAllowedInRegion("seoul", SignalRegion.INCHEON))
        assertFalse(SignalProviderRouter.sourceAllowedInRegion("incheon_tod", SignalRegion.SEOUL))
        assertTrue(SignalProviderRouter.sourceAllowedInRegion("incheon_tod", SignalRegion.INCHEON))
        assertFalse(SignalProviderRouter.sourceAllowedInRegion("seoul", SignalRegion.UNSUPPORTED))
        // 출처 라벨 일치
        assertEquals("서울 T Data 실시간", SignalProviderRouter.providerLabel(SignalRegion.SEOUL))
        assertEquals("인천 경찰청 TOD 계획표 추정", SignalProviderRouter.providerLabel(SignalRegion.INCHEON))
        assertEquals("", SignalProviderRouter.providerLabel(SignalRegion.UNSUPPORTED))
        assertEquals(
            com.rokid.hud.shared.guide.SignalDisplayPolicy.sourceLabel("seoul", false),
            SignalProviderRouter.providerLabel(SignalRegion.SEOUL)
        )
        assertEquals(
            com.rokid.hud.shared.guide.SignalDisplayPolicy.sourceLabel("incheon_tod", true),
            SignalProviderRouter.providerLabel(SignalRegion.INCHEON)
        )
    }

    @Test
    fun `9 다른 지역·미개방 지역의 신호는 잔상 없이 즉시 숨긴다`() {
        TrafficSignalClient.clearCachesForTests()
        try {
            val now = System.currentTimeMillis()
            val seoul = SignalReading("green", 12, "직진", estimated = false, source = "seoul")
            val incheon = SignalReading("tod", 20, "3현시", estimated = true, source = "incheon_tod")
            // 서울에서 받은 실시간 신호
            TrafficSignalClient.putReadingForTests(seoul, now, SignalRegion.SEOUL)
            assertNotNull(TrafficSignalClient.latest(now + 100))
            // 미개방 지역으로 넘어가면 서울 신호는 숨김
            TrafficSignalClient.putReadingForTests(seoul, now, SignalRegion.UNSUPPORTED)
            assertNull(TrafficSignalClient.latest(now + 100))
            // 인천으로 넘어가도 서울 신호는 숨김
            TrafficSignalClient.putReadingForTests(seoul, now, SignalRegion.INCHEON)
            assertNull(TrafficSignalClient.latest(now + 100))
            // 인천 TOD 추정은 인천에서만 표시(추정 표시 유지)
            TrafficSignalClient.putReadingForTests(incheon, now, SignalRegion.INCHEON)
            val shown = TrafficSignalClient.latest(now + 100)
            assertNotNull(shown)
            assertTrue(shown!!.estimated)
            assertTrue(shown.badgeText().contains("추정"))
            // 서울로 돌아오면 인천 TOD 는 숨김
            TrafficSignalClient.putReadingForTests(incheon, now, SignalRegion.SEOUL)
            assertNull(TrafficSignalClient.latest(now + 100))
            // 오래된 신호도 숨김
            TrafficSignalClient.putReadingForTests(seoul, now, SignalRegion.SEOUL)
            assertNull(TrafficSignalClient.latest(now + 20_000L))
        } finally {
            TrafficSignalClient.clearCachesForTests()
        }
        val source = repoFile("$phoneSrc/TrafficSignalClient.kt").readText()
        assertTrue(source.contains("val region = SignalProviderRouter.regionFor(lat, lng)"))
        assertTrue(source.contains("if (region != lastRegion)"))
        assertTrue(source.contains("clearLatestForRegion(SignalRegion.SEOUL)"))
        assertTrue(source.contains("clearLatestForRegion(SignalRegion.INCHEON)"))
    }

    // ── 10. API 패널 hint 잘림 해결 ───────────────────────────────────────

    @Test
    fun `10 API 키 입력줄은 라벨을 위로 분리하고 기존 ID·보기·복사·마스킹을 유지한다`() {
        val ids = listOf(
            "etTmapKey", "etKakaoKey", "etOdsayKey", "etGoogleKey", "etNaverId", "etNaverSecret",
            "etDataGoKrKey", "etSeoulSubwayKey", "etSeoulTDataKey", "etSeoulSignalItstId", "etPoliceSignalKey",
            "etFeedbackToken"
        )
        for (id in ids) {
            assertTrue("EditText $id", apiXml.contains("android:id=\"@+id/$id\""))
            assertTrue("보기 버튼 $id", apiXml.contains("android:id=\"@+id/btnToggle_$id\""))
            assertTrue("복사 버튼 $id", apiXml.contains("android:id=\"@+id/btnCopy_$id\""))
        }
        // 11개 키 입력줄의 hint 는 짧게, 설명은 위 라벨 TextView 로 옮겼다
        assertTrue(apiXml.contains("android:hint=\"값 입력\""))
        // v6.2: 음성 피드백 토큰 입력줄 추가(11 → 12)
        assertEquals(12, Regex("android:hint=\"값 입력\"").findAll(apiXml).count())
        assertTrue(apiXml.contains("android:id=\"@+id/etFeedbackRepo\""))
        assertTrue(apiXml.contains("android:text=\"TMAP appKey (한국 차량·도보·대중교통)\""))
        assertTrue(apiXml.contains("android:textColor=\"#A5D6A7\""))
        // 다른 ID·후원·저장 버튼 유지
        assertTrue(apiXml.contains("android:id=\"@+id/etSponsorUrl\""))
        assertTrue(apiXml.contains("android:id=\"@+id/spinnerRoutingProvider\""))
        assertTrue(main.contains("btnSaveApiKeys"))
        assertTrue(main.contains("wireApiKeyRevealAndCopy"))
        assertTrue(main.contains("PasswordTransformationMethod"))
        // 스폰서 링크 기본값 유지
        assertTrue(repoFile("$phoneSrc/RouteApiSettings.kt").readText().contains("https://qr.kakaopay.com/281006011000037244641399"))
    }
}
