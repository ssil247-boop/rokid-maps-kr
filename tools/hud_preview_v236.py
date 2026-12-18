#!/usr/bin/env python3
"""
v3.6 안경 HUD 예상화면 렌더러 (480x640) — **하단 3분할 AR HUD + 이동 수단 아이콘(사람·버스·지하철·차량)
+ 대중교통 실시간 도착 한 줄**.

HudView.kt / HudRenderPolicy.kt 의 v3.5 규칙을 같은 상수·같은 좌표로 재현한다:
  - 상단 2/3 완전 비움 (검정), 하단 1/3 3열 (v3.0/v3.2 구도 유지)
  - 왼쪽: 원형 속도 게이지·제한속도 표지·**구간 아이콘**+도착 예정 시각
      · 차량 `driving` → 승용차
      · 도보 `walking` → **사람 걷는 모양**
      · 버스 `bus` → **버스**
      · 지하철 `subway` → **지하철**
  - 가운데 맨 아래(v3.5 새 줄): **실시간 도착 한 줄** `72번 · 3분 후 도착` / `1호선 인천행 · 2분 후`
  - 오른쪽: 초미니 경로 지도 · 끝: `[ 3분할 ]` 모드 표시 + 최소 상태줄.

사용:
  python3 tools/hud_preview_v235.py screenshots/preview_glasses_v3_6.png
"""
import io
import math
import os
import sys
import urllib.request

import numpy as np
from PIL import Image, ImageDraw, ImageFont

TILE = 256
ACCENT = (0, 255, 102)      # #00FF66
BODY = (0, 204, 0)          # #00CC00
DIM_TEXT = (0, 136, 0)      # #008800
DARK = (0, 68, 0)           # #004400
LANE_ON = (0, 255, 102)     # #00FF66
LANE_OFF = (42, 122, 69)    # #2A7A45
DIM_MAJOR = (0, 132, 56)
DIM_MINOR = (0, 62, 28)
FONT = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
FONT_B = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Bold.ttf"
FONT_B2 = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"

# HudRenderPolicy v3.0 ~ v3.2 상수 (480x640 -> 가운데 구역 배율 1.0)
TOP_FRACTION = 2.0 / 3.0
LEFT_FRACTION = 0.28
RIGHT_FRACTION = 0.28
STATUS_LINE_H = 16
GAUGE_DIAMETER = 68
GAUGE_STROKE = 3.5
GAUGE_STROKE_BOLD = 6.5
GAUGE_CX = 46
GAUGE_CY = 52
GAUGE_START = 135
GAUGE_SWEEP_MAX = 270
GAUGE_DEFAULT_MAX_KMH = 120
GAUGE_LIMIT_FILL = 1.25
LIMIT_DIAMETER = 28
LIMIT_STROKE = 2
LIMIT_STROKE_BOLD = 4
LIMIT_MARGIN = 6
ETA_HEIGHT = 26
ETA_TOP = 104
ETA_CAR_W = 26
ETA_TEXT_SIZE = 20
LANE_CELL_W = 26
LANE_ROW_H = 28
LANE_LABEL_TOP = 2
LANE_LABEL_H = 16
LANE_LABEL_TEXT_SIZE = 13
LANE_TOP = 20
LANE_UNDERLINE_H = 3
LANE_UNDERLINE_INSET = 2
LANE_UNDERLINE_GAP = 0.5
LANE_ACTIVE_STROKE = 4.2
LANE_INACTIVE_STROKE = 2.0
MANEUVER_TOP = 52
MANEUVER_H = 50
MANEUVER_ICON = 46
DIST_TEXT_SIZE = 32
ROAD_TOP = 108
ROAD_H = 24
ROAD_TEXT_SIZE = 20
BADGE_TOP = 136
BADGE_H = 18
BADGE_TEXT_SIZE = 12
BADGE_PAD_X = 5
NEXT_TURN_TOP = 159
NEXT_TURN_H = 20
NEXT_TURN_TEXT_SIZE = 14
NEXT_TURN_ARROW = 16
NEXT_TURN_MAX_M = 400
# v3.5: 대중교통 실시간 도착 한 줄 (가운데 구역 맨 아래 · 다다음 회전 예고 아래)
TRANSIT_ARRIVAL_TOP = 179
TRANSIT_ARRIVAL_H = 18
TRANSIT_ARRIVAL_TEXT_SIZE = 13
MAP_MARGIN = 4
MAP_ZOOM = 16
MAP_SCALE = 0.7
MAP_ROUTE_STROKE = 5.5
MAP_CAR_SIZE = 15


def font(size, bold=False):
    for p in ([FONT_B, FONT_B2] if bold else [FONT]) + [FONT_B2, FONT]:
        try:
            return ImageFont.truetype(p, int(size))
        except Exception:
            continue
    return ImageFont.load_default()


def deg2tile(lat, lng, z):
    n = 2 ** z
    x = (lng + 180.0) / 360.0 * n
    rad = math.radians(lat)
    y = (1.0 - math.log(math.tan(rad) + 1.0 / math.cos(rad)) / math.pi) / 2.0 * n
    return x, y


