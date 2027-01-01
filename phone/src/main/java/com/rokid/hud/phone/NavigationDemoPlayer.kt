package com.rokid.hud.phone

import com.rokid.hud.shared.guide.DemoSpeedPolicy
import com.rokid.hud.shared.guide.DemoTimingPolicy
import com.rokid.hud.shared.guide.LaneGuidePolicy
import com.rokid.hud.shared.guide.LaneVoiceGuidancePolicy
import com.rokid.hud.shared.guide.ReplayTimeline
import com.rokid.hud.shared.guide.TransitMapIconPolicy
import com.rokid.hud.shared.guide.TransitMapPoi
import com.rokid.hud.shared.guide.TransitVehiclePolicy
import com.rokid.hud.shared.guide.WalkEventPolicy
import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.SummaryPoint
import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * v2.25: **내비안내 테스트(가상 주행/주행 체험)** 재생기 — 실제 GPS 이동 없이도 실제와 똑같은 흐름을
 * 25초 안에 체험한다.
 *
 * 사용자 요청(2026-12-17): *"내비안내 테스트 버튼을 만들어서 실사용전 체험하게 만들어져"* ·
 * *"차량/대중교통/도보 모두 가상실행 가능하게"*
 *
 * 안드로이드에 의존하지 않는 **순수 시퀀스/엔진**이라 JVM 단위 테스트에서 그대로 검증한다
 * (`NavigationDemoTest`). 서비스([HudStreamingService])가 250ms 마다 [frameAt] 을 불러 안경 State/Step
 * 메시지·폰 화면·음성을 갱신한다.
 *
 * 공통 규칙
 *  - 0초: `"길안내를 시작하겠습니다."` ([GuidanceVoice.START_TEXT])
 *  - 도착: `"목적지에 도착하였습니다."` ([GuidanceVoice.ARRIVAL_TEXT]) → **4초 뒤**
 *    `"안내를 종료합니다."`([GuidanceVoice.ARRIVAL_END_TEXT]) 와 함께 자동 종료([finishMs])
 *  - 구간([DemoSegment])이 바뀔 때 그 구간의 [DemoSegment.voice] 를 **한 번만** 읽는다
 *  - 거리·속도는 구간 안에서 선형으로 이어져 HUD·지도가 끊기지 않는다
 *
 * 모드별 시나리오
 *  - **차량**: 우회전 접근 `450m → 300m → 120m → 40m`(150m 안이면 안경 교차로 집중 지도가 자동 전환)
 *    → 어린이보호구역(30km/h) + 전방 단속카메라 + 일시적 38km/h 과속 경고음(`삐-비-빅!`) → 도착
 *  - **대중교통**: 정류장까지 도보 → 72번 버스 정류장 대기 → 자동 승차 확인(`bus_board`) →
 *    현재 정류장·하차할 정류장까지 5·4·3·2·1정류장 카운트다운 →
 *    하차 후 목적지까지 도보 → 도착
 *  - **도보**: 도보 확대 지도 + 1m 단위 거리 안내(`직진 130미터 후 스타벅스 앞에서 우회전입니다` →
 *    `45미터 앞 우회전입니다` → `지금 우회전하세요`) → 도착
 */
enum class DemoChime {
    /** 경고음 없음 */ NONE,
    /** 과속 카메라 + 과속 — 티맵식 상승 3연음 `삐-비-빅!` */
    OVERSPEED_WARNING,
    /** 일반 과속 주의 — 2음 `띠-링!` */
    OVERSPEED_NOTICE
}

/**
 * v2.26: 목적지 기반 가상 주행에서 쓰는 **길 위의 실제 위험 요소** — 단속카메라·어린이보호구역.
 * 폰이 내장 DB(경찰청 표준데이터·어린이보호구역 표준데이터)에서 경로 주변 것만 뽑아 넘긴다.
 */
data class RouteHazard(
    /** [KIND_CAMERA] 또는 [KIND_SCHOOL_ZONE] */
    val kind: String,
    /** 경로 시작점부터 이 지점까지의 거리(m) */
    val distAlongM: Double,
    val name: String = "",
    /** 카메라·보호구역 제한속도(km/h) — 모르면 -1 */
    val limitKmh: Int = -1,
    /** 어린이보호구역 경고 반경(m) — 0이면 [DEFAULT_ZONE_RADIUS_M] */
    val radiusM: Int = 0,
    /** v0.83 (DEMO-SIGNAL-ONLY-CAM-FIX-01): 카메라 종류 `speed`|`signal_speed`|`signal_only`|`section`|`mobile` (모르면 빈 문자열 → speed) */
    val cameraKind: String = ""
) {
    companion object {
        const val KIND_CAMERA = "camera"
        const val KIND_SCHOOL_ZONE = "school"
        /** 보호구역 반경을 모를 때 경고할 반경(m) */
        const val DEFAULT_ZONE_RADIUS_M = 100
    }
}

/** 가상 주행 한 구간 — 시간 ranges + 시작/끝 값(선형 보간). */
data class DemoSegment(
    val key: String,
    val startMs: Int,
    val endMs: Int,
    val instruction: String,
    val maneuver: String,
    val distStartM: Double,
    val distEndM: Double,
    val speedStartKmh: Float,
    val speedEndKmh: Float,
    val speedLimitKmh: Int = -1,
    val cameraDistStartM: Int = -1,
    val cameraDistEndM: Int = -1,
    val cameraLimitKmh: Int = -1,
    val inSchoolZone: Boolean = false,
    val schoolZoneDistStartM: Int = -1,
    val schoolZoneDistEndM: Int = -1,
    val schoolZoneName: String = "",
    val transitStopInfo: String = "",
    /** v3.5: 하단 3분할 왼쪽 아이콘 모드 — driving | walking | bus | subway */
    val iconMode: String = "",
    /** v3.5: 대중교통 실시간 도착 HUD 한 줄 (예: "72번 · 3분 후 도착", "1호선 인천행 · 2분 후") */
    val transitArrivalText: String = "",
    /** v3.5: 이 구간에 타고 있는 대중교통 수단·노선 (스텝 메시지용, 도보·차량 구간은 빈 문자열) */
    val transitType: String = "",
    val transitLine: String = "",
    val boardStop: String = "",
    val alightStop: String = "",
    /** v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 승차 구간 슬라이딩 정류장 타임라인 직렬화 */
    val transitStops: String = "",
    /** 이 구간에 들어설 때 한 번 읽는 문장(없으면 null) */
    val voice: String? = null,
    /** 이 구간에 들어설 때 울리는 경고음 */
    val chime: DemoChime = DemoChime.NONE,
    /** 도착 구간인가 */
    val arrived: Boolean = false,
    // ── v5.0 모의주행 확장: 신호등 배지 · 구조물(터널) · 급커브/사고다발 · 차선 코드 ──
    /** 신호등 상태 `green` | `red` | `yellow` — 비어 있으면 배지를 띄우지 않는다 */
    val signalState: String = "",
    val signalRemainStartSec: Int = -1,
    val signalRemainEndSec: Int = -1,
    val signalLabel: String = "",
    /** 구조물 종류(`tunnel`·`overpass`·`exit`·`merge`)와 이름 */
    val structureKind: String = "",
    val structureName: String = "",
    /** 급커브·사고다발 주의 배지 */
    val cautionKind: String = "",
    val cautionText: String = "",
    val cautionDistStartM: Int = -1,
    val cautionDistEndM: Int = -1,
    /** 차선 칸 코드(`L,L,-,-`) — 폰 2.5D 분기 그림용 */
    val laneTurns: String = "",
    /** v0.84 (DEMO-LANE-OFFSET-01): 5칸 절단 offset — 실주행과 같은 차선 번호 보정 */
    val laneOffset: Int = 0,
    val roadName: String = "",
    // ── v0.82 (#3 DEMO-REAL-GUIDE-PARITY-01): 실제 길안내와 같은 구조물·고속 진입·고속도로 안내·카메라 종류 ──
    val underpass: String = "",
    val underpassName: String = "",
    val highwayEntry: String = "",
    val highwayGuide: String = "",
    val highwayGuideKind: String = "",
    val highwayGuideSide: String = "",
    /** 전방 카메라 종류(`speed`·`signal_only`·`signal_speed`·`section`·`mobile`) — 없으면 빈 문자열 */
    val cameraKind: String = "",
    val cameraIsMobile: Boolean = false,
    /** v0.92 (OPT-06): 해당 스텝의 랜드마크(`leg.next.landmark`) — 모의주행 표지판·랜드마크 우선 */
    val landmark: String = ""
) {
    /** 구간 안 진행률 0.0~1.0 (시각이 구간 밖이면 0 또는 1). */
    fun progress(elapsedMs: Int): Float {
        val span = (endMs - startMs).coerceAtLeast(1)
        return ((elapsedMs - startMs).toFloat() / span).coerceIn(0f, 1f)
    }

    fun distAt(elapsedMs: Int): Double = lerp(distStartM, distEndM, progress(elapsedMs))

    fun speedAt(elapsedMs: Int): Float {
        val t = progress(elapsedMs)
        return speedStartKmh + (speedEndKmh - speedStartKmh) * t
    }

    fun cameraDistAt(elapsedMs: Int): Int = lerpInt(cameraDistStartM, cameraDistEndM, progress(elapsedMs))

    fun schoolZoneDistAt(elapsedMs: Int): Int =
        lerpInt(schoolZoneDistStartM, schoolZoneDistEndM, progress(elapsedMs))

    /** v5.0: 신호 남은 초 — 구간 안에서 선형 보간(모르면 -1). */
    fun signalRemainAt(elapsedMs: Int): Int =
        lerpInt(signalRemainStartSec, signalRemainEndSec, progress(elapsedMs))

    /** v5.0: 급커브/사고다발 주의 배지 거리(m) — 구간 안에서 선형 보간(모르면 -1). */
    fun cautionDistAt(elapsedMs: Int): Int =
        lerpInt(cautionDistStartM, cautionDistEndM, progress(elapsedMs))

    private fun lerp(a: Double, b: Double, t: Float): Double = a + (b - a) * t

    private fun lerpInt(a: Int, b: Int, t: Float): Int {
        if (a < 0 || b < 0) {
            // -1 은 "없음" — 구간 끝에서만 사라진다(중간에 -1 로 깜빡이지 않게).
            return if (t >= 1f) b else a
        }
        return (a + (b - a) * t).roundToInt()
    }
}

/** 어느 시각의 가상 주행 상태 한 장면. */
data class DemoFrame(
    val elapsedMs: Int,
    val mode: TravelMode,
    val segmentKey: String,
    val speedKmh: Float,
    val speedLimitKmh: Int,
    val instruction: String,
    val maneuver: String,
    val distToNextStep: Double,
    val cameraDistM: Int,
    val cameraLimitKmh: Int,
    val inSchoolZone: Boolean,
    val schoolZoneDistM: Int,
    val schoolZoneName: String,
    val transitStopInfo: String,
    val arrived: Boolean,
    /** v3.5: 하단 3분할 왼쪽 아이콘 모드 — driving | walking | bus | subway */
    val iconMode: String,
    /** v3.5: 대중교통 실시간 도착 HUD 한 줄 (없으면 빈 문자열) */
    val transitArrivalText: String,
    /** 도착 4초 뒤 — 재생이 끝나 자동 종료해야 한다. */
    val finished: Boolean,
    /** v5.0: 신호등 배지(모의주행 테스트) — 없으면 빈 문자열·-1 */
    val signalState: String = "",
    val signalRemainSec: Int = -1,
    val signalLabel: String = "",
    /** v5.0: 구조물(터널 아치 포털) */
    val structureKind: String = "",
    val structureName: String = "",
    /** v5.0: 급커브·사고다발 주의 배지 */
    val cautionKind: String = "",
    val cautionText: String = "",
    val cautionDistM: Int = -1,
    /** v5.0: 차선 코드·도로명 */
    val laneTurns: String = "",
    val laneOffset: Int = 0,
    val roadName: String = "",
    /** v0.76 (CENTER-CLEAR-TURN-01): 직전 구간이 방향 전환이었고 지금은 직진 구간 — 지난 회전 문구를 지운다 */
    val turnCleared: Boolean = false,
    /** v0.76 (TRANSIT-BOARD-ICON-01): 승차 중 대중교통 수단 — `bus` | `subway` | `train` (아니면 빈 문자열) */
    val transitVehicle: String = "",
    /** v0.82 (#3): 지하차도·고속 진입·고속도로 안내·카메라 종류 — 실제 길안내와 같은 필드 */
    val underpass: String = "",
    val underpassName: String = "",
    val highwayEntry: String = "",
    val highwayGuide: String = "",
    val highwayGuideKind: String = "",
    val highwayGuideSide: String = "",
    val cameraKind: String = "",
    val cameraIsMobile: Boolean = false,
    /** v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 슬라이딩 정류장 타임라인 직렬화 */
    val transitStops: String = "",
    /** v0.89 (#12 DEMO-PARITY-TOLL-UNDERPASS-TRANSIT-01): 승차 배너(승차 전·대기) */
    val transitBoardText: String = "",
    /** v0.89 (#12): 지하철 남은 역 ≤1 내리세요 알림 */
    val alightAlert: String = "",
    /** v0.90 (W-08): 모의주행(기본·fromRoute) 다가오는 회전 탄력 예고 — 실주행 turnAhead 와 같은 필드 */
    val turnAheadManeuver: String = "",
    val turnAheadDistM: Int = -1,
    val turnAheadInstruction: String = "",
    /** v0.92 (OPT-06): 해당 스텝 랜드마크 — 실주행 `step.landmark` 와 같은 값 */
    val landmark: String = ""
) {
    /** 폰·안경 과속 판정과 같은 식(제한속도 + 허용). */
    fun overSpeed(toleranceKmh: Int = 3): Boolean =
        speedLimitKmh > 0 && speedKmh > speedLimitKmh + toleranceKmh
}

