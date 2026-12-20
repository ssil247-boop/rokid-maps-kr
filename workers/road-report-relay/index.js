/**
 * Balni 내비 v5.2 — 익명 도로 제보 중계 워커 (Cloudflare Workers 무료 티어용)
 *
 * 역할:
 *   Balni 내비 앱(폰) → 이 Worker(HTTPS POST /report) → GitHub Issues (저장소에 이슈 적재)
 *
 * 보안 원칙:
 *   - GitHub 토큰은 **Worker Secret**(`GITHUB_TOKEN`)에만 둔다. APK·앱 코드에는 절대 넣지 않는다.
 *   - 앱은 이 Worker 주소만 알고, GitHub 토큰은 모른다.
 *   - 허용 스키마(카테고리 화이트리스트·좌표 범위·문자열 길이)를 검증하고, 레이트 리밋(1분/IP)을 건다.
 *   - 개인정보 필드(이름·전화·이메일·계정·기기 ID)는 받지도 저장하지도 않는다.
 *
 * 환경 변수(Secret):
 *   GITHUB_TOKEN  (필수)  fine-grained PAT — Issues: Read and write (대상 저장소만)
 *   GITHUB_REPO   (선택)  "owner/repo" (기본값은 wrangler.toml.example 의 REPO_PLACEHOLDER 를 채운다)
 *   ALLOWED_ORIGIN(선택)  CORS 허용 출처(기본 "*", 앱은 Origin 을 보내지 않는다)
 *
 * 배포(무료):
 *   1) npm i -g wrangler && wrangler login
 *   2) wrangler kv:namespace create ROAD_REPORT_KV   (레이트 리밋용, 선택 — 없으면 메모리 제한)
 *   3) wrangler secret put GITHUB_TOKEN
 *   4) wrangler deploy
 *   5) 나온 주소(https://<name>.<subdomain>.workers.dev)를 앱 ⚙️ → 세부 설정 →
 *      `익명 도로 제보 공유` 의 중계 서버 URL 에 붙여넣고 저장
 */

const ALLOWED_CATEGORIES = new Set([
  "speed_limit", "mobile_camera", "fixed_camera", "lane",
  "school_zone", "elderly_zone", "construction", "accident",
  "congestion", "hazard", "closure",
]);

const MAX_BODY_BYTES = 4096;
const RATE_LIMIT_PER_MIN = 20;
const memoryHits = new Map(); // KV 바인딩이 없을 때의 인스턴스 내 레이트 리밋

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "access-control-allow-origin": "*",
      "access-control-allow-headers": "content-type",
      "access-control-allow-methods": "POST, OPTIONS",
      "cache-control": "no-store",
    },
  });
}

function clean(v, max) {
  return typeof v === "string" ? v.replace(/[\u0000-\u001f]/g, " ").trim().slice(0, max) : "";
}

