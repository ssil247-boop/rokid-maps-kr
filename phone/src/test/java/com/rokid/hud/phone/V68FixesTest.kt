package com.rokid.hud.phone

import com.rokid.hud.shared.guide.HighwaySpeedLimitPolicy
import com.rokid.hud.shared.protocol.HudActionMessage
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
 * v6.8 폰 테스트 — A(1~10) · B 감사 P1 · C(1~6) 반영과 회귀.
 */
class V68FixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val navSrc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val reporter by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText() }
    private val activity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }

    // ── A-05. 음성 제보 파이프라인 ──────────────────────────────────────────
    @Test
    fun `V68_1 피드백 기본 저장소와 종료 시 자동 업로드 예약이 맞물린다`() {
        val fb = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText()
        assertTrue(fb.contains("const val DEFAULT_FEEDBACK_REPO = \"ssil247-boop/Balni-navi-feedback-\""))
        val api = repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText()
        assertTrue(api.contains("android:hint=\"ssil247-boop/Balni-navi-feedback-\""))
        // 내비 종료(stopNavigation)는 자동 종료 설정과 무관하게 피드백 업로드를 예약한다
        assertTrue(svc.contains("try { FeedbackUploadScheduler.enqueue(applicationContext) } catch (_: Exception) {}"))
        assertTrue(svc.contains("private fun handleGlassesVoiceReportText(text: String)"))
        assertTrue(svc.contains("\"voice_report_text\" -> handleGlassesVoiceReportText(text)"))
        // 계획된 스케줄(음성제보 자동 분석)과 저장소·폴더 이름이 맞물린다
        val action = repoFile("scheduled-actions/🎙️-balni-내비-음성제보-자동-분석/action.md").readText()
        assertTrue(action.contains("ssil247-boop/Balni-navi-feedback-"))
        assertTrue(action.contains("feedback/"))
        assertTrue(fb.contains("const val FEEDBACK_FOLDER = \"feedback\""))
    }

    @Test
    fun `V68_2 음성 제보는 SCO 없이 폰 마이크 부분결과 재시도로 듣고 안경 로컬 STT를 병행한다`() {
        // SCO 로 라우팅되면 SpeechRecognizer 가 무음 NO_MATCH — beginListening 에서 startSco() 호출 제거
        val begin = reporter.substringAfter("private fun beginListening(sr: SpeechRecognizer)").substringBefore("private fun completeWithCandidates")
        assertFalse(begin.contains("startSco()"))
        assertTrue(reporter.contains("putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)"))
        assertTrue(reporter.contains("partialText"))
        assertTrue(reporter.contains("retryUsed"))
        assertTrue(reporter.contains("private fun completeWithCandidates("))
        // 안경 원터치: 안내 종료 후에도 음성 제보 + 안경 로컬 STT 병행
        assertTrue(activity.contains("startLocalVoiceReport()"))
        assertTrue(activity.contains("btClient.sendHudAction(\"voice_report_text\", 0, t)"))
        assertTrue(activity.contains("val voiceTapKey = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER"))
        val manifest = repoFile("glasses/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.RECORD_AUDIO"))
    }

    @Test
    fun `V68_3 목적지 음성 의도는 VoiceNavigator로 넘기고 HudAction text 프로토콜이 왕복한다`() {
        val voiceNav = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceNavigator.kt").readText()
        assertTrue(voiceNav.contains("fun onRecognizedText(text: String): Boolean"))
        assertTrue(svc.contains("voiceNavigator?.onRecognizedText(text) == true"))
        val msg = HudActionMessage("voice_report_text", 0, "제한속도 70")
        val decoded = ProtocolCodec.decode(ProtocolCodec.encodeHudAction(msg)) as ParsedMessage.HudAction
        assertEquals("voice_report_text", decoded.msg.action)
        assertEquals("제한속도 70", decoded.msg.text)
        // 구버전(text 없음) 호환
        val plain = ProtocolCodec.decode(ProtocolCodec.encodeHudAction(HudActionMessage("voice_cancel"))) as ParsedMessage.HudAction
        assertEquals("", plain.msg.text)
    }

    // ── A-07 / B-01/B-02/B-03 / C-02~05. 고속도로·회전교차로 ────────────────
    @Test
    fun `V68_4 출구 음성은 실제 거리로 말하고 HUD 출구 범위는 2km다`() {
        val guide = HighwayGuide(HighwayGuideKind.EXIT, highwayName = "인천국제공항고속도로", icName = "금산IC", direction = "공항", side = "오른쪽")
        val tracker = HighwayExitVoiceTracker()
        assertNull(tracker.announce(3, guide, 2500.0, 90f))
        val first = tracker.announce(3, guide, 1900.0, 90f)
        assertNotNull(first); assertTrue(first!!, first.contains("1.9km"))
        assertNull(tracker.announce(3, guide, 1800.0, 90f))
        val second = tracker.announce(3, guide, 950.0, 90f)
        assertNotNull(second); assertTrue(second!!, second.contains("1km"))
        // 속도 회복 시 먼 단계(2km) 재발화 금지
        val recovered = tracker.announce(3, guide, 700.0, 100f)
        assertNull("2km 재발화 금지", recovered)
        // 정체 후 가속 시 실제 거리(1.4km)로 말한다
        val t2 = HighwayExitVoiceTracker()
        assertNull(t2.announce(1, guide, 1900.0, 60f))
        val f2 = t2.announce(1, guide, 1400.0, 95f)
        assertNotNull(f2); assertTrue(f2!!, f2.contains("1.4km"))
        // HUD 출구 범위 2km
        val v53 = repoFile("phone/src/main/java/com/rokid/hud/phone/V53HighwayGuidancePolicy.kt").readText()
        assertTrue(v53.contains("const val EXIT_BANNER_RANGE_M = 2000.0"))
        assertTrue(navSrc.contains("if (guide.kind == HighwayGuideKind.EXIT) V53HighwayGuidancePolicy.EXIT_BANNER_RANGE_M"))
    }

    @Test
    fun `V68_5 네이버 진출 카카오 IC출구 회전교차로 OSRM 출구를 바로잡았다`() {
        val naver = repoFile("phone/src/main/java/com/rokid/hud/phone/NaverDirectionsClient.kt").readText()
        assertTrue(naver.contains("51 -> \"고속도로 진출\""))
        assertTrue(naver.contains("52 -> \"도시고속도로 진입\""))
        assertTrue(naver.contains("53 -> \"도시고속도로 진출\""))
        // v0.70 (화살표-04): 진출/진입 좌우별 매핑
        assertTrue(naver.contains("58, 60, 79 -> \"exit\""))
        assertTrue(naver.contains("67, 69, 80 -> \"exit\""))
        assertTrue(naver.contains("57, 59, 76 -> \"ramp\""))
        assertTrue(naver.contains("66, 68, 77 -> \"ramp\""))
        val kakao = repoFile("phone/src/main/java/com/rokid/hud/phone/KakaoDirectionsClient.kt").readText()
        assertTrue(kakao.contains("if (t.contains(\"회전교차로\") || t.contains(\"회전 교차로\") || t.contains(\"로터리\")) return \"roundabout\""))
        assertTrue(kakao.contains("IC\\\\s*출구"))
        assertTrue(kakao.contains("t.contains(\"회전교차로\") || t.contains(\"회전 교차로\") || t.contains(\"로터리\") -> 72"))
        val osrm = repoFile("phone/src/main/java/com/rokid/hud/phone/OsrmClient.kt").readText()
        assertTrue(osrm.contains("type == \"roundabout turn\" || type == \"exit roundabout\""))
        assertTrue(osrm.contains("m.optInt(\"exit\""))
        assertTrue(osrm.contains("\"exit roundabout\" -> if (exitNumber != null)"))
        val tmap = repoFile("phone/src/main/java/com/rokid/hud/phone/StepVoiceTracker.kt").readText()
        assertTrue(tmap.contains("RoundaboutPolicy.exitLabel(instruction)"))
        val v53 = repoFile("phone/src/main/java/com/rokid/hud/phone/V53HighwayGuidancePolicy.kt").readText()
        assertTrue(v53.contains("고속도로 진출"))
        assertTrue(v53.contains("Regex(\"IC\\\\s*출구\")"))
        assertTrue(v53.contains("HighwaySignboardPolicy.parseMention(t)?.second"))
        // 좌측 출구 기본 문구 중립화
        assertFalse(v53.contains("\"잠시 후 오른쪽 고속도로 출구입니다.\""))
    }

    @Test
    fun `V68_6 연속 회전 주의요망과 ramp exit fork 예고를 판단한다`() {
        assertTrue(NextTurnPreviewPolicy.isTurnStep(NavigationStep("출구", "exit", 100.0, 10.0, 0.0, 0.0)))
        assertTrue(NextTurnPreviewPolicy.isTurnStep(NavigationStep("진입로", "ramp", 100.0, 10.0, 0.0, 0.0)))
        assertTrue(NextTurnPreviewPolicy.isTurnStep(NavigationStep("갈림길", "fork", 100.0, 10.0, 0.0, 0.0)))
        assertTrue(NextTurnPreviewPolicy.isCaution("roundabout", 300.0))
        assertTrue(NextTurnPreviewPolicy.isCaution("sharp_left", 300.0))
        assertTrue(NextTurnPreviewPolicy.isCaution("left", 60.0))
        assertFalse(NextTurnPreviewPolicy.isCaution("left", 150.0))
        // 상태 프로토콜 왕복
        val msg = StateMessage(37.5, 126.7, 0f, 0f, 5f, nextTurnCaution = true, highwayGuideSide = "left")
        val decoded = ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State
        assertTrue(decoded.msg.nextTurnCaution)
        assertEquals("left", decoded.msg.highwayGuideSide)
    }

    // ── A-06 / A-08. 제한속도 정확도 ───────────────────────────────────────
    @Test
    fun `V68_7 공식 고속도로 제한속도 우선과 카메라 등급 가드를 적용한다`() {
        val resolver = SpeedLimitResolver()
        // 고속국도: 공식 CSV 110 이 OSM/TMAP/표준 100 보다 우선
        val official = resolver.resolve(SpeedLimitInputs(
            tmapRoadCategory = 0, osmLimitKmh = 100, tmapLimitKmh = 100, officialHighwayLimitKmh = 110
        ))
        assertEquals(110, official.limitKmh)
        assertEquals(SpeedLimitSource.OFFICIAL_HIGHWAY, official.source)
        // 공식 없으면 기존 100 표준
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, resolver.resolve(SpeedLimitInputs(tmapRoadCategory = 0)).source)
        // 등급 미상(-1)에서 30 카메라 기각
        val lowCam = resolver.resolve(SpeedLimitInputs(cameraAheadLimitKmh = 30, tmapRoadCategory = -1))
        assertEquals(SpeedLimitSource.NONE, lowCam.source)
        // 고속국도 70 램프 카메라 기각 (80~120만)
        val rampCam = resolver.resolve(SpeedLimitInputs(cameraAheadLimitKmh = 70, tmapRoadCategory = 0))
        assertTrue(rampCam.source != SpeedLimitSource.CAMERA_AHEAD)
        assertTrue(RoadCategory.cameraPlausible(80, 0))
        assertFalse(RoadCategory.cameraPlausible(70, 0))
        // 보호구역 가드·공식 CSV 조회 배선
        assertTrue(svc.contains("SchoolZoneGuardPolicy.effective("))
        assertTrue(svc.contains("officialHighwayLimitFor(lat, lng, roadName)"))
        // 실제 탑재 자산(한국도로공사 15085958) 확인
        val asset = repoFile("phone/src/main/assets/highway_speed_limits_15085958.csv").readText()
        val rows = HighwaySpeedLimitPolicy.parseCsv(asset)
        assertTrue("CSV 행 수 ${rows.size}", rows.size >= 90)
        assertTrue(asset.contains("경부선,천안IC ,양재IC,76,110,110"))
        assertEquals(110, HighwaySpeedLimitPolicy.resolveLimit(rows, "경부고속도로", listOf("천안IC", "양재IC")))
    }

    // ── A-09 / C. 경인고속도로 인천대로 · 도보/자전거 · 대중교통 ────────────
    @Test
    fun `V68_8 즐겨찾기 흐름과 인천대로 도보자전거 대중교통 개선이 반영됐다`() {
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        // 우리집·회사 터치 → 장소 시트(도착) → 이동수단 → 길안내/모의주행
        val shortcut = main.substringAfter("private fun onHomeWorkShortcutTapped(slot: HomeWorkSlot)").substringBefore("private fun startNavigationTo")
        assertTrue(shortcut.contains("showPlaceSheet(dest)"))
        assertFalse(shortcut.contains("startNavigationTo(SearchResult"))
        // 경인고속도로 인천대로는 고속도로가 아니다
        val v53 = repoFile("phone/src/main/java/com/rokid/hud/phone/V53HighwayGuidancePolicy.kt").readText()
        assertTrue(v53.contains("GENERALIZED_OLD_HIGHWAY_NAMES = listOf(\"인천대로\")"))
        assertTrue(v53.contains("CITY_EXPRESSWAY_NAMES"))
        assertFalse(V53HighwayGuidancePolicy.isHighwayName("인천대로"))
        assertTrue(V53HighwayGuidancePolicy.isHighwayName("경인고속도로"))
        assertTrue(V53HighwayGuidancePolicy.isHighwayName("올림픽대로"))
        // 도보·자전거 원칙
        assertTrue(WalkSafetyPolicy.WALKING_START_NOTICE.contains("인도와 횡단보도"))
        assertTrue(WalkSafetyPolicy.WALKING_START_NOTICE.contains("무단횡단은 안내하지 않습니다"))
        assertTrue(WalkSafetyPolicy.BICYCLE_START_NOTICE.contains("자전거도로를 우선"))
        assertTrue(WalkSafetyPolicy.BICYCLE_START_NOTICE.contains("일반도로로 안내"))
        assertTrue(WalkSafetyPolicy.suppressesVehicleGuidance("bicycle"))
        assertTrue(navSrc.contains("WalkSafetyPolicy.WALKING_START_NOTICE"))
        assertTrue(navSrc.contains("WalkSafetyPolicy.BICYCLE_START_NOTICE"))
        // v0.69 (2): 시내 구간 ODsay -99 원인이던 SearchType=1·searchDttm 를 제거하고 도시내 기본 조회로 되돌림
        val odsay = repoFile("phone/src/main/java/com/rokid/hud/phone/OdsayTransitClient.kt").readText()
        assertTrue(odsay.contains("buildRequestUrl(fromLat, fromLng, toLat, toLng, key)"))
        assertFalse(odsay.contains("SearchType=1"))
        assertFalse(odsay.contains("searchDttm="))
        // 공사·통제 제보는 로컬 HUD 알림 + 중계 경로 유지
        assertTrue(svc.contains("roadAlertStore.add(kind, p.first, p.second)"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/RoadReport.kt").readText().contains("construction"))
    }

    @Test
    fun `V68_9 버전 71 과 6_8 그리고 보존 항목이 남아 있다`() {
        val phoneGradle = repoFile("phone/build.gradle.kts").readText()
        val glassesGradle = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(phoneGradle.contains("versionCode = 76"))
        assertTrue(phoneGradle.contains("versionName = \"0.71.2\""))
        assertTrue(glassesGradle.contains("versionCode = 76"))
        assertTrue(glassesGradle.contains("versionName = \"0.71.2\""))
        // 절대 보존: BT SPP UUID · 원문 박스 · 비공개 저장소 · 서명 해시 0
        assertTrue(repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolConstants.kt").readText().contains("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNotificationDiagnostic.kt").readText().contains("formatRawPreview"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText().contains("ssil247-boop/Balni-navi-feedback-"))
    }
}
