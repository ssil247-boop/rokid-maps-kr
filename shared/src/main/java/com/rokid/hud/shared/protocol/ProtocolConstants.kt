package com.rokid.hud.shared.protocol

object ProtocolConstants {
    const val FIELD_TYPE = "t"
    const val FIELD_LATITUDE = "lat"
    const val FIELD_LONGITUDE = "lng"
    const val FIELD_BEARING = "bearing"
    const val FIELD_SPEED = "speed"
    const val FIELD_ACCURACY = "accuracy"
    const val FIELD_WAYPOINTS = "waypoints"
    const val FIELD_DISTANCE = "distance"
    const val FIELD_DURATION = "duration"
    const val FIELD_INSTRUCTION = "instruction"
    const val FIELD_MANEUVER = "maneuver"
    const val FIELD_STEP_DISTANCE = "stepDistance"
    const val FIELD_TITLE = "title"
    const val FIELD_TEXT = "text"
    const val FIELD_PACKAGE_NAME = "packageName"
    const val FIELD_TIME_MS = "timeMs"
    const val FIELD_TTS_ENABLED = "ttsEnabled"
    const val FIELD_USE_IMPERIAL = "useImperial"
    const val FIELD_USE_MINI_MAP = "useMiniMap"
    const val FIELD_MINI_MAP_STYLE = "miniMapStyle"
    const val FIELD_STREAM_NOTIFICATIONS = "streamNotifs"
    const val FIELD_SHOW_UPCOMING_STEPS = "showUpcoming"
    const val FIELD_STEPS = "steps"
    const val FIELD_CURRENT_INDEX = "curIdx"
    const val FIELD_WIFI_SSID = "wifiSsid"
    const val FIELD_WIFI_PASS = "wifiPass"
    const val FIELD_WIFI_ENABLED = "wifiEnabled"
    const val FIELD_TILE_ID = "id"
    const val FIELD_TILE_Z = "z"
    const val FIELD_TILE_X = "x"
    const val FIELD_TILE_Y = "y"
    const val FIELD_TILE_DATA = "data"
    const val FIELD_APK_SIZE = "apkSize"
    const val FIELD_APK_CHUNKS = "apkChunks"
    const val FIELD_APK_INDEX = "apkIdx"
    const val FIELD_SPEED_LIMIT = "spdLim"
    const val FIELD_DIST_NEXT_STEP = "distNext"
    const val FIELD_SHOW_TURN_ALERT = "turnAlert"
    const val FIELD_TILE_CACHE_SIZE_MB = "tileCacheMb"
    const val FIELD_SHOW_SPEED = "showSpd"
    const val FIELD_SHOW_SPEED_LIMIT = "showSpdLim"
    const val FIELD_OVERSPEED = "overSpeed"
    const val FIELD_TRAVEL_MODE = "travelMode"
    /** GPS 수신 품질 (good | poor | none) */
    const val FIELD_GPS_QUALITY = "gpsQ"
    /** 전방 과속 단속 카메라까지 거리(m), 제한속도(km/h) */
    const val FIELD_CAMERA_DIST = "camDist"
    const val FIELD_CAMERA_LIMIT = "camLim"
    /** v2.15: 구간단속 구간 안 남은 거리(m) */
    const val FIELD_SECTION_REM = "sectionRem"
    /** v2.22: 구간단속 구간 안 평균 속도(km/h) — 구간 밖이면 -1 */
    const val FIELD_SECTION_AVG = "secAvg"
    /** v2.22: 전방 어린이보호구역까지 거리(m) — 300m 안에 없으면 -1 */
    const val FIELD_SCHOOL_DIST = "szDist"
    /** v2.22: 전방/현재 어린이보호구역 이름 (예: "효제초등학교") */
    const val FIELD_SCHOOL_NAME = "szName"
    /** v2.22: 지금 어린이보호구역 안에 있는지 */
    const val FIELD_IN_SCHOOL_ZONE = "szIn"
    /** v2.22: 과속 경고 허용 속도(제한속도 +0/+10/+15/+20 km/h) */
    const val FIELD_OVERSPEED_TOLERANCE = "ovsTol"
    /** v2.22: 안경 HUD 좌우 위치 조정(px, -120~120) */
    const val FIELD_HUD_OFFSET_X = "hudX"
    /** v2.24: 다음 회전(교차로) 지점 위도 — 안경 교차로 집중 지도의 중심. 모르면 생략 */
    const val FIELD_TURN_LAT = "tnLat"
    /** v2.24: 다음 회전(교차로) 지점 경도 */
    const val FIELD_TURN_LNG = "tnLng"
    /**
     * v2.27: 지금 주행 중인 도로 구분 — `highway`(고속도로·자동차전용도로) | `general`(일반도로).
     * 일반도로는 생략한다(안경 기본값 일반도로).
     */
    const val FIELD_ROAD_CLASS = "rdCls"
    /** v2.27: 지금 주행 중인 도로명(예: `경부고속도로`) — 고속도로 배지 옆 표시 */
    const val FIELD_ROAD_NAME = "rdNm"
    /** v0.69 (6): 현재 주행 위치/도로명 강화 표시 — 고속도로명(`경부고속도로`) 또는 `인천 서구 가정동` */
    const val FIELD_LOCATION_LABEL = "locLb"
    /** v0.69 (8): 출발지·도착지 상세(건물명·관공서명·주차장명 + 행정동)와 건물 외곽선 폴리곤 */
    const val FIELD_ORIGIN_DETAIL = "orgDt"
    const val FIELD_DEST_DETAIL = "dstDt"
    const val FIELD_ORIGIN_OUTLINE = "orgOl"
    const val FIELD_DEST_OUTLINE = "dstOl"
    /** v0.98 (#5 A3): 주변 대형 건물(5층↑) 외곽선 level 3 faint 문자열 */
    const val FIELD_NEARBY_OUTLINE = "nbOl"
    /**
     * v2.28: 좌·우회전 차선 칸 코드 — `L,L,-,-` (L 좌회전 · R 우회전 · U 유턴 · S 직진 · `-` 불가).
     * 안경은 칸 수만큼 하단 회전 화살표 옆에 차선 박스를 그린다.
     */
    const val FIELD_LANE_TURNS = "lnT"
    /** v0.73 (LANE-01): 차선 자료가 공개 자료(OSM turn:lanes·경로 API lanes)에서 온 검증값인지 — true 일 때만 싣는다 */
    const val FIELD_LANE_PUBLIC = "lnPub"
    /** v0.83 (TRIPLE-LANE-LABEL-OFFSET-01): 5칸 초과 차선을 뒤에서 잘았을 때 앞에서 버린 칸 수(offset) — 0이면 생략 */
    const val FIELD_LANE_OFFSET = "lnO"
    /** v0.83 (MAP-HEADING-UP-TOGGLE-01): 안내방향 위쪽 지도회전 ON/OFF — false 일 때만 싣는다(기본 true) */
    const val FIELD_HEADING_UP_MAP = "hdUp"
    /** v0.84 (HUD-BATTERY-BACK-TOP-01): 배터리 위치 하단(3분할 우측 상단) ON — true 일 때만 싣는다(기본 상단) */
    const val FIELD_BATTERY_BOTTOM = "batBot"
    /** v0.93 (#2): 하단 전용 원근 3차선 자동 전환 설정 — false(항상 3분할) 일 때만 싣는다(기본 true=자동) */
    const val FIELD_PERSPECTIVE_LANE_AUTO = "plAuto"
    /** v0.93 (#2): 차로별 노면 목적지 문구(`미아사거리|월곡동|양로`) — 무료 API 가 실제 제공할 때만(없으면 생략) */
    const val FIELD_LANE_DESTINATIONS = "lnDest"
    /** v0.73 (CENTER-01): 가운데 화면 보조 줄 — 중간 경유 지점 이름(최대 2곳, 실제 경로 스텝 기반). 없으면 생략 */
    const val FIELD_VIA_POINTS = "viaP"
    /**
     * v2.28: 지하차도 안내 — `enter`(지하차도 진입) | `side`(우측 옆길) | `side_left`(좌측 옆길).
     * 없으면 생략한다.
     */
    const val FIELD_UNDERPASS = "up"
    /** v2.28: 지하차도 이름(예: `문학지하차도`) — 배지에 함께 보여 준다. 모르면 생략. */
    const val FIELD_UNDERPASS_NAME = "upN"
    /** v2.28: 고속도로 진입 — `enter`(고속도로 진입) | `caution`(고속도로 진입 주의). 없으면 생략. */
    const val FIELD_HIGHWAY_ENTRY = "hwE"
    /** v4.6: 지하차도 밖 구조물 — `overpass` | `tunnel` | `exit` | `merge`. 없으면 생략. */
    const val FIELD_STRUCTURE_KIND = "stK"
    /** v4.6: 구조물 이름(예: `원이시루 터널`). 없으면 생략. */
    const val FIELD_STRUCTURE_NAME = "stN"
    /** v3.0: 도착까지 남은 예상 시간(분) — 안경 3분할 HUD 도착 예정 시각. 모르면 생략(-1). */
    const val FIELD_ETA_MINUTES = "eta"
    /** v3.2: 다다음 회전 예고 — 방향(`left`·`right`·`uturn`)과 현재 회전 지점부터의 거리(m). 없으면 생략. */
    const val FIELD_NEXT_TURN_MANEUVER = "ntMv"
    const val FIELD_NEXT_TURN_DIST = "ntD"
    /** v6.8: 연속 회전 주의요망(가운데 칸 경고·진한 표시) */
    const val FIELD_NEXT_TURN_CAUTION = "ntC"
    /** v0.92 (#2): 다다음 회전 안내문 — 안경 2단 `이어서 ○○` 표지·연속 분기 도식 좌우 판독용. 없으면 생략. */
    const val FIELD_NEXT_TURN_INSTRUCTION = "ntI"
    /** v3.5: 하단 3분할 HUD 왼쪽 아이콘 모드 — driving | walking | bus | subway. 없으면 생략. */
    const val FIELD_ICON_MODE = "icM"
    /** v3.5: 대중교통 실시간 도착 HUD 한 줄 (예: "72번 · 3분 후 도착"). 없으면 생략. */
    const val FIELD_TRANSIT_ARRIVAL = "trArv"
    /** v3.6: 전방 카메라가 사용자 제보 이동식 단속 카메라인지 */
    const val FIELD_CAMERA_MOBILE = "camMob"
    /** v3.9: 전방 톨게이트 이름·차종별 예상 통행료(원)·남은 거리(m) */
    const val FIELD_TOLL_NAME = "tllNm"
    const val FIELD_TOLL_FARE = "tllFare"
    const val FIELD_TOLL_DIST = "tllD"
    /** v3.9: 전방 도로표지판/위험구간 종류·표시 문구·남은 거리(m) */
    const val FIELD_ROAD_SIGN_KIND = "rsK"
    const val FIELD_ROAD_SIGN_TEXT = "rsT"
    const val FIELD_ROAD_SIGN_DIST = "rsD"
    /** v3.9: 주차장·건물 내 판정(턴바이턴 안내 차단 상태) */
    const val FIELD_INDOOR_PARKING = "inPk"
    /** v3.9: 도보 3분할 중앙 목적지 줄 — 목적지 이름·남은 거리(m) */
    const val FIELD_DEST_NAME = "dstNm"
    const val FIELD_DEST_REM = "dstRem"
    /** v5.7: 안경 상시 대기 ON/OFF (SettingsMessage, 기본 true) — 안경 BootReceiver·BtStandbyService 연동 */
    const val FIELD_GLASSES_STANDBY = "gsb"
    /** v5.0: 실시간 신호등 — 상태(`green`|`red`|`yellow`)·남은 초·방향/라벨(예: `직진`). 없으면 생략 */
    const val FIELD_SIGNAL_STATE = "sgS"
    const val FIELD_SIGNAL_REMAIN = "sgR"
    const val FIELD_SIGNAL_LABEL = "sgL"
    /** v5.0: 교차로·지하차도·IC/JC 300m 이내 자동 확대 강도(0..1, 기본 0 생략) */
    const val FIELD_DYNAMIC_ZOOM = "dz"
    /** v0.79 (JUNCTION-AUTO-ZOOM-01): 교차로 진입 전 자동 확대 강도(0..1) */
    const val FIELD_JUNCTION_ZOOM = "jz"
    /** v5.0: 급커브·사고다발 주의 배지 — 종류·문구·남은 거리(m). 없으면 생략 */
    const val FIELD_CAUTION_KIND = "czK"
    const val FIELD_CAUTION_TEXT = "czT"
    const val FIELD_CAUTION_DIST = "czD"
    /** v5.0: 확장 안내(2.5D 분기·자동 확대·터널 아치) 스위치 — false 일 때만 싣는다(기본 true 생략) */
    const val FIELD_V5_EXTRAS = "v5x"
    /** v5.2: 현재 교차로 안내 방향(좌회전/우회전/직진/유턴) — 3분할 중앙·AR 화살표·카메라 차선폭 통일 기준. 없으면 생략 */
    const val FIELD_STATE_MANEUVER = "mvS"
    /** v6.1 N-03: 탄력 게이트 전 원래 안내 방향(차선 강조·요약 전용) — 없으면 생략 */
    const val FIELD_RAW_MANEUVER = "mvR"
    /** v6.2: 폰 배터리 잔량(StateMessage, 0~100, 모르면 생략) */
    const val FIELD_PHONE_BATTERY = "pbat"
    /** v6.2: 폰 TTS 발화 중 여부(SettingsMessage) */
    const val FIELD_PHONE_TTS_ACTIVE = "ptts"
    /** v6.3: 경로·스텝 전송 세대 번호(StateMessage, 0이면 생략) — 안경이 놓친 경로·안내를 resync 로 다시 받는다 */
    const val FIELD_GUIDE_SEQ = "gseq"
    /** v6.3: 지금 길안내(경로·안내)가 활성인지(StateMessage, true 일 때만 생김) — 안경 resync 판정 */
    const val FIELD_GUIDE_ACTIVE = "gact"
    /** v6.3: 도착 완료 화면 요약 줄(StateMessage) — 예: `12분 · 664m · 886걸음 · 35kcal` */
    const val FIELD_ARRIVAL_SUMMARY = "arrSum"
    /** v6.3: 도착 완료 화면 친환경 한 줄(StateMessage) — 도보·자전거·대중교통 전용 */
    const val FIELD_ARRIVAL_ECO = "arrEco"
    /** v6.3: 내릴 역 직전 알림 문구(StateMessage) — 예: `내리세요 · 시청역` (없으면 생략) */
    const val FIELD_ALIGHT_ALERT = "alrt"
    /** v6.7: 방금 음성 제보한 이동식 카메라를 안경 HUD에 바로 표시(잠시 동안 true) */
    const val FIELD_MOBILE_CAMERA_NOTICE = "mobCam"
    /** v6.7: 통행료 출처 — `tmap`(경로 요금) | `estimate`(예상 요금 · 출처 미확인). 없으면 생략 */
    const val FIELD_TOLL_FARE_SOURCE = "tllSrc"
    /** v6.7: 전방 주요 IC/JC 최대 3개 + 남은 거리(직렬화: `JC|공항신도시JC|9800` 줄바꿈). 없으면 생략 */
    const val FIELD_HIGHWAY_AHEADS = "hwAhead"
    // v0.70 (휴게소-01): 고속도로 휴게소 사전 안내
    // v0.86 (PROTOCOL-RA-KEY-COLLISION-01): 도로 알림(`raT`/`raD`)과 키가 겹쳐 서로를 덮어쓰던 것을
    //   휴게소 전용 `rsaT`/`rsaD` 로 분리했다(구 키는 읽기 하위호환으로만 남긴다).
    const val FIELD_REST_AREA_NAME = "raN"
    const val FIELD_REST_AREA_DIST = "rsaD"
    const val FIELD_REST_AREA_TEXT = "rsaT"
    /** v0.86: 구버전 폰(v0.85 이하)이 `raT`/`raD` 에 실어 보낸 휴게소 값 — 읽기 하위호환 전용(새 FIELD_ 아님) */
    const val LEGACY_REST_AREA_DIST = "raD"
    const val LEGACY_REST_AREA_TEXT = "raT"
    // v0.71 (SIGN-01 / EYE-01): 방면 이정표지판 · 배터리 절약/눈 피로 방지 모드
    const val FIELD_SIGN_BOARD = "sgnB"
    const val FIELD_EYE_MODE = "eyeM"
    const val FIELD_EYE_BADGE = "eyeB"
    /** v0.76 (CENTER-CLEAR-TURN-01): 방금 안내한 회전을 지나 직진 구간에 들어섰는지(true 일 때만 싣는다) */
    const val FIELD_TURN_CLEARED = "tnClr"
    /** v0.76 (TRANSIT-MAP-ICON-01): 대중교통 미니맵 정류장·역 — `kind|lat|lng|name;…` (없으면 생략) */
    const val FIELD_TRANSIT_POIS = "trPoi"
    /** v0.76 (TRANSIT-BOARD-ICON-01): 대중교통 승차 중 수단 `bus`|`subway`|`train` (없으면 생략) */
    const val FIELD_TRANSIT_VEHICLE = "trVh"
    /** v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 슬라이딩 정류장 타임라인 `현재|하차|이름;이름;…` (없으면 생략) */
    const val FIELD_TRANSIT_STOPS = "trSt"
    /** v0.77 (TURN-SPEED-LOOKAHEAD-01): 속도별 탄력 거리 안에서 미리 보여 줄 다가오는 회전 — 방향·남은 거리(m)·안내문 */
    const val FIELD_TURN_AHEAD_MANEUVER = "taMv"
    const val FIELD_TURN_AHEAD_DIST = "taD"
    const val FIELD_TURN_AHEAD_INSTRUCTION = "taIn"
    /** v0.78 (ROUNDABOUT-DIAGRAM-01): 회전교차로 출구 번호(1~20, 모르면 생략) */
    const val FIELD_ROUNDABOUT_EXIT = "rndEx"
    /** v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 현재 안내 도로의 OSM 노선번호(`ref`, 예: `120`·`42`) — 없으면 생략(방패 생략) */
    const val FIELD_ROAD_REF = "rdRef"
    /** v0.78 (DOUBLE-JCT-DIAGRAM-01): 고속도로 2연속 분기 도식 상태 `1단계방향|2단계방향|간격m|1단계거리m|출구1|출구2` */
    const val FIELD_DOUBLE_JCT = "dblJct"
    /** v0.78 (TUNNEL-DR-01): 터널 데드레커닝 추정 중 — true 일 때만 싣는다(안경 `GPS 끊김 · 추정`) */
    const val FIELD_GPS_ESTIMATE = "gpsE"
    /** v0.80 (SIGNAL-SPEED-CAM-ICON-01): 전방 카메라 종류 `speed`|`signal_speed`|`signal_only`|`section`|`mobile` (없으면 생략) */
    const val FIELD_CAMERA_KIND = "camK"
    /** v0.80 (TRIPLE-MAP-POS-TOGGLE-01): 하단 3분할 지도 오른쪽 배치(true 일 때만 싣는다 — 기본 가운데) */
    const val FIELD_MAP_ON_RIGHT = "mapR"
    /** v6.3: 안경 화면 밝기 자동 커브 ON/OFF·강도(SettingsMessage, 기본 ON·1.0) */
    const val FIELD_BRIGHTNESS_AUTO = "bAuto"
    const val FIELD_BRIGHTNESS_STRENGTH = "bStr"
    /** v6.3: 지하철 탑승 HUD 글자 크게(기본 false)·음성 안내(기본 true) (SettingsMessage) */
    const val FIELD_SUBWAY_TEXT_BIG = "sbBig"
    const val FIELD_SUBWAY_VOICE = "sbVoice"
    /** v5.2: 도로 알림(사용자 제보/교정) — 종류(`construction`|`accident`|`congestion`|`hazard`|`closure`|`elderly_zone`|`school_zone` 등)·문구·남은 거리(m). 없으면 생략 */
    const val FIELD_ROAD_ALERT_KIND = "raK"
    const val FIELD_ROAD_ALERT_TEXT = "raT"
    const val FIELD_ROAD_ALERT_DIST = "raD"
    /** v5.2: 신호 정보가 계획표(TOD) 추정값인지(추정=참고용으로 구분 표시) 와 출처(`seoul`|`incheon_tod`) */
    const val FIELD_SIGNAL_ESTIMATED = "sgE"
    const val FIELD_SIGNAL_SOURCE = "sgSrc"
    /** v5.3: 대중교통 승차 안내 한 줄 — `🚏 시청앞 정류장 · 72번 버스 탑승` / `🚇 인천역 · 1호선 인천 방면 탑승`. 없으면 생략 */
    const val FIELD_TRANSIT_BOARD = "trBrd"
    /** v5.3: 고속도로·IC/JC 진입·진출 안내 한 줄 — 예: `서인천IC → 경인고속도로 진입 · 서울 방면` */
    const val FIELD_HIGHWAY_GUIDE = "hwG"
    /** v5.3: 고속도로 안내 종류 — `enter`|`exit`|`jc`|`ic`|`toll`|`direction`. 없으면 생략 */
    const val FIELD_HIGHWAY_GUIDE_KIND = "hwK"
    /** v6.8: 고속도로 출구 좌/우(출구 그림 방향) */
    const val FIELD_HIGHWAY_GUIDE_SIDE = "hwS"
    /** v5.6: 도착 후 자동 종료 — 5초 카운트다운 배너 문구(`axT`) · 종료 신호(`axX`, true 일 때만) */
    const val FIELD_AUTO_EXIT_TEXT = "axT"
    const val FIELD_AUTO_EXIT_NOW = "axX"
    /**
     * v3.8: 경로선 도보 구간 표시 — 웨이포인트 세그먼트 인덱스 범위 `"0-14,32-40"`.
     * 안경 미니맵이 도보 구간을 점선으로 그리는 데 쓴다. 도보 구간이 없으면 생략한다.
     */
    const val FIELD_WALK_RANGES = "wkRg"
    /** v5.9 (8): 실시간 교통 혼잡 구간 — `"0-12:3,13-20:2"` (세그먼트 범위:혼잡도) */
    const val FIELD_TRAFFIC_RANGES = "trfRg"
    /** v2.22: 안경 터치 메뉴·결과 넘기기 동작 (안경 → 폰) */
    const val FIELD_HUD_ACTION = "ha"
    /** v6.8: 안경 로컬 STT 인식 텍스트(음성 제보) */
    const val FIELD_HUD_ACTION_TEXT = "at"
    const val FIELD_HUD_ACTION_VALUE = "hv"
    /** v2.22: 안경 배터리(%) — 안경 → 폰 */
    const val FIELD_GLASSES_BATTERY = "gbat"
    /** v2.22: 주변 주유소·충전소 가격 목록 */
    const val FIELD_FUEL_ITEMS = "fs"
    const val FIELD_FUEL_NAME = "fn"
    const val FIELD_FUEL_KIND = "fk"
    const val FIELD_FUEL_PRICE = "fp"
    const val FIELD_FUEL_CHEAPEST = "fc"
    const val FIELD_FUEL_DIST = "fd"
    const val FIELD_OVERSPEED_ALERT = "overspeedAlert"
    /** v2.14: 과속 시 상세 음성 없이 경고음(띠링띠링)만 */
    const val FIELD_OVERSPEED_CHIME_ONLY = "overspeedChimeOnly"
    /** v2.20: 지도 표시 방식 (road | route_hud) */
    const val FIELD_MAP_STYLE = "mapStyle"
    const val FIELD_MODE = "mode"

