package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * v4.6 **TMAP 벤치마킹 — 600m 단속구간 예고 · `띵동~` 과속 경고음 · 지하차도/고가/터널/진출/합류 예고**
 * 단위 테스트.
 *
 * 사용자 요청(2026-12-19): 참고 유튜브 `T-MAP내비게이션 경고음 뜻 알고 계신가요?`
 *  - ① 600m 앞 신호·과속 단속 구간 사전 예고
 *  - ② 제한속도 초과 시 즉시 `띵동~` 경고음(쿨다운 4~6초, 감속 리셋, 음성 OFF 무음)
 *  - ③ 지하차도·고가·터널·진출·합류 사전 안내 + 안경 미니맵 강조 연동
 *
 * TMAP의 음원·문구·지도 자산은 복제하지 않는다 — 순수 합성 PCM·오리지널 문구·순수 규칙만 검증한다.
 */
class V46TmapBenchmarkTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    // ── 1. 600m 단속구간 사전 예고 문구 ─────────────────────────────────────

    @Test
    fun `신호과속 단속 카메라 600m 예고 문구는 TMAP식 구조다`() {
        val text = SpeedCameraVoicePolicy.advanceText(
            limitKmh = 50,
            typeMask = SpeedCamera.TYPE_SPEED or SpeedCamera.TYPE_SIGNAL
        )
        // v6.2 S-14: 신호+과속 → "신호·과속 단속 구간"
        assertEquals("약 600미터 앞에 시속 50킬로미터 신호·과속 단속 구간입니다.", text)
    }

    @Test
    fun `일반 과속 단속 카메라 600m 예고 문구는 신호과속과 구분된다`() {
        val text = SpeedCameraVoicePolicy.advanceText(limitKmh = 60, typeMask = SpeedCamera.TYPE_SPEED)
        assertEquals("약 600미터 앞에 시속 60킬로미터 과속 단속 구간입니다.", text)
        val cam = SpeedCamera(lat = 37.5, lng = 127.0, maxspeedKmh = 80, typeMask = SpeedCamera.TYPE_SPEED)
        assertEquals("약 600미터 앞에 시속 80킬로미터 과속 단속 구간입니다.", SpeedCameraVoicePolicy.advanceText(cam))
        // 신호 비트만 있어도 신호과속 문구
        val sig = SpeedCamera(lat = 37.5, lng = 127.0, maxspeedKmh = 50, typeMask = SpeedCamera.TYPE_SIGNAL)
        // v6.2: 신호 비트만 있는 신호전용 카메라는 "신호 단속 구간"
        assertTrue(SpeedCameraVoicePolicy.advanceText(sig).contains("신호 단속 구간"))
        // 신호 + 과속 비트
        val both = sig.copy(typeMask = SpeedCamera.TYPE_SPEED or SpeedCamera.TYPE_SIGNAL)
        assertTrue(SpeedCameraVoicePolicy.advanceText(both).contains("신호·과속 단속 구간"))
    }

    @Test
    fun `제한속도를 모르면 시속 부분을 빼고, 구간단속과 이동식 제보도 구분한다`() {
        assertEquals(
            "약 600미터 앞에 과속 단속 구간입니다.",
            SpeedCameraVoicePolicy.advanceText(limitKmh = 0, typeMask = SpeedCamera.TYPE_SPEED)
        )
        assertEquals(
            "약 600미터 앞에 신호 단속 구간입니다.",
            SpeedCameraVoicePolicy.advanceText(limitKmh = -1, typeMask = SpeedCamera.TYPE_SIGNAL)
        )
        assertEquals(
            "약 600미터 앞에 시속 80킬로미터 구간단속 구간입니다.",
            SpeedCameraVoicePolicy.advanceText(limitKmh = 80, typeMask = SpeedCamera.TYPE_SECTION, isSection = true)
        )
        assertTrue(
            SpeedCameraVoicePolicy.advanceText(limitKmh = 50, isMobile = true)
                .startsWith("약 600미터 앞에 이동식 단속 카메라 제보가 있습니다.")
        )
        assertTrue(SpeedCameraVoicePolicy.advanceText(limitKmh = 0, isMobile = true).contains("제한속도를 확인하세요"))
        // 거리 문구
        assertEquals("600미터", SpeedCameraVoicePolicy.distancePhrase(600))
        assertEquals("1킬로미터", SpeedCameraVoicePolicy.distancePhrase(1000))
    }

    @Test
    fun `600m 예고는 카메라당 한 번 접근 1회 래치, 640m 안에서만, 멀어지면 초기화 후 재안내한다`() {
        val tracker = SpeedCameraAdvanceTracker()
        // 640m 밖은 안내하지 않는다
        assertFalse(tracker.shouldAnnounce("camA", 645.0, 1_000L))
        assertFalse(tracker.shouldAnnounce("camA", 641.0, 1_000L))
        // 640m 안으로 들어오면 1회
        assertTrue(tracker.shouldAnnounce("camA", 639.0, 2_000L))
        // v5.7: 쿨다운 래치 — 20초가 지나도 같은 카메라는 다시 안내하지 않는다
        assertFalse(tracker.shouldAnnounce("camA", 600.0, 3_000L))
        assertFalse(tracker.shouldAnnounce("camA", 580.0, 2_000L + 19_999L))
        assertFalse(tracker.shouldAnnounce("camA", 560.0, 2_000L + 20_000L))
        assertFalse(tracker.shouldAnnounce("camA", 400.0, 2_000L + 120_000L))
        // 다른 카메라는 별개로 안내
        assertTrue(tracker.shouldAnnounce("camB", 500.0, 3_500L))
        // 반경 밖으로 멀어져 retain 에서 빠지면 → 재접근 시 곧바로 다시 안내
        tracker.retain(setOf("camB"))
        assertEquals(1, tracker.size)
        assertTrue(tracker.shouldAnnounce("camA", 620.0, 2_000L + 20_001L))
        assertFalse(tracker.shouldAnnounce("camA", 600.0, 2_000L + 200_000L))
        // reset
        tracker.reset()
        assertEquals(0, tracker.size)
        // 빈 키·음수 거리·NaN
        assertFalse(tracker.shouldAnnounce("", 100.0, 1L))
        assertFalse(tracker.shouldAnnounce("camC", -1.0, 1L))
        assertFalse(tracker.shouldAnnounce("camC", Double.NaN, 1L))
        // 허용 범위(640m)와 600m 문구 기준
        assertEquals(640.0, SpeedAlertPolicy.ADVANCE_RADIUS_M, 1e-9)
        assertEquals(600, SpeedAlertPolicy.ADVANCE_SPOKEN_M)
    }

    // ── 2. 자체 합성 `띵동~` 과속 경고음 ─────────────────────────────────────

    @Test
    fun `띵동 차임은 내려가는 두 음 E5에서 C5다`() {
        val notes = SpeedAlertChimeSynth.ddingDongNotes()
        assertEquals(2, notes.size)
        assertEquals(SpeedAlertChimeSynth.E5, notes[0].freqHz, 1e-9)
        assertEquals(SpeedAlertChimeSynth.C5, notes[1].freqHz, 1e-9)
        // 내려가는 두 음 — "띵" 이 짧고 "동~" 이 길다
        assertTrue(notes[0].freqHz > notes[1].freqHz)
        assertTrue(notes[1].durationMs > notes[0].durationMs)
        assertTrue(notes[0].gapMs in 10..60)
        // 150 + 25 + 380 = 555ms
        assertEquals(555, SpeedAlertChimeSynth.durationMs())
        assertEquals(555, SpeedAlertChimeSynth.durationMs(notes))
        val pcm = SpeedAlertChimeSynth.ddingDongPcm()
        assertEquals(SpeedAlertChimeSynth.totalSamples(notes), pcm.size)
        assertEquals(24_475, pcm.size)
        // 1kHz 이상의 날카로운 배음 없음 — 3배음(E5×3 = 1,978Hz)이 가장 높다
        assertTrue(SpeedAlertChimeSynth.E5 * 3 < 2_000.0)
        // 기존 띠링띠링(올라가는 G5→B5)과 다른 오리지널 차임
        assertNotEquals(WarningChimeSynth.overspeedNoticePcm().size, pcm.size)
    }

    @Test
    fun `띵동 차임은 클리핑이 없고 피크가 적정하다`() {
        val pcm = SpeedAlertChimeSynth.ddingDongPcm()
        val peak = SpeedAlertChimeSynth.peak(pcm)
        val db = SpeedAlertChimeSynth.peakDbfs(pcm)
        assertTrue("피크가 너무 작다: $peak ($db dBFS)", peak > 10_000)
        assertTrue("클리핑 위험: $peak", peak < 32_000)
        assertTrue("너무 크다: $db dBFS", db <= -7.0)
        assertTrue("너무 작다: $db dBFS", db >= -9.5)
        assertTrue(pcm.all { it > Short.MIN_VALUE && it < Short.MAX_VALUE })
        assertEquals(-120.0, SpeedAlertChimeSynth.peakDbfs(ShortArray(0)), 1e-9)
        assertEquals(0, SpeedAlertChimeSynth.pcm(emptyList()).size)
        assertEquals(0, SpeedAlertChimeSynth.durationMs(emptyList()))
    }

    @Test
    fun `띵동 차임은 부드러운 어택과 종소리 감쇠로 시작과 끝이 영이다`() {
        val pcm = SpeedAlertChimeSynth.ddingDongPcm()
        assertEquals("전체 시작", 0, pcm.first().toInt())
        assertEquals("전체 끝", 0, pcm.last().toInt())
        assertTrue(SpeedAlertChimeSynth.ATTACK_MS in 5..25)
        assertTrue(SpeedAlertChimeSynth.RELEASE_MS in 45..180)
        assertTrue(SpeedAlertChimeSynth.DECAY_FLOOR in 0.2..0.9)
        var offset = 0
        var prevPeak = 0
        for (note in SpeedAlertChimeSynth.ddingDongNotes()) {
            val n = SpeedAlertChimeSynth.SAMPLE_RATE * note.durationMs / 1000
            assertTrue("음 끝이 0이 아니다", abs(pcm[offset + n - 1].toInt()) < 200)
            if (note.gapMs > 0) assertEquals(0, pcm[offset + n].toInt())
            // 어택 끝에서 충분히 커져 있다
            val attack = SpeedAlertChimeSynth.SAMPLE_RATE * SpeedAlertChimeSynth.ATTACK_MS / 1000
            val window = (attack..attack + 300).maxOf { abs(pcm[offset + it].toInt()) }
            assertTrue("어택 끝 구간 최대 $window", window > 8_000)
            prevPeak = window
            offset += n + SpeedAlertChimeSynth.SAMPLE_RATE * note.gapMs / 1000
        }
        assertTrue(prevPeak > 0)
        // 엔벨로프: 시작·끝 0, 어택 뒤 1 근처, 몸통은 감쇠
        val n = 1_000
        assertEquals(0.0, SpeedAlertChimeSynth.envelope(0, n, 100, 300), 1e-9)
        assertEquals(0.0, SpeedAlertChimeSynth.envelope(n - 1, n, 100, 300), 1e-9)
        val early = SpeedAlertChimeSynth.envelope(101, n, 100, 300)
        val late = SpeedAlertChimeSynth.envelope(650, n, 100, 300)
        assertTrue("종소리 감쇠: $early → $late", early > late)
        assertTrue(late > 0.3)
    }

    @Test
    fun `띵동 차임은 배음이 있어 작은 스피커에서도 또렷하다`() {
        val notes = SpeedAlertChimeSynth.ddingDongNotes()
        val withHarmonic = SpeedAlertChimeSynth.pcm(notes)
        val pure = SpeedAlertChimeSynth.pcm(notes, h2 = 0.0, h3 = 0.0)
        var diff = 0
        for (i in withHarmonic.indices) diff += abs(withHarmonic[i] - pure[i])
        assertTrue("배음 차이 $diff", diff > 0)
        assertTrue(SpeedAlertChimeSynth.peak(withHarmonic) < 32_000)
        assertTrue(SpeedAlertChimeSynth.peak(pure) < 32_000)
        assertTrue(SpeedAlertChimeSynth.HARMONIC2_GAIN > 0.0)
        assertTrue(SpeedAlertChimeSynth.HARMONIC3_GAIN > 0.0)
        assertEquals(1.0, SpeedAlertChimeSynth.waveformPeak(0.0, 0.0), 1e-9)
    }

    @Test
    fun `과속 판정은 허용 마진을 존중한다`() {
        assertTrue(SpeedAlertPolicy.isOver(61f, 50, 10))
        assertFalse(SpeedAlertPolicy.isOver(60f, 50, 10))
        assertFalse(SpeedAlertPolicy.isOver(59.9f, 50, 10))
        // 제한속도를 모르면 과속이 아니다
        assertFalse(SpeedAlertPolicy.isOver(120f, -1, 0))
        assertFalse(SpeedAlertPolicy.isOver(120f, 0, 0))
        assertFalse(SpeedAlertPolicy.isOver(Float.NaN, 50, 10))
    }

    @Test
    fun `띵동 쿨다운은 즉시 한 번, 5초 간격, 감속하면 리셋이다`() {
        assertTrue(SpeedAlertPolicy.COOLDOWN_MS in 4_000L..6_000L)
        val gate = SpeedAlertGate()
        // 초과 시작 → 즉시 1회
        assertTrue(gate.onTick(1_000L, over = true))
        assertEquals(1, gate.chimes)
        assertTrue(gate.isOverNow)
        // 쿨다운 안에는 울리지 않는다
        assertFalse(gate.onTick(2_000L, over = true))
        assertFalse(gate.onTick(5_999L, over = true))
        // 5초 뒤 다시 1회
        assertTrue(gate.onTick(6_000L, over = true))
        assertEquals(2, gate.chimes)
        assertFalse(gate.onTick(10_999L, over = true))
        assertTrue(gate.onTick(11_000L, over = true))
        // 허용 범위로 내려오면 리셋
        assertFalse(gate.onTick(12_000L, over = false))
        assertFalse(gate.isOverNow)
        // 다시 초과하면 곧바로 울린다(쿨다운 무시)
        assertTrue(gate.onTick(12_500L, over = true))
        assertEquals(4, gate.chimes)
        // reset
        gate.reset()
        assertEquals(0, gate.chimes)
        assertFalse(gate.isOverNow)
        assertTrue(gate.onTick(1_000L, over = true))
    }

    @Test
    fun `음성 안내 OFF 면 띵동 차임과 600m 예고가 무음이 되도록 배선돼 있다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        // sendSettings 의 ttsEnabled → voiceGuidanceEnabled
        assertTrue(svc.contains("voiceGuidanceEnabled = ttsEnabled"))
        // v6.2 1·7: 과속 경고음은 음성 안내 토글과 분리된 별도 채널 — driving 이면 울린다
        assertTrue(svc.contains("if (driving) {"))
        assertTrue(svc.contains("isOverspeedChimeEnabled() && speedAlertGate.onTick(overNowMs, warnNow)"))
        assertTrue(svc.contains("PREF_OVERSPEED_CHIME_ENABLED"))
        assertTrue(svc.contains("SpeedAlertCameraPolicy.shouldWarn("))
        assertTrue(svc.contains("speedAlertGate.onTick(overNowMs, warnNow)"))
        assertTrue(svc.contains("playSpeedAlertChime()"))
        assertTrue(svc.contains("speedAlertChime.stopNow()"))
        assertTrue(svc.contains("speedAlertGate.reset()"))
        // AudioTrack 해제 — onDestroy · disconnectAndStop · 안내 종료
        assertTrue(svc.contains("private val speedAlertChime by lazy { SpeedAlertChime(applicationContext) }"))
        assertTrue(Regex("""try \{ speedAlertChime\.release\(\) \} catch \(_: Exception\) \{\}""").findAll(svc).count() >= 2)
        assertTrue(svc.contains("try { speedAlertChime.releaseTrack() } catch (_: Exception) {}"))
        // v6.7 (1): 600m 사전 예고 + 300m 2차 알림 + 속도별 탄력 표시 상한(최대 1,000m+100m) 탐색 범위
        assertTrue(svc.contains("private const val CAMERA_LOOKAHEAD_M = com.rokid.hud.shared.guide.SpeedCameraRangePolicy.LOOKAHEAD_M"))
        assertTrue(svc.contains("private const val CAMERA_ALERT_RANGE_M = 300.0"))
        assertTrue(svc.contains("cameraAdvanceTracker.shouldAnnounce(best.key, bestDist, now)"))
        // v0.70 (SC-06): 실제 거리·종점 구분 인자를 넘긴다
        assertTrue(svc.contains("SpeedCameraVoicePolicy.advanceText("))
        assertTrue(svc.contains("distanceM = bestDist.roundToInt(), isSectionEnd = best.isSectionEnd"))
        assertTrue(svc.contains("uiCallback?.onSpeedCameraAdvance(advance)"))
        // 안내 종료(stopNavigation)에서도 게이트·예고 기록 초기화
        assertTrue(svc.contains("speedAlertGate.reset()"))
        assertTrue(svc.contains("cameraAdvanceTracker.reset()"))
        // 폰 UI 콜백: 음성 안내 ON 일 때만 600m 예고를 읽는다
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("override fun onSpeedCameraAdvance(text: String)"))
        assertTrue(main.contains("btAudioRouter.speakAlert(text)"))
        // 600m 예고는 '과속 시 경고음만' 설정과 무관하게 길안내 음성 ON 이면 읽는다
        assertFalse(Regex("""override fun onSpeedCameraAdvance\(text: String\) \{[\s\S]{0,400}chimeOnly""").containsMatchIn(main))
        // 구조물 배너 → 폰 상단 배너
        assertTrue(main.contains("svc.structureBannerText()"))
    }

    // ── 3. 지하차도·고가·터널·진출·합류 사전 안내 ─────────────────────────

    @Test
    fun `구조물 키워드를 종류별로 판정한다`() {
        assertEquals(StructureKind.UNDERPASS, StructureAdvancePolicy.kindOf("문학지하차도 진입"))
        assertEquals(StructureKind.UNDERPASS, StructureAdvancePolicy.kindOf("문학지하차도", "문학지하차도"))
        assertEquals(StructureKind.OVERPASS, StructureAdvancePolicy.kindOf("고가도로 진입"))
        assertEquals(StructureKind.OVERPASS, StructureAdvancePolicy.kindOf("인천고가로"))
        assertEquals(StructureKind.OVERPASS, StructureAdvancePolicy.kindOf("고가 진입"))
        assertEquals(StructureKind.TUNNEL, StructureAdvancePolicy.kindOf("원이시루 터널"))
        assertEquals(StructureKind.TUNNEL, StructureAdvancePolicy.kindOf("만월산터널 통과", null))
        assertEquals(StructureKind.EXIT, StructureAdvancePolicy.kindOf("서인천IC 진출"))
        assertEquals(StructureKind.MERGE, StructureAdvancePolicy.kindOf("본선 합류"))
        assertEquals(StructureKind.MERGE, StructureAdvancePolicy.kindOf("", "경인고속 합류로"))
        // `최고가` 같은 단어는 고가도로가 아니다
        assertEquals(StructureKind.NONE, StructureAdvancePolicy.kindOf("최고가 매장 앞"))
        assertEquals(StructureKind.NONE, StructureAdvancePolicy.kindOf("인주대로"))
        assertEquals(StructureKind.NONE, StructureAdvancePolicy.kindOf("", null))
        // 우선순위: 지하차도가 터널보다 먼저
        assertEquals(StructureKind.UNDERPASS, StructureAdvancePolicy.kindOf("지하차도 옆 터널"))
    }

    @Test
    fun `구조물 이름과 예고 문장이 자연스럽다`() {
        assertEquals("문학지하차도", StructureAdvancePolicy.nameOf(StructureKind.UNDERPASS, "문학지하차도 진입"))
        assertEquals("원이시루 터널", StructureAdvancePolicy.nameOf(StructureKind.TUNNEL, "원이시루 터널 진입"))
        assertEquals("원이시루 터널", StructureAdvancePolicy.nameOf(StructureKind.TUNNEL, "진입", facilityName = "원이시루 터널"))
        assertEquals("만월산 터널", StructureAdvancePolicy.nameOf(StructureKind.TUNNEL, "만월산 터널 통과"))
        assertEquals("", StructureAdvancePolicy.nameOf(StructureKind.NONE, "터널"))

        assertEquals(
            "약 300미터 앞에 원이시루 터널 진입입니다.",
            StructureAdvancePolicy.advanceText(StructureKind.TUNNEL, "원이시루 터널", 300.0)
        )
        assertEquals(
            "약 300미터 앞에 고가도로 진입입니다.",
            StructureAdvancePolicy.advanceText(StructureKind.OVERPASS, "", 300.0)
        )
        assertEquals(
            "약 300미터 앞에 진출로입니다.",
            StructureAdvancePolicy.advanceText(StructureKind.EXIT, "", 300.0)
        )
        assertEquals(
            "약 300미터 앞에 합류 구간입니다.",
            StructureAdvancePolicy.advanceText(StructureKind.MERGE, "", 300.0)
        )
        assertEquals(
            "약 300미터 앞에 서인천IC 진출입니다.",
            StructureAdvancePolicy.advanceText(StructureKind.EXIT, "서인천IC", 300.0)
        )
        // 지하차도는 기존 UnderpassClassifier/StepVoiceTracker 가 읽으므로 여기서는 빈 문자열(중복 방지)
        assertEquals("", StructureAdvancePolicy.advanceText(StructureKind.UNDERPASS, "문학지하차도", 300.0))
        assertEquals("", StructureAdvancePolicy.advanceText(StructureKind.NONE, "", 300.0))
        // 거리 문구는 100m 단위 반올림
        assertEquals("300미터", StructureAdvancePolicy.distancePhrase(280.0))
        assertTrue(StructureAdvancePolicy.ADVANCE_M in 250.0..350.0)
        assertTrue(StructureAdvancePolicy.ADVANCE_RADIUS_M >= StructureAdvancePolicy.ADVANCE_M)
    }

    @Test
    fun `구조물 예고 트래커는 스텝마다 1회, 스텝이 바뀌면 다시 안내한다`() {
        val tracker = StructureAdvanceTracker()
        // 350m 밖에서는 조용히
        assertNull(tracker.announce(0, "원이시루 터널 진입", "인주대로", 380.0))
        // 350m 안 → 1회
        val first = tracker.announce(0, "원이시루 터널 진입", "인주대로", 320.0)
        assertEquals("약 300미터 앞에 원이시루 터널 진입입니다.", first)
        assertEquals(StructureKind.TUNNEL, tracker.lastKind)
        // 같은 스텝 재호출은 무음(중복 방지)
        assertNull(tracker.announce(0, "원이시루 터널 진입", "인주대로", 280.0))
        assertNull(tracker.announce(0, "원이시루 터널 진입", "인주대로", 120.0))
        // 다음 스텝(다른 구조물)은 다시 안내
        val second = tracker.announce(1, "고가도로 진입", "", 250.0)
        assertEquals("약 300미터 앞에 고가도로 진입입니다.", second)
        // 스텝 번호가 바뀌면 기록 초기화
        val third = tracker.announce(2, "본선 합류", "", 200.0)
        assertEquals("약 200미터 앞에 합류 구간입니다.", third)
        // 지하차도는 건너뛴다(기존 StepVoiceTracker 담당)
        assertNull(tracker.announce(3, "문학지하차도 진입", "", 200.0))
        // 주차장·건물 내(skip) → 무음
        assertNull(tracker.announce(4, "터널 진입", "", 200.0, skip = true))
        // 구조물이 없는 스텝 → 무음
        assertNull(tracker.announce(5, "인주대로 직진", "인주대로", 200.0))
        tracker.reset()
        assertEquals(-1, tracker.currentStepIndex())
        assertTrue(tracker.spokenKeys().isEmpty())
    }

    @Test
    fun `길안내 상태 전이가 구조물 예고를 호출한다`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("private val structureVoice = StructureAdvanceTracker()"))
        assertTrue(nav.contains("structureVoice.announce("))
        assertTrue(nav.contains("stepVoice.spokenKeys().isEmpty()"))
        assertTrue(nav.contains("structureVoice.reset()"))
        assertTrue(nav.contains("fun structureAt(lat: Double, lng: Double): Pair<StructureKind, String>"))
        // 구조물은 안경 주소 상태와 같은 기준(450m)으로만 강조
        assertTrue(nav.contains("if (turn.distanceM <= 450.0) {"))
        assertTrue("W-01 장대 구간 유지", nav.contains("turn.distanceM <= len + 80.0"))
        // 안경으로 보내는 상태에 structureKind/structureName 포함
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        // v0.84 #2: 진입한 긴 구간 이름 유지 정책을 거친다
        assertTrue(svc.contains("val detectedStructure2 = if (driving) navigationManager?.structureAt(outLat, outLng) else null"))
        assertTrue(svc.contains("liveSection = LongSectionNamePolicy.update("))
        assertTrue(svc.contains("structureKind = structure?.first?.key.orEmpty()"))
        assertTrue(svc.contains("structureName = structure?.second.orEmpty()"))
    }

    @Test
    fun `폰 지도 배너에 구조물 진입 안내를 띄운다`() {
        assertEquals("원이시루 터널 진입 280m", PhoneNavMapPolicy.structureBanner(StructureKind.TUNNEL, "원이시루 터널", 280.0))
        assertEquals("고가도로 진입 150m", PhoneNavMapPolicy.structureBanner(StructureKind.OVERPASS, "", 150.0))
        assertEquals("진출로 90m", PhoneNavMapPolicy.structureBanner(StructureKind.EXIT, "", 88.0))
        assertEquals("합류 구간 200m", PhoneNavMapPolicy.structureBanner(StructureKind.MERGE, "", 200.0))
        // 거리가 멀거나 모르면 거리 부분 생략
        assertEquals("터널 진입", PhoneNavMapPolicy.structureBanner(StructureKind.TUNNEL, "", -1.0))
        assertEquals("터널 진입", PhoneNavMapPolicy.structureBanner(StructureKind.TUNNEL, "", 900.0))
        // 구조물이 없으면 null
        assertNull(PhoneNavMapPolicy.structureBanner(StructureKind.NONE, "", 100.0))
        assertNull(PhoneNavMapPolicy.structureBanner(StructureKind.UNDERPASS, "문학지하차도", 100.0))
        // v4.6 경로 이중 리본 상수
        assertTrue(PhoneNavMapPolicy.ROUTE_CASING_WIDTH > PhoneNavMapPolicy.ROUTE_CORE_WIDTH)
        assertEquals("#08254A", String.format("#%06X", PhoneNavMapPolicy.ROUTE_CASING_COLOR and 0xFFFFFF))
        assertEquals("#1E88E5", String.format("#%06X", PhoneNavMapPolicy.ROUTE_CORE_COLOR and 0xFFFFFF))
    }

    // ── 4. 프로토콜: structureKind/structureName 왕복 ─────────────────────

    @Test
    fun `안경 상태 메시지에 구조물 종류와 이름이 실리고 복원된다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 127.0, bearing = 90f, speed = 10f, accuracy = 5f,
            structureKind = StructureKind.TUNNEL.key, structureName = "원이시루 터널"
        )
        val encoded = ProtocolCodec.encodeState(msg)
        assertTrue(encoded.contains("\"stK\":\"tunnel\""))
        assertTrue(encoded.contains("\"stN\":\"원이시루 터널\""))
        val decoded = ProtocolCodec.decode(encoded) as ParsedMessage.State
        assertEquals("tunnel", decoded.msg.structureKind)
        assertEquals("원이시루 터널", decoded.msg.structureName)
        // 기본값이면 생략(구버전 호환)
        val plain = ProtocolCodec.encodeState(msg.copy(structureKind = "", structureName = ""))
        assertFalse(plain.contains("\"stK\""))
        assertFalse(plain.contains("\"stN\""))
        val decodedPlain = ProtocolCodec.decode(plain) as ParsedMessage.State
        assertEquals("", decodedPlain.msg.structureKind)
        assertEquals("", decodedPlain.msg.structureName)
    }

    @Test
    fun `안경 앱이 구조물 필드를 상태에 반영한다`() {
        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        assertTrue(client.contains("structureKind = parsed.msg.structureKind"))
        assertTrue(client.contains("structureName = parsed.msg.structureName"))
        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(state.contains("val structureKind: String = \"\""))
        assertTrue(state.contains("val structureName: String = \"\""))
        // v0.75: 중앙 AR 은 삭제됐고 지도·화살표·배터리 심볼은 유지
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertNotNull(policy)
        for (sym in listOf("cameraRailTopY", "driveArVisible", "driveArRect")) {
            assertFalse("중앙 AR 심볼 삭제: $sym", policy.contains("fun $sym"))
        }
        assertTrue("핵심 심볼 유지", policy.contains("fun playerArrowAngleDeg"))
    }
}
