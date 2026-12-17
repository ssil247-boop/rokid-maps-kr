package com.rokid.hud.glasses

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Base64
import android.util.Log
import com.rokid.hud.shared.protocol.*
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID

class BluetoothClient(
    private val context: Context,
    private val onStateUpdate: (HudState) -> Unit,
    private val onWifiCreds: ((String, String, Boolean) -> Unit)? = null
) {
    companion object {
        private const val TAG = "HudBtClient"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val RECONNECT_DELAY_MS = 3000L
        /** 안경 탭으로 시작한 음성 명령 세션을 자동 정리 대상에서 보호하는 시간 */
        private const val USER_VOICE_HOLD_MS = 90_000L
    }

    @Volatile private var running = false
    @Volatile private var currentState = HudState()
    @Volatile private var btConnected = false
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var writer: BufferedWriter? = null
    /** 사용자가 안경을 탭해 연 음성 명령 세션의 시각 (0 = 없음) — 내비 중 탭 명령을 Route/Step 이 덮어 지우지 않게 한다. */
    @Volatile private var userVoiceAtMs = 0L
    var onTileReceived: ((id: String, data: String?) -> Unit)? = null
    var onApkReceived: ((File) -> Unit)? = null

    private var apkOutputStream: FileOutputStream? = null
    private var apkFile: File? = null

    fun start() {
        if (running) return
        running = true
        Thread { connectLoop() }.start()
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
    }

    fun getCurrentState(): HudState = currentState

    @SuppressLint("MissingPermission")
    private fun connectLoop() {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = btManager.adapter
        if (adapter == null) {
            Log.e(TAG, "Bluetooth not available")
            return
        }

        while (running) {
            adapter.cancelDiscovery()

            val devices = getBondedDevices(adapter)
            if (devices.isEmpty()) {
                Log.w(TAG, "No bonded devices found, retrying in ${RECONNECT_DELAY_MS}ms")
                Thread.sleep(RECONNECT_DELAY_MS)
                continue
            }

            var connected = false
            for (device in devices) {
                if (!running) break
                val name = try { device.name } catch (_: Exception) { "?" }
                Log.i(TAG, "Trying $name (${device.address})")

                val s = tryConnect(device)
                if (s != null) {
                    socket = s
                    writer = BufferedWriter(OutputStreamWriter(s.outputStream, Charsets.UTF_8))
                    Log.i(TAG, "Connected to $name (${device.address})")
                    connected = true
                    btConnected = true
                    currentState = currentState.copy(btConnected = true)
                    onStateUpdate(currentState)
                    try {
                        readFromSocket(s)
                    } catch (_: Exception) {}
                    try { s.close() } catch (_: Exception) {}
                    writer = null
                    socket = null
                    btConnected = false
                    currentState = currentState.copy(btConnected = false)
                    onStateUpdate(currentState)
                    Log.i(TAG, "Disconnected from $name")
                }
            }

            if (!connected) {
                Log.i(TAG, "No device accepted connection, retrying in ${RECONNECT_DELAY_MS}ms")
            }

            if (running) Thread.sleep(RECONNECT_DELAY_MS)
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBondedDevices(adapter: BluetoothAdapter): List<BluetoothDevice> {
        val bonded = adapter.bondedDevices?.toList() ?: emptyList()
        Log.i(TAG, "Found ${bonded.size} bonded device(s)")
        for (d in bonded) {
            val name = try { d.name } catch (_: Exception) { "?" }
            Log.d(TAG, "  Bonded: $name (${d.address}) class=${d.bluetoothClass?.majorDeviceClass}")
        }
        val phones = bonded.filter { d ->
            d.bluetoothClass?.majorDeviceClass == 0x200
        }
        return if (phones.isNotEmpty()) phones else bonded
    }

    @SuppressLint("MissingPermission")
    private fun tryConnect(device: BluetoothDevice): BluetoothSocket? {
        val methods = listOf<() -> BluetoothSocket>(
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 1) as BluetoothSocket
            }
        )
        val labels = listOf("insecure SPP", "secure SPP", "channel 1 fallback")
        for (i in methods.indices) {
            try {
                val s = methods[i]()
                s.connect()
                Log.i(TAG, "Connected via ${labels[i]}")
                return s
            } catch (e: Exception) {
                Log.w(TAG, "${labels[i]} failed: ${e.message}")
            }
        }
        return null
    }

    private fun readFromSocket(socket: BluetoothSocket) {
        val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
        while (running) {
            val line = reader.readLine() ?: break
            processMessage(line)
        }
    }

    private fun processMessage(line: String) {
        when (val parsed = ProtocolCodec.decode(line)) {
            is ParsedMessage.State -> {
                currentState = currentState.copy(
                    latitude = parsed.msg.latitude,
                    longitude = parsed.msg.longitude,
                    bearing = parsed.msg.bearing,
                    speed = parsed.msg.speed,
                    accuracy = parsed.msg.accuracy,
                    speedLimitKmh = parsed.msg.speedLimitKmh,
                    distToNextStep = parsed.msg.distToNextStep,
                    overSpeed = parsed.msg.overSpeed,
                    transitStopInfo = parsed.msg.transitStopInfo,
                    travelMode = parsed.msg.travelMode.ifBlank { currentState.travelMode },
                    gpsQuality = parsed.msg.gpsQuality.ifBlank { currentState.gpsQuality },
                    cameraDistM = parsed.msg.cameraDistM,
                    cameraLimitKmh = parsed.msg.cameraLimitKmh,
                    sectionRemainingM = parsed.msg.sectionRemainingM,
                    lastStateAtMs = System.currentTimeMillis()
                )
            }
            is ParsedMessage.Route -> {
                // 폰에서 내비가 시작/종료됐다 — 자동으로 떠 있던 음성 질문(듣는 중·오류) 오버레이를 걷어 낸다.
                // (사용자가 방금 탭해서 연 음성 명령 세션은 그대로 둔다.)
                val clearVoice = shouldClearVoicePrompt()
                currentState = currentState.copy(
                    waypoints = parsed.msg.waypoints,
                    totalDistance = parsed.msg.totalDistance,
                    totalDuration = parsed.msg.totalDuration,
                    travelMode = parsed.msg.mode,
                    voiceState = if (clearVoice) "idle" else currentState.voiceState,
                    voiceMessage = if (clearVoice) "" else currentState.voiceMessage
                )
            }
            is ParsedMessage.Summary -> {
                currentState = currentState.copy(
                    summaryPoints = parsed.msg.points,
                    summaryMode = parsed.msg.mode,
                    summaryTotalDistance = parsed.msg.totalDistance,
                    summaryTotalDuration = parsed.msg.totalDuration,
                    summaryChain = parsed.msg.chain,
                    summaryFareWon = parsed.msg.fareWon
                )
            }
            is ParsedMessage.Landmarks -> {
                // v2.16: 폰이 골라 보낸 주요 지점(관공서·역·주요 교차로·유명 지점) — 지도에 점+이름으로 그린다.
                currentState = currentState.copy(landmarks = parsed.msg.items)
            }
            is ParsedMessage.VoicePrompt -> {
                if (parsed.msg.state.isBlank() || parsed.msg.state == "idle") {
                    userVoiceAtMs = 0L
                }
                currentState = currentState.copy(
                    voiceState = parsed.msg.state,
                    voiceDestination = parsed.msg.destination,
                    voiceMode = parsed.msg.mode,
                    voiceMessage = parsed.msg.message
                )
            }
            is ParsedMessage.Step -> {
                // 실제 안내가 오고 있는데 자동으로 떠 있던 음성 질문 오버레이가 남아 있으면 지운다.
                // (내비 중 사용자가 탭해서 띄운 음성 명령·확인 오버레이는 그대로 둔다.)
                val clearVoice = parsed.msg.instruction.isNotBlank() && shouldClearVoicePrompt()
                currentState = currentState.copy(
                    instruction = parsed.msg.instruction,
                    maneuver = parsed.msg.maneuver,
                    stepDistance = parsed.msg.distance,
                    transitType = parsed.msg.transitType,
                    transitLine = parsed.msg.transitLine,
                    boardStop = parsed.msg.boardStop,
                    alightStop = parsed.msg.alightStop,
                    stopCount = parsed.msg.stopCount,
                    departTime = parsed.msg.departTime,
                    arriveTime = parsed.msg.arriveTime,
                    realtime = parsed.msg.realtime,
                    landmark = parsed.msg.landmark,
                    lanes = parsed.msg.lanes,
                    voiceState = if (clearVoice) "idle" else currentState.voiceState,
                    voiceMessage = if (clearVoice) "" else currentState.voiceMessage
                )
            }
            is ParsedMessage.Notification -> {
                if (currentState.streamNotifications) {
                    currentState = currentState.withNotification(
                        NotificationItem(
                            title = parsed.msg.title,
                            text = parsed.msg.text,
                            packageName = parsed.msg.packageName,
                            timeMs = parsed.msg.timeMs
                        )
                    )
                }
            }
            is ParsedMessage.Settings -> {
                val layoutMode = if (parsed.msg.useMiniMap) {
                    when (parsed.msg.miniMapStyle) {
                        "split" -> MapLayoutMode.MINI_SPLIT
                        else -> MapLayoutMode.MINI_BOTTOM
                    }
                } else if (currentState.layoutMode == MapLayoutMode.MINI_SPLIT ||
                    currentState.layoutMode == MapLayoutMode.MINI_BOTTOM
                ) {
                    MapLayoutMode.FULL_SCREEN
                } else {
                    currentState.layoutMode // keep the layout the wearer cycled to (FULL/CORNER/SUMMARY)
                }
                currentState = currentState.copy(
                    ttsEnabled = parsed.msg.ttsEnabled,
                    useImperial = parsed.msg.useImperial,
                    layoutMode = layoutMode,
                    streamNotifications = parsed.msg.streamNotifications,
                    showUpcomingSteps = parsed.msg.showUpcomingSteps,
                    notifications = if (!parsed.msg.streamNotifications) emptyList() else currentState.notifications,
                    showTurnAlert = parsed.msg.showTurnAlert,
                    tileCacheSizeMb = parsed.msg.tileCacheSizeMb,
                    showSpeed = parsed.msg.showSpeed,
                    showSpeedLimit = parsed.msg.showSpeedLimit,
                    travelMode = parsed.msg.travelMode,
                    overspeedAlert = parsed.msg.overspeedAlert,
                    overspeedChimeOnly = parsed.msg.overspeedChimeOnly,
                    mapStyle = HudRenderPolicy.normalizeMapStyle(parsed.msg.mapStyle)
                )
            }
            is ParsedMessage.StepsList -> {
                currentState = currentState.copy(
                    allSteps = parsed.msg.steps,
                    currentStepIndex = parsed.msg.currentIndex
                )
            }
            is ParsedMessage.WifiCreds -> {
                Log.i(TAG, "Received Wi-Fi creds: ssid=${parsed.msg.ssid} enabled=${parsed.msg.enabled}")
                onWifiCreds?.invoke(parsed.msg.ssid, parsed.msg.passphrase, parsed.msg.enabled)
            }
            is ParsedMessage.TileResp ->
                onTileReceived?.invoke(parsed.msg.id, parsed.msg.data)
            is ParsedMessage.TileReq -> { /* we send these, don't expect to receive */ }
            is ParsedMessage.ApkStart -> {
                try {
                    apkOutputStream?.close()
                } catch (_: Exception) {}
                apkFile = File(context.cacheDir, "glasses_update.apk")
                apkOutputStream = FileOutputStream(apkFile)
                Log.i(TAG, "APK receive started, ${parsed.msg.totalChunks} chunks")
            }
            is ParsedMessage.ApkChunk -> {
                try {
                    val bytes = Base64.decode(parsed.msg.data, Base64.DEFAULT)
                    apkOutputStream?.write(bytes)
                } catch (e: Exception) {
                    Log.w(TAG, "APK chunk ${parsed.msg.index} failed: ${e.message}")
                }
            }
            is ParsedMessage.ApkEnd -> {
                try {
                    apkOutputStream?.close()
                } catch (_: Exception) {}
                apkOutputStream = null
                val file = apkFile
                apkFile = null
                if (file != null && file.exists()) {
                    Log.i(TAG, "APK receive complete: ${file.length()} bytes")
                    onApkReceived?.invoke(file)
                } else {
                    Log.w(TAG, "APK file missing after receive")
                }
            }
            is ParsedMessage.VoiceStart, is ParsedMessage.VoiceAction -> {
                /* 안경 → 폰 방향 메시지: 폰이 보낼 일은 없음 */
            }
            is ParsedMessage.Unknown -> {
                Log.w(TAG, "Unknown message: $line")
            }
        }
        onStateUpdate(currentState)
    }

    /** 사용자가 안경을 탭했을 때만 호출 — 사용자 의도로 연 음성 세션인지 기록한다. */
    private fun markUserVoiceTap() {
        userVoiceAtMs = System.currentTimeMillis()
    }

    private fun userVoiceActive(): Boolean {
        val t = userVoiceAtMs
        return t > 0L && System.currentTimeMillis() - t < USER_VOICE_HOLD_MS
    }

    /**
     * 폰에서 경로(Route)·안내(Step)가 도착할 때 자동 음성 질문을 지울지 판단한다.
     * "listening"/"error" 상태이면서 사용자가 방금 탭해 연 세션이 아닐 때만 지운다.
     */
    private fun shouldClearVoicePrompt(): Boolean {
        if (userVoiceActive()) return false
        return currentState.voiceState == "listening" || currentState.voiceState == "error"
    }

    /** 안경을 한 번 탭했을 때 목적지 음성 듣기를 요청한다(자동 요청 없음). */
    fun sendVoiceStart() {
        markUserVoiceTap()
        val w = writer ?: return
        try {
            synchronized(w) {
                w.write(ProtocolCodec.encodeVoiceStart())
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send voice start failed: ${e.message}")
        }
    }

    /** 음성 대화 중 안경 탭/제스처 → 폰 제어 (retry | cycle | start | cancel) */
    fun sendVoiceAction(action: String, mode: String = "") {
        markUserVoiceTap()
        val w = writer ?: return
        try {
            synchronized(w) {
                w.write(ProtocolCodec.encodeVoiceAction(VoiceActionMessage(action, mode)))
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send voice action failed: ${e.message}")
        }
    }

    fun sendTileRequest(z: Int, x: Int, y: Int, id: String) {
        val w = writer ?: return
        try {
            val json = ProtocolCodec.encodeTileReq(TileRequestMessage(id = id, z = z, x = x, y = y))
            synchronized(w) {
                w.write(json)
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send tile req failed: ${e.message}")
        }
    }
}
