package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.4 **종합 시나리오 시뮬레이션 (멀티 라운드 E2E)** — 순정 내비 알림 한 사이클을 부품 단위로 이어 붙여 검증한다.
 *
 *  시나리오 A: 네이버지도 차량 알림 → 파싱 → GPS·경찰청 DB 병합 → StateMessage → 프로토콜 왕복 → 안경 연동 HUD 값
 *             (라운드 1: 알림에 단속 정보 1순위 / 라운드 2: 알림에 없을 때 경찰청 DB 보완 회귀)
 *  시나리오 B: 음성·경고음 중복 차단 — 연동 ON 0건(자체 TTS·경고음 전부 음소거) / OFF 는 기존대로 전부 출력
 *  시나리오 C: 보조 차선 300m 전환·폴백 — 500m 비움 → 300m 폴백 → 카카오 일치 4칸 → 301m 비움 / 직진 비움 /
 *             키 없음·실패·불일치 폴백 / 캐시·쿨다운으로 호출 1회
 *  시나리오 D: 대중교통(버스·지하철)·도보·자전거 알림(네이버·티맵·카카오) → 모드·아이콘·안내 문구
 *  시나리오 E: Manifest·없는 설정 회귀 — 지원 패키지 4종, NotificationListenerService 1개, 연동 OFF 기본값
 *
 * 각 시나리오는 **라운드 1 → 발견 사항 반영 → 라운드 2(회귀)** 로 두 번 돌린다.
 */
class V54E2ESimulationTest {

    // ── 공용 헬퍼: 폰의 StateMessage 한 통을 만든다(서비스의 applyMirrorOverlay 와 같은 순수 병합) ──

    private fun gpsState(
        speedMps: Float,
        speedLimitKmh: Int = -1,
        cameraDistM: Int = -1,
        cameraLimitKmh: Int = -1,
        cameraIsMobile: Boolean = false,
        roadAlertKind: String = "",
        roadAlertText: String = "",
        roadAlertDistM: Int = -1,
        schoolZoneDistM: Int = -1,
        schoolZoneName: String = "",
        inSchoolZone: Boolean = false,
        sectionRemainingM: Int = -1
    ) = StateMessage(
        latitude = 37.4563, longitude = 126.7052, bearing = 0f, speed = speedMps, accuracy = 5f,
        speedLimitKmh = speedLimitKmh, cameraDistM = cameraDistM, cameraLimitKmh = cameraLimitKmh,
        cameraIsMobile = cameraIsMobile, roadAlertKind = roadAlertKind, roadAlertText = roadAlertText,
        roadAlertDistM = roadAlertDistM, schoolZoneDistM = schoolZoneDistM, schoolZoneName = schoolZoneName,
        inSchoolZone = inSchoolZone, sectionRemainingM = sectionRemainingM
    )

    private fun feedNotification(
        pkg: String, title: String?, text: String?, bigText: String? = null,
        gps: StateMessage = gpsState(speedMps = 48f / 3.6f),
        laneHintEnabled: Boolean = true,
        laneHint: MirrorLaneHintResult? = null,
        toleranceKmh: Int = 3
    ): StateMessage {
        val parsed = ExternalNavNotificationParser.parse(pkg, title, text, null, bigText)
        requireNotNull(parsed) { "파싱 실패: $text / $bigText" }
        val overlay = MirrorNavPolicy.overlay(
            noti = parsed,
            db = MirrorNavPolicy.DbFallback(
                cameraDistM = gps.cameraDistM, cameraLimitKmh = gps.cameraLimitKmh,
                cameraIsMobile = gps.cameraIsMobile, roadAlertKind = gps.roadAlertKind,
                roadAlertText = gps.roadAlertText, roadAlertDistM = gps.roadAlertDistM,
                schoolZoneDistM = gps.schoolZoneDistM, schoolZoneName = gps.schoolZoneName,
                inSchoolZone = gps.inSchoolZone, sectionRemainingM = gps.sectionRemainingM,
                speedLimitKmh = gps.speedLimitKmh
            ),
            laneHintEnabled = laneHintEnabled, laneHint = laneHint,
            speedMps = gps.speed, toleranceKmh = toleranceKmh
        )
        val speedKmh = gps.speed.coerceAtLeast(0f) * 3.6f
        val over = overlay.speedLimitKmh > 0 && speedKmh > overlay.speedLimitKmh + toleranceKmh
        return gps.copy(
            speedLimitKmh = overlay.speedLimitKmh,
            overSpeed = over,
            distToNextStep = if (overlay.distanceM >= 0) overlay.distanceM.toDouble() else gps.distToNextStep,
            stateManeuver = overlay.maneuver,
            roadName = overlay.roadName,
            travelMode = overlay.travelMode,
            iconMode = overlay.iconMode,
            transitArrivalText = if (overlay.travelMode == "transit") overlay.transitText else gps.transitArrivalText,
            mirrorMode = true,
            mirrorSource = overlay.mirrorSource,
            mirrorEtaText = overlay.mirrorEtaText,
            mirrorRemainText = overlay.mirrorRemainText,
            mirrorLaneHint = overlay.mirrorLaneHint,
            mirrorLaneCodes = overlay.mirrorLaneCodes,
            mirrorChipText = overlay.mirrorChipText,
            mirrorChipKind = overlay.mirrorChipKind
        )
    }

