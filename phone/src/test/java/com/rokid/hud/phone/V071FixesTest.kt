package com.rokid.hud.phone

import com.rokid.hud.shared.guide.CenterManeuverPolicy
import com.rokid.hud.shared.guide.ReroutePolicy
import com.rokid.hud.shared.guide.SchoolZoneGuardPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.71 phone 회귀 테스트 —
 * DG-01/DG-06(TMAP 등급 게이트·보호구역 가드) · FB-02(crash_log 버전 분리) · FB-03("50km" 단축 명령·미지원 전환) ·
 * FB-04(오디오 진단) · FB-05(좌표 0,0 폴백) · SIGN-01/EYE-01 배선 · REROUTE-01 · WALK-01(폰 지도 2배).
 */
class V071FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val service: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val navManager: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val mainActivity: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }

    // ── DG-01 · DG-06 ─────────────────────────────────────────────────
    @Test
    fun `V071_DG01 TMAP 도로등급은 300m 30초 동안 유지되고 무효면 바로 재조회한다`() {
        // 등급 유효 창: 300m · 30초 · 0..12
        assertTrue(TmapRoadLimitGate.categoryValid(0, 0.0, 6))
        assertTrue(TmapRoadLimitGate.categoryValid(29_000, 299.0, 6))
        assertFalse(TmapRoadLimitGate.categoryValid(30_001, 10.0, 6))
        assertFalse(TmapRoadLimitGate.categoryValid(1_000, 301.0, 6))
        assertFalse(TmapRoadLimitGate.categoryValid(0, 0.0, -1))
        // 속도값 유효 창은 기존 80m 유지
        assertTrue(TmapRoadLimitGate.speedValid(1_000, 80.0, turned = false))
        assertFalse(TmapRoadLimitGate.speedValid(1_000, 81.0, turned = false))
        assertFalse(TmapRoadLimitGate.speedValid(1_000, 10.0, turned = true))
        // 재조회: 무효면 1.5초만 지나면 바로, 유효하면 기존 15초 간격
        assertTrue(TmapRoadLimitGate.shouldQuery(querying = false, sinceLastQueryMs = 1_500, valid = false, moveNeeded = true))
        assertFalse(TmapRoadLimitGate.shouldQuery(querying = false, sinceLastQueryMs = 1_000, valid = false, moveNeeded = true))
        assertFalse(TmapRoadLimitGate.shouldQuery(querying = true, sinceLastQueryMs = 9_999, valid = false, moveNeeded = true))
        assertFalse(TmapRoadLimitGate.shouldQuery(querying = false, sinceLastQueryMs = 5_000, valid = true, moveNeeded = true))
        assertTrue(TmapRoadLimitGate.shouldQuery(querying = false, sinceLastQueryMs = 15_000, valid = true, moveNeeded = true))
        assertFalse(TmapRoadLimitGate.shouldQuery(querying = false, sinceLastQueryMs = 20_000, valid = true, moveNeeded = false))
    }

    @Test
    fun `V071_DG01 50~100kmh 주행 30초 동안 도로등급이 한 번도 -1 로 떨어지지 않는다`() {
        // v0.70 은 50km/h 에서 80m(5.8초) 지나면 등급이 -1 로 떨어져 50↔미상 깜빡임(유효 33%)
        for (kmh in listOf(30.0, 50.0, 60.0, 80.0, 100.0)) {
            val blinks = TmapRoadLimitGate.countCategoryBlinkTicks(kmh, 30, category = 6, responseMs = 300L)
            assertEquals("${kmh}km/h 등급 깜빡임", 0, blinks)
        }
        // 응답이 늦어져도(1.5초) 100km/h 에서 300m 안에 응답이 오면 유지
        assertEquals(0, TmapRoadLimitGate.countCategoryBlinkTicks(100.0, 30, category = 6, responseMs = 1_500L))
        // 등급이 계속 유예되면 300m 밖에서 -1 로 떨어진다(옛 도로 등급 무기한 잔류 방지)
        assertFalse(TmapRoadLimitGate.categoryValid(1_000, 400.0, 6))
    }

    @Test
    fun `V071_DG01 등급이 유지되면 OSM 30 이 검증 없이 통과하지 않는다`() {
        // 등급 6(주요도로) 유지 중 OSM 30 은 상식 범위(40~80) 밖 → 거부, TMAP 50 채택
        val kept = SpeedLimitResolver().resolve(
            SpeedLimitInputs(osmLimitKmh = 30, tmapLimitKmh = 50, tmapRoadCategory = 6)
        )
        assertEquals(50, kept.limitKmh)
        // 등급이 -1 로 떨어지면(v0.70 무효 창 재현) OSM 30 이 통과해 버리는 문제 → 게이트가 이를 막는다
        val dropped = SpeedLimitResolver().resolve(
            SpeedLimitInputs(osmLimitKmh = 30, tmapLimitKmh = 50, tmapRoadCategory = -1)
        )
        assertEquals(30, dropped.limitKmh)
    }

    @Test
    fun `V071_DG01 DG06 서비스가 유효 창 등급으로 보호구역 가드를 판단한다`() {
        assertTrue(service.contains("private fun effectiveTmapCategory(lat: Double, lng: Double): Int"))
        assertTrue(service.contains("val effectiveCategory = effectiveTmapCategory(lat, lng)"))
        val guard = service.substringAfter("private fun updateSchoolZoneState(loc: Location)")
            .substringBefore("private fun updateRestAreaState") // 실패 시 전체 검사용 안전장치
        val block = service.substring(service.indexOf("SchoolZoneGuardPolicy.effective(") - 200,
            service.indexOf("SchoolZoneGuardPolicy.effective(") + 250)
        assertTrue("보호구역 가드가 유효 등급 사용", block.contains("effectiveTmapCategory(loc.latitude, loc.longitude)"))
        assertFalse("raw tmapRoadCategory 직접 전달 금지", block.contains("st.distanceM, tmapRoadCategory,"))
        // 가드 정책 자체 회귀 — 고속 출구 후 등급 0 잔류(무효 처리 → -1) 은 zoneEvidence 없으면 금지
        assertFalse(SchoolZoneGuardPolicy.effective(true, 25, 0, false))
        assertTrue(SchoolZoneGuardPolicy.effective(true, 25, 6, false))
        assertFalse(SchoolZoneGuardPolicy.effective(true, 100, 6, false))
    }

    // ── FB-02 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_FB02 crash_log 에 발생 버전과 시각을 분리 기록한다`() {
        val t = IllegalStateException("lateinit etOpinetKey")
        val entry = CrashRecorder.formatEntry(1_700_000_000_000L, "main", t, "0.71")
        assertTrue(entry.contains("· ver=0.71 · thread=main"))
        assertTrue(entry.contains("═══ "))
        val (ver, at) = CrashRecorder.latestEntryMeta(entry)
        assertEquals("0.71", ver)
        assertTrue(at.isNotEmpty())
        // 버전 없이 남긴 옛 기록은 ver="" 로 읽힌다
        val old = CrashRecorder.formatEntry(1_700_000_000_000L, "main", t)
        assertEquals("", CrashRecorder.latestEntryMeta(old).first)
        // 최신 기록이 마지막 줄에 오면 그 버전을 고른다
        val merged = old + entry
        assertEquals("0.71", CrashRecorder.latestEntryMeta(merged).first)
        // 소스 계약: install 이 버전 변경 시 초기화하고, append 가 버전을 넘긴다
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/CrashRecorder.kt").readText()
        assertTrue(src.contains("fun clearIfVersionChanged(context: Context, appVersion: String): Boolean"))
        assertTrue(src.contains("clearIfVersionChanged(appContext, versionName)"))
        assertTrue(src.contains("append(appContext, thread.name, throwable, currentVersion(appContext))"))
        // 피드백 로그 꼬리에 crashAppVersion 이 적힌다
        assertTrue(service.contains("crashAppVersion="))
        val tailFn = service.substringAfter("private fun feedbackLogTail(): String").substringBefore("private fun initVoiceNavigator")
        assertTrue(tailFn.contains("CrashRecorder.latestEntryMeta(text)"))
    }

    // ── FB-03 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_FB03 단축 제한속도 명령 50km 와 60킬로 를 제보로 인식한다`() {
        val p1 = VoiceFieldReportParser.parse("50km")
        assertEquals(FieldReportCommand.SetSpeedLimit(50), p1)
        val p2 = VoiceFieldReportParser.parse("60킬로")
        assertEquals(FieldReportCommand.SetSpeedLimit(60), p2)
        val p3 = VoiceFieldReportParser.parse("70 km")
        assertEquals(FieldReportCommand.SetSpeedLimit(70), p3)
        // 기존 "제한속도 50" 도 그대로
        assertEquals(FieldReportCommand.SetSpeedLimit(50), VoiceFieldReportParser.parse("제한속도 50으로 수정"))
        // 범위 밖(5km)은 제한속도 제보가 아니다
        assertTrue(VoiceFieldReportParser.parse("5km") is FieldReportCommand.Unknown)
        assertNotNull(VoiceFieldReportParser.parseBareSpeedKmh("50km"))
    }

    @Test
    fun `V071_FB03 미지원 언어 전환 발화를 Unknown 과 구분해 기록한다`() {
        val c1 = VoiceFieldReportParser.parse("일어로 바꿔")
        assertTrue("일어로 바꿔 → UnsupportedSwitch: $c1", c1 is FieldReportCommand.UnsupportedSwitch)
        assertEquals("language", (c1 as FieldReportCommand.UnsupportedSwitch).kind)
        val c2 = VoiceFieldReportParser.parse("영어로 바꿔줘")
        assertTrue(c2 is FieldReportCommand.UnsupportedSwitch)
        // Unknown 으로 흘러 목적지 음성 대화로 오안내되지 않는다(서비스 분기 존재)
        assertTrue(service.contains("is FieldReportCommand.UnsupportedSwitch ->"))
        val reporter = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText()
        assertTrue(reporter.contains("cmd as? FieldReportCommand.UnsupportedSwitch"))
        assertTrue(reporter.contains("unsupported_switch:"))
    }

    // ── FB-04 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_FB04 오디오 입력 진단과 재시도 시 STT 단독 마이크`() {
        val silent = ByteArray(6400)
        assertTrue(VoiceAudioCheck.isSilent(silent))
        assertEquals(0, VoiceAudioCheck.rms(silent))
        val tone = ByteArray(6400) { i -> if (i % 2 == 0) 0x40 else 0x30 } // 약 0x3040 샘플
        assertFalse(VoiceAudioCheck.isSilent(tone))
        assertTrue(VoiceAudioCheck.rms(tone) > VoiceAudioCheck.SILENCE_RMS_THRESHOLD)
        val d = VoiceAudioCheck.describe(silent)
        assertTrue(d.contains("sr=16000"))
        assertTrue(d.contains("silent=yes"))
        assertTrue(d.contains("perm=ok"))
        assertTrue(VoiceAudioCheck.describe(null, permissionGranted = false).contains("perm=denied"))
        val rep = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText()
        // 권한 사전 점검 · 재시도 시 직접 녹음 중지(STT 단독) · 새 recognizer · 입력 소스 폴백
        assertTrue(rep.contains("Manifest.permission.RECORD_AUDIO"))
        assertTrue(rep.contains("directRecordDisabled = true"))
        assertTrue(rep.contains("recreateRecognizer("))
        assertTrue(rep.contains("MediaRecorder.AudioSource.MIC"))
        assertTrue(rep.contains("audioSuffix(directPcm)"))
    }

    // ── FB-05 ─────────────────────────────────────────────────────────
    @Test
    fun `V071_FB05 좌표 0,0 제보는 직전 유효 좌표로 폴백하고 fix 나이를 남긴다`() {
        assertTrue(service.contains("private fun rememberValidFix(lat: Double, lng: Double, wallMs: Long)"))
        assertTrue(service.contains("private fun lastSavedValidFix(): Pair<Double, Double>?"))
        assertTrue(service.contains("latFallback = fallback"))
        assertTrue(service.contains("fixAgeMs = fixAge"))
        assertTrue(service.contains("crashAppVersion = crash.first"))
        assertTrue(service.contains("rememberValidFix(fixLat, fixLng, lastFixWallMs)"))
        // JSON 에 필드가 실린다
        val json = VoiceFeedbackPolicy.buildJson(
            VoiceFeedbackMeta(epochMs = 1L, lat = 37.5, lng = 126.7, latFallback = true, fixAgeMs = 1_907_650L, crashAppVersion = "6.6.2"),
            hasAudio = false
        )
        assertTrue(json.contains("\"latFallback\":true"))
        assertTrue(json.contains("\"lastFixAgeMs\":1907650"))
        assertTrue(json.contains("\"crashAppVersion\":\"6.6.2\""))
    }

    // ── SIGN-01 · EYE-01 · REROUTE-01 · WALK-01 배선 ──────────────────
    @Test
    fun `V071_배선 방면 표지판·눈 피로 방지·즉시 재탐색·도보 2배 확대`() {
        // SIGN-01: 두 State 빌더 모두 + 프로토콜 왕복
        assertTrue(service.contains("signBoard = if (driving) signBoardEncoded(turn, rawManeuver"))
        assertTrue(service.contains("eyeMode = eyeModeNow()"))
        assertTrue(service.contains("eyeBadge = eyeBadgeNow()"))
        assertTrue(service.contains("private fun eyeModeNow("))
        assertTrue(service.contains("private fun eyeBadgeNow("))
        val msg = StateMessage(37.5, 126.7, 10f, 5f, 5f)
            .copy(signBoard = "0;250;L~청라~인천공항·영종~;S~검단~~;R~계양~~", eyeMode = 3, eyeBadge = "20분 주행 · 눈을 잠시 쉬어 주세요")
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertTrue(decoded.signBoard.contains("청라"))
        assertEquals(3, decoded.eyeMode)
        assertTrue(decoded.eyeBadge.contains("20분"))
        // 설정 토글 UI·배선
        assertTrue(mainActivity.contains("switchEyeComfort = findViewById(R.id.switchEyeComfort)"))
        assertTrue(mainActivity.contains("EyeComfortSetting.load(this)"))
        val xml = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        assertTrue(xml.contains("@+id/switchEyeComfort"))
        // REROUTE-01: 최소 쿨다운(3초) + ReroutePolicy 즉시 재탐색
        assertTrue(navManager.contains("ReroutePolicy.shouldReroute("))
        assertTrue(navManager.contains("ReroutePolicy.nextConsecutive("))
        assertTrue(navManager.contains("rerouting immediately"))
        assertEquals(3_000L, ReroutePolicy.MIN_COOLDOWN_MS)
        // WALK-01: 폰 지도 도보 2배(차량 1.0)
        assertEquals(2.0f, PhoneNavMapPolicy.mapScale(true), 0.0001f)
        assertEquals(1.0f, PhoneNavMapPolicy.mapScale(false), 0.0001f)
        assertTrue(mainActivity.contains("applyPhoneWalkMapScale(walking)"))
        // HUD-01: 두 빌더 모두 원본 길안내(currentManeuver/currentInstruction) 기준 (v0.76: 회전 완료 뒤 다음 회전으로 대체 분기 추가)
        assertTrue(service.contains("nav?.currentManeuver.orEmpty(),"))
        assertTrue(service.contains("navigationManager?.currentManeuver.orEmpty(),"))
        assertTrue(service.contains("CenterTurnClearPolicy.effectiveNextManeuver("))
        // APT-01: 아파트 레이어 외곽선 + 폰 지도 레이어 표시
        val place = repoFile("phone/src/main/java/com/rokid/hud/phone/PlaceDetailClient.kt").readText()
        assertTrue(place.contains("ApartmentOutlinePolicy.parseOverpass(body, lat, lng)"))
        assertTrue(place.contains("ApartmentOutlinePolicy.encode(site.polygons)"))
        assertTrue(mainActivity.contains("PlaceOutlineCodec.decodeLayered(encoded)"))
    }

    @Test
    fun `V071_완결성 lateinit·권한 누락 방어와 오프라인 크래시 없음 계약`() {
        // 새로 만든 정책·헬퍼는 예외를 삼켜 오프라인·센서 없음에서도 상태 전송이 죽지 않는다
        assertTrue(service.contains("private fun signBoardEncoded("))
        val sb = service.substringAfter("private fun signBoardEncoded(").substringBefore("private fun buildVoiceFeedbackMeta")
        assertTrue(sb.contains("catch (_: Exception) { \"\" }"))
        assertTrue(service.contains("EyeComfortSetting.loadCached(applicationContext, nowMs) } catch (_: Exception) { false }"))
        // 마이크 권한 없으면 error=7 대신 원인을 바로 알린다
        val rep = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText()
        assertTrue(rep.contains("if (!permissionGranted) {"))
    }
}
