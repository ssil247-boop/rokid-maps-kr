> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 모든 기기·환경에서 검증되지 않았습니다. 일반 사용자는 다운로드 및 설치하지 마세요.**
>
> **⚠️ DO NOT DOWNLOAD / INSTALL** — This repository and its APK builds are **personal experimental, in-development test builds**, unverified across all devices and environments. **General users should NOT download or install the APKs.** Use at your own risk.

---

> ## 한국어 개조판 (Rokid HUD Maps KR)
>
> 로키드 AI 글래스용 내비게이션 앱을 **차량 · 도보 · 대중교통** 3가지 이동 수단, **과속 경고**, **주요 지점 요약**이 되도록 확장한 개조판입니다.
>
> ### 추가된 기능
> - **이동 수단 선택 (차량 / 도보 / 대중교통)**: 폰의 목적지 카드에서 고르고 `내비 시작`을 누르면 해당 모드로 경로를 계산합니다. 폰과 안경 HUD에 모두 표시됩니다.
> - **경로 엔진**
>   - 키 없이 무료 동작: 차량·도보는 OSRM(OpenStreetMap, FOSSGIS `routed-car`/`routed-foot`)을 기본으로 사용합니다.
>   - 한국 정확도용 API 키 입력 (폰의 `경로 API 설정`, 이 휴대폰에만 저장):
>     - **네이버 지도(NAVER Cloud Platform Maps) Client ID / Client Secret**: 한국 차량 길찾기 + 지도 타일 + 주소 검색
>     - **TMAP appKey**: 한국 차량·도보·대중교통
>     - **ODsay API 키**: 한국 대중교통(지하철·버스)
>     - **Google Directions API 키**: 차량·도보·대중교통 (해외 포함)
>   - 자동 우선순위: 차량 `네이버 → TMAP → Google → 무료 OSRM`, 도보 `TMAP → Google → 무료 OSRM`, 대중교통 `TMAP → ODsay → Google`.
>     대중교통은 무료(키 없는) 경로 소스가 없어 **TMAP·ODsay·Google 중 하나의 키가 필요**합니다. 키가 없으면 앱이 안내 문구를 보여 줍니다.
>   - 대중교통 모드에서는 노선명·승차/하차 정류장·정거장 수가 폰과 안경 HUD에 함께 표시됩니다.
> - **과속(속도위반) 안내**: 현재 속도가 제한속도(TMAP appKey가 있으면 TMAP Road API '가까운 도로 찾기'의 제한속도를 우선, 없으면 OpenStreetMap Overpass 자동 조회)를 초과하면
>   - 안경 HUD: 상단에 깜빡이는 `! 과속 ! 62km/h / 제한 50km/h` 배지 + 속도 표시 강조
>   - 폰: 빨간 배너 + TTS 음성 경고 "제한속도 초과입니다. 제한속도 50킬로미터, 현재 속도 62킬로미터입니다. 속도를 줄이세요." (12초 간격, 설정에서 끄기 가능)
> - **과속 단속 카메라 안내 (v2.8)**: 전방 500m 안 과속 단속 카메라를 찾아 안경 HUD `! 320m 전방 과속카메라 · 제한 50km/h`, TTS 1회 안내, 과속 중이면 `띠링띠링` 알림음.
> - **안경 상단 여백 확대 (v2.10)**: 로키드 안경 상단 시스템 바와 겹치던 HUD 상태줄을 아래로 내렸습니다 — 상태줄 기본선 y=60, 내용 시작 y=66, 과속 배지 y=74. `BT:연결`·`WiFi`·`GPS:양호/수신불량`·배터리·모드 표시가 안경 OS 상단 바 아래에 깔끔히 놓이고, 지도·나침반·과속 배지·요약과 겹치지 않습니다.
> - **안경 지도 윤곽선 모드 (v2.11)**: 안경 지도가 **건물·도로 윤곽선만** 표시합니다. 타일을 받은 뒤 백그라운드에서 밝기 기울기(Sobel)+방향 억제로 **1px 윤곽선**만 남기고 바탕·건물·도로 안쪽은 **완전 검정(투명)** 으로 지웁니다 — 도파관에서 안쪽 음영이 완전히 꺼져 운전 시야를 가리지 않습니다. 선 색은 `#00FF66` 계열 초록이고, 타일 가공 결과는 메모리 캐시에 넣어 `onDraw` 는 그리기만 합니다.
> - **안전운전 모드 (v2.11)**: 목적지가 없을 때(안내·경로 없음)는 지도는 그대로 두고 아래 정보 영역을 `안전운전 모드` 패널로 바꿉니다 — 큰 **현재 속도**, **제한속도**, **전방 과속카메라**(`! 320m 전방 과속카메라`), `탭: 음성 목적지` 안내. 지도에는 실시간 GPS 위치 화살표와 윤곽선 지도가 계속 보입니다. 안내를 시작하면 자동으로 일반 내비 화면으로 돌아갑니다.
> - **도보 지도 확대 (v2.11)**: 도보 안내 중에는 지도 확대를 **zoom 18**(차량·대중교통 16)로 올려 보도·골목·건물 윤곽선을 4배 크게 보여 주고, 지도 중심을 진행 방향으로 화면 높이의 18%만큼 밀어 **걸어갈 길이 위쪽에** 오도록 했습니다(내 위치 화살표는 그만큼 아래).
> - **안경 전송 진단 (v2.11)**: 폰 화면 위치 상태줄에 `· 안경전송 1대` / `· 안경전송 0대(대기)` / `· 안경전송 N대 (N초째 갱신 없음)` 를 함께 표시합니다. 서비스가 이미 실행 중이어도 좌표가 한 번도 없으면 위치 수신을 다시 등록합니다.
> - **자동 음성 질문 제거 (v2.12)**: 안경 앱을 켜면 더 이상 `목적지를 말씀하세요`를 자동으로 묻지 않고 **안전운전 모드로 조용히** 시작합니다. 음성 목적지 검색은 **안경을 한 번 탭했을 때만** 시작되고, 안내(Step)·경로(Route)가 폰에서 도착하면 자동으로 떠 있던 음성 질문은 바로 지워집니다(내비 중 탭해 연 음성 명령은 유지). 폰에서 목적지·대중교통 경로를 고르면 진행 중이던 폰 쪽 음성 듣기/재시도도 즉시 멈춥니다.
> - **대중교통 총 요금 (v2.12)**: 안경 **요약 HUD** 헤더가 `대중교통 · 3.4 km · 약 28분 · 1,500원`처럼 **총 요금**을 함께 보여 주고, 폰의 경로 선택 목록·선택한 경로 카드·안내 시작 후 경로 정보에도 `총 요금 1,500원`을 표시합니다(API가 요금을 줄 때만).
> - **교차로 차선 박스 (v2.13)**: 화면을 단순하게 두려고 **차선을 1칸씩 나열하던 막대와 `1·2차로 좌회전 가능` 문구 줄을 없앴습니다.** 직진·일반 도로 구간에는 차선 안내가 전혀 나오지 않고, **주요 교차로(좌/우회전·급회전·유턴·분기점·램프·회전교차로) 300m 안**에서만 높이 20px 작은 녹색 테두리 박스 하나에 `1차선`·`1·2차선`·`3·4차선`처럼 진입 차선만 짧게 표시합니다. 완만한 꺾임(slight)·차선 유지·합류·직진은 표시하지 않습니다. 차선 정보가 없으면 지어내지 않고 박스를 띄우지 않습니다.
> - **대중교통 경로 선택 (v2.9)**: 대중교통 모드에서 목적지를 고르면 경로 후보를 최대 5개까지 보여 줍니다 — `🚌 버스` / `🚇 지하철` / `🚌🚇 버스+지하철`, `⚡ 최단시간`·`🔄 최소환승` 뱃지, 소요시간·요금·환승 횟수·여정 한 줄 요약, 그리고 각 후보의 **첫 승차 정류장/역 실시간 도착 시간**(`🟢 72번 버스 · 3분 후 도착 (2정거장 전)`)까지. 더 빨리 오는 노선을 보고 골라 탈 수 있습니다.
> - **주요 지점 요약**: 경로 계산 직후 출발·주요 회전·환승(노선/승하차/정거장 수)·목적지 도착을 요약합니다.
>   - 폰: 실시간 안내 아래 `주요 지점 요약` 카드
>   - 안경: 화면을 **길게 누르면** `전체 → 코너 → 요약` 순서로 바뀌며 요약 HUD가 표시됩니다. (v2.6부터 한 번 탭 = 음성 명령)
>   - TTS가 켜져 있으면 경로 요약을 음성으로 안내합니다.
> - **한국어 UI**: 폰 화면과 안경 HUD 문구·안내 음성(TTS)을 한국어로 정리했습니다.
>
> ### v2.1 추가 기능
> - **네이버 지도(NAVER Maps API) 연동** — 폰의 `경로 API 설정`에 네이버 클라우드 플랫폼(NCP) Maps 애플리케이션의 **Client ID / Client Secret**을 넣으면 아래 세 가지가 네이버 지도로 바뀝니다. (공식 REST API `maps.apigw.ntruss.com`만 사용합니다.)
>   - **지도 타일**: 안경이 요청하는 Web Mercator `z/x/y` 타일을 **Static Map API**(`/map-static/v2/raster`, `center`+`level`+`scale=2`+`format=png`)로 받아 전달합니다. 실패·한도 초과·키 없음이면 기존 CartoDB Dark Matter 타일로 자동 대체합니다.
>   - **주소 검색**: **Geocoding API**(`/map-geocode/v2/geocode`)로 도로명/지번 주소를 우선 검색하고, 결과가 없으면 Nominatim으로 대체합니다.
>   - **차량 길찾기**: **Directions 5 API**(`/map-direction/v1/driving`, `option=traoptimal`)의 `summary`·`path`·`guide`를 파싱해 회전 안내·경로선으로 변환합니다. (네이버 지도는 차량 경로만 제공하므로 도보·대중교통은 기존 엔진을 사용합니다.)
> - **대중교통 실시간 도착·출발 시각**
>   - 경로 응답의 구간별 **출발·도착 시각**을 `14:05 출발 → 14:22 도착` 형태로 폰 안내·`주요 지점 요약`·안경 HUD에 표시합니다. (API가 시각을 주지 않는 구간은 지금 시각 + 누적 소요시간으로 계산합니다.)
>   - **버스**: 공공데이터포털(data.go.kr) 국토교통부 TAGO — 승차 정류장 좌표로 주변 정류소를 찾고(`BusSttnInfoInqireService`), 해당 노선의 도착 예정(`ArvlInfoInqireService`)을 조회해 `실시간 약 4분 후 도착 (3정거장 전)`으로 표시합니다.
>   - **지하철**: 서울 열린데이터광장 실시간 도착(`swopenAPI.seoul.go.kr`)으로 `실시간 3분 후 도착 · 성수행`을 표시합니다.
>   - 키가 없거나 조회에 실패하면 예정 시각만 조용히 표시합니다(안내가 끊기지 않습니다).
>
> ### v2.2 추가 기능 — 안경에서 음성으로 목적지 말하기
> 안경 앱을 켜고 폰과 연결되면, 경로가 없을 때 **"목적지를 말씀하세요"** 라고 음성으로 묻고 바로 안내를 시작할 수 있습니다.
> 1. 안경이 폰에 음성 검색을 요청하면 폰이 **블루투스 SCO 마이크(안경 마이크)** 로 목적지를 듣습니다. (SCO를 못 쓰면 폰 마이크)
> 2. 인식된 이름을 기존 검색 엔진(**네이버 Geocoding → Nominatim**)으로 찾고, TTS로 **"○○○ 찾았습니다. 안내를 시작할까요? 차량, 대중교통, 도보 중 말씀해 주세요."** 라고 묻습니다.
> 3. **"차량" · "자동차" · "대중교통" · "버스" · "지하철" · "도보" · "걷기"** 를 말하면 그 수단으로 즉시 출발하고, **"시작" · "네"** 는 현재 선택된 수단으로 출발, **"취소"** 는 종료합니다.
> 4. 안경 HUD에 단계가 크게 표시됩니다: `듣는 중` → `찾는 중` → `확인`(목적지 + `[차량] [대중교통] [도보]` 선택 표시).
> 5. 음성이 어려우면 안경 터치로도 됩니다: **한 번 탭 = 수단 변경(또는 다시 듣기)**, **길게 누르기 = 출발**, **두 번 탭 = 앱 종료**.
> - 폰 앱에서 **마이크(RECORD_AUDIO)** 권한을 허용해야 하며, 안드로이드 14+ 에서는 포그라운드 서비스가 `microphone` 타입으로 함께 동작합니다.
> - 음성 인식은 폰에 설치된 **OS 음성 인식 서비스(예: Google 앱)** 를 사용합니다. 인식 서비스가 없거나 한국어를 지원하지 않으면 화면·터치 안내로만 동작합니다.
>
> ### v2.3 추가 기능 — 대중교통 현재 정거장 · 도보 정밀 안내 · 회전 지점 랜드마크 · 차선 안내
> **① 대중교통 승차 중 현재 정거장/역 안내**
> - 승차 구간의 경유 정류장 목록을 TMAP(`passStopList.stationList`)·ODsay(`passStopList.stations`)·Google(`transit_details`)에서 읽어, 이동하면서 GPS로 **지금 지나는 정류장/역**을 판정합니다(150m 반경 진입, 뒤로 되돌아가지 않는 커서).
> - 폰: 안내 아래 초록 배너 `🚏 이번 역: 교대역 · 하차까지 2정거장`, 안경 HUD: 현재 안내 아래 같은 줄.
> - TTS(음성 안내가 켜져 있을 때): 정류장마다 **1회만** — `이번 역은 교대역입니다. 하차까지 2정거장 남았습니다.` / 하차 1정거장 전 `다음 역 논현역에서 내리세요.` / 하차역 도달 `이번 역 교대역에서 하차하세요.`
>
> **② 도보 정밀 안내**
> - 도보에서는 다음 안내 지점까지 거리를 **1m 단위**로 1초마다 갱신합니다(폰 화면·안경 HUD·TTS 모두 `28미터 후`처럼 정확히).
> - 도보의 스텝 전환 반경을 **15m**로 줄여 걷는 흐름에 맞췄습니다(차량 150m, 대중교통 승차 구간 60m).
> - 방향 화살표를 **Canvas 벡터 도형**으로 그립니다 — 직진 ↑, 좌회전 ↰, 우회전 ↱, 왼쪽 대각선 ↖, 오른쪽 대각선 ↗, 급좌회전 ↙, 급우회전 ↘, U턴 ↺, 회전교차로. 유니코드 글리프가 깨지지 않습니다.
> - OSRM(`slight/sharp left·right`, `uturn`), TMAP 보행자(`turnType` 8시/10시/2시/4시 방향 포함), Google(`turn-slight-left` 등) maneuver를 같은 8방향 키로 정규화했습니다.
>
> **③ 회전 지점 대표 상점/건물**
> - 좌회전·우회전·U턴 지점(반경 50m)의 대표 상점/건물을 백그라운드로 미리 조회해 안내에 붙입니다: `📍 스타벅스 강남역점 앞`.
> - 데이터: **NCP Reverse Geocoding**(`addition0.value` 건물명, 네이버 키가 있을 때) + **OpenStreetMap Overpass API**(`shop`/`amenity`/`office`/`building` 중 이름이 있는 가장 가까운 지점, 키 불필요). 비공식 크롤링은 쓰지 않습니다.
> - 조회 실패·미존재 시에는 아무것도 표시하지 않고 기존 안내만 그대로 진행합니다(안내 지연 없음).
>
> **④ 차선 안내**
> - **OSRM** `step.intersections[].lanes`(indications·valid)를 그대로 사용하고, 없으면 회전 지점 30m 안 도로의 **OSM `turn:lanes`** 태그를 조회해 보강합니다. 둘 다 없으면 **차선 표시를 하지 않습니다**(차선 수를 지어내지 않음).
> - 안경 HUD: 회전 안내 아래 차선 칸을 그리고, 이번 회전에 쓸 수 있는 차선은 밝은 녹색·아닌 차선은 흐린 녹색으로 표시하며 `1·2차로 좌회전 가능` 문구를 함께 보여 줍니다. **(v2.13에서 이 차선 막대·문구는 없어지고 주요 교차로에서만 작은 차선 박스 하나로 바뀌었습니다 — 아래 v2.13 참고)**
> - 폰: `차선: [1차로 ↰] [2차로 ↰↑] [3차로 ↑] · 1·2차로 좌회전 가능`
>
> ### v2.6 추가 기능 — 대중교통 하차·환승 안내 · 자동 도보 내비 · 음성 "경로 취소/재검색"
> **① 하차·환승 도보 안내 (TTS + HUD)**
> - 승차 구간마다 하차 정류장/역 좌표와 그 다음 수단(환승 승차 또는 도보 후 목적지)을 함께 추적합니다(ODsay · TMAP · Google 응답의 도보 스텝에 도착 좌표를 채움).
> - 하차 1정거장 전 또는 하차역 150m 안에서 TTS: `"잠시 후 교대역에서 하차하세요. 다음은 72번 버스 방면 도보 240미터 이동입니다."` / 하차역 도착: `"이번 역 교대역에서 하차하세요. 도보 240미터 이동해 72번 버스 승차입니다."`
> - HUD 한 줄(`transitStopInfo`): `하차 후 환승 · 도보 240m → 72번 버스` / `하차 후 도보 320m → 목적지`. 도보 구간에서는 `환승 도보 240m → 72번 버스`, `도보 320m → 목적지`처럼 남은 거리를 보여 줍니다.
>
> **② 지상 도보 구간 자동 도보 내비 전환**
> - 대중교통 경로의 도보 구간(최초 도보 · 환승 도보 · 마지막 도보)에서 **지상(GPS 정확도 60m 이하) · 도보 이동(속도 3m/s 이하) · 남은 거리 30m 이상**이면 자동으로 보행자 경로를 받아 턴바이턴 도보 스텝으로 펼칩니다: TMAP 보행자(키 있으면) → Google → 무료 OSRM foot. 조회 실패 시 기존 도보 폴리라인을 방향 변화(25° 이상) 기준으로 회전 지점으로 나눠 대체합니다.
> - 펼쳐진 도보 구간은 도보 내비 스타일로 안내합니다: 1m 단위 정밀 거리(폰 1초 갱신 · 안경 1m 표시), 8방향 Canvas 벡터 화살표, 회전 지점 랜드마크(TurnLandmarkClient), 도보 TTS(`speakWalk`), 지도 경로선도 도보 경로로 치환.
> - 도보 스텝 전환 반경 15m, 다음 승차 정류장/역 **35m 안**에 도착하면 자동으로 다음 대중교통 승차 구간(노선·정류장 진행 안내)으로 돌아갑니다. 대중교통 경로의 나머지 구간은 그대로 유지합니다.
> - 안경 HUD는 상태 메시지의 `travelMode`로 도보 구간에서 도보 모드(1m 거리 · 회전 알림 반경 40m)를 즉시 전환합니다.
>
> **③ 음성 명령 — "경로 취소" · "재검색"**
> - 내비 중 안경을 **한 번 탭**하면 음성 명령을 듣습니다: `경로 취소`(안내 취소 · 경로 종료 · 안내 종료 · 네비 종료 · 취소) → 진행 중인 안내를 즉시 중단하고 `"경로 안내를 취소했습니다."` → 폰·안경 HUD가 `내비게이션 대기 중...`으로 돌아갑니다.
> - `재검색`(경로 재검색 · 다시 검색 · 목적지 재검색) → `"새로운 목적지를 말씀해 주세요."` 프롬프트와 함께 목적지 음성 검색 단계로 돌아갑니다(확인 단계에서도 동작). 새 목적지를 바로 말해도 됩니다.
> - 안경 레이아웃 전환(전체 → 코너 → 요약)은 **길게 누르기**로 옮겼습니다.
> - 폰에서 목적지를 검색해 `내비 시작`을 누르면 진행 중이던 음성 대화를 조용히 정리하고 안경 HUD의 음성 오버레이를 바로 지웁니다(안경이 `"목적지를 말씀하세요"`를 다시 묻지 않음).
>
> ### v2.7 추가 기능 — 출발 도보 내비 즉시 시작 · 여정 요약 · 경로 취소 · GPS 보강
> **① 첫 승차 정류장/역까지 도보 안내가 즉시 시작**
> - 대중교통 경로가 도보로 시작하면 경로 계산 직후 **30초 쿨다운을 기다리지 않고** 바로 도보 안내 모드(`travelMode="walking"`: 1m 카운트다운 · 8방향 벡터 화살표 · 회전 지점 랜드마크 · 도보 TTS)로 전환하고, `RoutingEngine(WALKING)`(TMAP 보행자 → Google → OSRM foot)으로 보행자 턴바이턴 경로를 받아 첫 도보 구간을 펼칩니다.
> - 대중교통 응답에 최초 도보 구간이 없어도 첫 승차 정류장/역이 현재 위치에서 **30m 넘게** 떨어져 있으면 `현재 위치 → 첫 승차 정류장` 도보 구간을 만들어 넣어 출발부터 걷기 안내가 나옵니다.
> - 첫 승차 정류장/역 **35m 안**에 도착하면 자동으로 대중교통 승차 구간(노선·정거장 진행 안내)으로 넘어갑니다.
>
> **② 대중교통 여정 한 줄 요약**
> - `도보 240m → 72번 버스(5정거장) → 도보 120m → 15번 버스(3정거장) → 도보 180m` 처럼 경로를 한 줄로 보여 줍니다(20m 미만 도보는 생략, 버스 `(N정거장)` · 지하철 `(N역)`).
> - 폰: 목적지 카드(`경로 카드`)와 내비 중 안내 카드 최상단.
> - 안경: 요약 HUD(`주요 지점 요약`, 길게 눌러 전환) 맨 위.
> - TTS가 켜져 있으면 시작할 때 `"도보 240미터, 72번 버스 5정거장, 환승 후 15번 버스 3정거장 순으로 안내합니다."` 를 먼저 읽습니다.
>
> **③ `경로 취소` 버튼을 안내 카드 맨 위로**
> - 내비 중 전체 단계 목록을 스크롤하지 않아도 바로 보이도록 `경로 취소` 버튼(기존 `내비 종료`)을 실시간 안내 카드 **최상단**으로 옮겼습니다.
>
> **④ 실내 위치 수신 보강 + GPS 수신불량 표시**
> - `FusedLocationProviderClient` 에 더해 Android `LocationManager` 의 `GPS/NETWORK/PASSIVE` 마지막 위치로 위치를 즉시 채우고, `GPS_PROVIDER`·`NETWORK_PROVIDER` 위치 업데이트도 함께 등록합니다(실내·음영에서 위치가 0으로 남는 문제 완화).
> - 폰 화면 상단 상태 카드: `위치 수신 중 (정확도 12m)` / `📍 GPS 수신불량 (실내/신호 약함, 정확도 120m)` / `📍 GPS 수신불량 (실내/신호 약함 · 폰 GPS 켜짐 확인)` — 2초마다 갱신되어 GPS 상태를 바로 알 수 있습니다.
> - 안경 상태줄: `GPS:수신불량` / `GPS:양호` — 정확도 80m 초과·15초 이상 새 fix 없음·좌표 없음이면 수신불량으로 표시합니다. 좌표가 남아 있으면 지도는 마지막/네트워크 위치를 계속 보여 줍니다. (v2.8에서 오탐 완화: 정확도 200m 초과·60초 이상 새 fix 없음 기준으로 변경)
>
> ### v2.8 추가 기능 — 지하철 GPS 음영 시간기반 안내 · GPS 기준 완화 · 과속카메라 · 맵데이터 자동 현행화
> **① 지하철 등 GPS 음영구간 시간기반 자동 안내**
> - 대중교통 승차 구간(지하철·버스)에서 GPS 품질이 `NONE`/`POOR`이면 승차 구간에 들어온 시각과 구간 소요시간(`step.duration`)·경유 정류장 목록(`passStops`)으로 진행을 추정합니다(1초 ticker + 5초 상태 재전송에서 갱신).
> - HUD: `시간추정 · 강남역 → 교대역 · 하차까지 2정거장(약 4분)` / 하차역 도착 20초 전부터 `시간추정 · 교대역 하차 임박 · 하차 후 환승 · 도보 240m → 72번 버스`.
> - GPS 없이도 **하차 1정거장 전**과 **하차역 도착 임박** TTS·HUD 하차/환승 안내가 울립니다. 남은 거리(`distToNextStep`)도 남은 승차 거리 추정값으로 전달합니다.
> - GPS가 `GOOD`(정확도 200m 이하·60초 이내 fix)으로 회복되면 커서·안내 이력을 그대로 두고 GPS 기반 정류장 매칭으로 바로 전환합니다. GPS 불량 fix로 승차 스텝을 지나쳤다고 오판하지 않습니다.
>
> **② 창가 실내 `GPS 수신불량` 오탐 기준 완화**
> - `GPS_POOR_ACCURACY_M` 80m → **200m**, `GPS_STALE_MS` 15초 → **60초**. 정지 중 Fused 갱신이 뜸해지거나 창가 Wi-Fi 위치 정확도가 ~100m여도 수신불량으로 오탐하지 않습니다(Fused·LocationManager 위치 모두 같은 기준).
>
> **③ 안경 HUD 상단 상태줄 위치 조정**
> - 상태줄(`BT:연결 WiFi:연결 BAT:.. GPS:양호 속도 제한`)을 y=14 → **y=32** 로 내려 안경 디스플레이 상단과 겹치지 않게 했고, 지도·지시·요약 등 상단 내용도 같은 만큼 내렸습니다. 과속 배지(`top=46`)·과속카메라 줄은 그 아래에 흐름에 맞춰 그려 겹치지 않습니다.
>
> **④ 과속 단속 카메라 전방 안내 + 과속 시 `띠링띠링`**
> - Overpass `node["highway"="speed_camera"](around:2000)` 로 과속 단속 카메라를 조회해 격자 캐시(30분 TTL)합니다.
> - 차량 모드에서 전방 500m·진행방위 ±60°(정지·방위 없음이면 거리 감소) 안의 가장 가까운 카메라를 찾아 안경 HUD에 `! 320m 전방 과속카메라 · 제한 50km/h` (모노크롬 안경이라 📷 이모지 대신 `!`) 표시.
> - 카메라가 처음 500m 안에 들어오면 TTS 1회: `"전방 400미터 과속 단속 카메라가 있습니다. 제한속도 50킬로미터입니다."`
> - 과속(제한속도+3km/h 초과, 카메라에 `maxspeed`가 있으면 그것을 우선·없으면 도로 제한속도)이면 지나갈 때까지(또는 감속할 때까지) **2초 간격** `ToneGenerator` 짧은 고음 두 번(`띠링띠링`)을 재생합니다.
> - **제한속도 출처**: TMAP appKey가 있으면 TMAP Road API **'가까운 도로 찾기'**(`GET /tmap/road/nearToRoad`, 응답 `resultData.header.speed`=제한속도 km/h)를 우선 사용(메모리 캐시 30분, 디스크 저장 안 함)하고, TMAP 값이 없거나 키가 없으면 OSM Overpass `maxspeed`로 대체합니다.
> - **단속카메라 출처**: TMAP 경로안내 응답과 TMAP Open API에는 단속카메라 좌표 데이터가 없어 카메라는 **OSM Overpass**(`highway=speed_camera`)** 만 사용합니다**(지어낸 필드 없음).
>
> **⑤ 주기적 맵데이터 자동 현행화**
> - 지도 타일 디스크 캐시(`DiskTileCache`, Naver 타일 캐시 포함): **7일 TTL** — `lastModified()`(내려받은 시각) 기준으로 7일 지난 타일은 자동 만료·삭제되어 다시 내려받습니다.
> - 제한속도·과속카메라 격자 캐시(`OverpassSpeedLimitClient`): **30분 TTL** — 만료되면 자동으로 다시 조회해 도로·단속 정보를 현행화합니다.
>
> ### v2.9 추가 기능 — 대중교통 다중 경로 선택 · 첫 승차 정류장 실시간 도착
> **① 대중교통 다중 경로 (최대 5개 후보)**
> - TMAP `metaData.plan.itineraries[]`(`count` 10 요청), ODsay `result.path[]`(지하철/버스/버스+지하철 pathType 1·2·3), Google Directions `routes[]`(`alternatives=true`)에서 여러 대중교통 경로를 파싱합니다.
> - 후보마다 모드 분류(`🚌 버스` / `🚇 지하철` / `🚌🚇 버스+지하철`), `⚡ 최단시간`·`🔄 최소환승` 뱃지, 소요시간, 요금(TMAP `fare.regular.totalFare` · ODsay `info.payment` · Google `fare.value`), 환승 횟수, 여정 한 줄 요약(`도보 240m → 72번 버스(5정거장) → 도보 120m`)을 붙입니다.
> - 같은 여정·같은 소요시간(분) 후보는 중복 제거하고, 소요시간 짧은 순으로 최대 5개를 보여 줍니다.
> **② 폰 화면의 "대중교통 경로 선택" 목록**
> - 목적지를 고른 뒤 수단을 `🚌 대중교통`으로 선택(또는 전환)하면 `경로 카드` 안에 후보 목록이 펼쳐집니다: `⚡ 최단시간 · 🚌 버스 · 32분 · 1,500원 · 환승 0회` + `도보 240m → 72번 버스(5정거장) → 도보 120m`.
> - `⚡ 최단시간` 후보가 기본 선택되어 바로 `내비 시작`을 누를 수 있고, 다른 후보를 탭하면 선택이 옮겨가며 여정 요약(`routeChainText`)이 미리 표시됩니다. `내비 시작`은 선택한 경로로 바로 안내합니다.
> - 목록을 아직 못 불러온 상태에서 `내비 시작`을 누르거나 안경에서 음성으로 시작하면 가장 빠른 경로로 계산합니다.
> **③ 후보별 첫 승차 정류장/역 실시간 도착 시간**
> - 각 후보 줄 아래에 첫 승차 정류소/역의 실시간 도착을 비동기로 조회해 표시합니다: `🟢 72번 버스 · 3분 후 도착 (2정거장 전)` / `🚇 2호선 · 4분 후 도착 · 성수행` (TAGO 버스 `busArrival` · 서울 열린데이터광장 지하철 `subwayArrival`).
> - 키가 없거나 조회에 실패하면 `도착정보 없음 · 예정 HH:mm`으로 표시합니다.
>
> ### v2.10 추가 기능 — 안경 상단 여백 확대 (상태줄 겹침 해소)
> - 안경 HUD의 상태줄 기본선을 `32` → **`60`**으로 내렸습니다(`STATUS_BAR_Y`). 로키드 안경의 상단 시스템 바/엣지와 상태줄 글자(`BT:연결`, `WiFi`, `GPS:양호`/`GPS:수신불량`, `BAT`, 속도·제한속도, 우측 모드 표시)가 겹치지 않습니다.
> - 상태줄을 내린 만큼 아래 내용도 함께 내렸습니다: `STATUS_BAR_SHIFT = STATUS_BAR_Y - 14`(→46), 내용 시작선 `CONTENT_TOP = STATUS_BAR_Y + 6`(→66).
> - 과속 배지(`! 과속 ! 62km/h / 제한 50km/h`) 상단을 `46` → **`74`**로 내려 상태줄 아래에서 깜빡입니다.
> - **전체 화면**: 지도 상단 66, 나침반 중심 `CONTENT_TOP + 36`(→102, 원 위쪽 66) — 상태줄·과속 배지와 겹치지 않습니다(과속 배지가 뜨면 나침반은 배지 아래로).
> - **코너 모드**: 지시 글자 시작 66(과속 배지가 뜨면 106). **요약 모드**: `주요 지점 요약` 제목 86(과속 배지가 뜨면 126). **스트립·스플릿**: 내용이 하단 25%만 사용해 영향 없음.
> - **회전 알림 오버레이**는 `max(화면높이×0.15, CONTENT_TOP+6)`에서 시작해 상태줄을 가리지 않습니다.
>
> ### v2.5 변경 — 안경 음성 검색에 TMAP 장소 검색 연결
> - **안경 음성 목적지 검색(`VoiceNavigator`)**: TMAP appKey가 있으면 **TMAP POI 통합검색**(`/tmap/pois`, 최대 5건)을 먼저 호출합니다(폰 검색과 동일). 현재 위치(`lastLat`/`lastLng`)를 `centerLat`/`centerLon`으로 넘겨 가까운 장소(예: 인천 도화갈비)가 먼저 나오도록 했습니다. TMAP 결과가 없거나 키가 없으면 네이버 주소 검색 → Nominatim 순으로 대체합니다.
>
> ### v2.4 추가 기능 — TMAP 장소 검색 · 실내 GPS 개선 · 기본 엔진 · 후원 링크 설정
> - **TMAP POI(장소·상호명) 검색**: `경로 API 설정`에 TMAP appKey가 있으면 **TMAP POI 통합검색**(`/tmap/pois`)으로 `도화갈비` 같은 상호·식당·역명을 먼저 찾고, 네이버 지도 키가 있으면 주소 검색(Geocoding)도 함께 합칩니다(좌표 30m 이내 같은 장소는 중복 제거). 결과가 없을 때만 무료 Nominatim으로 대체합니다. 현재 위치(`centerLat`/`centerLon`)를 함께 보내 주변 결과를 우선 가져옵니다.
> - **검색 상태 표시**: 검색창 바로 아래에 `검색 중... "도화갈비"` → `검색 결과 3개 · TMAP` / `검색 결과가 없습니다` 문구가 바로 표시됩니다. 결과가 없어도 버튼이 멈춘 것처럼 보이지 않습니다.
> - **실내에서도 위치 표시(`GPS 대기 중...` 해소)**: 스트리밍 시작 시 마지막으로 알려진 위치를 즉시 반영하고, `PRIORITY_BALANCED_POWER_ACCURACY`(Wi-Fi·기지국 위치)와 `PRIORITY_HIGH_ACCURACY`(GPS) 요청을 함께 등록합니다. 안경이 새로 블루투스 연결되면 최신 위치 상태를 즉시 다시 보냅니다.
> - **기본 경로 엔진**: 엔진을 따로 고른 적이 없거나, Google을 골랐는데 Google 키가 없고 TMAP 키가 있으면 **TMAP을 기본**으로 사용합니다(Google 키가 없는 상태에서 Google 엔진이 실패하던 문제 해결).
> - **후원 링크 설정**: 원작자의 Buy Me a Coffee 링크를 제거했습니다. `커피 한 잔 후원하기` 버튼은 기본값으로 카카오페이 송금 링크(`https://qr.kakaopay.com/281006011000037244641399`)를 바로 열며, `경로 API 설정`의 `후원 링크` 입력칸(또는 버튼 길게 누르기)에서 다른 카카오페이·토스 송금 링크로 바꿀 수 있습니다. 링크는 휴대폰에만 저장됩니다.

