# 제한속도 정정 → GitHub 자동 적재 → 펌업 자동 반영 (v5.8 #9)

모든 Balni 내비 사용자 공통 파이프라인입니다. 앱에는 GitHub 토큰이 없고, 익명 중계 서버(Worker)에만
Secret 으로 토큰이 있습니다.

```
[Balni 내비 앱(폰)]
   │  · 주행 중 안경 원터치 + 음성: "현재 제한속도 50킬로로 수정"
   │  · 현재 위치·도로명·진행 방향(8방위)·정정 제한속도를 익명 큐에 저장
   │    (집·회사 반경 300m 제외 · 좌표 소수 4자리 · 이름/계정/기기 ID 없음)
   ▼  HTTPS POST /report   (공유 ON + 중계 URL 일 때만, https 필수)
[workers/road-report-relay (Cloudflare Worker, 무료)]
   │  GITHUB_TOKEN 은 Worker Secret 에만 있음 · 카테고리/좌표/방향 화이트리스트
   ▼  GitHub Issues API
[GitHub 저장소 Issues]  labels: road-report · region:* · type:speed_limit   (+ 검토자가 approved)
   │
   ▼  펌업 빌드 단계: tools/prepare_release_data.sh
      → tools/sync_approved_road_reports.py  (gh issue list — 빌드 환경 gh 인증만 사용)
[phone/src/main/assets/approved_speed_limits.json]  (승인·검증된 정정만)
   │
   ▼  APK 에 포함되어 다음 펌업 때 모든 사용자에게 자동 반영
[ApprovedSpeedLimitDb] → SpeedLimitResolver (내 기기 제보가 있으면 그 값이 우선)
```

## 앱 쪽 동작

- `VoiceFieldReportParser` — `"현재 제한속도 50킬로로 수정"` / `"제한속도 오십으로"` 등 해석
- `HudStreamingService.reportSpeedLimitHere()` — 로컬 오버라이드 즉시 적용 + 익명 큐 `speed_limit` 제보
  (진행 방향을 `N/NE/E/SE/S/SW/W/NW` 로 함께 기록)
- `RoadReportSettings.statusSummary()` — 설정 화면과 확인 음성에 **솔직한 상태** 표출
  - 공유 OFF: `익명 공유 OFF — 이 기기에만 저장(로컬 대기 N건)`
  - 공유 ON + 중계 URL 미설정: `중계 서버 미설정 — 로컬 큐 N건 보관(설정되면 자동 전송)`
  - 공유 ON + URL 있음: `중계 전송 대기 N건 · 마지막 전송 MM-dd HH:mm · 성공/실패 N건(큐 유지)`
- **릴레이 미배포 시에도** 정정은 암호화 저장소가 아닌 로컬 큐(`RoadReportQueue`, SharedPreferences, 최대 200건·중복 제거)에
  안전하게 보관되고, 공유 ON + URL 이 설정되면 다음 제보·설정 저장·앱 설정 화면 열기 때 자동 재전송됩니다.
- 중계 URL 기본값은 저장소에 하드코딩하지 않습니다. 빌드 속성 `balni.relay.url`(local.properties/CI secret)로
  공용 기본값을 심을 수 있고(`BuildConfig.ROAD_REPORT_RELAY_URL`), 비어 있으면 앱 ⚙️ → 세부 설정 → 기타 →
  `익명 도로 제보 공유` 에서 입력합니다.

## 중계 Worker 배포 (한 번)

```bash
cd workers/road-report-relay
cp wrangler.toml.example wrangler.toml   # GITHUB_REPO="ssil247-boop/rokid-maps-kr"
wrangler secret put GITHUB_TOKEN         # fine-grained PAT: Issues Read/Write (이 저장소만)
wrangler deploy
```

## 검토·승인 → 펌업 반영

1. 검토자가 이슈를 확인하고 맞으면 `approved` 라벨을 붙입니다(`rejected` 라벨이 있으면 제외).
2. 펌업 빌드 전 데이터 동기화:
   ```bash
   tools/prepare_release_data.sh            # 실패해도 기존 자산 유지(--best-effort)
   ./gradlew :phone:assembleDebug :glasses:assembleDebug
   ```
   또는 수동:
   ```bash
   python3 tools/sync_approved_road_reports.py
   python3 tools/sync_approved_road_reports.py --self-test
   ```
3. 결과: `phone/src/main/assets/approved_speed_limits.json`
   ```json
   {"version":1,"entries":[{"lat":37.4563,"lng":126.7052,"kmh":60,"radius":150,"road":"만수로","direction":"E","issue":12,"approvedAt":"2026-12-20"}]}
   ```
4. 앱은 시작 시 이 자산을 읽어(`ApprovedSpeedLimitDb`) `SpeedLimitResolver` 의 사용자 제보 자리에 넣습니다.
   내 기기 제보(`SpeedLimitOverrideStore`)가 있으면 그 값이 우선합니다.

## 보안·한계

- 저장소·APK·스크립트에 GitHub 토큰 없음(정규식 테스트로 확인). `gh` 인증은 빌드 환경에만.
- 공개 이슈에는 도로 위치(소수 4자리 ≈ 11m)·도로명·방향·제한속도만 기록(개인 식별정보 없음).
- 아직 중계 Worker 가 배포되지 않았으면 앱은 로컬 큐에만 보관하고 그 사실을 사용자에게 표시합니다.
- 승인 라벨이 붙은 이슈만 자동 반영되므로, 승인 전에는 모든 사용자에게 퍼지지 않습니다.
