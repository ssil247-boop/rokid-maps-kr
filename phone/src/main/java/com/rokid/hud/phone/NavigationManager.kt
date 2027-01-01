package com.rokid.hud.phone

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.rokid.hud.shared.guide.HighwaySignboardPolicy
import com.rokid.hud.shared.guide.HighwayAheadItem
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.SubwayHudPolicy
import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.*

interface NavigationCallback {
    fun onRouteCalculated(result: RouteResult)
    fun onStepChanged(step: NavigationStep)
    fun onNavigationError(message: String)
    fun onArrived()
    /** v3.6: 도착 안내 문구 — `도착하였습니다.` / `집에 도착하였습니다.` / `회사에 도착하였습니다.` */
    fun onArrivalSpeech(text: String) {}
    fun onRerouting()
    /** Called when the current speed exceeds the road speed limit (with cooldown handled by the service). */
    fun onOverspeed(speedKmh: Int, limitKmh: Int) {}

    /**
     * 대중교통 승차 중 정류장 진행 상황.
     * @param info 화면·안경 표시용 한 줄 (예: "이번 역: 교대역 · 하차까지 2정거장")
     * @param announcement 새 정류장에 들어올 때 한 번만 전달되는 음성 안내 문장 (없으면 null)
     */
    fun onTransitProgress(info: String, announcement: String?) {}

    /**
     * v3.5: 대중교통 실시간 도착 정보가 조회·갱신됐다.
     * @param hudText 안경 3분할 HUD 한 줄 (예: "72번 · 3분 후 도착") — 없어지면 빈 문자열
     * @param speech 정류장/역 도착 직후 **한 번만** 전달되는 음성 문장 (예: "약 3분 후 72번 버스 도착 예정입니다.") — 없으면 null
     */
    fun onTransitArrival(hudText: String, speech: String?) {}

    /** 현재 스텝의 회전 지점 대표 상점/건물이 나중에(비동기) 확인됐을 때 — 같은 스텝을 다시 전달한다. */
    fun onStepLandmark(step: NavigationStep) {}

    /** v2.21: 안경 연결 수가 바뀌었을 때(0=미연결) — 폰 화면 업데이트 상태줄이 쓴다. */
    fun onGlassesLinkChanged(connectedCount: Int) {}

    /** v2.21: 안경이 알려 준 앱 버전 — 폰 화면 `안경 v2.21` 표시용 */
    fun onGlassesVersion(versionCode: Int, versionName: String) {}

    /**
     * 대중교통 경로 안의 도보 구간을 실제 보행자 경로(턴바이턴)로 펼친 뒤 경로선·스텝 목록이 바뀌었을 때.
     * 요약 음성은 다시 읽지 않고 지도 경로선·스텝 목록만 갱신한다.
     */
    fun onRouteRefined(result: RouteResult) {}

    /** 음성 "경로 취소" 등으로 내비게이션이 중단됐을 때 — 폰 화면의 안내 상태를 초기화한다. */
    fun onNavigationStopped() {}

    /** v4.5: 스트리밍 서비스가 시간 초과(onTimeout) 등으로 스스로 종료됐을 때 — 폰 화면 스트리밍 상태를 OFF 로 되돌린다. */
    fun onStreamingServiceStopped() {}

    /**
     * v0.75 (VOICE-DUCK-01): 안경 원터치 음성 제보 직전 호출 — MainActivity 의 TTS(btAudioRouter)를
     * 즉시 중단한다. 서비스 쪽 TTS·경고음은 HudStreamingService 가 직접 멈춘다.
     */
    fun onVoiceReportDuck() {}

    /** 전방 300m 안 과속 단속 카메라에 접근할 때 1회 — TTS 안내용(v4.6: 600m 사전 예고 뒤 2차 안내) */
    fun onSpeedCameraAlert(distanceM: Int, limitKmh: Int, isMobile: Boolean = false) {}

    /**
     * v4.6: 전방 약 600m 단속구간 사전 예고 — TMAP식 문장(`약 600미터 앞에 시속 50킬로미터 신호과속 단속 구간입니다.`).
     * 카메라당 1회, 길안내 음성 설정이 켜져 있으면 읽는다.
     */
    fun onSpeedCameraAdvance(text: String) {}

    /**
     * v0.81 (CAM-PASS-STOP-ALL-ALERT-01): 단속카메라를 통과해 카메라 경고를 모두 지웠을 때 —
     * 재생 중인 카메라 경고 TTS([com.rokid.hud.phone.BluetoothAudioRouter.stopCameraAlertSpeech])를 즉시 중단한다.
     */
    fun onCameraAlertCleared() {}

    /**
     * v2.22: 어린이보호구역 경고 — 구역에 처음 들어오기 전 1회, 또는 구역 안으로 들어설 때.
     * @param inZone 지금 구역 안인지
     */
    fun onSchoolZoneAlert(distanceM: Int, name: String, inZone: Boolean) {}

    /**
     * v2.22: 2시간 연속 주행 휴식 알림 — 앞쪽(10~30km) 휴게소·졸음쉼터 안내 문구
     */
    fun onRestReminder(text: String) {}

    /** v2.22: 경유지 목록이 바뀌었을 때(폰 UI·안경 음성 공통) */
    fun onWaypointsChanged(count: Int, addedLabel: String) {}

    /** v2.22: 도착 전 주차장 안내 — 알림·음성용 문구 */
    fun onArrivalParking(text: String) {}

    /** v2.22: 이동식 카메라 제보 결과 — 사용자에게 한 줄 알려 준다. */
    fun onMobileCameraReported(text: String, ok: Boolean) {}

    /** v3.6: 제한속도 제보 결과 — 사용자에게 한 줄 알려 준다. */
    fun onSpeedLimitReported(text: String, ok: Boolean) {}

    /** v3.6: 경로 방식 안내 — 자주 가는 경로 이력이 없을 때 등 */
    fun onRoutePreferenceNotice(text: String) {}

    /** v2.22: 안경 배터리 잔량(%) 보고 — 폰 화면 안경 상태 표시 */
    fun onGlassesBattery(batteryPct: Int) {}

    /**
     * v2.21: 도보 안내 음성 문장 — "직진 80미터 후 우회전입니다" 처럼 **이미 다듬어진 문장**을 넘긴다.
     * 폰 앱이 TTS 설정을 확인해 말할지 결정한다(꺼져 있으면 무시).
     */
    fun onWalkAnnouncement(text: String) {}

    /**
     * v2.23: 길안내 시작·종료 음성 안내 — [GuidanceVoice.START_TEXT]("길안내를 시작하겠습니다.") /
     * [GuidanceVoice.END_TEXT]("길안내를 마칩니다.").
     * 안내가 실제로 시작될 때(경로 확보)·끝날 때(도착·중지·취소) **한 번씩만** 온다.
     * 폰 앱이 TTS 설정을 확인해 읽을지 결정한다(꺼져 있으면 무시).
     */
    fun onGuidanceAnnouncement(text: String) {}

    /**
     * v2.24: 차량 단계별 음성 길안내 — `약 1.2킬로미터 앞, 만수사거리 방면 우회전입니다.` 처럼
     * **이미 다듬어진 문장**을 넘긴다([StepVoiceTracker]). 폰 앱이 TTS 설정을 확인해 읽는다.
     */
    fun onStepVoiceAnnouncement(text: String) {}

    /**
     * v2.25: 가상 체험([NavigationDemoPlayer])이 시작됐다 — 폰 화면을 안내 상태로 바꾸고 버튼을
     * `[테스트 중지]` 로 바꾼다.
     */
    fun onDemoStarted(modeKey: String) {}

    /**
     * v2.25: 가상 체험의 음성 문장 — 실제 길안내와 같은 방식으로 읽는다(TTS 설정을 따른다).
     */
    fun onDemoVoice(text: String) {}

    // ── v5.6: 도착 후 자동 종료 — 5초 유예 카운트다운 → 폰·안경 앱 종료 ──
    /** 카운트다운 시작 — `도착했습니다 — 5초 후 자동 종료 (취소 가능)` 배너·토스트용 */
    fun onAutoExitCountdown(message: String) {}
    /** 카운트다운 남은 초 갱신 (0 = 유예 끝, 곧 종료) */
    fun onAutoExitTick(remainingSec: Int) {}
    /** 카운트다운 취소됨(사용자 취소·설정 OFF) */
    fun onAutoExitCancelled() {}
    /** 자동 종료 실행 — 폰 화면을 깔끔히 닫는다(finishAndRemoveTask) */
    fun onAutoExitFinished() {}
    /**
     * v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 도착 종료 시퀀스에서 음성 안내를 다 읽을 시간을 계산하기 위한
     * 폰 TTS 설정 상태(기본 ON — 설정을 모르는 콜백은 TTS 켜짐으로 본다).
     */
    fun isTtsEnabledForExit(): Boolean = true
}

/**
 * v2.27: 화면·안경에 보낼 매칭 위치.
 * - `bearingDeg`: 지도 회전·화살표에 쓸 방위(경로 접선 우선). 모르면 음수.
 * - `roadClass`/`roadName`: 지금 주행 중인 도로 구분·도로명(고속도로 배지)
 * - `offRoute`: 경로선에서 50m 넘게 벗어남(재탐색 대상)
 */
data class NavDisplay(
    val lat: Double,
    val lng: Double,
    val bearingDeg: Double,
    val speedMps: Float,
    val accuracyM: Float,
    val roadClass: RoadClass,
    val roadName: String,
    val offRoute: Boolean
)