    // Transit step details
    const val FIELD_TRANSIT_TYPE = "tType"
    const val FIELD_TRANSIT_LINE = "line"
    const val FIELD_BOARD_STOP = "board"
    const val FIELD_ALIGHT_STOP = "alight"
    const val FIELD_STOP_COUNT = "stops"
    const val FIELD_DEPART_TIME = "depT"
    const val FIELD_ARRIVE_TIME = "arrT"
    const val FIELD_REALTIME = "rt"
    /** 이동 중 현재 통과/접근 정류장·역 한 줄 표시 (예: "이번 역: 교대역 · 하차까지 2정거장") */
    const val FIELD_TRANSIT_STOP_INFO = "tStop"
    /** 회전 지점 주변 대표 상점/건물 이름 */
    const val FIELD_LANDMARK = "lm"
    /** v2.21: 안경 앱 펌업 — 버전·SHA-256·결과 */
    const val FIELD_APK_VERSION_CODE = "avc"
    const val FIELD_APK_VERSION_NAME = "avn"
    const val FIELD_APK_SHA256 = "asha"
    const val FIELD_APK_OK = "aok"
    const val FIELD_APK_MESSAGE = "amsg"
    /** 차선 안내 — [{d:[방향...], v:true/false}] */
    const val FIELD_LANES = "lanes"
    const val FIELD_LANE_DIRS = "d"
    const val FIELD_LANE_VALID = "v"
    /** v2.21: 다음 스텝(다음 회전)의 방향·안내 문장·랜드마크 — 도보 화살표·음성 안내가 쓴다. */
    const val FIELD_NEXT_MANEUVER = "nMv"
    const val FIELD_NEXT_INSTRUCTION = "nIn"
    const val FIELD_NEXT_LANDMARK = "nLm"

