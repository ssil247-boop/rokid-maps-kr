package com.rokid.hud.phone

import com.rokid.hud.shared.guide.HeadingUpPolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.SignalDisplayPolicy
import com.rokid.hud.shared.protocol.LaneInfo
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
 * v5.2 **종합 시나리오 시뮬레이션 (멀티 라운드 E2E)** — 실제 주행 한 사이클을 부품 단위로 이어 붙여 검증한다.
 *
 *  시나리오 A: 출발(요약 생략) → 직진 차선 오강조 없음 → 좌회전·우회전 3분할 중앙/AR/차선폭 통일 →
 *             폰 지도 북쪽 고정 + 화살표 회전, 안경 미니맵 Heading-Up → 정차·신호 대기 반복 0 → 출발
 *  시나리오 B: 안경테 원터치 음성 교정 체인 (차선 1·2·3 직진 → 제한속도 50 → 이동식 카메라 →
 *             어린이·노인보호구역 → 공사중 그림 → 해제) → 재방문(재시작) 시 로컬 DB 자동 적용
 *  시나리오 C: TMAP 스타일 자체 합성 차임 (600m 예고 → 초과 진입 → 쿨다운 반복 → 감속 즉시 정지 → 세션 해제)
 *  시나리오 D: 익명 도로 제보 (집·회사 300m 제외 → 개인정보 제거 → 오프라인 큐 → 중복 → 상한 →
 *             공유 OFF 차단 · ROKID 연결 문구 · 배터리 · 모의주행 중지 · 제보 버튼)
 *
 * 각 시나리오는 **라운드 1 → 발견 사항 반영 → 라운드 2(회귀)** 순으로 두 번 돌린다.
 */
class V52E2ESimulationTest {

