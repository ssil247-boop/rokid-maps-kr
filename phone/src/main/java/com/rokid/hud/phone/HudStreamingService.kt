package com.rokid.hud.phone
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.LocationLabelPolicy
import com.rokid.hud.shared.guide.SppLinkPolicy
import com.rokid.hud.shared.guide.ArrivalSummaryPolicy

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
import com.rokid.hud.shared.guide.HeadingUpPolicy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class HudStreamingService : Service() {

    companion object {
        private const val TAG = "HudStreaming"
        private const val SERVICE_NAME = "RokidHudSPP"
        /** v2.22: 어린이보호구역 안 제한속도(도로교통법 시행규칙 — 시속 30km 이하) */
        private const val SCHOOL_ZONE_LIMIT_KMH = SpeedLimitResolver.SCHOOL_ZONE_LIMIT_KMH
        /** v6.4.2: 전용 SPP UUID — 공용 00001101 충돌 제거(shared 상수 BALNI_NAV_UUID) */
        private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID
        /** v6.4.2: 구버전(≤v6.4.1) 안경 호환용 공용 SPP UUID — 병렬 서버로만 연다 */
        private val LEGACY_SPP_UUID: UUID = ProtocolConstants.LEGACY_SPP_UUID
        private const val NOTIFICATION_ID = 1
        /** v2.17: 폰 앱 '연결 끊기' 명령 액션 */
        const val ACTION_DISCONNECT = "com.rokid.hud.phone.action.DISCONNECT"
        /** v4.5: 이 프로세스에서 스트리밍 서비스가 실제로 살아 있는지 — 화면 재생성 뒤 상태 복원에 쓴다. */
        @Volatile private var processRunning = false
        /** v4.5: Activity 가 화면 재생성·복귀 때 서비스 생존 여부를 확인한다. */
        fun isServiceRunning(): Boolean = processRunning
        private const val LOCATION_INTERVAL_MS = 1000L
        /**
         * v2.27: 차량 안내는 일반 내비 앱처럼 **500~1000ms 간격·최소 이동거리 0m**의 고정밀 위치를 받는다.
         * 800ms 는 100km/h 에서 22m 간격이라 회전 거리·화살표가 끊기지 않고 배터리 부담도 크지 않다.
         */
        private const val LOCATION_HIGH_ACCURACY_INTERVAL_MS = 800L
        /** v3.4: 도보 안내 중 정밀 위치 갱신 주기(ms) — 500~1000ms 범위에서 600ms. */
        private const val LOCATION_WALK_INTERVAL_MS = 600L
        /** v3.4: 도보 안내 중 최소 갱신 간격(ms). */
        private const val LOCATION_WALK_MIN_INTERVAL_MS = 300L
        /** v3.4: 도보 저속 기준(m/s) — 이보다 느리면 회전벡터 센서 방위로 화살표를 안정화한다. */
        private const val WALK_LOW_SPEED_MPS = 1.5f
        /** v3.4: 회전벡터 센서 방위를 쓸 수 있는 최대 나이(ms) */
        private const val WALK_SENSOR_MAX_AGE_MS = 3_000L
        private const val MAX_TILE_BYTES = 512 * 1024 // 512KB cap to avoid OOM on bad/corrupt responses
        private const val OVERSPEED_COOLDOWN_MS = 12_000L
        private const val OVERSPEED_TOLERANCE_KMH = 3
        /** 과속 시 상세 음성 안내 없이 '띠링띠링' 경고음만 울리는 설정(v2.14). MainActivity 의 PREFS_HUD/PREF_OVERSPEED_CHIME_ONLY 와 같은 이름. */
        private const val PREFS_HUD = "rokid_hud_prefs"
        private const val PREF_OVERSPEED_CHIME_ONLY = "overspeed_chime_only"
        /** v6.2 7: 과속 경고음(1-A 실크 딩동) 별도 스위치 — 음성 안내 설정과 독립(기본 ON) */
        const val PREF_OVERSPEED_CHIME_ENABLED = "overspeed_chime_enabled"
        /** v6.3 11①: 안경 앱 실행으로 폰 앱을 깨울 때 쓰는 알림 id */
        private const val NOTIF_WAKE_FROM_GLASSES = 6301
        /** v2.22: 과속 경고 허용 속도(제한속도 +N km/h) — 폰 설정 선택지 +0/+10/+15/+20, 기본 +10 */
        const val PREF_OVERSPEED_TOLERANCE = "overspeed_tolerance_kmh"
        /** v2.22: 선택지에 없는 값이 저장돼 있을 때(예전 기본 3) 쓰는 기본 허용 속도 */
        private const val DEFAULT_OVERSPEED_TOLERANCE_KMH = 10
        /** v2.22: 안경 HUD 좌우 오프셋(px) */
        const val PREF_HUD_OFFSET_X = "hud_offset_x"
        /** v2.22: 주유소 가격 라벨·최저가 주유소를 안경 지도에 표시할지 */
        const val PREF_SHOW_FUEL_PRICES = "show_fuel_prices"
        /** v2.22: 주변 주유소·충전소를 다시 조회하는 최소 간격 */
        private const val FUEL_MIN_INTERVAL_MS = 90_000L
        /** v2.22: 주유소 가격 조회·전송을 시작하는 이동 거리(m) */
        private const val FUEL_MOVE_M = 500.0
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
        /** v6.4: 경로·안내 전송 실패 시 즉시 재시도 간격(ms)과 최대 횟수 */
        private const val GUIDE_RETRY_DELAY_MS = 1_500L
        private const val GUIDE_RETRY_MAX = 5
        /** v6.4: 도착/종료 자동 종료 시 안경 종료 신호 뒤 서비스 정리까지의 유예(ms) */
        private const val END_AUTO_EXIT_GRACE_MS = 400L
        /** v0.95 (#11): 도착 종료 ack 확인 폴링 간격(ms) */
        private const val ARRIVAL_EXIT_ACK_POLL_MS = 40L
        /** v6.4: 사용자 종료(취소·중지) 시 종료 음성을 마칠 때까지의 유예(ms) */
        private const val END_AUTO_EXIT_ANNOUNCE_GRACE_MS = 1_400L
        /** 대중교통 승차 중 GPS 음영 구간 — 시간 기반 진행 추정 갱신 간격 */
        private const val TRANSIT_TIME_TICK_MS = 1_000L
        // ── 전방 과속 단속 카메라 ──
        /** v4.6: 2차 접근 알림(기존 TTS)을 보내는 거리(m) — 600m 예고 뒤 300m에서 한 번 더 짧게. */
        private const val CAMERA_ALERT_RANGE_M = 300.0
        /**
         * v6.7 (1): 전방 카메라를 살펴보는 상한 거리(m) — 속도별 탄력 표시 범위(최대 1,000m) + 100m 여유.
         * 예전에는 640m 고정이어서 고속에서 1km 전 거리 표시·안내가 불가능했다.
         */
        private const val CAMERA_LOOKAHEAD_M = com.rokid.hud.shared.guide.SpeedCameraRangePolicy.LOOKAHEAD_M
        /** 차량 진행 방위 대미 이 각도(도) 안이면 "전방"으로 본다. v6.0 P0-3: 60°→30° (SpeedLimitResolver 와 동일). */
        private const val CAMERA_AHEAD_HALF_ANGLE_DEG = 30.0
        /** 전방 판정 좌우 여유(m) — 가까운 카메라의 옆 도로·반대 차선 오탐을 줄인다(v2.15). */
        private const val CAMERA_LATERAL_BASE_M = 18.0
        /** v6.0 P0-3: 거리 비례 측방 허용(slope 0.28)은 삭제 — 30°/18m 고정만 쓴다. */
        @Deprecated("v6.0 P0-3 삭제: 18m 고정")
        private const val CAMERA_LATERAL_SLOPE = 0.0
        /** 이 거리 안에서 접근하다 거리가 다시 멀어지면 지나간 카메라로 본다. */
        private const val CAMERA_PASSED_DIST_M = 60.0
        /** 과속 카메라 '띠링띠링' 알림음 간격(ms) */
        private const val CAMERA_CHIME_INTERVAL_MS = 2_000L
        /** 과속 판정 여유(km/h) — 제한속도 + 이 값 초과 시 과속 */
        private const val OVERSPEED_TOLERANCE_KMH_F = 3f
        // ── TMAP Road API 제한속도 캐시(메모리만, 약관상 디스크 저장 안 함) ──
        private const val ROAD_LIMIT_TTL_MS = 30L * 60 * 1000
        /** v2.24: 캐시 유효 반경(m) — 300m → 80m. 옆 골목 값이 오래 남던 문제 */
        private const val ROAD_LIMIT_VALID_M = 80.0
        /** v2.24: 캐시를 새로 받을 이동 거리(m) */
        private const val ROAD_LIMIT_MOVE_M = 60.0
        private const val ROAD_LIMIT_MIN_INTERVAL_MS = 15_000L
        /** v2.24: 이 각도 이상 꺾여 진행하면(교차로·램프 진입) TMAP 제한속도 캐시를 버린다. */
        private const val ROAD_LIMIT_TURN_DEG = 45f
        /** v2.24: 전방 단속카메라 제한속도를 도로 제한속도로 채택하는 거리(m) */
        private const val CAMERA_LIMIT_RANGE_M = 300.0

        // ── v2.16 주요 지점(관공서·역·주요 교차로·유명 지점) 안경 지도 라벨 ──        /** 틱 주기 — 30초마다 이동·캐시 상태를 보고 필요할 때만 조회한다. */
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
    /** v6.4.2: 연 서버 소켓 전부(전용 UUID + 구버전 공용 UUID 병렬) — 종료 때 모두 닫는다 */
    private val sppServerSockets = CopyOnWriteArrayList<BluetoothServerSocket>()
    /** v6.4.2: 전용 UUID(BALNI_NAV_UUID) 서버가 열려 있는지 */
    @Volatile private var sppDedicatedListening = false
    /** v6.4.2: 구버전 호환 공용 UUID 서버가 열려 있는지 */
    @Volatile private var sppLegacyListening = false
    /** v6.4.2: 진단 카운터 — 수락한 안경 연결 수 · 거부 수 · 마지막 거부 사유 */
    @Volatile private var sppAcceptCount = 0
    @Volatile private var sppRejectCount = 0
    @Volatile private var sppLastRejectReason = ""
    private val clients = CopyOnWriteArrayList<BufferedWriter>()

    // ── v0.70 (opt P1-3): BT 송신 단일 큐 — 메인스레드가 writer 잠금을 기다리지 않게 한다 ──
    private val txExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "balni-bt-tx").apply { isDaemon = true }
    }
    @Volatile private var txPendingState: String? = null
    private val txStateScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    /** v0.70 (opt P1-4): 같은 State 문자열은 다시 보내지 않는다(중복 fix 등) */
    @Volatile private var lastEncodedState: String? = null
    /** v0.70 (opt P1-4): 정적 건물 외곽선은 경로 시작 후 첫 몇 건만 싣는다(안경은 빈 값이면 직전 값 유지) */
    @Volatile private var outlineSendBudget: Int = 0
    /** v0.70 (P1-2): Fused fix 를 받은 뒤에는 GPS_PROVIDER 폴백을 끄고 중복 fix 를 버린다 */
    @Volatile private var fusedFixSeen = false
    /** v0.70 (휴게소-01): 고속도로 휴게소 자산·안내 상태 */
    private var restAreas: List<com.rokid.hud.shared.guide.RestArea>? = null
    private val restAreaAnnounced = HashMap<String, Int>() // key → 마지막 단계(1=사전, 2=직전)
    @Volatile private var restAreaName: String = ""
    @Volatile private var restAreaDistM: Int = -1
    @Volatile private var restAreaText: String = ""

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
    // ── v0.78 (TUNNEL-DR-01): 터널 데드레커닝 — 마지막 유효 fix 의 남은 거리·시각·속도 앵커 ──
    @Volatile private var tunnelDrAnchorAtMs = 0L
    @Volatile private var tunnelDrAnchorDistM = -1.0
    @Volatile private var tunnelDrAnchorSpeedMps = 0f
    // ── v0.71 (FB-05): 제보 좌표 0,0 폴백용 직전 유효 fix (메모리 + SharedPreferences) ──
    @Volatile private var lastValidLat = 0.0
    @Volatile private var lastValidLng = 0.0
    @Volatile private var lastValidFixWallMs = 0L
    private var lastValidFixSavedAtMs = 0L
    private var lastValidFixSavedLat = 0.0
    private var lastValidFixSavedLng = 0.0
    // ── v0.71 (EYE-01): 배터리 절약 + 눈 피로 방지 모드 ──
    @Volatile private var eyeSessionStartMs = 0L
    @Volatile private var eyeLastBreakMinute = 0
    @Volatile private var eyeBreakBadgeUntilMs = 0L
    @Volatile private var lastAmbientLux = -1f
    /** v6.4.1: 출발 전(GPS fix 없음) 1회 한정 지기국·Wi-Fi 초기 위치를 쓰는 중인지 */
    @Volatile private var networkDepartureActive = false
    /** v6.4.1: 지금까지 실제 GPS fix 를 받은 적이 있는지(1회라도 받으면 기지국 폴백 금지) */
    @Volatile private var everHadGpsFix = false

    // ── v3.4: 도보 GPS 정밀화 — 회전벡터 센서 방위 + 방위 평활 ─────────────────────────
    /** 회전벡터 센서(Sensor.TYPE_ROTATION_VECTOR) 방위(도, 0=북) — 없으면 NaN */
    @Volatile private var deviceAzimuthDeg: Float = Float.NaN
    @Volatile private var deviceAzimuthAtMs: Long = 0L
    private var sensorManager: android.hardware.SensorManager? = null
    private var rotationSensorListener: android.hardware.SensorEventListener? = null
    // ── v5.9 (6): 가속도·자이로 센서 퓨전 칼만 필터 ─────────────────────────
    private val sensorFusion = SensorFusionKalman()
    private var fusionSensorListener: android.hardware.SensorEventListener? = null
    @Volatile private var linearAccelForwardMps2: Float = 0f
    @Volatile private var gyroZRadPerSec: Float = 0f
    /** 걷는 동안 경로 접선·GPS 방위를 부드럽게 따라가는 방위 평활기 */
    private val walkHeadingFilter = WalkHeadingFilter()
    // ── v4.1: 교차로 통과 후 카메라 차선폭·중심 보정 ───────────────────────
    /** 마지막으로 안경에 보낸 스텝의 방향 표기 — 스텝이 넘어갈 때 직전(통과한) 교차로 방향 판정에 쓴다. */
    @Volatile private var lastSentStepManeuver: String = ""
    /** 지금 위치 요청이 도보용(600ms·FINE·WaitForAccurateLocation)인지 — 모드가 바뀔 때만 다시 등록한다. */
    private var locationTunedForWalking = false

    @Volatile private var cachedSettings: SettingsMessage? = null
    @Volatile private var cachedSummary: SummaryMessage? = null
    @Volatile private var cachedWifiCreds: WifiCredsMessage? = null
    /** v6.0 B5-05: 재연결 시 안경 내비 상태를 복원하도록 마지막 Route·Step·StepsList 도 캐시한다. */
    @Volatile private var cachedRouteMsg: RouteMessage? = null
    @Volatile private var cachedStepMsg: StepMessage? = null
    /** v6.3: 경로·안내 전송 세대 번호 — 안경이 놓치면 resync 로 다시 받는다 */
    @Volatile private var guideSeq: Int = 0
    /** v6.4: 경로·안내 인코딩·전송 예외 시 즉시 재시도 큐(1.5초 간격 최대 5회) */
    private var routeRetryCount: Int = 0
    private var stepRetryCount: Int = 0
    private val routeRetryRunnable = object : Runnable {
        override fun run() {
            val msg = cachedRouteMsg ?: return
            try {
                val sent = broadcast(ProtocolCodec.encodeRoute(msg))
                if (sent > 0) {
                    routeRetryCount = 0
                    lastRouteSentAtMs = System.currentTimeMillis()
                    Log.i(TAG, "sendRoute 재시도 성공 — ${msg.waypoints.size}pts clients=$sent")
                    return
                }
            } catch (e: Exception) {
                Log.e(TAG, "sendRoute 재시도 실패", e)
            }
            if (routeRetryCount < GUIDE_RETRY_MAX) {
                routeRetryCount++
                mainHandler.postDelayed(this, GUIDE_RETRY_DELAY_MS)
            }
        }
    }
    private val stepRetryRunnable = object : Runnable {
        override fun run() {
            val msg = cachedStepMsg ?: return
            try {
                val sent = broadcast(ProtocolCodec.encodeStep(msg))
                if (sent > 0) {
                    stepRetryCount = 0
                    lastStepSentAtMs = System.currentTimeMillis()
                    Log.i(TAG, "sendStep 재시도 성공 — instr=${msg.instruction.length}자 clients=$sent")
                    return
                }
            } catch (e: Exception) {
                Log.e(TAG, "sendStep 재시도 실패", e)
            }
            if (stepRetryCount < GUIDE_RETRY_MAX) {
                stepRetryCount++
                mainHandler.postDelayed(this, GUIDE_RETRY_DELAY_MS)
            }
        }
    }

    private fun scheduleRouteRetry() {
        if (routeRetryCount >= GUIDE_RETRY_MAX) return
        routeRetryCount++
        mainHandler.removeCallbacks(routeRetryRunnable)
        mainHandler.postDelayed(routeRetryRunnable, GUIDE_RETRY_DELAY_MS)
    }

    private fun scheduleStepRetry() {
        if (stepRetryCount >= GUIDE_RETRY_MAX) return
        stepRetryCount++
        mainHandler.removeCallbacks(stepRetryRunnable)
        mainHandler.postDelayed(stepRetryRunnable, GUIDE_RETRY_DELAY_MS)
    }

    /** v6.4: 경로·안내 전송 자체가 실패(예외·0대 전송)했을 때 즉시 재시도를 예약한다. */
    private fun requestGuideRetry(route: Boolean, step: Boolean) {
        if (route) scheduleRouteRetry()
        if (step) scheduleStepRetry()
    }
    /** v6.3: 마지막 전송 진단값(경로·스텝 수신시각·크기·인원) — 피드백 JSON·진단 로그에 포함 */
    @Volatile var lastRouteSentAtMs: Long = 0L
        private set
    @Volatile var lastRoutePoints: Int = 0
        private set
    @Volatile var lastRouteBytes: Int = 0
        private set
    @Volatile var lastStepSentAtMs: Long = 0L
        private set
    @Volatile var lastStepInstrLen: Int = 0
        private set
    @Volatile var lastResyncAtMs: Long = 0L
        private set
    @Volatile var resyncCount: Int = 0
        private set
    @Volatile private var arrivalSummaryText: String = ""
    @Volatile private var arrivalEcoText: String = ""
    @Volatile private var alightAlertText: String = ""
    @Volatile private var subwayVoiceEnabled: Boolean = true
    @Volatile private var cachedStepsListMsg: StepsListMessage? = null

    // ── v2.16: 안경 지도 주요 지점 (관공서·역·주요 교차로·유명 지점) ──
    /** 마지막으로 보낸 주요 지점 — 새로 연결된 안경에도 바로 보낸다. */
    @Volatile private var cachedLandmarks: LandmarksMessage? = null
    private val landmarkExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var landmarkQuerying = false
    /** v0.98 (#1): 모의주행 도착 구간 진입 시 캐시/틱 대기 없이 즉시 선조회(prefetch) — 세션당 1회 */
    @Volatile private var demoArrivalPrefetched = false
    @Volatile private var landmarkPrefetchPending = false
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

    // ── 제한속도: v2.24 우선순위 판정기 (보호구역→구간단속→전방카메라→OSM→TMAP) ──
    private val speedLimitResolver = SpeedLimitResolver()
    /** v3.6: 사용자가 제보한 제한속도 오버라이드 저장소(암호화 SharedPreferences) */
    private val speedLimitOverrideStore by lazy { SpeedLimitOverridePrefs.get(applicationContext) }
    /** v3.6: 지금 주행 중인 도로의 최종 제한속도(안경 배지·과속 판정·폰 표시가 같은 값) */
    @Volatile var currentLimitKmh: Int = -1
        private set
    /** v3.6: TMAP 이 알려 준 현재 도로명 — 제보 오버라이드 도로명 매칭·폰 표시용 */
    @Volatile private var tmapRoadName: String = ""
    /** v3.6: 지금 안내 중인 전방 카메라가 사용자 제보 이동식 단속 카메라인지 */
    @Volatile private var cameraIsMobileFlag: Boolean = false
    /** v0.80 (SIGNAL-SPEED-CAM-ICON-01): 전방 카메라 종류 `speed`|`signal_speed`|`signal_only`|`section`|`mobile` (없으면 빈 문자열) */
    @Volatile private var cameraKindAhead: String = ""
    /** v3.6: 마지막으로 유효했던 진행 방위 — 정지·데드밴드 중에도 지도가 0° 로 튀지 않게 유지한다. */
    @Volatile private var lastValidHeadingDeg: Float = -1f
    /** v3.6: 실제 길안내 ↔ 가상 테스트 상호 배제 상태 */
    private val modeArbiter = NavigationModeArbiter()
    @Volatile private var tmapLimitKmh: Int = -1
    @Volatile private var tmapLimitAtMs: Long = 0L
    @Volatile private var tmapLimitLat: Double = 0.0
    @Volatile private var tmapLimitLng: Double = 0.0
    @Volatile private var tmapLimitQuerying: Boolean = false
    @Volatile private var lastTmapLimitQueryMs: Long = 0L
    /** v2.24: TMAP 값의 원도로등급(0~12) — 상식 범위 검증에 쓴다. */
    @Volatile private var tmapRoadCategory: Int = -1
    /** v2.24: TMAP 값을 받을 때의 진행 방위 — 45° 이상 꺾이면 캐시를 버린다. */
    @Volatile private var tmapLimitHeading: Float? = null
    /** TMAP '가까운 도로 찾기'가 알려 준 현재 도로명 해시 — 교차 도로 카메라 오탐 필터에 쓴다(v2.15) */
    @Volatile private var tmapRoadHash: Int = 0
    /** v2.24: 진행 방향 전방 300m 이내 경찰청 단속카메라의 제한속도(-1=없음) */
    @Volatile private var cameraAheadLimitKmh: Int = -1
    /** v2.24: 제한속도 근거가 바뀔 때만 로그를 남기기 위한 기억값 */
    private var lastLoggedLimitKmh: Int = -1
    private var lastLoggedLimitSource: SpeedLimitSource = SpeedLimitSource.NONE
    private val tmapSpeedExecutor = Executors.newSingleThreadExecutor()

    // ── 구간단속(경찰청 DB 단속구간위치구분·과속단속구간길이) 상태(v2.15) ──
    /** v2.22: 구간단속 평균 속도·남은 거리 계산기(단위 테스트 대상) */
    private val sectionTracker = SectionSpeedTracker()
    /** 구간단속 구간 안 남은 거리(m) — 구간 밖이면 -1 (v2.15 프로토콜 유지) */
    @Volatile private var sectionRemainingM: Int = -1
    /** 구간단속 구간의 제한속도(km/h) — 모르면 -1 */
    private var sectionLimitKmh: Int = -1
    /** v2.22: 안경 HUD 에 실어 보내는 구간단속 평균 속도(km/h) — 구간 밖이면 -1 */
    @Volatile private var sectionAvgKmh: Float = -1f
    /** v6.2 S-11: 구간단속 시점을 통과한 순간의 경로 진행거리(m) — 곡선 구간 평균속도 보정용 */
    private var sectionStartProgressM: Double = -1.0

    // ── v3.9: 구간단속 안내 강화 · 톨게이트 요금 · 도로표지판 · 주차장/건물 내 안내 차단 ──
    /** v3.9: 구간단속 1km·500m 등 주요 지점 남은 거리 1회 음성(중복 방지) */
    private val sectionAnnouncer = SectionSpeedGuide.RemainingAnnouncer()
    /** v3.9: 도로표지판·위험구간(OSM + 어린이보호구역 DB) 전방 1회 음성 추적기 */
    private val roadSignTracker = RoadSignAlertPolicy.Tracker()
    /** v3.9: 전방 500m 톨게이트 추적·1회 안내 */
    private val tollgateTracker = TollgateTracker()
    /** v3.9: 주차장·건물 내 판정 시 턴바이턴 안내 차단 가드 */
    private val indoorParkingGuard = IndoorParkingGuard()
    @Volatile private var tollName: String = ""
    @Volatile private var tollFareWon: Int = -1
    @Volatile private var tollDistM: Int = -1
    /** v6.7 (5): 통행료 출처 — `tmap`(경로 요금) | `estimate`(예상 요금 · 출처 미확인) | "" */
    @Volatile private var tollFareSourceKey: String = ""
    /** v6.7 (2): 방금 음성 제보한 이동식 카메라를 안경 HUD 에 표시할 시각(ms) */
    @Volatile private var mobileCameraNoticeUntilMs: Long = 0L
    @Volatile private var roadSignKind: String = ""
    @Volatile private var roadSignText: String = ""
    @Volatile private var roadSignDistM: Int = -1
    // ── v5.0: 급커브·사고다발 주의 구간 · 다이내믹 줌 · 실시간 신호등 ──
    private val cautionTracker = CautionZonePolicy.Tracker()
    @Volatile private var cautionKind: String = ""
    @Volatile private var cautionText: String = ""
    @Volatile private var cautionDistM: Int = -1
    @Volatile private var routeCautionZones: List<CautionZone> = emptyList()
    @Volatile private var accidentZonesLoaded: Boolean = false
    @Volatile private var accidentZones: List<CautionZone> = emptyList()
    private val dynamicZoomTracker = DynamicZoomPolicy.Tracker()
    @Volatile private var signalState: String = ""
    @Volatile private var signalRemainSec: Int = -1
    @Volatile private var signalLabel: String = ""
    /** v5.2 (#17): 신호 정보가 계획표(TOD) 추정값인지·출처 */
    @Volatile private var signalEstimated: Boolean = false
    @Volatile private var signalSource: String = ""
    /** v5.9 (8): 마지막으로 보낸 경로의 실시간 교통 혼잡 구간 — 폰 지도 경로선 색에 쓴다. */
    @Volatile private var lastTrafficRanges: String = ""

    fun trafficRangesNow(): String = lastTrafficRanges

    /** v5.2 (#13): 음성으로 등록한 도로 알림(공사중·사고·정체 등) 로컬 DB */
    private val roadAlertStore by lazy { RoadAlertPrefs.get(applicationContext) }

    /** v5.2 (#18): 익명 도로 제보 중계 업로드 전용 백그라운드 실행기 */
    private val reportExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "road-report-upload").apply { isDaemon = true }
    }

    /** v5.2 (#16): 정차·신호 대기 중 동일 안내 반복 금지 가드 */
    private val stationaryGuard = StationaryRepeatGuard()

    private fun currentSpeedForGuard(): Float {
        demoPlayer?.let { p ->
            val el = (System.currentTimeMillis() - demoStartedAtMs).toInt()
            return p.frameAt(el).speedKmh / 3.6f
        }
        return lastSpeed
    }

    /** 같은 종류·같은 문장(숫자 무시)이 정차 중에 반복되면 false. */
    private fun guardAllows(kind: String, text: String): Boolean =
        stationaryGuard.shouldAnnounce("$kind:${StationaryRepeatGuard.normalizeKey(text)}", currentSpeedForGuard(), lastLat, lastLng)
    /** v5.0: 마지막으로 보낸 구조물 종류·이름(터널 아치 포털 표시용) */
    @Volatile private var lastStructureKind: String = ""
    @Volatile private var lastStructureName: String = ""
    /** v0.84 (LONG-SECTION-NAME-PERSIST-01): 실주행·모의주행 중 진입한 긴 구간 이름 유지 상태 */
    @Volatile private var liveSection = LongSectionNamePolicy.Active()
    @Volatile private var demoSection = LongSectionNamePolicy.Active()
    /** v5.3 (#4): 폰 상단 배너용 — 마지막으로 계산한 고속도로·IC/JC 안내 한 줄(거리 포함) */
    @Volatile private var lastHighwayGuideText: String = ""
    @Volatile private var indoorParkingActive: Boolean = false
    /** v3.9: 톨게이트 요금 추정에 쓰는 현재 경로 결과(고속도로 거리·TMAP totalFare) */
    @Volatile private var currentRouteResultForToll: RouteResult? = null
    /** v3.9: 도보 3분할 HUD 중앙 목적지 줄(`○○까지 ○○m`)에 쓸 목적지 이름·좌표 */
    @Volatile private var destinationName: String = ""
    @Volatile private var destinationLat: Double = 0.0
    @Volatile private var destinationLng: Double = 0.0

    // ── v0.69 (6·8): 현재 위치 행정동 · 출발/도착 상세 명칭 · 건물 외곽선 ──
    @Volatile private var adminLabelCache: String = ""
    @Volatile private var adminLabelLat: Double = 0.0
    @Volatile private var adminLabelLng: Double = 0.0
    @Volatile private var adminLabelAtMs: Long = 0L
    @Volatile private var adminLookupRunning: Boolean = false
    @Volatile private var originDetail: String = ""
    @Volatile private var destDetail: String = ""
    @Volatile private var originOutline: String = ""
    @Volatile private var destOutline: String = ""
    /** v0.98 (#5 A3): 주변 대형 건물(5층↑) 외곽선 캐시 — 하단 미니맵·도보용 */
    @Volatile private var nearbyOutline: String = ""
    private var placeDetailGen: Int = 0

    // ── v2.22: 어린이보호구역(공공데이터 표준데이터 내장 DB) ──
    private val schoolZoneDb: KoreaSchoolZoneDb by lazy { KoreaSchoolZoneDb.getInstance(applicationContext) }
    /** v3.9: 음성 제보로 등록/해제한 어린이보호구역 오버라이드(EncryptedSharedPreferences) */
    private val userSchoolZoneStore by lazy { UserSchoolZoneOverridePrefs.get(applicationContext) }
    /** v3.9: 안경테 1회 터치 → 음성 제보·보정 듣기 */
    private var voiceFieldReporter: VoiceFieldReporter? = null
    private val schoolZoneTracker = SchoolZoneTracker()
    @Volatile private var schoolZoneDistM: Int = -1
    @Volatile private var schoolZoneName: String = ""
    @Volatile private var inSchoolZone: Boolean = false
    /** v0.86.1 (v0.87-HIGHWAY-SCHOOLZONE-SUPPRESS-01 선반영): 실주행에서 해석된 현재 도로 구분·도로명 — 고속 스쿨존 차단 판정용 */
    @Volatile private var currentRoadClassKey: String = ""
    @Volatile private var currentRoadNameResolved: String = ""
    /** v6.0 2단계: 제한속도 하향 예고 코치 1회 래치 키 */
    private var limitDropCoachKey: String = ""
    @Volatile private var lastSchoolZoneAtMs: Long = 0L

    // ── v2.22: 이동식 카메라 제보(30일 로컬 저장) ──
    private val mobileCameraStore: MobileCameraStore by lazy {
        MobileCameraStore(File(filesDir, MobileCameraStore.FILE_NAME))
    }

    // ── v2.22: 주변 주유소·충전소 가격(안경 지도 라벨) ──
    private val fuelExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var cachedFuelPrices: FuelPricesMessage? = null
    @Volatile private var fuelQuerying = false
    @Volatile private var lastFuelQueryMs = 0L
    @Volatile private var lastFuelLat = 0.0
    @Volatile private var lastFuelLng = 0.0

    // ── v2.22: 도착 전 주차장·2시간 휴식 ──
    private val auxExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var parkingSearching = false
    @Volatile private var parkingSearched = false
    @Volatile private var parkingDestKey = ""
    @Volatile private var restChecking = false
    @Volatile private var driveStartMs = 0L
    @Volatile private var lastRestReminderMs = 0L
    @Volatile private var lastMovingAtMs = 0L

    // ── v5.6: 도착 후 자동 종료 (5초 유예 카운트다운 → 폰·안경 앱 종료) ──
    private val autoExitSequencer = AutoExitSequencer()
    @Volatile private var autoExitNowFlag = false
    private val autoExitRunnable = object : Runnable {
        override fun run() { tickAutoExit() }
    }
    // ── v6.4 지시 4: 목적지 도착·안내 종료 시 안경·폰 앱 자동 종료 ──────────────
    @Volatile private var endAutoExitScheduled = false
    private val endAutoExitRunnable = object : Runnable {
        override fun run() {
            Log.i(TAG, "안내 종료 — 안경·폰 자동 종료 실행 (autoExitOnEnd=${autoExitSettingOn()})")
            if (!autoExitSettingOn()) { endAutoExitScheduled = false; return }
            // 안경에 종료 신호(autoExitNow)를 먼저 force 전송 → 안경 HUD finishFromAutoExit
            autoExitNowFlag = true
            try { broadcastState(force = true) } catch (_: Exception) {}
            mainHandler.postDelayed({
                try { SessionStateStore.clear(applicationContext) } catch (_: Exception) {}
                try { arrivalPolicy.onNavigationStopped() } catch (_: Exception) {}
                try { disconnectAndStop() } catch (_: Exception) {}
                try { uiCallback?.onAutoExitFinished() } catch (_: Exception) {}
            }, END_AUTO_EXIT_GRACE_MS)
        }
    }

    /**
     * v0.77 (FEEDBACK-LOCAL-SYNC-01): 내비 종료 시 — 로컬 저장 데이터(제한속도 오버라이드·사용자 카메라·삭제 억제
     * 블랙리스트·과속 경고 진단)를 한 장의 스냅샷으로 큐에 적재한 뒤, 비공개 저장소 업로드를 예약한다.
     */
    private fun scheduleFeedbackUploadOnExit() {
        // v0.79 (SNAPSHOT-DEDUPE-01): 같은 세션·같은 내용 스냅샷은 1회만 적재(세션 ID + 내용 해시 dedupe)
        try {
            LocalStateSnapshotPolicy.writeNow(
                applicationContext, BuildConfig.VERSION_NAME, navSession,
                ttsStatus = BluetoothAudioRouter.lastDiagnosticsLine.ifBlank { BluetoothAudioRouter.lastHealthLine }
            )
        } catch (_: Exception) {}
        try { FeedbackUploadScheduler.enqueue(applicationContext) } catch (_: Exception) {}
    }

    /**
     * v6.4: 내비 종료(도착·취소·중지) 후 자동 종료를 예약한다.
     *  - 음성 제보 일괄 업로드를 WorkManager 에 위임(앱이 닫혀도 완료) → 안경 종료 신호 → 서비스 정리 → 폰 앱 종료
     */
    private fun scheduleEndAutoExit(reason: String, graceMs: Long) {
        // v6.8: 자동 종료가 꺼져 있어도 피드백 업로드 예약은 먼저 한다
        // v0.77: 로컬 스냅샷까지 함께 적재(v0.79: 같은 세션·같은 내용은 1회만 적재 — LocalStateSnapshotPolicy dedupe)
        scheduleFeedbackUploadOnExit()
        if (endAutoExitScheduled) return
        if (!autoExitSettingOn()) return
        endAutoExitScheduled = true
        Log.i(TAG, "자동 종료 예약 ($reason, ${graceMs}ms 뒤) — 피드백 일괄 업로드 예약")
        mainHandler.removeCallbacks(endAutoExitRunnable)
        mainHandler.postDelayed(endAutoExitRunnable, graceMs)
    }

    /**
     * v0.79 (ARRIVAL-IMMEDIATE-EXIT-01): 목적지 도착 확정 즉시 — 도착화면 대기(4초/30초)·5초 카운트다운 없이
     * ① 길안내 종료 ② 안경 앱 즉시 종료(autoExitNow → 안경 finishFromAutoExit) ③ 폰 앱 즉시 종료.
     * 종료 직전 WorkManager 비동기 업로드 예약([scheduleFeedbackUploadOnExit])이 반드시 먼저 걸린다.
     * 자동 종료 설정이 OFF 면 기존처럼 안내만 조용히 종료하고 앱은 열어 둔다.
     */
    private fun executeArrivalImmediateExit(session: Int) {
        // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 같은 세션은 정확히 한 번만 — 도착 화면 표출 직후 항상 확실히 실행된다
        if (!com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.shouldRunImmediateExit(arrivalExitDoneSession, session)) return
        arrivalExitDoneSession = session
        arrivalExitInProgress = true
        arrivalShownSession = session
        // 재탐색·경로 재시도 타이머를 최우선 취소하고 내비 재탐색을 잠근다
        try { mainHandler.removeCallbacks(routeRetryRunnable) } catch (_: Exception) {}
        try { mainHandler.removeCallbacks(stepRetryRunnable) } catch (_: Exception) {}
        try { navigationManager?.lockArrivalForExit() } catch (_: Exception) {}
        mainHandler.removeCallbacks(autoExitRunnable)
        mainHandler.removeCallbacks(endAutoExitRunnable)
        mainHandler.removeCallbacks(arrivalExitBannerRunnable)
        mainHandler.removeCallbacks(arrivalExitSignalRunnable)
        mainHandler.removeCallbacks(arrivalExitCloseCheckRunnable)
        mainHandler.removeCallbacks(arrivalExitHardTimeoutRunnable)
        endAutoExitScheduled = false
        autoExitSequencer.reset()
        // ① 종료 직전 피드백·로컬 스냅샷 비동기 업로드 예약(WorkManager) — 앱이 닫혀도 업로드가 이어진다
        scheduleFeedbackUploadOnExit()
        if (!autoExitSettingOn()) {
            stopNavigation(announce = false)
            return
        }
        // v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착 확정 즉시가 아니라 **안내종료 문구·음성이 끝난 뒤** 양쪽 앱을 종료한다.
        val ttsOn = try { uiCallback?.isTtsEnabledForExit() ?: true } catch (_: Exception) { true }
        val grace = ArrivalExitTimingPolicy.speechGraceMs(
            ArrivalGuidePolicy.ARRIVAL_TEXT, GuidanceVoice.ARRIVAL_END_TEXT, ttsOn
        )
        Log.i(TAG, "목적지 도착 — 안내종료 문구 표출·발화 완료 뒤 안경/폰 앱 종료 예약 (세션 $session, 음성 유예 ${grace}ms)")
        startArrivalExitSequence(grace)
    }

    // ── v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착 후 안내종료 문구 표출·발화 완료 뒤 양쪽 앱 종료 ──
    /** 안경에 보여 줄 안내종료 배너 문구 — 비어 있지 않으면 StateMessage.autoExitText 로 나간다 */
    @Volatile private var arrivalEndBannerText: String = ""
    /** 도착 종료 시퀀스 진행 중 — 중복·취소 가드 */
    @Volatile private var arrivalExitPending = false
    /** v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): onDone 기반 종료 유예 — 안내종료 발화 완료를 이미 반영했는지 */
    @Volatile private var arrivalExitSpeechDone = false
    /** v0.86: `axX` State 를 실제 write+flush 한 시각(elapsedRealtime ms) — 그 뒤에만 소켓을 닫는다 */
    @Volatile private var arrivalExitFlushAtMs = 0L
    /** v0.86: 안경이 종료 신호를 받고 보낸 ack(`auto_exit_ack`)를 받았는지 */
    @Volatile private var arrivalExitAckReceived = false
    /** v0.95 (#11): 도착 종료 시퀀스 시작 시각(elapsedRealtime) — 강제 타임아웃 판정용 */
    @Volatile private var arrivalExitStartedAtMs = 0L
    /** v0.95 (#11): ack 폴링 간격(ms) */
    private val arrivalExitCloseCheckRunnable = object : Runnable {
        override fun run() {
            if (!arrivalExitPending || arrivalExitFlushAtMs <= 0L) return
            val elapsed = android.os.SystemClock.elapsedRealtime() - arrivalExitFlushAtMs
            // v0.95 (#11): `ArrivalExitTimingPolicy.shouldCloseSocket` 로 소켓 종료 시점을 게이트한다 —
            //   ack 를 받으면 즉시, 못 받아도 stopGraceMs 가 지나면 닫아 안경 종료가 멈추지 않는다.
            if (ArrivalExitTimingPolicy.shouldCloseSocket(arrivalExitAckReceived, elapsed)) {
                finishArrivalExitSequence()
            } else {
                mainHandler.postDelayed(this, ARRIVAL_EXIT_ACK_POLL_MS)
            }
        }
    }
    /** v0.95 (#11): 어떤 콜백도 오지 않을 때의 마지막 강제 종료 타이머 */
    private val arrivalExitHardTimeoutRunnable = object : Runnable {
        override fun run() {
            if (ArrivalExitTimingPolicy.shouldForceFinish(
                    arrivalExitPending, android.os.SystemClock.elapsedRealtime() - arrivalExitStartedAtMs
                )
            ) {
                Log.w(TAG, "도착 종료 강제 타임아웃(${ArrivalExitTimingPolicy.HARD_TIMEOUT_MS}ms) — 남은 단계를 건너뛰고 종료")
                finishArrivalExitSequence()
            }
        }
    }
    private val arrivalExitBannerRunnable = object : Runnable {
        override fun run() {
            if (!arrivalExitPending) return
            Log.i(TAG, "도착 종료 2단계 — 안내종료 문구 배너 표출 (${GuidanceVoice.ARRIVAL_END_TEXT})")
            arrivalEndBannerText = GuidanceVoice.ARRIVAL_END_TEXT
            try { broadcastState(force = true) } catch (_: Exception) {}
            mainHandler.postDelayed(arrivalExitSignalRunnable, ArrivalExitTimingPolicy.bannerShownBeforeExitMs())
        }
    }
    private val arrivalExitSignalRunnable = object : Runnable {
        override fun run() {
            if (!arrivalExitPending) return
            if (!autoExitSettingOn()) { finishArrivalExitSequence(); return }
            Log.i(TAG, "도착 종료 3단계 — 안경 종료 신호(autoExitNow) → 폰 종료")
            autoExitNowFlag = true
            // v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): axX 를 송신 큐(txExecutor)에서 실제 write+flush 한 뒤에만
            //   소켓을 닫는다 — 예전에는 400ms 뒤 바로 닫아 큐에 밀린 axX 가 유실되면 안경만 남았다.
            broadcastStateAwaitFlush {
                arrivalExitFlushAtMs = android.os.SystemClock.elapsedRealtime()
                arrivalExitAckReceived = false
                // v0.95 (#11): flush 뒤에는 ack/유예를 `shouldCloseSocket` 로 확인하며 닫는다(고정 400ms 타이머 단독 아님)
                mainHandler.removeCallbacks(arrivalExitCloseCheckRunnable)
                mainHandler.postDelayed(arrivalExitCloseCheckRunnable, ArrivalExitTimingPolicy.stopGraceMs())
            }
        }
    }
    private fun finishArrivalExitSequence() {
        if (!arrivalExitPending) return
        arrivalExitPending = false
        arrivalEndBannerText = ""
        arrivalExitSpeechDone = false
        arrivalExitAckReceived = false
        arrivalExitFlushAtMs = 0L
        arrivalExitStartedAtMs = 0L
        mainHandler.removeCallbacks(arrivalExitBannerRunnable)
        mainHandler.removeCallbacks(arrivalExitSignalRunnable)
        mainHandler.removeCallbacks(arrivalExitCloseCheckRunnable)
        mainHandler.removeCallbacks(arrivalExitHardTimeoutRunnable)
        try { SessionStateStore.clear(applicationContext) } catch (_: Exception) {}
        try { arrivalPolicy.onNavigationStopped() } catch (_: Exception) {}
        try { disconnectAndStop() } catch (_: Exception) {}
        try { uiCallback?.onAutoExitFinished() } catch (_: Exception) {}
    }

    /**
     * v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): **onDone 기반 종료 유예** — TTS 가 `안내를 종료합니다.` 발화를
     * 실제로 끝내면(onDone·onError·onStop) 추정 글자 수 타이머를 기다리지 않고 배너 단계로 넘어간다.
     * (추정 시간 [ArrivalExitTimingPolicy.speechGraceMs] 는 상한 타임아웃으로만 남는다.)
     */
    fun onTtsUtteranceFinished(utteranceId: String) {
        try {
            if (!ArrivalExitTimingPolicy.shouldFinishSpeechWaitOnUtterance(
                    arrivalExitPending, arrivalExitSpeechDone, utteranceId
                )
            ) return
            arrivalExitSpeechDone = true
            Log.i(TAG, "도착 종료 1단계 — 안내종료 발화 완료($utteranceId) → 배너로 진행")
            mainHandler.removeCallbacks(arrivalExitBannerRunnable)
            mainHandler.postDelayed(arrivalExitBannerRunnable, ArrivalExitTimingPolicy.utteranceDoneDelayMs())
        } catch (_: Exception) {}
    }

    /**
     * v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착(실주행·모의주행 공통) 뒤 [speechGraceMs] 기다려
     * 안내종료 배너 → [bannerShownBeforeExitMs] → autoExitNow(안경 종료) → [stopGraceMs] → 서비스 정리·폰 종료.
     */
    private fun startArrivalExitSequence(speechGraceMs: Long) {
        arrivalExitPending = true
        arrivalExitSpeechDone = false
        arrivalExitAckReceived = false
        arrivalExitFlushAtMs = 0L
        arrivalExitStartedAtMs = android.os.SystemClock.elapsedRealtime()
        mainHandler.removeCallbacks(arrivalExitBannerRunnable)
        mainHandler.removeCallbacks(arrivalExitSignalRunnable)
        mainHandler.removeCallbacks(arrivalExitCloseCheckRunnable)
        mainHandler.removeCallbacks(arrivalExitHardTimeoutRunnable)
        // v0.86: speechGraceMs 는 이제 상한 타임아웃 — 평소에는 onDone([onTtsUtteranceFinished])이 먼저 배너로 넘긴다
        mainHandler.postDelayed(arrivalExitBannerRunnable, speechGraceMs.coerceAtLeast(0L))
        // v0.95 (#11): 음성·ack 콜백이 모두 유실돼도 반드시 폰·안경 종료까지 가는 강제 타임아웃 폴백
        mainHandler.postDelayed(arrivalExitHardTimeoutRunnable, ArrivalExitTimingPolicy.HARD_TIMEOUT_MS)
    }
    /** 안경이 알려 준 배터리 잔량(%) — 폰 화면 표시용 */
    @Volatile var glassesBatteryPct: Int = -1
        private set

    // ── 전방 과속 단속 카메라 ──
    @Volatile private var cameraDistM: Int = -1
    @Volatile private var cameraLimitKmh: Int = -1
    private var nearestCameraKey: String = ""
    private var lastHeadingDeg: Float? = null
    private var prevFixLat: Double = 0.0
    private var prevFixLng: Double = 0.0
    private val cameraSpoken = HashSet<String>()
    private val cameraLastDist = HashMap<String, Double>()
    /** v6.0 H1-08: 카메라 전방 부호 거리(m) — 4초 GPS 간격에서도 통과(전방→후방 부호 변화)를 감지한다 */
    private val cameraLastForward = HashMap<String, Double>()
    /** v0.70 (SC-01): 직전 tick 에서 전방(ahead)으로 판정됐던 카메라인지 — '통과' 판정은 전방이었던 카메라에만 적용 */
    private val cameraLastAhead = HashMap<String, Boolean>()
    /** v0.70 (SC-01): 활성 구간 서명(도로 해시·directionCode·시점 좌표) — 짝 맞는 종점만 해제·중복 시점 무시 */
    private var activeSectionHash: Int = 0
    private var activeSectionDrc: Int = -1
    private var activeSectionStartLat: Double = 0.0
    private var activeSectionStartLng: Double = 0.0
    private val cameraPassedAt = HashMap<String, Long>()
    /** v0.81 (LIMIT-VS-CAM-LIMIT-CHIME-FIX-01): 같은 카메라에 대한 누적 차임 횟수 — 연속 3회 이상 반복 억제 */
    private val cameraChimeCount = HashMap<String, Int>()
    /** v0.81 (VOICE-SPEED-CAM-KEYWORD-01): 방금 안내·통과한 카메라 키(5분 기억) — 음성 "카메라 삭제" 가 방금 지나온 카메라도 지우게 */
    @Volatile private var recentCameraKey: String = ""
    @Volatile private var recentCameraAtMs: Long = 0L
    private var lastCameraChimeMs: Long = 0L
    /** v2.24: 티맵 스타일 과속 경고음(AudioTrack PCM 합성, 실패 시 ToneGenerator 대체) */
    private val warningChime by lazy { TmapWarningChime(applicationContext) }
    /** v4.6 → v6.2: 1-A 실크 딩동 오리지널 음원 SoundPool 재생기 */
    private val speedAlertChime by lazy { SpeedAlertChime(applicationContext) }
    /** v6.2 A6: GnssStatus 위성수·CN0 보조 모니터 */
    private val gnssMonitor = GnssQualityMonitor()
    private var gnssCallback: android.location.GnssStatus.Callback? = null
    /** v6.2 W02: StepsList 창 마지막 전송 시작 인덱스 */
    private var stepsWindowStart: Int = -1
    /** v6.2 P1-9: 세션 이어하기 복원 1회 시도 플래그 */
    private var sessionRestoreTried: Boolean = false
    /** v4.6: `띵동~` 쿨다운(5초)·감속 리셋 게이지 */
    private val speedAlertGate = SpeedAlertGate()
    /** v4.6: 카메라별 600m 사전 예고 1회 기록 */
    private val cameraAdvanceTracker = SpeedCameraAdvanceTracker()
    /** v4.6: 전방 카메라/단속구간 제한 기준으로 지금 과속 중인지 — 통합 게이지에 넣는다 */
    @Volatile private var cameraZoneSpeeding: Boolean = false
    // v0.77 (SPEED-ALERT-CAM-ONLY-01): 지금 전방에 유효(삭제·억제 제외) 단속 카메라가 있는지·남은 거리 — 경고음 게이트
    @Volatile private var cameraAheadActive: Boolean = false
    @Volatile private var cameraAheadDistM: Double = -1.0
    private var speedAlertSilentLogged: Boolean = false
    /** v0.77 (VOICE-CAMERA-CRUD-01): 삭제한 카메라 억제 블랙리스트 */
    private val suppressedCameraStore by lazy { SuppressedCameraPrefs.get(applicationContext) }
    /** v0.77 (SPEED-ALERT-CAM-ONLY-01 · FEEDBACK-LOCAL-SYNC-01): 과속 경고 진단 기록 */
    private val speedAlertDiagStore by lazy { SpeedAlertDiagPrefs.get(applicationContext) }
    /** v4.6: 폰 '음성 안내' 설정(ttsEnabled) — OFF 면 띵동~·음성 모두 무음 */
    @Volatile private var voiceGuidanceEnabled: Boolean = true
    /** v2.24: 목적지 도착 시 안내 자동 종료 정책(도착·종료 안내 뒤 HUD·폰 상태 정리) */
    private val arrivalPolicy = ArrivalGuidePolicy()
    /** v0.72 (V072-ARRIVE-01): 도착 안내·화면은 여정(세션)당 정확히 1회 — 유예·요약 유지 중 반복 방지 */
    private val arrivalSpeechLatch = ArrivalAnnounceLatch()
    private val arrivalUiLatch = ArrivalAnnounceLatch()
    /** 안내 세션 번호 — 도착 정리가 새 안내를 지우지 않도록 구분한다. */
    private var navSession = 0
    // ── v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 화면 표출 뒤 재탐색·경로 갱신 최우선 차단 ──
    /** 도착 화면을 띄웠고 즉시 종료가 진행 중인지 — 참이면 위치 틱·재탐색·경로 갱신 콜백을 모두 무시한다. */
    @Volatile private var arrivalExitInProgress = false
    /** 즉시 종료를 이미 실행한 세션 번호(같은 세션은 한 번만). */
    @Volatile private var arrivalExitDoneSession = -1
    /** 도착 화면을 띄운 세션 번호(늦게 온 콜백 차단용, -1 = 없음). */
    @Volatile private var arrivalShownSession = -1
    private val mainHandler = Handler(Looper.getMainLooper())

    var navigationManager: NavigationManager? = null
    /** 안경에서 시작하는 음성 목적지 안내 */
    private var voiceNavigator: VoiceNavigator? = null
    var uiCallback: NavigationCallback? = null

    // ── v2.25: 내비안내 테스트(가상 주행 체험) ──────────────────────────────
    /** 지금 돌고 있는 가상 체험 재생기 — null 이면 체험 중이 아니다. */
    @Volatile private var demoPlayer: NavigationDemoPlayer? = null
    /** v0.83: 모의주행 현재 진행 방위 — 피드백 로그·폴백용(headingDeg=-1 방지) */
    @Volatile private var demoHeadingDeg: Float = -1f
    private var demoStartedAtMs = 0L
    private var demoLastSegmentIndex = -1
    private val demoHandler = Handler(Looper.getMainLooper())
    /** v2.26: 목적지 기반 가상 테스트 준비 세대 — 늦게 도착한 경로 계산 결과를 버릴 때 쓴다. */
    private var demoPrepareGen = 0
    /** 체험 화면·음성 갱신 주기(ms) — 1초에 네 번 갱신해 거리·속도가 부드럽게 준다. */
    private val DEMO_TICK_MS = 250L
    /** v2.26: 가상 테스트에 넣을 전방 단속카메라 최대 곳수 */
    private val MAX_DEMO_CAMERAS = 8
    /** v2.26: 가상 테스트에 넣을 어린이보호구역 최대 곳수 */
    private val MAX_DEMO_SCHOOL_ZONES = 4

    override fun onBind(intent: Intent?): IBinder = binder

    // ── v0.99: 내장 공공데이터 인덱스(IC/JC 525 · 톨게이트 398 · 표준노드링크 회전제한 44,108) ──
    @Volatile private var bundledIndexesLoaded = false

    /** v0.99: 앱 assets 텍스트 읽기(없으면 null). */
    private fun assetTextOrNull(name: String): String? = try {
        assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: Exception) { null }

    /** v0.99: 내장 CSV 인덱스를 한 번만 적재한다(3경로 실주행·기본 모의주행·fromRoute 공통 SSOT). */
    private fun ensureBundledIndexes() {
        if (bundledIndexesLoaded) return
        bundledIndexesLoaded = true
        try {
            if (!com.rokid.hud.shared.guide.HighwayIcJcIndex.isLoaded())
                assetTextOrNull(com.rokid.hud.shared.guide.HighwayIcJcIndex.ASSET_NAME)?.let {
                    com.rokid.hud.shared.guide.HighwayIcJcIndex.install(it)
                }
        } catch (_: Exception) {}
        try {
            if (!com.rokid.hud.shared.guide.HighwayTollgateIndex.isLoaded())
                assetTextOrNull(com.rokid.hud.shared.guide.HighwayTollgateIndex.ASSET_NAME)?.let {
                    com.rokid.hud.shared.guide.HighwayTollgateIndex.install(it)
                }
        } catch (_: Exception) {}
        try {
            if (!com.rokid.hud.shared.guide.TurnInfoIndex.isLoaded())
                assetTextOrNull(com.rokid.hud.shared.guide.TurnInfoIndex.ASSET_NAME)?.let {
                    com.rokid.hud.shared.guide.TurnInfoIndex.install(it)
                }
        } catch (_: Exception) {}
        try { NearbyBuildingClient.loadHudSettings(applicationContext) } catch (_: Exception) {}
        Log.i(TAG, "v0.99 bundled indexes icjc=${com.rokid.hud.shared.guide.HighwayIcJcIndex.size()} " +
            "tollgate=${com.rokid.hud.shared.guide.HighwayTollgateIndex.size()} " +
            "turninfo=${com.rokid.hud.shared.guide.TurnInfoIndex.size()}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // v2.17: 폰 앱 '연결 끊기' — 전경 서비스 알림을 새로 올리지 않고 바로 정리한다.
        if (intent?.action == ACTION_DISCONNECT) {
            Log.i(TAG, "ACTION_DISCONNECT 수신 — 안경 연결 종료")
            disconnectAndStop()
            return START_NOT_STICKY
        }
        processRunning = true
        startForegroundWithTypes()
        if (!running) {
            running = true
            try { ensureBundledIndexes() } catch (_: Exception) {}
            // v2.11: 이전 버전이 저장한 원본 타일(키 없는 CartoDB 안내 이미지 등)을 재사용하지 않도록 캐시 폴더 분리
            // v2.17: '연결 끊기' 뒤 같은 인스턴스를 다시 쓰므로 캐시 객체는 한 번만 만든다(스레드 누수 방지).
            if (diskTileCache == null) {
                diskTileCache = DiskTileCache(
                    applicationContext, 100L * 1024 * 1024, "map_tiles_outline"
                )
            }
            // v0.83 (WAKELOCK-NAV-ONLY-01): 상시 WakeLock 폐지 — 길안내·모의주행 중에만 유지(30분 타임아웃+자동 갱신)
            // acquireWakeLock()
            initNavigation()
            initVoiceNavigator()
            initVoiceFieldReporter()
            // v2.15: 공공데이터 오픈API 키가 있고 활용신청이 되어 있으면 최신 단속카메라를 보완 병합한다.
            // 실패하면 조용히 내장 경찰청 공식 DB 를 계속 쓴다.
            cameraApiExecutor.execute {
                try { KoreaTrafficCameraApiClient.syncIfNeeded(applicationContext, cameraDb) } catch (_: Exception) {}
            }
            startBluetoothServer()
            startLocationUpdates()
            // v0.83 (SENSOR-ON-DEMAND-01): 상시 센서 등록 폐지 — 도보·저속 필요 시에만 저주기로 등록(상태 틱에서 판단)
            // startWalkCompassSensor()
            startStateTicker()
            startLandmarkTicker()
            startTransitTicker()
        } else if (lastLat == 0.0 && lastLng == 0.0) {
            // 이미 실행 중인데 아직 좌표가 한 번도 없으면, 서비스 시작 뒤에 위치 권한을 허용했을 수 있다.
            // (v2.11 진단) 그 경우 위치 수신을 다시 등록해 'GPS 대기 중'에 머물지 않게 한다.
            Log.i(TAG, "좌표 없음 — 위치 수신 재등록")
            restartLocationUpdates()
        }
        // v4.4 → v6.2 P1-9: 내비 안내 중에는 START_STICKY — 시스템이 서비스를 정리해도 다시 뜨고
        //            SessionStateStore 에 저장한 목적지로 이어서 안내한다. 안내 중이 아니면 기존대로 NOT_STICKY.
        // v0.82 (#18 SERVICE-START-STICKY-FIX-01): 모의주행도 안내 중으로 본다. 또한 길안내 시작/종료 때 syncStickyState() 로
        //   onStartCommand 를 다시 불러 sticky 반환값을 지금 상태에 맞춘다(첫 시작 때 NOT_STICKY 로 굳던 문제).
        return if (navigationManager?.isNavigating == true || isDemoRunning()) android.app.Service.START_STICKY else START_NOT_STICKY
    }

    /**
     * v0.82 (#18 SERVICE-START-STICKY-FIX-01): START_STICKY 는 마지막 onStartCommand 반환값으로 정해진다.
     * 첫 시작 때는 아직 안내 전(isNavigating=false)이라 NOT_STICKY 로 돌려주고, 그 뒤 안내를 시작해도 값이 바뀌지 않아
     * 시스템이 서비스를 정리하면 다시 뜨지 않았다. 길안내 시작/종료 때 서비스를 다시 불러 onStartCommand 를 재호출하고
     * 현재 상태에 맞는 sticky 값을 반환하게 동기화한다.
     */
    private fun syncStickyState() {
        try {
            val i = Intent(this, HudStreamingService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) startForegroundService(i)
            else startService(i)
        } catch (e: Exception) {
            Log.w(TAG, "sticky 동기화 재시작 실패: ${e.message}")
        }
    }

    /**
     * v4.4: 포그라운드 서비스 시간 초과(onTimeout) — Android 15+ 에서 시스템이 정리를 요청하면
     * 예외 없이 안전하게 종료한다(소켓·위치·WakeLock·전경 알림 반납).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "포그라운드 서비스 onTimeout(startId=$startId, type=$fgsType) — 안전 종료")
        try {
            disconnectAndStop()
        } catch (e: Exception) {
            Log.w(TAG, "onTimeout 정리 실패: ${e.message}")
            try { stopSelf() } catch (_: Exception) {}
        }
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
                // v0.70 (opt P1-5): 위치 권한이 회수된 상태에서 LOCATION 타입이 SecurityException 을 내면
                //   CONNECTED_DEVICE 만으로라도 startForeground 해 앱이 죽지 않게 한다.
                Log.w(TAG, "startForeground(location) 실패, 연결기기 타입만으로 시작: ${e2.message}")
                try {
                    ServiceCompat.startForeground(
                        this, NOTIFICATION_ID, buildNotification(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    )
                } catch (e3: Exception) {
                    Log.e(TAG, "startForeground 실패: ${e3.message}")
                }
            }
        }
    }

    /** v0.83 (WAKELOCK-NAV-ONLY-01): WakeLock 유지 시간 — 30분 타임아웃, 길안내 중이면 5초 틱에서 자동 갱신 */
    private val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L

    /**
     * v0.83 (WAKELOCK-NAV-ONLY-01): 길안내·모의주행 중에만 PARTIAL_WAKE_LOCK 을 유지하고 아니면 해제한다.
     * 상태 틱(5초)에서 불려 타임아웃(30분) 전에 자동 갱신한다.
     */
    private fun refreshWakeLockIfGuidanceActive() {
        try {
            val active = navigationManager?.isNavigating == true || isDemoRunning()
            if (active) {
                acquireWakeLock()
            } else if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                Log.i(TAG, "WakeLock released — 대기 중 배터리 절약")
            }
        } catch (_: Exception) {}
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm == null) {
            Log.e(TAG, "PowerManager null — WakeLock not acquired")
            return
        }
        if (wakeLock?.isHeld == true) {
            // 이미 잡고 있으면 30분 타임아웃만 갱신(비참조 카운팅)
            try { wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS) } catch (_: Exception) {}
            return
        }
        val tag = "${packageName}:streaming"
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
            setReferenceCounted(false)
            try {
                acquire(WAKE_LOCK_TIMEOUT_MS) // v0.83: 길안내 중에만 30분 타임아웃으로 유지·갱신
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
        processRunning = false
        stateTickerHandler.removeCallbacksAndMessages(null)
        landmarkTickHandler.removeCallbacksAndMessages(null)
        transitTickHandler.removeCallbacksAndMessages(null)
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        wakeLock = null
        voiceNavigator?.release()
        voiceNavigator = null
        try { voiceFieldReporter?.release() } catch (_: Exception) {}
        voiceFieldReporter = null
        // v2.23: 서비스가 내려가는 중에는 종료 안내를 읽지 않는다(사용자가 안내를 끝낸 것이 아님).
        navigationManager?.stopNavigation(announce = false)
        stateTickerHandler.removeCallbacksAndMessages(null)
        transitTickHandler.removeCallbacksAndMessages(null)
        mainHandler.removeCallbacksAndMessages(null)
        // v2.25: 가상 체험 틱 정리
        demoHandler.removeCallbacks(demoTicker)
        demoPlayer = null
        modeArbiter.reset()
        // v2.24: AudioTrack 경고음 정리
        try { warningChime.release() } catch (_: Exception) {}
        // v4.6: 띵동~ 과속 경고음 AudioTrack·ToneGenerator 해제(미디어 서버 꼬임 방지)
        try { speedAlertChime.release() } catch (_: Exception) {}
        tmapSpeedExecutor.shutdownNow()
        cameraApiExecutor.shutdownNow()
        fuelExecutor.shutdownNow()
        auxExecutor.shutdownNow()
        landmarkExecutor.shutdownNow()
        txExecutor.shutdownNow()
        // v0.70 (opt P1-5): Overpass 제한속도 클라이언트 실행기 종료(서비스 재생성 시 스레드 누적 방지)
        try { speedLimitClient.close() } catch (_: Exception) {}
        updateHandler.removeCallbacksAndMessages(null)
        locationCallback?.let { fusedLocationClient?.removeLocationUpdates(it) }
        systemLocationListener?.let { l ->
            try { systemLocationManager?.removeUpdates(l) } catch (_: Exception) {}
        }
        systemLocationListener = null
        systemLocationManager = null
        stopWalkCompassSensor()
        stopGnssMonitor()
        try { serverSocket?.close() } catch (_: Exception) {}
        try { secureServerSocket?.close() } catch (_: Exception) {}
        for (s in sppServerSockets) { try { s.close() } catch (_: Exception) {} }
        sppServerSockets.clear()
        sppDedicatedListening = false
        sppLegacyListening = false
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
     * `stopSelf()` 만으로는 `onDestroy` 가 곧바로 불리지 않을 수 있다. 그래서 `onDestroy` 와 같은 정리(소켓·안경 세션·위치 수신·
     * 틱·전경 알림·WakeLock)를 여기서 직접 하고, 스레드풀·타일 캐시는 다시 '스트리밍 시작'할 수 있도록 남겨 둔다.
     * `running=false` 로 두면 다음 `onStartCommand` 가 처음부터 다시 초기화한다.
     */
    fun disconnectAndStop() {
        running = false
        processRunning = false
        // v5.6: 도착 후 자동 종료 상태도 함께 정리한다
        mainHandler.removeCallbacks(autoExitRunnable)
        mainHandler.removeCallbacks(endAutoExitRunnable)
        mainHandler.removeCallbacks(routeRetryRunnable)
        mainHandler.removeCallbacks(stepRetryRunnable)
        endAutoExitScheduled = false
        routeRetryCount = 0; stepRetryCount = 0
        autoExitSequencer.reset()
        autoExitNowFlag = false
        arrivalExitPending = false
        arrivalEndBannerText = ""
        modeArbiter.reset()
        stateTickerHandler.removeCallbacksAndMessages(null)
        landmarkTickHandler.removeCallbacksAndMessages(null)
        transitTickHandler.removeCallbacksAndMessages(null)
        mainHandler.removeCallbacksAndMessages(null)
        // v2.25: 연결을 끊으면 가상 체험도 함께 정리한다(안내 음성 없이).
        demoHandler.removeCallbacks(demoTicker)
        demoPlayer = null
        demoLastSegmentIndex = -1
        // v2.23: 안경 연결을 끊는 것은 안내 중지가 아니므로 종료 안내를 읽지 않는다.
        try { navigationManager?.stopNavigation(announce = false) } catch (_: Exception) {}
        navigationManager = null
        // v2.22: 다시 시작할 수 있으므로 주유소·휴식·주차장 조회 풀은 닫지 않는다(뜨는 중인 작업만 기다린다).
        parkingSearching = false
        restChecking = false
        fuelQuerying = false
        try { voiceNavigator?.release() } catch (_: Exception) {}
        voiceNavigator = null
        try { voiceFieldReporter?.release() } catch (_: Exception) {}
        voiceFieldReporter = null
        try { warningChime.release() } catch (_: Exception) {}
        // v4.6: 띵동~ 과속 경고음·쿨다운·600m 예고 기록 정리
        try { speedAlertChime.release() } catch (_: Exception) {}
        speedAlertGate.reset()
        cameraAdvanceTracker.reset()
        cameraZoneSpeeding = false
        try { locationCallback?.let { fusedLocationClient?.removeLocationUpdates(it) } } catch (_: Exception) {}
        locationCallback = null
        fusedLocationClient = null
        systemLocationListener?.let { l ->
            try { systemLocationManager?.removeUpdates(l) } catch (_: Exception) {}
        }
        systemLocationListener = null
        systemLocationManager = null
        stopWalkCompassSensor()
        stopGnssMonitor()
        closeBluetoothSockets()
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        // v4.5: 시간 초과 등으로 서비스가 스스로 끝났을 때 Activity 화면의 스트리밍 상태도 OFF 로 맞춘다
        //       (연결 끊기 버튼 경로에서는 Activity 가 uiCallback 을 먼저 null 로 비워 둔다).
        try { uiCallback?.onStreamingServiceStopped() } catch (_: Exception) {}
        stopSelf()
        Log.i(TAG, "연결 끊기 완료 — running=false, SPP 서버·안경 세션·위치·전경 알림 종료")
    }

    /** 안경 SPP 서버(불안전·보안 양쪽)와 연결된 안경 세션을 모두 닫는다. */
    private fun closeBluetoothSockets() {
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        try { secureServerSocket?.close() } catch (_: Exception) {}
        secureServerSocket = null
        for (s in sppServerSockets) { try { s.close() } catch (_: Exception) {} }
        sppServerSockets.clear()
        sppDedicatedListening = false
        sppLegacyListening = false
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
                // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 화면을 띄운 뒤 늦게 도착한 경로 결과는 안경·폰에 반영하지 않는다
                if (com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.shouldIgnoreCallback(
                        arrivalExitInProgress, navSession, arrivalShownSession
                    )
                ) {
                    Log.i(TAG, "도착 확정 뒤 경로 결과 도착 — 무시(재탐색·경로 갱신 차단)")
                    return
                }
                // v6.0 R5-07: 첫 경로가 아니라 재탐색·경유지 변경으로 경로가 바뀐 것이면 트래커를 리셋한다
                val reroute = currentRouteResultForToll != null
                // v3.9: 톨게이트 요금·차종 안내에 쓸 경로 결과(TMAP totalFare·고속도로 거리)
                currentRouteResultForToll = result
                // v0.83 (ROAD-FEATURE-CACHE-WARM-01): 경로 수신 즉시 앞쪽 OSM 구조물 격자 선조회
                try { if (result.mode == "driving") RoadFeatureClient.prefetchAlong(result.waypoints) } catch (_: Exception) {}
                if (reroute) resetGuidanceTrackersForReroute()
                // v0.75 (DEMO-REPLAY-01): 새 차량 주행 시작 — 실주행 기록 세션을 연다(재탐색이면 이어서 누적)
                if (!reroute) {
                    try {
                        if (activeTripModeKey() == TravelMode.DRIVING.key) {
                            driveRecordingStore.startSession("driving", destinationName)
                        }
                    } catch (_: Exception) {}
                }
                // v0.70 (opt P1-4): 새 경로 — 외곽선 전송 예산 리셋(첫 2건 State 에 싣는다)·상태 캐시 초기화
                outlineSendBudget = 2
                lastEncodedState = null
                restAreaAnnounced.clear()
                // v6.4: 항목별 실패 격리 — 하나가 예외를 내도 나머지 전송·UI 콜백이 중단되지 않는다.
                try {
                    sendRoute(result.waypoints, result.totalDistance, result.totalDuration, result.mode, PhoneNavMapPolicy.walkRangesOf(result), result.trafficRanges)
                } catch (e: Exception) { Log.e(TAG, "onRouteCalculated sendRoute 실패", e); scheduleRouteRetry() }
                try { sendStepsList() } catch (e: Exception) { Log.e(TAG, "onRouteCalculated sendStepsList 실패", e) }
                try { sendSummary(result) } catch (e: Exception) { Log.e(TAG, "onRouteCalculated sendSummary 실패", e) }
                try { saveSessionSnapshot() } catch (_: Exception) {}
                try { uiCallback?.onRouteCalculated(result) } catch (_: Exception) {}
                // v3.4: 대중교통 출발 도보 구간처럼 도보 안내가 바로 시작되면 위치 요청을 도보용으로 바꾼다.
                try { refreshLocationTuningIfNeeded() } catch (_: Exception) {}
                // v6.4: 경로가 새로 나오면 안경이 놓쳤을 수 있으니 현재 상태(guideSeq·guideActive)를 즉시 보내고,
                //   클라이언트가 없어도 캐시에 남아 재연결 시 resendCachedState 로 간다.
                try { broadcastState(force = true) } catch (_: Exception) {}
            }
            override fun onStepChanged(step: NavigationStep) {
                sendStep(step)
                // v6.2 W02: 스텝마다 전체 StepsList(64KB)를 재전송하지 않는다 — 창 경계를 넘었을 때만 다시 보낸다.
                val navNow = navigationManager
                if (navNow != null && StepsListWindowPolicy.shouldResend(stepsWindowStart, navNow.steps.size, navNow.currentStepIndex)) {
                    sendStepsList()
                }
                saveSessionSnapshot()
                broadcastStateNow()
                refreshLocationTuningIfNeeded()
                uiCallback?.onStepChanged(step)
            }
            override fun onNavigationError(message: String) {
                uiCallback?.onNavigationError(message)
            }
            /** v3.6: 도착 안내 문구(집·회사는 전용 문구) — v0.72: 세션당 1회 래치 */
            override fun onArrivalSpeech(text: String) {
                                if (!arrivalSpeechLatch.allow(navSession)) return
                uiCallback?.onArrivalSpeech(text)
            }
            override fun onArrived() {
                // v0.72 (V072-ARRIVE-01): 같은 여정의 도착 화면·요약·음성은 한 번만 — 중복 콜백은 통째로 무시
                if (!arrivalUiLatch.allow(navSession)) return
                // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 화면을 띄우는 순간 재탐색·경로 갱신을 최우선 차단하고 잠근다
                arrivalExitInProgress = true
                arrivalShownSession = navSession
                try { navigationManager?.lockArrivalForExit() } catch (_: Exception) {}
                try { mainHandler.removeCallbacks(routeRetryRunnable) } catch (_: Exception) {}
                try { mainHandler.removeCallbacks(stepRetryRunnable) } catch (_: Exception) {}
                // v0.75 (DEMO-REPLAY-01): 주행 완료 — 실주행 기록을 저장한다(모의주행 재현용)
                try {
                    val saved = driveRecordingStore.finishSession(destinationName, lastLat, lastLng)
                    if (saved != null) Log.i(TAG, "실주행 기록 저장 — ${DriveRecordingPrefs.describe(saved)}")
                } catch (_: Exception) {}
                sendStep(NavigationStep(ArrivalGuidePolicy.ARRIVAL_TEXT, "arrive", 0.0, 0.0, lastLat, lastLng))
                // v6.3 지시 2: 도착 완료 화면 요약 — 모드별 요약 줄 + 친환경 한 줄(도보·자전거·대중교통)
                fillArrivalSummary()
                // v6.0 P0-1: 강제 5초 자동 종료 제거 — 도착 화면을 유지한다(자동 종료는 순정 연동 알림 도착에만 남김).
                // v6.3 지시 3 보너스: 도보 도착 화면은 30초 유지, 그 외 4초.
                val now = System.currentTimeMillis()
                val plan = arrivalPolicy.onArrived(navSession, now)
                // v0.79 (ARRIVAL-IMMEDIATE-EXIT-01): 도착 확정 즉시 — 도착화면 4초/30초 대기·카운트다운 없이
                //   ① 길안내 종료 ② 안경 앱 즉시 종료(autoExitNow) ③ 폰 앱 즉시 종료(finishAndRemoveTask)
                // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 화면을 띄운 경우 plan 유무와 무관하게 반드시 즉시 종료(1회)
                if (plan != null || arrivalShownSession == navSession) executeArrivalImmediateExit(navSession)
                uiCallback?.onArrived()
            }
            override fun onRerouting() {
                // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 화면을 띄운 뒤 늦게 도착한 재탐색 콜백은 무시한다
                if (com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.shouldIgnoreCallback(
                        arrivalExitInProgress, navSession, arrivalShownSession
                    )
                ) return
                uiCallback?.onRerouting()
            }
            override fun onTransitProgress(info: String, announcement: String?) {
                // v5.4: 연동 모드 ON 이면 자체 대중교통 음성 안내도 음소거
                // v6.3 지시 9: 지하철 HUD 음성 ON/OFF 설정 반영
                val speak = if (!subwayVoiceEnabled) null else announcement
                uiCallback?.onTransitProgress(info, speak)
            }
            /** v3.5: 대중교통 실시간 도착 정보 — 안경 HUD 글을 바로 갱신하고 폰·음성으로 넘긴다. */
            override fun onTransitArrival(hudText: String, speech: String?) {
                broadcastStateNow()
                if (false) {
                    uiCallback?.onTransitArrival(hudText, null)
                } else {
                    uiCallback?.onTransitArrival(hudText, speech)
                }
            }
            override fun onStepLandmark(step: NavigationStep) {
                sendStep(step)
                uiCallback?.onStepLandmark(step)
            }
            /** 전방 과속 단속 카메라 접근(TTS 1회) — v5.2 (#16) 정차 중 같은 카메라 반복 차단 */
            override fun onSpeedCameraAlert(distanceM: Int, limitKmh: Int, isMobile: Boolean) {
                                if (!guardAllows("cam", "limit=${limitKmh} mobile=$isMobile")) return
                uiCallback?.onSpeedCameraAlert(distanceM, limitKmh, isMobile)
            }
            /** v4.6: 약 600m 단속구간 사전 예고(TMAP 벤치마킹) — v5.2 (#16) 반복 차단 */
            override fun onSpeedCameraAdvance(text: String) {
                                if (!guardAllows("camAdvance", text)) return
                // v5.2 (#10): 600m 예고음은 제한속도 초과 경고음(`띵동~`)과 다른 경쾌한 2음(`띠링~`)
                playSpeedAdvanceChime()
                uiCallback?.onSpeedCameraAdvance(text)
            }
            /** v2.22: 어린이보호구역 진입 전/안내 경고 — v5.2 (#16) 정차 중 반복 차단 */
            override fun onSchoolZoneAlert(distanceM: Int, name: String, inZone: Boolean) {
                                if (!guardAllows("school", "$name inZone=$inZone")) return
                uiCallback?.onSchoolZoneAlert(distanceM, name, inZone)
            }
            override fun onRestReminder(text: String) {
                uiCallback?.onRestReminder(text)
            }
            override fun onArrivalParking(text: String) {
                uiCallback?.onArrivalParking(text)
            }
            override fun onMobileCameraReported(text: String, ok: Boolean) {
                uiCallback?.onMobileCameraReported(text, ok)
            }
            /** v3.6: 제한속도 제보 결과 */
            override fun onSpeedLimitReported(text: String, ok: Boolean) {
                uiCallback?.onSpeedLimitReported(text, ok)
            }
            /** v3.6: 경로 방식 안내(자주 가는 경로 이력 없음 등) */
            override fun onRoutePreferenceNotice(text: String) {
                uiCallback?.onRoutePreferenceNotice(text)
            }
            override fun onWaypointsChanged(count: Int, addedLabel: String) {
                uiCallback?.onWaypointsChanged(count, addedLabel)
            }
            override fun onRouteRefined(result: RouteResult) {
                currentRouteResultForToll = result
                try { if (result.mode == "driving") RoadFeatureClient.prefetchAlong(result.waypoints) } catch (_: Exception) {}
                sendRoute(result.waypoints, result.totalDistance, result.totalDuration, result.mode, PhoneNavMapPolicy.walkRangesOf(result), result.trafficRanges)
                sendStepsList()
                // 경로 메시지는 mode를 transit으로 되돌리므로, 도보 구간이면 현재 안내 모드 상태를 바로 다시 알려 준다.
                broadcastStateNow()
                refreshLocationTuningIfNeeded()
                uiCallback?.onRouteRefined(result)
            }
            /** v2.21: 도보 음성 안내 문장 — 폰 앱이 TTS 설정을 확인해 말한다. */
            override fun onWalkAnnouncement(text: String) {
                // v5.4: 순정 내비 알림 연동 모드 ON 이면 자체 TTS 자동 음소거(순정 앱이 읽는다 — 소리 중복 0건)
                                // v6.1 N-07: "지금/곧" 임박 안내는 1.5초 최소간격을 우회한다(중복만 차단)
                if (!stateTtsGate.allow(text, System.currentTimeMillis(), priority = com.rokid.hud.shared.guide.HudAdaptivePolicy.isPriorityAnnouncement(text))) return
                uiCallback?.onWalkAnnouncement(text)
            }
            /**
             * v2.24: 차량 단계별(턴바이턴) 음성 안내.
             * v3.9: 주차장·건물 안으로 판정되면 회전·유턴 안내를 막고, 도로로 나오면 즉시 재개한다.
             */
            override fun onStepVoiceAnnouncement(text: String) {
                                if (indoorParkingGuard.shouldBlockSpeech(text)) return
                // v5.2 (#16): 차량 정차·신호 대기 중 같은 안내가 다시 오면 차단(실제로 이동하면 1회 허용)
                if (!guardAllows("step", text)) return
                // v6.1 N-07: "지금 좌회전"·"곧 우회전" 등 임박 안내는 1.5초 최소간격에 드롭되지 않게 우선순위 적용
                if (!stateTtsGate.allow(text, System.currentTimeMillis(), priority = com.rokid.hud.shared.guide.HudAdaptivePolicy.isPriorityAnnouncement(text))) return
                uiCallback?.onStepVoiceAnnouncement(text)
            }
            /** v2.23: 길안내 시작·종료 음성 안내 — "길안내를 시작하겠습니다." / "길안내를 마칩니다." */
            override fun onGuidanceAnnouncement(text: String) {
                                if (indoorParkingGuard.shouldBlockSpeech(text)) return
                uiCallback?.onGuidanceAnnouncement(text)
            }
        })
    }

    /**
     * v3.9: 안경테 1회 터치 → 폰 음성 제보·보정([VoiceFieldReporter]).
     * 인식 문장은 [handleFieldReportResult] 가 [VoiceFieldReportParser] 로 해석해 즉시 반영한다.
     */
    private fun initVoiceFieldReporter() {
        voiceFieldReporter = VoiceFieldReporter(this, object : VoiceFieldReporter.Listener {
            override fun onResult(text: String) {
                mainHandler.post { handleFieldReportResult(text) }
            }
            override fun onError(message: String) {
                mainHandler.post {
                    broadcastVoicePrompt("error", message)
                    uiCallback?.onGuidanceAnnouncement(message)
                    mainHandler.postDelayed({ broadcastVoicePrompt("idle", "") }, 2_500L)
                }
            }
        }).also { reporter ->
            // v6.2 (사용자 지시 3): 피드백 메타(좌표·속도·제한속도·도로·상태)와 최근 로그를 채워 준다.
            reporter.metaProvider = { buildVoiceFeedbackMeta() }
            reporter.logTailProvider = { feedbackLogTail() }
        }
    }

    /** v6.2: 음성 피드백에 함께 저장할 당시 주행 상황(비식별 메타). */
    // ── v0.71 (EYE-01): 배터리 절약 + 눈 피로 방지 모드 ──────────────────────────

    private fun startEyeComfortSession() {
        eyeSessionStartMs = System.currentTimeMillis()
        eyeLastBreakMinute = 0
        eyeBreakBadgeUntilMs = 0L
    }

    private fun resetEyeComfortSession() {
        eyeSessionStartMs = 0L
        eyeLastBreakMinute = 0
        eyeBreakBadgeUntilMs = 0L
    }

    /** 길안내(또는 모의주행)가 이어진 연속 사용 시간(분). 안내 중이 아니면 0. */
    private fun eyeContinuousMinutes(nowMs: Long): Int {
        if (eyeSessionStartMs <= 0L) return 0
        val active = navigationManager?.isNavigating == true || isDemoRunning()
        if (!active) return 0
        return ((nowMs - eyeSessionStartMs) / 60_000L).toInt().coerceAtLeast(0)
    }

    /** 지금 안경에 보낼 눈 피로 방지 모드 비트(0 OFF · 1 최소 표시 · 2 테두리+디밍 · 3 둘 다). */
    private fun eyeModeNow(nowMs: Long = System.currentTimeMillis()): Int {
        val enabled = try { EyeComfortSetting.loadCached(applicationContext, nowMs) } catch (_: Exception) { false }
        if (!enabled) return com.rokid.hud.shared.guide.EyeComfortPolicy.MODE_OFF
        val cal = java.util.Calendar.getInstance()
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        return com.rokid.hud.shared.guide.EyeComfortPolicy.modeBits(true, hour, lastAmbientLux, eyeContinuousMinutes(nowMs))
    }

    /** v0.71 (EYE-01): 20분 연속 사용 휴식 알림 — 20분마다 짧은 배지 20초 + 음성 1회. */
    private fun eyeBadgeNow(nowMs: Long = System.currentTimeMillis()): String {
        val enabled = try { EyeComfortSetting.loadCached(applicationContext, nowMs) } catch (_: Exception) { false }
        if (!enabled) return ""
        val min = eyeContinuousMinutes(nowMs)
        if (min > 0 && com.rokid.hud.shared.guide.EyeComfortPolicy.breakDue(min, eyeLastBreakMinute)) {
            eyeLastBreakMinute = min
            eyeBreakBadgeUntilMs = nowMs + com.rokid.hud.shared.guide.EyeComfortPolicy.BREAK_BADGE_MS
            try {
                announceGuidance(com.rokid.hud.shared.guide.EyeComfortPolicy.BREAK_VOICE_TEXT)
            } catch (_: Exception) {}
        }
        return if (nowMs < eyeBreakBadgeUntilMs) com.rokid.hud.shared.guide.EyeComfortPolicy.BREAK_BADGE_TEXT else ""
    }

    // ── v0.71 (SIGN-01): 도로 방면 이정표지판 ────────────────────────────────────

    /** 방면 이정표지판 직렬화 문자열 — 교차로 임박이 아니거나 방향을 모르면 빈 문자열. */
    private fun signBoardEncoded(
        turn: NavigationManager.GuidanceTurn?,
        maneuver: String,
        instruction: String,
        distM: Double,
        speedKmh: Double,
        highwayGuideSide: String = ""
    ): String {
        return try {
            if (!com.rokid.hud.shared.guide.SignBoardPolicy.approaching(maneuver, distM, speedKmh, highwayGuideSide)) return ""
            // v0.90 (S2-N01): 제목·랜드마크는 **화면이 가리키는 스텝**(turn.step) 기준 — 지나온 스텝 랜드마크가 남지 않게
            val step = turn?.step ?: navigationManager?.currentStep
            val info = turn?.let {
                com.rokid.hud.phone.TurnLandmarkClient.cached(it.step.locationLat, it.step.locationLng)
            }
            // v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): 진출 방위(outgoing) 역방향(|Δ| > 90°) 랜드마크는 탈락
            val outgoing = turn?.let { navigationManager?.outgoingBearingAt(it.index) } ?: Double.NaN
            val stepLm = step?.landmark.orEmpty()
            val lmBearing = if (stepLm.isNotBlank() && step?.landmarkBearingDeg?.isFinite() == true) step.landmarkBearingDeg
            else info?.landmarkBearingDeg ?: Double.NaN
            val landmark = com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy
                .let { if (it.allowed(outgoing, lmBearing)) stepLm.ifBlank { info?.landmark.orEmpty() } else "" }
            val board = com.rokid.hud.shared.guide.SignBoardPolicy.build(
                maneuver = maneuver,
                instruction = instruction,
                landmark = landmark,
                roadName = navigationManager?.currentRoadName.orEmpty(),
                turnLanesRaw = info?.turnLanesRaw.orEmpty(),
                destinationLanesRaw = info?.destinationLanesRaw.orEmpty(),
                destinationTag = info?.destinationTag.orEmpty(),
                distM = distM,
                speedKmh = speedKmh,
                highwayGuideSide = highwayGuideSide,
                // v0.92 (#3): 회전 지점 좌표로 행정명칭 현행화·인근 랜드마크 우선 가드를 넘긴다
                lat = turn?.step?.locationLat ?: Double.NaN,
                lng = turn?.step?.locationLng ?: Double.NaN,
                // v0.96 (#1·#4): 같은 진출 방위·랜드마크 방위로 문형 제목도 SSOT 판정
                outgoingBearingDeg = outgoing,
                landmarkBearingDeg = lmBearing
            ) ?: return ""
            com.rokid.hud.shared.guide.SignBoardPolicy.encode(board)
        } catch (_: Exception) { "" }
    }

    private fun buildVoiceFeedbackMeta(): VoiceFeedbackMeta {
        val nav = navigationManager
        val pos = nav?.displayState()
        val speedKmh = (if (lastSpeed >= 0f) lastSpeed else 0f) * 3.6
        val now = System.currentTimeMillis()
        val crash = try { CrashRecorder.latestEntryMeta(CrashRecorder.read(applicationContext)) } catch (_: Exception) { "" to "" }
        return try {
            // v0.71 (FB-05): 위치가 0,0 이면 직전 유효 좌표로 폴백하고 fix 나이를 함께 남긴다
            var lat = pos?.lat ?: 0.0
            var lng = pos?.lng ?: 0.0
            var fallback = false
            if (lat == 0.0 && lng == 0.0 && (lastLat != 0.0 || lastLng != 0.0)) {
                lat = lastLat; lng = lastLng; fallback = true
            }
            if (lat == 0.0 && lng == 0.0) {
                val saved = lastSavedValidFix()
                if (saved != null) { lat = saved.first; lng = saved.second; fallback = true }
            }
            val fixAge = when {
                fallback && lastValidFixWallMs > 0L -> now - lastValidFixWallMs
                lastFixWallMs > 0L -> now - lastFixWallMs
                else -> -1L
            }
            VoiceFeedbackMeta(
                epochMs = now,
                lat = lat,
                lng = lng,
                speedKmh = speedKmh.toDouble(),
                speedLimitKmh = currentLimitKmh,
                roadName = nav?.currentRoadName?.ifBlank { tmapRoadName }.orEmpty(),
                maneuver = nav?.currentManeuver.orEmpty(),
                distToNextM = nav?.let { it.getDisplayDistanceToNextStep(pos?.lat ?: lastLat, pos?.lng ?: lastLng) } ?: -1.0,
                travelMode = nav?.activeModeKey.orEmpty(),
                appVersion = BuildConfig.VERSION_NAME,
                latFallback = fallback,
                fixAgeMs = fixAge,
                crashAppVersion = crash.first,
                // v0.83 (VOICE-REQ-REMOVE-MISPARSE-FIX-01): `voice` 로그에 headingDeg=-1 이 찍히던 원인 —
                //   buildVoiceFeedbackMeta 가 headingDeg 를 전혀 채우지 않았다(기본 -1.0). 촍진 방위를 폴백과 함께 채운다.
                headingDeg = currentHeadingForFeedback().let { if (it >= 0f) it.toDouble() else -1.0 },
                direction = currentHeadingForFeedback().let { if (it >= 0f) RoadReportPrivacyFilter.compassDirection(it) else "" },
                // v0.99 (#10 `v0.99-VOICE-TTS-SILENT-DEBUG-01`): 제보 시점 TTS 상태(준비·게이트·볼륨·BT 라우팅·마지막 speak 결과)
                ttsStatus = BluetoothAudioRouter.lastDiagnosticsLine.ifBlank { BluetoothAudioRouter.lastHealthLine }
            )
        } catch (_: Exception) {
            VoiceFeedbackMeta(epochMs = now, appVersion = BuildConfig.VERSION_NAME)
        }
    }

    /** v0.71 (FB-05): 직전 유효 fix 기억 — 30초 또는 100m 이동 때만 기기에 저장한다. */
    private fun rememberValidFix(lat: Double, lng: Double, wallMs: Long) {
        if (!(lat != 0.0 || lng != 0.0) || lat !in 33.0..39.5 || lng !in 124.0..132.5) return
        lastValidLat = lat; lastValidLng = lng; lastValidFixWallMs = wallMs
        val now = System.currentTimeMillis()
        if (now - lastValidFixSavedAtMs < 30_000L &&
            haversineM(lat, lng, lastValidFixSavedLat, lastValidFixSavedLng) < 100.0) return
        lastValidFixSavedAtMs = now; lastValidFixSavedLat = lat; lastValidFixSavedLng = lng
        try {
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                .putLong("v071_last_fix_lat_bits", java.lang.Double.doubleToRawLongBits(lat))
                .putLong("v071_last_fix_lng_bits", java.lang.Double.doubleToRawLongBits(lng))
                .putLong("v071_last_fix_at", wallMs)
                .apply()
        } catch (_: Exception) {}
    }

    /** v0.71 (FB-05): 기기에 저장해 둔 직전 유효 fix — 없으면 null. */
    private fun lastSavedValidFix(): Pair<Double, Double>? {
        return try {
            val p = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            val lat = java.lang.Double.longBitsToDouble(p.getLong("v071_last_fix_lat_bits", 0L))
            val lng = java.lang.Double.longBitsToDouble(p.getLong("v071_last_fix_lng_bits", 0L))
            if ((lat != 0.0 || lng != 0.0) && lat in 33.0..39.5 && lng in 124.0..132.5) {
                val at = p.getLong("v071_last_fix_at", 0L)
                if (lastValidFixWallMs <= 0L && at > 0L) lastValidFixWallMs = at
                if (lastValidLat == 0.0 && lastValidLng == 0.0) { lastValidLat = lat; lastValidLng = lng }
                Pair(lat, lng)
            } else null
        } catch (_: Exception) { null }
    }

    /** v6.2: 피드백 JSON 에 붙일 최근 로그 꼬리(CrashRecorder 파일 + 최근 주행 이벤트). */
    private fun feedbackLogTail(): String {
        val sb = StringBuilder()
        try {
            val f = java.io.File(filesDir, "crash_log.txt")
            if (f.exists() && f.length() > 0) {
                val text = f.readText()
                // v0.71 (FB-02): 크래시 발생 버전·시각을 분리 기록 — 구버전 스택과 현버전 크래시를 구분
                val meta = CrashRecorder.latestEntryMeta(text)
                sb.append("[crash_log tail] crashAppVersion=").append(meta.first.ifBlank { "none" })
                    .append(" crashAt=").append(meta.second.ifBlank { "none" }).append("\n")
                    .append(text.takeLast(1500)).append("\n")
            }
        } catch (_: Exception) {}
        sb.append("[state] limit=$currentLimitKmh cameraDist=$cameraDistM cameraLimit=$cameraLimitKmh ")
            .append("sectionRem=${sectionRemainingM} schoolZone=$inSchoolZone zoneDist=$schoolZoneDistM ")
            .append("gpsQuality=${gpsQualityKey()} accuracy=${lastAccuracy} lastFixAgeMs=")
            .append(if (lastFixWallMs > 0) System.currentTimeMillis() - lastFixWallMs else -1)
        // v6.3: 경로·안내 전송·resync 진단(안경이 놓쳤을 때 원인 추적)
        sb.append("\n[bt] clients=${clients.size} sessions=${clientSessions.size} guideSeq=$guideSeq ")
            .append("routeSentAt=$lastRouteSentAtMs pts=$lastRoutePoints bytes=$lastRouteBytes ")
            .append("stepSentAt=$lastStepSentAtMs instrLen=$lastStepInstrLen resyncAt=$lastResyncAtMs resyncCount=$resyncCount ")
            .append("nav=${navigationManager?.isNavigating == true}")
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 음성 파이프라인 진단(TTS 준비·통화 래치·볼륨 0·발화 멈춤)
        sb.append("\n[voice] ").append(BluetoothAudioRouter.lastHealthLine)
        // v0.80 (MAP-DATA-PRECISION-01): 정밀 지도·도로 데이터 출처(라이선스 점검 포함)
        sb.append("\n[data] ").append(com.rokid.hud.shared.guide.PublicMapDataRegistry.provenanceLine())
        return sb.toString()
    }

    private fun initVoiceNavigator() {
        voiceNavigator = VoiceNavigator(this, object : VoiceNavigator.Listener {
            override fun onPrompt(prompt: VoicePromptMessage) {
                broadcast(ProtocolCodec.encodeVoicePrompt(prompt))
            }

            override fun onStartNavigation(destination: SearchResult, mode: TravelMode) {
                // v6.4.1: 음성 출발도 실내 창가에서 1회 기지국 초기 위치로 보완
                if (lastLat == 0.0 && lastLng == 0.0) applyNetworkDepartureFallback()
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
                startNavigation(
                    destination.lat, destination.lng, mode,
                    destName = destination.displayName.substringBefore(",").trim()
                )
            }

            /** 내비 중 안경을 탭해 말한 "경로 취소". v2.23: [announce]=false면 종료 음성은 VoiceNavigator가 직접 읽는다. */
            // v2.25: 가상 체험 중에도 "안내취소·내비취소"가 같은 명령으로 먹히도록 체험을 안내 중으로 본다.
            override fun isNavigating(): Boolean =
                navigationManager?.isNavigating == true || isDemoRunning()
            override fun onCancelNavigation(announce: Boolean) {
                if (isDemoRunning()) stopNavigationDemo(announce = announce) else stopNavigation(announce)
            }

            /** v2.22: 음성 "경유지 ○○" — 안내 중 경유지를 추가한다(최대 3곳). */
            override fun onAddWaypoint(destination: SearchResult): Boolean {
                if (navigationManager?.isNavigating != true) return false
                val ok = addWaypoint(destination.lat, destination.lng, destination.displayName)
                if (ok) {
                    val name = destination.displayName.substringBefore(",").trim()
                    mainHandler.post { sendNotification("경유지 추가", "$name · 경로를 다시 계산했습니다", null) }
                }
                return ok
            }

            override fun waypointCount(): Int = navigationManager?.waypoints?.size ?: 0

            /** v6.3 11②: 음성 "모의주행" — 그 목적지로 가상주행을 바로 시작한다. */
            override fun onStartDemo(destination: SearchResult): Boolean {
                val mode = navigationManager?.travelMode ?: TravelMode.DRIVING
                return try {
                    startNavigationDemoTo(
                        destination.lat, destination.lng,
                        destination.displayName.substringBefore(",").trim(), mode
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "음성 모의주행 시작 실패: ${e.message}")
                    false
                }
            }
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

    fun startNavigation(
        destLat: Double,
        destLng: Double,
        mode: TravelMode,
        via: List<Waypoint> = emptyList(),
        frequentMode: Boolean = false,
        /** v3.9: 도보 3분할 HUD 목적지 줄에 보여 줄 이름(예: `수산물회센타`) */
        destName: String = ""
    ) {
        destinationName = destName.trim()
        destinationLat = destLat
        destinationLng = destLng
        // v0.69 (8): 출발/도착 상세 명칭·건물 외곽선을 백그라운드로 준비한다
        loadPlaceDetailsAsync(destLat, destLng)
        // v3.6: 실제 길안내 ↔ 가상 테스트 엄격한 상호 배제 — 가상 테스트를 완전히 정리한 뒤에만 시작한다.
        val plan = modeArbiter.planReal()
        demoPrepareGen++
        if (plan.stopDemo || isDemoRunning()) stopNavigationDemo(announce = false)
        if (plan.stopReal && navigationManager?.isNavigating == true) stopNavigation(announce = false)
        // 폰에서 내비를 시작하면 진행 중이던 음성 목적지 대화("목적지를 말씀하세요")를 조용히 정리하고
        // 안경에는 idle을 보내 음성 오버레이를 바로 지운다.
        voiceNavigator?.cancelSilent()
        // v2.22: 도착 전 주차장·휴식 알림 상태 초기화
        parkingSearched = false
        parkingDestKey = ""
        driveStartMs = System.currentTimeMillis()
        lastRestReminderMs = 0L
        lastMovingAtMs = System.currentTimeMillis()
        schoolZoneTracker.clear()
        sectionTracker.clear()
        navSession++
        arrivalPolicy.onNavigationStarted(navSession)
        // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 새 안내 시작 — 도착 잠금·재탐색 차단 상태를 푼다
        arrivalExitInProgress = false
        arrivalShownSession = -1
        // v0.79 (SNAPSHOT-DEDUPE-01): 새 안내(세션) 시작 — 종료 스냅샷 dedupe 기록을 지운다(새 여정은 같은 내용도 1회 적재)
        try { LocalStateSnapshotPolicy.resetDedupe(applicationContext) } catch (_: Exception) {}
        // v5.6: 새 안내를 시작하면 도착 후 자동 종료 카운트다운을 초기화한다
        autoExitSequencer.reset()
        autoExitNowFlag = false
        // v0.85: 이전 도착 종료 시퀀스·안내종료 배너 취소
        arrivalExitPending = false
        arrivalEndBannerText = ""
        mainHandler.removeCallbacks(arrivalExitBannerRunnable)
        mainHandler.removeCallbacks(arrivalExitSignalRunnable)
        // v6.4: 이전 안내 종료로 예약된 자동 종료 취소
        endAutoExitScheduled = false
        mainHandler.removeCallbacks(endAutoExitRunnable)
        routeRetryCount = 0; stepRetryCount = 0
        mainHandler.removeCallbacks(routeRetryRunnable); mainHandler.removeCallbacks(stepRetryRunnable)
        highwayMatch.reset()
        // v6.4.1: 실내 창가 출발 — GPS fix 가 아직 없으면 1회만 기지국·Wi-Fi 최근 위치로 출발지 보완
        if (lastLat == 0.0 && lastLng == 0.0) applyNetworkDepartureFallback()
        navigationManager?.destinationName = destinationName
        // v0.83 (SPEED-DIAG-SESSION-MARKER-01): 과속 진단 세션 시작 시각 마커
        try { speedAlertDiagStore.sessionStartTs = System.currentTimeMillis() } catch (_: Exception) {}
        navigationManager?.startNavigation(destLat, destLng, lastLat, lastLng, mode, via, frequentMode)
        modeArbiter.markRealStarted()
        // v0.71 (EYE-01): 연속 사용 시간 측정 시작
        startEyeComfortSession()
        // v3.4: 도보 안내이면 600ms·FINE·WaitForAccurateLocation 위치 요청으로 바꿔 등록한다.
        refreshLocationTuningIfNeeded()
    }

    /** 폰의 "대중교통 경로 선택" 목록에서 사용자가 고른 경로로 바로 안내를 시작한다. */
    fun startNavigationWithRoute(destLat: Double, destLng: Double, mode: TravelMode, chosen: RouteResult, frequentMode: Boolean = false, destName: String = "") {
        destinationName = destName.trim()
        destinationLat = destLat
        destinationLng = destLng
        // v0.69 (8): 출발/도착 상세 명칭·건물 외곽선을 백그라운드로 준비한다
        loadPlaceDetailsAsync(destLat, destLng)
        // v3.6: 가상 테스트·기존 실제 안내를 완전히 정리한 뒤에만 새 안내를 시작한다.
        val plan = modeArbiter.planReal()
        demoPrepareGen++
        if (plan.stopDemo || isDemoRunning()) stopNavigationDemo(announce = false)
        if (plan.stopReal && navigationManager?.isNavigating == true) stopNavigation(announce = false)
        voiceNavigator?.cancelSilent()
        navSession++
        arrivalPolicy.onNavigationStarted(navSession)
        // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 새 안내 시작 — 도착 잠금·재탐색 차단 상태를 푼다
        arrivalExitInProgress = false
        arrivalShownSession = -1
        // v0.79 (SNAPSHOT-DEDUPE-01): 새 안내(세션) 시작 — 종료 스냅샷 dedupe 기록을 지운다
        try { LocalStateSnapshotPolicy.resetDedupe(applicationContext) } catch (_: Exception) {}
        autoExitSequencer.reset()
        autoExitNowFlag = false
        arrivalExitPending = false
        arrivalEndBannerText = ""
        mainHandler.removeCallbacks(arrivalExitBannerRunnable)
        mainHandler.removeCallbacks(arrivalExitSignalRunnable)
        endAutoExitScheduled = false
        mainHandler.removeCallbacks(endAutoExitRunnable)
        routeRetryCount = 0; stepRetryCount = 0
        mainHandler.removeCallbacks(routeRetryRunnable); mainHandler.removeCallbacks(stepRetryRunnable)
        highwayMatch.reset()
        // v6.4.1: 실내 창가 출발 — GPS fix 가 아직 없으면 1회만 기지국·Wi-Fi 최근 위치로 출발지 보완
        if (lastLat == 0.0 && lastLng == 0.0) applyNetworkDepartureFallback()
        navigationManager?.destinationName = destinationName
        navigationManager?.startNavigationWithResult(destLat, destLng, mode, chosen, frequentMode)
        modeArbiter.markRealStarted()
        // v0.71 (EYE-01): 연속 사용 시간 측정 시작 — 20분 휴식 알림·장시간 디밍 기준
        startEyeComfortSession()
        refreshLocationTuningIfNeeded()
        // v0.82 (#18): 안내 시작 → START_STICKY 로 동기화
        syncStickyState()
    }

    fun stopNavigation(announce: Boolean = true) {
        // v2.23: 안내가 진행 중이었으면 "길안내를 마칩니다."를 한 번 읽는다(announce=false면 소리 없이).
        // v2.24: 도착으로 예약된 자동 정리도 함께 취소한다(중복 정리 방지).
        // v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 사용자가 중지하면 예약된 도착 종료 시퀀스(배너·종료 신호)도 취소한다
        //   — 중지 후 종료 배너가 뒤따르거나 안경만 남는 레이스를 막는다.
        arrivalExitPending = false
        arrivalExitSpeechDone = false
        arrivalExitAckReceived = false
        arrivalExitFlushAtMs = 0L
        arrivalEndBannerText = ""
        mainHandler.removeCallbacks(arrivalExitBannerRunnable)
        mainHandler.removeCallbacks(arrivalExitSignalRunnable)
        arrivalPolicy.onNavigationStopped()
        arrivalSpeechLatch.reset()
        arrivalUiLatch.reset()
        SessionStateStore.clear(applicationContext)
        highwayMatch.reset()
        // v0.84 (LONG-SECTION-NAME-PERSIST-01): 길안내 종료 시 긴 구간 유지 상태 해제
        liveSection = LongSectionNamePolicy.Active()
        resetEyeComfortSession()
        // v0.75 (DEMO-REPLAY-01): 도착 전 중지 — 미완주 기록은 버린다(완료 기록만 저장)
        try { driveRecordingStore.cancelSession() } catch (_: Exception) {}
        navigationManager?.stopNavigation(announce)
        modeArbiter.onRealStopped()
        // v4.1: 교차로 통과 후 차선 보정 창 초기화
        lastSentStepManeuver = ""
        sendStep(NavigationStep("", "", 0.0, 0.0, 0.0, 0.0))
        sendRoute(emptyList(), 0.0, 0.0, "driving")
        arrivalSummaryText = ""
        arrivalEcoText = ""
        broadcast(ProtocolCodec.encodeStepsList(StepsListMessage(emptyList(), 0)))
        // v6.1 N-09: 종료 후 재연결 시 지난 주행의 경로·스텝이 재전송되지 않게 캐시 3종 초기화
        cachedStepsListMsg = null
        cachedRouteMsg = null
        cachedStepMsg = null
        cachedSummary = null
        broadcast(ProtocolCodec.encodeSummary(SummaryMessage(emptyList(), "driving", 0.0, 0.0)))
        // v2.22: 어린이보호구역·구간단속·주행 세션 상태도 함께 지운다.
        schoolZoneTracker.clear()
        limitDropCoachKey = ""
        schoolZoneDistM = -1
        schoolZoneName = ""
        inSchoolZone = false
        currentRoadClassKey = ""
        currentRoadNameResolved = ""
        sectionTracker.clear()
        sectionRemainingM = -1
        sectionLimitKmh = -1
        sectionAvgKmh = -1f
        // v3.9: 구간단속 음성·도로표지판·톨게이트·주차장/건물 가드 상태 초기화
        sectionAnnouncer.reset()
        // v4.6: 띵동~ 과속 경고음 — 안내가 끝나면 재생 중인 AudioTrack 을 바로 해제하고 쿨다운·예고 기록을 비운다
        try { speedAlertChime.releaseTrack() } catch (_: Exception) {}
        speedAlertGate.reset()
        cameraZoneSpeeding = false
        cameraAdvanceTracker.reset()
        roadSignTracker.reset()
        tollgateTracker.reset()
        indoorParkingGuard.reset()
        tollName = ""
        tollFareWon = -1
        tollDistM = -1
        tollFareSourceKey = ""
        mobileCameraNoticeUntilMs = 0L
        roadSignKind = ""
        roadSignText = ""
        roadSignDistM = -1
        // v5.0: 급커브·사고다발·다이내믹 줌·신호 배지 상태 초기화
        cautionTracker.reset()
        dynamicZoomTracker.reset()
        cautionKind = ""
        cautionText = ""
        cautionDistM = -1
        signalState = ""
        signalRemainSec = -1
        signalLabel = ""
        indoorParkingActive = false
        currentRouteResultForToll = null
        destinationName = ""
        destinationLat = 0.0
        destinationLng = 0.0
        driveStartMs = 0L
        lastRestReminderMs = 0L
        parkingSearched = false
        parkingDestKey = ""
        uiCallback?.onNavigationStopped()
        // v0.82 (#18): 안내 종료 → START_NOT_STICKY 로 동기화
        syncStickyState()
        // v3.4: 안내가 끝나면 기본(차량용 800ms) 위치 요청으로 돌린다.
        refreshLocationTuningIfNeeded()
        // v6.8 (A-05): 내비 종료 시 **자동 종료 설정과 무관하게** 음성 제보 일괄 업로드를 예약한다.
        // v0.77 (FEEDBACK-LOCAL-SYNC-01): 종료 시 로컬 스냅샷(제한속도·카메라·억제·과속진단)도 함께 적재
        scheduleFeedbackUploadOnExit()
        // v6.4 지시 4: 사용자가 안내를 종료(취소·중지)한 경우(announce=true) — 피드백 업로드 예약 후
        //   종료 음성을 마칠 때까지 잠시 뒤 안경·폰 앱을 자동 종료한다.
        if (announce) scheduleEndAutoExit("stopped", END_AUTO_EXIT_ANNOUNCE_GRACE_MS)
    }

    /**
     * v3.4: 도보 안내 여부가 바뀔 때만 위치 요청을 다시 등록한다.
     * 도보일 때는 PRIORITY_HIGH_ACCURACY · 600ms · GRANULARITY_FINE · WaitForAccurateLocation 으로
     * 더 촘촘하고 정확한 fix 를 받는다.
     */
    private fun refreshLocationTuningIfNeeded() {
        val walking = isWalkingGuidance
        if (walking == locationTunedForWalking) return
        locationTunedForWalking = walking
        if (!running || locationCallback == null) return
        try {
            restartLocationUpdates()
        } catch (e: Exception) {
            Log.w(TAG, "위치 요청 모드 갱신 실패: ${e.message}")
        }
    }

    // ── v2.25: 내비안내 테스트(가상 주행 체험) ──────────────────────────────

    /** 가상 체험이 돌고 있는지 (폰 버튼 `[테스트 중지]` 상태 표시용) */
    fun isDemoRunning(): Boolean = demoPlayer != null

    /**
     * **내비안내 테스트** 를 시작한다 — 실제 GPS 이동 없이 차량·대중교통·도보 시나리오를
     * [NavigationDemoPlayer] 로 재생한다. 안경이 연결돼 있으면 HUD 로도 같은 흐름이 흘러간다.
     *
     * v3.4: 실제 길안내 중에 눌러도 거부하지 않고 먼저 조용히 끝낸 뒤 바로 시작한다.
     *
     * @return 시작했으면 true.
     */
    fun startNavigationDemo(mode: TravelMode): Boolean {
        // v3.6: 실제 길안내·기존 가상 테스트를 완전히 정리한 뒤에만 가상 테스트를 시작한다.
        val plan = modeArbiter.planDemo()
        if (plan.stopReal || navigationManager?.isNavigating == true) {
            Log.i(TAG, "가상 체험 시작 전 실제 길안내 종료")
            stopNavigation(announce = false)
        }
        if (plan.stopDemo || isDemoRunning()) stopNavigationDemo(announce = false)
        val (lat0, lng0) = getLastLocation()
        val known = lastKnownSystemLocation()
        val (lat, lng) = DemoStartLocation.resolve(lat0, lng0, known?.first ?: 0.0, known?.second ?: 0.0)
        val player = NavigationDemoPlayer(mode, lat, lng,
            laneOverrideLookup = { qLat, qLng, key, tLat, tLng ->
                try { UserLaneOverridePrefs.get(applicationContext).find(qLat, qLng, key, tLat, tLng) }
                catch (_: Exception) { emptyList() }
            })
        return startDemoPlayer(player)
    }

    /**
     * v2.26: **목적지를 정한 가상 테스트** — 선택한 목적지까지 실제로 경로를 계산해
     * 그 폴리라인·실회전·정류장·전방 카메라·어린이보호구역을 25~35초 압축 타임라인으로 재생한다.
     *
     * 사용자 요청(2026-12-17): *"가상테스트도 목적지 정해서 할수 있게해줘"*
     *
     * @param chosen 대중교통 경로 선택 목록에서 고른 경로(있으면 다시 계산하지 않고 그대로 쓴다)
     * @return 시작을 접수했으면 true — 경로 계산·재생 시작은 백그라운드에서 이어진다.
     */
    fun startNavigationDemoTo(
        destLat: Double,
        destLng: Double,
        destName: String,
        mode: TravelMode,
        chosen: RouteResult? = null
    ): Boolean {
        // v3.4 → v3.6: 실제 길안내가 켜져 있어도 먼저 완전히 끝내고 가상 테스트만 시작한다.
        val plan = modeArbiter.planDemo()
        if (plan.stopReal || navigationManager?.isNavigating == true) {
            Log.i(TAG, "목적지 가상 테스트 전에 진행 중이던 실제 길안내 종료")
            stopNavigation(announce = false)
        }
        if (plan.stopDemo || isDemoRunning()) stopNavigationDemo(announce = false)
        val (lat0, lng0) = getLastLocation()
        val known = lastKnownSystemLocation()
        val (fromLat, fromLng) = DemoStartLocation.resolve(lat0, lng0, known?.first ?: 0.0, known?.second ?: 0.0)
        demoPrepareGen++
        val gen = demoPrepareGen
        Log.i(TAG, "목적지 가상 테스트 준비: $destName (${mode.key})")
        Thread {
            val route = try {
                chosen ?: RoutingEngine.getRoute(this, fromLat, fromLng, destLat, destLng, mode)
            } catch (e: Exception) {
                Log.w(TAG, "가상 테스트 경로 계산 실패: ${e.message}")
                null
            }
            val hazards = try {
                route?.let { collectRouteHazards(it) }.orEmpty()
            } catch (e: Exception) {
                Log.w(TAG, "가상 테스트 위험 요소 수집 실패: ${e.message}")
                emptyList()
            }
            // v0.84 (DEMO-SPEED-RESOLVER-2PASS-01): 사전 조회 pass — 플레이어 생성 전에 경로 주변 제한속도를 미리 채운다
            try { route?.let { prefetchDemoSpeedLimits(it) } } catch (_: Exception) {}
            mainHandler.post {
                if (gen != demoPrepareGen) return@post
                // v3.6: 준비 중에 실제 길안내가 시작됐으면 가상 테스트를 시작하지 않는다(상호 배제).
                if (!modeArbiter.canStartDemo || navigationManager?.isNavigating == true) return@post
                val player = if (route != null && route.waypoints.size >= 2) {
                    // v0.75 (DEMO-REPLAY-01): 이 경로의 실주행 기록이 있으면 기록된 속도·타이밍 그대로 재생한다
                    var replay: com.rokid.hud.shared.guide.ReplayTimeline? = null
                    try {
                        if (mode == TravelMode.DRIVING) {
                            val rec = driveRecordingStore.findReplayFor(route.waypoints)
                            if (rec != null) {
                                replay = driveRecordingStore.timelineFor(rec, route.waypoints)
                                if (replay != null) Log.i(TAG, "모의주행 실주행 기록 재생 — ${DriveRecordingPrefs.describe(rec)}")
                            }
                        }
                    } catch (_: Exception) { replay = null }
                    NavigationDemoPlayer.fromRoute(route, mode, fromLat, fromLng, destName, hazards, replay = replay,
                        limitResolver = { lat, lng, roadName, headingDeg, lanes -> demoResolvedSpeedLimit(lat, lng, roadName, headingDeg, lanes) },
                        laneOverrideLookup = { lat, lng, key, tLat, tLng ->
                            try { UserLaneOverridePrefs.get(applicationContext).find(lat, lng, key, tLat, tLng) }
                            catch (_: Exception) { emptyList() }
                        })
                } else {
                    // 경로를 못 구했으면(키 없음·네트워크 오류) 기본 시나리오로라도 체험한다.
                    if (destName.isNotBlank()) {
                        val why = if (mode == TravelMode.TRANSIT) "대중교통 경로를 못 찾아" else "경로를 못 찾아"
                        sendNotification("모의주행", "$why 기본 샘플 시나리오로 진행합니다", null)
                    }
                    NavigationDemoPlayer(mode, fromLat, fromLng,
                        laneOverrideLookup = { lat, lng, key, tLat, tLng ->
                            try { UserLaneOverridePrefs.get(applicationContext).find(lat, lng, key, tLat, tLng) }
                            catch (_: Exception) { emptyList() }
                        })
                }
                startDemoPlayer(player)
            }
        }.start()
        return true
    }

    /** 재생기(기본 시나리오 또는 실제 경로)를 안경·폰·음성에 연결해 돌린다. */
    private fun startDemoPlayer(player: NavigationDemoPlayer): Boolean {
        // v3.6: 실제 길안내가 살아 있으면 가상 테스트를 시작하지 않는다(레이스 방어).
        if (navigationManager?.isNavigating == true) {
            Log.i(TAG, "가상 테스트 시작 직전 실제 길안내 발견 — 조용히 종료")
            stopNavigation(announce = false)
        }
        demoPlayer = player
        demoStartedAtMs = System.currentTimeMillis()
        // v0.84 (DEMO-LANDMARK-VIRTUAL-COORD-01): 모의주행 시작 시 실GPS 기준 랜드마크 캐시를 비우고 가상 좌표로 재조회
        try {
            cachedLandmarks = null
            lastLandmarkLat = 0.0
            lastLandmarkLng = 0.0
            lastLandmarkAtMs = 0L
            demoArrivalPrefetched = false
            landmarkPrefetchPending = false
            demoSection = LongSectionNamePolicy.Active()
        } catch (_: Exception) {}
        modeArbiter.markDemoStarted()
        startEyeComfortSession()
        demoLastSegmentIndex = -1
        val mode = player.mode
        // 폰 음성 대화("목적지를 말씀하세요")가 떠 있으면 조용히 정리한다.
        voiceNavigator?.cancelSilent()
        // 안경에 가상 경로·요약을 먼저 보내 지도에 경로선이 그려지게 한다.
        val route = player.routeResult()
        sendRoute(route.waypoints, route.totalDistance, route.totalDuration, route.mode, PhoneNavMapPolicy.walkRangesOf(route), route.trafficRanges)
        sendDemoStepsList(player)
        sendSummary(route)
        // v6.4.1: 경로·목록을 보낸 직후 상태(guideActive=true·guideSeq)를 지금 한 번 밀어 둔다
        broadcastState(force = true)
        Log.i(TAG, "가상 체험 시작: ${mode.key} (${player.finishMs}ms, 실제경로=${player.isRouteBased})")
        uiCallback?.onDemoStarted(mode.key)
        demoHandler.removeCallbacks(demoTicker)
        demoHandler.post(demoTicker)
        // v0.82 (#18): 모의주행 시작 → START_STICKY 로 동기화
        syncStickyState()
        return true
    }

    /**
     * v2.26: 경로 주변의 실제 단속카메라·어린이보호구역을 **경로 거리(m)** 로 환산한다.
     * 내장 표준데이터 DB(경찰청 무인교통단속카메라·전국어린이보호구역)를 경로선을 따라
     * 약 60m 간격으로 훑어 가까운 것만 남긴다 — 지어낸 위험 요소는 쓰지 않는다.
     */
    private fun collectRouteHazards(route: RouteResult): List<RouteHazard> {
        val points = route.waypoints
        if (points.size < 2) return emptyList()
        val cum = DoubleArray(points.size)
        for (i in 1 until points.size) {
            cum[i] = cum[i - 1] + flatDistanceM(points[i - 1], points[i])
        }
        if (cum.last() <= 0.0) return emptyList()
        val stride = maxOf(1, points.size / 400)
        val cameras = LinkedHashMap<String, RouteHazard>()
        val zones = LinkedHashMap<String, RouteHazard>()
        var i = 0
        while (i < points.size) {
            val p = points[i]
            if (cameras.size < MAX_DEMO_CAMERAS) {
                // v0.83 (DEMO-SIGNAL-ONLY-CAM-FIX-01 · CAMERA-FORWARD-DIR-ONLY-01): 모의주행 카메라는
                //   ① 경로 진행방향 카메라만 안내한다.
                // v0.84 (DEMO-SIGNAL-CAM-PARITY-01): 신호전용 카메라도 실주행처럼 포함한다 — `cameraKind=SIGNAL_ONLY`,
                //   과속 제한·차임에서만 제외(NavigationDemoPlayer.hazardFor 가 speed enforcement 여부로 가름).
                val nearCams = cameraDb.getCamerasNear(p.latitude, p.longitude, 60.0)
                val routeBearing = routeBearingAt(points, i)
                for (c in nearCams) {
                    if (cameras.size >= MAX_DEMO_CAMERAS) break
                    if (routeBearing != null && !CameraForwardDirPolicy.isForward(c, p.latitude, p.longitude, routeBearing, nearCams)) continue
                    cameras.putIfAbsent(
                        c.key,
                        RouteHazard(
                            RouteHazard.KIND_CAMERA, cum[i], limitKmh = if (c.hasSpeedEnforcement) c.maxspeedKmh else -1,
                            cameraKind = com.rokid.hud.shared.guide.CameraKindPolicy.of(c.typeMask, c.sectionPos, c.isMobile)
                        )
                    )
                }
            }
            if (zones.size < MAX_DEMO_SCHOOL_ZONES) {
                for (z in schoolZoneDb.getZonesNear(p.latitude, p.longitude, 50.0)) {
                    if (zones.size >= MAX_DEMO_SCHOOL_ZONES) break
                    zones.putIfAbsent(
                        z.key,
                        RouteHazard(RouteHazard.KIND_SCHOOL_ZONE, cum[i], z.name, 30, z.radiusM)
                    )
                }
            }
            i += stride
        }
        return (cameras.values + zones.values).sortedBy { it.distAlongM }
    }

    /** v0.83: 경로 i번째 점의 진행 방위(도) — 앞쪽 12m 이상 떨어진 점까지의 방위. 모르면 null. */
    private fun routeBearingAt(points: List<Waypoint>, i: Int): Float? {
        if (points.size < 2 || i !in points.indices) return null
        val a = points[i]
        var j = i + 1
        while (j < points.size - 1 && flatDistanceM(a, points[j]) < 12.0) j++
        val b = points[j]
        if (flatDistanceM(a, b) < 0.5 && i > 0) {
            // 마지막 점 근처 — 직전 점에서 현재 점 방향
            val prev = points[i - 1]
            if (flatDistanceM(prev, a) >= 0.5) {
                return bearingDeg(prev.latitude, prev.longitude, a.latitude, a.longitude).toFloat()
            }
            return null
        }
        if (flatDistanceM(a, b) < 0.5) return null
        return bearingDeg(a.latitude, a.longitude, b.latitude, b.longitude).toFloat()
    }

    /** 두 좌표 사이 거리(m) — 짧은 구간 근사(위경도 평면 환산). */
    private fun flatDistanceM(a: Waypoint, b: Waypoint): Double {
        val dLat = (b.latitude - a.latitude) * 111_320.0
        val dLng = (b.longitude - a.longitude) * 111_320.0 *
            Math.cos(Math.toRadians((a.latitude + b.latitude) / 2.0))
        return Math.sqrt(dLat * dLat + dLng * dLng)
    }

    /**
     * 가상 체험을 즉시 멈춘다.
     * @param announce true 면 "길안내를 마칩니다." 를 읽는다(폰 버튼으로 중지). 음성 취소는
     *   [VoiceNavigator] 가 직접 읽으므로 false 로 부른다.
     * @return 멈출 체험이 있었으면 true
     */
    fun stopNavigationDemo(announce: Boolean = false): Boolean {
        if (demoPlayer == null) {
            modeArbiter.onDemoStopped()
            return false
        }
        demoPlayer = null
        demoPrepareGen++
        demoLastSegmentIndex = -1
        demoStartedAtMs = 0L
        // v0.84 (DEMO-LANDMARK-VIRTUAL-COORD-01): 모의주행 종료 후 실제 GPS 기준으로 다시 조회되게 초기화
        try { lastLandmarkLat = 0.0; lastLandmarkLng = 0.0; lastLandmarkAtMs = 0L; demoArrivalPrefetched = false; landmarkPrefetchPending = false } catch (_: Exception) {}
        demoHandler.removeCallbacks(demoTicker)
        modeArbiter.onDemoStopped()
        resetEyeComfortSession()
        lastSentStepManeuver = ""
        // 안경·폰의 안내 상태를 실제 중지와 똑같이 정리한다(경로를 비우면 안경이 "경로 안내를 종료했습니다").
        sendStep(NavigationStep("", "", 0.0, 0.0, 0.0, 0.0))
        sendRoute(emptyList(), 0.0, 0.0, "driving")
        broadcast(ProtocolCodec.encodeStepsList(StepsListMessage(emptyList(), 0)))
        // v6.1 N-09: 데모 종료도 재연결 시 옛 경로·스텝 캐시가 재전송되지 않게 비운다
        cachedStepsListMsg = null
        cachedRouteMsg = null
        cachedStepMsg = null
        cachedSummary = null
        broadcast(ProtocolCodec.encodeSummary(SummaryMessage(emptyList(), "driving", 0.0, 0.0)))
        // v6.4.1: 모의주행 중 guideActive=true 를 보냈으므로 종료를 안경에 알린다
        //   (안경이 '경로 수신 대기'·resync 반복에 머물지 않게 현재 위치 상태 1줄을 지금 보낸다)
        guideSeq++
        val endBase = currentStateMessage() ?: StateMessage(
            lastLat, lastLng, lastBearing, lastSpeed, lastAccuracy
        )
        broadcast(ProtocolCodec.encodeState(endBase.copy(guideActive = false, guideSeq = guideSeq)))
        if (announce) announceGuidance(GuidanceVoice.END_TEXT)
        uiCallback?.onNavigationStopped()
        // v0.82 (#18): 모의주행 종료 → sticky 상태 동기화
        syncStickyState()
        Log.i(TAG, "가상 체험 종료")
        return true
    }

    /**
     * v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 모의주행 도착 뒤 실주행과 같은 종료 시퀀스를 시작한다 —
     * 안내종료 문구·음성 완료 → 배너 → 안경 종료 → 폰 종료.
     * v0.87 (ARRIVAL-EXIT-REAL-ONLY-01): 모의주행은 앱을 닫지 않는다 — 이 함수는 더 이상 호출되지 않는다(실주행 전용).
     */
    private fun scheduleDemoArrivalExit() {
        // v0.87: 모의주행 자동 종료 금지 — 실주행 도착([executeArrivalImmediateExit])만 종료 시퀀스를 실행한다.
    }

    /** 250ms 마다 가상 체험 한 장면을 안경·폰에 흘려보낸다. */
    private val demoTicker = object : Runnable {
        override fun run() {
            val player = demoPlayer ?: return
            // v3.6: 레이스 방어 — 실제 길안내가 살아 있으면 가상 테스트 틱을 즉시 멈춘다(겹침 금지).
            if (navigationManager?.isNavigating == true) {
                Log.w(TAG, "가상 테스트 틱 중 실제 길안내 감지 — 데모 중지")
                stopNavigationDemo(announce = false)
                return
            }
            val elapsed = (System.currentTimeMillis() - demoStartedAtMs).toInt()
            val frame = player.frameAt(elapsed)
            val index = player.segmentIndexAt(elapsed)
            if (index != demoLastSegmentIndex) {
                demoLastSegmentIndex = index
                val seg = player.segments[index]
                // 1) 다음 안내 스텝(회전 지점·차선)을 안경에 — 도보 화살표·교차로 집중 지도 기준
                sendDemoStep(player, elapsed)
                // 2) 음성 — 도착은 폰 화면(onArrived)이 도착 안내를 읽으므로 여기서는 건너뛴다.
                if (seg.arrived) {
                    uiCallback?.onArrived()
                    // v6.0 P0-1: 모의주행 도착도 강제 자동 종료 없음(도착 화면 유지)
                } else {
                    seg.voice?.let { uiCallback?.onDemoVoice(it) }
                }
                // 3) 과속 경고음 — 티맵식 `삐-비-빅!`
                when (seg.chime) {
                    DemoChime.OVERSPEED_WARNING -> playOverspeedWarningChime()
                    DemoChime.OVERSPEED_NOTICE -> playOverspeedNoticeChime()
                    DemoChime.NONE -> {}
                }
                // 4) 폰 화면
                uiCallback?.onStepChanged(player.stepFor(elapsed))
                if (frame.transitStopInfo.isNotBlank()) {
                    uiCallback?.onTransitProgress(frame.transitStopInfo, null)
                }
                // v3.5: 대중교통 실시간 도착 HUD 글 — 폰 화면에도 같은 한 줄을 보여 준다.
                if (frame.transitArrivalText.isNotBlank()) {
                    uiCallback?.onTransitArrival(frame.transitArrivalText, null)
                }
            }
            // 안경 State — 위치·속도·제한속도·경고가 매 틱 갱신된다.
            // v0.83 (DEMO-STATE-COALESCE-01): 실주행과 같이 enqueueState 병합 + 300ms 스로틀 + 중복 제거(SPP 큐 적체 방지)
            val demoNowMs = System.currentTimeMillis()
            if (lastStateBroadcastMs == 0L || demoNowMs - lastStateBroadcastMs >= 300L) {
                val demoJson = ProtocolCodec.encodeState(demoStateMessage(frame))
                if (demoJson != lastEncodedState && enqueueState(demoJson) > 0) {
                    lastEncodedState = demoJson
                    lastStateBroadcastMs = demoNowMs
                }
            }
            if (frame.finished) {
                // v0.87 (ARRIVAL-EXIT-REAL-ONLY-01): **모의주행 도착은 앱을 닫지 않는다** — 안내 종료 음성만 읽고
                //   안경·폰 앱과 화면은 열어 둔다(자동 종료는 실주행 전 모드 도착에만).
                announceGuidance(GuidanceVoice.ARRIVAL_END_TEXT)
                stopNavigationDemo(announce = false)
                return
            }
            demoHandler.postDelayed(this, DEMO_TICK_MS)
        }
    }

    /**
     * v0.83 (DEMO-SIGNBOARD-HWY-ADMIN-01): 모의주행에도 고속도로 이정표(IC·JC·TG)를 싣는다 —
     * 남은 구간의 highwayGuide·instruction·roadName 에서 IC/JC/TG 언급을 뽑아 거리순으로 [HighwaySignboardPolicy] 로 인코딩한다.
     */
    private fun demoHighwayAheads(player: NavigationDemoPlayer?, frame: DemoFrame): String {
        return try {
            if (player == null) return ""
            val segs = player.segments
            val idx = segs.indexOfFirst { it.startMs <= frame.elapsedMs && frame.elapsedMs < it.endMs }.let { if (it < 0) segs.lastIndex else it }
            if (idx < 0) return ""
            val out = ArrayList<com.rokid.hud.shared.guide.HighwayAheadItem>()
            var acc = frame.distToNextStep.coerceAtLeast(0.0)
            for (i in idx until segs.size) {
                val s = segs[i]
                if (i > idx) acc += s.distStartM.coerceAtLeast(0.0)
                val mention = listOf(s.highwayGuide, s.highwayGuideKind, s.instruction, s.roadName)
                    .asSequence().mapNotNull { com.rokid.hud.shared.guide.HighwaySignboardPolicy.parseMention(it) }.firstOrNull()
                if (mention != null && acc <= com.rokid.hud.shared.guide.HighwaySignboardPolicy.MAX_DIST_M) {
                    out.add(com.rokid.hud.shared.guide.HighwayAheadItem(mention.first, mention.second, acc.roundToInt()))
                }
                if (out.size >= 12) break
            }
            com.rokid.hud.shared.guide.HighwaySignboardPolicy.encode(com.rokid.hud.shared.guide.HighwaySignboardPolicy.sanitize(out))
        } catch (_: Exception) {
            ""
        }
    }

    /** v0.83 (DEMO-SIGNBOARD-HWY-ADMIN-01): 모의주행용 도로 이정표지판 인코딩 — 접근 중일 때만. */
    private fun demoSignBoard(frame: DemoFrame): String {
        return try {
            // v0.92 (OPT-06 DEMO-SIGNBOARD-PARITY-01): 다다음 회전 거리(`gap`)로 바꿔치우던 분기를 제거 —
            //   실주행과 같이 지금 스텝의 방향·남은 거리(`frame.maneuver`·`frame.distToNextStep`)로 만든다.
            val maneuver = frame.maneuver
            val dist = frame.distToNextStep
            // v0.87 (DEMO-SIGNBOARD-OSM-PARITY-01): 실주행과 같은 OSM 차선·방면·ref 배선 — **이미 캐시된 값만** 읽는다
            //   (모의주행 중 추가 네트워크 호출 0 — 오프라인·결정적 동작. GPS 프리페치가 채운 캐시만 활용한다).
            val player = demoPlayer
            val turn = player?.turnPointAt(frame.elapsedMs)
            val info = turn?.let { TurnLandmarkClient.cached(it.latitude, it.longitude) }
            val side = frame.highwayGuideSide
            if (!com.rokid.hud.shared.guide.SignBoardPolicy.approaching(maneuver, dist, frame.speedKmh.toDouble(), side)) return ""
            val landmark = frame.landmark.ifBlank { info?.landmark.orEmpty() }
            val board = com.rokid.hud.shared.guide.SignBoardPolicy.build(
                maneuver = maneuver,
                instruction = frame.instruction,
                landmark = landmark,
                roadName = frame.roadName,
                turnLanesRaw = info?.turnLanesRaw.orEmpty(),
                destinationLanesRaw = info?.destinationLanesRaw.orEmpty(),
                destinationTag = info?.destinationTag.orEmpty(),
                distM = dist,
                speedKmh = frame.speedKmh.toDouble(),
                highwayGuideSide = side,
                // v0.92 (#3): 회전 지점 좌표로 행정명칭 현행화 가드
                lat = turn?.latitude ?: Double.NaN,
                lng = turn?.longitude ?: Double.NaN
            ) ?: return ""
            com.rokid.hud.shared.guide.SignBoardPolicy.encode(board)
        } catch (_: Exception) {
            ""
        }
    }

    /** 가상 체험용 State 메시지 — 실제 위치 대신 재생기 좌표를 쓴다. */
    private fun demoStateMessage(frame: DemoFrame): StateMessage {
        val player = demoPlayer
        val pos = player?.positionAt(frame.elapsedMs) ?: com.rokid.hud.shared.protocol.Waypoint(0.0, 0.0)
        val turn = player?.turnPointAt(frame.elapsedMs)
        val demoDriving = frame.mode.key == TravelMode.DRIVING.key
        // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 모의주행도 캐시된 OSM ref 만 싣는다(추가 호출 0, 실주행과 동일 규칙)
        val demoRoadRef = if (demoDriving) {
            turn?.let { TurnLandmarkClient.cached(it.latitude, it.longitude)?.ref }.orEmpty()
        } else ""
        val demoHeading = player?.headingAt(frame.elapsedMs) ?: 0f
        demoHeadingDeg = demoHeading
        // v5.0: 모의주행 확장 — 신호등 배지 · 자동 확대 · 주의 배지 · 확장 안내 스위치
        val v5On = v5ExtrasOn()
        val demoSignalOn = signalDisplayOn()
        val demoZoomTarget = v5On && demoDriving && DynamicZoomPolicy.isZoomTarget(
            frame.distToNextStep, frame.maneuver, frame.instruction, frame.structureKind
        )
        val demoZoom = if (v5On) {
            dynamicZoomTracker.update(demoZoomTarget, System.currentTimeMillis())
        } else {
            dynamicZoomTracker.reset()
            0f
        }
        lastStructureKind = frame.structureKind
        lastStructureName = frame.structureName
        // v0.82 (#6): 진행 방향 뒤쪽 알림은 표시하지 않는다(방향 필터) — 방위 기준
        val demoAlert = if (demoDriving) roadAlertStore.ahead(pos.latitude, pos.longitude, headingDeg = demoHeading) else null
        // v0.82 (#1 ROAD-ALERT-FIXED-CAM-TOP-TEXT-FIX-01): roadAlertStore 의 단속카메라는 상단 글자 칩에서 막고
        //   하단 카메라 그림 칩(cameraDistM/cameraKind/cameraIsMobile)으로 승계한다(공사중 등에 가려져도 따로 조회).
        val demoAlertIsCamera = demoAlert?.first?.kind in RoadAlertStore.CAMERA_KINDS
        val alertCamera = if (demoDriving) roadAlertStore.nearestCameraAhead(pos.latitude, pos.longitude, demoHeading) else null
        val alertCamKind = alertCamera?.first?.kind.orEmpty()
        val alertCamMask = when (alertCamKind) {
            "fixed_camera" -> SpeedCamera.TYPE_SPEED
            "signal_camera" -> SpeedCamera.TYPE_SIGNAL
            "signal_speed_camera" -> SpeedCamera.TYPE_SPEED or SpeedCamera.TYPE_SIGNAL
            "mobile_camera" -> SpeedCamera.TYPE_SPEED
            else -> 0
        }
        val demoCamDist = if (alertCamera != null) alertCamera.second else frame.cameraDistM
        val demoCamKind = when {
            alertCamera != null -> com.rokid.hud.shared.guide.CameraKindPolicy.of(alertCamMask, 0, alertCamKind == "mobile_camera")
            frame.cameraDistM >= 0 -> frame.cameraKind.ifBlank { com.rokid.hud.shared.guide.CameraKindPolicy.SPEED }
            else -> ""
        }
        val demoCamMobile = if (alertCamera != null) alertCamKind == "mobile_camera" else frame.cameraIsMobile
        // v0.82 (#3 DEMO-REAL-GUIDE-PARITY-01): 실제 길안내와 같은 다음 회전 예고·도로 구분·구조물·고속도로 안내·확대 강도를 싣는다
        val demoTurn = player?.nextTurnPreview(frame.elapsedMs) ?: ("" to -1)
        val nextTurnManeuver = if (demoDriving) demoTurn.first else ""
        val nextTurnDistM = if (demoDriving) demoTurn.second else -1
        // v0.89 (#6): 다음 회전 안내문 — ramp/fork 좌우 판독·2연속 분기 라벨
        val nextTurnInstruction = if (demoDriving) player?.nextTurnInstruction(frame.elapsedMs).orEmpty() else ""
        val demoRoadClass = if (demoDriving && frame.roadName.isNotBlank())
            (HighwayClassifier.fromRoadName(frame.roadName) ?: RoadClass.GENERAL).key else ""
        val junctionZoomNow = if (demoDriving) com.rokid.hud.shared.guide.JunctionAutoZoomPolicy.zoomLevel(
            frame.distToNextStep, frame.maneuver, frame.instruction, frame.speedKmh
        ) else 0f
        val demoHighway = demoDriving && com.rokid.hud.shared.guide.DoubleJctPolicy.isHighwayContext(
            demoRoadClass, frame.roadName, frame.highwayGuide, frame.highwayGuideKind
        )
        val doubleJctEncoded = if (demoDriving) com.rokid.hud.shared.guide.DoubleJctPolicy.encode(
            com.rokid.hud.shared.guide.DoubleJctPolicy.build(
                highway = demoHighway,
                // v0.90 (S2-N02): 실주행과 같이 고속 분기 좌/우(highwayGuideSide)를 firstManeuver 에 합친다
                firstManeuver = (frame.maneuver + " " + frame.highwayGuideSide).trim(),
                firstDistM = frame.distToNextStep,
                firstInstruction = frame.instruction,
                secondManeuver = nextTurnManeuver,
                secondInstruction = nextTurnInstruction,
                gapM = nextTurnDistM.toDouble()
            )
        ) else ""
        val confusingDemo = if (demoDriving) StateBuilderParityPolicy.confusingFork(
            highway = demoHighway,
            structureKind = frame.structureKind, underpass = frame.underpass, highwayEntry = frame.highwayEntry,
            instruction = frame.instruction, rawManeuver = frame.maneuver,
            highwaySide = frame.highwayGuideSide,
            nextManeuver = nextTurnManeuver, nextGapM = nextTurnDistM.toDouble(),
            nextInstruction = nextTurnInstruction
        ) else null
        // v0.83 (DEMO-OSM-STRUCTURE-01): 모의주행에도 OSM 구조물 판정(RoadFeatureClient 캐시)을 연계한다 —
        // v0.87 (DEMO-STRUCTURE-ROUTE-ONLY-01): **주변 60m OSM 구조물 폴백 제거** — 실주행과 동일하게
        //   현재 안내 중인 경로 스텝(frame.structureKind·underpass·이름)만 표시한다(진행 방향 무관 옆 구조물 혼입 차단).
        var demoUnderpass = if (demoDriving) frame.underpass else ""
        var demoUnderpassName = if (demoDriving) frame.underpassName else ""
        var demoStructureKind = frame.structureKind
        var demoStructureName = frame.structureName
        // v0.84 (LONG-SECTION-NAME-PERSIST-01): 모의주행도 진입한 긴 구간 이름을 진출까지 유지
        if (demoDriving) {
            val detKind = when {
                demoStructureKind.isNotBlank() -> demoStructureKind
                demoUnderpass.isNotBlank() -> "underpass"
                else -> ""
            }
            val detName = if (detKind == "underpass") demoUnderpassName else demoStructureName
            // v0.87 (TUNNEL-PERSIST-EXIT-FIX-01): 모의주행은 구간이 바뀌어 구조물이 사라지면 **즉시** 진출 처리
            val exitNow = demoSection.active && detKind.isBlank()
            demoSection = LongSectionNamePolicy.update(demoSection, detKind, detName, frame.roadName, System.currentTimeMillis(), true, exitNow)
            if (demoSection.active) {
                if (demoSection.kind == "underpass") {
                    if (demoUnderpass.isBlank()) demoUnderpass = "enter"
                    if (demoUnderpassName.isBlank()) demoUnderpassName = demoSection.name
                } else {
                    if (demoStructureKind.isBlank()) demoStructureKind = demoSection.kind
                    if (demoStructureName.isBlank() || demoStructureKind == demoSection.kind) demoStructureName = demoSection.name.ifBlank { demoStructureName }
                }
            }
        } else {
            demoSection = LongSectionNamePolicy.Active()
        }
        // v0.89 (#12 DEMO-PARITY-TOLL-UNDERPASS-TRANSIT-01): 모의주행에도 경로 스텝의 톨게이트 필드를 싣는다
        var demoTollName = ""
        var demoTollDist = -1
        var demoTollFare = -1
        var demoTollSource = ""
        if (demoDriving) {
            val routeForToll = try { player?.routeResult() } catch (_: Exception) { null }
            val gates = LinkedHashMap<String, TollGate>()
            for (g in TollgateRouteSupport.gatesFromRoute(routeForToll)) gates[g.key] = g
            // v0.99 (#6): 모의주행(기본·fromRoute)에도 공식 영업소 인덱스 좌표를 같은 규칙으로 보강
            try {
                ensureBundledIndexes()
                for (h in com.rokid.hud.shared.guide.HighwayTollgateIndex.nearby(pos.latitude, pos.longitude, 500.0)) {
                    val g = TollGate("ex/${h.code}", TollFarePolicy.normalizeGateName(h.displayName), h.lat, h.lng)
                    gates.putIfAbsent(g.key, g)
                }
            } catch (_: Exception) {}
            var bestGate: TollGate? = null
            var bestGateD = Double.MAX_VALUE
            for (g in gates.values) {
                val d = haversineM(pos.latitude, pos.longitude, g.lat, g.lng)
                if (d <= 500.0 && d < bestGateD) { bestGateD = d; bestGate = g }
            }
            if (bestGate != null) {
                demoTollName = bestGate.name
                demoTollDist = bestGateD.roundToInt().coerceAtLeast(1)
                val vehicle = try { VehicleClassStore.load(applicationContext) } catch (_: Exception) { VehicleClass.DEFAULT }
                val src = TollgateRouteSupport.fareSource(routeForToll)
                val fare = TollFarePolicy.discountedWon(TollgateRouteSupport.baseFareWon(routeForToll), vehicle)
                if (fare > 0) { demoTollFare = fare; demoTollSource = src.key }
            }
        }
        // v0.99 (#4·#7): 모의주행(기본·fromRoute)도 실주행과 같은 함수로 같은 좌표의 표지 상태를 싣는다
        //   (OSM traffic_calming·기존 표지 + 어린이보호구역 + 표준노드링크 회전제한 보조 경고)
        var demoRoadSignKind = ""
        var demoRoadSignText = ""
        var demoRoadSignDistM = -1
        if (demoDriving) {
            try {
                val demoSuppressSchool = SchoolZoneHighwayGuard.suppress(
                    demoRoadClass, frame.roadName, -1, frame.speedLimitKmh
                )
                val demoFeatures = buildRoadSignFeatures(
                    pos.latitude, pos.longitude, demoSuppressSchool,
                    nextTurnManeuver.ifBlank { frame.maneuver }, refresh = false
                )
                val disp = roadSignDisplay(demoFeatures, pos.latitude, pos.longitude, demoHeading)
                demoRoadSignKind = disp.first
                demoRoadSignText = disp.second
                demoRoadSignDistM = disp.third
            } catch (_: Exception) {}
        }
        return WalkGuidanceFilter.suppressVehicleOnly(StateMessage(
            latitude = pos.latitude,
            longitude = pos.longitude,
            // v2.26: 경로선을 따라가는 진행 방위 — 안경 지도가 실제 주행처럼 돌아가고
            //        자차 화살표도 그 위에서 좌·우회전 방향으로 꺾인다.
            bearing = demoHeading,
            speed = frame.speedKmh / 3.6f,
            accuracy = 5f,
            speedLimitKmh = frame.speedLimitKmh,
            distToNextStep = frame.distToNextStep,
            overSpeed = frame.overSpeed(overspeedToleranceKmh()),
            transitStopInfo = frame.transitStopInfo,
            travelMode = frame.mode.key,
            gpsQuality = "good",
            cameraDistM = demoCamDist,
            cameraLimitKmh = frame.cameraLimitKmh,
            sectionRemainingM = -1,
            sectionAvgKmh = -1f,
            schoolZoneDistM = frame.schoolZoneDistM,
            schoolZoneName = frame.schoolZoneName,
            inSchoolZone = frame.inSchoolZone,
            turnLat = turn?.latitude ?: 0.0,
            turnLng = turn?.longitude ?: 0.0,
            roadClass = demoRoadClass,
            roadName = frame.roadName,
            laneTurns = frame.laneTurns,
            underpass = if (demoDriving) demoUnderpass else "",
            underpassName = if (demoDriving) demoUnderpassName else "",
            highwayEntry = if (demoDriving) frame.highwayEntry else "",
            structureKind = demoStructureKind,
            structureName = demoStructureName,
            // v3.0: 도착까지 남은 예상 시간(분) — v0.82 (#2): 경로 예상 시간 × 남은 진행 비율
            etaMinutes = player?.remainingEtaMinutes(frame.elapsedMs) ?: -1,
            nextTurnManeuver = nextTurnManeuver,
            nextTurnDistM = nextTurnDistM,
            // v0.92 (#2): 다다음 회전 안내문 — 안경 2단 `이어서 ○○` 표지·연속 분기 도식 좌우 판독
            nextTurnInstruction = nextTurnInstruction,
            // v0.90 (S2-N02): 실주행과 같은 규칙 — 회전교차로·유턴·램프/분기·간격 ≤80m 이면 주의요망
            nextTurnCaution = confusingDemo != null ||
                com.rokid.hud.phone.NextTurnPreviewPolicy.isCaution(nextTurnManeuver, nextTurnDistM.toDouble()),
            locationLabel = if (demoDriving) computeLocationLabel(pos.latitude, pos.longitude, demoRoadClass, frame.roadName,
                player?.highwayGuideAt(frame.elapsedMs), demo = true) else "",
            originDetail = originDetail,
            destDetail = destDetail,
            originOutline = "",
            destOutline = "",
            nearbyOutline = nearbyOutlineFor(pos.latitude, pos.longitude, true),
            // v3.5: 하단 3분할 왼쪽 아이콘 모드·대중교통 실시간 도착 HUD 한 줄
            iconMode = frame.iconMode,
            transitArrivalText = frame.transitArrivalText,
            cameraIsMobile = demoCamMobile,
            tollName = demoTollName,
            tollFareWon = demoTollFare,
            tollDistM = demoTollDist,
            roadSignKind = demoRoadSignKind,
            roadSignText = demoRoadSignText,
            roadSignDistM = demoRoadSignDistM,
            indoorParking = false,
            // v0.80 (REMAINING-KM-DISPLAY-01): 모의주행도 목적지까지 남은 거리를 상시 표시
            destName = destinationName,
            remainingDestDistM = demoRemainingDestDistM(frame),
            // v5.0: 모의주행에서도 신호등 배지 · 자동 확대 · 터널 아치 · 주의 배지 · 차선 분기 그림을 시험한다.
            signalState = if (demoSignalOn) frame.signalState else "",
            signalRemainSec = if (demoSignalOn) frame.signalRemainSec else -1,
            signalLabel = if (demoSignalOn) frame.signalLabel else "",
            dynamicZoom = demoZoom,
            junctionZoom = junctionZoomNow,
            cameraKind = demoCamKind,
            mapOnRight = mapOnRightNow(),
            // v0.93 (#2): 하단 전용 원근 3차선 자동 전환 설정(기본 ON) — 3경로(모의주행) 공통
            perspectiveLaneAuto = perspectiveLaneAutoNow(),
            // v0.95 (#14 V95-LANE-DESTINATIONS-WIRING-01): OSM destination:lanes 캐시(실제 데이터)만 3칸 창으로 실어 보낸다
            laneDestinations = if (demoDriving) com.rokid.hud.shared.guide.LaneDestinationPolicy.encode(
                turn?.let { TurnLandmarkClient.cached(it.latitude, it.longitude)?.destinationLanesRaw }, frame.laneOffset
            ) else "",
            cautionKind = frame.cautionKind,
            cautionText = frame.cautionText,
            cautionDistM = frame.cautionDistM,
            v5ExtrasEnabled = v5On,
            // v5.2 (#14): 모의주행에서도 교차로 안내 방향 통일 — 3분할 중앙·AR·차선폭이 같은 방향을 본다
            // v0.92 (OPT-10 DEMO-STATE-MANEUVER-GATE-01): 실주행과 같이 속도 탄력 게이트를 거친 값으로 보낸다
            stateManeuver = if (demoDriving) com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay(
                frame.maneuver, frame.distToNextStep, frame.speedKmh.toDouble()
            ) else "",
            rawManeuver = if (demoDriving) frame.maneuver else "",
            // v5.2 (#13): 모의주행 중에도 등록한 도로 알림(공사중 그림) 표출 — 카메라 종류는 하단 카메라 칩으로 승계
            roadAlertKind = if (demoDriving && !demoAlertIsCamera) demoAlert?.first?.kind.orEmpty() else "",
            roadAlertText = if (demoDriving && !demoAlertIsCamera) demoAlert?.first?.text.orEmpty() else "",
            roadAlertDistM = if (demoDriving && !demoAlertIsCamera) (demoAlert?.second ?: -1) else -1,
            phoneBatteryPct = phoneBatteryPct(),
            signalEstimated = false,
            signalSource = if (demoSignalOn && frame.signalState.isNotBlank()) "demo" else "",
            transitBoardText = frame.transitBoardText,
            highwayGuide = if (demoDriving) frame.highwayGuide else "",
            highwayGuideKind = if (demoDriving) frame.highwayGuideKind else "",
            highwayGuideSide = if (demoDriving) frame.highwayGuideSide else "",
            // v6.4.1: 모의주행도 '길안내 중'으로 알리고 세대 번호를 실어 보낸다 — 안경의
            //   3상태(폰 대기 중/경로 수신 대기)·resync 판정이 실제 안내와 같게 동작한다.
            guideSeq = guideSeq,
            guideActive = true,
            // v0.70 (P1-1): 세 번째 빌더(모의주행)도 나머지 빌더와 같은 필드 집합을 싣는다(StateBuilderGoldenTest)
            arrivalSummary = arrivalSummaryText,
            arrivalEco = arrivalEcoText,
            alightAlert = frame.alightAlert,
            mobileCameraNotice = false,
            tollFareSource = demoTollSource,
            highwayAheads = if (demoDriving) demoHighwayAheads(player, frame) else "",
            restAreaName = restAreaName,
            restAreaDistM = restAreaDistM,
            restAreaText = restAreaText,
            signBoard = if (demoDriving) demoSignBoard(frame) else "",
            eyeMode = eyeModeNow(),
            eyeBadge = eyeBadgeNow(),
            // v0.73: 모의주행 차선 자료는 시나리오가 정한 값이므로 검증된 자료로 본다
            lanePublic = frame.laneTurns.isNotBlank(),
            // v0.84 (DEMO-LANE-OFFSET-01): 모의주행도 실주행과 같은 차선 절단 offset 을 싣는다
            laneOffset = frame.laneOffset,
            headingUpMap = headingUpNow(),
            batteryBottom = batteryBottomNow(),
            // v0.83 (DEMO-VIAPOINTS-CLEAN-01): 모의주행 viaPoints 에 현재 도로명을 채우지 않는다(실주행 스텝 이름 규칙과 통일)
            viaPoints = "",
            // v0.76: 회전 완료 뒤 지난 안내 제거 · 대중교통 지도 아이콘 · 승차 수단 아이콘
            turnCleared = frame.turnCleared,
            // v0.90 (W-08): 모의주행(기본·fromRoute)도 실주행처럼 회전 통과 후 다음 회전 탄력 예고를 싣는다
            turnAheadManeuver = if (demoDriving) frame.turnAheadManeuver else "",
            turnAheadDistM = if (demoDriving) frame.turnAheadDistM else -1,
            turnAheadInstruction = if (demoDriving) frame.turnAheadInstruction else "",
            // v0.78: 모의주행 회전교차로 출구 번호(있으면) — 출구 도식 시험용
            roundaboutExit = if (demoDriving) com.rokid.hud.shared.guide.RoundaboutPolicy.exitNumber(frame.instruction) ?: -1 else -1,
            // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 모의주행 노선번호(OSM ref) — 없으면 방패 생략
            roadRef = demoRoadRef,
            doubleJct = doubleJctEncoded,
            gpsEstimate = false,
            transitPois = com.rokid.hud.shared.guide.TransitMapIconPolicy.encode(
                player?.transitPoisAt(frame.elapsedMs).orEmpty()
            ),
            transitVehicle = frame.transitVehicle,
            // v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 모의주행도 슬라이딩 정류장 타임라인 자료를 싣는다
            transitStops = frame.transitStops
        ))
    }

    /** v0.80 (REMAINING-KM-DISPLAY-01): 모의주행 중 목적지까지 남은 거리(m) — 경로 끝점 기준. 모르면 -1. */
    private fun demoRemainingDestDistM(frame: DemoFrame): Int {
        val player = demoPlayer ?: return -1
        if (frame.arrived) return 0
        val pos = try { player.positionAt(frame.elapsedMs) } catch (_: Exception) { return -1 }
        val dest = try { player.routeResult().waypoints.lastOrNull() } catch (_: Exception) { null } ?: return -1
        if (pos.latitude == 0.0 && pos.longitude == 0.0) return -1
        return haversineM(pos.latitude, pos.longitude, dest.latitude, dest.longitude).roundToInt().coerceAtLeast(0)
    }

    /** v0.80 (TRIPLE-MAP-POS-TOGGLE-01): 하단 3분할 지도 위치 설정(가운데=false · 오른쪽=true) — 짧은 캐시로 틱마다 읽는다. */
    private fun mapOnRightNow(): Boolean = try {
        TripleMapPosSetting.loadCached(applicationContext)
    } catch (_: Exception) { TripleMapPosSetting.DEFAULT_ON_RIGHT }

    /** v0.83 (MAP-HEADING-UP-TOGGLE-01): 안내방향 위쪽 지도회전(기본 ON) — OFF 면 지도고정(북쪽 위). */
    private fun headingUpNow(): Boolean = try {
        HeadingUpSetting.loadCached(applicationContext)
    } catch (_: Exception) { HeadingUpSetting.DEFAULT_ON }

    /** v0.84 (HUD-BATTERY-BACK-TOP-01): 배터리 위치 하단(3분할 우측 상단) 설정 — 기본 false(화면 맨 상단). */
    private fun batteryBottomNow(): Boolean = try {
        HudBatteryPosSetting.loadCached(applicationContext)
    } catch (_: Exception) { HudBatteryPosSetting.DEFAULT_BOTTOM }

    /** v0.93 (#2 BOTTOM-ONLY-PERSPECTIVE-LANE-01): 하단 원근 3차선 자동 전환 설정 — 기본 true(자동). */
    private fun perspectiveLaneAutoNow(): Boolean = try {
        PerspectiveLaneSetting.loadCached(applicationContext)
    } catch (_: Exception) { PerspectiveLaneSetting.DEFAULT_AUTO }

    /** v0.83 (MAP-SUBWAY-GOV-ICON-01): 폰 지도에 작은 아이콘+이름으로 표시할 주요 지점(지하철역·관공서·랜드마크). */
    fun landmarkPoisNow(): List<com.rokid.hud.shared.protocol.LandmarkItem> =
        try { cachedLandmarks?.items.orEmpty() } catch (_: Exception) { emptyList() }

    /** v0.76 (TRANSIT-MAP-ICON-01): 지도(안경·폰)에 표시할 주변 정류장·역 — 모의주행이면 재생기 정류장. */
    fun transitMapPoisNow(): List<com.rokid.hud.shared.guide.TransitMapPoi> {
        val demo = demoPlayer
        if (demo != null) return try {
            demo.transitPoisAt((System.currentTimeMillis() - demoStartedAtMs).toInt().coerceAtLeast(0))
        } catch (_: Exception) { emptyList() }
        val pos = navigationManager?.displayState()
        val lat = pos?.lat ?: lastLat
        val lng = pos?.lng ?: lastLng
        return try { navigationManager?.transitMapPois(lat, lng).orEmpty() } catch (_: Exception) { emptyList() }
    }

    /**
     * v0.76 (MYCAR-ARROW-HEADING-01): 폰 지도 내 위치 화살표용 진행 방향 — 경로 접선(길안내 방향) 우선, 정차 중 직전 방향 유지.
     * v0.84 (HEADING-UP-OFF-ARROW-FIX-01): [mapBearingDeg] 는 지도 회전각(Heading-Up OFF 면 0), [gpsBearingDeg] 는
     *   실제 진행 방위(실제 mapBearingDeg)를 따로 받는다 — 지도고정 시 비안내·이탈에서 화살표가 북쪽으로 고정되던 버그 수정.
     */
    fun selfArrowHeadingDeg(mapBearingDeg: Float, prevHoldDeg: Double, gpsBearingDeg: Float = mapBearingDeg): Double {
        val demo = demoPlayer
        if (demo != null) {
            return try {
                val elapsed = (System.currentTimeMillis() - demoStartedAtMs).toInt().coerceAtLeast(0)
                val pos = demo.positionAt(elapsed)
                val speed = demo.frameAt(elapsed).speedKmh / 3.6f
                val tangent = com.rokid.hud.shared.guide.MyCarArrowPolicy.routeTangentHeadingDeg(
                    demo.routeResult().waypoints, pos.latitude, pos.longitude
                )
                com.rokid.hud.shared.guide.MyCarArrowPolicy.travelHeadingDeg(
                    tangent, gpsBearingDeg.toDouble(), speed, prevHoldDeg
                )
            } catch (_: Exception) { gpsBearingDeg.toDouble() }
        }
        val nav = navigationManager
        val pos = nav?.displayState()
        val lat = pos?.lat ?: lastLat
        val lng = pos?.lng ?: lastLng
        val tangent = if (nav?.isNavigating == true) {
            // v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 직전 방향(prevHoldDeg)과 이어지는 구간만 골라 IC 램프에서 180° 반전 방지
            com.rokid.hud.shared.guide.MyCarArrowPolicy.routeTangentHeadingDeg(nav.routePoints, lat, lng, prevHoldDeg)
        } else null
        return com.rokid.hud.shared.guide.MyCarArrowPolicy.travelHeadingDeg(
            tangent, gpsBearingDeg.toDouble(), lastSpeed, prevHoldDeg
        )
    }

    /** v0.76 (TRANSIT-BOARD-ICON-01): 지금 승차 중인 대중교통 수단 — `bus` | `subway` | `train` | "". */
    fun transitVehicleNow(): String {
        val demo = demoPlayer
        if (demo != null) return try {
            demo.frameAt((System.currentTimeMillis() - demoStartedAtMs).toInt().coerceAtLeast(0)).transitVehicle
        } catch (_: Exception) { "" }
        return navigationManager?.currentTransitVehicle.orEmpty()
    }

    /** 가상 체험 스텝을 안경에 보낸다(다음 회전 정보 포함). */
    private fun sendDemoStep(player: NavigationDemoPlayer, elapsedMs: Int) {
        val step = player.stepFor(elapsedMs)
        val nextKey = player.segments.getOrNull(player.segmentIndexAt(elapsedMs) + 1)
        val msg = StepMessage(
            instruction = step.instruction,
            maneuver = step.maneuver,
            distance = step.distance,
            transitType = step.transitType,
            transitLine = step.transitLine,
            boardStop = step.boardStop,
            alightStop = step.alightStop,
            stopCount = step.stopCount,
            landmark = step.landmark,
            nextManeuver = nextKey?.maneuver ?: "",
            nextInstruction = nextKey?.instruction ?: ""
        )
        // v6.4.1: 실제 sendStep 과 똑같이 캐시·세대 번호·진단값을 갱신한다.
        //   (이 갱신이 없어 재연결·resync 때 모의주행 안내가 안경에 뜨지 않았다)
        cachedStepMsg = msg
        guideSeq++
        lastStepSentAtMs = System.currentTimeMillis()
        lastStepInstrLen = msg.instruction.length
        val sent = broadcast(ProtocolCodec.encodeStep(msg))
        Log.i(TAG, "sendDemoStep instr=${msg.instruction.length}자 maneuver=${msg.maneuver} clients=$sent gseq=$guideSeq")
    }

    /** 가상 체험 전체 스텝 목록(안경 `다음 안내` 목록·폰 단계 목록용). */
    private fun sendDemoStepsList(player: NavigationDemoPlayer) {
        val infos = player.segments.map {
            StepInfo(it.instruction, it.maneuver, it.distStartM,
                transitLine = if (it.transitStopInfo.isNotBlank()) "72" else "",
                landmark = if (player.mode == TravelMode.DRIVING) "만수사거리" else "")
        }
        val listMsg = StepsListMessage(infos, 0)
        // v6.4.1: 재연결·resync 복원용 캐시·세대 번호 갱신
        cachedStepsListMsg = listMsg
        guideSeq++
        broadcast(ProtocolCodec.encodeStepsList(listMsg))
    }

    /**
     * 현재 위치 — 가상 체험 중에는 **재생기 위치**를 돌려줘 폰 지도도 체험을 따라간다.
     */
    fun getLastLocation(): Pair<Double, Double> {
        demoPlayer?.let { player ->
            val elapsed = (System.currentTimeMillis() - demoStartedAtMs).toInt()
            val pos = player.positionAt(elapsed)
            return Pair(pos.latitude, pos.longitude)
        }
        return Pair(lastLat, lastLng)
    }

    /** 가상 체험 경로선(폰 지도용) — 체험 중이 아니면 빈 목록. */
    fun demoRouteWaypoints(): List<com.rokid.hud.shared.protocol.Waypoint> =
        demoPlayer?.routeResult()?.waypoints.orEmpty()

    /** v3.8: 가상 체험 경로 결과(모드·스텝 포함) — 폰 지도 점선/실선 구분에 쓴다. */
    fun demoRouteResult(): RouteResult? = demoPlayer?.routeResult()

    /** v3.8: 가상 체험 중 지금 구간 아이콘 모드(걷는 구간이면 `walking`) — 폰 지도 줌 판단용. */
    fun demoIconModeNow(): String {
        val player = demoPlayer ?: return ""
        val elapsed = (System.currentTimeMillis() - demoStartedAtMs).toInt()
        return player.frameAt(elapsed).iconMode
    }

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
        // v6.2 P0-1 (T13): 속도 필터에 연속 2틱 거부되면(KTX 300km/h 등) POOR 로 내려 시간 기반 추정으로 전환한다.
        if (navigationManager?.matcherConsecutiveRejects() ?: 0 >= 2) return GpsQuality.POOR
        // v6.2 A6: GnssStatus 위성수·CN0 가 약하면 POOR
        if (gnssMonitor.isPoor()) return GpsQuality.POOR
        return GpsQuality.GOOD
    }

    /** 안경 State 메시지에 실어 보내는 GPS 품질 키 (good | poor | none · v6.4.1: network=출발 전 기지국 초기 위치) */
    fun gpsQualityKey(): String {
        if (networkDepartureActive) return "network"
        return when (gpsQuality()) {
            GpsQuality.NONE -> "none"
            GpsQuality.POOR -> "poor"
            GpsQuality.GOOD -> "good"
        }
    }

    /**
     * 폰 화면 상단에 보여 주는 위치/GPS 상태 한 줄.
     *  - 수신불량(없음) : "📍 GPS 수신불량 (실내/신호 약함 · 폰 GPS 켜짐 확인)"
     *  - 수신불량(약함) : "📍 GPS 수신불량 (실내/신호 약함, 정확도 120m)"
     *  - 양호         : "위치 수신 중 (정확도 12m)"
     */
    fun locationStatusLabel(): String {
        val acc = lastAccuracy.roundToInt()
        // v6.4.1: 실내 창가 출발 — GPS fix 없이 1회 허용한 기지국·Wi-Fi 초기 위치를 쓰는 중
        if (networkDepartureActive) {
            return "${NetworkDepartureFallbackPolicy.label(lastAccuracy)} · ${glassesLinkLabel()}"
        }
        val base = when (gpsQuality()) {
            GpsQuality.NONE -> "\uD83D\uDCCD GPS 수신불량 (실내/신호 약함 · 폰 GPS 켜짐 확인)"
            GpsQuality.POOR -> "\uD83D\uDCCD GPS 수신불량 (실내/신호 약함, 정확도 ${acc}m)"
            GpsQuality.GOOD -> if (lastAccuracy <= 0f) "위치 수신 중" else "위치 수신 중 (정확도 ${acc}m)"
        }
        return "$base · ${glassesLinkLabel()}"
    }

    /**
     * 폰 화면에 함께 보여 주는 안경 전송 상태 (v2.11 진단용) — v6.4: 연결 단계 진단 문자열 포함.
     *  `안경 미연결` / `연결됨·대기` / `연결됨·경로 계산 중` / `경로 전송 완료 Npt · 안내 M자`
     */
    fun glassesLinkLabel(): String {
        val n = connectedClientCount
        val stage = com.rokid.hud.shared.guide.GlassesLinkStagePolicy.stageLabel(
            clients = n,
            guideActive = navigationManager?.isNavigating == true || isDemoRunning(),
            routePoints = lastRoutePoints,
            routeSentAtMs = lastRouteSentAtMs,
            stepInstrLen = lastStepInstrLen,
            resyncCount = resyncCount
        )
        if (n == 0) {
            // v6.4.2: 0대일 때 서버 상태·수락/거부 카운터·마지막 거부 사유를 함께 노출
            val diag = com.rokid.hud.shared.guide.SppLinkPolicy.linkDiagnostics(
                dedicatedListening = sppDedicatedListening,
                legacyListening = sppLegacyListening,
                accepts = sppAcceptCount,
                rejects = sppRejectCount,
                lastReject = sppLastRejectReason
            )
            return "안경전송 0대 · $stage · $diag"
        }
        val last = lastStateBroadcastMs
        val ageS = if (last <= 0L) -1L else (System.currentTimeMillis() - last) / 1000
        val tail = when {
            ageS < 0 -> "상태 전송 전"
            ageS <= 10 -> "상태 갱신 ${ageS}s"
            else -> "${ageS}초째 갱신 없음"
        }
        return "안경전송 ${n}대 · $stage · $tail"
    }

    /** 대중교통 경로의 도보 구간에서 자동 도보 내비(1m·8방향·랜드마크·도보 TTS)로 안내 중인지. */
    val isWalkingGuidance: Boolean
        get() = navigationManager?.isWalkingGuidance == true

    /** 다음 안내 지점까지 남은 거리(m). 도보 안내에서 1m 단위로 표시하는 데 쓴다. 대중교통 시간 추정 중이면 추정 거리. */
    fun distanceToNextStep(): Double {
        val nav = navigationManager ?: return -1.0
        val pos = nav.displayState()
        if (pos.lat == 0.0 && pos.lng == 0.0) return nav.timeBasedRemainingDistanceM() ?: -1.0
        return nav.getDisplayDistanceToNextStep(pos.lat, pos.lng)
    }

    /** v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): 목적지까지 남은 거리(m) — 폰 안내 화면 한 줄 표시용. 모르면 -1. */
    fun remainingDestDistanceM(): Int {
        val (lat, lng) = getLastLocation()
        if (lat == 0.0 && lng == 0.0) return -1
        return remainingDestinationDistM(lat, lng)
    }

    /**
     * v2.27: 폰 화면 `고속도로` 배지용 — 지금 주행 중인 도로 구분과 도로명.
     * 안경 HUD 와 같은 값([NavigationManager.currentRoadClass])을 쓴다.
     */
    fun roadClassBadge(): String {
        val nav = navigationManager ?: return ""
        if (!nav.isNavigating) return ""
        val pos = nav.displayState()
        if (!pos.roadClass.isHighway) return ""
        val name = pos.roadName.trim()
        return if (name.isBlank()) "고속도로" else "고속도로 · $name"
    }

    // ── v6.4 지시 2: GPS·맵매칭 고도화 — 고속도로 vs 평행 국도·측도 판정 ──────────
    private data class RoadClassDecision(val roadClass: RoadClass, val roadName: String, val overridden: Boolean)
    /** v6.4: 점수제 맵매칭 + 히스테리시스 상태(경로·주행마다 초기화) */
    private val highwayMatch = HighwayMatchPolicy()
    /** v0.75 (DEMO-REPLAY-01): 실주행 기록 저장소 — 실제 차량 길안내 중 GPS 표본을 누적해 도착 시 저장 */
    private val driveRecordingStore by lazy { DriveRecordingStore(applicationContext) }

    /**
     * 경로 스텝이 말하는 도로구분([raw])과 GPS·OSM·표준노드링크 근거를 합쳐 최종 도로구분을 정한다.
     * 경인고속도로 진입처럼 평행 국도(경인로)를 가리키는 경우 램프 이력·연속 80km/h+ 속도·
     * `rd_rank_h=101`·정확도·표고·방위 정합을 점수화해 고속도로로 보정하고, 옆 길 스냅 점프를 막는
     * 히스테리시스를 적용한다.
     */
    private fun resolveRoadClassDecision(
        raw: RoadClass,
        roadName: String,
        speedKmh: Float,
        accuracyM: Float,
        lat: Double,
        lng: Double,
        headingDeg: Float,
        tangentDeg: Float,
        instruction: String,
        altitudeM: Float = Float.NaN
    ): RoadClassDecision {
        try {
            if (raw.isHighway) {
                highwayMatch.update(HighwayMatchInput(raw, -1f, -1f, System.currentTimeMillis()))
                return RoadClassDecision(raw, roadName, false)
            }
            val feature = try { RoadFeatureClient.cached(lat, lng) } catch (_: Exception) { null }
            val rank = try {
                val idx = hybridIndex ?: FileHybridRoadIndex.load(filesDir) { assetTextOrNull(HybridMapPolicy.INDEX_FILE_NAME) }?.also { hybridIndex = it }
                // v0.99 (#5): 중점 1점/링크 커버리지 보정 — 등급별 적응 반경(고속 150m·일반 60m)
                idx?.edgesNearAdaptive(lat, lng)?.firstOrNull { it.roadRank > 0 }?.roadRank ?: 0
            } catch (_: Exception) { 0 }
            val saysEntry = try {
                HighwayEntryPolicy.fromText(instruction) == HighwayEntryState.ENTER
            } catch (_: Exception) { false }
            val input = HighwayMatchInput(
                routeClass = raw,
                speedKmh = speedKmh,
                accuracyM = accuracyM,
                nowMs = System.currentTimeMillis(),
                headingDeg = headingDeg,
                routeTangentDeg = tangentDeg,
                rampDistM = feature?.rampDistM ?: -1.0,
                motorwayName = feature?.motorwayName.orEmpty(),
                nodeLinkRank = rank,
                stepSaysHighwayEntry = saysEntry,
                altitudeM = altitudeM
            )
            val r = highwayMatch.update(input)
            if (r.roadClass.isHighway && r.overridden) {
                val hwName = highwayMatch.motorwayName
                val name = if (!roadName.contains("고속") && hwName.isNotBlank()) hwName else roadName
                if (r.reason.startsWith("enter")) {
                    Log.i(TAG, "고속도로 맵매칭 보정 — ${r.reason} score=${"%.2f".format(java.util.Locale.US, r.confidence)} raw=${raw.key} name=$roadName -> $name")
                }
                return RoadClassDecision(RoadClass.HIGHWAY, name, true)
            }
            return RoadClassDecision(raw, roadName, false)
        } catch (e: Exception) {
            Log.w(TAG, "resolveRoadClassDecision 실패: ${e.message}")
            return RoadClassDecision(raw, roadName, false)
        }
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
        overspeedChimeOnly: Boolean = true, mapStyle: String = "road",
        overspeedToleranceKmh: Int = 3, hudOffsetX: Int = 0,
        /** v5.7: 안경 상시 대기 ON/OFF */
        glassesStandby: Boolean = true,
        /** v6.3 N-P1-01: 폰 TTS 엔진이 지금 실제로 말할 수 있는지 — false면 안경 자체 TTS 가 대신 읽는다 */
        phoneTtsActive: Boolean = false
    ) {
        val v63 = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
        val msg = SettingsMessage(
            ttsEnabled, useImperial, useMiniMap, miniMapStyle, streamNotifications,
            showUpcomingSteps, showTurnAlert, tileCacheSizeMb, showSpeed, showSpeedLimit,
            travelMode, overspeedAlert, overspeedChimeOnly, mapStyle,
            overspeedToleranceKmh, hudOffsetX, glassesStandby,
            phoneTtsActive = phoneTtsActive,
            // v6.3: 안경 밝기 자동 커브 · 지하철 HUD 글자/음성 설정
            brightnessAuto = v63.getBoolean(V63Settings.KEY_BRIGHTNESS_AUTO, true),
            brightnessStrength = v63.getFloat(V63Settings.KEY_BRIGHTNESS_STRENGTH, 1.0f),
            subwayTextBig = v63.getBoolean(V63Settings.KEY_SUBWAY_TEXT_BIG, false),
            subwayVoice = v63.getBoolean(V63Settings.KEY_SUBWAY_VOICE, true)
        )
        cachedSettings = msg
        subwayVoiceEnabled = msg.subwayVoice
        // v4.6: 띵동~ 과속 경고음·음성 사전 예고는 폰 '음성 안내' 설정 OFF 일 때 무음
        voiceGuidanceEnabled = ttsEnabled
        // v2.21: 도보 음성 안내도 피트·마일 설정을 따른다.
        navigationManager?.useImperialForVoice = useImperial
        broadcast(ProtocolCodec.encodeSettings(msg))
        Log.i(TAG, "sendSettings phoneTtsActive=$phoneTtsActive brightnessAuto=${msg.brightnessAuto} strength=${msg.brightnessStrength} subwayBig=${msg.subwayTextBig} subwayVoice=${msg.subwayVoice}")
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
    /** v6.0 U6-01: 안경 SHA 검증(apk_result ok=true)을 받기 전까지는 '밀었음'으로 기록하지 않는다. */
    @Volatile private var pendingPushedGlassesCode = 0
    @Volatile private var pendingPushedGlassesName = ""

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
                    // v5.0: 비밀번호 게이트를 거친 수동 펌업만 새로 내려받는다. 자동 펌업은 이미 받아 둔 APK 만 전송(기존 호환 유지).
                    val download = updateManager.downloadBlocking(
                        com.rokid.hud.shared.update.ReleaseInfo.GLASSES_ASSET,
                        onProgress = { sent, total ->
                            setUpdateStatus(com.rokid.hud.shared.update.UpdatePolicy.downloadProgressText(sent, total))
                        },
                        allowNetworkDownload = manual
                    )
                    if (!download.ok || download.file == null) {
                        message = download.message
                    } else {
                        message = streamApkToGlasses(download.file, code, release.versionName, download.sha256)
                        ok = message.isBlank()
                        if (ok) {
                            // v6.0 U6-01: 버전 기록은 안경이 크기·SHA-256 을 검증해 apk_result(ok=true)를 보낸 뒤로 미룬다.
                            pendingPushedGlassesCode = code
                            pendingPushedGlassesName = release.versionName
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
        // v4.1: 직전 스텝 방향을 기억한다(다음 스텝으로 넘어갈 때 통과한 교차로 판정에 쓴다)
        lastSentStepManeuver = step.maneuver
        // v2.21: 도보 화면·음성 안내가 쓸 **다음 회전** 정보를 함께 보낸다.
        val next = navigationManager?.nextStep
        val msg = StepMessage(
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
            // v0.96 (#1): 다음 회전 랜드마크도 진출 방위 역방향이면 거른다
            nextLandmark = navigationManager?.nextDirectionSafeLandmark() ?: (next?.landmark ?: "")
        )
        // v6.0 B5-05: 재연결 복원용 캐시
        cachedStepMsg = msg
        guideSeq++
        lastStepSentAtMs = System.currentTimeMillis()
        lastStepInstrLen = msg.instruction.length
        try {
            val json = ProtocolCodec.encodeStep(msg)
            val sent = broadcast(json)
            Log.i(TAG, "sendStep instr=${msg.instruction.length}자 maneuver=${msg.maneuver} clients=$sent gseq=$guideSeq")
            if (msg.instruction.isNotBlank()) {
                if (sent > 0) stepRetryCount = 0 else if (clients.isNotEmpty()) scheduleStepRetry()
            }
        } catch (e: Exception) {
            Log.e(TAG, "sendStep encode/broadcast failed", e)
            // v6.4: 안내 송신 실패 → 즉시 재시도 큐(안경이 '대기'에 머물지 않게)
            scheduleStepRetry()
        }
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
        // v6.2 W01/W02: 150스텝이 넘으면 현재 위치 기준 창만 보낸다(64KB → ~16KB, 매 스텝 재전송 없음).
        val total = stepInfos.size
        val start = StepsListWindowPolicy.windowStart(total, nav.currentStepIndex)
        val end = StepsListWindowPolicy.windowEnd(total, start)
        val window = if (start == 0 && end == total) stepInfos else stepInfos.subList(start, end)
        stepsWindowStart = if (StepsListWindowPolicy.needsWindow(total)) start else -1
        val listMsg = StepsListMessage(window, (nav.currentStepIndex - start).coerceAtLeast(0))
        cachedStepsListMsg = listMsg
        guideSeq++
        broadcast(ProtocolCodec.encodeStepsList(listMsg))
    }

    fun sendRoute(
        waypoints: List<Waypoint>,
        totalDistance: Double,
        totalDuration: Double,
        mode: String = "driving",
        walkRanges: String = "",
        /** v5.9 (8): 실시간 교통 혼잡 구간 범위 문자열 */
        trafficRanges: String = ""
    ) {
        // v5.0: 경로 곡률 기반 급커브 구간 — 경로가 바뀔 때마다 다시 계산하고 단계 예고·자동 확대 기록을 비운다.
        routeCautionZones = try { CautionZonePolicy.sharpCurvesFromWaypoints(waypoints) } catch (_: Exception) { emptyList() }
        cautionTracker.reset()
        dynamicZoomTracker.reset()
        cautionKind = ""
        cautionText = ""
        cautionDistM = -1
        lastTrafficRanges = trafficRanges
        val routeMsg = RouteMessage(waypoints, totalDistance, totalDuration, mode, walkRanges, trafficRanges)
        cachedRouteMsg = if (waypoints.size >= 2) routeMsg else null
        guideSeq++
        lastRouteSentAtMs = System.currentTimeMillis()
        lastRoutePoints = waypoints.size
        try {
            val json = ProtocolCodec.encodeRoute(routeMsg)
            lastRouteBytes = json.length
            val sent = broadcast(json)
            Log.i(TAG, "sendRoute waypoints=${waypoints.size} bytes=${json.length} clients=$sent gseq=$guideSeq")
            if (waypoints.size >= 2) {
                if (sent > 0) routeRetryCount = 0 else if (clients.isNotEmpty()) scheduleRouteRetry()
            }
        } catch (e: Exception) {
            // v6.3: 경로 인코딩·전송 예외로 onRouteCalculated 콜백 전체가 중단되지 않게 삼킨다.
            Log.e(TAG, "sendRoute encode/broadcast failed", e)
            lastRouteBytes = 0
            // v6.4: 경로 송신 자체가 실패 → 즉시 재시도 큐 적재
            if (waypoints.size >= 2) scheduleRouteRetry()
        }
    }

    fun sendSummary(result: RouteResult) {
        val isTransit = TravelMode.fromKey(result.mode) == TravelMode.TRANSIT
        val msg = SummaryMessage(
            // v0.69 (8): 출발·도착 요약 포인트에 상세 명칭(건물명·관공서명·주차장명 + 행정동)을 붙인다
            points = com.rokid.hud.shared.guide.PlaceDetailPolicy.enrichSummary(result.summaryPoints, originDetail, destDetail),
            mode = result.mode,
            totalDistance = result.totalDistance,
            totalDuration = result.totalDuration,
            // 대중교통 경로는 여정 사슬 한 줄(도보 → 버스 → 도보 → 버스 …)을 안경 요약 화면에 함께 보낸다.
            chain = navigationManager?.transitChain.orEmpty(),
            // v2.12: 대중교통 총 요금(원) — 안경 요약 헤더에 표시한다.
            fareWon = if (isTransit) result.fareWon else 0
        )
        cachedSummary = msg
        guideSeq++
        broadcast(ProtocolCodec.encodeSummary(msg))
    }

    /**
     * v0.92 (#1 BT-GLASSES-PRIORITY-OVER-CAR-01): 차량 BT 연결 이벤트 때 서비스가 불린다 —
     * 안경 SPP 세션은 **끊지 않고** 살아 있는 각 안경으로 캐시 상태(경로·스텝·현재 상태)를 즉시 다시 보내
     * 화면·연결 표시를 맞춘다. 안경 세션이 없으면 아무 것도 하지 않는다.
     * @return 재전송한 안경 수
     */
    fun onCarBtConnected(): Int {
        val sessions = clientSessions.toList()
        if (sessions.isEmpty()) return 0
        var count = 0
        for (s in sessions) {
            try {
                resendCachedState(s.writer)
                count++
            } catch (e: Exception) {
                Log.w(TAG, "onCarBtConnected resend failed: ${e.message}")
            }
        }
        Log.i(TAG, "car BT connected — kept SPP, resent cached state to $count glasses session(s)")
        return count
    }

    private fun resendCachedState(writer: BufferedWriter) {
        try {
            synchronized(writer) { resendCachedStateLocked(writer) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to re-send cached state: ${e.message}")
        }
    }

    private fun resendCachedStateLocked(writer: BufferedWriter) {
        val steps = listOf<Pair<String, () -> String?>>(
            "settings" to { cachedSettings?.let { ProtocolCodec.encodeSettings(it) } },
            "wifi" to { cachedWifiCreds?.let { ProtocolCodec.encodeWifiCreds(it) } },
            // v6.0 B5-05: 안경 내비가 다시 붙으면 경로선·스텝 목록·현재 스텝을 함께 복원한다(여행 이어서).
            "route" to { cachedRouteMsg?.let { ProtocolCodec.encodeRoute(it) } },
            "steps_list" to { cachedStepsListMsg?.let { ProtocolCodec.encodeStepsList(it) } },
            "step" to { cachedStepMsg?.let { ProtocolCodec.encodeStep(it) } },
            "summary" to { cachedSummary?.let { ProtocolCodec.encodeSummary(it) } },
            // v2.16: 새로 연결된 안경에 주요 지점 라벨도 바로 보낸다.
            "landmarks" to { cachedLandmarks?.let { ProtocolCodec.encodeLandmarks(it) } },
            // v2.22: 주변 주유소 가격 라벨도 바로 보낸다.
            "fuel" to { cachedFuelPrices?.let { ProtocolCodec.encodeFuelPrices(it) } },
            // 새로 연결된 안경에 최신 위치 상태를 즉시 보내 `GPS 대기 중...`에서 바로 벗어나게 한다.
            "state" to { currentStateMessage()?.let { ProtocolCodec.encodeState(it) } }
        )
        // v6.3: 한 건이 실패해도 나머지(경로·현재 안내)를 계속 보낸다 — 이전에는 예외 하나로 남은 재전송이 전부 중단됐다.
        for ((name, build) in steps) {
            try {
                val json = build() ?: continue
                synchronized(writer) {
                    writer.write(json); writer.newLine(); writer.flush()
                }
                Log.i(TAG, "Re-sent $name to new client (${json.length}B)")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to re-send $name: ${e.message}")
            }
        }
    }

    /** v6.3: 안경이 `resync` 를 보내면 경로·스텝 목록·현재 스텝·요약·상태를 그 안경에게만 다시 보낸다. */
    private fun handleResync(writer: BufferedWriter) {
        lastResyncAtMs = System.currentTimeMillis()
        resyncCount++
        val parts = listOfNotNull(
            cachedRouteMsg?.let { ProtocolCodec.encodeRoute(it) },
            cachedStepsListMsg?.let { ProtocolCodec.encodeStepsList(it) },
            cachedStepMsg?.let { ProtocolCodec.encodeStep(it) },
            cachedSummary?.let { ProtocolCodec.encodeSummary(it) },
            currentStateMessage()?.let { ProtocolCodec.encodeState(it) }
        )
        for (json in parts) sendToClient(writer, json)
        Log.i(TAG, "resync 요청 처리 — ${parts.size}건 재전송 (route=${cachedRouteMsg?.waypoints?.size ?: 0}pts, step=${cachedStepMsg?.instruction?.length ?: 0}자, gseq=$guideSeq)")
    }

    /**
     * v0.70 (opt P1-3): 메인스레드는 큐에 넣기만 한다 — writer synchronized 대기로 인한 ANR·멈춤 차단.
     * 실제 write 는 단일 송신 스레드(balni-bt-tx)가 순서대로(State 는 최신값으로 합쳐) 처리한다.
     */
    private fun broadcast(json: String): Int {
        if (clients.isEmpty()) return 0
        if (!txExecutor.isShutdown) {
            try { txExecutor.execute { broadcastNow(json) } } catch (_: Exception) { broadcastNow(json) }
        }
        return clients.size
    }

    /** State 전용 — 아직 안 보낸 이전 State 가 있으면 최신값 하나로 합쳐 보낸다(coalesce). */
    private fun enqueueState(json: String): Int {
        if (clients.isEmpty()) return 0
        txPendingState = json
        if (txStateScheduled.compareAndSet(false, true)) {
            if (!txExecutor.isShutdown) {
                try {
                    txExecutor.execute {
                        try {
                            while (true) {
                                val j = txPendingState
                                txPendingState = null
                                txStateScheduled.set(false)
                                if (j != null) broadcastNow(j)
                                if (txPendingState == null || !txStateScheduled.compareAndSet(false, true)) break
                            }
                        } catch (_: Exception) {
                            txStateScheduled.set(false)
                        }
                    }
                } catch (_: Exception) { txStateScheduled.set(false) }
            } else txStateScheduled.set(false)
        }
        return clients.size
    }

    /** v0.70 (opt P1-4): 정적 외곽선은 경로 시작 후 첫 2건의 State 에만 싣는다. */
    private fun outlineBudgetPair(o: String, d: String): Pair<String, String> {
        if (outlineSendBudget <= 0) return "" to ""
        outlineSendBudget--
        return o to d
    }

    private fun broadcastNow(json: String): Int {
        if (clients.isEmpty()) return 0
        val dead = mutableListOf<BufferedWriter>()
        var sent = 0
        for (writer in clients) {
            try {
                // v6.0 C5-01: 상태·타일·재전송이 같은 writer 에 잠금 없이 write/newLine/flush 를 교차하던 문제 수정
                synchronized(writer) {
                    writer.write(json)
                    writer.newLine()
                    writer.flush()
                }
                sent++
            } catch (e: Exception) {
                Log.w(TAG, "Client write failed (${json.length}B): ${e.message}")
                dead.add(writer)
            }
        }
        if (dead.isNotEmpty()) {
            clients.removeAll(dead.toSet())
            // v6.3: 죽은 writer 를 clientSessions 에서도 같이 뺀다 — ‘연결된 척’ 남아 서비스가 안경 상태를 잘못 알리던 문제
            val deadSessions = clientSessions.filter { it.writer in dead }
            if (deadSessions.isNotEmpty()) {
                clientSessions.removeAll(deadSessions.toSet())
                for (s in deadSessions) try { s.socket.close() } catch (_: Exception) {}
                uiCallback?.onGlassesLinkChanged(clientSessions.size)
            }
        }
        return sent
    }

    /** 현재 위치·안내 모드를 지금 바로 한 번 보낸다(스텝 변경·경로 갱신 직후 안경 표시를 동기화). */
    private fun broadcastStateNow() = broadcastState(force = true)

    /** v0.80 (TRIPLE-MAP-POS-TOGGLE-01): 설정 변경(3분할 지도 위치 등)을 안경에 즉시 반영하도록 밀어 보낸다. */
    fun pushStateNow() = broadcastStateNow()

    /**
     * State 메시지를 보내고, 실제로 1대 이상의 안경에 전달됐으면 마지막 전송 시각을 기록한다.
     * (v2.11 진단: 폰 화면에서 "안경전송 N대"와 갱신 지연을 함께 볼 수 있다.)
     */
    private val stateTtsGate = com.rokid.hud.shared.guide.HudAdaptivePolicy.TtsGate()

    private fun broadcastState(force: Boolean = false) {
        // v0.70 (opt P1-4): 안경이 연결돼 있지 않으면 State 계산·인코딩·재전송을 생략한다
        if (clients.isEmpty()) return
        // v6.0 2단계: State 전송 300ms 스로틀(같은 주기의 중복 전송을 합침 — 즉시 동기화는 force)
        val nowMs = System.currentTimeMillis()
        if (!force && lastStateBroadcastMs > 0L && nowMs - lastStateBroadcastMs in 0 until 300L) return
        val base = currentStateMessage()
        val banner = currentAutoExitBannerText()
        val msg = when {
            base != null -> base.copy(autoExitText = banner, autoExitNow = autoExitNowFlag)
            autoExitNowFlag || banner.isNotEmpty() -> StateMessage(
                lastLat, lastLng, lastBearing, lastSpeed, lastAccuracy,
                autoExitText = banner, autoExitNow = autoExitNowFlag
            )
            else -> return
        }
        val json = ProtocolCodec.encodeState(msg)
        if (json == lastEncodedState) return
        lastEncodedState = json
        if (enqueueState(json) > 0) {
            lastStateBroadcastMs = System.currentTimeMillis()
        }
    }

    /**
     * v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): State 1건을 송신 단일 큐(txExecutor) 맨 뒤에 넣어 **실제 write+flush 가
     * 끝난 뒤** [onFlushed] 를 메인 스레드로 알린다. 종료 신호(`axX`)를 보내고 소켓을 닫는 순서를 보장하는 데 쓴다.
     * (txExecutor 는 FIFO 단일 스레드라 앞선 타일·경로·State 전송이 모두 끝난 뒤에 이 State 가 나간다.)
     */
    private fun broadcastStateAwaitFlush(onFlushed: () -> Unit) {
        val base = currentStateMessage()
        val banner = currentAutoExitBannerText()
        val msg = when {
            base != null -> base.copy(autoExitText = banner, autoExitNow = autoExitNowFlag)
            autoExitNowFlag || banner.isNotEmpty() -> StateMessage(
                lastLat, lastLng, lastBearing, lastSpeed, lastAccuracy,
                autoExitText = banner, autoExitNow = autoExitNowFlag
            )
            else -> { onFlushed(); return }
        }
        val json = ProtocolCodec.encodeState(msg)
        lastEncodedState = json
        lastStateBroadcastMs = System.currentTimeMillis()
        if (clients.isEmpty() || txExecutor.isShutdown) { onFlushed(); return }
        try {
            txExecutor.execute {
                try { broadcastNow(json) } catch (_: Exception) {}
                mainHandler.post { try { onFlushed() } catch (_: Exception) {} }
            }
        } catch (_: Exception) {
            onFlushed()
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
            // v0.84 (DEMO-WAKELOCK-SENSOR-FIX-01): 모의주행에서도 WakeLock·센서를 갱신한다 —
            //   조기 반환(isDemoRunning) 앞으로 옮겼다(두 함수 모두 demo 를 지원하는데 도달 불가였음).
            try {
                // v0.83 (WAKELOCK-NAV-ONLY-01): 길안내 중에만 WakeLock 유지·갱신
                refreshWakeLockIfGuidanceActive()
                // v0.83 (SENSOR-ON-DEMAND-01): 도보·저속일 때만 센서 등록
                refreshSensorsOnDemand()
            } catch (_: Exception) {}
            // v2.25: 가상 체험 중에는 체험 틱이 상태를 보내므로 실제 GPS 상태를 겹쳐 보내지 않는다.
            if (isDemoRunning()) {
                stateTickerHandler.postDelayed(this, STATE_RESEND_INTERVAL_MS)
                return
            }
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
        // v0.84 (DEMO-LANDMARK-VIRTUAL-COORD-01): 모의주행 중에는 실제 GPS(lastLat/lastLng)가 아니라
        //   **모의주행 가상 이동 좌표** 기준으로 지하철역·관공서·랜드마크를 조회한다(안경 미연결/폰 단독도 폰 지도에 표시).
        val demo = demoPlayer
        val lat: Double
        val lng: Double
        if (demo != null) {
            val elapsed = (System.currentTimeMillis() - demoStartedAtMs).toInt().coerceAtLeast(0)
            val pos = try { demo.positionAt(elapsed) } catch (_: Exception) { return }
            lat = pos.latitude
            lng = pos.longitude
            if (lat == 0.0 && lng == 0.0) return
        } else {
            if (!hasLocationFix) return
            if (clients.isEmpty()) return
            lat = lastLat
            lng = lastLng
        }
        val now = System.currentTimeMillis()
        // v0.98 (#1): 목적지 좌표 — 모의주행은 가상 경로의 마지막 점을 우선 쓰고, 없으면 안내 목적지 좌표
        val demoDest = demo?.routeResult()?.waypoints?.lastOrNull()
        val destLat = when {
            demoDest != null && (demoDest.latitude != 0.0 || demoDest.longitude != 0.0) -> demoDest.latitude
            else -> destinationLat
        }
        val destLng = when {
            demoDest != null && (demoDest.latitude != 0.0 || demoDest.longitude != 0.0) -> demoDest.longitude
            else -> destinationLng
        }
        // v0.98 (#1 `v0.98-APARTMENT-QUERY-RELATION-AND-DEDICATED-CAP-01`): 모의주행 도착 구간(≤1.2km) 진입 시
        //   캐시·틱 주기(30초)·재스캔(60초)을 기다리지 않고 즉시 선조회(prefetch)한다(세션당 1회).
        val arrivalZone = demo != null && destLat != 0.0 && destLng != 0.0 &&
            MajorLandmarkRanker.haversineM(lat, lng, destLat, destLng) <= 1200.0
        val prefetch = arrivalZone && !demoArrivalPrefetched
        if (prefetch) demoArrivalPrefetched = true
        val neverQueried = lastLandmarkLat == 0.0 && lastLandmarkLng == 0.0
        val moved = neverQueried ||
            MajorLandmarkRanker.haversineM(lat, lng, lastLandmarkLat, lastLandmarkLng) > LANDMARK_MOVE_M
        if (!prefetch && !moved && now - lastLandmarkAtMs < LANDMARK_RESCAN_INTERVAL_MS) return
        if (landmarkQuerying) {
            if (prefetch) landmarkPrefetchPending = true
            return
        }
        val key = landmarkCellKey(lat, lng)
        val cached = landmarkCells[key]
        if (!prefetch && cached != null && now - cached.first < LANDMARK_CACHE_TTL_MS) {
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
            // v0.76 (WALK-BUILDING-OUTLINE-01): 도보 안내 중에는 좁은 도보 지도 범위에 맞춘 250m 반경으로 랜드마크(역·출구 등)를 조회한다.
            val walkingNow = navigationManager?.activeModeKey == TravelMode.WALKING.key || navigationManager?.isWalkingGuidance == true
            val radiusM = if (walkingNow) 250 else MajorLandmarkClient.QUERY_RADIUS_M
            val items = try {
                MajorLandmarkClient.fetch(lat, lng, radiusM = radiusM, tmapKey = tmapKey, destLat = destLat, destLng = destLng)
            } catch (e: Exception) {
                Log.w(TAG, "주요 지점 조회 실패: ${e.message}")
                emptyList()
            } finally {
                landmarkQuerying = false
            }
            // v0.98 (#5 A3·A4): 주변 대형 건물(높이·외곽선)과 동 이름 폴백도 같은 좌표로 함께 갱신한다(3경로 공통)
            try { NearbyBuildingClient.refresh(lat, lng) } catch (_: Exception) {}
            try { PlaceNeighborhoodClient.refresh(lat, lng) } catch (_: Exception) {}
            landmarkCells[key] = now to items
            purgeOldLandmarkCells(now)
            mainHandler.post { sendLandmarks(items) }
            // 조회 중 들어온 선조회 요청은 끝나자마자 바로 이어서 처리한다.
            if (landmarkPrefetchPending) {
                landmarkPrefetchPending = false
                mainHandler.post { try { refreshLandmarks() } catch (_: Exception) {} }
            }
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

    private fun sendToClient(writer: BufferedWriter, json: String): Boolean {
        try {
            // v6.0 C5-01: 타일 응답도 같은 잠금으로 직렬화
            synchronized(writer) {
                writer.write(json)
                writer.newLine()
                writer.flush()
            }
            return true
        } catch (e: Exception) {
            // v6.6: 죽은/좀비 소켓이 남아 `폰 1대` 거짓 표시·다음 재연결을 방해하지 않도록 즉시 걷어낸다.
            Log.w(TAG, "Send to client failed: ${e.javaClass.simpleName} ${e.message}")
            dropDeadWriter(writer)
            return false
        }
    }

    /** v6.6: 전송 실패한 writer 를 clients·clientSessions 에서 함께 제거하고 소켓을 닫는다. */
    private fun dropDeadWriter(writer: BufferedWriter) {
        try {
            val removed = clients.remove(writer)
            val deadSessions = clientSessions.filter { it.writer === writer }
            if (deadSessions.isNotEmpty()) {
                clientSessions.removeAll(deadSessions.toSet())
                for (s in deadSessions) {
                    try { s.socket.close() } catch (_: Exception) {}
                }
            }
            if (removed || deadSessions.isNotEmpty()) {
                uiCallback?.onGlassesLinkChanged(clientSessions.size)
            }
        } catch (_: Exception) {}
    }

    // ── v0.83 (TILE-PIPELINE-OPT-01 → v0.84 TILE-LRU-KEY-SIZE-01): 타일 파이프라인 최적화 ──────────────
    /**
     * v0.84 (TILE-LRU-KEY-SIZE-01): Base64 타일 메모리 LRU — 키에 **공급자(provider)** 를 포함하고
     * 개수 대신 **바이트 용량 상한(8MB)** 으로 관리한다. 타일 API 키(공급자)가 바뀌면 즉시 비운다.
     */
    private val TILE_LRU_MAX_BYTES = 8 * 1024 * 1024
    private val tileBase64Cache = object : android.util.LruCache<String, String>(TILE_LRU_MAX_BYTES) {
        override fun sizeOf(key: String, value: String): Int = value.length
    }
    private var tileKeysCache: RouteApiKeys? = null
    @Volatile private var tileKeysCacheAtMs = 0L
    @Volatile private var tileKeySignature: String = ""
    private fun tileApiKeys(): RouteApiKeys? {
        val now = System.currentTimeMillis()
        val cached = tileKeysCache
        if (cached != null && now - tileKeysCacheAtMs < 60_000L) return cached
        return try {
            RouteApiSettings.load(applicationContext).also {
                val sig = if (it.hasNaver) "naver:${it.naverClientId.hashCode()}" else "free"
                if (sig != tileKeySignature) {
                    // 키·공급자 변경 시 옛 공급자의 타일이 섞이지 않게 즉시 무효화
                    tileKeySignature = sig
                    tileBase64Cache.evictAll()
                }
                tileKeysCache = it
                tileKeysCacheAtMs = now
            }
        } catch (_: Exception) { null }
    }

    /** v0.84: 공급자별 타일 캐시 키 — Naver 타일과 무료 타일이 같은 z/x/y 로 섞이지 않는다. */
    private fun tileCacheKey(provider: String, z: Int, x: Int, y: Int): String = "$provider|$z/$x/$y"

    private fun handleTileRequest(z: Int, x: Int, y: Int, id: String, writer: BufferedWriter) {
        tileExecutor.execute {
            try {
                if (!running) return@execute
                var data: String? = null
                val naverKey = tileCacheKey("naver", z, x, y)
                val freeKey = tileCacheKey("free", z, x, y)
                // v0.84: 공급자별 메모리 LRU 캐시 먼저(가장 빠름) — 현재 키가 Naver 면 naver 키부터
                val naverActive = tileApiKeys()?.hasNaver == true
                if (naverActive) data = tileBase64Cache.get(naverKey)
                if (data == null) data = tileBase64Cache.get(freeKey)

                // 0) NAVER 지도(Static Map) 타일 — 키가 입력돼 있을 때만. 실패하면 아래 무료 타일로 대체.
                if (data == null) {
                    val naverData = tryNaverTile(z, x, y)
                    if (naverData != null) {
                        data = naverData
                        tileBase64Cache.put(naverKey, naverData)
                    }
                }

                // 1) Check disk cache first (OpenStreetMap/CARTO)
                val cached = if (data == null) diskTileCache?.get(z, x, y) else null
                if (cached != null) {
                    data = Base64.getEncoder().encodeToString(cached)
                    tileBase64Cache.put(freeKey, data)
                } else if (data == null) {
                    for (template in TILE_URLS) {
                        try {
                            val url = URL(String.format(java.util.Locale.US, template, z, x, y))
                            val conn = url.openConnection() as HttpURLConnection
                            conn.setRequestProperty("User-Agent", USER_AGENT)
                            conn.connectTimeout = 8000
                            conn.readTimeout = 8000
                            if (conn.responseCode == 200) {
                                val bytes = readBounded(conn.inputStream, MAX_TILE_BYTES)
                                conn.disconnect()
                                if (bytes.isNotEmpty()) {
                                    data = Base64.getEncoder().encodeToString(bytes)
                                    tileBase64Cache.put(freeKey, data)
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
        // v0.83 (TILE-PIPELINE-OPT-01): 타일마다 암호화 설정(13키)을 복호화하지 않고 60초 캐시를 쓴다
        val keys = tileApiKeys() ?: return null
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
        // v0.83 (TILE-PIPELINE-OPT-01): 초기 버퍼 512KB → 32KB 시작(응답 크기만큼만 자라게)
        val out = ByteArrayOutputStream(minOf(32 * 1024, maxBytes))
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

    /**
     * v6.6: 안경 소켓 한 개의 인사(hello_ack) · 캐시 재전송 · 읽기 반복을 **전용 데몬 스레드**로 돌린다.
     *
     * - [acceptLoop] 는 이 함수에서 즉시 돌아간다 — 좀비 소켓이 hello_ack·재전송의 write/flush 에서
     *   멈춰도 다음 안경 재연결을 막지 못한다(`폰 1대 · 안경 서버 미응답`·`좀 늦지만 된다` 원인 제거).
     * - 소켓 하나당 스레드 하나(daemon) — 앱 종료를 붙잡지 않는다. 실패 시 소켓·세션을 정리한다.
     */
    private fun runClientReader(session: ClientSession) {
        Thread({
            try {
                // v6.6: 연결 직후 가벼운 hello_ack JSON 1줄 + 캐시 재전송을 이 안경 전용 스레드에서 보낸다.
                sendToClient(session.writer, ProtocolCodec.encodeHelloAck())
                resendCachedState(session.writer)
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
                            // v2.22: 안경 터치 메뉴·제보·결과 넘기기 동작
                            is ParsedMessage.HudAction -> handleHudAction(parsed.msg.action, parsed.msg.value, parsed.msg.text)
                            // v6.3: 안경이 놓친 경로·안내를 다시 보내 달라고 요청 → 그 안경에게만 재전송
                            is ParsedMessage.Resync -> handleResync(session.writer)
                            // v2.22: 안경 배터리 보고 — 폰 화면 표시용
                            is ParsedMessage.GlassesStatus -> {
                                glassesBatteryPct = parsed.msg.batteryPct
                                uiCallback?.onGlassesBattery(parsed.msg.batteryPct)
                            }
                            // v2.21: 안경 앱 버전 보고 → 자동 펌업 판단
                            is ParsedMessage.VersionInfo -> {
                                // v6.4.1: 기존 안경(핸드셰이크 이전 버전)도 version_info 를 보내면 즉시 hello_ack 으로 응답
                                sendToClient(session.writer, ProtocolCodec.encodeHelloAck())
                                onGlassesVersionReported(parsed.msg.versionCode, parsed.msg.versionName)
                            }
                            // v2.21: 안경 앱 펌업 수신·검증 결과
                            is ParsedMessage.ApkResult -> {
                                // v6.0 U6-01: SHA 검증 완료(ok=true) 때만 '밀었음'으로 기록 — 실패하면 다음 연결에서 다시 시도한다.
                                if (parsed.msg.ok) {
                                    val code = pendingPushedGlassesCode
                                    if (code > 0) {
                                        getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                                            .putInt(PREF_LAST_PUSHED_GLASSES, code).apply()
                                        pendingPushedGlassesCode = 0
                                        pendingPushedGlassesName = ""
                                    }
                                    setUpdateStatus(
                                        "안경 앱 도착 — 안경 화면에서 설치를 확인하세요" +
                                            if (code > 0) " (v$code)" else ""
                                    )
                                } else {
                                    pendingPushedGlassesCode = 0
                                    pendingPushedGlassesName = ""
                                    // 실패한 버전이 '밀었음'으로 남아 있으면 지워 재시도를 막지 않는다.
                                    val prefs = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
                                    if (prefs.getInt(PREF_LAST_PUSHED_GLASSES, 0) > 0 &&
                                        prefs.getInt(PREF_LAST_PUSHED_GLASSES, 0) >= glassesAppVersionCode
                                    ) {
                                        prefs.edit().remove(PREF_LAST_PUSHED_GLASSES).apply()
                                    }
                                    lastAutoPushCheckAt = 0L
                                    setUpdateStatus(
                                        "안경 앱 확인 실패: ${parsed.msg.message.ifBlank { "다시 시도해 주세요" }} · 다음 연결에서 자동 재시도"
                                    )
                                }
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
        }, "client-reader-${session.writer.hashCode()}").apply { isDaemon = true }.start()
    }

    @SuppressLint("MissingPermission")
    private fun startBluetoothServer() {
        val btManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = btManager.adapter
        if (adapter == null) {
            Log.e(TAG, "Bluetooth not available")
            return
        }

        fun acceptLoop(socket: BluetoothServerSocket, label: String, uuid: UUID) {
            Thread {
                Log.i(TAG, "$label SPP server listening on UUID $uuid")
                while (running) {
                    try {
                        val client: BluetoothSocket = socket.accept()
                        // v6.4.2: 본드된 기기 중 저장 MAC 일치 OR 이름에 Rokid/로키드/Glasses 면 허용(새 MAC 저장).
                        // 거부 시 반드시 카운터·사유를 남겨 폰 화면 `안경전송 0대` 줄에 진단으로 보여 준다.
                        val dev = try { client.remoteDevice } catch (_: Exception) { null }
                        val decision = trustDecisionFor(dev)
                        if (!decision.allowed) {
                            val rejected = try { dev?.address ?: "unknown" } catch (_: Exception) { "unknown" }
                            val name = try { dev?.name } catch (_: Exception) { null }
                            sppRejectCount++
                            sppLastRejectReason = decision.rejectLabel.ifBlank { "미허용" }
                            Log.w(TAG, "$label connection rejected (${decision.rejectLabel}): $rejected name=$name")
                            try { client.close() } catch (_: Exception) {}
                            continue
                        }
                        sppAcceptCount++
                        val addr = try { client.remoteDevice.address } catch (_: Exception) { "unknown" }
                        if (decision == SppLinkPolicy.Trust.ALLOW_ROKID_NAME) {
                            Log.i(TAG, "$label Rokid 이름 기기 허용 — 새 MAC 저장: $addr")
                        }
                        Log.i(TAG, "$label client connected: $addr")
                        // v5.7: 안경 MAC 을 기억해 두었다가 다음 `ROKID 연결` 때 상시 대기 깨우기 연결에 쓴다.
                        if (addr != "unknown") {
                            try { GlassesStandbySetting.saveGlassesMac(applicationContext, addr) } catch (_: Exception) {}
                            // v6.4: 앱 실행 시 안경 자동 연결(hasPaired) 판정용 주소를 함께 저장한다.
                            //   (이 저장이 없어 v5.5~v6.3 자동 연결이 항상 '페어링 없음'으로 건너뛰었다)
                            try {
                                getSharedPreferences("rokid_glasses", MODE_PRIVATE).edit()
                                    .putString("glasses_address", addr).apply()
                            } catch (_: Exception) {}
                        }
                        val writer = BufferedWriter(OutputStreamWriter(client.outputStream, Charsets.UTF_8))
                        val session = ClientSession(client, writer)
                        // v6.3: 먼저 등록하고 재전송한다 — 재전송 중 새 경로·안내가 생겨도 broadcast 가 이 안경에 닿는다.
                        clientSessions.add(session)
                        clients.add(writer)
                        Log.i(TAG, "$label client registered — clients=${clients.size} route=${cachedRouteMsg?.waypoints?.size ?: 0}pts step=${cachedStepMsg?.instruction?.length ?: 0}자 gseq=$guideSeq")
                        // 안경이 막 연결됐으면 주요 지점을 바로 한 번 채워 준다(다음 틱을 기다리지 않게).
                        landmarkTickHandler.post { refreshLandmarks() }
                        // v2.21: 안경 앱 자동 펌업 판단(version_info 가 도착할 시간을 조금 준다).
                        uiCallback?.onGlassesLinkChanged(clientSessions.size)
                        scheduleAutoPushCheck()
                        // v6.6: hello_ack 인사·캐시 재전송·읽기는 안경별 전용 데몬 스레드에서 — acceptLoop 는 즉시 다음 연결을 받는다.
                        runClientReader(session)
                    } catch (e: Exception) {
                        if (running) Log.w(TAG, "$label accept failed: ${e.message}")
                    }
                }
            }.start()
        }

        /** v6.4.2: 서버 하나를 연다 — secure 우선, 실패하면 insecure 폴백. 열린 소켓을 [sppServerSockets] 에 넣는다. */
        fun openServer(uuid: UUID, recordBase: String, label: String): BluetoothServerSocket? {
            try {
                val s = adapter.listenUsingRfcommWithServiceRecord(recordBase + "_S", uuid)
                sppServerSockets.add(s)
                Log.i(TAG, "$label server opened (secure) — UUID $uuid")
                acceptLoop(s, "$label secure", uuid)
                return s
            } catch (e: Exception) {
                Log.w(TAG, "$label secure server failed — trying insecure: ${e.message}")
            }
            try {
                val s = adapter.listenUsingInsecureRfcommWithServiceRecord(recordBase, uuid)
                sppServerSockets.add(s)
                Log.i(TAG, "$label server opened (insecure) — UUID $uuid")
                acceptLoop(s, "$label insecure", uuid)
                return s
            } catch (e: Exception) {
                Log.e(TAG, "$label server failed: ${e.message}")
                return null
            }
        }

        // v6.4.2: 전용 UUID(BALNI_NAV_UUID) 서버를 반드시 연다 — secure 실패 시 insecure 로 폴백.
        val dedicated = openServer(SPP_UUID, SERVICE_NAME, "전용UUID")
        sppDedicatedListening = dedicated != null
        // 구버전(≤v6.4.1) 안경 호환용 공용 00001101 서버도 병렬로 연다(실패해도 전용 UUID 서버는 유지).
        val legacy = openServer(LEGACY_SPP_UUID, SERVICE_NAME + "_Legacy", "공용UUID")
        sppLegacyListening = legacy != null
        Log.i(TAG, "SPP servers ready — dedicated=${sppDedicatedListening}($SPP_UUID) legacy=${sppLegacyListening}($LEGACY_SPP_UUID)")

        // v5.7: 안경이 부팅 후 조용히 Bluetooth 대기 중이면, 폰에서 `ROKID 연결` 을 누른 지금 순간
        //   짧은 연결을 걸어 안경 HUD 를 자동으로 깨운다(최대 8회 · 안경이 접속해 오면 중단).
        scheduleStandbyWakeAttempts()
    }

    /**
     * v6.0 S4-01 → v6.4.2: SPP 연결 상대가 신뢰할 수 있는 안경인지 — BT 본드(페어링)된 기기만 수용하고,
     * 저장된 안경 MAC 이 있으면 그 주소와 일치하거나 기기 이름에 Rokid/로키드/Glasses 가 있으면 허용한다
     * (새 MAC 은 acceptLoop 에서 저장). 판정 로직은 [SppLinkPolicy.trust] 로 테스트한다.
     */
    private fun trustDecisionFor(device: android.bluetooth.BluetoothDevice?): SppLinkPolicy.Trust {
        if (device == null) return SppLinkPolicy.Trust.DENY_NO_ADDRESS
        val bond = try { device.bondState } catch (_: Exception) { return SppLinkPolicy.Trust.DENY_NOT_BONDED }
        val saved = try { GlassesStandbySetting.loadGlassesMac(applicationContext) } catch (_: Exception) { "" }
        val addr = try { device.address } catch (_: Exception) { "" }
        val name = try { device.name } catch (_: Exception) { null }
        return SppLinkPolicy.trust(
            bonded = bond == android.bluetooth.BluetoothDevice.BOND_BONDED,
            address = addr,
            savedMac = saved,
            deviceName = name
        )
    }

    private fun isTrustedGlassesClient(device: android.bluetooth.BluetoothDevice?): Boolean =
        trustDecisionFor(device).allowed

    private fun scheduleStandbyWakeAttempts() {
        try {
            if (!GlassesStandbySetting.loadCached(applicationContext)) return
            val mac = GlassesStandbySetting.loadGlassesMac(applicationContext)
            if (!GlassesWakePolicy.hasGlassesMac(mac)) return
            Thread({
                for (attempt in 0 until GlassesWakePolicy.MAX_ATTEMPTS) {
                    try { Thread.sleep(GlassesWakePolicy.delayBeforeAttempt(attempt)) } catch (_: InterruptedException) { return@Thread }
                    if (!GlassesWakePolicy.shouldAttempt(attempt, true, clientSessions.isNotEmpty(), running)) break
                    if (tryWakeGlassesOnce(mac)) {
                        Log.i(TAG, "안경 상시 대기 깨우기 연결 성공(시도 ${attempt + 1}) — HUD 자동 실행 대기")
                    }
                }
            }, "glasses-standby-wake").apply { isDaemon = true }.start()
        } catch (e: Exception) {
            Log.w(TAG, "안경 상시 대기 깨우기 예약 실패: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun tryWakeGlassesOnce(mac: String): Boolean {
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter ?: return false
        if (!adapter.isEnabled) return false
        val device = try { adapter.getRemoteDevice(mac) } catch (_: Exception) { return false }
        val makers = listOf<() -> BluetoothSocket>(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createRfcommSocketToServiceRecord(LEGACY_SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(LEGACY_SPP_UUID) }
        )
        for (make in makers) {
            var s: BluetoothSocket? = null
            try {
                s = make()
                s.connect()
                return true
            } catch (_: Exception) {
                // 연결 실패 — 읽기가 깨진 소켓은 닫고 다음 방식 시도
            } finally {
                try { s?.close() } catch (_: Exception) {}
            }
        }
        return false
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

    /**
     * v3.4: Android 기본 LocationManager 가 들고 있는 마지막 위치(GPS/PASSIVE 중 가장 최근).
     * 서비스가 막 떠서 Fused fix 가 아직 없을 때 가상 테스트 출발지로 쓴다.
     * v5.9 (6): NETWORK_PROVIDER(기지국·Wi-Fi) 위치는 정밀 내비에 쓰지 않는다.
     */
    private fun lastKnownSystemLocation(): Pair<Double, Double>? {
        return try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return null
            var best: Location? = null
            for (provider in listOf(
                android.location.LocationManager.GPS_PROVIDER,
                android.location.LocationManager.PASSIVE_PROVIDER
            )) {
                val loc = try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null } ?: continue
                if ((loc.provider ?: "").contains("network", ignoreCase = true)) continue
                if (best == null || loc.time > best.time) best = loc
            }
            best?.let { Pair(it.latitude, it.longitude) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * v0.83 (SENSOR-ON-DEMAND-01): 회전벡터·가속도·자이로 3종을 **도보·저속 필요 시에만** 등록하고 아니면 해지한다.
     * 상태 틱(5초)에서 불려 대기·주행 중 배터리 소모를 줄인다.
     */
    private fun refreshSensorsOnDemand() {
        try {
            val mode = navigationManager?.activeModeKey.orEmpty()
            val demoMode = demoPlayer?.mode
            val walking = mode == TravelMode.WALKING.key || mode == TravelMode.BICYCLE.key ||
                ((isDemoRunning()) && (demoMode == TravelMode.WALKING || demoMode == TravelMode.BICYCLE))
            val slow = isDrivingGuidance() && lastSpeed in 0f..2.2f
            if (walking || slow) {
                if (rotationSensorListener == null) startWalkCompassSensor()
            } else if (rotationSensorListener != null) {
                // v0.84 (IMU-FUSION-DRIVING-01): 주행 중에는 회전벡터만 해지하고 가속도·자이로(칼만 융합)는 유지
                stopRotationVectorOnly()
            }
            // v0.84 (IMU-FUSION-DRIVING-01): 주행 중에도 저주기(SENSOR_DELAY_NORMAL) 가속도·자이로를 유지해
            //   GPS 칼만 센서융합이 해지·reset() 으로 무효화되지 않게 한다. 길안내·데모가 끝나고 비이동일 때만 해지.
            val guidanceActive = navigationManager?.isNavigating == true || isDemoRunning()
            if (walking || slow || guidanceActive) {
                if (fusionSensorListener == null) {
                    val sm = getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
                    if (sm != null) startFusionSensors(sm)
                }
            } else if (fusionSensorListener != null) {
                stopFusionSensors()
            }
        } catch (_: Exception) {}
    }

    /** v0.84: 회전벡터 리스너만 해지(퓨전 센서·sensorFusion 상태는 유지) — 주행 전환 시 사용. */
    private fun stopRotationVectorOnly() {
        try {
            rotationSensorListener?.let { sensorManager?.unregisterListener(it) }
        } catch (_: Exception) {}
        rotationSensorListener = null
        deviceAzimuthDeg = Float.NaN
        deviceAzimuthAtMs = 0L
        walkHeadingFilter.reset()
    }

    /**
     * v3.4: 도보 방위 안정화용 회전벡터 센서(`Sensor.TYPE_ROTATION_VECTOR`)를 등록한다.
     * 값은 [deviceAzimuthDeg] 에 두고, 도보 저속일 때만 [walkHeadingFilter] 에 넣어 화살표가 튀지 않게 한다.
     */
    private fun startWalkCompassSensor() {
        if (rotationSensorListener != null) return
        try {
            val sm = getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager ?: return
            val sensor = sm.getDefaultSensor(android.hardware.Sensor.TYPE_ROTATION_VECTOR) ?: return
            val listener = object : android.hardware.SensorEventListener {
                private val rotationMatrix = FloatArray(9)
                override fun onSensorChanged(event: android.hardware.SensorEvent) {
                    if (event.sensor.type != android.hardware.Sensor.TYPE_ROTATION_VECTOR) return
                    try {
                        android.hardware.SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        val az = HeadingSensorMath.azimuthFromRotationMatrix(rotationMatrix)
                        if (az != null) {
                            deviceAzimuthDeg = az.toFloat()
                            deviceAzimuthAtMs = System.currentTimeMillis()
                        }
                    } catch (_: Exception) {
                    }
                }
                override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
            }
            sm.registerListener(
                listener, sensor, android.hardware.SensorManager.SENSOR_DELAY_UI,
                mainHandler
            )
            sensorManager = sm
            rotationSensorListener = listener
            startFusionSensors(sm)
        } catch (e: Exception) {
            Log.w(TAG, "회전벡터 센서 등록 실패: ${e.message}")
        }
    }

    /** v5.9 (6): 가속도(전방)·자이로(z축 각속도) 센서를 등록해 [sensorFusion] 에 넣는다. */
    private fun startFusionSensors(sm: android.hardware.SensorManager) {
        if (fusionSensorListener != null) return
        try {
            val lin = sm.getDefaultSensor(android.hardware.Sensor.TYPE_LINEAR_ACCELERATION)
            val accel = lin ?: sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
            val gyro = sm.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE)
            val gravity = FloatArray(3)
            val listener = object : android.hardware.SensorEventListener {
                override fun onSensorChanged(event: android.hardware.SensorEvent) {
                    try {
                        // v6.0 P0-7: GPS(fixElapsedMs)와 같은 elapsedRealtime 시간축을 쓴다
                        val now = android.os.SystemClock.elapsedRealtime()
                        when (event.sensor.type) {
                            android.hardware.Sensor.TYPE_LINEAR_ACCELERATION,
                            android.hardware.Sensor.TYPE_ACCELEROMETER -> {
                                val v = event.values
                                val ax: Float; val ay: Float
                                if (event.sensor.type == android.hardware.Sensor.TYPE_ACCELEROMETER) {
                                    // 중력 성분을 저역통과로 추정해 뺌
                                    for (i in 0..2) gravity[i] = gravity[i] * 0.9f + v[i] * 0.1f
                                    ax = v[0] - gravity[0]; ay = v[1] - gravity[1]
                                } else { ax = v[0]; ay = v[1] }
                                // 진행 방향(전방) 성분만 쓴다 — v0.90 (W-09): 주행 중 deviceAzimuthDeg(NaN)이면
                                //   기기 y축 대신 **차량 진행 방위**(lastValidHeadingDeg)로 투영한다(거치 방향 무관).
                                val f = HeadingSensorMath.forwardAccelMps2(ax, ay, deviceAzimuthDeg, lastValidHeadingDeg)
                                linearAccelForwardMps2 = f
                                sensorFusion.updateImu(linearAccelForwardMps2, gyroZRadPerSec, now)
                            }
                            android.hardware.Sensor.TYPE_GYROSCOPE -> {
                                gyroZRadPerSec = event.values[2]
                                sensorFusion.updateImu(linearAccelForwardMps2, gyroZRadPerSec, now)
                            }
                        }
                    } catch (_: Exception) {}
                }
                override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
            }
            if (lin != null) {
                // v0.83 (SENSOR-ON-DEMAND-01): 배치 저주기 등록(SENSOR_DELAY_NORMAL)
                sm.registerListener(listener, lin, android.hardware.SensorManager.SENSOR_DELAY_NORMAL, mainHandler)
            } else if (accel != null) {
                // 선형 가속도 센서가 없으면 가속도계를 쓰되 중력 성분을 대충 빼고 전방 성분만 갱신한다(정확도 낮음).
                sm.registerListener(listener, accel, android.hardware.SensorManager.SENSOR_DELAY_NORMAL, mainHandler)
            }
            if (gyro != null) {
                sm.registerListener(listener, gyro, android.hardware.SensorManager.SENSOR_DELAY_NORMAL, mainHandler)
            }
            fusionSensorListener = listener
        } catch (e: Exception) {
            Log.w(TAG, "센서 퓨전 등록 실패: ${e.message}")
        }
    }

    private fun stopFusionSensors() {
        try {
            fusionSensorListener?.let { sm ->
                // 정지 시 센서 해지 — stopWalkCompassSensor 에서 sensorManager 를 비우기 전에 호출한다.
                sensorManager?.unregisterListener(sm)
            }
        } catch (_: Exception) {}
        fusionSensorListener = null
        linearAccelForwardMps2 = 0f
        gyroZRadPerSec = 0f
        sensorFusion.reset()
    }

    private fun stopWalkCompassSensor() {
        stopFusionSensors()
        try {
            rotationSensorListener?.let { sensorManager?.unregisterListener(it) }
        } catch (_: Exception) {
        }
        rotationSensorListener = null
        sensorManager = null
        deviceAzimuthDeg = Float.NaN
        deviceAzimuthAtMs = 0L
        walkHeadingFilter.reset()
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: result.locations.lastOrNull() ?: return
                // v0.70 (opt P1-2): Fused 가 fix 를 주기 시작하면 중복 GPS_PROVIDER 폴백을 해제한다
                if (!fusedFixSeen) {
                    fusedFixSeen = true
                    disableSystemGpsFallback()
                }
                onLocationUpdate(loc)
            }
        }
        startGnssMonitor()

        val fine = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return

        // 1) 시작 즉시 마지막으로 알려진 위치를 반영 — 실내에서도 안경이 바로 위치를 표시한다.
        try {
            fusedLocationClient!!.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        Log.i(TAG, "lastLocation 사용 (정확도 ${loc.accuracy}m)") // v6.0 S4-04: 좌표 로그 제거
                        onLocationUpdate(loc)
                    }
                }
                .addOnFailureListener { e -> Log.w(TAG, "lastLocation 실패: ${e.message}") }
        } catch (e: Exception) {
            Log.w(TAG, "lastLocation 조회 실패: ${e.message}")
        }

        // 2) 정밀(GPS)만 요청한다 — v5.9 (6): Wi-Fi·기지국 기반 balanced(네트워크) 위치 요청은 뺀다.
        //    네트워크 위치가 섞여 GPS 가 몇십 m 튀던 문제를 없앤다.
        //    v2.27: 최고 정밀도(PRIORITY_HIGH_ACCURACY) · 800ms · 최소 이동거리 0m — 일반 내비 앱과 같은 수준.
        //    v3.4: 도보 안내 중에는 600ms · GRANULARITY_FINE · WaitForAccurateLocation 로 더 촘촘하고 정확하게 받는다.
        val walking = isWalkingGuidance
        val fineGranularity = if (fine) Granularity.GRANULARITY_FINE else Granularity.GRANULARITY_PERMISSION_LEVEL
        // v0.80 (GPS-MAP-PRECISION-01): 주행 중 고정밀 위치 요청 500ms(도보 600ms) — GpsPrecisionPolicy 가 정한다
        val highInterval = com.rokid.hud.shared.guide.GpsPrecisionPolicy.updateIntervalMs(walking)
        // v6.2 A3: 최소 간격 500ms · 지연 0ms(2Hz 가능 기기에서 양자화 절반) · 첫 fix 지연 방지(wait=false)
        val highAccuracy = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, highInterval)
            .setMinUpdateIntervalMillis(500L)
            .setMaxUpdateDelayMillis(0L)
            .setMinUpdateDistanceMeters(0f)
            .setWaitForAccurateLocation(false)
            .setGranularity(fineGranularity)
            .build()

        try {
            fusedLocationClient!!.requestLocationUpdates(
                highAccuracy, locationCallback!!, android.os.Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "위치 권한 없음: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "위치 업데이트 요청 실패: ${e.message}")
        }

        // 3) Fused 가 아직 fix 를 주지 못할 때를 대비해 Android 기본 LocationManager 의 GPS 위치만 받는다
        //    (v5.9 (6): NETWORK_PROVIDER 위치 요청은 제거).
        startSystemLocationFallback(fine, coarse)
    }

    /**
     * FusedLocationProvider 의 즉시 대체 경로 — `LocationManager` 의 마지막 위치(GPS/NETWORK/PASSIVE)로
     * 바로 채우고, NETWORK_PROVIDER(실내 Wi‑Fi·기지국 기반) 업데이트도 함께 등록한다.
     * 위치가 이미 있으면 더 새·더 정확한 fix 만 반영해 Fused 결과를 덮어쓰지 않는다.
     */
    /** v0.70 (opt P1-2): Fused fix 수신 후 중복 LocationManager GPS_PROVIDER 수신 해제. */
    private fun disableSystemGpsFallback() {
        try {
            systemLocationListener?.let { l -> systemLocationManager?.removeUpdates(l) }
        } catch (_: Exception) {}
        systemLocationListener = null
        Log.i(TAG, "Fused fix 수신 — LocationManager GPS_PROVIDER 폴백 해제")
    }

    @SuppressLint("MissingPermission")
    private fun startSystemLocationFallback(fine: Boolean, coarse: Boolean) {
        if (!fine && !coarse) return
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return
            systemLocationManager = lm

            if (!hasLocationFix) {
                // v5.9 (6): NETWORK_PROVIDER(기지국·Wi-Fi) 마지막 위치는 쓰지 않는다 — GPS 우선.
                for (provider in listOf(
                    android.location.LocationManager.GPS_PROVIDER,
                    android.location.LocationManager.PASSIVE_PROVIDER
                )) {
                    val loc = try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null } ?: continue
                    if (hasLocationFix) break
                    if (loc.provider?.contains("network", ignoreCase = true) == true) continue
                    Log.i(TAG, "LocationManager($provider) 마지막 위치 사용 (정확도 ${loc.accuracy}m)")
                    onLocationUpdate(loc)
                }
            }

            val listener = object : android.location.LocationListener {
                override fun onLocationChanged(loc: Location) {
                    // Fused 가 더 최신·정확한 위치를 이미 주고 있으면 건너뛴다.
                    if (loc.time > 0 && lastFixTimeMs > 0 && loc.time < lastFixTimeMs - 2000) return
                    // v5.9 (6): NETWORK_PROVIDER(기지국·Wi-Fi) 위치는 정밀 내비에 받지 않는다.
                    if ((loc.provider ?: "").contains("network", ignoreCase = true)) return
                    // v5.9 (6): 정확도 필터 강화 — 25m 를 넘거나 지금보다 크게 나쁜 fix 는 버린다.
                    val limit = (if (isWalkingGuidance) lastAccuracy * 1.1f + 3f else lastAccuracy * 1.1f + 6f)
                        .coerceAtMost(25f)
                    if (hasLocationFix && loc.accuracy > limit) return
                    Log.i(TAG, "LocationManager 위치 사용 (정확도 ${loc.accuracy}m)")
                    onLocationUpdate(loc)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            systemLocationListener = listener
            val gpsInterval = com.rokid.hud.shared.guide.GpsPrecisionPolicy.updateIntervalMs(isWalkingGuidance)
            if (fine) {
                try {
                    lm.requestLocationUpdates(
                        android.location.LocationManager.GPS_PROVIDER,
                        gpsInterval, 0f, listener, android.os.Looper.getMainLooper()
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "GPS_PROVIDER 위치 요청 실패: ${e.message}")
                }
            }
            // v5.9 (6): NETWORK_PROVIDER 위치 요청 제거 — 기지국·Wi-Fi 위치가 GPS 를 덮던 원인.
            // v6.4.1: 다만 GPS fix 가 아직 한 번도 없을 때(실내 창가 출발)만 최근 NETWORK 위치 1건을 쓴다.
            if (!hasLocationFix) applyNetworkDepartureFallback()
        } catch (e: Exception) {
            Log.w(TAG, "LocationManager 대체 위치 수신 실패: ${e.message}")
        }
    }

    /**
     * v6.4.1: **실내 창가 출발 지원** — GPS fix 가 아직 한 번도 없을 때만(`lastLat==0 && lastLng==0`)
     * `LocationManager.NETWORK_PROVIDER` 의 최근 위치 1건을 출발·경로 계산용 초기 위치로 반영한다.
     * v5.9 원칙 유지: GPS fix 가 들어오는 즉시 GPS 전용으로 자동 전환하고 주행 중에는 기지국·Wi-Fi 위치를 받지 않는다.
     * @return 반영했으면 true
     */
    @SuppressLint("MissingPermission")
    private fun applyNetworkDepartureFallback(): Boolean {
        if (isDemoRunning()) return false
        if (hasLocationFix || everHadGpsFix || networkDepartureActive) return false
        return try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return false
            val loc = try {
                lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
            } catch (_: Exception) {
                null
            } ?: return false
            applyNetworkLocation(loc)
        } catch (e: Exception) {
            Log.w(TAG, "기지국 초기 위치 조회 실패: ${e.message}")
            false
        }
    }

    /** 실제 Location 1건을 정책으로 검사해 출발 전 초기 위치로 반영한다. */
    private fun applyNetworkLocation(loc: Location): Boolean {
        val now = System.currentTimeMillis()
        val ageMs = if (loc.time > 0L) now - loc.time else Long.MAX_VALUE
        val acc = if (loc.hasAccuracy()) loc.accuracy else -1f
        val inKorea = MapDefaultCenterPolicy.isInKorea(loc.latitude, loc.longitude)
        if (!NetworkDepartureFallbackPolicy.canUseForDeparture(
                hasGpsFix = hasLocationFix || everHadGpsFix,
                provider = loc.provider.orEmpty(),
                accuracyM = acc,
                ageMs = ageMs,
                inKorea = inKorea
            )
        ) return false
        lastLat = loc.latitude
        lastLng = loc.longitude
        lastBearing = if (loc.hasBearing()) loc.bearing else 0f
        lastSpeed = 0f
        lastAccuracy = loc.accuracy
        // GPS fix 가 아니므로 lastFixWallMs 는 갱신하지 않는다 (GPS 최신성 판정을 속이지 않는다)
        networkDepartureActive = true
        Log.i(TAG, "출발 전 기지국·Wi-Fi 초기 위치 사용 (정확도 ${loc.accuracy}m, 나이 ${ageMs}ms) — GPS fix 오면 자동 전환")
        broadcastState(force = true)
        return true
    }

    // ── v5.0: 신호등 정보 · 자동 확대 · 주의 구간 · 2.5D 분기 ───────────────────

    /** v5.0: 신호등 정보 표시 스위치(기본 ON). v5.1: 틱마다 EncryptedSharedPreferences 를 읽지 않게 캐시 조회. */
    fun signalDisplayOn(): Boolean = try { SignalDisplaySetting.loadCached(applicationContext) } catch (_: Exception) { SignalDisplaySetting.DEFAULT_ON }

    /** v5.0: 확장 안내(2.5D 분기·자동 확대·터널 아치) 스위치(기본 ON). v5.1: 캐시 조회. */
    fun v5ExtrasOn(): Boolean = try { V5ExtrasSetting.loadCached(applicationContext) } catch (_: Exception) { V5ExtrasSetting.DEFAULT_ON }

    /** v5.0: 자동 확대 강도(0..1) — 폰 지도가 목표 줌을 정할 때 읽는다. */
    fun dynamicZoomBoost(): Float = if (v5ExtrasOn()) dynamicZoomTracker.boost else 0f

    /** v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`): 벡터지도 3D 기울기 판정용 현재 속도(km/h). */
    fun speedKmhNow(): Double = lastSpeed.coerceAtLeast(0f) * 3.6

    /** v0.81 (MAP-SPEED-AUTO-ZOOM-01): 차량 속도 자동 확대·축소 배율 — 저속 ×1.22 · 중속 ×1 · 고속 ×0.86(히스테리시스 ±5km/h) */
    @Volatile private var speedZoomTier: com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.Tier? = null
    fun speedZoomFactor(): Float {
        if (!v5ExtrasOn()) return 1f
        val tier = com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.nextTier(
            lastSpeed.toDouble() * 3.6, speedZoomTier
        )
        speedZoomTier = tier
        return com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.zoomFactor(tier)
    }

    /**
     * v0.79 (JUNCTION-AUTO-ZOOM-01): 좌회전·우회전 등 교차로 진입 자동 확대 강도(0..1) — 폰 지도가 읽는다.
     * 회전을 통과하면(다음 스텝이 직진이거나 거리가 멀어) 0 → 원래 축척으로 돌아온다.
     */
    fun junctionZoomLevel(): Float {
        if (isDemoRunning()) return 0f
        if (!isDrivingGuidance()) return 0f
        val nav = navigationManager ?: return 0f
        if (!nav.isNavigating) return 0f
        return try {
            val (lat, lng) = getLastLocation()
            val dist = nav.getDisplayDistanceToNextStep(lat, lng)
            val speedKmh = lastSpeed.coerceAtLeast(0f) * 3.6f
            com.rokid.hud.shared.guide.JunctionAutoZoomPolicy.zoomLevel(
                dist, nav.currentManeuver, nav.currentInstruction, speedKmh
            )
        } catch (_: Exception) { 0f }
    }

    /** v5.0: 폰 배너용 신호등 배지 — `[▲ 진행 12s] 직진 · 참고용 · 실제 신호등 확인 필수`. 없으면 null. */
    fun signalBannerText(): String? {
        if (!signalDisplayOn()) return null
        val badge = com.rokid.hud.shared.guide.SignalDisplayPolicy.badgeText(signalState, signalRemainSec, signalEstimated)
        if (badge.isBlank()) return null
        val label = signalLabel.trim()
        val source = com.rokid.hud.shared.guide.SignalDisplayPolicy.sourceLabel(signalSource, signalEstimated)
        val caution = com.rokid.hud.shared.guide.SignalDisplayPolicy.CAUTION_TEXT
        val head = buildString {
            append(badge)
            if (label.isNotEmpty()) append(" ").append(label)
            if (source.isNotEmpty()) append(" (").append(source).append(")")
        }
        return "$head · $caution"
    }

    /** v5.0: 터널 아치 포털 그래픽을 띄울 터널 이름 — 확장 안내 ON · 터널 진입 중일 때. 아니면 null. */
    fun tunnelPortalName(): String? {
        if (!v5ExtrasOn()) return null
        if (lastStructureKind != StructureKind.TUNNEL.key) return null
        return lastStructureName.trim().ifBlank { "터널" }
    }

    /**
     * v5.0: 폰 2.5D 차선 분기 다이어그램 모델 — 교차로·IC/JC·진출입로 400m 안, 확장 안내 ON 일 때만 보인다.
     * 모의주행에서도 같은 규칙으로 동작한다.
     */
    fun laneBranchModel(): LaneBranchModel {
        if (!v5ExtrasOn()) return LaneBranchModel.HIDDEN
        demoPlayer?.let { player ->
            if (player.mode != TravelMode.DRIVING) return LaneBranchModel.HIDDEN
            val elapsed = (System.currentTimeMillis() - demoStartedAtMs).toInt()
            val frame = player.frameAt(elapsed)
            return LaneBranchPolicy.build(frame.distToNextStep, frame.maneuver, frame.instruction, frame.laneTurns)
        }
        val nav = navigationManager ?: return LaneBranchModel.HIDDEN
        if (!nav.isNavigating || nav.activeModeKey != TravelMode.DRIVING.key) return LaneBranchModel.HIDDEN
        val (lat, lng) = getLastLocation()
        // v0.70 (LA-05): 거리·방향·문구·차선을 모두 **같은 회전(currentGuidanceTurn)** 기준으로 맞추고,
        //   차선은 8초 게이트 없는 rawLaneTurnsAt 을 쓴다(안경 기본 4칸과 통일).
        val turn = nav.currentGuidanceTurn(lat, lng)
        val dist = turn?.distanceM ?: nav.getDisplayDistanceToNextStep(lat, lng)
        val step = turn?.step ?: nav.steps.getOrNull(nav.currentStepIndex) ?: return LaneBranchModel.HIDDEN
        return LaneBranchPolicy.build(dist, step.maneuver, step.instruction, nav.rawLaneTurnsAt(lat, lng))
    }

    private data class V5State(
        val signalState: String, val signalRemainSec: Int, val signalLabel: String,
        val signalEstimated: Boolean = false, val signalSource: String = "",
        val dynamicZoom: Float,
        val cautionKind: String, val cautionText: String, val cautionDistM: Int,
        val v5Extras: Boolean
    )

    /** v5.0 상태 계산 — 실시간 신호등 배지 · 자동 확대 강도(0..1) · 주의 배지. 주행 중에만 값이 찬다. */
    private fun computeV5State(
        driving: Boolean,
        nowMs: Long,
        lat: Double,
        lng: Double,
        headingDeg: Float,
        distToNext: Double,
        structureKind: String?,
        underpass: String?,
        highwayEntry: String?
    ): V5State {
        val v5On = v5ExtrasOn()
        val sigOn = driving && signalDisplayOn()
        val navForV5 = navigationManager
        if (sigOn) {
            val step = navForV5?.steps?.getOrNull(navForV5.currentStepIndex)
            TrafficSignalClient.refresh(applicationContext, lat, lng, headingDeg, step?.maneuver)
            val reading = TrafficSignalClient.latest(nowMs)
            // v0.82 (#11 SIGNAL-DIRECTION-COUNTDOWN-01): 교차로 앞/뒤·통과 판정 — 지나간 교차로·범위 밖이면 즉시 소거
            // v0.83 (SIGNAL-BADGE-INTERSECTION-ANCHOR-01): 기준을 "다음 안내 회전점"이 아니라 **실제 신호를 가져온 교차로 좌표**로 통일
            val sigTurn = navForV5?.currentGuidanceTurn(lat, lng)
            val hasInterAnchor = reading != null && (reading.interLat != 0.0 || reading.interLng != 0.0)
            val anchorLat = if (hasInterAnchor) reading!!.interLat else sigTurn?.step?.locationLat ?: 0.0
            val anchorLng = if (hasInterAnchor) reading!!.interLng else sigTurn?.step?.locationLng ?: 0.0
            val sigAhead = com.rokid.hud.shared.guide.SignalDirectionCountdownPolicy.isIntersectionAhead(
                lat, lng, headingDeg, anchorLat, anchorLng
            )
            if (reading != null && sigAhead) {
                signalState = reading.state
                signalRemainSec = reading.remainSec
                signalLabel = reading.label
                signalEstimated = reading.estimated
                signalSource = reading.source
            } else {
                if (reading != null && !sigAhead) TrafficSignalClient.clearOnLeave()
                signalState = ""
                signalRemainSec = -1
                signalLabel = ""
                signalEstimated = false
                signalSource = ""
            }
        } else {
            signalState = ""
            signalRemainSec = -1
            signalLabel = ""
            signalEstimated = false
            signalSource = ""
        }
        val nav = navForV5
        val step = nav?.steps?.getOrNull(nav.currentStepIndex)
        val target = driving && v5On && DynamicZoomPolicy.isZoomTarget(
            distToNext,
            maneuver = step?.maneuver,
            instruction = step?.instruction,
            structureKind = structureKind,
            underpass = underpass,
            highwayEntry = highwayEntry
        )
        val boost = if (v5On) dynamicZoomTracker.update(target, nowMs) else {
            dynamicZoomTracker.reset()
            0f
        }
        return V5State(
            signalState = if (sigOn) signalState else "",
            signalRemainSec = if (sigOn) signalRemainSec else -1,
            signalLabel = if (sigOn) signalLabel else "",
            signalEstimated = if (sigOn) signalEstimated else false,
            signalSource = if (sigOn) signalSource else "",
            dynamicZoom = boost,
            cautionKind = if (driving) cautionKind else "",
            cautionText = if (driving) cautionText else "",
            cautionDistM = if (driving) cautionDistM else -1,
            v5Extras = v5On
        )
    }

    /** 현재 stored 위치·속도·제한속도로 안경 State 메시지를 만든다. 위치를 아직 모르면 null. */
    // ── v0.69 (6·8): 현재 위치 행정동 · 출발/도착 상세 명칭 · 건물 외곽선 ─────────────

    /**
     * v0.69 (6): 현재 위치 표시 — 고속도로면 고속도로명, 일반도로면 시·도 군·구·동.
     * 행정동은 백그라운드 역지오코딩(약 150m 이동 또는 45초마다) 캐시를 쓰고,
     * 없으면(오프라인·실패) 기존 roadName 으로 안전 폴백한다.
     */
    /** v0.98 (#5 A3): 주변 대형 건물 외곽선 — 실주행·모의주행 공용 헬퍼(두 State 빌더가 같은 값을 쓴다). */
    private fun nearbyOutlineFor(lat: Double, lng: Double, active: Boolean): String {
        if (!active) return ""
        return try { NearbyBuildingClient.outlineForHud(lat, lng) } catch (_: Exception) { "" }
    }

    private fun computeLocationLabel(
        lat: Double, lng: Double, roadClass: String, roadName: String, highwayGuide: HighwayGuide?,
        demo: Boolean = false
    ): String {
        val guideText = if (highwayGuide != null) V53HighwayGuidancePolicy.hudText(highwayGuide) else ""
        val highway = roadClass.trim().lowercase() == "highway" || LocationLabelPolicy.isHighwayName(roadName)
        if (!highway) updateAdminLabelAsync(lat, lng, demo = demo)
        // v0.98 (#5 A4): 역지오코딩 행정동이 공란이면 OSM place(동·읍·면) 이름으로 폴백한다(합성 없음).
        val admin = adminLabelCache.ifBlank { try { PlaceNeighborhoodClient.cached(lat, lng) } catch (_: Exception) { "" } }
        return LocationLabelPolicy.locationLabelFor(roadClass, roadName, admin, guideText)
    }

    /**
     * v0.84 (DEMO-REVGEOCODE-THROTTLE-01): 모의주행은 250ms 틱마다 이동 거리가 크게 늘어(압축 재생)
     * Naver 역지오코딩이 초당 여러 번 나가던 것을 막는다 — 데모에서는 최소 간격 8초·이동 400m 로 제한.
     */
    private fun updateAdminLabelAsync(lat: Double, lng: Double, demo: Boolean = false) {
        if ((lat == 0.0 && lng == 0.0) || adminLookupRunning) return
        val now = System.currentTimeMillis()
        val first = adminLabelLat == 0.0 && adminLabelLng == 0.0
        val moved = first || haversineM(lat, lng, adminLabelLat, adminLabelLng) > (if (demo) 400.0 else 150.0)
        if (demo) {
            if (now - adminLabelAtMs < 8_000L || !moved) return
        } else {
            if (!moved && now - adminLabelAtMs < 45_000L) return
        }
        adminLookupRunning = true
        adminLabelLat = lat; adminLabelLng = lng; adminLabelAtMs = now
        Thread {
            try {
                val info = PlaceDetailClient.reverse(applicationContext, lat, lng)
                if (info.adminLabel.isNotBlank()) {
                    adminLabelCache = info.adminLabel
                } else {
                    // v1.00 (#2 `v1.00-USER-KEY-PUBLIC-APIS-01`): 브이월드 키가 있을 때만 역지오코딩 폴백(비면 즉시 null — 무요청).
                    //   약관상 응답을 저장하지 않는다(메모리 캐시만).
                    val vw = try { PublicUserKeyClients.reverseGeocodeVWorld(applicationContext, lat, lng) } catch (_: Exception) { null }
                    if (!vw.isNullOrBlank()) adminLabelCache = vw
                }
            } catch (_: Exception) {
            } finally {
                adminLookupRunning = false
            }
        }.start()
    }

    /**
     * v0.69 (8): 출발지(현재 위치)와 도착지의 상세 명칭(건물명·관공서명·주차장명 + 행정동)과
     * 건물 외곽선(OSM building 폴리곤)을 백그라운드로 준비한다. 실패하면 빈 문자열로 둔다.
     */
    private fun loadPlaceDetailsAsync(destLat: Double, destLng: Double) {
        val gen = ++placeDetailGen
        val oLat = if (lastLat != 0.0 || lastLng != 0.0) lastLat else 0.0
        val oLng = if (lastLat != 0.0 || lastLng != 0.0) lastLng else 0.0
        val dName = destinationName
        originDetail = ""; destDetail = ""; originOutline = ""; destOutline = ""; nearbyOutline = ""
        Thread {
            try {
                val o = if (oLat != 0.0 || oLng != 0.0) PlaceDetailClient.detailAndOutline(applicationContext, oLat, oLng, "") else Pair("", "")
                val d = PlaceDetailClient.detailAndOutline(applicationContext, destLat, destLng, dName)
                if (gen != placeDetailGen) return@Thread
                originDetail = o.first
                originOutline = o.second
                destDetail = d.first
                destOutline = d.second
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun currentStateMessage(): StateMessage? {
        val nav = navigationManager
        val hasFix = lastLat != 0.0 || lastLng != 0.0
        // 좌표가 한 번도 없어도 대중교통 시간 추정 안내가 있으면 상태를 보낸다(터널 진입 직후 등).
        if (!hasFix && (nav == null || !nav.isNavigating || nav.transitStopInfo.isEmpty())) return null
        // v2.27: 스냅된 위치·방위·도로 구분을 쓴다.
        val pos = nav?.displayState()
        val lat = pos?.lat ?: lastLat
        val lng = pos?.lng ?: lastLng
        // v3.6: Heading-Up — 진행 방위가 없거나 정지·데드밴드 중이면 0°로 튀지 않고 직전 유효 방위를 유지한다.
        val rawBearing = resolveDisplayBearing(pos, lastBearing, lastSpeed)
        // v3.4: 도보 안내 중이면 평활한 방위(회전벡터 센서 반영)로 화살표·지도가 튀지 않게 한다.
        val bearing = if (nav?.activeModeKey == TravelMode.WALKING.key && walkHeadingFilter.headingDeg.isFinite()) {
            walkHeadingFilter.headingDeg.toFloat()
        } else rawBearing
        val distToNext = if (hasFix) {
            nav?.getDisplayDistanceToNextStep(lat, lng) ?: -1.0
        } else {
            nav?.timeBasedRemainingDistanceM() ?: -1.0
        }
        val driving = isDrivingGuidance()
        val speedKmh = lastSpeed.coerceAtLeast(0f) * 3.6f
        val roadClassRaw = if (driving) pos?.roadClass ?: RoadClass.GENERAL else RoadClass.GENERAL
        val roadNameRaw = if (driving) pos?.roadName.orEmpty() else ""
        // v6.4 지시 2: 램프 이력·연속 속도·표준노드링크 등급·정확도·표고·방위를 점수화해
        //   경인고속도로 진입 시 평행 국도(일반도로) 오인식을 보정한다.
        val roadDecision = if (driving && hasFix) resolveRoadClassDecision(
            roadClassRaw, roadNameRaw, speedKmh, lastAccuracy, lat, lng,
            headingDeg = lastValidHeadingDeg, tangentDeg = bearing,
            instruction = nav?.currentInstruction.orEmpty()
        ) else RoadClassDecision(roadClassRaw, roadNameRaw, false)
        val roadClass = roadDecision.roadClass
        val roadName = roadDecision.roadName
        var speedLimit = if (hasFix) effectiveSpeedLimitKmh(lat, lng) else -1
        // 도로 제한속도를 모를 때는 전방 카메라 제한속도로 보완한다(모순 방지: 도로 값이 있으면 그대로).
        if (speedLimit <= 0 && driving && cameraLimitKmh > 0) speedLimit = cameraLimitKmh
        // v0.79 (SPEED-DIAG-LIMIT10-RANGE-01): 10km/h 저속 제한이 전방 300m 유효 카메라의 본선 제한(>=30)을 덮지 않는다
        if (driving) speedLimit = com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.guardLowSpeedLimit(
            speedLimit, cameraAheadActive, cameraAheadDistM, cameraAheadLimitKmh
        )
        // v2.27: 고속도로 구간 제한속도 보정(옆 일반도로 오인 방지)
        if (driving) speedLimit = HighwayClassifier.effectiveSpeedLimitKmh(speedLimit, roadClass)
        // v6.0 H1-07: 구간단속 제한속도는 고속도로 기본값(100)으로 덮지 않는다
        if (driving && sectionTracker.isActive && sectionLimitKmh > 0 && !inSchoolZone) speedLimit = sectionLimitKmh
        if (hasFix && speedLimit > 0 && driving) currentLimitKmh = speedLimit
        val overSpeed = speedLimit > 0 && speedKmh > speedLimit + overspeedToleranceKmh()
        val camDist = if (driving) cameraDistM else -1
        val camLimit = if (driving) cameraLimitKmh else -1
        // v2.24: 안경 교차로 집중 지도가 쓸 다음 회전 지점 좌표
        val turn = if (driving && hasFix) nav?.currentGuidanceTurn(lat, lng) else null
        // v2.28: 지하차도·고속도로 진입 상태(배지·경고 밴드)와 차선 박스 코드
        val entry = if (driving && hasFix) nav?.entryGuidance(lat, lng) else null
        // v4.6: 고가·터널·진출·합류 구조물 예고 — 안경 미니맵 강조용
        // v0.84 (LONG-SECTION-NAME-PERSIST-01): 진입한 긴 구간(대교·터널·지하차도·고가) 이름을 진출할 때까지 유지
        val detectedStructure = if (driving && hasFix) nav?.structureAt(lat, lng) else null
        val detKind = when {
            entry?.underpass?.isActive == true -> "underpass"
            else -> detectedStructure?.first?.key
        }
        val detName = if (detKind == "underpass") entry?.underpassName.orEmpty() else detectedStructure?.second
        liveSection = LongSectionNamePolicy.update(
            liveSection, detKind, detName, roadName, System.currentTimeMillis(), driving && hasFix
        )
        val structure = if (liveSection.active && liveSection.kind != "underpass")
            Pair(StructureKind.fromKey(liveSection.kind), liveSection.name) else if (!liveSection.active) detectedStructure else null
        // v5.3 (#4·#5): 고속도로·IC/JC 진입·진출 안내 한 줄
        val highwayGuide = if (driving && hasFix) nav?.highwayGuideAt(lat, lng) else null
        cachedHighwayGuide = highwayGuide
        lastHighwayGuideText = if (highwayGuide != null) V53HighwayGuidancePolicy.displayText(highwayGuide, turn?.distanceM ?: -1.0) else ""
        val laneTurns = if (driving && hasFix) nav?.laneTurnsAt(lat, lng).orEmpty() else ""
        // v0.73 (LANE-01 / CENTER-01): 공개 차선 자료 검증 플래그 · 가운데 보조 줄 중간 경유 지점
        val lanePublic = if (driving && hasFix) nav?.lanePublicAt(lat, lng) == true else false
        // v0.83 (TRIPLE-LANE-LABEL-OFFSET-01): 5칸 초과 절단 offset
        val laneOffset = if (driving && hasFix) (nav?.laneTurnsOffsetAt(lat, lng) ?: 0) else 0
        val viaPoints = if (driving && hasFix) nav?.viaPointsLabel(lat, lng).orEmpty() else ""
        // v6.7 (7): 고속도로 이정표 — 전방 주요 IC/JC 최대 3개 + 남은 거리(실제 경로 스텝 기반)
        // v6.8 (A-04): tmapRoadCategory 0/1(고속국도·도시고속)도 이정표 표시 조건에 넣는다(경인고속 국도 오인식 보완)
        // v0.92 (OPT-08): 리싱크 빌더와 같은 공용 조건([StateBuilderParityPolicy.highwayAheadsGate])
        val highwayAheads = if (driving && hasFix && StateBuilderParityPolicy.highwayAheadsGate(
                roadClass.isHighway, highwayGuide != null, entry?.highway?.key.orEmpty(), tmapRoadCategory
            )) {
            nav?.highwayAheads(lat, lng).orEmpty()
        } else emptyList()
        // v0.69 (1·3): 안내 문장의 `대각선` 을 방향 표기로 보완한 뒤, 속도별 탄력 거리(300~1000m) 밖은 직진으로 둔다
        // v0.71 (HUD-01): 원본 길안내(현재 스텝 = 음성안내·하단 안내와 같은 SSOT)를 기준으로 — 직전 회전을
        //   물고 있는 GuidanceTurnTracker 와 어긋나 중앙 화살표만 우회전으로 뜨던 불일치 교정
        // v0.76 (CENTER-CLEAR-TURN-01): 방금 안내한 회전을 지나면 지난 회전 방향·문구를 지우고 다가오는 다음 회전만 보여 준다.
        val turnPassedNow = driving && nav?.isCurrentTurnPassed() == true
        // v0.77 (CLEAR-DEPART-TEXT-01): 출발 스텝(0번)을 실제로 벗어나면 "출발 — …" 글자를 즉시 지운다
        val departClearedNow = driving && nav?.isDepartStepCleared() == true
        val turnClearedNow = turnPassedNow || departClearedNow
        val nextTurn = if (driving && hasFix) nav?.nextTurnPreview(lat, lng) else null
        // v0.77 (TURN-SPEED-LOOKAHEAD-01): 속도별 탄력 거리 안에서 미리 보여 줄 다가오는 회전(지금 스텝과 다를 때만)
        val turnAhead = if (driving && hasFix) nav?.turnAhead(lat, lng) else null
        // v0.90 (S2-N01): HUD 가 가리키는 **안내 스텝** 기준 문구 — 회전 통과 직후엔 다음 스텝(turn.step),
        //   150m 전진 후엔 그 스텝(= currentStep). 지나온 스텝 문구가 다음 회전 도식·제목에 섞이지 않게 한다.
        val guidanceStep = turn?.step ?: nav?.currentStep
        val guidanceInstr = guidanceStep?.instruction.orEmpty()
        // v0.92 (#2): 다다음 회전 안내문 — 안경 2단 `이어서 ○○` 표지·연속 분기 도식 좌우 판독
        val nextTurnInstructionNow = if (driving && hasFix) nav?.nextTurnStep(lat, lng)?.instruction.orEmpty() else ""
        // v0.78 (ROUNDABOUT-DIAGRAM-01): 회전교차로 출구 번호 — 실제 안내문에서만 파싱(없으면 -1)
        val roundaboutExitNow = if (driving) {
            com.rokid.hud.shared.guide.RoundaboutPolicy.exitNumber(guidanceInstr) ?: -1
        } else -1
        // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 노선번호 방패용 OSM ref — 이미 조회해 캐시된 회전 지점 값만 읽는다(추가 호출 0)
        val roadRefNow = if (driving) {
            val cs = nav?.steps?.getOrNull(nav.currentStepIndex)
            (turn?.step ?: cs)?.let { TurnLandmarkClient.cached(it.locationLat, it.locationLng)?.ref }.orEmpty()
        } else ""
        // v0.78 (DOUBLE-JCT-DIAGRAM-01): 고속도로 400m 안 2연속 분기 도식 상태 — rawManeuver 를 쓴다(아래에서 계산)
        // v0.78 (TUNNEL-DR-01): 터널 안 GPS 끊김(>5초) → 마지막 유효 속도로 남은 거리 추정 · 상태줄 `GPS 끊김 · 추정`
        val nowForTunnel = System.currentTimeMillis()
        val inTunnelNow = driving && com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.isInTunnel(
            structure?.first?.key, structure?.second, guidanceInstr
        )
        val gpsAgeNow = if (lastFixWallMs > 0) nowForTunnel - lastFixWallMs else 0L
        val tunnelEst = if (inTunnelNow) com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.estimate(
            inTunnel = true, gpsAgeMs = gpsAgeNow,
            anchorDistM = tunnelDrAnchorDistM, anchorAtMs = tunnelDrAnchorAtMs,
            speedMps = tunnelDrAnchorSpeedMps, nowMs = nowForTunnel
        ) else null
        if (inTunnelNow && tunnelEst == null && hasFix && distToNext >= 0.0) {
            tunnelDrAnchorAtMs = lastFixWallMs
            tunnelDrAnchorDistM = distToNext
            tunnelDrAnchorSpeedMps = lastSpeed
        }
        val tunnelEstActive = tunnelEst != null
        val distToNextForState = if (tunnelEst != null) tunnelEst.estimatedDistM else distToNext
        val gpsQualityForState = if (tunnelEstActive) "poor" else gpsQualityKey()
        val rawManeuver = if (driving) {
            if (turnClearedNow) com.rokid.hud.shared.guide.CenterTurnClearPolicy.effectiveNextManeuver(
                true, turnAhead?.step?.maneuver ?: nextTurn?.maneuver,
                turnAhead?.let { com.rokid.hud.phone.NextTurnPreviewPolicy.roundMeters(it.distanceM) } ?: (nextTurn?.distanceM ?: -1)
            ) else com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
                nav?.currentManeuver.orEmpty(),
                nav?.currentInstruction.orEmpty()
            )
        } else ""
        // v0.78 (DOUBLE-JCT-DIAGRAM-01): 고속도로 400m 안 2연속 분기 도식 상태
        val doubleJctEncoded = if (driving && hasFix) {
            val nextStep = nav?.nextTurnStep(lat, lng)
            com.rokid.hud.shared.guide.DoubleJctPolicy.encode(
                com.rokid.hud.shared.guide.DoubleJctPolicy.build(
                    highway = com.rokid.hud.shared.guide.DoubleJctPolicy.isHighwayContext(
                        roadClass.key, roadName, highwayGuide?.kind?.key.orEmpty(), highwayGuide?.kind?.key.orEmpty()
                    ),
                    firstManeuver = (rawManeuver + " " + highwaySideKey(highwayGuide)).trim(),
                    firstDistM = distToNext,
                    firstInstruction = guidanceInstr,
                    secondManeuver = nextTurn?.maneuver,
                    secondInstruction = nextStep?.instruction.orEmpty(),
                    gapM = nextTurn?.distanceM?.toDouble() ?: -1.0
                )
            )
        } else ""
        val stateManeuver = if (driving) com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay(
            rawManeuver,
            distToNext,
            speedKmh.toDouble()
        ) else ""
        // v0.69 (6): 현재 주행 위치/도로명 — 고속도로명 또는 시·도 군·구·동
        val locationLabel = if (driving) computeLocationLabel(lat, lng, roadClass.key, roadName, highwayGuide) else ""
        // v5.2 (#13): 음성으로 등록한 도로 알림(공사중 그림 아이콘 등) — 가까운 것 하나
        // v0.82 (#6): 진행 방향 뒤쪽 알림은 제외(방향 필터)
        val roadAlert = if (driving && hasFix) roadAlertStore.ahead(lat, lng, headingDeg = bearing) else null
        // v0.82 (#4): 150m 안 연속 진입로·헷갈리는 구조물 분기 — `주의요망` 강조
        val confusingForkNow = if (driving && hasFix) StateBuilderParityPolicy.confusingFork(
            highway = com.rokid.hud.shared.guide.DoubleJctPolicy.isHighwayContext(
                roadClass.key, roadName, highwayGuide?.kind?.key.orEmpty(), highwayGuide?.kind?.key.orEmpty()
            ),
            structureKind = structure?.first?.key, underpass = entry?.underpass?.key, highwayEntry = entry?.highway?.key,
            instruction = guidanceInstr, rawManeuver = rawManeuver,
            highwaySide = highwaySideKey(highwayGuide),
            nextManeuver = nextTurn?.maneuver, nextGapM = nextTurn?.distanceM?.toDouble() ?: -1.0,
            nextInstruction = nextTurnInstructionNow
        ) else null
        // v3.0: 도착까지 남은 예상 시간(분) — 안경 3분할 HUD 도착 예정 시각
        // v0.74 (LEFT-ETA-01): 도착 시각은 도보·대중교통·자전거에도 보낸다(왼쪽 칸 24시간 HH:mm + 소요시간)
        val etaMinutes = nav?.remainingEtaMinutes() ?: -1
        // v5.0: 신호등 배지 · 자동 확대 · 주의 배지
        val v5 = computeV5State(
            driving, System.currentTimeMillis(), lat, lng, bearing, distToNext,
            structure?.first?.key, entry?.underpass?.key, entry?.highway?.key
        )
        lastStructureKind = structure?.first?.key.orEmpty()
        lastStructureName = structure?.second.orEmpty()
        val outlinePair = outlineBudgetPair(originOutline, destOutline)
        // v0.79 (JUNCTION-AUTO-ZOOM-01): 좌회전·우회전 등 교차로 진입 전 자동 확대 강도(0..1) — 통과하면 0(원래 축척 복귀)
        val junctionZoomNow = if (driving) com.rokid.hud.shared.guide.JunctionAutoZoomPolicy.zoomLevel(
            distToNext, rawManeuver, guidanceInstr, speedKmh
        ) else 0f
        return StateMessage(
            lat, lng, bearing, lastSpeed, lastAccuracy,
            speedLimitKmh = speedLimit, distToNextStep = distToNextForState, overSpeed = overSpeed,
            transitStopInfo = nav?.transitStopInfo ?: "",
            // v5.3 (#1): 대중교통 승차 안내 배너 · 고속도로·IC/JC 안내 한 줄
            transitBoardText = nav?.transitBoardText.orEmpty(),
            highwayGuide = if (highwayGuide != null) V53HighwayGuidancePolicy.hudText(highwayGuide) else "",
            highwayGuideKind = highwayGuide?.kind?.key.orEmpty(),
            highwayGuideSide = highwaySideKey(highwayGuide),
            travelMode = nav?.activeModeKey ?: "",
            gpsQuality = gpsQualityForState,
            cameraDistM = camDist,
            cameraLimitKmh = camLimit,
            cameraIsMobile = driving && cameraIsMobileFlag,
            sectionRemainingM = if (driving) sectionRemainingM else -1,
            sectionAvgKmh = if (driving) sectionAvgKmh else -1f,
            schoolZoneDistM = if (driving) schoolZoneDistM else -1,
            schoolZoneName = if (driving) schoolZoneName else "",
            inSchoolZone = driving && inSchoolZone,
            turnLat = turn?.step?.locationLat ?: 0.0,
            turnLng = turn?.step?.locationLng ?: 0.0,
            roadClass = if (driving) roadClass.key else "",
            roadName = roadName,
            laneTurns = laneTurns,
            lanePublic = lanePublic,
            laneOffset = laneOffset,
            headingUpMap = headingUpNow(),
            batteryBottom = batteryBottomNow(),
            viaPoints = viaPoints,
            // v0.84 (LONG-SECTION-NAME-PERSIST-01): 지하차도도 진출 전까지 이름 유지
            underpass = if (liveSection.active && liveSection.kind == "underpass") "enter" else entry?.underpass?.key.orEmpty(),
            underpassName = if (liveSection.active && liveSection.kind == "underpass") liveSection.name else entry?.underpassName.orEmpty(),
            highwayEntry = entry?.highway?.key.orEmpty(),
            structureKind = structure?.first?.key.orEmpty(),
            structureName = structure?.second.orEmpty(),
            etaMinutes = etaMinutes,
            nextTurnManeuver = nextTurn?.maneuver.orEmpty(),
            nextTurnDistM = nextTurn?.distanceM ?: -1,
            nextTurnCaution = nextTurn?.caution == true || confusingForkNow != null,
            // v0.92 (#2): 다다음 회전 안내문
            nextTurnInstruction = nextTurnInstructionNow,
            // v3.5: 하단 3분할 왼쪽 아이콘 모드(차량·도보·버스·지하철)·대중교통 실시간 도착 HUD 한 줄
            iconMode = nav?.activeIconMode ?: "driving",
            transitArrivalText = nav?.transitArrivalText.orEmpty(),
            // v3.9: 전방 톨게이트(차종별 요금) · 도로표지판/위험구간 · 주차장/건물 내 상태
            tollName = if (driving) tollName else "",
            tollFareWon = if (driving) tollFareWon else -1,
            tollDistM = if (driving) tollDistM else -1,
            roadSignKind = if (driving) roadSignKind else "",
            roadSignText = if (driving) roadSignText else "",
            roadSignDistM = if (driving) roadSignDistM else -1,
            indoorParking = driving && indoorParkingActive,
            destName = destinationName,
            remainingDestDistM = remainingDestinationDistM(lat, lng),
            // v5.0: 실시간 신호등 · 자동 확대 · 주의 배지 · 확장 안내 스위치
            signalState = v5.signalState,
            signalRemainSec = v5.signalRemainSec,
            signalLabel = v5.signalLabel,
            signalEstimated = v5.signalEstimated,
            signalSource = v5.signalSource,
            dynamicZoom = v5.dynamicZoom,
            junctionZoom = junctionZoomNow,
            // v0.80: 전방 카메라 종류(그림 아이콘) · 하단 3분할 지도 위치(가운데/오른쪽)
            cameraKind = if (driving) cameraKindAhead else "",
            mapOnRight = mapOnRightNow(),
            // v0.93 (#2): 하단 전용 원근 3차선 자동 전환 설정(기본 ON) — 3경로(실주행) 공통
            perspectiveLaneAuto = perspectiveLaneAutoNow(),
            // v0.95 (#14 V95-LANE-DESTINATIONS-WIRING-01): OSM destination:lanes 캐시(실제 데이터)만 3칸 창으로 실어 보낸다
            laneDestinations = if (driving && hasFix) nav?.laneDestinationsAt(lat, lng).orEmpty() else "",
            cautionKind = v5.cautionKind,
            cautionText = v5.cautionText,
            cautionDistM = v5.cautionDistM,
            v5ExtrasEnabled = v5.v5Extras,
            stateManeuver = stateManeuver,
            rawManeuver = rawManeuver,
            roadAlertKind = roadAlert?.first?.kind.orEmpty(),
            roadAlertText = roadAlert?.first?.text.orEmpty(),
            roadAlertDistM = roadAlert?.second ?: -1,
            phoneBatteryPct = phoneBatteryPct(),
            // v6.3: 경로·안내 세대 번호(안경 resync 판정) · 도착 완료 요약 · 내릴 역 알림
            guideSeq = guideSeq,
            guideActive = nav?.isNavigating == true || isDemoRunning(),
            arrivalSummary = arrivalSummaryText,
            arrivalEco = arrivalEcoText,
            alightAlert = nav?.alightAlertText.orEmpty(),
            // v6.7: 이동식 카메라 즉시 표시 · 통행료 출처 · 고속도로 이정표
            mobileCameraNotice = driving && System.currentTimeMillis() < mobileCameraNoticeUntilMs,
            tollFareSource = if (driving) tollFareSourceKey else "",
            highwayAheads = com.rokid.hud.shared.guide.HighwaySignboardPolicy.encode(highwayAheads),
            // v0.69 (6)(8): 현재 위치/도로명 표시 · 출발/도착 상세와 건물 외곽선
            locationLabel = locationLabel,
            originDetail = originDetail,
            destDetail = destDetail,
            originOutline = outlinePair.first,
            destOutline = outlinePair.second,
            nearbyOutline = nearbyOutlineFor(lat, lng, driving || hasLocationFix),
            // v0.70 (휴게소-01): 고속도로 휴게소 사전 안내
            restAreaName = restAreaName,
            restAreaDistM = restAreaDistM,
            restAreaText = restAreaText,
        // v0.71 (SIGN-01 / EYE-01): 방면 이정표지판 · 배터리 절약+눈 피로 방지 모드
            signBoard = if (driving) signBoardEncoded(turn, rawManeuver, guidanceInstr, distToNext, speedKmh.toDouble(), highwaySideKey(highwayGuide)) else "",
            eyeMode = eyeModeNow(),
            eyeBadge = eyeBadgeNow(),
            // v0.76: 회전 완료 뒤 지난 안내 제거 · 대중교통 지도 아이콘 · 승차 수단 아이콘
            // v0.77: 출발 완료 뒤 `출발` 글자도 같은 신호로 지우고, 다가오는 회전(탄력 거리)을 싫는다
            turnCleared = if (driving) turnClearedNow else false,
            turnAheadManeuver = turnAhead?.step?.maneuver.orEmpty(),
            turnAheadDistM = turnAhead?.let { com.rokid.hud.phone.NextTurnPreviewPolicy.roundMeters(it.distanceM) } ?: -1,
            turnAheadInstruction = turnAhead?.step?.instruction.orEmpty(),
            transitPois = transitPoisEncoded(lat, lng),
            transitVehicle = nav?.currentTransitVehicle.orEmpty(),
            // v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 슬라이딩 정류장 타임라인
            transitStops = nav?.transitStopsInfo.orEmpty(),
            // v0.78: 회전교차로 출구 번호 · 고속 2연속 분기 도식 · 터널 데드레커닝 추정
            roundaboutExit = roundaboutExitNow,
            // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 노선번호(OSM ref) — 없으면 빈 문자열(안경 방패 생략)
            roadRef = roadRefNow,
            doubleJct = doubleJctEncoded,
            gpsEstimate = tunnelEstActive
        ).let { WalkGuidanceFilter.suppressVehicleOnly(it) }
    }

    /** v0.76 (TRANSIT-MAP-ICON-01): State 에 싣는 정류장·역 직렬화 문자열 — 모의주행이면 재생기 정류장. */
    private fun transitPoisEncoded(lat: Double, lng: Double): String {
        val demo = demoPlayer
        if (demo != null) return try {
            com.rokid.hud.shared.guide.TransitMapIconPolicy.encode(
                demo.transitPoisAt((System.currentTimeMillis() - demoStartedAtMs).toInt().coerceAtLeast(0))
            )
        } catch (_: Exception) { "" }
        val nav = navigationManager ?: return ""
        return try { com.rokid.hud.shared.guide.TransitMapIconPolicy.encode(nav.transitMapPois(lat, lng)) } catch (_: Exception) { "" }
    }

    /** v3.9: 목적지까지 남은 거리(m) — 목적지 이름을 아는 경우에만(모르면 -1). */
    private fun remainingDestinationDistM(lat: Double, lng: Double): Int {
        if (destinationName.isBlank()) return -1
        if (destinationLat == 0.0 && destinationLng == 0.0) return -1
        if (lat == 0.0 && lng == 0.0) return -1
        return haversineM(lat, lng, destinationLat, destinationLng).roundToInt().coerceAtLeast(0)
    }

    /**
     * v5.1: 위치 콜백 진입점 — 내부 처리에서 예상하지 못한 예외가 나도 앱 전체가 죽지 않게 감싸고,
     *       원인은 `CrashRecorder` 에 남긴다(예전에는 main 스레드로 그대로 올라가 앱이 종료됐다).
     */
    private fun onLocationUpdate(loc: Location) {
        try {
            onLocationUpdateInternal(loc)
        } catch (e: Exception) {
            Log.e(TAG, "onLocationUpdate 처리 실패: ${e.javaClass.simpleName}: ${e.message}", e)
            try { CrashRecorder.append(applicationContext, "HudStreamingService.onLocationUpdate", e) } catch (_: Throwable) {}
        }
    }

    private fun onLocationUpdateInternal(loc: Location) {
        // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 화면을 띄운 뒤 들어오는 위치 틱은 안내·재탐색을 다시 켜지 않는다
        if (com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.shouldSkipLocationTick(arrivalExitInProgress)) return
        // v2.25: 가상 체험 중에는 실제 GPS 를 쓰지 않는다 — 체험 위치·속도가 실제 값으로 덮이지 않게.
        if (isDemoRunning()) return
        // v5.9 (6): 기지국·Wi-Fi(NETWORK) 위치와 너무 부정확한 fix 는 아예 반영하지 않는다.
        val provider = loc.provider.orEmpty()
        if (provider.contains("network", ignoreCase = true)) return
        // v0.70 (opt P1-2): Fused 가 이미 fix 를 주고 있으면 같은 주기의 GPS_PROVIDER 중복 fix 는 버린다
        if (fusedFixSeen && provider == android.location.LocationManager.GPS_PROVIDER) return
        // v6.2 A1: (0,0)·NaN·해외 좌표는 첫 fix 포함 거부 — (0,0)→서울 14,023km 오류 원천 차단.
        val rawLat0 = loc.latitude
        val rawLng0 = loc.longitude
        if (!rawLat0.isFinite() || !rawLng0.isFinite()) return
        if (!MapDefaultCenterPolicy.isInKorea(rawLat0, rawLng0)) return
        val rawAcc = if (loc.hasAccuracy()) loc.accuracy else 0f
        // v6.0 P0-8 → v6.2: 정확도 기준 30m(도보 60m), **첫 fix 포함** 거부. 첫 유효 fix 전에는 상태를 보내지 않는다.
        val walkingNow = navigationManager?.activeModeKey == TravelMode.WALKING.key || isWalkingGuidance
        if (rawAcc > 30f && (rawAcc > GpsFixFilter.MAX_ACCURACY_WALK_M || !walkingNow)) return
        // v6.4.1: 실제 GPS fix 도착 — 출발 전 1회 기지국·Wi-Fi 초기 위치 폴백을 끄고 GPS 전용으로 자동 전환
        everHadGpsFix = true
        if (networkDepartureActive) {
            networkDepartureActive = false
            Log.i(TAG, "GPS fix 도착 — 기지국·Wi-Fi 초기 위치에서 GPS 전용으로 자동 전환")
        }
        // v5.9 (6): 가속도·자이로 칼만 퓨전 — GPS 측정을 센서 예측으로 보정한 좌표를 쓴다.
        // v6.0 P0-7: GNSS 시각(loc.time) 대신 단조 시계(elapsedRealtimeNanos)로 IMU·GPS 시간축을 통일한다
        // v6.1 N-15: elapsedRealtimeNanos==0 이면 벽시계(epoch) 대신 단조 시계(elapsedRealtime)로 폴백 —
        //            앞 fix(elapsed ms)와 시간축이 섞여 dt 가 천문학적이 되고 800m 급점프가 허용되던 문제 수정
        val fixElapsedMs = if (loc.elapsedRealtimeNanos > 0L) loc.elapsedRealtimeNanos / 1_000_000L
            else android.os.SystemClock.elapsedRealtime()
        val speedForNav = if (loc.hasSpeed()) loc.speed else -1f
        val fused = sensorFusion.updateGps(
            loc.latitude, loc.longitude, rawAcc,
            speedForNav,
            if (loc.hasBearing()) loc.bearing else 0f,
            loc.hasBearing(),
            fixElapsedMs,
            provider
        )
        val fixLat = fused[0]
        val fixLng = fused[1]
        lastLat = fixLat
        lastLng = fixLng
        lastBearing = loc.bearing
        lastSpeed = loc.speed
        lastAccuracy = loc.accuracy
        if (loc.time > 0) lastFixTimeMs = loc.time
        lastFixWallMs = System.currentTimeMillis()
        // v0.71 (FB-05): 제보 좌표 0,0 폴백용 직전 유효 fix 기억(기기 저장은 30초/100m 마다)
        rememberValidFix(fixLat, fixLng, lastFixWallMs)
        // v6.2: 저장된 안내 세션이 있으면 첫 유효 fix 뒤 이어서 시작
        if (!sessionRestoreTried && navigationManager?.isNavigating != true) maybeRestoreSession()
        // 대중교통 정류장 추적을 먼저 갱신해 같은 주기의 상태 메시지에 최신 정보를 담는다.
        // GPS 품질이 GOOD일 때만 GPS 기반 정류장 매칭을 하고, POOR/NONE이면 시간 기반 추정이 우선한다.
        navigationManager?.onLocationUpdate(
            fixLat, fixLng, loc.accuracy, speedForNav,
            gpsGood = gpsQuality() == GpsQuality.GOOD,
            // v2.27: GPS 진행 방위·fix 시각을 넘겨 정차 중 방위 고정·튐 필터를 하게 한다.
            bearingDeg = if (loc.hasBearing()) loc.bearing else -1f,
            hasBearing = loc.hasBearing(),
            // v6.0 P0-7: 시간축을 elapsedRealtime(ms) 로 통일
            timeMs = fixElapsedMs,
            // v6.2 A2: 속도·방위 정확도 가중
            speedAccuracyMps = if (loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond else Float.NaN,
            bearingAccuracyDeg = if (loc.hasBearingAccuracy()) loc.bearingAccuracyDegrees else Float.NaN
        )
        // v0.75 (DEMO-REPLAY-01): 실제 차량 길안내 중 GPS 표본을 1초 간격으로 누적한다(도착 시 저장)
        try {
            if (navigationManager?.isNavigating == true && isDrivingGuidance() && driveRecordingStore.isRecording) {
                driveRecordingStore.addSample(
                    lat = fixLat, lng = fixLng,
                    speedKmh = if (loc.hasSpeed()) loc.speed * 3.6f else -1f,
                    bearingDeg = if (loc.hasBearing()) loc.bearing else Float.NaN,
                    roadName = navigationManager?.displayState()?.roadName.orEmpty()
                )
            }
        } catch (_: Exception) {}
        // v2.27: 화면·안경·거리는 **경로선에 스냅된 위치**를 쓴다(원시 GPS 오차 15~30m 흡수).
        val pos = navigationManager?.displayState()
        val outLat = pos?.lat ?: loc.latitude
        val outLng = pos?.lng ?: loc.longitude
        // v3.6: Heading-Up — 정지·데드밴드 중에는 직전 유효 진행 방위를 유지한다(0°로 튀지 않게).
        val outBearing = resolveDisplayBearing(pos, if (loc.hasBearing()) loc.bearing else -1f, if (loc.hasSpeed()) loc.speed else -1f)
        // v3.4: 도보 안내 중이면 방위를 부드럽게 다듬는다 — 저속(걸음)에서는 회전벡터 센서 방위를 보태 화살표가 튀지 않게.
        val walkingGuidance = navigationManager?.activeModeKey == TravelMode.WALKING.key
        val displayBearing = if (walkingGuidance) {
            val nowMs = System.currentTimeMillis()
            val lowSpeed = !loc.hasSpeed() || loc.speed < WALK_LOW_SPEED_MPS
            val sensorAz = if (lowSpeed && deviceAzimuthDeg.isFinite() &&
                nowMs - deviceAzimuthAtMs <= WALK_SENSOR_MAX_AGE_MS) deviceAzimuthDeg.toDouble() else null
            walkHeadingFilter.update(outBearing.toDouble(), sensorAz).let { if (it.isFinite()) it.toFloat() else outBearing }
        } else {
            walkHeadingFilter.reset()
            outBearing
        }
        val roadClassRaw = if (isDrivingGuidance()) pos?.roadClass ?: RoadClass.GENERAL else RoadClass.GENERAL
        val roadNameRaw = if (isDrivingGuidance()) pos?.roadName.orEmpty() else ""
        // v6.4 지시 2: 고속도로 vs 평행 국도 맵매칭 점수제(램프 이력·속도·표준노드링크 등급·정확도·표고·방위)
        val roadDecision = if (isDrivingGuidance()) resolveRoadClassDecision(
            roadClassRaw, roadNameRaw, loc.speed.coerceAtLeast(0f) * 3.6f, loc.accuracy,
            outLat, outLng, headingDeg = lastValidHeadingDeg, tangentDeg = displayBearing,
            instruction = navigationManager?.currentInstruction.orEmpty(), altitudeM = if (loc.hasAltitude()) loc.altitude.toFloat() else Float.NaN
        ) else RoadClassDecision(roadClassRaw, roadNameRaw, false)
        val roadClass = roadDecision.roadClass
        val roadName = roadDecision.roadName
        // v0.86.1: 스쿨존 고속 차단 판정이 같은 틱의 도로 구분·도로명을 쓰게 한다
        currentRoadClassKey = roadClass.key
        currentRoadNameResolved = roadName
        // v0.75 (REROUTE-HWY-01): 실제 도로 관측(고속도로 판정·속도 추세·램프 이력·방위·정확도)을 내비에 넘겨
        //   경로이탈·도로 불일치(국도 안내 중 고속도로 진입 등)면 즉시 최적경로로 재탐색한다.
        if (isDrivingGuidance()) {
            try {
                navigationManager?.updateRoadObservation(
                    actualHighway = roadClass.isHighway,
                    actualRoadName = roadName,
                    speedKmh = loc.speed.coerceAtLeast(0f) * 3.6f,
                    accuracyM = loc.accuracy,
                    headingDeg = displayBearing,
                    rampSignal = roadDecision.overridden ||
                        com.rokid.hud.shared.guide.RerouteRoadPolicy.instructionSaysHighwayEntry(
                            navigationManager?.currentInstruction, roadName
                        )
                )
            } catch (_: Exception) {}
        }
        // 전방 과속 단속 카메라·구간단속·어린이보호구역·과속 알림음은 상태 메시지보다 먼저 갱신한다.
        updateSpeedCameraState(loc)
        updateSchoolZoneState(loc)
        // v0.70 (휴게소-01): 고속도로 본선 주행 중 다가오는 휴게소 이름·남은 거리 안내
        updateRestAreaState(outLat, outLng, lastHeadingDeg ?: displayBearing, loc.speed.coerceAtLeast(0f) * 3.6f, roadName)
        // v3.9: 도로표지판/위험구간 · 톨게이트 요금 · 주차장/건물 내 판정
        updateRoadSignState(loc)
        updateTollgateState(loc)
        updateIndoorParkingState(loc)
        updateRestAndParking(loc)
        val driving = isDrivingGuidance()
        var speedLimit = effectiveSpeedLimitKmh(outLat, outLng)
        // 도로 제한속도를 모를 때(-1)는 전방 카메라 제한속도로 보완한다(v2.15).
        if (speedLimit <= 0 && driving && cameraLimitKmh > 0) speedLimit = cameraLimitKmh
        // v0.79 (SPEED-DIAG-LIMIT10-RANGE-01): 10km/h 저속 제한이 전방 300m 유효 카메라의 본선 제한(>=30)을 덮지 않는다
        if (driving) speedLimit = com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.guardLowSpeedLimit(
            speedLimit, cameraAheadActive, cameraAheadDistM, cameraAheadLimitKmh
        )
        // v2.27: 고속도로 구간에서는 옆 일반도로의 낮은 제한속도를 쓰지 않고 고속도로 기본값으로 보정한다.
        if (driving) speedLimit = HighwayClassifier.effectiveSpeedLimitKmh(speedLimit, roadClass)
        // v6.0 H1-07: 구간단속 제한속도(예: 70)는 고속도로 기본값으로 덮지 않는다
        // v0.70 (SC-04): 어린이보호구역 30km/h 가 구간단속에 덮이지 않게 한다
        if (driving && sectionTracker.isActive && sectionLimitKmh > 0 && !inSchoolZone) speedLimit = sectionLimitKmh
        if (speedLimit > 0 && driving) currentLimitKmh = speedLimit
        val speedKmh = loc.speed.coerceAtLeast(0f) * 3.6f
        val overSpeed = speedLimit > 0 && speedKmh > speedLimit + overspeedToleranceKmh()
        val overNowMs = System.currentTimeMillis()
        // v4.6: TMAP 벤치마킹 `띵동~` 과속 경고음 — 제한속도(+허용 마진) 초과 또는 단속구간 제한 초과가
        //       이어지면 즉시 1회 → 5초 간격으로 울리고, 허용 범위로 내려오면 리셋한다.
        //       폰 '음성 안내' 설정이 OFF 면 무음(게이트도 리셋).
        // v6.2 1·7: 과속 경고음(1-A 실크 딩동)은 음성 안내 토글(voiceGuidanceEnabled)과 분리된 별도 채널이다.
        // v0.77 (SPEED-ALERT-CAM-ONLY-01): 지도·전방 300m 안에 유효한 단속 카메라가 없으면 제한속도를 초과해도 무음.
        val camAheadNow = cameraAheadActive
        val camDistNow = cameraAheadDistM
        val warnNow = com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.shouldWarn(
            overSpeed = overSpeed, cameraZoneSpeeding = cameraZoneSpeeding,
            cameraAhead = camAheadNow, cameraDistM = camDistNow,
            speedKmh = speedKmh.toDouble(), limitKmh = speedLimit
        )
        if (driving) {
            // v0.81 (LIMIT-VS-CAM-LIMIT-CHIME-FIX-01): 같은 카메라에 대한 차임은 최대 2회까지만(연속 3회 반복 억제)
            val camKeyForChime = nearestCameraKey
            val chimeAllowed = camKeyForChime.isBlank() ||
                com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.allowCameraChime(cameraChimeCount[camKeyForChime] ?: 0)
            val chimeGateOpen = isOverspeedChimeEnabled() && speedAlertGate.onTick(overNowMs, warnNow)
            if (chimeGateOpen && chimeAllowed) {
                playSpeedAlertChime()
                if (camKeyForChime.isNotBlank()) {
                    cameraChimeCount[camKeyForChime] = (cameraChimeCount[camKeyForChime] ?: 0) + 1
                }
                speedAlertSilentLogged = false
                try {
                    speedAlertDiagStore.add(
                        event = "chime", lat = outLat, lng = outLng,
                        speedKmh = speedKmh.roundToInt(), limitKmh = speedLimit,
                        cameraDistM = if (camDistNow >= 0.0) camDistNow.roundToInt() else -1,
                        cameraKey = nearestCameraKey
                    )
                } catch (_: Exception) {}
            } else if (!warnNow) {
                // v5.2 (#10): 감속해 허용 범위로 내려오거나 카메라가 없으면 재생 중인 경고음·오디오 포커스를 즉시 해제
                try { speedAlertChime.stopNow() } catch (_: Exception) {}
                if (overSpeed && !speedAlertSilentLogged) {
                    speedAlertSilentLogged = true
                    try {
                        speedAlertDiagStore.add(
                            event = "silent_no_camera", lat = outLat, lng = outLng,
                            speedKmh = speedKmh.roundToInt(), limitKmh = speedLimit,
                            cameraDistM = if (camDistNow >= 0.0) camDistNow.roundToInt() else -1,
                            detail = com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.silentReason(
                                overSpeed, cameraZoneSpeeding, camAheadNow, camDistNow
                            )
                        )
                    } catch (_: Exception) {}
                }
            }
        } else {
            speedAlertGate.reset()
            try { speedAlertChime.stopNow() } catch (_: Exception) {}
        }
        if (!overSpeed) speedAlertSilentLogged = false
        // v0.77: 카메라 없는 제한속도 초과는 소리·과속 안내(all)를 내지 않는다 — 속도·제한 표시는 그대로 보낸다.
        if (overSpeed && warnNow) {
            if (overNowMs - lastOverspeedWarnTime >= OVERSPEED_COOLDOWN_MS) {
                lastOverspeedWarnTime = overNowMs
                // v2.14: '경고음만' 설정은 상세 음성(폰 TTS)만 막는다 — 경고음은 위의 띵동~ 게이트가 맡는다.
                uiCallback?.onOverspeed(speedKmh.roundToInt(), speedLimit)
            }
        }
        // 네비게이션 갱신 후의 최신 거리(시간 추정 포함)를 상태 메시지에 담는다.
        val distToNext = navigationManager?.getDisplayDistanceToNextStep(outLat, outLng) ?: -1.0
        // v2.24: 안경 교차로 집중 지도가 쓸 다음 회전 지점 좌표
        val turn = if (driving) navigationManager?.currentGuidanceTurn(outLat, outLng) else null
        // v2.28: 지하차도·고속도로 진입 상태와 차선 박스 코드
        val entry = if (driving) navigationManager?.entryGuidance(outLat, outLng) else null
        // v4.6: 고가도로·터널·진출·합류 구조물 예고(안경 미니맵 강조 연동)
        // v0.84 (LONG-SECTION-NAME-PERSIST-01): 진입한 긴 구간 이름을 진출할 때까지 유지
        val detectedStructure2 = if (driving) navigationManager?.structureAt(outLat, outLng) else null
        val detKind2 = when {
            entry?.underpass?.isActive == true -> "underpass"
            else -> detectedStructure2?.first?.key
        }
        val detName2 = if (detKind2 == "underpass") entry?.underpassName.orEmpty() else detectedStructure2?.second
        liveSection = LongSectionNamePolicy.update(
            liveSection, detKind2, detName2, roadName, System.currentTimeMillis(), driving
        )
        val structure = if (liveSection.active && liveSection.kind != "underpass")
            Pair(StructureKind.fromKey(liveSection.kind), liveSection.name) else if (!liveSection.active) detectedStructure2 else null
        // v5.3 (#4·#5): 고속도로·IC/JC 진입·진출 안내 한 줄
        val highwayGuide = if (driving) navigationManager?.highwayGuideAt(outLat, outLng) else null
        lastHighwayGuideText = if (highwayGuide != null) V53HighwayGuidancePolicy.displayText(highwayGuide, turn?.distanceM ?: -1.0) else ""
        val laneTurns = if (driving) navigationManager?.laneTurnsAt(outLat, outLng).orEmpty() else ""
        // v0.73 (LANE-01 / CENTER-01): 공개 차선 자료 검증 플래그 · 가운데 보조 줄 중간 경유 지점
        val lanePublic = if (driving) navigationManager?.lanePublicAt(outLat, outLng) == true else false
        val laneOffset = if (driving) (navigationManager?.laneTurnsOffsetAt(outLat, outLng) ?: 0) else 0
        val viaPoints = if (driving) navigationManager?.viaPointsLabel(outLat, outLng).orEmpty() else ""
        // v6.7 (7): 고속도로 이정표 — 전방 주요 IC/JC 최대 3개 + 남은 거리(실제 경로 스텝 기반)
        // v0.92 (OPT-08): 실시간 빌더와 같은 공용 조건([StateBuilderParityPolicy.highwayAheadsGate]) — tmapRoadCategory 포함
        val highwayAheads = if (driving && StateBuilderParityPolicy.highwayAheadsGate(
                roadClass.isHighway, highwayGuide != null, entry?.highway?.key.orEmpty(), tmapRoadCategory
            )) {
            navigationManager?.highwayAheads(outLat, outLng).orEmpty()
        } else emptyList()
        // v5.2 (#14): 교차로 안내 방향 — 3분할 중앙·AR 화살표·차선폭 보정 통일 기준
        // v0.69 (1·3): 안내 문장 `대각선` 보완 후 속도별 탄력 거리(300~1000m) 밖은 직진으로 둔다
        // v0.71 (HUD-01): 원본 길안내(현재 스텝 = 음성안내·하단 안내와 같은 SSOT) 기준 — tracker 지연과 무관하게 일치
        // v0.76 (CENTER-CLEAR-TURN-01): 회전을 지나면 지난 회전 방향을 지우고 다가오는 다음 회전만 보여 준다.
        val turnPassedNow = driving && navigationManager?.isCurrentTurnPassed() == true
        // v0.77 (CLEAR-DEPART-TEXT-01): 출발 스텝을 벗어나면 "출발 — …" 글자를 즉시 지운다
        val departClearedNow = driving && navigationManager?.isDepartStepCleared() == true
        val turnClearedNow = turnPassedNow || departClearedNow
        val nextTurn = if (driving) navigationManager?.nextTurnPreview(outLat, outLng) else null
        // v0.77 (TURN-SPEED-LOOKAHEAD-01): 속도별 탄력 거리 안에서 미리 보여 줄 다가오는 회전
        val turnAhead = if (driving) navigationManager?.turnAhead(outLat, outLng) else null
        // v0.90 (S2-N01): HUD 가 가리키는 안내 스텝 기준 문구(회전 통과 직후엔 다음 스텝)
        val guidanceStep2 = turn?.step ?: navigationManager?.currentStep
        val guidanceInstr2 = guidanceStep2?.instruction.orEmpty()
        // v0.92 (#2): 다다음 회전 안내문 — 안경 2단 `이어서 ○○` 표지·연속 분기 도식 좌우 판독
        val nextTurnInstruction2 = if (driving) navigationManager?.nextTurnStep(outLat, outLng)?.instruction.orEmpty() else ""
        val rawManeuver = if (driving) {
            if (turnClearedNow) com.rokid.hud.shared.guide.CenterTurnClearPolicy.effectiveNextManeuver(
                true, turnAhead?.step?.maneuver ?: nextTurn?.maneuver,
                turnAhead?.let { com.rokid.hud.phone.NextTurnPreviewPolicy.roundMeters(it.distanceM) } ?: (nextTurn?.distanceM ?: -1)
            ) else com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
                navigationManager?.currentManeuver.orEmpty(),
                navigationManager?.currentInstruction.orEmpty()
            )
        } else ""
        // v0.78: 회전교차로 출구 번호 · 고속 2연속 분기 도식 · 터널 데드레커닝 추정
        val roundaboutExitNow = if (driving) {
            com.rokid.hud.shared.guide.RoundaboutPolicy.exitNumber(guidanceInstr2) ?: -1
        } else -1
        // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 노선번호 방패용 OSM ref — 캐시된 값만 읽는다(추가 호출 0)
        val roadRefNow = if (driving) {
            val nm = navigationManager
            val cs = nm?.steps?.getOrNull(nm.currentStepIndex)
            (turn?.step ?: cs)?.let { TurnLandmarkClient.cached(it.locationLat, it.locationLng)?.ref }.orEmpty()
        } else ""
        val doubleJctEncoded = if (driving) {
            val nextStep = navigationManager?.nextTurnStep(outLat, outLng)
            com.rokid.hud.shared.guide.DoubleJctPolicy.encode(
                com.rokid.hud.shared.guide.DoubleJctPolicy.build(
                    highway = com.rokid.hud.shared.guide.DoubleJctPolicy.isHighwayContext(
                        roadClass.key, roadName, highwayGuide?.kind?.key.orEmpty(), highwayGuide?.kind?.key.orEmpty()
                    ),
                    firstManeuver = (rawManeuver + " " + highwaySideKey(highwayGuide)).trim(),
                    firstDistM = distToNext,
                    firstInstruction = guidanceInstr2,
                    secondManeuver = nextTurn?.maneuver,
                    secondInstruction = nextStep?.instruction.orEmpty(),
                    gapM = nextTurn?.distanceM?.toDouble() ?: -1.0
                )
            )
        } else ""
        val nowForTunnel = System.currentTimeMillis()
        val inTunnelNow = driving && com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.isInTunnel(
            structure?.first?.key, structure?.second, guidanceInstr2
        )
        val gpsAgeNow = if (lastFixWallMs > 0) nowForTunnel - lastFixWallMs else 0L
        val tunnelEst = if (inTunnelNow) com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.estimate(
            inTunnel = true, gpsAgeMs = gpsAgeNow,
            anchorDistM = tunnelDrAnchorDistM, anchorAtMs = tunnelDrAnchorAtMs,
            speedMps = tunnelDrAnchorSpeedMps, nowMs = nowForTunnel
        ) else null
        if (inTunnelNow && tunnelEst == null && distToNext >= 0.0) {
            tunnelDrAnchorAtMs = lastFixWallMs
            tunnelDrAnchorDistM = distToNext
            tunnelDrAnchorSpeedMps = lastSpeed
        }
        val tunnelEstActive = tunnelEst != null
        val distToNextForState = if (tunnelEst != null) tunnelEst.estimatedDistM else distToNext
        val gpsQualityForState = if (tunnelEstActive) "poor" else gpsQualityKey()
        val stateManeuver = if (driving) com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay(
            rawManeuver,
            distToNext,
            speedKmh.toDouble()
        ) else ""
        // v0.69 (6): 현재 주행 위치/도로명 — 고속도로명 또는 시·도 군·구·동
        val locationLabel = if (driving) computeLocationLabel(outLat, outLng, roadClass.key, roadName, highwayGuide) else ""
        // v5.2 (#13): 음성으로 등록한 도로 알림(공사중 그림 아이콘 등)
        // v0.82 (#6): 진행 방향 뒤쪽 알림은 제외(방향 필터)
        val roadAlert = if (driving) roadAlertStore.ahead(outLat, outLng, headingDeg = displayBearing) else null
        // v0.82 (#4): 150m 안 연속 진입로·헷갈리는 구조물 분기 — `주의요망` 강조
        // v0.92 (OPT-08): 실시간 빌더와 같은 공용 판정([StateBuilderParityPolicy.confusingFork]) — secondInstruction·highwaySide 포함
        val conflictingForkNow = if (driving) StateBuilderParityPolicy.confusingFork(
            highway = com.rokid.hud.shared.guide.DoubleJctPolicy.isHighwayContext(
                roadClass.key, roadName, highwayGuide?.kind?.key.orEmpty(), highwayGuide?.kind?.key.orEmpty()
            ),
            structureKind = structure?.first?.key, underpass = entry?.underpass?.key, highwayEntry = entry?.highway?.key,
            instruction = guidanceInstr2, rawManeuver = rawManeuver,
            highwaySide = highwaySideKey(highwayGuide),
            nextManeuver = nextTurn?.maneuver, nextGapM = nextTurn?.distanceM?.toDouble() ?: -1.0,
            nextInstruction = nextTurnInstruction2
        ) else null
        // v3.0: 도착까지 남은 예상 시간(분) — 안경 3분할 HUD 도착 예정 시각
        // v0.74 (LEFT-ETA-01): 도착 시각은 도보·대중교통·자전거에도 보낸다(왼쪽 칸 24시간 HH:mm + 소요시간)
        val etaMinutes = navigationManager?.remainingEtaMinutes() ?: -1
        // v0.76: 대중교통 지도 아이콘·승차 수단 아이콘 (한 번만 계산해 두 빌더가 같은 값을 싣는다)
        val transitPoisNow = transitPoisEncoded(outLat, outLng)
        val transitVehicleNow = navigationManager?.currentTransitVehicle.orEmpty()
        // v2.28: 주변 지하차도·고속도로 램프(OSM)를 백그라운드로 갱신해 둔다 — 다음 상태부터 반영된다.
        if (driving) RoadFeatureClient.refresh(outLat, outLng)
        // v2.22: 주행 중이면 주변 주유소 가격을 가끔 다시 조회해 안경 지도에 보낸다.
        refreshFuelPricesIfNeeded(loc.latitude, loc.longitude)
        // v5.0: 신호등 배지 · 자동 확대 · 주의 배지
        val v5 = computeV5State(
            driving, System.currentTimeMillis(), outLat, outLng, displayBearing, distToNext,
            structure?.first?.key, entry?.underpass?.key, entry?.highway?.key
        )
        lastStructureKind = structure?.first?.key.orEmpty()
        lastStructureName = structure?.second.orEmpty()
        val outlinePair = outlineBudgetPair(originOutline, destOutline)
        // v0.79 (JUNCTION-AUTO-ZOOM-01): 좌회전·우회전 등 교차로 진입 전 자동 확대 강도(0..1) — 통과하면 0(원래 축척 복귀)
        val junctionZoomNow = if (driving) com.rokid.hud.shared.guide.JunctionAutoZoomPolicy.zoomLevel(
            distToNext, rawManeuver, guidanceInstr2, speedKmh
        ) else 0f
        // v0.70 (opt P1-4): 안경이 없으면 State 인코딩을 하지 않는다
        if (clients.isNotEmpty()) {
        val stateJson = ProtocolCodec.encodeState(WalkGuidanceFilter.suppressVehicleOnly(
            StateMessage(outLat, outLng, displayBearing, speedForNav, loc.accuracy,
                speedLimitKmh = speedLimit, distToNextStep = distToNextForState, overSpeed = overSpeed,
                transitStopInfo = navigationManager?.transitStopInfo ?: "",
                // v5.3 (#1): 대중교통 승차 안내 배너 · 고속도로·IC/JC 안내 한 줄
                transitBoardText = navigationManager?.transitBoardText.orEmpty(),
                highwayGuide = if (highwayGuide != null) V53HighwayGuidancePolicy.hudText(highwayGuide) else "",
                highwayGuideKind = highwayGuide?.kind?.key.orEmpty(),
                highwayGuideSide = highwaySideKey(highwayGuide),
                travelMode = navigationManager?.activeModeKey ?: "",
                gpsQuality = gpsQualityForState,
                cameraDistM = if (driving) cameraDistM else -1,
                cameraLimitKmh = if (driving) cameraLimitKmh else -1,
                cameraIsMobile = driving && cameraIsMobileFlag,
                sectionRemainingM = if (driving) sectionRemainingM else -1,
                sectionAvgKmh = if (driving) sectionAvgKmh else -1f,
                schoolZoneDistM = if (driving) schoolZoneDistM else -1,
                schoolZoneName = if (driving) schoolZoneName else "",
                inSchoolZone = driving && inSchoolZone,
                turnLat = turn?.step?.locationLat ?: 0.0,
                turnLng = turn?.step?.locationLng ?: 0.0,
                roadClass = if (driving) roadClass.key else "",
                roadName = roadName,
                laneTurns = laneTurns,
                lanePublic = lanePublic,
                laneOffset = laneOffset,
                headingUpMap = headingUpNow(),
                batteryBottom = batteryBottomNow(),
                viaPoints = viaPoints,
                underpass = if (liveSection.active && liveSection.kind == "underpass") "enter" else entry?.underpass?.key.orEmpty(),
                underpassName = if (liveSection.active && liveSection.kind == "underpass") liveSection.name else entry?.underpassName.orEmpty(),
                highwayEntry = entry?.highway?.key.orEmpty(),
                structureKind = structure?.first?.key.orEmpty(),
                structureName = structure?.second.orEmpty(),
                etaMinutes = etaMinutes,
                nextTurnManeuver = nextTurn?.maneuver.orEmpty(),
                nextTurnDistM = nextTurn?.distanceM ?: -1,
                nextTurnCaution = nextTurn?.caution == true || conflictingForkNow != null,
                // v0.92 (#2): 다다음 회전 안내문
                nextTurnInstruction = nextTurnInstruction2,
                // v3.5: 하단 3분할 왼쪽 아이콘 모드(차량·도보·버스·지하철)·대중교통 실시간 도착 HUD 한 줄
                iconMode = navigationManager?.activeIconMode ?: "driving",
                transitArrivalText = navigationManager?.transitArrivalText.orEmpty(),
                // v3.9: 전방 톨게이트(차종별 요금) · 도로표지판/위험구간 · 주차장/건물 내 상태
                tollName = if (driving) tollName else "",
                tollFareWon = if (driving) tollFareWon else -1,
                tollDistM = if (driving) tollDistM else -1,
                roadSignKind = if (driving) roadSignKind else "",
                roadSignText = if (driving) roadSignText else "",
                roadSignDistM = if (driving) roadSignDistM else -1,
                indoorParking = driving && indoorParkingActive,
                destName = destinationName,
                remainingDestDistM = remainingDestinationDistM(outLat, outLng),
                // v5.0: 실시간 신호등 · 자동 확대 · 주의 배지 · 확장 안내 스위치
                signalState = v5.signalState,
                signalRemainSec = v5.signalRemainSec,
                signalLabel = v5.signalLabel,
                signalEstimated = v5.signalEstimated,
                signalSource = v5.signalSource,
                dynamicZoom = v5.dynamicZoom,
                junctionZoom = junctionZoomNow,
                // v0.80: 전방 카메라 종류(그림 아이콘) · 하단 3분할 지도 위치(가운데/오른쪽)
                cameraKind = if (driving) cameraKindAhead else "",
                mapOnRight = mapOnRightNow(),
                // v0.93 (#2): 하단 전용 원근 3차선 자동 전환 설정(기본 ON) — 3경로(리싱크) 공통
                perspectiveLaneAuto = perspectiveLaneAutoNow(),
                // v0.95 (#14 V95-LANE-DESTINATIONS-WIRING-01): 리싱크 빌더도 같은 OSM destination:lanes 캐시를 싣는다
                laneDestinations = if (driving) navigationManager?.laneDestinationsAt(outLat, outLng).orEmpty() else "",
                cautionKind = v5.cautionKind,
                cautionText = v5.cautionText,
                cautionDistM = v5.cautionDistM,
                v5ExtrasEnabled = v5.v5Extras,
                stateManeuver = stateManeuver,
                rawManeuver = rawManeuver,
                roadAlertKind = roadAlert?.first?.kind.orEmpty(),
                roadAlertText = roadAlert?.first?.text.orEmpty(),
                roadAlertDistM = roadAlert?.second ?: -1,
                phoneBatteryPct = phoneBatteryPct(),
                // v6.7: 이동식 카메라 즉시 표시 · 통행료 출처 · 고속도로 이정표
                mobileCameraNotice = driving && System.currentTimeMillis() < mobileCameraNoticeUntilMs,
                tollFareSource = if (driving) tollFareSourceKey else "",
                highwayAheads = com.rokid.hud.shared.guide.HighwaySignboardPolicy.encode(highwayAheads),
                // v0.69 (6)(8): 현재 위치/도로명 표시 · 출발/도착 상세와 건물 외곽선
                locationLabel = locationLabel,
                originDetail = originDetail,
                destDetail = destDetail,
                originOutline = outlinePair.first,
                destOutline = outlinePair.second,
                nearbyOutline = nearbyOutlineFor(outLat, outLng, driving),
                // v0.70 (P1-1): fix 마다 빠지던 5개 필드 복원 — resync·도착 요약·내릴 역 배너가 0.8초마다 지워지던 회귀 수정
                guideSeq = guideSeq,
                guideActive = navigationManager?.isNavigating == true || isDemoRunning(),
                arrivalSummary = arrivalSummaryText,
                arrivalEco = arrivalEcoText,
                alightAlert = navigationManager?.alightAlertText.orEmpty(),
                // v0.70 (휴게소-01): 고속도로 휴게소 사전 안내
                restAreaName = restAreaName,
                restAreaDistM = restAreaDistM,
                restAreaText = restAreaText,
                // v0.71 (SIGN-01 / EYE-01): 방면 이정표지판 · 배터리 절약+눈 피로 방지 모드
                signBoard = if (driving) signBoardEncoded(turn, rawManeuver, guidanceInstr2, distToNext, speedKmh.toDouble(), highwaySideKey(highwayGuide)) else "",
                eyeMode = eyeModeNow(),
                eyeBadge = eyeBadgeNow(),
                // v0.76: 회전 완료 뒤 지난 안내 제거 · 대중교통 지도 아이콘 · 승차 수단 아이콘
                // v0.77: 출발 완료 뒤 `출발` 글자도 같은 신호로 지우고, 다가오는 회전(탄력 거리)을 싫는다
                turnCleared = if (driving) turnClearedNow else false,
                turnAheadManeuver = turnAhead?.step?.maneuver.orEmpty(),
                turnAheadDistM = turnAhead?.let { com.rokid.hud.phone.NextTurnPreviewPolicy.roundMeters(it.distanceM) } ?: -1,
                turnAheadInstruction = turnAhead?.step?.instruction.orEmpty(),
                transitPois = transitPoisNow,
                transitVehicle = transitVehicleNow,
                transitStops = navigationManager?.transitStopsInfo.orEmpty(),
                roundaboutExit = roundaboutExitNow,
                // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 노선번호(OSM ref) — 없으면 빈 문자열(방패 생략)
                roadRef = roadRefNow,
                doubleJct = doubleJctEncoded,
                gpsEstimate = tunnelEstActive
        )))
        // v0.70 (opt P1-4): 같은 State 는 다시 보내지 않는다
        if (stateJson != lastEncodedState) {
            lastEncodedState = stateJson
            if (enqueueState(stateJson) > 0) lastStateBroadcastMs = System.currentTimeMillis()
        }
        }
    }

    /** v2.22: 과속 경고 허용 속도(제한속도 +0/+10/+15/+20) — 폰 설정값. */
    fun overspeedToleranceKmh(): Int {
        val v = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getInt(PREF_OVERSPEED_TOLERANCE, DEFAULT_OVERSPEED_TOLERANCE_KMH)
        return v.coerceIn(0, 30)
    }

    /** v2.22: 안경 HUD 좌우 오프셋(px). */
    fun hudOffsetX(): Int =
        getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getInt(PREF_HUD_OFFSET_X, 0).coerceIn(-120, 120)

    /**
     * v2.22: 어린이보호구역 진입 전 경고와 구역 안 상태를 갱신한다.
     * 내장 공식 표준데이터만 쓰고(네트워크 없음), 구역마다 한 번만 음성으로 알린다.
     */
    /**
     * v0.86.1 (v0.87-HIGHWAY-SCHOOLZONE-SUPPRESS-01 선반영): 지금 주행 도로가 고속도로·도시고속도로·자동차전용도로라서
     * 스쿨존 안내를 모두 차단해야 하는가. 도로 구분·도로명은 같은 틱의 해석 결과를 쓰고, 도로 등급은 유효 창으로 거른다.
     */
    private fun isSchoolZoneSuppressedOnHighway(loc: Location): Boolean {
        val roadName = currentRoadNameResolved.ifBlank { currentRoadNameForReport() }
        val roadClass = currentRoadClassKey.ifBlank {
            try { navigationManager?.displayState()?.roadClass?.key.orEmpty() } catch (_: Exception) { "" }
        }
        val category = try { effectiveTmapCategory(loc.latitude, loc.longitude) } catch (_: Exception) { -1 }
        return SchoolZoneHighwayGuard.suppress(roadClass, roadName, category, currentLimitKmh)
    }

    /** v3.9: 내장 어린이보호구역 DB + 사용자 음성 제보 오버라이드(등록/해제)를 합친 주변 보호구역. */
    private fun effectiveSchoolZonesNear(lat: Double, lng: Double, radiusM: Double): List<SchoolZone> {
        val db = try {
            schoolZoneDb.getZonesNear(lat, lng, radiusM)
        } catch (_: Exception) {
            emptyList()
        }
        return try {
            userSchoolZoneStore.effectiveNearby(lat, lng, db)
        } catch (_: Exception) {
            db
        }
    }

    private fun updateSchoolZoneState(loc: Location) {
        if (!isDrivingGuidance()) {
            schoolZoneDistM = -1
            schoolZoneName = ""
            inSchoolZone = false
            schoolZoneTracker.clear()
            return
        }
        // v0.86.1 (v0.87-HIGHWAY-SCHOOLZONE-SUPPRESS-01 선반영): 고속도로·도시고속도로·자동차전용도로 주행 중에는
        // 공식 스쿨존 DB·POI·사용자/음성 제보 스쿨존까지 모두 음성·아이콘·배지·zoneDist 표시를 차단한다.
        // (경인고속도로 64km/h·limit=100 주행 중 zoneDist=99 가 잡힌 실주행 제보)
        if (isSchoolZoneSuppressedOnHighway(loc)) {
            schoolZoneDistM = -1
            schoolZoneName = ""
            inSchoolZone = false
            schoolZoneTracker.clear()
            limitDropCoachKey = ""
            return
        }
        // v5.7: warnedKeys 재무장을 1000m 거리 기준으로 판정할 수 있게 요청 반경을 재무장 거리보다 조금 크게(1200m) 넓혔다.
        val zones = effectiveSchoolZonesNear(loc.latitude, loc.longitude, SchoolZoneTracker.REARM_RANGE_M + 200.0)
        if (zones.isEmpty()) {
            // v6.2 S-09: 조기 반환 시에도 트래커를 비운다(재방문 시 firstWarn 누락·상태 불일치 방지).
            schoolZoneDistM = -1
            schoolZoneName = ""
            inSchoolZone = false
            schoolZoneTracker.clear()
            limitDropCoachKey = ""
            return
        }
        val heading = lastHeadingDeg
        val st = schoolZoneTracker.update(loc.latitude, loc.longitude, heading, zones, System.currentTimeMillis())
        if (st == null) {
            // v6.0 P0-2: zones 는 비었는데 tracker 가 null 을 주면 inSchoolZone 이 이전 값으로 잔류하던 버그 수정
            schoolZoneDistM = -1
            schoolZoneName = ""
            inSchoolZone = false
            limitDropCoachKey = ""
            return
        }
        schoolZoneDistM = st.distanceM
        schoolZoneName = st.zone.displayName
        // v6.8 (A-08 / E-01): 내장 보호구역은 전부 반경 150m 원이라 대로·고속 본선에서 30이 덮였다.
        //   도로 등급(tmapRoadCategory)과 중심 거리로 실제 보호구역 도로 구간 안일 때만 30을 적용한다.
        val zoneEvidence = cameraAheadLimitKmh in 20..30 || cameraLimitKmh in 20..30
        // v0.71 (DG-06): 게이트되지 않은 raw tmapRoadCategory 대신 유효 창으로 걸러진 등급을 넘긴다
        val roadCategoryNow = effectiveTmapCategory(loc.latitude, loc.longitude)
        val guardedInZone = com.rokid.hud.shared.guide.SchoolZoneGuardPolicy.effective(
            st.inZone, st.distanceM, roadCategoryNow, zoneEvidence
        )
        inSchoolZone = guardedInZone
        // v6.1 N-06: 제한속도 하향 예고 코치 — distanceM 은 구역 **중심**까지 거리라 경계까지 남은 거리로 판정
        //            (실DB 반경 150m → 중심 151~300m 접근 구간에서 1회 발동)
        // v0.90 (W-03): 기존 `guardedInZone && shouldCoach(...)` 는 guardedInZone(inZone=true) 과
        //   shouldCoach(inZone=true→false) 의 교집합이 공집합이라 항상 꺼져 있었다.
        //   접근 중(!st.inZone)이고 **이 도로 등급에서 보호구역이 실제 적용되는 등급**일 때만 코치한다.
        val zoneAppliesHere = com.rokid.hud.shared.guide.SchoolZoneGuardPolicy.zoneAppliesOn(roadCategoryNow, zoneEvidence)
        if (!st.inZone && zoneAppliesHere && SchoolZoneCoachPolicy.shouldCoach(st.inZone, st.distanceM, st.zone.radiusM)) {
            val key = "sz_drop_${st.zone.lat}_${st.zone.lng}"
            // v6.2 S-06/S-21: 하드코딩 30 대신 지금 해석되는 보호구역 제한속도(20 보호구역 포함)를 쓴다.
            val zoneLimit = schoolZoneEffectiveLimitKmh()
            if (limitDropCoachKey != key && currentLimitKmh > zoneLimit) {
                limitDropCoachKey = key
                announceGuidance("잠시 후 제한속도 ${zoneLimit}킬로 보호구역입니다.")
            }
        }
        // 구역 안에 이미 들어갔으면 다음 접근 때 다시 코치할 수 있게 래치를 풀어 둔다
        if (st.inZone) limitDropCoachKey = ""
        if (st.firstWarn || st.justEntered) {
            val now = System.currentTimeMillis()
            // 진입 전 경고와 구역 안 진입 안내가 겹치지 않게 15초 간격을 둔다.
            if (now - lastSchoolZoneAtMs > 15_000L) {
                lastSchoolZoneAtMs = now
                uiCallback?.onSchoolZoneAlert(st.distanceM, st.zone.displayName, guardedInZone)
            }
        }
    }

    // ── v3.9: 도로표지판/위험구간 · 톨게이트 요금 · 주차장/건물 내 안내 차단 ──

    /**
     * v3.9: 전방 도로표지판·위험구간 상태를 갱신한다.
     * - OSM Overpass(`traffic_sign`·`hazard`·`crossing`·`highway=crossing`·`school_zone`·`sharp_curve`·
     *   `icy_road`·`falling_rocks`·`steep_incline`) + 기존 어린이보호구역 내장 DB(12,400곳)를 합친다.
     * - [RoadSignAlertPolicy] 가 250m 안 전방 표지를 고르고, 표지마다 한 번만 TTS 로 알린다.
     * - 어린이보호구역 음성은 기존 어린이보호구역 안내가 맡으므로 여기서는 중복 발화하지 않는다.
     */
    /**
     * v0.99 (#4 `v0.99-TRAFFIC-CALMING-3PATH-01` · #7 `v0.99-NODELINK-TURNINFO-BUNDLE-01`): **표지 특징 목록 공용 빌더** —
     * 실주행([updateRoadSignState])·기본 모의주행·`fromRoute`([demoStateMessage])가 **같은 함수**로 같은 좌표의
     * OSM 표지(`RoadSignClient.cached`, `traffic_calming` 포함)·어린이보호구역 DB·표준노드링크 회전제한을 만든다.
     */
    private fun buildRoadSignFeatures(
        lat: Double,
        lng: Double,
        suppressHighwaySchool: Boolean,
        nextManeuver: String,
        refresh: Boolean
    ): List<RoadSignFeature> {
        ensureBundledIndexes()
        if (refresh) RoadSignClient.refresh(lat, lng)
        val features = ArrayList<RoadSignFeature>()
        // v0.86.1: 고속도로·도시고속도로 주행 중에는 OSM 표지(POI) 스쿨존도 표지·음성에 싣지 않는다
        val highwayZoneSuppressed = suppressHighwaySchool
        features.addAll(RoadSignClient.cached(lat, lng, 320.0).filter {
            !(highwayZoneSuppressed && it.kind == RoadSignKind.SCHOOL_ZONE)
        })
        if (!highwayZoneSuppressed) {
            try {
                for (z in effectiveSchoolZonesNear(lat, lng, 320.0)) {
                    features.add(RoadSignFeature("school_zone:${z.key}", RoadSignKind.SCHOOL_ZONE, z.lat, z.lng, z.name))
                }
            } catch (_: Exception) {
            }
        }
        // v0.99 (#7): 표준노드링크 회전제한 — 다음 회전 방향과 일치하는 전일제·전면 금지만 공식 보조 경고로 합류.
        //   시간제(turnOper=1)·조건부(001/002/012)는 제외, 목록에 없으면 아무 것도 넣지 않는다(허용 아님 — 미수록).
        try {
            for (w in com.rokid.hud.shared.guide.TurnInfoIndex.warningsNear(lat, lng, nextManeuver,
                com.rokid.hud.shared.guide.TurnInfoIndex.WARN_RANGE_M)) {
                features.add(
                    RoadSignFeature(
                        key = "turninfo:${w.nodeId}:${w.turnType}",
                        kind = RoadSignKind.TURN_RESTRICTED,
                        lat = w.lat, lng = w.lng,
                        name = w.label,
                        speech = w.speech
                    )
                )
            }
        } catch (_: Exception) {}
        return features
    }

    /** v0.99 (#4): 표지 특징 목록 → HUD 표지 상태(종류·문구·거리) — 실주행·모의주행 공용. */
    private fun roadSignDisplay(
        features: List<RoadSignFeature>, lat: Double, lng: Double, heading: Float?
    ): Triple<String, String, Int> {
        val nearest = roadSignTracker.nearestAhead(lat, lng, heading, features, RoadSignAlertPolicy.ALERT_RANGE_M)
            ?: return Triple("", "", -1)
        val (f, d) = nearest
        val text = when {
            f.kind == RoadSignKind.SCHOOL_ZONE && f.name.isNotBlank() -> f.name
            f.kind == RoadSignKind.TURN_RESTRICTED && f.name.isNotBlank() -> f.name
            else -> f.kind.labelKo
        }
        return Triple(f.kind.key, text, d)
    }

    private fun updateRoadSignState(loc: Location) {
        if (!isDrivingGuidance()) {
            roadSignKind = ""
            roadSignText = ""
            roadSignDistM = -1
            roadSignTracker.reset()
            // v5.0: 주의 구간 상태도 함께 비운다
            cautionTracker.reset()
            cautionKind = ""
            cautionText = ""
            cautionDistM = -1
            return
        }
        val lat = loc.latitude
        val lng = loc.longitude
        // v0.86.1: 고속도로·도시고속도로 주행 중에는 OSM 표지(POI) 스쿨존도 표지·음성에 싣지 않는다
        val highwayZoneSuppressed = isSchoolZoneSuppressedOnHighway(loc)
        val nextManeuver = try { navigationManager?.currentManeuver.orEmpty() } catch (_: Exception) { "" }
        val features = buildRoadSignFeatures(lat, lng, highwayZoneSuppressed, nextManeuver, refresh = true)
        val heading = lastHeadingDeg
        val now = System.currentTimeMillis()
        // v6.4.2: 정차(<1.0m/s) 보호 — 속도를 모르면(hasSpeed=false·lastSpeed<=0) null 로 두어 정차 보호를 끈다.
        val speedMpsForRoadSign: Float? =
            if (loc.hasSpeed()) loc.speed else if (lastSpeed > 0f) lastSpeed else null
        // v5.0: 급커브 음성은 CautionZonePolicy(600m/300m/직전 단계)가 맡는다 — 여기서 중복 발화하지 않는다.
        roadSignTracker.onLocation(
            lat, lng, heading, features, now,
            skipKinds = setOf(RoadSignKind.SHARP_CURVE),
            speedMps = speedMpsForRoadSign
        )?.let { alert ->
            announceGuidance(alert.speech)
        }
        val display = roadSignDisplay(features, lat, lng, heading)
        roadSignKind = display.first
        roadSignText = display.second
        roadSignDistM = display.third
        // v5.0: 급커브·사고다발 주의 구간 — 경로 곡률 + OSM sharp_curve + 사고다발 데이터(파일)
        val zones = ArrayList<CautionZone>()
        zones.addAll(routeCautionZones)
        zones.addAll(CautionZonePolicy.fromRoadSignFeatures(features))
        zones.addAll(accidentZonesNear())
        for (alert in cautionTracker.onLocation(lat, lng, heading, zones)) {
            announceGuidance(alert.speech)
        }
        val ahead = CautionZonePolicy.zonesAhead(lat, lng, heading, zones, CautionZonePolicy.ALERT_RANGE_M).firstOrNull()
        if (ahead != null) {
            cautionKind = ahead.first.kind.key
            cautionText = ahead.first.kind.labelKo
            cautionDistM = CautionZonePolicy.roundDist(ahead.second)
        } else {
            cautionKind = ""
            cautionText = ""
            cautionDistM = -1
        }
    }

    /** v5.0: 공공데이터 사고다발지역 파일(`files/accident_prone.json`)을 한 번만 읽어 둔다. */
    private fun accidentZonesNear(): List<CautionZone> {
        if (!accidentZonesLoaded) {
            accidentZones = CautionZonePolicy.loadAccidentProneFromFile(java.io.File(filesDir, "accident_prone.json"))
            accidentZonesLoaded = true
        }
        return accidentZones
    }

    /**
     * v3.9: 전방 500m 톨게이트를 찾아 차종별 예상 통행료와 함께 안내한다.
     * - 톨게이트 위치: OSM `barrier=toll_booth` + TMAP 경로의 `요금소`/`톨게이트` 안내점.
     * - 기준 요금: TMAP `totalFare`(1종 승용) 우선, 없으면 고속도로 주행거리 × 43원/km 추정.
     * - 차종 감면(2026년): 친환경차(전기·수소) 30%, 경차 50%, 내연기관 1종 0%, 화물·승합 2~3종 계수 1.25배.
     */
    private fun updateTollgateState(loc: Location) {
        if (!isDrivingGuidance()) {
            tollName = ""
            tollFareWon = -1
            tollDistM = -1
            tollFareSourceKey = ""
            tollgateTracker.reset()
            return
        }
        val lat = loc.latitude
        val lng = loc.longitude
        TollgateClient.refresh(lat, lng)
        val gates = LinkedHashMap<String, TollGate>()
        for (g in TollgateClient.cached(lat, lng, 1200.0)) gates[g.key] = g
        val routeGates = TollgateRouteSupport.gatesFromRoute(currentRouteResultForToll)
        for (g in routeGates) gates.putIfAbsent(g.key, g)
        // v0.99 (#6 `v0.99-EX-TOLLGATE-LOCATION-BUNDLE-01`): 한국도로공사 공식 영업소 398곳 좌표를 3경로 공통 보강
        try {
            ensureBundledIndexes()
            for (h in com.rokid.hud.shared.guide.HighwayTollgateIndex.nearby(lat, lng, com.rokid.hud.shared.guide.HighwayTollgateIndex.NEARBY_RADIUS_M)) {
                val g = TollGate("ex/${h.code}", TollFarePolicy.normalizeGateName(h.displayName), h.lat, h.lng)
                gates.putIfAbsent(g.key, g)
            }
        } catch (_: Exception) {}
        val heading = lastHeadingDeg
        // v0.90 (#14): 경로 근접·진행 방향 필터 — 옆 도로·반대편 요금소 오안내 차단
        val res = tollgateTracker.update(lat, lng, heading, gates.values.toList(), currentRouteResultForToll?.waypoints)
        if (res == null) {
            tollName = ""
            tollFareWon = -1
            tollDistM = -1
            tollFareSourceKey = ""
            return
        }
        val (approach, _) = res
        val vehicle = try { VehicleClassStore.load(applicationContext) } catch (_: Exception) { VehicleClass.DEFAULT }
        val routeBase = TollgateRouteSupport.baseFareWon(currentRouteResultForToll)
        val fareSource = TollgateRouteSupport.fareSource(currentRouteResultForToll)
        val base = if (routeGates.isNotEmpty()) {
            TollgateRouteSupport.perGateBaseFare(routeBase, routeGates.size)
        } else {
            routeBase
        }
        val fare = TollFarePolicy.discountedWon(base, vehicle)
        tollName = approach.gate.name
        tollDistM = approach.distanceM
        tollFareWon = if (fare > 0) fare else -1
        tollFareSourceKey = if (fare > 0) fareSource.key else ""
        // v0.89 (#7 TOLL-VOICE-NOT-NOTICE-01): notice(시작·종료 전용) 경로에서 분리해 일반 주행 안내 경로로 읽고,
        //   거리 말머리 2단계(500m → 200m)로 나눠 회전·출구 안내가 밀리지 않게 한다.
        when (tollgateTracker.stageFor(approach.gate.key, approach.distanceM)) {
            "far" -> {
                // v0.90 (#14): 게이트 여러 곳이면 총 통행료를 균등 분배한 추정임을 정직하게 덧붙인다
                val splitNote = if (routeGates.size > 1) " " + TollgateRouteSupport.perGateEstimateNote(routeGates.size) else ""
                announceDrivingVoice(
                    TollFarePolicy.stage1Speech(approach.distanceM, approach.gate.name, vehicle, fare, fareSource) + splitNote
                )
            }
            "near" -> announceDrivingVoice(TollFarePolicy.stage2Speech(approach.distanceM, approach.gate.name))
            else -> {}
        }
    }

    /**
     * v3.9: 주차장·건물 내 판정 — [IndoorParkingGuard] 를 갱신한다.
     * 판정 중에는 턴바이턴 음성(회전·유턴)을 막고, 폰·안경에는 조용히 상태 한 줄만 보여 준다.
     */
    private fun updateIndoorParkingState(loc: Location) {
        if (!isDrivingGuidance()) {
            indoorParkingActive = false
            indoorParkingGuard.reset()
            return
        }
        val lat = loc.latitude
        val lng = loc.longitude
        IndoorPlaceClient.refresh(lat, lng)
        val place = IndoorPlaceClient.cached(lat, lng)
        val speed = if (loc.hasSpeed()) loc.speed else if (lastSpeed >= 0f) lastSpeed else -1f
        indoorParkingGuard.update(
            accuracyM = if (loc.hasAccuracy()) loc.accuracy else 0f,
            speedMps = speed,
            parkingDistM = place?.parkingDistM ?: -1.0,
            buildingDistM = place?.buildingDistM ?: -1.0,
            // v5.9 (7): 야외 평면 주차장은 차단하지 않는다 — 지하·다층·옥상만 실내로 본다.
            parkingCovered = place?.parkingCovered ?: true
        )
        // v0.90 (W-05): 화면 가림(indoorParking)은 OSM 주차장·건물 근거가 있을 때만 — GPS 정확도만 나쁜
        //   `indoor_gps`(장대터널·고층빌딩 정체) 추정으로 안내를 가리지 않는다.
        indoorParkingActive = indoorParkingGuard.indoorPlaceActive
    }

    /** v4.6: 폰 상단 배너 — 고가·터널·진출·합류 구조물 진입 안내 한 줄. 없으면 null. */
    fun structureBannerText(): String? {
        if (!isDrivingGuidance()) return null
        val nav = navigationManager ?: return null
        val (kind, name) = nav.structureAt(lastLat, lastLng)
        if (kind == StructureKind.NONE) return null
        val dist = nav.getDisplayDistanceToNextStep(lastLat, lastLng)
        return PhoneNavMapPolicy.structureBanner(kind, name, dist)
    }

    /** v5.3 (#4): 폰 상단 배너 — 고속도로·IC/JC 진입·진출 안내(`서인천IC · 경인고속도로 진입 · 서울 방면 · 400m`). 없으면 null. */
    fun highwayGuideBannerText(): String? {
        if (!isDrivingGuidance()) return null
        val t = lastHighwayGuideText.trim()
        return t.ifBlank { null }
    }

    /** v5.3 (#1): 폰 상단 배너 — 대중교통 승차 안내(`🚏 시청앞 정류장 · 72번 버스 탑승`). 없으면 null. */
    fun transitBoardBannerText(): String? {
        val t = navigationManager?.transitBoardText.orEmpty().trim()
        return t.ifBlank { null }
    }

    /** v3.9: 폰 상단 배너 — 구간단속 남은 거리(`구간단속 1.2km 남음 · 제한 80km/h`). 없으면 null. */
    fun sectionSpeedBannerText(): String? =
        if (sectionRemainingM >= 0) SectionSpeedGuide.displayText(sectionRemainingM, sectionLimitKmh, sectionAvgKmh) else null

    /** v3.9: 폰 상단 배너 — 전방 톨게이트와 차종별 예상 통행료. 없으면 null. */
    fun tollBannerText(): String? {
        if (tollName.isBlank() || tollDistM < 0) return null
        val vehicle = try { VehicleClassStore.load(applicationContext) } catch (_: Exception) { VehicleClass.DEFAULT }
        val source = TollFareSource.fromKey(tollFareSourceKey)
        // v0.78 (TOLLGATE-LANE-01): 폰 배너에도 하이패스 차로 확인 · 30km/h 큐를 붙인다
        return TollFarePolicy.displayTextWithSource(tollName, vehicle, tollFareWon, tollDistM, source) +
            com.rokid.hud.shared.guide.TollgateCuePolicy.bannerSuffix()
    }

    /** v3.9: 폰 상단 배너 — 전방 도로표지판/위험구간(`보행자 주의구간 180m 전`). 없으면 null. */
    fun roadSignBannerText(): String? {
        if (roadSignKind.isBlank() || roadSignDistM < 0) return null
        return "${roadSignText.ifBlank { RoadSignKind.fromKey(roadSignKind)?.labelKo.orEmpty() }} ${roadSignDistM}m 전"
    }

    /** v5.0: 폰 상단 배너 — 급커브·사고다발 주의구간(`사고다발 구간 300m 전`). 없으면 null. */
    fun cautionBannerText(): String? {
        if (cautionText.isBlank() || cautionDistM < 0) return null
        return "$cautionText ${cautionDistM}m 전"
    }

    /** v3.9: 지금 주차장·건물 안으로 판정 중인지. */
    fun indoorParkingActiveNow(): Boolean = indoorParkingActive

    // ── v2.22: 2시간 연속 주행 휴식 알림 + 도착 전 주차장 ─────────────────

    /**
     * 주행 세션을 유지·갱신하고, 필요하면 휴식 알림과 도착 전 주차장 안내를 낸다.
     * - 15분 넘게 서 있으면 주행 세션을 끊는다(주차·정차).
     * - 주행 2시간이 지나면 앞쪽(10~30km) 휴게소·졸음쉼터를 찾아 알리고, 이후 1시간마다 반복한다.
     * - 목적지 500m 안으로 들어오면 목적지 주변 주차장을 한 번 찾아 알린다.
     */
    private fun updateRestAndParking(loc: Location) {
        if (!isDrivingGuidance()) return
        val now = System.currentTimeMillis()
        val nav = navigationManager
        val navigating = nav?.isNavigating == true
        val speedKmh = loc.speed.coerceAtLeast(0f) * 3.6f

        if (navigating && (speedKmh >= 5f || now - lastMovingAtMs < RestReminderPolicy.STATIONARY_RESET_MS)) {
            if (speedKmh >= 5f) lastMovingAtMs = now
            if (driveStartMs <= 0L) driveStartMs = now
        } else if (driveStartMs > 0L && now - lastMovingAtMs > RestReminderPolicy.STATIONARY_RESET_MS) {
            // 15분 넘게 멈춰 있었으면 주행 세션을 새로 시작한다(다시 출발할 때).
            driveStartMs = 0L
            lastRestReminderMs = 0L
        }

        if (driveStartMs > 0L && !restChecking &&
            RestReminderPolicy.isDue(driveStartMs, lastRestReminderMs, now)
        ) {
            restChecking = true
            val lat = loc.latitude
            val lng = loc.longitude
            // 경로선이 있으면 10~30km 앞 지점 주변에서 휴게소를 찾는다(없으면 현재 위치 주변).
            val route = navigationManager?.routePoints ?: emptyList()
            auxExecutor.execute {
                try {
                    val anchor = RestStopFinder.anchorAhead(route, lat, lng)
                    val searchLat = anchor?.latitude ?: lat
                    val searchLng = anchor?.longitude ?: lng
                    val keys = RouteApiSettings.load(applicationContext)
                    val found = if (keys.hasTmap) {
                        try {
                            TmapClient.searchPoi("휴게소", keys.tmapKey, searchLat, searchLng, count = 10)
                        } catch (_: Exception) {
                            emptyList()
                        }
                    } else emptyList()
                    val best = RestStopFinder.nearest(found, searchLat, searchLng) { it.lat to it.lng }
                    val elapsed = now - driveStartMs
                    val text = if (best != null) {
                        val name = best.displayName.substringBefore(",").trim()
                        val d = AheadGeometry.haversineM(lat, lng, best.lat, best.lng).toInt()
                        val distText = if (d >= 1000) "${d / 1000}km 앞" else "${(d / 100) * 100}m 앞"
                        "${RestReminderPolicy.message(elapsed)} $distText $name"
                    } else {
                        RestReminderPolicy.message(elapsed)
                    }
                    lastRestReminderMs = System.currentTimeMillis()
                    mainHandler.post {
                        uiCallback?.onRestReminder(text)
                        sendNotification("휴식 알림", text, null)
                    }
                } finally {
                    restChecking = false
                }
            }
        }

        val destLat = nav?.destinationLatitude ?: 0.0
        val destLng = nav?.destinationLongitude ?: 0.0
        if (navigating && destLat != 0.0 && destLng != 0.0) {
            val distToDest = AheadGeometry.haversineM(loc.latitude, loc.longitude, destLat, destLng)
            val destKey = String.format(java.util.Locale.US, "%.5f,%.5f", destLat, destLng)
            if (destKey != parkingDestKey) {
                parkingDestKey = destKey
                parkingSearched = false
            }
            if (!parkingSearching && ArrivalParkingPlanner.shouldSearch(distToDest, true, parkingSearched)) {
                parkingSearching = true
                auxExecutor.execute {
                    try {
                        val keys = RouteApiSettings.load(applicationContext)
                        val found = if (keys.hasTmap) {
                            try {
                                TmapClient.searchPoi("주차장", keys.tmapKey, destLat, destLng, count = 10)
                            } catch (_: Exception) {
                                emptyList()
                            }
                        } else emptyList()
                        val parking = ArrivalParkingPlanner.pickNearest(found, destLat, destLng)
                        if (parking != null) {
                            parkingSearched = true
                            val text = ArrivalParkingPlanner.notifyText(parking, destLat, destLng)
                            mainHandler.post {
                                uiCallback?.onArrivalParking(ArrivalParkingPlanner.speechText(parking, destLat, destLng))
                                sendNotification("도착 전 주차장", text, null)
                            }
                        }
                    } finally {
                        parkingSearching = false
                    }
                }
            }
        }
    }

    // ── v2.22: 주변 주유소·충전소 가격을 안경 지도에 전송 ─────────────────

    /**
     * 주행 중 주변 주유소 가격을 90초/500m 간격으로 다시 조회해 안경에 보낸다.
     * 설정에서 "지도에 주유소 가격"을 끄면 아무것도 보내지 않는다.
     */
    private fun refreshFuelPricesIfNeeded(lat: Double, lng: Double) {
        if (!isDrivingGuidance()) return
        val prefs = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
        if (!prefs.getBoolean(PREF_SHOW_FUEL_PRICES, true)) return
        if (fuelQuerying) return
        val now = System.currentTimeMillis()
        val moved = AheadGeometry.haversineM(lat, lng, lastFuelLat, lastFuelLng) > FUEL_MOVE_M
        if (now - lastFuelQueryMs < FUEL_MIN_INTERVAL_MS && !moved) return
        val keys = try { RouteApiSettings.load(applicationContext) } catch (_: Exception) { null } ?: return
        if (keys.tmapKey.isBlank()) return
        val (fuelKind, opinetKey) = FuelStationClient.loadSettings(applicationContext)
        fuelQuerying = true
        lastFuelQueryMs = now
        lastFuelLat = lat
        lastFuelLng = lng
        fuelExecutor.execute {
            try {
                val result = FuelStationClient.search(lat, lng, fuelKind, opinetKey, keys.tmapKey)
                val hud = FuelStationClient.topForHud(result.stations, 6).map { s ->
                    com.rokid.hud.shared.protocol.FuelStationItem(
                        lat = s.lat, lng = s.lng, name = s.name.substringBefore(",").trim(),
                        kind = fuelKind.key, priceWon = s.priceWon,
                        isCheapest = false, distanceM = s.distanceM
                    )
                }
                // 가격이 있는 것 중 가장 싼 곳 하나를 강조한다.
                val cheapest = hud.filter { it.priceWon > 0 }.minByOrNull { it.priceWon }
                val items = hud.map { if (cheapest != null && it.name == cheapest.name && it.priceWon == cheapest.priceWon) it.copy(isCheapest = true) else it }
                if (items.isNotEmpty()) {
                    cachedFuelPrices = FuelPricesMessage(items, fuelKind.key)
                    mainHandler.post {
                        cachedFuelPrices?.let { broadcast(ProtocolCodec.encodeFuelPrices(it)) }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "주유소 가격 갱신 실패: ${e.message}")
            } finally {
                fuelQuerying = false
            }
        }
    }

    // ── v2.22: 안경 터치 메뉴·제보 동작 ─────────────────────────────────────

    /** 안경 터치 메뉴·결과 넘기기 동작을 처리한다. */
    private fun handleHudAction(action: String, value: Int, text: String = "") {
        // v6.0 C5-02: SPP 판독 스레드에서 stopNavigation() 을 직접 부르지 않도록 메인 스레드로 위임
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { handleHudAction(action, value, text) }
            return
        }
        Log.i(TAG, "안경 동작: $action ($value)")
        when (action) {
            "cancel_route" -> {
                // v2.25: 가상 체험 중이면 체험을 멈춘다(실제 안내 중이면 기존대로 중지).
                if (isDemoRunning()) stopNavigationDemo(announce = true) else stopNavigation()
            }
            "camera_report" -> reportMobileCameraAtCurrent()
            "voice_command" -> handleVoiceStart()
            // v3.9: 안경테 1회 터치 → 음성 제보·보정 듣기
            "voice_report_trigger" -> startVoiceFieldReport()
            // v6.8 (A-05): 안경 앱 로컬 STT 가 알아들은 음성 제보 텍스트
            "voice_report_text" -> handleGlassesVoiceReportText(text)
            "voice_cancel" -> {
                voiceNavigator?.cancel()
                cancelVoiceFieldReport()
            }
            "result_next", "result_prev" -> voiceNavigator?.onGlassesAction(action, "")
            "result_pick" -> voiceNavigator?.onGlassesAction("start", "")
            "menu_open", "menu_close" -> { /* 메뉴는 안경이 직접 그린다 */ }
            // v6.3 지시 11①: 안경 앱 실행 → BT SPP 로 들어온 깨우기 요청 → 포그라운드 유지 + 알림/전경 시도
            "wake_phone" -> handleWakeFromGlasses()
            // v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 안경이 autoExitNow 를 받고 보낸 종료 확인 — flush 뒤 소켓을 닫는다
            "auto_exit_ack" -> {
                if (arrivalExitPending && arrivalExitFlushAtMs > 0L) {
                    arrivalExitAckReceived = true
                    Log.i(TAG, "도착 종료 ack 수신 — ${ArrivalExitTimingPolicy.ackFinishDelayMs()}ms 뒤 소켓 정리")
                    mainHandler.removeCallbacks(arrivalExitCloseCheckRunnable)
                    mainHandler.postDelayed({ finishArrivalExitSequence() }, ArrivalExitTimingPolicy.ackFinishDelayMs())
                }
            }
            else -> Log.d(TAG, "알 수 없는 안경 동작: $action")
        }
    }

    /** v6.3 지시 11①: 상태 읽기 — 마지막 안경 깨우기 수신 시각 */
    @Volatile var lastWakeFromGlassesAtMs: Long = 0L
        private set

    /**
     * v6.3 지시 11①: **안경 앱이 실행되면 폰 앱을 깨운다**.
     *  - BT SPP 서버(이 서비스)가 이미 살아있어 안경이 연결할 수 있는 상태다 → 포그라운드 유지 + 설정 재전송.
     *  - 폰 앱 화면을 앞으로: Android 10~16 의 백그라운드 액티비티 실행 제한(BAL) 때문에
     *    `SYSTEM_ALERT_WINDOW` 등 허용이 있으면 바로 `startActivity`, 아니면
     *    "안경 연결됨 — 폰 앱 열기" 고우선 알림을 띄우는 지분 폴백을 쓴다(불법 무음 기동 시도 안 함).
     */
    private fun handleWakeFromGlasses() {
        lastWakeFromGlassesAtMs = System.currentTimeMillis()
        try { startForegroundWithTypes() } catch (_: Exception) {}
        cachedSettings?.let { try { broadcast(ProtocolCodec.encodeSettings(it)) } catch (_: Exception) {} }
        val canStartActivity = try {
            android.provider.Settings.canDrawOverlays(this)
        } catch (_: Exception) { false }
        var broughtToFront = false
        if (canStartActivity) {
            try {
                val i = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(i)
                broughtToFront = true
            } catch (e: Exception) {
                Log.w(TAG, "wake_phone: 백그라운드 전경 시도 차단됨(BAL): ${e.message}")
            }
        }
        if (!broughtToFront) {
            try {
                val pi = android.app.PendingIntent.getActivity(
                    this, 42, Intent(this, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP) },
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                val notif = NotificationCompat.Builder(this, HudApplication.CHANNEL_ID)
                    .setContentTitle("안경에서 Balni 내비를 실행했습니다")
                    .setContentText("탭해서 폰 앱을 열어 주세요 (Gemini 연결·경로 확인)")
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                nm?.notify(NOTIF_WAKE_FROM_GLASSES, notif)
            } catch (e: Exception) {
                Log.w(TAG, "wake_phone 알림 실패: ${e.message}")
            }
        }
        Log.i(TAG, "wake_phone 처리 — 전경=$broughtToFront (canDrawOverlays=$canStartActivity, clients=${clients.size})")
    }

    // ── v3.9: 안경테 1회 터치 → 음성 제보·보정 ──────────────────────────────

    /** v6.8: 안경 로컬 STT / 폰 STT 중 먼저 알아들은 문장 중복 방지 */
    @Volatile private var lastVoiceReportText: String = ""
    @Volatile private var lastVoiceReportAtMs: Long = 0L
    /** v0.71.2 (VOICE-01): 안경 원터치 트리거 중복 전송 디바운스 — 이 간격 안의 중복 트리거는 듣기를 취소하지 않고 무시한다 */
    private var lastVoiceTriggerAtMs: Long = 0L
    private val voiceTriggerDebounceMs: Long = 800L

    /**
     * v6.8 (A-05): **안경 앱 로컬 STT 결과** — 안경 마이크로 알아들은 문장을 그대로 받아 즉시 반영/기록한다.
     * 폰 마이크 STT와 병렬로 시도하므로 먼저 온 문장을 쓰고, 같은 문장이 4초 안에 또 오면 무시한다.
     */
    private fun handleGlassesVoiceReportText(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val now = System.currentTimeMillis()
        if (t == lastVoiceReportText && now - lastVoiceReportAtMs < 4_000L) return
        lastVoiceReportText = t
        lastVoiceReportAtMs = now
        // 폰 마이크로 듣고 있던 제보가 있으면 정리(이중 처리 방지)
        try { cancelVoiceFieldReport() } catch (_: Exception) {}
        val cmd = VoiceFieldReportParser.parse(t)
        val unknown = cmd is FieldReportCommand.Unknown
        // 안경 문장도 피드백 큐에 남긴다(텍스트·위치·속도 메타)
        try {
            voiceFieldReporter?.saveFeedback(
                sttText = t,
                command = if (unknown) "Unknown" else cmd.javaClass.simpleName,
                applied = !unknown,
                note = if (unknown) "recorded_only glasses_stt" else "glasses_stt"
            )
        } catch (_: Exception) {}
        broadcastVoicePrompt("idle", "")
        handleFieldReportResult(t)
    }

    /** 안경·폰 상단 `[🎤 음성 제보]` 버튼 → 음성 듣기 시작. 사용할 수 없으면 false. */
    fun startVoiceFieldReport(): Boolean {
        // v0.71.2 (VOICE-01): 안경 원터치가 짧은 간격에 두 번 도착해도(키 반복·중복 전송) 방금 시작한 듣기를
        //   취소하지 않도록 디바운스한다. 취소는 안경이 보내는 voice_cancel 로만 한다.
        val nowMs = android.os.SystemClock.elapsedRealtime()
        if (nowMs - lastVoiceTriggerAtMs < voiceTriggerDebounceMs) {
            Log.i(TAG, "음성 제보 트리거 중복 무시 (${nowMs - lastVoiceTriggerAtMs}ms)")
            return true
        }
        lastVoiceTriggerAtMs = nowMs
        // v5.2 (#8): 마이크 권한이 없으면 조용히 죽지 않고 안경·폰에 이유를 남긴다(권한은 앱 시작 시 요청).
        val micOk = try {
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) { true }
        if (!micOk) {
            broadcastVoicePrompt("error", "마이크 권한이 필요합니다 — 폰 앱에서 권한을 허용해 주세요")
            mainHandler.postDelayed({ broadcastVoicePrompt("idle", "") }, 2_500L)
            return false
        }
        // v5.2 (#8): 안경테 1회 터치가 서비스 시작 직후(초기화 전)에 와도 리스너를 지연 초기화한다
        if (voiceFieldReporter == null) {
            try { initVoiceFieldReporter() } catch (_: Exception) {}
        }
        val reporter = voiceFieldReporter
        if (reporter == null) {
            broadcastVoicePrompt("error", "음성 제보를 준비하지 못했습니다")
            mainHandler.postDelayed({ broadcastVoicePrompt("idle", "") }, 2_000L)
            return false
        }
        if (reporter.isListening) {
            cancelVoiceFieldReport()
            return false
        }
        // 목적지 음성 대화가 떠 있으면 조용히 정리한 뒤 제보를 듣는다.
        voiceNavigator?.cancelSilent()
        // v0.75 (VOICE-DUCK-01): 내비 TTS·경고음이 출력 중이어도 원터치 제보를 받는다 —
        //   진행 중인 소리를 즉시 멈추고 오디오 포커스·SCO 를 정리한 뒤 정착 대기 후 듣기 시작한다.
        val ducked = duckAudioForVoiceReport()
        broadcastVoicePrompt("listening", "🎤 음성 제보 대기 중...")
        val started = reporter.start(
            settleMs = com.rokid.hud.shared.guide.VoiceDuckPolicy.settleDelayMs(ducked)
        )
        if (!started) {
            broadcastVoicePrompt("error", "음성 인식을 시작하지 못했습니다")
            mainHandler.postDelayed({ broadcastVoicePrompt("idle", "") }, 2_000L)
        }
        return started
    }

    /**
     * v0.75 (VOICE-DUCK-01): 원터치 음성 제보 직전 오디오 덕킹.
     * ① TTS 중지 → ② 경고음(과속·주의) 중지 → ③ 오디오 포커스 반납 → ④ SCO/통화모드 해제.
     * @return 실제로 무언가 끊었으면 true(정착 대기 적용).
     */
    private fun duckAudioForVoiceReport(): Boolean {
        val ttsSpeaking = try { voiceNavigator?.isSpeakingNow() == true } catch (_: Exception) { false }
        val chimePlaying = try { speedAlertChime.isPlayingNow() } catch (_: Exception) { false }
        val ducked = com.rokid.hud.shared.guide.VoiceDuckPolicy.shouldDuck(ttsSpeaking, chimePlaying)
        // MainActivity 가 가진 TTS(길안내 음성)도 콜백으로 함께 중단한다
        try { uiCallback?.onVoiceReportDuck() } catch (_: Exception) {}
        try { speedAlertChime.stopNow() } catch (_: Exception) {}
        try { warningChime.stopNow() } catch (_: Exception) {}
        try { voiceNavigator?.stopSpeechNow() } catch (_: Exception) {}
        // v0.82 (#17): 제보기가 **소유한** SCO 일 때만 양보한다 — 라우터·TTS 가 잡은 SCO 를 날려 안내 음성이 폰 스피커로 새지 않게
        if (voiceFieldReporter?.ownsAudio() == true) {
            try { voiceFieldReporter?.yieldAudio() } catch (_: Exception) {}
        }
        Log.i(TAG, "음성 제보 덕킹 — tts=$ttsSpeaking chime=$chimePlaying ducked=$ducked")
        return ducked
    }

    /** v3.9: 지금 음성 제보를 듣고 있는지(폰 버튼 표시·중복 호출 방지용). */
    fun isVoiceFieldReportListening(): Boolean = voiceFieldReporter?.isListening == true

    private fun cancelVoiceFieldReport() {
        val r = voiceFieldReporter ?: return
        if (r.isListening) {
            r.cancel()
            broadcastVoicePrompt("idle", "")
        }
    }

    private fun broadcastVoicePrompt(state: String, message: String) {
        broadcast(ProtocolCodec.encodeVoicePrompt(VoicePromptMessage(
            state = state, destination = "", mode = TravelMode.DRIVING.key, message = message
        )))
    }

    /** 음성 제보 인식 결과 문장 → [VoiceFieldReportParser] 로 해석해 즉시 반영·확인 음성. */
    private fun handleFieldReportResult(text: String) {
        val cmd = VoiceFieldReportParser.parse(text)
        // v6.8 (A-05): `"목적지 ○○ 검색"` 같은 목적지 음성 의도는 VoiceNavigator 로 넘긴다
        //   (예전에는 안경 1터치가 안내 종료 후 목적지 대화로 빠져 "다시 한 번 말씀해 주세요"가 반복됐다)
        if (cmd is FieldReportCommand.Unknown) {
            val forwarded = try { voiceNavigator?.onRecognizedText(text) == true } catch (_: Exception) { false }
            if (forwarded) { broadcastVoicePrompt("idle", ""); return }
        }
        val confirmation = executeFieldReport(cmd)
        broadcastVoicePrompt("idle", "")
        if (!confirmation.isNullOrBlank()) {
            announceGuidance(confirmation)
            uiCallback?.onRoutePreferenceNotice(confirmation)
        }
    }

    /** 해석된 제보·보정 명령을 즉시 반영하고 확인 TTS 문장을 돌려준다(취소는 null). */
    private fun executeFieldReport(cmd: FieldReportCommand): String? {
        fun currentPos(): Pair<Double, Double>? {
            val pos = navigationManager?.displayState()
            val lat = pos?.lat ?: lastLat
            val lng = pos?.lng ?: lastLng
            return if (lat == 0.0 && lng == 0.0) null else Pair(lat, lng)
        }
        fun currentManeuverKey(): String =
            navigationManager?.currentManeuver?.takeIf { it.isNotBlank() } ?: "straight"
        // v0.91 (#6): 차선 보정을 지금 안내 중인 회전(교차로) 신원(stepKey, maneuver)에 묶는다.
        fun currentLaneStep(): Pair<String, String> {
            val p = currentPos() ?: return Pair("", currentManeuverKey())
            val nav = navigationManager ?: return Pair("", currentManeuverKey())
            val turn = try { nav.currentGuidanceTurn(p.first, p.second) } catch (_: Exception) { null }
                ?: return Pair("", currentManeuverKey())
            val s = turn.step
            return Pair(
                UserLaneOverrideStore.stepKeyOf(s.locationLat, s.locationLng),
                s.maneuver.ifBlank { currentManeuverKey() }
            )
        }

        return when (cmd) {
            is FieldReportCommand.CancelNavigation -> {
                stopNavigation()
                null
            }
            is FieldReportCommand.SetSpeedLimit -> {
                if (reportSpeedLimitHere(cmd.kmh)) {
                    "현재 위치 제한속도를 ${cmd.kmh}킬로로 반영했습니다. ${RoadReportSettings.statusSummary(applicationContext)}"
                } else {
                    "현재 위치를 확인하지 못해 제한속도를 반영하지 못했습니다."
                }
            }
            is FieldReportCommand.QuerySpeedLimit -> {
                var limit = currentLimitKmh
                if (limit <= 0) {
                    currentPos()?.let { (lat, lng) ->
                        limit = effectiveSpeedLimitKmh(lat, lng)
                    }
                }
                if (limit > 0) "현재 제한속도는 ${limit}킬로입니다." else "현재 제한속도를 확인 중입니다."
            }
            is FieldReportCommand.QueryRemainingDistance -> {
                // v0.80 (REMAINING-KM-DISPLAY-01): 목적지까지 남은 거리 음성 안내 — 안경 하단 왼쪽에도 항상 표시된다
                val (lat, lng) = currentPos() ?: Pair(0.0, 0.0)
                val remain = if (lat != 0.0 || lng != 0.0) remainingDestinationDistM(lat, lng) else -1
                if (remain >= 0) {
                    val spoken = if (remain >= 1000) String.format(java.util.Locale.US, "%.1f킬로미터", remain / 1000.0) else "${remain}미터"
                    "목적지까지 남은 거리는 $spoken 입니다."
                } else "목적지까지 남은 거리를 확인하지 못했습니다."
            }
            is FieldReportCommand.ReportMobileCamera -> {
                if (reportMobileCameraHere()) {
                    currentPos()?.let { p ->
                        queueCameraCrudFeedback("mobile", "add", p.first, p.second, true, "reportMobileCameraHere")
                    }
                    "이동식 단속 카메라를 등록했습니다. 안경에 이동식 카메라 그림을 표시합니다."
                } else "현재 위치를 확인하지 못해 등록하지 못했습니다."
            }
            is FieldReportCommand.ReportFixedCamera -> {
                val p = currentPos()
                if (p == null) {
                    "현재 위치를 확인하지 못해 과속 단속 카메라를 반영하지 못했습니다."
                } else if (cmd.add) {
                    // v0.77 (VOICE-CAMERA-CRUD-01): 과속 카메라 등록 — 로컬 알림 + 실제 카메라 목록(updateSpeedCameraState)에 반영
                    val saved = roadAlertStore.add("fixed_camera", p.first, p.second, text = "고정 단속 카메라")
                    if (saved != null) {
                        submitRoadReport("fixed_camera", "add", p.first, p.second)
                        queueCameraCrudFeedback("fixed", "add", p.first, p.second, true, "roadAlertStore.add")
                        broadcastStateNow()
                        "현재 위치에 과속 카메라를 등록했습니다."
                    } else "과속 카메라를 저장하지 못했습니다."
                } else {
                    // v0.77: 과속 카메라 삭제 — 내가 등록한 카메라 제거 + 공공 DB 카메라 억제 블랙리스트 등록
                    val (removedUser, suppressed) = deleteCameraAt(p.first, p.second, mobile = false)
                    val ok = removedUser > 0 || suppressed > 0
                    submitRoadReport("fixed_camera", "remove", p.first, p.second)
                    queueCameraCrudFeedback("fixed", "remove", p.first, p.second, ok, "removedUser=$removedUser suppressed=$suppressed")
                    broadcastStateNow()
                    if (ok) {
                        val extra = if (suppressed > 0) " 인근 공공 카메라 ${suppressed}대도 더 이상 안내하지 않습니다." else ""
                        "과속 카메라를 삭제했습니다.$extra"
                    } else "근처에 삭제할 과속 카메라가 없습니다."
                }
            }
            is FieldReportCommand.ReportSignalCamera -> {
                // v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 신호 단속 카메라 등록·삭제 —
                //   signal_speed → 신호·과속 동시단속카메라 / signal_only → 신호위반 단속카메라
                val p = currentPos()
                val kind = com.rokid.hud.shared.guide.CameraKindPolicy.normalize(cmd.kind)
                val label = com.rokid.hud.shared.guide.CameraKindPolicy.label(kind)
                val feedbackKind = com.rokid.hud.shared.guide.CameraKindPolicy.feedbackKind(kind)
                if (p == null) {
                    "현재 위치를 확인하지 못해 $label 반영하지 못했습니다."
                } else if (cmd.add) {
                    val storeKind = if (kind == com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_SPEED) "signal_speed_camera" else "signal_camera"
                    val saved = roadAlertStore.add(storeKind, p.first, p.second, text = label)
                    if (saved != null) {
                        submitRoadReport(storeKind, "add", p.first, p.second)
                        queueCameraCrudFeedback(feedbackKind, "add", p.first, p.second, true, "roadAlertStore.add kind=$storeKind")
                        broadcastStateNow()
                        "현재 위치에 $label 등록했습니다."
                    } else "$label 저장하지 못했습니다."
                } else {
                    val (removedUser, suppressed) = deleteSignalCameraAt(p.first, p.second, kind)
                    val ok = removedUser > 0 || suppressed > 0
                    val storeKind = if (kind == com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_SPEED) "signal_speed_camera" else "signal_camera"
                    submitRoadReport(storeKind, "remove", p.first, p.second)
                    queueCameraCrudFeedback(feedbackKind, "remove", p.first, p.second, ok, "removedUser=$removedUser suppressed=$suppressed")
                    broadcastStateNow()
                    if (ok) {
                        val extra = if (suppressed > 0) " 인근 공공 카메라 ${suppressed}대도 더 이상 안내하지 않습니다." else ""
                        "${label} 삭제했습니다.$extra"
                    } else "근처에 삭제할 $label 없습니다."
                }
            }
            is FieldReportCommand.SetSchoolZone -> {
                val p = currentPos()
                if (p == null) {
                    "현재 위치를 확인하지 못해 어린이보호구역 설정을 반영하지 못했습니다."
                } else {
                    try {
                        if (cmd.add) {
                            userSchoolZoneStore.add(p.first, p.second, true)
                        } else {
                            // v0.86.1 (VOICE-SCHOOLZONE-CMD-CLASSIFY-01): 삭제·해제 경로 — 방금 추가한/인근 사용자 제보
                            // 보호구역을 실제로 지우고(최대 1km) 현재 자리에 해제(억제) 오버라이드를 남긴다.
                            userSchoolZoneStore.removeAddedAndSuppress(p.first, p.second)
                        }
                    } catch (_: Exception) {
                    }
                    // 보호구역 추적 상태를 즉시 다시 계산하도록 초기화
                    schoolZoneTracker.clear()
                    schoolZoneDistM = -1
                    schoolZoneName = ""
                    inSchoolZone = false
                    lastSchoolZoneAtMs = 0L
                    broadcastStateNow()
                    submitRoadReport("school_zone", if (cmd.add) "add" else "remove", p.first, p.second)
                    if (cmd.add) "여기 어린이보호구역으로 등록했습니다." else "어린이보호구역 삭제를 반영했습니다."
                }
            }
            is FieldReportCommand.SetElderlyZone -> {
                val p = currentPos()
                if (p == null) {
                    "현재 위치를 확인하지 못해 노인보호구역 설정을 반영하지 못했습니다."
                } else if (cmd.add) {
                    val saved = roadAlertStore.add("elderly_zone", p.first, p.second, text = "노인보호구역")
                    if (saved != null) {
                        submitRoadReport("elderly_zone", "add", p.first, p.second)
                        broadcastStateNow()
                        "여기 노인보호구역으로 등록했습니다."
                    } else "노인보호구역을 저장하지 못했습니다."
                } else {
                    val n = roadAlertStore.removeNear("elderly_zone", p.first, p.second)
                    submitRoadReport("elderly_zone", "remove", p.first, p.second)
                    broadcastStateNow()
                    if (n > 0) "여기 노인보호구역 지정을 해제했습니다." else "해제할 노인보호구역이 없습니다."
                }
            }
            is FieldReportCommand.SetRoadAlert -> {
                val kind = RoadAlertStore.normalizeKind(cmd.kind)
                val label = RoadAlertStore.kindLabel(kind)
                val p = currentPos()
                if (kind.isEmpty() || p == null) {
                    "현재 위치를 확인하지 못해 $label 설정을 반영하지 못했습니다."
                } else if (kind == "mobile_camera") {
                    // v0.70 (MC-01): 실제 이동식 카메라 저장소(MobileCameraStore)에서 가장 가까운 제보를 지운다.
                    // v0.77 (VOICE-CAMERA-CRUD-01): 이동식 카메라 삭제 — 내 제보 제거 + 공공 DB 카메라 억제 블랙리스트 + 피드백 적재
                    val (removedUser, suppressed) = deleteCameraAt(p.first, p.second, mobile = true)
                    val ok = removedUser > 0 || suppressed > 0
                    submitRoadReport("mobile_camera", "remove", p.first, p.second)
                    queueCameraCrudFeedback("mobile", "remove", p.first, p.second, ok, "removedUser=$removedUser suppressed=$suppressed")
                    broadcastStateNow()
                    if (ok) {
                        val extra = if (suppressed > 0) " 인근 공공 카메라 ${suppressed}대도 더 이상 안내하지 않습니다." else ""
                        "이동식 카메라를 삭제했습니다.$extra"
                    } else "근처에 삭제할 이동식 카메라가 없습니다."
                } else if (kind == "school_zone") {
                    executeFieldReport(FieldReportCommand.SetSchoolZone(cmd.add))
                } else if (cmd.add) {
                    val saved = roadAlertStore.add(kind, p.first, p.second)
                    if (saved != null) {
                        submitRoadReport(kind, "add", p.first, p.second)
                        broadcastStateNow()
                        if (kind == "construction") "공사중으로 등록했습니다. 안경에 공사 그림을 표시합니다."
                        else "$label(으)로 등록했습니다."
                    } else "$label 을(를) 저장하지 못했습니다."
                } else {
                    val n = roadAlertStore.removeNear(kind, p.first, p.second)
                    submitRoadReport(kind, "remove", p.first, p.second)
                    broadcastStateNow()
                    if (n > 0) "$label 지정을 해제했습니다." else "해제할 $label 이(가) 없습니다."
                }
            }
            is FieldReportCommand.CorrectLane -> {
                val p = currentPos()
                if (p == null) {
                    "현재 위치를 확인하지 못해 차선 표시 보정을 반영하지 못했습니다."
                } else {
                    val saved = try {
                        val laneStep = currentLaneStep()
                        UserLaneOverridePrefs.get(applicationContext).add(
                            p.first, p.second, cmd.laneNumber, cmd.code,
                            stepKey = laneStep.first, maneuver = laneStep.second
                        )
                    } catch (_: Exception) { null }
                    if (saved == null) {
                        "차선 표시 보정을 저장하지 못했습니다."
                    } else {
                        broadcastStateNow()
                        submitRoadReport("lane", LaneGuidePolicy.encode(listOf(cmd.code)), p.first, p.second)
                        "차선 표시 보정을 반영했습니다."
                    }
                }
            }
            is FieldReportCommand.CorrectLanePattern -> {
                val p = currentPos()
                if (p == null) {
                    "현재 위치를 확인하지 못해 차선 방향 교정을 반영하지 못했습니다."
                } else {
                    val saved = try {
                        val laneStep = currentLaneStep()
                        UserLaneOverridePrefs.get(applicationContext)
                            .addPattern(
                                p.first, p.second, cmd.laneNumbers, cmd.code,
                                stepKey = laneStep.first, maneuver = laneStep.second
                            )
                    } catch (_: Exception) { null }
                    if (saved == null) {
                        "차선 방향 교정을 저장하지 못했습니다."
                    } else {
                        broadcastStateNow()
                        val lanesText = cmd.laneNumbers.joinToString("·") + "차선"
                        val dirText = when (LaneGuidePolicy.directionKey(cmd.maneuver)) {
                            "left" -> "좌회전"
                            "right" -> "우회전"
                            "uturn" -> "유턴"
                            else -> "직진"
                        }
                        val cells = (1..LaneGuidePolicy.MAX_LANES).map { i ->
                            if (i in cmd.laneNumbers) cmd.code else "-"
                        }
                        submitRoadReport("lane", LaneGuidePolicy.encode(cells), p.first, p.second)
                        "차선 방향을 ${lanesText} ${dirText}(으)로 교정했습니다."
                    }
                }
            }
            is FieldReportCommand.CorrectLanePatterns -> {
                // v6.0 사용자 지시 #5: 차선별로 다른 방향 화살표를 한 번에 교정
                val p = currentPos()
                if (p == null) {
                    "현재 위치를 확인하지 못해 차선 방향 교정을 반영하지 못했습니다."
                } else {
                    var allSaved = true
                    try {
                        val prefs = UserLaneOverridePrefs.get(applicationContext)
                        val laneStep = currentLaneStep()
                        for ((lanes, code) in cmd.segments) {
                            if (prefs.addPattern(
                                    p.first, p.second, lanes, code,
                                    stepKey = laneStep.first, maneuver = laneStep.second
                                ) == null) allSaved = false
                        }
                    } catch (_: Exception) { allSaved = false }
                    if (!allSaved) {
                        "차선 방향 교정을 저장하지 못했습니다."
                    } else {
                        broadcastStateNow()
                        val desc = cmd.segments.joinToString(", ") { (lanes, code) ->
                            val dir = when {
                                code.contains("L") && code.contains("R") -> "좌우회전"
                                code.contains("L") -> "좌회전"
                                code.contains("R") -> "우회전"
                                code.contains("U") -> "유턴"
                                else -> "직진"
                            }
                            lanes.joinToString("·") + "차선 " + dir
                        }
                        "차선 방향을 ${desc}(으)로 교정했습니다."
                    }
                }
            }
            is FieldReportCommand.UnsupportedSwitch -> {
                // v0.71 (FB-03): "일어로 바꿔" 등 미지원 전환 발화 — 오안내 없이 구분 기록만 한다
                "음성 제보를 기록했습니다. 확인 후 반영하겠습니다."
            }
            is FieldReportCommand.Unknown -> {
                // v6.7 (2): "다시 한 번 말씀해 주세요" 재요청 루프 제거 — 원문은 VoiceFieldReporter 가 피드백 큐에 저장했다.
                "음성 제보를 기록했습니다. 확인 후 반영하겠습니다."
            }
        }
    }

    /**
     * v5.2 (#18): 도로 제보를 익명 큐에 넣고(집·회사 300m 자동 제외) 공유가 켜져 있으면 중계로 보낸다.
     * 실패·오프라인은 큐에 남아 다음에 재시도된다. 네트워크는 백그라운드 실행기에서 한다.
     */
    /**
     * v0.72 (V072-LIMITBTN-01): **폰 제보 버튼도 비공개 GitHub 피드백 큐에 적재** — 펌업 전 분석·반영용.
     * 음성 제보와 같은 `fieldreports/feedback_{epoch}.json` 큐에 `source=phone_button` 으로 싊고 업로드를 예약한다.
     */
    private fun queuePhoneReportFeedback(
        reportType: String,
        summary: String,
        applied: Boolean,
        note: String,
        lat: Double,
        lng: Double,
        limitKmh: Int,
        source: String = PhoneReportFeedback.SOURCE
    ) {
        try {
            val base = buildVoiceFeedbackMeta()
            val h = currentHeadingForFeedback()
            val heading = h
            val direction = if (heading >= 0f) RoadReportPrivacyFilter.compassDirection(heading) else ""
            val meta = base.copy(
                source = source,
                reportType = reportType,
                sttText = summary,
                command = reportType,
                applied = applied,
                note = note,
                lat = lat,
                lng = lng,
                speedLimitKmh = if (limitKmh > 0) limitKmh else base.speedLimitKmh,
                headingDeg = if (heading >= 0f) heading.toDouble() else -1.0,
                direction = direction
            )
            PhoneReportFeedback.queueAsync(applicationContext, meta, feedbackLogTail())
        } catch (e: Exception) {
            Log.w(TAG, "폰 제보 피드백 큐 적재 실패: ${e.message}")
        }
    }

    /**
     * v0.77 (VOICE-CAMERA-CRUD-01): 카메라 삭제 — ① 내가 등록한 카메라(고정/이동식)를 지우고
     * ② 인근 공공 DB 카메라를 억제 블랙리스트에 넣어 다시는 안내·경고하지 않게 한다.
     * @return (지운 내 카메라 수, 억제한 공공 카메라 수)
     */
    private fun deleteCameraAt(lat: Double, lng: Double, mobile: Boolean): Pair<Int, Int> {
        val now = System.currentTimeMillis()
        val removedUser: Int = if (mobile) {
            val nearest = try { mobileCameraStore.nearby(lat, lng, 120.0).firstOrNull() } catch (_: Exception) { null }
            val n = if (nearest != null) {
                try { mobileCameraStore.remove(nearest) } catch (_: Exception) {}
                1
            } else 0
            n + try { roadAlertStore.removeNear("mobile_camera", lat, lng, CameraDeleteTargetPolicy.SEARCH_RADIUS_M) } catch (_: Exception) { 0 }
        } else {
            try { roadAlertStore.removeNear("fixed_camera", lat, lng, CameraDeleteTargetPolicy.SEARCH_RADIUS_M) } catch (_: Exception) { 0 }
        }
        var suppressed = 0
        try {
            // v0.81 (VOICE-SPEED-CAM-KEYWORD-01): 현위치 120m 만 보던 것을 — 지금 안내 중이거나 방금 통과한 카메라(5분 기억)
            //   우선 + 진행 방향 전방 300m(알림 범위) · 없으면 현위치 120m 폴백.
            //   실주행 실패(feedback_1798262160552 removedUser=0 suppressed=0: 가장 가까운 카메라가 401m 뒤) 수정.
            val alertedKey = alertedCameraKeyForDelete(now)
            val heading = lastHeadingDeg ?: lastValidHeadingDeg?.takeIf { it >= 0f }
            val candidates = cameraDb.getCamerasNear(lat, lng, CameraDeleteTargetPolicy.ALERTED_LOOKAHEAD_M)
            val targets = CameraDeleteTargetPolicy.select(candidates, lat, lng, heading, alertedKey)
            for (cam in targets) {
                if (suppressedCameraStore.isSuppressed(cam, now)) continue
                suppressedCameraStore.add(
                    cam.lat, cam.lng, key = cam.key,
                    note = if (mobile) "voice mobile camera delete" else "voice fixed camera delete",
                    nowMs = now
                )
                suppressed++
            }
        } catch (_: Exception) {}
        // 지운 카메라의 1회 안내·통과 기록을 정리해 재접근 시 다시 울리지 않게 한다
        try {
            cameraSpoken.removeAll { it.startsWith(String.format(java.util.Locale.US, "%.5f,%.5f", lat, lng).take(11)) }
            nearestCameraKey = ""
        } catch (_: Exception) {}
        return Pair(removedUser, suppressed)
    }

    /** v0.81: 음성 삭제가 노릴 카메라 — 지금 안내 중인 카메라, 없으면 5분 안에 안내·통과한 카메라. */
    private fun alertedCameraKeyForDelete(nowMs: Long): String {
        if (nearestCameraKey.isNotBlank()) return nearestCameraKey
        return if (recentCameraKey.isNotBlank() && nowMs - recentCameraAtMs in 0..(5 * 60 * 1000L)) recentCameraKey else ""
    }

    /**
     * v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 신호 단속 카메라 삭제 — ① 내가 등록한 신호 카메라(같은 종류)를 지우고
     * ② 인근 공공 DB 카메라 중 **같은 종류**(신호위반 → 신호 단속, 신호·과속 → 신호+과속)만 억제 블랙리스트에 넣는다.
     * @return (지운 내 카메라 수, 억제한 공공 카메라 수)
     */
    private fun deleteSignalCameraAt(lat: Double, lng: Double, kind: String): Pair<Int, Int> {
        val now = System.currentTimeMillis()
        val signalSpeed = kind == com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_SPEED
        val storeKind = if (signalSpeed) "signal_speed_camera" else "signal_camera"
        val removedUser = try { roadAlertStore.removeNear(storeKind, lat, lng, CameraDeleteTargetPolicy.SEARCH_RADIUS_M) } catch (_: Exception) { 0 }
        var suppressed = 0
        try {
            // v0.81 (VOICE-SPEED-CAM-KEYWORD-01): 신호 카메라 삭제도 안내 중·방금 통과한 카메라 우선 + 전방 300m
            val alertedKey = alertedCameraKeyForDelete(now)
            val heading = lastHeadingDeg ?: lastValidHeadingDeg?.takeIf { it >= 0f }
            val candidates = cameraDb.getCamerasNear(lat, lng, CameraDeleteTargetPolicy.ALERTED_LOOKAHEAD_M)
            val near = CameraDeleteTargetPolicy.select(candidates, lat, lng, heading, alertedKey)
                .filter { cam ->
                    val camKind = com.rokid.hud.shared.guide.CameraKindPolicy.of(cam.typeMask, cam.sectionPos, cam.isMobile)
                    if (signalSpeed) camKind == com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_SPEED
                    else camKind == com.rokid.hud.shared.guide.CameraKindPolicy.SIGNAL_ONLY
                }
                .take(CameraDeleteTargetPolicy.MAX_TARGETS)
            for (cam in near) {
                if (suppressedCameraStore.isSuppressed(cam, now)) continue
                suppressedCameraStore.add(
                    cam.lat, cam.lng, key = cam.key,
                    note = if (signalSpeed) "voice signal_speed camera delete" else "voice signal camera delete",
                    nowMs = now
                )
                suppressed++
            }
        } catch (_: Exception) {}
        try { nearestCameraKey = "" } catch (_: Exception) {}
        return Pair(removedUser, suppressed)
    }

    /** v0.77 (VOICE-CAMERA-CRUD-01): 카메라 등록·삭제 이벤트를 비공개 피드백 큐(`feedback/`)에 적재한다. */
    private fun queueCameraCrudFeedback(kind: String, action: String, lat: Double, lng: Double, applied: Boolean, detail: String) {
        try {
            // v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 신호과속·신호위반 종류도 같은 `camera_crud` 기록으로 남긴다
            val name = when (kind) {
                "mobile" -> "이동식"
                "signal_speed" -> "신호·과속 동시단속"
                "signal_only" -> "신호위반"
                "section" -> "구간단속"
                else -> "과속"
            }
            val label = "$name 카메라 " + (if (action == "add") "등록" else "삭제")
            queuePhoneReportFeedback(
                reportType = "camera_crud",
                summary = "$label · $detail",
                applied = applied,
                note = "voice_camera_crud kind=$kind action=$action ok=$applied $detail",
                lat = lat, lng = lng, limitKmh = -1,
                source = "voice_camera_crud"
            )
        } catch (_: Exception) {}
    }

    private fun submitRoadReport(category: String, value: String, lat: Double, lng: Double, direction: String = "") {
        try {
            val road = currentRoadNameForReport()
            RoadReportSettings.submit(
                applicationContext, category, value, lat, lng,
                roadName = road, appVersion = BuildConfig.VERSION_NAME,
                direction = direction
            )
            RoadReportSettings.flushAsync(applicationContext, reportExecutor)
        } catch (e: Exception) {
            Log.w(TAG, "익명 도로 제보 큐 적재 실패: ${e.message}")
        }
    }

    /**
     * v3.6: 지금 위치를 이동식 단속 카메라로 제보한다(30일 로컬 저장, 개인정보 없음).
     * 진행 방위([headingDeg])와 제한속도([limitKmh])를 함께 저장해 경고 시 그대로 쓴다.
     * @param limitKmh 제보 시 고른 제한속도(기본 -1 = 지금 주행 중인 제한속도)
     */
    fun reportMobileCameraHere(limitKmh: Int = -1): Boolean {
        val pos = navigationManager?.displayState()
        var lat = pos?.lat ?: lastLat
        var lng = pos?.lng ?: lastLng
        if (lat == 0.0 && lng == 0.0) {
            uiCallback?.onMobileCameraReported("아직 위치를 잡지 못해 제보하지 못했습니다", false)
            return false
        }
        val heading = when {
            pos != null && pos.bearingDeg >= 0.0 -> pos.bearingDeg.toFloat()
            lastValidHeadingDeg >= 0f -> lastValidHeadingDeg
            else -> -1f
        }
        val chosenLimit = if (limitKmh > 0) limitKmh else currentLimitKmh
        return try {
            mobileCameraStore.add(lat, lng, headingDeg = heading, limitKmh = chosenLimit)
            val limitPart = if (chosenLimit > 0) " · 제한 ${chosenLimit}km/h" else ""
            val text = "현재 위치를 이동식 단속 카메라로 제보했습니다$limitPart · 30일간 이 기기에서 경고합니다"
            uiCallback?.onMobileCameraReported(text, true)
            // v6.7 (2): 제보 즉시 안경 HUD 에 이동식 카메라 그림을 띄운다(20초)
            mobileCameraNoticeUntilMs = System.currentTimeMillis() + 20_000L
            broadcastStateNow()
            sendNotification("이동식 카메라 제보", "현재 위치(${convertLatLngShort(lat, lng)})를 저장했습니다 (30일)", null)
            // v0.72 (V072-LIMITBTN-01): 비공개 피드백 저장소에도 같은 제보를 적재(펌업 전 분석·반영)
            queuePhoneReportFeedback(
                reportType = "mobile_camera",
                summary = "이동식 단속 카메라 제보 · 제한 ${if (chosenLimit > 0) "${chosenLimit}km/h" else "미상"}",
                applied = true,
                note = "phone_button mobile_camera heading=${heading}",
                lat = lat, lng = lng, limitKmh = chosenLimit
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "이동식 카메라 제보 실패: ${e.message}")
            uiCallback?.onMobileCameraReported("제보를 저장하지 못했습니다", false)
            false
        }
    }

    /**
     * v0.83: 피드백·제보 로그에 남길 현재 진행 방위(도, 0~360) — 모르면 -1.
     * 순서: 실주행 카메라 판정 방위 → 지도 표시용 유효 방위 → 맵 매칭 경로 접선 방위 → 모의주행 방위.
     */
    private fun currentHeadingForFeedback(): Float {
        val candidates = listOf(
            lastHeadingDeg ?: -1f,
            lastValidHeadingDeg,
            (navigationManager?.displayState()?.bearingDeg ?: -1.0).toFloat(),
            if (isDemoRunning()) demoHeadingDeg.takeIf { it.isFinite() && it >= 0f } ?: -1f else -1f
        )
        for (h in candidates) {
            if (h.isFinite() && h >= 0f) return ((h % 360f) + 360f) % 360f
        }
        return -1f
    }

    private fun reportMobileCameraAtCurrent(): Boolean = reportMobileCameraHere()

    private fun convertLatLngShort(lat: Double, lng: Double): String =
        String.format(java.util.Locale.US, "%.5f,%.5f", lat, lng)

    /**
     * v3.6: 화면·안경에 보낼 진행 방위 — Heading-Up 지도 회전의 기준.
     * 매칭된 경로 접선 방위([pos])가 있으면 그것을 쓰고, 없으면 직전 유효 방위를 유지한다.
     * 속도가 낮은데(정지·데드밴드) 후보가 직전 방위와 60° 넘게 다르면 노이즈로 보고 직전 방위를 유지한다.
     */
    private fun resolveDisplayBearing(pos: NavDisplay?, rawLocBearing: Float, speedMps: Float): Float {
        val posB = if (pos != null && pos.bearingDeg.isFinite() && pos.bearingDeg >= 0.0) pos.bearingDeg.toFloat() else -1f
        val gpsB = if (!isDemoRunning() && rawLocBearing.isFinite() && rawLocBearing >= 0f) rawLocBearing else -1f
        // v0.87 (REROUTE-OFFROUTE-HEADING-UP-01): 경로이탈·재경로 중에는 경로 접선 대신 **실제 이동 방위(GPS/IMU)** 를 우선한다.
        //   정지·저속에서는 큰 방위 점프를 히스테리시스로 막는다(OffRouteHeadingPolicy).
        val offRoute = pos?.offRoute == true
        val rerouting = try { navigationManager?.isRerouting == true } catch (_: Exception) { false }
        val resolved = com.rokid.hud.shared.guide.OffRouteHeadingPolicy.selectBearing(
            routeBearing = posB,
            movementBearing = gpsB,
            speedMps = speedMps,
            previousValid = lastValidHeadingDeg,
            offRoute = offRoute,
            rerouting = rerouting
        )
        if (resolved >= 0f) lastValidHeadingDeg = resolved
        return resolved
    }

    /** v3.6: 폰 지도가 Heading-Up 으로 회전할 기준 방위(도) — 직전 유효 방위 유지. */
    fun mapBearingDeg(): Float = if (lastValidHeadingDeg >= 0f) lastValidHeadingDeg else 0f

    /** 저장된 이동식 카메라 제보 수(폰 화면 안내용). */
    fun mobileCameraReportCount(): Int = try { mobileCameraStore.active().size } catch (_: Exception) { 0 }

    // ── v2.22: 경유지 ────────────────────────────────────────────────────

    /** 안내 중 경유지를 추가한다(최대 3곳). 경유지가 바뀌면 현재 위치에서 다시 계산한다. */
    fun addWaypoint(lat: Double, lng: Double, label: String = ""): Boolean {
        val nav = navigationManager ?: return false
        val current = nav.waypoints.toMutableList()
        if (current.size >= NavigationManager.MaxWaypoints) return false
        current.add(Waypoint(lat, lng))
        val ok = nav.setWaypoints(current)
        if (ok) {
            uiCallback?.onWaypointsChanged(nav.waypoints.size, label)
        }
        return ok
    }

    /** 경유지 전체를 새로 지정한다(폰 UI 목록 편집). */
    fun setWaypoints(points: List<Waypoint>) {
        val nav = navigationManager ?: return
        nav.setWaypoints(points.take(NavigationManager.MaxWaypoints))
        uiCallback?.onWaypointsChanged(nav.waypoints.size, "")
    }

    fun remainingWaypointSlots(): Int =
        NavigationManager.MaxWaypoints - (navigationManager?.waypoints?.size ?: 0)

    // ── 제한속도: v2.24 SpeedLimitResolver (보호구역→구간단속→전방카메라→OSM→TMAP) ──

    /**
     * 현재 위치의 도로 제한속도(km/h) — [SpeedLimitResolver] 가 우선순위대로 판정한다.
     * 1) 어린이보호구역 안 30  2) 구간단속 중 구간 제한  3) 전방 300m 경찰청 단속카메라 기준
     * 4) OSM Overpass(진행 방위 나란한 도로)  5) TMAP nearToRoad(반경 40m·상식 범위 검증)
     */
    private fun effectiveSpeedLimitKmh(lat: Double, lng: Double): Int =
        effectiveSpeedLimitChoice(lat, lng).limitKmh

    /** 제한속도와 그 근거(로그·진단용). */
    /** v6.3 지시 1: 경량 표준노드링크 인덱스(기기 파일) — 없으면 null 로 기존 OSM/TMAP 폴백 */
    @Volatile private var hybridIndex: FileHybridRoadIndex? = null
    @Volatile private var hybridIndexLoaded: Boolean = false

    private fun nodeLinkLimitAt(lat: Double, lng: Double): Int {
        return try {
            if (!hybridIndexLoaded) {
                hybridIndexLoaded = true
                // v0.99 (#5): filesDir 우선(사용자 덮어쓰기 보존) → 없으면 assets/hybrid_node_index.csv 폴백
                hybridIndex = FileHybridRoadIndex.load(filesDir) { assetTextOrNull(HybridMapPolicy.INDEX_FILE_NAME) }
                if (hybridIndex != null) Log.i(TAG, "하이브리드 경량 인덱스 로드: ${HybridMapPolicy.INDEX_FILE_NAME} source=${hybridIndex?.source} edges=${hybridIndex?.edgeCount()}")
            }
            val idx = hybridIndex ?: return -1
            // v0.91 (#7): 표준노드링크 하한 20 — 10km/h 값(등급 미상에서 통과해 limit=10 오표시) 차단
            // v0.99 (#5): 등급별 적응 반경(고속 150m·일반 60m) — 부평IC·서인천IC·계양IC·판교JCT 실매칭 확인
            idx.limitNearAdaptive(lat, lng).let { if (it in 20..140) it else -1 }
        } catch (_: Exception) {
            -1
        }
    }

    /**
     * v0.83 (DEMO-SPEED-REAL-RESOLVER-01): 모의주행 제한속도도 실주행과 같은 해석기(OSM/TMAP/공식 CSV/
     * 표준노드링크/도로등급 표준)로 읽는다. 모의주행 스레드에서 불리므로 캐시 값만 쓴다.
     */
    private fun demoResolvedSpeedLimit(
        lat: Double, lng: Double, roadName: String,
        headingDeg: Double = Double.NaN, lanesPerDirection: Int = -1
    ): Int {
        return try {
            // v0.84 (DEMO-SPEED-RESOLVER-2PASS-01): 실주행 lastHeadingDeg 대신 **데모 구간 방위각**을 쓰고
            //   lanesPerDirection 도 그대로 전달한다(실주행 상태 오염 방지).
            val heading = if (headingDeg.isFinite()) headingDeg.toFloat()
                else (lastHeadingDeg ?: lastValidHeadingDeg.takeIf { it >= 0f })
            val osm = speedLimitClient.getCachedSpeedLimit(lat, lng, heading?.toDouble())
            val tmap = cachedTmapSpeedLimit(lat, lng)
            val category = effectiveTmapCategory(lat, lng)
            val official = officialHighwayLimitFor(lat, lng, roadName)
            val nodeLimit = nodeLinkLimitAt(lat, lng)
            val highwayByRoad = V53HighwayGuidancePolicy.isHighwayName(roadName)
            speedLimitResolver.resolve(
                SpeedLimitInputs(
                    inSchoolZone = false,
                    sectionActive = false,
                    osmLimitKmh = osm,
                    tmapLimitKmh = tmap,
                    tmapRoadCategory = category,
                    nodeLinkLimitKmh = nodeLimit,
                    officialHighwayLimitKmh = official,
                    highwayRoadClass = highwayByRoad,
                    lanesPerDirection = lanesPerDirection
                )
            ).limitKmh
        } catch (_: Exception) {
            -1
        }
    }

    /**
     * v0.84 (DEMO-SPEED-RESOLVER-2PASS-01): 모의주행 **사전 조회 pass** — 경로를 받은 뒤 플레이어를 만들기 전에
     * 경로를 따라 몇 곳(최대 4곳, 간격 400m↑)의 제한속도를 지금 백스레드에서 미리 받아 캐시에 넣는다.
     * 짧은 시간 예산(3초)을 넘기면 중단한다(오프라인에서도 데모 시작을 늦추지 않는다).
     */
    private fun prefetchDemoSpeedLimits(route: RouteResult) {
        try {
            val pts = route.waypoints
            if (pts.size < 2) return
            val start = System.currentTimeMillis()
            val samples = ArrayList<Pair<Double, Double>>()
            var lastLat = pts[0].latitude; var lastLng = pts[0].longitude
            samples.add(lastLat to lastLng)
            for (p in pts) {
                if (samples.size >= 4) break
                if (haversineM(lastLat, lastLng, p.latitude, p.longitude) < 400.0) continue
                lastLat = p.latitude; lastLng = p.longitude
                samples.add(lastLat to lastLng)
            }
            for ((la, ln) in samples) {
                if (System.currentTimeMillis() - start > 3000L) break
                try { speedLimitClient.prefetchSync(la, ln, timeoutMs = 1800) } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    private fun effectiveSpeedLimitChoice(lat: Double, lng: Double): SpeedLimitChoice {
        val heading = lastHeadingDeg
        val osm = speedLimitClient.getCachedSpeedLimit(lat, lng, heading?.toDouble())
        val tmap = cachedTmapSpeedLimit(lat, lng)
        // v3.6: 사용자가 제보한 제한속도 오버라이드 — 위치(반경 150m)·도로명·카메라 ID 로 찾아 최우선 적용한다.
        val roadName = navigationManager?.currentRoadName?.ifBlank { tmapRoadName }.orEmpty()
        val override = try {
            speedLimitOverrideStore.find(lat, lng, roadName, nearestCameraKey)
        } catch (_: Exception) { null }
        // v5.8 (9): 승인·검증돼 펌업에 자동 반영된 공용 제한속도 DB — 내 기기 제보가 없을 때 우선 적용.
        val approved = if (override == null) {
            try { ApprovedSpeedLimitDb.find(applicationContext, lat, lng, roadName) } catch (_: Exception) { null }
        } else null
        val nodeLimit = nodeLinkLimitAt(lat, lng)
        // v0.70 (속도-03·04): 도로명이 고속도로면 등급이 없어도 공식 CSV 우선 · TMAP 등급은 캐시가 유효할 때만
        val roadClassNow = navigationManager?.displayState()?.roadClass ?: RoadClass.GENERAL
        val highwayByRoad = V53HighwayGuidancePolicy.isHighwayName(roadName) ||
            roadClassNow.key == RoadClass.HIGHWAY.key
        // v0.71 (DG-01): 도로등급은 300m·30초 독립 유효 창으로 유지(80m·15초마다 -1 로 떨어지던 깜빡임 수정)
        val effectiveCategory = effectiveTmapCategory(lat, lng)
        val choice = speedLimitResolver.resolve(
            SpeedLimitInputs(
                inSchoolZone = inSchoolZone,
                // v0.70 (SC-08): 길이 미상 구간도 트래커 활성으로 판정한다
                sectionActive = sectionTracker.isActive,
                sectionLimitKmh = sectionLimitKmh,
                cameraAheadLimitKmh = cameraAheadLimitKmh,
                osmLimitKmh = osm,
                tmapLimitKmh = tmap,
                tmapRoadCategory = effectiveCategory,
                userOverrideKmh = override?.limitKmh ?: approved?.limitKmh ?: -1,
                // v6.3 지시 1: 기기에 경량 표준노드링크 인덱스가 있으면 공식 max_spd 로 보강(없으면 -1 → 기존 폴백)
                nodeLinkLimitKmh = nodeLimit,
                // v6.8: 한국도로공사 「고속도로 구간별 제한속도」 공식 CSV(15085958) — 고속 본선 1순위
                officialHighwayLimitKmh = officialHighwayLimitFor(lat, lng, roadName),
                highwayRoadClass = highwayByRoad,
                // v0.83 (LANES-PER-DIR-PASS-01): OSM lanes·turn:lanes 차로수 — 국도·지방도 편도 2차로 이상 기본 80 활성화
                lanesPerDirection = try { speedLimitClient.getCachedLanesPerDirection(lat, lng, heading?.toDouble()) } catch (_: Exception) { -1 }
            )
        )
        if (choice.limitKmh > 0 && choice.limitKmh != lastLoggedLimitKmh) {
            lastLoggedLimitKmh = choice.limitKmh
            lastLoggedLimitSource = choice.source
            Log.i(TAG, "제한속도 ${choice.limitKmh}km/h (${choice.source}) — OSM=$osm TMAP=$tmap 등급=$tmapRoadCategory 전방카메라=$cameraAheadLimitKmh 제보=${override?.limitKmh ?: -1}")
        }
        return choice
    }

    /** v3.6: 지금 주행 중인 도로명 — 제보 다이얼로그·표시용. */
    fun currentRoadNameForReport(): String =
        navigationManager?.currentRoadName?.ifBlank { tmapRoadName }?.ifBlank { "" }.orEmpty()

    /** v3.6: 폰 주행 화면 제한속도 상태 한 줄. */
    fun speedLimitStatusLabel(): String {
        val road = currentRoadNameForReport()
        val base = if (currentLimitKmh > 0) "제한속도 ${currentLimitKmh} km/h" else "제한속도 확인 중"
        return if (road.isBlank()) base else "$base · $road"
    }

    /**
     * v3.6: 지금 위치의 제한속도를 사용자가 직접 제보한다 — 즉시 현재 주행 제한속도(`currentLimitKmh`)와
     * 안경 원형 제한속도 배지·과속 판정에 반영되고, 이 위치(반경 150m)·도로명·카메라 ID 로 영구 저장된다.
     */
    fun reportSpeedLimitHere(limitKmh: Int): Boolean {
        if (!SpeedLimitOverrideStore.isValidKmh(limitKmh)) {
            uiCallback?.onSpeedLimitReported("제한속도를 확인해 주세요 (10~160 km/h)", false)
            return false
        }
        // v0.83 (SPEED-DIAG-SESSION-MARKER-01): 차량 주행 중 비현실적인 10km/h 제한속도 오버라이드 등록 방지(장제로 kmh=10 잔존 참고)
        if (limitKmh <= SpeedLimitOverrideStore.MIN_KMH && lastSpeed * 3.6f >= 15f) {
            uiCallback?.onSpeedLimitReported("주행 중에는 10km/h 제한속도를 등록할 수 없습니다", false)
            return false
        }
        val pos = navigationManager?.displayState()
        var lat = pos?.lat ?: 0.0
        var lng = pos?.lng ?: 0.0
        if ((lat == 0.0 && lng == 0.0) && (lastLat != 0.0 || lastLng != 0.0)) {
            lat = lastLat
            lng = lastLng
        }
        if (lat == 0.0 && lng == 0.0) {
            uiCallback?.onSpeedLimitReported("아직 위치를 잡지 못해 제보하지 못했습니다", false)
            return false
        }
        val road = currentRoadNameForReport()
        val camKey = nearestCameraKey
        val saved = try {
            speedLimitOverrideStore.add(lat, lng, limitKmh, roadName = road, cameraKey = camKey)
        } catch (_: Exception) { null }
        if (saved == null) {
            uiCallback?.onSpeedLimitReported("제보를 저장하지 못했습니다", false)
            return false
        }
        // 즉시 현재 주행 제한속도에 반영한다 — 안경 HUD 배지·과속 판정도 바로 따라간다.
        currentLimitKmh = limitKmh
        lastLoggedLimitKmh = limitKmh
        // v5.8 (9): 도로/구간·방향·정정 제한속도를 익명 릴레이로 GitHub 에 자동 적재한다(개인정보 없음).
        val headingDeg = lastHeadingDeg ?: lastValidHeadingDeg
        val direction = if (headingDeg.isFinite() && headingDeg >= 0f) RoadReportPrivacyFilter.compassDirection(headingDeg) else ""
        Log.i(TAG, "제한속도 제보: ${limitKmh}km/h road=$road cam=$camKey dir=$direction") // v6.0 S4-04: 좌표 로그 제거
        val roadPart = if (road.isBlank()) "" else " · $road"
        submitRoadReport("speed_limit", limitKmh.toString(), lat, lng, direction)
        // v0.72 (V072-LIMITBTN-01): 비공개 피드백 저장소에도 같은 제보를 적재(펌업 전 분석·반영)
        queuePhoneReportFeedback(
            reportType = "speed_limit",
            summary = "제한속도 ${limitKmh}km/h 제보" + (if (road.isNotBlank()) " · $road" else ""),
            applied = true,
            note = "phone_button speed_limit heading=$headingDeg direction=$direction",
            lat = lat, lng = lng, limitKmh = limitKmh
        )
        // v5.8 (9): 릴레이 미배포·공유 OFF 여도 정직하게 상태를 표출한다.
        val relayState = RoadReportSettings.statusSummary(applicationContext)
        uiCallback?.onSpeedLimitReported("제한속도 ${limitKmh} km/h 로 제보됨$roadPart · 이 위치 150m 안에서 우선 적용 · $relayState", true)
        broadcastStateNow()
        return true
    }

    /**
     * v0.71 (DG-01): **도로등급 유효성** — 속도값(80m·45°회전)과 분리해 300m·30초까지 유지한다.
     * TMAP 만 있는 도로에서 50km/h 주행 시 15초마다 등급이 -1 로 떨어져 `50 ↔ 미상` 이 깜빡이던 문제 수정.
     * 동시에 등급이 유지되므로 무효 창에서 OSM 30/40 이 등급 검증 없이 통과하던 과매칭도 막는다.
     */
    private fun effectiveTmapCategory(lat: Double, lng: Double): Int {
        if (tmapLimitAtMs <= 0L) return -1
        val age = System.currentTimeMillis() - tmapLimitAtMs
        val dist = haversineM(lat, lng, tmapLimitLat, tmapLimitLng)
        return if (TmapRoadLimitGate.categoryValid(age, dist, tmapRoadCategory)) tmapRoadCategory else -1
    }

    /** v0.70 (속도-04): TMAP 캐시(제한속도)가 지금 위치·방위에서 유효한가. */
    private fun tmapCacheValid(lat: Double, lng: Double): Boolean {
        val now = System.currentTimeMillis()
        if (tmapLimitAtMs <= 0 || now - tmapLimitAtMs > ROAD_LIMIT_TTL_MS) return false
        if (haversineM(lat, lng, tmapLimitLat, tmapLimitLng) > ROAD_LIMIT_VALID_M) return false
        val heading = lastHeadingDeg
        if (heading != null && tmapLimitHeading != null &&
            angleDelta(heading, tmapLimitHeading!!) >= ROAD_LIMIT_TURN_DEG) return false
        return true
    }

    /**
     * TMAP Road API 제한속도 캐시 — v2.24: 유효 반경 80m · 회전(45°) 시 무효화.
     * 없거나 무효면 백그라운드로 다시 조회하고 -1 을 돌려준다.
     */
    private fun cachedTmapSpeedLimit(lat: Double, lng: Double): Int {
        val now = System.currentTimeMillis()
        val dist = haversineM(lat, lng, tmapLimitLat, tmapLimitLng)
        val heading = lastHeadingDeg
        val turned = heading != null && tmapLimitHeading != null &&
            angleDelta(heading, tmapLimitHeading!!) >= ROAD_LIMIT_TURN_DEG
        // v0.71 (DG-01): 속도값 유효성(80m·45°회전)은 그대로, 무효면 15초를 기다리지 않고 바로 재조회한다
        val valid = TmapRoadLimitGate.speedValid(now - tmapLimitAtMs, dist, turned)
        val moved = tmapLimitAtMs == 0L || dist > TmapRoadLimitGate.MOVE_M || turned
        if (TmapRoadLimitGate.shouldQuery(tmapLimitQuerying, now - lastTmapLimitQueryMs, valid, moved)) {
            val keys = try { RouteApiSettings.load(applicationContext) } catch (_: Exception) { null }
            if (keys != null && keys.hasTmap) {
                tmapLimitQuerying = true
                lastTmapLimitQueryMs = now
                val key = keys.tmapKey
                val queryHeading = heading
                tmapSpeedExecutor.execute {
                    val info = try { TmapClient.getNearbyRoadSpeed(lat, lng, key) } catch (_: Exception) { null }
                    tmapLimitKmh = info?.speedKmh ?: -1
                    tmapRoadCategory = info?.roadCategory?.takeIf { it in 0..12 } ?: -1
                    tmapLimitHeading = queryHeading
                    tmapRoadHash = KoreaSpeedCameraDb.roadNameHash(info?.roadName)
                    tmapRoadName = info?.roadName.orEmpty()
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

    private fun restAreasOrEmpty(): List<com.rokid.hud.shared.guide.RestArea> {
        restAreas?.let { return it }
        val loaded = try {
            applicationContext.assets.open(com.rokid.hud.shared.guide.RestAreaPolicy.ASSET_FILE)
                .bufferedReader(Charsets.UTF_8).use { r ->
                    com.rokid.hud.shared.guide.RestAreaPolicy.parseCsv(r.readText())
                }
        } catch (e: Exception) {
            Log.w(TAG, "휴게소 CSV 로드 실패: ${e.message}")
            emptyList()
        }
        restAreas = loaded
        return loaded
    }

    /**
     * v0.70 (휴게소-01): 고속도로 본선 주행 중 다가오는 휴게소를 속도별 탄력 거리로 안내한다.
     *  사전 안내(80km/h 1km · 100km/h 1.5km · 120km/h 2km) + 직전 안내(300~500m) 각 1회.
     */
    private fun updateRestAreaState(lat: Double, lng: Double, headingDeg: Float?, speedKmh: Float, roadName: String) {
        if (!isDrivingGuidance() || roadName.isBlank() ||
            !V53HighwayGuidancePolicy.isHighwayName(roadName)) {
            restAreaName = ""; restAreaDistM = -1; restAreaText = ""
            return
        }
        val areas = restAreasOrEmpty()
        if (areas.isEmpty()) { restAreaName = ""; restAreaDistM = -1; restAreaText = ""; return }
        val ahead = com.rokid.hud.shared.guide.RestAreaPolicy.nearestAhead(
            areas, lat, lng, headingDeg, roadName,
            // v0.82 (#19 REST-AREA-DIRECTION-GUARD-01): 상·하행 방향 구분 — 반대편 휴게소 오안내 차단
            directionLabel = com.rokid.hud.shared.guide.RestAreaPolicy.travelDirectionLabel(lat, lng, headingDeg, roadName, areas)
        )
        if (ahead == null) {
            restAreaName = ""; restAreaDistM = -1; restAreaText = ""
            return
        }
        val speed = speedKmh.toDouble()
        val nearM = com.rokid.hud.shared.guide.RestAreaPolicy.nearRangeM(speed)
        val advanceM = com.rokid.hud.shared.guide.RestAreaPolicy.advanceRangeM(speed)
        val stage = when {
            ahead.forwardM <= nearM -> 2
            ahead.forwardM <= advanceM -> 1
            else -> 0
        }
        if (stage == 0) {
            restAreaName = ""; restAreaDistM = -1; restAreaText = ""
            return
        }
        restAreaName = ahead.area.name
        restAreaDistM = ahead.forwardM.roundToInt()
        restAreaText = com.rokid.hud.shared.guide.RestAreaPolicy.displayText(ahead.area.name, ahead.forwardM)
        val prev = restAreaAnnounced[ahead.area.key] ?: 0
        if (stage > prev) {
            restAreaAnnounced[ahead.area.key] = stage
            val text = if (stage >= 2) {
                com.rokid.hud.shared.guide.RestAreaPolicy.nearText(ahead.area.name, ahead.forwardM)
            } else {
                com.rokid.hud.shared.guide.RestAreaPolicy.advanceText(ahead.area.name, ahead.forwardM)
            }
            announceGuidance(text)
        }
    }

    /** 현재 안내가 차량 모드인지(도보·대중교통 구간이면 false). */
    private fun isDrivingGuidance(): Boolean {
        val mode = navigationManager?.activeModeKey ?: ""
        return mode.isBlank() || mode == TravelMode.DRIVING.key
    }

    private fun clearCameraState() {
        nearestCameraKey = ""
        cameraDistM = -1
        cameraLimitKmh = -1
        cameraAheadLimitKmh = -1
        cameraAheadActive = false
        cameraAheadDistM = -1.0
        speedAlertSilentLogged = false
        // v0.70 (속도-04): 종료·모드 변경 시 TMAP 도로등급 캐시 잔류 제거
        tmapRoadCategory = -1
        tmapRoadName = ""
        tmapLimitAtMs = 0L
        cameraIsMobileFlag = false
        cameraKindAhead = ""
        lastCameraChimeMs = 0L
        cameraChimeCount.clear()
        recentCameraKey = ""
        recentCameraAtMs = 0L
        prevFixLat = 0.0
        prevFixLng = 0.0
        lastHeadingDeg = null
        cameraLastDist.clear()
        cameraLastForward.clear()
        cameraLastAhead.clear()
        // v4.6: 600m 예고 기록·띵동~ 게이트도 함께 초기화
        cameraAdvanceTracker.reset()
        cameraZoneSpeeding = false
        speedAlertGate.reset()
        clearActiveSection()
    }

    /** v6.0 H1-04: 구간 길이를 표준데이터에서 알 수 있었는지(모르면 남은 거리 표시 생략) */
    private var sectionLengthKnown = true
    /** v6.0 H1-04: 길이를 모르는 구간의 방어용 최대 추적 길이(m) — 종점 카메라 통과 때 종료된다 */
    private val UNKNOWN_SECTION_FALLBACK_M = 30_000

    private fun clearActiveSection() {
        sectionTracker.clear()
        sectionRemainingM = -1
        sectionLimitKmh = -1
        sectionAvgKmh = -1f
        sectionLengthKnown = true
        sectionAnnouncer.reset()
        activeSectionHash = 0
        activeSectionDrc = -1
        activeSectionStartLat = 0.0
        activeSectionStartLng = 0.0
    }

    /** v0.70 (SC-01): 종점 카메라가 지금 활성 구간과 같은 도로·방향인가(반대방향 종점은 해제하지 않는다). */
    private fun sectionEndMatches(cam: SpeedCamera): Boolean {
        if (activeSectionHash != 0 && cam.roadNameHash != 0 && cam.roadNameHash != activeSectionHash) return false
        val drc = cam.directionCode
        val active = activeSectionDrc
        if (drc == 0 || drc == 3 || active <= 0 || active == 3) return true
        return drc == active
    }

    /**
     * v6.0 H1-04: 표준데이터의 구간 길이(sectionLenM)가 0인 시점(89/462·sp 155/918) 보완.
     * v6.1 N-04: `SectionLengthEstimator` 로 진행 방향(directionCode) 일치 종점을 우선 선택한다
     *            (없으면 추정 0 = unknown 유지 — 반대방향 종점 56.5% 오추정 제거).
     */
    private fun estimateSectionLengthM(cam: SpeedCamera, lat: Double, lng: Double): Int {
        if (cam.sectionLenM > 0) return cam.sectionLenM
        val near = try { cameraDb.getCamerasNear(lat, lng, 30_000.0) } catch (_: Exception) { emptyList() }
        val ends = near.filter { it.isSectionEnd && it.isSection && (it.lat != cam.lat || it.lng != cam.lng) }
        return SectionLengthEstimator.estimateLengthM(cam, ends)
    }

    /** 구간단속 시점을 통과했을 때 구간 추적을 시작한다(종점까지 제한속도·남은 거리·평균 속도). */
    private fun startActiveSection(cam: SpeedCamera, lat: Double, lng: Double, now: Long) {
        // v0.70 (SC-03): 다차로 중복 시점 레코드(같은 도로·방향·80m 안)는 재시작하지 않는다(진입 음성·차임 중복 방지)
        if (sectionTracker.isActive && activeSectionHash == cam.roadNameHash &&
            (activeSectionDrc == cam.directionCode || cam.directionCode == 0 || cam.directionCode == 3) &&
            haversineM(activeSectionStartLat, activeSectionStartLng, cam.lat, cam.lng) < 80.0) {
            return
        }
        activeSectionHash = cam.roadNameHash
        activeSectionDrc = cam.directionCode
        activeSectionStartLat = cam.lat
        activeSectionStartLng = cam.lng
        val estimated = if (cam.sectionLenM > 0) cam.sectionLenM else estimateSectionLengthM(cam, lat, lng)
        sectionLengthKnown = estimated > 0
        val trackerLen = if (estimated > 0) estimated else UNKNOWN_SECTION_FALLBACK_M
        val limit = if (cam.maxspeedKmh > 0) cam.maxspeedKmh else {
            val t = cachedTmapSpeedLimit(lat, lng)
            if (t > 0) t else speedLimitClient.getCachedSpeedLimit(lat, lng)
        }
        sectionLimitKmh = limit
        sectionStartProgressM = navigationManager?.routeProgressM() ?: -1.0
        sectionTracker.start(lat, lng, trackerLen, limit, now)
        sectionRemainingM = if (sectionLengthKnown) trackerLen else -1
        sectionAvgKmh = -1f
        // v3.9: 진입 안내 — "지금부터 80킬로 속도 구간단속 1.2킬로미터 구간입니다." + 부드러운 띠링띠링
        sectionAnnouncer.reset()
        announceGuidance(SectionSpeedGuide.entrySpeech(limit, if (sectionLengthKnown) trackerLen else 0))
        playOverspeedWarningChime()
    }

    /** 구간단속 구간 안이면 시점에서 이동한 거리로 종점까지 남은 거리·평균 속도를 갱신한다. */
    private fun updateActiveSection(lat: Double, lng: Double, now: Long) {
        if (!sectionTracker.isActive) return
        // v6.2 S-11: 경로 진행거리 차이를 함께 넘겨 곡선 구간 평균속도 과소 계산(-10%)을 고친다.
        val nowProgress = navigationManager?.routeProgressM() ?: -1.0
        val pathDelta = if (sectionStartProgressM >= 0.0 && nowProgress >= sectionStartProgressM) {
            nowProgress - sectionStartProgressM
        } else Double.NaN
        val progress = sectionTracker.update(lat, lng, now, pathDelta)
        if (progress == null) {
            clearActiveSection()
            return
        }
        sectionRemainingM = if (sectionLengthKnown) progress.remainingM else -1
        sectionAvgKmh = progress.avgKmh
        if (sectionTracker.sectionLimitKmh > 0) sectionLimitKmh = sectionTracker.sectionLimitKmh
        // v3.9: 1km·500m·200m·100m 지점에서 한 번씩만 남은 거리 음성 안내 (길이 모르면 생략)
        if (sectionLengthKnown) {
            sectionAnnouncer.onRemaining(progress.remainingM)?.let {
                announceGuidance(it)
            }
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
        // v2.27: 차량 안내 중에는 맵 매칭 방위(경로 접선)를 쓴다 — 정차·저속에서도 흔들리지 않고,
        //        지도·화살표·카메라 전방 판정이 같은 방위를 공유한다.
        val navBearing = navigationManager?.displayState()?.bearingDeg ?: -1.0
        if (navBearing >= 0.0) heading = navBearing.toFloat()
        // v0.83: 방위가 비어 있으면 직전 유효 방위로 채운다 — heading=null 이면 전방 판정이 막힌다.
        if (heading == null || !heading.isFinite() || heading < 0f) {
            if (lastValidHeadingDeg >= 0f) heading = lastValidHeadingDeg
        }
        lastHeadingDeg = heading
        prevFixLat = lat
        prevFixLng = lng
        val speedMps = if (loc.hasSpeed()) loc.speed else 0f
        // v6.7 (8): TMAP 도로명 해시는 **지금 위치에서 유효한 캐시**일 때만 쓴다 — 캐시가 만료·회전으로 버려진 뒤
        //   옛 도로 해시가 남아 새 도로의 카메라를 교차도로로 오인해 버리던 오표시 수정
        val activeRoadHash: Int = if (tmapLimitAtMs > 0 && now - tmapLimitAtMs <= ROAD_LIMIT_TTL_MS &&
            haversineM(lat, lng, tmapLimitLat, tmapLimitLng) <= ROAD_LIMIT_VALID_M) tmapRoadHash else 0

        val cameras = if (cameraDb.count > 0) {
            // v0.77 (VOICE-CAMERA-CRUD-01): 사용자가 삭제한(억제 블랙리스트) 공공 DB 카메라는 경고·안내 대상에서 뺀다
            cameraDb.getCamerasNear(lat, lng, CAMERA_LOOKAHEAD_M + 100.0).filter { cam ->
                try { !suppressedCameraStore.isSuppressed(cam) } catch (_: Exception) { true }
            }
        } else {
            // 내장 DB 가 비어 있을 때만 OSM 비상 조회를 쓴다.
            speedLimitClient.getNearbySpeedCameras(lat, lng)
        }
        // v2.22 → v3.6: 사용자가 제보한 이동식 카메라를 같은 목록에 합쳐 경고한다 — 제보한 제한속도도 함께 쓴다.
        val reportedCameras = try {
            mobileCameraStore.nearby(lat, lng, CAMERA_LOOKAHEAD_M + 100.0).map {
                SpeedCamera(lat = it.lat, lng = it.lng, maxspeedKmh = if (it.limitKmh > 0) it.limitKmh else 0, isMobile = true)
            }
        } catch (e: Exception) {
            emptyList()
        }
        val allCameras = buildList {
            addAll(cameras)
            addAll(reportedCameras)
            // v0.77 (VOICE-CAMERA-CRUD-01): 음성으로 등록한 과속(고정) 카메라를 실제 카메라 목록에 넣어 HUD 배지·경고음까지 동작시킨다
            // v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 신호위반·신호과속 단속 카메라도 같은 목록에 제 종류 비트로 넣는다
            try {
                for (a in roadAlertStore.active(now)) {
                    val mask = when (a.kind) {
                        "fixed_camera" -> SpeedCamera.TYPE_SPEED
                        "signal_camera" -> SpeedCamera.TYPE_SIGNAL
                        "signal_speed_camera" -> SpeedCamera.TYPE_SPEED or SpeedCamera.TYPE_SIGNAL
                        else -> continue
                    }
                    if (haversineM(lat, lng, a.lat, a.lng) > CAMERA_LOOKAHEAD_M + 100.0) continue
                    add(SpeedCamera(lat = a.lat, lng = a.lng, maxspeedKmh = 0, typeMask = mask))
                }
            } catch (_: Exception) {}
        }
        updateActiveSection(lat, lng, now)
        cameraPassedAt.entries.removeIf { now - it.value > 5 * 60 * 1000L }
        // v0.81 (CAM-PASS-STOP-ALL-ALERT-01): 통과 카메라 기억은 **시간(5분) 경과로만** 만료한다 —
        //   카메라 목록에서 잠시 빠졌다가 GPS 가 튀어 다시 들어와도 같은 카메라를 재안내하지 않는다.
        com.rokid.hud.shared.guide.CameraPassClearPolicy.prunePassed(cameraPassedAt, now)
        // 목록이 바뀌면(오래된 카메라 셀 만료 등) 지나간 표시·직전 거리도 정리
        val validKeys = allCameras.map { it.key }.toHashSet()
        cameraLastDist.keys.removeAll { it !in validKeys }
        cameraLastForward.keys.removeAll { it !in validKeys }
        // v0.81: 통과 기억(cameraPassedAt)은 validKeys 로 지우지 않는다(재포착 차단).
        val passedKeysNow = cameraPassedAt.keys.filter {
            com.rokid.hud.shared.guide.CameraPassClearPolicy.isPassed(cameraPassedAt, it, now)
        }.toSet()
        if (allCameras.isNotEmpty()) {
            val keys = allCameras.map { it.key }.toHashSet()
            // 2km 밖으로 멀어진 카메라의 1회 안내 기록은 지워 재접근 시 다시 안내한다 — 단, 통과(5분) 기억은 유지
            cameraSpoken.removeAll { it !in keys && it !in passedKeysNow }
        }
        // v4.6: 반경 밖으로 멀어진 카메라의 600m 예고 기록을 지운다 → 다시 접근하면 또 안내(통과 기억은 유지).
        cameraAdvanceTracker.retain(validKeys + passedKeysNow)

        var best: SpeedCamera? = null
        var bestDist = Double.MAX_VALUE
        for (cam in allCameras) {
            val key = cam.key
            val d = haversineM(lat, lng, cam.lat, cam.lng)
            if (d > CAMERA_LOOKAHEAD_M) {
                cameraLastDist.remove(key)
                cameraLastForward.remove(key)
                cameraLastAhead.remove(key)
                continue
            }
            if (cameraPassedAt.containsKey(key)) continue
            if (com.rokid.hud.shared.guide.CameraPassClearPolicy.isPassed(cameraPassedAt, key, now)) continue
            val prevAhead = cameraLastAhead[key] == true
            val prevD = cameraLastDist[key]
            // v6.0 H1-08: 진행 방위 기준 전방 부호 거리 — 4초 간격(약 66m)에서도 전방(+)→후방(−) 전환으로 통과 감지
            val fwdNow: Double = if (heading != null) {
                val cb = bearingDeg(lat, lng, cam.lat, cam.lng).toFloat()
                val an = angleDelta(cb, heading)
                d * kotlin.math.cos(Math.toRadians(an.toDouble()))
            } else Double.NaN
            val prevFwd = cameraLastForward[key]
            // v0.70 (SC-01): 직전에 전방(ahead)으로 판정됐던 카메라만 '통과'로 본다 — 반대차선·옆 도로 카메라가
            //   통과로 찍혀 방금 연 구간을 즉시 해제하거나 반대방향 시점으로 거짓 구간을 열던 버그 수정.
            val mobileSelfReport = cam.isMobile && prevD != null && prevD < 5.0
            // v0.79 (CAMERA-PASS-CLEAR-01): 통과 판정 히스테리시스 제거 — 부호 반전(<=0)·거리 반전(+1.5m) 즉시 통과
            val passedByDistance = prevAhead && !mobileSelfReport && com.rokid.hud.shared.guide.CameraPassClearPolicy.passedByDistance(prevD, d)
            val passedBySign = prevAhead && !mobileSelfReport && com.rokid.hud.shared.guide.CameraPassClearPolicy.passedBySign(prevFwd, fwdNow)
            if (passedByDistance || passedBySign) {
                // v0.79 (CAMERAPASS-CLEAR-01) → v0.81 (CAM-PASS-STOP-ALL-ALERT-01): 통과한 카메라는 5분 기억해 재안내 금지(신호 카메라 포함)
                com.rokid.hud.shared.guide.CameraPassClearPolicy.recordPass(cameraPassedAt, key, now)
                recentCameraKey = key
                recentCameraAtMs = now
                cameraLastDist.remove(key)
                cameraLastForward.remove(key)
                cameraLastAhead.remove(key)
                // v0.79 (CAMERA-PASS-CLEAR-01): 통과 즉시 경고표지·카메라 아이콘·거리/과속 문구·경고음·TTS 를 지운다
                clearCameraAlertNow()
                // 구간단속 시점을 지나면 종점까지 구간 추적을 시작하고, 짝 맞는 종점을 지나면 해제한다(SC-01).
                if (cam.isSectionStart) startActiveSection(cam, lat, lng, now)
                else if (cam.isSectionEnd && sectionTracker.isActive && sectionEndMatches(cam)) clearActiveSection()
                continue
            }
            cameraLastDist[key] = d
            if (fwdNow.isFinite()) cameraLastForward[key] = fwdNow else cameraLastForward.remove(key)
            // v0.83 (CAMERA-FORWARD-DIR-ONLY-01): 진행방면 카메라만 경고·배지·차임 대상으로 인정한다.
            //   반대 차로·측방(옆 도로)·후방·방향 미상(왼쪽 반대차로)은 제외 — 공통 정책 [CameraForwardDirPolicy].
            val ahead = if (heading != null) {
                val verdict = CameraForwardDirPolicy.evaluate(cam, lat, lng, heading, allCameras)
                val angle = verdict.angleDeg.toFloat()
                val lateral = kotlin.math.abs(verdict.lateralM)
                val hashMismatch = cam.roadNameHash != 0 && activeRoadHash != 0 && cam.roadNameHash != activeRoadHash
                val veryAligned = angle <= 12f && lateral <= 8.0
                // v0.70 (RD-04): 도로명 해시가 달라도 150m 안에서 진행선과 거의 나란하면(노선명 차이 등) 허용
                verdict.forward && (!hashMismatch || d <= 70.0 || (d <= 150.0 && veryAligned))
            } else {
                // 방위를 모르면 진행방면 판정을 할 수 없다 — 경고하지 않는다(v0.83)
                false
            }
            cameraLastAhead[key] = ahead
            if (!ahead) continue
            if (d < bestDist) {
                bestDist = d
                best = cam
            }
        }

        if (best == null) {
            // v0.79 (CAMERA-PASS-CLEAR-01): 전방 카메라가 없으면 표지·과속 상태·경고음을 즉시 모두 비운다
            clearCameraAlertNow()
            return
        }
        // v0.77 (SPEED-ALERT-CAM-ONLY-01): 전방에 유효 카메라가 있다(억제·삭제분은 이미 목록에서 빠졌다)
        cameraAheadActive = true
        cameraAheadDistM = bestDist
        // v2.24: 전방 300m 안 제한속도 있는 카메라를 도로 제한속도 판정에도 넣는다(실제 단속 기준).
        // v5.7: 본 판정에서 도로명 비교까지 통과한 best 카메라가 300m 안이고 제한속도를 알면 그 값을 우선 사용한다.
        val cameraAhead = speedLimitResolver.cameraAheadLimit(
            allCameras, lat, lng, heading, CAMERA_LIMIT_RANGE_M
        )
        // v6.2 S-14: 신호전용(과속 비트 없는) 카메라의 maxspeed 는 제한속도 후보로 쓰지 않는다.
        cameraAheadLimitKmh = if (bestDist <= CAMERA_LIMIT_RANGE_M && best.maxspeedKmh > 0 && best.hasSpeedEnforcement) best.maxspeedKmh else cameraAhead
        // v0.70 (속도-04): TMAP 등급은 캐시가 유효할 때만 쓴다
        // v0.71 (DG-01): 카메라 정합성 판정도 300m·30초 유지 등급으로 — 무효 창에서 30·40 카메라가 기각되지 않게
        val effCategory = effectiveTmapCategory(lat, lng)
        // v0.82 (#8 CAM-PLAUSIBLE-GUARD-FIX-01): 전방 카메라 제한값도 cameraPlausible 경유 + 보호구역 20~30 예외(150m 안).
        //   고속국도 110 본선에 램프 70 카메라가 혼입돼 limit 이 70 으로 덮이던 우회 수정(cameraPlausible(70,0)=false).
        if (cameraAheadLimitKmh > 0 && !com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.cameraLimitAcceptable(
                cameraAheadLimitKmh, RoadCategory.cameraPlausible(cameraAheadLimitKmh, effCategory),
                best.protectedZone, bestDist
            )
        ) cameraAheadLimitKmh = -1
        // v0.70 (RD-02): 보호구역(protectedZone) 카메라의 30 은 보호구역 근처(150m 안)에서만 도로 제한으로 채택한다
        if (cameraAheadLimitKmh in 20..30 && best.protectedZone != 0 && bestDist > 150.0) cameraAheadLimitKmh = -1
        // v0.82 (#8): camSpeedPlausible 도 같은 cameraPlausible + 보호구역 20~30 예외를 통과해야 한다(예전 isPlausible 은 고속 70 램프를 통과시켰다).
        val camSpeedPlausible = best.maxspeedKmh > 0 && best.hasSpeedEnforcement &&
            com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.cameraLimitAcceptable(
                best.maxspeedKmh, RoadCategory.cameraPlausible(best.maxspeedKmh, effCategory),
                best.protectedZone, bestDist
            )
        // v0.81 (LIMIT-VS-CAM-LIMIT-CHIME-FIX-01): 도로 제한(보호구역 30 포함)과 카메라 제한을 정합한다 —
        //   `limit=30` 구간에 `cameraLimit=50` 이 혼입되던 문제(feedback_1798261786190, "또 50") 수정.
        //   · 둘 다 알면 더 낮은(엄격한) 값 · 도로 제한 1~29 저속값은 카메라 제한으로 보정(guardLowSpeedLimit)
        //   · 신호 전용 카메라(typeMask 신호만)의 DB 제한값은 도로 제한으로 쓰지 않는다.
        val roadLimitNow = effectiveSpeedLimitKmh(lat, lng)
        val camLimitRaw = when {
            camSpeedPlausible -> best.maxspeedKmh
            cameraAhead > 0 -> cameraAhead
            sectionTracker.isActive && sectionLimitKmh > 0 -> sectionLimitKmh
            else -> roadLimitNow
        }
        // v0.82 (#8): 보호구역 카메라(20~30)는 protectedZone=true 로 넘겨 저속 바닥(30) 예외 적용 — 20km/h 보호구역은 20 그대로.
        val limit = com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.reconcileCameraLimit(
            roadLimitKmh = roadLimitNow,
            cameraLimitKmh = camLimitRaw,
            cameraAhead = true,
            cameraDistM = bestDist,
            protectedZone = best.protectedZone != 0 && bestDist <= 150.0
        )
        // v0.80 (SIGNAL-SPEED-CAM-ICON-01): 전방 카메라 종류 — 안경이 종류별 그림 아이콘(과속/신호위반 카메라)을 그린다
        cameraKindAhead = com.rokid.hud.shared.guide.CameraKindPolicy.of(best.typeMask, best.sectionPos, best.isMobile)
        // v0.81: 다른 카메라로 바뀌면 그 카메라의 누적 차임 횟수를 새로 센다
        if (nearestCameraKey != best.key) cameraChimeCount.clear()
        nearestCameraKey = best.key
        recentCameraKey = best.key
        recentCameraAtMs = now
        cameraIsMobileFlag = best.isMobile
        // v6.7 (1): 화면 남은 거리 표시는 주행 속도에 맞는 탄력 범위 안일 때만 보낸다(저속 400 · 중속 600 · 고속 1,000m)
        val speedKmhForCamera = if (loc.hasSpeed()) speedMps * 3.6f else -1f
        cameraDistM = if (com.rokid.hud.shared.guide.SpeedCameraRangePolicy.shouldDisplay(bestDist, speedKmhForCamera)) {
            bestDist.roundToInt()
        } else -1
        cameraLimitKmh = limit

        // TTS 1회: 카메라가 처음 ~600m 안으로 들어왔을 때 — v4.6 TMAP식 사전 예고
        //   `약 600미터 앞에 시속 50킬로미터 신호과속 단속 구간입니다.` (허용 범위 640m, 카메라당 1회)
        // v0.70 (SC-06): 300m 안이면 사전 예고를 생략하고, 실제 남은 거리·종점 구분으로 읽는다
        if (bestDist > 300.0 && cameraAdvanceTracker.shouldAnnounce(best.key, bestDist, now)) {
            val advance = SpeedCameraVoicePolicy.advanceText(
                limit, best.typeMask, best.isSection, best.isMobile,
                distanceM = bestDist.roundToInt(), isSectionEnd = best.isSectionEnd
            )
            if (advance.isNotBlank()) uiCallback?.onSpeedCameraAdvance(advance)
        }
        // TTS 1회: 카메라가 처음 300m 안으로 들어왔을 때 (2차 짧은 안내 — '경고음만' 설정이면 생략)
        // v6.7 (1): 알림은 속도와 무관하게 300m 전부터 울린다(SpeedCameraRangePolicy).
        if (com.rokid.hud.shared.guide.SpeedCameraRangePolicy.shouldAlert(bestDist) && cameraSpoken.add(best.key)) {
            // v3.6: 사용자 제보 이동식 단속 카메라는 접근 즉시 `띠링띠링` 알림음을 함께 울린다.
            if (best.isMobile) playOverspeedNoticeChime()
            try {
                speedAlertDiagStore.add(
                    event = "camera_alert", lat = lat, lng = lng,
                    speedKmh = (speedKmhForCamera).roundToInt(), limitKmh = limit,
                    cameraDistM = bestDist.roundToInt(), cameraKey = best.key,
                    detail = if (best.isMobile) "mobile" else "fixed"
                )
            } catch (_: Exception) {}
            uiCallback?.onSpeedCameraAlert(bestDist.roundToInt(), limit, best.isMobile)
        }

        // v4.6: 과속 중이면 지나갈 때까지(또는 감속할 때까지) TMAP식 `띵동~` 2음 차임을
        //       5초 간격으로 울린다 — 반복음은 아래 통합 게이트(onLocationUpdate)가 맡는다.
        val speedKmh = speedKmhForCamera
        // v6.2 S-08: 카메라존 과속 임계도 사용자 허용 마진(overspeedToleranceKmh)을 따른다(3km/h 고정 제거)
        // v6.2 S-14: 과속 단속 비트가 없는 신호전용 카메라는 과속 경고음 대상이 아니다.
        // v0.79 (SPEED-DIAG-LIMIT10-RANGE-01): ① 300m 밖 카메라(785m) 제한으로 카메라존 과속을 만들지 않는다
        //   ② 10km/h 저속 제한이 본선 카메라 제한(60)을 덮지 않도록 guardLowSpeedLimit 로 보정한다
        val zoneLimit = com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.guardLowSpeedLimit(
            limit, cameraAhead = true, cameraDistM = bestDist, cameraLimitKmh = cameraAheadLimitKmh
        )
        // v0.83 (HIGHWAY-RAMP-CAM-CHIME-01): 고속 본선(등급 0) 주행 중 수방 램프 80 카메라는 카메라존 과속 차임 제외
        val nowRoadClass = navigationManager?.displayState()?.roadClass ?: RoadClass.GENERAL
        val rampCamGuard = com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.isHighwayMainlineRampCamera(
            highwayMainline = effCategory == 0 && (nowRoadClass.isHighway || V53HighwayGuidancePolicy.isHighwayName(tmapRoadName)),
            cameraLimitKmh = best.maxspeedKmh,
            roadLimitKmh = roadLimitNow
        )
        val speeding = best.hasSpeedEnforcement && !rampCamGuard &&
            com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.speedingInCameraZone(
                speedKmh.toDouble(), zoneLimit, overspeedToleranceKmh()
            ) &&
            com.rokid.hud.shared.guide.SpeedAlertCameraPolicy.cameraInAlertRange(true, bestDist)
        cameraZoneSpeeding = speeding
        if (!speeding) lastCameraChimeMs = 0L
    }

    /**
     * v0.79 (CAMERA-PASS-CLEAR-01): 과속단속카메라 단속지점을 통과했거나 전방 카메라가 없을 때
     * 경고표지·카메라 아이콘·거리/과속 문구·경고음(차임)·과속 게이트를 **즉시 모두 비운다**.
     */
    private fun clearCameraAlertNow() {
        nearestCameraKey = ""
        cameraDistM = -1
        cameraLimitKmh = -1
        cameraAheadLimitKmh = -1
        cameraIsMobileFlag = false
        cameraKindAhead = ""
        lastCameraChimeMs = 0L
        cameraZoneSpeeding = false
        cameraAheadActive = false
        cameraAheadDistM = -1.0
        cameraChimeCount.clear()
        try { speedAlertChime.stopNow() } catch (_: Exception) {}
        speedAlertGate.reset()
        speedAlertSilentLogged = false
        // v0.81 (CAM-PASS-STOP-ALL-ALERT-01): 재생 중·대기 중인 **카메라 경고 TTS**까지 즉시 중단(다른 길안내는 건드리지 않는다)
        try { uiCallback?.onCameraAlertCleared() } catch (_: Exception) {}
    }

    /**
     * v5.2 (#10): TMAP 스타일 과속 경고음 — 자체 합성 PCM으로 만든 긴박한 반복 `띵동~`(E5→C5 두 번 연속).
     * (원본 음원을 복제하지 않는다 — [SpeedAlertChimeSynth.urgentDdingDongPcm])
     */
    private fun playSpeedAlertChime() {
        // v5.4: 순정 내비 알림 연동 모드 ON 이면 자체 경고음 자동 음소거(순정 앱이 낸다 — 소리 중복 0건)
                try {
            speedAlertChime.playUrgentDdingDong()
        } catch (e: Exception) {
            Log.w(TAG, "띵동~ 과속 경고음 재생 실패: ${e.message}")
        }
    }

    /** v5.2 (#10): 600m 단속구간 사전 예고음 — 올라가는 `띠링~` (과속 경고음과 구분). */
    private fun playSpeedAdvanceChime() {
                try {
            speedAlertChime.playAdvanceChime()
        } catch (e: Exception) {
            Log.w(TAG, "예고음 재생 실패: ${e.message}")
        }
    }

    /**
     * v2.24: 과속 카메라 접근 + 과속 중 — 티맵처럼 `"삐-비-빅!"` 상승 3연음([WarningChimeSynth]).
     * (v2.23까지는 ToneGenerator 단조 벨을 두 번 울렸다)
     */
    private fun playOverspeedWarningChime() {
                try {
            warningChime.playOverspeedWarning()
        } catch (e: Exception) {
            Log.w(TAG, "과속 카메라 경고음 재생 실패: ${e.message}")
        }
    }

    /** v2.24: 일반 과속 주의 1회 알림 — 2음 `"띠-링!"`. */
    private fun playOverspeedNoticeChime() {
                try {
            warningChime.playOverspeedNotice()
        } catch (e: Exception) {
            Log.w(TAG, "과속 주의음 재생 실패: ${e.message}")
        }
    }

    /** v5.4: 자체 길안내 음성 안내. */
    private fun announceGuidance(text: String) {
        uiCallback?.onGuidanceAnnouncement(text)
    }

    /**
     * v0.89 (#7 TOLL-VOICE-NOT-NOTICE-01): 주행 중 안내 음성 — notice(noticePlaying·QUEUE_FLUSH) 경로가 아닌
     * 일반 주행 안내(`speakDrivingAnnouncement`·followUpQueueMode)로 보낸다.
     */
    private fun announceDrivingVoice(text: String) {
        if (text.isBlank()) return
        uiCallback?.onStepVoiceAnnouncement(text)
    }

    private fun autoExitSettingOn(): Boolean =
        try { AutoExitOnArrivalSetting.loadCached(applicationContext) } catch (_: Exception) { true }

    /** 지금 안경 HUD·폰 배너에 띄울 카운트다운 문구 — 카운트다운 중이 아니면 빈 문자열. */
    private fun currentAutoExitBannerText(): String {
        // v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착 후 안내종료 문구 배너가 먼저다 — 안경이 `안내를 종료합니다.` 를 표출한 뒤 종료
        if (arrivalEndBannerText.isNotBlank()) return arrivalEndBannerText
        if (!autoExitSequencer.isCountingDown) return ""
        return AutoExitOnArrivalPolicy.countdownBannerText(
            autoExitSequencer.countdown, System.currentTimeMillis()
        )
    }

    /** v6.0 R5-07: 재탐색·경유지 변경 시 카메라·구간·구조물 트래커를 초기화(종료 경로와 대칭). */
    private fun resetGuidanceTrackersForReroute() {
        try {
            clearCameraState()
            roadSignTracker.reset()
            roadSignKind = ""; roadSignText = ""; roadSignDistM = -1
            tollgateTracker.reset()
            tollName = ""; tollFareWon = -1; tollDistM = -1; tollFareSourceKey = ""
            cautionTracker.reset()
            cautionKind = ""; cautionText = ""; cautionDistM = -1
            schoolZoneTracker.clear()
            sectionTracker.clear()
            sectionRemainingM = -1; sectionLimitKmh = -1; sectionAvgKmh = -1f
            cameraSpoken.clear()
            cameraPassedAt.clear()
        } catch (_: Exception) {}
    }

    /** 도착 감지 → (설정 ON 이면) 5초 유예 카운트다운 시작. 이미 진행·종료·취소됐으면 아무 일도 안 한다(1회만). */
    private fun maybeStartAutoExit(reason: String) {
        // v6.0 P0-1: 자체 내비 도착의 강제 5초 자동 종료는 폐지 — 도착 화면을 유지한다
        if (reason == AutoExitOnArrivalPolicy.REASON_SELF_NAV) return
        val now = System.currentTimeMillis()
        val started = autoExitSequencer.onArrival(reason, now, autoExitSettingOn())
        if (!started) return
        Log.i(TAG, "도착 감지 — 5초 후 자동 종료 카운트다운 시작 ($reason)")
        uiCallback?.onAutoExitCountdown(AutoExitOnArrivalPolicy.COUNTDOWN_MESSAGE)
        // v6.1 N-08: autoExit 상태는 300ms 스로틀을 우회해 즉시 전송
        try { broadcastState(force = true) } catch (_: Exception) {}
        mainHandler.removeCallbacks(autoExitRunnable)
        mainHandler.postDelayed(autoExitRunnable, 200L)
    }

    private fun tickAutoExit() {
        if (!autoExitSequencer.isCountingDown) return
        val now = System.currentTimeMillis()
        val on = autoExitSettingOn()
        if (!on) {
            autoExitSequencer.tick(now, false)
            uiCallback?.onAutoExitCancelled()
            try { broadcastState(force = true) } catch (_: Exception) {}
            return
        }
        if (autoExitSequencer.tick(now, on)) {
            executeAutoExit()
            return
        }
        val sec = AutoExitOnArrivalPolicy.remainingSeconds(autoExitSequencer.countdown.triggerAtMs, now)
        uiCallback?.onAutoExitTick(sec)
        // v6.1 N-08: 카운트다운 틱도 force — 마지막 autoExitNow 신호가 스로틀에 삼켜지지 않게
        try { broadcastState(force = true) } catch (_: Exception) {}
        mainHandler.postDelayed(autoExitRunnable, 200L)
    }

    /** 카운트다운 중 취소 — 취소됐으면 true. 같은 도착으로 다시 발동하지 않는다. */
    fun cancelAutoExit(): Boolean {
        val ok = autoExitSequencer.cancel()
        if (!ok) return false
        mainHandler.removeCallbacks(autoExitRunnable)
        uiCallback?.onAutoExitCancelled()
        // v6.1 N-08: 취소 상태도 force 전송
        try { broadcastState(force = true) } catch (_: Exception) {}
        Log.i(TAG, "도착 후 자동 종료 취소됨")
        return true
    }

    /** 유예 끝 — 안경에 종료 신호를 보낸 뒤 스트리밍·GPS·오디오·WakeLock 정리 → 폰 앱 종료. */
    private fun executeAutoExit() {
        mainHandler.removeCallbacks(autoExitRunnable)
        Log.i(TAG, "도착 후 자동 종료 실행 — 안경 종료 신호 발송 후 서비스 정리")
        autoExitNowFlag = true
        uiCallback?.onAutoExitTick(0)
        // v6.1 N-08: 자동 종료 신호(autoExitNow)는 300ms 스로틀에 드롭되지 않게 반드시 force 전송
        try { broadcastState(force = true) } catch (_: Exception) {}
        mainHandler.postDelayed({
            try { disconnectAndStop() } catch (_: Exception) {}
            try { uiCallback?.onAutoExitFinished() } catch (_: Exception) {}
        }, 400L)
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

    /** v6.2 1·7: 과속 경고음 별도 스위치(기본 ON) — 음성 안내 토글과 무관하게 동작한다. */
    private fun isOverspeedChimeEnabled(): Boolean =
        getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_OVERSPEED_CHIME_ENABLED, true)

    /** v6.2 S-06: 지금 위치의 보호구역 제한속도 — 법정 30 상한 안에서 20 보호구역·전방 카메라 값을 반영. */
    // ── v6.8: 공식 고속도로 구간별 제한속도(한국도로공사 CSV 15085958) ──
    private var highwaySpeedRows: List<com.rokid.hud.shared.guide.HighwaySpeedRow>? = null

    private fun highwaySpeedRowsOrEmpty(): List<com.rokid.hud.shared.guide.HighwaySpeedRow> {
        highwaySpeedRows?.let { return it }
        val loaded = try {
            applicationContext.assets.open(com.rokid.hud.shared.guide.HighwaySpeedLimitPolicy.ASSET_FILE)
                .bufferedReader(Charsets.UTF_8).use { r ->
                    com.rokid.hud.shared.guide.HighwaySpeedLimitPolicy.parseCsv(r.readText())
                }
        } catch (e: Exception) {
            Log.w(TAG, "공식 고속도로 제한속도 CSV 로드 실패: ${e.message}")
            emptyList()
        }
        highwaySpeedRows = loaded
        return loaded
    }

    /** 지금 도로명·경로 안내문에서 공식 구간 제한속도를 찾는다. 고속도로가 아니거나 모르면 -1. */
    private fun officialHighwayLimitFor(lat: Double, lng: Double, roadName: String): Int {
        return try {
            val rows = highwaySpeedRowsOrEmpty()
            if (rows.isEmpty()) return -1
            val names = ArrayList<String>()
            if (roadName.isNotBlank()) names.add(roadName)
            if (tmapRoadName.isNotBlank()) names.add(tmapRoadName)
            // v0.70 (속도-03): 인천대로(서인천 이남 일반도로 50~60)는 경인고속도로 공식 구간을 쓰지 않는다
            if (names.any { it.contains("인천대로") }) return -1
            val road = names.firstOrNull { V53HighwayGuidancePolicy.isHighwayName(it) } ?: return -1
            // v0.70 (속도-01·07): 문맥에서 도로명·방면 문자열을 빼고 **다음 1~2스텝의 지명만** 넘긴다
            // v0.83 (HIGHWAY-CSV-CONTEXT-NEXT-STEP-01): .take(2) → .take(4) — IC·분기·다음 도로명까지 문맥에 포함
            // v0.84 (CSV-NEXT-STEP-TEXT-01): 필드 수(.take(4))가 아니라 스텝 단위로 슬라이싱한 앞 4개 스텝의 문맥
            val context = navigationManager?.upcomingStepTextsByStep(4) ?: emptyList()
            com.rokid.hud.shared.guide.HighwaySpeedLimitPolicy.resolveLimit(rows, road, context, 100)
        } catch (_: Exception) { -1 }
    }

    /** v6.8: 고속도로 안내 좌/우 → 프로토콜 키(`left`|`right`). */
    private fun highwaySideKey(guide: HighwayGuide?): String {
        val side = guide?.side?.trim().orEmpty()
        return when {
            side.contains("왼쪽") || side.contains("좌측") -> "left"
            side.contains("오른쪽") || side.contains("우측") -> "right"
            else -> ""
        }
    }

    @Volatile private var cachedHighwayGuide: HighwayGuide? = null

    /**
     * v0.83 (SCHOOL-ZONE-COACH-20-01): 보호구역 코치 음성 제한속도 — 실주행 해석기([SpeedLimitResolver])의
     * 보호구역 분기와 같은 입력(전방 카메라·OSM·TMAP·표준노드링크)으로 계산해 ! 선택값(예: 20km/h)과 일치시킨다.
     */
    private fun schoolZoneEffectiveLimitKmh(): Int {
        try {
            val pos = navigationManager?.displayState()
            val lat = pos?.lat ?: lastLat
            val lng = pos?.lng ?: lastLng
            if (lat != 0.0 || lng != 0.0) {
                val heading = lastHeadingDeg ?: lastValidHeadingDeg.takeIf { it >= 0f }
                val choice = speedLimitResolver.resolve(
                    SpeedLimitInputs(
                        inSchoolZone = true,
                        cameraAheadLimitKmh = cameraAheadLimitKmh,
                        osmLimitKmh = try { speedLimitClient.getCachedSpeedLimit(lat, lng, heading?.toDouble()) } catch (_: Exception) { -1 },
                        tmapLimitKmh = try { cachedTmapSpeedLimit(lat, lng) } catch (_: Exception) { -1 },
                        nodeLinkLimitKmh = nodeLinkLimitAt(lat, lng)
                    )
                )
                if (choice.limitKmh in 20..SpeedLimitResolver.SCHOOL_ZONE_LIMIT_KMH) return choice.limitKmh
            }
        } catch (_: Exception) {}
        val candidates = listOf(cameraAheadLimitKmh, sectionLimitKmh).filter { it in 10..SpeedLimitResolver.SCHOOL_ZONE_LIMIT_KMH }
        return candidates.minOrNull() ?: SpeedLimitResolver.SCHOOL_ZONE_LIMIT_KMH
    }

    /** v6.2 G11: 폰 배터리 잔량(%) — BatteryManager 속성(추가 권한 없음). 모르면 -1. */
    private fun phoneBatteryPct(): Int {
        return try {
            val bm = getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager ?: return -1
            val pct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (pct in 0..100) pct else -1
        } catch (_: Exception) { -1 }
    }

    /** v6.2 A6: GnssStatus 위성 상태 콜백 등록(위치 권한만 있으면 동작, 추가 권한 없음). */
    private fun startGnssMonitor() {
        if (gnssCallback != null) return
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return
            val cb = object : android.location.GnssStatus.Callback() {
                override fun onSatelliteStatusChanged(status: android.location.GnssStatus) {
                    try {
                        var used = 0; var cn0Sum = 0f; var cn0Count = 0
                        for (i in 0 until status.satelliteCount) {
                            if (status.usedInFix(i)) {
                                used++
                                val cn0 = status.getCn0DbHz(i)
                                if (cn0 > 0f) { cn0Sum += cn0; cn0Count++ }
                            }
                        }
                        gnssMonitor.onGnssStatus(used, if (cn0Count > 0) cn0Sum / cn0Count else Float.NaN, System.currentTimeMillis())
                    } catch (_: Exception) {}
                }
            }
            val ok = try { lm.registerGnssStatusCallback(cb, android.os.Handler(Looper.getMainLooper())) } catch (_: Exception) { false }
            if (ok) gnssCallback = cb
        } catch (_: Exception) {}
    }

    private fun stopGnssMonitor() {
        val cb = gnssCallback ?: return
        gnssCallback = null
        try {
            (getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager)?.unregisterGnssStatusCallback(cb)
        } catch (_: Exception) {}
        gnssMonitor.reset()
    }

    // ── v6.2 P1-9: 일시정지·이어하기 ─────────────────────────────────────────

    /** v6.2: 안내 일시정지 — 스텝 전진·음성·재탐색을 멈추고 상태를 저장한다. */
    fun pauseNavigation(): Boolean {
        val ok = navigationManager?.pauseNavigation() ?: false
        if (ok) saveSessionSnapshot()
        return ok
    }

    /** v6.2: 안내 재개 */
    fun resumeNavigation(): Boolean {
        val ok = navigationManager?.resumeNavigation() ?: false
        if (ok) saveSessionSnapshot()
        return ok
    }

    /** v6.2: 현재 안내 세션을 저장한다(서비스가 정리돼도 이어하기 가능). */
    private fun saveSessionSnapshot() {
        try {
            val nav = navigationManager ?: return
            if (!nav.isNavigating) return
            SessionStateStore.save(
                applicationContext, destinationLat, destinationLng, destinationName,
                nav.activeModeKey, nav.currentStepIndex, nav.isPaused
            )
        } catch (_: Exception) {}
    }

    /** v6.2: 첫 유효 fix 가 들어온 뒤 저장된 세션이 있으면 이어서 안내를 시작한다(1회). */
    private fun maybeRestoreSession() {
        if (sessionRestoreTried) return
        if (navigationManager?.isNavigating == true || isDemoRunning()) return
        if (!hasLocationFix) return
        sessionRestoreTried = true
        try {
            val saved = SessionStateStore.load(applicationContext) ?: return
            if (!saved.active) return
            // 너무 오래된(24시간 넘은) 세션은 되살리지 않는다.
            if (saved.updatedAtMs > 0 && System.currentTimeMillis() - saved.updatedAtMs > 24L * 3600_000L) {
                SessionStateStore.clear(applicationContext); return
            }
            val mode = TravelMode.fromKey(saved.modeKey)
            Log.i(TAG, "저장된 안내 세션 이어하기: mode=${saved.modeKey} step=${saved.stepIndex}")
            startNavigation(saved.destLat, saved.destLng, mode, destName = saved.destName)
            // v6.3 M-P0-15: 일시정지 상태로 저장된 세션이면 복원도 일시정지 상태로 시작한다
            if (saved.paused) navigationManager?.pauseNavigation()
        } catch (_: Exception) {}
    }

    /** v6.3 지시 2: 도착 완료 화면 요약 — 모드별 요약 줄 + 친환경 한 줄을 계산해 State 메시지에 싣다. */
    private fun fillArrivalSummary() {
        try {
            val nav = navigationManager
            val modeKey = activeTripModeKey()
            val elapsedSec = if (driveStartMs > 0L) (System.currentTimeMillis() - driveStartMs) / 1000.0 else -1.0
            val distM = nav?.let { manager -> manager.steps.sumOf { it.distance.coerceAtLeast(0.0) } } ?: -1.0
            val steps = if (modeKey.equals("walking", true)) ArrivalSummaryPolicy.estimateSteps(distM) else -1
            arrivalSummaryText = ArrivalSummaryPolicy.summaryLine(modeKey, elapsedSec, distM, steps)
            arrivalEcoText = ArrivalSummaryPolicy.ecoLine(modeKey, distM)
            Log.i(TAG, "도착 요약: ${arrivalSummaryText} / ${arrivalEcoText}")
        } catch (e: Exception) {
            Log.w(TAG, "도착 요약 계산 실패: ${e.message}")
        }
    }

    /** v6.3: 지금 여정의 이동수단 키 — 도보 구간이면 walking. */
    private fun activeTripModeKey(): String {
        val nav = navigationManager ?: return "driving"
        if (nav.isWalkingGuidance) return if (nav.travelMode == TravelMode.BICYCLE) TravelMode.BICYCLE.key else "walking"
        return nav.travelMode.key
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
