package com.rokid.hud.phone

import android.Manifest
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.Typeface
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.rokid.hud.shared.guide.RouteStylePolicy
import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.Waypoint
import com.google.android.gms.location.LocationServices
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MainActivity"
        private const val RC_PERMISSIONS = 100
        /** v0.86 (PERMISSION-SPLIT-REQUIRED-OPTIONAL-01): 선택 권한(마이크·알림) 요청 코드 */
        private const val RC_OPTIONAL_PERMISSIONS = 101
        /** v0.86: 음성 기능 진입 시 마이크 재요청 코드 */
        private const val RC_VOICE_MIC = 102
        private const val RC_WIFI_PERM = 101
        /** v4.0: 코너 카메라 보조 AR 스위치를 켜려고 요청하는 카메라 권한 */
        private const val RC_CAMERA_ASSIST = 102
        private const val RC_PICK_APK = 102
        private const val PREF_TTS = "tts_enabled"
        private const val PREF_IMPERIAL = "use_imperial"
        private const val PREF_MINI_MAP = "use_mini_map"
        private const val PREF_MINI_MAP_STYLE = "mini_map_style"
        /** v3.0: 하단 3분할 AR HUD 기본값(style="triple") — 업그레이드 후 한 번 적용 */
        private const val PREF_V3_DEFAULT_APPLIED = "v3_ar_hud_default_applied"
        const val MINI_MAP_STYLE_STRIP = "strip"
        const val MINI_MAP_STYLE_SPLIT = "split"
        const val MINI_MAP_STYLE_TRIPLE = "triple"
        const val MINI_MAP_STYLE_DEFAULT = MINI_MAP_STYLE_TRIPLE
        private const val PREF_STREAM_NOTIFICATIONS = "stream_notifications"
        private const val PREF_SHOW_FULL_ROUTE_STEPS = "show_full_route_steps"
        private const val PREF_TURN_ALERT = "show_turn_alert"
        private const val PREF_TILE_CACHE_SIZE_MB = "tile_cache_size_mb"
        private const val PREF_SHOW_SPEED = "show_speed"
        private const val PREF_SHOW_SPEED_LIMIT = "show_speed_limit"
        private const val PREF_TRAVEL_MODE = "travel_mode"
        private const val PREF_OVERSPEED_ALERT = "overspeed_alert"
        /** v2.14: 과속 시 상세 TTS 없이 '띠링띠링' 경고음만 울리기(기본 켜짐) */
        private const val PREF_OVERSPEED_CHIME_ONLY = "overspeed_chime_only"
        /** v2.20: 안경 지도 표시 방식 — "road"(도로 단선 지도, 기본) | "route_hud"(순수 경로선 HUD) */
        private const val PREF_MAP_STYLE = "map_style"
        private const val PREFS_GLASSES = "rokid_glasses"
        private const val PREFS_HUD = "rokid_hud_prefs"
        /** v3.6: 경로 방식 — recommended(추천 도로, 기본) | frequent(자주 가는 경로) */
        const val PREF_ROUTE_PREFERENCE = "route_preference_mode"
        const val ROUTE_PREF_RECOMMENDED = "recommended"
        const val ROUTE_PREF_FREQUENT = "frequent"

        // v4.4: ⚙️ 드롭다운 → 설정 패널 4개
        const val PANEL_DETAIL = "detail"
        const val PANEL_API = "api"
        const val PANEL_UPDATE = "update"
        const val PANEL_SUPPORT = "support"

        // v5.5 (#15629): 앱 시작 시 안경 자동 연결 — 프로세스(세션)당 1회만 시도하는 중복 방지 가드
        @Volatile private var autoConnectAttemptedThisSession = false
        @Volatile private var autoConnectNoticeShownThisSession = false
    }

    private lateinit var btAudioRouter: BluetoothAudioRouter
    /** v2.24: 목적지 도착으로 안내가 자동 종료되는 중인지 — 대중교통 목록 재표시를 막는다. */
    private var arrivedCleanupPending = false

    // v4.4: 심플 메인 ⚙️ 드롭다운 + 설정 패널
    private lateinit var mainRoot: LinearLayout
    /** v0.75 (TRANSIT-PICK-01): mainRoot 를 감싸는 스크롤 — 대중교통 카드·길안내 버튼이 화면 밖으로 잘리지 않는다 */
    private var mainScroll: android.widget.ScrollView? = null
    private lateinit var btnSettings: ImageButton
    private lateinit var settingsOverlay: LinearLayout
    private lateinit var settingsScroll: ScrollView
    private lateinit var btnSettingsBack: ImageButton
    private lateinit var panelDetail: LinearLayout
    private lateinit var panelApi: LinearLayout
    private lateinit var panelUpdate: LinearLayout
    private lateinit var panelSupport: LinearLayout
    private lateinit var tabDetail: Button
    private lateinit var tabApi: Button
    private lateinit var tabUpdate: Button
    private lateinit var tabSupport: Button
    private var settingsPopup: PopupWindow? = null
    private lateinit var btnEditHomeWork: Button
    private lateinit var btnReportHistory: Button
    private lateinit var btnCrashLog: Button
    private lateinit var crashSummaryText: TextView
    /** v4.4: 메인 지도를 현재 위치로 한 번 맞췄는지 */
    private var idleMapCenteredOnce = false
    /** v5.1: 마지막 유효 위치 저장 키 — 지도 기본 중심용(기기 SharedPreferences `rokid_hud_prefs`) */
    private val KEY_LAST_KNOWN_LAT = "last_known_lat"
    private val KEY_LAST_KNOWN_LNG = "last_known_lng"
    private var lastSavedLat = Double.NaN
    private var lastSavedLng = Double.NaN

    // Header & status
    /** v4.5: 메인 헤더의 스트리밍 칩 버튼(⚙️ 왼쪽) — 설정 창 밖에서 언제든 ON/OFF */
    private lateinit var btnStart: Button
    /** v4.5: 설정 펌업 탭에 남긴 읽기 전용 스트리밍 상태 문구(버튼 중복 없음) */
    private lateinit var streamingStatusText: TextView
    private lateinit var locationStatusDot: View
    private lateinit var locationStatusText: TextView
    private lateinit var glassesStatusDot: View
    private lateinit var glassesStatusText: TextView
    private lateinit var btnScanGlasses: Button
    private lateinit var btnUpdateGlassesApp: Button
    private lateinit var statusText: TextView
    /** v6.4.1: 메인 화면 하단에 항상 보이는 `안경전송 N대 · 연결 단계` 한 줄 */
    private lateinit var linkStageText: TextView

    // Navigate section
    private lateinit var searchInput: EditText
    private lateinit var searchStatusText: TextView
    private lateinit var btnSearch: ImageButton
    private lateinit var btnShowSaved: Button
    /** v2.19: 최근 검색(최대 10개) 목록 버튼 */
    private lateinit var btnShowRecent: Button

    // v2.22: 경유지(최대 3곳)·카메라 제보·주유소·허용속도·HUD 위치
    private lateinit var routeWaypointText: TextView
    private lateinit var waypointChipRow: LinearLayout
    private lateinit var btnAddWaypoint: Button
    private lateinit var btnReportCamera: Button
    private lateinit var btnFuelNearby: Button
    private lateinit var spinnerOverspeedTolerance: Spinner
    private lateinit var seekHudOffset: SeekBar
    private lateinit var hudOffsetText: TextView
    private lateinit var spinnerFuelKind: Spinner
    private lateinit var etOpinetKey: EditText
    /** v6.2: 음성 피드백 비공개 GitHub 저장소·토큰 */
    private lateinit var etFeedbackRepo: EditText
    private lateinit var etFeedbackToken: EditText
    private lateinit var switchShowFuelPrices: Switch
    private lateinit var btnSaveFuelSettings: Button
    private lateinit var fuelStatusText: TextView
    private lateinit var mobileCameraText: TextView
    /** v2.22: 이번 목적지에 등록한 경유지(최대 3곳) — 목적지를 새로 고르면 비운다. */
    private val selectedWaypoints = mutableListOf<SearchResult>()
    /** v2.22: 다음에 검색 결과를 고를 때 목적지 대신 경유지로 추가하는 모드 */
    private var addingWaypoint = false
    /** v2.22: 안경이 보고한 배터리 잔량(%) */
    private var glassesBatteryPct = -1

    /** v2.16: 검색창 아래 원터치 우리집·회사 카드 */
    private lateinit var cardHomeShortcut: LinearLayout
    private lateinit var homeShortcutTitle: TextView
    private lateinit var homeShortcutSubtitle: TextView
    private lateinit var cardWorkShortcut: LinearLayout
    private lateinit var workShortcutTitle: TextView
    private lateinit var workShortcutSubtitle: TextView
    private lateinit var searchResults: ListView
    private lateinit var routeCard: LinearLayout
    private lateinit var routeDestText: TextView
    private lateinit var routeInfoText: TextView
    private lateinit var routeChainText: TextView
    private lateinit var transitOptionsContainer: LinearLayout
    private lateinit var transitOptionsTitle: TextView
    private lateinit var transitOptionsList: LinearLayout
    private lateinit var btnNavigate: Button
    private lateinit var btnSavePlace: Button
    /** v2.25: 내비안내 테스트(가상 주행 체험) 버튼 — 실행 중에는 `[테스트 중지]` 로 바뀐다. */
    private lateinit var btnDemoTest: Button
    /** v3.6: 경로 방식 토글 — 추천 도로 ↔ 자주 가는 경로 (선택은 영구 저장) */
    private lateinit var btnPrefRecommended: Button
    private lateinit var btnPrefFrequent: Button
    /** v0.75 (ROUTE-LEARN-01): 자주 가는 길 학습 ON/OFF · 학습 기록 초기화 */
    private lateinit var switchRouteLearn: Switch
    private lateinit var btnClearRouteLearn: Button
    private lateinit var routeLearnStatusText: TextView
    private var routePreference: String = ROUTE_PREF_RECOMMENDED
    /** v3.6: 선택한 목적지를 집/회사로 바로 저장 */
    private lateinit var btnSaveHome: Button
    private lateinit var btnSaveWork: Button
    /** v3.6: 도착 안내 문구 — NavigationManager.onArrivalSpeech 가 먼저 알려 준다 */
    private var pendingArrivalSpeech: String = GuidanceVoice.ARRIVAL_TEXT
    private var demoRunning = false
    /** v2.25: 서비스가 아직 안 떠 있어 `내비안내 테스트` 를 눌렀을 때 — 연결되면 바로 시작한다. */
    private var pendingDemoStart = false
    /**
     * v3.4: 가상 테스트 시작·새 목적지 선택 때문에 진행 중인 길안내를 먼저 끝낸 경우,
     * `onNavigationStopped` 에서 대중교통 경로 목록을 다시 불러오지 않게 한다(불필요한 API 호출 방지).
     */
    private var suppressNextTransitReload = false
    private lateinit var travelModeGroup: RadioGroup
    private lateinit var radioModeDriving: RadioButton
    private lateinit var radioModeWalking: RadioButton
    private lateinit var radioModeTransit: RadioButton
    /** v5.3 (#8): 자전거 이동수단 칩 */
    private lateinit var radioModeBicycle: RadioButton

    // ── v5.3 (#1~#11) 네이버 내비 UX 벤치마킹 UI·상태 ─────────────────────────
    /** v5.3: 출발지 안내 줄 — 기본은 현재 위치, `출발`로 고른 장소가 있으면 그 이름 */
    private lateinit var originText: TextView
    /** v5.3 (#9·#11): 차량 경로 옵션 카드 가로 스크롤(`실시간 추천`·`무료우선`·`큰길`) */
    private lateinit var routeOptionScroll: HorizontalScrollView
    private lateinit var routeOptionList: LinearLayout
    /** v5.3 (#2): 대중교통 필터 칩(`전체`·`최단시간`·`최소환승`·`버스만`·`지하철만`) */
    private lateinit var transitFilterScroll: HorizontalScrollView
    private lateinit var transitFilterRow: LinearLayout
    /** v5.3 (#3·#10): 장소 선택 바텀시트(이름·유형·거리·`출발`/`도착`/`공유`) */
    private lateinit var v53PlaceSheet: LinearLayout
    private lateinit var placeSheetTitle: TextView
    private lateinit var placeSheetSubtitle: TextView
    private lateinit var placeSheetAddress: TextView
    private lateinit var btnPlaceOrigin: Button
    private lateinit var btnPlaceDestination: Button
    private lateinit var btnPlaceDemo: Button
    private lateinit var btnPlaceShare: Button
    private lateinit var btnPlaceClose: Button
    // v6.3 새 버튼
    private lateinit var btnOverlayDetour: Button
    private lateinit var btnOverlayEtaShare: Button
    private lateinit var btnOverlayPause: Button
    private lateinit var btnV63Settings: Button
    /** v5.3: 장소 시트에서 아직 `도착`을 누르지 않은 장소 */
    private var pendingPlace: SearchResult? = null
    private var pendingPlaceQuery: String = ""
    private var pendingPlaceRecordRecent: Boolean = false
    /** v5.3: `출발`로 고른 출발지(경로 검색·미리보기 기준) — null 이면 현재 위치 */
    private var customOrigin: SearchResult? = null
    /** v5.3 (#2): 대중교통 목록 필터 */
    private var transitFilter: TransitFilter = TransitFilter.ALL
    /** v5.3 (#9·#11): 차량 경로 옵션 후보·카드·선택 */
    private var drivingOptions: List<DrivingRouteCandidate> = emptyList()
    private var drivingOptionCards: List<RouteOptionCard> = emptyList()
    private var selectedDrivingOptionIndex: Int = 0
    private var drivingOptionsForDest: SearchResult? = null
    private var drivingOptionsRequestId: Int = 0
    /** v5.3: 이동수단 칩에 표시할 예상 소요시간(초) — 목적지 확정 후 백그라운드로 계산 */
    private val modeEstimateSec = HashMap<TravelMode, Double>()
    private var modeEstimateRequestId: Int = 0
    private var modeEstimateForDest: SearchResult? = null
    private var placePinMarker: Marker? = null
    /** v0.69 (8): 선택 장소(출발·도착)의 OSM building 건물 윤곽 오버레이 */
    private var placeOutlineOverlay: Polygon? = null
    /** v0.71 (APT-01): 아파트 단지 레이어(외곽 경계·주변 동) 폴리곤 목록 */
    private val placeOutlineOverlays = ArrayList<Polygon>()
    /** v5.3: 메인 지도 위에 띄우는 선택 경로선(안내 전 미리보기) */
    private var idleRouteOverlays: List<Overlay> = emptyList()
    /** v5.3 (#6): 이 세션에서 카카오 로컬 검색이 꺼져 있음(`OPEN_MAP_AND_LOCAL` 미설정 403)을 확인한 경우 */
    private var kakaoLocalDisabled = false

    // Live directions + map (shown only when navigating)
    private lateinit var navStatus: LinearLayout
    private lateinit var navMapView: MapView
    private lateinit var navChainText: TextView
    private lateinit var navInstructionText: TextView
    private lateinit var navDistanceText: TextView
    /** v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): 남은 시간 · 남은 거리 한 줄 — `18분 · 3.2km` (안경과 같은 정책) */
    private lateinit var navRemainEtaText: TextView
    /** v2.27: `고속도로` 배지 (고속도로·자동차전용도로 구간에서만 보인다) */
    private lateinit var navRoadClassText: TextView
    /** v3.6: 현재 제한속도 상태 한 줄 + 제한속도 제보 버튼 */
    private lateinit var navSpeedLimitText: TextView
    private lateinit var btnReportSpeedLimit: Button
    private lateinit var navTransitText: TextView
    private lateinit var navFullStepsPanel: LinearLayout
    private lateinit var navFullStepsList: ListView
    private lateinit var switchShowFullRouteSteps: Switch
    private lateinit var btnStopNav: Button
    private lateinit var navOverspeedText: TextView
    private lateinit var navSummaryPanel: LinearLayout
    private lateinit var navSummaryText: TextView

    // v3.8: 전면 지도 내비 모드 — 지도·상단 안내 바·하단 콤팩트 진행 바
    private lateinit var navOverlay: FrameLayout
    /** v5.0: 2.5D 차선 분기 다이어그램 · 아치형 터널 포털 그래픽 */
    private lateinit var navLaneBranchView: LaneBranchDiagramView
    private lateinit var navTunnelPortal: TunnelPortalView
    private lateinit var navBottomBar: LinearLayout
    private lateinit var navProgressLabel: TextView
    private lateinit var navProgressDetail: TextView
    private lateinit var navProgressBarView: NavProgressBarView
    private lateinit var btnNavOverlayStop: Button
    /** 지도에 그린 경로선(점선·실선·방향 화살표) 오버레이 — 다시 그릴 때 이것만 걷어낸다 */
    private var routeOverlays: List<Overlay> = emptyList()
    /** 내 위치(방향 화살표/콘) 마커 — 지도 회전·중심 이동과 별도로 유지한다 */
    private var userMarker: Marker? = null
    /** v0.77 (WALK-TRANSIT-DEMO-ICON-01 ③): 지도 내 위치 마커에 그린 승차 수단 키(빈 문자열=차량 화살표) */
    private var userMarkerTransitKind: String = ""
    /** 지금 지도에 적용된 줌 레벨(부드러운 전환용) */
    private var navMapZoom: Double = PhoneNavMapPolicy.DRIVE_ZOOM
    /** 대중교통 승차 중 정류장·하차 정보 한 줄(진행 바 상세 줄에 보여 준다) */
    private var lastTransitProgressInfo: String = ""

    // Settings
    /** v5.2 (#5): 마일·피트 설정 삭제 — 레이아웃에서 뺐으므로 nullable(항상 km/m) */
    private var switchUnits: Switch? = null
    /** v5.2 (#9): 헤더 안경 배터리 칩 */
    private var headerBatteryText: TextView? = null
    /** v5.2 (#1): 모의주행 중지 버튼(내비 오버레이) */
    private var btnOverlayDemoStop: Button? = null
    /** v5.2 (#18): 익명 도로 제보 공유 설정 UI */
    private var switchRoadReportShare: Switch? = null
    private var etRoadReportRelayUrl: EditText? = null
    private var roadReportQueueText: TextView? = null
    private var btnSaveRoadReportSettings: Button? = null
    private lateinit var switchTts: Switch
    // v2.21: 업데이트 확인 · 안경 자동 펌업
    private lateinit var updateStatusText: TextView
    private lateinit var glassesVersionText: TextView
    private lateinit var btnUpdateCheck: Button
    private lateinit var btnGlassesFirmware: Button
    private lateinit var switchAutoGlassesUpdate: Switch
    private val updateManager by lazy { UpdateManager(this) }
    private lateinit var switchMiniMap: Switch
    private lateinit var miniMapStyleGroup: RadioGroup
    private lateinit var radioTriple: RadioButton
    private lateinit var radioStrip: RadioButton
    private lateinit var radioSplit: RadioButton
    /** v2.20: 지도 표시 방식 선택 (도로 단선 지도 / 순수 경로선 HUD) */
    private lateinit var mapStyleGroup: RadioGroup
    private lateinit var radioMapRoad: RadioButton
    private lateinit var radioMapRouteHud: RadioButton
    private lateinit var switchWifiShare: Switch
    private lateinit var wifiShareStatus: TextView
    private lateinit var wifiInfoCard: LinearLayout
    private lateinit var wifiSsidText: TextView
    private lateinit var wifiPassText: TextView
    private lateinit var wifiClientsText: TextView
    private lateinit var hotspotSsidInput: EditText
    private lateinit var hotspotPassInput: EditText
    private lateinit var btnSendHotspotToGlasses: Button
    private lateinit var switchTurnAlert: Switch
    private lateinit var switchShowSpeed: Switch
    private lateinit var switchShowSpeedLimit: Switch
    private lateinit var switchOverspeedAlert: Switch
    /** v2.14: 과속 시 상세 음성 없이 '띠링띠링' 경고음만 */
    private lateinit var switchOverspeedChimeOnly: Switch

    // Route API settings
    private lateinit var spinnerRoutingProvider: Spinner
    private lateinit var etTmapKey: EditText
    /** v5.3 (#6): 카카오디벨로퍼스 REST API 키(카카오모빌리티 길찾기·카카오 로컬 장소 검색) */
    private lateinit var etKakaoKey: EditText
    private lateinit var etOdsayKey: EditText
    private lateinit var etGoogleKey: EditText
    private lateinit var etNaverId: EditText
    private lateinit var etNaverSecret: EditText
    private lateinit var etDataGoKrKey: EditText
    private lateinit var etSeoulSubwayKey: EditText
    private lateinit var etSeoulTDataKey: EditText
    private lateinit var etSeoulSignalItstId: EditText
    private lateinit var etPoliceSignalKey: EditText
    private lateinit var etSponsorUrl: EditText
    // v1.00 (#2 `v1.00-USER-KEY-PUBLIC-APIS-01`): 무료 공공 API 3종 본인 키 입력칸 (교통링크 · 브이월드 · 건축물대장)
    private lateinit var etTrafficLinkKey: EditText
    private lateinit var etVworldKey: EditText
    private lateinit var etBuildingLedgerKey: EditText

    // ── v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`): 폰 지도 엔진 듀얼 토글 · 벡터지도(MapLibre 3D) ──
    private var vectorMapController: VectorMapController? = null
    private var activeMapEngine: MapEngine = MapEngine.OSM
    private var vectorSessionFallback: Boolean = false
    private var currentMapStyle: MapStyleKind? = null
    private var mapThemeMode: MapThemeMode = MapThemeMode.AUTO
    private var mapTilt3d: Boolean = true
    private var navVectorAttribution: TextView? = null
    private lateinit var radioGroupMapEngine: RadioGroup
    private lateinit var radioMapEngineOsm: RadioButton
    private lateinit var radioMapEngineVector: RadioButton
    private lateinit var radioGroupMapTheme: RadioGroup
    private lateinit var radioMapThemeAuto: RadioButton
    private lateinit var radioMapThemeDay: RadioButton
    private lateinit var radioMapThemeNight: RadioButton
    private lateinit var switchMapTilt3d: Switch
    private lateinit var switchNearbyHudBuildings: Switch
    private lateinit var spinnerNearbyHudMax: Spinner
    /** 벡터지도에 그릴 최신 렌더러 중립 모델(3경로 공용) */
    private var vectorRouteModel: MapRouteModel = MapRouteModel()
    private var idleRouteWaypoints: List<Waypoint> = emptyList()
    private var placeOutlinePolygons: List<MapPolygon> = emptyList()
    private lateinit var btnSaveApiKeys: Button

    private lateinit var spinnerCacheSize: Spinner
    private lateinit var btnClearCache: Button
    private lateinit var cacheSizeText: TextView
    /** v3.9: 내 차종(톨게이트 통행료 차종 — 친환경차·내연기관차·경차·화물승합) */
    private lateinit var spinnerVehicleClass: Spinner
    /** v3.9: 전면 지도 상단 배너(구간단속 남은 거리·톨게이트·도로표지판·주차장/건물 내) */
    private lateinit var navGuidanceBanner: TextView
    private lateinit var btnOverlayReportCamera: Button
    private lateinit var btnOverlayReportSpeedLimit: Button
    /** v3.9: 안경테 1회 터치와 같은 음성 제보·보정 듣기 버튼 */
    private lateinit var btnOverlayVoiceReport: Button
    /** v5.0: 신호등 정보 표시 · v5.0 확장 안내(2.5D 분기·자동 확대·터널 아치) 스위치 */
    private lateinit var switchSignalDisplay: android.widget.Switch
    private lateinit var switchV5Extras: android.widget.Switch
    /** v0.80 (TRIPLE-MAP-POS-TOGGLE-01): 하단 3분할 지도 위치(가운데↔오른쪽) 토글 */
    private lateinit var switchTripleMapRight: android.widget.Switch
    /** v0.83 (MAP-HEADING-UP-TOGGLE-01): 안내방향 위쪽 지도회전 ON/OFF (기본 ON) */
    private lateinit var switchHeadingUp: android.widget.Switch
    /** v0.92 (#1): 차량 BT 연결 시에도 안경 오디오 우선 ON/OFF (기본 ON) */
    private lateinit var switchGlassesAudioPriority: android.widget.Switch
    /** v0.84 (HUD-BATTERY-BACK-TOP-01): 배터리 위치 하단(3분할 우측 상단) ON/OFF (기본 OFF=상단) */
    private lateinit var switchBatteryBottom: android.widget.Switch
    /** v0.93 (#2 BOTTOM-ONLY-PERSPECTIVE-LANE-01): 하단 원근 3차선 자동 전환 ON/OFF (기본 ON=자동, OFF=항상 3분할) */
    private lateinit var switchPerspectiveLane: android.widget.Switch
    /** v5.6: 도착 시 자동 종료 ON/OFF 스위치(기본 ON) */
    private lateinit var switchAutoExitOnArrival: Switch
    /** v0.71 (EYE-01): 배터리 절약 + 눈 피로 방지 모드 ON/OFF 스위치(기본 ON) */
    private lateinit var switchEyeComfort: Switch
    /** v5.7: 안경 상시 대기 ON/OFF (기본 ON) */
    private lateinit var switchGlassesStandby: Switch
    /** v5.6: 도착 후 자동 종료 5초 카운트다운 배너(다이얼로그) */
    private var autoExitDialog: android.app.AlertDialog? = null

    /** v5.5 (#15629): 앱 시작 시 안경 자동 연결 ON/OFF 스위치(기본 ON) */
    private lateinit var switchAutoConnectGlasses: Switch

    // Managers
    private lateinit var wifiShareManager: WifiShareManager
    private lateinit var savedPlacesManager: SavedPlacesManager
    /** v2.19: 최근 검색 최대 10개 저장(SharedPreferences `rokid_hud_prefs`) */
    private lateinit var recentSearchesManager: RecentSearchesManager

    // State
    private var service: HudStreamingService? = null
    private var bound = false
    /** v6.4.1: 폰 SPP 서버에 실제로 붙은 안경 소켓 수(clients.size) — 0대일 때는 초록 `연결됨` 을 보이지 않는다. */
    private var glassesClients = 0
    /** 사용자가 스트리밍을 켜려 한 상태(서비스 바인드 전에도 ON 표시를 유지하기 위한 요청 값). */
    private var streaming = false
    /** v4.5: bindService() 를 호출해 결과를 기다리는 중인지 */
    private var bindingRequested = false
    /** v4.5: 스트리밍을 켠 시각(연결 타임아웃 판정용) */
    private var streamingRequestedAtMs = 0L
    /** v4.5: `길안내 시작` 을 눌러 경로 계산 응답을 기다리는 중인지 */
    private var navStartPending = false
    /** v4.5: `길안내 시작` 을 누른 시각(응답 타임아웃 판정용) */
    private var navStartRequestedAtMs = 0L
    private var searchResultsList: List<SearchResult> = emptyList()
    private var savedPlacesList: List<SavedPlace> = emptyList()
    private var selectedDest: SearchResult? = null
    private var showingSaved = false
    /** v2.19: 최근 검색 목록을 지금 보여 주는 중인지 */
    private var showingRecent = false
    private var recentSearchesList: List<RecentSearch> = emptyList()
    /** v2.16: '장소 검색해서 저장' 모드 — 다음에 탭한 검색 결과를 우리집/회사로 저장한다. */
    private var pendingHomeWorkSave: HomeWorkSlot? = null
    private var currentRouteWaypoints: List<Waypoint> = emptyList()
    private var fullRouteSteps: List<NavigationStep> = emptyList()
    private var currentRouteResult: RouteResult? = null
    /** 대중교통 여정 한 줄 요약 (예: "도보 240m → 72번 버스(5정거장) → …") */
    private var transitChain: String = ""
    /** 대중교통 경로 선택 후보 목록 (최단시간 순, 최대 5개) */
    private var transitOptions: List<TransitRouteOption> = emptyList()
    private var selectedTransitIndex: Int = 0
    /** 늦게 도착한 경로/도착정보 조회 결과를 버리기 위한 요청 번호 */
    private var transitOptionsRequestId: Int = 0
    private var transitOptionsForDest: SearchResult? = null
    /** 후보별 첫 승차 정류장/역 실시간 도착 문구 (조회 전에는 빈 문자열) */
    private var transitArrivalTexts: MutableList<String> = mutableListOf()
    private val transitArrivalViews = HashMap<Int, TextView>()
    /** 현재 위치가 아직 없어 대중교통 경로 선택을 못 불러온 상태 — 위치가 들어오면 자동으로 다시 불러온다. */
    private var transitOptionsWaitingForLocation = false
    private var travelMode: TravelMode = TravelMode.DRIVING
    private val overspeedClearHandler = Handler(Looper.getMainLooper())
    private val clearOverspeedRunnable = Runnable { navOverspeedText.visibility = View.GONE }

    private val navMapHandler = Handler(Looper.getMainLooper())
    /** v3.6: 폰 지도 Heading-Up 회전각(캔버스 회전값, 도) — 진행 방향이 항상 위로 오게 부드럽게 돈다. */
    private var navMapOrientationDeg: Double = 0.0
    /** v5.9 (3): 탄력 지도 회전 dt 계산용 — 마지막 갱신 시각(ms) */
    private var navMapLastTickMs: Long = 0L
    /** v0.76 (MYCAR-ARROW-HEADING-01): 폰 지도 내 위치 화살표 회전(도)·직전 진행 방향 유지(정차 노이즈 억제) */
    private var phoneArrowAngleDeg: Double = 0.0
    private var phoneHeadingHoldDeg: Double = 0.0
    private var phoneHeadingHoldInit: Boolean = false
    /** v0.76 (TRANSIT-MAP-ICON-01): 폰 지도 버스정류장·지하철역 마커 */
    private val transitPoiMarkers = HashMap<String, Marker>()
    /** v0.83 (MAP-SUBWAY-GOV-ICON-01): 폰 지도 주요 지점(지하철역·관공서·랜드마크) 작은 아이콘 마커 */
    private val landmarkPoiMarkers = HashMap<String, Marker>()
    /** v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): 폰 지도 주요 아파트 아이콘+축약 이름 마커 */
    private val apartmentPoiMarkers = HashMap<String, Marker>()
    /** v0.98 (#5 A3): 주변 대형 건물(5층↑) 흐린 외곽선 오버레이 + 다시 그린 기준 키 */
    private val nearbyBuildingOverlays = ArrayList<Polygon>()
    private var nearbyBuildingOverlayKey: String = ""
    /** v5.9 (3): 나침반(북쪽 표시) 회전용 뷰 */
    private var navCompass: TextView? = null
    private val navMapUpdateRunnable = object : Runnable {
        override fun run() {
            if (!::navMapView.isInitialized || !::navOverlay.isInitialized || navOverlay.visibility != View.VISIBLE) return
            try {
                val (lat, lng) = service?.getLastLocation() ?: return
                // v5.1: 아직 위치가 없으면(0,0) 지도를 바다로 옮기지 않는다 — 기본 중심을 유지.
                if (!MapDefaultCenterPolicy.isValid(lat, lng)) return
                rememberLastKnownLocation(lat, lng)
                // v3.8: 도보 안내(대중교통 도보 구간 포함)는 근접 줌 18.8, 승차·주행은 16.5로 부드럽게 전환
                // v5.0: 교차로·지하차도·IC/JC 300m 안에서는 다이내믹 줌 — 자동 확대·복귀
                val walking = isWalkingGuidanceNow()
                // v0.79 (JUNCTION-AUTO-ZOOM-01): 좌회전·우회전 교차로 진입 전에는 지도를 한층 더 당겨 보여 준다(통과 후 원래 축척 복귀)
                val zoomTarget = DynamicZoomPolicy.phoneTargetZoom(walking, service?.dynamicZoomBoost() ?: 0f, service?.junctionZoomLevel() ?: 0f, service?.speedZoomFactor() ?: 1f)
                navMapZoom = PhoneNavMapPolicy.stepZoom(navMapZoom, zoomTarget)
                navMapView.controller.setZoom(navMapZoom)
                // v0.71 (WALK-01): 도보 안내 중 폰 지도 2배 확대(차량·자전거는 1.0 유지)
                applyPhoneWalkMapScale(walking)
                navMapView.controller.setCenter(GeoPoint(lat, lng))
                // v5.9 (3): 폰 지도 Heading-Up 탄력 회전 — 지금 진행 방향이 늘 위(12시)로 오게
                //   지수 감쇠 + 최대 회전각 제한으로 부드럽게 따라간다. (v5.2 북쪽 고정 → 폐기)
                val nowMs = System.currentTimeMillis()
                val dtMs = if (navMapLastTickMs > 0L) (nowMs - navMapLastTickMs).coerceIn(50L, 500L) else 200L
                navMapLastTickMs = nowMs
                // v0.84 (HEADING-UP-OFF-ARROW-FIX-01): 지도 회전각(targetBearing)과 실제 진행 방위(realMapBearing)를 분리 —
                //   Heading-Up OFF(지도고정)일 때도 화살표는 실제 진행 방위를 유지한다(북쪽 고정 버그 수정)
                val realMapBearing = service?.mapBearingDeg() ?: 0f
                val targetBearing = if (try { HeadingUpSetting.loadCached(this@MainActivity) } catch (_: Exception) { true })
                    realMapBearing.toDouble() else 0.0
                // v0.83 (MAP-HEADING-UP-TOGGLE-01): OFF(지도고정)이면 탄력 회전으로 북쪽(0°)으로 돌아간다
                navMapOrientationDeg = com.rokid.hud.shared.guide.HeadingUpPolicy.elasticMapRotationDeg(
                    navMapOrientationDeg, targetBearing, dtMs
                )
                try { navMapView.setMapOrientation(navMapOrientationDeg.toFloat()) } catch (_: Exception) {}
                // v0.76 (MYCAR-ARROW-HEADING-01): 내 차 화살표 — 길안내 진행 방향(경로 접선)에 맞춰 회전
                val travelHeading = try {
                    val prev = if (phoneHeadingHoldInit) phoneHeadingHoldDeg else realMapBearing.toDouble()
                    service?.selfArrowHeadingDeg(targetBearing.toFloat(), prev, realMapBearing) ?: targetBearing
                } catch (_: Exception) { targetBearing }
                phoneHeadingHoldDeg = travelHeading
                phoneHeadingHoldInit = true
                phoneArrowAngleDeg = com.rokid.hud.shared.guide.MyCarArrowPolicy.arrowAngleDeg(
                    navMapOrientationDeg, travelHeading, phoneArrowAngleDeg, dtMs
                )
                // v3.8: 내 위치를 화면 가운데보다 32% 아래에 둔다 — 앞쪽 진행 경로가 넓게 보인다.
                val h = if (navMapView.height > 0) navMapView.height else 1200
                try { navMapView.setMapCenterOffset(0, PhoneNavMapPolicy.userOffsetPx(h)) } catch (_: Exception) {}
                userMarker?.let { m ->
                    m.position = GeoPoint(lat, lng)
                    // v5.9 (4): 지도 회전각과 마커 회전을 함께 맞춰 화살표가 늘 진행 방향(위)을 가리키게 한다.
                    //   osmdroid 는 마커를 `-지도회전 - 마커회전` 만큼 돌리므로 `-지도회전` 값을 넣어야 0°(위)가 된다.
                    // v0.76 (MYCAR-ARROW-HEADING-01): 길안내 진행 방향과 지도 회전의 차이만큼 화살표를 더 돌린다.
                    m.rotation = (com.rokid.hud.shared.guide.HeadingUpPolicy.markerRotationDegForMap(navMapOrientationDeg) - phoneArrowAngleDeg).toFloat()
                    // v0.77 (WALK-TRANSIT-DEMO-ICON-01 ③): 대중교통 탑승 중이면 내 위치 마커도 버스·지하철·기차 그림으로 바꿔 안내 모양 자체를 보여 준다
                    val rideKind = try { service?.transitVehicleNow().orEmpty() } catch (_: Exception) { "" }
                    if (rideKind != userMarkerTransitKind) {
                        userMarkerTransitKind = rideKind
                        m.icon = if (rideKind.isNotBlank()) buildTransitUserMarkerIcon(rideKind) else buildUserMarkerIcon()
                        m.rotation = 0f
                    }
                    m.setVisible(true)
                }
                // v0.76 (TRANSIT-MAP-ICON-01): 대중교통 지도 버스정류장·지하철역 아이콘
                updateTransitPoiMarkers()
                // v0.83 (MAP-SUBWAY-GOV-ICON-01): 지하철역·관공서·랜드마크를 작은 아이콘+이름으로
                updateLandmarkPoiMarkers()
                // v0.97 (#3): 주요 아파트 — 저줌 숨김·라벨 겹침 숨김 후 건물 픽토그램 + 축약 이름
                updateApartmentPoiMarkers()
                // v0.98 (#5 A3): 주변 대형 건물(높이·층수 있는 5층↑) 얇은 외곽선 + 이름 있는 건물 라벨
                updateNearbyBuildingOutlines()
                navMapView.invalidate()
                // v1.00 (#1): 벡터지도(3D) 모드면 같은 위치·줌·회전·진행방향 입력으로 MapLibre 카메라·오버레이를 갱신한다
                if (activeMapEngine == MapEngine.VECTOR) {
                    renderVectorNow(lat, lng, navMapZoom, navMapOrientationDeg, travelHeading, walking)
                }
            } catch (e: Exception) {
                // v5.1: 200ms 틱에서 예외가 나도 앱을 죽이지 않고 기록만 남긴다.
                recordNonFatal("navMapUpdate", e)
            }
            navMapHandler.postDelayed(this, 200L)
        }
    }
    /**
     * v5.9 (3): 지도 회전각(탄력 Heading-Up)에 맞춰 나침반(북쪽) 표시를 돌린다 — 지도가 회전해도
     * 어느 쪽이 북쪽인지 항상 알 수 있게 한다.
     */
    private val mapHeadingRunnable = object : Runnable {
        override fun run() {
            if (!::navMapView.isInitialized || !::navOverlay.isInitialized || navOverlay.visibility != View.VISIBLE) return
            try {
                navCompass?.rotation = com.rokid.hud.shared.guide.HeadingUpPolicy
                    .compassRotationDegForMap(navMapOrientationDeg).toFloat()
            } catch (_: Exception) {}
            navMapHandler.postDelayed(this, 250L)
        }
    }

    /** v3.8: 지금 도보 안내 중인가 — 도보 경로 또는 대중교통 도보 구간(가상 테스트 포함). */
    private fun isWalkingGuidanceNow(): Boolean {
        val svc = service
        if (svc != null) {
            if (svc.isDemoRunning()) return svc.demoIconModeNow() == "walking"
            return svc.isWalkingGuidance
        }
        return travelMode == TravelMode.WALKING
    }

    /**
     * 도보 안내는 다음 안내 지점까지 남은 거리를 1m 단위로 1초마다 갱신해 화면에 보여준다.
     * 대중교통 경로의 도보 구간(자동 도보 내비 전환)에서도 같은 정밀 거리 표시를 쓴다.
     */
    private val walkDistanceHandler = Handler(Looper.getMainLooper())
    private val walkDistanceRunnable = object : Runnable {
        override fun run() {
            if (!::navStatus.isInitialized || navStatus.visibility != View.VISIBLE) return
            try {
                if (isWalkingRoute()) {
                    val dist = service?.distanceToNextStep() ?: -1.0
                    if (dist >= 0.0) navDistanceText.text = formatPreciseDist(dist)
                }
                // v2.27: 안경 HUD와 같은 `고속도로` 배지를 폰 화면에도 1초마다 맞춘다.
                updateRoadClassBadge()
                // v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): 남은 시간·남은 거리 한 줄 — 안경 3분할 왼쪽 칸과 같은 문구
                updateNavRemainEtaText()
                // v3.8: 하단 콤팩트 진행 바도 1초마다 진행률을 맞춘다.
                updateNavProgressBar()
                // v3.9: 상단 배너(구간단속 남은 거리·톨게이트 요금·도로표지판·주차장/건물 내)도 1초마다 맞춘다.
                updateNavGuidanceBanner()
                // v3.6: 현재 제한속도 상태 한 줄(제보 반영 즉시 보임)
                if (::navSpeedLimitText.isInitialized) {
                    navSpeedLimitText.text = service?.speedLimitStatusLabel() ?: "제한속도 확인 중"
                }
            } catch (e: Exception) {
                recordNonFatal("walkDistanceTick", e)
            }
            walkDistanceHandler.postDelayed(this, 1000L)
        }
    }

    /** v5.1: 틱·콜백 처리 중 예외를 기록만 하고 앱은 계속 살려 둔다(원인은 CrashRecorder 에 남는다). */
    private fun recordNonFatal(label: String, e: Throwable) {
        Log.e(TAG, "$label 실패: ${e.javaClass.simpleName}: ${e.message}", e)
        try { CrashRecorder.append(applicationContext, "MainActivity.$label", e) } catch (_: Throwable) {}
    }

    /** v2.27: 고속도로 구간이면 폰 화면에 `고속도로` 배지를 띄운다(일반도로에서는 숨김). */
    private fun updateRoadClassBadge() {
        if (!::navRoadClassText.isInitialized) return
        val badge = service?.roadClassBadge().orEmpty()
        if (badge.isBlank()) {
            navRoadClassText.visibility = View.GONE
        } else {
            navRoadClassText.text = badge
            navRoadClassText.visibility = View.VISIBLE
        }
    }

    private fun startWalkDistanceTicker() {
        walkDistanceHandler.removeCallbacks(walkDistanceRunnable)
        walkDistanceHandler.postDelayed(walkDistanceRunnable, 1000L)
    }

    private fun stopWalkDistanceTicker() {
        walkDistanceHandler.removeCallbacks(walkDistanceRunnable)
    }

    /**
     * 폰 화면 상단의 위치(GPS) 상태를 2초마다 갱신한다.
     * "위치 수신 중 (정확도 12m)" / "위치 대기 중 (폰 GPS 켜짐 확인 필요)" — 실내에서 위치를 못 잡는지 바로 보인다.
     */
    /** v4.5: 스트리밍 연결 타임아웃 · `길안내 시작` 응답 타임아웃을 관리한다. */
    private val uiStateHandler = Handler(Looper.getMainLooper())
    private val streamingConnectTimeoutRunnable = Runnable {
        if (StreamingControlPolicy.shouldGiveUpConnecting(
                requested = streaming,
                bound = bound,
                elapsedMs = System.currentTimeMillis() - streamingRequestedAtMs
            )
        ) {
            streaming = false
            bindingRequested = false
            streamingRequestedAtMs = 0L
            if (::statusText.isInitialized) statusText.text = "안경 연결을 맺지 못했습니다 — 📡 버튼을 다시 눌러 주세요"
            updateStreamingUi(updateStatusLine = false)
            updateGlassesStatus()
            refreshNavStartButtonEnabled()
        }
    }
    private val navStartTimeoutRunnable = Runnable {
        if (navStartPending && NavStartPolicy.isStale(navStartRequestedAtMs, System.currentTimeMillis())) {
            navStartPending = false
            navStartRequestedAtMs = 0L
            refreshNavStartButtonEnabled()
            if (::routeInfoText.isInitialized) routeInfoText.text = NavStartPolicy.timeoutNotice()
            Toast.makeText(this, NavStartPolicy.timeoutNotice(), Toast.LENGTH_SHORT).show()
        }
    }

    private val locationStatusHandler = Handler(Looper.getMainLooper())
    private val locationStatusRunnable = object : Runnable {
        override fun run() {
            if (::locationStatusText.isInitialized) updateLocationStatusUi()
            // v4.4: 길안내 중이 아니면 메인 전면 지도를 현재 위치로 따라가게 한다
            if (::navMapView.isInitialized && ::navOverlay.isInitialized && navOverlay.visibility != View.VISIBLE) {
                centerIdleMap()
            }
            locationStatusHandler.postDelayed(this, 2000L)
        }
    }

    /** v0.71 (WALK-01): 폰 지도 화면 배율 — 도보만 2배, 차량·자전거는 1.0(기존 축척). */
    private var lastPhoneMapScale = 1f

    private fun applyPhoneWalkMapScale(walking: Boolean) {
        if (!::navMapView.isInitialized) return
        val s = PhoneNavMapPolicy.mapScale(walking)
        if (s == lastPhoneMapScale) return
        lastPhoneMapScale = s
        try {
            navMapView.pivotX = navMapView.width / 2f
            navMapView.pivotY = navMapView.height / 2f
            navMapView.scaleX = s
            navMapView.scaleY = s
        } catch (_: Exception) {}
    }

    /** v4.4: 메인 화면의 전면 지도 — 현재 위치로 확대·중심을 맞추고 내 위치 마커를 옮긴다. */
    private fun centerIdleMap() {
        val (lat, lng) = service?.getLastLocation() ?: return
        // v5.1: (0,0) 은 위치가 아니다 — 지도를 바다로 옮기지 않는다.
        if (!MapDefaultCenterPolicy.isValid(lat, lng)) return
        rememberLastKnownLocation(lat, lng)
        val target = GeoPoint(lat, lng)
        if (!idleMapCenteredOnce) {
            navMapZoom = PhoneNavMapPolicy.targetZoom(false)
            navMapView.controller.setZoom(navMapZoom)
            applyPhoneWalkMapScale(false)
            try { navMapView.setMapCenterOffset(0, 0) } catch (_: Exception) {}
            try { navMapView.setMapOrientation(0f) } catch (_: Exception) {}
            idleMapCenteredOnce = true
        }
        navMapView.controller.setCenter(target)
        userMarker?.let { m ->
            m.position = target
            m.rotation = 0f
            m.setVisible(true)
        }
        navMapView.invalidate()
        // v1.00 (#1): 유휴 화면도 벡터지도(3D)면 같은 중심·줌으로 카메라를 맞춘다
        if (activeMapEngine == MapEngine.VECTOR) {
            renderVectorNow(lat, lng, navMapZoom, 0.0, 0.0, false)
        }
    }

    /**
     * v5.1: **edge-to-edge 인셋 적용** — Android 15/16(`targetSdk 36`)은 앱 화면을 시스템 바 뒤까지
     * 그리게 강제한다. 상태바·내비게이션 바·컷아웃·키보드 인셋만큼 콘텐츠 패딩을 줘서
     * 헤더(`Balni 내비`·`📡 스트리밍`·`⚙️`)와 설정 뒤로가기·하단 시트·길안내 바가 가리지 않게 한다.
     */
    private fun applyEdgeToEdge() {
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val root = findViewById<View>(R.id.rootLayout)
            WindowCompat.getInsetsController(window, root).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
                val bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
                val p = EdgeToEdgePolicy.padding(
                    statusBarsTop = bars.top,
                    navigationBarsBottom = bars.bottom,
                    left = bars.left,
                    right = bars.right,
                    imeBottom = ime.bottom
                )
                // 지도(navMapView)는 시스템 바 뒤까지 꽉 차게 두고, 콘텐츠 오버레이만 안쪽으로 들인다.
                mainRoot.setPadding(p.left, p.top, p.right, p.bottom)
                settingsOverlay.setPadding(p.left, p.top, p.right, p.bottom)
                navOverlay.setPadding(p.left, p.top, p.right, p.bottom)
                windowInsets
            }
            ViewCompat.requestApplyInsets(root)
        } catch (e: Exception) {
            Log.w(TAG, "edge-to-edge 인셋 적용 실패: ${e.message}")
        }
    }

    /**
     * v5.1: 위치를 아직 받지 못했을 때 지도 중심 — 마지막 유효 위치 → 저장된 집 → 저장된 회사 →
     * 인천광역시청(공개 좌표). 개인 주소는 코드에 하드코딩하지 않는다.
     */
    private fun defaultMapCenter(): Pair<Double, Double> {
        val prefs = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
        val savedLat = prefs.getString(KEY_LAST_KNOWN_LAT, null)?.toDoubleOrNull()
        val savedLng = prefs.getString(KEY_LAST_KNOWN_LNG, null)?.toDoubleOrNull()
        val home = try { HomeWorkPlaces.load(this, HomeWorkSlot.HOME) } catch (_: Exception) { null }
        val work = try { HomeWorkPlaces.load(this, HomeWorkSlot.WORK) } catch (_: Exception) { null }
        return MapDefaultCenterPolicy.pick(
            if (savedLat != null && savedLng != null) savedLat to savedLng else null,
            home?.let { it.lat to it.lng },
            work?.let { it.lat to it.lng }
        )
    }

    /** v5.1: 마지막 유효 위치를 기기에 저장(약 20m 움직일 때만) — 다음 실행 때 지도가 바다가 아닌 곳에서 시작한다. */
    private fun rememberLastKnownLocation(lat: Double, lng: Double) {
        if (!MapDefaultCenterPolicy.isValid(lat, lng)) return
        if (lastSavedLat.isFinite() &&
            kotlin.math.abs(lat - lastSavedLat) < 0.0002 && kotlin.math.abs(lng - lastSavedLng) < 0.0002
        ) return
        lastSavedLat = lat
        lastSavedLng = lng
        try {
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                .putString(KEY_LAST_KNOWN_LAT, lat.toString())
                .putString(KEY_LAST_KNOWN_LNG, lng.toString())
                .apply()
        } catch (_: Exception) {}
    }

    private fun startLocationStatusTicker() {
        locationStatusHandler.removeCallbacks(locationStatusRunnable)
        locationStatusHandler.post(locationStatusRunnable)
    }

    private fun stopLocationStatusTicker() {
        locationStatusHandler.removeCallbacks(locationStatusRunnable)
    }

    private fun updateLocationStatusUi() {
        val svc = service
        // v6.4.1: 실시간 안경 소켓 수를 서비스에서 읽어 하단 `안경전송 N대 · 연결 단계` 를 항상 갱신
        if (svc != null) glassesClients = svc.connectedClientCount.coerceAtLeast(0)
        updateLinkStageUi()
        if (svc == null) {
            locationStatusText.text = if (streaming) "위치 대기 중 (서비스 연결 중…)" else "위치 대기 중 (스트리밍 OFF · 위쪽 📡 버튼)"
            locationStatusText.setTextColor(0xFFFFB74D.toInt())
            locationStatusDot.setBackgroundResource(R.drawable.bg_status_dot_disconnected)
            return
        }
        locationStatusText.text = svc.locationStatusLabel()
        val good = svc.gpsQuality() == HudStreamingService.GpsQuality.GOOD
        locationStatusText.setTextColor(if (good) 0xFF66BB6A.toInt() else 0xFFFFB74D.toInt())
        locationStatusDot.setBackgroundResource(
            if (good) R.drawable.bg_status_dot_connected else R.drawable.bg_status_dot_disconnected
        )
        // 위치를 기다리던 대중교통 경로 선택: 위치가 들어오면 자동으로 다시 불러온다.
        if (transitOptionsWaitingForLocation && svc.hasLocationFix && selectedDest != null &&
            travelMode == TravelMode.TRANSIT && navStatus.visibility != View.VISIBLE) {
            transitOptionsWaitingForLocation = false
            loadTransitOptions()
        }
    }

    /**
     * 대중교통 여정 사슬 요약을 경로 카드(시작 전)와 실시간 안내 카드(내비 중) 상단에 보여준다.
     * 차량·도보 경로에서는 숨긴다.
     */
    private fun updateTransitChain(result: RouteResult) {
        val chain = if (TravelMode.fromKey(result.mode) == TravelMode.TRANSIT) {
            SummaryBuilder.buildTransitChainSummary(result.steps)
        } else ""
        transitChain = chain
        if (chain.isBlank()) {
            routeChainText.visibility = View.GONE
            navChainText.visibility = View.GONE
            return
        }
        routeChainText.text = "\uD83D\uDE8C $chain"
        routeChainText.visibility = View.VISIBLE
        navChainText.text = chain
        navChainText.visibility = View.VISIBLE
    }

    private fun clearTransitChain() {
        transitChain = ""
        routeChainText.visibility = View.GONE
        navChainText.visibility = View.GONE
    }

    // ── 대중교통 경로 선택 (다중 경로 후보 + 첫 승차 정류장 실시간 도착) ──────

    /** 경로 선택 목록과 진행 중인 비동기 조회를 모두 초기화한다. */
    private fun resetTransitOptionsUi() {
        transitOptionsRequestId++
        transitOptions = emptyList()
        selectedTransitIndex = 0
        transitOptionsForDest = null
        transitOptionsWaitingForLocation = false
        transitArrivalTexts = mutableListOf()
        transitArrivalViews.clear()
        if (::transitOptionsContainer.isInitialized) {
            transitOptionsList.removeAllViews()
            if (::transitFilterRow.isInitialized) transitFilterRow.removeAllViews()
            transitOptionsContainer.visibility = View.GONE
        }
    }

    /**
     * v5.3 (#2): 대중교통 필터 칩(`전체` · `최단시간` · `최소환승` · `버스만` · `지하철만`) — 개수 포함.
     * 칩을 누르면 [transitFilter] 를 바꾸고 같은 목록을 다시 그린다.
     */
    private fun renderTransitFilterChips(density: Float) {
        transitFilterRow.removeAllViews()
        for (f in TransitFilter.entries) {
            val active = f == transitFilter
            val count = V53TransitOptionPolicy.countFor(transitOptions, f)
            val chip = TextView(this).apply {
                text = "${f.labelKo} $count"
                textSize = 12.5f
                setTypeface(typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(if (active) 0xFFFFFFFF.toInt() else 0xFFCFD8DC.toInt())
                val bg = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = 18 * density
                    setColor(if (active) 0xFF00E676.toInt() else 0xFF22272D.toInt())
                }
                background = bg
                setTextColor(if (active) 0xFF04140B.toInt() else 0xFFB0BEC5.toInt())
                setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (6 * density).toInt() }
                isClickable = true
                isFocusable = true
            }
            chip.setOnClickListener {
                if (transitFilter != f) {
                    transitFilter = f
                    // v0.74 (TRANSIT-FILTER-01): 필터가 바꾸면 그 필터의 첫 후보를 선택하고 목록·상단 버튼 시간까지 맞춘다.
                    val first = V53TransitOptionPolicy.apply(transitOptions, f).firstOrNull()
                    if (first != null) {
                        val idx = transitOptions.indexOfFirst { it === first }
                        if (idx >= 0) selectedTransitIndex = idx
                    }
                    // 칩 뷰를 재생성하는 도중이라 현재 클릭의 터치 처리가 끝난 뒤 다시 그린다
                    // v0.82 (#5 TRANSIT-SUBWAY-ONLY-FILTER-01): 지하철만(1)·버스만(2) 필터는 ODsay searchPathType 으로 서버 재검색.
                    //   서버 검색이 실패하거나 비면 기존 후보를 그대로 두고 로컬 필터로 보여 준다(폴백).
                    val pathType = OdsayTransitClient.pathTypeForFilter(f)
                    if (pathType != 0) {
                        reloadTransitOptionsForFilter(pathType)
                    } else {
                        transitFilterRow.post {
                            renderTransitOptions()
                            applySelectedTransitOption()
                        }
                    }
                }
            }
            transitFilterRow.addView(chip)
        }
    }

    /**
     * v5.3 (#2·#9): 대중교통 경로 후보를 네이버지도식 카드로 보여 준다 —
     * **맨 위에 총 소요시간을 가장 크게**, 그 아래 `출발-도착 시각 · 요금` + 구간별 배지·시간·요금.
     */
    /**
     * v0.82 (#5 TRANSIT-SUBWAY-ONLY-FILTER-01): **지하철만(1)·버스만(2) 필터 서버 재검색** —
     * ODsay 공식 `searchPathType` 으로 다시 찾는다. 실패하거나 결과가 비면 기존 후보를 그대로 두고 로컬 필터로 폴백한다.
     */
    private fun reloadTransitOptionsForFilter(pathType: Int) {
        val dest = selectedDest ?: return
        val origin = currentOriginPoint()
        val lat = origin?.first ?: 0.0
        val lng = origin?.second ?: 0.0
        if (lat == 0.0 && lng == 0.0) {
            transitFilterRow.post { renderTransitOptions(); applySelectedTransitOption() }
            return
        }
        // v0.83 (TRANSIT-FILTER-ARRIVAL-REQID-01): 요청 번호·목적지 고정 — 도착 조회 중 고정·빠른 필터 전환 경합 방지
        transitOptionsRequestId++
        val reqId = transitOptionsRequestId
        transitOptionsForDest = dest
        Thread {
            try {
                val options = RoutingEngine.getTransitRoutes(applicationContext, lat, lng, dest.lat, dest.lng, pathType)
                runOnUiThread {
                    if (reqId != transitOptionsRequestId) return@runOnUiThread
                    if (selectedDest != dest || transitOptionsForDest != dest || travelMode != TravelMode.TRANSIT || navStatus.visibility == View.VISIBLE) return@runOnUiThread
                    if (options.isNotEmpty()) {
                        transitOptions = options
                        transitArrivalTexts = MutableList(options.size) { "" }
                        selectedTransitIndex = 0
                        options.firstOrNull()?.let { modeEstimateSec[TravelMode.TRANSIT] = it.durationSec }
                        applyModeChipLabels()
                    }
                    renderTransitOptions()
                    applySelectedTransitOption()
                    // v0.83: 필터 재검색 결과의 첫 승차 정류장 실시간 도착도 같은 요청 번호로 조회
                    if (options.isNotEmpty()) fetchTransitArrivals(reqId, options)
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (reqId != transitOptionsRequestId) return@runOnUiThread
                    renderTransitOptions()
                    applySelectedTransitOption()
                }
            }
        }.start()
    }

    private fun loadTransitOptions() {
        val dest = selectedDest ?: return
        if (navStatus.visibility == View.VISIBLE) return
        // v5.3: `출발`로 고른 출발지가 있으면 그 좌표를 기준으로 검색한다(없으면 현재 위치).
        val origin = currentOriginPoint()
        val lat = origin?.first ?: 0.0
        val lng = origin?.second ?: 0.0
        transitOptionsRequestId++
        val reqId = transitOptionsRequestId
        transitOptions = emptyList()
        selectedTransitIndex = 0
        transitOptionsForDest = dest
        transitArrivalTexts = mutableListOf()
        transitArrivalViews.clear()
        transitOptionsList.removeAllViews()
        transitOptionsContainer.visibility = View.VISIBLE
        transitOptionsTitle.text = "대중교통 경로 선택 — 경로 찾는 중..."
        routeInfoText.text = "대중교통 경로를 찾는 중..."
        clearTransitChain()
        if (lat == 0.0 && lng == 0.0) {
            // 아직 위치가 없으면 안내 시작 시 서비스가 현재 위치로 최단 경로를 계산한다.
            transitOptionsWaitingForLocation = true
            transitOptionsContainer.visibility = View.GONE
            routeInfoText.text = "대중교통 · 현재 위치 확인 중... 안내 시작을 누르면 최단 경로로 안내합니다"
            return
        }
        transitOptionsWaitingForLocation = false
        Thread {
            try {
                // v0.82 (#5): 지금 선택된 필터가 지하철만·버스만이면 ODsay searchPathType 으로 서버 검색
                val options = RoutingEngine.getTransitRoutes(
                    applicationContext, lat, lng, dest.lat, dest.lng,
                    OdsayTransitClient.pathTypeForFilter(transitFilter)
                )
                runOnUiThread {
                    if (reqId != transitOptionsRequestId) return@runOnUiThread
                    if (selectedDest != dest || travelMode != TravelMode.TRANSIT || navStatus.visibility == View.VISIBLE) return@runOnUiThread
                    transitOptions = options
                    selectedTransitIndex = 0 // ⚡ 최단시간 후보를 기본 선택
                    transitArrivalTexts = MutableList(options.size) { "" }
                    // v0.74 (TRANSIT-FILTER-01): 상단 대중교통 버튼 시간을 지금 보여 주는 목록의 최단 후보와 맞춘다
                    //   (별도 추정 호출의 다른 응답으로 25분↔발표 카드 27분이 어긋나던 문제)
                    options.firstOrNull()?.let { modeEstimateSec[TravelMode.TRANSIT] = it.durationSec }
                    applyModeChipLabels()
                    renderTransitOptions()
                    applySelectedTransitOption()
                    fetchTransitArrivals(reqId, options)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (reqId != transitOptionsRequestId) return@runOnUiThread
                    transitOptionsContainer.visibility = View.GONE
                    routeInfoText.text = e.message ?: "대중교통 경로를 찾지 못했습니다"
                }
            }
        }.start()
    }

    private fun renderTransitOptions() {
        transitOptionsList.removeAllViews()
        transitArrivalViews.clear()
        if (transitOptions.isEmpty()) {
            transitOptionsContainer.visibility = View.GONE
            return
        }
        transitOptionsContainer.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        renderTransitFilterChips(density)
        val cards = V53TransitOptionPolicy.cards(transitOptions, transitFilter)
        transitOptionsTitle.text = if (cards.isEmpty()) "대중교통 경로" else "대중교통 경로 ${cards.size}개 · 총 소요시간 순"
        // v0.74 (PHONE-UI-01): 경로 카드 제목 — 지난 모의주행 문구(`🧪 모의주행 · 도보`)가 남지 않게
        //   지금 모드에 맞는 제목으로 맞춘다(대중교통 목록 표시 중에는 목적지 이름).
        updateRouteCardTitle()
        if (cards.isEmpty()) {
            val empty = TextView(this).apply {
                text = V53TransitOptionPolicy.emptyMessage(transitFilter)
                setTextColor(0xFF9E9E9E.toInt())
                textSize = 13f
                setPadding(0, (10 * density).toInt(), 0, (12 * density).toInt())
            }
            transitOptionsList.addView(empty)
            return
        }
        for (card in cards) {
            val optIdx = transitOptions.indexOfFirst { it === card.option }.let { if (it < 0) transitOptions.indexOf(card.option) else it }
            val selected = optIdx == selectedTransitIndex
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
                setBackgroundResource(if (selected) R.drawable.bg_card_accent else R.drawable.bg_card)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * density).toInt() }
                isClickable = true
                isFocusable = true
            }
            // 1) 뱃지 줄 — `최단시간 · 최소환승` (선택 시 ✓)
            val badge = TextView(this).apply {
                text = (if (selected) "✓ " else "") + card.badgeLine
                setTextColor(0xFF64B5F6.toInt())
                textSize = 12.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            // 2) 맨 위 큰 총 소요시간 — `2시간 52분`
            val headline = TextView(this).apply {
                text = card.headline
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 30f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, (2 * density).toInt(), 0, 0)
            }
            row.addView(badge)
            row.addView(headline)
            // 3) 출발-도착 시각 · 요금
            if (card.scheduleLine.isNotBlank()) {
                row.addView(TextView(this).apply {
                    text = card.scheduleLine
                    setTextColor(0xFFB0BEC5.toInt())
                    textSize = 13f
                    setPadding(0, (1 * density).toInt(), 0, (4 * density).toInt())
                })
            }
            // 4) 구간별 — 노선 배지 · 승차→하차 · 시간 · 요금
            for (seg in card.segments) {
                val line = TextView(this).apply {
                    text = seg.line()
                    setTextColor(if (seg.kind == "ride") 0xFFE0E0E0.toInt() else 0xFF9E9E9E.toInt())
                    textSize = 12.5f
                    setPadding(0, (1 * density).toInt(), 0, (1 * density).toInt())
                }
                row.addView(line)
            }
            // 5) 첫 승차 정류장/역 실시간 도착 시간 — 조회 결과가 오는 대로 갱신된다.
            if (optIdx >= 0) {
                val arrivalText = transitArrivalTexts.getOrNull(optIdx).orEmpty()
                val arrival = TextView(this).apply {
                    text = arrivalText.ifBlank { "\u23F1 승차 정류장 도착 정보 조회 중..." }
                    setTextColor(0xFF81C784.toInt())
                    textSize = 12.5f
                    setPadding(0, (4 * density).toInt(), 0, 0)
                }
                transitArrivalViews[optIdx] = arrival
                row.addView(arrival)
            }
            row.setOnClickListener { onTransitOptionTapped(optIdx) }
            transitOptionsList.addView(row)
        }
    }

    /** 후보를 탭하면 그 경로를 선택 상태로 바꾸고 경로 카드(요약·여정 사슬)에 바로 미리 보여 준다. */
    private fun onTransitOptionTapped(index: Int) {
        if (index !in transitOptions.indices) return
        selectedTransitIndex = index
        renderTransitOptions()
        applySelectedTransitOption()
    }

    /** 현재 선택된 후보의 요약·여정 사슬을 경로 카드에 보여 준다. */
    private fun applySelectedTransitOption() {
        val opt = transitOptions.getOrNull(selectedTransitIndex) ?: return
        // v2.12: 폰에서 경로를 고르면 진행 중인 음성 목적지 듣기/재시도 루프를 바로 멈춘다.
        service?.cancelVoicePrompt()
        // v5.3 (#2·#9): 카드 맨 위 큰 총 소요시간을 경로 줄에도 먼저 보여 준다.
        val card = V53TransitOptionPolicy.card(opt)
        routeInfoText.text = "선택한 경로: ${card.badgeLine} · ${card.headline}" +
            (if (card.scheduleLine.isNotBlank()) " · ${card.scheduleLine}" else "")
        updateTransitChain(opt.result)
        // v0.74 (TRANSIT-FILTER-01): 상단 이동수단 버튼의 소요시간을 선택한 경로 카드와 같은 값으로 맞춘다
        modeEstimateSec[TravelMode.TRANSIT] = opt.durationSec
        applyModeChipLabels()
    }

    // ── v5.3 (#9·#11): 차량 경로 옵션 비교 카드 — 실시간 추천 · 무료우선 · 큰길 ───────

    /** 차량 경로 옵션 카드와 지도 경로 미리보기를 지운다. */
    private fun clearDrivingOptions() {
        drivingOptionsRequestId++
        drivingOptions = emptyList()
        drivingOptionCards = emptyList()
        selectedDrivingOptionIndex = 0
        drivingOptionsForDest = null
        if (::routeOptionList.isInitialized) {
            routeOptionList.removeAllViews()
            routeOptionScroll.visibility = View.GONE
        }
        clearIdleRouteOverlay()
    }

    /** v5.3 (#11): 차량 경로 후보를 받아 비교 카드로 그린다. */
    private fun loadDrivingOptions(dest: SearchResult) {
        if (navStatus.visibility == View.VISIBLE) return
        val origin = currentOriginPoint()
        if (origin == null) {
            routeInfoText.text = "차량 경로 · 현재 위치 확인 중... 안내 시작을 누르면 경로를 계산합니다"
            return
        }
        drivingOptionsRequestId++
        val reqId = drivingOptionsRequestId
        drivingOptionsForDest = dest
        drivingOptions = emptyList()
        drivingOptionCards = emptyList()
        routeOptionList.removeAllViews()
        routeOptionScroll.visibility = View.GONE
        routeInfoText.text = "차량 경로 옵션을 찾는 중..."
        val via = if (customOrigin == null) selectedWaypoints.map { Waypoint(it.lat, it.lng) } else emptyList()
        val (oLat, oLng) = origin
        Thread {
            try {
                val list = RoutingEngine.getDrivingOptions(applicationContext, oLat, oLng, dest.lat, dest.lng, via)
                runOnUiThread {
                    if (reqId != drivingOptionsRequestId) return@runOnUiThread
                    if (selectedDest != dest || travelMode != TravelMode.DRIVING || navStatus.visibility == View.VISIBLE) return@runOnUiThread
                    drivingOptions = list
                    // v0.98 (#3): 차종 감면 반영 총 통행료 표시를 위해 차종을 넘긴다
                    val veh = try { VehicleClassStore.load(applicationContext) } catch (_: Exception) { VehicleClass.DEFAULT }
                    drivingOptionCards = V53RouteOptionsPolicy.buildCards(list, System.currentTimeMillis(), veh)
                    selectedDrivingOptionIndex = 0
                    renderDrivingOptions()
                    applySelectedDrivingOption()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (reqId != drivingOptionsRequestId) return@runOnUiThread
                    routeOptionScroll.visibility = View.GONE
                    routeInfoText.text = e.message ?: "차량 경로를 찾지 못했습니다"
                }
            }
        }.start()
    }

    /** v5.3 (#9·#11): 가로 스크롤 카드 — 맨 위 제목/배지 · 큰 소요시간 · 거리·통행료 · 비교 줄. */
    private fun renderDrivingOptions() {
        routeOptionList.removeAllViews()
        if (drivingOptionCards.isEmpty()) {
            routeOptionScroll.visibility = View.GONE
            return
        }
        updateRouteCardTitle()
        routeOptionScroll.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        val base = drivingOptionCards.firstOrNull()
        drivingOptionCards.forEachIndexed { idx, card ->
            val selected = idx == selectedDrivingOptionIndex
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = 12 * density
                    setColor(if (selected) 0xFF12261A.toInt() else 0xFF1E1E1E.toInt())
                    setStroke((if (selected) 2 else 1) * density.toInt(), if (selected) 0xFF00E676.toInt() else 0xFF333333.toInt())
                }
                layoutParams = LinearLayout.LayoutParams(
                    (150 * density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (8 * density).toInt() }
                isClickable = true
                isFocusable = true
            }
            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            titleRow.addView(TextView(this).apply {
                text = card.title
                setTextColor(if (selected) 0xFF69F0AE.toInt() else 0xFFB0BEC5.toInt())
                textSize = 12.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (card.badge.isNotBlank()) {
                titleRow.addView(TextView(this).apply {
                    text = card.badge
                    setTextColor(0xFF0D47A1.toInt())
                    textSize = 10.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 6 * density; setColor(0xFFBBDEFB.toInt())
                    }
                    setPadding((5 * density).toInt(), (1 * density).toInt(), (5 * density).toInt(), (1 * density).toInt())
                })
            }
            box.addView(titleRow)
            // 큰 소요시간 — 가장 먼저, 가장 크게
            box.addView(TextView(this).apply {
                text = card.headline
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 24f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, (4 * density).toInt(), 0, 0)
            })
            box.addView(TextView(this).apply {
                text = card.detailLine
                setTextColor(0xFFCFD8DC.toInt())
                textSize = 12f
                setPadding(0, (2 * density).toInt(), 0, 0)
            })
            // v0.98 (#3): 차종 감면·출처 반영 통행료(`무료` / `통행료 ○,○○○원 (경로 요금|예상)`) 상시 표시
            box.addView(TextView(this).apply {
                text = card.tollText
                setTextColor(if (card.tollText.startsWith("무료")) 0xFF69F0AE.toInt() else 0xFFFFCC80.toInt())
                textSize = 11.5f
                setPadding(0, (1 * density).toInt(), 0, 0)
            })
            // v0.98 (#3): 목적지까지 거리(`목적지까지 124.0km`) 상시 표시
            box.addView(TextView(this).apply {
                text = card.destLine
                setTextColor(0xFF90A4AE.toInt())
                textSize = 11.5f
                setPadding(0, (1 * density).toInt(), 0, 0)
            })
            // 도착 예정 시각(알면)
            val arrival = V53RouteOptionsPolicy.arrivalText(System.currentTimeMillis(), card.durationSec)
            if (arrival.isNotBlank()) {
                box.addView(TextView(this).apply {
                    text = arrival
                    setTextColor(0xFF90A4AE.toInt())
                    textSize = 11.5f
                    setPadding(0, (1 * density).toInt(), 0, 0)
                })
            }
            // 비교 줄 — 기준(실시간 추천) 대비 `비교 +1시간 3분 · +18km`
            if (card.compareLine.isNotBlank()) {
                box.addView(TextView(this).apply {
                    text = card.compareLine
                    setTextColor(0xFFB0BEC5.toInt())
                    textSize = 11.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 6 * density; setColor(0xFF263238.toInt())
                    }
                    setPadding((6 * density).toInt(), (2 * density).toInt(), (6 * density).toInt(), (2 * density).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (5 * density).toInt() }
                })
            }
            box.setOnClickListener {
                if (idx in drivingOptionCards.indices) {
                    selectedDrivingOptionIndex = idx
                    renderDrivingOptions()
                    applySelectedDrivingOption()
                }
            }
            routeOptionList.addView(box)
        }
        // 기준 카드가 아닌 카드에 `기준` 힌트는 넣지 않는다(비교 줄이 이미 기준 대비를 말한다).
        if (base != null && base.compareLine.isBlank()) {
            // 기준 카드임을 테두리 색으로만 알린다.
        }
    }

    /** 선택한 카드의 요약을 경로 줄에 보여 주고, 지도에 그 경로를 하이라이트한다. */
    private fun applySelectedDrivingOption() {
        val card = drivingOptionCards.getOrNull(selectedDrivingOptionIndex) ?: return
        service?.cancelVoicePrompt()
        routeInfoText.text = "선택한 경로: ${card.title} · ${card.headline} · ${card.detailLine}" +
            (if (card.tollText.isNotBlank()) " · ${card.tollText}" else "") +
            (if (card.destLine.isNotBlank()) " · ${card.destLine}" else "") +
            (if (card.compareLine.isNotBlank()) " · ${card.compareLine}" else "")
        drawIdleRouteOnMap(card.result)
    }

    /** v5.3 (#11): 안내 전 메인 지도에 선택한 차량 경로선을 그린다(강조). */
    private fun drawIdleRouteOnMap(result: RouteResult) {
        try {
            if (!::navMapView.isInitialized) return
            clearIdleRouteOverlay()
            val pts = result.waypoints.map { GeoPoint(it.latitude, it.longitude) }
            if (pts.size < 2) return
            val line = Polyline(navMapView).apply {
                setPoints(pts)
                outlinePaint.color = 0xFF2F80ED.toInt()
                outlinePaint.strokeWidth = 12f
                outlinePaint.isAntiAlias = true
                // v0.97 (#1): 경로선 꾸임을 둥글게 — 날카로운 모서리 대신 부드러운 둥근 곡선
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
            }
            navMapView.overlays.add(line)
            idleRouteOverlays = listOf(line)
            // v1.00 (#1): 벡터지도(3D)에도 같은 선택 경로선을 그린다(3경로 패리티)
            idleRouteWaypoints = result.waypoints
            pushVectorModel()
            navMapView.invalidate()
        } catch (e: Exception) {
            recordNonFatal("drawIdleRouteOnMap", e)
        }
    }

    private fun clearIdleRouteOverlay() {
        try {
            if (::navMapView.isInitialized && idleRouteOverlays.isNotEmpty()) {
                navMapView.overlays.removeAll(idleRouteOverlays)
                navMapView.invalidate()
            }
        } catch (_: Exception) {
        }
        idleRouteOverlays = emptyList()
        idleRouteWaypoints = emptyList()
        pushVectorModel()
    }

    /**
     * 후보마다 첫 승차 정류장/역의 실시간 도착 시간을 비동기로 조회한다.
     * 응답이 오는 대로 해당 줄을 갱신해, 사용자가 더 빨리 오는 노선을 골라 탈 수 있게 한다.
     */
    private fun fetchTransitArrivals(reqId: Int, options: List<TransitRouteOption>) {
        val keys = RouteApiSettings.load(applicationContext)
        options.forEachIndexed { idx, opt ->
            Thread {
                val text = firstBoardingArrivalLine(opt, keys)
                runOnUiThread {
                    if (reqId != transitOptionsRequestId) return@runOnUiThread
                    if (idx !in transitOptions.indices) return@runOnUiThread
                    if (transitArrivalTexts.size > idx) transitArrivalTexts[idx] = text
                    transitArrivalViews[idx]?.text = text
                }
            }.start()
        }
    }

    /**
     * 첫 승차 정류장/역 실시간 도착 한 줄.
     * 예: "🟢 72번 버스 · 3분 후 도착 (2정거장 전)", "🚇 1호선 · 4분 후 도착 · 성수행",
     * 도착정보가 없으면 "🚇 1호선 · 도착정보 없음 · 예정 14:05".
     */
    private fun firstBoardingArrivalLine(opt: TransitRouteOption, keys: RouteApiKeys): String {
        val ride = opt.firstRide ?: return "\uD83D\uDEB6 대중교통 승차 구간이 없는 경로입니다"
        val type = ride.transitType.uppercase()
        val isBus = type == "BUS" || type == "EXPRESSBUS"
        val isSubway = type == "SUBWAY" || type == "RAIL" || type == "TRAIN"
        val live = try {
            when {
                isBus && keys.hasDataGoKr ->
                    PublicTransitArrivalClient.busArrival(ride.locationLat, ride.locationLng, ride.transitLine, keys.dataGoKrKey)
                isSubway && keys.hasSeoulSubway ->
                    PublicTransitArrivalClient.subwayArrival(ride.boardStop, ride.transitLine, keys.seoulSubwayKey)
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "첫 승차 정류장 도착 조회 실패: ${e.message}")
            null
        }
        val icon = if (isBus) "\uD83D\uDFE2" else "\uD83D\uDE87"
        val label = SummaryBuilder.rideLabel(ride)
        return if (!live.isNullOrBlank()) {
            val tidy = live.replace("실시간 ", "").replace("약 ", "").trim()
            "$icon $label · $tidy"
        } else {
            val planned = ride.departTime.takeIf { it.isNotBlank() }?.let { " · 예정 $it" } ?: ""
            "$icon $label · 도착정보 없음$planned"
        }
    }

    /**
     * 현재 안내가 도보 스타일인지 — 도보 경로이거나, 대중교통 경로의 도보 구간(자동 도보 내비)이면 true.
     * (음성으로 시작한 경우에도 결과 경로 기준으로 판단)
     */
    private fun isWalkingRoute(): Boolean {
        if (service?.isWalkingGuidance == true) return true
        val mode = currentRouteResult?.mode
        return if (mode != null) TravelMode.fromKey(mode) == TravelMode.WALKING
        else travelMode == TravelMode.WALKING
    }

    private fun isRideStep(step: NavigationStep): Boolean {
        val t = step.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }

    /**
     * 도보 스텝(걷는 구간)인가 — 도보 경로 전체, 또는 대중교통 경로 안의 WALK 구간.
     * v2.21 부터 이런 스텝은 도보 전용 음성 안내([onWalkAnnouncement])가 맡는다.
     */
    private fun isWalkStep(step: NavigationStep): Boolean {
        if (isWalkingRoute()) return true
        return step.transitType.equals("WALK", true)
    }

    /** 현재 안내 문구 + 출도착 시각 + 회전 지점 상점/건물 + 차선 안내 */
    private fun stepDisplayText(step: NavigationStep): String = buildString {
        append(step.instruction)
        if (step.departTime.isNotBlank() || step.arriveTime.isNotBlank()) {
            append("\n").append(step.departTime).append(" 출발 → ").append(step.arriveTime).append(" 도착")
        }
        if (step.realtime.isNotBlank()) append("\n").append(step.realtime)
        if (step.landmark.isNotBlank()) append("\n\uD83D\uDCCD ").append(step.landmark).append(" 앞")
        val lanes = laneGuideText(step.lanes, step.maneuver)
        if (lanes.isNotBlank()) append("\n").append(lanes)
    }

    private fun laneArrow(direction: String): String = when (direction) {
        "left" -> "\u21B0"
        "slight_left" -> "\u2196"
        "sharp_left" -> "\u2199"
        "right" -> "\u21B1"
        "slight_right" -> "\u2197"
        "sharp_right" -> "\u2198"
        "uturn" -> "\u21BA"
        else -> "\u2191"
    }

    /** 예: "차선: [1차로 ↰] [2차로 ↰↑] [3차로 ↑] · 1·2차로 좌회전 가능" */
    private fun laneGuideText(lanes: List<LaneInfo>, maneuver: String): String {
        if (lanes.isEmpty()) return ""
        val cells = lanes.mapIndexed { i, lane ->
            val arrows = lane.directions.joinToString("") { laneArrow(it) }
            "[${i + 1}차로 $arrows]"
        }
        val validLanes = lanes.mapIndexedNotNull { i, lane -> if (lane.valid) i + 1 else null }
        val cellsWithValidity = lanes.mapIndexed { i, lane ->
            if (lane.valid) cells[i] else cells[i].replace('[', '(').replace(']', ')')
        }
        val label = when {
            maneuver.contains("uturn", true) -> "U턴"
            maneuver.contains("left", true) -> "좌회전"
            maneuver.contains("right", true) -> "우회전"
            else -> "진행"
        }
        return buildString {
            append("차선: ").append(cellsWithValidity.joinToString(" "))
            if (validLanes.isNotEmpty() && validLanes.size < lanes.size) {
                append(" · ").append(validLanes.joinToString("·")).append("차로 ").append(label).append(" 가능")
            }
        }
    }

    private val connection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as HudStreamingService.LocalBinder).getService()
            bound = true
            bindingRequested = false
            streaming = true
            streamingRequestedAtMs = 0L
            uiStateHandler.removeCallbacks(streamingConnectTimeoutRunnable)
            service?.uiCallback = navCallback
            // v6.4.1: 서버만 켜졌고 안경이 아직 없으면 0대 — 칩은 `⏳ 안경 대기 (0대)`
            glassesClients = service?.connectedClientCount ?: 0
            sendCurrentSettings()
            updateStreamingUi()
            updateGlassesStatus()
            updateLinkStageUi()
            updateCacheSizeText()
            updateLocationStatusUi()
            refreshNavStartButtonEnabled()
            // v2.25: 안경 스트리밍을 켜지 않은 상태에서 `내비안내 테스트` 를 먼저 눌렀다면 연결 직후 시작한다.
            if (pendingDemoStart) {
                pendingDemoStart = false
                onDemoTestClicked()
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null; bound = false; bindingRequested = false; streaming = false
            streamingRequestedAtMs = 0L
            glassesClients = 0
            uiStateHandler.removeCallbacks(streamingConnectTimeoutRunnable)
            clearNavStartPending()
            updateStreamingUi()
            updateGlassesStatus()
            updateLinkStageUi()
            refreshNavStartButtonEnabled()
        }
    }

    private val navCallback: NavigationCallback = object : NavigationCallback {
        override fun onRouteCalculated(result: RouteResult) {
            runOnUiThread {
                try {
                    currentRouteResult = result
                    currentRouteWaypoints = result.waypoints
                    fullRouteSteps = result.steps
                    val mode = TravelMode.fromKey(result.mode)
                    val farePart = if (result.fareWon > 0) " · 총 요금 ${formatWon(result.fareWon)}" else ""
                    // v0.98 (#3): 차량 안내 요약에 통행료(`무료`/`통행료 ○,○○○원 (경로 요금|예상)`)와 목적지까지 거리 상시 표시
                    val tollPart = if (mode == TravelMode.DRIVING) {
                        val veh = try { VehicleClassStore.load(applicationContext) } catch (_: Exception) { VehicleClass.DEFAULT }
                        val ts = V53RouteOptionsPolicy.routeTollSummary(result, "", veh)
                        " · ${ts.text} · ${V53RouteOptionsPolicy.destDistanceLine(result.totalDistance)}"
                    } else ""
                    routeInfoText.text = "${mode.labelKo} · ${formatDist(result.totalDistance)} · ${formatTime(result.totalDuration)}$farePart$tollPart"
                    showNavStatus()
                    updateNavMap()
                    updateFullStepsList()
                    updateSummaryUi(result)
                    updateTransitChain(result)
                    speakRouteSummary(result)
                    navTransitText.visibility = View.GONE
                    transitOptionsContainer.visibility = View.GONE
                    lastTransitProgressInfo = ""
                    updateNavProgressBar()
                    startWalkDistanceTicker()
                } catch (e: Exception) {
                    // v5.1: 경로 결과 화면 갱신 중 예외로 앱이 죽지 않게 기록만 남기고 넘어간다.
                    Log.e(TAG, "onRouteCalculated 화면 갱신 실패", e)
                    try { CrashRecorder.append(applicationContext, "MainActivity.onRouteCalculated", e) } catch (_: Throwable) {}
                }
            }
        }
        override fun onVoiceReportDuck() {
            // v0.75 (VOICE-DUCK-01): 원터치 음성 제보 직전 — 읽고 있는 안내 TTS 를 즉시 끊는다
            runOnUiThread {
                try { btAudioRouter.stopSpeech() } catch (_: Exception) {}
            }
        }
        override fun onStepChanged(step: NavigationStep) {
            runOnUiThread {
                navInstructionText.text = stepDisplayText(step)
                navDistanceText.text = if (isWalkingRoute()) "" else formatDist(step.distance)
                if (!isRideStep(step)) {
                    navTransitText.text = ""
                    navTransitText.visibility = View.GONE
                    lastTransitProgressInfo = ""
                }
                updateNavProgressBar()
                // v2.24: 차량 안내는 스텝이 바뀔 때가 아니라 **남은 거리 구간**마다 읽는다
                // (StepVoiceTracker 가 >800m·500·300·100·임박 다섯 번). 여기서 읽으면 거꾸로 된
                // "우회전, 1.2킬로미터 후" 와 중복되므로 스텝 전환 읽기를 없앴다(화면 문구만 갱신).
            }
        }

        /** 회전 지점 랜드마크·차선 정보가 뒤늦게 확인됨 — 같은 스텝 문구만 조용히 갱신한다. */
        override fun onStepLandmark(step: NavigationStep) {
            runOnUiThread {
                navInstructionText.text = stepDisplayText(step)
            }
        }
        /** 대중교통 도보 구간이 실제 보행자 턴바이턴 스텝으로 펼쳐짐 — 지도 경로선·스텝 목록만 갱신 */
        override fun onRouteRefined(result: RouteResult) {
            runOnUiThread {
                currentRouteResult = result
                currentRouteWaypoints = result.waypoints
                fullRouteSteps = result.steps
                updateNavMap()
                updateFullStepsList()
                updateTransitChain(result)
                updateNavProgressBar()
            }
        }
        override fun onNavigationError(message: String) {
            runOnUiThread {
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                clearNavStartPending()
                routeInfoText.text = message
                hideNavUi()
            }
        }
        /** v3.6: 도착 안내 문구 — 집/회사는 `집에/회사에 도착하였습니다.` */
        override fun onArrivalSpeech(text: String) {
            runOnUiThread { pendingArrivalSpeech = text.ifBlank { GuidanceVoice.ARRIVAL_TEXT } }
        }
        override fun onArrived() {
            runOnUiThread {
                // v2.24: 도착하면 안내를 자동 종료한다 — 서비스가 4초 뒤 stopNavigation(false)로
                //        안경·폰 상태를 정리하고 onNavigationStopped()가 온다. 그때 대중교통 목록을
                //        다시 띄우지 않도록 도착 표시를 남긴다.
                arrivedCleanupPending = true
                stopWalkDistanceTicker()
                // v3.6: 자주 검색·도착하는 곳 이력에 도착 기록(집·회사 저장 제안용)
                selectedDest?.let { d ->
                    try { PlaceFrequencyPrefs.get(this@MainActivity).recordArrival(d.displayName, d.lat, d.lng) } catch (_: Exception) {}
                }
                val arrivalText = pendingArrivalSpeech
                pendingArrivalSpeech = GuidanceVoice.ARRIVAL_TEXT
                navInstructionText.text = arrivalText
                navDistanceText.text = ""
                updateNavProgressBar()
                navTransitText.text = ""
                navTransitText.visibility = View.GONE
                navOverspeedText.visibility = View.GONE
                // v3.6: 도착 안내 — `도착하였습니다.`(집·회사는 전용 문구) 이어서 `안내를 종료합니다.`를 읽는다
                //        (종료 문장은 onGuidanceAnnouncement 로 큐에 이어 붙는다).
                if (getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) {
                    // v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 도착 안내 전용 발화 id(`arrival_voice`) — 항상 FLUSH
                    btAudioRouter.speakArrivalAnnouncement(arrivalText)
                }
                Toast.makeText(this@MainActivity, arrivalText, Toast.LENGTH_SHORT).show()
                refreshHomeWorkShortcuts()
            }
        }
        override fun onRerouting() {
            runOnUiThread {
                navInstructionText.text = "경로를 다시 계산하는 중..."
                navDistanceText.text = ""
            }
        }

        /**
         * v2.21: 도보 음성 안내 — 폰이 만든 문장("직진 80미터 후 우회전입니다", "지금 좌회전하세요")을 읽는다.
         * 사용자가 TTS를 꺼 두었으면 아무것도 하지 않는다.
         */
        override fun onWalkAnnouncement(text: String) {
            runOnUiThread {
                if (text.isBlank()) return@runOnUiThread
                if (!getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) return@runOnUiThread
                btAudioRouter.speakWalkAnnouncement(text)
            }
        }
        /**
         * v2.24: 차량 단계별 음성 안내 — `약 1.2킬로미터 앞, 만수사거리 방면 우회전입니다.`
         * 이미 다듬어진 문장을 그대로 읽는다(폰 설정의 음성 안내가 꺼져 있으면 읽지 않는다).
         */
        override fun onStepVoiceAnnouncement(text: String) {
            runOnUiThread {
                if (text.isBlank()) return@runOnUiThread
                if (!getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) {
                    Log.i(TAG, "voice step skipped — PREF_TTS OFF")
                    return@runOnUiThread
                }
                btAudioRouter.speakDrivingAnnouncement(text)
                // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 발화 직후 음성 파이프라인 상태를 남긴다(무음 원인 추적)
                Log.i(TAG, "voice step -> ${btAudioRouter.voiceHealthLine()}")
            }
        }
        /**
         * v2.23: 길안내 시작·종료 음성 안내 — "길안내를 시작하겠습니다." / "길안내를 마칩니다.".
         * 폰 설정의 음성 안내가 꺼져 있으면 읽지 않는다.
         */
        override fun onGuidanceAnnouncement(text: String) {
            runOnUiThread {
                if (text.isBlank()) return@runOnUiThread
                if (!getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) return@runOnUiThread
                // 도착 안내("목적지에 도착하였습니다.")를 끊지 않도록 종료 안내는 그 뒤에 이어 읽는다.
                // v0.95 (#11): 도착 종료 문구는 전용 발화 id(`guidance_notice_arrival_end_`)로 읽어, 도착 안내 완료와 구분한다.
                if (text == GuidanceVoice.ARRIVAL_END_TEXT) {
                    btAudioRouter.speakArrivalEndNotice(text, appendAfterCurrent = true)
                } else {
                    val append = text == GuidanceVoice.END_TEXT
                    btAudioRouter.speakGuidanceNotice(text, appendAfterCurrent = append)
                }
            }
        }
        /**
         * v2.25: 가상 체험이 시작됐다 — 폰 화면을 안내 상태로 바꾸고 버튼을 `[테스트 중지]` 로.
         *  현재 선택한 이동 수단(차량/대중교통/도보)의 시나리가 그대로 재생된다.
         */
        override fun onDemoStarted(modeKey: String) {
            runOnUiThread {
                // v3.6: 실제 길안내 음성·큐를 완전히 멈춘 뒤 가상 테스트만 재생한다(겹침 금지).
                btAudioRouter.stopSpeech()
                // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 모의주행도 새 음성 세션으로 초기화
                try { btAudioRouter.onNavigationSessionStart() } catch (_: Exception) {}
                demoRunning = true
                updateDemoButton()
                btnOverlayDemoStop?.visibility = View.VISIBLE
                btnNavOverlayStop?.visibility = View.GONE
                val mode = TravelMode.fromKey(modeKey)
                travelMode = mode
                // v0.74 (PHONE-UI-01): 카드 제목을 지금 모드(`🧪 모의주행 · 대중교통` 등)에 맞춘다
                updateRouteCardTitle()
                routeInfoText.text = "실제 GPS 이동 없이 안내를 체험합니다"
                navInstructionText.text = "${mode.labelKo} 모의주행을 준비합니다..."
                navDistanceText.text = ""
                // 폰 지도에 가상 경로선을 그린다(체험 위치는 서비스가 재생기 좌표로 돌려준다).
                currentRouteWaypoints = service?.demoRouteWaypoints().orEmpty()
                currentRouteResult = service?.demoRouteResult()
                showNavStatus()
                updateNavMap()
                updateNavProgressBar()
                Toast.makeText(
                    this@MainActivity,
                    "🧪 ${mode.labelKo} 모의주행을 시작합니다 (약 20~30초)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        /** v2.25: 가상 체험 음성 — 실제 길안내와 같은 목소리·설정으로 읽는다. */
        override fun onDemoVoice(text: String) {
            runOnUiThread {
                if (text.isBlank()) return@runOnUiThread
                statusText.text = text
                if (!getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) return@runOnUiThread
                // v3.4: "길안내를 시작하겠습니다." 로 시작하는 음성(바로 뒤에 도보 승차 안내가 이어 붙은 문장 포함)은
                //       안내 시작 음성(notice)으로 읽는다 — 다음 구간 음성이 TTS QUEUE_FLUSH 로 끊지 않고
                //       읽는 동안 들어오는 음성은 QUEUE_ADD 로 이어 읽힌다.
                if (GuidanceAudioPolicy.demoVoiceAsNotice(text)) {
                    btAudioRouter.speakGuidanceNotice(text)
                } else if (GuidanceAudioPolicy.isTransitArrivalVoice(text)) {
                    // v3.5: 실시간 도착 예정 안내는 앞 안내를 끊지 않고 QUEUE_ADD 로 이어 읽는다.
                    btAudioRouter.speakTransitArrival(text)
                } else if (GuidanceAudioPolicy.isAutoBoardingVoice(text)) {
                    // v3.7: 자동 승차 확인 안내도 앞 안내를 끊지 않고 QUEUE_ADD 로 이어 읽는다.
                    btAudioRouter.speakTransit(text)
                } else {
                    btAudioRouter.speakDrivingAnnouncement(text)
                }
            }
        }

        /** v2.21: 안경 연결 수 변화 — 연결되면 안경 버전·업데이트 상태를 다시 읽는다. */
        override fun onGlassesLinkChanged(connectedCount: Int) {
            runOnUiThread {
                // v6.4.1: 실시간 안경 소켓 수 반영 — 칩·상태줄·하단 `안경전송 N대` 갱신
                glassesClients = connectedCount.coerceAtLeast(0)
                // v0.92 (#1): 안경 연동 중이면 차량 BT 가 붙어도 안경 오디오·SPP 를 우선 보호한다
                try { btAudioRouter.setGlassesSessionActive(connectedCount > 0) } catch (_: Exception) {}
                updateStreamingUi(updateStatusLine = false)
                updateGlassesStatus()
                updateLinkStageUi()
                refreshGlassesVersionText()
                if (connectedCount > 0) pollUpdateStatus()
            }
        }

        /** v2.21: 안경이 알려 준 앱 버전 */
        override fun onGlassesVersion(versionCode: Int, versionName: String) {
            runOnUiThread { refreshGlassesVersionText() }
        }

        /** 대중교통 승차 중 현재 정류장/역 · 하차까지 남은 정거장 (음성 안내는 정류장당 1회) */
        override fun onTransitProgress(info: String, announcement: String?) {
            runOnUiThread {
                lastTransitProgressInfo = if (info.isBlank()) "" else info
                if (info.isBlank()) {
                    navTransitText.text = ""
                    navTransitText.visibility = View.GONE
                } else {
                    navTransitText.text = "\uD83D\uDE8F $info"
                    navTransitText.visibility = View.VISIBLE
                }
                updateNavProgressBar()
                if (!announcement.isNullOrBlank() &&
                    getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)
                ) {
                    btAudioRouter.speakTransit(announcement)
                }
            }
        }

        /** v3.5: 대중교통 실시간 도착 정보 — 폰 화면에 같은 한 줄을 보여 주고, 도착 직후 1회 음성으로 알린다. */
        override fun onTransitArrival(hudText: String, speech: String?) {
            runOnUiThread {
                if (hudText.isNotBlank()) {
                    statusText.text = "🕑 실시간 도착: $hudText"
                }
                if (!speech.isNullOrBlank() &&
                    getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)
                ) {
                    // 앞서 읽던 정류장 도착·승차 안내를 끊지 않도록 QUEUE_ADD 로 이어 읽는다.
                    btAudioRouter.speakTransitArrival(speech)
                }
            }
        }
        /** v4.5: 스트리밍 서비스가 시간 초과 등으로 스스로 종료됨 — 화면 상태를 OFF 로 되돌린다. */
        override fun onStreamingServiceStopped() {
            runOnUiThread {
                streaming = false
                streamingRequestedAtMs = 0L
                bindingRequested = false
                uiStateHandler.removeCallbacks(streamingConnectTimeoutRunnable)
                if (bound) {
                    try { unbindService(connection) } catch (_: Exception) {}
                    bound = false
                }
                service = null
                resetNavUi()
                updateStreamingUi(updateStatusLine = false)
                updateGlassesStatus()
                refreshNavStartButtonEnabled()
            }
        }

        // ── v5.6: 도착 후 자동 종료 — 5초 유예 카운트다운 배너(토스트·다이얼로그) → 폰 앱 종료 ──
        override fun onAutoExitCountdown(message: String) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                try { Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show() } catch (_: Exception) {}
                showAutoExitCountdownDialog(message)
            }
        }

        override fun onAutoExitTick(remainingSec: Int) {
            if (remainingSec <= 0) return
            runOnUiThread {
                try {
                    autoExitDialog?.setMessage(AutoExitOnArrivalPolicy.bannerText(remainingSec))
                } catch (_: Exception) {}
            }
        }

        override fun onAutoExitCancelled() {
            runOnUiThread {
                try { autoExitDialog?.dismiss() } catch (_: Exception) {}
                autoExitDialog = null
                try { Toast.makeText(this@MainActivity, "자동 종료를 취소했습니다", Toast.LENGTH_SHORT).show() } catch (_: Exception) {}
            }
        }

        /** v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착 종료 시퀀스가 음성을 다 읽을 시간을 계산할 수 있게 TTS 설정을 알려 준다 */
        override fun isTtsEnabledForExit(): Boolean =
            getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)

        override fun onAutoExitFinished() {
            runOnUiThread {
                try { autoExitDialog?.dismiss() } catch (_: Exception) {}
                autoExitDialog = null
                try { Toast.makeText(this@MainActivity, "도착 후 자동 종료했습니다", Toast.LENGTH_SHORT).show() } catch (_: Exception) {}
                try { btAudioRouter.release() } catch (_: Exception) {}
                try { finishAndRemoveTask() } catch (_: Exception) { finish() }
            }
        }

        /** 음성 "경로 취소" 등으로 서비스 쪽 내비게이션이 중단됨 — 폰 화면도 초기화한다. */
        override fun onNavigationStopped() {
            runOnUiThread {
                if (demoRunning) {
                    demoRunning = false
                    updateDemoButton()
                }
                resetNavUi()
                updateRouteCardTitle()
                // v2.24: 목적지 도착으로 끝난 안내면 대중교통 목록을 다시 띄우지 않는다(도착 화면 유지).
                val arrived = arrivedCleanupPending
                arrivedCleanupPending = false
                // v3.4: 가상 테스트 시작·새 목적지 선택으로 먼저 끝낸 안내면 목록을 다시 부르지 않는다.
                val suppressed = suppressNextTransitReload
                suppressNextTransitReload = false
                // 중지 버튼·음성 취소로 끝낸 대중교통 안내면 경로 선택 목록을 다시 보여 준다.
                if (!arrived && !suppressed && selectedDest != null && travelMode == TravelMode.TRANSIT) loadTransitOptions()
            }
        }
        override fun onOverspeed(speedKmh: Int, limitKmh: Int) {
            runOnUiThread { onOverspeedWarning(speedKmh, limitKmh) }
        }
        /** v4.6: 약 600m 단속구간 사전 예고(TMAP 벤치마킹) — 길안내 음성 ON 이면 `과속 시 경고음만` 설정과 무관하게 읽는다. */
        override fun onSpeedCameraAdvance(text: String) {
            runOnUiThread {
                if (text.isBlank()) return@runOnUiThread
                if (!getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) return@runOnUiThread
                // v0.81 (CAM-PASS-STOP-ALL-ALERT-01): 카메라 경고 전용 발화로 읽는다 — 통과 시 이것만 즉시 중단
                btAudioRouter.speakCameraAlert(text)
            }
        }

        /** 전방 과속 단속 카메라 접근 — 카메라당 1회 TTS 안내. v2.22: 이동식(제보) 카메라는 문구를 구분한다. */
        override fun onSpeedCameraAlert(distanceM: Int, limitKmh: Int, isMobile: Boolean) {
            runOnUiThread {
                // v2.14: '경고음만' 설정이면 카메라 접근 TTS 안내 없이 서비스가 울리는 경고음만 남긴다.
                val chimeOnly = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
                    .getBoolean(PREF_OVERSPEED_CHIME_ONLY, true)
                if (!chimeOnly && getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) {
                    val rounded = ((distanceM + 25) / 50 * 50).coerceAtLeast(50)
                    val speech = buildString {
                        if (isMobile) append("전방 ${rounded}미터 이동식 단속 카메라 제보가 있습니다.")
                        else append("전방 ${rounded}미터 과속 단속 카메라가 있습니다.")
                        if (limitKmh > 0) append(" 제한속도 ${limitKmh}킬로미터입니다.")
                    }
                    // v0.81 (CAM-PASS-STOP-ALL-ALERT-01): 카메라 경고 전용 발화 — 통과하면 재생 중이어도 즉시 중단한다
                    btAudioRouter.speakCameraAlert(speech)
                }
            }
        }

        /** v0.81 (CAM-PASS-STOP-ALL-ALERT-01): 단속카메라 통과 — 재생·대기 중인 카메라 경고 TTS 즉시 중단 */
        override fun onCameraAlertCleared() {
            runOnUiThread {
                try { btAudioRouter.stopCameraAlertSpeech() } catch (_: Exception) {}
            }
        }

        /** v2.22: 어린이보호구역 진입 전 경고 — TTS 설정이 켜져 있을 때만 읽는다. */
        override fun onSchoolZoneAlert(distanceM: Int, name: String, inZone: Boolean) {
            runOnUiThread {
                if (!getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) return@runOnUiThread
                val speech = if (inZone) "어린이보호구역입니다. 시속 30킬로미터 이하로 서행하세요."
                else {
                    val dist = if (distanceM >= 1000) "${distanceM / 1000}킬로미터" else "${(distanceM / 10) * 10}미터"
                    "$dist 앞 어린이보호구역, 서행하세요."
                }
                btAudioRouter.speakAlert(speech)
            }
        }

        /** v2.22: 2시간 연속 주행 휴식 알림 */
        override fun onRestReminder(text: String) {
            runOnUiThread {
                statusText.text = text
                Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show()
                if (getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) btAudioRouter.speakAlert(text)
            }
        }

        /** v2.22: 도착 전 주차장 안내 */
        override fun onArrivalParking(text: String) {
            runOnUiThread {
                statusText.text = text
                if (getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) btAudioRouter.speakAlert(text)
            }
        }

        /** v2.22: 이동식 카메라 제보 결과 — v0.72: 누른 버튼에 "제보됨 ✓" 색·문구 확인 + 햅틱 */
        override fun onMobileCameraReported(text: String, ok: Boolean) {
            runOnUiThread {
                flashReportButton(pendingCameraReportButton, ok, if (ok) "제보됨 ✓" else "제보 실패", 1800L)
                Toast.makeText(this@MainActivity, text, Toast.LENGTH_SHORT).show()
                refreshMobileCameraText()
            }
        }

        /** v3.6: 제한속도 제보 결과 — v0.72: 누른 버튼에 "제보됨 ✓" 색·문구 확인 + 햅틱 */
        override fun onSpeedLimitReported(text: String, ok: Boolean) {
            runOnUiThread {
                flashReportButton(pendingSpeedReportButton, ok, if (ok) "제보됨 ✓" else "제보 실패", 1800L)
                Toast.makeText(this@MainActivity, text, Toast.LENGTH_SHORT).show()
                navSpeedLimitText.text = service?.speedLimitStatusLabel() ?: ""
            }
        }

        /** v3.6: 경로 방식 안내 — 자주 가는 경로 이력이 없을 때 등 */
        override fun onRoutePreferenceNotice(text: String) {
            runOnUiThread {
                if (text.isNotBlank()) Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show()
            }
        }

        /** v2.22: 경유지 변경 — 폰 화면 경유지 칩을 다시 그린다. */
        override fun onWaypointsChanged(count: Int, addedLabel: String) {
            runOnUiThread {
                renderWaypointChips()
                if (addedLabel.isNotBlank()) {
                    Toast.makeText(this@MainActivity, "경유지 추가: ${addedLabel.substringBefore(",")}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        /** v2.22: 안경 배터리 잔량 보고 */
        override fun onGlassesBattery(batteryPct: Int) {
            runOnUiThread {
                glassesBatteryPct = batteryPct
                updateGlassesStatus()
                headerBatteryText?.text = if (batteryPct in 0..100) "🔋 ${batteryPct}%" else "🔋 --%"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // v5.9 (3): Heading-Up 탄력 회전 시 북쪽을 가리키는 나침반 뷰
        navCompass = findViewById(R.id.navCompass)

        savedPlacesManager = SavedPlacesManager(this)
        recentSearchesManager = RecentSearchesManager(this)
        btAudioRouter = BluetoothAudioRouter(applicationContext)
        btAudioRouter.init()
        // v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 발화 완료(onDone)를 서비스에 넘겨 도착 종료 유예를 실제 발화 기준으로
        btAudioRouter.onUtteranceFinished = { id -> try { service?.onTtsUtteranceFinished(id) } catch (_: Exception) {} }
        // v0.92 (#1): 차량 BT 가 붙으면 안경 SPP 세션을 유지한 채 캐시 상태(경로·안내)를 즉시 재전송
        btAudioRouter.onCarBtConnected = { try { service?.onCarBtConnected() } catch (_: Exception) {} }
        // v6.3 N-P1-01: 폰 TTS 준비가 끝나면 phoneTtsActive 를 다시 알려 안경 자체 TTS 폴백을 맞춘다
        btAudioRouter.onTtsReadyChanged = { ready ->
            runOnUiThread { if (ready) try { sendCurrentSettings() } catch (_: Exception) {} }
        }

        bindViews()
        applyEdgeToEdge()
        // v6.0 R7-01: Android 16(API 36)은 onBackPressed() 대신 OnBackPressedDispatcher 를 쓴다 —
        // 설정 뒤로가기(하위 설정 → ⚙️ 드롭다운 복귀)가 기기 버전과 무관하게 동작하도록 콜백을 등록한다.
        val backCb = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                settingsBackPressed()
            }
        }
        backCallback = backCb
        onBackPressedDispatcher.addCallback(this, backCb)
        setupWifiManager()
        setupListeners()
        updateGlassesStatus()
        updateCrashSummary()
        updateLocationStatusUi()
        refreshHomeWorkShortcuts()
        refreshRecentButton()
        // v5.5 (#15629): 앱 실행 시 안경 내비 앱 자동 연결 (세션당 1회 · 설정 ON 기본)
        maybeAutoConnectGlassesOnStart()
    }

    private fun bindViews() {
        mainRoot = findViewById(R.id.mainRoot)
        mainScroll = findViewById(R.id.mainScroll)
        mainScroll?.visibility = mainRoot.visibility
        btnSettings = findViewById(R.id.btnSettings)
        settingsOverlay = findViewById(R.id.settingsOverlay)
        settingsScroll = findViewById(R.id.settingsScroll)
        btnSettingsBack = findViewById(R.id.btnSettingsBack)
        panelDetail = findViewById(R.id.panelDetail)
        panelApi = findViewById(R.id.panelApi)
        panelUpdate = findViewById(R.id.panelUpdate)
        panelSupport = findViewById(R.id.panelSupport)
        tabDetail = findViewById(R.id.tabDetail)
        tabApi = findViewById(R.id.tabApi)
        tabUpdate = findViewById(R.id.tabUpdate)
        tabSupport = findViewById(R.id.tabSupport)
        btnEditHomeWork = findViewById(R.id.btnEditHomeWork)
        btnReportHistory = findViewById(R.id.btnReportHistory)
        btnCrashLog = findViewById(R.id.btnCrashLog)
        crashSummaryText = findViewById(R.id.crashSummaryText)
        btnStart = findViewById(R.id.btnStart)
        streamingStatusText = findViewById(R.id.streamingStatusText)
        locationStatusDot = findViewById(R.id.locationStatusDot)
        locationStatusText = findViewById(R.id.locationStatusText)
        glassesStatusDot = findViewById(R.id.glassesStatusDot)
        glassesStatusText = findViewById(R.id.glassesStatusText)
        btnScanGlasses = findViewById(R.id.btnScanGlasses)
        btnUpdateGlassesApp = findViewById(R.id.btnUpdateGlassesApp)
        statusText = findViewById(R.id.statusText)
        linkStageText = findViewById(R.id.linkStageText)

        searchInput = findViewById(R.id.searchInput)
        searchStatusText = findViewById(R.id.searchStatusText)
        btnSearch = findViewById(R.id.btnSearch)
        btnShowSaved = findViewById(R.id.btnShowSaved)
        btnShowRecent = findViewById(R.id.btnShowRecent)
        cardHomeShortcut = findViewById(R.id.cardHomeShortcut)
        homeShortcutTitle = findViewById(R.id.homeShortcutTitle)
        homeShortcutSubtitle = findViewById(R.id.homeShortcutSubtitle)
        cardWorkShortcut = findViewById(R.id.cardWorkShortcut)
        workShortcutTitle = findViewById(R.id.workShortcutTitle)
        workShortcutSubtitle = findViewById(R.id.workShortcutSubtitle)
        searchResults = findViewById(R.id.searchResults)
        routeCard = findViewById(R.id.routeCard)
        routeDestText = findViewById(R.id.routeDestText)
        routeInfoText = findViewById(R.id.routeInfoText)
        routeChainText = findViewById(R.id.routeChainText)
        transitOptionsContainer = findViewById(R.id.transitOptionsContainer)
        transitOptionsTitle = findViewById(R.id.transitOptionsTitle)
        transitOptionsList = findViewById(R.id.transitOptionsList)
        btnNavigate = findViewById(R.id.btnNavigate)
        // v5.5 (#15629): 앱 시작 시 안경 자동 연결 ON/OFF 스위치
        switchAutoConnectGlasses = findViewById(R.id.switchAutoConnectGlasses)
        btnSavePlace = findViewById(R.id.btnSavePlace)
        btnDemoTest = findViewById(R.id.btnDemoTest)
        btnPrefRecommended = findViewById(R.id.btnPrefRecommended)
        btnPrefFrequent = findViewById(R.id.btnPrefFrequent)
        switchRouteLearn = findViewById(R.id.switchRouteLearn)
        btnClearRouteLearn = findViewById(R.id.btnClearRouteLearn)
        routeLearnStatusText = findViewById(R.id.routeLearnStatusText)
        btnSaveHome = findViewById(R.id.btnSaveHome)
        btnSaveWork = findViewById(R.id.btnSaveWork)

        navStatus = findViewById(R.id.navStatus)
        navRemainEtaText = findViewById(R.id.navRemainEtaText)
        navMapView = findViewById(R.id.navMapView)
        // v6.0 R7-05: 앱 내 지도에 OSM(ODbL)·CARTO(CC BY-SA) 출처 표기
        try { navMapView.overlays.add(org.osmdroid.views.overlay.CopyrightOverlay(this)) } catch (_: Exception) {}
        navChainText = findViewById(R.id.navChainText)
        navInstructionText = findViewById(R.id.navInstructionText)
        navDistanceText = findViewById(R.id.navDistanceText)
        navRoadClassText = findViewById(R.id.navRoadClassText)
        navSpeedLimitText = findViewById(R.id.navSpeedLimitText)
        btnReportSpeedLimit = findViewById(R.id.btnReportSpeedLimit)
        navTransitText = findViewById(R.id.navTransitText)
        navFullStepsPanel = findViewById(R.id.navFullStepsPanel)
        navFullStepsList = findViewById(R.id.navFullStepsList)
        switchShowFullRouteSteps = findViewById(R.id.switchShowFullRouteSteps)
        btnStopNav = findViewById(R.id.btnStopNav)
        navOverspeedText = findViewById(R.id.navOverspeedText)
        navSummaryPanel = findViewById(R.id.navSummaryPanel)
        navSummaryText = findViewById(R.id.navSummaryText)
        // v3.8: 전면 지도 내비 오버레이 — 상단 안내 바 · 하단 콤팩트 진행 바
        navOverlay = findViewById(R.id.navOverlay)
        navBottomBar = findViewById(R.id.navBottomBar)
        navProgressLabel = findViewById(R.id.navProgressLabel)
        navProgressDetail = findViewById(R.id.navProgressDetail)
        navProgressBarView = findViewById(R.id.navProgressBarView)
        btnNavOverlayStop = findViewById(R.id.btnNavOverlayStop)
        btnNavOverlayStop.setOnClickListener { stopNavigation() }
        // v3.9: 전면 지도 상단 배너 + 지도 위 제보 버튼(기존 다이얼로그·저장 로직 그대로 연결)
        navGuidanceBanner = findViewById(R.id.navGuidanceBanner)
        navLaneBranchView = findViewById(R.id.navLaneBranchView)
        navTunnelPortal = findViewById(R.id.navTunnelPortal)
        btnOverlayReportCamera = findViewById(R.id.btnOverlayReportCamera)
        btnOverlayReportSpeedLimit = findViewById(R.id.btnOverlayReportSpeedLimit)
        btnOverlayVoiceReport = findViewById(R.id.btnOverlayVoiceReport)
        btnOverlayReportCamera.setOnClickListener { v ->
            haptic(v)
            pendingCameraReportButton = v as? Button
            showReportMobileCameraDialog()
        }
        btnOverlayReportSpeedLimit.setOnClickListener { v ->
            haptic(v)
            pendingSpeedReportButton = v as? Button
            showReportSpeedLimitDialog()
        }
        btnOverlayVoiceReport.setOnClickListener { v -> startVoiceFieldReportFromUi(v as? Button) }
        // v5.2 (#1): 모의주행 중지 버튼 — 모의주행 중에만 보인다
        btnOverlayDemoStop = findViewById(R.id.btnOverlayDemoStop)
        btnOverlayDemoStop?.setOnClickListener {
            try { service?.stopNavigationDemo(announce = true) } catch (_: Exception) {}
            demoRunning = false
            updateDemoButton()
            Toast.makeText(this, "모의주행을 중지했습니다", Toast.LENGTH_SHORT).show()
        }
        travelModeGroup = findViewById(R.id.travelModeGroup)
        radioModeDriving = findViewById(R.id.radioModeDriving)
        radioModeWalking = findViewById(R.id.radioModeWalking)
        radioModeTransit = findViewById(R.id.radioModeTransit)
        radioModeBicycle = findViewById(R.id.radioModeBicycle)
        // v5.3: 네이버 내비 UX 벤치마킹 UI 요소들
        originText = findViewById(R.id.originText)
        routeOptionScroll = findViewById(R.id.routeOptionScroll)
        routeOptionList = findViewById(R.id.routeOptionList)
        transitFilterScroll = findViewById(R.id.transitFilterScroll)
        transitFilterRow = findViewById(R.id.transitFilterRow)
        v53PlaceSheet = findViewById(R.id.v53PlaceSheet)
        placeSheetTitle = findViewById(R.id.placeSheetTitle)
        placeSheetSubtitle = findViewById(R.id.placeSheetSubtitle)
        placeSheetAddress = findViewById(R.id.placeSheetAddress)
        btnPlaceOrigin = findViewById(R.id.btnPlaceOrigin)
        btnPlaceDestination = findViewById(R.id.btnPlaceDestination)
        btnPlaceDemo = findViewById(R.id.btnPlaceDemo)
        btnPlaceShare = findViewById(R.id.btnPlaceShare)
        btnPlaceClose = findViewById(R.id.btnPlaceClose)
        btnOverlayDetour = findViewById(R.id.btnOverlayDetour)
        btnOverlayEtaShare = findViewById(R.id.btnOverlayEtaShare)
        btnOverlayPause = findViewById(R.id.btnOverlayPause)
        btnV63Settings = findViewById(R.id.btnV63Settings)
        initNavMap()

        // v5.2 (#5): 마일·피트 스위치는 레이아웃에서 삭제됨(항상 km/m)
        headerBatteryText = findViewById(R.id.headerBatteryText)
        switchRoadReportShare = findViewById(R.id.switchRoadReportShare)
        etRoadReportRelayUrl = findViewById(R.id.etRoadReportRelayUrl)
        roadReportQueueText = findViewById(R.id.roadReportQueueText)
        btnSaveRoadReportSettings = findViewById(R.id.btnSaveRoadReportSettings)
        switchTts = findViewById(R.id.switchTts)
        updateStatusText = findViewById(R.id.updateStatusText)
        glassesVersionText = findViewById(R.id.glassesVersionText)
        btnUpdateCheck = findViewById(R.id.btnUpdateCheck)
        btnGlassesFirmware = findViewById(R.id.btnGlassesFirmware)
        switchAutoGlassesUpdate = findViewById(R.id.switchAutoGlassesUpdate)
        switchMiniMap = findViewById(R.id.switchMiniMap)
        miniMapStyleGroup = findViewById(R.id.miniMapStyleGroup)
        radioStrip = findViewById(R.id.radioStrip)
        radioSplit = findViewById(R.id.radioSplit)
        radioTriple = findViewById(R.id.radioTriple)
        switchWifiShare = findViewById(R.id.switchWifiShare)
        wifiShareStatus = findViewById(R.id.wifiShareStatus)
        wifiInfoCard = findViewById(R.id.wifiInfoCard)
        wifiSsidText = findViewById(R.id.wifiSsidText)
        wifiPassText = findViewById(R.id.wifiPassText)
        wifiClientsText = findViewById(R.id.wifiClientsText)
        hotspotSsidInput = findViewById(R.id.hotspotSsidInput)
        hotspotPassInput = findViewById(R.id.hotspotPassInput)
        btnSendHotspotToGlasses = findViewById(R.id.btnSendHotspotToGlasses)
        switchTts.isChecked = getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)
        // v5.2 (#5): 마일·피트 설정 삭제 — 항상 km/m (기존 저장값은 무시)
        switchUnits?.isChecked = false
        // v3.0: 하단 3분할 AR HUD 가 기본 — 업그레이드 첫 실행에서 한 번만 기본값(하단 모드 + 3분할)으로 맞춘다.
        val miniPrefs = getPreferences(MODE_PRIVATE)
        if (!miniPrefs.getBoolean(PREF_V3_DEFAULT_APPLIED, false)) {
            miniPrefs.edit()
                .putBoolean(PREF_MINI_MAP, true)
                .putString(PREF_MINI_MAP_STYLE, MINI_MAP_STYLE_DEFAULT)
                .putBoolean(PREF_V3_DEFAULT_APPLIED, true)
                .apply()
        }
        // v5.0: 신호등 정보 표시 스위치(기본 ON) — OFF 면 신호 배지·조회를 숨긴다.
        switchSignalDisplay = findViewById(R.id.switchSignalDisplay)
        switchSignalDisplay.isChecked = try { SignalDisplaySetting.load(this) } catch (_: Exception) { SignalDisplaySetting.DEFAULT_ON }
        switchSignalDisplay.setOnCheckedChangeListener { _, checked ->
            try { SignalDisplaySetting.save(this, checked) } catch (_: Exception) {}
            sendCurrentSettings()
        }
        // v5.0: 확장 안내(2.5D 분기·자동 확대·터널 아치) 스위치(기본 ON) — OFF 면 v4.6 화면처럼
        switchV5Extras = findViewById(R.id.switchV5Extras)
        switchV5Extras.isChecked = try { V5ExtrasSetting.load(this) } catch (_: Exception) { V5ExtrasSetting.DEFAULT_ON }
        switchV5Extras.setOnCheckedChangeListener { _, checked ->
            try { V5ExtrasSetting.save(this, checked) } catch (_: Exception) {}
            sendCurrentSettings()
        }
        // v0.80 (TRIPLE-MAP-POS-TOGGLE-01): 하단 3분할 지도 위치 토글(기본 OFF=가운데 지도) — 다음 State 부터 안경에 반영
        switchTripleMapRight = findViewById(R.id.switchTripleMapRight)
        switchTripleMapRight.isChecked = try { TripleMapPosSetting.load(this) } catch (_: Exception) { TripleMapPosSetting.DEFAULT_ON_RIGHT }
        switchTripleMapRight.setOnCheckedChangeListener { _, checked ->
            try { TripleMapPosSetting.save(this, checked) } catch (_: Exception) {}
            try { TripleMapPosSetting.invalidateCache() } catch (_: Exception) {}
            try { service?.pushStateNow() } catch (_: Exception) {}
            sendCurrentSettings()
        }
        // v0.83 (MAP-HEADING-UP-TOGGLE-01): 안내방향 위쪽 지도회전(기본 ON) — OFF 면 지도고정(북쪽 위)
        switchHeadingUp = findViewById(R.id.switchHeadingUp)
        switchHeadingUp.isChecked = try { HeadingUpSetting.load(this) } catch (_: Exception) { HeadingUpSetting.DEFAULT_ON }
        switchHeadingUp.setOnCheckedChangeListener { _, checked ->
            try { HeadingUpSetting.save(this, checked) } catch (_: Exception) {}
            try { HeadingUpSetting.invalidateCache() } catch (_: Exception) {}
            try { service?.pushStateNow() } catch (_: Exception) {}
            sendCurrentSettings()
        }
        // v0.92 (#1 BT-GLASSES-PRIORITY-OVER-CAR-01): 차량 BT 연결 시에도 안경 연결·안내음성 우선 (기본 ON)
        switchGlassesAudioPriority = findViewById(R.id.switchGlassesAudioPriority)
        switchGlassesAudioPriority.isChecked = BluetoothAudioRouter.glassesPriorityEnabled(this)
        switchGlassesAudioPriority.setOnCheckedChangeListener { _, checked ->
            BluetoothAudioRouter.setGlassesPriorityEnabled(this, checked)
        }
        // v0.84 (HUD-BATTERY-BACK-TOP-01): 배터리 위치 상단(기본)/하단 스위치 — 켜면 하단 3분할 우측 상단
        switchBatteryBottom = findViewById(R.id.switchBatteryBottom)
        switchBatteryBottom.isChecked = try { HudBatteryPosSetting.load(this) } catch (_: Exception) { HudBatteryPosSetting.DEFAULT_BOTTOM }
        switchBatteryBottom.setOnCheckedChangeListener { _, checked ->
            try { HudBatteryPosSetting.save(this, checked) } catch (_: Exception) {}
            try { HudBatteryPosSetting.invalidateCache() } catch (_: Exception) {}
            try { service?.pushStateNow() } catch (_: Exception) {}
            sendCurrentSettings()
        }
        // v0.93 (#2 BOTTOM-ONLY-PERSPECTIVE-LANE-01): 하단 원근 3차선 자동 전환 스위치(기본 ON=자동 · OFF=항상 3분할)
        switchPerspectiveLane = findViewById(R.id.switchPerspectiveLane)
        switchPerspectiveLane.isChecked = try { PerspectiveLaneSetting.load(this) } catch (_: Exception) { PerspectiveLaneSetting.DEFAULT_AUTO }
        switchPerspectiveLane.setOnCheckedChangeListener { _, checked ->
            try { PerspectiveLaneSetting.save(this, checked) } catch (_: Exception) {}
            try { PerspectiveLaneSetting.invalidateCache() } catch (_: Exception) {}
            try { service?.pushStateNow() } catch (_: Exception) {}
            sendCurrentSettings()
        }
        // v5.5 (#15629): 앱 시작 시 안경 자동 연결 ON/OFF(기본 ON)
        switchAutoConnectGlasses.isChecked = try { AutoConnectGlassesSetting.load(this) } catch (_: Exception) { AutoConnectGlassesSetting.DEFAULT_ON }
        switchAutoConnectGlasses.setOnCheckedChangeListener { _, checked ->
            try { AutoConnectGlassesSetting.save(this, checked) } catch (_: Exception) {}
        }
        // v5.6: 도착 시 자동 종료 ON/OFF(기본 ON) — 5초 유예 카운트다운 후 폰·안경 앱 종료
        switchAutoExitOnArrival = findViewById(R.id.switchAutoExitOnArrival)
        switchAutoExitOnArrival.isChecked = try { AutoExitOnArrivalSetting.load(this) } catch (_: Exception) { AutoExitOnArrivalSetting.DEFAULT_ON }
        switchAutoExitOnArrival.setOnCheckedChangeListener { _, checked ->
            try { AutoExitOnArrivalSetting.save(this, checked) } catch (_: Exception) {}
        }
        // v0.71 (EYE-01): 배터리 절약 + 눈 피로 방지 모드 ON/OFF(기본 ON) — 다음 State 부터 안경에 반영
        switchEyeComfort = findViewById(R.id.switchEyeComfort)
        switchEyeComfort.isChecked = try { EyeComfortSetting.load(this) } catch (_: Exception) { EyeComfortSetting.DEFAULT_ON }
        switchEyeComfort.setOnCheckedChangeListener { _, checked ->
            try { EyeComfortSetting.save(this, checked) } catch (_: Exception) {}
        }
        // v5.7: 안경 상시 대기 ON/OFF(기본 ON) — 안경 부팅 시 BtStandbyService 시작 여부 + 폰의 대기 깨우기 연결
        switchGlassesStandby = findViewById(R.id.switchGlassesStandby)
        switchGlassesStandby.isChecked = try { GlassesStandbySetting.load(this) } catch (_: Exception) { GlassesStandbySetting.DEFAULT_ON }
        switchGlassesStandby.setOnCheckedChangeListener { _, checked ->
            try { GlassesStandbySetting.save(this, checked) } catch (_: Exception) {}
            sendCurrentSettings()
        }
        switchMiniMap.isChecked = miniPrefs.getBoolean(PREF_MINI_MAP, true)
        val savedStyle = miniPrefs.getString(PREF_MINI_MAP_STYLE, MINI_MAP_STYLE_DEFAULT) ?: MINI_MAP_STYLE_DEFAULT
        when (savedStyle) {
            MINI_MAP_STYLE_SPLIT -> radioSplit.isChecked = true
            MINI_MAP_STYLE_STRIP -> radioStrip.isChecked = true
            else -> radioTriple.isChecked = true
        }
        miniMapStyleGroup.visibility = if (switchMiniMap.isChecked) View.VISIBLE else View.GONE
        mapStyleGroup = findViewById(R.id.mapStyleGroup)
        radioMapRoad = findViewById(R.id.radioMapRoad)
        radioMapRouteHud = findViewById(R.id.radioMapRouteHud)
        val savedMapStyle = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getString(PREF_MAP_STYLE, "road") ?: "road"
        if (savedMapStyle == "route_hud") radioMapRouteHud.isChecked = true else radioMapRoad.isChecked = true

        switchTurnAlert = findViewById(R.id.switchTurnAlert)
        switchTurnAlert.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_TURN_ALERT, false)

        switchShowSpeed = findViewById(R.id.switchShowSpeed)
        switchShowSpeed.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_SHOW_SPEED, true)

        switchShowSpeedLimit = findViewById(R.id.switchShowSpeedLimit)
        switchShowSpeedLimit.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_SHOW_SPEED_LIMIT, true)

        switchOverspeedAlert = findViewById(R.id.switchOverspeedAlert)
        switchOverspeedAlert.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_OVERSPEED_ALERT, true)

        switchOverspeedChimeOnly = findViewById(R.id.switchOverspeedChimeOnly)
        switchOverspeedChimeOnly.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_OVERSPEED_CHIME_ONLY, true)

        spinnerRoutingProvider = findViewById(R.id.spinnerRoutingProvider)
        etTmapKey = findViewById(R.id.etTmapKey)
        etKakaoKey = findViewById(R.id.etKakaoKey)
        etOdsayKey = findViewById(R.id.etOdsayKey)
        etGoogleKey = findViewById(R.id.etGoogleKey)
        etNaverId = findViewById(R.id.etNaverId)
        etNaverSecret = findViewById(R.id.etNaverSecret)
        etDataGoKrKey = findViewById(R.id.etDataGoKrKey)
        etSeoulSubwayKey = findViewById(R.id.etSeoulSubwayKey)
        etSeoulTDataKey = findViewById(R.id.etSeoulTDataKey)
        etSeoulSignalItstId = findViewById(R.id.etSeoulSignalItstId)
        etPoliceSignalKey = findViewById(R.id.etPoliceSignalKey)
        // v6.0.1 긴급 핫픽스: wireApiKeyRevealAndCopy() 가 setupApiSettingsUi() 안에서 즉시 etOpinetKey 를
        // 읽는다 — 예전에는 이 findViewById 가 아래(주유소 설정 블록)에 있어 앱 시작 즉시
        // UninitializedPropertyAccessException 으로 크래시했다. 다른 API 키 뷰와 함께 먼저 초기화한다.
        etOpinetKey = findViewById(R.id.etOpinetKey)
        etFeedbackRepo = findViewById(R.id.etFeedbackRepo)
        etFeedbackToken = findViewById(R.id.etFeedbackToken)
        etSponsorUrl = findViewById(R.id.etSponsorUrl)
        etTrafficLinkKey = findViewById(R.id.etTrafficLinkKey)
        etVworldKey = findViewById(R.id.etVworldKey)
        etBuildingLedgerKey = findViewById(R.id.etBuildingLedgerKey)
        btnSaveApiKeys = findViewById(R.id.btnSaveApiKeys)
        setupApiSettingsUi()
        maybeShowPersonalApiKeyNoticeOnce()
        travelMode = TravelMode.fromKey(getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getString(PREF_TRAVEL_MODE, TravelMode.DRIVING.key))
        when (travelMode) {
            TravelMode.DRIVING -> radioModeDriving.isChecked = true
            TravelMode.WALKING -> radioModeWalking.isChecked = true
            TravelMode.TRANSIT -> radioModeTransit.isChecked = true
            // v5.3 (#8): 자전거
            TravelMode.BICYCLE -> radioModeBicycle.isChecked = true
        }

        spinnerCacheSize = findViewById(R.id.spinnerCacheSize)
        btnClearCache = findViewById(R.id.btnClearCache)
        cacheSizeText = findViewById(R.id.cacheSizeText)
        setupCacheSpinner()

        // v2.22: 경유지·카메라 제보·주유소·허용속도·HUD 위치
        routeWaypointText = findViewById(R.id.routeWaypointText)
        waypointChipRow = findViewById(R.id.waypointChipRow)
        btnAddWaypoint = findViewById(R.id.btnAddWaypoint)
        btnReportCamera = findViewById(R.id.btnReportCamera)
        btnFuelNearby = findViewById(R.id.btnFuelNearby)
        spinnerOverspeedTolerance = findViewById(R.id.spinnerOverspeedTolerance)
        spinnerVehicleClass = findViewById(R.id.spinnerVehicleClass)
        seekHudOffset = findViewById(R.id.seekHudOffset)
        hudOffsetText = findViewById(R.id.hudOffsetText)
        spinnerFuelKind = findViewById(R.id.spinnerFuelKind)
        switchShowFuelPrices = findViewById(R.id.switchShowFuelPrices)
        btnSaveFuelSettings = findViewById(R.id.btnSaveFuelSettings)
        fuelStatusText = findViewById(R.id.fuelStatusText)
        mobileCameraText = findViewById(R.id.mobileCameraText)
        setupDrivingAssistUi()
        // v1.00 (#1): 지도 엔진(기존 OSM / 벡터지도 3D) · 주간/야간 스타일 · 안경 주변 건물(nbOl) 설정
        setupMapEngineUi()
    }

    /** v2.22: 과속 허용 속도·HUD 좌우 위치·주유소(유종·오피넷 키) 설정 UI */
    private fun setupDrivingAssistUi() {
        // v3.9: 내 차종(톨게이트 통행료) — 친환경차(전기·수소차·모델 Y) 기본, 내연기관차·경차·화물승합
        val vehicleOptions = VehicleClass.entries.toList()
        spinnerVehicleClass.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, vehicleOptions.map { it.optionLabel }
        )
        val savedVehicle = try { VehicleClassStore.load(this) } catch (_: Exception) { VehicleClass.DEFAULT }
        spinnerVehicleClass.setSelection(vehicleOptions.indexOf(savedVehicle).coerceAtLeast(0), false)
        spinnerVehicleClass.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val v = vehicleOptions.getOrElse(position) { VehicleClass.DEFAULT }
                try { VehicleClassStore.save(this@MainActivity, v) } catch (_: Exception) {}
                updateNavGuidanceBanner()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // 과속 경고 허용 속도: 제한속도 그대로(+0) / +10 / +15 / +20
        val toleranceOptions = listOf(0, 10, 15, 20)
        val toleranceLabels = toleranceOptions.map { if (it == 0) "제한속도 그대로 (+0 km/h)" else "제한속도 +$it km/h" }
        spinnerOverspeedTolerance.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, toleranceLabels
        )
        val savedTolerance = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getInt(HudStreamingService.PREF_OVERSPEED_TOLERANCE, 10)
        val tolIndex = toleranceOptions.indexOf(savedTolerance).let { if (it < 0) toleranceOptions.indexOf(10) else it }
        // 선택지에 없는 값이 저장돼 있으면(예전 기본 3) 보이는 값과 실제 판정 값을 맞춘다.
        getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
            .putInt(HudStreamingService.PREF_OVERSPEED_TOLERANCE, toleranceOptions[tolIndex]).apply()
        spinnerOverspeedTolerance.setSelection(tolIndex, false)
        spinnerOverspeedTolerance.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val v = toleranceOptions.getOrElse(position) { 10 }
                getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                    .putInt(HudStreamingService.PREF_OVERSPEED_TOLERANCE, v).apply()
                sendCurrentSettings()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // HUD 좌우 위치: SeekBar 0..240 (가운데 120 = 0px), 실제 -120..120px
        val savedOffset = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getInt(HudStreamingService.PREF_HUD_OFFSET_X, 0)
        seekHudOffset.progress = (savedOffset + 120).coerceIn(0, 240)
        updateHudOffsetLabel(savedOffset)
        seekHudOffset.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val offset = progress - 120
                updateHudOffsetLabel(offset)
                if (!fromUser) return
                getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                    .putInt(HudStreamingService.PREF_HUD_OFFSET_X, offset).apply()
                sendCurrentSettings()
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })

        // 주유소: 유종 스피너 + 오피넷 키 + 지도 표시 스위치
        val (fuelKind, opinetKey) = FuelStationClient.loadSettings(this)
        val kinds = FuelKind.values().toList()
        spinnerFuelKind.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, kinds.map { it.labelKo }
        )
        spinnerFuelKind.setSelection(kinds.indexOf(fuelKind).coerceAtLeast(0), false)
        etOpinetKey.setText(opinetKey)
        switchShowFuelPrices.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getBoolean(HudStreamingService.PREF_SHOW_FUEL_PRICES, true)
        btnSaveFuelSettings.setOnClickListener {
            val kind = kinds.getOrElse(spinnerFuelKind.selectedItemPosition) { FuelKind.GASOLINE }
            FuelStationClient.saveSettings(this, kind, etOpinetKey.text.toString())
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                .putBoolean(HudStreamingService.PREF_SHOW_FUEL_PRICES, switchShowFuelPrices.isChecked).apply()
            hideKeyboard()
            fuelStatusText.text = "저장됨 — ${kind.labelKo}" +
                if (etOpinetKey.text.isBlank()) " · 오피넷 키 없음(가격 미표시)" else " · 오피넷 키 등록됨"
            Toast.makeText(this, "주유소 설정을 저장했습니다", Toast.LENGTH_SHORT).show()
            sendCurrentSettings()
        }
        switchShowFuelPrices.setOnCheckedChangeListener { _, checked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                .putBoolean(HudStreamingService.PREF_SHOW_FUEL_PRICES, checked).apply()
        }

        // 경유지 추가 버튼: 다음에 고르는 장소를 경유지로 넣는다.
        btnAddWaypoint.setOnClickListener { toggleAddWaypointMode() }

        // v3.6: 이동식 단속 카메라 제보 — 현재 GPS·진행 방위·제한속도(선택, 기본=현재 제한속도)로 저장
        btnReportCamera.setOnClickListener { v ->
            haptic(v)
            pendingCameraReportButton = v as? Button
            showReportMobileCameraDialog()
        }
        // v3.6: 제한속도 제보 — km/h 입력 후 즉시 반영·영구 저장
        btnReportSpeedLimit.setOnClickListener { v ->
            haptic(v)
            pendingSpeedReportButton = v as? Button
            showReportSpeedLimitDialog()
        }

        btnFuelNearby.setOnClickListener { showNearbyFuelDialog() }
        // v3.6: 선택한 목적지를 집/회사로 바로 저장
        btnSaveHome.setOnClickListener { saveSelectedDestAs(HomeWorkSlot.HOME) }
        btnSaveWork.setOnClickListener { saveSelectedDestAs(HomeWorkSlot.WORK) }
        refreshMobileCameraText()
        setupRoutePreferenceUi()
    }

    /** v3.6: 지금 고른 목적지(selectedDest)를 집/회사로 즉시 저장한다. */
    private fun saveSelectedDestAs(slot: HomeWorkSlot) {
        val dest = selectedDest
        if (dest == null) {
            Toast.makeText(this, "먼저 장소를 검색해 목적지를 골라 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        HomeWorkPlaces.save(this, slot, HomeWorkPlace(slot.defaultLabel, dest.displayName, dest.lat, dest.lng))
        refreshHomeWorkShortcuts()
        Toast.makeText(
            this,
            "${slot.emoji} ${slot.defaultLabel}(으)로 저장됨 — 버튼을 누르면 바로 안내합니다",
            Toast.LENGTH_LONG
        ).show()
    }

    // ── v0.72 (V072-REPORT-UI-01): 폰 제보 버튼 누름 확인 — 햅틱 + 버튼 색·문구 변화 + 토스트 ──
    private data class ReportButtonStyle(
        val text: String,
        val tint: android.content.res.ColorStateList?,
        val textColor: Int
    )
    private val reportButtonStyles = HashMap<Button, ReportButtonStyle>()
    private val reportButtonRestores = HashMap<Button, Runnable>()
    private var pendingSpeedReportButton: Button? = null
    private var pendingCameraReportButton: Button? = null

    private fun haptic(view: View?) {
        try { view?.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) } catch (_: Exception) {}
    }

    /** 누른 제보 버튼을 잠시 `제보됨 ✓`(초록) / `제보 실패`(빨강) 로 바꿨다가 원래 색·문구로 돌린다. */
    private fun flashReportButton(button: Button?, ok: Boolean, text: String, durationMs: Long = 1800L) {
        if (button == null) return
        try {
            haptic(button)
            if (!reportButtonStyles.containsKey(button)) {
                reportButtonStyles[button] = ReportButtonStyle(
                    button.text.toString(), button.backgroundTintList, button.currentTextColor
                )
            }
            reportButtonRestores.remove(button)?.let { button.removeCallbacks(it) }
            button.text = text
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (ok) 0xFF00E676.toInt() else 0xFFC62828.toInt()
            )
            button.setTextColor(if (ok) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            val restore = Runnable {
                try {
                    val st = reportButtonStyles.remove(button) ?: return@Runnable
                    button.text = st.text
                    button.backgroundTintList = st.tint
                    button.setTextColor(st.textColor)
                } catch (_: Exception) {}
            }
            reportButtonRestores[button] = restore
            button.postDelayed(restore, durationMs)
        } catch (_: Exception) {}
    }

    /** v0.72 (V072-LIMITBTN-01): 서비스 미바인드 폴백 제보도 피드백 큐에 적재한다. */
    private fun queuePhoneReportFeedbackLocal(
        reportType: String, summary: String, lat: Double, lng: Double, limitKmh: Int, road: String
    ) {
        try {
            val meta = VoiceFeedbackMeta(
                epochMs = System.currentTimeMillis(),
                lat = lat, lng = lng,
                speedKmh = -1.0,
                speedLimitKmh = limitKmh,
                roadName = road,
                maneuver = "",
                distToNextM = -1.0,
                travelMode = "",
                sttText = summary,
                command = reportType,
                applied = true,
                note = "phone_button $reportType (service unbound)",
                appVersion = BuildConfig.VERSION_NAME,
                source = PhoneReportFeedback.SOURCE,
                reportType = reportType
            )
            PhoneReportFeedback.queueAsync(applicationContext, meta)
        } catch (_: Exception) {}
    }

    /** v3.9: `[🎤 음성 제보]` 버튼 — 안경테 1회 터치와 같은 음성 제보·보정 듣기를 시작한다. */
    private fun startVoiceFieldReportFromUi(button: Button? = null) {
        val btn = button ?: (if (::btnOverlayVoiceReport.isInitialized) btnOverlayVoiceReport else null)
        haptic(btn)
        // v0.86 (PERMISSION-SPLIT-REQUIRED-OPTIONAL-01): 마이크는 선택 권한 — 음성 기능을 쓸 때만 다시 묻는다
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "음성 제보를 쓰려면 마이크 권한이 필요합니다", Toast.LENGTH_SHORT).show()
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), RC_VOICE_MIC)
            return
        }
        val svc = service
        if (svc == null) {
            flashReportButton(btn, false, "연결 필요", 1600L)
            Toast.makeText(this, "먼저 ROKID 연결을 켜세요", Toast.LENGTH_SHORT).show()
            return
        }
        if (svc.startVoiceFieldReport()) {
            flashReportButton(btn, true, "🎤 듣는 중…", 2200L)
        } else {
            // 이미 듣는 중이었다면 위 호출이 취소로 동작한다
            val listening = try { svc.isVoiceFieldReportListening() } catch (_: Exception) { false }
            if (listening) {
                flashReportButton(btn, true, "🎤 듣는 중…", 2200L)
            } else {
                flashReportButton(btn, false, "제보 실패", 1800L)
                Toast.makeText(this, "음성 제보를 시작할 수 없습니다", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── v3.6: 제한속도 제보 · 이동식 단속 카메라 제보 다이얼로그 ──────────────

    /** v5.2 (#6): 서비스가 없을 때 쓰는 현재 위치 — 서비스 마지막 위치 → 폰의 최근 위치(없으면 0,0). */
    private fun currentReportLocation(): Pair<Double, Double> {
        val svcLoc = service?.getLastLocation()
        if (svcLoc != null && (svcLoc.first != 0.0 || svcLoc.second != 0.0)) return svcLoc
        val prefs = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
        val savedLat = prefs.getString(KEY_LAST_KNOWN_LAT, null)?.toDoubleOrNull()
        val savedLng = prefs.getString(KEY_LAST_KNOWN_LNG, null)?.toDoubleOrNull()
        if (savedLat != null && savedLng != null && (savedLat != 0.0 || savedLng != 0.0)) return Pair(savedLat, savedLng)
        return try {
            lastKnownFromLocationManager() ?: Pair(0.0, 0.0)
        } catch (_: Exception) {
            Pair(0.0, 0.0)
        }
    }

    /** v5.2 (#18): 폴백 경로 익명 제보 업로드용 실행기 */
    private val reportFlushExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "road-report-flush").apply { isDaemon = true }
    }

    /** v3.6: `[제한속도 제보]` — 빠른 선택 칩(30/50/60/70/80/90/100/110) + 직접 입력. */
    private fun showReportSpeedLimitDialog() {
        // v5.2 (#6): 서비스가 아직 바인드되지 않았어도(연결 직후·모의주행 등) 제보 버튼이 죽지 않게
        //   Activity 가 가진 마지막 위치·저장소로 바로 반영한다.
        val svc = service
        val currentLimit = svc?.currentLimitKmh ?: -1
        val road = svc?.currentRoadNameForReport().orEmpty()
        val loc = svc?.getLastLocation() ?: currentReportLocation()
        val where = buildString {
            if (road.isNotBlank()) append(road).append(" · ")
            append(String.format(java.util.Locale.US, "%.5f, %.5f", loc.first, loc.second))
        }
        val quick = listOf(30, 50, 60, 70, 80, 90, 100, 110)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val header = TextView(this).apply {
            text = "현재 위치: $where\n현재 제한속도: ${if (currentLimit > 0) "${currentLimit} km/h" else "확인 중"}"
            setTextColor(0xFFB0BEC5.toInt())
            textSize = 13f
            setPadding(0, 0, 0, 12)
        }
        container.addView(header)
        val edit = EditText(this).apply {
            hint = "제한속도 (km/h)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF757575.toInt())
            if (currentLimit > 0) setText(currentLimit.toString())
        }
        // 빠른 선택 칩 — 두 줄로 나눠 큰 글씨 버튼
        var row: LinearLayout? = null
        quick.forEachIndexed { i, kmh ->
            if (i % 4 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 4, 0, 4)
                }
                container.addView(row)
            }
            val chip = Button(this).apply {
                text = "$kmh"
                textSize = 13f
                minWidth = 0
                minimumWidth = 0
                setPadding(8, 0, 8, 0)
                setBackgroundColor(0xFF2A2A2A.toInt())
                setTextColor(0xFF00E676.toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { edit.setText(kmh.toString()); edit.setSelection(edit.text.length) }
            }
            row?.addView(chip)
        }
        container.addView(edit)
        AlertDialog.Builder(this)
            .setTitle("제한속도 제보")
            .setView(android.widget.ScrollView(this).apply { addView(container) })
            .setPositiveButton("반영") { _, _ ->
                val kmh = edit.text.toString().trim().toIntOrNull()
                if (kmh == null || !SpeedLimitOverrideStore.isValidKmh(kmh)) {
                    Toast.makeText(this, "10~160 사이 숫자를 입력해 주세요", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val live = service
                if (live != null && live.reportSpeedLimitHere(kmh)) {
                    navSpeedLimitText.text = live.speedLimitStatusLabel()
                } else {
                    // v5.2 (#6): 서비스 없이도 저장소에 직접 저장(로컬 교정 유지)
                    val (lat2, lng2) = currentReportLocation()
                    if (lat2 != 0.0 || lng2 != 0.0) {
                        try {
                            SpeedLimitOverridePrefs.get(applicationContext).add(lat2, lng2, kmh, roadName = road)
                            RoadReportSettings.submit(applicationContext, "speed_limit", kmh.toString(), lat2, lng2,
                                roadName = road, appVersion = BuildConfig.VERSION_NAME)
                            RoadReportSettings.flushAsync(applicationContext, reportFlushExecutor)
                            queuePhoneReportFeedbackLocal("speed_limit", "제한속도 ${kmh}km/h 제보", lat2, lng2, kmh, road)
                            flashReportButton(pendingSpeedReportButton, true, "제보됨 ✓", 1800L)
                            Toast.makeText(this, "제한속도 ${kmh} km/h 로 제보했습니다", Toast.LENGTH_SHORT).show()
                        } catch (_: Exception) {
                            flashReportButton(pendingSpeedReportButton, false, "제보 실패", 1800L)
                            Toast.makeText(this, "제보를 저장하지 못했습니다", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        flashReportButton(pendingSpeedReportButton, false, "위치 없음", 1800L)
                        Toast.makeText(this, "현재 위치를 아직 받지 못했습니다", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** v3.6: `[이동식 카메라 제보]` — 현재 GPS·진행 방위·제한속도(기본=현재 제한속도, 선택 가능)를 저장. */
    private fun showReportMobileCameraDialog() {
        // v5.2 (#6): 서비스가 없어도 Activity 위치·저장소로 제보가 이어지게 한다
        val svc = service
        val currentLimit = svc?.currentLimitKmh ?: -1
        val road = svc?.currentRoadNameForReport().orEmpty()
        val loc = svc?.getLastLocation() ?: currentReportLocation()
        val where = buildString {
            if (road.isNotBlank()) append(road).append(" · ")
            append(String.format(java.util.Locale.US, "%.5f, %.5f", loc.first, loc.second))
        }
        val choices = listOf(30, 50, 60, 70, 80, 100, 110)
        val defaultIdx = choices.indexOf(currentLimit).let { if (it < 0) 0 else it }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        container.addView(TextView(this).apply {
            text = "이 곳을 이동식 단속 카메라로 제보합니다\n위치: $where\n기본 제한속도: ${if (currentLimit > 0) "${currentLimit} km/h" else "모름"} (아래에서 바꿀 수 있음)"
            setTextColor(0xFFB0BEC5.toInt())
            textSize = 13f
            setPadding(0, 0, 0, 12)
        })
        var selectedLimit = choices[defaultIdx]
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chips = ArrayList<Button>()
        choices.forEachIndexed { i, kmh ->
            val chip = Button(this).apply {
                text = "$kmh"
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                setPadding(2, 0, 2, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    selectedLimit = kmh
                    chips.forEachIndexed { j, b ->
                        b.setBackgroundColor(if (j == i) 0xFF00E676.toInt() else 0xFF2A2A2A.toInt())
                        b.setTextColor(if (j == i) 0xFF000000.toInt() else 0xFF00E676.toInt())
                    }
                }
            }
            chips.add(chip)
            row.addView(chip)
        }
        chips[defaultIdx].setBackgroundColor(0xFF00E676.toInt())
        chips[defaultIdx].setTextColor(0xFF000000.toInt())
        container.addView(row)
        AlertDialog.Builder(this)
            .setTitle("이동식 카메라 제보")
            .setView(container)
            .setPositiveButton("등록") { _, _ ->
                val live = service
                if (live != null) {
                    if (!live.reportMobileCameraHere(selectedLimit)) {
                        // 서비스가 실패 사유를 콜백으로도 보내지만, 여기서도 버튼에 바로 표시한다
                        flashReportButton(pendingCameraReportButton, false, "제보 실패", 1800L)
                        Toast.makeText(this, "현재 위치를 아직 받지 못했습니다", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val (lat2, lng2) = currentReportLocation()
                    if (lat2 == 0.0 && lng2 == 0.0) {
                        Toast.makeText(this, "현재 위치를 아직 받지 못했습니다", Toast.LENGTH_SHORT).show()
                    } else {
                        try {
                            MobileCameraStore(java.io.File(filesDir, MobileCameraStore.FILE_NAME)).add(
                                lat2, lng2, headingDeg = -1f, limitKmh = selectedLimit
                            )
                            RoadReportSettings.submit(applicationContext, "mobile_camera", selectedLimit.toString(), lat2, lng2,
                                roadName = road, appVersion = BuildConfig.VERSION_NAME)
                            RoadReportSettings.flushAsync(applicationContext, reportFlushExecutor)
                            queuePhoneReportFeedbackLocal("mobile_camera", "이동식 단속 카메라 제보 · 제한 ${selectedLimit}km/h", lat2, lng2, selectedLimit, road)
                            flashReportButton(pendingCameraReportButton, true, "제보됨 ✓", 1800L)
                            Toast.makeText(this, "이동식 카메라로 제보했습니다", Toast.LENGTH_SHORT).show()
                        } catch (_: Exception) {
                            flashReportButton(pendingCameraReportButton, false, "제보 실패", 1800L)
                            Toast.makeText(this, "제보를 저장하지 못했습니다", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                refreshMobileCameraText()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ── v3.6: 경로 방식 토글(추천 도로 ↔ 자주 가는 경로) ─────────────────────

    private fun setupRoutePreferenceUi() {
        routePreference = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getString(PREF_ROUTE_PREFERENCE, ROUTE_PREF_RECOMMENDED) ?: ROUTE_PREF_RECOMMENDED
        btnPrefRecommended.setOnClickListener { setRoutePreference(ROUTE_PREF_RECOMMENDED) }
        btnPrefFrequent.setOnClickListener { setRoutePreference(ROUTE_PREF_FREQUENT) }
        renderRoutePreference()
        // v0.75 (ROUTE-LEARN-01): 자주 가는 길 학습 ON/OFF · 학습 기록 지우기
        if (::switchRouteLearn.isInitialized) {
            switchRouteLearn.isChecked = FrequentRouteSetting.isEnabled(this)
            switchRouteLearn.setOnCheckedChangeListener { _, on ->
                FrequentRouteSetting.setEnabled(this, on)
                renderRouteLearnStatus()
                Toast.makeText(this, if (on) "자주 가는 길 학습을 켰습니다" else "자주 가는 길 학습을 껐습니다 — 추천 도로로만 안내합니다", Toast.LENGTH_SHORT).show()
            }
            btnClearRouteLearn.setOnClickListener {
                val cleared = try {
                    val n = FrequentRoutePrefs.get(this).count() + DriveRecordingPrefs.get(this).count()
                    FrequentRouteSetting.clearAll(this)
                    n
                } catch (_: Exception) { 0 }
                renderRouteLearnStatus()
                Toast.makeText(this, "학습한 길·실주행 기록 ${cleared}건을 지웠습니다", Toast.LENGTH_SHORT).show()
            }
            renderRouteLearnStatus()
        }
    }

    /** v0.75: 자주 가는 길 학습 상태 한 줄 — 학습 경로·실주행 기록 건수. */
    private fun renderRouteLearnStatus() {
        if (!::routeLearnStatusText.isInitialized) return
        val on = switchRouteLearn.isChecked
        val routes = try { FrequentRoutePrefs.get(this).count() } catch (_: Exception) { 0 }
        val recs = try { DriveRecordingPrefs.get(this).count() } catch (_: Exception) { 0 }
        routeLearnStatusText.text = if (on)
            "켜짐 · 자주 가는 길 ${routes}건 · 실주행 기록 ${recs}건 — 같은 목적지에서 먼저 안내합니다"
        else "꺼짐 — 항상 추천 도로로 안내합니다 (기록 ${routes + recs}건은 지우기로 삭제)"
    }

    private fun setRoutePreference(pref: String) {
        routePreference = pref
        getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
            .putString(PREF_ROUTE_PREFERENCE, pref).apply()
        renderRoutePreference()
    }

    private fun renderRoutePreference() {
        if (!::btnPrefRecommended.isInitialized) return
        val rec = routePreference != ROUTE_PREF_FREQUENT
        btnPrefRecommended.setBackgroundColor(if (rec) 0xFF00E676.toInt() else 0xFF2A2A2A.toInt())
        btnPrefRecommended.setTextColor(if (rec) 0xFF000000.toInt() else 0xFFB0BEC5.toInt())
        btnPrefFrequent.setBackgroundColor(if (!rec) 0xFF00E676.toInt() else 0xFF2A2A2A.toInt())
        btnPrefFrequent.setTextColor(if (!rec) 0xFF000000.toInt() else 0xFFB0BEC5.toInt())
    }

    private fun updateHudOffsetLabel(offset: Int) {
        hudOffsetText.text = when {
            offset == 0 -> "지금: 0 (가운데)"
            offset < 0 -> "지금: ${offset}px (왼쪽)"
            else -> "지금: +${offset}px (오른쪽)"
        }
    }

    private fun refreshMobileCameraText() {
        val n = service?.mobileCameraReportCount() ?: 0
        mobileCameraText.text = if (n > 0) "이동식 카메라 제보 ${n}건 저장됨 (30일 뒤 자동 만료)"
        else "이동식 카메라 제보 없음"
    }

    /** v2.22: 주변 주유소·충전소 최저가 목록을 다이얼로그로 보여 준다. */
    private fun showNearbyFuelDialog() {
        val svc = service
        if (svc == null) {
            Toast.makeText(this, "먼저 ROKID 연결을 켜세요", Toast.LENGTH_SHORT).show()
            return
        }
        val loc = svc.getLastLocation()
        if (loc.first == 0.0 && loc.second == 0.0) {
            Toast.makeText(this, "현재 위치를 아직 받지 못했습니다", Toast.LENGTH_SHORT).show()
            return
        }
        fuelStatusText.text = "주변 주유소를 찾는 중..."
        val (kind, opinetKey) = FuelStationClient.loadSettings(this)
        val tmapKey = RouteApiSettings.load(this).tmapKey
        Thread {
            val result = try {
                FuelStationClient.search(loc.first, loc.second, kind, opinetKey, tmapKey)
            } catch (e: Exception) {
                FuelSearchResult(emptyList(), kind, "오류", e.message ?: "조회 실패")
            }
            runOnUiThread {
                fuelStatusText.text = "${result.source} · ${result.note}"
                if (result.stations.isEmpty()) {
                    Toast.makeText(this, result.note, Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val items = result.stations.take(12).map { s ->
                    val name = s.name.substringBefore(",").trim()
                    val price = if (s.priceWon > 0) "${String.format(java.util.Locale.US, "%,d", s.priceWon)}원" else "가격 정보 없음"
                    val dist = if (s.distanceM > 0) " · ${s.distanceM}m" else ""
                    "${s.kind.labelKo}  $name\n    $price$dist"
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("주변 ${kind.labelKo} (${result.source})")
                    .setItems(items) { _, which ->
                        val s = result.stations.getOrNull(which) ?: return@setItems
                        selectedDest = SearchResult(s.name, s.lat, s.lng)
                        startNavigationTo(selectedDest!!)
                    }
                    .setNegativeButton("닫기", null)
                    .show()
            }
        }.start()
    }

    private fun setupWifiManager() {
        wifiShareManager = WifiShareManager(applicationContext)
        wifiShareManager.init()
        wifiShareManager.onStateChanged = { state -> runOnUiThread { updateWifiUi(state) } }
        switchWifiShare.isChecked = wifiShareManager.wasEnabled()
        if (wifiShareManager.wasEnabled()) {
            wifiShareManager.startSharing()
        }
    }

    private fun setupListeners() {
        // v4.4: 우측 상단 ⚙️ → 카카오톡 스타일 둥근 흰색 드롭다운(4줄) → 설정 패널
        btnSettings.setOnClickListener { showSettingsPopup() }
        btnSettingsBack.setOnClickListener { settingsBackPressed() }
        tabDetail.setOnClickListener { selectSettingsPanel(PANEL_DETAIL) }
        tabApi.setOnClickListener { selectSettingsPanel(PANEL_API) }
        tabUpdate.setOnClickListener { selectSettingsPanel(PANEL_UPDATE) }
        tabSupport.setOnClickListener { selectSettingsPanel(PANEL_SUPPORT) }
        btnEditHomeWork.setOnClickListener { showHomeWorkEditMenu() }
        btnReportHistory.setOnClickListener { showReportHistoryDialog() }
        btnCrashLog.setOnClickListener { showCrashLogDialog() }
        // v4.5: 메인 헤더의 스트리밍 칩 버튼 하나로 켜고 끈다(설정 창 안에는 읽기 전용 상태만).
        btnStart.setOnClickListener {
            val state = StreamingControlPolicy.state(streaming, bound, service != null)
            when (StreamingControlPolicy.actionFor(state)) {
                StreamingControlPolicy.Action.START -> checkPermissionsAndStart()
                StreamingControlPolicy.Action.STOP -> stopStreamingAndDisconnect()
            }
        }
        btnScanGlasses.setOnClickListener {
            startActivity(Intent(this, DeviceScanActivity::class.java))
        }
        btnUpdateGlassesApp.setOnClickListener { openApkPicker() }

        btnSearch.setOnClickListener { performSearch() }
        searchInput.setOnEditorActionListener { _, _, _ -> performSearch(); true }
        btnShowSaved.setOnClickListener { toggleSavedPlaces() }
        // v2.19: 최근 검색 10개 — 버튼을 누르거나, 검색창이 비어 있을 때 검색창을 누르면 바로 보여 준다.
        btnShowRecent.setOnClickListener { toggleRecentSearches() }
        searchInput.setOnClickListener { if (searchInput.text.isBlank()) showRecentSearches() }
        // v2.16: 한 번 탭 = 저장된 위치로 바로 안내 / 길게 누르기 = 위치 변경·삭제
        cardHomeShortcut.setOnClickListener { onHomeWorkShortcutTapped(HomeWorkSlot.HOME) }
        cardHomeShortcut.setOnLongClickListener {
            pendingHomeWorkSave = null
            showHomeWorkSheet(HomeWorkSlot.HOME)
            true
        }
        cardWorkShortcut.setOnClickListener { onHomeWorkShortcutTapped(HomeWorkSlot.WORK) }
        cardWorkShortcut.setOnLongClickListener {
            pendingHomeWorkSave = null
            showHomeWorkSheet(HomeWorkSlot.WORK)
            true
        }
        searchResults.setOnItemClickListener { _, _, pos, _ -> onItemSelected(pos) }
        btnNavigate.setOnClickListener { startNavigation() }
        // v5.5: 연동 ON 일 때만 보이는 `순정 내비 바로 열기` — 목적지 없이 기본 순정 앱만 바로 연다
        btnSavePlace.setOnClickListener { saveCurrentPlace() }
        btnDemoTest.setOnClickListener { onDemoTestClicked() }
        btnStopNav.setOnClickListener { stopNavigation() }
        // Let the steps list scroll inside the outer ScrollView
        navFullStepsList.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }

        switchShowFullRouteSteps.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_SHOW_FULL_ROUTE_STEPS, false)
        switchShowFullRouteSteps.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putBoolean(PREF_SHOW_FULL_ROUTE_STEPS, isChecked).apply()
            navFullStepsPanel.visibility = if (isChecked) View.VISIBLE else View.GONE
            if (isChecked) updateFullStepsList()
            sendCurrentSettings()
        }

        switchTts.setOnCheckedChangeListener { _, isChecked ->
            getPreferences(MODE_PRIVATE).edit().putBoolean(PREF_TTS, isChecked).apply()
            sendCurrentSettings()
        }

        // v2.21: 업데이트 확인 · 안경 자동 펌업
        switchAutoGlassesUpdate.isChecked = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            .getBoolean(HudStreamingService.PREF_AUTO_GLASSES_UPDATE, true)
        // 앱을 열 때 백그라운드로 최신 버전을 확인해 상태만 보여 준다(설치는 사용자가 누를 때).
        updateManager.checkAsync(force = false) { result ->
            val remote = result.remote
            updateStatusText.text = updateManager.statusText(remote)
            refreshGlassesVersionText()
        }
        switchAutoGlassesUpdate.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
                .putBoolean(HudStreamingService.PREF_AUTO_GLASSES_UPDATE, isChecked).apply()
            updateStatusText.text = if (isChecked) "연결 시 안경 자동 펌업 켜짐" else "연결 시 안경 자동 펌업 꺼짐"
        }
        btnUpdateCheck.setOnClickListener { runUpdateCheck() }
        btnGlassesFirmware.setOnClickListener {
            val svc = service
            if (svc == null || svc.connectedClientCount <= 0) {
                updateStatusText.text = "안경이 연결되지 않았습니다 — 스트리밍을 먼저 시작하세요"
            } else {
                // v5.0: 안경 펌업 다운로드도 비밀번호 게이트를 거친다.
                UpdatePasswordGate.prompt(this) {
                    updateStatusText.text = "안경 앱 준비 중…"
                    svc.pushGlassesUpdate(manual = true)
                    pollUpdateStatus()
                }
            }
        }

        // v5.2 (#5): 마일·피트 설정 삭제 — 스위치가 없으면 아무 일도 하지 않는다(항상 km/m)
        switchUnits?.setOnCheckedChangeListener { _, _ ->
            switchUnits?.isChecked = false
            sendCurrentSettings()
        }

        switchMiniMap.setOnCheckedChangeListener { _, isChecked ->
            getPreferences(MODE_PRIVATE).edit().putBoolean(PREF_MINI_MAP, isChecked).apply()
            miniMapStyleGroup.visibility = if (isChecked) View.VISIBLE else View.GONE
            sendCurrentSettings()
        }

        miniMapStyleGroup.setOnCheckedChangeListener { _, checkedId ->
            val style = when (checkedId) {
                R.id.radioSplit -> MINI_MAP_STYLE_SPLIT
                R.id.radioStrip -> MINI_MAP_STYLE_STRIP
                else -> MINI_MAP_STYLE_TRIPLE
            }
            getPreferences(MODE_PRIVATE).edit().putString(PREF_MINI_MAP_STYLE, style).apply()
            sendCurrentSettings()
        }

        mapStyleGroup.setOnCheckedChangeListener { _, checkedId ->
            val style = if (checkedId == R.id.radioMapRouteHud) "route_hud" else "road"
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putString(PREF_MAP_STYLE, style).apply()
            sendCurrentSettings()
        }

        switchTurnAlert.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putBoolean(PREF_TURN_ALERT, isChecked).apply()
            sendCurrentSettings()
        }

        switchShowSpeed.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putBoolean(PREF_SHOW_SPEED, isChecked).apply()
            sendCurrentSettings()
        }

        switchShowSpeedLimit.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putBoolean(PREF_SHOW_SPEED_LIMIT, isChecked).apply()
            sendCurrentSettings()
        }

        switchOverspeedAlert.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putBoolean(PREF_OVERSPEED_ALERT, isChecked).apply()
            sendCurrentSettings()
        }

        switchOverspeedChimeOnly.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putBoolean(PREF_OVERSPEED_CHIME_ONLY, isChecked).apply()
            sendCurrentSettings()
        }

        travelModeGroup.setOnCheckedChangeListener { _, checkedId ->
            travelMode = when (checkedId) {
                R.id.radioModeWalking -> TravelMode.WALKING
                R.id.radioModeTransit -> TravelMode.TRANSIT
                R.id.radioModeBicycle -> TravelMode.BICYCLE
                else -> TravelMode.DRIVING
            }
            getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putString(PREF_TRAVEL_MODE, travelMode.key).apply()
            updateRouteCardTitle()
            if (selectedDest != null && navStatus.visibility != View.VISIBLE) {
                // v5.3: 이동수단을 바꾸면 그 수단의 경로 옵션을 다시 보여 준다.
                refreshModeContent()
            }
            sendCurrentSettings()
        }

        // v5.3 (#3·#10): 장소 바텀시트 — 출발 / 도착 / 모의주행 / 공유 / 닫기 (v6.3: 도착·모의주행 2지선다)
        btnPlaceDestination.setOnClickListener { confirmPendingPlaceAsDestination() }
        btnPlaceDemo.setOnClickListener { startDemoForPendingPlace() }
        btnPlaceOrigin.setOnClickListener { setPendingPlaceAsOrigin() }
        btnPlaceShare.setOnClickListener { sharePendingPlace() }
        btnPlaceClose.setOnClickListener { dismissPlaceSheet() }
        // v6.3 지시 10: 안내 중 들렀다 가기 · 도착 예정 시간 공유 · 일시정지
        btnOverlayDetour.setOnClickListener { showDetourDialog() }
        btnOverlayEtaShare.setOnClickListener { shareEta() }
        btnOverlayPause.setOnClickListener { togglePauseNavigation() }
        btnV63Settings.setOnClickListener { showV63SettingsDialog() }

        switchWifiShare.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) checkWifiPermissionsAndStart() else wifiShareManager.stopSharing()
        }

        btnSendHotspotToGlasses.setOnClickListener { sendHotspotToGlasses() }

        findViewById<Button>(R.id.btnBuyMeACoffee).setOnClickListener {
            onSponsorButtonClick()
        }
        findViewById<Button>(R.id.btnBuyMeACoffee).setOnLongClickListener {
            showSponsorUrlDialog(RouteApiSettings.loadSponsorUrl(this))
            true
        }
    }

    // ── v4.4: ⚙️ 드롭다운 · 설정 패널 ────────────────────────────────────

    /**
     * v4.4: 우측 상단 ⚙️ 버튼을 누르면 별도 화면이 아니라 그 바로 아래에
     * 카카오톡 스타일 **둥근 흰색 드롭다운 팝업**(부동산 급매 v1.17 과 동일)을 띄운다.
     * 4줄: ⚙️ 세부 설정 · 🔑 API 입력 · 🔄 펌업 (업데이트) · ☕ 후원하기
     */
    private fun showSettingsPopup() {
        if (!::btnSettings.isInitialized) return
        settingsPopup?.dismiss()
        val content = LayoutInflater.from(this).inflate(R.layout.popup_settings_menu, null)
        val density = resources.displayMetrics.density
        val popupWidth = (220 * density).toInt()
        val popup = PopupWindow(
            content,
            popupWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.elevation = 12f * density
        content.findViewById<View>(R.id.menuDetail).setOnClickListener {
            popup.dismiss()
            openSettingsPanel(PANEL_DETAIL)
        }
        content.findViewById<View>(R.id.menuApi).setOnClickListener {
            popup.dismiss()
            openSettingsPanel(PANEL_API)
        }
        content.findViewById<View>(R.id.menuUpdate).setOnClickListener {
            popup.dismiss()
            openSettingsPanel(PANEL_UPDATE)
        }
        content.findViewById<View>(R.id.menuSupport).setOnClickListener {
            popup.dismiss()
            openSettingsPanel(PANEL_SUPPORT)
        }
        popup.setOnDismissListener { settingsPopup = null }
        settingsPopup = popup
        // ⚙️ 버튼 오른쪽 끝에 맞춰 그 바로 아래(6dp)에 띄운다
        val xOffset = btnSettings.width - popupWidth
        popup.showAsDropDown(btnSettings, xOffset, (6 * density).toInt())
    }

    /** ⚙️ 드롭다운에서 고른 설정 패널을 연다. */
    private fun openSettingsPanel(panel: String) {
        if (!::settingsOverlay.isInitialized) return
        settingsOverlay.visibility = View.VISIBLE
        selectSettingsPanel(panel)
        updateCrashSummary()
        // v6.6: 세부 설정을 열 때 순정 내비 알림 연동 1줄 진단을 최신으로 갱신한다.
        hideKeyboard()
    }

    /** 설정 패널 하나만 보이게 하고 탭 색을 맞춘다. */
    private fun selectSettingsPanel(panel: String) {
        if (!::panelDetail.isInitialized) return
        panelDetail.visibility = if (panel == PANEL_DETAIL) View.VISIBLE else View.GONE
        panelApi.visibility = if (panel == PANEL_API) View.VISIBLE else View.GONE
        panelUpdate.visibility = if (panel == PANEL_UPDATE) View.VISIBLE else View.GONE
        panelSupport.visibility = if (panel == PANEL_SUPPORT) View.VISIBLE else View.GONE
        styleSettingsTab(tabDetail, panel == PANEL_DETAIL)
        styleSettingsTab(tabApi, panel == PANEL_API)
        styleSettingsTab(tabUpdate, panel == PANEL_UPDATE)
        styleSettingsTab(tabSupport, panel == PANEL_SUPPORT)
        try { settingsScroll.scrollTo(0, 0) } catch (_: Exception) {}
    }

    private fun styleSettingsTab(tab: Button, selected: Boolean) {
        tab.setBackgroundResource(if (selected) R.drawable.bg_tab_on else R.drawable.bg_tab_off)
        tab.setTextColor(if (selected) 0xFF000000.toInt() else 0xFFE0E0E0.toInt())
    }

    private fun closeSettings() {
        if (::settingsOverlay.isInitialized) settingsOverlay.visibility = View.GONE
        // v4.5: 설정 창을 닫아 지도로 돌아오는 순간 메인 헤더 칩·`길안내 시작` 버튼 상태를 실제 서비스 상태로 다시 맞춘다.
        syncStreamingStateOnResume()
    }

    /**
     * v5.8 (2): 상단 ← 버튼 / 시스템 Back — 하위 설정(세부 설정·API 입력·펌업·후원)에서
     * 앱 초기 화면으로 빠져나가지 않고 **직전 단계(⚙️ 설정 드롭다운)** 로 복귀한다.
     */
    private fun settingsBackPressed() {
        val overlayVisible = ::settingsOverlay.isInitialized && settingsOverlay.visibility == View.VISIBLE
        val action = SettingsBackNavigator.onBack(overlayVisible, settingsPopup?.isShowing == true)
        when (action) {
            SettingsBackAction.REOPEN_SETTINGS_POPUP -> {
                closeSettings()
                showSettingsPopup()
            }
            SettingsBackAction.DISMISS_POPUP -> {
                settingsPopup?.dismiss()
                settingsPopup = null
            }
            SettingsBackAction.EXIT -> {
                // v6.0 R7-01: 콜백을 잠시 끄고 기본 Back(앱 종료)으로 넘긴다 — 무한 재진입 방지
                backCallback?.isEnabled = false
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    override fun onBackPressed() {
        // v5.8 (2): 시스템 Back 도 같은 규칙 — 하위 설정이면 직전 단계(설정)로 복귀
        settingsBackPressed()
    }

    private var backCallback: OnBackPressedCallback? = null

    /** v4.4: 세부 설정 → 집·회사 저장 편집 (집/회사 각각 위치 변경·삭제 시트를 연다). */
    private fun showHomeWorkEditMenu() {
        val items = arrayOf(
            "${HomeWorkSlot.HOME.emoji} ${HomeWorkSlot.HOME.defaultLabel} 위치 변경·삭제",
            "${HomeWorkSlot.WORK.emoji} ${HomeWorkSlot.WORK.defaultLabel} 위치 변경·삭제"
        )
        AlertDialog.Builder(this)
            .setTitle("집 · 회사 저장 편집")
            .setItems(items) { _, which ->
                pendingHomeWorkSave = null
                showHomeWorkSheet(if (which == 0) HomeWorkSlot.HOME else HomeWorkSlot.WORK)
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    /** v4.4: 세부 설정 → 내 제보 내역 보기 — 이동식 카메라·제한속도·어린이보호구역·차선 보정 제보. */
    private fun showReportHistoryDialog() {
        val sb = StringBuilder()
        val mobile = try { MobileCameraStore(File(filesDir, MobileCameraStore.FILE_NAME)).active() } catch (_: Exception) { emptyList() }
        sb.append("📷 이동식 카메라 제보 ${mobile.size}건 (30일 유지)\n")
        mobile.take(30).forEach { r ->
            val whenText = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.KOREA).format(java.util.Date(r.reportedAtMs))
            sb.append("  · ${whenText}  ${String.format(java.util.Locale.US, "%.5f, %.5f", r.lat, r.lng)}")
            if (r.limitKmh > 0) sb.append("  제한 ${r.limitKmh}km/h")
            sb.append("\n")
        }
        val speedLimits = try { SpeedLimitOverridePrefs.get(this).all() } catch (_: Exception) { emptyList() }
        sb.append("\n🚦 제한속도 제보 ${speedLimits.size}건\n")
        speedLimits.take(30).forEach { o ->
            sb.append("  · ${String.format(java.util.Locale.US, "%.5f, %.5f", o.lat, o.lng)} → ${o.limitKmh}km/h")
            if (o.roadName.isNotBlank()) sb.append("  ${o.roadName}")
            sb.append("\n")
        }
        val school = try { UserSchoolZoneOverridePrefs.get(this).all() } catch (_: Exception) { emptyList() }
        sb.append("\n🚸 어린이보호구역 제보 ${school.size}건\n")
        school.take(30).forEach { o ->
            sb.append("  · ${String.format(java.util.Locale.US, "%.5f, %.5f", o.lat, o.lng)}  ${if (o.add) "등록" else "해제"}\n")
        }
        val lanes = try { UserLaneOverridePrefs.get(this).all() } catch (_: Exception) { emptyList() }
        sb.append("\n↱ 차선 보정 제보 ${lanes.size}건\n")
        lanes.take(30).forEach { o ->
            sb.append("  · ${String.format(java.util.Locale.US, "%.5f, %.5f", o.lat, o.lng)}  ${o.laneNumber}차로 ${o.code}\n")
        }
        if (mobile.isEmpty() && speedLimits.isEmpty() && school.isEmpty() && lanes.isEmpty()) {
            sb.append("\n아직 제보한 내역이 없습니다. 길안내 중 [📷 카메라 제보]·[🚦 속도 제보]·음성 제보로 등록한 내역이 여기에 표시됩니다.")
        }
        val text = sb.toString().trimEnd()
        val builder = AlertDialog.Builder(this)
            .setTitle("📋 내 제보 내역")
            .setMessage(text)
            .setPositiveButton("복사") { _, _ -> copyToClipboard("Balni 내비 제보 내역", text); Toast.makeText(this, "제보 내역을 복사했습니다", Toast.LENGTH_SHORT).show() }
            .setNegativeButton("닫기", null)
        // v0.70 (MC-01): 이동식 카메라 제보 삭제 UI — 최근 1건을 지운다(예전에는 삭제 방법이 없었다)
        if (mobile.isNotEmpty()) {
            builder.setNeutralButton("📷 이동식 최근 1건 삭제") { _, _ ->
                try {
                    val store = MobileCameraStore(File(filesDir, MobileCameraStore.FILE_NAME))
                    val latest = store.active().firstOrNull()
                    if (latest != null) {
                        store.remove(latest)
                        Toast.makeText(this, "이동식 카메라 제보 1건을 삭제했습니다", Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Exception) {}
                showReportHistoryDialog()
            }
        }
        builder.show()
    }

    /** v4.4: 세부 설정 → 자체 크래시 기록 보기 (최근 기록 · 복사 · 지우기). */
    private fun showCrashLogDialog() {
        val text = CrashRecorder.read(this)
        val body = if (text.isBlank()) "최근 오류 기록이 없습니다." else text.takeLast(12_000)
        val builder = AlertDialog.Builder(this)
            .setTitle("🛠 자체 크래시 기록")
            .setMessage(body)
            .setNegativeButton("닫기", null)
        if (text.isNotBlank()) {
            builder.setPositiveButton("복사") { _, _ ->
                copyToClipboard("Balni 내비 크래시 기록", text)
                Toast.makeText(this, "크래시 기록을 복사했습니다", Toast.LENGTH_SHORT).show()
            }
            builder.setNeutralButton("지우기") { _, _ ->
                CrashRecorder.clear(this)
                updateCrashSummary()
                Toast.makeText(this, "크래시 기록을 지웠습니다", Toast.LENGTH_SHORT).show()
            }
        }
        builder.show()
    }

    private fun updateCrashSummary() {
        if (!::crashSummaryText.isInitialized) return
        crashSummaryText.text = try { CrashRecorder.summary(this) } catch (_: Exception) { "최근 오류 기록 없음" }
    }

    private fun copyToClipboard(label: String, text: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val clip = ClipData.newPlainText(label, text)
            // v6.0 P5-18: API 키 클립에는 EXTRA_IS_SENSITIVE 를 붙여 클립보드 미리보기·접근을 제한한다
            try {
                clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            } catch (_: Exception) {}
            cm.setPrimaryClip(clip)
        } catch (_: Exception) {}
    }

    /** v6.0 P5-18: API 키 보기(원문)로 펼친 칸을 화면을 나갈 때 다시 가린다. */
    private fun maskAllApiKeys() {
        try {
            for ((edit, name) in apiKeyFields) {
                edit.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
                val toggleId = resources.getIdentifier("btnToggle_$name", "id", packageName)
                if (toggleId != 0) findViewById<Button>(toggleId)?.text = "👁️ 보기"
            }
        } catch (_: Exception) {}
    }

    // ── 후원 ──────────────────────────────────────────────────────────

    /** 후원 버튼: 카카오페이 송금 링크(기본값, `경로 API 설정`에서 변경 가능)를 바로 연다. */
    private fun onSponsorButtonClick() {
        val url = RouteApiSettings.loadSponsorUrl(this)
        if (url.isBlank()) {
            showSponsorUrlDialog("")
            return
        }
        openSponsorUrl(url)
    }

    private fun showSponsorUrlDialog(current: String) {
        val input = EditText(this).apply {
            hint = "https://... (카카오페이·토스 송금 링크 또는 후원 페이지)"
            setText(current)
            setSelection(text.length)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            maxLines = 1
        }
        AlertDialog.Builder(this)
            .setTitle("카카오페이 링크 설정")
            .setMessage("카카오페이·토스 송금 링크나 후원 페이지 주소를 입력하면 '커피 한 잔 후원하기' 버튼이 그 링크를 엽니다. 입력한 링크는 이 휴대폰에만 저장됩니다.")
            .setView(input)
            .setPositiveButton("저장하고 열기") { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isBlank()) {
                    Toast.makeText(this, "링크를 입력해 주세요", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val normalized = normalizeSponsorUrl(raw)
                if (normalized == null) {
                    Toast.makeText(this, "http:// 또는 https://로 시작하는 링크를 입력해 주세요", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                RouteApiSettings.saveSponsorUrl(this, normalized)
                etSponsorUrl.setText(normalized)
                openSponsorUrl(normalized)
            }
            .setNeutralButton("지우기") { _, _ ->
                RouteApiSettings.saveSponsorUrl(this, "")
                etSponsorUrl.setText("")
                Toast.makeText(this, "후원 링크를 지웠습니다", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun normalizeSponsorUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val candidate = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed
            else "https://$trimmed"
        return try {
            val uri = Uri.parse(candidate)
            val host = uri.host
            if (host.isNullOrBlank() || !host.contains(".")) null else candidate
        } catch (_: Exception) {
            null
        }
    }

    private fun openSponsorUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "링크를 열 수 없습니다: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private var apkProgressDialog: AlertDialog? = null

    private fun openApkPicker() {
        if (!bound || service == null) {
            Toast.makeText(this, "먼저 스트리밍을 시작하고 안경을 연결하세요", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/vnd.android.package-archive", "application/apk"))
        }
        try {
            startActivityForResult(Intent.createChooser(intent, "안경용 APK 선택"), RC_PICK_APK)
        } catch (e: Exception) {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), RC_PICK_APK)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC_PICK_APK && resultCode == RESULT_OK && data?.data != null) {
            sendApkToGlasses(data.data!!)
        }
    }

    private fun sendApkToGlasses(uri: Uri) {
        apkProgressDialog = AlertDialog.Builder(this)
            .setTitle("안경 앱 업데이트")
            .setMessage("APK 전송 중... 0%")
            .setCancelable(false)
            .show()
        service!!.sendApkToGlasses(
            uri,
            onProgress = { sent, total ->
                val pct = if (total > 0) (100 * sent / total) else 0
                apkProgressDialog?.setMessage("APK 전송 중... $pct%")
            },
            onDone = {
                apkProgressDialog?.dismiss()
                apkProgressDialog = null
                Toast.makeText(this, "APK를 보냈습니다. 안경에서 설치를 확인해 주세요.", Toast.LENGTH_LONG).show()
            },
            onError = { msg ->
                apkProgressDialog?.dismiss()
                apkProgressDialog = null
                Toast.makeText(this, "실패: $msg", Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun sendHotspotToGlasses() {
        val ssid = hotspotSsidInput.text.toString().trim()
        val pass = hotspotPassInput.text.toString()
        if (ssid.isBlank()) {
            Toast.makeText(this, "핫스팟 이름(SSID)을 입력하세요", Toast.LENGTH_SHORT).show()
            return
        }
        if (!bound || service == null) {
            Toast.makeText(this, "먼저 스트리밍을 시작해 안경을 연결하세요", Toast.LENGTH_SHORT).show()
            return
        }
        service!!.sendWifiCreds(ssid, pass, true)
        Toast.makeText(this, "안경으로 보냈습니다. 안경이 Wi‑Fi에 연결합니다.", Toast.LENGTH_LONG).show()
    }

    override fun onResume() {
        super.onResume()
        backCallback?.isEnabled = true
        navMapView.onResume()
        try { vectorMapController?.onResume() } catch (_: Throwable) {}
        // v4.5: 화면이 다시 만들어졌거나 돌아온 경우에도 실제 서비스 상태와 화면을 맞춘다.
        syncStreamingStateOnResume()
        updateGlassesStatus()
        updateCrashSummary()
        // v5.5 (#15629): onResume 에서도 자동 연결을 확인한다 — 세션당 1회 가드로 중복 호출 0건
        maybeAutoConnectGlassesOnStart()
        refreshHomeWorkShortcuts()
        startLocationStatusTicker()
        if (bound) service?.uiCallback = navCallback
        val state = StreamingControlPolicy.state(streaming, bound, service != null)
        if (StreamingControlPolicy.isOn(state)) btAudioRouter.connectAudio()
        if (bound) updateCacheSizeText()
        refreshNavStartButtonEnabled()
    }

    override fun onPause() {
        super.onPause()
        stopLocationStatusTicker()
        // v6.0 P5-18: 화면을 나가면 펼쳐 둔 API 키를 다시 가린다
        maskAllApiKeys()
        navMapView.onPause()
        try { vectorMapController?.onPause() } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        stopLocationStatusTicker()
        uiStateHandler.removeCallbacks(streamingConnectTimeoutRunnable)
        uiStateHandler.removeCallbacks(navStartTimeoutRunnable)
        try { vectorMapController?.onDestroy() } catch (_: Throwable) {}
        btAudioRouter.release()
        wifiShareManager.release()
        if (bound) {
            try { unbindService(connection) } catch (_: Exception) {}
            bound = false
        }
        bindingRequested = false
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        try { vectorMapController?.onSaveInstanceState(outState) } catch (_: Throwable) {}
    }

    override fun onLowMemory() {
        super.onLowMemory()
        try { vectorMapController?.onLowMemory() } catch (_: Throwable) {}
    }

    // ── Glasses status · v4.5 스트리밍 상태 동기화 ─────────────────────────────

    /**
     * v4.5: 화면이 다시 만들어졌거나 다른 화면에서 돌아왔을 때 실제 서비스 상태와 화면 상태를 맞춘다.
     *
     * - 서비스는 살아 있는데 Activity 쪽 바인드·`streaming` 값만 잃은 경우: ON 으로 복원하고 다시 바인드한다.
     *   (v4.4 는 이 복원이 없어, 화면이 재생성되면 서비스가 돌고 있어도 스트리밍 버튼이 OFF 로 보였다.)
     * - 서비스가 이미 끝났는데 요청만 남은 경우: 연결 타임아웃을 넘겼으면 OFF 로 정리한다.
     */
    private fun syncStreamingStateOnResume() {
        val serviceAlive = HudStreamingService.isServiceRunning()
        val elapsed = if (streamingRequestedAtMs > 0L) System.currentTimeMillis() - streamingRequestedAtMs else 0L
        if (!streaming && StreamingControlPolicy.shouldRestoreOnResume(bound, bindingRequested, serviceAlive)) {
            streaming = true
            streamingRequestedAtMs = 0L
            bindStreamingService()
        } else if (StreamingControlPolicy.shouldResetOnResume(streaming, bound, bindingRequested, serviceAlive, elapsed)) {
            streaming = false
            streamingRequestedAtMs = 0L
            bindingRequested = false
        } else if (streaming && serviceAlive && !bound && !bindingRequested) {
            bindStreamingService()
        }
        updateStreamingUi(updateStatusLine = false)
        updateGlassesStatus()
        refreshNavStartButtonEnabled()
    }

    /** v4.5: 서비스에 바인드한다(이미 바인드·요청 중이면 중복 호출하지 않는다). */
    private fun bindStreamingService(): Boolean {
        if (bound) return true
        if (bindingRequested) return true
        val intent = Intent(this, HudStreamingService::class.java)
        return try {
            val ok = bindService(intent, connection, Context.BIND_AUTO_CREATE)
            bindingRequested = ok
            if (!ok) Log.w(TAG, "bindService returned false")
            ok
        } catch (e: Exception) {
            Log.w(TAG, "서비스 바인드 실패: ${e.message}")
            bindingRequested = false
            false
        }
    }

    private fun updateGlassesStatus() {
        if (!::glassesStatusText.isInitialized) return
        val prefs = getSharedPreferences(PREFS_GLASSES, MODE_PRIVATE)
        val savedName = prefs.getString("glasses_name", null)
        val state = StreamingControlPolicy.state(streaming, bound, service != null)
        glassesStatusText.text = StreamingControlPolicy.glassesStatusText(savedName, glassesBatteryPct, state, glassesClients)
        glassesStatusDot.setBackgroundResource(
            if (StreamingControlPolicy.isOn(state) && glassesClients > 0) R.drawable.bg_status_dot_connected
            else R.drawable.bg_status_dot_disconnected
        )
        btnScanGlasses.text = if (savedName != null) "변경" else "안경 페어링"
    }

    /** v6.4.1: 메인 화면 하단 `안경전송 N대 · 연결 단계` 한 줄 — 항상 표시(0대/1대 바로 확인) */
    private fun updateLinkStageUi() {
        if (!::linkStageText.isInitialized) return
        val svc = service
        linkStageText.text = when {
            svc != null -> svc.glassesLinkLabel()
            streaming -> StreamingControlPolicy.linkStageLine(glassesClients, "연결 중")
            else -> StreamingControlPolicy.linkStageLine(0, "안경 미연결")
        }
        linkStageText.setTextColor(
            if (glassesClients > 0) 0xFF66BB6A.toInt() else 0xFFFFB74D.toInt()
        )
    }

    /** v4.5: 메인 헤더 칩 버튼과 설정 펌업 탭의 상태 문구를 같은 상태 기계에서 함께 갱신한다. */
    private fun updateStreamingUi(updateStatusLine: Boolean = true) {
        val state = StreamingControlPolicy.state(streaming, bound, service != null)
        if (::btnStart.isInitialized) {
            btnStart.text = StreamingControlPolicy.chipLabel(state, glassesClients)
            btnStart.isEnabled = true
            btnStart.backgroundTintList = android.content.res.ColorStateList.valueOf(
                StreamingControlPolicy.chipBackgroundColor(state, glassesClients)
            )
            btnStart.setTextColor(StreamingControlPolicy.chipTextColor(state, glassesClients))
        }
        if (::streamingStatusText.isInitialized) {
            streamingStatusText.text = StreamingControlPolicy.settingsStatusLabel(state, glassesClients)
        }
        // v5.2 (#9): 헤더 안경 배터리 칩 — 미수신이면 🔋 --%
        headerBatteryText?.text = if (glassesBatteryPct in 0..100) "🔋 ${glassesBatteryPct}%" else "🔋 --%"
        if (updateStatusLine && ::statusText.isInitialized) {
            statusText.text = StreamingControlPolicy.statusLine(state, glassesClients)
        }
        updateLinkStageUi()
        refreshNavStartButtonEnabled()
    }

    /** v4.5: `길안내 시작` 대기 상태를 풀고 버튼을 지금 상태에 맞춘다. */
    private fun clearNavStartPending() {
        navStartPending = false
        navStartRequestedAtMs = 0L
        uiStateHandler.removeCallbacks(navStartTimeoutRunnable)
        refreshNavStartButtonEnabled()
    }

    /** v4.5: 목적지가 있고 경로 계산 대기 중이 아닐 때만 `길안내 시작` 을 활성화한다(서비스 준비 전이라도 눌러서 안내를 받을 수 있게 유지). */
    private fun refreshNavStartButtonEnabled() {
        if (!::btnNavigate.isInitialized) return
        btnNavigate.isEnabled = NavStartPolicy.isButtonEnabled(selectedDest != null, navStartPending)
    }

    /**
     * v2.17: 폰 앱에서 안경 연결을 끊는다 — 내비 정리 → 블루투스 오디오 해제 →
     * 서비스 언바인드·종료(onDestroy 에서 SPP 서버 소켓·안경 세션·위치 수신·WakeLock 종료) → 화면 초기화.
     */
    private fun stopStreamingAndDisconnect() {
        uiStateHandler.removeCallbacks(streamingConnectTimeoutRunnable)
        clearNavStartPending()
        // 1) 진행 중인 내비게이션이 있으면 정리한다(안경에 빈 경로·스텝 전송 포함).
        //    v2.23: 안경 연결을 끊는 것은 안내 중지가 아니므로 "길안내를 마칩니다."는 읽지 않는다(오디오도 함께 끊긴다).
        if (service?.navigationManager?.isNavigating == true) {
            try { service?.stopNavigation(announce = false) } catch (_: Exception) {}
        }
        resetNavUi()
        overlaysClearForDisconnect()
        // 2) 안경으로 나가던 TTS 오디오(A2DP·SCO)를 끊는다. TTS 객체는 살려 두어 재연결이 바로 된다.
        try { btAudioRouter.disconnectAudio() } catch (_: Exception) {}
        // 3) 서비스에 '끊기' 명령을 보내 SPP 서버 소켓·안경 세션·위치 수신·전경 알림을 닫는다.
        //    (알림 리스너가 서비스에 바인딩하고 있어 stopService 만으로는 onDestroy 가 불리지 않을 수 있다.)
        service?.uiCallback = null
        try {
            startService(Intent(this, HudStreamingService::class.java)
                .setAction(HudStreamingService.ACTION_DISCONNECT))
        } catch (_: Exception) {
            try { stopService(Intent(this, HudStreamingService::class.java)) } catch (_: Exception) {}
        }
        try { if (bound) unbindService(connection) } catch (_: Exception) {}
        bound = false
        bindingRequested = false
        service = null
        streaming = false
        streamingRequestedAtMs = 0L
        glassesClients = 0
        updateStreamingUi()
        updateGlassesStatus()
        refreshNavStartButtonEnabled()
        statusText.text = "안경 연결을 끊었습니다 — 다시 연결하려면 위쪽 📡 스트리밍 버튼"
        updateLinkStageUi()
        updateLocationStatusUi()
        Toast.makeText(this, "안경 연결을 끊었습니다", Toast.LENGTH_SHORT).show()
    }

    /** 연결을 끊을 때 안경 화면에 남을 수 있는 알림·과속 배지 오버레이를 지운다. */
    private fun overlaysClearForDisconnect() {
        navOverspeedText.visibility = View.GONE
        navTransitText.visibility = View.GONE
        navFullStepsPanel.visibility = View.GONE
        navSummaryPanel.visibility = View.GONE
        navChainText.visibility = View.GONE
    }

    // ── Search ─────────────────────────────────────────────────────────────

    private fun performSearch() {
        val query = searchInput.text.toString().trim()
        if (query.isBlank()) {
            // v2.19 → v0.74 (SEARCH-RECENT-01): 빈 검색어로 돋보기(🔍) 버튼만 탭하면
            //   에러/무반응 대신 최근 검색 기록(최대 10개·최신순)을 바로 펼쳐 탭 한 번으로 재선택하게 한다.
            btnSearch.isEnabled = true
            hideKeyboard()
            showRecentSearches()
            return
        }
        hideKeyboard()
        showingSaved = false
        btnShowSaved.text = "저장된 장소"
        showingRecent = false
        refreshRecentButton()
        // v2.16: "집/우리집/회사"처럼 저장된 위치 이름으로 검색하면 저장된 좌표를 바로 보여 준다.
        val savedSlot = HomeWorkVoiceMatcher.slotForPhrase(query)
        val savedPlace = savedSlot?.let { HomeWorkPlaces.load(this, it) }
        if (savedSlot != null && savedPlace != null) {
            val result = SearchResult(
                "${savedSlot.emoji} ${savedPlace.displayName()}".trim(), savedPlace.lat, savedPlace.lng
            )
            searchResultsList = listOf(result)
            setResultsList(listOf(result.displayName), false)
            searchResults.visibility = View.VISIBLE
            adjustListHeight()
            setSearchStatus("저장된 ${savedSlot.emoji} ${savedSlot.defaultLabel} 위치", false)
            statusText.text = "저장된 ${savedSlot.defaultLabel} 위치 ${savedPlace.lat}, ${savedPlace.lng}"
            return
        }
        btnSearch.isEnabled = false
        setSearchStatus("검색 중... \"$query\"", false)
        statusText.text = "검색 중..."

        Thread {
            try {
                val keys = RouteApiSettings.load(this)
                val locPair = if (bound && service != null) service!!.getLastLocation() else Pair(0.0, 0.0)
                val centerLat = locPair.first
                val centerLng = locPair.second
                val merged = ArrayList<SearchResult>()
                val errors = ArrayList<String>()
                var tmapAdded = 0
                var naverAdded = 0
                var osmAdded = 0
                var kakaoAdded = 0

                fun addAll(list: List<SearchResult>): Int {
                    var added = 0
                    for (r in list) {
                        if (merged.none { samePlace(it, r) }) {
                            merged.add(r)
                            added++
                        }
                    }
                    return added
                }

                // v5.3 (#6): 카카오 로컬(공식 키워드 검색) — REST 키가 있고 카카오맵(지도/로컬) 사용 설정이 켜져 있을 때만 동작한다.
                //   설정이 꺼진 앱이면 403(OPEN_MAP_AND_LOCAL) → 이 세션에서는 건넌다(다른 검색원은 그대로 동작).
                if (keys.hasKakao && !kakaoLocalDisabled) {
                    try {
                        val kakao = KakaoLocalClient.search(query, keys.kakaoRestKey, centerLat, centerLng)
                        kakaoAdded = addAll(kakao)
                    } catch (e: KakaoLocalUnavailableException) {
                        kakaoLocalDisabled = true
                        errors.add("카카오 ${e.message?.take(60)}")
                    } catch (e: Exception) {
                        errors.add("카카오 ${e.message?.take(60)}")
                    }
                }

                // 1) TMAP POI 통합검색 우선 — 상호·식당·역명 같은 한국 장소 이름
                if (keys.hasTmap) {
                    try {
                        val poi = TmapClient.searchPoi(query, keys.tmapKey, centerLat, centerLng)
                        tmapAdded = addAll(poi)
                    } catch (e: Exception) {
                        errors.add("TMAP ${e.message?.take(60)}")
                    }
                }
                // 2) 네이버 주소 검색(Geocoding)도 함께 보강
                if (keys.hasNaver) {
                    try {
                        val naver = NaverGeocodeClient.search(query, keys.naverClientId, keys.naverClientSecret)
                        naverAdded = addAll(naver)
                    } catch (e: Exception) {
                        errors.add("네이버 ${e.message?.take(60)}")
                    }
                }
                // 3) 위 결과가 없으면 무료 Nominatim(OpenStreetMap)으로 대체 검색
                if (merged.isEmpty()) {
                    try {
                        val osm = NominatimClient.search(query)
                        osmAdded = addAll(osm)
                    } catch (e: Exception) {
                        errors.add("OSM ${e.message?.take(60)}")
                    }
                }
                // v6.3 지시 5: "주변 …" 검색은 단계 반경(1km→3km→전국 / 차량·EV 3km→10km→전국) + 가까운 순 + 거리 표기
                var nearbyStage: String? = null
                var results: List<SearchResult> = merged
                if (NearbySearchPolicy.isNearbyQuery(query) && (centerLat != 0.0 || centerLng != 0.0)) {
                    // 지시 5①: 고유 지명·시설명은 2회 API 낭비 없이 바로 전국 검색
                    val nearbyName = NearbySearchPolicy.nearbyQuery(query)
                    val directNationwide = com.rokid.hud.shared.guide.NearbyRadiusPolicy.isUniqueLandmark(nearbyName)
                    val stagedList: List<SearchResult>
                    if (directNationwide) {
                        nearbyStage = "전국"
                        stagedList = merged.sortedBy { haversineM(centerLat, centerLng, it.lat, it.lng) }
                    } else {
                        val (stage, sList) = NearbySearchPolicy.staged(merged, travelMode.key, false) { r ->
                            haversineM(centerLat, centerLng, r.lat, r.lng)
                        }
                        nearbyStage = stage
                        stagedList = sList
                    }
                    // 가까운 순 유지 + 거리 표기(`127m`, `1.2km`)
                    results = stagedList.map { r ->
                        val d = haversineM(centerLat, centerLng, r.lat, r.lng)
                        r.copy(displayName = NearbySearchPolicy.label(r.displayName, d), distanceM = d)
                    }
                }
                results = results.take(15)
                runOnUiThread {
                    searchResultsList = ArrayList(results)
                    if (results.isEmpty()) {
                        val detail = if (errors.isNotEmpty()) " (${errors.joinToString(" · ")})" else ""
                        val msg = "검색 결과가 없습니다$detail"
                        setSearchStatus(msg, true)
                        statusText.text = msg
                        searchResults.visibility = View.GONE
                    } else {
                        setResultsList(results.map { it.displayName }, false)
                        searchResults.visibility = View.VISIBLE
                        adjustListHeight()
                        val sources = ArrayList<String>()
                        if (kakaoAdded > 0) sources.add("카카오")
                        if (tmapAdded > 0) sources.add("TMAP")
                        if (naverAdded > 0) sources.add("네이버")
                        if (osmAdded > 0) sources.add("OSM")
                        val src = if (sources.isEmpty()) "" else " · ${sources.joinToString("+")}"
                        val msg = "검색 결과 ${results.size}개$src"
                        setSearchStatus(msg, false)
                        statusText.text = msg
                    }
                    btnSearch.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    val msg = "검색 오류: ${e.message}"
                    setSearchStatus(msg, true)
                    statusText.text = msg
                    btnSearch.isEnabled = true
                }
            }
        }.start()
    }

    /** 검색창 바로 아래에 보이는 검색 상태 문구(검색 중... / 결과 개수 / 결과 없음). */
    private fun setSearchStatus(text: String, isError: Boolean) {
        searchStatusText.text = text
        searchStatusText.setTextColor(if (isError) 0xFFFF8A80.toInt() else 0xFF9E9E9E.toInt())
        searchStatusText.visibility = View.VISIBLE
    }

    /** 같은 장소인지: 이름이 같거나 30m 이내이면서 이름이 서로 포함될 때. */
    private fun samePlace(a: SearchResult, b: SearchResult): Boolean {
        if (a.displayName == b.displayName) return true
        if (distanceMeters(a.lat, a.lng, b.lat, b.lng) > 30.0) return false
        val an = a.displayName.substringBefore(",").trim()
        val bn = b.displayName.substringBefore(",").trim()
        if (an.isBlank() || bn.isBlank()) return false
        return an.equals(bn, ignoreCase = true) || a.displayName.contains(bn) || b.displayName.contains(an)
    }

    private fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dp / 2) * Math.sin(dp / 2) +
            Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2)
        return r * 2 * Math.asin(Math.sqrt(a))
    }

    // ── Saved places ───────────────────────────────────────────────────────

    private fun toggleSavedPlaces() {
        if (showingSaved && searchResults.visibility == View.VISIBLE) {
            searchResults.visibility = View.GONE
            showingSaved = false
            btnShowSaved.text = "저장된 장소"
            return
        }
        showingRecent = false
        refreshRecentButton()
        showingSaved = true
        savedPlacesList = savedPlacesManager.getAll()
        if (savedPlacesList.isEmpty()) {
            Toast.makeText(this, "저장된 장소가 없습니다", Toast.LENGTH_SHORT).show()
            searchResults.visibility = View.GONE
            return
        }
        setResultsList(savedPlacesList.map { it.name }, true)
        searchResults.visibility = View.VISIBLE
        adjustListHeight()
        btnShowSaved.text = "저장된 장소 숨기기"
        statusText.text = "저장된 장소 ${savedPlacesList.size}개"

        searchResults.setOnItemLongClickListener { _, _, pos, _ ->
            if (showingSaved && pos < savedPlacesList.size) {
                val place = savedPlacesList[pos]
                savedPlacesManager.delete(place)
                Toast.makeText(this, "삭제됨: ${place.name}", Toast.LENGTH_SHORT).show()
                toggleSavedPlaces()
                true
            } else false
        }
    }

    private fun saveCurrentPlace() {
        val dest = selectedDest ?: return
        val parts = dest.displayName.split(",").map { it.trim() }
        val shortName = if (parts.size >= 2) parts.take(3).joinToString(", ") else dest.displayName
        savedPlacesManager.save(SavedPlace(shortName, dest.lat, dest.lng))
        Toast.makeText(this, "저장됨: $shortName", Toast.LENGTH_SHORT).show()
        btnSavePlace.text = "저장됨"
        btnSavePlace.isEnabled = false
    }

    // ── 최근 검색 (v2.19: 최대 10개) ───────────────────────────────────────────

    /** `🕒 최근 검색` 버튼 문구를 현재 상태(닫기 / 개수)에 맞게 다시 그린다. */
    private fun refreshRecentButton() {
        if (!::btnShowRecent.isInitialized) return
        val count = recentSearchesManager.getAll().size
        btnShowRecent.text = when {
            showingRecent -> "🕒 최근 검색 닫기"
            count > 0 -> "🕒 최근 검색 ($count)"
            else -> "🕒 최근 검색"
        }
    }

    private fun toggleRecentSearches() {
        if (showingRecent && searchResults.visibility == View.VISIBLE) {
            hideRecentSearches()
            return
        }
        showRecentSearches()
    }

    private fun hideRecentSearches() {
        showingRecent = false
        searchResults.visibility = View.GONE
        searchResults.setOnItemLongClickListener(null)
        refreshRecentButton()
    }

    /**
     * 최근 검색 최대 10개를 최신 순으로 보여 준다.
     * 항목을 탭하면 그 목적지를 바로 선택(이동 수단 고르고 내비 시작), 길게 누르면 그 기록·전체 삭제.
     */
    private fun showRecentSearches() {
        // v0.74 (SEARCH-RECENT-01): 최신순 최대 10개만 — 돋보기 한 번으로 바로 재선택할 수 있게
        recentSearchesList = recentSearchesManager.getAll()
            .sortedByDescending { it.searchedAt }
            .take(RecentSearchStore.MAX_ITEMS)
        showingSaved = false
        btnShowSaved.text = "저장된 장소"
        if (recentSearchesList.isEmpty()) {
            showingRecent = false
            searchResults.visibility = View.GONE
            searchResults.setOnItemLongClickListener(null)
            refreshRecentButton()
            setSearchStatus("최근 검색 기록이 없습니다 — 장소를 검색해 목적지를 고르면 최대 10개까지 여기에 쌓입니다", false)
            return
        }
        showingRecent = true
        refreshRecentButton()
        setResultsList(recentSearchesList.map { it.displayName() }, false, isRecent = true)
        searchResults.visibility = View.VISIBLE
        // v2.19: 최근 검색은 최대 10개까지 한 화면 목록으로 보여 준다(더 길면 목록 안에서 스크롤).
        adjustListHeight(RecentSearchStore.MAX_ITEMS)
        setSearchStatus("최근 검색 ${recentSearchesList.size}개 — 탭하면 목적지 선택, 길게 누르면 삭제", false)
        statusText.text = "최근 검색 ${recentSearchesList.size}개"
        searchResults.setOnItemLongClickListener { _, _, pos, _ ->
            if (!showingRecent) return@setOnItemLongClickListener false
            val item = recentSearchesList.getOrNull(pos) ?: return@setOnItemLongClickListener false
            showRecentItemActions(item)
            true
        }
    }

    /** 최근 검색 한 건 길게 누르기 — 이 기록 삭제 / 전체 삭제. */
    private fun showRecentItemActions(item: RecentSearch) {
        AlertDialog.Builder(this)
            .setTitle(item.displayName())
            .setItems(arrayOf("이 기록 삭제", "최근 검색 전체 삭제")) { _, which ->
                when (which) {
                    0 -> {
                        recentSearchesManager.remove(item)
                        Toast.makeText(this, "삭제됨: ${item.displayName()}", Toast.LENGTH_SHORT).show()
                        showRecentSearches()
                    }
                    1 -> confirmClearRecentSearches()
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun confirmClearRecentSearches() {
        val count = recentSearchesManager.getAll().size
        AlertDialog.Builder(this)
            .setTitle("최근 검색 전체 삭제")
            .setMessage("최근 검색 기록 ${count}개를 모두 지울까요?")
            .setPositiveButton("전체 삭제") { _, _ ->
                recentSearchesManager.clear()
                hideRecentSearches()
                setSearchStatus("최근 검색 기록을 모두 지웠습니다", false)
                Toast.makeText(this, "최근 검색 기록을 모두 지웠습니다", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ── 우리집 · 회사 원터치 (v2.16) ─────────────────────────────────────────

    /** 저장된 위치가 있으면 카드에 주소를, 없으면 "탭해서 저장"을 보여 준다. */
    private fun refreshHomeWorkShortcuts() {
        val candidate = try { PlaceFrequencyPrefs.get(this).topCandidate() } catch (_: Exception) { null }
        updateShortcutCard(HomeWorkSlot.HOME, homeShortcutTitle, homeShortcutSubtitle, candidate)
        updateShortcutCard(HomeWorkSlot.WORK, workShortcutTitle, workShortcutSubtitle, candidate)
    }

    private fun updateShortcutCard(
        slot: HomeWorkSlot,
        title: TextView,
        subtitle: TextView,
        candidate: PlaceFrequencyEntry? = null
    ) {
        val place = HomeWorkPlaces.load(this, slot)
        title.text = "${slot.emoji} ${slot.defaultLabel}"
        if (place == null) {
            // v3.6: 자주 검색·도착한 후보가 있으면 저장 제안 배지를 보여 준다.
            if (candidate != null) {
                val name = candidate.name.substringBefore(",").trim().take(14)
                subtitle.text = "\u2B50 자주 찾음: $name (${candidate.score}점) · 탭해서 저장"
                subtitle.setTextColor(0xFFFFD54F.toInt())
            } else {
                subtitle.text = "탭해서 저장"
                subtitle.setTextColor(0xFF9E9E9E.toInt())
            }
        } else {
            val addr = place.address.ifBlank { String.format(java.util.Locale.US, "%.5f, %.5f", place.lat, place.lng) }
            subtitle.text = "$addr · 길게 눌러 변경"
            subtitle.setTextColor(0xFF81C784.toInt())
        }
    }

    /**
     * 한 번 탭: 저장된 위치로 **바로** 안내를 시작한다.
     * v3.6: 아직 저장 전이면 — 선택된 목적지가 있으면 즉시 집/회사로 저장하고,
     *       없으면 자주 찾는 후보를 제안(이력 있을 때)하거나 저장 시트를 연다.
     */
    private fun onHomeWorkShortcutTapped(slot: HomeWorkSlot) {
        pendingHomeWorkSave = null
        val place = HomeWorkPlaces.load(this, slot)
        if (place == null) {
            val dest = selectedDest
            if (dest != null) {
                HomeWorkPlaces.save(this, slot, HomeWorkPlace(slot.defaultLabel, dest.displayName, dest.lat, dest.lng))
                refreshHomeWorkShortcuts()
                Toast.makeText(this, "${slot.emoji} ${slot.defaultLabel}(으)로 저장됨 · 다시 누르면 바로 안내합니다", Toast.LENGTH_LONG).show()
                return
            }
            val cand = try { PlaceFrequencyPrefs.get(this).topCandidate() } catch (_: Exception) { null }
            if (cand != null) {
                AlertDialog.Builder(this)
                    .setTitle("${slot.emoji} 자주 찾는 곳을 ${slot.defaultLabel}(으)로 저장")
                    .setMessage("${cand.name}\n(검색 ${cand.searches}회 · 도착 ${cand.arrivals}회)\n이 곳을 ${slot.defaultLabel}(으)로 저장할까요?")
                    .setPositiveButton("저장") { _, _ ->
                        HomeWorkPlaces.save(this, slot, HomeWorkPlace(slot.defaultLabel, cand.name, cand.lat, cand.lng))
                        refreshHomeWorkShortcuts()
                        Toast.makeText(this, "${slot.emoji} ${slot.defaultLabel} 저장됨", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("다른 곳 선택") { _, _ -> showHomeWorkSheet(slot) }
                    .show()
                return
            }
            showHomeWorkSheet(slot)
            return
        }
        // v6.8 (A-09): 우리집·회사 터치도 일반 검색과 **같은 시작 흐름** — 장소 시트(도착) → 이동수단 선택 →
        //   길안내/모의주행 선택 후 진행한다(바로 경로·안내 시작하지 않는다).
        val dest = SearchResult("${slot.emoji} ${place.displayName()}".trim(), place.lat, place.lng)
        pendingPlaceQuery = place.displayName()
        pendingPlaceRecordRecent = false
        showingRecent = false
        searchResults.visibility = View.GONE
        refreshRecentButton()
        showPlaceSheet(dest)
    }

    /** 목적지를 카드에 넣고 현재 이동 수단(차량/도보/대중교통)으로 바로 경로를 계산해 안내한다. */
    private fun startNavigationTo(dest: SearchResult) {
        selectedDest = dest
        // v2.22: 목적지를 새로 고르면 이전 경유지는 지운다.
        selectedWaypoints.clear()
        renderWaypointChips()
        addingWaypoint = false
        showingSaved = false
        showingRecent = false
        refreshRecentButton()
        pendingHomeWorkSave = null
        btnShowSaved.text = "저장된 장소"
        searchResults.visibility = View.GONE
        service?.cancelVoicePrompt()
        routeDestText.text = dest.displayName
        clearTransitChain()
        resetTransitOptionsUi()
        routeCard.visibility = View.VISIBLE
        hideNavUi()
        refreshNavStartButtonEnabled()
        btnSavePlace.text = "저장"
        btnSavePlace.isEnabled = true
        if (!bound || service == null) {
            routeInfoText.text = "이동 수단: ${travelMode.labelKo} — 위쪽 📡 스트리밍 버튼을 누르면 이 목적지로 안내합니다"
            Toast.makeText(this, "먼저 스트리밍을 켜세요 — 켜면 바로 안내합니다", Toast.LENGTH_LONG).show()
            return
        }
        startNavigation()
    }

    /**
     * 저장·변경·삭제 시트 (탭: 저장 전이면 열림, 길게 누르기: 언제든 열림)
     *
     * v2.19 수정: 예전에는 `setMessage(...)`와 `setItems(...)`를 한 다이얼로그에 함께 걸었는데,
     * 그러면 안내문만 보이고 `📍 현재 위치로 저장` / `🔍 장소 검색해서 저장` 항목이 표시되지 않아
     * (사용자: "우리집,회사 저장이 안 되네") 저장을 아예 할 수 없었다.
     * 이제 커스텀 뷰(dialog_home_work.xml)의 항목 행을 직접 달아 항상 보이고 탭되게 한다.
     */
    private fun showHomeWorkSheet(slot: HomeWorkSlot) {
        val saved = HomeWorkPlaces.load(this, slot)
        val label = slot.defaultLabel
        val view = layoutInflater.inflate(R.layout.dialog_home_work, null)
        val hint = view.findViewById<TextView>(R.id.dialogHomeWorkHint)
        val itemCurrent = view.findViewById<TextView>(R.id.dialogHomeWorkCurrent)
        val itemSearch = view.findViewById<TextView>(R.id.dialogHomeWorkSearch)
        val itemDelete = view.findViewById<TextView>(R.id.dialogHomeWorkDelete)

        if (saved == null) {
            hint.text = "한 번 저장하면 ${slot.emoji} $label 버튼을 누를 때마다 $label(으)로 바로 안내를 시작합니다.\n" +
                "지금 있는 곳을 그대로 저장하거나, 장소를 검색해서 저장하세요."
            itemCurrent.text = "\uD83D\uDCCD 현재 위치로 저장"
            itemSearch.text = "\uD83D\uDD0D 장소 검색해서 저장"
            itemDelete.visibility = View.GONE
        } else {
            val addr = saved.address.ifBlank { String.format(java.util.Locale.US, "%.5f, %.5f", saved.lat, saved.lng) }
            hint.text = "저장된 위치: $addr\n버튼을 한 번 누르면 이 위치로 바로 안내합니다."
            itemCurrent.text = "\uD83D\uDCCD 현재 위치로 변경"
            itemSearch.text = "\uD83D\uDD0D 장소 검색해서 변경"
            itemDelete.text = "\uD83D\uDDD1 저장된 위치 삭제"
            itemDelete.visibility = View.VISIBLE
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("${slot.emoji} $label 위치 " + if (saved == null) "저장" else "변경")
            .setView(view)
            .setNegativeButton("취소", null)
            .create()
        itemCurrent.setOnClickListener {
            dialog.dismiss()
            saveCurrentLocationAs(slot)
        }
        itemSearch.setOnClickListener {
            dialog.dismiss()
            startSearchToSave(slot)
        }
        itemDelete.setOnClickListener {
            dialog.dismiss()
            confirmDeleteHomeWork(slot)
        }
        dialog.show()
    }

    /** 위도·경도가 실제 좌표인지 (0,0 은 "아직 위치 없음"). */
    private fun isValidLocation(loc: Pair<Double, Double>?): Boolean {
        if (loc == null) return false
        if (loc.first == 0.0 && loc.second == 0.0) return false
        return Math.abs(loc.first) <= 90.0 && Math.abs(loc.second) <= 180.0
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** 안드로이드 기본 LocationManager 가 들고 있는 마지막 위치 중 가장 최근 것. */
    private fun lastKnownFromLocationManager(): Pair<Double, Double>? {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return null
        var best: android.location.Location? = null
        for (provider in listOf(
            android.location.LocationManager.GPS_PROVIDER,
            android.location.LocationManager.NETWORK_PROVIDER,
            android.location.LocationManager.PASSIVE_PROVIDER
        )) {
            val loc = try { lm.getLastKnownLocation(provider) } catch (e: Exception) { null } ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        return best?.let { Pair(it.latitude, it.longitude) }
    }

    /**
     * v2.19: 스트리밍을 시작하지 않았어도 현재 위치를 읽는다.
     * 1) 스트리밍 서비스의 마지막 위치 → 2) Fused 마지막 위치 → 3) LocationManager 마지막 위치
     * 4) 그래도 없으면(Android 11+) Fused 에 현재 위치를 한 번 요청하고 최대 12초 기다린다.
     */
    private fun resolveCurrentLocation(onResult: (Pair<Double, Double>?) -> Unit) {
        val serviceLoc = service?.getLastLocation()
        if (isValidLocation(serviceLoc)) {
            onResult(serviceLoc)
            return
        }
        val lmLoc = lastKnownFromLocationManager()
        if (isValidLocation(lmLoc)) {
            onResult(lmLoc)
            return
        }
        if (!hasLocationPermission()) {
            onResult(null)
            return
        }
        val fused = try {
            LocationServices.getFusedLocationProviderClient(this)
        } catch (e: Exception) {
            null
        } ?: run {
            onResult(null)
            return
        }
        try {
            fused.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null && isValidLocation(Pair(loc.latitude, loc.longitude))) {
                        onResult(Pair(loc.latitude, loc.longitude))
                    } else {
                        requestSingleFix(fused, onResult)
                    }
                }
                .addOnFailureListener { requestSingleFix(fused, onResult) }
        } catch (e: SecurityException) {
            onResult(null)
        }
    }

    /** 캐시된 위치가 없을 때 한 번만 현재 위치를 요청한다(12초 안에 안 오면 포기). */
    private fun requestSingleFix(
        fused: com.google.android.gms.location.FusedLocationProviderClient,
        onResult: (Pair<Double, Double>?) -> Unit
    ) {
        val lmLoc = lastKnownFromLocationManager()
        if (isValidLocation(lmLoc)) {
            onResult(lmLoc)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null)
            return
        }
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        val done: (Pair<Double, Double>?) -> Unit = { p -> if (answered.compareAndSet(false, true)) onResult(p) }
        Handler(Looper.getMainLooper()).postDelayed({ done(null) }, 12_000L)
        try {
            fused.getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc != null && isValidLocation(Pair(loc.latitude, loc.longitude))) {
                        done(Pair(loc.latitude, loc.longitude))
                    } else {
                        done(null)
                    }
                }
                .addOnFailureListener { done(null) }
        } catch (e: Exception) {
            done(null)
        }
    }

    /**
     * 현재 GPS 위치를 그대로 우리집/회사로 저장한다 (주소는 역지오코딩, 실패하면 좌표 문구).
     * v2.19: 스트리밍 전에도 저장되도록 서비스 위치가 없으면 Fused·LocationManager 마지막 위치를 쓴다.
     */
    private fun saveCurrentLocationAs(slot: HomeWorkSlot) {
        Toast.makeText(this, "현재 위치를 확인하는 중...", Toast.LENGTH_SHORT).show()
        resolveCurrentLocation { loc ->
            runOnUiThread {
                if (!isValidLocation(loc) || loc == null) {
                    Toast.makeText(
                        this,
                        "현재 위치를 확인하지 못했습니다. 폰 GPS(위치)를 켜고 잠시 뒤 다시 눌러 주세요. 위쪽 📡 스트리밍을 켜면 더 정확합니다",
                        Toast.LENGTH_LONG
                    ).show()
                    return@runOnUiThread
                }
                val lat = loc.first
                val lng = loc.second
                Toast.makeText(this, "현재 위치를 ${slot.defaultLabel}(으)로 저장하는 중...", Toast.LENGTH_SHORT).show()
                Thread {
                    val address = try { NominatimClient.reverse(lat, lng) } catch (e: Exception) { null }
                    runOnUiThread {
                        val addr = address?.takeIf { it.isNotBlank() }
                            ?: String.format(java.util.Locale.US, "현재 위치 (%.5f, %.5f)", lat, lng)
                        HomeWorkPlaces.save(this, slot, HomeWorkPlace(slot.defaultLabel, addr, lat, lng))
                        refreshHomeWorkShortcuts()
                        Toast.makeText(
                            this,
                            "${slot.emoji} ${slot.defaultLabel} 저장됨 — 버튼을 누르면 바로 안내합니다",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.start()
            }
        }
    }

    /** 검색창에서 장소를 검색해 결과를 탭하면 우리집/회사로 저장하는 모드로 바꾼다. */
    private fun startSearchToSave(slot: HomeWorkSlot) {
        pendingHomeWorkSave = slot
        showingSaved = false
        showingRecent = false
        refreshRecentButton()
        searchResults.visibility = View.GONE
        btnShowSaved.text = "저장된 장소"
        searchInput.hint = "${slot.defaultLabel}(으)로 저장할 장소 검색..."
        searchInput.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        setSearchStatus("${slot.emoji} ${slot.defaultLabel} 으로 저장할 장소를 검색하고 결과를 탭하세요", false)
    }

    private fun clearHomeWorkPendingSave() {
        pendingHomeWorkSave = null
        searchInput.hint = "장소 또는 주소 검색..."
    }

    private fun confirmDeleteHomeWork(slot: HomeWorkSlot) {
        AlertDialog.Builder(this)
            .setTitle("${slot.emoji} ${slot.defaultLabel} 저장 삭제")
            .setMessage("저장된 ${slot.defaultLabel} 위치를 지울까요? 버튼은 다시 '탭해서 저장' 상태가 됩니다.")
            .setPositiveButton("삭제") { _, _ ->
                HomeWorkPlaces.clear(this, slot)
                refreshHomeWorkShortcuts()
                Toast.makeText(this, "${slot.defaultLabel} 위치를 지웠습니다", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun onItemSelected(position: Int) {
        // v2.16: '장소 검색해서 저장' 모드에서는 고른 결과를 목적지 대신 우리집/회사로 저장한다.
        val pendingSlot = pendingHomeWorkSave
        if (pendingSlot != null) {
            val picked = if (showingSaved) {
                savedPlacesList.getOrNull(position)?.let { SearchResult(it.name, it.lat, it.lng) }
            } else if (showingRecent) {
                recentSearchesList.getOrNull(position)?.let { SearchResult(it.name, it.lat, it.lng) }
            } else {
                searchResultsList.getOrNull(position)
            }
            if (picked != null) {
                HomeWorkPlaces.save(
                    this, pendingSlot,
                    HomeWorkPlace(pendingSlot.defaultLabel, picked.displayName, picked.lat, picked.lng)
                )
                clearHomeWorkPendingSave()
                showingSaved = false
                showingRecent = false
                refreshRecentButton()
                btnShowSaved.text = "저장된 장소"
                searchResults.visibility = View.GONE
                refreshHomeWorkShortcuts()
                setSearchStatus("${pendingSlot.emoji} ${pendingSlot.defaultLabel} 저장됨 — 버튼을 누르면 바로 안내합니다", false)
                Toast.makeText(this, "${pendingSlot.defaultLabel} 저장됨", Toast.LENGTH_SHORT).show()
                return
            }
        }
        // v2.22: 경유지 추가 모드 — 고른 결과를 목적지 대신 경유지로 쓴다.
        if (addingWaypoint) {
            val picked = when {
                showingSaved -> savedPlacesList.getOrNull(position)?.let { SearchResult(it.name, it.lat, it.lng) }
                showingRecent -> recentSearchesList.getOrNull(position)?.let { SearchResult(it.name, it.lat, it.lng) }
                else -> searchResultsList.getOrNull(position)
            }
            if (picked != null) {
                addWaypointFromResult(picked)
                return
            }
        }
        // v2.19: 일반 검색 결과를 고른 경우만 최근 검색에 쌓는다(저장된 장소·최근 검색 재선택·우리집/회사 저장은 제외).
        val recordRecent = !showingSaved && !showingRecent
        val picked: SearchResult = if (showingSaved) {
            if (position >= savedPlacesList.size) return
            val place = savedPlacesList[position]
            SearchResult(place.name, place.lat, place.lng)
        } else if (showingRecent) {
            val recent = recentSearchesList.getOrNull(position) ?: return
            SearchResult(recent.name, recent.lat, recent.lng)
        } else {
            if (position >= searchResultsList.size) return
            searchResultsList[position]
        }
        // v5.3 (#3·#7·#10): 검색 결과를 누르면 바로 대중교통/경로로 넘어가지 않고 **장소 바텀시트**(출발/도착/공유)를 먼저 띄운다.
        //   `도착`을 누른 그때서야 목적지 확정 → 이동수단(대중교통·차량·도보·자전거) 선택 + 경로 옵션으로 넘어간다.
        pendingPlaceQuery = searchInput.text.toString().trim()
        pendingPlaceRecordRecent = recordRecent
        showingRecent = false
        refreshRecentButton()
        searchResults.visibility = View.GONE
        showPlaceSheet(picked)
    }

    // ── v5.3 (#3·#7·#10): 장소 선택 바텀시트 → `도착` → 이동수단 선택 ──────────

    /** 지금 위치(또는 `출발`로 고른 출발지) 좌표 — 없으면 null. */
    private fun currentOriginPoint(): Pair<Double, Double>? {
        customOrigin?.let { return Pair(it.lat, it.lng) }
        val loc = service?.getLastLocation()
        if (loc != null && MapDefaultCenterPolicy.isValid(loc.first, loc.second)) return loc
        val p = lastKnownFromLocationManager()
        if (p != null && MapDefaultCenterPolicy.isValid(p.first, p.second)) return p
        return null
    }

    /** v5.3 (#3·#10): 장소 바텀시트를 띄운다 — 이름 · 유형 · 거리 · `출발`/`도착`/`공유`. */
    private fun showPlaceSheet(place: SearchResult) {
        pendingPlace = place
        val origin = currentOriginPoint()
        val dist = if (origin != null) V53PlaceFlowPolicy.distanceMeters(origin.first, origin.second, place.lat, place.lng) else null
        val ui = V53PlaceSheetPolicy.sheet(place.copy(category = place.category), dist)
        placeSheetTitle.text = ui.title
        placeSheetSubtitle.text = V53PlaceFlowPolicy.subtitle(ui)
        val addr = V53PlaceFlowPolicy.addressOf(place.displayName)
        placeSheetAddress.text = addr
        placeSheetAddress.visibility = if (addr.isBlank()) View.GONE else View.VISIBLE
        v53PlaceSheet.visibility = View.VISIBLE
        v53PlaceSheet.bringToFront()
        // 장소 핀 + 지도 중심 이동
        try {
            placePinMarker?.let { navMapView.overlays.remove(it) }
            val m = Marker(navMapView)
            m.position = GeoPoint(place.lat, place.lng)
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.title = ui.title
            navMapView.overlays.add(m)
            placePinMarker = m
            navMapView.controller.animateTo(GeoPoint(place.lat, place.lng))
            navMapView.invalidate()
            // v0.69 (8): 장소의 건물 윤곽(OSM building)을 지도에 외곽선으로 그린다
            loadPlaceOutlineOnMap(place.lat, place.lng)
        } catch (e: Exception) {
            recordNonFatal("showPlaceSheet", e)
        }
    }

    /**
     * v0.69 (8): 선택한 장소의 건물 윤곽(OSM Overpass building 폴리곤)을 폰 지도에 외곽선으로 그린다.
     * 데이터가 없으면 아무것도 그리지 않는다(지어내지 않는다).
     */
    private fun loadPlaceOutlineOnMap(lat: Double, lng: Double) {
        Thread {
            val encoded = try { PlaceDetailClient.buildingOutline(lat, lng) } catch (_: Exception) { "" }
            if (encoded.isBlank()) return@Thread
            // v0.71 (APT-01): 레이어(1=대상 동 100% · 2=단지 경계/가까운 동 40% · 3=그 밖 22%)별로 그린다
            val layers = com.rokid.hud.shared.guide.PlaceOutlineCodec.decodeLayered(encoded)
                .filter { it.second.size >= 4 }
            if (layers.isEmpty()) return@Thread
            runOnUiThread {
                try {
                    if (!::navMapView.isInitialized) return@runOnUiThread
                    placeOutlineOverlay?.let { navMapView.overlays.remove(it) }
                    for (o in placeOutlineOverlays) navMapView.overlays.remove(o)
                    placeOutlineOverlays.clear()
                    var first: Polygon? = null
                    for ((level, pts) in layers) {
                        val (color, fill, width) = when (level) {
                            1 -> Triple("#00E676", "#3300E676", 7f)
                            2 -> Triple("#6600E676", "#1F00E676", 5f)
                            else -> Triple("#3D00E676", "#1200E676", 4f)
                        }
                        val poly = Polygon().apply {
                            setPoints(pts.map { GeoPoint(it[0], it[1]) })
                            outlinePaint.color = Color.parseColor(color)
                            outlinePaint.strokeWidth = width
                            fillPaint.color = Color.parseColor(fill)
                            title = "건물 윤곽 (OSM)"
                        }
                        navMapView.overlays.add(poly)
                        if (first == null) first = poly
                        if (level != 1) placeOutlineOverlays.add(poly)
                    }
                    placeOutlineOverlay = first
                    // v1.00 (#1): 벡터지도(3D)에도 같은 장소 건물 윤곽(3단)을 그린다
                    placeOutlinePolygons = layers.map { (level, pts) ->
                        MapPolygon("outline", level, pts.map { MapLatLng(it[0], it[1]) })
                    }
                    pushVectorModel()
                    navMapView.invalidate()
                } catch (_: Exception) {
                }
            }
        }.start()
    }

    /** 시트를 닫으면 검색 목록(있으면)이 다시 보인다. */
    private fun dismissPlaceSheet() {
        pendingPlace = null
        v53PlaceSheet.visibility = View.GONE
        if (searchResultsList.isNotEmpty()) {
            searchResults.visibility = View.VISIBLE
            adjustListHeight()
        }
    }

    /** `도착` — 장소를 목적지로 확정하고 이동수단 선택·경로 옵션으로 넘어간다. */
    private fun confirmPendingPlaceAsDestination() {
        val p = pendingPlace ?: return
        val q = pendingPlaceQuery
        val rec = pendingPlaceRecordRecent
        pendingPlace = null
        v53PlaceSheet.visibility = View.GONE
        searchResults.visibility = View.GONE
        confirmPlaceAsDestination(p, q, rec)
    }

    /** `출발` — 이 장소를 출발지로 삼는다(경로 검색·미리보기 기준). 길안내 시작은 현재 GPS 위치에서 출발한다. */
    private fun setPendingPlaceAsOrigin() {
        val p = pendingPlace ?: return
        customOrigin = V53PlaceFlowPolicy.asOrigin(p)
        pendingPlace = null
        v53PlaceSheet.visibility = View.GONE
        originText.text = "\uD83D\uDD35 출발: ${p.displayName.substringBefore(",").trim()} (현재 위치 대신)"
        originText.visibility = View.VISIBLE
        Toast.makeText(this, "출발지로 설정했습니다 — 경로 검색에 반영됩니다", Toast.LENGTH_SHORT).show()
        // 이미 목적지가 있으면 새 출발지 기준으로 미리보기를 다시 불러온다.
        if (selectedDest != null && navStatus.visibility != View.VISIBLE) {
            resetTransitOptionsUi()
            clearDrivingOptions()
            refreshModeContent()
        }
    }

    /** `공유` — 장소 이름+주소+공개 카카오맵 링크를 공유 시트로 내보낸다. */
    private fun sharePendingPlace() {
        val p = pendingPlace ?: return
        val text = V53PlaceFlowPolicy.shareText(p)
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(send, "장소 공유"))
        } catch (e: Exception) {
            Toast.makeText(this, "공유를 열지 못했습니다: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // ── v6.3 지시 7: 장소 선택 → `도착`/`모의주행` 2지선다 ─────────────────────

    /** 장소 시트의 `🧪 모의주행` — 그 장소를 목적지로 바로 가상주행을 시작한다. */
    private fun startDemoForPendingPlace() {
        val p = pendingPlace ?: return
        val q = pendingPlaceQuery
        pendingPlace = null
        v53PlaceSheet.visibility = View.GONE
        searchResults.visibility = View.GONE
        selectedDest = p
        routeDestText.text = p.displayName
        try { if (q.isNotBlank()) recentSearchesManager.add(RecentSearch(q, p.displayName, p.lat, p.lng)) } catch (_: Exception) {}
        updateDemoButton()
        onDemoTestClicked()
    }

    // ── v6.3 지시 10: 들렀다 가기 · 도착 예정 시간 공유 · 일시정지 ──────────────

    /** v6.3 10②: 도착 예정 시간을 Android 기본 공유 시트로 보낸다. */
    private fun shareEta() {
        val nav = service?.navigationManager
        val eta = try { nav?.remainingEtaMinutes() ?: -1 } catch (_: Exception) { -1 }
        val destName = (selectedDest?.displayName ?: pendingPlace?.displayName ?: "").substringBefore(",").trim()
        val text = EtaSharePolicy.text(destName, eta, System.currentTimeMillis())
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(send, "도착 예정 시간 공유"))
        } catch (e: Exception) {
            Toast.makeText(this, "공유를 열지 못했습니다: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /** v6.3 10①: 안내 중 `들렀다 가기` — 주유소·충전소를 단계 반경(3km→10km→전국)으로 찾아 1탭 경유 추가. */
    private fun showDetourDialog() {
        val svc = service
        val loc = svc?.getLastLocation()
        if (svc == null || loc == null || (loc.first == 0.0 && loc.second == 0.0)) {
            Toast.makeText(this, "현재 위치를 아직 받지 못했습니다", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "주변 주유소·충전소를 찾는 중...", Toast.LENGTH_SHORT).show()
        val (kind, opinetKey) = FuelStationClient.loadSettings(this)
        val tmapKey = RouteApiSettings.load(this).tmapKey
        val (lat0, lng0) = loc
        Thread {
            val result = try {
                FuelStationClient.search(lat0, lng0, kind, opinetKey, tmapKey)
            } catch (e: Exception) {
                FuelSearchResult(emptyList(), kind, "오류", e.message ?: "조회 실패")
            }
            // v6.3 5번 정책과 연계: 차량/EV 3km→10km→전국 단계 반경
            val (stageLabel, staged) = NearbySearchPolicy.staged(result.stations, travelMode.key, kind == FuelKind.EV) { s ->
                val d = if (s.distanceM > 0) s.distanceM.toDouble() else Double.NaN
                if (d.isFinite()) d else haversineM(lat0, lng0, s.lat, s.lng)
            }
            runOnUiThread {
                if (staged.isEmpty()) {
                    Toast.makeText(this, "주변에 주유소·충전소가 없습니다", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val items = staged.take(10).map { s ->
                    val name = s.name.substringBefore(",").trim()
                    val price = if (s.priceWon > 0) "${String.format(java.util.Locale.US, "%,d", s.priceWon)}원" else "가격 정보 없음"
                    val d = if (s.distanceM > 0) s.distanceM.toDouble() else haversineM(lat0, lng0, s.lat, s.lng)
                    "${s.kind.labelKo}  $name · ${com.rokid.hud.shared.guide.NearbyRadiusPolicy.distanceLabel(d)}\n    $price"
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("들렀다 가기 — $stageLabel")
                    .setItems(items) { _, which ->
                        val s = staged.getOrNull(which) ?: return@setItems
                        val name = s.name.substringBefore(",").trim()
                        val ok = svc.addWaypoint(s.lat, s.lng, name)
                        Toast.makeText(this, if (ok) "$name 경유지 추가 — 경로를 다시 계산합니다" else "경유지를 추가하지 못했습니다", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("닫기", null)
                    .show()
            }
        }.start()
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
    }

    /** v6.3 10③: 안내 일시정지/재개 — v6.2 API 를 폰 버튼에 배선(M-P0-15). */
    private fun togglePauseNavigation() {
        val svc = service ?: return
        val nav = svc.navigationManager ?: return
        if (!nav.isNavigating) {
            Toast.makeText(this, "안내 중이 아닙니다", Toast.LENGTH_SHORT).show()
            return
        }
        if (nav.isPaused) {
            if (svc.resumeNavigation()) {
                btnOverlayPause.text = "⏸ 일시정지"
                Toast.makeText(this, "안내를 다시 시작합니다", Toast.LENGTH_SHORT).show()
            }
        } else {
            if (svc.pauseNavigation()) {
                btnOverlayPause.text = "▶ 계속"
                Toast.makeText(this, "안내를 일시정지했습니다", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── v6.3 설정 다이얼로그: 밝기 자동 커브·지하철 HUD·목소리/속도·과속 경고음·문제 보고 ──
    private fun showV63SettingsDialog() {
        val hudPrefs = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
        val auto = V63Settings.brightnessAuto(this)
        val strength = V63Settings.brightnessStrength(this)
        val big = V63Settings.subwayTextBig(this)
        val sVoice = V63Settings.subwayVoice(this)
        val chime = hudPrefs.getBoolean(HudStreamingService.PREF_OVERSPEED_CHIME_ENABLED, true)
        val rate = V63Settings.ttsRate(this)
        val pitch = V63Settings.ttsPitch(this)
        val voice = V63Settings.ttsVoice(this)
        val labels = arrayOf(
            "안경 밝기 자동(일출 후 평소(평균) 밝기 · 일몰 후·일출 전 최소 4/10): ${if (auto) "켜짐" else "꺼짐(수동 고정)"}",
            "밝기 자동 커브 강도: ${String.format(java.util.Locale.US, "%.2f", strength)}",
            "지하철 HUD 글자: ${if (big) "크게" else "보통"}",
            "지하철 HUD 음성: ${if (sVoice) "켜짐" else "꺼짐"}",
            "과속 경고음(실크 딩동): ${if (chime) "켜짐" else "꺼짐"}",
            "안내 목소리: ${voice.ifBlank { "기본" }}",
            "말하기 속도: ${String.format(java.util.Locale.US, "%.1f", rate)}배",
            "목소리 높낮이: ${String.format(java.util.Locale.US, "%.2f", pitch)}",
            "앱 문제 보고 보내기"
        )
        AlertDialog.Builder(this)
            .setTitle("🔧 v6.3 설정")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> V63Settings.setBrightnessAuto(this, !auto)
                    1 -> {
                        val steps = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f)
                        val next = steps.firstOrNull { it > strength + 0.01f } ?: steps.first()
                        V63Settings.setBrightnessStrength(this, next)
                    }
                    2 -> V63Settings.setSubwayTextBig(this, !big)
                    3 -> V63Settings.setSubwayVoice(this, !sVoice)
                    4 -> hudPrefs.edit().putBoolean(HudStreamingService.PREF_OVERSPEED_CHIME_ENABLED, !chime).apply()
                    5 -> showTtsVoicePicker()
                    6 -> {
                        val next = ((rate + 0.1f).coerceAtMost(1.5f) * 10).toInt()
                        V63Settings.setTtsRate(this, if (next > 15) 0.7f else next / 10f)
                        btAudioRouter.applyVoiceSettings()
                    }
                    7 -> {
                        val steps = listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f)
                        val next = steps.firstOrNull { it > pitch + 0.01f } ?: steps.first()
                        V63Settings.setTtsPitch(this, next)
                        btAudioRouter.applyVoiceSettings()
                    }
                    8 -> sendProblemReport()
                }
                sendCurrentSettings()
                if (which != 8 && which != 5) showV63SettingsDialog()
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    /** v6.3 10③: 폰 내장 TTS 한국어 음성 목록에서 안내 목소리를 고른다. */
    private fun showTtsVoicePicker() {
        val voices = try { btAudioRouter.availableVoices() } catch (_: Exception) { emptyList() }
        if (voices.isEmpty()) {
            Toast.makeText(this, "선택할 수 있는 TTS 음성이 없습니다", Toast.LENGTH_SHORT).show()
            return
        }
        val names = listOf("기본") + voices.map { it.second }
        AlertDialog.Builder(this)
            .setTitle("안내 목소리 선택")
            .setItems(names.toTypedArray()) { _, which ->
                V63Settings.setTtsVoice(this, if (which == 0) "" else voices[which - 1].first)
                btAudioRouter.applyVoiceSettings()
                sendCurrentSettings()
                Toast.makeText(this, "목소리를 바꿨습니다", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    /** v6.3 10④: 앱 내 문제 보고 — 현재 상태·CrashRecorder 꼬리·진단값을 비공개 feedback/ 로 보낸다. */
    private fun sendProblemReport() {
        val now = System.currentTimeMillis()
        if (!ProblemReportPolicy.shouldSend(lastProblemReportAtMs, now)) return
        lastProblemReportAtMs = now
        try {
            val svc = service
            val pos = svc?.getLastLocation()
            val loc = svc?.navigationManager?.displayState()
            val meta = VoiceFeedbackMeta(
                epochMs = now,
                lat = pos?.first ?: 0.0,
                lng = pos?.second ?: 0.0,
                speedKmh = 0.0,
                speedLimitKmh = -1,
                roadName = "",
                maneuver = svc?.navigationManager?.currentManeuver.orEmpty(),
                distToNextM = -1.0,
                travelMode = svc?.navigationManager?.activeModeKey.orEmpty(),
                appVersion = BuildConfig.VERSION_NAME
            )
            val extra = buildString {
                append("[problem report] ").append(ProblemReportPolicy.title(now)).append("\n")
                append("nav=${svc?.navigationManager?.isNavigating == true} paused=${svc?.navigationManager?.isPaused == true} ")
                append("glasses=${svc?.connectedClientCount ?: 0} dest=${selectedDest?.displayName ?: ""}\n")
                append("[diag] ").append(btAudioRouter.diagnosticsLine()).append("\n")
            }
            val json = VoiceFeedbackPolicy.buildJson(meta, hasAudio = false, extraLogTail = extra + crashLogTail())
            val uploader = VoiceFeedbackUploader(applicationContext)
            // v6.4.1: 저장소가 비어 있으면 기본 비공개 저장소를 쓰므로 토큰 입력 여부만 본다.
            val hasToken = try { FeedbackSettings.loadToken(this).isNotBlank() } catch (_: Exception) { false }
            uploader.uploadAsync(now, json, null)
            Toast.makeText(this, ProblemReportPolicy.resultMessage(uploaded = hasToken, hasToken = hasToken), Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "문제 보고를 만들지 못했습니다: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private var lastProblemReportAtMs: Long = 0L

    private fun crashLogTail(): String = try {
        val f = java.io.File(filesDir, "crash_log.txt")
        if (f.exists() && f.length() > 0) "\n[crash_log]\n" + f.readText().takeLast(1500) else ""
    } catch (_: Exception) { "" }

    /** v5.3: 목적지 확정 — 기존 v5.2 동작 전부 유지 + 이동수단 선택·경로 옵션 로딩. */
    private fun confirmPlaceAsDestination(dest: SearchResult, query: String, recordRecent: Boolean) {
        selectedDest = dest
        // v3.6: 자주 검색·도착하는 곳 이력 — 집/회사 저장 제안에 쓴다.
        try { PlaceFrequencyPrefs.get(this).recordSearch(dest.displayName, dest.lat, dest.lng) } catch (_: Exception) {}
        refreshHomeWorkShortcuts()
        if (recordRecent) {
            recentSearchesManager.add(
                RecentSearch(
                    query = query,
                    name = dest.displayName,
                    lat = dest.lat,
                    lng = dest.lng
                )
            )
            refreshRecentButton()
        }
        // v2.12: 폰에서 목적지를 고르면(내비 시작 전이라도) 진행 중인 음성 목적지 듣기를 바로 멈춘다.
        service?.cancelVoicePrompt()
        // v3.4: 예전 목적지로 돌고 있던 길안내·가상 테스트는 조용히 끝낸다.
        val svcNow = service
        if (svcNow?.isDemoRunning() == true) {
            svcNow.stopNavigationDemo(announce = false)
            demoRunning = false
            updateDemoButton()
        } else if (svcNow?.navigationManager?.isNavigating == true) {
            suppressNextTransitReload = true
            svcNow.stopNavigation(announce = false)
        }
        routeDestText.text = dest.displayName
        routeInfoText.text = "이동 수단을 고르고 '안내 시작'을 누르세요"
        clearTransitChain()
        resetTransitOptionsUi()
        clearDrivingOptions()
        transitFilter = TransitFilter.ALL
        routeCard.visibility = View.VISIBLE
        hideNavUi()
        refreshNavStartButtonEnabled()
        btnSavePlace.text = "저장"
        btnSavePlace.isEnabled = true
        // v2.26: 목적지를 고를 때마다 가상 테스트도 그 목적지 기준으로 바뀐다.
        updateDemoButton()
        // v5.3 (#7): `도착`을 누른 뒤 이동수단 선택 + 그 수단의 경로 옵션
        onDestinationConfirmed(dest)
    }

    /** v5.3 (#7): `도착` 직후 — 이동수단 칩에 예상 시간을 채우고, 지금 고른 수단의 경로 옵션을 불러온다. */
    private fun onDestinationConfirmed(dest: SearchResult) {
        applyModeChipLabels()
        loadModeEstimates(dest)
        refreshModeContent()
    }

    /** 지금 이동수단에 맞는 경로 옵션을 불러온다(대중교통 목록 / 차량 비교 카드 / 도보·자전거 안내). */
    private fun refreshModeContent() {
        val dest = selectedDest ?: return
        if (navStatus.visibility == View.VISIBLE) return
        updateRouteCardTitle()
        when (travelMode) {
            TravelMode.TRANSIT -> {
                clearDrivingOptions()
                loadTransitOptions()
            }
            TravelMode.DRIVING -> {
                resetTransitOptionsUi()
                loadDrivingOptions(dest)
            }
            TravelMode.WALKING, TravelMode.BICYCLE -> {
                resetTransitOptionsUi()
                clearDrivingOptions()
                clearTransitChain()
                val est = modeEstimateSec[travelMode]
                val eta = if (est != null && est > 0.0) " · 약 ${V53TransitOptionPolicy.headline(est)}" else ""
                routeInfoText.text = "${travelMode.labelKo} 경로$eta — 안내 시작을 누르면 경로를 계산합니다"
            }
        }
    }

    /** 이동수단 칩 문구 — 예상 시간이 있으면 `대중교통 2시간 52분` 처럼 시간을 붙인다. */
    private fun applyModeChipLabels() {
        fun label(icon: String, mode: TravelMode): String {
            val sec = modeEstimateSec[mode]
            return if (sec != null && sec > 0.0) "$icon ${mode.labelKo}\n${V53TransitOptionPolicy.headline(sec)}" else "$icon ${mode.labelKo}"
        }
        radioModeTransit.text = label("🚌", TravelMode.TRANSIT)
        radioModeDriving.text = label("🚗", TravelMode.DRIVING)
        radioModeWalking.text = label("🚶", TravelMode.WALKING)
        radioModeBicycle.text = label("🚲", TravelMode.BICYCLE)
    }

    /**
     * v0.74 (PHONE-UI-01): 경로 카드 제목 — 모의주행 중에는 `🧪 모의주행 · {그 모드}`,
     * 그 밖에는 목적지 이름으로 맞춘다. 지난 모의주행 문구(`🧪 모의주행 · 도보`)가 대중교통 목록에
     * 남아 있지 않게 목록을 그릴 때마다 호출한다.
     */
    private fun updateRouteCardTitle() {
        if (!::routeDestText.isInitialized) return
        val destName = selectedDest?.displayName
        routeDestText.text = when {
            demoRunning -> "🧪 모의주행 · ${travelMode.labelKo}"
            !destName.isNullOrBlank() -> destName
            else -> travelMode.labelKo
        }
    }

    /**
     * v5.3 (#7): 4개 이동수단 칩의 예상 소요시간을 백그라운드로 계산해 채운다.
     * 실패한 수단은 시간 없이 이름만 남는다(지어내지 않는다).
     */
    private fun loadModeEstimates(dest: SearchResult) {
        val origin = currentOriginPoint() ?: return
        modeEstimateRequestId++
        val reqId = modeEstimateRequestId
        modeEstimateForDest = dest
        modeEstimateSec.clear()
        applyModeChipLabels()
        val (oLat, oLng) = origin
        Thread {
            val out = HashMap<TravelMode, Double>()
            try {
                val t = RoutingEngine.getTransitRoutes(applicationContext, oLat, oLng, dest.lat, dest.lng)
                t.firstOrNull()?.let { out[TravelMode.TRANSIT] = it.durationSec }
            } catch (_: Exception) {}
            try {
                val d = RoutingEngine.getDrivingOptions(applicationContext, oLat, oLng, dest.lat, dest.lng)
                d.firstOrNull()?.let { out[TravelMode.DRIVING] = it.result.totalDuration }
            } catch (_: Exception) {}
            for (m in listOf(TravelMode.WALKING, TravelMode.BICYCLE)) {
                try {
                    val r = RoutingEngine.getRoute(applicationContext, oLat, oLng, dest.lat, dest.lng, m)
                    if (r.totalDuration > 0.0) out[m] = r.totalDuration
                } catch (_: Exception) {}
            }
            runOnUiThread {
                if (reqId != modeEstimateRequestId || selectedDest != dest) return@runOnUiThread
                modeEstimateSec.clear()
                // v0.74 (TRANSIT-FILTER-01): 대중교통 후보 목록이 이미 있으면 그 목록의 선택 경로 시간을 우선한다
                if (transitOptionsForDest == dest) {
                    transitOptions.getOrNull(selectedTransitIndex)?.let { out[TravelMode.TRANSIT] = it.durationSec }
                }
                modeEstimateSec.putAll(out)
                applyModeChipLabels()
                // 지금 보고 있는 수단(도보·자전거) 안내 문구에도 시간을 반영한다.
                if (travelMode == TravelMode.WALKING || travelMode == TravelMode.BICYCLE) {
                    val sec = out[travelMode]
                    if (sec != null) {
                        routeInfoText.text = "${travelMode.labelKo} 경로 · 약 ${V53TransitOptionPolicy.headline(sec)} — 안내 시작을 누르면 경로를 계산합니다"
                    }
                }
            }
        }.start()
    }

    private fun setResultsList(items: List<String>, isSaved: Boolean, isRecent: Boolean = false) {
        searchResults.adapter = object : ArrayAdapter<String>(this, R.layout.item_search_result, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(context)
                    .inflate(R.layout.item_search_result, parent, false)
                val icon = view.findViewById<TextView>(R.id.resultIcon)
                val text = view.findViewById<TextView>(android.R.id.text1)
                icon.text = when {
                    isRecent -> "\uD83D\uDD52"
                    isSaved -> "\u2B50"
                    else -> "\uD83D\uDCCD"
                }
                text.text = getItem(position)
                return view
            }
        }
    }

    /** 검색 결과/저장된 장소/최근 검색 목록의 높이를 보이는 행 수에 맞게 잡는다(바깥 ScrollView 가 페이지를 굴린다). */
    private fun adjustListHeight(maxVisible: Int = 5) {
        val count = searchResults.adapter?.count ?: 0
        val maxItems = minOf(count, maxVisible)
        // 행 높이: 아이콘 32dp + 위아래 패딩 28dp ≈ 60dp
        val itemH = (60 * resources.displayMetrics.density).toInt()
        val params = searchResults.layoutParams
        params.height = maxItems * itemH
        searchResults.layoutParams = params
    }

    // ── Navigation ─────────────────────────────────────────────────────────

    private fun startNavigation() {
        // v4.5: 먼저 서비스 생존 여부를 동기화한다(화면 재생성·복귀 직후에도 바로 눌릴 수 있게).
        syncStreamingStateOnResume()
        val dest = selectedDest
        val svc = service
        val decision = NavStartPolicy.decide(
            hasDestination = dest != null,
            streamingRequested = streaming,
            bound = bound,
            serviceReady = svc != null,
            navigationManagerReady = svc?.navigationManager != null,
            pending = navStartPending
        )
        // v4.5: 준비가 덜 됐거나 스트리밍이 꺼져 있으면 **버튼을 비활성화하지 않고** 안내만 띄운다.
        if (decision != NavStartPolicy.Decision.START) {
            if (decision == NavStartPolicy.Decision.SERVICE_NOT_READY && streaming && !bound && !bindingRequested && HudStreamingService.isServiceRunning()) {
                bindStreamingService()
            }
            NavStartPolicy.guardMessage(decision, streaming)?.let {
                Toast.makeText(this, it, Toast.LENGTH_LONG).show()
            }
            refreshNavStartButtonEnabled()
            return
        }
        dest ?: return
        svc ?: return
        // v5.1: 아직 GPS fix 가 없으면(0,0) 경로를 계산하지 않는다 — 0,0 출발은 경로 조회가 실패하고
        //      지도·경로선도 바다에서 시작했다. 잠시 후 다시 누르면 정상 출발한다.
        val here = svc.getLastLocation()
        if (!MapDefaultCenterPolicy.isValid(here.first, here.second)) {
            Toast.makeText(this, "현재 위치를 확인 중입니다 — GPS 수신 후 잠시 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        // v3.6: 가상 테스트 음성이 남아 있으면 멈추고 실제 길안내만 시작한다(상호 배제).
        btAudioRouter.stopSpeech()
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 새 길안내 세션 시작 — 굳은 VoIP 래치·발화 플래그 초기화, TTS·볼륨 점검
        try { btAudioRouter.onNavigationSessionStart() } catch (_: Exception) {}
        // v0.75 (ROUTE-LEARN-01): 자주 가는 길 학습이 ON 이면 같은 목적지에서 학습 경로를 최우선 후보로 안내한다
        val frequentMode = travelMode == TravelMode.DRIVING &&
            (routePreference == ROUTE_PREF_FREQUENT || FrequentRouteSetting.isEnabled(this))
        routeInfoText.text = "${travelMode.labelKo} 경로 계산 중..."
        if (frequentMode) routeInfoText.text = "자주 가는 길을 먼저 확인하며 안내 준비 중..."
        // v2.12: 내비 시작 시 음성 듣기/재시도 루프를 즉시 정지 (서비스 쪽 startNavigation에서도 호출).
        svc.cancelVoicePrompt()
        svc.uiCallback = navCallback
        // v4.5: 실제로 출발을 접수할 때만 버튼을 잠그고, 응답이 없으면 타임아웃으로 반드시 풀어 준다.
        navStartPending = true
        navStartRequestedAtMs = System.currentTimeMillis()
        refreshNavStartButtonEnabled()
        uiStateHandler.removeCallbacks(navStartTimeoutRunnable)
        uiStateHandler.postDelayed(navStartTimeoutRunnable, NavStartPolicy.ROUTE_START_TIMEOUT_MS)
        navSummaryPanel.visibility = View.GONE
        navOverspeedText.visibility = View.GONE
        // 대중교통 경로 선택 목록에서 고른 후보가 있으면 그 경로로 바로 안내를 시작한다.
        // v5.3 (#11): 차량도 비교 카드에서 고른 경로(실시간 추천·무료우선·큰길)가 있으면 그 경로로 안내한다.
        // 목록을 아직 못 불러왔거나(로딩 중) 다른 수단이면 서비스가 최단(가장 빠른) 경로로 계산한다.
        val chosen = if (travelMode == TravelMode.TRANSIT && transitOptionsForDest == dest) {
            transitOptions.getOrNull(selectedTransitIndex)
        } else null
        val chosenDrivingCard = if (travelMode == TravelMode.DRIVING && !frequentMode && drivingOptionsForDest == dest) {
            drivingOptionCards.getOrNull(selectedDrivingOptionIndex)
        } else null
        // v5.3: `출발`로 고른 출발지가 현재 위치와 멀면 — 실제 안내는 GPS 위치 기준임을 알린다.
        if (V53PlaceFlowPolicy.shouldWarnCustomOrigin(customOrigin, here.first, here.second)) {
            val name = customOrigin?.displayName?.substringBefore(",")?.trim().orEmpty()
            Toast.makeText(this, "안내는 현재 위치에서 출발합니다 (미리보기 출발지: $name)", Toast.LENGTH_LONG).show()
        }
        transitOptionsRequestId++ // 늦게 도착하는 목록/도착정보 콜백 무시
        transitOptionsContainer.visibility = View.GONE
        routeOptionScroll.visibility = View.GONE
        try {
            if (chosen != null) {
                routeInfoText.text = "선택한 대중교통 경로로 안내를 시작합니다..."
                svc.startNavigationWithRoute(
                    dest.lat, dest.lng, travelMode, chosen.result,
                    destName = dest.displayName.substringBefore(",").trim()
                )
            } else if (chosenDrivingCard != null) {
                routeInfoText.text = "선택한 경로(${chosenDrivingCard.title})로 안내를 시작합니다..."
                svc.startNavigationWithRoute(
                    dest.lat, dest.lng, travelMode, chosenDrivingCard.result,
                    destName = dest.displayName.substringBefore(",").trim()
                )
            } else {
                // v2.22: 경유지는 차량 경로에만 싣는다(대중교통·도보 경로는 경유지 미지원).
                val via = if (travelMode == TravelMode.DRIVING) {
                    selectedWaypoints.map { Waypoint(it.lat, it.lng) }
                } else emptyList()
                svc.startNavigation(
                    dest.lat, dest.lng, travelMode, via, frequentMode,
                    destName = dest.displayName.substringBefore(",").trim()
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "startNavigation 실패: ${e.message}")
            clearNavStartPending()
            routeInfoText.text = "길안내를 시작하지 못했습니다: ${e.message}"
            Toast.makeText(this, "길안내를 시작하지 못했습니다", Toast.LENGTH_SHORT).show()
        }
    }

    // ── v2.22: 경유지 UI ─────────────────────────────────────────────

    /** `[+ 경유지 추가]` 모드 켜기/끄기 — 다음에 고르는 장소가 경유지가 된다. */
    private fun toggleAddWaypointMode() {
        if (selectedDest == null) {
            Toast.makeText(this, "먼저 목적지를 골라 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedWaypoints.size >= NavigationManager.MaxWaypoints) {
            Toast.makeText(this, "경유지는 최대 ${NavigationManager.MaxWaypoints}곳까지 추가할 수 있습니다", Toast.LENGTH_SHORT).show()
            return
        }
        addingWaypoint = !addingWaypoint
        updateAddWaypointButton()
        if (addingWaypoint) {
            setSearchStatus("경유지로 추가할 장소를 검색·선택하세요", false)
            searchInput.requestFocus()
        }
    }

    private fun updateAddWaypointButton() {
        btnAddWaypoint.text = if (addingWaypoint) "경유지 고르는 중… (취소)" else "+ 경유지 추가 (최대 3곳)"
    }

    /** 경유지 칩 목록을 다시 그린다(이름 + 삭제). */
    private fun renderWaypointChips() {
        waypointChipRow.removeAllViews()
        waypointChipRow.visibility = if (selectedWaypoints.isEmpty()) View.GONE else View.VISIBLE
        routeWaypointText.visibility = if (selectedWaypoints.isEmpty()) View.GONE else View.VISIBLE
        routeWaypointText.text = if (selectedWaypoints.isEmpty()) ""
        else "경유지 ${selectedWaypoints.size}/${NavigationManager.MaxWaypoints}곳"
        selectedWaypoints.forEachIndexed { index, wp ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 6, 0, 6)
            }
            val label = TextView(this).apply {
                text = "${index + 1}. ${wp.displayName.substringBefore(",").trim()}"
                setTextColor(0xFFFFCC80.toInt())
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val del = Button(this).apply {
                text = "삭제"
                textSize = 11f
                minWidth = 0
                minimumWidth = 0
                setPadding(20, 0, 20, 0)
                setTextColor(0xFFFF8A80.toInt())
                setBackgroundColor(0xFF2A2A2A.toInt())
                setOnClickListener {
                    selectedWaypoints.removeAt(index)
                    renderWaypointChips()
                    pushWaypointsToService()
                }
            }
            row.addView(label)
            row.addView(del)
            waypointChipRow.addView(row)
        }
    }

    /** 안내 중이면 바뀜 경유지로 경로를 다시 계산하게 한다. */
    private fun pushWaypointsToService() {
        val svc = service ?: return
        svc.setWaypoints(selectedWaypoints.map { Waypoint(it.lat, it.lng) })
    }

    /** 경유지 추가를 적용한다(검색 결과 선택 시). */
    private fun addWaypointFromResult(picked: SearchResult) {
        if (selectedWaypoints.size >= NavigationManager.MaxWaypoints) {
            Toast.makeText(this, "경유지는 최대 ${NavigationManager.MaxWaypoints}곳입니다", Toast.LENGTH_SHORT).show()
            return
        }
        selectedWaypoints.add(picked)
        addingWaypoint = false
        updateAddWaypointButton()
        renderWaypointChips()
        searchResults.visibility = View.GONE
        setSearchStatus("경유지 추가: ${picked.displayName.substringBefore(",")}", false)
        pushWaypointsToService()
    }

    /**
     * v2.25: `[내비안내 테스트]` — 현재 선택한 이동 수단으로 가상 체험을 시작하고,
     * 실행 중에는 같은 버튼이 `[테스트 중지]` 가 된다.
     *
     * v3.4: 장소 검색 직후(스트리밍 전·실제 길안내 중 모두) 누르는 즉시 작동하도록
     * [DemoStartPolicy] 가 정한 대로 처리한다 — 길안내 중이면 조용히 끝내고 바로 가상 테스트를 시작한다.
     */
    private fun onDemoTestClicked() {
        val svc = service
        val plan = DemoStartPolicy.plan(
            serviceReady = svc != null,
            demoRunning = demoRunning,
            serviceDemoRunning = svc?.isDemoRunning() == true,
            isNavigating = svc?.navigationManager?.isNavigating == true
        )
        if (plan.pendingService) {
            // 안경 스트리밍을 켜지 않아도 체험할 수 있게, 서비스를 띄우고 연결되면 자동 시작한다.
            pendingDemoStart = true
            checkPermissionsAndStart()
            Toast.makeText(this, "모의주행을 준비하는 중입니다…", Toast.LENGTH_SHORT).show()
            return
        }
        if (plan.stopDemo) {
            svc!!.stopNavigationDemo(announce = true)
            demoRunning = false
            updateDemoButton()
            Toast.makeText(this, "모의주행을 중지했습니다", Toast.LENGTH_SHORT).show()
            return
        }
        if (plan.stopNavigation) {
            // 실제 안내 중이어도 먼저 조용히 끝내고 바로 체험을 시작한다.
            suppressNextTransitReload = true
            svc?.stopNavigation(announce = false)
        }
        // 라디오 버튼으로 고른 이동 수단을 그대로 쓴다(차량·대중교통·도보·자전거 모두 가상 실행).
        travelMode = when {
            radioModeWalking.isChecked -> TravelMode.WALKING
            radioModeTransit.isChecked -> TravelMode.TRANSIT
            radioModeBicycle.isChecked -> TravelMode.BICYCLE
            else -> TravelMode.DRIVING
        }
        getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit()
            .putString(PREF_TRAVEL_MODE, travelMode.key).apply()
        val dest = selectedDest
        val chosen = if (travelMode == TravelMode.TRANSIT && dest != null && transitOptionsForDest == dest) {
            transitOptions.getOrNull(selectedTransitIndex)?.result
        } else null
        // v2.26: 목적지를 골랐으면 그 목적지까지 **실제 경로**로 가상 테스트, 아니면 기본 시나리오.
        val started = if (dest != null) {
            svc!!.startNavigationDemoTo(dest.lat, dest.lng, dest.displayName, travelMode, chosen)
        } else {
            svc!!.startNavigationDemo(travelMode)
        }
        demoRunning = started
        updateDemoButton()
        if (!started) {
            Toast.makeText(this, "모의주행을 시작하지 못했습니다", Toast.LENGTH_SHORT).show()
        } else if (dest != null) {
            val name = dest.displayName.substringBefore(",").trim()
            Toast.makeText(this, "모의주행: $name 경로를 준비하는 중입니다…", Toast.LENGTH_SHORT).show()
        }
    }

    /** 체험 중에는 버튼 문구를 `[테스트 중지]` 로 바꾼다. 목적지가 있으면 그 목적지로 체험한다. */
    private fun updateDemoButton() {
        if (!::btnDemoTest.isInitialized) return
        btnDemoTest.text = when {
            demoRunning -> "■ 모의주행 중지"
            selectedDest != null -> "🧪 모의주행"
            else -> "🧪 모의주행"
        }
        btnDemoTest.setTextColor(if (demoRunning) 0xFFFF5252.toInt() else 0xFF69F0AE.toInt())
    }

    /** v3.8: 내비 화면(기존 카드 + 전면 지도 오버레이)을 함께 숨긴다. */
    private fun hideNavUi() {
        navStatus.visibility = View.GONE
        if (::navOverlay.isInitialized) navOverlay.visibility = View.GONE
        if (::navBottomBar.isInitialized) navBottomBar.visibility = View.GONE
        if (::mainRoot.isInitialized) { mainRoot.visibility = View.VISIBLE; mainScroll?.visibility = View.VISIBLE }
        idleMapCenteredOnce = false
        clearNavStartPending()
    }

    private fun showNavStatus() {
        navStatus.visibility = View.VISIBLE
        // v4.5: 경로 결과가 오면 대기 상태를 풀고 버튼을 다시 살린다.
        clearNavStartPending()
        val showFullSteps = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_SHOW_FULL_ROUTE_STEPS, false)
        switchShowFullRouteSteps.isChecked = showFullSteps
        navFullStepsPanel.visibility = if (showFullSteps) View.VISIBLE else View.GONE
        if (showFullSteps) updateFullStepsList()
        // v3.8: 지도가 화면 대부분을 차지하는 전면 지도 모드 — 지금 이동 수단에 맞는 줌으로 바로 시작
        if (::navOverlay.isInitialized) {
            navOverlay.visibility = View.VISIBLE
            // v4.4: 길안내 중에는 메인 시트(검색 등)를 숨겨 지도 위에 안내 바만 띄운다
            if (::mainRoot.isInitialized) { mainRoot.visibility = View.GONE; mainScroll?.visibility = View.GONE }
            if (::settingsOverlay.isInitialized && settingsOverlay.visibility == View.VISIBLE) closeSettings()
            // v5.9 (3): 폰 지도 Heading-Up 탄력 회전 — 안내 시작 시 현재 회전각에서 부드럽게 따라간다.
            navMapLastTickMs = 0L
            try { navMapView.setMapOrientation(navMapOrientationDeg.toFloat()) } catch (_: Exception) {}
            navMapZoom = PhoneNavMapPolicy.targetZoom(isWalkingGuidanceNow())
            navMapView.controller.setZoom(navMapZoom)
            // v0.71 (WALK-01): 도보 시작이면 지도 2배 확대 즉시 적용
            applyPhoneWalkMapScale(isWalkingGuidanceNow())
            val h = if (navMapView.height > 0) navMapView.height else 1200
            try { navMapView.setMapCenterOffset(0, PhoneNavMapPolicy.userOffsetPx(h)) } catch (_: Exception) {}
            // v5.2 (#6): 제보 버튼 줄을 맨 위로 올려 항상 탭되게 한다
            try { findViewById<View>(R.id.navOverlayReportRow)?.bringToFront() } catch (_: Exception) {}
            btnOverlayDemoStop?.visibility = if (demoRunning) View.VISIBLE else View.GONE
            btnNavOverlayStop?.visibility = if (demoRunning) View.GONE else View.VISIBLE
        }
        updateNavGuidanceBanner()
        navMapHandler.removeCallbacks(navMapUpdateRunnable)
        navMapHandler.postDelayed(navMapUpdateRunnable, 150L)
        // v3.6: Heading-Up 지도 회전 틱 시작(좌·우회전 때 지도가 진행 방향을 위로 향한다).
        navMapHandler.removeCallbacks(mapHeadingRunnable)
        navMapHandler.post(mapHeadingRunnable)
        startWalkDistanceTicker()
    }

    private fun stopNavigation() {
        if (service != null) {
            // 서비스가 onNavigationStopped 콜백으로 resetNavUi()와 대중교통 목록 새로 불러오기를 처리한다.
            service?.stopNavigation()
        } else {
            resetNavUi()
        }
    }

    /** 내비게이션 안내 화면·상태를 초기화한다(중지 버튼·음성 취소 공용). */
    private fun resetNavUi() {
        clearNavStartPending()
        navMapHandler.removeCallbacks(navMapUpdateRunnable)
        navMapHandler.removeCallbacks(mapHeadingRunnable)
        navMapOrientationDeg = 0.0
        navMapLastTickMs = 0L
        try { navCompass?.rotation = 0f } catch (_: Exception) {}
        if (::navMapView.isInitialized) {
            try { navMapView.setMapOrientation(0f) } catch (_: Exception) {}
        }
        stopWalkDistanceTicker()
        overspeedClearHandler.removeCallbacks(clearOverspeedRunnable)
        navStatus.visibility = View.GONE
        // v3.8: 전면 지도 오버레이·경로선 오버레이 정리
        if (::navOverlay.isInitialized) navOverlay.visibility = View.GONE
        if (::navBottomBar.isInitialized) navBottomBar.visibility = View.GONE
        if (::mainRoot.isInitialized) { mainRoot.visibility = View.VISIBLE; mainScroll?.visibility = View.VISIBLE }
        btnOverlayDemoStop?.visibility = View.GONE
        btnNavOverlayStop?.visibility = View.VISIBLE
        idleMapCenteredOnce = false
        if (::navMapView.isInitialized) {
            try { navMapView.setMapCenterOffset(0, 0) } catch (_: Exception) {}
            // v5.2 (#7): 안내 종료 뒤에도 북쪽 고정
            try { navMapView.setMapOrientation(0f) } catch (_: Exception) {}
        }
        if (::navGuidanceBanner.isInitialized) {
            navGuidanceBanner.text = ""
            navGuidanceBanner.visibility = View.GONE
        }
        clearRouteOverlays()
        lastTransitProgressInfo = ""
        navInstructionText.text = ""
        navDistanceText.text = ""
        // v2.27: 안내가 끝나면 고속도로 배지도 감춘다.
        if (::navRoadClassText.isInitialized) {
            navRoadClassText.text = ""
            navRoadClassText.visibility = View.GONE
        }
        navTransitText.text = ""
        navTransitText.visibility = View.GONE
        navOverspeedText.visibility = View.GONE
        navSummaryPanel.visibility = View.GONE
        navChainText.visibility = View.GONE
        currentRouteWaypoints = emptyList()
        fullRouteSteps = emptyList()
        currentRouteResult = null
    }

    private fun updateSummaryUi(result: RouteResult) {
        val pts = result.summaryPoints
        if (pts.isEmpty()) {
            navSummaryPanel.visibility = View.GONE
            return
        }
        val mode = TravelMode.fromKey(result.mode)
        val sb = StringBuilder()
        sb.append("${mode.labelKo} · ${formatDist(result.totalDistance)} · 약 ${formatTime(result.totalDuration)}")
        if (result.fareWon > 0) sb.append(" · ${formatWon(result.fareWon)}")
        pts.forEachIndexed { i, p ->
            val distStr = if (p.distance > 0) " (${formatDist(p.distance)} 지점)" else ""
            sb.append("\n${i + 1}. ${p.title}")
            if (p.detail.isNotBlank()) sb.append(" — ${p.detail}")
            sb.append(distStr)
        }
        navSummaryText.text = sb.toString()
        navSummaryPanel.visibility = View.VISIBLE
    }

    private fun speakRouteSummary(result: RouteResult) {
        // v3.6: 경로 요약은 출발(세션)당 딱 1회만 — 재탐색·경유지 재계산·모드 전환 콜백에서는 다시 읽지 않는다.
        val firstOfSession = service?.navigationManager?.consumeRouteSummaryAnnouncement() == true
        if (!firstOfSession) return
        // v5.2 (#11): 출발 시 경로 요약 생략 — 길게 읽지 않고 바로 첫 회전 안내·주행 상태로 들어간다.
        if (!DepartureSummaryPolicy.shouldSpeakDepartureSummary(result.mode)) return
        if (!getPreferences(MODE_PRIVATE).getBoolean(PREF_TTS, true)) return
        val pts = result.summaryPoints
        val mode = TravelMode.fromKey(result.mode)
        // 대중교통은 "도보 240미터, 72번 버스 5정거장, 환승 후 15번 버스 3정거장 순으로 안내합니다."를 먼저 읽는다.
        val chainSpeech = if (mode == TravelMode.TRANSIT) {
            SummaryBuilder.buildTransitChainSpeech(result.steps)
        } else ""
        if (pts.isEmpty() && chainSpeech.isBlank()) return
        val sb = StringBuilder()
        sb.append("경로 요약. ${mode.labelKo} 경로, 총 ${formatDistSpoken(result.totalDistance)}, 약 ${formatTime(result.totalDuration)}. ")
        if (chainSpeech.isNotBlank()) sb.append(chainSpeech).append(" ")
        val keyPoints = pts.filter { it.kind != "depart" && it.kind != "arrive" }.take(4)
        for (p in keyPoints) {
            sb.append(p.title)
            if (p.detail.isNotBlank()) sb.append(p.detail)
            sb.append(". ")
        }
        // v3.6: "길안내를 시작하겠습니다." 뒤에 QUEUE_ADD 로 이어 읽어 시작 안내를 끊지 않는다.
        btAudioRouter.speakSummary(sb.toString())
    }

    private fun onOverspeedWarning(speedKmh: Int, limitKmh: Int) {
        navOverspeedText.text = "⚠ 과속 주의! 현재 ${speedKmh} km/h · 제한 ${limitKmh} km/h"
        navOverspeedText.visibility = View.VISIBLE
        overspeedClearHandler.removeCallbacks(clearOverspeedRunnable)
        overspeedClearHandler.postDelayed(clearOverspeedRunnable, 8000L)
        val alertOn = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_OVERSPEED_ALERT, true)
        // v2.14: '경고음만'이 켜져 있으면 상세 음성 멘트("제한속도 ...", "... 초과했습니다") 없이
        //        서비스가 울리는 '띠링띠링' 경고음만 남긴다.
        val chimeOnly = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getBoolean(PREF_OVERSPEED_CHIME_ONLY, true)
        if (alertOn && !chimeOnly) {
            btAudioRouter.speakAlert("제한속도 초과입니다. 제한속도 ${limitKmh}킬로미터, 현재 속도 ${speedKmh}킬로미터입니다. 속도를 줄이세요.")
        }
    }

    /**
     * v0.95 (#6): 첫 실행 1회 — 공유 앱에는 제작자 키가 없으니 본인 무료 API 키를 넣어야 동작한다고 알린다.
     * (키가 이미 있거나 한 번 보여 줬으면 띄우지 않는다. `PersonalApiKeyNoticePolicy` 순수 정책 판정.)
     */
    private fun maybeShowPersonalApiKeyNoticeOnce() {
        try {
            val prefs = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
            val already = prefs.getBoolean(PersonalApiKeyNoticePolicy.PREF_FIRST_NOTICE_SHOWN, false)
            val hasKey = RouteApiSettings.load(this).hasAnyRouteKey
            if (!PersonalApiKeyNoticePolicy.shouldShowFirstRun(hasKey, already)) return
            prefs.edit().putBoolean(PersonalApiKeyNoticePolicy.PREF_FIRST_NOTICE_SHOWN, true).apply()
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("개인 API 키 안내")
                .setMessage(PersonalApiKeyNoticePolicy.NOTICE_TEXT)
                .setPositiveButton("확인", null)
                .show()
        } catch (_: Exception) {}
    }

    private fun setupApiSettingsUi() {
        val providers = RoutingProvider.entries
        spinnerRoutingProvider.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            providers.map { it.labelKo }
        )
        val keys = RouteApiSettings.load(this)
        spinnerRoutingProvider.setSelection(keys.provider.ordinal.coerceIn(0, providers.size - 1))
        etTmapKey.setText(keys.tmapKey)
        etKakaoKey.setText(keys.kakaoRestKey)
        etOdsayKey.setText(keys.odsayKey)
        etGoogleKey.setText(keys.googleKey)
        etNaverId.setText(keys.naverClientId)
        etNaverSecret.setText(keys.naverClientSecret)
        etDataGoKrKey.setText(keys.dataGoKrKey)
        etSeoulSubwayKey.setText(keys.seoulSubwayKey)
        etSeoulTDataKey.setText(keys.seoulTDataKey)
        etSeoulSignalItstId.setText(keys.seoulSignalItstId)
        etPoliceSignalKey.setText(keys.policeSignalKey)
        // v1.00 (#2): 무료 공공 API 3종 본인 키
        etTrafficLinkKey.setText(keys.trafficLinkKey)
        etVworldKey.setText(keys.vworldKey)
        etBuildingLedgerKey.setText(keys.buildingLedgerKey)
        etSponsorUrl.setText(RouteApiSettings.loadSponsorUrl(this))
        // v0.95 (#6 PERSONAL-API-KEY-NOTICE-AND-ODSAY-FIRST-01): 키가 하나도 없으면 개인 API 키 필수 안내 배너를 보여 준다
        fun refreshPersonalKeyNotice() {
            try {
                findViewById<TextView?>(R.id.tvPersonalKeyNotice)?.visibility =
                    if (PersonalApiKeyNoticePolicy.shouldShowNotice(RouteApiSettings.load(this).hasAnyRouteKey)) View.VISIBLE else View.GONE
            } catch (_: Exception) {}
        }
        refreshPersonalKeyNotice()
        // v6.2: 음성 피드백 비공개 저장소·토큰
        // v6.4.1: 저장소를 비워 두면 기본 비공개 저장소(ssil247-boop/Balni-navi-feedback-)를 쓴다 — 빈칸이면 힌트로 보인다.
        etFeedbackRepo.setText(FeedbackSettings.loadRepo(this))
        etFeedbackRepo.hint = FeedbackSettings.DEFAULT_FEEDBACK_REPO
        etFeedbackToken.setText(FeedbackSettings.loadToken(this))
        btnSaveApiKeys.setOnClickListener {
            val provider = providers.getOrElse(spinnerRoutingProvider.selectedItemPosition) { RoutingProvider.AUTO }
            RouteApiSettings.save(
                this,
                RouteApiKeys(
                    provider = provider,
                    tmapKey = etTmapKey.text.toString(),
                    kakaoRestKey = etKakaoKey.text.toString(),
                    odsayKey = etOdsayKey.text.toString(),
                    googleKey = etGoogleKey.text.toString(),
                    naverClientId = etNaverId.text.toString(),
                    naverClientSecret = etNaverSecret.text.toString(),
                    dataGoKrKey = etDataGoKrKey.text.toString(),
                    seoulSubwayKey = etSeoulSubwayKey.text.toString(),
                    seoulTDataKey = etSeoulTDataKey.text.toString(),
                    policeSignalKey = etPoliceSignalKey.text.toString(),
                    seoulSignalItstId = etSeoulSignalItstId.text.toString(),
                    // v6.0.1 긴급 핫픽스: 누락 시 API 키 저장 때 암호화 저장된 오피넷 키가 "" 로 덮여 사라졌다
                    opinetKey = etOpinetKey.text.toString(),
                    // v1.00 (#2): 공공 API 3종 본인 키(비면 미사용 — 기존 무료 흐름 그대로)
                    trafficLinkKey = etTrafficLinkKey.text.toString(),
                    vworldKey = etVworldKey.text.toString(),
                    buildingLedgerKey = etBuildingLedgerKey.text.toString()
                )
            )
            RouteApiSettings.saveSponsorUrl(this, etSponsorUrl.text.toString())
            // v6.2: 음성 피드백 설정 저장(EncryptedSharedPreferences)
            FeedbackSettings.save(SecurePrefsFactory.getOrCreate(this), etFeedbackRepo.text.toString(), etFeedbackToken.text.toString())
            etSponsorUrl.setText(RouteApiSettings.loadSponsorUrl(this))
            hideKeyboard()
            Toast.makeText(this, "API 키를 저장했습니다", Toast.LENGTH_SHORT).show()
            refreshPersonalKeyNotice()
        }
        // v5.2: 모든 API 키 입력 칸에 👁️ 보기/숨기기 + 📋 복사 (펌업 비밀번호는 대상 아님)
        wireApiKeyRevealAndCopy()
        // v5.2 (#18): 익명 도로 제보 공유 ON/OFF · 중계 URL
        setupRoadReportSettingsUi()
    }

    /**
     * v5.2: API 키 칸을 처음에는 `…` 로 가리고, `👁️ 보기` 로 원문을 펼쳐 보며 `📋 복사` 로 복사한다.
     * (요청: "Api키가 ...으로 보여 앞으로 내가 볼 때는 ...보기 기능과 복사기능 넣어")
     */
    private var apiKeyFields: List<Pair<EditText, String>> = emptyList()

    private fun wireApiKeyRevealAndCopy() {
        val fields = listOf(
            etTmapKey to "etTmapKey",
            etKakaoKey to "etKakaoKey",
            etOdsayKey to "etOdsayKey",
            etGoogleKey to "etGoogleKey",
            etNaverId to "etNaverId",
            etNaverSecret to "etNaverSecret",
            etDataGoKrKey to "etDataGoKrKey",
            etSeoulSubwayKey to "etSeoulSubwayKey",
            etSeoulTDataKey to "etSeoulTDataKey",
            etSeoulSignalItstId to "etSeoulSignalItstId",
            etPoliceSignalKey to "etPoliceSignalKey",
            etOpinetKey to "etOpinetKey",
            etFeedbackToken to "etFeedbackToken",
            etTrafficLinkKey to "etTrafficLinkKey",
            etVworldKey to "etVworldKey",
            etBuildingLedgerKey to "etBuildingLedgerKey"
        )
        apiKeyFields = fields
        for ((edit, name) in fields) {
            val toggleId = resources.getIdentifier("btnToggle_$name", "id", packageName)
            val copyId = resources.getIdentifier("btnCopy_$name", "id", packageName)
            if (toggleId == 0 || copyId == 0) continue
            val toggle = findViewById<Button>(toggleId)
            val copy = findViewById<Button>(copyId)
            // 처음에는 가림(…) — 보기 버튼으로 원문 표시
            edit.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            toggle.text = "👁️ 보기"
            toggle.setOnClickListener {
                val masked = edit.transformationMethod is android.text.method.PasswordTransformationMethod
                if (masked) {
                    edit.transformationMethod = null
                    toggle.text = "👁️ 숨기기"
                } else {
                    edit.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
                    toggle.text = "👁️ 보기"
                }
                try { edit.setSelection(edit.text.length) } catch (_: Exception) {}
            }
            copy.setOnClickListener {
                val value = edit.text.toString().trim()
                if (value.isEmpty()) {
                    Toast.makeText(this, "복사할 값이 없어요", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                copyToClipboard(name, value)
                Toast.makeText(this, "복사됐어요", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** v5.2 (#18): 익명 도로 제보 공유 스위치 · 중계 URL 설정 UI */
    private fun setupRoadReportSettingsUi() {
        val sw = switchRoadReportShare ?: return
        sw.isChecked = RoadReportSettings.isShareEnabled(this)
        etRoadReportRelayUrl?.setText(RoadReportSettings.relayUrl(this))
        updateRoadReportQueueText()
        btnSaveRoadReportSettings?.setOnClickListener {
            val url = etRoadReportRelayUrl?.text?.toString()?.trim().orEmpty()
            if (url.isNotEmpty() && !RoadReportUploader.isAllowedRelayUrl(url)) {
                Toast.makeText(this, "중계 서버 URL 은 https:// 로 시작해야 해요", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            RoadReportSettings.setShareEnabled(this, sw.isChecked)
            RoadReportSettings.setRelayUrl(this, url)
            Toast.makeText(
                this,
                if (sw.isChecked) "익명 도로 제보 공유를 켰어요" else "익명 도로 제보 공유를 껐어요",
                Toast.LENGTH_SHORT
            ).show()
            if (sw.isChecked && url.isNotEmpty()) RoadReportSettings.flushAsync(applicationContext, reportFlushExecutor)
            updateRoadReportQueueText()
        }
    }

    private fun updateRoadReportQueueText() {
        val q = RoadReportSettings.queue(applicationContext).size()
        val on = RoadReportSettings.isShareEnabled(this)
        val url = RoadReportSettings.relayUrl(this)
        roadReportQueueText?.text = buildString {
            append(RoadReportSettings.CONSENT_TEXT)
            append("\n지금: ").append(if (on) "공유 ON" else "공유 OFF")
            append(" · 대기 중인 제보 ").append(q).append("건")
            // v5.8 (9): 중계 미배포·공유 OFF 여도 상태를 솔직하게 표시
            append("\n").append(RoadReportSettings.statusSummary(this@MainActivity))
        }
        // v5.8 (9): 공유 ON + 중계 URL 이 있고 밀린 큐가 있으면 곧바로 전송을 시도한다.
        if (on && url.isNotBlank() && q > 0) {
            try { RoadReportSettings.flushAsync(applicationContext, reportFlushExecutor) } catch (_: Exception) {}
        }
    }

    private fun updateFullStepsList() {
        val items = fullRouteSteps.mapIndexed { i, step ->
            buildString {
                append(i + 1).append(". ").append(step.instruction)
                if (step.departTime.isNotBlank() || step.arriveTime.isNotBlank()) {
                    append(" · ").append(step.departTime).append("→").append(step.arriveTime)
                }
                if (step.realtime.isNotBlank()) append(" · ").append(step.realtime)
                append(" — ").append(formatDist(step.distance))
            }
        }
        navFullStepsList.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
    }

    // ─────────────────────────────────────────────────────────────────────
    // v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`): 벡터지도(3D) · 지도 엔진 설정
    // ─────────────────────────────────────────────────────────────────────

    /**
     * ⚙️ 설정 > 지도 엔진(기존 OSM / 벡터지도 3D) · 주간/야간 스타일 · 3D 기울기 · 안경 주변 건물(nbOl) UI.
     * 기본값은 **기존 OSM** — v0.99 와 동작이 같다. 벡터는 64비트·비저메모리 기기에서만 켜지고 실패 시 자동 폴백한다.
     */
    private fun setupMapEngineUi() {
        navVectorAttribution = findViewById(R.id.navVectorAttribution)
        radioGroupMapEngine = findViewById(R.id.radioGroupMapEngine)
        radioMapEngineOsm = findViewById(R.id.radioMapEngineOsm)
        radioMapEngineVector = findViewById(R.id.radioMapEngineVector)
        radioGroupMapTheme = findViewById(R.id.radioGroupMapTheme)
        radioMapThemeAuto = findViewById(R.id.radioMapThemeAuto)
        radioMapThemeDay = findViewById(R.id.radioMapThemeDay)
        radioMapThemeNight = findViewById(R.id.radioMapThemeNight)
        switchMapTilt3d = findViewById(R.id.switchMapTilt3d)
        switchNearbyHudBuildings = findViewById(R.id.switchNearbyHudBuildings)
        spinnerNearbyHudMax = findViewById(R.id.spinnerNearbyHudMax)
        val container = findViewById<FrameLayout>(R.id.mapContainer)
        vectorMapController = VectorMapController(
            activity = this,
            container = container,
            crashLog = { label, t -> recordNonFatal(label, t) },
            onFallback = { reason -> onVectorFallback(reason) }
        )
        mapThemeMode = MapEngineSettings.loadTheme(this)
        mapTilt3d = MapEngineSettings.loadTilt3d(this)
        when (mapThemeMode) {
            MapThemeMode.AUTO -> radioMapThemeAuto.isChecked = true
            MapThemeMode.DAY -> radioMapThemeDay.isChecked = true
            MapThemeMode.NIGHT -> radioMapThemeNight.isChecked = true
        }
        radioGroupMapTheme.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.radioMapThemeDay -> MapThemeMode.DAY
                R.id.radioMapThemeNight -> MapThemeMode.NIGHT
                else -> MapThemeMode.AUTO
            }
            mapThemeMode = mode
            MapEngineSettings.saveTheme(this, mode)
            if (activeMapEngine == MapEngine.VECTOR && !vectorSessionFallback) {
                val style = currentStyleForNow()
                if (MapEnginePolicy.shouldReloadStyle(currentMapStyle, style)) {
                    currentMapStyle = style
                    vectorMapController?.applyStyle(style)
                }
            }
        }
        switchMapTilt3d.isChecked = mapTilt3d
        switchMapTilt3d.setOnCheckedChangeListener { _, checked ->
            mapTilt3d = checked
            MapEngineSettings.saveTilt3d(this, checked)
        }
        val savedEngine = MapEngineSettings.loadEngine(this)
        if (savedEngine == MapEngine.VECTOR) radioMapEngineVector.isChecked = true else radioMapEngineOsm.isChecked = true
        radioGroupMapEngine.setOnCheckedChangeListener { _, checkedId ->
            val engine = if (checkedId == R.id.radioMapEngineVector) MapEngine.VECTOR else MapEngine.OSM
            MapEngineSettings.saveEngine(this, engine)
            if (engine == MapEngine.OSM) vectorSessionFallback = false
            applyMapEngineSetting(engine, showNotice = true)
        }
        // v1.00 (#1): 안경 주변 건물(nbOl) ON/OFF · 1~5동 — 기존 NearbyBuildingClient 설정 API 를 그대로 쓴다
        try { NearbyBuildingClient.loadHudSettings(this) } catch (_: Exception) {}
        switchNearbyHudBuildings.isChecked = try { NearbyBuildingClient.isHudEnabled() } catch (_: Exception) { true }
        spinnerNearbyHudMax.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, listOf("1동", "2동", "3동", "4동", "5동")
        )
        val hudMaxNow = try { NearbyBuildingClient.hudMaxCount() } catch (_: Exception) { com.rokid.hud.shared.guide.NearbyBuildingPolicy.HUD_MAX_DEFAULT }
        spinnerNearbyHudMax.setSelection((hudMaxNow - 1).coerceIn(0, 4), false)
        fun saveNearbyHudSettings() {
            val max = spinnerNearbyHudMax.selectedItemPosition + 1
            try { NearbyBuildingClient.setHudSettings(this, switchNearbyHudBuildings.isChecked, max) } catch (_: Exception) {}
        }
        switchNearbyHudBuildings.setOnCheckedChangeListener { _, _ -> saveNearbyHudSettings() }
        spinnerNearbyHudMax.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { saveNearbyHudSettings() }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        // 저장된 엔진으로 시작 — 기본 OSM 이면 v0.99 와 완전히 동일하게 동작한다
        applyMapEngineSetting(savedEngine, showNotice = false)
    }

    /** 지금 시각·터널 여부로 정할 지도 스타일 — 자동은 기존 야간 기준(19~07시)을 재사용한다. */
    private fun currentStyleForNow(): MapStyleKind {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val inTunnel = try { service?.tunnelPortalName() != null } catch (_: Exception) { false }
        return MapThemeSchedulePolicy.styleFor(mapThemeMode, hour, inTunnel)
    }

    private fun isGuidanceDrivingNow(): Boolean {
        if (isWalkingGuidanceNow()) return false
        val modeKey = (currentRouteResult?.mode ?: travelMode.key).trim().lowercase()
        return modeKey == "driving" || travelMode == TravelMode.DRIVING
    }

    /** 요청 엔진 적용 — 벡터 지원 불가(32비트·저메모리)나 세션 폴백이면 기존 OSM 으로 떨어진다. */
    private fun applyMapEngineSetting(requested: MapEngine, showNotice: Boolean) {
        val is64 = try { Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() } catch (_: Exception) { false }
        val lowRam = try {
            (getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true
        } catch (_: Exception) { false }
        val reason = MapEnginePolicy.fallbackReason(requested, is64, lowRam)
        val resolved = MapEnginePolicy.resolveEngine(requested, is64, lowRam, vectorSessionFallback)
        if (resolved == MapEngine.VECTOR) {
            val c = vectorMapController
            val style = currentStyleForNow()
            val started = try { c?.start(style) == true } catch (_: Throwable) { false }
            if (started && !vectorSessionFallback) {
                currentMapStyle = style
                c?.applyStyle(style)
                activeMapEngine = MapEngine.VECTOR
                if (::navMapView.isInitialized) navMapView.visibility = View.GONE
                navVectorAttribution?.visibility = View.VISIBLE
                val (lat, lng) = try {
                    service?.getLastLocation() ?: defaultMapCenter()
                } catch (_: Exception) { defaultMapCenter() }
                renderVectorNow(lat, lng, navMapZoom, navMapOrientationDeg, phoneHeadingHoldDeg, isWalkingGuidanceNow())
                pushVectorModel()
                return
            }
            // 시작 실패 → onVectorFallback 이 vectorSessionFallback=true 로 만들고 OSM 으로 내린다
        }
        activeMapEngine = MapEngine.OSM
        currentMapStyle = null
        if (::navMapView.isInitialized) {
            navMapView.visibility = View.VISIBLE
            try { navMapView.invalidate() } catch (_: Exception) {}
        }
        navVectorAttribution?.visibility = View.GONE
        try { vectorMapController?.destroy() } catch (_: Throwable) {}
        if (showNotice) {
            when {
                reason != null -> Toast.makeText(this, reason.messageKo, Toast.LENGTH_LONG).show()
                requested == MapEngine.VECTOR && vectorSessionFallback ->
                    Toast.makeText(this, VectorEngineFailure.INIT_FAILED.messageKo, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** 벡터 초기화·스타일 로드 실패 콜백 — 이번 세션은 기존 OSM 으로 안전 폴백(다음 앱 실행에 다시 시도). */
    private fun onVectorFallback(reason: VectorEngineFailure) {
        vectorSessionFallback = true
        runOnUiThread {
            try { vectorMapController?.destroy() } catch (_: Throwable) {}
            activeMapEngine = MapEngine.OSM
            currentMapStyle = null
            if (::navMapView.isInitialized) {
                navMapView.visibility = View.VISIBLE
                try { navMapView.invalidate() } catch (_: Exception) {}
            }
            navVectorAttribution?.visibility = View.GONE
            try { Toast.makeText(this, reason.messageKo, Toast.LENGTH_LONG).show() } catch (_: Exception) {}
        }
    }

    /** 벡터지도 오버레이 마커 — 장소 핀·대중교통·랜드마크·아파트·다음 회전/출구 지점(3경로 공용 데이터). */
    private fun buildVectorMarkers(lat: Double, lng: Double, headingDeg: Double): List<MapMarker> {
        val out = ArrayList<MapMarker>()
        try {
            selectedDest?.let { d ->
                if (MapDefaultCenterPolicy.isValid(d.lat, d.lng)) {
                    out.add(MapMarker("place", MapMarker.KIND_PLACE, d.lat, d.lng, d.displayName.substringBefore(",").trim().take(20)))
                }
            }
        } catch (_: Exception) {}
        try {
            for (p in service?.transitMapPoisNow().orEmpty()) {
                val kind = if (p.kind == com.rokid.hud.shared.guide.TransitMapIconPolicy.KIND_SUBWAY) "transit_subway" else "transit_bus"
                out.add(MapMarker("$kind|${p.lat}|${p.lng}|${p.name}", kind, p.lat, p.lng,
                    com.rokid.hud.shared.guide.TransitMapIconPolicy.labelOf(p.name)))
            }
        } catch (_: Exception) {}
        try {
            val wanted = LinkedHashSet<String>()
            val items = service?.landmarkPoisNow().orEmpty()
            for (lm in items) {
                val cat = com.rokid.hud.shared.guide.MapPoiIconPolicy.category(lm.kind, lm.name)
                if (cat.isEmpty() || cat == com.rokid.hud.shared.guide.MapPoiIconPolicy.APARTMENT) continue
                val key = "$cat|${lm.lat}|${lm.lng}|${lm.name}"
                if (key in wanted) continue
                if (wanted.size >= 6) break
                wanted.add(key)
                val kind = when (cat) {
                    com.rokid.hud.shared.guide.MapPoiIconPolicy.SUBWAY -> "poi_subway"
                    com.rokid.hud.shared.guide.MapPoiIconPolicy.GOV -> "poi_gov"
                    else -> "poi_landmark"
                }
                out.add(MapMarker(key, kind, lm.lat, lm.lng, lm.name.trim().take(10)))
            }
            // 주요 아파트 — osmdroid 마커와 같은 공용 정책 결과(저줌 숨김·겹침 숨김·목적지 가점) 그대로
            val destLat = selectedDest?.lat ?: 0.0
            val destLng = selectedDest?.lng ?: 0.0
            val apts = com.rokid.hud.shared.guide.ApartmentPoiPolicy.selectForMap(
                items, navMapZoom, lat, lng, destLat = destLat, destLng = destLng
            )
            for (apt in apts) {
                val label = com.rokid.hud.shared.guide.ApartmentLabelShortener.shorten(apt.name)
                out.add(MapMarker("apt|${apt.lat}|${apt.lng}|${apt.name}", "poi_apartment", apt.lat, apt.lng, label))
            }
        } catch (_: Exception) {}
        // 다음 회전/출구 지점 — 출구·회전 오버레이(없으면 표시하지 않는다)
        try {
            val nav = service?.navigationManager
            val navigating = nav?.isNavigating == true
            val steps = if (navigating) nav!!.steps else fullRouteSteps
            val idx = if (navigating) nav!!.currentStepIndex else 0
            val maneuver = steps.getOrNull(idx)?.maneuver.orEmpty()
            MapRenderModelBuilder.nextTurnMarker(steps, idx, maneuver = maneuver)?.let { out.add(it) }
        } catch (_: Exception) {}
        return out
    }

    /** 한 시점의 벡터지도 모델 구성 — 경로(모델)·유휴경로·내 위치·마커·건물 윤곽. */
    private fun buildVectorModel(lat: Double, lng: Double, headingDeg: Double): MapScreenModel {
        val user = MapRenderModelBuilder.userMarker(
            lat, lng, headingDeg, visible = MapDefaultCenterPolicy.isValid(lat, lng)
        )
        val polygons = ArrayList<MapPolygon>()
        polygons.addAll(placeOutlinePolygons)
        try {
            if (MapDefaultCenterPolicy.isValid(lat, lng)) {
                for (b in NearbyBuildingClient.forPhone(lat, lng)) {
                    if (b.polygon.size >= 3) polygons.add(MapPolygon("nearby", 3, b.polygon.map { MapLatLng(it[0], it[1]) }))
                }
            }
        } catch (_: Exception) {}
        return MapScreenModel(
            engine = MapEngine.VECTOR,
            style = currentMapStyle ?: currentStyleForNow(),
            route = vectorRouteModel,
            idleRoute = MapRenderModelBuilder.idleRoute(idleRouteWaypoints),
            user = user,
            markers = buildVectorMarkers(lat, lng, headingDeg),
            polygons = polygons
        )
    }

    /** 200ms 틱·유휴 틱에서 벡터지도 카메라·오버레이를 갱신한다(같은 입력 = OSM 과 동일). */
    private fun renderVectorNow(
        lat: Double, lng: Double, zoom: Double, orientationDeg: Double, travelHeading: Double, walking: Boolean
    ) {
        val c = vectorMapController ?: return
        if (activeMapEngine != MapEngine.VECTOR) return
        try {
            val style = currentStyleForNow()
            if (MapEnginePolicy.shouldReloadStyle(currentMapStyle, style)) {
                currentMapStyle = style
                c.applyStyle(style)
            }
            val bearing = MapEnginePolicy.vectorBearingDegFromOsmOrientation(orientationDeg)
            val h = if (::navMapView.isInitialized && navMapView.height > 0) navMapView.height else 1200
            val speed = try { service?.speedKmhNow() ?: 0.0 } catch (_: Exception) { 0.0 }
            val tilt = MapEnginePolicy.tiltFor(isGuidanceDrivingNow(), speed, mapTilt3d)
            val vectorZoom = zoom + MapEnginePolicy.vectorWalkZoomBonus(walking)
            c.applyCamera(VectorMapController.CameraSpec(
                lat = lat, lng = lng, zoom = vectorZoom, bearingDeg = bearing,
                tiltDeg = tilt, paddingTopPx = PhoneNavMapPolicy.userOffsetPx(h)
            ))
            c.renderModel(buildVectorModel(lat, lng, travelHeading))
        } catch (e: Exception) {
            recordNonFatal("renderVectorNow", e)
        }
    }

    /** 경로·유휴경로·건물 윤곽이 바뀐 뒤 벡터지도에 즉시 반영(카메라는 다음 틱). */
    private fun pushVectorModel() {
        if (activeMapEngine != MapEngine.VECTOR) return
        val c = vectorMapController ?: return
        try {
            val (lat, lng) = try { service?.getLastLocation() ?: Pair(0.0, 0.0) } catch (_: Exception) { Pair(0.0, 0.0) }
            c.renderModel(buildVectorModel(lat, lng, phoneHeadingHoldDeg))
        } catch (e: Exception) {
            recordNonFatal("pushVectorModel", e)
        }
    }

    private fun initNavMap() {
        navMapView.setTileSource(TileSourceFactory.MAPNIK)
        navMapView.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        navMapView.setMultiTouchControls(true)
        navMapView.controller.setZoom(PhoneNavMapPolicy.DRIVE_ZOOM)
        // v5.1: 위치를 아직 못 받았을 때 osmdroid 기본 중심 (0,0)(바다)에 놓이던 문제 수정 —
        //      마지막 유효 위치 → 저장된 집/회사 → 인천시청(공개 좌표)으로 바로 지도를 띄운다.
        navMapZoom = PhoneNavMapPolicy.DRIVE_ZOOM
        val startCenter = defaultMapCenter()
        navMapView.controller.setCenter(GeoPoint(startCenter.first, startCenter.second))
        // v3.8: 내 위치(방향 화살표/콘) 마커 — 지도 회전과 별도로 유지한다
        val marker = Marker(navMapView).apply {
            icon = buildUserMarkerIcon()
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setOnMarkerClickListener(null)
            isDraggable = false
            // v5.1: 실제 위치를 받기 전에는 (0,0) 바다 위에 화살표를 띄우지 않는다.
            setVisible(false)
        }
        userMarker = marker
        navMapView.overlays.add(marker)
    }

    /** v0.76 (TRANSIT-MAP-ICON-01): 폰 지도 대중교통 아이콘 마커 갱신 — 실제 경로 정류장·역 좌표만 쓴다. */
    private fun updateTransitPoiMarkers() {
        if (!::navMapView.isInitialized) return
        val pois = try { service?.transitMapPoisNow().orEmpty() } catch (_: Exception) { emptyList() }
        val wanted = HashMap<String, com.rokid.hud.shared.guide.TransitMapPoi>()
        for (p in pois) {
            val key = p.kind + "|" + String.format(java.util.Locale.US, "%.4f", p.lat) + "|" +
                String.format(java.util.Locale.US, "%.4f", p.lng) + "|" + p.name
            wanted[key] = p
        }
        val it = transitPoiMarkers.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (!wanted.containsKey(e.key)) {
                navMapView.overlays.remove(e.value)
                it.remove()
            }
        }
        for ((key, p) in wanted) {
            val existing = transitPoiMarkers[key]
            if (existing != null) {
                existing.position = GeoPoint(p.lat, p.lng)
                continue
            }
            val m = Marker(navMapView).apply {
                position = GeoPoint(p.lat, p.lng)
                // v0.77 (WALK-TRANSIT-DEMO-ICON-01 ②): 아이콘 + 이름 라벨을 함께 그린 마커
                icon = buildTransitPoiMarkerIcon(p.kind, p.name)
                setAnchor(0.12f, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener(null)
                isDraggable = false
                title = p.name
            }
            transitPoiMarkers[key] = m
            navMapView.overlays.add(m)
        }
    }

    /**
     * v0.83 (MAP-SUBWAY-GOV-ICON-01): 폰 지도에 지하철역·관공서·랜드마크를 **작은 아이콘 + 작은 이름**으로 표시한다.
     * 분류는 안경 HUD 와 같은 [com.rokid.hud.shared.guide.MapPoiIconPolicy] 를 쓴다(osmdroid 마커는 항상 upright).
     */
    private fun updateLandmarkPoiMarkers() {
        if (!::navMapView.isInitialized) return
        val items = try { service?.landmarkPoisNow().orEmpty() } catch (_: Exception) { emptyList() }
        val wanted = LinkedHashMap<String, com.rokid.hud.shared.protocol.LandmarkItem>()
        for (lm in items) {
            val cat = com.rokid.hud.shared.guide.MapPoiIconPolicy.category(lm.kind, lm.name)
            // v0.97 (#3): 아파트는 updateApartmentPoiMarkers 가 저줌/겹침 숨김과 함께 따로 그린다
            if (cat.isEmpty() || cat == com.rokid.hud.shared.guide.MapPoiIconPolicy.APARTMENT) continue
            val key = cat + "|" + String.format(java.util.Locale.US, "%.4f", lm.lat) + "|" + String.format(java.util.Locale.US, "%.4f", lm.lng) + "|" + lm.name
            if (wanted.size < 6) wanted[key] = lm
        }
        val it = landmarkPoiMarkers.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (!wanted.containsKey(e.key)) {
                navMapView.overlays.remove(e.value)
                it.remove()
            }
        }
        for ((key, lm) in wanted) {
            val existing = landmarkPoiMarkers[key]
            if (existing != null) { existing.position = GeoPoint(lm.lat, lm.lng); continue }
            val m = Marker(navMapView).apply {
                position = GeoPoint(lm.lat, lm.lng)
                icon = buildLandmarkPoiMarkerIcon(com.rokid.hud.shared.guide.MapPoiIconPolicy.category(lm.kind, lm.name), lm.name)
                setAnchor(0.12f, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener(null)
                isDraggable = false
                title = lm.name
            }
            landmarkPoiMarkers[key] = m
            navMapView.overlays.add(m)
        }
    }

    /** v0.83 (MAP-SUBWAY-GOV-ICON-01): 지하철역·관공서·랜드마크 폰 지도 마커 — 작은 원 + 모양 + 작은 이름. */
    private fun buildLandmarkPoiMarkerIcon(category: String, name: String): BitmapDrawable {
        val size = (16 * resources.displayMetrics.density).toInt().coerceAtLeast(30)
        val label = name.trim().take(10)
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.52f
            typeface = android.graphics.Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = size * 0.12f
            typeface = android.graphics.Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textW = if (label.isBlank()) 0f else txt.measureText(label)
        val width = (size + 4 + textW + 6).toInt().coerceAtLeast(size)
        val bmp = Bitmap.createBitmap(width, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f
        val cy = size / 2f
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(cx, cy, size * 0.46f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.055f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        val r = size * 0.22f
        when (category) {
            com.rokid.hud.shared.guide.MapPoiIconPolicy.SUBWAY -> {
                p.color = Color.parseColor("#1E88E5")
                c.drawRoundRect(cx - r, cy - r, cx + r, cy + r * 0.55f, size * 0.04f, size * 0.04f, p)
                c.drawLine(cx - r * 0.15f, cy - r * 0.05f, cx - r * 0.05f, cy + r * 0.05f, p)
                c.drawCircle(cx - r * 0.45f, cy + r * 0.8f, size * 0.03f, p)
                c.drawCircle(cx + r * 0.45f, cy + r * 0.8f, size * 0.03f, p)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.GOV -> {
                p.color = Color.parseColor("#2E7D32")
                c.drawLine(cx - r, cy - r * 0.4f, cx, cy - r, p)
                c.drawLine(cx, cy - r, cx + r, cy - r * 0.4f, p)
                for (dx in listOf(-r * 0.55f, 0f, r * 0.55f)) c.drawLine(cx + dx, cy - r * 0.2f, cx + dx, cy + r * 0.55f, p)
                c.drawLine(cx - r, cy + r * 0.75f, cx + r, cy + r * 0.75f, p)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.APARTMENT -> {
                // v0.97 (#3): 아파트 건물 픽토그램 — 낮은 동 + 높은 동 + 창문 점 + 바닥선
                p.color = Color.parseColor("#1E88E5")
                c.drawRoundRect(cx - r * 1.05f, cy + r * 0.05f, cx - r * 0.10f, cy + r * 0.80f, r * 0.08f, r * 0.08f, p)
                c.drawRoundRect(cx + r * 0.02f, cy - r * 0.85f, cx + r * 1.05f, cy + r * 0.80f, r * 0.08f, r * 0.08f, p)
                c.drawCircle(cx - r * 0.58f, cy + r * 0.45f, r * 0.10f, p)
                c.drawCircle(cx + r * 0.35f, cy - r * 0.30f, r * 0.10f, p)
                c.drawCircle(cx + r * 0.35f, cy + r * 0.30f, r * 0.10f, p)
                c.drawLine(cx - r * 1.25f, cy + r * 0.85f, cx + r * 1.25f, cy + r * 0.85f, p)
            }
            else -> {
                p.color = Color.parseColor("#EF6C00")
                val path = android.graphics.Path()
                for (i in 0 until 10) {
                    val rad = if (i % 2 == 0) r * 1.15f else r * 0.5f
                    val ang = Math.toRadians(-90.0 + i * 36.0)
                    val px = cx + (Math.cos(ang) * rad).toFloat()
                    val py = cy + (Math.sin(ang) * rad).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                c.drawPath(path, p)
            }
        }
        if (label.isNotBlank()) {
            val ty = cy - (txt.descent() + txt.ascent()) / 2f
            val tx = size + 2f
            stroke.textSize = txt.textSize
            c.drawText(label, tx, ty, stroke)
            c.drawText(label, tx, ty, txt)
        }
        return BitmapDrawable(resources, bmp)
    }

    /**
     * v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): 폰 지도 주요 아파트 마커 — 건물 픽토그램 + 축약 이름.
     * `ApartmentPoiPolicy.selectForMap` 이 **저줌 숨김(줌 [MAP_MIN_ZOOM] 미만)·라벨 겹침 숨김**을 먼저 적용한다.
     */
    private fun updateApartmentPoiMarkers() {
        if (!::navMapView.isInitialized) return
        val items = try { service?.landmarkPoisNow().orEmpty() } catch (_: Exception) { emptyList() }
        val (lat, lng) = try { service?.getLastLocation() ?: Pair(0.0, 0.0) } catch (_: Exception) { Pair(0.0, 0.0) }
        // v0.98 (#1): 목적지 주변 우선 가점 — 도착지 아파트가 먼저 보이게(세대수 미표시)
        val destLat = selectedDest?.lat ?: 0.0
        val destLng = selectedDest?.lng ?: 0.0
        val visible = com.rokid.hud.shared.guide.ApartmentPoiPolicy.selectForMap(items, navMapZoom, lat, lng, destLat = destLat, destLng = destLng)
        val wanted = LinkedHashMap<String, com.rokid.hud.shared.protocol.LandmarkItem>()
        for (it in visible) {
            val key = String.format(java.util.Locale.US, "%.4f", it.lat) + "|" +
                String.format(java.util.Locale.US, "%.4f", it.lng) + "|" + it.name
            wanted[key] = it
        }
        val iter = apartmentPoiMarkers.entries.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            if (!wanted.containsKey(e.key)) {
                navMapView.overlays.remove(e.value)
                iter.remove()
            }
        }
        for ((key, apt) in wanted) {
            val existing = apartmentPoiMarkers[key]
            if (existing != null) { existing.position = GeoPoint(apt.lat, apt.lng); continue }
            val label = com.rokid.hud.shared.guide.ApartmentLabelShortener.shorten(apt.name)
            val m = Marker(navMapView).apply {
                position = GeoPoint(apt.lat, apt.lng)
                icon = buildApartmentMarkerIcon(label)
                setAnchor(0.12f, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener(null)
                isDraggable = false
                title = apt.name
            }
            apartmentPoiMarkers[key] = m
            navMapView.overlays.add(m)
        }
    }

    /**
     * v0.98 (#5 A3 `v0.98-NEARBY-BUILDING-HEIGHT-OUTLINE-01`): 주변 대형 건물(160m 안 5층↑, 최대 8동)
     * 얇은 외곽선을 폰 지도에 그린다 — 이름 있는 건물은 마커 라벨. 데이터 없으면 아무것도 그리지 않는다.
     */
    private fun updateNearbyBuildingOutlines() {
        if (!::navMapView.isInitialized) return
        val (lat, lng) = try { service?.getLastLocation() ?: Pair(0.0, 0.0) } catch (_: Exception) { Pair(0.0, 0.0) }
        if (lat == 0.0 && lng == 0.0) return
        val items = try { NearbyBuildingClient.forPhone(lat, lng) } catch (_: Exception) { emptyList() }
        val key = items.joinToString("|") { "${it.lat.toFloat()}:${it.lng.toFloat()}:${it.heightM.toInt()}" }
        if (key == nearbyBuildingOverlayKey) return
        nearbyBuildingOverlayKey = key
        for (o in nearbyBuildingOverlays) navMapView.overlays.remove(o)
        nearbyBuildingOverlays.clear()
        for (b in items) {
            val poly = Polygon().apply {
                setPoints(b.polygon.map { GeoPoint(it[0], it[1]) })
                outlinePaint.color = Color.parseColor("#6642A5F5")
                outlinePaint.strokeWidth = 3f
                fillPaint.color = Color.parseColor("#1442A5F5")
                title = b.name.ifBlank { "건물 (OSM)" }
            }
            nearbyBuildingOverlays.add(poly)
            navMapView.overlays.add(poly)
        }
    }

    /** v0.97 (#3): 폰 지도 아파트 마커 그림 — 흰 원 + 건물 픽토그램 + 축약 이름(검은 외곽선). */
    private fun buildApartmentMarkerIcon(label: String): BitmapDrawable {
        val size = (16 * resources.displayMetrics.density).toInt().coerceAtLeast(30)
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.52f
            typeface = android.graphics.Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = size * 0.12f
            typeface = android.graphics.Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textW = if (label.isBlank()) 0f else txt.measureText(label)
        val width = (size + 4 + textW + 6).toInt().coerceAtLeast(size)
        val bmp = Bitmap.createBitmap(width, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f
        val cy = size / 2f
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(cx, cy, size * 0.46f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.055f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = Color.parseColor("#1E88E5")
        val h = size * 0.36f; val w = size * 0.40f
        // 건물 픽토그램 — 낮은 동 + 높은 동 + 창문 점 + 바닥선
        c.drawRoundRect(cx - w * 0.58f, cy + h * 0.05f, cx - w * 0.04f, cy + h * 0.52f, size * 0.03f, size * 0.03f, p)
        c.drawRoundRect(cx + w * 0.04f, cy - h * 0.55f, cx + w * 0.58f, cy + h * 0.52f, size * 0.03f, size * 0.03f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx - w * 0.31f, cy + h * 0.28f, size * 0.028f, p)
        c.drawCircle(cx + w * 0.31f, cy - h * 0.22f, size * 0.028f, p)
        c.drawCircle(cx + w * 0.31f, cy + h * 0.18f, size * 0.028f, p)
        if (label.isNotBlank()) {
            val ty = cy - (txt.descent() + txt.ascent()) / 2f
            val tx = size + 2f
            stroke.textSize = txt.textSize
            c.drawText(label, tx, ty, stroke)
            c.drawText(label, tx, ty, txt)
        }
        return BitmapDrawable(resources, bmp)
    }

    /**
     * v0.76: 버스정류장 / 지하철역 마커 그림 — 흰 바탕 원 + 파란 단색 아이콘(버스 앞면 / 열차 앞면+고리).
     * v0.77 (WALK-TRANSIT-DEMO-ICON-01 ②): 정류장·역 **이름 라벨**을 아이콘 오른쪽에 함께 그린다.
     */
    private fun buildTransitPoiMarkerIcon(kind: String, name: String = ""): BitmapDrawable {
        val size = (22 * resources.displayMetrics.density).toInt().coerceAtLeast(36)
        val label = com.rokid.hud.shared.guide.TransitMapIconPolicy.labelOf(name)
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.56f
            typeface = android.graphics.Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = size * 0.12f
            typeface = android.graphics.Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textW = if (label.isBlank()) 0f else txt.measureText(label)
        val width = (size + 4 + textW + 6).toInt().coerceAtLeast(size)
        val bmp = Bitmap.createBitmap(width, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f
        val cy = size / 2f
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(cx, cy, size * 0.46f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.055f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = Color.parseColor("#1E88E5")
        if (kind == com.rokid.hud.shared.guide.TransitMapIconPolicy.KIND_SUBWAY) {
            c.drawCircle(cx, cy, size * 0.37f, p)
            c.drawRoundRect(cx - size * 0.19f, cy - size * 0.17f, cx + size * 0.19f, cy + size * 0.12f, size * 0.05f, size * 0.05f, p)
            c.drawLine(cx - size * 0.12f, cy - size * 0.06f, cx + size * 0.12f, cy - size * 0.06f, p)
            c.drawCircle(cx - size * 0.10f, cy + size * 0.15f, size * 0.035f, p)
            c.drawCircle(cx + size * 0.10f, cy + size * 0.15f, size * 0.035f, p)
        } else {
            c.drawRoundRect(cx - size * 0.26f, cy - size * 0.19f, cx + size * 0.26f, cy + size * 0.10f, size * 0.06f, size * 0.06f, p)
            c.drawLine(cx - size * 0.17f, cy - size * 0.06f, cx + size * 0.17f, cy - size * 0.06f, p)
            c.drawCircle(cx - size * 0.14f, cy + size * 0.17f, size * 0.045f, p)
            c.drawCircle(cx + size * 0.14f, cy + size * 0.17f, size * 0.045f, p)
        }
        if (label.isNotBlank()) {
            val ty = cy - (txt.descent() + txt.ascent()) / 2f
            val tx = size + 2f
            // 검은 외곽선 위에 흰 글씨 — 어떤 지도 타일 위에서도 읽힌다
            stroke.textSize = txt.textSize
            c.drawText(label, tx, ty, stroke)
            c.drawText(label, tx, ty, txt)
        }
        return BitmapDrawable(resources, bmp)
    }

    /** v0.77 (WALK-TRANSIT-DEMO-ICON-01 ③): 대중교통 탑승 중 폰 지도 내 위치 마커 — 버스·지하철·기차 그림. */
    private fun buildTransitUserMarkerIcon(kind: String): BitmapDrawable {
        val size = (34 * resources.displayMetrics.density).toInt().coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f
        val cy = size / 2f
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(cx, cy, size * 0.46f, p)
        p.color = Color.parseColor("#2979FF")
        c.drawCircle(cx, cy, size * 0.39f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.06f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = Color.WHITE
        when (kind) {
            "subway", "train" -> {
                c.drawRoundRect(cx - size * 0.20f, cy - size * 0.20f, cx + size * 0.20f, cy + size * 0.14f, size * 0.06f, size * 0.06f, p)
                c.drawLine(cx - size * 0.12f, cy - size * 0.08f, cx + size * 0.12f, cy - size * 0.08f, p)
                c.drawCircle(cx - size * 0.11f, cy + size * 0.21f, size * 0.04f, p)
                c.drawCircle(cx + size * 0.11f, cy + size * 0.21f, size * 0.04f, p)
            }
            else -> {
                c.drawRoundRect(cx - size * 0.26f, cy - size * 0.22f, cx + size * 0.26f, cy + size * 0.14f, size * 0.07f, size * 0.07f, p)
                c.drawLine(cx - size * 0.17f, cy - size * 0.08f, cx + size * 0.17f, cy - size * 0.08f, p)
                c.drawCircle(cx - size * 0.14f, cy + size * 0.21f, size * 0.05f, p)
                c.drawCircle(cx + size * 0.14f, cy + size * 0.21f, size * 0.05f, p)
            }
        }
        return BitmapDrawable(resources, bmp)
    }

    /** v3.8: 내 위치 마커 아이콘 — 흰 테두리 파란 원 + 위를 향한 흰 화살표(콘). */
    private fun buildUserMarkerIcon(): BitmapDrawable {
        val size = (34 * resources.displayMetrics.density).toInt().coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f
        val cy = size / 2f
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(cx, cy, size * 0.46f, p)
        p.color = Color.parseColor("#2979FF")
        c.drawCircle(cx, cy, size * 0.39f, p)
        val cone = android.graphics.Path().apply {
            moveTo(cx, cy - size * 0.30f)
            lineTo(cx + size * 0.20f, cy + size * 0.20f)
            lineTo(cx, cy + size * 0.08f)
            lineTo(cx - size * 0.20f, cy + size * 0.20f)
            close()
        }
        p.color = Color.WHITE
        c.drawPath(cone, p)
        return BitmapDrawable(resources, bmp)
    }

    /** v3.8: 그려 둔 경로선 오버레이(점선·실선·화살표)만 걷어낸다 — 내 위치 마커는 남긴다. */
    private fun clearRouteOverlays() {
        vectorRouteModel = MapRouteModel()
        if (!::navMapView.isInitialized) { routeOverlays = emptyList(); return }
        if (routeOverlays.isNotEmpty()) {
            navMapView.overlays.removeAll(routeOverlays)
            routeOverlays = emptyList()
        }
    }

    /**
     * v3.8: 경로선을 도보(파란 원형 도트 점선 •••)와 차량·대중교통(굵은 파란 실선 + 방향 화살표 ▲)으로
     * 나눠 그린다. 구간 분류는 공용 [RouteStylePolicy] — 안경 미니맵과 같은 기준이다.
     */
    private fun updateNavMap() {
        if (currentRouteWaypoints.isEmpty()) return
        clearRouteOverlays()
        val waypoints = currentRouteWaypoints
        val result = currentRouteResult
        // v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`): 렌더러 중립 모델(공용 SSOT) —
        //   osmdroid(기존 OSM)와 MapLibre(벡터지도 3D)가 **같은 모델**을 그린다.
        //   실주행(`onRouteCalculated`)·기본 모의주행(`onDemoStarted`)·`fromRoute` 모두 이 함수 하나를 거친다(3경로 패리티).
        val model = MapRenderModelBuilder.routeModelFor(
            waypoints, result, travelMode.key, try { service?.trafficRangesNow() } catch (_: Exception) { null }
        )
        vectorRouteModel = model
        val added = ArrayList<Overlay>()
        for (line in model.lines) {
            val pts = line.points.map { GeoPoint(it.lat, it.lng) }
            if (pts.size < 2) continue
            val overlay = Polyline().apply {
                setPoints(pts)
                outlinePaint.isAntiAlias = true
                when (line.kind) {
                    MapLineKind.WALK_DOT -> {
                        // 도보 — 파란 원형 도트 점선(•••)
                        outlinePaint.color = Color.parseColor("#2B7BFF")
                        outlinePaint.strokeWidth = 14f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(0.1f, 26f), 0f)
                    }
                    MapLineKind.ROUTE_CASING -> {
                        // 버스·지하철·차량 — 짙은 남색 케이싱
                        outlinePaint.color = Color.parseColor("#08254A")
                        outlinePaint.strokeWidth = PhoneNavMapPolicy.ROUTE_CASING_WIDTH
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                    }
                    MapLineKind.ROUTE_CORE -> {
                        // 밝은 파란 코어 경로선
                        outlinePaint.color = Color.parseColor("#1E88E5")
                        outlinePaint.strokeWidth = PhoneNavMapPolicy.ROUTE_CORE_WIDTH
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                    }
                    MapLineKind.TRAFFIC_SLOW, MapLineKind.TRAFFIC_DELAY, MapLineKind.TRAFFIC_JAM -> {
                        // 실시간 교통 혼잡 구간 — 차량 경로에 혼잡도별 색(서행 주황 · 지체 진주황 · 정체 빨강)을 덧그린다.
                        val level = when (line.kind) {
                            MapLineKind.TRAFFIC_JAM -> com.rokid.hud.shared.guide.TrafficInfoPolicy.LEVEL_JAM
                            MapLineKind.TRAFFIC_DELAY -> com.rokid.hud.shared.guide.TrafficInfoPolicy.LEVEL_DELAY
                            else -> com.rokid.hud.shared.guide.TrafficInfoPolicy.LEVEL_SLOW
                        }
                        outlinePaint.color = com.rokid.hud.shared.guide.TrafficInfoPolicy.phoneColor(level)
                        outlinePaint.strokeWidth = PhoneNavMapPolicy.ROUTE_CORE_WIDTH + 4f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                    }
                }
            }
            added.add(overlay)
        }
        // 실선 구간 위 방향 화살표(▲)
        for (arrow in model.arrows) {
            if (arrow.triangle.size < 3) continue
            val tri = Polygon().apply {
                setPoints(arrow.triangle.map { GeoPoint(it.lat, it.lng) })
                fillPaint.color = Color.WHITE
                outlinePaint.color = Color.WHITE
                outlinePaint.style = Paint.Style.FILL
            }
            added.add(tri)
        }
        navMapView.overlays.addAll(added)
        routeOverlays = added
        navMapView.invalidate()
        // v1.00 (#1): 벡터지도(3D)모드면 같은 모델을 MapLibre 에도 즉시 반영
        pushVectorModel()
    }


    /**
     * v3.9: 전면 지도 상단 배너 — 지금 가장 급한 한 줄을 띄운다.
     * 우선순위: 주차장/건물 내(턴바이턴 차단) > 구간단속 남은 거리 > 전방 톨게이트 예상 통행료 > 도로표지판 주의.
     */
    /**
     * v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): 폰 안내 화면의 **남은 시간 · 남은 거리 한 줄** — 예: `18분 · 3.2km`.
     * 안경 3분할 왼쪽 칸([com.rokid.hud.phone.HudStreamingService] 의 State)과 같은 [com.rokid.hud.shared.guide.RemainingTimeDistPolicy] 를 쓴다.
     */
    private fun updateNavRemainEtaText() {
        if (!::navRemainEtaText.isInitialized) return
        val svc = service ?: return
        val eta = try { svc.navigationManager?.remainingEtaMinutes() ?: -1 } catch (_: Exception) { -1 }
        val remain = try { svc.remainingDestDistanceM() } catch (_: Exception) { -1 }
        val line = com.rokid.hud.shared.guide.RemainingTimeDistPolicy.singleLine(eta, remain)
        if (line.isBlank()) {
            if (navRemainEtaText.visibility != View.GONE) navRemainEtaText.visibility = View.GONE
        } else {
            navRemainEtaText.text = line
            if (navRemainEtaText.visibility != View.VISIBLE) navRemainEtaText.visibility = View.VISIBLE
        }
    }

    private fun updateNavGuidanceBanner() {
        if (!::navGuidanceBanner.isInitialized) return
        val svc = service
        val text: String? = when {
            svc == null -> null
            svc.indoorParkingActiveNow() -> IndoorParkingGuard.LABEL
            else -> svc.sectionSpeedBannerText()?.let { "🚨 $it" }
                ?: svc.tollBannerText()?.let { "🎫 $it" }
                ?: svc.roadSignBannerText()?.let { "⚠ $it" }
                ?: svc.cautionBannerText()?.let { "⚠ $it" }
                // v5.3 (#4): 고속도로·IC/JC 진입·진출 상세 안내를 구조물 배너보다 먼저
                ?: svc.highwayGuideBannerText()?.let { "🛣 $it" }
                ?: svc.structureBannerText()?.let { "🛣 $it" }
                // v5.3 (#1): 대중교통 승차 안내(`🚏 시청앞 정류장 · 72번 버스 탑승`)
                ?: svc.transitBoardBannerText()
                ?: svc.signalBannerText()?.let { "🚦 $it" }
        }
        if (text.isNullOrBlank()) {
            if (navGuidanceBanner.visibility != View.GONE) navGuidanceBanner.visibility = View.GONE
        } else {
            navGuidanceBanner.text = text
            if (navGuidanceBanner.visibility != View.VISIBLE) navGuidanceBanner.visibility = View.VISIBLE
        }
        // v5.0: 아치형 터널 포털 그래픽(터널 진입 때만) · 2.5D 차선 분기 다이어그램(400m 안)
        if (::navTunnelPortal.isInitialized) {
            navTunnelPortal.bind(if (navOverlay.visibility == View.VISIBLE) svc?.tunnelPortalName() else null)
        }
        if (::navLaneBranchView.isInitialized) {
            navLaneBranchView.bind(if (navOverlay.visibility == View.VISIBLE) svc?.laneBranchModel() else null)
        }
    }

    /**
     * v3.8: 하단 콤팩트 진행 바(대중교통·도보) 상태를 갱신한다.
     * 도보·대중교통이 아니거나 스텝이 없으면 숨긴다.
     */
    private fun updateNavProgressBar() {
        if (!::navBottomBar.isInitialized || !::navOverlay.isInitialized) return
        if (navOverlay.visibility != View.VISIBLE) return
        val nav = service?.navigationManager
        val navigating = nav?.isNavigating == true
        val steps = if (navigating) nav!!.steps else fullRouteSteps
        val idx = if (navigating) nav!!.currentStepIndex else 0
        val modeKey = currentRouteResult?.mode ?: travelMode.key
        val mode = TravelMode.fromKey(modeKey)
        val destName = selectedDest?.displayName?.substringBefore(",")?.trim().orEmpty()
        val remaining = service?.distanceToNextStep() ?: -1.0
        val st = NavProgressBarPolicy.compute(
            mode = mode,
            steps = steps,
            currentIndex = idx,
            remainingToNextStepM = remaining,
            destinationName = destName,
            // v5.3 (#1): 승차 중 정류장 정보가 없으면 승차 배너(정류장까지 거리·노선 탑승)를 보여 준다
            transitInfo = lastTransitProgressInfo.ifBlank { service?.transitBoardBannerText().orEmpty() }
        )
        if (!st.visible) {
            navBottomBar.visibility = View.GONE
            return
        }
        navBottomBar.visibility = View.VISIBLE
        navProgressLabel.text = st.label
        navProgressDetail.text = st.detail
        navProgressBarView.state = st
    }

    // ── Wi-Fi sharing ──────────────────────────────────────────────────────

    private fun updateWifiUi(state: WifiShareManager.State) {
        when (state) {
            WifiShareManager.State.OFF -> {
                wifiShareStatus.text = "안경용 Wi-Fi 다이렉트 핫스팟 만들기"
                wifiInfoCard.visibility = View.GONE
                switchWifiShare.isChecked = false
                service?.sendWifiCreds("", "", false)
            }
            WifiShareManager.State.CREATING -> {
                wifiShareStatus.text = "핫스팟 만드는 중..."
                wifiInfoCard.visibility = View.GONE
            }
            WifiShareManager.State.ACTIVE -> {
                wifiShareStatus.text = "핫스팟 활성"
                wifiInfoCard.visibility = View.VISIBLE
                wifiSsidText.text = wifiShareManager.groupSsid
                wifiPassText.text = wifiShareManager.groupPassphrase
                val n = wifiShareManager.connectedClients
                wifiClientsText.text = if (n == 0) "안경으로 접속 정보를 보내는 중..." else "${n}개 기기 연결됨"
                switchWifiShare.isChecked = true
                service?.sendWifiCreds(wifiShareManager.groupSsid, wifiShareManager.groupPassphrase, true)
            }
            WifiShareManager.State.FAILED -> {
                wifiShareStatus.text = "실패: ${wifiShareManager.lastError}"
                wifiInfoCard.visibility = View.GONE
            }
        }
    }

    private fun checkWifiPermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), RC_WIFI_PERM)
        } else {
            wifiShareManager.startSharing()
        }
    }

    // ── Permissions & streaming ────────────────────────────────────────────

    private fun missingPermissions(perms: List<String>): List<String> = perms.filter {
        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
    }

    /**
     * v0.86 (PERMISSION-SPLIT-REQUIRED-OPTIONAL-01): **필수(위치·블루투스)만 먼저 요청**하고, 필수가 허용되면
     * 스트리밍을 시작한 뒤 **선택(마이크·알림)을 따로 요청**한다. 예전에는 5종을 한 번에 요청해 마이크 하나만
     * 거부해도 스트리밍·자동연결·길안내가 전면 차단됐다(사유 안내도 없음).
     */
    private fun checkPermissionsAndStart() {
        val needed = missingPermissions(PermissionSplitPolicy.requiredPermissions(Build.VERSION.SDK_INT))
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), RC_PERMISSIONS)
        } else {
            startStreaming()
            requestOptionalPermissionsIfNeeded()
        }
    }

    /** v0.86: 선택 권한(마이크·알림)은 필수 권한 뒤에 따로 요청한다 — 거부해도 길안내는 계속 동작한다. */
    private fun requestOptionalPermissionsIfNeeded() {
        val needed = missingPermissions(PermissionSplitPolicy.optionalPermissions(Build.VERSION.SDK_INT))
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), RC_OPTIONAL_PERMISSIONS)
        }
    }

    /** v0.86: 필수 권한 거부 사유 안내 — 무엇이 왜 필요하고 거부하면 무엇이 안 되는지 + 설정 이동. */
    private fun showRequiredPermissionDenied(perms: Array<out String>, results: IntArray) {
        val denied = perms.filterIndexed { i, _ -> results.getOrElse(i) { PackageManager.PERMISSION_DENIED } != PackageManager.PERMISSION_GRANTED }
        val rationale = denied.associateWith { perm ->
            try { ActivityCompat.shouldShowRequestPermissionRationale(this, perm) } catch (_: Exception) { false }
        }
        val needsSettings = PermissionSplitPolicy.needsSettingsShortcut(denied, rationale)
        try {
            val builder = android.app.AlertDialog.Builder(this)
                .setTitle("권한이 필요합니다")
                .setMessage(PermissionSplitPolicy.requiredDenialMessage(denied))
                .setPositiveButton(if (needsSettings) "설정 열기" else "다시 시도") { _, _ ->
                    if (needsSettings) {
                        try {
                            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:$packageName")))
                        } catch (_: Exception) {}
                    } else {
                        checkPermissionsAndStart()
                    }
                }
                .setNegativeButton("닫기", null)
            builder.show()
        } catch (_: Exception) {
            Toast.makeText(this, PermissionSplitPolicy.requiredDenialMessage(denied), Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(rc, perms, results)
        when (rc) {
            RC_PERMISSIONS -> {
                // v0.86: 필수 권한(위치·블루투스)만으로 시작한다 — 선택 권한은 아래에서 따로 묻는다
                val requiredOk = PermissionSplitPolicy.canStartStreaming(results.map { it == PackageManager.PERMISSION_GRANTED })
                if (requiredOk) {
                    startStreaming()
                    requestOptionalPermissionsIfNeeded()
                } else {
                    // v3.4: 권한을 거부했으면 대기 중이던 가상 테스트 시작을 취소한다(나중에 스트리밍할 때 저절로 시작하지 않게).
                    pendingDemoStart = false
                    // v0.86: 거부 사유 안내(무슨 권한이 왜 필요하고, 거부하면 무엇이 안 되는지 + 설정 이동)
                    showRequiredPermissionDenied(perms, results)
                }
            }
            RC_OPTIONAL_PERMISSIONS -> {
                // v0.86: 선택 권한 거부는 차단하지 않고 사유만 알린다 — 길안내·안경 연결은 정상 동작
                val denied = perms.filterIndexed { i, _ -> results.getOrElse(i) { PackageManager.PERMISSION_DENIED } != PackageManager.PERMISSION_GRANTED }
                val msg = PermissionSplitPolicy.optionalDenialMessage(denied)
                if (msg.isNotBlank()) Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            RC_VOICE_MIC -> {
                // v0.86: 음성 기능 진입 시 마이크를 재요청 — 거부하면 사유만 알린다
                if (results.all { it == PackageManager.PERMISSION_GRANTED }) {
                    startVoiceFieldReportFromUi()
                } else {
                    Toast.makeText(this, PermissionSplitPolicy.optionalDenialMessage(listOf(PermissionSplitPolicy.PERM_RECORD_AUDIO)), Toast.LENGTH_LONG).show()
                }
            }
            RC_WIFI_PERM -> {
                if (results.all { it == PackageManager.PERMISSION_GRANTED }) {
                    wifiShareManager.startSharing()
                } else {
                    switchWifiShare.isChecked = false
                    Toast.makeText(this, "Wi-Fi 권한이 필요합니다", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startStreaming() {
        val intent = Intent(this, HudStreamingService::class.java)
        // v4.4: 백그라운드 서비스 시작 제한(ForegroundServiceStartNotAllowedException) 등 예외 방어
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (e: Exception) {
            Log.w(TAG, "foreground service 시작 실패: ${e.message}")
            Toast.makeText(this, "서비스를 시작하지 못했습니다 — 잠시 후 다시 시도하세요: ${e.message}", Toast.LENGTH_LONG).show()
            streaming = false
            bindingRequested = false
            streamingRequestedAtMs = 0L
            updateStreamingUi()
            updateGlassesStatus()
            return
        }
        streaming = true
        streamingRequestedAtMs = System.currentTimeMillis()
        bindStreamingService()
        updateStreamingUi()
        updateGlassesStatus()
        refreshNavStartButtonEnabled()
        uiStateHandler.removeCallbacks(streamingConnectTimeoutRunnable)
        uiStateHandler.postDelayed(streamingConnectTimeoutRunnable, StreamingControlPolicy.CONNECT_TIMEOUT_MS + 200L)
        btAudioRouter.connectAudio()
        promptBatteryOptimizationIfNeeded()
    }

    private fun promptBatteryOptimizationIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        // v6.0 A5-04: '지금은 안 함' 뒤 7일 동안은 다시 묻지 않는다(매 시작 반복 방지)
        val bp = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
        val lastShown = bp.getLong("battery_prompt_last_ms", 0L)
        if (System.currentTimeMillis() - lastShown < 7L * 24 * 3600 * 1000) return
        bp.edit().putLong("battery_prompt_last_ms", System.currentTimeMillis()).apply()
        AlertDialog.Builder(this)
            .setTitle("화면이 꺼져도 계속 실행")
            .setMessage("화면이 꺼져도 안경의 지도와 안내가 계속 업데이트되도록 이 앱이 백그라운드에서 실행되게 허용해 주세요. 아래 \"허용\"을 누르고 배터리 최적화를 꺼 주세요.")
            .setPositiveButton("허용") { _, _ ->
                try {
                    val i = Intent().apply {
                        action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(i)
                } catch (_: Exception) {}
            }
            .setNegativeButton("지금은 안 함", null)
            .show()
    }

    // ── Misc ───────────────────────────────────────────────────────────────

    /**
     * v0.86 (PERMISSION-SPLIT-REQUIRED-OPTIONAL-01): 스트리밍·자동연결·길안내에 필요한 **필수 권한(위치·블루투스)만** 확인한다.
     * 마이크·알림(선택)을 거부해도 자동 연결과 길안내가 막히지 않는다.
     */
    private fun hasStreamingPermissions(): Boolean {
        return PermissionSplitPolicy.requiredPermissions(Build.VERSION.SDK_INT).all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * v5.6: 도착 후 자동 종료 5초 유예 카운트다운 배너 — 메시지·남은 초를 갱신하며 `취소` 버튼을 제공한다.
     * 취소하지 않으면 서비스가 안경에 종료 신호를 보내고 스트리밍·GPS·오디오·WakeLock 정리 후 폰 앱을 닫는다.
     */
    private fun showAutoExitCountdownDialog(message: String) {
        try { autoExitDialog?.dismiss() } catch (_: Exception) {}
        try {
            autoExitDialog = android.app.AlertDialog.Builder(this)
                .setTitle("목적지 도착")
                .setMessage(message)
                .setCancelable(true)
                .setNegativeButton("취소") { d, _ ->
                    d.dismiss()
                    try { service?.cancelAutoExit() } catch (_: Exception) {}
                }
                .setOnCancelListener {
                    try { service?.cancelAutoExit() } catch (_: Exception) {}
                }
                .show()
        } catch (_: Exception) {}
    }

    // ── v5.5 (#15629): 앱 시작 시 안경 내비 앱 자동 연결 ──────────────────────

    /**
     * v5.5 (#15629): **앱 실행 시 안경 자동 연결** — 세션(프로세스)당 1회만 시도한다.
     *
     * 설정 ON · 아직 스트리밍 중 아님 · 권한 허용 · 블루투스 ON 일 때만 `ROKID 연결`
     * (안경 스트리밍 시작 + 안경 HUD 깨우기)을 자동으로 시작한다. 그 밖에는 크래시 없이
     * 조용히 넘어가거나 1회 안내 토스트만 띄운다.
     */
    private fun maybeAutoConnectGlassesOnStart() {
        val settingOn = try { AutoConnectGlassesSetting.loadCached(this) } catch (_: Exception) { AutoConnectGlassesSetting.DEFAULT_ON }
        val decision = AutoConnectPolicy.decide(
            settingOn = settingOn,
            streaming = streaming,
            alreadyAttemptedThisSession = autoConnectAttemptedThisSession,
            permissionsGranted = hasStreamingPermissions(),
            bluetoothOn = isBluetoothOnForAutoConnect()
        )
        val hasPaired = hasKnownGlasses()
        val notice = AutoConnectPolicy.noticeFor(decision, hasPaired, autoConnectNoticeShownThisSession)
        when (decision) {
            AutoConnectPolicy.Decision.ATTEMPT -> {
                autoConnectAttemptedThisSession = true
                if (notice != null) Toast.makeText(this, notice, Toast.LENGTH_SHORT).show()
                if (!hasPaired) {
                    autoConnectNoticeShownThisSession = true
                    return
                }
                try {
                    // ROKID 연결 = 안경 스트리밍 시작 + 안경 HUD 깨우기 (ROKID 연결 버튼과 같은 경로)
                    checkPermissionsAndStart()
                } catch (e: Exception) {
                    Log.w(TAG, "안경 자동 연결 실패: ${e.message}")
                    Toast.makeText(this, AutoConnectPolicy.TOAST_ATTEMPT_FAILED, Toast.LENGTH_LONG).show()
                }
            }
            AutoConnectPolicy.Decision.SKIP_NO_PERMISSION, AutoConnectPolicy.Decision.SKIP_BLUETOOTH_OFF -> {
                autoConnectAttemptedThisSession = true
                if (notice != null) {
                    Toast.makeText(this, notice, Toast.LENGTH_SHORT).show()
                    autoConnectNoticeShownThisSession = true
                }
            }
            else -> { /* 설정 OFF · 이미 스트리밍 중 · 이미 시도 — 조용히 무시 */ }
        }
    }

    /** v6.4: 안경 페어링 여부 — 저장된 안경 주소(서비스가 연결 시 저장)가 있거나, 본드된 기기 중 Rokid 안경이 있으면 true. */
    private fun hasKnownGlasses(): Boolean {
        val saved = getSharedPreferences(PREFS_GLASSES, MODE_PRIVATE).getString("glasses_address", null)
        if (!saved.isNullOrBlank()) return true
        // v6.4: v5.5~v6.3 은 glasses_address 를 쓰는 곳이 없어 자동 연결이 항상 '페어링 없음'으로 건너뛰었다.
        return try {
            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter
            adapter?.bondedDevices?.any { d ->
                val name = try { d.name } catch (_: Exception) { null }
                name?.contains("Rokid", ignoreCase = true) == true ||
                    name?.contains("로키드", ignoreCase = true) == true
            } == true
        } catch (_: Exception) {
            false
        }
    }

    /** v5.5 (#15629): 블루투스 어댑터가 켜져 있는지 — 권한·하드웨어 예외는 false 로 안전하게 처리. */
    private fun isBluetoothOnForAutoConnect(): Boolean = try {
        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
        bm?.adapter?.isEnabled == true
    } catch (_: Exception) {
        false
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    // ── v2.21: 업데이트 확인 · 안경 자동 펌업 ─────────────────────────────

    /**
     * `업데이트 확인 · 자동 펌업` — GitHub Release apk-latest 를 확인해 폰 상태를 보여 주고,
     * 새 폰 앱이 있으면 APK 를 내려받아 SHA-256 검증 후 설치 화면을 연다(사용자가 설치 확인).
     * 안경이 연결돼 있으면 자동 펌업 판단도 이어서 한다.
     */
    private fun runUpdateCheck() {
        updateStatusText.text = "업데이트 확인 중…"
        updateManager.checkAsync(force = true) { result ->
            val remote = result.remote
            if (remote == null) {
                updateStatusText.text = "업데이트 정보를 확인하지 못했습니다 (네트워크·릴리스 확인)"
                return@checkAsync
            }
            val newer = com.rokid.hud.shared.update.UpdatePolicy.isNewer(
                remote.versionCode, BuildConfig.VERSION_CODE
            )
            val glassesBehind = remote.versionCode > 0 &&
                (service?.glassesAppVersionCode ?: -1) < remote.versionCode
            updateStatusText.text = buildString {
                append(
                    if (newer) "새 버전 있음 (${remote.displayVersion()}) → 지금 업데이트"
                    else "최신 버전 사용 중 (v${BuildConfig.VERSION_NAME})"
                )
                if (glassesBehind) append(" · 안경 앱도 새 버전 있음")
            }
            refreshGlassesVersionText()
            if (newer) {
                // v5.0: 펌업 다운로드 비밀번호 게이트 — 맞는 비밀번호를 입력해야만 내려받기를 시작한다.
                UpdatePasswordGate.prompt(this) { downloadAndInstallPhoneUpdate() }
            }
            // 안경이 연결돼 있으면 새 안경 앱도 밀어 준다(설정이 켜져 있을 때만).
            // v5.0: 이 경로(자동 펌업)는 이미 내려받은 APK 만 보낸다 — 새 내려받기는 비밀번호 게이트를 거친다.
            service?.let { svc ->
                if (svc.connectedClientCount > 0 && svc.autoGlassesUpdateEnabled) {
                    svc.maybeAutoPushGlasses("업데이트 확인")
                    pollUpdateStatus()
                }
            }
        }
    }

    private fun downloadAndInstallPhoneUpdate() {
        updateManager.downloadAsync(
            assetName = com.rokid.hud.shared.update.ReleaseInfo.PHONE_ASSET,
            onProgress = { sent, total ->
                runOnUiThread {
                    updateStatusText.text =
                        com.rokid.hud.shared.update.UpdatePolicy.downloadProgressText(sent, total)
                }
            },
            done = { result ->
                if (!result.ok || result.file == null) {
                    updateStatusText.text = "폰 앱 업데이트 실패: ${result.message}"
                } else {
                    updateStatusText.text = result.message
                    val error = updateManager.install(result.file)
                    if (error != null) {
                        updateStatusText.text = error
                        // v6.0 S6-13: 권한 문제일 때만 '출처를 알 수 없는 앱 설치' 설정을 연다
                        if (!updateManager.canInstallPackages()) {
                            updateManager.openInstallPermissionSettings()
                        }
                    }
                }
            }
        )
    }

    /** 안경이 알려 준 버전 표시 — `안경 v2.21` / `안경 버전 미확인` */
    private fun refreshGlassesVersionText() {
        val code = service?.glassesAppVersionCode ?: -1
        val name = service?.glassesAppVersionName.orEmpty()
        glassesVersionText.text = com.rokid.hud.shared.update.UpdatePolicy.glassesVersionText(
            if (code > 0) code else null, name
        )
    }

    /** 안경 전송 진행 문구를 화면에 반영한다(서비스가 상태 문구를 갱신). */
    private fun pollUpdateStatus() {
        val svc = service ?: return
        val text = svc.updateStatus
        if (text.isNotBlank()) updateStatusText.text = text
        updateStatusHandler.removeCallbacks(updateStatusRunnable)
        updatePollLeft = 180
        updateStatusHandler.postDelayed(updateStatusRunnable, 1000L)
    }

    private val updateStatusHandler = Handler(Looper.getMainLooper())
    /** 진행 문구를 따라가는 폴링 횟수 상한(약 3분) — 업데이트가 끝난 뒤 계속 돌지 않게 한다. */
    private var updatePollLeft = 0

    private val updateStatusRunnable = object : Runnable {
        override fun run() {
            val svc = service ?: return
            if (::updateStatusText.isInitialized && svc.updateStatus.isNotBlank()) {
                updateStatusText.text = svc.updateStatus
            }
            if (updatePollLeft-- > 0) updateStatusHandler.postDelayed(this, 1000L)
        }
    }

    private fun sendCurrentSettings() {
        val prefs = getPreferences(MODE_PRIVATE)
        val hudPrefs = getSharedPreferences(PREFS_HUD, MODE_PRIVATE)
        service?.sendSettings(
            ttsEnabled = prefs.getBoolean(PREF_TTS, true),
            useImperial = false, // v5.2 (#5): 마일·피트 설정 삭제 — 항상 km/m
            useMiniMap = prefs.getBoolean(PREF_MINI_MAP, true),
            miniMapStyle = prefs.getString(PREF_MINI_MAP_STYLE, MINI_MAP_STYLE_DEFAULT) ?: MINI_MAP_STYLE_DEFAULT,
            streamNotifications = true,
            showUpcomingSteps = hudPrefs.getBoolean(PREF_SHOW_FULL_ROUTE_STEPS, false),
            showTurnAlert = hudPrefs.getBoolean(PREF_TURN_ALERT, false),
            tileCacheSizeMb = hudPrefs.getInt(PREF_TILE_CACHE_SIZE_MB, 100),
            showSpeed = hudPrefs.getBoolean(PREF_SHOW_SPEED, true),
            showSpeedLimit = hudPrefs.getBoolean(PREF_SHOW_SPEED_LIMIT, true),
            travelMode = travelMode.key,
            overspeedAlert = hudPrefs.getBoolean(PREF_OVERSPEED_ALERT, true),
            overspeedChimeOnly = hudPrefs.getBoolean(PREF_OVERSPEED_CHIME_ONLY, true),
            mapStyle = hudPrefs.getString(PREF_MAP_STYLE, "road") ?: "road",
            overspeedToleranceKmh = hudPrefs.getInt(HudStreamingService.PREF_OVERSPEED_TOLERANCE, 3),
            hudOffsetX = hudPrefs.getInt(HudStreamingService.PREF_HUD_OFFSET_X, 0),
            // v5.7: 안경 상시 대기 ON/OFF
            glassesStandby = try { GlassesStandbySetting.load(this) } catch (_: Exception) { GlassesStandbySetting.DEFAULT_ON },
            // v6.3 N-P1-01: 폰 TTS 엔진이 실제로 준비됐을 때만 안경 TTS 를 억제한다
            phoneTtsActive = try { btAudioRouter.ttsReady } catch (_: Exception) { false }
        )
    }

    private fun setupCacheSpinner() {
        val sizes = listOf(50, 100, 200, 500)
        val labels = sizes.map { "$it MB" }
        spinnerCacheSize.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        val savedSize = getSharedPreferences(PREFS_HUD, MODE_PRIVATE).getInt(PREF_TILE_CACHE_SIZE_MB, 100)
        val idx = sizes.indexOf(savedSize).coerceAtLeast(0)
        spinnerCacheSize.setSelection(idx)
        spinnerCacheSize.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val mb = sizes[pos]
                getSharedPreferences(PREFS_HUD, MODE_PRIVATE).edit().putInt(PREF_TILE_CACHE_SIZE_MB, mb).apply()
                service?.updateTileCacheSize(mb)
                sendCurrentSettings()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        btnClearCache.setOnClickListener {
            service?.clearTileCache()
            Toast.makeText(this, "지도 캐시를 지웠습니다", Toast.LENGTH_SHORT).show()
            updateCacheSizeText()
        }
        updateCacheSizeText()
    }

    private fun updateCacheSizeText() {
        val bytes = service?.tileCacheSizeBytes() ?: 0L
        val mb = bytes / (1024.0 * 1024.0)
        cacheSizeText.text = String.format(java.util.Locale.US, "사용량: %.1f MB", mb)
    }

    /** v5.2 (#5): 마일·피트 설정 삭제 — 항상 km·m 고정. */
    private fun isImperial(): Boolean = false

    private fun formatDist(m: Double): String = if (isImperial()) {
        val feet = m * 3.28084
        val miles = m / 1609.344
        when {
            miles >= 0.1 -> String.format(java.util.Locale.US, "%.1f mi", miles)
            else -> String.format(java.util.Locale.US, "%.0f ft", feet)
        }
    } else {
        when {
            m >= 1000 -> String.format(java.util.Locale.US, "%.1f km", m / 1000)
            else -> String.format(java.util.Locale.US, "%.0f m", m)
        }
    }

    /** 도보용 1m 단위 정밀 거리 표시 (1km 미만은 반올림 없이 m 단위). */
    private fun formatPreciseDist(m: Double): String = if (isImperial()) {
        val miles = m / 1609.344
        if (miles >= 0.1) String.format(java.util.Locale.US, "%.1f mi", miles) else "${(m * 3.28084).roundToInt()} ft"
    } else {
        if (m >= 1000) String.format(java.util.Locale.US, "%.1f km", m / 1000) else "${m.roundToInt()} m"
    }

    private fun formatDistSpoken(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.1f킬로미터", m / 1000) else "${m.toInt()}미터"

    /** 원 단위 요금 표시 (예: 1500 → "1,500원") */
    private fun formatWon(won: Int): String = String.format(java.util.Locale.US, "%,d원", won)

    private fun formatTime(s: Double): String {
        val mins = (s / 60).toInt().coerceAtLeast(1)
        return if (mins >= 60) "${mins / 60}시간 ${mins % 60}분" else "${mins}분"
    }
}
