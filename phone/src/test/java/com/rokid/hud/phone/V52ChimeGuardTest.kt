package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 (#10 · #11 · #16) 단위 테스트.
 *
 *  - #10 자체 합성 PCM 차임: 600m 예고음(올라가는 경쾌한 2음) vs 과속 긴박 반복 `띵동~`(두 번 연속) vs 기본 `띵동~`
 *  - #11 출발 시 경로 요약 생략 정책
 *  - #16 StationaryRepeatGuard: 정차·신호 대기 중 동일 안내 반복 차단, 이동/상태 변경 시 1회 허용
 */
class V52ChimeGuardTest {

    // ── #10 차임 합성 ──────────────────────────────────────────────────────

    @Test
    fun `차임 - 600m 예고음은 올라가는 2음으로 과속 띵동과 구분된다`() {
        val advance = SpeedAlertChimeSynth.advanceNotes()
        assertEquals(2, advance.size)
        assertTrue("예고음은 올라가는 음", advance[1].freqHz > advance[0].freqHz)
        assertEquals(SpeedAlertChimeSynth.G5, advance[0].freqHz, 0.01)
        assertEquals(SpeedAlertChimeSynth.D6, advance[1].freqHz, 0.01)

        val dding = SpeedAlertChimeSynth.ddingDongNotes()
        assertTrue("띵동은 내려가는 음", dding[1].freqHz < dding[0].freqHz)
        assertEquals(SpeedAlertChimeSynth.C5, dding[1].freqHz, 0.01)
    }

    @Test
    fun `차임 - 과속 긴박음은 띵동 2음을 짧게 두 번 연속 울린다`() {
        val urgent = SpeedAlertChimeSynth.urgentDdingDongNotes()
        assertEquals(4, urgent.size)
        assertEquals(SpeedAlertChimeSynth.E5, urgent[0].freqHz, 0.01)
        assertEquals(SpeedAlertChimeSynth.C5, urgent[1].freqHz, 0.01)
        assertEquals(SpeedAlertChimeSynth.E5, urgent[2].freqHz, 0.01)
        assertEquals(SpeedAlertChimeSynth.C5, urgent[3].freqHz, 0.01)
        // 기본 띵동(150·380ms)보다 짧고 촘촘해 긴박감이 난다
        val basic = SpeedAlertChimeSynth.ddingDongNotes()
        assertTrue(urgent[0].durationMs < basic[0].durationMs)
        assertTrue(urgent[1].durationMs < basic[1].durationMs)
        // 두 번째 띵동이 첫 번째보다 먼저 끝나고 전체 길이는 기본의 1.5배 안쪽
        assertTrue(SpeedAlertChimeSynth.durationMs(urgent) > SpeedAlertChimeSynth.durationMs(basic))
        assertTrue(SpeedAlertChimeSynth.durationMs(urgent) < SpeedAlertChimeSynth.durationMs(basic) * 1.5)
    }

    @Test
    fun `차임 - 자체 합성 PCM 이 조용하지 않고 클리핑 없이 채워진다`() {
        val urgentPcm = SpeedAlertChimeSynth.urgentDdingDongPcm()
        val advancePcm = SpeedAlertChimeSynth.advancePcm()
        val plainPcm = SpeedAlertChimeSynth.ddingDongPcm()
        assertTrue(urgentPcm.isNotEmpty() && advancePcm.isNotEmpty() && plainPcm.isNotEmpty())
        assertTrue(urgentPcm.any { it != 0.toShort() })
        assertTrue(advancePcm.any { it != 0.toShort() })
        assertTrue(urgentPcm.maxOf { kotlin.math.abs(it.toInt()) } <= Short.MAX_VALUE)
        assertTrue(advancePcm.maxOf { kotlin.math.abs(it.toInt()) } <= Short.MAX_VALUE)
        // 세 소리는 서로 다르다(복제 아님 · 자체 합성)
        assertFalse(urgentPcm.contentEquals(plainPcm))
        assertFalse(advancePcm.contentEquals(plainPcm))
        assertFalse(advancePcm.contentEquals(urgentPcm))
    }

    @Test
    fun `차임 - 감속 시 즉시 정지와 오디오 포커스 안전 해제가 배선돼 있다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        // 과속 유지 시 쿨다운 반복은 기존 게이트가 맡고, 해제(감속)되면 즉시 stopNow
        assertTrue(svc.contains("speedAlertChime.stopNow()"))
        assertTrue(svc.contains("speedAlertChime.playUrgentDdingDong()"))
        assertTrue(svc.contains("speedAlertChime.playAdvanceChime()"))
        assertTrue(svc.contains("speedAlertChime.release()"))
        val chime = repoFile("phone/src/main/java/com/rokid/hud/phone/SpeedAlertChime.kt").readText()
        assertTrue(chime.contains("fun stopNow()"))
        assertTrue(chime.contains("fun playUrgentDdingDong()"))
        assertTrue(chime.contains("fun playAdvanceChime()"))
        assertTrue(chime.contains("AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK"))
        assertTrue(chime.contains("abandonAudioFocus()"))
        // 오디오 포커스 요청·해제
        assertTrue(chime.contains("requestAudioFocus("))
        // 쿨다운 정책(초과 유지 반복)
        val gate = SpeedAlertGate()
        var now = 0L
        assertTrue(gate.onTick(now, true))          // 초과 진입 → 울림
        assertFalse(gate.onTick(now + 1000, true))  // 1초 뒤 → 대기
        assertTrue(gate.onTick(now + SpeedAlertPolicy.COOLDOWN_MS, true)) // 쿨다운 지나면 반복
        assertFalse(gate.onTick(now + SpeedAlertPolicy.COOLDOWN_MS + 500, false))
        assertTrue(gate.onTick(now + SpeedAlertPolicy.COOLDOWN_MS + 1000, true)) // 감속 후 다시 초과 → 즉시
    }

    // ── #11 출발 시 경로 요약 생략 ─────────────────────────────────────────

    @Test
    fun `출발 요약 - 정책은 항상 생략이고 MainActivity 가 그 정책을 거친다`() {
        assertFalse(DepartureSummaryPolicy.shouldSpeakDepartureSummary("driving"))
        assertFalse(DepartureSummaryPolicy.shouldSpeakDepartureSummary("transit"))
        assertFalse(DepartureSummaryPolicy.shouldSpeakDepartureSummary("walking"))
        assertTrue(DepartureSummaryPolicy.SKIP_DEPARTURE_SUMMARY)
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("DepartureSummaryPolicy.shouldSpeakDepartureSummary(result.mode)"))
        // 게이트는 한 번 소비해(다시 읽지 않음) — consume 결과를 firstOfSession 으로 받는다
        assertTrue(main.contains("val firstOfSession = service?.navigationManager?.consumeRouteSummaryAnnouncement() == true"))
    }

    // ── #16 정차·신호 대기 반복 금지 ───────────────────────────────────────

    @Test
    fun `정차 반복 금지 - 같은 안내는 정차 중 차단하고 이동하면 다시 한 번 허용한다`() {
        val g = StationaryRepeatGuard()
        // 주행 중 첫 안내 → 허용
        assertTrue(g.shouldAnnounce("약 100미터 앞 우회전입니다", 8f, 37.4560, 126.7050, 1000))
        // 정차(속도 0) — 숫자만 다른 같은 문장 반복 → 차단
        assertFalse(g.shouldAnnounce("약 80미터 앞 우회전입니다", 0f, 37.4561, 126.7050, 2000))
        assertFalse(g.shouldAnnounce("약 100미터 앞 우회전입니다", 0.5f, 37.4561, 126.7050, 3000))
        assertEquals(2, g.suppressedCount)
        // 30m 이상 실제로 이동 → 다시 1회 허용
        assertTrue(g.shouldAnnounce("약 100미터 앞 우회전입니다", 0f, 37.4565, 126.7050, 4000))
        // 그 자리에서 또 정차 반복 → 다시 차단
        assertFalse(g.shouldAnnounce("약 100미터 앞 우회전입니다", 0f, 37.4565, 126.7050, 5000))
    }

    @Test
    fun `정차 반복 금지 - 신호 대기 중 다른 안내 종류는 허용하고 30m 이상 움직이면 재무장한다`() {
        val g = StationaryRepeatGuard()
        assertTrue(g.shouldAnnounce("전방 카메라 limit=50 mobile=false", 0f, 37.4560, 126.7050, 1000))
        // 정차 중 같은 카메라 → 차단
        assertFalse(g.shouldAnnounce("전방 카메라 limit=50 mobile=false", 0f, 37.4560, 126.7050, 2000))
        // 종류가 바뀌면(key 변경) 허용
        assertTrue(g.shouldAnnounce("어린이보호구역 name=효제초 inZone=false", 0f, 37.4560, 126.7050, 3000))
        // v5.7: 22m(30m 미만) 이동은 속도와 무관하게 아직 차단 — 서행·정체 중 반복 방지
        assertFalse(g.shouldAnnounce("어린이보호구역 name=효제초 inZone=false", 8f, 37.4562, 126.7050, 4000))
        // 30m 이상(44m) 이동하면 주행 중 같은 안내도 허용하고 기준점 갱신
        assertTrue(g.shouldAnnounce("어린이보호구역 name=효제초 inZone=false", 8f, 37.4564, 126.7050, 4500))
        // 다시 정차 후 아주 조금(5m) 이동은 아직 차단
        assertFalse(g.shouldAnnounce("어린이보호구역 name=효제초 inZone=false", 0f, 37.45645, 126.7050, 5000))
        // reset 후에는 다시 허용
        g.reset()
        assertTrue(g.shouldAnnounce("어린이보호구역 name=효제초 inZone=false", 0f, 37.45645, 126.7050, 6000))
    }

    @Test
    fun `정차 반복 금지 - 서비스의 단계 음성 카메라 보호구역 콜백에 모두 적용된다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("private val stationaryGuard = StationaryRepeatGuard()"))
        assertTrue(svc.contains("if (!guardAllows(\"step\", text)) return"))
        assertTrue(svc.contains("if (!guardAllows(\"cam\", "))
        assertTrue(svc.contains("if (!guardAllows(\"camAdvance\", text)) return"))
        assertTrue(svc.contains("if (!guardAllows(\"school\", "))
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
}
