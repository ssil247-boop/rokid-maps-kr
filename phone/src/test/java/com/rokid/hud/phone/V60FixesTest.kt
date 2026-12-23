package com.rokid.hud.phone

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos

/** v6.0 폰 회귀 테스트 — P0/P1 핵심 버그 재발 방지(1~7차 시뮬레이션 지적 항목). */
class V60FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    // ── P0-1: 도착 2중 게이트 ────────────────────────────────────────────────
    @Test
    fun `v6_2 P0_1 일반 목적지는 8m + 경로끝 12m + 정지(1_2m_s) 1_5초 유지여야 도착이다`() {
        val t = ArrivalGatePolicy.Tracker()
        // 핀 9m(>8m) → 아직 아님
        assertFalse(t.onFix(9.0, 5.0, 1.0, false, true, timeMs = 1_000L))
        // 8m·경로끝 5m·정지(1.0m/s) 1틱 차 → 아직
        assertFalse(t.onFix(8.0, 5.0, 1.0, false, true, timeMs = 1_100L))
        // 2틱째(1초 뒤) → 틱은 찼지만 1.5초 유지 전이라 아직
        assertFalse(t.onFix(8.0, 5.0, 1.0, false, true, timeMs = 2_100L))
        // 1.5초 이상 유지 → 도착 확정
        assertTrue(t.onFix(8.0, 5.0, 1.0, false, true, timeMs = 2_700L))

        // 통과(빠른 속도 15m/s)는 반복해도 도착 아님
        val fast = ArrivalGatePolicy.Tracker()
        repeat(5) { assertFalse(fast.onFix(8.0, 5.0, 15.0, false, true)) }
        // 경로 끝이 아직 멀면(40m > 12m) 핀 8m 여도 아님
        val routeEnd = ArrivalGatePolicy.Tracker()
        repeat(4) { assertFalse(routeEnd.onFix(8.0, 40.0, 1.0, false, true)) }
        // 마지막 스텝 부근이 아니면 아님
        val stepFar = ArrivalGatePolicy.Tracker()
        repeat(4) { assertFalse(stepFar.onFix(8.0, 5.0, 1.0, false, stepNearEnd = false)) }
    }

    @Test
    fun `P0_1 집과 회사는 60m + 정차 2틱이고 65m 는 아니다`() {
        val t = ArrivalGatePolicy.Tracker()
        assertFalse(t.onFix(65.0, 60.0, 1.0, true, true))
        assertFalse(t.onFix(55.0, 50.0, 1.0, true, true))
        assertTrue(t.onFix(55.0, 50.0, 1.0, true, true))
        // 집·회사 정차 기준(1.5m/s)보다 빠르면(3m/s) 도착 아님
        val fast = ArrivalGatePolicy.Tracker()
        repeat(4) { assertFalse(fast.onFix(55.0, 50.0, 3.0, true, true)) }
        // 비현실적 속도(점프)는 무시
        val jump = ArrivalGatePolicy.Tracker()
        assertFalse(jump.onFix(10.0, 5.0, 100.0, false, true))
    }

    @Test
    fun `P0_1 도착 반경 상수와 강제 5초 자동종료 제거가 배선돼 있다`() {
        // v6.2: 일반 도착 반경 15m → 8m
        assertEquals(8.0, ArrivalSpeechPolicy.DEFAULT_ARRIVAL_RADIUS_M, 1e-9)
        assertEquals(60.0, ArrivalSpeechPolicy.HOME_WORK_ARRIVAL_RADIUS_M, 1e-9)
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("if (reason == AutoExitOnArrivalPolicy.REASON_SELF_NAV) return"))
        assertFalse(svc.contains("maybeStartAutoExit(AutoExitOnArrivalPolicy.REASON_SELF_NAV)"))
    }

    // ── P0-2/3/4/5/6/7/8/9: HudStreamingService·GPS ─────────────────────────
    @Test
    fun `P0_2 스쿨존 잔류를 막고 P0_3 카메라 slope 를 삭제했다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertFalse("slope 0.28 사용 잔존", svc.contains("forward * CAMERA_LATERAL_SLOPE"))
        assertTrue(svc.contains("private const val CAMERA_AHEAD_HALF_ANGLE_DEG = 30.0"))
        // tracker 가 null 이면 inSchoolZone=false 로 동기화
        assertTrue(svc.contains("if (st == null) {"))
        assertTrue(svc.contains("inSchoolZone = false"))
    }

    @Test
    fun `P0_5 hasSpeed 가 없으면 -1f 를 넘기고 P0_7 시간축은 elapsedRealtime 이다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("val speedForNav = if (loc.hasSpeed()) loc.speed else -1f"))
        assertTrue(svc.contains("StateMessage(outLat, outLng, displayBearing, speedForNav, loc.accuracy,"))
        assertTrue(svc.contains("loc.elapsedRealtimeNanos / 1_000_000L"))
        assertTrue(svc.contains("android.os.SystemClock.elapsedRealtime()"))
    }

    @Test
    fun `P0_8 정확도 30m 통일과 P0_9 첫 fix 게이트`() {
        val filter = GpsFixFilter()
        // 첫 fix 도 80m 는 거부
        assertNull(filter.accept(GpsSample(37.5, 127.0, accuracyM = 80f, timeMs = 1_000L, provider = "gps")))
        assertTrue(filter.lastRejectedForAccuracy)
        // 30m 이하 첫 fix 수용
        assertNotNull(filter.accept(GpsSample(37.5, 127.0, accuracyM = 28f, timeMs = 2_000L, provider = "gps")))
        assertEquals(30f, GpsFixFilter.MAX_ACCURACY_M, 1e-6f)
        // 서비스 프리필터도 30m
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("rawAcc > 30f"))
        assertFalse(svc.contains("rawAcc > 35f"))
    }

    @Test
    fun `P0_6 5_4kmh 미만 서행에서도 이동 게이트가 열린다`() {
        // 1.4m/s(5.04km/h, 기존 1.5m/s 미만) 서행 — 25m 이상 이동하면 열린다
        val gate = GpsMovementGate()
        val lat0 = 37.5
        var lat = lat0
        var opened = false
        gate.anchor(lat0, 127.0)
        for (i in 1..25) {
            lat = lat0 + (i * 1.4) / 111_320.0
            if (gate.onFix(lat, 127.0, 1.4f)) { opened = true; break }
        }
        assertTrue("서행 25m 이동 후 게이트가 열려야 한다", opened)
        // 0.2m/s 정지 흔들림은 열지 않는다
        val still = GpsMovementGate()
        still.anchor(lat0, 127.0)
        var openedStill = false
        for (i in 1..40) {
            val la = lat0 + (i * 0.2) / 111_320.0
            if (still.onFix(la, 127.0, 0.2f)) { openedStill = true; break }
        }
        assertFalse("정지 흔들림으로는 열리지 않는다", openedStill)
    }

    @Test
    fun `P2_01 터널 장시간 공백은 vdt1_5 로 탐색하고 1초 급점프는 막는다`() {
        val lat0 = 37.5
        val mPerLat = 111_320.0
        val route = (0..20).map { com.rokid.hud.shared.protocol.Waypoint(lat0 + it * 100.0 / mPerLat, 127.0) }
        val matcher = GpsMapMatcher()
        matcher.setRoute(route)
        val first = matcher.onFix(GpsSample(lat0 + 100.0 / mPerLat, 127.0, accuracyM = 5f, speedMps = 27.8f, timeMs = 1_000L, provider = "gps"))
        assertNotNull(first)
        // 30초 공백 후 833m 앞(100km/h) — v·dt·1.5 = 1251m 탐색 허용, 이탈 판정 보류
        val afterGap = matcher.onFix(GpsSample(lat0 + 930.0 / mPerLat, 127.0, accuracyM = 5f, speedMps = 27.8f, timeMs = 31_000L, provider = "gps"))!!
        assertTrue("공백 후 progress=${afterGap.progressM}", afterGap.progressM > 700.0)
        assertFalse("공백 직후 첫 fix 는 이탈 보류", afterGap.offRoute)

        // 짧은 간격 1초에 500m 점프 — 필터에 걸리거나 좁은 탐색으로 차단
        val m2 = GpsMapMatcher()
        m2.setRoute(route)
        m2.onFix(GpsSample(lat0 + 100.0 / mPerLat, 127.0, accuracyM = 5f, speedMps = 10f, timeMs = 1_000L, provider = "gps"))
        val jump = m2.onFix(GpsSample(lat0 + 600.0 / mPerLat, 127.0, accuracyM = 5f, speedMps = 10f, timeMs = 2_000L, provider = "gps"))
        assertTrue("1초 500m 급점프는 수용되지 않아야 한다", jump == null || jump.progressM < 300.0)
    }

    // ── B5-01/B5-03: CrashRecorder ───────────────────────────────────────────
    private class FakeCtx(private val dir: File) : android.content.ContextWrapper(null) {
        override fun getFilesDir(): File = dir
        override fun getApplicationContext(): android.content.Context = this
    }

    @Test
    fun `B5_01 크래시 기록이 빈 파일과 줄바꿈 끝 파일에서도 누적된다`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "v60-crash-${System.nanoTime()}").apply { mkdirs() }
        val ctx = FakeCtx(dir)
        CrashRecorder.clear(ctx)
        CrashRecorder.append(ctx, "t1", RuntimeException("first"))
        val one = CrashRecorder.read(ctx)
        assertTrue("1회 기록이 비면 안 된다", one.contains("first"))
        CrashRecorder.append(ctx, "t2", RuntimeException("second"))
        val two = CrashRecorder.read(ctx)
        assertTrue(two.contains("first"))
        assertTrue(two.contains("second"))
        assertTrue(two.endsWith("\n"))
        dir.deleteRecursively()
    }

    @Test
    fun `B5_03 trimToMax 는 UTF-8 바이트 한도를 지키고 한글을 깨지 않는다`() {
        val text = "═══ header\n" + "한".repeat(40_000)
        val out = CrashRecorder.trimToMax(text, maxBytes = 4_000)
        val bytes = out.toByteArray(Charsets.UTF_8).size
        assertTrue("바이트 $bytes", bytes <= 4_000)
        // 깨진 문자가 없어야 한다
        assertEquals(out, String(out.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertFalse(out.contains('\uFFFD'))
    }

    // ── W1-04/05/07/08: ODsay 도보 좌표·차선 객체·역 누락 ────────────────────
    @Test
    fun `W1_04 ODsay 도보 구간 좌표 누락을 앞뒤 구간으로 잇는다`() {
        val body = """
            {"result":{"path":[{"info":{"totalDistance":1200,"totalTime":12,"payment":1400},"subPath":[
              {"trafficType":3,"distance":300,"sectionTime":4},
              {"trafficType":1,"distance":600,"sectionTime":5,
               "startX":"126.97","startY":"37.555","endX":"126.95","endY":"37.54",
               "startName":"서울역","endName":"시청","stationCount":2,"way":"인천",
               "lane":{"name":"수도권 1호선"},
               "passStopList":{"stations":[
                 {"index":1,"stationName":"서울역","x":"126.97","y":"37.555"},
                 {"index":2,"stationName":"시청","x":"","y":""},
                 {"index":3,"stationName":"종각","x":"126.98","y":"37.57"}]}},
              {"trafficType":3,"distance":300,"sectionTime":3}
            ]}]}}
        """.trimIndent()
        val m = OdsayTransitClient::class.java.getDeclaredMethod(
            "parseRoutes", String::class.java,
            Double::class.javaPrimitiveType, Double::class.javaPrimitiveType,
            Double::class.javaPrimitiveType, Double::class.javaPrimitiveType
        )
        m.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val list = m.invoke(OdsayTransitClient, body, 37.57, 126.99, 37.56, 126.98) as List<RouteResult>
        assertEquals(1, list.size)
        val r = list[0]
        val firstWalk = r.steps.first()
        assertEquals("WALK", firstWalk.transitType)
        assertEquals(37.56, firstWalk.locationLat, 1e-4)
        assertEquals(126.98, firstWalk.locationLng, 1e-4)
        assertEquals(37.555, firstWalk.walkEndLat, 1e-4)
        assertEquals(126.97, firstWalk.walkEndLng, 1e-4)
        val ride = r.steps.first { it.transitType == "SUBWAY" }
        assertEquals("수도권 1호선", ride.transitLine) // W1-07 lane 객체
        assertEquals(3, ride.transitStops.size) // W1-08 좌표 없는 역도 목록 유지
        // 목적지: 마지막 스텝과 마지막 웨이포인트가 하차역이 아니라 목적지
        val arrive = r.steps.last()
        assertEquals(37.57, arrive.locationLat, 1e-4)
        assertEquals(126.99, arrive.locationLng, 1e-4)
        assertEquals(37.57, r.waypoints.last().latitude, 1e-4)
        assertEquals(126.99, r.waypoints.last().longitude, 1e-4)
    }

    // ── W1-09: 서울 지하철 방향 대조 ─────────────────────────────────────────
    @Test
    fun `W1_09 서울 지하철 도착은 상하행과 행선지를 대조해 고른다`() {
        val up = JSONObject("""{"subwayId":"1001","updnLine":"상행","bstatnNm":"서울역","arvlMsg2":"2분 후"}""")
        val down = JSONObject("""{"subwayId":"1001","updnLine":"하행","bstatnNm":"인천","arvlMsg2":"6분 후"}""")
        val byDest = PublicTransitArrivalClient.chooseSubwayCandidate(listOf(up, down), "1", "인천")
        assertEquals("인천", byDest.optString("bstatnNm"))
        val byUpdn = PublicTransitArrivalClient.chooseSubwayCandidate(listOf(down, up), "1", "상행")
        assertEquals("상행", byUpdn.optString("updnLine"))
        // 방향이 없으면 기존처럼 첫 후보
        assertEquals("서울역", PublicTransitArrivalClient.chooseSubwayCandidate(listOf(up, down), "1", "").optString("bstatnNm"))
    }

    // ── 사용자 지시 #1/#5 · P5-11/12: 음성 파서 ──────────────────────────────
    @Test
    fun `사용자 지시 화살표 음성은 수정 동사 없이도 인식한다`() {
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("화살표 안내 좌회전"))
        assertEquals(FieldReportCommand.CorrectArDirection("straight"), VoiceFieldReportParser.parse("증강현실 화살표 직진"))
        assertEquals(FieldReportCommand.CorrectArDirection("right"), VoiceFieldReportParser.parse("SR 화살표 우회전"))
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("AR 화살표 좌회전"))
        // 유턴은 거부
        assertTrue(VoiceFieldReportParser.parse("유턴으로 바꿔") is FieldReportCommand.Unknown)
    }

    @Test
    fun `사용자 지시 차선별 다른 방향 화살표를 한 번에 교정한다`() {
        val cmd = VoiceFieldReportParser.parse("1,2차선 좌회전 3,4차선 우회전")
        assertTrue("cmd=$cmd", cmd is FieldReportCommand.CorrectLanePatterns)
        val segs = (cmd as FieldReportCommand.CorrectLanePatterns).segments
        assertEquals(listOf(1, 2), segs[0].first)
        assertEquals("L", segs[0].second)
        assertEquals(listOf(3, 4), segs[1].first)
        assertEquals("R", segs[1].second)
    }

    @Test
    fun `L5_03 P5_11 P5_12 전각 숫자와 부정어 유턴 취소해를 처리한다`() {
        assertEquals(FieldReportCommand.SetSpeedLimit(50), VoiceFieldReportParser.parse("제한속도 ５０"))
        assertEquals(FieldReportCommand.SetElderlyZone(true), VoiceFieldReportParser.parse("어린이보호구역 아니고 노인보호구역이야"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 아냐"))
        assertTrue(VoiceFieldReportParser.parse("제한속도 170킬로 수정") is FieldReportCommand.Unknown)
        assertEquals(FieldReportCommand.CancelNavigation, VoiceFieldReportParser.parse("취소해"))
        val nfd = java.text.Normalizer.normalize("안내취소", java.text.Normalizer.Form.NFD)
        assertEquals(FieldReportCommand.CancelNavigation, VoiceFieldReportParser.parse(nfd))
    }

    // ── H1-07 · P5-02/03 · P5-09 · S1 · Tmap ─────────────────────────────────
    @Test
    fun `H1_07 도시고속화도로와 구간단속의 70kmh 제한이 100으로 덮이지 않는다`() {
        assertEquals(70, HighwayClassifier.effectiveSpeedLimitKmh(70, RoadClass.HIGHWAY))
        assertEquals(100, HighwayClassifier.effectiveSpeedLimitKmh(50, RoadClass.HIGHWAY))
        assertEquals(100, HighwayClassifier.effectiveSpeedLimitKmh(-1, RoadClass.HIGHWAY))
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        // v0.70 (SC-04): 보호구역 30 이 구간단속에 덮이지 않도록 !inSchoolZone 조건이 붙는다
        assertTrue(svc.contains("if (driving && sectionTracker.isActive && sectionLimitKmh > 0 && !inSchoolZone) speedLimit = sectionLimitKmh"))
    }

    @Test
    fun `P5_02 P5_03 NaN ETA 와 거리 문구는 예외 없이 미상으로 처리한다`() {
        assertEquals(-1, EtaEstimator.remainingEtaMinutes(
            listOf(EtaEstimator.StepSpan(100.0, 10.0), EtaEstimator.StepSpan(200.0, 20.0)), 0, Double.NaN, 10.0))
        assertEquals(-1, EtaEstimator.remainingEtaMinutes(
            listOf(EtaEstimator.StepSpan(Double.NaN, Double.NaN)), 0, 10.0, Double.NaN))
        assertEquals("", V53HighwayGuidancePolicy.distancePhrase(Double.NaN))
        assertEquals("", StructureAdvancePolicy.distancePhrase(Double.NaN))
        assertEquals("", StepVoiceRules.advanceDistancePhrase(Double.NaN))
    }

    @Test
    fun `P5_09 OSM maxspeed 시간조건 문자열을 속도로 오인하지 않는다`() {
        // v6.2 P1-A3: 시각 조건은 시각을 모르면 종일 적용하지 않고, 시각이 있으면 창 안에서만 적용한다
        assertEquals(-1, parseMaxspeed("60 @ (09:00-18:00)"))
        assertEquals(60, parseMaxspeedAt("60 @ (09:00-18:00)", 10))
        assertEquals(-1, parseMaxspeedAt("60 @ (09:00-18:00)", 20))
        assertEquals(50, parseMaxspeedAt("50 @ (22:00-06:00)", 23))
        assertEquals(-1, parseMaxspeedAt("50 @ (22:00-06:00)", 12))
        assertEquals(50, parseMaxspeed("KR:urban"))
        assertEquals(30, parseMaxspeed("KR:zone30"))
        assertEquals(-1, parseMaxspeed("none"))
    }

    @Test
    fun `S1_04 S1_01 콤마 가격과 Kakao NaN 좌표를 방어한다`() {
        val fuelBody = """{"RESULT":{"OIL":[
          {"OS_NM":"SK행복주유소","PRICE":"1,650","DISTANCE":"1,200"},
          {"OS_NM":"GS주유소","PRICE":"1700","DISTANCE":"800"},
          {"OS_NM":"제로주유소","PRICE":"0","DISTANCE":"100"}
        ]}}"""
        val stations = FuelStationClient.parseOpinetPrices(fuelBody, FuelKind.GASOLINE)
        assertEquals(2, stations.size)
        assertTrue(stations.any { it.name == "SK행복주유소" && it.priceWon == 1650 })
        val kakao = """{"documents":[
          {"place_name":"NaN장소","y":"NaN","x":"127.0"},
          {"place_name":"제로장소","y":"0","x":"0"},
          {"place_name":"정상장소","y":"37.5","x":"127.0","address_name":"인천"}
        ]}"""
        val results = KakaoLocalClient.parse(kakao)
        assertEquals(1, results.size)
        assertEquals("정상장소", results[0].displayName.substringBefore(","))
    }

    @Test
    fun `H1_05 카메라 키는 유형과 구간위치 방향을 포함한다`() {
        val a = SpeedCamera(37.5, 127.0, 60, typeMask = SpeedCamera.TYPE_SPEED)
        val b = SpeedCamera(37.5, 127.0, 60, typeMask = SpeedCamera.TYPE_SECTION, sectionPos = SpeedCamera.SECTION_END)
        assertFalse("같은 좌표 일반·구간종점 키 충돌", a.key == b.key)
    }

    // ── P0-10: 주차장 가드 ───────────────────────────────────────────────────
    @Test
    fun `P0_10 덮인 주차장은 진입 저속에서 차단하고 진출입로 단어도 막는다`() {
        val g = IndoorParkingGuard()
        // v6.1 N-05: 신규 진입은 저속(≤6m/s)에서만 인정한다
        assertFalse(g.update(accuracyM = 8f, speedMps = 5f, parkingDistM = 65.0, parkingCovered = true))
        assertTrue(g.update(accuracyM = 8f, speedMps = 5f, parkingDistM = 65.0, parkingCovered = true))
        assertEquals("parking", g.lastReason)
        assertTrue(g.shouldBlockSpeech("갈림길입니다."))
        assertTrue(g.shouldBlockSpeech("주차장 진입로입니다."))
        assertTrue(g.shouldBlockSpeech("진출하세요."))
        // v6.1 N-05: 50km/h(13.9m/s) 본선에서 65m 밖 덮인 주차장은 신규 진입 차단하지 않는다
        val fast = IndoorParkingGuard()
        repeat(5) { assertFalse(fast.update(accuracyM = 8f, speedMps = 13.9f, parkingDistM = 65.0, parkingCovered = true)) }
        // 이미 실내 판정 중이면 출차 25~30km/h 에서도 유지된다
        assertTrue(g.update(accuracyM = 8f, speedMps = 8.5f, parkingDistM = 8.0, parkingCovered = true))
        assertEquals("parking", g.lastReason)
        // 야외(covered=false)는 기존처럼 빠른 속도에서 차단 안 함
        val outdoor = IndoorParkingGuard()
        repeat(3) { assertFalse(outdoor.update(accuracyM = 8f, speedMps = 8f, parkingDistM = 10.0, parkingCovered = false)) }
    }

    // ── S4-01 · R7-01 · O6/U6 · 2단계: 소스 계약 ─────────────────────────────
    @Test
    fun `S4_01 BT SPP 는 본드 기기만 수용하고 보안 소켓을 우선한다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("private fun isTrustedGlassesClient("))
        assertTrue(svc.contains("BluetoothDevice.BOND_BONDED"))
        assertTrue(svc.contains("listenUsingRfcommWithServiceRecord"))
        val standby = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BtStandbyService.kt").readText()
        assertTrue(standby.contains("BOND_BONDED"))
        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(client.contains("createRfcommSocketToServiceRecord(SPP_UUID)"))
    }

    @Test
    fun `R7_01 Android16 Back 콜백이 등록돼 있다`() {
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("OnBackPressedCallback(true)"))
        assertTrue(main.contains("onBackPressedDispatcher.addCallback(this, backCb)"))
    }

    @Test
    fun `O6_01 타일 캐시는 바이트 단위 40MB 이고 O6_02 pending 이 만료된다`() {
        val tm = repoFile("glasses/src/main/java/com/rokid/hud/glasses/TileManager.kt").readText()
        assertTrue(tm.contains("override fun sizeOf(key: String, value: Bitmap) = value.byteCount.coerceAtLeast(1)"))
        assertTrue(tm.contains("PENDING_TTL_MS"))
        assertTrue(tm.contains("fun clearPending()"))
        // U6-01: SHA 검증(apk_result ok=true) 후에만 버전 기록
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("if (parsed.msg.ok) {"))
        assertTrue(svc.contains("pendingPushedGlassesCode = code"))
        // U6-02: 청크 index 검증
        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(client.contains("parsed.msg.index != apkReceivedChunks"))
    }

    @Test
    fun `R5_01 지나온 경유지 소거와 R5_02 오류 gen 검사가 배선돼 있다`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("private fun prunePassedWaypoints()"))
        assertTrue(nav.contains("mainHandler.post { if (gen == routeGen) callback.onNavigationError("))
        assertTrue(nav.contains("lastRerouteTime = 0L"))
    }

    @Test
    fun `2단계 State 300ms 스로틀과 TTS 만료 중복제거가 배선돼 있다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("nowMs - lastStateBroadcastMs in 0 until 300L"))
        assertTrue(svc.contains("HudAdaptivePolicy.TtsGate()"))
        // v6.2 S-06: 20 보호구역 등 실제 해석된 제한속도를 안내 문구에 넣는다
        assertTrue(svc.contains("잠시 후 제한속도 \${zoneLimit}킬로 보호구역입니다."))
    }
}