    // Voice destination flow
    const val FIELD_VOICE_STATE = "vState"
    const val FIELD_VOICE_DEST = "vDest"
    const val FIELD_VOICE_MODE = "vMode"
    const val FIELD_VOICE_MSG = "vMsg"
    const val FIELD_VOICE_ACTION = "vAction"

    // Route summary
    const val FIELD_SUMMARY_POINTS = "sp"
    const val FIELD_SUMMARY_KIND = "kind"
    const val FIELD_SUMMARY_TITLE = "sTitle"
    const val FIELD_SUMMARY_DETAIL = "sDetail"
    const val FIELD_SUMMARY_DIST = "sDist"
    /** 대중교통 여정 한 줄 요약 (예: "도보 240m → 72번 버스(5정거장) → 도보 120m → 15번 버스(3정거장)") */
    const val FIELD_SUMMARY_CHAIN = "sChain"
    /** 대중교통 총 요금(원) — 모르면 0 */
    const val FIELD_SUMMARY_FARE = "sFare"

    // v2.16: 안경 지도 주요 지점 (관공서·역·주요 교차로·유명 지점)
    /** [{lat, lng, n:짧은 이름, k:종류}] — 중요한 순 최대 5개 */
    const val FIELD_LANDMARKS = "lms"
    const val FIELD_LM_NAME = "n"
    const val FIELD_LM_KIND = "k"