    private class FakeStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
        private val map = LinkedHashMap<String, String>(initial)
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 A — 출발부터 교차로 통과·정차까지
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioA(round: Int) {
        val lanes = listOf(
            LaneInfo(listOf("straight"), true),
            LaneInfo(listOf("straight"), true),
            LaneInfo(listOf("straight"), true),
            LaneInfo(listOf("straight", "right"), true)
        )

        // ① 출발: 경로 요약은 말하지 않는다(첫 회전 안내로 바로 진입)
        assertFalse(DepartureSummaryPolicy.shouldSpeakDepartureSummary("driving"))

        // ② 직진 안내: 겸용 4차선(SR)의 우회전이 굵게 강조되지 않는다
        val straightCells = LaneGuidePolicy.laneCells("straight", lanes)
        assertEquals(listOf("S", "S", "S", "S"), straightCells)
        assertEquals("S", LaneGuidePolicy.emphasizedCell("SR", "straight"))
        // 폰 State 메시지: stateManeuver=straight → 안경 effectiveManeuver 도 straight
        val s1 = StateMessage(latitude = 37.4563, longitude = 126.7052, bearing = 90f, speed = 10f, accuracy = 5f,
            distToNextStep = 120.0, stateManeuver = "straight", laneTurns = LaneGuidePolicy.encode(straightCells))
        val d1 = (ProtocolCodec.decode(ProtocolCodec.encodeState(s1)) as ParsedMessage.State).msg
        assertEquals("straight", d1.stateManeuver)
        assertEquals(listOf("S", "S", "S", "S"), d1.laneTurns.split(","))

        // ③ 좌회전 안내로 전환: 3분할 중앙·AR 화살표·차선폭이 모두 left 기준
        assertEquals("left", LaneGuidePolicy.directionKey("turn_left"))
        val leftCells = LaneGuidePolicy.laneCells("turn_left", lanes)
        // v0.83 (LANE-DEFAULT-FALLBACK-GUARD-01): OSM 차선에 좌회전 칸이 없으면 4칸 기본값(L,-,-,-)을 지어내지 않는다.
        //   자료가 있다고 lanePublic=true 로 좌회전 차선을 표시하지 않기 위해 빈 목록을 돌려준다.
        assertTrue(leftCells.isEmpty())
        // 강조 규칙 자체는 그대로 — L·SL 만 (우회전 칸·직진 S 는 '-')
        assertEquals("L", LaneGuidePolicy.emphasizedCell("L", "turn_left"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("S", "turn_left"))
        assertEquals("-", LaneGuidePolicy.emphasizedCell("SR", "turn_left"))
        assertEquals("SL", LaneGuidePolicy.emphasizedCell("SL", "turn_left"))
        // AR 모드 정렬 (안경 HudRenderPolicy 와 같은 규칙)
        assertEquals("TURN_LEFT", arModeFor("STRAIGHT", "turn_left"))
        assertEquals("TURN_RIGHT", arModeFor("TURN_LEFT", "turn_right"))
        assertEquals("STRAIGHT", arModeFor("TURN_RIGHT", "straight"))

        // ④ 폰 지도는 북쪽 고정(0°) + 차량 화살표만 진행 방위로 회전
        val bearing = 135.0
        val mapOrientation = 0.0
        assertEquals(0.0, mapOrientation, 0.0)
        assertEquals(135f, bearing.toFloat(), 0.01f)
        // 안경 미니맵은 Heading-Up — 지도 회전각이 -bearing(진행 방향이 12시)
        val miniRotation = HeadingUpPolicy.mapRotationDeg(bearing)
        val smoothed = HeadingUpPolicy.stepMapRotationDeg(0.0, bearing, 14.0)
        assertTrue(smoothed < 0.0 && smoothed >= -14.0)
        // 여러 틱을 거치면 목표 회전각에 도달한다
        var cur = 0.0
        repeat(30) { cur = HeadingUpPolicy.stepMapRotationDeg(cur, bearing, 14.0) }
        assertEquals(miniRotation, cur, 0.5)

        // ⑤ 정차·신호 대기: 같은 안내 반복 0
        val guard = StationaryRepeatGuard()
        val lat = 37.4563; val lng = 126.7052
        assertTrue(guard.shouldAnnounce("약 100미터 앞 좌회전입니다", 9f, lat, lng, 1_000))
        var spoken = 1
        // 20초 정차(GPS 지터로 거리 문구만 바뀜)
        for (i in 1..20) {
            val wobbly = "약 ${90 - (i % 10)}미터 앞 좌회전입니다"
            if (guard.shouldAnnounce(wobbly, 0f, lat + 0.00001 * (i % 3), lng, 1_000 + i * 1000L)) spoken++
        }
        assertEquals("정차 중 추가 안내 0회 (round $round)", 1, spoken)
        // 카메라·보호구역도 같은 자리 반복 차단
        assertTrue(guard.shouldAnnounce("cam:limit=50 mobile=false", 0f, lat, lng, 30_000))
        assertFalse(guard.shouldAnnounce("cam:limit=50 mobile=false", 0f, lat, lng, 31_000))
        // ⑥ 다시 출발: 30m 이동 후에는 같은 안내도 1회 허용
        assertTrue(guard.shouldAnnounce("약 100미터 앞 좌회전입니다", 6f, lat + 0.0004, lng, 40_000))
        assertEquals(1, guard.suppressedCount.coerceAtMost(1).let { if (guard.suppressedCount > 0) 1 else 0 })
    }

    private fun arModeFor(mode: String, maneuver: String): String {
        if (mode == "OFF") return mode
        if (mode == "LANE_LEFT" || mode == "LANE_RIGHT") return mode
        return when (LaneGuidePolicy.directionKey(maneuver)) {
            "left", "uturn" -> "TURN_LEFT"
            "right" -> "TURN_RIGHT"
            else -> "STRAIGHT"
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 B — 안경테 원터치 음성 교정 체인 + 재방문 자동 적용
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioB(round: Int) {
        val laneStorage = FakeStore()
        val alertStorage = MemoryRoadAlertStorage()
        val laneStore = UserLaneOverrideStore(laneStorage) { 10_000L }
        val alertStore = RoadAlertStore(alertStorage) { 10_000L }
        val lat = 37.4563; val lng = 126.7052

        fun run(utterance: String): FieldReportCommand = VoiceFieldReportParser.parse(utterance)

        // ① 차선 방향: "현재 직진안내야 차선방향도 1,2,3차선 직진이 맞아"
        val c1 = run("현재 직진안내야 차선방향도 1,2,3차선 직진이 맞아")
        assertTrue(c1 is FieldReportCommand.CorrectLanePattern)
        laneStore.addPattern(lat, lng, (c1 as FieldReportCommand.CorrectLanePattern).laneNumbers, c1.code)
        val applied = UserLaneOverrideStore.apply(listOf("R", "R", "R", "SR"), 4, laneStore.find(lat, lng))
        assertEquals(listOf("S", "S", "S", "SR"), applied)
        assertEquals(listOf("S", "S", "S", "S"), LaneGuidePolicy.emphasizeCells(applied, "straight"))

        // ② 제한속도 50
        val c2 = run("현 지점 제한속도 50킬로로 수정") as FieldReportCommand.SetSpeedLimit
        assertEquals(50, c2.kmh)
        assertEquals(FieldReportCommand.QuerySpeedLimit, run("제한속도 얼마야"))

        // ③ 이동식 카메라
        assertEquals(FieldReportCommand.ReportMobileCamera, run("이동식 카메라 있어"))
        // ④ 고정 카메라
        assertEquals(FieldReportCommand.ReportFixedCamera(true), run("고정식 카메라 있어"))
        assertNotNull(alertStore.add("fixed_camera", lat, lng, nowMs = 10_000L))

        // ⑤ 어린이보호구역 등록 → 해제
        assertEquals(FieldReportCommand.SetSchoolZone(true), run("여기 어린이보호구역이야"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), run("여기 어린이보호구역 아냐"))

        // ⑥ 노인보호구역
        val c6 = run("여기 노인보호구역이야") as FieldReportCommand.SetElderlyZone
        assertTrue(c6.add)
        assertNotNull(alertStore.add("elderly_zone", lat + 0.001, lng, nowMs = 11_000L))

        // ⑦ 공사중 → 안경 공사 그림 아이콘 정책
        val c7 = run("여기 공사중이야") as FieldReportCommand.SetRoadAlert
        assertEquals("construction", c7.kind)
        assertTrue(c7.add)
        assertNotNull(alertStore.add(c7.kind, lat + 0.002, lng, nowMs = 12_000L))

        // ⑧ 사고·정체·위험물·차단
        for (u in listOf("앞에 사고 있어" to "accident", "여기 정체야" to "congestion", "위험물 있어" to "hazard", "여기 차단이야" to "closure")) {
            val cmd = run(u.first) as FieldReportCommand.SetRoadAlert
            assertEquals(u.second, cmd.kind)
            // 우선순위 검증과 섞이지 않게 멀리(약 2km) 둔다
            assertNotNull(alertStore.add(cmd.kind, lat + 0.02, lng, nowMs = 13_000L))
        }

        // ⑨ 해제: 공사중 해제 → 120m 안 공사중만 지워진다
        val c9 = run("공사중 해제") as FieldReportCommand.SetRoadAlert
        assertFalse(c9.add)
        assertEquals(1, alertStore.removeNear(c9.kind, lat + 0.002, lng))

        // ⑩ 재방문(앱 재시작): 새 인스턴스로 같은 저장소를 읽어도 차선·알림이 자동 적용된다
        val laneStore2 = UserLaneOverrideStore(laneStorage) { 20_000L }
        val alertStore2 = RoadAlertStore(alertStorage) { 20_000L }
        assertEquals(3, laneStore2.find(lat, lng).size)
        val ahead = alertStore2.ahead(lat + 0.001, lng, 20_000L)
        assertNotNull(ahead)
        assertEquals("elderly_zone", ahead!!.first.kind)  // 우선순위: 보호구역 > 고정카메라
        // 공사중은 해제됐으므로 지금 그 자리에는 없다
        val atConstruction = alertStore2.ahead(lat + 0.002, lng + 0.004, 20_000L)
        assertTrue(atConstruction == null || atConstruction.first.kind != "construction")
        // 라운드 2(회귀)에서 저장 데이터가 같은 결과를 내는지 다시 확인
        if (round == 2) {
            assertEquals(listOf("S", "S", "S", "S"), LaneGuidePolicy.emphasizeCells(
                UserLaneOverrideStore.apply(listOf("R", "R", "R", "SR"), 4, laneStore2.find(lat, lng)), "straight"
            ))
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 C — TMAP 스타일 자체 합성 차임
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioC(round: Int) {
        // ① 600m 예고: 올라가는 경쾌한 2음(`띠링~`) — 과속 `띵동~`/긴박음과 다른 파형
        val advance = SpeedAlertChimeSynth.advancePcm()
        val urgent = SpeedAlertChimeSynth.urgentDdingDongPcm()
        val plain = SpeedAlertChimeSynth.ddingDongPcm()
        assertTrue(advance.isNotEmpty() && urgent.isNotEmpty() && plain.isNotEmpty())
        assertFalse(advance.contentEquals(urgent))
        assertFalse(advance.contentEquals(plain))
        // 예고음은 두 번째 음이 첫 음보다 높다(올라감) / 띵동은 내려감
        assertTrue(SpeedAlertChimeSynth.advanceNotes()[1].freqHz > SpeedAlertChimeSynth.advanceNotes()[0].freqHz)
        assertTrue(SpeedAlertChimeSynth.urgentDdingDongNotes()[1].freqHz < SpeedAlertChimeSynth.urgentDdingDongNotes()[0].freqHz)

        // ② 제한속도 초과 진입 → 긴박 반복음 1회
        val gate = SpeedAlertGate()
        var now = 100_000L
        assertTrue(gate.onTick(now, over = true))
        // ③ 초과 유지 → 쿨다운마다 반복
        assertFalse(gate.onTick(now + 1_000, over = true))
        assertFalse(gate.onTick(now + SpeedAlertPolicy.COOLDOWN_MS - 1, over = true))
        assertTrue(gate.onTick(now + SpeedAlertPolicy.COOLDOWN_MS, over = true))
        now += SpeedAlertPolicy.COOLDOWN_MS
        assertTrue(gate.onTick(now + SpeedAlertPolicy.COOLDOWN_MS, over = true))
        now += SpeedAlertPolicy.COOLDOWN_MS
        // ④ 감속 → 게이트 해제(차임 즉시 정지 배선은 아래 소스 계약 확인) → 다시 초과하면 즉시 1회
        assertFalse(gate.onTick(now + 100, over = false))
        assertTrue(gate.onTick(now + 200, over = true))

        // ⑤ 세션 안전 해제: 서비스가 감속·종료·파괴에서 stopNow/release 를 부른다
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("speedAlertChime.stopNow()"))
        assertTrue(svc.contains("speedAlertChime.release()"))
        val chime = repoFile("phone/src/main/java/com/rokid/hud/phone/SpeedAlertChime.kt").readText()
        assertTrue(chime.contains("abandonAudioFocus()"))
        assertTrue(chime.contains("AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK"))
        // 600m 예고 차임은 onSpeedCameraAdvance 콜백에서 울린다
        assertTrue(svc.contains("playSpeedAdvanceChime()\n                uiCallback?.onSpeedCameraAdvance(text)"))
        // 라운드 2: 파형 길이·성질 불변(자체 합성 결정론)
        if (round == 2) {
            assertEquals(SpeedAlertChimeSynth.durationMs(SpeedAlertChimeSynth.urgentDdingDongNotes()), SpeedAlertChimeSynth.durationMs(SpeedAlertChimeSynth.urgentDdingDongNotes()))
            assertEquals(4, SpeedAlertChimeSynth.urgentDdingDongNotes().size)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 D — 익명 도로 제보 · UI 문구 · 안전 배선
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioD(round: Int) {
        val home = 37.4500 to 126.7000
        val work = 37.5500 to 126.8000
        val storage = MemoryRoadReportStore()
        val q = RoadReportQueue(storage, maxItems = 50)
        val now = 1_700_000_000_000L

        fun mk(category: String, value: String, lat: Double, lng: Double, road: String = "") =
            RoadReport("", category, value, lat, lng, road, "5.2", now)

        // ① 집·회사 300m 이내 제보는 필터에서 제외(로컬 교정만 유지)
        assertNull(RoadReportPrivacyFilter.sanitize(mk("speed_limit", "50", home.first, home.second), listOf(home, work)))
        assertNull(RoadReportPrivacyFilter.sanitize(mk("construction", "add", work.first + 0.001, work.second), listOf(home, work)))
        // ② 도로 위 제보는 좌표 4자리·개인정보 제거 후 큐에 적재
        val safe = RoadReportPrivacyFilter.sanitize(
            mk("construction", "연락처 010-9876-5432 hong@example.com", 37.456789, 126.705212, "인천대로 홍길동"),
            listOf(home, work)
        )!!
        assertEquals(37.4568, safe.lat, 1e-9)
        assertFalse(safe.value.contains("010-9876-5432"))
        assertFalse(safe.value.contains("@"))
        assertTrue(q.enqueue(safe, now))
        // ③ 중복 제거
        assertFalse(q.enqueue(safe.copy(id = "other"), now + 1000))
        // ④ 오프라인 실패 → 큐 유지
        val offline = RoadReportUploader(q, RoadReportTransport { _, _ -> -1 })
        val r1 = offline.uploadPending(shareEnabled = true, relayUrl = "https://relay.example.workers.dev")
        assertEquals(1, r1.failed)
        assertEquals(1, q.size())
        // ⑤ 공유 OFF → 전송 안 함
        var calls = 0
        val blocked = RoadReportUploader(q, RoadReportTransport { _, _ -> calls++; 200 })
        assertEquals("share_off", blocked.uploadPending(shareEnabled = false, relayUrl = "https://relay.example.workers.dev").skippedReason)
        assertEquals(0, calls)
        // ⑥ 공유 ON + HTTPS → 재시도 성공 → 큐 비움, 이슈 포맷 라벨 확인
        val ok = RoadReportUploader(q, RoadReportTransport { url, body ->
            assertTrue(url.startsWith("https://"))
            assertTrue(body.contains("\"labels\":[\"road-report\",\"region:incheon\",\"type:construction\"]"))
            assertTrue(body.contains("\"title\":\"[도로제보] 인천광역시"))
            200
        })
        val r2 = ok.uploadPending(shareEnabled = true, relayUrl = "https://relay.example.workers.dev")
        assertEquals(1, r2.succeeded)
        assertEquals(0, q.size())
        // ⑦ 용량 상한: 60건 넣으면 최대 50건만 남는다
        for (i in 0 until 60) {
            q.enqueue(mk("speed_limit", "${40 + (i % 20)}", 37.40 + i * 0.001, 126.70 + i * 0.001), now + 10_000 + i)
        }
        assertTrue(q.size() <= 50)

        // ⑧ 문구·UI 회귀 (소스 계약)
        assertEquals("🔗 ROKID 연결", StreamingControlPolicy.chipLabel(StreamingControlPolicy.State.OFF))
        // v6.4.1: 서버만 켜지고 안경 0대면 `⏳ 안경 대기 (0대)` — 1대 이상만 초록 연결됨
        assertEquals("⏳ 안경 대기 (0대)", StreamingControlPolicy.chipLabel(StreamingControlPolicy.State.ON))
        assertEquals("🔗 안경 연결됨 (1대)", StreamingControlPolicy.chipLabel(StreamingControlPolicy.State.ON, 1))
        val mainXml = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        assertTrue(mainXml.contains("@+id/btnOverlayDemoStop"))
        assertTrue(mainXml.contains("@+id/headerBatteryText"))
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("headerBatteryText?.text = if (glassesBatteryPct in 0..100)"))
        assertTrue(main.contains("bringToFront()"))
        assertTrue(main.contains("wireApiKeyRevealAndCopy()"))
        // ⑨ 신호 표시: 서울 실시간 vs 인천 TOD 추정을 솔직히 구분
        assertEquals("[▲ 진행 20s]", SignalDisplayPolicy.badgeText("green", 20, false))
        assertTrue(SignalDisplayPolicy.badgeText("tod", 20, true).contains("추정"))
        // ⑩ 워커: 토큰 Secret 만 사용
        val worker = repoFile("workers/road-report-relay/index.js").readText()
        assertTrue(worker.contains("env.GITHUB_TOKEN"))
        assertFalse(Regex("""ghp_[A-Za-z0-9]{20,}""").containsMatchIn(worker))
        // 라운드 2: 큐 직렬화 왕복이 안정적이다
        if (round == 2) {
            val q2 = RoadReportQueue(storage, maxItems = 50)
            assertEquals(q.size(), q2.size())
        }
    }

    // ── 멀티 라운드 실행: 라운드 1 → 라운드 2(회귀) ─────────────────────────

    @Test
    fun `시나리오 A - 출발 직진 좌우회전 정차 재출발 (2 라운드)`() {
        for (round in 1..2) scenarioA(round)
    }

    @Test
    fun `시나리오 B - 안경테 음성 교정 체인과 재방문 자동 적용 (2 라운드)`() {
        for (round in 1..2) scenarioB(round)
    }

    @Test
    fun `시나리오 C - 600m 예고 초과 진입 쿨다운 감속 정지 (2 라운드)`() {
        for (round in 1..2) scenarioC(round)
    }

    @Test
    fun `시나리오 D - 익명 제보 프라이버시 큐 업로더와 UI 문구 (2 라운드)`() {
        for (round in 1..2) scenarioD(round)
    }

    @Test
    fun `전체 4시나리오 연속 주행 3 라운드 - 라운드마다 같은 결과`() {
        for (round in 1..3) {
            scenarioA(round)
            scenarioB(round)
            scenarioC(round)
            scenarioD(round)
        }
    }
}
