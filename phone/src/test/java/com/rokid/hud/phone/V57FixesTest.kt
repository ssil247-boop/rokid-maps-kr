package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.SettingsMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * v5.7 단위·계약 테스트 — 실주행 오류 12건 수정 + 안경 상시 대기 연동.
 *
 *  1. 제한속도: OSM 캐시 현재 위치 재계산 · 선분 거리 · 전방카메라 반각/측방 · 알림 파서 km/h · 월드컵로
 *  2. 차선: 차선 스텝 정렬(소스 계약) · turn:lanes 빈 칸/역방향 · 미확인 차선 수 단순 힌트
 *  3. 반복 안내: 600m 예고 래치 · 저속 가드 · 재탐색 이관 · 주의구간/보호구역 재무장
 *  4. 안경 상시 대기: 폰 설정 스위치·프로토콜·대기 깨우기 연결 정책
 */
class V57FixesTest {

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
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val turnLandmark by lazy { repoFile("$phoneSrc/TurnLandmarkClient.kt").readText() }
    private val overpass by lazy { repoFile("$phoneSrc/OverpassSpeedLimitClient.kt").readText() }
    private val resolverSrc by lazy { repoFile("$phoneSrc/SpeedLimitResolver.kt").readText() }

    // ── 1-A/1-B. OSM 제한속도: 선분 거리 + 현재 위치 기준 재계산 ─────────────

    private val wayJson = """
        {"elements":[{
          "type":"way",
          "tags":{"highway":"primary","maxspeed":"50"},
          "geometry":[
            {"lat":37.5000,"lon":126.7000},
            {"lat":37.5000,"lon":126.7050}
          ]
        }]}
    """.trimIndent()

    @Test
    fun `1-B OSM 후보 거리는 꼭짓점이 아니라 선분 수선거리로 계산한다`() {
        // 도로 위(두 꼭짓점에서 약 220m 떨어진 가운데) — 예전 꼭짓점 거리(40m)로는 탈락하던 지점
        val midLat = 37.5000
        val midLng = 126.7025
        val candidates = OverpassSpeedLimitClient().parseOverpassCandidates(wayJson, midLat, midLng)
        assertEquals(1, candidates.size)
        assertTrue("선분 거리 ${candidates[0].distanceM}", candidates[0].distanceM < 5.0)
        assertEquals(50, chooseBestWay(candidates, null, midLat, midLng)?.speedKmh)
        assertEquals(50, OverpassSpeedLimitClient().parseOverpassSpeedLimit(wayJson, midLat, midLng))
    }

    @Test
    fun `1-A 옛 격자 셀 후보라도 지금 위치 기준 선분 거리가 40m 넘으면 채택하지 않는다`() {
        val midLat = 37.5000
        val midLng = 126.7025
        val candidates = OverpassSpeedLimitClient().parseOverpassCandidates(wayJson, midLat, midLng)
        // 도로에서 ~55m 북쪽으로 이동 — 후보의 옛 distanceM 은 0 이지만 현재 기준 재계산으로 탈락해야 한다
        val northLat = midLat + 55.0 / 110_540.0
        assertNotNull(chooseBestWay(candidates, null, midLat, midLng))
        assertNull(chooseBestWay(candidates, null, northLat, midLng))
        // 20m 북쪽은 여전히 40m 안 — 도로 값 유지
        val nearLat = midLat + 20.0 / 110_540.0
        assertEquals(50, chooseBestWay(candidates, null, nearLat, midLng)?.speedKmh)
        // 소스 계약: chooseBestWay 가 현재 위치를 받아 재계산한다
        assertTrue(overpass.contains("chooseBestWay(cell?.candidates ?: emptyList(), headingDeg, lat, lng)"))
        assertTrue(overpass.contains("nearestOnGeometry(lat, lng, c.geometry)"))
    }

    // ── 1-C. 전방 카메라 제한속도 범위 축소 ──────────────────────────────────

    private fun northOf(lat: Double, lng: Double, northM: Double, eastM: Double = 0.0): Pair<Double, Double> =
        Pair(lat + northM / 110_540.0, lng + eastM / (111_320.0 * cos(Math.toRadians(lat))))