class NavigationManager(
    private val context: Context,
    private val callback: NavigationCallback
) {
    companion object {
        private const val TAG = "NavManager"
        /** v0.90 (#8): 하차 안내의 하차 후 문구와 도보 진입 안내를 같은 말로 보고 합치는 시간 창(ms) */
        private const val ALIGHT_SUFFIX_MERGE_WINDOW_MS = 30_000L
        private const val STEP_ADVANCE_RADIUS_M = 150.0
        /** 도보는 걷는 속도에 맞춰 훨씬 촘촘하게 다음 안내 지점으로 넘긴다 (12~15m). */
        private const val WALK_STEP_ADVANCE_RADIUS_M = 15.0
        /** 대중교통 승차 구간은 하차역을 지나치기 전에 넘어가도록 반경을 좁힌다. */
        private const val TRANSIT_STEP_ADVANCE_RADIUS_M = 60.0
        private const val OFF_ROUTE_RADIUS_M = 80.0
        /** v0.71 (REROUTE-01): 최소 쿨다운으로 축소(15초 → 3초) — 판정 즉시 재탐색 */
        private const val REROUTE_COOLDOWN_MS = com.rokid.hud.shared.guide.ReroutePolicy.MIN_COOLDOWN_MS
        private const val ARRIVAL_RADIUS_M = 30.0
        /** 정류장/역 "도착"으로 볼 반경 */
        private const val TRANSIT_STOP_RADIUS_M = 150.0
        /** v2.22: 경유지 최대 개수 — 폰 `[+ 경유지 추가]` 와 안경 음성 "경유지 ○○" 공통. */
        const val MaxWaypoints = 3
        /** 이 거리 안에 있을 때만 지나온 정류장 건너뛰기를 허용한다. */
        private const val TRANSIT_SKIP_MAX_DISTANCE_M = 500.0

        // ── 대중교통 도보 구간 자동 도보 내비 ─────────────────────────────
        /** 이 거리(m) 이상 남은 대중교통 도보 구간이면 자동으로 턴바이턴 도보 경로를 받아 펼친다. */
        private const val WALK_AUTO_MIN_DISTANCE_M = 30.0
        /** 위치 정확도가 이 값(m) 이하이면 지상(GPS)으로 본다. 더 크면 실내로 보고 기다린다. */
        private const val WALK_OUTDOOR_ACCURACY_M = 60f
        /** 이 속도(m/s) 이하이면 도보 이동 중으로 본다 (승차 중 이동이면 아직 펼치지 않는다). */
        private const val WALK_ON_FOOT_MAX_SPEED_MPS = 3.0f
        /** 도보 구간에서 다음 승차 정류장/역에 이 거리 안으로 오면 다음 대중교통 승차 구간으로 전환한다. */
        private const val WALK_TO_TRANSIT_RADIUS_M = 35.0
        /** 도보 경로 조회 재시도 간격 */
        private const val WALK_FETCH_COOLDOWN_MS = 30_000L
        /** 출발 직후 첫 승차 정류장/역까지 이보다 멉니다면 바로 도보 안내를 시작한다. */
        private const val WALK_INITIAL_MIN_DISTANCE_M = 20.0
        /** 경로에 최초 도보 구간이 없어도 첫 승차 정류장/역이 이만큼 떨어져 있으면 도보 구간을 만들어 끼운다. */
        private const val WALK_PREPEND_MIN_DISTANCE_M = 30.0
        /** 경로선(웨이포인트) 최대 개수 */
        private const val MAX_ROUTE_WAYPOINTS = 500

        // ── 대중교통 시간 기반 진행 추정 (GPS 음영 구간) ─────────────────────
        /** 하차 예정 시각 이만큼(초) 전부터는 하차역 도착 임박으로 본다. */
        private const val TRANSIT_ARRIVE_LEAD_SEC = 20.0
        /** 정류장 도착으로 보는 체류 창의 최대 길이(초) — 구간 소요의 40%와 이 값 중 작은 쪽. */
        private const val TRANSIT_STOP_DWELL_MAX_SEC = 20.0
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile var isNavigating = false; private set
    /**
     * v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 확정 잠금 — 한 번 참이 되면 재탐색·경로 계산·경로 결과 반영을 모두 막는다.
     * 새 길안내(`startNavigation`/`startNavigationWithResult`) 또는 `stopNavigation` 때 풀린다.
     */
    @Volatile var arrivalLocked: Boolean = false; private set

    /** v0.80: 도착 확정 즉시 잠근다 — 서비스가 도착 화면·즉시 종료를 처리하는 동안 재탐색을 막는다. */
    fun lockArrivalForExit() {
        arrivalLocked = true
        isNavigating = false
        offRouteConsecutive = 0
        roadMismatchConsecutive = 0
        routeGen++
    }

    /**
     * v2.23: "길안내를 시작하겠습니다." · "길안내를 마칩니다."를 정확히 한 번씩만 내보내는 상태 기계.
     * 경로 재계산(리라우팅)에서는 시작을 다시 읽지 않고, 도착 뒤의 정지에서는 종료를 다시 읽지 않는다.
     */
    private val guidanceVoice = GuidanceVoice()
    /** v5.9 (6): 목적지 약 100m 전 사전 도착 안내를 이번 세션에서 이미 읽었는지 */
    private var preArrivalAnnounced = false
    /** v0.72 (V072-ARRIVE-01): 이번 여정에서 도착 안내를 이미 처리했는지 — 같은 여정에서 도착 콜백이 중복 발화하지 않게 */
    private var arrivalHandledForTrip = false

    private var destLat = 0.0
    private var destLng = 0.0
    /** v2.22: 목적지 좌표(도착 전 주차장 안내 등에 쓴다) */
    val destinationLatitude: Double get() = destLat
    val destinationLongitude: Double get() = destLng
    /** v2.22: 현재 경로선 — 휴게소를 찾을 "앞쪽 지점"을 고를 때 쓴다. */
    val routePoints: List<Waypoint> get() = routeWaypoints
    /**
     * v2.22: 경유지(최대 3곳) — 차량 경로를 계산할 때 라우팅 엔진에 그대로 넘긴다.
     * 경유지를 더하거나 빼면 현재 위치에서 다시 계산해 안내를 이어 간다.
     */
    private var viaWaypoints: List<Waypoint> = emptyList()
    val waypoints: List<Waypoint> get() = viaWaypoints
    var travelMode: TravelMode = TravelMode.DRIVING
        private set
    /** v5.1: 경로 계산 백그라운드 스레드가 통째로 바꾸므로 가시성 보장(@Volatile) */
    @Volatile var steps: List<NavigationStep> = emptyList()
        private set
    /** v6.0 C5-03: 경로 스레드가 통째로 교체하므로 가시성 보장 */
    @Volatile private var routeWaypoints: List<Waypoint> = emptyList()
    @Volatile private var lastRouteResult: RouteResult? = null
    @Volatile var currentStepIndex = 0
        private set
    @Volatile private var lastRerouteTime = 0L
    /** v0.71 (REROUTE-01): 연속 경로 이탈 틱 수 — GPS 튀김 가드(ReroutePolicy) */
    @Volatile private var offRouteConsecutive = 0
    // ── v0.75 (REROUTE-HWY-01): 모든 도로 경로이탈·도로 불일치 즉시 재탐색 ──────────────
    /** 도로 불일치 관측 연속 틱 수 */
    @Volatile private var roadMismatchConsecutive = 0
    /** 최근 10초 속도 표본(ms, km/h) — 속도 추세(고속도로 진입·이탈 판정) */
    private val roadSpeedSamples = ArrayDeque<Pair<Long, Float>>()
    /** 마지막으로 고속도로 진입 램프·진입 안내·고속 보정을 본 시각(ms) */
    @Volatile private var rampRecentAtMs = 0L
    /** 마지막 도로 관측(진단·테스트용) */
    @Volatile var lastRoadObservation: com.rokid.hud.shared.guide.RoadObservation? = null
        private set
    /** v6.0 P0-1: 도착 2중 게이트(핀+경로끝+감속/정차 확인) */
    private val arrivalGate = ArrivalGatePolicy.Tracker()
    /** v6.3: 목적지 이름(역 출입구 30m 도착 판정 등) — HudStreamingService 가 설정 */
    @Volatile var destinationName: String = ""
    /** v6.3 지시 3④: 중간 역 오하차 방지 — 하차역 근처 머문 시간 추적 */
    private val alightGuard = AlightGuardPolicy.Tracker()
    /** v6.3 지시 9: 내릴 역 직전 알림 문구 — 예: `내리세요 · 시청역` (안경 테두리 깜박임·“내리세요” 표시용) */
    @Volatile var alightAlertText: String = ""
        private set

    // ── 최근 위치(자동 도보 내비 판정용) ──────────────────────────────────
    @Volatile private var lastLat = 0.0
    @Volatile private var lastLng = 0.0
    @Volatile private var lastAccuracy = 0f
    @Volatile private var lastSpeed = -1f

    // ── 대중교통 정류장 추적 상태 ─────────────────────────────────────────
    /** 현재 승차 구간에서의 정류장 커서(뒤로 되돌아가지 않는다). */
    private var transitCursor = -1
    /**
     * v3.1: 정류장 전·후 안내 중복 방지 상태 — 정류장 번호 기반으로 접근(전)·통과(후)를 각각 한 번만 읽는다.
     * GPS 기반 추적과 시간 기반 추정이 이 상태를 공유한다.
     */
    private val transitVoice = TransitStopVoiceTracker()
    /** v0.90 (#8): 하차 안내에서 이미 읽은 "하차 후 환승·도보" 문구와 시각 — 도보 스텝 진입 때 같은 문장을 또 읽지 않는다. */
    @Volatile private var lastAlightSpokenSuffix: String = ""
    @Volatile private var lastAlightSpokenAtMs: Long = 0L
    /** v3.1: 다음 정류장에 가장 가까웠던 거리 — 통과 판정(가까웠다가 멀어짐)에 쓴다. */
    private var minDistToNextStop = Double.MAX_VALUE
    /** 이미 안내한 정류장 순번 — 경유 정류장 목록이 없는 승차 구간(근사 추적)의 하차 안내 1회용. */
    private var transitAnnounced = HashSet<Int>()
    private var lastTransitInfo = ""
    /** 승차 구간에 들어온 벽시계 시각 — GPS 음영 구간 시간 기반 진행 추정의 시작점. */
    private var rideStartWallMs = 0L
    /** 지금 대중교통 승차 구간을 시간 기반(경과 시간/구간 소요)으로 추정해 안내 중인지. */
    private var timeBasedTransit = false

    // ── 대중교통 도보 구간(자동 도보 내비) 상태 ───────────────────────────
    /** 대중교통 경로 안의 도보 구간에서 도보 내비 스타일(1m·8방향·랜드마크·도보 TTS)로 안내 중인지 */
    private var walkingSubNav = false
    private var walkFetchInFlight = false
    private var lastWalkFetchAttempt = 0L
    /** 경로가 새로 계산/종료될 때마다 증가 — 늦게 도착한 도보 경로 조회 결과를 버리는 데 쓴다. */
    private var routeGen = 0

    /** 스텝 순번 → 회전 지점 정보(대표 상점/건물·차선) */
    private val turnPoints = HashMap<Int, TurnPointInfo>()
    private val turnPointRequested = HashSet<Int>()

    /** 화면·안경에 표시할 현재 정류장/역 한 줄 (없으면 빈 문자열). */
    var transitStopInfo: String = ""
        private set

    /**
     * v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 안경 우측 칸 슬라이딩 정류장 타임라인 직렬화 —
     * `TransitTimelinePolicy.encode` 형식(`현재|하차|이름;이름;…`). 승차 중이 아니면 빈 문자열.
     */
    @Volatile
    var transitStopsInfo: String = ""
        private set

    /** v0.87 (REROUTE-OFFROUTE-HEADING-UP-01): 재경로 계산 중인가 — 이 동안 지도는 실제 이동방위 Heading-Up 을 유지한다. */
    @Volatile
    var isRerouting: Boolean = false
        private set

    private fun updateTransitStopsInfo(stops: List<TransitStop>, cursor: Int, alightIndex: Int) {
        transitStopsInfo = try {
            com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(stops.map { it.name }, cursor, alightIndex)
        } catch (_: Exception) { "" }
    }

    /** v3.5: 대중교통 실시간 도착 HUD 한 줄 (예: "72번 · 3분 후 도착", "1호선 인천행 · 2분 후") — 없으면 빈 문자열 */
    @Volatile
    var transitArrivalText: String = ""
        private set

    /**
     * v5.3 (#1): 대중교통 승차 안내 배너 한 줄 — `🚏 시청앞 정류장 · 72번 버스 탑승` /
     * 도보 중 `🚶 시청앞 정류장까지 240m · 72번 버스 탑승`. 승차 전·대기 중에만 채우고 그 밖에는 빈 문자열.
     */
    @Volatile
    var transitBoardText: String = ""
        private set

    /**
     * v3.5: 하단 3분할 HUD 왼쪽 아이콘 모드 — `driving` | `walking` | `bus` | `subway`.
     * 도보 안내(대중교통 도보 구간 포함)는 `walking`, 대중교통 승차 스텝은 수단에 따라 `bus`/`subway`.
     */
    val activeIconMode: String
        get() = if (!isNavigating) {
            "driving"
        } else {
            TransitArrivalRules.iconModeFor(
                travelMode.key, isWalkingGuidance,
                currentStep?.transitType.orEmpty()
            )
        }

    // ── v3.5: 대중교통 실시간 도착 조회 상태 ──────────────────────────────
    private val transitArrivalVoice = TransitArrivalVoiceTracker()
    private var transitArrivalFetchKey = ""
    private var transitArrivalLastFetchMs = 0L
    private var transitArrivalFetchGen = 0
    private var transitArrivalFetchPhase = TransitArrivalRules.Phase.NONE
    /** v0.91 (#5): 지금 HUD에 띄운 실시간 도착이 어느 승차 기회·상태인지 — 중복 안내 방지. */
    private var transitArrivalDisplayedFor = ""

    // ── v3.7: 대중교통 자동 승차 인식 상태 ────────────────────────────────
    /** 도보 초과 속도·방향·실시간 임박으로 승차를 확인하는 정책 — 승차 기회(키)마다 한 번만 확인한다. */
    private val transitAutoBoarding = TransitAutoBoardingPolicy()
    /** 마지막으로 받은 실시간 도착 구조화 정보 — 자동 승차 임박 판정에 쓴다. */
    @Volatile private var lastTransitArrivalInfo: TransitArrivalInfo? = null
    @Volatile private var lastTransitArrivalInfoMs: Long = 0L
    /**
     * 자동 승차(또는 시작 단계의 이미 승차 중)로 확인된 승차 기회 키 —
     * 승차 뒤에는 대기용 실시간 도착 글을 다시 띄우지 않고 확인 음성도 반복하지 않는다.
     */
    @Volatile private var boardedRideKey: String = ""

    /**
     * 지금 안내에 적용할 이동 수단 — 도보 내비 스타일(대중교통 도보 구간 포함).
     * v0.89 (#11 BICYCLE-GUIDANCE-PARITY-01): 실주행 자전거도 도보식 이벤트 음성·안경 단순 방향 정책으로 통일한다.
     */
    val isWalkingGuidance: Boolean
        get() = travelMode == TravelMode.WALKING || travelMode == TravelMode.BICYCLE || walkingSubNav

    /**
     * 대중교통 여정 한 줄 요약 — "도보 240m → 72번 버스(5정거장) → 도보 120m → …".
     * 차량·도보 경로에서는 빈 문자열.
     */
    val transitChain: String
        get() = if (travelMode == TravelMode.TRANSIT) SummaryBuilder.buildTransitChainSummary(steps) else ""

    /** 안경 HUD에 알려 줄 현재 안내 모드 키 (도보 구간이면 "walking", 자전거는 "bicycle"). */
    val activeModeKey: String
        get() = when {
            travelMode == TravelMode.BICYCLE && !walkingSubNav -> TravelMode.BICYCLE.key
            isWalkingGuidance -> TravelMode.WALKING.key
            else -> travelMode.key
        }

    val currentInstruction: String
        get() = steps.getOrNull(currentStepIndex)?.instruction ?: ""

    val currentManeuver: String
        get() = steps.getOrNull(currentStepIndex)?.maneuver ?: ""

    val currentStepDistance: Double
        get() = steps.getOrNull(currentStepIndex)?.distance ?: 0.0

    val currentStep: NavigationStep?
        get() = steps.getOrNull(currentStepIndex)

    /**
     * v2.27: 지금 주행 중인 구간의 도로 구분(고속도로 / 일반도로).
     * 차량 안내 중일 때만 판단하고, 그 밖에는 일반도로로 둔다.
     */
    val currentRoadClass: RoadClass
        get() = if (isNavigating && travelMode == TravelMode.DRIVING && steps.isNotEmpty()) {
            HighwayClassifier.roadClassAt(steps, currentStepIndex)
        } else RoadClass.GENERAL

    /** v2.27: 지금 주행 중인 도로명(모르면 빈 문자열) — `경부고속도로`, `인주대로` */
    val currentRoadName: String
        get() = if (isNavigating && travelMode == TravelMode.DRIVING && steps.isNotEmpty()) {
            HighwayClassifier.roadNameAt(steps, currentStepIndex)
        } else ""

    /**
     * v2.28: 지하차도·고속도로 진입 안내 한 벌 — 안경 HUD 배지·경고 밴드·음성이 같은 값을 쓴다.
     *
     * @param underpass 지하차도 진입 / 옆길 상태
     * @param underpassName 지하차도 이름(예: `문학지하차도`) — 모르면 빈 문자열
     * @param highway 고속도로 진입 / 진입 주의 상태
     */
    data class EntryGuidance(
        val underpass: UnderpassState = UnderpassState.NONE,
        val underpassName: String = "",
        val highway: HighwayEntryState = HighwayEntryState.NONE
    )

    /**
     * v2.28: 지금 안내해야 할 지하차도·고속도로 진입 상태.
     * 다음 회전(교차로)까지의 남은 거리와 주변 OSM 구조물([RoadFeatureClient])을 함께 본다.
     */
    fun entryGuidance(lat: Double, lng: Double): EntryGuidance {
        if (!isNavigating || travelMode != TravelMode.DRIVING || isWalkingGuidance || steps.isEmpty()) {
            return EntryGuidance()
        }
        val turn = currentGuidanceTurn(lat, lng) ?: return EntryGuidance()
        if (turn.passed) return EntryGuidance()
        return entryGuidanceFor(turn.step, turn.index, turn.distanceM, lat, lng)
    }

    /**
     * 스텝·남은 거리·주변 구조물로 지하차도/고속도로 진입 상태를 판단한다(순수 계산).
     *
     * - 지하차도: 공식 `turnType`(119·123)·문구 → 없으면 OSM 지하 구간 근접(150m 안, 회전 200m 안)
     * - 고속도로: 공식 `turnType`(101~103·111~113)·문구·도로 구분 전이 → 없으면 OSM 램프 근접
     */
    fun entryGuidanceFor(
        step: NavigationStep?,
        index: Int,
        distM: Double,
        lat: Double,
        lng: Double
    ): EntryGuidance {
        if (step == null) return EntryGuidance()
        val feature = RoadFeatureClient.cached(lat, lng)
        // v0.82 (#6 ROUTE-DIRECTION-GUARD-ALL-01): 진행 방위를 모르면(경로 근접점 없음·fix 방위 없음) 0°로 흘리지 않고 NaN —
        //   가드가 오차단하지 않고 기존 동작으로 폴백한다(실측 A14·A15: 0° 북 폴백이 정상 진입로를 차단).
        val fixBearing = lastFix?.bearingDeg?.takeIf { it.isFinite() && it >= 0f }?.toDouble() ?: Double.NaN
        val bearing = RoadFeatureClient.travelBearing(routeWaypoints, lat, lng, fixBearing)
        val roadClass = currentRoadClass
        val next = steps.getOrNull(index + 1)
        var underpass = UnderpassClassifier.classifyStep(step)
        // 옆길(123)은 지하차도가 어느 쪽에 있는지로 우측/좌측을 정한다(모르면 우측).
        if (underpass == UnderpassState.SIDE) {
            underpass = RoadFeatureClient.underpassSide(feature, bearing)
        }
        // 문구에 지하차도가 없더라도 경로는 지상인데 바로 옆(150m)에 지하차도가 있으면 옆길로 본다.
        // v0.81 (UNDERPASS-DIRECTION-GUARD-01): 단, 진행 방향에서 실제 진입로일 때만 — 구간 한가운데 옆·반대편 진입로·먼 포털은 안내하지 않는다
        //   (장제로 feedback_1798261712798: "지하차도는 반대편에서 진입로임 현 위치에는 들어가는 위치 없음").
        // v0.82 (#6): 후보(쌍굴 oneway 등) 중 진행 방향이 맞는 가장 가까운 후보를 고른다 — 최단 1개만 보면 정방향 지하차도를 놓친다.
        if (!underpass.isActive && feature != null && feature.hasUnderpass &&
            feature.underpassDistM <= 150.0 && distM >= 0.0 && distM <= 200.0 &&
            step.facilityKind != "underpass"
        ) {
            val candidates = feature.underpassCandidates
            if (candidates.isNotEmpty()) {
                val pick = com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.chooseGuideable(candidates, lat, lng, bearing)
                if (pick != null && pick.distM <= 150.0) {
                    // v0.95 (#8 V95-UNDERPASS-OSM-SIDE-ENTER-MISCLASS-01): 축 정렬 + 차로 위(측방 ≤5m)일 때만 ENTER,
                    //   그 밖에는 옆길(좌/우). 차→최근접점 방위 ±20° 로 무조건 ENTER 로 만들던 오분류 수정.
                    underpass = UnderpassApproachPolicy.classify(lat, lng, bearing, pick)
                }
            } else if (com.rokid.hud.shared.guide.UnderpassDirectionGuardPolicy.shouldGuide(
                    lat, lng, bearing,
                    feature.underpassPortal1Lat, feature.underpassPortal1Lng,
                    feature.underpassPortal2Lat, feature.underpassPortal2Lng,
                    feature.underpassOneway
                )
            ) {
                underpass = RoadFeatureClient.underpassSide(feature, bearing)
            }
        }
        // 너무 멀면 배지를 띄우지 않는다(입구가 가까워질 때부터).
        if (underpass.isActive && distM > 450.0) underpass = UnderpassState.NONE

        var highway = HighwayEntryPolicy.classifyStep(step, roadClass, next)
        // v0.82 (#9 HIGHWAY-CAUTION-GUARD-01): 램프 거리를 진행 방향 기준 부호 있는 앞쪽 거리로 바꾸고,
        //   oneway 램프가 진행 방향과 반대면 주의를 띄우지 않는다. 고속도로를 막 내려온 직후(이전 스텝이 고속)도 주의 금지.
        val rampAheadM: Double = if (feature != null && feature.hasRamp && bearing.isFinite()) {
            val d = haversineM(lat, lng, feature.rampLat, feature.rampLng)
            val b = bearingDeg(lat, lng, feature.rampLat, feature.rampLng)
            var delta = (b - bearing) % 360.0
            if (delta > 180.0) delta -= 360.0
            if (delta < -180.0) delta += 360.0
            d * kotlin.math.cos(Math.toRadians(delta))
        } else Double.NaN
        val rampOnewayOpposite = com.rokid.hud.shared.guide.RouteDirectionGuardPolicy.isOppositeOneway(
            bearing, feature?.rampDirDeg ?: -1.0, feature?.rampOneway == true
        )
        val justLeftHighway = index > 0 && !roadClass.isHighway &&
            RoadClass.fromKey(steps.getOrNull(index - 1)?.roadClass) == RoadClass.HIGHWAY
        highway = HighwayEntryPolicy.resolve(
            highway, feature?.rampDistM ?: -1.0, roadClass, distM,
            rampAheadM = rampAheadM, rampOnewayOpposite = rampOnewayOpposite, suppressed = justLeftHighway
        )
        if (highway == HighwayEntryState.ENTER && distM > 700.0) highway = HighwayEntryState.NONE
        if (highway == HighwayEntryState.CAUTION && distM > 450.0) highway = HighwayEntryState.NONE
        return EntryGuidance(
            underpass = underpass,
            underpassName = UnderpassClassifier.underpassName(step),
            highway = highway
        )
    }

    /**
     * v5.3 (#4·#5): 지금 안내할 고속도로·IC/JC 진입·진출 상세 안내. 없으면 null.
     * 다음 회전(또는 고속도로 안내 스텝)이 [V53HighwayGuidancePolicy.BANNER_RANGE_M] 안 일 때만 돌려준다.
     * 직전 스텝(방면 상속)·다음 스텝(고속도로명 추정)을 함께 본다.
     */
    fun highwayGuideAt(lat: Double, lng: Double): HighwayGuide? {
        if (!isNavigating || travelMode != TravelMode.DRIVING || isWalkingGuidance || steps.isEmpty()) return null
        val turn = currentGuidanceTurn(lat, lng) ?: return null
        // v0.95 (#1·#3): 지난 출구/IC 스텝으로 배·표지판 안내를 만들지 않는다
        if (turn.passed) return null
        val step = turn.step
        val prev = steps.getOrNull(turn.index - 1)
        val next = steps.getOrNull(turn.index + 1)
        // 고속도로 진입 주의(경로는 일반도로·옆에 램프) 스텝은 기존 주의 안내가 맡는다.
        if (HighwayEntryPolicy.classifyStep(step, currentRoadClass, next) == HighwayEntryState.CAUTION) return null
        val guide = V53HighwayGuidancePolicy.guideFor(step, next, prev) ?: return null
        // v6.8 (B-02 / H-02): 출구 음성은 2km부터 시작하는데 HUD 배너/그림은 1.1km 안에서만 떠
        //   2km·1km 안내 중 화면이 비던 문제 — 출구(EXIT)는 2km(고속 탄력 최대 범위)까지 노출한다.
        val range = if (guide.kind == HighwayGuideKind.EXIT) V53HighwayGuidancePolicy.EXIT_BANNER_RANGE_M
                    else V53HighwayGuidancePolicy.BANNER_RANGE_M
        if (turn.distanceM > range) return null
        return guide
    }

    /**
     * v6.8: 공식 고속도로 제한속도 구간 매칭용 — 지금부터 다음 12개 스텝의 안내문을 모은다.
     * (지명을 지어내지 않고 실제 경로 스텝 텍스트만 쓴다.)
     */
    fun upcomingStepTexts(limit: Int = 12): List<String> {
        val list = steps
        if (list.isEmpty()) return emptyList()
        val start = StepIndexGuard.indexOrNull(currentStepIndex, list.size) ?: 0
        val out = ArrayList<String>()
        for (i in start until minOf(list.size, start + limit)) {
            val st = list[i]
            for (f in listOf(st.guideName, st.guideText, st.instruction, st.landmark, st.facilityName)) {
                if (f.isNotBlank()) out.add(f)
            }
        }
        return out
    }

    /**
     * v0.84 (CSV-NEXT-STEP-TEXT-01): 지금부터 다음 [stepsLimit]개 **스텝 단위**로 안내문을 모은다.
     * 기존 `upcomingStepTexts().take(4)` 는 필드 수 기준이라 현재 스텝의 필드만으로 4개가 채워져
     * 다음 스텝 지명이 문맥에 들어가지 않았다 — 스텝 단위로 잘라 고속 공식 CSV 구간 매칭에 쓴다.
     */
    fun upcomingStepTextsByStep(stepsLimit: Int = 4): List<String> {
        val list = steps
        if (list.isEmpty()) return emptyList()
        val start = StepIndexGuard.indexOrNull(currentStepIndex, list.size) ?: 0
        val out = ArrayList<String>()
        for (i in start until minOf(list.size, start + stepsLimit)) {
            val st = list[i]
            for (f in listOf(st.guideName, st.guideText, st.instruction, st.landmark, st.facilityName)) {
                if (f.isNotBlank()) out.add(f)
            }
        }
        return out
    }

    /**
     * v6.7 (7): **전방 주요 IC/JC/TG 최대 3개 + 남은 거리** — 고속도로 이정표.
     * 지금 안내 스텝부터 앞으로의 실제 경로 스텝(guideName·guideText·instruction·landmark·facilityName)에서만 뽑는다.
     * 해당 언급이 없으면 빈 목록을 돌려주고, 지명을 지어내지 않는다.
     */
    fun highwayAheads(lat: Double, lng: Double): List<HighwayAheadItem> {
        if (!isNavigating || travelMode != TravelMode.DRIVING || isWalkingGuidance || steps.isEmpty()) return emptyList()
        val turn = currentGuidanceTurn(lat, lng)
        val start = turn?.index ?: StepIndexGuard.indexOrNull(currentStepIndex, steps.size) ?: return emptyList()
        val pos = matchedLatLng() ?: Pair(lat, lng)
        val out = ArrayList<HighwayAheadItem>()
        for (i in start until steps.size) {
            val s = steps[i]
            if (s.locationLat == 0.0 && s.locationLng == 0.0) continue
            val mention = listOf(s.guideName, s.guideText, s.instruction, s.landmark, s.facilityName)
                .asSequence().mapNotNull { HighwaySignboardPolicy.parseMention(it) }.firstOrNull() ?: continue
            val straight = haversineM(pos.first, pos.second, s.locationLat, s.locationLng)
            // v0.95 (#1 HWY-SIGNBOARD-PASSED-IC-FILTER-01): 부호 있는 경로 진행거리로 이미 지난 IC를 즉시 제외한다
            //   (예전 alongRouteDistanceTo 는 지난 것을 양수 직선거리로 뒤집어 죽은 d<0 필터를 만들었다).
            val signed = alongRouteSignedDistanceTo(s.locationLat, s.locationLng, straight)
            val ahead = aheadOfTravel(lat, lng, s)
            val d = com.rokid.hud.shared.guide.AheadDistancePolicy.aheadDistance(signed, straight, ahead) ?: continue
            if (d > HighwaySignboardPolicy.MAX_DIST_M) continue
            out.add(HighwayAheadItem(mention.first, mention.second, d.roundToInt()))
            if (out.size >= 12) break
        }
        return HighwaySignboardPolicy.sanitize(out)
    }

    /**
     * v5.3 (#1): 지금 위치에서 띄울 대중교통 승차 배너 한 줄 — 승차와 무관하면 빈 문자열.
     *  - 도보 스텝이고 다음 스텝이 승차: 승차 정류장/역까지 남은 거리로 배너
     *  - 승차 스텝에 들어와 첫 정류장을 지나기 전(대기): 정류장 도착 배너
     */
    private fun updateTransitBoardText(lat: Double, lng: Double) {
        if (travelMode != TravelMode.TRANSIT || !isNavigating) {
            if (transitBoardText.isNotEmpty()) transitBoardText = ""
            return
        }
        val idx = currentStepIndex
        val cur = steps.getOrNull(idx)
        val next = steps.getOrNull(idx + 1)
        val ride: NavigationStep?
        val waiting: Boolean
        when {
            cur != null && isWalkStep(cur) && next != null && isRideStep(next) -> { ride = next; waiting = false }
            cur != null && isRideStep(cur) && transitCursor <= 0 -> { ride = cur; waiting = true }
            else -> { ride = null; waiting = false }
        }
        val point = ride?.let { rideBoardPoint(it) }
        var text = if (ride != null && point != null) {
            val d = haversineM(lat, lng, point.first, point.second)
            V53TransitBannerPolicy.bannerFor(ride, d, waiting)
        } else ""
        // v0.89 (#9 SUBWAY-HUD-WIRING-01): 지하철 승차 중 — 남은 역 줄(●○…) · 환승 도보 진입 배너를 실제 데이터로 배선
        if (text.isEmpty() && cur != null && isRideStep(cur) && transitCursor >= 1 && isSubway(cur)) {
            val stops = cur.transitStops
            val left = (stops.size - 1 - transitCursor).coerceAtLeast(0)
            val nxt = nextAfterRide(idx)
            text = if (left <= 1 && nxt != null && nxt.isTransfer) {
                SubwayHudPolicy.transferLine(rideLabel(steps.getOrNull(idx + 2) ?: cur), "")
            } else if (stops.size >= 2) {
                SubwayHudPolicy.remainingStopsLine(left, stops.size - 1)
            } else ""
        }
        transitBoardText = text
    }

    /** v2.28: 고속도로 진입 주의 음성을 스텝당 한 번만 읽기 위한 기록. */
    private val highwayCautionAnnounced = HashSet<Int>()

    /**
     * v4.6: 안경 오른쪽 미니맵 강조용 — 다음 회전의 구조물(고가·터널·진출·합류) 종류와 이름.
     * 지하차도는 [EntryGuidance.underpass] 가 따로 있으므로 여기서는 NONE 을 돌려준다.
     * 회전 지점이 450m 안으로 들어왔을 때만 돌려준다.
     */
    fun structureAt(lat: Double, lng: Double): Pair<StructureKind, String> {
        if (!isNavigating || travelMode != TravelMode.DRIVING || isWalkingGuidance || steps.isEmpty()) {
            return Pair(StructureKind.NONE, "")
        }
        val turn = currentGuidanceTurn(lat, lng) ?: return Pair(StructureKind.NONE, "")
        if (turn.passed) return Pair(StructureKind.NONE, "")
        val feature = RoadFeatureClient.cached(lat, lng)
        val fixBearing = lastFix?.bearingDeg?.takeIf { it.isFinite() && it >= 0f }?.toDouble() ?: Double.NaN
        val bearing = RoadFeatureClient.travelBearing(routeWaypoints, lat, lng, fixBearing)
        if (turn.distanceM <= 450.0) {
            val step = turn.step
            // v0.69 (4): TMAP turnType(120 고가도로 / 124 고가도로옆)도 함께 본다 — 고가 진입 vs 옆길 구분
            // v0.90 (W-02): TMAP facilityKind(tunnel/overpass/underpass/bridge)도 판정 근거에 넣는다
            val kind = StructureAdvancePolicy.kindOf(step.instruction, step.roadName, step.turnType, step.facilityKind)
            if (kind != StructureKind.NONE && kind != StructureKind.UNDERPASS) {
                val name = StructureAdvancePolicy.nameOf(kind, step.instruction, step.facilityName, step.roadName)
                return Pair(kind, name)
            }
            // v0.90 (W-02): OSM 터널·교량 폴백 — `광안대로` 같은 이름만 있는 도로·OSM tunnel=yes/bridge=yes 를 실제로 쓴다
            osmStructureAt(feature, bearing)?.let { return it }
            return Pair(StructureKind.NONE, "")
        }
        // v0.90 (W-01): 장대터널·대교 — 진입 스텝을 지나 다음 스텝이 450m 밖이어도 **구간 안이면 이름을 유지**한다.
        //   (기존: 통과 직후 NONE → LongSectionNamePolicy 가 2초 뒤 해제 → 수정터널 등 진입 2~3초 만에 이름 소실)
        val prevIdx = minOf(turn.index, currentStepIndex) - 1
        val prev = steps.getOrNull(prevIdx)
        if (prev != null) {
            val kind = StructureAdvancePolicy.kindOf(prev.instruction, prev.roadName, prev.turnType, prev.facilityKind)
            val len = prev.distance
            if (kind != StructureKind.NONE && kind != StructureKind.UNDERPASS && len > 0.0 &&
                turn.distanceM <= len + 80.0
            ) {
                val name = StructureAdvancePolicy.nameOf(kind, prev.instruction, prev.facilityName, prev.roadName)
                return Pair(kind, name)
            }
            osmStructureAt(feature, bearing)?.let { return it }
        }
        return Pair(StructureKind.NONE, "")
    }

    /**
     * v0.90 (W-02): OSM 구조물로 터널·교량을 판정한다(차량 진행 방향과 정렬된 것만).
     * - 터널: 150m 안 + 구간 축과 진행 방향 델타 ≤ 20° (또는 way 방향 모름) → TUNNEL + OSM 이름
     * - 교량: 150m 안 + 축 정렬 델타 ≤ 30° (또는 모름) → BRIDGE + OSM 이름(`광안대로` 등)
     */
    private fun osmStructureAt(feature: RoadFeature?, travelBearingDeg: Double): Pair<StructureKind, String>? {
        if (feature == null) return null
        if (feature.hasTunnel && feature.tunnelDistM <= 150.0) {
            val delta = angleDeltaDeg(travelBearingDeg, feature.tunnelBearingDeg)
            if (delta < 0.0 || delta <= 20.0) {
                val nm = feature.tunnelName.ifBlank {
                    StructureAdvancePolicy.nameOf(StructureKind.TUNNEL, null, null, null)
                }
                return Pair(StructureKind.TUNNEL, nm)
            }
        }
        if (feature.hasBridge && feature.bridgeDistM <= 150.0) {
            val delta = angleDeltaDeg(travelBearingDeg, feature.bridgeBearingDeg)
            if (delta < 0.0 || delta <= 30.0) {
                val nm = feature.bridgeName.ifBlank {
                    StructureAdvancePolicy.nameOf(StructureKind.BRIDGE, null, null, null)
                }
                return Pair(StructureKind.BRIDGE, nm)
            }
        }
        return null
    }

    /** 두 방위 차이(0~180°). 어느 쪽이 비정상이면 -1(모름). */
    private fun angleDeltaDeg(a: Double, b: Double): Double {
        if (!a.isFinite() || !b.isFinite() || a < 0.0 || b < 0.0) return -1.0
        var d = (a - b) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return kotlin.math.abs(d)
    }

    /** v5.7: 마지막으로 stepVoice.announce 를 부른 스텝의 안내문구·방향 — 재탐색 시 발화 이력 이관용. */
    @Volatile private var lastVoiceInstruction: String = ""
    @Volatile private var lastVoiceManeuver: String = ""

    /**
     * v2.28: 안경 차선 박스용 — 지금 안내 중인 회전의 차선 칸 코드(`L,L,-,-`).
     * 회전 지점 조회([TurnLandmarkClient])로 모은 OSM `turn:lanes` 가 있으면 그것을 쓰고,
     * 없으면 [LaneGuidePolicy] 의 한국 도로 표준 기본값을 쓴다.
     */
    /**
     * v0.90 (#13 TURN-LANE-FETCH-THROTTLE-01): 회전 지점의 차선 목록 — OSM `turn:lanes`(기본)에
     * 경로 API(OSRM·TMAP) 차선(보조)을 **같은 칸 수일 때만** 빈 칸에 한해 병합한다(자리 보존).
     */
    private fun laneListFor(step: NavigationStep, idx: Int, headingDeg: Double?): List<com.rokid.hud.shared.protocol.LaneInfo> {
        val osm = turnPoints[idx]?.lanesForHeading(headingDeg).orEmpty()
        val route = step.lanes
        return when {
            route.isEmpty() -> osm
            osm.isEmpty() -> route
            else -> TurnLandmarkClient.mergeLaneAssist(osm, route)
        }
    }

    fun laneTurnsAt(lat: Double, lng: Double): String = laneTurnsInternal(lat, lng, gated = true)
    /**
     * v0.70 (LA-05): 폰 2.5D 분기 카드용 — **8초 게이트 없이** 지금 안내 중인 회전(currentGuidanceTurn)
     * 기준 차선 코드를 돌려준다. 거리·방향·문구·차선이 모두 같은 회전 기준이 된다.
     */
    fun rawLaneTurnsAt(lat: Double, lng: Double): String = laneTurnsInternal(lat, lng, gated = false)

    /**
     * v0.83 (TRIPLE-LANE-LABEL-OFFSET-01): 5칸 초과 차선을 뒤에서 잘았을 때 앞에서 버린 칸 수(offset).
     * 안경 요약 라벨이 차선 번호를 원본 기준으로 맞추는 데 쓴다. 모르면 0.
     */
    fun laneTurnsOffsetAt(lat: Double, lng: Double): Int {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return 0
        val stepList = steps
        val turn = currentGuidanceTurn(lat, lng) ?: return 0
        if (turn.passed) return 0
        val speedKmhForLane = if (lastSpeed > 0f) lastSpeed * 3.6 else Double.NaN
        if (!com.rokid.hud.shared.guide.ElasticDisplayPolicy.withinLaneRange(speedKmhForLane, turn.distanceM)) return 0
        val idx = turn.index
        val step = stepList.getOrNull(idx) ?: return 0
        val lanes = laneListFor(step, idx, lastFix?.bearingDeg)
        // v0.91 (#6): 차선 보정이 있으면 보정 차선 번호(1..5)를 그대로 칸 번호로 쓰므로 offset 0 으로 두고,
        //   보정은 회전 좌표(stepKey) 가 일치할 때만 적용된다.
        val overrides = laneOverridesAt(lat, lng, turn)
        if (overrides.isNotEmpty()) return 0
        // v0.89 (#1): 화면에 보내는 칸(원본 방향 유지)과 같은 창을 쓴다
        return LaneGuidePolicy.laneCellsExactWithOffset(step.maneuver, lanes).offset
    }

    /**
     * v0.73 (LANE-01): 지금 안내 중인 회전의 차선 자료가 **검증된 공개 자료**(OSM `turn:lanes`·경로 API `lanes`·
     * 사용자 1회 터치 보정)인지. false 면 안경은 차선 화살표를 그리지 않는다(추측 차선 표시 금지).
     */
    fun lanePublicAt(lat: Double, lng: Double): Boolean {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return false
        val stepList = steps
        val turn = currentGuidanceTurn(lat, lng) ?: return false
        if (turn.passed) return false
        val speedKmhForLane = if (lastSpeed > 0f) lastSpeed * 3.6 else Double.NaN
        if (!com.rokid.hud.shared.guide.ElasticDisplayPolicy.withinLaneRange(speedKmhForLane, turn.distanceM)) return false
        val idx = turn.index
        val step = stepList.getOrNull(idx) ?: return false
        val lanes = laneListFor(step, idx, lastFix?.bearingDeg)
        // v0.89 (#1 LANE-REAL-ARROW-DIRECTION-01): 실제 directions 가 1개 이상 있고 이번 안내에 쓸 칸이 있을 때만 공개.
        //   사용자 1회 터치 보정(override)은 실제 정정이므로 추측 기본값과 달리 반드시 유지한다.
        val exact = LaneGuidePolicy.laneCellsExact(step.maneuver, lanes)
        if (lanes.any { it.directions.isNotEmpty() } && exact.cells.isNotEmpty()) return true
        val overrides = laneOverridesAt(lat, lng, turn)
        return overrides.isNotEmpty()
    }

    /**
     * v0.95 (#14 V95-LANE-DESTINATIONS-WIRING-01): 지금 안내 중인 회전의 **차로별 노면 목적지**(3칸 `|` 구분).
     * OSM `destination:lanes` 캐시([TurnLandmarkClient.cached])를 차선 창([LaneGuidePolicy] offset)에 맞춰 잘라 낸다.
     * 실제 자료가 없으면 빈 문자열(지어내지 않는다).
     */
    fun laneDestinationsAt(lat: Double, lng: Double): String {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return ""
        val stepList = steps
        val turn = currentGuidanceTurn(lat, lng) ?: return ""
        if (turn.passed) return ""
        val speedKmhForLane = if (lastSpeed > 0f) lastSpeed * 3.6 else Double.NaN
        if (!com.rokid.hud.shared.guide.ElasticDisplayPolicy.withinLaneRange(speedKmhForLane, turn.distanceM)) return ""
        val idx = turn.index
        val step = stepList.getOrNull(idx) ?: return ""
        val info = TurnLandmarkClient.cached(step.locationLat, step.locationLng) ?: return ""
        val lanes = laneListFor(step, idx, lastFix?.bearingDeg)
        val offset = LaneGuidePolicy.laneCellsExactWithOffset(step.maneuver, lanes).offset
        return com.rokid.hud.shared.guide.LaneDestinationPolicy.encode(info.destinationLanesRaw, offset)
    }

    /**
     * v0.91 (#6 LANE-GYEYANG-POLICE-4TH-SR-FIX-01): 지금 안내 중인 회전([turn]) 신원과 함께 차선 보정을 조회한다.
     * 회전 좌표를 stepKey 로 넘겨 **직전 교차로 보정이 다음 교차로에 따라오지 않게** 한다.
     */
    private fun laneOverridesAt(lat: Double, lng: Double, turn: GuidanceTurn?): List<UserLaneOverride> =
        try {
            val tLat = turn?.step?.locationLat
            val tLng = turn?.step?.locationLng
            val key = if (tLat != null && tLng != null) UserLaneOverrideStore.stepKeyOf(tLat, tLng) else ""
            UserLaneOverridePrefs.get(context).find(lat, lng, key, tLat, tLng)
        } catch (_: Exception) {
            emptyList()
        }

    /**
     * v0.73 (CENTER-01): 가운데 화면 보조 줄에 띄울 **중간 경유 지점** 한 줄(예: `가정교차로 · 계산역`).
     * 실제 경로 스텝의 시설물·IC/JC·랜드마크·도로명에서만 이름을 뽑는다 — 지어낸 지명 없음. 없으면 빈 문자열.
     */
    fun viaPointsLabel(lat: Double, lng: Double): String {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING || steps.isEmpty()) return ""
        val turn = currentGuidanceTurn(lat, lng)
        val start = turn?.index ?: StepIndexGuard.indexOrNull(currentStepIndex, steps.size) ?: return ""
        val pos = matchedLatLng() ?: Pair(lat, lng)
        val out = ArrayList<com.rokid.hud.shared.guide.IntermediatePoint>()
        for (i in start until steps.size) {
            val s = steps[i]
            if (s.locationLat == 0.0 && s.locationLng == 0.0) continue
            val straight = haversineM(pos.first, pos.second, s.locationLat, s.locationLng)
            // v0.95 (#7 V95-VIA-POINTS-PASSED-FILTER-01): 지난 경유지가 양수 거리로 되살아나던 문제 — #1 과 같은 부호 보존 필터
            val signed = alongRouteSignedDistanceTo(s.locationLat, s.locationLng, straight)
            val ahead = aheadOfTravel(lat, lng, s)
            val d = com.rokid.hud.shared.guide.AheadDistancePolicy.aheadDistance(signed, straight, ahead) ?: continue
            if (d > com.rokid.hud.shared.guide.IntermediatePointsPolicy.MAX_DIST_M) continue
            val name = viaNameForStep(s)
            if (name.isNotBlank()) out.add(com.rokid.hud.shared.guide.IntermediatePoint(name, d.roundToInt()))
        }
        return com.rokid.hud.shared.guide.IntermediatePointsPolicy.label(out)
    }

    /**
     * v0.76 (CENTER-CLEAR-TURN-01): 방금 안내한 회전 지점을 지나 직진 구간에 들어섰는지.
     * GuidanceTurnTracker 가 현재 스텝의 회전점을 통과했다고 기록하면 지난 회전 문구를 지우는 신호다.
     */
    fun isCurrentTurnPassed(): Boolean {
        if (!isNavigating || steps.isEmpty()) return false
        return turnTracker.lastPassedIndex() == currentStepIndex
    }

    /** v0.76 (TRANSIT-BOARD-ICON-01): 대중교통 승차 중인 수단(`bus`|`subway`|`train`) — 승차 구간이 아니면 빈 문자열. */
    val currentTransitVehicle: String
        get() {
            if (!isNavigating || travelMode != TravelMode.TRANSIT) return ""
            val cur = steps.getOrNull(currentStepIndex) ?: return ""
            if (!isRideStep(cur)) return ""
            return com.rokid.hud.shared.guide.TransitVehiclePolicy.vehicleFor(
                cur.transitType, cur.instruction, cur.transitLine
            )
        }

    /**
     * v0.76 (TRANSIT-MAP-ICON-01): 대중교통 지도에 표시할 주변 버스정류장·지하철역 — 실제 경로 정류장 좌표만 쓴다.
     * 지금 승차 스텝과 앞으로 탈 승차 스텝(도보→승차 포함)의 정류장 목록에서 가까운 순으로 고른다.
     */
    fun transitMapPois(lat: Double, lng: Double): List<com.rokid.hud.shared.guide.TransitMapPoi> {
        if (!isNavigating || travelMode != TravelMode.TRANSIT || steps.isEmpty()) return emptyList()
        if (!lat.isFinite() || !lng.isFinite()) return emptyList()
        val out = LinkedHashMap<String, com.rokid.hud.shared.guide.TransitMapPoi>()
        fun addPoi(kind: String, pLat: Double, pLng: Double, name: String) {
            if (!com.rokid.hud.shared.guide.TransitMapIconPolicy.validCoord(pLat, pLng)) return
            val key = "$kind|${pLat.toInt()}|${pLng.toInt()}|${name.trim()}"
            out.putIfAbsent(key, com.rokid.hud.shared.guide.TransitMapPoi(kind, pLat, pLng, name.trim()))
        }
        for (i in currentStepIndex until minOf(steps.size, currentStepIndex + 8)) {
            val s = steps.getOrNull(i) ?: continue
            if (!isRideStep(s)) continue
            val kind = com.rokid.hud.shared.guide.TransitMapIconPolicy.kindOf(s.transitType)
            addPoi(kind, s.locationLat, s.locationLng, s.boardStop)
            for (st in s.transitStops) addPoi(kind, st.lat, st.lon, st.name)
            if (out.size >= 24) break
        }
        return com.rokid.hud.shared.guide.TransitMapIconPolicy.visible(out.values.toList(), lat, lng)
    }

    /**
     * v0.95 (#1·#7): 경로 매칭이 없을 때(부호 있는 거리 NaN) 직선거리 폴백을 허용할지 — 진행 방향 뒤쪽(>90°)이면 버린다.
     * 진행 방위를 모르면 [RouteDirectionGuardPolicy.isAheadOfTravel] 가 true(가드 건너뛰기)를 돌려준다.
     */
    private fun aheadOfTravel(lat: Double, lng: Double, s: NavigationStep): Boolean {
        val travelDeg = lastFix?.bearingDeg?.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
        return com.rokid.hud.shared.guide.RouteDirectionGuardPolicy.isAheadOfTravel(
            lat, lng, travelDeg, s.locationLat, s.locationLng
        )
    }

    /** 경유 지점 이름 후보 — 시설물 > IC/JC 안내명 > 안내문·랜드마크 속 IC/JC > 랜드마크 > 도로명. */
    private fun viaNameForStep(s: NavigationStep): String {
        val facility = s.facilityName.trim()
        if (facility.length >= 2) return facility
        val guide = s.guideName.trim()
        if (guide.length >= 2) return guide
        for (src in listOf(s.instruction, s.landmark)) {
            val m = HighwaySignboardPolicy.parseMention(src)
            if (m != null) return m.second
        }
        val landmark = s.landmark.trim()
        if (landmark.length >= 2) return landmark
        val road = s.roadName.trim()
        if (road.length >= 2) return road
        return ""
    }

    private fun laneTurnsInternal(lat: Double, lng: Double, gated: Boolean): String {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return ""
        // v5.1 (크래시 수정): 길안내 시작 직후 경로를 계산하는 동안은 isNavigating=true 인데 steps 가 아직 비어 있다.
        //   v3.6 부터 이 함수가 currentStepIndex 를 steps.size - 1 범위로 가두는 coerceIn 을 먼저 불러
        //   최댓값 -1 인 빈 범위가 되어 IllegalArgumentException 으로
        //   길안내 시작 버튼을 누르자마자 첫 GPS fix 에서 앱이 즉사했다.
        //   (v3.0~v3.5 는 currentGuidanceTurn 이 steps.isEmpty 를 걸러 안전했다.)
        val stepList = steps
        // v5.7: 차선은 currentStepIndex(회전 150m 전에 미리 넘어간 스텝)가 아니라 currentGuidanceTurn(lat, lng)?.index
        //   **지금 안내 중인 회전(currentGuidanceTurn)** 의 스텝 기준이다 — 회전을 지난 뒤에도 다음 스텝 차선이
        //   이전 스텝 차선으로 엇갈리던 문제를 고친다.
        val turn = currentGuidanceTurn(lat, lng)
        // v0.95 (#1): 지나간 회전의 차선을 보내지 않는다
        if (turn != null && turn.passed) return ""
        // v5.9 (1): 차선 안내도 속도별 탄력 거리 안에서만 띄운다 — 몇 km 전부터 미리 표시하지 않는다.
        val speedKmhForLane = if (lastSpeed > 0f) lastSpeed * 3.6 else Double.NaN
        if (gated) {
            // v0.70 (LA-12): turn 이 null 이어도 게이트를 건너뛰지 않는다
            if (turn == null) return ""
            if (!com.rokid.hud.shared.guide.ElasticDisplayPolicy.withinLaneRange(speedKmhForLane, turn.distanceM)) {
                return ""
            }
        }
        val idx = turn?.index
            ?: StepIndexGuard.indexOrNull(currentStepIndex, stepList.size) ?: return ""
        val step = stepList.getOrNull(idx) ?: return ""
        val lanes = laneListFor(step, idx, lastFix?.bearingDeg)
        // v0.89 (#1): 실제 차선 방향 코드를 그대로 보낸다 — 비추천 차선도 원본 화살표(흐린 선)로 그려진다
        val baseCells = LaneGuidePolicy.laneCellsExact(step.maneuver, lanes).cells
        // v3.9: 안경테 1회 터치 음성 보정("4차선 마지막 차선 직좌 표시로 변경")이 있으면 그 교차로에서 우선 적용한다.
        val overrides = laneOverridesAt(lat, lng, turn)
        if (overrides.isEmpty()) return LaneGuidePolicy.encode(baseCells)
        // v0.91 (#6): 공개 차선 자료가 없으면 DEFAULT_LANES(4)를 지어내지 않는다 — 보정이 저장한 차선 번호까지만 칸을 만든다.
        val totalLanes = if (lanes.isNotEmpty()) lanes.size else 0
        return LaneGuidePolicy.encode(UserLaneOverrideStore.apply(baseCells, totalLanes, overrides))
    }

    /**
     * v3.2: **가까운 다다음 회전 예고** — 지금 안내 중인 회전을 지나 400m 안에 바로 이어지는 회전이 있으면
     * 그 방향과 **현재 회전 지점부터의 거리**를 돌려준다. 없으면 null.
     *
     * 거리는 경로선을 따라 잰다 — 현재 위치에서 다다음 회전까지의 경로 거리에서 현재 회전까지의 거리를 뺀 값이고,
     * 경로 매칭이 없으면 두 회전점 사이 직선거리로 대신한다.
     */
    fun nextTurnPreview(lat: Double, lng: Double): NextTurnPreview? {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return null
        val cur = currentGuidanceTurn(lat, lng) ?: return null
        if (cur.passed) return null
        val pos = matchedLatLng() ?: Pair(lat, lng)
        return NextTurnPreviewPolicy.find(steps, cur.index) { next ->
            val straightHere = haversineM(pos.first, pos.second, next.locationLat, next.locationLng)
            val nextFromHere = alongRouteDistanceTo(next.locationLat, next.locationLng, straightHere)
            val gap = nextFromHere - cur.distanceM
            if (gap >= 0.0) gap
            else haversineM(cur.step.locationLat, cur.step.locationLng, next.locationLat, next.locationLng)
        }
    }

    /**
     * v0.78 (DOUBLE-JCT-DIAGRAM-01): 400m 안의 **이어지는 회전 스텝** — 출구 번호·IC 이름 라벨을 읽기 위한 원본 스텝.
     * [nextTurnPreview] 와 같은 판정(간격 5~400m)이며, 없으면 null.
     */
    fun nextTurnStep(lat: Double, lng: Double): NavigationStep? {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return null
        val cur = currentGuidanceTurn(lat, lng) ?: return null
        if (cur.passed) return null
        val pos = matchedLatLng() ?: Pair(lat, lng)
        for (i in (cur.index + 1) until steps.size) {
            val s = steps[i]
            if (!NextTurnPreviewPolicy.isTurnStep(s)) continue
            if (s.locationLat == 0.0 && s.locationLng == 0.0) return null
            val straightHere = haversineM(pos.first, pos.second, s.locationLat, s.locationLng)
            val nextFromHere = alongRouteDistanceTo(s.locationLat, s.locationLng, straightHere)
            var gap = nextFromHere - cur.distanceM
            if (gap < 0.0) gap = haversineM(cur.step.locationLat, cur.step.locationLng, s.locationLat, s.locationLng)
            if (gap.isNaN() || gap < NextTurnPreviewPolicy.MIN_GAP_M || gap > NextTurnPreviewPolicy.MAX_GAP_M) return null
            return s
        }
        return null
    }
    /**
     * v2.27: 화면·안경에 보낼 매칭 위치 한 벌.
     * 스냅 좌표와 방위(경로 접선), 도로 구분을 함께 돌려줘 지도 회전·화살표·배지가 같은 값을 쓴다.
     */
    fun displayState(): NavDisplay {
        val fix = lastFix
        return NavDisplay(
            lat = fix?.lat ?: lastLat,
            lng = fix?.lng ?: lastLng,
            bearingDeg = fix?.bearingDeg ?: -1.0,
            speedMps = fix?.speedMps ?: lastSpeed,
            accuracyM = fix?.accuracyM ?: lastAccuracy,
            roadClass = currentRoadClass,
            roadName = currentRoadName,
            offRoute = fix?.offRoute ?: false
        )
    }

    /**
     * v2.21: 다음 스텝(앞으로 갈 회전) — 걷는 동안 화살표·음성 안내가 가리켜야 하는 지점이다.
     * 스텝의 maneuver 는 그 스텝이 시작되는 지점의 회전이라, 현재 스텝의 방향을 그대로 쓰면 지나온 회전이 된다.
     * 마지막 스텝이면 null.
     */
    val nextStep: NavigationStep?
        get() = steps.getOrNull(currentStepIndex + 1)

    /** 도보 음성 안내를 피트·마일로 읽을지(폰 설정). */
    var useImperialForVoice: Boolean = false

    /** v2.21: 도보 음성 안내 상태 기계 — 같은 스텝·같은 단계의 안내를 두 번 말하지 않는다. */
    private val walkVoice = WalkVoiceAnnouncer()

    /** v2.24: 차량 단계별 음성 안내 상태 기계 — 스텝마다 거리 구간(>800m·500·300·100·임박)별 1회. */
    private val stepVoice = StepVoiceTracker()
    /** v0.73 (LANE-01): 교차로 진입 전 차선별 안내 음성 — 공개 차선 자료가 있는 교차로마다 1회(쿨다운 6초). */
    private val laneVoice = com.rokid.hud.shared.guide.LaneVoiceTracker()
    /** v0.87 (INTERSECTION-LANE-GUIDANCE-01): 헷갈리는 차선 간결 음성 cue 발화 이력(스텝당 1회) */
    private val confusingLaneAnnounced = HashSet<Int>()
    /** v4.6: 고가·터널·진출·합류 구조물 사전 안내 — 스텝마다 1회(지하차도는 [StepVoiceTracker] 가 맡는다) */
    private val structureVoice = StructureAdvanceTracker()
    /** v5.3: 고속도로 진입·진출·IC/JC·요금소 방면 안내(카카오내비식) — 스텝마다 사전 1회·잠시 후 1회 */
    private val highwayVoice = HighwayGuideVoiceTracker()
    /** v6.7 (5): 고속도로 출구 탄력 안내(속도별 2km·1km·500m 등) — 스텝마다 단계별 1회 */
    private val highwayExitVoice = HighwayExitVoiceTracker()
    /** v0.91 (#1): 고속도로·자동차전용도로·도시고속도로 진입 음성(`○○고속도로 진입입니다. … 방향으로 진입하세요.`). */
    private val highwayEntryVoice = HighwayEntryVoiceTracker()

    /** v2.24: 지금 안내 중인 회전 지점(교차로) — 번호·스텝·남은 거리. */
    /**
     * v0.95: 회전 지점 신원과 **이미 지나갔는지**를 함께 담는다. [passed] 는 경로 진행거리 기준 —1.5m 이하인 스텝.
     */
    data class GuidanceTurn(val index: Int, val step: NavigationStep, val distanceM: Double, val passed: Boolean = false)

    /** v2.24: 회전 지점 선택기(넘어온 회전점을 지날 때까지 유지). */
    private val turnTracker = GuidanceTurnTracker()

    /**
     * v2.27: GPS 정밀 필터 + 경로선 맵 매칭 — 화면 위치·남은 거리·지도 회전(방위)의 기준.
     * 경로가 새로 계산되면 [applyRouteCalculationResult] 에서 [GpsMapMatcher.setRoute] 로 경로선을 넘긴다.
     */
    private val matcher = GpsMapMatcher()

    /** v2.27: 마지막으로 매칭된 위치(필터에서 걸러진 fix 는 반영하지 않는다). */
    @Volatile
    private var lastFix: MatchedFix? = null

    /**
     * v3.4 → v3.6: 출발 직후 실제로 이동을 시작했는지 — 내비를 켜자마자 제자리에 있을 때(사무실·실내·주차장)
     * 스텝이 넘어가거나 `좌회전입니다` 같은 임박 회전 음성이 나가지 않게 막는다.
     * v3.6 부터는 차량 25m + 1.5m/s(또는 도로 매칭 안정화)로 강화했다.
     */
    private val movementGate = GpsMovementGate()
    /** v3.6: 도보는 걷는 속도(약 1.3m/s)를 고려한 별도 게이트 — v6.2 P1-C3: 0.8m/s·8m·느린 걸음 0.3m/s */
    private val walkMovementGate = GpsMovementGate.walk()

    /** v6.2: 도로 중심선(경로 끝)에서 목적지 핀까지 오프도로 거리(m) — 도착 반경 계산에 쓴다. */
    @Volatile private var pinOffRoadM: Double = 0.0

    /** v6.2: 일시정지 상태 — 스텝 전진·음성·재탐색을 멈추고 위치·화면 갱신만 계속한다. */
    @Volatile var isPaused: Boolean = false; private set

    fun pauseNavigation(): Boolean {
        if (!isNavigating) return false
        isPaused = true
        return true
    }

    fun resumeNavigation(): Boolean {
        if (!isNavigating) return false
        isPaused = false
        return true
    }

    /** v6.2: 현재 경로 진행 거리(m) — 구간단속 곡선 경로 거리 보정 등에 쓴다. */
    fun routeProgressM(): Double = lastFix?.progressM ?: -1.0

    /** v6.2 P0-1(T13): GPS 필터가 연속으로 거부한 fix 수 — 2 이상이면 POOR 로 내려 시간 추정으로 전환한다. */
    fun matcherConsecutiveRejects(): Int = matcher.filter.consecutiveRejects
    /** v3.6: 출발 순간 정확도 나쁜 점프·네트워크 좌표를 걸러 연속 수렴한 고정밀 출발 좌표를 고른다. */
    private val departureFilter = DeparturePositionFilter()
    /** v3.6: 출발 지점 반경에서 저속·방위 불안정 시 유턴 안내를 막는 별도 가드. */
    private val departureUturnGuard = DepartureUturnGuard()
    /** v3.6: 경로 요약은 출발 시 딱 1회만. */
    private val routeSummaryGate = RouteSummaryGate()
    /** v3.6: 출발점 좌표(유턴 가드 거리 계산용) */
    private var startAnchorLat = 0.0
    private var startAnchorLng = 0.0
    /** v3.6: 출발 위치 필터가 수렴한 좌표로 움직임 게이트 기준점을 잡았는지 */
    private var departureAnchored = false
    /** v3.6: 경로선 스냅이 연속으로 안정적인 fix 수(도로 매칭 안정화 판정) */
    private var onRouteStableFixes = 0
    /** v3.6: `자주 가는 경로` 모드로 시작했는지 */
    private var frequentMode = false
    /** v3.6: 이번 주행의 경로를 자주 가는 경로 이력에 이미 기록했는지(재탐색 중복 기록 방지) */
    private var routeRecordedThisSession = false

    /** v2.24: 회전 지점 추적을 초기화한다(경로 변경·안내 종료). */
    private fun resetGuidanceTurn() {
        turnTracker.reset()
        highwayCautionAnnounced.clear()
        structureVoice.reset()
        // v5.3: 고속도로 전용 안내(진입·진출·IC/JC·요금소) 발화 이력도 함께 초기화
        highwayVoice.reset()
        highwayExitVoice.reset()
        highwayEntryVoice.reset()
    }

    fun startNavigation(
        destLat: Double,
        destLng: Double,
        currentLat: Double,
        currentLng: Double,
        mode: TravelMode = TravelMode.DRIVING,
        via: List<Waypoint> = emptyList(),
        /** v3.6: `자주 가는 경로` 모드인지 */
        frequentMode: Boolean = false
    ) {
        // v6.2 S-16: 직접 호출(위젯·음성 등)로 (0,0)·국외 좌표가 들어오면 마지막 유효 위치로 대체하고,
        //            둘 다 없으면 안내를 시작하지 않는다.
        val safeStartLat = if (MapDefaultCenterPolicy.isInKorea(currentLat, currentLng)) currentLat else lastLat
        val safeStartLng = if (MapDefaultCenterPolicy.isInKorea(currentLat, currentLng)) currentLng else lastLng
        if (!MapDefaultCenterPolicy.isInKorea(safeStartLat, safeStartLng) ||
            !MapDefaultCenterPolicy.isInKorea(destLat, destLng)
        ) {
            mainHandler.post { callback.onNavigationError("현재 위치를 확인하지 못해 길안내를 시작할 수 없습니다.") }
            return
        }
        isPaused = false
        arrivalLocked = false   // v0.80: 새 안내 시작 — 도착 잠금 해제
        this.destLat = destLat
        this.destLng = destLng
        this.travelMode = mode
        this.frequentMode = frequentMode
        this.routeRecordedThisSession = false
        this.viaWaypoints = if (mode == TravelMode.DRIVING) via.take(MaxWaypoints) else emptyList()
        isNavigating = true
        walkingSubNav = false
        walkFetchInFlight = false
        lastWalkFetchAttempt = 0L
        routeGen++
        resetTransitTracking()
        walkVoice.reset()
        stepVoice.reset()
        laneVoice.reset()
        confusingLaneAnnounced.clear()
        preArrivalAnnounced = false
        arrivalHandledForTrip = false
        arrivalGate.reset()
        lastRerouteTime = 0L
        offRouteConsecutive = 0
        roadMismatchConsecutive = 0
        roadSpeedSamples.clear()
        rampRecentAtMs = 0L
        lastRoadObservation = null
        resetGuidanceTurn()
        movementGate.reset()
        walkMovementGate.reset()
        departureFilter.reset()
        departureUturnGuard.reset()
        routeSummaryGate.onNavigationStarted()
        startAnchorLat = safeStartLat
        startAnchorLng = safeStartLng
        departureAnchored = false
        onRouteStableFixes = 0
        lastFix = null
        matcher.reset()
        calculateRoute(safeStartLat, safeStartLng, destLat, destLng)
    }

    /**
     * 폰의 "대중교통 경로 선택" 목록에서 사용자가 고른 경로(또는 로딩 전 최단 경로)로 안내를 바로 시작한다.
     * 경로를 다시 계산하지 않고, 실시간 도착 정보와 비어 있는 시각만 최신으로 보강한 뒤 안내를 시작한다.
     */
    fun startNavigationWithResult(
        destLat: Double,
        destLng: Double,
        mode: TravelMode,
        chosen: RouteResult,
        frequentMode: Boolean = false
    ) {
        this.destLat = destLat
        this.destLng = destLng
        this.travelMode = mode
        this.frequentMode = frequentMode
        this.routeRecordedThisSession = false
        arrivalLocked = false   // v0.80: 새 안내 시작 — 도착 잠금 해제
        isNavigating = true
        walkingSubNav = false
        walkFetchInFlight = false
        lastWalkFetchAttempt = 0L
        routeGen++
        val gen = routeGen
        resetTransitTracking()
        walkVoice.reset()
        stepVoice.reset()
        laneVoice.reset()
        confusingLaneAnnounced.clear()
        preArrivalAnnounced = false
        arrivalHandledForTrip = false
        arrivalGate.reset()
        lastRerouteTime = 0L
        offRouteConsecutive = 0
        roadMismatchConsecutive = 0
        roadSpeedSamples.clear()
        rampRecentAtMs = 0L
        lastRoadObservation = null
        resetGuidanceTurn()
        movementGate.reset()
        walkMovementGate.reset()
        departureFilter.reset()
        departureUturnGuard.reset()
        routeSummaryGate.onNavigationStarted()
        startAnchorLat = lastLat
        startAnchorLng = lastLng
        departureAnchored = false
        onRouteStableFixes = 0
        lastFix = null
        matcher.reset()
        val fromLat = lastLat
        val fromLng = lastLng
        Thread {
            try {
                var result = chosen
                if (mode == TravelMode.TRANSIT) {
                    // 목록을 불러온 뒤 시간이 지났을 수 있으므로 실시간 도착 정보를 다시 조회한다.
                    result = RoutingEngine.refreshTransitSchedule(context, result)
                }
                if (gen != routeGen) return@Thread
                applyRouteCalculationResult(result, gen, fromLat, fromLng)
            } catch (e: Exception) {
                Log.e(TAG, "선택한 경로 적용 실패", e)
                mainHandler.post {
                    if (gen == routeGen) callback.onNavigationError(e.message ?: "경로를 계산하지 못했습니다.")
                }
            }
        }.start()
    }

    /**
     * 안내를 끝낸다.
     * @param announce v2.23: 안내가 진행 중이던 상태라면 "길안내를 마칩니다."를 읽게 한다.
     *   서비스 종료·안경 연결 해제처럼 사용자가 안내를 끝낸 것이 아닌 경우에는 false(소리 없이 정리).
     */
    fun stopNavigation(announce: Boolean = true) {
        // v2.23: 안내가 진행 중이었을 때만 종료 안내를 한 번 읽는다(미시작 상태·연속 두 번 정지는 말하지 않는다).
        val endText = guidanceVoice.onGuidanceEnded()
        isNavigating = false
        arrivalLocked = false   // v0.80: 안내 종료 — 도착 잠금 해제(다음 안내 준비)
        isPaused = false
        walkingSubNav = false
        walkFetchInFlight = false
        routeGen++
        steps = emptyList()
        routeWaypoints = emptyList()
        viaWaypoints = emptyList()
        lastRouteResult = null
        currentStepIndex = 0
        resetTransitTracking()
        turnPoints.clear()
        turnPointRequested.clear()
        walkVoice.reset()
        stepVoice.reset()
        laneVoice.reset()
        confusingLaneAnnounced.clear()
        preArrivalAnnounced = false
        arrivalHandledForTrip = false
        arrivalGate.reset()
        lastRerouteTime = 0L
        offRouteConsecutive = 0
        roadMismatchConsecutive = 0
        roadSpeedSamples.clear()
        rampRecentAtMs = 0L
        lastRoadObservation = null
        resetGuidanceTurn()
        movementGate.reset()
        walkMovementGate.reset()
        departureFilter.reset()
        departureUturnGuard.reset()
        routeSummaryGate.reset()
        startAnchorLat = 0.0
        startAnchorLng = 0.0
        departureAnchored = false
        onRouteStableFixes = 0
        routeRecordedThisSession = false
        lastFix = null
        matcher.reset()
        if (announce && endText != null) {
            mainHandler.post { callback.onGuidanceAnnouncement(endText) }
        }
    }

    fun onLocationUpdate(
        lat: Double,
        lng: Double,
        accuracy: Float = 0f,
        speed: Float = -1f,
        gpsGood: Boolean = true,
        /** v2.27: GPS 진행 방위(도). 모르면 음수 */
        bearingDeg: Float = -1f,
        /** v2.27: GPS 가 방위를 실제로 주는지 */
        hasBearing: Boolean = false,
        /** v2.27: fix 시각(ms). 0이면 지금 시각 */
        timeMs: Long = 0L,
        /** v6.2 A2: 속도·방위 정확도(모르면 NaN/-1) */
        speedAccuracyMps: Float = Float.NaN,
        bearingAccuracyDeg: Float = Float.NaN
    ) {
        lastLat = lat
        lastLng = lng
        lastAccuracy = accuracy
        lastSpeed = speed
        // v6.2 A1: 비정상 좌표는 매칭·안내에 쓰지 않는다.
        if (!MapDefaultCenterPolicy.isInKorea(lat, lng)) return

        // v2.27: 원시 좌표 대신 **경로선 위로 스냅한 위치**를 쓴다.
        //  - 정확도 나쁜 fix·순간 점프는 버린다(직전 표시 유지)
        //  - 정차 중에는 직전/경로 접선 방위를 유지해 지도·화살표가 돌지 않게 한다
        val nowMs = if (timeMs > 0L) timeMs else System.currentTimeMillis()
        val sample = GpsSample(
            lat = lat,
            lng = lng,
            accuracyM = accuracy,
            speedMps = speed,
            bearingDeg = if (bearingDeg >= 0f) bearingDeg else 0f,
            hasBearing = hasBearing,
            timeMs = nowMs,
            speedAccuracyMps = speedAccuracyMps,
            bearingAccuracyDeg = bearingAccuracyDeg
        )
        // v6.2 P1-C1: 도보 안내 중에는 정확도 60m 까지 받아들인다(도심 35m+ 전량 거부 해소).
        // v6.2 P1-02: 페리(도선) 구간에서는 50m 이탈 판정을 보류한다.
        val walkMaxAcc = if (travelMode == TravelMode.WALKING || isWalkingGuidance) GpsFixFilter.MAX_ACCURACY_WALK_M else GpsFixFilter.MAX_ACCURACY_M
        val fix = matcher.onFix(sample, maxAccuracyM = walkMaxAcc, ferryMode = isFerryLeg())
        if (fix != null) lastFix = fix
        // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 확정 뒤에는 스텝 전진·음성·재탐색을 하지 않는다
        if (arrivalLocked) return
        if (!isNavigating || steps.isEmpty()) return
        // v6.2: 일시정지 중엔 스텝 전진·음성·재탐색을 하지 않는다(위치·화면만 갱신).
        if (isPaused) return
        // v6.0 R5-01: 경유지를 지나면 목록에서 소거(재탐색 회귀 방지)
        prunePassedWaypoints()

        // 이후 판단(도착·스텝 전진·거리·음성·이탈)은 모두 매칭된 위치를 쓴다.
        val posLat = lastFix?.lat ?: lat
        val posLng = lastFix?.lng ?: lng
        // v3.6: 출발 위치 정밀화 — 정확도 나쁜 초기 점프·네트워크 좌표를 버리고 연속 수렴한 좌표만 출발점으로 인정한다.
        val drivingGuidance = travelMode == TravelMode.DRIVING && !isWalkingGuidance
        val departureReady: Boolean = if (drivingGuidance) {
            departureFilter.onFix(sample)
            if (departureFilter.converged && !departureAnchored) {
                departureAnchored = true
                // 출발점·움직임 게이트 기준점을 정밀화된 좌표로 잡는다.
                if (startAnchorLat == 0.0 && startAnchorLng == 0.0) {
                    startAnchorLat = departureFilter.anchorLat
                    startAnchorLng = departureFilter.anchorLng
                }
                movementGate.anchor(departureFilter.anchorLat, departureFilter.anchorLng)
            }
            departureFilter.converged
        } else true
        // v3.6: 경로선 위에 연속으로 안정적으로 붙어 있는지(도로 매칭 안정화).
        val onRouteNow = fix != null && !fix.deadbandHeld && fix.progressM >= 0.0 && !fix.offRoute &&
            (fix.speedMps < 0f || fix.speedMps >= GpsMovementGate.DEFAULT_MOVE_SPEED_MPS)
        onRouteStableFixes = if (onRouteNow) onRouteStableFixes + 1 else 0
        val routeStable = onRouteStableFixes >= 3
        val speedNow = lastFix?.speedMps ?: speed
        // v3.6: 방위 안정 여부(출발 유턴 가드용).
        departureUturnGuard.onHeading(lastFix?.bearingDeg ?: if (bearingDeg >= 0f) bearingDeg.toDouble() else null)
        // v3.4 → v3.6: 출발 직후 실제로 이동했는지 — 정지·주차장 저속 상태에서는 스텝 전진·임박 회전 음성을 보류한다.
        val rawLat = fix?.rawLat ?: lat
        val rawLng = fix?.rawLng ?: lng
        val moving = when {
            !departureReady -> false
            isWalkingGuidance -> walkMovementGate.onFix(rawLat, rawLng, speedNow, routeStable)
            else -> movementGate.onFix(rawLat, rawLng, speedNow, routeStable)
        }

        val distToDest = haversineM(posLat, posLng, destLat, destLng)
        // v3.6: 등록된 집·회사 부근이면 전용 도착 문구를 읽는다. (v6.0: 반경 15m/60m + 2중 게이트)
        val arrivalSlot = arrivalSlotForDestination()
        val arrivalStepThreshold = if (arrivalSlot != null) 3 else 2
        // v5.9 (6): 목적지 약 100m 전 사전 도착 안내 — 실제 도착 처리 전에 한 번만 읽는다.
        if (ArrivalSpeechPolicy.shouldAnnouncePreArrival(distToDest, arrivalSlot, preArrivalAnnounced)) {
            preArrivalAnnounced = true
            val preText = ArrivalSpeechPolicy.preArrivalText(arrivalSlot)
            mainHandler.post {
                if (isWalkingGuidance) callback.onWalkAnnouncement(preText)
                else callback.onStepVoiceAnnouncement(preText)
            }
        }
        // v6.0 P0-1: 핀+경로끝 2중 조건 + 감속/정차 2틱 확인(일반 15m·감속 / 집·회사 60m·정차)
        // v6.2: 반경 8m·정지 1.2m/s·1.5초 유지·정확도 가중, 데드밴드 고정 대신 raw 좌표로 핀 거리 계산.
        val remainingRouteM = lastFix?.let { f ->
            if (f.progressM >= 0.0) matcher.routeLengthM - f.progressM else Double.NaN
        } ?: Double.NaN
        val stepNearEnd = currentStepIndex >= steps.size - arrivalStepThreshold
        // v0.85 (ARRIVAL-EXIT-BOTH-APPS-01): 입구 좌표 = 경로의 마지막 점(목적지 건물 진입로 끝). 핀(건물 중심) 거리 대신
        //   입구까지 거리로 도착을 판정해 목적지 입구에 닿았을 때만 안내를 종료한다. 경로가 없으면 핀 좌표로 폴백.
        val routeEndWp = routeWaypoints.lastOrNull()
        val distToEntranceM = if (routeEndWp != null) {
            haversineM(rawLat, rawLng, routeEndWp.latitude, routeEndWp.longitude)
        } else distToDest
        val arrivalConfirmed = arrivalGate.onFix(
            distToPinM = distToDest,
            remainingRouteM = remainingRouteM,
            speedMps = speedNow.toDouble(),
            isHomeWork = arrivalSlot != null,
            stepNearEnd = stepNearEnd,
            // v6.1 N-01/N-02: 속도 미상(-1) 정지 판정은 위치 변화(≤2m), GPS 점프 틱 거부는 직전 fix 대비 이동량으로
            // v6.2: 데드밴드로 고정된 스냅 좌표 대신 raw 좌표를 넘긴다.
            posLat = rawLat,
            posLng = rawLng,
            accuracyM = (lastFix?.accuracyM ?: accuracy).toDouble(),
            timeMs = nowMs,
            pinOffRoadM = pinOffRoadM,
            distToEntranceM = distToEntranceM,
            // v6.3: 도보 전용 게이트(직선 25m·경로끝 70m·걷는 중 허용) + 역 30m 도착
            walking = isWalkingGuidance || travelMode == TravelMode.WALKING,
            isStation = ArrivalGatePolicy.looksLikeStation(destinationName)
        )
        if (arrivalConfirmed) {
            // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 확정 즉시 잠금 — 이후 어떤 위치 틱·경로 결과도 재탐색하지 않는다
            arrivalLocked = true
            isNavigating = false
            offRouteConsecutive = 0
            roadMismatchConsecutive = 0
            walkingSubNav = false
            resetTransitTracking()
            // v0.72 (V072-ARRIVE-01): 도착 안내는 여정당 정확히 한 번 — 위치 콜백 중복·정지 중 흔들림으로
            //   같은 도착이 다시 확정돼도 음성/배너를 반복하지 않는다.
            if (arrivalHandledForTrip) return
            arrivalHandledForTrip = true
            // v0.75 (ROUTE-LEARN-01): **실제 주행 완료** 기록을 자주 가는 길 학습에 누적한다(차량·여정당 1회).
            try {
                val done = lastRouteResult
                if (travelMode == TravelMode.DRIVING && done != null) {
                    FrequentRoutePrefs.get(context).record(
                        FrequentRouteStore.destKey(destLat, destLng),
                        FrequentRoutePolicy.roadNamesOf(done),
                        FrequentRoutePolicy.cellsOf(done.waypoints)
                    )
                }
            } catch (_: Exception) {}
            // v2.24 → v3.6: 도착하면 폰이 `도착하였습니다.`(집·회사는 `집에/회사에 도착하였습니다.`)를 읽은 뒤
            //        `안내를 종료합니다.`를 이어 읽는다(사용자가 중지·취소한 경우에는 `길안내를 마칩니다.`).
            val endText = guidanceVoice.onGuidanceEnded(arrival = true)
            val arrivalSpeech = ArrivalSpeechPolicy.arrivalText(arrivalSlot)
            mainHandler.post {
                callback.onArrivalSpeech(arrivalSpeech)
                callback.onArrived()
                if (endText != null) callback.onGuidanceAnnouncement(endText)
            }
            return
        }

        if (currentStepIndex < steps.size - 1) {
            val cur = steps.getOrNull(currentStepIndex)
            // 대중교통 승차 구간은 GPS 품질이 GOOD일 때만 다음 스텝(하차) 도달로 넘긴다.
            // 수신불량 fix로 하차역을 지나쳤다고 오판하지 않도록.
            val rideWithPoorGps = travelMode == TravelMode.TRANSIT && cur != null && isRideStep(cur) && !gpsGood
            // v3.4: 출발 직후 정지 상태에서는 스텝을 넘기지 않는다 — 정류장/역 도착 판정이 필요한 대중교통은 제외.
            val canAdvance = moving || travelMode == TravelMode.TRANSIT
            if (!rideWithPoorGps && canAdvance) {
                // v5.1: 백그라운드 경로 반영과 겹쳐도 인덱스 예외가 나지 않게 getOrNull 로 읽는다.
                val next = steps.getOrNull(currentStepIndex + 1) ?: return
                val distToNext = haversineM(posLat, posLng, next.locationLat, next.locationLng)
                var advanceOk = distToNext < stepAdvanceRadius(cur)
                val onRide = travelMode == TravelMode.TRANSIT && cur != null && isRideStep(cur)
                if (advanceOk && onRide && isWalkStep(next)) {
                    // v6.3 3④: 내릴 역 전환은 30m 안에서 45초 이상 머문(보행·정차) 확인 후에만
                    advanceOk = alightGuard.allow(distToNext, speedNow.toDouble(), nowMs)
                } else if (onRide) {
                    alightGuard.noteDistance(distToNext)
                }
                if (advanceOk) {
                    advanceStep()
                    return
                }
            }
            // v6.3 3④: 하차 스텝으로 넘어갔는데 계속 빠르게 이동 중이면(기차·버스) 승차 스텝으로 복귀(재탑승 복구)
            if (travelMode == TravelMode.TRANSIT && currentStepIndex > 0) {
                val curStep = steps.getOrNull(currentStepIndex)
                val prevStep = steps.getOrNull(currentStepIndex - 1)
                if (curStep != null && prevStep != null && isWalkStep(curStep) && isRideStep(prevStep)) {
                    val distToAlight = haversineM(posLat, posLng, curStep.locationLat, curStep.locationLng)
                    if (alightGuard.shouldReboard(distToAlight, speedNow.toDouble())) {
                        currentStepIndex--
                        resetTransitTracking(clearInfo = true)
                        refreshGuidanceMode()
                        Log.i(TAG, "하차 스텝에서 승차 스텝으로 재탑승 복구")
                        mainHandler.post { callback.onStepChanged(withTurnInfo(currentStepIndex)) }
                    }
                } else {
                    alightGuard.reset()
                }
            }
        }

        if (travelMode == TravelMode.TRANSIT) {
            // Transit routes follow fixed lines; do not reroute off the (sparse) station polyline.
            val step = steps.getOrNull(currentStepIndex)
            if (walkingSubNav || isWalkStep(step)) {
                // v3.7: 도보 대기 구간에서도 차량 속도·방향·실시간 도착이 맞으면 즉시 승차 스텝으로 전환한다.
                if (maybeAutoBoardTransit(posLat, posLng, speedNow.toDouble(), nowMs)) return
                updateWalkLegProgress(posLat, posLng)
                // v2.21: 대중교통 경로의 도보 구간도 같은 도보 음성 안내를 쓴다.
                updateWalkVoice(posLat, posLng, moving)
                // v3.5: 정류장/역 250m 안으로 걸어오면 실시간 도착을 미리 조회해 HUD에 기다린다.
                maybeFetchTransitArrival(posLat, posLng)
            } else if (step != null && isRideStep(step)) {
                if (gpsGood) {
                    // GPS 회복: 시간 추정 상태만 끄고(커서·안내 이력은 유지) GPS 기반 정류장 추적을 그대로 이어 간다.
                    timeBasedTransit = false
                    updateTransitProgress(posLat, posLng)
                }
                // GPS 수신불량 구간에서는 updateTimeBasedTransit() 틱이 시간 기반으로 추정한다.
                // v3.5: 정류장/역에 도착·대기 중이면 실시간 도착을 조회하고 한 번 음성으로 알린다.
                // v3.7: 승차 대기 중(첫 정류장을 지나기 전) 차량 속도가 잡히면 자동 승차로 확인한다.
                if (!maybeAutoBoardTransit(posLat, posLng, speedNow.toDouble(), nowMs)) {
                    maybeFetchTransitArrival(posLat, posLng)
                }
            }
            // v5.3 (#1): 도보 중·승차 대기 중 승차 배너(`🚏 시청앞 정류장 · 72번 버스 탑승`)
            updateTransitBoardText(posLat, posLng)
            return
        }

        // v2.21: 도보 안내 — 다음 회전까지 남은 거리로 음성 안내(직진 OO미터 / OO미터 후 회전 / 지금 회전).
        // v2.27: 차량 안내 — 방향전환이 있는 스텝만 딱 두 번(사전·시점) 읽는다.
        if (isWalkingGuidance) updateWalkVoice(posLat, posLng, moving) else updateStepVoice(posLat, posLng, moving)

        // v2.27: 경로 이탈은 **스냅 후 옆으로 벗어난 거리**(crossTrack)로 판단한다(예: 50m+).
        // 원시 좌표의 15~30m 오차로는 재탐색하지 않고, 스냅이 불가능할 때만 옛 기준을 쓴다.
        val fixNow = lastFix
        // v6.2 P1-02: 페리(도선) 항로에서는 이탈 시 재탐색하지 않는다(15초마다 480회 시도 방지).
        val offRoute = if (fixNow != null) fixNow.offRoute else nearestRouteDistance(posLat, posLng) > OFF_ROUTE_RADIUS_M
        // v0.71 (REROUTE-01): 이탈 판정 즉시 재탐색 — 최소 쿨다운(3초)만 두고, 정확도 나쁜 fix·비현실 속도는
        //   GPS 튀김으로 보고 건너뛴다(정확도 좋은 fix 는 첫 틱에 바로 재탐색).
        val speedMpsNow = (lastFix?.speedMps ?: lastSpeed)
        if (isFerryLeg()) {
            offRouteConsecutive = 0
        } else {
            offRouteConsecutive = com.rokid.hud.shared.guide.ReroutePolicy.nextConsecutive(
                offRoute, offRouteConsecutive, lastAccuracy, speedMpsNow
            )
            val now = System.currentTimeMillis()
            if (com.rokid.hud.shared.guide.ReroutePolicy.shouldReroute(
                    offRoute, offRouteConsecutive, lastAccuracy, speedMpsNow, now - lastRerouteTime
                ) && com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.allowReroute(arrivalLocked, isNavigating)
            ) {
                lastRerouteTime = now
                offRouteConsecutive = 0
                Log.i(TAG, "Off route (${(fixNow?.crossTrackM ?: nearestRouteDistance(posLat, posLng)).toInt()}m, acc=${lastAccuracy.toInt()}m), rerouting immediately...")
                mainHandler.post { if (!arrivalLocked) callback.onRerouting() }
                calculateRoute(posLat, posLng, destLat, destLng)
            }
        }
    }

    /**
     * v0.75 (REROUTE-HWY-01): HudStreamingService 가 매 GPS 틱마다 넘기는 **실제 도로 관측**으로
     * 경로이탈·도로 불일치를 판정하고 즉시 최적경로로 재탐색한다.
     *  - 국도 안내 중 고속도로 진입(병행 도로라 경로선 50m 안) → 첫 틱에 바로 재탐색
     *  - 경로선 50m 이탈·진행 방위 70° 이상 어긋남 → 모든 도로에서 즉시 재탐색
     *  - 출발점은 스냅 좌표가 아닌 **폰 GPS 현위치(raw)** 이고, 고속도로 진입 불일치면 진행 방향으로 25m 민다.
     */
    @Synchronized
    fun updateRoadObservation(
        actualHighway: Boolean,
        actualRoadName: String,
        speedKmh: Float,
        accuracyM: Float,
        headingDeg: Float,
        rampSignal: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) {
        try {
            // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 잠금·안내 중 아님 → 재탐색 금지
            if (!com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.allowReroute(arrivalLocked, isNavigating)) {
                roadMismatchConsecutive = 0
                return
            }
            if (travelMode == TravelMode.TRANSIT || isFerryLeg() || isWalkingGuidance) {
                roadMismatchConsecutive = 0
                return
            }
            val now = if (nowMs > 0L) nowMs else System.currentTimeMillis()
            roadSpeedSamples.addLast(now to speedKmh)
            while (roadSpeedSamples.isNotEmpty() && now - roadSpeedSamples.first().first > 10_000L) roadSpeedSamples.removeFirst()
            val avgKmh = if (roadSpeedSamples.isEmpty()) speedKmh else roadSpeedSamples.map { it.second }.average().toFloat()
            if (rampSignal) rampRecentAtMs = now
            val rampRecent = rampRecentAtMs > 0L && now - rampRecentAtMs <= com.rokid.hud.shared.guide.RerouteRoadPolicy.RAMP_MEMORY_MS
            val st = try { displayState() } catch (_: Exception) { null }
            val routeHighway = st?.roadClass?.isHighway == true
            val routeRoadName = st?.roadName.orEmpty()
            // 경로 접선(다음 안내 지점 방향) 과 GPS 진행 방위의 차이
            val tangentDeg: Float = try {
                val turn = currentGuidanceTurn(lastLat, lastLng)?.step
                val target = turn?.takeIf { it.locationLat != 0.0 || it.locationLng != 0.0 } ?: nextStep
                if (target != null && (target.locationLat != 0.0 || target.locationLng != 0.0))
                    bearingDeg(lastLat, lastLng, target.locationLat, target.locationLng).toFloat()
                else Float.NaN
            } catch (_: Exception) { Float.NaN }
            val headingDelta = if (tangentDeg.isFinite() && headingDeg.isFinite())
                com.rokid.hud.shared.guide.RerouteRoadPolicy.headingDelta(headingDeg, tangentDeg) else Float.NaN
            val crossTrack = lastFix?.crossTrackM ?: -1.0
            val obs = com.rokid.hud.shared.guide.RoadObservation(
                actualHighway = actualHighway,
                actualRoadName = actualRoadName,
                routeHighway = routeHighway,
                routeRoadName = routeRoadName,
                speedKmh = speedKmh,
                speedAvgKmh = avgKmh,
                accuracyM = accuracyM,
                headingDeltaDeg = headingDelta,
                rampRecent = rampRecent,
                crossTrackM = crossTrack,
                nowMs = now
            )
            lastRoadObservation = obs
            val pol = com.rokid.hud.shared.guide.RerouteRoadPolicy
            val mismatch = pol.isMismatch(obs)
            roadMismatchConsecutive = if (mismatch) roadMismatchConsecutive + 1 else 0
            if (pol.shouldReroute(obs, roadMismatchConsecutive, now - lastRerouteTime) &&
                com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.allowReroute(arrivalLocked, isNavigating)
            ) {
                lastRerouteTime = now
                roadMismatchConsecutive = 0
                // 출발점은 폰 GPS 현위치(raw) — 고속도로 진입 불일치면 진행 방향으로 조금 밀어 병행 국도 스냅을 피한다
                var startLat = lastLat
                var startLng = lastLng
                if (pol.isHighwayEntryMismatch(obs) && headingDeg.isFinite()) {
                    val (nLat, nLng) = pol.nudgeStartPoint(startLat, startLng, headingDeg)
                    startLat = nLat; startLng = nLng
                }
                val why = when {
                    pol.isHighwayEntryMismatch(obs) -> "고속도로 진입 불일치(경로=${routeRoadName.ifBlank { "일반도로" }} 실제=${actualRoadName.ifBlank { "고속도로" }} ${speedKmh.toInt()}km/h avg=${avgKmh.toInt()})"
                    pol.isHighwayExitMismatch(obs) -> "고속도로 이탈 불일치(${speedKmh.toInt()}km/h)"
                    pol.isHeadingMismatch(obs) -> "진행 방위 불일치(${headingDelta.toInt()}°)"
                    else -> "경로선 이탈(${crossTrack.toInt()}m)"
                }
                Log.i(TAG, "Road mismatch reroute — $why acc=${accuracyM.toInt()}m")
                mainHandler.post { callback.onRerouting() }
                calculateRoute(startLat, startLng, destLat, destLng)
            }
        } catch (e: Exception) {
            Log.w(TAG, "updateRoadObservation 실패: ${e.message}")
        }
    }

    /** v6.2 P1-02: 지금 스텝(또는 다음 스텝)이 페리·도선 구간인지 */
    private fun isFerryLeg(): Boolean {
        val cur = steps.getOrNull(currentStepIndex)
        val nxt = steps.getOrNull(currentStepIndex + 1)
        return listOfNotNull(cur, nxt).any {
            val t = it.transitType.uppercase()
            t == "FERRY" || t == "SHIP" ||
                it.instruction.contains("도선") || it.instruction.contains("페리") ||
                it.instruction.contains("항로") || it.instruction.contains("여객선") ||
                it.instruction.contains("카페리")
        }
    }

    /** 이동 수단·현재 스텝에 맞는 "다음 안내 지점 도달" 판정 반경. */
    private fun stepAdvanceRadius(step: NavigationStep?): Double {
        if (travelMode == TravelMode.WALKING) return WALK_STEP_ADVANCE_RADIUS_M
        if (step == null) return STEP_ADVANCE_RADIUS_M
        if (isWalkStep(step)) {
            // 도보 구간의 마지막 스텝 다음이 승차 스텝이면 정류장/역 35m 안에서 승차 구간으로 전환한다.
            val next = steps.getOrNull(currentStepIndex + 1)
            return if (next != null && isRideStep(next)) WALK_TO_TRANSIT_RADIUS_M else WALK_STEP_ADVANCE_RADIUS_M
        }
        if (isRideStep(step)) return TRANSIT_STEP_ADVANCE_RADIUS_M
        return STEP_ADVANCE_RADIUS_M
    }

    private fun advanceStep() {
        val prev = steps.getOrNull(currentStepIndex)
        currentStepIndex++
        val now = steps.getOrNull(currentStepIndex) ?: return
        val enteringWalkLeg = isWalkStep(now) && !isWalkStep(prev)
        resetTransitTracking(clearInfo = !isWalkStep(now))
        // 대중교통 승차 구간에 들어온 시각 기록 — GPS 음영 구간 시간 기반 진행 추정의 기준.
        if (isRideStep(now)) rideStartWallMs = System.currentTimeMillis()
        refreshGuidanceMode()
        Log.i(TAG, "Advanced to step $currentStepIndex: ${now.instruction}")
        val step = withTurnInfo(currentStepIndex)
        mainHandler.post { callback.onStepChanged(step) }
        if (isWalkStep(now)) {
            onWalkStepEntered(currentStepIndex, announce = enteringWalkLeg)
        } else if (travelMode == TravelMode.TRANSIT && isRideStep(now) && isWalkStep(prev)) {
            // v3.4: 도보로 승차 정류장/역에 도착 — "○○정류장에 도착했습니다. 72번 버스에 탑승하세요." (1회)
            announceBoarding(now)
        }
    }

    /** v3.4: 승차 정류장/역 도착 안내 — 몇 번 버스/어느 방면 지하철(열차)인지 함께 읽는다. */
    private fun announceBoarding(step: NavigationStep) {
        val text = TransitBoardingRules.arrivedText(step)
        if (text.isBlank()) return
        mainHandler.post { if (isNavigating) callback.onTransitProgress("", text) }
    }

    // ── v3.7: 대중교통 자동 승차 인식 ──────────────────────────────────────

    /** v3.7: 자동 승차 확인 TTS — 승차 기회당 1회. (`72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.`) */
    private fun announceAutoBoardingConfirmed(ride: NavigationStep) {
        val text = TransitAutoBoardingRules.confirmedText(ride)
        if (text.isBlank()) return
        mainHandler.post { if (isNavigating) callback.onTransitProgress("", text) }
    }

    /** 승차 정류장/역 좌표 — 승차 스텝 위치, 없으면 첫 경유 정류장. 모르면 null. */
    private fun rideBoardPoint(ride: NavigationStep): Pair<Double, Double>? {
        if (ride.locationLat != 0.0 || ride.locationLng != 0.0) return Pair(ride.locationLat, ride.locationLng)
        val first = ride.transitStops.firstOrNull() ?: return null
        if (first.lat == 0.0 && first.lon == 0.0) return null
        return Pair(first.lat, first.lon)
    }

    /** 승차 정류장/역에서 노선이 나아가는 방향(도) — 경유 정류장 첫 구간, 없으면 경로선에서 찾는다. 모르면 NaN. */
    private fun rideRouteBearing(ride: NavigationStep, stopLat: Double, stopLng: Double): Double {
        val stops = ride.transitStops
        if (stops.size >= 2) {
            val b = TransitAutoBoardingRules.bearingDeg(stops[0].lat, stops[0].lon, stops[1].lat, stops[1].lon)
            if (!b.isNaN()) return b
        }
        if (routeWaypoints.size >= 2) {
            var best = -1
            var bestD = Double.MAX_VALUE
            for (i in routeWaypoints.indices) {
                val d = haversineM(stopLat, stopLng, routeWaypoints[i].latitude, routeWaypoints[i].longitude)
                if (d < bestD) { bestD = d; best = i }
            }
            if (best >= 0) {
                val a = routeWaypoints[best]
                val nextWp = routeWaypoints.getOrNull(best + 1)
                val prevWp = routeWaypoints.getOrNull(best - 1)
                val b = when {
                    nextWp != null -> TransitAutoBoardingRules.bearingDeg(a.latitude, a.longitude, nextWp.latitude, nextWp.longitude)
                    prevWp != null -> TransitAutoBoardingRules.bearingDeg(prevWp.latitude, prevWp.longitude, a.latitude, a.longitude)
                    else -> Double.NaN
                }
                if (!b.isNaN()) return b
            }
        }
        return Double.NaN
    }

    /** 승차 기회 키 — 실시간 도착 조회 키(`ride:번호:노선:승차정류장`)와 같은 형식. */
    private fun transitArrivalKey(rideIdx: Int, ride: NavigationStep): String =
        "ride:$rideIdx:${ride.transitLine}:${ride.boardStop}"

    /**
     * v3.7: 대중교통 자동 승차 판정 — 승차 정류장/역 대기 구간(도보 스텝 → 승차 스텝 전환 직전 또는
     * 승차 스텝에 들어와 첫 정류장을 지나기 전)에서 GPS 속도·방향과 최근 실시간 도착 정보를 함께 보고,
     * 이미 탑승한 것으로 확인되면 도보 대기 스텝을 건너뛰고 즉시 승차 스텝으로 전환한다.
     *
     * @return true 면 이번 fix 에서 승차 스텝으로 전환했다(호출한 쪽은 도보 갱신을 건너뛴다).
     */
    private fun maybeAutoBoardTransit(posLat: Double, posLng: Double, speedMps: Double, nowMs: Long): Boolean {
        if (travelMode != TravelMode.TRANSIT || !isNavigating) return false
        val idx = currentStepIndex
        val cur = steps.getOrNull(idx) ?: return false
        val next = steps.getOrNull(idx + 1)
        val waitingAtWalk = isWalkStep(cur) && next != null && isRideStep(next)
        val onRideWaiting = isRideStep(cur) && transitCursor <= 0
        if (!waitingAtWalk && !onRideWaiting) return false
        val rideIdx = if (waitingAtWalk) idx + 1 else idx
        val ride = steps.getOrNull(rideIdx) ?: return false
        val rideKey = transitArrivalKey(rideIdx, ride)
        // 이미 탑승 확인한 승차 기회 — 확인 음성·상태 전환을 반복하지 않는다.
        if (boardedRideKey == rideKey) return false
        val stop = rideBoardPoint(ride) ?: return false
        val distToStop = haversineM(posLat, posLng, stop.first, stop.second)
        // 도보 스텝에서는 정류장/역 부근(300m 안)일 때만, 승차 스텝 대기 중에는 첫 정류장을 지나기 전까지 평가한다.
        val atBoardingPoint = onRideWaiting || distToStop <= TransitArrivalRules.AT_STOP_RADIUS_M
        if (!atBoardingPoint) return false
        val routeBearing = rideRouteBearing(ride, stop.first, stop.second)
        val progressM = if (routeBearing.isNaN()) Double.NaN
            else TransitAutoBoardingRules.alongRouteM(stop.first, stop.second, routeBearing, posLat, posLng)
        val info = lastTransitArrivalInfo
        val ageMs = if (lastTransitArrivalInfoMs > 0L) {
            (nowMs - lastTransitArrivalInfoMs).coerceAtLeast(0L)
        } else Long.MAX_VALUE
        val sample = AutoBoardingSample(
            atBoardingPoint = true,
            speedMps = speedMps,
            accuracyM = lastAccuracy,
            routeProgressM = progressM,
            realtimeImminent = TransitAutoBoardingRules.isRealtimeImminent(info, ageMs),
            realtimeVehicleMatches = TransitAutoBoardingRules.vehiclePositionMatches(info, distToStop, progressM)
        )
        if (!transitAutoBoarding.onFix(rideKey, sample)) return false
        Log.i(TAG, "대중교통 자동 승차 확인 — step $rideIdx ${ride.transitLine} (${ride.boardStop})")
        enterRideFromAutoBoarding(rideIdx, ride, posLat, posLng, nowMs)
        return true
    }

    /**
     * v3.7: 자동 승차 확인 — 도보 대기 스텝이 남아 있더라도 즉시 승차 스텝으로 전환하고,
     * 안경 아이콘(`bus`/`subway`)·남은 정류장 카운트다운·확인 TTS(1회)를 켠다.
     */
    private fun enterRideFromAutoBoarding(rideIdx: Int, ride: NavigationStep, lat: Double, lng: Double, nowMs: Long) {
        val wasWalking = isWalkStep(steps.getOrNull(currentStepIndex))
        currentStepIndex = rideIdx
        resetTransitTracking(clearInfo = true)
        // resetTransitTracking 이 키를 비우므로 전환 뒤 다시 표시한다 — 대기용 실시간 도착 글·중복 확인 방지.
        boardedRideKey = transitArrivalKey(rideIdx, ride)
        rideStartWallMs = nowMs
        refreshGuidanceMode()
        val step = withTurnInfo(rideIdx)
        mainHandler.post {
            if (!isNavigating) return@post
            callback.onStepChanged(step)
            // 승차 기회당 1회 확인 TTS — `GuidanceAudioPolicy` 의 `QUEUE_ADD` 로 앞 안내를 끊지 않고 이어 읽는다.
            val confirm = TransitAutoBoardingRules.confirmedText(ride)
            if (confirm.isNotBlank()) callback.onTransitProgress("", confirm)
        }
        // TransitStopVoice 정류장/역 전·후 카운트다운 안내를 즉시 활성화한다.
        updateTransitProgress(lat, lng)
        if (wasWalking) Log.i(TAG, "도보 대기 스텝을 건너뛰고 승차 스텝 $rideIdx 로 전환")
    }

    /**
     * v3.7: 대중교통 길안내 시작 단계 판단 — 첫 스텝이 도보여도 현재 GPS 위치·속도·정확도와
     * 첫 승차 정류장/역까지 거리를 보고 [TransitStartStage] 를 고른다.
     */
    private fun decideTransitStartStage(firstRideIdx: Int, refLat: Double, refLng: Double): TransitStartStage {
        val ride = steps.getOrNull(firstRideIdx) ?: return TransitStartStage.WALK
        val stop = rideBoardPoint(ride) ?: return TransitStartStage.WALK
        val hasFix = refLat != 0.0 || refLng != 0.0
        if (!hasFix) {
            return TransitStartStage.WALK
        }
        val dist = haversineM(refLat, refLng, stop.first, stop.second)
        val bearing = rideRouteBearing(ride, stop.first, stop.second)
        val progress = if (bearing.isNaN()) Double.NaN
            else TransitAutoBoardingRules.alongRouteM(stop.first, stop.second, bearing, refLat, refLng)
        val speed = if (lastSpeed >= 0f) lastSpeed.toDouble() else -1.0
        return TransitStartStagePolicy.decide(
            TransitStartSample(
                hasFix = true,
                distanceToBoardStopM = dist,
                speedMps = speed,
                accuracyM = lastAccuracy,
                routeProgressM = progress
            )
        )
    }

    /**
     * 스텝에 회전 지점의 대표 상점/건물과 차선 안내를 붙인다.
     * 캐시에 있으면 바로 붙이고, 없으면 백그라운드로 조회해 확인되는 대로 같은 스텝을 다시 통보한다.
     */
    private fun withTurnInfo(index: Int): NavigationStep {
        val step = steps.getOrNull(index) ?: return NavigationStep("", "", 0.0, 0.0, 0.0, 0.0)
        var info = turnPoints[index] ?: TurnLandmarkClient.cached(step.locationLat, step.locationLng)
        if (info != null) turnPoints[index] = info
        // v5.7: 차량 진행 방위에 맞춰 차선 좌우를 정렬한다(way 와 반대 방향이면 뒤집음).
        val headingNow = lastFix?.bearingDeg
        // v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): 이 회전을 지나간 뒤 진행 방위(진출 방위).
        //   좌표가 있는 랜드마크가 진출 방위의 역방향(|Δ| > 90°)이면 방면·방향 안내 후보에서 무조건 탈락시킨다.
        val outgoing = TurnLandmarkClient.outgoingBearing(steps, index)

        if (info == null && TurnLandmarkClient.isLaneStep(step) && turnPointRequested.add(index)) {
            val maneuver = step.maneuver
            val headingForLookup = headingNow ?: Double.NaN
            // v0.90 (#13 TURN-LANE-FETCH-THROTTLE-01): raw Thread 대신 단일 스레드 대기열([TurnLandmarkClient.requestLookup])
            //   — 조회는 하나씩 순차 실행되고 같은 좌표는 중복 조회하지 않는다.
            TurnLandmarkClient.requestLookup(
                context, step.locationLat, step.locationLng, maneuver, headingForLookup, outgoing
            ) { found ->
                if (!found.isEmpty && isNavigating) {
                    turnPoints[index] = found
                    val current = steps.getOrNull(index) ?: return@requestLookup
                    // v3.6: 직진 스텝은 차선 자료만 붙인다(상점·건물 이름은 회전 스텝에만).
                    // v0.83 (STRAIGHT-LANDMARK-01): 주요 직진 스텝도 랜드마크를 붙인다
                    val updateLandmark = TurnLandmarkClient.isTurnStep(current) || TurnLandmarkClient.isStraightLaneStep(current)
                    val osmLanes = found.lanesForHeading(lastFix?.bearingDeg ?: headingForLookup)
                    val mergedLanes = if (current.lanes.isEmpty()) osmLanes
                        else if (osmLanes.isEmpty()) current.lanes
                        else TurnLandmarkClient.mergeLaneAssist(osmLanes, current.lanes)
                    // v0.96 (#1): 진출 방위 역방향 랜드마크는 탈락 — 대신 경로 API 가 준 랜드마크를 유지한다
                    val guarded = found.directionLandmark(TurnLandmarkClient.outgoingBearing(steps, index))
                    val updated = current.copy(
                        landmark = if (updateLandmark) guarded.ifBlank { current.landmark } else current.landmark,
                        landmarkBearingDeg = if (updateLandmark && guarded.isNotBlank()) found.landmarkBearingDeg else current.landmarkBearingDeg,
                        lanes = mergedLanes
                    )
                    steps = steps.toMutableList().also { if (index < it.size) it[index] = updated }
                    mainHandler.post {
                        if (isNavigating && index == currentStepIndex) callback.onStepLandmark(updated)
                    }
                }
            }
        }

        if (info == null) return step
        val useLandmark = TurnLandmarkClient.isTurnStep(step) || TurnLandmarkClient.isStraightLaneStep(step)
        val guarded = info.directionLandmark(outgoing)
        return step.copy(
            landmark = if (useLandmark) guarded.ifBlank { step.landmark } else step.landmark,
            landmarkBearingDeg = if (useLandmark && guarded.isNotBlank()) info.landmarkBearingDeg else step.landmarkBearingDeg,
            lanes = if (step.lanes.isEmpty()) info.lanesForHeading(headingNow)
                else TurnLandmarkClient.mergeLaneAssist(info.lanesForHeading(headingNow), step.lanes)
        )
    }

    /**
     * v0.96 (#1): [index] 회전을 지나간 뒤 진행 방위(진출 방위, 도). 모르면 NaN.
     * 표지판·음성·안경 StepMessage 가 모두 같은 값으로 역방향 랜드마크를 거른다.
     */
    fun outgoingBearingAt(index: Int): Double = TurnLandmarkClient.outgoingBearing(steps, index)

    /**
     * v0.96 (#1): 방면·방향 안내에 써도 되는 랜드마크 — 좌표로 찾은 랜드마크([NavigationStep.landmarkBearingDeg])가
     * 진출 방위의 역방향(|Δ| > 90°)이면 빈 문자열을 돌려준다. 좌표를 모르는 랜드마크는 그대로 둔다.
     */
    fun directionSafeLandmark(step: NavigationStep?, index: Int): String {
        if (step == null || step.landmark.isBlank()) return ""
        val outgoing = outgoingBearingAt(index)
        return if (com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy.allowed(outgoing, step.landmarkBearingDeg)) step.landmark else ""
    }

    /** v0.96 (#1): 다음 회전(`nextStep`) 방면 안내용 랜드마크 — 역방향이면 빈 문자열. */
    fun nextDirectionSafeLandmark(): String = directionSafeLandmark(nextStep, currentStepIndex + 1)

    /** v6.0 R5-05: 경유지 좌표가 유한하고 한국 범위(33~39 / 124~132) 안인지. */
    private fun isValidWaypointCoord(lat: Double, lng: Double): Boolean =
        lat.isFinite() && lng.isFinite() && lat in 33.0..39.0 && lng in 124.0..132.0 &&
            !(lat == 0.0 && lng == 0.0)

    /**
     * v6.0 R5-01: 지나온 경유지를 자동 소거한다 — 재탐색 때 지나온 경유지로 되돌아가던 회귀 방지.
     * 경로선 위 누적 진행 거리(progress)가 경유지 위치보다 20m 이상 앞서면 통과로 본다.
     */
    private fun prunePassedWaypoints() {
        if (viaWaypoints.isEmpty()) return
        val fix = lastFix ?: return
        if (fix.progressM < 0.0) return
        val remaining = viaWaypoints.filter { wp ->
            val wpProg = matcher.snapper.progressOf(wp.latitude, wp.longitude)
            wpProg != null && wpProg > fix.progressM - 20.0
        }
        if (remaining.size != viaWaypoints.size) {
            viaWaypoints = remaining
            mainHandler.post { if (isNavigating) callback.onWaypointsChanged(remaining.size, "") }
        }
    }

    private fun calculateRoute(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double) {
        // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 잠금·안내 중 아님 → 경로 계산 자체를 하지 않는다
        if (!com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.allowReroute(arrivalLocked, isNavigating)) return
        if (isNavigating) isRerouting = true
        routeGen++
        val gen = routeGen
        val via = viaWaypoints
        Thread {
            try {
                // v3.6: 경로 방식(추천 도로 vs 자주 가는 경로)을 적용해 경로를 고른다.
                val choice = RoutingEngine.getRouteChoice(
                    context, fromLat, fromLng, toLat, toLng, travelMode, via,
                    frequentMode = frequentMode,
                    destinationKey = FrequentRouteStore.destKey(toLat, toLng)
                )
                if (gen != routeGen) return@Thread
                if (choice.notice.isNotBlank()) {
                    mainHandler.post { if (gen == routeGen) callback.onRoutePreferenceNotice(choice.notice) }
                }
                applyRouteCalculationResult(choice.result, gen, fromLat, fromLng)
            } catch (e: Exception) {
                Log.e(TAG, "Route calculation failed", e)
                // v6.0 R5-02: 늦게 실패한 옛 요청의 오류 콜백이 새 경로 화면을 닫지 않게 gen 검사
                mainHandler.post { if (gen == routeGen) callback.onNavigationError(e.message ?: "경로를 계산하지 못했습니다.") }
            }
        }.start()
    }

    /**
     * v2.22: 경유지 목록을 바꾸고, 안내 중이면 현재 위치에서 경로를 다시 계산한다.
     * @return 적용했으면 true(최대 [MaxWaypoints]곳을 넘으면 false)
     */
    fun setWaypoints(via: List<Waypoint>): Boolean {
        if (via.size > MaxWaypoints) return false
        // v6.0 R5-05: 경유지 좌표 검증(NaN·한국 밖·40m 내 중복 거부) + 비주행 모드에서 저장값을 바꾸지 않는다
        val valid = ArrayList<Waypoint>()
        for (w in via) {
            if (!isValidWaypointCoord(w.latitude, w.longitude)) return false
            if (valid.any { haversineM(it.latitude, it.longitude, w.latitude, w.longitude) <= 40.0 }) return false
            valid.add(w)
        }
        if (arrivalLocked) return false   // v0.80: 도착 확정 뒤 경유지 변경·재탐색 금지
        if (!isNavigating) { viaWaypoints = valid; return true }
        if (travelMode != TravelMode.DRIVING) return false
        viaWaypoints = valid
        val fromLat = if (lastLat != 0.0 || lastLng != 0.0) lastLat else routeWaypoints.firstOrNull()?.latitude ?: 0.0
        val fromLng = if (lastLat != 0.0 || lastLng != 0.0) lastLng else routeWaypoints.firstOrNull()?.longitude ?: 0.0
        if (fromLat == 0.0 && fromLng == 0.0) return true
        mainHandler.post { callback.onRerouting() }
        calculateRoute(fromLat, fromLng, destLat, destLng)
        return true
    }

    /** 계산되었거나 사용자가 고른 경로를 내비게이션 상태에 반영하고 콜백으로 알린다 (백그라운드 스레드에서 호출). */
    private fun applyRouteCalculationResult(result0: RouteResult, gen: Int, fromLat: Double, fromLng: Double) {
        isRerouting = false
        if (gen != routeGen) return
        // v0.72 (V072-ARRIVE-01): 도착으로 안내가 끝난 뒤(재탐색 응답이 늦게 도착) 새 경로를 덮어쓰지 않는다
        // v0.80 (ARRIVAL-NO-REROUTE-EXIT-01): 도착 잠금이 걸렸으면 늦게 온 경로 결과도 버린다
        if (!com.rokid.hud.shared.guide.ArrivalNoReroutePolicy.allowRouteResult(arrivalLocked, isNavigating)) return
        var result = result0
        // 대중교통 경로의 맨 앞에 도보 구간이 없어도 첫 승차 정류장/역이 30m 넘게 떨어져 있으면
        // 현재 위치 → 첫 승차 정류장 도보 구간을 끼워 넣어 출발부터 자동 도보 안내가 돌게 한다.
        prependInitialWalkStep(result, fromLat, fromLng)?.let { result = it }
        // v0.72 (V072-MANEUVER): 우측 미니맵이 그리는 경로선상 거의 직진인 대각선(slight) 안내는 직진으로 정규화
        try {
            val normalized = TurnGeometryPolicy.normalizeSlightSteps(result.steps, result.waypoints)
            if (normalized !== result.steps) result = result.copy(steps = normalized)
        } catch (_: Exception) {}
        routeWaypoints = result.waypoints
        lastRouteResult = result
        // v6.2: 도로 중심선 끝(경로 마지막 점)에서 목적지 핀까지 오프도로 거리 — 도착 반경 계산용
        pinOffRoadM = result.waypoints.lastOrNull()?.let {
            haversineM(it.latitude, it.longitude, destLat, destLng)
        } ?: 0.0
        steps = result.steps
        currentStepIndex = 0
        walkFetchInFlight = false
        resetTransitTracking()
        turnPoints.clear()
        turnPointRequested.clear()
        // v2.27: 경로가 새로 계산되면 거리 구간 발화 이력을 비워 새 경로의 스텝부터 다시 안내한다.
        // v5.7: 재탐색 직후 같은 (instruction, maneuver) 스텝이 다시 나오면 직전 스텝에서 이미 읽은 단계는 이관한다.
        val carryInstruction = lastVoiceInstruction
        val carryManeuver = lastVoiceManeuver
        val carryKeys = stepVoice.spokenKeys()
        stepVoice.reset()
        laneVoice.reset()
        confusingLaneAnnounced.clear()
        if (StepVoiceCarry.canCarry(carryKeys) && carryInstruction.isNotBlank()) {
            val sameIdx = StepVoiceCarry.findSameStep(result.steps, carryInstruction, carryManeuver)
            if (sameIdx >= 0) stepVoice.markSpoken(sameIdx, *carryKeys.toTypedArray())
        }
        resetGuidanceTurn()
        // v3.6: 경로 재계산(재탐색·경유지)은 출발이 아니다 — 이동 검증 상태는 그대로 둔다.
        // (새 출발에서만 startNavigation/startNavigationWithResult 가 게이트를 초기화한다.)
        // v2.27: GPS 맵 매칭도 새 경로선으로 다시 시작한다(이전 경로 위로 스냅하지 않게).
        lastFix = null
        matcher.setRoute(result.waypoints)
        // 회전 지점 랜드마크·차선 정보를 미리 받아 두면 스텝이 바뀔 때 바로 안내할 수 있다.
        TurnLandmarkClient.prefetch(context, result.steps)

        mainHandler.post {
            if (gen != routeGen) return@post
            refreshGuidanceMode()
            val nowMs = System.currentTimeMillis()
            val refLat = if (lastLat != 0.0 || lastLng != 0.0) lastLat else fromLat
            val refLng = if (lastLat != 0.0 || lastLng != 0.0) lastLng else fromLng
            val hasRefFix = refLat != 0.0 || refLng != 0.0
            // v3.7: 대중교통 시작 단계 자동 판단 — 첫 스텝이 도보여도 무조건 도보 안내부터 시작하지 않는다.
            //       위치·속도·정확도·첫 승차 정류장/역까지 거리를 보고 도보/도착·대기/이미 승차 중을 고른다.
            var startStage: TransitStartStage? = null
            val firstRideIdx = if (travelMode == TravelMode.TRANSIT) steps.indexOfFirst { isRideStep(it) } else -1
            val initialWalkBeforeRide = firstRideIdx > 0 && (0 until firstRideIdx).all { isWalkStep(steps[it]) }
            if (travelMode == TravelMode.TRANSIT && firstRideIdx >= 0 && (firstRideIdx == 0 || initialWalkBeforeRide)) {
                val stage = decideTransitStartStage(firstRideIdx, refLat, refLng)
                startStage = stage
                if (stage != TransitStartStage.WALK) {
                    // 도보 스텝을 건너뛰고 첫 승차 스텝으로 바로 시작한다.
                    currentStepIndex = firstRideIdx
                    resetTransitTracking()
                    refreshGuidanceMode()
                    rideStartWallMs = nowMs
                    // 이미 승차 중으로 시작하면 승차 기회 키를 잠가 대기용 실시간 도착 글·중복 확인을 막는다.
                    if (stage == TransitStartStage.ALREADY_RIDING) {
                        boardedRideKey = transitArrivalKey(firstRideIdx, steps[firstRideIdx])
                    }
                    Log.i(TAG, "대중교통 시작 단계 $stage — 도보 스텝 건너뛰고 승차 스텝 $firstRideIdx 로 시작")
                }
            }
            // 첫 스텝부터 승차 구간이면 승차 시작 시각을 지금으로 잡는다.
            if (steps.isNotEmpty() && isRideStep(steps[currentStepIndex]) && rideStartWallMs <= 0L) {
                rideStartWallMs = nowMs
            }
            // 대중교통 경로가 첫 승차 정류장/역으로 가는 도보로 시작하면 즉시 도보 안내 모드로 들어간다.
            val startedWithWalk = if (startStage == null || startStage == TransitStartStage.WALK) {
                beginInitialWalkGuidance()
            } else false
            // v2.23: 실제 안내가 시작되는 순간(경로 확보) 한 번만 "길안내를 시작하겠습니다."를 읽는다.
            //        경로 재계산·경유지 추가·대중교통 경로 변경은 안내 중이므로 다시 읽지 않는다.
            if (isNavigating && steps.isNotEmpty()) {
                guidanceVoice.onGuidanceStarted()?.let { start ->
                    // v6.8 (C-4/C-5): 도보는 인도·횡단보도 우선(무단횡단 안내 금지), 자전거는 자전거도로 우선 안내를 시작 멘트에 붙인다.
                    val suffix = when {
                        travelMode == TravelMode.WALKING -> " " + WalkSafetyPolicy.WALKING_START_NOTICE
                        travelMode == TravelMode.BICYCLE -> " " + WalkSafetyPolicy.BICYCLE_START_NOTICE
                        else -> ""
                    }
                    callback.onGuidanceAnnouncement(start + suffix)
                }
            }
            // v3.6: 경로 요약은 이 세션의 첫 경로 결과에서만 1회 허용한다.
            routeSummaryGate.onRouteCalculated()
            callback.onRouteCalculated(result)
            if (steps.isNotEmpty()) {
                val idx = currentStepIndex
                callback.onStepChanged(withTurnInfo(idx))
                val cur = steps.getOrNull(idx)
                if (travelMode == TravelMode.TRANSIT && cur != null && isRideStep(cur)) {
                    // v3.4: 이미 승차 정류장/역에 있어 도보 구간 없이 승차 구간으로 시작하는 경우
                    // v3.7:   이미 승차 중이면 탑승 확인 안내, 정류장 도착·대기면 승차 안내를 읽고
                    //         남은 정류장 카운트다운·실시간 도착 조회를 바로 시작한다.
                    if (startStage == TransitStartStage.ALREADY_RIDING) {
                        announceAutoBoardingConfirmed(cur)
                    } else {
                        announceBoarding(cur)
                        if (hasRefFix) {
                            updateTransitProgress(refLat, refLng)
                            maybeFetchTransitArrival(refLat, refLng)
                        }
                    }
                    if (startStage == TransitStartStage.ALREADY_RIDING && hasRefFix) {
                        updateTransitProgress(refLat, refLng)
                    }
                } else if (startedWithWalk || isWalkStep(cur)) {
                    // v0.90 (#8): onWalkStepEntered 가 진입 안내 + 도보 시작 안내를 **한 문장으로 합쳐** 보낸다(중복 호출 제거)
                    onWalkStepEntered(idx, announce = true)
                }
            }
        }
    }

    /**
     * 대중교통 경로에 최초 도보 구간이 없는데 첫 승차 정류장/역이 현재 위치에서 30m 넘게 떨어져 있으면
     * "현재 위치 → 첫 승차 정류장" 도보 스텝을 경로 맨 앞에 넣는다(원본 경로는 건드리지 않고 복사본을 돌려준다).
     */
    private fun prependInitialWalkStep(result: RouteResult, fromLat: Double, fromLng: Double): RouteResult? {
        if (travelMode != TravelMode.TRANSIT) return null
        val original = result.steps
        if (original.isEmpty() || isWalkStep(original[0])) return null
        if (fromLat == 0.0 && fromLng == 0.0) return null
        val firstRide = original.firstOrNull { isRideStep(it) } ?: return null
        val boardLat = firstRide.locationLat
        val boardLng = firstRide.locationLng
        if (boardLat == 0.0 && boardLng == 0.0) return null
        val dist = haversineM(fromLat, fromLng, boardLat, boardLng)
        if (dist < WALK_PREPEND_MIN_DISTANCE_M) return null
        val boardName = cleanStopName(firstRide.boardStop).ifBlank { "첫 승차 정류장" }
        val walk = NavigationStep(
            instruction = "도보로 ${formatDistShort(dist)} 이동해 $boardName 승차",
            maneuver = "depart",
            distance = dist,
            duration = dist / 1.3,
            locationLat = fromLat,
            locationLng = fromLng,
            transitType = "WALK",
            walkEndLat = boardLat,
            walkEndLng = boardLng
        )
        val newSteps = ArrayList<NavigationStep>(original.size + 1)
        newSteps.add(walk)
        newSteps.addAll(original)
        val newWps = ArrayList<Waypoint>(result.waypoints.size + 1)
        val firstWp = result.waypoints.firstOrNull()
        if (firstWp != null && haversineM(fromLat, fromLng, firstWp.latitude, firstWp.longitude) > 40.0) {
            newWps.add(Waypoint(fromLat, fromLng))
        }
        newWps.addAll(result.waypoints)
        Log.i(TAG, "최초 도보 구간 없음 → 현재 위치에서 첫 승차 정류장($boardName)까지 도보 ${dist.roundToInt()}m 스텝 추가")
        return result.copy(
            waypoints = newWps,
            steps = newSteps,
            totalDistance = result.totalDistance + dist,
            totalDuration = result.totalDuration + dist / 1.3,
            summaryPoints = SummaryBuilder.build(newSteps, TravelMode.TRANSIT)
        )
    }

    /**
     * 대중교통 경로의 첫 스텝이 도보(첫 승차 정류장/역까지 걷기)이면, 30초 쿨다운을 기다리지 않고
     * 곧바로 도보 안내 모드로 전환하고 보행자 경로를 조회해 턴바이턴 도보 안내를 시작한다.
     * @return 도보 안내 모드로 들어갔는지
     */
    private fun beginInitialWalkGuidance(): Boolean {
        if (travelMode != TravelMode.TRANSIT) return false
        val step = steps.getOrNull(0) ?: return false
        if (!isWalkStep(step)) return false
        val target = walkTarget(0)
        val hasFix = lastLat != 0.0 || lastLng != 0.0
        val remaining = if (target != null && hasFix) {
            haversineM(lastLat, lastLng, target.first, target.second)
        } else step.distance
        walkingSubNav = true
        Log.i(TAG, "출발 도보 안내 시작 — 첫 승차 정류장까지 ${remaining.roundToInt()}m")
        if (target != null && remaining >= WALK_INITIAL_MIN_DISTANCE_M) {
            val fromLat = if (hasFix) lastLat else step.locationLat
            val fromLng = if (hasFix) lastLng else step.locationLng
            if (fromLat != 0.0 || fromLng != 0.0) {
                requestWalkRouteExpansion(0, fromLat, fromLng, target.first, target.second, force = true)
            }
        }
        return true
    }

    fun getDistanceToNextStep(lat: Double, lng: Double): Double {
        if (!isNavigating || steps.isEmpty()) return -1.0
        // v2.24: 차량은 지금 안내 중인 **회전 지점**까지의 거리를 준다(스텝이 150m 전에 넘어가도
        //        회전을 지날 때까지 같은 지점을 가리키므로 화면·음성·교차로 집중 지도가 일치한다).
        if (travelMode == TravelMode.DRIVING) {
            currentGuidanceTurn(lat, lng)?.let { return it.distanceM }
        }
        // v5.1: steps 가 백그라운드에서 통째로 바뀌는 순간에도 IndexOutOfBounds 가 나지 않게 스냅샷·getOrNull 사용.
        val stepList = steps
        val idx = StepIndexGuard.nextIndexOrNull(currentStepIndex, stepList.size) ?: return -1.0
        val step = stepList.getOrNull(idx) ?: return -1.0
        return haversineM(lat, lng, step.locationLat, step.locationLng)
    }

    /**
     * 안경 상태 메시지·폰 화면에 넣을 다음 안내 지점까지 거리.
     * 대중교통 승차 구간을 시간 기반으로 추정 중이면 남은 승차 거리 추정값을 돌려준다.
     */
    fun getDisplayDistanceToNextStep(lat: Double, lng: Double): Double {
        // v6.2 A1: (0,0)·해외 좌표로 (0,0)→서울 14,023km 같은 거리오류가 나오지 않게
        if (!MapDefaultCenterPolicy.isInKorea(lat, lng)) return -1.0
        if (timeBasedTransit) timeBasedRemainingDistanceM()?.let { return it }
        return getDistanceToNextStep(lat, lng)
    }

    /**
     * v3.0: 도착까지 남은 예상 시간(분) — 안경 하단 3분할 HUD 왼쪽의 `🚗 HH:MM` 도착 예정 시각에 쓴다.
     * 계산 규칙은 [EtaEstimator] 순수 함수 한 곳에 모아 단위 테스트한다. 안내 중이 아니면 -1.
     */
    fun remainingEtaMinutes(): Int {
        if (!isNavigating || steps.isEmpty()) return -1
        val stepList = steps
        val idx = StepIndexGuard.indexOrNull(currentStepIndex, stepList.size) ?: return -1
        val toNext = if (idx + 1 < stepList.size) {
            haversineM(lastLat, lastLng, stepList[idx + 1].locationLat, stepList[idx + 1].locationLng)
        } else 0.0
        val spans = stepList.map { EtaEstimator.StepSpan(it.distance, it.duration) }
        val avgSpeed = when {
            isWalkingGuidance -> 1.3
            travelMode == TravelMode.TRANSIT -> 8.3
            else -> 11.1
        }
        return EtaEstimator.remainingEtaMinutes(spans, idx, toNext, avgSpeed)
    }

    /** 시간 기반 대중교통 추정 중일 때 남은 승차 거리(m) 추정값. 추정 중이 아니면 null. */
    fun timeBasedRemainingDistanceM(): Double? {
        if (!timeBasedTransit || !isNavigating) return null
        val step = steps.getOrNull(currentStepIndex) ?: return null
        if (!isRideStep(step)) return null
        val durationSec = effectiveTransitDurationSec(step)
        val elapsedSec = ((System.currentTimeMillis() - rideStartWallMs).coerceAtLeast(0L)) / 1000.0
        val fraction = (elapsedSec / durationSec).coerceIn(0.0, 1.0)
        val stops = step.transitStops
        if (stops.size >= 2) {
            val segCount = stops.size - 1
            val pos = fraction * segCount
            val i = pos.toInt().coerceIn(0, segCount - 1)
            val within = pos - i
            var remaining = haversineM(stops[i].lat, stops[i].lon, stops[i + 1].lat, stops[i + 1].lon) * (1.0 - within)
            for (k in i + 1 until segCount) {
                remaining += haversineM(stops[k].lat, stops[k].lon, stops[k + 1].lat, stops[k + 1].lon)
            }
            return remaining.coerceAtLeast(0.0)
        }
        return (step.distance * (1.0 - fraction)).coerceAtLeast(0.0)
    }

    // ── 대중교통 시간 기반 진행 추정 (GPS 음영 구간) ────────────────────────

    /**
     * 대중교통 승차 구간에서 GPS 품질이 NONE/POOR일 때 경과 시간(elapsed / step.duration)으로
     * 경유 정류장·역 진행과 하차 임박을 추정해 HUD·TTS를 갱신한다.
     * HudStreamingService의 1초 ticker와 5초 상태 재전송에서 호출된다.
     * @return 표시 정보가 바뀌었으면 true (호출한 쪽에서 상태를 바로 브로드캐스트)
     */
    fun updateTimeBasedTransit(gpsGood: Boolean, nowWallMs: Long = System.currentTimeMillis()): Boolean {
        if (!isNavigating || travelMode != TravelMode.TRANSIT) {
            timeBasedTransit = false
            return false
        }
        val rideIdx = currentStepIndex
        val step = steps.getOrNull(rideIdx)
        if (step == null || !isRideStep(step) || walkingSubNav) {
            timeBasedTransit = false
            return false
        }
        if (gpsGood) {
            // GPS가 회복되면 GPS 기반 정류장 추적에 그대로 넘긴다(커서·안내 이력 유지).
            timeBasedTransit = false
            return false
        }
        if (rideStartWallMs <= 0L) rideStartWallMs = nowWallMs
        val elapsedSec = ((nowWallMs - rideStartWallMs).coerceAtLeast(0L)) / 1000.0
        val durationSec = effectiveTransitDurationSec(step)
        timeBasedTransit = true
        return if (step.transitStops.size >= 2) {
            updateTimeBasedStops(rideIdx, step, elapsedSec, durationSec)
        } else {
            updateTimeBasedApprox(rideIdx, step, elapsedSec, durationSec)
        }
    }

    /** 승차 구간 소요 시간(초) — 응답에 없으면 거리/정거장 수로 보수적으로 추정한다. */
    private fun effectiveTransitDurationSec(step: NavigationStep): Double {
        if (step.duration > 1.0) return step.duration
        if (step.distance > 50.0) return (step.distance / 8.0).coerceAtLeast(60.0)
        val segs = (step.transitStops.size - 1).takeIf { it > 0 }
            ?: step.stopCount.takeIf { it > 0 }
            ?: 1
        return segs * 120.0
    }

    private fun updateTimeBasedStops(rideIdx: Int, step: NavigationStep, elapsedSec: Double, durationSec: Double): Boolean {
        val stops = step.transitStops
        val alightIndex = stops.size - 1
        val segSec = durationSec / alightIndex.coerceAtLeast(1)
        val secToAlight = (durationSec - elapsedSec).coerceAtLeast(0.0)

        if (transitCursor < 0) {
            transitCursor = 0
            // 승차역은 승차 스텝 안내에서 이미 말했으므로 중복 안내하지 않는다.
            transitAnnounced.add(0)
        }

        // 경과 시간으로 현재 정류장 추정 (뒤로 되돌아가지 않는다 — GPS 커서와 공유).
        var est = floor(elapsedSec / segSec).toInt().coerceIn(0, alightIndex)
        if (est >= alightIndex || secToAlight <= TRANSIT_ARRIVE_LEAD_SEC) est = alightIndex
        val oldCursor = transitCursor
        if (est > transitCursor) transitCursor = est

        val cursor = transitCursor.coerceIn(0, alightIndex)
        val stopsLeft = (alightIndex - cursor).coerceAtLeast(0)
        // v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 슬라이딩 타임라인 자료 갱신
        updateTransitStopsInfo(stops, cursor, alightIndex)
        val timeIntoSeg = elapsedSec - cursor * segSec
        val dwellSec = (segSec * 0.4).coerceIn(5.0, TRANSIT_STOP_DWELL_MAX_SEC)
        val atStop = cursor >= alightIndex || timeIntoSeg <= dwellSec
        val remainingSec = (durationSec - elapsedSec).coerceAtLeast(0.0)
        val info = buildTimeBasedTransitInfo(rideIdx, step, cursor, stopsLeft, atStop, remainingSec)

        // v3.1 전·후 안내 — 시간추정에서도 정류장마다 접근(남은 시간 45초 전)과 통과(한 칸 전진)를 읽는다.
        val approach = cursor + 1
        val secToNextStop = if (approach <= alightIndex) approach * segSec - elapsedSec else Double.NaN
        val alightSuffix = if (approach == alightIndex) {
            nextAfterRide(rideIdx)?.let { spokenNextAfterRide(it) }.orEmpty()
        } else ""
        val announcement = transitVoice.onTick(
            previousCursor = oldCursor,
            cursor = cursor,
            alightIndex = alightIndex,
            stopNames = stops.map { it.name },
            unit = TransitStopVoiceRules.unit(isSubway(step)),
            nextStopEtaSec = secToNextStop,
            alightSuffix = alightSuffix
        )
        // v0.90 (#8): 하차 안내에서 하차 후 문구를 실제로 읽었으면 기억해 둔다(도보 진입 때 중복 방지)
        if (announcement != null && alightSuffix.isNotBlank() && announcement.contains(alightSuffix)) {
            lastAlightSpokenSuffix = alightSuffix
            lastAlightSpokenAtMs = System.currentTimeMillis()
        }
        return emitTransitProgress(info, announcement, info != lastTransitInfo || info != transitStopInfo)
    }

    private fun updateTimeBasedApprox(rideIdx: Int, step: NavigationStep, elapsedSec: Double, durationSec: Double): Boolean {
        val unit = if (isSubway(step)) "역" else "정거장"
        val alightName = displayStopName(cleanStopName(step.alightStop).ifBlank { "하차 $unit" })
        val next = nextAfterRide(rideIdx)
        val guide = next?.let { alightGuide(it) }.orEmpty()
        val remainingSec = (durationSec - elapsedSec).coerceAtLeast(0.0)
        val arrived = remainingSec <= TRANSIT_ARRIVE_LEAD_SEC || elapsedSec >= durationSec
        val info = buildString {
            append("시간추정 · ")
            if (arrived) {
                append(alightName).append(" 하차 임박")
                if (guide.isNotBlank()) append(" · ").append(guide)
            } else {
                val mins = ((remainingSec + 59.0) / 60.0).toInt().coerceAtLeast(1)
                append(alightName).append(" 하차 예정(약 ").append(mins).append("분)")
            }
        }
        if (arrived && transitAnnounced.add(-1)) {
            val nextSpoken = next?.let { spokenNextAfterRide(it) }.orEmpty()
            val announcement = TransitStopVoiceRules.alightText(unit, alightName, nextSpoken)
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, announcement) }
            return true
        }
        if (info != lastTransitInfo || info != transitStopInfo) {
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, null) }
            return true
        }
        return false
    }

    /** 시간 기반 추정 HUD 한 줄 — v3.1 부로 음성은 전·후 안내 정책이 만들고, 이 폼은 표시·변경 여부만 본다. */
    private fun emitTransitProgress(info: String, announcement: String?, changed: Boolean): Boolean {
        if (announcement != null) {
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, announcement) }
            return true
        }
        if (changed) {
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, null) }
            return true
        }
        return false
    }

    /**
     * 시간 기반 HUD 문구 예:
     *  "시간추정 · 강남역 → 교대역 · 하차까지 2정거장(약 4분)"
     *  "시간추정 · 교대역 하차 임박 · 하차 후 환승 · 도보 240m → 72번 버스"
     */
    private fun buildTimeBasedTransitInfo(
        rideIdx: Int,
        step: NavigationStep,
        cursor: Int,
        stopsLeft: Int,
        atStop: Boolean,
        remainingSec: Double
    ): String {
        val stops = step.transitStops
        val alightIndex = stops.size - 1
        val alightName = displayStopName(stops.last().name)
        val next = nextAfterRide(rideIdx)
        val guide = next?.let { alightGuide(it) }.orEmpty()
        if (stopsLeft <= 0) {
            return buildString {
                append("시간추정 · ").append(alightName).append(" 하차 임박")
                if (guide.isNotBlank()) append(" · ").append(guide)
            }
        }
        if (stopsLeft == 1 && next != null) {
            // 하차 1정거장 전 — 기존 GPS 안내와 같은 하차·환승 문구를 시간추정 표시로 붙인다.
            return "시간추정 · " + buildTransitInfo(rideIdx, step, cursor, stopsLeft, atStop)
        }
        val curName = displayStopName(stops[cursor.coerceIn(0, alightIndex)].name)
        val unit = TransitStopVoiceRules.unit(isSubway(step))
        val curLabel = TransitStopVoiceRules.label(unit, curName)
        val alightLabel = TransitStopVoiceRules.label(unit, alightName)
        val mins = ((remainingSec + 59.0) / 60.0).toInt().coerceAtLeast(1)
        return "시간추정 · 현재 $curLabel · 하차할 ${alightLabel}까지 ${stopsLeft}정거장 남음(약 ${mins}분)"
    }

    // ── 대중교통 정류장 추적 ──────────────────────────────────────────────

    private fun isWalkStep(step: NavigationStep?): Boolean =
        step != null && step.transitType.equals("WALK", true)

    private fun isRideStep(step: NavigationStep): Boolean {
        val t = step.transitType.uppercase()
        return t.isNotEmpty() && t != "WALK" && t != "CAR"
    }

    private fun isSubway(step: NavigationStep): Boolean =
        step.transitType.uppercase().let { it == "SUBWAY" || it == "RAIL" || it == "TRAIN" }

    /** 현재 스텝 기준으로 도보 내비 스타일 여부를 갱신한다. */
    private fun refreshGuidanceMode() {
        walkingSubNav = travelMode == TravelMode.TRANSIT && isWalkStep(steps.getOrNull(currentStepIndex))
    }

    private fun resetTransitTracking(clearInfo: Boolean = true) {
        transitCursor = -1
        transitAnnounced.clear()
        transitVoice.reset()
        lastTransitInfo = ""
        alightAlertText = ""
        rideStartWallMs = 0L
        timeBasedTransit = false
        // v3.5: 실시간 도착 조회·발화·HUD 글 상태도 초기화한다.
        transitArrivalFetchGen++
        transitArrivalFetchKey = ""
        transitArrivalLastFetchMs = 0L
        transitArrivalFetchPhase = TransitArrivalRules.Phase.NONE
        transitArrivalDisplayedFor = ""
        // v3.7: 자동 승차 판정·실시간 도착 구조화 정보·승차 확인 키도 함께 끊는다.
        transitAutoBoarding.reset()
        lastTransitArrivalInfo = null
        lastTransitArrivalInfoMs = 0L
        boardedRideKey = ""
        val hadArrival = transitArrivalText.isNotEmpty()
        transitArrivalText = ""
        if (hadArrival && isNavigating) {
            mainHandler.post { if (isNavigating) callback.onTransitArrival("", null) }
        }
        if (clearInfo && transitStopInfo.isNotEmpty()) {
            transitStopInfo = ""
            mainHandler.post { callback.onTransitProgress("", null) }
        }
        transitStopsInfo = ""
        // v5.3: 승차 배너도 초기화
        transitBoardText = ""
    }

    /**
     * v3.5: 정류장/역 **접근·도착·대기** 시 공공데이터(TAGO 버스 / 서울 지하철)로 실제 실시간 도착을 조회한다.
     *
     * - 결과는 [transitArrivalText] 에 담겨 안경 3분할 HUD 한 줄(`72번 · 3분 후 도착` / `1호선 인천행 · 2분 후`)이 된다.
     * - 정류장/역에 **도착·대기**(AT_STOP) 중이면 그 승차 기회(승차 스텝)에 **한 번만** 음성으로 알린다
     *   (`TransitArrivalVoiceTracker` — 중복 발화 방지, 앞 안내는 TTS `QUEUE_ADD` 로 이어 읽는다).
     * - 조회는 20초 간격으로 다시 해 남은 시간(3분 → 2분)을 갱신하고, 승차 정류장을 지나면 글을 내린다.
     * - 키가 없거나 조회에 실패하면 아무것도 바꾸지 않고 조용히 지나간다(예정 시각 안내는 그대로).
     */
    private fun maybeFetchTransitArrival(lat: Double, lng: Double) {
        if (travelMode != TravelMode.TRANSIT || !isNavigating) return
        val idx = currentStepIndex
        val cur = steps.getOrNull(idx) ?: return
        val onRide = isRideStep(cur)
        val next = steps.getOrNull(idx + 1)
        val nextIsRide = next != null && isRideStep(next)
        val rideStep = if (onRide) cur else if (nextIsRide) next else return
        val rideIdx = if (onRide) idx else idx + 1
        val hasStopCoords = rideStep.locationLat != 0.0 || rideStep.locationLng != 0.0
        val stopLat: Double
        val stopLng: Double
        if (hasStopCoords) {
            stopLat = rideStep.locationLat
            stopLng = rideStep.locationLng
        } else {
            val firstStop = rideStep.transitStops.firstOrNull() ?: return
            stopLat = firstStop.lat
            stopLng = firstStop.lon
        }
        val dist = haversineM(lat, lng, stopLat, stopLng)
        val phase = TransitArrivalRules.phaseFor(onRide, nextIsRide, dist, if (onRide) transitCursor else -1)
        val key = transitArrivalKey(rideIdx, rideStep)
        // v3.7: 이미 탄 것으로 확인된 승차 기회면 대기용 실시간 도착 글을 다시 띄우지 않는다.
        if (boardedRideKey == key) {
            lastTransitArrivalInfo = null
            lastTransitArrivalInfoMs = 0L
            if (transitArrivalText.isNotEmpty()) {
                transitArrivalText = ""
                mainHandler.post { if (isNavigating) callback.onTransitArrival("", null) }
            }
            return
        }
        if (phase == TransitArrivalRules.Phase.NONE) {
            // 승차 정류장/역을 지났으면 도착 안내 글을 내린다.
            if (onRide && transitCursor >= 1 && transitArrivalText.isNotEmpty()) {
                transitArrivalText = ""
                mainHandler.post { if (isNavigating) callback.onTransitArrival("", null) }
            } else if (transitArrivalText.isNotEmpty()) {
                // v0.91 (#5): 도착·대기(AT_STOP) 밖으로 나가면 미리 뗜 글을 지운다(승차 전 도보노상 노출 금지).
                transitArrivalText = ""
                mainHandler.post { if (isNavigating) callback.onTransitArrival("", null) }
            }
            lastTransitArrivalInfo = null
            lastTransitArrivalInfoMs = 0L
            transitArrivalDisplayedFor = ""
            return
        }
        // v0.91 (#5 TRANSIT-REALTIME-ARRIVAL-3PATH-01): 표시는 AT_STOP(정류장·역에 도착·대기, 환승 대기 포함)에서만.
        // APPROACH(250m 전)는 사전 조회로 캐시만 준비한다.
        val showNow = TransitArrivalRules.displaysAt(phase)
        if (!showNow && transitArrivalText.isNotEmpty()) {
            transitArrivalText = ""
            transitArrivalDisplayedFor = ""
            mainHandler.post { if (isNavigating) callback.onTransitArrival("", null) }
        }
        val now = System.currentTimeMillis()
        if (key != transitArrivalFetchKey) {
            transitArrivalFetchKey = key
            transitArrivalLastFetchMs = 0L
            transitArrivalFetchPhase = TransitArrivalRules.Phase.NONE
            lastTransitArrivalInfo = null
            lastTransitArrivalInfoMs = 0L
        }
        // 접근 → 도착으로 넘어가면 바로 다시 조회해 도착 직후 안내가 늦지 않게 한다.
        if (phase != transitArrivalFetchPhase) {
            transitArrivalFetchPhase = phase
            transitArrivalLastFetchMs = 0L
            // v0.91 (#5): AT_STOP 으로 넘어가는 순간, 미리 받아 둔 캐시가 있으면 즉시 보여 준다.
            if (phase == TransitArrivalRules.Phase.AT_STOP && lastTransitArrivalInfo != null && boardedRideKey != key) {
                val cached = lastTransitArrivalInfo!!
                val hudCached = TransitArrivalRules.hudText(cached, System.currentTimeMillis())
                if (transitArrivalText != hudCached) {
                    transitArrivalText = hudCached
                    transitArrivalDisplayedFor = key
                    val speakCached = if (transitArrivalVoice.markSpoken(key)) {
                        TransitArrivalRules.speechText(cached, System.currentTimeMillis())
                    } else null
                    mainHandler.post { if (isNavigating) callback.onTransitArrival(hudCached, speakCached) }
                }
            }
        }
        if (!TransitArrivalRules.shouldRefresh(transitArrivalLastFetchMs, now)) return
        transitArrivalLastFetchMs = now
        val gen = ++transitArrivalFetchGen
        val boardStop = rideStep.boardStop.ifBlank { TransitBoardingRules.boardStopName(rideStep) }
        val line = rideStep.transitLine
        val suggestedDir = TransitBoardingRules.directionName(rideStep)
        val subway = TransitBoardingRules.isSubway(rideStep)
        Thread {
            val info0 = try {
                val keys = RouteApiSettings.load(context)
                when {
                    subway -> {
                        // v0.91 (#5): 서울 실시간 → (미보유·실패·지원 밖) TAGO 지하철 시간표 폴백
                        val seoul = if (keys.hasSeoulSubway)
                            PublicTransitArrivalClient.subwayArrivalInfo(boardStop, line, keys.seoulSubwayKey, suggestedDir)
                        else null
                        seoul ?: if (keys.hasDataGoKr)
                            PublicTransitArrivalClient.subwayArrivalInfoTago(boardStop, line, keys.dataGoKrKey, suggestedDir)
                        else null
                    }
                    keys.hasDataGoKr -> PublicTransitArrivalClient.busArrivalInfo(stopLat, stopLng, line, keys.dataGoKrKey)
                    else -> null
                }
            } catch (e: Exception) {
                Log.w(TAG, "실시간 도착 조회 실패: ${e.message}")
                null
            }
            if (gen != transitArrivalFetchGen || !isNavigating) return@Thread
            if (info0 == null) {
                // v0.91 (#5): 조회 실패·키 미입력을 무음으로 넘기지 않는다 — AT_STOP 에서 한 번만 안내.
                if (showNow && transitArrivalDisplayedFor != "$key|none") {
                    mainHandler.post {
                        if (!isNavigating || gen != transitArrivalFetchGen) return@post
                        val phaseNow = transitArrivalFetchPhase
                        if (!TransitArrivalRules.displaysAt(phaseNow)) return@post
                        transitArrivalDisplayedFor = "$key|none"
                        val txt = TransitArrivalRules.unavailableText(if (subway) "subway" else "bus")
                        transitArrivalText = txt
                        callback.onTransitArrival(txt, null)
                    }
                }
                return@Thread
            }
            // 지하철 방면은 경로 API 가 준 방면(ODsay way·Google headsign·TMAP way)을 우선한다.
            val info = if (TransitArrivalRules.isSubway(info0)) {
                info0.copy(direction = suggestedDir.ifBlank { info0.direction },
                    line = if (info0.line.isBlank()) line else info0.line)
            } else info0
            // v0.91 (#5): HUD·음성에 HH:MM 예정 시각 포함 — `72번 · 3분 후 (12:55)` / `1호선 인천 방향 · 2분 후 (12:54)`
            val hudNow = System.currentTimeMillis()
            val hud = TransitArrivalRules.hudText(info, hudNow)
            val speak = if (phase == TransitArrivalRules.Phase.AT_STOP && transitArrivalVoice.markSpoken(key)) {
                TransitArrivalRules.speechText(info, hudNow)
            } else null
            mainHandler.post {
                if (!isNavigating || gen != transitArrivalFetchGen) return@post
                // v0.91 (#5): 조회 중 단계가 바뀌어 AT_STOP 이 아니게 됐으면 표시하지 않고 캐시만 남긴다.
                lastTransitArrivalInfo = info
                lastTransitArrivalInfoMs = System.currentTimeMillis()
                if (!TransitArrivalRules.displaysAt(transitArrivalFetchPhase)) return@post
                transitArrivalText = hud
                transitArrivalDisplayedFor = key
                // v3.7: 자동 승차 임박 판정에 쓸 구조화 실시간 도착 정보를 기억한다.
                callback.onTransitArrival(hud, speak)
            }
        }.start()
    }

    /**
     * GPS 위치로 승차 구간 안의 현재 정류장/역을 판정한다.
     * - 반경 150m 안에 들어온 정류장을 "이번 정류장"으로 삼고 커서를 전진시킨다(뒤로 가지 않음).
     * - v3.1: 정류장마다 **두 번** 음성 안내한다 — 다음 정류장 300m 전(접근)과 지난 직후(통과).
     *   같은 정류장의 전/후 안내는 [TransitStopVoiceTracker]가 정류장 번호로 정확히 한 번씩만 내보낸다.
     * - 하차 정류장에 가까워지면 `이번 정류장 ○○에서 하차하세요.` + 다음 환승/도보 안내를 함께 읽는다.
     */
    private fun updateTransitProgress(lat: Double, lng: Double) {
        val rideIdx = currentStepIndex
        val step = steps.getOrNull(rideIdx)
        if (step == null || !isRideStep(step)) {
            if (transitStopInfo.isNotEmpty() || lastTransitInfo.isNotEmpty()) resetTransitTracking()
            return
        }
        if (step.transitStops.size < 2) {
            updateTransitProgressApprox(rideIdx, step, lat, lng)
            return
        }
        val stops = step.transitStops
        val alightIndex = stops.size - 1

        if (transitCursor < 0) {
            transitCursor = 0
            // 승차역은 승차 스텝 안내에서 이미 말했으므로 중복 안내하지 않는다.
            transitAnnounced.add(0)
            minDistToNextStop = Double.MAX_VALUE
        }
        val oldCursor = transitCursor

        // v3.1 정류장 통과 판정 — 다음 정류장 150m 안에 붙었다가 60m 넘게 멀어지면 "지나갔다"로 본다.
        // (건너뛰기 규칙은 두 정류장의 중간에서 커서를 넘겨 실제 통과보다 늦다. 통과 안내는 이 판정을 우선한다.)
        val nextBefore = transitCursor + 1
        if (nextBefore <= alightIndex) {
            val distNext = haversineM(lat, lng, stops[nextBefore].lat, stops[nextBefore].lon)
            if (distNext <= TRANSIT_STOP_RADIUS_M) {
                if (distNext < minDistToNextStop) minDistToNextStop = distNext
            } else if (TransitStopVoiceRules.isStopPassed(distNext, minDistToNextStop)) {
                transitCursor = nextBefore
                minDistToNextStop = Double.MAX_VALUE
            }
        }

        // 지나온 정류장 건너뛰기: 가까이 있을 때 다음 정류장이 더 가까우면 커서를 전진.
        // (GPS가 정류장 반경 안을 한 번도 지나지 못한 경우의 대체 판정)
        while (transitCursor < alightIndex) {
            val dCur = haversineM(lat, lng, stops[transitCursor].lat, stops[transitCursor].lon)
            if (dCur > TRANSIT_SKIP_MAX_DISTANCE_M) break
            val dNext = haversineM(lat, lng, stops[transitCursor + 1].lat, stops[transitCursor + 1].lon)
            if (dNext >= dCur) break
            transitCursor++
            minDistToNextStop = Double.MAX_VALUE
        }

        val current = stops[transitCursor]
        // v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 슬라이딩 타임라인 자료 갱신
        updateTransitStopsInfo(stops, transitCursor, alightIndex)
        val distToCurrent = haversineM(lat, lng, current.lat, current.lon)
        val atStop = distToCurrent <= TRANSIT_STOP_RADIUS_M
        val stopsLeft = (alightIndex - transitCursor).coerceAtLeast(0)

        val info = buildTransitInfo(rideIdx, step, transitCursor, stopsLeft, atStop)
        // v6.3 지시 9: 내릴 역 직전(한 정거장 전부터) — 안경 테두리 깜박임 + “내리세요” 표시
        alightAlertText = SubwayHudPolicy.alightAlert(isSubway(step), stopsLeft, displayStopName(stops.last().name))

        // v3.1 전·후 안내 — 통과 안내가 나간 틱에서는 접근 안내를 겹쳐 읽지 않는다(다음 틱에 읽는다).
        val approach = transitCursor + 1
        val approachDist = if (approach <= alightIndex) {
            haversineM(lat, lng, stops[approach].lat, stops[approach].lon)
        } else Double.NaN
        val alightSuffix = if (approach == alightIndex) {
            nextAfterRide(rideIdx)?.let { spokenNextAfterRide(it) }.orEmpty()
        } else ""
        val announcement = transitVoice.onTick(
            previousCursor = oldCursor,
            cursor = transitCursor,
            alightIndex = alightIndex,
            stopNames = stops.map { it.name },
            unit = TransitStopVoiceRules.unit(isSubway(step)),
            nextStopDistanceM = approachDist,
            alightSuffix = alightSuffix
        )
        // v0.90 (#8): 하차 안내에서 하차 후 문구를 실제로 읽었으면 기억해 둔다(도보 진입 때 중복 방지)
        if (announcement != null && alightSuffix.isNotBlank() && announcement.contains(alightSuffix)) {
            lastAlightSpokenSuffix = alightSuffix
            lastAlightSpokenAtMs = System.currentTimeMillis()
        }

        if (announcement != null || info != lastTransitInfo) {
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, announcement) }
        }
    }

    /**
     * 경유 정류장 목록이 없는 승차 구간(일부 Google/TMAP 응답)용 근사 추적.
     * 다음 스텝(하차 후 도보 시작점 = 하차역)의 좌표를 하차역으로 보고 150m 안에서 하차 안내를 한다.
     */
    private fun updateTransitProgressApprox(rideIdx: Int, step: NavigationStep, lat: Double, lng: Double) {
        val nextStep = steps.getOrNull(rideIdx + 1)
        val alightLat = nextStep?.locationLat ?: 0.0
        val alightLng = nextStep?.locationLng ?: 0.0
        if ((alightLat == 0.0 && alightLng == 0.0) || nextStep == null) {
            if (transitStopInfo.isNotEmpty() || lastTransitInfo.isNotEmpty()) resetTransitTracking()
            return
        }
        val dist = haversineM(lat, lng, alightLat, alightLng)
        val atStop = dist <= TRANSIT_STOP_RADIUS_M
        val unit = TransitStopVoiceRules.unit(isSubway(step))
        val alightName = displayStopName(cleanStopName(step.alightStop).ifBlank { "하차 $unit" })
        val alightLabel = TransitStopVoiceRules.label(unit, alightName)
        val next = nextAfterRide(rideIdx)
        val guide = next?.let { alightGuide(it) }.orEmpty()
        val info = if (atStop) {
            if (guide.isNotBlank()) "현재 $alightLabel · $guide" else "현재 $alightLabel · 여기서 하차"
        } else {
            val base = "이동 중 · 하차할 $alightLabel 예정"
            if (guide.isNotBlank()) "$base · $guide" else base
        }
        if (atStop && transitAnnounced.add(-1)) {
            val nextSpoken = next?.let { spokenNextAfterRide(it) }.orEmpty()
            val spokenAlight = cleanStopName(step.alightStop).ifBlank { "하차 $unit" }
            val announcement = TransitStopVoiceRules.alightText(unit, spokenAlight, nextSpoken)
            lastTransitInfo = info
            transitStopInfo = info
            alightAlertText = SubwayHudPolicy.alightAlert(isSubway(step), 0, alightName)
            mainHandler.post { callback.onTransitProgress(info, announcement) }
            return
        }
        if (info != lastTransitInfo) {
            lastTransitInfo = info
            transitStopInfo = info
            mainHandler.post { callback.onTransitProgress(info, null) }
        }
    }

    private fun buildTransitInfo(rideIdx: Int, step: NavigationStep, index: Int, stopsLeft: Int, atStop: Boolean): String {
        val stops = step.transitStops
        val unit = TransitStopVoiceRules.unit(isSubway(step))
        val name = displayStopName(stops[index].name)
        val alightName = displayStopName(stops.last().name)
        val head = "현재 ${TransitStopVoiceRules.label(unit, name)}"
        val alightLabel = TransitStopVoiceRules.label(unit, alightName)
        val next = nextAfterRide(rideIdx)
        if (stopsLeft <= 0) {
            // 하차역 도착(또는 직전): 하차 + 환승·도보 안내를 한 줄에 함께 보여 준다.
            val guide = next?.let { alightGuide(it) }.orEmpty()
            return buildString {
                append(head).append(if (atStop) " · 여기서 하차" else " · 다음 ${unit}: $alightName")
                if (guide.isNotBlank()) append(" · ").append(guide)
            }
        }
        if (stopsLeft == 1) {
            if (atStop && next != null) {
                return "$head · 다음 $alightLabel 하차 · ${alightGuide(next, includeAlightPrefix = false)}"
            }
            return "$head · 1정거장 남음 · 다음 ${alightLabel}에서 내리세요"
        }
        // v5.3 (#1): 정거장/역을 지날 때마다 현재 정류장명 + 남은 정거장 수(`3정거장 남음`)
        return "$head · 하차할 ${alightLabel}까지 ${stopsLeft}정거장 남음"
    }


    /** 승차 스텝 다음에 오는 도보 + (환승 승차 또는 목적지) 정보 */
    private data class NextAfterRide(
        val isTransfer: Boolean,
        val walkDistanceM: Double,
        val label: String
    )

    private fun nextAfterRide(rideIdx: Int): NextAfterRide? {
        var j = rideIdx + 1
        if (j >= steps.size) return null
        var walkDist = 0.0
        while (j < steps.size && isWalkStep(steps[j])) {
            walkDist += steps[j].distance.coerceAtLeast(0.0)
            j++
        }
        val after = steps.getOrNull(j) ?: return NextAfterRide(false, walkDist, "목적지")
        if (isRideStep(after)) return NextAfterRide(true, walkDist, rideLabel(after))
        return NextAfterRide(false, walkDist, "목적지")
    }

    /** 하차 후 안내 문구: "하차 후 환승 · 도보 240m → 72번 버스" / "하차 후 도보 320m → 목적지" */
    private fun alightGuide(n: NextAfterRide, includeAlightPrefix: Boolean = true): String = buildString {
        if (includeAlightPrefix) append("하차 후 ")
        if (n.walkDistanceM >= 1.0) {
            if (n.isTransfer) append("환승 · ")
            append("도보 ").append(formatDistShort(n.walkDistanceM)).append(" → ").append(n.label)
        } else {
            if (n.isTransfer) append("환승 → ").append(n.label) else append(n.label)
        }
    }

    /** TTS용 하차 후 안내: "도보 240미터 이동해 72번 버스 승차입니다." */
    private fun spokenNextAfterRide(n: NextAfterRide): String {
        return if (n.isTransfer) {
            if (n.walkDistanceM >= 1.0) "도보 ${formatDistSpoken(n.walkDistanceM)} 이동해 ${n.label} 승차입니다."
            else "${n.label}로 환승하세요."
        } else {
            if (n.walkDistanceM >= 1.0) "도보 ${formatDistSpoken(n.walkDistanceM)} 이동하면 목적지입니다."
            else "잠시 후 목적지입니다."
        }
    }

    /** 다음 승차 노선 이름 (예: "2호선", "72번 버스", "지하철") */
    private fun rideLabel(step: NavigationStep): String = SummaryBuilder.rideLabel(step)

    private fun formatDistShort(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.1fkm", m / 1000.0) else "${m.roundToInt()}m"

    private fun formatDistSpoken(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.1f킬로미터", m / 1000.0) else "${m.roundToInt()}미터"

    /** 버스 정류장 이름의 부가 정보("역삼역.역삼동", "강남역(중)")를 잘라 표시를 짧게 만든다. */
    private fun cleanStopName(raw: String): String = TransitStopVoiceRules.cleanName(raw)

    private fun displayStopName(raw: String): String {
        val s = cleanStopName(raw)
        return if (s.length > 12) s.take(11) + "…" else s
    }

    // ── 대중교통 도보 구간: 자동 도보 내비 ──────────────────────────────────

    /**
     * 도보 스텝이 현재 스텝이 됐을 때: HUD 안내 줄 설정 + 구간 진입 안내 음성.
     *
     * v0.90 (#8 TRANSIT-TRANSFER-VOICE-MERGE-01):
     *  - 하차 안내에서 이미 읽은 "도보 OO미터 이동해 …승차입니다" 문구는 도보 스텝 진입 때 **다시 읽지 않는다**.
     *  - 환승 도보 진입 안내와 "도보 안내를 시작합니다…" 가 연달아 `QUEUE_FLUSH` 되어 앞 문장이 끊기던 문제 —
     *    두 문장을 **한 문장으로 합쳐 1회**만 보낸다.
     */
    private fun onWalkStepEntered(index: Int, announce: Boolean) {
        val step = steps.getOrNull(index) ?: return
        if (!isWalkStep(step)) return
        val info = walkStatusInfo(index, step)
        val entryAnn = if (announce) buildWalkEntryAnnouncement(index, step) else null
        val nowMs = System.currentTimeMillis()
        val dupAlight = entryAnn != null && entryAnn == lastAlightSpokenSuffix &&
            nowMs - lastAlightSpokenAtMs in 0..ALIGHT_SUFFIX_MERGE_WINDOW_MS
        val entryText = if (entryAnn != null && !dupAlight) entryAnn else null
        val legStart = if (announce) prepareWalkLegStart() else null
        val merged = listOfNotNull(entryText, legStart?.first).joinToString(" ").trim()
        val ann = if (merged.isNotEmpty()) merged else null
        if (info != transitStopInfo || ann != null) {
            transitStopInfo = info
            lastTransitInfo = info
            mainHandler.post { callback.onTransitProgress(info, ann) }
        }
        // 합쳐 보낸 뒤에는 도보 시작 안내를 따로 발행하지 않는다(QUEUE_FLUSH 2연타 방지) — 같은 문장을 다시 읽지 않게 표시만 해 둔다.
        if (announce) legStart?.second?.invoke()
    }



    // ── v2.21: 도보 음성 안내 문장 고르기 ──────────────────────────────────

    /**
     * 도보 구간을 시작할 때 한 번 — "도보 안내를 시작합니다. 직진 80미터 후 우회전입니다".
     * 길게 걷기 시작하는 순간이라, 앞으로 갈 회전까지 거리를 함께 알려 준다.
     */
    /**
     * v0.90 (#8): 도보 시작 안내 문장과 "읽음 표시" 동작을 만들어 돌려준다(발행은 호출부가 합친 문장으로 1회).
     * @return (문장, prime 동작) — 도보 안내 중이 아니거나 다음 스텝이 없으면 null
     */
    private fun prepareWalkLegStart(): Pair<String, () -> Unit>? {
        if (!isWalkingGuidance) return null
        val next = nextStep ?: return null
        val dist = if (lastLat != 0.0 || lastLng != 0.0) {
            haversineM(lastLat, lastLng, next.locationLat, next.locationLng)
        } else next.distance
        val text = WalkVoiceRules.legStartText(next.maneuver, dist, next.landmark, useImperialForVoice, next.instruction)
        return text to {
            walkVoice.reset()
            // 방금 읽은 거리를 다시 읽지 않도록(“직진 200미터 후 우회전” 바로 뒤에 “직진 200미터 가세요”) 미리 표시한다.
            walkVoice.primeLegStart(next.maneuver, dist, useImperialForVoice, currentStepIndex, next.instruction)
        }
    }

    /**
     * 위치가 갱신될 때마다 다음 회전까지 남은 거리로 도보 음성 안내를 고른다.
     * 같은 스텝·같은 단계(120m / 50m / 18m / 100m 단위 곧은 길)는 [WalkVoiceAnnouncer] 가 한 번만 내보낸다.
     */
    /**
     * v2.24: 지금 안내해야 할 **회전 지점(교차로)**.
     *
     * 스텝은 회전 **150m 전**에 미리 넘어가므로([STEP_ADVANCE_RADIUS_M]), 넘어간 뒤에도 그 회전점을
     * 아직 지나지 않았으면 계속 그 회전을 가리킨다. 그래야 사전·시점 음성 안내가 사라지지 않고,
     * 안경의 교차로 집중 지도·화살표 회전도 교차로를 지날 때까지 유지된다.
     *
     * v2.27: 거리는 **경로선을 따라** 잰다([GpsMapMatcher]) — GPS 오차·정차 흔들림으로 1초마다
     * 거리가 튀지 않고, 화면·음성·안내 거리가 같은 값을 쓴다.
     *
     * @return 회전 지점 번호·스텝·남은 거리. 없으면 null.
     */
    fun currentGuidanceTurn(lat: Double, lng: Double): GuidanceTurn? {
        if (!isNavigating || steps.isEmpty()) return null
        val pos = matchedLatLng() ?: Pair(lat, lng)
        val idx = turnTracker.select(
            currentStepIndex = currentStepIndex,
            stepCount = steps.size,
            hasPoint = { i ->
                val s = steps.getOrNull(i)
                s != null && (s.locationLat != 0.0 || s.locationLng != 0.0)
            },
            distanceAt = { i ->
                val s = steps[i]
                val straight = haversineM(pos.first, pos.second, s.locationLat, s.locationLng)
                alongRouteDistanceTo(s.locationLat, s.locationLng, straight)
            },
            // v0.77 (TURN-SPEED-LOOKAHEAD-01): 경로 진행거리 기준 부호 있는 거리 — 회전점을 막 지나면 즉시 통과
            signedDistanceAt = { i ->
                val s = steps[i]
                val straight = haversineM(pos.first, pos.second, s.locationLat, s.locationLng)
                alongRouteSignedDistanceTo(s.locationLat, s.locationLng, straight)
            }
        ) ?: return null
        val step = steps.getOrNull(idx) ?: return null
        val straight = haversineM(pos.first, pos.second, step.locationLat, step.locationLng)
        // v0.95 (#1): 현재 안내 회전이 이미 지나갔으면 passed=true · 남은 거리는 0으로 고정
        val signed = alongRouteSignedDistanceTo(step.locationLat, step.locationLng, straight)
        val distM = if (signed.isFinite()) signed.coerceAtLeast(0.0) else straight
        return GuidanceTurn(idx, step, distM, passed = signed.isFinite() && signed < -1.5)
    }

    /** v2.27: 매칭된 현재 위치(없으면 null). */
    private fun matchedLatLng(): Pair<Double, Double>? =
        lastFix?.let { Pair(it.lat, it.lng) }

    /**
     * 회전 지점까지 **경로선을 따라** 잰 거리(음수는 0으로 고정). 이미 지나간 판정은 [GuidanceTurn.passed] 가 따로 가진다.
     * v0.95 (#1): 예전에는 지난 항목(d<0)을 양수 직선거리로 폴백해서 호출부 필터를 죽였다 — 이제 부호를 보존한다.
     */
    private fun alongRouteDistanceTo(turnLat: Double, turnLng: Double, straightM: Double): Double {
        val signed = alongRouteSignedDistanceTo(turnLat, turnLng, straightM)
        return if (signed.isFinite()) signed.coerceAtLeast(0.0) else straightM
    }

    /**
     * v0.77 (TURN-SPEED-LOOKAHEAD-01): 회전 지점까지의 **부호 있는** 경로 진행거리(m) — 지나면 음수.
     * 경로선·진행거리를 모르면 NaN(호출부는 부호 판정을 건너뛴다).
     */
    private fun alongRouteSignedDistanceTo(turnLat: Double, turnLng: Double, straightM: Double): Double {
        val fix = lastFix ?: return Double.NaN
        if (fix.progressM < 0.0 || !matcher.snapper.hasRoute()) return Double.NaN
        // v0.90 (S2-N03): 재방문 좌표에서 지나온 outbound progress 가 아니라 앞쪽 방문을 고른다
        val turnProgress = matcher.snapper.progressOfAhead(turnLat, turnLng, fix.progressM) ?: return Double.NaN
        return turnProgress - fix.progressM
    }

    /**
     * v0.77 (CLEAR-DEPART-TEXT-01): 0번 출발 스텝을 실제로 벗어날 만큼 이동했는지.
     * 이동 게이트([GpsMovementGate])가 출발을 확인하면 true — 폰은 이때 `turnCleared` 를 실어 `출발 — …` 글자를 지운다.
     */
    fun isDepartStepCleared(): Boolean {
        if (!isNavigating) return false
        if (travelMode != TravelMode.DRIVING) return false
        val cur = steps.getOrNull(currentStepIndex) ?: return false
        if (!com.rokid.hud.shared.guide.TurnLookaheadPolicy.isDepartStep(cur.instruction, cur.maneuver)) return false
        return movementGate.hasMoved
    }

    /**
     * v0.77 (TURN-SPEED-LOOKAHEAD-01): 지금 스텝이 안내 중인 회전이 아닐 때, 앞서 다가오는 다음 회전(안내문·방향·거리).
     * 안경은 이 거리가 속도별 탄력 거리 안에 들어오면 글씨·화살표를 함께 그 회전으로 바꿔 보여 준다.
     */
    fun turnAhead(lat: Double, lng: Double): GuidanceTurn? {
        if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return null
        val cur = currentGuidanceTurn(lat, lng) ?: return null
        if (cur.passed) return null
        if (cur.index == currentStepIndex) return null
        if (!cur.distanceM.isFinite() || cur.distanceM < 0.0) return null
        return cur
    }

    /** v2.27: 차량 단계별 음성 안내 — 방향전환마다 사전 안내·시점 안내 두 번만 말한다. */
    /** v0.91 (#1): 진입 사전 안내 거리 — 고속도로면 1km, 일반도로·도시고속은 500m. */
    private fun highwayEntryAdvanceRangeM(roadClass: RoadClass): Double =
        if (roadClass.isHighway) V53HighwayGuidancePolicy.ADVANCE_M_HIGHWAY else V53HighwayGuidancePolicy.ADVANCE_M_GENERAL

    private fun updateStepVoice(lat: Double, lng: Double, moving: Boolean) {
        if (!isNavigating) return
        // v3.6: 출발 후 실제 도로 이동이 검증되기 전(정지·주차장 저속)에는 어떤 회전·직진 안내도 발화하지 않는다.
        if (!moving) return
        val turn = currentGuidanceTurn(lat, lng) ?: return
        val index = turn.index
        val target = turn.step
        val dist = turn.distanceM
        // v3.6: 출발 지점 반경에서 저속·방위 불안정하면 유턴 안내를 절대 하지 않는다(별도 U-turn 출발 게이트).
        val speedNow = lastFix?.speedMps ?: lastSpeed
        val distFromStart = if (startAnchorLat != 0.0 || startAnchorLng != 0.0) {
            haversineM(startAnchorLat, startAnchorLng, lat, lng)
        } else 0.0
        if (departureUturnGuard.shouldBlock(
                isUturn = isUturnManeuver(target.maneuver),
                distanceFromStartM = distFromStart,
                speedMps = speedNow,
                departed = moving
            )
        ) return
        val roadClass = currentRoadClass
        // v2.28: 지하차도 진입·옆길은 직진 스텝(turnType 119·123)으로 와도 두 번 안내한다.
        val entry = entryGuidanceFor(target, index, dist, lat, lng)

        // v0.92 (#2 CONFUSING-ROAD-STACKED-SIGN-AND-VOICE-01): 헷갈리는 연속 기동(IC 출구 → 바로 좌·우회전 등)
        //   다음 스텝과의 간격이 CHAIN_MAX_GAP_M(300m) 안이면 문장 끝에 `이어서 좌회전입니다.` 를 붙인다.
        val nextCue = run {
            val ns = steps.getOrNull(index + 1) ?: return@run ""
            if (ns.locationLat == 0.0 && ns.locationLng == 0.0) return@run ""
            if (target.locationLat == 0.0 && target.locationLng == 0.0) return@run ""
            val gap = haversineM(target.locationLat, target.locationLng, ns.locationLat, ns.locationLng)
            StepVoiceRules.nextCueText(ns.maneuver, ns.instruction, gap)
        }

        // v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): 진출 방위 역방향(|Δ| > 90°) 랜드마크는 음성 방면명에서도 탈락
        val outgoingHere = outgoingBearingAt(index)
        val landmark = run {
            val fromStep = directionSafeLandmark(target, index)
            if (fromStep.isNotBlank()) return@run fromStep
            val cached = try { TurnLandmarkClient.cached(target.locationLat, target.locationLng) } catch (_: Exception) { null }
            val cachedLm = cached?.directionLandmark(outgoingHere).orEmpty()
            cachedLm
        }
        // v5.3 (#4·#5): 고속도로 진입·진출·IC/JC·요금소는 카카오내비식 방면 안내가 이 스텝을 맡는다.
        //  - 지하차도 안내(entry.underpass)가 있으면 그쪽이 우선
        //  - 경로가 일반도로인 `진입 주의`(CAUTION) 스텝은 기존 주의 음성(V53 아래)이 맡는다
        if (!entry.underpass.isActive) {
            val guide = V53HighwayGuidancePolicy.guideFor(
                target, steps.getOrNull(index + 1), steps.getOrNull(index - 1)
            )
            if (guide != null && entry.highway != HighwayEntryState.CAUTION) {
                val speedKmhForExit = ((lastFix?.speedMps ?: lastSpeed).coerceAtLeast(0f)) * 3.6f
                val advanceRange = if (guide.kind == HighwayGuideKind.EXIT) {
                    // v6.7 (5): 출구는 속도에 맞춰 탄력 안내(고속 2km · 중속 1km · 저속 500m)
                    com.rokid.hud.shared.guide.HighwayExitPolicy.advanceRangeM(speedKmhForExit).toDouble()
                } else V53HighwayGuidancePolicy.advanceRangeM(guide, roadClass)
                // v0.91 (#1 HIGHWAY-EXPRESSWAY-ENTRY-SIGN-CLARITY-01): 진입은 발니님 지정 문형
                //   `○○고속도로 진입입니다. 일산·판교 방향으로 진입하세요.` 로 읽는다(방면은 문구에 있을 때만, 최대 2개).
                if (guide.kind == HighwayGuideKind.ENTER) {
                    val dirs = HighwayEntryPolicy.cleanDirections(
                        guide.direction.split("·", ",", "/").ifEmpty { HighwayEntryPolicy.directionsFromText(target.instruction) }
                    ).ifEmpty { HighwayEntryPolicy.directionsFromText(target.instruction) }
                    val entryLine = highwayEntryVoice.announce(
                        index, dist, guide.highwayName.ifBlank { target.roadName }, dirs,
                        advanceRangeM = highwayEntryAdvanceRangeM(roadClass), atTurnM = V53HighwayGuidancePolicy.AT_TURN_M
                    )
                    if (entryLine != null) {
                        stepVoice.markSpoken(index, StepVoiceRules.STAGE_ADVANCE, StepVoiceRules.STAGE_AT_TURN)
                        mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(entryLine) }
                        return
                    }
                }
                if (dist <= advanceRange) {
                    // 이 스텝은 고속도로 전용 안내가 맡으므로 일반 회전 안내(StepVoiceTracker)가 또 읽지 않게 표시한다.
                    stepVoice.markSpoken(index, StepVoiceRules.STAGE_ADVANCE, StepVoiceRules.STAGE_AT_TURN)
                    // v6.7 (5): 출구는 단계별(2km·1km·500m …) 안내, 150m 안 직전 안내는 기존 highwayVoice 가 맡는다.
                    //   단계 사이에서는 일반 highwayVoice 가 같은 거리 문구를 또 읽지 않게 바로 빠져나간다.
                    if (guide.kind == HighwayGuideKind.EXIT && dist > V53HighwayGuidancePolicy.AT_TURN_M) {
                        val exitLine = highwayExitVoice.announce(index, guide, dist, speedKmhForExit)
                        if (exitLine != null) {
                            val withCue = if (nextCue.isNotBlank()) "${exitLine.trimEnd()} $nextCue" else exitLine
                            mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(withCue) }
                        }
                        return
                    }
                    // v0.92 (OPT-01 HWY-ENTRY-VOICE-DEDUP-01): ENTER 스텝은 v0.91 지정 문형(HighwayEntryVoiceTracker)이
                    //   단독 소유한다 — 여기서 옛 V53 문형(`고속도로 입구입니다`/`진입하세요`)을 또 읽지 않는다.
                    //   stepVoice.markSpoken 은 그대로 유지해 일반 회전 안내 중복도 막는다.
                    if (guide.kind == HighwayGuideKind.ENTER) return
                    val line = highwayVoice.announce(index, guide, dist, roadClass)
                    if (line != null) {
                        val withCue = if (nextCue.isNotBlank()) "${line.text.trimEnd()} $nextCue" else line.text
                        mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(withCue) }
                        return
                    }
                }
            }
        }
        val text = stepVoice.announce(
            index = index,
            instruction = target.instruction,
            maneuver = target.maneuver,
            distM = dist,
            roadClass = roadClass,
            fork = StepVoiceRules.isHighwayFork(target.maneuver, target.instruction),
            landmark = landmark,
            underpass = entry.underpass,
            // v3.4: 출발 직후 정지 상태(실내)에서는 임박 회전 "좌회전입니다"를 보울한다.
            atTurnAllowed = moving,
            // v0.91 (#2): 속도×TTC 탄력 안내 시점(사전 13초·시점 5초)
            speedKmh = speedNow.toDouble() * 3.6,
            // v0.92 (#2): 이어지는 기동 예고(짧은 간격 연속 회전)
            nextCue = nextCue,
            // v0.92 (#3): 행정명칭 현행화 좌표
            turnLat = target.locationLat,
            turnLng = target.locationLng,
            // v0.96 (#1·#4): 진출 방위 역방향 랜드마크 탈락 · 도로명보다 목적지 지명 우선
            outgoingBearingDeg = outgoingHere,
            landmarkBearingDeg = target.landmarkBearingDeg,
            roadName = target.roadName,
            destName = destinationName
        )
        // v5.7: 재탐색 시 같은 스텝의 발화 이력을 이관할 수 있게 마지막 안내 스텝을 기억한다.
        lastVoiceInstruction = target.instruction
        lastVoiceManeuver = target.maneuver
        if (text != null) {
            // v0.84 (NATIONAL-BYPASS-TOKEN-01): 국도 우회로·측도 진입은 StepVoice 회전 안내와 융합해 한 번에 읽는다
            val bypassKind = NationalBypassPolicy.kindOf(target.instruction, target.roadName)
            val fusedText = if (bypassKind == NationalBypassPolicy.KIND_BYPASS || bypassKind == NationalBypassPolicy.KIND_SIDE) {
                val bt = structureVoice.announce(
                    stepIndex = index, instruction = target.instruction, roadName = target.roadName,
                    distM = dist, facilityName = target.facilityName
                )
                if (bt != null) "$text $bt" else text
            } else text
            mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(fusedText) }
            return
        }
        // v0.73 (LANE-01): 교차로 진입 전 차선별 안내 — **공개 차선 자료가 있는 교차로에서만**, 스텝당 1회·쿨다운.
        val lanesForVoice = laneListFor(target, index, lastFix?.bearingDeg)
        if (lanesForVoice.isNotEmpty()) {
            val speedKmhForLaneVoice = ((lastFix?.speedMps ?: lastSpeed).coerceAtLeast(0f)) * 3.6f
            val laneText = laneVoice.announce(
                index, target.maneuver, lanesForVoice, dist, speedKmhForLaneVoice.toDouble(),
                android.os.SystemClock.elapsedRealtime()
            )
            if (laneText != null) {
                mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(laneText) }
                return
            }
            // v0.87 (INTERSECTION-LANE-GUIDANCE-01): 헷갈리는 차선 구간(직진 중 좌회전 전용차선 등)은 간결한 음성 cue 병행
            val laneTurnsForCue = com.rokid.hud.shared.guide.LaneGuidePolicy.encode(
                com.rokid.hud.shared.guide.LaneGuidePolicy.laneCells(target.maneuver, lanesForVoice)
            )
            val cue = com.rokid.hud.shared.guide.LaneVoiceGuidancePolicy.confusingLaneCue(laneTurnsForCue, target.maneuver)
            if (cue != null && index !in confusingLaneAnnounced &&
                com.rokid.hud.shared.guide.ElasticDisplayPolicy.withinLaneRange(speedKmhForLaneVoice.toDouble(), dist)
            ) {
                confusingLaneAnnounced.add(index)
                mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(cue) }
                return
            }
        }
        // v4.6: 터널·고가도로·진출·합류 사전 안내 — 그 스텝에서 [StepVoiceTracker] 가 아직 아무 말도
        //      하지 않았을 때만(방향전환 안내와 겹쳐 두 문장이 연달아 읽히지 않게) 300m 안에서 1회 읽는다.
        if (stepVoice.spokenKeys().isEmpty()) {
            val structureText = structureVoice.announce(
                stepIndex = index,
                instruction = target.instruction,
                roadName = target.roadName,
                distM = dist,
                facilityName = target.facilityName
            )
            if (structureText != null) {
                mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(structureText) }
                return
            }
        }
        // v2.28: 경로는 일반도로(옆길)인데 바로 옆에 고속도로 진입 램프·IC가 있으면 한 번만 짧게 주의를 읽는다.
        if (entry.highway == HighwayEntryState.CAUTION && dist <= HighwayEntryPolicy.RAMP_NEAR_M &&
            highwayCautionAnnounced.add(index)
        ) {
            val caution = HighwayEntryPolicy.voiceText(HighwayEntryState.CAUTION)
            mainHandler.post { if (isNavigating) callback.onStepVoiceAnnouncement(caution) }
        }
    }

    /** v3.6: 목적지가 등록된 집/회사 좌표 부근인지 — 맞으면 그 슬롯을 돌려준다. */
    private fun arrivalSlotForDestination(): HomeWorkSlot? {
        for (slot in HomeWorkSlot.entries) {
            val p = try { HomeWorkPlaces.load(context, slot) } catch (_: Exception) { null } ?: continue
            if (haversineM(destLat, destLng, p.lat, p.lng) <= ArrivalSpeechPolicy.HOME_WORK_MATCH_RADIUS_M) return slot
        }
        return null
    }

    /** v3.6: 방향 표기가 유턴인지. */
    private fun isUturnManeuver(maneuver: String): Boolean {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        return m.contains("uturn") || m.contains("u turn") || m.contains("reverse")
    }

    /**
     * v3.6: 이번 안내 세션의 첫 경로 결과에서 경로 요약을 한 번만 읽도록 허용한다.
     * `onRouteCalculated` 콜백 직후 폰이 호출한다 — 첫 경로에서 true, 재탐색·재계산·중복 호출은 false.
     */
    fun consumeRouteSummaryAnnouncement(): Boolean = routeSummaryGate.consume()

    /** v3.6: 출발 후 실제 이동이 검증됐는지(테스트·진단용). */
    val isDepartureVerified: Boolean
        get() = if (isWalkingGuidance) walkMovementGate.hasMoved else movementGate.hasMoved

    /** v3.6: 출발점에서 지금까지 이동한 거리(m) — 유턴 가드·테스트용. */
    fun distanceFromStartM(lat: Double, lng: Double): Double =
        if (startAnchorLat != 0.0 || startAnchorLng != 0.0) haversineM(startAnchorLat, startAnchorLng, lat, lng) else 0.0

    private fun updateWalkVoice(lat: Double, lng: Double, moving: Boolean) {
        if (!isWalkingGuidance || !isNavigating) return
        val next = nextStep ?: return
        if (next.locationLat == 0.0 && next.locationLng == 0.0) return
        val dist = haversineM(lat, lng, next.locationLat, next.locationLng)
        // v0.89 (#11): 자전거는 속도에 따라 밴드를 넓힌다 — 미리 안내 6초 거리(60~120m), 임박 15m
        val bikeNow = travelMode == TravelMode.BICYCLE
        val speedMpsNow = (lastFix?.speedMps ?: lastSpeed).coerceAtLeast(0f).toDouble()
        val farBand = if (bikeNow) (speedMpsNow * 6.0).coerceIn(60.0, 120.0) else WalkVoiceRules.FAR_M
        val nowBand = if (bikeNow) 15.0 else WalkVoiceRules.NOW_M
        val text = walkVoice.announce(
            index = currentStepIndex,
            maneuver = next.maneuver,
            distM = dist,
            landmark = next.landmark,
            imperial = useImperialForVoice,
            moving = moving,
            // v0.76 (WALK-VOICE-01): 스텝 안내문의 횡단보도 키워드를 감지해 횡단보도 음성 안내를 낸다.
            instruction = next.instruction,
            farM = farBand,
            nowM = nowBand
        ) ?: return
        mainHandler.post { if (isNavigating) callback.onWalkAnnouncement(text) }
    }

    private fun buildWalkEntryAnnouncement(index: Int, step: NavigationStep): String {
        val kind = walkKindAt(index)
        val distSpoken = formatDistSpoken(step.distance.coerceAtLeast(0.0))
        val label = walkNextLabel(index)
        return when (kind) {
            "to_dest" -> "도보로 ${distSpoken} 이동하면 목적지입니다."
            else -> {
                // v3.4: 몇 m·약 몇 분 걸어 어느 정류장/역에서 몇 번 버스(또는 몇 호선 어느 방면 지하철)를 타는지 먼저 읽는다.
                val ride = nextRideAfter(index)
                if (ride != null) TransitBoardingRules.walkToBoardText(ride, step.distance)
                else "도보로 ${distSpoken} 이동해 ${label}에서 승차하세요."
            }
        }
    }

    /** 이 도보 구간이 경로의 어디인지: "to_board"(최초 도보) | "transfer"(환승 도보) | "to_dest"(마지막 도보) */
    private fun walkKindAt(index: Int): String {
        val rideBefore = (0 until index).any { isRideStep(steps[it]) }
        val rideAfter = (index + 1 until steps.size).any { isRideStep(steps[it]) }
        return when {
            !rideAfter -> "to_dest"
            rideBefore -> "transfer"
            else -> "to_board"
        }
    }

    private fun nextRideAfter(index: Int): NavigationStep? {
        for (j in index + 1 until steps.size) {
            if (isRideStep(steps[j])) return steps[j]
        }
        return null
    }

    private fun walkNextLabel(index: Int): String {
        val next = nextRideAfter(index) ?: return "목적지"
        if (walkKindAt(index) == "to_board") {
            val board = cleanStopName(next.boardStop)
            if (board.isNotBlank()) return board
        }
        return rideLabel(next)
    }

    /** 도보 스텝의 목표 좌표: 다음 승차 정류장/역, 또는 최종 목적지. */
    private fun walkTarget(index: Int): Pair<Double, Double>? {
        // 도보 뒤에 승차가 오면 그 승차 스텝의 승차 위치(정류장/역)가 도보 목표다.
        nextRideAfter(index)?.let { ride ->
            if (ride.locationLat != 0.0 || ride.locationLng != 0.0) return Pair(ride.locationLat, ride.locationLng)
        }
        val step = steps.getOrNull(index) ?: return null
        if (step.walkEndLat != 0.0 || step.walkEndLng != 0.0) {
            if (haversineM(step.locationLat, step.locationLng, step.walkEndLat, step.walkEndLng) > 1.0) {
                return Pair(step.walkEndLat, step.walkEndLng)
            }
        }
        if (destLat != 0.0 || destLng != 0.0) return Pair(destLat, destLng)
        return null
    }

    /** 도보 구간 HUD 안내 줄: "환승 도보 240m → 72번 버스" / "도보 320m → 목적지" */
    private fun walkStatusInfo(index: Int, step: NavigationStep): String {
        val kind = walkKindAt(index)
        val label = walkNextLabel(index)
        val target = walkTarget(index)
        val remaining = if ((lastLat != 0.0 || lastLng != 0.0) && target != null) {
            haversineM(lastLat, lastLng, target.first, target.second)
        } else step.distance
        val rounded = ((remaining.coerceAtLeast(0.0) / 10.0).roundToInt() * 10).toDouble()
        val distPart = if (rounded >= 10.0) "${formatDistShort(rounded)} " else ""
        return when (kind) {
            "to_dest" -> "도보 ${distPart}→ 목적지"
            "transfer" -> "환승 도보 ${distPart}→ $label"
            else -> "도보 ${distPart}→ $label"
        }.replace("  ", " ")
    }

    private fun updateWalkLegProgress(lat: Double, lng: Double) {
        val idx = currentStepIndex
        val step = steps.getOrNull(idx) ?: return
        if (!isWalkStep(step)) return
        walkingSubNav = true
        val info = walkStatusInfo(idx, step)
        if (info != transitStopInfo) {
            transitStopInfo = info
            lastTransitInfo = info
            mainHandler.post { callback.onTransitProgress(info, null) }
        }
        if (step.walkExpanded) return
        val target = walkTarget(idx) ?: return
        val remaining = haversineM(lat, lng, target.first, target.second)
        // 지상(GPS 정확도 양호)에서 도보로 이동 중이고, 남은 거리가 30m 이상일 때 자동으로 도보 내비로 전환한다.
        val ground = lastAccuracy <= 0f || lastAccuracy <= WALK_OUTDOOR_ACCURACY_M
        val onFoot = lastSpeed < 0f || lastSpeed <= WALK_ON_FOOT_MAX_SPEED_MPS
        if (!ground || !onFoot || remaining < WALK_AUTO_MIN_DISTANCE_M) return
        requestWalkRouteExpansion(idx, lat, lng, target.first, target.second)
    }

    private fun requestWalkRouteExpansion(
        index: Int,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
        force: Boolean = false
    ) {
        if (walkFetchInFlight) return
        val now = System.currentTimeMillis()
        if (!force && now - lastWalkFetchAttempt < WALK_FETCH_COOLDOWN_MS) return
        walkFetchInFlight = true
        lastWalkFetchAttempt = now
        val gen = routeGen
        Log.i(TAG, "대중교통 도보 구간 자동 도보 내비: step $index ($fromLat,$fromLng) → ($toLat,$toLng)")
        Thread {
            var fetched: RouteResult? = null
            try {
                // 도보 경로: TMAP 보행자(키 있으면) → Google → 무료 OSRM foot (RoutingEngine 자동 순서)
                fetched = RoutingEngine.getRoute(context, fromLat, fromLng, toLat, toLng, TravelMode.WALKING)
            } catch (e: Exception) {
                Log.w(TAG, "도보 경로 조회 실패, 기존 경로선으로 대체: ${e.message}")
            }
            mainHandler.post {
                walkFetchInFlight = false
                if (gen != routeGen || !isNavigating || travelMode != TravelMode.TRANSIT) return@post
                if (currentStepIndex != index) return@post
                val current = steps.getOrNull(index) ?: return@post
                if (!isWalkStep(current) || current.walkExpanded) return@post
                val rawSteps = fetched?.steps?.filterNot { it.maneuver.contains("arrive", true) }
                val walkSteps: List<NavigationStep> = if (!rawSteps.isNullOrEmpty()) {
                    rawSteps.map {
                        it.copy(
                            transitType = "WALK",
                            walkExpanded = true,
                            walkEndLat = toLat,
                            walkEndLng = toLng
                        )
                    }
                } else {
                    // 조회 실패 시: 이미 있는 도보 폴리라인을 방향 변화 기준으로 턴바이턴 스텝으로 펼친다.
                    expandExistingWalkPolyline(index, current, toLat, toLng)
                }
                if (walkSteps.isEmpty()) return@post
                spliceWalkSteps(index, walkSteps, fetched?.waypoints ?: emptyList(), current, toLat, toLng)
            }
        }.start()
    }

    /** 대중교통 스텝 목록 가운데 도보 구간(연속된 WALK 스텝)을 턴바이턴 도보 스텝으로 교체한다. */
    private fun spliceWalkSteps(
        index: Int,
        walkSteps: List<NavigationStep>,
        walkWaypoints: List<Waypoint>,
        original: NavigationStep,
        toLat: Double,
        toLng: Double
    ) {
        var end = index
        while (end + 1 < steps.size && isWalkStep(steps[end + 1]) && !steps[end + 1].walkExpanded) end++
        val updated = ArrayList<NavigationStep>(steps.size - (end - index) + walkSteps.size)
        updated.addAll(steps.subList(0, index))
        updated.addAll(walkSteps)
        updated.addAll(steps.subList(end + 1, steps.size))
        steps = updated
        // 스텝 번호가 바뀌었으니 도보 음성 안내 이력도 새로 시작한다(v2.21).
        walkVoice.reset()

        turnPoints.clear()
        turnPointRequested.clear()
        TurnLandmarkClient.prefetch(context, steps)

        val routeChanged = walkWaypoints.isNotEmpty() &&
            mergeWalkWaypoints(walkWaypoints, original.locationLat, original.locationLng, toLat, toLng)
        if (routeChanged) matcher.setRoute(routeWaypoints)
        val refined = RouteResult(
            waypoints = routeWaypoints,
            steps = steps,
            totalDistance = lastRouteResult?.totalDistance ?: 0.0,
            totalDuration = lastRouteResult?.totalDuration ?: 0.0,
            mode = travelMode.key,
            summaryPoints = lastRouteResult?.summaryPoints ?: emptyList()
        )
        lastRouteResult = refined

        transitCursor = -1
        transitAnnounced.clear()
        lastTransitInfo = ""
        currentStepIndex = index
        refreshGuidanceMode()
        callback.onStepChanged(withTurnInfo(index))
        if (routeChanged) callback.onRouteRefined(refined)
        onWalkStepEntered(index, announce = false)
    }

    /** 지도 경로선(웨이포인트)에서 도보 시작~끝 구간을 도보 경로선으로 바꿔 끼운다. */
    private fun mergeWalkWaypoints(
        walkWps: List<Waypoint>,
        startLat: Double,
        startLng: Double,
        endLat: Double,
        endLng: Double
    ): Boolean {
        if (routeWaypoints.isEmpty() || walkWps.isEmpty()) return false
        var sIdx = -1
        var sBest = 80.0
        for (i in routeWaypoints.indices) {
            val wp = routeWaypoints[i]
            val d = haversineM(wp.latitude, wp.longitude, startLat, startLng)
            if (d < sBest) { sBest = d; sIdx = i }
        }
        if (sIdx < 0) return false
        var eIdx = -1
        var eBest = 100.0
        for (i in sIdx until routeWaypoints.size) {
            val wp = routeWaypoints[i]
            val d = haversineM(wp.latitude, wp.longitude, endLat, endLng)
            if (d < eBest) { eBest = d; eIdx = i }
        }
        if (eIdx < 0 || eIdx < sIdx) return false
        val merged = ArrayList<Waypoint>(routeWaypoints.size + walkWps.size)
        merged.addAll(routeWaypoints.subList(0, sIdx))
        merged.addAll(walkWps)
        merged.addAll(routeWaypoints.subList(eIdx + 1, routeWaypoints.size))
        routeWaypoints = decimateWaypoints(merged)
        return true
    }

    private fun decimateWaypoints(points: List<Waypoint>): List<Waypoint> {
        if (points.size <= MAX_ROUTE_WAYPOINTS) return points
        val stride = (points.size + MAX_ROUTE_WAYPOINTS - 1) / MAX_ROUTE_WAYPOINTS
        val out = points.filterIndexed { idx, _ -> idx % stride == 0 }.toMutableList()
        if (out.isNotEmpty() && out.last() != points.last()) out.add(points.last())
        return out
    }

    /** 기존 경로선 중 도보 시작~끝 사이 구간을 잘라낸다(없으면 빈 목록). */
    private fun cropRouteWaypoints(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): List<Waypoint> {
        if (routeWaypoints.size < 4) return emptyList()
        var sIdx = -1
        var sBest = 60.0
        for (i in routeWaypoints.indices) {
            val d = haversineM(routeWaypoints[i].latitude, routeWaypoints[i].longitude, fromLat, fromLng)
            if (d < sBest) { sBest = d; sIdx = i }
        }
        if (sIdx < 0) return emptyList()
        var eIdx = -1
        var eBest = 60.0
        for (i in sIdx until routeWaypoints.size) {
            val d = haversineM(routeWaypoints[i].latitude, routeWaypoints[i].longitude, toLat, toLng)
            if (d < eBest) { eBest = d; eIdx = i }
        }
        if (eIdx < 0 || eIdx <= sIdx + 2) return emptyList()
        val out = ArrayList<Waypoint>(routeWaypoints.subList(sIdx, eIdx + 1))
        val last = out.last()
        if (haversineM(last.latitude, last.longitude, toLat, toLng) > 5.0) out.add(Waypoint(toLat, toLng))
        return out
    }

    /** 웹 요청 없이 기존 도보 폴리라인의 방향 변화를 회전 지점으로 삼아 도보 스텝을 만든다. */
    private fun expandExistingWalkPolyline(
        index: Int,
        step: NavigationStep,
        toLat: Double,
        toLng: Double
    ): List<NavigationStep> {
        val hasStart = step.locationLat != 0.0 || step.locationLng != 0.0
        val fromLat = if (hasStart) step.locationLat else lastLat
        val fromLng = if (hasStart) step.locationLng else lastLng
        val pts = cropRouteWaypoints(fromLat, fromLng, toLat, toLng)
        if (pts.size < 4) return emptyList()
        return subdivideWalkPolyline(pts, toLat, toLng)
    }

    private fun subdivideWalkPolyline(points: List<Waypoint>, toLat: Double, toLng: Double): List<NavigationStep> {
        if (points.size < 3) return emptyList()
        val cum = DoubleArray(points.size)
        for (i in 1 until points.size) {
            cum[i] = cum[i - 1] + haversineM(
                points[i - 1].latitude, points[i - 1].longitude, points[i].latitude, points[i].longitude
            )
        }
        val turns = ArrayList<Pair<Int, String>>()
        for (i in 1 until points.size - 1) {
            val b1 = bearingDeg(points[i - 1].latitude, points[i - 1].longitude, points[i].latitude, points[i].longitude)
            val b2 = bearingDeg(points[i].latitude, points[i].longitude, points[i + 1].latitude, points[i + 1].longitude)
            val delta = normalizeDelta(b2 - b1)
            if (abs(delta) >= 25.0) {
                val maneuver = maneuverFromDelta(delta)
                if (maneuver != "straight") turns.add(Pair(i, maneuver))
            }
        }
        // 노이즈로 회전 지점이 너무 많으면 고르게 솎아 낸다.
        val trimmed = if (turns.size > 25) {
            val stride = (turns.size + 24) / 25
            turns.filterIndexed { i, _ -> i % stride == 0 }
        } else turns
        val anchors = ArrayList<Pair<Int, String>>()
        anchors.add(Pair(0, "straight"))
        anchors.addAll(trimmed)

        val out = ArrayList<NavigationStep>(anchors.size)
        for (a in anchors.indices) {
            val anchorIdx = anchors[a].first
            val maneuver = anchors[a].second
            val startPt = points[anchorIdx]
            val dist = if (a + 1 < anchors.size) {
                (cum[anchors[a + 1].first] - cum[anchorIdx]).coerceAtLeast(0.0)
            } else {
                (cum[cum.size - 1] - cum[anchorIdx]).coerceAtLeast(0.0) +
                    haversineM(points.last().latitude, points.last().longitude, toLat, toLng)
            }
            val instruction = when (maneuver) {
                "left" -> "좌회전"
                "right" -> "우회전"
                "slight_left" -> "왼쪽 대각선 방향"
                "slight_right" -> "오른쪽 대각선 방향"
                "sharp_left" -> "급좌회전"
                "sharp_right" -> "급우회전"
                "uturn" -> "U턴"
                else -> "도보로 ${formatDistShort(dist)} 이동"
            }
            out.add(
                NavigationStep(
                    instruction = instruction,
                    maneuver = maneuver,
                    distance = dist,
                    duration = dist / 1.3,
                    locationLat = startPt.latitude,
                    locationLng = startPt.longitude,
                    transitType = "WALK",
                    walkExpanded = true,
                    walkEndLat = toLat,
                    walkEndLng = toLng
                )
            )
        }
        return out
    }

    private fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun normalizeDelta(deg: Double): Double = ((deg + 540.0) % 360.0) - 180.0

    private fun maneuverFromDelta(delta: Double): String = when {
        delta >= 165 || delta <= -165 -> "uturn"
        delta >= 130 -> "sharp_right"
        delta >= 60 -> "right"
        delta >= 25 -> "slight_right"
        delta <= -130 -> "sharp_left"
        delta <= -60 -> "left"
        delta <= -25 -> "slight_left"
        else -> "straight"
    }

    private fun nearestRouteDistance(lat: Double, lng: Double): Double {
        if (routeWaypoints.isEmpty()) return Double.MAX_VALUE
        return routeWaypoints.minOf { wp -> haversineM(lat, lng, wp.latitude, wp.longitude) }
    }

    internal fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return r * 2 * asin(sqrt(a))
    }
}
