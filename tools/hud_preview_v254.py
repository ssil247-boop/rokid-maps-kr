#!/usr/bin/env python3
"""
v5.4 안경 HUD 예상화면 (480x640, 단색 녹색 #00FF66) — **순정 내비 알림 연동(mirror) HUD**.

  HudView.kt / HudRenderPolicy.kt v5.4 의 같은 좌표·상수로 그린다:
   · 상단 우측 `84%` + 배터리 글리프  · 상단 중앙 단속/공사 칩 + 출처 보조 라벨
   · 가운데 60%: 직진 중 **완전 비움** — 회전 300m 이내에만 보조 차선 4칸
   · 하단 3분할:
       좌 `속도 · 제한속도 · ● 순정 연동 ON` (과속 시 점멸 + `! 과속`)
       중 `회전 화살표 · 거리 · 교차로명 · 출처(네이버내비 알림)`
       우 `도착 19:12 · 남은 38분 · 24.5km · 나침반 N`

 ① 직진 60% 비움 — 네이버내비 알림 · 단속 250m (50km/h) · 48 km/h · `↑ 400m` · 만수로
 ② 우회전 300m — 카카오 보조 차선 4칸(`↑ ↑ ↱ ↱` + `우회전 3·4차선 (보조 참고)`) + 56 km/h 과속 `! 과속`
 ③ 대중교통 알림 — `72번 · 시청앞 정류장 · 3정거장 후 하차` (버스 아이콘) · 순정 알림 예시

예시 지명은 공개 예시(`만수로`, `만수사거리`)만 쓴다.
사용: python3 tools/hud_preview_v254.py [출력파일]
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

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

# ── HudRenderPolicy v5.4 좌표 (480x640 기준) ────────────────────────────────────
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


def construction_icon(d, left, cy, iw, ih, color=GREEN):
    """HudView.drawConstructionIcon 과 같은 모양 — 바리케이드 + 라바콘(단순화)."""
    top = cy - ih / 2
    # 바리케이드 판
    d.rectangle([left + 2, top + 2, left + iw, top + 9], fill=color)
    for k in range(3):
        sx = left + 4 + k * 6
        d.line([(sx, top + 8.4), (sx + 3, top + 2.6)], fill=BLACK, width=2)
    d.line([(left + 4, top + 9), (left + 2, top + ih)], fill=color, width=2)
    d.line([(left + iw - 3, top + 9), (left + iw - 1, top + ih)], fill=color, width=2)
    # 콘
    cx = left + 8
    d.polygon([(cx, cy - 1), (cx - 5, top + ih + 1), (cx + 5, top + ih + 1)], fill=color)
    d.line([(cx - 3, top + ih - 4), (cx + 3, top + ih - 4)], fill=BLACK, width=2)


def warn_icon(d, left, cy, iw, ih, color=GREEN):
    top, bottom = cy - ih / 2, cy + ih / 2
    cx = left + iw / 2
    d.polygon([(cx, top), (left + iw, bottom), (left, bottom)], outline=color)
    d.line([(cx, top + ih * 0.38), (cx, top + ih * 0.68)], fill=color, width=2)
    d.ellipse([cx - 1.2, top + ih * 0.84 - 1.2, cx + 1.2, top + ih * 0.84 + 1.2], fill=color)


def battery_glyph(d, left, baseline, color, pct):
    top, bottom, right = baseline - 8.2, baseline - 0.6, left + 9.4
    rrect(d, [left, top, right, bottom], 1.5, outline=color, width=1)
    d.rectangle([right, top + 2, right + 1.7, bottom - 2], fill=color)
    level = max(0, min(100, pct)) / 100.0
    if level > 0:
        d.rectangle([left + 1.6, top + 1.6, left + 1.6 + (right - left - 3.2) * level, bottom - 1.6], fill=color)


def draw_arrow(d, cx, cy, shape, color, stroke, scale):
    """HudView.drawTripleLaneShapeUnit 과 같은 화살표(→ 2.9배 확대 그리기)."""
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


def bus_icon(d, cx, cy, size, color=GREEN):
    left, right = cx - size * 0.44, cx + size * 0.44
    top, bottom = cy - size * 0.34, cy + size * 0.20
    rrect(d, [left, top, right, bottom], 3, outline=color, width=2)
    d.line([(left + 3, top + (bottom - top) * 0.42), (right - 3, top + (bottom - top) * 0.42)], fill=color, width=2)
    wr = size * 0.095
    d.ellipse([left + size * 0.24 - wr, bottom - wr * 0.3, left + size * 0.24 + wr, bottom + wr * 1.7], outline=color, width=2)
    d.ellipse([right - size * 0.24 - wr, bottom - wr * 0.3, right - size * 0.24 + wr, bottom + wr * 1.7], outline=color, width=2)


def compass(d, cx, cy, radius, bearing_deg=0):
    d.ellipse([cx - radius, cy - radius, cx + radius, cy + radius], outline=BODY, width=2)
    # 바늘(위쪽 N)
    d.line([(cx, cy), (cx, cy - radius + 5)], fill=GREEN, width=2)
    d.text((cx, cy - radius + 12), "N", fill=GREEN, font=font(11, bold=True), anchor="mm")
    d.text((cx, cy + radius + 12), f"{bearing_deg}°", fill=DIM, font=font(10), anchor="mm")


def mirror_frame(
    speed, limit, over=False, eta="도착 19:12", remain="남은 38분 · 24.5km",
    chip_text="단속 250m (50km/h)", chip_kind="camera_noti", chip_sub="순정 내비 알림 1순위",
    maneuver="straight", dist_text="400m", road="만수로", source="네이버내비 알림",
    lane_hint=None, lane_cells=None, transit_text=None, icon="driving", battery=84, bearing=0
):
    img = Image.new("RGB", (W, H), BLACK)
    d = ImageDraw.Draw(img)

    # ── 상단 우측 배터리 `84%` + 글리프 ──
    bx0, bx1 = W - 88, W - 8
    base_y = 10 + 19
    d.text((bx1 - 16, base_y), f"{battery}%", fill=GREEN, font=font(16, bold=True), anchor="rs")
    battery_glyph(d, bx1 - 11.2, base_y, GREEN, battery)

    # ── 상단 중앙 칩 ──
    if chip_text:
        r = ((W - 300) / 2, 10, (W + 300) / 2, 46)
        is_cons = chip_kind == "construction"
        is_cam = chip_kind in ("camera_noti", "camera_db", "mobile", "section")
        icon_w = 24 if is_cons else (20 if is_cam else 16)
        gap = 6
        tf = font(15, bold=True)
        tw = d.textlength(chip_text, font=tf)
        total_w = icon_w + gap + tw
        cy = (r[1] + r[3]) / 2
        sx = (r[0] + r[2]) / 2 - total_w / 2
        rrect(d, r, 5, outline=GREEN, width=2)
        if is_cons:
            construction_icon(d, sx, cy, icon_w, 18)
        elif is_cam:
            camera_icon(d, sx, cy, icon_w, 16)
        else:
            warn_icon(d, sx, cy, icon_w, 16)
        d.text((sx + icon_w + gap, cy), chip_text, fill=GREEN, font=tf, anchor="lm")
        if chip_sub:
            d.text((W / 2, r[3] + 14), chip_sub, fill=BODY, font=font(10.5), anchor="mm")

    # ── 가운데 60%: 보조 차선 4칸 (회전 300m 이내에만) ──
    if lane_hint:
        top, bottom = 76, BAND_TOP - 10
        lane_box = (12, top, W - 12, bottom)
        from_kakao = "보조 참고" in lane_hint
        title = "카카오 보조 차선" if from_kakao else "차선 보조 힌트"
        d.text(((lane_box[0] + lane_box[2]) / 2, top + 16), title, fill=GREEN, font=font(14, bold=True), anchor="mm")

        cw, ch, gap = 74, 104, 10
        total = 4 * cw + 3 * gap
        cx = (lane_box[0] + lane_box[2]) / 2
        cy = (top + bottom) / 2 - 10
        sx = cx - total / 2
        codes = lane_cells or ["S", "S", "R", "R"]
        for i in range(4):
            x0 = sx + i * (cw + gap)
            rect = (x0, cy - ch / 2, x0 + cw, cy + ch / 2)
            active = codes[i] in ("L", "R", "U")
            if active:
                rrect(d, rect, 8, fill=(0, 32, 14))
            rrect(d, rect, 8, outline=GREEN if active else DIM, width=3 if active else 2)
            draw_arrow(d, (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2 - 6,
                       codes[i], GREEN if active else DIM, 1.6 if active else 1.2, 2.9)
            if active:
                rrect(d, [rect[0] + 14, rect[3] - 13, rect[2] - 14, rect[3] - 8], 2, fill=GREEN)
        label_y = (cy + ch / 2 + bottom) / 2 + 6
        d.text((cx, label_y), lane_hint, fill=GREEN, font=font(16, bold=True), anchor="mm")

    # ── 하단 3분할 왼쪽 ──
    accent = BODY if over else GREEN
    # 속도
    num_size = 32 if len(str(speed)) >= 3 else 42
    num_font = font(num_size, bold=not over)
    num_x, num_base = 6, BAND_TOP + 14 + 60 - 4
    d.text((num_x, num_base), str(speed), fill=accent, font=num_font, anchor="ls")
    nw = d.textlength(str(speed), font=num_font)
    d.text((num_x + nw + 3, num_base - 2), "km/h", fill=DIM, font=font(10), anchor="ls")
    # 제한속도 원
    lr = (LEFT_W - 6 - 28, BAND_TOP + 6, LEFT_W - 6, BAND_TOP + 6 + 28)
    lcx, lcy = (lr[0] + lr[2]) / 2, (lr[1] + lr[3]) / 2
    d.ellipse(lr, outline=GREEN, width=4 if over else 2)
    d.text((lcx, lcy), str(limit), fill=GREEN, font=font(14, bold=True if over else False), anchor="mm")
    # 과속 배지
    if over:
        badge = (6, BAND_TOP + 86, 70, BAND_TOP + 108)
        rrect(d, badge, 5, fill=GREEN)
        d.text(((badge[0] + badge[2]) / 2, (badge[1] + badge[3]) / 2), "! 과속", fill=BLACK,
               font=font(13, bold=True), anchor="mm")
    # ● 순정 연동 ON
    online = (4, BAND_TOP + 118, LEFT_W - 2, BAND_BOTTOM - 4)
    row_cy = (online[1] + online[3]) / 2
    d.ellipse([9 - 3, row_cy - 3 - 3, 9 + 3, row_cy - 3 + 3], fill=GREEN)
    d.text((17, row_cy), "순정 연동 ON", fill=GREEN, font=font(10.5, bold=True), anchor="lm")

    # ── 하단 3분할 가운데 ──
    cx_c = (LEFT_W + RIGHT_X) / 2
    man_cy = BAND_TOP + 52 + 25
    if transit_text:
        d.text((cx_c, man_cy), transit_text, fill=GREEN, font=font(15, bold=True), anchor="mm")
        d.text((cx_c, BAND_TOP + 108 + 19), road, fill=GREEN, font=font(18, bold=True), anchor="mm")
    else:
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
    d.text((cx_c, BAND_TOP + 108 + 24 + 16), source, fill=BODY, font=font(10.5), anchor="mm")

    # ── 하단 3분할 오른쪽 ──
    cx_r = (RIGHT_X + W) / 2
    d.text((cx_r, BAND_TOP + 22 + 15), eta, fill=GREEN, font=font(16, bold=True), anchor="mm")
    if remain:
        d.text((cx_r, BAND_TOP + 56 + 13), remain, fill=BODY, font=font(10.5, bold=True), anchor="mm")
    compass(d, cx_r, BAND_TOP + 134, 15, bearing)

    return img


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_4/preview_glasses_v5_4_mirror.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    # ① 직진 60% 비움 — 네이버내비 알림 · 순정 알림 단속 1순위
    f1 = mirror_frame(
        speed=48, limit=50, over=False, eta="도착 19:12", remain="남은 38분 · 24.5km",
        chip_text="단속 250m (50km/h)", chip_kind="camera_noti", chip_sub="순정 내비 알림 1순위",
        maneuver="straight", dist_text="400m", road="만수로", source="네이버내비 알림",
        lane_hint=None,
    )
    # ② 우회전 300m — 카카오 보조 차선 4칸 + 과속 점멸
    f2 = mirror_frame(
        speed=56, limit=50, over=True, eta="도착 19:12", remain="남은 38분 · 24.4km",
        chip_text="단속 120m (50km/h)", chip_kind="camera_noti", chip_sub="순정 내비 알림 1순위",
        maneuver="right", dist_text="300m", road="만수사거리", source="네이버내비 알림",
        lane_hint="우회전 3·4차선 (보조 참고)", lane_cells=["S", "S", "R", "R"],
    )
    # ③ 대중교통 알림 — 72번 버스 · 시청앞 정류장 · 3정거장 후 하차
    f3 = mirror_frame(
        speed=0, limit=-1, over=False, eta="도착 19:12", remain="남은 38분 · 24.5km",
        chip_text="", chip_kind="", chip_sub="",
        transit_text="72번 · 시청앞 정류장 · 3정거장 후 하차", road="시청앞 정류장",
        source="네이버내비 알림", icon="bus",
        lane_hint=None,
    )
    # ③ 보조: 제한속도 없음 → 원 안 `--` 처리
    d3 = ImageDraw.Draw(f3)
    d3.rectangle([LEFT_W - 6 - 28, BAND_TOP + 6, LEFT_W - 6, BAND_TOP + 34], fill=BLACK)
    d3.ellipse([LEFT_W - 6 - 28, BAND_TOP + 6, LEFT_W - 6, BAND_TOP + 34], outline=GREEN, width=2)
    d3.text(((LEFT_W - 6 - 14), BAND_TOP + 6 + 14), "--", fill=DIM, font=font(14), anchor="mm")

    # ── 픽셀 검증 ──
    a1, a2, a3 = [np.asarray(f).astype(int) for f in (f1, f2, f3)]

    def bright(a, box):
        x0b, y0b, x1b, y1b = [int(v) for v in box]
        sub = a[y0b:y1b, x0b:x1b, :]
        return int(((sub[..., 1] >= 180) & (sub[..., 0] <= 80)).sum())

    # ① 가운데 60%(y 70..420) 완전 비움 — 픽셀 0
    c1 = bright(a1, (0, 70, W, int(BAND_TOP) - 2))
    assert c1 == 0, f"① 직진 가운데 비움 위반: {c1}px"
    # ① 상단 칩·배터리·하단 3분할 존재
    assert bright(a1, (90, 10, 390, 62)) > 400, "① 상단 칩 없음"
    assert bright(a1, (392, 10, 472, 34)) > 80, "① 배터리 없음"
    assert bright(a1, (0, int(BAND_TOP), LEFT_W, 624)) > 600, "① 왼쪽 구역 없음"
    assert bright(a1, (LEFT_W, int(BAND_TOP), RIGHT_X, 624)) > 500, "① 가운데 구역 없음"
    assert bright(a1, (RIGHT_X, int(BAND_TOP), W, 624)) > 400, "① 오른쪽 구역 없음"
    # ② 가운데 보조 차선 4칸 + 라벨
    c2 = bright(a2, (60, 70, W - 60, int(BAND_TOP) - 2))
    assert c2 > 3500, f"② 보조 차선 화소 부족 {c2}"
    # ② 과속 배지 + 굵은 제한속도 원
    assert bright(a2, (6, int(BAND_TOP) + 86, 70, int(BAND_TOP) + 108)) > 400, "② ! 과속 배지 없음"
    # ③ 대중교통 한 줄 + 정류장
    assert bright(a3, (LEFT_W, int(BAND_TOP) + 52, RIGHT_X, int(BAND_TOP) + 110)) > 400, "③ 대중교통 줄 없음"
    # ③ 가운데 60% 비움 (직진과 같은 규칙)
    assert bright(a3, (0, 70, W, int(BAND_TOP) - 2)) == 0, "③ 대중교통 가운데 비움 위반"

    # ── 시트 합성 (1920x1080) ──
    SW, SH = 1920, 1080
    sheet = Image.new("RGB", (SW, SH), BG)
    sd = ImageDraw.Draw(sheet)
    sf = lambda s, b=False: base.font(s, bold=b)
    # 제목
    sd.text((40, 34), "Balni 내비 v5.4", fill=GREEN, font=sf(40, True))
    sd.text((392, 44), "순정 내비 알림 연동 HUD", fill=(210, 240, 222), font=sf(24, True))
    sd.text((40, 92), "NotificationListenerService 로 순정 내비(네이버지도·티맵·카카오내비·카카오맵) 진행 중 알림만 미러링 — "
                      "GPS 속도·경찰청 단속 DB 보완 · 가운데 60% 직진 시 완전 비움", fill=(120, 150, 134), font=sf(15))

    frames = [
        (f1, "① 직진 — 가운데 60% 완전 비움 (시야 확보 100%)",
         "상단 단속 250m (50km/h) · 1순위 순정 알림 · 48 km/h · ↑ 400m · 만수로 · 도착 19:12 · 남은 38분 · 24.5km"),
        (f2, "② 우회전 300m — 카카오 보조 차선 4칸 + 과속",
         "4칸 (↑ ↑ + 우회전 화살표 2칸) · 우회전 3·4차선 (보조 참고) · 56 km/h 점멸 + ! 과속 · 만수사거리 · 단속 120m"),
        (f3, "③ 대중교통 알림 — 72번 · 시청앞 정류장 · 3정거장 후 하차",
         "버스 모드 · 가운데 비움 그대로 · 도착 19:12 · 남은 38분 · 24.5km · 나침반 N"),
    ]
    panel_w, panel_h = 560, 760
    gap_x = (SW - 3 * panel_w - 80) // 2
    x0 = 40
    y0 = 150
    for i, (fr, title, desc) in enumerate(frames):
        px = x0 + i * (panel_w + gap_x)
        rrect(sd, [px, y0, px + panel_w, y0 + panel_h], 18, fill=PANEL, outline=BORDER, width=2)
        # 안경 화면 비율 그대로 (480x640 -> 420x560)
        big = fr.resize((420, 560), Image.LANCZOS)
        sheet.paste(big, (px + (panel_w - 420) // 2, y0 + 28))
        rrect(sd, [px + (panel_w - 420) // 2 - 1, y0 + 27, px + (panel_w + 420) // 2 + 1, y0 + 589], 3,
              outline=(20, 60, 40), width=1)
        sd.text((px + panel_w // 2, y0 + 640), title, fill=(220, 250, 230), font=sf(19, True), anchor="mm")
        # desc 두 줄 감기
        words = desc.split(" · ")
        line1, line2 = " · ".join(words[:3]), " · ".join(words[3:])
        sd.text((px + panel_w // 2, y0 + 676), line1, fill=(120, 160, 140), font=sf(12.5), anchor="mm")
        sd.text((px + panel_w // 2, y0 + 702), line2, fill=(120, 160, 140), font=sf(12.5), anchor="mm")

    # 하단 배너
    banner = "순정 앱 음성·과속 경고는 폰에서 그대로 · 자체 TTS·경고음 자동 음소거(중복 0건) · 키 없음/실패 시 단순 방향 힌트 폴백 · 접근성 서비스·화면 크롤링 0"
    rrect(sd, [40, SH - 78, SW - 40, SH - 26], 14, fill=(10, 20, 15), outline=BORDER, width=1)
    sd.text((SW // 2, SH - 52), banner, fill=(150, 200, 175), font=sf(16, True), anchor="mm")

    sheet.save(out)
    print(f"saved {out} ({sheet.size[0]}x{sheet.size[1]}) · checks: c1={c1} c2={c2}")


if __name__ == "__main__":
    main()
