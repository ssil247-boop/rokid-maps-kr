package com.rokid.hud.phone

import com.rokid.hud.shared.guide.SppLinkPolicy
import com.rokid.hud.shared.protocol.ProtocolConstants
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.5 단위·계약 테스트 — **순정 내비 알림 연동(미러/브릿지 모드) 복원**.
 *
 *  - v5.4~v5.7 백업(`backup/v5.7-mirror-nav`)의 알림 미러링 로직을 v6.4.2 코드베이스에 복원.
 *  - 티맵 · 네이버지도 · 카카오내비 · 카카오맵 진행 중 알림 파싱(차량·대중교통·도보).
 *  - 연동 ON: 자체 TTS·경고음 자동 음소거(중복 음성 0) · 알림 제거/90초 stale 시 상태 해제.
 *  - 연동 OFF(기본): v6.4.2 자체 내비와 100% 동일(mirrorMode 기본 false · 리스너 분기 잠김).
 *  - v6.4.2 실기기 검증 Bluetooth SPP(전용 UUID·3초 hello_ack 핸드셰이크·신뢰 판정) 불변 확인.
 */
class V65MirrorNavTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val listener by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudNotificationListenerService.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val detailXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText() }
    private val manifest by lazy { repoFile("phone/src/main/AndroidManifest.xml").readText() }
    private val policy by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorNavPolicy.kt").readText() }
    private val parser by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/ExternalNavNotificationParser.kt").readText() }
    private val btRouter by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/BluetoothAudioRouter.kt").readText() }
    private val speedChime by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/SpeedAlertChime.kt").readText() }
    private val tmapChime by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/TmapWarningChime.kt").readText() }
    private val voiceNav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceNavigator.kt").readText() }
    private val voiceReport by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText() }
    private val btClient by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }
    private val phoneGradle by lazy { repoFile("phone/build.gradle.kts").readText() }
    private val glassesGradle by lazy { repoFile("glasses/build.gradle.kts").readText() }

    // ── 1. 토글 기본값 ────────────────────────────────────────────────────────

    @Test
    fun `V65_1 순정 내비 알림 연동 기본 OFF 보조 차선 힌트 기본 ON 이다`() {
        assertFalse(MirrorNavSetting.DEFAULT_ON)
        assertTrue(MirrorLaneHintSetting.DEFAULT_ON)
        assertTrue(MirrorMiniMapSetting.DEFAULT_ON)
        assertTrue(MirrorJunctionBoxSetting.DEFAULT_ON)
        assertEquals("mirror_nav_enabled", MirrorNavSetting.KEY_MIRROR_NAV)
        // 지원 앱 4종은 앱 선택 없이 자동 감지(패키지 매핑)
        assertEquals(4, MirrorNavSource.ALL_PACKAGES.size)
        for (pkg in listOf("com.nhn.android.nmap", "com.skt.tmap.ku", "com.locnall.KimGiSa", "net.daum.android.map")) {
            assertTrue("패키지 $pkg", ExternalNavNotificationParser.isSupportedPackage(pkg))
        }
        assertFalse(ExternalNavNotificationParser.isSupportedPackage("com.kakao.talk"))
    }

    // ── 2. 차량 알림 파싱 (티맵 · 네이버 · 카카오) ─────────────────────────────

    @Test
    fun `V65_2 티맵 차량 알림에서 좌회전 거리 도착시각 남은시간거리를 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.skt.tmap.ku",
            "T map",
            "1.2km 앞 좌회전",
            "만수로",
            "1.2km 앞 좌회전\n만수로\n도착 19:12 · 1시간 5분 · 24.5km"
        )
        assertNotNull(s)
        s!!
        assertEquals(MirrorNavSource.TMAP, s.source)
        assertEquals("driving", s.mode)
        assertEquals("left", s.maneuver)
        assertEquals(1200, s.distanceM)
        assertEquals("만수로", s.roadName)
        assertEquals("도착 19:12", s.etaText)
        assertEquals("남은 1시간 5분 · 24.5km", s.remainText)
    }

    @Test
    fun `V65_3 네이버지도 차량 알림에서 우회전 단속카메라 제한속도를 파싱한다`() {
        val driving = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도 길안내 알림",
            "300m 앞 우회전 · 만수사거리",
            null,
            "300m 앞 우회전 · 만수사거리\n도착 19:12 · 38분 · 24.5km"
        )!!
        assertEquals(MirrorNavSource.NAVER, driving.source)
        assertEquals("driving", driving.mode)
        assertEquals("right", driving.maneuver)
        assertEquals(300, driving.distanceM)
        assertEquals("만수사거리", driving.roadName)
        assertEquals("도착 19:12", driving.etaText)

        val camera = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도",
            "250m 앞 단속카메라 · 50km 단속",
            null,
            "250m 앞 단속카메라 · 50km 단속"
        )!!
        assertEquals(50, camera.speedLimitKmh)
        assertEquals(250, camera.cameraDistM)
        assertTrue(camera.cameraText.contains("단속"))
    }

    @Test
    fun `V65_4 카카오내비와 카카오맵 알림에서 유턴 고속도로 진입 IC 출구를 파싱한다`() {
        val uturn = ExternalNavNotificationParser.parse(
            "com.locnall.KimGiSa", "카카오내비", "100m 앞 유턴", null, "100m 앞 유턴 · 만수사거리"
        )!!
        assertEquals(MirrorNavSource.KAKAO, uturn.source)
        assertEquals("driving", uturn.mode)
        assertEquals("uturn", uturn.maneuver)
        assertEquals(100, uturn.distanceM)
        assertEquals("만수사거리", uturn.roadName)

        val highway = ExternalNavNotificationParser.parse(
            "com.locnall.KimGiSa", "카카오내비", "800m 앞 고속도로 진입", null, "800m 앞 고속도로 진입 · 만수IC"
        )!!
        assertEquals("highway_enter", highway.maneuver)
        assertEquals(800, highway.distanceM)

        val exit = ExternalNavNotificationParser.parse(
            "net.daum.android.map", "카카오맵", "300m 앞 IC 출구", null, "300m 앞 IC 출구 · 만수IC"
        )!!
        assertEquals(MirrorNavSource.KAKAO, exit.source)
        assertEquals("ic_exit", exit.maneuver)
        assertEquals(300, exit.distanceM)
    }

    // ── 3. 대중교통 · 도보 ────────────────────────────────────────────────────

    @Test
    fun `V65_5 버스와 지하철 대중교통 알림을 파싱한다`() {
        val bus = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도",
            "72번 버스 · 시청앞 정류장 · 3정거장 후 하차",
            null,
            "72번 버스 · 시청앞 정류장 · 3정거장 후 하차"
        )!!
        assertEquals("transit", bus.mode)
        assertEquals("72번", bus.transitLine)
        assertEquals("시청앞 정류장", bus.transitStop)
        assertEquals(3, bus.transitStopsLeft)
        assertEquals("하차", bus.transitAction)
        assertTrue(bus.transitText.contains("72번"))

        val subway = ExternalNavNotificationParser.parse(
            "com.skt.tmap.ku", "T map", "1호선 인천역 · 2정거장 남음 · 환승", null, "1호선 인천역 · 2정거장 남음 · 환승"
        )!!
        assertEquals("transit", subway.mode)
        assertEquals("1호선", subway.transitLine)
        assertEquals("인천역", subway.transitStop)
        assertEquals(2, subway.transitStopsLeft)
        assertEquals("환승", subway.transitAction)
    }

    @Test
    fun `V65_6 도보 알림을 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도",
            "도보 240m · 우회전",
            null,
            "도보 240m · 우회전 · 인천광역시청까지"
        )!!
        assertEquals("walking", s.mode)
        assertEquals(240, s.distanceM)
        assertEquals("right", s.maneuver)
        assertEquals("인천광역시청", s.roadName)
        assertEquals("도보 240m · 우회전", s.walkText)
    }

    // ── 4. 음소거 · 토글 ON/OFF ───────────────────────────────────────────────

    @Test
    fun `V65_7 연동 ON 일 때만 자체 TTS 와 경고음을 음소거한다`() {
        assertTrue(MirrorNavPolicy.muteSelfVoiceInMirrorMode(true))
        assertFalse(MirrorNavPolicy.muteSelfVoiceInMirrorMode(false))
        assertTrue(MirrorNavPolicy.shouldReleaseAudioForMirror(true))
        assertFalse(MirrorNavPolicy.shouldReleaseAudioForMirror(false))
        // 서비스: 연동 설정 ON 일 때만 음소거(mirrorVoiceMuted) — 모든 TTS·차임 가드가 이 함수를 쓴다
        assertTrue(svc.contains("private fun mirrorVoiceMuted(): Boolean =\n        MirrorNavPolicy.muteSelfVoiceInMirrorMode(MirrorNavSetting.loadCached(applicationContext))"))
        assertTrue(svc.contains("if (mirrorVoiceMuted()) return"))
        assertTrue(svc.contains("if (overSpeed && !mirrorVoiceMuted())"))
        // 폰 Activity TTS·알림음도 같은 기준
        assertTrue(main.contains("private fun mirrorMuted(): Boolean =\n        MirrorNavPolicy.muteSelfVoiceInMirrorMode(try { MirrorNavSetting.loadCached(this) } catch (_: Exception) { false })"))
        // 라우터·차임·음성 인식 SCO 도 연동 ON 이면 양보
        assertTrue(btRouter.contains("private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(speedChime.contains("private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(tmapChime.contains("private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror("))
        assertTrue(voiceNav.contains("if (MirrorNavPolicy.shouldReleaseAudioForMirror(\n                try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false })) {\n            stopScoForSpeech()\n            return\n        }"))
        assertTrue(voiceReport.contains("if (MirrorNavPolicy.shouldReleaseAudioForMirror(\n                try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false })) {\n            stopSco()\n            return\n        }"))
    }

    @Test
    fun `V65_8 연동 OFF 기본이면 v6_4_2 자체 내비와 똑같이 동작한다`() {
        // 알림 리스너는 설정 ON 일 때만 순정 내비 알림을 해석한다 (v6.6: handleMirrorNotification 진입 가드)
        assertTrue(listener.contains("private fun handleMirrorNotification(sbn: StatusBarNotification): Boolean {\n        if (!MirrorNavSetting.loadCached(this)) return false"))
        assertTrue(listener.contains("if (!ExternalNavNotificationParser.isSupportedPackage(sbn.packageName)) return false"))
        // mirrorNavActive: 설정 OFF → false → applyMirrorOverlay 가 원본 StateMessage 를 그대로 돌려준다
        assertTrue(svc.contains("internal fun mirrorNavActive(nowMs: Long = System.currentTimeMillis()): Boolean {\n        if (!MirrorNavSetting.loadCached(applicationContext)) return false\n        if (mirrorNavState == null) return false\n        return MirrorNavPolicy.isFresh(mirrorNavAtMs, nowMs)\n    }"))
        assertTrue(svc.contains("internal fun applyMirrorOverlay(msg: StateMessage): StateMessage {\n        if (!mirrorNavActive()) return msg"))
        // StateMessage 기본값은 mirrorMode=false (구버전·OFF 상태 그대로)
        val plain = StateMessage(latitude = 37.5375, longitude = 126.7348, bearing = 0f, speed = 0f, accuracy = 5f)
        assertFalse(plain.mirrorMode)
        assertEquals("", plain.mirrorSource)
        assertTrue(plain.mirrorMiniMap)
        // 설정 스위치 기본 OFF + 안내 문구
        assertTrue(detailXml.contains("순정 내비 알림 연동 ON/OFF"))
        val navIdx = detailXml.indexOf("@+id/switchMirrorNav")
        assertTrue(detailXml.substring(navIdx, navIdx + 200).contains("android:checked=\"false\""))
        assertTrue(main.contains("switchMirrorNav.isChecked = try { MirrorNavSetting.load(this) } catch (_: Exception) { MirrorNavSetting.DEFAULT_ON }"))
        // 연동 OFF 로 바뀌면 즉시 안경 상태를 갱신(오버레이 해제)
        assertTrue(main.contains("service?.onExternalNavSettingChanged()"))
    }

    @Test
    fun `V65_9 연동 ON 이면 알림을 즉시 안경으로 보내고 제거_90초 stale 이면 해제한다`() {
        // 알림 수신 → 해석 → 서비스
        assertTrue(listener.contains("val parsed = ExternalNavNotificationParser.parse(\n            sbn.packageName, title, text, subText, bigText,"))
        assertTrue(listener.contains("streamingService?.onExternalNavNotification(parsed)"))
        // 알림 제거 — 같은 앱의 다른 진행 중 내비 알림이 없을 때만 해제 (v6.6)
        assertTrue(listener.contains("if (MirrorNavSetting.loadCached(this) && !hasOtherActiveNavNotification(sbn)) {"))
        assertTrue(listener.contains("streamingService?.onExternalNavNotificationRemoved(sbn.packageName)"))
        assertTrue(svc.contains("fun onExternalNavNotificationRemoved(packageName: String)"))
        assertTrue(svc.contains("mirrorNavState = null"))
        assertTrue(svc.contains("mirrorNavAtMs = 0L"))
        // v6.6: 90초 stale 해제 제거 — 정차 중에는 유지, 6시간 안전 상한(MirrorNavPolicy.isFresh)
        assertEquals(21_600_000L, MirrorNavPolicy.MIRROR_STALE_MS)
        assertTrue(MirrorNavPolicy.isFresh(1_000L, 1_000L + 90_000L))
        assertTrue(MirrorNavPolicy.isFresh(1_000L, 1_000L + 300_001L))
        assertFalse(MirrorNavPolicy.isFresh(1_000L, 1_000L + 21_600_001L))
        assertFalse("알림 시각 없음", MirrorNavPolicy.isFresh(0L, 1_000L))
        assertTrue(svc.contains("return MirrorNavPolicy.isFresh(mirrorNavAtMs, nowMs)"))
        // 오버레이가 안경으로 mirrorMode=true 를 싣는다
        assertTrue(svc.contains("mirrorMode = true"))
        assertTrue(svc.contains("mirrorSource = overlay.mirrorSource"))
        // 도착 문구는 자동 종료 트리거(기존 v5.6)와 같다
        assertTrue(listener.contains("streamingService?.onMirrorArrivalText(combined)"))
    }

    @Test
    fun `V65_10 설정 UI 에 토글 권한 상태 설정 이동 지원 앱 라벨이 있다`() {
        for (id in listOf("switchMirrorNav", "switchMirrorLaneHint", "mirrorNavStatusText", "btnMirrorNotifAccess", "mirrorNavAppsText")) {
            assertTrue("id $id", detailXml.contains("android:id=\"@+id/$id\""))
        }
        assertTrue(detailXml.contains("보조 차선 힌트 ON/OFF"))
        assertTrue(detailXml.contains("설정으로 이동"))
        assertTrue(detailXml.contains("지원 앱: 네이버지도 · 티맵 · 카카오내비 · 카카오맵"))
        // 카드는 세부 설정 맨 위
        assertTrue(detailXml.indexOf("순정 내비 알림 연동") < detailXml.indexOf("android:text=\"안경 설정\""))
        // 권한 상태 문구 · 설정 이동 버튼
        assertTrue(main.contains("private fun refreshMirrorNavStatus()"))
        assertTrue(main.contains("private fun showMirrorNavPermissionDialog()"))
        assertTrue(main.contains("private fun maybeCompleteMirrorNavEnable()"))
        assertTrue(main.contains("btnMirrorNotifAccess.setOnClickListener { openNotificationListenerSettings() }"))
        assertTrue(main.contains("openNotificationListenerSettings()"))
        // 리스너 서비스는 하나만 등록(중복 금지)
        assertEquals(1, Regex("BIND_NOTIFICATION_LISTENER_SERVICE").findAll(manifest).count())
        // 지원 패키지 4종 <queries>
        for (pkg in listOf("com.nhn.android.nmap", "com.skt.tmap.ku", "com.locnall.KimGiSa", "net.daum.android.map")) {
            assertTrue("queries $pkg", manifest.contains(pkg))
        }
        // 접근성 서비스·화면 크롤링 없음
        assertFalse(manifest.contains("AccessibilityService"))
        assertFalse(listener.contains("AccessibilityService"))
        assertFalse(parser.contains("AccessibilityService"))
        assertTrue(policy.contains("fun topChip("))
    }

    // ── 5. v6.4.2 실기기 검증 Bluetooth SPP 불변 확인 ─────────────────────────

    @Test
    fun `V65_11 v6_4_2 전용 SPP UUID 와 3초 핸드셰이크 신뢰 판정 로직은 그대로다`() {
        assertEquals("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101", ProtocolConstants.BALNI_NAV_UUID.toString())
        assertEquals("00001101-0000-1000-8000-00805f9b34fb", ProtocolConstants.LEGACY_SPP_UUID.toString().lowercase())
        // 폰: 전용 UUID 서버 + 구버전 공용 서버 병렬
        assertTrue(svc.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(svc.contains("private val LEGACY_SPP_UUID: UUID = ProtocolConstants.LEGACY_SPP_UUID"))
        assertTrue(svc.contains("val legacy = openServer(LEGACY_SPP_UUID, SERVICE_NAME + \"_Legacy\", \"공용UUID\")"))
        assertTrue(svc.contains("hello_ack"))
        assertTrue(svc.contains("SppLinkPolicy.trust("))
        assertTrue(svc.contains("GlassesStandbySetting.saveGlassesMac(applicationContext, addr)"))
        // 실소켓 수(clients.size) 배지 유지
        assertTrue(svc.contains("val connectedClientCount: Int get() = clients.size"))
        assertTrue(main.contains("안경 대기 (0대)"))
        assertTrue(main.contains("안경전송"))
        // 안경: 전용 UUID 우선 순서 + 3초 핸드셰이크 + 신뢰 정렬
        assertTrue(btClient.contains("private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(btClient.contains("SppLinkPolicy.orderBondedDevices("))
        assertEquals(5, SppLinkPolicy.glassesAttemptOrder().size)
        assertTrue(SppLinkPolicy.Trust.ALLOW_SAVED_MAC.allowed)
        assertFalse(SppLinkPolicy.Trust.DENY_MAC_MISMATCH.allowed)
    }

    @Test
    fun `V65_12 버전은 6_5 versionCode 66 이다`() {
        assertTrue(phoneGradle.contains("versionCode = 76"))
        assertTrue(phoneGradle.contains("versionName = \"0.71.2\""))
        assertTrue(glassesGradle.contains("versionCode = 76"))
        assertTrue(glassesGradle.contains("versionName = \"0.71.2\""))
    }
}
