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
        private const val CLOSING_MESSAGE_DURATION_MS = 1800L
        private const val CLOSING_MESSAGE = "Rokid Maps를 종료합니다"
        private const val VOICE_AUTO_REQUEST_DELAY_MS = 1500L
    }

    private lateinit var hudView: HudView
    private lateinit var btClient: BluetoothClient
    private lateinit var tileManager: TileManager
    private lateinit var wifiConnector: WifiConnector

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lastSpokenInstruction = ""

    /** Set true when we start another activity (e.g. installer) so onStop doesn't exit the app. */
    private var launchingExternalActivity = false
    /** Set true when we're showing "Rokid Maps is closing" so we don't double-invoke shutdown. */
    private var isShuttingDown = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var exitWhenStoppedRunnable: Runnable? = null
    /** 앱 실행 후 음성 안내를 한 번만 자동 요청 */
    private var voiceAutoRequested = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (scale > 0) (level * 100) / scale else -1
            hudView.state = hudView.state.copy(batteryLevel = pct)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hud)
        goFullscreen()

        hudView = findViewById(R.id.hudView)

        tileManager = TileManager(applicationContext) { hudView.postInvalidate() }
        hudView.tileManager = tileManager

        hudView.onLayoutToggle = { toggleLayout() }
        hudView.onDoubleTap = { shutdownApp() }
        hudView.onSingleTap = { handleSingleTap() }
        hudView.onLongPressAction = { handleLongPress() }

        tts = TextToSpeech(this, this)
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
                    // 폰에서 내비가 시작돼 경로·안내가 도착하면 음성 자동 질문 예약을 취소하고,
                    // 앱 시작 직후의 "목적지를 말씀하세요" 오버레이가 남아 있으면 닫은 것으로 보여 준다.
                    var displayState = newState
                    if (newState.instruction.isNotBlank() || newState.waypoints.isNotEmpty()) {
                        voiceAutoRequested = true
                        if (displayState.voiceState == "listening" &&
                            displayState.voiceMessage == "목적지를 말씀하세요"
                        ) {
                            displayState = displayState.copy(voiceState = "idle", voiceMessage = "")
                        }
                    }
                    // Preserve locally-sourced fields that BT state doesn't carry
                    hudView.state = displayState.copy(
                        batteryLevel = hudView.state.batteryLevel,
                        wifiConnected = hudView.state.wifiConnected
                    )
                    tileManager.onTileRequestViaProxy = if (newState.btConnected) {
                        { z, x, y, id -> btClient.sendTileRequest(z, x, y, id) }
                    } else null
                    // Update disk cache size from settings
                    if (newState.tileCacheSizeMb != hudView.state.tileCacheSizeMb) {
                        tileManager.updateCacheSize(newState.tileCacheSizeMb)
                    }
                    maybeRequestVoice(newState)
                    if (newState.ttsEnabled && ttsReady
                        && newState.instruction.isNotBlank()
                        && newState.instruction != lastSpokenInstruction
                    ) {
                        lastSpokenInstruction = newState.instruction
                        speakInstruction(newState.instruction, newState.stepDistance, newState.useImperial)
                    }
                }
            },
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

        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION), Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(doubleBackReceiver, IntentFilter(ROKID_DOUBLE_BACK_ACTION))
        }
        requestPermissionsAndStartBt()
    }

    private val doubleBackReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ROKID_DOUBLE_BACK_ACTION) {
                Log.i(TAG, "Double-tap back broadcast received — shutting down")
                shutdownApp()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        exitWhenStoppedRunnable?.let { mainHandler.removeCallbacks(it) }
        exitWhenStoppedRunnable = null
        launchingExternalActivity = false
    }

    override fun onStop() {
        super.onStop()
        if (launchingExternalActivity || isFinishing) return
        val runnable = Runnable {
            Log.i(TAG, "App moved to background — shutting down")
            shutdownApp(showMessage = false)
        }
        exitWhenStoppedRunnable = runnable
        mainHandler.postDelayed(runnable, EXIT_ON_STOP_DELAY_MS)
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event != null && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER) {
            Log.i(TAG, "Touchpad double-tap (KEYCODE_ENTER) — shutting down")
            shutdownApp()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        exitWhenStoppedRunnable?.let { mainHandler.removeCallbacks(it) }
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
        val distText = if (useImperial) {
            val feet = distance * 3.28084
            val miles = distance / 1609.344
            when {
                miles >= 0.1 -> String.format("%.1f마일 후", miles)
                feet >= 50 -> "${feet.toInt()}피트 후"
                distance > 0 -> "잠시 후"
                else -> ""
            }
        } else {
            when {
                distance >= 1000 -> String.format("%.1f킬로미터 후", distance / 1000)
                distance >= 50 -> "${distance.toInt()}미터 후"
                distance > 0 -> "잠시 후"
                else -> ""
            }
        }
        val speech = if (distText.isNotBlank()) "$instruction, $distText" else instruction
        tts?.speak(speech, TextToSpeech.QUEUE_FLUSH, null, "nav_step")
    }

    // ── 음성 목적지 안내 ─────────────────────────────────────────────────

    /** 안경 앱을 켜고 폰과 연결됐는데 아직 경로가 없으면 음성으로 목적지를 묻는다. */
    private fun maybeRequestVoice(state: HudState) {
        if (!state.btConnected) return
        // 앱 실행 직후(음성 상태를 아직 한 번도 받기 전)에만 자동으로 묻는다.
        // "경로 취소" 등으로 내비가 끝난 직후에 곧바로 다시 묻지 않도록 voiceState가 비어 있을 때만 동작한다.
        if (state.voiceState.isBlank() && state.waypoints.isEmpty() && state.instruction.isBlank()) {
            if (voiceAutoRequested) return
            voiceAutoRequested = true
            mainHandler.postDelayed({
                val s = hudView.state
                if (s.btConnected && s.voiceState.isBlank() && s.waypoints.isEmpty() && s.instruction.isBlank()) {
                    Log.i(TAG, "음성 목적지 안내 자동 시작 요청")
                    btClient.sendVoiceStart()
                }
            }, VOICE_AUTO_REQUEST_DELAY_MS)
        }
    }

    private fun voicePromptActive(state: HudState): Boolean =
        state.voiceState.isNotBlank() && state.voiceState != "idle"

    private fun handleSingleTap() {
        val s = hudView.state
        if (voicePromptActive(s)) {
            when (s.voiceState) {
                "confirm" -> btClient.sendVoiceAction("cycle", s.voiceMode)
                "starting" -> {}
                else -> btClient.sendVoiceAction("retry")
            }
            return
        }
        if (s.btConnected) {
            // 연결돼 있으면 내비 중에도 한 번 탭 = 음성 명령.
            // 경로 없음 → 목적지 말하기 / 내비 중 → "경로 취소", "재검색", 또는 새 목적지
            btClient.sendVoiceStart()
            return
        }
        toggleLayout()
    }

    private fun handleLongPress() {
        val s = hudView.state
        if (voicePromptActive(s)) {
            if (s.voiceState == "confirm" || s.voiceState == "starting") {
                btClient.sendVoiceAction("start", s.voiceMode)
            }
            return
        }
        // 길게 누르기 = HUD 레이아웃 전환 (전체 → 코너 → 요약)
        toggleLayout()
    }

    private fun toggleLayout() {
        hudView.state = hudView.state.toggleLayout()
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
