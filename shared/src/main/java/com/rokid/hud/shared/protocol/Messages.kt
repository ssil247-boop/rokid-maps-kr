package com.rokid.hud.shared.protocol

data class StateMessage(
    val latitude: Double,
    val longitude: Double,
    val bearing: Float,
    val speed: Float,
    val accuracy: Float,
    val speedLimitKmh: Int = -1,
    val distToNextStep: Double = -1.0,
    val overSpeed: Boolean = false,
    /** 대중교통 승차 중 현재 통과/접근 정류장·역과 하차까지 남은 정거장 수 (없으면 빈 문자열) */
    val transitStopInfo: String = "",
    /** 현재 안내 모드 — 대중교통 경로의 도보 구간에서는 "walking" (빈 문자열이면 안경의 이전 값 유지) */
    val travelMode: String = "",
    /** GPS 수신 품질 — good | poor(실내·음영) | none(위치 없음). 안경 상태줄 "GPS:수신불량" 표시용 */
    val gpsQuality: String = "",
    /** 전방 과속 단속 카메라까지 거리(m) — 500m 안에 없으면 -1 */
    val cameraDistM: Int = -1,
    /** 전방 카메라/도로의 제한속도(km/h) — 모르면 -1 */
    val cameraLimitKmh: Int = -1,
    /** v2.15: 구간단속 구간 안에 있을 때 종점까지 남은 거리(m) — 구간 밖이면 -1 */
    val sectionRemainingM: Int = -1
)

data class Waypoint(
    val latitude: Double,
    val longitude: Double
)

/**
 * 차선 안내 한 칸. directions 는 그 차선에서 가도 되는 방향들
 * (straight | left | right | slight_left | slight_right | sharp_left | sharp_right | uturn).
 * valid=false 면 이번 회전에 쓸 수 없는 차선이다.
 */
data class LaneInfo(
    val directions: List<String>,
    val valid: Boolean = true
)

data class RouteMessage(
    val waypoints: List<Waypoint>,
    val totalDistance: Double,
    val totalDuration: Double,
    val mode: String = "driving"
)

data class StepMessage(
    val instruction: String,
    val maneuver: String,
    val distance: Double,
    val transitType: String = "",
    val transitLine: String = "",
    val boardStop: String = "",
    val alightStop: String = "",
    val stopCount: Int = 0,
    val departTime: String = "",
    val arriveTime: String = "",
    /** Real-time boarding info from public transit APIs (e.g. "실시간 3분 후 도착"). */
    val realtime: String = "",
    /** 회전 지점 주변 대표 상점/건물 이름 */
    val landmark: String = "",
    /** 차선 안내 (진입 차선 순서) */
    val lanes: List<LaneInfo> = emptyList()
)

data class NotificationMessage(
    val title: String?,
    val text: String?,
    val packageName: String?,
    val timeMs: Long
)

data class SettingsMessage(
    val ttsEnabled: Boolean,
    val useImperial: Boolean = false,
    val useMiniMap: Boolean = false,
    val miniMapStyle: String = "strip",
    val streamNotifications: Boolean = true,
    val showUpcomingSteps: Boolean = false,
    val showTurnAlert: Boolean = false,
    val tileCacheSizeMb: Int = 100,
    val showSpeed: Boolean = true,
    val showSpeedLimit: Boolean = true,
    val travelMode: String = "driving",
    val overspeedAlert: Boolean = true,
    /** v2.14: 과속 시 상세 TTS 없이 '띠링띠링' 경고음만 울릴지(폰 앱 설정) */
    val overspeedChimeOnly: Boolean = true,
    /** v2.20: 지도 표시 방식 — "road"(도로 단선 지도, 기본) | "route_hud"(순수 경로선 HUD: 타일 없이 경로선만) */
    val mapStyle: String = "road"
)

data class WifiCredsMessage(
    val ssid: String,
    val passphrase: String,
    val enabled: Boolean
)

data class TileRequestMessage(val id: String, val z: Int, val x: Int, val y: Int)

data class TileResponseMessage(val id: String, val data: String?)

data class StepInfo(
    val instruction: String,
    val maneuver: String,
    val distance: Double,
    val transitType: String = "",
    val transitLine: String = "",
    val boardStop: String = "",
    val alightStop: String = "",
    val stopCount: Int = 0,
    val departTime: String = "",
    val arriveTime: String = "",
    val realtime: String = "",
    val landmark: String = "",
    val lanes: List<LaneInfo> = emptyList()
)

data class StepsListMessage(
    val steps: List<StepInfo>,
    val currentIndex: Int
)

/** One key point on the route summary (depart, major turn, transfer, arrival, ...). */
data class SummaryPoint(
    val kind: String,
    val title: String,
    val detail: String,
    val distance: Double = 0.0
)

data class SummaryMessage(
    val points: List<SummaryPoint>,
    val mode: String = "driving",
    val totalDistance: Double = 0.0,
    val totalDuration: Double = 0.0,
    /**
     * 대중교통 여정 한 줄 요약 — 안경 요약 화면 상단에 표시한다.
     * 예: "도보 240m → 72번 버스(5정거장) → 도보 120m → 15번 버스(3정거장) → 도보 180m"
     * (차량·도보 경로에서는 빈 문자열)
     */
    val chain: String = "",
    /** 대중교통 총 요금(원) — 모르면 0. 안경 요약 화면 헤더에 표시한다. */
    val fareWon: Int = 0
)

/** 음성 목적지 안내: 폰 → 안경 상태 표시 */
data class VoicePromptMessage(
    /** listening | searching | confirm | starting | error | idle */
    val state: String,
    val destination: String = "",
    /** driving | transit | walking */
    val mode: String = "driving",
    val message: String = ""
)

/** 음성 목적지 안내: 안경 → 폰 제어 (retry | cycle | start | cancel) */
data class VoiceActionMessage(
    val action: String,
    /** cycle/start 시 안경이 고른 이동 수단 (없으면 폰이 유지) */
    val mode: String = ""
)

/**
 * v2.16: 안경 지도에 **점 + 짧은 이름**으로 표시할 주요 지점 한 곳.
 * 관공서(경찰서·소방서·구청)·역/터미널·주요 교차로·인터넷상 유명한 지점만 담는다(최대 5개).
 */
data class LandmarkItem(
    val lat: Double,
    val lng: Double,
    val name: String,
    /** police | fire | townhall | station | junction | famous | hospital | government ... */
    val kind: String = ""
)

/** 폰 → 안경: 현재 위치 주변 주요 지점 목록(가까운·중요한 순, 최대 5개) */
data class LandmarksMessage(val items: List<LandmarkItem>)

data class ApkStartMessage(val totalSize: Long, val totalChunks: Int)
data class ApkChunkMessage(val index: Int, val data: String)
data class ApkEndMessage(val placeholder: Boolean = true)
