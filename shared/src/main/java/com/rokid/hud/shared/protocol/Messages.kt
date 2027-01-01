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
    val sectionRemainingM: Int = -1,
    /** v2.22: 구간단속 구간 안에서 계산한 평균 속도(km/h) — 구간 밖이면 -1 */
    val sectionAvgKmh: Float = -1f,
    /** v2.22: 전방 어린이보호구역까지 남은 거리(m) — 300m 안에 없으면 -1 */
    val schoolZoneDistM: Int = -1,
    /** v2.22: 전방/현재 어린이보호구역 대상시설명 (예: "효제초등학교") */
    val schoolZoneName: String = "",
    /** v2.22: 지금 어린이보호구역 안인지 */
    val inSchoolZone: Boolean = false,
    /** v2.24: 다음 회전(교차로) 지점 위도 — 안경 교차로 집중 지도 중심. 모르면 0 */
    val turnLat: Double = 0.0,
    /** v2.24: 다음 회전(교차로) 지점 경도 */
    val turnLng: Double = 0.0,
    /**
     * v2.27: 지금 주행 중인 도로 구분 — `highway`(고속도로·자동차전용도로) | `general`(일반도로).
     * 안경 HUD·폰 화면의 `고속도로` 배지와 고속도로 기준 음성 안내 거리에 쓴다.
     */
    val roadClass: String = "",
    /** v2.27: 지금 주행 중인 도로명(예: `경부고속도로`) — 모르면 빈 문자열 */
    val roadName: String = "",
    /**
     * v2.28: 좌·우회전 차선 칸 코드 — `L,L,-,-`(L 좌 · R 우 · U 유턴 · S 직진 · `-` 불가).
     * 안경 HUD 하단 회전 화살표 옆에 차선 박스(`[↰][↰][ ][ ]`)를 그리는 값이다.
     */
    val laneTurns: String = "",
    /**
     * v2.28: 지하차도 안내 — `enter`(지하차도 진입) | `side`(우측 옆길) | `side_left`(좌측 옆길).
     * 빈 문자열이면 지하차도와 무관한 구간이다.
     */
    val underpass: String = "",
    /** v2.28: 지하차도 이름(예: `문학지하차도`) — 배지에 함께 보여 준다. */
    val underpassName: String = "",
    /** v2.28: 고속도로 진입 — `enter`(진입) | `caution`(진입 주의). 빈 문자열이면 해당 없음. */
    val highwayEntry: String = "",
    /**
     * v4.6: 지하차도 밖 구조물 진입 예고 — `overpass`(고가도로) | `tunnel`(터널) | `exit`(진출) | `merge`(합류).
     * 안경 오른쪽 미니맵이 같은 종류를 강조 꺾쇠로 그린다. 없으면 빈 문자열.
     */
    val structureKind: String = "",
    /** v4.6: 구조물 이름(예: `원이시루 터널`) — 모르면 빈 문자열. */
    val structureName: String = "",
    /**
     * v3.0: 도착까지 남은 예상 시간(분). 안경 하단 3분할 HUD 왼쪽의 `🚗 HH:MM` 도착 예정 시각 계산에 쓴다.
     * 안내 중이 아니거나 모르면 -1.
     */
    val etaMinutes: Int = -1,
    /**
     * v3.2: 다다음 회전 예고 — 지금 회전(교차로)을 지나 바로 이어지는 회전의 방향
     * (`left`·`right`·`uturn` …)과 현재 회전 지점에서 그 회전까지의 거리(m).
     * 이어지는 회전이 없거나 400m 넘게 떨어져 있으면 빈 문자열·-1(안경은 예고를 띄우지 않는다).
     */
    val nextTurnManeuver: String = "",
    val nextTurnDistM: Int = -1,
    /** v6.8: 연속 회전(헷갈리는 구간) 주의요망 — 가운데 칸에 `주의요망` 배지 + 진한 방향 표시 */
    val nextTurnCaution: Boolean = false,
    /**
     * v0.92 (#2 CONFUSING-ROAD-STACKED-SIGN-AND-VOICE-01): 다다음 회전의 안내문 —
     * 안경 2단 `이어서 ○○` 표지·연속 분기 도식의 좌우 판독에 쓴다. 없으면 빈 문자열.
     */
    val nextTurnInstruction: String = "",
    /** v0.69 (6): 현재 주행 위치/도로명 강화 표시 — 고속도로명 또는 `인천 서구 가정동` (없으면 빈 문자열) */
    val locationLabel: String = "",
    /** v0.69 (8): 출발지·도착지 상세 명칭(건물명·관공서명·주차장명 + 행정동) */
    val originDetail: String = "",
    val destDetail: String = "",
    /** v0.69 (8): 출발지·도착지 건물 외곽선 폴리곤 — `PlaceOutlineCodec` 형식(`lat,lng;lat,lng;…`) */
    val originOutline: String = "",
    val destOutline: String = "",
    /** v0.98 (#5 A3 `v0.98-NEARBY-BUILDING-HEIGHT-OUTLINE-01`): 주변 대형 건물(5층↑) 외곽선 — level 3 faint `PlaceOutlineCodec` 형식 */
    val nearbyOutline: String = "",
    /**
     * v3.5: 하단 3분할 HUD 왼쪽 아이콘 모드 — `driving`(승용차) | `walking`(사람) | `bus` | `subway`.
     * 빈 문자열이면 안경이 [travelMode] 로 추정한다(구버전 폰 호환).
     */
    val iconMode: String = "",
    /**
     * v3.5: 대중교통 실시간 도착 HUD 한 줄 — `72번 · 3분 후 도착` / `1호선 인천행 · 2분 후`.
     * 도착 정보가 없으면 빈 문자열.
     */
    val transitArrivalText: String = "",
    /**
     * v3.6: 지금 안내 중인 전방 카메라가 사용자가 직접 제보한 **이동식 단속 카메라**인지.
     * true 면 안경 경고 배지가 `이동식 단속카메라`로 표시된다.
     */
    val cameraIsMobile: Boolean = false,
    /**
     * v3.9: 전방 톨게이트 안내 — 이름(예: `인천톨게이트`), 차종별 예상 통행료(원), 남은 거리(m).
     * 500m 안에 접근한 톨게이트가 없으면 빈 문자열·-1.
     */
    val tollName: String = "",
    val tollFareWon: Int = -1,
    val tollDistM: Int = -1,
    /**
     * v3.9: 전방 도로표지판/위험구간 — 종류 키(`pedestrian`·`sharp_curve`·`icy_road`·`falling_rocks`·
     * `steep_incline`·`school_zone`), 표시 문구(예: `보행자 주의구간`), 남은 거리(m).
     * 250m 안에 전방 표지가 없으면 빈 문자열·-1.
     */
    val roadSignKind: String = "",
    val roadSignText: String = "",
    val roadSignDistM: Int = -1,
    /** v3.9: 주차장·건물 안으로 판정되어 턴바이턴 안내를 잠시 멈춘 상태(도로 진입 시 즉시 재개) */
    val indoorParking: Boolean = false,
    /**
     * v3.9: 도보 3분할 HUD 중앙 목적지 줄 — 목적지 이름(예: `수산물회센타`)과 남은 거리(m).
     * `○○까지 ○○m` 로 표시한다. 모르면 빈 문자열·-1.
     */
    val destName: String = "",
    val remainingDestDistM: Int = -1,
    /**
     * v5.0: 실시간 신호등 정보 — 상태(`green` | `red` | `yellow`), 남은 초, 방향/라벨(예: `직진`).
     * 신호등 정보 표시 OFF 이거나 정보가 없으면 빈 문자열·-1(프로토콜 `sgS`/`sgR`/`sgL`).
     */
    val signalState: String = "",
    val signalRemainSec: Int = -1,
    val signalLabel: String = "",
    /**
     * v5.0: 교차로·지하차도·IC/JC 300m 이내 자동 확대 강도(0..1, 부드럽게 보간된 값, 프로토콜 `dz`).
     * 안경 오른쪽 미니맵이 이 값만큼 더 크게 그린다(기본 0).
     */
    val dynamicZoom: Float = 0f,
    /**
     * v0.79 (JUNCTION-AUTO-ZOOM-01): 좌회전·우회전 등 교차로 진입 전 자동 확대 강도(0..1, 프로토콜 `jz`).
     * 진입 거리에서 0 → 30m 안에서 1, 회전을 통과하면 0(원래 축척 복귀). 기본 0 은 프로토콜에서 생략.
     */
    val junctionZoom: Float = 0f,
    /**
     * v0.80 (SIGNAL-SPEED-CAM-ICON-01): 전방 카메라 종류 — `speed`(과속) | `signal_speed`(신호·과속 동시) |
     * `signal_only`(신호위반) | `section`(구간단속) | `mobile`(이동식). 없으면 빈 문자열(프로토콜 `camK`).
     * 안경이 종류별 그림 아이콘(과속/신호위반 카메라)을 그리는 데 쓴다.
     */
    val cameraKind: String = "",
    /**
     * v0.80 (TRIPLE-MAP-POS-TOGGLE-01): 하단 3분할 지도 위치 — false(기본) 면 가운데(v0.79: 중 지도 40% | 우 안내 32%),
     * true 면 오른쪽(v0.78: 중 안내 40% | 우 지도 32%). 프로토콜 `mapR`(true 일 때만 싣는다).
     */
    val mapOnRight: Boolean = false,
    /**
     * v5.0: 급커브·사고다발 주의 배지 — 종류 키(`sharp_curve` | `accident`), 표시 문구, 남은 거리(m).
     * 없으면 빈 문자열·-1(프로토콜 `czK`/`czT`/`czD`).
     */
    val cautionKind: String = "",
    val cautionText: String = "",
    val cautionDistM: Int = -1,
    /**
     * v5.0: 확장 안내(2.5D 분기·자동 확대·터널 아치 포털) 스위치 — 기본 true.
     * false 면 안경이 v4.6 화면처럼 터널 아치·자동 확대를 끄고 그린다(프로토콜 `v5x`, 기본 true 생략).
     */
    val v5ExtrasEnabled: Boolean = true,
    /**
     * v5.2: 지금 교차로에서 안내할 방향(`left`|`right`|`straight`|`uturn` …) —
     * 3분할 중앙 아이콘·중앙 AR 화살표·카메라 차선폭 보정이 **같은 방향 기준**으로 표출되게 한다.
     * 모르면 빈 문자열(프로토콜 `mvS`, 생략).
     */
    val stateManeuver: String = "",
    /**
     * v6.1 N-03: **원래** 교차로 안내 방향(탄력 게이트 적용 전) — 표시용 [stateManeuver] 와 분리해
     * 차선 강조·차선 요약 라벨은 이 값(raw)을 쓴다(50km/h·80m 좌회전에서 차선 강조 'L' 유지).
     * 없으면(구버전 폰) 안경이 [stateManeuver] 로 폴백한다(프로토콜 `mvR`, 생략).
     */
    val rawManeuver: String = "",
    /**
     * v5.2: 현재 위치·전방에 표시할 사용자 도로 알림(음성 교정·제보) — 종류 키와 문구, 남은 거리(m).
     * 예: `construction`(공사중 아이콘), `accident`, `congestion`, `hazard`, `closure`, `elderly_zone`.
     */
    val roadAlertKind: String = "",
    val roadAlertText: String = "",
    val roadAlertDistM: Int = -1,
    /** v6.2 G11: 폰 배터리 잔량(0~100, 모르면 -1) — 안경 HUD에 함께 표시한다(프로토콜 `pbat`, 생략). */
    val phoneBatteryPct: Int = -1,
    /** v5.2: 신호 정보가 계획표(TOD) 추정값인지 — true 면 HUD·폰 배지에 `추정`을 함께 표시한다. */
    val signalEstimated: Boolean = false,
    /** v5.2: 신호 정보 출처 — `seoul`(서울 T Data 실시간) | `incheon_tod`(인천 경찰청 TOD 추정) */
    val signalSource: String = "",
    /**
     * v5.3: 대중교통 승차 안내 한 줄 — 도보 후 버스/지하철 정류장(역)에 닿았을 때
     * `🚏 시청앞 정류장 · 72번 버스 탑승` / `🚇 인천역 · 1호선 인천 방면 탑승`.
     * 승차 전 도보 중에는 `🚶 시청앞 정류장까지 240m · 72번 버스 탑승`. 없으면 빈 문자열.
     */
    val transitBoardText: String = "",
    /**
     * v5.3: 고속도로·IC/JC 진입·진출 안내 한 줄(안경 3분할 도로명 줄·전체 배지용) —
     * 예: `서인천IC · 경인고속도로 진입 · 서울 방면`. 없으면 빈 문자열.
     */
    val highwayGuide: String = "",
    /** v5.3: 고속도로 안내 종류 — `enter`|`exit`|`jc`|`ic`|`toll`|`direction`. 없으면 빈 문자열. */
    val highwayGuideKind: String = "",
    /** v6.8: 고속도로 출구 좌/우(`left`|`right`) — 출구 그림 방향 */
    val highwayGuideSide: String = "",
    /**
     * v5.6: 도착 후 자동 종료 5초 카운트다운 배너 문구 — 예: `도착했습니다 — 5초 후 자동 종료 (취소 가능)`.
     * 안경 HUD 가 화면 위에 그대로 표시한다(프로토콜 `axT`, 없으면 생략).
     */
    val autoExitText: String = "",
    /** v5.6: 도착 후 자동 종료 신호 — true 를 받은 안경 앱은 HUD 를 깔끔히 종료(finishAndRemoveTask)한다(프로토콜 `axX`). */
    val autoExitNow: Boolean = false,
    /**
     * v6.3: 경로·스텝 전송 세대 번호 — sendRoute/sendStep/sendStepsList/sendSummary 중 하나를 보낼 때마다 증가한다.
     * 안경은 마지막으로 반영한 세대와 다르면 `resync` 를 보내 놓친 경로·안내를 다시 받는다(기본 0 = 구버전 폰, 비교 생략).
     */
    val guideSeq: Int = 0,
    /** v6.3: 지금 길안내(경로·안내)가 활성인지 — 안경이 놓친 경로·안내를 resync 로 다시 받을지 판정한다 */
    val guideActive: Boolean = false,
    /** v6.3: 도착 완료 화면 요약 줄 — 예: `12분 · 664m · 886걸음 · 35kcal` (없으면 생략) */
    val arrivalSummary: String = "",
    /** v6.3: 도착 완료 화면 친환경 한 줄 — 도보·자전거·대중교통 전용(차량은 생략) */
    val arrivalEco: String = "",
    /** v6.3: 내릴 역 직전 알림 문구 — 예: `내리세요 · 시청역` (없으면 생략) */
    val alightAlert: String = "",
    /** v6.7 (2): 방금 음성 제보한 이동식 카메라를 안경 HUD 에 바로 표시하는 신호(잠시 동안 true) */
    val mobileCameraNotice: Boolean = false,
    /** v6.7 (5): 통행료 출처 — `tmap`(경로 요금) | `estimate`(예상 요금 · 출처 미확인). 없으면 빈 문자열 */
    val tollFareSource: String = "",
    /** v6.7 (7): 전방 주요 IC/JC 최대 3개 + 남은 거리 — `HighwaySignboardPolicy.encode` 직렬화 문자열 */
    val highwayAheads: String = "",
    /** v0.70 (휴게소-01): 전방 고속도로 휴게소 이름·남은 거리(m)·표시 한 줄 (없으면 빈 문자열·-1) */
    val restAreaName: String = "",
    val restAreaDistM: Int = -1,
    val restAreaText: String = "",
    /**
     * v0.71 (SIGN-01): 교차로 임박 시 상단 간판형 도로 방면 이정표지판 — `SignBoardPolicy.encode` 문자열
     * (`active;distM;L~청라~…;S~…;R~…`). 미등록 구간은 내 방향 단독 1칸. 없으면 빈 문자열(생략).
     */
    val signBoard: String = "",
    /**
     * v0.71 (EYE-01): 배터리 절약 + 눈 피로 방지 모드 비트 — 0 OFF, 1 직선 최소 표시, 2 테두리+디밍, 3 둘 다.
     * 0 이면 생략(구버전 완전 호환).
     */
    val eyeMode: Int = 0,
    /** v0.71 (EYE-01): 20분 연속 사용 휴식 알림 짧은 배지 문구 (없으면 빈 문자열) */
    val eyeBadge: String = "",
    /**
     * v0.73 (LANE-01): [laneTurns] 가 **검증된 공개 차선 자료**(OSM `turn:lanes`·경로 API `intersections.lanes`·사용자 보정)에서
     * 온 값인지. false 면 안경은 차선 화살표를 그리지 않고 기본 안내(회전 화살표)만 보여 준다 — 추측 차선 표시 금지.
     * 기본 false 는 프로토콜에서 생략(구버전 완전 호환, 프로토콜 `lnPub`).
     */
    val lanePublic: Boolean = false,
    /** v0.83 (TRIPLE-LANE-LABEL-OFFSET-01): 5칸 절단 offset — 차선 번호·"전체 N개 차로" 문구를 원본 차선 기준으로 맞춘다 */
    val laneOffset: Int = 0,
    /** v0.83 (MAP-HEADING-UP-TOGGLE-01): 안내방향 위쪽 지도회전 ON/OFF — false 면 지도고정(북쪽 위), 기본 true */
    val headingUpMap: Boolean = true,
    /** v0.84 (HUD-BATTERY-BACK-TOP-01): 배터리 위치 하단(3분할 우측 상단) — 기본 false(화면 맨 상단) */
    val batteryBottom: Boolean = false,
    /**
     * v0.93 (#2 BOTTOM-ONLY-PERSPECTIVE-LANE-01): `⚙️ 설정` 의 하단 원근 3차선 **자동 전환** 스위치 —
     * true(기본)=고속 IC/JC·헷갈리는 다차로 분기에서 자동 전환/복귀, false=항상 기존 하단 3분할.
     * (프로토콜 `plAuto`, false 일 때만 싣는다)
     */
    val perspectiveLaneAuto: Boolean = true,
    /**
     * v0.93 (#2): 차로별 노면 목적지 문구(`미아사거리|월곡동|양로`) — 무료 API 가 실제로 제공할 때만 싣는다.
     * 없으면 빈 문자열이고 안경은 노면 목적지 글자를 그리지 않는다(추정 금지, 프로토콜 `lnDest`).
     */
    val laneDestinations: String = "",
    /**
     * v0.73 (CENTER-01): 가운데 화면 보조 줄에 표시할 **중간 경유 지점** 문구 — 예: `가정교차로 · 계산역`.
     * 폰이 실제 경로 스텝(도로명·IC/JC·시설물·랜드마크)에서만 만들며, 없으면 빈 문자열(프로토콜 `viaP`).
     */
    val viaPoints: String = "",
    /**
     * v0.76 (CENTER-CLEAR-TURN-01): 방금 안내한 회전 지점을 지나 직진 구간에 들어섰는지.
     * true 면 안경이 가운데 화면의 지난 회전 문구(`좌회전 — …`)를 지우고 다가오는 다음 회전만 보여 준다(프로토콜 `tnClr`, true 일 때만 생략 없이 싣는다).
     */
    val turnCleared: Boolean = false,
    /**
     * v0.77 (TURN-SPEED-LOOKAHEAD-01): 지금 스텝이 직진·출발이거나 회전을 막 통과했을 때, 속도별 탄력 거리 안이면
     * 미리 글씨·화살표로 보여 줄 **다가오는 회전** 안내(프로토콜 `taMv`/`taD`/`taIn`, 없으면 빈 문자열·-1).
     */
    val turnAheadManeuver: String = "",
    val turnAheadDistM: Int = -1,
    val turnAheadInstruction: String = "",
    /**
     * v0.78 (ROUNDABOUT-DIAGRAM-01): 회전교차로 출구 번호(1~20) — `RoundaboutPolicy.exitNumber` 로 파싱한 값. 모르면 -1.
     * 안경은 링 + 출구 번호 + 내 출구까지의 밝은 호 도식을 그린다(프로토콜 `rndEx`).
     */
    val roundaboutExit: Int = -1,
    /**
     * v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 현재 안내 도로의 노선번호(OSM `ref`, 예: `120`·`42`).
     * 없으면 빈 문자열이고 안경은 방패를 그리지 않는다(지어내지 않음, 프로토콜 `rdRef`).
     */
    val roadRef: String = "",
    /**
     * v0.78 (DOUBLE-JCT-DIAGRAM-01): 고속도로 2연속 분기(JCT/IC) 도식 상태 — `DoubleJctPolicy.encode` 문자열.
     * 400m 안 연속 분기가 있을 때만 싣는다(프로토콜 `dblJct`).
     */
    val doubleJct: String = "",
    /**
     * v0.78 (TUNNEL-DR-01): 터널 안 GPS 끊김 → 마지막 속도로 진행을 추정 중인지. true 면 안경 상태줄이 `GPS 끊김 · 추정`.
     * 기본 false 는 프로토콜에서 생략(프로토콜 `gpsE`).
     */
    val gpsEstimate: Boolean = false,
    /**
     * v0.76 (TRANSIT-MAP-ICON-01): 대중교통 지도(안경 미니맵·폰 지도)에 아이콘으로 표시할 주변 정류장·역.
     * `TransitMapIconPolicy.encode` 형식(`bus|lat|lng|name;subway|lat|lng|name`), 실제 경로 정류장 좌표만 싣는다(프로토콜 `trPoi`).
     */
    val transitPois: String = "",
    /**
     * v0.76 (TRANSIT-BOARD-ICON-01): 대중교통 승차 중인 수단 — `bus`(버스) | `subway`(지하철) | `train`(기차).
     * 승차 중이 아니면 빈 문자열(프로토콜 `trVh`).
     */
    val transitVehicle: String = "",
    /**
     * v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 대중교통 승차 중 슬라이딩 정류장 타임라인 자료 —
     * `TransitTimelinePolicy.encode` 형식(`현재인덱스|하차인덱스|정류장1;정류장2;…`, 프로토콜 `trSt`).
     * 승차 중이 아니거나 정류장 목록이 없으면 빈 문자열(지어내지 않음).
     */
    val transitStops: String = ""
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
    val mode: String = "driving",
    /**
     * v3.8: 도보 구간 세그먼트 범위 — `"0-14,32-40"` (웨이포인트 i→i+1 세그먼트, 양 끝 포함).
     * 안경 미니맵이 도보 구간을 점선으로 그리는 데 쓴다. 도보 구간이 없으면 빈 문자열.
     */
    val walkRanges: String = "",
    /**
     * v5.9 (8): 실시간 교통 혼잡 구간 — `"0-12:3,13-20:2"` (세그먼트 i→i+1, 혼잡도 2 서행·3 지체·4 정체).
     * 원활 구간은 싣지 않는다. 없으면 빈 문자열(하위 호환).
     */
    val trafficRanges: String = ""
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
    val lanes: List<LaneInfo> = emptyList(),
    /**
     * v2.21: **다음 스텝(다음 회전)** 의 방향·안내 문장·랜드마크.
     * 스텝의 maneuver 는 그 스텝이 시작되는 지점의 회전이라, 도보 중 화면·음성에 그대로 쓰면 이미 지나온 회전이 된다.
     * 폰이 다음 스텝 정보를 함께 보내 주면 도보 화살표와 음성 안내가 앞으로 갈 회전을 가리킨다.
     */
    val nextManeuver: String = "",
    val nextInstruction: String = "",
    val nextLandmark: String = "",
    /** v3.6: 전방 카메라가 사용자 제보 이동식 단속 카메라인지 */
    val cameraIsMobile: Boolean = false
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
    val mapStyle: String = "road",
    /** v2.22: 과속 경고 허용 속도(제한속도 +0/+10/+15/+20 km/h) — 과속 배지·경고음 판정에 함께 쓴다 */
    val overspeedToleranceKmh: Int = 3,
    /** v2.22: 안경 HUD 좌우 위치 조정(px, -120~120) — 운전자 눈 위치에 맞춤 */
    val hudOffsetX: Int = 0,
    /** v5.7: 안경 상시 대기 ON/OFF(폰 설정, 기본 ON) — 안경 부팅 시 BtStandbyService 시작 여부 */
    val glassesStandby: Boolean = true,
    /** v6.2 H01: 폰 TTS 가 말하는 중인지 — true 면 안경 자체 TTS 는 같은 안내를 두 번 읽지 않는다 */
    val phoneTtsActive: Boolean = true,
    /** v6.3: 안경 화면 밝기 자동 커브(일출·일몰·터널·주변광) ON/OFF — 기본 ON */
    val brightnessAuto: Boolean = true,
    /** v6.3: 밝기 자동 커브 강도(0.5~1.5, 기본 1.0) — 클수록 낮/밤 차이를 크게 */
    val brightnessStrength: Float = 1.0f,
    /** v6.3: 지하철 탑승 HUD 글자 크게(보통/크게) — 기본 보통(false) */
    val subwayTextBig: Boolean = false,
    /** v6.3: 지하철 탑승 HUD 음성 안내(내릴 역·환승) ON/OFF — 기본 ON */
    val subwayVoice: Boolean = true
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

