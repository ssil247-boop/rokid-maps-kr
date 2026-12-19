#!/usr/bin/env python3
"""
경찰청·지방자치단체 「전국무인교통단속카메라표준데이터」 → 내장 단속카메라 DB(assets/kr_speed_cameras.bin.gz) 생성 스크립트.

원천: 공공데이터포털 https://www.data.go.kr/data/15028200/standard.do
      (소관 경찰청, 수정일 2026-12-09, 이용허락범위 제한 없음)
다운로드: 데이터 페이지의 CSV 다운로드와 동일한 공개 경로
      https://www.data.go.kr/download/columList.json?pk=15028200&ext=CSV
      https://www.data.go.kr/download/standard.json?publicDataPk=15028200&...
      (로그인·키 없이 내려받는 표준데이터 공개 파일 생성 경로)

정제 기준:
  - 단속구분(REGLT_SE) 1(속도)·2(신호)·99(기타, 지자체 구간단속·속도/신호 표기)만 채택
  - 3(통행위반)·4(불법주정차) 및 결측 제외 → 비주행 CCTV 제외
  - 좌표 결측·대한민국 범위 밖 제외, 같은 좌표(1e-6도) 중복은 병합
  - 단속구간위치구분(REGLT_SCTN_LC_SE) 1=시점, 2=종점
  - 과속단속구간길이(OVRSPD_REGLT_SCTN_LT)는 기관별 단위 혼재(7.97=km, 5322=m) → m 로 정규화

출력 형식 KSC1 (little-endian):
  header: "KSC1"(4) + version u8(1) + recordSize u8(20) + reserved u16 + count u32
  record(20): latE7 i32, lngE7 i32, limitKmh u16, typeMask u8, sectionPos u8,
              sectionLenM u16, directionCode u8, flags u8, roadNameHash u32
  flags: bit0 어린이보호구역, bit1 노인보호구역
      ※ v4.4 수정: 원천 `보호구역구분(PRTCAREA_TYPE)` 은 **2=어린이보호구역, 1=노인보호구역**이다
        (2026-12-19 원천 44,933행 확인 — 값 2 행의 4,130곳이 ITLPC 에 '어린이보호구역',
         값 1 행 99곳이 '노인보호구역'). v4.3 이전 빌드는 1/2 가 뒤바뀌어 있었기에 바로잡는다.
      ※ v4.4: 단속구분 99(기타)인데 구간단속위치구분이 비어 있으면 ITLPC 문구의
        '구간단속 시점'/'구간단속 종점' 으로 위치구분(1/2)을 보완한다(2곳).
  전체를 gzip 으로 압축해 저장한다.
"""
import gzip
import json
import os
import struct
import urllib.parse
import urllib.request

PK = 15028200
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_PATH = os.path.join(ROOT, "phone", "src", "main", "assets", "kr_speed_cameras.bin.gz")
CACHE_DIR = os.path.join(ROOT, "tools", ".cache_kr_cam")
UA = "Mozilla/5.0 (BalniHudMaps DB builder)"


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
        raw = fetch("https://www.data.go.kr/download/columList.json", {"pk": PK, "ext": "CSV"})
        open(col_path, "wb").write(raw)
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


def fnv1a(s):
    s = "".join(s.split())
    h = 0x811C9DC5
    for b in s.encode("utf-8"):
        h ^= b
        h = (h * 0x01000193) & 0xFFFFFFFF
    return h


def norm_code(v):
    v = str(v or "").strip()
    if not v:
        return ""
    out = []
    for t in v.split("+"):
        t = t.strip()
        if not t:
            continue
        try:
            out.append(str(int(t)))
        except ValueError:
            out.append(t)
    return "+".join(out)


def section_len_m(v):
    try:
        f = float(str(v or "").strip())
    except ValueError:
        return 0
    if f <= 0:
        return 0
    m = round(f * 1000) if f < 100 else round(f)
    return max(0, min(65535, m))


