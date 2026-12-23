package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import com.rokid.hud.shared.guide.TrafficInfoPolicy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v6.1 회귀 테스트 — v6.0 회귀 시뮬레이션 신규 결함 N-01~N-20 재발 방지
 * (도착 게이트 3차 보강 · 차선 강조 원 방향 분리 · 구간단속 방향 일치 · 주차장 가드 2단 · 코치·TTS·캐시 등).
 */
class V61FixesTest {

    private val mLat = 111_320.0

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val svcSrc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }

    /** Kotlin 함수 본문을 중괄호 균형으로 잘라 낸다(정적 배선 확인용). */
    private fun fnBlock(src: String, signature: String): String {
        val start = src.indexOf(signature)
        if (start < 0) return ""
        val brace = src.indexOf('{', start)
        if (brace < 0) return ""
        var depth = 0
        var i = brace
        while (i < src.length) {
            when (src[i]) {
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return src.substring(start, i + 1) }
            }
            i++
        }
        return src.substring(start)
    }

    private fun straightRoute(meters: Int, stepM: Double = 10.0): List<Waypoint> {
        val out = ArrayList<Waypoint>()
        var d = 0.0
        while (d <= meters) { out.add(Waypoint(37.5 + d / mLat, 127.0)); d += stepM }
        return out
    }

    private fun haversine(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return r * 2 * Math.atan2(sqrt(a), sqrt(1 - a))
    }

    // ── N-01: 속도 미상(-1f) 도착 게이트 ─────────────────────────────────────
    @Test
    fun `N_01 속도 미상 -1 은 정지가 아니라 위치 변화 2m 이하일 때만 정지로 센다`() {
        assertFalse("속도 미상은 정지로 보지 않는다", ArrivalGatePolicy.isSlowOrStopped(-1.0, false))
        // v6.2: 일반 정지 기준 1.2m/s — 2.0m/s 는 아직 통과 중
        assertFalse(ArrivalGatePolicy.isSlowOrStopped(2.0, false))
        assertTrue(ArrivalGatePolicy.isSlowOrStopped(1.0, false))

        // hasSpeed=false 기기: 50km/h(1초 13.9m) 통과 중 핀 10m·경로끝 5m — 2틱 조기 도착 금지
        val pass = ArrivalGatePolicy.Tracker()
        var any = false
        for (i in 0 until 5) {
            any = pass.onFix(8.0, 5.0, -1.0, false, true, 37.5 + i * 13.9 / mLat, 127.0, 8.0, 1_000L * (i + 1)) || any
        }
        assertFalse("속도 미상 50km/h 통과 5틱은 도착 아님", any)

        // 같은 위치(이동 ≤2m)면 정지로 보고 1.5초 유지 뒤 확정(v6.2)
        val stopped = ArrivalGatePolicy.Tracker()
        assertFalse(stopped.onFix(8.0, 5.0, -1.0, false, true, 37.5, 127.0, 8.0, 1_000L))
        assertFalse(stopped.onFix(8.0, 5.0, -1.0, false, true, 37.5, 127.0, 8.0, 2_000L))
        // v6.2: 후보 진입(2초) 뒤 1.5초 유지 필요 → 3.0초는 아직, 4.1초에 확정
        assertFalse(stopped.onFix(8.0, 5.0, -1.0, false, true, 37.5 + 1.0 / mLat, 127.0, 8.0, 3_000L))
        assertTrue(stopped.onFix(8.0, 5.0, -1.0, false, true, 37.5 + 1.0 / mLat, 127.0, 8.0, 3_700L))
    }

    // ── N-02: +28m GPS 점프 2틱 확정 방지 ───────────────────────────────────
    @Test
    fun `N_02 직전 후보 대비 속도 dt 더하기 정확도를 넘는 점프 틱은 거부한다`() {
        val t = ArrivalGatePolicy.Tracker()
        // 실제 차량은 핀 30m 밖(경로끝 40m) — 첫 fix 앵커
        assertFalse(t.onFix(30.0, 40.0, 2.0, false, true, 37.5, 127.0, 8.0, 1_000L))
        // GPS 가 +28m 점프해 핀 2m 앞으로 2틱(속도 2m/s) → 허용치 2*1+8+3=13m < 28m → 거부
        val jumpLat = 37.5 + 28.0 / mLat
        assertFalse(t.onFix(2.0, 3.0, 2.0, false, true, jumpLat, 127.0, 8.0, 2_000L))
        assertFalse("점프가 두 틱 이어져도 앵커가 유지돼 거부", t.onFix(2.0, 3.0, 2.0, false, true, jumpLat, 127.0, 8.0, 3_000L))

        // 점프 없이 실제로 접근해 8m 안에서 1.5초 이상 정지하면 정상 확정된다(v6.2)
        val ok = ArrivalGatePolicy.Tracker()
        assertFalse(ok.onFix(20.0, 20.0, 1.0, false, true, 37.5 + 20.0 / mLat, 127.0, 8.0, 1_000L))
        assertFalse(ok.onFix(12.0, 12.0, 1.0, false, true, 37.5 + 12.0 / mLat, 127.0, 8.0, 2_000L))
        assertFalse(ok.onFix(8.0, 8.0, 1.0, false, true, 37.5 + 8.0 / mLat, 127.0, 8.0, 3_000L))
        assertFalse(ok.onFix(8.0, 8.0, 1.0, false, true, 37.5 + 8.0 / mLat, 127.0, 8.0, 3_500L))
        assertTrue(ok.onFix(8.0, 8.0, 1.0, false, true, 37.5 + 8.0 / mLat, 127.0, 8.0, 4_600L))

        // 허용치 계산 자체
        assertTrue(ArrivalGatePolicy.isGpsJump(28.0, 2.0, 1.0, 8.0))
        assertFalse(ArrivalGatePolicy.isGpsJump(10.0, 2.0, 1.0, 8.0))
    }

    @Test
    fun `N_01 N_02 NavigationManager 가 위치 정확도 시각을 도착 게이트로 넘긴다`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        val start = nav.indexOf("val arrivalConfirmed = arrivalGate.onFix(")
        assertTrue(start >= 0)
        val block = nav.substring(start, minOf(nav.length, start + 600))
        // v6.2: 데드밴드 고정 좌표 대신 raw 좌표 + 오프도로 거리
        assertTrue(block.contains("posLat = rawLat"))
        assertTrue(block.contains("posLng = rawLng"))
        assertTrue(block.contains("pinOffRoadM = pinOffRoadM"))
        assertTrue(block.contains("accuracyM = "))
        assertTrue(block.contains("timeMs = nowMs"))
    }

    // ── N-03: 폰이 rawManeuver 를 함께 보낸다 ────────────────────────────────
    @Test
    fun `N_03 폰의 두 상태 빌더가 rawManeuver 를 탄력 게이트 전 방향으로 싣는다`() {
        // v0.69 (3): 안내 문장의 대각선 보완(inferFromInstruction)을 거친 뒤 탄력 게이트한다
        assertEquals(
            "rawManeuver 빌더 2곳", 2,
            Regex("""val rawManeuver = if \(driving\) com\.rokid\.hud\.shared\.guide\.CenterManeuverPolicy\.inferFromInstruction\(""").findAll(svcSrc).count()
        )
        assertTrue("stateManeuver 빌더 2곳 + 데모 1곳", Regex("rawManeuver = rawManeuver,").findAll(svcSrc).count() >= 2)
        // 표시용 stateManeuver 게이트는 v0.69 중앙 탄력 거리 게이트로 유지
        assertTrue(svcSrc.contains("val stateManeuver = if (driving) com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay("))
    }

    // ── N-04: 구간단속 길이 추정 directionCode 일치 종점 우선 ──────────────
    @Test
    fun `N_04 같은 방향 종점을 우선하고 반대방향 종점만 있으면 추정을 포기한다`() {
        val start = SpeedCamera(37.5, 127.0, 60, typeMask = SpeedCamera.TYPE_SECTION, sectionPos = SpeedCamera.SECTION_START,
            sectionLenM = 0, directionCode = 2, roadNameHash = 111)
        val endOpp = SpeedCamera(37.5 + 200.0 / mLat, 127.0, 60, typeMask = SpeedCamera.TYPE_SECTION, sectionPos = SpeedCamera.SECTION_END,
            directionCode = 1, roadNameHash = 111)
        val endSame = SpeedCamera(37.5 + 2000.0 / mLat, 127.0, 60, typeMask = SpeedCamera.TYPE_SECTION, sectionPos = SpeedCamera.SECTION_END,
            directionCode = 2, roadNameHash = 111)
        val pick = SectionLengthEstimator.chooseEnd(start, listOf(endOpp, endSame))
        assertNotNull(pick)
        assertEquals("반대방향 200m 가 아니라 같은방향 2000m 종점", 2, pick!!.first.directionCode)
        assertTrue(kotlin.math.abs(SectionLengthEstimator.estimateLengthM(start, listOf(endOpp, endSame)) - 2000) <= 5)

        // 같은 방향 종점이 없으면 반대방향으로 추정하지 않고 unknown(0) 유지
        assertEquals(0, SectionLengthEstimator.estimateLengthM(start, listOf(endOpp)))
        // 방향 미기재(0) 종점은 허용
        val endUnknown = endOpp.copy(directionCode = 0)
        assertTrue(kotlin.math.abs(SectionLengthEstimator.estimateLengthM(start, listOf(endUnknown)) - 200) <= 5)
        // 도로명 해시가 다르면 쓰지 않는다
        assertEquals(0, SectionLengthEstimator.estimateLengthM(start, listOf(endSame.copy(roadNameHash = 222))))
    }

    @Test
    fun `N_04 실DB slen0 시점 카메라 추정이 다른 방향 종점을 고르지 않는다`() {
        val db = KoreaSpeedCameraDb.parse(repoFile("phone/src/main/assets/kr_speed_cameras.bin.gz").inputStream())
        val all = db.getCamerasNear(37.5, 127.0, 300_000.0)
        val starts = all.filter { it.isSectionStart && it.sectionLenM == 0 }
        var estimated = 0
        var dirDiff = 0
        for (c in starts) {
            val ends = all.filter {
                it.isSectionEnd && it.isSection && !(it.lat == c.lat && it.lng == c.lng) &&
                    haversine(c.lat, c.lng, it.lat, it.lng) <= 30_000.0
            }
            val chosen = SectionLengthEstimator.chooseEnd(c, ends) ?: continue
            estimated++
            if (c.directionCode != 0 && chosen.first.directionCode != 0 && chosen.first.directionCode != c.directionCode) {
                // v0.70 (SC-05): 반대방향이어도 종점이 선언한 길이와 ±25% 일치할 때만 채택한다
                val declared = chosen.first.sectionLenM
                assertTrue("선언 길이 일치 후보만", declared > 0 && Math.abs(chosen.second - declared) <= declared * 0.25)
                dirDiff++
            }
        }
        assertTrue("실DB 추정 가능 항목이 있어야 검증 의미 있음", estimated > 0)
        // 서비스는 추정기를 거쳐 알 수 없으면 0(unknown)을 유지한다
        assertTrue(svcSrc.contains("return SectionLengthEstimator.estimateLengthM(cam, ends)"))
    }

    // ── N-05: 주차장 가드 2단 규칙 ──────────────────────────────────────────
    @Test
    fun `N_05 50kmh 본선에서 65m 밖 주차장은 차단하지 않고 실내 유지 중에만 속도 무관하다`() {
        val g = IndoorParkingGuard()
        repeat(5) { assertFalse("50km/h 본선 65m 덮인 주차장 신규 차단 금지", g.update(8f, 13.9f, 65.0, -1.0, parkingCovered = true)) }
        // 저속 진입은 2틱 뒤 차단
        assertFalse(g.update(8f, 5.0f, 65.0, -1.0, parkingCovered = true))
        assertTrue(g.update(8f, 5.0f, 65.0, -1.0, parkingCovered = true))
        assertEquals("parking", g.lastReason)
        // 이미 실내 판정 중이면 출차 25~30km/h(8.5m/s)에서도 유지
        assertTrue(g.update(8f, 8.5f, 8.0, -1.0, parkingCovered = true))
        assertTrue(g.isActive)
        // GPS 정확도 저하(>25m)면 빠른 신규 진입도 인정
        val poor = IndoorParkingGuard()
        assertFalse(poor.update(30f, 13.9f, 65.0, -1.0, parkingCovered = true))
        assertTrue(poor.update(30f, 13.9f, 65.0, -1.0, parkingCovered = true))
        // 태그 없는 amenity=parking 은 surface 추정(covered=false)으로 보수 완화
        val body = """{"elements":[{"type":"way","id":1,"center":{"lat":37.5006,"lon":127.0},"tags":{"amenity":"parking","name":"공영주차장"}}]}"""
        val feats = IndoorPlaceClient.parseFeatures(body, 37.5, 127.0)
        val place = IndoorPlaceClient.placeFromFeatures(feats, 37.5, 127.0)
        assertNotNull(place)
        assertFalse("태그 없는 평면 주차장은 surface 추정(covered=false)", place!!.parkingCovered)
    }

    // ── N-06: 제한속도 하향 코치 경계 거리 ──────────────────────────────────
    @Test
    fun `N_06 보호구역 반경 150m DB 에서 중심 151~300m 접근 구간에 1회 발동한다`() {
        assertTrue(SchoolZoneCoachPolicy.shouldCoach(false, 300, 150))
        assertTrue(SchoolZoneCoachPolicy.shouldCoach(false, 151, 150))
        assertFalse(SchoolZoneCoachPolicy.shouldCoach(false, 301, 150))
        assertFalse(SchoolZoneCoachPolicy.shouldCoach(false, 150, 150))
        assertFalse(SchoolZoneCoachPolicy.shouldCoach(true, 100, 150))
        // 실DB 150m 반경: 경계까지 남은 거리 150 → 중심 300m
        assertEquals(150, SchoolZoneCoachPolicy.edgeDistM(300, 150))
        assertTrue(svcSrc.contains("SchoolZoneCoachPolicy.shouldCoach(st.inZone, st.distanceM, st.zone.radiusM)"))
        assertFalse("v6.0 공집합 조건 제거", svcSrc.contains("st.distanceM.toDouble() in 1.0..150.0"))
    }

    // ── N-07: TTS 게이트 priority 배선 ──────────────────────────────────────
    @Test
    fun `N_07 서비스가 임박 안내에 priority true 를 넘긴다`() {
        val calls = Regex("""stateTtsGate\.allow\(text, System\.currentTimeMillis\(\), priority = com\.rokid\.hud\.shared\.guide\.HudAdaptivePolicy\.isPriorityAnnouncement\(text\)\)""").findAll(svcSrc).count()
        assertTrue("도보·차량 두 곳 배선: $calls", calls >= 2)
        assertFalse(svcSrc.contains("stateTtsGate.allow(text, System.currentTimeMillis()))"))
    }

    // ── N-08: autoExitNow force 전송 ────────────────────────────────────────
    @Test
    fun `N_08 자동 종료 신호와 카운트다운은 force 전송으로 300ms 스로틀을 우회한다`() {
        val exec = fnBlock(svcSrc, "private fun executeAutoExit()")
        assertTrue("executeAutoExit force", exec.contains("broadcastState(force = true)"))
        val cancel = fnBlock(svcSrc, "fun cancelAutoExit(): Boolean")
        assertTrue(cancel.contains("broadcastState(force = true)"))
        val start = fnBlock(svcSrc, "private fun maybeStartAutoExit(reason: String)")
        assertTrue(start.contains("broadcastState(force = true)"))
        val tick = fnBlock(svcSrc, "private fun tickAutoExit()")
        assertTrue(tick.contains("broadcastState(force = true)"))
        assertFalse(tick.contains("broadcastState()"))
    }

    // ── N-09: 종료 시 캐시 3종 초기화 ───────────────────────────────────────
    @Test
    fun `N_09 stopNavigation 과 데모 종료가 경로 스텝 캐시 3종을 비운다`() {
        for (sig in listOf("fun stopNavigation(announce: Boolean = true)", "fun stopNavigationDemo(announce: Boolean = false): Boolean")) {
            val block = fnBlock(svcSrc, sig)
            assertTrue("$sig cachedStepsListMsg=null", block.contains("cachedStepsListMsg = null"))
            assertTrue("$sig cachedRouteMsg=null", block.contains("cachedRouteMsg = null"))
            assertTrue("$sig cachedStepMsg=null", block.contains("cachedStepMsg = null"))
        }
    }

    // ── N-11: TMAP traffic 경계 과확장 ─────────────────────────────────────
    @Test
    fun `N_11 traffic 범위 경계가 다음 세그먼트로 번지지 않는다`() {
        val body = """{"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.5]},"properties":{"index":0,"pointType":"S","totalDistance":400,"totalTime":60}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.5],[127.0,37.502],[127.0,37.504],[127.0,37.506]]},
           "traffic":[[0,1,4,8],[2,3,3,20]],"properties":{"index":1,"lineIndex":1,"distance":444,"time":40,"name":"도로","roadType":"일반도로"}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.506]},"properties":{"index":2,"pointType":"E","turnType":201,"description":""}}
        ]}"""
        val route = TmapClient.parseGeoJson(body, TravelMode.DRIVING)
        assertEquals("0-0:4,2-2:3", route.trafficRanges)
        assertTrue(TrafficInfoPolicy.decodeRanges(route.trafficRanges, 3).contentEquals(intArrayOf(4, 0, 3)))
    }

    // ── N-12: 지하철 updnLine 빈 값 오매칭 ──────────────────────────────────
    @Test
    fun `N_12 updnLine 이 빈 후보는 방향 일치로 취급하지 않는다`() {
        val up = JSONObject("""{"subwayId":"1001","updnLine":"","bstatnNm":"인천","arvlMsg2":"1분 후"}""")
        val down = JSONObject("""{"subwayId":"1001","updnLine":"하행","bstatnNm":"서울역","arvlMsg2":"6분 후"}""")
        val chosen = PublicTransitArrivalClient.chooseSubwayCandidate(listOf(up, down), "1", "하행")
        assertEquals("하행", chosen.optString("updnLine"))
        // 정상 대조는 그대로
        assertEquals("인천", PublicTransitArrivalClient.chooseSubwayCandidate(listOf(up, down), "1", "인천").optString("bstatnNm"))
    }

    // ── N-13: RouteSnapper 동점 tie-break ───────────────────────────────────
    @Test
    fun `N_13 동점이면 진행이 더 앞선 큰 progress 구간을 고른다`() {
        val wps = ArrayList<Waypoint>()
        for (i in 0..20) wps.add(Waypoint(37.5 + i * 10.0 / mLat, 127.0))
        for (i in 1..30) wps.add(Waypoint(37.5 + 200.0 / mLat - i * 10.0 / mLat, 127.0))
        val snapper = RouteSnapper(wps)
        val snap = snapper.snap(37.5, 127.0, maxAdvanceM = 600.0, headingDeg = Double.NaN)
        assertNotNull(snap)
        assertTrue("진행이 큰(리턴) 구간을 골라야 함: ${snap!!.progressM}", snap.progressM > 350.0)
    }

    // ── N-14: 1초 50m 급점프 상한 ───────────────────────────────────────────
    @Test
    fun `N_14 10mps 1초 50m 급점프는 신고 속도 기반 상한으로 차단된다`() {
        val m = GpsMapMatcher()
        m.setRoute(straightRoute(3000, stepM = 10.0))
        m.onFix(GpsSample(37.5 + 100.0 / mLat, 127.0, accuracyM = 5f, speedMps = 10f, timeMs = 1_000L, provider = "gps"))
        val jump = m.onFix(GpsSample(37.5 + 150.0 / mLat, 127.0, accuracyM = 5f, speedMps = 10f, timeMs = 2_000L, provider = "gps"))
        assertTrue("1초 50m 점프 차단: ${jump?.progressM}", jump == null || jump.progressM < 130.0)
        // 정상 주행(1초 10m)은 그대로 수용
        val ok = GpsMapMatcher()
        ok.setRoute(straightRoute(3000, stepM = 10.0))
        ok.onFix(GpsSample(37.5 + 100.0 / mLat, 127.0, accuracyM = 5f, speedMps = 10f, timeMs = 1_000L, provider = "gps"))
        val next = ok.onFix(GpsSample(37.5 + 110.0 / mLat, 127.0, accuracyM = 5f, speedMps = 10f, timeMs = 2_000L, provider = "gps"))
        assertNotNull(next)
        assertTrue(next!!.progressM in 105.0..125.0)
    }

    // ── N-15: 혼합 시간축 방지 ──────────────────────────────────────────────
    @Test
    fun `N_15 단조 시계와 epoch 가 섞여도 800m 점프를 허용하지 않는다`() {
        val m = GpsMapMatcher()
        m.setRoute(straightRoute(3000, stepM = 10.0))
        m.onFix(GpsSample(37.5 + 100.0 / mLat, 127.0, accuracyM = 5f, speedMps = 20f, timeMs = 5_000L, provider = "gps"))
        val jump = m.onFix(GpsSample(37.5 + 900.0 / mLat, 127.0, accuracyM = 5f, speedMps = 20f, timeMs = System.currentTimeMillis(), provider = "gps"))
        assertTrue("혼합 시간축 800m 점프 차단: ${jump?.progressM}", jump == null || jump.progressM < 200.0)
        // 서비스의 elapsedRealtimeNanos<=0 폴백은 벽시계가 아니라 단조 시계(elapsedRealtime)
        assertTrue(svcSrc.contains("else android.os.SystemClock.elapsedRealtime()"))
        val fnLine = svcSrc.lines().firstOrNull { it.contains("val fixElapsedMs = if (loc.elapsedRealtimeNanos > 0L)") } ?: ""
        assertFalse(fnLine.contains("System.currentTimeMillis()"))
    }

    // ── N-16 · N-19: 음성 파서 ──────────────────────────────────────────────
    @Test
    fun `N_16 좌회전 화살표가 안 보여 같은 불만 문장은 교정으로 오인하지 않는다`() {
        assertTrue(VoiceFieldReportParser.parse("좌회전 화살표가 안 보여") is FieldReportCommand.Unknown)
        assertTrue(VoiceFieldReportParser.parse("좌회전 화살표 왜 안 보여") is FieldReportCommand.Unknown)
        assertTrue(VoiceFieldReportParser.parse("우회전 화살표 언제 나와") is FieldReportCommand.Unknown)
        assertTrue(VoiceFieldReportParser.parse("좌회전 화살표가 없어") is FieldReportCommand.Unknown)
        // 수정 동사가 있으면 정상 교정
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("좌회전 화살표가 안 보여 바꿔줘"))
        assertEquals(FieldReportCommand.CorrectArDirection("left"), VoiceFieldReportParser.parse("화살표 안내 좌회전"))
        assertEquals(FieldReportCommand.CorrectArDirection("right"), VoiceFieldReportParser.parse("우회전으로 수정"))
    }

    @Test
    fun `N_19 보호구역 부정어 판정 창을 문장 끝까지 확장했다`() {
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 이거는 정말로 진짜 아니야"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 아냐"))
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("어린이보호구역이야"))
        // 다음 구역 키워드 앞에서 창을 끊어 교차 문장에도 안전
        assertEquals(FieldReportCommand.SetElderlyZone(true), VoiceFieldReportParser.parse("어린이보호구역 아니고 노인보호구역이야"))
        assertEquals(FieldReportCommand.SetElderlyZone(false), VoiceFieldReportParser.parse("노인보호구역 아니고 어린이보호구역이야"))
    }

    // ── N-17: 회전 교차로 띄어쓰기 ──────────────────────────────────────────
    @Test
    fun `N_17 회전 교차로 띄어쓰기 문구를 정상 인식한다`() {
        assertTrue(TmapClient.roundaboutHint("회전 교차로", 71))
        assertTrue(TmapClient.roundaboutHint("회전교차로에서 두 번째 출구로 나갑니다", 72))
        assertTrue(TmapClient.roundaboutHint("1번째 출구", 72))
        assertFalse(TmapClient.roundaboutHint("만수사거리 방면 우회전", 13))
    }

    // ── N-18: VoIP 통화 중 TTS 차단 ─────────────────────────────────────────
    @Test
    fun `N_18 VoIP 통화 모드는 차단하되 자체 SCO TTS 라우팅은 통과시킨다`() {
        assertTrue(ExternalCallAudioPolicy.isBlocked(ExternalCallAudioPolicy.MODE_IN_CALL, false, false))
        assertTrue(ExternalCallAudioPolicy.isBlocked(ExternalCallAudioPolicy.MODE_RINGTONE, false, false))
        // 외부 VoIP 통화(우리가 잡은 라우팅 아님) → 차단
        assertTrue(ExternalCallAudioPolicy.isBlocked(ExternalCallAudioPolicy.MODE_IN_COMMUNICATION, false, false))
        // 외부 VoIP 로 감지된 상태 → 차단
        assertTrue(ExternalCallAudioPolicy.isBlocked(ExternalCallAudioPolicy.MODE_IN_COMMUNICATION, true, true))
        // 우리 자체 SCO/TTS 라우팅 → 통과
        assertFalse(ExternalCallAudioPolicy.isBlocked(ExternalCallAudioPolicy.MODE_IN_COMMUNICATION, true, false))
        assertFalse(ExternalCallAudioPolicy.isBlocked(ExternalCallAudioPolicy.MODE_NORMAL, true, false))

        val router = repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText()
        assertTrue(router.contains("ExternalCallAudioPolicy.isBlocked(") && router.contains("treatUnownedCommunicationAsStale = stalePossible"))
        assertTrue(router.contains("AudioManager.OnModeChangedListener"))
        assertTrue(router.contains("ownCommunicationMode"))
        assertTrue(router.contains("externalVoipMode"))
        assertTrue(router.contains("if (inCallOrRinging()) return"))
    }
}
