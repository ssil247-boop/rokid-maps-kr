package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.LandmarkItem
import com.rokid.hud.shared.protocol.FuelStationItem
import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.StepInfo
import com.rokid.hud.shared.protocol.SummaryPoint
import com.rokid.hud.shared.protocol.Waypoint

enum class MapLayoutMode {
    FULL_SCREEN,
    SMALL_CORNER,
    /** Key points summary screen (departure, turns, transfers, arrival) */
    SUMMARY,
    /** Phone-controlled: 25% map strip at bottom, direction+distance text, no notifications */
    MINI_BOTTOM,
    /** Phone-controlled: bottom 25% split — map on left, directions on right, no notifications */
    MINI_SPLIT,
    /**
     * v3.0: 하단 3분할 AR HUD (기본) — 상단 2/3 완전 비움, 하단 1/3 만 3열로:
     * 왼쪽 = 원형 속도 게이지·제한속도 표지·자동차+도착 예정 시각,
     * 가운데 = 차선 화살표 열·회전 아이콘+남은 거리·도로/진입 안내명+배지,
     * 오른쪽 = 건물 없이 도로선·경로선·내 차 화살표·단속카메라/신호 점만 띄우는 초미니 지도.
     */
    BOTTOM_TRIPLE
}

data class NotificationItem(
    val title: String?,
    val text: String?,
    val packageName: String?,
    val timeMs: Long
)

