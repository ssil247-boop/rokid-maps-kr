> **v6.7(2026-12-23, `versionCode 70`) 1~8번 펌업** — 순정 내비 알림 연동·원문 박스·BT SPP 뼈대는 그대로 두고, 자체 내비 HUD/정책만 개선: 과속 카메라 속도별 탄력 거리(300m 알림 고정), 음성 제보 파서·후보 선택·기록_only, 교차로 차선 채움 강조, 지하차도 입구 그림, 고속도로 진입/출구 도형·탄력 출구 안내·톨게이트 출처 구분, 갈림길 그림 통일(`LaneForkPolicy`), 고속도로 이정표(`highwayAheads`), 제한속도 오표시 수정.
# 순정 내비(네이버지도·카카오내비·티맵) 연동 백업 — `backup/v5.7-mirror-nav`

> **v6.6.2(2026-12-23, `versionCode 69`) 원문 확인·복사 패치** — 파서 추측 수정 없이 진단만 보강:
> ① `MirrorNotificationDiagnostic.formatRawPreview` — `[t]/[x]/[b]/[l]/[s]/[u]/[rv]/[extras]`, (없음) 자리표시, 500자 상한, **메모리 전용**(로그·파일·네트워크·BT·GitHub 전송 0).
> ② 리스너는 도착·파싱 성공·비내비 가드 통과 FAIL 때만 원문 미리보기를 기록. 도착 원문 로그 제거(글자 수만).
> ③ 세부 설정 `순정 내비 알림 연동` 카드 `진단:` 줄 바로 아래 `마지막 알림 원문 (내 폰에만 표시 · 외부 전송 0)` 박스 + **`원문 복사`** 버튼(ClipboardManager).
> 연동 OFF(기본)·v6.4.2 BT SPP·v6.6/6.6.1 가드 불변.

> **v6.6.1(2026-12-23, `versionCode 68`) 핫픽스** — v6.6 실기기 `EXTRA 17자 / RV 0줄 · 파싱 FAIL` 원인 제거:
> ① `RemoteViewsTextExtractor` 3뷰(`bigContentView`·`contentView`·`headsUpContentView`) + Layer 1 `mActions` 리플렉션
>    (`setText`·`setContentDescription`·`setImageResource` 리소스 이름 → 방향 힌트, 중첩 `mNestedViews`) + Layer 2
>    `createPackageContext(pkg, CONTEXT_IGNORE_SECURITY)` 기반 `apply()` 폴백 · `applyError`/`reflectError` 구조 진단.
> ② `EXTRA_TEXT_LINES`·`EXTRA_SUMMARY_TEXT` 폴백 글자. ③ 확장 1줄 진단(`EX/RV · cv/bcv/hv · mAct · txb · OK/FAIL · err`).
> ④ 비내비·비진행중·`다른 앱 위에 표시` 알림이 유효한 내비 진단·상태를 덮어쓰지 않는 가드(`MirrorNavPolicy.shouldIgnoreNonNav`).
> 연동 OFF(기본)·v6.4.2 BT SPP 불변.

