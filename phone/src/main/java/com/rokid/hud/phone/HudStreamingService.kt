package com.rokid.hud.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Binder
import android.os.PowerManager
import android.os.Handler
import android.os.IBinder
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import com.rokid.hud.shared.protocol.*
import java.io.ByteArrayOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.UUID
import android.content.pm.ServiceInfo
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rokid.hud.shared.cache.DiskTileCache
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class HudStreamingService : Service() {

    companion object {
        private const val TAG = "HudStreaming"
        private const val SERVICE_NAME = "RokidHudSPP"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val NOTIFICATION_ID = 1
        private const val LOCATION_INTERVAL_MS = 1000L
        private const val MAX_TILE_BYTES = 512 * 1024 // 512KB cap to avoid OOM on bad/corrupt responses
        private const val OVERSPEED_COOLDOWN_MS = 12_000L
        private const val OVERSPEED_TOLERANCE_KMH = 3
        /** 이 정확도(m)보다 나쁘면 실내·음영으로 보고 "GPS 수신불량"으로 표시한다. */
        private const val GPS_POOR_ACCURACY_M = 80f
        /** 마지막 fix 후 이 시간(ms)이 지나도 새 위치가 없으면 수신불량으로 본다. */
        private const val GPS_STALE_MS = 15_000L
        /** 안경 상태줄(GPS 품질 포함)을 다시 보내는 간격 */
        private const val STATE_RESEND_INTERVAL_MS = 5_000L
    }

    inner class LocalBinder : Binder() {
        fun getService(): HudStreamingService = this@HudStreamingService
    }

    private val binder = LocalBinder()
    private var serverSocket: BluetoothServerSocket? = null
    private val clients = CopyOnWriteArrayList<BufferedWriter>()
    private val clientSessions = CopyOnWriteArrayList<ClientSession>()
    private val tileExecutor = Executors.newFixedThreadPool(4)
    private val TILE_URLS = arrayOf(
        "https://basemaps.cartocdn.com/dark_all/%d/%d/%d@2x.png",
        "https://basemaps.cartocdn.com/dark_all/%d/%d/%d.png",
        "https://tile.openstreetmap.org/%d/%d/%d.png"
    )
    private val USER_AGENT = "RokidHudMaps/1.0 (Phone proxy)"

    private data class ClientSession(val socket: BluetoothSocket, val writer: BufferedWriter)
    private var fusedLocationClient: FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    /** Fused 가 fix 를 주지 못할 때 쓰는 Android 기본 LocationManager 대체 수신 */
    private var systemLocationManager: android.location.LocationManager? = null
    private var systemLocationListener: android.location.LocationListener? = null
    /** 마지막으로 반영한 fix 의 시각 (오래된 lastKnownLocation 을 걸러내는 데 쓴다) */
    @Volatile private var lastFixTimeMs = 0L
    @Volatile private var running = false

    @Volatile private var lastLat = 0.0
    @Volatile private var lastLng = 0.0
    private var lastBearing = 0f
    private var lastSpeed = 0f
    private var lastAccuracy = 0f
    /** 마지막 fix 를 받은 벽시계 시각 — 오래된 fix 면 GPS 수신불량으로 표시한다. */
    @Volatile private var lastFixWallMs = 0L

    private var cachedSettings: SettingsMessage? = null
    private var cachedSummary: SummaryMessage? = null
    private var cachedWifiCreds: WifiCredsMessage? = null
    private var lastOverspeedWarnTime = 0L
    private val speedLimitClient = OverpassSpeedLimitClient()
    private var diskTileCache: DiskTileCache? = null
    /** Separate cache for NAVER static-map tiles so OSM/CARTO tiles never mix with them. */
    private var naverTileCache: DiskTileCache? = null

    private var wakeLock: PowerManager.WakeLock? = null

    var navigationManager: NavigationManager? = null
    /** 안경에서 시작하는 음성 목적지 안내 */
    private var voiceNavigator: VoiceNavigator? = null
    var uiCallback: NavigationCallback? = null

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWithTypes()
        if (!running) {
            running = true
            diskTileCache = DiskTileCache(applicationContext)
            acquireWakeLock()
            initNavigation()
            initVoiceNavigator()
            startBluetoothServer()
            startLocationUpdates()
            startStateTicker()
        }
        return START_STICKY
    }

    /**
     * 안드로이드 14+ 에서는 포그라운드 서비스가 마이크를 쓰려면 마이크 타입이 선언돼 있어야 한다.
     * 마이크 권한이 허용된 경우에만 microphone 타입을 포함해 시작하고, 아니면 위치·연결 기기만 사용한다.
     */
    private fun startForegroundWithTypes() {
        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (micGranted) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), types)
        } catch (e: Exception) {
            Log.w(TAG, "startForeground(mic) 실패, 마이크 없이 시작: ${e.message}")
            try {
                ServiceCompat.startForeground(
                    this, NOTIFICATION_ID, buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } catch (e2: Exception) {
                Log.e(TAG, "startForeground 실패: ${e2.message}")
            }
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm == null) {
            Log.e(TAG, "PowerManager null — WakeLock not acquired")
            return
        }
        val tag = "${packageName}:streaming"
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
            setReferenceCounted(false)
            try {
                acquire() // Hold until release() in onDestroy — keeps CPU running when screen off
            } catch (e: Exception) {
                Log.e(TAG, "WakeLock acquire failed: ${e.message}")
            }
        }
        if (wakeLock?.isHeld == true) {
            Log.i(TAG, "WakeLock acquired — maps keep updating when screen is off")
        } else {
            Log.e(TAG, "WakeLock not held after acquire")
        }
    }

    override fun onDestroy() {
        running = false
        stateTickerHandler.removeCallbacksAndMessages(null)
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        wakeLock = null
        voiceNavigator?.release()
        voiceNavigator = null
        navigationManager?.stopNavigation()
        locationCallback?.let { fusedLocationClient?.removeLocationUpdates(it) }
        systemLocationListener?.let { l ->
            try { systemLocationManager?.removeUpdates(l) } catch (_: Exception) {}
        }
        systemLocationListener = null
        systemLocationManager = null
        try { serverSocket?.close() } catch (_: Exception) {}
        for (s in clientSessions) {
            try { s.socket.close() } catch (_: Exception) {}
        }
        clientSessions.clear()
        for (w in clients) { try { w.close() } catch (_: Exception) {} }
        clients.clear()
        tileExecutor.shutdownNow()
        diskTileCache?.shutdown()
        naverTileCache?.shutdown()
        super.onDestroy()
    }

    private fun initNavigation() {
        navigationManager = NavigationManager(this, object : NavigationCallback {
            override fun onRouteCalculated(result: RouteResult) {
                sendRoute(result.waypoints, result.totalDistance, result.totalDuration, result.mode)
                sendStepsList()
                sendSummary(result)
                uiCallback?.onRouteCalculated(result)
            }
            override fun onStepChanged(step: NavigationStep) {
                sendStep(step)
                sendStepsList()
                broadcastStateNow()
                uiCallback?.onStepChanged(step)
            }
            override fun onNavigationError(message: String) {
                uiCallback?.onNavigationError(message)
            }
            override fun onArrived() {
                sendStep(NavigationStep("목적지에 도착했습니다", "arrive", 0.0, 0.0, lastLat, lastLng))
                uiCallback?.onArrived()
            }
            override fun onRerouting() {
                uiCallback?.onRerouting()
            }
            override fun onTransitProgress(info: String, announcement: String?) {
                uiCallback?.onTransitProgress(info, announcement)
            }
            override fun onStepLandmark(step: NavigationStep) {
                sendStep(step)
                uiCallback?.onStepLandmark(step)
            }
            override fun onRouteRefined(result: RouteResult) {
                sendRoute(result.waypoints, result.totalDistance, result.totalDuration, result.mode)
                sendStepsList()
                // 경로 메시지는 mode를 transit으로 되돌리므로, 도보 구간이면 현재 안내 모드 상태를 바로 다시 알려 준다.
                broadcastStateNow()
                uiCallback?.onRouteRefined(result)
            }
        })
    }

    private fun initVoiceNavigator() {
        voiceNavigator = VoiceNavigator(this, object : VoiceNavigator.Listener {
            override fun onPrompt(prompt: VoicePromptMessage) {
                broadcast(ProtocolCodec.encodeVoicePrompt(prompt))
            }

            override fun onStartNavigation(destination: SearchResult, mode: TravelMode) {
                if (lastLat == 0.0 && lastLng == 0.0) {
                    broadcast(ProtocolCodec.encodeVoicePrompt(VoicePromptMessage(
                        state = "error",
                        destination = destination.displayName,
                        mode = mode.key,
                        message = "위치를 확인하는 중입니다. 잠시 후 다시 시도해 주세요"
                    )))
                    return
                }
                Log.i(TAG, "음성 안내 시작: ${destination.displayName} (${mode.key})")
                startNavigation(destination.lat, destination.lng, mode)
            }

            /** 내비 중 안경을 탭해 말한 "경로 취소". */
            override fun isNavigating(): Boolean = navigationManager?.isNavigating == true
            override fun onCancelNavigation() = stopNavigation()
        }, locationProvider = { getLastLocation() })
    }

    /** 안경에서 온 음성 목적지 요청/제어 */
    private fun handleVoiceStart() {
        // 마이크 권한이 새로 허용된 경우 포그라운드 서비스 타입을 microphone 포함으로 갱신
        try { startForegroundWithTypes() } catch (_: Exception) {}
        voiceNavigator?.startOrRetry()
    }

    private fun handleVoiceAction(action: String, mode: String) {
        voiceNavigator?.onGlassesAction(action, mode)
    }

    fun startNavigation(destLat: Double, destLng: Double, mode: TravelMode) {
        // 폰에서 내비를 시작하면 진행 중이던 음성 목적지 대화("목적지를 말씀하세요")를 조용히 정리하고
        // 안경에는 idle을 보내 음성 오버레이를 바로 지운다.
        voiceNavigator?.cancelSilent()
        navigationManager?.startNavigation(destLat, destLng, lastLat, lastLng, mode)
    }

    fun stopNavigation() {
        navigationManager?.stopNavigation()
        sendStep(NavigationStep("", "", 0.0, 0.0, 0.0, 0.0))
        sendRoute(emptyList(), 0.0, 0.0, "driving")
        broadcast(ProtocolCodec.encodeStepsList(StepsListMessage(emptyList(), 0)))
        cachedSummary = null
        broadcast(ProtocolCodec.encodeSummary(SummaryMessage(emptyList(), "driving", 0.0, 0.0)))
        uiCallback?.onNavigationStopped()
    }

    fun getLastLocation(): Pair<Double, Double> = Pair(lastLat, lastLng)

    /** 위치를 아직 한 번도 받지 못했는지(폰 화면 "위치 대기 중" 표시용). */
    val hasLocationFix: Boolean
        get() = lastLat != 0.0 || lastLng != 0.0

    /** GPS 수신 품질 — 안경 상태줄의 "GPS:수신불량" 표시에 쓴다. */
    enum class GpsQuality { NONE, POOR, GOOD }

    /**
     * 지금 GPS 상태. 위치가 아예 없으면 NONE, 정확도가 80m 보다 나쁘거나 15초 넘게 새 fix 가 없으면
     * POOR(실내·음영으로 추정), 그 외에는 GOOD.
     */
    fun gpsQuality(): GpsQuality {
        if (!hasLocationFix) return GpsQuality.NONE
        val stale = lastFixWallMs > 0 && System.currentTimeMillis() - lastFixWallMs > GPS_STALE_MS
        if (stale) return GpsQuality.POOR
        if (lastAccuracy > GPS_POOR_ACCURACY_M) return GpsQuality.POOR
        return GpsQuality.GOOD
    }

    /** 안경 State 메시지에 실어 보내는 GPS 품질 키 (good | poor | none) */
    fun gpsQualityKey(): String = when (gpsQuality()) {
        GpsQuality.NONE -> "none"
        GpsQuality.POOR -> "poor"
        GpsQuality.GOOD -> "good"
    }

    /**
     * 폰 화면 상단에 보여 주는 위치/GPS 상태 한 줄.
     *  - 수신불량(없음) : "📍 GPS 수신불량 (실내/신호 약함 · 폰 GPS 켜짐 확인)"
     *  - 수신불량(약함) : "📍 GPS 수신불량 (실내/신호 약함, 정확도 120m)"
     *  - 양호         : "위치 수신 중 (정확도 12m)"
     */
    fun locationStatusLabel(): String {
        val acc = lastAccuracy.roundToInt()
        return when (gpsQuality()) {
            GpsQuality.NONE -> "\uD83D\uDCCD GPS 수신불량 (실내/신호 약함 · 폰 GPS 켜짐 확인)"
            GpsQuality.POOR -> "\uD83D\uDCCD GPS 수신불량 (실내/신호 약함, 정확도 ${acc}m)"
            GpsQuality.GOOD -> if (lastAccuracy <= 0f) "위치 수신 중" else "위치 수신 중 (정확도 ${acc}m)"
        }
    }

    /** 대중교통 경로의 도보 구간에서 자동 도보 내비(1m·8방향·랜드마크·도보 TTS)로 안내 중인지. */
    val isWalkingGuidance: Boolean
        get() = navigationManager?.isWalkingGuidance == true

    /** 다음 안내 지점까지 남은 거리(m). 도보 안내에서 1m 단위로 표시하는 데 쓴다. */
    fun distanceToNextStep(): Double {
        val nav = navigationManager ?: return -1.0
        if (lastLat == 0.0 && lastLng == 0.0) return -1.0
        return nav.getDistanceToNextStep(lastLat, lastLng)
    }

    /** 현재 안내 중인 스텝(도보 여부·안내 문장 확인용). */
    fun currentStep(): NavigationStep? = navigationManager?.currentStep

    fun sendSettings(
        ttsEnabled: Boolean, useImperial: Boolean = false,
        useMiniMap: Boolean = false, miniMapStyle: String = "strip",
        streamNotifications: Boolean = true, showUpcomingSteps: Boolean = false,
        showTurnAlert: Boolean = false, tileCacheSizeMb: Int = 100,
        showSpeed: Boolean = true, showSpeedLimit: Boolean = true,
        travelMode: String = "driving", overspeedAlert: Boolean = true
    ) {
        val msg = SettingsMessage(
            ttsEnabled, useImperial, useMiniMap, miniMapStyle, streamNotifications,
            showUpcomingSteps, showTurnAlert, tileCacheSizeMb, showSpeed, showSpeedLimit,
            travelMode, overspeedAlert
        )
        cachedSettings = msg
        broadcast(ProtocolCodec.encodeSettings(msg))
    }

    fun sendWifiCreds(ssid: String, passphrase: String, enabled: Boolean) {
        val msg = WifiCredsMessage(ssid, passphrase, enabled)
        cachedWifiCreds = msg
        broadcast(ProtocolCodec.encodeWifiCreds(msg))
    }

    private val apkHandler = Handler(android.os.Looper.getMainLooper())

    /** Send an APK file to connected glasses in chunks over Bluetooth. Callbacks run on main thread. */
    fun sendApkToGlasses(
        uri: Uri,
        onProgress: ((sentChunks: Int, totalChunks: Int) -> Unit)? = null,
        onDone: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        if (clients.isEmpty()) {
            apkHandler.post { onError?.invoke("No glasses connected") ?: Unit }
            return
        }
        Thread {
            try {
                val pfd = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("Cannot open APK file")
                val totalSize = pfd.statSize
                pfd.close()
                if (totalSize <= 0) throw IllegalStateException("Invalid APK size")
                val CHUNK_RAW = 3072
                val totalChunks = ((totalSize + CHUNK_RAW - 1) / CHUNK_RAW).toInt()
                broadcast(ProtocolCodec.encodeApkStart(ApkStartMessage(totalSize, totalChunks)))
                apkHandler.post { onProgress?.invoke(0, totalChunks) }
                contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(CHUNK_RAW)
                    var sent = 0
                    var index = 0
                    while (running && index < totalChunks) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val chunk = if (read < buffer.size) buffer.copyOf(read) else buffer
                        val b64 = Base64.getEncoder().encodeToString(chunk)
                        broadcast(ProtocolCodec.encodeApkChunk(ApkChunkMessage(index, b64)))
                        sent++
                        index++
                        if (sent % 20 == 0 || index == totalChunks) {
                            val s = sent
                            val t = totalChunks
                            apkHandler.post { onProgress?.invoke(s, t) }
                        }
                    }
                    broadcast(ProtocolCodec.encodeApkEnd())
                    apkHandler.post {
                        onProgress?.invoke(totalChunks, totalChunks)
                        onDone?.invoke()
                    }
                } ?: throw IllegalStateException("Cannot read APK")
            } catch (e: Exception) {
                Log.w(TAG, "sendApkToGlasses failed", e)
                apkHandler.post { onError?.invoke(e.message ?: "Unknown error") ?: Unit }
            }
        }.start()
    }

    fun clearTileCache() { diskTileCache?.clear() }
    fun tileCacheSizeBytes(): Long = diskTileCache?.sizeBytes() ?: 0L
    fun updateTileCacheSize(mb: Int) { diskTileCache?.updateMaxSize(mb) }

    fun sendNotification(title: String?, text: String?, packageName: String?) {
        broadcast(ProtocolCodec.encodeNotification(
            NotificationMessage(title, text, packageName, System.currentTimeMillis())
        ))
    }

    fun sendStep(step: NavigationStep) {
        broadcast(ProtocolCodec.encodeStep(StepMessage(
            instruction = step.instruction,
            maneuver = step.maneuver,
            distance = step.distance,
            transitType = step.transitType,
            transitLine = step.transitLine,
            boardStop = step.boardStop,
            alightStop = step.alightStop,
            stopCount = step.stopCount,
            departTime = step.departTime,
            arriveTime = step.arriveTime,
            realtime = step.realtime,
            landmark = step.landmark,
            lanes = step.lanes
        )))
    }

    fun sendStepsList() {
        val nav = navigationManager ?: return
        if (nav.steps.isEmpty()) return
        val stepInfos = nav.steps.map {
            StepInfo(
                it.instruction, it.maneuver, it.distance,
                transitType = it.transitType, transitLine = it.transitLine,
                boardStop = it.boardStop, alightStop = it.alightStop,
                stopCount = it.stopCount, departTime = it.departTime, arriveTime = it.arriveTime,
                realtime = it.realtime, landmark = it.landmark, lanes = it.lanes
            )
        }
        broadcast(ProtocolCodec.encodeStepsList(StepsListMessage(stepInfos, nav.currentStepIndex)))
    }

    fun sendRoute(waypoints: List<Waypoint>, totalDistance: Double, totalDuration: Double, mode: String = "driving") {
        broadcast(ProtocolCodec.encodeRoute(RouteMessage(waypoints, totalDistance, totalDuration, mode)))
    }

    fun sendSummary(result: RouteResult) {
        val msg = SummaryMessage(
            points = result.summaryPoints,
            mode = result.mode,
            totalDistance = result.totalDistance,
            totalDuration = result.totalDuration,
            // 대중교통 경로는 여정 사슬 한 줄(도보 → 버스 → 도보 → 버스 …)을 안경 요약 화면에 함께 보낸다.
            chain = navigationManager?.transitChain.orEmpty()
        )
        cachedSummary = msg
        broadcast(ProtocolCodec.encodeSummary(msg))
    }

    private fun resendCachedState(writer: BufferedWriter) {
        try {
            cachedSettings?.let {
                writer.write(ProtocolCodec.encodeSettings(it)); writer.newLine(); writer.flush()
                Log.i(TAG, "Re-sent settings to new client")
            }
            cachedWifiCreds?.let {
                writer.write(ProtocolCodec.encodeWifiCreds(it)); writer.newLine(); writer.flush()
                Log.i(TAG, "Re-sent wifi creds to new client")
            }
            cachedSummary?.let {
                writer.write(ProtocolCodec.encodeSummary(it)); writer.newLine(); writer.flush()
                Log.i(TAG, "Re-sent summary to new client")
            }
            // 새로 연결된 안경에 최신 위치 상태를 즉시 보내 `GPS 대기 중...`에서 바로 벗어나게 한다.
            currentStateMessage()?.let {
                writer.write(ProtocolCodec.encodeState(it)); writer.newLine(); writer.flush()
                Log.i(TAG, "Re-sent latest location state to new client")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to re-send cached state: ${e.message}")
        }
    }

    private fun broadcast(json: String) {
        val dead = mutableListOf<BufferedWriter>()
        for (writer in clients) {
            try {
                writer.write(json)
                writer.newLine()
                writer.flush()
            } catch (e: Exception) {
                Log.w(TAG, "Client write failed", e)
                dead.add(writer)
            }
        }
        clients.removeAll(dead.toSet())
    }

    /** 현재 위치·안내 모드를 지금 바로 한 번 보낸다(스텝 변경·경로 갱신 직후 안경 표시를 동기화). */
    private fun broadcastStateNow() {
        val msg = currentStateMessage() ?: return
        broadcast(ProtocolCodec.encodeState(msg))
    }

    /**
     * GPS 가 잠시 끊겨도(실내) 안경 상태줄이 "GPS:수신불량"으로 바뀌도록 5초마다 현재 상태를 다시 보낸다.
     * 마지막으로 알려진 좌표는 그대로 유지된다.
     */
    private val stateTickerHandler = Handler(android.os.Looper.getMainLooper())
    private val stateTicker = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                currentStateMessage()?.let { broadcast(ProtocolCodec.encodeState(it)) }
            } catch (e: Exception) {
                Log.d(TAG, "상태 재전송 실패: ${e.message}")
            }
            stateTickerHandler.postDelayed(this, STATE_RESEND_INTERVAL_MS)
        }
    }

    private fun startStateTicker() {
        stateTickerHandler.removeCallbacks(stateTicker)
        stateTickerHandler.postDelayed(stateTicker, STATE_RESEND_INTERVAL_MS)
    }

    private fun sendToClient(writer: BufferedWriter, json: String) {
        try {
            writer.write(json)
            writer.newLine()
            writer.flush()
        } catch (e: Exception) {
            Log.w(TAG, "Send to client failed: ${e.message}")
        }
    }

    private fun handleTileRequest(z: Int, x: Int, y: Int, id: String, writer: BufferedWriter) {
        tileExecutor.execute {
            try {
                if (!running) return@execute
                var data: String? = null

                // 0) NAVER 지도(Static Map) 타일 — 키가 입력돼 있을 때만. 실패하면 아래 무료 타일로 대체.
                if (data == null) {
                    data = tryNaverTile(z, x, y)
                }

                // 1) Check disk cache first (OpenStreetMap/CARTO)
                val cached = if (data == null) diskTileCache?.get(z, x, y) else null
                if (cached != null) {
                    data = Base64.getEncoder().encodeToString(cached)
                } else if (data == null) {
                    for (template in TILE_URLS) {
                        try {
                            val url = URL(String.format(template, z, x, y))
                            val conn = url.openConnection() as HttpURLConnection
                            conn.setRequestProperty("User-Agent", USER_AGENT)
                            conn.connectTimeout = 8000
                            conn.readTimeout = 8000
                            if (conn.responseCode == 200) {
                                val bytes = readBounded(conn.inputStream, MAX_TILE_BYTES)
                                conn.disconnect()
                                if (bytes.isNotEmpty()) {
                                    data = Base64.getEncoder().encodeToString(bytes)
                                    diskTileCache?.put(z, x, y, bytes)
                                }
                                break
                            }
                            conn.disconnect()
                        } catch (e: Exception) {
                            Log.w(TAG, "Tile fetch $id failed: ${e.message}")
                        }
                    }
                }

                if (!running) return@execute
                if (!clients.contains(writer)) return@execute
                val resp = ProtocolCodec.encodeTileResp(TileResponseMessage(id = id, data = data))
                sendToClient(writer, resp)
            } catch (t: Throwable) {
                Log.e(TAG, "Tile handle $id error", t)
            }
        }
    }

    /**
     * NAVER Maps Static Map API로 타일 1장을 받아온다.
     * 키가 없거나 호출·한도 오류면 null → 호출한 쪽에서 CartoDB/OSM 타일로 대체한다.
     * 네이버 지도 로고·출처 표시가 포함된 원본 이미지를 자르거나 변형하지 않고 그대로 전달한다.
     */
    private fun tryNaverTile(z: Int, x: Int, y: Int): String? {
        val keys = try { RouteApiSettings.load(applicationContext) } catch (_: Exception) { return null }
        if (!keys.hasNaver) return null
        return try {
            val cache = naverTileCache ?: DiskTileCache(
                applicationContext, 100L * 1024 * 1024, "map_tiles_naver"
            ).also { naverTileCache = it }
            val cached = cache.get(z, x, y)
            if (cached != null && cached.isNotEmpty()) {
                return Base64.getEncoder().encodeToString(cached)
            }
            val bytes = NaverStaticMapClient.fetchTile(z, x, y, keys.naverClientId, keys.naverClientSecret)
            if (bytes == null || bytes.isEmpty()) {
                Log.w(TAG, "Naver tile $z/$x/$y 없음 — 무료 타일로 대체")
                return null
            }
            cache.put(z, x, y, bytes)
            Base64.getEncoder().encodeToString(bytes)
        } catch (e: Exception) {
            Log.w(TAG, "Naver tile $z/$x/$y 실패: ${e.message}")
            null
        }
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(maxBytes)
        val buf = ByteArray(8192.coerceAtMost(maxBytes))
        var total = 0
        var n: Int
        while (total < maxBytes) {
            n = stream.read(buf, 0, (buf.size).coerceAtMost(maxBytes - total))
            if (n == -1) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun runClientReader(session: ClientSession) {
        Thread {
            try {
                val reader = BufferedReader(InputStreamReader(session.socket.inputStream, Charsets.UTF_8))
                while (running) {
                    val line = reader.readLine() ?: break
                    if (line.length > 1024) continue
                    try {
                        val parsed = ProtocolCodec.decode(line)
                        when (parsed) {
                            is ParsedMessage.TileReq -> handleTileRequest(
                                parsed.msg.z, parsed.msg.x, parsed.msg.y, parsed.msg.id, session.writer
                            )
                            is ParsedMessage.VoiceStart -> handleVoiceStart()
                            is ParsedMessage.VoiceAction -> handleVoiceAction(parsed.msg.action, parsed.msg.mode)
                            else -> { /* ignore other inbound */ }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Client message parse failed: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                if (running) Log.w(TAG, "Client reader ended: ${e.message}")
            } catch (t: Throwable) {
                Log.e(TAG, "Client reader error", t)
            } finally {
                try { session.socket.close() } catch (_: Exception) {}
                clientSessions.remove(session)
                clients.remove(session.writer)
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun startBluetoothServer() {
        val btManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = btManager.adapter
        if (adapter == null) {
            Log.e(TAG, "Bluetooth not available")
            return
        }

        fun acceptLoop(socket: BluetoothServerSocket, label: String) {
            Thread {
                Log.i(TAG, "$label SPP server listening on UUID $SPP_UUID")
                while (running) {
                    try {
                        val client: BluetoothSocket = socket.accept()
                        val addr = try { client.remoteDevice.address } catch (_: Exception) { "unknown" }
                        Log.i(TAG, "$label client connected: $addr")
                        val writer = BufferedWriter(OutputStreamWriter(client.outputStream, Charsets.UTF_8))
                        val session = ClientSession(client, writer)
                        clientSessions.add(session)
                        clients.add(writer)
                        resendCachedState(writer)
                        runClientReader(session)
                    } catch (e: Exception) {
                        if (running) Log.w(TAG, "$label accept failed: ${e.message}")
                    }
                }
            }.start()
        }

        try {
            serverSocket = adapter.listenUsingInsecureRfcommWithServiceRecord(SERVICE_NAME, SPP_UUID)
            acceptLoop(serverSocket!!, "Insecure")
        } catch (e: Exception) {
            Log.e(TAG, "Insecure server failed: ${e.message}")
        }

        try {
            val secureSocket = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME + "_S", SPP_UUID)
            acceptLoop(secureSocket, "Secure")
        } catch (e: Exception) {
            Log.w(TAG, "Secure server failed (insecure already running): ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: result.locations.lastOrNull() ?: return
                onLocationUpdate(loc)
            }
        }

        val fine = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return

        // 1) 시작 즉시 마지막으로 알려진 위치를 반영 — 실내에서도 안경이 바로 위치를 표시한다.
        try {
            fusedLocationClient!!.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        Log.i(TAG, "lastLocation 사용: ${loc.latitude}, ${loc.longitude} (${loc.accuracy}m)")
                        onLocationUpdate(loc)
                    }
                }
                .addOnFailureListener { e -> Log.w(TAG, "lastLocation 실패: ${e.message}") }
        } catch (e: Exception) {
            Log.w(TAG, "lastLocation 조회 실패: ${e.message}")
        }

        // 2) 정밀(GPS) + 균형(Wi-Fi·기지국 실내 위치) 요청을 함께 등록한다.
        //    높은 정확도만 요청하면 실내에서 GPS fix 가 없을 때 위치가 0 으로 남는다.
        val highAccuracy = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_INTERVAL_MS)
            .setMinUpdateIntervalMillis(LOCATION_INTERVAL_MS / 2)
            .setGranularity(Granularity.GRANULARITY_PERMISSION_LEVEL)
            .build()
        val balanced = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, LOCATION_INTERVAL_MS * 2)
            .setMinUpdateIntervalMillis(LOCATION_INTERVAL_MS)
            .setMaxUpdateDelayMillis(LOCATION_INTERVAL_MS * 4)
            .setGranularity(Granularity.GRANULARITY_PERMISSION_LEVEL)
            .build()

        try {
            fusedLocationClient!!.requestLocationUpdates(
                balanced, locationCallback!!, android.os.Looper.getMainLooper()
            )
            fusedLocationClient!!.requestLocationUpdates(
                highAccuracy, locationCallback!!, android.os.Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "위치 권한 없음: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "위치 업데이트 요청 실패: ${e.message}")
        }

        // 3) Fused 가 아직 fix 를 주지 못할 때(특히 실내·전원 절약 모드)를 대비해
        //    Android 기본 LocationManager 의 마지막 위치와 NETWORK/GPS 업데이트를 함께 받는다.
        startSystemLocationFallback(fine, coarse)
    }

    /**
     * FusedLocationProvider 의 즉시 대체 경로 — `LocationManager` 의 마지막 위치(GPS/NETWORK/PASSIVE)로
     * 바로 채우고, NETWORK_PROVIDER(실내 Wi‑Fi·기지국 기반) 업데이트도 함께 등록한다.
     * 위치가 이미 있으면 더 새·더 정확한 fix 만 반영해 Fused 결과를 덮어쓰지 않는다.
     */
    @SuppressLint("MissingPermission")
    private fun startSystemLocationFallback(fine: Boolean, coarse: Boolean) {
        if (!fine && !coarse) return
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return
            systemLocationManager = lm

            if (!hasLocationFix) {
                for (provider in listOf(
                    android.location.LocationManager.GPS_PROVIDER,
                    android.location.LocationManager.NETWORK_PROVIDER,
                    android.location.LocationManager.PASSIVE_PROVIDER
                )) {
                    val loc = try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null } ?: continue
                    if (hasLocationFix) break
                    Log.i(TAG, "LocationManager($provider) 마지막 위치 사용: ${loc.latitude}, ${loc.longitude} (${loc.accuracy}m)")
                    onLocationUpdate(loc)
                }
            }

            val listener = object : android.location.LocationListener {
                override fun onLocationChanged(loc: Location) {
                    // Fused 가 더 최신·정확한 위치를 이미 주고 있으면 건너뛴다.
                    if (loc.time > 0 && lastFixTimeMs > 0 && loc.time < lastFixTimeMs - 2000) return
                    if (hasLocationFix && loc.accuracy > lastAccuracy + 25f) return
                    Log.i(TAG, "LocationManager 위치 사용: ${loc.latitude}, ${loc.longitude} (${loc.accuracy}m)")
                    onLocationUpdate(loc)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            systemLocationListener = listener
            if (fine) {
                try {
                    lm.requestLocationUpdates(
                        android.location.LocationManager.GPS_PROVIDER,
                        LOCATION_INTERVAL_MS, 0f, listener, android.os.Looper.getMainLooper()
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "GPS_PROVIDER 위치 요청 실패: ${e.message}")
                }
            }
            try {
                lm.requestLocationUpdates(
                    android.location.LocationManager.NETWORK_PROVIDER,
                    LOCATION_INTERVAL_MS * 2, 0f, listener, android.os.Looper.getMainLooper()
                )
            } catch (e: Exception) {
                Log.w(TAG, "NETWORK_PROVIDER 위치 요청 실패: ${e.message}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "LocationManager 대체 위치 수신 실패: ${e.message}")
        }
    }

    /** 현재 stored 위치·속도·제한속도로 안경 State 메시지를 만든다. 위치를 아직 모르면 null. */    private fun currentStateMessage(): StateMessage? {
        if (lastLat == 0.0 && lastLng == 0.0) return null
        val distToNext = navigationManager?.getDistanceToNextStep(lastLat, lastLng) ?: -1.0
        val speedLimit = speedLimitClient.getCachedSpeedLimit(lastLat, lastLng)
        val speedKmh = lastSpeed.coerceAtLeast(0f) * 3.6f
        val overSpeed = speedLimit > 0 && speedKmh > speedLimit + OVERSPEED_TOLERANCE_KMH
        return StateMessage(
            lastLat, lastLng, lastBearing, lastSpeed, lastAccuracy,
            speedLimitKmh = speedLimit, distToNextStep = distToNext, overSpeed = overSpeed,
            transitStopInfo = navigationManager?.transitStopInfo ?: "",
            travelMode = navigationManager?.activeModeKey ?: "",
            gpsQuality = gpsQualityKey()
        )
    }

    private fun onLocationUpdate(loc: Location) {
        lastLat = loc.latitude
        lastLng = loc.longitude
        lastBearing = loc.bearing
        lastSpeed = loc.speed
        lastAccuracy = loc.accuracy
        if (loc.time > 0) lastFixTimeMs = loc.time
        val distToNext = navigationManager?.getDistanceToNextStep(loc.latitude, loc.longitude) ?: -1.0
        val speedLimit = speedLimitClient.getCachedSpeedLimit(loc.latitude, loc.longitude)
        val speedKmh = loc.speed.coerceAtLeast(0f) * 3.6f
        val overSpeed = speedLimit > 0 && speedKmh > speedLimit + OVERSPEED_TOLERANCE_KMH
        lastFixWallMs = System.currentTimeMillis()
        if (overSpeed) {
            val now = System.currentTimeMillis()
            if (now - lastOverspeedWarnTime >= OVERSPEED_COOLDOWN_MS) {
                lastOverspeedWarnTime = now
                uiCallback?.onOverspeed(speedKmh.roundToInt(), speedLimit)
            }
        }
        // 대중교통 정류장 추적을 먼저 갱신해 같은 주기의 상태 메시지에 최신 정보를 담는다.
        navigationManager?.onLocationUpdate(loc.latitude, loc.longitude, loc.accuracy, loc.speed)
        broadcast(ProtocolCodec.encodeState(
            StateMessage(loc.latitude, loc.longitude, loc.bearing, loc.speed, loc.accuracy,
                speedLimitKmh = speedLimit, distToNextStep = distToNext, overSpeed = overSpeed,
                transitStopInfo = navigationManager?.transitStopInfo ?: "",
                travelMode = navigationManager?.activeModeKey ?: "",
                gpsQuality = gpsQualityKey())
        ))
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, HudApplication.CHANNEL_ID)
            .setContentTitle("Rokid HUD Active")
            .setContentText("Streaming to glasses")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi).setOngoing(true).build()
    }
}
