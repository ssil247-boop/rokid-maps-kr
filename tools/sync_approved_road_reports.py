#!/usr/bin/env python3
"""Balni 내비 v5.8 (9) — 승인된 제한속도 정정 이슈 → 펌업 자산(approved_speed_limits.json) 동기화.

흐름:
  [Balni 내비 앱] --HTTPS POST--> [workers/road-report-relay] --Issues API--> GitHub Issues
      (토큰 없음 · 익명)              (GITHUB_TOKEN Secret)                  label: road-report · type:speed_limit
  [이 스크립트(펌업 빌드 단계)] <-- gh issue list (읽기, 토큰은 빌드 환경 gh 인증만) -- GitHub Issues
      → label `approved` 가 붙은 제한속도 정정만 검증·중복 제거 → phone/src/main/assets/approved_speed_limits.json

보안 원칙:
  - 이 저장소·스크립트에 GitHub 토큰을 하드코딩하지 않는다. 빌드 환경의 `gh` 로그인(또는 GH_TOKEN 환경변수)만 쓴다.
  - 공개 이슈 본문에서 도로 위치(소수 4자리)·도로명·방향(8방위)·정정 제한속도만 읽는다. 이름·계정·기기 ID 는 없음.
  - `approved` 라벨이 있는 이슈만 반영하고 `rejected` 라벨이 있으면 제외한다.

사용:
  python3 tools/sync_approved_road_reports.py                     # GitHub 에서 가져와 자산 갱신
  python3 tools/sync_approved_road_reports.py --input issues.json # 오프라인/테스트용 JSON 파일로 갱신
  python3 tools/sync_approved_road_reports.py --self-test         # 내장 픽스처로 파이프라인 자가검증
"""
from __future__ import annotations

import argparse
import json
import math
import re
import subprocess
import sys
from pathlib import Path

DEFAULT_REPO = "ssil247-boop/rokid-maps-kr"
ROOT = Path(__file__).resolve().parent.parent
DEFAULT_OUT = ROOT / "phone" / "src" / "main" / "assets" / "approved_speed_limits.json"

MIN_KMH, MAX_KMH = 10, 160
DEFAULT_RADIUS_M = 150
DIRECTIONS = ("N", "NE", "E", "SE", "S", "SW", "W", "NW")

RE_KMH = re.compile(r"수정값\s*[:：]\s*`?\s*(\d{2,3})")
RE_COORD = re.compile(r"도로\s*위치\s*[:：]\s*`?\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)")
RE_ROAD = re.compile(r"도로명\s*[:：]\s*(.+?)\s*$", re.M)
RE_DIR = re.compile(r"방향\s*[:：]\s*([A-Za-z]{1,2})\b")
RE_AT = re.compile(r"시각\s*\(UTC ms\)\s*[:：]\s*(\d+)")


def _label_names(issue: dict) -> set[str]:
    out = set()
    for lb in issue.get("labels") or []:
        if isinstance(lb, str):
            out.add(lb.strip().lower())
        elif isinstance(lb, dict) and lb.get("name"):
            out.add(str(lb["name"]).strip().lower())
    return out


def is_approved_speed_limit_issue(issue: dict) -> bool:
    labels = _label_names(issue)
    if "approved" not in labels:
        return False
    if "rejected" in labels:
        return False
    if "road-report" not in labels:
        return False
    if "type:speed_limit" not in labels:
        return False
    state = str(issue.get("state", "")).lower()
    # 열린 이슈라도 승인 라벨이 있으면 반영한다(검토자가 승인 직후 빌드하는 경우).
    return state in ("open", "closed") or state == ""


def parse_issue(issue: dict) -> dict | None:
    """이슈 본문에서 승인 제한속도 한 건을 뽑는다. 형식이 어긋나면 None."""
    body = issue.get("body") or ""
    m_kmh = RE_KMH.search(body)
    m_coord = RE_COORD.search(body)
    if not m_kmh or not m_coord:
        return None
    kmh = int(m_kmh.group(1))
    if kmh < MIN_KMH or kmh > MAX_KMH:
        return None
    try:
        lat = float(m_coord.group(1))
        lng = float(m_coord.group(2))
    except ValueError:
        return None
    # 대한민국 범위 밖 좌표는 잘못된 제보로 보고 버린다.
    if not (33.0 <= lat <= 39.0 and 124.0 <= lng <= 132.0):
        return None
    road = ""
    m_road = RE_ROAD.search(body)
    if m_road:
        road = re.sub(r"\s+", " ", m_road.group(1)).strip()[:60]
    direction = ""
    m_dir = RE_DIR.search(body)
    if m_dir and m_dir.group(1).upper() in DIRECTIONS:
        direction = m_dir.group(1).upper()
    created = 0
    m_at = RE_AT.search(body)
    if m_at:
        try:
            created = int(m_at.group(1))
        except ValueError:
            created = 0
    return {
        "lat": round(lat, 4),
        "lng": round(lng, 4),
        "kmh": kmh,
        "radius": DEFAULT_RADIUS_M,
        "road": road,
        "direction": direction,
        "issue": int(issue.get("number") or 0),
        "approvedAt": str(issue.get("closedAt") or "")[:10],
        "_createdMs": created,
    }


