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
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Binder
import android.os.Looper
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
import java.io.File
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
        /** v2.17: 폰 앱 '연결 끊기' 명령 액션 */
        const val ACTION_DISCONNECT = "com.rokid.hud.phone.action.DISCONNECT"
        private const val LOCATION_INTERVAL_MS = 1000L
        private const val MAX_TILE_BYTES = 512 * 1024 // 512KB cap to avoid OOM on bad/corrupt responses
        private const val OVERSPEED_COOLDOWN_MS = 12_000L
        private const val OVERSPEED_TOLERANCE_KMH = 3
        /** 과속 시 상세 음성 안내 없이 '띠링띠링' 경고음만 울리는 설정(v2.14). MainActivity 의 PREFS_HUD/PREF_OVERSPEED_CHIME_ONLY 와 같은 이름. */
        private const val PREFS_HUD = "rokid_hud_prefs"
        private const val PREF_OVERSPEED_CHIME_ONLY = "overspeed_chime_only"
        // ── v2.21: 업데이트·안경 자동 펌업 (MainActivity 와 같은 이름) ──
        const val PREF_AUTO_GLASSES_UPDATE = "glasses_auto_update"
        const val PREF_GLASSES_VERSION_CODE = "glasses_version_code"
        const val PREF_GLASSES_VERSION_NAME = "glasses_version_name"
        const val PREF_LAST_PUSHED_GLASSES = "last_pushed_glasses_version"
        /** 안경 연결 뒤 version_info 가 도착할 시간을 주는 지연(ms) */
        private const val AUTO_PUSH_GRACE_MS = 3_000L
        /** 자동 펌업 판단은 1분에 한 번만 */
        private const val AUTO_PUSH_COOLDOWN_MS = 60_000L
        /** 이 정확도(m)보다 나쁘면 실내·음영으로 보고 "GPS 수신불량"으로 표시한다. (창가 실내 Wi-Fi 위치 ~100m 오탐 방지) */
        private const val GPS_POOR_ACCURACY_M = 200f
        /** 마지막 fix 후 이 시간(ms)이 지나도 새 위치가 없으면 수신불량으로 본다. (정지 시 Fused 갱신이 뜸해져도 오탐하지 않도록 1분) */
        private const val GPS_STALE_MS = 60_000L
        /** 안경 상태줄(GPS 품질 포함)을 다시 보내는 간격 */
        private const val STATE_RESEND_INTERVAL_MS = 5_000L
        /** 대중교통 승차 중 GPS 음영 구간 — 시간 기반 진행 추정 갱신 간격 */
        private const val TRANSIT_TIME_TICK_MS = 1_000L
        // ── 전방 과속 단속 카메라 ──
        /** 이 거리(m) 안의 전방 카메라를 알린다. */
        private const val CAMERA_ALERT_RANGE_M = 500.0
        /** 차량 진행 방위 대미 이 각도(도) 안이면 "전방"으로 본다. */
        private const val CAMERA_AHEAD_HALF_ANGLE_DEG = 60.0
        /** 전방 판정 좌우 여유(m) — 가까운 카메라의 옆 도로·반대 차선 오탐을 줄인다(v2.15). */
        private const val CAMERA_LATERAL_BASE_M = 18.0
        /** 거리에 비례하는 좌우 허용 폭(전방거리 × 이 값) */
        private const val CAMERA_LATERAL_SLOPE = 0.28
        /** 이 거리 안에서 접근하다 거리가 다시 멀어지면 지나간 카메라로 본다. */
        private const val CAMERA_PASSED_DIST_M = 60.0
        /** 과속 카메라 '띠링띠링' 알림음 간격(ms) */
        private const val CAMERA_CHIME_INTERVAL_MS = 2_000L
        /** 과속 판정 여유(km/h) — 제한속도 + 이 값 초과 시 과속 */
        private const val OVERSPEED_TOLERANCE_KMH_F = 3f
        // ── TMAP Road API 제한속도 캐시(메모리만, 약관상 디스크 저장 안 함) ──
        private const val ROAD_LIMIT_TTL_MS = 30L * 60 * 1000
        private const val ROAD_LIMIT_MOVE_M = 200.0
        private const val ROAD_LIMIT_MIN_INTERVAL_MS = 15_000L

        // ── v2.16 주요 지점(관공서·역·주요 교차로·유명 지점) 안경 지도 라벨 ──
        /** 틱 주기 — 30초마다 이동·캐시 상태를 보고 필요할 때만 조회한다. */
        private const val LANDMARK_TICK_MS = 30_000L
        /** 위치가 그대로여도 이 간격(60초)마다 새로 조회한다. */
        private const val LANDMARK_RESCAN_INTERVAL_MS = 60_000L
        /** 이 거리(m) 이상 이동하면 즉시 다시 조회한다. */
        private const val LANDMARK_MOVE_M = 300.0
        /** 격자 캐시 TTL — 같은 격자(약 500m)는 30분간 재사용한다. */
        private const val LANDMARK_CACHE_TTL_MS = 30L * 60 * 1000
    }

    inner class LocalBinder : Binder() {
        fun getService(): HudStreamingService = this@HudStreamingService
    }

    private val binder = LocalBinder()
    private var serverSocket: BluetoothServerSocket? = null
    /** v2.17: 보안 RFCOMM 서버도 함께 추적한다 — 연결을 끊을 때 같이 닫아야 안경이 재접속하지 않는다. */
    private var secureServerSocket: BluetoothServerSocket? = null
    private val clients = CopyOnWriteArrayList<BufferedWriter>()

    /** 안경 SPP 클라이언트 수 — 폰 화면 진단 표시에 쓴다. */
    val connectedClientCount: Int get() = clients.size

    /** 마지막으로 State 메시지가 1대 이상의 안경에 실제로 전달된 시각(ms). 0 = 아직 없음. */
    @Volatile var lastStateBroadcastMs: Long = 0L
        private set
    private val clientSessions = CopyOnWriteArrayList<ClientSession>()
    private val tileExecutor = Executors.newFixedThreadPool(4)
    /**
     * 무료·키 없이 동작하는 타일 우선.
     * v2.11 윤곽선 모드에서는 대비가 큰 밝은 타일(OSM)이 윤곽선이 가장 깔끔하다.
     * (2026-12-16 확인: CartoDB basemaps 는 키 없이 요청하면 HTTP 200 으로
     *  "API KEY REQUIRED" 안내 이미지를 돌려주므로 뒤로 내렸다.)
     */
    private val TILE_URLS = arrayOf(
        "https://tile.openstreetmap.org/%d/%d/%d.png",
        "https://basemaps.cartocdn.com/dark_all/%d/%d/%d@2x.png",
        "https://basemaps.cartocdn.com/dark_all/%d/%d/%d.png"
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

    // ── v2.16: 안경 지도 주요 지점 (관공서·역·주요 교차로·유명 지점) ──
    /** 마지막으로 보낸 주요 지점 — 새로 연결된 안경에도 바로 보낸다. */
    @Volatile private var cachedLandmarks: LandmarksMessage? = null
    private val landmarkExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var landmarkQuerying = false
    @Volatile private var lastLandmarkAtMs = 0L
    @Volatile private var lastLandmarkLat = 0.0
    @Volatile private var lastLandmarkLng = 0.0
    /** 격자 키(약 500m) → (조회 시각, 주요 지점 목록). 30분 TTL. */
    private val landmarkCells = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<LandmarkItem>>>()
    private var lastOverspeedWarnTime = 0L
    private val speedLimitClient = OverpassSpeedLimitClient()
    /** 경찰청 공식 「전국무인교통단속카메라표준데이터」 내장 DB(v2.15) — 지하·터널·오프라인 즉시 조회 */
    private val cameraDb: KoreaSpeedCameraDb by lazy { KoreaSpeedCameraDb.getInstance(applicationContext) }
    private val cameraApiExecutor = Executors.newSingleThreadExecutor()
    private var diskTileCache: DiskTileCache? = null
    /** Separate cache for NAVER static-map tiles so OSM/CARTO tiles never mix with them. */
    private var naverTileCache: DiskTileCache? = null

    private var wakeLock: PowerManager.WakeLock? = null

    // ── 제한속도: TMAP Road API(가까운 도로 찾기) 우선, 없으면 OSM Overpass ──
    @Volatile private var tmapLimitKmh: Int = -1
    @Volatile private var tmapLimitAtMs: Long = 0L
    @Volatile private var tmapLimitLat: Double = 0.0
    @Volatile private var tmapLimitLng: Double = 0.0
    @Volatile private var tmapLimitQuerying: Boolean = false
    @Volatile private var lastTmapLimitQueryMs: Long = 0L
    /** TMAP '가까운 도로 찾기'가 알려 준 현재 도로명 해시 — 교차 도로 카메라 오탐 필터에 쓴다(v2.15) */
    @Volatile private var tmapRoadHash: Int = 0
    private val tmapSpeedExecutor = Executors.newSingleThreadExecutor()

    // ── 구간단속(경찰청 DB 단속구간위치구분·과속단속구간길이) 상태(v2.15) ──
    @Volatile private var sectionRemainingM: Int = -1
    private var sectionLimitKmh: Int = -1
    private var sectionLenM: Int = 0
    private var sectionStartLat: Double = 0.0
    private var sectionStartLng: Double = 0.0
    private var sectionStartMs: Long = 0L

    // ── 전방 과속 단속 카메라 ──
    @Volatile private var cameraDistM: Int = -1
    @Volatile private var cameraLimitKmh: Int = -1
    private var nearestCameraKey: String = ""
    private var lastHeadingDeg: Float? = null
    private var prevFixLat: Double = 0.0
    private var prevFixLng: Double = 0.0
    private val cameraSpoken = HashSet<String>()
    private val cameraLastDist = HashMap<String, Double>()
    private val cameraPassedAt = HashMap<String, Long>()
    private var lastCameraChimeMs: Long = 0L
    private var toneGenerator: ToneGenerator? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    var navigationManager: NavigationManager? = null
    /** 안경에서 시작하는 음성 목적지 안내 */
    private var voiceNavigator: VoiceNavigator? = null
    var uiCallback: NavigationCallback? = null

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // v2.17: 폰 앱 '연결 끊기' — 전경 서비스 알림을 새로 올리지 않고 바로 정리한다.
        if (intent?.action == ACTION_DISCONNECT) {
            Log.i(TAG, "ACTION_DISCONNECT 수신 — 안경 연결 종료")
            disconnectAndStop()
            return START_NOT_STICKY
        }
        startForegroundWithTypes()
        if (!running) {
            running = true
            // v2.11: 이전 버전이 저장한 원본 타일(키 없는 CartoDB 안내 이미지 등)을 재사용하지 않도록 캐시 폴더 분리
            // v2.17: '연결 끊기' 뒤 같은 인스턴스를 다시 쓰므로 캐시 객체는 한 번만 만든다(스레드 누수 방지).
            if (diskTileCache == null) {
                diskTileCache = DiskTileCache(
                    applicationContext, 100L * 1024 * 1024, "map_tiles_outline"
                )
            }
            acquireWakeLock()
            initNavigation()
            initVoiceNavigator()
            // v2.15: 공공데이터 오픈API 키가 있고 활용신청이 되어 있으면 최신 단속카메라를 보완 병합한다.
            // 실패하면 조용히 내장 경찰청 공식 DB 를 계속 쓴다.
            cameraApiExecutor.execute {
                try { KoreaTrafficCameraApiClient.syncIfNeeded(applicationContext, cameraDb) } catch (_: Exception) {}
            }
            startBluetoothServer()
            startLocationUpdates()
            startStateTicker()
            startLandmarkTicker()
            startTransitTicker()
        } else if (lastLat == 0.0 && lastLng == 0.0) {
            // 이미 실행 중인데 아직 좌표가 한 번도 없으면, 서비스 시작 뒤에 위치 권한을 허용했을 수 있다.
            // (v2.11 진단) 그 경우 위치 수신을 다시 등록해 'GPS 대기 중'에 머물지 않게 한다.
            Log.i(TAG, "좌표 없음 — 위치 수신 재등록")
            restartLocationUpdates()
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
        landmarkTickHandler.removeCallbacksAndMessages(null)
        transitTickHandler.removeCallbacksAndMessages(null)
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        wakeLock = null
        voiceNavigator?.release()
        voiceNavigator = null
        navigationManager?.stopNavigation()
        stateTickerHandler.removeCallbacksAndMessages(null)
        transitTickHandler.removeCallbacksAndMessages(null)
        mainHandler.removeCallbacksAndMessages(null)
        try { toneGenerator?.release() } catch (_: Exception) {}
        toneGenerator = null
        tmapSpeedExecutor.shutdownNow()
        cameraApiExecutor.shutdownNow()
        landmarkExecutor.shutdownNow()
        locationCallback?.let { fusedLocationClient?.removeLocationUpdates(it) }
        systemLocationListener?.let { l ->
            try { systemLocationManager?.removeUpdates(l) } catch (_: Exception) {}
        }
        systemLocationListener = null
        systemLocationManager = null
        try { serverSocket?.close() } catch (_: Exception) {}
        try { secureServerSocket?.close() } catch (_: Exception) {}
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

    /**
     * v2.17: 폰 앱에서 '연결 끊기'를 눌렀을 때.
     *
     * 알림 리스너(`HudNotificationListenerService`)가 이 서비스에 바인딩하고 있어 `stopSelf()` 만으로는
     * `onDestroy` 가 불리지 않을 수 있다. 그래서 `onDestroy` 와 같은 정리(소켓·안경 세션·위치 수신·
     * 틱·전경 알림·WakeLock)를 여기서 직접 하고, 스레드풀·타일 캐시는 다시 '스트리밍 시작'할 수 있도록 남겨 둔다.
     * `running=false` 로 두면 다음 `onStartCommand` 가 처음부터 다시 초기화한다.
     */
    fun disconnectAndStop() {
        running = false
        stateTickerHandler.removeCallbacksAndMessages(null)
        landmarkTickHandler.removeCallbacksAndMessages(null)
        transitTickHandler.removeCallbacksAndMessages(null)
        mainHandler.removeCallbacksAndMessages(null)
        try { navigationManager?.stopNavigation() } catch (_: Exception) {}
        navigationManager = null
        try { voiceNavigator?.release() } catch (_: Exception) {}
        voiceNavigator = null
        try { toneGenerator?.release() } catch (_: Exception) {}
        toneGenerator = null
        try { locationCallback?.let { fusedLocationClient?.removeLocationUpdates(it) } } catch (_: Exception) {}
        locationCallback = null
        fusedLocationClient = null
        systemLocationListener?.let { l ->
            try { systemLocationManager?.removeUpdates(l) } catch (_: Exception) {}
        }
        systemLocationListener = null
        systemLocationManager = null
        closeBluetoothSockets()
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        stopSelf()
        Log.i(TAG, "연결 끊기 완료 — running=false, SPP 서버·안경 세션·위치·전경 알림 종료")
    }

    /** 안경 SPP 서버(불안전·보안 양쪽)와 연결된 안경 세션을 모두 닫는다. */
    private fun closeBluetoothSockets() {
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        try { secureServerSocket?.close() } catch (_: Exception) {}
        secureServerSocket = null
        for (s in clientSessions) {
            try { s.socket.close() } catch (_: Exception) {}
        }
        clientSessions.clear()
        for (w in clients) { try { w.close() } catch (_: Exception) {} }
        clients.clear()
        lastStateBroadcastMs = 0L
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
            /** 전방 과속 단속 카메라 접근(TTS 1회) */
            override fun onSpeedCameraAlert(distanceM: Int, limitKmh: Int) {
                uiCallback?.onSpeedCameraAlert(distanceM, limitKmh)
            }
            override fun onRouteRefined(result: RouteResult) {
                sendRoute(result.waypoints, result.totalDistance, result.totalDuration, result.mode)
                sendStepsList()
                // 경로 메시지는 mode를 transit으로 되돌리므로, 도보 구간이면 현재 안내 모드 상태를 바로 다시 알려 준다.
                broadcastStateNow()
                uiCallback?.onRouteRefined(result)
            }
            /** v2.21: 도보 음성 안내 문장 — 폰 앱이 TTS 설정을 확인해 말한다. */
            override fun onWalkAnnouncement(text: String) {
                uiCallback?.onWalkAnnouncement(text)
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

    /**
     * v2.12: 폰에서 목적지·대중교통 경로를 고르거나 내비를 시작할 때,
     * 폰 쪽에서 돌고 있던 음성 듣기·재시도 루프를 조용히 멈춘다.
     */
    fun cancelVoicePrompt() {
        voiceNavigator?.cancelSilent()
    }

    fun startNavigation(destLat: Double, destLng: Double, mode: TravelMode) {
        // 폰에서 내비를 시작하면 진행 중이던 음성 목적지 대화("목적지를 말씀하세요")를 조용히 정리하고
        // 안경에는 idle을 보내 음성 오버레이를 바로 지운다.
        voiceNavigator?.cancelSilent()
        navigationManager?.startNavigation(destLat, destLng, lastLat, lastLng, mode)
    }

    /** 폰의 "대중교통 경로 선택" 목록에서 사용자가 고른 경로로 바로 안내를 시작한다. */
    fun startNavigationWithRoute(destLat: Double, destLng: Double, mode: TravelMode, chosen: RouteResult) {
        voiceNavigator?.cancelSilent()
        navigationManager?.startNavigationWithResult(destLat, destLng, mode, chosen)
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
     * 지금 GPS 상태. 위치가 아예 없으면 NONE, 정확도가 200m 보다 나쁘거나 60초 넘게 새 fix 가 없으면
     * POOR(실내·음영으로 추정), 그 외에는 GOOD(Fused·LocationManager 유효 좌표 모두 동일 기준).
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
        val base = when (gpsQuality()) {
            GpsQuality.NONE -> "\uD83D\uDCCD GPS 수신불량 (실내/신호 약함 · 폰 GPS 켜짐 확인)"
            GpsQuality.POOR -> "\uD83D\uDCCD GPS 수신불량 (실내/신호 약함, 정확도 ${acc}m)"
            GpsQuality.GOOD -> if (lastAccuracy <= 0f) "위치 수신 중" else "위치 수신 중 (정확도 ${acc}m)"
        }
        return "$base · ${glassesLinkLabel()}"
    }

    /**
     * 폰 화면에 함께 보여 주는 안경 전송 상태 (v2.11 진단용).
     * 안경 SPP 클라이언트가 0대이면 좌표가 아무리 좋아도 안경에는 닿지 않는다.
     */
    fun glassesLinkLabel(): String {
        val n = connectedClientCount
        if (n == 0) return "안경전송 0대(대기)"
        val last = lastStateBroadcastMs
        val ageS = if (last <= 0L) -1L else (System.currentTimeMillis() - last) / 1000
        return when {
            ageS < 0 -> "안경전송 ${n}대 (상태 전송 전)"
            ageS <= 10 -> "안경전송 ${n}대"
            else -> "안경전송 ${n}대 (${ageS}초째 갱신 없음)"
        }
    }

    /** 대중교통 경로의 도보 구간에서 자동 도보 내비(1m·8방향·랜드마크·도보 TTS)로 안내 중인지. */
    val isWalkingGuidance: Boolean
        get() = navigationManager?.isWalkingGuidance == true

    /** 다음 안내 지점까지 남은 거리(m). 도보 안내에서 1m 단위로 표시하는 데 쓴다. 대중교통 시간 추정 중이면 추정 거리. */
    fun distanceToNextStep(): Double {
        val nav = navigationManager ?: return -1.0
        if (lastLat == 0.0 && lastLng == 0.0) return nav.timeBasedRemainingDistanceM() ?: -1.0
        return nav.getDisplayDistanceToNextStep(lastLat, lastLng)
    }

    /** 현재 안내 중인 스텝(도보 여부·안내 문장 확인용). */
    fun currentStep(): NavigationStep? = navigationManager?.currentStep

    fun sendSettings(
        ttsEnabled: Boolean, useImperial: Boolean = false,
        useMiniMap: Boolean = false, miniMapStyle: String = "strip",
        streamNotifications: Boolean = true, showUpcomingSteps: Boolean = false,
        showTurnAlert: Boolean = false, tileCacheSizeMb: Int = 100,
        showSpeed: Boolean = true, showSpeedLimit: Boolean = true,
        travelMode: String = "driving", overspeedAlert: Boolean = true,
        overspeedChimeOnly: Boolean = true, mapStyle: String = "road"
    ) {
        val msg = SettingsMessage(
            ttsEnabled, useImperial, useMiniMap, miniMapStyle, streamNotifications,
            showUpcomingSteps, showTurnAlert, tileCacheSizeMb, showSpeed, showSpeedLimit,
            travelMode, overspeedAlert, overspeedChimeOnly, mapStyle
        )
        cachedSettings = msg
        // v2.21: 도보 음성 안내도 피트·마일 설정을 따른다.
        navigationManager?.useImperialForVoice = useImperial
        broadcast(ProtocolCodec.encodeSettings(msg))
    }

    /** v2.14: 과속 시 상세 음성 없이 '띠링띠링' 경고음만 올릴지(폰 설정값). */
    private fun isOverspeedChimeOnly(): Boolean =
        getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getBoolean(PREF_OVERSPEED_CHIME_ONLY, true)

    fun sendWifiCreds(ssid: String, passphrase: String, enabled: Boolean) {
        val msg = WifiCredsMessage(ssid, passphrase, enabled)
        cachedWifiCreds = msg
        broadcast(ProtocolCodec.encodeWifiCreds(msg))
    }

    // ── v2.21: 업데이트 확인 · 안경 자동 펌업 ─────────────────────────────

    private val updateManager by lazy { UpdateManager(applicationContext) }
    private val updateHandler = Handler(Looper.getMainLooper())

    /** 안경이 `version_info` 로 알려 준 앱 버전 (-1 = 아직 모름: v2.20 이하 안경) */
    @Volatile var glassesAppVersionCode: Int = -1
        private set
    @Volatile var glassesAppVersionName: String = ""
        private set

    /** 안경 앱 전송·업데이트 확인 진행 문구 — 폰 화면이 읽어 간다. */
    @Volatile var updateStatus: String = ""
        private set

    @Volatile private var apkPushRunning = false
    @Volatile private var lastAutoPushCheckAt = 0L

    /** `연결 시 안경 자동 펌업` 설정(기본 켜짐). */
    val autoGlassesUpdateEnabled: Boolean
        get() = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getBoolean(PREF_AUTO_GLASSES_UPDATE, true)

    /** 같은 원격 버전을 이미 밀었는지 — 연결할 때마다 반복 전송하지 않는다. */
    val lastPushedGlassesVersionCode: Int
        get() = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getInt(PREF_LAST_PUSHED_GLASSES, 0)

    private fun setUpdateStatus(text: String) {
        updateStatus = text
        Log.i(TAG, "업데이트: $text")
    }

    /** 안경이 보낸 버전 보고 — 저장하고 자동 펌업 여부를 본다. */
    private fun onGlassesVersionReported(versionCode: Int, versionName: String) {
        // 버전을 모른 채(0) 보내는 예전 앱은 "미확인"으로 본다.
        glassesAppVersionCode = if (versionCode > 0) versionCode else -1
        glassesAppVersionName = versionName
        getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
            .putInt(PREF_GLASSES_VERSION_CODE, glassesAppVersionCode)
            .putString(PREF_GLASSES_VERSION_NAME, versionName)
            .apply()
        uiCallback?.onGlassesVersion(glassesAppVersionCode, versionName)
        maybeAutoPushGlasses("안경 버전 보고")
    }

    /** 안경이 연결된 직후 — version_info 가 도착할 시간을 조금 주고 자동 펌업을 판단한다. */
    private fun scheduleAutoPushCheck() {
        updateHandler.removeCallbacks(autoPushCheckRunnable)
        updateHandler.postDelayed(autoPushCheckRunnable, AUTO_PUSH_GRACE_MS)
    }

    private val autoPushCheckRunnable = Runnable { maybeAutoPushGlasses("안경 연결") }

    /**
     * `연결 시 안경 자동 펌업` 이 켜져 있고, 안경 앱이 새 버전보다 낮을 때만 APK 를 밀어 준다.
     * 릴리스 확인은 네트워크를 쓰므로 워커 스레드에서 한다.
     */
    fun maybeAutoPushGlasses(reason: String) {
        if (apkPushRunning) return
        if (!autoGlassesUpdateEnabled) return
        if (clientSessions.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastAutoPushCheckAt < AUTO_PUSH_COOLDOWN_MS) return
        lastAutoPushCheckAt = now
        Thread {
            val release = try { updateManager.fetchReleaseBlocking() } catch (_: Exception) { null } ?: return@Thread
            val should = com.rokid.hud.shared.update.UpdatePolicy.shouldPushGlasses(
                glassesVersionCode = glassesAppVersionCode.takeIf { it > 0 },
                remoteVersionCode = release.versionCode,
                autoPushEnabled = autoGlassesUpdateEnabled,
                glassesConnected = clientSessions.isNotEmpty(),
                alreadyPushedVersionCode = lastPushedGlassesVersionCode
            )
            Log.i(
                TAG,
                "자동 펌업 판단($reason): 안경=${glassesAppVersionCode} 원격=${release.versionCode} " +
                    "이미보냄=$lastPushedGlassesVersionCode → $should"
            )
            if (should) pushGlassesUpdate(manual = false)
        }.start()
    }

    /**
     * 안경 앱 APK 를 준비(필요하면 내려받기)해 블루투스 SPP 로 조각내어 보낸다.
     * 안경이 크기·SHA-256 을 검증하고 `apk_result` 로 결과를 알려 온다.
     */
    fun pushGlassesUpdate(manual: Boolean = true) {
        if (apkPushRunning) {
            setUpdateStatus("이미 안경 앱을 보내는 중입니다")
            return
        }
        if (clientSessions.isEmpty()) {
            setUpdateStatus("안경이 연결되지 않았습니다 — 스트리밍을 먼저 시작하세요")
            return
        }
        apkPushRunning = true
        setUpdateStatus(if (manual) "안경 앱 준비 중…" else "새 안경 앱 자동 펌업 준비 중…")
        Thread {
            var ok = false
            var message = ""
            try {
                val release = updateManager.fetchReleaseBlocking()
                val code = release?.versionCode ?: 0
                if (release == null || code <= 0) {
                    message = "릴리스 정보를 확인하지 못했습니다"
                } else {
                    val download = updateManager.downloadBlocking(
                        com.rokid.hud.shared.update.ReleaseInfo.GLASSES_ASSET
                    ) { sent, total ->
                        setUpdateStatus(com.rokid.hud.shared.update.UpdatePolicy.downloadProgressText(sent, total))
                    }
                    if (!download.ok || download.file == null) {
                        message = download.message
                    } else {
                        message = streamApkToGlasses(download.file, code, release.versionName, download.sha256)
                        ok = message.isBlank()
                        if (ok) {
                            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                                .putInt(PREF_LAST_PUSHED_GLASSES, code).apply()
                            message = com.rokid.hud.shared.update.UpdatePolicy.transferDoneText("v${release.versionName}")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "안경 펌업 실패", e)
                message = e.message ?: "알 수 없는 오류"
            } finally {
                apkPushRunning = false
                setUpdateStatus(
                    if (ok) message
                    else com.rokid.hud.shared.update.UpdatePolicy.transferFailedText(message)
                )
            }
        }.start()
    }

    /** APK 파일을 조각내어 보낸다 — 성공하면 빈 문자열, 실패하면 이유 */
    private fun streamApkToGlasses(
        file: File,
        versionCode: Int,
        versionName: String,
        sha256: String
    ): String {
        val bytes = try { file.readBytes() } catch (e: Exception) { return "APK 를 읽지 못했습니다: ${e.message}" }
        if (bytes.isEmpty()) return "APK 파일이 비어 있습니다"
        val total = com.rokid.hud.shared.update.ApkTransfer.totalChunks(bytes.size.toLong())
        val sha = sha256.ifBlank { com.rokid.hud.shared.update.ApkTransfer.sha256Hex(bytes) }
        val start = ProtocolCodec.encodeApkStart(
            ApkStartMessage(
                totalSize = bytes.size.toLong(),
                totalChunks = total,
                versionCode = versionCode,
                versionName = versionName,
                sha256 = sha
            )
        )
        if (broadcast(start) <= 0) return "안경이 연결되어 있지 않습니다"
        setUpdateStatus(com.rokid.hud.shared.update.UpdatePolicy.transferProgressText(0, total))
        var index = 0
        while (index < total) {
            val chunk = com.rokid.hud.shared.update.ApkTransfer.encodeChunk(bytes, index)
            if (broadcast(ProtocolCodec.encodeApkChunk(ApkChunkMessage(index, chunk))) <= 0) {
                return "안경 연결이 끊겼습니다 ($index/$total)"
            }
            index++
            if (index % 20 == 0 || index == total) {
                setUpdateStatus(com.rokid.hud.shared.update.UpdatePolicy.transferProgressText(index, total))
            }
            // SPP 송신 버퍼가 차지 않도록 조금씩 쉰다(약 3KB × 20조각마다).
            if (index % 20 == 0) {
                try { Thread.sleep(20) } catch (_: InterruptedException) { return "전송 중단" }
            }
        }
        broadcast(
            ProtocolCodec.encodeApkEnd(
                ApkEndMessage(totalChunks = total, sha256 = sha)
            )
        )
        setUpdateStatus("안경 앱 전송 완료 — 안경의 SHA-256 검증을 기다리는 중…")
        return ""
    }

    /** 최신 릴리스를 확인한다(워커 스레드에서 HTTP). 결과 문구는 updateStatus 로 들어간다. */
    fun checkUpdateAsync(onDone: ((String) -> Unit)? = null) {
        setUpdateStatus("업데이트 확인 중…")
        updateManager.checkAsync(force = true) { result ->
            val remote = result.remote
            val newer = remote != null &&
                com.rokid.hud.shared.update.UpdatePolicy.isNewer(remote.versionCode, BuildConfig.VERSION_CODE)
            val glassesBehind = remote != null && remote.versionCode > 0 &&
                (glassesAppVersionCode <= 0 || glassesAppVersionCode < remote.versionCode)
            val text = when {
                remote == null -> "업데이트 정보를 확인하지 못했습니다 (네트워크·릴리스 확인)"
                newer -> "새 버전 있음 (${remote.displayVersion()}) → 지금 업데이트"
                else -> "최신 버전 사용 중 (v${BuildConfig.VERSION_NAME})"
            } + if (glassesBehind) " · 안경 앱도 새 버전 있음" else ""
            setUpdateStatus(text)
            onDone?.invoke(text)
        }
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
        // v2.21: 도보 화면·음성 안내가 쓸 **다음 회전** 정보를 함께 보낸다.
        val next = navigationManager?.nextStep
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
            lanes = step.lanes,
            nextManeuver = next?.maneuver ?: "",
            nextInstruction = next?.instruction ?: "",
            nextLandmark = next?.landmark ?: ""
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
        val isTransit = TravelMode.fromKey(result.mode) == TravelMode.TRANSIT
        val msg = SummaryMessage(
            points = result.summaryPoints,
            mode = result.mode,
            totalDistance = result.totalDistance,
            totalDuration = result.totalDuration,
            // 대중교통 경로는 여정 사슬 한 줄(도보 → 버스 → 도보 → 버스 …)을 안경 요약 화면에 함께 보낸다.
            chain = navigationManager?.transitChain.orEmpty(),
            // v2.12: 대중교통 총 요금(원) — 안경 요약 헤더에 표시한다.
            fareWon = if (isTransit) result.fareWon else 0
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
            // v2.16: 새로 연결된 안경에 주요 지점 라벨도 바로 보낸다.
            cachedLandmarks?.let {
                writer.write(ProtocolCodec.encodeLandmarks(it)); writer.newLine(); writer.flush()
                Log.i(TAG, "Re-sent landmarks to new client")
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

    private fun broadcast(json: String): Int {
        val dead = mutableListOf<BufferedWriter>()
        var sent = 0
        for (writer in clients) {
            try {
                writer.write(json)
                writer.newLine()
                writer.flush()
                sent++
            } catch (e: Exception) {
                Log.w(TAG, "Client write failed", e)
                dead.add(writer)
            }
        }
        clients.removeAll(dead.toSet())
        return sent
    }

    /** 현재 위치·안내 모드를 지금 바로 한 번 보낸다(스텝 변경·경로 갱신 직후 안경 표시를 동기화). */
    private fun broadcastStateNow() = broadcastState()

    /**
     * State 메시지를 보내고, 실제로 1대 이상의 안경에 전달됐으면 마지막 전송 시각을 기록한다.
     * (v2.11 진단: 폰 화면에서 "안경전송 N대"와 갱신 지연을 함께 볼 수 있다.)
     */
    private fun broadcastState() {
        val msg = currentStateMessage() ?: return
        if (broadcast(ProtocolCodec.encodeState(msg)) > 0) {
            lastStateBroadcastMs = System.currentTimeMillis()
        }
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
                // 상태를 다시 보내기 직전에 시간 기반 대중교통 추정도 한 번 갱신한다.
                navigationManager?.updateTimeBasedTransit(gpsQuality() == GpsQuality.GOOD, System.currentTimeMillis())
                broadcastState()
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

    // ── v2.16: 주요 지점(관공서·역·주요 교차로·유명 지점) 안경 지도 라벨 ─────────

    private val landmarkTickHandler = Handler(android.os.Looper.getMainLooper())
    private val landmarkTicker = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                refreshLandmarks()
            } catch (e: Exception) {
                Log.d(TAG, "주요 지점 갱신 실패: ${e.message}")
            }
            landmarkTickHandler.postDelayed(this, LANDMARK_TICK_MS)
        }
    }

    private fun startLandmarkTicker() {
        landmarkTickHandler.removeCallbacks(landmarkTicker)
        landmarkTickHandler.post(landmarkTicker)
    }

    /**
     * 현재 위치 주변 주요 지점을 300m 이동 또는 60초마다 다시 조회해 안경으로 보낸다.
     * 같은 격자(약 500m)를 30분 안에 다시 지나가면 격자 캐시를 그대로 재사용한다.
     */
    private fun refreshLandmarks() {
        if (!hasLocationFix || clients.isEmpty()) return
        val lat = lastLat
        val lng = lastLng
        val now = System.currentTimeMillis()
        val neverQueried = lastLandmarkLat == 0.0 && lastLandmarkLng == 0.0
        val moved = neverQueried ||
            MajorLandmarkRanker.haversineM(lat, lng, lastLandmarkLat, lastLandmarkLng) > LANDMARK_MOVE_M
        if (!moved && now - lastLandmarkAtMs < LANDMARK_RESCAN_INTERVAL_MS) return
        if (landmarkQuerying) return
        val key = landmarkCellKey(lat, lng)
        val cached = landmarkCells[key]
        if (cached != null && now - cached.first < LANDMARK_CACHE_TTL_MS) {
            lastLandmarkAtMs = now
            lastLandmarkLat = lat
            lastLandmarkLng = lng
            sendLandmarks(cached.second)
            return
        }
        landmarkQuerying = true
        lastLandmarkAtMs = now
        lastLandmarkLat = lat
        lastLandmarkLng = lng
        landmarkExecutor.execute {
            val tmapKey = RouteApiSettings.load(applicationContext).tmapKey
            val items = try {
                MajorLandmarkClient.fetch(lat, lng, tmapKey = tmapKey)
            } catch (e: Exception) {
                Log.w(TAG, "주요 지점 조회 실패: ${e.message}")
                emptyList()
            } finally {
                landmarkQuerying = false
            }
            landmarkCells[key] = now to items
            purgeOldLandmarkCells(now)
            mainHandler.post { sendLandmarks(items) }
        }
    }

    /** 약 500m 격자 키 — 같은 격자 안에서는 30분간 다시 조회하지 않는다. */
    private fun landmarkCellKey(lat: Double, lng: Double): String {
        val grid = 0.005
        val gLat = Math.round(lat / grid) * grid
        val gLng = Math.round(lng / grid) * grid
        return String.format(java.util.Locale.US, "%.3f,%.3f", gLat, gLng)
    }

    private fun purgeOldLandmarkCells(now: Long) {
        if (landmarkCells.size < 60) return
        val it = landmarkCells.entries.iterator()
        while (it.hasNext()) {
            if (now - it.next().value.first > LANDMARK_CACHE_TTL_MS) it.remove()
        }
    }

    /** 주요 지점 목록을 안경으로 보낸다(새로 연결된 안경에도 재전송하도록 캐시). */
    private fun sendLandmarks(items: List<LandmarkItem>) {
        val msg = LandmarksMessage(items)
        cachedLandmarks = msg
        broadcast(ProtocolCodec.encodeLandmarks(msg))
    }

    /**
     * 1초 ticker — 대중교통 승차 구간에서 GPS가 NONE/POOR인 동안 경과 시간으로 정류장·하차 임박을 추정한다.
     * (지하철 터널 등 GPS 음영 구간에서도 하차 1정거장 전·하차역 도착 안내를 유지)
     * GPS가 GOOD으로 회복되면 NavigationManager가 GPS 기반 정류장 추적에 그대로 넘긴다.
     */
    private val transitTickHandler = Handler(android.os.Looper.getMainLooper())
    private val transitTicker = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                val nav = navigationManager
                if (nav != null && nav.isNavigating) {
                    val changed = nav.updateTimeBasedTransit(
                        gpsQuality() == GpsQuality.GOOD,
                        System.currentTimeMillis()
                    )
                    if (changed) {
                        broadcastState()
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "대중교통 시간 추정 실패: ${e.message}")
            }
            transitTickHandler.postDelayed(this, TRANSIT_TIME_TICK_MS)
        }
    }

    private fun startTransitTicker() {
        transitTickHandler.removeCallbacks(transitTicker)
        transitTickHandler.postDelayed(transitTicker, TRANSIT_TIME_TICK_MS)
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
                            // v2.21: 안경 앱 버전 보고 → 자동 펌업 판단
                            is ParsedMessage.VersionInfo ->
                                onGlassesVersionReported(parsed.msg.versionCode, parsed.msg.versionName)
                            // v2.21: 안경 앱 펌업 수신·검증 결과
                            is ParsedMessage.ApkResult -> {
                                setUpdateStatus(
                                    if (parsed.msg.ok) {
                                        val v = lastPushedGlassesVersionCode
                                        "안경 앱 도착 — 안경 화면에서 설치를 확인하세요" +
                                            if (v > 0) " (v$v)" else ""
                                    } else {
                                        "안경 앱 확인 실패: ${parsed.msg.message.ifBlank { "다시 시도해 주세요" }}"
                                    }
                                )
                            }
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
                uiCallback?.onGlassesLinkChanged(clientSessions.size)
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
                        // 안경이 막 연결됐으면 주요 지점을 바로 한 번 채워 준다(다음 틱을 기다리지 않게).
                        landmarkTickHandler.post { refreshLandmarks() }
                        // v2.21: 안경 앱 자동 펌업 판단(version_info 가 도착할 시간을 조금 준다).
                        uiCallback?.onGlassesLinkChanged(clientSessions.size)
                        scheduleAutoPushCheck()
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
            secureServerSocket = secureSocket
            acceptLoop(secureSocket, "Secure")
        } catch (e: Exception) {
            Log.w(TAG, "Secure server failed (insecure already running): ${e.message}")
        }
    }

    /**
     * 위치 수신을 깨끗하게 다시 등록한다 (v2.11).
     * 기존 콜백/리스너를 먼저 해지해야 중복 수신(같은 fix 가 두 번 반영)을 피할 수 있다.
     */
    @SuppressLint("MissingPermission")
    private fun restartLocationUpdates() {
        try {
            val client = fusedLocationClient
            val cb = locationCallback
            if (client != null && cb != null) client.removeLocationUpdates(cb)
        } catch (e: Exception) {
            Log.w(TAG, "기존 위치 콜백 해지 실패: ${e.message}")
        }
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
            val listener = systemLocationListener
            if (lm != null && listener != null) lm.removeUpdates(listener)
        } catch (e: Exception) {
            Log.w(TAG, "기존 LocationManager 리스너 해지 실패: ${e.message}")
        }
        systemLocationListener = null
        startLocationUpdates()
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

    /** 현재 stored 위치·속도·제한속도로 안경 State 메시지를 만든다. 위치를 아직 모르면 null. */
    private fun currentStateMessage(): StateMessage? {
        val nav = navigationManager
        val hasFix = lastLat != 0.0 || lastLng != 0.0
        // 좌표가 한 번도 없어도 대중교통 시간 추정 안내가 있으면 상태를 보낸다(터널 진입 직후 등).
        if (!hasFix && (nav == null || !nav.isNavigating || nav.transitStopInfo.isEmpty())) return null
        val distToNext = if (hasFix) {
            nav?.getDisplayDistanceToNextStep(lastLat, lastLng) ?: -1.0
        } else {
            nav?.timeBasedRemainingDistanceM() ?: -1.0
        }
        val driving = isDrivingGuidance()
        var speedLimit = if (hasFix) effectiveSpeedLimitKmh(lastLat, lastLng) else -1
        // 도로 제한속도를 모를 때는 전방 카메라 제한속도로 보완한다(모순 방지: 도로 값이 있으면 그대로).
        if (speedLimit <= 0 && driving && cameraLimitKmh > 0) speedLimit = cameraLimitKmh
        val speedKmh = lastSpeed.coerceAtLeast(0f) * 3.6f
        val overSpeed = speedLimit > 0 && speedKmh > speedLimit + OVERSPEED_TOLERANCE_KMH
        val camDist = if (driving) cameraDistM else -1
        val camLimit = if (driving) cameraLimitKmh else -1
        return StateMessage(
            lastLat, lastLng, lastBearing, lastSpeed, lastAccuracy,
            speedLimitKmh = speedLimit, distToNextStep = distToNext, overSpeed = overSpeed,
            transitStopInfo = nav?.transitStopInfo ?: "",
            travelMode = nav?.activeModeKey ?: "",
            gpsQuality = gpsQualityKey(),
            cameraDistM = camDist,
            cameraLimitKmh = camLimit,
            sectionRemainingM = if (driving) sectionRemainingM else -1
        )
    }

    private fun onLocationUpdate(loc: Location) {
        lastLat = loc.latitude
        lastLng = loc.longitude
        lastBearing = loc.bearing
        lastSpeed = loc.speed
        lastAccuracy = loc.accuracy
        if (loc.time > 0) lastFixTimeMs = loc.time
        lastFixWallMs = System.currentTimeMillis()
        // 대중교통 정류장 추적을 먼저 갱신해 같은 주기의 상태 메시지에 최신 정보를 담는다.
        // GPS 품질이 GOOD일 때만 GPS 기반 정류장 매칭을 하고, POOR/NONE이면 시간 기반 추정이 우선한다.
        navigationManager?.onLocationUpdate(
            loc.latitude, loc.longitude, loc.accuracy, loc.speed,
            gpsGood = gpsQuality() == GpsQuality.GOOD
        )
        // 전방 과속 단속 카메라·구간단속·과속 알림음은 상태 메시지보다 먼저 갱신한다.
        updateSpeedCameraState(loc)
        val driving = isDrivingGuidance()
        var speedLimit = effectiveSpeedLimitKmh(loc.latitude, loc.longitude)
        // 도로 제한속도를 모를 때(-1)는 전방 카메라 제한속도로 보완한다(v2.15).
        if (speedLimit <= 0 && driving && cameraLimitKmh > 0) speedLimit = cameraLimitKmh
        val speedKmh = loc.speed.coerceAtLeast(0f) * 3.6f
        val overSpeed = speedLimit > 0 && speedKmh > speedLimit + OVERSPEED_TOLERANCE_KMH
        if (overSpeed) {
            val now = System.currentTimeMillis()
            if (now - lastOverspeedWarnTime >= OVERSPEED_COOLDOWN_MS) {
                lastOverspeedWarnTime = now
                // v2.14: '경고음만' 설정이면 상세 음성(폰 TTS) 대신 띄링띄링 경고음을 울린다(12초 간격).
                if (isOverspeedChimeOnly()) playCameraChime()
                uiCallback?.onOverspeed(speedKmh.roundToInt(), speedLimit)
            }
        }
        // 네비게이션 갱신 후의 최신 거리(시간 추정 포함)를 상태 메시지에 담는다.
        val distToNext = navigationManager?.getDisplayDistanceToNextStep(loc.latitude, loc.longitude) ?: -1.0
        broadcast(ProtocolCodec.encodeState(
            StateMessage(loc.latitude, loc.longitude, loc.bearing, loc.speed, loc.accuracy,
                speedLimitKmh = speedLimit, distToNextStep = distToNext, overSpeed = overSpeed,
                transitStopInfo = navigationManager?.transitStopInfo ?: "",
                travelMode = navigationManager?.activeModeKey ?: "",
                gpsQuality = gpsQualityKey(),
                cameraDistM = if (driving) cameraDistM else -1,
                cameraLimitKmh = if (driving) cameraLimitKmh else -1,
                sectionRemainingM = if (driving) sectionRemainingM else -1)
        )).let { sent ->
            if (sent > 0) lastStateBroadcastMs = System.currentTimeMillis()
        }
    }

    // ── 제한속도: TMAP Road API 우선, 없으면 OSM Overpass ────────────────────

    /**
     * 현재 위치의 도로 제한속도(km/h).
     * 1) TMAP appKey 가 있고 최근 30분 안에 받은 TMAP Road API('가까운 도로 찾기') 제한속도가 있으면 그것을 우선 쓴다.
     * 2) TMAP 값이 없거나 실패하면 OSM Overpass `maxspeed` 값을 쓴다.
     * (TMAP 경로안내 응답 자체에는 제한속도가 없고, TMAP Open API에는 단속카메라 조회 API가 없어 카메라는 OSM을 쓴다)
     */
    private fun effectiveSpeedLimitKmh(lat: Double, lng: Double): Int {
        // 구간단속 구간 안에서는 그 구간의 제한속도를 우선한다(v2.15).
        if (sectionRemainingM >= 0 && sectionLimitKmh > 0) return sectionLimitKmh
        val tmap = cachedTmapSpeedLimit(lat, lng)
        if (tmap > 0) return tmap
        return speedLimitClient.getCachedSpeedLimit(lat, lng)
    }

    /** TMAP Road API 제한속도 캐시(30분 TTL, 메모리만). 없으면 백그라운드 조회를 시작하고 -1 을 돌려준다. */
    private fun cachedTmapSpeedLimit(lat: Double, lng: Double): Int {
        val now = System.currentTimeMillis()
        val dist = haversineM(lat, lng, tmapLimitLat, tmapLimitLng)
        val valid = tmapLimitAtMs > 0 && now - tmapLimitAtMs <= ROAD_LIMIT_TTL_MS && dist <= 300.0
        val moved = tmapLimitAtMs == 0L || dist > ROAD_LIMIT_MOVE_M
        if (!tmapLimitQuerying && now - lastTmapLimitQueryMs >= ROAD_LIMIT_MIN_INTERVAL_MS && (!valid || moved)) {
            val keys = try { RouteApiSettings.load(applicationContext) } catch (_: Exception) { null }
            if (keys != null && keys.hasTmap) {
                tmapLimitQuerying = true
                lastTmapLimitQueryMs = now
                val key = keys.tmapKey
                tmapSpeedExecutor.execute {
                    val info = try { TmapClient.getNearbyRoadSpeed(lat, lng, key) } catch (_: Exception) { null }
                    tmapLimitKmh = info?.speedKmh ?: -1
                    tmapRoadHash = KoreaSpeedCameraDb.roadNameHash(info?.roadName)
                    tmapLimitLat = lat
                    tmapLimitLng = lng
                    tmapLimitAtMs = System.currentTimeMillis()
                    tmapLimitQuerying = false
                }
            }
        }
        return if (valid) tmapLimitKmh else -1
    }

    // ── 전방 과속 단속 카메라 + 과속 시 '띠링띠링' ──────────────────────────

    /** 현재 안내가 차량 모드인지(도보·대중교통 구간이면 false). */
    private fun isDrivingGuidance(): Boolean {
        val mode = navigationManager?.activeModeKey ?: ""
        return mode.isBlank() || mode == TravelMode.DRIVING.key
    }

    private fun clearCameraState() {
        nearestCameraKey = ""
        cameraDistM = -1
        cameraLimitKmh = -1
        lastCameraChimeMs = 0L
        prevFixLat = 0.0
        prevFixLng = 0.0
        lastHeadingDeg = null
        cameraLastDist.clear()
        clearActiveSection()
    }

    private fun clearActiveSection() {
        sectionRemainingM = -1
        sectionLimitKmh = -1
        sectionLenM = 0
        sectionStartLat = 0.0
        sectionStartLng = 0.0
        sectionStartMs = 0L
    }

    /** 구간단속 시점을 통과했을 때 구간 추적을 시작한다(종점까지 제한속도·남은 거리 유지). */
    private fun startActiveSection(cam: SpeedCamera, lat: Double, lng: Double, now: Long) {
        if (cam.sectionLenM <= 0) return
        val limit = if (cam.maxspeedKmh > 0) cam.maxspeedKmh else {
            val t = cachedTmapSpeedLimit(lat, lng)
            if (t > 0) t else speedLimitClient.getCachedSpeedLimit(lat, lng)
        }
        sectionLimitKmh = limit
        sectionLenM = cam.sectionLenM
        sectionStartLat = cam.lat
        sectionStartLng = cam.lng
        sectionStartMs = now
        sectionRemainingM = cam.sectionLenM
    }

    /** 구간단속 구간 안이면 시점에서 이동한 직선거리로 종점까지 남은 거리를 갱신한다. */
    private fun updateActiveSection(lat: Double, lng: Double, now: Long) {
        if (sectionRemainingM < 0) return
        val travelled = haversineM(sectionStartLat, sectionStartLng, lat, lng)
        val rem = sectionLenM - travelled
        // 18km/h 기준의 3배 시간 안에 끝나지 않거나 구간을 한참 벗어나면 해제한다.
        val timeLimitMs = maxOf(120_000L, ((sectionLenM / 5.0) * 3000.0).toLong())
        if (sectionLenM <= 0 || rem < -250.0 || now - sectionStartMs > timeLimitMs) {
            clearActiveSection()
        } else {
            sectionRemainingM = rem.roundToInt().coerceAtLeast(0)
        }
    }

    /**
     * 차량 모드에서 전방 500m 안 과속 단속 카메라를 찾아 거리·제한속도 상태를 갱신하고,
     * 카메라당 1회 TTS 안내 + 과속 중이면 지나갈 때까지(또는 감속할 때까지) 2초 간격 알림음을 낸다.
     */
    private fun updateSpeedCameraState(loc: Location) {
        if (!isDrivingGuidance()) {
            clearCameraState()
            return
        }
        val now = System.currentTimeMillis()
        val lat = loc.latitude
        val lng = loc.longitude
        // 진행 방위: 직전 fix에서 3m 이상 이동했으면 그 방위(정지 중 GPS 흔들림 무시), 아니면 마지막 방위 유지
        var heading = lastHeadingDeg
        if (prevFixLat != 0.0 || prevFixLng != 0.0) {
            if (haversineM(prevFixLat, prevFixLng, lat, lng) >= 3.0) {
                heading = bearingDeg(prevFixLat, prevFixLng, lat, lng).toFloat()
            }
        }
        if (loc.hasBearing() && loc.speed > 2.0f) {
            heading = ((loc.bearing % 360f) + 360f) % 360f
        }
        lastHeadingDeg = heading
        prevFixLat = lat
        prevFixLng = lng
        val speedMps = if (loc.hasSpeed()) loc.speed else 0f

        val cameras = if (cameraDb.count > 0) {
            cameraDb.getCamerasNear(lat, lng, CAMERA_ALERT_RANGE_M + 100.0)
        } else {
            // 내장 DB 가 비어 있을 때만 OSM 비상 조회를 쓴다.
            speedLimitClient.getNearbySpeedCameras(lat, lng)
        }
        updateActiveSection(lat, lng, now)
        if (cameras.isNotEmpty()) {
            val keys = cameras.map { it.key }.toHashSet()
            // 2km 밖으로 멀어진 카메라의 1회 안내 기록은 지워 재접근 시 다시 안내한다.
            cameraSpoken.removeAll { it !in keys }
        }
        cameraPassedAt.entries.removeIf { now - it.value > 5 * 60 * 1000L }
        // 목록이 바뀌면(오래된 카메라 셀 만료 등) 지나간 표시·직전 거리도 정리
        val validKeys = cameras.map { it.key }.toHashSet()
        cameraLastDist.keys.removeAll { it !in validKeys }
        if (validKeys.isNotEmpty()) cameraPassedAt.keys.removeAll { it !in validKeys }

        var best: SpeedCamera? = null
        var bestDist = Double.MAX_VALUE
        for (cam in cameras) {
            val key = cam.key
            val d = haversineM(lat, lng, cam.lat, cam.lng)
            if (d > CAMERA_ALERT_RANGE_M) {
                cameraLastDist.remove(key)
                continue
            }
            if (cameraPassedAt.containsKey(key)) continue
            val prevD = cameraLastDist[key]
            // 가까운 거리에서 접근하다 거리가 12m 이상 다시 멀어지면 지나간 카메라로 본다.
            if (prevD != null && prevD <= CAMERA_PASSED_DIST_M && d > prevD + 12.0) {
                cameraPassedAt[key] = now
                cameraLastDist.remove(key)
                // 구간단속 시점을 지나면 종점까지 구간 추적을 시작하고, 종점을 지나면 해제한다.
                if (cam.isSectionStart) startActiveSection(cam, lat, lng, now)
                else if (cam.isSectionEnd && sectionRemainingM >= 0) clearActiveSection()
                continue
            }
            cameraLastDist[key] = d
            val ahead = if (heading != null) {
                val camBearing = bearingDeg(lat, lng, cam.lat, cam.lng).toFloat()
                val angle = angleDelta(camBearing, heading)
                val forward = d * kotlin.math.cos(Math.toRadians(angle.toDouble()))
                val lateral = d * kotlin.math.sin(Math.toRadians(angle.toDouble()))
                angle <= CAMERA_AHEAD_HALF_ANGLE_DEG && forward > 0.0 &&
                    lateral <= CAMERA_LATERAL_BASE_M + forward * CAMERA_LATERAL_SLOPE &&
                    // 현재 도로명과 카메라 도로명이 다르면(교차 도로) 가까울 때만 인정한다.
                    !(cam.roadNameHash != 0 && tmapRoadHash != 0 && cam.roadNameHash != tmapRoadHash &&
                        d > 70.0 && lateral > CAMERA_LATERAL_BASE_M)
            } else {
                // 방위를 모르면 거리가 줄어드는 카메라만 전방으로 본다.
                prevD != null && d < prevD - 0.5
            }
            if (!ahead) continue
            if (d < bestDist) {
                bestDist = d
                best = cam
            }
        }

        if (best == null) {
            nearestCameraKey = ""
            cameraDistM = -1
            cameraLimitKmh = -1
            lastCameraChimeMs = 0L
            return
        }
        val limit = when {
            best.maxspeedKmh > 0 -> best.maxspeedKmh
            sectionRemainingM >= 0 && sectionLimitKmh > 0 -> sectionLimitKmh
            else -> effectiveSpeedLimitKmh(lat, lng)
        }
        nearestCameraKey = best.key
        cameraDistM = bestDist.roundToInt()
        cameraLimitKmh = limit

        // TTS 1회: 카메라가 처음 500m 안으로 들어왔을 때
        if (cameraSpoken.add(best.key)) {
            uiCallback?.onSpeedCameraAlert(bestDist.roundToInt(), limit)
        }

        // 과속 중이면 지나갈 때까지(또는 속도를 줄일 때까지) 2초 간격 띠링띠링
        val speedKmh = speedMps * 3.6f
        val speeding = limit > 0 && speedKmh > limit + OVERSPEED_TOLERANCE_KMH_F
        if (speeding) {
            if (now - lastCameraChimeMs >= CAMERA_CHIME_INTERVAL_MS) {
                lastCameraChimeMs = now
                playCameraChime()
            }
        } else {
            lastCameraChimeMs = 0L
        }
    }

    /** 짧은 고음 두 번(띠링띠링) — ToneGenerator 로 재생. 과속 경고음 전용(v2.8, v2.14 '경고음만' 포함). */
    private fun playCameraChime() {
        try {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 100).also { toneGenerator = it }
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 160)
            mainHandler.postDelayed({
                try { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 160) } catch (_: Exception) {}
            }, 200L)
        } catch (e: Exception) {
            Log.w(TAG, "과속카메라 알림음 재생 실패: ${e.message}")
        }
    }

    private fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = kotlin.math.sin(dLng) * kotlin.math.cos(phi2)
        val x = kotlin.math.cos(phi1) * kotlin.math.sin(phi2) -
            kotlin.math.sin(phi1) * kotlin.math.cos(phi2) * kotlin.math.cos(dLng)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    /** 두 방위의 최단 각도 차이(도, 0~180). */
    private fun angleDelta(a: Float, b: Float): Float {
        val d = ((a - b) % 360f + 540f) % 360f - 180f
        return kotlin.math.abs(d)
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
        return r * 2 * kotlin.math.asin(kotlin.math.sqrt(a))
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, HudApplication.CHANNEL_ID)
            .setContentTitle("Balni 내비 실행 중")
            .setContentText("Streaming to glasses")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi).setOngoing(true).build()
    }
}