> **v6.6(2026-12-23, `versionCode 67`) 추가 수정** — `backup/v6.5-pre-v6.6`(`501674f`) 보존 뒤:
> ① 이미 떠 있는 알림 `activeNotifications` 즉시 스캔(리스너 연결·서비스 바인딩·연동 ON·안경 재연결)
> ② 90초 stale 해제 제거(6시간 안전 상한 · 알림 제거/연동 OFF 때만 해제)
> ③ `RemoteViewsTextExtractor` — 네이버지도 차량 커스텀 알림(`69m / 경인교육대학교 / 6.8km · 오후 3:10 · 19분 /
> `안내종료` 버튼) 텍스트 추출·파싱 + 설정 카드 1줄 진단(`MirrorNotificationDiagnostic`) + `안내종료` 버튼 도착 오탐 0
> ④ 지원 내비 알림 수신 시 `HudStreamingService` 자동 시작(`ACTION_START_MIRROR_SERVER`) + `acceptLoop` →
> 안경별 전용 데몬 스레드 분리 · 죽은 소켓 정리.
> 연동 OFF(기본)는 v6.4.2 자체 내비와 100% 격리 유지.

> **v6.5(2026-12-23, `versionCode 66`)에서 복원됨** — 알림 미러링(순정 내비 알림 연동 ON/OFF · 보조 차선 힌트 ·
> 4개 앱 진행 중 알림 자동 감지 · 단색 3분할 연동 HUD · 자체 TTS/차임 음소거)만 v6.4.2 코드베이스에
> 다시 연결했습니다(기본 OFF). v5.5 원스톱 자동 실행·딥링크·기본 앱 칩은 복원하지 않았습니다.
> 아래 문서는 v5.8~v6.4.2 시점의 삭제·복원 기록으로 남겨 둡니다.

v5.8(2026-12-20)에서 **순정 내비 연동 기능을 활성 UI·실행 흐름에서 삭제**하기 전에,
v5.7(`versionCode 55`, 커밋 `a9dacb5`) 상태를 그대로 보존한 브랜치·태그입니다.

- 브랜치: `backup/v5.7-mirror-nav` (원격 `origin`, `a9dacb5`)
- 태그: `backup/v5.7-mirror-nav` (원격 `origin`, `a9dacb5`)

```bash
# 원격에 둘 다 있는지 확인
git ls-remote https://github.com/ssil247-boop/rokid-maps-kr.git | grep backup/v5.7-mirror-nav
```

## v5.8에서 삭제(비활성)한 것

- 폰 세부 설정 `순정 내비 알림 연동` 카드 전체 — ON/OFF 스위치, 알림 접근 권한 안내 버튼,
  기본 연동 순정 앱 선택 칩(네이버지도·티맵·카카오내비), `보조 차선 힌트 ON/OFF`,
  `연동 모드 미니맵 ON/OFF`, `연동 모드 분기 박스 ON/OFF`
- 메인 화면 `🧭 순정 내비 바로 열기` 버튼
- `길안내 시작` 의 원스톱 자동 연동 분기(ROKID 연결 자동 시작 → 오디오 완전 양보 → 공식 딥링크 실행)
- `AndroidManifest.xml` 의 순정 내비 패키지·딥링크 스킴 `<queries>` 4종
- `HudNotificationListenerService` 의 순정 내비 알림 해석 분기
  (**일반 알림을 안경으로 보내는 알림 미러링 기능은 그대로 유지**)
- `HudStreamingService` 의 연동 오버레이 적용(`applyMirrorOverlay` 호출 제거) · 연동 모드 음소거
  (`mirrorVoiceMuted()` 는 항상 `false`) · `mirrorNavActive()` 는 항상 `false`
- 앱 시작 시 예전 버전에서 저장된 `MirrorNavSetting` ON 값을 OFF 로 되돌림

> 순수 정책 클래스(`MirrorNavPolicy`, `MirrorLaneHint*, MirrorMiniMapSetting`, `MirrorJunctionBox*`,
> `ExternalNavLauncher/AppLauncher`, `ExternalNavNotificationParser`, `NotificationMirrorFilter`)와
> 안경 측 연동 HUD 렌더링 코드는 **복원을 쉽게 하기 위해 남겨 두었습니다.** 활성 흐름에서는
> 닿지 않습니다(진입점 없음 · `mirrorMode=false`).

## 복원 방법(요약)

방법 A — 파일 단위로 되돌리기:

```bash
git checkout backup/v5.7-mirror-nav -- \
  phone/src/main/java/com/rokid/hud/phone/MainActivity.kt \
  phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt \
  phone/src/main/java/com/rokid/hud/phone/HudNotificationListenerService.kt \
  phone/src/main/AndroidManifest.xml \
  phone/src/main/res/layout/settings_panel_detail.xml \
  phone/src/main/res/layout/activity_main.xml
```

> 이 방법은 v5.8의 다른 변경(세부 설정 3분류, ON/OFF 색상, 뒤로가기, 도보 차단, AR 60m 전환,
> 음성 AR 방향 수정, 차선 가이드 삭제, 제한속도 정정 GitHub 반영)도 함께 예전 상태로 돌아갑니다.
> v5.8 기능을 유지하면서 연동만 되살리려면 방법 B를 쓰세요.

방법 B — 연동만 켜기:

1. 위 파일들에서 `backup/v5.7-mirror-nav` 와 v5.8 의 diff 를 참고해 연동 UI·분기만 병합
2. `HudStreamingService.currentStateMessage()` 의 `.let { WalkGuidanceFilter.suppressVehicleOnly(applyArDirectionOverride(it)) }`
   앞에 `applyMirrorOverlay(...)` 를 다시 연결하고 `mirrorNavActive()` 의 `return false` 를 제거
3. `HudNotificationListenerService.onNotificationPosted/Removed` 의 순정 내비 분기 복원
4. `AndroidManifest.xml` 의 `<queries>` 복원
5. `versionCode`/`versionName` 올려 새 펌업으로 배포

## 참고

- v5.4 연동 HUD: 안경 하단 3분할 연동 HUD(속도·단속 칩·보조 차선), v5.5 원스톱 자동 연동·오디오 양보,
  v5.6 연동 미니맵·분기 박스·도착 시 자동 종료, v5.7 연동 모드 단순 방향 힌트.
- `workers/road-report-relay/`(익명 제보 중계)는 순정 내비 연동과 무관하므로 그대로 유지됩니다.