def build_entries(issues: list[dict]) -> tuple[list[dict], dict]:
    """승인 이슈 목록 → 자산 entries. 같은 위치(≈30m 격자)+방향 은 가장 최근 것만 남긴다."""
    stats = {"total": len(issues), "approved": 0, "parsed": 0, "skipped": 0, "deduped": 0}
    by_key: dict[tuple, dict] = {}
    for issue in issues:
        if not is_approved_speed_limit_issue(issue):
            stats["skipped"] += 1
            continue
        stats["approved"] += 1
        entry = parse_issue(issue)
        if entry is None:
            stats["skipped"] += 1
            continue
        stats["parsed"] += 1
        key = (round(entry["lat"] * 3000), round(entry["lng"] * 3000), entry["direction"], entry["road"].lower())
        prev = by_key.get(key)
        if prev is not None:
            stats["deduped"] += 1
            prev_rank = (prev.get("_createdMs", 0), prev.get("issue", 0))
            new_rank = (entry.get("_createdMs", 0), entry.get("issue", 0))
            if new_rank <= prev_rank:
                continue
        by_key[key] = entry
    entries = sorted(by_key.values(), key=lambda e: (e["lat"], e["lng"], e["direction"], e["kmh"]))
    for e in entries:
        e.pop("_createdMs", None)
    return entries, stats


def fetch_issues(repo: str, limit: int = 1000) -> list[dict]:
    cmd = [
        "gh", "issue", "list", "-R", repo, "--state", "all",
        "--label", "road-report", "--label", "type:speed_limit", "--label", "approved",
        "--limit", str(limit), "--json", "number,title,body,state,labels,closedAt",
    ]
    raw = subprocess.run(cmd, check=True, capture_output=True, text=True, timeout=120).stdout
    return json.loads(raw or "[]")


def write_asset(entries: list[dict], out_path: Path) -> None:
    payload = {
        "version": 1,
        "generatedBy": "tools/sync_approved_road_reports.py",
        "source": "GitHub issues label:road-report label:type:speed_limit label:approved",
        "entries": entries,
    }
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def self_test() -> int:
    base = {"state": "closed", "labels": [{"name": "road-report"}, {"name": "type:speed_limit"}, {"name": "approved"}]}
    body = (
        "## 익명 도로 제보 (Balni 내비 v5.2)\n\n"
        "- 지역: 인천광역시 (`incheon`)\n- 분류: 제한속도 (`speed_limit`)\n"
        "- 수정값: `50`\n- 도로 위치: `37.4563, 126.7052`\n- 도로명: 만수로\n- 방향: NE\n"
        "- 앱 버전: 5.8\n- 시각(UTC ms): 1766200000000\n"
    )
    issues = [
        dict(base, number=11, body=body, closedAt="2026-12-20T01:00:00Z"),
        # 같은 자리·방향의 더 최신 승인 → 최신값(60)만 남아야 한다
        dict(base, number=12, body=body.replace("`50`", "`60`").replace("1766200000000", "1766200600000"), closedAt="2026-12-20T02:00:00Z"),
        # approved 없음 → 제외
        dict(base, number=13, body=body, labels=[{"name": "road-report"}, {"name": "type:speed_limit"}], closedAt="2026-12-20T02:00:00Z"),
        # rejected → 제외
        dict(base, number=14, body=body.replace("126.7052", "127.0000"), labels=[{"name": "road-report"}, {"name": "type:speed_limit"}, {"name": "approved"}, {"name": "rejected"}], closedAt="2026-12-20T02:00:00Z"),
        # 범위 밖 kmh → 제외
        dict(base, number=15, body=body.replace("`50`", "`999`").replace("126.7052", "126.8000"), closedAt="2026-12-20T02:00:00Z"),
    ]
    entries, stats = build_entries(issues)
    ok = True
    if len(entries) != 1:
        print("self-test FAIL: entries", entries); ok = False
    else:
        e = entries[0]
        for k, v in (("kmh", 60), ("road", "만수로"), ("direction", "NE"), ("issue", 12)):
            if e.get(k) != v:
                print(f"self-test FAIL: {k}={e.get(k)!r} != {v!r}"); ok = False
    if stats["approved"] != 3 or stats["parsed"] != 2 or stats["deduped"] != 1 or stats["skipped"] != 3:
        print("self-test FAIL: stats", stats); ok = False
    # 자산 JSON 왕복
    import tempfile
    with tempfile.TemporaryDirectory() as td:
        out = Path(td) / "approved_speed_limits.json"
        write_asset(entries, out)
        back = json.loads(out.read_text(encoding="utf-8"))
        if back.get("entries") != entries or back.get("version") != 1:
            print("self-test FAIL: asset round-trip"); ok = False
    print("self-test", "OK" if ok else "FAILED", stats)
    return 0 if ok else 1


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="승인된 제한속도 정정 이슈 → 펌업 자산 동기화")
    ap.add_argument("--repo", default=DEFAULT_REPO)
    ap.add_argument("--out", default=str(DEFAULT_OUT))
    ap.add_argument("--input", default="", help="gh 대신 읽을 이슈 JSON 파일(오프라인/테스트)")
    ap.add_argument("--best-effort", action="store_true", help="gh 실패 시 기존 자산을 유지하고 종료코드 0")
    ap.add_argument("--self-test", action="store_true")
    args = ap.parse_args(argv)
    if args.self_test:
        return self_test()
    try:
        if args.input:
            issues = json.loads(Path(args.input).read_text(encoding="utf-8"))
        else:
            issues = fetch_issues(args.repo)
    except Exception as e:  # noqa: BLE001
        if args.best_effort:
            print(f"[sync] 건너뜀(기존 자산 유지): {e}")
            return 0
        print(f"[sync] 이슈 조회 실패: {e}", file=sys.stderr)
        return 1
    entries, stats = build_entries(issues)
    out = Path(args.out)
    write_asset(entries, out)
    print(f"[sync] {stats} → {out} ({len(entries)}건)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
