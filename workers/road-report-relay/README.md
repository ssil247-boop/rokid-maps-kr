# Balni 내비 — 익명 도로 제보 중계 Worker (Cloudflare Workers 무료 티어)

Balni 내비 폰 앱은 **GitHub 토큰을 절대 갖지 않습니다**. 앱은 사용자가 배포한 이 Worker 주소로만
익명 도로 제보(JSON)를 HTTPS POST 하고, Worker 가 GitHub Issues API 로 이슈를 만듭니다.

```
[Balni 내비 폰 앱] --HTTPS POST /report--> [Cloudflare Worker] --Issues API--> [GitHub repo issues]
   (토큰 없음 · 익명 큐)                     (GITHUB_TOKEN Secret)              labels: road-report, region:*, type:*
```

## 앱 쪽 동작 (v5.2 #18)
- ⚙️ → 세부 설정 → **익명 도로 제보 공유 ON/OFF** + **중계 서버 URL**(기본 공란).
- 동의 문구: `"속도·카메라·차선 등 도로 제보만 익명으로 전송됩니다. 집·회사 주변(300m)과 이름·계정·기기 ID는 보내지 않습니다."`
- `RoadReportPrivacyFilter`: 집·회사 저장 좌표 반경 **300m 제외**, 좌표 소수 4자리(≈11m), 개인정보 문구 제거.
- `RoadReportQueue`: 오프라인/실패 시 로컬 큐(중복 제거 · 최대 200건), 실패분은 다음에 재시도.
- `RoadReportUploader`: **https://** 중계 URL + 공유 ON 일 때만 전송(평문 http 거부).
- `RoadReportIssueFormatter`: 제목·본문·라벨(`road-report`, `region:*`, `type:*`) 표준 포맷.

## 배포 (무료)
```bash
npm i -g wrangler
wrangler login
cd workers/road-report-relay
cp wrangler.toml.example wrangler.toml      # GITHUB_REPO 채우기
wrangler secret put GITHUB_TOKEN            # fine-grained PAT: Issues Read/Write, 이 저장소만
# (선택) wrangler kv:namespace create ROAD_REPORT_KV  → wrangler.toml 의 주석 해제 후 id 입력
wrangler deploy
```
배포 결과로 나온 `https://balni-road-report-relay.<계정>.workers.dev` 를
앱 ⚙️ → 세부 설정 → `익명 도로 제보 공유` → 중계 서버 URL 에 붙여넣고 저장하면 끝입니다.

## API 규격
`POST /report`  Content-Type: application/json
```json
{
  "category": "construction | speed_limit | lane | mobile_camera | fixed_camera | school_zone | elderly_zone | accident | congestion | hazard | closure",
  "value": "add | remove | 50 | S,S,S | ...",
  "lat": 37.4563,
  "lng": 126.7052,
  "region": "incheon",
  "roadName": "",
  "appVersion": "5.2",
  "createdAtMs": 1766100000000
}
```
응답: `200 {"ok":true,"issue":123,"url":"..."}` / `400`(스키마 오류) / `413`(본문 4KB 초과) / `429`(1분 20건 초과) / `502`(GitHub 오류).

## 보안·운영 메모
- GitHub 토큰은 **Worker Secret 에만** 둡니다(코드·APK·저장소에 평문 없음).
- Worker 는 화이트리스트 카테고리·좌표 범위·문자열 길이만 받고, 이메일·전화번호·긴 hex ID 는 한 번 더 지웁니다.
- 레이트 리밋: KV 바인딩이 있으면 IP 기준 1분 20건, 없으면 인스턴스 메모리 기준.
- 이슈를 펌업 때 검토: `gh issue list --repo <owner/repo> --label road-report` → 지역별 요약 후
  `전체 반영 / 부분 반영 / 특정 항목만 반영` 선택.
- 실시간 신호등과 무관한 별도 기능입니다.