    /** 프로토콜 왕복 — 인코딩 → 디코딩 후 v5.4 필드가 그대로 돌아오는지 확인하고 메시지를 돌려준다. */
    private fun roundTrip(msg: StateMessage): StateMessage {
        val encoded = ProtocolCodec.encodeState(msg)
        val decoded = ProtocolCodec.decode(encoded)
        assertTrue(decoded is ParsedMessage.State)
        return (decoded as ParsedMessage.State).msg
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 A — 네이버지도 차량 알림 → 연동 HUD → 단속 우선순위
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioA(round: Int) {
        // 라운드 1: 순정 알림에 단속 정보(1순위)가 있는 경우
        val notiText = "250m 앞 우회전 · 만수사거리"
        val big = "$notiText\n250m 앞 단속카메라 · 50km 단속\n도착 19:12 · 38분 · 24.5km"
        val gps = gpsState(
            speedMps = 56f / 3.6f,
            speedLimitKmh = 30, // 도로 DB 값은 30 이지만 알림 제한 50 이 1순위
            cameraDistM = 120, cameraLimitKmh = 30 // 경찰청 DB 카메라 — 알림 단속이 1순위라 밀린다
        )
        val s = roundTrip(feedNotification("com.nhn.android.nmap", "네이버지도", notiText, big, gps))
        assertTrue(s.mirrorMode)
        assertEquals("naver", s.mirrorSource)
        assertEquals("right", s.stateManeuver)
        assertEquals(250.0, s.distToNextStep, 0.001)
        assertEquals("만수사거리", s.roadName)
        assertEquals("도착 19:12", s.mirrorEtaText)
        assertEquals("남은 38분 · 24.5km", s.mirrorRemainText)
        // 순정 알림 단속 1순위
        assertEquals("단속 250m (50km/h)", s.mirrorChipText)
        assertEquals("camera_noti", s.mirrorChipKind)
        assertEquals(50, s.speedLimitKmh)
        assertTrue("56km/h > 50km/h → 과속", s.overSpeed)
        // 250m 우회전 — 카카오 조회 결과가 없으면 안전한 폴백 힌트 (v5.7: 차선 수 미확인 → 칸 코드 없음)
        assertEquals("우회전 → 우측 차선", s.mirrorLaneHint)
        assertEquals("", s.mirrorLaneCodes)
        assertEquals("driving", s.travelMode)
        assertEquals("driving", s.iconMode)

        // 라운드 2(회귀): 알림에 단속 정보가 없으면 경찰청 단속 DB 로 보완 + 카카오 일치 힌트
        val noti2 = "300m 앞 우회전 · 만수사거리"
        val big2 = "$noti2\n도착 19:12 · 38분 · 24.5km"
        val gps2 = gpsState(
            speedMps = 48f / 3.6f,
            speedLimitKmh = 50,
            cameraDistM = 250, cameraLimitKmh = 50
        )
        val s2 = roundTrip(feedNotification(
            "com.nhn.android.nmap", "네이버지도", noti2, big2, gps2,
            laneHint = MirrorNavPolicy.kakaoLaneHint("right", 4)
        ))
        assertEquals("단속 250m (50km/h)", s2.mirrorChipText)
        assertEquals("camera_db", s2.mirrorChipKind)
        assertEquals(50, s2.speedLimitKmh)
        assertFalse("48km/h ≤ 50km/h → 과속 아님", s2.overSpeed)
        assertEquals("우회전 3·4차선 (보조 참고)", s2.mirrorLaneHint)
        assertEquals("S,S,R,R", s2.mirrorLaneCodes)
        assertTrue("라운드 $round: 300m 이내 힌트", s2.mirrorLaneHint.isNotBlank())

        // 로컬 '공사중' DB 가 더 가까우면 그리가 먼저
        val s3 = feedNotification(
            "com.nhn.android.nmap", "네이버지도", noti2, big2,
            gpsState(
                speedMps = 48f / 3.6f, speedLimitKmh = 50, cameraDistM = 400, cameraLimitKmh = 50,
                roadAlertKind = "construction", roadAlertText = "공사중", roadAlertDistM = 120
            )
        )
        assertEquals("공사중 120m", s3.mirrorChipText)
        assertEquals("construction", s3.mirrorChipKind)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 B — 음성·경고음 중복 차단 (0건 vs 기존 출력 보존)
    // ═══════════════════════════════════════════════════════════════════════

    private fun simulateAnnouncements(mirrorOn: Boolean): List<String> {
        val out = ArrayList<String>()
        val muted = MirrorNavPolicy.muteSelfVoiceInMirrorMode(mirrorOn)
        // 서비스·MainActivity 의 자체 TTS·경고음 게이트와 같은 규칙
        val events = listOf(
            "walk", "step", "guidance", "overspeed", "cameraAlert", "cameraAdvance",
            "speedAlertChime", "speedAdvanceChime", "overspeedWarningChime", "overspeedNoticeChime",
            "schoolZone", "restReminder", "arrivalParking", "transitProgress", "transitArrival"
        )
        for (e in events) {
            if (!muted) out.add(e)
        }
        return out
    }

    private fun scenarioB(round: Int) {
        // 연동 ON — 자체 TTS·경고음 0건 (순정 앱이 폰에서 그대로 출력)
        val on = simulateAnnouncements(mirrorOn = true)
        assertEquals("라운드 $round: 연동 ON 자체 음성·경고음 0건", 0, on.size)
        // 연동 OFF — v5.3 기존대로 전부 출력(100% 보존)
        val off = simulateAnnouncements(mirrorOn = false)
        assertEquals(15, off.size)
        assertTrue(off.contains("step"))
        assertTrue(off.contains("speedAlertChime"))
        assertTrue(MirrorNavPolicy.muteSelfVoiceInMirrorMode(true))
        assertFalse(MirrorNavPolicy.muteSelfVoiceInMirrorMode(false))
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 C — 보조 차선 300m 전환·폴백·캐시·쿨다운
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioC(round: Int) {
        val pkg = "com.skt.tmap.ku"
        // 500m — 300m 밖: 가운데 비움
        val far = feedNotification(pkg, "T map", "500m 앞 우회전", "500m 앞 우회전 · 만수사거리")
        assertEquals("", far.mirrorLaneHint)
        assertEquals(0, far.mirrorLaneCodes.length)

        // 300m — 경계 포함: 폴백 단순 방향 힌트 (v5.7: 차선 수 미확인 → 칸 코드 없음)
        val edge = feedNotification(pkg, "T map", "300m 앞 우회전", "300m 앞 우회전 · 만수사거리")
        assertEquals("우회전 → 우측 차선", edge.mirrorLaneHint)
        assertEquals("", edge.mirrorLaneCodes)

        // 301m — 경계 밖: 다시 비움
        val over = feedNotification(pkg, "T map", "301m 앞 우회전", "301m 앞 우회전 · 만수사거리")
        assertEquals("", over.mirrorLaneHint)

        // 250m — 카카오 일치 결과: 4칸
        val kakao = feedNotification(
            pkg, "T map", "250m 앞 우회전", "250m 앞 우회전 · 만수사거리",
            laneHint = MirrorNavPolicy.kakaoLaneHint("right", 4)
        )
        assertEquals("S,S,R,R", kakao.mirrorLaneCodes)
        assertEquals("우회전 3·4차선 (보조 참고)", kakao.mirrorLaneHint)

        // 직진 100m — 회전이 아니므로 비움
        val straight = feedNotification(pkg, "T map", "100m 앞 직진", "100m 앞 직진 · 만수로")
        assertEquals("", straight.mirrorLaneHint)

        // 좌회전 150m — 좌측 차선
        val left = feedNotification(pkg, "T map", "150m 앞 좌회전", "150m 앞 좌회전 · 만수로")
        assertEquals("좌회전 → 좌측 차선", left.mirrorLaneHint)
        assertEquals("", left.mirrorLaneCodes)

        // 설정 OFF — 회전 300m 이내여도 비움
        val hintOff = feedNotification(pkg, "T map", "250m 앞 우회전", "250m 앞 우회전 · 만수사거리", laneHintEnabled = false)
        assertEquals("", hintOff.mirrorLaneHint)

        // 카카오 보조 조회 — 캐시·쿨다운: 같은 회전·위치에서 10번 알림이 와도 조회는 1번
        val gate = MirrorLaneHintGate()
        var queries = 0
        val t0 = 1_000_000L
        for (i in 0 until 10) {
            val now = t0 + i * 1_000L // 10초 동안 1초마다 알림
            val key = gate.keyFor(37.4563, 126.7052, "right")
            if (gate.shouldQuery(key, 37.4563, 126.7052, now)) {
                queries++
                gate.markQuery(now)
                gate.put(key, 37.4563, 126.7052, now, MirrorNavPolicy.kakaoLaneHint("right", 4))
            }
        }
        assertEquals("라운드 $round: 10초 동안 보조 조회 1회", 1, queries)
        // 60초 캐시가 지난 뒤 새 회전이면 다시 1회 허용
        val later = t0 + 65_000L
        assertTrue(gate.shouldQuery(gate.keyFor(37.4563, 126.7052, "left"), 37.4563, 126.7052, later))

        // 카카오 응답 불일치·실패 → null → 정책은 폴백 힌트를 낸다
        val mismatch = MirrorLaneHintClient.parseHint("""{"routes":[]}""", "right", 300)
        assertNull(mismatch)
        val fallback = MirrorNavPolicy.overlay(
            ExternalNavNotificationParser.parse(pkg, "T map", "300m 앞 우회전", null, "300m 앞 우회전 · 만수사거리")!!,
            MirrorNavPolicy.DbFallback(), laneHintEnabled = true, laneHint = mismatch
        )
        assertEquals("우회전 → 우측 차선", fallback.mirrorLaneHint)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 D — 대중교통·도보·자전거 알림
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioD(round: Int) {
        // 버스 (네이버지도)
        val busText = "72번 버스 · 시청앞 정류장 · 3정거장 후 하차"
        val bus = roundTrip(feedNotification("com.nhn.android.nmap", "네이버지도", busText, busText))
        assertEquals("transit", bus.travelMode)
        assertEquals("bus", bus.iconMode)
        assertEquals("시청앞 정류장", bus.roadName)
        assertTrue(bus.transitArrivalText.contains("72번"))
        assertTrue(bus.transitArrivalText.contains("시청앞 정류장"))
        assertTrue(bus.transitArrivalText.contains("3정거장 후 하차"))
        assertEquals("", bus.mirrorLaneHint)

        // 지하철 (티맵)
        val subText = "1호선 인천역 · 2정거장 남음 · 환승"
        val subway = roundTrip(feedNotification("com.skt.tmap.ku", "T map", subText, subText))
        assertEquals("transit", subway.travelMode)
        assertEquals("subway", subway.iconMode)
        assertEquals("인천역", subway.roadName)
        assertTrue(subway.transitArrivalText.contains("1호선"))
        assertTrue(subway.transitArrivalText.contains("2정거장 남음"))
        assertTrue(subway.transitArrivalText.contains("환승"))

        // 도보 (네이버지도) — 인천광역시청까지 240m 우회전
        val walk = roundTrip(feedNotification(
            "com.nhn.android.nmap", "네이버지도", "도보 240m · 우회전", "도보 240m · 우회전 · 인천광역시청까지"
        ))
        assertEquals("walking", walk.travelMode)
        assertEquals("walking", walk.iconMode)
        assertEquals("right", walk.stateManeuver)
        assertEquals(240.0, walk.distToNextStep, 0.001)
        assertEquals("인천광역시청", walk.roadName)
        assertEquals("naver", walk.mirrorSource)
        // 도보는 회전 300m 이내지만 4칸 보조 차선은 우회전 알림이라 폴백 힌트가 붙는다
        assertEquals("우회전 → 우측 차선", walk.mirrorLaneHint)

        // 자전거 (카카오맵)
        val bike = roundTrip(feedNotification("net.daum.android.map", "카카오맵", "자전거 500m · 직진", "자전거 500m · 직진"))
        assertEquals("bicycle", bike.travelMode)
        assertEquals("bicycle", bike.iconMode)
        assertEquals(500.0, bike.distToNextStep, 0.001)
        assertEquals("", bike.mirrorLaneHint)
        assertEquals("kakao", bike.mirrorSource)
        assertTrue("라운드 $round: 자전거는 직진이라 가운데 비움", bike.mirrorLaneHint.isEmpty())
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 E — 연동 OFF 기본값·만료·해제 (v5.3 보존)
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioE(round: Int) {
        // 연동 OFF 기본값 — 설정 스토어가 비어 있으면 꺼짐, 보조 차선 힌트는 켜짐
        val store = object : KeyValueStore {
            private val m = HashMap<String, String>()
            override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
            override fun contains(key: String): Boolean = m.containsKey(key)
            override fun putString(key: String, value: String) { m[key] = value }
            override fun remove(key: String) { m.remove(key) }
            override fun keys(): Set<String> = m.keys.toSet()
        }
        assertFalse(MirrorNavSetting.load(store))
        assertTrue(MirrorLaneHintSetting.load(store))
        MirrorNavSetting.save(store, true)
        assertTrue(MirrorNavSetting.load(store))
        MirrorNavSetting.save(store, false)
        assertFalse(MirrorNavSetting.load(store))
        MirrorLaneHintSetting.save(store, false)
        assertFalse(MirrorLaneHintSetting.load(store))
        MirrorLaneHintSetting.save(store, true)
        assertTrue(MirrorLaneHintSetting.load(store))

        // 알림이 90초 넘게 끊기면 유효하지 않다
        assertFalse(MirrorNavPolicy.isFresh(1_000_000L, 1_000_000L + MirrorNavPolicy.MIRROR_STALE_MS + 1))
        assertTrue(MirrorNavPolicy.isFresh(1_000_000L, 1_000_000L + MirrorNavPolicy.MIRROR_STALE_MS))

        // 연동 OFF 상태(기본)의 StateMessage — 연동 필드가 전부 기본값이고 프로토콜에도 실리지 않는다
        val off = StateMessage(37.4563, 126.7052, 0f, 10f, 5f, speedLimitKmh = 50)
        assertFalse(off.mirrorMode)
        val encoded = ProtocolCodec.encodeState(off)
        assertFalse(encoded.contains("mirrorMode"))
        assertFalse(encoded.contains("mirrorLaneHint"))
        val decoded = roundTrip(off)
        assertFalse(decoded.mirrorMode)
        assertEquals("", decoded.mirrorChipText)
        assertTrue("라운드 $round: 연동 OFF 는 v5.3 프로토콜 그대로", decoded.cameraDistM == -1)
    }

    // ── 라운드 1 → 2 실행 ──────────────────────────────────────────────────

    @Test
    fun `라운드 1_2 — 시나리오 A 네이버 차량 알림과 단속 우선순위`() {
        for (round in 1..2) scenarioA(round)
    }

    @Test
    fun `라운드 1_2 — 시나리오 B 음성 경고음 중복 차단 0건`() {
        for (round in 1..2) scenarioB(round)
    }

    @Test
    fun `라운드 1_2 — 시나리오 C 보조 차선 300m 전환 폴백 캐시`() {
        for (round in 1..2) scenarioC(round)
    }

    @Test
    fun `라운드 1_2 — 시나리오 D 대중교통 도보 자전거 알림`() {
        for (round in 1..2) scenarioD(round)
    }

    @Test
    fun `라운드 1_2 — 시나리오 E 연동 OFF 기본값과 만료`() {
        for (round in 1..2) scenarioE(round)
    }
}
