#!/usr/bin/env python3
# v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`): OpenFreeMap 스타일 포크 → Balni-Day / Balni-Night
#
# 출처: https://tiles.openfreemap.org/styles/liberty (43,311 B, sha256 40824546…ee2a)
#       https://tiles.openfreemap.org/styles/dark    (20,960 B, sha256 c90dbfd0…795e)
# 라이선스: OpenFreeMap 스타일 MIT (포크·수정·배포 가능) · 지도 데이터 ODbL 1.0 (© OpenStreetMap contributors)
# 데이터: OpenMapTiles 스키마 · Vector tiles https://tiles.openfreemap.org/planet (maxzoom 14)
#
# 사용: python3 tools/build_v100_styles.py <ofm_liberty.json> <ofm_dark.json>
#   → phone/src/main/assets/maplibre/balni_day_style.json · balni_night_style.json
import json, os, sys, hashlib

repo = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
out_dir = os.path.join(repo, "phone", "src", "main", "assets", "maplibre")
os.makedirs(out_dir, exist_ok=True)

liberty_path = sys.argv[1] if len(sys.argv) > 1 else "/workspace/tmp/v100/ofm_liberty.json"
dark_path = sys.argv[2] if len(sys.argv) > 2 else "/workspace/tmp/v100/ofm_dark.json"

with open(liberty_path, "rb") as f:
    raw = f.read()
    print("liberty sha256:", hashlib.sha256(raw).hexdigest(), len(raw))
    day = json.loads(raw)
with open(dark_path, "rb") as f:
    raw = f.read()
    print("dark sha256:", hashlib.sha256(raw).hexdigest(), len(raw))
    night = json.loads(raw)

SAFETY_POI_CLASSES = ["hospital", "police", "fire_station", "clinic", "townhall", "school", "ferry"]

# ── Balni-Day (liberty 기반) ────────────────────────────────────────────────
day["name"] = "Balni-Day"
layers = day["layers"]
by_id = {l["id"]: l for l in layers}


def set_paint(layer, **kv):
    l = by_id.get(layer)
    if l is None:
        return
    l.setdefault("paint", {})
    for k, v in kv.items():
        l["paint"][k] = v


# 배경: 눈부심을 줄인 따뜻한 회백색
set_paint("background", **{"background-color": "#f3efe9"})
# 도로 대비 상향 — 고속·간선을 밝고 또렷하게(경로 코어 #1E88E5 와 구분)
set_paint("road_motorway_casing", **{"line-color": "#a8530a"})
set_paint("road_motorway", **{"line-color": ["interpolate", ["linear"], ["zoom"], 5, "#e07412", 6, "#f28c1e"]})
set_paint("road_trunk_primary_casing", **{"line-color": "#b5732c"})
set_paint("road_trunk_primary", **{"line-color": "#ffcf85"})
set_paint("road_secondary_tertiary_casing", **{"line-color": "#c39a66"})
set_paint("road_secondary_tertiary", **{"line-color": "#ffe2ad"})
set_paint("road_link_casing", **{"line-color": "#b5732c"})
set_paint("road_link", **{"line-color": "#ffcf85"})
set_paint("road_motorway_link_casing", **{"line-color": "#a8530a"})
set_paint("road_motorway_link", **{"line-color": "#ffb65c"})
set_paint("highway-name-major", **{"text-color": "#3a4048", "text-halo-color": "#ffffff"})
set_paint("highway-name-minor", **{"text-color": "#4a5058"})

# POI 최소화 — 상점·음식점 등 시선 분산 라벨은 끄고, 안전 관련(병원·경찰·소방·보건·관공서·학교·항구)만 남긴다
for pid in ("poi_r20", "poi_r7", "poi_r1"):
    if pid in by_id:
        by_id[pid].setdefault("layout", {})["visibility"] = "none"
