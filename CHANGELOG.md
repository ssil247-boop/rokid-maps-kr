> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 모든 기기·환경에서 검증되지 않았습니다. 일반 사용자는 다운로드 및 설치하지 마세요.**
>
> **⚠️ DO NOT DOWNLOAD / INSTALL** — This repository and its APK builds are **personal experimental, in-development test builds**, unverified across all devices and environments. **General users should NOT download or install the APKs.** Use at your own risk.

---

# 변경 이력 (CHANGELOG) — Rokid HUD Maps KR

`ssil247-boop/rokid-maps-kr` — [chartmann1590/Rokid-Maps](https://github.com/chartmann1590/Rokid-Maps)(업스트림 v1.0)를 기반으로 개조한 로키드 AI 글래스용 내비게이션 앱의 개발·버전별 이력입니다. 각 버전에서 발견·수정한 오류도 함께 기록합니다.

- 저장소: <https://github.com/ssil247-boop/rokid-maps-kr>
- 최신 테스트 빌드: v0.81 (`versionCode 86`) — 전체 펌업 12건: 미니맵 혼잡선 절단 수정(검정 덮어쓰기 제거→#00FF66 유지+헤일로·점선) · 대중교통 모의주행 8× 배속 · 속도 3구간 지도 자동 확대·축소(×1.22/1/0.86, 히스테리시스 ±5) · 방향 화살표 탄력 거리 3구간 통일(200/500/800m) · 남은 시간·거리 한 줄(`18분 · 3.2km`) · 카메라 통과 즉시 표시·TTS·chime 중단+5분 통과기억 · 방향 화살표 방면 글자 · 음성 카메라 삭제/추가 표현 확장+삭제 대상 선택(안내중·전방 300m) · 음성 제한속도 변경 표현 확장 · 하단 우측 카메라 그림 칩(긴 글자 삭제) · 지하차도 반대편 진입로 가드 · limit 30 vs cameraLimit 50 정합+비과속 chime(+3km/h)+카메라당 차임 2회
- **이 저장소와 APK는 개인 개발·테스트용이며 일반 사용자는 다운로드·설치하지 마세요.**

## 버전 요약

| 버전 | versionCode | 날짜 | 핵심 변경 | 주요 오류·수정 |
| --- | --- | --- | --- | --- |
| v0.81 | 86 | 2026-12-26 | **🚀 Balni 내비 v0.81 — 전체 펌업 12건**: ① **`(v0.81-MINIMAP-CONGESTION-LINE-CUT-01)`** `MinimapCongestionStylePolicy` — 지체·정체 구간 `#001809` 검정 점선 덮어쓰기 제거, `#00FF66` 연속 경로선 + 바깥 이중 윤곽선/밝은 점선 헤일로(집중 모드 130m 컷은 전체화면 전용 확인) ② **`(v0.81-TRANSIT-DEMO-2X-FASTER-01)`** 대중교통 모의주행 8× 배속(하위 0.6~2.25초, 정차 0.45/0.35초) ③ **`(v0.81-MAP-SPEED-AUTO-ZOOM-01)`** `SpeedAutoZoomPolicy` 저속 ×1.22·중속 ×1·고속 ×0.86(히스테리시스 ±5), 교차로 확대와 우선순위 결합(큰 쪽) — 안경 `tripleMapScale` 5인자·폰 `phoneTargetZoom` 4인자 ④ **`(v0.81-REMAINING-TIME-DIST-SINGLE-LINE-01)`** `RemainingTimeDistPolicy` + 안경 왼쪽 칸·폰 `navRemainEtaText` 한 줄(`18분 · 3.2km`) ⑤ **`(v0.81-CAM-PASS-STOP-ALL-ALERT-01)`** `CameraPassClearPolicy`(5분 기억, 목록 변경 시 안 지움) + `onCameraAlertCleared` + `speakCameraAlert/stopCameraAlertSpeech`(`camera_alert`) ⑥ **`(v0.81-TURN-ARROW-SPEED-ADAPTIVE-DIST-01)`** `TurnLookaheadPolicy` 3구간 통일(200/500/800m)+`turnLookTier` ⑦ **`(v0.81-TURN-ARROW-DIRECTION-LABEL-01)`** `TurnDirectionLabelPolicy` 방면 글자(안내문→교차로→랜드마크→도로명→목적지) ⑧ **`(v0.81-VOICE-SPEED-CAM-KEYWORD-01)`** `"카메라 삭제"`·`"과속카메라 지워/없애/철거"`·`"속도단속 카메라 추가/있어/등록"` + `CameraDeleteTargetPolicy`(안내중·방금 통과 카메라 우선, 전방 300m, 120m 폴백) ⑨ **`(v0.81-VOICE-SPEED-LIMIT-VARIANTS-01)`** `"제한속도 50/50km/80km로 정정·수정·변경·바꿔"` ⑩ **`(v0.81-CAM-ICON-VISIBLE-BANNER-01)`** 긴 카메라 글자 삭제 → 하단 우측 큰 카메라 그림+작은 `(신호)`/`(과속)`/`(신호·과속)`+`N m` 칩(3분할 맨 아래 자리 대체·겹침 0), 미니맵 마커 9.6px ⑪ **`(v0.81-UNDERPASS-DIRECTION-GUARD-01)`** `UnderpassDirectionGuardPolicy`+Overpass `geom` 포털·oneway — 구간 중간 옆·반대편 진입로 차단 ⑫ **`(v0.81-LIMIT-VS-CAM-LIMIT-CHIME-FIX-01)`** `reconcileCameraLimit`(30 vs 50 혼입 수정)·`CHIME_MIN_OVER_KMH=3`·`MAX_CHIMES_PER_CAMERA=2`. 테스트 **1,536건 0 fail**(shared 243 · glasses 328 · phone 965, 신규 +22: `V081PoliciesTest` 11 · `V081GlassesTest` 5 · `V081FixesTest` 6). `versionCode 86 / versionName "0.81"`. 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_81/`. | 실기기·실블루투스·실마이크·실스피커·실주행 미확인(adb 0대 — 혼잡선 실픽셀, 하단 카메라 칩 시인성, 방면 글자 겹침·가독성, 통과 즉시 TTS 중단 체감, 속도 자동 확대·화살표 거리 체감, 음성 카메라 삭제/제한속도 확장 인식률, 지하차도 가드 실주행, 비과속 chime 무음 체감). 5초 시뮬레이션 영상 미제작(요청 시에만). |
| v0.80 | 85 | 2026-12-26 | **🚀 Balni 내비 v0.80 — 전체 펌업 11건**: ① **`(v0.80-TRANSIT-DEMO-RIDE-FLOW-01)`** 대중교통 모의주행 — `DemoTimingPolicy.transitRideLegMs`(4× 배속, 하위 구간 1.2~4.5초 상한, 버스 정차 0.9초·지하철 0.7초) + `appendAlightWalkLeg`(하차 도보 구간 자동) ② **`(v0.80-TRIPLE-MAP-POS-TOGGLE-01)`** 설정 스위치 `switchTripleMapRight` + `mapOnRight`(`mapR`) — 기본 가운데 지도 40% / 켜면 오른쪽 지도 32% ③ **`(v0.80-VOICE-GUIDANCE-SILENT-FIX-01)`** `VoiceGuidanceHealthPolicy` + `BluetoothAudioRouter.prepareSpeech`(VoIP 래치 해제·TTS 재초기화·볼륨 0 자동 복구·25초 발화 멈춤) ④ **`(v0.80-GPS-MAP-PRECISION-01)`** `GpsPrecisionPolicy`(주행 500ms·정차 시 "바로 앞" 보정) ⑤ **`(v0.80-ARRIVAL-NO-REROUTE-EXIT-01)`** `ArrivalNoReroutePolicy` + `arrivalLocked`/`arrivalExitInProgress`(도착 확정 뒤 재탐색·경로 결과·콜백 차단, 즉시 종료 1회) ⑥ **`(v0.80-MAP-DATA-PRECISION-01)`** `PublicMapDataRegistry`(공개 데이터 출처·라이선스 점검·제한속도 신뢰 순위) ⑦ **`(v0.80-SIGNAL-SPEED-CAM-ICON-01)`** `CameraKindPolicy` + `cameraKind`(`camK`) + `drawCameraKindGlyph` ⑧ **`(v0.80-VOICE-SIGNAL-CAM-CRUD-01)`** 음성 신호위반/신호과속 카메라 등록·삭제 ⑨ **`(v0.80-ROAD-STRUCTURE-ICONS-01)`** 아치형 지하차도·다리·고속도로 방패 ⑩ **`(v0.80-REMAINING-KM-DISPLAY-01)`** 남은 거리 상시 표시 + `QueryRemainingDistance` ⑪ **`(v0.80-MAP-CENTER-ON-CAR-01)`** `MapCenterPolicy` 내 차 중심 미니맵. 테스트 **1,514건 0 fail**(shared 232 · glasses 323 · phone 959, 신규 +24: `V080PoliciesTest` 9 · `V080GlassesTest` 8 · `V080FixesTest` 7). `versionCode 85 / versionName "0.80"`. 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_80/`. | 실기기·실블루투스·실마이크·실스피커·실주행 미확인(adb 0대 — 대중교통 모의주행 승차 체감, 3분할 토글 실화면, 음성 무음 자가복구, "바로 앞" 체감, 도착 뒤 재탐색 차단·즉시 종료, 카메라 그림 아이콘 실픽셀, 신호 카메라 음성 등록/삭제, 아치·다리·고속도로 그림, 남은 거리 표시, 내 차 중심 미니맵). 5초 시뮬레이션 영상 미제작(요청 시에만). |
| v0.79 | 84 | 2026-12-26 | **🚀 Balni 내비 v0.79 — 전체 펌업 6건**: ① **`(v0.79-CAMERA-PASS-CLEAR-01)` 과속단속카메라 통과 즉시 경고표지·알림·경고음 제거** — `CameraPassClearPolicy`(부호 0 이하 · 거리 +1.5m 즉시 통과, 5분 재경고 억제) + `clearCameraAlertNow()`(cameraDistM/cameraLimitKmh/cameraAheadLimitKmh -1 · cameraZoneSpeeding/cameraAheadActive false · 차임 stopNow · 과속 게이트 리셋) ② **`(v0.79-TRIPLE-SWAP-MAP-GUIDE-01)` 하단 3분할 중앙↔우측 교환** — `좌(속도 28%) | 중앙(지도 40%) | 우(차선안내·방향·회전교차로/2중분기/비교 도식 32%)`, 지도 192px·안내 154px 폭 유지·모든 화면 크기 겹침 0(`tripleMapZone`/`tripleGuideZone`·`tripleMapRect` 가운데 이동) ③ **`(v0.79-ARRIVAL-IMMEDIATE-EXIT-01)` 도착 확정 즉시 안내 종료+안경·폰 앱 즉시 종료** — `executeArrivalImmediateExit`: `scheduleFeedbackUploadOnExit()`(스냅샷+WorkManager) → `autoExitNowFlag` force 전송(안경 `finishFromAutoExit`) → 400ms 뒤 서비스 정리 → 폰 `finishAndRemoveTask`, 도착화면 4·30초 대기 제거 ④ **`(v0.79-JUNCTION-AUTO-ZOOM-01)` 좌우회전 교차로 진입 자동 확대→통과 후 복귀** — `JunctionAutoZoomPolicy`(진입 거리 100+속도×3m, 120~320m · 30m 안 최대 · 안경 ×1.85·폰 +0.9 상한 18.2), `junctionZoom`(`jz`) ⑤ **`(v0.79-SNAPSHOT-DEDUPE-01)` 종료 스냅샷 3중 중복 방지** — 내용 SHA-256 지문+세션 ID dedupe, 새 안내 시작 시 초기화, `scheduleEndAutoExit` 중복 호출 정리 ⑥ **`(v0.79-SPEED-DIAG-LIMIT10-RANGE-01)` 785m `chime`·`limitKmh=10` 오탐 차단** — `shouldWarn`/카메라존 과속 300m 범위 게이트 + `guardLowSpeedLimit`(10km/h 저속 제한이 본선 카메라 제한 ≥30을 덮지 않음, 두 State 빌더 적용). 테스트 **1,490건 0 fail**(shared 223 · glasses 315 · phone 952, 신규 +16: `V079PoliciesTest` 5 · `V079GlassesTest` 6 · `V079FixesTest` 5). `versionCode 84 / versionName \"0.79\"`. 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_79/`. | 실기기·실블루투스·실주행·실API 미확인(adb 0대 — 안경 실픽셀 중앙 지도·우측 안내 가독성, 카메라 통과 직후 표지·차임 소거 체감, 도착 즉시 종료 체감, 교차로 자동 확대 배율·복귀, 스냅샷 1회 업로드 실측). 5초 시뮬레이션 영상 미제작(요청 시에만). |
| v0.78 | 83 | 2026-12-25 | **🚀 Balni 내비 v0.78 — 전체 펌업 6건**: ① **`(v0.78-WALK-DEMO-SIMPLE-TURN-01)` 도보·대중교통 도보 구간 왼쪽·오른쪽·직진 단순화 + 빠른 모의주행** — `WalkSimpleTurnPolicy`(shared)·`DemoTimingPolicy`(이벤트당 1.5~2.5초, 긴 직진 압축)·`HudView`(도보 큰 글씨는 방향 단어, `횡단보도 건너세요.` 우선), 자전거·대중교통 승차는 1× 현실 속도 유지 ② **`(v0.78-ROUNDABOUT-DIAGRAM-01)` 회전교차로 출구 번호 도식** — `RoundaboutDiagramPolicy`·`rndEx`·`drawTripleRoundaboutDiagram`(반시계 링+출구 1~N+내 출구 밝은 호, `lanePublic` 없이) ③ **`(v0.78-DOUBLE-JCT-DIAGRAM-01)` 고속 2연속 분기 도식** — `DoubleJctPolicy`·`NavigationManager.nextTurnStep`·`dblJct`·`drawTripleDoubleJctDiagram`(굵은 2단 경로+출구 라벨+`이어서 N m`+흐린 대안, 한 줄 예고 숨김) ④ **`(v0.78-TUNNEL-DR-01)` 터널 데드레커닝** — `TunnelDeadReckoningPolicy`(5초 임계·45초 상한·마지막 속도로 남은 거리 추정)·`gpsE`·`GPS 끊김 · 추정` 상태줄 ⑤ **`(v0.78-JUNCTION-COMPARE-01)` 교차로 비교 도식 4종** — `JunctionComparePolicy`: 지하차도 vs 지상 옆길(X 진입 금지·`지하차도 진입 금지 · 우측 옆길`), 고가 위 vs 지상(강조), Y자 갈림, 5거리(10/12/2/3시 팔+회전 팔 강조) ⑥ **`(v0.78-TOLLGATE-LANE-01)` 요금소 하이패스·30km/h 큐** — `TollgateCuePolicy`·`drawTripleTollCueBanner`·TTS·폰 배너 `하이패스 차로 확인 · 30km/h`(차로 번호는 지어내지 않음). 테스트 **1,474건 0 fail**(shared 218 · glasses 309 · phone 947, 신규 +20: `V078PoliciesTest` 8 · `V078GlassesTest` 6 · `V078FixesTest` 6). `versionCode 83 / versionName "0.78"`. 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_78/`. | 실기기·실블루투스·실주행·실API 미확인(adb 0대 — 안경 실픽셀 도보 단순 문구·회전교차로/2연속분기/교차로 비교 도식·요금소 큐·GPS 추정 상태줄, 빠른 도보 모의주행 체감, 실제 안내문의 출구 번호·고속 문맥 파싱, 터널 GPS 끊김 실측). |
| v0.77 | 82 | 2026-12-25 | **🚀 Balni 내비 v0.77 — 전체 펌업 8건**: ① **`(v0.77-VOICE-CAMERA-CRUD-01)` 음성 카메라 등록·삭제 4명령** — `과속 카메라 등록/추가`, `과속카메라 삭제/지워/없음/오탐`, `이동식 카메라 등록/있음`, `이동식 카메라 삭제/없어짐/지워`; 삭제 표현 인식 수정(v0.76 오적용), 등록은 `roadAlertStore(fixed_camera)`+카메라 목록·`MobileCameraStore`, 삭제는 내 카메라 제거+공공 DB 억제 블랙리스트(`SuppressedCameraStore` 키/45m·1년·파일 영구), `camera_crud` 피드백 ② **`(v0.77-FEEDBACK-LOCAL-SYNC-01)` 종료 시 로컬 스냅샷 자동 업로드** — `LocalStateSnapshotPolicy`(제한속도 오버라이드·로드알림/고정카메라·이동식·억제·과속 진단 `SpeedAlertDiagStore` 200건) → 비공개 저장소, 실패분 백오프+앱 시작 재시도 ③ **`(v0.77-SPEED-ALERT-CAM-ONLY-01)` 카메라 없으면 과속 경고음 무음** — `SpeedAlertCameraPolicy`(전방 300m 유효 카메라 있을 때만) ④ **`(v0.77-CLEAR-DEPART-TEXT-01)` 출발 후 "출발" 글자 즉시 제거** — `isDepartStepCleared`→`turnCleared` ⑤ **`(v0.77-WALK-TRANSIT-DEMO-ICON-01)` 도보·대중교통 모의주행 핵심 지점만+정류장/역 이름 라벨+승차 중 버스/지하철 그림** — `DemoKeyPointPolicy`·`TransitMapIconPolicy.labelOf`·`drawTransitVehicleGlyph`·폰 마커 ⑥ **`(v0.77-TURN-SPEED-LOOKAHEAD-01)` 회전 통과 즉시 제거+속도별 탄력 거리(도보 40·저속 200·시내 500·고속 800·고속도로 1,000m) 글씨·화살표 동시 전환** — `TurnLookaheadPolicy`·`taMv/taD/taIn` ⑦ **`(v0.77-BATTERY-VISIBILITY-01)` 폰 배터리 13px 밝은 글씨·`폰 --%`·전 레이아웃 표시** ⑧ **`(v0.77-ARRIVAL-EXIT-01)` 도착 판정 보강+자동 종료** — `ArrivalStopPolicy`(정확도 >3m 비례 반경 ×1.25 최대 30m·경로끝 −40m·서행 3.0m/s, ≤3m v0.74 1m 정밀 유지). 테스트 **1,454건 0 fail**(shared 210 · glasses 303 · phone 941, 신규 +25: `V077PoliciesTest` 7 · `V077FixesTest` 13 · `V077GlassesTest` 5). `versionCode 82 / versionName "0.77"`. 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_77/`. | 실기기·실블루투스·실주행·실API 미확인(adb 0대). |
| v0.76 | 81 | 2026-12-25 | **🚀 Balni 내비 v0.76 — 전체 펌업 7건**: ① **`(v0.76-WALK-VOICE-01)` 도보 횡단보도·방향 전환 음성 강화** — `WalkEventPolicy`로 횡단보도 키워드 감지, 사전 예고(30m 안) 1회 + 직전(8m 안) 1회를 별도 단계 키로 관리(다른 안내에 삼켜지지 않음), 회전 겹침은 `건너서 우회전하세요`로 합침, 직전 안내를 TTS 우선순위에 추가 ② **`(v0.76-DEMO-EVENT-01)` 모의주행 전 모드 핵심 전환 이벤트 중심 안내** — 도보 횡단보도 이벤트 추가·자전거 전용 시나리오(18km/h, 횡단보도·회전·자전거도로 전환)·차량 차선 이벤트(`LaneVoiceGuidancePolicy.textForLaneTurns`: `1·2차선 직진, 3차선 우회전입니다.`), 실제 경로 도보·자전거·대중교통 도보 구간도 이벤트 중심 ③ **`(v0.76-TRANSIT-MAP-ICON-01)` 대중교통 미니맵 정류장·역 아이콘** — `TransitMapIconPolicy`(`trPoi` 직렬화·가까운 순·18m 밀집 제어), 안경 단색 버스정류장/지하철역 아이콘 + 폰 지도 마커 ④ **`(v0.76-TRANSIT-BOARD-ICON-01)` 승차 중 수단 아이콘** — `TransitVehiclePolicy`(`trVh`), 3분할 가운데 윗줄 버스/지하철/기차 모양 그림(`480×640`·`320×480`·`480×480`·`640×480` 겹침 0) ⑤ **`(v0.76-CENTER-CLEAR-TURN-01)` 회전 완료 뒤 지난 안내 제거** — `GuidanceTurnTracker` 통과 기록 → `turnCleared`(`tnClr`) → 안경이 지난 회전 키워드 문구·화살표·다다음 예고를 지우고 다음 회전/직진 표시 ⑥ **`(v0.76-MYCAR-ARROW-HEADING-01)` 내 차 화살표 회전·차선 이동** — `MyCarArrowPolicy`(경로 접선 우선·140ms 보간·0.8m/s 미만 정차 유지·공개 차선 코드 권장 차선 좌우 이동·회전점 접근 시 감쇠), 3분할 미니맵·전체 화면·폰 지도 마커 적용 ⑦ **`(v0.76-WALK-BUILDING-OUTLINE-01)` 도보 얇은 건물 외곽선+랜드마크** — `WalkMapPolicy`(솔리드 채움 금지·1px 안팎 외곽선 55% 밝기·도보 타일 알파 176·140m 안 랜드마크 최대 4곳 점+이름, 도보 시 조회 반경 250m), v0.74 WALKMAP-01 안전선 유지. `versionCode 81 / versionName \"0.76\"`(phone·glasses). 테스트 **1,429건 0 fail**(shared 203 · glasses 298 · phone 928, 신규 +22: `V076PoliciesTest` 7 · `V076FixesTest` 9 · `V076GlassesTest` 6). 버전 단언 16파일 81/0.76 갱신, v0.76 사양으로 기존 정적 단언 6건 갱신(`HudV46Test`·`V071FixesTest`·`V52UiWiringTest`·`V56UiWiringTest`·`V59FixesTest`·`V61FixesTest`). 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_76/`. | 실기기·실블루투스·실주행·실API 미확인(adb 0대 — 안경 실픽셀 승차 수단·정류장/역 아이콘·얇은 건물 외곽선·랜드마크 이름·내 차 화살표 체감, 도보 횡단보도 음성 실청취, 실제 스텝의 횡단보도 텍스트 유무, 회전 통과 판정 체감, 폰 지도 마커 회전·대중교통 마커). |
| v0.75 | 80 | 2026-12-25 | **🚀 Balni 내비 v0.75 — 전체 펌업 9건**: ① **`(v0.75-TRANSIT-PICK-01)` 대중교통 필터 경로 선택·다음 단계 수정** — `mainRoot` ScrollView(`mainScroll`) 래퍼·전체 목록 인덱스 일치 ② **`(v0.75-REMOVE-MIRROR-01)` 순정 내비 연동 전부 삭제**(무료 차선 `lanePublic`·공공 API 유지) ③ **`(v0.75-BRIGHT-SYNC-01)` 안경 기본 밝기 실시간 연동**(`BrightnessSyncPolicy`·ContentObserver) ④ **`(v0.75-REMOVE-AR-01)` AR 안내 전체 삭제** ⑤ **`(v0.75-REROUTE-HWY-01)` 모든 도로 경로이탈·국도 안내 중 고속도로 진입 즉시 GPS 재탐색**(`RerouteRoadPolicy`·`updateRoadObservation`) ⑥ **`(v0.75-VOICE-DUCK-01)` TTS·경고음 덕킹 후 원터치 음성 제보 수신**(`VoiceDuckPolicy`·ERROR_AUDIO/RECOGNIZER_BUSY 재시도) ⑦ **`(v0.75-DEMO-REPLAY-01)` 실주행 기록 저장(`DriveRecordingStore`)·모의주행 재생(`DriveReplayPolicy`)** ⑧ **`(v0.75-ROUTE-LEARN-01)` 자주 가는 길 학습**(도착 시 누적·최근성 가중·ON/OFF·지우기) ⑨ **`(v0.75-DEMO-REALSPEED-01)` 도보·자전거·대중교통 1× 현실 속도 모의주행**(`DemoTimingPolicy`). 테스트 1,407건 0 fail(shared 196·glasses 292·phone 919) | 미러/AR 전면 삭제에 따른 관련 테스트 정리·비AR 테스트 갱신, 버전 단언 80/0.75, `V075PoliciesTest`·`V075FixesTest` 신규, `V0712`·`V072` TTS 중 원터치 케이스 추가 |
| v0.74 | 79 | 2026-12-25 | **🚀 Balni 내비 v0.74 — 전체 펌업·도끼눈 검증 9건**: ① **`(v0.74-DEMO-01)` 모의주행 적정 속도** — `DemoSpeedPolicy`(shared): 도보 4.5 · 자전거 18 · 버스 26 · 지하철·기차 36 km/h, 차량은 구간 제한속도(어린이보호구역 30·단속카메라 제한) 또는 도로 종류 추정(고속 100 · 이름 있는 간선 60 · 일반 50) + 교차로 회전 접근 감속(대각 0.82 · 좌/우 0.55 · 급 0.40 · 유턴 0.32)으로 구간 시작/끝 속도 계산(경계 연속·도착 0). 실제 경로 재생에 적용, 기본 차량 시나리오도 50 순항→우회전 감속(50→45→38→28→25)→보호구역 30/과속 38. ② **`(v0.74-CENTERFIT-01)` 가운데 32% 자동 글자 축소** — `HudRenderPolicy.fitTextSize` + `HudView.fitTextToWidth`: 거리 줄·도로/안내명·경유 지점(`viaPoints`)·대중교통 배너·신호 배지·다다음 회전 예고·차선 요약 라벨을 말줄임 대신 0.62배까지 자동 축소(최소 크기에서도 넘칠 때만 말줄임). ③ **`(v0.74-ARROW-CURVE-01)` 곡선형 회전 화살표** — `CurvedTurnArrowPolicy`(shared): 직진=곧은 세로 화살표, 대각선(±45°)·좌/우회전(±90°)·급회전(±135°)은 진행 줄기가 각각 왼쪽·오른쪽으로 뚜렷하게 휘어진 3차 베지어 곡선 + 접선 방향 화살촉(좌우 대칭·상자 안 보장). ④ **`(v0.74-ARRIVE-PREC-01)` 1m 정밀 도착** — `ArrivalGatePolicy`: GPS 정확도 ≤3m 이면 목적지 1m 안에서만 도착(2틱+1.5초 유지), >3m 면 최근접 통과+정지 폴백(최근접 거리 기록·정지 위치가 최근접+5m 안), 집·회사 60m·도보 게이트·`ArrivalAnnounceLatch` 유지. ⑤ **`(v0.74-WALKMAP-01)` 도보·자전거 우측 미니맵 미표시 수정 + 고배율** — 원인: 도보 타일 윤곽선을 3.2배(512px @2x→1638px·10.7MB/장, 작업 중 56MB)로 늘려 64MB 캐시가 3~4장에 비워지고 OOM 위험 → 작업 해상도 512px 상한(`walkOutlineWorkingScale`: 256→2.0배·512→1.0배)·`catch (Throwable)`·캐시 64MB. 자전거도 도보와 같은 줌 19·건물 윤곽 미니맵(차량 줌 16·반경 약 254m 대비 약 37m). ⑥ **`(v0.74-TRANSIT-FILTER-01)` 대중교통 필터·시간 일치** — 필터별 실제 부분집합: 전체(모두) · 최단시간(최속+1분 이내) · 최소환승(최소 환승만) · 버스만(버스/고속버스만) · 지하철만 — 칩 개수·카드 목록이 필터마다 달라짐, 칩 클릭은 `post` 로 안전 재그리기+첫 후보 선택, 상단 `대중교통 N분` 을 선택 카드와 같은 시간으로 동기화(별도 추정 응답이 덮어쓰지 않게). ⑦ **`(v0.74-PHONE-UI-01)` 폰 카드 제목·헤더 배지** — `updateRouteCardTitle()` 로 모의주행 중 `🧪 모의주행 · {모드}`, 경로 선택 중에는 목적지 이름(지난 도보 모의주행 문구 잔류 제거). `bg_header_pill.xml` 어두운 반투명 캡슐을 `지도 · 길안내`·`🔋 N%` 에 적용. ⑧ **`(v0.74-LEFT-ETA-01)` 왼쪽 칸 도착 시각+소요시간** — 24시간 `HH:mm` + `19분`/`1시간 23분` 두 줄, `tripleLeftVScale`(좁은 폭·짧은 화면 배율)로 480×640·320×480·640×480·480×480 겹침 0, 글자 자동 축소, 도보·대중교통에도 ETA 전송. ⑨ **`(v0.74-SEARCH-RECENT-01)` 빈 검색 돋보기 → 최근 검색 10개** — `performSearch` 빈 검색어 분기에서 버튼 재활성·키보드 숨김·최신순 최대 10개 표시. `versionCode 79 / versionName \"0.74\"`(phone·glasses). 테스트 **1,679건 0 fail**(shared 204 · glasses 381 · phone 1,094, 신규 +25: `V074PoliciesTest` 4 · `V074GlassesTest` 9 · `V074FixesTest` 12). 버전 단언 16파일 79/0.74 갱신, `V073GlassesTest`·`HudV50Test`·`V53TransitOptionTest` 새 사양으로 갱신. 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_74/`. | 실기기·실블루투스·실주행·실API 미확인(adb 0대 — 안경 실픽셀 곡선 화살표·자동 축소 가독성·좌측 두 줄, 도보·자전거 실미니맵 타일 표시, 모의주행 실경로 속도 체감, 1m 정밀 도착 체감(정확도 ≤3m 빈도), 폰 필터 클릭·헤더 배지·최근 검색 체감). |
| v0.73 | 78 | 2026-12-24 | **🚀 Balni 내비 v0.73 — 전체 펌업·도끼눈 검증**: ① **`(v0.73-MINIMAP-01)` 하단 3분할 `28 : 32 : 40` + 미니맵 확대 + 도로 위계 3단** — 왼쪽 28%(134px 그대로)·가운데 32%(154px)·오른쪽 미니맵 40%(192px, +20%). 가운데가 좁아져도 겹침 0: 가운데 가로 배율(`tripleCenterWidthScale`)·차선 칸 폭(`tripleLaneCellWidth`, 480px 26px 유지·320px 18.9px)·왼쪽 배율(`tripleLeftScale`, 320px 게이지↔제한속도 겹침 해소)·거리 글자 자동 축소. 미니맵은 지상·램프·지하차도·고속 진출입 접근 시 배율 +20%(`TRIPLE_APPROACH_ZOOM=1.20`, 도보 제외, 차량 반경 약 254→211m). `OutlineFilter` 도로 위계 3단 — 본선(고속·간선) **굵은 실선 `#00FF66`(2px)**, 진입로·보조간선 **실선 `#00AA44`**, 측도·골목(흰 도로) **얇은 점선 `#006629`**(4px마다 1px 비움·가로/세로 런 기준). `HudView(TestContext())` null-safe 초기화 유지. ② **`(v0.73-CENTER-01)` 중앙 화살표 ↔ 우측 미니맵 방향 SSOT + 중간 경유 지점** — `CenterManeuverPolicy.alignWithMapDirection(geomAligned, mapExitDelta)`: 우측 미니맵 강조 꺾쇠·경로선이 쓰는 **진출 방위 − 화면 진행 방위**를 단일 기준으로 중앙 화살표 정렬(±20° 직진, 45° 미만 대각선, 그 이상 좌/우 — 지도와 반대면 지도 방향 채택, 도착·출발·유턴·회전교차로·명시적 직진 불변; v0.72 `alignWithMapGeometry`·v0.71 `alignWithGuidance` 유지). 가운데 보조 줄 **중간 경유 지점** `StateMessage.viaPoints`(`viaP`): `NavigationManager.viaPointsLabel()` 이 실제 경로 스텝의 시설물 > IC/JC 안내명 > 안내문·랜드마크 속 IC/JC > 랜드마크 > 도로명만 뽑아 `IntermediatePointsPolicy`(가까운 순 최대 2곳·5km·중복/일반단어 제거·18자 상한)로 `가정교차로 · 계산역` 형식 — 지어낸 지명 없음·없으면 안 그림. ③ **`(v0.73-LANE-01)` 공개 차선 자료 기반 차선별 표시·안내** — `StateMessage.lanePublic`(`lnPub`): `NavigationManager.lanePublicAt()` 이 실제 차선 자료(OSM `turn:lanes`·경로 API `intersections.lanes`·사용자 1회 보정)가 있을 때만 true. 안경은 `lanePublic` 일 때만 3분할 차선 화살표·전체화면 차선 칸을 그리고(자료가 없으면 추측 차선 없이 기본 회전 화살표만), 차선별 안내 음성 `LaneVoiceGuidancePolicy`+`LaneVoiceTracker`(`1·2차선 좌회전, 3차선 직진, 4차선 우회전입니다.` / 길면 권장 차선만 압축, 자료 없으면 침묵·스텝당 1회·쿨다운 6초·탄력 차선 범위 안에서만)을 `NavigationManager.updateStepVoice` 에 배선. `versionCode 78 / versionName "0.73"`(phone·glasses). 테스트 **1,654건 0 fail**(shared 200 · glasses 372 · phone 1,082, 신규 +22: `V073PoliciesTest` 10 · `V073GlassesTest` 7 · `V073FixesTest` 5). 버전 단언 16파일 78/0.73 갱신(음성 제보 회귀 `V0712VoiceHotfixTest`·`V072VoiceRetryTest` 로직 유지·통과). 서명 지문 `e1044484…` 동일. APK 사본 `downloads/balni_v0_73/`. | 실기기·실블루투스·실주행·실API 미확인(adb 0대 — 안경 실픽셀 28:32:40 가독성·3단 도로 위계·점선, 미니맵 접근 확대 체감, TMAP/OSRM `lanes`·OSM `turn:lanes` 실응답, 중앙 화살표↔우측 미니맵 체감 일치, 차선 음성 타이밍·품질, 경유 지점 이름 자연스러움). |
| v0.72 | 77 | 2026-12-24 | **🚀 Balni 내비 v0.72 — 전체 펌업·도끼눈 검증**: ① **`(v0.72-VOICE-02)` error=11 재시도** — 실측(피드백 8건 전부 `error=11`, 7건 `attempt=1 speechStarted=false` 재시도 없음) → `VoiceRetryPolicy`(error=11·NETWORK·NETWORK_TIMEOUT·NO_MATCH·SPEECH_TIMEOUT, 최대 3회·300ms 백오프·세션 20초 상한)로 오류 안내 전 조용히 새 토큰·새 recognizer 재시도, 연속 error=11 마지막 시도는 API 31+ 온디바이스 인식기 폴백(가드), feedback note `attempts=… errs=7,11`. `VoiceNavigator`·안경 로컬 STT도 error=11 시 recognizer 재생성/1회 재시도. ② **`(v0.72-ARRIVE-01)` 도착 안내 반복** — `ArrivalAnnounceLatch`로 도착 음성·도착 화면·요약을 여정(세션)당 정확히 1회 래치(중복 콜백 무시), `NavigationManager` 여정당 1회 가드 + 도착 후 늦은 재탐색 응답 적용 차단. ③ **`(v0.72-LIMITBTN-01)` 폰 제보 → 비공개 피드백** — `PhoneReportFeedback` 으로 [제한속도 제보]·[이동식 카메라 제보] 성공 시(서비스 미바인드 폴백 포함) 음성 제보와 같은 `fieldreports/feedback_*.json` 큐에 `source=phone_button`·`reportType`·좌표·도로·속도·제한속도·`headingDeg`·`direction`·요약·note 적재 후 기존 WorkManager(비공개 저장소 `private==true` 검사·토큰 하드코딩 0)로 업로드. ④ **`(v0.72-REPORT-UI-01)` 제보 버튼 누름 확인** — 폰 제보 버튼 전부(오버레이 음성/카메라/속도, 스크롤 카메라/속도, 다이얼로그) 즉시 햅틱 + 버튼 색·문구(`제보됨 ✓` / `제보 실패` / `위치 없음`, 1.8초 후 원복) + 토스트. ⑤ **`(v0.72-MANEUVER)` 실주행 4건** — shared `TurnBendPolicy`로 경로선 회전 지점 꺾임 각도 계산, `TurnGeometryPolicy`가 경로선상 거의 직진(≤20°)인 대각선(slight) 안내를 `straight`+`직진 — …`으로 정규화(봉오대로 직진→`2시 방향 우회전` 오기), TMAP 17/18 문구를 `10시 방향 왼쪽 대각선`/`2시 방향 오른쪽 대각선`으로, 안경 3분할 중앙 화살표는 우측 미니맵 경로선이 거의 직진이면 직진으로(`alignWithMapGeometry`, 좌/우 반전 없음). `versionCode 77 / versionName "0.72"`. 테스트 **1,632건 0 fail**(shared 190 · glasses 365 · phone 1,077, 신규 `V072PoliciesTest`·`V072VoiceRetryTest`·`V072PhoneReportTest`·`V072ArrivalAndManeuverTest`). 서명 지문 `e1044484…` 동일. | 실기기·실블루투스·실주행·실API 미확인(error=11 재시도 체감·도착 반복 해소·버튼 확인 표시·미니맵↔중앙 화살표 일치·TMAP turnType 18 실응답·교차로 차선 표시). |
| v0.71.2 | 76 | 2026-12-24 | **🔧 Balni 내비 v0.71.2 — 음성 제보 원터치 직후 즉시 오류 핫픽스 (v0.72-VOICE-01 · 발니님 실기기 제보)**: ① **근본 원인 4건** — (a) **동시 마이크 점유**: v6.4~v0.71 `VoiceFieldReporter` 는 `onBufferReceived` 가 없는 기기에서 비프 후 +700ms 에 `DirectPcmRecorder`(AudioRecord)를 자동 시작해 SpeechRecognizer 와 마이크를 다퉜다(실기기 피드백: m4a 에 음성이 잡힌 그 시도가 `error=7(NO_MATCH)`, 일부 m4a 는 −90dB 디지털 무음 구간 — 두 캡처가 서로 마이크를 뺏은 흔적) → 사용자가 말하기도 전에 `음성을 듣지 못했습니다` 가 났다. (b) **세션 토큰 부재**: 재시도 `recreateRecognizer()` 가 옛 recognizer 를 cancel/destroy 하며 같은 공유 리스너로 늦은 `onError` 가 들어오면 `retryUsed=true` 라 곧장 최종 오류로 처리(원터치 ~2.5초 뒤 말하기 전 오류) · `VoiceNavigator` 리스너에도 같은 결함(취소 뒤 늦은 onError → askAgain·재청취로 마이크 재점유). (c) **디바운스 부재**: 안경 키 반복·중복 트리거가 폰 `startVoiceFieldReport()` 의 '듣는 중이면 취소' 분기에 걸려 방금 시작한 듣기가 취소됨. (d) 말이 끝난 뒤 인식 종료 여유 1.4초로 짧음. ② **수정** — 첫 시도부터 **SpeechRecognizer 단독**(직접 AudioRecord 자동 시작 끔, `directRecordDisabled=true` · 진단 꼬리 `mic=stt_only direct_audio=none`) · 시도마다 **새 세션 토큰 리스너**(`listenerFor(token)`)로 교체하고 모든 콜백 토큰 검사·`finishSession()` 에서 토큰 증가 · 발화 전 `NO_MATCH/SPEECH_TIMEOUT` 은 **오류 없이 새 토큰·새 recognizer 로 조용히 1회 재시도**(`attempts`, `speechStarted` 진단 기록) · 취소 시 260ms 비프 예약까지 취소 · 폰 `HudStreamingService` 트리거 800ms 디바운스(중복은 취소 대신 무시) · `VoiceNavigator` 토큰 리스너 · 안경 `HudActivity` 키 반복(`repeatCount>0`) 무시·원터치 800ms 디바운스·로컬 STT 토큰·침묵 여유 1.8초 · `EXTRA_SPEECH_INPUT_*_SILENCE_LENGTH_MILLIS` 1400→1800ms. ③ **재발 방지** — `V0712VoiceHotfixTest` 7건(동시 점유 금지·토큰 필터·조용한 재시도·디바운스·VoiceNavigator 가드·버전). `versionCode 76 / versionName \"0.71.2\"`(phone·glasses). 테스트 **1,610건 0 fail**(shared 184 · glasses 365 · phone 1,061, 신규 +7). 서명 지문 `e1044484…` 동일. | 실기기 미확인(원터치 즉시 오류 미발생·발화 인식률·새 m4a 음성 첨부는 엔진이 원시 PCM 을 줄 때만 남음). |
| v0.71.1 | 75 | 2026-12-24 | **🚨 Balni 내비 v0.71.1 — 안경앱 실행 즉시 크래시 긴급 핫픽스 (v0.71 배포 후 실기기 기동 불가)**: ① **근본 원인** — `HudView.kt` 의 `eyeDimFactor` 게터(EYE-01)가 `var state: HudState = HudState()` 선언(358줄)보다 위에 있는 Paint 필드 초기화 25곳에서 호출돼 생성 중 `state == null` 상태로 `state.eyeMode` 를 읽어 100% `NullPointerException` 크래시. ② **수정** — `eyeDimFactor` 가 `val s: HudState? = state` 로 nullable 을 방어(`s != null && isDim(s.eyeMode)` 일 때만 0.62, 그 밖 1f) — 바이트코드 `ifnull` 가드 확인. ③ **v0.70→v0.71 전수 점검 추가 수정 3건** — 미니맵 외곽선 캐시가 `outlineCacheKey` 한 칸이라 출발지·도착지 도형을 번갈아 그릴 때 매 프레임 2번 `decodeLayered` 하던 것 → 문자열별 캐시(최대 4) · `SignBoardPolicy.build` 가 유턴(U) 내 방향 칸이 다른 세 방향에 밀려 표지판 전체가 null 이 되던 것 → 내 방향 자리 보장 · 버전 단언 테스트 15파일 75/0.71.1 갱신. ④ **재발 방지** — `V0711HotfixTest`(정적 3 + 실제 `HudView` 생성·`eyeDimFactor` 반사 검증 1, glasses 에 `unitTests.isReturnDefaultValues = true`) · `V0711PoliciesTest`(유턴 칸·좌회전 3칸·레이어 디코드 경계 3). `versionCode 75 / versionName "0.71.1"`(phone·glasses). 테스트 **1,603건 0 fail**(shared 184 · glasses 365 · phone 1,054, 신규 +7). 서명 지문 `e1044484…` 동일. | 실기기 미확인(안경 실기동·화면 렌더). |
| v0.71 | 74 | 2026-12-24 | **🚀 Balni 내비 v0.71 — 전체 펌업 11건 + P1 회귀(DG-01)**: ① **DG-01/DG-06 (P1 회귀)** — v0.70 `effectiveCategory` 유효성 게이트(80m·15초)가 50km/h 주행에서 TMAP 등급을 5.8초마다 `-1` 로 떨어뜨려 `50↔미상` 깜빡임·OSM 30/40 과매칭이 생기던 문제 수정: 등급을 속도값과 분리해 **300m·30초** 유지(`TmapRoadLimitGate`), 무효면 15초 대기 없이 **1.5초 뒤 즉시 재조회**, 보호구역 가드·카메라 정합성도 유효 등급 사용. ② **FB-01~05** — 경명대로 실주행 22좌표 30 오표시 0 회귀 테스트 · `crash_log` 헤더에 `ver=`·시각 분리 기록 + **버전 변경 시 구버전 스택 초기화**(과거 `etOpinetKey` 오염 차단, 피드백에 `crashAppVersion`) · 단축 음성 `"50km"`/`"60킬로"` 제한속도 제보 인식, `"일어로 바꿔"` 는 **`UnsupportedSwitch`** 로 구분 기록(오안내 0) · 마이크 권한 사전 점검 + 16kHz `AudioRecord` 소스 폴백(VOICE_RECOGNITION→MIC→DEFAULT)·**재시도 땐 직접 녹음 중지(인식기 단독)**·새 recognizer · 피드백에 `audio_src/sr/perm/rms/silent` 진단 · 제보 좌표 `0,0` 이면 **직전 유효 fix 폴백** + `latFallback`·`lastFixAgeMs`. ③ **APT-01** — 출발·도착 아파트 단지 OSM `landuse=residential`·`building=apartments`·동 번호/명칭 → **단지 외곽 경계 + 개별 동 윤곽**, `#00FF66` 4단 밝기(대상 동 100% · 단지 경계/60m 안 동 40% · 그 밖 동·건물 22%) — 안경 미니맵·폰 지도 레이어(`PlaceOutlineCodec.encodeLayered`). ④ **SIGN-01** — 교차로 임박 시 상단 **2~3칸 간판형 도로 방면 이정표지판**(`←/↑/→`), 내 갈 방향만 100% + 굵은 테두리 + **테두리형 `내방향` 배지**, 나머지 흐리게 — 경로 문구 `○○ 방면` + OSM `destination`/`destination:lanes`+`turn:lanes`, 미등록은 내 방향 단독, 안경엔 짧은 문자열만(`StateMessage.signBoard`). ⑤ **HUD-01** — 하단 3분할 중앙 화살표를 **원본 길안내(현재 스텝 maneuver·instruction = 음성·하단 안내 SSOT)** 기준으로 계산 + `CenterManeuverPolicy.alignWithGuidance` — 음성 직진인데 중앙 우회전 화살표 금지. ⑥ **EYE-01** — **배터리 절약 + 눈 피로 방지 모드**(⚙️ 설정 `switchEyeComfort` 기본 ON): 야간/저조도/장시간(30분↑) 채움 박스→**얇은 테두리 + 밝기 62% 디밍**, 변화 없는 직선 구간 **최소 표시**, **20분마다 휴식 배지(20초)+음성 1회**. ⑦ **REROUTE-01** — 경로 이탈 판정 즉시 재탐색(쿨다운 15초→**3초**, 정확도 좋은 fix 는 첫 틱에 바로; >80m·>250km/h GPS 튀김 거름), 새 경로 수신 즉시 안경·폰 HUD·음성 자동 전환·재개. ⑧ **WALK-01** — 도보 안내 모드 지도 **2배 확대**(안경 전체 지도 배율 1.6→3.2 · 3분할 미니맵 줌 18→19 · 폰 지도 뷰 2.0배), 차량·자전거는 기존 축척 유지. `versionCode 74 / versionName "0.71"`(phone·glasses). 테스트 **1,596건 0 fail**(shared 181 · glasses 361 · phone 1,054, 신규 +29: V071PoliciesTest·V071GlassesTest·V071FixesTest·V071RegressionTest). 예상화면 `downloads/balni_v0_71/preview_v0_71_phone.png`·`preview_v0_71_glasses.png`. 보존: v6.4.2 전용 BT UUID·v6.8 밝기/공식 CSV·v0.69 ODsay/건물 외곽선/비공개 피드백 저장소·토큰 0·서명 지문 `e1044484…` 동일. | 실기기·실블루투스·실주행·실API 미확인(TMAP 실등급 응답, OSM `destination` 태그 실데이터, 안경 픽셀 렌더, 도보 2배 확대 체감, 20분 휴식 알림 타이밍). |
| v0.70 | 73 | 2026-12-24 | **🚀 Balni 내비 v0.70 — 전체 펌업·도끼눈 검증**: ① **최적화 & 회귀 방지(opt P1 5 + 누수 2)** — GPS fix 인라인 StateMessage 빌더에 빠져 0.8초마다 안경 값이 지워지던 5필드(`guideSeq`·`guideActive`·`arrivalSummary`·`arrivalEco`·`alightAlert`) 복원 + 리플렉션 `StateBuilderGoldenTest`(111필드·3빌더), Fused fix 후 `LocationManager.GPS_PROVIDER` 폴백 해제·중복 fix 차단, BT 송신 단일 큐(`balni-bt-tx`)·State 최신값 coalesce, 무연결 State 인코딩 생략·정적 외곽선 2건 예산·동일 State 스킵, `HudView` Paint/Path/외곽선 디코드 캐시·동일 state invalidate 생략, `HudActivity.onDestroy` batteryReportRunnable 제거, Overpass executor close, FGS 위치 권한 회수 폴백. ② **화살표↔한글 17 + 교차로 차선 LA-01~14** — 게이트 전 `rawManeuver` 가드·`merge/fork/ramp/exit` 기하 차단·명시적 직진 유지, TMAP 131~142 시계방향·17/18 재매핑·101~116 입출구 좌/우/전방·회전교차로 문구, 네이버 좌측/우측·고가차로·OSRM `exit rotary`, 지하차도 옆길 좌우(07)·출구 화살촉 ▲(08)·U턴 왼쪽 다리(11)·옆길 입구 ▲(12)·미니맵 진출 꺾쇠(16)·키 정규화(17), 하단 박스 activeManeuver(LA-01)·연속 교차로 <150m 유지(LA-02)·직진 lane.valid(LA-03)·대각선 기본 차선 금지(LA-04)·폰 2.5D 같은 회전/4칸/uturn U(LA-05)·6차로 trim(LA-07)·탄력거리 연속 보간(LA-08)·TurnLandmark 방위 기반 캐시(LA-09). ③ **제한속도 10 + SC/MC/RD** — 공식 고속 CSV 2자 지명 오매칭 차단·`…선지선` 분리·별칭표·영동선 오원4교 80·문맥 1~2스텝·인천대로 분리, 공식 110/120 > 전방 카메라·TMAP 등급 캐시 유효성·보호구역 가드(등급 미상 false)·OSM 램프 페널티·법정 10단위, 구간단속 직전 ahead+서명 통과(SC-01)·반대쌍 15m/−3.5m 반대차선 기각(SC-02)·중복 시점 80m 병합(SC-03)·보호구역 30 우선(SC-04)·종점 선언 길이 ±25% 보완(SC-05)·종점 문구/실거리(SC-06), 이동식 `MobileCameraStore.remove`+삭제 UI(MC-01)·전 레이아웃 20초 배지(MC-02)·측방 22m(MC-03), 지방국도 법정 기본속도/차로수·protectedZone·도로명 완화(RD-01~04). ④ **고속도로 휴게소 + 유도선 4단 밝기** — 한국도로공사 「휴게소정보」 15025446 실제 CSV 215행 자산 내장·속도별 탄력 사전(80→1km·100→1.5km·120→2km)/직전(300~500m) 음성+안경 배지, 유도선 `#00FF66` 4단 밝기 토큰(`HudBrightnessTokens` 100/60/40/8%). `versionCode 73 / versionName "0.70"`(phone·glasses). 테스트 **1,567건 0 fail**(shared 171 · glasses 355 · phone 1041, 신규 +61: V070PoliciesTest·V070FixesTest·V070GlassesTest·V070PipelineTest·StateBuilderGoldenTest). 보존: v6.4.2 BT SPP `e7a1c4f0…`·v6.6.2 순정 연동/원문 박스·v6.8 밝기/공식 CSV·v0.69 ODsay/건물 외곽선·비공개 피드백 저장소·토큰 0·서명 지문 `e1044484…` 동일. 예상화면 `downloads/balni_v0_70/preview_v0_70_phone.png`·`preview_v0_70_glasses.png`. | 실기기·실블루투스·실주행·실API 미확인(TMAP/네이버/카카오 실응답·안경 픽셀·BT 대역·휴게소 실주행 매칭). LA-11 차로/차선 문구 통일·화살표-10/13 은 미반영. |
| v0.69 | 72 | 2026-12-23 | **🚀 Balni 내비 v0.69 — 발니님 지시 1~8번 펌업**: ① 하단 3분할 중앙 안내 화살표 거리 탄력화 — `ElasticDisplayPolicy.centerTurnRangeM` 저속(<40) 300~350m · 중속(40~79) 500~700m · 고속(≥80) 800~1,000m, 그 전 거리는 직진(↑), 거리 글자는 실제 남은 거리 ② 대중교통 `ODsay 오류: -99` 수정 — v6.8 의 시외·고속 전용 조건(`SearchType=1`·`searchDttm`) 제거하고 도시내 기본 조회(`buildRequestUrl`)로 복구, 헤더 `Balni 내비` 1줄 고정 + 이동수단 칩 2줄(11sp) ③ 안내 문장 `대각선` → `CenterManeuverPolicy.inferFromInstruction` 로 `slight_left`/`slight_right` 대각선 화살표 ④ 고가도로 진입 vs 옆길 — `StructureKind.OVERPASS_SIDE`(turnType 124·고가옆 문구) + `drawTripleOverpassSideGraphic`(지상 측도 굵은 화살표·교각 위 흐린 상판) vs `drawTripleOverpassGraphic`(위로 올라가는 도로) ⑤ 좌·우회전 화살표 방향 강제 일치 — v6.8 `tripleCenterManeuver()` 가 `turnExitHeadingDeg - displayBearingDeg` 기하를 우선해 좌/우 뒤집기·대각선(|각도|<25°)→직진 덮어쓰기가 원인 → 안내 방향 표기의 좌/우를 우선하고 기하는 직진/미상일 때만 보완(`CenterManeuverPolicy.resolveCenter`) ⑥ 현재 위치/도로명 강화 — 고속도로는 고속도로명(`경부고속도로` 정규화), 일반도로는 시·도 군·구·동(`인천 서구 가정동`, NAVER 역지오코딩 → Android Geocoder → 도로명 폴백) ⑦ 지하차도 진입 vs 옆길 — `LaneForkKind.UNDERPASS_SIDE` + `drawTripleUnderpassSideGraphic`(지상 측도 굵은 화살표·지하 입구 흐림) + 진한 화살표(`bold`) 3종 세트 ⑧ 출발·도착 상세 — 검색 장소명+행정동(`인천경찰청 · 인천 서구 가정동`), OSM Overpass `building` 폴리곤(`PlaceOutlineCodec`)을 미니맵·폰 지도에 외곽선으로, 요약·도착 화면에 상세 표시. `versionCode 72 / versionName "0.69"`(phone·glasses). 테스트 **1,506건 0 fail**(shared 160 · glasses 341 · phone 1005, 신규 +17: `V069PoliciesTest` 8 · `V069GlassesTest` 3 · `V069FixesTest` 6). **보존**: v6.4.2 전용 BT SPP(`e7a1c4f0…`) · v6.5~6.6.2 순정 내비 알림 연동·원문 박스 · v6.8 공식 고속도로 CSV 15085958·밝기 10/10·4/10·비공개 피드백 저장소·토큰 0 · 기존 서명 지문 `e1044484…` 동일. 예상화면 `downloads/balni_v0_69/preview_v0_69_phone.png`·`preview_v0_69_glasses.png`. | 실기기·실블루투스·실주행·실API 미확인(ODsay 실응답, Geocoder/역지오코딩 실값, OSM 건물 폴리곤 품질, 안경 픽셀 렌더). |
| v6.8 | 71 | 2026-12-23 | **🚀 Balni 내비 v6.8 — 전체 펌업**: ① 하단 3분할 중앙 안내 화살표 ↔ 우측 미니맵 기하 방향 일치 ② 일출 후 평균(평소)·일출 전/일몰 후 최소 밝기 4/10(0.40) 고정(터널 0.34, 주변광은 더 어두운 쪽) ③ 교차로 임박 차선별 방향+진행 차선 채움 강조 ④ 지하차도 포털 화살표 ▲ 통일(위아래 반전 해소) ⑤ 음성 제보: 폰 SCO 제거·부분결과·NO_MATCH 1회 재시도 + 안경 로컬 STT(`voice_report_text`) + 안내 종료 후에도 원터치 제보 + 종료 시(자동종료 무관) WorkManager 자동 업로드·기본 저장소 `ssil247-boop/Balni-navi-feedback-` ⑥ 한국도로공사 「고속도로 구간별 제한속도」 CSV(15085958, 2026-05-08판 98행) 자산 탑재·노선/구간 조회 + 카메라 등급 가드 ⑦ 연속 회전 `주의요망` 배지+굵은 화살표 ⑧ 어린이보호구역 도로등급 가드(대로변 30 오표시 차단) ⑨ 즐겨찾기 터치도 도착→이동수단→길안내 흐름 ⑩ 도보 미니맵 확대(줌18·배율0.6) ⑪ 감사 P1: 출구 음성 실제 거리·먼 단계 소진, HUD 출구 2km, ramp/exit/fork 예고, 이정표 접두/괄호/I.C./인터체인지/영문 오탐/중복/하단 패딩, 회전교차로 차선/카카오·OSRM/출구번호/반시계, 네이버 진출·카카오 IC출구 분류 ⑫ 경인고속도로 인천대로 일반도로 처리·도시고속 도로명 보강·도보 인도/횡단보도 원칙·자전거도로 우선·ODsay searchDttm | **테스트 1,489건 0 fail**(shared 152 · glasses 338 · phone 999, 신규 +21: V68PoliciesTest 7 · V68GlassesTest 5 · V68FixesTest 9). **서명 SHA-256 `e1044484…` 동일.** | 실기기·실블루투스·실주행·실API 미확인(안경 로컬 STT 유무·밝기 4/10 체감·도보/자전거 OSM 데이터 품질·공식 CSV 구간 매칭 정확도·실제 TMAP/카카오/네이버/OSRM 문구) |
| v6.7 | 70 | 2026-12-23 | **🚀 Balni 내비 v6.7 — 1~8번 펌업(과속 카메라 탄력 거리 · 음성 제보 즉시 반영/기록 · 교차로 차선 채움 강조 · 지하차도 입구 · 고속도로 진입/출구 그림·탄력 출구 안내·톨게이트 출처 구분 · 갈림길 그림 통일 · 고속도로 이정표 · 제한속도 오표시 수정)**: ① **과속 카메라 알림·거리 표시** — 알림은 속도와 무관하게 300m 전부터(`SpeedCameraRangePolicy.ALERT_RANGE_M`) 고정, 화면 남은 거리 표시는 속도별 탄력(저속<40km/h 400m · 중속 40~79 600m · 고속≥80 1,000m · 미상 500m). 폰 탐색 반경 640→`LOOKAHEAD_M` 1,100m, 안경 경고·표시 상한 500→1,000m. ② **음성 제보 전면 개선** — STT 후보 여러 개 중 `VoiceFieldReportParser.parse` 로 명령이 되는 후보를 먼저 선택, `"제한속도 80/팔십/팔십으로 변경/백/100으로 변경"`(한 글자 `백`·`십` 허용), `"이동식 카메라/이동 카메라/이동식"` 부분 일치 허용 → 즉시 제한속도 오버라이드·이동식 카메라 등록 + TTS + 제보 큐. 미인식 문장은 `"다시 한 번 말씀해 주세요"` 루프를 없애고 원문을 `feedback_*.json` 에 `recorded_only` 로 기록 + `"음성 제보를 기록했습니다. 확인 후 반영하겠습니다."` 안내. 이동식 카메라 제보 직후 안경 HUD 에 카메라 그림+`이동식 카메라 제보됨` 을 20초 표시(`StateMessage.mobileCameraNotice`, 프로토콜 `mobCam`). ③ **교차로 차선 방향** — 진행(활성) 차선은 밝은 초록 **채움 상자 + 배경색(검정) 화살표**로 강조하고, 비활성 차선은 어두운 초록 얇은 화살표로 구분(기존 차선별 화살표·요약 라벨·밑줄 바 유지). ④ **지하차도 그림** — `underpass=enter` 일 때 터널 아치(∩)와 다른 **지하 입구(U자) 그림 + 아래 화살표 2개**를 가운데 구역에 표시(`triplePortalKind`/`drawTripleUnderpassPortal`). ⑤ **고속도로 진입·톨게이트·출구** — 진입은 램프 합류 도형(`drawTripleHighwayEntryGraphic`), 출구는 본선에서 갈라지는 도형(`drawTripleHighwayExitGraphic`) + 속도별 탄력 출구 안내(`HighwayExitPolicy`: 80km/h↑ 2km·1km·500m / 50~79 1km·500m·300m / <50·미상 500m·250m, `HighwayExitVoiceTracker` 단계별 1회). 톨게이트는 `TollFareSource` 로 **실제 경로 요금(TMAP totalFare>0 → `경로 요금`)** 과 **거리 추정(43원/km → `예상 요금·출처 미확인`)** 을 구분해 표시·TTS(`speechWithSource`/`displayTextWithSource`)하고, 안경 3분할 아래 줄에 `인천TG · 약 2,100원 · 예상 요금·출처 미확인` 을 그린다. 차종 설정(친환경차 30%·경차 50%·내연기관차·화물/승합, 기본 친환경차)은 기존 `spinnerVehicleClass` 그대로 저장·복원. ⑥ **차선 갈림길 그림 통일** — shared `LaneForkPolicy` 가 교차로·고속도로 진입/출구·지하차도·터널·합류·고가를 판정하고, 합류(`MERGE`)·고가(`OVERPASS`) 전용 도형 추가. ⑦ **고속도로 이정표** — `NavigationManager.highwayAheads()` 가 실제 경로 스텝(`guideName`·`guideText`·`instruction`·`landmark`·`facilityName`)에서만 IC/JC/TG 를 파싱(지명을 지어내지 않음) → 20km 이내 가까운 3개를 먼 것→가까운 것 순으로 `StateMessage.highwayAheads`(`hwAhead`) 직렬화 → 안경 우측 상단(배터리·알림 칩 아래, 3분할 띠 위)에 `JC 공항신도시JC 9.8km`·`IC 공항입구JC 7km`·`IC 금산IC 5.3km` 최대 3줄. ⑧ **제한속도 오표시 전면 재점검** — `RoadCategory.isLegalLimitKmh`(10단위·10~160) 추가로 TMAP 소통 속도(73 등)·비법정 OSM 값(48)·비법정 카메라 값을 버림, 도로 등급과 맞지 않는 전방 카메라 제한값은 무시(고속국도에 30 등), 보호구역은 20~30만 인정(비법정 10 버림)하고 표준노드링크 20 후보 추가, 사용자 오버라이드 10~160 범위 통일. 만료·회전으로 버려진 TMAP 도로명 해시가 남아 새 도로 카메라를 교차도로로 오인하던 문제를 `activeRoadHash`(유효 캐시일 때만)로 수정. **보존**: v6.4.2 전용 BT SPP(`e7a1c4f0…`·`hello_ack`·`SppLinkPolicy.trust`·`clients.size`) · v6.5~6.6.2 순정 내비 알림 연동(OFF 기본)·원문 박스·RemoteViews 진단 · 비공개 피드백 기본 저장소·토큰 하드코딩 0 · 기존 서명 지문 `e1044484…`. `versionCode 70 / versionName "6.7"`. JVM 단위·정적 **1,468건 0 fail**(shared 145 · glasses 333 · phone 990, 신규 +21: `V67PoliciesTest` 5 · `V67GlassesTest` 8 · `V67FixesTest` 8; 옛 버전 단언 12파일 70/6.7 갱신, 카메라 상한 확대로 `HudWarningLayoutTest`·정적 단언 3건 사양 갱신). 예상화면 `downloads/balni_v6_7/preview_v6_7_phone.png`·`preview_v6_7_glasses.png`. | 실기기·실블루투스·실주행 미확인(카메라 탄력 표시 체감, 음성 인식률·STT 후보 선택, 안경 단색 채움 강조·지하차도/출구/진입 그림 가독성, 고속도로 이정표 실제 경로 파싱, 출구 탄력 음성, 톨게이트 출처 판정). |
| v6.6.2 | 69 | 2026-12-23 | **📋 Balni 내비 v6.6.2 — 원문 확인·복사 패치(진단 전용 · 파서 추측 수정 없음)** (실기기 v6.6.1 진단: `수신: 네이버 · EX51/RV0 · cv0/bcv0/hv0 · mAct=-1 · txb · FAIL(패턴미일치)` — 파서를 짐작으로 고치지 않고, 설정 → 세부 설정 `순정 내비 알림 연동` 카드의 `진단:` 줄 바로 아래에 **마지막 알림 원문 미리보기**와 **`원문 복사`** 버튼만 추가): ① **`MirrorNotificationDiagnostic.formatRawPreview`** — `[t]`(title) `[x]`(text) `[b]`(bigText) `[l]`(textLines `/` 이음) `[s]`(summaryText) `[u]`(subText) `[rv]`(RemoteViews 글자) `[extras]`(EXTRA 키 축약), 빈 t/x/b 는 `(없음)`, 전체 **500자 상한**(`capRaw`, 말줄임표). **메모리에만 보관** — 파일·`Log.*`·네트워크·BT·GitHub 전송 0. 기본 문구 `아직 수신된 순정 내비 알림 원문이 없습니다`, `clearRawPreview()`·`reset()` 초기화. ② **`HudNotificationListenerService.recordMirrorRawPreview`** — 도착 문구 · 파싱 성공 · **비내비 가드(`shouldIgnoreNonNav`)를 통과한 진행 중 내비 FAIL** 때만 원문 미리보기를 기억(비내비·시스템 알림 제외). 도착 원문 로그(`combined.take(80)`)를 글자 수(`chars=N`)만 남기도록 제거 — 원문은 `Log.*` 에 절대 남기지 않음. ③ **세부 설정 UI** — `settings_panel_detail.xml` 의 `mirrorNavDiagText` 바로 아래 테두리 박스(`bg_raw_box`) 안에 `마지막 알림 원문 (내 폰에만 표시 · 외부 전송 0)` 라벨 + `mirrorNavRawText`(monospace) + **`원문 복사`** 버튼(`btnCopyMirrorRaw`). ④ **`MainActivity`** — `btnCopyMirrorRaw` → `copyMirrorRawPreview()` 가 기존 `copyToClipboard`(`ClipboardManager`)로 폰 클립보드에만 복사, `원문을 복사했습니다` / 빈 경우 `복사할 원문이 없습니다` 토스트, `refreshMirrorNavStatus()`·`onResume()` 에서 갱신. ⑤ **불변** — 파서·RemoteViews 추출기 로직·v6.4.2 BT SPP/UUID/trust/`clients.size`·v6.6 `activeNotifications`/6시간 상한/자동 시작/`acceptLoop` 스레드·v6.6.1 비내비 가드·연동 OFF(기본) 100% 격리 그대로. 기존 1줄 진단 `format()` 원문 없음 유지. `versionCode 69 / versionName \"6.6.2\"`(phone·glasses). 테스트 **1,447건 0 fail**(shared 140 · glasses 326 · phone 981, 신규 +6 `V662RawViewerTest`; 옛 버전 단언 11파일 69/6.6.2 갱신). **서명 인증서 SHA-256 `e1044484…` 동일.** | 실기기 미확인(실제 네이버지도 알림 원문이 이 박스에 51자 그대로 보이는지 · `원문 복사` 클립보드 동작 · 실제 원문을 본 뒤 파서 수정은 다음 펌업에서). |
| v6.6.1 | 68 | 2026-12-23 | **🔥 Balni 내비 v6.6.1 — RemoteViews 추출 핫픽스** (v6.6 실기기: `수신: 네이버 · EXTRA 17자 / RV 0줄 · 파싱 FAIL (패턴 미일치)` — 네이버지도 차량 알림 카드(`58m / 경인교육대학교 / 6.8km · 오후 4:05 · 20분 / 안내종료`)를 못 읽음): ① **`RemoteViewsTextExtractor` 다층 추출** — 3뷰(`bigContentView`·`contentView`·`headsUpContentView`, 중복 제거) + **Layer 1 `mActions` 리플렉션**(인플레이션 없음 — `ReflectionAction` 의 `methodName`·`value`·`viewId`·`type`, `setText`→글자 · `setContentDescription`→힌트 · `setImageResource`→`packageContext.resources.getResourceEntryName(resId)` 로 리소스 이름을 방향 힌트(`ic_navi_turn_left`→`left`), `ViewGroupAction.mNestedViews` 중첩 RemoteViews 추적, 숨김 API 차단 시 `Throwable` 잡아 `reflectError` 에 클래스 이름만) + **Layer 2 `apply()` 폴백**(Layer 1 글자 0일 때만 `createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY)` 컨텍스트로 `apply()` · 실패 시 앱 컨텍스트 재시도 · `applyError` 기록). ② **추가 폴백 글자** — `Notification.EXTRA_TEXT_LINES`(CharSequence[]) · `EXTRA_SUMMARY_TEXT` 를 리스너가 읽어 파서·도착 판정에 전달. ③ **확장 1줄 진단** — `수신: 네이버 · EX17/RV0 · cv1/bcv1/hv0 · mAct=9 · txb · FAIL(패턴미일치) · err=SecurityException` (앱 · EXTRA 글자수/RV 줄수 · cv/bcv/hv · mActions 수(-1=막힘) · EXTRA키 축약 `t x b l s u` · OK/FAIL/도착문구 · err). ④ **비내비 알림 가드** — 지원 패키지가 아니거나(`android` 시스템 `다른 앱 위에 표시 중` 등) `isOngoing=false` 이면서 파싱 실패인 알림은 유효한 내비 상태·진단을 덮어쓰지 않음(`MirrorNavPolicy.shouldIgnoreNonNav`/`shouldRecordFailDiagnostic` · 진행 중 + 유효한 진행 중 내비 알림 없음일 때만 FAIL 진단 기록). ⑤ **파서** — 실기기 2차 페이로드(`58m / 경인교육대학교 / 6.8km · 오후 4:05 · 20분 / 안내종료`) → `distanceM=58 · roadName=경인교육대학교 · etaText=도착 16:05 · remainText=남은 20분 · 6.8km · mode=driving · source=naver`, 힌트 `_l`/`_r` 리소스 관례 추가. `versionCode 68 / versionName "6.6.1"`(phone·glasses). 테스트 **1,441건 0 fail**(shared 140 · glasses 326 · phone 975, 신규 +11 `V661RemoteViewsFixTest`; 옛 버전 단언 10파일 68/6.6.1 갱신 · `V66MirrorFixesTest` 진단 형식 갱신). **OFF(기본) 100% 격리 · v6.4.2 BT SPP/UUID/trust · v6.6 activeNotifications/6시간 상한/자동 시작/acceptLoop 스레드 불변. 서명 인증서 SHA-256 `e1044484…` 동일.** | 실기기 미확인(Android 숨김 API `mActions` 리플렉션 허용 여부 — 막히면 진단에 `mAct=-1 · err=…` 로 즉시 표시 · 패키지 컨텍스트 `apply()` 성공 여부 · 실제 안경 SPP 연동 HUD 렌더). |
| v6.6 | 67 | 2026-12-23 | **🚀 Balni 내비 v6.6 — 순정 내비 알림 연동 실기기 4건 수정(미러링·속도 개선)** (v6.5 실기기 제보 — 네이버지도 차량 알림이 `RemoteViews` 커스텀 레이아웃이라 v6.5 에선 `폰 대기 중` 그대로 · 정차 90초 뒤 해제 · 재연결 지연): ① **`activeNotifications` 즉시 스캔** — `HudNotificationListenerService.onListenerConnected()` · `onServiceConnected()`(스트리밍 서비스 바인딩 완료 후) · 연동 ON 전환(MainActivity 스위치/권한 허용) · 안경 재연결(`HudStreamingService.acceptLoop`) 때 `scanActiveMirrorNotifications()` 로 이미 떠 있는 진행 중 내비 알림을 오래된 것부터 처리(최신이 마지막). 같은 프로세스 `requestActiveScan()` 요청. ② **90초 stale 자동 해제 제거** — `MirrorNavPolicy.MIRROR_STALE_MS` 90초 → **6시간(21_600_000ms) 안전 상한**만 남기고, 연동 상태는 `onNotificationRemoved` 가 같은 패키지의 **진행 중 내비 알림이 더 없다**고 확인(`hasOtherActiveNavNotification` — 남은 알림을 실제 파싱해 판별)하거나 사용자가 연동 OFF 할 때만 해제. 정차·신호 대기 중 `폰 대기 중`으로 떨어지던 원인 제거. ③ **`RemoteViews` 텍스트 추출 + 네이버 차량 알림 파싱 + 1줄 진단** — 신규 `RemoteViewsTextExtractor`(`bigContentView`/`contentView` `apply` + 전 트리 try/catch, `TextView` 글자 + `ImageView` `contentDescription`/리소스 이름 힌트, null·실패 시 빈 결과). `ExternalNavNotificationParser.parse(..., remoteViewsTexts, iconHint)` — 네이버 스크린샷 페이로드(`69m` / `경인교육대학교` / `6.8km · 오후 3:10 · 19분`) → `distanceM=69`, `roadName=경인교육대학교`, `etaText=도착 15:10`(`오후 3:10` 24시간 변환), `remainText=남은 19분 · 6.8km`, `mode=driving`, 방향은 글자에 없으면 아이콘 힌트에서(`parseManeuverFromHint`). 거리·시각·방향·남은 시간 중 하나라도 있는 내비 알림일 때만 `~로` 접미사 없는 지명(`parseLandmarkName`)을 도로명으로 사용(일반 알림 오탐 방지). `AutoExitOnArrivalPolicy.isArrivalText` 는 `안내종료`/`안내 종료` **버튼 라벨 단독을 도착으로 보지 않음**(`isActionButtonLabel`, 문장 속 버튼 라벨 제거 후 `안내를 종료`·`안내 종료합니다`·`목적지 도착` 같은 실제 문장만 도착). 설정 카드에 `mirrorNavDiagText` 1줄 진단(`수신: 네이버 · EXTRA 0자 / RV 4줄 · 파싱 OK (차량)` / `파싱 FAIL (패턴 미일치)` — 원문·개인정보 없음) + `mirrorNavAutoStartText`. ④ **스트리밍 자동 시작 + `acceptLoop` 스레드 분리** — 연동 ON 이고 지원 내비 알림이 오면 `HudStreamingService` 가 안 떠 있을 때 `ACTION_START_MIRROR_SERVER` 로 `ContextCompat.startForegroundService` 시도(`ForegroundServiceStartNotAllowedException` 등 try/catch · 차단 시 설정 카드에 배터리 최적화 예외 안내) → **순정 내비 + 안경 앱 2개만** 켜 두면 동작. `HudStreamingService.runClientReader` 는 `client-reader-…` **전용 데몬 스레드**(`isDaemon=true`)로 `hello_ack`·`resendCachedState`·읽기를 옮겨 `acceptLoop` 가 즉시 다음 연결을 받음(좀비 소켓이 재연결을 막던 문제). `sendToClient` 실패 시 `dropDeadWriter` 로 `clients`·`clientSessions` 정리. ⑤ **안경 텍스트 폴백** — 연동 HUD 가운데에서 방향 아이콘을 못 읽으면(maneuver 빈 값) 직진 화살표로 지어내지 않고 거리 숫자만 텍스트로 + `(아이콘 미감지)`(`HudRenderPolicy.mirrorTextOnlyFallback`). ⑥ **OFF(기본) 100% 격리** — 리스너 `handleMirrorNotification`·`scanActiveMirrorNotifications`·`ensureStreamingServiceStarted` 모두 `MirrorNavSetting.loadCached(this)` 첫 줄 가드 → OFF 면 스캔 0·자동 시작 0·음소거 0·`mirrorMode=false` v6.4.2 자체 내비 그대로. v6.4.2 BT SPP(전용 UUID `e7a1c4f0…`·3초 `hello_ack`·`SppLinkPolicy.trust`·`clients.size` 배지) 불변. 테스트 **1,430건 0 fail**(shared 140 · glasses 326 · phone 964, 신규 +13: phone `V66MirrorFixesTest` 10 · `AutoExitOnArrivalPolicyTest` v6.6 버튼 라벨 1 · glasses `V66GlassesTest` 2; 옛 테스트 9파일 v6.6 기준 갱신). **서명 인증서 SHA-256 `e1044484…` 동일.** | 실기기 미확인(네이버지도 차량 `RemoteViews` 의 우측 좌회전 아이콘 contentDescription/리소스 이름 노출 여부 — 없으면 텍스트 폴백 · Android 12+/14+ 백그라운드에서 `startForegroundService` 허용 여부(배터리 최적화 예외 필요할 수 있음) · 실제 안경 SPP 연동 HUD 렌더링). |
| v6.5 | 66 | 2026-12-23 | **🚀 Balni 내비 v6.5 — 순정 내비 알림 연동(미러/브릿지 모드) 복원** (`backup/v5.7-mirror-nav` 의 v5.4~v5.7 기능을 v6.4.2 실기기 검증 Bluetooth SPP 위에 복원): ① **순정 내비 알림 연동 ON/OFF(기본 OFF)** — ON 이면 네이버지도(`com.nhn.android.nmap`)·티맵(`com.skt.tmap.ku`)·카카오내비(`com.locnall.KimGiSa`)·카카오맵(`net.daum.android.map`)의 진행 중 알림을 **앱 선택 없이 자동 감지**(`HudNotificationListenerService` 기존 단일 리스너 확장 — 서비스 중복 등록 없음, `ExternalNavNotificationParser` → `MirrorNavPolicy.overlay` → `StateMessage.mirrorMode=true`) → v6.4.2 SPP 경로(전용 UUID `e7a1c4f0…`·3초 `hello_ack` 핸드셰이크·`SppLinkPolicy.trust`·`clients.size` 배지) 그대로 → 안경 단색 `#00FF66` 3분할 연동 HUD(상단 단속/공사 칩+배터리%, 가운데 직진 시 60% 비움·회전 300m 이내 4칸 보조 차선·분기 박스, 하단 3분할: 속도+제한속도 / 화살표·거리·도로명·출처(대중교통 요약) / ETA·남은 시간·나침반 또는 Heading-Up 미니맵). ② **자동 음소거** — ON 이면 `MirrorNavPolicy.muteSelfVoiceInMirrorMode` 로 서비스·Activity 자체 TTS·과속/카메라 경고음·`BluetoothAudioRouter`·`SpeedAlertChime`·`TmapWarningChime`·음성인식 SCO(`VoiceNavigator`·`VoiceFieldReporter`) 양보(음성 중복 0). ③ **자동 해제** — 알림 제거 시 같은 앱의 진행 중 알림이 없으면 해제, 90초(`MIRROR_STALE_MS`) stale 이면 `mirrorNavActive=false`. ④ **설정 UI** — 세부 설정 맨 위 `순정 내비 알림 연동` 카드: `순정 내비 알림 연동 ON/OFF`(기본 OFF)·`보조 차선 힌트 ON/OFF`(기본 ON)·`연동 모드 미니맵 ON/OFF`(기본 ON)·`연동 모드 분기 박스 ON/OFF`(기본 ON) + 알림 접근 권한 상태·`설정으로 이동` 버튼(미허용 시 안내 다이얼로그 → 설정 화면, 돌아오면 자동 ON) + 지원 앱 라벨(네이버지도 · 티맵 · 카카오내비 · 카카오맵). Manifest `<queries>` 4개 패키지 복원(딥링크 스킴·원스톱 자동 실행·기본 앱 칩은 넣지 않음). ⑤ **OFF(기본)는 v6.4.2 와 100% 동일** — 리스너 분기 잠김·`mirrorNavActive=false`·`mirrorMode=false`·자체 내비 그대로. 테스트 **1,417건 0 fail**(shared 140 · glasses 324 · phone 953, 신규 +17: phone `V65MirrorNavTest` 12 · glasses `V65GlassesTest` 5 — 티맵/네이버/카카오 차량·대중교통·도보 파싱, 음소거, 토글 ON/OFF, 90초 stale, 설정 UI, v6.4.2 SPP 회귀 확인; v5.8 삭제 단언 5파일과 버전 단언 8파일 갱신). **서명 인증서 SHA-256 `e1044484…` 동일.** | 실기기 미확인(네이버지도·티맵·카카오내비·카카오맵 실제 진행 중 알림 문구 파싱·실제 안경 SPP 연동 HUD 렌더링·연동 ON 시 순정 앱 음성과 중복 0 체감). |
| v6.4.2 | 65 | 2026-12-23 | **🩹 Balni 내비 v6.4.2 전용 BT UUID·연결 신뢰·보행자 음성 반복 수정** (v6.4.1 실기기 제보 — 폰 `안경 대기 (0대)` · 안경 `서버 미응답` · `"전방 보행자 주의구간입니다."` 무한 반복): ① **전용 BT SPP UUID 신설** — shared `ProtocolConstants.BALNI_NAV_UUID = e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101`(+ 구버전 호환 `LEGACY_SPP_UUID = 00001101…`). 폰 `HudStreamingService` 는 전용 UUID 서버(secure→insecure)를 **반드시** 열고 구버전 공용 00001101 서버를 병렬로 연다. accept/거부 카운터(`sppAcceptCount`·`sppRejectCount`·`sppLastRejectReason`)를 기록해 `glassesLinkLabel()` 0대 줄에 **`안경전송 0대 · 안경 미연결 · 서버 OK(전용UUID) · 수락0/거부0`**(거부 시 `· 거부:MAC불일치`) 노출. ② **안경 연결 순서** — `BluetoothClient` 가 **전용UUID secure → 전용UUID insecure → 공용UUID secure → 공용UUID insecure → channel 1 fallback** 순서로 시도, 모든 시도는 3초 핸드셰이크(`hello_ack` 등 유효 JSON 1줄) 통과 시에만 `btConnected=true`, 무응답이면 즉시 close 후 다음으로. `getBondedDevices()` 는 이름에 Rokid/로키드가 든 기기를 건너뛰고 폰(`majorDeviceClass 0x200`)을 먼저 시도하며 기기별 실패 이유를 로그로 남긴다(`SppLinkPolicy.orderBondedDevices`). 안경 `BtStandbyService` 도 전용+공용 UUID 병렬 대기. ③ **신뢰 판정 완화** — `isTrustedGlassesClient` → `SppLinkPolicy.trust`: 본드된 기기 중 ① 저장 MAC 일치 **OR** ② 이름에 Rokid/로키드/Glasses 포함이면 허용하고 새 MAC 저장. 거부 시 카운터·사유 기록(`미본딩`/`주소없음`/`MAC불일치`). ④ **`"전방 보행자 주의구간입니다."` 반복 수정** — `RoadSignAlertPolicy.Tracker` 가 features 목록에서 잠깐 빠지면 announced 키를 지우던 것을 고쳐 같은 Feature ID 는 표지에서 600m 넘게 멀어질 때까지 유지(Overpass 재조회·GPS 흔들림 반복 차단), 같은 종류(`PEDESTRIAN` 등) **60초 또는 150m 이동 쿨다운**, 같은 종류 **100m 이내 근접 표지 억제**, **정차(<1.0m/s·3.6km/h) 중 새 안내 차단**(`updateRoadSignState` 가 GPS 속도 전달, 속도 미상이면 보호 끔). 테스트 **1,400건 0 fail**(shared 140 · glasses 319 · phone 941, 신규 +16: `V642PoliciesTest` 5 · `V642GlassesTest` 4 · `V642FixesTest` 7; 옛 버전 단언 7파일 65/6.4.2 갱신, `V57GlassesTest` UUID 단언 갱신, `RoadSignAlertPolicyV39Test` 재발화 단언 → v6.4.2 쿨다운 정책으로 갱신) · 안경 480×640·320×480 겹침 0px 재확인 · 예상화면 `downloads/balni_v6_4_2/`. **서명 인증서 SHA-256 `e1044484…` 동일.** | 실기기·실블루투스 미확인(전용 UUID 로 안경↔폰 SPP 연결·`수락/거부` 카운터 실제 값·이름 기반 허용·보행자 안내 반복 감소 체감). |
| v6.4.1 | 64 | 2026-12-23 | **🩹 Balni 내비 v6.4.1 BT 핸드셰이크 핫픽스** (실기기 스크린샷 제보 기반): ① **안경↔폰 SPP 핸드셰이크** — 안경 `BluetoothClient` 가 `connect()` 성공만으로 `btConnected=true` 하지 않고 리더 스레드 큐(시간 제한 poll)에서 **3초 안에 폰의 유효 JSON 1줄**(`BtHandshakePolicy.acceptsLine` — `hello_ack`·`state`·`settings`·`route` 등, Unknown·안경→폰 방향 거절)을 받아야 연결 확정. 미응답 소켓은 즉시 `close()` 후 다음 방법(secure→insecure→channel 1)/기기 재시도. 폰 `acceptLoop` 는 연결 등록 직후 `hello_ack` 1줄 즉시 전송, `version_info` 수신 시에도 즉시 응답(`ProtocolCodec` 에 `hello_ack` 타입·`HelloAck` 모델 추가). 안경 HUD 4상태 — `서버 미응답` / `BT 미응답` 배지 추가(`HudLinkStatusPolicy`·`HudState.btHandshakeFailed`). ② **거짓 `🔗 ROKID 연결됨` 수정** — `StreamingControlPolicy` 가 실제 안경 소켓 수(`clients.size`)를 받아 0대면 `⏳ 안경 대기 (0대)`(주황), 1대 이상만 초록 `🔗 안경 연결됨 (N대)`. 폰 메인 하단에 항상 보이는 `linkStageText`(**`안경전송 N대 · 연결 단계`**) 추가(2초 틱·연결 변경 시 갱신). ③ **모의주행 안경 전송 완전 동기화** — `sendDemoStep`/`sendDemoStepsList` 가 `cachedStepMsg`·`cachedStepsListMsg`·`guideSeq++`·`lastStepSentAtMs`/`lastStepInstrLen` 갱신, `demoStateMessage` 에 `guideActive=true`·`guideSeq`, `startDemoPlayer` 에서 `broadcastState(force=true)`, 종료 시 `guideActive=false` 상태 전송. ④ **실내 창가 출발 지원** — GPS fix 가 아직 전무(`0,0`)일 때만 `NETWORK_PROVIDER` 최근 위치 1건을 출발·경로 계산용으로 허용(`NetworkDepartureFallbackPolicy`: 정확도 ≤3km·10분 이내·국내·GPS fix 후 금지). v5.9 원칙 유지 — GPS fix 수신 즉시 GPS 전용 전환, 주행 중 기지국·Wi-Fi 위치 차단. 표시 `실내/기지국`(`gpsQuality="network"` · 폰 `📍 실내/기지국 기준` · 안경 `실내/기지국`). ⑤ **스크린샷 UI 결함 2건** — `Balni 내비` 타이틀 어두운 반투명 라운드 배지(`bg_header_title`), 이동수단 4칩 `button=@null`·12sp·singleLine·ellipsize·좌우 패딩 4dp 로 `대중교통`/`자전거` 1줄 정렬. ⑥ **피드백 기본 비공개 저장소** — `FeedbackSettings.DEFAULT_FEEDBACK_REPO = ssil247-boop/balni-navi-feedback`(저장소 칸이 비면 기본값 사용·힌트 표시, 토큰은 1회 입력·하드코딩 0·`private==true` 검증 유지). 테스트 **1,384건 0 fail**(shared 135 · glasses 315 · phone 934, 신규 +11: `V641PoliciesTest` 4 · `V641GlassesTest` 2 · `V641FixesTest` 5; 옛 버전 단언 7파일 64/6.4.1 갱신, `V45StreamingNavFlowTest`·`V52E2ESimulationTest` 신규 라벨 갱신, `V59FixesTest` NETWORK 1회 폴백 허용으로 갱신) · 예상화면 `downloads/balni_v6_4_1/`. **서명 인증서 SHA-256 `e1044484…` 동일.** | 실기기·실블루투스 미확인(안경 핸드셰이크 실동작·`서버 미응답` 표시·모의주행 안경 표시·실내 발 출발·`실내/기지국` 표시·UI 체감). **비공개 저장소 `ssil247-boop/balni-navi-feedback` 은 아직 미생성**(발니님이 직접 생성 필요 — 생성 전까지 업로드는 private 확인 실패로 로컬 보관만). |
| v6.4 | 63 | 2026-12-23 | **🚀 Balni 내비 v6.4 — 최우선 4건(안경 "안전운전 대기중" 근본 수정 · 경인고속도로 맵매칭 · 음성 제보 자동 일괄 업로드 · 도착/종료 자동 종료)**: ① [최우선] **안경 작동·BT 연결 완결** — 폰 앱 시작 자동 연결 판정(`hasPaired`)이 읽는 `rokid_glasses/glasses_address` 를 저장하는 코드가 없어(v5.5~v6.3) 자동 연결이 항상 '페어링 없음'으로 건너뛰던 결함 수정(안경 연결 수락 시 주소 저장 + 본드된 Rokid/로키드 안경 이름으로도 판정). 안경 HUD 3상태 분리(`연결 안 됨` / `폰 대기 중` / `경로 수신 대기` — `HudLinkStatusPolicy`), 하단 상태줄 왼쪽 56×14px BT 배지(`BT 연결`/`BT 끊김`, 480×640·320×480 겹침 0px), resync 5회 뒤 영구 포기 → 15초 간격 계속 재시도 + guideSeq 변경 시 재무장, 폰 `sendRoute`/`sendStep` 예외·0대 전송 시 1.5초 간격 재시도 큐(최대 5회), `onRouteCalculated` 항목별 실패 격리+상태 즉시 전송, `sendHudAction` 불필요한 사용자음성 표시 제거, 폰 진단 문자열(`안경 미연결`/`연결됨·대기`/`연결됨·경로 계산 중`/`경로 전송 완료 Npt · 안내 M자 · resync N회`). ② **GPS·맵매칭 고도화** — `HighwayMatchPolicy`: 진입 램프(`motorway_link`) 이력 180초 · 12초 연속 속도(≥80km/h, 70+ 부분) · 표준노드링크 `rd_rank_h=101` · 정확도 ≤25m · 표고 ≥10m · 방위 정합(≤30°) 점수 합성(진입 ≥0.60, 유지 ≥0.30, 저속 <40km/h 3틱 해제 히스테리시스), 상태메시지·제한속도 계산 2곳에 배선 — 경인고속도로 진입 시 평행 국도(경인로) 오인식 보정. ③ **안경 원터치 음성 제보 → 내비 종료 시 자동 일괄 업로드** — SpeechRecognizer 가 원시 PCM(`onBufferReceived`)을 주지 않는 기기용 `AudioRecord` 16kHz mono 직접 녹음 폴백(700ms 뒤, `DirectPcmRecorder`), 주행 중에는 `filesDir/fieldreports/` 로컬 저장만(즉시 업로드 제거), 내비 종료(도착·취소·중지) 시 `WorkManager`(`work-runtime-ktx 2.10.5`, Connected 제약·KEEP·지수 백오프 30초)가 `feedback_*.json(+.m4a)` 를 오래된 것부터 비공개 GitHub `feedback/` 로 일괄 업로드(`private==true` 확인, 성공 시 로컬 삭제·실패 시 보존·재시도, 토큰 하드코딩 0). ④ **도착/종료 시 안경·폰 자동 종료** — 도착 요약 화면 유지(도보 30초·차량 4초) 후 또는 취소·중지(`announce=true`) 시 피드백 업로드 예약 → 안경 `autoExitNow`(`finishFromAutoExit`) → BT 세션·FGS(`stopSelf`) 정리 → 폰 `finishAndRemoveTask`. 설정 `도착/종료 시 자동 종료 ON/OFF`(기본 ON, 기존 키 재사용). 테스트 **1,373건 0 fail**(shared 131 · glasses 313 · phone 929, 신규 +10: `V64PoliciesTest` 3 · `V64GlassesTest` 3 · `V64FixesTest` 4; v6.3에서 갱신 누락돼 실패하던 옛 버전 단언 5파일 63/6.4로 갱신, `V56UiWiringTest` 라벨 단언 갱신) · 예상화면 `downloads/balni_v6_4/`. **서명 인증서 SHA-256 `e1044484…` 동일.** | 실기기·실주행·실블루투스·실API 미확인(안경 자동 연결·3상태 표시, 경인고속도로 실주행 맵매칭 체감, AudioRecord 동시 녹음 동작, WorkManager GitHub 업로드 실통신, 자동 종료 체감). 동시 녹음은 기기 오디오 동시 캡처 정책에 따라 인식이 무음이 될 수 있음(폴백). |
| v6.3 | 62 | 2026-12-23 | **🚀 Balni 내비 v6.3 — 사용자 지시 1~11 + v6.2 재검토 12건**: ① 하이브리드 지도 경량 결합 — 표준노드링크/교통링크 경량 인덱스(`FileHybridRoadIndex`, 기기 파일 `hybrid_node_index.csv`)로 공식 `max_spd`·`rest_h/rest_w` 보강, 브이월드 타일 오프라인 저장 금지(`vworldTileCachingAllowed=false`), 정밀도로지도는 인터페이스·정책까지 ② 도착 완료 화면 리디자인 — 녹색 원형 체크 → `도착했습니다` → 목적지명 → 모드별 요약(`12분 · 664m · 851걸음 · 34kcal`, 차량 시간·거리·연비) → 친환경 한 줄(도보·자전거·대중교통 전용, CO₂ 170g/km 기준) ③ 도보·지하철 실측 5+2 — 도보 전용 도착 게이트(직선 25m·경로끝 70m·걷는 중 ≤2.0m/s) · 역 목적지 30m · 내릴 역 하차 30m/45초 확인 + 재탑승 복귀 · 15m 초과 급점프 방위 평활 1/6·22m 초과 1/10 · 도착 화면 도보 30초 유지 · 걸음/거리 25% 불일치 보정 ④ 안경 밝기 주야간 자동 커브(`HudBrightnessPolicy` 일출·일몰 계산·터널·주변광 `TYPE_LIGHT`·강도 0.5~1.5·수동 고정) ⑤ 주변 목적지 단계별 반경(`1km→3km→전국`, 차량·EV `3km→10km→전국`, 고유 지명 바로 전국·가까운 순·거리 표기) ⑥ `"안전운전 대기중"` 오류 대책 — State 에 `guideSeq`·`guideActive`, 안경은 길안내 중 경로/문구 누락 시 3초 간격·최대 5회 `resync`, 폰은 그 안경에만 경로·스텝목록·현재안내·요약 재전송, 재연결 시 먼저 등록 후 재전송, 재전송 항목별 실패 격리, 끊긴 연결 `clientSessions` 동기 제거, route/step 수신 시각·waypoints 수·instruction 길이·BT 상태 진단 로그·피드백 JSON `[bt]` 꼬리 ⑦ 장소 선택 → `도착`/`모의주행` 2지선다 → 4지선다 → `길안내` 버튼 + `"길안내를 시작하겠습니다."` TTS ⑧ BT SPP 연결·유지·재연결 완결성 점검(위 항목 + 재연결 복원 캐시 항목별 처리) ⑨ 지하철 탑승 HUD — 실시간 도착 `3:30`/미지원 `예상`, 남은 역 줄(●○), 내릴 역 직전 `내리세요` 배너+0.9초 테두리 깜빡임, 환승 호선·첫 열차, 타는 문·출구는 API 제공 역만, BT 끊김 시 `예상`, 글자 보통/크게·음성 ON/OFF ⑩ 카페 벤치마킹 5건 — 안내 중 `들렀다 가기`(3km→10km→전국), 도착 예정 시간 `ACTION_SEND` 공유, 폰 내장 TTS 목소리·속도·높낮이, 앱 내 문제 보고(비공개 `feedback/`), 폴더블 대응 정책(부분) ⑪ 안경 앱 실행 시 폰 앱 깨우기(`wake_phone` → FGS 유지 + BAL 허용 시 전경, 아니면 고우선 알림) + 원터치 음성 대화(`VoiceDialogPolicy`: 목적지 검색 → 목적지인 ○○○ → 도착 → 차량/도보/대중교통/자전거 → 안내시작). 재검토 12건: N-P0-01 도보 정지 기준 회귀 · N-P0-02 정확도>15m 오프도로 반감 하한 · N-P1-01 `phoneTtsActive` 실제 TTS 준비 상태 연동 · N-P1-02 `OwnAudioModeGuard` 중복 acquire 누수(3모듈 가드) · 일시정지 UI·복원 배선 · N-P2-01 차임 로딩 3회 재시도 · N-P2-02 과속 경고음 토글 UI · N-P2-03 피드백 인코딩 배경 실행+5초 상한 · N-P2-06 기차 `boardingName` 오타 · N-P2-08 안경 미니맵 `© OSM` 표기. `versionCode 62 / versionName "6.3"` · JVM 단위·정적 테스트 **1,363건 0 fail**(shared 128 · glasses 310 · phone 925, 신규 +18: `V63PoliciesTest` 6 · `V63GlassesTest` 4 · `V63FixesTest` 8) · 예상화면 `downloads/balni_v6_3/`. **기존 서명키(`e1044484…`) 그대로.** 실기기·실주행·실API·실블루투스 미확인. | 실기기·실주행·실블루투스·실API 미확인(안경 실기기 resync 동작, 도보/지하철 체감, 밝기 커브 체감, TTS 음색·속도, GitHub 문제 보고 업로드, 폴더블·BAL 동작). 정밀도로지도·표준노드링크 실데이터 탑재, 폴더블 2단 레이아웃, N-P2-04/05/07, 외국인·배낭여행 감사 P0/P1 대부분은 보류. |
| v6.2 | 61 | 2026-12-22 | **🚀 Balni 내비 v6.2 — 사용자 지시 1~7 + v6.1 전국 감사 백로그**: ① 음성 무음·경고음 해결 — `OwnAudioModeGuard`(자체 SCO/통화 모드 래치 방지) · 잔류 `MirrorNavSetting` 양보 제거(`mirrorAudioYielded()=false`) · 진단 로그(`diagnosticsLine`/`ttsGateReason`) · 과속 경고음은 음성 안내 토글과 분리된 별도 채널(`PREF_OVERSPEED_CHIME_ENABLED`) ② 교차로 AR 화살표 조기 — `TURN_LEAD_SEC 4.5→7.0`, 범위 `80~220m`, 0.5초 전방 예측(`predictedDistM`) · 원거리 직진은 그대로 숨김 ③ 원터치 음성 피드백 — `VoiceFeedbackPolicy`/`VoiceFeedbackUploader`/`M4aAudioEncoder`: m4a+JSON 로컬 보관 → ⚙️ 설정의 **비공개** GitHub `feedback/` 자동 업로드(공개 저장소 거부·토큰 하드코딩 없음·마스킹 보기/복사) ④ 출발 ~14,000km 버그 — `(0,0)`·NaN·국외 좌표·첫 fix 80m 거부(`GpsFixFilter`·`SensorFusionKalman`·서비스), 거리 `--` 가드 ⑤ 안경 배터리 16px 상단 우측 승격(`tripleBatteryRect`, 480×640 0px 겹침, 미수신·5분 오래됨 `--%`) + 폰 배터리(`pbat`) 표시 ⑥ 도착 게이트 8m·12m·정지 1.2m/s·1.5초 유지·정확도 가중·오프도로 반경 · GPS 정밀화(500ms/2Hz 요청, `maxUpdateDelay 0`, `waitForAccurateLocation=false`, GNSS 위성수·CN0 보조, 속도/방위 정확도 가중) ⑦ `1-A 실크 딩동` 오리지널 WAV(`res/raw/speed_alert_silk.wav`) SoundPool 재생(실패 시에만 ToneGenerator) v6.1 감사 백로그: KTX 300km/h(`MAX_SPEED_MPS 100`), 180초+ 공백 재획득, 페리 이탈 보류, 헤어핀 누적 방위 검출, 학교구역 20 제한·이름별 키·래치, 신호전용 카메라 구분·`directionCode` 필터·허용 마진, `KR:zone30`·`forward/backward`·시간조건·주차장 통로 페널티, 버스 번호 `11-1`≠`111`/`N26`≠`26`, `EXPRESSBUS`/`TRAIN`(기차 아이콘·KTX 표기), `24:10`→`00:10`, 기차 출발시각 지어내기 제거, 대중교통 요약 16개, `StepsListWindowPolicy`(150스텝 창·25스텝 경계 재전송), `GnssQualityMonitor`, `SessionStateStore`/START_STICKY·일시정지·이어하기, 안경 onStop 5분 유예·더블탭 종료 확인·폰 TTS 이중 발화 방지(`ptts`)·실시간 도착 우선 배너. `versionCode 61 / versionName "6.2"` · JVM 단위·정적 테스트 **1,345건 0 fail**(shared 122 · glasses 306 · phone 917, 신규 +26: `V62PoliciesTest` 4 · `V62GlassesTest` 5 · `V62FixesTest` 17) · 예상화면 `downloads/balni_v6_2/`. **기존 서명키(`debug.keystore`, `e1044484…`) 그대로.** 실기기·실주행·실API 미확인. | 실기기·실주행·실API·실블루투스 미확인(음성·차임 재생, SCO/A2DP 라우팅, GPS 체감, GitHub 업로드, 음성 인식률, 킥스타트/안경 표시). 음성 피드백 m4a 는 `RecognitionListener.onBufferReceived` PCM 이 제공되는 엔진에서만 생성(없으면 JSON+STT 만 저장). |
| v6.1 | 60 | 2026-12-21 | 🚀 Balni 내비 v6.1 — v6.0 회귀 시뮬레이션 신규 결함 20건 수정 (N-01~N-20, P1 5 · P2 13 · P3 2)**: ① 도착 게이트 3차 보강 — 속도 미상(-1f)은 위치 변화 ≤2m 만 정지(`N-01`), 직전 유효 fix 대비 `속도×dt+정확도` 초과 GPS 점프 틱 거부(`N-02`) ② 표시용 `stateManeuver`(탄력 게이트)와 차선 강조용 `rawManeuver`(프로토콜 `mvR`) 분리 — 50km/h·80m 좌회전에서 차선 강조 `'L'`·요약 라벨 유지(`N-03`) ③ H1-04 구간단속 길이 추정에 `directionCode` 일치 종점 우선(없으면 unknown — 반대방향 56.5% 오추정 제거, `N-04`) ④ 주차장 가드 2단 규칙 — 실내 유지 중에만 70m·속도 무관, 신규 진입은 ≤6m/s 또는 정확도>25m, 태그 없는 parking 은 surface 추정(`N-05`) ⑤ 제한속도 하향 코치를 경계까지 남은 거리 150m(중심 151~300m)로 수정(`N-06`), TTS 게이트 `priority=true` 배선(`N-07`), `autoExitNow`·카운트다운 force 전송(`N-08`), `stopNavigation` 시 경로·스텝 캐시 3종 초기화(`N-09`) ⑥ `encodeState` turnLat/turnLng NaN/Inf 가드 및 Route/Summary NaN 방어(`N-10`), TMAP traffic 범위 경계 과확장 수정(`N-11`), 지하철 `updnLine` 빈 값 오매칭 제거(`N-12`), RouteSnapper 동점 tie-break 진행 우선(`N-13`) ⑦ 1초 급점프 한도 신고속도·정확도 기반(`N-14`), `elapsedRealtimeNanos==0` 단조 시계(elapsedRealtime) 폴백+시간축 혼합 가드(`N-15`) ⑧ 음성 파서 — "좌회전 화살표가 안 보여" 불만문 오교정 차단(`N-16`), "회전 교차로" 정규식 `\s+` 수정(`N-17`), 보호구역 부정어 창 문장 끝까지 확장(`N-19`) ⑨ VoIP 통화(`MODE_IN_COMMUNICATION`) TTS 차단하되 자체 SCO/TTS 라우팅은 구분(`N-18`), BT 끊김 시 `TileManager.clearPending()` 배선(`N-20`). 완결성 점검: `MainActivity` R.id 191개 누락 0 · `OnBackPressedCallback` 유지 · 초기화 순서(V601HotfixTest) 유지. `versionCode 60 / versionName \"6.1\"` · JVM 단위·정적 테스트 **1,319건 0 fail**(shared 118·glasses 301·phone 900, 신규 +30: `V61PoliciesTest` 5·`V61GlassesTest` 5·`V61FixesTest` 20) · 안경 480×640 겹침 0 · 예상화면 `downloads/balni_v6_1/preview_v6_1_phone.png`·`preview_v6_1_glasses.png`. **기존 서명키(`debug.keystore`) 그대로 — 삭제 없이 자동 펌업.** 실기기·실주행·실API 미확인. | 실기기·실주행·실API 미확인(도착 판정 체감, GPS/센서, 안경 단색 표시 가독성, 음성 인식률, VoIP 통화 감지, 실 API 응답). |
| v6.0.1 | 59 | 2026-12-21 | **🚑 Balni 내비 v6.0.1 긴급 핫픽스 — v6.0 앱 시작 즉시 크래시 수정** — `MainActivity.bindViews()` 에서 `etOpinetKey = findViewById(R.id.etOpinetKey)` 가 `setupApiSettingsUi()` → `wireApiKeyRevealAndCopy()` 호출보다 27줄 뒤에 있던 초기화 순서 역전(`UninitializedPropertyAccessException`) 수정. `btnSaveApiKeys` 리스너의 `RouteApiKeys(...)` 에 `opinetKey = etOpinetKey.text.toString()` 추가(저장 시 오피넷 키가 `""` 로 덮이던 데이터 유실 수정). v6.0 기능 변경 없음. `V601HotfixTest` 4건 신규, 전체 1,289건 0 fail. 기존 서명키 그대로 — 삭제 없이 덮어쓰기 설치 | 실기기·실주행 미확인(앱 시작 정상 실행만 성실님 실기기 확인 필요) |
| v6.0 | 58 | 2026-12-21 | **🛠️ Balni 내비 v6.0 — 1~7차 시뮬레이션 전체 펌업 (도착 2중 게이트·5초 강제종료 제거 · 스쿨존/카메라/표시 탄력 게이트 · GPS 정확도 30m·시간축 통일 · 주차장 가드 70m · 화살표 무동사 음성·차선별 교정 · P1 13건 · R7 원칙 · P2 안정화 · 2단계 적응형 UI)**: 사용자 직접 지시("내일 04시05분 전체펌업 진행해")로 진행. ① 도착: 핀+경로끝 2중 조건(`ArrivalGatePolicy`), 일반 15m+감속 2틱·집/회사 60m+정차 2틱, 자체 내비 5초 강제 자동 종료 제거 ② 스쿨존 잔류 해소·카메라 30°/18m(옛 slope 삭제)·`stateManeuver` 탄력 게이트·hasSpeed=false → -1f·서행 이동게이트·GNSS/벽시계 시간축 통일·정확도 30m 통일+첫 fix 게이트·bad fix 원시좌표 ③ 주차장 가드: 덮인 주차장 70m·속도 무관 차단, `갈림길/진입로/진출` 차단 ④ 화살표 음성 무동사 인식(`화살표 안내 좌회전`·`증강현실/SR/AR 화살표 직/좌/우`)·유턴 거부·`1,2차선 좌회전 3,4차선 우회전` 차선별 교정·전각 숫자/NFD 정규화 ⑤ P1: H1-07/H1-04, 터널 공백 v·dt·1.5, 방위 dt 평활, 3분할 축약 배지, CrashRecorder 우선순위·UTF-8, 재연결 캐시 재전송, ODsay 도보 좌표·역 누락, 서울 지하철 상하행/행선지 대조, SPP 본드 기기만·secure 우선, 경유지 자동 소거, 자동 펌업 재시도, 타일 LruCache 40MB, Android 16 Back 콜백 ⑥ R7 원칙(테스트 평문 비번 제거·오피넷 키 마스킹/복사·초록 #00FF66 통일·OSM/CARTO 출처·후원 링크 복원) ⑦ P2: SPP writer 잠금·hud_action 메인 위임·원자적 타일 쓰기·NaN/Inf/Locale.US·통화 중 SCO 보호·TMAP traffic 범위/혼잡도·클립보드 민감 표시·300ms State 스로틀·TTS 게이트·제한속도 하향 코치·GPS 신뢰도 경로선·적응형 AR 프레임·밝기 프로필. **기존 서명키(`debug.keystore`) 그대로 — 삭제 없이 자동 펌업.** `versionCode 58 / versionName "6.0"` · 단위·정적 테스트 **1,285개 통과**(shared 113·glasses 296·phone 876, 신규 +41) · 예상화면 `downloads/balni_v6_0/preview_v6_0_phone.png`·`preview_v6_0_glasses.png`. **실기기·실주행·실API 미확인.** 정식 서명(`debuggable=false`) 전환은 `allowBackup=false` 저장값 보호를 위해 보류. | 실기기·실주행·실API 미확인(도착 판정 체감, GPS/센서, 안경 단색 표시 가독성, 음성 인식률, 실 API 응답). 정식 서명 전환은 allowBackup=false 보호로 v6.0 보류. 일부 P2 항목(State delta 본문, protectedZone 참고 표시 등)은 후속으로 분리 기록 |
| v5.9 | 57 | 2026-12-20 | **🛠️ Balni 내비 v5.9 — 9묶음 + UI 보완 (속도별 탄력 차선·화살표 · 음성 방향 수정 표현 확대 · 폰 탄력 Heading-Up · 지도↔화살표 좌우 일치 · 3분할 우측 지도 위치 · GPS 정밀화+100m 전 도착 안내 · 야외 주차장 완화+회전교차로 · 실시간 교통 · 신호등 지역 자동 전환 · API 패널 hint 잘림)** — ① **속도별 탄력 표시**: 공용 `ElasticDisplayPolicy` — 교차로 AR 전환 `4.5초` 리드(30~160m, 50km/h→62.5m·100km/h→125m), 차선 안내 `8초`(60~350m), 완만 꺾임·차선 유지·합류 `9초`(70~380m). `DriveArArrowPolicy.modeFor/compute`, `NavigationManager.laneTurnsAt`(속도 모르면 도심 기본 50km/h), 안경 `HudRenderPolicy.driveArModeAlignedToManeuver(speedKmh)`·`tripleLaneVisible` 에 적용 — 몇 km 전부터 미리 띄우지 않음 ② **음성 방향 화살표 수정 확대**: `VoiceFieldReportParser` 키워드에 `바꿀것`·`바꿀`·`수정해`·`정정해`·`변경해`·`고칠`·`틀렸어` 추가, 방향에 `좌로`·`우로`·`직행` 추가 — “현위치 방향 화살표 우회전으로 바꿀것”·“안내 화살표 좌회전으로 정정해” 등 인식 ③ **폰 지도 탄력 Heading-Up 회전**: v5.2 북쪽 고정을 폐기하고 `HeadingUpPolicy.elasticMapRotationDeg`(지수 감쇠 τ 380ms·1회 최대 22°)로 진행 방향이 늘 위로 오게 부드럽게 회전, `navMapView.setMapOrientation(회전각)`, 회전각에 맞춰 도는 북쪽 나침반 `navCompass`(activity_main.xml) 추가 ④ **지도 ↔ 화살표 좌우 일치**: osmdroid 마커가 `-지도회전 - 마커회전` 만큼 돌아가는 것을 확인해 마커 회전=`HeadingUpPolicy.markerRotationDegForMap(지도회전)`(=-지도회전) → 화살표가 늘 위(진행 방향)를 가리키고, Heading-Up 회전으로 지도 우측=우회전·좌측=좌회전이 화살표와 일치 ⑤ **3분할 맨 우측 지도 위치 수정**: `HudRenderPolicy.tripleMapRect` 를 좌우 대칭 여백 2px(`TRIPLE_MAP_SIDE_MARGIN`)로 바꿔 오른쪽 구역 중심(412.8px)에 정확히 맞춤(기존 왼쪽 +2·오른쪽 화면끝 -4 비대칭 수정), 전역 `hudOffsetX` 가 우측 미니맵을 화면 밖으로 밀던 문제는 `safeHudOffsetX` 로 3분할에서 -12~+2px 안전 범위 제한 ⑥ **GPS 정밀화 + 100m 전 사전 도착 안내**: Fused `PRIORITY_BALANCED_POWER_ACCURACY`(Wi-Fi·기지국) 요청과 `NETWORK_PROVIDER` 등록·마지막 위치 사용 제거, network 제공자 fix 차단, `GpsFixFilter.MAX_ACCURACY_M` 35m→25m·서비스 35m 상한, 노이즈 `SensorFusionKalman`(가속도 `TYPE_LINEAR_ACCELERATION`/가속도계+자이로 z축, 2D 등속 칼만 + 센서 예측, 정확도 30m 초과 보정 제외) 추가·`startFusionSensors`, `RouteSnapper.snap` 에 진행 방위 어긋남 벌점, `ArrivalSpeechPolicy.PRE_ARRIVAL_DISTANCE_M=100` + `NavigationManager` 세션당 1회 “약 100미터 앞입니다. 곧 목적지에 도착합니다.”(집·회사 전용 문구) ⑦ **주차장·회전교차로**: `IndoorParkingGuard` 에 `parkingCovered` 추가 — OSM `amenity=parking` 의 `parking=surface/노상`(야외 평면)은 차단하지 않고 지하·다층·옥상·covered·건물 내 주차장만 실내로 판정(건물 내 최대 속도 8→6m/s, 야외 주차장에서는 GPS 정확도 저하만으로 차단 안 함). 회전교차로는 TMAP 설명(`회전교차로`·`로터리`·출구번호 71~76)·OSRM(`roundabout/rotary`→`roundabout`)을 `roundabout` maneuver 로 정규화, 안경 미니맵 다음 회전 표시에 이중 고리 추가 ⑧ **실시간 교통 반영**: `TmapClient` `trafficInfo` `"0"`→`"Y"`, LineString `traffic [시작,끝,혼잡도,속도]`(배열/문자열 모두) 파싱 → 세그먼트별 혼잡도 `TrafficInfoPolicy`(0 무·1 원활·2 서행·3 지체·4 정체) → `RouteResult.trafficRanges`/`RouteMessage` 프로토콜 `trfRg` → 안경 `HudState.trafficRanges` 미니맵에 단색 대비 패턴(서행 굵은 헤일로, 지체/정체 어두운 줄무늬) · 폰 지도 혼잡 구간 색 Polyline(주황·진주황·빨강) · TMAP `totalTime`/구간 `time`(없으면 교통 속도로 계산) ETA 반영 · 같은 경로 60초 캐시 `routeCache` 로 무료 API 호출 절약 ⑨ **지자체 공개 신호등 API 자동 전환**: `SignalProviderRouter`(서울 T Data 실시간 ↔ 인천 경찰청 UTIC TOD 계획표 추정 ↔ 그 밖 미개방 `UNSUPPORTED` 숨김) — `TrafficSignalClient.refresh` 지역 전환 시 이전 지역 신호 즉시 폐기(`lastRegion`), 키 없음·교차로 150m 밖·조회 실패 시 `clearLatestForRegion`, `latest()` 도 현재 지역 출처가 아니면 null(잔상 0), 인천 TOD 는 `estimated=true`·`·추정` 표시 유지, 출처 라벨(`서울 T Data 실시간`/`인천 경찰청 TOD 계획표 추정`) 유지 ⑩ **API 패널 hint 잘림**: `settings_panel_api.xml` 11개 키 입력줄에 설명 라벨 `TextView`(#A5D6A7)를 위로 분리하고 EditText hint 를 `값 입력` 으로 축약 — 기존 ID(`et*`·`btnToggle_*`·`btnCopy_*`·`spinnerRoutingProvider`·`etSponsorUrl`)·비밀번호 마스킹·보기/복사·저장 기능 그대로 보존: 자동 펌업 ON/OFF 기본 ON·펌업 비밀번호 게이트(솔트+SHA-256)·API 키 보기/복사·카카오페이 후원 링크·EncryptedSharedPreferences·allowBackup=false·CrashRecorder. `versionCode 57 / versionName "5.9"`, 단위·E2E 테스트 **1244개 통과**(shared 105 · glasses 289 · phone 850, 신규 +33: shared `V59PoliciesTest` 8 · glasses `V59GlassesTest` 6 · phone `V59FixesTest` 16 · `V59E2ESimulationTest` 3 + v5.9 기대값으로 갱신된 기존 테스트) | 실기기 미확인: 실주행 GPS 정확도·센서 퓨전 체감·탄력 회전 부드러움, 안경 단색 교통 패턴 가독성·회전교차로 이중 고리, 음성 인식률, 서울·인천 실제 신호 API 응답, TMAP `traffic` 실응답(키 필요), API 패널 실제 화면 잘림 여부 |
| v5.8 | 56 | 2026-12-20 | **🛠️ Balni 내비 v5.8 — 9개 항목 (ON/OFF 색 구분 · 설정 뒤로가기 · 세부 설정 3분류 · 도보 차량 안내 차단 · AR 60m 임박 전환 · 원터치+음성 AR 방향 수정 · 순정 내비 연동 삭제+백업 · AR 차선 가이드 삭제 · 제한속도 정정 GitHub 자동 반영)** — ① **ON/OFF 색상 구분**: 스위치 `thumbTint/trackTint` 선택자(ON `#00E676`/`#1B5E20`, OFF `#757575`/`#424242`), 이동수단 4칩·세부 설정 라디오 `bg_choice_chip`+`choice_chip_text`(ON 녹색 배경/진한 글자, OFF `#22272D`) ② **하위 설정 뒤로가기**: `SettingsBackNavigator` — 세부 설정·API·펌업·후원 패널에서 시스템 Back/상단 ← → 패널 닫고 ⚙️ 설정 드롭다운(직전 단계) 재열기, 드롭다운 Back → 메인 ③ **세부 설정 3소분류**: `안경 설정` · `지도/안내` · `기타` 로 재정리, 순정 내비 연동 카드 삭제, 기존 설정 ID 63개·저장 키 전부 유지 ④ **도보 모드 차량 전용 안내 차단**: `WalkGuidanceFilter` — 도보(모의주행 포함) StateMessage 에서 단속카메라·구간단속·어린이보호구역 경고·차선(`laneTurns`)·차량 방향(`stateManeuver`)·차량 AR(`driveAr*`)·지하차도/고속도로/구조물·다다음 회전·톨게이트·도로표지판·신호등·자동 확대·주의 배지·도로 알림·도로 등급을 모두 비우고 도보 안내(도보 AR·목적지·남은 거리·모드)만 남김 ⑤ **AR 화살표 임박 전환**: `DriveArArrowPolicy.TURN_ENTRY_RANGE_M` 150m→**60m**(`TURN_IMMINENT_RANGE_M`), 완만한 꺾임·차선 유지·합류는 `LANE_CHANGE_ENTRY_RANGE_M=120m`, 안경 `HudRenderPolicy.TURN_IMMINENT_RANGE_M=60.0` 게이트 — 지도 직진 구간은 직진 화살표 유지. 비교: 미니맵 진행 방향 화살표 방식(`routeBendAheadDeg`+`modeForByMiniMapArrow`)은 70m 앞 경로 꺾임으로 켜지지만 경로 점이 성기면 놓치고 곡선 경로는 120m 전에도 오표시 → 거리 기준 채택 ⑥ **안경 원터치+음성 AR 방향 수정**: `VoiceFieldReportParser.CorrectArDirection`(“좌회전 방향으로 바꿔”·“우회전으로 수정”·“직진으로 정정” 등 + 바꿔/수정/정정/고쳐/변경), `ArDirectionCorrection`(120초·다음 안내 스텝 전환 시 자동 해제) → StateMessage `stateManeuver`·`driveArMode`·`arDirectionOverride`(프로토콜 `arDir`) → 안경이 거리와 무관하게 즉시 그 방향을 그림 ⑦ **순정 내비 연동 삭제 + 백업**: 코드 수정 전 v5.7(`a9dacb5`)을 원격 브랜치·태그 **`backup/v5.7-mirror-nav`** 로 푸시 보존 + `docs/mirror-nav-backup.md` 복원 절차. 활성 UI(세부 설정 연동 카드·메인 순정 내비 바로 열기)·원스톱 분기·오디오 양보 즉시 해제·매니페스트 `<queries>` 4패키지/4스킴·알림 리스너 순정 알림 해석 분기·서비스 연동 오버레이 호출 삭제(일반 알림 미러링 `NotificationListenerService` 유지, 예전 저장값 OFF 마이그레이션, 정책·안경 연동 HUD 코드는 복원용 보존) ⑧ **AR 차선 가이드 삭제**: 안경 `HudView` 에서 사다리꼴 주행 레일·카메라 레일 정렬 제거(`drawDriveArRail` 삭제), 직진/회전/차선변경 화살표 유지, 480×640 겹침 0건 유지 ⑨ **제한속도 정정 → GitHub 자동 적재·펌업 반영**: `RoadReport` 에 방향(8방위 `direction`, 진행 방위에서 계산) 추가·워커 방향 허용 목록·`RoadReportSettings.statusSummary()` 로 솔직한 상태 표출(공유 OFF/중계 미설정 로컬 큐 보관/마지막 전송 결과)·빌드 속성 `balni.relay.url`→`BuildConfig.ROAD_REPORT_RELAY_URL` 공용 기본값(비어 있으면 앱 입력)·`tools/sync_approved_road_reports.py`(gh issue list — `approved` 라벨 제한속도 이슈 검증·중복 제거 → `phone/src/main/assets/approved_speed_limits.json`, self-test)·`tools/prepare_release_data.sh`·앱 `ApprovedSpeedLimitDb`(펌업 자산을 모든 사용자 공용 제한속도로 적용, 내 기기 제보 우선). `versionCode 56 / versionName "5.8"`, 단위·E2E 테스트 **1211개 통과**(shared 97 · glasses 283 · phone 831, 신규 +20: phone `V58FixesTest` 13 · `V58E2ESimulationTest` 3 · glasses `V58GlassesTest` 4 + v5.8 기대값으로 갱신된 기존 테스트) | 안경 실기기 렌더링(레일 삭제 후 체감·타이밍)·음성 인식 인식률은 미확인, 중계 Worker 는 미배포(배포 전까지 로컬 큐 보관 후 사용자에게 상태 표시 — 승인 이슈가 없어 이번 펌업 자산은 빈 entries), 순정 내비 연동은 v5.8 활성 흐름에서 제거(복구는 backup/v5.7-mirror-nav) |
| v5.7 | 55 | 2026-12-19 | **🛠️ Balni 내비 v5.7 — 실주행 오류 12건 수정 + 안경 상시 BT 대기(부팅 자동 시작)** — **새 기능 없이 버그만 수정, v5.6 기능 100% 보존.** ① **제한속도 숫자 오류 5건**: (1-A) OSM `OverpassSpeedLimitClient` 후보에 도로 선분(geometry)을 담아 `chooseBestWay` 가 **지금 위치 기준 선분 거리**로 다시 계산(200m 옛 격자 셀 값 재사용 차단) · (1-B) 꼭짓점(node) 40m 거리 대신 **각 선분 수선거리 최소값 + 선분 방위** (`pointToSegmentDistM`·`nearestOnGeometry`) · (1-C) `SpeedLimitResolver.cameraAheadLimit` 반각 45°→30°, 거리 비례 측방 허용(300m 앞 102m)을 없애고 18m 고정, 호출부는 도로명 비교를 통과한 `best` 카메라 제한속도를 우선 · (1-D) `ExternalNavNotificationParser` 에 `50km/h`·`60km/h`·`시속 50km` 파싱 추가, `LIMIT_UNIT_BEFORE_WORD` 에서 `구간` 제거(`고속도로 100km 구간` 거리 오탐 방지) · (1-E) `RoadClass.AUTO_ONLY_ROAD_NAMES` 에서 `월드컵로` 제거(일반도로 100km/h 오분류 방지). ② **차선 지시 오류 3건**: (2-A) `NavigationManager.laneTurnsAt` 이 `currentStepIndex`(회전 150m 전에 미리 넘어간 스텝) 대신 **`currentGuidanceTurn()?.index`** 스텝을 사용 — 이전 회전 차선이 다음 회전 화살표와 엇갈리던 핵심 버그 수정, 안경 `HudRenderPolicy.tripleLaneSummaryLabel` 도 **강조 후 셀** 기준으로 계산 · (2-B) `TurnLandmarkClient` Overpass `out geom` 으로 geometry 를 받아 **차량 위치 주변 선분 거리 + 진행 방위 정렬**, `turn:lanes:backward` 우선/60° 이상 어긋나면 칸 순서 뒤집기(`TurnPointInfo.lanesForHeading`), `parseTurnLanes` 빈 칸 유지, `pickLanes` valid 항상 true · (2-C) `LaneGuidePolicy.defaultCells` 좌회전을 `L,-,-,-` 1칸으로 완화, 연동 모드(`MirrorNavPolicy`/`MirrorLaneHintClient`/`MirrorJunctionBoxPolicy`)는 차선 수 미확인 시 4칸(`S,S,S,R`·`우회전 3·4차선`)을 지어내지 않고 **`우회전 → 우측 차선` 단순 방향 힌트만** 표시. ③ **같은 안내 반복 4건**: (3-A) `SpeedCameraAdvanceTracker.shouldAnnounce` 20초 쿨다운 → **접근 1회 래치**(`retain`/`reset` 으로만 해제) · (3-B) `StationaryRepeatGuard` 의 `if (!stationary)` 분기 제거 — **속도와 무관하게 같은 키는 30m 이동 전까지 차단**(서행·정체 중 반복 방지) · (3-C) 재탐색 `applyRouteCalculationResult` 에서 직전 `stepVoice` 발화 키를 같은 `(instruction, maneuver)` 스텝에 이관(`StepVoiceCarry`) · (3-D) `CautionZonePolicy.Tracker` keep 기준을 전방 ±80°→**거리 ≤ 700m**, `SchoolZoneTracker` warnedKeys 삭제를 320m→**1000m 거리 기준**(서비스 조회 반경 1200m). ④ **안경 자동 실행 + 배터리 안전장치**: `glasses` 에 `BootReceiver`(BOOT_COMPLETED·MY_PACKAGE_REPLACED, 설정 ON 일 때만) · `BtStandbyService`(`foregroundServiceType="connectedDevice"`, exported=false — 대기 중 WakeLock·GPS·카메라·화면·무한 재연결 루프 0, `accept()` 하나와 Bluetooth 상태 변경 이벤트만, 연결이 들어온 순간에만 `HudWakeController.wakeBrieflyForService` 2.5초 WakeLock→`finally` 즉시 해제 후 HUD 실행) · `StandbySetting`/`StandbyPolicy`(기본 ON) · 폰 `GlassesStandbySetting` + 세부 설정 `안경 상시 대기 ON/OFF` 스위치 + `SettingsMessage.glassesStandby`(`gsb`, 기본 true) · 폰 `HudStreamingService` 가 저장된 안경 MAC 으로 **최대 8회·15초 간격의 대기 깨우기 연결**(`GlassesWakePolicy`, 안경 접속 시 즉시 중단) · 매니페스트 `FOREGROUND_SERVICE_CONNECTED_DEVICE`·`RECEIVE_BOOT_COMPLETED` 등록. `versionCode 55 / versionName "5.7"`, 단위·E2E 테스트 **1191개 전수 통과**(shared 97 · glasses 279 · phone 815, 신규 v5.7: `V57FixesTest` 15 · `V57E2ESimulationTest` 2 · glasses `V57GlassesTest` 6 + 기존 기대값 갱신) | 안경 실기기 최초 1회 `배터리 최적화 제외`·`다른 앱 위에 표시` 허용 권장, 로키드 안경 `210mAh` 배터리 실측 소모량 미확인(배포 후 직접 확인 필요), 대기 깨우기는 폰이 한 번이라도 안경에 접속해 MAC 을 저장한 뒤부터 동작, 타사 내비 강제 종료 불가 등 한계를 release-notes 에 명시 |
| v5.6 | 54 | 2026-12-19 | **🚀 Balni 내비 v5.6 — 연동 모드 Heading-Up 미니맵 · 교차로/고속도로 분기 상세 박스 · 도착 시 자동 종료(#15769)** — ① 순정 내비 알림 연동 ON 안경 하단 3분할: 좌 속도·제한속도·`● 순정 연동 ON` 그대로 / 중 회전·거리·교차로명 + **`도착 19:12 · 38분` 작은 줄** + 출처 / 우 **`Heading-Up` 미니맵** — 기존 v3.0 초미니 지도 파이프라인(OSM 도로선 타일·실제 GPS·부드러운 방위) 그대로 진행 방향 12시 고정·내 위치 화살표 가운데·나침반 `N` 오른쪽 위 모서리·테두리. 세부 설정 `연동 모드 미니맵 ON/OFF`(기본 ON, `MirrorMiniMapSetting`, 프로토콜 `mmap` 기본 true 생략). ② `MirrorJunctionBoxPolicy`(순수 Kotlin) + 안경 가운데 `#00FF66` **상세 분기 박스**(테두리 카드 360×196): **교차로 좌/우회전·유턴 300m 이내** → 꺾임 모식도 + 교차로명(`만수사거리`) + 보조 차선 4칸(`우회전 3·4차선 (보조 참고)`, 카카오 힌트 결합·키 없음/실패 시 폴백), **고속도로 진입·IC/JC·요금소 1km 이내** → 본선/진출입로 2.5D 모식도 + `경인고속도로 진입` / `서인천IC · 서울 방면` + 권장 차선 방향(`우측 진입로 합류`/`우측 차선으로 진출` 등). 평소 직진·범위 밖은 **완전 숨김**(가운데 60% 시야 확보 100%). 알림 문구(`고속도로 진입`·`IC`·`JC`·`분기`·`출구`·`좌회전`·`우회전`·`유턴`·`요금소`) 자동 트리거(ETA `도착 19:12`·영문 부분 일치 `traffic` 제외). 세부 설정 `연동 모드 분기 박스 ON/OFF`(기본 ON, `MirrorJunctionBoxSetting`, 프로토콜 `mjK/mjV/mjT/mjS/mjH/mjC/mjD`). ③ **도착 시 자동 종료(#15769)** `AutoExitOnArrivalPolicy`·`AutoExitSequencer`·`AutoExitOnArrivalSetting`(기본 ON) — 트리거: 자체 내비 `onArrived`(모의주행 포함) / 순정 알림 문구 `목적지 도착`·`도착`·`안내를 종료` / 도착 문구 뒤 진행 중 알림 제거. **5초 유예**(`AUTO_EXIT_DELAY_MS = 5000L`, 1회만·취소 시 0건) 동안 폰 토스트·취소 다이얼로그 배너 + 안경 HUD 배너 `도착했습니다 — 5초 후 자동 종료 (취소 가능)` → 유예 끝: 안경 종료 신호(`axX`) → 안경 `finishAndRemoveTask()`, 폰 오디오 양보·`disconnectAndStop()`(스트리밍·GPS·오디오 포커스·WakeLock 해제) 후 `stopSelf()` + `finishAndRemoveTask()`(CrashRecorder·설정 보존). **정직한 한계: 타사 순정 앱(네이버지도·티맵·카카오내비) 강제 종료는 안드로이드 보안 정책상 불가** — 순정 앱 자체 안내 종료 후 우리 앱만 정리. 세부 설정 `도착 시 자동 종료 ON/OFF`. ④ 기존 v5.5 기능 100% 보존(원스톱 자동 연동·오디오 완전 양보·자동 연결·Wake-on-Connect·펌업 비밀번호 게이트·`onTimeout`·`CrashRecorder`·targetSdk 36). `versionCode 54 / versionName "5.6"`, 단위·E2E 테스트 **1167개 전수 통과**(shared 97 · glasses 273 · phone 797, 신규 v5.6 44: `MirrorJunctionBoxPolicyTest` 15 · `AutoExitOnArrivalPolicyTest` 8 · `V56UiWiringTest` 8 · `V56E2ESimulationTest` 2 · 안경 `V56GlassesTest` 11) | `도착 19:12` ETA 문구를 도착으로 오인하지 않게 제외, `traffic` 속 `ic` 부분 일치 제외, v5.6 박스가 뜨면 v5.4 보조 차선 힌트를 겹치지 않게 숨김, 버전 테스트(v5.5→v5.6) 54/"5.6" 갱신, 안경 가운데 도착·남은 시간 줄과 출처 줄 겹침 0건 좌표 검증, 타사 앱 강제 종료 불가를 릴리스 노트·보고에 명시 |
| v5.5 | 53 | 2026-12-19 | **🚀 Balni 내비 v5.5 — 순정 내비 원스톱 자동 연동 · 오디오 완전 양보 · 기본 순정 앱 선택(네이버지도·티맵·카카오내비) · 앱 시작 시 안경 자동 연결 · 안경 Wake-on-Connect** — ① 세부 설정 `순정 내비 알림 연동` 카드에 **기본 연동 순정 앱 선택 칩**: `네이버지도`(기본) · `티맵` · `카카오내비`(`PreferredMirrorAppSetting`, EncryptedSharedPreferences). ② **`길안내 시작` 원스톱 자동 연동**(연동 ON + 목적지): 1) `ROKID 연결`(안경 스트리밍)이 꺼져 있으면 자동 시작 시도(권한 없으면 안내·실패 시 토스트) → 2) **오디오 완전 양보** → 3) **공식 딥링크**(`ExternalNavLauncher` 순수 Kotlin 빌더 + `ExternalNavAppLauncher` 런처)로 목적지·이동수단(차량·대중교통·도보·자전거)을 채워 순정 내비 자동 실행 — 네이버 `nmap://route/{car,public,walk,bicycle}?dlat=&dlng=&dname=&appname=`(공식 문서 확인, `nmap://navigation`·`nmap://map?appname=` 도 지원) · 티맵 `tmap://route?goalname=&goalx={경도}&goaly={위도}` · 카카오내비 `kakaonavi://navigate?...` → 실패 시 공식 카카오맵 `kakaomap://route?ep={위도},{경도}&by=` 폴백 · Manifest `<queries>` 패키지 4종(`com.nhn.android.nmap`·`com.skt.tmap.ku`·`com.locnall.KimGiSa`·`net.daum.android.map`) + 스킴 4종(nmap·tmap·kakaonavi·kakaomap). 연동 ON 일 때만 보이는 메인 **`순정 내비 바로 열기`** 버튼(목적지 없이 앱만 열기) · `길안내 시작` 버튼 라벨이 `네이버지도로 길안내` 처럼 바뀜 · 연동 ON 스위치를 켠 직후 목적지가 있으면 `지금 넘기기/나중에` 안내. ③ **오디오 완전 양보** `MirrorNavPolicy.shouldReleaseAudioForMirror` — 연동 ON 동안 `BluetoothAudioRouter`(모든 speak·connectAudio·startSco) · `VoiceNavigator`(SCO) · `VoiceFieldReporter`(SCO) · `SpeedAlertChime`(requestAudioFocus·play) · `TmapWarningChime` 어디에서도 `MODE_IN_COMMUNICATION`·`requestAudioFocus` 를 잡지 않고, 연동 ON 전환 즉시 `releaseForMirror()`/서비스 `releaseAudioForMirror()` 로 TTS·차임 정지 + `MODE_NORMAL` + `abandonAudioFocus` 해제, 앱 시작(ON) 시에도 양보. ④ **앱 시작 시 안경 내비 앱 자동 연결**(#15629) `AutoConnectGlassesSetting`(기본 ON)·`AutoConnectPolicy` — MainActivity `onCreate`/`onResume` 에서 **세션당 1회**만 시도(중복 가드), 설정 ON·스트리밍 아님·블루투스 권한 허용·블루투스 ON 이면 `ROKID 연결`(스트리밍 시작 + 안경 HUD 깨우기) 자동 시작, OFF 면 0건, 권한 미허용·BT OFF·페어링 안경 없음은 크래시 없이 조용히 넘어가거나 1회 안내 토스트. 세부 설정 `안경 설정` 카드에 `앱 시작 시 안경 자동 연결 ON/OFF` 스위치. ⑤ **안경 Wake-on-Connect**(#15640) `WakeOnConnectPolicy`·`HudWakeController`·`HudWakeService` — `setShowWhenLocked(true)`·`setTurnScreenOn(true)`(API 27+) + 구형 폴백 `FLAG_SHOW_WHEN_LOCKED`/`FLAG_TURN_SCREEN_ON`, 폰 `ROKID 연결`/`StateMessage` 수신(블루투스 연결 성립·화면 꺼짐) 시 **2.5초 이하 `PARTIAL_WAKE_LOCK`(+1초 화면 깨우기 best-effort)을 try-catch·finally 로 즉시 해제**(`WAKE_LOCK` 권한 추가, `HudWakeService` exported=false). **정직한 제약: 안경 전원 완전 OFF·블루투스 단절 시에는 깨울 수 없음** — `배터리 최적화 제외`·`다른 앱 위에 표시` 허용 권장. ⑥ 기존 v5.4 기능 100% 보존(알림 연동 ON/OFF · 알림 1순위 단속/제한속도 · 보조 차선 4칸 · `#00FF66` 연동 HUD · 자동 펌업 ON/OFF · API 키 보기/복사 · 펌업 비밀번호 게이트 · `onTimeout()` · `CrashRecorder` · `targetSdk 36` edge-to-edge). `versionCode 53 / versionName "5.5"`, 단위·E2E 테스트 **1123개 전수 통과**(shared 97 · glasses 262 · phone 764, 신규 v5.5 47) | 카카오내비는 공식 URL Scheme 이 없어(카카오모빌리티 데브톡 답변) `kakaonavi://` 시도 후 공식 `kakaomap://route` 로 폴백, 티맵 스킴은 공개 공식 문서가 없어 커뮤니티 검증 형식 사용을 코드·문서에 명시, 버전 테스트(v5.4→v5.5) 53/"5.5" 갱신, 안경 Wake-on-Connect 는 전원 OFF·BT 단절 시 불가함을 release notes·미리보기에 표기 |
| v5.4 | 52 | 2026-12-19 | **🧭 Balni 내비 v5.4 — 순정 내비 알림 연동 ON/OFF (네이버지도·티맵·카카오내비·카카오맵 진행 중 알림 미러링) · 알림 1순위 단속/제한속도 + GPS 속도 · 회전 300m 이내 카카오 보조 차선(4칸) + 폴백** — ① 세부 설정 최상단 `순정 내비 알림 연동` 카드: `순정 내비 알림 연동 ON/OFF`(기본 OFF → v5.3 자체 내비 100% 보존) · `보조 차선 힌트 ON/OFF`(기본 ON) · 알림 접근 권한 상태·`설정으로 이동` 버튼 · 지원 앱 4종 표기. ON 으로 켜면 `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS` 확인 → 미허용 시 안내 다이얼로그 + 설정 화면 바로가기 → 허용 후 돌아오면 자동 ON. ② 기존 `HudNotificationListenerService` 하나만 확장(중복 서비스 없음 · 접근성 서비스·비공식 화면 크롤링 없음): 지원 패키지(`com.nhn.android.nmap`·`com.skt.tmap.ku`·`com.locnall.KimGiSa`·`net.daum.android.map`)의 진행 중 알림 `title/text/subText/bigText` 만 `ExternalNavNotificationParser` 로 해석 — 차량(회전 방향·거리·교차로명·`도착 19:12`·`남은 38분 · 24.5km`·`50km 단속`/`단속 250m (50km/h)`), 대중교통(노선·정류장/역·남은 정거장·하차/환승), 도보·자전거(거리·방향). 내비 무관 알림·다른 앱은 기존 알림 미러링 경로 그대로. ③ `MirrorNavPolicy.muteSelfVoiceInMirrorMode` — 연동 ON 이면 자체 TTS·경고음(`NavigationManager` 콜백·폰 TTS·차임 4종·과속/카메라/보호구역/구간단속 안내) 자동 음소거로 소리 중복 0건. ④ 단속/제한속도 칩 우선순위: **순정 알림 1순위** → 로컬 DB(`공사중`·`보호구역`·음성 제보) → 경찰청 31,073곳 단속카메라 DB → 구간단속(가까운 것 우선) + 폰 GPS 실시간 속도·방위·과속 점멸 `! 과속`. ⑤ 보조 차선: 회전 방향 + 300m 이내 + 힌트 ON 일 때만 — 카카오 REST 키가 있으면 공식 카카오모빌리티 길찾기 1회 경량 조회(캐시 60초·쿨다운 20초·단일 스레드)로 같은 방향·비슷한 거리 회전을 확인해 4칸(`↑ ↑ ↱ ↱` + `우회전 3·4차선 (보조 참고)`) 표출, 키 없음/실패/불일치 시 `우회전 → 우측 차선` 폴백, 직진·300m 밖·OFF 면 가운데 60% 완전 비움(카카오 길찾기 응답에 차선 수 필드 없음 2026-12-19 실측 → 4차선 기본 참고값 + `(보조 참고)` 표기). ⑥ 프로토콜 `StateMessage` `mirrorMode`·`mirrorSource`·`mirrorEtaText`·`mirrorRemainText`·`mirrorLaneHint`(+ `mirrorLaneCodes`·`mirrorChipText`·`mirrorChipKind`), 기본값 생략으로 v5.3 이하 완전 호환. ⑦ 안경 `HudRenderPolicy`/`HudView` 연동 HUD `#00FF66`: 상단 우측 `84%`+배터리 글리프, 상단 중앙 단속/공사 칩(카메라·공사 아이콘 + `순정 내비 알림 1순위`/`경찰청 단속 DB 보완` 라벨), 가운데 60% 직진 완전 비움/회전 300m 이내 보조 차선 4칸, 하단 3분할(좌 속도·제한속도·`● 순정 연동 ON`·`! 과속` / 중 회전 화살표·거리·교차로명·출처 `네이버내비 알림` / 우 `도착 19:12`·`남은 38분 · 24.5km`·나침반 N). 연동 모드에선 기존 자체 AR·경고 밴드·상태줄을 그리지 않고 OFF 면 v5.3 화면 그대로. `versionCode 52 / versionName "5.4"`, 단위·E2E 테스트 **1076개 전수 통과**(shared 97 · glasses 254 · phone 725, 신규 `V54*` 49) | 카카오모빌리티 길찾기 응답에 차선 수 필드가 없어 4차선 기본 참고값 + `(보조 참고)` 로 정직하게 표기(키 없음/실패/불일치 시 단순 방향 힌트 폴백), `HudV40Test` 가 기대하는 AR 호출 줄은 그대로 두고 `isWalkArShown()/isDriveArShown()` 이 연동 모드에서 false 를 반환하게 해 회귀 0, 버전 테스트 52/"5.4" 갱신 |
| v5.3 | 51 | 2026-12-19 | **🧭 Balni 내비 v5.3 — 네이버지도 UX 벤치마킹: 장소 시트(출발/도착/공유) → 도착 → 이동수단 4칩(자전거 추가) · 대중교통 큰 총 소요시간 카드·필터 5종·승차 배너·정거장 남음 · 차량 경로 비교 카드(실시간 추천/무료우선/큰길) · 고속도로·IC/JC 진입/진출 안내 + `{고속도로명}으로 진입하세요` 사전 음성 · 카카오모빌리티 공식 길찾기 연동** — ① 대중교통: 도보 후 정류장 도착 시 `🚏 시청앞 정류장 · 72번 버스 탑승` / 지하철 `🚇 인천역 · 1호선 인천 방면 열차 탑승` 배너(폰+안경 3분할 맨 아래), 탑승 중 `남동구청 · 3정거장 남음`(안경 도로명 줄) · `현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 3정거장 남음`(폰 진행 바), 프로토콜 `trBrd`. ② 대중교통 카드 맨 위 **큰 총 소요시간**(`2시간 52분`) → `오후 6:10 - 오후 7:25 · 15,000원` → 노선 배지·구간별 시간·요금, 필터 칩 `전체/최단시간/최소환승/버스만/지하철만`(개수 표시). ③ 검색 결과를 누르면 **경로로 바로 가지 않고 장소 바텀시트**(이름·유형·거리·`출발`/`도착`/`공유`) → `도착` 을 눌러야 이동수단 선택. ④ 차량 안내: 고속도로 진입(`경인고속도로 진입` HUD/폰 `서인천IC · 경인고속도로 진입 · 서울 방면 · 400m`)·출구(`신월IC 출구`)·JC/IC·요금소(`인천TG 요금소`) 판별 + 진입 전 `잠시 후 경인고속도로로 진입하세요.` 사전 음성(1km/500m 1회 + 직전 1회, 중복 0 — `HighwayGuideVoiceTracker`, 프로토콜 `hwG/hwK`). ⑤ 유튜브 `fBoGBWuXjXQ`(카카오내비 방면음성) 벤치마킹: `500m 앞 서인천IC 서울 방면 왼쪽에 고속도로 입구입니다.` · `잠시 후 신월IC 서울 방면 왼쪽 도로입니다.` · `이어서 고속도로 입구입니다.` · `이어서 요금소가 있습니다.` 문형, 직전 방면 스텝에서 방면·좌우 이어받기. ⑥ 카카오 공식 API: 카카오모빌리티 길찾기 `apis-navi.kakaomobility.com/v1/directions`(차량 경로·통행료·대안경로의 주 소스, 실패 시 기존 순서로 폴백) · 카카오 로컬 키워드 검색(키 있으면 검색 보강, 403 `OPEN_MAP_AND_LOCAL` 이면 그 세션에서 건너뜀) · API 입력 패널 `카카오 REST API 키` 칸(👁️ 보기 / 📋 복사). ⑦ `도착` → 이동수단 선택 화면(대중교통·차량·도보·자전거 예상 시간 칩). ⑧ **자전거** 이동수단 추가(OSRM `routed-bike` 무료 · Google bicycling, TMAP 은 미지원 안내, 안경 자전거 아이콘). ⑨⑩⑪ 각 카드·시트는 네이버지도 스크린샷 스타일: 하단 가로 스크롤 카드 `실시간 추천`(최단시간 배지·큰 시간·거리·통행료) / `무료우선`(통행료 0원, 기준 대비 `비교 +1시간 3분 · +18km`) / `큰길`(고속도로·대로 비중 25% 이상), 선택 시 지도 경로 하이라이트, `길안내 시작` 시 선택한 카드의 경로로 안내. `versionCode 51 / versionName "5.3"`, 단위 테스트 **1027개 전수 통과**(shared 97 · glasses 247 · phone 683, 신규 `V53*` 54) | 스크린샷의 실제 주소·차량명은 코드·테스트·문서에 넣지 않고 공개 좌표(인천광역시청 37.4563, 126.7052 · 서울역 37.5547, 126.9707)만 예시로 사용. 카카오 로컬은 현재 키의 앱에서 카카오맵 사용 설정(OPEN_MAP_AND_LOCAL)이 꺼져 403 → 사용자가 카카오디벨로퍼스에서 켜야 동작(코드는 자동 시도·실패 시 폴백). 버전 테스트 51/"5.3", 대중교통 표시 문구 `3정류장 남음` → `3정거장 남음`(음성 `…정류장 남았습니다` 는 유지) |
| v5.1 | 49 | 2026-12-19 | **🚑 길안내 시작 즉시 종료(크래시) 수정 · edge-to-edge 시스템 바 인셋 · 지도 파란 바다(0,0) 수정** — ① **진짜 크래시 원인**: v3.6 에서 `NavigationManager.laneTurnsAt()` 이 `currentStepIndex.coerceIn(0, steps.size - 1)` 을 먼저 부르게 바뀌었는데, **길안내 시작 직후 경로 계산 중**에는 `isNavigating=true` 인데 `steps` 가 아직 비어 있어 `coerceIn(0, -1)` → `IllegalArgumentException: Cannot coerce value to an empty range` 로 **길안내 시작 버튼을 누르자마자 첫 GPS fix 에서 폰 앱이 즉사**했다(v3.0~v3.5 는 `currentGuidanceTurn()` 이 `steps.isEmpty` 를 걸러 안전). → `StepIndexGuard.indexOrNull/nextIndexOrNull` 로 스텝 수를 먼저 확인 후 가두기, `getDistanceToNextStep`·`remainingEtaMinutes`·`onLocationUpdate` 다음 스텝 조회도 `getOrNull` 스냅샷, `steps`/`isNavigating`/`currentStepIndex` `@Volatile`. ② **안전망**: `HudStreamingService.onLocationUpdate`·`MainActivity.onRouteCalculated`·지도 200ms/배너 1초 틱은 예외를 `CrashRecorder` 에 기록하고 앱은 계속 실행. ③ **메인 스레드 ANR 예방**: 위치·상태 틱마다 `EncryptedSharedPreferences` 를 반복 복호화하던 `SignalDisplaySetting`·`V5ExtrasSetting` 를 1.5초 캐시(`loadCached`), `TrafficSignalClient.refresh` 의 `RouteApiSettings.load` 를 백그라운드 실행기로 이동. ④ **edge-to-edge(Android 15/16, targetSdk 36)**: `WindowCompat.setDecorFitsSystemWindows(false)` + `ViewCompat.setOnApplyWindowInsetsListener` 로 상태바·내비게이션 바·컷아웃·IME 인셋 패딩을 `mainRoot`·`settingsOverlay`·`navOverlay` 에 적용(헤더 `Balni 내비`·`📡 스트리밍`·`⚙️`·뒤로가기 잘림 수정). ⑤ **지도 파란 바다(0,0) 수정**: 위치 수신 전 osmdroid 기본 중심 (0,0) 대신 `MapDefaultCenterPolicy` 로 마지막 유효 위치 → 저장된 집 → 회사 → 인천광역시청(공개 좌표 37.4563, 126.7052), 마커는 실제 위치 전까지 숨김, `(0,0)` fix 는 무시, GPS fix 전 `길안내 시작` 은 안내 토스트, OSM User-Agent 를 패키지명으로 설정. `versionCode 49 / versionName "5.1"`, 단위 테스트 **901개 전수 통과**(shared 89 · glasses 229 · phone 583, 신규 `V51CrashFixTest` 11) | **v3.6 회귀**: 길안내 시작 직후 빈 `steps` 에서 `coerceIn(0,-1)` IllegalArgumentException 으로 앱 즉사(길안내 시작 버튼 누르자마자 꺼짐), 헤더·설정 상단이 상태바에 반쯤 가림, 위치 수신 전 지도가 (0,0) 바다에 놓여 화살표만 보임 — 버전 테스트 49/"5.1" 갱신 |
| v5.0 | 48 | 2026-12-19 | **신호등 정보(서울 T Data·경찰청 신호 개방) · `모의주행` 명칭 통일 · 2.5D 차선 분기 다이어그램 · 다이내믹 줌 + 급커브/사고다발 주의 · 터널 아치 포털 · 펌업 다운로드 비밀번호 보호 · v5.0 확장 안내 스위치** — ① 서울 T Data `v2xSignalPhaseTimingFusionCurrentInfo` 클라이언트/파서(`SeoulSignalApi`, 프로토콜 `sgS/sgR/sgL`) + 인천 경찰청 신호 개방 데이터 TOD 어댑터/모델(`IncheonSignalAdapter`, 계획표 추정 `estimated`·오차 주의) · API 입력 패널 신호 키 3칸(EncryptedSharedPreferences, 하드코딩 키 없음) · 세부 설정 `신호등 정보 표시` 스위치(기본 ON, "참고용 · 실제 신호등 확인 필수") · 안경 HUD 배지 `[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]`(가운데 구역 맨 아래, 모의주행에서도 시험 가능). ② 사용자에게 보이는 `가상 테스트/가상 체험` 문구를 `모의주행` 으로 통일(버튼·토스트·요약·알림). ③ `LaneBranchPolicy` + `LaneBranchDiagramView`: IC/JC·주요 교차로·진출입로 400m 안에서 폰 `navOverlay` 에 경량 Canvas 2.5D 원근 차선 분기 다이어그램(진행 차로 강조 + 분기 곡선·화살표 + 방면 라벨·거리). ④ `DynamicZoomPolicy`: 교차로·지하차도·IC/JC 300m 안에서 안경 오른쪽 미니맵(배율 최대 1.45×)·폰 전면 지도(줌 +0.85)가 0.6초 부드럽게 확대되고 통과 후 복귀(프로토콜 `dz`) · `CautionZonePolicy`: 경로 곡률·OSM `sharp_curve` 기반 급커브 + 공공데이터 사고다발지역 JSON 어댑터, 600m/300m/직전(80m) 단계별 중복 없는 음성 예고 + 주의 배지(`czK/czT/czD`). ⑤ 터널 진입 시 `∩` 아치 외곽 + 내부 원근 선 + 진행 화살표(▲) 아치형 터널 입구 포털 그래픽 — 안경 `HudView.drawTripleTunnelPortal`(단색 녹색 #00FF66) · 폰 `TunnelPortalView`. ⑥ **펌업 다운로드 비밀번호 보호 적용**(비밀번호는 사용자 별도 보관) — `UpdatePasswordPolicy`(솔트 + SHA-256 해시만 보관, 원문 없음)·`UpdatePasswordGate` 다이얼로그(매번 공란·`numberPassword`·자동 채우기/저장 없음, 틀리면 "비밀번호가 맞지 않습니다."), 폰·안경 수동 펌업 다운로드 전에 요구, 자동 펌업은 이미 내려받은 APK 만 전송. ⑦ `V5ExtrasSetting` 세부 설정 통합 스위치 `v5.0 확장 안내 (2.5D 분기 · 자동 확대 · 터널 아치)`(기본 ON, OFF 면 즉시 v4.6 화면, 프로토콜 `v5x`). **v4.6 기능·v4.4 AR·기존 `v2.28`/`v3.8` 백업 태그 그대로.** 단위 테스트 **890개 전수 통과**(shared 89 · glasses 229 · phone 572, 신규 60) | 신호 배지·주의 배지·터널 포털을 기존 가운데 구역 줄 안에 배치(3분할 겹침 0건 유지·상단 2/3 비움), 급커브 음성은 250m 도로표지판 안내와 중복되지 않게 분리, 사고다발·인천 TOD 는 지어낸 데이터 없이 어댑터·파일 경로만 제공, 버전 테스트 48/"5.0" 갱신 |
| v4.6 | 47 | 2026-12-19 | **TMAP 벤치마킹 — 600m 단속구간 사전 예고 · 자체 합성 `띵동~` 과속 경고음 · 지하차도/고가/터널/진출/합류 예고 · 안경 오른쪽 미니맵 TMAP 스타일 강화** — ① `SpeedCameraVoicePolicy`·`SpeedCameraAdvanceTracker`: 전방 단속카메라가 **640m 안**에 들어오면 카메라당 1회 TMAP식 사전 예고 — `약 600미터 앞에 시속 50킬로미터 신호과속 단속 구간입니다.` / 일반 `과속 단속 구간입니다.` / 구간단속 / 이동식 제보, 제한속도를 모르면 시속 생략. 기존 500m 알림은 **300m 2차 짧은 알림**으로 정리, 카메라 탐색 640m. '과속 시 경고음만' 설정과 무관하게 길안내 음성 ON이면 읽는다. ② `SpeedAlertChimeSynth` + `SpeedAlertChime` + `SpeedAlertPolicy`: 순수 PCM 2음 차임 **`띵동~`(E5 659Hz → C5 523Hz, 코사인 어택 10ms·여운 90ms·종소리 감쇠·2/3배음)** 을 직접 합성해 AudioTrack 으로 재생, 제한속도+허용 마진 초과(또는 단속구간 제한 초과) 시 즉시 1회 → **5초 간격** → 허용 범위로 내려오면 리셋. AudioTrack 은 재생 종료 250ms 뒤·안내 종료(`stopNavigation`)·`onDestroy`·`disconnectAndStop` 에서 반드시 해제, **음성 안내 OFF 면 무음**. ③ `StructureAdvancePolicy`·`StructureAdvanceTracker`: `고가`·`고가도로`·`터널`·`진출`·`합류` 안내문구/도로명을 감지해 300m 안에서 1회 자연스러운 사전 안내(예: `약 300미터 앞에 원이시루 터널 진입입니다.`), 방향전환 안내·지하차도(기존 `UnderpassClassifier`)와 겹치지 않게 그 스텝에서 `StepVoiceTracker` 가 아무 말도 하지 않았을 때만. 프로토콜 `StateMessage.structureKind`(`stK`)·`structureName`(`stN`) 추가 → 안경 미니맵 강조 연동. ④ **안경 오른쪽 미니맵 TMAP 스타일**(중앙 AR·상단 2/3·3분할 배치 그대로, 단색 녹색 **#00FF66** · 알파·굵기·패턴만): 경로 **이중 리본**(낮은 알파 케이싱 9.5px + 밝은 코어 3.6px) · 경로 **방향 화살표 ▲**(70m부터 45m 간격 최대 3개, 회전 앞 30m 비움) · 지하차도·터널 **점선 양옆 벽 가이드** · 고가·분기·진출·합류·고속도로 진입 **강조 꺾쇠 `>>`** · 단속카메라 **링+제한속도 숫자**(`50`, 모르면 점) · 다음 회전 강조 원+점 · 자차 15→**17px**+헤일로+앞쪽 V(Heading-Up). ⑤ 폰 지도 경로선도 이중 리본(짙은 남색 30px + 밝은 파랑 17px), 상단 배너에 구조물 진입 안내(`원이시루 터널 진입 280m`). **v4.5 기능·v4.4 AR 정렬·기존 `v2.28`/`v3.8` 백업 태그 그대로.** 단위 테스트 **830개 전수 통과**(shared 81 · glasses 220 · phone 529, 신규 34) | 600m 예고와 500m 알림이 100m 간격으로 겹치던 것을 300m 2차 알림으로 정리, 카메라 반복음(2초)을 5초 `띵동~` 게이트로 통일, 경로선·마커 위에 놓인 화살표·숫자가 같은 밝기 녹색에 묻히지 않게 어두운 노치, 꺾쇠가 경로선 위에서 보이도록 노치 추가, 버전 테스트 47/"4.6" 갱신 |
| v4.5 | 46 | 2026-12-19 | **스트리밍 버튼 메인 헤더 이동 · 자동 해제 수정 · `길안내 시작` 버튼 잠김 수정** — ① v4.4에서 설정 펌업 탭으로 들어간 스트리밍 버튼(`btnStart`)을 메인 헤더 `⚙️` 왼쪽 **컴팩트 칩**(`📡 스트리밍 OFF` → `📡 연결 중…` → `📡 스트리밍 ON`)으로 꺼냄. 설정 펌업 탭에는 읽기 전용 `streamingStatusText`만(버튼 중복 제거). ② `StreamingControlPolicy` 상태 기계 + `HudStreamingService.isServiceRunning()` 생존 플래그 + `onStreamingServiceStopped` 콜백: `onResume`·`closeSettings()`에서 서비스에 자동 재바인드·ON 복원, 5초 연결 타임아웃. ③ `NavStartPolicy`: 실제 출발 접수 때만 `btnNavigate` 잠금, 스트림 꺼짐·연결 준비 전에는 버튼 살려 두고 안내 토스트만, 12초 경로응답 타임아웃, `hideNavUi`/`showNavStatus`/`resetNavUi`/오류/연결해제 전부에서 `clearNavStartPending()` 버튼 복구. 단위 테스트 796개 통과 | 설정 창 안 버튼으로 인한 상태 안 보임·자동 해제(화면 재생성/서비스 종료 미동기화), `btnNavigate`가 서비스·내비 매니저 준비 전 비활성화되어 응답 없으면 영영 잠기던 문제, 버전 테스트 46/"4.5" 갱신 |
| v4.4 | 45 | 2026-12-19 | **심플 메인 UI · ⚙️ 드롭다운 설정 · AR 차선폭/중심 픽셀 일치 · 회전 직후 0.6초 스냅샷 부스트 · 경찰청 DB 보호구역 코드 수정 · 안전장치** — ① 메인 화면은 전면 지도 + 검색창 + 집/회사 + 차량·대중교통·도보 + 길안내 시작/가상 테스트만 남기고, API 입력·안경 연결/펌업·세부설정·후원은 우측 상단 ⚙️ 카카오톡 스타일 둥근 흰색 팝업 4줄(부동산 v1.17 과 동일)로 이동. ② 안경 카메라 차선 정렬이 반폭 비율을 그대로 쓰던 v4.3 어긋남(레일 위 2.9배·아래 2.3배·중심 이동 21.2px vs 48.0px)을 **선 피팅 기울기+소실점 가로 오프셋**으로 수정, 검출기 서브픽셀 중심 보정. ③ 회전 직후 5초 동안 스냅샷 간격 1.8초→0.6초 부스트. ④ 무인교통단속카메라 보호구역구분(원천 2=어린이·1=노인) 반전 버그 수정·DB 재빌드(31,073곳), 어린이보호구역 DB 중복 9쌍 정리(12,413곳). ⑤ osmdroid 6.1.20, `onTimeout` 안전 종료, `START_NOT_STICKY`, 오디오 모드 복원, `CrashRecorder` 자체 크래시 기록·제보 내역 보기. 단위 테스트 787개 통과 | 보호구역 코드 반전, AR 레일 폭·중심 오차, 포그라운드 타임아웃·SCO 종료 처리, 버전 테스트 45/"4.4" 갱신 |
| v4.3 | 44 | 2026-12-19 | **안경 카메라 차선 정렬 · 3.0초 Ease-In-Out 스르륵 · 필요할 때만 차량 AR(눈 피로 방지)** — ① **안경 자체 카메라 차선 정렬**: `:glasses`에 `CAMERA` 권한·`GlassesLaneDetector`(합성 차선 단위 테스트) · `GlassesLaneCameraTracker`(Camera2 1.8초 저주기 스냅샷, 카메라 보조 AR ON + 차량 주행 중일 때만, 6초 스테일/8초 릴리즈) · `HudActivity` 권한 확인·요청(없으면 폰 보정/기본 레일 폴백). `LaneFitResult(horizonYFrac, topHalfWidthFrac, bottomHalfWidthFrac, centerOffset, confidence)` 신뢰도 ≥ 0.40이면 `HudView`가 사다리꼴 레일 **상단 y(소실점 부근, 차량 AR 영역 285~307 클램프 · 하단 3분할 경계 준수) · 상/하단 반폭 · 중심 오프셋**을 `ArMotionSmoother`(τ 450/480ms)로 부드럽게 보간해 실제 차선 라인에 맞춤. ② **스르륵 3.0초 + Ease-In-Out**: `AR_WALK_PULSE_PERIOD_MS = 3000L` · `AR_DRIVE_PULSE_PERIOD_MS = 3000L` · `AR_SMOOTH_TAU_MS = 450f` · `AR_SLIDE_TAU_MS = 480f` · `ArMotionSmoother.easeInOutFade()` 사인 페이드 인·아웃 + `chevronSizeFade()`(양 끝 0.55×→가운데 1.0×)를 도보 입체 셰브론·직진 5중 셰브론·교차로 가로 셰브론에 적용. ③ **눈 피로 방지 — `'필요할 때만 차량 AR 켜기'`**(폰 `activity_main.xml` `switchArTurnOnly`, 기본 OFF, `ArTurnOnlySetting`/EncryptedSharedPreferences `ar_turn_only`): ON 이면 `DriveArArrowPolicy`·`HudRenderPolicy.driveArTurnOnlyNeeded`가 직진 평상시 숨김, 교차로 회전(좌·우회전·유턴 250m 이내)·차선 변경(`lane_left`/`lane_right`)·나들목/분기점/IC/JC 진입 때만 자동 ON(도보 AR 무관). 프로토콜 `StateMessage.arTurnOnlyEnabled`(`arTurnOnly`, false 생략)·`SettingsMessage` + `cameraAssistEnabled`(`camArOn`). ④ versionCode 44/"4.3" · 단위 테스트 **765개 전수 통과** · 예상화면 `preview_glasses_v4_3.png`·`preview_phone_v4_3.png` | v4.1/v4.2 속도 상수 테스트를 v4.3 값(3.0초·τ 450/480ms)으로 갱신, `HudV42Test` 배선 기대값(v4.3 레일 호출 시그니처·반복 주기) 갱신, `SecurityConfigV33Test` 버전 검사 44/"4.3" 갱신, `GlassesLaneDetector` 소실점 방향(화면 좌표 aL<0·aR>0)과 소실점 부근 좁은 행 필터(12% 폭) 보정 |
| v4.2 | 43 | 2026-12-18 | **도보 입체(이중 테두리 띠) 5중 셰브론 · 도보 목적지 원형 타겟 링+핀 · 차량 차선폭 사다리꼴 주행 레일 · 교차로 가로 연속 셰브론(<<<<< / >>>>>)** — ① 도보 AR을 두꺼운 입체(이중 테두리 띠) 원근 5중 셰브론으로 개선 — 가까운 발앞은 두껍고 선명(띠 두께 6.5%·밝기 1.0), 먼 곳은 얇고 은은(2.2%·0.55), 2.0초 주기 흐름, ② 목적지 80m 이내(`remainingDestDistM`)면 5중 셰브론 끝 원근 지점에 원형 타겟 링+핀 아이콘(상단 34% 핀 영역, 겹침 0), ③ 차량 AR 노면(y 285~415, `laneWidthScale`·`laneCenterOffset` 반영) 양쪽 경계에 얇은 사다리꼴 가이드 레일(위 반폭 0.345·아래 0.55×폭) — 직진은 레일 안 흐르는 5중 셰브론, ④ 교차로 `turn_left`/`turn_right`는 가로 연속 셰브론 `<<<<<`/`>>>>>` 5개(가까운 쪽 1.0 → 먼 쪽 0.55 원근 배율)가 스르륵 흐르고 레일 안에 회전 아이콘+남은 거리 표시, ⑤ 차선변경 `lane_left`/`lane_right`는 기존 슬라이드·기울기 유도 화살표 유지. ⑥ 폰 설정 `AR 애니메이션 (스르륵)` 스위치(기본 ON — OFF 면 `StateMessage.arAnimationEnabled=false`, `arAnim=false`로 안경이 펄스 위상을 0.10 고정·보간 즉시 스냅해 정적 고정 표시, 60fps 루프 정지). 단위 테스트 746개 통과 | v4.1 회전 곡선 셰브론을 가로 연속 셰브론으로 대체, `HudV41Test` 배선 기대값 v4.2 갱신, `HudV42Test` 5개 추가, 버전 테스트 43/"4.2" 갱신, 도보 띠 두께·그림자를 조정해 근접 셰브론 간격 확보 |
| v4.1 | 42 | 2026-12-18 | **AR 5중 셰브론 · 노면 위치 낮춤 · 느긋한 속도 · 교차로 직/좌/우회전 AR · 교차로 후 차선폭·중심 보정** — ① 도보 AR y 275~405(발앞 보도) · 차량 AR y 285~415(주행 노면, 하단 3분할 426.7 위 · 겹침 0) + 차량 AR 폭 축소(실제 차선폭 0.40·130~220px), ② 펄스 주기 도보 2000ms·차량 1900ms · 보간 τ 340ms · 슬라이드 380ms, ③ `DriveArArrowPolicy`에 `turn_left`/`turn_right` 추가 — 교차로 직진(`straight`)·좌회전·우회전에서 5중 셰브론이 회전 곡선/각도로 스르륵 휘어짐(차선변경 `lane_left`/`lane_right` 유지), ④ `AR_CHEVRON_COUNT = 5`(도보·차량 공통), ⑤ `RoadVanishingEstimator.estimateLane`(차선폭 비율 0.75~1.25 · 차로 중심 오프셋 -1~1) + `CornerCameraAssist.updatePostCorner`(교차로 통과 후 10초 창 · 스냅샷 최대 2회) → `StateMessage.laneWidthScale`/`laneCenterOffset`(`lnWSc`/`lnCOff`) → 안경 AR 폭·수평 위치 보정 (카메라 OFF·권한 없음·신뢰도 낮음은 1.0/0.0 폴백) | v4.0 속도 상수(260/300ms·1.5/1.4초·3중)를 v4.1 값으로 갱신, `SecurityConfigV33Test` 버전 검사 4.1/42 갱신, 카메라 스위치 설명·토스트에 교차로 후 차선 보정 반영 |
| v4.0 | 41 | 2026-12-18 | **스무스 AR 애니메이션 엔진 · 코너 카메라 보정 AR(실험) · 차량 중앙 AR 안내** — ① `ArMotionSmoother` 지수 감쇠/lerp + `HudView` 60fps `postInvalidateOnAnimation()` 루프: 앞으로 흐르는 3중 셰브론 펄스(도보 1.5초·차량 1.4초 주기), 회전·차선변경 시 화살표가 스르륵 휘어지고 이동(τ=260ms·슬라이드 300ms, 16ms당 약 0.06, 반감기 약 0.18초 — 사용자 지시로 시뮬레이션보다 느리게), ② 설정 `카메라 보조 AR (코너 보정·실험)`(기본 OFF, EncryptedSharedPreferences) + `CornerCameraAssist`(Camera2 YUV, 회전/코너 50m 전방에서만 2.5초 간격 스냅샷, 권한·실패 시 폴백) + `RoadVanishingEstimator`(순수 소실점·기울기 추정, ±12° 미세 보정, 직진·권한 없음은 나침반+GPS만), ③ 설정 `차량 중앙 AR 안내`(기본 ON, `SettingsMessage.driveArArrow`) + `DriveArArrowPolicy` + `StateMessage.driveArActive/driveArMode/driveArLaneDir/driveArRelativeBearing/cameraAssistOffsetDeg` — 안경 중앙(y 180~330, 하단 3분할 겹침 0)에 직진 시 앞으로 흐르는 얇은 `#00FF66` 원근 3중 셰브론, 차선 변경·회전 진입 시 목표 차로 쪽으로 미끄러지며 기울어지는 얇은 윤곽선 유도 화살표, ④ `ArScopePolicy` — 도보·대중교통 도보/환승 도보 구간 AR ON, 버스·지하철 탑승/대기(iconMode bus/subway) 중앙 AR OFF(기존 하단 3분할만), 차량 운전 모드만 차량 AR | v3.9 `SecurityConfigV33Test` 버전 검사(3.8/39)를 v4.0(41/"4.0")으로 갱신, 카메라 권한 거부 시 스위치 자동 OFF·안전 폴백 |
| v3.9 | 40 | 2026-12-18 | **제보버튼 전면 노출 · 구간단속 강화 · 모델Y 톨게이트 요금 · 도로표지판 · 주차장/건물 내 차단 · 안경테 1회 터치 음성 제보 · 도보 시뮬레이션 일치 · 도보 중앙 3D AR 화살표** — ① 전면 지도(`navOverlay`)에 `[🎤 음성 제보]`·`[📷 카메라 제보]`·`[🚦 속도 제보]` 버튼(기존 다이얼로그·저장 로직 공용), ② 구간단속 진입 TTS `지금부터 ○○킬로 속도 구간단속 ○.○킬로미터 구간입니다.` + 부드러운 `띠링띠링`, 폰 상단 배너·안경 HUD 중앙 `구간단속 ○.○km 남음`, 1km·500m·200m·100m 1회 음성, ③ `내 차종 (톨게이트 통행료)` 선택 — **친환경차 (전기·수소차 · 모델 Y)** 기본(2026년 30% 감면)·내연기관차 1종·경차 50%·화물승합 2~3종 계수, TMAP `totalFare`+고속도로 거리+OSM `barrier=toll_booth`+경로 요금소 결합, `전방 ○○톨게이트입니다. 전기차 기준 통행료는 약 ○,○○○원입니다.` + HUD, ④ `RoadSignAlertPolicy` — OSM `traffic_sign`·`hazard`·`crossing`·`highway=crossing`·`school_zone`·`sharp_curve`·`icy_road`·`falling_rocks`·`steep_incline` + 어린이보호구역 DB 통합 250m 1회 TTS·HUD 표지, ⑤ `IndoorParkingGuard` — OSM 주차장/건물 + accuracy>25m 저속 → 턴바이턴 음성·화살표 차단 + `🅿️ 주차장/건물 내 — 도로 진입 시 안내 시작`, 도로 복귀 즉시 재개, ⑥ 안경테 1회 터치 `voice_report_trigger` → `SpeechRecognizer`(ko-KR) 비프 후 듣기 → `VoiceFieldReportParser`(제한속도 수정·질의/이동식 카메라/어린이보호구역 등록·해제/차선 보정/안내취소) → 암호화 오버라이드 즉시 반영 + 확인 TTS, ⑦ 도보 3분할 시뮬레이션 일치 — `↑ 80m`→50m 안 `↱ 우회전`, `○○까지 ○○m` 목적지 줄(`dstNm`/`dstRem`), 음성 제보 배너 최소화, ⑧ 도보 중앙 3D AR 화살표 — 설정 스위치(기본 ON) + 상대 방위(`wkArA`/`wkArB`)로 y 180~330 원근 3셰브론, ±15° 정면 강조·±60° 회전 | 제보 버튼이 ScrollView 안에만 있어 전면 지도에서 가려지던 문제, 도보 3분할 중앙 목적지 줄·회전 임박 표시가 시뮬레이션과 달랐던 문제, 턴바이턴 음성 콜백(`onStepVoiceAnnouncement`)이 서비스에서 폰으로 전달되지 않던 누락 수정, TMAP 자동차 경로 `totalFare` 미파싱 |
| v3.8 | 39 | 2026-12-18 | **도보 근접 지도 비율 · 점선/실선 경로 · 하단 진행 바** — ① **폰 전면 지도 내비 모드**(지도가 화면 전체, 상단 1~2줄 안내 바 + `종료`, 하단 콤팩트 진행 바), 도보 안내(대중교통 도보 구간 포함) **근접 줌 18.8** ↔ 승차·차량 **주행 줌 16.5** 200ms 틱 부드러운 전환(`PhoneNavMapPolicy`), 내 위치(방향 콘) **화면 가운데보다 32% 아래** 오프셋(`setMapCenterOffset`), ② **도보 파란 원형 도트 점선(•••) vs 차량·대중교통 굵은 파란 실선 + 흰 방향 화살표(▲)** — 공용 `RouteStylePolicy` 구간 분류, 프로토콜 `wkRg`(`walkRanges`)로 안경에 전달, ③ **안경 3분할 미니맵 도보 근접 반경** — 도보 구간이면 17단계·배율 0.5(반경 약 122m, 차량 약 174m의 1.43배) + 건물 윤곽 + 도보 점선, ④ **폰 하단 콤팩트 진행 바**(`NavProgressBarPolicy`·`NavProgressBarView`) — `수산물회센타까지 걷기`·`72번 버스 이동 중` 문구 + `🚶—🚌—▶` 벡터 아이콘 노드·현재 위치 마커·남은 거리/현재 정류장 상세 줄 | 도보 안내에서 지도가 너무 멀어 골목·횡단보도·출구가 안 보이던 문제, 도보·승차 구간이 같은 초록 실선으로 구분되지 않던 문제, 안경 미니맵 반경이 늘 174m로 넓어 보행자에게 부족하던 문제, 하단에 현재 구간 진행을 보여 주는 바가 없던 문제 |
| v3.7 | 38 | 2026-12-18 | **대중교통 자동 승차 인식 · 시작 단계 자동 판단 · 정류장/하차역 안내 문구** — ① **`TransitAutoBoardingPolicy`**(도보 속도 1.4m/s 무시, ≥3.3m/s 연속 2회로 GPS 튐 무시, 실시간 도착 임박 ≤90초·곧 도착·전 정류장 또는 노선 방향 50m 이탈 + 차량 속도 → 승차 확인, 승차 기회당 1회), ② **`NavigationManager` 자동 승차 전환**(도보 대기 스텝 건너뛰고 즉시 `bus`/`subway` 아이콘·남은 정류장 카운트다운·`transitArrivalText` 비움, 확인 TTS `72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.` / `1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.` — `GuidanceAudioPolicy` `QUEUE_ADD`), ③ **`TransitStartStagePolicy`**(시작 시 GPS·속도·정확도·첫 승차 정류장 거리로 `WALK` / `AT_STOP_WAIT`(45m+정확도 보정) / `ALREADY_RIDING`(≥3.3m/s 노선 방향) 판단 — 정류장에 이미 있으면 도보 안내 없이 도착·승차 대기, 차량 이동 중이면 즉시 승차 중으로 시작), ④ **`TransitStopVoice` 문구**(`곧 ○○정류장 지납니다. 하차할 △△정류장까지 N정류장 남았습니다.` · `현재 ○○정류장, 하차할 △△정류장까지 N정류장 남았습니다.` · `현재 ○○정류장, 1정류장 남았습니다. 다음 △△정류장에서 내리세요.`, 지하철 `○○역`·`△△역`, HUD 한 줄 `현재 ○○ 정류장 · 하차할 △△ 정류장까지 N정류장 남음`), ⑤ **`NavigationDemoPlayer`** `bus_board`/`subway_board` 자동 승차 전환 구간(대기 0→28/24km/h, 실시간 `잠시 후`, 확인 음성) | 도보 속도만으로 승차 오인, GPS 1회 튐, 정류장에 이미 서 있는데 `도보로 이동 후…`부터 시작, 정류장 통과 안내에 현재·하차 정류장 이름과 남은 수가 빠지던 문제, 승차 인식 후 대기용 실시간 도착 글이 남던 문제 |
| v3.6 | 37 | 2026-12-18 | **제한속도 제보 · 상호배제 · 경로요약 1회 · 출발 유턴 차단 · 간결 안내 · Heading-Up · 차선 복합/직진** — ① **`[제한속도 제보]`**(현재 위치·도로명 표시, `30~110` 빠른 선택 + 직접 입력 → 반경 150m·도로명·카메라 ID 오버라이드 암호화 영구 저장, `currentLimitKmh`·HUD 원형 배지·과속 판정 즉시 반영, `SpeedLimitSource.USER_OVERRIDE` 최우선), ② **`[이동식 카메라 제보]`**(GPS·진행 방위·제한속도 저장 → 내장 DB와 병합, HUD `이동식 단속카메라` 배지 + `띠링띠링`·음성 경고), ③ **실제 길안내 ↔ 가상 테스트 엄격 상호 배제**(`NavigationModeArbiter` — 전환 시 상대 모드·TTS 큐·핸들러 완전 정리, 레이스 틱 차단), ④ **경로 요약 출발 1회**(`RouteSummaryGate` — 재탐색·재계산에서 재발화 금지), ⑤ **출발 위치 정교화 + 주차장 유턴/좌회전 차단**(`DeparturePositionFilter` 정확도 ≤25m 3회 연속 수렴, `GpsMovementGate` 누적 25m·1.5m/s, 도로 매칭 안정 시 15m, `DepartureUturnGuard` 출발 전 유턴 무조건 차단·반경 60m 저속/방위 불안정 차단), ⑥ **안내 문구 `좌회전입니다.`/`우회전입니다.`/`직진입니다.`/`유턴입니다.` 통일 + 빈도 1~2회**(직진은 50m 안 1회, 도보 한 회전/스텝당 최대 2회), ⑦ **Heading-Up 지도**(`HeadingUpPolicy`, 폰 osmdroid `setMapOrientation` 100ms 부드러운 회전·안경 HudView 방위 평활, 정지·데드밴드 중 직전 유효 방위 유지), ⑧ **차선 버그 수정**(겸용 차로 `SR`/`SL` → `↑↱`/`↑↰` 복합 파싱·전송·렌더링, 직진 안내 중 직진 가능 차로 전체를 균형 있게 권장 + `모든 차로 직진`/`직진 가능 차로` 라벨, 현재 스텝 기준 차선 선택), ⑨ **`[추천 도로]` ↔ `[자주 가는 경로]` 버튼**(선택 영구 저장, `FrequentRouteStore` 목적지별 도로명·좌표 셀 주행 이력, 대안 후보 중 일치도 최고 선택·이력 없으면 추천 폴백 안내), ⑩ **집/회사 원터치 저장 강화**(`[🏠 집으로 저장]`·`[🏢 회사로 저장]` 버튼, `PlaceFrequencyStore` 자주 검색·도착 이력 2점 이상 후보 제안 배지, 미저장·선택 목적지 있으면 탭 한 번 저장), ⑪ **집/회사 도착 규칙**(`ArrivalSpeechPolicy` — 등록 집/회사 120m 안 목적지·도착 반경 100m, `집에/회사에 도착하였습니다.` + `안내를 종료합니다.`, 일반 목적지는 `도착하였습니다. 안내를 종료합니다.`), ⑫ **과속 경고음 부드럽게**(`WarningChimeSynth` G5→B5 1kHz 이하, 진폭 0.36 −8.9dBFS, 18ms 코사인 어택·60ms 자연 감쇠·2배음 10%) | 4차선 겸용(직진+우회전)이 우회전만 표시되고 직진 안내 중 우회전 끝차선만 강조되던 차선 버그, 내비·가상운전 겹침, 재탐색마다 경로 요약 반복, 출발 직후 주차장 유턴/좌회전 오안내, 도보·직진 과다 안내, 지도 고정·정지 중 0° 튐, 제한속도·이동식 카메라 현장 제보 수단 부재, 집/회사 도착 반경이 좁아 주차장 진입만으로 도착하지 않던 문제, 날카로운 고주파 경고음 |
| v3.5 | 36 | 2026-12-18 | **하단 3분할 왼쪽 아이콘 동적 변경 + 대중교통 실시간 도착 안내** — 구간 아이콘(`iconMode`: driving 승용차 · walking 사람 · bus 버스 · subway 지하철, 벡터 도형), **실시간 도착 HUD 한 줄**(`72번 · 3분 후 도착` / `1호선 인천행 · 2분 후`) + **음성**(`약 3분 후 72번 버스 도착 예정입니다.` / `약 2분 후 1호선 인천 방면 열차 도착 예정입니다.`, 1분 이하 `잠시 후`, `QUEUE_ADD` 로 앞 안내 유지, 승차 기회당 1회), 가상 대중교통 테스트에 정류장 도착·환승(1호선)→지하철 흐름 반영 | 3분할 왼쪽 아이콘이 항상 승용차로 고정돼 이동 수단을 알 수 없던 문제, 정류장/역에서 실시간 도착이 음성·HUD 글자로 나오지 않던 문제 |
| v3.4 | 35 | 2026-12-18 | **GPS 정지 데드밴드·실내 좌회전 차단·도보 GPS 정밀화** — 저속(<0.8m/s) 실내 좌표 흔들림을 데드밴드(정확도 최대 30m)로 무시하고, 출발 직후 실제로 이동(속도 ≥0.8m/s·12m)하기 전에는 스텝 전진·임박 회전(`좌회전입니다.`) 음성을 보류(`GpsMovementGate`), 도보 안내 중 600ms·`GRANULARITY_FINE`·`WaitForAccurateLocation` + `TYPE_ROTATION_VECTOR` 센서 방위·방위 평활(`WalkHeadingFilter`), **장소 검색 직후 `[🧪 가상 테스트]` 즉시 시작**(`DemoStartPolicy` — 켜져 있던 길안내는 먼저 조용히 끝냄), **대중교통 승차 안내**(`TransitBoardingRules` — `도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요.` / `인천역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요.`, 지하철 방면 `transitDirection`) | 제자리에 있는데 `좌회전입니다`가 먼저 나가던 문제, 장소 검색 후 가상 테스트가 안 되고 길안내 후 경로 취소를 해야만 풀리던 문제(숨은 길안내가 버튼을 막음), 도보 저속 화살표 튐·대중교통 시작 직후 승차 노선 안내 부재 |
| v3.3 | 34 | 2026-12-18 | **보안·정리 패치** — API 키 `EncryptedSharedPreferences`(AES256_SIV 키 이름/AES256_GCM 값·MasterKey) 암호화 저장 + v3.2 이하 평문 키 자동 이전·삭제, `allowBackup=false`·백업 규칙(sharedpref 전체 제외), 평문 HTTP 기본 금지(폰 `swopenAPI.seoul.go.kr` 한 도메인만 허용)·안경 `WRITE_SECURE_SETTINGS` 제거, 금융·인증 알림 미러링 기본 차단(`NotificationMirrorFilter`) | 기존 평문 SharedPreferences 의 API 키·금융 인증 알림이 안경으로 새던 위험, 전 도메인 평문 허용·과도한 권한·백업 노출 정리 |
| v3.2 | 33 | 2026-12-18 | **차선 밑줄·요약 라벨 · 다다음 회전 예고** — 차선 화살표 위 1줄 요약(`오른쪽 1개 차로`·`왼쪽 2개 차로`·`오른쪽 2개 차로`·`전체 N개 차로`), 권장 차선 아래 굵은 밝은 초록 밑줄 바(`#00FF66`, 3px, 이어진 차선은 하나로 이은 바), 현재 회전을 지나 400m 안에 이어지는 회전의 `이어서 110m ↰` 예고(폰 `NextTurnPreviewPolicy` · 프로토콜 `ntMv`/`ntD`) | v3.1까지 권장 차선이 화살표 굵기·명암만으로 구분돼 한눈에 어려웠고 가까운 다음 회전을 미리 알 수 없던 문제 |
| v2.0 | 2 | 2026-12-16 | 한국어 개조판 시작: 차량·도보·대중교통 3모드, 과속 경고 HUD+TTS, 주요 지점 요약 HUD | OSM/Nominatim만 사용(한국 POI·대중교통 실시간 API 없음) |
| v2.1 | 3 | 2026-12-16 | 네이버 지도(타일·주소·차량 경로) + 공공데이터(TAGO 버스·서울 지하철) 실시간 도착, 출처 표기 | 정적 지도 이미지 깨짐, 실시간 필드 미전달, 버스 노선·지하철 호선 매칭 오류 수정 |
| v2.2 | 4 | 2026-12-16 | 안경 음성 목적지 인식·수단 선택 후 출발 | 샘플 키 안내 문구 제거(사용자 발급 키만 사용) |
| v2.3 | 5 | 2026-12-16 | 대중교통 현재 정거장 추적·TTS, 도보 1m 카운트다운·8방향 벡터 화살표, 회전 지점 랜드마크, 차선 안내 | 한국어 템플릿 바인딩 오류, 차선 방향 토큰·OSM turn:lanes 처리 보강 |
| v2.4 | 6 | 2026-12-16 | TMAP POI 검색, 실내 GPS, 기본 엔진 TMAP, 후원 링크 설정 | 실기기 테스트에서 나온 오류 4건 수정(아래 참고) |
| v2.5 | 7 | 2026-12-16 | 안경 음성 검색에 TMAP POI 검색 연결(현재 위치 중심) | 음성 검색이 여전히 Nominatim을 쓰던 버그 수정 |
| v2.6 | 8 | 2026-12-16 | 대중교통 하차·환승 도보 안내, 지상 도보 구간 자동 도보 내비 전환, 음성 명령 "경로 취소·재검색" | 폰에서 내비 시작 시 안경 음성 질문이 다시 뜨던 문제 수정 |
| v2.7 | 9 | 2026-12-16 | 출발 도보 내비 즉시 시작, 대중교통 여정 요약(도보 240m → 72번 버스(5정거장) → …), "경로 취소" 버튼 상단 고정, LocationManager 대체 위치 + GPS 수신불량 표시 | 초기 도보 구간이 30초 쿨다운까지 펼쳐지지 않던 문제, 실내에서 위치가 0으로 남던 문제 |
| v2.8 | 10 | 2026-12-16 | 지하철 GPS 음영 시간기반 안내(시간추정·하차 임박 TTS), GPS 수신불량 기준 완화(200m·60초), 안경 상태줄 y=32 조정, 과속 단속 카메라 전방 안내 + 과속 시 띠링띠링, TMAP 제한속도 우선, 타일 7일·제한속도 30분 TTL 자동 현행화 | 하차 안내 조건 정리, 카메라 정지·방위 없음/통과 판정 보강, TMAP 제한속도 실패 시 Overpass 대체 |
| v2.9 | 11 | 2026-12-16 | 대중교통 다중 경로 선택(버스/지하철/버스+지하철, ⚡ 최단시간·🔄 최소환승, 요금·환승 수, 중복 제거 최대 5개), 폰 경로 선택 목록 + 선택 경로로 안내 시작, 후보별 첫 승차 정류장/역 실시간 도착 시간 | 후보 일괄 보강에서 실시간 조회를 분리해 목록 지연 방지, 중지 후 목록 재조회 중복 정리 |
| v2.10 | 12 | 2026-12-16 | 안경 상단 여백 확대: 상태줄 y 32→60, 내용 시작 66, 과속 배지 46→74, 나침반·지도·요약·회전 알림을 상태줄 아래로 정리 | 상태줄이 안경 상단 시스템 바와 겹치던 문제(32로도 부족), 회전 알림 오버레이가 상태줄을 덮던 문제 |
| v2.11 | 13 | 2026-12-16 | 안경 지도 **윤곽선 모드**(건물·도로 1px 초록 윤곽선, 바탕·안쪽은 완전 검정/투명), 목적지 없을 때 **안전운전 모드**(속도·제한속도·전방 카메라 패널), 도보 지도 zoom 18 + 진행방향 중심, 폰 화면 **안경전송 진단**(대수·갱신 지연) | 무료 CartoDB 타일이 키 요구 안내 이미지를 200으로 반환(→ OSM 우선 + 타일 캐시 폴더 분리), 실행 중 좌표가 없을 때 위치 수신 재등록 누락 |
| v2.12 | 14 | 2026-12-16 | **자동 음성 질문 제거**(안전운전 모드로 조용히 시작, 탭할 때만 음성 검색), Route/Step 수신 시 자동 음성 질문 정리, 폰에서 목적지·대중교통 경로 선택 시 음성 듣기 즉시 정지, 안경 **요약 HUD 대중교통 총 요금**(`· 1,500원`) + 폰 경로 정보 `총 요금` | 안경 시작 직후·폰에서 경로 설정 후에도 `목적지를 말씀하세요`가 계속 뜨고 폰 음성 재시도가 멈추지 않던 문제 |
| v2.13 | 15 | 2026-12-17 | 화면 단순화: 안경 **상세 차선 막대 제거**(직진·일반 도로는 차선 안내 없음), **주요 교차로에서만 작은 차선 박스** 하나(`1·2차선`, 높이 20f·1.5f 테두리), 교차로 판단에서 완만한 꺾임·차선 유지·합류 제외 | 차선 막대·차선 문구 줄이 지시·랜드마크·알림 영역을 밀어내 화면이 복잡하던 문제 |
| v2.14 | 16 | 2026-12-17 | 차량 내비 **화면 하단 작은 화살표 박스**(안내 교차로 300m 안에서만, 차선 문구 없음), 지도 **주요 건물만 표시**(`majorOnly`: 도로+큰 건물 윤곽선), 폰 설정 **과속 시 경고음만(띠링띠링)** | 자잘한 건물·글자 윤곽선이 운전 시야를 가림, 과속 상세 TTS가 길어 경고음만 원함 |
| v2.15 | 17 | 2026-12-17 | **경찰청 공식 무인교통단속카메라 DB 내장**(전국 31,073곳, 지하·터널·오프라인 0ms), **구간단속** 시점→종점 추적·남은 거리 표시, 도로 제한속도 등급 선택·`KR:urban` 파싱, 방향/교차로 오탐 필터, **Balni 브랜딩** | OSM 단속카메라 누락·제한속도 오류, 이면도로 `elements[0]` 잘못 채택, 구간단속 미표시, 앱 이름·실행 화면 표출 |
| v2.16 | 18 | 2026-12-17 | **🏠 우리집·🏢 회사 저장·원터치 버튼**(검색창 아래 카드, 탭=현재 이동수단으로 바로 안내, 길게=변경/삭제), **안경 음성 `집/우리집/회사`/`회사로` → 저장 좌표 직행**, **안경 지도 주요 지점 라벨**(관공서·역·주요 교차로·유명 지점 최대 5곳, OSM Overpass+위키백과+TMAP 보강, 300m/60초 갱신, 500m 격자 30분 캐시) | 저장 위치를 음성·한 번 탭으로 못 쓰던 문제, 건물을 전부 그려 위치 파악이 어렵던 문제(주요 지점만·겹침 회피·12자 이름) |
| v2.17 | 19 | 2026-12-17 | **폰 앱 `연결 끊기` 토글**(스트리밍 중 버튼이 빨간 `연결 끊기`로 바뀌어 폰에서 안경 연결 해제), 끊을 때 내비·SPP 서버/안경 세션·위치 수신·전경 알림·WakeLock·블루투스 TTS 오디오까지 정리, 안경 상태줄 `안경 미연결` 표시, `스트리밍 시작`으로 재연결 | 스트리밍 중 버튼이 `스트리밍 중`으로 잠겨 폰에서 연결을 끊을 수 없던 문제, 알림 리스너가 서비스에 바인딩되어 `stopService()`로는 소켓이 닫히지 않던 문제(보안 RFCOMM 서버 미종료 포함) |
| v2.18 | 20 | 2026-12-17 | **도로 단선 지도**(주행·대중교통 타일에서 건물 0개, 도로 채움색만 1px 단선, 도로 테두리 이중선·지도 글자 제거, 주차장·광장 제외, 가시·파편 정리), 주요 지점 **단선 마름모 + 짧은 이름**(최대 5곳), 교차로 화살표 박스는 300m 안에서만 | 건물을 모두 그려 지도가 어지럽던 문제(중·대형 아파트·상가 블록까지 남음), 도로가 양쪽 테두리 두 줄로 겹쳐 보이던 문제 |
| v2.19 | 21 | 2026-12-17 | **우리집·회사 저장 버그 수정**(저장/변경 시트를 커스텀 목록으로 교체, 스트리밍 전에도 현재 위치로 저장 — Fused·LocationManager 마지막 위치 + 1회 현재 위치 요청), **🕒 최근 검색 최대 10개**(검색 결과 선택 시 최신순 저장·중복 제거·10개 유지, 검색창이 빈 채 탭하거나 `🕒 최근 검색` 버튼으로 표시, 탭=목적지 선택, 길게=기록/전체 삭제) | `AlertDialog`에 `setMessage`+`setItems`를 함께 지정해 `📍 현재 위치로 저장`·`🔍 장소 검색해서 저장` 항목이 표시·탭되지 않아 **우리집/회사 저장 자체가 불가능**하던 문제, 스트리밍 시작 전에는 `service.getLastLocation()`이 0이라 저장이 거부되던 문제 |
| v2.20 | 22 | 2026-12-17 | **순수 경로선 HUD 모드**(배경 지도 타일 0장, 검정 바탕에 경로선·현재 위치 화살표·주요 지점 최대 5곳·회전 안내·속도/제한속도만; 폰 설정 `지도 표시 방식`), **교차로 자동 줌인**(다음 회전 250m 이내 1단계 확대 — 차량 16→17·도보 18→19, 280m 히스테리시스로 복귀), **시선 정중앙 비우기**(안내·회전 화살표는 상단 30% 띠, 알림·안전운전 패널·하단 화살표는 70% 아래, 상태줄 y=60 유지, 중앙 회전 경고 오버레이도 상단 띠로) | 회전 경고 오버레이가 화면 정중앙을 덮던 문제, 지도·안내가 운전 시야 핵심 영역을 가리던 문제 |
| v2.21 | 23 | 2026-12-17 | **도보 지도 확대**(타일 줌 18→19 + 캔버스 1.6배 = v2.20 대비 건물 3.2배·교차로 4배, 확대 해상도에서 윤곽선 재추출, 타일 캐시 바이트 40MB 기준), **도보 회전 화살표 상자**(하단 가장자리 78×78 + 남은 거리, **다음 회전** 기준 — 폰이 `nMv/nIn/nLm` 전송), **도보 음성 안내**(120m `직진 80미터 후 우회전입니다`·50m `30미터 앞 좌회전입니다`·18m `지금 우회전하세요`·곧은 길 100m 단위·목적지 40m, TTS 설정 존중), **업데이트 확인·안경 자동 펌업**(GitHub `apk-latest`의 `VERSION_CODE=23`/`VERSION_NAME=2.21`·`sha256.txt`, `Accept-Encoding: identity` SHA-256 대조, FileProvider 설치, `version_info`→`apk_start/chunk/end`→안경 SHA-256 검증→`apk_result`, 자동 펌업 스위치 기본 ON) | 도보 화살표가 이미 지나온 회전을 가리키던 문제(스텝 maneuver=스텝 시작 회전), 도보 음성이 스텝 변경 때만 `안내문장, 스텝길이`를 읽어 "직진 몇 미터 후 회전"이 없던 문제, 확대 시 윤곽선 뭉개짐·지도 글자 윤곽선 부활 |
| v2.22 | 24 | 2026-12-17 | **운전 안내 8종**: 구간단속 **평균 속도**·**어린이보호구역 내장 DB**(공식 표준데이터 12,400곳) 경고·과속 허용 속도(+0/+10/+15/+20)·**주변 주유소 최저가/LPG/전기차**(오피넷 공식 API·TMAP 대체)와 **지도 위 가격 라벨**·**도착 전 주차장**·**2시간 휴식 알림**·**경유지 3곳**·**이동식 카메라 제보(30일)** / 안경 **1터치 메뉴**·**좌우 위치 조정**·**배터리 표시·20% 알림**·**고속 자동 줌아웃**·**음성 검색 10곳 스와이프**·**음성 듣는 중 터치 취소** | 오피넷 API가 KATEC 좌표만 받아 그대로는 조회할 수 없던 문제(KATEC 변환 + 이름 매칭으로 지도 좌표 확보), 어린이보호구역 표준데이터 지정여부 결측(13,597건)을 미지정으로 오해해 851곳만 남던 문제(→ 12,400곳), 경유지를 라우팅 엔진에 넘기지 못하던 문제(TMAP `passList`·OSRM·네이버·Google 4곳 모두 지원) |
| v2.23 | 25 | 2026-12-17 | **길안내 시작·종료 음성 안내**: 시작 시 `길안내를 시작합니다.`, 종료(도착·폰 중지·안경 경로 취소·음성 종료) 시 `길안내를 마칩니다.` 한 번씩 | 리라우팅·도착 뒤 중지·연속 중지·연결 해제에서 중복 발화, 폰 내비 TTS와 음성 대화 TTS가 종료 문구를 겹쳐 읽던 문제 |
| v2.24 | 26 | 2026-12-17 | **티맵식 단계별 음성 길안내**(교차로마다 >800m·500·300·100·임박 5회), **제한속도 정확도**(보호구역→구간단속→전방 카메라→OSM 방위 일치→TMAP 등급 검증), **티맵식 과속 경고음**(AudioTrack 3연음 상승 `삐-비-빅!`·2음 `띠-링!`), **교차로 집중 지도**(회전 150m 안 교차로만 5배 확대), **도착 시 안내 자동 종료**(`목적지에 도착하였습니다.` + `안내를 종료합니다.`) | `우회전, 1.2킬로미터 후` 역순·스텝당 1회 발화, 옆 골목·고가 링크 제한속도 오표시, 단조 벨 경고음, 도착 후에도 내비·HUD 가 남아 있던 문제 |
| v2.25 | 27 | 2026-12-17 | **내비안내 테스트(가상 체험) 버튼**(차량·대중교통·도보 3모드 22~25초 시나리오 — 우회전 접근·150m 교차로 집중 지도·어린이보호구역 30km/h·38km/h 과속 경고음·정거장 카운트다운·도보 1m 안내·도착 4초 뒤 자동 종료, 안경 HUD 동시 스트리밍), **안경 HUD 경고를 하단 내비 안내 바로 위 한 줄 밴드로 이동**(보호구역·카메라·구간단속·과속 통합, 상단 띠·중앙·하단 안내와 겹침 0건), **안경 1터치 = 음성 명령**(안내 중 터치하면 바로 듣기, "안내취소·내비취소·길안내 종료" 등 띄어쓰기 무관 인식, 터치 메뉴는 길게 누르기로) | 어린이보호구역 배너가 지도·안내 글자와 겹치던 문제, 내비 중 안경 1터치가 메뉴만 열어 음성 취소가 두 번 필요하던 문제 |
| v3.1 | 32 | 2026-12-18 | **대중교통 정류장 전·후 음성 안내** — 승차 후 정류장을 지나기 **전** `다음 정류장 ○○입니다. 남은 정류장 3개 남았습니다.`(300m 전)와 **지난 직후** `○○ 지났습니다. 남은 정류장 2개 남았습니다.`, 하차 정류장은 `이번 정류장 ○○에서 하차하세요.`, 지난 뒤 1개 남으면 `다음 정류장에서 하차하세요. 남은 정류장 1개 남았습니다.` (`TransitStopVoiceRules`/`TransitStopVoiceTracker` — 정류장 인덱스 기반 중복 방지, GPS·GPS음영 시간추정·가상 테스트 공통) | v3.0까지는 정류장에 도착한 순간 한 번만 읽고 지나간 뒤에는 아무 말도 없던 문제, 가상 대중교통 테스트가 `하차까지 N정거장`만 읽던 문제 |
| v3.0 | 31 | 2026-12-18 | **하단 3분할 AR HUD**(레퍼런스 사진 구도 — 상단 2/3 완전 비움, 하단 1/3 3열: 왼쪽 원형 속도 아크 게이지·원형 제한속도 표지·자동차+도착 예정 시각 `HH:MM`, 가운데 차선 화살표 열 `↑ ↑ ↱`(활성 `#00FF66` 굵게 ↔ 비활성 `#2A7A45`)·회전+거리 `280m`·도로/진입 안내명+배지, 오른쪽 건물 없는 초미니 경로 지도·카메라/신호 점), **도착 예정 시각**(`etaMinutes`/`eta` — `EtaEstimator`), **기본 모드 = 3분할**(안경 터치 순환으로 기존 전체 모드 유지, 폰 설정 `3분할 AR HUD (기본)`) | 상태줄·경고·회전 경고가 상단 2/3 운전 시야를 가리던 문제, 도착 예정 시각·차선 구분·초미니 지도가 없던 문제 |
| v2.28 | 30 | 2026-12-18 | **지하차도 vs 우측 옆길**(TMAP turnType 119·123·130 + facilityType 4 + OSM tunnel 근접 — 안경 배지 `지하차도 진입`/`지하차도 우측 옆길`, 음성 `지하차도로 진입하세요.`/`지하차도 옆길로 가세요.`), **좌우회전 차선 박스**(OSM turn:lanes 또는 한국 표준 기본값 — 하단 회전 화살표 옆 `[↰][↰][ ][ ]`/`[ ][ ][ ][↱]`, 프로토콜 `laneTurns`), **띠링띠링 과속 경고음**(C6→E6 두 쌍) + **원형 제한속도 표지+현재 속도**(과속 시 진함↔보통 점멸), **고속도로 진입/진입 주의**(turnType 101~103·111~113, OSM motorway_link 300m 근접 — 배지/하단 경고 밴드+짧은 음성), **안내 종료 후 하단 모드 유지** | 지하차도와 옆길을 구분하지 못해 직진만 안내하던 문제, 하단 회전 표시에 차선 정보가 없던 문제, 단조 경고음·제한속도 글자만 있던 속도 표시, 서인천IC 같은 병행 구간에서 고속도로 진입 여부를 알 수 없던 문제, 안내가 끝나면 하단 모드가 전체 모드로 풀리던 문제 |
| v2.27 | 29 | 2026-12-18 | **방향전환 2단계 음성**(방향전환 스텝만 · 일반도로 300m 전 `약 300미터 앞 좌회전입니다.` → 50m 안 `좌회전입니다.` · 고속도로 500m/150m · IC/JC 분기 1km · 직진·출발·도착 무음), **고속도로 구분**(TMAP roadType·도로명·안내문구 판별 — 안경/폰 `고속도로` 배지, 고속도로 제한속도 보정 80 미만 폐기→100, IC/JC 집중 확대 5배→2배), **정밀 GPS 맵 매칭**(800ms 고정밀 수신, 경로선 스냅 — 15~30m 오차 흡수, 거리는 경로 누적거리, accuracy 35m/점프/정차 흔들림 필터, 정차 중 방위 고정, 이탈은 스냅 옆거리 50m), **차량 화살표 = 안내 방향**(맵 매칭 접선 방위 — 직진 정면 0°, 좌/우 안내 부호 우선), **안경 지도 미니멀 재정리**(건물 윤곽 110~165 · 도로 2단 132/62 · 잔건물 제외 최대 10덩어리 · 이름표 4곳) | 회전마다 다섯 번·직진까지 읽어 시끄러웠던 문제, GPS 15~30m 오차로 화살표·거리가 튀고 정차 중 지도가 도는 문제, 화살표가 안내 아이콘과 반대로 꺾일 수 있던 문제, 지도가 눈에 어지러웠던 문제 |
| v2.26 | 28 | 2026-12-17 | **자차 화살표가 좌·우회전에 맞춰 회전**(경로 접선 = 진행 방향, 회전 150m 안에서 다음에 빠져나가는 길 쪽으로 부드럽게 꺾임 — 좌회전 왼쪽·우회전 오른쪽, 최대 ±50°, 교차로 집중 모드에서는 거리 무관), **가상 테스트 버튼을 `길안내 시작` 바로 옆으로** 이동 + **목적지 기반 가상 주행**(검색한 목적지까지 실제 `RouteResult` — 차량/대중교통/도보 — 를 25~35초 압축 타임라인으로, 실좌·우회전·방면·정류장·노선·전방 카메라·어린이보호구역 DB 그대로, 지도도 진행 방향으로 회전), **과속 경고음을 티맵/네이버 스타일의 부드러운 차임으로**(A5→C#6→E6 · G5→D6, 12ms 코사인 어택 + 30ms 여운 + 2배음 15% = −4.7dBFS 클리핑 0) | 화살표가 늘 위를 가리켜 회전 방향을 알 수 없던 문제, 가상 테스트가 고정 샘플 경로만 돌던 문제, 2kHz 대역 3연음이 작은 안경 스피커에서 날카롭던 문제 |

---

## v2.0 — 한국어 개조판 시작 (versionCode 2, 2026-12-16)

**커밋**: `a0ea0c2` KR edition: driving/walking/transit modes, overspeed HUD+TTS alert, key-points summary HUD, Korean UI, CI APK build

- 출처: [chartmann1590/Rokid-Maps](https://github.com/chartmann1590/Rokid-Maps)를 포크·개조.
- **한국어 UI**, **차량 · 도보 · 대중교통** 3가지 이동 수단 선택.
- **과속 경고**: 제한속도(OSM Overpass 조회) 초과 시 안경 HUD 깜빡이는 과속 배지 + 속도 강조, 폰 빨간 배너 + TTS 경고(12초 간격, 설정에서 끄기 가능).
- **주요 지점 요약 HUD**: 출발·주요 회전·환승·도착을 요약(폰 카드 + 안경 HUD `전체 → 코너 → 요약`), TTS 요약 안내.
- **알려진 제한**: OSM/Nominatim만 사용 — 한국 POI 상호 검색과 대중교통 실시간 정보 API 미지원.
- 참고: GitHub App 권한상 `.github/workflows/`에 빌드 워크플로를 직접 둘 수 없어 `docs/github-workflow-build.yml`에 원문만 보관.

## v2.1 — 네이버 지도 + 공공데이터 실시간 (versionCode 3, 2026-12-16)

**커밋**: `5eebe76` (기능) · `a3676e9` (수정) · `bfcfc00` (문서) · `9ec0f2a` (수정)

### 추가
- **NAVER Cloud Platform Maps** 연동(공식 REST API `maps.apigw.ntruss.com`만 사용):
  - **Static Map 타일 프록시**(`z/x/y` → `center`+`level`+`scale=2` PNG), 실패·한도 초과·키 없음 시 CartoDB Dark Matter로 자동 대체.
  - **Geocoding 주소 검색**(결과 없으면 Nominatim 대체).
  - **Directions 5 차량 경로**(`option=traoptimal`)의 `summary`·`path`·`guide`를 turn-by-turn 안내로 변환.
  - 폰 `경로 API 설정`에 Client ID / Client Secret 입력.
- **대중교통 실시간 도착·출발 시각**
  - 구간별 출발·도착 시각을 폰 안내·주요 지점 요약·안경 HUD에 표시(API가 시각을 주지 않으면 현재 시각 + 누적 소요시간으로 계산).
  - **버스**: 공공데이터포털(data.go.kr) 국토교통부 TAGO — 승차 정류장 좌표 기반 주변 정류소·도착 예정 조회.
  - **지하철**: 서울 열린데이터광장 실시간 도착(`swopenAPI.seoul.go.kr`).
  - 키가 없거나 조회 실패 시 예정 시각만 조용히 표시.
  - 프로토콜에 `realtime` 필드 추가, 안경 HUD 대중교통 상태줄 표시.
- 저작권·데이터 출처 표기 섹션 추가. 어떤 API 키도 소스·APK·저장소에 하드코딩하지 않음.

### 오류 발견·수정
- 네이버 Static Map 이미지를 텍스트로 읽어 PNG가 깨지던 문제 → 바이너리 안전 원시 바이트 다운로드 + API 오류 메시지 정리 (`a3676e9`).
- `realtime` 필드가 안경의 `step`/`steps_list` 메시지로 전달되지 않던 문제 → 전달하도록 수정 (`a3676e9`).
- 버스 노선번호 부분 일치로 다른 노선이 잡히고(예: `2`가 `402`에 매칭) 서울 지하철 호선 코드(1001~1009) 매핑이 틀리던 문제 → 노선번호 정확 일치(앞자리 0 제거, 3자리 이상만 부분 일치 허용)와 호선 코드 매핑 수정 (`9ec0f2a`).
- README가 실행되지 않는 Actions 안내를 가리키던 문제 → v2.1 릴리스 자산 링크로 수정 (`bfcfc00`).

## v2.2 — 안경에서 음성으로 목적지 말하기 (versionCode 4, 2026-12-16)

**커밋**: `d9a6b3c` (기능) · `f08ac58` (문서)

### 추가
- 안경 앱을 켜고 폰과 연결되면 경로가 없을 때 **"목적지를 말씀하세요"** 라고 묻고 바로 안내 시작.
- 폰이 블루투스 SCO 마이크(안경 마이크, 실패 시 폰 마이크)로 목적지를 듣고 네이버 Geocoding → Nominatim으로 검색.
- TTS: `"○○○ 찾았습니다. 안내를 시작할까요? 차량, 대중교통, 도보 중 말씀해 주세요."` — `차량/자동차/대중교통/버스/지하철/도보/걷기/시작/네/취소` 음성 명령 처리.
- 안경 HUD 음성 패널(`듣는 중` → `찾는 중` → `확인`+수단 표시): 한 번 탭=수단 변경/다시 듣기, 길게 누르기=출발, 두 번 탭=앱 종료.
- Android 14+ 포그라운드 서비스 `microphone` 타입 + `RECORD_AUDIO` 권한.
- 프로토콜: `voice_start` / `voice_action`(안경→폰), `voice_prompt`(폰→안경).

### 문서·정리
- 샘플 키 안내 제거 — 사용자가 직접 발급한 키만 사용 (`f08ac58`).

## v2.3 — 대중교통 정거장·도보 정밀·랜드마크·차선 (versionCode 5, 2026-12-16)

**커밋**: `d7450d9` (기능) · `3795139` · `c011e82` · `8fbaa0e` (수정·보강)

### 추가
- **① 대중교통 현재 정거장/역 안내**: TMAP(`passStopList.stationList`)·ODsay(`passStopList.stations`)·Google(`transit_details`)의 경유 정류장 목록을 읽어 GPS 150m 진입(뒤로 돌아가지 않는 커서)으로 현재 정류장 판정. 폰 초록 배너 + 안경 HUD 한 줄, 정류장마다 TTS 1회(이번 역/다음 역 하차/하차 정류장).
- **② 도보 정밀 안내**: 다음 지점까지 1m 단위 1초 갱신, 도보 스텝 전환 반경 15m(차량 150m, 대중교통 승차 60m). 방향 화살표를 Canvas 벡터 도형(8방향 + 회전교차로)으로 그려 유니코드 글리프 깨짐 제거. OSRM·TMAP 보행자·Google maneuver를 8방향 키로 정규화.
- **③ 회전 지점 대표 상점/건물**: 회전 지점 50m 내 대표 상점·건물을 NCP Reverse Geocoding(건물명) + OSM Overpass(`shop/amenity/office/building`)로 백그라운드 조회·캐시. 없거나 실패하면 표시하지 않음.
- **④ 차선 안내**: OSRM `intersections[].lanes`, 없으면 회전 지점 30m 안 도로의 OSM `turn:lanes`로 보강, 둘 다 없으면 차선 표시 숨김(지어내지 않음). 안경 HUD 차선 칸(이번 회전 가능 차선 밝은 녹색)과 `1·2차로 좌회전 가능` 문구.

### 오류 발견·수정
- 대중교통 안내 TTS의 한국어 문자열 템플릿 바인딩 오류(`$name에서`가 잘못 해석됨) → `${name}에서`로 수정 (`3795139`).
- 차선 방향 정규화가 `_` 토큰을 처리하지 못하고 회전별 `turn:lanes` 유효성 처리가 부족하던 문제 → 보강 + Overpass 대체·백오프 추가 (`8fbaa0e`).
- 차량 거리 20m 미만이 10m 단위로 반올림되던 문제 → 20m 미만은 정확히 표시, Overpass 쿼리 정리 (`c011e82`).

## v2.4 — 실기기 테스트 오류 4건 수정 (versionCode 6, 2026-12-16)

**커밋**: `a642e4a` v2.4: TMAP POI search, indoor GPS fix, default TMAP engine, KakaoPay support link

실기기 테스트에서 보고된 문제를 수정했습니다.

1. **한국 식당 검색이 0건이고 멈춘 것처럼 보임** (예: `도화갈비`)
   - 원인: `MainActivity.performSearch`가 네이버 Geocoding/Nominatim만 호출.
   - 수정: `TmapClient.searchPoi`(TMAP POI 통합검색 `/tmap/pois`) 추가, 네이버 주소 검색 보강(30m 내 중복 제거), 결과가 없을 때만 Nominatim 대체. 검색창 바로 아래 `searchStatusText`로 `검색 중...` / `검색 결과 N개 · TMAP` / `검색 결과가 없습니다` 즉시 표시.
2. **실내에서 안경이 `GPS 대기 중...`에 멈춤**
   - 원인: `HudStreamingService`가 `PRIORITY_HIGH_ACCURACY`만 요청하고 `lastLocation`을 쓰지 않음.
   - 수정: 시작 시 `lastLocation` 즉시 반영, `PRIORITY_BALANCED_POWER_ACCURACY`(Wi-Fi·기지국) 함께 요청, 안경이 새로 연결되면 최신 상태를 즉시 재전송.
3. **기본 경로 엔진이 Google Directions에 고정**
   - 원인: Google 키 없이 Google 엔진이 실패.
   - 수정: TMAP 키가 저장돼 있으면 TMAP을 자동으로 기본 선택(`effectiveProvider`를 `RoutingEngine`에도 적용).
4. **원작자 후원 링크(`buymeacoffee.com/charleshartmann`) 제거**
   - 코드·README·FUNDING.yml에서 삭제하고, `경로 API 설정`에서 바꿀 수 있는 후원 링크(기본값: 카카오페이 송금 링크)로 교체.

## v2.5 — 안경 음성 검색에 TMAP POI 연결 (versionCode 7, 2026-12-16)

**커밋**: `9fffdcb` v2.5: voice destination search uses TMAP POI search with current location center

### 오류 수정
- 안경 음성 목적지 검색(`VoiceNavigator.searchDestination`)이 여전히 `Nominatim`만 사용해, 폰 검색에서는 되던 장소가 음성 검색에서는 실패하던 문제 → `TmapClient.searchPoi`(최대 5건)를 먼저 호출하고 현재 위치(`lastLat`/`lastLng`)를 `centerLat`/`centerLon`으로 넘겨 가까운 장소가 먼저 나오게 수정. TMAP 결과가 없거나 키가 없으면 네이버 주소 검색 → Nominatim 순으로 대체.
- `lastLat`/`lastLng`를 `@Volatile`로 만들고 `locationProvider`로 `VoiceNavigator`에 전달.

## v2.6 — 하차·환승 도보 안내 · 자동 도보 내비 · 음성 명령 (versionCode 8, 2026-12-16)

**커밋**: `51d8412` v2.6: transit alight/transfer guidance, automatic walking navigation on transit walk legs, voice cancel/research commands, suppress glasses voice prompt on phone-started navigation

### 추가
- **① 하차·환승 도보 안내 (TTS + HUD)**
  - 승차 구간마다 하차 정류장/역과 다음 수단(환승 승차 또는 도보 후 목적지)을 추적. ODsay·TMAP·Google 응답의 도보 스텝에 도착 좌표를 채움.
  - 하차 1정거장 전 또는 하차역 150m 안에서 TTS: `"잠시 후 교대역에서 하차하세요. 다음은 72번 버스 방면 도보 240미터 이동입니다."` / 하차역 도착: `"이번 역 교대역에서 하차하세요. 도보 240미터 이동해 72번 버스 승차입니다."`
  - HUD `transitStopInfo`: `하차 후 환승 · 도보 240m → 72번 버스` / `하차 후 도보 320m → 목적지`.
  - 정류장 목록이 없는 승차 구간도 다음 스텝(하차역) 좌표로 150m 안에서 하차 안내.
- **② 지상 도보 구간 자동 도보 내비 전환**
  - 대중교통 경로의 도보 구간(최초 도보·환승 도보·마지막 도보)에서 지상(GPS 정확도 60m 이하)·도보 이동(속도 3m/s 이하)·남은 거리 30m 이상이면 자동으로 보행자 경로를 받아 턴바이턴 도보 스텝으로 펼침(TMAP 보행자 → Google → 무료 OSRM foot; 조회 실패 시 폴리라인을 방향 변화 25° 이상 기준으로 분할).
  - 도보 내비 스타일(1m 거리·8방향 화살표·회전 지점 랜드마크·도보 TTS·지도 경로선 치환)로 안내하고, 다음 승차 정류장/역 35m 안에 도착하면 자동으로 다음 대중교통 승차 구간으로 복귀.
  - 안경 HUD는 `travelMode`로 도보 모드(1m 거리·회전 알림 반경 40m)로 즉시 전환.
- **③ 음성 명령 "경로 취소" · "재검색"**
  - 내비 중 안경을 **한 번 탭**하면 음성 명령을 듣고 `경로 취소`는 안내를 즉시 중단, `재검색`은 `"새로운 목적지를 말씀해 주세요."`와 함께 목적지 음성 검색 단계로 복귀.
  - 레이아웃 전환(전체 → 코너 → 요약)은 **길게 누르기**로 이동, 두 번 탭 앱 종료는 그대로.
- **④ 폰에서 내비 시작 시 안경 음성 질문 제거**
  - 폰에서 `내비 시작`을 누르면 진행 중이던 음성 대화를 조용히 정리(`cancelSilent`)하고 안경 HUD에 `idle`을 보내 `"목적지를 말씀하세요"` 오버레이를 바로 지움.
  - 안경은 앱 실행 직후 한 번만 자동으로 음성 목적지를 묻습니다.

### 오류 발견·수정
- 폰에서 내비를 시작해도 안경에 음성 질문 오버레이(`목적지를 말씀하세요`)가 다시 뜨던 문제 → 폰 시작 시 음성 대화 정리 + `idle` 전송으로 수정.
- 한 번 탭이 레이아웃 전환과 음성 명령에 겹치던 문제 → 레이아웃 전환을 길게 누르기로 이동.

---

## v2.7 — 출발 도보 내비 즉시 시작 · 여정 요약 · 경로 취소 · GPS 보강 (versionCode 9, 2026-12-16)

**커밋**: `1660585` v2.7: immediate walk guidance to first boarding stop, transit journey chain summary, top-positioned cancel button, LocationManager location fallback + GPS reception warning

### 추가
- **① 출발 도보 내비 즉시 시작** — 대중교통 경로가 첫 승차 정류장/역까지 도보로 시작하면, 30초 쿨다운을 기다리지 않고 곧바로 도보 안내 모드(`travelMode="walking"`, 1m 카운트다운·8방향 화살표·랜드마크·도보 TTS)로 들어가 `RoutingEngine(WALKING)`(TMAP 보행자 → Google → OSRM foot)으로 보행자 턴바이턴 경로를 조회해 첫 스텝을 펼침. 첫 승차 정류장 35m 안에서 자동으로 승차 구간으로 전환.
  - 대중교통 응답에 최초 도보 구간이 없어도 첫 승차 정류장/역이 현재 위치에서 **30m 넘게** 떨어져 있으면 “현재 위치 → 첫 승차 정류장” 도보 스텝을 만들어 끼워 넣음(경로선·총거리·요약도 함께 갱신).
- **② 대중교통 여정 한 줄 요약** — `도보 240m → 72번 버스(5정거장) → 도보 120m → 15번 버스(3정거장) → 도보 180m` 형식(20m 미만 도보 생략, 버스 `(N정거장)`/지하철 `(N역)`).
  - 폰: 목적지 `routeCard`와 내비 중 안내 카드(`navStatus`) 최상단에 표시.
  - 안경: 요약 HUD(`주요 지점 요약`) 상단에 여정 사슬 표시(`SummaryMessage.chain` → `sChain`).
  - 시작 TTS: `"도보 240미터, 72번 버스 5정거장, 환승 후 15번 버스 3정거장 순으로 안내합니다."`
- **③ `경로 취소` 버튼 상단 고정** — 내비 안내 카드 맨 위(제목 옆)로 옮겨 전체 단계 목록을 스크롤하지 않아도 바로 누를 수 있음(문구 `내비 종료` → `경로 취소`).
- **④ 실내 위치 수신 보강 + GPS 상태 표시**
  - `FusedLocationProviderClient` 외에 Android `LocationManager`의 `GPS/NETWORK/PASSIVE getLastKnownLocation`으로 위치를 즉시 채우고 `GPS_PROVIDER`·`NETWORK_PROVIDER` 위치 업데이트도 함께 등록(오래된·부정확한 fix가 Fused 결과를 덮어쓰지 않도록 시각·정확도 필터).
  - 폰 상단 상태 카드: `위치 수신 중 (정확도 12m)` / `📍 GPS 수신불량 (실내/신호 약함, 정확도 120m)` / `📍 GPS 수신불량 (실내/신호 약함 · 폰 GPS 켜짐 확인)` — 2초마다 갱신.
  - 안경 상태줄: `GPS:수신불량` / `GPS:양호` — 정확도 80m 초과·15초 이상 새 fix 없음·좌표 없음이면 수신불량. 좌표가 남아 있으면 지도는 마지막/네트워크 위치를 그대로 표시.
  - GPS 품질은 상태 메시지 `gpsQuality`(good | poor | none)로 전달하고, fix가 끊겨도 5초마다 상태를 다시 보내 안경 표시가 늦지 않게 함.

### 오류 발견·수정
- 대중교통 경로의 최초 도보 구간이 `onLocationUpdate` 조건을 만족할 때까지(최대 30초 쿨다운) 펼쳐지지 않아 출발 직후 도보 안내가 비어 있던 문제 → 경로 계산 직후 즉시 도보 모드 진입 + 강제 조회.
- 첫 승차 정류장이 30m 넘게 떨어져 있는데도 대중교통 응답에 도보 구간이 없어 승차 구간부터 안내되던 문제 → 최초 도보 스텝을 만들어 삽입.
- 실내에서 Fused fix가 없을 때 위치가 0으로 남고 사용자는 그 이유를 알 수 없던 문제 → LocationManager 대체 수신 + 폰/안경 GPS 수신불량 표시.
- 내비 종료 버튼이 전체 단계 목록 아래에 있어 스크롤해야 보이던 문제 → 안내 카드 최상단으로 이동.

## v2.8 — 지하철 시간추정 안내 · GPS 기준 완화 · 과속카메라 · 맵데이터 현행화 (versionCode 10, 2026-12-16)

**커밋**: `f0c8b4f` v2.8: time-based transit guidance in GPS shadows, relaxed GPS quality thresholds, glasses status bar shift, speed camera ahead + overspeed chime, TMAP road speed limit priority, 7-day tile/30-min road cache TTL refresh

### 추가
- **① 지하철 등 GPS 음영구간 시간기반 자동 안내** (`NavigationManager.kt`, `HudStreamingService.kt`)
  - 대중교통 승차 구간(지하철·버스)에 들어온 시각(`rideStartWallMs`)을 기록하고, GPS 품질이 `NONE`/`POOR`이면 경과시간 / 구간 소요시간(`step.duration`)으로 경유 정류장(`transitStops`) 진행을 추정합니다. `HudStreamingService`의 1초 ticker와 5초 상태 재전송에서 갱신합니다.
  - HUD `transitStopInfo`: `시간추정 · 강남역 → 교대역 · 하차까지 2정거장(약 4분)` / 하차역 도착 20초 전부터 `시간추정 · 교대역 하차 임박 · 하차 후 환승 · 도보 240m → 72번 버스`.
  - GPS 없이도 **하차 1정거장 전**·**하차역 도착 임박** TTS + HUD 하차/환승 안내가 울립니다(기존 `buildTransitInfo`/`buildTransitAnnouncement` 재사용). `distToNextStep`도 남은 승차 거리 추정값으로 전달합니다.
  - GPS가 `GOOD`(정확도 200m 이하·60초 이내 fix)으로 회복되면 커서·안내 이력을 유지한 채 GPS 정류장 매칭으로 바로 전환합니다. GPS 불량 fix로 승차 스텝을 오판 전진하지 않도록 가드.
  - 승차 구간 소요시간이 0인 응답은 거리/정거장 수로 보수적으로 추정합니다.
- **② `GPS 수신불량` 오탐 기준 완화** (`HudStreamingService.kt`, `HudView.kt`)
  - `GPS_POOR_ACCURACY_M` 80m → **200m**, `GPS_STALE_MS` 15초 → **60초** (Fused·LocationManager 위치 모두 같은 기준). 창가 실내(Wi-Fi 정확도 ~100m)·정지 중 fix 뜸함으로 인한 오탐 방지.
- **③ 안경 HUD 상단 상태줄 위치 조정** (`HudView.kt`)
  - `drawStatusBar` y=14 → **y=32**, 모드 표시도 y=32. 지도·지시·요약 등 상단 내용을 +18px(콘텐츠 시작 y=36) 내려 상태줄과 겹치지 않게 함.
  - 과속 배지 `top` 20 → 46(상태줄 아래), 과속 시 모서리·요약 레이아웃 내용을 배지 아래로 내려 겹침 방지. 과속 경고 로직·배지·TTS는 그대로 유지.
- **④ 과속 단속 카메라 전방 안내 + 과속 시 `띠링띠링`** (`OverpassSpeedLimitClient.kt`, `HudStreamingService.kt`, `MainActivity.kt`, `Messages.kt`, `ProtocolCodec.kt`, `HudState.kt`, `BluetoothClient.kt`, `HudView.kt`)
  - Overpass `node["highway"="speed_camera"](around:2000)` 조회 + 30분 TTL 격자 캐시. 차량 모드에서 전방 500m·진행방위 ±60°(정지·방위 없음이면 거리 감소) 안의 가장 가까운 카메라를 찾습니다.
  - `StateMessage`/`HudState`에 `cameraDistM`·`cameraLimitKmh` 추가(코덱 `camDist`/`camLim`). 안경 HUD `! 320m 전방 과속카메라 · 제한 50km/h`(모노크롬 안경이라 📷 대신 `!`).
  - 카메라가 처음 500m 안에 들어오면 TTS 1회: `"전방 400미터 과속 단속 카메라가 있습니다. 제한속도 50킬로미터입니다."`
  - 과속(제한속도+3km/h 초과, 카메라 `maxspeed`>0 우선·없으면 도로 제한속도)이면 통과하거나 감속할 때까지 2초 간격 `ToneGenerator` 짧은 고음 두 번(`띠링띠링`).
- **⑤ 제한속도 TMAP 우선** (`TmapClient.kt`, `HudStreamingService.kt`)
  - TMAP Road API **'가까운 도로 찾기'**(`GET /tmap/road/nearToRoad?version=1&lat&lon&radius=100`, 응답 `resultData.header.speed`=제한속도 km/h)를 TMAP appKey가 있으면 우선 사용(메모리 캐시 30분 TTL, 약관상 디스크 저장 안 함). TMAP 값 없음/실패/키 없음 때만 OSM Overpass `maxspeed`로 대체.
  - TMAP 경로안내 응답에는 제한속도·단속카메라 필드가 없고(`traffic`은 통행속도), TMAP Open API에 카메라 조회 API가 없어 **카메라는 OSM Overpass만 사용**합니다(지어낸 필드 없음).
- **⑥ 주기적 맵데이터 자동 현행화** (`DiskTileCache.kt`, `OverpassSpeedLimitClient.kt`)
  - `DiskTileCache`: **7일 TTL** — `lastModified()`를 내려받은 시각으로 두고(읽을 때 touch 제거) 7일 지난 타일은 자동 삭제·재다운로드(Naver 타일 캐시 포함).
  - `OverpassSpeedLimitClient`: 제한속도·카메라 격자 캐시 **30분 TTL** — 만료 시 자동 재조회.

### 오류 발견·수정 (v2.8 작업 중)
- 경과시간 추정에서 `buildTransitInfo`의 하차 안내 분기 조건이 `stopsLeft == 1`로 좁아져 GPS 모드 하차역 도착 안내 문구가 빠질 수 있던 문제 → `stopsLeft <= 1`로 복원.
- 정지·저속에서 `loc.bearing`이 없을 때 카메라가 앞에 있어도 사라지던 문제 → 이동 궤적으로 방위를 계산하고 정지 중에는 마지막 방위를 유지.
- `HudStreamingService` 과속카메라 상태 메시지 거리 계산 순서(내비 갱신 전) → 내비·카메라 갱신 후 계산으로 정리.

## v2.9 — 대중교통 다중 경로 선택 · 첫 승차 정류장 실시간 도착 (versionCode 11, 2026-12-16)

**커밋**: `ae185d6` v2.9: multiple transit route options with badges/fare/dedupe, phone transit route chooser, realtime first-boarding-stop arrival, selected-route navigation start

### 추가
- **① 대중교통 다중 경로 API** (`TmapClient.kt`, `OdsayTransitClient.kt`, `GoogleDirectionsClient.kt`, `RoutingEngine.kt`, `TransitRouteOptions.kt`, `OsrmClient.kt`, `TransitScheduleHelper.kt`)
  - `TmapClient.getTransitRoutes` — `/transit/routes`를 `count=10`으로 요청해 `metaData.plan.itineraries[]`의 여러 경로를 모두 파싱하고 `fare.regular.totalFare`(원) 요금을 싣는다.
  - `OdsayTransitClient.getTransitRoutes` — `result.path[]`의 지하철/버스/버스+지하철(pathType 1·2·3) 후보를 모두 파싱하고 `info.payment`(원) 요금을 싣는다.
  - `GoogleDirectionsClient.getTransitRoutes` — 대중교통 요청에 `alternatives=true`를 붙여 `routes[]` 후보를 모두 파싱하고 `fare.value` 요금을 싣는다.
  - 기존 단일 `getRoute()`는 첫 번째(가장 빠른) 경로로 위임해 호환 유지. `RoutingEngine.getRoute(TRANSIT)`은 후보 중 첫 경로를 실시간 도착까지 보강해 돌려준다.
  - `RoutingEngine.getTransitRoutes` — 명시 선택(키 있는 TMAP·ODsay·Google) → 자동 우선순위(TMAP → ODsay → Google) 순으로 첫 성공 엔진의 경로 후보 목록을 돌려준다.
  - `TransitRouteOptionBuilder` — 같은 여정 사슬·같은 소요시간(분) 후보 중복 제거, 소요시간 짧은 순 정렬, 최대 5개, 모드 분류(`🚌 버스` / `🚇 지하철` / `🚌🚇 버스+지하철`), 뱃지 `⚡ 최단시간`·`🔄 최소환승`(환승 수가 다른 후보가 있을 때만), 요금·소요시간·환승 횟수·`SummaryBuilder.buildTransitChainSummary` 여정 사슬.
- **② 폰 대중교통 경로 선택 UI** (`MainActivity.kt`, `activity_main.xml`, `NavigationManager.kt`, `HudStreamingService.kt`)
  - 목적지 선택 후 대중교통 모드이거나 라디오를 `대중교통`으로 바꾸면 `routeCard` 안에 **대중교통 경로 선택** 목록 표시: `⚡ 최단시간 · 🚌 버스 · 32분 · 1,500원 · 환승 0회` + `도보 240m → 72번 버스(5정거장) → 도보 120m`.
  - `⚡ 최단시간` 후보를 기본 선택해 바로 `내비 시작` 가능. 다른 후보를 탭하면 선택 표시가 옮겨가고 `routeChainText`·요약을 바로 미리 보여 준다.
  - `내비 시작`은 선택한 후보의 `RouteResult`로 바로 안내 시작(`NavigationManager.startNavigationWithResult`) — 경로를 다시 계산하지 않고 실시간 도착 정보를 다시 조회해 반영. 목록 로딩 전에 누르거나 안경 음성으로 시작하면 `RoutingEngine.getRoute(TRANSIT)`가 가장 빠른 경로로 계산.
  - 현재 위치가 아직 없으면 `현재 위치 확인 중...`으로 두었다가 위치가 들어오면 자동으로 목록을 불러온다. 안내 종료 후 대중교통 모드면 목록을 다시 불러온다.
- **③ 후보별 첫 승차 정류장/역 실시간 도착 시간** (`MainActivity.kt` — `PublicTransitArrivalClient`)
  - 각 후보 행 아래에 첫 승차 정류장/역의 실시간 도착을 비동기로 조회해 표시: `🟢 72번 버스 · 3분 후 도착 (2정거장 전)` / `🚇 2호선 · 4분 후 도착 · 성수행` (버스 TAGO `busArrival`, 지하철 서울 열린데이터광장 `subwayArrival`).
  - 키가 없거나 조회 실패 시 `도착정보 없음 · 예정 HH:mm`으로 대체해, 어느 노선이 먼저 오는지 보고 고를 수 있다.
  - 목록을 빠르게 띄우기 위해 후보 일괄 보강(`TransitScheduleHelper.enrich(includeRealtime=false)`) 때는 시각(로컬 계산)만 채우고, 실시간 도착 조회는 화면에서 후보별로 따로 한다.

### 오류 발견·수정 (v2.9 작업 중)
- 후보를 한꺼번에 보강할 때 `TransitScheduleHelper.enrich`가 후보마다 실시간 도착 API를 최대 2회씩 순차 호출해 목록이 늦게 뜰 수 있던 문제 → 목록 단계에서는 `includeRealtime=false`(시각만), 안내 시작 시 선택 경로만 실시간까지 보강하도록 분리.
- 중지 버튼에서 서비스 콜백과 화면이 각각 `resetNavUi()`를 불러 대중교통 목록을 두 번 요청하던 흐름 → `onNavigationStopped` 콜백 한 곳에서만 초기화·재조회하도록 정리.

---

## v2.11 — 안경 지도 윤곽선 모드 · 안전운전 모드 (versionCode 13, 2026-12-16)

**커밋**: `af5a16b` v2.11: outline-only HUD map (pure black interiors, 1px green edges), safe-driving HUD, walking zoom 18, glasses-link diagnostics

### 추가·변경
- **① 윤곽선 전용 지도** (`glasses/src/main/java/com/rokid/hud/glasses/TileManager.kt`)
  - 사용자 요청: "안경상 맵은 건물등 윤곽만 보여줘" / "너무 안쪽도 색이 있으니 운전방해돼".
  - 타일 1장을 받으면 워커 스레드에서 ① 8비트 밝기(투명 픽셀은 0) → ② 3×3 Sobel 기울기 → ③ 타일별 자동 임계값(기울기 히스토그램 88백분위, 최소 26) → ④ 그라디언트 방향 억제(NMS, 좌우/상하/대각) 로 **1px 윤곽선**만 남깁니다.
  - 윤곽선이 아닌 모든 픽셀 — **바탕·물·건물 안쪽·도로 안쪽·공원 안쪽** — 은 `0x00000000`, 즉 **알파 0(완전 투명 = 도파관 완전 OFF)** 입니다. 안쪽에 회색·초록 음영을 남기지 않습니다.
  - 윤곽선 색: `(0, v, v*0.4)` = `#00FF66` 계열, 밝기 `v` = 170~255(기울기 세기에 비례).
  - 가공 결과 비트맵을 `LruCache`(200장) 에 저장 → `HudView.drawLiveMap()` 의 `onDraw` 는 비트맵만 그립니다(프레임 지연 없음). 디스크 캐시에는 원본 타일을 저장하고 다음 실행 때 다시 가공합니다.
  - `HudView`: 타일에 씌우던 초록 휘도 색필터(`ColorMatrixColorFilter`) 제거(가공된 타일을 그대로 그림), `drawTiles` 진입 시 지도 바탕을 순수 검정(`mapBackgroundPaint`)으로 채움.
  - 작은 글자·아이콘 조각까지 지우는 연결요소 필터도 시험했으나, 라벨이 토막나고 한적한 지역 타일이 거의 비어 버려 **적용하지 않았습니다**(도로명 윤곽선은 그대로 표시).
- **② 안전운전 모드** (`HudView.drawSafeDrivingPanel`, 사용자 요청: "목적지 미입력시 안전운전모드 즉 속도등만 안내" / "안전모드시 실시간 gps위치 길은표시되야돼")
  - 조건: `instruction.isBlank() && waypoints.isEmpty()`. 이때 윤곽선 지도와 실시간 GPS 위치 화살표는 그대로 두고, 기존 `내비게이션 대기 중...` 정보 영역만 패널로 교체합니다.
  - 패널: 큰 **현재 속도**(40px, GPS 없으면 `--`) + `km/h`, 오른쪽 **제한 50 km/h**, 그 아래 **`! 320m 전방 과속카메라 · 제한 50`**, 좌측 `안전운전 모드`, 우측 `탭: 음성 목적지`(미연결 시 `폰 연결 대기`). GPS 가 없으면 `GPS 신호 대기 중`.
  - 과속 배지(깜빡임)는 기존 공통 오버레이 그대로, 우측 모드 표시는 `[ 안전 ]`. 안내가 시작되면 자동으로 일반 레이아웃으로 돌아갑니다.
- **③ 도보 지도 확대** (`HudView.drawLiveMap`, 사용자 요청: "도보안내시에는 지도확대 도보위주 건물표시" / "걸으며 지도볼때는 내가 걷는 길위주여야 보기좋잖아")
  - 도보일 때 `WALK_MAP_ZOOM = 18`(차량·대중교통 `MAP_ZOOM = 16`). `drawTiles(..., zoom)` 로 타일 요청 zoom 도 함께 전달(폰 프록시·네이버 정적 지도 `level` 은 최대 20이라 z18 그대로 사용).
  - 지도 중심을 진행 방향으로 화면 높이의 18%(`WALK_AHEAD_FRACTION`)만큼 밀어, 걸어갈 보도·골목이 지도 위쪽을 채우게 했습니다. 내 위치 화살표는 그만큼 아래(`cy + aheadPx`)에 그려 방위 기준 heading-up 회전은 유지됩니다.
- **④ 폰 진단** (`phone/.../HudStreamingService.kt`)
  - `val connectedClientCount: Int`(안경 SPP 클라이언트 수), `val lastStateBroadcastMs: Long`(State 메시지가 실제 1대 이상에 전달된 시각 — `broadcast()` 가 성공 대수를 반환하도록 바꾸고 `broadcastState()` 로 일원화).
  - `locationStatusLabel()` 이 `위치 수신 중 (정확도 12m) · 안경전송 1대` / `· 안경전송 0대(대기)` / `· 안경전송 1대 (12초째 갱신 없음)` 형태로 표시 → 폰은 정상인데 안경이 `GPS:수신불량`/`GPS 대기 중` 인 경우 좌표 전달 여부를 즉시 구분할 수 있습니다.
  - `onStartCommand()` 에서 `running` 이 이미 true 여도 좌표가 한 번도 없으면(`lastLat==0 && lastLng==0`) `restartLocationUpdates()` 로 기존 Fused 콜백·LocationManager 리스너를 해지한 뒤 다시 등록합니다(서비스 시작 후 위치 권한을 허용한 경우 대비, 중복 수신 방지).
- **⑤ 타일 소스 정리 · 캐시 분리** (`TileManager`, `HudStreamingService`)
  - 2026-12-16 확인: `https://basemaps.cartocdn.com/dark_all/...` 는 키 없이 요청하면 **HTTP 200 으로 "API KEY REQUIRED"(carto.com/basemaps/apikey) 안내 이미지**를 반환합니다(a·b·c·d 서브도메인, `@2x` 모두 동일, etag `wm-…-dark`). 그 이미지가 디스크 캐시에 7일간 남습니다.
  - 그래서 무료·키 없는 `tile.openstreetmap.org` 를 **1순위**로 올리고 CartoDB 를 뒤로 내렸습니다(윤곽선 추출에는 대비가 큰 밝은 타일이 더 깔끔). 네이버 지도 키가 있으면 기존처럼 네이버 정적 지도가 우선입니다.
  - 타일 디스크 캐시 폴더를 `map_tiles_outline` 으로 분리해 이전 버전이 저장한 안내 이미지를 재사용하지 않습니다.

### 검증
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL · aapt2 badging 폰·안경 모두 `versionCode='13' versionName='2.11'`.
- dex 문자열 확인: 안경 `안전운전 모드`, `탭: 음성 목적지`, `전방 과속카메라`, `map_tiles_outline` / 폰 `안경전송`, `map_tiles_outline`, `좌표 없음 — 위치 수신 재등록`.
- 윤곽선 알고리즘을 같은 규칙으로 파이썬에 옮겨 실제 OSM 타일 5장(도심·외곽·공원)에 적용: 윤곽선 밀도 2.2~6.8%, **윤곽선이 아닌 픽셀 중 색이 남은 픽셀 0개**(안쪽 완전 투명 확인). 480×640 안경 화면 크기로 안전운전 모드·도보 zoom 18 미리보기 이미지 생성.
- sha256 phone `bf5bd51ac612316588bfe4ac58d03a23588e8362de1c206413128de25b6e25f8` (17,903,258 bytes) / glasses `80339c40893f1fc0ab51c4aeeebdd77a49fc796d418ca4dea90824bdc4a06f3e` (7,663,753 bytes).
- **실기기 확인 미완**: 안경 도파관에서의 1px 윤곽선 밝기·가독성, 도보 zoom 18 체감, 안전운전 패널 겹침은 실제 기기에서 확인이 필요합니다.

---

## v2.12 — 자동 음성 질문 제거 · 안경 요약 총요금 (versionCode 14, 2026-12-16)

**커밋**: `1522e61` v2.12: remove auto startup voice prompt, clear stale voice on route/step, cancel phone voice on destination selection, show transit total fare on glasses summary

### 추가·변경
- **① 자동 시작 음성 질문 제거** (`glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt`)
  - 사용자 보고: "폰앱 상 경로 설정했는데, 안경에서 계속음성경로 말하라함".
  - `onStateUpdate`의 자동 `maybeRequestVoice(newState)` 호출을 삭제하고, `maybeRequestVoice()` 함수·`voiceAutoRequested` 플래그·`VOICE_AUTO_REQUEST_DELAY_MS`(1.5초) 상수를 제거했습니다. 안경 앱은 **안전운전 모드**로 조용히 시작하고 `목적지를 말씀하세요` 팝업을 저절로 띄우지 않습니다.
  - 음성 검색은 사용자가 안경을 **한 번 탭했을 때만** 시작합니다(`handleSingleTap()` → `btClient.sendVoiceStart()`).
- **② Route/Step 수신 시 자동 음성 질문 정리** (`glasses/.../BluetoothClient.kt`)
  - `ParsedMessage.Route` 또는 비어 있지 않은 `ParsedMessage.Step`이 폰에서 오면 `voiceState`가 `listening`/`error`이면 `idle`·`voiceMessage=""`로 지웁니다.
  - 단, 사용자가 최근 90초 안에 안경을 탭해 연 음성 세션(`userVoiceAtMs` — `sendVoiceStart`/`sendVoiceAction`에서 기록)은 Route/Step이 덮어 지우지 않습니다(내비 중 탭 명령 보호). 폰에서 `VoicePrompt(idle)`이 오면 보호 해제.
- **③ 폰에서 목적지·경로를 고르면 음성 듣기 즉시 정지** (`phone/.../HudStreamingService.kt`, `MainActivity.kt`)
  - `HudStreamingService.cancelVoicePrompt()` 추가(`voiceNavigator?.cancelSilent()`).
  - `MainActivity`의 목적지 선택(`onItemSelected`), 대중교통 후보 선택(`applySelectedTransitOption`), `내비 시작`(`startNavigation`)에서 호출해, 내비 시작 전이라도 듣기·재시도 루프가 바로 멈춥니다(서비스의 `startNavigation`/`startNavigationWithRoute`도 기존처럼 `cancelSilent()` 호출).
- **④ 안경 요약 HUD 대중교통 총 요금** (`shared/.../Messages.kt`, `ProtocolConstants.kt`, `ProtocolCodec.kt`, `glasses/.../HudState.kt`, `BluetoothClient.kt`, `HudView.kt`, `phone/.../HudStreamingService.kt`, `MainActivity.kt`, `TransitRouteOptions.kt`)
  - `SummaryMessage.fareWon: Int = 0`(코덱 필드 `sFare`), `HudState.summaryFareWon` 추가. `encodeSummary`는 `fareWon > 0`일 때 `sFare`를 싣고 `decode`는 `optInt(..., 0)`로 읽습니다.
  - `HudStreamingService.sendSummary`가 대중교통 경로이면 `RouteResult.fareWon`을 실어 보내고, 안경 `BluetoothClient`가 `summaryFareWon`에 저장합니다.
  - `HudView.drawSummaryLayout()` 헤더: `대중교통 · 3.4 km · 약 28분 · 1,500원`처럼 `summaryFareWon > 0`일 때 `· 1,500원`을 덧붙입니다(`formatWon`).
  - 폰 `routeInfoText`: `TransitRouteOption.titleLine()`이 `· 총 요금 1,500원`을 표시하고, 경로 계산 후(`onRouteCalculated`)·요약 카드 첫 줄(`updateSummaryUi`)에도 `총 요금`/요금을 표시합니다.

### 검증
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL, aapt2 badging 폰·안경 모두 `versionCode='14' versionName='2.12'`.
- dex 문자열 확인: 폰 `총 요금`, `cancelVoicePrompt`, `sFare` / 안경 `sFare`, `summaryFareWon`, `userVoiceAtMs`, `formatWon`. `maybeRequestVoice`·`음성 목적지 안내 자동 시작 요청` 문자열은 두 APK 모두에서 사라진 것 확인.
- sha256 phone `a126c9fa81578cc34dad6c1c68e691c6cd0a978de14c04007f84686f7da1d7b7` (17,903,258 bytes) / glasses `af0bb9273a1f479eb3b58f72e862f396e3cb14498d08352f8bc7e23c407e35fe` (7,502,367 bytes).
- **실기기 확인 미완**: 시작 시 음성 팝업이 뜨지 않는지, 내비 중 탭 음성 명령이 유지되는지, 안경 요약 헤더의 총 요금 표시는 실제 기기에서 확인이 필요합니다.

---

## v2.10 — 안경 상단 여백 확대 (versionCode 12, 2026-12-16)

**커밋**: `549a89e` v2.10: widen glasses top margin (status bar y 32->60, content top 66, overspeed badge 46->74, turn-alert overlay below status bar)

### 추가·변경
- **① 안경 상태줄 위치** (`glasses/src/main/java/com/rokid/hud/glasses/HudView.kt`)
  - `STATUS_BAR_Y` 32f → **60f** — `BT:연결`·`WiFi:연결`·`BAT:%`·`GPS:양호/수신불량`·속도·제한속도와 우측 모드 표시가 로키드 안경 상단 시스템 바/엣지 아래에 놓입니다.
  - `STATUS_BAR_SHIFT = STATUS_BAR_Y - 14f` → 46, `CONTENT_TOP = STATUS_BAR_Y + 6f` → 66 (기존 +4f에서 +6f로 조정).
  - `OVERSPEED_BADGE_TOP` 46f → **74f** (배지 74~104), 상태줄 아래에서 깜빡입니다.
- **② 레이아웃별 겹침 정리**
  - 전체 화면: 지도 상단 66, 나침반 중심 `CONTENT_TOP + 36`=102(원 위쪽 66, 과속 시 `배지 아래 +36`=142).
  - 코너 모드: 지시 글자 시작 66(과속 시 106). 요약 모드: 제목 86(과속 시 126). 스트립·스플릿: 하단 25%만 사용.
  - 상태줄 글자 영역(≈51~63)과 겹치는 곳 없음.
- **③ 회전 알림 오버레이**가 화면 높이×0.15(예: 480px에서 72)에서 시작해 상태줄을 가리던 여지를 없애기 위해 `max(화면높이×0.15f, CONTENT_TOP + 6f)`에서 시작하도록 보강.

### 검증
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL, aapt2 badging 폰·안경 모두 `versionCode='12' versionName='2.10'`.
- 컴파일된 `HudView.class`에서 `ldc float 60.0f`·`74.0f`·`46.0f`·`66.0f` 상수 확인(상수 인라인 확인).
- 좌표 계산 스크립트로 480×480 / 640×480 / 480×640 / 600×600 뷰포트에서 상태줄·지도·나침반·과속 배지·요약·회전 알림 겹침 없음 확인(실기기 화면 확인은 미완).

---

## v2.13 — 교차로에서만 작은 차선 박스 (versionCode 15, 2026-12-17)

**커밋**: `5670a69` v2.13: intersection-only lane box (remove detailed lane bar), raise versionCode to 15/2.13

사용자 요청: "도로를 차선 디테일하게 나누지말고 안내만작은박스로 몇차선인지 교차로에서만 만들어줘" / 재차 강조: "주요 교차로만 표시하는등 화면 단순화하라구".

### 변경
- **① 상세 차선 막대 제거** (`glasses/src/main/java/com/rokid/hud/glasses/HudView.kt`)
  - 차선을 1칸씩 나열해 차선별 화살표를 그리던 `drawLaneBar()`와 그 호출, `1·2차로 좌회전 가능` 문구를 만들던 `laneText()`와 별도 문구 줄을 **모두 삭제**했습니다. 직진·일반 도로 구간에는 차선 안내가 전혀 나오지 않습니다.
- **② 주요 교차로 판단 `isIntersectionTurn(maneuver)`**
  - 회전·분기 토큰을 읽어 좌/우회전, 급회전(`sharp`), 유턴, 분기점(`fork`), 램프(`ramp`), 회전교차로(`roundabout`/`rotary`)만 `true`.
  - **제외**: `slight`(완만한 꺾임), `keep`(차선 유지), `merge`(합류), `continue`, `straight`, `depart`, `arrive`, 빈 값 — 자잘한 안내에는 차선 박스를 띄우지 않습니다.
  - OSRM/구글식 `turn-left`·`turn-slight-right`·`roundabout-left-2`와 폰 앱이 실제로 보내는 `left`·`slight_left`·`uturn` 표기를 모두 같은 규칙으로 읽습니다.
- **③ 교차로 차선 박스**
  - 표시 조건: 주요 교차로이고 `effectiveStepDistance()`가 **0~300m**(거리 미확정 `<0` 포함)일 때만. 300m보다 멀면 아직 이르므로 표시하지 않습니다.
  - 문구: `state.lanes`에서 진입 가능(`valid == true`)한 차선 번호만 짧게 — `1차선`, `1·2차선`, `3·4차선`. 모든 차선이 진입 가능하면 좌회전·유턴·회전교차로는 `1차선`, 우회전은 `N차선`(차선 수), 유효 차선 0건이면 미표시(차선 수를 지어내지 않음).
  - 디자인: **높이 20f·1.5f 녹색 테두리 둥근 사각형 하나**에 12f 글자만. 전체화면은 안내 문구·랜드마크 아래 한 줄, 미니 하단 띠는 둘째 줄 왼쪽(상태 글자는 그 오른쪽), 미니 분할은 거리 줄 오른쪽 끝.
- **④ 폰 쪽 차선 데이터**: `HudStreamingService.sendStep`/`sendStepsList`와 `NavigationManager`가 교차로 스텝의 `lanes`(OSRM `intersections[].lanes`, 없으면 OSM `turn:lanes`)를 그대로 전달하는 것을 확인만 했고 폰 코드는 바꾸지 않았습니다.

### 검증
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL, aapt2 badging 폰·안경 모두 `versionCode='15' versionName='2.13'`.
- `javap`로 `HudView.class`에 `isIntersectionTurn`·`intersectionLaneLabel`·`laneBoxLabel`·`drawLaneBox`·`LANE_BOX_*` 상수가 있음, `drawLaneBar`·`laneText`가 없음을 확인. 안경 dex에 `차로`·`진행 가능` 문자열 0건(차선 막대·문구가 실제로 빠짐).
- 로직 재현 스크립트(`tmp/v213_check.py`)로 방향 키 33건 판정이 모두 기대값과 일치(`slight_right`·`keep_left`·`merge`·`straight` false, `left`·`sharp_right`·`uturn_left`·`roundabout_left_2` true), 차선 문구 8건(`3·4차선`, `1차선`, `3차선`, 빈 값) 확인.
- 480×640 안경 화면 좌표: 전체화면 박스 y 564.8~584.8(알림 영역 588.8부터 — 겹침 없음), 미니 하단 띠 614~634(띠 480~640 안), 미니 분할 540~560(지시문 565.4보다 위).
- sha256 phone `4677b65780c1847e0971c538eca410aaab64fcae25b26543fd6596d5857d5916` (17,903,262 bytes) / glasses `0fd4b80d9f751dc80522eb6b015310ef20943101a4e2850570d035aaf0b171dc` (7,669,505 bytes).
- **실기기 확인 미완**: 주요 교차로에서만 박스가 뜨는지, 직진 구간에서 차선 안내가 사라졌는지, 미니 레이아웃에서 겹치지 않는지는 실제 폰·안경에서 확인이 필요합니다.

---

## v2.14 — 교차로 하단 화살표 박스 · 주요 건물만 표시 · 과속 경고음만 (versionCode 16, 2026-12-17)

**커밋**: `d90e03f` v2.14: bottom intersection arrow box, major-buildings-only driving map, overspeed chime-only setting

사용자 요청: "차량내비시 차선화면을 나누지말구 하나로 표시하고 안내교차로에서만 화면하단에 작은박스로 화살표안내만해줘. 건물도 지도내 하나하나표시말구 주요건물만 표시해줘. 운전에 방해돼." / 추가 요청: "과속안내를 몇키로 제한속도구간을 몇키로 초과했습니다. 이렇게 디테일하게하지말구 띠링띠링 경고음만 줄수 있게 폰앱에서 선택하게해줘"

### 변경
- **① 차량 내비 하단 화살표 박스** (`glasses/src/main/java/com/rokid/hud/glasses/HudView.kt`)
  - 차량 내비(`travelMode` 가 도보·대중교통이 아님)에서는 차선 문구 상자(`1차선`·`1·2차선` 등 `drawLaneBox` 텍스트)를 더 이상 그리지 않습니다(`laneBoxLabel()` 이 `isDriving()` 이면 빈 문자열 — 전체화면·미니 스트립·미니 분할 모두).
  - 대신 **안내 교차로(`isIntersectionTurn(maneuver) == true`)이고 회전 지점이 300m 안**일 때만 화면 하단 가운데에 **44×44 작은 테두리 박스 하나(`drawBottomIntersectionArrowBox`, 1.5f 녹색 둥근 테두리)** 를 두고 그 안에 **회전 화살표(`drawManeuverArrow`)만** 그립니다. 직진·일반 도로·도착 안내에서는 박스 자체를 그리지 않습니다.
  - 박스는 전체화면·코너 레이아웃에서 그리며, 박스 높이(44 + 여백 8 = 52)만큼 정보(알림·다음 단계) 영역을 비워 다른 글자와 겹치지 않습니다. 미니 스트립·미니 분할·요약 화면에는 그리지 않습니다.
  - 도보(zoom 18·정거장 안내)와 대중교통 화면의 기존 동작은 그대로입니다.
- **② 지도 주요 건물만 표시 (`majorOnly`)** (`TileManager.kt`, 새 `OutlineFilter.kt`)
  - `TileManager.getTile(zoom, x, y, majorOnly: Boolean = true)` 로 모드를 나누고 메모리 캐시·폰 타일 요청 id 키를 `drive:z/x/y`(주행·일반)와 `walk:z/x/y`(도보)로 분리했습니다. 원본 타일 디스크 캐시는 공유하며, `deliverTile()` 이 새 키 형식(`drive:16/...`)을 읽어 좌표를 파싱합니다.
  - `HudView.drawLiveMap()` 은 도보일 때만 `majorOnly = false`(zoom 18, 주변 건물 모두), 차량·대중교통은 `majorOnly = true`로 요청합니다.
  - `majorOnly = true` 필터(`OutlineFilter.toOutlinePixels`):
    1) Sobel 기울기 임계값을 **90~160 사이**로 조정(타일 88백분위 값을 이 범위로 제한) — `#d9d0c9`/`#e0d8d0` 건물과 `#f2efe9` 바탕 같은 저대비 경계를 거르고 도로가 조각나지 않게 합니다.
    2) 남은 윤곽선 픽셀의 8연결 요소 중 **픽셀 수 < 48 이거나 바운딩 박스 가로·세로가 모두 14px 이하**인 작은 고립 덩어리(작은 건물 사각형·글자·점선 조각)를 제거합니다 — 도로선과 큰 주요 건물/랜드마크 윤곽선만 남습니다.
  - `majorOnly = false`(도보)는 v2.13 알고리즘 그대로(모든 건물·도로·라벨 윤곽선)입니다.
- **③ 과속 시 경고음만 폰 설정** (`phone/.../MainActivity.kt`, `activity_main.xml`, `HudStreamingService.kt`, `shared/.../Messages.kt`, `ProtocolCodec.kt`)
  - 폰 설정 화면의 `과속 음성 경고` 아래에 **"과속 시 경고음만 (띠링띠링)"** 스위치(`switchOverspeedChimeOnly`, `SharedPreferences` `rokid_hud_prefs/overspeed_chime_only`, **기본 켜짐**)를 추가했습니다.
  - 켜져 있으면 과속 발생·과속 카메라 접근 시 상세 TTS("제한속도 초과입니다. 제한속도 N킬로미터, 현재 속도 M킬로미터입니다...", "전방 N미터 과속 단속 카메라가 있습니다. 제한속도 N킬로미터입니다.")를 말하지 않고, 서비스가 `ToneGenerator`로 울리는 **`띠링띠링` 경고음만** 남깁니다(과속 시 12초 간격 + 카메라 500m 안 과속 중 2초 간격, 기존 그대로). 안경 HUD의 과속 배지·속도 강조는 그대로입니다.
  - 꺼 두면 기존처럼 `과속 음성 경고` 스위치(`overspeed_alert`)에 따라 상세 TTS를 말합니다.
  - `SettingsMessage.overspeedChimeOnly` 필드를 프로토콜에 추가해 안경 `HudState.overspeedChimeOnly` 로도 전달됩니다(안경은 TTS를 내지 않으므로 표시에는 영향 없음).
- **④ 버전**: `glasses/build.gradle.kts`, `phone/build.gradle.kts` → `versionCode 16`, `versionName "2.14"`.

### 검증
- `bash /workspace/toolchain/build.sh :phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL, aapt2 badging 폰·안경 모두 `versionCode='16' versionName='2.14'`.
- `javap`: `TileManager.getTile(int,int,int,boolean)`, `HudView.drawBottomIntersectionArrowBox`·`shouldShowBottomIntersectionArrow`·`isDriving`, `OutlineFilter.toOutlinePixels` 확인.
- 컴파일된 `OutlineFilter.class` 를 JVM 하네스로 직접 호출한 검증:
  - 합성 타일(도로 2개 + 작은 건물 12채 8~10px + 큰 건물 46×32 + 작은 진한 사각형): walk 윤곽선 4,500px → major 3,984px. **작은 건물 12채 윤곽선 480px → 0px**, 작은 사각형 36px → 0px, 도로 4,016px → 4,016px 유지, 큰 건물 160px → 160px 유지.
  - 실제 OSM 타일 6장(인천 시청·송도·남동, z16/z18): z16 3장에서 5,962→4,231px(71.0%), 5,527→1,776px(32.1%), 5,223→2,632px(50.4%) — 자잘한 건물·글자가 줄고 도로·큰 건물은 남음. z18(도보 모드는 majorOnly=false 라 미사용)은 4,391→2,594px, 4,184→2,860px, 6,322→352px.
- 480×640 좌표: 하단 박스 `(218,588)-(262,632)`. 전체화면 정보 영역은 항상 y 580 이하(박스 위 8px 여백), 코너 모드 글자 열(x 8~285.6) 안이면서 지도(x 291.6~474) 밖 — 겹침 없음. 미니 레이아웃·요약 화면은 박스 미표시.
- sha256 phone `664bbce3f2832d1ebf3834cff3c53a53846ef737dcf88f2f09c8aea7848b532f` (17,903,458 bytes) / glasses `31cf7a71dc9d1e48a8b72cef42ef2872d9cece2918a5ddce3c38435423a7ed69` (7,512,691 bytes).
- **실기기 확인 미완**: 실제 교차로에서 하단 화살표 박스 표시·직진 구간 미표시, 도로/건물 시인성, 경고음만 설정의 실제 TTS·경고음 동작은 폰·안경 실기기에서 확인이 필요합니다.

---

## 알려진 제한·주의사항 (Known Limitations & Unverified Items)

- **실사용 검증 미완**: v2.4~v2.14 변경은 빌드·패키징·문자열 포함 여부까지만 확인됐고, 실제 폰·안경에서의 주행·대중교통·도보·음성 인식·TTS·하차 알림·자동 도보 전환·출발 도보 내비·시간추정 안내·과속카메라 알림음·대중교통 다중 경로 선택·후보별 실시간 도착 표시·v2.10 상단 여백(상태줄 y=60)·v2.12 자동 음성 질문 제거·요약 총요금 표시·v2.13 교차로 차선 박스 표시·v2.14 하단 화살표 박스·주요 건물 필터·과속 경고음만 설정 동작은 실기기 테스트가 진행 중입니다. 모든 기기·환경에서 검증되지 않았습니다.
- **대중교통 후보·실시간 도착 출처**: 후보 목록은 첫 성공 엔진(TMAP·ODsay·Google 중 우선순위)의 응답만 사용하며, 첫 승차 정류장 실시간 도착은 버스 TAGO(data.go.kr)·지하철 서울 열린데이터광장 키가 있을 때만 표시됩니다(없으면 `도착정보 없음 · 예정 HH:mm`). 지하철 실시간은 서울 열린데이터광장이 제공하는 역만 조회됩니다.
- **API 키는 사용자가 직접 발급**: 어떤 키도 앱·저장소에 포함되지 않으며 폰에만 저장됩니다. 네이버 지도(Client ID/Secret), TMAP appKey, 공공데이터포털(TAGO), 서울 열린데이터광장, Google Directions 키가 없으면 무료 경로(OSRM·Nominatim·Overpass)로 대체되거나, 대중교통은 TMAP·ODsay·Google 키 중 하나가 없으면 안내 문구만 표시됩니다.
- **무료 경로의 한계**: OSM/Nominatim/OSRM/Overpass 기반은 한국 주소·상호·실시간 대중교통 정확도가 제한됩니다.
- **과속카메라·제한속도 출처**: 과속 단속 카메라는 TMAP Open API에 조회 API/응답 필드가 없어 OSM `highway=speed_camera`만 사용합니다(누락·위치 오차 가능). 제한속도는 TMAP appKey가 있으면 TMAP Road API `nearToRoad`의 `resultData.header.speed`를 우선하고(30분 메모리 캐시), 값이 없거나 실패하면 OSM `maxspeed`를 씁니다. TMAP 경로안내 응답의 `traffic`은 통행 속도(혼잡도)이지 제한속도가 아닙니다.
- **시간 기반 대중교통 추정**: 지연/조기 도착은 반영되지 않는 예정 시간 기반 추정이며, GPS가 회복되면 GPS 정류장 매칭이 우선합니다.
- **지도 타일 TTL**: 내려받은 지도 타일은 7일 뒤 만료되어 다시 받습니다. 오프라인 상태에서는 만료된 타일을 표시할 수 없습니다.
- **외부 API 한도·약관**: 네이버 지도 호출 한도·요금은 NCP 정책을 따르고, 공공데이터 API의 가용성·한도는 제공 기관 정책에 따라 달라질 수 있습니다. 비공식 엔드포인트 크롤링은 사용하지 않습니다.
- **주요 지점 라벨 범위 (v2.16)**: 안경 지도 라벨은 폰이 고른 **최대 5곳**만 표시합니다. OSM Overpass·위키백과에 등록되지 않은 소규모 시설은 표시되지 않고, Overpass 공개 서버가 혼잡(HTTP 502)하면 위키백과·TMAP 보강 결과만 나옵니다. 위키백과 문서 제목을 이름으로 쓰므로 문서 제목이 지도 표기와 다를 수 있습니다.
- **일부 정보는 없으면 표시하지 않음**: 회전 지점 랜드마크(조회 실패·50m 내 없음), 차선 안내(OSRM lanes·OSM turn:lanes 둘 다 없음)는 표시되지 않습니다. v2.13부터 차선 안내는 **주요 교차로 300m 안에서만 작은 박스 한 줄**로 나오고, 직진·완만한 꺾임·합류 구간에는 표시하지 않습니다. v2.14부터 차량 내비는 차선 문구 대신 **하단 화살표 박스(화살표만)** 만 쓰고, 지도 타일은 도로와 큰 건물(윤곽선 bbox 한 변 > 14px 또는 픽셀 ≥ 48)만 남깁니다 — 14px 이하의 작은 건물과 글자·점선은 표시되지 않지만, 서로 붙어 한 덩어리로 이어진 중·대형 건물(대략 35m 이상) 윤곽선은 남을 수 있습니다. z16 기준이며 도보(zoom 18)는 모든 건물을 그립니다.
- **음성 인식·TTS 의존성**: 음성 인식은 폰의 OS 음성 인식 서비스(예: Google 앱)의 한국어 지원이 필요하며 `RECORD_AUDIO` 권한이 필요합니다. TTS는 시스템 TTS를 사용합니다.
- **자동 빌드 미설치**: GitHub Actions 워크플로는 저장소 권한상 설치하지 못했고 원문만 `docs/github-workflow-build.yml`에 있습니다. APK는 수동 빌드해 `apk-latest` 릴리스에 올립니다.
- **디버그 빌드**: 배포용 릴리스 서명이 아닌 debug APK이며, 작성자 본인의 테스트 기기 전용입니다. **일반 사용자는 다운로드·설치하지 마세요.**

## v2.15 — 경찰청 단속카메라 DB · 구간단속 · 제한속도 오류 수정 · Balni 브랜딩 (versionCode 17, 2026-12-17)

**커밋**: `ba7e3aa`

### 경찰청 공식 무인교통단속카메라 DB 내장
- **원천**: 경찰청·지방자치단체 「전국무인교통단속카메라표준데이터」 — 공공데이터포털 <https://www.data.go.kr/data/15028200/standard.do> (소관 경찰청, 수정일 2026-12-09, 이용허락범위 제한 없음). 데이터 페이지의 CSV 다운로드와 동일한 공개 경로(`/download/columList.json`, `/download/standard.json`)로 44,933행을 받아 `tools/build_kr_speed_camera_db.py`로 정제했습니다.
- **정제**: 단속구분(REGLT_SE) 1(속도)·2(신호)·99(기타/구간단속)만 채택하고 4(불법주정차 11,567행)·3(통행위반 116행)과 좌표 이상 1행을 제외했습니다. 좌표 중복 병합 후 **31,073곳**(인천 1,465·서울 4,233, 구간단속 시점/종점 916곳)을 `phone/src/main/assets/kr_speed_cameras.bin.gz`(약 324KB, KSC1 20바이트 레코드)로 내장했습니다.
- **레코드 필드**: 위도·경도(1e-7도 int32), 제한속도 `lmttVe`, 단속구분 `regltSe` 비트마스크, 단속구간위치구분 `regltSctnLcSe`(1 시점·2 종점), 과속단속구간길이 `ovrspdRegltSctnLt`(기관별 km/m 혼재 → m 정규화), 도로노선방향 `roadRouteDrc`, 보호구역 `prtcareaType`, 도로노선명 FNV-1a 해시.
- **조회**: `KoreaSpeedCameraDb`가 0.01° 격자 인덱스로 반경 N m 카메라를 즉시(네트워크 0ms) 돌려줍니다. aapt2가 `.gz` 에셋을 자동으로 풀어 APK에 `assets/kr_speed_cameras.bin`(621,472바이트)로 넣으므로 원본·풀린 이름 둘 다 시도합니다.
- **공공데이터 API 보완**: `KoreaTrafficCameraApiClient`가 사용자 `TAGO_API_KEY`(공공데이터포털 키)로 `api.data.go.kr/openapi/tn_pubr_public_unmanned_traffic_camera_api`를 하루 1회 호출해 최신 행을 병합합니다. 미신청 에러코드·키 오류·실패 시 조용히 내장 DB를 계속 사용하며, 비과금(Wi-Fi)이 아니면 첫 페이지만 받습니다.

### 구간단속·제한속도·방향 오류 수정
- **구간단속**: 구간 시점 카메라를 통과하면 종점까지 남은 거리·구간 제한속도를 유지하고, 안경 안전운전 패널·안내 줄에 `! 구간단속 0.8 km 남음 · 제한 100`을 표시합니다(`StateMessage.sectionRemainingM` → `sectionRem`). 구간 안에서는 제한속도·과속 판정도 구간 제한속도를 쓰고, 종점 통과·구간 이탈·시간 초과 시 해제합니다.
- **Overpass 도로 선택** (`OverpassSpeedLimitClient.kt`): `way(around:40)[highway][maxspeed]`의 모든 후보를 받아 실제 거리 + 도로 등급 가중치(`chooseBestWay`)로 하나를 고르므로 옆 이면도로(30)·보도·고가도로 속도를 잘못 잡던 `elements[0]` 문제를 수정했습니다. 보도·자전거도로·계단 등은 제외합니다.
- **parseMaxspeed**: `KR:urban`(50)·`KR:rural`(60)·`KR:expressway`(100)·`mph`/`kn`·`50;60`(더 낮은 값)·`none`/`walk`를 처리합니다.
- **TMAP nearToRoad** (`TmapClient.kt`): `resultData.header.speed`(km/h)를 문자열/숫자 모두 방어적으로 읽고 5~160 범위만 채택하며 `roadCategory`·`linkFacil`·`totalDistance`를 함께 보관합니다.
- **제한속도 보완**: 도로 제한속도가 미조회(-1)이고 전방 카메라 제한속도가 있으면 카메라 제한속도로 보완합니다(도로 값이 있으면 그 값을 유지해 모순 방지).
- **방향 필터**: 전방 60°와 함께 좌우 허용 폭(18m + 전방거리×0.28)을 적용하고, TMAP 현재 도로명 해시와 카메라 도로명이 다르면 70m 밖에서는 인정하지 않아 교차 도로·반대 차선 오탐을 줄였습니다.

### Balni 브랜딩
- `app_name`(폰·안경) → **Balni 내비**.
- 폰 상단 제목 → **Balni의 HUD 내비게이션**(부제 `Balni 내비 · 지도 & 내비게이션`), 안경 실행·대기(안전운전) 화면 제목 → **Balni의 HUD 내비게이션**. 폰 알림 제목·안경 종료 문구도 Balni로 정리했습니다.

### 검증
- `:phone:testDebugUnitTest` 8개 테스트 통과: 내장 DB 파싱(31,073곳), 인천시청·송도·서울시청·강남역 카메라 건수·제한속도, 수원 J6076(30/신호)·인계사거리(50), 영동고속도로 구간 시점/종점(100, 7,970m), 필드 정규화(불법주정차·통행위반 제외, km/m 변환), API 병합, `parseMaxspeed`·도로 등급 선택.
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL. aapt2 badging 폰·안경 모두 `versionCode='17' versionName='2.15'`. APK 안 `assets/kr_speed_cameras.bin`(KSC1, 31,073레코드)이 생성 원본과 sha256 일치함을 확인했습니다.
- **실기기 확인 필요**: 실제 주행에서 내장 DB 카메라 경고·구간단속 남은 거리 표시·Balni 제목 표출은 폰·안경 실기기에서 확인해야 합니다.

## v2.18 — 도로 단선 지도 · 주요 지점만 (versionCode 20, 2026-12-17)

**커밋**: `0e7a906` (기능 코드) · 아래 문서 커밋

### 🛣️ 요청
"건물을 단선으로만 표시해줘. 그리고 건물을 하나하나 표시하지 말구 소방서, 경찰서 등 주요지점 현출한 것처럼 지도 맵도 그런 특징 건물만 표시해줘. 지금 수정한 것도 눈이 어지러워. 최대한 단순화 건물도, 명칭도 주요지점만 맵 현출하고 다만, 교차로 등만 좌회전, 우회전 시에만 지금처럼 그 외는 주요지점만 표시"

### 🗺️ 주행 지도 = 도로 단선만 (`glasses/src/main/java/com/rokid/hud/glasses/OutlineFilter.kt`)
- v2.17까지 주행 모드는 기울기 윤곽선에서 작은 덩어리만 걸러 냈기 때문에 **중·대형 아파트·상가 블록 윤곽선이 그대로 남아** 지도가 어지러웠습니다. v2.18은 `majorOnly = true`일 때 Sobel 단계를 아예 건너뛰고 `toRoadLinePixels()`로 갑니다 — **건물을 그릴 경로 자체가 없습니다.**
- **① 도로 위 글자 메우기**: 밝기가 115 이하인 잉크 덩어리 중 가로·세로가 모두 작은(가로 글자 96×16, 세로 글자 16×96) 것을 도로명·아이콘으로 보고 반경 2로 불린 뒤 주변색으로 3회 메웁니다. 글자를 지우지 않으면 도로 흰색이 글자 모양으로 패여 단선이 글자를 따라 흔들립니다.
- **② 도로색 분류** (`isRoadColor`): 흰 채움(`최소 채널 ≥ 232` + 채도 ≤ 7) = residential·tertiary·service, `#F7FABF` = 보조간선, `#FCD6A4` = 주간선, `#F9B29C` = 간선, `#E892A2` = 고속도로. 바탕 `#F2EFE9`(채도 9), 건물 `#D9D0C9`·`#C4B6AB` 계열, 공원 `#C8FACC`, 풀밭 `#EEF0D5`, 도로 테두리 회색 `#D2D1CE`는 통과하지 않습니다(합성 타일 단위 테스트로 고정).
- **③ 넓은 흰 영역 제외** (`dropWideAreas`): 마스크 굵기(경계까지 맨해튼 거리)가 10px 이상인 속이 **200px 이상 덩어리**일 때만 그 속에서 10px 이내를 모두 지웁니다(주차장·광장·운동장). 넓은 교차로에서 생기는 작은 두꺼운 속은 남겨 도로망이 끊기지 않게 했습니다.
- **④ 정돈**: 닫기(반경 2) → 1px 구멍 메우기 3회 → Zhang-Suen 세선화로 **1px 중심선** → 끝점(가시) 4회 제거 → 20px 미만·8px 박스 이하 파편 제거 → 타일 가장자리 굵은 테두리 한 줄 정리. 결과는 초록 단선 한 색(밝기 235).
- 도로 하나가 **한 줄**만 남습니다(도로 양쪽 테두리 이중선이 사라짐). 캐시 키는 그대로 `drive:z/x/y`, 도보(`majorOnly = false`)는 v2.17 윤곽선 모드 유지.

### 📍 주요 지점만 단선 아이콘 (`glasses/src/main/java/com/rokid/hud/glasses/HudView.kt`)
- 주요 지점(경찰서·소방서·구청·역·주요 교차로·유명 지점, 최대 5곳) 마름모를 **채움 → 1.5px 단선 테두리**로 바꿨습니다. 타일에서 건물을 모두 지웠으므로 지도 위에 남는 "건물" 표시는 이 주요 지점과 짧은 이름뿐입니다(겹침 회피·수평 글자는 v2.16 그대로).
- 교차로 좌·우회전·유턴·분기 화살표 박스는 v2.14 그대로 **교차로 300m 안에서만** 하단에 뜨고, 직진·평소 주행에는 도로 단선 + 주요 지점만 보입니다.

### 검증 (v2.18)
- `:glasses:testDebugUnitTest` **12개 통과** — 건물만 있는 타일에서 선 0개, 흰 도로 6px 띠가 **열당 1px 한 줄**(중심선 1점·도로 폭 안), 80×80 흰 주차장이 사각형으로 남지 않음, 도로 위 글자가 선 길이를 1/3 이상 바꾸지 않음, 도로색 분류 9종, 도보 모드 기존 6개.
- `:phone:testDebugUnitTest` **17개 통과**, `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL — 폰·안경 `versionCode 20` / `versionName "2.18"`(aapt2 badging 확인).
- **실제 인천 OSM 타일 7장**(서구청·인천시청·부평·송도·주안 등 zoom 16) 결과를 PNG로 뽑아 눈으로 확인 — 모든 타일에서 건물 사각형 0, 도로 단선 격자만 남음. 선 픽셀 비율 주행 3~5%(v2.17 주행 12~24%), 처리 시간 JVM 9~33ms/장.
- **실기기 확인 필요**: 안경에서 주행 중 ① 건물 없이 도로 단선만 보이는지 ② 주요 지점 마름모·이름이 읽히는지 ③ 교차로 300m 안에서만 하단 화살표 박스가 뜨는지.

## v2.17 — 폰 앱 '연결 끊기' 토글 (versionCode 19, 2026-12-17)

**커밋**: `2b1289a` (기능) · 아래 문서 커밋

### 🔌 폰 앱에서 안경 연결 끊기 (`MainActivity.kt`, `HudStreamingService.kt`, `BluetoothAudioRouter.kt`)
- `스트리밍 시작` 버튼을 **토글**로 바꿨습니다. 스트리밍 중에는 같은 버튼이 **`연결 끊기`**(빨간 `#C62828`, 활성 상태 유지)로 바뀝니다. v2.16까지는 `스트리밍 중`으로 잠겨 있어 폰에서 안경 연결을 끊을 방법이 없었습니다.
- `stopStreamingAndDisconnect()` (`MainActivity`): ① 안내 중이면 `stopNavigation()`으로 정리(안경에 빈 Step/Route 전송) ② `BluetoothAudioRouter.disconnectAudio()`(신규)로 TTS 오디오(A2DP·SCO) 해제 — TTS·브로드캐스트 리시버는 남겨 두어 재연결이 바로 됨 ③ 서비스에 `ACTION_DISCONNECT` 전송 ④ `unbindService` ⑤ 화면을 `스트리밍 시작`(초록)·상태줄 `안경 미연결`·위치 줄 `스트리밍 시작 필요`로 즉시 복귀, 안경 HUD 오버레이(과속·대중교통·요약) 정리.
- `HudStreamingService.disconnectAndStop()` (신규, `ACTION_DISCONNECT` 처리): `running=false` → 상태·랜드마크·대중교통 틱 중지 → `navigationManager`·`voiceNavigator`·`toneGenerator` 해제 → Fused·LocationManager 위치 수신 해지 → **SPP 서버 소켓(불안전·보안)과 안경 클라이언트 세션 종료** → WakeLock 해제 → `stopForeground(STOP_FOREGROUND_REMOVE)`로 전경 알림 제거 → `stopSelf()`. 스레드풀·타일 캐시는 재시작을 위해 남깁니다.
- **숨은 원인 수정**: `HudNotificationListenerService`가 `BIND_AUTO_CREATE`로 이 서비스에 계속 바인딩하고 있어 `stopService()` 만으로는 `onDestroy()`가 불리지 않고 소켓이 살아 있었습니다(안경이 3초마다 재접속). 그래서 끊기 명령을 **서비스 자신이 받아 직접 정리**하게 했고, 기존에 추적하지 않던 **보안 RFCOMM 서버 소켓도 함께 닫습니다**(이 소켓이 남아 있으면 안경이 보안 채널로 붙어 `BT:연결`로 보이지만 데이터가 오지 않는 반쪽 연결이 됩니다).
- **재연결**: `스트리밍 시작` → `startForegroundService` + `bindService` → `onStartCommand`가 `running=false`를 보고 처음부터 다시 초기화(타일 캐시는 한 번만 생성하도록 가드), `onServiceConnected`에서 안경 상태줄이 `연결됨: 이름`으로 복귀합니다.
- 안경 상태줄은 이제 "지금 붙어 있는지"를 보여 줍니다 — 스트리밍 중 `연결됨: 이름`, 끊으면 `안경 미연결`, 페어링만 남아 있으면 `안경 미연결 (페어링: 이름)`.

### 검증
- `:phone:testDebugUnitTest` **17개 통과**(실패 0).
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL — 폰·안경 모두 `versionCode 19` / `versionName "2.17"`(aapt2 badging 확인).
- dex 문자열 확인: `연결 끊기`, `ACTION_DISCONNECT`, `disconnectAudio`, `disconnectAndStop`, `안경 연결을 끊었습니다` 포함.
- **실기기 확인 필요**: 폰에서 `연결 끊기`를 누른 뒤 ① 안경 HUD가 미연결로 바뀌는지 ② 다시 `스트리밍 시작`으로 재연결해 지도·내비·TTS가 정상인지 ③ 전경 서비스 알림이 사라지는지.

## v2.16 — 우리집·회사 원터치 · 안경 음성 저장 위치 · 지도 주요 지점 라벨 (versionCode 18, 2026-12-17)

**커밋**: `c436b8d` (기능) · 아래 문서 커밋

### 🏠 우리집 · 🏢 회사 저장·원터치
- 폰 검색창 바로 아래에 **`🏠 우리집` / `🏢 회사`** 카드 두 개(`activity_main.xml`, `bg_shortcut.xml`). 저장 전 서브텍스트 `탭해서 저장`, 저장 뒤 `주소 · 길게 눌러 변경`.
- **저장 전 탭** → ①`📍 현재 위치로 저장`(GPS 좌표 + Nominatim 역지오코딩 주소, 실패 시 좌표 문구) ②`🔍 장소 검색해서 저장`(검색창이 저장 모드로 바뀌고 결과를 탭하면 그 장소가 우리집/회사로 저장).
- **저장 뒤 탭** → 저장 좌표를 목적지로 넣고 **현재 선택한 이동수단(차량/도보/대중교통)으로 즉시 경로 계산·안내 시작**. 스트리밍을 아직 시작하지 않았으면 목적지 카드만 채우고 "시작하면 바로 안내합니다"를 알립니다.
- **길게 누르기** → `현재 위치로 변경` / `장소 검색해서 변경` / `저장된 위치 삭제`.
- 저장 위치: `SharedPreferences` `rokid_hud_prefs`의 `home_label`·`home_address`·`home_lat`·`home_lng`·`home_savedAt`, `work_*`(좌표는 float 정밀도 손실을 피해 문자열). 기기 밖으로 나가지 않습니다.

### 안경 음성 — "집/우리집/집으로/회사/회사로"
- `VoiceNavigator`가 음성 목적지 인식 단계에서 이 말들을 **저장된 좌표**로 바로 바꿔 확인 단계에 들어갑니다(장소 검색 생략). 음성 오타 `수리집`도 우리집으로 받습니다.
- 저장된 위치가 없으면 지어내지 않고 "폰 앱에서 먼저 저장해 주세요"라고 안내합니다.
- 기존 음성 검색을 해치지 않도록 `HomeWorkVoiceMatcher`가 조사·요청 표현(`으로/로/에/까지/가줘`)을 떼어 낸 뒤 **정확히 일치**할 때만 인정합니다 — `집현전`·`회사동`·`회사원`·`우리집 앞 편의점`은 일반 검색으로 갑니다.

### 안경 지도 주요 지점 라벨 (관공서·주요 교차로·유명 지점)
- **조회** (`MajorLandmarkClient`): 현재 위치 반경 **800m**.
  - **OSM Overpass**: `amenity`(police·fire_station·townhall·courthouse·hospital·university·college·bus_station·ferry_terminal), `office=government`, `railway`(station·subway_entrance), `highway=motorway_junction`, `shop`(department_store·mall), `tourism`(attraction·museum·viewpoint) 중 **이름이 있는 곳**, 그리고 `wikidata` 태그가 붙은 이름 있는 지점(= 백과사전 등재, "인터넷상 유명한 지점"). 공개 서버 3곳 폴백.
  - **위키백과 한국어 `list=geosearch`**: 주변 위키백과 문서 제목을 유명 지점 이름으로 사용(지역·목록 문서 제외). 예: 성심당본점.
  - **TMAP POI 키워드 보강**(경찰서·소방서·구청·지하철역): Overpass가 아무것도 못 찾았을 때만, 사용자가 입력한 appKey가 있을 때만 호출(무료 한도 절약). `lowerBizName`으로 종류를 구분해 `서해구청역`이 구청으로 오인되지 않게 했습니다.
- **선별** (`MajorLandmarkRanker`): 관공서(경찰서 100·소방서 96·구청/시청 92·정부기관 88) > 역 86 > 터미널 80 > 법원 78 > 병원 72 > 대학 66 > 주요 교차로 62 > 유명 지점 58 > 백화점 52, **거리 100m당 −2점**. 60m 안 같은 이름 계열은 하나만 남기고 **최대 5곳**. HUD 이름은 12자로 줄입니다(`인천광역시 서구청`→`서구청`, `서해구청역[인천2호선]`→`서해구청역`).
- **갱신·캐시** (`HudStreamingService`): **300m 이동 또는 60초**마다 다시 조회, 약 **500m 격자 캐시 30분 TTL**, 안경이 새로 연결되면 즉시 1회 전송.
- **전송** (`Messages.kt`, `ProtocolConstants.kt`, `ProtocolCodec.kt`): 새 메시지 `landmarks`(`lms`: `[{lat,lng,n:이름,k:종류}]`).
- **표시** (`HudState`, `BluetoothClient`, `HudView.drawLiveMap`): 지도 회전과 무관한 화면 좌표로 투영해 **수평 글자(12px) + 4px 마름모**. 지도 경계 밖·내 위치 화살표·이미 놓인 이름표와 겹치면 건너뛰고, 작은 미니 지도(폭 120px·높이 100px 미만)에서는 그리지 않습니다.

### 검증
- `:phone:testDebugUnitTest` **17개 통과** — 신규 `HomeWorkVoiceMatcherTest`(4) · `MajorLandmarkRankerTest`(5) + 기존 `KoreaSpeedCameraDbTest`(6) · `SpeedLimitRulesTest`(2).
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL — 폰·안경 모두 `versionCode 18` / `versionName "2.16"`.
- TMAP 보강 경로는 실제 appKey로 호출해 인천 서구 기준 `인천서부경찰서 235m`·`인천서해소방서 173m`·`서해구청 31m`·`서해구청역 151m`가 반경 안에서 정확히 걸러지는 것까지 확인했습니다.
- **실기기 확인 필요**: 안경 지도 라벨 표시·겹침 회피, 폰 카드 탭/길게 누르기, 안경 음성 "집/회사" 인식. 작업 환경 네트워크에서 Overpass 공개 서버가 502(용량 초과)여서 Overpass 실데이터 응답은 검증하지 못했고, 쿼리 문법만 다른 서버에서 정상 파싱을 확인했습니다.

## v2.21 — 도보 지도 확대 · 도보 화살표 · 도보 음성 · 업데이트/안경 자동 펌업 (versionCode 23, 2026-12-17)

**사용자 요청**: "도보 선택시 건물을 지금보다 더 크게"(재확인: "건물 즉 지도말야"), "도보 모드 화살표 표시 추가", "도보일 때 음성 안내 추가(직진 몇미터, 우회전)", 그리고 "자동 업데이트·안경 자동 펌업·업데이트 버튼"(balni-apt-deal v1.2와 동일 방식).

### 추가
- **도보 지도 확대**: 도보 타일 줌 18 → **19**(무료 타일 최대) + **캔버스 배율 1.6** → v2.20보다 건물 **3.2배**(교차로 자동 줌인 시 4배). 도보 타일은 1.6배 해상도에서 윤곽선을 다시 뽑아 선이 매끈하고, 글자·파편 판정 기준도 배율을 반영했습니다. 타일 캐시는 바이트(40MB) 기준으로 전환. 차량·대중교통은 그대로.
- **도보 회전 화살표**: 도보 전체화면 하단 가장자리 가운데 **78×78 상자 + 남은 거리**. 폰이 `step` 메시지에 다음 회전(`nMv`/`nIn`/`nLm`)을 실어 보내 **앞으로 갈 회전**을 가리키고, 구버전 폰은 기존 값으로 동작합니다.
- **도보 음성 안내**: `WalkVoiceRules`/`WalkVoiceAnnouncer`(순수 Kotlin). 120m/50m/18m 세 지점, 곧은 길 100m 단위, 목적지 40m, 도보 시작 안내. 단계별 1회, 시작 안내 중복 제거, 도보 스텝 기존 음성 억제, TTS 설정·피트 단위 존중.
- **업데이트·안경 자동 펌업**: `ReleaseManifest`/`UpdatePolicy`/`ApkTransfer`, 폰 `UpdateManager`(GitHub 공개 API·`Accept-Encoding: identity`·SHA-256 대조·FileProvider 설치), 안경 `version_info`·`apk_start/chunk/end` 수신·검증·`apk_result`, 폰 UI `앱 업데이트` 섹션(상태·`업데이트 확인 · 자동 펌업`·`안경 자동 펌업`·`연결 시 안경 자동 펌업` 스위치 기본 ON).

### 오류 발견·수정
- 도보 화살표가 **이미 지나온 회전**을 가리키던 문제(스텝 `maneuver` 는 스텝 *시작* 지점의 회전) → 다음 회전 정보를 프로토콜로 전달해 해결.
- 도보 음성이 스텝 변경 때만 `안내문장, 스텝길이`를 읽어 **"직진 몇 미터 후 회전"** 이 없던 문제 → 다음 회전까지 남은 거리 기준 안내로 교체.
- 확대 시 윤곽선이 계단처럼 굵어지고 지도 글자가 윤곽선으로 되살아나던 문제 → 확대 해상도 재추출 + 판정 기준 배율 반영.
- 시작 안내 직후 `직진 200미터 가세요`·`직진 365피트 후 우회전입니다`가 겹쳐 나오던 문제(시뮬레이션에서 발견) → 시작 안내에서 읽은 거리를 미리 표시.
- 회전 120m 경계에서 `직진 120미터 가세요`와 `직진 120미터 후 좌회전입니다`가 연달아 나오던 문제 → 회전 안내 구간과 직진 거리 안내 사이에 여유(10m)를 두고, 회전 직전 안내를 읽은 뒤에는 거리 안내로 되돌아가지 않게 수정.
- 목적지 안내가 40m·14m에서 두 번 나오던 문제(마지막 스텝에서 자기 자신을 목표로 잡음) → 다음 스텝이 없으면 안내하지 않음.

### 검증
- `:shared` 11 / `:phone` 41 / `:glasses` 22 = **74개 단위·시뮬레이션 테스트 전부 통과**.
  - `UpdateSystemTest`: 릴리스 JSON·노트·sha256 파싱, 버전 비교·자동 펌업 판단, 조각 재조립, 프로토콜 왕복, **모의 펌업**(깨진 조각 SHA-256 불일치 감지).
  - `WalkVoiceGuideTest`: 문장 규칙 + **인천 서구청 앞 도보 경로 2m 모의 GPS 걷기**(시작→120m→50m→지금→좌회전→목적지), 900m 직진 갱신, 피트 단위, 중복 없음.
  - `HudRenderPolicyTest`: 도보 줌 19·배율 1.6/2.0·3.2배, 다음 회전 우선, 5개 뷰포트 화살표 상자 경계·정중앙 40% 비움.
- 도보 HUD 미리보기 `downloads/rokid-maps-kr/preview_v2_21_walking.png`(실제 OSM 타일 z18/z19, `tools/hud_walk_preview.py`).
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL, aapt2 badging `versionCode='23' versionName='2.21'`.
- sha256 phone `c8b5a707d3fa886137cc5b4f677408323e9840764c515cd31698c2ad61cee52c` / glasses `466602b86f21362919c3d137e6b39144f5b4c443367b6a41cd309847f182307d`.
- **실기기 확인 필요**: 확대 배율 체감, 화살표 상자 위치, 도보 음성 출력, 폰 자체 설치·안경 자동 펌업(안경의 출처 불명 앱 설치 허용 포함).

## v2.19 — 우리집·회사 저장 수정 · 최근 검색 10개 (versionCode 21, 2026-12-17)

**사용자 요청**: "우리집,회사 저장이 안되네. 그리고, 검색기록 최근 10개 현출되게해줘"

### 오류 발견·수정 — 우리집·회사 저장 불가
- **원인**: `MainActivity.showHomeWorkSheet()`가 `AlertDialog.Builder(this).setMessage(...)`와 `.setItems(...)`를 **한 다이얼로그에 함께** 지정했습니다. 안내문이 들어간 다이얼로그에서는 목록이 화면에 자리를 받지 못해, 저장 전 시트의 `📍 현재 위치로 저장`·`🔍 장소 검색해서 저장`과 저장 후 시트의 `현재 위치로 변경`·`장소 검색해서 변경`·`저장된 위치 삭제` 행이 **보이지도, 탭되지도 않았습니다**. 폰에서 우리집/회사를 저장할 방법이 아예 없던 상태입니다.
- **수정**: `dialog_home_work.xml` 커스텀 뷰로 교체 — 위쪽에 안내문(작은 글씨), 아래에 **항상 보이는 52dp 항목 행**을 두고 행 자체에 클릭 리스너를 답니다. 저장 전에는 2행(`📍 현재 위치로 저장`, `🔍 장소 검색해서 저장`), 저장 후에는 3행(변경 2 + `🗑 저장된 위치 삭제`)이 뜨고, 제목·안내문도 저장/변경 상태에 맞게 바뀝니다.
- **스트리밍 전에도 저장**: `saveCurrentLocationAs()`가 `service?.getLastLocation()`만 읽어, 스트리밍을 시작하지 않았으면 (0,0)이라 "아직 GPS 위치가 없습니다"로 끝나던 문제를 고쳤습니다. 이제 ①스트리밍 서비스 마지막 위치 → ②`LocationServices.getFusedLocationProviderClient(this).lastLocation` → ③`LocationManager` GPS/NETWORK/PASSIVE 마지막 위치(가장 최근) → ④(Android 11+) Fused `getCurrentLocation` 1회 요청(12초 한도, 12초 안에 안 오면 포기) 순으로 현재 위치를 읽습니다. 좌표를 못 얻었을 때만 "폰 GPS를 켜고 잠시 뒤 다시 눌러 주세요" 안내를 띄웁니다.

### 추가 — 🕒 최근 검색 최대 10개
- **저장** (`RecentSearchesManager.kt`): 검색 결과를 골라 목적지로 삼을 때마다 검색어·결과 이름·좌표·시각을 `SharedPreferences` `rokid_hud_prefs`의 `recent_searches_v1` 키에 저장합니다. 최신이 맨 위, 같은 장소(이름 또는 검색어가 같고 좌표 50m 이내)는 하나만 남기고 새 항목이 위로, **최대 10개** 유지. 저장 형식은 `\u001F`(필드)·`\u001E`(레코드) 구분자를 쓰는 문자열이며 로직은 안드로이드와 분리한 `RecentSearchStore`에 두어 단위 테스트합니다.
- **표시** (`activity_main.xml`, `MainActivity.kt`): `저장된 장소` 버튼을 가로 2분할로 바꿔 옆에 **`🕒 최근 검색 (N)`** 버튼을 추가했습니다. 버튼을 누르거나, **검색어가 비어 있을 때 검색창을 탭**하면 최신순 목록이 바로 뜹니다(다시 누르면 `최근 검색 닫기`). 검색어 없이 검색 버튼을 눌러도 같은 목록이 뜹니다.
- **동작**: 항목을 **탭**하면 그 목적지가 선택되어 이동 수단을 고르고 `내비 시작`만 누르면 됩니다. **길게 누르면** `이 기록 삭제` / `최근 검색 전체 삭제`(/`취소`)를 고를 수 있습니다. 목록에는 🕒 아이콘으로 표시되고, 검색어와 결과 이름이 다르면 `검색어 → 결과` 형태로 보여 줍니다.
- 최근 검색은 저장된 장소 목록·최근 검색 재선택·우리집/회사 저장 모드에서는 쌓지 않습니다(실제 검색 결과를 고른 경우만).

### 검증
- `:phone:testDebugUnitTest` **25개 통과**(실패 0) — 신규 `RecentSearchesManagerTest` **8개**: 최대 10개 유지·최신순, 같은 장소 재검색 시 중복 없이 맨 위, 이름이 같아도 50m 넘으면 별도 항목, 한 기록 삭제(순서 유지·재삭제 안전), 저장 문자열 인코딩/복원, 구분자가 섞인 텍스트, 빈 값, 목록 문구(`검색어 → 결과`). 기존 `HomeWorkVoiceMatcherTest`(4)·`KoreaSpeedCameraDbTest`(6)·`MajorLandmarkRankerTest`(5)·`SpeedLimitRulesTest`(2) 유지.
- `:glasses:testDebugUnitTest` **12개 통과**(`OutlineFilterTest`), `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL — aapt2 badging 폰·안경 모두 `versionCode='21' versionName='2.19'`.
- sha256 — phone `307f12dd83d19b65180005443cec0d99b453b918e9e1f73228049e1ad40b395c`, glasses `e9424d09a818bb47bdff32a71d71bd2b0e4292d38c6a6e85b4b3bd491329f19f`.
- **실기기 확인 필요**: 저장 시트 항목 표시·탭, 스트리밍 전 저장, 최근 검색 목록 표시·탭·길게 눌러 삭제는 폰 실기기에서 확인해야 합니다(작업 환경에 기기가 없어 UI 동작은 직접 확인하지 못했습니다).

## v2.20 — 순수 경로선 HUD · 교차로 자동 줌인 · 시선 정중앙 비우기 (versionCode 22, 2026-12-17)

**사용자 승인**: 로키드·Even G1·BMW ConnectedRide·Garmin HUD 등 다른 AR 안경/HUD 내비의 호평받는 방식을 적용하라는 승인("응. 바로 진행해").

### ① 지도 배경 0% "순수 경로선 HUD 모드" (BMW ConnectedRide / Garmin HUD 방식)
- **설정** (`activity_main.xml`, `MainActivity.kt`, `HudStreamingService.kt`): 폰 설정에 **`지도 표시 방식`** 라디오(`mapStyleGroup`)를 추가했습니다 — `도로 단선 지도`(기본, 기존 v2.18과 호환) / `순수 경로선 HUD — 지도 없이 경로선만`. 선택값은 `SharedPreferences` `rokid_hud_prefs`의 `map_style` 키(`road` | `route_hud`)에 저장하고 `sendSettings(mapStyle=…)`로 안경에 즉시 전달합니다.
- **프로토콜** (`Messages.kt`의 `SettingsMessage.mapStyle`, `ProtocolConstants.FIELD_MAP_STYLE="mapStyle"`, `ProtocolCodec.kt`): `settings` 메시지에 `mapStyle`을 추가했습니다. 값이 없는 기존 v2.19 이하 메시지는 `road`로 해석합니다(하위 호환).
- **안경 렌더링** (`HudState.mapStyle`, `BluetoothClient.kt`, `HudView.kt`, `HudRenderPolicy.kt`): `route_hud`에서는 `drawLiveMap()`이 **`drawTiles()`를 호출하지 않아 배경 지도 타일을 한 장도 그리지(요청하지) 않습니다.** 완전 검정(투명) 바탕에 ① 꺾이는 녹색 경로선(더 두꺼운 `routeHudPaint` 10px + glow 22px) ② 현재 위치 방향 화살표 ③ 주요 지점 최대 5곳(단선 마름모 + 12px 이름) ④ 회전 화살표·남은 거리·속도/제한속도(상태줄 y=60)만 표시합니다. 나침반·지도 테두리·알림은 이 모드의 전체 화면에서 그리지 않습니다.

### ② 교차로 접근 시 자동 줌인 (885rokidOS Auto-Zoom 방식)
- `HudRenderPolicy.shouldAutoZoom()` / `effectiveZoom()`: 다음 안내가 주요 교차로(좌·우회전·급회전·유턴·분기점·램프·회전교차로)이고 남은 거리가 **250m 이내**이면 지도를 **한 단계 확대**(차량·대중교통 16→17, 도보 18→19), 교차로를 지나 직진·출발·도착·완만한 꺾임으로 바뀌거나 280m 밖으로 멀어지면 원래 줌으로 복귀합니다(250m 경계 깜빡임 방지 히스테리시스 280m).
- `HudView.computeMapZoom()`이 프레임마다 `zoom`을 정해 **도로 단선 지도 타일 요청 zoom과 경로선 좌표 투영(스케일)** 양쪽에 함께 적용합니다 — 경로선 HUD에서도 교차로가 가까워지면 경로선이 2배 확대되어 어느 갈림길인지 한눈에 들어옵니다. 직진 구간·안전운전 모드에서는 자동 줌인하지 않습니다.

### ③ 시선 정중앙 비우기 (Even G1 / BMW Peripheral HUD 배치)
- `HudView.drawFullScreenLayout()`: 지도·경로선을 화면 전체에 깔고, **경로 안내 텍스트·회전 화살표·남은 거리는 상단 띠(상태줄 y=60 바로 아래, 화면 높이 30% 위)**에만 그립니다. 과속 배지가 뜨면 그 아래에서 시작하고, 상단 띠는 30% 선에서 잘라 정중앙으로 내려가지 않습니다.
- **속도/제한속도·상태줄**은 기존대로 상단 `y=60`(시스템 바 아래 여백 유지), 모드 표시는 오른쪽 위 구석, 나침반은 오른쪽 위 구석(도로 단선 모드)에 둡니다.
- **알림·다음 단계·안전운전 패널·하단 화살표 상자**는 화면 높이 70% 아래(하단 가장자리)에만 그립니다. 정중앙 40% 구간(y=192~448, 480×640 기준)에는 글자·상자·화살표가 없습니다.
- **회전 경고 오버레이** (`drawTurnAlertOverlay`): 예전처럼 화면 15~85%를 반투명으로 덮고 정중앙에 92px 화살표를 그리던 것을 **상단 띠 안(상태줄 아래~30% 선)** 으로 옮겼습니다 — 왼쪽에 56px 회전 화살표, 오른쪽에 남은 거리·안내 문구. 운전 시야 정중앙을 가리지 않습니다.
- 차선 박스(도보·대중교통)·미니 스트립/스플릿·코너·요약 레이아웃은 기존 동작을 유지합니다.

### 검증
- `:phone:testDebugUnitTest` **27개 통과**(실패 0) — 신규 `MapStyleSettingsCodecTest` **2개**(`route_hud` 설정 왕복, 기본값·구버전 메시지 `road`), 기존 `HomeWorkVoiceMatcherTest`(4)·`KoreaSpeedCameraDbTest`(6)·`MajorLandmarkRankerTest`(5)·`RecentSearchesManagerTest`(8)·`SpeedLimitRulesTest`(2).
- `:glasses:testDebugUnitTest` **19개 통과**(실패 0) — 신규 `HudRenderPolicyTest` **7개**(순수 경로선 모드 플래그·타일 0장, 250m 자동 줌인·280m 히스테리시스·직진 복귀, 도보 18→19·최대 줌, 교차로 방향 분류, 정중앙 40% 비우기 배치), 기존 `OutlineFilterTest`(12).
- `:phone:assembleDebug :glasses:assembleDebug` BUILD SUCCESSFUL — aapt2 badging 폰·안경 모두 `versionCode='22' versionName='2.20'`.
- dex 문자열 확인: 폰 `route_hud`·`mapStyle`, 안경 `HudRenderPolicy`·`AUTO_ZOOM`·`route_hud`·`mapStyle`; 폰 APK 리소스에 `지도 표시 방식`·`순수 경로선 HUD`·`도로 단선 지도` 문구 포함.
- sha256 — phone `861da7ade40e5674b7a9307dfcb43f23e2d05e4b35a86396496677e5d91fdc2d`, glasses `593845c84c52961e24a6cb652ae4b224331c5b24fdf52c1df6faf980781d4e79`.
- **실기기 확인 필요**: ① 폰 설정 `지도 표시 방식`을 `순수 경로선 HUD`로 바꿨을 때 안경에 타일 없이 경로선·화살표·주요 지점·상단 안내만 뜨는지 ② 교차로 250m 안에서 지도·경로선이 한 단계 확대되고 지나면 원래 줌으로 돌아오는지 ③ 정중앙 40% 구간에 안내 글자·회전 화살표가 없는지 ④ 상단 띠에서 안내 문구가 잘리지 않는지. 작업 환경에는 폰·안경 실기기가 없어 실제 화면 동작은 직접 확인하지 못했습니다.

## v5.4 — 🧭 순정 내비 알림 연동 ON/OFF (네이버지도·티맵·카카오내비·카카오맵) · 알림 1순위 단속/제한속도 · 회전 300m 이내 카카오 보조 차선 (versionCode 52, 2026-12-19)

> 요청 핵심: 순정 내비 앱의 진행 중 알림을 안경 하단 3분할 `#00FF66` HUD 로 미러링하는 **`순정 내비 알림 연동 ON/OFF` 스위치** (기본 OFF → v5.3 자체 내비 100% 보존).
> **접근성 서비스(`AccessibilityService`)·비공식 화면 크롤링 없음** — 순수 `NotificationListenerService` + 공식 API + 자체 GPS/DB 만 사용.
> 예시 지명은 공개 예시(`만수로`, `만수사거리`)만 사용.

### ① 설정 — `순정 내비 알림 연동 ON/OFF` · 알림 접근 권한 안내 · `보조 차선 힌트 ON/OFF`
- 세부 설정(`settings_panel_detail.xml`) 맨 위 `순정 내비 알림 연동` 카드: `switchMirrorNav`(기본 OFF) · `switchMirrorLaneHint`(기본 ON) · `mirrorNavStatusText`(권한 상태) · `btnMirrorNotifAccess`(`설정으로 이동`) · `mirrorNavAppsText`(지원 앱 4종).
- ON 으로 켜면 `isNotificationListenerEnabled()` 로 Android 알림 접근 권한(`Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`) 확인 → 미허용이면 `showMirrorNavPermissionDialog()`(안내 + `설정으로 이동`/`취소`) → 설정에서 허용하고 돌아오면 `maybeCompleteMirrorNavEnable()` 이 자동으로 ON.
- `MirrorNavSetting`(기본 OFF · `EncryptedSharedPreferences`) · `MirrorLaneHintSetting`(기본 ON) · 1.5초 캐시(`loadCached`).

### ② 알림 수신 — 기존 `HudNotificationListenerService` 하나만 확장 (중복 서비스 없음)
- 지원 패키지: 네이버지도 `com.nhn.android.nmap` · 티맵 `com.skt.tmap.ku` · 카카오내비 `com.locnall.KimGiSa` · 카카오맵 `net.daum.android.map`.
- `ExternalNavNotificationParser`(순수 Kotlin): `title/text/subText/bigText` 에서 차량(회전 방향·남은 거리·교차로/도로명·`도착 HH:MM`·`남은 38분 · 24.5km`·`50km 단속`/`단속 250m (50km/h)`), 대중교통(노선·정류장/역·남은 정거장·하차/환승), 도보·자전거(거리·방향) 파싱. 내비 무관 알림·다른 앱은 `null` → 기존 알림 미러링 경로 그대로.
- `onNotificationRemoved` 에서 같은 앱의 진행 중 알림이 더 없으면 연동 상태 해제, 마지막 알림 뒤 90초(`MIRROR_STALE_MS`) 지나도 해제.

### ③ 소리 중복 0건 — `MirrorNavPolicy.muteSelfVoiceInMirrorMode`
- 연동 ON 이면 `NavigationManager` 콜백(도보·차량·안내 음성)·폰 TTS 콜백·합성 차임 4종(`playSpeedAlertChime`/`playSpeedAdvanceChime`/`playOverspeedWarningChime`/`playOverspeedNoticeChime`)·과속/카메라/보호구역/구간단속 음성을 모두 음소거. 음성 안내·과속 경고는 순정 앱이 폰에서 그대로 출력. OFF 면 v5.3 과 동일.

### ④ 단속/제한속도 우선순위 + GPS 속도
- `MirrorNavPolicy.topChip`: **순정 알림 1순위**(`camera_noti`) → 로컬 DB(`공사중`·사고·정체·보호구역·음성 제보) → 경찰청 31,073곳 단속카메라 DB(`camera_db`/`mobile`) → 보호구역/구간단속 — 후보 중 가장 가까운 것. 알림 제한속도가 있으면 도로 제한속도보다 우선.
- 폰 GPS 현재 속도(`km/h`)·방위(나침반 N)·과속 판정(허용속도 반영)을 연동 HUD 에 그대로 표시(`! 과속` 점멸).

### ⑤ 회전 300m 이내 카카오 보조 차선(4칸) + 폴백
- `MirrorLaneHintClient` + `MirrorLaneHintGate`: 회전 방향 + 300m 이내 + 힌트 ON + 카카오 REST 키 있음일 때만 공식 카카오모빌리티 길찾기 1회 경량 조회(현재 위치 → 회전 방향쪽으로 꺾은 회전 너머 지점). **캐시 60초 · 쿨다운 20초 · 단일 스레드**로 과도한 호출 방지(10초간 알림 10회 → 조회 1회).
- 같은 방향·비슷한 거리(오차 `max(150m, 예상거리×50%)`)의 회전 안내가 확인되면 `MirrorNavPolicy.kakaoLaneHint` → `우회전 3·4차선 (보조 참고)` + 4칸(`S,S,R,R`). 키 없음/실패/불일치면 `fallbackLaneHint` → `우회전 → 우측 차선`(`S,S,S,R`). 직진·300m 밖·OFF 면 가운데 60% 완전 비움.
- **한계 명시**: 카카오모빌리티 길찾기 응답에는 차선 수 필드가 없다(2026-12-19 실측 확인 — `roads[]` 는 name/distance/duration/traffic_speed/traffic_state/vertexes). 그래서 성공 힌트에도 항상 `(보조 참고)` 를 붙이고 4차선 기본 참고값을 쓴다.

### ⑥ 프로토콜 — 하위 호환 필드 추가
- `StateMessage`: `mirrorMode`(false 생략) · `mirrorSource`(`naver`/`tmap`/`kakao`) · `mirrorEtaText` · `mirrorRemainText` · `mirrorLaneHint` · `mirrorLaneCodes` · `mirrorChipText` · `mirrorChipKind`.
- `ProtocolCodec.encodeState/decode` 에서 값이 있을 때만 싣는다 — v5.3 이하 폰/안경과 완전 호환(구버전 JSON 은 기본값으로 해석, 새 폰이 OFF 면 연동 필드를 싣지 않음).

### ⑦ 안경 연동 HUD (`HudRenderPolicy` + `HudView`, `#00FF66` 단색)
- `drawMirrorLayout`: 상단 우측 `84%`+배터리 글리프 · 상단 중앙 단속/공사 칩(카메라·공사·경고 아이콘 + `순정 내비 알림 1순위`/`경찰청 단속 DB 보완`/`도로 위험 알림` 보조 라벨) · 가운데 60% 직진 완전 비움(회전 300m 이내에만 `카카오 보조 차선` 4칸+라벨) · 하단 3분할(좌 속도·제한속도 원·`● 순정 연동 ON`·과속 점멸 `! 과속` / 중 회전 화살표·거리·교차로명·출처 `네이버내비 알림`·대중교통은 노선·정류장·남은 정거장 한 줄 / 우 `도착 19:12`·`남은 38분 · 24.5km`·나침반 N).
- 연동 모드에선 기존 자체 중앙 AR(`drawWalkArOverlay`/`drawDriveArOverlay`)·경고 밴드·상태줄·자체 속도 패널을 그리지 않는다(호출 줄은 그대로, `isWalkArShown()/isDriveArShown()` 이 `mirrorMode` 에서 false). OFF 면 v5.3 화면 100% 그대로.

### ⑧ 검증
- 단위·E2E **1076개 전수 통과**(실패 0) — shared 97 · glasses 254 · phone 725. 신규: `ExternalNavNotificationParserTest`(8) · `MirrorNavPolicyTest`(11) · `V54GlassesTest`(8) · `V54UiWiringTest`(9) · `V54E2ESimulationTest`(시나리오 A~E × 2라운드, 5).
- 예상화면 2장: `screenshots/preview_phone_v5_4_mirror.png`(연동 스위치 ON/OFF·권한 안내·지원 앱·보조 차선 ON/OFF) · `screenshots/preview_glasses_v5_4_mirror.png`(직진 60% 비움 / 우회전 300m 카카오 보조 차선+과속 / 대중교통 알림 예시).
- **실기기 확인 필요**: 실제 순정 앱 알림 문구 차이, 알림 접근 권한 허용 흐름, 안경 HUD 표시, 카카오 보조 조회 실동작(키·쿼터)은 여기서 검증하지 못함.

## v5.3 — 🧭 네이버지도 UX 벤치마킹: 장소 시트 → 도착 → 이동수단(자전거) · 대중교통 필터·큰 총 소요시간 · 경로 비교 카드 · 고속도로·IC/JC 방면 안내 (versionCode 51, 2026-12-19)

> 요청 11개 항목: ① 대중교통 승차 배너·남은 정거장 ② 대중교통 총 소요시간·필터 ③ 검색 → 장소 목록 → 선택 → 옵션 ④ 고속도로·IC 진입/진출 상세 + `{고속도로명}으로 진입하세요` ⑤ 유튜브 `fBoGBWuXjXQ` 벤치마킹 ⑥ 카카오맵 데이터 연동 점검(공식 API만) ⑦ `도착` → 이동수단 흐름 ⑧ 자전거 ⑨⑩⑪ 네이버지도 스타일 카드·시트·경로 비교.
> 참고 스크린샷 3장의 실제 출발지·주소·차량명은 코드·테스트·문서에 **넣지 않았다**(공개 좌표 인천광역시청 37.4563, 126.7052 · 서울역 37.5547, 126.9707 만 예시). 예상화면: `screenshots/preview_phone_v5_3_place.png` · `screenshots/preview_phone_v5_3_routes.png` · `screenshots/preview_phone_v5_3_transit.png` · `screenshots/preview_glasses_v5_3.png`.

### ①·② 대중교통 — 승차 배너 · 정거장 남음 · 큰 총 소요시간 카드 · 필터 5종
- **승차 배너(폰 상단 배너 + 안경 3분할 맨 아래 한 줄)** — `V53TransitBannerPolicy`: 도보 중 `🚶 시청앞 정류장까지 240m · 72번 버스 탑승`, 정류장 45m 안·승차 대기면 `🚏 시청앞 정류장 · 72번 버스 탑승`, 지하철은 `🚇 인천역 · 1호선 인천 방면 열차 탑승`. 프로토콜 `trBrd`(StateMessage `transitBoardText`) → `NavigationManager.updateTransitBoardText()` → `HudStreamingService.transitBoardBannerText()`. 폰은 `navGuidanceBanner` 와 진행 바에, 안경은 `tripleTransitBannerText(board, arrival)` 로 실시간 도착 줄보다 우선 표시(글자가 길면 `tripleTransitBannerTextSize` 로 줄임).
- **탑승 중 현재 정류장 + 남은 정거장** — 표시 문구를 `3정거장 남음` 으로 통일(`buildTransitInfo` · `buildTimeBasedTransitInfo` · 데모). 폰 진행 바 `현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 3정거장 남음`, 안경 도로명 줄은 `tripleTransitStopLabel()` 로 `남동구청 · 3정거장 남음`(15f). 음성 문장(`…정류장 남았습니다`)은 그대로.
- **`V53TransitOptionPolicy`** — `TransitFilter` 5종(`전체`·`최단시간`·`최소환승`·`버스만`·`지하철만`, 칩에 개수 `버스만 1`). 카드: `badgeLine`(최단시간/최소환승/최적) → **`headline` 30sp 큰 총 소요시간**(`2시간 52분`) → `scheduleLine`(`오후 6:10 - 오후 7:25 · 15,000원`) → 구간 줄(`🚌 3-2 · 인천종합터미널 > 서산공용버스터미널 · 1시간 33분 · 1,500원`, 도보 `🚶 도보 240m · 3분`). 결과 없으면 `emptyMessage`.

### ③·⑦·⑩ 검색 → 장소 시트(출발/도착/공유) → `도착` → 이동수단 선택
- `V53PlaceFlowPolicy` — `stageAfterSearchResultTap()` = `PLACE_SHEET`(검색 즉시 대중교통 경로를 부르지 않는다), `stageAfter(DESTINATION)` = `MODE_SELECT`, `ORIGIN`/`SHARE` 는 시트 유지. `sheet()` = 제목·유형(카카오 분류 우선, 없으면 이름으로 추정)·`관공서 · 1.2km`. `shareText()` = 카카오맵 공개 링크 `https://map.kakao.com/link/map/{이름},{lat},{lng}` + 주소(키 없음).
- `activity_main.xml` 하단 `v53PlaceSheet`(제목·부제·주소·`출발`/`도착`/`공유`/`✕`) · `onItemSelected` 는 `showPlaceSheet(picked)` 로 끝난다 · `btnPlaceDestination` → `confirmPlaceAsDestination()` → `onDestinationConfirmed()` → 이동수단 칩 라벨에 예상 시간(`대중교통 2시간 52분`) + `loadModeEstimates()` + `refreshModeContent()`.
- `출발` 은 경로 미리보기 기준 출발지(`customOrigin`)로만 쓰고, 실제 안내는 현재 GPS 위치에서 출발 — 300m 이상 다르면 `shouldWarnCustomOrigin` 으로 시작 시 토스트.

### ④·⑤ 차량 — 고속도로·IC/JC 진입/진출 안내 + 카카오내비 방면음성 벤치마킹
- `V53HighwayGuidancePolicy` — 스텝의 `guideText/guideName`(카카오 `guides[].guidance/name`) 또는 기존 안내문에서 `ENTER`(고속도로 입구)·`EXIT`(고속도로 출구)·`DIRECTION`(`… 방면으로 왼쪽 방향`)·`JUNCTION`(JC)·`IC`·`TOLLGATE`(톨게이트 진입) 판별. 직전 `DIRECTION` 스텝에서 **방면·좌우를 이어받는다**.
- **음성**(`HighwayGuideVoiceTracker` + `StepVoiceTracker.markSpoken`) — 스텝마다 사전 1회(진입/IC/JC/요금소 1km, 그 밖 500m) + 직전 1회(150m), 중복 0. 문형은 유튜브 `fBoGBWuXjXQ`(카카오내비 방면음성 모음)에서 학습:
  - `800m 앞 서인천IC 서울 방면 왼쪽에 고속도로 입구입니다.`
  - `잠시 후 경인고속도로로 진입하세요.` (요청 문구 — 받침에 따라 로/으로, `josaRo`)
  - `잠시 후 신월IC 서울 방면 왼쪽 도로입니다.` · `이어서 고속도로 입구입니다.` · `이어서 요금소가 있습니다.`
- **표시** — 폰 배너 `🛣 서인천IC · 경인고속도로 진입 · 서울 방면 · 400m`(`displayText`), 안경 도로명 줄은 짧은 `hudText`(`경인고속도로 진입` · `신월IC 출구` · `서운JC 분기` · `인천TG 요금소` · `서울 방면`) + 배지 `highwayGuideBadge`(기존 `고속도로 진입` 배지와 중복 금지). 프로토콜 `hwG/hwK`.

### ⑥ 카카오 공식 API 연동 (저작권·약관 준수 — 비공식 크롤링 없음)
- **카카오모빌리티 길찾기** `KakaoDirectionsClient` (`https://apis-navi.kakaomobility.com/v1/directions`, `Authorization: KakaoAK {REST 키}`) — `priority=RECOMMEND|TIME|DISTANCE`, `alternatives=true`. 2026-12-19 실측: HTTP 200, `summary.fare.toll`(통행료)·`sections[].roads[]`·`sections[].guides[]`(type 5/10/84 등) 정상. `RoutingEngine.getDrivingOptions()` 가 차량 경로·경로 비교 후보의 주 소스(키 없거나 실패 시 기존 `네이버 → TMAP → Google → OSRM` 으로 폴백).
- **카카오 로컬 키워드 검색** `KakaoLocalClient` (`https://dapi.kakao.com/v2/local/search/keyword.json`) — 키가 있으면 검색 결과 보강. 2026-12-19 실측: 현재 키의 앱에서 **HTTP 403 `disabled OPEN_MAP_AND_LOCAL service`** → 카카오디벨로퍼스에서 해당 앱의 **카카오맵(지도/로컬) 사용 설정을 켜야** 동작. 코드는 403 이면 `kakaoLocalDisabled` 로 그 세션에서 건너뛰고 기존 검색원은 그대로.
- API 입력 패널 `카카오 REST API 키` 칸(`etKakaoKey` · 👁️ 보기/숨기기 · 📋 복사 · EncryptedSharedPreferences, 하드코딩 키 없음).

### ⑧ 자전거
- `TravelMode.BICYCLE("bicycle", "자전거")`, 상단 칩 `🚲 자전거`(4종: 대중교통·차량·도보·자전거). 경로: Google bicycling(키 있으면) → **OSRM 공개 `routed-bike`**(무료·키 불필요 — 2026-12-19 HTTP 200 확인). TMAP 은 자전거 미지원을 명시적 예외로 안내. 안경 `TripleIconMode.BICYCLE`(벡터 자전거 아이콘).

### ⑨·⑪ 차량 경로 비교 카드 — `실시간 추천` · `무료우선` · `큰길`
- `V53RouteOptionsPolicy` — 후보를 `distinct`(거리·시간 5% 안이면 같은 후보) 후 맨 위에 제목+배지(`최단시간`), **가장 큰 시간**(`1시간 42분`), `124km · 통행료 4,830원`, 도착 예정 시각, 기준 대비 `비교 +1시간 3분 · +18km`.
  - `실시간 추천` = 카카오 `RECOMMEND`, `무료우선` = 통행료 0원 후보(유료뿐이면 정직하게 `통행료 최소`), `큰길` = 고속도로 1.0·대로 0.6 가중 비중 25% 이상 후보. 없는 옵션은 지어내지 않는다(후보 1개면 카드 1장).
- `activity_main.xml` `routeOptionScroll`/`routeOptionList` 가로 스크롤 → `renderDrivingOptions()` · 선택 시 테두리 강조 + `applySelectedDrivingOption()` → `drawIdleRouteOnMap()`(미리보기 경로선) → `길안내 시작` 시 `chosenDrivingCard.result` 로 `startNavigationWithRoute()`.

### 검증
- 단위·시뮬레이션 테스트 **1027개 전부 통과** — shared 97 · glasses 247 · phone 683 (v5.2 973 → 신규 54: `V53TransitOptionTest` · `V53RouteOptionsTest` · `V53HighwayGuidanceTest` · `V53PlaceFlowTest` · `V53TransitBannerTest` · `KakaoClientTest` · `V53UiWiringTest` · `V53E2ESimulationTest`(시나리오 A 대중교통 · B 고속도로 음성 · C 자전거·경로 카드, 각 2라운드) · `V53GlassesTest`).
- v5.2 기능 18가지·`targetSdk 36` edge-to-edge·`onTimeout()`·`CrashRecorder`·`v2.28`/`v3.8` 백업 태그 그대로.

## v5.1 — 🚑 길안내 시작 즉시 종료(크래시) 수정 · edge-to-edge 인셋 · 지도 파란 바다 수정 (versionCode 49, 2026-12-19)

> 사용자 신고: **"왜 폰앱 길안내시 다운되지?"** → **"바로 꺼져. 맵이 안뜨는거아냐?"** / **"오류보고에는 아무기록도 없어"**
> 실기기 스크린샷: 헤더 `Balni 내비`·`📡 스트리밍 OFF`·`⚙️` 윗부분이 상태바에 반쯤 잘림 + 전면 지도가 온통 하늘색 바다(중앙에 파란 화살표 하나).

### ① 진짜 크래시 원인 — `NavigationManager.laneTurnsAt()` 의 v3.6 회귀 (빈 `steps` 에서 `coerceIn(0, -1)`)
- v5.0 폰 앱에서 **`길안내 시작` 버튼을 누르자마자 즉시 앱이 종료**됐다. 흐름은 `onClick → startNavigation() → NavigationManager.startNavigation()` 이
  `isNavigating = true` 로 두고 `calculateRoute()` 를 백그라운드 스레드에서 시작하는 것. **경로 결과가 오기 전까지 `steps` 는 비어 있다.**
- 그 사이 첫 GPS fix 가 들어오면 `HudStreamingService.onLocationUpdate()` 가 `navigationManager.laneTurnsAt(outLat, outLng)` 를 부른다.
  v3.6(68071a7)에서 `laneTurnsAt()` 이 `val idx = currentStepIndex.coerceIn(0, steps.size - 1)` 로 바뀌면서,
  **`steps.size == 0` 이면 `coerceIn(0, -1)` → Kotlin 이 `IllegalArgumentException: Cannot coerce value to an empty range: maximum -1 is less than minimum 0` 을 던진다.**
  (v3.0~v3.5 는 `currentGuidanceTurn()` 이 `steps.isEmpty()` 를 걸러 `return ""` 으로 안전했다 — v3.6 회귀.)
  이 때문에 실제 주행 안내(v3.6 이후 처음 실기기 시도)에서 시작 버튼 → 0.5~2초 안에 앱이 즉사했다.
- **수정 (`StepIndexGuard.kt` 신규 · `NavigationManager.kt`)**
  - `StepIndexGuard.indexOrNull(currentIndex, stepCount)` / `nextIndexOrNull(...)`: 스텝 수가 0 이하면 **`null`**(예외 없음), 아니면 `0..size-1` 로 가둔 인덱스.
  - `laneTurnsAt()` — `steps` 스냅샷을 잡고 `StepIndexGuard.indexOrNull(...) ?: return ""` 로 먼저 확인.
  - `getDistanceToNextStep()` — 다음 스텝 인덱스를 `StepIndexGuard.nextIndexOrNull(...)` + `getOrNull` 로, `remainingEtaMinutes()` 도 같은 가드.
  - `onLocationUpdate` 의 `steps[currentStepIndex + 1]` → `steps.getOrNull(...) ?: return`.
  - `steps` · `isNavigating` · `currentStepIndex` 에 `@Volatile` — 경로 계산 백그라운드 스레드가 `steps` 를 통째로 바꿔도 메인 스레드가 안전하게 본다.
- **안전망** — 이제 위치 콜백·경로 결과 화면 갱신·지도 200ms 틱·배너 1초 틱에서 예상치 못한 예외가 나도 앱을 죽이지 않고
  `CrashRecorder.append(...)` 로 `crash_log.txt` 에 남긴다("오류보고에 아무 기록도 없음" 재발 방지).
  - `HudStreamingService.onLocationUpdate(loc)` → `try { onLocationUpdateInternal(loc) } catch (e: Exception) { CrashRecorder.append(...) }`
  - `MainActivity.onRouteCalculated` · `navMapUpdateRunnable` · `walkDistanceRunnable` → `recordNonFatal(...)`
- **메인 스레드 ANR/발열 예방 (v5.0 에서 틱마다 EncryptedSharedPreferences 를 읽던 것)**
  - `SignalDisplaySetting.loadCached()` · `V5ExtrasSetting.loadCached()` — `SettingCachePolicy` 로 1.5초 캐시(저장 시 즉시 갱신, 시계 역행·캐시 없음은 다시 읽기).
    지도 자동 확대 틱(200ms)이 `v5ExtrasOn()` 을, 1초 배너 틱이 `signalDisplayOn()`·`v5ExtrasOn()` 을 부르던 것을 캐시로 대체.
  - `TrafficSignalClient.refresh()` — 메인 스레드에서 `RouteApiSettings.load()`(EncryptedSharedPreferences 10여 키 복호화)를 하던 것을
    **백그라운드 실행기 안**으로 옮기고, 메인에서는 거리·간격·`inFlight` 확인만 한다.

### ② edge-to-edge 시스템 바 겹침 (Android 15/16, targetSdk 36)
- `EdgeToEdgePolicy`(순수) — 상태바·디스플레이 컷아웃·내비게이션 바·IME 인셋(px) 중 큰 값을 위/아래 패딩으로 계산(음수 0).
- `MainActivity.applyEdgeToEdge()` — `WindowCompat.setDecorFitsSystemWindows(window, false)` + 루트(`rootLayout`)에
  `ViewCompat.setOnApplyWindowInsetsListener` 로 `mainRoot`·`settingsOverlay`·`navOverlay` 에 패딩 적용,
  상태바·내비게이션 바 아이콘은 밝은 색(`isAppearanceLight… = false`). 지도(`navMapView`)는 시스템 바 뒤까지 꽉 차게 유지.
- 결과: 헤더 `Balni 내비`·`📡 스트리밍`·`⚙️`·설정 뒤로가기·하단 시트·길안내 상단 바·하단 진행 바가 시스템 바에 가리지 않는다.

### ③ 지도가 온통 하늘색 바다 (위치 수신 전 (0,0))
- `MapDefaultCenterPolicy`(순수) — 유효 좌표 확인(`(0,0)`·범위 밖·NaN 제외)과 우선순위 선택:
  **마지막 유효 위치(기기에 저장) → 저장된 🏠 집 → 🏢 회사 → 인천광역시청(공개 좌표 37.4563, 126.7052)**.
  개인 주소는 코드·테스트에 넣지 않는다.
- `MainActivity.initNavMap()` — 시작 중심을 `defaultMapCenter()` 로 잡고, 내 위치 마커는 실제 위치를 받기 전까지 `setVisible(false)`.
- `centerIdleMap()` · `navMapUpdateRunnable` — `(0,0)` fix 는 무시하고 기본 중심을 유지, 유효 fix 가 오면 마커 표시·최근 위치 저장(약 20m 이동 시).
- `startNavigation()` — GPS fix 가 아직 없으면 `(0,0)` 출발 경로를 계산하지 않고 `현재 위치를 확인 중입니다 — GPS 수신 후 잠시 뒤 다시 눌러 주세요` 토스트.
- `HudApplication` — osmdroid `Configuration.userAgentValue = packageName` (OSM 타일 서버 정책 대응).

### 검증
- 단위 테스트 **901개 전수 통과** (shared 89 · glasses 229 · phone 583, 실패 0) — 신규 `V51CrashFixTest` 11개:
  옛 `coerceIn(0, -1)` IllegalArgumentException 재현, `StepIndexGuard` 빈 스텝 안전, `laneTurnsAt` 소스 가드 확인,
  `onLocationUpdate` CrashRecorder 안전망, 설정 캐시 TTL, `TrafficSignalClient` 백그라운드 키 읽기,
  `EdgeToEdgePolicy` 인셋 계산, `MapDefaultCenterPolicy` 유효성·우선순위, User-Agent 설정.
- `phone`/`glasses` `versionCode 49 / versionName "5.1"`, 서명 `e1044484…` 동일 키, zipalign OK, 원격 `sha256sum -c` 검증.
- **실기기 확인 필요**: 실제 길안내 시작 후 크래시 없이 주행 안내가 뜨는지, 헤더가 상태바 아래에 온전히 보이는지, 위치 수신 전 지도가 인천/최근 위치 지도로 뜨는지.

## v4.6 — TMAP 벤치마킹: 600m 단속 예고 · `띵동~` 과속 경고음 · 지하차도/고가 예고 · 오른쪽 미니맵 강화 (versionCode 47, 2026-12-19)

> 사용자 요청: 참고 유튜브 쇼츠 `T-MAP내비게이션 경고음 뜻 알고 계신가요?` — ① 600m 앞 신호·과속 단속 구간 사전 예고 ② 제한속도 초과 시 즉시 `띵동~` 경고음 ③ 지하차도·고가 진입을 지도에 직관적으로 구분 표시. "증강현실은 유지하면서 오른쪽 지도표시를 티맵 벤치마킹."
>
> **저작권·법규**: TMAP의 실제 음원·문구·지도 타일/이미지·상표 자산은 복제하지 않았다. UX 타이밍·표현 방식·안내 구조만 벤치마킹했고, `띵동~` 차임은 순수 코드(PCM 사인파+배음)로 직접 합성한 오리지널 차임이다.

### ① 600m 단속구간 사전 예고 (`SpeedCameraVoicePolicy.kt`, `SpeedCameraAdvanceTracker`)
- 전방 단속카메라 탐색 반경을 500m → **640m**(`CAMERA_LOOKAHEAD_M`)로 넓혀, 카메라가 처음 반경 안에 들어오면 카메라당 1회 사전 예고를 보낸다(`onSpeedCameraAdvance`).
  - 신호과속: `약 600미터 앞에 시속 50킬로미터 신호과속 단속 구간입니다.` (`typeMask` 에 `TYPE_SIGNAL`)
  - 과속: `약 600미터 앞에 시속 50킬로미터 과속 단속 구간입니다.`
  - 구간단속: `약 600미터 앞에 시속 80킬로미터 구간단속 구간입니다.`
  - 이동식 제보: `약 600미터 앞에 이동식 단속 카메라 제보가 있습니다. 시속 50킬로미터 구간입니다.`
  - 제한속도를 모르면 시속 부분을 뺀 `약 600미터 앞에 과속 단속 구간입니다.`
- 중복 방지: 카메라 키별 1회 + 20초 쿨다운(`RE_ANNOUNCE_COOLDOWN_MS`), 카메라가 반경 밖으로 멀어지면(`retain`) 기록을 지워 재접근 때 다시 안내.
- 기존 500m TTS 1회 알림은 **300m 2차 짧은 알림**(`CAMERA_ALERT_RANGE_M = 300.0`, `onSpeedCameraAlert`)으로 정리해 600m 예고와 겹치지 않게 했다. `'과속 시 경고음만'` 설정은 300m 상세 TTS만 막고, **600m 예고는 길안내 음성(`ttsEnabled`) ON 이면 읽는다.**
- 거리 문구는 `SpeedCameraVoicePolicy.distancePhrase()` — 50m 단위 반올림, 1km 이상은 킬로미터.

### ② 자체 합성 `띵동~` 과속 경고음 (`SpeedAlertChimeSynth.kt`, `SpeedAlertChime.kt`, `SpeedAlertPolicy.kt`)
- **`띵동~` 2음 차임** — `띵` E5(659.26Hz, 150ms) → `동~` C5(523.25Hz, 380ms), 사이 25ms. 코사인 어택 10ms · 여운 90ms · 종소리 감쇠(1→0.45) · 2배음 18% · 3배음 5%, 피크 0.40(−8dBFS) 클리핑 0. 실제 TMAP 음원을 쓰지 않은 순수 합성.
- `SpeedAlertChime` 이 `AudioTrack`(USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)으로 재생하고, **재생 종료 250ms 뒤 자동 stop·release**, 새 재생 전 이전 트랙 정리, **`stopNavigation`(길안내 종료)·`onDestroy`·`disconnectAndStop` 에서 반드시 해제**. AudioTrack 실패 시 `ToneGenerator` 한 번으로 대체.
- **`SpeedAlertGate`**: 제한속도+허용 마진(설정값) 초과(`SpeedAlertPolicy.isOver`) 또는 단속구간 제한 초과(`cameraZoneSpeeding`)가 시작되면 **즉시 1회**, 계속 초과 중이면 **5초 간격**(`COOLDOWN_MS = 5000`, 4~6초 범위)으로 다시, 허용 범위로 내려오면 **리셋**되어 다음 초과 때 곧바로 울린다. 과거 2초 간격 띠링띠링 반복은 이 게이트로 통일.
- **음성 안내 OFF(`ttsEnabled=false`)면 무음** — 서비스 `voiceGuidanceEnabled` 를 `sendSettings` 에서 갱신하고 OFF 면 게이트를 리셋. 기존 `띠링띠링`(`WarningChimeSynth`)은 구간단속 진입·이동식 카메라 제보 알림으로 유지.

### ③ 지하차도·고가도로·터널·진출·합류 사전 안내 (`StructureAdvancePolicy.kt`, `StructureAdvanceTracker`)
- `StructureKind` = `UNDERPASS · OVERPASS · TUNNEL · EXIT · MERGE`. 안내문구·도로명에서 판정(우선순위 지하차도 → 고가도로 → 터널 → 진출 → 합류, `최고가` 같은 단어는 고가도로가 아님). 이름도 뽑는다(`원이시루 터널`, `문학지하차도`).
- `NavigationManager.updateStepVoice()` — 방향전환 안내(`StepVoiceTracker`)가 그 스텝에서 아직 아무 말도 하지 않았을 때만, 350m 안에서 1회 자연스러운 사전 안내.
  - 고가도로/터널: `약 300미터 앞에 원이시루 터널 진입입니다.` / `약 300미터 앞에 고가도로 진입입니다.`
  - 진출: `약 300미터 앞에 진출로입니다.` / `약 300미터 앞에 서인천IC 진출입니다.`
  - 합류: `약 300미터 앞에 합류 구간입니다.`
- 지하차도는 기존 `UnderpassClassifier`/`StepVoiceTracker`(300m 예고 → `지하차도로 진입하세요.`)가 계속 맡는다(중복 금지).
- `NavigationManager.structureAt(lat,lng)` (회전 450m 안) → `StateMessage.structureKind`(`stK`)·`structureName`(`stN`, 값 있을 때만 전송, 구버전 호환) → 안경 `HudState` 반영.
- 폰 상단 배너(`structureBannerText` → `navGuidanceBanner`): `원이시루 터널 진입 280m` · `고가도로 진입 200m` · `진출로 90m`.

### ④ 안경 오른쪽 미니맵 TMAP 스타일 강화 (`HudView.drawTripleMiniMap`, `HudRenderPolicy`)
- **중앙 AR(상단 2/3)은 전혀 건드리지 않는다** — 모든 새 요소는 `tripleMapRect` clipRect 안, 단색 녹색 **#00FF66**(`hudMapGreen`)에 알파·굵기·점선/이중선 패턴으로만 위계를 준다.
- **도로 위계·경로 이중 리본**: 낮은 알파 케이싱(α110, 9.5px) + 밝은 코어(3.6px) 위에 **경로 방향 화살표 ▲**(자차 앞 70m부터 45m 간격, 최대 3개, 도보는 0.75/0.5 배율, 다음 회전 30m 안은 비움). 화살표는 어두운 초록 노치 위에 그려 리본 위에서도 또렷하다.
- **지하차도·터널**: 경로선 좌우 **점선 벽 가이드**(`offsetPolyline`, ±8px, 점선 4.0/3.2px).
- **고가·분기·진출·합류·고속도로 진입**: 회전 지점을 지나 진출 방향으로 **강조 꺾쇠 `>>`** 2개(`turnExitHeadingDeg` 방향, 노치 위에 밝은 꺾쇠).
- **다음 회전**: 밝은 원(반지름 5.4) + 중심 점 / **단속카메라**: 링(7.4) + 제한속도 숫자(`50`, 모르면 점) — 경로선 위에 묻히지 않게 어두운 노치를 깐 뒤 그린다.
- **자차**: Heading-Up 유지, 15→**17px** 삼각형 + 낮은 알파 헤일로 + 앞쪽 방향 V.
- 폰 지도(`updateNavMap`)도 경로선을 짙은 남색 케이싱(30) + 밝은 파랑 코어(17) 이중 리본으로 그려 시인성을 맞췄다(흰 방향 화살표 유지).

### 버전·검증
- `phone`/`glasses` **versionCode 47 / versionName "4.6"**. `v2.28`·`v3.8` 백업 태그 릴리스는 그대로.
- 단위 테스트 **830개 전수 통과**(실패 0) — shared 81 · glasses 220 · phone 529. 신규: `V46TmapBenchmarkTest`(phone, 15) · `HudV46Test`(glasses, 12) · `ProtocolV46Test`(shared, 3) → +30, 기존 버전 테스트 갱신 등.
- 예상화면: `screenshots/preview_glasses_v4_6.png`(v4.5 전후 비교 + 지하차도 벽 + 고가 꺾쇠, 중앙 AR 픽셀 동일 검증) · `screenshots/preview_phone_v4_6_main.png`(이중 리본 경로 + 구조물 배너). 렌더 스크립트 `tools/hud_preview_v246.py` · `tools/phone_preview_v246.py`.
- **실기기 확인 필요**: 폰·안경 실기기가 없어 실제 `띵동~` 소리·600m 예고 발화·미니맵 시인성은 직접 확인하지 못했다.

## v4.5 — 스트리밍 버튼 메인 헤더 이동 · 자동 해제 수정 · `길안내 시작` 버튼 잠김 수정 (versionCode 46, 2026-12-19)

### 사용자 요청(2026-12-19)
> "스트리밍 버튼을 지도 바깥쪽으로 빼. 지금 설정 창에 스트리밍 버튼이 있으니 스트리밍 버튼을 누르고 지도로 나오니까 자동으로 스트리밍 버튼이 해제가 돼. 그런 문제점이 있으니까 스트리밍 버튼을 바깥쪽으로 빼."
> "지금 문제점이, 그런 문제점이 있어서 스트리밍 후에 내비 시작 버튼을 못 눌러."

### 버그 원인(규명)
- **스트리밍 자동 해제**: ① v4.4가 스트리밍 버튼(`btnStart`)을 `settingsOverlay`의 펌업 탭 안으로 옮겨 메인 지도에는 ON/OFF 상태가 보이지 않았다. ② `MainActivity.streaming`은 Activity 메모리 값뿐이라, 화면이 재생성되거나 다른 화면에서 돌아오면 서비스가 살아 있어도 `false`로 시작해 버튼이 `스트리밍 시작`(OFF)으로 보였다 — `onResume`이 서비스에 다시 붙지 않았다. ③ 서비스가 `onTimeout` 등으로 스스로 `disconnectAndStop()`해도 Activity에 알리지 않아 화면은 ON인 채로 남았다. ④ `bindService` 결과/연결 대기 상태를 구분하지 않아 연결 전에도 ON처럼 보이거나 실패해도 알 수 없었다.
- **스트리밍 후 `길안내 시작` 버튼을 못 누름**: `startNavigation()`이 `bound && service != null`만 보고 곧바로 `btnNavigate.isEnabled = false`로 잠갔다. 서비스의 `navigationManager`가 아직 준비되지 않았거나 경로 계산 응답이 오지 않으면 `onRouteCalculated`/`onNavigationError` 콜백이 오지 않아 버튼이 영영 잠겼다. `hideNavUi()`·`resetNavUi()`·연결 해제 경로는 버튼을 다시 켜지 않았고, 서비스 연결 끊김/스트리밍 OFF 상태와 버튼 비활성 상태가 맞물려 "내비 시작 버튼을 못 누르는" 상태가 됐다.

### 추가·수정
- **① 스트리밍 버튼을 메인 헤더로 (`activity_main.xml` · `settings_panel_update.xml` · `bg_stream_chip.xml` · `strings.xml`)**
  - 메인 헤더 `⚙️` 왼쪽에 컴팩트 칩 `btnStart` — `📡 스트리밍 OFF`(회색) · `📡 연결 중…`(주황) · `📡 스트리밍 ON`(초록). 메인 지도 위에서 언제든 한눈에 상태를 보고 원터치로 켜고 끈다.
  - 설정 펌업 탭의 `btnStart` 버튼은 제거하고 읽기 전용 상태 카드 `streamingStatusText`만 남겨 버튼을 하나로 통일(중복 버튼 없음). v4.4의 ⚙️ 드롭다운 4줄·설정 탭 4개·기존 ID/저장소는 그대로.
- **② 스트리밍 상태 기계·자동 복원 (`StreamingNavPolicy.kt` · `MainActivity.kt` · `HudStreamingService.kt` · `NavigationManager.kt`)**
  - `StreamingControlPolicy`: `state(requested, bound, serviceReady)` → `OFF`/`CONNECTING`/`ON`, 버튼 문구·색·상태줄·설정 상태문구·안경 상태줄을 한 곳에서 계산.
  - `HudStreamingService.processRunning` + `isServiceRunning()`: 프로세스에 살아 있는 서비스 생존 플래그. `MainActivity.onResume()`·`closeSettings()` → `syncStreamingStateOnResume()`이 `streaming=false && 서비스 생존`이면 요청을 ON으로 복원하고 `bindService`로 다시 붙는다(화면 재생성·복귀 시 자동 해제 방지). 서비스가 이미 끝났는데 요청만 남으면 연결 타임아웃(5초) 뒤 OFF로 정리.
  - `HudStreamingService.disconnectAndStop()` → `uiCallback?.onStreamingServiceStopped()`: 시간 초과 등으로 서비스가 스스로 끝나면 Activity가 바인드 해제·내비 UI 초기화·OFF 표시로 맞춘다. `startStreaming()`은 `bindStreamingService()`로 바인드 결과를 추적하고 5초 연결 타임아웃 러너를 건다.
  - `closeSettings()`는 스트리밍을 끄지 않고 상태만 다시 동기화한다(`onBackPressed`도 설정만 닫음).
- **③ `길안내 시작` 버튼 활성·클릭 가드 (`StreamingNavPolicy.kt` `NavStartPolicy` · `MainActivity.kt`)**
  - `NavStartPolicy.decide(hasDestination, streamingRequested, bound, serviceReady, navigationManagerReady, pending)` → `NO_DESTINATION`/`ALREADY_PENDING`/`NEEDS_STREAMING`/`SERVICE_NOT_READY`/`START`. `START`일 때만 경로 계산을 접수하고 그동안만 버튼을 잠근다.
  - 스트림 꺼짐·연결 준비 전·`navigationManager` null이면 **버튼을 비활성화하지 않고** 토스트 안내만 띄운다(연결 중이면 서비스 생존 시 자동 재바인드). `startNavigation()` 진입 시 `syncStreamingStateOnResume()`로 상태를 먼저 맞춘다.
  - `ROUTE_START_TIMEOUT_MS = 12초`: 응답이 없으면 `navStartTimeoutRunnable`이 대기를 풀고 버튼을 다시 살린다. `clearNavStartPending()`을 `hideNavUi()`·`showNavStatus()`·`resetNavUi()`·`onNavigationError`·`onServiceDisconnected`·`stopStreamingAndDisconnect()`·`onItemSelected`·`startNavigationTo` 전부에 연결.
  - 경로 계산 중 예외가 나도 `clearNavStartPending()`으로 버튼을 복구하고 안내 문구를 띄운다.
- **④ 버전·테스트·예상화면**: `versionCode 46`, `versionName "4.5"`. `tools/phone_preview_v245.py` → `screenshots/preview_phone_v4_5_main.png`(스트리밍 OFF 메인 · ON 메인+길안내 시작 · 설정 펌업 읽기 전용 상태).

### 검증
- 단위 테스트 전수 통과: shared 78 · glasses 207 · phone 511 = **796개 통과(실패 0)**. 신규 `V45StreamingNavFlowTest` 9개(스트리밍 상태 기계, 화면 재생성 복원·타임아웃, 스트림 ON→목적지→길안내 시작 활성→시작 후 스트림 유지, 클릭 가드, 12초 응답 타임아웃, 메인 헤더 단일 버튼 레이아웃, 코드 배선 검사).
- 예상화면 픽셀 검사: ON 칩 헤더 초록 25,806px · OFF 칩 헤더 회색 · 설정 펌업 상태 카드 초록 7,137px · `길안내 시작` 초록 버튼 존재.
- **실기기 확인 필요**: 폰·안경 실기기가 없어 실제 헤더 칩 터치·연결 전환, 스트리밍 후 `길안내 시작`→내비 표시, 설정 닫기/화면 재생성 복원은 직접 확인하지 못했습니다.

## v4.4 — 심플 메인 UI · ⚙️ 드롭다운 설정 · AR 차선폭 픽셀 일치 · 회전 직후 스냅샷 부스트 · DB 최신화 (versionCode 45, 2026-12-19)

### 사용자 요청(2026-12-19)
> "내비앱도 단순화해봐. 앱시작화면은 지도 검색후 검색과에 따른 차량, 대중교통,도보 선택 지도 길안내등 설정창 api,세부설정,후원하기, 펌업등 옮기기. 그리고 증강현실부분 시뮬레이션통해 오류없는지 차선폭과 일치하는지 확인. 지도 최신버전등 확인, 과속카메라 틀린부분 db확인등 전반적으로 최적화 및 db최신화"
> 추가 지시: "교차로 좌·우회전 직후 5초 동안만 안경 카메라 차선 스냅샷 간격을 1.8초 → 0.6초로 단축하는 회전 직후 부스트도 함께 넣어 주세요."

### 추가·수정
- **① 심플 메인 UI + ⚙️ 드롭다운 설정 (`activity_main.xml` · `settings_panel_detail/api/update/support.xml` 신규 · `popup_settings_menu.xml` · `MainActivity.kt` · 테마·문자열·drawable)**
  - 메인: 헤더 `Balni 내비` + 우측 상단 `⚙️` 버튼 · 검색창 · 우리집/회사 원터치 카드 · 이동수단(차량·대중교통·도보 상시 노출) · 선택 목적지 경로 카드 + `길안내 시작`·`가상 테스트`·`저장` · 상태 한 줄. `navMapView` 를 루트로 옮겨 메인·내비 공용 전면 지도, 길안내 중에는 기존 오버레이(`navTopBar`/`navBottomBar`·제보 버튼) 유지.
  - 설정을 `settingsOverlay` + 탭 4개(`세부 설정`/`API 입력`/`펌업`/`후원`) 패널로 분리 — API 키 입력, 안경 연결/자동 펌업/버전 업데이트, AR 스위치·차종·과속 허용·유종·캐시·음성, 집/회사 저장 편집·경로 방식, `내 제보 내역 보기`·`자체 크래시 기록 보기`·후원하기.
  - `⚙️` 클릭 → 카카오톡 스타일 둥근 흰색 `PopupWindow` 4줄 (`⚙️ 세부 설정` · `🔑 API 입력` · `🔄 펌업 (업데이트)` · `☕ 후원하기`) — 부동산 급매 v1.17 과 같은 220dp 폭·radius 16·50dp 줄·elevation 12dp·버튼 오른쪽 끝 아래 6dp. 뒤로 가기로 설정 닫기.
  - 기존 ID 전부 보존, 기존 API 키(`EncryptedSharedPreferences` `rokid_route_api_prefs_secure`)·제보 저장소·집/회사·자주 가는 경로 데이터 키 변경 없음.
- **② AR 차선폭·중심 픽셀 일치 (`GlassesLaneDetector.kt` · `HudRenderPolicy.kt` · `HudView.kt`)**
  - v4.3 은 검출기의 `topHalfWidthFrac`(소실점+22% 깊이)·`bottomHalfWidthFrac`(95% 행)을 HUD 레일 상·하단에 그대로 써서 레일이 실제 차선보다 위 2.9배·아래 2.3배 넓고(38.4→143.2px vs 실제 13.2→62.0px) 상단 y 가 소실점 위로 올라갈 수 있었다 → `LaneFitResult.halfWidthSlopeFrac`(아래표본 반폭 / (0.95 − 소실점 높이))·`vanishingXOffset` 추가, `HudRenderPolicy.cameraLaneSlope`/`cameraRailTopY`/`cameraRailHalfWidthAt`/`cameraRailCenterShiftAt` 로 레일의 실제 y(상단 yV+0.22·(415−yV), 하단 415)에서 반폭·중심 계산.
  - 검출기 좌/우 라인 중심에 서브픽셀 밝기 무게중심(±3px) 추가 — 96px 양자화에서 HUD 480px 로 옮길 때 생기던 약 7px 중심 편향 제거.
  - 검증 `GlassesLaneSimulationV44Test` 9개(직선·치우침·야간 5시드·빗길/저신뢰 폴백·0.40 경계·커브 ±6/±10°·교차로 직전/직후+`ArMotionSmoother` 수렴·3.0초 Ease-In-Out·레일 내 셰브론). 실측: 직선 상단 13.6 vs 13.2 · 하단 62.0 vs 62.0 · 중심 −0.0 vs 0.0 · 치우침 이동 47.7 vs 48.0px (v4.3 21.2px).
  - 예상화면 `screenshots/preview_glasses_v4_4.png`(4장면) · 5.00초 검증 영상 `downloads/balni_navi_v4_4_ar_verify_5s.mp4`(1280×720·30fps·150프레임·정확히 5.000000초).
- **③ 회전 직후 스냅샷 부스트 (`GlassesLaneCameraTracker.kt` · `HudActivity.kt`)**
  - `TURN_EXIT_BOOST_WINDOW_MS = 5000L` · `TURN_EXIT_SNAPSHOT_INTERVAL_MS = 600L` (평상시 `SNAPSHOT_INTERVAL_MS = 1800L` 유지). `snapshotIntervalMs(boost)` · `boostActive(turnExitAtMs, nowMs)` · `turnExitDetected(...)` — 좌·우회전·유턴 스텝이 끝나거나(스텝 전환·방향 변화) 주행 중(≥2m/s) 방위각이 1초 틱 사이 40° 이상 꺾이면 회전 종료로 보고 5초 동안 0.6초 간격(틱 1000→300ms)으로 스냅샷. `update(nowMs, shouldScan, turnExitAtMs = 0L)` 기본값이라 기존 호출 호환. 저신뢰(<0.40)·스테일 폴백 유지.
  - `GlassesLaneBoostV44Test` 6개(상수·진입/만료/평상시 복귀·스케줄·회전 완료 감지·저신뢰 폴백·배선).
- **④ 지도·과속카메라 DB 점검/최신화 (`tools/build_kr_speed_camera_db.py` · `build_kr_school_zone_db.py` · `KoreaSpeedCameraDb.kt` · `KoreaTrafficCameraApiClient.kt` · assets)**
  - 공공데이터포털 표준데이터 최신 확인: 무인교통단속카메라 수정일 2026-12-09(44,933행)·어린이보호구역 2026-09-22(14,613행) — 모두 현재 최신.
  - **보호구역구분 코드 반전 버그 수정**: 원천 `PRTCAREA_TYPE` 2=어린이보호구역·1=노인보호구역(원천 문구로 확인)인데 v4.3 빌드 스크립트·API 파서가 반대로 매핑 → `protectedZoneFromSourceCode()` 로 수정, DB 재빌드(31,073곳 · 어린이 13,746 · 노인 482 · 구간단속 위치 2곳 ITLPC 문구로 보완).
  - 어린이보호구역 DB: 정수 E7 기반 1e-6 격자로 중복 정리 → 12,413곳(정확히 같은 좌표 중복 0쌍).
  - 지도 라이브러리: osmdroid 6.1.18 → 최신 안정 **6.1.20**. 타일(OSM·CARTO)·TMAP·ODsay·네이버·Google·OSRM·Nominatim·Overpass·Opinet·공공데이터 엔드포인트는 현행 유지(유료 전환·키 필요 변경 없음).
- **⑤ 최적화·안정장치 (`HudStreamingService.kt` · `BluetoothAudioRouter.kt` · `CrashRecorder.kt` 신규 · `HudApplication.kt` · `MainActivity.kt`)**
  - `HudStreamingService.onTimeout(startId, fgsType)` → `disconnectAndStop()` 안전 종료, 루트 서비스 `START_STICKY`→`START_NOT_STICKY`, `startForegroundService`/`bindService` try/catch.
  - `BluetoothAudioRouter.stopSco()` 가 `isBluetoothScoOn` 이 false 여도 남은 `MODE_IN_COMMUNICATION` 을 `MODE_NORMAL` 로 복원(미디어 서버 꼬임 재발 방지).
  - `CrashRecorder`: 미처리 예외를 `filesDir/crash_log.txt` 에 시각·스레드·스택으로 기록(96KB 링, 최신 우선), 세부 설정에서 최근 기록 보기·복사·지우기 + 내 제보 내역 보기.
- **⑥ 버전·테스트·예상화면**: `versionCode 45`, `versionName "4.4"`. `tools/phone_preview_v244.py`→`preview_phone_v4_4_main.png`(심플 메인+⚙️ 드롭다운 4줄)·`preview_phone_v4_4_settings.png`(세부 설정 패널), `tools/hud_preview_v244.py`→`preview_glasses_v4_4.png`.

### 검증
- 단위 테스트 전수 통과: shared 78 · glasses 207 · phone 502 = **787개 통과(실패 0)**. 신규 `GlassesLaneSimulationV44Test`(9) · `GlassesLaneBoostV44Test`(6) · `V44SimpleUiAndDbTest`(7). 기존 레이아웃 내용 검사 테스트 5건은 설정 패널 파일을 읽도록 갱신, 버전 테스트 45/"4.4".
- 5.00초 시뮬레이션 영상 `verify_v44.py`: duration 5.000000 · nb_frames 150 · 레일 변 vs 측정 차선 평균|Δ| 하단 좌 2.73·우 4.00 · 상단 좌 2.95·우 4.85px · 가로 셰브론 방향 +6.8px(>) · 오디오 0.9초 시작.
- **실기기 확인 필요**: 폰·로키드 안경 실기기가 없어 실제 ⚙️ 팝업 터치·설정 패널 전환, 안경 카메라 실제 노면에서의 픽셀 일치·회전 직후 0.6초 부스트 체감·발열, 크래시 기록 동작은 직접 확인하지 못했습니다.

## v4.3 — 안경 카메라 차선 정렬 · 3.0초 Ease-In-Out 스르륵 · 필요할 때만 차량 AR (versionCode 44, 2026-12-19)

### 사용자 요청(2026-12-18)
> "v4.2 차량 시뮬레이션 영상의 사다리꼴 레일이 실제 차선과 맞지 않는다 — 안경 카메라로 전방을 찍어 실제 차선 라인에 맞춰라. 스르륵 속도를 더 느리고 자연스럽게. 유튜브 쇼츠(카니발 패밀리 — 필요할 때만 AR 뷰 켜기)의 눈 피로 방지 옵션까지 v4.3 풀 반영."

### 추가·수정
- **① 안경 자체 카메라 차선 정렬 (`GlassesLaneDetector.kt` · `GlassesLaneCameraTracker.kt` 신규, `HudActivity.kt` · `HudView.kt` · `HudRenderPolicy.kt`)**
  - `glasses/src/main/AndroidManifest.xml`에 `android.permission.CAMERA`와 `android.hardware.camera.any`(`required=false`) 추가.
  - `GlassesLaneDetector`: 순수 경량 알고리즘 — 화면 아래쪽 각 행의 좌·우 최강 수직 에지를 차선 경계 후보로 모아 가중 최소제곱 직선(이상치 2회 제거)으로 피팅 → 소실점 높이 `horizonYFrac`·상/하단 반폭 `topHalfWidthFrac`/`bottomHalfWidthFrac`·차로 중심 오프셋 `centerOffset`·`confidence` 산출. 소실점 바로 아래 좁은 행(폭 < 12%w)은 양자화 오차가 커서 제외. 평평한 화면·수렴하지 않는 평행선은 신뢰도 0 폴백.
  - `GlassesLaneCameraTracker` + `GlassesLaneCameraPolicy`: Camera2 YUV `ImageReader`, 가장 작은 저해상도 크기, **1.8초 간격**(1.5~2.0초 범위) 저주기 스냅샷. **카메라 보조 AR ON + 차량 주행 중(도보·대중교통·도착·주차장/건물 내·실내 아님)** 일 때만 동작, 주행을 벗어나면 8초 뒤 카메라를 닫아 배터리·발열 절약, 결과는 6초 지나면 폐기, 실패는 30초 뒤 재시도. 권한 없음·카메라 미지원·낮은 신뢰도(0.40 미만)면 null → 기존 폰 보정/기본 레일로 안전 폴백.
  - `HudActivity`: 카메라 권한 확인·요청(`FEATURE_CAMERA_ANY` 있을 때만 요청), 1초 틱으로 조건 판정→`GlassesLaneCameraTracker.update`→`HudView.cameraLaneFit`. `onDestroy`에서 `release()`.
  - `HudView.drawDriveArOverlay`/`drawDriveArRail`: 유효 추정이면 레일 **상단 y(소실점 부근, 차량 AR 영역 285~307로 클램프 — 위 지도 영역 침범 금지, 하단은 415 고정으로 하단 3분할 경계 426.7과 겹침 0) · 상/하단 반폭(프레임 폭 비율 → HUD px, 0.08~0.32w/0.10~0.42w 클램프) · 중심 오프셋(±0.22w, 레일이 화면 안에 머물도록 클램프)**을 `ArMotionSmoother`(τ 450/480ms)로 부드럽게 보간. 레일 안 직진 셰브론 폭·깊이·세로 위치도 정렬된 레일을 따라가고(최대 0.86×레일 반폭), 교차로 가로 셰브론·안내 아이콘도 정렬된 중심을 따라간다.
- **② 스르륵 더 느리고 자연스럽게 — 3.0초 + Ease-In-Out (`HudRenderPolicy.kt` · `ArMotionSmoother.kt` · `HudView.kt`)**
  - `AR_WALK_PULSE_PERIOD_MS = 3000L`, `AR_DRIVE_PULSE_PERIOD_MS = 3000L` (2.0/1.9초 → 3.0초), `AR_SMOOTH_TAU_MS = 450f`, `AR_SLIDE_TAU_MS = 480f` (340/380 → 450/480).
  - `ArMotionSmoother.easeInOutSine/easeInOutFade` — 셰브론 알파 `chevronAlpha` 가 사인 Ease-In-Out 페이드 인·아웃(맨 앞·맨 뒤 0, 가운데 1, 양 끝 기울기 0)을 쓰고, `HudRenderPolicy.chevronSizeFade`(양 끝 0.55×→가운데 1.0×)로 도보 입체·직진 5중·교차로 가로 셰브론의 두께·깊이·획 굵기가 함께 커지고 작아진다.
- **③ 눈 피로 방지 — '필요할 때만 차량 AR 켜기' (폰 `ArTurnOnlySetting.kt` 신규 · `DriveArArrowPolicy.kt` · `HudStreamingService.kt` · `MainActivity.kt` · `activity_main.xml` · 프로토콜 · 안경 `HudRenderPolicy`/`HudView`)**
  - 폰 설정 스위치 `switchArTurnOnly`(제목 `필요할 때만 차량 AR 켜기`, 기본 OFF, EncryptedSharedPreferences `ar_turn_only`).
  - ON 이면 `DriveArArrowPolicy.compute(turnOnly=…)`·`HudRenderPolicy.driveArTurnOnlyNeeded`가 **평상시 직진 구간 숨김**, **교차로 회전(좌·우회전·유턴 250m 이내)**, **차선 변경(`lane_left`/`lane_right`·`laneChangeDir`)**, **나들목/분기점/IC/JC·고속도로 진입(`highwayEntry` 또는 안내 문구 토큰)** 때만 자동 ON. 도보 AR 은 영향 없음.
  - 프로토콜: `StateMessage.arTurnOnlyEnabled`(키 `arTurnOnly`, false 기본 생략) · `StateMessage.cameraAssistEnabled`(키 `camArOn`, false 생략) · `SettingsMessage` 에 두 스위치 추가. `HudState`·`BluetoothClient` 반영. 안경 `driveArVisible(turnOnly, turnOnlyNeeded)` 로 한 번 더 방어한다.
  - 폰 `카메라 보조 AR` 스위치 변경·권한 허용 시 `sendCurrentSettings()` 로 안경에 즉시 전달(안경 카메라 차선 정렬 동작 조건).
- **④ 버전·문서·예상화면**: `versionCode 44`, `versionName "4.3"`. `tools/hud_preview_v243.py` → `screenshots/preview_glasses_v4_3.png`(7장면: 정렬 전/후·3.0초 Ease-In-Out·필요할 때만 AR 직진 숨김/좌회전/IC진입·정렬+우회전), `tools/phone_preview_v243.py` → `screenshots/preview_phone_v4_3.png`(3장면: 기본 5스위치·필요할 때만 AR ON·카메라 보조 ON 토스트).

### 검증
- 단위 테스트 전수 통과: shared 78 · glasses 192 · phone 495 = **765개 통과(실패 0)**. 신규 `GlassesLaneDetectorTest`(7 — 합성 차선 이미지 추정·중심 치우침·좁은 차선·소실점 높이·평평/평행선 폴백·downsample/sanitize·추적 정책) · `HudV43Test`(5 — 3.0초/τ450/480, Ease-In-Out 알파·크기 곡선, 카메라 차선 정렬 정책·클램프, 필요할 때만 AR, HudView/HudActivity 배선) · `ProtocolV43Test`(3) · `ArTurnOnlyV43Test`(4).
- 예상화면 화소 검사: 레일 하단 폭 211→340px · 중심 216.0 (fit 216.8) · 상단 y 284→304 · 가로 셰브론 방향 L/R −7.2/+9.5 · 가로 셰브론↔아이콘 겹침 0 · 직진 평상시(숨김) AR 화소 0.
- **실기기 확인 필요**: 폰·로키드 안경 실기기가 없어 실제 안경 Camera2 전방 프레임(노면·역광·차선 마모)에서의 차선 검출 정확도, 60fps 페이드 체감, 필요할 때만 AR 전환의 실제 주행 반응은 직접 확인하지 못했습니다.

## v4.1 — AR 5중 셰브론 · 노면 위치 낮춤 · 느긋한 속도 · 교차로 직/좌/우회전 AR · 교차로 후 차선폭 보정 (versionCode 42, 2026-12-18)

### 사용자 요청(2026-12-18)
> "v4.1: AR 5개 · 노면 위치 낮춤 · 느긋한 속도 · 교차로 후 차선폭 보정"

### 추가·수정
- **① 차량 AR 위치 낮춤 & 차선폭 맞춤 (`HudView.kt` / `HudRenderPolicy.kt`)** — 차량 중앙 AR 영역을 기존 y 180~330에서 **y 285~415**(480×640 기준, 하단 3분할 경계 426.7 바로 위 · 겹침 0)로 실제 주행 노면/차선 높이까지 내렸습니다. 차량 AR 가로 폭도 화면 폭의 0.50(160~260px)에서 **0.40(130~220px)**으로 좁혀 실제 차선폭에 맞췄고, 원근 셰브론 반폭이 흐름에 따라 자연스럽게 좁아집니다.
- **② 스르륵 속도 더 천천히 (`ArMotionSmoother.kt` / `HudRenderPolicy.kt`)** — 흐르는 셰브론 펄스 주기를 **도보 2000ms · 차량 1900ms**(기존 1500/1400ms)로 더 느긋하게 늦추고, 보간 τ를 **340ms**(기존 260ms, 16ms당 약 0.046 · 반감기 약 0.24초), 차선 슬라이드 τ를 **380ms**(기존 300ms)로 낮췄습니다. `ArMotionSmoother.DEFAULT_TAU_MS = 340f`.
- **③ 교차로 직진·좌회전·우회전 AR 모두 표시 (`DriveArArrowPolicy.kt` / `HudView.kt`)** — 차선변경(`lane_left`/`lane_right`)뿐 아니라 교차로 **직진(`straight`)·좌회전(`turn_left`)·우회전(`turn_right`)** 모드를 추가했습니다. 150m 안 교차로 좌/우회전·유턴은 `turn_left`/`turn_right`, 완만한 꺾임(slight)·차선 유지(keep)·합류(merge) 또는 `laneChangeDir`는 `lane_left`/`lane_right`로 보냅니다. 안경 `drawDriveArOverlay`는 `turn_*`에서 5중 셰브론을 [ArMotionSmoother] 로 회전 각도(기본 ±38°, 상대 각도 15~60°)만큼 스르륵 휘어지게 그리고, `straight`는 직진 셰브론, `lane_*`은 기존 슬라이드·기울기 유도 화살표를 유지합니다.
- **④ 도보 AR 위치도 더 낮게 (`HudView.kt`)** — 도보 중앙 AR 영역을 y 180~330에서 **y 275~405**(640 기준, 하단 3분할과 겹침 0)로 내려 발앞 보도 위에 놓인 느낌으로 바꿨습니다.
- **⑤ 교차로 통과 후 카메라 차선폭·중심 보정 (`RoadVanishingEstimator.kt` / `CornerCameraAssist.kt` / `StateMessage`)** — `RoadVanishingEstimator.estimateLane`이 좌우 최강 에지 사이의 차로 폭·중심을 추정해 **차선폭 비율(`laneWidthScale`, 0.75~1.25)** 과 **차로 중심 오프셋(`laneCenterOffset`, -1~1, 오른쪽 +)** 를 계산합니다(신뢰도 낮음·평평한 화면은 1.0/0.0). 카메라 보조 스위치 ON일 때 `HudStreamingService`가 스텝 전환(통과한 교차로가 직진·좌회전·우회전)을 감지해 **통과 후 10초 창**에서 `CornerCameraAssist.updatePostCorner` 로 **저주기 스냅샷 최대 2회**를 읽어 보정합니다. 값은 `StateMessage.laneWidthScale`/`laneCenterOffset`(프로토콜 `lnWSc`/`lnCOff`)으로 안경에 전달되어 `drawDriveArOverlay`가 AR 화살표 폭·수평 위치를 새 차선에 맞게 조정합니다. 카메라 OFF·권한 없음·실패 시 1.0/0.0 폴백.
- **⑥ AR 셰브론 개수 3개 → 5개 (`HudView.kt`)** — `AR_CHEVRON_COUNT = 5`로 늘려 도보·차량 흐르는 셰브론을 5개로 그립니다(원근감 있는 길 흐름).
- **⑦ 기존 v4.0 기능·복구 링크 유지** — 대중교통 도보 AR ON / 버스·지하철 OFF, v3.9 제보·구간단속·모델Y 톨비·표지판·주차장 차단, v2.28·v3.8 복구 링크 유지. `versionCode 42`, `versionName "4.1"`, 기존 debug 키스토어 서명 유지.

### 검증
- 단위 테스트 전수 통과: shared 72 · glasses 174 · phone 487 = **733개 통과(실패 0)**. 신규 `ProtocolV41Test`(3)·`HudV41Test`(8)·`DriveArArrowPolicyV41Test`(4)·`PostCornerLaneV41Test`(6). v4.0 테스트의 옛 상수·y범위 기대값은 v4.1 값으로 갱신했습니다.
- 예상화면: `screenshots/preview_glasses_v4_1.png`(480×640 × 7장면 — 도보 직진 5중 / 도보 우회전 / 차량 직진 노면 높이 / 교차로 우회전·좌회전 휘어짐 / 교차로 후 차선폭·중심 보정 / 차선변경 유도), `screenshots/preview_phone_v4_1.png`(1080×1920 × 2장면 — v4.1 AR 설정). 렌더 스크립트 `tools/hud_preview_v241.py`·`tools/phone_preview_v241.py`. 화소 검사로 하단 3분할 겹침 0·5중 셰브론·밴드 밖 상단 2/3 완전 검정·좌우 회전 중심 이동·차선폭 보정 폭 증가 확인.
- **실기기 확인 필요**: 폰·로키드 안경 실기기가 없어 실제 Camera2 프레임에서 차선폭/중심 추정 정확도, 60fps 렌더, 교차로 통과 후 보정 반영은 직접 확인하지 못했습니다.

## v4.0 — 스무스 AR · 코너 카메라 보정 AR(실험) · 차량 중앙 AR 안내 (versionCode 41, 2026-12-18)

### 사용자 요청(2026-12-18)
> "v4.0: 스무스 AR·코너 카메라 보정·차량 AR" + "스르륵 속도를 시뮬레이션보다 조금 느리게" + "대중교통시 도보출발시는 증강현실 그대로 적용하고 버스,지하철탑승시는 기존처럼 안내. 증강현실버전은 도보와 차량운전시 적용해보자."

### 추가·수정
- **① 스무스 AR 애니메이션 엔진 (`ArMotionSmoother` / `HudView.kt`)** — 시간 기반 지수 감쇠(`value += (target − value)·(1 − e^(−dt/τ))`)로 각도·가로 이동을 보간하고, 각도는 ±180 경계를 짧은 쪽 호로 넘어갑니다. 도보·차량 AR 이 보이는 동안 `postInvalidateOnAnimation()` 으로 60fps 루프를 돌리며, 3중 셰브론이 `chevronFlowT`·`chevronAlpha` 로 아래(가까움)→위(멈) 연속 흐르는 펄스를 그립니다. 회전 시 `bendAmount` 로 셰브론이 그 방향으로 휘어집니다.
  - **속도 최종값**(사용자 지시 "시뮬레이션보다 조금 느리게"): 펄스 주기 도보 **1500ms**·차량 **1400ms**, 보간 τ **260ms**(16ms 프레임당 약 0.062, 반감기 약 0.18초), 차선변경 가로 슬라이드 τ **300ms**(반감기 약 0.21초).
- **② 코너·방향전환 저주기 카메라 보조 AR (실험 스위치)** — 폰 설정 **`카메라 보조 AR (코너 보정·실험)`**(기본 OFF, `EncryptedSharedPreferences`·`CameraAssistSetting`)을 추가했습니다. 켤 때 카메라 권한이 없으면 요청하고 거부되면 스위치를 다시 끕니다. `CornerCameraAssist`(Camera2 `YUV_420_888` 최소 크기)가 **회전/코너 50m 전방**일 때만 **2.5초 간격** 저주기 스냅샷을 받아 `RoadVanishingEstimator`(좌우 최강 수직 에지의 가운데 = 소실점, 행별 중심의 기울기, 신뢰도)로 **±12°** 보정을 계산합니다. 평상시 직진 중·권한 없음·실패 시에는 카메라를 닫고 나침반+GPS 만 사용합니다. 보정은 도보·차량 AR 상대 각도에 더해지고 `StateMessage.cameraAssistOffsetDeg` 로도 전달됩니다.
- **③ 차량용 중앙 AR 안내** — 폰 설정 **`차량 중앙 AR 안내`**(기본 ON, `DriveArArrowSetting`·`SettingsMessage.driveArArrow`)을 추가했습니다. `StateMessage`에 차량 AR 모드/상태/차선변경 방향(`driveArActive`·`driveArMode`·`driveArLaneDir`·`driveArRelativeBearing`, 프로토콜 `drArA`/`drArM`/`drArL`/`drArB`)을 추가하고, 안경은 차량 안내 중 · 스위치 ON · 주차장/건물 내 아님 · 도착 아님일 때 중앙 **y 180~330**(하단 3분할과 겹침 0)에:
  - **직진 유지**: 앞으로 흐르는 얇은 `#00FF66` 원근 3중 직진 셰브론
  - **차선 변경·회전 진입**(다음 회전 150m 안, `lane_left`/`lane_right`): 목표 차로 쪽으로 스르륵 미끄러지며 ±18° 기울어지는 얇은 윤곽선 유도 화살표(+흐르는 점선 중심선)
- **④ 중앙 AR 적용 범위 (`ArScopePolicy`)** — 도보 모드·대중교통 도보 이동/환승 도보 구간은 도보 AR ON, **버스·지하철 탑승/대기(`iconMode` bus/subway)는 중앙 AR OFF**(기존 하단 3분할 정류장·역 안내만), 차량 운전 모드만 차량 AR 을 켭니다.
- **⑤ v3.9 기능·v2.28 호환 유지** — 제보 버튼·구간단속·톨게이트 요금·도로표지판·주차장/건물 내 차단·안경테 1회 터치 음성 제보·도보 3분할 일치 그대로. `versionCode 41`, `versionName "4.0"`, 기존 debug 키스토어 서명 유지.

### 검증
- 단위 테스트 전수 통과: shared 69 · glasses 166 · phone 477 = **712개 통과(실패 0)**. 신규 `ProtocolV40Test`(4)·`ArMotionSmootherV40Test`(7)·`HudV40Test`(9)·`RoadVanishingEstimatorV40Test`(7)·`DriveArArrowPolicyV40Test`(8)·`CameraCornerAssistV40Test`(5).
- 예상화면: `screenshots/preview_glasses_v4_0.png`(480×640 × 6장면 — 도보 스무스 AR / 도보 코너 카메라 보정 AR / 차량 직진 AR / 차량 차선변경 AR 우측·좌측 / 버스 탑승 중앙 AR OFF), `screenshots/preview_phone_v4_0.png`(1080×1920 × 2장면 — AR 스위치 3종·카메라 권한 토스트). 렌더 스크립트 `tools/hud_preview_v240.py`·`tools/phone_preview_v240.py`.
- **실기기 확인 필요**: 폰·로키드 안경 실기기가 없어 실제 카메라 프레임(Camera2)·60fps 렌더·회전 센서 반응은 확인하지 못했습니다.

## v3.9 — 제보버튼 전면 노출 · 구간단속 강화 · 모델Y 톨게이트 요금 · 도로표지판 · 주차장/건물 내 차단 · 안경테 1회 터치 음성 제보 · 도보 3분할 일치 · 도보 중앙 3D AR 화살표 (versionCode 40, 2026-12-18)

### 추가·수정
- **① 제보 버튼 전면 지도 노출** — v3.6의 `btnReportCamera`·`btnReportSpeedLimit` 이 `ScrollView` 안에만 있어 v3.8 전면 지도(`navOverlay`)에서 가려지던 문제를 고쳤습니다. `navOverlay` 상단 바(`navTopBar`) 아래에 `[🎤 음성 제보]` `[📷 카메라 제보]` `[🚦 속도 제보]` 플로팅 버튼을 두고 기존 다이얼로그·저장 로직에 그대로 연결했습니다.
- **② 구간단속 안내 강화** — 경찰청 내장 구간단속(916곳) 시점을 지나면 `지금부터 ○○킬로 속도 구간단속 [○.○킬로미터] 구간입니다.` TTS + 부드러운 `띠링띠링` 경고음. 구간 안에서는 폰 상단 배너(`navGuidanceBanner`)와 안경 HUD 중앙에 `구간단속 ○.○km 남음 · 제한 ○○km/h · 평균 ○○km/h` 실시간 표시, 1km·500m·200m·100m 지점에서 `구간단속 1킬로미터 남았습니다.` 식의 남은 거리 음성을 지점당 1회만 읽습니다(`SectionSpeedGuide`).
- **③ 고속도로 톨게이트 요금(차종별 · 기본 모델 Y 전기차)** — 설정 `내 차종 (톨게이트 통행료)`에 `친환경차 (전기·수소차 · 모델 Y)`(기본, 2026년 30% 감면) / `내연기관차 (일반 1종 승용)` / `경차 (1,000cc 미만)`(50% 감면) / `화물·승합 (2~3종)`(계수 1.25배)을 추가하고 `EncryptedSharedPreferences`에 저장합니다. TMAP 자동차 경로 `totalFare`(1종)를 파싱하고 없으면 고속도로 거리로 추정하며, OSM `barrier=toll_booth` + 경로 `요금소`/`톨게이트` 안내점과 결합해 500m 전방에서 `전방 인천톨게이트입니다. 전기차 기준 통행료는 약 2,100원입니다.` TTS와 폰·안경 HUD(`! 인천톨게이트 420m · 약 2,100원`)를 띄웁니다(`TollFarePolicy`·`TollgateTracker`·`RoadSideDataClient`).
- **④ 도로표지판/위험구간 안내** — OSM Overpass `traffic_sign`·`hazard`·`crossing=marked/zebra`·`highway=crossing`·`school_zone`·`sharp_curve`·`icy_road`·`falling_rocks`·`steep_incline` + 기존 어린이보호구역 내장 DB(12,400곳)를 `RoadSignAlertPolicy` 로 통합했습니다. 전방 250m 안에서 표지당 1회 `전방 보행자 주의구간입니다.`·`전방 급커브 주의구간입니다.`·`전방 결빙 주의구간입니다.`·`전방 낙석 주의구간입니다.`·`전방 급경사 주의구간입니다.` TTS + 폰·안경 HUD 주의 표지.
- **⑤ 주차장·건물 내 안내 차단** — `IndoorParkingGuard` 가 OSM `amenity=parking`·`parking=underground/multi-storey`·`building=*` 내부 또는 `accuracy > 25m` + 저속/정체 상태를 2회 연속 확인하면 켜집니다. 켜진 동안 회전·유턴 등 턴바이턴 TTS와 방향 화살표를 막고 폰·안경에 `🅿️ 주차장/건물 내 — 도로 진입 시 안내 시작` 을 조용히 표시하며, 실외 조건 3회 연속 확인 시 즉시 정상 안내를 재개합니다.
- **⑥ 안경테 1회 터치 음성 제보·보정** — 주행·안내 중 안경테 1회 터치(`KEYCODE_DPAD_CENTER`/`KEYCODE_ENTER`/터치)가 `voice_report_trigger` 를 보내면 안경 HUD 에 `🎤 음성 제보 대기 중...` (3분할에서는 상단 가운데 최소 배너)을 띄우고, 폰이 짧은 비프 후 `SpeechRecognizer`(ko-KR)로 듣습니다. `VoiceFieldReportParser` 가 ㉮ 제한속도 수정·제보(`현 지점 제한속도 50킬로로 수정` → 기존 오버라이드 즉시 반영 + `현재 위치 제한속도 50킬로로 반영했습니다.`) ㉯ 제한속도 질의(`제한속도 얼마야` → `현재 제한속도는 50킬로입니다.`) ㉰ 이동식 카메라(`이동식 카메라 있어` → 등록 + `이동식 카메라를 등록했습니다.`) ㉱ 어린이보호구역 등록/해제(`여기 어린이보호구역이야`/`어린이보호구역 아냐` → `UserSchoolZoneOverrideStore` 150m 오버라이드) ㉲ 차선 표시 보정(`4차선 마지막 차선 직좌 표시로 변경해` → `UserLaneOverrideStore` → `laneTurnsAt` 우선 적용 + `차선 표시 보정을 반영했습니다.`) ㉳ `안내취소` 를 해석합니다. 전면 지도에 `[🎤 음성 제보]` 버튼도 추가했습니다.
- **⑦ 도보 3분할 HUD 시뮬레이션 일치** — 도보 3분할 가운데가 `↑ 80m` → 회전 50m 안에서 `↱ 우회전`, 아래 줄은 `수산물회센타까지 120m`(프로토콜 `dstNm`/`dstRem` 추가, 폰이 목적지 이름·남은 거리 전송). 좌측 보행자 아이콘·`4 km/h` 게이지·시각, 우측 17단계·0.5(약 122m) 미니맵·점선·회전하는 내 위치 화살표, 최하단 `BT:연결 WiFi:연결 BAT:○○% GPS:양호` + `[ 3분할 ]` 상태줄은 그대로이며, 상단 2/3는 음성 제보 대기 최소 배너 외 완전히 비웁니다.
- **⑧ 도보 중앙 3D AR 화살표** — 폰 설정 `도보 중앙 AR 화살표`(기본 ON, EncryptedSharedPreferences)와 `StateMessage.walkArActive`/`walkArRelativeBearing`(`목표 방위 − 나침반 방위`, ±15° 정면 강조)을 추가했습니다. 안경은 도보 · 스위치 ON · 주차장/건물 내 아님일 때 하단 3분할과 겹치지 않는 정중앙(y 180~330)에 원근감 있게 눕힌 `#00FF66` 3중 셰브론을 그려 고개를 돌리면 목표 방향으로 실시간 회전(±60° 제한)합니다.
- **누락 수정** — 턴바이턴 음성 콜백(`NavigationCallback.onStepVoiceAnnouncement`)을 서비스의 중간 콜백이 MainActivity 로 전달하지 않아 v2.24 이후 단계별 차량 음성이 폰 TTS로 나가지 않던 누락을 연결했습니다(v3.9 주차장·건물 내 차단도 이 경로에 적용).

### 예상화면
- `screenshots/preview_phone_v3_9.png` (1080×1920 × 2장면: 도보 / 차량 — 상단 배너·지도 위 제보 버튼 3개·하단 진행 바)
- `screenshots/preview_glasses_v3_9.png` (480×640 × 7장면: 도보 3분할 `↑ 80m`·`↱ 우회전` + 중앙 3D AR 화살표, 음성 제보 대기 배너, 구간단속, 톨게이트, 도로표지판, 주차장/건물 내)

## v3.8 — 도보 근접 지도 비율 · 점선/실선 경로 · 하단 진행 바 (versionCode 39, 2026-12-18)

### 사용자 요청(2026-12-18)
> 첨부한 네이버 지도 도보 안내 화면을 참고: "도보안내시 지도와 비율 참고해"

### 변경
- **도보 근접 줌 · 주행 줌 복귀 (`PhoneNavMapPolicy` 신규, `MainActivity`)** — 도보 안내 중(대중교통 도보 구간 포함)에는 폰 지도 줌을 **18.8**(18.5~19.0)로 확대하고, 버스·지하철·차량 구간으로 넘어가면 **16.5**(16.0~17.0)로 200ms 틱마다 최대 0.30 씩 부드럽게 돌아온다(가상 테스트의 구간 아이콘도 반영).
- **전면 지도 내비 모드 (`activity_main.xml`, `MainActivity`)** — 안내 중에는 지도가 화면 전체를 차지하는 `navOverlay`(지도 + 상단 1~2줄 안내 바·`종료` + 하단 콤팩트 진행 바)를 띄우고, 기존 카드의 180dp 지도는 없앴다. 내 위치(방향 콘 마커)는 osmdroid `setMapCenterOffset(0, 0.32×높이)` 로 **화면 가운데보다 32% 아래**(30~35% 범위)에 두어 앞쪽 진행 경로가 넓게 보인다.
- **도보 점선(•••) vs 승차·차량 실선(▲▲▲) (`RouteStylePolicy` 신규, 공용)** — 경로선은 도보 구간이면 **파란 원형 도트 점선**(`DashPathEffect(0.1, 26)`·둥근 캡), 차량·대중교통 구간이면 **굵은 파란 실선 + 흰 방향 화살표**(`Polygon` 삼각형, 약 55m 간격·최대 90개)로 그린다. 구간 분류는 이동 수단(`walking` 전체 도보 / `driving` 전체 실선 / `transit` 스텝 앵커 매칭)으로 순수 계산하고, 결과를 `walkRanges`(세그먼트 범위 문자열 `"0-1,5-6"`)로 압축해 프로토콜 `wkRg` 로 안경에 함께 보낸다.
- **안경 3분할 미니맵 도보 근접 반경 (`HudRenderPolicy`, `HudView`)** — 도보 구간이면 미니맵이 타일 **17단계·배율 0.5**(반경 약 **122m**, 480×640·서울 위도 기준)로 자동 확대된다. 차량·대중교통은 기존 16단계·0.7(약 174m) → 같은 경로가 1.43배 크게 보이고, 도보 타일은 건물 윤곽까지 그린다. 미니맵·전체 지도 경로선 모두 도보 구간은 점선(•••) 패턴으로 그린다.
- **폰 하단 콤팩트 진행 바 (`NavProgressBarPolicy`·`NavProgressBarView` 신규)** — 도보·대중교통 안내 중 하단 바에 `수산물회센타까지 걷기` / `72번 버스 이동 중` 같은 현재 구간 문구와 `🚶 ——— 🚌 ——— ▶`(벡터 아이콘 노드) 진행 바·현재 위치 마커·남은 거리/현재 정류장 상세 줄을 표시한다. 연속 도보 스텝은 하나의 걷기 구간으로 묶고, 스텝 거리 합계 대비 진행률을 계산한다. 차량에서는 숨긴다.
- 예상화면: `screenshots/preview_phone_v3_8.png`(도보·버스 두 화면) · `screenshots/preview_glasses_v3_8.png`(4장면)

### 검증
- 단위 테스트 전수 통과(실패 0): **shared 63 · phone 405 · glasses 138 = 606개** — 신규 `RouteStylePolicyV38Test`(14) · `PhoneNavMapV38Test`(9) · `NavProgressBarV38Test`(10) · `HudV38Test`(7) = 40개, `SecurityConfigV33Test` 버전 39/3.8 갱신.
- 예상화면 화소 확인: phone 2244×2040 — 지도 화소 비율 0.70/0.69, 도보 점선 run 수 10·최장 25px·최대 간격 23px vs 버스 실선 최장 129px + 흰 화살표, 내 위치 마커 82% 높이; glasses 2000×712 — 상단 2/3 검정, 도보 미니맵 경로 픽셀 1.43배.
- `:phone:assembleRelease` `:glasses:assembleRelease` BUILD SUCCESSFUL — `aapt2` 폰·안경 모두 `versionCode='39' versionName='3.8'`, `zipalign -c -p 4` OK, `apksigner` v3 검증 OK(기존 debug 키 지문 `e1044484…` 동일).
- GitHub Release `apk-latest` 교체(`VERSION_CODE=39`, `VERSION_NAME=3.8`, v2.28 백업 링크 포함) 후 원격 재다운로드 `sha256sum -c` 검증.
- **실기기 확인 필요**: 도보 줌 18.8 체감·내 위치 32% 오프셋·점선/화살표 렌더링(하드웨어 가속 `DashPathEffect`), 안경 미니맵 도보 확대, 하단 진행 바 아이콘 크기.

---

## v3.7 — 대중교통 자동 승차 인식 · 시작 단계 자동 판단 · 정류장/하차역 안내 문구 (versionCode 38, 2026-12-18)

### 사용자 요청(2026-12-18)
> "대중교통선택시 위치값이 버스정류장이나 지하철역이구 이동방법을 버스,지하철 선택시 실시간 버스,지하철 비교 GPS 값 같으면 그리고 도보속도보다 과하게 빠르면 버스등속도시 대중교통 승차한것으로 인식"
> "대중교동시 무조건 도보먼저 아냐. 버스정류장 등 거리,치값,gps등 확인판단" · "대중교통시 현재 ㅇㅇ정류장 몇정류장남았습니다. 안내" · "목적지 ㅇㅇ정류장은 몇정류장남았습니다안내"

### 변경
- **자동 승차 인식 (`TransitAutoBoardingPolicy` 신규)** — 승차 정류장/역 대기 구간(도보 스텝 → 승차 스텝 전환 직전, 또는 승차 스텝에서 첫 정류장을 지나기 전)에서 GPS 속도·방향과 최근 실시간 도착 정보를 함께 보고 승차를 확인한다.
  - ② **도보 초과 속도**: GPS 속도 ≥ **3.3 m/s**(≈12 km/h)가 **연속 2회**(단발 GPS 튐 무시, 정확도 >50m fix 제외) — 도보 속도(1.4 m/s)만으로는 절대 승차로 보지 않는다.
  - ① **실시간 근접**: 최근 조회한 실시간 도착이 임박(≤90초 · 남은 정거장 0~1 · 곧 도착/전 정류장, 2분 이내 신선한 정보)하거나 실시간 차량 위치가 내 GPS·노선 방향과 일치.
  - 또는 승차 정류장/역에서 **노선 방향으로 50m 이상 이탈**(`TransitAutoBoardingRules.alongRouteM` 투영, 반대 방향은 음수) + 차량 속도 → 실시간 API 키가 없거나 지하 구간 진입 직전에도 보완.
  - 승차 기회(`ride:번호:노선:승차정류장`)당 **1회만** 확인(중복 발화 방지).
- **승차 인식 후 동작 (`NavigationManager`)** — 도보 대기 스텝이 남아 있더라도 즉시 승차 스텝으로 전환(`advanceStep`·`activeIconMode` → `bus`/`subway`, `transitArrivalText` 비움), `TransitStopVoice` 남은 정류장 카운트다운 즉시 활성화. 승차 기회당 1회 확인 TTS **`72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.`** / **`1호선 열차에 탑승한 것으로 확인되어 안내를 시작합니다.`** (`GuidanceAudioPolicy.isAutoBoardingVoice`/`autoBoardingQueue()` = `QUEUE_ADD` — 앞 안내를 끊지 않고 이어 읽음, `BluetoothAudioRouter.speakTransit`·`MainActivity.onDemoVoice` 반영).
- **시작 단계 자동 판단 (`TransitStartStagePolicy` 신규)** — 첫 스텝이 도보여도 무조건 도보 안내부터 시작하지 않고 GPS 위치·속도·정확도·첫 승차 정류장/역 거리로 시작 단계를 고른다.
  - `ALREADY_RIDING`: 이미 도보 초과 속도(≥3.3 m/s)로 노선 방향 이동 중 → 도보 스텝 건너뛰고 즉시 승차 중(`bus`/`subway` 아이콘 + 남은 정류장 카운트다운 + 확인 TTS).
  - `AT_STOP_WAIT`: 현재 GPS가 첫 승차 정류장/역 반경 **45m + GPS 정확도 보정(최대 30m)** 안 → `도보로 이동 후…` 생략, 즉시 정류장/역 도착·승차 대기(`bus`/`subway` 아이콘 + `○○정류장에 도착했습니다. … 탑승하세요.` + 실시간 도착 조회·음성).
  - `WALK`: 정류장/역까지 45m(보정 반영) 초과 — 기존처럼 `walking` 아이콘 + `도보로 ○○미터 약 N분 이동 후…`.
- **정류장/하차역 안내 문구 (`TransitStopVoiceRules`·`TransitStopVoiceTracker`, HUD)** — 통과·진행 안내마다 현재 정류장/역과 하차할 정류장/역까지 남은 정류장 수를 함께 읽는다(남은 수는 `정류장`으로 통일).
  - 사전 예고(300m 전): `곧 ○○정류장 지납니다. 하차할 △△정류장까지 3정류장 남았습니다.` (지하철 `곧 ○○역 지납니다. 하차할 △△역까지 2정류장 남았습니다.`)
  - 통과 직후(2정류장 이상): `현재 ○○정류장, 하차할 △△정류장까지 3정류장 남았습니다.`
  - 1정류장 남음: `현재 ○○정류장, 1정류장 남았습니다. 다음 △△정류장에서 내리세요.`
  - 하차 정류장 접근: `이번 정류장 △△에서 하차하세요.`(기존 유지) — HUD 한 줄도 `현재 ○○ 정류장 · 하차할 △△ 정류장까지 N정류장 남음` 형식으로 정리.
- **가상 테스트 (`NavigationDemoPlayer`)** — 기본 대중교통 시나리오에 `bus_board`·`subway_board` 구간 추가: 정류장/역 대기(0 km/h, `72번 · 3분 후 도착`) 후 속도 상승(0→28/24 km/h)과 실시간 임박 HUD(`72번 · 잠시 후 도착` / `1호선 인천행 · 잠시 후`)·자동 승차 확인 음성으로 승차 전환 흐름을 보여 주고 곧바로 정류장 카운트다운으로 이어진다. 목적지 경로 기반 가상 테스트도 같은 문구 규칙을 쓴다.
- 예상화면: `screenshots/preview_phone_v3_7.png` · `screenshots/preview_glasses_v3_7.png`

### 검증
- 단위 테스트 전수 통과(실패 0): **shared 49 · phone 386 · glasses 131 = 566개** — 신규 `TransitAutoBoardingPolicyTest`(14: 도보 속도 무시·1회 GPS 튐 무시·실시간 임박+속도 초과·50m 이탈+차량 속도·반대 방향/정차 무시·정확도 필터·승차 기회당 1회·확인 문장·실시간 임박·차량 일치·방향 계산·가상 테스트 연동) · `TransitStartStagePolicyTest`(6: 도보/정류장 대기/이미 승차·45m 경계·정확도 보정·방향/정확도 필터), `TransitStopVoiceTest`·`NavigationDemoTest`·`TransitBoardingVoiceTest`·`SecurityConfigV33Test`(버전 38/3.7) 갱신.
- `:phone:assembleRelease` `:glasses:assembleRelease` BUILD SUCCESSFUL — `aapt2` 폰·안경 모두 `versionCode='38' versionName='3.7'`, `zipalign -c -p 4` OK, `apksigner` v3 검증 OK(기존 debug 키 지문 `e1044484…` 동일).
- GitHub Release `apk-latest` 교체(`VERSION_CODE=38`, `VERSION_NAME=3.7`, v2.28 백업 링크 포함) 후 원격 재다운로드 `sha256sum -c` 검증.
- **실기기 확인 필요**: ① 실제 버스/지하철 탑승 시 도보 속도와 차량 속도 구분·자동 승차 확인 음성·아이콘 전환 ② 정류장/역에 이미 서 있을 때 도보 안내 없이 대기 상태로 시작하는지 ③ 새 정류장/하차역 문구가 실제 정류장 이름·남은 수와 맞는지.

---

## v3.6 — 제한속도 제보 · 상호배제 · 경로요약 1회 · 출발 유턴 차단 · 간결 안내 · Heading-Up · 차선 복합/직진 (versionCode 37, 2026-12-18)

### 사용자 요청(2026-12-18)
> "1. 제한속도 다를 경우 - 제보버튼 - 몇km입력받구 반영되도록 2. 내비안내와 가상운전 겹치지않도록 - 둘중하나만 3. 경로요약 - 출발시 한번만 4. 출발시 바로 좌회전등 하지말것 - 특히 출발전 주차장에서 유턴등 안내 - 출발시 위치 정교하게 5. 안내시 - 좌회전입니다. - 직진입니다."
> "제한속도 다를경우 제보버튼 이동식카메라 있는 경우 제보버튼" · "길안내 위치등 고려 1~2회만해" · "지도는 좌회전,우회전등 방향 전환시 방향을 위로 바꿔. 지도 고정말구" · "지도맵 다시검토 4차선중 4차선 직진과우회전인데 우회전만표시됨. 그리고 직진안내인데, 왜 4차선을 진하게표시해 마치 4차선타라는듯" · "길안내 자주가는 경로할지, 추천도로선택하게 버튼 만들것" · "자주검색사고 도착하는곳 집 또는 회사로 저장" · "등록된 집과 회사부근일 경우, 도착시 도착하였습니다. 안내를 종료합니다" · "제한속도초과경고음 다른내비처럼 부드럽게"

### 변경
- **제한속도 제보** — 폰 주행 화면에 `[제한속도 제보]` 버튼. 현재 위치·도로명·현재 제한속도를 보여 주고 `30/50/60/70/80/90/100/110` 빠른 선택 칩과 직접 입력(10~160km/h). 확인하면 반경 150m·도로명·카메라 ID 기준 오버라이드(`SpeedLimitOverrideStore`, 암호화 SharedPreferences)로 영구 저장하고 즉시 `currentLimitKmh`·안경 HUD 원형 배지·과속 판정에 반영(`SpeedLimitSource.USER_OVERRIDE` 최우선, 학교구역보다 우선). 같은 지점(40m) 재제보는 값만 교체.
- **이동식 카메라 제보** — `[이동식 카메라 제보]` 버튼이 현재 GPS·진행 방위·제한속도(현재 제한속도 기본, 칩 선택 가능)를 `MobileCameraStore`에 30일 저장. 내장 카메라 DB와 병합되고 안경 HUD 배지가 `이동식 단속카메라`로 표시되며 첫 접근 시 `띠링띠링` 알림음·음성 경고.
- **상호 배제** — `NavigationModeArbiter`로 실제 길안내와 가상 테스트 중 하나만 살아 있게 함. 전환 시 상대 모드 중지·TTS 큐 정리(`BluetoothAudioRouter.stopSpeech()`)·`demoPrepareGen` 무효화·`demoTicker` 차단.
- **경로 요약 1회** — `RouteSummaryGate`가 새 출발 세션의 첫 경로 결과에서만 요약을 허용. 재탐색·경유지 재계산·모드 전환 콜백에서 반복 재생 없음.
- **출발 정밀화·주차장 유턴 차단** — `DeparturePositionFilter`(정확도 ≤25m 3회 연속 수렴, 점프 제외), `GpsMovementGate`(누적 25m·속도 1.5m/s, 도로 매칭 안정 시 15m), `DepartureUturnGuard`(출발 검증 전 유턴 무조건 차단, 출발 반경 60m에서 저속·방위 불안정 시 차단). 미검증 이동 중에는 임박 회전 음성 전면 보류.
- **안내 문구·빈도** — 회전/직진 시 `좌회전입니다.`·`우회전입니다.`·`직진입니다.`·`유턴입니다.`(대각선 포함)로 통일. 차량은 사전 1회 + 시점 1회, 직진은 50m 안 1회만. 도보는 한 회전/스텝당 최대 2회.
- **Heading-Up** — `HeadingUpPolicy`로 지도가 `-bearing` 만큼 부드럽게 회전(폰 osmdroid `setMapOrientation` 100ms 틱, 안경 `HudView` 방위 평활). 정지·데드밴드 중 방위가 없거나 크게 튀면 직전 유효 방위를 유지해 북쪽으로 튀지 않음.
- **차선 수정** — 겸용 차선을 `SR`/`SL`/`SU` 복합 코드로 보존해 파싱·전송·렌더링(`↑↱`/`↑↰`)하고, 직진 안내에서도 직진 가능 차로를 모두 권장하며 `모든 차로 직진`/`직진 가능 차로`로 표시. 차선은 현재 표시 중인 스텝 기준으로 고른다.
- **경로 방식 버튼** — `[추천 도로]` vs `[자주 가는 경로]` 토글(영구 저장). `FrequentRouteStore`에 목적지별 도로명·좌표 셀 주행 이력을 쌓고, 자주 가는 경로 모드에서는 추천·대안 후보 중 이력과 가장 비슷한 경로를 선택. 이력이 없으면 추천 도로로 폴백하며 `자주 가는 경로 이력이 없어 추천 도로로 안내합니다` 안내.
- **집/회사 저장 강화** — 경로 카드에 `[🏠 집으로 저장]`·`[🏢 회사로 저장]` 버튼. 미저장 상태에서 집/회사 카드를 탭하면 선택된 목적지가 있을 때 즉시 저장, 없으면 `PlaceFrequencyStore`의 자주 검색·도착 후보(2점 이상)를 제안. 장소 선택·도착 시 이력을 자동 기록.
- **집/회사 도착 규칙** — 등록된 집·회사 120m 안 목적지는 도착 반경을 100m로 넓히고 `집에 도착하였습니다.` / `회사에 도착하였습니다.` 뒤 `안내를 종료합니다.`를 읽고 자동 종료. 일반 목적지는 `도착하였습니다. 안내를 종료합니다.`.
- **과속 경고음 부드럽게** — `WarningChimeSynth`를 1kHz 이하(G5→B5), 진폭 0.36(−8.9dBFS), 18ms 코사인 어택·60ms 자연 감쇠·2배음 10%의 저자극 톤으로 조정.
- 예상화면: `screenshots/preview_phone_v3_6.png` · `screenshots/preview_glasses_v3_6.png`

---

## v3.5 — 도보·버스·지하철 아이콘 · 대중교통 실시간 도착 안내 (versionCode 36, 2026-12-18)

**사용자 요청(2026-12-18)**: *"하단 3분할 HUD 왼쪽 아래 아이콘이 지금은 자동차로 고정돼 있는데 도보면 사람, 버스면 버스, 지하철이면 지하철 아이콘으로 바꿔줘. 그리고 버스정류장이나 지하철역에 도착하면 실시간 도착 예정 정보를 음성으로 안내하고 안경 HUD 글자로도 보여 줘."*

### 🚶🚌🚇 하단 3분할 왼쪽 아이콘 — 구간에 맞춰 동적 변경 (`iconMode`/`icM`)
- **프로토콜**: `StateMessage.iconMode`(필드 `icM`) 추가 — `driving`(승용차) · `walking`(사람) · `bus` · `subway`. 빈 문자열이면 안경이 기존 `travelMode` 로 추정(구버전 폰 호환: walking→사람, transit→버스, 그 밖→승용차).
- **폰** (`NavigationManager.activeIconMode`): 도보 경로·대중교통 도보 구간(자동 도보 내비 포함)=`walking`, 대중교통 승차 스텝=`BUS`/`EXPRESSBUS`→`bus` · `SUBWAY`/`RAIL`/`TRAIN`/`METRO`→`subway`, 차량=`driving`. `HudStreamingService` 가 State 메시지에 매 틱 실어 보내고 가상 테스트(`NavigationDemoPlayer`)도 프레임별 `iconMode` 를 싣는다.
- **안경** (`HudState.iconMode`, `HudRenderPolicy.tripleIconMode`, `HudView.drawTripleModeIcon`): 왼쪽 도착 예정 시각 옆 아이콘을 벡터 도형으로 그린다 — **사람 걷는 아이콘**(머리·몸통·앞뒤 팔·걸음 벌린 두 다리), **버스**(둥근 차체·앞유리 띠·바퀴 2), **지하철**(좁은 차체·앞창·등 2·선로 2줄), 차량은 기존 승용차. 모두 밝은 초록(`#00FF66`) 선.

### 🕑 대중교통 실시간 도착 — 음성 안내 + 안경 HUD 글
- **조회** (`PublicTransitArrivalClient.busArrivalInfo`/`subwayArrivalInfo`): 기존 공공데이터 TAGO 버스(`arrtime`·`arrprevstationcnt`)·서울 열린데이터광장 지하철(`barvlDt`·`arvlmsg2`, `bstatnNm`) 응답을 구조화(`TransitArrivalInfo`)해 돌려준다. 지하철 방면은 경로 API 의 `transitDirection`(ODsay `way`·Google `headsign`·TMAP `way`)을 우선한다.
- **문구 규칙** (`TransitArrivalRules` 신규):
  - HUD 한 줄: 버스 **`72번 · 3분 후 도착`** (1분 이하 `72번 · 잠시 후 도착`) / 지하철 **`1호선 인천행 · 2분 후`** (방면을 모르면 `1호선 · 2분 후`).
  - 음성: **`약 3분 후 72번 버스 도착 예정입니다.`** / **`약 2분 후 1호선 인천 방면 열차 도착 예정입니다.`** (1분 이하 `잠시 후 72번 버스 도착 예정입니다.`). 분은 반올림(2분30초→약 3분 후), 60초 이하면 `잠시 후`.
  - 조회 시점: 정류장/역에 **접근**(도보 250m 안)하면 HUD 글부터 채우고, 승차 스텝에서 **도착·대기**(첫 정류장을 지나기 전·300m 안) 중이면 그 승차 기회에 **한 번만** 음성으로 알린다(`TransitArrivalVoiceTracker` — 중복 발화 방지, 20초 간격으로 `3분 → 2분` 갱신, 승차 정류장을 지나면 글 내림).
- **실제 주행** (`NavigationManager.maybeFetchTransitArrival`): 대중교통 도보 구간·승차 대기 중 위치 갱신마다 조회. 키가 없거나 실패하면 조용히 지나가고 예정 시각 안내는 그대로. 결과는 `StateMessage.transitArrivalText`(`trArv`)로 안경에, `NavigationCallback.onTransitArrival` 로 폰 화면·음성에 전달.
- **음성 큐** (`GuidanceAudioPolicy.transitArrivalQueue()=ADD`, `BluetoothAudioRouter.speakTransitArrival`): 정류장/역 도착·승차 안내를 읽던 중이어도 **끊지 않고 `QUEUE_ADD` 로 이어 읽는다**. 가상 테스트에서도 `…도착 예정입니다.` 문장은 `speakTransitArrival` 로 읽는다.
- **안경 HUD** (`HudRenderPolicy.tripleTransitArrivalRect`, `HudView.drawTripleTransitArrival`): 가운데 구역 맨 아래(다다음 회전 예고 줄 아래·상태줄 위, 179~197)에 밝은 초록 굵게 한 줄로 그린다. `tripleElementRects` 에 `transitArrival` 을 넣어 **상단 2/3 비움·겹침 0건**을 유지한다.

### 🧪 가상 테스트 대중교통 흐름 확장 (`NavigationDemoPlayer`)
- 도보(사람 아이콘) → **버스 정류장 도착·대기**(버스 아이콘 + `72번 · 3분 후 도착` + `약 3분 후 72번 버스 도착 예정입니다.`) → 72번 버스 3정거장 전·후 안내 → **환승 도보**(사람) → **지하철역 도착·대기**(지하철 아이콘 + `1호선 인천행 · 2분 후` + `약 2분 후 1호선 인천 방면 열차 도착 예정입니다.`) → 1호선 2정거장 전·후 안내 → 하차 후 도보 → 도착. 전체 27.0초(기존 20~30초 범위 유지).
- 목적지 경로 기반 대중교통 가상 테스트도 승차 구간의 `iconMode`(버스/지하철)와 경로에 실린 실시간 도착 문자열을 HUD 한 줄로 변환해 보여 준다.
- 예상화면: `screenshots/preview_glasses_v3_5.png` (도보 사람 아이콘 · 버스 정류장 + `72번 · 3분 후 도착` · 지하철역 + `1호선 인천행 · 2분 후` · 지하철 승차 중 · 차량 승용차 아이콘, `tools/hud_preview_v235.py`).

### 검증
- 단위 테스트 전수 통과(실패 0): **shared 34 · glasses 131 · phone 324 = 489개** — 신규 20개: `ProtocolV35Test` 3(`icM`/`trArv` 왕복·기본값·구버전 state), `HudV35Test` 6(아이콘 모드 매핑·travelMode 추정·실시간 도착 줄 위치·겹침 0건·상단 비움), `TransitArrivalRulesTest` 10(버스/지하철 HUD·음성 문구, 1분 이하 `잠시 후`, 노선 표기, 기존 실시간 문자열 변환, 조회 단계·20초 간격, 중복 발화 방지, 아이콘 모드, TTS `QUEUE_ADD`), `NavigationDemoTest` 가상 테스트 아이콘·실시간 도착 흐름 1개. 기존 `NavigationDemoTest` 대중교통 시나리오·`TransitBoardingVoiceTest`·`SecurityConfigV33Test`(버전 36/3.5) 갱신.
- **실기기 확인 필요**: ① 실제 주행에서 도보 구간 사람 아이콘·버스 승차 버스 아이콘·지하철 승차 지하철 아이콘으로 바뀌는지 ② 정류장/역 도착 시 실제 정류장·노선명과 TAGO/서울 지하철 실시간 도착이 맞게 조회되는지(지하철 방면은 API 경로 데이터 의존) ③ `약 N분 후 … 도착 예정입니다.` 음성이 앞 승차 안내를 끊지 않고 이어 읽히는지 ④ 3분할 HUD 아래 실시간 도착 줄이 작은 화면에서 잘리지 않는지. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.

## v3.4 — GPS 정지 데드밴드 · 가상 테스트 즉시 시작 · 대중교통 승차 안내 (versionCode 35, 2026-12-18)

**사용자 요청(2026-12-18)**: *"지금 사무실에서 테스트차 가동했는데, 제자리에 있는데 벌써 좌회전하라구해? 그리고 장소 검색후, 가상테스트 바로 안되고 길안내후 경로취소해야 테스트버튼 작동하는것 같은데, 원인확인해봐. 그리고 도보시에도 이용하니, gps 최대한 정확히 위치하는법도 찾아보구. 대중교통시에도 길안내 시작합니다. 음성후 먼저 도보로 몇번버스나 지하철 이동후 지하철은 어느방향노선 타야하는지 버스는 몇번타야하는지 일단 버스정류장 도착하면, 몇번버스타라고 안내하구 오케이?"*

### 🧭 실내·정지 GPS 데드밴드 + 출발 직후 "좌회전입니다" 차단 (`GpsMapMatcher`, `NavigationManager`, `StepVoiceTracker`, `WalkVoiceGuide`)
- **정지 데드밴드**: `GpsMapMatcher` 가 속도 < **0.8m/s** (또는 속도를 모르는데 정확도 > 20m)인 fix 를 정지로 보고, 정확도(최소 8m·최대 30m) 범위 안의 좌표 흔들림을 무시해 **직전 매칭 위치·진행 거리(progress)·방위를 그대로 유지**합니다(`MatchedFix.deadbandHeld`). 제자리 흔들림으로 스텝이 넘어가거나 거리·방위가 튀지 않습니다.
- **이동 게이트** (`GpsMovementGate`): 출발점에서 **12m 이상** 실제로 움직이고 속도 ≥0.8m/s 일 때만 "이동 시작"으로 봅니다. 이동 전에는 ① 스텝 전진(`advanceStep`, 대중교통은 제외) ② 임박 회전 음성(`좌회전입니다.`, 도보 `지금 우회전하세요`)을 보류하고, 이동을 시작하면 한 번 읽습니다(사전 안내 `약 300미터 앞…` 는 그대로).
- `GpsFixFilter`: 실내(정확도 > 20m) 저속 이동(<1.5m/s)에서 > max(12m, 정확도×0.5) 점프는 버림, 걷는 속도에서는 방위 평활 계수 0.2 로 더 천천히.
- **도보 GPS 정밀화** (`HudStreamingService`): 도보 안내 중 위치 요청을 **600ms**(최소 300ms)·`PRIORITY_HIGH_ACCURACY`·`Granularity.GRANULARITY_FINE`(FINE 권한 시)·`setWaitForAccurateLocation(true)` 로 등록하고, LocationManager GPS 600ms·정확도 필터 강화(도보 중 지금보다 15%+5m 넘게 나쁜 fix 무시), 모드가 바뀔 때만 재등록합니다.
- **회전벡터 센서 방위** (`Sensor.TYPE_ROTATION_VECTOR`, `WalkHeadingFilter`, `HeadingSensorMath`): 평평하게 들면 기기 위쪽(Y), 세워 들면 뒷면 카메라(-Z)가 향하는 방위를 구해 도보 저속(<1.5m/s)에서 경로/GPS 방위에 40% 섞고 **한 번에 20° 이상 꺾지 않도록** 평활합니다 — 걷는 동안 화살표·지도가 제자리에서 빙빙 돌지 않습니다.

### 🧪 장소 검색 직후 `[🧪 가상 테스트]` 즉시 시작 (`DemoStartPolicy`, `MainActivity`, `HudStreamingService`)
- **원인**: 길안내가 켜져 있을 때 장소를 새로 검색해 고르면 `MainActivity.onItemSelected()` 가 화면만 경로 카드로 바꾸고(`navStatus` GONE) **켜져 있던 길안내를 끝내지 않아** `NavigationManager.isNavigating` 이 true 로 남았습니다. `onDemoTestClicked()` 와 `startNavigationDemoTo()` 가 이를 이유로 거부했고, 경로 취소 버튼은 숨겨진 `navStatus` 안에 있어서 다시 `길안내 시작` → `경로 취소` 를 해야만 풀렸습니다.
- **수정**: ① 검색 결과를 새로 고르면 켜져 있던 길안내·가상 테스트를 조용히 끝냄 ② `DemoStartPolicy` 로 `[🧪 가상 테스트]` 를 누르면 실제 길안내 중이어도 **먼저 조용히 끝내고 즉시 가상 테스트를 시작**(더 이상 "길안내 중입니다"로 거부하지 않음) ③ 서비스가 아직 없으면 기동 후 연결되면 자동 시작, 권한 거부 시 대기 취소 ④ 가상 테스트 출발지는 서비스 fix → LocationManager 마지막 위치 → 기본 인천 좌표 순(`DemoStartLocation`, 0,0 으로 경로를 계산하지 않음).

### 🚌 대중교통 도보 시작 · 정류장/역 도착 승차 안내 (`TransitBoardingVoice.kt`, `NavigationManager`, `NavigationDemoPlayer`, `OsrmClient`)
- `길안내를 시작합니다.` 다음(첫 구간이 도보이면) **`도보로 240미터 약 3분 이동 후 시청앞 정류장에서 72번 버스를 타세요.`** / **`도보로 350미터 약 5분 이동 후 인천역에서 1호선 인천 방면 지하철을 타세요.`** — 도보 거리(1km 미만 `240미터`, 이상 `1.2킬로미터`)와 소요 시간(1.2m/s 기준 반올림, 최소 `약 1분`, 거리를 모르면 예전 문장)을 함께 읽습니다.
- 승차 정류장/역에 35m 안으로 들어오면(1회, 환승 도보 포함) **`시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요.`** / **`인천역에 도착했습니다. 1호선 인천 방면 열차에 탑승하세요.`**
- `NavigationStep.transitDirection` 추가 — ODsay `way`/`wayCode`(상행·하행), Google `headsign`, TMAP `way` 를 채우고, 없으면 하차역 기준 `○○ 방면`으로 안내합니다.
- 같은 문장을 실제 대중교통 주행과 가상 테스트(기본 시나리오·목적지 경로·환승) 모두에서 읽습니다.

### 🔊 음성(TTS)으로 이어 읽기 (`GuidanceAudioPolicy`, `MainActivity.onDemoVoice`, `BluetoothAudioRouter`)
- 실제 주행: `NavigationManager` 가 `onGuidanceAnnouncement("길안내를 시작합니다.")`(notice) 다음에 `onWalkStepEntered` → `onTransitProgress`(승차 안내) → `onWalkAnnouncement` 순서로 보내고, `MainActivity` → `BluetoothAudioRouter.speakTransit`/`speakWalkAnnouncement` 는 notice 를 읽는 동안 `QUEUE_ADD` 로 쌓아 **끊지 않고 순서대로 읽습니다**. 정류장/역 도착 승차 안내도 `onTransitProgress` → `speakTransit`으로 TTS 출력됩니다.
- 가상 테스트: `onDemoVoice` 가 `길안내를 시작합니다.` 로 시작하는 음성(승차 안내가 이어 붙은 문장 포함)을 안내 시작 음성(notice)으로 읽어(`speakGuidanceNotice`), 뒤따르는 구간 음성이 `QUEUE_FLUSH` 로 끊지 못하게 했습니다.
- `GuidanceAudioPolicy` 순수 규칙으로 분리해 `TtsQueueSim`(BluetoothAudioRouter 큐 재현)으로 두 경로 모두 단위 테스트.

### 검증
- 단위 테스트 전수 통과(실패 0): **shared 31 · glasses 125 · phone 313 = 469개** — 신규 40개: `GpsDeadbandV34Test` 10(정지 데드밴드·실내 큰 점프 버림·저속 방위 평탄화·이동 게이트·사무실 제자리 25초 무음·이동 시작 후 `좌회전입니다.` 1회·도보 음성 보류), `WalkHeadingFilterTest` 7(회전행렬 방위 4가지·한 번에 20° 제한·수렴·센서 혼합), `DemoStartPolicyTest` 6(검색 직후 즉시 시작·길안내 중이어도 먼저 끝내고 시작·서비스 미실행 대기·출발지 결정), `TransitBoardingVoiceTest` 11(버스/지하철 방면/방면 미상/도보 거리·시간 표기/이름 정리·기본·목적지 경로·환승 가상 테스트·실제 도보→승차 전환), `GuidanceAudioPolicyTest` 6(시작 음성 뒤 승차 안내·도보 안내가 `QUEUE_ADD` 로 이어 읽힘, 정류장 도착 승차 안내 TTS, 가상 테스트 첫 음성 비절단). 기존 `NavigationDemoTest`·`SecurityConfigV33Test`(버전 35/3.4) 갱신.
- `:phone:assembleRelease` `:glasses:assembleRelease` BUILD SUCCESSFUL — `aapt2` 폰·안경 모두 `versionCode='35' versionName='3.4'`, `apksigner` v3 검증 OK(기존 debug 키 지문 `e1044484…` 동일).
- **실기기 확인 필요**: ① 사무실(실내)에서 내비를 켰을 때 이동 전에는 `좌회전입니다.` 가 나가지 않고, 출발하면 나오는지 ② 장소 검색 직후 `[🧪 가상 테스트]` 가 바로 시작되는지 ③ 도보 중 화살표·지도가 덜 떨리는지(폰을 세워 들었을 때 방향이 맞는지 포함) ④ 대중교통 시작 직후·정류장 도착 승차 안내가 실제 정류장 이름·노선으로 맞게 나오는지. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.

## v3.3 — 보안·정리 패치: API 키 암호화 저장 · 백업 차단 · 평문 HTTP 최소화 · 민감 알림 필터 (versionCode 34, 2026-12-18)

**요청(2026-12-18)**: 알짜 보안 3종 반영 — 기존 자동 펌업·서명 유지

### 🔐 API 키 암호화 저장 + 평문 자동 마이그레이션 (`RouteApiSettings.kt`)
- 폰 API 키 저장소를 AndroidX Security `EncryptedSharedPreferences` 로 전환 — 키 이름 **AES256_SIV**, 값 **AES256_GCM**, Android Keystore `MasterKey`(**AES256_GCM**, alias `rokid_route_api_master_key`), 파일 `rokid_route_api_prefs_secure`.
- 기존 v3.2 이하 평문 `rokid_route_api_prefs` 의 API 키 7종(TMAP·ODsay·Google·네이버 Client ID/Secret·공공데이터포털·서울 열린데이터광장) + provider + 후원 링크를 최초 접근 시 암호화 저장소로 **1회 자동 이전하고 평문 키 삭제**. 암호화 저장소에 이미 있는 값은 덮어쓰지 않으며, 두 번째 접근부터는 아무것도 쓰지 않는다(멱등).
- 안드로이드에 의존하지 않는 `KeyValueStore` 추상화와 `RouteApiSettingsStore` 순수 로직으로 분리해 JVM 단위 테스트에서 마이그레이션을 그대로 검증했다. Keystore 초기화가 불가능한 환경에서는 비공개 SharedPreferences 폴백으로 앱이 죽지 않는다.

### 🙈 백업 차단 (`allowBackup=false`)
- `:phone`·`:glasses` `AndroidManifest.xml` 모두 `android:allowBackup="false"`, `android:fullBackupContent="@xml/backup_rules"`, `android:dataExtractionRules="@xml/data_extraction_rules"`.
- 두 규칙 모두 `sharedpref` 도메인 전체를 제외해 **API 키(평문·암호화 저장소), 우리집/회사 좌표(`rokid_hud_prefs`), 최근 검색(`recent_searches_v1`), 저장 장소(`rokid_saved_places`)** 가 Android 11 이하 전체 백업과 Android 12+ 클라우드 백업·기기 간 이전 어디로도 내보내지지 않는다.

### 🚫 평문 HTTP 최소화 · 불필요 권한 제거
- 안경 `usesCleartextTraffic="true"` 제거. 폰·안경 `network_security_config.xml` 은 기본 `<base-config cleartextTrafficPermitted="false">`(시스템 CA만 신뢰).
- 소스의 `http://` 호출 도메인을 전수 확인한 결과 **`swopenAPI.seoul.go.kr`(서울 열린데이터광장 실시간 지하철 도착) 하나뿐**이며 HTTPS 를 지원하지 않아(2026-12-18 확인) 폰에서 **이 도메인만** `<domain-config cleartextTrafficPermitted="true">` 로 허용한다. 안경 앱은 평문 호출 도메인이 없어 허용 도메인이 0개다.
- 안경 매니페스트에서 일반 앱에 부여되지 않는 `android.permission.WRITE_SECURE_SETTINGS` 를 제거했다. 실제 사용하는 나머지 권한(인터넷·블루투스·위치·Wi-Fi·WRITE_SETTINGS·REQUEST_INSTALL_PACKAGES 등)은 유지한다.

### 🔕 금융·인증 알림 미러링 기본 차단 (`NotificationMirrorFilter.kt`)
- 은행·카드·간편결제·증권·보험·OTP/인증 앱 패키지와 인증번호·승인번호·이체·입출금·잔액·비밀번호·본인확인 등 내용을 감지해 **안경으로 미러링하지 않는다**. `HudNotificationListenerService.onNotificationPosted` 에 연결했고, 차단된 알림은 제목·본문을 로그에도 남기지 않는다.
- 정책은 순수 함수(`NotificationMirrorFilter.shouldMirror`)로 분리해 단위 테스트로 검증한다.

### 검증
- 단위 테스트 전수 통과(실패 0): **shared 31 · glasses 125 · phone 273 = 429개** — 신규 30개: `RouteApiSettingsV33Test` 14(암호화 정책 AES256_SIV/AES256_GCM·저장 왕복·평문 마이그레이션/평문 삭제/덮어쓰기 방지/멱등성·후원 링크 정규화), `NotificationMirrorFilterTest` 8(민감 앱·내용 차단, 일반 알림 허용), `SecurityConfigV33Test` 8(매니페스트·network_security_config·백업 규칙·http:// 도메인 전수 스캔·버전).
- `:phone:assembleRelease` `:glasses:assembleRelease` BUILD SUCCESSFUL — `aapt2` 폰·안경 모두 `versionCode='34' versionName='3.3'`, `apksigner` v3 검증 OK(기존 debug 키 지문 `e1044484…` 동일 → 기존 v3.2 위에 덮어쓰기·자동 펌업 가능).
- APK 매니페스트 확인: 폰·안경 `allowBackup=false`, `usesCleartextTraffic` 없음, 안경 `WRITE_SECURE_SETTINGS` 없음. 컴파일된 `network_security_config`(폰: 기본 false + swopenapi 한 도메인만 true / 안경: 기본 false)와 `backup_rules`·`data_extraction_rules`(sharedpref 전체 제외)도 APK 안에서 확인.
- SHA-256 — phone `66361837230a0c45652ec51067ab25151b6187a2da4187783126779c5ecc6b1c` / glasses `144086243ba09dc39fea3cf907761ebd8df225b8d5397f84284ae7b035477e85`
- **실기기 확인 필요**: ① v3.2 위에 덮어쓰기 설치 후 기존 API 키가 그대로 남아 있는지(평문 → 암호화 마이그레이션) ② 실제 은행·인증 알림이 안경에 뜨지 않는지 ③ 서울 지하철 실시간 도착이 허용된 평문 도메인으로 계속 동작하는지. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.

## v3.2 — 차선 밑줄·요약 라벨 · 다다음 회전 예고 (`이어서 110m ↰`) (versionCode 33, 2026-12-18)

**사용자 요청(2026-12-18)**: 권장 차선 아래 굵은 밑줄 바 + 짧은 요약 라벨 · 가까운 다다음 회전 예고 (`이어서 ○○m ↰`)

v3.0·v3.1의 **하단 3분할 AR HUD 구도(상단 2/3 완전 비움 · 하단 1/3 3열)** 는 그대로 두고, 가운데 열의 차선 안내와 회전 안내를 강화했습니다.

### 🟩 권장 차선 밑줄 바 + 1줄 요약 라벨 (`LaneGuidePolicy` 공유 · 안경 `HudRenderPolicy`/`HudView`)

- **요약 라벨** — 차선 화살표 바로 위에 1줄로 `오른쪽 1개 차로`·`왼쪽 2개 차로`·`오른쪽 2개 차로`·`전체 N개 차로`·`2·3차로`·`1·4차로` 를 띄웁니다. 권장 차선이 왼쪽 끝부터 이어지면 `왼쪽 N개 차로`, 오른쪽 끝까지 이어지면 `오른쪽 N개 차로`, 띄엄띄엄이면 `1·4차로` 입니다.
- **밑줄 바** — 권장(진입 가능) 차선 화살표 아래 3px 두께의 밝은 초록 `#00FF66` 막대를 긋습니다. 연속된 권장 차선은 하나로 이은 막대 하나(`↰ ↰` → 아래 한 줄), 띄엄띄엄이면 구간별로 따로 그립니다.
- 판별 규칙은 안드로이드에 의존하지 않는 `shared` 의 `LaneGuidePolicy`(`isRecommended`, `recommendedLaneNumbers`, `recommendedRuns`, `laneSummaryLabel`)에 두어 JVM 단위 테스트로 검증했습니다.
- 가운데 열 세로 배치는 라벨 줄이 들어가도록 다시 잡았습니다(480×640: 라벨 2..18 · 차선 20..48 · 회전 52..102 · 도로명 108..132 · 배지 136..154 · 예고 159..179). 480×480·640×480 처럼 낮은 화면에서는 가운데 구역 배율(약 0.73)로 줄여 겹침 0건을 유지합니다.

### ↰ 다다음 회전 예고 (`NextTurnPreviewPolicy` 신규 · 프로토콜 `ntMv`/`ntD`)

- 지금 안내 중인 회전 다음의 첫 회전 스텝(중간 직진·출발·도착은 건너뜀)까지의 거리가 **5m~400m** 이면, 안경 가운데 구역 맨 아래(배지 줄 아래)에 **`이어서 110m ↰`** 형태로 한 줄 띄웁니다. 화살표는 글자가 아니라 벡터 도형으로 그려 안경 모노스페이스 글꼴에 없는 글자(두부) 문제를 피했습니다.
- 거리는 **현재 회전 지점 → 다다음 회전 지점**까지 경로선을 따라 잰 거리이고(매칭 없으면 두 회전점 직선거리), 400m 를 넘거나 이어지는 회전이 없으면 띄우지 않습니다. 20m 미만은 1m, 그 이상은 10m 단위로 반올림합니다.
- 폰 `StateMessage` 에 `nextTurnManeuver`(`ntMv` — `left`·`right`·`uturn` …)와 `nextTurnDistM`(`ntD`)를 추가해 State 메시지마다 보냅니다. 구버전 폰·안경과 호환됩니다(없으면 빈 문자열·-1 → 예고 줄 없음).

### 검증

- 단위 테스트 전수 통과(실패 0): **shared 31 · glasses 125 · phone 243 = 399개** — 신규 26개: `LaneGuidePolicyV32Test` 6(권장 차선 판별·구간·요약 라벨), `ProtocolV32Test` 3(ntMv/ntD 왕복·구버전 호환), `HudV32Test` 10(라벨 좌표·문구, 밑줄 바 굵기·이은 구간·겹침 0, 예고 문구 `이어서 110m ↰`·400m 경계·좌표, 하단 3분할 겹침 0·상단 비움), `NextTurnPreviewTest` 7(다음 회전 탐색·400m/5m 경계·직진 무시·유턴/회전교차로·10m 반올림·연속 회전 주행 시뮬레이션).
- 예상화면 `screenshots/preview_glasses_v3_2.png` 6장(렌더러 `tools/hud_preview_v232.py`, 화소 검증 통과 — 상단 2/3 y<426 완전 검정, 라벨·`#00FF66` 밑줄·예고 줄 화소 확인): ① 일반도로 `↑ ↑ ↱` · `오른쪽 1개 차로` · `이어서 110m ↰` ② 터널/지하차도 `↰ ↰ ↑ ↑` · `왼쪽 2개 차로` · `이어서 90m ↱` ③ 고속도로(차선·예고 없음) ④ 고속도로 진입 주의 ⑤ 안내 종료 후 `[3분할]` 유지 ⑥ `↑ ↑ ↱ ↱` · `오른쪽 2개 차로` 이은 밑줄 · `이어서 60m ↶`.
- `:phone:assembleRelease` `:glasses:assembleRelease` BUILD SUCCESSFUL(릴리스 lintVital 분석은 JVM 메모리 부족으로 건너뜀 — 단위 테스트·컴파일·패키징은 전부 수행) — `aapt2` 폰·안경 모두 `versionCode='33' versionName='3.2'`, `apksigner` v3 검증 OK(기존 debug 키 지문 `e1044484…` 동일).
- dex 확인: 폰 `NextTurnPreview`·`ntMv`·`ntD`·`laneSummaryLabel`·`recommendedRuns`, 안경 `이어서 `·`ntMv`·`ntD`·`recommendedRuns`.
- **실기기 확인 필요**: ① 실제 주행에서 차선 요약 라벨이 도로 상황과 맞는지(OSM `turn:lanes`·표준 기본값) ② 밑줄 바 3px 두께가 안경에서 또렷한지 ③ 다다음 회전 예고 거리(현재 회전 지점부터)가 실제와 맞는지·연속 회전 구간에서 겹치지 않는지 ④ 라벨·예고 줄이 작은 안경 화면에서 읽기 편한지. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.

## v3.1 — 대중교통 정류장 전·후 음성 안내 (남은 정류장 N개) (versionCode 32, 2026-12-18)

**사용자 요청(2026-12-18)**: "대중교통모드시 승차후 다음 정류장 지나기전 안내(남은 정류장 ㅇ개남았습니다.) 지난후에도 안내추가해줘"

v2.8~v3.0 은 대중교통 승차 중 정류장에 **도착한 순간에만** `이번 정거장은 ○○입니다. 하차까지 N정거장 남았습니다.`를 한 번 읽었고, 정류장을 **지나간 뒤에는 아무 말도 없었습니다.** v3.1 은 정류장마다 **두 번** 읽습니다 — 지나가기 전(접근)과 지난 직후(통과).

### 🔊 정류장 전·후 안내 (`TransitStopVoice.kt` 신규)

| 시점 | 문장 | 조건 |
| --- | --- | --- |
| 다음 정류장 접근 | `다음 정류장 남동구청입니다. 남은 정류장 5개 남았습니다.` | 다음 정류장 300m 안 (GPS) · 통과 예정 45초 전 (GPS 음영 시간추정) |
| 하차 정류장 접근 | `이번 정류장 구월사거리에서 하차하세요. 하차 후 도보 150미터 이동하면 목적지입니다.` | 다음 정류장 = 하차 정류장 |
| 정류장 통과 직후 | `남동구청 지났습니다. 남은 정류장 4개 남았습니다.` | 방금 정류장을 지남 |
| 통과 뒤 하차까지 1개 | `송내역 지났습니다. 다음 정류장에서 하차하세요. 남은 정류장 1개 남았습니다.` | 지난 뒤 남은 정류장 1개 |

- **남은 정류장 수**는 하차 정류장까지 남은 정류장 수다. 접근 안내는 다음 정류장을 포함한 수, 통과 안내는 방금 지난 정류장을 뺀 수라서 정류장마다 수가 하나씩 줄어든다(5 → 4 → 4 → 3 …).
- 지하철·철도는 `역`으로 읽는다 — `다음 역 교대역입니다. 남은 역 3개 남았습니다.` / `강남역 지났습니다. 다음 역에서 하차하세요. 남은 역 1개 남았습니다.`
- 정류장 이름의 부가 정보(`역삼역.역삼동`, `강남역(중)`)는 잘라 읽는다(`TransitStopVoiceRules.cleanName`).

### 🔁 중복 방지 — 정류장 인덱스 상태 (`TransitStopVoiceTracker`)

- `beforeSpokenIndex`(접근 안내를 읽은 가장 큰 정류장 번호) / `afterSpokenIndex`(통과 안내를 읽은 가장 큰 정류장 번호) 두 값으로 정류장당 전·후 각 **1회**만 발화한다. 커서가 뒤로 가거나 같은 정류장이 다시 들어와도 발화하지 않는다.
- **GPS 추적과 시간 추정이 같은 상태를 공유**한다 — 지하철 터널에서 시간 추정으로 바뀌었다가 GPS가 돌아와도 같은 정류장을 두 번 읽지 않는다.
- 한 틱에 여러 정류장을 건너뛰면(터널에서 나와 GPS가 한꺼번에 잡힘) **가장 최근에 지난 정류장 하나만** 읽고, 건너뛴 정류장은 읽은 것으로 표시한다.
- 접근과 통과가 같은 틱에 겹치면 **통과 안내만** 읽고 접근 안내는 표시하지 않아 다음 틱에 자연스럽게 읽는다(바로 붙은 두 문장이 반복돼 들리지 않게).

### 📍 정류장 통과 판정 (`TransitStopVoiceRules.isStopPassed`)

- 다음 정류장 **150m 안에 가장 가깝게 붙었다가 그보다 60m 넘게 멀어지면** 지난 것으로 본다(버스가 정류장을 지나면 거리가 줄다가 늘어난다). 정지 중 GPS 흔들림(±50m)으로는 통과 판정이 나지 않는다.
- 기존 `지나온 정류장 건너뛰기`(두 정류장의 중간에서 커서를 넘기는 규칙)는 **대체 판정**으로 남긴다 — GPS가 정류장 반경 안을 한 번도 지나지 못한 경우에만 동작한다. 그래서 통과 안내가 실제 정류장에서 최대 250m 늦게 나가던 문제가 없어진다.

### 🧪 가상 테스트도 같은 문장 (`NavigationDemoPlayer`)

- **기본 대중교통 시나리오**를 정류장 단위 2구간으로 다시 만들었다 — 시청앞 승차 → 남동구청·만수동·인천대공원입구·송내역 접근/통과 → 구월사거리 하차(하차까지 5정거장). 발화 14건: `길안내를 시작합니다.` → `버스 정류장까지 40미터…` → `72번 버스에 탑승하세요. 하차까지 5정거장입니다.` → `다음 정류장 남동구청입니다. 남은 정류장 5개 남았습니다.` → `남동구청 지났습니다. 남은 정류장 4개 남았습니다.` → … → `송내역 지났습니다. 다음 정류장에서 하차하세요. 남은 정류장 1개 남았습니다.` → `이번 정류장 구월사거리에서 하차하세요.` → 하차 후 도보 → `목적지에 도착하였습니다.`
- **목적지 기반 가상 테스트**(실제 경로 재생)도 승차 구간을 정류장 단위로 나눠 같은 문장을 읽는다(`splitTransitLegs`). 승차 안내(`72번 버스에 탑승하세요.`)는 첫 정류장 접근 문장 앞에 함께 읽고, 정류장이 20곳을 넘는 긴 노선은 30초 압축 타임라인에 맞춰 **첫 정류장 + 마지막 4정류장**만 나눈다(나머지는 그대로 통과).

### 검증

- `:phone:testDebugUnitTest` **236개 통과**(실패 0) — 신규 `TransitStopVoiceTest` **12개**: 접근·하차·통과 문장(버스/지하철), 정류장 이름 정리, GPS 통과 판정(붙었다가 60m 멀어짐·반경 안·흔들림·NaN), 접근 1회·통과 1회·뒤로 가기 무시·건너뛴 정류장 재발화 없음, 통과/접근 같은 틱 우선순위, 초기화, **정류장 5곳 30km/h 1초 틱 주행 시뮬레이션**(발화 9건 순서·남은 수 단조 감소·중복 0건), **GPS 음영→시간추정 전환 시 중복 없음**. `NavigationDemoTest`는 v3.1 시나리오로 갱신 + 신규 `목적지 대중교통 경로도 정류장마다 전과 후를 안내한다` 1개.
- `:glasses:testDebugUnitTest` 115개 · `:shared:testDebugUnitTest` 22개 통과(변경 없음).
- `:phone:assembleRelease` `:glasses:assembleRelease` BUILD SUCCESSFUL — `aapt2` 폰·안경 모두 `versionCode='32' versionName='3.1'`, `apksigner` v3 검증 OK(기존 debug 키 동일).
- **실기기 확인 필요**: ① 버스에서 실제 정류장 통과 시점에 `지났습니다`가 맞게 나가는지(정류장 간격·GPS 정확도) ② 접근 300m 안내가 정류장 이름과 함께 잘 들리는지 ③ 지하철 `역` 표기 ④ 정류장 안내가 잦아 시끄럽지 않은지 ⑤ 가상 테스트(대중교통)에서 14문장이 순서대로 나가는지. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.

## v3.0 — 하단 3분할 AR HUD (상단 2/3 비움 · 속도/도착 · 차선/회전/도로명 · 초미니 지도) (versionCode 31, 2026-12-18)

**사용자 제안(2026-12-18, 레퍼런스 사진)**: "내비앱 이런화면방식은 어떨까?" · "새로구현하려는 방식은 3.0으로 부르고 만들고 개선해보자."

v2.28(`versionCode 30`, 커밋 `67b26de`)은 Git 태그 `v2.28` · GitHub Release [`v2.28`](https://github.com/ssil247-boop/rokid-maps-kr/releases/tag/v2.28) 로 영구 보존합니다(언제든 되돌릴 수 있음).

### 🖼️ 하단 3분할 AR HUD (`HudRenderPolicy` v3.0 절 · `HudView.drawTripleLayout` · `MapLayoutMode.BOTTOM_TRIPLE`)

- **상단 2/3 완전 비움**: 화면 높이 2/3(640px 기준 y≥426.7) 위로는 아무것도 그리지 않습니다. 상태줄(BT·WiFi·배터리·GPS)과 `[ 3분할 ]` 모드 표시도 맨 아래 16px 한 줄(9px 글자)로 내렸습니다.
- **하단 1/3 3열** (480px 기준 왼쪽 134px · 가운데 211px · 오른쪽 134px — 모든 좌표가 순수 함수라 겹침 0건·상단 비움을 단위 테스트로 고정):
  - **왼쪽(속도 & 도착)**: 아래가 트인 원형 아크 속도 게이지(제한속도의 125%에서 꽉 참) + `km/h`, 원형 제한속도 표지(과속이면 460ms 주기로 진함(굵은 테두리·굵은 숫자)↔보통 점멸), 자동차 아이콘(글자 대신 도형) + 도착 예정 시각 `HH:MM`.
  - **가운데(차선 & 회전 & 도로명)**: 맨 위 차선 화살표 열 `↑ ↑ ↱` — 활성 회전 차선은 밝고 굵은 초록 `#00FF66`(굵기 4.2), 비활성 차선(`-`)은 연한 초록 `#2A7A45`(굵기 2)의 직진 화살표로 단색 OLED 에서도 명암이 확실히 구분됩니다(글자가 아니라 도형). 가운데 회전 아이콘 + 남은 거리 `280m` 크게(32px). 아래 도로/진입 안내명(`원이시루 터널 진입`·`문학지하차도 진입`·`서인천IC`) 한 줄 + 필요 시 배지 `고속도로`(도로명) / `진입 주의` / 경고 한 줄(과속·카메라·보호구역…).
  - **오른쪽(초미니 경로 지도)**: 건물 윤곽 없이 차량용 도로 1px 단선을 0.7배율로 얇게, 굵고 선명한 녹색 경로선(5.5px) + 내 차 화살표 + 전방 단속카메라 점(경로 위 `cameraDistM` 지점) + 다음 회전(신호) 점.
- **기본 모드 = 하단 3분할**: `HudState.layoutMode` 기본값을 `BOTTOM_TRIPLE`. 안경 터치 순환은 `3분할 → 전체 → 코너 → 요약 → 3분할`(기존 전체·코너·요약 모드 그대로 유지). 옛 `스트립`/`스플릿`도 그대로 선택 가능.
- 폰 설정 `안경 컴팩트 HUD`: `3분할 AR HUD — 속도·안내·초미니 지도 (기본)` 라디오 추가. 업그레이드 첫 실행에서 한 번 기본값(하단 모드 + `triple`)으로 맞추고, 스위치를 끄면 기존처럼 전체 모드입니다.
- 안내가 끝나도(도착·중지·취소) 3분할 유지(v2.28 `layoutModeWhileIdle` 그대로). 3분할에서는 상단 2/3를 침범하지 않도록 회전 경고 오버레이를 생략하고, 안내 종료 알림은 가운데 구역 안에 띄웁니다. v2.28 기능(2단계 음성·고속도로 구분·지하차도 vs 옆길·정밀 GPS 맵매칭·띠링띠링·하단 모드 유지)은 그대로입니다.

### ⏱️ 도착 예정 시각 `etaMinutes` (`EtaEstimator` 신규 · 프로토콜 `eta`)

- 폰이 도착까지 남은 예상 시간(분)을 계산해 State 메시지 `eta` 로 보냅니다: 지금 스텝 남은 비율의 소요 시간 + 뒤 스텝 소요 시간 합, 소요 시간이 없으면 남은 거리 ÷ 평균 속도(차량 40km/h·도보 1.3m/s·대중교통 30km/h). 가상 체험은 타임라인 끝까지 남은 시간.
- 안경은 `tripleArrivalClock(now, etaMinutes)` 로 `HH:MM`(자정 넘김 포함)을 그립니다. 모르면 `--:--`. 구버전 폰(필드 없음)·구버전 안경과 호환됩니다.

### 검증
- 단위 테스트 전수 통과(failures 0): glasses 115 · phone 223 · shared 22 — 신규 `HudV30Test` 23개(3분할 좌표·상단 2/3 비움·겹침 0건(480×640/640×480/480×480, 차선 0/1/4/5), 도착 시각·자정 넘김, 차선 활성/비활성 휘도·굵기, 도로명·배지, 경로 위 카메라 점·신호 점, 기본 모드·전체 모드 순환) · `EtaEstimatorV30Test` 5개 · `ProtocolV30Test` 3개.
- 예상화면 `screenshots/preview_glasses_v3_0.png` 5장: ① 일반도로(우회전 280m `↑ ↑ ↱` · `원이시루 터널 진입` · 20:56) ② 터널/지하차도 진입(과속 68/50 · `↰ ↰ ↑ ↑` · `문학지하차도 진입` · 카메라 점) ③ 고속도로(102/100 · `고속도로 경인` 배지) ④ 고속도로 진입 주의 ⑤ 안내 종료 후 `[ 3분할 ]` 유지. 렌더러 `tools/hud_preview_v230.py`.
- **실기기 확인 필요**: ① 상단 2/3 가 정말 비어 보이는지(안경 화면 비율·시야) ② 3분할 글자 크기 가독성(원형 게이지·거리 32px·도로명 20px) ③ 속도 게이지·제한속도 과속 점멸 체감 ④ 초미니 지도 도로선·경로선·카메라 점 ⑤ `etaMinutes` 도착 시각 정확도(실제 주행 시간과 비교) ⑥ 안경 터치 순환(3분할→전체)과 폰 설정 기본값.

## v2.28 — 지하차도·우측 옆길 · 좌우회전 차선 박스 · 띠링띠링 · 고속도로 진입 주의 · 하단 모드 유지 (versionCode 30, 2026-12-18)

**사용자 요청(실주행 후)**: "지하차도로 들어가는지 우측 옆길로 가는지 안내" · "좌우회전시 하단 모드시 좌우회전 표시 옆에 차선 안내박스 표시" · "과속시 띠링띠링, 제한속도는 상자안에 동그라미로 표시하고 그 옆에 현재속도 — 과속시 진했다 보통으로 점멸" · "서인천IC 처럼 고속도로 입구 병행 구간에서 고속도로 진입 주의" · "내비하단 모드시 내비안내종료되었다고 전체모드로 화면 변경하지마"

근거는 **TMAP 공식 응답 코드표**(SK open API `자동차 경로안내`, 2026-12-18 확인)와 **OSM 공개 데이터**(Overpass: `tunnel`·`layer`·`highway=motorway_link`)만 씁니다 — 비공식 크롤링·샘플 키 없음.

### 🚇 지하차도 진입 vs 우측 옆길 (`UnderpassClassifier.kt` 신규 · `TmapClient` · `NavigationManager` · 안경 `HudView`)

- **판별 근거 3단**: ① TMAP 공식 `turnType` — **119 지하차도 · 123 지하차도옆 · 130 토끼굴 진입**(120 고가·124 고가옆·121 터널·122 교량은 제외) ② `description`/`name` 안내문구(`지하차도 진입`, `지하차도옆`, `옆길`, `측도`) ③ LineString **`facilityType 4`(지하도로)·13(토끼굴)** — 경로가 실제로 지하 구간을 달리는지.
- 안내문구에 지하차도가 없어도 **경로는 지상인데 150m 안에 지하차도가 있으면 옆길**로 판정하고, 지하차도가 진행 방향 **오른쪽/왼쪽**인지(방위차)로 `우측 옆길`/`좌측 옆길`을 가릅니다(모르면 우측 — 국내 지하차도 옆길의 일반적 배치).
- **표시**: 안경 상단 안내 띠에 배지 `지하차도 진입` / `지하차도 우측 옆길`(이름이 있으면 `문학지하차도 진입`). 고속도로 배지와 같은 줄에 나란히, 오른쪽 속도 영역은 침범하지 않습니다. 프로토콜 `StateMessage.underpass`(`up`)·`underpassName`(`upN`).
- **2단계 음성**: 사전 `약 300미터 앞 지하차도 진입입니다.` / `... 지하차도 우측 옆길입니다.` → 시점(100m 안) **`지하차도로 진입하세요.`** / **`지하차도 옆길로 가세요.`** — `turnType` 이 직진(11)으로 와도 지하차도 스텝은 반드시 두 번 읽습니다.

### 🔀 좌·우회전 차선 박스 (`LaneGuidePolicy` 공유 모듈 신규 · 안경 하단 차선 칸)

- 회전 안내 때 **하단 회전 화살표 박스 바로 옆**에 차선 칸을 나란히 그립니다 — `[↰][↰][ ][ ]`(좌회전 1·2차로) / `[ ][ ][ ][↱]`(우회전 끝차로).
- 차선 자료가 있으면 OSM `turn:lanes`(회전 지점에서 `TurnLandmarkClient` 가 모은 값)를 그대로 쓰고, 없으면 **한국 도로 표준 기본값**(좌회전·유턴 1~2차로, 우회전 끝차로, 직진·분기는 표시 안 함)을 씁니다. 6차로 이상은 좌회전은 앞에서, 우회전은 끝차로가 보이도록 뒤에서 5칸으로 자릅니다.
- 칸 코드는 한 글자(`L`·`R`·`U`·`S`·`-`)를 `L,L,-,-` 로 보냅니다(프로토콜 `laneTurns`/`lnT`). 화살표는 **글자가 아니라 도형**으로 그립니다 — 안경 모노스페이스 글꼴에 `↰`·`↱` 가 없어 네모로 보이는 문제를 피했습니다. 칸 16×20px·간격 2px, 화면 밖으로 넘치면 끝에서 줄입니다.

### 🔔 과속 `띠링띠링` + 원형 제한속도 표지 (`WarningChimeSynth` · `HudView.drawSpeedPanel`)

- 과속 경고음을 **같은 쌍 두 번** `띠(C6 1046Hz) → 링(E6 1318Hz)` × 2 = **`띠링 띠링`** 으로 바꿨습니다(기존 A5→C#6→E6 3연음 대체, 과속 주의는 한 쌍). 1.4kHz 를 넘는 음이 없어 안경의 작은 스피커에서 찌르지 않고, 12ms 코사인 어택·30ms 여운·2배음 15%·−4.7dBFS 는 그대로입니다.
- 안경 상단 오른쪽에 **원형 제한속도 표지**(원형 테두리 안 숫자)를 그리고 **바로 왼쪽에 현재 속도**를 나란히 씁니다. 지도·안내와 겹치지 않게 패널 바탕을 검정으로 덮고, 나침반은 그 아래로 내립니다. 제한속도를 모르면 `--`.
- **과속 점멸**: 460ms 주기로 `제한속도·현재속도`가 **진함(밝은 녹색·굵은 글씨·굵은 테두리) ↔ 보통(보통 녹색·보통 굵기)** 을 번갈아 그립니다. 목적지가 없을 때의 안전운전 패널도 같은 원형 표지를 씁니다. 상태줄 속도 글자는 전체화면에서 중복되지 않게 숨깁니다.

### 🛣️ 고속도로 진입 / `고속도로 진입 주의` (`HighwayEntryPolicy.kt`·`RoadFeatureClient.kt` 신규)

- **진입**: TMAP 공식 `turnType` **101~103(고속도로 입구)·111~113(도시고속도로 입구)**, 문구 `고속도로 진입/입구`, 또는 **지금 일반도로인데 다음 구간이 고속도로** → 안경 배지 `고속도로 진입` + 기존 2단계 음성(`고속도로 진입입니다.`). 출구 코드(104~106·114~116)는 진입이 아닙니다.
- **주의**: 경로는 일반도로(옆길)인데 **300m 안에 `highway=motorway_link`(진입 램프)** 가 있거나 안내문구에 `IC`·`JC`·`나들목`이 있으면 → 하단 내비 안내 바로 위 한 줄 경고 밴드에 **`! 고속도로 진입 주의`** + 스텝당 한 번 짧은 음성 `고속도로 진입 주의하세요.`
- **OSM 근접 조회** `RoadFeatureClient`: 현재 위치 260m 안의 `tunnel`·`layer<0`(지하차도)·`motorway_link`·`motorway` 를 Overpass 로 조회해 **700m 격자·20분 캐시**에 담습니다. 조회는 백그라운드 1스레드·최소 20초 간격이고, 실패하면 캐시 값을 그대로 써서 안내가 멈추지 않습니다.

### 🧭 내비 안내 종료 후에도 하단 모드 유지 (`HudRenderPolicy.layoutModeWhileIdle`)

- 예전에는 안내가 끝나면(도착·중지·취소) `HudView` 가 무조건 `FULL_SCREEN`(안전운전)으로 바꿔, 사용자가 골라 둔 **하단 모드(스트립·스플릿)** 가 풀렸습니다.
- 이제는 **사용자가 고르거나 폰이 지정한 표시 모드를 그대로 유지**합니다 — `layoutModeWhileIdle(chosen) = chosen`. 단위 테스트로 전 모드 유지를 고정했습니다.

### 검증
- `:phone:testDebugUnitTest` · `:glasses:testDebugUnitTest` · `:shared:test` **전수 통과**(실패 0) — 신규 `DrivingSimulationV228Test`(지하차도 진입·옆길 판정, 지하차도 2단계 음성 시뮬레이션 500→60m, 차선 기본값·OSM 차선·6차로 자르기, 고속도로 진입/주의/출구 코드, 램프 근접 주의, Overpass 응답 해석, 띠링띠링 파형) · `HudV228Test`(하단 모드 유지, 차선 칸 배치·겹침 0, 원형 표지·현재 속도 배치·점멸, 진입 배지·경고 우선순위) · `WarningChimeSynthTest` v2.28 갱신.
- 예상화면: `screenshots/preview_glasses_v2_28.png` 4장 — ① 지하차도 진입 + `[↰][↰][ ][ ]` + 원형 50 표지+68km/h(과속 진한 단계) ② 지하차도 우측 옆길 + `[ ][ ][ ][↱]` ③ 옆길 주행 중 `! 고속도로 진입 주의` ④ 안내 종료 후 [스트립] 유지 (`tools/hud_preview_v228.py`).
- **실기기 확인 필요**: ① 실제 지하차도 입구(문학·서인천 등)에서 TMAP `turnType` 119/123 이 오는지와 옆길 좌/우 판정 ② 차선 칸이 실제 차선 수와 맞는지 ③ `띠링띠링` 음색 체감 ④ 원형 표지·과속 점멸 가독성 ⑤ 서인천IC 부근에서 진입 주의가 뜨고 실제 진입 시 배지로 바뀌는지 ⑥ 안내 종료 후 하단 모드 유지. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.

## v2.27 — 방향전환 2단계 음성 · 고속도로 구분 · 정밀 GPS 맵 매칭 · 안경 지도 미니멀 재정리 (versionCode 29, 2026-12-18)

**사용자 요청**: "안내가 너무 많아. 방향전환 필요시만 - 방향전환 전, 시점안내" · "고속도로 구분" · "gps 일반내비앱처럼 정확히 잡도록" · "차량화살표 내비안내방향과 일치시키고" · "좌회전시 등 방향전환시 좌회전입니다.로 수정" · "모든 안경내비 건물표시 평이 좋은 것 벤치마킹해서 단순하면서 눈이 어지럽지 않게 — 꼭 건물 모두를 현출하려 하지 말고"

### 🔊 방향전환 2단계 음성 안내 (`StepVoiceTracker.kt` 재작성)

- v2.24~v2.26 은 회전 하나에 다섯 번(`약 1.2킬로미터 앞` → `약 500미터 앞` → `300미터 앞` → `100미터 앞` → `잠시 후`) 읽었고 곧은 길에서도 `직진입니다`를 읽어 시끄러웠습니다.
- v2.27 부터는 **방향전환(좌·우회전·유턴·분기·합류·IC/JC 진출·회전교차로)이 있는 스텝에서만, 딱 두 번** 읽습니다.
  - 직진·계속직진·차선 유지(keep)·출발·도착은 **무음**. 출발 `길안내를 시작합니다.`·도착 `목적지에 도착하였습니다. 안내를 종료합니다.`는 `GuidanceVoice` 가 그대로 읽습니다.
  - **사전 안내**: 일반도로 약 300m 전 → `약 300미터 앞 좌회전입니다.` / 고속도로 약 500m 전 / 고속도로 분기(IC·JC·진출) 약 **1km** 전.
  - **시점 안내**: 일반도로 50m 안 / 고속도로 150m 안 → 거리 없이 동작만: **`좌회전입니다.` `우회전입니다.` `유턴입니다.` `오른쪽 방향입니다.`**
  - 같은 스텝에서 같은 단계는 1회, 시점 안내를 읽으면 사전 안내를 되돌아 읽지 않고, 리라우팅 때 초기화합니다.
- 시뮬레이션: 3km 궤적에서 회전 2곳이 각 2회(총 4문장) — 직진 3km 동안 음성 0건.

### 🛣️ 고속도로 구분 (`RoadClass.kt` 신규, `TmapClient`·`OsrmClient`·`HudStreamingService`·안경 `HudRenderPolicy`·`HudView`)

- **`RoadClass` / `HighwayClassifier`** — TMAP LineString `roadType`(`고속도로`·`도시고속도로`·`자동차전용도로`)·도로명(`경부고속도로`, 자동차전용 간선 `강변북로` 등)·안내문구(`고속도로 진입/출구 — 판교IC`)로 **고속도로 / 일반도로** 판별. 램프·터널처럼 도로명이 비는 스텝은 최대 3스텝 전 값을 이어받아 배지가 깜빡이지 않게 합니다.
- **표시**: 안경 HUD 상단에 `고속도로`(도로명 있으면 `고속도로 경부`) 테두리 배지, 상태줄 제한속도는 고속도로에서 밝게. 폰 화면에도 `고속도로 · 경부고속도로` 배지를 1초 갱신으로 띄웁니다(일반도로에서는 숨김). 프로토콜 `StateMessage.roadClass/roadName`(`rdCls`/`rdNm`, 일반도로는 생략 — 구버전 호환).
- **음성 안내 거리**: 고속도로는 사전 500m/시점 150m, IC·JC 분기는 사전 1km. **제한속도 보정** — 고속도로에서 80km/h 미만으로 읽힌 값(옆 골목·램프 오인)은 버리고 기본 100km/h 를 씁니다.
- **교차로 집중 확대 완화**: 고속도로 IC/JC 분기는 기존 5배(타일 2단계 × 1.25배) 대신 **2배(타일 1단계)** 로만 확대 — 고속에서 분기 방향이 오히려 잘 보입니다.
- 신규 `RoadClassTest` 11개.

### 📡 정밀 GPS & 경로선 맵 매칭 (`GpsMapMatcher.kt` 신규, `HudStreamingService`·`NavigationManager`)

- **위치 수신 강화**: `PRIORITY_HIGH_ACCURACY` 800ms 간격(`minUpdateInterval` 400ms·`maxUpdateDelay` 1.6s)·**`minUpdateDistanceMeters = 0`**, `LocationManager.GPS_PROVIDER` 도 800ms. 일반 내비 앱과 같은 고정밀 갱신.
- **Snap-to-Route**: 15~30m GPS 오차를 **진행 중인 앞쪽 구간(600m 창)** 의 경로선 위 가장 가까운 점으로 스냅 — 화면 위치·남은 거리·회전 거리가 일반 내비처럼 매끄럽게 잡힙니다(시뮬레이션 최대 오차 3m 미만). 평행 도로 오스냅은 뒤로 50m 이상 후퇴하는 후보에 벌점을 줘 막습니다.
- **거리는 경로를 따라** — 회전 지점까지 남은 거리를 경로 누적거리로 재어 1초마다 튀지 않고, 음성 안내 거리·화면·교차로 지도가 같은 값을 씁니다.
- **튀는 좌표·방위 필터**: `accuracy > 35m` fix 버림(직전 표시 유지), 1초 55m(200km/h) 초과 점프 버림, 정차(0~1.2m/s) 중 12m+ 흔들림 버림. **정차 중 방위 고정** — GPS 방위 노이즈를 무시하고 경로 접선(또는 직전 방위)을 유지해 지도·화살표가 빙빙 돌지 않습니다. 방위가 120° 이상 어긋나는 유턴 직후에는 진행 방위를 우선합니다.
- **이탈 판정**: 스냅 후 옆거리 **50m** 초과일 때만 재탐색(기존 80m 원시거리·15초 쿨다운 유지) — GPS 오차만으로 재탐색하지 않습니다.
- 신규 `GpsMatcherTest` 11개·`DrivingSimulationV227Test` 6개(고속도로→일반도로 궤적 3km, 오차 15~30m 주입).

### ➡️ 차량 화살표 = 내비 안내 방향 (`HudRenderPolicy.playerArrowAngleDeg` 재작성)

- 폰이 보내는 방위를 **맵 매칭 경로 접선 방위**로 바꿔 보내므로 heading-up 지도에서 직진 중 화살표는 항상 **정면 0°**(경로선 위) — 미세 흔들림은 3° 미만에서 0으로 정리.
- 회전 구간에서는 **안내 아이콘의 방향 표기(좌/우)의 부호를 우선**해 화살표가 좌회전이면 왼쪽, 우회전이면 오른쪽으로 꺾입니다 — 경로 기하가 어긋나도(유턴 직후 등) 아이콘과 반대로 꺾이지 않습니다. 거리별 꺾임(150m 밖 0° → 0m 최대 ±50°)은 v2.26 그대로.
- `HudV227Test` 13개(heading-up 5방위 직진 0°, 좌/우 부호 일치, 어긋남 시 안내 방향 채택, 정차 흔들림 없음 등).

### 👓 안경 지도 미니멀 재정리 (`OutlineFilter.kt`·`HudView.kt`)

- 해외·국내 평이 좋은 안경 내비 HUD(Rokid·Even Realities·Vuzix 등의 미니멀 와이어프레임 방식)를 벤치마킹해 **배경은 은은하게, 경로·화살표·다음 회전만 고대비**로 정리했습니다.
  - 도보 건물 윤곽선 밝기 190~255 → **110~165**(저대비), 도로 단선 235 → **간선 132 / 골목·보조 62**의 2단 톤 — 경로선(#00FF66)이 확실히 앞에 옵니다.
  - **건물을 모두 그리지 않습니다**: 윤곽선 덩어리 중 잔건물(24px 미만)은 지우고 **최대 10개**까지만, 주요 지점 이름표도 5 → **4곳**. 주행 모드는 건물 0개는 그대로고 골목 잔도로도 제외합니다.
  - 상단 안내 띠 아래 `고속도로` 배지는 상단 띠(30%) 안 왼쪽에 고정 — 남은 거리 글자·정중앙 보호 구간·경고 밴드·하단 안내와 겹치지 않음을 테스트로 검증했습니다.
- 예상화면: `screenshots/preview_glasses_v2_27.png`(일반도로 좌회전 · 고속도로 직진 배지 · IC 분기 3장, `tools/hud_preview_v227.py`).

### 검증
- `:phone:testDebugUnitTest` · `:glasses:testDebugUnitTest` · `:shared:testDebugUnitTest` **전수 통과(292개, 실패 0)** — 기존 v2.24 다섯 구간 안내 테스트는 2단계 규칙에 맞게 갱신(`StepVoiceTrackerTest` 13 · `StepVoiceSimulationTest` 7 · `NavigationDemoTest` 갱신).
- **실기기 확인 필요**: ① 실제 주행에서 사전/시점 안내 간격(고속도로 500m/150m) 체감 ② 안경 배지·폰 배지가 실제 경부고속도로 등에서 TMAP `roadType`로 정확히 켜지는지 ③ 스냅 후 지도·화살표가 실제 차선 위치와 맞는지 ④ 건물 솎아 내기 후 도보 지도 가독성. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.

## v2.26 — 자차 화살표 회전 · 목적지 기반 가상 테스트 · 부드러운 과속 경고음 (versionCode 28, 2026-12-17)

**사용자 요청**: "내비 차모양 대신하는 화살표모양도 길안내 좌,우회전에 맞게 모양도 회전해야지. 그리고 가상테스트도 목적지 검색한곳 내비안내 옆에다 버튼만들어 옮겨죠. 가상테스트도 목적지 정해서 할수 있게해줘" · "과속경고음도 기존 티맵, 네이버내비등처럼 부드럽게 또렷하게"

### 🧭 자차 화살표가 좌·우회전에 맞춰 회전 (`HudRenderPolicy.kt`, `HudView.kt`)

- 안경 HUD의 자차 화살표가 **늘 위(0°) 고정**이던 것을, **진행 방향과 다음에 빠져나가는 길**을 함께 반영해 회전하도록 바꿨습니다.
  - 순수 각도 계산 `HudRenderPolicy.playerArrowAngleDeg(mapBearingDeg, travelHeadingDeg, turnExitHeadingDeg, distToTurnM, focused, turning)` — 지도가 돌아간 방위를 되돌린 진행 방향(경로 접선)에 **회전 방향 성분**을 더합니다.
  - `routeTangentHeadingDeg` — 내 위치가 속한 경로 구간의 접선 방위(경로선이 없으면 GPS 방위).
  - `turnExitHeadingDeg` — 회전 지점을 지나 **나가는 구간**의 방위(좌회전이면 왼쪽, 우회전이면 오른쪽).
  - `turnSwingWeight` — 회전 **150m 밖에서는 꺾지 않고**, 가까워질수록 smoothstep 으로 커져 **0m에서 최대 ±50°**(유턴 180°도 읽히게 제한). 교차로 집중 모드에서는 거리와 무관하게 회전 방향.
  - `HudView.drawPlayerArrow(canvas, x, y, angleDeg)` 가 `canvas.rotate(angleDeg, x, y)` 로 실제 회전(집중 모드·일반 주행·도보 모두).
- 신규 `HudV226Test` **15개** — 좌회전 음수/우회전 양수, 거리별 꺾임 증가, 150m 밖 0°, 지도 회전 반영, 집중 모드, 직진 시 꺾지 않음, 유턴 제한, 경로선에서 진행/회전후 방향 추출.

### 🧪 가상 테스트 버튼을 길안내 옆으로 + 목적지 기반 가상 주행 (`activity_main.xml`, `MainActivity.kt`, `NavigationDemoPlayer.kt`, `HudStreamingService.kt`)

- 하단에 따로 있던 **`🧪 내비안내 테스트`** 버튼을 없애고, 목적지 카드의 **`[길안내 시작]` 바로 옆**에 **`[🧪 가상 테스트]`** 를 나란히 두었습니다(같은 줄에 `[저장]`). 실행 중에는 **`[■ 테스트 중지]`**, 목적지를 고르지 않으면 **`[🧪 샘플 체험]`**.
- **목적지를 검색해 고른 뒤** 누르면 그 목적지까지 **실제로 경로를 계산해**(차량·대중교통·도보 모두, 대중교통은 선택한 후보 경로 우선) **그 경로를 그대로 가상 주행**합니다.
  - `NavigationDemoPlayer.fromRoute(route, mode, …)` — 실제 폴리라인(`waypoints`)과 스텝(`steps`)을 **30초 압축 타임라인**(25~35초, 도착 4초 포함)으로. 실제 **좌·우회전·방면·랜드마크·정류장/노선/하차 정거장**을 그대로 쓰고, 거리는 실스텝 비율, 구간 최소 700ms, 스텝이 24개를 넘으면 가장 짧은 이웃 구간을 합쳐 읽을 수 있게 합니다.
  - 가상 위치는 **경로선을 따라** 이동하고(`positionAt`), 안경에는 **진행 방위**(`headingAt`)를 보내 지도가 실제 주행처럼 돌아가며 화살표가 그 위에서 좌·우로 꺾입니다. `turnPointAt(t)` 로 이미 지나온 교차로 대신 **다음 회전**을 보냅니다.
  - **실제 위험 요소**: 폰이 내장 **경찰청 무인교통단속카메라·전국어린이보호구역 표준데이터 DB**에서 경로 주변(약 60m 간격 표본)을 뽑아 `RouteHazard`(경로 거리 환산)로 넘깁니다 → 제한속도, 전방 카메라 거리(1~500m), 어린이보호구역 30km/h·구역 이름, 카메라 앞 구간에서 **제한속도+8km/h 과속 체험**(경고음 1회).
  - 경로를 못 구하면(키 없음·네트워크 오류) **기존 기본 샘플 시나리오로 폴백**합니다.
- `NavigationDemoTest` **8개 추가** — 차량 실제 경로(타임라인·좌우회전 순서·시작/도착 음성·거리 감소), 웨이포인트 보간(중간 위치가 경로선 위, 도착 시 끝점), 카메라·보호구역 반영, 도보 속도·안내, 대중교통 노선·정거장, 긴 경로 24구간 압축, 빈 스텝 경로.

### 🔔 과속 경고음을 티맵·네이버 스타일의 부드러운 차임으로 (`WarningChimeSynth.kt`)

- 2kHz 부근까지 올라가던 날카로운 3연음(`E6→G6→B6`, 70ms·6ms 선형 페이드)을 **맑은 종소리 음역**으로 다듬었습니다.
  - **과속 경고**: `A5(880Hz) → C#6(1109Hz) → E6(1318Hz)` 3연음 상승 `"띠-리-링~"` (95/95/150ms, 간격 45ms).
  - **과속 주의**: `G5(784Hz) → D6(1175Hz)` 2연음 `"띠-링!"` (110/190ms).
  - **부드러운 엔벨로프**: 음마다 **12ms 코사인 어택** + **30ms 코사인 여운** + 완만한 지속 감쇠(종소리 느낌) → 시작·끝이 0이라 "틱" 잡음 없음.
  - **2배음 15%**: 작은 오픈이어 스피커에서도 기본음이 또렷하게 들리도록 배음을 더하고, 파형 실제 최대치로 정규화해 **피크 0.58 = −4.7dBFS, 클리핑 0**.
- `WarningChimeSynthTest` **7개** — 새 주파수(A5·C#6·E6 / G5·D6, 2kHz 없음), 430ms·350ms 길이, −4~−5.5dBFS·클리핑 0, 코사인 어택·여운(시작·끝 0, 여운 전 소리 살아 있음), 엔벨로프 모양, 2배음.

### 검증

- 전체 단위 테스트 **245개 통과(실패 0)**: `:shared:` 18 · `:phone:` 162 · `:glasses:` 65 (신규 23개: `HudV226Test` 15 + `NavigationDemoTest` 8, `WarningChimeSynthTest` 는 기존 6개를 새 기준 7개로 교체).
- release APK 2종 빌드·서명(debug 키), `aapt2` badging 폰·안경 모두 `versionCode='28' versionName='2.26'`, apksigner 인증서 SHA-256 `e1044484…`(이전 릴리스와 동일 키).
- sha256 — phone `394652825696bbb072158f831d33432e4fefad1e8b39a304da6041da91f5f8d3` (16,444,842 bytes) / glasses `33c980122f824f04b0246bf6effd842c581b270d51330848e31e1bfd50d7f7de` (6,469,803 bytes). 릴리스 `apk-latest` 에서 다시 내려받아 `sha256sum -c` 로 확인했습니다.
- **실기기 확인 필요**: ① 폰에서 목적지를 고른 뒤 `[🧪 가상 테스트]` 가 `[길안내 시작]` 옆에 있고, 누르면 그 목적지 경로로 재생되는지 ② 안경 화살표가 좌·우회전에서 실제로 꺾이는지 ③ 새 과속 경고음이 안경 스피커에서 부드럽고 또렷한지. 작업 환경에는 폰·안경 실기기가 없어 실제 화면·소리는 직접 확인하지 못했습니다.

## v2.25 — 내비안내 테스트(가상 체험)·HUD 하단 경고 밴드·안경 1터치 음성 명령 (versionCode 27, 2026-12-17)

**사용자 요청**: "내비안내 테스트 버튼을 만들어서 실사용전 체험하게 만들어져. 어린이보호구역 등 경고 현출은 다른글과 겹치지않게 Hud 하단에서 내비안내시 그위에 경고 현출로 바꿔죠." · "차량/대중교통/도보 모두 가상실행 가능하게" · "그리고 내비실행시 안경한번 터치후에 음성명령(안내취소, 내비취소 등)하면 실행되게도 해줘"

### 🧪 내비안내 테스트 — 실사용 전 가상 체험 (`NavigationDemoPlayer.kt` 신규, `HudStreamingService.kt`, `MainActivity.kt`, `activity_main.xml`)

- 폰 내비 카드 아래에 **`🧪 내비안내 테스트 (현재 이동 수단으로 가상 실행)`** 버튼을 넣었습니다. 실행 중에는 같은 버튼이 **`■ 테스트 중지`** 로 바뀌고, 누르면 즉시 멈춥니다(중지 시 `길안내를 마칩니다.`).
- 버튼을 누르면 **현재 폰에서 고른 이동 수단**(차량 / 대중교통 / 도보)의 시나리오가 **실제 GPS 이동 없이** 실제 안내와 똑같은 흐름으로 재생됩니다. 실제 길안내 중에 누르면 안내를 먼저 중지하라고 알려 줍니다(진행 중인 안내를 임의로 끊지 않음).
- 시나리오는 안드로이드에 의존하지 않는 **순수 시퀀스 엔진**([`NavigationDemoPlayer`](phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt))이 만들고, 서비스가 **250ms 마다** 안경 `State`/`Step`/`Route`/`StepsList` 메시지와 폰 화면·음성을 갱신합니다. 안경이 연결돼 있으면 **안경 HUD에서도 동시에** 같은 흐름이 보이고, 연결이 없어도 폰 화면·음성·경고음은 그대로 동작합니다.
- 공통: 시작 `길안내를 시작합니다.` → … → 도착 `목적지에 도착하였습니다.` → **정확히 4초 뒤** `안내를 종료합니다.` 와 함께 자동 종료(실제 v2.24 도착 처리와 같은 4초).

  | 모드 | 길이 | 흐름 |
  | --- | --- | --- |
  | 🚗 차량 | 25초 | 시작(제한 50km/h) → 우회전 접근 **450m → 300m → 120m → 40m** (`약 500미터 앞…` → `300미터 앞…` → `100미터 앞…` → `잠시 후…`) → **150m 안에서 안경 교차로 집중 지도(5배) 자동 전환** → 어린이보호구역 30km/h + 전방 단속카메라 → 일시적 **38km/h 과속 경고음 `삐-비-빅!`** → 도착 |
  | 🚌 대중교통 | 24초 | 시작 → 정류장까지 도보 120m → `72번 버스에 탑승하세요. 하차까지 5정거장입니다.` → **5·4·3·2·1정거장 카운트다운** + `다음 정류장에서 내리세요.` → 하차 후 목적지까지 도보 150m → 도착 |
  | 🚶 도보 | 22초 | 시작(도보 확대 지도) → `직진 120미터 후 스타벅스 앞에서 우회전입니다` → `45미터 앞 우회전입니다` → `지금 우회전하세요` → `직진 70미터 더 가세요` → `40미터 앞이 목적지입니다` → 도착 |

- 가상 위치도 경로선을 따라 실제로 움직입니다(`positionAt`) — 안경 지도 화살표·폰 지도 중심이 진행에 맞춰 이동합니다. 가상 체험 중에는 실제 GPS 갱신과 5초 상태 재전송을 멈춰 체험 값이 실제 값으로 덮이지 않습니다.

### 🟩 안경 HUD 경고를 하단 내비 안내 **바로 위** 한 줄 밴드로 (`HudRenderPolicy.kt`, `HudView.kt`)

- 상단(y=74)의 **과속 배지**와 하단 왼쪽의 **어린이보호구역 배너**, 지시 영역에 섞여 있던 **단속카메라·구간단속 줄**을 하나로 모아 **하단 내비 안내(차량 회전 화살표 박스 / 도보 화살표 상자) 바로 위 전용 밴드**에 그립니다.
  - 자리 계산은 순수 함수: `bottomNavHeight` → `bottomNavRect` → `warningBandRect`(`bottomNavTop - gap - height`), 상단 띠 `topBandRect`, 정중앙 보호 구간 `centerFreeRect`.
  - **여러 경고가 겹쳐도 한 줄만** — 우선순위 `과속 → 보호구역 안 → 구간단속 → 보호구역 진입 전 → 전방 단속카메라`. 과속·보호구역 안은 깜빡이는 반전 상자, 나머지는 테두리 상자.
  - 하단 알림(알림·다음 단계) 영역은 밴드 높이만큼 비워 글자가 가리지 않습니다. 안전운전 모드(경로 없음)·코너·요약·미니 레이아웃은 기존처럼 해당 패널·지시 영역 줄로 표시합니다.
- **겹침 0건 단위 테스트** `HudWarningLayoutTest` — `480×640` · `640×480` · `480×480` × 도보/차량 × 화살표 유무 **12조합**에서 경고 밴드가 하단 내비·상단 띠·정중앙(30~70%)과 교차하지 않고 화면을 벗어나지 않음을 검증.

### 🎙 안경 한 번 터치 → 바로 음성 명령 (`HudActivity.kt`, `VoiceNavigator.kt`, `VoiceCommands` 신규)

- 내비 중(가상 체험 포함) **안경을 한 번 터치하면 곧바로 음성 명령을 듣습니다** — `안내취소 · 내비취소 · 재검색 · 새 목적지를 말씀하세요`. 예전에는 1터치가 메뉴를 열어 취소까지 두 번 터치해야 했습니다.
  - `경로 취소 · 카메라 제보 · 음성 명령` 메뉴는 **길게 누르기**로 옮겼습니다(경로 없을 때 길게 = 레이아웃 전환은 그대로).
- 명령 인식은 `VoiceCommands` 순수 규칙으로 모았습니다 — **띄어쓰기 유무와 상관없이** `안내취소` · `안내 취소` · `내비취소` · `내비 취소` · `내비게이션 취소` · `길안내 취소` · `길안내 종료` · `안내 종료` · `안내 중지` · `내비 종료` · `내비 중지` · `경로 취소` · `그만` 을 모두 같은 "안내 종료"로 처리합니다.
- **가상 체험 중에도 같은 명령으로 즉시 중단**됩니다(서비스가 체험을 안내 중으로 보고 `stopNavigationDemo` 로 연결).
- 단위 테스트 `VoiceNavigatorTest` 6개 — 위 표현 전체, 군더더기가 붙은 발화, 목적지 이름 오인 방지, 재검색과 구분.

### 검증

- 전체 단위 테스트 **222개 통과(실패 0)**: `:shared:` 18 · `:phone:` 154 · `:glasses:` 50
  - 신규 29개: `NavigationDemoTest` 13 · `VoiceNavigatorTest` 6 · `HudWarningLayoutTest` 10
- release APK 2종 빌드·서명(debug 키), `aapt2` badging `versionCode='27' versionName='2.25'`, apksigner 인증서 SHA-256 `e1044484…`(이전 릴리스와 동일 키).
- sha256 — phone `c273752e349431dde5965f2a3d67aef390418aef0e0c0253ff65700c74954b3a` (16,412,074 bytes) / glasses `32693408166ca5174479b17d333f9520cd3424215b2ab0cce87379b434f10190` (6,465,707 bytes). 릴리스 `apk-latest` 에서 다시 내려받아 `sha256sum -c` 로 확인했습니다.

## v2.24 — 티맵식 음성 안내·제한속도·과속 경고음·교차로 지도·도착 종료 (versionCode 26, 2026-12-17)

**사용자 피드백**: "내비앱 티맵이나 네이버내비처럼 음성 길안내해야지. 그리고 제한속도 틀리잖아. 제한속도 지도정보 다시확인하고 과속경고음 티맵처럼 바꿔죠" · "교차로 좌,우회전등시 지도는 교차로만 표시하거 수정" · "도착시 내비안내종료하구" · "도착시 목적지에 도착하였습니다. 안내를 종료합니다. 음성안내해죠."

### 🗣 단계별 음성 길안내 (`StepVoiceTracker.kt` 신규, `GuidanceTurnTracker.kt` 신규, `NavigationManager.kt`, `BluetoothAudioRouter.kt`, `MainActivity.kt`)

- **거리 구간마다 5회 안내** — 다음 회전(교차로)까지 남은 거리로 구간을 나눠 **각 구간에서 한 번씩** 읽습니다.

  | 구간 | 남은 거리 | 문장 |
  | --- | --- | --- |
  | 미리 | 800m 초과(새 스텝 진입 때 1회) | `약 1.2킬로미터 앞, 만수사거리 방면 우회전입니다.` |
  | 500m | 350m 초과 ~ 550m 이하 | `약 500미터 앞, …` |
  | 300m | 180m 초과 ~ 350m 이하 | `300미터 앞, …` |
  | 100m | 60m 초과 ~ 180m 이하 | `100미터 앞, …` |
  | 임박 | 60m 이하 | `잠시 후, …` |

- **문장 순서 수정** — 기존 `speak()`는 `"우회전, 1.2킬로미터 후"`처럼 거리를 뒤에 붙이고 `instruction == lastSpokenInstruction`으로 **한 스텝에 한 번만** 막았습니다. v2.24는 거리 → 방면 → 회전 순서의 완성 문장을 만들어 읽고(`speakDrivingAnnouncement`), 중복 방지는 `StepVoiceTracker`가 스텝·구간 단위로 합니다.
- **연속 같은 안내문구도 각각 안내** — 스텝 번호가 바뀌면 발화 이력을 지우므로 `우회전 — 만수사거리`가 두 번 이어져도 두 번 읽습니다. 더 가까운 구간을 읽으면 먼 구간은 지난 것으로 표시해 GPS 흔들림으로 거리가 늘어나도 되돌아 읽지 않습니다.
- **회전 지점 유지** — 내비게이션은 회전 **150m 전**에 다음 스텝으로 넘어갑니다. 그대로 두면 100m·임박 안내가 사라지므로, `GuidanceTurnTracker`가 넘어온 회전점을 **지날 때까지** 계속 가리키고(최소 거리 +20m 여유) 지나간 뒤에만 다음 교차로로 넘어갑니다. 화면 거리(`distToNextStep`)도 같은 지점을 써서 음성·HUD가 일치합니다.
- **랜드마크 포함** — 회전 지점 대표 건물·상점(미리 받아 둔 캐시)이 있으면 `300미터 앞, 파리바게뜨 방면 우회전입니다`처럼 붙입니다. 안내문구가 없으면 방향 표기(`right`→`우회전`)로 문장을 만듭니다.
- **기본 켜짐** — 폰 설정 `음성 안내(TTS)` 기본값을 **켜짐**으로 바꿔(사용자가 끄지 않은 경우) 내비 시작부터 음성 안내가 나옵니다.

### 🚦 제한속도 정확도 (`SpeedLimitResolver.kt` 신규, `OverpassSpeedLimitClient.kt`, `TmapClient.kt`, `HudStreamingService.kt`)

- **원인** — TMAP `nearToRoad`(가까운 도로 찾기) 값을 **반경 300m 동안 무조건 최우선**으로 고정 캐시해, 옆 골목(30)·고가·램프(80) 링크가 잡히면 그 값이 법정 제한속도로 표시됐습니다.
- **우선순위 재정립** (`SpeedLimitResolver`): ① 어린이보호구역 30 ② 구간단속 중 구간 제한 ③ **진행 방향 전방 300m 이내 경찰청 단속카메라 제한속도**(실제 단속 기준) ④ OSM Overpass `maxspeed` ⑤ TMAP `nearToRoad`.
- **OSM 진행 방위 가중치** — `getCachedSpeedLimit(lat, lng, headingDeg)`로 현재 진행 방위를 넘겨, 도로 선분 방위와 **35° 이내로 나란한** 도로에 가중치를 주고 크게 꺾인 도로(교차로 옆 골목)는 45m 페널티로 뒤로 밉니다. 캐시에는 고른 값이 아니라 **후보 목록**을 담아 회전해도 다시 조회하지 않고 그 자리에서 다시 고릅니다.
- **TMAP 보정** — 조회 반경 `100m → 40m`, 캐시 유효 반경 `300m → 80m`, **45° 이상 회전 시 즉시 무효화**. `roadCategory`(0 고속국도, 1 도시고속화도로, 2 국도, 3~4 지방도, 5~7 주요도로, 8 기타, 9·12 이면도로, 11 단지내) 별 상식 범위를 벗어난 값(고속국도인데 60 이하, 주요도로인데 30 이하 등)은 버리고 **등급 표준 제한속도**(고속국도 100, 도시고속화 80, 국도 60, 지방도 50, 주요도로 50, 기타 40, 이면도로 30, 단지내 20)를 씁니다.
- OSM 값이 있고 TMAP 과 20km/h 이상 어긋나면 OSM(진행 방위 일치)을 채택합니다.

### 🔔 티맵식 과속 경고음 (`WarningChimeSynth.kt` 신규, `TmapWarningChime.kt` 신규, `HudStreamingService.kt`)

- **과속 카메라 접근 + 과속 중** — `ToneGenerator.TONE_PROP_BEEP2` 단조 벨을 **AudioTrack PCM 합성**으로 바꿔 티맵처럼 또렷한 **3연속 상승 차임 `"삐-비-빅!"`**(E6 1318Hz → G6 1568Hz → B6 1976Hz, 각 70ms·45ms 간격)을 2초 간격으로 울립니다.
- **일반 과속 주의 1회** — 2음 `"띠-링!"`(C6 1046Hz → G6 1568Hz).
- 모든 음에 6ms 페이드 인/아웃(시작·끝 0)으로 "틱" 잡음을 없애고, 진폭 0.55(−5dBFS)로 클리핑이 없습니다. AudioTrack 생성·재생이 실패하면 기존 ToneGenerator 두 번 울리기로 자동 대체합니다.

### 🗺 교차로 집중 지도 (`HudRenderPolicy.kt`, `HudView.kt`, 폰 `StateMessage.turnLat/turnLng`)

- 좌·우회전·유턴·분기·램프·회전교차로가 **150m 안**으로 들어오면 안경 지도가 **교차로 집중 모드**로 바뀝니다(유지 190m 히스테리시스). 차량 기본 줌 16 → **18단계 + 캔버스 1.25배 = 5배 확대**로 교차로 주변 100~120m만 화면에 남습니다.
- 지도 중심을 **플레이어와 교차로의 중간**으로 옮겨 교차로가 화면 가운데, 내 위치 화살표도 화면 안에 남습니다. 교차로 자리에는 채우지 않은 고리 표식을 그립니다.
- **경로선은 교차로 반경 130m 안만** 이어 그립니다 — 교차로로 들어가는 진입 구간과 회전해 나가는 구간만 선명하게 남고, 먼 경로선·주요 지점 이름표·주유소 가격 라벨은 생략됩니다.
- 회전을 지나 직진 구간으로 넘어가면 원래 주행 지도(축척·표시)로 자동 복귀합니다. 교차로 좌표는 폰이 `turnLat`/`turnLng`로 보냅니다.

### 🏁 도착 시 안내 자동 종료 (`ArrivalGuidePolicy.kt` 신규, `NavigationManager.kt`, `HudStreamingService.kt`, `MainActivity.kt`, 안경 `HudView`)

- 목적지에 도착하면 **`"목적지에 도착하였습니다."` + `"안내를 종료합니다."`** 를 한 번씩, 순서대로 읽습니다(도착 안내를 끊지 않도록 종료 문장은 큐에 이어 붙임). 사용자가 직접 중지·취소한 경우에는 기존 **`"길안내를 마칩니다."`** 를 유지합니다.
- 약 **4초 뒤**(두 문장을 읽을 시간) 자동으로 내비를 끝냅니다 — 안경에는 빈 스텝·빈 경로·빈 요약을 보내 주행 카드와 교차로 지도를 정리하고 **`경로 안내를 종료했습니다`** 를 3초 표시, 폰은 안내 패널·지도 갱신·거리 추적을 멈추고 버튼 상태로 돌아갑니다.
- 도착 이벤트가 중복돼도 한 번만 계획하고, 정리 전에 새 안내를 시작하면(세션 번호 변경) 정리를 취소해 새 안내를 지우지 않습니다. 도착으로 끝난 경우에는 대중교통 경로 목록을 다시 띄우지 않습니다.

### 검증

- `:shared:` 18 · `:phone:` 135 · `:glasses:` 40 = **193개 테스트 전부 통과(실패 0)**. 신규 54개:
  - `StepVoiceTrackerTest` 12(구간별 1회·경계값 60/180/350/550/800m·스텝 전환 시 동일 안내문구 재발화·리라우팅 초기화·가까운 구간 우선·랜드마크 방면·도착·출발 제외·거리 문구)
  - `StepVoiceSimulationTest` 6(60km/h 가상 주행 3km — 교차로 3곳 × 5구간 15회 순서 검증, 회전 지점 유지·통과 후 전환, 제한속도 전환 5단계·고속도로 이상치)
  - `SpeedLimitResolverTest` 12(보호구역·구간단속·전방 카메라·OSM 우선·TMAP 20km/h 차이·이상치 배제·등급 표준값·전방 카메라 방위/옆 도로)
  - `WarningChimeSynthTest` 7(3연음 300ms·2음·상승 주파수·피크·클리핑 0·페이드 시작/끝 0)
  - `ArrivalGuidePolicyTest` 6(도착·종료 1회 계획, 4초 뒤 1회 정리, 중복 도착 무시, 새 안내 시 취소, 이전 세션 무시, 재여정)
  - `GuidanceVoiceTest` +3(도착 문구 `목적지에 도착하였습니다.`·`안내를 종료합니다.`, 도착/수동 중지 문장 구분)
  - `HudV224Test` 10(집중 모드 150m 진입·190m 해제·직진/출발/도착/좌표 없음 제외, 줌 16→18·5배 확대, 경로선 130m 반경, 중심=중간, 화면 480×640·640×480·480×480 겹침 0건)
- release APK 2종 BUILD SUCCESSFUL — aapt2 badging 폰·안경 모두 `versionCode='26' versionName='2.24'`, apksigner 인증서 지문 동일(debug 키 `e1044484…`).
- 폰 dex 문자열 확인: `목적지에 도착하였습니다.`·`안내를 종료합니다.`·`길안내를 마칩니다.`·`StepVoiceTracker`·`GuidanceTurnTracker`·`SpeedLimitResolver`·`WarningChimeSynth`·`TmapWarningChime`·`ArrivalGuidePolicy`. 안경 dex: `경로 안내를 종료했습니다`·`shouldFocusIntersection`·`FOCUS_RADIUS_M`.
- sha256 — phone `656815030f2e1f73c2f2785f3979b5daa42395a690b4a8c4a7a41445dab7c67d` (16,362,922 bytes) / glasses `ec6187a22dde5597abc97d8e389bcd5dfe7291385d6fba97c9e212afc1704770` (6,457,515 bytes).
- **실기기 확인 필요**: 실제 주행에서 구간 안내 5회가 자연스럽게 들리는지(블루투스 지연), 제한속도가 도로 표지와 맞는지(특히 교차로·고가·램프), 교차로 집중 지도가 150m에서 부드럽게 켜지고 복귀하는지, 도착 두 문장이 겹치지 않고 4초 뒤 깔끔히 정리되는지는 폰·안경 실기기에서 확인해야 합니다.

---

## v2.23 — 길안내 시작·종료 음성 안내 (versionCode 25, 2026-12-17)

**사용자 요청**: "내비앱 내비 길안내 시작시 길안내시작합니다. 음성으로 길안내 마칩니다. 음성으로 안내해줘"

### 추가·변경

**① 시작 안내 — "길안내를 시작합니다."** (`phone/.../GuidanceVoice.kt` 신규, `NavigationManager.kt`, `HudStreamingService.kt`, `MainActivity.kt`)
- 경로 탐색이 성공해 **실제 안내가 시작되는 순간**(`applyRouteCalculationResult`가 경로·스텝을 확보한 뒤) TTS로 한 번 읽습니다. 차량·도보·대중교통, 폰에서 고른 경로·안경 음성 목적지·대중교통 후보 선택이 모두 이 지점을 지나므로 한 곳만 고쳤습니다.
- 경로 재계산(리라우팅)·경유지 추가·대중교통 후보 변경은 "시작"이 아니므로 다시 읽지 않습니다.
- 폰 설정 `음성 안내(TTS)`가 꺼져 있으면 읽지 않습니다(기존 다른 안내와 같은 조건).

**② 종료 안내 — "길안내를 마칩니다."** (`NavigationManager.stopNavigation(announce)`, 도착 판정, `HudStreamingService`, `VoiceNavigator`)
- **목적지 도착**: `목적지에 도착했습니다.` 를 읽은 뒤 이어서 읽습니다(`QUEUE_ADD`라 도착 안내를 끊지 않습니다).
- **폰 `중지`·안경 1터치 메뉴 `경로 취소`·음성 "종료/취소"**: 안내가 진행 중이었을 때만 한 번.
- **음성 "경로 취소"**: 두 TTS가 동시에 말하지 않도록 `VoiceNavigator`가 직접 이 문장을 읽습니다(`onCancelNavigation(announce = false)`). 기존 `경로 안내를 취소했습니다.` 문구를 대체합니다.
- **서비스 종료·안경 연결 해제**: 사용자가 안내를 끝낸 것이 아니므로 소리 없이 정리합니다(`announce = false`).

**③ 중복·미시작 가드** (`GuidanceVoice`)
- 시작/종료를 각각 한 번만 돌려주는 상태 기계. 안내 전 `stop()` → 무발화, 연속 두 번 `stop()` → 1회만, 도착 뒤 `중지` → 무발화, 리라우팅 → 시작 무발화.
- 도착 판정(GPS 콜백 스레드)과 중지 버튼(메인 스레드)이 함께 만지므로 `@Synchronized`·`@Volatile`로 보호했습니다.

**④ 음성 큐 보호** (`BluetoothAudioRouter`)
- 시작 안내 직후 경로 요약·첫 안내 문장이 `QUEUE_FLUSH`로 들어와 시작 문구가 곧바로 끊기던 문제를 막기 위해, 안내 음성을 읽는 동안에는 뒤따르는 문장을 `QUEUE_ADD`로 쌓아 순서대로 읽습니다(utterance 진행 콜백 + 1~2초 안전 만료).
- 그 순간 중복되는 **경로 요약 음성은 생략**해 첫 안내가 요약 뒤로 밀리지 않게 했습니다(요약 카드는 화면에 그대로).

### 오류 발견·수정 (v2.23 작업 중)
- 안내 시작 시점이 `onRouteCalculated` 한 곳이 아니어서(리라우팅·경유지 재계산도 같은 콜백을 씀) 상태 플래그 없이는 시작 문구가 반복될 수 있었습니다 → `GuidanceVoice`가 시작/종료를 한 번만 내보내도록 정리.
- 음성 "경로 취소"에서 서비스 종료 안내와 `VoiceNavigator`의 취소 안내가 겹쳐 두 목소리가 동시에 나던 문제 → 음성 경로에서는 `VoiceNavigator`만 읽도록 정리.
- 도착 안내 뒤 종료 안내를 `QUEUE_FLUSH`로 넣으면 "목적지에 도착했습니다."가 잘리던 문제 → 종료 안내는 큐에 이어 붙임.

### 검증
- `:shared:` 18 · `:phone:` 91 · `:glasses:` 30 = **139개 테스트 전부 통과(실패 0)** — 신규 16개: `GuidanceVoiceTest` 6(시작 1회·종료 1회·미시작 정지 침묵·재시작·reset·문구), `GuidanceVoiceSimulationTest` 10(주행 리라우팅, 도착 뒤 중지, 연속 중지, 안내 전 중지, 음성 종료 겹침 방지, 연결 해제, 차량·도보·대중교통, 도보 도착, 대중교통 후보 변경, 하루 3여정).
- release APK 2종 BUILD SUCCESSFUL, aapt2 badging 폰·안경 모두 `versionCode='25' versionName='2.23'`, apksigner 인증서 지문 동일(debug 키 `e1044484…`).
- 폰 dex에 `길안내를 시작합니다.`·`길안내를 마칩니다.`·`GuidanceVoice`·`speakGuidanceNotice` 포함 확인.
- sha256 — phone `c5072cab002d2e6eff9dc0eb160dcb04d628a0f479d93f5cac4f0f821b2b3254` (16,330,154 bytes), glasses `d1f0d6b31cc4c3393f7dcf5f66a1b62fe3c522adac8f95aa2cfb26baf757fd5f` (6,449,323 bytes).
- **실기기 확인 필요**: 실제 주행·도보에서 시작 문구가 첫 안내와 자연스럽게 이어지는지(안경 블루투스 스피커 지연), 도착 뒤 두 문장이 겹치지 않는지, 음성 "경로 취소"가 한 목소리로만 들리는지는 폰·안경 실기기에서 확인해야 합니다.

---

## v2.22 — 운전·글라스 14대 기능 업그레이드 (versionCode 24, 2026-12-17)

**사용자 요청**: 로키드 카페 `1.0.8`에 소개된 기능 14가지를 합법적·안정적으로 모두 넣어 달라 (구간단속 평균 속도, 어린이보호구역, 과속 허용 속도, 주유소 최저가·LPG·전기차, 지도 위 주유소 가격, 도착 전 주차장, 2시간 휴식 알림, 경유지 3곳, 이동식 카메라 제보, 안내 중 터치 메뉴, 화면 좌우 조정·배터리, 고속 자동 줌아웃, 음성 결과 10곳 스와이프, 음성 중 재터치 취소).

### 🚗 운전 안내

**① 구간단속 평균 속도** (`SectionSpeedTracker.kt` 신규, `HudStreamingService.kt`, `HudView.kt`)
- 경찰청 표준데이터의 구간단속 시점(`regltSctnLcSe`=1)을 지나면 구간을 열고, 시점 좌표에서 지금까지 이동한 거리 ÷ 경과 시간으로 **평균 속도**를 계산합니다(이동 30m·경과 5초 미만이면 계산 전 `-1`).
- 안경 상태줄·안내 영역·안전운전 패널의 구간단속 줄이 `! 구간단속 640m 남음 · 평균 72km/h · 제한 60km/h`로 바뀝니다(프로토콜 `secAvg`).
- 종점을 250m 넘게 지나거나 구간 길이 대비 너무 오래 걸리면(정체·우회) 추적을 끝냅니다. 이동 거리는 시점↔현재의 직선거리라 크게 휘는 구간에서는 실제보다 낮게 나올 수 있습니다(README 제한사항 참고).

**② 어린이보호구역 안내 (공식 표준데이터 내장)** (`KoreaSchoolZoneDb.kt` 신규, `SchoolZoneTracker.kt` 신규, `tools/build_kr_school_zone_db.py` 신규)
- 공공데이터포털 「전국어린이보호구역표준데이터」(경찰청·교육부·지방자치단체, 15012891, 이용허락범위 제한 없음, 수정일 2026-09-22) **14,613행**을 받아 좌표 병합 **12,400곳**을 앱에 내장했습니다(assets `kr_school_zones.bin.gz` 171KB, 시설종류·대상시설명 포함). 크롤링이 아니라 표준데이터 공개 파일 경로를 그대로 씁니다.
- 차량 안내 중 진행 방향 **300m 앞**에서 구역마다 한 번 경고(폰 TTS `300미터 앞 어린이보호구역, 서행하세요`)하고, 구역 반경(150m) 안으로 들어서면 `어린이보호구역입니다. 시속 30킬로미터 이하로 서행하세요`를 한 번 읽습니다.
- 안경에는 화면 **하단 왼쪽**에 `! 300m 앞 ○○초등학교 어린이보호구역` 테두리 상자, 구역 안에서는 깜빡이는 반전 상자로 표시합니다(정중앙·회전 화살표와 겹치지 않게 배치).
- 구역 안에서는 도로교통법상 제한속도인 **30km/h**를 제한속도로 씁니다(도로 API 값보다 우선 — 가장 엄한 값).

**③ 과속 경고 허용 속도** (`MainActivity.kt` `spinnerOverspeedTolerance`, `SettingsMessage.overspeedToleranceKmh`)
- 폰 설정에 `제한속도 그대로(+0)` / `+10` / `+15` / `+20 km/h` 선택을 추가했습니다(기본 **+10** — 선택지에 없는 옛 값 3이 저장돼 있으면 처음 열 때 +10으로 맞춰 화면과 실제 판정이 어긋나지 않게 합니다).
- 폰의 과속 판정·경고음·안경 과속 배지(`HudView.isOverspeed`)가 모두 이 값 하나를 따릅니다(안경은 `settings.ovsTol`로 받음).

**④ 주유소 최저가·LPG·전기차 충전소** (`FuelStationClient.kt` 신규, `KatecConverter.kt` 신규, 폰 설정 UI)
- 폰 설정에 **유종**(휘발유·경유·LPG·전기)과 **오피넷 인증키(선택)** 입력을 추가했습니다.
- 키가 있으면 오피넷 공식 「반경 내 주유소」 API(`aroundAll.do`, 한국석유공사)로 주변 5km **최저가 순** 목록을 받습니다. 오피넷은 기준 위치를 **KATEC(TM128) 좌표**로만 받아서, WGS84→KATEC 변환(`KatecConverter`, Bessel 1841·원점 38N/128E·0.9999·FE 400000·FN 600000 + Bessel↔WGS84 기준점 변환)을 넣었습니다. 변환값은 **조회 중심점**으로만 쓰고 지도에는 쓰지 않습니다.
- 오피넷 응답 좌표도 KATEC이라 지도에 바로 찍을 수 없습니다. 그래서 같은 이름의 TMAP POI(공식 API, WGS84)를 찾아 좌표를 빌립니다(`FuelStationNameMatcher` — 상표 표기·법인 표기·괄호·공백 정규화 + 2-gram 유사도, 0.6 이상).
- 키가 없거나 **전기차**면 TMAP 공식 POI 검색으로 주변 5km 주유소·LPG충전소·전기차 충전소를 찾습니다(가격 없음).
- 폰의 `⛽ 주변 주유소 최저가` 버튼(안내 화면 상단)에서 목록을 보고, 항목을 누르면 그 주유소로 안내를 시작합니다.

**⑤ 지도 위 주유소 가격** (`FuelPricesMessage`, `HudView.drawFuelPrices`, `FuelPriceLabels.kt` 신규)
- 폰이 주행 중 90초/500m 간격으로 주변 주유소 가격을 갱신해 안경에 보냅니다(최대 6곳).
- 안경 지도에 `1,589` 같은 가격 라벨이 붙고, **최저가는 `★1,589` + 밝은 반전 상자**로 강조합니다. 안경이 단색(녹색)이라 색 대신 반전·별표를 씁니다(컬러 지원 기기에서는 상자를 주황색으로 그리도록 코드에 자리 표시).
- 설정에서 `안경 지도에 주유소 가격 표시`를 끌 수 있습니다. 순수 경로선 HUD 모드에서는 지도 타일이 없으므로 가격 라벨도 그리지 않습니다.

**⑥ 도착 전 주차장** (`ArrivalParkingPlanner.kt` 신규, `HudStreamingService.updateRestAndParking`)
- 차량 안내 중 목적지 **500m 안**으로 들어오면 TMAP POI로 목적지 주변 주차장을 한 번 찾아, 목적지 400m 안에서 가장 가까운 곳을 고릅니다(목적지가 이미 주차장이면 건너뜀).
- 안경 알림 `🅿 ○○주차장 120m` + 폰 TTS `도착지 근처 주차장, ○○주차장, 120미터.`

**⑦ 2시간 연속 주행 휴식 알림** (`RestReminderPolicy.kt` 신규)
- 차량 안내를 시작한 뒤 **2시간**이 지나면 한 번, 그 뒤로는 **1시간마다** 알립니다. 15분 넘게 서 있으면 주행 세션을 끊습니다.
- 경로선이 있으면 **10~30km 앞 지점**을 골라 그 주변 휴게소를 찾아 `2시간째 운전 중입니다. 12km 앞 ○○휴게소`처럼 알리고, 없으면 `가까운 휴게소에서 쉬어 가세요`만 알립니다.

**⑧ 경유지 최대 3곳** (`NavigationManager.MaxWaypoints`, `TmapClient`/`OsrmClient`/`NaverDirectionsClient`/`GoogleDirectionsClient`)
- 폰 경로 카드에 `+ 경유지 추가 (최대 3곳)` 버튼과 경유지 칩(삭제)을 넣었습니다. 경유지를 넣거나 빼면 현재 위치에서 경로를 다시 계산해 안내를 이어 갑니다.
- 안경 음성 `경유지 ○○`(예: `경유지 인천터미널`) 명령으로도 추가됩니다(최대 3곳, 안내 중에만).
- 라우팅 엔진 4곳 모두 경유지를 지원합니다 — TMAP `passList`, OSRM 경유 좌표(`;`), 네이버 `waypoints`, Google `waypoints`. 대중교통·도보 경로에는 경유지를 싣지 않습니다.

**⑨ 이동식 카메라 제보(30일)** (`MobileCameraStore.kt` 신규)
- 안경 터치 메뉴의 `카메라 제보` 또는 폰 `📷 이동식 카메라 제보` 버튼으로 현재 위치를 저장합니다.
- 저장은 **이 기기 파일에만**(`mobile_camera_reports.json`) 하고 위도·경도·시각만 담습니다 — 개인정보·계정·기기 식별자는 저장하지 않으며 서버로 보내지 않습니다. 30일이 지나면 자동 만료되고 최대 300건까지 유지합니다.
- 주행 중 제보 지점 500m 안으로 들어오면 내장 카메라 DB와 **같은 방식**으로 전방 판정해 경고합니다(`전방 300미터 이동식 단속 카메라 제보가 있습니다`).

### 👓 글라스 UX

**⑩ 안내 중 터치 메뉴** (`TouchMenuState.kt` 신규, `HudView.drawTouchMenu`, `HudActivity`)
- 안내 중 안경을 한 번 터치하면 `경로 취소 / 카메라 제보 / 음성 명령` 메뉴가 뜹니다. 터치패드 **앞/뒤 스와이프**로 항목을 옮기고, 다시 터치하면 실행합니다(선택 항목은 반전 표시).
- 메뉴에 `음성 명령`이 들어 있어 기존 `탭 = 음성 명령`도 그대로 쓸 수 있습니다. 경로가 없을 때 한 번 터치는 예전처럼 음성 목적지 듣기, 두 번 터치는 종료, 길게 누르기는 레이아웃 전환입니다.

**⑪ 화면 좌우 위치 조정 · 안경 배터리** (`SettingsMessage.hudOffsetX`, `HudView.onDraw` translate, `GlassesStatusMessage`)
- 폰 설정의 `안경 화면 좌우 위치 조정` 슬라이더(-120~+120px)로 HUD 전체를 좌우로 밉니다(운전자 눈 위치 맞춤).
- 안경 상태줄에는 원래 `BAT:63%`가 있었고, 이번에 **20% 이하**가 되면 안경 스피커로 `안경 배터리가 17 프로입니다. 충전해 주세요`를 한 번 읽고(25% 이상 회복 시 재무장), 잔량을 폰에 30초마다 보고해 폰 상단 `연결됨: ○○ · 배터리 63%`로 보여 줍니다.

**⑫ 고속 주행 자동 줌아웃** (`SpeedZoomPolicy.kt` 신규)
- 차량 주행에서 60km/h 이상이면 지도 배율 0.82배, 80km/h 이상이면 0.68배로 넓게 보여 줍니다(올라갈 때 60/80, 내려올 때 55/75 히스테리시스). 교차로 자동 줌인(v2.20)과 곱해져 함께 동작합니다.

**⑬ 음성 검색 결과 10곳 · 스와이프 넘기기** (`VoiceCandidateList.kt` 신규, `VoiceNavigator`)
- TMAP POI 음성 검색 결과를 **10곳까지** 담고, 확인 단계에서 안경 HUD에 `3 / 10 · ○○ — 안내를 시작할까요?`처럼 보여 줍니다.
- 안경 터치패드 좌우 스와이프로 후보를 넘기고, 다시 터치하면 이동 수단을 바꾸고 길게 누르면 시작합니다.

**⑭ 음성 입력 중 글라스 재터치 취소** (`HudActivity.handleSingleTap`, `VoiceNavigator.cancel`)
- 음성을 듣는 중에 안경을 다시 터치하면 `hud_action voice_cancel`로 즉시 취소됩니다(읽던 안내 음성도 함께 멈춤).

### 검증
- `:shared:testDebugUnitTest` **18개 통과**(신규 `ProtocolV222Test` 7 — 새 state/settings/fuel/hud_action/배터리 왕복 + 구버전 메시지 하위 호환).
- `:phone:testDebugUnitTest` **75개 통과**(신규 `DrivingAssistTest` 26 · `KoreaSchoolZoneDbTest` 4 · `DrivingSimulationTest` 4). 주요 항목: 구간단속 평균 속도 계산·짧은 이동 미계산·종점 이탈, 어린이보호구역 300m 1회 경고/구역 안 진입 안내/뒤쪽 무시, 전방 판정 기하, 이동식 카메라 40m 중복·30일 만료·반경 조회, 2시간·1시간 휴식 정책, 경로선 10~30km 앞 지점 선택, 도착 전 주차장 트리거·최근접 선택, 음성 후보 10곳 순환, 오피넷 JSON 파싱·상호 매칭·병합, KATEC 왕복·오피넷 문서 예시 좌표 검증, KSZ1 파서(gzip/비압축/깨진 magic), **가상 GPS 150초 주행 시뮬레이션**(72km/h로 3km — 구간단속 평균 65~80km/h·종점 종료, 보호구역 경고 1회·진입 1회).
- `:glasses:testDebugUnitTest` **30개 통과**(신규 `HudV222Test` 8 — 고속 줌아웃 단계·히스테리시스, 터치 메뉴 열기/스와이프 순환/닫힘, 주유소 가격 라벨 천단위·최저가 별표·좌표 없는 항목 제외).
- `:phone:assembleRelease :glasses:assembleRelease` BUILD SUCCESSFUL — aapt2 badging 폰·안경 모두 `versionCode='24' versionName='2.22'`, apksigner 인증서 지문 동일(debug 키 `e1044484…`).
- APK 안 `assets/kr_school_zones.bin` 396,283바이트가 원본 `kr_school_zones.bin.gz`(171,024바이트)를 푼 것과 **바이트 일치** 확인.
- dex 문자열: 폰 `school_zones`·`opinet`·`camera_report`·`hud_action`·`overspeed_tolerance_kmh`·`passList`·`휴게소`·`도착 전 주차장`, 안경 `경로 취소`·`카메라 제보`·`voice_cancel`·`secAvg`·`szDist`·`hudOffsetX`·`배터리`.
- sha256 (release) phone `1c9b3426f7b346879a7ac0d90623ebe5e84b514a8359aefcaa8653452c8ee586` / glasses `ade36724e6b5794393a967544e5a21f3da03bce871442d942d6f5d21fda5457e`.
- **실기기 확인 필요**: ① 실제 GPS 주행에서 구간단속 평균 속도·어린이보호구역 경고가 도로에서 맞게 뜨는지 ② 오피넷 인증키를 넣었을 때 가격이 실제 주유소와 맞는지(키가 없으면 TMAP 결과만) ③ 안경 터치패드 스와이프가 fling·scroll 중 어느 이벤트로 오는지(둘 다 처리하지만 실기기 확인 필요) ④ 배터리 부족 음성이 20%에서 한 번만 나는지. 작업 환경에 폰·안경 실기기가 없어 직접 확인하지 못했습니다.