def main():
    rows = download_rows()
    by = {}
    kept_rows = 0
    skipped = {"parking_or_other": 0, "coord": 0}
    for r in rows:
        toks = set(filter(None, norm_code(r.get("REGLT_SE")).split("+")))
        # 1 속도, 2 신호, 99 기타(구간단속 포함)만 주행 관련으로 채택; 3 통행위반, 4 불법주정차 제외
        if not toks or not toks.issubset({"1", "2", "99"}):
            skipped["parking_or_other"] += 1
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
        kept_rows += 1
        try:
            limit = int(float(r.get("LMTT_VE") or 0))
        except ValueError:
            limit = 0
        if limit < 0 or limit > 160:
            limit = 0
        pos = {"1": 1, "2": 2}.get(norm_code(r.get("REGLT_SCTN_LC_SE")), 0)
        length_m = section_len_m(r.get("OVRSPD_REGLT_SCTN_LT"))
        mask = 0
        if "1" in toks:
            mask |= 1
        if "2" in toks:
            mask |= 2
        if pos in (1, 2):
            mask |= 4
        if "99" in toks and not (mask & 4):
            mask |= 8
        if mask == 0:
            mask = 8
        drc = norm_code(r.get("ROAD_ROUTE_DRC"))
        drc_i = int(drc) if drc.isdigit() else 0
        if drc_i not in (0, 1, 2, 3):
            drc_i = 0
        # v4.4 수정: 원천 보호구역구분 2=어린이, 1=노인 → 내부 코드(1=어린이, 2=노인)로 바꿔 저장
        prt = norm_code(r.get("PRTCAREA_TYPE"))
        prt_src = int(prt) if prt.isdigit() else 0
        prt_i = {1: 2, 2: 1}.get(prt_src, 0)
        # v4.4: 구간단속 시점/종점이 위치구분 칸에 빠졌으면 안내 문구에서 보완
        if pos == 0 and "99" in toks:
            it = str(r.get("ITLPC") or "")
            if "구간단속" in it or "구간" in it:
                if "종점" in it:
                    pos = 2
                elif "시점" in it:
                    pos = 1
                if pos in (1, 2):
                    mask |= 4
        road_hash = fnv1a(r.get("ROAD_ROUTE_NM") or "")
        key = (round(lat, 6), round(lng, 6))
        c = by.get(key)
        if c is None:
            by[key] = {
                "lat": lat, "lng": lng, "limit": limit, "mask": mask, "pos": pos,
                "len": length_m, "dir": drc_i, "prt": prt_i, "roadHash": road_hash,
            }
        else:
            c["mask"] |= mask
            c["limit"] = max(c["limit"], limit)
            if pos and not c["pos"]:
                c["pos"] = pos
                c["len"] = length_m
            elif pos == c["pos"]:
                c["len"] = max(c["len"], length_m)
            if road_hash and not c["roadHash"]:
                c["roadHash"] = road_hash
            if prt_i and not c["prt"]:
                c["prt"] = prt_i
    recs = sorted(by.values(), key=lambda x: (x["lat"], x["lng"]))
    out = bytearray(b"KSC1")
    out += struct.pack("<BBHI", 1, 20, 0, len(recs))
    for c in recs:
        flags = 0
        if c["prt"] == 1:
            flags |= 1
        if c["prt"] == 2:
            flags |= 2
        out += struct.pack(
            "<iiHBBHBB I",
            int(round(c["lat"] * 1e7)), int(round(c["lng"] * 1e7)),
            c["limit"], c["mask"], c["pos"], c["len"], c["dir"], flags, c["roadHash"],
        )
    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    with gzip.GzipFile(OUT_PATH, "wb", compresslevel=9, mtime=0) as f:
        f.write(bytes(out))
    print(f"정제 {kept_rows}행 → 좌표 병합 {len(recs)}곳 → {OUT_PATH} ({os.path.getsize(OUT_PATH)} bytes)")
    print(f"제외: {skipped}")


if __name__ == "__main__":
    main()
