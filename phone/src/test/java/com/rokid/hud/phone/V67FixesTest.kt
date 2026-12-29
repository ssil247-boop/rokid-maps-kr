package com.rokid.hud.phone

import com.rokid.hud.shared.guide.HighwayExitPolicy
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
 * v6.7 폰 테스트 — 1·2·5·7·8번 반영과 회귀.
 */
class V67FixesTest {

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
    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val reporter by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText() }
    private val parserSrc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReportParser.kt").readText() }

    // ── 1. 과속 카메라 알림 300m · 탄력 거리 표시 ───────────────────────────

    @Test
    fun `V67_1 과속 카메라 300m 알림과 속도별 탄력 표시를 폰이 쓴다`() {
        assertTrue(svc.contains("private const val CAMERA_LOOKAHEAD_M = com.rokid.hud.shared.guide.SpeedCameraRangePolicy.LOOKAHEAD_M"))
        assertTrue(svc.contains("SpeedCameraRangePolicy.shouldDisplay(bestDist, speedKmhForCamera)"))
        assertTrue(svc.contains("SpeedCameraRangePolicy.shouldAlert(bestDist) && cameraSpoken.add(best.key)"))
        // 탐색 상한이 1,000m + 100m = 1,100m 로 늘었다
        assertEquals(1100.0, com.rokid.hud.shared.guide.SpeedCameraRangePolicy.LOOKAHEAD_M, 0.001)
        // 속도를 모르면 -1 을 넘겨 정책의 '미상 500m' 분기를 쓴다
        assertTrue(svc.contains("val speedKmhForCamera = if (loc.hasSpeed()) speedMps * 3.6f else -1f"))
        // 기존 600m 사전 예고 TTS 와 300m 2차 안내가 그대로 있다
        assertTrue(svc.contains("cameraAdvanceTracker.shouldAnnounce(best.key, bestDist, now)"))
        assertTrue(svc.contains("uiCallback?.onSpeedCameraAlert(bestDist.roundToInt(), limit, best.isMobile)"))
    }

    // ── 2. 음성 제보 파서 ────────────────────────────────────────────────────

    @Test
    fun `V67_2 음성 제보 - 제한속도 팔십·80·백·100으로 변경을 모두 읽는다`() {
        assertEquals(FieldReportCommand.SetSpeedLimit(80), VoiceFieldReportParser.parse("제한속도 80"))
        assertEquals(FieldReportCommand.SetSpeedLimit(80), VoiceFieldReportParser.parse("제한속도 팔십"))
        assertEquals(FieldReportCommand.SetSpeedLimit(80), VoiceFieldReportParser.parse("제한속도 팔십으로 변경"))
        assertEquals(FieldReportCommand.SetSpeedLimit(80), VoiceFieldReportParser.parse("제한 속도를 팔십으로 변경해줘"))
        assertEquals(FieldReportCommand.SetSpeedLimit(100), VoiceFieldReportParser.parse("제한속도 100으로 변경"))
        assertEquals(FieldReportCommand.SetSpeedLimit(100), VoiceFieldReportParser.parse("제한속도 백"))
        assertEquals(FieldReportCommand.SetSpeedLimit(100), VoiceFieldReportParser.parse("제한속도 백으로 변경"))
        assertEquals(FieldReportCommand.SetSpeedLimit(60), VoiceFieldReportParser.parse("제한속도 육십"))
        // "으로 변경"만으로도 숫자가 있으면 제한속도 제보로 본다
        assertEquals(FieldReportCommand.SetSpeedLimit(70), VoiceFieldReportParser.parse("70으로 변경"))
        // 질의는 그대로 질의
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("제한속도 얼마야"))
        // 범위 밖 숫자는 알아듣지 못함(기록 대상)
        assertTrue(VoiceFieldReportParser.parse("제한속도 170") is FieldReportCommand.Unknown)
    }

    @Test
    fun `V67_2b 이동식 카메라는 부분 일치와 오인식도 받아들인다`() {
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 있어"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식카메라"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동 카메라 있어"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식"))
        // 해제 문장은 해제
        assertEquals(FieldReportCommand.SetRoadAlert("mobile_camera", false), VoiceFieldReportParser.parse("이동식 카메라 없어졌어"))
        // 고정식은 이동식으로 보지 않는다
        assertTrue(VoiceFieldReportParser.parse("고정식 카메라 있어") is FieldReportCommand.ReportFixedCamera)
        // 알아듣지 못한 문장도 원문을 담아 Unknown 으로(버리지 않음)
        val unknown = VoiceFieldReportParser.parse("오늘 날씨가 좋네")
        assertTrue(unknown is FieldReportCommand.Unknown)
        assertEquals("오늘 날씨가 좋네", (unknown as FieldReportCommand.Unknown).text)
    }

    @Test
    fun `V67_2c STT 후보 여러 개면 명령으로 읽히는 후보를 고르고 미인식 문장도 기록한다`() {
        assertTrue(reporter.contains("VoiceFieldReportParser.parse(it) !is FieldReportCommand.Unknown"))
        assertTrue(reporter.contains("val best = parsedKnown ?: candidates.firstOrNull().orEmpty()"))
        // v0.71 (FB-03): Unknown 은 recorded_only, 미지원 전환은 unsupported_switch 로 구분 기록
        assertTrue(reporter.contains("unknown -> \"recorded_only\""))
        assertTrue(reporter.contains("unsupported_switch:"))
        // 재요청 루프 제거 — Unknown 확인 문구가 \"다시 한 번 말씀해 주세요\"가 아니다
        assertFalse(svc.contains("음성 제보 내용을 알아듣지 못했습니다. 다시 한 번 말씀해 주세요."))
        assertTrue(svc.contains("음성 제보를 기록했습니다. 확인 후 반영하겠습니다."))
        // 즉시 반영 문구·경로는 그대로
        assertTrue(svc.contains("현재 위치 제한속도를 \${cmd.kmh}킬로로 반영했습니다."))
        assertTrue(svc.contains("이동식 단속 카메라를 등록했습니다. 안경에 이동식 카메라 그림을 표시합니다."))
        // 이동식 카메라 제보 직후 안경 HUD 표시 신호
        assertTrue(svc.contains("mobileCameraNoticeUntilMs = System.currentTimeMillis() + 20_000L"))
        assertTrue(svc.contains("mobileCameraNotice = driving && System.currentTimeMillis() < mobileCameraNoticeUntilMs"))
    }

    // ── 5. 톨게이트 요금 출처 구분 ───────────────────────────────────────────

    @Test
    fun `V67_5 통행료는 실제 경로 요금과 거리 추정을 구분한다`() {
        val est = TollFarePolicy.displayTextWithSource("인천요금소", VehicleClass.ECO_EV, 2100, distM = 420, source = TollFareSource.DISTANCE_ESTIMATE)
        assertTrue(est.contains("인천톨게이트"))
        assertTrue(est.contains("전기차 약 2,100원"))
        assertTrue(est.contains("(예상 요금 · 출처 미확인)"))
        assertTrue(est.contains("420m 전"))
        val real = TollFarePolicy.displayTextWithSource("인천요금소", VehicleClass.GENERAL_1, 3000, distM = 420, source = TollFareSource.TMAP_ROUTE)
        assertTrue(real.contains("(경로 요금)"))
        assertFalse(real.contains("출처 미확인"))
        // 기존 displayText·speech 문구는 그대로 유지(하위 호환)
        assertTrue(TollFarePolicy.displayText("인천톨게이트", VehicleClass.ECO_EV, 2100, 420).contains("전기차 약 2,100원"))
        assertEquals("전방 인천톨게이트입니다. 전기차 기준 통행료는 약 2,100원입니다.", TollFarePolicy.speech("인천요금소", VehicleClass.ECO_EV, 2100))
        // 추정 TTS 는 출처를 밝힌다
        val speechEst = TollFarePolicy.speechWithSource("인천요금소", VehicleClass.ECO_EV, 2100, TollFareSource.DISTANCE_ESTIMATE)
        assertTrue(speechEst.contains("예상 요금이며 출처는 확인되지 않았습니다."))
        assertFalse(TollFarePolicy.speechWithSource("인천요금소", VehicleClass.ECO_EV, 2100, TollFareSource.TMAP_ROUTE).contains("출처"))

        // 경로 결과의 출처 판정 — TMAP totalFare 가 있으면 실제, 없으면 거리 추정
        fun step(road: String, dist: Double) = NavigationStep(
            instruction = "진행", maneuver = "straight", distance = dist, duration = dist / 20,
            locationLat = 37.4, locationLng = 126.7, roadName = road, roadClass = RoadClass.HIGHWAY.key
        )
        val withFare = RouteResult(emptyList(), listOf(step("경인고속도로", 10_000.0)), 10_000.0, 600.0, fareWon = 2100)
        val noFare = RouteResult(emptyList(), listOf(step("경인고속도로", 10_000.0)), 10_000.0, 600.0, fareWon = 0)
        assertEquals(TollFareSource.TMAP_ROUTE, TollgateRouteSupport.fareSource(withFare))
        assertEquals(TollFareSource.DISTANCE_ESTIMATE, TollgateRouteSupport.fareSource(noFare))
        assertEquals(TollFareSource.NONE, TollgateRouteSupport.fareSource(null))

        // 서비스 배선
        assertTrue(svc.contains("tollFareSource = if (driving) tollFareSourceKey else \"\""))
        // v0.89 (#7): 톨게이트 음성은 거리 말머리 2단계(stage1Speech·stage2Speech)로 읽는다
        assertTrue(svc.contains("TollFarePolicy.stage1Speech(approach.distanceM, approach.gate.name, vehicle, fare, fareSource)"))
        assertTrue(svc.contains("TollFarePolicy.stage2Speech(approach.distanceM, approach.gate.name)"))
        assertTrue(svc.contains("TollFarePolicy.displayTextWithSource(tollName, vehicle, tollFareWon, tollDistM, source)"))
    }

    // ── 7. 고속도로 이정표 ──────────────────────────────────────────────────

    @Test
    fun `V67_7 고속도로 이정표는 실제 경로 스텝에서만 만들고 상태로 보낸다`() {
        assertTrue(nav.contains("fun highwayAheads(lat: Double, lng: Double): List<HighwayAheadItem>"))
        assertTrue(nav.contains("HighwaySignboardPolicy.parseMention(it)"))
        assertTrue(nav.contains("return HighwaySignboardPolicy.sanitize(out)"))
        assertTrue(svc.contains("val highwayAheads = if (driving && hasFix && (roadClass.isHighway || highwayGuide != null || entry?.highway?.key == \"enter\" || tmapRoadCategory == 0 || tmapRoadCategory == 1))"))
        assertTrue(svc.contains("highwayAheads = com.rokid.hud.shared.guide.HighwaySignboardPolicy.encode(highwayAheads)"))
        // 라운드트립
        val encoded = com.rokid.hud.shared.guide.HighwaySignboardPolicy.encode(
            listOf(
                com.rokid.hud.shared.guide.HighwayAheadItem("JC", "공항신도시JC", 9800),
                com.rokid.hud.shared.guide.HighwayAheadItem("IC", "금산IC", 5300)
            )
        )
        val s = ProtocolCodec.decode(ProtocolCodec.encodeState(StateMessage(37.49, 126.49, 80f, 22f, 5f, highwayAheads = encoded))) as ParsedMessage.State
        assertEquals(encoded, s.msg.highwayAheads)
    }

    // ── 5. 고속도로 출구 탄력 안내 ──────────────────────────────────────────

    @Test
    fun `V67_5b 고속도로 출구는 속도별 단계로 한 번씩 안내한다`() {
        val guide = HighwayGuide(HighwayGuideKind.EXIT, highwayName = "인천국제공항고속도로", icName = "금산IC", direction = "공항", side = "오른쪽")
        val tracker = HighwayExitVoiceTracker()
        // 90km/h — 2km·1km·500m 단계
        assertNull(tracker.announce(3, guide, 2500.0, 90f))
        val first = tracker.announce(3, guide, 1900.0, 90f)
        // v6.8 (B-01): 단계 상수(2km)가 아니라 실제 남은 거리(1.9km)로 말한다
        assertNotNull(first); assertTrue(first!!.contains("1.9km"))
        assertNull("같은 단계 반복 없음", tracker.announce(3, guide, 1800.0, 90f))
        val second = tracker.announce(3, guide, 950.0, 90f)
        assertNotNull(second); assertTrue(second!!.contains("1km"))
        val third = tracker.announce(3, guide, 480.0, 90f)
        assertNotNull(third); assertTrue(third!!.contains("500m"))
        assertNull(tracker.announce(3, guide, 400.0, 90f))
        // 스텝이 바뀌면 단계 이력 초기화
        assertNotNull(tracker.announce(4, guide, 1900.0, 90f))
        // 저속은 500m·250m
        val slow = HighwayExitVoiceTracker()
        assertNull(slow.announce(1, guide, 900.0, 30f))
        assertNotNull(slow.announce(1, guide, 480.0, 30f))
        assertNotNull(slow.announce(1, guide, 240.0, 30f))
        // 출구가 아닌 안내는 이 추적기가 다루지 않는다
        assertNull(tracker.announce(5, HighwayGuide(HighwayGuideKind.ENTER, highwayName = "경인고속도로"), 500.0, 90f))
        assertNull(tracker.announce(6, null, 500.0, 90f))
        assertEquals(listOf(2000, 1000, 500), HighwayExitPolicy.stageDistancesM(90f))
        // NavigationManager 배선
        assertTrue(nav.contains("private val highwayExitVoice = HighwayExitVoiceTracker()"))
        assertTrue(nav.contains("val exitLine = highwayExitVoice.announce(index, guide, dist, speedKmhForExit)"))
        assertTrue(nav.contains("com.rokid.hud.shared.guide.HighwayExitPolicy.advanceRangeM(speedKmhForExit).toDouble()"))
    }

    // ── 8. 제한속도 오표시 버그 수정 ────────────────────────────────────────

    @Test
    fun `V67_8 제한속도 - 비법정 값·등급 밖 카메라·옛 도로 해시 오표시를 막는다`() {
        val resolver = SpeedLimitResolver()
        // 10단위가 아닌 TMAP 소통 속도(73)는 법정 제한속도로 쓰지 않고 등급 표준값을 쓴다
        assertFalse(RoadCategory.isPlausible(73, 0))
        assertFalse(RoadCategory.isPlausible(43, 5))
        val traffic = resolver.resolve(SpeedLimitInputs(tmapLimitKmh = 73, tmapRoadCategory = 0))
        assertEquals(100, traffic.limitKmh)
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, traffic.source)
        // OSM 의 비법정 값(48: 30mph 변환 등)도 버린다
        assertEquals(60, resolver.resolve(SpeedLimitInputs(osmLimitKmh = 48, tmapRoadCategory = 2)).limitKmh)
        // 카메라 제한값이 도로 등급과 맞지 않으면(고속국도인데 30) 도로값을 덮지 않는다
        val camMismatch = resolver.resolve(SpeedLimitInputs(cameraAheadLimitKmh = 30, osmLimitKmh = 100, tmapRoadCategory = 0))
        assertEquals(100, camMismatch.limitKmh)
        assertEquals(SpeedLimitSource.OSM, camMismatch.source)
        // 등급에 맞는 카메라 값(국도 50)은 그대로 최우선
        assertEquals(SpeedLimitSource.CAMERA_AHEAD, resolver.resolve(SpeedLimitInputs(cameraAheadLimitKmh = 50, osmLimitKmh = 60, tmapRoadCategory = 2)).source)
        // 보호구역: 20 은 존중, 비법정 10 은 버리고 30 상한
        assertEquals(20, resolver.resolve(SpeedLimitInputs(inSchoolZone = true, osmLimitKmh = 20)).limitKmh)
        assertEquals(30, resolver.resolve(SpeedLimitInputs(inSchoolZone = true, osmLimitKmh = 10)).limitKmh)
        // 보호구역에서도 표준노드링크 20 을 존중
        assertEquals(20, resolver.resolve(SpeedLimitInputs(inSchoolZone = true, nodeLinkLimitKmh = 20)).limitKmh)
        // 사용자 오버라이드 범위(10~160)
        assertEquals(SpeedLimitSource.USER_OVERRIDE, resolver.resolve(SpeedLimitInputs(userOverrideKmh = 80)).source)
        assertEquals(-1, resolver.resolve(SpeedLimitInputs(userOverrideKmh = 170)).limitKmh)
        // 표준노드링크도 10단위만
        assertEquals(60, resolver.resolve(SpeedLimitInputs(nodeLinkLimitKmh = 60)).limitKmh)
        // 카메라 제한속도 조회도 비법정 값을 걸러낸다
        val lat0 = 37.50; val lng0 = 127.00
        val oddCam = SpeedCamera(lat0 + 100.0 / 110_540.0, lng0, 73)
        assertEquals(-1, resolver.cameraAheadLimit(listOf(oddCam), lat0, lng0, 0f))

        // 옛 도로 해시(캐시 만료 후 잔류)를 쓰지 않도록 서비스가 유효 캐시일 때만 해시를 쓴다
        assertTrue(svc.contains("val activeRoadHash: Int = if (tmapLimitAtMs > 0 && now - tmapLimitAtMs <= ROAD_LIMIT_TTL_MS &&"))
        assertTrue(svc.contains("cam.roadNameHash != activeRoadHash"))
        // 카메라 제한값의 등급 타당성 검사
        // v0.70 (속도-04): TMAP 등급은 캐시가 유효할 때만 쓰는 effCategory 로 검증한다
        // v0.82 (#8): cameraPlausible 경유 + 보호구역 20~30 예외(cameraLimitAcceptable)
        assertTrue(svc.contains("RoadCategory.cameraPlausible(cameraAheadLimitKmh, effCategory)"))
        assertTrue(svc.contains("val camSpeedPlausible = best.maxspeedKmh > 0 && best.hasSpeedEnforcement &&"))
        assertTrue(svc.contains("SpeedAlertCameraPolicy.cameraLimitAcceptable("))
        // 존재 확인용 소스 계약 — 제한속도 우선순위 함수가 남아 있다
        assertTrue(parserSrc.contains("isMobileCameraReport"))
    }

    @Test
    fun `V67_9 버전 70 과 6_7 그리고 기존 보존 사항`() {
        val phoneGradle = repoFile("phone/build.gradle.kts").readText()
        val glassesGradle = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(phoneGradle.contains("versionCode = 95"))
        assertTrue(phoneGradle.contains("versionName = \"0.89\""))
        assertTrue(glassesGradle.contains("versionCode = 95"))
        assertTrue(glassesGradle.contains("versionName = \"0.89\""))
        // 보존: v6.4.2 전용 BT SPP UUID · v6.5~6.6.2 순정 연동·원문 박스 · 비공개 저장소 기본값
        assertTrue(repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolConstants.kt").readText().contains("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101"))
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText().contains("ssil247-boop/Balni-navi-feedback-"))
    }
}