class NavigationDemoPlayer(
    val mode: TravelMode,
    /** 지도 시작 좌표(현재 위치). 실내처럼 위치가 없으면 기본 인천 좌표를 쓴다. */
    baseLat: Double = DEFAULT_BASE_LAT,
    baseLng: Double = DEFAULT_BASE_LNG,
    /**
     * v2.26: 목적지까지 **실제로 계산된 경로** — 있으면 이 경로선·실제 스텝을 압축 타임라인으로 재생한다.
     * null 이면 기존 기본 샘플 시나리오(목적지를 정하지 않고 눌렀을 때)로 돌아간다.
     */
    private val realRoute: RouteResult? = null,
    /** v2.26: 경로 위 실제 단속카메라·어린이보호구역(폰 내장 DB에서 뽑아 넘긴다) */
    private val hazards: List<RouteHazard> = emptyList(),
    /** v2.26: 도착·요약에 쓰는 목적지 이름 */
    private val destinationName: String = "",
    /**
     * v0.75 (DEMO-REPLAY-01): **실주행 기록 타임라인** — 있으면 기록된 속도·타이밍 그대로 재생한다.
     * null 이면 기존 적정 속도(DemoSpeedPolicy) 모의주행으로 자동 폴백.
     */
    private val replay: ReplayTimeline? = null,
    /** v0.75 (DEMO-REALSPEED-01): 도보·자전거·대중교통 현실 속도 모의주행의 배속(기본 1×) */
    private val timeMultiplier: Float = DemoTimingPolicy.DEFAULT_SPEED_MULTIPLIER,
    /**
     * v0.83 (DEMO-SPEED-REAL-RESOLVER-01): 모의주행 제한속도 해석기 — 실주행과 같은 OSM/TMAP/공식 CSV/
     * 표준노드링크를 쓴다. (lat, lng, roadName) → 제한속도(km/h, 모르면 -1). null 이면 기존 도로종류 추정.
     */
    private val limitResolver: ((Double, Double, String, Double, Int) -> Int)? = null,
    /**
     * v0.91 (#6): 차선 보정 조회 — 실주행과 같은 [UserLaneOverrideStore] 보정을 모의주행(기본·fromRoute)에도 적용한다.
     * (lat, lng, stepKey, turnLat, turnLng) → 보정 목록. null 이면 보정 없음.
     */
    private val laneOverrideLookup: ((Double, Double, String, Double?, Double?) -> List<UserLaneOverride>)? = null
) {

    companion object {
        /** 도착 후 자동 종료까지 기다리는 시간(ms) — 실제 안내(v2.24)와 같은 4초. */
        const val ARRIVAL_HOLD_MS = 4_000
        /** 체험 전체 길이(ms) — 약 22~25초. */
        const val MIN_TOTAL_MS = 20_000
        /**
         * v2.26: **목적지 실제 경로** 가상 주행 전체 길이(ms) — 25~35초 압축 타임라인의 기준값(30초).
         * 도착 4초를 포함한 값이다.
         */
        const val ROUTE_TOTAL_MS = 30_000
        /** v2.26: 목적지 기반 재생에서 한 구간이 차지하는 최소 시간(ms) —너무 짧아 음성이 뭍히지 않게. */
        const val ROUTE_MIN_SEGMENT_MS = 700
        /** v2.26: 목적지 기반 재생의 최대 구간 수 — 긴 경로에서도 30초 안에 읽을 수 있게 머지한다. */
        const val ROUTE_MAX_SEGMENTS = 24
        /** 위치를 못 잡았을 때 쓰는 기본 좌표(인천시청 앞). */
        const val DEFAULT_BASE_LAT = 37.4563
        const val DEFAULT_BASE_LNG = 126.7052

        /**
         * v3.1: 기본 대중교통 시나리오의 정류장 목록 — 승차(0) → 하차(마지막).
         * v3.5: 시청앞에서 타고 3개 정류장을 지나 구월사거리에서 내린 뒤,
         *       환승 도보 → 1호선 지하철 2개 역을 지나 인천에서 내린다.
         */
        val DEMO_TRANSIT_STOPS = listOf("시청앞", "남동구청", "만수동", "구월사거리")

        /** v3.5: 기본 대중교통 시나리오의 환승 지하철역 목록 — 승차(0) → 하차(마지막). */
        val DEMO_SUBWAY_STOPS = listOf("부평", "동암", "인천")

        /** v3.1: 가상 대중교통에서 정류장 한 곳의 접근·통과 구간 길이(ms) — 두 번의 안내를 읽을 시간. */
        const val RIDE_SEGMENT_MS = 1_100

        /** v3.1: 기본 대중교통 시나리오 음성 표기(버스) — `정류장`. */
        const val TRANSIT_UNIT = "정류장"
        /** 안내 교차로(우회전) 지점까지 거리(m) — 차량 시나리오 시작값. */
        const val TURN_DISTANCE_M = 450.0
        /** v2.26: 진행 방위를 잡을 때 보는 앞쪽 시간(ms) — 경로선 1.5초 앞 점과의 방위 */
        const val HEADING_LOOKAHEAD_MS = 1_500
        /** v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 하차 후 도보 구간이 빠진 대중교통 경로에서 떼어 낼 마지막 승차 구간의 도보 비율 */
        const val ALIGHT_WALK_FRACTION = 0.15
        private const val METERS_PER_DEG_LAT = 111_320.0

        /**
         * v2.26: **목적지를 정한 가상 테스트** — 목적지까지 실제로 계산된 경로를 그대로 따라간다.
         *
         * 사용자 요청(2026-12-17): *"가상테스트도 목적지 정해서 할수 있게해줘"* ·
         * *"가상테스트도 목적지 검색한곳 내비안내 옆에다 버튼만들어 옮겨죠"*
         *
         * 실제 폴리라인·스텝(좌·우회전·방면·정류장)·전방 카메라·어린이보호구역을
         * [ROUTE_TOTAL_MS] 압축 타임라인으로 재생한다. 경로가 없으면(null) 기본 시나리오를 쓴다.
         */
        fun fromRoute(
            route: RouteResult,
            mode: TravelMode,
            startLat: Double = 0.0,
            startLng: Double = 0.0,
            destinationName: String = "",
            hazards: List<RouteHazard> = emptyList(),
            replay: ReplayTimeline? = null,
            timeMultiplier: Float = DemoTimingPolicy.DEFAULT_SPEED_MULTIPLIER,
            limitResolver: ((Double, Double, String, Double, Int) -> Int)? = null,
            laneOverrideLookup: ((Double, Double, String, Double?, Double?) -> List<UserLaneOverride>)? = null
        ): NavigationDemoPlayer =
            NavigationDemoPlayer(
                mode = mode,
                baseLat = startLat,
                baseLng = startLng,
                realRoute = route,
                hazards = hazards,
                destinationName = destinationName,
                replay = replay,
                timeMultiplier = timeMultiplier,
                limitResolver = limitResolver,
                laneOverrideLookup = laneOverrideLookup
            )
    }

    /** 위치를 한 번도 못 잡았으면(0, 0) 기본 인천 좌표로 대체한다. */
    private val noStartFix = baseLat == 0.0 && baseLng == 0.0
    val baseLat: Double = if (noStartFix) DEFAULT_BASE_LAT else baseLat
    val baseLng: Double = if (noStartFix) DEFAULT_BASE_LNG else baseLng

    /** 이번 모드의 전체 시나리오 — 시간 순서대로 촘촘히 이어진다. */
    private val routeLegs: List<RouteLeg> = if (realRoute != null) buildRouteLegs(realRoute) else emptyList()
    val segments: List<DemoSegment> = when {
        realRoute != null -> routeSegments(routeLegs)
        mode == TravelMode.DRIVING -> applyDefaultLaneOverrides(drivingSegments())
        // v0.76 (DEMO-EVENT-01): 자전거도 횡단보도·회전·자전거도로 전환 이벤트 중심 시나리오
        mode == TravelMode.BICYCLE -> bicycleSegments()
        mode == TravelMode.TRANSIT -> transitSegments()
        else -> walkingSegments()
    }

    /** 목적지 도착 시각(ms). */
    val arriveMs: Int = segments.firstOrNull { it.arrived }?.startMs
        ?: segments.last().endMs

    /** 자동 종료 시각(ms) = 도착 + 4초. */
    val finishMs: Int = arriveMs + ARRIVAL_HOLD_MS

    /** 시각 → 구간 번호. 구간 사이 빈틈이 없으므로 항상 0..size-1. */
    fun segmentIndexAt(elapsedMs: Int): Int {
        if (elapsedMs <= segments.first().startMs) return 0
        for (i in segments.indices) {
            if (elapsedMs < segments[i].endMs) return i
        }
        return segments.size - 1
    }

    fun segmentAt(elapsedMs: Int): DemoSegment = segments[segmentIndexAt(elapsedMs)]

    /** 그 시각의 화면·음성 상태. 재생이 끝난 뒤에는 마지막(도착) 상태를 유지한다. */
    /**
     * v3.0: 가상 체험의 도착까지 남은 예상 시간(분) — 안경 하단 3분할 HUD `🚗 HH:MM` 도착 예정 시각.
     *
     * v0.82 (#2 DEMO-REALISTIC-ETA-01): 예전에는 모의주행 **재생 남은 시간(약 30초)** 을 분으로 올림해
     * 내내 `1분`으로 고정됐다(`"모의주행 차량 안내시 남은시간이 왜 계속 1분이지?"`).
     * 이제 **경로 전체 예상 시간 × 남은 진행 비율**(실제 주행에 맞는 분)을 올림으로 계산해
     * 거리가 줄면서 2분 → 1분 → 0분으로 자연스럽게 줄어든다.
     */
    fun remainingEtaMinutes(elapsedMs: Int): Int {
        val last = segments.lastOrNull() ?: return -1
        val endMs = last.endMs
        if (elapsedMs >= endMs) return 0
        val totalSec = try { routeResult().totalDuration } catch (_: Exception) { 0.0 }
        val remainSec: Double = if (totalSec.isFinite() && totalSec > 0.0) {
            val frac = ((endMs - elapsedMs).toDouble() / endMs.coerceAtLeast(1)).coerceIn(0.0, 1.0)
            totalSec * frac
        } else {
            // 경로 예상 시간을 모르면 타임라인 남은 시간을 최소로만 쓴다(기존 동작)
            (endMs - elapsedMs).toDouble() / 1000.0
        }
        return kotlin.math.ceil(remainSec / 60.0).toInt().coerceAtLeast(1)
    }

    /**
     * v0.82 (#3): 모의주행 **다다음 회전 예고** — 지금 구간 뒤에 다른 회전(좌/우/유턴/회전교차로)이 이어지면
     * 그 방향과 지금 회전 지점부터의 간격(m)을 돌려준다. 없으면 `"" to -1`.
     */
    fun nextTurnPreview(elapsedMs: Int): Pair<String, Int> {
        val i = segmentIndexAt(elapsedMs)
        if (segments.getOrNull(i) == null) return "" to -1
        for (j in (i + 1) until segments.size) {
            val s = segments[j]
            if (s.arrived) return "" to -1
            // v0.83 (DEMO-NEXT-TURN-GAP-FIX-01): 실주행 NextTurnPreviewPolicy 와 같게 램프·출구·분기까지 포함,
            //   같은 방향 연속 회전 스킵 제거, 간격은 다음 *회전* 스텝까지의 누적 거리로 계산한다.
            if (!isDemoTurnStep(s.maneuver)) continue
            var gap = 0.0
            for (k in (i + 1)..j) gap += segments[k].distStartM.coerceAtLeast(0.0)
            if (gap < 5.0 || gap > 400.0) return "" to -1
            return s.maneuver to gap.roundToInt()
        }
        return "" to -1
    }

    /**
     * v0.90 (W-08): 모의주행 **다가오는 회전(탄력 예고)** — 지금 구간이 회전이 아닐 때 다음 회전 스텝의
     * 방향·남은 거리(현재 스텝까지 남은 거리 + 다음 회전까지 간격)·안내문. 실주행 `NavigationManager.turnAhead` 와 같은 값.
     */
    fun turnAheadAt(elapsedMs: Int): Triple<String, Int, String> {
        val i = segmentIndexAt(elapsedMs)
        val cur = segments.getOrNull(i) ?: return Triple("", -1, "")
        if (cur.arrived || isDemoTurnStep(cur.maneuver)) return Triple("", -1, "")
        val curDist = cur.distAt(elapsedMs.coerceAtMost(cur.endMs - 1))
        for (j in (i + 1) until segments.size) {
            val s = segments[j]
            if (s.arrived) return Triple("", -1, "")
            if (!isDemoTurnStep(s.maneuver)) continue
            var gap = 0.0
            for (k in (i + 1)..j) gap += segments[k].distStartM.coerceAtLeast(0.0)
            val dist = curDist + gap
            if (dist < 5.0) return Triple("", -1, "")
            return Triple(s.maneuver, dist.roundToInt(), s.instruction)
        }
        return Triple("", -1, "")
    }

    /** v0.89 (#6): 다음 회전 스텝의 안내문 — `ramp/fork` 좌우 판독·2연속 분기 도식 라벨용. 없으면 빈 문자열. */
    fun nextTurnInstruction(elapsedMs: Int): String {
        val i = segmentIndexAt(elapsedMs)
        if (segments.getOrNull(i) == null) return ""
        for (j in (i + 1) until segments.size) {
            val s = segments[j]
            if (s.arrived) return ""
            if (!isDemoTurnStep(s.maneuver)) continue
            var gap = 0.0
            for (k in (i + 1)..j) gap += segments[k].distStartM.coerceAtLeast(0.0)
            if (gap < 5.0 || gap > 400.0) return ""
            return s.instruction
        }
        return ""
    }

    /** v0.83: 모의주행 회전 스텝 판정 — NextTurnPreviewPolicy.isTurnStep 과 같은 기준. */
    private fun isDemoTurnStep(maneuver: String): Boolean {
        val m = maneuver.trim().lowercase()
        return m.contains("left") || m.contains("right") || m.contains("uturn") ||
            m.contains("roundabout") || m.contains("rotary") || m.contains("ramp") ||
            m.contains("exit") || m.contains("fork") || m.contains("merge")
    }

    fun frameAt(elapsedMs: Int): DemoFrame {
        val t = elapsedMs.coerceAtLeast(0)
        val index = segmentIndexAt(t)
        val seg = segments[index]
        val inSeg = t.coerceAtMost(seg.endMs - 1)
        val finished = t >= finishMs
        val arrivedNow = seg.arrived || finished
        // v0.76 (CENTER-CLEAR-TURN-01): 직전 구간이 방향 전환이고 지금 직진 구간이면 지난 회전 문구를 지운다.
        val prevSeg = segments.getOrNull(index - 1)
        val clearedNow = !finished && prevSeg != null && !seg.arrived &&
            WalkEventPolicy.isDirectionChange(prevSeg.maneuver) &&
            !WalkEventPolicy.isDirectionChange(seg.maneuver) &&
            !WalkVoiceRules.isArriveManeuver(seg.maneuver)
        // v0.76 (TRANSIT-BOARD-ICON-01): 승차 구간일 때만 버스·지하철·기차 수단 키를 보낸다.
        val vehicleNow = if (!finished && TransitVehiclePolicy.isRidingType(seg.transitType)) {
            TransitVehiclePolicy.vehicleFor(seg.transitType, seg.instruction, seg.transitLine)
        } else ""
        // v0.89 (#12): 모의주행에도 대중교통 승차 배너·지하철 내리세요 알림(실주행과 같은 정책)을 싣는다
        val stopsNow = com.rokid.hud.shared.guide.TransitTimelinePolicy.decode(seg.transitStops)
        val transitBoardNow = if (!finished && seg.transitType.isNotBlank() && stopsNow != null && stopsNow.current == 0) {
            val subway = seg.transitType.contains("sub", true) || seg.transitType.contains("train", true)
            val stop = seg.boardStop.ifBlank { stopsNow.names.firstOrNull().orEmpty() }
            val line = seg.transitLine.trim()
            when {
                subway -> "🚇 $stop · ${if (line.isBlank()) "" else "$line "}열차 탑승"
                else -> "🚏 $stop 정류장 · ${if (line.isBlank()) "버스" else if (line.endsWith("번")) "$line 버스" else "${line}번 버스"} 탑승"
            }
        } else ""
        val alightNow = if (!finished && vehicleNow == "subway" && stopsNow != null) {
            val left = (stopsNow.alight - stopsNow.current).coerceAtLeast(0)
            val alightName = stopsNow.names.getOrNull(stopsNow.alight).orEmpty()
            com.rokid.hud.shared.guide.SubwayHudPolicy.alightAlert(true, left, alightName)
        } else ""
        // v0.90 (W-08): 모의주행(기본·fromRoute)도 실주행처럼 다가오는 회전 탄력 예고를 싣는다
        val aheadNow = if (!finished) turnAheadAt(t) else Triple("", -1, "")
        return DemoFrame(
            elapsedMs = t,
            mode = mode,
            segmentKey = seg.key,
            speedKmh = if (finished) 0f else {
                // v0.75 (DEMO-REPLAY-01): 실주행 기록 재생 중에는 그 시각의 기록 속도를 그대로 보여 준다
                val recorded = if (replay != null && !seg.arrived) {
                    try { replay.speedAt(t.toLong()) } catch (_: Exception) { Float.NaN }
                } else Float.NaN
                if (recorded.isFinite() && recorded >= 0f) recorded else seg.speedAt(inSeg)
            },
            speedLimitKmh = seg.speedLimitKmh,
            instruction = seg.instruction,
            maneuver = seg.maneuver,
            distToNextStep = if (seg.arrived) 0.0 else seg.distAt(inSeg),
            cameraDistM = if (seg.arrived) -1 else seg.cameraDistAt(inSeg),
            cameraLimitKmh = seg.cameraLimitKmh,
            inSchoolZone = seg.inSchoolZone && !finished,
            schoolZoneDistM = if (finished) -1 else seg.schoolZoneDistAt(inSeg),
            schoolZoneName = seg.schoolZoneName,
            transitStopInfo = if (finished) "" else seg.transitStopInfo,
            iconMode = seg.iconMode.ifBlank { defaultIconMode() },
            transitArrivalText = if (finished) "" else seg.transitArrivalText,
            arrived = arrivedNow,
            finished = finished,
            // v5.0: 모의주행에서도 신호등 배지·터널 아치·주의 배지·차선 분기 그림을 시험할 수 있게
            signalState = if (finished) "" else seg.signalState,
            signalRemainSec = if (finished) -1 else seg.signalRemainAt(inSeg),
            signalLabel = if (finished) "" else seg.signalLabel,
            structureKind = if (finished) "" else seg.structureKind,
            structureName = if (finished) "" else seg.structureName,
            cautionKind = if (finished) "" else seg.cautionKind,
            cautionText = if (finished) "" else seg.cautionText,
            cautionDistM = if (finished) -1 else seg.cautionDistAt(inSeg),
            laneTurns = if (finished) "" else seg.laneTurns,
            laneOffset = if (finished) 0 else seg.laneOffset,
            roadName = if (finished) "" else seg.roadName,
            turnCleared = clearedNow,
            transitVehicle = vehicleNow,
            underpass = if (finished) "" else seg.underpass,
            underpassName = if (finished) "" else seg.underpassName,
            highwayEntry = if (finished) "" else seg.highwayEntry,
            highwayGuide = if (finished) "" else seg.highwayGuide,
            highwayGuideKind = if (finished) "" else seg.highwayGuideKind,
            highwayGuideSide = if (finished) "" else seg.highwayGuideSide,
            cameraKind = if (finished) "" else seg.cameraKind,
            cameraIsMobile = seg.cameraIsMobile && !finished,
            transitStops = if (finished) "" else seg.transitStops,
            transitBoardText = transitBoardNow,
            alightAlert = alightNow,
            turnAheadManeuver = aheadNow.first,
            turnAheadDistM = aheadNow.second,
            turnAheadInstruction = aheadNow.third,
            landmark = if (finished) "" else seg.landmark
        )
    }

    /** v3.5: 구간에 아이콘 모드가 비어 있을 때(기본값) 모드로 아이콘을 정한다 — 구버전 동작과 같다. */
    private fun defaultIconMode(): String = when (mode) {
        TravelMode.WALKING -> "walking"
        TravelMode.DRIVING -> "driving"
        TravelMode.BICYCLE -> "bicycle"
        TravelMode.TRANSIT -> "walking"
    }

    /** 안경·폰에 보낼 다음 안내 스텝(회전 지점 좌표 포함). */
    fun stepFor(elapsedMs: Int): NavigationStep {
        val seg = segmentAt(elapsedMs)
        val turn = turnPoint()
        val demoTransit = mode == TravelMode.TRANSIT
        return NavigationStep(
            instruction = seg.instruction,
            maneuver = seg.maneuver,
            distance = if (seg.arrived) 0.0 else seg.distAt(elapsedMs.coerceAtMost(seg.endMs - 1)),
            duration = 0.0,
            locationLat = turn.latitude,
            locationLng = turn.longitude,
            transitType = seg.transitType.ifBlank { if (demoTransit) "bus" else "" },
            transitLine = seg.transitLine.ifBlank { if (demoTransit) "72" else "" },
            boardStop = seg.boardStop.ifBlank { if (demoTransit) DEMO_TRANSIT_STOPS.first() else "" },
            alightStop = seg.alightStop.ifBlank { if (demoTransit) DEMO_TRANSIT_STOPS.last() else "" },
            stopCount = transitStopCountAt(elapsedMs),
            landmark = if (mode == TravelMode.DRIVING) "만수사거리" else ""
        )
    }

    /** 대중교통 하차까지 남은 정거장(모르면 0). */
    fun transitStopCountAt(elapsedMs: Int): Int {
        val info = segmentAt(elapsedMs).transitStopInfo
        val m = Regex("(\\d+)정거장 남").find(info) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
    }

    /** 안내 교차로(또는 도보 회전) 지점 좌표 — 안경 교차로 집중 지도 중심. */
    fun turnPoint(): Waypoint = realTurnPoint() ?: sampleTurnPoint()

    /**
     * v2.26: **그 시각의 다음 회전 지점** — 재생 중에는 지금 구간이 안내하는 회전을,
     * 그 뒤 구간이면 다음 회전을 돌려준다(이미 지나온 교차로를 계속 가리키지 않게).
     */
    fun turnPointAt(elapsedMs: Int): Waypoint {
        if (realRoute == null) return turnPoint()
        val index = segmentIndexAt(elapsedMs)
        for (i in index until routeLegs.size) {
            val n = routeLegs[i].next
            if (n.locationLat != 0.0 || n.locationLng != 0.0) {
                return Waypoint(n.locationLat, n.locationLng)
            }
        }
        return realTurnPoint() ?: sampleTurnPoint()
    }

    /** v2.26: 실제 경로의 첫 회전 지점 — 첫 좌·우회전 스텝의 좌표. 회전이 없으면 경로 중간. */
    private fun realTurnPoint(): Waypoint? {
        val route = realRoute ?: return null
        val turn = route.steps.firstOrNull {
            it.locationLat != 0.0 && it.locationLng != 0.0 && WalkVoiceRules.isTurnManeuver(it.maneuver)
        } ?: route.steps.firstOrNull { it.locationLat != 0.0 && it.locationLng != 0.0 }
        if (turn != null) return Waypoint(turn.locationLat, turn.locationLng)
        return route.waypoints.getOrNull(route.waypoints.size / 2)
    }

    /** 기본 샘플 시나리오의 안내 교차로 좌표. */
    private fun sampleTurnPoint(): Waypoint = when (mode) {
        TravelMode.DRIVING, TravelMode.BICYCLE -> offset(baseLat, baseLng, northM = TURN_DISTANCE_M, eastM = 0.0)
        TravelMode.TRANSIT -> offset(baseLat, baseLng, northM = 120.0, eastM = 0.0)
        TravelMode.WALKING -> offset(baseLat, baseLng, northM = 240.0, eastM = 0.0)
    }

    /** 안경에 보낼 가상 경로선 — 실제 주행과 같은 두께의 경로선을 그린다. */
    fun routeResult(): RouteResult = realRoute ?: sampleRouteResult()

    /** v2.26: 목적지까지 실제로 계산된 경로로 돌고 있는가(아니면 기본 샘플 시나리오). */
    val isRouteBased: Boolean get() = realRoute != null

    /** v0.75 (DEMO-REPLAY-01): 실주행 기록을 그대로 재생 중인가(아니면 적정 속도 모의주행). */
    val isReplay: Boolean get() = replay != null

    /** v0.75 (DEMO-REALSPEED-01): 도보·자전거·대중교통 1× 현실 속도 모의주행인가. */
    val isRealTime: Boolean get() = replay == null && DemoTimingPolicy.usesRealTime(mode.key)

    /** 기본 샘플 시나리오의 경로(목적지 없이 테스트를 눌렀을 때). */
    private fun sampleRouteResult(): RouteResult = when (mode) {
        TravelMode.DRIVING, TravelMode.BICYCLE -> RouteResult(
            waypoints = listOf(
                Waypoint(baseLat, baseLng),
                offset(baseLat, baseLng, 150.0, 0.0),
                offset(baseLat, baseLng, 300.0, 0.0),
                offset(baseLat, baseLng, 450.0, 0.0),
                offset(baseLat, baseLng, 450.0, 120.0),
                offset(baseLat, baseLng, 450.0, 250.0),
                offset(baseLat, baseLng, 570.0, 250.0)
            ),
            steps = listOf(stepFor(0)),
            totalDistance = 760.0,
            totalDuration = 110.0,
            mode = mode.key,
            summaryPoints = listOf(
                SummaryPoint("depart", "출발지", "모의주행 테스트", 0.0),
                SummaryPoint("turn", "만수사거리", "우회전 · 어린이보호구역", TURN_DISTANCE_M),
                SummaryPoint("arrive", "목적지", "모의주행 도착 지점", 760.0)
            )
        )
        TravelMode.TRANSIT -> RouteResult(
            waypoints = listOf(
                Waypoint(baseLat, baseLng),
                offset(baseLat, baseLng, 120.0, 0.0),
                offset(baseLat, baseLng, 700.0, 0.0),
                offset(baseLat, baseLng, 1350.0, 0.0),
                offset(baseLat, baseLng, 1350.0, 150.0)
            ),
            steps = listOf(stepFor(0)),
            totalDistance = 1_500.0,
            totalDuration = 840.0,
            mode = TravelMode.TRANSIT.key,
            fareWon = 1_500,
            summaryPoints = listOf(
                SummaryPoint("depart", "출발지", "모의주행 대중교통 테스트", 0.0),
                SummaryPoint("ride", DEMO_TRANSIT_STOPS.first(), "72번 버스 승차 · ${DEMO_TRANSIT_STOPS.size - 1}정거장", 120.0),
                SummaryPoint("transfer", DEMO_SUBWAY_STOPS.first(), "하차 후 도보 120m → 1호선 환승", 1_350.0),
                SummaryPoint("ride", DEMO_SUBWAY_STOPS.first(), "1호선 지하철 승차 · ${DEMO_SUBWAY_STOPS.size - 1}정거장", 1_350.0),
                SummaryPoint("arrive", "목적지", "모의주행 도착 지점", 1_500.0)
            )
        )
        TravelMode.WALKING -> RouteResult(
            waypoints = listOf(
                Waypoint(baseLat, baseLng),
                offset(baseLat, baseLng, 120.0, 0.0),
                offset(baseLat, baseLng, 240.0, 0.0),
                offset(baseLat, baseLng, 240.0, 130.0),
                offset(baseLat, baseLng, 330.0, 130.0)
            ),
            steps = listOf(stepFor(0)),
            totalDistance = 370.0,
            totalDuration = 300.0,
            mode = TravelMode.WALKING.key,
            summaryPoints = listOf(
                SummaryPoint("depart", "출발지", "모의주행 도보 테스트", 0.0),
                SummaryPoint("turn", "스타벅스 앞", "우회전", 240.0),
                SummaryPoint("arrive", "목적지", "모의주행 도착 지점", 370.0)
            )
        )
    }

    // ── v2.26: 목적지 실제 경로 기반 압축 타임라인 ───────────────────

    /**
     * 실제 경로의 스텝들을 25~35초 압축 타임라인의 구간으로 바꿔 둔다.
     *
     * - 구간 하나 = 스텝 하나가 차지하는 길(현재 스텝 → 다음 스텝 지점)이며,
     *   그 구간의 안내는 **다음 스텝**(좌·우회전·도착)을 미리 보여 준다(실제 안내와 같은 방식).
     * - 거리는 실제 스텝 거리 비율을 따르고, 시간은 [ROUTE_TOTAL_MS]에서 도착 4초를 뺀
     *   나머지를 거리 비율로 나누어 배분한다(짧은 구간에는 [ROUTE_MIN_SEGMENT_MS] 보장).
     * - 스텝이 [ROUTE_MAX_SEGMENTS]보다 많으면 가장 짧은 이웃 구간끼리 합쳐 30초 안에 읽을 수 있게 한다.
     */
    private fun buildRouteLegs(route: RouteResult): List<RouteLeg> {
        val totalM = if (route.totalDistance > 0.0) route.totalDistance else pathLength(route.waypoints)
        val steps = ArrayList(route.steps.ifEmpty { listOf(syntheticStep(totalM)) })
        if (steps.last().maneuver.trim().lowercase() != "arrive") steps.add(arrivalStep(totalM))

        // 스텝이 차지하는 거리 — API 거리 합이 전체와 다르면 비율로 맞춘다.
        val lens = steps.map { it.distance.coerceAtLeast(0.0) }
        val lensSum = lens.sum()
        val cum = DoubleArray(steps.size)
        var acc = 0.0
        for (i in steps.indices) {
            cum[i] = acc
            acc += when {
                lensSum > 0.0 && totalM > 0.0 -> lens[i] * totalM / lensSum
                steps.size > 1 && totalM > 0.0 -> totalM / (steps.size - 1)
                else -> 1.0
            }
        }
        val end = acc.coerceAtLeast(totalM.coerceAtLeast(1.0))

        var legs = ArrayList<RouteLeg>()
        for (k in 0 until steps.size - 1) {
            legs.add(
                RouteLeg(
                    startM = cum[k],
                    endM = cum[k + 1].coerceAtLeast(cum[k]),
                    next = steps[k + 1],
                    riding = isRidingStep(steps[k]),
                    ride = if (isRidingStep(steps[k])) steps[k] else null,
                    // v0.74 (DEMO-01): 이 구간을 달리는 도로 종류·이름 — 모의주행 적정 속도 계산에 쓴다
                    roadClass = steps[k].roadClass,
                    roadName = steps[k].roadName
                )
            )
        }
        if (legs.isEmpty()) {
            legs.add(RouteLeg(0.0, end, steps.last(), riding = false))
        }

        // 스텝이 너무 많으면 가장 짧은 이웃 구간끼리 합친다(안내를 읽을 시간 확보).
        while (legs.size > ROUTE_MAX_SEGMENTS) {
            var bestI = 0
            var bestLen = Double.MAX_VALUE
            for (i in 0 until legs.size - 1) {
                val len = legs[i + 1].endM - legs[i].startM
                if (len < bestLen) {
                    bestLen = len
                    bestI = i
                }
            }
            val a = legs[bestI]
            val b = legs[bestI + 1]
            legs[bestI] = RouteLeg(a.startM, b.endM, b.next, a.riding && b.riding, ride = a.ride ?: b.ride,
                roadClass = a.roadClass, roadName = a.roadName)
            legs.removeAt(bestI + 1)
        }

        // v3.1: 승차 구간은 **정류장 단위**로 나누어 전·후 안내를 넣는다(합치기 뒤에 해야 합쳐지지 않는다).
        legs = ArrayList(splitTransitLegs(legs))
        // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 하차 후 도보 구간이 빠진 경로라도 예정역 하차 → 도보 → 목적지 도착으로 마무리한다
        legs = ArrayList(appendAlightWalkLeg(legs))

        // v0.77 (WALK-TRANSIT-DEMO-ICON-01 ①): 도보 모의주행·대중교통의 도보 구간은 핵심 지점(방향 전환·횡단보도·승하차·도착)
        //   중심으로 축약한다 — 직진 구간은 뒤의 핵심 구간으로 합쳐 거리·시간 흐름은 그대로 둔다.
        if (mode == TravelMode.WALKING) {
            legs = ArrayList(pruneWalkKeyLegs(legs))
        } else if (mode == TravelMode.TRANSIT) {
            legs = ArrayList(pruneTransitWalkLegs(legs))
        }

        // v0.96 (#1 `v0.96-INTERSECTION-OUTGOING-DIR-GUARD-01`): fromRoute 모의주행도 실주행과 같이
        //   진출 방위(outgoing) 역방향(|Δ| > 90°) 랜드마크를 방면·방향 안내에서 탈락시킨다(3경로 공통).
        if (mode == TravelMode.DRIVING) legs = ArrayList(guardDirectionLandmarks(legs))

        // 시간 배분 — ① 실주행 기록 재생 ② 도보·자전거·대중교통 1× 현실 속도 ③ 차량 30초 압축
        if (replay != null) {
            // v0.75 (DEMO-REPLAY-01): 기록된 속도·타이밍 그대로 — 각 구간 시각을 기록 타임라인에서 가져온다
            var prevEnd = 0
            val timedReplay = legs.map { leg ->
                val sMs = replay.elapsedAtProgress(leg.startM).toInt().coerceAtLeast(prevEnd)
                val eMs = replay.elapsedAtProgress(leg.endM).toInt().coerceAtLeast(sMs + 1)
                prevEnd = eMs
                leg.copy(startMs = sMs, endMs = eMs)
            }
            return timedReplay
        }
        if (DemoTimingPolicy.usesRealTime(mode.key) || mode == TravelMode.WALKING) {
            // v0.75 (DEMO-REALSPEED-01): 자전거 18km/h · 버스 26km/h(+정류장 20s·신호 12s) · 지하철 36/기차 60km/h(+역 30s)
            // v0.78 (WALK-DEMO-SIMPLE-TURN-01): 도보·대중교통 도보 구간은 핵심 이벤트당 1.5~2.5초 빠른 진행(긴 직진 압축)
            val durations = legs.map { leg ->
                // v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 정류장 단위로 쪼개진 승차 하위 구간은 **정차 1곳**만 센다
                //   (예전엔 하위 구간마다 노선 전체 정류장 수만큼 정차 시간이 붙어 버스가 거의 안 움직였다)
                val stopCountForLeg = if (leg.riding && (leg.transitInfo.isNotBlank() || leg.voice != null)) 1
                    else leg.ride?.transitStops?.size?.coerceAtLeast(1) ?: 1
                val d = DemoTimingPolicy.demoLegDurationMs(
                    DemoTimingPolicy.Leg(
                        distanceM = (leg.endM - leg.startM).coerceAtLeast(0.0),
                        mode = mode.key,
                        transitType = leg.ride?.transitType.orEmpty(),
                        riding = leg.riding,
                        stopCount = stopCountForLeg
                    ),
                    timeMultiplier
                )
                d.coerceAtLeast(1L)
            }
            var acc = 0L
            return legs.mapIndexed { i, leg ->
                val sMs = acc.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                acc += durations[i]
                leg.copy(startMs = sMs, endMs = acc.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(sMs + 1))
            }
        }
        val travelMs = (ROUTE_TOTAL_MS - ARRIVAL_HOLD_MS).coerceAtLeast(8_000)
        val minWeight = if (totalM > 0.0) totalM * 0.02 else 1.0
        val weights = legs.map { (it.endM - it.startM).coerceAtLeast(minWeight) }
        val wSum = weights.sum().takeIf { it > 0.0 } ?: 1.0
        val durations = DoubleArray(legs.size) { travelMs * weights[it] / wSum }
        enforceMinDuration(durations, ROUTE_MIN_SEGMENT_MS.toDouble())

        var t = 0.0
        val timed = legs.mapIndexed { i, leg ->
            val startMs = t.roundToInt()
            t += durations[i]
            leg.copy(startMs = startMs, endMs = t.roundToInt())
        }
        return timed.mapIndexed { i, leg ->
            leg.copy(
                startMs = leg.startMs,
                endMs = if (i == timed.size - 1) travelMs else leg.endMs.coerceAtLeast(leg.startMs + 1)
            )
        }
    }

    /**
     * v0.77 (WALK-TRANSIT-DEMO-ICON-01 ①): 도보 구간(legs)을 핵심 지점 중심으로 줄인다.
     *  - 핵심: 구간 첫 도보 스텝 · 횡단보도 · 좌·우회전·유턴 · 도착 · 승차/하차 전환
     *  - 그 밖의 직진 구간은 뒤의 핵심 구간에 합쳐 불필요한 직진 대기 단계를 줄인다.
     */
    private fun pruneWalkKeyLegs(legs: List<RouteLeg>): List<RouteLeg> {
        if (legs.size <= 1) return legs
        return com.rokid.hud.shared.guide.DemoKeyPointPolicy.prune(
            items = legs,
            isKey = { i, leg ->
                val next = leg.next
                val firstOfRun = i == 0 || legs[i - 1].riding
                val boarding = isRidingStep(next) || next.instruction.contains("승차") || next.instruction.contains("하차")
                com.rokid.hud.shared.guide.DemoKeyPointPolicy.isWalkingKeyStep(
                    next.instruction, next.maneuver, next.landmark,
                    boardingNext = boarding, firstOfWalkRun = firstOfRun
                )
            },
            startOf = { it.startM },
            endOf = { it.endM },
            merged = { leg, s, e -> leg.copy(startM = s, endM = e) }
        )
    }

    /** v0.77: 대중교통 경로의 **도보 구간 묶음**만 각각 핵심 지점 중심으로 줄인다(승차 구간은 그대로). */
    private fun pruneTransitWalkLegs(legs: List<RouteLeg>): List<RouteLeg> {
        if (legs.size <= 1) return legs
        val out = ArrayList<RouteLeg>(legs.size)
        var i = 0
        while (i < legs.size) {
            if (legs[i].riding) {
                out.add(legs[i])
                i++
                continue
            }
            var j = i
            while (j < legs.size && !legs[j].riding) j++
            out.addAll(pruneWalkKeyLegs(legs.subList(i, j)))
            i = j
        }
        return out
    }

    /**
     * v0.80 (TRANSIT-DEMO-RIDE-FLOW-01): 예정 정류장/역에서 하차한 뒤 **다시 도보로 목적지까지** 이동하는 구간을 보장한다.
     * ODsay·TMAP 대중교통 경로에 하차 후 도보 구간이 빠져 있으면(마지막 승차 구간의 다음 스텝이 곧 도착),
     * 마지막 승차 구간의 끝 15%(최소 20m)를 도보 구간으로 떼어 `하차 → 도보 → 도착` 흐름을 만든다.
     */
    private fun appendAlightWalkLeg(legs: List<RouteLeg>): List<RouteLeg> {
        if (mode != TravelMode.TRANSIT) return legs
        val last = legs.lastOrNull() ?: return legs
        if (!last.riding) return legs
        val span = last.endM - last.startM
        if (span < 40.0) return legs
        val walkSpan = (span * ALIGHT_WALK_FRACTION).coerceAtLeast(20.0)
        val rideEnd = last.endM - walkSpan
        if (rideEnd <= last.startM) return legs
        val out = ArrayList<RouteLeg>(legs.size + 1)
        out.addAll(legs.dropLast(1))
        out.add(last.copy(endM = rideEnd))
        out.add(RouteLeg(rideEnd, last.endM, last.next, riding = false, roadClass = "", roadName = ""))
        return out
    }

    /**
     * 구간 시간이 [minMs]보다 짧지 않게 — 짧은 구간을 늘리고 그만큼 긴 구간에서 덜어 낸다.
     * (전체 합은 그대로 유지한다)
     */
    private fun enforceMinDuration(d: DoubleArray, minMs: Double) {
        if (d.isEmpty()) return
        repeat(4) {
            val short = d.indices.filter { d[it] < minMs }
            if (short.isEmpty()) return
            var deficit = 0.0
            for (i in short) {
                deficit += minMs - d[i]
                d[i] = minMs
            }
            val movable = d.indices.filter { d[it] > minMs }
            val spare = movable.sumOf { d[it] - minMs }
            if (spare <= 0.0) return
            for (i in movable) d[i] -= deficit * (d[i] - minMs) / spare
        }
    }

    /**
     * v3.1: 승차 레그를 **정류장 한 곳당 두 구간(전·후)** 으로 나눈다.
     *
     * 가상 테스트에서도 실제 주행과 같은 문장을 읽게 하려면 정류장 단위 시간 구간이 필요하다.
     * 정류장이 너무 많은 노선(20정거장 이상)은 첫 정류장과 마지막 4정류장만 나누어 — 압축 타임라인(30초)에서
     * 읽을 수 있는 양을 넘지 않게 한다.
     */
    private fun splitTransitLegs(legs: List<RouteLeg>): List<RouteLeg> {
        val out = ArrayList<RouteLeg>(legs.size)
        for ((legIdx, leg) in legs.withIndex()) {
            val ride = leg.ride
            val stops = ride?.transitStops.orEmpty()
            if (ride == null || stops.size < 2) {
                out.add(leg)
                continue
            }
            val alightIndex = stops.size - 1
            val picked = transitAnnounceStops(alightIndex)
            if (picked.isEmpty()) {
                out.add(leg)
                continue
            }
            val unit = transitUnit(ride)
            val label = transitLabel(ride)
            val alightName = TransitStopVoiceRules.label(unit, stops.last().name)
            val voices = ArrayList<String>(picked.size * 2)
            val infos = ArrayList<String>(picked.size * 2)
            // v0.88 (DEMO-REALROUTE-TRANSIT-STOPS-01): 하위 구간별 현재 정류장 인덱스 — 우측 슬라이딩 타임라인 커서
            val cursors = ArrayList<Int>(picked.size * 2)
            // v0.98 (#2 `v0.98-DEMO-TRANSIT-TRANSFER-PARITY-01`): 실주행과 같은 공용 헬퍼(TransitAfterRidePolicy)로
            //   하차 후 환승/도보 후속 안내를 만든다 — 하차 1정거장 전(`after` 문구) + 하차 시점 음성·화면 모두.
            val nextAfter = TransitAfterRidePolicy.nextAfterLeg(legIdx, legs.size) { i ->
                val l = legs[i]
                TransitAfterRidePolicy.LegView(l.riding, l.ride, l.next, l.next.distance.coerceAtLeast(0.0))
            }
            val afterSuffix = TransitAfterRidePolicy.suffixFor(nextAfter)
            val afterSpoken = TransitAfterRidePolicy.spokenFor(nextAfter)
            for (j in picked) {
                if (j < alightIndex) {
                    val remainingBefore = alightIndex - j + 1
                    val remainingAfter = alightIndex - j
                    voices.add(TransitStopVoiceRules.beforeText(unit, stops[j].name, remainingBefore, stops.last().name))
                    infos.add("$label 이동 중 · 현재 ${TransitStopVoiceRules.label(unit, stops[j - 1].name)} · 하차할 ${alightName}까지 ${remainingBefore}정거장 남음")
                    cursors.add((j - 1).coerceAtLeast(0))
                    val afterBase = TransitStopVoiceRules.afterText(unit, stops[j].name, remainingAfter, stops.last().name)
                    val afterVoice = if (remainingAfter <= 1 && afterSpoken.isNotBlank()) "$afterBase $afterSpoken" else afterBase
                    voices.add(afterVoice)
                    infos.add("$label 이동 중 · 현재 ${TransitStopVoiceRules.label(unit, stops[j].name)} · " +
                        (if (remainingAfter <= 1) "1정거장 남음 · 다음 ${alightName}에서 내리세요"
                        else "하차할 ${alightName}까지 ${remainingAfter}정거장 남음") +
                        (if (remainingAfter <= 1 && afterSuffix.isNotBlank()) " · $afterSuffix" else ""))
                    cursors.add(j)
                } else {
                    voices.add(TransitStopVoiceRules.alightText(unit, stops[j].name, afterSpoken))
                    infos.add("이번 $unit: ${TransitStopVoiceRules.cleanName(stops[j].name)} · 여기서 하차" +
                        (if (afterSuffix.isNotBlank()) " · $afterSuffix" else ""))
                    cursors.add(j)
                }
            }
            // 승차 안내는 첫 구간에서 함께 읽는다(승차 스텝의 노선명·남은 정거장).
            // v3.4: 정류장/역에 도착했을 때의 승차 안내 — “○○정류장에 도착했습니다. 72번 버스에 탑승하세요.”
            // v3.7: 하차할 정류장/역까지 남은 정류장 수도 새 문구로 읽는다.
            voices[0] = "${TransitBoardingRules.arrivedText(ride)} 하차할 ${alightName}까지 ${alightIndex}정류장 남았습니다. ${voices[0]}"

            val n = voices.size
            val span = (leg.endM - leg.startM).coerceAtLeast(0.0)
            for (i in 0 until n) {
                val s = leg.startM + span * i / n
                val e = if (i == n - 1) leg.endM else leg.startM + span * (i + 1) / n
                out.add(leg.copy(startM = s, endM = e, voice = voices[i], transitInfo = infos[i], transitCursor = cursors[i]))
            }
        }
        return out
    }

    /** 가상 테스트에서 전·후 안내를 넣을 정류장 번호 — 정류장이 많으면 첫 곳과 마지막 4곳만. */
    private fun transitAnnounceStops(alightIndex: Int): List<Int> {
        if (alightIndex < 1) return emptyList()
        if (alightIndex <= 6) return (1..alightIndex).toList()
        return (listOf(1) + ((alightIndex - 3)..alightIndex).toList()).distinct().sorted()
    }

    /** v3.1: 승차 스텝의 음성 표기 — 지하철·철도는 `역`, 버스는 `정류장`. */
    private fun transitUnit(step: NavigationStep): String {
        val t = step.transitType.lowercase()
        val subway = t.contains("sub") || t.contains("train") || t.contains("rail") || t.contains("metro")
        return TransitStopVoiceRules.unit(subway)
    }

    /** 구간 목록 → 재생 시나리오(구간 + 도착 4초). */
    private fun routeSegments(legs: List<RouteLeg>): List<DemoSegment> {
        val out = ArrayList<DemoSegment>()
        val travelMs = legs.lastOrNull()?.endMs ?: (ROUTE_TOTAL_MS - ARRIVAL_HOLD_MS)
        val totalStops = legs.firstOrNull { it.next.stopCount > 0 }?.next?.stopCount ?: 0
        // v3.4: 경로 기반 대중교통에서 첫 승차 구간(도보 다음에 오는 승차 스텝)
        val firstRideInRoute = routeLegs.firstOrNull { it.riding }?.ride
        var rideSeen = 0
        var lastVoicedRideKey = ""
        // v3.5: 승차 구간 첫 구간에만 실시간 도착 HUD 글을 띄우기 위한 기록
        var lastArrivalRideKey = ""
        var chimeUsed = false
        // v0.74 (DEMO-01): 구간별 적정 속도 — 도로 제한속도(보호구역 30·고속 100·간선 60·일반 50)와
        //   교차로 회전 접근 감속(좌/우 0.55 · 대각 0.82 · 급 0.40 · 유턴 0.32)을 반영한 시작/끝 속도.
        val legHazards = legs.map { leg ->
            val len = (leg.endM - leg.startM).coerceAtLeast(0.0)
            hazardFor(leg, len, resolvedLimitFor(leg))
        }
        val cruises = FloatArray(legs.size) { legHazards[it].speedKmh }
        val maneuvers = legs.map { it.next.maneuver }
        val legSpeeds = DemoSpeedPolicy.legSpeeds(cruises, maneuvers)
        for (i in legs.indices) {
            val leg = legs[i]
            val lenM = (leg.endM - leg.startM).coerceAtLeast(0.0)
            val instr = displayInstruction(leg.next)
            val hazard = legHazards[i]
            val laneWin = if (mode == TravelMode.DRIVING) demoLaneWindow(leg) else LaneGuidePolicy.CellWindow(emptyList(), 0)
            val riding = leg.riding
            // v0.88 (DEMO-REALROUTE-TRANSIT-STOPS-01): 실제 경로 모의주행에도 하단 3분할 우측 칸 슬라이딩 정류장 타임라인 연결
            //   — 기본 모의주행(`transitSegments`)·실주행(`NavigationManager.transitStopsInfo`)과 같은 `TransitTimelinePolicy.encode` 형식.
            val rideStopsForTimeline = if (riding) (leg.ride ?: leg.next).transitStops else emptyList()
            val transitTimeline = if (riding && rideStopsForTimeline.size >= 2) {
                val alightIdx = rideStopsForTimeline.size - 1
                val cursor = if (leg.transitCursor >= 0) leg.transitCursor.coerceIn(0, alightIdx) else 0
                com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(rideStopsForTimeline.map { it.name }, cursor, alightIdx)
            } else ""
            val transitInfo = if (leg.transitInfo.isNotBlank()) {
                leg.transitInfo
            } else if (riding) {
                val remaining = if (totalStops > 0) (totalStops - rideSeen).coerceAtLeast(0) else 0
                val moving = rideSeen > 0
                rideSeen++
                // v3.4: 승차 구간 정보는 이 구간에서 타고 있는 스텝(leg.ride) 기준 — 다음 스텝(하차 후 도보)이 아니다.
                transitInfo(leg.ride ?: leg.next, remaining, moving)
            } else ""
            // v0.92 (#2 CONFUSING-ROAD-STACKED-SIGN-AND-VOICE-01): fromRoute 모의주행에도 짧은 간격 연속 기동 예고
            //   (`이어서 좌회전입니다.`)를 실주행과 같은 규칙으로 붙인다 — 간격은 경로선상 회전점 사이 거리.
            val nextLeg = legs.getOrNull(i + 1)
            val nextCue = if (mode == TravelMode.DRIVING && !riding && nextLeg != null) {
                StepVoiceRules.nextCueText(nextLeg.next.maneuver, nextLeg.next.instruction, nextLeg.endM - leg.endM)
            } else ""
            val voice = when {
                leg.voice != null ->
                    // v3.4: 승차 구간부터 시작하는 경로는 시작 음성이 빠지지 않게 앞에 붙인다.
                    if (i == 0 && !leg.voice.startsWith(GuidanceVoice.START_TEXT)) "${GuidanceVoice.START_TEXT} ${leg.voice}"
                    else leg.voice
                i == 0 -> {
                    // v3.4: 대중교통은 시작 음성 직후 도보 거리·시간과 함께 어느 정류장/역에서 무엇을 타는지 먼저 읽는다.
                    val boardText = if (mode == TravelMode.TRANSIT && firstRideInRoute != null && !riding) {
                        TransitBoardingRules.walkToBoardText(firstRideInRoute, lenM)
                    } else null
                    val start = listOfNotNull(
                        GuidanceVoice.START_TEXT,
                        boardText ?: if (!riding) announceFor(leg.next, lenM, legSpeeds[i][0].toDouble(), nextCue) else null
                    ).joinToString(" ")
                    start
                }
                riding -> {
                    // v3.4: 승차 구간마다(첫 승차·환승 모두) 승차 정류장/역 도착 안내를 한 번 읽는다.
                    val rideStep = leg.ride ?: leg.next
                    val stops = if (rideStep.stopCount > 0) rideStep.stopCount else totalStops
                    val rideKey = "${rideStep.transitType}|${rideStep.transitLine}|${rideStep.boardStop}|${rideStep.alightStop}"
                    if (rideKey != lastVoicedRideKey && stops > 0) {
                        lastVoicedRideKey = rideKey
                        val unit = transitUnit(rideStep)
                        val alight = rideStep.alightStop.ifBlank { rideStep.transitStops.lastOrNull()?.name.orEmpty() }
                        "${TransitBoardingRules.arrivedText(rideStep)} 하차할 ${TransitStopVoiceRules.label(unit, alight)}까지 ${stops}정류장 남았습니다."
                    } else null
                }
                else -> if (mode == TravelMode.TRANSIT && isRidingStep(leg.next)) {
                    // v3.4: 환승 도보 → 다음 승차 정류장/역까지 거리·시간과 무엇을 타는지 알려 준다.
                    TransitBoardingRules.walkToBoardText(leg.next, lenM)
                } else announceFor(leg.next, lenM, legSpeeds[i][0].toDouble(), nextCue)
            }
            // v0.76 (DEMO-EVENT-01): 차량·자전거 회전에 공개 차선 자료가 있으면 차선 전환 이벤트도 함께 읽는다.
            val laneVoice = if (voice != null && !riding && leg.next.lanes.isNotEmpty() &&
                (mode == TravelMode.DRIVING || mode == TravelMode.BICYCLE) &&
                StepVoiceRules.isGuidanceTurn(leg.next.maneuver)
            ) laneEventVoice(leg) else null
            // v0.91 (#1): fromRoute 모의주행에도 고속도로·자동차전용도로 진입 음성을 실주행과 같은 문형으로 싣는다.
            val entryVoice = if (mode == TravelMode.DRIVING && !riding && i > 0) {
                val prevRoadClass = legs.getOrNull(i - 1)?.let { HighwayClassifier.classifyStep(it.next) } ?: RoadClass.GENERAL
                val stepState = HighwayEntryPolicy.classifyStep(
                    leg.next, prevRoadClass, legs.getOrNull(i + 1)?.next
                )
                if (stepState == HighwayEntryState.ENTER) {
                    val hg = V53HighwayGuidancePolicy.guideFor(leg.next, legs.getOrNull(i + 1)?.next, legs.getOrNull(i - 1)?.next)
                    val road = hg?.highwayName?.takeIf { it.isNotBlank() } ?: leg.next.roadName
                    val dirs = HighwayEntryPolicy.cleanDirections(
                        (hg?.direction.orEmpty()).split("·", ",", "/")
                    ).ifEmpty { HighwayEntryPolicy.directionsFromText(leg.next.instruction) }
                    HighwayEntryPolicy.entryVoiceText(road, dirs)
                } else null
            } else null
            val segVoice0 = if (laneVoice != null && !voice!!.contains(laneVoice)) "$voice $laneVoice" else voice
            val segVoice = if (entryVoice != null && (segVoice0 == null || !segVoice0.contains(entryVoice))) {
                if (segVoice0 == null) entryVoice else "$segVoice0 $entryVoice"
            } else segVoice0
            // v3.5: 하단 3분할 왼쪽 아이콘 모드 — 승차 구간은 버스/지하철, 그 밖에는 도보·차량
            val rideStepForIcon = leg.ride ?: leg.next
            val segIconMode = when {
                mode == TravelMode.DRIVING -> "driving"
                mode == TravelMode.BICYCLE -> "bicycle"
                mode == TravelMode.WALKING -> "walking"
                riding -> if (TransitBoardingRules.isSubway(rideStepForIcon)) "subway" else "bus"
                else -> "walking"
            }
            // v3.5: 승차 구간 첫 구간에는 경로의 실시간 도착 문자열을 HUD 한 줄로 바꿔 띄운다.
            // v3.5: 정류장·역 도착 직전(도보 → 승차 구간)에만 실시간 도착 HUD 한 줄을 띄운다.
            // v0.91 (#5 TRANSIT-REALTIME-ARRIVAL-3PATH-01): 탑승 중(riding)에는 숨기고 — 도보에서 정류장/역에 도착했을 때만 보여 준다.
            val arrivalStep = if (!riding && isRidingStep(leg.next)) leg.next else null
            val rideStepForArrival = arrivalStep ?: rideStepForIcon
            val rideKeyForArrival = if (arrivalStep != null) {
                "${rideStepForArrival.transitType}|${rideStepForArrival.transitLine}|${rideStepForArrival.boardStop}"
            } else ""
            val arrivalHud = if (arrivalStep != null && rideKeyForArrival != lastArrivalRideKey) {
                lastArrivalRideKey = rideKeyForArrival
                TransitArrivalRules.hudFromRealtime(
                    if (TransitBoardingRules.isSubway(rideStepForArrival)) "subway" else "bus",
                    rideStepForArrival.transitLine,
                    rideStepForArrival.transitDirection,
                    rideStepForArrival.realtime
                )
            } else ""
            // v0.95 (#10 V95-DEMO-FROMROUTE-STRUCTURE-PARITY-01): 실주행과 같은 StructureAdvancePolicy 로 구조물을 가르고
            //   지하차도 옆길 좌/우는 진행 방위·OSM 후보로 보정한다(고가 옆길 turnType 124 가 overpass 로 둔갑하던 버그 수정).
            val landingBearing = try { routeBearingAtLeg(leg) } catch (_: Exception) { Double.NaN }
            val landingFeature = try { RoadFeatureClient.cached(leg.next.locationLat, leg.next.locationLng) } catch (_: Exception) { null }
            val demoStructure = if (mode == TravelMode.DRIVING)
                DemoStructureParityPolicy.fields(leg.next, landingBearing, landingFeature)
            else DemoStructureParityPolicy.Fields()
            out.add(
                DemoSegment(
                    key = "leg_$i",
                    startMs = leg.startMs,
                    endMs = leg.endMs,
                    instruction = instr,
                    maneuver = leg.next.maneuver,
                    distStartM = if (riding) 0.0 else lenM,
                    distEndM = 0.0,
                    speedStartKmh = legSpeeds[i][0],
                    speedEndKmh = legSpeeds[i][1],
                    speedLimitKmh = hazard.speedLimitKmh,
                    cameraDistStartM = hazard.cameraStartM,
                    cameraDistEndM = hazard.cameraEndM,
                    cameraLimitKmh = hazard.cameraLimitKmh,
                    inSchoolZone = hazard.inSchoolZone,
                    schoolZoneDistStartM = hazard.schoolStartM,
                    schoolZoneDistEndM = hazard.schoolEndM,
                    schoolZoneName = hazard.schoolName,
                    // v0.86.1: 모의주행 구간에도 도로명을 실어 고속도로 스쿨존 차단·도로 구분 표시를 실주행과 맞춘다
                    roadName = leg.roadName,
                    transitStopInfo = transitInfo,
                    iconMode = segIconMode,
                    transitArrivalText = arrivalHud,
                    transitType = if (riding) rideStepForIcon.transitType else "",
                    transitLine = if (riding) rideStepForIcon.transitLine else "",
                    boardStop = if (riding) rideStepForIcon.boardStop else "",
                    alightStop = if (riding) rideStepForIcon.alightStop else "",
                    transitStops = transitTimeline,
                    voice = segVoice,
                    // 경고음은 재생 전체에서 한 번만 — 카메라가 여러 번 나와도 시끄럽지 않게.
                    chime = if (!chimeUsed && hazard.overSpeed) {
                        chimeUsed = true
                        DemoChime.OVERSPEED_WARNING
                    } else DemoChime.NONE,
                    // v0.82 (#3 DEMO-REAL-GUIDE-PARITY-01): 실제 길안내와 같은 구조물·고속 진입·차선·고속도로 안내를 모의주행에도 싣는다.
                    // v0.83 (DEMO-LANE-SOURCE-PARITY-01): 모의주행 차선도 실주행처럼 스텝 lanes → OSM turn:lanes 캐시 순으로 자료가 있을 때만 싣는다.
                    // v0.84 (DEMO-LANE-OFFSET-01): 5칸 절단 offset 도 실주행과 같이 싣는다.
                    laneTurns = LaneGuidePolicy.encode(laneWin.cells),
                    laneOffset = laneWin.offset,
                    structureKind = demoStructure.structureKind,
                    structureName = demoStructure.structureName,
                    underpass = demoStructure.underpass,
                    underpassName = demoStructure.underpassName,
                    highwayEntry = if (mode == TravelMode.DRIVING)
                        HighwayEntryPolicy.classifyStep(leg.next, RoadClass.fromKey(leg.next.roadClass) ?: RoadClass.GENERAL, legs.getOrNull(i + 1)?.next).key else "",
                    highwayGuide = if (mode == TravelMode.DRIVING) {
                        val hg = V53HighwayGuidancePolicy.guideFor(leg.next, legs.getOrNull(i + 1)?.next, legs.getOrNull(i - 1)?.next)
                        if (hg != null) V53HighwayGuidancePolicy.hudText(hg) else ""
                    } else "",
                    highwayGuideKind = if (mode == TravelMode.DRIVING) {
                        V53HighwayGuidancePolicy.guideFor(leg.next, legs.getOrNull(i + 1)?.next, legs.getOrNull(i - 1)?.next)?.kind?.key.orEmpty()
                    } else "",
                    cameraKind = if (hazard.cameraStartM >= 0 || hazard.cameraEndM >= 0)
                        hazard.cameraKind.ifBlank { com.rokid.hud.shared.guide.CameraKindPolicy.SPEED } else "",
                    landmark = if (mode == TravelMode.DRIVING) leg.next.landmark else ""
                )
            )
        }
        val arriveInstr = if (destinationName.isBlank()) "목적지 도착" else "목적지 도착 — ${destinationName}"
        out.add(
            DemoSegment(
                key = "arrive", startMs = travelMs, endMs = travelMs + ARRIVAL_HOLD_MS,
                instruction = arriveInstr, maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 0f, speedEndKmh = 0f,
                iconMode = if (mode == TravelMode.DRIVING) "driving" else "walking",
                voice = GuidanceVoice.ARRIVAL_TEXT, arrived = true
            )
        )
        return out
    }

    /** v0.83 (DEMO-LANE-SOURCE-PARITY-01): 모의주행 차선 — 스텝 lanes → TurnLandmarkClient OSM 캐시 순. 자료 없으면 빈 칸. */
    private fun demoLaneWindow(leg: RouteLeg): LaneGuidePolicy.CellWindow {
        val step = leg.next
        val lanes = step.lanes.ifEmpty {
            try {
                com.rokid.hud.phone.TurnLandmarkClient.cached(step.locationLat, step.locationLng)
                    ?.lanesForHeading(routeBearingAtLeg(leg))?.orEmpty()
            } catch (_: Exception) { null }.orEmpty()
        }
        val base = if (lanes.isEmpty()) LaneGuidePolicy.CellWindow(emptyList(), 0)
        else LaneGuidePolicy.laneCellsExactWithOffset(step.maneuver, lanes)
        // v0.91 (#6 LANE-GYEYANG-POLICE-4TH-SR-FIX-01): 실주행과 같은 사용자 차선 보정을 모의주행에도 적용한다.
        return applyDemoLaneOverride(leg, step, lanes.size, base)
    }

    /** v0.91 (#6): 모의주행 구간의 차선 보정 적용 — fromRoute 는 구간 끝 위치·회전 좌표를, 기본 시나리오는 기준 좌표를 쓴다. */
    private fun applyDemoLaneOverride(
        leg: RouteLeg,
        step: NavigationStep,
        laneCount: Int,
        base: LaneGuidePolicy.CellWindow
    ): LaneGuidePolicy.CellWindow {
        val lookup = laneOverrideLookup ?: return base
        val tLat = step.locationLat.takeIf { it != 0.0 } ?: baseLat
        val tLng = step.locationLng.takeIf { it != 0.0 } ?: baseLng
        val gpsLat: Double
        val gpsLng: Double
        val pts = realRoute?.waypoints
        if (pts != null && pts.size >= 2) {
            val p = try { interpolateAt(pts, leg.endM) } catch (_: Exception) { null }
            gpsLat = p?.latitude ?: tLat
            gpsLng = p?.longitude ?: tLng
        } else {
            gpsLat = baseLat; gpsLng = baseLng
        }
        val key = UserLaneOverrideStore.stepKeyOf(tLat, tLng)
        val overrides = try { lookup(gpsLat, gpsLng, key, tLat, tLng) } catch (_: Exception) { emptyList() }
        if (overrides.isEmpty()) return base
        return LaneGuidePolicy.CellWindow(
            UserLaneOverrideStore.apply(base.cells, laneCount, overrides), 0
        )
    }

    /** v0.91 (#6): 기본 차량 시나리오에도 기준 좌표의 차선 보정을 반영한다. */
    private fun applyDefaultLaneOverrides(list: List<DemoSegment>): List<DemoSegment> {
        val lookup = laneOverrideLookup ?: return list
        val key = UserLaneOverrideStore.stepKeyOf(baseLat, baseLng)
        val overrides = try { lookup(baseLat, baseLng, key, baseLat, baseLng) } catch (_: Exception) { emptyList() }
        if (overrides.isEmpty()) return list
        return list.map { seg ->
            val cells = LaneGuidePolicy.parse(seg.laneTurns)
            if (cells.isEmpty()) seg else {
                val applied = UserLaneOverrideStore.apply(cells, cells.size, overrides)
                seg.copy(laneTurns = LaneGuidePolicy.encode(applied), laneOffset = 0)
            }
        }
    }

    /** v0.83: 이 구간의 진행 방위(도) — 경로 점이 없으면 NaN. */
    private fun routeBearingAtLeg(leg: RouteLeg): Double {
        val pts = realRoute?.waypoints ?: return Double.NaN
        if (pts.size < 2) return Double.NaN
        return try {
            val a = interpolateAt(pts, leg.startM)
            val b = interpolateAt(pts, (leg.startM + 8.0).coerceAtMost(leg.endM.coerceAtLeast(leg.startM + 0.1)))
            headingDeg(a.latitude, a.longitude, b.latitude, b.longitude)
        } catch (_: Exception) { Double.NaN }
    }

    /** 구간 하나의 속도·제한속도·카메라·보호구역 — 실제 DB에서 뽑힌 위험 요소만 쓴다. */
    private data class LegHazard(
        /** v0.74 (DEMO-01): 이 구간의 순항 속도(도로·수단·제한속도 기준) — 구간 시작/끝 속도는 DemoSpeedPolicy 가 계산 */
        val speedKmh: Float,
        val speedLimitKmh: Int = -1,
        val cameraStartM: Int = -1,
        val cameraEndM: Int = -1,
        val cameraLimitKmh: Int = -1,
        val inSchoolZone: Boolean = false,
        val schoolStartM: Int = -1,
        val schoolEndM: Int = -1,
        val schoolName: String = "",
        val overSpeed: Boolean = false,
        /** v0.83 (DEMO-SIGNAL-ONLY-CAM-FIX-01): 이 구간 카메라 종류 */
        val cameraKind: String = ""
    )

    /** v0.83 (DEMO-SPEED-REAL-RESOLVER-01): 구간 중간 지점의 실제 제한속도(실주행 해석기). 모르면 -1. */
    private fun resolvedLimitFor(leg: RouteLeg): Int {
        val resolver = limitResolver ?: return -1
        if (mode != TravelMode.DRIVING) return -1
        val route = realRoute ?: return -1
        if (route.waypoints.size < 2) return -1
        return try {
            val mid = interpolateAt(route.waypoints, (leg.startM + leg.endM) / 2.0)
            // v0.84 (DEMO-SPEED-RESOLVER-2PASS-01): 실주행 lastHeadingDeg 대신 데모 구간 방위각·편도 차로수를 넘긴다
            val headingDeg = routeBearingAtLeg(leg)
            val lanesPerDir = leg.next.lanes.size.takeIf { it > 0 } ?: -1
            resolver(mid.latitude, mid.longitude, leg.roadName, headingDeg, lanesPerDir)
        } catch (_: Exception) {
            -1
        }
    }

    private fun hazardFor(leg: RouteLeg, lenM: Double, resolvedLimit: Int = -1): LegHazard {
        val startM = leg.startM
        val endM = leg.endM
        val mid = (startM + endM) / 2.0
        // v0.86.1 (v0.87-HIGHWAY-SCHOOLZONE-SUPPRESS-01 선반영): 모의주행도 고속도로·도시고속도로·자동차전용도로에서는
        // 스쿨존(공식 DB·사용자 제보) 안내를 모두 차단한다 — 실주행과 같은 SchoolZoneHighwayGuard 를 쓴다.
        val highwaySuppressed = SchoolZoneHighwayGuard.suppress(leg.roadClass, leg.roadName, -1, resolvedLimit)
        val zone = if (highwaySuppressed) null else hazards.filter { it.kind == RouteHazard.KIND_SCHOOL_ZONE }
            .minByOrNull { kotlin.math.abs(it.distAlongM - mid) }
        val zoneRadius = zone?.radiusM?.takeIf { it > 0 } ?: RouteHazard.DEFAULT_ZONE_RADIUS_M
        val inZone = zone != null && kotlin.math.abs(zone.distAlongM - mid) <= zoneRadius
        val schoolAhead = if (highwaySuppressed) null else hazards.filter { it.kind == RouteHazard.KIND_SCHOOL_ZONE }
            .map { it.distAlongM }
            .filter { it > mid }
            .minOrNull()
        val camerasAll = hazards.filter { it.kind == RouteHazard.KIND_CAMERA }
        val camera = camerasAll
            .map { it.distAlongM }
            .filter { it >= endM - 1.0 }
            .minOrNull()
        // v0.84 (DEMO-SIGNAL-CAM-PARITY-01): 신호전용 카메라는 거리 표시·종류만 싣고 제한속도·차임에서는 뺀다
        fun isSpeedCam(h: RouteHazard): Boolean = com.rokid.hud.shared.guide.CameraKindPolicy.hasSpeedEnforcement(
            h.cameraKind.ifBlank { com.rokid.hud.shared.guide.CameraKindPolicy.SPEED }
        )
        val speedCamera = camerasAll.filter { isSpeedCam(it) }
            .map { it.distAlongM }
            .filter { it >= endM - 1.0 }
            .minOrNull()
        val cameraLimit = camerasAll.filter { it.distAlongM == camera && isSpeedCam(it) }
            .mapNotNull { it.limitKmh.takeIf { l -> l > 0 } }
            .minOrNull() ?: -1
        val limit = when {
            inZone -> 30
            cameraLimit > 0 -> cameraLimit
            // v0.83: 실주행 해석기(OSM/TMAP/공식 CSV) 값이 있으면 도로종류 추정(50/60/100)보다 우선한다
            resolvedLimit > 0 -> resolvedLimit
            else -> -1
        }
        // v0.74 (DEMO-01): 실제 주행처럼 도로 제한속도·도로 종류로 순항 속도를 정하고, 카메라·보호구역이
        //   있는 구간 근처에서만 잠깐 제한속도+8km/h 과속 체험 — 경고음도 한 번만.
        val demoLeg = DemoSpeedPolicy.Leg(
            maneuver = leg.next.maneuver,
            roadClass = leg.roadClass,
            roadName = leg.roadName,
            limitKmh = limit,
            transitType = (leg.ride ?: leg.next).transitType,
            riding = leg.riding
        )
        val estimatedLimit = DemoSpeedPolicy.estimateLimitKmh(demoLeg, mode.key)
        var cruise = DemoSpeedPolicy.cruiseKmh(demoLeg, mode.key)
        var chime = false
        if (limit > 0 && mode == TravelMode.DRIVING && speedCamera != null) {
            val gap = speedCamera - endM
            if (gap in -lenM..500.0) {
                cruise = limit + DemoSpeedPolicy.OVERSPEED_DEMO_MARGIN_KMH
                chime = true
            }
        }
        return LegHazard(
            speedKmh = cruise,
            speedLimitKmh = if (estimatedLimit > 0) estimatedLimit else limit,
            cameraStartM = if (camera != null) (camera - startM).toInt() else -1,
            cameraEndM = if (camera != null) (camera - endM).toInt() else -1,
            cameraLimitKmh = cameraLimit,
            inSchoolZone = inZone,
            schoolStartM = if (inZone) 0 else if (schoolAhead != null) (schoolAhead - startM).toInt() else -1,
            schoolEndM = if (inZone) 0 else if (schoolAhead != null) (schoolAhead - endM).toInt() else -1,
            schoolName = if (inZone) zone?.name.orEmpty() else "",
            overSpeed = chime,
            cameraKind = hazards.filter { it.kind == RouteHazard.KIND_CAMERA && it.distAlongM == camera }
                .firstOrNull()?.cameraKind.orEmpty()
        )
    }

    /**
     * v0.96 (#1): 각 구간의 랜드마크가 그 회전을 지나간 뒤 진행 방위(진출 방위)의 역방향(|Δ| > 90°)이면 지운다.
     * 좌표(방위)를 모르는 랜드마크는 그대로 둔다(지어내지 않는다).
     */
    private fun guardDirectionLandmarks(legs: List<RouteLeg>): List<RouteLeg> {
        if (legs.isEmpty()) return legs
        val pts = legs.map { it.next.locationLat to it.next.locationLng }
        return legs.mapIndexed { i, leg ->
            val lm = leg.next.landmark
            if (lm.isBlank()) leg else {
                val outgoing = com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy.outgoingBearing(pts, i)
                val ok = com.rokid.hud.shared.guide.OutgoingDirectionGuardPolicy.allowed(outgoing, leg.next.landmarkBearingDeg)
                if (ok) leg else leg.copy(next = leg.next.copy(landmark = "", landmarkBearingDeg = Double.NaN))
            }
        }
    }

    /** 경로 위에 들어 있는지(카메라 경고를 이 구간에 띄울 수 있는지). */
    private fun announceFor(next: NavigationStep, distM: Double, speedKmh: Double = Double.NaN, nextCue: String = ""): String? {
        if (next.instruction.isBlank() && next.maneuver.isBlank()) return null
        if (WalkVoiceRules.isArriveManeuver(next.maneuver)) {
            return WalkVoiceRules.arriveText(distM.coerceAtLeast(0.0))
        }
        // v0.76 (DEMO-EVENT-01): 도보·자전거·대중교통 도보 구간은 핵심 전환 이벤트(횡단보도·방향 전환·자전거도로) 중심으로 안내한다.
        val walkLike = mode == TravelMode.WALKING || mode == TravelMode.BICYCLE ||
            (mode == TravelMode.TRANSIT && !TransitVehiclePolicy.isRidingType(next.transitType)) ||
            next.transitType.equals("walk", true) || next.transitType.equals("walking", true)
        if (walkLike) {
            if (WalkEventPolicy.isCrosswalkStep(next.instruction, next.maneuver, next.landmark)) {
                return when {
                    distM <= WalkVoiceRules.CROSSWALK_NOW_M -> WalkVoiceRules.crosswalkNowText(next.maneuver)
                    else -> WalkVoiceRules.crosswalkFarText(distM, next.maneuver)
                }
            }
            if (mode == TravelMode.BICYCLE && WalkEventPolicy.isBicyclePathTransition(next.instruction)) {
                return "자전거도로로 전환합니다. ${WalkVoiceRules.distancePhrase(distM.coerceAtLeast(0.0))} 앞입니다"
            }
            if (!WalkVoiceRules.isTurnManeuver(next.maneuver)) return null
            return when {
                distM <= WalkVoiceRules.NOW_M -> WalkVoiceRules.nowText(next.maneuver)
                distM <= WalkVoiceRules.MID_M -> WalkVoiceRules.nearText(next.maneuver, distM)
                else -> WalkVoiceRules.farText(next.maneuver, distM, next.landmark)
            }
        }
        // v2.27: 차량은 방향전환이 있는 스텝만 사전·시점 두 번 말한다(직진·도착은 침묵).
        // v0.89 (#5·#12): fromRoute 모의주행에도 지하차도 판정(underpass)·방면 지명(landmark)을 넘겨 실주행과 같은 문형으로 읽는다.
        val underpass = UnderpassClassifier.classifyStep(next)
        if (!StepVoiceRules.isGuidanceTurn(next.maneuver, underpass)) return null
        val roadClass = HighwayClassifier.classifyStep(next) ?: RoadClass.GENERAL
        val fork = StepVoiceRules.isHighwayFork(next.maneuver, next.instruction)
        // v0.92 (#3): 회전 지점 좌표로 행정명칭 현행화 좌표 가드를 넘긴다
        // v0.96 (#4): 도로명보다 목적지 지명을 먼저 고르도록 도로명·목적지를 함께 넘긴다(랜드마크는 이미 3경로 가드됨)
        val direction = StepVoiceRules.directionName(
            next.instruction, next.maneuver, next.landmark, underpass, next.locationLat, next.locationLng,
            roadName = next.roadName, destName = destinationName
        )
        return when (StepVoiceRules.stageFor(distM, roadClass, fork, underpass, speedKmh)) {
            StepVoiceRules.Stage.AT_TURN -> StepVoiceRules.atTurnText(next.instruction, next.maneuver, underpass, direction, nextCue)
            StepVoiceRules.Stage.ADVANCE ->
                StepVoiceRules.advanceText(next.instruction, next.maneuver, distM, roadClass, fork, underpass, direction, speedKmh, nextCue)
            null -> null
        }
    }

    /**
     * v0.76 (DEMO-EVENT-01): 모의주행 차선 전환 이벤트 음성 — 공개 차선 자료(LaneInfo·칸 코드)가 있을 때만.
     * 자료가 없는 구간은 아무것도 말하지 않는다(추측 금지).
     */
    private fun laneEventVoice(leg: RouteLeg): String? {
        val s = leg.next
        return if (s.lanes.isNotEmpty()) LaneVoiceGuidancePolicy.textFor(s.maneuver, s.lanes) else null
    }

    /** v0.76 (TRANSIT-MAP-ICON-01): 모의주행 대중교통 경로의 실제 정류장·역 좌표(가까운 순). */
    fun transitPoisAt(elapsedMs: Int): List<TransitMapPoi> {
        if (mode != TravelMode.TRANSIT) return emptyList()
        val pos = positionAt(elapsedMs)
        val all = ArrayList<TransitMapPoi>()
        // 버스 정류장 — 출발지 북쪽 선상에 70m 간격(모의주행 기본 시나리오)
        DEMO_TRANSIT_STOPS.forEachIndexed { i, name ->
            val p = offset(baseLat, baseLng, northM = 120.0 + i * 70.0, eastM = -24.0)
            all.add(TransitMapPoi(TransitMapIconPolicy.KIND_BUS, p.latitude, p.longitude, name))
        }
        // 지하철역 — 환승 구간 부근 동쪽 선상에 150m 간격
        DEMO_SUBWAY_STOPS.forEachIndexed { i, name ->
            val p = offset(baseLat, baseLng, northM = 520.0 + i * 150.0, eastM = 80.0)
            all.add(TransitMapPoi(TransitMapIconPolicy.KIND_SUBWAY, p.latitude, p.longitude, name))
        }
        return TransitMapIconPolicy.visible(all, pos.latitude, pos.longitude)
    }

    /** 안내 문구 — 비어 있으면 방향 표기로 만든다. */
    private fun displayInstruction(step: NavigationStep): String {
        val instr = step.instruction.trim()
        if (instr.isNotEmpty()) return instr
        return if (WalkVoiceRules.isArriveManeuver(step.maneuver)) "목적지 도착"
        else WalkVoiceRules.turnWord(step.maneuver)
    }

    /** 대중교통 표기 — `72번 버스`, `2호선 지하철`. */
    private fun transitLabel(step: NavigationStep): String {
        val type = when {
            step.transitType.contains("bus", true) -> "버스"
            step.transitType.contains("sub", true) || step.transitType.contains("train", true) -> "지하철"
            step.transitType.isBlank() -> "대중교통"
            else -> step.transitType
        }
        val line = step.transitLine.trim()
        if (line.isBlank()) return type
        // 숫자만 있는 노선은 `72번`으로 읽는다(`72번 버스`).
        val numbered = if (line.all { it.isDigit() }) "${line}번" else line
        return "$numbered $type"
    }

    /** 승차·이동 중 표시줄 — v3.7: 현재 정류장/역과 하차할 정류장/역까지 남은 정류장 수. */
    private fun transitInfo(step: NavigationStep, remainingStops: Int, moving: Boolean): String {
        val label = transitLabel(step)
        val unit = TransitStopVoiceRules.unit(TransitBoardingRules.isSubway(step))
        val board = TransitBoardingRules.boardStopName(step)
        val alight = step.alightStop.ifBlank { "" }
        val head = if (moving) "$label 이동 중" else "$label 승차"
        return buildString {
            append(head)
            if (board.isNotBlank()) append(" · 현재 ").append(TransitStopVoiceRules.label(unit, board))
            if (alight.isNotBlank() && remainingStops > 0) {
                append(" · 하차할 ").append(TransitStopVoiceRules.label(unit, alight)).append("까지 ")
                append(remainingStops).append("정거장 남음")
            }
        }
    }

    /**
     * v3.7: 가상 대중교통 표시줄 — 현재 정류장/역과 하차할 정류장/역까지 남은 정류장 수.
     * 예: `72번 버스 이동 중 · 현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 2정거장 남음`
     */
    private fun demoTransitInfo(head: String, unit: String, currentStop: String, alightStop: String, remaining: Int): String {
        val cur = TransitStopVoiceRules.label(unit, currentStop)
        val alight = TransitStopVoiceRules.label(unit, alightStop)
        return when {
            remaining <= 0 -> "$head · 현재 $cur · 여기서 하차"
            remaining == 1 -> "$head · 현재 $cur · 1정거장 남음 · 다음 ${alight}에서 내리세요"
            else -> "$head · 현재 $cur · 하차할 ${alight}까지 ${remaining}정거장 남음"
        }
    }

    private fun isRidingStep(step: NavigationStep): Boolean =
        step.transitType.isNotBlank() &&
            !step.transitType.equals("walk", true) &&
            !step.transitType.equals("walking", true)

    /** 스텝이 하나도 없을 때 쓰는 단일 직진 스텝. */
    private fun syntheticStep(totalM: Double): NavigationStep {
        val dest = routeResult().waypoints.lastOrNull()
        return NavigationStep("직진 — 목적지까지", "straight", totalM, 0.0, dest?.latitude ?: 0.0, dest?.longitude ?: 0.0)
    }

    private fun arrivalStep(totalM: Double): NavigationStep {
        val dest = realRoute?.waypoints?.lastOrNull() ?: Waypoint(baseLat, baseLng)
        return NavigationStep("목적지 도착", "arrive", 0.0, 0.0, dest.latitude, dest.longitude)
    }

    /** 경로선 전체 길이(m). */
    private fun pathLength(points: List<Waypoint>): Double {
        var total = 0.0
        for (i in 0 until points.size - 1) {
            total += distanceM(points[i].latitude, points[i].longitude, points[i + 1].latitude, points[i + 1].longitude)
        }
        return total
    }

    /** 경로선에서 [distM] 위치의 좌표(점 사이 선형 보간). */
    private fun interpolateAt(points: List<Waypoint>, distM: Double): Waypoint {
        if (points.isEmpty()) return Waypoint(baseLat, baseLng)
        if (points.size == 1) return points[0]
        var remain = distM.coerceAtLeast(0.0)
        for (i in 0 until points.size - 1) {
            val leg = distanceM(points[i].latitude, points[i].longitude, points[i + 1].latitude, points[i + 1].longitude)
            if (remain <= leg || i == points.size - 2) {
                val t = if (leg <= 0.0) 0.0 else (remain / leg).coerceIn(0.0, 1.0)
                return Waypoint(
                    points[i].latitude + (points[i + 1].latitude - points[i].latitude) * t,
                    points[i].longitude + (points[i + 1].longitude - points[i].longitude) * t
                )
            }
            remain -= leg
        }
        return points.last()
    }

    // ── 모드별 시나리오 ───────────────────────────────────────────────────

    /** 차량 — 우회전 접근 → 어린이보호구역·단속카메라·과속 → 도착. */
    private fun drivingSegments(): List<DemoSegment> {
        val turnInstruction = "우회전 — 만수사거리"
        // v5.0: 모의주행에서도 신호등 배지·2.5D 차선 분기·터널 아치·급커브/사고다발을 시험한다.
        val lanes = "S,S,R"
        return listOf(
            DemoSegment(
                key = "start", startMs = 0, endMs = 3_000,
                instruction = "직진 — 만수사거리 방면", maneuver = "straight",
                distStartM = 470.0, distEndM = TURN_DISTANCE_M,
                // v0.74 (DEMO-01): 일반도로 50km/h 순항 → 우회전 진입 감속(50→45→38→28→25)
                speedStartKmh = 50f, speedEndKmh = 50f, speedLimitKmh = 50,
                signalState = "green", signalRemainStartSec = 14, signalRemainEndSec = 11, signalLabel = "직진",
                roadName = "만수로",
                voice = GuidanceVoice.START_TEXT
            ),
            DemoSegment(
                key = "turn_500", startMs = 3_000, endMs = 6_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 450.0, distEndM = 300.0,
                speedStartKmh = 50f, speedEndKmh = 45f, speedLimitKmh = 50,
                cameraDistStartM = 480, cameraDistEndM = 470, cameraLimitKmh = 50,
                signalState = "green", signalRemainStartSec = 9, signalRemainEndSec = 6, signalLabel = "직진",
                laneTurns = lanes, roadName = "만수로",
                // v2.27: 사전 안내 1회(약 300미터 앞) — 이후 300m·100m 구간은 읽지 않는다.
                voice = StepVoiceRules.advanceText(
                    turnInstruction, "right", 450.0, RoadClass.GENERAL
                )
            ),
            DemoSegment(
                key = "lane_guide", startMs = 6_000, endMs = 7_500,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 300.0, distEndM = 225.0,
                speedStartKmh = 45f, speedEndKmh = 42f, speedLimitKmh = 50,
                cameraDistStartM = 300, cameraDistEndM = 280, cameraLimitKmh = 50,
                signalState = "red", signalRemainStartSec = 25, signalRemainEndSec = 23, signalLabel = "직진",
                laneTurns = lanes, roadName = "만수로",
                // v0.76 (DEMO-EVENT-01): 차선 전환 이벤트 안내 — 공개 칸 코드(S,S,R)에서만 만든다.
                voice = LaneVoiceGuidancePolicy.textForLaneTurns("right", lanes)
            ),
            DemoSegment(
                key = "turn_300", startMs = 7_500, endMs = 8_500,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 225.0, distEndM = 120.0,
                speedStartKmh = 42f, speedEndKmh = 38f, speedLimitKmh = 50,
                cameraDistStartM = 280, cameraDistEndM = 260, cameraLimitKmh = 50,
                signalState = "red", signalRemainStartSec = 23, signalRemainEndSec = 22, signalLabel = "직진",
                laneTurns = lanes, roadName = "만수로",
                voice = null
            ),
            DemoSegment(
                key = "turn_100", startMs = 8_500, endMs = 11_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 120.0, distEndM = 40.0,
                speedStartKmh = 38f, speedEndKmh = 28f, speedLimitKmh = 50,
                cameraDistStartM = 200, cameraDistEndM = 160, cameraLimitKmh = 50,
                signalState = "red", signalRemainStartSec = 20, signalRemainEndSec = 17, signalLabel = "직진",
                laneTurns = lanes, roadName = "만수로",
                voice = null
            ),
            DemoSegment(
                key = "turn_now", startMs = 11_000, endMs = 13_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 40.0, distEndM = 0.0,
                speedStartKmh = 28f, speedEndKmh = 25f, speedLimitKmh = 50,
                cameraDistStartM = 150, cameraDistEndM = 140, cameraLimitKmh = 50,
                signalState = "red", signalRemainStartSec = 15, signalRemainEndSec = 12, signalLabel = "직진",
                laneTurns = lanes, roadName = "만수로",
                // v2.27: 시점 안내 — 사용자가 지정한 "우회전입니다."
                voice = StepVoiceRules.atTurnText(turnInstruction, "right")
            ),
            DemoSegment(
                key = "zone_ahead", startMs = 13_000, endMs = 16_000,
                instruction = "원이시루 터널 진입", maneuver = "straight",
                distStartM = 80.0, distEndM = 40.0,
                speedStartKmh = 25f, speedEndKmh = 30f, speedLimitKmh = 30,
                cameraDistStartM = 140, cameraDistEndM = 120, cameraLimitKmh = 30,
                schoolZoneDistStartM = 60, schoolZoneDistEndM = 0,
                schoolZoneName = "효제초등학교",
                signalState = "yellow", signalRemainStartSec = -1, signalRemainEndSec = -1, signalLabel = "직진",
                structureKind = "tunnel", structureName = "원이시루 터널", roadName = "만수로",
                voice = "60미터 앞 어린이보호구역, 서행하세요."
            ),
            DemoSegment(
                key = "zone_inside", startMs = 16_000, endMs = 19_000,
                instruction = "직진 — 어린이보호구역 안", maneuver = "straight",
                distStartM = 40.0, distEndM = 30.0,
                speedStartKmh = 30f, speedEndKmh = 38f, speedLimitKmh = 30,
                cameraDistStartM = 120, cameraDistEndM = 70, cameraLimitKmh = 30,
                inSchoolZone = true, schoolZoneDistStartM = 0, schoolZoneDistEndM = 0,
                schoolZoneName = "효제초등학교",
                signalState = "green", signalRemainStartSec = 30, signalRemainEndSec = 27, signalLabel = "직진",
                roadName = "만수로",
                voice = "어린이보호구역입니다. 시속 30킬로미터 이하로 서행하세요."
            ),
            DemoSegment(
                key = "overspeed", startMs = 19_000, endMs = 21_000,
                instruction = "직진 — 전방 단속카메라", maneuver = "straight",
                distStartM = 30.0, distEndM = 10.0,
                speedStartKmh = 38f, speedEndKmh = 38f, speedLimitKmh = 30,
                cameraDistStartM = 70, cameraDistEndM = 10, cameraLimitKmh = 30,
                inSchoolZone = true, schoolZoneDistStartM = 0, schoolZoneDistEndM = 0,
                schoolZoneName = "효제초등학교",
                signalState = "red", signalRemainStartSec = 9, signalRemainEndSec = 6, signalLabel = "직진",
                cautionKind = "accident", cautionText = "사고다발 구간", cautionDistStartM = 600, cautionDistEndM = 300,
                roadName = "만수로",
                voice = "전방 50미터 과속 단속 카메라가 있습니다. 제한속도 30킬로미터입니다.",
                chime = DemoChime.OVERSPEED_WARNING
            ),
            DemoSegment(
                key = "arrive", startMs = 21_000, endMs = 25_000,
                instruction = "목적지 도착", maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 38f, speedEndKmh = 0f, speedLimitKmh = 30,
                voice = GuidanceVoice.ARRIVAL_TEXT,
                arrived = true
            )
        )
    }

    /**
     * v3.1: 기본 대중교통 시나리오의 정류장 목록 — [DEMO_TRANSIT_STOPS] 참고.
     * (초기화 순서 때문에 필드로 복사하지 않고 컴팬니언 값을 바로 쓴다.)
     */
    private val demoTransitStops: List<String> get() = DEMO_TRANSIT_STOPS

    /**
     * 대중교통 — 정류장까지 도보 → 버스 승차 → **정류장 전·후 안내(5→1정거장)** → 하차 후 도보 → 도착.
     *
     * v3.1: 정류장마다 두 구간으로 나누어 실제 주행과 같은 문장을 읽는다.
     *  - 접근: `곧 ○○정류장 지납니다. 하차할 △△정류장까지 N정류장 남았습니다.`
     *  - 통과: `현재 ○○정류장, 하차할 △△정류장까지 M정류장 남았습니다.`
     *  - 하차 정류장 접근: `이번 정류장 ○○에서 하차하세요.`
     */
    private fun transitSegments(): List<DemoSegment> {
        val stops = demoTransitStops
        val alightIndex = stops.size - 1
        // v3.4: 기본 시나리오의 72번 버스 승차 스텝 — 도보 시작·정류장 도착 승차 안내 문장에 쓴다.
        val demoRide = NavigationStep(
            "${stops.first()} 승차 — 72번 버스", "depart", 0.0, 0.0, 0.0, 0.0,
            transitType = "bus", transitLine = "72",
            boardStop = stops.first(), alightStop = stops.last(), stopCount = alightIndex
        )
        // v3.5: 환승 지하철(1호선 인천 방면) — 기본 대중교통 시나리오
        val subwayStops = DEMO_SUBWAY_STOPS
        val subwayAlight = subwayStops.size - 1
        val subwayRide = NavigationStep(
            "${subwayStops.first()}역 승차 — 1호선", "depart", 0.0, 0.0, 0.0, 0.0,
            transitType = "subway", transitLine = "1호선",
            boardStop = subwayStops.first(), alightStop = subwayStops.last(),
            stopCount = subwayAlight, transitDirection = "인천"
        )
        // v3.5: 실시간 도착 안내 — 실제 주행과 **같은 규칙**([TransitArrivalRules])로 문장·HUD 글을 만든다.
        val busArrivalInfo = TransitArrivalInfo(kind = "bus", line = "72", etaSec = 180, stopsLeft = 2)
        val subwayArrivalInfo = TransitArrivalInfo(kind = "subway", line = "1호선", direction = "인천", etaSec = 120)
        val busHud = TransitArrivalRules.hudText(busArrivalInfo)          // 72번 · 3분 후 도착
        val busVoice = TransitArrivalRules.speechText(busArrivalInfo)     // 약 3분 후 72번 버스 도착 예정입니다.
        val subwayHud = TransitArrivalRules.hudText(subwayArrivalInfo)    // 1호선 인천행 · 2분 후
        val subwayVoice = TransitArrivalRules.speechText(subwayArrivalInfo) // 약 2분 후 1호선 인천 방면 열차 도착 예정입니다.
        val subwayUnit = TransitStopVoiceRules.unit(true)
        // v0.98 (#2): 기본 대중교통 시나리오의 하차 후 후속 안내(SSOT) — 버스 하차 후 120m 도보 → 1호선,
        //   지하철 하차 후 100m 도보 → 목적지. 실주행 NavigationManager 와 같은 TransitAfterRidePolicy 문구.
        val busNextAfter = TransitAfterRidePolicy.NextAfterRide(true, 120.0, SummaryBuilder.rideLabel(subwayRide))
        val subwayNextAfter = TransitAfterRidePolicy.NextAfterRide(false, 100.0, "목적지")
        val busAfterSuffix = TransitAfterRidePolicy.alightGuide(busNextAfter)
        val busAfterSpoken = TransitAfterRidePolicy.spokenNextAfterRide(busNextAfter)
        val subwayAfterSuffix = TransitAfterRidePolicy.alightGuide(subwayNextAfter)
        val subwayAfterSpoken = TransitAfterRidePolicy.spokenNextAfterRide(subwayNextAfter)
        val out = ArrayList<DemoSegment>()

        // 1) 정류장까지 도보 — 사람(걷는) 아이콘
        out.add(
            DemoSegment(
                key = "walk_to_stop", startMs = 0, endMs = 2_000,
                instruction = "직진 — 시청앞 정류장", maneuver = "straight",
                distStartM = 120.0, distEndM = 40.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                iconMode = "walking",
                // v3.4: 시작 음성 직후 “도보로 120미터 약 2분 이동 후 시청앞 정류장에서 72번 버스를 타세요.”
                voice = "${GuidanceVoice.START_TEXT} ${TransitBoardingRules.walkToBoardText(demoRide, 120.0)}"
            )
        )
        out.add(
            DemoSegment(
                key = "walk_stop_near", startMs = 2_000, endMs = 3_600,
                instruction = "직진 — 시청앞 정류장", maneuver = "straight",
                distStartM = 40.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 2.0f,
                iconMode = "walking",
                voice = "버스 정류장까지 40미터 남았습니다. 직진하세요."
            )
        )

        // 2) 버스 정류장 도착 — 버스 아이콘 + 실시간 도착 HUD 글(`72번 · 3분 후 도착`)
        val busWaitInfo = demoTransitInfo("72번 버스 승차", TRANSIT_UNIT, stops.first(), stops.last(), alightIndex)
        out.add(
            DemoSegment(
                key = "bus_stop_arrive", startMs = 3_600, endMs = 5_200,
                instruction = "${stops.first()} 승차 — 72번 버스", maneuver = "depart",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 2.0f, speedEndKmh = 0f,
                transitStopInfo = busWaitInfo,
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(stops, 0, alightIndex),
                iconMode = "bus", transitArrivalText = busHud,
                transitType = "bus", transitLine = "72",
                boardStop = stops.first(), alightStop = stops.last(),
                // v3.4: 정류장에 도착하면 승차 대상을 불러 준다.
                // v3.7: 하차할 정류장과 남은 정류장 수도 함께 읽는다.
                voice = "${TransitBoardingRules.arrivedText(demoRide)} 하차할 ${TransitStopVoiceRules.label(TRANSIT_UNIT, stops.last())}까지 ${alightIndex}정류장 남았습니다."
            )
        )
        // 3) 버스 대기 — 정류장 도착 직후 실시간 도착 예정 음성 안내
        out.add(
            DemoSegment(
                key = "bus_wait", startMs = 5_200, endMs = 6_800,
                instruction = "${stops.first()} 승차 — 72번 버스", maneuver = "depart",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 0f, speedEndKmh = 0f,
                transitStopInfo = busWaitInfo,
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(stops, 0, alightIndex),
                iconMode = "bus", transitArrivalText = busHud,
                transitType = "bus", transitLine = "72",
                boardStop = stops.first(), alightStop = stops.last(),
                voice = busVoice
            )
        )
        // v3.7: 정류장 대기 후 도착 임박(잠시 후) + 속도 상승 → 자동 승차 확인.
        //   실제 정책([TransitAutoBoardingPolicy])과 같은 조건(도보 초과 속도·실시간 임박)으로 확인된 흐름을 보여 준다.
        val busSoonHud = TransitArrivalRules.hudText(TransitArrivalInfo(kind = "bus", line = "72", etaSec = 30, stopsLeft = 1))
        out.add(
            DemoSegment(
                key = "bus_board", startMs = 6_800, endMs = 8_000,
                instruction = "${stops.first()} 승차 — 72번 버스", maneuver = "depart",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 0f, speedEndKmh = 28f,
                transitStopInfo = busWaitInfo,
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(stops, 0, alightIndex),
                iconMode = "bus", transitArrivalText = "",
                transitType = "bus", transitLine = "72",
                boardStop = stops.first(), alightStop = stops.last(),
                voice = TransitAutoBoardingRules.confirmedText(demoRide)
            )
        )

        // 4) 72번 버스 승차 — 정류장마다 전·후 안내 (버스 아이콘 유지)
        var t = 8_000
        for (j in 1 until alightIndex) {
            val remainingBefore = alightIndex - j + 1
            val remainingAfter = alightIndex - j
            out.add(
                DemoSegment(
                    key = "bus_ride_before_$j", startMs = t, endMs = t + RIDE_SEGMENT_MS,
                    instruction = "72번 버스 이동 중", maneuver = "straight",
                    distStartM = 0.0, distEndM = 0.0,
                    speedStartKmh = 28f, speedEndKmh = 28f,
                    transitStopInfo = demoTransitInfo("72번 버스 이동 중", TRANSIT_UNIT, stops[j - 1], stops.last(), remainingBefore),
                    transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(stops, (j - 1).coerceAtLeast(0), alightIndex),
                    iconMode = "bus", transitType = "bus", transitLine = "72",
                    boardStop = stops.first(), alightStop = stops.last(),
                    voice = TransitStopVoiceRules.beforeText(TRANSIT_UNIT, stops[j], remainingBefore, stops.last())
                )
            )
            t += RIDE_SEGMENT_MS
            out.add(
                DemoSegment(
                    key = "bus_ride_after_$j", startMs = t, endMs = t + RIDE_SEGMENT_MS,
                    instruction = "72번 버스 이동 중", maneuver = "straight",
                    distStartM = 0.0, distEndM = 0.0,
                    speedStartKmh = 28f, speedEndKmh = 28f,
                    transitStopInfo = demoTransitInfo("72번 버스 이동 중", TRANSIT_UNIT, stops[j], stops.last(), remainingAfter) +
                        (if (remainingAfter <= 1) " · $busAfterSuffix" else ""),
                    transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(stops, j, alightIndex),
                    iconMode = "bus", transitType = "bus", transitLine = "72",
                    boardStop = stops.first(), alightStop = stops.last(),
                    voice = TransitStopVoiceRules.afterText(TRANSIT_UNIT, stops[j], remainingAfter, stops.last()) +
                        (if (remainingAfter <= 1) " $busAfterSpoken" else "")
                )
            )
            t += RIDE_SEGMENT_MS
        }
        out.add(
            DemoSegment(
                key = "bus_alight", startMs = t, endMs = t + RIDE_SEGMENT_MS,
                instruction = "${stops[alightIndex]} 하차", maneuver = "straight",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 28f, speedEndKmh = 4.5f,
                transitStopInfo = "이번 정류장: ${stops[alightIndex]} · 여기서 하차 · $busAfterSuffix",
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(stops, alightIndex, alightIndex),
                iconMode = "bus", transitType = "bus", transitLine = "72",
                boardStop = stops.first(), alightStop = stops.last(),
                voice = TransitStopVoiceRules.alightText(TRANSIT_UNIT, stops[alightIndex], busAfterSpoken)
            )
        )
        t += RIDE_SEGMENT_MS

        // 5) 환승 도보 — 다시 사람(걷는) 아이콘
        out.add(
            DemoSegment(
                key = "transfer_walk", startMs = t, endMs = t + 2_200,
                instruction = "직진 — ${subwayStops.first()}역", maneuver = "straight",
                distStartM = 120.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                iconMode = "walking",
                voice = TransitBoardingRules.walkToBoardText(subwayRide, 120.0)
            )
        )
        t += 2_200

        // 6) 지하철역 도착 — 지하철 아이콘 + 실시간 도착 HUD 글(`1호선 인천행 · 2분 후`)
        val subwayWaitInfo = demoTransitInfo("1호선 지하철 승차", subwayUnit, subwayStops.first(), subwayStops.last(), subwayAlight)
        out.add(
            DemoSegment(
                key = "subway_stop_arrive", startMs = t, endMs = t + 1_600,
                instruction = "${subwayStops.first()}역 승차 — 1호선", maneuver = "depart",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 0f,
                transitStopInfo = subwayWaitInfo,
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(subwayStops, 0, subwayAlight),
                iconMode = "subway", transitArrivalText = subwayHud,
                transitType = "subway", transitLine = "1호선",
                boardStop = subwayStops.first(), alightStop = subwayStops.last(),
                voice = "${TransitBoardingRules.arrivedText(subwayRide)} 하차할 ${TransitStopVoiceRules.label(subwayUnit, subwayStops.last())}까지 ${subwayAlight}정류장 남았습니다."
            )
        )
        t += 1_600
        // 7) 지하철 대기 — 역 도착 직후 실시간 도착 예정 음성 안내
        out.add(
            DemoSegment(
                key = "subway_wait", startMs = t, endMs = t + 1_600,
                instruction = "${subwayStops.first()}역 승차 — 1호선", maneuver = "depart",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 0f, speedEndKmh = 0f,
                transitStopInfo = subwayWaitInfo,
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(subwayStops, 0, subwayAlight),
                iconMode = "subway", transitArrivalText = subwayHud,
                transitType = "subway", transitLine = "1호선",
                boardStop = subwayStops.first(), alightStop = subwayStops.last(),
                voice = subwayVoice
            )
        )
        t += 1_600
        // v3.7: 역 대기 후 도착 임박 + 속도 상승 → 자동 승차 확인
        val subwaySoonHud = TransitArrivalRules.hudText(
            TransitArrivalInfo(kind = "subway", line = "1호선", direction = "인천", etaSec = 45)
        )
        out.add(
            DemoSegment(
                key = "subway_board", startMs = t, endMs = t + 1_200,
                instruction = "${subwayStops.first()}역 승차 — 1호선", maneuver = "depart",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 0f, speedEndKmh = 24f,
                transitStopInfo = subwayWaitInfo,
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(subwayStops, 0, subwayAlight),
                iconMode = "subway", transitArrivalText = "",
                transitType = "subway", transitLine = "1호선",
                boardStop = subwayStops.first(), alightStop = subwayStops.last(),
                voice = TransitAutoBoardingRules.confirmedText(subwayRide)
            )
        )
        t += 1_200

        // 8) 1호선 지하철 승차 — 역마다 전·후 안내 (지하철 아이콘 유지)
        for (j in 1 until subwayAlight) {
            val remainingBefore = subwayAlight - j + 1
            val remainingAfter = subwayAlight - j
            out.add(
                DemoSegment(
                    key = "subway_ride_before_$j", startMs = t, endMs = t + RIDE_SEGMENT_MS,
                    instruction = "1호선 지하철 이동 중", maneuver = "straight",
                    distStartM = 0.0, distEndM = 0.0,
                    speedStartKmh = 24f, speedEndKmh = 24f,
                    transitStopInfo = demoTransitInfo("1호선 지하철 이동 중", subwayUnit, subwayStops[j - 1], subwayStops.last(), remainingBefore),
                    transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(subwayStops, (j - 1).coerceAtLeast(0), subwayAlight),
                    iconMode = "subway", transitType = "subway", transitLine = "1호선",
                    boardStop = subwayStops.first(), alightStop = subwayStops.last(),
                    voice = TransitStopVoiceRules.beforeText(subwayUnit, subwayStops[j], remainingBefore, subwayStops.last())
                )
            )
            t += RIDE_SEGMENT_MS
            out.add(
                DemoSegment(
                    key = "subway_ride_after_$j", startMs = t, endMs = t + RIDE_SEGMENT_MS,
                    instruction = "1호선 지하철 이동 중", maneuver = "straight",
                    distStartM = 0.0, distEndM = 0.0,
                    speedStartKmh = 24f, speedEndKmh = 24f,
                    transitStopInfo = demoTransitInfo("1호선 지하철 이동 중", subwayUnit, subwayStops[j], subwayStops.last(), remainingAfter) +
                        (if (remainingAfter <= 1) " · $subwayAfterSuffix" else ""),
                    transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(subwayStops, j, subwayAlight),
                    iconMode = "subway", transitType = "subway", transitLine = "1호선",
                    boardStop = subwayStops.first(), alightStop = subwayStops.last(),
                    voice = TransitStopVoiceRules.afterText(subwayUnit, subwayStops[j], remainingAfter, subwayStops.last()) +
                        (if (remainingAfter <= 1) " $subwayAfterSpoken" else "")
                )
            )
            t += RIDE_SEGMENT_MS
        }
        out.add(
            DemoSegment(
                key = "subway_alight", startMs = t, endMs = t + RIDE_SEGMENT_MS,
                instruction = "${subwayStops[subwayAlight]} 하차", maneuver = "straight",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 24f, speedEndKmh = 4.5f,
                transitStopInfo = "이번 역: ${subwayStops[subwayAlight]} · 여기서 하차 · $subwayAfterSuffix",
                transitStops = com.rokid.hud.shared.guide.TransitTimelinePolicy.encode(subwayStops, subwayAlight, subwayAlight),
                iconMode = "subway", transitType = "subway", transitLine = "1호선",
                boardStop = subwayStops.first(), alightStop = subwayStops.last(),
                voice = TransitStopVoiceRules.alightText(subwayUnit, subwayStops[subwayAlight], subwayAfterSpoken)
            )
        )
        t += RIDE_SEGMENT_MS

        // 9) 하차 후 도보 — 사람 아이콘 → 도착
        out.add(
            DemoSegment(
                key = "walk_after_ride", startMs = t, endMs = t + 2_000,
                instruction = "직진 — 목적지까지", maneuver = "straight",
                distStartM = 100.0, distEndM = 40.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                iconMode = "walking",
                voice = "내렸습니다. 목적지까지 도보 100미터입니다."
            )
        )
        val arriveStart = t + 2_000
        out.add(
            DemoSegment(
                key = "arrive", startMs = arriveStart, endMs = arriveStart + ARRIVAL_HOLD_MS,
                instruction = "목적지 도착", maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 0f,
                iconMode = "walking",
                voice = GuidanceVoice.ARRIVAL_TEXT,
                arrived = true
            )
        )
        return out
    }

    /** 도보 — 확대 지도 + 1m 단위 도보 음성 + 횡단보도 → 도착. */
    private fun walkingSegments(): List<DemoSegment> {
        val turnInstruction = "우회전 — 스타벅스"
        val crossInstruction = "횡단보도 건너기 — 만수로"
        return listOf(
            DemoSegment(
                key = "start", startMs = 0, endMs = 3_000,
                instruction = "직진 — 인천시청 방면", maneuver = "straight",
                distStartM = 240.0, distEndM = 220.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = GuidanceVoice.START_TEXT
            ),
            DemoSegment(
                key = "walk_far", startMs = 3_000, endMs = 6_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 220.0, distEndM = 120.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.farText("right", 120.0, landmark = "스타벅스")
            ),
            DemoSegment(
                key = "walk_near", startMs = 6_000, endMs = 9_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 120.0, distEndM = 45.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.nearText("right", 45.0)
            ),
            DemoSegment(
                key = "walk_now", startMs = 9_000, endMs = 11_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 45.0, distEndM = 12.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.nowText("right")
            ),
            // v0.76 (DEMO-EVENT-01): 횡단보도 사전 예고 1회 + 직전 1회 — 도보 모의주행 핵심 전환 이벤트
            DemoSegment(
                key = "walk_cross_far", startMs = 11_000, endMs = 13_500,
                instruction = crossInstruction, maneuver = "straight",
                distStartM = 30.0, distEndM = 12.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.crosswalkFarText(30.0)
            ),
            DemoSegment(
                key = "walk_cross_now", startMs = 13_500, endMs = 15_500,
                instruction = crossInstruction, maneuver = "straight",
                distStartM = 12.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.crosswalkNowText()
            ),
            DemoSegment(
                key = "walk_straight", startMs = 15_500, endMs = 18_000,
                instruction = "직진 — 목적지까지", maneuver = "straight",
                distStartM = 130.0, distEndM = 70.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.straightText(70.0, first = false)
            ),
            DemoSegment(
                key = "walk_arrive_near", startMs = 18_000, endMs = 20_000,
                instruction = "직진 — 목적지까지", maneuver = "straight",
                distStartM = 70.0, distEndM = 35.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.arriveText(40.0)
            ),
            DemoSegment(
                key = "arrive", startMs = 20_000, endMs = 24_000,
                instruction = "목적지 도착", maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 0f,
                voice = GuidanceVoice.ARRIVAL_TEXT,
                arrived = true
            )
        )
    }

    /**
     * v0.76 (DEMO-EVENT-01): 자전거 모의주행 — 회전·횡단보도·자전거도로 전환 이벤트 중심 시나리오.
     * 실제 주행과 같은 18km/h 안팍으로 달리며 핵심 전환만 또렷하게 안내한다.
     */
    private fun bicycleSegments(): List<DemoSegment> {
        val crossInstruction = "횡단보도 건너기 — 만수로"
        val turnInstruction = "우회전 — 자전거도로 진입"
        return listOf(
            DemoSegment(
                key = "start", startMs = 0, endMs = 3_000,
                instruction = "직진 — 인천시청 자전거도로", maneuver = "straight",
                distStartM = 200.0, distEndM = 160.0,
                speedStartKmh = 18f, speedEndKmh = 18f, speedLimitKmh = 30,
                voice = GuidanceVoice.START_TEXT
            ),
            DemoSegment(
                key = "bike_cross_far", startMs = 3_000, endMs = 5_500,
                instruction = crossInstruction, maneuver = "straight",
                distStartM = 30.0, distEndM = 12.0,
                speedStartKmh = 18f, speedEndKmh = 16f, speedLimitKmh = 30,
                voice = WalkVoiceRules.crosswalkFarText(30.0)
            ),
            DemoSegment(
                key = "bike_cross_now", startMs = 5_500, endMs = 7_000,
                instruction = crossInstruction, maneuver = "straight",
                distStartM = 12.0, distEndM = 0.0,
                speedStartKmh = 16f, speedEndKmh = 14f, speedLimitKmh = 30,
                voice = WalkVoiceRules.crosswalkNowText()
            ),
            DemoSegment(
                key = "bike_turn_far", startMs = 7_000, endMs = 9_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 120.0, distEndM = 45.0,
                speedStartKmh = 14f, speedEndKmh = 12f, speedLimitKmh = 30,
                voice = WalkVoiceRules.farText("right", 120.0, landmark = "자전거도로")
            ),
            DemoSegment(
                key = "bike_turn_near", startMs = 9_000, endMs = 10_500,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 45.0, distEndM = 12.0,
                speedStartKmh = 12f, speedEndKmh = 10f, speedLimitKmh = 30,
                voice = WalkVoiceRules.nearText("right", 45.0)
            ),
            DemoSegment(
                key = "bike_turn_now", startMs = 10_500, endMs = 12_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 12.0, distEndM = 0.0,
                speedStartKmh = 10f, speedEndKmh = 9f, speedLimitKmh = 30,
                voice = WalkVoiceRules.nowText("right")
            ),
            DemoSegment(
                key = "bike_path", startMs = 12_000, endMs = 15_000,
                instruction = "자전거도로 전환 — 경인아라뱃길", maneuver = "straight",
                distStartM = 80.0, distEndM = 40.0,
                speedStartKmh = 9f, speedEndKmh = 18f, speedLimitKmh = 30,
                voice = "자전거도로로 전환합니다. 자전거 전용 도로로 합류하세요."
            ),
            DemoSegment(
                key = "bike_arrive_near", startMs = 15_000, endMs = 18_000,
                instruction = "직진 — 목적지까지", maneuver = "straight",
                distStartM = 40.0, distEndM = 20.0,
                speedStartKmh = 18f, speedEndKmh = 12f, speedLimitKmh = 30,
                voice = WalkVoiceRules.arriveText(30.0)
            ),
            DemoSegment(
                key = "arrive", startMs = 18_000, endMs = 22_000,
                instruction = "목적지 도착", maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 12f, speedEndKmh = 0f, speedLimitKmh = 30,
                voice = GuidanceVoice.ARRIVAL_TEXT,
                arrived = true
            )
        )
    }

    /**
     * v2.26: 실제 경로 재생 중 내 위치 — 지금 구간의 거리 진행률대로 경로선을 따라간다.
     * (도착 구간에서는 마지막 점에 머문다 — 도착했는데 화살표가 계속 움직이지 않게)
     */
    private fun realPositionAt(elapsedMs: Int): Waypoint {
        val points = routeResult().waypoints
        if (points.size < 2) return points.firstOrNull() ?: Waypoint(baseLat, baseLng)
        if (elapsedMs >= arriveMs) return points.last()
        val index = segmentIndexAt(elapsedMs)
        val leg = routeLegs.getOrNull(index) ?: return points.last()
        val seg = segments.getOrNull(index) ?: return points.last()
        val d = leg.startM + (leg.endM - leg.startM) * seg.progress(elapsedMs).toDouble()
        return interpolateAt(points, d)
    }

    /** v0.83 (DEMO-SIGNBOARD-HWY-ADMIN-01): 지금 시각의 고속도로 안내 객체 — 행정동 라벨 표기에 쓴다. */
    fun highwayGuideAt(elapsedMs: Int): HighwayGuide? {
        if (mode != TravelMode.DRIVING || realRoute == null) return null
        val idx = segments.indexOfFirst { it.startMs <= elapsedMs && elapsedMs < it.endMs }
        val i = if (idx < 0) routeLegs.lastIndex else idx
        val leg = routeLegs.getOrNull(i) ?: return null
        return V53HighwayGuidancePolicy.guideFor(leg.next, routeLegs.getOrNull(i + 1)?.next, routeLegs.getOrNull(i - 1)?.next)
    }

    /**
     * v2.26: 지금 진행 방위(도) — 안경 지도 회전·자차 화살표 기준.
     * 경로선을 따라가므로 1.5초 뒤 위치와의 방위를 쓴다(실제 GPS 방위 대신).
     */
    fun headingAt(elapsedMs: Int): Float {
        val a = positionAt(elapsedMs)
        val b = positionAt((elapsedMs + HEADING_LOOKAHEAD_MS).coerceAtMost(finishMs))
        if (a.latitude == b.latitude && a.longitude == b.longitude) {
            // 도착 등으로 멈춰 있으면 직전 진행 방위를 유지한다.
            val prev = positionAt((elapsedMs - 3_000).coerceAtLeast(0))
            if (prev.latitude == a.latitude && prev.longitude == a.longitude) return 0f
            return headingDeg(prev.latitude, prev.longitude, a.latitude, a.longitude).toFloat()
        }
        return headingDeg(a.latitude, a.longitude, b.latitude, b.longitude).toFloat()
    }

    /** 두 좌표 사이 나침반 방위(0=북, 90=동). */
    fun headingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val north = (lat2 - lat1) * METERS_PER_DEG_LAT
        val east = (lng2 - lng1) * METERS_PER_DEG_LAT * cos(Math.toRadians((lat1 + lat2) / 2.0))
        if (north == 0.0 && east == 0.0) return 0.0
        var deg = Math.toDegrees(kotlin.math.atan2(east, north)) % 360.0
        if (deg < 0.0) deg += 360.0
        return deg
    }

    /**
     * 그 시각의 차량·도보 위치(경로선 위) — 안경 지도 화살표가 실제로 움직이는 것처럼 보이게 한다.
     * 경로선을 따라 전체 시간에 비례해 이동한다(도착 뒤에는 마지막 점).
     */
    fun positionAt(elapsedMs: Int): Waypoint {
        if (realRoute != null) return realPositionAt(elapsedMs)
        val points = routeResult().waypoints
        if (points.size < 2) return points.firstOrNull() ?: Waypoint(baseLat, baseLng)
        val fraction = (elapsedMs.toFloat() / finishMs.coerceAtLeast(1)).coerceIn(0f, 1f)
        val legs = ArrayList<Double>(points.size - 1)
        var total = 0.0
        for (i in 0 until points.size - 1) {
            val d = distanceM(points[i].latitude, points[i].longitude, points[i + 1].latitude, points[i + 1].longitude)
            legs.add(d)
            total += d
        }
        if (total <= 0.0) return points.first()
        var remain = total * fraction
        for (i in legs.indices) {
            if (remain <= legs[i] || i == legs.size - 1) {
                val t = (remain / legs[i].coerceAtLeast(0.001)).coerceIn(0.0, 1.0)
                return Waypoint(
                    points[i].latitude + (points[i + 1].latitude - points[i].latitude) * t,
                    points[i].longitude + (points[i + 1].longitude - points[i].longitude) * t
                )
            }
            remain -= legs[i]
        }
        return points.last()
    }

    /** 두 좌표 사이 거리(m) — 위경도 근사. */
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * METERS_PER_DEG_LAT
        val dLng = (lng2 - lng1) * METERS_PER_DEG_LAT * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
    }

    /** 시작 좌표에서 북쪽/동쪽으로 오프셋한 좌표(위경도). */
    private fun offset(lat: Double, lng: Double, northM: Double, eastM: Double): Waypoint {
        val dLat = northM / METERS_PER_DEG_LAT
        val dLng = eastM / (METERS_PER_DEG_LAT * cos(Math.toRadians(lat)))
        return Waypoint(lat + dLat, lng + dLng)
    }
}