data class HudState(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val bearing: Float = 0f,
    val speed: Float = 0f,
    val accuracy: Float = 0f,
    val waypoints: List<Waypoint> = emptyList(),
    /** v3.8: 도보 구간 세그먼트 범위(`"0-14,32-40"`) — 도보 구간을 점선으로 그리는 데 쓴다 */
    val walkRanges: String = "",
    /** v5.9 (8): 실시간 교통 혼잡 구간(`"0-12:3,13-20:2"`) — 미니맵에 혼잡 구간을 다르게 그린다 */
    val trafficRanges: String = "",
    val totalDistance: Double = 0.0,
    val totalDuration: Double = 0.0,
    val instruction: String = "",
    val maneuver: String = "",
    val stepDistance: Double = 0.0,
    val transitType: String = "",
    val transitLine: String = "",
    val boardStop: String = "",
    val alightStop: String = "",
    val stopCount: Int = 0,
    val departTime: String = "",
    val arriveTime: String = "",
    /** 실시간 도착 정보 (예: "실시간 약 3분 후 도착 · 성수행") */
    val realtime: String = "",
    /** 대중교통 승차 중 현재 정류장/역과 하차까지 남은 정거장 (예: "이번 역: 교대역 · 하차까지 2정거장") */
    val transitStopInfo: String = "",
    /** 회전 지점 주변 대표 상점/건물 이름 */
    val landmark: String = "",
    /**
     * v2.21: **다음 회전** 정보 — 스텝의 maneuver 는 그 스텝 시작 지점의 회전이라 걷는 동안 쓰면 지나온 회전이 된다.
     * 폰이 다음 스텝의 방향·안내 문장·랜드마크를 함께 보내 주면 도보 화면은 그것을 화살표·문장으로 보여 준다.
     * (비어 있으면 기존처럼 현재 스텝 값을 그대로 쓴다 — 구버전 폰과도 같이 동작한다)
     */
    val nextManeuver: String = "",
    val nextInstruction: String = "",
    val nextLandmark: String = "",
    /** 차선 안내 (진입 차선 순서) */
    val lanes: List<LaneInfo> = emptyList(),
    val notifications: List<NotificationItem> = emptyList(),
    /** v3.0: 기본 표시 모드 = 하단 3분할 AR HUD (안경 터치로 전체/코너/요약 순환 유지) */
    val layoutMode: MapLayoutMode = MapLayoutMode.BOTTOM_TRIPLE,
    val ttsEnabled: Boolean = false,
    val useImperial: Boolean = false,
    val streamNotifications: Boolean = true,
    val showUpcomingSteps: Boolean = false,
    val allSteps: List<StepInfo> = emptyList(),
    val currentStepIndex: Int = 0,
    val batteryLevel: Int = -1,
    /** v6.2: 배터리 잔량을 마지막으로 받은 시각(ms, 0이면 모름) — 5분 이상 오래되면 `--%` 표시 */
    val batteryUpdatedAtMs: Long = 0L,
    /** v6.2 G11: 폰 배터리 잔량(0~100, 모르면 -1) — 안경 상단 우측에 함께 표시 */
    val phoneBatteryPct: Int = -1,
    /** v6.2 H01: 폰 TTS 가 말하는 중인지 — true 면 안경 자체 TTS 는 이중 발화하지 않는다 */
    val phoneTtsActive: Boolean = true,
    /** v6.3: 경로·안내 전송 세대 번호 — 놓치면 resync 로 다시 받는다(0=구버전 폰) */
    val guideSeq: Int = 0,
    /** v6.3: 폰이 길안내 중이라고 알려 왔는지 — 안경이 경로·안내를 놓쳤을 때 resync 판정 */
    val guideActive: Boolean = false,
    /** v6.3 지시 2: 도착 완료 화면 요약 줄 — `12분 · 664m · 886걸음 · 35kcal` */
    val arrivalSummary: String = "",
    /** v6.3 지시 2: 도착 완료 화면 친환경 한 줄 */
    val arrivalEco: String = "",
    /** v6.3 지시 9: 내릴 역 직전 알림 문구 — `내리세요 · 시청역` (없으면 생략) */
    val alightAlert: String = "",
    /** v6.7 (2): 방금 음성 제보한 이동식 카메라 HUD 표시 신호 */
    val mobileCameraNotice: Boolean = false,
    /** v6.7 (5): 통행료 출처 — `tmap`(경로 요금) | `estimate`(예상 요금 · 출처 미확인) | "" */
    val tollFareSource: String = "",
    /** v6.7 (7): 고속도로 이정표 직렬화 문자열 — `HighwaySignboardPolicy.decode` 로 읽는다 */
    val highwayAheads: String = "",
    /** v6.3 지시 4: 안경 화면 밝기 자동 커브 설정 */
    val brightnessAuto: Boolean = true,
    val brightnessStrength: Float = 1.0f,
    /** v6.3 지시 9: 지하철 HUD 글자 크게·음성 */
    val subwayTextBig: Boolean = false,
    val subwayVoice: Boolean = true,
    val btConnected: Boolean = false,
    /** v6.4.1: BT 소켓은 붙었지만 3초 안에 폰의 유효 JSON 응답이 없어 닫은 상태 — `서버 미응답` 표시 */
    val btHandshakeFailed: Boolean = false,
    val wifiConnected: Boolean = false,
    val speedLimitKmh: Int = -1,
    val distToNextStep: Double = -1.0,
    val overSpeed: Boolean = false,
    val showTurnAlert: Boolean = false,
    val tileCacheSizeMb: Int = 100,
    val showSpeed: Boolean = true,
    val showSpeedLimit: Boolean = true,
    val travelMode: String = "driving",
    val overspeedAlert: Boolean = true,
    /** v2.14: 과속 시 상세 음성 없이 '띠링띠링' 경고음만(폰 앱 설정을 프로토콜로 받아 둔다) */
    val overspeedChimeOnly: Boolean = true,
    /** v2.20: 지도 표시 방식 — "road"(도로 단선 지도, 기본) | "route_hud"(순수 경로선 HUD) */
    val mapStyle: String = HudRenderPolicy.MAP_STYLE_ROAD,
    /** Route summary: key points for the glasses summary screen */
    val summaryPoints: List<SummaryPoint> = emptyList(),
    val summaryMode: String = "driving",
    val summaryTotalDistance: Double = 0.0,
    val summaryTotalDuration: Double = 0.0,
    /** 대중교통 여정 한 줄 요약 (예: "도보 240m → 72번 버스(5정거장) → …") */
    val summaryChain: String = "",
    /** 대중교통 총 요금(원) — 모르면 0. 요약 화면 헤더에 표시 */
    val summaryFareWon: Int = 0,
    /** GPS 수신 품질 — good | poor | none (빈 값이면 좌표·정확도로 판단) */
    val gpsQuality: String = "",
    /** 전방 과속 단속 카메라까지 거리(m) — 500m 안에 없으면 -1 */
    val cameraDistM: Int = -1,
    /** 전방 카메라/도로의 제한속도(km/h) — 모르면 -1 */
    val cameraLimitKmh: Int = -1,
    /** v3.6: 전방 카메라가 사용자 제보 이동식 단속 카메라인지 */
    val cameraIsMobile: Boolean = false,
    /** v2.15: 구간단속 구간 안에 있을 때 종점까지 남은 거리(m) — 구간 밖이면 -1 */
    val sectionRemainingM: Int = -1,
    /** v2.22: 구간단속 구간 안 평균 속도(km/h) — 구간 밖이면 -1 */
    val sectionAvgKmh: Float = -1f,
    /** v2.22: 전방 어린이보호구역까지 거리(m) — 없으면 -1 */
    val schoolZoneDistM: Int = -1,
    /** v2.22: 전방/현재 어린이보호구역 이름 (예: "효제초등학교 어린이보호구역") */
    val schoolZoneName: String = "",
    /** v2.22: 지금 어린이보호구역 안인지 */
    val inSchoolZone: Boolean = false,
    /** v2.22: 주변 주유소·충전소(가격 포함) — 지도에 가격 라벨로 그린다 */
    val fuelStations: List<FuelStationItem> = emptyList(),
    /** v2.22: 주유소 유종 키(gasoline|diesel|lpg|ev) */
    val fuelKind: String = "",
    /** v2.22: HUD 좌우 위치 조정(px) */
    val hudOffsetX: Int = 0,
    /** v2.22: 과속 판정 허용 속도(제한속도 +N km/h) */
    val overspeedToleranceKmh: Int = 3,
    /**
     * v2.16: 지도에 점 + 짧은 이름으로 표시할 주요 지점(관공서·역·주요 교차로·유명 지점).
     * 폰이 현재 위치 주변에서 골라 보낸 최대 5곳이 중요도 순으로 들어온다.
     */
    val landmarks: List<LandmarkItem> = emptyList(),
    /** v2.24: 다음 회전(교차로) 지점 위도 — 교차로 집중 지도 중심. 모르면 0 */
    val turnLat: Double = 0.0,
    /** v2.24: 다음 회전(교차로) 지점 경도 */
    val turnLng: Double = 0.0,
    /**
     * v2.27: 지금 주행 중인 도로 구분 — `highway`(고속도로·자동차전용도로) | `general`(일반도로) | "".
     * `highway` 이면 HUD 상단에 `고속도로` 배지를 띄우고 교차로 집중 확대를 완만하게 한다.
     */
    val roadClass: String = "",
    /** v2.27: 지금 주행 중인 도로명(예: `경부고속도로`) — 배지 옆 표시. 모르면 빈 문자열 */
    val roadName: String = "",
    /**
     * v2.28: 좌·우회전 차선 칸 코드(`L,L,-,-`) — 하단 회전 화살표 옆 차선 박스를 그린다.
     * L 좌회전 · R 우회전 · U 유턴 · S 직진 · `-` 이번 회전에 쓸 수 없는 칸.
     */
    val laneTurns: String = "",
    /** v0.73 (LANE-01): 차선 자료가 검증된 공개 자료(OSM turn:lanes·경로 API)인지 — false 면 차선 화살표를 그리지 않는다 */
    val lanePublic: Boolean = false,
    /** v0.73 (CENTER-01): 가운데 보조 줄 — 중간 경유 지점 이름(예: `가정교차로 · 계산역`). 없으면 빈 문자열 */
    val viaPoints: String = "",
    /**
     * v2.28: 지하차도 안내 — `enter`(지하차도 진입) | `side`(우측 옆길) | `side_left`(좌측 옆길).
     * 빈 문자열이면 지하차도와 무관한 구간이다.
     */
    val underpass: String = "",
    /** v2.28: 지하차도 이름(예: `문학지하차도`) — 배지에 함께 보여 준다. */
    val underpassName: String = "",
    /** v2.28: 고속도로 진입 — `enter`(진입 배지) | `caution`(하단 경고 밴드). 빈 문자열이면 해당 없음 */
    val highwayEntry: String = "",
    /** v4.6: 지하차도 밖 구조물 진입 예고 — `overpass` | `tunnel` | `exit` | `merge`. 없으면 빈 문자열 */
    val structureKind: String = "",
    /** v4.6: 구조물 이름(예: `원이시루 터널`) — 모르면 빈 문자열 */
    val structureName: String = "",
    /** v3.0: 도착까지 남은 예상 시간(분) — 하단 3분할 왼쪽 `🚗 HH:MM` 도착 예정 시각. 모르면 -1 */
    val etaMinutes: Int = -1,
    /** v3.2: 다다음 회전 예고 — 방향(`left`·`right`·`uturn`)과 현재 회전 지점부터의 거리(m). 없으면 빈 문자열·-1 */
    val nextTurnManeuver: String = "",
    val nextTurnDistM: Int = -1,
    /** v6.8: 연속 회전 주의요망 — 가운데 칸 `주의요망` 배지 + 진한 방향 표시 */
    val nextTurnCaution: Boolean = false,
    /** v0.69 (6): 현재 주행 위치/도로명 강화 표시 — 고속도로명(`경부고속도로`) 또는 `인천 서구 가정동` */
    val locationLabel: String = "",
    /** v0.69 (8): 출발지·도착지 상세 명칭(건물명·관공서명·주차장명 + 행정동) */
    val originDetail: String = "",
    val destDetail: String = "",
    /** v0.69 (8): 출발지·도착지 건물 외곽선 폴리곤 — `PlaceOutlineCodec` 형식 */
    val originOutline: String = "",
    val destOutline: String = "",
    /** v0.70 (휴게소-01): 전방 고속도로 휴게소 이름·남은 거리·표시 한 줄 */
    val restAreaName: String = "",
    val restAreaDistM: Int = -1,
    val restAreaText: String = "",
    /** v0.71 (SIGN-01): 교차로 임박 시 상단 간판형 도로 방면 이정표지판(`SignBoardPolicy.encode`) */
    val signBoard: String = "",
    /** v0.71 (EYE-01): 배터리 절약 + 눈 피로 방지 모드 비트 — 0 OFF, 1 직선 최소 표시, 2 테두리+디밍, 3 둘 다 */
    val eyeMode: Int = 0,
    /** v0.71 (EYE-01): 20분 연속 사용 휴식 알림 짧은 배지 문구 */
    val eyeBadge: String = "",
    /**
     * v3.5: 하단 3분할 HUD 왼쪽 아이콘 모드 — `driving`(승용차) | `walking`(사람) | `bus` | `subway`.
     * 빈 문자열이면 [travelMode] 로 추정한다(구버전 폰 호환).
     */
    val iconMode: String = "",
    /** v3.5: 대중교통 실시간 도착 HUD 한 줄 (예: "72번 · 3분 후 도착", "1호선 인천행 · 2분 후") */
    val transitArrivalText: String = "",
    /** v5.3: 대중교통 승차 안내 한 줄 — `🚏 시청앞 정류장 · 72번 버스 탑승` / `🚇 인천역 · 1호선 인천 방면 탑승` */
    val transitBoardText: String = "",
    /** v5.3: 고속도로·IC/JC 진입·진출 안내 한 줄 — 예: `서인천IC · 경인고속도로 진입 · 서울 방면` */
    val highwayGuide: String = "",
    /** v5.3: 고속도로 안내 종류 — `enter`|`exit`|`jc`|`ic`|`toll`|`direction` */
    val highwayGuideKind: String = "",
    /** v6.8: 고속도로 출구 좌/우(`left`|`right`) — 출구 그림 방향 */
    val highwayGuideSide: String = "",
    /** v5.4: 순정 내비 알림 연동 모드 — true 면 안경이 연동 전용 HUD(상단 배터리·단속 칩, 가운데 60% 비움/보조 차선, 하단 3분할)를 그린다 */
    val mirrorMode: Boolean = false,
    /** v5.4: 연동 출처 — `naver` | `tmap` | `kakao` */
    val mirrorSource: String = "",
    /** v5.4: 순정 알림 도착 예정 문구 (예: `도착 19:12`) */
    val mirrorEtaText: String = "",
    /** v5.4: 순정 알림 남은 시간·거리 (예: `남은 38분 · 24.5km`) */
    val mirrorRemainText: String = "",
    /** v5.4: 회전 300m 이내 보조 차선 힌트 (예: `우회전 3·4차선 (보조 참고)` / `우회전 → 우측 차선`) */
    val mirrorLaneHint: String = "",
    /** v5.4: 보조 차선 4칼 코드 (예: `S,S,R,R`) */
    val mirrorLaneCodes: String = "",
    /** v5.4: 상단 중앙 단속/공사 칩 문구 (순정 알림 1순위 → 경찰청 DB·로컬 DB 보완) */
    val mirrorChipText: String = "",
    /** v5.4: 상단 칩 종류 — `camera_noti` | `camera_db` | `mobile` | `construction` | `school` | `section` | `caution` */
    val mirrorChipKind: String = "",
    /** v5.6: 연동 모드 Heading-Up 미니맵 ON/OFF — false 면 오른쪽에 v5.4 도착 시각·남은 시간·나침반 */
    val mirrorMiniMap: Boolean = true,
    /** v5.6: 교차로/고속도로 분기 상세 박스 종류 — `junction` | `highway` | ""(숨김) */
    val mirrorBoxKind: String = "",
    /** v5.6: 분기 박스 모식도 — `left`|`right`|`uturn`|`highway_enter`|`ic_exit`|`jc`|`fork`|`toll` */
    val mirrorBoxVariant: String = "",
    /** v5.6: 분기 박스 제목 — `만수사거리` / `경인고속도로 진입` / `서인천IC 진출` */
    val mirrorBoxTitle: String = "",
    /** v5.6: 분기 박스 보조 줄 — `우회전` / `서인천IC · 서울 방면` */
    val mirrorBoxSubtitle: String = "",
    /** v5.6: 분기 박스 차선 안내 — `우회전 3·4차선 (보조 참고)` / `우측 차선으로 진출` */
    val mirrorBoxLaneHint: String = "",
    /** v5.6: 분기 박스 보조 차선 4칸 코드 — `S,S,R,R` */
    val mirrorBoxLaneCodes: String = "",
    /** v5.6: 분기 박스 남은 거리(m) — 없으면 -1 */
    val mirrorBoxDistM: Int = -1,
    /** v5.6: 도착 후 자동 종료 5초 카운트다운 배너 문구 — `도착했습니다 — 5초 후 자동 종료 (취소 가능)` */
    val autoExitText: String = "",
    /** v5.6: 도착 후 자동 종료 신호 — true 면 안경 HUD 앱을 깔끔히 종료(finishAndRemoveTask) */
    val autoExitNow: Boolean = false,
    /** v3.9: 전방 톨게이트 — 이름(`인천톨게이트`), 차종별 예상 통행료(원), 남은 거리(m) */
    val tollName: String = "",
    val tollFareWon: Int = -1,
    val tollDistM: Int = -1,
    /** v3.9: 전방 도로표지판/위험구간 — 종류 키·표시 문구·남은 거리(m) */
    val roadSignKind: String = "",
    val roadSignText: String = "",
    val roadSignDistM: Int = -1,
    /** v3.9: 주차장·건물 내 판정(턴바이턴 안내 차단 중) */
    val indoorParking: Boolean = false,
    /** v3.9: 도보 3분할 중앙 목적지 줄 — 목적지 이름·남은 거리(m) */
    val destName: String = "",
    val remainingDestDistM: Int = -1,
    /** v3.9: 도보 중앙 AR 화살표 설정 스위치(폰 설정, 기본 ON) */
    val walkArArrow: Boolean = true,
    /** v3.9: 도보 중앙 AR 화살표 표시 여부·목표 상대 각도(도, +오른쪽) */
    val walkArActive: Boolean = false,
    val walkArRelativeBearing: Float = 0f,
    /** v4.0: 차량 중앙 AR 안내 스위치(폰 설정, 기본 ON) */
    val driveArArrow: Boolean = true,
    /** v4.0: 차량 중앙 AR 표시 여부·모드(`straight` | `lane_left` | `lane_right`) */
    val driveArActive: Boolean = false,
    val driveArMode: String = "",
    /** v4.0: 차선변경 방향(-1 왼쪽 · 0 없음 · +1 오른쪽) */
    val driveArLaneDir: Int = 0,
    /** v4.0: 차량 AR 회전 지점까지 상대 각도(도, +오른쪽) */
    val driveArRelativeBearing: Float = 0f,
    /** v4.0: 코너 카메라 보조 AR 보정 각도(도, ±12) — 참고·진단용 */
    val cameraAssistOffsetDeg: Float = 0f,
    /** v4.1: 교차로 통과 후 카메라가 추정한 차선폭 비율(0.75~1.25, 기본 1.0) — 차량 AR 폭 보정 */
    val laneWidthScale: Float = 1f,
    /** v4.1: 교차로 통과 후 카메라가 추정한 차로 중심 오프셋(-1..1, 오른쪽 +, 기본 0) — 차량 AR 수평 위치 보정 */
    val laneCenterOffset: Float = 0f,
    /** v4.2: AR 애니메이션(스르륵) 스위치 — false 면 펄스·보간을 멈추고 정적으로 고정 표시(기본 true) */
    val arAnimationEnabled: Boolean = true,
    /** v4.3: 필요할 때만 차량 AR 켜기(폰 설정, 기본 OFF) — 직진 구간 숨김, 회전·차선변경·IC/JC 진입 때만 */
    val arTurnOnlyEnabled: Boolean = false,
    /** v4.3: 카메라 보조 AR 스위치(폰 설정, 기본 OFF) — 안경 카메라 차선 정렬 동작 조건 */
    val cameraAssistEnabled: Boolean = false,
    /** v5.0: 실시간 신호등 — 상태(`green`|`red`|`yellow`), 남은 초, 방향/라벨(예: `직진`). 없으면 빈 문자열·-1 */
    val signalState: String = "",
    val signalRemainSec: Int = -1,
    val signalLabel: String = "",
    /** v5.0: 교차로·지하차도·IC/JC 300m 이내 자동 확대 강도(0..1) — 오른쪽 미니맵을 더 크게 그린다 */
    val dynamicZoom: Float = 0f,
    /** v5.0: 급커브·사고다발 주의 배지 — 종류 키·문구·남은 거리(m). 없으면 빈 문자열·-1 */
    val cautionKind: String = "",
    val cautionText: String = "",
    val cautionDistM: Int = -1,
    /** v5.0: 확장 안내(2.5D 분기·자동 확대·터널 아치) 스위치 — false 면 v4.6 화면처럼 그린다(기본 true) */
    val v5ExtrasEnabled: Boolean = true,
    /** v5.2 (#14): 교차로 안내 방향(`left`|`right`|`straight`|`uturn`) — 3분할 중앙·AR 화살표·차선폭 보정 통일 기준 */
    val stateManeuver: String = "",
    /** v6.1 N-03: 탄력 게이트 전 원래 안내 방향 — 차선 강조·요약 라벨 전용(없으면 stateManeuver 폴백) */
    val rawManeuver: String = "",
    /** v5.8: 안경 원터치+음성 AR 방향 수정값(`left`|`right`|`straight`) — 있으면 즉시 이 방향으로 그린다 */
    val arDirectionOverride: String = "",
    /** v5.2 (#13): 사용자 도로 알림(공사중·사고·정체 등) — 종류 키·문구·남은 거리(m). 없으면 빈 값·-1 */
    val roadAlertKind: String = "",
    val roadAlertText: String = "",
    val roadAlertDistM: Int = -1,
    /** v5.2 (#17): 신호 정보가 계획표(TOD) 추정값인지·출처(`seoul`|`incheon_tod`) */
    val signalEstimated: Boolean = false,
    val signalSource: String = "",
    /** v2.24: 안내가 끝난 시각(ms) — 도착·중지로 경로가 지워질 때 채워 "경로 안내를 종료했습니다"를 잠깐 띄운다. */
    val guidanceEndedAtMs: Long = 0L,
    /** 마지막으로 위치 상태를 받은 시각 — 오래되면 GPS 수신불량으로 본다. */
    val lastStateAtMs: Long = 0L,
    /** When set, shown prominently (e.g. "Rokid Maps is closing") before app exits. */
    val closingMessage: String? = null,
    /** 음성 목적지 안내 상태: blank/idle | listening | searching | confirm | starting | error */
    val voiceState: String = "",
    val voiceDestination: String = "",
    /** 차량/대중교통/도보 선택값 (driving|transit|walking) */
    val voiceMode: String = "driving",
    val voiceMessage: String = ""
) {
    companion object {
        const val MAX_NOTIFICATIONS = 8
    }

    fun withNotification(item: NotificationItem): HudState {
        val updated = (listOf(item) + notifications).take(MAX_NOTIFICATIONS)
        return copy(notifications = updated)
    }

    /**
     * v5.2 (#14): 3분할 중앙 아이콘·AR 화살표·카메라 차선폭 보정이 함께 쓰는 **교차로 안내 방향**.
     * 폰이 보낸 [stateManeuver] 가 있으면 그것을, 없으면(구버전 폰·도보) 기존 [maneuver] 를 쓴다.
     */
    fun effectiveManeuver(): String =
        if (travelMode.equals("walking", true)) maneuver
        else stateManeuver.ifBlank { maneuver }

    /**
     * v6.1 N-03: **차선 강조·차선 요약 라벨 전용 방향** — 탄력 턴 게이트(stateManeuver="straight")와 무관하게
     * 원래 안내 방향(rawManeuver)을 쓴다. 50km/h·80m 좌회전에서 차선 그림은 보이는데 강조가 'L'→'-'로
     * 사라지던 문제를 막는다. 구버전 폰(rawManeuver 없음)이나 도보는 effectiveManeuver 로 폴백한다.
     */
    fun laneManeuver(): String =
        if (travelMode.equals("walking", true)) maneuver
        else rawManeuver.ifBlank { effectiveManeuver() }

    fun toggleLayout(): HudState = copy(
        layoutMode = when (layoutMode) {
            MapLayoutMode.FULL_SCREEN -> MapLayoutMode.SMALL_CORNER
            MapLayoutMode.SMALL_CORNER -> MapLayoutMode.SUMMARY
            MapLayoutMode.SUMMARY -> MapLayoutMode.BOTTOM_TRIPLE
            // v3.0: 하단 3분할(기본) → 안경 터치 한 번에 전체 모드로 (전체→코너→요약→3분할 순환)
            MapLayoutMode.BOTTOM_TRIPLE -> MapLayoutMode.FULL_SCREEN
            MapLayoutMode.MINI_BOTTOM -> MapLayoutMode.FULL_SCREEN
            MapLayoutMode.MINI_SPLIT -> MapLayoutMode.FULL_SCREEN
        }
    )
}
