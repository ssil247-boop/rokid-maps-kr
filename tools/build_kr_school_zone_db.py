#!/usr/bin/env python3
"""
경찰청·교육부·지방자치단체 「전국어린이보호구역표준데이터」 → 내장 어린이보호구역 DB
(assets/kr_school_zones.bin.gz) 생성 스크립트.

원천: 공공데이터포털 https://www.data.go.kr/data/15012891/standard.do
      (소관 경찰청·교육부, 제공기관 지방자치단체, 이용허락범위 제한 없음, 수정일 2026-09-22)
다운로드: 데이터 페이지의 CSV/JSON 다운로드와 같은 공개 경로(로그인·키 없이 내려받는 표준데이터
      파일 생성 경로 — 내장 단속카메라 DB 스크립트와 같은 방식)
      https://www.data.go.kr/download/columList.json?pk=15012891&ext=CSV
      https://www.data.go.kr/download/standard.json?publicDataPk=15012891&...

정제 기준:
  - 어린이보호구역지정여부(CHLD_PRTN_ZON_YN)가 N(미지정)인 곳만 제외. 이 표준데이터 자체가
    보호구역 목록이라 결측('')은 지정된 구역으로 본다(2026-12-17 확인: 결측 13,597 · Y 1,009 · N 7).
  - 위도·경도가 대한민국 범위(33~39.5, 124~132.5) 밖이거나 결측이면 제외
  - 같은 좌표 중복은 하나로 병합(이름은 더 긴 쪽, 시설종류는 우선순위 유지)
    ※ v4.4: 1e-6 반올림 키가 부동소수점 경계(…65)에서 갈라져 남던 5쌍(약 1m 이내 같은 시설)을
      합치도록 1e-6도 정수 키(round(lat*1e6))로 병합한다.

출력 형식 KSZ1 (little-endian):
  header: "KSZ1"(4) + version u8(1) + reserved u8(1) + count u32
  record: latE7 i32, lngE7 i32, kind u8, radiusX10 u8, nameLen u8, name(UTF-8 nameLen바이트)
  kind: 1 초등학교, 2 유치원, 3 어린이집, 4 국제학교, 5 특수학교, 6 그 밖
  radiusX10: 통행속도 30km/h 구역 진입 경고 반경을 10m 단위로(기본 15 = 150m)
  전체를 gzip 으로 압축해 저장한다.
"""
import gzip
import json
import os
import struct
import urllib.parse
import urllib.request

PK = 15012891
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_PATH = os.path.join(ROOT, "phone", "src", "main", "assets", "kr_school_zones.bin.gz")
CACHE_DIR = os.path.join(ROOT, "tools", ".cache_kr_school")
UA = "Mozilla/5.0 (BalniHudMaps DB builder)"
DEFAULT_RADIUS_M = 150

KIND_CODES = {
    "초등학교": 1,
    "유치원": 2,
    "어린이집": 3,
    "국제학교": 4,
    "특수학교": 5,
}


def fetch(url, params=None):
    if params:
        url = url + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=180) as r:
        return r.read()


def download_rows():
    os.makedirs(CACHE_DIR, exist_ok=True)
    col_path = os.path.join(CACHE_DIR, "col.json")
    if not os.path.exists(col_path):
        open(col_path, "wb").write(fetch("https://www.data.go.kr/download/columList.json", {"pk": PK, "ext": "CSV"}))
    col = json.load(open(col_path, encoding="utf-8"))
    truncate = 10000
    pages = (col["totalCount"] + truncate - 1) // truncate
    rows = []
    for p in range(1, pages + 1):
        path = os.path.join(CACHE_DIR, f"page{p}.json")
        if not os.path.exists(path):
            raw = fetch(
                "https://www.data.go.kr/download/standard.json",
                {
                    "publicDataPk": PK,
                    "svcTableNm": col["tableVO"]["svcTableNm"],
                    "perPage": truncate,
                    "page": p,
                    "totalCount": col["totalCount"],
                    "colNmList": ",".join(col["tableVO"]["colNmList"]),
                },
            )
            open(path, "wb").write(raw)
        rows += json.load(open(path, encoding="utf-8"))
    print(f"원천 행: {len(rows)} (수정일 기준 데이터, 총 {col['totalCount']}건)")
    return rows


def kind_code(raw):
    name = str(raw or "").strip()
    if name in KIND_CODES:
        return KIND_CODES[name]
    if "초등" in name:
        return 1
    if "유치" in name:
        return 2
    if "어린이집" in name or "보육" in name:
        return 3
    return 6


def main():
    rows = download_rows()
    by = {}
    skipped = {"not_designated": 0, "coord": 0, "noname": 0}
    for r in rows:
        designated = str(r.get("CHLD_PRTN_ZON_YN") or "").strip().upper()
        # 이 표준데이터 자체가 보호구역 목록이다 — 'N'(미지정)만 빼고 결측은 지정된 구역으로 본다.
        if designated == "N":
            skipped["not_designated"] += 1
            continue
        name = str(r.get("TRGET_FCLTY_NM") or "").strip()
        if not name:
            skipped["noname"] += 1
            continue
        try:
            lat = float(r.get("LATITUDE") or 0)
            lng = float(r.get("LONGITUDE") or 0)
        except ValueError:
            skipped["coord"] += 1
            continue
        if not (33.0 <= lat <= 39.5 and 124.0 <= lng <= 132.5):
            skipped["coord"] += 1
            continue
        kind = kind_code(r.get("FCLTY_KND"))
        # v4.4: 부동소수점 round 경계에서 갈라지던 같은 좌표 중복을 합치도록
        #        저장 좌표(E7 정수) 기준 1e-6도(약 0.11m) 격자 키를 쓴다.
        lat_e7 = int(round(lat * 1e7))
        lng_e7 = int(round(lng * 1e7))
        key = (lat_e7 // 10, lng_e7 // 10)
        cur = by.get(key)
        if cur is None:
            by[key] = {"lat": lat_e7 / 1e7, "lng": lng_e7 / 1e7, "kind": kind, "name": name}
        else:
            if len(name) > len(cur["name"]):
                cur["name"] = name
            if kind < cur["kind"]:
                cur["kind"] = kind
    recs = sorted(by.values(), key=lambda x: (x["lat"], x["lng"]))
    out = bytearray(b"KSZ1")
    out += struct.pack("<BBI", 1, 0, len(recs))
    for c in recs:
        name_bytes = c["name"].encode("utf-8")[:120]
        out += struct.pack(
            "<iiBBB",
            int(round(c["lat"] * 1e7)),
            int(round(c["lng"] * 1e7)),
            c["kind"],
            max(1, min(255, DEFAULT_RADIUS_M // 10)),
            len(name_bytes),
        )
        out += name_bytes
    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    with gzip.GzipFile(OUT_PATH, "wb", compresslevel=9, mtime=0) as f:
        f.write(bytes(out))
    print(f"정제 {len(recs)}곳 → {OUT_PATH} ({os.path.getsize(OUT_PATH)} bytes)")
    print(f"제외: {skipped}")


if __name__ == "__main__":
    main()
