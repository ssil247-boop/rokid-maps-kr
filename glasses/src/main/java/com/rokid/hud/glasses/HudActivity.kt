package com.rokid.hud.glasses

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import java.io.File
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class HudActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        private const val RC_BT = 200
        private const val TAG = "HudActivity"
        private const val ROKID_DOUBLE_BACK_ACTION = "com.rokid.glass.homekey.doubleback"
        private const val EXIT_ON_STOP_DELAY_MS = 400L
        /** v6.2 G10/P1-6: 내비 안내 중 다른 앱(카메라 등)으로 잠시 전환해도 HUD를 닫지 않는 유예 시간(ms) */
        private const val NAV_EXIT_ON_STOP_DELAY_MS = 300_000L
        /** v6.2 H03: 더블탭 종료 확인을 기다리는 시간(ms) */
        private const val EXIT_CONFIRM_WINDOW_MS = 2_500L
        private const val EXIT_CONFIRM_MESSAGE = "종료하려면 한 번 더 터치"
        private const val CLOSING_MESSAGE_DURATION_MS = 1800L
        private const val CLOSING_MESSAGE = "Balni 내비를 종료합니다"
        /** v2.22: 이 잔량(%) 이하이면 배터리 부족 안내 */
        private const val LOW_BATTERY_ALERT_PCT = 20
        /** v2.25: 안내 중 1터치 = 음성 명령 (경로 취소·카메라 제보 메뉴는 길게 누르기) */
        /** v2.22: 음성·터치 메뉴에서 폰으로 보내는 동작 이름 */
        private const val ACTION_VOICE_CANCEL = "voice_cancel"
        private const val ACTION_RESULT_NEXT = "result_next"
        private const val ACTION_RESULT_PREV = "result_prev"
        /** v3.9: 안경테 1회 터치 → 폰 음성 제보·보정(제한속도·이동식 카메라·어린이보호구역·차선 표시) */
        private const val ACTION_VOICE_REPORT = TouchMenuState.ACTION_VOICE_REPORT
        /** v0.71.2 (VOICE-01): 원터치 음성 제보 중복 전송 디바운스(ms) */
        private const val VOICE_REPORT_TAP_DEBOUNCE_MS = 800L
    }

    private lateinit var hudView: HudView
    private lateinit var btClient: BluetoothClient
    private lateinit var tileManager: TileManager
    private lateinit var wifiConnector: WifiConnector
    /** v4.3: 안경 자체 전방 카메라 차선 추적기 — 카메라 보조 AR ON + 차량 주행 중일 때만 동작 */
    private lateinit var laneCameraTracker: GlassesLaneCameraTracker
    /** v4.3: 차선 추적 상태 갱신 주기(ms) — 스냅샷 자체는 정책이 1.8초 간격으로 제한한다 */
    private val laneTickMs = 1000L
    /** v4.4: 회전 직후 부스트(0.6초 스냅샷) 동안은 틱을 300ms 로 줄여 제때 스냅샷을 찍는다 */
    private val laneTickBoostMs = 300L

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lastSpokenInstruction = ""
    // v6.8 (A-05): 안경 마이크 로컬 STT — 원터치 음성 제보 시 폰 마이크와 병렬로 듣는다
    private var localVoiceRecognizer: SpeechRecognizer? = null
    private var localVoiceActive = false
    /** v0.71.2 (VOICE-01): 로컬 STT 시도 토큰 — 이전 세션의 늦은 onError/onResults 를 버린다 */
    private var localVoiceToken = 0
    /** v0.71.2 (VOICE-01): 원터치 중복 전송 디바운스(ms) */
    private var lastVoiceReportTapMs = 0L
    private val localVoiceTimeout = Runnable {
        if (localVoiceActive) {
            localVoiceActive = false
            localVoiceToken++
            try { localVoiceRecognizer?.cancel() } catch (_: Exception) {}
        }
    }

    /** Set true when we start another activity (e.g. installer) so onStop doesn't exit the app. */
    private var launchingExternalActivity = false
    /** Set true when we're showing "Rokid Maps is closing" so we don't double-invoke shutdown. */
    private var isShuttingDown = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var exitWhenStoppedRunnable: Runnable? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (scale > 0) (level * 100) / scale else -1
            hudView.state = hudView.state.copy(batteryLevel = pct, batteryUpdatedAtMs = System.currentTimeMillis())
            glassesBatteryPct = pct
            // v2.22: 20% 이하면 한 번 알리고, 25% 이상으로 회복하면 다시 무장한다.
            if (pct in 0..LOW_BATTERY_ALERT_PCT && !lowBatteryAlerted) {
                lowBatteryAlerted = true
                speakBatteryLow(pct)
            } else if (pct > LOW_BATTERY_ALERT_PCT + 5) {
                lowBatteryAlerted = false
            }
        }
    }

    /** v2.22: 안경 배터리 잔량(%) — 폰에 주기적으로 보낸다. */
    @Volatile private var glassesBatteryPct = -1
    /** v2.22: 20% 이하 배터리 부족 음성을 이미 했는지 */
    private var lowBatteryAlerted = false
    /** v5.2 (#9): 연결 직후 배터리 즉시 전송 판정용 */
    private var wasBtConnected = false
    private var lastBatterySentPct = -1
    private var lastBatterySentMs = 0L

    /** v2.22: 배터리 잔량을 폰에 알린다(변화가 크거나 60초가 지났을 때). */
    private val batteryReportRunnable = object : Runnable {
        override fun run() {
            val pct = glassesBatteryPct
            val now = System.currentTimeMillis()
            if (pct in 0..100) {
                val changed = kotlin.math.abs(pct - lastBatterySentPct) >= 5
                if (changed || now - lastBatterySentMs >= 60_000L) {
                    btClient.sendBatteryStatus(pct)
                    lastBatterySentPct = pct
                    lastBatterySentMs = now
                }
            }
            mainHandler.postDelayed(this, 15_000L)
        }
    }

    /**
     * v4.3: 안경 카메라 차선 추적 상태 갱신 — 카메라 보조 AR ON + 차량 주행 중일 때만
     * 1.8초 저주기 스냅샷으로 실제 차선을 읽어 [HudView.cameraLaneFit] 에 실어 준다.
     * 권한 없음·카메라 미지원·주행 아님·신뢰도 낮음이면 null → 기존 폰 보정/기본 레일로 폴백.
     */
    private val laneTickRunnable = object : Runnable {
        override fun run() {
            updateGlassesLaneFit()
            val now = System.currentTimeMillis()
            val boost = laneTurnExitAtMs > 0L && GlassesLaneCameraPolicy.boostActive(laneTurnExitAtMs, now)
            mainHandler.postDelayed(this, if (boost) laneTickBoostMs else laneTickMs)
        }
    }

    /** v4.4: 회전 직후 부스트 판정용 — 직전 틱의 방향·스텝·방위와 회전 종료 시각 */
    private var lastLaneManeuver: String = ""
    private var lastLaneStepIndex: Int = -1
    private var lastLaneBearing: Float = Float.NaN
    private var laneTurnExitAtMs: Long = 0L

    private fun updateGlassesLaneFit() {
        if (!::laneCameraTracker.isInitialized) return
        val s = hudView.state
        val now = System.currentTimeMillis()
        val driving = isDrivingForLane(s)
        val should = GlassesLaneCameraPolicy.shouldScan(
            cameraAssistOn = s.cameraAssistEnabled,
            driving = driving,
            indoorParking = s.indoorParking,
            hasCameraPermission = laneCameraTracker.hasPermission(),
            hasCamera = laneCameraTracker.hasCamera()
        )
        if (should) {
            // v4.4: 좌·우회전·유턴 완료(스텝 전환·방향 변화·큰 방위각 변화) 직후 5초 부스트 0.6초 스냅샷
            // v5.2 (#14): 차선폭 카메라 보정도 3분할 중앙·AR 화살표와 같은 방향 기준(effectiveManeuver)을 쓴다
            val unifiedManeuver = s.effectiveManeuver()
            if (GlassesLaneCameraPolicy.turnExitDetected(
                    lastLaneManeuver, lastLaneStepIndex, lastLaneBearing,
                    unifiedManeuver, s.currentStepIndex, s.bearing, s.speed
                )
            ) {
                laneTurnExitAtMs = now
            }
            lastLaneManeuver = unifiedManeuver
            lastLaneStepIndex = s.currentStepIndex
            lastLaneBearing = s.bearing
        } else {
            lastLaneManeuver = ""
            lastLaneStepIndex = -1
            lastLaneBearing = Float.NaN
            laneTurnExitAtMs = 0L
        }
        val fit = laneCameraTracker.update(now, should, laneTurnExitAtMs)
        if (hudView.cameraLaneFit != fit) hudView.cameraLaneFit = fit
    }

    /** v5.6: 도착 후 자동 종료 — 폰의 종료 신호(`autoExitNow`)를 받으면 HUD 앱을 깔끔히 종료한다. */
    private fun finishFromAutoExit() {
        try { hudView.touchMenu.close() } catch (_: Exception) {}
        try {
            finishAndRemoveTask()
        } catch (_: Exception) {
            try { finish() } catch (_: Exception) {}
        }
    }

    /** v6.0 2단계: 적응형 밝기 프로필 — 터널 안/야간에 창 밝기를 낮춘다. */
    private fun applyBrightnessProfile(structureKind: String) {
        try {
            // v6.3 지시 4: 주야간 자동 커브(일출·일몰 + 터널 + 주변광 센서 보조) · 수동 고정 토글
            val s = hudView.state
            if (!s.brightnessAuto) return
            val cal = java.util.Calendar.getInstance()
            val minuteOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
            val ss = com.rokid.hud.shared.guide.HudBrightnessPolicy.sunriseSunsetMinutes(cal.get(java.util.Calendar.DAY_OF_YEAR))
            val sunrise = ss?.first ?: (7 * 60)
            val sunset = ss?.second ?: (17 * 60 + 20)
            val b = com.rokid.hud.shared.guide.HudBrightnessPolicy.brightnessFor(
                minuteOfDay, sunrise, sunset,
                inTunnel = structureKind.equals("tunnel", ignoreCase = true),
                lux = ambientLux,
                strength = s.brightnessStrength,
                manualFixed = false
            )
            if (b < 0f) return
            val lp = window.attributes
            if (lp.screenBrightness != b) {
                lp.screenBrightness = b
                window.attributes = lp
                // v6.8 C6: 일출 전·일몰 후 최소 밝기 `4/10`(0.40) — 실제 적용값을 로그로 남긴다
                val level = com.rokid.hud.shared.guide.HudBrightnessPolicy.brightnessLevel(b)
                Log.i(TAG, "안경 밝기 자동: ${level}/10 (screenBrightness=${String.format(Locale.US, "%.2f", b)}) 터널=$structureKind")
            }
            hudView.textAlpha = com.rokid.hud.shared.guide.HudBrightnessPolicy.textAlphaFor(b)
        } catch (_: Exception) {}
    }

    // ── v6.3 지시 4: 주변광 센서(TYPE_LIGHT) 보조 ─────────────────────────
    private var ambientLux: Float = -1f
    private var lightSensor: android.hardware.Sensor? = null
    private var lightSensorManager: android.hardware.SensorManager? = null

    private val lightListener = object : android.hardware.SensorEventListener {
        private var lastPhase = ""
        override fun onSensorChanged(event: android.hardware.SensorEvent?) {
            val v = event?.values?.getOrNull(0) ?: return
            ambientLux = v
            val phase = com.rokid.hud.shared.guide.HudBrightnessPolicy.phaseFromLux(v) ?: return
            if (phase != lastPhase) {
                lastPhase = phase
                applyBrightnessProfile(hudView.state.structureKind)
            }
        }
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
    }

    private fun startLightSensor() {
        try {
            val sm = getSystemService(android.hardware.SensorManager::class.java) ?: return
            val sensor = sm.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT) ?: return
            sm.registerListener(lightListener, sensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
            lightSensorManager = sm
            lightSensor = sensor
            Log.i(TAG, "주변광 센서(TYPE_LIGHT) 등록 — 밝기 자동 커브 보조")
        } catch (_: Exception) {}
    }

    private fun stopLightSensor() {
        try {
            lightSensorManager?.unregisterListener(lightListener)
        } catch (_: Exception) {}
        lightSensorManager = null
        lightSensor = null
    }

    // ── v6.3 지시 6·8: 경로·안내 누락 시 resync 요청 ───────────────────
    private var lastResyncRequestAtMs = 0L
    private var resyncAttempts = 0
    private var resyncSentCount = 0
    /** v6.4: 마지막으로 resync 를 보낸 안내 세대 번호 — 바뀌면(새 경로·안내) 시도를 처음부터 다시 센다 */
    private var lastResyncGuideSeq = com.rokid.hud.shared.guide.GuideResyncPolicy.GUIDE_SEQ_UNKNOWN

    private fun maybeRequestResync(s: HudState) {
        try {
            // v6.4: 데이터가 돌아오거나 안내 세대(guideSeq)가 바뀌면 시도 횟수를 0 으로 되돌린다.
            if (com.rokid.hud.shared.guide.GuideResyncPolicy.shouldResetAttemptsV64(
                    s.waypoints.size, s.instruction.isBlank(), s.guideSeq, lastResyncGuideSeq
                )
            ) {
                resyncAttempts = 0
            }
            val now = System.currentTimeMillis()
            // v6.4: 5회 넘으면 15초 간격 느린 재시도로 계속 요청한다(영구 포기하지 않는다).
            if (com.rokid.hud.shared.guide.GuideResyncPolicy.shouldRequestV64(
                    guideActive = s.guideActive,
                    guideSeq = s.guideSeq,
                    waypoints = s.waypoints.size,
                    instructionBlank = s.instruction.isBlank(),
                    lastRequestAtMs = lastResyncRequestAtMs,
                    nowMs = now,
                    attempts = resyncAttempts,
                    lastGuideSeq = lastResyncGuideSeq
                )
            ) {
                lastResyncRequestAtMs = now
                resyncAttempts++
                resyncSentCount++
                lastResyncGuideSeq = s.guideSeq
                Log.i(TAG, "resync 요청 #$resyncAttempts — waypoints=${s.waypoints.size} instrBlank=${s.instruction.isBlank()} gseq=${s.guideSeq}")
                btClient?.sendResync()
            }
        } catch (_: Exception) {}
    }

    /** v4.3: 차량 주행 안내 중인가(도보·대중교통·도착·주차장/건물 내 제외). */
    private fun isDrivingForLane(s: HudState): Boolean {
        if (s.waypoints.isEmpty()) return false
        if (s.instruction.contains("도착했습니다")) return false
        if (s.travelMode.equals("walking", true) || s.travelMode.equals("transit", true)) return false
        val icon = s.iconMode.lowercase()
        if (icon.isNotEmpty() && icon != "driving") return false
        return true
    }

    /** v2.22: 배터리 부족(20% 이하) 안내 — 안경 스피커로 한 번만. */
    private fun speakBatteryLow(pct: Int) {
        if (!ttsReady) return
        try {
            tts?.speak("안경 배터리가 $pct 프로입니다. 충전해 주세요.", TextToSpeech.QUEUE_FLUSH, null, "battery_low")
        } catch (_: Exception) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hud)
        goFullscreen()
        // v5.5 (#15640): Wake-on-Connect — API 27+ setShowWhenLocked/setTurnScreenOn + 구형 폴백 플래그
        HudWakeController.applyWakeFlags(this)

        hudView = findViewById(R.id.hudView)

        tileManager = TileManager(applicationContext) { hudView.postInvalidate() }
        hudView.tileManager = tileManager

        hudView.onLayoutToggle = { toggleLayout() }
        // v6.2 H03: 비·장갑 오터치로 바로 종료되지 않게 더블탭 종료는 한 번 더 확인한다.
        hudView.onDoubleTap = { requestExitWithConfirm() }
        hudView.onSingleTap = { handleSingleTap() }
        hudView.onLongPressAction = { handleLongPress() }
        // v2.22: 터치패드 앞/뒤 스와이프 — 메뉴 항목 이동, 음성 검색 결과 넘기기
        hudView.onSwipeLeft = { handleSwipe(next = true) }
        hudView.onSwipeRight = { handleSwipe(next = false) }

        tts = TextToSpeech(this, this)
        // v4.3: 안경 자체 전방 카메라 차선 추적기 — 권한·스위치·주행 조건을 만족할 때만 카메라를 연다
        laneCameraTracker = GlassesLaneCameraTracker(applicationContext)
        wifiConnector = WifiConnector(applicationContext)
        wifiConnector.onStatusChanged = { wifiConnected ->
            Log.i(TAG, "Wi-Fi status changed: connected=$wifiConnected")
            runOnUiThread {
                hudView.state = hudView.state.copy(wifiConnected = wifiConnected)
            }
        }

        btClient = BluetoothClient(
            context = this,
            onStateUpdate = { newState ->
                runOnUiThread {
                    // v5.6: 도착 후 자동 종료 신호 — 폰이 5초 유예 뒤 보낸다. 안경 HUD 앱을 깔끔히 종료한다.
                    if (newState.autoExitNow) {
                        finishFromAutoExit()
                        return@runOnUiThread
                    }
                    // v2.12: 시작 시 자동으로 "목적지를 말씀하세요"를 묻지 않는다. 안전운전 모드로 조용히 시작하고,
                    // 음성 검색은 사용자가 안경을 한 번 탭했을 때(handleSingleTap)만 시작한다.
                    // (폰에서 경로·안내가 도착한 뒤 남아 있는 자동 질문 오버레이만 방어적으로 치운다)
                    var displayState = newState
                    if (newState.instruction.isNotBlank() || newState.waypoints.isNotEmpty()) {
                        if (displayState.voiceState == "listening" &&
                            displayState.voiceMessage == "목적지를 말씀하세요"
                        ) {
                            displayState = displayState.copy(voiceState = "idle", voiceMessage = "")
                        }
                    }
                    // Preserve locally-sourced fields that BT state doesn't carry
                    hudView.state = displayState.copy(
                        batteryLevel = hudView.state.batteryLevel,
                        batteryUpdatedAtMs = hudView.state.batteryUpdatedAtMs,
                        wifiConnected = hudView.state.wifiConnected,
                        phoneTtsActive = displayState.phoneTtsActive
                    )
                    // v6.0 2단계 → v6.3: 밝기 자동 커브 — 터널·야간·주변광 센서 보조
                    applyBrightnessProfile(displayState.structureKind)
                    // v6.3 지시 6·8: 폰은 길안내 중인데 경로·안내가 비었으면 resync 요청
                    maybeRequestResync(displayState)
                    // v6.3 지시 11①: 안경 앱이 막 폰과 연결되면 폰 앱을 깨우고(알림·전경 시도) 경로·안내 재동기화를 무장한다.
                    if (newState.btConnected && !wasBtConnected) {
                        lastResyncRequestAtMs = 0L
                        resyncAttempts = 0
                        lastResyncGuideSeq = com.rokid.hud.shared.guide.GuideResyncPolicy.GUIDE_SEQ_UNKNOWN
                        try { btClient.sendHudAction("wake_phone") } catch (_: Exception) {}
                    }
                    // v6.2 (#9): 연결되면(또는 첫 상태 수신 시) 안경 배터리를 즉시 1회 보낸다
                    if (newState.btConnected && (!wasBtConnected || lastBatterySentPct < 0)) {
                        val pct = glassesBatteryPct
                        if (pct in 0..100) {
                            btClient.sendBatteryStatus(pct)
                            lastBatterySentPct = pct
                            lastBatterySentMs = System.currentTimeMillis()
                        }
                    }
                    // v5.5 (#15640): 폰의 `ROKID 연결`/`StateMessage` 수신(연결 성립·화면 꺼짐) 시 HUD 깨우기 시도
                    //   짧은 타임아웃(2.5초 이하) PARTIAL_WAKE_LOCK + 즉시 해제 · 안전 try-catch
                    try {
                        HudWakeController.wakeOnConnect(
                            activity = this@HudActivity,
                            btConnected = newState.btConnected,
                            connectionJustEstablished = newState.btConnected && !wasBtConnected
                        )
                    } catch (_: Exception) {}
                    // v6.1 N-20: BT 끊김 → 대기 중 타일 pending 비우기(재연결 후 즉시 재요청)
                    if (wasBtConnected && !newState.btConnected) tileManager.clearPending()
                    wasBtConnected = newState.btConnected
                    // v2.22: 안내가 끝났거나 음성 대화가 시작되면 터치 메뉴를 닫는다.
                    if (hudView.touchMenu.isOpen &&
                        (!isNavigating(displayState) || voicePromptActive(displayState))
                    ) {
                        hudView.touchMenu.close()
                        hudView.invalidate()
                    }
                    tileManager.onTileRequestViaProxy = if (newState.btConnected) {
                        { z, x, y, id -> btClient.sendTileRequest(z, x, y, id) }
                    } else null
                    // Update disk cache size from settings
                    if (newState.tileCacheSizeMb != hudView.state.tileCacheSizeMb) {
                        tileManager.updateCacheSize(newState.tileCacheSizeMb)
                    }
                    // v6.2 H01: 폰 TTS 가 말하는 중이면 안경 자체 TTS 는 같은 안내를 두 번 읽지 않는다.
                    if (newState.ttsEnabled && !newState.phoneTtsActive && ttsReady
                        && newState.instruction.isNotBlank()
                        && newState.instruction != lastSpokenInstruction
                    ) {
                        lastSpokenInstruction = newState.instruction
                        speakInstruction(newState.instruction, newState.stepDistance, newState.useImperial)
                    }
                }
            },
            // v2.21: 접속할 때 내 앱 버전을 폰에 알린다(폰이 자동 펌업 여부를 판단).
            appVersionCode = BuildConfig.VERSION_CODE,
            appVersionName = BuildConfig.VERSION_NAME,
            onWifiCreds = { ssid, pass, enabled ->
                if (enabled && ssid.isNotBlank()) {
                    Log.i(TAG, "Auto-connecting to Wi-Fi: $ssid")
                    wifiConnector.connect(ssid, pass)
                } else {
                    Log.i(TAG, "Disconnecting shared Wi-Fi")
                    wifiConnector.disconnect()
                }
            }
        )
        btClient.onTileReceived = { id, data -> tileManager.deliverTile(id, data) }
        // v6.1 N-20: BT 연결 해제 콜백에서도 대기 중 타일 pending 초기화
        btClient.onDisconnected = { runOnUiThread { tileManager.clearPending() } }
        // v2.21: 폰이 밀어 준 새 안경 앱 APK — SHA-256 검증을 통과한 파일만 설치 화면으로 넘어온다.
        btClient.onApkReceived = { file ->
            Log.i(TAG, "새 안경 앱 APK 수신: ${file.name} (${file.length()}B)")
            runOnUiThread { installReceivedApk(file) }
        }
        btClient.onApkFailed = { reason -> Log.w(TAG, "안경 앱 펌업 실패: $reason") }
        btClient.onApkProgress = { got, total ->
            if (total > 0 && (got == 0 || got == total)) {
                Log.i(TAG, "안경 앱 수신 진행 $got/$total")
            }
        }

        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        mainHandler.postDelayed(batteryReportRunnable, 1_000L)
        // v4.3: 안경 카메라 차선 추적 상태 갱신 시작(1초 주기 · 스냅샷은 1.8초 간격)
        mainHandler.postDelayed(laneTickRunnable, 1_500L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION), Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION))
        }
        requestPermissionsAndStartBt()
        // v6.3 지시 4: 주변광 센서(TYPE_LIGHT) 보조 시작(없는 기기는 무시)
        startLightSensor()
        // v5.7: 앱을 직접 열었을 때도 상시 대기 서비스가 꺼져 있고 설정 ON 이면 함께 올려 둔다.
        try {
            if (StandbySetting.isEnabled(this) && !BtStandbyService.isRunning()) BtStandbyService.start(this)
        } catch (_: Exception) {
        }
    }

    private val doubleBackReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ROKID_DOUBLE_BACK_ACTION) {
                Log.i(TAG, "Double-tap back broadcast received — request exit")
                requestExitWithConfirm()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        exitWhenStoppedRunnable?.let { mainHandler.removeCallbacks(it) }
        exitWhenStoppedRunnable = null
        launchingExternalActivity = false
    }

    /** v5.5 (#15640): 깨우기 서비스가 HUD 를 앞으로 가져올 때(singleTask) — 깨우기 플래그 재적용 + 화면 깨우기 시도. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        try {
            HudWakeController.applyWakeFlags(this)
            HudWakeController.wakeOnce(this)
        } catch (_: Exception) {}
    }

    override fun onStop() {
        super.onStop()
        if (launchingExternalActivity || isFinishing) return
        // v6.2 G10/P1-6: 내비 안내 중에는 카메라 등 다른 앱으로 잠시 전환해도 HUD 를 바로 닫지 않는다(5분 유예).
        val delay = if (isNavigating(hudView.state)) NAV_EXIT_ON_STOP_DELAY_MS else EXIT_ON_STOP_DELAY_MS
        val runnable = Runnable {
            Log.i(TAG, "App moved to background — shutting down")
            shutdownApp(showMessage = false)
        }
        exitWhenStoppedRunnable = runnable
        mainHandler.postDelayed(runnable, delay)
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event != null && event.action == KeyEvent.ACTION_DOWN) {
            // v0.71.2 (VOICE-01): 길게 누를 때 반복되는 KEY_DOWN(repeatCount>0)은 무시 — 원터치 음성 제보가 중복 전송되지 않게
            if (event.repeatCount > 0) return true
            val s = hudView.state
            // v3.9: 주행·안내 중 안경테 1회 터치(DPAD_CENTER/ENTER) → 폰 음성 제보·보정 듣기
            // v6.8 (A-05): **안내가 끝난 뒤에도** 원터치 음성 오류 보고가 되도록 DPAD_CENTER 는 안내 중이 아니어도 받는다.
            //   (안내 종료 후 1터치가 목적지 대화로 빠져 "다시 한 번 말씀해 주세요"가 반복되던 문제)
            val voiceTapKey = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                (event.keyCode == KeyEvent.KEYCODE_ENTER && isNavigating(s))
            if (voiceTapKey && s.btConnected && !voicePromptActive(s)) {
                Log.i(TAG, "Touchpad single tap (${event.keyCode}) — voice field report")
                handleSingleTap()
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_ENTER) {
                Log.i(TAG, "Touchpad double-tap (KEYCODE_ENTER) — request exit")
                requestExitWithConfirm()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        exitWhenStoppedRunnable?.let { mainHandler.removeCallbacks(it) }
        mainHandler.removeCallbacks(laneTickRunnable)
        mainHandler.removeCallbacks(localVoiceTimeout)
        mainHandler.removeCallbacks(localVoiceRetryRunnable)
        // v0.70 (opt P1-5): 15초 배터리 보고 루프 제거 — Activity 파괴 후에도 깨어나던 배터리 누수
        mainHandler.removeCallbacks(batteryReportRunnable)
        try { localVoiceRecognizer?.destroy() } catch (_: Exception) {}
        localVoiceRecognizer = null
        stopLightSensor()
        if (::laneCameraTracker.isInitialized) laneCameraTracker.release()
        try { unregisterReceiver(doubleBackReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        btClient.stop()
        wifiConnector.disconnect()
        tileManager.shutdown()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val ko = tts?.setLanguage(Locale.KOREAN)
            var ok = ko != TextToSpeech.LANG_MISSING_DATA && ko != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ok) {
                val en = tts?.setLanguage(Locale.US)
                ok = en != TextToSpeech.LANG_MISSING_DATA && en != TextToSpeech.LANG_NOT_SUPPORTED
            }
            ttsReady = ok
            if (ttsReady) {
                Log.i(TAG, "TTS initialized successfully")
            } else {
                Log.w(TAG, "TTS language not supported")
            }
        } else {
            Log.w(TAG, "TTS init failed with status $status")
        }
    }

    private fun speakInstruction(instruction: String, distance: Double, useImperial: Boolean) {
        if (!ttsReady) return
        // v5.2 (#5): 마일·피트 설정 삭제 — 항상 km/m 로 읽는다(예전 값이 와도 무시)
        val distText = if (false && useImperial) {
            val feet = distance * 3.28084
            val miles = distance / 1609.344
            when {
                miles >= 0.1 -> String.format(java.util.Locale.US, "%.1f마일 후", miles)
                feet >= 50 -> "${feet.toInt()}피트 후"
                distance > 0 -> "잠시 후"
                else -> ""
            }
        } else {
            when {
                distance >= 1000 -> String.format(java.util.Locale.US, "%.1f킬로미터 후", distance / 1000)
                distance >= 50 -> "${distance.toInt()}미터 후"
                distance > 0 -> "잠시 후"
                else -> ""
            }
        }
        val speech = if (distText.isNotBlank()) "$instruction, $distText" else instruction
        tts?.speak(speech, TextToSpeech.QUEUE_FLUSH, null, "nav_step")
    }

    // ── 음성 목적지 안내 ─────────────────────────────────────────────────
    // v2.12: 자동 음성 질문 제거 — 음성 검색은 오직 사용자가 안경을 한 번 탭할 때만(handleSingleTap) 시작한다.

    private fun voicePromptActive(state: HudState): Boolean =
        state.voiceState.isNotBlank() && state.voiceState != "idle"

    private fun handleSingleTap() {
        val s = hudView.state
        // v2.22: 음성 인식 중에 안경을 다시 터치하면 **즉시 취소**한다.
        if (s.voiceState == "listening") {
            btClient.sendHudAction(ACTION_VOICE_CANCEL)
            return
        }
        // v2.22: 터치 메뉴가 열려 있으면 지금 항목을 실행한다.
        if (hudView.touchMenu.isOpen) {
            val item = hudView.touchMenu.selected()
            hudView.touchMenu.close()
            hudView.invalidate()
            if (item != null) btClient.sendHudAction(item.action)
            return
        }
        if (voicePromptActive(s)) {
            when (s.voiceState) {
                "confirm" -> btClient.sendVoiceAction("cycle", s.voiceMode)
                "starting" -> {}
                else -> btClient.sendVoiceAction("retry")
            }
            return
        }
        if (s.btConnected) {
            // v3.9: 주행·안내 중 안경테 1회 터치 = **음성 제보·보정 트리거**.
            //   "현재 제한속도 50킬로로 수정", "이동식 카메라 있어", "제한속도 얼마야",
            //   "여기 어린이보호구역이야 / 아냐", "4차선 마지막 차선 직좌 표시로 변경" 등을 말하면
            //   폰이 [VoiceFieldReportParser] 로 해석해 즉시 반영한다. ("안내취소"도 여기서 함께 처리)
            //   (경로 취소·카메라 제보·음성 명령 메뉴는 길게 누르기로 연다)
            // v6.8 (A-05): 안내 중이든 아니든 원터치 = 음성 오류 보고(폰 STT + 안경 로컬 STT 병렬).
            //   목적지 검색은 폰이 인식 문장에서 판단해 VoiceNavigator 로 넘긴다(`"목적지 ○○ 검색"`).
            // v0.71.2 (VOICE-01): 800ms 안의 중복 원터치는 무시한다 — 두 번째 트리거가 방금 시작한 듣기를 취소하지 않게
            val nowMs = android.os.SystemClock.elapsedRealtime()
            if (nowMs - lastVoiceReportTapMs < VOICE_REPORT_TAP_DEBOUNCE_MS) {
                Log.i(TAG, "원터치 음성 제보 중복 무시 (${nowMs - lastVoiceReportTapMs}ms)")
                return
            }
            lastVoiceReportTapMs = nowMs
            btClient.sendHudAction(ACTION_VOICE_REPORT)
            startLocalVoiceReport()
            return
        }
        toggleLayout()
    }

    /**
     * v6.8 (A-05): **안경 마이크 로컬 STT** — 안경 앱에서 직접 SpeechRecognizer 로 한 문장을 듣고,
     * 인식문을 `voice_report_text` 로 폰에 보낸다. 폰 BT SPP 에는 오디오 채널이 없어(SPP 데이터 전용),
     *  · 안경 마이크 → 안경 로컬 STT → 텍스트만 SPP 전송(이 경로)
     *  · 폰 마이크 → 폰 SpeechRecognizer/AudioRecord(폴백)
     * 두 경로를 **병렬로** 듣고 먼저 알아들은 문장을 폰이 채택한다.
     * 안경에 SpeechRecognizer 가 없거나 권한이 없으면 조용히 폰 경로만 쓴다.
     */
    private fun startLocalVoiceReport(isRetry: Boolean = false) {
        try {
            if (!isRetry) localVoiceRetries = 0
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
            if (!SpeechRecognizer.isRecognitionAvailable(this)) return
            if (localVoiceActive) {
                localVoiceActive = false
                localVoiceToken++
                try { localVoiceRecognizer?.cancel() } catch (_: Exception) {}
            }
            if (localVoiceRecognizer == null) {
                localVoiceRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            }
            // v0.71.2 (VOICE-01): 시도마다 새 토큰의 리스너 — 이전 세션의 늦은 오류가 지금 듣기를 끄지 않는다
            val token = ++localVoiceToken
            localVoiceRecognizer?.setRecognitionListener(localRecognitionListenerFor(token))
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                // v0.71.2 (VOICE-01): 발화가 끝난 뒤 인식 종료까지 1.8초 여유
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
            }
            localVoiceRecognizer?.startListening(intent)
            localVoiceActive = true
            mainHandler.removeCallbacks(localVoiceTimeout)
            mainHandler.postDelayed(localVoiceTimeout, 14_000L)
        } catch (e: Exception) {
            localVoiceActive = false
            Log.w(TAG, "안경 로컬 STT 시작 실패: ${e.message}")
        }
    }

    /** v0.71.2 (VOICE-01): 토큰이 붙은 안경 로컬 STT 리스너. */
    private fun localRecognitionListenerFor(token: Int): android.speech.RecognitionListener =
        object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                if (token != localVoiceToken) return
                localVoiceActive = false
                // v0.72 (V072-VOICE-02): error=11(서버 연결 끊김)·일시 오류는 새 recognizer 로 1회 조용히 재시도
                val retryable = error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED ||
                    error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                    error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (retryable && localVoiceRetries < 1) {
                    localVoiceRetries++
                    localVoiceRetryToken = localVoiceToken
                    mainHandler.removeCallbacks(localVoiceTimeout)
                    mainHandler.removeCallbacks(localVoiceRetryRunnable)
                    mainHandler.postDelayed(localVoiceRetryRunnable, 300L)
                }
            }
            override fun onResults(results: Bundle?) {
                if (!localVoiceActive || token != localVoiceToken) return
                localVoiceActive = false
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
                if (t.isNotBlank()) {
                    Log.i(TAG, "안경 로컬 STT 인식 — 폰으로 전송(${t.length}자)")
                    btClient.sendHudAction("voice_report_text", 0, t)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

    /** v0.72 (V072-VOICE-02): 안경 로컬 STT 재시도 — 새 recognizer 로 다시 듣는다(1회). */
    private var localVoiceRetries = 0
    private var localVoiceRetryToken = 0
    private val localVoiceRetryRunnable = Runnable {
        if (localVoiceRetryToken != localVoiceToken) return@Runnable
        try {
            try { localVoiceRecognizer?.cancel() } catch (_: Exception) {}
            try { localVoiceRecognizer?.destroy() } catch (_: Exception) {}
            localVoiceRecognizer = null
            startLocalVoiceReport(isRetry = true)
        } catch (e: Exception) {
            Log.w(TAG, "안경 로컬 STT 재시도 실패: ${e.message}")
        }
    }

    /** 안내 중인지 — 경로선이 있고 도착 안내가 아닐 때. */
    private fun isNavigating(s: HudState): Boolean =
        s.waypoints.isNotEmpty() && !s.instruction.contains("도착했습니다")

    /**
     * v2.22: 터치패드 앞/뒤 스와이프.
     *  - 터치 메뉴가 열려 있으면 항목 이동,
     *  - 음성 검색 확인 단계에서는 결과 후보를 넘긴다(최대 10곳).
     */
    private fun handleSwipe(next: Boolean) {
        val s = hudView.state
        if (hudView.touchMenu.isOpen) {
            hudView.touchMenu.move(if (next) 1 else -1)
            hudView.invalidate()
            return
        }
        if (s.voiceState == "confirm") {
            btClient.sendHudAction(if (next) ACTION_RESULT_NEXT else ACTION_RESULT_PREV)
            return
        }
    }

    private fun handleLongPress() {
        val s = hudView.state
        if (voicePromptActive(s)) {
            if (s.voiceState == "confirm" || s.voiceState == "starting") {
                btClient.sendVoiceAction("start", s.voiceMode)
            }
            return
        }
        // v2.25: 안내 중(가상 체험 포함) 길게 누르기 = 터치 메뉴(경로 취소·카메라 제보·음성 명령).
        //        1터치는 음성 명령이 열리므로, 메뉴는 길게 누르기로 옮겼다.
        if (s.btConnected && isNavigating(s)) {
            hudView.touchMenu.open()
            hudView.invalidate()
            return
        }
        // 길게 누르기 = HUD 레이아웃 전환 (전체 → 코너 → 요약)
        toggleLayout()
    }

    private fun toggleLayout() {
        hudView.state = hudView.state.toggleLayout()
    }

    /** v6.2 H03: 더블탭 종료 확인 — 첫 탐에는 “ 한 번 더" 안내, 2.5초 안에 한 번 더 탐하면 종료. */
    private var exitConfirmArmedUntil = 0L
    private var exitNoticeRevertRunnable: Runnable? = null

    private fun requestExitWithConfirm(showMessage: Boolean = true) {
        if (isShuttingDown) return
        val now = System.currentTimeMillis()
        if (now <= exitConfirmArmedUntil) {
            exitConfirmArmedUntil = 0L
            shutdownApp(showMessage)
            return
        }
        exitConfirmArmedUntil = now + EXIT_CONFIRM_WINDOW_MS
        exitNoticeRevertRunnable?.let { mainHandler.removeCallbacks(it) }
        hudView.state = hudView.state.copy(closingMessage = EXIT_CONFIRM_MESSAGE)
        val revert = Runnable {
            if (!isShuttingDown && hudView.state.closingMessage == EXIT_CONFIRM_MESSAGE) {
                hudView.state = hudView.state.copy(closingMessage = null)
            }
        }
        exitNoticeRevertRunnable = revert
        mainHandler.postDelayed(revert, EXIT_CONFIRM_WINDOW_MS)
    }

    private fun shutdownApp(showMessage: Boolean = true) {
        if (isShuttingDown) return
        isShuttingDown = true
        exitWhenStoppedRunnable?.let { mainHandler.removeCallbacks(it) }
        exitWhenStoppedRunnable = null
        if (showMessage && !isFinishing) {
            hudView.state = hudView.state.copy(closingMessage = CLOSING_MESSAGE)
            mainHandler.postDelayed({
                doShutdown()
            }, CLOSING_MESSAGE_DURATION_MS)
        } else {
            doShutdown()
        }
    }

    private fun doShutdown() {
        Log.i(TAG, "Shutting down app")
        finishAndRemoveTask()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun installReceivedApk(file: File) {
        try {
            launchingExternalActivity = true
            val uri: Uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            Log.i(TAG, "Install intent started for received APK")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch installer: ${e.message}")
        }
    }

    private fun requestPermissionsAndStartBt() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN)
                != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CHANGE_WIFI_STATE)
            != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.CHANGE_WIFI_STATE)
        // v4.3: 안경 카메라 차선 정렬용 전방 카메라 권한(카메라 미지원 기기는 요청하지 않는다)
        val hasCameraFeature = try { packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) } catch (_: Exception) { false }
        if (hasCameraFeature && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.CAMERA)
        // v6.8 (A-05): 안경 마이크 로컬 STT 용
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.RECORD_AUDIO)
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), RC_BT)
        }
        // Always start BT regardless of permission results -- on Rokid glasses
        // standard permissions may not apply or dialogs may not show
        btClient.start()
        Log.i(TAG, "Bluetooth client started (permissions pending: ${needed.size})")
    }

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(rc, perms, results)
        Log.i(TAG, "Permissions result: rc=$rc granted=${results.count { it == PackageManager.PERMISSION_GRANTED }}/${results.size}")
        // v4.3: 카메라 권한 결과가 오면 다음 틱을 기다리지 않고 바로 차선 추적 조건을 다시 본다
        updateGlassesLaneFit()
    }

    @Suppress("DEPRECATION")
    private fun goFullscreen() {
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Exception) {}

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.decorView?.let { decor ->
                    decor.windowInsetsController?.let { ctrl ->
                        ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                        ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    }
                }
            }
        } catch (_: Exception) {}

        try {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        } catch (_: Exception) {}
    }
}
