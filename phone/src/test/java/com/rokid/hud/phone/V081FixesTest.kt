package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.81 phone 회귀 테스트 —
 *  VOICE-SPEED-CAM-KEYWORD-01 · VOICE-SPEED-LIMIT-VARIANTS-01 · CAM-PASS-STOP-ALL-ALERT-01 ·
 *  LIMIT-VS-CAM-LIMIT-CHIME-FIX-01 · UNDERPASS-DIRECTION-GUARD-01 · MAP-SPEED-AUTO-ZOOM-01 ·
 *  REMAINING-TIME-DIST-SINGLE-LINE-01.
 */
class V081FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val phoneSrc = "phone/src/main/java/com/rokid/hud/phone"
    private val svc by lazy { repoFile("$phoneSrc/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("$phoneSrc/NavigationManager.kt").readText() }
    private val parser by lazy { repoFile("$phoneSrc/VoiceFieldReportParser.kt").readText() }
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val btAudio by lazy { repoFile("$phoneSrc/BluetoothAudioRouter.kt").readText() }
    private val roadFeature by lazy { repoFile("$phoneSrc/RoadFeatureClient.kt").readText() }
    private val dynZoom by lazy { repoFile("$phoneSrc/DynamicZoomPolicy.kt").readText() }
    private val layout by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }

    private val lat0 = 37.5306
    private val lng0 = 126.7110
    private val mPerLat = 111_320.0
    private val mPerLng = 111_320.0 * kotlin.math.cos(Math.toRadians(lat0))

    private fun cam(northM: Double, eastM: Double, limit: Int = 50, typeMask: Int = 1, mobile: Boolean = false) =
        SpeedCamera(lat = lat0 + northM / mPerLat, lng = lng0 + eastM / mPerLng, maxspeedKmh = limit, typeMask = typeMask, isMobile = mobile)

    // ── 1. VOICE-SPEED-CAM-KEYWORD-01 (키워드 확장) ───────────────────────────

    @Test
    fun `V081_1 과속·속도단속 카메라 추가·있어·등록과 삭제·지워·없애·철거를 폭넓게 인식한다`() {
        // 삭제 — 기존 규칙 유지 + 확장
        val deletes = listOf(
            "과속 카메라 삭제", "과속카메라 지워", "과속카메라 없애", "과속 카메라 철거", "과속 카메라 제거",
            "카메라 삭제", "카메라 지워", "카메라 없애", "카메라 철거", "여기 카메라 없어졌어",
            "단속 카메라 과속 카메라 삭제 제거", "속도단속 카메라 지워"
        )
        for (t in deletes) {
            val cmd = VoiceFieldReportParser.parse(t)
            assertEquals("'$t' → $cmd", FieldReportCommand.ReportFixedCamera(false), cmd)
        }
        // 등록 — 추가/있어/등록/생겼어/설치 + 단독 언급
        val adds = listOf(
            "과속 카메라 추가", "과속카메라 있어", "과속 카메라 등록", "속도단속 카메라 추가", "속도단속카메라 있어",
            "속도 단속 카메라 등록", "과속 카메라 생겼어", "과속카메라 설치", "과속 카메라", "고정 단속 카메라 있어"
        )
        for (t in adds) {
            val cmd = VoiceFieldReportParser.parse(t)
            assertEquals("'$t' → $cmd", FieldReportCommand.ReportFixedCamera(true), cmd)
        }
        // 기존 신호 카메라·이동식 규칙은 그대로
        assertEquals(
            FieldReportCommand.ReportSignalCamera("signal_only", false),
            VoiceFieldReportParser.parse("신호 카메라 삭제")
        )
        assertEquals(
            FieldReportCommand.ReportSignalCamera("signal_speed", true),
            VoiceFieldReportParser.parse("신호과속카메라")
        )
        assertEquals(FieldReportCommand.SetRoadAlert("mobile_camera", false), VoiceFieldReportParser.parse("이동식 카메라 삭제"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 있어"))
        // 단편 `카메라` 하나는 여전히 미인식(오탐 방지)
        assertTrue(VoiceFieldReportParser.parse("카메라") is FieldReportCommand.Unknown)
    }

    // ── 2. VOICE-SPEED-LIMIT-VARIANTS-01 ──────────────────────────────────────

    @Test
    fun `V081_2 제한속도 변경 표현을 폭넓게 SetSpeedLimit 으로 인식한다`() {
        val cases = mapOf(
            "제한속도 50" to 50,
            "제한속도 50km" to 50,
            "제한 속도 50" to 50,
            "제한속도 80km로 수정" to 80,
            "제한속도 80km로 정정" to 80,
            "제한속도 80km로 변경" to 80,
            "제한속도 80km로 바꿔" to 80,
            "제한속도 50으로 바꿔" to 50,
            "제한속도 50으로 고쳐" to 50,
            "제한속도 60 변경해줘" to 60,
            "제한속도 50 확인" to 50,
            "제한속도 30km로 낮춰" to 30,
            "제한속도 100으로 올려" to 100,
            "80으로 정정" to 80
        )
        for ((t, kmh) in cases) {
            val cmd = VoiceFieldReportParser.parse(t)
            assertEquals("'$t' → $cmd", FieldReportCommand.SetSpeedLimit(kmh), cmd)
        }
        // 질의는 그대로 질의
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("제한속도 얼마야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("여기 몇키로야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("제한속도 50이 얼마야"))
        // 범위 밖은 미인식
        assertTrue(VoiceFieldReportParser.parse("제한속도 170") is FieldReportCommand.Unknown)
    }

    // ── 3. 삭제 대상 선택 — removedUser=0 suppressed=0 실주행 실패 수정 ─────────

    @Test
    fun `V081_3 카메라 삭제는 안내 중·방금 통과한 카메라와 전방 300m 카메라를 노린다`() {
        // ① 지금 안내 중(또는 방금 통과한) 카메라가 400m 뒤에 있어도 그것을 지운다
        val passed = cam(northM = -400.0, eastM = 0.0, limit = 30, typeMask = 2)
        val picked = CameraDeleteTargetPolicy.select(listOf(passed), lat0, lng0, headingDeg = 0f, alertedKey = passed.key)
        assertEquals(listOf(passed.key), picked.map { it.key })

        // ② 안내 카메라가 없을 때: 전방 121.9m 카메라 — 기존 120m 경계에서 실패하던 거리
        val ahead122 = cam(northM = 121.9, eastM = 0.0)
        val picked122 = CameraDeleteTargetPolicy.select(listOf(ahead122), lat0, lng0, headingDeg = 0f, alertedKey = null)
        assertEquals(listOf(ahead122.key), picked122.map { it.key })

        // ③ 전방 250m 카메라도 300m 안이면 대상, 뒤 50m·앞 400m 는 제외
        val ahead250 = cam(northM = 250.0, eastM = 0.0)
        val behind50 = cam(northM = -50.0, eastM = 0.0)
        val ahead400 = cam(northM = 400.0, eastM = 0.0)
        val pickedAhead = CameraDeleteTargetPolicy.select(listOf(behind50, ahead250, ahead400), lat0, lng0, headingDeg = 0f)
        assertEquals(listOf(ahead250.key), pickedAhead.map { it.key })

        // ④ 같은 교차로 중복(가까운 카메라 +100m 안)은 함께
        val near = cam(northM = 200.0, eastM = 0.0)
        val near2 = cam(northM = 260.0, eastM = 6.0)
        val far = cam(northM = 295.0, eastM = 0.0)
        val pickedCluster = CameraDeleteTargetPolicy.select(listOf(near, near2, far), lat0, lng0, headingDeg = 0f)
        assertTrue(pickedCluster.map { it.key }.containsAll(listOf(near.key, near2.key)))

        // ⑤ 전방에 없으면 현위치 120m 폴백
        val side = cam(northM = 10.0, eastM = 100.0)
        val pickedFallback = CameraDeleteTargetPolicy.select(listOf(side), lat0, lng0, headingDeg = 0f)
        assertEquals(listOf(side.key), pickedFallback.map { it.key })

        // ⑥ 300m 안에 아무것도 없으면 빈 목록(없는 카메라는 지어내지 않는다)
        assertTrue(CameraDeleteTargetPolicy.select(listOf(ahead400), lat0, lng0, headingDeg = 0f).isEmpty())

        // 서비스 배선
        assertTrue(svc.contains("CameraDeleteTargetPolicy.select(candidates, lat, lng, heading, alertedKey)"))
        assertTrue(svc.contains("private fun alertedCameraKeyForDelete(nowMs: Long): String"))
        assertTrue(svc.contains("recentCameraKey = best.key"))
        assertTrue(svc.contains("roadAlertStore.removeNear(\"fixed_camera\", lat, lng, CameraDeleteTargetPolicy.SEARCH_RADIUS_M)"))
    }

    // ── 4. CAM-PASS-STOP-ALL-ALERT-01 + LIMIT-VS-CAM-LIMIT-CHIME-FIX-01 배선 ──

    @Test
    fun `V081_4 통과 즉시 화면·TTS·chime 중단과 통과 기억·비과속 chime·반복 chime 억제가 배선됐다`() {
        // 통과 기억은 시간으로만 만료 — 목록에서 빠질 때 지우던 줄 삭제
        assertFalse(svc.contains("cameraPassedAt.keys.removeAll { it !in validKeys }"))
        assertTrue(svc.contains("CameraPassClearPolicy.prunePassed(cameraPassedAt, now)"))
        assertTrue(svc.contains("CameraPassClearPolicy.recordPass(cameraPassedAt, key, now)"))
        assertTrue(svc.contains("CameraPassClearPolicy.isPassed(cameraPassedAt, key, now)"))
        // 재포착 차단: cameraSpoken·cameraAdvanceTracker 정리에서 통과 기억 유지
        assertTrue(svc.contains("cameraSpoken.removeAll { it !in keys && it !in passedKeysNow }"))
        assertTrue(svc.contains("cameraAdvanceTracker.retain(validKeys + passedKeysNow)"))
        // 통과·전방 카메라 없음 → 카메라 경고 TTS 즉시 중단
        val clearFn = svc.substringAfter("private fun clearCameraAlertNow()").substringBefore("private fun playSpeedAlertChime()")
        assertTrue(clearFn.contains("uiCallback?.onCameraAlertCleared()"))
        assertTrue(clearFn.contains("speedAlertChime.stopNow()"))
        assertTrue(clearFn.contains("cameraChimeCount.clear()"))
        assertTrue(nav.contains("fun onCameraAlertCleared() {}"))
        assertTrue(btAudio.contains("fun speakCameraAlert(text: String)"))
        assertTrue(btAudio.contains("fun stopCameraAlertSpeech()"))
        assertTrue(btAudio.contains("val CAMERA_ALERT_ID = \"camera_alert\""))
        assertTrue(main.contains("btAudioRouter.speakCameraAlert(speech)"))
        assertTrue(main.contains("btAudioRouter.speakCameraAlert(text)"))
        assertTrue(main.contains("override fun onCameraAlertCleared()"))
        assertTrue(main.contains("btAudioRouter.stopCameraAlertSpeech()"))

        // 제한속도 vs 카메라 제한 정합
        assertTrue(svc.contains("val roadLimitNow = effectiveSpeedLimitKmh(lat, lng)"))
        assertTrue(svc.contains("SpeedAlertCameraPolicy.reconcileCameraLimit("))
        assertFalse(svc.contains("best.maxspeedKmh > 0 && best.isSignalOnly && RoadCategory.isPlausible(best.maxspeedKmh, effCategory) -> best.maxspeedKmh"))
        // 비과속 chime 억제 — shouldWarn 에 속도·제한 전달, 카메라존 과속 +3km/h 데드밴드
        assertTrue(svc.contains("speedKmh = speedKmh.toDouble(), limitKmh = speedLimit"))
        assertTrue(svc.contains("SpeedAlertCameraPolicy.speedingInCameraZone("))
        // 같은 카메라 차임 최대 2회
        assertTrue(svc.contains("SpeedAlertCameraPolicy.allowCameraChime(cameraChimeCount[camKeyForChime] ?: 0)"))
        assertTrue(svc.contains("if (nearestCameraKey != best.key) cameraChimeCount.clear()"))
    }

    // ── 5. UNDERPASS-DIRECTION-GUARD-01 ───────────────────────────────────────

    @Test
    fun `V081_5 지하차도 형상 - 포털과 oneway 를 읽고 방향 필터를 거친다`() {
        // 장제로 실좌표 형상(4점) — 2026-12-26 Overpass 조회 그대로
        val body = """
        {"elements":[{"type":"way","id":224673540,"geometry":[
          {"lat":37.536944,"lon":126.734355},
          {"lat":37.537868,"lon":126.734454},
          {"lat":37.538396,"lon":126.734510},
          {"lat":37.538992,"lon":126.734574}],
          "tags":{"highway":"secondary","lanes":"4","layer":"-1","name":"장제로","oneway":"no","tunnel":"yes"}}]}
        """.trimIndent()
        val f = RoadFeatureClient.parse(body, 37.537196, 126.734239)
        assertTrue(f.hasUnderpass)
        assertEquals("장제로", f.underpassName)
        assertEquals(37.536944, f.underpassPortal1Lat, 1e-6)
        assertEquals(37.538992, f.underpassPortal2Lat, 1e-6)
        assertFalse(f.underpassOneway)
        // 형상 최근접 거리 — 중심(88m)보다 정확한 옆 거리(약 10m)
        assertTrue("underpassDistM=${f.underpassDistM}", f.underpassDistM in 5.0..20.0)
        // 가드: 이 위치 남행(185°) → 구간 중간 옆이라 안내 금지
        assertFalse(
            com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.shouldGuide(
                37.537196, 126.734239, 185.0,
                f.underpassPortal1Lat, f.underpassPortal1Lng, f.underpassPortal2Lat, f.underpassPortal2Lng, f.underpassOneway
            )
        )
        // oneway=yes 지하차도는 방향도 읽는다
        val onewayBody = body.replace("\"oneway\":\"no\"", "\"oneway\":\"yes\"")
        val f1 = RoadFeatureClient.parse(onewayBody, 37.537196, 126.734239)
        assertTrue(f1.underpassOneway)

        // 배선: Overpass 형상 조회 · NavigationManager 가 가드 통과 시에만 옆길 안내
        assertTrue(roadFeature.contains("out tags geom 60;"))
        assertTrue(roadFeature.contains("underpassPortal1Lat"))
        assertTrue(roadFeature.contains("underpassOneway"))
        assertTrue(nav.contains("UnderpassDirectionGuardPolicy.shouldGuide("))
        assertTrue(nav.contains("feature.underpassPortal1Lat, feature.underpassPortal1Lng"))
    }

    // ── 6. MAP-SPEED-AUTO-ZOOM-01 · REMAINING-TIME-DIST-SINGLE-LINE-01 (폰) ───

    @Test
    fun `V081_6 폰 지도 속도 자동 확대와 남은 시간·거리 한 줄이 배선됐다`() {
        val walk = false
        val base = PhoneNavMapPolicy.targetZoom(walk)
        // 저속 확대(+0.30) · 중속 그대로 · 고속 축소(−0.25)
        assertEquals(base + 0.30, DynamicZoomPolicy.phoneTargetZoom(false, 0f, 0f, 1.22f), 0.001)
        assertEquals(base, DynamicZoomPolicy.phoneTargetZoom(false, 0f, 0f, 1.0f), 0.001)
        assertEquals(base - 0.25, DynamicZoomPolicy.phoneTargetZoom(false, 0f, 0f, 0.86f), 0.001)
        // 교차로 자동 확대가 걸리면 속도 가산은 하지 않는다(교차로 우선)
        val j = DynamicZoomPolicy.phoneTargetZoom(false, 0f, 1f, 1.22f)
        val jNoSpeed = DynamicZoomPolicy.phoneTargetZoom(false, 0f, 1f, 1.0f)
        assertEquals(jNoSpeed, j, 0.0001)
        // 도보는 속도 배율을 쓰지 않는다
        assertEquals(PhoneNavMapPolicy.targetZoom(true), DynamicZoomPolicy.phoneTargetZoom(true, 0f, 0f, 1.22f), 0.0001)

        assertTrue(svc.contains("fun speedZoomFactor(): Float"))
        assertTrue(svc.contains("SpeedAutoZoomPolicy.nextTier("))
        assertTrue(main.contains("service?.speedZoomFactor() ?: 1f"))
        assertTrue(dynZoom.contains("speedZoomFactor: Float = 1f"))

        // 남은 시간·거리 한 줄 — 폰 안내 화면
        assertTrue(svc.contains("fun remainingDestDistanceM(): Int"))
        assertTrue(main.contains("updateNavRemainEtaText()"))
        assertTrue(main.contains("RemainingTimeDistPolicy.singleLine(eta, remain)"))
        assertTrue(layout.contains("android:id=\"@+id/navRemainEtaText\""))
    }
}