function scrub(text) {
  // 방어적 2차 개인정보 제거 — 앱에서 이미 지우지만 Worker 에서도 한 번 더.
  return String(text || "")
    .replace(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g, " ")
    .replace(/(?:\+?\d{1,3}[\s-]?)?0\d{1,2}[\s-]?\d{3,4}[\s-]?\d{4}/g, " ")
    .replace(/\b[A-Fa-f0-9]{16,}\b/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function regionOf(lat, lng) {
  if (lat >= 37.40 && lat <= 37.72 && lng >= 126.73 && lng <= 127.22) return { key: "seoul", name: "서울특별시" };
  if (lat >= 37.25 && lat <= 37.75 && lng >= 126.35 && lng <= 126.95) return { key: "incheon", name: "인천광역시" };
  if (lat >= 36.80 && lat <= 38.30 && lng >= 126.35 && lng <= 127.90) return { key: "gyeonggi", name: "경기도" };
  return { key: "kr", name: "대한민국" };
}

const CATEGORY_KO = {
  speed_limit: "제한속도", mobile_camera: "이동식 단속 카메라", fixed_camera: "고정 단속 카메라",
  lane: "차선·회전 안내", school_zone: "어린이보호구역", elderly_zone: "노인보호구역",
  construction: "공사중", accident: "사고", congestion: "정체", hazard: "위험물", closure: "차단",
};

async function rateLimited(env, ip) {
  const key = `rl:${ip}`;
  const now = Date.now();
  if (env.ROAD_REPORT_KV) {
    try {
      const cur = parseInt((await env.ROAD_REPORT_KV.get(key)) || "0", 10) || 0;
      if (cur >= RATE_LIMIT_PER_MIN) return true;
      await env.ROAD_REPORT_KV.put(key, String(cur + 1), { expirationTtl: 60 });
      return false;
    } catch (_) { /* KV 실패 시 메모리 제한으로 폴백 */ }
  }
  const hit = memoryHits.get(ip) || { n: 0, t: now };
  if (now - hit.t > 60_000) { hit.n = 0; hit.t = now; }
  hit.n += 1;
  memoryHits.set(ip, hit);
  return hit.n > RATE_LIMIT_PER_MIN;
}

async function createIssue(env, report) {
  const repo = (env.GITHUB_REPO || "").trim();
  if (!repo || !repo.includes("/")) throw new Error("GITHUB_REPO 설정이 없습니다");
  const token = env.GITHUB_TOKEN;
  if (!token) throw new Error("GITHUB_TOKEN Secret 이 없습니다");

  const region = regionOf(report.lat, report.lng);
  const road = report.roadName || `${report.lat.toFixed(4)}, ${report.lng.toFixed(4)}`;
  const title = `[도로제보] ${region.name} · ${road} · ${CATEGORY_KO[report.category] || report.category}`;
  const body = [
    "## 익명 도로 제보 (Balni 내비 v5.2)",
    "",
    `- 지역: ${region.name} (\`${region.key}\`)`,
    `- 분류: ${CATEGORY_KO[report.category] || report.category} (\`${report.category}\`)`,
    `- 수정값: \`${report.value}\``,
    `- 도로 위치: \`${report.lat.toFixed(4)}, ${report.lng.toFixed(4)}\``,
    report.roadName ? `- 도로명: ${report.roadName}` : null,
    report.direction ? `- 방향: ${report.direction}` : null,
    `- 앱 버전: ${report.appVersion || "unknown"}`,
    `- 시각(UTC ms): ${report.createdAtMs}`,
    "",
    "> 개인정보 없음 — 집·회사 300m 제외, 이름·계정·기기 ID 미전송.",
    "> 펌업 시 `gh issue list --label road-report` 로 지역별 검토 후 반영 범위를 고릅니다.",
  ].filter(Boolean).join("\n");

  const res = await fetch(`https://api.github.com/repos/${repo}/issues`, {
    method: "POST",
    headers: {
      "Authorization": `Bearer ${token}`,
      "Accept": "application/vnd.github+json",
      "X-GitHub-Api-Version": "2022-11-28",
      "User-Agent": "Balni-RoadReport-Relay/5.2",
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      title,
      body,
      labels: ["road-report", `region:${region.key}`, `type:${report.category}`],
    }),
  });
  if (!res.ok) {
    const text = await res.text();
    throw new Error(`GitHub Issues API ${res.status}: ${text.slice(0, 200)}`);
  }
  const data = await res.json();
  return { number: data.number, url: data.html_url };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return json({}, 204);
    if (request.method === "GET" && url.pathname === "/") {
      return json({ ok: true, service: "balni-road-report-relay", version: "5.2" });
    }
    if (request.method !== "POST" || (url.pathname !== "/report" && url.pathname !== "/")) {
      return json({ ok: false, error: "not_found" }, 404);
    }
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    if (await rateLimited(env, ip)) return json({ ok: false, error: "rate_limited" }, 429);

    let raw;
    try {
      raw = await request.text();
    } catch (_) {
      return json({ ok: false, error: "bad_body" }, 400);
    }
    if (raw.length > MAX_BODY_BYTES) return json({ ok: false, error: "too_large" }, 413);

    let payload;
    try { payload = JSON.parse(raw); } catch (_) { return json({ ok: false, error: "invalid_json" }, 400); }

    const category = String(payload.category || "").trim().toLowerCase();
    if (!ALLOWED_CATEGORIES.has(category)) return json({ ok: false, error: "bad_category" }, 400);
    const lat = Number(payload.lat);
    const lng = Number(payload.lng);
    if (!Number.isFinite(lat) || !Number.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180 || (lat === 0 && lng === 0)) {
      return json({ ok: false, error: "bad_coord" }, 400);
    }
    const report = {
      category,
      value: scrub(clean(payload.value, 60)),
      lat: Math.round(lat * 1e4) / 1e4,
      lng: Math.round(lng * 1e4) / 1e4,
      roadName: scrub(clean(payload.roadName, 60)),
      // v5.8 (9): 진행 방향(8방위) — 허용된 값만 남긴다.
      direction: ["N", "NE", "E", "SE", "S", "SW", "W", "NW"].includes(String(payload.direction || "").trim().toUpperCase())
        ? String(payload.direction).trim().toUpperCase() : "",
      appVersion: clean(payload.appVersion, 20),
      createdAtMs: Number(payload.createdAtMs) || Date.now(),
    };
    // 개인정보처럼 보이는 추가 필드는 무시한다(화이트리스트만 사용).

    try {
      const issue = await createIssue(env, report);
      return json({ ok: true, issue: issue.number, url: issue.url });
    } catch (e) {
      return json({ ok: false, error: "upstream_failed", detail: String(e.message || e).slice(0, 200) }, 502);
    }
  },
};