> ### 네이버 지도 키 발급 (선택)
> 1. <https://www.ncloud.com> 가입 → **Console → Services → AI·NAVER API → Maps** 에서 이용 신청
> 2. 사용할 API(**Static Map**, **Geocoding**, **Directions 5**)를 선택하고 **Application 등록** (Android 앱이므로 인증 방식은 **ID-KEY 인증**)
> 3. 발급된 **Client ID** 와 **Client Secret** 을 폰 앱 `경로 API 설정`의 `Naver Client ID` / `Naver Client Secret` 에 입력 → `API 키 저장`
> 4. 호출 한도·요금은 NCP 콘솔의 Maps 이용 정책을 따릅니다. 앱은 타일을 디스크에 캐시해 같은 타일을 다시 요청하지 않습니다.
>
> ### 대중교통 실시간 키 발급 (선택)
> - **버스**: <https://www.data.go.kr> → `국토교통부(TAGO) 버스도착정보 조회 서비스` 활용신청 → 일반 인증키(Encoding/Decoding) 중 하나를 `공공데이터포털 인증키`에 입력
> - **지하철**: <https://data.seoul.go.kr> → `서울교통공사_지하철 실시간 도착정보` 인증키 신청 → `서울 열린데이터광장 키`에 입력
> - 두 키 모두 **본인이 발급받은 키만** 사용하며, 앱·저장소에 어떤 키도 하드코딩되어 있지 않습니다.
>
> ### 설치 (테스트 기기 전용)
> - 최신 빌드(v2.13, versionCode 15): Release [`apk-latest`](https://github.com/ssil247-boop/rokid-maps-kr/releases/tag/apk-latest) 에 올라 있는 폰용·안경용 APK는 **개발자 본인의 테스트 기기 전용**입니다. **일반 사용자는 다운로드·설치하지 마세요.** (자동 빌드 워크플로 원문은 `docs/github-workflow-build.yml` — 저장소 권한상 `.github/workflows/`에 직접 두지 못했습니다.)
> - 폰: `rokid-hud-maps-phone-debug.apk` 설치
> - 안경: `adb install -r rokid-hud-maps-glasses-debug.apk` 또는 폰 앱의 "앱 업데이트" 버튼으로 전송
>
> ### 로컬 빌드
> ```bash
> ./gradlew :phone:assembleDebug :glasses:assembleDebug
> ```
> 결과: `phone/build/outputs/apk/debug/phone-debug.apk`, `glasses/build/outputs/apk/debug/glasses-debug.apk`

---

## 📜 개발 및 버전별 이력 (v2.0 ~ v2.13)

`chartmann1590/Rokid-Maps`(업스트림 v1.0)를 기반으로 개조·개발한 이력입니다. 각 버전에서 발생한 오류와 수정 내용도 함께 기록합니다.

| 버전 | versionCode | 날짜 | 핵심 변경 | 주요 오류·수정 |
| --- | --- | --- | --- | --- |
| v2.0 | 2 | 2026-12-16 | 한국어 개조판 시작: 차량·도보·대중교통 3모드, 과속 경고 HUD+TTS, 주요 지점 요약 HUD | OSM/Nominatim만 사용(한국 POI·대중교통 실시간 API 없음) |
| v2.1 | 3 | 2026-12-16 | 네이버 지도(타일·주소·차량 경로) + 공공데이터(TAGO 버스·서울 지하철) 실시간 도착, 출처 표기 | 정적 지도 이미지 깨짐, 실시간 필드 미전달, 버스 노선·지하철 호선 매칭 오류 수정 |
| v2.2 | 4 | 2026-12-16 | 안경 음성 목적지 인식·수단 선택 후 출발 | 샘플 키 안내 문구 제거(사용자 발급 키만 사용) |
| v2.3 | 5 | 2026-12-16 | 대중교통 현재 정거장 추적·TTS, 도보 1m 카운트다운·8방향 벡터 화살표, 회전 지점 랜드마크, 차선 안내 | 한국어 템플릿 바인딩 오류, 차선 방향 토큰·OSM turn:lanes 처리 보강 |
| v2.4 | 6 | 2026-12-16 | TMAP POI 검색, 실내 GPS, 기본 엔진 TMAP, 후원 링크 설정 | 실기기 테스트에서 나온 오류 4건 수정(아래 참고) |
| v2.5 | 7 | 2026-12-16 | 안경 음성 검색에 TMAP POI 검색 연결(현재 위치 중심) | 음성 검색이 여전히 Nominatim을 쓰던 버그 수정 |
| v2.6 | 8 | 2026-12-16 | 대중교통 하차·환승 도보 안내, 지상 도보 구간 자동 도보 내비 전환, 음성 명령 "경로 취소·재검색" | 폰에서 내비 시작 시 안경 음성 질문이 다시 뜨던 문제 수정 |
| v2.7 | 9 | 2026-12-16 | 출발 도보 내비 즉시 시작, 대중교통 여정 요약(도보 240m → 72번 버스(5정거장) → …), "경로 취소" 버튼 상단 고정, LocationManager 대체 위치 + GPS 수신불량 표시 | 초기 도보 구간이 30초 쿨다운까지 펼쳐지지 않던 문제, 실내에서 위치가 0으로 남던 문제 |
| v2.8 | 10 | 2026-12-16 | 지하철 GPS 음영 시간기반 안내(시간추정·하차 임박 TTS), GPS 수신불량 기준 완화(200m·60초), 안경 상태줄 위치 조정, 과속 단속 카메라 전방 안내 + 과속 시 띠링띠링, TMAP 제한속도 우선, 타일 7일·제한속도 30분 TTL 자동 현행화 | 하차 안내 조건 정리, 카메라 정지·방위 없음/통과 판정 보강, TMAP 제한속도 실패 시 Overpass 대체 |
| v2.9 | 11 | 2026-12-16 | 대중교통 다중 경로 선택(버스/지하철/버스+지하철, ⚡ 최단시간·🔄 최소환승, 요금·환승 수, 중복 제거 최대 5개), 폰 경로 선택 목록 + 선택 경로로 안내 시작, 후보별 첫 승차 정류장/역 실시간 도착 시간 | 후보 일괄 보강에서 실시간 조회를 분리해 목록 지연 방지, 중지 후 목록 재조회 중복 정리 |
| v2.10 | 12 | 2026-12-16 | 안경 상단 여백 확대: 상태줄 y 32→60, 내용 시작 66, 과속 배지 46→74, 나침반·지도·요약·회전 알림을 상태줄 아래로 정리 | 상태줄이 안경 상단 시스템 바와 겹치던 문제, 회전 알림 오버레이가 상태줄을 덮던 문제 |
| v2.11 | 13 | 2026-12-16 | 안경 지도 **윤곽선 모드**(건물·도로 1px 초록 윤곽선, 안쪽은 완전 검정), 목적지 없을 때 **안전운전 모드**(속도·제한속도·카메라 패널), 도보 지도 zoom 18 + 진행방향 중심, 폰 화면 안경전송 진단 | 무료 CartoDB 타일이 키 요구 안내 이미지를 200으로 반환하던 문제(OSM 우선 + 타일 캐시 분리), 실행 중 좌표 없을 때 위치 재등록 누락 |
| v2.12 | 14 | 2026-12-16 | **자동 음성 질문 제거**(안전운전 모드로 조용히 시작, 탭할 때만 음성 검색), Route/Step 수신 시 자동 음성 질문 정리, 폰에서 목적지·경로 선택 시 음성 듣기 즉시 정지, 안경 **요약 HUD 대중교통 총 요금**(`· 1,500원`) + 폰 경로 정보 총 요금 | 안경 시작 직후·경로 설정 후에도 `목적지를 말씀하세요`가 계속 뜨고 폰 음성 재시도가 멈추지 않던 문제 |
| v2.13 | 15 | 2026-12-17 | 화면 단순화: 안경 **상세 차선 막대 제거**(직진·일반 도로는 차선 안내 없음), **주요 교차로에서만 작은 차선 박스** 하나(`1·2차선`, 높이 20·1.5 녹색 테두리), 완만한 꺾임·차선 유지·합류는 제외 | 차선 막대·차선 문구 줄이 지시·랜드마크·알림 영역을 밀어내 화면이 복잡하던 문제 |

### v2.11 — 안경 지도 윤곽선 모드 · 안전운전 모드 (versionCode 13)

**커밋**: `af5a16b`

- **① 윤곽선 전용 지도** (`glasses/src/main/java/com/rokid/hud/glasses/TileManager.kt`)
  - 타일 1장을 받으면 워커 스레드에서 8비트 밝기 → 3×3 Sobel 기울기 → 타일별 자동 임계값(기울기 히스토그램 88백분위, 최소 26) → 그라디언트 방향 억제(NMS)로 **1px 윤곽선**만 남깁니다.
  - 윤곽선이 아닌 모든 픽셀(바탕·물·건물·도로·공원 안쪽)은 **알파 0(완전 투명 = 도파관 OFF)** 으로 지웁니다. 윤곽선 색은 `(0, v, v*0.4)` = `#00FF66` 계열, 밝기 `v` 170~255.
  - 가공 결과 비트맵을 `LruCache` 에 저장하므로 `HudView.drawLiveMap()` 은 매 프레임 비트맵만 그립니다(프레임 지연 0). 디스크 캐시에는 원본 타일을 보관해 다음 실행 때 다시 가공합니다.
  - `HudView`: 초록 휘도 색필터를 제거하고(가공된 타일을 그대로 그림) 지도 바탕을 순수 검정으로 고정.
- **② 안전운전 모드** (`HudView.drawSafeDrivingPanel`)
  - `instruction` 이 비었고 경로(`waypoints`)도 없으면 안전운전 모드 — 윤곽선 지도(실시간 GPS 화살표)는 그대로 두고, 기존 `내비게이션 대기 중...` 자리에 큰 현재 속도(40px)·제한속도·전방 과속카메라(`! 320m 전방 과속카메라 · 제한 50`)·`안전운전 모드`/`탭: 음성 목적지` 를 표시합니다. GPS 가 없으면 `GPS 신호 대기 중`.
  - 우측 모드 표시도 `[ 안전 ]` 으로 바뀌고, 안내가 시작되면(`instruction`/`waypoints` 존재) 자동으로 일반 내비 레이아웃으로 돌아갑니다.
- **③ 도보 지도 확대** (`HudView.drawLiveMap`)
  - 도보(`travelMode=walking`)일 때 zoom **18**(`WALK_MAP_ZOOM`), 차량·대중교통은 16. 타일 요청도 이 zoom 으로 나갑니다(폰 프록시·네이버 `level` 은 최대 20이라 그대로 사용 가능).
  - 지도 중심을 진행 방향으로 화면 높이의 18%(`WALK_AHEAD_FRACTION`)만큼 밀어 걸어갈 보도·골목이 위쪽에 오게 하고, 내 위치 화살표는 그만큼 아래에 그립니다(방위 기준 heading-up 유지).
- **④ 폰 진단** (`HudStreamingService`)
  - `connectedClientCount`(안경 SPP 클라이언트 수), `lastStateBroadcastMs`(State 메시지가 실제 1대 이상에 전달된 시각) 추가. 폰 위치 상태줄이 `위치 수신 중 (정확도 12m) · 안경전송 1대` 처럼 표시되어 좌표가 안경까지 닿는지 바로 보입니다.
  - `onStartCommand()` 에서 이미 실행 중이어도 좌표가 한 번도 없으면(`lastLat==0 && lastLng==0`) 기존 위치 콜백·LocationManager 리스너를 해지한 뒤 위치 수신을 재등록합니다(권한을 나중에 허용한 경우 대비, 중복 수신 방지).
- **⑤ 타일 소스 정리**
  - 2026-12-16 확인: `basemaps.cartocdn.com/dark_all/...` 는 키 없이 요청하면 **HTTP 200 + "API KEY REQUIRED" 안내 이미지**를 돌려줍니다(서브도메인 a~d 동일). 윤곽선 모드에서는 대비가 큰 밝은 타일이 유리하므로 **OSM 타일을 1순위**로 올리고 CartoDB 를 뒤로 내렸습니다.
  - 타일 디스크 캐시 폴더를 `map_tiles_outline` 으로 분리해, 예전에 받아 둔 안내 이미지 캐시를 재사용하지 않습니다.
- **검증**: `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL · aapt2 badging 폰·안경 모두 `versionCode='13' versionName='2.11'` · dex 문자열(`안전운전 모드`, `탭: 음성 목적지`, `map_tiles_outline`, `안경전송`) 확인 · 윤곽선 알고리즘을 실제 OSM 타일 5장에 동일 구현(파이썬)으로 적용해 **안쪽 채움 픽셀 0개**(전부 알파 0) 확인 · sha256 phone `bf5bd51ac612316588bfe4ac58d03a23588e8362de1c206413128de25b6e25f8` / glasses `80339c40893f1fc0ab51c4aeeebdd77a49fc796d418ca4dea90824bdc4a06f3e`

### v2.13 — 교차로에서만 작은 차선 박스 (versionCode 15, 최신)

**커밋**: `5670a69`

- **① 상세 차선 막대 제거** (`glasses/.../HudView.kt`)
  - 차선을 1칸씩 나열해 차선별 화살표를 그리던 `drawLaneBar()`·`laneText()`(문구 `1·2차로 좌회전 가능`)와 그 호출을 삭제했습니다. 직진·일반 도로에서는 차선 안내가 나오지 않습니다.
- **② 주요 교차로 판단** `isIntersectionTurn(maneuver)`
  - 좌/우회전, 급회전(`sharp`), 유턴, 분기점(`fork`), 램프(`ramp`), 회전교차로(`roundabout`/`rotary`)만 `true`.
  - `slight`(완만한 꺾임), `keep`(차선 유지), `merge`(합류), `continue`, `straight`, `depart`, `arrive`, 빈 값은 `false` — 화면을 단순하게 두려고 자잘한 안내에는 박스를 띄우지 않습니다.
  - `turn-left`·`turn-slight-right`·`roundabout-left-2` 같은 OSRM/구글식 표기와 폰 앱의 `left`·`slight_left`·`uturn` 표기를 모두 같은 규칙으로 읽습니다.
- **③ 작은 차선 박스**
  - 조건: 주요 교차로이고 회전 지점이 **300m 안**(가리 미확정 포함)일 때만.
  - 문구: 진입 가능한 차선 번호만 `1차선`·`1·2차선`·`3·4차선`처럼 짧게. 모두 진입 가능이면 좌회전·유턴·회전교차로 `1차선`, 우회전 `N차선`, 유효 차선 0건이면 미표시.
  - 디자인: 높이 20·테두리 1.5 둥근 사각형 하나에 12px 글자만. 전체화면은 랜드마크 아래 한 줄, 미니 하단은 둘째 줄 왼쪽(상태 글자는 그 오른쪽), 미니 분할은 거리 줄 오른쪽 끝 — 다른 텍스트와 겹치지 않게 좌표를 계산했습니다.
- **④ 폰 쪽**: `HudStreamingService`·`NavigationManager`가 교차로 스텝의 `lanes`를 그대로 전달하는 것을 확인만 했고 폰 코드는 바꾸지 않았습니다.
- **검증**: `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL · aapt2 badging 폰·안경 모두 `versionCode='15' versionName='2.13'` · `javap`로 `HudView.class`에 `isIntersectionTurn`·`drawLaneBox` 있고 `drawLaneBar`·`laneText` 없음 확인, 안경 dex `차로`·`진행 가능` 0건 · 로직 재현 스크립트로 방향 키 33건·차선 문구 8건 기대값 일치, 480×640 좌표(전체화면 564.8~584.8 / 미니 하단 614~634 / 미니 분할 540~560) 겹침 없음 · sha256 phone `4677b65780c1847e0971c538eca410aaab64fcae25b26543fd6596d5857d5916` / glasses `0fd4b80d9f751dc80522eb6b015310ef20943101a4e2850570d035aaf0b171dc`

### v2.12 — 자동 음성 질문 제거 · 안경 요약 총요금 (versionCode 14)

**커밋**: `1522e61`

- **① 자동 음성 질문 제거** (`glasses/.../HudActivity.kt`)
  - `onStateUpdate`에서 `maybeRequestVoice(newState)` 호출을 삭제하고(함수·`voiceAutoRequested`·1.5초 지연 상수도 제거), 앱을 켜면 **안전운전 모드**로 조용히 시작합니다. `목적지를 말씀하세요` 오버레이가 저절로 뜨지 않습니다.
  - 음성 검색은 **안경을 한 번 탭했을 때만**(`handleSingleTap()` → `btClient.sendVoiceStart()`).
- **② Route/Step 수신 시 자동 음성 질문 정리** (`glasses/.../BluetoothClient.kt`)
  - `ParsedMessage.Route` 또는 비어 있지 않은 `ParsedMessage.Step`이 오면 `voiceState`가 `listening`/`error`이면 `idle`·빈 메시지로 지웁니다.
  - 단, 사용자가 최근 90초 안에 안경을 탭해 연 음성 세션(`userVoiceAtMs`, `sendVoiceStart`/`sendVoiceAction`에서 기록)은 Route/Step이 덮어 지우지 않습니다. 폰에서 `VoicePrompt(idle)`이 오면 보호 해제.
- **③ 폰에서 목적지·경로를 고르면 음성 듣기 정지** (`phone/.../HudStreamingService.kt`, `MainActivity.kt`)
  - `HudStreamingService.cancelVoicePrompt()` → `voiceNavigator?.cancelSilent()`. 목적지 선택(`onItemSelected`), 대중교통 후보 선택(`applySelectedTransitOption`), `내비 시작`(`startNavigation`)에서 호출해 듣기·재시도 루프를 즉시 멈춥니다.
- **④ 안경 요약 HUD 대중교통 총 요금** (`shared/.../Messages.kt`, `ProtocolCodec.kt`, `ProtocolConstants.kt`, `glasses/.../HudState.kt`, `BluetoothClient.kt`, `HudView.kt`, `phone/.../HudStreamingService.kt`)
  - `SummaryMessage.fareWon`(코덱 필드 `sFare`), `HudState.summaryFareWon` 추가. `HudStreamingService.sendSummary`가 대중교통이면 `RouteResult.fareWon`을 실어 보냅니다.
  - `HudView.drawSummaryLayout()` 헤더: `대중교통 · 3.4 km · 약 28분 · 1,500원`처럼 `summaryFareWon > 0`일 때 총 요금을 덧붙입니다(`formatWon`).
  - 폰 `routeInfoText`: 대중교통 후보 제목 줄이 `· 총 요금 1,500원`을 표시하고(`TransitRouteOption.titleLine`), 경로 계산 후(`onRouteCalculated`)·요약 첫 줄(`updateSummaryUi`)에도 총 요금을 표시합니다.
- **검증**: `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL · aapt2 badging 폰·안경 모두 `versionCode='14' versionName='2.12'` · dex 문자열(폰 `총 요금`, `cancelVoicePrompt`, `sFare` / 안경 `sFare`, `summaryFareWon`, `userVoiceAtMs`, `formatWon`) 확인, `maybeRequestVoice`·자동 요청 문자열 제거 확인 · sha256 phone `a126c9fa81578cc34dad6c1c68e691c6cd0a978de14c04007f84686f7da1d7b7` / glasses `af0bb9273a1f479eb3b58f72e862f396e3cb14498d08352f8bc7e23c407e35fe`

### v2.0 — 한국어 개조판 시작 (versionCode 2)

- 출처: [chartmann1590/Rokid-Maps](https://github.com/chartmann1590/Rokid-Maps)를 포크·개조.
- 한국어 UI, **차량 · 도보 · 대중교통** 3가지 이동 수단, 과속 경고(HUD 깜빡임 배지 + TTS 12초 간격), **주요 지점 요약 HUD**(전체 → 코너 → 요약), 한국어 TTS.
- **알려진 제한**: OSM/Nominatim만 사용 — 한국 POI 상호 검색과 대중교통 실시간 정보 API 미지원.
- 참고: GitHub App 권한상 `.github/workflows/`에 빌드 워크플로를 직접 둘 수 없어 `docs/github-workflow-build.yml`에 원문만 보관했습니다.

### v2.1 — 네이버 지도 + 공공데이터 실시간 (versionCode 3)

- **NAVER Cloud Platform Maps** 연동(공식 REST API `maps.apigw.ntruss.com`만 사용):
  - Static Map 타일 프록시(`z/x/y` → `center`+`level`+`scale=2` PNG), 실패 시 CartoDB Dark Matter로 대체.
  - Geocoding 주소 검색(결과 없으면 Nominatim 대체).
  - Directions 5 차량 경로를 turn-by-turn 안내로 변환.
  - 폰 `경로 API 설정`에 Client ID / Client Secret 입력.
- **대중교통 실시간 도착**: 버스 TAGO(data.go.kr), 지하철 서울 열린데이터광장 — 구간별 출발·도착 시각과 실시간 도착 표시, `realtime` 프로토콜 필드, 안경 HUD 상태줄. 키가 없거나 실패하면 예정 시각만 표시.
- 저작권·데이터 출처 표기 섹션 추가, 어떤 API 키도 하드코딩하지 않음.
- **오류 발견·수정**
  - 네이버 Static Map 이미지를 텍스트로 읽어 PNG가 깨지던 문제 → 바이너리 안전 원시 바이트 다운로드 + API 오류 메시지 정리 (`a3676e9`).
  - `realtime` 필드가 안경의 step/steps_list 메시지로 전달되지 않던 문제 → 전달하도록 수정 (`a3676e9`).
  - 버스 노선번호 부분 일치로 다른 노선이 잡히고(예: `2`가 `402`에 매칭) 서울 지하철 호선 코드(1001~1009) 매핑이 틀리던 문제 → 노선번호 정확 일치(앞자리 0 제거, 3자리 이상만 부분 일치 허용)와 호선 코드 매핑 수정 (`9ec0f2a`).
  - README가 실행되지 않는 Actions 안내를 가리키던 문제 → v2.1 릴리스 자산 링크로 수정 (`bfcfc00`).

### v2.2 — 안경에서 음성으로 목적지 말하기 (versionCode 4)

- 안경 앱을 켜고 폰과 연결되면 경로가 없을 때 **"목적지를 말씀하세요"** 라고 묻고 바로 안내 시작.
- 폰이 블루투스 SCO 마이크(안경 마이크, 실패 시 폰 마이크)로 목적지를 듣고 네이버 Geocoding → Nominatim으로 검색.
- TTS: `"○○○ 찾았습니다. 안내를 시작할까요? 차량, 대중교통, 도보 중 말씀해 주세요."` — `차량/대중교통/도보/시작/네/취소` 음성 명령 처리.
- 안경 HUD 음성 패널(`듣는 중` → `찾는 중` → `확인`+수단 표시), 한 번 탭=수단 변경/다시 듣기, 길게 누르기=출발, 두 번 탭=앱 종료.
- Android 14+ 포그라운드 서비스 `microphone` 타입 + `RECORD_AUDIO` 권한.
- 문서: 샘플 키 안내 제거 — 사용자가 직접 발급한 키만 사용 (`f08ac58`).

### v2.3 — 대중교통 정거장·도보 정밀·랜드마크·차선 (versionCode 5)

- **① 대중교통 현재 정거장/역 안내**: TMAP(`passStopList.stationList`)·ODsay(`passStopList.stations`)·Google(`transit_details`)의 경유 정류장 목록을 읽어 GPS 150m 진입(뒤로 돌아가지 않는 커서)으로 현재 정류장 판정. 폰 초록 배너 + 안경 HUD 한 줄, 정류장마다 TTS 1회.
- **② 도보 정밀 안내**: 다음 지점까지 1m 단위 1초 갱신, 도보 스텝 전환 반경 15m, 방향 화살표를 Canvas 벡터 도형(8방향 + 회전교차로)으로 그려 유니코드 글리프 깨짐 제거. OSRM·TMAP 보행자·Google maneuver를 8방향 키로 정규화.
- **③ 회전 지점 대표 상점/건물**: 회전 지점 50m 내 대표 상점·건물을 NCP Reverse Geocoding + OSM Overpass(`shop/amenity/office/building`)로 백그라운드 조회. 없거나 실패하면 표시하지 않음.
- **④ 차선 안내**: OSRM `intersections[].lanes`, 없으면 회전 지점 30m 안 도로의 OSM `turn:lanes`로 보강, 둘 다 없으면 차선 표시 숨김(지어내지 않음). 안경 HUD 차선 칸과 `1·2차로 좌회전 가능` 문구.
- **오류 발견·수정**
  - 대중교통 안내 TTS의 한국어 문자열 템플릿 바인딩 오류(`$name에서`가 잘못 해석됨) → `${name}에서`로 수정 (`3795139`).
  - 차선 방향 정규화가 `_` 토큰을 처리하지 못하고 회전별 `turn:lanes` 유효성 처리가 부족하던 문제 → 보강 + Overpass 대체·백오프 추가 (`8fbaa0e`).
  - 차량 거리 20m 미만이 10m 단위로 반올림되던 문제 → 20m 미만은 정확히 표시, Overpass 쿼리 정리 (`c011e82`).

### v2.4 — 실기기 테스트 오류 4건 수정 (versionCode 6)

실기기 테스트에서 보고된 문제를 수정했습니다.

1. **한국 식당 검색이 0건이고 멈춘 것처럼 보임** (예: `도화갈비`) — `MainActivity.performSearch`가 네이버 Geocoding/Nominatim만 호출하던 것이 원인 → `TmapClient.searchPoi`(TMAP POI 통합검색) 추가, 네이버 주소 검색 보강(30m 내 중복 제거), 없으면 Nominatim 대체. 검색창 바로 아래 `searchStatusText`로 `검색 중...` / `검색 결과 N개 · TMAP` / `검색 결과가 없습니다` 즉시 표시.
2. **실내에서 안경이 `GPS 대기 중...`에 멈춤** — `HudStreamingService`가 `PRIORITY_HIGH_ACCURACY`만 요청하고 `lastLocation`을 쓰지 않던 것이 원인 → 시작 시 `lastLocation` 즉시 반영, `PRIORITY_BALANCED_POWER_ACCURACY`(Wi-Fi·기지국) 함께 요청, 안경이 새로 연결되면 최신 상태를 즉시 재전송.
3. **기본 경로 엔진이 Google Directions에 고정** — Google 키 없이 Google 엔진이 실패하던 문제 → TMAP 키가 저장돼 있으면 TMAP을 자동으로 기본 선택(`effectiveProvider`).
4. **원작자 후원 링크(`buymeacoffee.com/charleshartmann`) 제거** — 코드·README·FUNDING.yml에서 삭제하고, `경로 API 설정`에서 바꿀 수 있는 후원 링크(기본값: 카카오페이 송금 링크)로 교체.

### v2.5 — 안경 음성 검색에 TMAP POI 연결 (versionCode 7)

- **오류 수정**: 안경 음성 목적지 검색(`VoiceNavigator.searchDestination`)이 여전히 `Nominatim`만 사용해, 폰 검색에서는 되던 장소가 음성 검색에서는 실패하던 문제 → `TmapClient.searchPoi`(최대 5건)를 먼저 호출하고 현재 위치(`lastLat`/`lastLng`)를 `centerLat`/`centerLon`으로 넘겨 가까운 장소가 먼저 나오게 수정. TMAP 결과가 없거나 키가 없으면 네이버 주소 검색 → Nominatim 순으로 대체.
- `lastLat`/`lastLng`를 `@Volatile`로 만들고 `locationProvider`로 `VoiceNavigator`에 전달.

### v2.6 — 하차·환승 도보 안내 · 자동 도보 내비 · 음성 명령 (versionCode 8)

- **① 하차·환승 도보 안내 (TTS + HUD)**: 승차 구간마다 하차 정류장/역과 다음 수단(환승 승차 또는 도보 후 목적지)을 추적. ODsay·TMAP·Google 응답의 도보 스텝에 도착 좌표를 채움. 하차 1정거장 전 또는 하차역 150m 안에서 TTS, 하차역 도착 시 TTS. HUD `transitStopInfo`에 `하차 후 환승 · 도보 240m → 72번 버스` / `하차 후 도보 320m → 목적지` 표시. 정류장 목록이 없는 승차 구간도 다음 스텝 좌표로 안내.
- **② 지상 도보 구간 자동 도보 내비 전환**: 대중교통 경로의 도보 구간(최초 도보·환승 도보·마지막 도보)에서 지상(GPS 정확도 60m 이하)·도보 이동(속도 3m/s 이하)·남은 거리 30m 이상이면 자동으로 보행자 경로를 받아 턴바이턴 도보 스텝으로 펼침(TMAP 보행자 → Google → 무료 OSRM foot; 실패 시 폴리라인을 방향 변화 25° 이상 기준으로 분할). 도보 내비 스타일(1m 거리·8방향 화살표·회전 지점 랜드마크·도보 TTS·지도 경로선 치환)로 안내하고, 다음 승차 정류장/역 35m 안에 도착하면 자동으로 다음 대중교통 승차 구간으로 복귀. 안경 HUD는 `travelMode`로 도보 모드 전환.
- **③ 음성 명령 "경로 취소" · "재검색"**: 내비 중 안경을 **한 번 탭**하면 음성 명령을 듣고 `경로 취소`는 안내를 즉시 중단, `재검색`은 새 목적지를 묻는 단계로 복귀. 레이아웃 전환(전체 → 코너 → 요약)은 **길게 누르기**로 이동, 두 번 탭 앱 종료는 그대로.
- **④ 폰에서 내비 시작 시 안경 음성 질문 제거**: 폰에서 `내비 시작`을 누르면 진행 중이던 음성 대화를 조용히 정리(`cancelSilent`)하고 안경 HUD에 `idle`을 보내 `"목적지를 말씀하세요"` 오버레이를 바로 지움. 안경은 앱 실행 직후 한 번만 자동으로 묻습니다.
- **오류 발견·수정**
  - 폰에서 내비를 시작해도 안경에 음성 질문 오버레이(`목적지를 말씀하세요`)가 다시 뜨던 문제 → 폰 시작 시 음성 대화 정리 + `idle` 전송으로 수정.
  - 한 번 탭이 레이아웃 전환과 음성 명령에 겹치던 문제 → 레이아웃 전환을 길게 누르기로 이동.

### v2.7 — 출발 도보 내비 · 여정 요약 · 경로 취소 · GPS 보강 (versionCode 9)

- **① 출발 도보 내비 즉시 시작**: 대중교통 경로가 도보로 시작하면 경로 계산 직후 바로 도보 안내 모드로 전환하고 `RoutingEngine(WALKING)`(TMAP 보행자 → Google → OSRM foot)으로 보행자 경로를 받아 첫 도보 구간을 턴바이턴으로 펼침(30초 쿨다운 대기 없음). 최초 도보 구간이 없는 응답이어도 첫 승차 정류장/역이 30m 넘게 떨어져 있으면 `현재 위치 → 첫 승차 정류장` 도보 스텝을 만들어 삽입. 첫 승차 정류장 35m 안에서 승차 구간으로 자동 전환.
- **② 대중교통 여정 한 줄 요약**: `도보 240m → 72번 버스(5정거장) → 도보 120m → 15번 버스(3정거장) → 도보 180m` 형식으로 폰 목적지 카드·내비 안내 카드 상단과 안경 요약 HUD 상단에 표시. 시작 TTS도 이 순서를 먼저 읽음.
- **③ `경로 취소` 버튼 상단 고정**: 실시간 안내 카드 맨 위로 옮겨 스크롤 없이 바로 누를 수 있음(기존 문구 `내비 종료`).
- **④ 실내 위치 수신 보강 + GPS 수신불량 표시**: `LocationManager`(GPS/NETWORK/PASSIVE) 마지막 위치·위치 업데이트를 Fused와 함께 사용. 폰 상단에 `📍 GPS 수신불량 (실내/신호 약함, 정확도 ○○m)` / `위치 수신 중 (정확도 ○○m)`, 안경 상태줄에 `GPS:수신불량` / `GPS:양호`(정확도 80m 초과·15초 이상 fix 없음·좌표 없음) 표시. 좌표가 남아 있으면 지도는 마지막/네트워크 위치를 유지.

### v2.8 — 지하철 시간추정 안내 · GPS 기준 완화 · 과속카메라 · 맵데이터 현행화 (versionCode 10)

- **① 지하철 등 GPS 음영 시간기반 안내**: 승차 구간 진입 시각 + `step.duration` + 경유 정류장(`transitStops`)으로 경과시간 비율만큼 진행을 추정. HUD `시간추정 · 현재역 → 다음역 · 하차까지 N정거장(약 M분)` / `시간추정 · 하차역 하차 임박 · 하차 후 환승 · 도보 …`; GPS 없이도 하차 1정거장 전·하차역 도착 TTS/HUD 알림. GPS 회복 시 커서·안내 이력 유지한 채 GPS 정류장 매칭으로 전환.
- **② GPS 수신불량 기준 완화**: 정확도 200m·60초 stale 기준(Fused·LocationManager 공통), 안경 폴백도 200m.
- **③ 안경 상태줄 y 32 · 내용 +18px**: 과속 배지·과속카메라 줄까지 겹침 없이 배치.
- **④ 과속카메라 + 띠링띠링**: OSM `highway=speed_camera`(30분 TTL 격자 캐시), 전방 500m ±60°, HUD `! 320m 전방 과속카메라 · 제한 50km/h`, TTS 1회, 과속 시 2초 간격 ToneGenerator 두 고음.
- **⑤ 제한속도 TMAP 우선**: TMAP Road API `nearToRoad`(`resultData.header.speed`) 우선, 없으면 OSM Overpass. 단속카메라는 TMAP Open API에 데이터가 없어 OSM만 사용.
- **⑥ 주기적 맵데이터 현행화**: `DiskTileCache` 7일 TTL, `OverpassSpeedLimitClient` 격자 캐시 30분 TTL.

### v2.9 — 대중교통 다중 경로 선택 · 첫 승차 정류장 실시간 도착 (versionCode 11)

- **① 대중교통 다중 경로 API**: `TmapClient.getTransitRoutes`(itineraries count 10, `fare.regular.totalFare`), `OdsayTransitClient.getTransitRoutes`(path[] pathType 1·2·3, `info.payment`), `GoogleDirectionsClient.getTransitRoutes`(alternatives=true, `fare.value`). 기존 `getRoute()`는 가장 빠른 첫 경로로 위임.
- **② 후보 정리**: `TransitRouteOptionBuilder` — 여정 사슬+소요시간(분) 중복 제거, 소요시간 순 최대 5개, `🚌 버스`/`🚇 지하철`/`🚌🚇 버스+지하철`, `⚡ 최단시간`·`🔄 최소환승` 뱃지, 요금·환승 횟수·여정 사슬.
- **③ 폰 경로 선택 UI**: `routeCard` 안 `대중교통 경로 선택` 목록, `⚡ 최단시간` 기본 선택, 탭 시 선택/미리보기 전환, `내비 시작`은 선택 경로로 즉시 안내(`NavigationManager.startNavigationWithResult`), 로딩 전·음성 시작은 최단 경로.
- **④ 첫 승차 정류장/역 실시간 도착**: 후보별 비동기 조회(`PublicTransitArrivalClient`), `🟢 72번 버스 · 3분 후 도착 (2정거장 전)` / `🚇 2호선 · 4분 후 도착 · 성수행`, 실패/키 없음 시 `도착정보 없음 · 예정 HH:mm`.

### v2.10 — 안경 상단 여백 확대 (versionCode 12)

- **① 상태줄 위치**: `glasses/.../HudView.kt` — `STATUS_BAR_Y` 32 → **60**, `STATUS_BAR_SHIFT = STATUS_BAR_Y - 14`(→46), `CONTENT_TOP = STATUS_BAR_Y + 6`(→66), `OVERSPEED_BADGE_TOP` 46 → **74**(배지 아래 끝 104).
- **② 레이아웃별 확인**: 전체 화면 지도 상단 66·나침반 중심 102 / 코너 지시 66(과속 시 106) / 요약 제목 86(과속 시 126) / 스트립·스플릿은 하단 25%만 사용 — 상태줄(글자 51~63)과 겹치는 곳 없음.
- **③ 회전 알림 오버레이**: `max(화면높이×0.15, CONTENT_TOP+6)`에서 시작하도록 바꿔 화면이 낮은 기기에서도 상태줄을 가리지 않습니다.

## ⚠️ 알려진 제한·주의사항 (Known Limitations & Unverified Items)

- **실사용 검증 미완**: v2.4~v2.13 변경은 빌드·패키징·문자열 포함 여부까지만 확인됐고, 실제 폰·안경에서의 주행·대중교통·도보·음성 인식·TTS·하차 알림·자동 도보 전환·출발 도보 내비·시간추정 안내·과속카메라 알림음·대중교통 다중 경로 선택·후보별 실시간 도착 표시·v2.10 상단 여백(상태줄 y=60)·v2.12 자동 음성 질문 제거·요약 총요금 표시·v2.13 교차로 차선 박스 동작은 실기기 테스트가 진행 중입니다. 모든 기기·환경에서 검증되지 않았습니다.
- **대중교통 후보·실시간 도착 출처**: 후보 목록은 첫 성공 엔진(TMAP·ODsay·Google 중 우선순위)의 응답만 사용하며, 첫 승차 정류장 실시간 도착은 버스 TAGO(data.go.kr)·지하철 서울 열린데이터광장 키가 있을 때만 표시됩니다(없으면 `도착정보 없음 · 예정 HH:mm`). 지하철 실시간은 서울 열린데이터광장이 제공하는 역만 조회됩니다.
- **API 키는 사용자가 직접 발급**: 어떤 키도 앱·저장소에 포함되지 않으며 폰에만 저장됩니다. 네이버 지도(Client ID/Secret), TMAP appKey, 공공데이터포털(TAGO), 서울 열린데이터광장, Google Directions 키가 없으면 무료 경로(OSRM·Nominatim·Overpass)로 대체되거나, 대중교통은 TMAP·ODsay·Google 키 중 하나가 없으면 안내 문구만 표시됩니다.
- **무료 경로의 한계**: OSM/Nominatim/OSRM/Overpass 기반은 한국 주소·상호·실시간 대중교통 정확도가 제한됩니다.
- **과속카메라·제한속도 출처**: 과속 단속 카메라는 TMAP Open API에 조회 API/응답 필드가 없어 OSM `highway=speed_camera`만 사용합니다(누락·위치 오차 가능). 제한속도는 TMAP appKey가 있으면 TMAP Road API `nearToRoad`의 `resultData.header.speed`를 우선하고(30분 메모리 캐시), 값이 없거나 실패하면 OSM `maxspeed`를 씁니다. TMAP 경로안내 응답의 `traffic`은 통행 속도(혼잡도)이지 제한속도가 아닙니다.
- **시간 기반 대중교통 추정**: 지하철·버스 지연/조기 도착은 반영되지 않는 예정 시간 기반 추정이며, GPS가 회복되면 GPS 정류장 매칭이 우선합니다.
- **지도 타일 TTL**: 내려받은 지도 타일은 7일 뒤 만료되어 다시 받습니다. 오프라인 상태에서는 만료된 타일을 표시할 수 없습니다.
- **외부 API 한도·약관**: 네이버 지도 호출 한도·요금은 NCP 정책을 따르고, 공공데이터 API의 가용성·한도는 제공 기관 정책에 따라 달라질 수 있습니다. 비공식 엔드포인트 크롤링은 사용하지 않습니다.
- **일부 정보는 없으면 표시하지 않음**: 회전 지점 랜드마크(조회 실패·50m 내 없음), 차선 안내(OSRM lanes·OSM turn:lanes 둘 다 없음)는 표시되지 않습니다. v2.13부터 차선 안내는 **주요 교차로 300m 안에서만 작은 박스 한 줄**로 나오고 직진·완만한 꺾임·합류 구간에는 나오지 않습니다.
- **음성 인식·TTS 의존성**: 음성 인식은 폰의 OS 음성 인식 서비스(예: Google 앱)의 한국어 지원이 필요하며 `RECORD_AUDIO` 권한이 필요합니다. TTS는 시스템 TTS를 사용합니다.
- **자동 빌드 미설치**: GitHub Actions 워크플로는 저장소 권한상 설치하지 못했고 원문만 `docs/github-workflow-build.yml`에 있습니다. APK는 수동 빌드해 `apk-latest` 릴리스에 올립니다.
- **디버그 빌드**: 배포용 릴리스 서명이 아닌 debug APK이며, 작성자 본인의 테스트 기기 전용입니다. **일반 사용자는 다운로드·설치하지 마세요.**

---

# Rokid HUD Maps

**[🌐 Live Demo & Landing Page](https://chartmann1590.github.io/Rokid-Maps/)**

Turn-by-turn navigation on your Rokid AR glasses, powered by your phone.

Your phone handles all the heavy lifting — GPS, route calculations, address search — and streams everything to your glasses over Bluetooth. You get a live map with your route drawn on it, step-by-step directions, and even your phone notifications, all floating in your field of view. No cloud services, no API keys, no subscriptions. It's all free and open-source under the hood.

## How It Works

There are two apps: one runs on your Android phone, the other on your Rokid glasses. They talk to each other over Bluetooth SPP (Serial Port Profile), sending JSON messages back and forth — one per line, nice and simple.

The phone is the brain. It grabs your GPS location once per second, calculates routes using [OSRM](http://project-osrm.org/) (a free routing engine), and searches for addresses with [Nominatim](https://nominatim.openstreetmap.org/) (OpenStreetMap's geocoder). When you start streaming, the phone opens a Bluetooth server and waits for your glasses to connect. Once they do, everything flows automatically.

The glasses are the display. They render a dark-themed map (CartoDB Dark Matter tiles with a green tint — looks great on AR glass), show your current navigation step, draw your route, and rotate the map to match the direction you're facing. If the glasses don't have Wi-Fi for downloading map tiles, the phone acts as a proxy — the glasses request tiles over Bluetooth, the phone fetches them from the internet, and sends them back.

```
┌──────────────────────────┐    Bluetooth SPP     ┌──────────────────────────┐
│       Phone App          │ ◄──────────────────►  │      Glasses App         │
│                          │   JSON messages       │                          │
│  GPS tracking @ 1Hz      │   + tile proxy        │  Live rotating map       │
│  OSRM routing            │   + APK updates       │  Turn-by-turn HUD        │
│  Nominatim search        │   + settings sync     │  Route line overlay      │
│  Overpass speed limits   │   + tile caching      │  Phone notifications     │
│  BT server + A2DP audio  │                       │  Speed + speed limit     │
│  TTS voice directions    │                       │  3 layout modes          │
└──────────────────────────┘                       └──────────────────────────┘
```

## What You Can Do

### On the Phone

- **Search for places** — Type an address or place name and pick from the results. Uses OpenStreetMap data, no API key needed.
- **Get turn-by-turn directions** — Routes are calculated with OSRM. If you go off-route, it automatically recalculates. When you arrive, it tells you.
- **See a map while navigating** — The phone shows a map and live directions while you're navigating (hides when you're not, keeps the UI clean).
- **Save places** — Found a spot you like? Save it. Long-press to delete. Simple.
- **Voice directions** — TTS reads out your turns and routes audio to your glasses via Bluetooth A2DP. Toggle it in settings.
- **Forward notifications** — Your texts, emails, whatever — they show up on your glasses. Requires notification access permission.
- **Push app updates to glasses** — Pick an APK file on your phone and send it to the glasses over Bluetooth. No need to plug in a cable or use ADB (though you still can if you want).
- **Share internet with glasses** — Send your phone's hotspot credentials to the glasses so they can download map tiles directly instead of going through the Bluetooth proxy.
- **Imperial or metric** — Your choice.
- **Mini map mode** — Toggle from the phone to switch the glasses to a compact layout: small map at the bottom, just the direction and distance, no notifications.
- **Show speed on glasses** — Toggle to display your current speed in the glasses status bar. Respects your imperial/metric setting.
- **Show speed limit on glasses** — Toggle to display the road's speed limit next to your speed. When you exceed the limit, a warning indicator appears.
- **Turn alert on glasses** — Toggle to show a large turn overlay on the glasses when approaching a turn (within 200m). Auto-dismisses after the turn.
- **Map tile cache** — Configurable disk cache (50/100/200/500 MB) for map tiles on both phone and glasses. Tiles load from cache on subsequent visits. Clear cache button with real-time usage display.
- **Keeps running in the background** — Uses a WakeLock so your GPS and Bluetooth keep working when the phone screen turns off. It'll ask about battery optimization so Android doesn't kill it.

### On the Glasses

- **Live map** — Rotates with your heading, renders dark-themed tiles with a green HUD overlay. If there's no Wi-Fi, tiles come through the phone via Bluetooth.
- **Navigation display** — Shows the current instruction, maneuver arrow, and distance to the next turn. Shows a checkmark and "You have arrived!" when you get there.
- **Route line** — Your full route drawn on the map with a glowing green line.
- **Compass** — Shows which way is north and your current bearing in degrees.
- **Three layouts** — Tap the screen to cycle between Full and Corner. Mini mode is toggled from the phone with two styles (strip or split):
  - **Full** — Map takes up ~72% of the screen, directions and notifications below
  - **Corner** — Small map in the bottom-right corner, text on the left
  - **Mini** — Compact strip at the bottom (toggled from phone settings, choose between strip or split style)
- **Phone notifications** — Scrolling list below the directions, shows title and preview text.
- **Speed display** — Current speed shown in the status bar (mph or km/h depending on your units setting). Toggleable from the phone. If a speed limit is known and you exceed it, a `!` warning prefix appears next to your speed.
- **Speed limits** — Automatically fetched from the [Overpass API](https://overpass-api.de/) (free, no API key). Queried every 15 seconds or 200m, non-blocking. Toggleable from the phone.
- **Monochrome green display** — The entire HUD renders in shades of green only, matching the monochrome display of Rokid AR glasses. Map tiles are converted to green luminance.
- **Turn alert overlay** — When enabled, a large semi-transparent overlay appears in the center of the glasses screen when you're within 200m of a turn, showing the maneuver arrow, distance, and instruction.
- **Live distance countdown** — The distance to the next turn updates in real-time as you move, not just when the step changes.
- **Earlier turn notifications** — Step advances happen at ~150m from the next turn instead of 45m, giving you more time to prepare.
- **Disk tile cache** — Map tiles are cached to disk for faster loading on subsequent visits. Cache size is configurable from the phone.
- **Status indicators** — BT, Wi-Fi, battery, and speed in the top-left corner.
- **Auto-connect Wi-Fi** — When the phone sends hotspot credentials, the glasses automatically enable Wi-Fi and connect.
- **Close the app** — Tap the temple (on many devices a single tap is enough). The app shows **"Rokid Maps is closing"** on screen, then exits and stops running. No background process left behind.

## Screenshots

### Phone app

The phone app handles search, routing, and streaming to the glasses. When navigating, it shows a map and turn-by-turn directions; you can toggle the full list of route steps and control what gets sent to the glasses (mini map, notifications).

![Phone app](screenshots/phone/38db458c-1b39-47ce-bd6a-e9921f8a7267.png)

### Glasses HUD

On the glasses you get a live map, route line, compass, and directions. Tap the screen to cycle layout; tap the temple to close the app (you’ll see "Rokid Maps is closing" first).

| Full-screen map | Corner layout | Mini bottom (phone toggle) |
|-----------------|---------------|----------------------------|
| ![Full-screen](screenshots/glasses/fullscreen_map_3.png) | ![Corner](screenshots/glasses/corner_map_1.png) | ![Mini bottom](screenshots/glasses/mini_bottom_map_2.png) |

More examples: [4](screenshots/glasses/glasses_screenshot_4.png), [5](screenshots/glasses/glasses_screenshot_5.png), [6](screenshots/glasses/glasses_screenshot_6.png).

## Project Structure

```
rokid-maps/
├── shared/    Bluetooth protocol — message types, JSON encoding/decoding, disk tile cache
├── phone/     Phone app — search, routing, streaming service, BT server, speed limit client
└── glasses/   Glasses app — HUD rendering, BT client, tile manager, turn alert overlay
```

## Building

### What You Need

- JDK 17+
- Android SDK (API 34)

### Rokid SDK (Optional)

The app can optionally use the Rokid CXR SDK for device features. If you have Rokid developer credentials, put them in `local.properties`. If you don't, everything still works — Bluetooth pairing uses standard Android APIs.

### Setup

1. Clone the repo
2. Copy `local.properties.template` to `local.properties`
3. Set your Android SDK path. Optionally add your own Rokid credentials:

```properties
sdk.dir=C\:\\Users\\YOU\\AppData\\Local\\Android\\Sdk
rokid.client.id=YOUR_CLIENT_ID
rokid.client.secret=YOUR_CLIENT_SECRET
rokid.access.key=YOUR_ACCESS_KEY
```

**Don't commit `local.properties`** — it's already in `.gitignore`.

### Build

```bash
./gradlew assembleDebug
```

APKs end up in:
- `phone/build/outputs/apk/debug/phone-debug.apk`
- `glasses/build/outputs/apk/debug/glasses-debug.apk`

### Glasses Wi-Fi Permission (Some Devices)

If Wi-Fi toggling doesn't work on your glasses, grant this via ADB:

```bash
adb shell pm grant com.rokid.hud.glasses android.permission.WRITE_SECURE_SETTINGS
```

## Installing

- **Phone** — Install the phone APK like any other Android app.
- **Glasses** — Either use `adb install -r glasses-debug.apk`, or use the phone app's "Update app" button to send it over Bluetooth.

## The Protocol

Everything goes over Bluetooth SPP as one JSON object per line. Here's what gets sent:

| Message | What It Does |
|---------|-------------|
| `state` | GPS position, bearing, speed, accuracy, speed limit, distance to next step — sent once per second |
| `route` | Full list of waypoints, total distance and duration |
| `step` | Current instruction, maneuver type, distance to next turn |
| `settings` | TTS on/off, imperial/metric, mini map toggle, turn alert, show speed, show speed limit, tile cache size |
| `steps_list` | Full list of upcoming navigation steps with current step index |
| `wifi_creds` | Hotspot SSID and password for the glasses to connect |
| `tile_req` / `tile_resp` | Glasses ask for a map tile, phone fetches and returns it |
| `apk_start` / `apk_chunk` / `apk_end` | Glasses app update sent in chunks from the phone |
| `notification` | Forwarded phone notification with title, text, and source app |

## What It Uses

All free, all open-source:

- **[OSRM](http://project-osrm.org/)** — Routing engine (no API key)
- **[Nominatim](https://nominatim.openstreetmap.org/)** — Address search (no API key)
- **[Overpass API](https://overpass-api.de/)** — Speed limit data from OpenStreetMap (no API key)
- **[OpenStreetMap](https://www.openstreetmap.org/)** — Map data (ODbL license)
- **[CartoDB](https://carto.com/basemaps/)** — Dark Matter tiles (CC BY-SA)
- **[osmdroid](https://github.com/osmdroid/osmdroid)** — Android map library

## Support

If you find this project useful, the fork's support link can be changed in the phone app (`경로 API 설정` → `후원 링크`).

## License

Use it, modify it, build on it. Map data from OpenStreetMap (ODbL). Tiles from CartoDB (CC BY-SA).

(The original project's notice above is kept unchanged. The upstream repository `chartmann1590/Rokid-Maps` publishes no separate LICENSE file; this fork keeps that notice and adds the attributions below.)

## 저작권 및 데이터 출처 (Credits & Attributions)

이 개조판(v2.1)은 아래 저작물과 서비스 위에 만들어졌습니다. 각 저작권은 원저작자에게 있으며, 표기를 임의로 제거하지 않습니다.

- **원본 프로젝트**: [chartmann1590/Rokid-Maps](https://github.com/chartmann1590/Rokid-Maps) — 원본 README의 라이선스 문구("Use it, modify it, build on it.")를 그대로 유지합니다. 개조판 소스: [ssil247-boop/rokid-maps-kr](https://github.com/ssil247-boop/rokid-maps-kr)
- **지도 데이터**: © [OpenStreetMap](https://www.openstreetmap.org/) contributors — Open Database License (ODbL). 지도 데이터를 가공·표시할 때 OSM 저작자 표기를 유지합니다.
- **지도 타일(무료 경로)**: [CARTO](https://carto.com/basemaps/) Dark Matter — CC BY-SA. © OpenStreetMap contributors.
- **지도·주소·차량 경로(선택)**: **NAVER Maps API** (NAVER Cloud Platform). 지도 이미지에 포함된 네이버 지도 로고·출처 표시를 자르거나 변형하지 않고 그대로 표시합니다. 이용 조건은 [NAVER Cloud Platform Maps 이용약관](https://www.ncloud.com/policy/terms) 및 API 문서를 따릅니다.
- **경로 안내(선택)**: TMAP(SK open API), ODsay, Google Directions API — 각 서비스 약관을 따르며 사용자가 직접 발급한 키만 사용합니다.
- **제한속도**: [Overpass API](https://overpass-api.de/) — © OpenStreetMap contributors (ODbL).
- **회전 지점 상점/건물·차선**: [Overpass API](https://overpass-api.de/) (`shop`/`amenity`/`office`/`building`, `turn:lanes`) 와 **NAVER Reverse Geocoding**(건물명, 선택) — © OpenStreetMap contributors (ODbL) / NAVER Cloud Platform Maps 이용약관.
- **차선 정보(OSRM)**: OSRM `step.intersections[].lanes` (OSM 데이터 기반, ODbL).
- **버스 실시간 도착(선택)**: 공공데이터포털 · 국토교통부 **TAGO** 오픈API (공공데이터 이용약관, 출처 표시).
- **지하철 실시간 도착(선택)**: **서울 열린데이터광장** 서울교통공사 실시간 도착정보 (공공데이터 이용약관, 출처 표시).
- **지도 라이브러리(폰)**: [osmdroid](https://github.com/osmdroid/osmdroid) — Apache License 2.0.

### 사용 원칙
- 비공식·비인가 엔드포인트(예: 지도 웹사이트 내부 API)를 크롤링하거나 우회 호출하지 않습니다. 모든 외부 데이터는 **공식 오픈 API**만 사용합니다.
- 어떤 API 키도 소스·APK·저장소에 포함하지 않으며, 사용자가 폰 앱에서 입력한 키만 이 기기에 저장됩니다.
- 안경 HUD는 하드웨어 특성상 단색(녹색) 디스플레이로 표시되며, 지도 이미지를 자르거나 로고를 지우지 않습니다.