    @Test
    fun `1-C 전방 카메라는 반각 30도 이하, 좌우 18m 고정만 인정한다`() {
        assertEquals(30f, SpeedLimitResolver.CAMERA_AHEAD_HALF_ANGLE_DEG)
        val lat0 = 37.5000
        val lng0 = 126.7000
        val resolver = SpeedLimitResolver()
        // 정면 295m — 인정
        val (frontLat, frontLng) = northOf(lat0, lng0, 295.0)
        assertEquals(50, resolver.cameraAheadLimit(listOf(SpeedCamera(frontLat, frontLng, 50)), lat0, lng0, 0f))
        // 35도 옆(200m) — 예전 반각 45도에는 걸렸지만 이제 제외
        val (sideLat, sideLng) = northOf(lat0, lng0, 200.0 * cos(Math.toRadians(35.0)), 200.0 * kotlin.math.sin(Math.toRadians(35.0)))
        assertEquals(-1, resolver.cameraAheadLimit(listOf(SpeedCamera(sideLat, sideLng, 50)), lat0, lng0, 0f))
        // 300m 앞이지만 좌우 40m(예전 18+300*0.28=102m 허용) — 이제 제외
        val (wideLat, wideLng) = northOf(lat0, lng0, 297.0, 40.0)
        assertEquals(-1, resolver.cameraAheadLimit(listOf(SpeedCamera(wideLat, wideLng, 50)), lat0, lng0, 0f))
        // 좌우 10m — 인정
        val (okLat, okLng) = northOf(lat0, lng0, 200.0, 10.0)
        assertEquals(50, resolver.cameraAheadLimit(listOf(SpeedCamera(okLat, okLng, 50)), lat0, lng0, 0f))
        // 소스 계약: 거리 비례 측방 허용 제거 + best 우선
        assertTrue(resolverSrc.contains("lateral <= CAMERA_LATERAL_BASE_M\n"))
        // v6.2 S-14: 과속 단속 비트가 있는 카메라만 제한속도 후보로
        assertTrue(svc.contains("if (bestDist <= CAMERA_LIMIT_RANGE_M && best.maxspeedKmh > 0 && best.hasSpeedEnforcement) best.maxspeedKmh else cameraAhead"))
    }

    // ── 1-D. 순정 알림 파서 km/h 형식 ────────────────────────────────────────

    @Test
    fun `1-D 알림 파서가 km-h 와 시속 형식을 읽고 거리 문구를 제한속도로 오탐하지 않는다`() {
        val p1 = ExternalNavNotificationParser.parse("com.nhn.android.nmap", "네이버지도", "단속 250m (50km/h)")
        assertNotNull(p1)
        assertEquals(50, p1!!.speedLimitKmh)
        assertEquals(250, p1.cameraDistM)

        val p2 = ExternalNavNotificationParser.parse("com.skt.tmap.ku", "T map", "속도제한 60km/h")
        assertNotNull(p2)
        assertEquals(60, p2!!.speedLimitKmh)

        val p3 = ExternalNavNotificationParser.parse("com.locnall.KimGiSa", "카카오내비", "단속카메라 300m (시속 50km)")
        assertNotNull(p3)
        assertEquals(50, p3!!.speedLimitKmh)
        assertEquals(300, p3.cameraDistM)

        // 거리 문구 `구간` 오탐 방지 — 제한속도를 읽지 않는다
        val p4 = ExternalNavNotificationParser.parse("com.nhn.android.nmap", "네이버지도", "고속도로 100km 구간")
        assertTrue(p4 == null || p4.speedLimitKmh == -1)
        // 기존 형식 유지
        val p5 = ExternalNavNotificationParser.parse("com.nhn.android.nmap", "네이버지도", "250m 앞 단속카메라 · 50km 단속")
        assertNotNull(p5)
        assertEquals(50, p5!!.speedLimitKmh)
    }

    // ── 1-E. 월드컵로 고속도로 오분류 제거 ──────────────────────────────────