data class ApkStartMessage(
    val totalSize: Long,
    val totalChunks: Int,
    /** v2.21: 안경에 밑어 줄 앱 버전 — 안경이 받은 뒤 설치 확인·중복 방지에 쓴다. */
    val versionCode: Int = 0,
    val versionName: String = "",
    /** v2.21: 원본 APK 의 SHA-256 — 안경이 받은 파일과 대조해 검증한다. */
    val sha256: String = ""
)
data class ApkChunkMessage(val index: Int, val data: String)
data class ApkEndMessage(
    val totalChunks: Int = 0,
    val sha256: String = ""
)

/** v2.21: 안경 → 폰 — 안경 앱 버전 보고(접속 직후 1회). 폰이 자동 펌업 여부를 판단한다. */
data class GlassesVersionMessage(val versionCode: Int = 0, val versionName: String = "")

/** v2.21: 안경 → 폰 — APK 수신·검증 결과. ok=false 면 reason 에 이유가 들어 있다. */
data class ApkResultMessage(val ok: Boolean, val message: String = "")

/**
 * v2.22: 안경 지도에 표시할 주변 주유소·충전소 한 곳.
 * priceWon 이 0 이면 가격 없음(TMAP POI 로 찾은 LPG·전기차 충전소 등).
 * kind 는 gasoline | diesel | lpg | ev.
 */
data class FuelStationItem(
    val lat: Double,
    val lng: Double,
    val name: String,
    val kind: String = "gasoline",
    val priceWon: Int = 0,
    val isCheapest: Boolean = false,
    val distanceM: Int = 0
)

/** v2.22: 폰 → 안경 — 주변 주유소·충전소 목록(최저가 우선, 최대 6곳). */
data class FuelPricesMessage(
    val items: List<FuelStationItem>,
    val fuelKind: String = "gasoline"
)

/**
 * v2.22: 안경 → 폰 — 안경 터치 메뉴·결과 넘기기 동작.
 * action: menu_open | menu_close | menu_move | cancel_route | camera_report | voice_command |
 *         result_prev | result_next | result_pick | voice_cancel
 * value: 메뉴에서 고른 항목 번호(0부터) 또는 결과 순번
 */
data class HudActionMessage(val action: String, val value: Int = 0, /** v6.8: 안경 로컬 STT 인식 텍스트(음성 제보) */ val text: String = "")

/** v2.22: 안경 → 폰 — 안경 배터리 잔량(%). 폰 화면에 안경 상태로 보여 준다. */
data class GlassesStatusMessage(val batteryPct: Int = -1)