/**
 * v2.26: 실제 경로의 한 구간 — 경로 시작부터의 거리 범위([startM]~[endM])와
 * 그 구간이 끝날 때 안내할 스텝([next]), 압축 타임라인에서의 시각([startMs]~[endMs]).
 */
private data class RouteLeg(
    val startM: Double,
    val endM: Double,
    val next: NavigationStep,
    val riding: Boolean,
    /** v3.1: 이 구간에서 타고 있는 승차 스텝(정류장 목록·노선명) — 도보 구간은 null. */
    val ride: NavigationStep? = null,
    /** v3.1: 정류장 전·후 안내로 나눈 구간이면 그 음성 문장 */
    val voice: String? = null,
    /** v3.1: 정류장 전·후 안내로 나눈 구간의 표시줄 */
    val transitInfo: String = "",
    val startMs: Int = 0,
    val endMs: Int = 0,
    /** v0.74 (DEMO-01): 이 구간을 달리는 도로 구분(`highway`|`general`)과 이름 — 적정 속도 계산용 */
    val roadClass: String = "",
    val roadName: String = "",
    /** v0.88 (DEMO-REALROUTE-TRANSIT-STOPS-01): 승차 구간의 현재 정류장/역 인덱스(정류장 단위로 나뉜 하위 구간). 모르면 -1. */
    val transitCursor: Int = -1
)

