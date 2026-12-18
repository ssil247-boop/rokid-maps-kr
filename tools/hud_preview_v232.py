#!/usr/bin/env python3
"""
v3.2 안경 HUD 예상화면 렌더러 (480x640) — **하단 3분할 AR HUD + 차선 밑줄·요약·다다음 회전 예고**.

HudView.kt / HudRenderPolicy.kt 의 v3.2 규칙을 같은 상수·같은 좌표로 재현한다:
  - 상단 2/3 완전 비움 (검정), 하단 1/3 3열 (v3.0/v3.1 구도 유지)
  - 가운데 구역 v3.2 추가:
      ① 차선 요약 라벨 (1줄) — `오른쪽 1개 차로` / `왼쪽 2개 차로` / `오른쪽 2개 차로` (차선 화살표 바로 위)
      ② 권장 차선 아래 굵은 밑줄 바 #00FF66 3px — 이어진 권장 차선은 하나로 이은 바
      ③ 가까운 다다음 회전 예고 — `이어서 110m ↰` (배지 줄 아래, 화살표는 도형)
  - 왼쪽: 원형 속도 게이지·제한속도 표지·자동차+도착 예정 시각 / 오른쪽: 초미니 경로 지도
  - 끝: `[ 3분할 ]` 모드 표시 + 최소 상태줄.

사용:
  python3 tools/hud_preview_v232.py screenshots/preview_glasses_v3_2.png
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


def draw_lane_arrow(draw, cx, cy, shape, color, stroke_w):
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


def lane_label(codes):
    """LaneGuidePolicy.laneSummaryLabel 과 같은 규칙."""
    rec = {"L", "R", "U", "S"}
    nums = [i + 1 for i, c in enumerate(codes) if c in rec]
    if not nums:
        return ""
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
    rec = {"L", "R", "U", "S"}
    runs, start = [], -1
    for i, c in enumerate(codes):
        if c in rec:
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
    next_turn=None,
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

    # 자동차 아이콘 + 도착 예정 시각
    eta_top = left_zone[1] + ETA_TOP
    eta_cy = eta_top + ETA_HEIGHT / 2
    draw_car_icon(draw, left_zone[0] + 6 + ETA_CAR_W / 2, eta_cy, ETA_CAR_W)
    draw.text((left_zone[0] + 6 + ETA_CAR_W + 5, eta_cy), eta_text, fill=ACCENT,
              font=font(ETA_TEXT_SIZE, bold=True), anchor="lm")

    # ── 가운데: 차선 요약 라벨 + 화살표 + 밑줄 바 ─────────────────────────
    codes = [c.strip().upper() for c in lanes if c.strip()] if lanes else []
    codes = codes[:5]
    if codes and not idle:
        # ① v3.2 차선 요약 라벨 — 차선 화살표 바로 위
        label = lane_label(codes)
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
            active = code in ("L", "R", "U", "S")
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


def verify(frames, w=480, h=640):
    """화소 검증 — 상단 2/3 완전 비움 · 라벨/밑줄/예고 화소 존재."""
    top_h = int(h * TOP_FRACTION)
    for i, f in enumerate(frames):
        a = np.asarray(f)
        top = a[:top_h, :, :]
        assert int(top.max()) == 0, f"frame {i}: 상단 2/3 에 화소가 있다 (max={top.max()})"
    # ①번: 요약 라벨 줄 · 밑줄 바 · 예고 줄 화소
    a1 = np.asarray(frames[0])
    z_top = h * TOP_FRACTION
    def has_pixels(rect):
        y0, y1, x0, x1 = [int(round(v)) for v in rect]
        return int(a1[y0:y1, x0:x1].max()) > 0
    cz_l, cz_r = w * LEFT_FRACTION, w * (1 - RIGHT_FRACTION)
    assert has_pixels((z_top + LANE_LABEL_TOP, z_top + LANE_LABEL_TOP + LANE_LABEL_H, cz_l, cz_r)), "요약 라벨 줄 비어 있음"
    assert has_pixels((z_top + NEXT_TURN_TOP, z_top + NEXT_TURN_TOP + NEXT_TURN_H, cz_l, cz_r)), "다다음 회전 예고 줄 비어 있음"
    # 밑줄 바: #00FF66 3px 줄이 마지막 차선 칸 아래에 있다 — 라벨/예고와 겹치지 않는다
    row_top = z_top + LANE_TOP
    bar_top = row_top + LANE_ROW_H - LANE_UNDERLINE_GAP - LANE_UNDERLINE_H
    bar_bot = row_top + LANE_ROW_H - LANE_UNDERLINE_GAP
    y = int(round((bar_top + bar_bot) / 2))
    row_w = 3 * LANE_CELL_W
    row_l = (cz_l + cz_r) / 2 - row_w / 2
    x = int(round(row_l + 2 * LANE_CELL_W + LANE_CELL_W / 2))
    px = tuple(a1[y, x])
    assert px == LANE_ON, f"밑줄 바 화소 {px} != {LANE_ON}"
    print(f"pixel check OK — top 2/3 black (y<{top_h}), label/underline(#00FF66 at {x},{y})/next-turn present, 6 frames")


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_glasses_v3_2.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    # ① 일반도로 — 우회전 280m · `↑ ↑ ↱` · 오른쪽 1개 차로 밑줄 · 이어서 110m ↰
    c1 = (37.5450, 126.6760)
    r1 = [c1, (c1[0] + 0.0018, c1[1]), (c1[0] + 0.0026, c1[1]), (c1[0] + 0.0032, c1[1] + 0.0009)]
    f1 = render_triple(
        480, 640, c1, r1, turn_point=(c1[0] + 0.0026, c1[1]),
        speed=42, limit=50, over=False, eta_text="20:56",
        lanes=["-", "-", "R"], maneuver="right", distance_text="280m",
        road_text="원이시루 터널 진입", badges=(), next_turn=(110, "left")
    )

    # ② 터널/지하차도 진입 — 좌회전 240m · `↰ ↰ ↑ ↑` · 왼쪽 2개 차로 · 과속 68/50 · 이어서 90m ↱
    c2 = (37.4563, 126.7052)
    r2 = [c2, (c2[0] + 0.0016, c2[1]), (c2[0] + 0.0024, c2[1]), (c2[0] + 0.0029, c2[1] - 0.0012)]
    f2 = render_triple(
        480, 640, c2, r2, turn_point=(c2[0] + 0.0024, c2[1]), camera_dist=170,
        speed=68, limit=50, over=True, bright=True, eta_text="20:34",
        lanes=["L", "L", "-", "-"], maneuver="left", distance_text="240m",
        road_text="문학지하차도 진입", badges=["지하차도 진입"], next_turn=(90, "right")
    )

    # ③ 고속도로 — 직진 1.2km · 차선·예고 없음 · `고속도로 경인` 배지
    c3 = (37.5170, 126.6930)
    r3 = [c3, (c3[0] + 0.0024, c3[1]), (c3[0] + 0.0048, c3[1] + 0.0002)]
    f3 = render_triple(
        480, 640, c3, r3, turn_point=None, camera_dist=320,
        speed=102, limit=100, over=False, eta_text="20:47",
        lanes=[], maneuver="straight", distance_text="1.2km",
        road_text="서인천IC", badges=["고속도로 경인"]
    )

    # ④ 고속도로 진입 주의 — 경고 배지 한 줄 · 54km/h(제한 60)
    c4 = (37.5178, 126.6945)
    r4 = [c4, (c4[0] + 0.0020, c4[1]), (c4[0] + 0.0036, c4[1] + 0.0006)]
    f4 = render_triple(
        480, 640, c4, r4, turn_point=None, camera_dist=None,
        speed=54, limit=60, over=False, eta_text="20:40",
        lanes=[], maneuver="straight", distance_text="320m",
        road_text="경인고속도로 옆길", badges=["! 고속도로 진입 주의"]
    )

    # ⑤ 안내 종료 후 — 하단 3분할 유지 · 속도 0 · 도착 시각 --:--
    c5 = (37.4563, 126.7052)
    f5 = render_triple(
        480, 640, c5, [c5], idle=True,
        speed=0, limit=50, over=False, eta_text="--:--",
        lanes=[], maneuver="straight", distance_text="", road_text="", badges=[]
    )

    # ⑥ 오른쪽 2개 차로 — `↑ ↑ ↱ ↱` · 오른쪽 2개 차로 하나로 이은 밑줄 바 · 이어서 60m ↶
    f6 = render_triple(
        480, 640, c1, r1, turn_point=(c1[0] + 0.0026, c1[1]),
        speed=38, limit=50, over=False, eta_text="20:58",
        lanes=["-", "-", "R", "R"], maneuver="right", distance_text="150m",
        road_text="만수사거리", badges=(), next_turn=(60, "uturn")
    )

    frames = [f1, f2, f3, f4, f5, f6]
    verify(frames)

    gap = 16
    cap_h = 34
    sheet = Image.new("RGB", (480 * len(frames) + gap * (len(frames) + 1), 640 + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    captions = [
        "① 일반도로 — 오른쪽 1개 차로 밑줄 · 이어서 110m 좌회전 · 원이시루 터널 진입",
        "② 터널/지하차도 — 왼쪽 2개 차로 · 과속 68/50 · 이어서 90m 우회전 · 지하차도 진입",
        "③ 고속도로 — 102/100 · 직진 1.2km · 서인천IC · 고속도로 경인 배지",
        "④ 고속도로 진입 주의 — 옆길 경로 · 하단 경고 배지 한 줄",
        "⑤ 안내 종료 후 — [3분할] 유지 · 도착 시각 --:-- · 안전운전 중",
        "⑥ 오른쪽 2개 차로 — 이은 밑줄 바 · 이어서 60m 유턴 · 만수사거리",
    ]
    for i, f in enumerate(frames):
        x = gap + i * (480 + gap)
        sheet.paste(f, (x, gap))
        draw.text((x + 2, gap + 640 + 8), captions[i], fill=(170, 170, 170), font=font(12))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")


if __name__ == "__main__":
    main()
