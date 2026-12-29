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

    /** v5.6: 도착 후 자동 종료 — 폰의 종료 신호(`autoExitNow`)를 받으면 HUD 앱을 깔끔히 종료한다. */
    private fun finishFromAutoExit() {
        try { hudView.touchMenu.close() } catch (_: Exception) {}
        try {
            finishAndRemoveTask()
        } catch (_: Exception) {
            try { finish() } catch (_: Exception) {}
        }
    }

    /**
     * v0.75 (v0.75-BRIGHT-SYNC-01): **안경 기본 밝기 단계 실시간 연동**.
     *  - 내비 앱 자체 주야간 자동 커브·고정 밝기가 안경(시스템) 기본 밝기(`Settings.System.SCREEN_BRIGHTNESS`)를
     *    덮어쓰지 않는다.
     *  - 실행 중 기본 밝기 단계가 바뀌면([baseBrightnessObserver] 또는 상태 틱) 창 밝기를 같은 비율로 즉시 맞춘다.
     *  - 시스템 기본 밝기를 읽지 못할 때만 종전 주야간 자동 커브로 폴백한다.
     */
    private fun applyBrightnessProfile(structureKind: String) {
        try {
            val s = hudView.state
            val sysRaw = readSystemBrightness()
            var fallback = -1f
            if (s.brightnessAuto) {
                val cal = java.util.Calendar.getInstance()
                val minuteOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
                val ss = com.rokid.hud.shared.guide.HudBrightnessPolicy.sunriseSunsetMinutes(cal.get(java.util.Calendar.DAY_OF_YEAR))
                val sunrise = ss?.first ?: (7 * 60)
                val sunset = ss?.second ?: (17 * 60 + 20)
                fallback = com.rokid.hud.shared.guide.HudBrightnessPolicy.brightnessFor(
                    minuteOfDay, sunrise, sunset,
                    inTunnel = structureKind.equals("tunnel", ignoreCase = true),
                    lux = ambientLux,
                    strength = s.brightnessStrength,
                    manualFixed = false
                )
            }
            val target = com.rokid.hud.shared.guide.BrightnessSyncPolicy.resolve(sysRaw, fallback)
            if (target < 0f) return
            lastSystemBrightnessRaw = sysRaw
            val lp = window.attributes
            if (com.rokid.hud.shared.guide.BrightnessSyncPolicy.needsApply(lp.screenBrightness, target)) {
                lp.screenBrightness = target
                window.attributes = lp
                val level = com.rokid.hud.shared.guide.BrightnessSyncPolicy.levelOf(target)
                Log.i(TAG, "안경 밝기 연동: ${level}/10 (screenBrightness=${String.format(Locale.US, "%.2f", target)}) 시스템값=$sysRaw")
            }
            // 기본 밝기를 그대로 따르므로 글자 알파 다운 커브는 더 이상 덧씌우지 않는다
            if (hudView.textAlpha != 1f) hudView.textAlpha = 1f
        } catch (_: Exception) {}
    }

    // ── v0.75 (BRIGHT-SYNC-01): 안경 기본 밝기 읽기·실시간 감시 ──────────────
    /** 마지막으로 읽은 시스템 밝기 원값(0..255, 모르면 -1) */
    private var lastSystemBrightnessRaw: Int = -1
    private var baseBrightnessObserver: android.database.ContentObserver? = null

    /** `Settings.System.SCREEN_BRIGHTNESS` 원값(0..255). 못 읽으면 -1. */
    private fun readSystemBrightness(): Int {
        return try {
            val raw = android.provider.Settings.System.getInt(
                contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, -1
            )
            if (raw > 0) raw else {
                // Android 9+ 실수 밝기(0..1) 폴백
                val f = android.provider.Settings.System.getFloat(
                    contentResolver, "screen_brightness_float", -1f
                )
                if (f > 0f) kotlin.math.round(f * 255f).toInt() else -1
            }
        } catch (_: Exception) {
            -1
        }
    }

    private fun startBaseBrightnessSync() {
        try {
            // 앱 시작 즉시 현재 기본 밝기로 맞춘다
            applyBrightnessProfile(hudView.state.structureKind)
            if (baseBrightnessObserver == null) {
                val obs = object : android.database.ContentObserver(mainHandler) {
                    override fun onChange(selfChange: Boolean) {
                        val raw = readSystemBrightness()
                        if (com.rokid.hud.shared.guide.BrightnessSyncPolicy.changed(lastSystemBrightnessRaw, raw)) {
                            Log.i(TAG, "안경 기본 밝기 변경 감지: $lastSystemBrightnessRaw → $raw")
                            applyBrightnessProfile(hudView.state.structureKind)
                        }
                    }
                }
                baseBrightnessObserver = obs
                contentResolver.registerContentObserver(
                    android.provider.Settings.System.getUriFor(android.provider.Settings.System.SCREEN_BRIGHTNESS), true, obs
                )
                contentResolver.registerContentObserver(
                    android.provider.Settings.System.getUriFor("screen_brightness_float"), true, obs
                )
            }
        } catch (_: Exception) {}
    }

    private fun stopBaseBrightnessSync() {
        try {
            baseBrightnessObserver?.let { contentResolver.unregisterContentObserver(it) }
        } catch (_: Exception) {}
        baseBrightnessObserver = null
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

    /** v2.22: 배터리 부족(20% 이하) 안내 — 안경 스피커로 한 번만. */
    private fun speakBatteryLow(pct: Int) {
        if (!ttsReady) return
        try {
            tts?.speak("안경 배터리가 $pct 프로입니다. 충전해 주세요.", TextToSpeech.QUEUE_FLUSH, null, "battery_low")
        } catch (_: Exception) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 초기화 예외가 나도 #000000 블랙아웃 무반응 대신 짧은 녹색 오류 문구를 띄운다
        try {
            setupHud()
        } catch (e: Exception) {
            Log.e(TAG, "HUD 초기화 오류: ${e.message}")
            showStartupError("초기화 오류 — 앱을 다시 열어 주세요")
        }
    }

    /** v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): onCreate 핵심 초기화 — 예외는 [onCreate] 가 받아 HUD 문구로 알린다. */
    private fun setupHud() {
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

        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): TextToSpeech 는 첫 프레임 이후(runDeferredInit)로 미룬다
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
                        // v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 종료 신호를 받았음을 폰에 먼저 알린다(폰은 이 ack 뒤 소켓 정리)
                        try { btClient.sendHudAction("auto_exit_ack") } catch (_: Exception) {}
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
                    // v6.3 지시 11①: 안경 앱이 막 폰과 연결되면 폰 앱을 깨우고(알림·전경 시도) 경로·안내 재동기화를 무장한다.
                    if (newState.btConnected && !wasBtConnected) {
                        lastResyncRequestAtMs = 0L
                        resyncAttempts = 0
                        lastResyncGuideSeq = com.rokid.hud.shared.guide.GuideResyncPolicy.GUIDE_SEQ_UNKNOWN
                        try { btClient.sendHudAction("wake_phone") } catch (_: Exception) {}
                    }
                    // v6.3 지시 6·8 → v0.86 (BT-DISCONNECT-CLEAR-HUD-01): 폰은 길안내 중인데 경로·안내가 비었으면 resync 요청.
                    //   재연결이면 바로 위에서 시도 횟수를 0 으로 되돌린 뒤 즉시 판정하므로 바로 resync 가 나간다.
                    maybeRequestResync(displayState)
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION), Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION))
        }
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 권한 요청·BT 시작은 미지원/가려짐 환경에서도 보호해 즉시 시작한다
        requestPermissionsAndStartBt()
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 부가 초기화(TextToSpeech·배터리 수신기·밝기 옵저버·주변광 센서·상시 대기)는
        // 첫 프레임(초기 대기 화면)이 그려진 뒤로 미룬다 — 신규 설치·권한 0개(RV301)에서 검은 화면 무반응 방지
        try {
            window.decorView.post { runDeferredInit() }
            hudView.postInvalidate()
        } catch (e: Exception) {
            Log.w(TAG, "지연 초기화 예약 실패 — 즉시 실행: ${e.message}")
            runDeferredInit()
        }
    }

    /** v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 첫 프레임 이후 부가 초기화 — 항목마다 예외를 격리한다. */
    private fun runDeferredInit() {
        try { tts = TextToSpeech(this, this) } catch (e: Exception) { Log.w(TAG, "TTS 초기화 실패: ${e.message}") }
        try { registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (e: Exception) {
            Log.w(TAG, "배터리 수신기 등록 실패: ${e.message}")
        }
        mainHandler.postDelayed(batteryReportRunnable, 1_000L)
        // v0.75 (BRIGHT-SYNC-01): 기본 안경 밝기 실시간 연동 시작
        try { startBaseBrightnessSync() } catch (e: Exception) { Log.w(TAG, "밝기 연동 시작 실패: ${e.message}") }
        // v6.3 지시 4: 주변광 센서(TYPE_LIGHT) 보조 시작(없는 기기는 무시)
        try { startLightSensor() } catch (e: Exception) { Log.w(TAG, "주변광 센서 시작 실패: ${e.message}") }
        // v5.7: 앱을 직접 열었을 때도 상시 대기 서비스가 꺼져 있고 설정 ON 이면 함께 올려 둔다.
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 필수 권한(BLUETOOTH_CONNECT) 허용 전에는 connectedDevice 전경 서비스를 시작하지 않는다.
        try {
            if (StandbySetting.isEnabled(this) && !BtStandbyService.isRunning() && standbyStartAllowed()) BtStandbyService.start(this)
        } catch (_: Exception) {
        }
    }

    /** v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 상시 대기 전경 서비스 시작 가능 여부 — BLUETOOTH_CONNECT 허용 전에는 시작하지 않는다. */
    private fun standbyStartAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 초기화·런타임 예외 시 #000000 블랙아웃 대신 짧은 녹색 상태/오류 문구를 띄운다. */
    private fun showStartupError(message: String) {
        try {
            if (::hudView.isInitialized) {
                hudView.startupNotice = message
                hudView.invalidate()
                return
            }
        } catch (_: Exception) {
        }
        try {
            // hudView 조차 만들지 못한 경우: 최소 HUD 뷰를 직접 붙여 녹색 문구라도 띄운다
            val fallback = HudView(applicationContext)
            fallback.startupNotice = message
            hudView = fallback
            setContentView(fallback)
        } catch (e: Exception) {
            Log.e(TAG, "상태 문구 표시 실패: ${e.message}")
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
        mainHandler.removeCallbacks(localVoiceTimeout)
        mainHandler.removeCallbacks(localVoiceRetryRunnable)
        // v0.70 (opt P1-5): 15초 배터리 보고 루프 제거 — Activity 파괴 후에도 깨어나던 배터리 누수
        mainHandler.removeCallbacks(batteryReportRunnable)
        try { localVoiceRecognizer?.destroy() } catch (_: Exception) {}
        localVoiceRecognizer = null
        stopLightSensor()
        stopBaseBrightnessSync()
        try { unregisterReceiver(doubleBackReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 초기화 도중 예외로 일부 필드가 비어 있어도 onDestroy 가 죽지 않게 보호
        try { if (::btClient.isInitialized) btClient.stop() } catch (_: Exception) {}
        try { if (::wifiConnector.isInitialized) wifiConnector.disconnect() } catch (_: Exception) {}
        try { if (::tileManager.isInitialized) tileManager.shutdown() } catch (_: Exception) {}
        try { tts?.stop() } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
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
        // v6.8 (A-05): 안경 마이크 로컬 STT 용
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.RECORD_AUDIO)
        if (needed.isNotEmpty()) {
            // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): requestPermissions() 미지원/가려짐 환경에서도 예외로 BT 시작·대기 화면이 막히지 않게 보호
            try {
                ActivityCompat.requestPermissions(this, needed.toTypedArray(), RC_BT)
            } catch (e: Exception) {
                Log.w(TAG, "권한 요청 대화상자 실패 — BT 시작은 계속: ${e.message}")
            }
        }
        // Always start BT regardless of permission results -- on Rokid glasses
        // standard permissions may not apply or dialogs may not show
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): BT 시작 실패도 예외로 죽지 않고 HUD 상태 문구로 알린다
        try {
            btClient.start()
            Log.i(TAG, "Bluetooth client started (permissions pending: ${needed.size})")
        } catch (e: Exception) {
            Log.e(TAG, "Bluetooth client 시작 실패: ${e.message}")
            showStartupError("Bluetooth 시작 오류 — 앱을 다시 열어 주세요")
        }
    }

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(rc, perms, results)
        Log.i(TAG, "Permissions result: rc=$rc granted=${results.count { it == PackageManager.PERMISSION_GRANTED }}/${results.size}")
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 권한 허용 직후에만 상시 대기 전경 서비스를 올린다
        if (rc == RC_BT && standbyStartAllowed()) {
            try {
                if (StandbySetting.isEnabled(this) && !BtStandbyService.isRunning()) BtStandbyService.start(this)
            } catch (_: Exception) {
            }
        }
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