    object MessageType {
        const val STATE = "state"
        const val ROUTE = "route"
        const val STEP = "step"
        const val NOTIFICATION = "notification"
        const val SETTINGS = "settings"
        const val WIFI_CREDS = "wifi_creds"
        const val TILE_REQ = "tile_req"
        const val TILE_RESP = "tile_resp"
        const val APK_START = "apk_start"
        const val APK_CHUNK = "apk_chunk"
        const val APK_END = "apk_end"
        /** v2.21: 안경 앱 버전 보고(안경 → 폰) / 수신·검증 결과(안경 → 폰) */
        const val VERSION_INFO = "version_info"
        const val APK_RESULT = "apk_result"
        const val STEPS_LIST = "steps_list"
        const val SUMMARY = "summary"
        const val VOICE_START = "voice_start"
        const val VOICE_ACTION = "voice_action"
        const val VOICE_PROMPT = "voice_prompt"
        /** v2.16: 주요 지점 목록 */
        const val LANDMARKS = "landmarks"
        /** v2.22: 안경 지도 주변 주유소·충전소 가격 (폰 → 안경) */
        const val FUEL_PRICES = "fuel_prices"
        /** v2.22: 안경 터치 메뉴·결과 넘기기 동작 (안경 → 폰) */
        const val HUD_ACTION = "hud_action"
        /** v2.22: 안경 배터리 보고 (안경 → 폰) */
        const val GLASSES_STATUS = "glasses_status"
        /** v6.3: 안경 → 폰 — 경로·현재 안내(step)를 다시 보내 달라는 요청(안경→폰) */
        const val RESYNC = "resync"
        /** v6.4.1: 폰 → 안경 — SPP 연결 직후 핸드셰이크 응답 */
        const val HELLO_ACK = "hello_ack"
    }

    /** v6.4.1: BT 핸드셰이크 프로토콜 버전 · 필드 이름 */
    const val HELLO_PROTOCOL_VERSION = 1
    const val FIELD_HELLO_PROTOCOL = "protocolVersion"

    /**
     * v6.4.2: **Balni 내비 전용 RFCOMM SPP 서비스 UUID**.
     * 공용 표준 SPP(`00001101-…`)는 다른 SPP 서비스·시스템 레코드와 충돌해 폰 서버에 연결이 닿지 않는
     * 사례가 있어(실기기 v6.4.1 `안경 대기 0대` · 안경 `서버 미응답`) 전용 UUID 를 새로 쓴다.
     * 표준 SPP UUID 와 절대 겹치지 않는 임의 UUID다.
     */
    val BALNI_NAV_UUID: java.util.UUID = java.util.UUID.fromString("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101")

    /** v6.4.2: 구버전(≤v6.4.1) 안경 호환용 표준 SPP UUID — 전용 UUID 다음 순서로만 시도한다. */
    val LEGACY_SPP_UUID: java.util.UUID = java.util.UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
}