def fetch_tile(z, x, y):
    cache = "/workspace/tmp/v230_tiles"
    os.makedirs(cache, exist_ok=True)
    n = 2 ** z
    path = os.path.join(cache, f"{z}_{x % n}_{y}.png")
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return Image.open(path).convert("RGB")
    url = f"https://tile.openstreetmap.org/{z}/{x % n}/{y}.png"
    req = urllib.request.Request(url, headers={"User-Agent": "BalniHudMapsPreview/3.2 (verification)"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = resp.read()
    open(path, "wb").write(data)
    return Image.open(io.BytesIO(data)).convert("RGB")


def road_mask(img):
    a = np.asarray(img).astype(np.int32)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    mn = np.minimum(np.minimum(r, g), b)
    mx = np.maximum(np.maximum(r, g), b)
    white = (mn >= 232) & ((mx - mn) <= 7)
    yellow = (r >= 243) & (g >= 244) & (b >= 150) & (b <= 205)
    orange = (r >= 244) & (g >= 190) & (g <= 235) & (b >= 140) & (b <= 195)
    major = (r >= 244) & (g >= 150) & (g <= 199) & (b >= 130) & (b <= 180)
    pink = (r >= 215) & (r <= 246) & (g >= 120) & (g <= 168) & (b >= 140) & (b <= 190)
    return white, (yellow | orange | major | pink)


def road_layer(img):
    """v2.18 도로 단선 — 건물 없이 도로 가장자리 1px 만. (majorOnly=true)"""
    white, major = road_mask(img)
    layer = np.zeros((TILE, TILE, 3), dtype=np.uint8)

    def edges(mask):
        e = np.zeros_like(mask)
        e[1:, :] |= mask[:-1, :] & ~mask[1:, :]
        e[:, 1:] |= mask[:, :-1] & ~mask[:, 1:]
        e[:-1, :] |= mask[1:, :] & ~mask[:-1, :]
        e[:, :-1] |= mask[:, 1:] & ~mask[:, :-1]
        return e

    em = edges(major)
    ew = edges(white)
    layer[ew] = DIM_MINOR
    layer[em] = DIM_MAJOR
    return Image.fromarray(layer)


def render_mini_map(lat, lng, mw, mh):
    zoom = MAP_ZOOM
    scale = MAP_SCALE
    fx, fy = deg2tile(lat, lng, zoom)
    gpx, gpy = fx * TILE, fy * TILE
    out = Image.new("RGB", (int(mw) + 2, int(mh) + 2), (0, 0, 0))
    span = int(max(mw, mh) / (TILE * scale)) + 2
    ts = int(round(TILE * scale))
    cx_tile = int(gpx // TILE)
    cy_tile = int(gpy // TILE)
    for dty in range(-span, span + 1):
        for dtx in range(-span, span + 1):
            tx, ty = cx_tile + dtx, cy_tile + dty
            if ty < 0 or ty >= 2 ** zoom:
                continue
            try:
                img = fetch_tile(zoom, tx, ty)
            except Exception as exc:
                print(f"tile {zoom}/{tx}/{ty} 실패: {exc}")
                continue
            layer = road_layer(img).resize((ts, ts), Image.BILINEAR)
            sx = int(round((tx * TILE - gpx) * scale + mw / 2))
            sy = int(round((ty * TILE - gpy) * scale + mh / 2))
            out.paste(layer, (sx, sy))
    return out, gpx, gpy, zoom, scale


def project(lat, lng, gpx, gpy, scale, cx, cy, zoom=MAP_ZOOM):
    px, py = deg2tile(lat, lng, zoom)
    return (px * TILE - gpx) * scale + cx, (py * TILE - gpy) * scale + cy


def point_along(lat, lng, route, ahead_m):
    """route: [(lat,lng)...] — 현재 위치에서 경로를 따라 ahead_m 앞의 점."""
    def dist(a, b):
        dlat = (b[0] - a[0]) * 111320.0
        dlng = (b[1] - a[1]) * 111320.0 * math.cos(math.radians((a[0] + b[0]) / 2))
        return math.hypot(dlat, dlng)

    remain = ahead_m
    for i in range(len(route) - 1):
        a, b = route[i], route[i + 1]
        seg = dist(a, b)
        if remain <= seg and seg > 0:
            t = remain / seg
            return a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t
        remain -= seg
    return route[-1]


def gauge_sweep(speed_kmh, limit):
    mx = limit * GAUGE_LIMIT_FILL if limit and limit > 0 else GAUGE_DEFAULT_MAX_KMH
    return GAUGE_SWEEP_MAX * max(0.0, min(1.0, speed_kmh / mx))


def draw_car_icon(draw, cx, cy, size, color=ACCENT):
    left, right = cx - size / 2, cx + size / 2
    top = cy - size * 0.02
    bottom = cy + size * 0.26
    w = 2
    draw.rounded_rectangle([left, top, right, bottom], radius=3, outline=color, width=w)
    draw.line([(left + size * 0.16, top), (left + size * 0.30, top - size * 0.28),
               (right - size * 0.30, top - size * 0.28), (right - size * 0.16, top)],
              fill=color, width=w, joint="curve")
    r = size * 0.10
    for wx in (left + size * 0.24, right - size * 0.24):
        draw.ellipse([wx - r, bottom - r, wx + r, bottom + r], outline=color, width=w)


def draw_walk_icon(draw, cx, cy, size, color=ACCENT):
    """v3.5: 사람 걷는 아이콘 — Material `directions_walk` 스타일 보행자.
    채운 둥근 머리 + 앞으로 기운 굵은 상체 + 굽힌 앞팔·뒷팔 + 무릎 굽힌 앞다리·뒷다리."""
    u = size / 24.0
    gx = lambda g: cx + (g - 12.0) * u
    gy = lambda g: cy + (g - 12.0) * u

    def stroke(width_units):
        return max(2, int(round(width_units * u)))

    def path(points, width_units):
        w = stroke(width_units)
        pts = [(gx(x), gy(y)) for x, y in points]
        draw.line(pts, fill=color, width=w, joint="curve")
        # 둥근 끝(Cap.ROUND) — 꼭짓점과 양 끝에 원을 채운다
        r = w / 2.0
        for (px, py) in pts:
            draw.ellipse([px - r, py - r, px + r, py + r], fill=color)

    # 머리 (채운 원)
    hr = 2.2 * u
    hx, hy = gx(13.6), gy(4.4)
    draw.ellipse([hx - hr, hy - hr, hx + hr, hy + hr], fill=color)
    # 상체 — 앞으로 살짝 기운 굵은 선
    path([(13.4, 8.2), (12.2, 14.0)], 2.4)
    # 앞팔·뒷팔 — 팔꿈치를 살짝 굽혀 앞뒤로 흔드는 모양
    path([(13.1, 9.2), (15.2, 10.2), (16.2, 12.4)], 2.0)
    path([(12.7, 9.2), (10.4, 10.4), (9.2, 12.4)], 2.0)
    # 앞다리·뒷다리 — 무릎을 살짝 굽혀 힘있게 내딛는 자세
    path([(12.4, 13.8), (14.8, 16.8), (15.6, 21.0)], 2.3)
    path([(11.8, 14.2), (9.4, 16.4), (7.8, 20.4)], 2.3)


def draw_bus_icon(draw, cx, cy, size, color=ACCENT):
    """v3.5: 버스 아이콘 — 둥근 차체·앞유리 띠·아래 두 바퀴."""
    w = 2
    left, right = cx - size * 0.44, cx + size * 0.44
    top, bottom = cy - size * 0.34, cy + size * 0.20
    draw.rounded_rectangle([left, top, right, bottom], radius=3, outline=color, width=w)
    wy = top + (bottom - top) * 0.42
    draw.line([(left + 2.5, wy), (right - 2.5, wy)], fill=color, width=w)
    wr = size * 0.095
    for wx in (left + size * 0.24, right - size * 0.24):
        cyw = bottom + wr * 0.5
        draw.ellipse([wx - wr, cyw - wr, wx + wr, cyw + wr], outline=color, width=w)


def draw_subway_icon(draw, cx, cy, size, color=ACCENT):
    """v3.5: 지하철 아이콘 — 좁은 차체·앞창·아래 두 등·선로."""
    w = 2
    left, right = cx - size * 0.34, cx + size * 0.34
    top, bottom = cy - size * 0.36, cy + size * 0.16
    draw.rounded_rectangle([left, top, right, bottom], radius=4, outline=color, width=w)
    draw.rounded_rectangle([left + size * 0.10, top + size * 0.10, right - size * 0.10, top + size * 0.34],
                           radius=1.5, outline=color, width=w)
    lr = size * 0.055
    for lx in (left + size * 0.16, right - size * 0.16):
        ly = bottom - size * 0.10
        draw.ellipse([lx - lr, ly - lr, lx + lr, ly + lr], outline=color, width=w)
    draw.line([(left - size * 0.06, bottom + size * 0.16), (right + size * 0.06, bottom + size * 0.16)], fill=color, width=w)
    draw.line([(left + size * 0.06, bottom + size * 0.28), (right - size * 0.06, bottom + size * 0.28)], fill=color, width=w)


def draw_mode_icon(draw, cx, cy, size, icon, color=ACCENT):
    if icon == "walk":
        draw_walk_icon(draw, cx, cy, size, color)
    elif icon == "bus":
        draw_bus_icon(draw, cx, cy, size, color)
    elif icon == "subway":
        draw_subway_icon(draw, cx, cy, size, color)
    else:
        draw_car_icon(draw, cx, cy, size, color)


def _draw_lane_arrow_unit(draw, cx, cy, shape, color, stroke_w):
    lw = max(1, int(round(stroke_w)))
    if shape in ("L", "R"):
        s = -1 if shape == "L" else 1
        draw.line([(cx - s * 5, cy + 10), (cx - s * 5, cy - 1), (cx + s * 4, cy - 1)], fill=color, width=lw, joint="curve")
        draw.polygon([(cx + s * 11, cy - 1), (cx + s * 2.5, cy - 7.5), (cx + s * 2.5, cy + 5.5)], fill=color)
    elif shape == "U":
        draw.line([(cx + 5, cy + 10), (cx + 5, cy - 4), (cx - 4, cy - 4), (cx - 4, cy + 2)], fill=color, width=lw, joint="curve")
        draw.polygon([(cx - 4, cy + 9), (cx - 9, cy + 1), (cx + 1, cy + 1)], fill=color)
    else:
        draw.line([(cx, cy + 10), (cx, cy - 5)], fill=color, width=lw)
        draw.polygon([(cx, cy - 11), (cx - 6, cy - 2), (cx + 6, cy - 2)], fill=color)


def cell_chars(code):
    """LaneGuidePolicy.cellChars 와 같은 규칙 — 복합 코드 SR → [S, R]."""
    v = str(code).strip().upper()
    if not v or v == "-":
        return []
    return [c for c in "SLRU" if c in v]


def draw_lane_arrow(draw, cx, cy, code, color, stroke_w):
    """v3.6: 겸용 차선(SR 등)은 두 화살표를 작게 나란히 그린다."""
    chars = cell_chars(code)
    if not chars:
        return
    if len(chars) == 1:
        _draw_lane_arrow_unit(draw, cx, cy, chars[0], color, stroke_w)
        return
    spacing = 5.8
    start_x = cx - spacing * (len(chars) - 1) / 2
    for i, c in enumerate(chars):
        _draw_lane_arrow_scaled(draw, start_x + spacing * i, cy, c, color, max(1, stroke_w * 0.62), 0.62)


def _draw_lane_arrow_scaled(draw, cx, cy, shape, color, stroke_w, scale):
    # 작은 화살표 하나 — 좌표를 scale 배로 줄여 그린다
    def P(x, y):
        return (cx + x * scale, cy + y * scale)
    lw = max(1, int(round(stroke_w)))
    if shape in ("L", "R"):
        s = -1 if shape == "L" else 1
        draw.line([P(-s * 5, 10), P(-s * 5, -1), P(s * 4, -1)], fill=color, width=lw, joint="curve")
        draw.polygon([P(s * 11, -1), P(s * 2.5, -7.5), P(s * 2.5, 5.5)], fill=color)
    elif shape == "U":
        draw.line([P(5, 10), P(5, -4), P(-4, -4), P(-4, 2)], fill=color, width=lw, joint="curve")
        draw.polygon([P(-4, 9), P(-9, 1), P(1, 1)], fill=color)
    else:
        draw.line([P(0, 10), P(0, -5)], fill=color, width=lw)
        draw.polygon([P(0, -11), P(-6, -2), P(6, -2)], fill=color)


def draw_maneuver(draw, cx, cy, size, kind, color=ACCENT):
    lw = max(2, int(round(size * 0.14)))
    if kind == "left":
        draw.line([(cx + size * 0.26, cy + size * 0.46), (cx + size * 0.26, cy - size * 0.14),
                   (cx - size * 0.20, cy - size * 0.14)], fill=color, width=lw, joint="curve")
        tip = (cx - size * 0.46, cy - size * 0.14)
        draw.polygon([tip, (tip[0] + size * 0.22, tip[1] - size * 0.17), (tip[0] + size * 0.22, tip[1] + size * 0.17)],
                     fill=color)
    elif kind == "right":
        draw.line([(cx - size * 0.26, cy + size * 0.46), (cx - size * 0.26, cy - size * 0.14),
                   (cx + size * 0.20, cy - size * 0.14)], fill=color, width=lw, joint="curve")
        tip = (cx + size * 0.46, cy - size * 0.14)
        draw.polygon([tip, (tip[0] - size * 0.22, tip[1] - size * 0.17), (tip[0] - size * 0.22, tip[1] + size * 0.17)],
                     fill=color)
    elif kind == "uturn":
        r = size * 0.25
        top_y = cy - size * 0.06
        draw.line([(cx + r, cy + size * 0.46), (cx + r, top_y)], fill=color, width=lw)
        draw.arc([cx - r, top_y - r, cx + r, top_y + r], 180, 360, fill=color, width=lw)
        draw.line([(cx - r, top_y), (cx - r, cy + size * 0.2)], fill=color, width=lw)
        draw.polygon([(cx - r, cy + size * 0.44), (cx - r - size * 0.19, cy + size * 0.20),
                      (cx - r + size * 0.19, cy + size * 0.20)], fill=color)
    else:
        top_y = cy - size * 0.46
        bot_y = cy + size * 0.46
        head_base = top_y + size * 0.30
        draw.line([(cx, bot_y), (cx, head_base)], fill=color, width=lw)
        draw.polygon([(cx, top_y), (cx - size * 0.24, head_base), (cx + size * 0.24, head_base)], fill=color)


def lane_label(codes, maneuver=""):
    """LaneGuidePolicy.laneSummaryLabel 과 같은 규칙 (v3.6: 복합 코드·직진 문구)."""
    nums = [i + 1 for i, c in enumerate(codes) if any(ch in "LRUS" for ch in str(c).upper())]
    if not nums:
        return ""
    if "straight" in maneuver.lower():
        return "모든 차로 직진" if len(nums) == len(codes) else "직진 가능 차로"
    first, last, n, total = nums[0], nums[-1], len(nums), len(codes)
    contiguous = nums == list(range(first, last + 1))
    if not contiguous:
        return "·".join(str(x) for x in nums) + "차로"
    if first == 1 and last == total:
        return "1개 차로" if total == 1 else f"전체 {n}개 차로"
    if first == 1:
        return f"왼쪽 {n}개 차로"
    if last == total:
        return f"오른쪽 {n}개 차로"
    if first == last:
        return f"{first}차로"
    return f"{first}·{last}차로"


def underline_runs(codes):
    runs, start = [], -1
    for i, c in enumerate(codes):
        if any(ch in "LRUS" for ch in str(c).upper()):
            if start < 0:
                start = i
        elif start >= 0:
            runs.append((start, i - 1))
            start = -1
    if start >= 0:
        runs.append((start, len(codes) - 1))
    return runs


def render_triple(
    w, h, center, route, turn_point=None, camera_dist=None,
    speed=42, limit=50, over=False, bright=True, eta_text="20:56",
    lanes=(), maneuver="right", distance_text="280m",
    road_text="", badges=(), idle=False,
    inverted_badges=0, mode_label="[ 3분할 ]",
    next_turn=None, icon="car", arrival_text="",
):
    frame = Image.new("RGB", (w, h), (0, 0, 0))
    draw = ImageDraw.Draw(frame)
    top = h * TOP_FRACTION
    bottom = h - STATUS_LINE_H
    left_zone = (0, top, w * LEFT_FRACTION, bottom)
    center_zone = (w * LEFT_FRACTION, top, w * (1 - RIGHT_FRACTION), bottom)
    right_zone = (w * (1 - RIGHT_FRACTION), top, w, bottom)
    cz_cx = (center_zone[0] + center_zone[2]) / 2

    # ── 왼쪽: 속도 아크 게이지 ───────────────────────────────────────────
    accent = ACCENT if (not over or bright) else BODY
    gx = left_zone[0] + GAUGE_CX
    gy = left_zone[1] + GAUGE_CY
    r = GAUGE_DIAMETER / 2
    inset = GAUGE_STROKE_BOLD / 2
    arc_box = [gx - r + inset, gy - r + inset, gx + r - inset, gy + r - inset]
    draw.arc(arc_box, GAUGE_START, GAUGE_START + GAUGE_SWEEP_MAX, fill=DARK, width=int(round(GAUGE_STROKE)))
    sweep = gauge_sweep(speed, limit if limit > 0 else -1)
    if sweep > 0:
        sw = int(round(GAUGE_STROKE_BOLD if (over and bright) else GAUGE_STROKE))
        draw.arc(arc_box, GAUGE_START, GAUGE_START + sweep, fill=accent, width=sw)
    num_size = 21 if len(str(speed)) >= 3 else 27
    draw.text((gx, gy - 5), str(speed), fill=accent, font=font(num_size, bold=(not over or bright)), anchor="mm")
    draw.text((gx, gy + 14), "km/h", fill=(0, 136, 0), font=font(9), anchor="mm")

    # 원형 제한속도 표지 (오른쪽 위)
    lr_r = LIMIT_DIAMETER / 2
    lcx = left_zone[2] - LIMIT_MARGIN - lr_r
    lcy = left_zone[1] + LIMIT_MARGIN + lr_r
    stroke_l = LIMIT_STROKE_BOLD if (over and bright) else LIMIT_STROKE
    ring_col = ACCENT if (over and bright) else BODY
    rad = lr_r - stroke_l / 2
    draw.ellipse([lcx - rad, lcy - rad, lcx + rad, lcy + rad], outline=ring_col,
                 width=int(round(stroke_l if stroke_l >= 2 else 2)))
    lim_text = str(limit) if limit and limit > 0 else "--"
    lim_col = (0, 136, 0) if not (limit and limit > 0) else (ACCENT if (over and bright) else BODY)
    draw.text((lcx, lcy), lim_text, fill=lim_col,
              font=font(11 if len(lim_text) >= 3 else 14, bold=(over and bright)), anchor="mm")

    # v3.5: 구간 아이콘(차량·사람·버스·지하철) + 도착 예정 시각
    eta_top = left_zone[1] + ETA_TOP
    eta_cy = eta_top + ETA_HEIGHT / 2
    draw_mode_icon(draw, left_zone[0] + 6 + ETA_CAR_W / 2, eta_cy, ETA_CAR_W, icon)
    draw.text((left_zone[0] + 6 + ETA_CAR_W + 5, eta_cy), eta_text, fill=ACCENT,
              font=font(ETA_TEXT_SIZE, bold=True), anchor="lm")

    # ── 가운데: 차선 요약 라벨 + 화살표 + 밑줄 바 (차량 주행에서만) ─────────
    codes = []
    for c in (lanes or []):
        v = str(c).strip().upper()
        if not v or v == "-":
            codes.append("-")
        else:
            chars = [ch for ch in "SLRU" if ch in v]
            codes.append("".join(chars) if chars else "-")
    codes = codes[:5]
    if codes and not idle and icon == "car":
        # ① v3.2 차선 요약 라벨 — 차선 화살표 바로 위
        label = lane_label(codes, maneuver)
        if label:
            lab_top = center_zone[1] + LANE_LABEL_TOP
            lab_cy = lab_top + LANE_LABEL_H / 2
            draw.text((cz_cx, lab_cy), label, fill=ACCENT,
                      font=font(LANE_LABEL_TEXT_SIZE, bold=True), anchor="mm")

        n = len(codes)
        row_w = n * LANE_CELL_W
        row_left = cz_cx - row_w / 2
        row_top = center_zone[1] + LANE_TOP
        row_bot = row_top + LANE_ROW_H
        for i, code in enumerate(codes):
            ccx = row_left + i * LANE_CELL_W + LANE_CELL_W / 2
            ccy = row_top + LANE_ROW_H / 2
            active = any(ch in "LRUS" for ch in code)
            shape = code if active else "S"
            draw_lane_arrow(draw, ccx, ccy, shape, LANE_ON if active else LANE_OFF,
                            LANE_ACTIVE_STROKE if active else LANE_INACTIVE_STROKE)
        # ② v3.2 권장 차선 아래 굵은 밝은 초록 밑줄 바 (3px)
        bar_bot = row_bot - LANE_UNDERLINE_GAP
        bar_top = bar_bot - LANE_UNDERLINE_H
        for (a, b) in underline_runs(codes):
            x0 = row_left + a * LANE_CELL_W + LANE_UNDERLINE_INSET
            x1 = row_left + (b + 1) * LANE_CELL_W - LANE_UNDERLINE_INSET
            draw.rounded_rectangle([x0, bar_top, x1, bar_bot], radius=1.5, fill=LANE_ON)

    man_top = center_zone[1] + MANEUVER_TOP
    man_bot = man_top + MANEUVER_H
    man_cy = (man_top + man_bot) / 2

    if idle:
        # 안내 없음 — 가운데 구역에만 짧게 브랜드 표시
        draw.text((cz_cx, man_cy - 6), "Balni 내비", fill=ACCENT, font=font(24, bold=True), anchor="mm")
        draw.text((cz_cx, man_bot + 18), "안전운전 중", fill=BODY, font=font(13), anchor="mm")
    else:
        # 회전 아이콘 + 남은 거리
        dist_font = font(DIST_TEXT_SIZE, bold=True)
        dist_w = draw.textlength(distance_text, font=dist_font) if distance_text else 0
        group_w = MANEUVER_ICON + (8 + dist_w if dist_w > 0 else 0)
        start_x = cz_cx - group_w / 2
        draw_maneuver(draw, start_x + MANEUVER_ICON / 2, man_cy, MANEUVER_ICON, maneuver)
        if dist_w > 0:
            draw.text((start_x + MANEUVER_ICON + 8, man_cy), distance_text, fill=ACCENT,
                      font=dist_font, anchor="lm")

        # 도로/진입 안내명 한 줄
        road_cy = center_zone[1] + ROAD_TOP + ROAD_H / 2
        if road_text:
            draw.text((cz_cx, road_cy), road_text, fill=ACCENT, font=font(ROAD_TEXT_SIZE, bold=True), anchor="mm")

        # 배지 줄
        if badges:
            bx = center_zone[0] + 4
            by_top = center_zone[1] + BADGE_TOP
            row_right = center_zone[2] - 4
            for bi, badge in enumerate(badges):
                bw = len(badge) * BADGE_TEXT_SIZE + 2 * BADGE_PAD_X
                if bx + bw > row_right + 0.01:
                    break
                inverted = bi < inverted_badges
                if inverted:
                    draw.rectangle([bx, by_top, bx + bw, by_top + BADGE_H], fill=ACCENT)
                    tcol = (0, 0, 0)
                else:
                    draw.rounded_rectangle([bx, by_top, bx + bw, by_top + BADGE_H], radius=3, outline=ACCENT, width=2)
                    tcol = ACCENT
                draw.text((bx + BADGE_PAD_X, by_top + BADGE_H / 2), badge, fill=tcol,
                          font=font(BADGE_TEXT_SIZE, bold=True), anchor="lm")
                bx += bw + 4

        # ③ v3.2 가까운 다다음 회전 예고 — `이어서 110m ↰` (배지 줄 아래)
        if next_turn is not None:
            nt_dist, nt_kind = next_turn
            if 0 <= nt_dist <= NEXT_TURN_MAX_M and nt_kind:
                nt_text = f"이어서 {nt_dist}m"
                nt_font = font(NEXT_TURN_TEXT_SIZE, bold=True)
                tw = draw.textlength(nt_text, font=nt_font)
                gw = tw + 4 + NEXT_TURN_ARROW
                sx = cz_cx - gw / 2
                nt_cy = center_zone[1] + NEXT_TURN_TOP + NEXT_TURN_H / 2
                draw.text((sx, nt_cy), nt_text, fill=BODY, font=nt_font, anchor="lm")
                draw_maneuver(draw, sx + tw + 4 + NEXT_TURN_ARROW / 2, nt_cy, NEXT_TURN_ARROW, nt_kind, ACCENT)

    # v3.5: 대중교통 실시간 도착 한 줄 — 가운데 구역 맨 아래(다다음 회전 예고 아래·상태줄 위)
    if arrival_text and not idle:
        ar_cy = center_zone[1] + TRANSIT_ARRIVAL_TOP + TRANSIT_ARRIVAL_H / 2
        draw.text((cz_cx, ar_cy), arrival_text, fill=ACCENT,
                  font=font(TRANSIT_ARRIVAL_TEXT_SIZE, bold=True), anchor="mm")

    # ── 오른쪽: 초미니 지도 ─────────────────────────────────────────────
    mx0 = right_zone[0] + 2
    my0 = right_zone[1] + MAP_MARGIN
    mx1 = w - MAP_MARGIN
    my1 = right_zone[3] - MAP_MARGIN
    mw, mh = mx1 - mx0, my1 - my0
    mm, gpx, gpy, zoom, scale = render_mini_map(center[0], center[1], mw, mh)
    mm = mm.crop((0, 0, int(mw), int(mh)))
    frame.paste(mm, (int(mx0), int(my0)))
    mcx, mcy = mx0 + mw / 2, my0 + mh / 2
    # 경로선·점·화살표는 **지도 사각형 안으로 자른다**(HudView 의 canvas.clipRect 와 같다) —
    # 경로선이 지도 위쪽으로 넘쳐 상단 2/3 를 침범하지 않게 RGBA 덮개에 그려 잘라 붙인다.
    ov = Image.new("RGBA", (int(mw), int(mh)), (0, 0, 0, 0))
    od = ImageDraw.Draw(ov)
    ox, oy = int(mx0), int(my0)
    to_ov = lambda sx, sy: (sx - ox, sy - oy)
    if not idle and len(route) >= 2:
        pts = [to_ov(*project(p[0], p[1], gpx, gpy, scale, mcx, mcy)) for p in route]
        od.line(pts, fill=ACCENT + (255,), width=int(round(MAP_ROUTE_STROKE)), joint="curve")
    if camera_dist is not None and not idle and len(route) >= 2:
        clat, clng = point_along(center[0], center[1], route, camera_dist)
        sx, sy = to_ov(*project(clat, clng, gpx, gpy, scale, mcx, mcy))
        od.ellipse([sx - 6.5, sy - 6.5, sx + 6.5, sy + 6.5], outline=ACCENT + (255,), width=2)
        od.ellipse([sx - 2.8, sy - 2.8, sx + 2.8, sy + 2.8], fill=ACCENT + (255,))
    if turn_point is not None:
        sx, sy = to_ov(*project(turn_point[0], turn_point[1], gpx, gpy, scale, mcx, mcy))
        od.ellipse([sx - 4.5, sy - 4.5, sx + 4.5, sy + 4.5], outline=BODY + (255,), width=2)
    # 내 차 화살표
    cs = MAP_CAR_SIZE
    ccx, ccy = to_ov(mcx, mcy)
    od.polygon([(ccx, ccy - cs * 0.62), (ccx - cs * 0.42, ccy + cs * 0.5),
                (ccx, ccy + cs * 0.2), (ccx + cs * 0.42, ccy + cs * 0.5)], fill=ACCENT + (255,))
    frame.paste(ov, (ox, oy), ov)

    # ── 맨 아래 최소 상태줄 + 모드 표시 ──────────────────────────────────
    sy = h - 4
    draw.text((6, sy), "BT:연결  WiFi:연결  BAT:86%  GPS:양호", fill=DIM_TEXT, font=font(9), anchor="ls")
    draw.text((w - 6, sy), mode_label, fill=DIM_TEXT, font=font(9), anchor="rs")
    return frame


def element_rects(w, h, lane_count=4):
    """HudRenderPolicy.tripleElementRects 와 같은 좌표 (단위 px)."""
    top = h * TOP_FRACTION
    bottom = h - STATUS_LINE_H
    left_r = w * LEFT_FRACTION
    right_l = w * (1 - RIGHT_FRACTION)
    cz_l, cz_r = left_r, right_l
    cz_cx = (cz_l + cz_r) / 2
    rects = []
    rects.append(("gauge", [left_r * 0 + GAUGE_CX - GAUGE_DIAMETER / 2, top + GAUGE_CY - GAUGE_DIAMETER / 2,
                            GAUGE_CX + GAUGE_DIAMETER / 2, top + GAUGE_CY + GAUGE_DIAMETER / 2]))
    lr = LIMIT_DIAMETER / 2
    lim_right = left_r - LIMIT_MARGIN
    lim_top = top + LIMIT_MARGIN
    rects.append(("limit", [lim_right - 2 * lr, lim_top, lim_right, lim_top + 2 * lr]))
    rects.append(("eta", [left_r * 0 + 6, top + ETA_TOP, left_r - 4, top + ETA_TOP + ETA_HEIGHT]))
    rects.append(("laneLabel", [cz_l + 4, top + LANE_LABEL_TOP, cz_r - 4, top + LANE_LABEL_TOP + LANE_LABEL_H]))
    if lane_count > 0:
        n = min(lane_count, 5)
        row_w = n * LANE_CELL_W
        row_l = cz_cx - row_w / 2
        row_top = top + LANE_TOP
        for i in range(n):
            rects.append((f"lane{i}", [row_l + i * LANE_CELL_W, row_top, row_l + (i + 1) * LANE_CELL_W, row_top + LANE_ROW_H]))
    rects.append(("maneuver", [cz_l + 4, top + MANEUVER_TOP, cz_r - 4, top + MANEUVER_TOP + MANEUVER_H]))
    rects.append(("road", [cz_l + 4, top + ROAD_TOP, cz_r - 4, top + ROAD_TOP + ROAD_H]))
    rects.append(("badge", [cz_l + 4, top + BADGE_TOP, cz_r - 4, top + BADGE_TOP + BADGE_H]))
    rects.append(("nextTurn", [cz_l + 4, top + NEXT_TURN_TOP, cz_r - 4, top + NEXT_TURN_TOP + NEXT_TURN_H]))
    rects.append(("transitArrival", [cz_l + 4, top + TRANSIT_ARRIVAL_TOP, cz_r - 4, top + TRANSIT_ARRIVAL_TOP + TRANSIT_ARRIVAL_H]))
    map_l = right_l + 2
    map_t = top + MAP_MARGIN
    map_r = w - MAP_MARGIN
    map_b = bottom - MAP_MARGIN
    rects.append(("map", [map_l, map_t, map_r, map_b]))
    rects.append(("status", [0, h - STATUS_LINE_H, w, h]))
    return rects


def _intersect(a, b):
    return a[0] < b[2] - 0.5 and b[0] < a[2] - 0.5 and a[1] < b[3] - 0.5 and b[1] < a[3] - 0.5


def verify(items, w=480, h=640):
    """화소·좌표 검증 — 상단 2/3 완전 비움 · 요소 겹침 0건 · 아이콘/도착 글 화소 확인."""
    top_h = int(h * TOP_FRACTION)
    rects = element_rects(w, h, 4)
    # 상단 2/3 아래(하단 1/3) 안에 모든 요소가 있고 서로 겹치지 않는다
    for name, r in rects:
        assert r[1] >= h * TOP_FRACTION - 0.01, f"{name} 이 상단 2/3 를 침범"
        assert r[0] >= -0.01 and r[2] <= w + 0.01 and r[3] <= h + 0.01, f"{name} 화면 밖"
    for i in range(len(rects)):
        for j in range(i + 1, len(rects)):
            assert not _intersect(rects[i][1], rects[j][1]), f"겹침: {rects[i][0]} vs {rects[j][0]}"

    eta = [r for n, r in rects if n == "eta"][0]
    arr = [r for n, r in rects if n == "transitArrival"][0]
    for idx, (frame, icon, arrival_text) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[:top_h, :, :].max()) == 0, f"frame {idx}: 상단 2/3 에 화소가 있다 (max={a[:top_h,:,:].max()})"
        # 아이콘 영역(왼쪽 eta 줄 왼쪽 32px)에 초록 화소가 있어야 한다
        icon_area = a[int(eta[1]):int(eta[3]), int(eta[0] - 1):int(eta[0] + 32)]
        assert int(icon_area.max()) > 0, f"frame {idx}: 아이콘({icon}) 화소 없음"
        # 실시간 도착 줄: 글자가 있으면 화소가 있고, 없으면 비어 있어야 한다
        arr_area = a[int(arr[1]):int(arr[3]), int(arr[0]):int(arr[2])]
        if arrival_text:
            assert int(arr_area.max()) > 0, f"frame {idx}: 실시간 도착 글 화소 없음"
            # 밝은 초록(#00FF66) 글자 화소가 있어야 한다
            bright = (arr_area[..., 1] >= 240) & (arr_area[..., 0] <= 10) & (arr_area[..., 2] >= 90)
            assert int(bright.sum()) > 20, f"frame {idx}: 실시간 도착 글 밝은 초록 화소 부족"
        else:
            assert int(arr_area.max()) == 0, f"frame {idx}: 도착 글이 없는데 화소가 있다"
    print(f"pixel check OK — top 2/3 black (y<{top_h}), {len(rects)} elements overlap 0, "
          f"icons/arrival texts present, {len(items)} frames")


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_glasses_v3_6.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    # ① 직진 안내 — 4차선 [S S S SR] (1~3 직진, 4 직진+우회전 겸용) · 모든 차로 직진
    c1 = (37.5450, 126.6760)
    r1 = [c1, (c1[0] + 0.0018, c1[1]), (c1[0] + 0.0040, c1[1])]
    f1 = render_triple(
        480, 640, c1, r1, turn_point=(c1[0] + 0.0040, c1[1]),
        speed=42, limit=50, over=False, eta_text="20:56",
        lanes=["S", "S", "S", "SR"], maneuver="straight", distance_text="40m",
        road_text="직진 — 인주대로", icon="car"
    )

    # ② 우회전 안내 — [- - - SR] 4차선 겸용(직진+우회전) ↑↱ · 오른쪽 1개 차로
    c2 = (37.5450, 126.6760)
    r2 = [c2, (c2[0] + 0.0018, c2[1]), (c2[0] + 0.0026, c2[1]), (c2[0] + 0.0032, c2[1] + 0.0009)]
    f2 = render_triple(
        480, 640, c2, r2, turn_point=(c2[0] + 0.0026, c2[1]),
        speed=42, limit=50, over=False, eta_text="20:56",
        lanes=["-", "-", "-", "SR"], maneuver="right", distance_text="280m",
        road_text="우회전 — 인주대로", badges=(), next_turn=(110, "left"), icon="car"
    )

    # ③ 좌회전 안내 — [L SL - -] 2차선 겸용(직진+좌회전) ↑↰ · 왼쪽 2개 차로
    f3 = render_triple(
        480, 640, c2, r2, turn_point=(c2[0] + 0.0026, c2[1]),
        speed=38, limit=50, over=False, eta_text="20:57",
        lanes=["L", "SL", "-", "-"], maneuver="left", distance_text="180m",
        road_text="좌회전 — 만수사거리", icon="car"
    )

    items = [
        (f1, "car", ""),
        (f2, "car", ""),
        (f3, "car", ""),
    ]
    verify(items)

    gap = 16
    cap_h = 38
    sheet = Image.new("RGB", (480 * len(items) + gap * (len(items) + 1), 640 + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    captions = [
        "① v3.6 직진 — 4차선 직진+우회전 겸용(복합 화살표) · 모든 차로 직진",
        "② v3.6 우회전 — 4차선 겸용(복합 화살표) · 오른쪽 1개 차로(끝차선만)",
        "③ v3.6 좌회전 — 2차선 겸용(복합 화살표) · 왼쪽 2개 차로",
    ]
    for i, (frame, _, _) in enumerate(items):
        x = gap + i * (480 + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + 640 + 8), captions[i], fill=(170, 170, 170), font=font(12))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")

if __name__ == "__main__":
    main()
