package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.86 (Wave 1) phone 회귀 테스트.
 *  - 4번 `TURN-OSM-GATE-TTL-ENCODE-01`: TurnLandmarkClient 게이트 등록·실패 캐시 금지·TTL 20분·URLEncoder
 *  - 5번 `ROUNDABOUT-ROUTE-SHIELD-OSM-01`: OSM ref 단일 쿼리 병합·roadRef State 배선
 *  - 7번 `PERMISSION-SPLIT-REQUIRED-OPTIONAL-01`: 필수/선택 권한 분리 + 거부 사유 안내
 *  - 8번 `VOICE-PREEMPT-AND-EXIT-ACK-01`: (a) 임박 회전 안내 보호 QUEUE_ADD 규칙 (b) axX flush/ack + onDone 유예 + stopNavigation 취소
 */
class V086FixesTest {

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
    private val main by lazy { repoFile("$phoneSrc/MainActivity.kt").readText() }
    private val btAudio by lazy { repoFile("$phoneSrc/BluetoothAudioRouter.kt").readText() }
    private val turnLm by lazy { repoFile("$phoneSrc/TurnLandmarkClient.kt").readText() }
    private val hudActivity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }

    // ── 4번 TURN-OSM-GATE-TTL-ENCODE-01 ────────────────────────────────────

    @Test
    fun `V086_4 TurnLandmarkClient 는 게이트 turn 등록-실패 캐시 금지-TTL 20분-URLEncoder 를 갖는다`() {
        // 공용 Overpass 게이트에 `turn` 등록 — 조회 전 중복 확인, 성공 mark, 실패 revoke
        assertTrue(turnLm.contains("OverpassSharedGate.recentlyQueriedByOther(\"turn\", lat, lon)"))
        assertTrue(turnLm.contains("OverpassSharedGate.mark(\"turn\", lat, lng)"))
        assertTrue(turnLm.contains("OverpassSharedGate.revoke(\"turn\", lat, lng)"))
        // 스킵은 캐시하지 않는다(다음 조회에서 다시 시도)
        val lookup = turnLm.substringAfter("fun lookupBlocking(").substringBefore("/** v0.83 (STRAIGHT-LANDMARK-01)")
        assertTrue("게이트 스킵은 빈 결과 반환이고 캐시 금지", lookup.contains("if (OverpassSharedGate.recentlyQueriedByOther(\"turn\", lat, lon)) return TurnPointInfo()"))
        assertTrue("성공(osm.ok)일 때만 캐시", lookup.contains("if (osm.ok) {"))
        assertTrue(lookup.contains("cache[key(lat, lon)] = CacheEntry(info, System.currentTimeMillis())"))
        // TTL 20분
        assertTrue(turnLm.contains("private const val CACHE_TTL_MS = 20L * 60L * 1000L"))
        assertTrue(turnLm.contains("private data class CacheEntry(val info: TurnPointInfo, val atMs: Long)"))
        assertTrue(turnLm.contains("if (System.currentTimeMillis() - e.atMs > CACHE_TTL_MS)"))
        // 실패(전 엔드포인트 오류·해석 실패)는 ok=false → 캐시하지 않는다
        assertTrue(turnLm.contains("private data class OsmLookup(val info: TurnPointInfo, val ok: Boolean)"))
        assertTrue(turnLm.contains("return OsmLookup(TurnPointInfo(), false)"))
        assertTrue(turnLm.contains("return OsmLookup(info, true)"))
        // POST 폼 본문 URL 인코딩
        assertTrue(turnLm.contains("java.net.URLEncoder.encode(query, \"UTF-8\")"))
        assertTrue(turnLm.contains("it.write(\"data=\$encoded\")"))
        assertFalse("인코딩 없는 data=\$query 금지", turnLm.contains("it.write(\"data=\$query\")"))
        // out geom 80→120 상향은 이번 Wave 1 에서 건드리지 않는다(Wave 2 검토)
        assertTrue(turnLm.contains("out geom 80;"))
        assertFalse(turnLm.contains("out geom 120;"))

        // 게이트 동작: turn 로 mark 하면 다른 클라이언트(road/speed)가 90초 안 중복 호출을 건넌다
        OverpassSharedGate.clearForTests()
        val lat = 37.5256; val lng = 126.7224; val now = 1_000_000L
        OverpassSharedGate.mark("turn", lat, lng, now)
        assertTrue(OverpassSharedGate.recentlyQueriedByOther("road", lat, lng, now + 1_000L))
        assertTrue(OverpassSharedGate.recentlyQueriedByOther("speed", lat, lng, now + 1_000L))
        assertFalse(OverpassSharedGate.recentlyQueriedByOther("turn", lat, lng, now + 1_000L))
        OverpassSharedGate.revoke("turn", lat, lng)
        assertFalse(OverpassSharedGate.recentlyQueriedByOther("road", lat, lng, now + 1_000L))
        OverpassSharedGate.clearForTests()

        // 실패·스킵은 캐시되지 않아 cached() 가 null, ref 포함 isEmpty 판정
        TurnLandmarkClient.clearCacheForTests()
        assertEquals(null, TurnLandmarkClient.cached(37.5256, 126.7224))
        assertTrue(TurnPointInfo().isEmpty)
        assertFalse(TurnPointInfo(ref = "120").isEmpty)
        assertEquals("", TurnPointInfo().ref)
    }

    // ── 5번 ROUNDABOUT-ROUTE-SHIELD-OSM-01 ─────────────────────────────────

    @Test
    fun `V086_5 OSM ref 를 기존 조회 쿼리에 병합하고 roadRef State 로 싣는다`() {
        // 같은 쿼리 안에 highway+ref 절 추가(추가 HTTP 호출 0) — OVERPASS_URLS 루프는 그대로 1개
        val info = turnLm.substringAfter("private fun overpassInfo(").substringBefore("private fun pickRoadRef(")
        assertTrue(info.contains("append(\"way(around:\$lr,\$lat,\$lng)[\\\"highway\\\"][\\\"ref\\\"];\")"))
        assertTrue("기존 쿼리 루프 유지", info.contains("for (endpoint in OVERPASS_URLS)"))
        assertTrue(turnLm.contains("private fun pickRoadRef(json: JSONObject, lat: Double, lng: Double, headingDeg: Double = Double.NaN): String"))
        assertTrue(turnLm.contains("ref = pickRoadRef(json, lat, lng, headingDeg)"))

        // State 3빌더(실주행 2 + 모의주행) 모두 roadRef 를 싣는다 — 추가 조회 없이 캐시만 읽는다
        assertTrue(svc.contains("roadRef = roadRefNow"))
        assertTrue(svc.contains("roadRef = demoRoadRef"))
        assertEquals(2, Regex("TurnLandmarkClient\\.cached\\(it\\.locationLat, it\\.locationLng\\)\\?\\.ref").findAll(svc).count())
        assertTrue(svc.contains("turn?.let { TurnLandmarkClient.cached(it.latitude, it.longitude)?.ref }.orEmpty()"))
        // 안경: StateMessage.roadRef → HudState.roadRef → 도로표지판 상자 방패
        assertTrue(repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText().contains("ref = state.roadRef"))
    }

    // ── 7번 PERMISSION-SPLIT-REQUIRED-OPTIONAL-01 ──────────────────────────

    @Test
    fun `V086_7 권한은 필수 위치-BT 와 선택 마이크-알림으로 분리된다`() {
        val req30 = PermissionSplitPolicy.requiredPermissions(30)
        assertEquals(listOf(PermissionSplitPolicy.PERM_LOCATION), req30)
        val req34 = PermissionSplitPolicy.requiredPermissions(34)
        assertEquals(
            listOf(
                PermissionSplitPolicy.PERM_LOCATION,
                PermissionSplitPolicy.PERM_BLUETOOTH_CONNECT,
                PermissionSplitPolicy.PERM_BLUETOOTH_SCAN
            ),
            req34
        )
        assertTrue("마이크는 필수가 아니다", PermissionSplitPolicy.PERM_RECORD_AUDIO !in req34)
        assertTrue("알림은 필수가 아니다", PermissionSplitPolicy.PERM_POST_NOTIFICATIONS !in req34)

        val opt30 = PermissionSplitPolicy.optionalPermissions(30)
        assertEquals(listOf(PermissionSplitPolicy.PERM_RECORD_AUDIO), opt30)
        val opt34 = PermissionSplitPolicy.optionalPermissions(34)
        assertEquals(
            listOf(PermissionSplitPolicy.PERM_RECORD_AUDIO, PermissionSplitPolicy.PERM_POST_NOTIFICATIONS),
            opt34
        )

        // 필수만 허용되면 시작 — 선택(마이크·알림)은 결과와 무관
        assertTrue(PermissionSplitPolicy.canStartStreaming(listOf(true)))
        assertTrue(PermissionSplitPolicy.canStartStreaming(listOf(true, true, true)))
        assertFalse(PermissionSplitPolicy.canStartStreaming(listOf(true, false, true)))
        assertFalse(PermissionSplitPolicy.canStartStreaming(listOf(false)))
        assertFalse(PermissionSplitPolicy.canStartStreaming(emptyList()))

        // 거부 사유 안내 문구
        val reqMsg = PermissionSplitPolicy.requiredDenialMessage(listOf(PermissionSplitPolicy.PERM_LOCATION, PermissionSplitPolicy.PERM_BLUETOOTH_CONNECT))
        assertTrue(reqMsg.contains("위치"))
        assertTrue(reqMsg.contains("블루투스"))
        assertTrue(reqMsg.contains("길안내와 안경 연결을 시작할 수 없습니다"))
        val optMic = PermissionSplitPolicy.optionalDenialMessage(listOf(PermissionSplitPolicy.PERM_RECORD_AUDIO))
        assertTrue(optMic.contains("마이크"))
        assertTrue(optMic.contains("음성"))
        assertTrue(optMic.contains("정상 동작"))
        val optNoti = PermissionSplitPolicy.optionalDenialMessage(listOf(PermissionSplitPolicy.PERM_POST_NOTIFICATIONS))
        assertTrue(optNoti.contains("알림"))
        assertEquals("", PermissionSplitPolicy.optionalDenialMessage(emptyList()))
        // 영구 거부(다시 묻지 않음)는 설정 이동 버튼
        assertTrue(PermissionSplitPolicy.needsSettingsShortcut(
            listOf(PermissionSplitPolicy.PERM_LOCATION), mapOf(PermissionSplitPolicy.PERM_LOCATION to false)
        ))
        assertFalse(PermissionSplitPolicy.needsSettingsShortcut(
            listOf(PermissionSplitPolicy.PERM_LOCATION), mapOf(PermissionSplitPolicy.PERM_LOCATION to true)
        ))
        assertEquals("마이크", PermissionSplitPolicy.humanName(PermissionSplitPolicy.PERM_RECORD_AUDIO))
        assertEquals("블루투스", PermissionSplitPolicy.humanName(PermissionSplitPolicy.PERM_BLUETOOTH_SCAN))

        // MainActivity 배선: 필수 먼저 → 스트리밍 시작 → 선택 따로 요청, 거부 사유 안내·설정 이동, 해제 동작
        val checkFn = main.substringAfter("private fun checkPermissionsAndStart() {").substringBefore("private fun requestOptionalPermissionsIfNeeded()")
        assertFalse("필수 요청에 마이크를 섞지 않는다", checkFn.contains("RECORD_AUDIO"))
        assertFalse("필수 요청에 알림을 섞지 않는다", checkFn.contains("POST_NOTIFICATIONS"))
        assertTrue(checkFn.contains("PermissionSplitPolicy.requiredPermissions(Build.VERSION.SDK_INT)"))
        assertTrue(checkFn.contains("startStreaming()"))
        assertTrue(checkFn.contains("requestOptionalPermissionsIfNeeded()"))
        val hasFn = main.substringAfter("private fun hasStreamingPermissions(): Boolean").substringBefore("/**")
        assertFalse("자동연결 판정에 마이크·알림을 요구하지 않는다", hasFn.contains("RECORD_AUDIO") || hasFn.contains("POST_NOTIFICATIONS"))
        assertTrue(hasFn.contains("PermissionSplitPolicy.requiredPermissions(Build.VERSION.SDK_INT)"))
        assertTrue(main.contains("RC_OPTIONAL_PERMISSIONS = 101"))
        assertTrue(main.contains("showRequiredPermissionDenied(perms, results)"))
        assertTrue(main.contains("PermissionSplitPolicy.optionalDenialMessage(denied)"))
        assertTrue(main.contains("Settings.ACTION_APPLICATION_DETAILS_SETTINGS"))
        // 음성 기능 진입 시에만 마이크 재요청
        val voiceFn = main.substringAfter("private fun startVoiceFieldReportFromUi(").substringBefore("// ── v3.6: 제한속도 제보")
        assertTrue(voiceFn.contains("RC_VOICE_MIC"))
        assertTrue(voiceFn.contains("arrayOf(Manifest.permission.RECORD_AUDIO)"))
    }

    // ── 8a VOICE-PREEMPT ────────────────────────────────────────────────────

    @Test
    fun `V086_8a 임박 회전 안내 중에는 카메라-과속 경고가 끊지 않고 이어 읽는다`() {
        // 임박 회전 판정 — "잠시 후"·"지금"·"곧" 또는 ≤150m
        assertTrue(GuidanceAudioPolicy.isImminentTurnAnnouncement("잠시 후 우회전입니다."))
        assertTrue(GuidanceAudioPolicy.isImminentTurnAnnouncement("지금 우회전하세요."))
        assertTrue(GuidanceAudioPolicy.isImminentTurnAnnouncement("곧 좌회전입니다."))
        assertTrue(GuidanceAudioPolicy.isImminentTurnAnnouncement("약 100미터 앞, 부평IC 방면 우회전입니다."))
        assertTrue(GuidanceAudioPolicy.isImminentTurnAnnouncement("150미터 후 좌회전입니다."))
        assertFalse(GuidanceAudioPolicy.isImminentTurnAnnouncement("약 300미터 앞, 우회전입니다."))
        assertFalse(GuidanceAudioPolicy.isImminentTurnAnnouncement("약 500미터 앞, 부평IC 방면 우회전입니다."))
        assertFalse(GuidanceAudioPolicy.isImminentTurnAnnouncement("약 1.2킬로미터 앞, 우회전입니다."))
        assertFalse(GuidanceAudioPolicy.isImminentTurnAnnouncement(""))

        // 선점 규칙: notice 또는 임박 회전 발화 중 → ADD, 그 밖 → FLUSH
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.alertPreemptQueue(noticePlaying = true, imminentTurnSpeaking = false))
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.alertPreemptQueue(noticePlaying = false, imminentTurnSpeaking = true))
        assertEquals(GuidanceAudioPolicy.Queue.ADD, GuidanceAudioPolicy.alertPreemptQueue(noticePlaying = true, imminentTurnSpeaking = true))
        assertEquals(GuidanceAudioPolicy.Queue.FLUSH, GuidanceAudioPolicy.alertPreemptQueue(noticePlaying = false, imminentTurnSpeaking = false))

        // 도착 안내는 항상 FLUSH
        assertTrue(GuidanceAudioPolicy.isArrivalVoice("도착하였습니다."))
        assertTrue(GuidanceAudioPolicy.isArrivalVoice("집에 도착하였습니다."))
        assertTrue(GuidanceAudioPolicy.isArrivalVoice("안내를 종료합니다."))
        assertFalse(GuidanceAudioPolicy.isArrivalVoice("제한속도 초과입니다. 제한속도 50킬로미터, 현재 속도 62킬로미터입니다."))
        assertFalse(GuidanceAudioPolicy.isArrivalVoice(""))

        // BluetoothAudioRouter 배선: speakAlert·speakCameraAlert 가 alertQueueMode 를 쓰고 발화 상태를 추적한다
        val alertFn = btAudio.substringAfter("fun speakAlert(text: String) {").substringBefore("/** v0.86: 도착 안내 전용 발화")
        assertTrue(alertFn.contains("val queue = alertQueueMode(text)"))
        assertTrue(alertFn.contains("tts?.speak(text, queue, null, \"overspeed_alert\")"))
        assertFalse(alertFn.contains("QUEUE_FLUSH"))
        val camFn = btAudio.substringAfter("fun speakCameraAlert(text: String) {").substringBefore("/** 지금 재생 중인 것이 카메라 경고 TTS 이면")
        assertTrue(camFn.contains("val queue = alertQueueMode(text)"))
        assertTrue(camFn.contains("tts?.speak(text, queue, null, CAMERA_ALERT_ID)"))
        assertFalse(camFn.contains("QUEUE_FLUSH"))
        assertTrue(btAudio.contains("private fun alertQueueMode(text: String?): Int"))
        assertTrue(btAudio.contains("GuidanceAudioPolicy.isArrivalVoice(text)"))
        assertTrue(btAudio.contains("GuidanceAudioPolicy.alertPreemptQueue(notice, imminent)"))
        val stepFn = btAudio.substringAfter("fun speakDrivingAnnouncement(text: String) {").substringBefore("/**\n     * Speaks an alert")
        assertTrue(stepFn.contains("navAnnouncementSpeaking = true"))
        assertTrue(stepFn.contains("navImminentSpeaking = GuidanceAudioPolicy.isImminentTurnAnnouncement(text)"))
    }

    // ── 8b ARRIVAL-EXIT-ACK ─────────────────────────────────────────────────

    @Test
    fun `V086_8b 도착 종료는 axX flush-안경 ack 뒤 소켓을 닫고 onDone 으로 유예를 넘긴다`() {
        // 정책: onDone 기반 유예 — v0.95 (#11)부터 `안내를 종료합니다.` 전용 발화 id(guidance_notice_arrival_end_)만 인정
        assertTrue(ArrivalExitTimingPolicy.isArrivalEndUtterance("guidance_notice_arrival_end_123"))
        assertFalse("v0.95: 일반 notice(도착 안내 포함)는 종료 문구 완료가 아니다", ArrivalExitTimingPolicy.isArrivalEndUtterance("guidance_notice_123"))
        assertTrue(ArrivalExitTimingPolicy.isGuidanceNoticeUtterance("guidance_notice_123"))
        assertFalse(ArrivalExitTimingPolicy.isGuidanceNoticeUtterance("overspeed_alert"))
        assertFalse(ArrivalExitTimingPolicy.isGuidanceNoticeUtterance(null))
        assertTrue(ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(true, false, "guidance_notice_arrival_end_123"))
        assertFalse("v0.95: 도착 안내 notice 완료로는 종료 문구 대기를 넘기지 않는다", ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(true, false, "guidance_notice_123"))
        assertFalse("대기 중이 아니면 무시", ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(false, false, "guidance_notice_arrival_end_123"))
        assertFalse("이미 완료 처리했으면 중복 무시", ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(true, true, "guidance_notice_arrival_end_123"))
        assertFalse("다른 발화(도착·카메라)는 트리거가 아니다", ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(true, false, "arrival_voice"))
        assertEquals(150L, ArrivalExitTimingPolicy.utteranceDoneDelayMs())
        assertEquals(150L, ArrivalExitTimingPolicy.ackFinishDelayMs())
        // 정책: flush 뒤 ack 또는 stopGrace(400ms) 중 먼저 오는 쪽에서 소켓 정리
        assertFalse(ArrivalExitTimingPolicy.shouldCloseSocket(ackReceived = false, elapsedSinceFlushMs = 399L))
        assertTrue(ArrivalExitTimingPolicy.shouldCloseSocket(ackReceived = false, elapsedSinceFlushMs = 400L))
        assertTrue(ArrivalExitTimingPolicy.shouldCloseSocket(ackReceived = true, elapsedSinceFlushMs = 0L))
        assertEquals(400L, ArrivalExitTimingPolicy.stopGraceMs())

        // 서비스 배선
        assertTrue(svc.contains("private fun broadcastStateAwaitFlush(onFlushed: () -> Unit)"))
        val signalFn = svc.substringAfter("private val arrivalExitSignalRunnable = object : Runnable {").substringBefore("private fun finishArrivalExitSequence()")
        assertTrue("axX 를 flush 완료 뒤에 소켓 정리 예약", signalFn.contains("broadcastStateAwaitFlush {"))
        assertTrue(signalFn.contains("arrivalExitFlushAtMs = android.os.SystemClock.elapsedRealtime()"))
        // v0.95 (#11): 고정 400ms 타이머 대신 shouldCloseSocket 폴링 러너가 소켓 종료를 게이트한다
        assertTrue(signalFn.contains("mainHandler.postDelayed(arrivalExitCloseCheckRunnable, ArrivalExitTimingPolicy.stopGraceMs())"))
        assertTrue(svc.contains("ArrivalExitTimingPolicy.shouldCloseSocket(arrivalExitAckReceived, elapsed)"))
        assertFalse("예전 즉시 broadcastState(force=true) 경로 제거", signalFn.contains("try { broadcastState(force = true) }"))
        // flush 함수는 txExecutor 단일 큐에서 broadcastNow(write+flush) 뒤에만 onFlushed
        val flushFn = svc.substringAfter("private fun broadcastStateAwaitFlush(onFlushed: () -> Unit) {").substringBefore("    /**\n     * GPS 가 잠시 끊겨도")
        assertTrue(flushFn.contains("txExecutor.execute {"))
        assertTrue(flushFn.indexOf("broadcastNow(json)") in 0 until flushFn.indexOf("mainHandler.post { try { onFlushed()"))
        // onDone 기반 유예
        assertTrue(svc.contains("fun onTtsUtteranceFinished(utteranceId: String)"))
        assertTrue(svc.contains("ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance("))
        assertTrue(svc.contains("mainHandler.postDelayed(arrivalExitBannerRunnable, ArrivalExitTimingPolicy.utteranceDoneDelayMs())"))
        // 안경 ack
        assertTrue(svc.contains("\"auto_exit_ack\" -> {"))
        assertTrue(svc.contains("ArrivalExitTimingPolicy.ackFinishDelayMs()"))
        assertTrue(hudActivity.contains("btClient.sendHudAction(\"auto_exit_ack\")"))
        // 발화 완료 콜백 배선 (BluetoothAudioRouter → MainActivity → 서비스)
        assertTrue(btAudio.contains("var onUtteranceFinished: ((String) -> Unit)? = null"))
        assertTrue(btAudio.contains("notifyUtteranceFinished(utteranceId)"))
        assertTrue(main.contains("btAudioRouter.onUtteranceFinished = { id -> try { service?.onTtsUtteranceFinished(id) } catch (_: Exception) {} }"))
        assertTrue(main.contains("btAudioRouter.speakArrivalAnnouncement(arrivalText)"))
        assertTrue(btAudio.contains("fun speakArrivalAnnouncement(text: String)"))
        // 중지하면 도착 종료 시퀀스를 취소 — 중지 후 종료 배너·안경만 남는 레이스 차단
        val stopFn = svc.substringAfter("fun stopNavigation(announce: Boolean = true) {").substringBefore("private fun refreshLocationTuningIfNeeded()")
        assertTrue(stopFn.contains("arrivalExitPending = false"))
        assertTrue(stopFn.contains("arrivalEndBannerText = \"\""))
        assertTrue(stopFn.contains("mainHandler.removeCallbacks(arrivalExitBannerRunnable)"))
        assertTrue(stopFn.contains("mainHandler.removeCallbacks(arrivalExitSignalRunnable)"))
    }
}
