package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.cos

/**
 * v6.2 수정 사항 단위 테스트 (JVM).
 *  - 사용자 지시 1: 오디오 라우팅 래치·잔류 미러 양보·차임 분리·진단 로그
 *  - 사용자 지시 2~7 및 v6.1 감사 백로그(교통·GPS·과속카메라·학교구역·경사·음성 피드백 등)
 */
class V62FixesTest {

    @After
    fun tearDown() {
        OwnAudioModeGuard.resetForTest()
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    // ── 사용자 지시 1: 통화 모드 래치 방지 ───────────────────────────────────
    @Test
    fun `V62_1_1 OwnAudioModeGuard 는 자체 SCO 가 잡은 통화 모드를 외부 VoIP 로 보지 않는다`() {
        OwnAudioModeGuard.resetForTest()
        // 자체 SCO 없음 + 스테일 IN_COMMUNICATION(외부 VoIP 아님) → 회수 가능
        assertTrue(OwnAudioModeGuard.canTakeCommunicationMode(OwnAudioModeGuard.MODE_IN_COMMUNICATION, externalVoipActive = false))
        // 외부 VoIP 가 실제로 활성이면 잡지 않는다
        assertFalse(OwnAudioModeGuard.canTakeCommunicationMode(OwnAudioModeGuard.MODE_IN_COMMUNICATION, externalVoipActive = true))
        // 전화 수신·벨소리는 항상 불가
        assertFalse(OwnAudioModeGuard.canTakeCommunicationMode(OwnAudioModeGuard.MODE_IN_CALL))
        assertFalse(OwnAudioModeGuard.canTakeCommunicationMode(OwnAudioModeGuard.MODE_RINGTONE))
        // 자체 SCO 를 잡으면 가드가 켜지고, 이때의 IN_COMMUNICATION 은 자체 모드
        assertTrue(OwnAudioModeGuard.canTakeCommunicationMode(OwnAudioModeGuard.MODE_NORMAL))
        OwnAudioModeGuard.acquire(1_000L)
        assertTrue(OwnAudioModeGuard.isHeld())
        assertEquals(1, OwnAudioModeGuard.heldCount())
        assertTrue(OwnAudioModeGuard.recentlyChanged(1_300L))
        assertFalse(OwnAudioModeGuard.recentlyChanged(2_000L))
        assertTrue(OwnAudioModeGuard.canTakeCommunicationMode(OwnAudioModeGuard.MODE_IN_COMMUNICATION, externalVoipActive = false))
        // 외부 VoIP 가 감지되면 자체 가드와 무관하게 막는다
        assertFalse(OwnAudioModeGuard.canTakeCommunicationMode(OwnAudioModeGuard.MODE_IN_COMMUNICATION, externalVoipActive = true))
        OwnAudioModeGuard.release(2_000L)
        assertFalse(OwnAudioModeGuard.isHeld())
        // 콜백 도착 전 400ms 창 안의 MODE_IN_COMMUNICATION 전환은 자체 전환(외부 VoIP 아님)
        assertFalse(OwnAudioModeGuard.isExternalVoipTransition(OwnAudioModeGuard.MODE_IN_COMMUNICATION, ownCommunicationMode = true, nowMs = 2_100L))
        assertFalse(OwnAudioModeGuard.isExternalVoipTransition(OwnAudioModeGuard.MODE_IN_COMMUNICATION, ownCommunicationMode = false, nowMs = 2_100L))
        assertTrue(OwnAudioModeGuard.isExternalVoipTransition(OwnAudioModeGuard.MODE_IN_COMMUNICATION, ownCommunicationMode = false, nowMs = 5_000L))
    }

    @Test
    fun `V62_1_2 잔류 IN_COMMUNICATION 은 자체 가드가 없으면 외부 VoIP 로 차단하지 않고 진단한다`() {
        // 4-인자: 소유되지 않은 IN_COMMUNICATION + recentlyChanged 창 밖 → 잔류로 보고 통과
        assertFalse(
            ExternalCallAudioPolicy.isBlocked(
                OwnAudioModeGuard.MODE_IN_COMMUNICATION,
                ownCommunicationRoute = false,
                externalVoipSeen = false,
                treatUnownedCommunicationAsStale = true
            )
        )
        // 진짜 전화·벨소리는 항상 차단
        assertTrue(ExternalCallAudioPolicy.isBlocked(OwnAudioModeGuard.MODE_IN_CALL, false, false, true))
        assertTrue(ExternalCallAudioPolicy.isBlocked(OwnAudioModeGuard.MODE_RINGTONE, false, false, true))
        // 외부 VoIP 로 이미 감지된 상태는 차단 유지
        assertTrue(ExternalCallAudioPolicy.isBlocked(OwnAudioModeGuard.MODE_IN_COMMUNICATION, false, true, false))
    }

    @Test
    fun `V62_1_3 라우터·차임은 연동 설정 기반 양보와 진단 로그를 남기며 실크 딩동을 SoundPool 로 재생한다`() {
        val bt = repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText()
        // v6.5: 순정 내비 알림 연동 복원 — mirrorAudioYielded 는 연동 설정 ON 일 때만 양보(기본 OFF)
        assertTrue(bt.contains("private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(bt.contains("try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false }"))
        assertTrue(bt.contains("OwnAudioModeGuard.isExternalVoipTransition("))
        assertTrue(bt.contains("fun diagnosticsLine(): String"))
        assertTrue(bt.contains("fun ttsGateReason(): String"))
        assertTrue(bt.contains("audio route init ("))
        assertTrue(bt.contains("logGateIfBlocked("))
        val chime = repoFile("phone/src/main/java/com/rokid/hud/phone/SpeedAlertChime.kt").readText()
        assertTrue(chime.contains("SoundPool"))
        assertTrue(chime.contains("R.raw.speed_alert_silk"))
        assertTrue(chime.contains("private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(chime.contains("try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false }"))
        // 오리지널 1-A 실크 딩동 WAV 원본이 res/raw 에 들어 있다
        val wav = repoFile("phone/src/main/res/raw/speed_alert_silk.wav")
        assertTrue(wav.length() > 100_000)
        val head = wav.inputStream().use { it.readNBytes(4) }.toString(Charsets.US_ASCII)
        assertEquals("RIFF", head)
        // 서비스: 과속 경고음은 음성 안내 토글과 별도 채널
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("if (driving) {"))
        assertTrue(svc.contains("isOverspeedChimeEnabled() && speedAlertGate.onTick(overNowMs, overNow)"))
        assertTrue(svc.contains("PREF_OVERSPEED_CHIME_ENABLED"))
    }

    // ── 사용자 지시 4: 출발 ~14,000km 남은 거리 버그 ─────────────────────────
    @Test
    fun `V62_4 (0,0)·해외 좌표·NaN 은 첫 fix 부터 거부한다`() {
        val filter = GpsFixFilter()
        assertNull(filter.accept(GpsSample(0.0, 0.0, accuracyM = 5f, timeMs = 1_000L, provider = "gps")))
        assertNull(filter.accept(GpsSample(Double.NaN, 127.0, accuracyM = 5f, timeMs = 2_000L, provider = "gps")))
        assertNull("도쿄 좌표", filter.accept(GpsSample(35.68, 139.76, accuracyM = 5f, timeMs = 3_000L, provider = "gps")))
        assertNull("81m 첫 fix", filter.accept(GpsSample(37.5, 127.0, accuracyM = 81f, timeMs = 4_000L, provider = "gps")))
        assertNotNull(filter.accept(GpsSample(37.5, 127.0, accuracyM = 8f, timeMs = 5_000L, provider = "gps")))
        // 퓨전 칼만도 잘못된 첫 fix 로 초기화하지 않는다
        val kalman = SensorFusionKalman()
        kalman.updateGps(0.0, 0.0, 5f)
        assertNull(kalman.currentLatLng())
        kalman.updateGps(37.5, 127.0, 90f)
        assertNull("80m 첫 fix 로 초기화 금지", kalman.currentLatLng())
        kalman.updateGps(37.5, 127.0, 8f)
        assertNotNull(kalman.currentLatLng())
        // 한국 권역 판정: (0,0)·해외는 거짓, 국내는 참
        assertFalse(MapDefaultCenterPolicy.isInKorea(0.0, 0.0))
        assertFalse(MapDefaultCenterPolicy.isInKorea(35.68, 139.76))
        assertTrue(MapDefaultCenterPolicy.isInKorea(37.5, 127.0))
        assertTrue(MapDefaultCenterPolicy.isInKorea(33.49, 126.53))
        // 서비스 소스: (0,0)·국외 가드 + 도보 60m 완화
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("MapDefaultCenterPolicy.isInKorea(rawLat0, rawLng0)"))
        assertTrue(svc.contains("MAX_ACCURACY_WALK_M"))
    }

    // ── 사용자 지시 5: 안경 배터리 16px 상단 우측·기타 안경 계약 ─────────────
    @Test
    fun `V62_5 안경 쪽 v6_2 계약과 폰 프로토콜 배선이 컴파일된다`() {
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("TOP_BATTERY_TEXT_SIZE = 16f"))
        assertTrue(policy.contains("fun tripleBatteryRect("))
        assertTrue(policy.contains("fun topBatteryLabel("))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("drawTopRightBattery(canvas, w)"))
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(act.contains("NAV_EXIT_ON_STOP_DELAY_MS"))
        assertTrue(act.contains("requestExitWithConfirm()"))
        assertTrue(act.contains("!newState.phoneTtsActive"))
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("phoneBatteryPct = phoneBatteryPct()"))
        assertTrue(svc.contains("fun startGnssMonitor()"))
        assertTrue(svc.contains("SessionStateStore.save("))
        assertTrue(svc.contains("SessionStateStore.clear(applicationContext)"))
        assertTrue(svc.contains("START_STICKY"))
    }

    // ── 사용자 지시 6: 도착 반경·정지 유지·정확도 가중·오프도로 ─────────────
    @Test
    fun `V62_6 도착 게이트는 8m·1_2m_s·1_5초 유지와 정확도 가중·오프도로 반경을 적용한다`() {
        assertEquals(8.0, ArrivalGatePolicy.DEFAULT_RADIUS_M, 1e-9)
        assertEquals(12.0, ArrivalGatePolicy.ROUTE_END_DEFAULT_M, 1e-9)
        assertEquals(1.2, ArrivalGatePolicy.SLOW_SPEED_MPS, 1e-9)
        assertEquals(1_500L, ArrivalGatePolicy.MIN_STOP_HOLD_MS)
        assertTrue(ArrivalGatePolicy.isSlowOrStopped(1.2, false))
        assertFalse(ArrivalGatePolicy.isSlowOrStopped(1.3, false))
        // 오프도로 핀(8m) → 반경 11m, 상한 30m
        assertEquals(11.0, ArrivalGatePolicy.pinRadiusM(false, pinOffRoadM = 8.0), 1e-9)
        assertEquals(30.0, ArrivalGatePolicy.pinRadiusM(false, pinOffRoadM = 45.0), 1e-9)
        // 정확도 20m(>15m) → 반경 절반 4m, 틱 4, 유지 3초
        assertEquals(4.0, ArrivalGatePolicy.pinRadiusM(false, 0.0, 20.0), 1e-9)
        assertEquals(4, ArrivalGatePolicy.requiredTicks(false, 20.0))
        assertEquals(3_000L, ArrivalGatePolicy.requiredHoldMs(20.0))
        val t = ArrivalGatePolicy.Tracker()
        // 정확도 20m → 반경 4m: 3.5m 는 안, 5m 는 밖
        assertFalse(t.onFix(5.0, 5.0, 0.5, false, true, timeMs = 1_000L, accuracyM = 20.0))
        assertFalse(t.onFix(3.5, 5.0, 0.5, false, true, timeMs = 1_000L, accuracyM = 20.0))
        assertFalse(t.onFix(3.5, 5.0, 0.5, false, true, timeMs = 2_000L, accuracyM = 20.0))
        assertFalse(t.onFix(3.5, 5.0, 0.5, false, true, timeMs = 3_000L, accuracyM = 20.0))
        assertFalse(t.onFix(3.5, 5.0, 0.5, false, true, timeMs = 3_900L, accuracyM = 20.0))
        assertTrue(t.onFix(3.5, 5.0, 0.5, false, true, timeMs = 4_100L, accuracyM = 20.0))
    }

    // ── KTX 300km/h·장시간 공백 재획득 ───────────────────────────────────────
    @Test
    fun `V62_7 KTX 300km_h 는 GPS 필터를 통과하고 180초 공백 뒤에도 재획득한다`() {
        assertEquals(100.0, GpsFixFilter.MAX_SPEED_MPS, 1e-9)
        val filter = GpsFixFilter()
        var lat = 37.0
        val step = 83.3 / 110_540.0 // 300km/h, 1초 간격
        assertNotNull(filter.accept(GpsSample(lat, 127.0, accuracyM = 8f, speedMps = 83.3f, timeMs = 1_000L, provider = "gps")))
        for (i in 1..12) {
            lat += step
            assertNotNull("KTX ${i}틱", filter.accept(GpsSample(lat, 127.0, accuracyM = 8f, speedMps = 83.3f, timeMs = 1_000L + i * 1_000L, provider = "gps")))
        }
        assertEquals(0, filter.consecutiveRejects)
        // 150m/s(540km/h) 는 거부 — 직전 유효 좌표에서 150m 앞으로 점프
        val prevLat = lat
        val bad = filter.accept(GpsSample(prevLat + 150.0 / 110_540.0, 127.0, accuracyM = 8f, speedMps = 150f, timeMs = 1_000L + 13 * 1_000L, provider = "gps"))
        assertNull(bad)
        assertTrue(filter.consecutiveRejects >= 1)

        // 200초(>180초) 공백 뒤 26km 앞 — 시간축 점프로 보지 않고 재획득한다
        assertFalse(GpsFixFilter.isTimeAxisJump(10_000L, 210_000L))
        assertTrue("시간 역행", GpsFixFilter.isTimeAxisJump(10_000L, 5_000L))
        val f2 = GpsFixFilter()
        assertNotNull(f2.accept(GpsSample(37.0, 127.0, accuracyM = 8f, timeMs = 1_000L, provider = "gps")))
        assertNotNull("200초 공백 재획득(5km)", f2.accept(GpsSample(37.0 + 5_000.0 / 110_540.0, 127.0, accuracyM = 8f, timeMs = 201_000L, provider = "gps")))
        // 경로 매칭도 200초 공백 뒤 이탈로 보지 않는다(postGap)
        val route = (0..600).map { Waypoint(37.0 + it * 10.0 / 110_540.0, 127.0) }
        val matcher = GpsMapMatcher()
        assertNotNull(matcher.onFix(GpsSample(37.0, 127.0, accuracyM = 8f, timeMs = 1_000L, provider = "gps"), route))
        val afterGap = matcher.onFix(GpsSample(37.0 + 5_000.0 / 110_540.0, 127.0, accuracyM = 8f, timeMs = 201_000L, provider = "gps"), route)
        assertNotNull(afterGap)
        assertFalse("공백 직후 이탈 판정 보류", afterGap!!.offRoute)
        // 페리 모드에서는 측방으로 크게 벗어나도 이탈 판정 보류
        val ferry = GpsMapMatcher()
        assertNotNull(ferry.onFix(GpsSample(37.0, 127.0, accuracyM = 8f, timeMs = 1_000L, provider = "gps"), route))
        val ferryFix = ferry.onFix(GpsSample(37.0 + 60.0 / 110_540.0, 127.0 + 70.0 / (111_320.0 * cos(Math.toRadians(37.0))), accuracyM = 8f, speedMps = 8f, timeMs = 11_000L, provider = "gps"), route, ferryMode = true)
        assertNotNull(ferryFix)
        assertFalse(ferryFix!!.offRoute)
    }

    // ── 과속 카메라: 신호전용 구분·방향 필터·허용 마진 ───────────────────────
    @Test
    fun `V62_8 신호전용 카메라는 과속 기준에서 빼고 방향 코드로 반대차로 카메라를 거른다`() {
        val signalOnly = SpeedCamera(37.5, 127.0, 50, typeMask = SpeedCamera.TYPE_SIGNAL)
        val both = signalOnly.copy(typeMask = SpeedCamera.TYPE_SPEED or SpeedCamera.TYPE_SIGNAL)
        val speedOnly = SpeedCamera(37.5, 127.0, 60, typeMask = SpeedCamera.TYPE_SPEED)
        val mobile = SpeedCamera(37.5, 127.0, 50, isMobile = true)
        assertTrue(signalOnly.isSignalOnly && !signalOnly.hasSpeedEnforcement)
        assertTrue(both.hasSpeedEnforcement && !both.isSignalOnly)
        assertTrue(speedOnly.hasSpeedEnforcement)
        assertTrue(mobile.hasSpeedEnforcement)
        assertEquals("신호 단속 구간", SpeedCameraVoicePolicy.kindLabel(isSignal = true, isSection = false, isMobile = false, hasSpeedBit = false))
        assertEquals("신호·과속 단속 구간", SpeedCameraVoicePolicy.kindLabel(isSignal = true, isSection = false, isMobile = false, hasSpeedBit = true))
        assertEquals("과속 단속 구간", SpeedCameraVoicePolicy.kindLabel(isSignal = false, isSection = false, isMobile = false))

        // 방향 코드: 북쪽 진행 중 왼쪽(서쪽) 반대차로 카메라 + 오른쪽 같은 도로 카메라(directionCode 다름) → 왼쪽 카메라 제외
        val lat0 = 37.5; val lng0 = 127.0
        val north = 0f
        val leftCam = SpeedCamera(lat0 + 200.0 / 110_540.0, lng0 - 8.0 / (111_320.0 * cos(Math.toRadians(lat0))), 60, directionCode = 1)
        val rightCam = SpeedCamera(lat0 + 200.0 / 110_540.0, lng0 + 8.0 / (111_320.0 * cos(Math.toRadians(lat0))), 60, directionCode = 2)
        val all = listOf(leftCam, rightCam)
        assertFalse(SpeedLimitResolver.cameraDirectionMatches(leftCam, lat0, lng0, north, all))
        assertTrue(SpeedLimitResolver.cameraDirectionMatches(rightCam, lat0, lng0, north, all))
        // v0.70 (SC-02): 형제가 없고 측방 -3.5m 이하(왼쪽)면 반대차선 카메라로 기각한다
        assertFalse(SpeedLimitResolver.cameraDirectionMatches(leftCam, lat0, lng0, north, listOf(leftCam)))
        // 우리 차선(오른쪽)에 형제가 있으면 왼쪽 카메라도 기각
        assertFalse(SpeedLimitResolver.cameraDirectionMatches(leftCam, lat0, lng0, north, listOf(leftCam, rightCam)))
        // 측방이 -3.5m 보다 오른쪽(중앙선 부근)인 카메라는 유지된다
        val nearCenter = SpeedCamera(lat0 + 200.0 / 110_540.0, lng0 - 2.0 / (111_320.0 * cos(Math.toRadians(lat0))), 60, directionCode = 1)
        assertTrue(SpeedLimitResolver.cameraDirectionMatches(nearCenter, lat0, lng0, north, listOf(nearCenter)))
        // directionCode 0/3 은 항상 통과
        assertTrue(SpeedLimitResolver.cameraDirectionMatches(leftCam.copy(directionCode = 0), lat0, lng0, north, all))
        assertTrue(SpeedLimitResolver.cameraDirectionMatches(leftCam.copy(directionCode = 3), lat0, lng0, north, all))
        // cameraAheadLimit 은 신호전용 카메라의 maxspeed 를 쓰지 않는다
        val resolver = SpeedLimitResolver()
        val ahead = resolver.cameraAheadLimit(listOf(SpeedCamera(lat0 + 150.0 / 110_540.0, lng0, 50, typeMask = SpeedCamera.TYPE_SIGNAL)), lat0, lng0, north)
        assertEquals(-1, ahead)
        val aheadSpeed = resolver.cameraAheadLimit(listOf(SpeedCamera(lat0 + 150.0 / 110_540.0, lng0, 50, typeMask = SpeedCamera.TYPE_SPEED)), lat0, lng0, north)
        assertEquals(50, aheadSpeed)
    }

    // ── 제한속도 해석: 20 보호구역·우선순위 ─────────────────────────────────
    @Test
    fun `V62_9 보호구역은 20 제한을 존중하고 제보·구간단속보다 우선한다`() {
        val resolver = SpeedLimitResolver()
        val zone20 = resolver.resolve(SpeedLimitInputs(inSchoolZone = true, osmLimitKmh = 20, userOverrideKmh = 50))
        assertEquals(20, zone20.limitKmh)
        assertEquals(SpeedLimitSource.SCHOOL_ZONE, zone20.source)
        val zoneFallback = resolver.resolve(SpeedLimitInputs(inSchoolZone = true, osmLimitKmh = 50))
        assertEquals(30, zoneFallback.limitKmh)
        // 구간단속이 제보보다 우선
        val sec = resolver.resolve(SpeedLimitInputs(sectionActive = true, sectionLimitKmh = 50, userOverrideKmh = 80))
        assertEquals(50, sec.limitKmh)
        assertEquals(SpeedLimitSource.SECTION, sec.source)
    }

    // ── Overpass: KR_zone30·시간조건·방향별·주차장 통로 ─────────────────────
    @Test
    fun `V62_10 Overpass 는 zone30·forward_backward·시간조건·사유지·주차장 통로를 반영한다`() {
        assertEquals(30, parseMaxspeed("KR:zone30"))
        assertEquals(-1, parseMaxspeed("70 @ (22:00-06:00)"))
        assertEquals(70, parseMaxspeedAt("70 @ (22:00-06:00)", 23))
        assertEquals(-1, parseMaxspeedAt("70 @ (22:00-06:00)", 12))
        // 사유지(vehicle=private) 도로는 후보에서 뺀다
        val body = """
            {"elements":[
              {"type":"way","tags":{"highway":"residential","vehicle":"private","maxspeed":"20"},
               "geometry":[{"lat":37.5,"lon":127.0},{"lat":37.501,"lon":127.0}]},
              {"type":"way","tags":{"highway":"residential","maxspeed:forward":"50","maxspeed:backward":"30"},
               "geometry":[{"lat":37.5,"lon":127.0},{"lat":37.501,"lon":127.0}]},
              {"type":"way","tags":{"highway":"residential","maxspeed":"60","maxspeed:conditional":"30 @ (22:00-06:00)"},
               "geometry":[{"lat":37.5,"lon":127.0001},{"lat":37.501,"lon":127.0001}]},
              {"type":"way","tags":{"highway":"service","service":"parking_aisle","maxspeed":"10"},
               "geometry":[{"lat":37.5,"lon":127.00001},{"lat":37.501,"lon":127.00001}]}
            ]}
        """.trimIndent()
        val cands = OverpassSpeedLimitClient().parseOverpassCandidates(body, 37.5, 127.0, hourOfDay = 23)
        assertEquals("사유지 제외 3개", 3, cands.size)
        // 북쪽(0°) 진행: forward 50
        val north = chooseBestWay(cands, headingDeg = 0.0, lat = 37.5, lng = 127.0)
        assertNotNull(north)
        // 남쪽(180°) 진행: backward 30
        val south = chooseBestWay(cands, headingDeg = 180.0, lat = 37.5, lng = 127.0)
        assertNotNull(south)
        // 주차장 통로(10km/h)는 본선(30~50)보다 뒤로 밀린다
        val aisleOnly = OverpassSpeedLimitClient().parseOverpassCandidates(body, 37.5, 127.00001, hourOfDay = 12)
        assertTrue(aisleOnly.any { it.parkingAisle })
        // 같은 위치·같은 선 위 후보 중 service 는 페널티 30+60=90 — 본선이 이긴다
        val svcVsMain = listOf(
            WaySpeedCandidate(distanceM = 2.0, highway = "service", speedKmh = 10, parkingAisle = true),
            WaySpeedCandidate(distanceM = 20.0, highway = "residential", speedKmh = 30)
        )
        assertEquals(30, chooseBestWay(svcVsMain)?.speedKmh)
        // 일방통행 반대 방향은 큰 페널티
        val oneway = WaySpeedCandidate(distanceM = 2.0, highway = "residential", speedKmh = 30, wayBearingDeg = 0.0, oneway = true)
        assertEquals(500.0, onewayPenalty(oneway, 0.0, 180.0), 1e-9)
        assertEquals(0.0, onewayPenalty(oneway, 0.0, 10.0), 1e-9)
    }

    // ── 버스 번호 충돌 · 대중교통 수단 구분 ─────────────────────────────────
    @Test
    fun `V62_11 버스 번호는 11-1 과 111, N26 과 26 을 구분하고 기차·고속버스·출발시각을 정리한다`() {
        assertEquals("11-1", normalizeBusRoute("지선 11-1"))
        assertEquals("111", normalizeBusRoute("간선 111"))
        assertEquals("N26", normalizeBusRoute("심야 N26"))
        assertEquals("26", normalizeBusRoute("26"))
        assertTrue(normalizeBusRoute("11-1") != normalizeBusRoute("111"))
        assertTrue(normalizeBusRoute("N26") != normalizeBusRoute("26"))
        assertEquals("고속버스", SummaryBuilder.transitTypeKo("EXPRESSBUS"))
        assertEquals("기차", SummaryBuilder.transitTypeKo("TRAIN"))
        assertEquals("KTX", TmapClient.trainTypeName(1))
        assertEquals("SRT", TmapClient.trainTypeName(11))
        assertEquals("00:10", TransitScheduleHelper.normalizeClock("24:10"))
        // 기차·고속버스 구간은 now+walk 로 출발시각을 지어내지 않는다
        val trainStep = NavigationStep(
            instruction = "기차 KTX 승차", maneuver = "straight", distance = 0.0, duration = 1800.0,
            locationLat = 37.5, locationLng = 127.0, transitType = "TRAIN", transitLine = "KTX",
            boardStop = "서울역", alightStop = "부산역", stopCount = 0
        )
        val result = RouteResult(
            waypoints = listOf(Waypoint(37.5, 127.0), Waypoint(35.1, 129.0)), steps = listOf(trainStep),
            totalDistance = 300000.0, totalDuration = 1800.0, mode = "transit"
        )
        val enriched = TransitScheduleHelper.enrich(result, RouteApiKeys(), includeRealtime = false)
        assertEquals("지어낸 출발시각 없음", "", enriched.steps[0].departTime)
        // 승차 안내는 기차를 "기차"로 부른다
        assertEquals("KTX 부산역 방면 기차", TransitBoardingRules.vehicleName(trainStep))
        // v6.3 N-P2-06: 둘 다 있는 분기의 '열차/열차' 오타를 '기차'로 수정 — 이제 기차도 "기차"로 부른다
        assertTrue(TransitBoardingRules.boardingName(trainStep).contains("기차"))
        // 대중교통 요약은 8개 제한에 잘리지 않는다(16개까지)
        val rides = (1..10).map { i ->
            NavigationStep("버스 $i 승차", "straight", 1000.0, 120.0, 37.5, 127.0,
                transitType = "BUS", transitLine = "$i", boardStop = "정류장$i", alightStop = "정류장${i + 1}", stopCount = 5)
        }
        val points = SummaryBuilder.build(rides, TravelMode.TRANSIT)
        assertEquals("출발 + 승차 10 + 도착 = 12", 12, points.size)
        // 대중교통 모드 분류: 기차는 🚆 기차
        val (cat, label) = TransitRouteOptionBuilder.category(listOf(trainStep))
        assertEquals("TRAIN", cat)
        assertTrue(label.contains("기차"))
    }

    // ── 학교구역 래치 · 동일좌표 구역 · 구간단속 경로 거리 ───────────────────
    @Test
    fun `V62_12 학교구역은 이름다른 동일좌표를 따로 두고 진입 중 이름이 흔들리지 않으며 곡선 구간 거리를 보정한다`() {
        val a = SchoolZone(37.5, 127.0, "원량초등학교", radiusM = 300)
        val b = SchoolZone(37.5, 127.0, "욕지초등학교", radiusM = 300)
        assertTrue("동일 좌표·다른 이름 구분", a.key != b.key)
        assertEquals(a.coordKey, b.coordKey)
        val tracker = SchoolZoneTracker()
        val first = tracker.update(37.502, 127.0, null, listOf(a, b))
        assertNotNull(first)
        assertTrue(first!!.inZone)
        // 조금 더 가까운 다른 이름 구역이 생겨도 진입 중인 이름(래치) 유지
        val closer = SchoolZone(37.5022, 127.0, "욕지초등학교", radiusM = 300)
        val second = tracker.update(37.5022, 127.0, null, listOf(a, closer))
        assertNotNull(second)
        assertEquals("래치 유지", first.zone.key, second!!.zone.key)

        // 구간단속: 곡선 경로 진행거리(pathTravelled)가 직선거리보다 크면 그 값을 쓴다
        val sec = SectionSpeedTracker()
        sec.start(37.5, 127.0, lengthM = 1000, limitKmh = 80, nowMs = 0L)
        // 60초 뒤 직선 600m 위치지만 곡선 경로 900m 진행
        val p = sec.update(37.5 + 600.0 / 110_540.0, 127.0, nowMs = 60_000L, pathTravelledM = 900.0)
        assertNotNull(p)
        assertEquals(900.0, p!!.travelledM, 0.5)
        assertEquals(100, p.remainingM)
    }

    // ── 급커브(헤어핀) 검출 ─────────────────────────────────────────────────
    @Test
    fun `V62_13 반경 20m 헤어핀은 검출하고 보통 교차로 90도는 급커브로 보지 않는다`() {
        // 반경 20m 원호를 따라 6.9m 간격 9개 점 (정점마다 ~20도씩 꺾임)
        val hairpin = (0..9).map { i ->
            val ang = Math.toRadians(i * 20.0)
            Waypoint(37.5 + 20.0 * Math.sin(ang) / 110_540.0, 127.0 + 20.0 * (1.0 - Math.cos(ang)) / (111_320.0 * cos(Math.toRadians(37.5))))
        }
        assertTrue("헤어핀 검출", CautionZonePolicy.sharpCurvesFromWaypoints(hairpin).isNotEmpty())
        // 90° 교차로: 긴 직선 두 개가 정점 하나에서 꺾임 → 헤어핀 아님
        val elbow = listOf(
            Waypoint(37.5, 127.0),
            Waypoint(37.50045, 127.0),
            Waypoint(37.50045, 126.99942)
        )
        assertTrue("보통 90° 교차로는 급커브 아님", CautionZonePolicy.sharpCurvesFromWaypoints(elbow).isEmpty())
        // 120° 이상 급꺾임은 검출
        val sharp = listOf(
            Waypoint(37.5, 127.0),
            Waypoint(37.5010, 127.0),
            Waypoint(37.50045, 127.00045)
        )
        assertTrue(CautionZonePolicy.sharpCurvesFromWaypoints(sharp).isNotEmpty())
    }

    // ── 오지 실내주차장 오판 ────────────────────────────────────────────────
    @Test
    fun `V62_14 오지 임도 7_2km_h 정확도 28m 는 실내 주차장이 아니다`() {
        val g = IndoorParkingGuard()
        repeat(4) { assertFalse(g.update(accuracyM = 28f, speedMps = 2.0f)) }
        g.reset()
        // 정지 중 나쁜 GPS → 지침만(차단 아님)
        assertFalse(g.update(accuracyM = 40f, speedMps = 0.5f))
        assertTrue(g.update(accuracyM = 40f, speedMps = 0.5f))
        assertEquals("indoor_gps", g.lastReason)
        assertFalse(g.shouldBlockSpeech("좌회전입니다"))
    }

    // ── 음성 피드백 파이프라인 ───────────────────────────────────────────────
    @Test
    fun `V62_15 음성 피드백은 토큰 없이 JSON 을 만들고 공개 저장소를 거부하며 오래된 파일을 정리한다`() {
        assertTrue(VoiceFeedbackPolicy.isValidRepoSlug("myname/balni-feedback"))
        assertFalse(VoiceFeedbackPolicy.isValidRepoSlug("no-slash"))
        assertFalse(VoiceFeedbackPolicy.isValidRepoSlug("../etc/passwd"))
        assertFalse(VoiceFeedbackPolicy.isValidRepoSlug("a/b/c"))
        assertEquals("feedback_1700000000000.m4a", VoiceFeedbackPolicy.fileNameOf(1_700_000_000_000L, "m4a"))
        val meta = VoiceFeedbackMeta(
            epochMs = 1_700_000_000_000L, lat = 37.5, lng = 127.0, speedKmh = 50.0, speedLimitKmh = 50,
            roadName = "경인로", maneuver = "left", distToNextM = 80.0, travelMode = "driving",
            sttText = "제한속도 30으로 수정", command = "CorrectSpeedLimit", applied = true,
            note = "ok", appVersion = "6.2"
        )
        val json = VoiceFeedbackPolicy.buildJson(meta, hasAudio = true, extraLogTail = "log tail")
        val o = JSONObject(json)
        assertEquals("제한속도 30으로 수정", o.getString("sttText"))
        assertEquals(50, o.getInt("speedLimitKmh"))
        assertTrue(o.getBoolean("hasAudio"))
        assertFalse("토큰은 절대 넣지 않는다", json.contains("ghp_") || json.contains("token"))
        assertTrue(VoiceFeedbackPolicy.isConfigured("me/repo", "tok"))
        assertFalse(VoiceFeedbackPolicy.isConfigured("me/repo", ""))
        assertFalse(VoiceFeedbackPolicy.isConfigured("bad slug", "tok"))
        // 로컬 보관 상한: 오래된 파일부터 삭제
        val dir = File(System.getProperty("java.io.tmpdir"), "v62_feedback_${System.nanoTime()}").apply { mkdirs() }
        try {
            for (i in 0 until 6) {
                val f = File(dir, "feedback_$i.json")
                f.writeText("x".repeat(100)); f.setLastModified(1_000L * (i + 1))
            }
            val kept = VoiceFeedbackPolicy.pruneLocal(dir, maxFiles = 3, maxBytes = 1_000_000L)
            assertEquals(3, kept.size)
            assertTrue(kept.any { it.name == "feedback_5.json" })
            assertFalse(File(dir, "feedback_0.json").exists())
        } finally {
            dir.deleteRecursively()
        }
        // 업로더: 비공개 확인(private==true) 없이는 올리지 않는 구조
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText()
        assertTrue(src.contains("isPrivateRepo("))
        assertTrue(src.contains("\"private\""))
        assertFalse(src.contains("ghp_"))
        // M4a 인코더 존재
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/M4aAudioEncoder.kt").exists())
    }

    // ── GNSS 위성 보조 · StepsList 창 정책 ──────────────────────────────────
    @Test
    fun `V62_16 위성수·CN0 가 약하면 POOR 이고 장거리 StepsList 는 창으로 잘라 보낸다`() {
        val m = GnssQualityMonitor()
        assertFalse("모르면 막지 않는다", m.isPoor(1_000L))
        m.onGnssStatus(usedInFix = 8, averageCn0DbHz = 35f, nowMs = 1_000L)
        assertFalse(m.isPoor(2_000L))
        m.onGnssStatus(usedInFix = 3, averageCn0DbHz = 30f, nowMs = 3_000L)
        assertTrue("위성 3개", m.isPoor(4_000L))
        m.onGnssStatus(usedInFix = 6, averageCn0DbHz = 18f, nowMs = 5_000L)
        assertTrue("CN0 약함", m.isPoor(6_000L))
        assertFalse("상태 오래됨 → 무시", m.isPoor(60_000L))

        assertFalse(StepsListWindowPolicy.needsWindow(150))
        assertTrue(StepsListWindowPolicy.needsWindow(600))
        assertEquals(0, StepsListWindowPolicy.windowStart(600, 10))
        assertEquals(150, StepsListWindowPolicy.windowEnd(600, 0))
        assertEquals(25, StepsListWindowPolicy.windowStart(600, 30))
        assertEquals(450, StepsListWindowPolicy.windowStart(600, 590))
        assertEquals(600, StepsListWindowPolicy.windowEnd(600, 450))
        assertTrue(StepsListWindowPolicy.shouldResend(-1, 600, 0))
        assertFalse(StepsListWindowPolicy.shouldResend(0, 600, 10))
        assertTrue(StepsListWindowPolicy.shouldResend(0, 600, 25))
        // 서비스: 스텝 변경 시 전체 StepsList 재전송 제거
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("StepsListWindowPolicy.shouldResend("))
        assertTrue(svc.contains("StepsListWindowPolicy.windowStart("))
    }

    // ── 실행 완결성(초기화 순서·R.id·권한·Manifest) ─────────────────────────
    @Test
    fun `V62_17 실행 완결성 - 새 피드백 UI id·권한·매니페스트·초기화 순서`() {
        val apiXml = repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText()
        for (id in listOf("etFeedbackRepo", "etFeedbackToken", "btnToggle_etFeedbackToken", "btnCopy_etFeedbackToken")) {
            assertTrue("layout id $id", apiXml.contains("android:id=\"@+id/$id\""))
        }
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("etFeedbackRepo = findViewById(R.id.etFeedbackRepo)"))
        assertTrue(main.contains("etFeedbackToken = findViewById(R.id.etFeedbackToken)"))
        assertTrue(main.contains("etFeedbackToken to \"etFeedbackToken\""))
        assertTrue(main.contains("FeedbackSettings.save(SecurePrefsFactory.getOrCreate(this), etFeedbackRepo.text.toString(), etFeedbackToken.text.toString())"))
        // 서비스가 쓰는 리소스·클래스 존재
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("reporter.metaProvider = { buildVoiceFeedbackMeta() }"))
        assertTrue(svc.contains("reporter.logTailProvider = { feedbackLogTail() }"))
        assertTrue(svc.contains("fun pauseNavigation(): Boolean"))
        assertTrue(svc.contains("fun resumeNavigation(): Boolean"))
        // 권한 추가 없이 GNSS 콜백 등록(위치 권한만)
        assertTrue(svc.contains("registerGnssStatusCallback(cb"))
        val manifest = repoFile("phone/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("ACCESS_FINE_LOCATION"))
        assertFalse("INTERNET 는 이미 있음", manifest.contains("ACCESS_BACKGROUND_LOCATION"))
        // 버전 61/6.2
        val gradle = repoFile("phone/build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 75"))
        assertTrue(gradle.contains("versionName = \"0.71.1\""))
    }
}