    @Test
    fun `1-E 월드컵로는 일반도로로 분류한다`() {
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromRoadName("월드컵로"))
        assertEquals(RoadClass.GENERAL, HighwayClassifier.fromRoadName("서울 월드컵로"))
        // 다른 자동차전용 간선도로 이름은 그대로 고속도로
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("강변북로"))
        assertEquals(RoadClass.HIGHWAY, HighwayClassifier.fromRoadName("올림픽대로"))
        assertFalse(repoFile("$phoneSrc/RoadClass.kt").readText().contains("\"월드컵로\""))
    }

    // ── 2-A. 차선 스텝 정렬(소스 계약) ───────────────────────────────────────

    @Test
    fun `2-A laneTurnsAt 은 currentStepIndex 가 아니라 지금 안내 중인 회전 스텝을 쓴다`() {
        val start = nav.indexOf("private fun laneTurnsInternal(")
        assertTrue(start >= 0)
        val body = nav.substring(start, minOf(nav.length, start + 1800))
        assertTrue("currentGuidanceTurn(lat, lng)?.index 를 우선 사용", body.contains("currentGuidanceTurn(lat, lng)"))
        assertTrue(body.contains("StepIndexGuard.indexOrNull(currentStepIndex, stepList.size) ?: return \"\""))
        assertTrue(nav.contains("StepVoiceCarry.findSameStep"))
    }

    // ── 2-B. OSM turn:lanes ─────────────────────────────────────────────────

    @Test
    fun `2-B turn lanes 빈 칸을 버리지 않고 역방향이면 좌우를 뒤집는다`() {
        val lanes = TurnLandmarkClient.parseTurnLanes("left||through|right")
        assertEquals(4, lanes.size)
        assertTrue("빈 칸은 빈 방향 목록", lanes[1].directions.isEmpty())
        assertEquals(listOf("left"), lanes[0].directions)
        assertEquals(listOf("right"), lanes[3].directions)
        assertTrue(lanes.all { it.valid })

        // way 가 동쪽(90°)을 향하는데 차량이 서쪽(270°)으로 달리면 60° 이상 어긋남 → 순서 뒤집기
        assertTrue(TurnLandmarkClient.shouldReverseLaneOrder(90.0, 270.0))
        assertFalse(TurnLandmarkClient.shouldReverseLaneOrder(90.0, 95.0))
        assertTrue(TurnLandmarkClient.shouldReverseLaneOrder(0.0, 150.0))
        val info = TurnPointInfo("", lanes, wayBearingDeg = 90.0)
        val reversed = info.lanesForHeading(270.0)
        assertEquals(listOf("right"), reversed[0].directions)
        assertEquals(listOf("left"), reversed[3].directions)
        // 정렬된 방향이면 그대로
        assertEquals(lanes, info.lanesForHeading(90.0))
        // 이미 진행 방위로 정렬된 항목(NaN)은 그대로
        assertEquals(lanes, TurnPointInfo("", lanes).lanesForHeading(270.0))

        // 소스 계약: geometry(선분) 정렬 · backward 우선 · valid 항상 true
        assertTrue(turnLandmark.contains("out geom 80;"))
        assertTrue(turnLandmark.contains("turn:lanes:backward"))
        assertTrue(turnLandmark.contains("nearestOnGeometry(lat, lng, geometry)"))
        assertTrue(turnLandmark.contains("copy(valid = true)"))
    }

    // ── 2-C. 미확인 차선 수 단순 힌트 ────────────────────────────────────────

    @Test
    fun `2-C 차선 수를 모르면 숫자 4칸을 지어내지 않고 단순 방향 힌트만 낸다`() {
        assertEquals("", MirrorNavPolicy.kakaoLaneHint("right").codes)
        assertEquals("우회전 → 우측 차선", MirrorNavPolicy.kakaoLaneHint("right").label)
        assertEquals("", MirrorNavPolicy.kakaoLaneHint("left").codes)
        assertEquals("좌회전 → 좌측 차선", MirrorNavPolicy.kakaoLaneHint("left").label)
        assertEquals(-1, MirrorLaneHintClient.laneCountOf(null, 0))
        // 실제 차선 수가 있으면 숫자 라벨 유지
        assertEquals("S,S,R,R", MirrorNavPolicy.kakaoLaneHint("right", 4).codes)
        // 기본값 차선: 좌회전 1칸
        assertEquals(listOf("L", "-", "-", "-"), com.rokid.hud.shared.guide.LaneGuidePolicy.defaultCells("L"))
    }

    // ── 3-B. 저속 주행에서도 반복 차단 ───────────────────────────────────────

    @Test
    fun `3-B 같은 안내는 속도와 무관하게 30m 이동 전까지 차단한다`() {
        val g = StationaryRepeatGuard()
        assertTrue(g.shouldAnnounce("school:효제초", 0f, 37.4560, 126.7050, 1000))
        // 20km/h 로 10m 이동 — 예전에는 5km/h 이상이라 허용됐지만 이제 차단
        assertFalse(g.shouldAnnounce("school:효제초", 5.6f, 37.45609, 126.7050, 2000))
        // 15m 이동도 아직 30m 미만 → 차단
        assertFalse(g.shouldAnnounce("school:효제초", 8f, 37.456135, 126.7050, 3000))
        // 30m 이상 이동 → 허용
        assertTrue(g.shouldAnnounce("school:효제초", 8f, 37.45632, 126.7050, 4000))
        // 다른 안내는 즉시 허용
        assertTrue(g.shouldAnnounce("cam:limit=50", 8f, 37.45632, 126.7050, 4100))
    }

    // ── 3-C. 재탐색 시 스텝 음성 이관 ────────────────────────────────────────

    @Test
    fun `3-C 재탐색 뒤 같은 instruction-maneuver 스텝이면 발화 키를 이관한다`() {
        val steps = listOf(
            NavigationStep("직진 — 출발", "depart", 100.0, 10.0, 37.5, 126.7),
            NavigationStep("좌회전 — 만수사거리", "left", 200.0, 20.0, 37.501, 126.7),
            NavigationStep("우회전 — 만수로", "right", 300.0, 30.0, 37.502, 126.7)
        )
        assertEquals(1, StepVoiceCarry.findSameStep(steps, "좌회전 — 만수사거리", "left"))
        // maneuver 가 다르면 같은 문장이어도 이관하지 않는다
        assertEquals(-1, StepVoiceCarry.findSameStep(steps, "좌회전 — 만수사거리", "right"))
        assertEquals(-1, StepVoiceCarry.findSameStep(steps, "", "left"))
        assertTrue(StepVoiceCarry.canCarry(setOf(StepVoiceRules.STAGE_ADVANCE)))
        assertFalse(StepVoiceCarry.canCarry(emptySet()))

        // StepVoiceTracker 이관 후 같은 단계는 다시 안 읽는다
        val tracker = StepVoiceTracker()
        val first = tracker.announce(1, "좌회전 — 만수사거리", "left", 250.0)
        assertNotNull(first)
        val carried = tracker.spokenKeys()
        tracker.reset()
        tracker.markSpoken(1, *carried.toTypedArray())
        assertNull(tracker.announce(1, "좌회전 — 만수사거리", "left", 250.0))
    }

    // ── 3-D. 주의구간 · 어린이보호구역 재무장 기준 ───────────────────────────

    @Test
    fun `3-D 주의구간 기록은 방위가 아니라 700m 거리 기준으로 유지한다`() {
        val tracker = CautionZonePolicy.Tracker()
        val zone = CautionZone("z1", CautionKind.SHARP_CURVE, 37.4563 + 500.0 / 110_540.0, 126.7052, "급커브")
        // 정면 500m → 600m 예고 1회
        val first = tracker.onLocation(37.4563, 126.7052, 0f, listOf(zone))
        assertEquals(1, first.size)
        // 방위가 뒤집혀(180°) ±80° 밖이 되어도 500m ≤ 700m → 기록 유지
        val behind = tracker.onLocation(37.4563, 126.7052, 180f, listOf(zone))
        assertTrue(behind.isEmpty())
        assertTrue(tracker.spokenKeys().contains("${zone.id}|600"))
        // 다시 정면 → 같은 예고를 다시 읽지 않는다
        assertTrue(tracker.onLocation(37.4563, 126.7052, 0f, listOf(zone)).isEmpty())
        // 700m 밖으로 멀어지면 기록 해제 → 재접근 시 다시 안내
        val farLat = 37.4563 - 300.0 / 110_540.0   // 구간까지 약 800m
        tracker.onLocation(farLat, 126.7052, 0f, listOf(zone))
        assertTrue(tracker.spokenKeys().isEmpty())
        val again = tracker.onLocation(37.4563, 126.7052, 0f, listOf(zone))
        assertEquals(1, again.size)
    }

    @Test
    fun `3-D 어린이보호구역 warnedKeys 는 1000m 거리 기준으로만 지운다`() {
        val tracker = SchoolZoneTracker()
        val lat0 = 37.4563
        val lng0 = 126.7052
        val zoneLat = lat0 + 250.0 / 110_540.0
        val zone = SchoolZone(zoneLat, lng0, "효제초등학교", radiusM = 150)
        val first = tracker.update(lat0, lng0, 0f, listOf(zone), 1000)
        assertNotNull(first)
        assertTrue(first!!.firstWarn)

        // 반경 320m 밖(목록에서 빠짐)으로 이동 — 기록을 지우지 않는다
        val dropped = tracker.update(lat0, lng0, 0f, emptyList(), 2000)
        assertNull(dropped)
        // 다시 250m 앞에서도 이미 경고한 구역이라 firstWarn 은 false
        val second = tracker.update(lat0, lng0, 0f, listOf(zone), 3000)
        assertNotNull(second)
        assertFalse(second!!.firstWarn)

        // 1000m 넘게 멀어진 구역이 목록에 있으면 기록을 지운다 → 재접근 시 다시 경고
        val farAway = 1200.0 / 110_540.0 // 남쪽으로 1200m
        tracker.update(lat0 - farAway, lng0, 0f, listOf(zone), 4000)
        val third = tracker.update(lat0, lng0, 0f, listOf(zone), 5000)
        assertNotNull(third)
        assertTrue(third!!.firstWarn)
        assertEquals(1000.0, SchoolZoneTracker.REARM_RANGE_M, 1e-9)
        // 서비스는 재무장 거리보다 큰 반경(1200m)으로 조회한다
        assertTrue(svc.contains("SchoolZoneTracker.REARM_RANGE_M + 200.0"))
    }

    // ── 4. 안경 상시 대기(폰 설정·프로토콜·깨우기 정책) ──────────────────────

    @Test
    fun `4 안경 상시 대기 설정은 기본 ON 이고 저장값을 읽는다`() {
        val s = memStore()
        assertTrue(GlassesStandbySetting.load(s))
        GlassesStandbySetting.save(s, false)
        assertFalse(GlassesStandbySetting.load(s))
        GlassesStandbySetting.save(s, true)
        assertTrue(GlassesStandbySetting.load(s))
        assertEquals("glasses_standby_enabled", GlassesStandbySetting.KEY_GLASSES_STANDBY)
        GlassesStandbySetting.invalidateCache()
    }

    @Test
    fun `4 SettingsMessage glassesStandby 가 프로토콜로 왕복하고 기본값은 true 다`() {
        val legacy = ProtocolCodec.encodeSettings(SettingsMessage(ttsEnabled = true))
        assertTrue(legacy.contains("\"gsb\":true"))
        val decodedDefault = ProtocolCodec.decode(legacy) as ParsedMessage.Settings
        assertTrue(decodedDefault.msg.glassesStandby)

        val off = ProtocolCodec.encodeSettings(SettingsMessage(ttsEnabled = true, glassesStandby = false))
        val decodedOff = ProtocolCodec.decode(off) as ParsedMessage.Settings
        assertFalse(decodedOff.msg.glassesStandby)

        // gsb 필드가 없는 옛 메시지도 기본 true 로 읽는다
        val noField = """{"t":"settings","tts":true}"""
        val decodedLegacy = ProtocolCodec.decode(noField) as ParsedMessage.Settings
        assertTrue(decodedLegacy.msg.glassesStandby)
    }

    @Test
    fun `4 대기 깨우기 연결은 최대 횟수 제한·안경 접속 시 즉시 중단한다`() {
        assertEquals(8, GlassesWakePolicy.MAX_ATTEMPTS)
        assertFalse(GlassesWakePolicy.hasGlassesMac(""))
        assertFalse(GlassesWakePolicy.hasGlassesMac(null))
        assertTrue(GlassesWakePolicy.hasGlassesMac("AA:BB:CC:DD:EE:FF"))
        assertTrue(GlassesWakePolicy.shouldAttempt(0, true, false, true))
        assertFalse("안경이 이미 접속해 있으면 중단", GlassesWakePolicy.shouldAttempt(1, true, true, true))
        assertFalse("무한 루프 금지 — 최대 횟수", GlassesWakePolicy.shouldAttempt(GlassesWakePolicy.MAX_ATTEMPTS, true, false, true))
        assertFalse("서비스 종료 후 중단", GlassesWakePolicy.shouldAttempt(0, true, false, false))
        assertFalse("MAC 모르면 시도 안 함", GlassesWakePolicy.shouldAttempt(0, false, false, true))
        assertTrue(GlassesWakePolicy.delayBeforeAttempt(0) < GlassesWakePolicy.delayBeforeAttempt(1))
    }

    @Test
    fun `4 폰 설정 스위치와 서비스 배선이 있다`() {
        assertTrue(detailXml.contains("android:id=\"@+id/switchGlassesStandby\""))
        assertTrue(detailXml.contains("안경 상시 대기 ON/OFF"))
        val idx = detailXml.indexOf("@+id/switchGlassesStandby")
        assertTrue(detailXml.substring(idx, idx + 400).contains("android:checked=\"true\""))
        assertTrue(main.contains("switchGlassesStandby = findViewById(R.id.switchGlassesStandby)"))
        assertTrue(main.contains("GlassesStandbySetting.save(this, checked)"))
        assertTrue(main.contains("glassesStandby = try { GlassesStandbySetting.load(this) }"))
        // 스트리밍 시작 때 안경 MAC 저장 + 대기 깨우기 예약
        assertTrue(svc.contains("GlassesStandbySetting.saveGlassesMac(applicationContext, addr)"))
        assertTrue(svc.contains("scheduleStandbyWakeAttempts()"))
        assertTrue(svc.contains("tryWakeGlassesOnce(mac)"))
        assertTrue(svc.contains("glassesStandby: Boolean = true"))
    }

    private class MemStore : KeyValueStore {
        private val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys
    }

    private fun memStore(): KeyValueStore = MemStore()
}
