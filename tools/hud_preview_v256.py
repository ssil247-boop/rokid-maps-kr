#!/usr/bin/env python3
"""
v5.6 안경 HUD 예상화면 (480x640, 단색 녹색 #00FF66) — **연동 모드 Heading-Up 미니맵 · 교차로/고속도로 분기 박스**.

  HudView.kt / HudRenderPolicy.kt v5.6 과 같은 좌표·상수를 그대로 옮겨 그린다:
   · 상단 우측 `84%` + 배터리 글리프  · 상단 중앙 단속/공사 칩 + 출처 보조 라벨
   · 가운데 60%: 평소 직진 **완전 비움** / 교차로 300m·고속도로/IC 1km 이내에만 작은 테두리 **분기 박스**
       - 교차로 박스: 꺾임 모식도 + `만수사거리` + 보조 차선 4칸(`우회전 3·4차선 (보조 참고)`)
       - 고속도로 박스: 본선/진출입로 2.5D 모식도 + `경인고속도로 진입` / `서인천IC · 서울 방면` + 권장 차선
   · 하단 3분할:
       좌 `속도 · 제한속도 · ● 순정 연동 ON`
       중 `회전 화살표 · 남은 거리 · 교차로/도로명 · 도착 19:12 · 38분(작은 줄) · 출처`
       우 **Heading-Up 미니맵** (OSM 도로선 + 내 위치 화살표 12시 + 나침반 N + 테두리)

 ① 직진 400m — 가운데 60% 완전 비움 + 우측 Heading-Up 미니맵
 ② 교차로 우회전 300m — 가운데 작은 교차로 분기 박스 + 보조 차선 4칸 + 미니맵
 ③ 고속도로 진입 600m — 가운데 작은 고속도로/IC 분기 박스 (`서인천IC · 경인고속도로 · 서울 방면`) + 미니맵

예시 지명은 공개 예시(`만수로`, `만수사거리`, `서인천IC`, `경인고속도로`, `서울 방면`)만 쓴다.
사용: python3 tools/hud_preview_v256.py [출력파일]
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402

W, H = 480, 640
GREEN = (0, 255, 102)       # #00FF66
BODY = (0, 204, 0)          # #00CC00
DIM = (0, 136, 0)           # #008800
LANE_OFF = (42, 122, 69)    # #2A7A45
BLACK = (0, 0, 0)
BG = (7, 10, 9)
PANEL = (12, 17, 15)
BORDER = (30, 60, 44)

# ── HudRenderPolicy v5.6 좌표 (480x640 기준) ────────────────────────────────────
BAND_TOP = H * 2.0 / 3.0            # 426.67
BAND_BOTTOM = H - 16.0              # 624
LEFT_W = W * 0.28                   # 134.4
RIGHT_X = W * (1.0 - 0.28)          # 345.6


def font(size, bold=False):
    return base.font(size, bold=bold)


def rrect(d, box, r, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def camera_icon(d, left, cy, iw, ih, color=GREEN):
    top, bottom = cy - ih / 2, cy + ih / 2
    rrect(d, [left + 1, top + ih * 0.20, left + iw - 1, bottom], 2.5, outline=color, width=2)
    rrect(d, [left + iw * 0.30, top, left + iw * 0.64, top + ih * 0.34], 1.5, fill=color)
    r = ih * 0.21
    d.ellipse([left + iw / 2 - r, top + ih * 0.60 - r, left + iw / 2 + r, top + ih * 0.60 + r], fill=color)


def battery_glyph(d, left, baseline, color, pct):
    top, bottom, right = baseline - 8.2, baseline - 0.6, left + 9.4
    rrect(d, [left, top, right, bottom], 1.5, outline=color, width=1)
    d.rectangle([right, top + 2, right + 1.7, bottom - 2], fill=color)
    level = max(0, min(100, pct)) / 100.0
    if level > 0:
        d.rectangle([left + 1.6, top + 1.6, left + 1.6 + (right - left - 3.2) * level, bottom - 1.6], fill=color)


def draw_arrow(d, cx, cy, shape, color, stroke, scale):
    """HudView.drawTripleLaneShapeUnit 과 같은 화살표(확대 그리기)."""
    lw = max(2, int(round(stroke * scale)))

    def P(x, y):
        return (cx + x * scale, cy + y * scale)

    if shape in ("L", "R"):
        s = -1 if shape == "L" else 1
        d.line([P(-s * 5, 10), P(-s * 5, -1), P(s * 4, -1)], fill=color, width=lw, joint="curve")
        d.polygon([P(s * 11, -1), P(s * 2.5, -7.5), P(s * 2.5, 5.5)], fill=color)
    elif shape == "U":
        d.line([P(5, 10), P(5, -4), P(-4, -4), P(-4, 2)], fill=color, width=lw, joint="curve")
        d.polygon([P(-4, 9), P(-9, 1), P(1, 1)], fill=color)
    else:  # S 직진
        d.line([P(0, 10), P(0, -5)], fill=color, width=lw)
        d.polygon([P(0, -11), P(-6, -2), P(6, -2)], fill=color)


def draw_maneuver(d, cx, cy, size, kind, color=GREEN):
    """HudView.drawManeuverArrow 와 같은 방향 화살표(단순화)."""
    lw = max(2, int(round(size * 0.14)))
    if kind in ("straight", "", "highway_enter", "ic_exit", "fork"):
        top, bot = cy - size * 0.46, cy + size * 0.46
        head = top + size * 0.30
        d.line([(cx, bot), (cx, head)], fill=color, width=lw)
        d.polygon([(cx, top), (cx - size * 0.24, head), (cx + size * 0.24, head)], fill=color)
    elif kind in ("left", "right"):
        s = -1 if kind == "left" else 1
        d.line([(cx, cy + size * 0.42), (cx, cy - size * 0.16)], fill=color, width=lw)
        d.line([(cx, cy - size * 0.16), (cx + s * size * 0.34, cy - size * 0.16)], fill=color, width=lw)
        head_cx = cx + s * size * 0.42
        d.polygon(
            [(head_cx, cy - size * 0.16), (head_cx - s * size * 0.24, cy - size * 0.16 - size * 0.22),
             (head_cx - s * size * 0.24, cy - size * 0.16 + size * 0.22)], fill=color)
    elif kind == "uturn":
        d.arc([cx - size * 0.34, cy - size * 0.46, cx + size * 0.34, cy + size * 0.10], 180, 360,
              fill=color, width=lw)
        d.line([(cx + size * 0.34, cy - size * 0.18), (cx + size * 0.34, cy + size * 0.30)], fill=color, width=lw)
        d.line([(cx - size * 0.34, cy - size * 0.18), (cx - size * 0.34, cy + size * 0.30)], fill=color, width=lw)
        tip_x = cx + size * 0.34
        d.polygon([(tip_x, cy + size * 0.44), (tip_x - size * 0.22, cy + size * 0.18),
                   (tip_x + size * 0.22, cy + size * 0.18)], fill=color)


# ── v5.6: 연동 모드 우측 Heading-Up 미니맵 ──────────────────────────────────────

def mirror_minimap_rect():
    return (RIGHT_X + 2.0, BAND_TOP + 4.0, W - 4.0, BAND_BOTTOM - 4.0)   # tripleMapRect


def draw_mini_map(d, bearing_hint_deg=35):
    """Heading-Up 미니맵 — 도로선(OSM 단선 느낌) + 내 위치 화살표(12시 고정) + 나침반 N + 테두리."""
    x0, y0, x1, y1 = mirror_minimap_rect()
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    d.rectangle([x0, y0, x1, y1], fill=(0, 4, 2))
    # 도로선 — Heading-Up 으로 회전된 도시 도로망(굵은 간선 + 가는 골목)
    def rot(px, py):
        a = math.radians(-bearing_hint_deg)
        dx, dy = px, py
        return (cx + dx * math.cos(a) - dy * math.sin(a), cy + dx * math.sin(a) + dy * math.cos(a))

    arterials = [
        [(-90, -20), (0, -40), (90, -30), (140, 10)],       # 위쪽 대로
        [(-100, 30), (-10, 20), (90, 35), (140, 90)],       # 가운데 대로 분기
        [(-20, -150), (-25, -30), (-15, 40), (-10, 150)],   # 세로 간선
        [(40, -140), (45, -20), (60, 45), (75, 150)],       # 오른쪽 세로
    ]
    for pts in arterials:
        p = [rot(px, py) for px, py in pts]
        d.line(p, fill=(0, 200, 90), width=3, joint="curve")
    streets = [
        [(-120, -80), (120, -95)], [(-120, 70), (120, 55)],
        [(-70, -140), (-60, 140)], [(20, -130), (25, 140)], [(95, -100), (100, 120)],
    ]
    for pts in streets:
        p = [rot(px, py) for px, py in pts]
        d.line(p, fill=(0, 95, 48), width=1, joint="curve")

    # 내 위치 마커 — Heading-Up 이므로 진행 방향(12시) 고정 (drawTripleCarArrow)
    size = 17.0
    halo = [(cx, cy - size * 0.74), (cx - size * 0.56, cy + size * 0.62),
            (cx, cy + size * 0.28), (cx + size * 0.56, cy + size * 0.62)]
    d.polygon(halo, fill=(0, 70, 36))
    body = [(cx, cy - size * 0.62), (cx - size * 0.42, cy + size * 0.5),
            (cx, cy + size * 0.2), (cx + size * 0.42, cy + size * 0.5)]
    d.polygon(body, fill=GREEN)
    ns = 1.8
    d.line([(cx - ns, cy - size), (cx, cy - size * 1.32), (cx + ns, cy - size)], fill=GREEN, width=2)

    # 나침반 N — 지도 오른쪽 위 모서리 (북쪽은 진행 방향 + bearing 만큼 시계 방향)
    ccx, ccy, radius = x1 - 15.0, y0 + 15.0, 11.0
    d.ellipse([ccx - radius, ccy - radius, ccx + radius, ccy + radius], outline=BODY, width=2)
    a = math.radians(-bearing_hint_deg - 90)
    nx, ny = ccx + math.cos(a) * (radius - 6), ccy + math.sin(a) * (radius - 6)
    d.line([(ccx, ccy), (nx, ny)], fill=GREEN, width=2)
    d.text((nx, ny), "N", fill=GREEN, font=font(9, bold=True), anchor="mm")
    # 테두리
    d.rectangle([x0, y0, x1, y1], outline=BODY, width=1)


# ── v5.6: 가운데 작은 분기 박스 ────────────────────────────────────────────────

def junction_box_rect():
    box_w, box_h = 360.0, 196.0
    cx = W / 2.0
    bottom = BAND_TOP - 12.0
    return (cx - box_w / 2, bottom - box_h, cx + box_w / 2, bottom)


def arrow_head(d, x, y, dir_deg, size, color):
    """HudView.drawMirrorBoxArrowHead — 0=위, +90=오른쪽, 180=아래, -90=왼쪽."""
    a = math.radians(dir_deg)
    def R(px, py):
        return (x + px * math.cos(a) - py * math.sin(a), y + px * math.sin(a) + py * math.cos(a))
    pts = [R(0, -size), R(-size * 0.72, size * 0.55), R(size * 0.72, size * 0.55)]
    d.polygon(pts, fill=color)


def draw_junction_box(d, kind, variant, title, subtitle, dist, lane_hint, lane_codes):
    r = junction_box_rect()
    x0, y0, x1, y1 = r
    rrect(d, r, 10, fill=(0, 4, 2), outline=GREEN, width=2)
    d.line([(x0 + 14, y0 + 55), (x1 - 14, y0 + 55)], fill=DIM, width=1)

    # 제목(왼쪽)·거리 배지(오른쪽)
    d.text((x0 + 14, y0 + 20), title, fill=GREEN, font=font(17, bold=True), anchor="lm")
    if dist:
        d.text((x1 - 12, y0 + 20), dist, fill=GREEN, font=font(15, bold=True), anchor="rm")
    d.text((x0 + 14, y0 + 43), subtitle, fill=BODY, font=font(13, bold=True), anchor="lm")

    # 모식도 영역 (왼쪽)
    dx0, dy0, dx1, dy1 = x0 + 14, y0 + 58, x0 + 170, y0 + 152
    dcx = (dx0 + dx1) / 2
    if kind == "junction":
        mid_y = dy0 + (dy1 - dy0) * 0.52
        # 직진(선택 안 한 길) — 흐린 점선
        for yy in range(int(mid_y), int(dy0 + 8), -9):
            d.line([(dcx, yy), (dcx, max(dy0 + 8, yy - 4))], fill=DIM, width=2)
        if variant in ("left", "right"):
            s = -1 if variant == "left" else 1
            bx = dcx + s * (dx1 - dx0) * 0.30
            pts = [(dcx, dy1), (dcx, mid_y), (bx, mid_y), (bx, dy0 + 10)]
            d.line(pts, fill=BODY, width=7, joint="curve")
            d.line(pts, fill=GREEN, width=3, joint="curve")
            arrow_head(d, bx, dy0 + 8, -90 if variant == "left" else 90, 9, GREEN)
            d.ellipse([dcx - 3.2, mid_y - 3.2, dcx + 3.2, mid_y + 3.2], fill=GREEN)
        else:
            rx = dcx + (dx1 - dx0) * 0.24
            pts = [(dcx, dy1), (dcx, mid_y), (rx, mid_y), (rx, mid_y + 30)]
            d.line(pts, fill=BODY, width=7, joint="curve")
            d.line(pts, fill=GREEN, width=3, joint="curve")
            arrow_head(d, rx, mid_y + 34, 180, 9, GREEN)
    else:
        # 고속도로 본선/진출입로 2.5D 모식도
        half_b = (dx1 - dx0) * 0.20
        half_t = (dx1 - dx0) * 0.09
        main_top = dy0 + 8
        d.line([(dcx - half_b, dy1), (dcx - half_t, main_top)], fill=GREEN, width=3)
        d.line([(dcx + half_b, dy1), (dcx + half_t, main_top)], fill=GREEN, width=3)
        for yy in range(int(dy1), int(main_top), -12):
            d.line([(dcx, yy), (dcx, yy - 5)], fill=GREEN, width=2)
        side = -1 if variant == "left" else 1
        if variant == "toll":
            gy = dy0 + (dy1 - dy0) * 0.42
            gw = half_b * 0.85
            d.line([(dcx - gw, gy + 16), (dcx - gw, gy)], fill=GREEN, width=2)
            d.line([(dcx + gw, gy + 16), (dcx + gw, gy)], fill=GREEN, width=2)
            d.line([(dcx - gw, gy), (dcx + gw, gy)], fill=GREEN, width=2)
            rrect(d, [dcx - gw * 0.5, gy - 12, dcx + gw * 0.5, gy], 3, fill=BODY, outline=GREEN, width=2)
        elif variant == "highway_enter":
            pts = [(dcx + half_b + 26, dy1), (dcx + half_b + 4, dy1 - 18),
                   (dcx + half_t + 7, main_top + 34), (dcx + half_t * 0.55, main_top + 20)]
            d.line(pts, fill=BODY, width=7, joint="curve")
            d.line(pts, fill=GREEN, width=3, joint="curve")
            arrow_head(d, dcx + half_t * 0.55, main_top + 18, -100, 8, GREEN)
        else:
            ramp_end_x = dx1 - 6 if side > 0 else dx0 + 6
            pts = [(dcx + side * half_b * 0.55, dy1 - 14), (dcx + side * half_b, dy1 - 40),
                   (ramp_end_x - side * 26, dy0 + 40), (ramp_end_x, main_top + 4)]
            d.line(pts, fill=BODY, width=7, joint="curve")
            d.line(pts, fill=GREEN, width=3, joint="curve")
            arrow_head(d, ramp_end_x, main_top + 2, 80 if side > 0 else -80, 8, GREEN)

    # 보조 차선 4칸 (오른쪽) — mirrorBoxLaneCellRect 와 같은 좌표
    if lane_codes:
        ax0, ay0, ax1, ay1 = x0 + 180, y0 + 58, x1 - 14, y0 + 152
        cw, ch, gap = 34, 64, 8
        total = 4 * cw + 3 * gap
        sx = (ax0 + ax1) / 2 - total / 2
        top = ay0 + 8
        for i in range(4):
            cx0 = sx + i * (cw + gap)
            rect = (cx0, top, cx0 + cw, top + ch)
            code = lane_codes[i]
            active = code in ("L", "R", "U")
            if active:
                rrect(d, rect, 5, fill=(0, 32, 14))
            rrect(d, rect, 5, outline=GREEN if active else DIM, width=3 if active else 2)
            draw_arrow(d, (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2 - 4,
                       code, GREEN if active else DIM, 1.6 if active else 1.2, 1.55)
            if active:
                rrect(d, [rect[0] + 7, rect[3] - 8, rect[2] - 7, rect[3] - 4.5], 1.5, fill=GREEN)

    # 차선 안내 문구 (아래 전체 폭)
    if lane_hint:
        d.text(((x0 + x1) / 2, y0 + 167), lane_hint, fill=GREEN, font=font(12.5, bold=True), anchor="mm")


def mirror_frame(
    speed, limit, over=False, eta="도착 19:12", remain="남은 38분 · 24.5km",
    chip_text="단속 250m (50km/h)", chip_kind="camera_noti", chip_sub="순정 내비 알림 1순위",
    maneuver="straight", dist_text="400m", road="만수로", source="네이버내비 알림",
    box=None, battery=84, bearing=35, minimap=True
):
    img = Image.new("RGB", (W, H), BLACK)
    d = ImageDraw.Draw(img)

    # ── 상단 우측 배터리 `84%` ──
    bx0, bx1 = W - 88, W - 8
    base_y = 10 + 19
    d.text((bx1 - 16, base_y), f"{battery}%", fill=GREEN, font=font(16, bold=True), anchor="rs")
    battery_glyph(d, bx1 - 11.2, base_y, GREEN, battery)

    # ── 상단 중앙 칩 ──
    if chip_text:
        r = ((W - 300) / 2, 10, (W + 300) / 2, 46)
        is_cam = chip_kind in ("camera_noti", "camera_db", "mobile", "section")
        icon_w, gap = 20, 6
        tf = font(15, bold=True)
        tw = d.textlength(chip_text, font=tf)
        total_w = icon_w + gap + tw
        cy = (r[1] + r[3]) / 2
        sx = (r[0] + r[2]) / 2 - total_w / 2
        rrect(d, r, 5, outline=GREEN, width=2)
        camera_icon(d, sx, cy, icon_w, 16)
        d.text((sx + icon_w + gap, cy), chip_text, fill=GREEN, font=tf, anchor="lm")
        if chip_sub:
            d.text((W / 2, r[3] + 14), chip_sub, fill=BODY, font=font(10.5), anchor="mm")

    # ── 가운데 60%: v5.6 분기 박스 (있을 때만) ──
    if box:
        draw_junction_box(d, **box)

    # ── 하단 3분할 왼쪽 ──
    accent = BODY if over else GREEN
    num_size = 32 if len(str(speed)) >= 3 else 42
    num_font = font(num_size, bold=not over)
    num_x, num_base = 6, BAND_TOP + 14 + 60 - 4
    d.text((num_x, num_base), str(speed), fill=accent, font=num_font, anchor="ls")
    nw = d.textlength(str(speed), font=num_font)
    d.text((num_x + nw + 3, num_base - 2), "km/h", fill=DIM, font=font(10), anchor="ls")
    lr = (LEFT_W - 6 - 28, BAND_TOP + 6, LEFT_W - 6, BAND_TOP + 6 + 28)
    lcx, lcy = (lr[0] + lr[2]) / 2, (lr[1] + lr[3]) / 2
    d.ellipse(lr, outline=GREEN, width=4 if over else 2)
    d.text((lcx, lcy), str(limit), fill=GREEN, font=font(14, bold=True if over else False), anchor="mm")
    if over:
        badge = (6, BAND_TOP + 86, 70, BAND_TOP + 108)
        rrect(d, badge, 5, fill=GREEN)
        d.text(((badge[0] + badge[2]) / 2, (badge[1] + badge[3]) / 2), "! 과속", fill=BLACK,
               font=font(13, bold=True), anchor="mm")
    online = (4, BAND_TOP + 118, LEFT_W - 2, BAND_BOTTOM - 4)
    row_cy = (online[1] + online[3]) / 2
    d.ellipse([6, row_cy - 6, 12, row_cy], fill=GREEN)
    d.text((17, row_cy), "순정 연동 ON", fill=GREEN, font=font(10.5, bold=True), anchor="lm")

    # ── 하단 3분할 가운데 ──
    cx_c = (LEFT_W + RIGHT_X) / 2
    man_cy = BAND_TOP + 52 + 25
    df = font(32, bold=True)
    dw = d.textlength(dist_text, font=df) if dist_text else 0
    icon_size = 46
    gap = 8 if dw > 0 else 0
    group_w = icon_size + gap + dw
    start_x = cx_c - group_w / 2
    draw_maneuver(d, start_x + icon_size / 2, man_cy, icon_size, maneuver)
    if dw > 0:
        d.text((start_x + icon_size + gap, man_cy), dist_text, fill=GREEN, font=df, anchor="lm")
    if road:
        d.text((cx_c, BAND_TOP + 108 + 19), road, fill=GREEN, font=font(20, bold=True), anchor="mm")
    # v5.6: 미니맵 ON 이면 도착 시각·남은 시간은 가운데 작은 줄로 (`도착 19:12 · 38분`)
    if minimap:
        rem = remain.replace("남은", "").strip()
        rem = rem.split("·")[0].strip()
        line = f"{eta} · {rem}" if eta and rem else (eta or rem)
        d.text((cx_c, BAND_TOP + 108 + 24 + 2 + 9), line, fill=BODY, font=font(12.5, bold=True), anchor="mm")
    d.text((cx_c, BAND_TOP + 108 + 24 + 20 + 2 + 10), source, fill=BODY, font=font(10.5), anchor="mm")

    # ── 하단 3분할 오른쪽 ──
    if minimap:
        # Android HudView 는 clipRect 로 미니맵 사각형 밖으로 나가는 도로선을 자른다 — 같은 효과를 crop 으로 낸다
        layer = Image.new("RGB", (W, H), BLACK)
        ld = ImageDraw.Draw(layer)
        draw_mini_map(ld, bearing_hint_deg=bearing)
        mx0, my0, mx1, my1 = [int(round(v)) for v in mirror_minimap_rect()]
        img.paste(layer.crop((mx0, my0, mx1, my1)), (mx0, my0))
    else:
        cx_r = (RIGHT_X + W) / 2
        d.text((cx_r, BAND_TOP + 22 + 15), eta, fill=GREEN, font=font(16, bold=True), anchor="mm")
        if remain:
            d.text((cx_r, BAND_TOP + 56 + 13), remain, fill=BODY, font=font(10.5, bold=True), anchor="mm")

    return img


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_6/preview_glasses_v5_6_junction.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    # ① 직진 400m — 가운데 60% 완전 비움 + 우측 Heading-Up 미니맵
    f1 = mirror_frame(
        speed=48, limit=50, over=False, eta="도착 19:12", remain="남은 38분 · 24.5km",
        chip_text="단속 250m (50km/h)", chip_kind="camera_noti", chip_sub="순정 내비 알림 1순위",
        maneuver="straight", dist_text="400m", road="만수로", source="네이버내비 알림",
        box=None, bearing=35, minimap=True,
    )
    # ② 교차로 우회전 300m — 작은 교차로 분기 박스 + 보조 차선 4칸 + 미니맵
    f2 = mirror_frame(
        speed=56, limit=50, over=True, eta="도착 19:12", remain="남은 38분 · 24.4km",
        chip_text="단속 120m (50km/h)", chip_kind="camera_noti", chip_sub="순정 내비 알림 1순위",
        maneuver="right", dist_text="300m", road="만수사거리", source="네이버내비 알림",
        box=dict(kind="junction", variant="right", title="만수사거리", subtitle="우회전", dist="300m",
                 lane_hint="우회전 3·4차선 (보조 참고)", lane_codes=["S", "S", "R", "R"]),
        bearing=60, minimap=True,
    )
    # ③ 고속도로 진입 600m — 작은 고속도로/IC 분기 박스 (`서인천IC · 경인고속도로 · 서울 방면`) + 미니맵
    f3 = mirror_frame(
        speed=78, limit=80, over=False, eta="도착 19:14", remain="남은 40분 · 28.3km",
        chip_text="단속 250m (80km/h)", chip_kind="camera_noti", chip_sub="순정 내비 알림 1순위",
        maneuver="highway_enter", dist_text="600m", road="서인천IC", source="티맵 알림",
        box=dict(kind="highway", variant="highway_enter", title="경인고속도로 진입",
                 subtitle="서인천IC · 서울 방면", dist="600m",
                 lane_hint="우측 진입로 합류", lane_codes=["S", "S", "S", "R"]),
        bearing=-20, minimap=True,
    )

    # ── 픽셀 검증 ──
    a1, a2, a3 = [np.asarray(f).astype(int) for f in (f1, f2, f3)]

    def bright(a, box):
        x0b, y0b, x1b, y1b = [int(v) for v in box]
        sub = a[y0b:y1b, x0b:x1b, :]
        return int(((sub[..., 1] >= 180) & (sub[..., 0] <= 80)).sum())

    # ① 가운데 60%(y 70..426) 완전 비움 — 픽셀 0
    c1 = bright(a1, (0, 70, W, int(BAND_TOP) - 2))
    assert c1 == 0, f"① 직진 가운데 비움 위반: {c1}px"
    # ① 상단 칩·배터리·하단 3분할·우측 미니맵 존재
    assert bright(a1, (90, 10, 390, 62)) > 400, "① 상단 칩 없음"
    assert bright(a1, (392, 10, 472, 34)) > 80, "① 배터리 없음"
    bx0, by0, bx1, by1 = mirror_minimap_rect()
    assert bright(a1, (bx0, by0, bx1, by1)) > 700, "① 우측 Heading-Up 미니맵 없음"
    assert bright(a1, (LEFT_W, int(BAND_TOP), RIGHT_X, 624)) > 500, "① 가운데 구역 없음"
    # ② 교차로 분기 박스 + 4칸
    r2 = junction_box_rect()
    c2 = bright(a2, r2)
    assert c2 > 3500, f"② 교차로 분기 박스 화소 부족 {c2}"
    assert bright(a2, (r2[0] + 180, r2[1] + 58, r2[2] - 14, r2[1] + 152)) > 600, "② 보조 차선 4칸 없음"
    # ② 과속 배지
    assert bright(a2, (6, int(BAND_TOP) + 86, 70, int(BAND_TOP) + 108)) > 400, "② ! 과속 배지 없음"
    # ③ 고속도로 분기 박스
    c3 = bright(a3, r2)
    assert c3 > 3500, f"③ 고속도로 분기 박스 화소 부족 {c3}"
    assert bright(a3, (bx0, by0, bx1, by1)) > 700, "③ 미니맵 없음"

    # ── 시트 합성 (1920x1080) ──
    SW, SH = 1920, 1080
    sheet = Image.new("RGB", (SW, SH), BG)
    sd = ImageDraw.Draw(sheet)
    sf = lambda s, b=False: base.font(s, bold=b)
    sd.text((40, 34), "Balni 내비 v5.6", fill=GREEN, font=sf(40, True))
    sd.text((392, 44), "연동 모드 Heading-Up 미니맵 · 교차로/고속도로 분기 박스", fill=(210, 240, 222), font=sf(24, True))
    sd.text((40, 92), "순정 내비 알림 연동 ON 안경 HUD — 우측 Heading-Up 미니맵(실제 GPS·방위·OSM 도로선) + "
                      "교차로 300m / 고속도로·IC 1km 이내에만 작은 분기 박스 · 평소 직진은 가운데 60% 완전 비움",
            fill=(120, 150, 134), font=sf(15))

    frames = [
        (f1, "① 직진 400m — 가운데 60% 완전 비움 + 우측 Heading-Up 미니맵",
         "단속 250m · 48 km/h · ↑ 400m · 만수로 · 도착 19:12 · 38분 · 미니맵 12시=진행 방향 + 나침반 N"),
        (f2, "② 교차로 우회전 300m — 작은 교차로 분기 박스 + 보조 차선 4칸",
         "만수사거리 · 우회전 · 300m · 보조 차선 4칸 (직진 2칸 + 우회전 2칸) · 우회전 3·4차선 (보조 참고) · 56 km/h 과속 + ! 과속"),
        (f3, "③ 고속도로 진입 600m — 작은 고속도로/IC 분기 박스",
         "경인고속도로 진입 · 서인천IC · 서울 방면 · 600m · 2.5D 본선/진입로 모식도 · 우측 진입로 합류"),
    ]
    panel_w, panel_h = 560, 760
    gap_x = (SW - 3 * panel_w - 80) // 2
    x0 = 40
    y0 = 150
    for i, (fr, title, desc) in enumerate(frames):
        px = x0 + i * (panel_w + gap_x)
        rrect(sd, [px, y0, px + panel_w, y0 + panel_h], 18, fill=PANEL, outline=BORDER, width=2)
        big = fr.resize((420, 560), Image.LANCZOS)
        sheet.paste(big, (px + (panel_w - 420) // 2, y0 + 28))
        rrect(sd, [px + (panel_w - 420) // 2 - 1, y0 + 27, px + (panel_w + 420) // 2 + 1, y0 + 589], 3,
              outline=(20, 60, 40), width=1)
        sd.text((px + panel_w // 2, y0 + 640), title, fill=(220, 250, 230), font=sf(19, True), anchor="mm")
        words = desc.split(" · ")
        line1, line2 = " · ".join(words[:3]), " · ".join(words[3:])
        sd.text((px + panel_w // 2, y0 + 676), line1, fill=(120, 160, 140), font=sf(12.5), anchor="mm")
        sd.text((px + panel_w // 2, y0 + 702), line2, fill=(120, 160, 140), font=sf(12.5), anchor="mm")

    banner = ("연동 모드 미니맵 ON/OFF · 연동 모드 분기 박스 ON/OFF (기본 ON) · "
              "평소 직진은 가운데 60% 시야 확보 100% · 순정 알림 문구에서 자동 트리거 · 접근성 서비스·크롤링 0")
    rrect(sd, [40, SH - 78, SW - 40, SH - 26], 14, fill=(10, 20, 15), outline=BORDER, width=1)
    sd.text((SW // 2, SH - 52), banner, fill=(150, 200, 175), font=sf(16, True), anchor="mm")

    sheet.save(out)
    print(f"saved {out} ({sheet.size[0]}x{sheet.size[1]}) · checks: c1={c1} c2={c2} c3={c3}")


if __name__ == "__main__":
    main()
