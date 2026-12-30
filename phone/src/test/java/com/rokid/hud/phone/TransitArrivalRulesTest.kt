package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.5 **대중교통 실시간 도착 안내** 규칙 테스트 — 버스/지하철 도착 초를
 * 음성 문장(`약 3분 후 72번 버스 도착 예정입니다.`)과 안경 HUD 한 줄(`72번 · 3분 후 도착`)로
 * 바꾸는 규칙, 1분 이하 `잠시 후`, 조회 단계·간격, 중복 발화 방지, 아이콘 모드, TTS 큐.
 */
class TransitArrivalRulesTest {

    // ── 1. 문구 형식 ─────────────────────────────────────────────────────

    private fun at(h: Int, m: Int): Long = java.util.Calendar.getInstance().apply {
        set(2026, java.util.Calendar.DECEMBER, 31, h, m, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `버스 도착 - HUD 글과 음성 문장`() {
        val now = at(12, 52)
        val info = TransitArrivalInfo(kind = "bus", line = "72", etaSec = 180, stopsLeft = 2)
        assertEquals("72번 · 3분 후 (12:55)", TransitArrivalRules.hudText(info, now))
        assertEquals("약 3분 후, 12시 55분경 72번 버스 도착 예정입니다.", TransitArrivalRules.speechText(info, now))
        // 노선 원문이 이미 `번`이 붙어 있어도 두 번 붙이지 않는다
        assertEquals("72번 · 3분 후 (12:55)", TransitArrivalRules.hudText(info.copy(line = "72번"), now))
        // 1분 이하면 `잠시 후`
        val soon = info.copy(etaSec = 30)
        assertEquals("72번 · 잠시 후 (12:52)", TransitArrivalRules.hudText(soon, now))
        assertEquals("잠시 후, 12시 52분경 72번 버스 도착 예정입니다.", TransitArrivalRules.speechText(soon, now))
        val oneMin = info.copy(etaSec = 60)
        assertEquals("72번 · 잠시 후 (12:53)", TransitArrivalRules.hudText(oneMin, now))
        assertEquals("잠시 후, 12시 53분경 72번 버스 도착 예정입니다.", TransitArrivalRules.speechText(oneMin, now))
        // v0.91 (#5): 시간표 기반 폴백은 `시간표 기준` 라벨
        assertEquals("1호선 인천 방향 · 2분 후 (12:54·시간표 기준)", TransitArrivalRules.hudText(
            TransitArrivalInfo(kind = "subway", line = "1호선", direction = "인천", etaSec = 120, timetableBased = true), now))
    }

    @Test
    fun `지하철 도착 - 방면이 있는 HUD 글과 음성 문장`() {
        val now = at(12, 52)
        val info = TransitArrivalInfo(kind = "subway", line = "1호선", direction = "인천", etaSec = 120)
        assertEquals("1호선 인천 방향 · 2분 후 (12:54)", TransitArrivalRules.hudText(info, now))
        assertEquals("약 2분 후, 12시 54분경 1호선 인천 방면 열차 도착 예정입니다.", TransitArrivalRules.speechText(info, now))
        // 1분 이하
        val soon = info.copy(etaSec = 45)
        assertEquals("1호선 인천 방향 · 잠시 후 (12:52)", TransitArrivalRules.hudText(soon, now))
        assertEquals("잠시 후, 12시 52분경 1호선 인천 방면 열차 도착 예정입니다.", TransitArrivalRules.speechText(soon, now))
        // 방면을 모르면 호선만 말한다
        val noDir = info.copy(direction = "")
        assertEquals("1호선 · 2분 후 (12:54)", TransitArrivalRules.hudText(noDir, now))
        assertEquals("약 2분 후, 12시 54분경 1호선 열차 도착 예정입니다.", TransitArrivalRules.speechText(noDir, now))
        // `수도권 1호선` → `1호선`
        assertEquals("1호선 인천 방향 · 2분 후 (12:54)", TransitArrivalRules.hudText(info.copy(line = "수도권 1호선"), now))
        // 부가 정보가 붙은 방면은 줄인다
        assertEquals("1호선 인천 방향 · 2분 후 (12:54)", TransitArrivalRules.hudText(info.copy(direction = "인천(급행)"), now))
    }

    @Test
    fun `분 반올림과 표기 - 2분30초는 약 3분 후 1분1초는 약 1분 후`() {
        assertEquals(0, TransitArrivalRules.etaMinutes(0))
        assertEquals(0, TransitArrivalRules.etaMinutes(60))
        assertEquals(1, TransitArrivalRules.etaMinutes(61))
        assertEquals(1, TransitArrivalRules.etaMinutes(89))
        assertEquals(2, TransitArrivalRules.etaMinutes(90))
        assertEquals(3, TransitArrivalRules.etaMinutes(180))
        assertEquals("약 3분 후", TransitArrivalRules.etaSpeech(180))
        assertEquals("3분 후", TransitArrivalRules.etaHud(180))
        assertEquals("잠시 후", TransitArrivalRules.etaSpeech(20))
        assertEquals("잠시 후", TransitArrivalRules.etaHud(20))
        // 음수는 0초로 취급
        assertEquals("잠시 후", TransitArrivalRules.etaSpeech(-5))
    }

    @Test
    fun `노선 표기 - 숫자 버스는 번을 붙이고 지하철 호선은 번호만 남긴다`() {
        assertEquals("72번", TransitArrivalRules.busLineLabel("72"))
        assertEquals("9401번", TransitArrivalRules.busLineLabel("9401"))
        assertEquals("72번", TransitArrivalRules.busLineLabel("72번"))
        assertEquals("간선 402", TransitArrivalRules.busLineLabel("간선 402"))
        assertEquals("버스", TransitArrivalRules.busLineLabel(""))
        assertEquals("1호선", TransitArrivalRules.subwayLineLabel("1호선"))
        assertEquals("1호선", TransitArrivalRules.subwayLineLabel("수도권 1호선"))
        assertEquals("7호선", TransitArrivalRules.subwayLineLabel("인천 7호선"))
        assertEquals("수인분당선", TransitArrivalRules.subwayLineLabel("수인분당선"))
        assertEquals("지하철", TransitArrivalRules.subwayLineLabel(""))
    }

    @Test
    fun `기존 실시간 문자열을 HUD 한 줄로 바꾼다`() {
        val now = at(12, 52)
        assertEquals(
            "72번 · 3분 후 (12:55)",
            TransitArrivalRules.hudFromRealtime("bus", "72", "", "실시간 약 3분 후 도착 (2정거장 전)", now)
        )
        assertEquals(
            "72번 · 잠시 후 (12:52)",
            TransitArrivalRules.hudFromRealtime("bus", "72", "", "실시간 곧 도착 (1정거장 전)", now)
        )
        assertEquals(
            "1호선 성수 방향 · 3분 후 (12:55)",
            TransitArrivalRules.hudFromRealtime("subway", "1호선", "", "실시간 3분 후 도착 · 성수행", now)
        )
        assertEquals(
            "1호선 인천 방향 · 2분 후 (12:54)",
            TransitArrivalRules.hudFromRealtime("subway", "1호선", "인천", "실시간 약 2분 후 도착", now)
        )
        // v0.91 (#5): ODsay realtime `3:30`(m:ss) 형식도 해석
        assertEquals(
            "72번 · 4분 후 (12:55)",
            TransitArrivalRules.hudFromRealtime("bus", "72", "", "3:30", now)
        )
        assertEquals("", TransitArrivalRules.hudFromRealtime("bus", "72", "", "", now))
        assertEquals("", TransitArrivalRules.hudFromRealtime("bus", "72", "", "실시간 도착정보 없음", now))
    }

    // ── 2. 조회 단계·간격 ──────────────────────────────────────────────────

    @Test
    fun `도보로 정류장에 접근하면 조회하고 승차 정류장 대기 중에는 도착 안내 단계다`() {
        // 도보 중 다음이 승차 스텝 — 250m 안이면 APPROACH(사전 조회만), 60m 안은 AT_STOP(표시)
        assertEquals(TransitArrivalRules.Phase.APPROACH, TransitArrivalRules.phaseFor(false, true, 200.0, -1))
        assertEquals(TransitArrivalRules.Phase.APPROACH, TransitArrivalRules.phaseFor(false, true, 250.0, -1))
        assertEquals(TransitArrivalRules.Phase.NONE, TransitArrivalRules.phaseFor(false, true, 251.0, -1))
        assertEquals(TransitArrivalRules.Phase.AT_STOP, TransitArrivalRules.phaseFor(false, true, 60.0, -1))
        assertEquals(TransitArrivalRules.Phase.AT_STOP, TransitArrivalRules.phaseFor(false, true, 20.0, -1))
        // v0.91 (#5): 표시는 AT_STOP 에서만 — APPROACH 는 노출하지 않는다
        assertTrue(TransitArrivalRules.displaysAt(TransitArrivalRules.Phase.AT_STOP))
        assertFalse(TransitArrivalRules.displaysAt(TransitArrivalRules.Phase.APPROACH))
        assertFalse(TransitArrivalRules.displaysAt(TransitArrivalRules.Phase.NONE))
        // 승차 스텝 — 커서 0(승차 정류장)·300m 안이면 AT_STOP
        assertEquals(TransitArrivalRules.Phase.AT_STOP, TransitArrivalRules.phaseFor(true, false, 40.0, 0))
        assertEquals(TransitArrivalRules.Phase.AT_STOP, TransitArrivalRules.phaseFor(true, false, 300.0, -1))
        assertEquals(TransitArrivalRules.Phase.NONE, TransitArrivalRules.phaseFor(true, false, 301.0, 0))
        // 첫 정류장을 지났으면(커서 1 이상) 더 조회하지 않는다
        assertEquals(TransitArrivalRules.Phase.NONE, TransitArrivalRules.phaseFor(true, false, 20.0, 1))
        // 잘못된 거리
        assertEquals(TransitArrivalRules.Phase.NONE, TransitArrivalRules.phaseFor(false, true, Double.NaN, -1))
        assertEquals(TransitArrivalRules.Phase.NONE, TransitArrivalRules.phaseFor(true, false, -1.0, 0))
    }

    @Test
    fun `조회는 첫 회와 20초 간격으로만 갱신한다`() {
        assertEquals(20_000L, TransitArrivalRules.REFRESH_INTERVAL_MS)
        assertTrue(TransitArrivalRules.shouldRefresh(0L, 1_000L))
        assertTrue(TransitArrivalRules.shouldRefresh(-1L, 1_000L))
        assertFalse(TransitArrivalRules.shouldRefresh(10_000L, 29_999L))
        assertTrue(TransitArrivalRules.shouldRefresh(10_000L, 30_000L))
    }

    // ── 3. 중복 발화 방지 ────────────────────────────────────────────────

    @Test
    fun `같은 승차 기회의 실시간 도착 안내는 한 번만 말한다`() {
        val tracker = TransitArrivalVoiceTracker()
        val key = "ride:1:72:시청앞"
        assertTrue("첫 발화", tracker.markSpoken(key))
        assertFalse("두 번째는 침묵", tracker.markSpoken(key))
        assertFalse("세 번째도 침묵", tracker.markSpoken(key))
        // 다른 승차 기회(환승)는 다시 말한다
        assertTrue("환승 첫 발화", tracker.markSpoken("ride:3:1호선:부평"))
        assertFalse("빈 키는 무시", tracker.markSpoken(""))
        tracker.reset()
        assertTrue("초기화 뒤 다시 발화", tracker.markSpoken(key))
    }

    // ── 4. 아이콘 모드 ────────────────────────────────────────────────────

    @Test
    fun `구간에 맞는 아이콘 모드를 고른다`() {
        assertEquals("driving", TransitArrivalRules.iconModeFor("driving", false, ""))
        assertEquals("walking", TransitArrivalRules.iconModeFor("walking", false, ""))
        assertEquals("walking", TransitArrivalRules.iconModeFor("walking", true, ""))
        // 대중교통 도보 구간(걷는 중)은 walking
        assertEquals("walking", TransitArrivalRules.iconModeFor("transit", true, "BUS"))
        // 대중교통 승차 구간은 수단 그대로
        assertEquals("bus", TransitArrivalRules.iconModeFor("transit", false, "BUS"))
        assertEquals("bus", TransitArrivalRules.iconModeFor("transit", false, "EXPRESSBUS"))
        assertEquals("subway", TransitArrivalRules.iconModeFor("transit", false, "SUBWAY"))
        // v6.2: 기차(KTX·SRT)는 별도 train 아이콘 모드
        assertEquals("train", TransitArrivalRules.iconModeFor("transit", false, "TRAIN"))
        assertEquals("train", TransitArrivalRules.iconModeFor("transit", false, "RAIL"))
        // 환승 대기 등 승차 스텝이 도보로 표시되면 walking
        assertEquals("walking", TransitArrivalRules.iconModeFor("transit", true, "SUBWAY"))
    }

    // ── 5. TTS 큐 규칙 ────────────────────────────────────────────────────

    @Test
    fun `실시간 도착 안내는 앞 안내를 끊지 않고 QUEUE_ADD 로 이어 읽는다`() {
        assertTrue(GuidanceAudioPolicy.isTransitArrivalVoice("약 3분 후 72번 버스 도착 예정입니다."))
        assertTrue(GuidanceAudioPolicy.isTransitArrivalVoice("약 2분 후 1호선 인천 방면 열차 도착 예정입니다."))
        assertTrue(GuidanceAudioPolicy.isTransitArrivalVoice("잠시 후 72번 버스 도착 예정입니다."))
        assertFalse(GuidanceAudioPolicy.isTransitArrivalVoice("시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요."))
        assertFalse(GuidanceAudioPolicy.isTransitArrivalVoice(GuidanceVoice.START_TEXT))
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.transitArrivalQueue())
        // 안내 시작 음성(notice) 재생 중이 아니어도 실시간 도착 안내는 ADD 규칙을 쓴다
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.transitArrivalQueue())
    }
}