safety = {
    "id": "balni-poi-safety",
    "type": "symbol",
    "source": "openmaptiles",
    "source-layer": "poi",
    "minzoom": 15,
    "filter": ["all",
               ["match", ["geometry-type"], ["MultiPoint", "Point"], True, False],
               ["match", ["get", "class"], SAFETY_POI_CLASSES, True, False]],
    "layout": {
        "icon-image": ["get", "class"],
        "icon-size": 0.7,
        "text-anchor": "top",
        "text-field": ["case", ["has", "name:nonlatin"],
                       ["concat", ["get", "name:latin"], "\n", ["get", "name:nonlatin"]],
                       ["coalesce", ["get", "name_en"], ["get", "name"]]],
        "text-font": ["Noto Sans Regular"],
        "text-max-width": 9,
        "text-offset": [0, 0.6],
        "text-size": 12,
    },
    "paint": {"text-color": "#1a4f8b", "text-halo-color": "#ffffff", "text-halo-blur": 0.5, "text-halo-width": 1},
}
if not any(l["id"] == "balni-poi-safety" for l in layers):
    idx = max(i for i, l in enumerate(layers) if l["id"] in ("poi_r20", "poi_transit"))
    layers.insert(idx + 1, safety)
# 3D 건물 레이어(building-3d, fill-extrusion height=render_height)는 liberty 원본 그대로 유지

os.makedirs(out_dir, exist_ok=True)
day_path = os.path.join(out_dir, "balni_day_style.json")
with open(day_path, "w", encoding="utf-8") as f:
    json.dump(day, f, ensure_ascii=False, separators=(",", ":"))
print("wrote", day_path, os.path.getsize(day_path), "bytes,", len(day["layers"]), "layers")

# ── Balni-Night (dark 기반) ─────────────────────────────────────────────────
night["name"] = "Balni-Night"
nlayers = night["layers"]
nby = {l["id"]: l for l in nlayers}


def set_npaint(layer, **kv):
    l = nby.get(layer)
    if l is None:
        return
    l.setdefault("paint", {})
    for k, v in kv.items():
        l["paint"][k] = v


# 배경 rgb(12,12,12) 유지 · 도로 식별력 상향(dark 원본은 고속도로 내부가 거의 검정)
set_npaint("highway_motorway_casing", **{"line-color": "rgba(150,160,175,0.95)"})
set_npaint("highway_motorway_inner", **{"line-color": ["interpolate", ["linear"], ["zoom"], 5.8, "hsla(0,0%,70%,0.85)", 6, "#9aa5b3"]})
set_npaint("highway_motorway_subtle", **{"line-color": "#4a5563"})
set_npaint("highway_major_casing", **{"line-color": "rgba(120,130,145,0.9)"})
set_npaint("highway_major_inner", **{"line-color": "hsl(0,0%,48%)"})
set_npaint("highway_major_subtle", **{"line-color": "#566070"})
set_npaint("highway_minor", **{"line-color": "#3a434e", "line-opacity": 0.95})
set_npaint("highway_path", **{"line-color": "rgb(45,52,62)"})
set_npaint("building", **{"fill-color": "rgb(24,28,34)", "fill-outline-color": "rgb(58,66,78)"})
set_npaint("water", **{"fill-color": "rgb(16,28,40)"})
set_npaint("water_name", **{"text-color": "hsl(0,0%,55%)"})
set_npaint("highway_name_other", **{"text-color": "rgba(150,160,172,1)", "text-halo-color": "rgba(0,0,0,1)"})
set_npaint("highway_name_motorway", **{"text-color": "hsl(0,0%,68%)"})
for pl in ("place_other", "place_suburb", "place_village", "place_town", "place_city", "place_city_large", "place_state"):
    set_npaint(pl, **{"text-color": "rgb(170,182,196)"})

# 3D 건물 — dark 원본에 없는 fill-extrusion 을 추가(높이 상한 80m: 초고층이 시야를 막지 않게)
if not any(l["id"] == "balni-building-3d" for l in nlayers):
    b3d = {
        "id": "balni-building-3d",
        "type": "fill-extrusion",
        "source": "openmaptiles",
        "source-layer": "building",
        "minzoom": 14,
        "filter": ["!", ["has", "hide_3d"]],
        "paint": {
            "fill-extrusion-base": ["get", "render_min_height"],
            "fill-extrusion-height": ["min", ["get", "render_height"], 80],
            "fill-extrusion-color": "#20242b",
            "fill-extrusion-opacity": 0.55,
        },
    }
    bidx = next(i for i, l in enumerate(nlayers) if l["id"] == "building")
    nlayers.insert(bidx + 1, b3d)

night_path = os.path.join(out_dir, "balni_night_style.json")
with open(night_path, "w", encoding="utf-8") as f:
    json.dump(night, f, ensure_ascii=False, separators=(",", ":"))
print("wrote", night_path, os.path.getsize(night_path), "bytes,", len(night["layers"]), "layers")
